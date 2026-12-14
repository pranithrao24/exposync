import { ArrowLeft } from 'lucide-react'
import { Link, useSearchParams } from 'react-router'
import CertificateVerificationPanel from '../../components/certificates/CertificateVerificationPanel'
import { ThemeToggle } from '../../components/ui/ThemeToggle'
import { button, secondary } from '../admin/AdminComponents'

export default function CertificateVerificationPage() {
  const [searchParams] = useSearchParams()
  const initialReference =
    searchParams.get('serial') ??
    searchParams.get('token') ??
    searchParams.get('reference') ??
    searchParams.get('ref') ??
    ''

  return (
    <main className="min-h-dvh bg-[var(--bg-page)] px-4 py-10 text-[var(--text-primary)] sm:px-8">
      <div className="mx-auto max-w-4xl space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-4 border-b border-[var(--border-subtle)] pb-4">
          <div>
            <Link to="/" className="text-xl font-bold tracking-tight text-[var(--text-primary)]">
              ExpoSync
            </Link>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              Public Certificate Authenticity Verification
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-3 text-sm">
            <ThemeToggle compact />
            <Link
              to="/"
              className={secondary}
            >
              <ArrowLeft size={15} aria-hidden="true" />
              Back to ExpoSync
            </Link>
            <Link
              to="/login"
              className={button}
            >
              Sign in
            </Link>
          </div>
        </div>

        <CertificateVerificationPanel initialReference={initialReference} />
      </div>
    </main>
  )
}
