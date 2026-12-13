import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { Check, Copy, Download, Link2, Printer, RefreshCw, ShieldAlert, ShieldCheck, XCircle } from 'lucide-react'
import { Loading, Status, button, field, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  createPassportShareLink,
  downloadOfficialPassportPdf,
  getStudentExposurePassport,
  passportPendingReason,
  revokePassportShareLink,
  updateStudentPassportPreferences,
} from '../../services/passportService'
import { formatApiError } from '../../services/serviceHelpers'
import { validatePassportShareInput } from '../../types/passport'
import type {
  ExposurePassportData,
  PassportFilterParams,
  PassportShareCreatedResponse,
  PassportShareScope,
} from '../../types/passport'
import ExposureHistory from './ExposureHistory'
import PassportSummary from './PassportSummary'

const DEFAULT_FILTERS: PassportFilterParams = {
  search: '',
  exposureType: '',
  industryName: '',
  dateFrom: '',
  dateTo: '',
  page: 0,
  size: 10,
}

function usePassportResource(filters: PassportFilterParams, revision: number) {
  const [data, setData] = useState<ExposurePassportData | undefined>(undefined)
  const [unavailableReason, setUnavailableReason] = useState('')
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    getStudentExposurePassport(filters)
      .then(result => {
        if (!active) return
        if (result.status === 'unavailable') {
          setUnavailableReason(result.reason)
          setData(undefined)
        } else {
          setUnavailableReason('')
          setData(result.data)
        }
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, revision, retryCount])

  return {
    data,
    unavailableReason,
    failed,
    retry: () => {
      setData(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

export default function StudentPassportPanel({
  onOpenCertificates,
  onOpenAttendance,
  onOpenProjects,
  onOpenAssessments,
}: {
  onOpenCertificates?: () => void
  onOpenAttendance?: () => void
  onOpenProjects?: () => void
  onOpenAssessments?: () => void
}) {
  const [filters, setFilters] = useState<PassportFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [actionMessage, setActionMessage] = useState('')
  const [busyAction, setBusyAction] = useState(false)

  const [shareScope, setShareScope] = useState<PassportShareScope>('MINIMAL_VERIFIED')
  const [shareLabel, setShareLabel] = useState('')
  const [shareExpiresAt, setShareExpiresAt] = useState('')
  const [shareError, setShareError] = useState('')
  const [createdShare, setCreatedShare] = useState<PassportShareCreatedResponse | null>(null)
  const [copiedShare, setCopiedShare] = useState(false)
  const [revokingId, setRevokingId] = useState<number | null>(null)
  const [revokeReason, setRevokeReason] = useState('')

  const resource = usePassportResource(filters, revision)

  async function handleExportOfficial() {
    setBusyAction(true)
    setActionMessage('')
    try {
      const result = await downloadOfficialPassportPdf()
      if (result.status === 'unavailable') {
        setActionMessage(result.reason)
        return
      }
      setActionMessage(`Downloaded ${result.data.fileName}.`)
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Could not export official passport PDF.'))
    } finally {
      setBusyAction(false)
    }
  }

  async function handleCreateShare(event: FormEvent) {
    event.preventDefault()
    const validationErr = validatePassportShareInput(shareLabel, shareExpiresAt)
    if (validationErr) {
      setShareError(validationErr)
      return
    }
    setBusyAction(true)
    setShareError('')
    setActionMessage('')
    try {
      const expiresIso = shareExpiresAt.trim() ? new Date(shareExpiresAt).toISOString() : null
      const result = await createPassportShareLink({
        visibilityScope: shareScope,
        label: shareLabel.trim() || null,
        expiresAt: expiresIso,
      })
      if (result.status === 'unavailable') {
        setShareError(result.reason)
        return
      }
      setCreatedShare(result.data)
      setCopiedShare(false)
      setShareLabel('')
      setShareExpiresAt('')
      setRevision(v => v + 1)
    } catch (failure) {
      setShareError(formatApiError(failure, 'Unable to create passport share link.'))
    } finally {
      setBusyAction(false)
    }
  }

  async function handleCopyShareUrl(url: string) {
    try {
      await navigator.clipboard.writeText(url)
      setCopiedShare(true)
    } catch {
      setActionMessage('Copy failed. Select and copy the link manually.')
    }
  }

  async function handleRevokeShare(shareId: number) {
    setBusyAction(true)
    setActionMessage('')
    try {
      const result = await revokePassportShareLink(shareId, revokeReason)
      if (result.status === 'unavailable') {
        setActionMessage(result.reason)
        return
      }
      setRevokingId(null)
      setRevokeReason('')
      setActionMessage('Share link revoked immediately.')
      setRevision(v => v + 1)
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Unable to revoke share link.'))
    } finally {
      setBusyAction(false)
    }
  }

  async function handleToggleRecipientConsent(nextValue: boolean) {
    setBusyAction(true)
    setActionMessage('')
    try {
      const result = await updateStudentPassportPreferences(nextValue)
      if (result.status === 'unavailable') {
        setActionMessage(result.reason)
      } else {
        setRevision(value => value + 1)
        setActionMessage(
          nextValue
            ? 'Public certificate verification lookups will now display your full name.'
            : 'Public certificate verification lookups will mask your name (recommended default).',
        )
      }
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Could not update public verification privacy preference.'))
    } finally {
      setBusyAction(false)
    }
  }

  if (resource.failed) {
    return (
      <div role="alert" className={panel + ' flex flex-wrap items-center justify-between gap-4 p-6'}>
        <span className="text-sm text-rose-700">Failed to load exposure passport. Please try again.</span>
        <button type="button" className={secondary + ' inline-flex items-center gap-2'} onClick={resource.retry}>
          <RefreshCw size={15} aria-hidden="true" />
          Retry
        </button>
      </div>
    )
  }

  if (resource.unavailableReason) {
    return (
      <div role="status" className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950">
        <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
        <p>{resource.unavailableReason}</p>
      </div>
    )
  }

  if (!resource.data) {
    return (
      <Loading result={resource}>
        <></>
      </Loading>
    )
  }

  const passport = resource.data

  return (
    <div className="space-y-6">
      {!passport.historyApiAvailable && (
        <div
          role="status"
          className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950"
        >
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>{passportPendingReason()}</p>
        </div>
      )}

      {actionMessage && (
        <div
          role="status"
          className="flex items-start gap-3 rounded-xl border border-slate-200 bg-slate-100 p-4 text-sm text-slate-900"
        >
          <ShieldCheck size={18} className="mt-0.5 shrink-0 text-teal-700" aria-hidden="true" />
          <p>{actionMessage}</p>
        </div>
      )}

      <PassportSummary
        profile={passport.profile}
        overview={passport.overview}
        studentIdentity={passport.studentIdentity}
        summary={passport.summary}
        historyApiAvailable={passport.historyApiAvailable}
      />

      <ExposureHistory
        entries={passport.exposures}
        totalElements={passport.totalElements}
        totalPages={passport.totalPages}
        filters={filters}
        historyApiAvailable={passport.historyApiAvailable}
        onFilterChange={setFilters}
        onOpenCertificates={onOpenCertificates}
        onOpenAttendance={onOpenAttendance}
        onOpenProjects={onOpenProjects}
        onOpenAssessments={onOpenAssessments}
      />

      <div className="grid gap-6 lg:grid-cols-2">
        <section className={panel + ' space-y-4 p-6'}>
          <h3 className="text-base font-semibold text-slate-900">Verified skills & competencies</h3>
          <p className="text-sm text-slate-600">
            Skills are added strictly from approved assessments, mentor evaluations and issued exposure certificates.
          </p>
          {passport.skills.length > 0 ? (
            <ul className="space-y-2">
              {passport.skills.map(skill => (
                <li
                  key={skill.id}
                  className="flex items-center justify-between gap-3 rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-sm"
                >
                  <div>
                    <p className="font-semibold text-slate-900">{skill.name}</p>
                    <p className="text-xs text-slate-500">
                      Verified by {skill.verifiedByIndustry}
                      {skill.category ? ` · ${skill.category}` : ''}
                    </p>
                  </div>
                  <span className="text-xs text-slate-500">{skill.verifiedAt ? dateTime(skill.verifiedAt) : '—'}</span>
                </li>
              ))}
            </ul>
          ) : (
            <div className="rounded-xl border border-dashed border-slate-300 bg-slate-50 p-6 text-center text-sm text-slate-600">
              No verified skills recorded yet.
            </div>
          )}
        </section>

        <section className={panel + ' space-y-4 p-6'}>
          <div>
            <h3 className="text-base font-semibold text-slate-900">Verification privacy & personal export</h3>
            <p className="mt-1 text-sm text-slate-600">
              Control whether public certificate verification and shared passport links display your full name or masked initials. Emergency contacts, roll numbers, and personal emails are never exposed publicly.
            </p>
          </div>

          <div className="rounded-lg border border-slate-200 bg-slate-50 p-4 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <p className="text-sm font-medium text-slate-900">Public name disclosure consent</p>
                <p className="text-xs text-slate-600">
                  {passport.publicRecipientNameConsent === null
                    ? 'Preference unavailable while passport API is offline.'
                    : passport.publicRecipientNameConsent
                      ? 'Opted in: public verifiers see your full name.'
                      : 'Default masked: public verifiers see masked initials (e.g. A*** M***).'}
                </p>
              </div>
              {passport.publicRecipientNameConsent !== null && (
                <button
                  type="button"
                  className={button + ' text-xs'}
                  disabled={busyAction}
                  onClick={() => void handleToggleRecipientConsent(!passport.publicRecipientNameConsent)}
                >
                  {busyAction
                    ? 'Saving…'
                    : passport.publicRecipientNameConsent
                      ? 'Mask my name (recommended)'
                      : 'Show full name on verification'}
                </button>
              )}
            </div>

            <div className="flex flex-wrap gap-2 border-t border-slate-200 pt-3">
              <button
                type="button"
                className={button + ' inline-flex items-center gap-2 text-xs'}
                disabled={!passport.exportAvailable || busyAction}
                onClick={() => void handleExportOfficial()}
              >
                <Download size={14} aria-hidden="true" />
                {passport.exportAvailable
                  ? busyAction
                    ? 'Exporting PDF…'
                    : 'Download official passport PDF'
                  : 'Official passport PDF unavailable on this backend'}
              </button>
              <button
                type="button"
                className={secondary + ' inline-flex items-center gap-2 text-xs'}
                onClick={() => window.print()}
              >
                <Printer size={14} aria-hidden="true" />
                Print personal summary
              </button>
            </div>

            <p className="text-xs text-slate-600">
              Disclaimer: Browser printouts are for personal reference only; use the official backend PDF or a revocable share link for verified sharing.
            </p>
          </div>
        </section>
      </div>

      <section className={panel + ' space-y-4 p-6'}>
        <div>
          <h3 className="text-base font-semibold text-slate-900">Revocable passport share links</h3>
          <p className="mt-1 text-sm text-slate-600">
            Generate temporary, revocable links for recruiters or academic reviewers. Choose minimal verification or full portfolio scope.
          </p>
        </div>

        {!passport.shareApiAvailable ? (
          <div role="status" className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950">
            <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
            <p>Revocable passport sharing is not yet available on the connected backend.</p>
          </div>
        ) : (
          <>
            {createdShare && (
              <div role="status" className="space-y-2 rounded-xl border border-emerald-200 bg-emerald-50 p-4 text-sm text-emerald-950">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <p className="font-semibold">
                    One-time share link created ({humanize(createdShare.visibilityScope)})
                  </p>
                  <button
                    type="button"
                    className="text-xs font-semibold underline"
                    onClick={() => setCreatedShare(null)}
                  >
                    Dismiss
                  </button>
                </div>
                <p className="text-xs text-emerald-900">
                  Copy this link now. For security, the full token cannot be retrieved again after you leave or dismiss this banner.
                </p>
                <div className="flex flex-wrap items-center gap-2">
                  <code className="max-w-full overflow-x-auto rounded bg-white px-2.5 py-1.5 text-xs text-slate-900">
                    {createdShare.verificationUrl}
                  </code>
                  <button
                    type="button"
                    className={secondary + ' text-xs'}
                    onClick={() => void handleCopyShareUrl(createdShare.verificationUrl)}
                  >
                    {copiedShare ? <Check size={14} /> : <Copy size={14} />}
                    {copiedShare ? 'Copied' : 'Copy link'}
                  </button>
                </div>
              </div>
            )}

            <form onSubmit={e => void handleCreateShare(e)} className="grid gap-3 rounded-xl border border-slate-200 bg-slate-50 p-4 md:grid-cols-4">
              <label className="text-xs font-medium text-slate-700">
                Visibility scope
                <select
                  className={field + ' mt-1'}
                  value={shareScope}
                  onChange={e => setShareScope(e.target.value as PassportShareScope)}
                >
                  <option value="MINIMAL_VERIFIED">Minimal verified (hides scores/grades)</option>
                  <option value="FULL_PORTFOLIO">Full portfolio (includes scores/grades)</option>
                </select>
              </label>
              <label className="text-xs font-medium text-slate-700">
                Label (optional)
                <input
                  className={field + ' mt-1'}
                  maxLength={120}
                  placeholder="e.g. Campus Placement"
                  value={shareLabel}
                  onChange={e => setShareLabel(e.target.value)}
                />
              </label>
              <label className="text-xs font-medium text-slate-700">
                Expires at (optional)
                <input
                  type="datetime-local"
                  className={field + ' mt-1'}
                  value={shareExpiresAt}
                  onChange={e => setShareExpiresAt(e.target.value)}
                />
              </label>
              <div className="flex items-end">
                <button type="submit" className={button + ' w-full justify-center text-xs'} disabled={busyAction}>
                  <Link2 size={14} /> {busyAction ? 'Creating…' : 'Create share link'}
                </button>
              </div>
              {shareError && (
                <p role="alert" className="text-xs text-rose-700 md:col-span-4">{shareError}</p>
              )}
            </form>

            {passport.shareLinks.length === 0 ? (
              <p className="text-sm text-slate-500">No share links created yet.</p>
            ) : (
              <div className="space-y-2">
                {passport.shareLinks.map(link => (
                  <div key={link.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-slate-200 p-3 text-sm">
                    <div>
                      <div className="flex flex-wrap items-center gap-2">
                        <code className="text-xs font-semibold text-slate-800">{link.maskedToken}</code>
                        <Status value={link.status} />
                        <span className="text-xs text-slate-500">{humanize(link.visibilityScope)}</span>
                        {link.label && <span className="text-xs font-medium text-slate-700">· {link.label}</span>}
                      </div>
                      <p className="mt-1 text-xs text-slate-500">
                        Views: {link.accessCount}
                        {link.lastAccessedAt ? ` · Last accessed ${dateTime(link.lastAccessedAt)}` : ''}
                        {link.expiresAt ? ` · Expires ${dateTime(link.expiresAt)}` : ' · No expiry'}
                        {link.revocationReason ? ` · Revoked: ${link.revocationReason}` : ''}
                      </p>
                    </div>
                    {link.active && (
                      revokingId === link.id ? (
                        <div className="flex flex-wrap items-center gap-2">
                          <input
                            className={field + ' w-48 text-xs'}
                            placeholder="Optional reason"
                            maxLength={255}
                            value={revokeReason}
                            onChange={e => setRevokeReason(e.target.value)}
                          />
                          <button
                            type="button"
                            className="rounded-lg border border-rose-300 bg-rose-50 px-2.5 py-1.5 text-xs font-semibold text-rose-800 hover:bg-rose-100"
                            disabled={busyAction}
                            onClick={() => void handleRevokeShare(link.id)}
                          >
                            Confirm revoke
                          </button>
                          <button
                            type="button"
                            className={secondary + ' text-xs'}
                            onClick={() => { setRevokingId(null); setRevokeReason('') }}
                          >
                            Cancel
                          </button>
                        </div>
                      ) : (
                        <button
                          type="button"
                          className="inline-flex items-center gap-1 rounded-lg border border-rose-200 px-2.5 py-1.5 text-xs font-semibold text-rose-700 hover:bg-rose-50"
                          onClick={() => setRevokingId(link.id)}
                        >
                          <XCircle size={14} /> Revoke
                        </button>
                      )
                    )}
                  </div>
                ))}
              </div>
            )}
          </>
        )}
      </section>
    </div>
  )
}
