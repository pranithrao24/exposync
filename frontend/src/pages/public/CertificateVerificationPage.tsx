import { ArrowLeft } from 'lucide-react'
import { Link, useSearchParams } from 'react-router'
import CertificateVerificationPanel from '../../components/certificates/CertificateVerificationPanel'

export default function CertificateVerificationPage() {
  const [searchParams] = useSearchParams()
  const initialReference =
    searchParams.get('serial') ??
    searchParams.get('token') ??
    searchParams.get('reference') ??
    searchParams.get('ref') ??
    ''

  return (
    <main className="min-h-dvh bg-slate-50 px-4 py-10 text-slate-900 sm:px-8">
      <div className="mx-auto max-w-4xl space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-200 pb-4">
          <div>
            <Link to="/" className="text-xl font-bold tracking-tight text-slate-950">
              ExpoSync
            </Link>
            <p className="mt-1 text-sm text-slate-600">
              Public Certificate Authenticity Verification
            </p>
          </div>
          <div className="flex flex-wrap gap-3 text-sm">
            <Link
              to="/"
              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-2 font-medium text-slate-700 hover:bg-slate-50"
            >
              <ArrowLeft size={15} aria-hidden="true" />
              Back to ExpoSync
            </Link>
            <Link
              to="/login"
              className="rounded-lg bg-slate-900 px-3 py-2 font-medium text-white hover:bg-slate-800"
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
