import { Moon, Sun } from 'lucide-react'
import { useTheme } from '../../context/useTheme'

export function ThemeToggle({
  variant = 'surface',
  compact = false,
}: {
  variant?: 'surface' | 'dark-header'
  compact?: boolean
}) {
  const { theme, toggleTheme } = useTheme()
  const isDark = theme === 'dark'
  const label = isDark ? 'Switch to light mode' : 'Switch to dark mode'

  const tone =
    variant === 'dark-header'
      ? 'border-[#55462B] bg-[#080808]/90 text-[#FAF7F0] hover:border-[#E8C779] hover:bg-[#171717]'
      : 'border-[var(--border-subtle)] bg-[var(--bg-surface)] text-[var(--text-secondary)] hover:border-[var(--border-gold)] hover:bg-[var(--bg-surface-secondary)]'

  return (
    <button
      type="button"
      onClick={toggleTheme}
      aria-label={label}
      aria-pressed={isDark}
      title={label}
      className={`inline-flex items-center justify-center gap-2 rounded-lg border px-2.5 py-2 text-xs font-semibold expo-focus-transition ${tone}`}
    >
      {isDark ? <Sun size={16} aria-hidden="true" className="text-[#E8C779]" /> : <Moon size={16} aria-hidden="true" className="text-[#805B16]" />}
      {!compact && <span className="hidden sm:inline">{isDark ? 'Light' : 'Dark'}</span>}
    </button>
  )
}
