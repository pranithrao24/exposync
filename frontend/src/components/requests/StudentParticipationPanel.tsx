import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, CalendarCheck, Plus, ShieldAlert } from 'lucide-react'
import {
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
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  listStudentParticipationRequests,
  submitStudentParticipationRequest,
  withdrawStudentParticipationRequest,
} from '../../services/requestService'
import { formatApiError } from '../../services/serviceHelpers'
import {
  EXPOSURE_TYPES,
  exposureTypeLabel,
  filterEligibleBookingSessions,
  resolveInitialSessionSelection,
} from '../../types/opportunity'
import type { Opportunity, OpportunitySession } from '../../types/opportunity'
import { useOpportunitySessions } from '../opportunities/useOpportunitySessions'
import {
  DEFAULT_PARTICIPATION_FORM,
  PARTICIPATION_STATUSES,
  validateParticipationRequestForm,
} from '../../types/request'
import type {
  ParticipationRequest,
  ParticipationRequestFormValues,
  RequestFilterParams,
  RequestPage,
  RequestServiceResult,
} from '../../types/request'

type SubView = 'list' | 'form'

const DEFAULT_FILTERS: RequestFilterParams = {
  search: '',
  exposureType: '',
  status: '',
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

function useParticipationHistory(filters: RequestFilterParams, revision: number) {
  const [data, setData] = useState<RequestServiceResult<RequestPage<ParticipationRequest>> | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listStudentParticipationRequests(filters)
      .then(response => {
        if (!active) return
        setData(response)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => {
      active = false
    }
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

function ParticipationDetailView({
  request,
  apiUnavailable,
  onBack,
  onChanged,
}: {
  request: ParticipationRequest
  apiUnavailable: boolean
  onBack: () => void
  onChanged: () => void
}) {
  const [confirmOpen, setConfirmOpen] = useState(false)
  const [withdrawBusy, setWithdrawBusy] = useState(false)
  const [withdrawError, setWithdrawError] = useState('')
  const canWithdraw = ['SUBMITTED', 'UNDER_REVIEW'].includes(request.status) && !apiUnavailable

  async function confirmWithdraw() {
    setWithdrawBusy(true)
    setWithdrawError('')
    try {
      const result = await withdrawStudentParticipationRequest(request.id)
      if (result.status === 'unavailable') {
        setWithdrawError(result.reason)
        return
      }
      setConfirmOpen(false)
      onChanged()
    } catch (failure) {
      setWithdrawError(formatApiError(failure, 'Could not withdraw this participation request.'))
    } finally {
      setWithdrawBusy(false)
    }
  }

  return (
    <div className="space-y-5">
      <button type="button" className={secondary} onClick={onBack}>
        <ArrowLeft size={16} aria-hidden="true" />
        Back to participation requests
      </button>

      {withdrawError && <p role="alert" className="text-sm text-[var(--status-error-text)]">{withdrawError}</p>}

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                {exposureTypeLabel(request.exposureType)}
              </span>
              <Status value={request.status} />
            </div>
            <h3 className="mt-3 text-xl font-bold text-[var(--text-primary)]">{request.opportunityTitle}</h3>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              {request.industryName ?? `Industry #${request.industryId}`}
              {request.sessionTitle ? ` · ${request.sessionTitle}` : ''}
            </p>
          </div>
          {canWithdraw && (
            <button
              type="button"
              className={secondary}
              onClick={() => {
                setWithdrawError('')
                setConfirmOpen(true)
              }}
            >
              Withdraw request
            </button>
          )}
        </div>

        <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-3">
          <div>
            <dt className="text-[var(--text-muted)]">Submitted</dt>
            <dd className="mt-1 font-medium">{dateTime(request.createdAt)}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Session schedule</dt>
            <dd className="mt-1 font-medium">
              {request.sessionStartAt ? dateTime(request.sessionStartAt) : 'Not assigned'}
            </dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Acknowledgments</dt>
            <dd className="mt-1 font-medium">
              {request.eligibilityConfirmed ? 'Eligibility confirmed' : 'Eligibility unconfirmed'} ·{' '}
              {request.safetyAcknowledged ? 'Safety acknowledged' : 'Safety unacknowledged'}
            </dd>
          </div>
        </dl>

        <div className="mt-5 space-y-4 border-t border-[var(--border-subtle)] pt-4 text-sm">
          <div>
            <h4 className="font-semibold text-[var(--text-primary)]">Reason for participation</h4>
            <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{request.reason}</p>
          </div>
          <div>
            <h4 className="font-semibold text-[var(--text-primary)]">Learning objectives</h4>
            <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{request.learningObjectives}</p>
          </div>
          {request.additionalNotes && (
            <div>
              <h4 className="font-semibold text-[var(--text-primary)]">Additional notes</h4>
              <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{request.additionalNotes}</p>
            </div>
          )}
        </div>
      </section>

      <section className={panel + ' p-6'}>
        <h4 className="text-base font-semibold">Reviewer remarks</h4>
        {request.reviewerRemarks ? (
          <div className="mt-2 space-y-1 text-sm">
            <p className="text-[var(--text-secondary)]">{request.reviewerRemarks}</p>
            <p className="text-xs text-[var(--text-muted)]">
              {request.reviewedByName ?? 'Reviewer'}
              {request.reviewedAt ? ` · ${dateTime(request.reviewedAt)}` : ''}
            </p>
          </div>
        ) : (
          <p className="mt-2 text-sm text-[var(--text-muted)]">No reviewer remarks recorded yet.</p>
        )}
      </section>

      {confirmOpen && (
        <dialog
          open
          aria-labelledby="withdraw-request-title"
          className="fixed inset-0 z-50 m-auto w-[calc(100%-2rem)] max-w-md rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6 shadow-xl backdrop:bg-slate-950/50"
        >
          <h2 id="withdraw-request-title" className="text-lg font-semibold text-[var(--text-primary)]">
            Withdraw participation request
          </h2>
          <p className="mt-2 text-sm text-[var(--text-muted)]">
            Withdraw your submitted request for <strong>{request.opportunityTitle}</strong>? You may re-apply later if seats remain available.
          </p>
          <div className="mt-5 flex justify-end gap-2">
            <button
              type="button"
              className={secondary}
              disabled={withdrawBusy}
              onClick={() => setConfirmOpen(false)}
            >
              Keep request
            </button>
            <button
              type="button"
              className={button}
              disabled={withdrawBusy}
              onClick={() => void confirmWithdraw()}
            >
              {withdrawBusy ? 'Withdrawing…' : 'Confirm withdraw'}
            </button>
          </div>
        </dialog>
      )}
    </div>
  )
}

function ParticipationRequestForm({
  accountId,
  collegeName,
  selectedOpportunity,
  selectedSession,
  availableSessions,
  apiUnavailable,
  onClearSelection,
  onBrowseOpportunities,
  onSubmitted,
}: {
  accountId: number
  collegeName: string | null
  selectedOpportunity: Opportunity | null
  selectedSession: OpportunitySession | null
  availableSessions: OpportunitySession[]
  apiUnavailable: boolean
  onClearSelection: () => void
  onBrowseOpportunities: () => void
  onSubmitted: () => void
}) {
  const [values, setValues] = useState<ParticipationRequestFormValues>(() => ({
    ...DEFAULT_PARTICIPATION_FORM,
    opportunityId: selectedOpportunity ? String(selectedOpportunity.id) : '',
    sessionId: selectedSession ? String(selectedSession.id) : '',
  }))
  const [touched, setTouched] = useState<Partial<Record<keyof ParticipationRequestFormValues, boolean>>>({})
  const [showAllErrors, setShowAllErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)
  const submittingRef = useRef(false)

  const {
    sessions: loadedSessions,
    loading: sessionsLoading,
    error: sessionsError,
    retry: retrySessions,
  } = useOpportunitySessions('student', selectedOpportunity, availableSessions)

  const eligibleSessions = filterEligibleBookingSessions(loadedSessions, selectedOpportunity?.id)
  const autoSessionId = resolveInitialSessionSelection(
    eligibleSessions,
    selectedSession,
    selectedOpportunity?.id,
  )
  const effectiveSessionId = values.sessionId && eligibleSessions.some(item => String(item.id) === values.sessionId)
    ? values.sessionId
    : autoSessionId
  const effectiveValues: ParticipationRequestFormValues = effectiveSessionId === values.sessionId
    ? values
    : { ...values, sessionId: effectiveSessionId }

  const errors = validateParticipationRequestForm(effectiveValues, {
    requireOpportunity: Boolean(selectedOpportunity),
    requireSession: Boolean(selectedOpportunity),
    requireEligibilityAck: true,
    requireSafetyAck: true,
  })
  const hasErrors = Object.keys(errors).length > 0
  const writeDisabled =
    apiUnavailable
    || busy
    || !selectedOpportunity
    || sessionsLoading
    || Boolean(sessionsError)
    || eligibleSessions.length === 0

  function setField<K extends keyof ParticipationRequestFormValues>(
    key: K,
    nextValue: ParticipationRequestFormValues[K],
  ) {
    setValues(prev => ({ ...prev, [key]: nextValue }))
    setValidationNotice('')
    setSubmitError('')
  }

  function markTouched(key: keyof ParticipationRequestFormValues) {
    setTouched(prev => ({ ...prev, [key]: true }))
  }

  function visibleError(key: keyof ParticipationRequestFormValues) {
    return (showAllErrors || touched[key]) ? errors[key] : undefined
  }

  function validateNow() {
    setShowAllErrors(true)
    setSubmitError('')
    if (hasErrors || !selectedOpportunity) {
      setValidationNotice(
        !selectedOpportunity
          ? 'Select a published opportunity from the catalog before submitting. Required text fields are validated below.'
          : 'Fix the highlighted fields below.',
      )
    } else {
      setValidationNotice(
        apiUnavailable
          ? 'All request fields are valid. Submission remains disabled until the Participation Request API is available.'
          : 'All request fields are valid.',
      )
    }
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setShowAllErrors(true)
    setValidationNotice('')
    setSubmitError('')
    if (hasErrors || writeDisabled || submittingRef.current) return

    submittingRef.current = true
    setBusy(true)
    try {
      const response = await submitStudentParticipationRequest(effectiveValues)
      if (response.status === 'unavailable') {
        setSubmitError(response.reason)
        return
      }
      onSubmitted()
    } catch (failure) {
      setSubmitError(formatApiError(failure, 'Participation request could not be submitted. Please try again.'))
    } finally {
      submittingRef.current = false
      setBusy(false)
    }
  }

  return (
    <div className="max-w-4xl space-y-5">
      {apiUnavailable && (
        <PendingNotice message="Participation request submission is disabled until Developer 1 implements the Student Participation Request backend APIs. Client-side validation is active." />
      )}

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h3 className="text-lg font-semibold">Selected opportunity & host industry</h3>
            {selectedOpportunity ? (
              <div className="mt-2 space-y-1 text-sm">
                <p className="font-semibold text-[var(--text-primary)]">{selectedOpportunity.title}</p>
                <p className="text-[var(--text-muted)]">
                  {selectedOpportunity.industryName ?? `Industry #${selectedOpportunity.industryId}`} ·{' '}
                  {exposureTypeLabel(selectedOpportunity.exposureType)} · {humanize(selectedOpportunity.deliveryMode)}
                </p>
                {selectedOpportunity.eligibilityCriteria && (
                  <p className="text-xs text-[var(--text-muted)]">Eligibility: {selectedOpportunity.eligibilityCriteria}</p>
                )}
                {selectedOpportunity.safetyNotes && (
                  <p className="text-xs text-[var(--text-muted)]">Safety: {selectedOpportunity.safetyNotes}</p>
                )}
              </div>
            ) : (
              <p className="mt-2 text-sm text-[var(--text-muted)]">
                No opportunity selected yet. Browse Opportunities to pick a program and scheduled session once listings are available.
              </p>
            )}
          </div>
          <div className="flex flex-wrap gap-2">
            <button type="button" className={secondary} onClick={onBrowseOpportunities}>
              Browse opportunities
            </button>
            {selectedOpportunity && (
              <button type="button" className={secondary} onClick={onClearSelection}>
                Clear selection
              </button>
            )}
          </div>
        </div>
      </section>

      <section className={panel + ' p-6'}>
        <h3 className="text-base font-semibold">Authenticated student context</h3>
        <dl className="mt-3 grid gap-4 text-sm sm:grid-cols-3">
          <div>
            <dt className="text-[var(--text-muted)]">Account ID</dt>
            <dd className="mt-1 font-medium">#{accountId}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">College</dt>
            <dd className="mt-1 font-medium">{collegeName ?? 'Unavailable'}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Department & roll number</dt>
            <dd className="mt-1 text-[var(--text-muted)]">Pending Student Profile API</dd>
          </div>
        </dl>
      </section>

      <form className={panel + ' space-y-4 p-6'} onSubmit={event => void handleSubmit(event)} noValidate>
        <h3 className="text-lg font-semibold">Participation request details</h3>

        <label className="block text-sm font-medium">
          Scheduled session
          <select
            className={field + ' mt-1'}
            name="sessionId"
            value={effectiveValues.sessionId}
            onChange={event => setField('sessionId', event.target.value)}
            onBlur={() => markTouched('sessionId')}
            disabled={sessionsLoading || eligibleSessions.length === 0 || busy}
            aria-invalid={Boolean(visibleError('sessionId'))}
          >
            <option value="">
              {sessionsLoading
                ? 'Loading scheduled sessions…'
                : eligibleSessions.length
                  ? 'Select a scheduled session'
                  : 'No open scheduled sessions available'}
            </option>
            {eligibleSessions.map(session => (
              <option key={session.id} value={session.id}>
                {session.title} ({dateTime(session.startAt)})
              </option>
            ))}
          </select>
          {sessionsError && (
            <div role="alert" className="mt-2 flex flex-wrap items-center gap-2 text-xs text-[var(--status-error-text)]">
              <span>{sessionsError}</span>
              <button type="button" className={secondary} onClick={retrySessions}>
                Retry loading sessions
              </button>
            </div>
          )}
          {visibleError('sessionId') && (
            <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('sessionId')}</span>
          )}
        </label>

        <label className="block text-sm font-medium">
          Reason for participation
          <textarea
            className={field + ' mt-1'}
            name="reason"
            rows={3}
            maxLength={1000}
            value={values.reason}
            onChange={event => setField('reason', event.target.value)}
            onBlur={() => markTouched('reason')}
            disabled={busy}
            aria-invalid={Boolean(visibleError('reason'))}
            placeholder="Explain why you want to participate and how this aligns with your coursework."
          />
          {visibleError('reason') && (
            <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('reason')}</span>
          )}
        </label>

        <label className="block text-sm font-medium">
          Learning objectives
          <textarea
            className={field + ' mt-1'}
            name="learningObjectives"
            rows={3}
            maxLength={1500}
            value={values.learningObjectives}
            onChange={event => setField('learningObjectives', event.target.value)}
            onBlur={() => markTouched('learningObjectives')}
            disabled={busy}
            aria-invalid={Boolean(visibleError('learningObjectives'))}
            placeholder="List the practical skills or industry exposure goals you plan to gain."
          />
          {visibleError('learningObjectives') && (
            <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('learningObjectives')}</span>
          )}
        </label>

        <label className="block text-sm font-medium">
          Additional notes (optional)
          <textarea
            className={field + ' mt-1'}
            name="additionalNotes"
            rows={2}
            maxLength={1000}
            value={values.additionalNotes}
            onChange={event => setField('additionalNotes', event.target.value)}
            onBlur={() => markTouched('additionalNotes')}
            disabled={busy}
            aria-invalid={Boolean(visibleError('additionalNotes'))}
            placeholder="Relevant prerequisite courses, lab experience or schedule notes."
          />
          {visibleError('additionalNotes') && (
            <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('additionalNotes')}</span>
          )}
        </label>

        <div className="space-y-3 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4">
          <label className="flex items-start gap-3 text-sm">
            <input
              type="checkbox"
              className="mt-1"
              checked={values.eligibilityConfirmed}
              onChange={event => setField('eligibilityConfirmed', event.target.checked)}
              onBlur={() => markTouched('eligibilityConfirmed')}
              disabled={busy}
            />
            <span>I confirm that I meet the department, academic year and prerequisite eligibility requirements.</span>
          </label>
          {visibleError('eligibilityConfirmed') && (
            <p role="alert" className="text-xs text-[var(--status-error-text)]">{visibleError('eligibilityConfirmed')}</p>
          )}

          <label className="flex items-start gap-3 text-sm">
            <input
              type="checkbox"
              className="mt-1"
              checked={values.safetyAcknowledged}
              onChange={event => setField('safetyAcknowledged', event.target.checked)}
              onBlur={() => markTouched('safetyAcknowledged')}
              disabled={busy}
            />
            <span>I acknowledge the workplace safety instructions and PPE guidelines for this exposure program.</span>
          </label>
          {visibleError('safetyAcknowledged') && (
            <p role="alert" className="text-xs text-[var(--status-error-text)]">{visibleError('safetyAcknowledged')}</p>
          )}
        </div>

        {validationNotice && (
          <p role="status" className={`text-sm ${hasErrors || !selectedOpportunity ? 'text-[var(--status-error-text)]' : 'text-[var(--accent-primary)]'}`}>
            {validationNotice}
          </p>
        )}
        {submitError && <p role="alert" className="text-sm text-[var(--status-error-text)]">{submitError}</p>}

        <div className="flex flex-wrap items-center gap-3">
          <button type="submit" className={button} disabled={writeDisabled}>
            <CalendarCheck size={16} aria-hidden="true" />
            {busy ? 'Submitting…' : 'Submit participation request'}
          </button>
          <button type="button" className={secondary} onClick={validateNow} disabled={busy}>
            Validate request
          </button>
        </div>
      </form>
    </div>
  )
}

