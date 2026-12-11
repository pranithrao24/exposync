import { useEffect, useState } from 'react'
import { Download, Printer, RefreshCw, ShieldAlert, ShieldCheck } from 'lucide-react'
import { Loading, button, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  downloadOfficialPassportPdf,
  getStudentExposurePassport,
  passportPendingReason,
  updateStudentPassportPreferences,
} from '../../services/passportService'
import { formatApiError } from '../../services/serviceHelpers'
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
  const [actionMessage, setActionMessage] = useState('')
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
              Control whether public certificate verification lookups display your full name or masked initials. Roll numbers, emails, and assessment scores are never exposed publicly.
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
                className={secondary + ' inline-flex items-center gap-2 text-xs'}
                disabled={!passport.exportAvailable || busyAction}
                onClick={() => void handleExportOfficial()}
              >
                <Download size={14} aria-hidden="true" />
                Official passport PDF unavailable (download individual certificates)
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
        </section>
      </div>
    </div>
  )
}
