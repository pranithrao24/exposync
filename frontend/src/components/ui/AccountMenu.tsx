import { useEffect, useRef, useState } from 'react'
import { ChevronDown, LogOut } from 'lucide-react'
import { Link, useLocation } from 'react-router'
import {
  TOPBAR_DROPDOWN_EVENT,
  shouldCloseTopBarDropdown,
  topBarAvatarClass,
} from './dashboardChromeStyles'
import type { TopBarDropdownSource } from './dashboardChromeStyles'

export type AccountMenuLink = {
  to: string
  label: string
}

export function AccountMenu({
  initials,
  label,
  labelClassName = 'hidden max-w-40 truncate sm:inline',
  links,
  panelClassName,
  onSignOut,
  signingOut,
  mobileDrawerOpen = false,
}: {
  initials: string
  label: string
  labelClassName?: string
  links: AccountMenuLink[]
  panelClassName: string
  onSignOut: () => void | Promise<void>
  signingOut: boolean
  mobileDrawerOpen?: boolean
}) {
  const { pathname } = useLocation()
  const [openPath, setOpenPath] = useState<string | null>(null)
  const open = openPath === pathname && !mobileDrawerOpen
  const containerRef = useRef<HTMLDivElement>(null)
  const triggerRef = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    function onOtherDropdownOpen(event: Event) {
      const detail = (event as CustomEvent<{ source?: TopBarDropdownSource }>).detail
      if (shouldCloseTopBarDropdown(open, 'account', detail?.source)) {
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

  function handleToggle() {
    const next = !open
    setOpenPath(next ? pathname : null)
    if (next) {
      window.dispatchEvent(
        new CustomEvent(TOPBAR_DROPDOWN_EVENT, {
          detail: { source: 'account' satisfies TopBarDropdownSource },
        }),
      )
    }
  }

  return (
    <div ref={containerRef} className="relative">
      <button
        ref={triggerRef}
        type="button"
        aria-haspopup="menu"
        aria-expanded={open}
        onClick={handleToggle}
        className="expo-focus-transition flex cursor-pointer items-center gap-2 rounded-lg px-2 py-1 text-sm font-semibold hover:bg-[var(--bg-surface-secondary)]"
      >
        <span className={topBarAvatarClass}>{initials}</span>
        <span className={labelClassName}>{label}</span>
        <ChevronDown
          size={15}
          aria-hidden="true"
          className={`transition-transform duration-150 ${open ? 'rotate-180' : ''}`}
        />
      </button>

      {open && (
        <div
          role="menu"
          className={`${panelClassName} expo-modal-in absolute right-0 z-30 mt-2 w-48 border-[var(--border-gold)]/45 p-1 shadow-[var(--shadow-lg)]`}
        >
          {links.map(link => (
            <Link
              key={link.to}
              role="menuitem"
              to={link.to}
              onClick={() => setOpenPath(null)}
              className="block rounded px-3 py-2 text-sm text-[var(--text-primary)] hover:bg-[var(--bg-surface-secondary)]"
            >
              {link.label}
            </Link>
          ))}
          <button
            type="button"
            role="menuitem"
            onClick={() => {
              setOpenPath(null)
              void onSignOut()
            }}
            disabled={signingOut}
            className="flex w-full items-center gap-2 rounded px-3 py-2 text-left text-sm text-[var(--text-primary)] hover:bg-[var(--bg-surface-secondary)]"
          >
            <LogOut size={15} aria-hidden="true" /> {signingOut ? 'Signing out…' : 'Sign out'}
          </button>
        </div>
      )}
    </div>
  )
}
