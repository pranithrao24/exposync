package com.exposync.notification;

import com.exposync.notification.NotificationModels.*;

public interface NotificationOperations {
    NotificationSummary getSummary(long actorId);

    NotificationPage<NotificationRecord> listNotifications(long actorId, NotificationFilterParams filters);

    NotificationRecord markRead(long actorId, long notificationId);

    MarkAllReadResponse markAllRead(long actorId);
}
