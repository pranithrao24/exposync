package com.exposync.notification;

import java.util.List;

public final class NotificationModels {
    private NotificationModels() {}

    public enum NotificationType {
        ACCOUNT_VERIFICATION,
        STUDENT_APPROVAL,
        ORGANIZATION_APPROVAL,
        PARTICIPATION_REQUEST,
        CUSTOM_REQUEST,
        BOOKING_CONFIRMATION,
        PAYMENT_UPDATE,
        UPCOMING_SESSION,
        ATTENDANCE,
        PROJECT_ASSIGNMENT,
        SUBMISSION_FEEDBACK,
        ASSESSMENT_RESULT,
        CERTIFICATE_ISSUANCE,
        INCOMING_MESSAGE,
        SUBSCRIPTION_UPDATE,
        REVIEW_MODERATION
    }

    public record NotificationRecord(
            long id,
            NotificationType type,
            String title,
            String description,
            String createdAt,
            String readAt,
            boolean read,
            String targetPath,
            String targetLabel) {}

    public record NotificationSummary(
            long unreadCount,
            List<NotificationRecord> recent) {}

    public record NotificationFilterParams(
            String type,
            boolean unreadOnly,
            int page,
            int size) {}

    public record NotificationPage<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages) {}

    public record MarkAllReadResponse(int markedCount) {}
}
