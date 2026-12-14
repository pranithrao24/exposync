import { useEffect } from 'react'

export function useMobileDrawerEscape(mobileOpen: boolean, close: () => void) {
  useEffect(() => {
    if (!mobileOpen) return
    const previousFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null
    const previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        event.preventDefault()
        close()
      }
    }
    const desktopMedia = window.matchMedia ? window.matchMedia('(min-width: 1024px)') : null
    function onDesktopResize(event: MediaQueryListEvent) {
      if (event.matches) {
        close()
      }
    }
    window.addEventListener('keydown', onKeyDown)
    desktopMedia?.addEventListener('change', onDesktopResize)
    return () => {
      window.removeEventListener('keydown', onKeyDown)
      desktopMedia?.removeEventListener('change', onDesktopResize)
      document.body.style.overflow = previousOverflow
      previousFocus?.focus()
    }
  }, [mobileOpen, close])
}

export function floatingSidebarClass(mobileOpen: boolean, collapsed: boolean) {
  return `${
    mobileOpen
      ? 'fixed inset-y-0 left-0 z-50 flex w-72 max-w-[85vw] flex-col expo-slide-in'
      : 'hidden'
  } overflow-y-auto border border-[#55462B]/75 bg-[#080808] text-[#FAF7F0] shadow-[var(--shadow-lg)] transition-[width] duration-200 lg:sticky lg:top-3 lg:my-3 lg:ml-3 lg:flex lg:h-[calc(100dvh-1.5rem)] lg:shrink-0 lg:flex-col lg:rounded-2xl ${
    collapsed ? 'lg:w-20' : 'lg:w-64'
  }`
}

export function sidebarNavItemClass(isActive: boolean, collapsed: boolean) {
  return `flex items-center gap-3 rounded-xl px-3 py-2.5 text-sm font-medium transition-colors ${
    isActive
      ? 'border-l-2 border-[#E8C779] bg-gradient-to-r from-[#B68B35]/25 to-[#E8C779]/10 text-[#E8C779]'
      : 'text-[#D4C5AA] hover:bg-[#B68B35]/10 hover:text-[#FAF7F0]'
  } ${collapsed ? 'lg:justify-center lg:border-l-0' : ''}`
}

export const topBarClass =
  'relative z-30 mx-3 mt-3 flex min-h-16 min-w-0 items-center justify-between gap-2 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)]/95 px-3 shadow-[var(--shadow-sm)] backdrop-blur-md sm:mx-6 sm:gap-3 sm:px-6'

export const topBarAvatarClass =
  'grid size-8 place-items-center rounded-full border border-[#B68B35]/40 bg-[#B68B35]/15 text-xs font-bold text-[var(--accent-primary)]'

export const sidebarLogoClass =
  'grid size-9 shrink-0 place-items-center rounded-xl bg-gradient-to-br from-[#B68B35] to-[#E8C779] text-[#080808] shadow-sm'

export const TOPBAR_DROPDOWN_EVENT = 'exposync:topbar-dropdown-open'
export type TopBarDropdownSource = 'account' | 'notifications'

export function shouldCloseTopBarDropdown(
  isOpen: boolean,
  ownSource: TopBarDropdownSource,
  openedSource: TopBarDropdownSource | undefined,
) {
  return isOpen && Boolean(openedSource) && ownSource !== openedSource
}
