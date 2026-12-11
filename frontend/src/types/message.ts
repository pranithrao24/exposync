import type { FieldErrors } from './opportunity'

export const CONVERSATION_CONTEXT_TYPES = [
  'BOOKING',
  'CUSTOM_REQUEST',
  'PROJECT',
  'OPPORTUNITY',
] as const
export type ConversationContextType = (typeof CONVERSATION_CONTEXT_TYPES)[number]

export const MAX_MESSAGE_LENGTH = 2000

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
  subject: string
  initialMessage: string
}

export const DEFAULT_NEW_CONVERSATION_FORM: NewConversationFormValues = {
  recipientUserId: '',
  contextType: 'BOOKING',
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
  const subject = values.subject.trim()
  if (subject.length < 3 || subject.length > 160) {
    errors.subject = 'Conversation subject must be between 3 and 160 characters.'
  }
  const bodyError = validateMessageBody(values.initialMessage)
  if (bodyError) {
    errors.initialMessage = bodyError
  }
  return errors
}
