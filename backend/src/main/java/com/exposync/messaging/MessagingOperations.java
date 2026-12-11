package com.exposync.messaging;

import com.exposync.messaging.MessagingModels.*;

import java.util.List;

public interface MessagingOperations {
    MessagePage<ConversationSummary> listConversations(String portal, long actorId, ConversationFilterParams filters);

    List<AuthorizedRecipientOption> listAuthorizedRecipients(String portal, long actorId, String contextType, Long contextId);

    ConversationSummary createConversation(String portal, long actorId, CreateConversationCommand command);

    MessagingUnreadSummary getUnreadSummary(String portal, long actorId);

    ConversationSummary getConversation(long actorId, long conversationId);

    MessagePage<ConversationMessage> listConversationMessages(long actorId, long conversationId, int page, int size);

    ConversationMessage sendMessage(long actorId, long conversationId, String body, String clientRequestId);

    MarkConversationReadResult markConversationRead(long actorId, long conversationId);
}
