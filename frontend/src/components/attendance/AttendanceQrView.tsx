import { useEffect, useMemo, useState } from 'react'
import { Copy, QrCode, RefreshCw, ShieldAlert, ShieldOff } from 'lucide-react'
import { Status, button, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  formatQrRemainingCountdown,
  isQrTokenUsable,
} from '../../types/attendance'
import type { AttendanceQrToken } from '../../types/attendance'
import { buildQrVector } from '../../utils/qrCode'

export default function AttendanceQrView({
  title,
  description,
  qrToken,
  unavailableReason,
  eligible,
  ineligibilityReason,
  loading,
  onGenerate,
  generateLabel = 'Generate QR pass',
  onRefresh,
  refreshLabel = 'Refresh QR',
  onRevoke,
  actionBusy,
  canMutate = true,
}: {
  title: string
  description: string
  qrToken: AttendanceQrToken | null
  unavailableReason: string | null
  eligible: boolean
  ineligibilityReason?: string | null
  loading?: boolean
  onGenerate?: () => void
  generateLabel?: string
  onRefresh?: () => void
  refreshLabel?: string
  onRevoke?: () => void
  actionBusy?: boolean
  canMutate?: boolean
}) {
  const [copied, setCopied] = useState(false)
  const [nowMs, setNowMs] = useState(() => Date.now())

  useEffect(() => {
    const expiresAt = qrToken?.expiresAt
    if (!expiresAt) return
    const tick = () => setNowMs(Date.now())
    const syncId = window.setTimeout(tick, 0)
    const targetMs = new Date(expiresAt).getTime()
    if (targetMs <= Date.now()) {
      return () => window.clearTimeout(syncId)
    }
    const intervalId = window.setInterval(tick, 1000)
    return () => {
      window.clearTimeout(syncId)
      window.clearInterval(intervalId)
    }
  }, [qrToken?.expiresAt])

  const expired = Boolean(
    qrToken?.expiresAt && new Date(qrToken.expiresAt).getTime() <= nowMs,
  )
  const windowLocked =
    qrToken?.windowStatus === 'CLOSED' || qrToken?.windowStatus === 'FINALIZED'
  const usableToken = isQrTokenUsable(qrToken, nowMs)
  const validImage = Boolean(
    usableToken && qrToken?.qrImageDataUrl && qrToken.qrImageDataUrl.startsWith('data:image/'),
  )

  const rawToken = qrToken?.token ?? null
  const qrVector = useMemo(() => {
    if (!usableToken || validImage || !rawToken) return null
    try {
      return buildQrVector(rawToken)
    } catch {
      return null
    }
  }, [usableToken, validImage, rawToken])

  async function copyToken() {
    if (!usableToken || !qrToken?.token || !navigator.clipboard) return
    try {
      await navigator.clipboard.writeText(qrToken.token)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 2000)
    } catch {
      setCopied(false)
    }
  }

  const hasMetadataPassWithoutSecret = Boolean(
    eligible
    && !unavailableReason
    && qrToken
    && !qrToken.token
    && !qrToken.revoked
    && qrToken.expiresAt
    && !expired
    && !windowLocked,
  )

  return (
    <section className={panel + ' p-6'}>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="max-w-xl">
          <h3 className="flex items-center gap-2 text-lg font-semibold">
            <QrCode size={18} className="text-[var(--accent-primary)]" aria-hidden="true" />
            {title}
          </h3>
          <p className="mt-1 text-sm text-[var(--text-muted)]">{description}</p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {qrToken?.windowStatus && <Status value={qrToken.windowStatus} />}
          {!eligible ? (
            <Status value="REJECTED" />
          ) : qrToken?.revoked ? (
            <Status value="REVOKED" />
          ) : expired ? (
            <Status value="EXPIRED" />
          ) : usableToken ? (
            <Status value="ACTIVE" />
          ) : hasMetadataPassWithoutSecret ? (
            <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
              Active pass issued
            </span>
          ) : (
            <span className="inline-block rounded-full bg-[var(--bg-surface-secondary)] px-2.5 py-1 text-xs font-semibold text-[var(--text-secondary)]">
              No active QR
            </span>
          )}
        </div>
      </div>

      {canMutate && eligible && !unavailableReason && !windowLocked && (
        <div className="mt-4 flex flex-wrap gap-2">
          {onGenerate && !usableToken && (
            <button
              type="button"
              className={button}
              disabled={Boolean(actionBusy)}
              onClick={onGenerate}
            >
              <QrCode size={15} aria-hidden="true" />
              {actionBusy ? 'Generating…' : generateLabel}
            </button>
          )}
          {onRefresh && (usableToken || expired || qrToken?.revoked || hasMetadataPassWithoutSecret) && (
            <button
              type="button"
              className={secondary}
              disabled={Boolean(actionBusy)}
              onClick={onRefresh}
            >
              <RefreshCw size={15} aria-hidden="true" />
              {actionBusy ? 'Refreshing…' : refreshLabel}
            </button>
          )}
          {onRevoke && usableToken && (
            <button
              type="button"
              className={secondary}
              disabled={Boolean(actionBusy)}
              onClick={onRevoke}
            >
              <ShieldOff size={15} aria-hidden="true" />
              Revoke QR
            </button>
          )}
        </div>
      )}

      {!eligible ? (
        <div role="status" className="mt-4 flex items-start gap-3 rounded-lg border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
          <ShieldAlert size={18} className="mt-0.5 shrink-0" aria-hidden="true" />
          <p>{ineligibilityReason ?? 'This booking is not eligible for attendance QR issuance.'}</p>
        </div>
      ) : loading ? (
        <p role="status" className="mt-4 text-sm text-[var(--text-muted)]">Loading attendance QR status…</p>
      ) : unavailableReason ? (
        <div role="status" className="mt-4 flex items-start gap-3 rounded-lg border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]">
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>{unavailableReason}</p>
        </div>
      ) : windowLocked ? (
        <div role="status" className="mt-4 flex items-start gap-3 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-primary)]">
          <ShieldOff size={18} className="mt-0.5 shrink-0 text-[var(--text-muted)]" aria-hidden="true" />
          <p>
            Attendance window is {qrToken?.windowStatus.toLowerCase()}. Active QR passes are revoked and disabled.
          </p>
        </div>
      ) : !qrToken || (qrToken.revoked && !qrToken.token) ? (
        <div role="status" className="mt-4 flex items-start gap-3 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-secondary)]">
          <QrCode size={18} className="mt-0.5 shrink-0 text-[var(--text-muted)]" aria-hidden="true" />
          <p>
            {qrToken?.revoked
              ? 'No unrevoked QR pass is active. Generate or refresh a QR token when attendance opens.'
              : 'Request a backend-issued QR token using the button above. ExpoSync never mints tokens locally.'}
          </p>
        </div>
      ) : hasMetadataPassWithoutSecret ? (
        <div role="status" className="mt-4 space-y-3 rounded-lg border border-[var(--border-gold)]/50 bg-[#B68B35]/15 p-4 text-sm text-[var(--text-primary)]">
          <p>
            An active QR token was previously issued ({formatQrRemainingCountdown(qrToken.expiresAt, nowMs)}). For security, raw tokens are returned once on issuance—use Refresh QR to display a new scannable pass here.
          </p>
          <dl className="grid gap-3 text-xs sm:grid-cols-2">
            <div>
              <dt className="text-[var(--accent-primary)]">Issued at</dt>
              <dd className="mt-0.5 font-semibold">{qrToken.issuedAt ? dateTime(qrToken.issuedAt) : '—'}</dd>
            </div>
            <div>
              <dt className="text-[var(--accent-primary)]">Expires at</dt>
              <dd className="mt-0.5 font-semibold">{qrToken.expiresAt ? dateTime(qrToken.expiresAt) : '—'}</dd>
            </div>
          </dl>
        </div>
      ) : expired || qrToken.revoked ? (
        <div role="alert" className="mt-4 flex items-start gap-3 rounded-lg border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-[var(--status-error-text)]" aria-hidden="true" />
          <div>
            <p className="font-semibold">
              {qrToken.revoked ? 'QR pass revoked' : 'QR pass expired'}
            </p>
            <p className="mt-0.5">
              This QR pass can no longer be scanned or submitted. Generate or refresh a new backend pass if the attendance window is still open.
            </p>
          </div>
        </div>
      ) : (
        <div className="mt-5 flex flex-wrap items-center gap-6 border-t border-[var(--border-subtle)] pt-5">
          {validImage && qrToken.qrImageDataUrl ? (
            <img
              src={qrToken.qrImageDataUrl}
              alt="Backend-issued attendance QR code"
              className="size-44 rounded-lg border border-[var(--border-subtle)] bg-white p-2"
            />
          ) : qrVector ? (
            <div className="shrink-0 rounded-lg border border-[var(--border-subtle)] bg-white p-2 shadow-xs">
              <svg
                role="img"
                aria-label="Scannable attendance QR code generated from backend token"
                viewBox={`0 0 ${qrVector.size} ${qrVector.size}`}
                className="aspect-square size-44 max-w-full"
                shapeRendering="crispEdges"
              >
                <rect width={qrVector.size} height={qrVector.size} fill="#ffffff" />
                <path d={qrVector.path} fill="#000000" />
              </svg>
            </div>
          ) : (
            <div className="grid size-44 place-items-center rounded-lg border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-4 text-center text-xs text-[var(--text-muted)]">
              Unable to render QR graphic. Use the verified token below.
            </div>
          )}

          <div className="min-w-0 flex-1 space-y-3 text-sm">
            {qrToken.token && (
              <div>
                <p className="text-xs font-medium text-[var(--text-muted)]">Backend-issued attendance token</p>
                <div className="mt-1 flex flex-wrap items-center gap-2">
                  <code className="max-w-full break-all rounded bg-[var(--bg-surface-secondary)] px-2.5 py-1.5 font-mono text-xs text-[var(--text-primary)]">
                    {qrToken.token}
                  </code>
                  <button type="button" className={secondary} onClick={() => void copyToken()}>
                    <Copy size={14} aria-hidden="true" />
                    {copied ? 'Copied' : 'Copy'}
                  </button>
                </div>
              </div>
            )}

            <dl className="grid gap-3 sm:grid-cols-3">
              <div>
                <dt className="text-xs text-[var(--text-muted)]">Issued at</dt>
                <dd className="mt-0.5 font-medium">{qrToken.issuedAt ? dateTime(qrToken.issuedAt) : '—'}</dd>
              </div>
              <div>
                <dt className="text-xs text-[var(--text-muted)]">Expires at</dt>
                <dd className="mt-0.5 font-medium">
                  {qrToken.expiresAt ? dateTime(qrToken.expiresAt) : 'No expiration'}
                </dd>
              </div>
              <div>
                <dt className="text-xs text-[var(--text-muted)]">Countdown</dt>
                <dd className="mt-0.5 font-semibold text-[var(--accent-primary)]">
                  {formatQrRemainingCountdown(qrToken.expiresAt, nowMs)}
                </dd>
              </div>
            </dl>
          </div>
        </div>
      )}
    </section>
  )
}
