import axios from 'axios'
import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { Link } from 'react-router'
import { api } from '../../services/api'
import { AuthLayout } from './AuthPages'
import { action, field } from './authShared'

export default function FacultyInvitationPage() {
  const [token, setToken] = useState(() => new URLSearchParams(window.location.hash.slice(1)).get('token'))
  const [accepted, setAccepted] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    if (window.location.hash) {
      window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
    }
  }, [])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!token || busy) return
    const form = new FormData(event.currentTarget)
    const password = String(form.get('password'))
    if (password !== form.get('confirmPassword')) {
      setError('The passwords do not match.')
      return
    }
    setBusy(true)
    setError('')
    try {
      await api.post('/auth/faculty-invitations/accept', { token, password })
      setToken(null)
      setAccepted(true)
    } catch (failure) {
      const status = axios.isAxiosError(failure) ? failure.response?.status : undefined
      if (status === 400) {
        setToken(null)
        setError('This invitation is invalid, expired or already used. Ask your college administrator to send a new invitation.')
      } else if (status === 409) {
        setToken(null)
        setError('An account already uses this invitation. Contact your college administrator.')
      } else if (status === 429) {
        setError('Too many attempts. Wait a minute and try again.')
      } else if (axios.isAxiosError(failure) && !failure.response) {
        setError('Could not reach ExpoSync. Check your connection and try again.')
      } else {
        setError('The invitation could not be accepted. Try again shortly.')
      }
    } finally {
      setBusy(false)
    }
  }

  return <AuthLayout title="Join as a faculty coordinator">
    {accepted ? <div className="space-y-4">
      <p role="status">Your college account is ready. Sign in with the email address that received this invitation.</p>
      <Link to="/login" className="inline-block text-[var(--accent-primary)] underline">Go to sign in</Link>
    </div> : token ? <form className="space-y-4" onSubmit={event => void submit(event)}>
      <p>Your college has invited you to become a faculty coordinator. Choose a password to accept.</p>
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
      <button className={action} disabled={busy}>{busy ? 'Accepting invitation…' : 'Set password and accept'}</button>
    </form> : <div className="space-y-4">
      {error ? <p role="alert" className="text-[var(--status-error-text)]">{error}</p>
        : <p role="alert">This invitation link is missing or has already been opened. Use the complete link from your invitation email.</p>}
    </div>}
  </AuthLayout>
}
