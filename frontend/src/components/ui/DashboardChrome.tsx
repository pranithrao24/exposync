import type { ReactNode } from 'react'

export function MobileDrawerBackdrop({ open, onClose }: { open: boolean; onClose: () => void }) {
  if (!open) return null
  return (
    <div
      aria-hidden="true"
      onClick={onClose}
      className="fixed inset-0 z-40 bg-[#080808]/75 backdrop-blur-[2px] lg:hidden"
    />
  )
}

export function PortalWelcomeBanner({
  eyebrow,
  heading,
  description,
  rightSlot,
}: {
  eyebrow: string
  heading: string
  description: string
  rightSlot?: ReactNode
}) {
  return (
    <section className="expo-bg-midnight relative mb-6 overflow-hidden rounded-2xl border border-[#B68B35]/50 p-5 text-[#FAF7F0] shadow-[var(--shadow-md)] sm:p-6">
      <div aria-hidden="true" className="expo-pattern-grid pointer-events-none absolute inset-0 opacity-35" />
      <div aria-hidden="true" className="expo-bg-aurora pointer-events-none absolute inset-0" />
      <div className="relative z-10 flex flex-wrap items-center justify-between gap-4">
        <div className="min-w-0 max-w-2xl">
          <p className="text-xs font-bold tracking-[0.14em] text-[#E8C779] uppercase">{eyebrow}</p>
          <h2 className="mt-1.5 text-xl font-bold tracking-tight text-[#FAF7F0] sm:text-2xl">{heading}</h2>
          <p className="mt-1.5 text-sm leading-relaxed text-[#D4C5AA]">{description}</p>
        </div>
        {rightSlot && <div className="shrink-0">{rightSlot}</div>}
      </div>
    </section>
  )
}
