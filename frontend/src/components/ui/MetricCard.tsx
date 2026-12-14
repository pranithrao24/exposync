import { ArrowUpRight } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import { Link } from 'react-router'

export type MetricAccent = 'gold' | 'blue' | 'emerald' | 'amber' | 'violet' | 'rose'

const ACCENTS: Record<MetricAccent, { icon: string; bar: string }> = {
  gold: {
    icon: 'bg-[#B68B35]/15 text-[#805B16] dark:bg-[#E8C779]/15 dark:text-[#E8C779]',
    bar: 'from-[#B68B35] via-[#E8C779] to-[#B68B35]',
  },
  blue: {
    icon: 'bg-sky-50 text-sky-700 dark:bg-sky-500/20 dark:text-sky-300',
    bar: 'from-[#B68B35] via-[#E8C779] to-[#B68B35]',
  },
  emerald: {
    icon: 'bg-emerald-50 text-emerald-700 dark:bg-emerald-500/20 dark:text-emerald-300',
    bar: 'from-[#10B981] to-emerald-400',
  },
  amber: {
    icon: 'bg-amber-50 text-amber-800 dark:bg-amber-500/20 dark:text-amber-300',
    bar: 'from-[#F59E0B] to-amber-400',
  },
  violet: {
    icon: 'bg-violet-50 text-violet-700 dark:bg-violet-500/20 dark:text-violet-300',
    bar: 'from-[#8B5CF6] to-violet-400',
  },
  rose: {
    icon: 'bg-rose-50 text-rose-700 dark:bg-rose-500/20 dark:text-rose-300',
    bar: 'from-[#F43F5E] to-rose-400',
  },
}

export function MetricCard({
  label,
  value,
  hint,
  icon: Icon,
  accent = 'gold',
  to,
  index = 0,
}: {
  label: string
  value: number | string | null | undefined
  hint?: string
  icon: LucideIcon
  accent?: MetricAccent
  to?: string
  index?: number
}) {
  const display =
    value === null || value === undefined
      ? '—'
      : typeof value === 'number'
        ? value.toLocaleString()
        : value
  const palette = ACCENTS[accent]

  return (
    <div
      style={{ animationDelay: `${index * 55}ms` }}
      className="expo-slide-up expo-hover-lift relative overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-5 text-[var(--text-primary)] shadow-[var(--shadow-sm)] hover:border-[var(--border-gold)]"
    >
      <div aria-hidden="true" className={`absolute inset-x-0 top-0 h-1 bg-gradient-to-r ${palette.bar}`} />
      <div className="flex items-center justify-between gap-3">
        <span className={`grid size-10 place-items-center rounded-lg ${palette.icon}`}>
          <Icon size={20} aria-hidden="true" />
        </span>
        {to && (
          <Link
            to={to}
            aria-label={label}
            className="rounded-md p-1.5 text-[var(--text-muted)] hover:bg-[var(--bg-surface-secondary)] hover:text-[var(--accent-primary)] expo-focus-transition"
          >
            <ArrowUpRight size={17} aria-hidden="true" />
          </Link>
        )}
      </div>
      <p className="mt-4 text-sm font-medium text-[var(--text-muted)]">{label}</p>
      <p className="mt-1 expo-metric-value text-3xl font-bold tracking-tight">{display}</p>
      {hint && <p className="mt-1 text-xs text-[var(--text-muted)]">{hint}</p>}
    </div>
  )
}
