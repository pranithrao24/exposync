import { useEffect, useState } from 'react'
import { Copy, QrCode, RefreshCw, ShieldAlert } from 'lucide-react'
import { Status, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import type { AttendanceQrToken } from '../../types/attendance'

export default function AttendanceQrView({
  title,
  description,
  qrToken,
  unavailableReason,
  eligible,
  ineligibilityReason,
  loading,
  onRefresh,
  refreshBusy,
}: {
  title: string
  description: string
  qrToken: AttendanceQrToken | null
  unavailableReason: string | null
  eligible: boolean
  ineligibilityReason?: string | null
  loading?: boolean
  onRefresh?: () => void
  refreshBusy?: boolean
}) {
  const [copied, setCopied] = useState(false)
  const [nowMs, setNowMs] = useState(() => Date.now())

  useEffect(() => {
    const expiresAt = qrToken?.expiresAt
    if (!expiresAt) return
    const target = new Date(expiresAt).getTime()
    const delay = target - Date.now()
    if (delay <= 0) {
      const id = window.setTimeout(() => setNowMs(Date.now()), 0)
      return () => window.clearTimeout(id)
    }
    const id = window.setTimeout(() => setNowMs(Date.now()), delay)
    return () => window.clearTimeout(id)
  }, [qrToken?.expiresAt])

  const expired = Boolean(
    qrToken?.expiresAt && new Date(qrToken.expiresAt).getTime() <= nowMs,
  )
  const validImage = Boolean(
    qrToken?.qrImageDataUrl && qrToken.qrImageDataUrl.startsWith('data:image/'),
  )

  async function copyToken() {
    if (!qrToken?.token || !navigator.clipboard) return
    try {
      await navigator.clipboard.writeText(qrToken.token)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 2000)
    } catch {
      setCopied(false)
    }
  }

  return (
    <section className={panel + ' p-6'}>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="max-w-xl">
          <h3 className="flex items-center gap-2 text-lg font-semibold">
            <QrCode size={18} className="text-teal-800" aria-hidden="true" />
            {title}
          </h3>
          <p className="mt-1 text-sm text-slate-600">{description}</p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {!eligible ? (
            <Status value="REJECTED" />
          ) : qrToken?.revoked ? (
            <Status value="CANCELLED" />
          ) : expired ? (
            <Status value="EXPIRED" />
          ) : qrToken?.token ? (
            <Status value="ACTIVE" />
          ) : (
            <span className="inline-block rounded-full bg-slate-100 px-2.5 py-1 text-xs font-semibold text-slate-700">
              QR unavailable
            </span>
          )}
          {onRefresh && (
            <button
              type="button"
              className={secondary}
              disabled={!eligible || !qrToken || Boolean(refreshBusy) || Boolean(unavailableReason)}
              onClick={onRefresh}
            >
              <RefreshCw size={15} aria-hidden="true" />
              {refreshBusy ? 'Refreshing…' : 'Refresh QR'}
            </button>
          )}
        </div>
      </div>

      {!eligible ? (
        <div role="status" className="mt-4 flex items-start gap-3 rounded-lg border border-rose-200 bg-rose-50 p-4 text-sm text-rose-900">
          <ShieldAlert size={18} className="mt-0.5 shrink-0" aria-hidden="true" />
          <p>{ineligibilityReason ?? 'This booking is not eligible for attendance QR issuance.'}</p>
        </div>
      ) : loading ? (
        <p role="status" className="mt-4 text-sm text-slate-600">Loading backend QR token…</p>
      ) : unavailableReason || !qrToken || (!qrToken.token && !validImage) ? (
        <div role="status" className="mt-4 flex items-start gap-3 rounded-lg border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950">
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>
            {unavailableReason
              ?? 'No backend-issued QR token is available yet. ExpoSync does not generate client-side QR codes or tokens.'}
          </p>
        </div>
      ) : (
        <div className="mt-5 flex flex-wrap items-center gap-6 border-t border-slate-100 pt-5">
          {validImage && qrToken.qrImageDataUrl ? (
            <img
              src={qrToken.qrImageDataUrl}
              alt="Backend-issued attendance QR code"
              className="size-40 rounded-lg border border-slate-200 bg-white p-2"
            />
          ) : (
            <div className="grid size-40 place-items-center rounded-lg border border-dashed border-slate-300 bg-slate-50 p-4 text-center text-xs text-slate-600">
              QR image not attached; use the backend-issued token below.
            </div>
          )}

          <div className="min-w-0 flex-1 space-y-3 text-sm">
            {qrToken.token && (
              <div>
                <p className="text-xs font-medium text-slate-500">Backend-issued attendance token</p>
                <div className="mt-1 flex flex-wrap items-center gap-2">
                  <code className="max-w-full break-all rounded bg-slate-100 px-2.5 py-1.5 font-mono text-xs text-slate-900">
                    {qrToken.token}
                  </code>
                  <button type="button" className={secondary} onClick={() => void copyToken()}>
                    <Copy size={14} aria-hidden="true" />
                    {copied ? 'Copied' : 'Copy'}
                  </button>
                </div>
              </div>
            )}

            <dl className="grid gap-3 sm:grid-cols-2">
              <div>
                <dt className="text-xs text-slate-500">Issued at</dt>
                <dd className="mt-0.5 font-medium">{qrToken.issuedAt ? dateTime(qrToken.issuedAt) : '—'}</dd>
              </div>
              <div>
                <dt className="text-xs text-slate-500">Expires at</dt>
                <dd className="mt-0.5 font-medium">
                  {qrToken.expiresAt ? dateTime(qrToken.expiresAt) : 'No expiration provided'}
                </dd>
              </div>
            </dl>
          </div>
        </div>
      )}
    </section>
  )
}
