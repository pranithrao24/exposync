import axios from 'axios'
import { authorized } from '../context/authSession'
import type {
  AuthorizedRecipientOption,
  ConversationFilterParams,
  ConversationMessage,
  ConversationSummary,
  MarkConversationReadResult,
  MessagePage,
  MessageServiceResult,
  MessagingPortal,
  MessagingUnreadSummary,
  NewConversationFormValues,
} from '../types/message'
import { buildApiQuery } from './serviceHelpers'

function isMissingMessagingEndpoint(failure: unknown): boolean {
  if (!axios.isAxiosError(failure)) return false
  const status = failure.response?.status
  if (status === 501) return true
  if (status !== 404) return false
  const data = failure.response?.data as { message?: unknown } | undefined
  if (typeof data?.message === 'string' && data.message.startsWith('No static resource')) {
    return true
  }
  return false
}

function createClientRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `req-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

export async function listConversations(
  portal: MessagingPortal,
  filters: ConversationFilterParams,
): Promise<MessageServiceResult<MessagePage<ConversationSummary>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    contextType: filters.contextType,
    unreadOnly: filters.unreadOnly ? 'true' : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<MessagePage<ConversationSummary>>(
      'get',
      `/${portal}/messages/conversations${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingMessagingEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Messaging conversation directory endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listAuthorizedRecipients(
  portal: MessagingPortal,
): Promise<MessageServiceResult<AuthorizedRecipientOption[]>> {
  try {
    const data = await authorized<AuthorizedRecipientOption[]>(
      'get',
      `/${portal}/messages/recipients`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingMessagingEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Authorized recipient discovery endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getMessagingUnreadCount(
  portal: MessagingPortal,
): Promise<MessageServiceResult<MessagingUnreadSummary>> {
  try {
    const data = await authorized<MessagingUnreadSummary>(
      'get',
      `/${portal}/messages/unread-count`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingMessagingEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Messaging unread count endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getConversationSummary(
  conversationId: number,
): Promise<MessageServiceResult<ConversationSummary>> {
  try {
    const data = await authorized<ConversationSummary>(
      'get',
      `/messages/conversations/${conversationId}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingMessagingEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Conversation detail endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listConversationMessages(
  conversationId: number,
  page: number,
  size: number,
): Promise<MessageServiceResult<MessagePage<ConversationMessage>>> {
  const query = buildApiQuery({ page, size })
  try {
    const data = await authorized<MessagePage<ConversationMessage>>(
      'get',
      `/messages/conversations/${conversationId}/messages${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingMessagingEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Conversation messages endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function createConversation(
  portal: MessagingPortal,
  values: NewConversationFormValues,
  clientRequestId = createClientRequestId(),
): Promise<MessageServiceResult<ConversationSummary>> {
  try {
    const data = await authorized<ConversationSummary>(
      'post',
      `/${portal}/messages/conversations`,
      {
        recipientUserId: Number(values.recipientUserId),
        contextType: values.contextType,
        contextId: Number(values.contextId),
        subject: values.subject.trim(),
        initialMessage: values.initialMessage.trim(),
        clientRequestId,
      },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingMessagingEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Conversation creation endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function sendMessage(
  conversationId: number,
  body: string,
  clientRequestId = createClientRequestId(),
): Promise<MessageServiceResult<ConversationMessage>> {
  try {
    const data = await authorized<ConversationMessage>(
      'post',
      `/messages/conversations/${conversationId}/messages`,
      {
        body: body.trim(),
        clientRequestId,
      },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingMessagingEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Send message endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function markConversationRead(
  conversationId: number,
): Promise<MessageServiceResult<MarkConversationReadResult>> {
  try {
    const data = await authorized<MarkConversationReadResult>(
      'post',
      `/messages/conversations/${conversationId}/read`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingMessagingEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Mark conversation read endpoint is not available yet.' }
    }
    throw failure
  }
}
