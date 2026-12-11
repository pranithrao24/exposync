package com.exposync.messaging;

import java.util.List;

public final class MessagingModels {
    private MessagingModels() {}

    public static final int MAX_MESSAGE_LENGTH = 2000;

    public enum ConversationContextType {
        BOOKING,
        PARTICIPATION_REQUEST,
        OPPORTUNITY
    }

    public enum ConversationStatus {
        ACTIVE,
        ARCHIVED
    }

    public record ConversationParticipant(
            long userId,
            String displayName,
            String roleLabel,
            String organizationName) {}

    public record ConversationSummary(
            long id,
            String subject,
            ConversationContextType contextType,
            long contextId,
            String contextReference,
            String contextTitle,
            List<ConversationParticipant> participants,
            String lastMessagePreview,
            String lastMessageAt,
            long unreadCount) {}

    public record ConversationMessage(
            long id,
            long conversationId,
            long senderUserId,
            String senderName,
            String senderRoleLabel,
            String body,
            String sentAt,
            String readAt,
            boolean ownMessage) {}

    public record AuthorizedRecipientOption(
            long userId,
            String displayName,
            String roleLabel,
            String organizationName,
            String scopeHint,
            ConversationContextType contextType,
            long contextId,
            String contextReference,
            String contextTitle) {}

    public record ConversationFilterParams(
            String search,
            String contextType,
            boolean unreadOnly,
            int page,
            int size) {}

    public record CreateConversationCommand(
            long recipientUserId,
            ConversationContextType contextType,
            long contextId,
            String subject,
            String initialMessage,
            String clientRequestId) {}

    public record MessagingUnreadSummary(
            long unreadConversationsCount,
            long unreadMessagesCount) {}

    public record MarkConversationReadResult(
            long conversationId,
            Long lastReadMessageId,
            String lastReadAt,
            long unreadCount) {}

    public record MessagePage<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages) {}
}
