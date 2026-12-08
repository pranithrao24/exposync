import axios from 'axios'
import { useEffect, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { Link, Navigate, useNavigate } from 'react-router'
import { homePortal } from '../../context/authSession'
import { useAuth } from '../../context/useAuth'
import { api } from '../../services/api'

const field = 'mt-1 w-full rounded border border-slate-300 bg-white px-3 py-2 text-slate-900'
const action = 'rounded bg-teal-700 px-4 py-2 font-semibold text-white hover:bg-teal-800 disabled:opacity-50'
const types = ['student', 'college', 'industry'] as const
type Kind = typeof types[number]
type College = { id: number; name: string }

function Layout({ title, children }: { title: string; children: ReactNode }) {
  return (
    <main className="min-h-dvh bg-slate-100 px-5 py-12 text-slate-900">
      <section className="mx-auto max-w-lg rounded-lg border border-slate-200 bg-white p-7 sm:p-10">
        <Link to="/" className="font-semibold text-teal-800">ExpoSync</Link>
        <h1 className="mb-6 mt-5 text-3xl font-semibold">{title}</h1>
        {children}
      </section>
    </main>
  )
}

export function LoginPage() {
  const { account, loading, login } = useAuth()
  const navigate = useNavigate()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    setBusy(true)
    setError('')
    try {
      const user = await login(String(data.get('email')), String(data.get('password')))
      navigate(`/portals/${homePortal(user.roles)}`, { replace: true })
    } catch (failure) {
      const status = axios.isAxiosError(failure) ? failure.response?.status : undefined
      setError(status === 429 ? 'Too many attempts. Wait a minute and try again.'
        : status === 401 ? 'Check your credentials and make sure your account has been verified.'
        : 'Sign-in is unavailable. Try again.')
    } finally {
      setBusy(false)
    }
  }
  if (account) return <Navigate to={`/portals/${homePortal(account.roles)}`} replace />
  return (
    <Layout title="Sign in">
      <form className="space-y-4" onSubmit={submit}>
        <label className="block">Email<input className={field} name="email" type="email" autoComplete="username" maxLength={254} required /></label>
        <label className="block">Password<input className={field} name="password" type="password" autoComplete="current-password" required /></label>
        {error && <p role="alert" className="text-red-700">{error}</p>}
        <button className={action} disabled={busy || loading}>Sign in</button>
      </form>
      <p className="mt-5"><Link className="text-teal-800 underline" to="/register">Create an account</Link></p>
    </Layout>
  )
}

export function RegistrationPage() {
  const [kind, setKind] = useState<Kind>('student')
  const [colleges, setColleges] = useState<College[]>([])
  const [collegeState, setCollegeState] = useState<'loading' | 'loaded' | 'error'>('loading')
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => {
    const controller = new AbortController()
    api.get<College[]>('/auth/colleges', { signal: controller.signal })
      .then(({ data }) => { setColleges(data); setCollegeState('loaded') })
      .catch(() => { if (!controller.signal.aborted) setCollegeState('error') })
    return () => controller.abort()
  }, [])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const password = String(data.get('password'))
    if (new TextEncoder().encode(password).length > 72) {
      setError('The password must fit within 72 UTF-8 bytes.')
      return
    }
    setBusy(true)
    setError('')
    try {
      await api.post(`/auth/register/${kind}`, {
        email: data.get('email'), password, displayName: data.get('displayName'),
        ...(kind === 'student' ? { collegeId: Number(data.get('collegeId')) }
          : { organizationName: data.get('organizationName') }),
      })
      setDone(true)
    } catch (failure) {
      const status = axios.isAxiosError(failure) ? failure.response?.status : undefined
      setError(status === 409 ? 'The account could not be created. If you already registered, contact your verifier.'
        : status === 400 ? 'Check the registration details and try again.' : 'Registration is unavailable. Try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <Layout title="Create an account">
      {done ? <p role="status">Registration received. Your account needs verification before you can sign in.</p>
        : <form className="space-y-4" onSubmit={submit}>
          <label className="block">Account type<select className={field} value={kind} onChange={event => setKind(event.target.value as Kind)}>
            {types.map(value => <option key={value} value={value}>{value[0].toUpperCase() + value.slice(1)}</option>)}
          </select></label>
          <label className="block">Full name<input className={field} name="displayName" autoComplete="name" maxLength={120} required /></label>
          <label className="block">Email<input className={field} name="email" type="email" autoComplete="email" maxLength={254} required /></label>
          <label className="block">Password<input className={field} name="password" type="password" autoComplete="new-password" minLength={12} maxLength={72} required /></label>
          <p className="text-sm text-slate-600">Use at least 12 characters.</p>
          {kind === 'student' ? <label className="block">Verified college
            <select className={field} name="collegeId" defaultValue="" required>
              <option value="">{collegeState === 'loading' ? 'Loading colleges…' : colleges.length ? 'Select your college' : 'No colleges available'}</option>
              {colleges.map(college => <option key={college.id} value={college.id}>{college.name}</option>)}
            </select>
            {collegeState === 'error' && <span role="alert">Could not load colleges.</span>}
          </label> : <label className="block">Organization name<input className={field} name="organizationName" autoComplete="organization" maxLength={160} required /></label>}
          {error && <p role="alert" className="text-red-700">{error}</p>}
          <button className={action} disabled={busy || (kind === 'student' && colleges.length === 0)}>Submit registration</button>
        </form>}
      <p className="mt-5"><Link to="/login" className="text-teal-800 underline">Back to sign in</Link></p>
    </Layout>
  )
}
