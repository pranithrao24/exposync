import axios from 'axios'
import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Link } from 'react-router'
import { api } from '../../services/api'
import { AuthLayout } from './AuthPages'

const button = 'expo-btn-gold rounded-lg px-4 py-2.5 font-semibold'

export default function EmailVerificationPage() {
  const [token, setToken] = useState(() => new URLSearchParams(window.location.hash.slice(1)).get('token'))
  const [outcome, setOutcome] = useState<'verified' | 'invalid' | 'requested' | ''>('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const linkVersion = useRef(0)

  useEffect(() => {
    function removeFragment() {
      if (window.location.hash) {
        window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
      }
    }

    function acceptLink() {
      const incoming = new URLSearchParams(window.location.hash.slice(1)).get('token')
      if (!incoming) return
      linkVersion.current++
      setToken(incoming)
      setOutcome('')
      setError('')
      setBusy(false)
      removeFragment()
    }

    removeFragment()
    window.addEventListener('hashchange', acceptLink)
    return () => window.removeEventListener('hashchange', acceptLink)
  }, [])

  async function confirm() {
    if (!token || busy) return
    const version = linkVersion.current
    setBusy(true)
    setError('')
    try {
      await api.post('/auth/email/verify', { token })
      if (version !== linkVersion.current) return
      setToken(null)
      setOutcome('verified')
    } catch (failure) {
      if (version !== linkVersion.current) return
      const status = axios.isAxiosError(failure) ? failure.response?.status : undefined
      if (status === 400) {
        setToken(null)
        setOutcome('invalid')
      } else if (status === 429) {
        setError('Too many attempts. Wait a minute and try again.')
      } else if (axios.isAxiosError(failure) && !failure.response) {
        setError('Could not reach the verification service. Check your connection and try again.')
      } else if (status !== undefined && status >= 500) {
        setError('Verification is temporarily unavailable. Try again shortly.')
      } else {
        setError('Could not verify this email right now. Try again.')
      }
    } finally {
      if (version === linkVersion.current) setBusy(false)
    }
  }

  async function resend(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy) return
    const email = new FormData(event.currentTarget).get('email')
    const version = linkVersion.current
    setBusy(true)
    setOutcome('')
    setError('')
    try {
      await api.post('/auth/email/resend', { email })
      if (version !== linkVersion.current) return
      setOutcome('requested')
    } catch (failure) {
      if (version !== linkVersion.current) return
      const status = axios.isAxiosError(failure) ? failure.response?.status : undefined
      setError(status === 429 ? 'Too many requests. Wait a minute and try again.' : 'Could not request a link. Try again.')
    } finally {
      if (version === linkVersion.current) setBusy(false)
    }
  }

  return <AuthLayout title="Verify your email">
    {outcome === 'verified' ? <p role="status">Email verified. Your account still needs approval from your college or a platform administrator before you can sign in.</p>
      : token ? <div className="space-y-4">
        <p>Confirm that this email address belongs to you. Your registration will be reviewed separately.</p>
        <button type="button" className={button} disabled={busy} onClick={() => void confirm()}>
          {busy ? 'Verifying…' : 'Confirm email address'}
        </button>
      </div> : <div className="space-y-4">
        <p>{outcome === 'invalid' ? 'This link is invalid, expired, or already used. Request a new verification email below.'
          : 'Open the link in your verification email or request a new link below.'}</p>
        <form className="space-y-4" onSubmit={resend}>
          <label className="block">Registration email
            <input name="email" type="email" required maxLength={254} autoComplete="email"
              className="mt-1 w-full rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-2 text-[var(--text-primary)]" />
          </label>
          <button className={button} disabled={busy}>{busy ? 'Requesting…' : 'Resend verification email'}</button>
        </form>
        {outcome === 'requested' && <p role="status">If this address has a pending registration and can receive a new link, check its inbox and spam folder.</p>}
      </div>}
    {error && <p role="alert" className="mt-4 text-[var(--status-error-text)] dark:text-rose-400">{error}</p>}
    <p className="mt-6"><Link to="/login" className="font-semibold text-[var(--accent-primary)] underline">Return to sign in</Link></p>
  </AuthLayout>
}
