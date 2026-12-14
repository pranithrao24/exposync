import { Activity } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { ThemeToggle } from '../../components/ui/ThemeToggle'
import { api } from '../../services/api'

export default function LandingPage() {
  const [message, setMessage] = useState('Checking backend connectivity…')

  useEffect(() => {
    const request = new AbortController()
    api.get<{ status: string; application: string }>('/health', { signal: request.signal })
      .then(({ data }) => {
        if (!request.signal.aborted) {
          setMessage(data?.status === 'UP' && data.application === 'ExpoSync'
            ? 'Backend connected'
            : 'Backend unavailable')
        }
      })
      .catch(() => {
        if (!request.signal.aborted) setMessage('Backend unavailable')
      })
    return () => request.abort()
  }, [])

  return (
    <main className="grid min-h-dvh place-items-center bg-[var(--bg-page)] px-4 py-12 text-[var(--text-primary)] sm:px-6 sm:py-16">
      <section className="expo-slide-up w-full max-w-2xl rounded-2xl border border-[var(--border-subtle)] border-l-4 border-l-[#2563EB] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-md)] sm:p-12">
        <div className="flex items-start justify-between gap-3">
          <h1 className="text-4xl font-semibold tracking-tight sm:text-7xl">ExpoSync</h1>
          <ThemeToggle />
        </div>
        <p className="mt-5 max-w-lg text-lg leading-relaxed text-[var(--text-secondary)]">
          A Digital Platform for Industry–Academia Collaboration and Practical Industrial Exposure.
        </p>
        <p role="status" className="mt-8 flex items-center gap-2 text-sm text-[#2563EB] dark:text-[#38BDF8]">
          <Activity size={18} aria-hidden="true" />
          {message}
        </p>
        <nav aria-label="Account" className="mt-8 flex flex-wrap gap-4">
          <Link to="/login" className="rounded-lg bg-[var(--btn-primary-bg)] px-4 py-2 font-semibold text-[var(--btn-primary-text)] hover:bg-[var(--btn-primary-hover)] expo-focus-transition">Sign in</Link>
          <Link to="/register" className="rounded-lg border border-[var(--border-strong)] bg-[var(--btn-secondary-bg)] px-4 py-2 font-medium text-[var(--btn-secondary-text)] hover:bg-[var(--btn-secondary-hover)] expo-focus-transition">Create an account</Link>
          <Link to="/verify-certificate" className="rounded-lg border border-[var(--border-subtle)] px-4 py-2 text-[var(--text-secondary)] hover:border-[#2563EB] hover:text-[var(--text-primary)] expo-focus-transition">
            Verify certificate
          </Link>
        </nav>
      </section>
    </main>
  )
}
