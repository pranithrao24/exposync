import type { FieldErrors } from './opportunity'

export const CONVERSATION_CONTEXT_TYPES = [
  'BOOKING',
  'PARTICIPATION_REQUEST',
  'OPPORTUNITY',
] as const
export type ConversationContextType = (typeof CONVERSATION_CONTEXT_TYPES)[number]

export const MAX_MESSAGE_LENGTH = 2000
export const MAX_CONVERSATION_SUBJECT_LENGTH = 160

export type ConversationParticipant = {
  userId: number
  displayName: string
  roleLabel: string
  organizationName: string | null
}

export type ConversationSummary = {
  id: number
  subject: string
  contextType: ConversationContextType | null
  contextId: number
  contextReference: string | null
  contextTitle: string | null
  participants: ConversationParticipant[]
  lastMessagePreview: string | null
  lastMessageAt: string | null
  unreadCount: number
}

export type ConversationMessage = {
  id: number
  conversationId: number
  senderUserId: number
  senderName: string
  senderRoleLabel: string
  body: string
  sentAt: string
  readAt: string | null
  ownMessage: boolean
}

export type AuthorizedRecipientOption = {
  userId: number
  displayName: string
  roleLabel: string
  organizationName: string | null
  scopeHint: string
  contextType: ConversationContextType
  contextId: number
  contextReference: string | null
  contextTitle: string | null
}

export type MessagingUnreadSummary = {
  unreadConversationsCount: number
  unreadMessagesCount: number
}

export type MarkConversationReadResult = {
  conversationId: number
  lastReadMessageId: number | null
  lastReadAt: string | null
  unreadCount: number
}

export type ConversationFilterParams = {
  search: string
  contextType: ConversationContextType | ''
  unreadOnly: boolean
  page: number
  size: number
}

export type NewConversationFormValues = {
  recipientUserId: string
  contextType: ConversationContextType | ''
  contextId: string
  subject: string
  initialMessage: string
}

export const DEFAULT_NEW_CONVERSATION_FORM: NewConversationFormValues = {
  recipientUserId: '',
  contextType: 'BOOKING',
  contextId: '',
  subject: '',
  initialMessage: '',
}

export type MessagePage<T> = {
  items: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export type MessageServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

export type MessagingPortal = 'student' | 'college' | 'industry'

export function canAccessMessagingPortal(roles: readonly string[]): boolean {
  return !roles.includes('PLATFORM_ADMIN')
}

export function canStudentMessageContext(contextType: ConversationContextType): boolean {
  return contextType === 'BOOKING' || contextType === 'PARTICIPATION_REQUEST'
}

export function validateMessageBody(body: string): string | null {
  const trimmed = body.trim()
  if (!trimmed) return 'Enter a message before sending.'
  if (trimmed.length > MAX_MESSAGE_LENGTH) {
    return `Messages must be ${MAX_MESSAGE_LENGTH} characters or fewer.`
  }
  return null
}

export function validateNewConversationForm(
  values: NewConversationFormValues,
): FieldErrors<NewConversationFormValues> {
  const errors: FieldErrors<NewConversationFormValues> = {}
  if (!values.recipientUserId.trim()) {
    errors.recipientUserId = 'Select an authorized recipient.'
  }
  if (!values.contextType || !CONVERSATION_CONTEXT_TYPES.includes(values.contextType)) {
    errors.contextType = 'Select a valid workflow context.'
  }
  const contextIdNum = Number(values.contextId)
  if (!values.contextId.trim() || !Number.isInteger(contextIdNum) || contextIdNum <= 0) {
    errors.contextId = 'Select a recipient with a valid workflow context ID.'
  }
  const subject = values.subject.trim()
  if (subject.length < 3 || subject.length > MAX_CONVERSATION_SUBJECT_LENGTH) {
    errors.subject = `Conversation subject must be between 3 and ${MAX_CONVERSATION_SUBJECT_LENGTH} characters.`
  }
  const bodyError = validateMessageBody(values.initialMessage)
  if (bodyError) {
    errors.initialMessage = bodyError
  }
  return errors
}
