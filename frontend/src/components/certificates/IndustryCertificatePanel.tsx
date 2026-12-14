import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Award, CheckCircle2, RefreshCw, ShieldAlert } from 'lucide-react'
import {
  ActionDialog,
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  button,
  field,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import type { Action } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  downloadCertificateFile,
  getCertificateDetail,
  getIndustryCertificateSummary,
  issueIndustryCertificate,
  listEligibleCertificateRecipients,
  listIndustryCertificates,
  reissueIndustryCertificate,
  revokeIndustryCertificate,
} from '../../services/certificateService'
import { formatApiError } from '../../services/serviceHelpers'
import {
  CERTIFICATE_SOURCES,
  CERTIFICATE_STATUSES,
  DEFAULT_CERTIFICATE_ISSUE_FORM,
  certificateSourceLabel,
  isRecipientEligibleForCertificate,
  validateCertificateIssueForm,
} from '../../types/certificate'
import type {
  CertificateEligibilityRecipient,
  CertificateFilterParams,
  CertificateIssueFormValues,
  CertificatePage,
  CertificateRecord,
  CertificateServiceResult,
  CertificateSource,
  CertificateSummaryMetrics,
} from '../../types/certificate'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import CertificateDetailView from './CertificateDetailView'
import CertificateVerificationPanel from './CertificateVerificationPanel'

type IndustryCertTab = 'directory' | 'issue' | 'verify'

const DEFAULT_FILTERS: CertificateFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  departmentId: '',
  opportunityId: '',
  sessionId: '',
  page: 0,
  size: 10,
}

function PendingNotice({ message }: { message: string }) {
  return (
    <div
      role="status"
      className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]"
    >
      <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
      <p>{message}</p>
    </div>
  )
}

function ConfirmDialog({
  title,
  description,
  confirmLabel,
  busy,
  onClose,
  onConfirm,
}: {
  title: string
  description: string
  confirmLabel: string
  busy: boolean
  onClose: () => void
  onConfirm: () => Promise<void>
}) {
  return (
    <dialog
      open
      aria-labelledby="confirm-cert-title"
      className="fixed inset-0 z-50 m-auto w-[calc(100%-2rem)] max-w-lg rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6 shadow-xl backdrop:bg-slate-950/50"
    >
      <h2 id="confirm-cert-title" className="text-lg font-semibold text-[var(--text-primary)]">
        {title}
      </h2>
      <p className="mt-2 text-sm text-[var(--text-muted)]">{description}</p>
      <div className="mt-5 flex justify-end gap-2">
        <button type="button" className={secondary} disabled={busy} onClick={onClose}>
          Cancel
        </button>
        <button
          type="button"
          className={button}
          disabled={busy}
          onClick={() => void onConfirm()}
        >
          {confirmLabel}
        </button>
      </div>
    </dialog>
  )
}

