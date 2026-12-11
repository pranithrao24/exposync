import { useEffect, useState } from 'react'
import { Check, Copy, Download, Link2, Printer, RefreshCw, ShieldAlert, ShieldCheck, Trash2 } from 'lucide-react'
import { Loading, button, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  createPassportShareLink,
  downloadOfficialPassportPdf,
  getStudentExposurePassport,
  passportPendingReason,
  revokePassportShareLink,
} from '../../services/passportService'
import type { ExposurePassportData, PassportFilterParams } from '../../types/passport'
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
  const [visibilityScope, setVisibilityScope] = useState<'MINIMAL_VERIFIED' | 'FULL_PORTFOLIO'>('MINIMAL_VERIFIED')
  const [actionMessage, setActionMessage] = useState('')
  const [copiedId, setCopiedId] = useState<number | null>(null)
  const [busyAction, setBusyAction] = useState(false)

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
      const anchor = document.createElement('a')
      anchor.href = result.data.blobUrl
      anchor.download = result.data.fileName
      anchor.click()
    } finally {
      setBusyAction(false)
    }
  }

  async function handleGenerateShareLink() {
    setBusyAction(true)
    setActionMessage('')
    try {
      const result = await createPassportShareLink(visibilityScope)
      if (result.status === 'unavailable') {
        setActionMessage(result.reason)
      } else {
        setRevision(value => value + 1)
        setActionMessage('Public passport verification link created.')
      }
    } finally {
      setBusyAction(false)
    }
  }

  async function handleRevokeShareLink(linkId: number) {
    setBusyAction(true)
    setActionMessage('')
    try {
      const result = await revokePassportShareLink(linkId)
      if (result.status === 'unavailable') {
        setActionMessage(result.reason)
      } else {
        setRevision(value => value + 1)
        setActionMessage('Public verification link revoked.')
      }
    } finally {
      setBusyAction(false)
    }
  }

  async function copyShareUrl(id: number, url: string) {
    if (!navigator.clipboard) return
    try {
      await navigator.clipboard.writeText(url)
      setCopiedId(id)
      window.setTimeout(() => setCopiedId(null), 2000)
    } catch {
      setCopiedId(null)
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
      {(!passport.historyApiAvailable || !passport.shareApiAvailable) && (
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
            <h3 className="text-base font-semibold text-slate-900">Passport export & revocable public sharing</h3>
            <p className="mt-1 text-sm text-slate-600">
              Share minimal verified exposure credentials via backend-issued revocable links without exposing private student details.
            </p>
          </div>

          <div className="rounded-lg border border-slate-200 bg-slate-50 p-4 space-y-3">
            <label className="block text-sm">
              <span className="mb-1 block font-medium text-slate-800">Public disclosure scope</span>
              <select
                value={visibilityScope}
                onChange={event =>
                  setVisibilityScope(event.target.value as 'MINIMAL_VERIFIED' | 'FULL_PORTFOLIO')
                }
                disabled={!passport.shareApiAvailable}
                className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm disabled:opacity-60"
              >
                <option value="MINIMAL_VERIFIED">Minimal verified summary (recommended — hides personal identifiers)</option>
                <option value="FULL_PORTFOLIO">Verified exposures, projects & certificates only</option>
              </select>
            </label>

            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                className={button + ' inline-flex items-center gap-2 text-xs'}
                disabled={!passport.shareApiAvailable || busyAction}
                onClick={() => void handleGenerateShareLink()}
              >
                <Link2 size={14} aria-hidden="true" />
                {passport.shareApiAvailable ? 'Create revocable share link' : 'Share link unavailable (pending API)'}
              </button>
              <button
                type="button"
                className={secondary + ' inline-flex items-center gap-2 text-xs'}
                disabled={!passport.exportAvailable || busyAction}
                onClick={() => void handleExportOfficial()}
              >
                <Download size={14} aria-hidden="true" />
                {passport.exportAvailable ? 'Download official passport' : 'Official export unavailable'}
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
              Disclaimer: Browser printouts are for personal reference only and must not be treated as officially verified ExpoSync passport exports.
            </p>
          </div>

          {passport.shareLinks.length > 0 ? (
            <ul className="space-y-2">
              {passport.shareLinks.map(link => (
                <li
                  key={link.id}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-white p-3 text-xs"
                >
                  <div className="min-w-0 flex-1">
                    <p className="truncate font-mono text-slate-800">{link.verificationUrl}</p>
                    <p className="text-slate-500">
                      Scope: {link.visibilityScope} · Created {dateTime(link.createdAt)}
                      {link.revokedAt ? ` · Revoked ${dateTime(link.revokedAt)}` : ''}
                    </p>
                  </div>
                  <div className="flex gap-2">
                    <button
                      type="button"
                      className={secondary + ' inline-flex items-center gap-1 px-2 py-1 text-xs'}
                      disabled={!link.active}
                      onClick={() => void copyShareUrl(link.id, link.verificationUrl)}
                    >
                      {copiedId === link.id ? <Check size={13} aria-hidden="true" /> : <Copy size={13} aria-hidden="true" />}
                      {copiedId === link.id ? 'Copied' : 'Copy'}
                    </button>
                    {link.active && (
                      <button
                        type="button"
                        className="inline-flex items-center gap-1 rounded border border-rose-300 px-2 py-1 text-xs text-rose-700 hover:bg-rose-50"
                        disabled={!passport.shareApiAvailable || busyAction}
                        onClick={() => void handleRevokeShareLink(link.id)}
                      >
                        <Trash2 size={13} aria-hidden="true" />
                        Revoke
                      </button>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-xs text-slate-500">
              No active backend-issued verification links exist yet. Public links can only be generated and signed by the backend service.
            </p>
          )}
        </section>
      </div>
    </div>
  )
}
