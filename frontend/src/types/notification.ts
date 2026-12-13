export const NOTIFICATION_TYPES = [
  'ACCOUNT_VERIFICATION',
  'STUDENT_APPROVAL',
  'ORGANIZATION_APPROVAL',
  'PARTICIPATION_REQUEST',
  'CUSTOM_REQUEST',
  'BOOKING_CONFIRMATION',
  'PAYMENT_UPDATE',
  'UPCOMING_SESSION',
  'ATTENDANCE',
  'PROJECT_ASSIGNMENT',
  'SUBMISSION_FEEDBACK',
  'ASSESSMENT_RESULT',
  'CERTIFICATE_ISSUANCE',
  'INCOMING_MESSAGE',
  'SUBSCRIPTION_UPDATE',
  'REVIEW_MODERATION',
] as const

export type NotificationType = (typeof NOTIFICATION_TYPES)[number]

export type NotificationRecord = {
  id: number
  type: NotificationType
  title: string
  description: string
  createdAt: string
  readAt: string | null
  read: boolean
  targetPath: string | null
  targetLabel: string | null
}

export type NotificationFilterParams = {
  type: NotificationType | ''
  unreadOnly: boolean
  page: number
  size: number
}

export type NotificationSummary = {
  unreadCount: number
  recent: NotificationRecord[]
}

export type NotificationPage<T> = {
  items: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export type MarkAllReadResponse = {
  markedCount: number
}

export type NotificationServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

export type NotificationPortal = 'student' | 'college' | 'industry' | 'admin'

export function resolveSafeNotificationRoute(
  targetPath: string | null | undefined,
  portal: NotificationPortal,
): string | null {
  if (!targetPath) return null
  const trimmed = targetPath.trim()
  if (!trimmed.startsWith('/') || trimmed.startsWith('//')) return null
  if (/[\r\n]/.test(trimmed)) return null
  const portalRoot = `/portals/${portal}`
  if (trimmed === portalRoot || trimmed.startsWith(`${portalRoot}/`)) {
    return trimmed
  }
  return null
}
