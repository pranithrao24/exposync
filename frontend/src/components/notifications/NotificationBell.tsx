import { useEffect, useRef, useState } from 'react'
import { Bell, ShieldAlert } from 'lucide-react'
import { Link, useLocation } from 'react-router'
import { dateTime } from '../../pages/admin/adminData'
import { getNotificationSummary, markNotificationRead } from '../../services/notificationService'
import { resolveSafeNotificationRoute } from '../../types/notification'
import type { NotificationPortal, NotificationRecord } from '../../types/notification'
import {
  TOPBAR_DROPDOWN_EVENT,
  shouldCloseTopBarDropdown,
} from '../ui/dashboardChromeStyles'
import type { TopBarDropdownSource } from '../ui/dashboardChromeStyles'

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
  const { pathname } = useLocation()
  const [openPath, setOpenPath] = useState<string | null>(null)
  const open = openPath === pathname
  const [unreadCount, setUnreadCount] = useState<number | null>(null)
  const [recent, setRecent] = useState<NotificationRecord[]>([])
  const [unavailable, setUnavailable] = useState(false)

  const mountedRef = useRef(true)
  const inFlightRef = useRef(false)
  const containerRef = useRef<HTMLDivElement>(null)
  const triggerRef = useRef<HTMLButtonElement>(null)
  const portal = inferPortalFromPath(notificationsPath)

  useEffect(() => {
    function onOtherDropdownOpen(event: Event) {
      const detail = (event as CustomEvent<{ source?: TopBarDropdownSource }>).detail
      if (shouldCloseTopBarDropdown(open, 'notifications', detail?.source)) {
        setOpenPath(null)
      }
    }
    window.addEventListener(TOPBAR_DROPDOWN_EVENT, onOtherDropdownOpen)
    return () => window.removeEventListener(TOPBAR_DROPDOWN_EVENT, onOtherDropdownOpen)
  }, [open])

  useEffect(() => {
    if (!open) return
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        event.preventDefault()
        setOpenPath(null)
        triggerRef.current?.focus()
      }
    }
    function onPointerDown(event: PointerEvent) {
      if (containerRef.current && !containerRef.current.contains(event.target as Node)) {
        setOpenPath(null)
      }
    }
    window.addEventListener('keydown', onKeyDown)
    window.addEventListener('pointerdown', onPointerDown)
    return () => {
      window.removeEventListener('keydown', onKeyDown)
      window.removeEventListener('pointerdown', onPointerDown)
    }
  }, [open])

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
    setOpenPath(null)
  }

  return (
    <div ref={containerRef} className="relative">
      <button
        ref={triggerRef}
        type="button"
        aria-label="Notifications"
        aria-expanded={open}
        aria-haspopup="true"
        onClick={() => {
          const next = !open
          setOpenPath(next ? pathname : null)
          if (next) {
            window.dispatchEvent(
              new CustomEvent(TOPBAR_DROPDOWN_EVENT, {
                detail: { source: 'notifications' satisfies TopBarDropdownSource },
              }),
            )
          }
        }}
        className="relative rounded-lg p-2 text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)] expo-focus-transition"
      >
        <Bell size={19} aria-hidden="true" />
        {unreadCount !== null && unreadCount > 0 && (
          <span className="absolute -top-0.5 -right-0.5 rounded-full bg-gradient-to-br from-[#B68B35] to-[#E8C779] px-1.5 py-0.5 text-[10px] font-bold text-[#080808]">
            {unreadCount > 99 ? '99+' : unreadCount}
          </span>
        )}
      </button>

      {open && (
        <div
          className="expo-modal-in absolute right-0 z-30 mt-2 w-[min(20rem,calc(100vw-1.5rem))] rounded-xl border border-[var(--border-gold)]/45 bg-[var(--bg-surface)] p-3 text-[var(--text-primary)] shadow-[var(--shadow-lg)]"
        >
          <div className="flex items-center justify-between border-b border-[var(--border-subtle)] pb-2">
            <span className="text-sm font-semibold text-[var(--text-primary)]">Notifications</span>
            <Link
              to={notificationsPath}
              onClick={() => setOpenPath(null)}
              className="text-xs font-semibold text-[var(--accent-primary)] hover:underline"
            >
              View history
            </Link>
          </div>

          {unavailable ? (
            <div className="mt-3 flex items-start gap-2 rounded-lg bg-[var(--status-warning-bg)] p-2.5 text-xs text-[var(--status-warning-text)]">
              <ShieldAlert size={14} className="mt-0.5 shrink-0" aria-hidden="true" />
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
                      item.read
                        ? 'border-[var(--border-subtle)] bg-[var(--bg-surface)]'
                        : 'border-blue-400/40 bg-blue-500/10'
                    }`}
                  >
                    <p className="font-semibold text-[var(--text-primary)]">{item.title}</p>
                    <p className="mt-0.5 text-[var(--text-secondary)]">{item.description}</p>
                    <div className="mt-1 flex items-center justify-between gap-2">
                      <span className="text-[11px] text-[var(--text-muted)]">{dateTime(item.createdAt)}</span>
                      {safeRoute && (
                        <Link
                          to={safeRoute}
                          onClick={() => void handleRecentClick(item)}
                          className="text-[11px] font-semibold text-[#2563EB] hover:underline dark:text-[#38BDF8]"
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
            <p className="py-4 text-center text-xs text-[var(--text-muted)]">No recent notifications.</p>
          )}
        </div>
      )}
    </div>
  )
}
