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
      ? 'border-slate-700 bg-slate-900/80 text-slate-100 hover:border-sky-400 hover:bg-slate-800'
      : 'border-[var(--border-subtle)] bg-[var(--bg-surface)] text-[var(--text-secondary)] hover:border-[var(--border-strong)] hover:bg-[var(--bg-surface-secondary)]'

  return (
    <button
      type="button"
      onClick={toggleTheme}
      aria-label={label}
      aria-pressed={isDark}
      title={label}
      className={`inline-flex items-center justify-center gap-2 rounded-lg border px-2.5 py-2 text-xs font-semibold expo-focus-transition ${tone}`}
    >
      {isDark ? <Sun size={16} aria-hidden="true" className="text-amber-400" /> : <Moon size={16} aria-hidden="true" className="text-blue-600" />}
      {!compact && <span className="hidden sm:inline">{isDark ? 'Light' : 'Dark'}</span>}
    </button>
  )
}