function useIndustryCertificatesData(filters: CertificateFilterParams, revision: number) {
  const [data, setData] = useState<{
    issued: CertificateServiceResult<CertificatePage<CertificateRecord>>
    eligible: CertificateServiceResult<CertificatePage<CertificateEligibilityRecipient>>
    summary: CertificateServiceResult<CertificateSummaryMetrics>
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listIndustryCertificates(filters),
      listEligibleCertificateRecipients({
        search: filters.search,
        exposureType: filters.exposureType,
        opportunityId: filters.opportunityId,
        sessionId: filters.sessionId,
        page: filters.page,
        size: filters.size,
      }),
      getIndustryCertificateSummary(filters.opportunityId, filters.sessionId),
    ])
      .then(([issued, eligible, summary]) => {
        if (!active) return
        setData({ issued, eligible, summary })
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
    failed,
    retry: () => {
      setData(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

export default function IndustryCertificatePanel({
  canIssue,
  canRevoke,
}: {
  canIssue: boolean
  canRevoke: boolean
}) {
  const [subTab, setSubTab] = useState<IndustryCertTab>('directory')
  const [filters, setFilters] = useState<CertificateFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedCertificate, setSelectedCertificate] = useState<CertificateRecord | null>(null)
  const [verifySeed, setVerifySeed] = useState('')
  const [actionMessage, setActionMessage] = useState('')

  const [formValues, setFormValues] = useState<CertificateIssueFormValues>(DEFAULT_CERTIFICATE_ISSUE_FORM)
  const [touched, setTouched] = useState<Record<string, boolean>>({})
  const [showErrors, setShowErrors] = useState(false)
  const [confirmIssueOpen, setConfirmIssueOpen] = useState(false)
  const [issueBusy, setIssueBusy] = useState(false)

  const [reissueTarget, setReissueTarget] = useState<CertificateRecord | null>(null)
  const [revokeAction, setRevokeAction] = useState<Action | null>(null)
  const [mutationBusy, setMutationBusy] = useState(false)

  const resource = useIndustryCertificatesData(filters, revision)
  const formErrors = validateCertificateIssueForm(formValues)
  const detailSeqRef = useRef(0)

  async function openDetail(certificate: CertificateRecord) {
    setSelectedCertificate(certificate)
    setActionMessage('')
    const seq = ++detailSeqRef.current
    try {
      const result = await getCertificateDetail(certificate.id, 'industry')
      if (detailSeqRef.current !== seq) return
      if (result.status === 'available') {
        setSelectedCertificate(result.data)
      }
    } catch (failure) {
      if (detailSeqRef.current !== seq) return
      setActionMessage(formatApiError(failure, 'Loaded cached certificate details.'))
    }
  }

  function handleIssueSubmit(event: FormEvent) {
    event.preventDefault()
    setShowErrors(true)
    if (!canIssue) {
      setActionMessage('Only Industry Administrators can issue certificates.')
      return
    }
    if (Object.keys(formErrors).length > 0) return
    setConfirmIssueOpen(true)
  }

  async function executeIssue() {
    setIssueBusy(true)
    setActionMessage('')
    try {
      const response = await issueIndustryCertificate(formValues)
      if (response.status === 'unavailable') {
        setActionMessage(response.reason)
      } else {
        setFormValues(DEFAULT_CERTIFICATE_ISSUE_FORM)
        setTouched({})
        setShowErrors(false)
        setRevision(value => value + 1)
        setActionMessage(`Certificate ${response.data.serialNumber} issued successfully.`)
      }
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Certificate issuance failed due to duplicate record or eligibility rules.'))
    } finally {
      setIssueBusy(false)
      setConfirmIssueOpen(false)
    }
  }

  async function executeReissue() {
    if (!reissueTarget || !canIssue) return
    setMutationBusy(true)
    setActionMessage('')
    try {
      const response = await reissueIndustryCertificate(reissueTarget.id)
      if (response.status === 'unavailable') {
        setActionMessage(response.reason)
      } else {
        setRevision(value => value + 1)
        setSelectedCertificate(response.data)
        setActionMessage(`Certificate ${response.data.serialNumber} reissued.`)
      }
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Could not reissue certificate.'))
    } finally {
      setMutationBusy(false)
      setReissueTarget(null)
    }
  }

  function startRevokeDialog(certificate: CertificateRecord) {
    if (!canRevoke) return
    setRevokeAction({
      title: `Revoke certificate ${certificate.serialNumber}`,
      description: `Revoking certificate for ${certificate.studentName} marks public verification checks as REVOKED.`,
      run: async reason => {
        const response = await revokeIndustryCertificate(certificate.id, reason)
        if (response.status === 'unavailable') {
          setActionMessage(response.reason)
          return
        }
        setSelectedCertificate(response.data)
        setActionMessage(`Certificate ${response.data.serialNumber} revoked.`)
      },
    })
  }

  async function handleDownload(certificate: CertificateRecord) {
    setActionMessage('')
    try {
      const result = await downloadCertificateFile(certificate.id, 'industry', certificate.serialNumber)
      if (result.status === 'unavailable') {
        setActionMessage(result.reason)
        return
      }
      const anchor = document.createElement('a')
      anchor.href = result.data.blobUrl
      anchor.download = result.data.fileName
      anchor.click()
      window.setTimeout(() => URL.revokeObjectURL(result.data.blobUrl), 1000)
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Could not download certificate PDF.'))
    }
  }

  const issuedResult = resource.data?.issued
  const eligibleResult = resource.data?.eligible
  const apiUnavailable =
    issuedResult?.status === 'unavailable' || eligibleResult?.status === 'unavailable'

  if (selectedCertificate) {
    return (
      <div className="space-y-4">
        {actionMessage && <PendingNotice message={actionMessage} />}
        <CertificateDetailView
          certificate={selectedCertificate}
          apiUnavailable={apiUnavailable}
          canReissue={canIssue}
          canRevoke={canRevoke}
          onBack={() => setSelectedCertificate(null)}
          onDownload={handleDownload}
          onReissue={item => setReissueTarget(item)}
          onRevoke={startRevokeDialog}
          onVerifyReference={reference => {
            setSelectedCertificate(null)
            setVerifySeed(reference)
            setSubTab('verify')
          }}
        />
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div role="tablist" aria-label="Industry certificate sections" className="flex flex-wrap gap-2">
        <button
          type="button"
          role="tab"
          aria-selected={subTab === 'directory'}
          className={subTab === 'directory' ? button : secondary}
          onClick={() => setSubTab('directory')}
        >
          Issued certificates
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={subTab === 'issue'}
          className={subTab === 'issue' ? button : secondary}
          onClick={() => setSubTab('issue')}
        >
          Eligible participants & issue
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={subTab === 'verify'}
          className={subTab === 'verify' ? button : secondary}
          onClick={() => setSubTab('verify')}
        >
          Verify certificate
        </button>
      </div>

      {!canIssue && (
        <div role="status" className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-primary)]">
          Supervisors and mentors have read-only access to certificate status. Certificate issuance, reissue and revocation require Industry Administrator permissions.
        </div>
      )}

      {actionMessage && <PendingNotice message={actionMessage} />}

      {resource.failed ? (
        <div role="alert" className={panel + ' flex flex-wrap items-center justify-between gap-4 p-6'}>
          <span className="text-sm text-[var(--status-error-text)]">Unable to load industry certificate data. Please retry.</span>
          <button type="button" className={secondary + ' inline-flex items-center gap-2'} onClick={resource.retry}>
            <RefreshCw size={15} aria-hidden="true" />
            Retry
          </button>
        </div>
      ) : (
        <Loading result={resource}>
          <div className="space-y-6">
            {apiUnavailable && subTab !== 'verify' && (
              <PendingNotice
                message={
                  issuedResult?.status === 'unavailable'
                    ? issuedResult.reason
                    : eligibleResult?.status === 'unavailable'
                      ? eligibleResult.reason
                      : 'Industry certificate endpoints are pending Developer 1 implementation.'
                }
              />
            )}

            {resource.data?.summary.status === 'available' && (
              <dl className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
                <div className={panel + ' p-4'}>
                  <dt className="text-xs font-medium text-[var(--text-muted)]">Total issued</dt>
                  <dd className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{resource.data.summary.data.totalIssued}</dd>
                </div>
                <div className={panel + ' p-4'}>
                  <dt className="text-xs font-medium text-[var(--text-muted)]">Active valid</dt>
                  <dd className="mt-1 text-2xl font-bold text-emerald-700">{resource.data.summary.data.activeValid}</dd>
                </div>
                <div className={panel + ' p-4'}>
                  <dt className="text-xs font-medium text-[var(--text-muted)]">Revoked</dt>
                  <dd className="mt-1 text-2xl font-bold text-[var(--status-error-text)]">{resource.data.summary.data.revokedCount}</dd>
                </div>
                <div className={panel + ' p-4'}>
                  <dt className="text-xs font-medium text-[var(--text-muted)]">Eligible pending issuance</dt>
                  <dd className="mt-1 text-2xl font-bold text-[var(--accent-primary)]">{resource.data.summary.data.eligiblePendingIssuance}</dd>
                </div>
              </dl>
            )}

            {subTab === 'directory' && (
              <section className={panel + ' space-y-5 p-6'}>
                <div className="flex flex-wrap items-start justify-between gap-4">
                  <div>
                    <h2 className="text-lg font-semibold text-[var(--text-primary)]">Industry certificate directory</h2>
                    <p className="mt-1 text-sm text-[var(--text-muted)]">
                      Track digitally generated and uploaded certificates across your industrial exposure sessions.
                    </p>
                  </div>
                  <span className="inline-flex items-center gap-1.5 rounded-full bg-[var(--bg-surface-secondary)] px-3 py-1 text-xs font-semibold text-[var(--text-secondary)]">
                    <Award size={14} aria-hidden="true" />
                    {issuedResult?.status === 'available'
                      ? `${issuedResult.data.totalElements} certificates`
                      : 'Pending API'}
                  </span>
                </div>

                <div className="grid gap-3 md:grid-cols-2">
                  <label className="text-sm">
                    <span className="mb-1 block font-medium text-[var(--text-secondary)]">Filter by opportunity ID</span>
                    <input
                      type="text"
                      value={filters.opportunityId}
                      onChange={event =>
                        setFilters(current => ({ ...current, opportunityId: event.target.value, page: 0 }))
                      }
                      placeholder="Optional opportunity ID"
                      className={field}
                    />
                  </label>
                  <label className="text-sm">
                    <span className="mb-1 block font-medium text-[var(--text-secondary)]">Filter by session ID</span>
                    <input
                      type="text"
                      value={filters.sessionId}
                      onChange={event =>
                        setFilters(current => ({ ...current, sessionId: event.target.value, page: 0 }))
                      }
                      placeholder="Optional session ID"
                      className={field}
                    />
                  </label>
                </div>

                <Filters onSearch={search => setFilters(current => ({ ...current, search, page: 0 }))}>
                  <SelectFilter
                    label="Exposure type"
                    value={filters.exposureType}
                    onChange={value =>
                      setFilters(current => ({
                        ...current,
                        exposureType: value as CertificateFilterParams['exposureType'],
                        page: 0,
                      }))
                    }
                    options={EXPOSURE_TYPES.map(item => item.value)}
                  />
                  <SelectFilter
                    label="Status"
                    value={filters.status}
                    onChange={value =>
                      setFilters(current => ({
                        ...current,
                        status: value as CertificateFilterParams['status'],
                        page: 0,
                      }))
                    }
                    options={[...CERTIFICATE_STATUSES]}
                  />
                </Filters>

                {issuedResult?.status === 'available' ? (
                  <>
                    <Table
                      headers={[
                        'Participant & college',
                        'Certificate & serial',
                        'Opportunity & type',
                        'Source',
                        'Issued',
                        'Status',
                        'Actions',
                      ]}
                      empty="No certificates have been issued matching these filters."
                    >
                      {issuedResult.data.items.length > 0
                        ? issuedResult.data.items.map(item => (
                          <tr key={item.id}>
                            <td>
                              <p className="font-semibold text-[var(--text-primary)]">{item.studentName}</p>
                              <p className="text-xs text-[var(--text-muted)]">{item.collegeName ?? '—'}</p>
                            </td>
                            <td>
                              <p className="font-medium text-[var(--text-primary)]">{item.title}</p>
                              <p className="font-mono text-xs text-[var(--text-muted)]">{item.serialNumber}</p>
                            </td>
                            <td>
                              <p className="font-medium text-[var(--text-primary)]">{item.opportunityTitle}</p>
                              <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(item.exposureType)}</p>
                            </td>
                            <td>{certificateSourceLabel(item.source)}</td>
                            <td>{dateTime(item.issuedAt)}</td>
                            <td>
                              <Status
                                value={
                                  item.status === 'ISSUED' || item.status === 'REISSUED'
                                    ? 'VERIFIED'
                                    : item.status === 'REVOKED'
                                      ? 'REJECTED'
                                      : item.status
                                }
                              />
                            </td>
                            <td>
                              <button
                                type="button"
                                className={secondary + ' text-xs'}
                                onClick={() => void openDetail(item)}
                              >
                                Details
                              </button>
                            </td>
                          </tr>
                        ))
                        : null}
                    </Table>
                    <Pagination
                      data={{
                        items: issuedResult.data.items,
                        page: issuedResult.data.page,
                        size: issuedResult.data.size,
                        total: issuedResult.data.totalElements,
                      }}
                      onPage={page => setFilters(current => ({ ...current, page }))}
                    />
                  </>
                ) : (
                  <div className="rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-8 text-center text-sm text-[var(--text-muted)]">
                    Issued certificates will appear here once Developer 1 implements industry certificate retrieval.
                  </div>
                )}
              </section>
            )}

            {subTab === 'issue' && (
              <div className="grid gap-6 xl:grid-cols-5">
                <section className={panel + ' space-y-4 p-6 xl:col-span-3'}>
                  <div>
                    <h2 className="text-lg font-semibold text-[var(--text-primary)]">Eligible participants</h2>
                    <p className="mt-1 text-sm text-[var(--text-muted)]">
                      Review verified attendance, project completion and assessment approvals per participant. Individual issuance prevents duplicate certificates.
                    </p>
                  </div>

                  {eligibleResult?.status === 'available' ? (
                    <>
                      <Table
                        headers={[
                          'Student & college',
                          'Opportunity & session',
                          'Completion signals',
                          'Eligibility',
                          'Select',
                        ]}
                        empty="No participants meet or await eligibility review right now."
                      >
                        {eligibleResult.data.items.length > 0
                          ? eligibleResult.data.items.map(item => (
                            <tr key={item.participantId}>
                              <td>
                                <p className="font-semibold text-[var(--text-primary)]">{item.studentName}</p>
                                <p className="text-xs text-[var(--text-muted)]">{item.collegeName ?? '—'}</p>
                              </td>
                              <td>
                                <p className="font-medium text-[var(--text-primary)]">{item.opportunityTitle}</p>
                                <p className="text-xs text-[var(--text-muted)]">
                                  {exposureTypeLabel(item.exposureType)}
                                  {item.sessionLabel ? ` · ${item.sessionLabel}` : ''}
                                </p>
                              </td>
                              <td className="space-y-0.5 text-xs text-[var(--text-secondary)]">
                                <p>
                                  Attendance:{' '}
                                  {item.attendanceVerified && item.attendanceFinalized
                                    ? 'Verified & finalized'
                                    : item.attendanceVerified
                                      ? 'Verified (window open)'
                                      : 'Pending'}
                                </p>
                                <p>Payment: {item.paymentSettled ? 'Settled' : 'Pending'}</p>
                                <p>
                                  Assessment & college:{' '}
                                  {item.assessmentPublished && item.collegeApproved
                                    ? 'Published & approved'
                                    : item.assessmentPublished
                                      ? 'Awaiting college approval'
                                      : 'Pending'}
                                </p>
                              </td>
                              <td>
                                <Status
                                  value={
                                    item.eligibilityStatus === 'ELIGIBLE' || item.eligibilityStatus === 'ISSUED'
                                      ? 'VERIFIED'
                                      : 'PENDING'
                                  }
                                />
                                {item.ineligibleReason && (
                                  <p className="mt-1 text-xs text-[var(--text-muted)]">{item.ineligibleReason}</p>
                                )}
                              </td>
                              <td>
                                <button
                                  type="button"
                                  disabled={!canIssue || apiUnavailable || !isRecipientEligibleForCertificate(item)}
                                  className={secondary + ' text-xs'}
                                  onClick={() => {
                                    setFormValues({
                                      opportunityId: String(item.opportunityId),
                                      sessionId: item.sessionId ? String(item.sessionId) : '',
                                      participantId: String(item.participantId),
                                      source: 'GENERATED',
                                      title: `${item.opportunityTitle} Completion Certificate`,
                                      notes: '',
                                    })
                                  }}
                                >
                                  {item.eligibilityStatus === 'ISSUED' ? 'Already issued' : 'Select'}
                                </button>
                              </td>
                            </tr>
                          ))
                          : null}
                      </Table>
                      <Pagination
                        data={{
                          items: eligibleResult.data.items,
                          page: eligibleResult.data.page,
                          size: eligibleResult.data.size,
                          total: eligibleResult.data.totalElements,
                        }}
                        onPage={page => setFilters(current => ({ ...current, page }))}
                      />
                    </>
                  ) : (
                    <div className="rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-6 text-sm text-[var(--text-muted)]">
                      Eligible participant completion statuses will load from the backend once booking, attendance, assessment and certificate APIs are connected.
                    </div>
                  )}
                </section>

                <section className={panel + ' space-y-4 p-6 xl:col-span-2'}>
                  <div>
                    <h2 className="flex items-center gap-2 text-lg font-semibold text-[var(--text-primary)]">
                      <CheckCircle2 size={18} className="text-[var(--accent-primary)]" aria-hidden="true" />
                      Issue individual certificate
                    </h2>
                    <p className="mt-1 text-xs text-[var(--text-muted)]">
                      Bulk issuance is intentionally disabled because individual recipient eligibility and unique serial generation require explicit backend support.
                    </p>
                  </div>

                  <form noValidate onSubmit={handleIssueSubmit} className="space-y-4">
                    <label className="block text-sm">
                      <span className="mb-1 block font-medium text-[var(--text-primary)]">Opportunity ID *</span>
                      <input
                        type="text"
                        value={formValues.opportunityId}
                        onChange={event => setFormValues(current => ({ ...current, opportunityId: event.target.value }))}
                        onBlur={() => setTouched(current => ({ ...current, opportunityId: true }))}
                        placeholder="Select from eligible list or enter ID"
                        className={field}
                      />
                      {(touched.opportunityId || showErrors) && formErrors.opportunityId && (
                        <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.opportunityId}</span>
                      )}
                    </label>

                    <label className="block text-sm">
                      <span className="mb-1 block font-medium text-[var(--text-primary)]">Scheduled session ID *</span>
                      <input
                        type="text"
                        value={formValues.sessionId}
                        onChange={event => setFormValues(current => ({ ...current, sessionId: event.target.value }))}
                        onBlur={() => setTouched(current => ({ ...current, sessionId: true }))}
                        placeholder="Session ID"
                        className={field}
                      />
                      {(touched.sessionId || showErrors) && formErrors.sessionId && (
                        <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.sessionId}</span>
                      )}
                    </label>

                    <label className="block text-sm">
                      <span className="mb-1 block font-medium text-[var(--text-primary)]">Eligible participant ID *</span>
                      <input
                        type="text"
                        value={formValues.participantId}
                        onChange={event => setFormValues(current => ({ ...current, participantId: event.target.value }))}
                        onBlur={() => setTouched(current => ({ ...current, participantId: true }))}
                        placeholder="Booking participant ID"
                        className={field}
                      />
                      {(touched.participantId || showErrors) && formErrors.participantId && (
                        <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.participantId}</span>
                      )}
                    </label>

                    <label className="block text-sm">
                      <span className="mb-1 block font-medium text-[var(--text-primary)]">Certificate source *</span>
                      <select
                        value={formValues.source}
                        onChange={event =>
                          setFormValues(current => ({
                            ...current,
                            source: event.target.value as CertificateSource,
                          }))
                        }
                        className={field}
                      >
                        {CERTIFICATE_SOURCES.map(source => (
                          <option key={source} value={source}>
                            {certificateSourceLabel(source)}
                          </option>
                        ))}
                      </select>
                    </label>

                    <label className="block text-sm">
                      <span className="mb-1 block font-medium text-[var(--text-primary)]">Certificate title *</span>
                      <input
                        type="text"
                        value={formValues.title}
                        onChange={event => setFormValues(current => ({ ...current, title: event.target.value }))}
                        onBlur={() => setTouched(current => ({ ...current, title: true }))}
                        placeholder="e.g. Industrial Visit Completion Certificate"
                        className={field}
                      />
                      {(touched.title || showErrors) && formErrors.title && (
                        <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.title}</span>
                      )}
                    </label>

                    <label className="block text-sm">
                      <span className="mb-1 block font-medium text-[var(--text-primary)]">Issuance remarks (optional)</span>
                      <textarea
                        rows={2}
                        value={formValues.notes}
                        onChange={event => setFormValues(current => ({ ...current, notes: event.target.value }))}
                        className={field}
                      />
                    </label>

                    <button
                      type="submit"
                      disabled={!canIssue || apiUnavailable || issueBusy}
                      className={button + ' w-full'}
                    >
                      {!canIssue
                        ? 'Industry Admin required to issue'
                        : apiUnavailable
                          ? 'Issue unavailable (pending API)'
                          : issueBusy
                            ? 'Issuing certificate…'
                            : 'Issue certificate'}
                    </button>
                  </form>
                </section>
              </div>
            )}

            {subTab === 'verify' && <CertificateVerificationPanel initialReference={verifySeed} embedded />}
          </div>
        </Loading>
      )}

      {confirmIssueOpen && (
        <ConfirmDialog
          title="Confirm certificate issuance"
          description={`Issue ${formValues.title.trim()} (${certificateSourceLabel(formValues.source)}) for participant ID ${formValues.participantId}? Once issued, a unique verification serial will be generated by the backend.`}
          confirmLabel={issueBusy ? 'Issuing…' : 'Confirm issuance'}
          busy={issueBusy}
          onClose={() => setConfirmIssueOpen(false)}
          onConfirm={executeIssue}
        />
      )}

      {reissueTarget && (
        <ConfirmDialog
          title="Confirm certificate reissue"
          description={`Reissue certificate ${reissueTarget.serialNumber} for ${reissueTarget.studentName}?`}
          confirmLabel={mutationBusy ? 'Reissuing…' : 'Confirm reissue'}
          busy={mutationBusy}
          onClose={() => setReissueTarget(null)}
          onConfirm={executeReissue}
        />
      )}

      {revokeAction && (
        <ActionDialog
          action={revokeAction}
          close={() => setRevokeAction(null)}
          completed={() => {
            setRevokeAction(null)
            setRevision(value => value + 1)
          }}
        />
      )}
    </div>
  )
}
