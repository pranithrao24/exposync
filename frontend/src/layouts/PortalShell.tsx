import { useEffect, useState } from 'react'
import { Link, Navigate, useNavigate } from 'react-router'
import { authorized, homePortal, portalRoles } from '../context/authSession'
import { useAuth } from '../context/useAuth'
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

  return <section className="mt-8 rounded-lg border border-slate-200 bg-white p-6">
    <h2 className="text-xl font-semibold">Pending {scope}</h2>
    <p className="mt-2 text-sm text-slate-600">Confirm the applicant’s identity, affiliation, and email ownership through your institution’s verification process before approval.</p>
    {error && <p role="alert" className="mt-3 text-red-700">{error}</p>}
    {!pending && !error && <p role="status" className="mt-4">Loading registrations…</p>}
    {pending?.length === 0 && <p className="mt-4">No registrations awaiting approval.</p>}
    <ul className="mt-4 divide-y divide-slate-200">
      {pending?.map(row => <li className="py-4" key={row.id}>
        <p className="font-semibold">{row.name}</p>
        <p className="break-all text-sm text-slate-600">{row.email} · {row.kind.toLowerCase()}</p>
        {selected === row.id
          ? <div className="mt-3 flex flex-wrap gap-3">
            <button disabled={busy} onClick={() => void approve(row.id)} className="rounded bg-teal-700 px-3 py-2 text-white">I verified this applicant. Approve</button>
            <button disabled={busy} onClick={() => setSelected(null)} className="rounded border px-3 py-2">Cancel</button>
          </div>
          : <button disabled={busy} onClick={() => setSelected(row.id)} className="mt-2 text-teal-800 underline">Review approval</button>}
      </li>)}
    </ul>
  </section>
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

  return <div className="min-h-dvh bg-slate-100 text-slate-900">
    <header className="border-b border-slate-700 bg-slate-950 px-6 py-4 text-white">
      <nav className="mx-auto flex max-w-5xl items-center justify-between" aria-label="Portal">
        <Link to="/" className="font-semibold">ExpoSync</Link>
        <button onClick={() => void signOut()} className="rounded border border-slate-500 px-3 py-2">Sign out</button>
      </nav>
    </header>
    <main className="mx-auto max-w-5xl px-6 py-10">
      <h1 className="text-3xl font-semibold">{titles[portal]} portal</h1>
      <p className="mt-2 text-slate-600">Signed in as {account.roles.map(role => role.toLowerCase().replaceAll('_', ' ')).join(', ')}.</p>
      {portal === 'admin' && <VerificationQueue scope="organizations" />}
      {portal === 'college' && <VerificationQueue scope="students" />}
    </main>
  </div>
}
