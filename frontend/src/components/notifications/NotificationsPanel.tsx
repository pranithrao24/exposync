import { useEffect, useRef, useState } from 'react'
import { Bell, CheckCheck, ShieldAlert } from 'lucide-react'
import {
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  listNotifications,
  markAllNotificationsRead,
  markNotificationRead,
} from '../../services/notificationService'
import { formatApiError } from '../../services/serviceHelpers'
import { NOTIFICATION_TYPES } from '../../types/notification'
import type {
  NotificationFilterParams,
  NotificationPage,
  NotificationRecord,
  NotificationServiceResult,
  NotificationType,
} from '../../types/notification'
import { NOTIFICATION_SYNC_EVENT } from './NotificationBell'

const DEFAULT_FILTERS: NotificationFilterParams = {
  type: '',
  unreadOnly: false,
  page: 0,
  size: 12,
}

function useNotificationsData(filters: NotificationFilterParams, revision: number) {
  const [data, setData] = useState<
    NotificationServiceResult<NotificationPage<NotificationRecord>> | undefined
  >(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listNotifications(filters)
      .then(result => {
        if (!active) return
        setData(result)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, revision, retryCount])

  return {
    data,
    failed,
    retry: () => {
      setData(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

export default function NotificationsPanel({
  onNavigateType,
}: {
  onNavigateType?: (type: NotificationType, targetPath: string | null) => void
}) {
  const [filters, setFilters] = useState<NotificationFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [actionMessage, setActionMessage] = useState('')
  const [busy, setBusy] = useState(false)

  const resource = useNotificationsData(filters, revision)
  const serviceResult = resource.data
  const apiUnavailable = serviceResult?.status !== 'available'
  const actionLockRef = useRef(false)

  async function handleMarkRead(notificationId: number) {
    if (actionLockRef.current) return
    actionLockRef.current = true
    setBusy(true)
    setActionMessage('')
    try {
      const response = await markNotificationRead(notificationId)
      if (response.status === 'unavailable') {
        setActionMessage(response.reason)
      } else {
        setRevision(value => value + 1)
        window.dispatchEvent(new Event(NOTIFICATION_SYNC_EVENT))
      }
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Could not mark notification as read.'))
    } finally {
      actionLockRef.current = false
      setBusy(false)
    }
  }

  async function handleMarkAllRead() {
    if (actionLockRef.current) return
    actionLockRef.current = true
    setBusy(true)
    setActionMessage('')
    try {
      const response = await markAllNotificationsRead()
      if (response.status === 'unavailable') {
        setActionMessage(response.reason)
      } else {
        setRevision(value => value + 1)
        window.dispatchEvent(new Event(NOTIFICATION_SYNC_EVENT))
        setActionMessage(`Marked ${response.data.markedCount} notification(s) as read.`)
      }
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Could not mark all notifications as read.'))
    } finally {
      actionLockRef.current = false
      setBusy(false)
    }
  }

  return (
    <div className="space-y-6">
      <div role="status" className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-primary)]">
        In-app notifications track verification updates, bookings, attendance, project submissions, assessments, certificates, messages and subscriptions across authorized workflows.
      </div>

      {actionMessage && (
        <div role="status" className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]">
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>{actionMessage}</p>
        </div>
      )}

      <Loading result={resource}>
        <div className="space-y-5">
          {serviceResult?.status === 'unavailable' && (
            <div role="status" className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]">
              <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
              <p>{serviceResult.reason}</p>
            </div>
          )}

          <section className={panel + ' space-y-5 p-6'}>
            <div className="flex flex-wrap items-center justify-between gap-4">
              <div className="flex flex-wrap items-end gap-4">
                <SelectFilter
                  label="Notification category"
                  value={filters.type}
                  onChange={value =>
                    setFilters(current => ({
                      ...current,
                      type: value as NotificationFilterParams['type'],
                      page: 0,
                    }))
                  }
                  options={[...NOTIFICATION_TYPES]}
                />
                <label className="flex items-center gap-2 pb-2 text-sm font-medium text-[var(--text-secondary)]">
                  <input
                    type="checkbox"
                    checked={filters.unreadOnly}
                    onChange={event =>
                      setFilters(current => ({ ...current, unreadOnly: event.target.checked, page: 0 }))
                    }
                  />
                  Unread only
                </label>
              </div>

              <button
                type="button"
                className={secondary + ' inline-flex items-center gap-2'}
                disabled={apiUnavailable || busy}
                onClick={() => void handleMarkAllRead()}
              >
                <CheckCheck size={16} aria-hidden="true" />
                {apiUnavailable ? 'Mark all read unavailable' : 'Mark all as read'}
              </button>
            </div>

            {serviceResult?.status === 'available' ? (
              <>
                <Table
                  headers={['Category', 'Notification', 'Time', 'State', 'Actions']}
                  empty="No notifications match the selected category or read filter."
                >
                  {serviceResult.data.items.length > 0
                    ? serviceResult.data.items.map(item => (
                      <tr key={item.id}>
                        <td className="whitespace-nowrap text-xs font-medium text-[var(--text-muted)]">
                          {humanize(item.type)}
                        </td>
                        <td>
                          <p className="font-semibold text-[var(--text-primary)]">{item.title}</p>
                          <p className="text-xs text-[var(--text-muted)]">{item.description}</p>
                        </td>
                        <td className="whitespace-nowrap text-xs text-[var(--text-muted)]">
                          {dateTime(item.createdAt)}
                        </td>
                        <td>
                          <Status value={item.read ? 'VERIFIED' : 'PENDING'} />
                        </td>
                        <td>
                          <div className="flex flex-wrap gap-2">
                            {!item.read && (
                              <button
                                type="button"
                                className={secondary + ' text-xs'}
                                disabled={busy}
                                onClick={() => void handleMarkRead(item.id)}
                              >
                                Mark read
                              </button>
                            )}
                            {onNavigateType && (
                              <button
                                type="button"
                                className={secondary + ' text-xs'}
                                onClick={() => onNavigateType(item.type, item.targetPath)}
                              >
                                {item.targetLabel ?? 'Open module'}
                              </button>
                            )}
                          </div>
                        </td>
                      </tr>
                    ))
                    : null}
                </Table>
                <Pagination
                  data={{
                    items: serviceResult.data.items,
                    page: serviceResult.data.page,
                    size: serviceResult.data.size,
                    total: serviceResult.data.totalElements,
                  }}
                  onPage={page => setFilters(current => ({ ...current, page }))}
                />
              </>
            ) : (
              <div className="flex flex-col items-center justify-center rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-8 text-center text-sm text-[var(--text-muted)]">
                <Bell size={22} className="mb-2 text-[var(--text-muted)]" aria-hidden="true" />
                Notification alerts for all 15 platform events will appear once Developer 1 completes backend notification APIs.
              </div>
            )}
          </section>
        </div>
      </Loading>
    </div>
  )
}