export default function StudentParticipationPanel({
  accountId,
  collegeName,
  selectedOpportunity,
  selectedSession,
  availableSessions = [],
  onClearSelection,
  onBrowseOpportunities,
}: {
  accountId: number
  collegeName: string | null
  selectedOpportunity: Opportunity | null
  selectedSession: OpportunitySession | null
  availableSessions?: OpportunitySession[]
  onClearSelection: () => void
  onBrowseOpportunities: () => void
}) {
  const [subView, setSubView] = useState<SubView>(() => (selectedOpportunity ? 'form' : 'list'))
  const [filters, setFilters] = useState<RequestFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedRequest, setSelectedRequest] = useState<ParticipationRequest | null>(null)

  const historyResult = useParticipationHistory(filters, revision)
  const serviceResponse = historyResult.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const requests = pageData?.items ?? []

  if (selectedRequest) {
    return (
      <ParticipationDetailView
        request={selectedRequest}
        apiUnavailable={apiUnavailable}
        onBack={() => setSelectedRequest(null)}
        onChanged={() => {
          setSelectedRequest(null)
          setRevision(value => value + 1)
        }}
      />
    )
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2" role="tablist" aria-label="Participation request views">
          <button
            type="button"
            role="tab"
            aria-selected={subView === 'list'}
            className={subView === 'list' ? button : secondary}
            onClick={() => setSubView('list')}
          >
            My Participation Requests
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={subView === 'form'}
            className={subView === 'form' ? button : secondary}
            onClick={() => setSubView('form')}
          >
            <Plus size={16} aria-hidden="true" />
            Request Participation
          </button>
        </div>
        <button type="button" className={secondary} onClick={onBrowseOpportunities}>
          Browse Opportunities
        </button>
      </div>

      {subView === 'form' ? (
        <ParticipationRequestForm
          key={`${selectedOpportunity?.id ?? 'none'}-${selectedSession?.id ?? 'none'}`}
          accountId={accountId}
          collegeName={collegeName}
          selectedOpportunity={selectedOpportunity}
          selectedSession={selectedSession}
          availableSessions={availableSessions}
          apiUnavailable={apiUnavailable}
          onClearSelection={onClearSelection}
          onBrowseOpportunities={onBrowseOpportunities}
          onSubmitted={() => {
            onClearSelection()
            setRevision(value => value + 1)
            setSubView('list')
          }}
        />
      ) : (
        <div className="space-y-5">
          {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

          <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
            <SelectFilter
              label="Exposure type"
              value={filters.exposureType}
              options={EXPOSURE_TYPES.map(item => item.value)}
              onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
            />
            <SelectFilter
              label="Status"
              value={filters.status}
              options={PARTICIPATION_STATUSES}
              onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
            />
            {(filters.search || filters.exposureType || filters.status) && (
              <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
                Reset filters
              </button>
            )}
          </Filters>

          <Loading result={historyResult}>
            <Table
              headers={['Opportunity', 'Exposure type', 'Session', 'Submitted', 'Status', 'Actions']}
              empty={
                apiUnavailable
                  ? 'No participation requests can be loaded yet. Submitted requests and status history will appear here once Developer 1 completes the Participation Request API.'
                  : 'No participation requests match your search and filters.'
              }
            >
              {!!requests.length && requests.map(item => (
                <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
                  <td className="min-w-48">
                    <p className="font-semibold text-[var(--text-primary)]">{item.opportunityTitle}</p>
                    <p className="text-xs text-[var(--text-muted)]">{item.industryName ?? `Industry #${item.industryId}`}</p>
                  </td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td>{item.sessionTitle ?? 'Flexible'}</td>
                  <td className="whitespace-nowrap">{dateTime(item.createdAt)}</td>
                  <td><Status value={item.status} /></td>
                  <td>
                    <button type="button" className={secondary} onClick={() => setSelectedRequest(item)}>
                      View details
                    </button>
                  </td>
                </tr>
              ))}
            </Table>
            {pageData && (
              <Pagination
                data={pageData}
                onPage={nextPage => setFilters(prev => ({ ...prev, page: nextPage }))}
              />
            )}
          </Loading>

          <section className={panel + ' p-5'}>
            <h3 className="text-base font-semibold">College-managed bookings</h3>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              Approved participation requests can be allocated by your college into scheduled bookings under the Bookings tab.
            </p>
          </section>
        </div>
      )}
    </div>
  )
}
