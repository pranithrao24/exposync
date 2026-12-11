package com.exposync.notification;

import com.exposync.notification.NotificationModels.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class NotificationService implements NotificationOperations, NotificationEventSink {
    private static final int RECENT_LIMIT = 8;

    private final JdbcClient jdbc;
    private volatile boolean notificationsTableReady = false;

    public NotificationService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void emit(long recipientUserId, String eventKey, NotificationType type,
                     String title, String description, String targetPath, String targetLabel) {
        if (recipientUserId <= 0 || eventKey == null || eventKey.isBlank() || type == null) {
            return;
        }
        if (!isNotificationTableAvailable()) {
            return;
        }
        String safeKey = truncate(eventKey.strip(), 128);
        String safeTitle = truncate(nonEmpty(title, type.name()), 160);
        String safeDesc = truncate(nonEmpty(description, safeTitle), 500);
        String safePath = clean(targetPath, 255);
        String safeLabel = clean(targetLabel, 80);

        jdbc.sql("""
                INSERT INTO notifications
                    (recipient_user_id, event_key, type, title, description, target_path, target_label)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE id = id
                """).params(recipientUserId, safeKey, type.name(), safeTitle, safeDesc, safePath, safeLabel).update();
    }

    @Override
    public void emitToUsers(Collection<Long> recipientUserIds, String eventKey, NotificationType type,
                            String title, String description, String targetPath, String targetLabel) {
        if (recipientUserIds == null || recipientUserIds.isEmpty()) {
            return;
        }
        LinkedHashSet<Long> unique = new LinkedHashSet<>();
        for (Long id : recipientUserIds) {
            if (id != null && id > 0) {
                unique.add(id);
            }
        }
        for (Long recipientId : unique) {
            emit(recipientId, eventKey, type, title, description, targetPath, targetLabel);
        }
    }

    @Override
    public NotificationSummary getSummary(long actorId) {
        requireActiveRecipient(actorId);
        long unread = jdbc.sql("SELECT COUNT(*) FROM notifications WHERE recipient_user_id = ? AND is_read = FALSE")
                .param(actorId).query(Long.class).single();
        List<NotificationRecord> recent = jdbc.sql("""
                SELECT id, type, title, description,
                       DATE_FORMAT(created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                       DATE_FORMAT(read_at, '%Y-%m-%dT%H:%i:%sZ') AS read_at,
                       is_read, target_path, target_label
                FROM notifications
                WHERE recipient_user_id = ?
                ORDER BY is_read ASC, created_at DESC, id DESC
                LIMIT ?
                """).params(actorId, RECENT_LIMIT).query(NotificationService::mapRow).list();
        return new NotificationSummary(unread, recent);
    }

    @Override
    public NotificationPage<NotificationRecord> listNotifications(long actorId, NotificationFilterParams filters) {
        requireActiveRecipient(actorId);
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 12);
        String typeFilter = parseTypeFilter(filters.type());

        StringBuilder where = new StringBuilder(" WHERE recipient_user_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(actorId);

        if (!typeFilter.isEmpty()) {
            where.append(" AND type = ?");
            params.add(typeFilter);
        }
        if (filters.unreadOnly()) {
            where.append(" AND is_read = FALSE");
        }

        long total = jdbc.sql("SELECT COUNT(*) FROM notifications" + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<NotificationRecord> items = jdbc.sql("""
                SELECT id, type, title, description,
                       DATE_FORMAT(created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                       DATE_FORMAT(read_at, '%Y-%m-%dT%H:%i:%sZ') AS read_at,
                       is_read, target_path, target_label
                FROM notifications
                """ + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(NotificationService::mapRow).list();
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / size);
        return new NotificationPage<>(items, page, size, total, totalPages);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public NotificationRecord markRead(long actorId, long notificationId) {
        requireActiveRecipient(actorId);
        Optional<Long> exists = jdbc.sql("""
                SELECT id FROM notifications
                WHERE id = ? AND recipient_user_id = ?
                FOR UPDATE
                """).params(notificationId, actorId).query(Long.class).optional();
        if (exists.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Notification not found.");
        }

        jdbc.sql("""
                UPDATE notifications
                SET is_read = TRUE,
                    read_at = COALESCE(read_at, UTC_TIMESTAMP(6))
                WHERE id = ? AND recipient_user_id = ? AND is_read = FALSE
                """).params(notificationId, actorId).update();

        return jdbc.sql("""
                SELECT id, type, title, description,
                       DATE_FORMAT(created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                       DATE_FORMAT(read_at, '%Y-%m-%dT%H:%i:%sZ') AS read_at,
                       is_read, target_path, target_label
                FROM notifications
                WHERE id = ? AND recipient_user_id = ?
                """).params(notificationId, actorId).query(NotificationService::mapRow).single();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MarkAllReadResponse markAllRead(long actorId) {
        requireActiveRecipient(actorId);
        int updated = jdbc.sql("""
                UPDATE notifications
                SET is_read = TRUE,
                    read_at = COALESCE(read_at, UTC_TIMESTAMP(6))
                WHERE recipient_user_id = ? AND is_read = FALSE
                """).param(actorId).update();
        return new MarkAllReadResponse(updated);
    }

    private boolean isNotificationTableAvailable() {
        if (notificationsTableReady) {
            return true;
        }
        boolean exists = jdbc.sql("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_name = 'notifications'
                """).query(Long.class).single() > 0;
        if (exists) {
            notificationsTableReady = true;
        }
        return exists;
    }

    private void requireActiveRecipient(long actorId) {
        boolean active = jdbc.sql("""
                SELECT COUNT(*) FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN account_registrations a ON a.user_id = u.id
                LEFT JOIN organizations o ON o.id = a.organization_id
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND (r.code = 'PLATFORM_ADMIN'
                       OR (a.verified_at IS NOT NULL AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL))
                """).param(actorId).query(Long.class).single() > 0;
        if (!active) {
            throw new ResponseStatusException(FORBIDDEN, "Active verified account required to access notifications.");
        }
    }

    private static NotificationRecord mapRow(ResultSet r, int ignored) throws SQLException {
        return new NotificationRecord(
                r.getLong("id"),
                NotificationType.valueOf(r.getString("type")),
                r.getString("title"),
                r.getString("description"),
                r.getString("created_at"),
                r.getString("read_at"),
                r.getBoolean("is_read"),
                r.getString("target_path"),
                r.getString("target_label"));
    }

    private static String parseTypeFilter(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        try {
            return NotificationType.valueOf(raw.strip().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported notification type filter.");
        }
    }

    private static int clampPage(int page) {
        if (page < 0) throw new ResponseStatusException(BAD_REQUEST, "Page index must not be negative.");
        return page;
    }

    private static int clampSize(int size, int defaultSize) {
        return size <= 0 ? defaultSize : Math.min(size, 100);
    }

    private static String nonEmpty(String raw, String fallback) {
        return raw == null || raw.isBlank() ? fallback : raw.strip();
    }

    private static String clean(String raw, int max) {
        if (raw == null || raw.isBlank()) return null;
        return truncate(raw.strip(), max);
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
