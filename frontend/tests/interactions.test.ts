import assert from 'node:assert/strict'
import test from 'node:test'
import {
  DEFAULT_TOAST_DURATIONS,
  MAX_VISIBLE_TOASTS,
  enqueueToast,
} from '../src/context/toastContextValue.ts'
import type { ToastRecord } from '../src/context/toastContextValue.ts'
import {
  TOPBAR_DROPDOWN_EVENT,
  floatingSidebarClass,
  shouldCloseTopBarDropdown,
  sidebarNavItemClass,
  topBarClass,
} from '../src/components/ui/dashboardChromeStyles.ts'

test('Toast enqueueToast preserves persistent errors and caps visible stack', () => {
  assert.equal(DEFAULT_TOAST_DURATIONS.success, 4500)
  assert.equal(DEFAULT_TOAST_DURATIONS.info, 5000)
  assert.equal(DEFAULT_TOAST_DURATIONS.warning, 7000)
  assert.equal(DEFAULT_TOAST_DURATIONS.error, null)
  assert.equal(MAX_VISIBLE_TOASTS, 4)

  let list: ToastRecord[] = []
  list = enqueueToast(list, { variant: 'error', title: 'Request failed', message: 'Check status.' }, 1).next
  list = enqueueToast(list, { variant: 'success', title: 'Saved' }, 2).next
  // Duplicate toast is ignored
  list = enqueueToast(list, { variant: 'success', title: 'Saved' }, 3).next
  assert.equal(list.length, 2)

  list = enqueueToast(list, { variant: 'warning', title: 'Expiring soon' }, 4).next
  list = enqueueToast(list, { variant: 'info', title: 'Updated' }, 5).next
  list = enqueueToast(list, { variant: 'success', title: 'Completed' }, 6).next

  assert.equal(list.length, 4)
  // Persistent error was NOT evicted when 5th toast arrived; oldest non-persistent ('Saved') was evicted.
  assert.equal(list[0].variant, 'error')
  assert.equal(list[0].durationMs, null)
  assert.equal(list[1].title, 'Expiring soon')
  assert.equal(list[3].title, 'Completed')
})

test('Floating sidebar and topBar classes preserve stacking, collapse, and drawer states', () => {
  assert.match(topBarClass, /\brelative z-30\b/)
  assert.match(floatingSidebarClass(true, false), /\bfixed inset-y-0 left-0 z-50\b/)
  assert.match(floatingSidebarClass(false, true), /\blg:w-20\b/)
  assert.match(floatingSidebarClass(false, false), /\blg:w-64\b/)
  assert.match(sidebarNavItemClass(true, false), /border-\[#E8C779\]/)
  assert.match(sidebarNavItemClass(true, true), /lg:justify-center/)
})

function relativeLuminance(hex: string): number {
  const clean = hex.replace('#', '')
  const channels = [0, 2, 4].map(offset => {
    const srgb = Number.parseInt(clean.slice(offset, offset + 2), 16) / 255
    return srgb <= 0.03928 ? srgb / 12.92 : ((srgb + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2]
}

function contrastRatio(fg: string, bg: string): number {
  const l1 = relativeLuminance(fg)
  const l2 = relativeLuminance(bg)
  const lighter = Math.max(l1, l2)
  const darker = Math.min(l1, l2)
  return (lighter + 0.05) / (darker + 0.05)
}

test('Royal Midnight and Royal Ivory semantic colour pairs meet WCAG 2.2 AA contrast', () => {
  const pairs: Array<{ name: string; fg: string; bg: string; min: number }> = [
    { name: 'Midnight primary text on page', fg: '#FAF7F0', bg: '#101010', min: 4.5 },
    { name: 'Midnight primary text on surface', fg: '#FAF7F0', bg: '#171717', min: 4.5 },
    { name: 'Midnight secondary text on surface', fg: '#D4C5AA', bg: '#171717', min: 4.5 },
    { name: 'Midnight muted text on surface', fg: '#B9AD98', bg: '#171717', min: 4.5 },
    { name: 'Midnight gold accent on surface', fg: '#E8C779', bg: '#171717', min: 4.5 },
    { name: 'Midnight gold nav active on nav', fg: '#E8C779', bg: '#080808', min: 4.5 },
    { name: 'Ivory primary text on page', fg: '#211B12', bg: '#FAF7F0', min: 4.5 },
    { name: 'Ivory primary text on surface', fg: '#211B12', bg: '#FFFFFF', min: 4.5 },
    { name: 'Ivory secondary text on surface', fg: '#574A36', bg: '#FFFFFF', min: 4.5 },
    { name: 'Ivory muted text on surface', fg: '#716553', bg: '#FFFFFF', min: 4.5 },
    { name: 'Ivory accessible gold on surface', fg: '#805B16', bg: '#FFFFFF', min: 4.5 },
    { name: 'Gold primary button dark text on Royal Gold', fg: '#080808', bg: '#B68B35', min: 4.5 },
    { name: 'Gold primary button dark text on Champagne Gold', fg: '#080808', bg: '#E8C779', min: 4.5 },
  ]

  for (const pair of pairs) {
    const ratio = contrastRatio(pair.fg, pair.bg)
    assert.ok(ratio >= pair.min, `${pair.name} contrast ${ratio.toFixed(2)}:1 < ${pair.min}:1`)
  }
})

test('TopBar dropdown mutual exclusion closes only the opposing open menu', () => {
  assert.equal(TOPBAR_DROPDOWN_EVENT, 'exposync:topbar-dropdown-open')
  assert.equal(shouldCloseTopBarDropdown(true, 'account', 'notifications'), true)
  assert.equal(shouldCloseTopBarDropdown(true, 'notifications', 'account'), true)
  assert.equal(shouldCloseTopBarDropdown(true, 'account', 'account'), false)
  assert.equal(shouldCloseTopBarDropdown(true, 'notifications', 'notifications'), false)
  assert.equal(shouldCloseTopBarDropdown(false, 'account', 'notifications'), false)
  assert.equal(shouldCloseTopBarDropdown(true, 'account', undefined), false)
})
