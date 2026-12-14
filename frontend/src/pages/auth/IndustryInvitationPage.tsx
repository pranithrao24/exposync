import axios from 'axios'
import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { Link } from 'react-router'
import { authorized } from '../../context/authSession'
import { useAuth } from '../../context/useAuth'
import { api } from '../../services/api'
import { AuthLayout } from './AuthPages'
import { action, field } from './authShared'

type Mode = 'new' | 'existing'

export default function IndustryInvitationPage() {
  const { account, loading, login, refreshSession } = useAuth()
  const [token, setToken] = useState(() => new URLSearchParams(window.location.hash.slice(1)).get('token'))
  const [mode, setMode] = useState<Mode>('new')
  const [accepted, setAccepted] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    if (window.location.hash) {
      window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
    }
  }, [])

  async function acceptSignedIn() {
    if (!token || busy) return
    setBusy(true)
    setError('')
    try {
      await authorized('post', '/auth/industry-invitations/accept', { token })
      setToken(null)
      setAccepted(true)
    } catch (failure) {
      setError(invitationError(failure))
    } finally {
      setBusy(false)
    }
  }

  async function createAccount(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!token || busy) return
    const form = new FormData(event.currentTarget)
    const password = String(form.get('password'))
    if (new TextEncoder().encode(password).length > 72) {
      setError('The password must fit within 72 UTF-8 bytes.')
      return
    }
    if (password !== form.get('confirmPassword')) {
      setError('The passwords do not match.')
      return
    }
    setBusy(true)
    setError('')
    try {
      await api.post('/auth/industry-invitations/accept', { token, password })
      setToken(null)
      setAccepted(true)
    } catch (failure) {
      setError(invitationError(failure))
    } finally {
      setBusy(false)
    }
  }

  async function signInAndAccept(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!token || busy) return
    const form = new FormData(event.currentTarget)
    setBusy(true)
    setError('')
    try {
      await login(String(form.get('email')), String(form.get('password')))
      await acceptWithCurrentSession(token)
      setToken(null)
      setAccepted(true)
    } catch (failure) {
      setError(invitationError(failure))
    } finally {
      setBusy(false)
    }
  }

  async function checkExistingSignIn() {
    setBusy(true)
    setError('')
    try {
      await refreshSession()
      if (!token) return
      await acceptWithCurrentSession(token)
      setToken(null)
      setAccepted(true)
    } catch (failure) {
      setError(invitationError(failure))
    } finally {
      setBusy(false)
    }
  }

  return <AuthLayout title="Join an industry team">
    {accepted ? <div className="space-y-4">
      <p role="status">Your industry account is ready. Sign in to open the Industry portal.</p>
      <Link to="/login" className="inline-block text-[var(--accent-primary)] underline">Go to sign in</Link>
    </div> : !token ? <p role="alert">This invitation link is missing or has already been opened. Use the complete link from your invitation email.</p>
      : loading ? <p role="status">Checking your session…</p>
        : account ? <div className="space-y-4">
          <p>You are signed in. Accepting will add the invited role only if this is the account and industry named in the invitation.</p>
          <button className={action} disabled={busy} onClick={() => void acceptSignedIn()}>
            {busy ? 'Accepting…' : 'Accept invitation'}
          </button>
          <p className="text-sm text-[var(--text-muted)]">If this is not the invited account, sign out and sign in with the right account before accepting.</p>
          {error && <p role="alert" className="text-sm text-[var(--status-error-text)]">{error}</p>}
          <button className="text-sm text-[var(--accent-primary)] underline" onClick={() => void refreshSession()}>Refresh signed-in account</button>
        </div> : mode === 'new' ? <form className="space-y-4" onSubmit={event => void createAccount(event)}>
          <p>Your industry invited you to become a supervisor or mentor. Choose a password to create your ExpoSync account.</p>
          <label className="block">New password
            <input className={field} name="password" type="password" autoComplete="new-password"
              minLength={12} maxLength={72} required disabled={busy} />
            <span className="mt-1 block text-sm text-[var(--text-muted)]">Use at least 12 characters.</span>
          </label>
          <label className="block">Confirm password
            <input className={field} name="confirmPassword" type="password" autoComplete="new-password"
              minLength={12} maxLength={72} required disabled={busy} />
          </label>
          {error && <p role="alert" className="text-sm text-[var(--status-error-text)]">{error}</p>}
          <button className={action} disabled={busy}>{busy ? 'Accepting invitation…' : 'Create account and accept'}</button>
          <p className="text-sm">Already have an ExpoSync account?{' '}
            <button type="button" className="text-[var(--accent-primary)] underline" onClick={() => { setError(''); setMode('existing') }}>
              Sign in to accept
            </button>
          </p>
        </form> : <form className="space-y-4" onSubmit={event => void signInAndAccept(event)}>
          <p>Sign in with the existing account that received this invitation. It must already belong to this industry.</p>
          <label className="block">Email
            <input className={field} name="email" type="email" autoComplete="username" maxLength={254} required disabled={busy} />
          </label>
          <label className="block">Password
            <input className={field} name="password" type="password" autoComplete="current-password" required disabled={busy} />
          </label>
          {error && <p role="alert" className="text-sm text-[var(--status-error-text)]">{error}</p>}
          <button className={action} disabled={busy}>{busy ? 'Signing in…' : 'Sign in and accept'}</button>
          <p className="text-sm text-[var(--text-muted)]">For a Google-only account, sign in through Google in a new tab, then return here and check the session.</p>
          <Link target="_blank" rel="noreferrer" to="/login" className="inline-block text-sm text-[var(--accent-primary)] underline">
            Open sign in in a new tab
          </Link>
          <button type="button" className="block text-sm text-[var(--accent-primary)] underline" disabled={busy}
            onClick={() => void checkExistingSignIn()}>Check signed-in Google account</button>
          <button type="button" className="text-sm text-[var(--accent-primary)] underline" onClick={() => { setError(''); setMode('new') }}>
            Create a new account instead
          </button>
        </form>}
  </AuthLayout>
}

async function acceptWithCurrentSession(token: string) {
  await authorized('post', '/auth/industry-invitations/accept', { token })
}

function invitationError(failure: unknown) {
  if (!axios.isAxiosError(failure)) return 'The invitation could not be accepted. Try again shortly.'
  const status = failure.response?.status
  if (status === 400) return 'This invitation is invalid, expired or already used. Ask the industry administrator to send a new invitation.'
  if (status === 401) return 'Sign in again before accepting this invitation.'
  if (status === 403 || status === 409) return 'This invitation requires the active account that received it and a matching industry. Check the account, then try again.'
  if (status === 429) return 'Too many attempts. Wait a minute and try again.'
  if (!failure.response) return 'Could not reach ExpoSync. Check your connection and try again.'
  return 'The invitation could not be accepted. Try again shortly.'
}
