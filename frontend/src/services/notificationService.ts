import type {
  NotificationFilterParams,
  NotificationPage,
  NotificationRecord,
  NotificationServiceResult,
  NotificationSummary,
} from '../types/notification'

const PENDING_NOTIFICATION_API =
  'In-app notification endpoints are pending from Developer 1. Unread counts and alerts will update automatically once backend notification APIs are available.'

export async function getNotificationSummary(): Promise<
  NotificationServiceResult<NotificationSummary>
> {
  return { status: 'unavailable', reason: PENDING_NOTIFICATION_API }
}

export async function listNotifications(
  filters: NotificationFilterParams,
): Promise<NotificationServiceResult<NotificationPage<NotificationRecord>>> {
  void filters
  return { status: 'unavailable', reason: PENDING_NOTIFICATION_API }
}

export async function markNotificationRead(
  notificationId: number,
): Promise<NotificationServiceResult<NotificationRecord>> {
  void notificationId
  return { status: 'unavailable', reason: PENDING_NOTIFICATION_API }
}

export async function markAllNotificationsRead(): Promise<NotificationServiceResult<void>> {
  return { status: 'unavailable', reason: PENDING_NOTIFICATION_API }
}
