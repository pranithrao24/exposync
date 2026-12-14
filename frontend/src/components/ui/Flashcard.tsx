import { useState } from 'react'
import type { LucideIcon } from 'lucide-react'
import { RotateCw } from 'lucide-react'

export function Flashcard({
  title,
  summary,
  details,
  accentClass,
  iconBgClass,
  icon: Icon,
}: {
  title: string
  summary: string
  details: string[]
  accentClass: string
  iconBgClass: string
  icon: LucideIcon
}) {
  const [flipped, setFlipped] = useState(false)

  return (
    <button
      type="button"
      onClick={() => setFlipped(prev => !prev)}
      aria-expanded={flipped}
      aria-label={`${title}: ${flipped ? 'Show summary' : 'Show capabilities'}`}
      className={`expo-hover-lift group flex h-full w-full flex-col justify-between rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6 text-left shadow-[var(--shadow-sm)] expo-focus-transition ${accentClass}`}
    >
      <div>
        <div className="flex items-start justify-between gap-3">
          <span className={`grid size-11 shrink-0 place-items-center rounded-xl ${iconBgClass}`}>
            <Icon size={22} aria-hidden="true" />
          </span>
          <span className="inline-flex items-center gap-1 rounded-full border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-2.5 py-1 text-xs font-medium text-[var(--text-muted)]">
            <RotateCw size={12} aria-hidden="true" className={flipped ? 'rotate-180 transition-transform duration-200' : 'transition-transform duration-200'} />
            {flipped ? 'Summary' : 'Details'}
          </span>
        </div>
        <h3 className="mt-4 text-lg font-semibold text-[var(--text-primary)]">{title}</h3>
        {!flipped ? (
          <p className="mt-2 text-sm leading-relaxed text-[var(--text-secondary)]">{summary}</p>
        ) : (
          <ul className="expo-fade-in mt-3 space-y-2 text-sm text-[var(--text-secondary)]">
            {details.map(item => (
              <li key={item} className="flex items-start gap-2">
                <span aria-hidden="true" className="mt-1.5 size-1.5 shrink-0 rounded-full bg-current" />
                <span>{item}</span>
              </li>
            ))}
          </ul>
        )}
      </div>
      <span className="mt-5 text-xs font-semibold text-[#2563EB] dark:text-[#38BDF8]">
        {flipped ? 'Click or press Enter to flip back' : 'Click or press Enter to explore'}
      </span>
    </button>
  )
}
