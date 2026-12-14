import { Link, Navigate, useLocation } from 'react-router'
import { homePortal } from '../../context/authSession'
import { useAuth } from '../../context/useAuth'
import { AuthLayout } from './AuthPages'

const errors: Record<string, string> = {
  account: 'No active linked account was found. Sign in with your password or register and link Google from your portal.',
  cancelled: 'Google sign-in was cancelled or could not be completed. Try again.',
  expired: 'This Google sign-in attempt expired. Start again.',
  identity: 'Google could not verify the required account details.',
  link: 'Google could not be linked. Confirm your password and use a Google account that is not linked elsewhere.',
  registration: 'Google registration could not be completed. If you already have an account, sign in and link Google from your portal.',
}

export default function GoogleCallbackPage() {
  const { account, loading } = useAuth()
  const location = useLocation()
  const query = new URLSearchParams(location.search)
  const result = query.get('result')
  const reason = query.get('reason') ?? ''

  if (result === 'application') return <Navigate to="/application" replace />

  if (result === 'success') {
    if (loading) return <p role="status" className="p-8">Completing sign-in…</p>
    if (account) return <Navigate to={`/portals/${homePortal(account.roles)}`} replace />
    return <AuthLayout title="Google sign-in">
      <p role="alert">Sign-in could not be completed. Try again or use your password.</p>
      <p className="mt-5"><Link className="text-[var(--accent-primary)] underline" to="/login">Return to sign in</Link></p>
    </AuthLayout>
  }

  if (result === 'registration-pending') {
    return <AuthLayout title="Registration submitted">
      <p role="status">Google verified your email. Your account still needs approval from your college or a platform administrator before you can sign in.</p>
      <p className="mt-5"><Link className="text-[var(--accent-primary)] underline" to="/login">Return to sign in</Link></p>
    </AuthLayout>
  }

  if (result === 'linked') {
    return <AuthLayout title="Google account linked">
      <p role="status">Your Google account is linked. You can use it the next time you sign in.</p>
      <p className="mt-5"><Link className="text-[var(--accent-primary)] underline" to={account ? `/portals/${homePortal(account.roles)}` : '/login'}>Continue</Link></p>
    </AuthLayout>
  }

  return <AuthLayout title="Google sign-in">
    <p role="alert">{errors[reason] ?? 'Google sign-in could not be completed. Try again.'}</p>
    <p className="mt-5"><Link className="text-[var(--accent-primary)] underline" to="/login">Return to sign in</Link></p>
  </AuthLayout>
}
