import axios from 'axios'
import { authorized } from '../context/authSession'
import type {
  MarkAllReadResponse,
  NotificationFilterParams,
  NotificationPage,
  NotificationRecord,
  NotificationServiceResult,
  NotificationSummary,
} from '../types/notification'
import { buildApiQuery } from './serviceHelpers'

function isMissingNotificationEndpoint(failure: unknown): boolean {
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

export async function getNotificationSummary(): Promise<
  NotificationServiceResult<NotificationSummary>
> {
  try {
    const data = await authorized<NotificationSummary>('get', '/notifications/summary')
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingNotificationEndpoint(failure)) {
      return { status: 'unavailable', reason: 'In-app notification summary endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listNotifications(
  filters: NotificationFilterParams,
): Promise<NotificationServiceResult<NotificationPage<NotificationRecord>>> {
  const query = buildApiQuery({
    type: filters.type,
    unreadOnly: filters.unreadOnly ? 'true' : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<NotificationPage<NotificationRecord>>(
      'get',
      `/notifications${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingNotificationEndpoint(failure)) {
      return { status: 'unavailable', reason: 'In-app notifications list endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function markNotificationRead(
  notificationId: number,
): Promise<NotificationServiceResult<NotificationRecord>> {
  try {
    const data = await authorized<NotificationRecord>(
      'post',
      `/notifications/${notificationId}/read`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingNotificationEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Mark notification read endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function markAllNotificationsRead(): Promise<
  NotificationServiceResult<MarkAllReadResponse>
> {
  try {
    const data = await authorized<MarkAllReadResponse>('post', '/notifications/read-all')
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingNotificationEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Mark all notifications read endpoint is not available yet.' }
    }
    throw failure
  }
}
