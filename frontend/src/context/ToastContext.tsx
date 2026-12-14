import { useCallback, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { AlertCircle, AlertTriangle, CheckCircle2, Info, X } from 'lucide-react'
import {
  ToastContext,
  enqueueToast,
} from './toastContextValue'
import type { ToastInput, ToastRecord, ToastVariant } from './toastContextValue'

const VARIANT_STYLES: Record<
  ToastVariant,
  { border: string; iconBg: string; iconColor: string; Icon: typeof CheckCircle2 }
> = {
  success: {
    border: 'border-emerald-500/50',
    iconBg: 'bg-emerald-500/15',
    iconColor: 'text-emerald-600 dark:text-emerald-300',
    Icon: CheckCircle2,
  },
  error: {
    border: 'border-rose-500/60',
    iconBg: 'bg-rose-500/15',
    iconColor: 'text-rose-600 dark:text-rose-300',
    Icon: AlertCircle,
  },
  warning: {
    border: 'border-amber-500/60',
    iconBg: 'bg-amber-500/15',
    iconColor: 'text-amber-700 dark:text-amber-300',
    Icon: AlertTriangle,
  },
  info: {
    border: 'border-[#B68B35]/60',
    iconBg: 'bg-[#B68B35]/15',
    iconColor: 'text-[var(--accent-primary)]',
    Icon: Info,
  },
}

function ToastItem({
  toast,
  onDismiss,
}: {
  toast: ToastRecord
  onDismiss: (id: string) => void
}) {
  const [paused, setPaused] = useState(false)
  const style = VARIANT_STYLES[toast.variant]
  const Icon = style.Icon

  useEffect(() => {
    if (toast.durationMs === null || paused) return
    const timer = window.setTimeout(() => {
      onDismiss(toast.id)
    }, toast.durationMs)
    return () => window.clearTimeout(timer)
  }, [toast.id, toast.durationMs, paused, onDismiss])

  return (
    <div
      role={toast.variant === 'error' ? 'alert' : 'status'}
      aria-live={toast.variant === 'error' ? 'assertive' : 'polite'}
      onMouseEnter={() => setPaused(true)}
      onMouseLeave={() => setPaused(false)}
      onFocusCapture={() => setPaused(true)}
      onBlurCapture={() => setPaused(false)}
      className={`expo-toast-in pointer-events-auto flex w-full items-start gap-3 rounded-xl border bg-[var(--bg-surface-elevated)] p-3.5 text-[var(--text-primary)] shadow-[var(--shadow-lg)] ${style.border}`}
    >
      <span className={`mt-0.5 grid size-8 shrink-0 place-items-center rounded-lg ${style.iconBg} ${style.iconColor}`}>
        <Icon size={17} aria-hidden="true" />
      </span>
      <div className="min-w-0 flex-1">
        <p className="text-sm font-semibold text-[var(--text-primary)]">{toast.title}</p>
        {toast.message && <p className="mt-0.5 text-xs leading-relaxed text-[var(--text-secondary)]">{toast.message}</p>}
      </div>
      <button
        type="button"
        onClick={() => onDismiss(toast.id)}
        aria-label={`Dismiss ${toast.title}`}
        className="shrink-0 rounded-md p-1 text-[var(--text-muted)] hover:bg-[var(--bg-surface-secondary)] hover:text-[var(--text-primary)] expo-focus-transition"
      >
        <X size={15} aria-hidden="true" />
      </button>
    </div>
  )
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastRecord[]>([])
  const seqRef = useRef(0)

  const dismissToast = useCallback((id: string) => {
    setToasts(current => current.filter(item => item.id !== id))
  }, [])

  const clearToasts = useCallback(() => {
    setToasts([])
  }, [])

  const pushToast = useCallback((input: ToastInput) => {
    let resolvedId = input.id ?? `${input.variant}:${input.title}:${input.message ?? ''}`
    setToasts(current => {
      seqRef.current += 1
      const { next, createdId } = enqueueToast(current, input, seqRef.current)
      resolvedId = createdId
      return next
    })
    return resolvedId
  }, [])

  return (
    <ToastContext.Provider value={{ toasts, pushToast, dismissToast, clearToasts }}>
      {children}
      <div
        aria-label="Notifications"
        className="pointer-events-none fixed right-3 bottom-3 left-3 z-50 flex flex-col gap-2 sm:top-5 sm:right-5 sm:bottom-auto sm:left-auto sm:w-96"
      >
        {toasts.map(toast => (
          <ToastItem key={toast.id} toast={toast} onDismiss={dismissToast} />
        ))}
      </div>
    </ToastContext.Provider>
  )
}
