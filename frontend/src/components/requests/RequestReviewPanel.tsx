import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, CalendarCheck, CheckCircle2, ShieldAlert, XCircle } from 'lucide-react'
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
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  confirmCustomRequestSchedule,
  decideCustomRequest,
  decideParticipationRequest,
  getIncomingCustomRequest,
  listIncomingCustomRequests,
  listIncomingParticipationRequests,
  proposeCustomRequestSchedule,
} from '../../services/requestService'
import { formatApiError } from '../../services/serviceHelpers'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import {
  CUSTOM_REQUEST_STATUSES,
  PARTICIPATION_STATUSES,
  formatCustomScheduleSummary,
  validateCustomRequestScheduleForm,
} from '../../types/request'
import type {
  CustomExposureRequest,
  CustomRequestDecisionAction,
  CustomRequestScheduleFormValues,
  ParticipationDecisionAction,
  ParticipationRequest,
  RequestFilterParams,
  RequestPage,
  RequestServiceResult,
} from '../../types/request'

type IndustryQueueTab = 'custom' | 'participation'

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

function useReviewQueue(
  portal: 'college' | 'industry',
  queueTab: IndustryQueueTab,
  filters: RequestFilterParams,
  revision: number,
) {
  const [customResult, setCustomResult] = useState<
    RequestServiceResult<RequestPage<CustomExposureRequest>> | undefined
  >(undefined)
  const [participationResult, setParticipationResult] = useState<
    RequestServiceResult<RequestPage<ParticipationRequest>> | undefined
  >(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    if (portal === 'industry' && queueTab === 'custom') {
      listIncomingCustomRequests(filters)
        .then(response => {
          if (!active) return
          setCustomResult(response)
          setFailed(false)
        })
        .catch(() => {
          if (!active) return
          setFailed(true)
        })
    } else {
      listIncomingParticipationRequests(portal, filters)
        .then(response => {
          if (!active) return
          setParticipationResult(response)
          setFailed(false)
        })
        .catch(() => {
          if (!active) return
          setFailed(true)
        })
    }
    return () => {
      active = false
    }
  }, [portal, queueTab, filters, revision, retryCount])

  const activeData = portal === 'industry' && queueTab === 'custom' ? customResult : participationResult

  return {
    data: activeData,
    customResult,
    participationResult,
    failed,
    retry: () => {
      setCustomResult(undefined)
      setParticipationResult(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

function ReviewActions({
  canApprove,
  apiUnavailable,
  subjectLabel,
  onDecision,
}: {
  canApprove: boolean
  apiUnavailable: boolean
  subjectLabel: string
  onDecision: (action: CustomRequestDecisionAction) => void
}) {
  if (!canApprove) {
    return (
      <p className="text-sm text-[var(--text-muted)]">
        Approval and rejection actions require an authorized reviewer role.
      </p>
    )
  }

  const disabled = apiUnavailable

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap gap-3">
        <button
          type="button"
          className={button}
          disabled={disabled}
          onClick={() => onDecision('APPROVE')}
        >
          <CheckCircle2 size={16} aria-hidden="true" />
          Approve {subjectLabel}
        </button>
        <button
          type="button"
          className={secondary}
          disabled={disabled}
          onClick={() => onDecision('REJECT')}
        >
          <XCircle size={16} aria-hidden="true" />
          Reject {subjectLabel}
        </button>
      </div>
      {apiUnavailable && (
        <p className="text-xs text-[var(--text-muted)]">
          Decision actions are currently unavailable.
        </p>
      )}
    </div>
  )
}

export default function RequestReviewPanel({
  portal,
  canApprove,
}: {
  portal: 'college' | 'industry'
  canApprove: boolean
}) {
  const [queueTab, setQueueTab] = useState<IndustryQueueTab>(
    portal === 'industry' && !canApprove ? 'custom' : 'participation',
  )
  const [filters, setFilters] = useState<RequestFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedCustom, setSelectedCustom] = useState<CustomExposureRequest | null>(null)
  const [selectedParticipation, setSelectedParticipation] = useState<ParticipationRequest | null>(null)
  const [dialogAction, setDialogAction] = useState<Action | null>(null)
  const [notice, setNotice] = useState('')
  const [scheduleBusy, setScheduleBusy] = useState(false)
  const [scheduleError, setScheduleError] = useState('')
  const [scheduleForm, setScheduleForm] = useState<CustomRequestScheduleFormValues>({
    startAt: '',
    endAt: '',
    deliveryMode: 'ON_SITE',
    location: '',
    capacity: '25',
    pricingType: 'FREE',
    price: '0',
    currency: 'INR',
    notes: '',
  })

  const queueState = useReviewQueue(portal, queueTab, filters, revision)
  const isCustomQueue = portal === 'industry' && queueTab === 'custom'
  const activeService = queueState.data
  const apiUnavailable = activeService?.status === 'unavailable'

  if (selectedCustom) {
    const decided = !['SUBMITTED', 'UNDER_REVIEW'].includes(selectedCustom.status)
    return (
      <div className="space-y-5">
        <button type="button" className={secondary} onClick={() => setSelectedCustom(null)}>
          <ArrowLeft size={16} aria-hidden="true" />
          Back to incoming requests
        </button>

        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                  {exposureTypeLabel(selectedCustom.exposureType)}
                </span>
                <Status value={selectedCustom.status} />
              </div>
              <h3 className="mt-3 text-xl font-bold">{selectedCustom.title}</h3>
              <p className="mt-1 text-sm text-[var(--text-muted)]">
                College: {selectedCustom.collegeName ?? `College #${selectedCustom.collegeId}`} ·{' '}
                {selectedCustom.departmentName}
              </p>
            </div>
            <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-4 py-3 text-sm">
              <p className="text-xs text-[var(--text-muted)]">Participants</p>
              <p className="mt-1 text-lg font-bold">{selectedCustom.participantCount}</p>
            </div>
          </div>

          <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-3">
            <div>
              <dt className="text-[var(--text-muted)]">Requested by</dt>
              <dd className="mt-1 font-medium">{selectedCustom.requestedByName ?? 'College representative'}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Requested dates</dt>
              <dd className="mt-1 font-medium">
                {selectedCustom.preferredStartDate} to {selectedCustom.preferredEndDate}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Submitted</dt>
              <dd className="mt-1 font-medium">{dateTime(selectedCustom.createdAt)}</dd>
            </div>
          </dl>

          <div className="mt-5 space-y-3 border-t border-[var(--border-subtle)] pt-4 text-sm">
            <div>
              <h4 className="font-semibold text-[var(--text-primary)]">Learning objectives</h4>
              <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{selectedCustom.learningObjectives}</p>
            </div>
            {selectedCustom.specialRequirements && (
              <div>
                <h4 className="font-semibold text-[var(--text-primary)]">Special requirements</h4>
                <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{selectedCustom.specialRequirements}</p>
              </div>
            )}
            {selectedCustom.additionalNotes && (
              <div>
                <h4 className="font-semibold text-[var(--text-primary)]">Additional notes</h4>
                <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{selectedCustom.additionalNotes}</p>
              </div>
            )}
            <div>
              <h4 className="font-semibold text-[var(--text-primary)]">Reviewer remarks</h4>
              <p className="mt-1 text-[var(--text-secondary)]">{selectedCustom.reviewerRemarks ?? 'No remarks recorded yet.'}</p>
            </div>
          </div>

          {!decided && (
            <div className="mt-6 space-y-3 border-t border-[var(--border-subtle)] pt-4">
              {canApprove && selectedCustom.status === 'SUBMITTED' && (
                <button
                  type="button"
                  className={secondary}
                  disabled={apiUnavailable}
                  onClick={() =>
                    setDialogAction({
                      title: 'Mark custom request under review',
                      description: `Record optional review notes for "${selectedCustom.title}".`,
                      run: async remarks => {
                        const response = await decideCustomRequest(selectedCustom.id, 'UNDER_REVIEW', remarks)
                        if (response.status === 'unavailable') throw new Error(response.reason)
                        setSelectedCustom(response.data)
                      },
                    })
                  }
                >
                  Mark under review
                </button>
              )}
              <ReviewActions
                canApprove={canApprove}
                apiUnavailable={apiUnavailable}
                subjectLabel="request"
                onDecision={(decision: CustomRequestDecisionAction) =>
                  setDialogAction({
                    title: `${decision === 'APPROVE' ? 'Approve' : 'Reject'} custom exposure request`,
                    description: `Record your decision and remarks for "${selectedCustom.title}".`,
                    run: async remarks => {
                      const response = await decideCustomRequest(selectedCustom.id, decision, remarks)
                      if (response.status === 'unavailable') throw new Error(response.reason)
                      setSelectedCustom(response.data)
                    },
                  })
                }
              />
            </div>
          )}

          {selectedCustom.status === 'SCHEDULED' && (
            <div className="mt-5 rounded-xl border border-emerald-500/40 bg-[var(--status-success-bg)] p-4 text-sm text-[var(--status-success-text)]">
              <div className="flex items-center gap-2 font-semibold">
                <CalendarCheck size={16} /> Exposure Scheduled
              </div>
              <p className="mt-1 font-medium">
                {formatCustomScheduleSummary(selectedCustom)}
              </p>
              <p className="mt-1 text-xs text-[var(--status-success-text)]">
                Scheduling creates or links an industry opportunity and session; college booking is a separate workflow.
              </p>
            </div>
          )}

          {canApprove && (selectedCustom.status === 'UNDER_REVIEW' || selectedCustom.status === 'APPROVED') && (
            <div className="mt-6 space-y-4 border-t border-[var(--border-subtle)] pt-5">
              <h4 className="text-base font-semibold text-[var(--text-primary)]">Schedule Proposal & Confirmation</h4>
              {scheduleError && (
                <div role="alert" className="rounded-lg border border-rose-500/40 bg-[var(--status-error-bg)] p-3 text-sm text-[var(--status-error-text)]">
                  {scheduleError}
                </div>
              )}
              {selectedCustom.proposedStartAt && (
                <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-3 text-xs text-[var(--text-secondary)]">
                  Current proposal: {dateTime(selectedCustom.proposedStartAt)} to {dateTime(selectedCustom.proposedEndAt ?? '')} ·{' '}
                  College response: <strong>{selectedCustom.collegeScheduleResponse ?? 'PENDING'}</strong>
                </div>
              )}
              <form
                className="space-y-3"
                onSubmit={async (event: FormEvent) => {
                  event.preventDefault()
                  const errs = validateCustomRequestScheduleForm(scheduleForm, selectedCustom.participantCount)
                  const firstErr = Object.values(errs)[0]
                  if (firstErr) {
                    setScheduleError(firstErr)
                    return
                  }
                  setScheduleBusy(true)
                  setScheduleError('')
                  try {
                    const res = await proposeCustomRequestSchedule(selectedCustom.id, scheduleForm)
                    if (res.status === 'unavailable') {
                      setScheduleError(res.reason)
                      return
                    }
                    setSelectedCustom(res.data)
                    setNotice('Schedule proposal sent to college.')
                    setRevision(v => v + 1)
                  } catch (failure) {
                    setScheduleError(formatApiError(failure, 'Unable to propose schedule.'))
                  } finally {
                    setScheduleBusy(false)
                  }
                }}
              >
                <div className="grid gap-3 sm:grid-cols-2">
                  <label className="text-xs font-medium text-[var(--text-secondary)]">
                    Start (UTC/Local ISO) *
                    <input
                      type="datetime-local"
                      className={field + ' mt-1'}
                      value={scheduleForm.startAt}
                      onChange={e => setScheduleForm(prev => ({ ...prev, startAt: e.target.value }))}
                    />
                  </label>
                  <label className="text-xs font-medium text-[var(--text-secondary)]">
                    End (UTC/Local ISO) *
                    <input
                      type="datetime-local"
                      className={field + ' mt-1'}
                      value={scheduleForm.endAt}
                      onChange={e => setScheduleForm(prev => ({ ...prev, endAt: e.target.value }))}
                    />
                  </label>
                  <label className="text-xs font-medium text-[var(--text-secondary)]">
                    Delivery mode *
                    <select
                      className={field + ' mt-1'}
                      value={scheduleForm.deliveryMode}
                      onChange={e =>
                        setScheduleForm(prev => ({
                          ...prev,
                          deliveryMode: e.target.value as CustomRequestScheduleFormValues['deliveryMode'],
                        }))
                      }
                    >
                      <option value="ON_SITE">On-site</option>
                      <option value="HYBRID">Hybrid</option>
                      <option value="REMOTE">Remote</option>
                    </select>
                  </label>
                  <label className="text-xs font-medium text-[var(--text-secondary)]">
                    Location {scheduleForm.deliveryMode !== 'REMOTE' ? '*' : '(optional)'}
                    <input
                      className={field + ' mt-1'}
                      value={scheduleForm.location}
                      onChange={e => setScheduleForm(prev => ({ ...prev, location: e.target.value }))}
                    />
                  </label>
                  <label className="text-xs font-medium text-[var(--text-secondary)]">
                    Capacity (min {selectedCustom.participantCount}) *
                    <input
                      type="number"
                      min={selectedCustom.participantCount}
                      max={5000}
                      className={field + ' mt-1'}
                      value={scheduleForm.capacity}
                      onChange={e => setScheduleForm(prev => ({ ...prev, capacity: e.target.value }))}
                    />
                  </label>
                  <label className="text-xs font-medium text-[var(--text-secondary)]">
                    Pricing *
                    <select
                      className={field + ' mt-1'}
                      value={scheduleForm.pricingType}
                      onChange={e =>
                        setScheduleForm(prev => ({
                          ...prev,
                          pricingType: e.target.value as 'FREE' | 'PAID',
                        }))
                      }
                    >
                      <option value="FREE">Free</option>
                      <option value="PAID">Paid</option>
                    </select>
                  </label>
                </div>
                <div className="flex flex-wrap gap-2">
                  <button type="submit" className={secondary} disabled={apiUnavailable || scheduleBusy}>
                    {scheduleBusy ? 'Saving…' : 'Propose schedule'}
                  </button>
                  {selectedCustom.status === 'APPROVED' && (
                    <button
                      type="button"
                      className={button}
                      disabled={apiUnavailable || scheduleBusy}
                      onClick={async () => {
                        setScheduleBusy(true)
                        setScheduleError('')
                        try {
                          const overrides = scheduleForm.startAt ? scheduleForm : undefined
                          const res = await confirmCustomRequestSchedule(selectedCustom.id, overrides)
                          if (res.status === 'unavailable') {
                            setScheduleError(res.reason)
                            return
                          }
                          setSelectedCustom(res.data)
                          setNotice('Custom exposure scheduled.')
                          setRevision(v => v + 1)
                        } catch (failure) {
                          setScheduleError(formatApiError(failure, 'Unable to confirm schedule.'))
                        } finally {
                          setScheduleBusy(false)
                        }
                      }}
                    >
                      <CalendarCheck size={15} /> Confirm & schedule
                    </button>
                  )}
                </div>
              </form>
            </div>
          )}

          {selectedCustom.history && selectedCustom.history.length > 0 && (
            <div className="mt-6 border-t border-[var(--border-subtle)] pt-4">
              <h4 className="text-sm font-semibold text-[var(--text-primary)]">History</h4>
              <ul className="mt-2 space-y-1.5 text-xs text-[var(--text-muted)]">
                {selectedCustom.history.map(item => (
                  <li key={item.id}>
                    <strong>{humanize(item.eventType)}</strong> by {item.actorName} · {dateTime(item.occurredAt)}
                    {item.remarks ? ` — ${item.remarks}` : ''}
                  </li>
                ))}
              </ul>
            </div>
          )}
        </section>

        {dialogAction && (
          <ActionDialog
            action={dialogAction}
            close={() => setDialogAction(null)}
            completed={() => {
              setDialogAction(null)
              setSelectedCustom(null)
              setNotice('Custom request decision saved.')
              setRevision(value => value + 1)
            }}
          />
        )}
      </div>
    )
  }

  if (selectedParticipation) {
    const collegeCanReview =
      portal === 'college'
      && ['SUBMITTED', 'UNDER_REVIEW', 'NOMINATED'].includes(selectedParticipation.status)
    const industryCanReview =
      portal === 'industry'
      && selectedParticipation.status === 'NOMINATED'
    const canDecideParticipation = collegeCanReview || industryCanReview

    function openParticipationDecision(action: ParticipationDecisionAction, label: string) {
      if (!selectedParticipation) return
      setDialogAction({
        title: `${label} participation request`,
        description: `Record your remarks for ${
          selectedParticipation.studentName ?? `Student #${selectedParticipation.studentUserId}`
        }.`,
        run: async remarks => {
          const response = await decideParticipationRequest(
            portal,
            selectedParticipation.id,
            action,
            remarks,
          )
          if (response.status === 'unavailable') throw new Error(response.reason)
        },
      })
    }

    return (
      <div className="space-y-5">
        <button type="button" className={secondary} onClick={() => setSelectedParticipation(null)}>
          <ArrowLeft size={16} aria-hidden="true" />
          Back to incoming requests
        </button>

        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                  {exposureTypeLabel(selectedParticipation.exposureType)}
                </span>
                <Status value={selectedParticipation.status} />
              </div>
              <h3 className="mt-3 text-xl font-bold">{selectedParticipation.opportunityTitle}</h3>
              <p className="mt-1 text-sm text-[var(--text-muted)]">
                {selectedParticipation.sessionTitle ?? 'Session pending'}
                {selectedParticipation.sessionStartAt ? ` · ${dateTime(selectedParticipation.sessionStartAt)}` : ''}
              </p>
            </div>
          </div>

          <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-3">
            <div>
              <dt className="text-[var(--text-muted)]">Student</dt>
              <dd className="mt-1 font-medium">
                {selectedParticipation.studentName ?? `Student #${selectedParticipation.studentUserId}`}
              </dd>
              {selectedParticipation.studentEmail && (
                <dd className="text-xs text-[var(--text-muted)]">{selectedParticipation.studentEmail}</dd>
              )}
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">College & department</dt>
              <dd className="mt-1 font-medium">
                {selectedParticipation.collegeName ?? 'College'} · {selectedParticipation.departmentName ?? 'Unassigned'}
              </dd>
              {selectedParticipation.rollNumber && (
                <dd className="text-xs text-[var(--text-muted)]">Roll: {selectedParticipation.rollNumber}</dd>
              )}
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Submitted</dt>
              <dd className="mt-1 font-medium">{dateTime(selectedParticipation.createdAt)}</dd>
            </div>
          </dl>

          <div className="mt-5 space-y-3 border-t border-[var(--border-subtle)] pt-4 text-sm">
            <div>
              <h4 className="font-semibold text-[var(--text-primary)]">Reason for participation</h4>
              <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{selectedParticipation.reason}</p>
            </div>
            <div>
              <h4 className="font-semibold text-[var(--text-primary)]">Learning objectives</h4>
              <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{selectedParticipation.learningObjectives}</p>
            </div>
            {selectedParticipation.additionalNotes && (
              <div>
                <h4 className="font-semibold text-[var(--text-primary)]">Additional notes</h4>
                <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{selectedParticipation.additionalNotes}</p>
              </div>
            )}
            <div>
              <h4 className="font-semibold text-[var(--text-primary)]">Reviewer remarks</h4>
              <p className="mt-1 text-[var(--text-secondary)]">{selectedParticipation.reviewerRemarks ?? 'No remarks recorded yet.'}</p>
            </div>
          </div>

          {!canDecideParticipation ? (
            <div className="mt-6 border-t border-[var(--border-subtle)] pt-4 text-sm text-[var(--text-muted)]">
              {portal === 'industry' && ['SUBMITTED', 'UNDER_REVIEW'].includes(selectedParticipation.status)
                ? 'Industry review is only permitted once the student’s college nominates this request.'
                : 'No further review transitions are permitted for this status.'}
            </div>
          ) : !canApprove ? (
            <div className="mt-6 border-t border-[var(--border-subtle)] pt-4 text-sm text-[var(--text-muted)]">
              Approval and rejection actions require an authorized reviewer role.
            </div>
          ) : (
            <div className="mt-6 flex flex-wrap gap-3 border-t border-[var(--border-subtle)] pt-4">
              {portal === 'college' && selectedParticipation.status === 'SUBMITTED' && (
                <button
                  type="button"
                  className={secondary}
                  disabled={apiUnavailable}
                  onClick={() => openParticipationDecision('UNDER_REVIEW', 'Mark under review')}
                >
                  Mark under review
                </button>
              )}
              {portal === 'college' && ['SUBMITTED', 'UNDER_REVIEW'].includes(selectedParticipation.status) && (
                <button
                  type="button"
                  className={button}
                  disabled={apiUnavailable}
                  onClick={() => openParticipationDecision('NOMINATE', 'Nominate for industry')}
                >
                  <CheckCircle2 size={16} aria-hidden="true" />
                  Nominate to industry
                </button>
              )}
              <button
                type="button"
                className={button}
                disabled={apiUnavailable}
                onClick={() => openParticipationDecision('APPROVE', 'Approve')}
              >
                <CheckCircle2 size={16} aria-hidden="true" />
                Approve participation
              </button>
              <button
                type="button"
                className={secondary}
                disabled={apiUnavailable}
                onClick={() => openParticipationDecision('REJECT', 'Reject')}
              >
                <XCircle size={16} aria-hidden="true" />
                Reject participation
              </button>
            </div>
          )}
        </section>

        {dialogAction && (
          <ActionDialog
            action={dialogAction}
            close={() => setDialogAction(null)}
            completed={() => {
              setDialogAction(null)
              setSelectedParticipation(null)
              setNotice('Participation request decision saved.')
              setRevision(value => value + 1)
            }}
          />
        )}
      </div>
    )
  }

  const customPage = queueState.customResult?.status === 'available' ? queueState.customResult.data : null
  const participationPage =
    queueState.participationResult?.status === 'available' ? queueState.participationResult.data : null

  return (
    <div className="space-y-5">
      {portal === 'industry' && (
        <div className="flex flex-wrap gap-2" role="tablist" aria-label="Incoming request categories">
          <button
            type="button"
            role="tab"
            aria-selected={queueTab === 'custom'}
            className={queueTab === 'custom' ? button : secondary}
            onClick={() => {
              setQueueTab('custom')
              setFilters(DEFAULT_FILTERS)
            }}
          >
            College Custom Requests
          </button>
          {canApprove && (
            <button
              type="button"
              role="tab"
              aria-selected={queueTab === 'participation'}
              className={queueTab === 'participation' ? button : secondary}
              onClick={() => {
                setQueueTab('participation')
                setFilters(DEFAULT_FILTERS)
              }}
            >
              Student Participation Requests
            </button>
          )}
        </div>
      )}

      {!canApprove && (
        <PendingNotice message="Your role has read-only visibility here. Approval and rejection decisions are restricted to authorized administrators." />
      )}

      {notice && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{notice}</p>}

      {activeService?.status === 'unavailable' && <PendingNotice message={activeService.reason} />}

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
          options={isCustomQueue ? CUSTOM_REQUEST_STATUSES : PARTICIPATION_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
        />
        {(filters.search || filters.exposureType || filters.status) && (
          <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
            Reset filters
          </button>
        )}
      </Filters>

      <Loading result={queueState}>
        {isCustomQueue ? (
          <>
            <Table
              headers={['Request', 'College', 'Exposure type', 'Students', 'Preferred dates', 'Status', 'Actions']}
              empty={
                apiUnavailable
                  ? 'No incoming college custom requests can be loaded yet. Requests submitted by verified colleges will appear here once backend review APIs are implemented.'
                  : 'No custom exposure requests match these filters.'
              }
            >
              {!!customPage?.items.length && customPage.items.map(item => (
                <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
                  <td className="min-w-48">
                    <p className="font-semibold text-[var(--text-primary)]">{item.title}</p>
                    <p className="text-xs text-[var(--text-muted)]">{item.departmentName}</p>
                  </td>
                  <td>{item.collegeName ?? `College #${item.collegeId}`}</td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td>{item.participantCount}</td>
                  <td className="whitespace-nowrap">{item.preferredStartDate} – {item.preferredEndDate}</td>
                  <td><Status value={item.status} /></td>
                  <td>
                    <button
                      type="button"
                      className={secondary}
                      onClick={async () => {
                        try {
                          const detail = await getIncomingCustomRequest(item.id)
                          setSelectedCustom(detail.status === 'available' ? detail.data : item)
                        } catch {
                          setSelectedCustom(item)
                        }
                      }}
                    >
                      {canApprove ? 'Review' : 'View'}
                    </button>
                  </td>
                </tr>
              ))}
            </Table>
            {customPage && (
              <Pagination
                data={customPage}
                onPage={nextPage => setFilters(prev => ({ ...prev, page: nextPage }))}
              />
            )}
          </>
        ) : (
          <>
            <Table
              headers={['Applicant', 'Opportunity', 'Exposure type', 'Requested date', 'Status', 'Actions']}
              empty={
                apiUnavailable
                  ? 'No incoming participation requests can be loaded yet. Requests submitted by verified students will appear here once backend review APIs are implemented.'
                  : 'No participation requests match these filters.'
              }
            >
              {!!participationPage?.items.length && participationPage.items.map(item => (
                <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
                  <td className="min-w-44">
                    <p className="font-semibold text-[var(--text-primary)]">
                      {item.studentName ?? `Student #${item.studentUserId}`}
                    </p>
                    <p className="text-xs text-[var(--text-muted)]">{item.departmentName ?? item.collegeName ?? '—'}</p>
                  </td>
                  <td>{item.opportunityTitle}</td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td className="whitespace-nowrap">
                    {item.sessionStartAt ? dateTime(item.sessionStartAt) : dateTime(item.createdAt)}
                  </td>
                  <td><Status value={item.status} /></td>
                  <td>
                    <button type="button" className={secondary} onClick={() => setSelectedParticipation(item)}>
                      Review
                    </button>
                  </td>
                </tr>
              ))}
            </Table>
            {participationPage && (
              <Pagination
                data={participationPage}
                onPage={nextPage => setFilters(prev => ({ ...prev, page: nextPage }))}
              />
            )}
          </>
        )}
      </Loading>
    </div>
  )
}
