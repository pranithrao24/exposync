import { useState } from 'react'
import { ArrowLeft, Award, Check, Copy, Download, ExternalLink, QrCode, RotateCcw, ShieldAlert, XCircle } from 'lucide-react'
import { Status, button, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import { certificateCriteriaDescription, certificateSourceLabel } from '../../types/certificate'
import type { CertificateRecord } from '../../types/certificate'
import { exposureTypeLabel } from '../../types/opportunity'

export default function CertificateDetailView({
  certificate,
  apiUnavailable,
  canReissue = false,
  canRevoke = false,
  onBack,
  onDownload,
  onVerifyReference,
  onOpenPassport,
  onReissue,
  onRevoke,
}: {
  certificate: CertificateRecord
  apiUnavailable: boolean
  canReissue?: boolean
  canRevoke?: boolean
  onBack: () => void
  onDownload?: (certificate: CertificateRecord) => Promise<void> | void
  onVerifyReference?: (serialNumber: string) => void
  onOpenPassport?: () => void
  onReissue?: (certificate: CertificateRecord) => void
  onRevoke?: (certificate: CertificateRecord) => void
}) {
  const [copiedLink, setCopiedLink] = useState(false)
  const [downloadBusy, setDownloadBusy] = useState(false)

  async function handleCopyLink() {
    const value = certificate.verificationUrl ?? certificate.serialNumber
    if (!value || !navigator.clipboard) return
    try {
      await navigator.clipboard.writeText(value)
      setCopiedLink(true)
      window.setTimeout(() => setCopiedLink(false), 2000)
    } catch {
      setCopiedLink(false)
    }
  }

  async function handleDownload() {
    if (!onDownload || !certificate.downloadAvailable || apiUnavailable) return
    setDownloadBusy(true)
    try {
      await onDownload(certificate)
    } finally {
      setDownloadBusy(false)
    }
  }

  const mappedStatus = certificate.status === 'ISSUED' || certificate.status === 'REISSUED'
    ? 'VERIFIED'
    : certificate.status === 'REVOKED'
      ? 'REJECTED'
      : certificate.status

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <button type="button" className={secondary + ' inline-flex items-center gap-2'} onClick={onBack}>
          <ArrowLeft size={16} aria-hidden="true" />
          Back to directory
        </button>
        <div className="flex flex-wrap gap-2">
          {onOpenPassport && (
            <button type="button" className={secondary} onClick={onOpenPassport}>
              Open exposure passport
            </button>
          )}
          {onVerifyReference && (
            <button
              type="button"
              className={secondary + ' inline-flex items-center gap-2'}
              onClick={() => onVerifyReference(certificate.verificationToken ?? certificate.serialNumber)}
            >
              <ExternalLink size={15} aria-hidden="true" />
              Verify authenticity
            </button>
          )}
          <button
            type="button"
            className={button + ' inline-flex items-center gap-2'}
            disabled={!certificate.downloadAvailable || apiUnavailable || downloadBusy}
            onClick={() => void handleDownload()}
          >
            <Download size={16} aria-hidden="true" />
            {downloadBusy
              ? 'Preparing file…'
              : !certificate.downloadAvailable || apiUnavailable
                ? 'Download unavailable (pending API)'
                : 'Download certificate'}
          </button>
        </div>
      </div>

      <section className={panel + ' overflow-hidden'}>
        <div className="border-b border-[var(--border-subtle)] bg-slate-950 px-6 py-6 text-white">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div className="space-y-2">
              <div className="inline-flex items-center gap-2 text-xs font-semibold tracking-wider text-teal-300 uppercase">
                <Award size={15} aria-hidden="true" />
                ExpoSync Industrial Exposure Certificate
              </div>
              <h2 className="text-2xl font-bold tracking-tight">{certificate.title}</h2>
              <p className="text-sm text-slate-300">
                Issued by {certificate.industryName} for {certificate.opportunityTitle}
              </p>
            </div>
            <div className="text-right">
              <Status value={mappedStatus} />
              <p className="mt-2 font-mono text-xs text-slate-300">
                Ref: {certificate.serialNumber}
              </p>
            </div>
          </div>
        </div>

        <div className="grid gap-6 p-6 lg:grid-cols-3">
          <div className="space-y-4 lg:col-span-2">
            <dl className="grid gap-4 text-sm sm:grid-cols-2">
              <div>
                <dt className="text-[var(--text-muted)]">Recipient student</dt>
                <dd className="mt-1 font-semibold text-[var(--text-primary)]">{certificate.studentName}</dd>
                {certificate.studentEmail && (
                  <dd className="text-xs text-[var(--text-muted)]">{certificate.studentEmail}</dd>
                )}
                {certificate.rollNumber && (
                  <dd className="font-mono text-xs text-[var(--text-muted)]">Roll No: {certificate.rollNumber}</dd>
                )}
              </div>
              <div>
                <dt className="text-[var(--text-muted)]">College & department</dt>
                <dd className="mt-1 font-medium text-[var(--text-primary)]">{certificate.collegeName ?? '—'}</dd>
                {certificate.departmentName && (
                  <dd className="text-xs text-[var(--text-muted)]">{certificate.departmentName}</dd>
                )}
              </div>
              <div>
                <dt className="text-[var(--text-muted)]">Exposure category</dt>
                <dd className="mt-1 font-medium text-[var(--text-primary)]">{exposureTypeLabel(certificate.exposureType)}</dd>
              </div>
              <div>
                <dt className="text-[var(--text-muted)]">Certificate source</dt>
                <dd className="mt-1 font-medium text-[var(--text-primary)]">{certificateSourceLabel(certificate.source)}</dd>
              </div>
              <div>
                <dt className="text-[var(--text-muted)]">Exposure completion date</dt>
                <dd className="mt-1 font-medium text-[var(--text-primary)]">
                  {certificate.completionDate ? dateTime(certificate.completionDate) : '—'}
                </dd>
              </div>
              <div>
                <dt className="text-[var(--text-muted)]">Certificate issued</dt>
                <dd className="mt-1 font-medium text-[var(--text-primary)]">{dateTime(certificate.issuedAt)}</dd>
              </div>
              <div>
                <dt className="text-[var(--text-muted)]">Scheduled session</dt>
                <dd className="mt-1 font-medium text-[var(--text-primary)]">{certificate.sessionLabel ?? certificate.sessionTitle ?? '—'}</dd>
              </div>
              <div>
                <dt className="text-[var(--text-muted)]">Issued by</dt>
                <dd className="mt-1 font-medium text-[var(--text-primary)]">{certificate.issuedByName ?? 'Authorized industry admin'}</dd>
              </div>
            </dl>

            <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4">
              <h3 className="text-sm font-semibold text-[var(--text-primary)]">Verified completion criteria</h3>
              <p className="mt-1 text-xs text-[var(--text-muted)]">
                {certificate.eligibilityCriteriaSummary ?? certificateCriteriaDescription(certificate.exposureType)}
              </p>
              <div className="mt-3 flex flex-wrap gap-3 text-xs">
                <span className="rounded-full border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-1 font-medium text-[var(--text-secondary)]">
                  Attendance: {certificate.attendanceVerified ? 'Verified' : 'Not verified'}
                </span>
                {certificate.assessmentApproved !== null && (
                  <span className="rounded-full border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-1 font-medium text-[var(--text-secondary)]">
                    Assessment & college: {certificate.assessmentApproved ? 'Approved' : 'Pending'}
                  </span>
                )}
                {certificate.grade && (
                  <span className="rounded-full border border-[var(--border-subtle)] bg-[var(--bg-surface)] px-3 py-1 font-medium text-[var(--text-secondary)]">
                    Grade: {certificate.grade}
                    {certificate.overallScore != null ? ` (${certificate.overallScore})` : ''}
                  </span>
                )}
              </div>
            </div>

            {certificate.status === 'REVOKED' && (
              <div role="alert" className="rounded-lg border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
                <p className="flex items-center gap-2 font-semibold">
                  <XCircle size={16} aria-hidden="true" />
                  Certificate revoked {certificate.revokedAt ? `on ${dateTime(certificate.revokedAt)}` : ''}
                </p>
                {certificate.revocationReason && (
                  <p className="mt-1">{certificate.revocationReason}</p>
                )}
              </div>
            )}
          </div>

          <aside className="space-y-4 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4">
            <h3 className="flex items-center gap-2 text-sm font-semibold text-[var(--text-primary)]">
              <QrCode size={16} aria-hidden="true" />
              Verification token & QR
            </h3>
            {certificate.verificationQrDataUrl ? (
              <div className="space-y-2">
                <img
                  src={certificate.verificationQrDataUrl}
                  alt={`Verification QR code for ${certificate.serialNumber}`}
                  className="mx-auto size-40 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-2"
                />
                <p className="text-xs text-[var(--text-muted)]">
                  Backend-issued QR code for authoritative authenticity checks.
                </p>
              </div>
            ) : (
              <div className="flex items-start gap-2 rounded-lg border border-amber-500/40 bg-[var(--status-warning-bg)] p-3 text-xs text-[var(--status-warning-text)]">
                <ShieldAlert size={15} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
                <p>No backend verification QR image is attached to this record.</p>
              </div>
            )}

            {certificate.verificationUrl ? (
              <button
                type="button"
                className={secondary + ' inline-flex w-full items-center justify-center gap-2 text-xs'}
                onClick={() => void handleCopyLink()}
              >
                {copiedLink ? <Check size={14} aria-hidden="true" /> : <Copy size={14} aria-hidden="true" />}
                {copiedLink ? 'Verification link copied' : 'Copy verification link'}
              </button>
            ) : (
              <p className="text-xs text-[var(--text-muted)]">
                Verification URL is available only after backend token issuance.
              </p>
            )}

            {(canReissue || canRevoke) && (
              <div className="space-y-2 border-t border-[var(--border-subtle)] pt-3">
                {canReissue && onReissue && (
                  <button
                    type="button"
                    disabled={apiUnavailable}
                    onClick={() => onReissue(certificate)}
                    className={secondary + ' inline-flex w-full items-center justify-center gap-2 text-xs'}
                  >
                    <RotateCcw size={14} aria-hidden="true" />
                    Reissue certificate
                  </button>
                )}
                {canRevoke && onRevoke && certificate.status !== 'REVOKED' && (
                  <button
                    type="button"
                    disabled={apiUnavailable}
                    onClick={() => onRevoke(certificate)}
                    className="w-full rounded-lg border border-rose-300 bg-[var(--bg-surface)] px-3 py-2 text-xs font-semibold text-[var(--status-error-text)] hover:bg-[var(--status-error-bg)] disabled:opacity-50"
                  >
                    Revoke certificate
                  </button>
                )}
              </div>
            )}
          </aside>
        </div>
      </section>
    </div>
  )
}
