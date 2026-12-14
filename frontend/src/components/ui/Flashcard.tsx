import { useEffect, useState } from 'react'
import type { LucideIcon } from 'lucide-react'
import { ChevronDown, RotateCw } from 'lucide-react'

function useReducedMotion() {
  const [reduced, setReduced] = useState(() =>
    typeof window !== 'undefined' && window.matchMedia
      ? window.matchMedia('(prefers-reduced-motion: reduce)').matches
      : false,
  )

  useEffect(() => {
    if (typeof window === 'undefined' || !window.matchMedia) return
    const media = window.matchMedia('(prefers-reduced-motion: reduce)')
    const onChange = (event: MediaQueryListEvent) => setReduced(event.matches)
    media.addEventListener('change', onChange)
    return () => media.removeEventListener('change', onChange)
  }, [])

  return reduced
}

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
  const reducedMotion = useReducedMotion()

  if (reducedMotion) {
    return (
      <button
        type="button"
        onClick={() => setFlipped(prev => !prev)}
        aria-expanded={flipped}
        aria-label={`${title}: ${flipped ? 'Hide capabilities' : 'Show capabilities'}`}
        className={`flex h-full w-full flex-col justify-between rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6 text-left shadow-[var(--shadow-sm)] expo-focus-transition ${accentClass}`}
      >
        <div>
          <div className="flex items-start justify-between gap-3">
            <span className={`grid size-11 shrink-0 place-items-center rounded-xl ${iconBgClass}`}>
              <Icon size={22} aria-hidden="true" />
            </span>
            <span className="inline-flex items-center gap-1 rounded-full border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-2.5 py-1 text-xs font-medium text-[var(--text-muted)]">
              <ChevronDown size={13} aria-hidden="true" className={flipped ? 'rotate-180' : ''} />
              {flipped ? 'Expanded' : 'Expand'}
            </span>
          </div>
          <h3 className="mt-4 text-lg font-semibold text-[var(--text-primary)]">{title}</h3>
          <p className="mt-2 text-sm leading-relaxed text-[var(--text-secondary)]">{summary}</p>
          {flipped && (
            <ul className="mt-4 space-y-2 border-t border-[var(--border-subtle)] pt-3 text-sm text-[var(--text-secondary)]">
              {details.map(item => (
                <li key={item} className="flex items-start gap-2">
                  <span aria-hidden="true" className="mt-1.5 size-1.5 shrink-0 rounded-full bg-[var(--accent-gold)]" />
                  <span>{item}</span>
                </li>
              ))}
            </ul>
          )}
        </div>
        <span className="mt-5 text-xs font-semibold text-[var(--accent-primary)]">
          {flipped ? 'Click or press Enter to collapse' : 'Click or press Enter to view capabilities'}
        </span>
      </button>
    )
  }

  return (
    <button
      type="button"
      onClick={() => setFlipped(prev => !prev)}
      aria-expanded={flipped}
      aria-label={`${title}: ${flipped ? 'Show summary' : 'Show capabilities'}`}
      className="expo-flip-scene group block h-full min-h-[270px] w-full text-left focus-visible:outline-2"
    >
      <div
        style={{ transform: flipped ? 'rotateY(180deg)' : 'rotateY(0deg)' }}
        className="expo-flip-card relative h-full min-h-[270px] w-full"
      >
        {/* Front Face */}
        <div
          aria-hidden={flipped}
          className={`expo-flip-face expo-card-glow flex h-full min-h-[270px] flex-col justify-between rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6 shadow-[var(--shadow-sm)] ${accentClass}`}
        >
          <div>
            <div className="flex items-start justify-between gap-3">
              <span className={`grid size-11 shrink-0 place-items-center rounded-xl ${iconBgClass}`}>
                <Icon size={22} aria-hidden="true" />
              </span>
              <span className="inline-flex items-center gap-1 rounded-full border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-2.5 py-1 text-xs font-medium text-[var(--text-muted)]">
                <RotateCw size={12} aria-hidden="true" />
                Flip
              </span>
            </div>
            <h3 className="mt-4 text-lg font-semibold text-[var(--text-primary)]">{title}</h3>
            <p className="mt-2 text-sm leading-relaxed text-[var(--text-secondary)]">{summary}</p>
          </div>
          <span className="mt-5 text-xs font-semibold text-[var(--accent-primary)]">
            Click or press Enter to explore
          </span>
        </div>

        {/* Back Face */}
        <div
          aria-hidden={!flipped}
          style={{ transform: 'rotateY(180deg)' }}
          className="expo-flip-face expo-bg-midnight absolute inset-0 flex h-full min-h-[270px] flex-col justify-between rounded-2xl border border-[#B68B35]/60 p-6 text-[#FAF7F0] shadow-[var(--shadow-gold)]"
        >
          <div>
            <div className="flex items-start justify-between gap-3">
              <span className="text-xs font-semibold tracking-wider text-[#E8C779] uppercase">
                {title}
              </span>
              <span className="inline-flex items-center gap-1 rounded-full border border-[#55462B] bg-[#171717] px-2.5 py-1 text-xs font-medium text-[#D4C5AA]">
                <RotateCw size={12} aria-hidden="true" className="rotate-180" />
                Back
              </span>
            </div>
            <ul className="mt-3 space-y-2 text-sm text-[#D4C5AA]">
              {details.map(item => (
                <li key={item} className="flex items-start gap-2">
                  <span aria-hidden="true" className="mt-1.5 size-1.5 shrink-0 rounded-full bg-[#E8C779]" />
                  <span>{item}</span>
                </li>
              ))}
            </ul>
          </div>
          <span className="mt-4 text-xs font-semibold text-[#E8C779]">
            Click or press Enter to flip back
          </span>
        </div>
      </div>
    </button>
  )
}
