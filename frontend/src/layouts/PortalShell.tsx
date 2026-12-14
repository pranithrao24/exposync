import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import axios from 'axios'
import { Link, Navigate, useNavigate } from 'react-router'
import { authorized, homePortal, portalRoles } from '../context/authSession'
import { useAuth } from '../context/useAuth'
import { api } from '../services/api'
import type { Portal } from '../context/authSession'

const titles = { student: 'Student', college: 'College', industry: 'Industry', admin: 'Platform Admin' }
type Pending = { id: number; name: string; kind: string; email: string }

function VerificationQueue({ scope }: { scope: 'organizations' | 'students' }) {
  const [pending, setPending] = useState<Pending[] | null>(null)
  const [selected, setSelected] = useState<number | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    authorized<Pending[]>('get', `/verification/${scope}`)
      .then(data => { if (active) setPending(data) })
      .catch(() => { if (active) setError('Could not load registrations.') })
    return () => { active = false }
  }, [scope])

  async function approve(id: number) {
    setBusy(true)
    setError('')
    try {
      await authorized('post', `/verification/${scope}/${id}/approve`, { identityAndEmailVerified: true })
      setPending(rows => rows?.filter(row => row.id !== id) ?? null)
      setSelected(null)
    } catch {
      setError('Approval failed. Refresh the page and try again.')
    } finally {
      setBusy(false)
    }
  }

  return <section className="mt-8 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6">
    <h2 className="text-xl font-semibold">Pending {scope}</h2>
    <p className="mt-2 text-sm text-[var(--text-muted)]">Only applicants who verified their email appear here. Confirm their identity and affiliation before approving.</p>
    {error && <p role="alert" className="mt-3 text-[var(--status-error-text)]">{error}</p>}
    {!pending && !error && <p role="status" className="mt-4">Loading registrations…</p>}
    {pending?.length === 0 && <p className="mt-4">No registrations awaiting approval.</p>}
    <ul className="mt-4 divide-y divide-[var(--border-subtle)]">
      {pending?.map(row => <li className="py-4" key={row.id}>
        <p className="font-semibold">{row.name}</p>
        <p className="break-all text-sm text-[var(--text-muted)]">{row.email} · {row.kind.toLowerCase()}</p>
        {selected === row.id
          ? <div className="mt-3 flex flex-wrap gap-3">
            <button disabled={busy} onClick={() => void approve(row.id)} className="rounded bg-[#B68B35] px-3 py-2 text-white">Confirm identity and affiliation</button>
            <button disabled={busy} onClick={() => setSelected(null)} className="rounded border px-3 py-2">Cancel</button>
          </div>
          : <button disabled={busy} onClick={() => setSelected(row.id)} className="mt-2 text-[var(--accent-primary)] underline">Review approval</button>}
      </li>)}
    </ul>
  </section>
}

function GoogleAccountLink({ portal }: { portal: Portal }) {
  const [enabled, setEnabled] = useState(false)
  const [browserOrigin, setBrowserOrigin] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => {
    const controller = new AbortController()
    api.get<{ enabled: boolean; browserOrigin: string }>('/auth/google/status', { signal: controller.signal })
      .then(({ data }) => { setEnabled(data.enabled); setBrowserOrigin(data.browserOrigin) })
      .catch(() => { if (!controller.signal.aborted) setEnabled(false) })
    return () => controller.abort()
  }, [])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      const result = await authorized<{ authorizationUrl: string }>(
        'post', '/auth/google/link/start', { password },
      )
      const target = new URL(result.authorizationUrl, window.location.origin)
      if (target.origin !== window.location.origin
        || target.pathname !== '/api/v1/oauth2/authorization/google'
        || target.search || target.hash) {
        throw new Error('Invalid Google authorization destination.')
      }
      window.location.assign(target.href)
    } catch (failure) {
      const status = axios.isAxiosError(failure) ? failure.response?.status : undefined
      setError(status === 401 ? 'Password could not be confirmed. Sign in again and retry.'
        : 'Google account linking could not be started. Try again.')
      setBusy(false)
    }
  }

  return <section className="mt-8 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6">
    <h2 className="text-xl font-semibold">Link Google account</h2>
    <p className="mt-2 text-sm text-[var(--text-muted)]">Confirm your password, then sign in to Google to link that identity to this account.</p>
    {!enabled && <p className="mt-3 text-sm text-[var(--text-muted)]">Google Sign-In is not configured.</p>}
    {enabled && browserOrigin !== window.location.origin && <p role="alert" className="mt-3 text-sm text-[var(--status-warning-text)]">
      Open the configured app origin to link Google: <a className="underline" href={`${browserOrigin}/portals/${portal}`}>{browserOrigin}</a>.
    </p>}
    <form className="mt-4 flex flex-wrap items-end gap-3" onSubmit={event => void submit(event)}>
      <label className="min-w-64 flex-1">Current password
        <input className="mt-1 w-full rounded border border-[var(--border-strong)] px-3 py-2" type="password"
          autoComplete="current-password" value={password} onChange={event => setPassword(event.target.value)} required />
      </label>
      <button className="rounded bg-[#B68B35] px-4 py-2 font-semibold text-white disabled:opacity-50"
        disabled={!enabled || browserOrigin !== window.location.origin || busy}>
        {busy ? 'Connecting to Google…' : 'Link Google'}
      </button>
    </form>
    {error && <p role="alert" className="mt-3 text-[var(--status-error-text)]">{error}</p>}
  </section>
}

