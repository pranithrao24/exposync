import { createContext, useContext } from 'react'

export type ToastVariant = 'success' | 'error' | 'warning' | 'info'

export type ToastInput = {
  id?: string
  variant: ToastVariant
  title: string
  message?: string
  durationMs?: number | null
}

export type ToastRecord = {
  id: string
  variant: ToastVariant
  title: string
  message?: string
  durationMs: number | null
}

export type ToastContextValue = {
  toasts: ToastRecord[]
  pushToast: (toast: ToastInput) => string
  dismissToast: (id: string) => void
  clearToasts: () => void
}

export const DEFAULT_TOAST_DURATIONS: Record<ToastVariant, number | null> = {
  success: 4500,
  info: 5000,
  warning: 7000,
  error: null,
}

export const MAX_VISIBLE_TOASTS = 4

export function enqueueToast(
  current: ToastRecord[],
  input: ToastInput,
  nextSeq: number,
): { next: ToastRecord[]; createdId: string } {
  const dedupeKey = input.id ?? `${input.variant}:${input.title}:${input.message ?? ''}`
  const existing = current.find(
    item =>
      item.id === dedupeKey ||
      (item.variant === input.variant &&
        item.title === input.title &&
        item.message === input.message),
  )
  if (existing) {
    return { next: current, createdId: existing.id }
  }

  const durationMs =
    input.durationMs !== undefined ? input.durationMs : DEFAULT_TOAST_DURATIONS[input.variant]
  const id = input.id ?? `toast-${nextSeq}`
  const combined: ToastRecord[] = [
    ...current,
    {
      id,
      variant: input.variant,
      title: input.title,
      message: input.message,
      durationMs,
    },
  ]

  // Evict oldest auto-dismissing toast first so persistent critical errors stay visible.
  while (combined.length > MAX_VISIBLE_TOASTS) {
    const evictIdx = combined.findIndex(item => item.durationMs !== null)
    combined.splice(evictIdx >= 0 ? evictIdx : 0, 1)
  }

  return { next: combined, createdId: id }
}

export const ToastContext = createContext<ToastContextValue | null>(null)

export function useToast() {
  const ctx = useContext(ToastContext)
  if (!ctx) {
    throw new Error('useToast must be used within ToastProvider')
  }
  return ctx
}
