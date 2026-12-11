import { Activity } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Link } from 'react-router'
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
    <main className="grid min-h-dvh place-items-center bg-slate-950 px-6 py-16 text-slate-100">
      <section className="w-full max-w-2xl border-l-2 border-teal-400 bg-slate-900 p-8 sm:p-12">
        <h1 className="text-5xl font-semibold tracking-tight sm:text-7xl">ExpoSync</h1>
        <p className="mt-5 max-w-lg text-lg leading-relaxed text-slate-300">
          A Digital Platform for Industry–Academia Collaboration and Practical Industrial Exposure.
        </p>
        <p role="status" className="mt-8 flex items-center gap-2 text-sm text-teal-200">
          <Activity size={18} aria-hidden="true" />
          {message}
        </p>
        <nav aria-label="Account" className="mt-8 flex flex-wrap gap-5">
          <Link to="/login" className="rounded bg-teal-300 px-4 py-2 font-semibold text-slate-950">Sign in</Link>
          <Link to="/register" className="rounded border border-slate-500 px-4 py-2">Create an account</Link>
          <Link to="/verify-certificate" className="rounded border border-slate-600 px-4 py-2 text-slate-200 hover:border-teal-300 hover:text-white">
            Verify certificate
          </Link>
        </nav>
      </section>
    </main>
  )
}
