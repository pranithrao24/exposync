package com.exposync.notification;

import com.exposync.notification.NotificationModels.NotificationType;

import java.util.Collection;

public interface NotificationEventSink {
    NotificationEventSink NOOP = new NotificationEventSink() {
        @Override
        public void emit(long recipientUserId, String eventKey, NotificationType type,
                         String title, String description, String targetPath, String targetLabel) {}

        @Override
        public void emitToUsers(Collection<Long> recipientUserIds, String eventKey, NotificationType type,
                                String title, String description, String targetPath, String targetLabel) {}
    };

    void emit(long recipientUserId, String eventKey, NotificationType type,
              String title, String description, String targetPath, String targetLabel);

    void emitToUsers(Collection<Long> recipientUserIds, String eventKey, NotificationType type,
                     String title, String description, String targetPath, String targetLabel);
}