export function GoogleConnection({ portal, googleLinked, passwordAvailable }: {
  portal: Portal; googleLinked: boolean; passwordAvailable: boolean
}) {
  if (googleLinked) return <section className="mt-8 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6">
    <h2 className="text-xl font-semibold">Google account connected</h2>
  </section>
  return googleLinked === false && passwordAvailable === true ? <GoogleAccountLink portal={portal} /> : null
}

export function PortalShell({ portal }: { portal: Portal }) {
  const { account, loading, logout } = useAuth()
  const navigate = useNavigate()
  const [authorizedKey, setAuthorizedKey] = useState('')
  const [errorKey, setErrorKey] = useState('')
  const [logoutFailed, setLogoutFailed] = useState(false)
  const accessible = !!account && account.roles.some(role => portalRoles[portal].includes(role))
  const key = accessible ? `${account.id}:${portal}` : ''
  useEffect(() => {
    if (!key) return
    let active = true
    authorized('get', `/portals/${portal}`)
      .then(() => { if (active) setAuthorizedKey(key) })
      .catch(() => { if (active) setErrorKey(key) })
    return () => { active = false }
  }, [key, portal])

  async function signOut() {
    try {
      await logout()
      navigate('/login', { replace: true })
    } catch {
      setLogoutFailed(true)
    }
  }

  if (logoutFailed) return <main className="p-8"><p role="alert">Server sign-out could not be confirmed.</p>
    <button className="mt-4 rounded border px-3 py-2" onClick={() => void signOut()}>Retry sign-out</button></main>
  if (loading) return <p role="status" className="p-8">Checking your session…</p>
  if (!account) return <Navigate to="/login" replace />
  if (!accessible) return <Navigate to={`/portals/${homePortal(account.roles)}`} replace />
  if (errorKey === key) return <p role="alert" className="p-8">The server could not authorize this portal.</p>
  if (authorizedKey !== key) return <p role="status" className="p-8">Checking portal access…</p>

  return <div className="min-h-dvh bg-[var(--bg-surface-secondary)] text-[var(--text-primary)]">
    <header className="border-b border-slate-700 bg-slate-950 px-6 py-4 text-white">
      <nav className="mx-auto flex max-w-5xl items-center justify-between" aria-label="Portal">
        <Link to="/" className="font-semibold">ExpoSync</Link>
        <button onClick={() => void signOut()} className="rounded border border-slate-500 px-3 py-2">Sign out</button>
      </nav>
    </header>
    <main className="mx-auto max-w-5xl px-6 py-10">
      <h1 className="text-3xl font-semibold">{titles[portal]} portal</h1>
      <p className="mt-2 text-[var(--text-muted)]">Signed in as {account.roles.map(role => role.toLowerCase().replaceAll('_', ' ')).join(', ')}.</p>
      <GoogleConnection portal={portal} googleLinked={account.googleLinked} passwordAvailable={account.passwordAvailable} />
      {portal === 'college' && <VerificationQueue scope="students" />}
    </main>
  </div>
}
