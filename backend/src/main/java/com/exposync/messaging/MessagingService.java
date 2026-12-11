package com.exposync.messaging;

import com.exposync.messaging.MessagingModels.*;
import static com.exposync.messaging.MessagingModels.MAX_MESSAGE_LENGTH;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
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
public class MessagingService implements MessagingOperations {
    private static final int MAX_SUBJECT_LENGTH = 160;
    private static final int PREVIEW_LENGTH = 200;

    private final JdbcClient jdbc;
    private final NotificationEventSink notifications;

    public MessagingService(JdbcClient jdbc) {
        this(jdbc, NotificationEventSink.NOOP);
    }

    @Autowired
    public MessagingService(JdbcClient jdbc, NotificationEventSink notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

    @Override
    public MessagePage<ConversationSummary> listConversations(String portal, long actorId, ConversationFilterParams filters) {
        ActorScope actor = requirePortalActor(portal, actorId);
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String ctxType = parseContextFilter(filters.contextType());

        StringBuilder where = new StringBuilder("""
                 FROM conversations c
                 JOIN conversation_members self_m ON self_m.conversation_id = c.id AND self_m.user_id = ?
                 WHERE c.status = 'ACTIVE'
                """);
        List<Object> params = new ArrayList<>();
        params.add(actorId);

        if (actor.isCoordinator()) {
            where.append(" AND c.college_id = ? AND c.department_id = ?");
            params.add(actor.orgId());
            params.add(actor.departmentId());
        } else if (actor.isStudent()) {
            where.append("""
                     AND NOT (
                         c.context_type = 'BOOKING'
                         AND EXISTS (
                             SELECT 1 FROM bookings b
                             WHERE b.id = c.context_id AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                               AND NOT EXISTS (
                                   SELECT 1 FROM booking_participants bp
                                   WHERE bp.booking_id = b.id AND bp.student_user_id = ? AND bp.is_active = TRUE
                               )
                         )
                     )
                    """);
            params.add(actorId);
        } else if (actor.isMentor()) {
            where.append("""
                     AND c.industry_id = ? AND c.session_id IS NOT NULL
                     AND EXISTS (
                         SELECT 1 FROM session_mentor_assignments sma
                         WHERE sma.session_id = c.session_id AND sma.mentor_user_id = ? AND sma.is_active = TRUE
                     )
                    """);
            params.add(actor.orgId());
            params.add(actorId);
        }
        if (!ctxType.isEmpty()) {
            where.append(" AND c.context_type = ?");
            params.add(ctxType);
        }
        if (filters.unreadOnly()) {
            where.append("""
                     AND EXISTS (
                         SELECT 1 FROM messages um
                         WHERE um.conversation_id = c.id AND um.sender_user_id <> self_m.user_id
                           AND (self_m.last_read_message_id IS NULL OR um.id > self_m.last_read_message_id)
                     )
                    """);
        }
        if (!search.isEmpty()) {
            String like = "%" + search + "%";
            where.append("""
                     AND (LOWER(c.subject) LIKE ? OR LOWER(c.context_title) LIKE ?
                          OR LOWER(c.context_reference) LIKE ?
                          OR LOWER(COALESCE(c.last_message_preview, '')) LIKE ?)
                    """);
            params.addAll(List.of(like, like, like, like));
        }

        long total = jdbc.sql("SELECT COUNT(*) " + where).params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<ConversationRow> rows = jdbc.sql("""
                SELECT c.id, c.subject, c.context_type, c.context_id, c.context_reference, c.context_title,
                       c.college_id, c.department_id, c.industry_id, c.session_id,
                       c.last_message_preview,
                       DATE_FORMAT(c.last_message_at, '%Y-%m-%dT%H:%i:%sZ') AS last_message_at,
                       (SELECT COUNT(*) FROM messages um
                        WHERE um.conversation_id = c.id AND um.sender_user_id <> self_m.user_id
                          AND (self_m.last_read_message_id IS NULL OR um.id > self_m.last_read_message_id)) AS unread_count
                """ + where + " ORDER BY COALESCE(c.last_message_at, c.created_at) DESC, c.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(MessagingService::conversationRow).list();

        List<ConversationSummary> items = rows.stream()
                .map(row -> new ConversationSummary(
                        row.id(), row.subject(), row.contextType(), row.contextId(),
                        row.contextReference(), row.contextTitle(),
                        loadParticipants(row.id()),
                        row.lastMessagePreview(), row.lastMessageAt(), row.unreadCount()))
                .toList();
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / size);
        return new MessagePage<>(items, page, size, total, totalPages);
    }

    @Override
    public List<AuthorizedRecipientOption> listAuthorizedRecipients(
            String portal, long actorId, String rawContextType, Long contextId) {
        ActorScope actor = requirePortalActor(portal, actorId);
        String ctxFilter = parseContextFilter(rawContextType);
        List<AuthorizedRecipientOption> options = new ArrayList<>();

        if (ctxFilter.isEmpty() || "BOOKING".equals(ctxFilter)) {
            collectBookingRecipients(actor, contextId, options);
        }
        if (ctxFilter.isEmpty() || "PARTICIPATION_REQUEST".equals(ctxFilter)) {
            collectParticipationRecipients(actor, contextId, options);
        }
        if (ctxFilter.isEmpty() || "OPPORTUNITY".equals(ctxFilter)) {
            if (!actor.isStudent()) {
                collectOpportunityRecipients(actor, contextId, options);
            }
        }
        return options.stream().limit(150).toList();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ConversationSummary createConversation(String portal, long actorId, CreateConversationCommand command) {
        ActorScope actor = requirePortalActor(portal, actorId);
        if (command.recipientUserId() == actorId) {
            throw new ResponseStatusException(BAD_REQUEST, "Cannot start a conversation with yourself.");
        }
        if (command.contextType() == null || command.contextId() <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Valid conversation context type and ID are required.");
        }
        String subject = validateText(command.subject(), 3, MAX_SUBJECT_LENGTH, "Conversation subject");
        String body = validateText(command.initialMessage(), 1, MAX_MESSAGE_LENGTH, "Initial message");
        String clientReqId = cleanOptional(command.clientRequestId(), 64);

        AuthorizedContext ctx = authorizeConversationTarget(actor, command.contextType(), command.contextId(), command.recipientUserId());

        long minUser = Math.min(actorId, command.recipientUserId());
        long maxUser = Math.max(actorId, command.recipientUserId());
        String dedupeKey = command.contextType().name() + ":" + command.contextId() + ":" + minUser + ":" + maxUser;

        Optional<Long> existing = jdbc.sql("SELECT id FROM conversations WHERE pair_dedupe_key = ? FOR UPDATE")
                .param(dedupeKey).query(Long.class).optional();
        if (existing.isPresent()) {
            throw new ResponseStatusException(CONFLICT,
                    "An active conversation already exists for this context and recipient (#" + existing.get() + ").");
        }

        long conversationId;
        try {
            jdbc.sql("""
                    INSERT INTO conversations (
                        context_type, context_id, context_reference, context_title, subject,
                        college_id, department_id, industry_id, session_id, pair_dedupe_key, created_by_user_id
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(
                    command.contextType().name(), command.contextId(), ctx.contextReference(), ctx.contextTitle(), subject,
                    ctx.collegeId(), ctx.departmentId(), ctx.industryId(), ctx.sessionId(), dedupeKey, actorId).update();
            conversationId = jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT,
                    "An active conversation already exists for this context and recipient.");
        }

        jdbc.sql("""
                INSERT INTO conversation_members (conversation_id, user_id, organization_id, role_code)
                VALUES (?, ?, ?, ?), (?, ?, ?, ?)
                """).params(
                conversationId, actorId, actor.orgId(), actor.roleCode(),
                conversationId, command.recipientUserId(), ctx.recipientOrgId(), ctx.recipientRoleCode()).update();

        insertMessageAndNotify(actor, conversationId, body, clientReqId, subject, command.recipientUserId(), ctx.recipientRoleCode());
        return getConversationInternal(actor, conversationId);
    }

    @Override
    public MessagingUnreadSummary getUnreadSummary(String portal, long actorId) {
        ActorScope actor = requirePortalActor(portal, actorId);
        String scopeFilter = extraMembershipScopeSql(actor);
        List<Object> params = new ArrayList<>();
        params.add(actorId);
        addExtraMembershipScopeParams(actor, params);

        return jdbc.sql("""
                SELECT COUNT(DISTINCT CASE WHEN unread_cnt > 0 THEN conv_id ELSE NULL END) AS unread_convs,
                       COALESCE(SUM(unread_cnt), 0) AS unread_msgs
                FROM (
                    SELECT c.id AS conv_id,
                           (SELECT COUNT(*) FROM messages m
                            WHERE m.conversation_id = c.id AND m.sender_user_id <> cm.user_id
                              AND (cm.last_read_message_id IS NULL OR m.id > cm.last_read_message_id)) AS unread_cnt
                    FROM conversations c
                    JOIN conversation_members cm ON cm.conversation_id = c.id AND cm.user_id = ?
                    WHERE c.status = 'ACTIVE' """ + scopeFilter + """
                ) stats
                """).params(params.toArray())
                .query((r, n) -> new MessagingUnreadSummary(r.getLong("unread_convs"), r.getLong("unread_msgs")))
                .single();
    }

    @Override
    public ConversationSummary getConversation(long actorId, long conversationId) {
        ActorScope actor = requireVerifiedNonAdminActor(actorId);
        return getConversationInternal(actor, conversationId);
    }

    @Override
    public MessagePage<ConversationMessage> listConversationMessages(long actorId, long conversationId, int page, int size) {
        ActorScope actor = requireVerifiedNonAdminActor(actorId);
        ConversationRow conv = requireAccessibleConversation(actor, conversationId, false);
        int clampedPage = clampPage(page);
        int clampedSize = clampSize(size, 25);

        long total = jdbc.sql("SELECT COUNT(*) FROM messages WHERE conversation_id = ?")
                .param(conv.id()).query(Long.class).single();

        List<ConversationMessage> items = jdbc.sql("""
                SELECT m.id, m.conversation_id, m.sender_user_id,
                       COALESCE(reg.display_name, u.email_normalized) AS sender_name,
                       cm.role_code AS sender_role_code,
                       m.body,
                       DATE_FORMAT(m.created_at, '%Y-%m-%dT%H:%i:%sZ') AS sent_at,
                       (SELECT DATE_FORMAT(MAX(rm.last_read_at), '%Y-%m-%dT%H:%i:%sZ')
                        FROM conversation_members rm
                        WHERE rm.conversation_id = m.conversation_id AND rm.user_id <> m.sender_user_id
                          AND rm.last_read_message_id IS NOT NULL AND rm.last_read_message_id >= m.id) AS read_at
                FROM messages m
                JOIN users u ON u.id = m.sender_user_id
                JOIN conversation_members cm ON cm.conversation_id = m.conversation_id AND cm.user_id = m.sender_user_id
                LEFT JOIN account_registrations reg ON reg.user_id = m.sender_user_id AND reg.organization_id = cm.organization_id
                WHERE m.conversation_id = ?
                ORDER BY m.created_at ASC, m.id ASC
                LIMIT ? OFFSET ?
                """).params(conv.id(), clampedSize, (long) clampedPage * clampedSize)
                .query((r, n) -> mapMessageRow(r, actorId)).list();

        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / clampedSize);
        return new MessagePage<>(items, clampedPage, clampedSize, total, totalPages);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ConversationMessage sendMessage(long actorId, long conversationId, String rawBody, String rawClientRequestId) {
        ActorScope actor = requireVerifiedNonAdminActor(actorId);
        ConversationRow conv = requireAccessibleConversation(actor, conversationId, true);
        if (!isContextSendable(conv)) {
            throw new ResponseStatusException(CONFLICT, "Messaging is closed because the underlying workflow item is no longer active.");
        }
        String body = validateText(rawBody, 1, MAX_MESSAGE_LENGTH, "Message");
        String clientReqId = cleanOptional(rawClientRequestId, 64);

        if (clientReqId != null) {
            Optional<ConversationMessage> existing = findExistingByClientRequest(actorId, conversationId, clientReqId);
            if (existing.isPresent()) {
                if (!existing.get().body().equals(body)) {
                    throw new ResponseStatusException(CONFLICT,
                            "clientRequestId has already been used for a different message in this conversation.");
                }
                return existing.get();
            }
        }

        List<MemberBrief> others = jdbc.sql("""
                SELECT user_id, role_code FROM conversation_members
                WHERE conversation_id = ? AND user_id <> ?
                """).params(conversationId, actorId)
                .query((r, n) -> new MemberBrief(r.getLong("user_id"), r.getString("role_code"))).list();
        if (others.isEmpty()) {
            throw new ResponseStatusException(CONFLICT, "Conversation has no active recipient.");
        }
        long primaryRecipientId = others.get(0).userId();
        String primaryRecipientRole = others.get(0).roleCode();

        long msgId = insertMessageAndNotify(actor, conversationId, body, clientReqId,
                conv.subject(), primaryRecipientId, primaryRecipientRole);
        return loadMessageById(actorId, conversationId, msgId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MarkConversationReadResult markConversationRead(long actorId, long conversationId) {
        ActorScope actor = requireVerifiedNonAdminActor(actorId);
        requireAccessibleConversation(actor, conversationId, false);

        Long maxMsgId = jdbc.sql("SELECT MAX(id) FROM messages WHERE conversation_id = ?")
                .param(conversationId).query(Long.class).optional().orElse(null);

        jdbc.sql("""
                SELECT user_id FROM conversation_members
                WHERE conversation_id = ? AND user_id = ?
                FOR UPDATE
                """).params(conversationId, actorId).query(Long.class).single();

        if (maxMsgId != null) {
            jdbc.sql("""
                    UPDATE conversation_members
                    SET last_read_message_id = CASE
                            WHEN last_read_message_id IS NULL OR last_read_message_id < ? THEN ?
                            ELSE last_read_message_id END,
                        last_read_at = UTC_TIMESTAMP(6)
                    WHERE conversation_id = ? AND user_id = ?
                    """).params(maxMsgId, maxMsgId, conversationId, actorId).update();
        } else {
            jdbc.sql("""
                    UPDATE conversation_members
                    SET last_read_at = UTC_TIMESTAMP(6)
                    WHERE conversation_id = ? AND user_id = ?
                    """).params(conversationId, actorId).update();
        }

        return jdbc.sql("""
                SELECT last_read_message_id,
                       DATE_FORMAT(last_read_at, '%Y-%m-%dT%H:%i:%sZ') AS last_read_at,
                       (SELECT COUNT(*) FROM messages m
                        WHERE m.conversation_id = cm.conversation_id AND m.sender_user_id <> cm.user_id
                          AND (cm.last_read_message_id IS NULL OR m.id > cm.last_read_message_id)) AS unread_cnt
                FROM conversation_members cm
                WHERE cm.conversation_id = ? AND cm.user_id = ?
                """).params(conversationId, actorId)
                .query((r, n) -> new MarkConversationReadResult(
                        conversationId,
                        r.getObject("last_read_message_id", Long.class),
                        r.getString("last_read_at"),
                        r.getLong("unread_cnt")))
                .single();
    }

    // -------------------------------------------------------------------------
    // Internal Context, Recipient & Authorization Helpers
    // -------------------------------------------------------------------------

    private long insertMessageAndNotify(
            ActorScope actor, long conversationId, String body, String clientReqId,
            String subject, long recipientUserId, String recipientRoleCode) {
        long msgId;
        try {
            jdbc.sql("""
                    INSERT INTO messages (conversation_id, sender_user_id, body, client_request_id)
                    VALUES (?, ?, ?, ?)
                    """).params(conversationId, actor.userId(), body, clientReqId).update();
            msgId = jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
        } catch (DuplicateKeyException duplicate) {
            if (clientReqId != null) {
                Optional<ConversationMessage> existing = findExistingByClientRequest(actor.userId(), conversationId, clientReqId);
                if (existing.isPresent()) {
                    if (!existing.get().body().equals(body)) {
                        throw new ResponseStatusException(CONFLICT,
                                "clientRequestId has already been used for a different message in this conversation.");
                    }
                    return existing.get().id();
                }
            }
            throw duplicate;
        }

        String preview = body.replaceAll("\\s+", " ").strip();
        if (preview.length() > PREVIEW_LENGTH) {
            preview = preview.substring(0, PREVIEW_LENGTH - 3) + "...";
        }
        jdbc.sql("""
                UPDATE conversations
                SET last_message_id = ?, last_message_preview = ?, last_message_at = UTC_TIMESTAMP(6)
                WHERE id = ?
                """).params(msgId, preview, conversationId).update();

        notifications.emit(
                recipientUserId,
                "msg-" + msgId,
                NotificationType.INCOMING_MESSAGE,
                "New message: " + subject,
                actor.displayName() + " sent: " + preview,
                portalMessagesPath(recipientRoleCode),
                "View Conversation");
        return msgId;
    }

    private ConversationSummary getConversationInternal(ActorScope actor, long conversationId) {
        ConversationRow row = requireAccessibleConversation(actor, conversationId, false);
        long unread = jdbc.sql("""
                SELECT COUNT(*) FROM messages um
                JOIN conversation_members cm ON cm.conversation_id = um.conversation_id AND cm.user_id = ?
                WHERE um.conversation_id = ? AND um.sender_user_id <> cm.user_id
                  AND (cm.last_read_message_id IS NULL OR um.id > cm.last_read_message_id)
                """).params(actor.userId(), conversationId).query(Long.class).single();
        return new ConversationSummary(
                row.id(), row.subject(), row.contextType(), row.contextId(),
                row.contextReference(), row.contextTitle(),
                loadParticipants(row.id()),
                row.lastMessagePreview(), row.lastMessageAt(), unread);
    }

    private ConversationRow requireAccessibleConversation(ActorScope actor, long conversationId, boolean forUpdate) {
        String lockClause = forUpdate ? " FOR UPDATE" : "";
        ConversationRow conv = jdbc.sql("""
                SELECT c.id, c.subject, c.context_type, c.context_id, c.context_reference, c.context_title,
                       c.college_id, c.department_id, c.industry_id, c.session_id,
                       c.last_message_preview,
                       DATE_FORMAT(c.last_message_at, '%Y-%m-%dT%H:%i:%sZ') AS last_message_at,
                       0 AS unread_count
                FROM conversations c
                JOIN conversation_members cm ON cm.conversation_id = c.id AND cm.user_id = ?
                WHERE c.id = ? AND c.status = 'ACTIVE'
                """ + lockClause).params(actor.userId(), conversationId)
                .query(MessagingService::conversationRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Conversation not found."));

        if (actor.isCoordinator()) {
            if (!Objects.equals(conv.collegeId(), actor.orgId())
                    || !Objects.equals(conv.departmentId(), actor.departmentId())) {
                throw new ResponseStatusException(NOT_FOUND, "Conversation not found.");
            }
        } else if (actor.isStudent() && conv.contextType() == ConversationContextType.BOOKING) {
            boolean bookingActiveButRemoved = jdbc.sql("""
                    SELECT COUNT(*) FROM bookings b
                    WHERE b.id = ? AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                      AND NOT EXISTS (
                          SELECT 1 FROM booking_participants bp
                          WHERE bp.booking_id = b.id AND bp.student_user_id = ? AND bp.is_active = TRUE
                      )
                    """).params(conv.contextId(), actor.userId()).query(Long.class).single() > 0;
            if (bookingActiveButRemoved) {
                throw new ResponseStatusException(FORBIDDEN, "You are no longer an active participant on this booking.");
            }
        } else if (actor.isMentor()) {
            if (!Objects.equals(conv.industryId(), actor.orgId()) || conv.sessionId() == null) {
                throw new ResponseStatusException(NOT_FOUND, "Conversation not found.");
            }
            boolean assigned = jdbc.sql("""
                    SELECT COUNT(*) FROM session_mentor_assignments
                    WHERE session_id = ? AND mentor_user_id = ? AND is_active = TRUE
                    """).params(conv.sessionId(), actor.userId()).query(Long.class).single() > 0;
            if (!assigned) {
                throw new ResponseStatusException(FORBIDDEN, "Session mentor assignment is no longer active.");
            }
        }
        return conv;
    }

    private boolean isContextSendable(ConversationRow conv) {
        return switch (conv.contextType()) {
            case BOOKING -> jdbc.sql("""
                    SELECT COUNT(*) FROM bookings
                    WHERE id = ? AND booking_status NOT IN ('DRAFT', 'CANCELLED', 'REJECTED', 'EXPIRED')
                    """).param(conv.contextId()).query(Long.class).single() > 0;
            case PARTICIPATION_REQUEST -> jdbc.sql("""
                    SELECT COUNT(*) FROM participation_requests
                    WHERE id = ? AND status IN ('SUBMITTED', 'UNDER_REVIEW', 'NOMINATED', 'APPROVED')
                    """).param(conv.contextId()).query(Long.class).single() > 0;
            case OPPORTUNITY -> jdbc.sql("""
                    SELECT COUNT(*) FROM industry_opportunities
                    WHERE id = ? AND status = 'PUBLISHED'
                    """).param(conv.contextId()).query(Long.class).single() > 0;
        };
    }

    private AuthorizedContext authorizeConversationTarget(
            ActorScope actor, ConversationContextType ctxType, long ctxId, long recipientId) {
        return switch (ctxType) {
            case BOOKING -> authorizeBookingTarget(actor, ctxId, recipientId);
            case PARTICIPATION_REQUEST -> authorizeParticipationTarget(actor, ctxId, recipientId);
            case OPPORTUNITY -> authorizeOpportunityTarget(actor, ctxId, recipientId);
        };
    }

    private AuthorizedContext authorizeBookingTarget(ActorScope actor, long bookingId, long recipientId) {
        BookingCtx b = jdbc.sql("""
                SELECT b.id, b.booking_reference, opp.title AS opp_title, b.college_id,
                       b.department_id, b.industry_id, b.session_id, b.booking_status
                FROM bookings b
                JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                WHERE b.id = ?
                """).param(bookingId).query((r, n) -> new BookingCtx(
                r.getLong("id"), r.getString("booking_reference"), r.getString("opp_title"),
                r.getLong("college_id"), r.getObject("department_id", Long.class),
                r.getLong("industry_id"), r.getLong("session_id"), r.getString("booking_status"))).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking context not found."));

        if (Set.of("DRAFT", "CANCELLED", "REJECTED", "EXPIRED").contains(b.status())) {
            throw new ResponseStatusException(CONFLICT, "Messaging is unavailable for inactive booking statuses.");
        }

        boolean confirmedOrCompleted = "CONFIRMED".equals(b.status()) || "COMPLETED".equals(b.status());
        if (actor.isStudent()) {
            if (!Objects.equals(b.collegeId(), actor.orgId()) || !confirmedOrCompleted) {
                throw new ResponseStatusException(FORBIDDEN, "Students may message only on confirmed or completed bookings.");
            }
            boolean participant = jdbc.sql("""
                    SELECT COUNT(*) FROM booking_participants
                    WHERE booking_id = ? AND student_user_id = ? AND is_active = TRUE
                    """).params(bookingId, actor.userId()).query(Long.class).single() > 0;
            if (!participant) {
                throw new ResponseStatusException(NOT_FOUND, "Booking context not found.");
            }
        } else if (actor.isCollegeStaff()) {
            if (!Objects.equals(b.collegeId(), actor.orgId())
                    || (actor.isCoordinator() && !Objects.equals(b.departmentId(), actor.departmentId()))) {
                throw new ResponseStatusException(NOT_FOUND, "Booking context not found.");
            }
        } else {
            if (!Objects.equals(b.industryId(), actor.orgId())) {
                throw new ResponseStatusException(NOT_FOUND, "Booking context not found.");
            }
            if (actor.isMentor()) {
                requireMentorAssigned(actor.userId(), b.sessionId());
            }
        }

        RecipientScope rec = loadVerifiedNonAdminRecipient(recipientId);
        if ("STUDENT".equals(rec.roleCode())) {
            if (actor.isStudent() || !Objects.equals(rec.orgId(), b.collegeId())) {
                throw new ResponseStatusException(FORBIDDEN, "Selected recipient is not authorized for this booking.");
            }
            if (actor.isIndustryStaff() && !confirmedOrCompleted) {
                throw new ResponseStatusException(FORBIDDEN,
                        "Industry staff may message students directly only after booking confirmation.");
            }
            boolean recActiveParticipant = jdbc.sql("""
                    SELECT COUNT(*) FROM booking_participants
                    WHERE booking_id = ? AND student_user_id = ? AND is_active = TRUE
                    """).params(bookingId, recipientId).query(Long.class).single() > 0;
            if (!recActiveParticipant) {
                throw new ResponseStatusException(FORBIDDEN, "Student is not an active participant on this booking.");
            }
        } else if (isCollegeRole(rec.roleCode())) {
            if (!Objects.equals(rec.orgId(), b.collegeId())) {
                throw new ResponseStatusException(FORBIDDEN, "Recipient does not belong to this booking's college.");
            }
            if ("FACULTY_COORDINATOR".equals(rec.roleCode()) && !Objects.equals(rec.departmentId(), b.departmentId())) {
                throw new ResponseStatusException(FORBIDDEN, "Coordinator department does not match this booking.");
            }
        } else {
            if (!Objects.equals(rec.orgId(), b.industryId())) {
                throw new ResponseStatusException(FORBIDDEN, "Recipient does not belong to this booking's industry.");
            }
            if ("INDUSTRY_MENTOR".equals(rec.roleCode())) {
                requireMentorAssigned(recipientId, b.sessionId());
            }
        }

        return new AuthorizedContext(b.collegeId(), b.departmentId(), b.industryId(), b.sessionId(),
                b.reference(), b.oppTitle(), rec.orgId(), rec.roleCode());
    }

    private AuthorizedContext authorizeParticipationTarget(ActorScope actor, long reqId, long recipientId) {
        ParticipationCtx pr = jdbc.sql("""
                SELECT pr.id, pr.opportunity_id, opp.title AS opp_title, pr.session_id,
                       pr.industry_id, pr.college_id, pr.student_user_id, pr.status,
                       sp.department_id
                FROM participation_requests pr
                JOIN industry_opportunities opp ON opp.id = pr.opportunity_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = pr.student_user_id AND sp.college_id = pr.college_id
                WHERE pr.id = ?
                """).param(reqId).query((r, n) -> new ParticipationCtx(
                r.getLong("id"), r.getLong("opportunity_id"), r.getString("opp_title"),
                r.getObject("session_id", Long.class), r.getLong("industry_id"),
                r.getLong("college_id"), r.getLong("student_user_id"),
                r.getString("status"), r.getObject("department_id", Long.class))).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Participation request not found."));

        if (!Set.of("SUBMITTED", "UNDER_REVIEW", "NOMINATED", "APPROVED").contains(pr.status())) {
            throw new ResponseStatusException(CONFLICT, "Participation request is closed for messaging.");
        }
        boolean nominatedOrApproved = "NOMINATED".equals(pr.status()) || "APPROVED".equals(pr.status());

        if (actor.isStudent()) {
            if (pr.studentUserId() != actor.userId()) {
                throw new ResponseStatusException(NOT_FOUND, "Participation request not found.");
            }
        } else if (actor.isCollegeStaff()) {
            if (!Objects.equals(pr.collegeId(), actor.orgId())
                    || (actor.isCoordinator() && !Objects.equals(pr.departmentId(), actor.departmentId()))) {
                throw new ResponseStatusException(NOT_FOUND, "Participation request not found.");
            }
        } else {
            if (!Objects.equals(pr.industryId(), actor.orgId()) || !nominatedOrApproved) {
                throw new ResponseStatusException(FORBIDDEN,
                        "Industry may communicate only on college-nominated or approved participation requests.");
            }
            if (actor.isMentor()) {
                if (pr.sessionId() == null) {
                    throw new ResponseStatusException(FORBIDDEN, "Mentors require an assigned session for messaging.");
                }
                requireMentorAssigned(actor.userId(), pr.sessionId());
            }
        }

        RecipientScope rec = loadVerifiedNonAdminRecipient(recipientId);
        if (actor.isStudent()) {
            // College-mediated communication: students message only own College Admin or department Coordinator
            if (!isCollegeRole(rec.roleCode()) || !Objects.equals(rec.orgId(), pr.collegeId())) {
                throw new ResponseStatusException(FORBIDDEN,
                        "Students may only message college representatives regarding participation requests.");
            }
            if ("FACULTY_COORDINATOR".equals(rec.roleCode()) && !Objects.equals(rec.departmentId(), pr.departmentId())) {
                throw new ResponseStatusException(FORBIDDEN, "Coordinator department does not match student department.");
            }
        } else if (actor.isCollegeStaff()) {
            if ("STUDENT".equals(rec.roleCode())) {
                if (recipientId != pr.studentUserId()) {
                    throw new ResponseStatusException(FORBIDDEN, "Only the requesting student can be messaged here.");
                }
            } else if (isIndustryRole(rec.roleCode())) {
                if (!nominatedOrApproved || !Objects.equals(rec.orgId(), pr.industryId())
                        || "INDUSTRY_MENTOR".equals(rec.roleCode())) {
                    throw new ResponseStatusException(FORBIDDEN, "Industry messaging requires college nomination/approval.");
                }
            } else {
                throw new ResponseStatusException(FORBIDDEN, "Recipient is outside this participation request.");
            }
        } else {
            // Industry staff on nominated/approved requests communicate only with the college (College-mediated)
            if (!isCollegeRole(rec.roleCode()) || !Objects.equals(rec.orgId(), pr.collegeId())) {
                throw new ResponseStatusException(FORBIDDEN,
                        "Industry communication for participation requests is College-mediated.");
            }
            if ("FACULTY_COORDINATOR".equals(rec.roleCode()) && !Objects.equals(rec.departmentId(), pr.departmentId())) {
                throw new ResponseStatusException(FORBIDDEN, "Coordinator department does not match student department.");
            }
        }

        return new AuthorizedContext(pr.collegeId(), pr.departmentId(), pr.industryId(), pr.sessionId(),
                "PR-" + pr.id(), pr.oppTitle(), rec.orgId(), rec.roleCode());
    }

    private AuthorizedContext authorizeOpportunityTarget(ActorScope actor, long oppId, long recipientId) {
        if (actor.isStudent()) {
            throw new ResponseStatusException(FORBIDDEN, "Direct opportunity messaging requires College representation.");
        }
        OpportunityCtx opp = jdbc.sql("""
                SELECT id, industry_id, title, status
                FROM industry_opportunities
                WHERE id = ?
                """).param(oppId).query((r, n) -> new OpportunityCtx(
                r.getLong("id"), r.getLong("industry_id"), r.getString("title"), r.getString("status"))).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Opportunity not found."));

        if (!"PUBLISHED".equals(opp.status())) {
            throw new ResponseStatusException(CONFLICT, "Only published opportunities support messaging.");
        }

        RecipientScope rec = loadVerifiedNonAdminRecipient(recipientId);
        Long collegeId;
        Long deptId = actor.isCoordinator() ? actor.departmentId() : null;
        if (actor.isCollegeStaff()) {
            collegeId = actor.orgId();
            if (!Objects.equals(rec.orgId(), opp.industryId())
                    || !("INDUSTRY_ADMIN".equals(rec.roleCode()) || "INDUSTRY_SUPERVISOR".equals(rec.roleCode()))) {
                throw new ResponseStatusException(FORBIDDEN,
                        "Select an authorized administrator or supervisor of the hosting industry.");
            }
        } else {
            if (!Objects.equals(opp.industryId(), actor.orgId()) || actor.isMentor()) {
                throw new ResponseStatusException(FORBIDDEN, "Only industry administrators/supervisors can initiate opportunity threads.");
            }
            if (!isCollegeRole(rec.roleCode())) {
                throw new ResponseStatusException(FORBIDDEN, "Select a verified college representative.");
            }
            collegeId = rec.orgId();
            if ("FACULTY_COORDINATOR".equals(rec.roleCode())) {
                deptId = rec.departmentId();
            }
        }

        return new AuthorizedContext(collegeId, deptId, opp.industryId(), null,
                "OPP-" + opp.id(), opp.title(), rec.orgId(), rec.roleCode());
    }

    private void collectBookingRecipients(ActorScope actor, Long filterId, List<AuthorizedRecipientOption> out) {
        if (actor.isStudent()) {
            String extra = filterId == null ? "" : " AND b.id = " + filterId;
            // College reps + Industry reps for CONFIRMED/COMPLETED student bookings
            List<AuthorizedRecipientOption> collegeReps = jdbc.sql("""
                    SELECT u.id AS user_id, reg.display_name, r.code AS role_code, o.name AS org_name,
                           b.id AS ctx_id, b.booking_reference AS ctx_ref, opp.title AS ctx_title
                    FROM booking_participants bp
                    JOIN bookings b ON b.id = bp.booking_id AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                    JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                    JOIN account_registrations reg ON reg.organization_id = b.college_id AND reg.verified_at IS NOT NULL
                    JOIN users u ON u.id = reg.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    JOIN user_roles ur ON ur.user_id = u.id
                    JOIN roles r ON r.id = ur.role_id
                    JOIN organizations o ON o.id = b.college_id AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                    LEFT JOIN college_faculty_coordinators fc ON fc.user_id = u.id AND fc.college_id = b.college_id AND fc.is_active = TRUE
                    WHERE bp.student_user_id = ? AND bp.is_active = TRUE
                      AND (r.code = 'COLLEGE_ADMIN' OR (r.code = 'FACULTY_COORDINATOR' AND fc.department_id = b.department_id))
                    """ + extra + " ORDER BY b.id DESC, r.code ASC")
                    .param(actor.userId()).query((r, n) -> mapRecipientOption(r, ConversationContextType.BOOKING, "College coordinator")).list();
            out.addAll(collegeReps);

            List<AuthorizedRecipientOption> indReps = jdbc.sql("""
                    SELECT u.id AS user_id, reg.display_name, r.code AS role_code, o.name AS org_name,
                           b.id AS ctx_id, b.booking_reference AS ctx_ref, opp.title AS ctx_title
                    FROM booking_participants bp
                    JOIN bookings b ON b.id = bp.booking_id AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                    JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                    JOIN account_registrations reg ON reg.organization_id = b.industry_id AND reg.verified_at IS NOT NULL
                    JOIN users u ON u.id = reg.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    JOIN user_roles ur ON ur.user_id = u.id
                    JOIN roles r ON r.id = ur.role_id
                    JOIN organizations o ON o.id = b.industry_id AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                    LEFT JOIN industry_staff ist ON ist.industry_id = b.industry_id AND ist.user_id = u.id AND ist.role_code = r.code AND ist.is_active = TRUE
                    LEFT JOIN session_mentor_assignments sma ON sma.session_id = b.session_id AND sma.mentor_user_id = u.id AND sma.is_active = TRUE
                    WHERE bp.student_user_id = ? AND bp.is_active = TRUE
                      AND (r.code = 'INDUSTRY_ADMIN'
                           OR (r.code = 'INDUSTRY_SUPERVISOR' AND ist.user_id IS NOT NULL)
                           OR (r.code = 'INDUSTRY_MENTOR' AND ist.user_id IS NOT NULL AND sma.mentor_user_id IS NOT NULL))
                    """ + extra + " ORDER BY b.id DESC, r.code ASC")
                    .param(actor.userId()).query((r, n) -> mapRecipientOption(r, ConversationContextType.BOOKING, "Assigned industry contact")).list();
            out.addAll(indReps);
        } else if (actor.isCollegeStaff()) {
            StringBuilder where = new StringBuilder("""
                    WHERE b.college_id = ? AND b.booking_status NOT IN ('DRAFT', 'CANCELLED', 'REJECTED', 'EXPIRED')
                    """);
            List<Object> params = new ArrayList<>();
            params.add(actor.orgId());
            if (actor.isCoordinator()) {
                where.append(" AND b.department_id = ?");
                params.add(actor.departmentId());
            }
            if (filterId != null) {
                where.append(" AND b.id = ?");
                params.add(filterId);
            }
            List<AuthorizedRecipientOption> indReps = jdbc.sql("""
                    SELECT u.id AS user_id, reg.display_name, r.code AS role_code, o.name AS org_name,
                           b.id AS ctx_id, b.booking_reference AS ctx_ref, opp.title AS ctx_title
                    FROM bookings b
                    JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                    JOIN account_registrations reg ON reg.organization_id = b.industry_id AND reg.verified_at IS NOT NULL
                    JOIN users u ON u.id = reg.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    JOIN user_roles ur ON ur.user_id = u.id
                    JOIN roles r ON r.id = ur.role_id
                    JOIN organizations o ON o.id = b.industry_id AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                    LEFT JOIN industry_staff ist ON ist.industry_id = b.industry_id AND ist.user_id = u.id AND ist.role_code = r.code AND ist.is_active = TRUE
                    """ + where + " AND (r.code = 'INDUSTRY_ADMIN' OR (r.code = 'INDUSTRY_SUPERVISOR' AND ist.user_id IS NOT NULL)) ORDER BY b.id DESC")
                    .params(params.toArray())
                    .query((r, n) -> mapRecipientOption(r, ConversationContextType.BOOKING, "Partner industry")).list();
            out.addAll(indReps);

            List<AuthorizedRecipientOption> students = jdbc.sql("""
                    SELECT u.id AS user_id, reg.display_name, 'STUDENT' AS role_code, o.name AS org_name,
                           b.id AS ctx_id, b.booking_reference AS ctx_ref, opp.title AS ctx_title
                    FROM bookings b
                    JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                    JOIN booking_participants bp ON bp.booking_id = b.id AND bp.is_active = TRUE
                    JOIN users u ON u.id = bp.student_user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    JOIN account_registrations reg ON reg.organization_id = b.college_id AND reg.user_id = u.id AND reg.verified_at IS NOT NULL
                    JOIN organizations o ON o.id = b.college_id
                    """ + where + " ORDER BY b.id DESC, reg.display_name ASC")
                    .params(params.toArray())
                    .query((r, n) -> mapRecipientOption(r, ConversationContextType.BOOKING, "Booking participant")).list();
            out.addAll(students);
        } else {
            StringBuilder where = new StringBuilder("""
                    WHERE b.industry_id = ? AND b.booking_status NOT IN ('DRAFT', 'CANCELLED', 'REJECTED', 'EXPIRED')
                    """);
            List<Object> params = new ArrayList<>();
            params.add(actor.orgId());
            if (actor.isMentor()) {
                where.append("""
                         AND EXISTS (
                             SELECT 1 FROM session_mentor_assignments sma
                             WHERE sma.session_id = b.session_id AND sma.mentor_user_id = ? AND sma.is_active = TRUE
                         )
                        """);
                params.add(actor.userId());
            }
            if (filterId != null) {
                where.append(" AND b.id = ?");
                params.add(filterId);
            }
            List<AuthorizedRecipientOption> colReps = jdbc.sql("""
                    SELECT u.id AS user_id, reg.display_name, r.code AS role_code, o.name AS org_name,
                           b.id AS ctx_id, b.booking_reference AS ctx_ref, opp.title AS ctx_title
                    FROM bookings b
                    JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                    JOIN account_registrations reg ON reg.organization_id = b.college_id AND reg.verified_at IS NOT NULL
                    JOIN users u ON u.id = reg.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    JOIN user_roles ur ON ur.user_id = u.id
                    JOIN roles r ON r.id = ur.role_id
                    JOIN organizations o ON o.id = b.college_id AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                    LEFT JOIN college_faculty_coordinators fc ON fc.user_id = u.id AND fc.college_id = b.college_id AND fc.is_active = TRUE
                    """ + where + """
                     AND (r.code = 'COLLEGE_ADMIN' OR (r.code = 'FACULTY_COORDINATOR' AND fc.department_id = b.department_id))
                    ORDER BY b.id DESC
                    """).params(params.toArray())
                    .query((r, n) -> mapRecipientOption(r, ConversationContextType.BOOKING, "College booking contact")).list();
            out.addAll(colReps);
        }
    }

    private void collectParticipationRecipients(ActorScope actor, Long filterId, List<AuthorizedRecipientOption> out) {
        if (!actor.isStudent()) {
            return;
        }
        String extra = filterId == null ? "" : " AND pr.id = " + filterId;
        List<AuthorizedRecipientOption> collegeReps = jdbc.sql("""
                SELECT u.id AS user_id, reg.display_name, r.code AS role_code, o.name AS org_name,
                       pr.id AS ctx_id, CONCAT('PR-', pr.id) AS ctx_ref, opp.title AS ctx_title
                FROM participation_requests pr
                JOIN industry_opportunities opp ON opp.id = pr.opportunity_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = pr.student_user_id AND sp.college_id = pr.college_id
                JOIN account_registrations reg ON reg.organization_id = pr.college_id AND reg.verified_at IS NOT NULL
                JOIN users u ON u.id = reg.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                JOIN organizations o ON o.id = pr.college_id AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                LEFT JOIN college_faculty_coordinators fc ON fc.user_id = u.id AND fc.college_id = pr.college_id AND fc.is_active = TRUE
                WHERE pr.student_user_id = ? AND pr.status IN ('SUBMITTED', 'UNDER_REVIEW', 'NOMINATED', 'APPROVED')
                  AND (r.code = 'COLLEGE_ADMIN' OR (r.code = 'FACULTY_COORDINATOR' AND fc.department_id = sp.department_id))
                """ + extra + " ORDER BY pr.id DESC").param(actor.userId())
                .query((r, n) -> mapRecipientOption(r, ConversationContextType.PARTICIPATION_REQUEST, "College request reviewer")).list();
        out.addAll(collegeReps);
    }

    private void collectOpportunityRecipients(ActorScope actor, Long filterId, List<AuthorizedRecipientOption> out) {
        if (!actor.isCollegeStaff()) {
            return;
        }
        String extra = filterId == null ? "" : " AND opp.id = " + filterId;
        List<AuthorizedRecipientOption> indReps = jdbc.sql("""
                SELECT u.id AS user_id, reg.display_name, r.code AS role_code, o.name AS org_name,
                       opp.id AS ctx_id, CONCAT('OPP-', opp.id) AS ctx_ref, opp.title AS ctx_title
                FROM industry_opportunities opp
                JOIN organizations o ON o.id = opp.industry_id AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN account_registrations reg ON reg.organization_id = opp.industry_id AND reg.verified_at IS NOT NULL
                JOIN users u ON u.id = reg.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN industry_staff ist ON ist.industry_id = opp.industry_id AND ist.user_id = u.id AND ist.role_code = r.code AND ist.is_active = TRUE
                WHERE opp.status = 'PUBLISHED'
                  AND (r.code = 'INDUSTRY_ADMIN' OR (r.code = 'INDUSTRY_SUPERVISOR' AND ist.user_id IS NOT NULL))
                """ + extra + " ORDER BY opp.id DESC, r.code ASC LIMIT 50")
                .query((r, n) -> mapRecipientOption(r, ConversationContextType.OPPORTUNITY, "Hosting industry")).list();
        out.addAll(indReps);
    }

    private List<ConversationParticipant> loadParticipants(long conversationId) {
        return jdbc.sql("""
                SELECT cm.user_id, COALESCE(reg.display_name, u.email_normalized) AS display_name,
                       cm.role_code, o.name AS organization_name
                FROM conversation_members cm
                JOIN users u ON u.id = cm.user_id
                LEFT JOIN organizations o ON o.id = cm.organization_id
                LEFT JOIN account_registrations reg ON reg.user_id = cm.user_id AND reg.organization_id = cm.organization_id
                WHERE cm.conversation_id = ?
                ORDER BY cm.joined_at ASC, cm.user_id ASC
                """).param(conversationId)
                .query((r, n) -> new ConversationParticipant(
                        r.getLong("user_id"),
                        r.getString("display_name"),
                        humanRole(r.getString("role_code")),
                        r.getString("organization_name"))).list();
    }

    private Optional<ConversationMessage> findExistingByClientRequest(long actorId, long conversationId, String clientReqId) {
        return jdbc.sql("""
                SELECT m.id, m.conversation_id, m.sender_user_id,
                       COALESCE(reg.display_name, u.email_normalized) AS sender_name,
                       cm.role_code AS sender_role_code, m.body,
                       DATE_FORMAT(m.created_at, '%Y-%m-%dT%H:%i:%sZ') AS sent_at,
                       NULL AS read_at
                FROM messages m
                JOIN users u ON u.id = m.sender_user_id
                JOIN conversation_members cm ON cm.conversation_id = m.conversation_id AND cm.user_id = m.sender_user_id
                LEFT JOIN account_registrations reg ON reg.user_id = m.sender_user_id AND reg.organization_id = cm.organization_id
                WHERE m.conversation_id = ? AND m.sender_user_id = ? AND m.client_request_id = ?
                """).params(conversationId, actorId, clientReqId)
                .query((r, n) -> mapMessageRow(r, actorId)).optional();
    }

    private ConversationMessage loadMessageById(long actorId, long conversationId, long msgId) {
        return jdbc.sql("""
                SELECT m.id, m.conversation_id, m.sender_user_id,
                       COALESCE(reg.display_name, u.email_normalized) AS sender_name,
                       cm.role_code AS sender_role_code, m.body,
                       DATE_FORMAT(m.created_at, '%Y-%m-%dT%H:%i:%sZ') AS sent_at,
                       NULL AS read_at
                FROM messages m
                JOIN users u ON u.id = m.sender_user_id
                JOIN conversation_members cm ON cm.conversation_id = m.conversation_id AND cm.user_id = m.sender_user_id
                LEFT JOIN account_registrations reg ON reg.user_id = m.sender_user_id AND reg.organization_id = cm.organization_id
                WHERE m.conversation_id = ? AND m.id = ?
                """).params(conversationId, msgId)
                .query((r, n) -> mapMessageRow(r, actorId)).single();
    }

    private ActorScope requirePortalActor(String portal, long actorId) {
        ActorScope actor = requireVerifiedNonAdminActor(actorId);
        boolean matches = switch (portal) {
            case "student" -> actor.isStudent();
            case "college" -> actor.isCollegeStaff();
            case "industry" -> actor.isIndustryStaff();
            default -> false;
        };
        if (!matches) {
            throw new ResponseStatusException(FORBIDDEN, "Role is not permitted on this messaging portal.");
        }
        return actor;
    }

    private ActorScope requireVerifiedNonAdminActor(long actorId) {
        List<ActorRow> rows = jdbc.sql("""
                SELECT r.code, a.organization_id, COALESCE(reg.display_name, u.email_normalized) AS display_name,
                       CASE WHEN d.is_active = TRUE THEN fc.department_id ELSE NULL END AS coord_dept_id
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                LEFT JOIN account_registrations reg ON reg.user_id = u.id AND reg.organization_id = o.id
                LEFT JOIN college_faculty_coordinators fc
                    ON fc.user_id = u.id AND fc.college_id = o.id AND fc.is_active = TRUE
                LEFT JOIN college_departments d
                    ON d.id = fc.department_id AND d.college_id = o.id
                LEFT JOIN industry_staff ist
                    ON ist.industry_id = o.id AND ist.user_id = u.id AND ist.role_code = r.code AND ist.is_active = TRUE
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND r.code <> 'PLATFORM_ADMIN'
                  AND ((r.code = 'STUDENT' AND o.kind = 'COLLEGE')
                       OR (r.code = 'COLLEGE_ADMIN' AND o.kind = 'COLLEGE')
                       OR (r.code = 'FACULTY_COORDINATOR' AND o.kind = 'COLLEGE' AND d.is_active = TRUE)
                       OR (r.code = 'INDUSTRY_ADMIN' AND o.kind = 'INDUSTRY')
                       OR (r.code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR') AND o.kind = 'INDUSTRY' AND ist.user_id IS NOT NULL))
                """).param(actorId).query((r, n) -> new ActorRow(
                r.getString("code"), r.getLong("organization_id"),
                r.getString("display_name"), r.getObject("coord_dept_id", Long.class))).list();
        if (rows.isEmpty()) {
            throw new ResponseStatusException(FORBIDDEN, "Active verified non-admin organization account required.");
        }
        ActorRow selected = rows.stream()
                .filter(r -> !"FACULTY_COORDINATOR".equals(r.code()) && !"INDUSTRY_MENTOR".equals(r.code()))
                .findFirst().orElse(rows.get(0));
        if ("FACULTY_COORDINATOR".equals(selected.code()) && selected.deptId() == null) {
            throw new ResponseStatusException(FORBIDDEN, "Active department assignment required.");
        }
        return new ActorScope(actorId, selected.orgId(), selected.code(), selected.displayName(), selected.deptId());
    }

    private RecipientScope loadVerifiedNonAdminRecipient(long recipientId) {
        List<ActorRow> rows = jdbc.sql("""
                SELECT r.code, a.organization_id, COALESCE(reg.display_name, u.email_normalized) AS display_name,
                       CASE WHEN d.is_active = TRUE THEN fc.department_id ELSE sp.department_id END AS dept_id
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                LEFT JOIN account_registrations reg ON reg.user_id = u.id AND reg.organization_id = o.id
                LEFT JOIN college_faculty_coordinators fc
                    ON fc.user_id = u.id AND fc.college_id = o.id AND fc.is_active = TRUE
                LEFT JOIN college_departments d ON d.id = fc.department_id AND d.college_id = o.id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = u.id AND sp.college_id = o.id
                LEFT JOIN industry_staff ist
                    ON ist.industry_id = o.id AND ist.user_id = u.id AND ist.role_code = r.code AND ist.is_active = TRUE
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND r.code <> 'PLATFORM_ADMIN'
                  AND ((r.code IN ('STUDENT', 'COLLEGE_ADMIN') AND o.kind = 'COLLEGE')
                       OR (r.code = 'FACULTY_COORDINATOR' AND o.kind = 'COLLEGE' AND d.is_active = TRUE)
                       OR (r.code = 'INDUSTRY_ADMIN' AND o.kind = 'INDUSTRY')
                       OR (r.code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR') AND o.kind = 'INDUSTRY' AND ist.user_id IS NOT NULL))
                """).param(recipientId).query((r, n) -> new ActorRow(
                r.getString("code"), r.getLong("organization_id"),
                r.getString("display_name"), r.getObject("dept_id", Long.class))).list();
        if (rows.isEmpty()) {
            throw new ResponseStatusException(FORBIDDEN, "Selected recipient does not have an active verified account.");
        }
        ActorRow selected = rows.get(0);
        return new RecipientScope(recipientId, selected.orgId(), selected.code(), selected.deptId());
    }

    private void requireMentorAssigned(long mentorUserId, long sessionId) {
        boolean assigned = jdbc.sql("""
                SELECT COUNT(*) FROM session_mentor_assignments
                WHERE session_id = ? AND mentor_user_id = ? AND is_active = TRUE
                """).params(sessionId, mentorUserId).query(Long.class).single() > 0;
        if (!assigned) {
            throw new ResponseStatusException(FORBIDDEN, "Mentor is not actively assigned to this session.");
        }
    }

    private static String extraMembershipScopeSql(ActorScope actor) {
        if (actor.isCoordinator()) {
            return " AND c.college_id = ? AND c.department_id = ?";
        }
        if (actor.isStudent()) {
            return """
                     AND NOT (
                         c.context_type = 'BOOKING'
                         AND EXISTS (
                             SELECT 1 FROM bookings b
                             WHERE b.id = c.context_id AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                               AND NOT EXISTS (
                                   SELECT 1 FROM booking_participants bp
                                   WHERE bp.booking_id = b.id AND bp.student_user_id = ? AND bp.is_active = TRUE
                               )
                         )
                     )
                    """;
        }
        if (actor.isMentor()) {
            return """
                     AND c.industry_id = ? AND c.session_id IS NOT NULL
                     AND EXISTS (
                         SELECT 1 FROM session_mentor_assignments sma
                         WHERE sma.session_id = c.session_id AND sma.mentor_user_id = ? AND sma.is_active = TRUE
                     )
                    """;
        }
        return "";
    }

    private static void addExtraMembershipScopeParams(ActorScope actor, List<Object> params) {
        if (actor.isCoordinator()) {
            params.add(actor.orgId());
            params.add(actor.departmentId());
        } else if (actor.isStudent()) {
            params.add(actor.userId());
        } else if (actor.isMentor()) {
            params.add(actor.orgId());
            params.add(actor.userId());
        }
    }

    private static ConversationRow conversationRow(ResultSet r, int ignored) throws SQLException {
        return new ConversationRow(
                r.getLong("id"), r.getString("subject"),
                ConversationContextType.valueOf(r.getString("context_type")),
                r.getLong("context_id"), r.getString("context_reference"), r.getString("context_title"),
                r.getObject("college_id", Long.class), r.getObject("department_id", Long.class),
                r.getObject("industry_id", Long.class), r.getObject("session_id", Long.class),
                r.getString("last_message_preview"), r.getString("last_message_at"),
                r.getLong("unread_count"));
    }

    private static ConversationMessage mapMessageRow(ResultSet r, long actorId) throws SQLException {
        long senderId = r.getLong("sender_user_id");
        return new ConversationMessage(
                r.getLong("id"), r.getLong("conversation_id"), senderId,
                r.getString("sender_name"), humanRole(r.getString("sender_role_code")),
                r.getString("body"), r.getString("sent_at"), r.getString("read_at"),
                senderId == actorId);
    }

    private static AuthorizedRecipientOption mapRecipientOption(ResultSet r, ConversationContextType ctxType, String hint)
            throws SQLException {
        return new AuthorizedRecipientOption(
                r.getLong("user_id"), r.getString("display_name"), humanRole(r.getString("role_code")),
                r.getString("org_name"), hint, ctxType, r.getLong("ctx_id"),
                r.getString("ctx_ref"), r.getString("ctx_title"));
    }

    private static String portalMessagesPath(String roleCode) {
        return switch (roleCode) {
            case "STUDENT" -> "/student/messages";
            case "COLLEGE_ADMIN", "FACULTY_COORDINATOR" -> "/college/messages";
            default -> "/industry/messages";
        };
    }

    private static boolean isCollegeRole(String code) {
        return "COLLEGE_ADMIN".equals(code) || "FACULTY_COORDINATOR".equals(code);
    }

    private static boolean isIndustryRole(String code) {
        return "INDUSTRY_ADMIN".equals(code) || "INDUSTRY_SUPERVISOR".equals(code) || "INDUSTRY_MENTOR".equals(code);
    }

    private static String humanRole(String code) {
        return switch (code) {
            case "STUDENT" -> "Student";
            case "COLLEGE_ADMIN" -> "College Admin";
            case "FACULTY_COORDINATOR" -> "Faculty Coordinator";
            case "INDUSTRY_ADMIN" -> "Industry Admin";
            case "INDUSTRY_SUPERVISOR" -> "Industry Supervisor";
            case "INDUSTRY_MENTOR" -> "Industry Mentor";
            default -> code;
        };
    }

    private static String parseContextFilter(String raw) {
        if (raw == null || raw.isBlank()) return "";
        try {
            return ConversationContextType.valueOf(raw.strip().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported conversation context type filter.");
        }
    }

    private static String validateText(String raw, int min, int max, String label) {
        String cleaned = raw == null ? null : raw.replace("\0", "").strip();
        if (cleaned == null || cleaned.length() < min || cleaned.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST, label + " must be between " + min + " and " + max + " characters.");
        }
        return cleaned;
    }

    private static String cleanOptional(String raw, int max) {
        if (raw == null || raw.isBlank()) return null;
        String cleaned = raw.strip();
        if (cleaned.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST, "clientRequestId must be " + max + " characters or fewer.");
        }
        return cleaned;
    }

    private static String normalizedSearch(String raw) {
        return raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
    }

    private static int clampPage(int page) {
        if (page < 0) throw new ResponseStatusException(BAD_REQUEST, "Page index must not be negative.");
        return page;
    }

    private static int clampSize(int size, int defaultSize) {
        return size <= 0 ? defaultSize : Math.min(size, 100);
    }

    private record ActorRow(String code, long orgId, String displayName, Long deptId) {}
    private record ActorScope(long userId, long orgId, String roleCode, String displayName, Long departmentId) {
        boolean isStudent() { return "STUDENT".equals(roleCode); }
        boolean isCoordinator() { return "FACULTY_COORDINATOR".equals(roleCode); }
        boolean isCollegeStaff() { return isCollegeRole(roleCode); }
        boolean isMentor() { return "INDUSTRY_MENTOR".equals(roleCode); }
        boolean isIndustryStaff() { return isIndustryRole(roleCode); }
    }
    private record RecipientScope(long userId, long orgId, String roleCode, Long departmentId) {}
    private record MemberBrief(long userId, String roleCode) {}
    private record ConversationRow(
            long id, String subject, ConversationContextType contextType, long contextId,
            String contextReference, String contextTitle,
            Long collegeId, Long departmentId, Long industryId, Long sessionId,
            String lastMessagePreview, String lastMessageAt, long unreadCount) {}
    private record BookingCtx(
            long id, String reference, String oppTitle, long collegeId, Long departmentId,
            long industryId, long sessionId, String status) {}
    private record ParticipationCtx(
            long id, long opportunityId, String oppTitle, Long sessionId, long industryId,
            long collegeId, long studentUserId, String status, Long departmentId) {}
    private record OpportunityCtx(long id, long industryId, String title, String status) {}
    private record AuthorizedContext(
            Long collegeId, Long departmentId, Long industryId, Long sessionId,
            String contextReference, String contextTitle, long recipientOrgId, String recipientRoleCode) {}
}
