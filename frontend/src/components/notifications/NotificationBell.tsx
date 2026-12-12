import { useEffect, useRef, useState } from 'react'
import { Bell, ShieldAlert } from 'lucide-react'
import { Link } from 'react-router'
import { dateTime } from '../../pages/admin/adminData'
import { getNotificationSummary, markNotificationRead } from '../../services/notificationService'
import { resolveSafeNotificationRoute } from '../../types/notification'
import type { NotificationPortal, NotificationRecord } from '../../types/notification'

export const NOTIFICATION_SYNC_EVENT = 'exposync:notifications-updated'
const POLL_INTERVAL_MS = 60_000

function inferPortalFromPath(path: string): NotificationPortal | null {
  if (path.startsWith('/portals/student')) return 'student'
  if (path.startsWith('/portals/college')) return 'college'
  if (path.startsWith('/portals/industry')) return 'industry'
  if (path.startsWith('/portals/admin')) return 'admin'
  return null
}

export default function NotificationBell({ notificationsPath }: { notificationsPath: string }) {
  const [open, setOpen] = useState(false)
  const [unreadCount, setUnreadCount] = useState<number | null>(null)
  const [recent, setRecent] = useState<NotificationRecord[]>([])
  const [unavailable, setUnavailable] = useState(false)

  const mountedRef = useRef(true)
  const inFlightRef = useRef(false)
  const portal = inferPortalFromPath(notificationsPath)

  useEffect(() => {
    mountedRef.current = true
    const runFetch = () => {
      if (inFlightRef.current) return
      inFlightRef.current = true
      getNotificationSummary()
        .then(result => {
          if (!mountedRef.current) return
          if (result.status === 'available') {
            setUnreadCount(result.data.unreadCount)
            setRecent(result.data.recent)
            setUnavailable(false)
          } else {
            setUnreadCount(null)
            setRecent([])
            setUnavailable(true)
          }
        })
        .catch(() => {
          if (!mountedRef.current) return
          setUnreadCount(null)
        })
        .finally(() => {
          inFlightRef.current = false
        })
    }

    runFetch()

    const intervalId = window.setInterval(() => {
      if (document.visibilityState === 'visible') {
        runFetch()
      }
    }, POLL_INTERVAL_MS)

    const onSync = () => {
      runFetch()
    }
    window.addEventListener(NOTIFICATION_SYNC_EVENT, onSync)

    return () => {
      mountedRef.current = false
      window.clearInterval(intervalId)
      window.removeEventListener(NOTIFICATION_SYNC_EVENT, onSync)
    }
  }, [])

  async function handleRecentClick(item: NotificationRecord) {
    if (!item.read) {
      try {
        await markNotificationRead(item.id)
        if (mountedRef.current) {
          window.dispatchEvent(new Event(NOTIFICATION_SYNC_EVENT))
        }
      } catch {
        // Keep navigation responsive even if mark-read fails transiently
      }
    }
    setOpen(false)
  }

  return (
    <div className="relative">
      <button
        type="button"
        aria-label="Notifications"
        aria-expanded={open}
        aria-haspopup="true"
        onClick={() => setOpen(current => !current)}
        className="relative rounded-lg p-2 text-slate-700 hover:bg-slate-100"
      >
        <Bell size={19} aria-hidden="true" />
        {unreadCount !== null && unreadCount > 0 && (
          <span className="absolute -top-0.5 -right-0.5 rounded-full bg-teal-700 px-1.5 py-0.5 text-[10px] font-bold text-white">
            {unreadCount > 99 ? '99+' : unreadCount}
          </span>
        )}
      </button>

      {open && (
        <div
          className="absolute right-0 z-20 mt-2 w-80 rounded-xl border border-slate-200 bg-white p-3 shadow-lg"
          onKeyDown={event => {
            if (event.key === 'Escape') setOpen(false)
          }}
        >
          <div className="flex items-center justify-between border-b border-slate-100 pb-2">
            <span className="text-sm font-semibold text-slate-900">Notifications</span>
            <Link
              to={notificationsPath}
              onClick={() => setOpen(false)}
              className="text-xs font-semibold text-teal-700 hover:underline"
            >
              View history
            </Link>
          </div>

          {unavailable ? (
            <div className="mt-3 flex items-start gap-2 rounded-lg bg-amber-50 p-2.5 text-xs text-amber-950">
              <ShieldAlert size={14} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
              <p>Live notifications are unavailable right now.</p>
            </div>
          ) : recent.length > 0 ? (
            <ul className="mt-2 max-h-64 space-y-2 overflow-y-auto">
              {recent.map(item => {
                const safeRoute = portal ? resolveSafeNotificationRoute(item.targetPath, portal) : null
                return (
                  <li
                    key={item.id}
                    className={`rounded-lg border p-2 text-xs ${
                      item.read ? 'border-slate-100 bg-white' : 'border-teal-200 bg-teal-50/50'
                    }`}
                  >
                    <p className="font-semibold text-slate-900">{item.title}</p>
                    <p className="mt-0.5 text-slate-600">{item.description}</p>
                    <div className="mt-1 flex items-center justify-between gap-2">
                      <span className="text-[11px] text-slate-400">{dateTime(item.createdAt)}</span>
                      {safeRoute && (
                        <Link
                          to={safeRoute}
                          onClick={() => void handleRecentClick(item)}
                          className="text-[11px] font-semibold text-teal-700 hover:underline"
                        >
                          {item.targetLabel ?? 'Open'}
                        </Link>
                      )}
                    </div>
                  </li>
                )
              })}
            </ul>
          ) : (
            <p className="py-4 text-center text-xs text-slate-500">No recent notifications.</p>
          )}
        </div>
      )}
    </div>
  )
}
