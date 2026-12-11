import type {
  AuthorizedRecipientOption,
  ConversationFilterParams,
  ConversationMessage,
  ConversationSummary,
  MessagePage,
  MessageServiceResult,
  NewConversationFormValues,
} from '../types/message'

const PENDING_MESSAGING_API =
  'Messaging endpoints are pending from Developer 1. Conversation history, authorized recipient discovery and sending remain disabled until backend endpoints are published.'

export async function listConversations(
  portal: 'student' | 'college' | 'industry',
  filters: ConversationFilterParams,
): Promise<MessageServiceResult<MessagePage<ConversationSummary>>> {
  void portal
  void filters
  return { status: 'unavailable', reason: PENDING_MESSAGING_API }
}

export async function listAuthorizedRecipients(
  portal: 'student' | 'college' | 'industry',
): Promise<MessageServiceResult<AuthorizedRecipientOption[]>> {
  void portal
  return { status: 'unavailable', reason: PENDING_MESSAGING_API }
}

export async function listConversationMessages(
  conversationId: number,
  page: number,
  size: number,
): Promise<MessageServiceResult<MessagePage<ConversationMessage>>> {
  void conversationId
  void page
  void size
  return { status: 'unavailable', reason: PENDING_MESSAGING_API }
}

export async function createConversation(
  portal: 'student' | 'college' | 'industry',
  values: NewConversationFormValues,
): Promise<MessageServiceResult<ConversationSummary>> {
  void portal
  void values
  return { status: 'unavailable', reason: PENDING_MESSAGING_API }
}

export async function sendMessage(
  conversationId: number,
  body: string,
): Promise<MessageServiceResult<ConversationMessage>> {
  void conversationId
  void body
  return { status: 'unavailable', reason: PENDING_MESSAGING_API }
}

export async function markConversationRead(
  conversationId: number,
): Promise<MessageServiceResult<void>> {
  void conversationId
  return { status: 'unavailable', reason: PENDING_MESSAGING_API }
}
