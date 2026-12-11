import axios from 'axios'
import { useEffect, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { Link, Navigate, useNavigate } from 'react-router'
import { homePortal } from '../../context/authSession'
import { useAuth } from '../../context/useAuth'
import { api } from '../../services/api'

export const field = 'mt-1 w-full rounded border border-slate-300 bg-white px-3 py-2 text-slate-900'
export const action = 'rounded bg-teal-700 px-4 py-2 font-semibold text-white hover:bg-teal-800 disabled:opacity-50'
export const documentTypes = '.pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png'
const types = ['student', 'college', 'industry'] as const
type Kind = typeof types[number]
type College = { id: number; name: string }
type GoogleStatus = { enabled: boolean; browserOrigin: string }
type GoogleAvailability = { loading: boolean; status: GoogleStatus | null }

export function useGoogleAvailability(): GoogleAvailability {
  const [availability, setAvailability] = useState<GoogleAvailability>({ loading: true, status: null })
  useEffect(() => {
    const controller = new AbortController()
    api.get<GoogleStatus>('/auth/google/status', { signal: controller.signal })
      .then(({ data }) => setAvailability({ loading: false, status: data }))
      .catch(() => { if (!controller.signal.aborted) setAvailability({ loading: false, status: null }) })
    return () => controller.abort()
  }, [])
  return availability
}

export async function beginGoogleFlow(path: string, body?: object) {
  const { data } = await api.post<{ authorizationUrl: string }>(path, body ?? {})
  const target = new URL(data.authorizationUrl, window.location.origin)
  if (target.origin !== window.location.origin
    || target.pathname !== '/api/v1/oauth2/authorization/google'
    || target.search || target.hash) {
    throw new Error('Invalid Google authorization destination.')
  }
  window.location.assign(target.href)
}

function withEvidence(details: object, fields: FormData, kind: Kind) {
  if (kind === 'student') return details
  const evidence = new FormData()
  evidence.append('registration', new Blob([JSON.stringify(details)], { type: 'application/json' }))
  const documents = kind === 'college' ? ['institution', 'affiliation', 'representative'] : ['institution', 'representative']
  for (const name of documents) {
    const file = fields.get(name)
    if (!(file instanceof File) || file.size === 0 || file.size > 2 * 1024 * 1024) {
      throw new Error('Select a PDF, JPG, JPEG or PNG up to 2 MB for every required document.')
    }
    evidence.append(name, file)
  }
  return evidence
}

function GoogleAvailabilityMessage({ availability }: { availability: GoogleAvailability }) {
  if (availability.loading) return <p className="mt-3 text-sm text-slate-600">Checking Google Sign-In availability…</p>
  if (!availability.status?.enabled) return <p className="mt-3 text-sm text-slate-600">Google Sign-In is not configured.</p>
  if (availability.status.browserOrigin !== window.location.origin) {
    const destination = `${availability.status.browserOrigin}${window.location.pathname}`
    return <p role="alert" className="mt-3 text-sm text-amber-800">
      Google Sign-In requires the configured app origin. <a className="underline" href={destination}>Open it here</a>.
    </p>
  }
  return null
}

export function AuthLayout({ title, children }: { title: string; children: ReactNode }) {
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
  const google = useGoogleAvailability()
  const [busy, setBusy] = useState(false)
  const [googleBusy, setGoogleBusy] = useState(false)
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
  async function googleLogin() {
    setGoogleBusy(true)
    setError('')
    try {
      await beginGoogleFlow('/auth/google/login/start')
    } catch {
      setError('Google sign-in could not be started. Try again or use your password.')
      setGoogleBusy(false)
    }
  }
  if (account) return <Navigate to={`/portals/${homePortal(account.roles)}`} replace />
  return (
    <AuthLayout title="Sign in">
      <form className="space-y-4" onSubmit={submit}>
        <label className="block">Email<input className={field} name="email" type="email" autoComplete="username" maxLength={254} required /></label>
        <label className="block">Password<input className={field} name="password" type="password" autoComplete="current-password" required /></label>
        {error && <p role="alert" className="text-red-700">{error}</p>}
        <button className={action} disabled={busy || loading}>Sign in</button>
      </form>
      <div className="mt-5 border-t border-slate-200 pt-5">
        <button type="button" className={action}
          disabled={google.loading || !google.status?.enabled
            || google.status.browserOrigin !== window.location.origin || googleBusy}
          onClick={() => void googleLogin()}>
          {googleBusy ? 'Connecting to Google…' : 'Continue with Google'}
        </button>
        <GoogleAvailabilityMessage availability={google} />
      </div>
      <p className="mt-5"><Link className="text-teal-800 underline" to="/register">Create an account</Link></p>
      <p className="mt-3"><Link className="text-teal-800 underline" to="/application">Review or update an organization application</Link></p>
      <p className="mt-3"><Link className="text-teal-800 underline" to="/verify-email">Resend verification email</Link></p>
    </AuthLayout>
  )
}

export function RegistrationPage() {
  const [kind, setKind] = useState<Kind>('student')
  const [method, setMethod] = useState<'password' | 'google'>('password')
  const google = useGoogleAvailability()
  const [colleges, setColleges] = useState<College[]>([])
  const [collegeState, setCollegeState] = useState<'loading' | 'loaded' | 'error'>('loading')
  const [busy, setBusy] = useState(false)
  const [googleBusy, setGoogleBusy] = useState(false)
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
    if (method === 'google') {
      setGoogleBusy(true)
      setError('')
      try {
        await beginGoogleFlow('/auth/google/register/start', withEvidence({
          kind,
          displayName: data.get('displayName'),
          ...(kind === 'student' ? { collegeId: Number(data.get('collegeId')) }
            : { organizationName: data.get('organizationName') }),
        }, data, kind))
      } catch (failure) {
        const status = axios.isAxiosError(failure) ? failure.response?.status : undefined
        setError(!axios.isAxiosError(failure) && failure instanceof Error ? failure.message
          : status === 400 || status === 413 ? 'Check the registration details and document files.'
          : 'Google registration could not be started. Try again.')
        setGoogleBusy(false)
      }
      return
    }
    const password = String(data.get('password'))
    if (new TextEncoder().encode(password).length > 72) {
      setError('The password must fit within 72 UTF-8 bytes.')
      return
    }
    setBusy(true)
    setError('')
    try {
      await api.post(`/auth/register/${kind}`, withEvidence({
        email: data.get('email'), password, displayName: data.get('displayName'),
        ...(kind === 'student' ? { collegeId: Number(data.get('collegeId')) }
          : { organizationName: data.get('organizationName') }),
      }, data, kind))
      setDone(true)
    } catch (failure) {
      const status = axios.isAxiosError(failure) ? failure.response?.status : undefined
      setError(!axios.isAxiosError(failure) && failure instanceof Error ? failure.message
        : status === 409 ? 'The account could not be created. If you already registered, contact your verifier.'
        : status === 400 || status === 413 ? 'Check the registration details and document files.' : 'Registration is unavailable. Try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <AuthLayout title="Create an account">
      {done ? <p role="status">If eligible, check your inbox for a verification link. After verifying your email, wait for your college or a platform administrator to approve the account.</p>
        : <form className="space-y-4" onSubmit={submit}>
          <label className="block">Account type<select className={field} value={kind} onChange={event => setKind(event.target.value as Kind)}>
            {types.map(value => <option key={value} value={value}>{value[0].toUpperCase() + value.slice(1)}</option>)}
          </select></label>
          <label className="block">Full name<input className={field} name="displayName" autoComplete="name" maxLength={120} required /></label>
          {method === 'password' ? <>
            <label className="block">Email<input className={field} name="email" type="email" autoComplete="email" maxLength={254} required /></label>
            <label className="block">Password<input className={field} name="password" type="password" autoComplete="new-password" minLength={12} maxLength={72} required /></label>
            <p className="text-sm text-slate-600">Use at least 12 characters.</p>
          </> : <p className="text-sm text-slate-600">Google will provide your verified email address after you sign in.</p>}
          {kind === 'student' ? <label className="block">Verified college
            <select className={field} name="collegeId" defaultValue="" required>
              <option value="">{collegeState === 'loading' ? 'Loading colleges…' : colleges.length ? 'Select your college' : 'No colleges available'}</option>
              {colleges.map(college => <option key={college.id} value={college.id}>{college.name}</option>)}
            </select>
            {collegeState === 'error' && <span role="alert">Could not load colleges.</span>}
          </label> : <label className="block">Organization name<input className={field} name="organizationName" autoComplete="organization" maxLength={160} required /></label>}
          {kind !== 'student' && <fieldset className="space-y-3 rounded-lg border border-slate-200 p-4">
            <legend className="px-1 font-semibold">Verification documents</legend>
            <p className="text-sm text-slate-600">Upload PDF, JPG, JPEG or PNG files up to 2 MB each. Only authorized reviewers can access them.</p>
            <label className="block">{kind === 'college' ? 'Institutional recognition' : 'Business registration'}
              <input key={kind} className={field} name="institution" type="file" accept={documentTypes} required />
            </label>
            {kind === 'college' && <label className="block">Institutional affiliation
              <input className={field} name="affiliation" type="file" accept={documentTypes} required />
            </label>}
            <label className="block">Representative authorization
              <input className={field} name="representative" type="file" accept={documentTypes} required />
            </label>
          </fieldset>}
          {error && <p role="alert" className="text-red-700">{error}</p>}
          {method === 'password'
            ? <div className="flex flex-wrap gap-3">
              <button className={action} disabled={busy || (kind === 'student' && colleges.length === 0)}>Submit registration</button>
              <button type="button" className="rounded border border-slate-300 px-4 py-2 font-semibold text-teal-800 disabled:opacity-50"
                disabled={google.loading || !google.status?.enabled
                  || google.status.browserOrigin !== window.location.origin || googleBusy}
                onClick={() => { setError(''); setMethod('google') }}>
                Register with Google
              </button>
            </div>
            : <div className="flex flex-wrap gap-3">
              <button className={action} disabled={googleBusy || !google.status?.enabled
                || google.status.browserOrigin !== window.location.origin || (kind === 'student' && colleges.length === 0)}>
                {googleBusy ? 'Connecting to Google…' : 'Continue with Google'}
              </button>
              <button type="button" className="rounded border border-slate-300 px-4 py-2 font-semibold"
                disabled={googleBusy} onClick={() => { setError(''); setMethod('password') }}>
                Use email and password
              </button>
            </div>}
          {method === 'password' && <GoogleAvailabilityMessage availability={google} />}
          {method === 'google' && google.status?.enabled
            && google.status.browserOrigin !== window.location.origin
            && <GoogleAvailabilityMessage availability={google} />}
        </form>}
      {done && <p className="mt-5"><Link to="/verify-email" className="text-teal-800 underline">Request a new verification link</Link></p>}
      <p className="mt-5"><Link to="/login" className="text-teal-800 underline">Back to sign in</Link></p>
    </AuthLayout>
  )
}
