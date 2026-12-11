import { useEffect, useState } from 'react'
import { ArrowLeft, CheckCircle2, ShieldAlert, XCircle } from 'lucide-react'
import {
  ActionDialog,
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  button,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import type { Action } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  decideCustomRequest,
  decideParticipationRequest,
  listIncomingCustomRequests,
  listIncomingParticipationRequests,
} from '../../services/requestService'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import { CUSTOM_REQUEST_STATUSES, PARTICIPATION_STATUSES } from '../../types/request'
import type {
  CustomExposureRequest,
  ParticipationDecisionAction,
  ParticipationRequest,
  RequestDecisionAction,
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
      className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950"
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
  onDecision: (action: RequestDecisionAction) => void
}) {
  if (!canApprove) {
    return (
      <p className="text-sm text-slate-600">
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
        <p className="text-xs text-slate-600">
          Decision actions are disabled until Developer 1 implements the backend review endpoints.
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
  const [queueTab, setQueueTab] = useState<IndustryQueueTab>('participation')
  const [filters, setFilters] = useState<RequestFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedCustom, setSelectedCustom] = useState<CustomExposureRequest | null>(null)
  const [selectedParticipation, setSelectedParticipation] = useState<ParticipationRequest | null>(null)
  const [dialogAction, setDialogAction] = useState<Action | null>(null)
  const [notice, setNotice] = useState('')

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
                <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                  {exposureTypeLabel(selectedCustom.exposureType)}
                </span>
                <Status value={selectedCustom.status} />
              </div>
              <h3 className="mt-3 text-xl font-bold">{selectedCustom.title}</h3>
              <p className="mt-1 text-sm text-slate-600">
                College: {selectedCustom.collegeName ?? `College #${selectedCustom.collegeId}`} ·{' '}
                {selectedCustom.departmentName}
              </p>
            </div>
            <div className="rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-sm">
              <p className="text-xs text-slate-500">Participants</p>
              <p className="mt-1 text-lg font-bold">{selectedCustom.participantCount}</p>
            </div>
          </div>

          <dl className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-3">
            <div>
              <dt className="text-slate-500">Requested by</dt>
              <dd className="mt-1 font-medium">{selectedCustom.requestedByName ?? 'College representative'}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Requested dates</dt>
              <dd className="mt-1 font-medium">
                {selectedCustom.preferredStartDate} to {selectedCustom.preferredEndDate}
              </dd>
            </div>
            <div>
              <dt className="text-slate-500">Submitted</dt>
              <dd className="mt-1 font-medium">{dateTime(selectedCustom.createdAt)}</dd>
            </div>
          </dl>

          <div className="mt-5 space-y-3 border-t border-slate-100 pt-4 text-sm">
            <div>
              <h4 className="font-semibold text-slate-800">Learning objectives</h4>
              <p className="mt-1 whitespace-pre-line text-slate-700">{selectedCustom.learningObjectives}</p>
            </div>
            {selectedCustom.specialRequirements && (
              <div>
                <h4 className="font-semibold text-slate-800">Special requirements</h4>
                <p className="mt-1 whitespace-pre-line text-slate-700">{selectedCustom.specialRequirements}</p>
              </div>
            )}
            {selectedCustom.additionalNotes && (
              <div>
                <h4 className="font-semibold text-slate-800">Additional notes</h4>
                <p className="mt-1 whitespace-pre-line text-slate-700">{selectedCustom.additionalNotes}</p>
              </div>
            )}
            <div>
              <h4 className="font-semibold text-slate-800">Reviewer remarks</h4>
              <p className="mt-1 text-slate-700">{selectedCustom.reviewerRemarks ?? 'No remarks recorded yet.'}</p>
            </div>
          </div>

          {!decided && (
            <div className="mt-6 border-t border-slate-100 pt-4">
              <ReviewActions
                canApprove={canApprove}
                apiUnavailable={apiUnavailable}
                subjectLabel="request"
                onDecision={decision =>
                  setDialogAction({
                    title: `${decision === 'APPROVE' ? 'Approve' : 'Reject'} custom exposure request`,
                    description: `Record your decision and remarks for "${selectedCustom.title}".`,
                    run: async remarks => {
                      const response = await decideCustomRequest(selectedCustom.id, decision, remarks)
                      if (response.status === 'unavailable') throw new Error(response.reason)
                    },
                  })
                }
              />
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
                <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                  {exposureTypeLabel(selectedParticipation.exposureType)}
                </span>
                <Status value={selectedParticipation.status} />
              </div>
              <h3 className="mt-3 text-xl font-bold">{selectedParticipation.opportunityTitle}</h3>
              <p className="mt-1 text-sm text-slate-600">
                {selectedParticipation.sessionTitle ?? 'Session pending'}
                {selectedParticipation.sessionStartAt ? ` · ${dateTime(selectedParticipation.sessionStartAt)}` : ''}
              </p>
            </div>
          </div>

          <dl className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-2 lg:grid-cols-3">
            <div>
              <dt className="text-slate-500">Student</dt>
              <dd className="mt-1 font-medium">
                {selectedParticipation.studentName ?? `Student #${selectedParticipation.studentUserId}`}
              </dd>
              {selectedParticipation.studentEmail && (
                <dd className="text-xs text-slate-500">{selectedParticipation.studentEmail}</dd>
              )}
            </div>
            <div>
              <dt className="text-slate-500">College & department</dt>
              <dd className="mt-1 font-medium">
                {selectedParticipation.collegeName ?? 'College'} · {selectedParticipation.departmentName ?? 'Unassigned'}
              </dd>
              {selectedParticipation.rollNumber && (
                <dd className="text-xs text-slate-500">Roll: {selectedParticipation.rollNumber}</dd>
              )}
            </div>
            <div>
              <dt className="text-slate-500">Submitted</dt>
              <dd className="mt-1 font-medium">{dateTime(selectedParticipation.createdAt)}</dd>
            </div>
          </dl>

          <div className="mt-5 space-y-3 border-t border-slate-100 pt-4 text-sm">
            <div>
              <h4 className="font-semibold text-slate-800">Reason for participation</h4>
              <p className="mt-1 whitespace-pre-line text-slate-700">{selectedParticipation.reason}</p>
            </div>
            <div>
              <h4 className="font-semibold text-slate-800">Learning objectives</h4>
              <p className="mt-1 whitespace-pre-line text-slate-700">{selectedParticipation.learningObjectives}</p>
            </div>
            {selectedParticipation.additionalNotes && (
              <div>
                <h4 className="font-semibold text-slate-800">Additional notes</h4>
                <p className="mt-1 whitespace-pre-line text-slate-700">{selectedParticipation.additionalNotes}</p>
              </div>
            )}
            <div>
              <h4 className="font-semibold text-slate-800">Reviewer remarks</h4>
              <p className="mt-1 text-slate-700">{selectedParticipation.reviewerRemarks ?? 'No remarks recorded yet.'}</p>
            </div>
          </div>

          {!canDecideParticipation ? (
            <div className="mt-6 border-t border-slate-100 pt-4 text-sm text-slate-600">
              {portal === 'industry' && ['SUBMITTED', 'UNDER_REVIEW'].includes(selectedParticipation.status)
                ? 'Industry review is only permitted once the student’s college nominates this request.'
                : 'No further review transitions are permitted for this status.'}
            </div>
          ) : !canApprove ? (
            <div className="mt-6 border-t border-slate-100 pt-4 text-sm text-slate-600">
              Approval and rejection actions require an authorized reviewer role.
            </div>
          ) : (
            <div className="mt-6 flex flex-wrap gap-3 border-t border-slate-100 pt-4">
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
        </div>
      )}

      {!canApprove && (
        <PendingNotice message="Your role has read-only visibility here. Approval and rejection decisions are restricted to authorized administrators." />
      )}

      {notice && <p role="status" className="text-sm font-medium text-teal-800">{notice}</p>}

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
                <tr key={item.id} className="hover:bg-slate-50">
                  <td className="min-w-48">
                    <p className="font-semibold text-slate-900">{item.title}</p>
                    <p className="text-xs text-slate-500">{item.departmentName}</p>
                  </td>
                  <td>{item.collegeName ?? `College #${item.collegeId}`}</td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td>{item.participantCount}</td>
                  <td className="whitespace-nowrap">{item.preferredStartDate} – {item.preferredEndDate}</td>
                  <td><Status value={item.status} /></td>
                  <td>
                    <button type="button" className={secondary} onClick={() => setSelectedCustom(item)}>
                      Review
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
                <tr key={item.id} className="hover:bg-slate-50">
                  <td className="min-w-44">
                    <p className="font-semibold text-slate-900">
                      {item.studentName ?? `Student #${item.studentUserId}`}
                    </p>
                    <p className="text-xs text-slate-500">{item.departmentName ?? item.collegeName ?? '—'}</p>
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
