import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, CheckCircle2, RotateCcw, ShieldAlert, XCircle } from 'lucide-react'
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
  fetchCollegeDepartmentsForAssessments,
  getCollegeAssessment,
  getCollegeSessionAssessmentSummary,
  listCollegeAssessmentMonitoring,
  listCollegeBookingAssessments,
  reviewCollegeAssessment,
} from '../../services/assessmentService'
import { formatApiError } from '../../services/serviceHelpers'
import {
  ASSESSMENT_REVIEW_DECISIONS,
  ASSESSMENT_STATUSES,
  canReviewCollegeAssessment,
  validateCollegeReviewInput,
} from '../../types/assessment'
import type {
  AssessmentFilterParams,
  AssessmentReviewDecision,
  AssessmentServiceResult,
  CollegeAssessmentRecord,
  CollegeAssessmentResponse,
  SessionAssessmentSummary,
} from '../../types/assessment'
import type { Booking } from '../../types/booking'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { CollegeDepartmentOption } from '../../types/request'

const COLLEGE_VISIBLE_STATUSES = ASSESSMENT_STATUSES.filter(status => status !== 'DRAFT')

const DEFAULT_FILTERS: AssessmentFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  departmentId: '',
  opportunityId: '',
  sessionId: '',
  page: 0,
  size: 15,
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

function useCollegeAssessments(
  filters: AssessmentFilterParams,
  bookingId: number | null,
  revision: number,
) {
  const [data, setData] = useState<{
    response: AssessmentServiceResult<CollegeAssessmentResponse>
    departments: CollegeDepartmentOption[]
    sessionSummary: SessionAssessmentSummary | null
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    const sessionNum = !bookingId && filters.sessionId.trim() ? Number(filters.sessionId.trim()) : null
    Promise.all([
      bookingId !== null
        ? listCollegeBookingAssessments(bookingId, filters)
        : listCollegeAssessmentMonitoring(filters),
      fetchCollegeDepartmentsForAssessments().catch(() => [] as CollegeDepartmentOption[]),
      sessionNum
        ? getCollegeSessionAssessmentSummary(sessionNum).catch(() => null)
        : Promise.resolve(null),
    ])
      .then(([response, departments, sessionSummary]) => {
        if (!active) return
        setData({ response, departments, sessionSummary })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, bookingId, revision, retryCount])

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

function CollegeReviewModal({
  decision,
  studentName,
  busy,
  error,
  onConfirm,
  onCancel,
}: {
  decision: AssessmentReviewDecision
  studentName: string
  busy: boolean
  error: string
  onConfirm: (rationale: string) => void
  onCancel: () => void
}) {
  const dialogRef = useRef<HTMLDialogElement>(null)
  const [rationale, setRationale] = useState('')
  const [touched, setTouched] = useState(false)

  useEffect(() => {
    dialogRef.current?.showModal()
  }, [])

  const errors = validateCollegeReviewInput(decision, rationale)

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setTouched(true)
    if (errors.rationale) return
    onConfirm(rationale)
  }

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby="college-review-dialog-title"
      onCancel={event => {
        event.preventDefault()
        if (!busy) onCancel()
      }}
      className="m-auto w-[calc(100%-2rem)] max-w-lg max-h-[90dvh] overflow-y-auto rounded-xl border border-[var(--border-subtle)] p-6 text-[var(--text-primary)] shadow-2xl backdrop:bg-slate-950/50"
    >
      <h2 id="college-review-dialog-title" className="text-lg font-bold">
        {decision === 'APPROVED'
          ? 'Approve industry evaluation'
          : decision === 'RETURNED'
            ? 'Return assessment for revision'
            : 'Reject assessment'}
      </h2>
      <p className="mt-1 text-sm text-[var(--text-muted)]">
        {studentName} · Decision: <span className="font-semibold">{humanize(decision)}</span>
      </p>

      <form className="mt-4 space-y-4" onSubmit={handleSubmit} noValidate>
        <label className="block text-sm font-medium">
          Review rationale (5–1000 characters)
          <textarea
            rows={4}
            maxLength={1000}
            className={field + ' mt-1'}
            value={rationale}
            onChange={event => setRationale(event.target.value)}
            onBlur={() => setTouched(true)}
            disabled={busy}
            placeholder="Record institutional verification basis or required revisions"
          />
          {touched && errors.rationale && (
            <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{errors.rationale}</span>
          )}
        </label>

        {error && <p role="alert" className="text-sm text-[var(--status-error-text)]">{error}</p>}

        <div className="flex justify-end gap-2">
          <button type="button" className={secondary} disabled={busy} onClick={onCancel}>
            Cancel
          </button>
          <button type="submit" className={button} disabled={busy}>
            {busy ? 'Submitting review…' : `Confirm ${humanize(decision).toLowerCase()}`}
          </button>
        </div>
      </form>
    </dialog>
  )
}

export default function CollegeAssessmentPanel({
  collegeAdmin,
  selectedBookingContext = null,
  onClearBookingContext,
}: {
  collegeAdmin: boolean
  selectedBookingContext?: Booking | null
  onClearBookingContext?: () => void
}) {
  const [filters, setFilters] = useState<AssessmentFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selected, setSelected] = useState<CollegeAssessmentRecord | null>(null)
  const [detailWarning, setDetailWarning] = useState('')
  const [reviewDecision, setReviewDecision] = useState<AssessmentReviewDecision | null>(null)
  const [reviewBusy, setReviewBusy] = useState(false)
  const [reviewError, setReviewError] = useState('')
  const [notice, setNotice] = useState('')

  const mountedRef = useRef(true)
  const detailSeqRef = useRef(0)
  const reviewLockRef = useRef(false)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  const bookingFilterId = selectedBookingContext ? selectedBookingContext.id : null
  const state = useCollegeAssessments(filters, bookingFilterId, revision)
  const serviceResponse = state.data?.response
  const departments = state.data?.departments ?? []
  const sessionSummary = state.data?.sessionSummary ?? null
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const summary = serviceResponse?.status === 'available' ? serviceResponse.data.summary : null
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data.records : null
  const records = pageData?.items ?? []

  async function openDetail(item: CollegeAssessmentRecord) {
    setSelected(item)
    setDetailWarning('')
    setNotice('')
    const seq = ++detailSeqRef.current
    try {
      const fresh = await getCollegeAssessment(item.id)
      if (!mountedRef.current || detailSeqRef.current !== seq) return
      setSelected(fresh)
    } catch (failure) {
      if (!mountedRef.current || detailSeqRef.current !== seq) return
      setDetailWarning(formatApiError(failure, 'Loaded cached assessment summary.'))
    }
  }

  async function handleConfirmReview(rationale: string) {
    if (!selected || !reviewDecision || reviewBusy || reviewLockRef.current) return
    reviewLockRef.current = true
    setReviewBusy(true)
    setReviewError('')
    try {
      const updated = await reviewCollegeAssessment(selected.id, reviewDecision, rationale)
      if (!mountedRef.current) return
      setSelected(updated)
      setReviewDecision(null)
      setNotice(`College review decision (${humanize(updated.status)}) recorded for ${updated.studentName}.`)
      setRevision(value => value + 1)
    } catch (failure) {
      if (mountedRef.current) {
        setReviewError(formatApiError(failure, 'Could not submit college assessment review.'))
      }
    } finally {
      reviewLockRef.current = false
      if (mountedRef.current) {
        setReviewBusy(false)
      }
    }
  }

  if (selected) {
    const canReview = canReviewCollegeAssessment(selected.status) && !apiUnavailable
    return (
      <div className="space-y-6">
        <button
          type="button"
          className={secondary}
          onClick={() => {
            detailSeqRef.current += 1
            setSelected(null)
          }}
        >
          <ArrowLeft size={16} aria-hidden="true" />
          Back to college assessments
        </button>

        {detailWarning && <PendingNotice message={detailWarning} />}
        {notice && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{notice}</p>}

        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                  {exposureTypeLabel(selected.exposureType)}
                </span>
                <Status value={selected.status} />
                <span className="rounded-full bg-[var(--bg-surface-secondary)] px-2.5 py-0.5 text-xs font-medium text-[var(--text-secondary)]">
                  Version {selected.version}
                </span>
              </div>
              <h3 className="mt-3 text-xl font-bold">{selected.studentName}</h3>
              <p className="mt-1 text-sm text-[var(--text-muted)]">
                {selected.departmentName ?? 'Unassigned department'}
                {selected.rollNumber ? ` · Roll ${selected.rollNumber}` : ''}
                {` · Ref ${selected.bookingReference}`}
              </p>
            </div>

            <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-4 py-3 text-sm">
              <p className="text-xs text-[var(--text-muted)]">Industry score & grade</p>
              <p className="mt-1 text-lg font-bold text-[var(--text-primary)]">
                {selected.totalScore !== null
                  ? `${selected.totalScore}/${selected.maxTotalScore}`
                  : '—'}
                {selected.overallPercentage !== null ? ` (${selected.overallPercentage.toFixed(1)}%)` : ''}
              </p>
              {selected.grade && (
                <p className="text-xs font-semibold text-[var(--accent-primary)]">{humanize(selected.grade)}</p>
              )}
            </div>
          </div>

          <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-[var(--text-muted)]">Opportunity</dt>
              <dd className="mt-1 font-medium">{selected.opportunityTitle}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Host industry</dt>
              <dd className="mt-1 font-medium">{selected.industryName ?? `Industry #${selected.industryId}`}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Evaluator</dt>
              <dd className="mt-1 font-medium">{selected.evaluatorName}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Submitted / Finalized</dt>
              <dd className="mt-1 font-medium">
                {selected.finalizedAt
                  ? `Published ${dateTime(selected.finalizedAt)}`
                  : selected.submittedAt
                    ? `Submitted ${dateTime(selected.submittedAt)}`
                    : '—'}
              </dd>
            </div>
          </dl>

          {selected.mentorFeedback && (
            <div className="mt-4 border-t border-[var(--border-subtle)] pt-4 text-sm">
              <h4 className="font-semibold text-[var(--text-primary)]">Mentor feedback</h4>
              <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{selected.mentorFeedback}</p>
            </div>
          )}

          {selected.improvementRecommendations && (
            <div className="mt-4 border-t border-[var(--border-subtle)] pt-4 text-sm">
              <h4 className="font-semibold text-[var(--text-primary)]">Improvement recommendations</h4>
              <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{selected.improvementRecommendations}</p>
            </div>
          )}

          {selected.collegeReview && (
            <div className="mt-4 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="font-semibold text-[var(--text-primary)]">
                  College review decision: {humanize(selected.collegeReview.decision)}
                </p>
                <span className="text-xs text-[var(--text-muted)]">
                  {selected.collegeReview.reviewerName} · {dateTime(selected.collegeReview.reviewedAt)}
                </span>
              </div>
              <p className="mt-1 text-[var(--text-secondary)]">{selected.collegeReview.rationale}</p>
            </div>
          )}

          {canReview && (
            <div className="mt-5 flex flex-wrap gap-2 border-t border-[var(--border-subtle)] pt-4">
              {ASSESSMENT_REVIEW_DECISIONS.map(decision => (
                <button
                  key={decision}
                  type="button"
                  className={decision === 'APPROVED' ? button : secondary}
                  onClick={() => {
                    setReviewError('')
                    setReviewDecision(decision)
                  }}
                >
                  {decision === 'APPROVED' && <CheckCircle2 size={15} aria-hidden="true" />}
                  {decision === 'RETURNED' && <RotateCcw size={15} aria-hidden="true" />}
                  {decision === 'REJECTED' && <XCircle size={15} aria-hidden="true" />}
                  {decision === 'APPROVED'
                    ? 'Approve assessment'
                    : decision === 'RETURNED'
                      ? 'Return for revision'
                      : 'Reject assessment'}
                </button>
              ))}
            </div>
          )}
        </section>

        <section className="space-y-3">
          <h4 className="text-base font-semibold">Evaluation criteria</h4>
          <Table headers={['Criterion', 'Score', 'Comments']} empty="No criterion scores recorded.">
            {!!selected.criterionScores.length && selected.criterionScores.map(item => (
              <tr key={item.criterionCode}>
                <td className="font-medium">{item.criterionLabel}</td>
                <td className="font-semibold tabular-nums">{item.score} / {item.maxScore}</td>
                <td>{item.comment ?? '—'}</td>
              </tr>
            ))}
          </Table>
        </section>

        <section className="space-y-3">
          <h4 className="text-base font-semibold">Skill ratings</h4>
          <Table headers={['Skill', 'Category', 'Rating', 'Comments']} empty="No skill ratings recorded.">
            {!!selected.skillRatings.length && selected.skillRatings.map(skill => (
              <tr key={skill.id}>
                <td>
                  <p className="font-medium">{skill.skillName}</p>
                  <p className="font-mono text-xs text-[var(--text-muted)]">{skill.skillCode}</p>
                </td>
                <td>{skill.category ?? 'General'}</td>
                <td className="font-semibold tabular-nums">{skill.rating} / 5</td>
                <td>{skill.comment ?? '—'}</td>
              </tr>
            ))}
          </Table>
        </section>

        {reviewDecision && (
          <CollegeReviewModal
            decision={reviewDecision}
            studentName={selected.studentName}
            busy={reviewBusy}
            error={reviewError}
            onConfirm={rationale => void handleConfirmReview(rationale)}
            onCancel={() => setReviewDecision(null)}
          />
        )}
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <section className={panel + ' p-4 text-sm text-[var(--text-secondary)]'}>
        <p className="font-semibold text-[var(--text-primary)]">College assessment review & monitoring</p>
        <p className="mt-1">
          {collegeAdmin
            ? 'Review submitted industry evaluations across all college departments, approve verified scoring, or return evaluations for revision.'
            : 'Review submitted industry evaluations strictly within your assigned academic department.'}{' '}
          Unpublished industry drafts and internal industry notes remain hidden.
        </p>
      </section>

      {selectedBookingContext && (
        <section className={panel + ' flex flex-wrap items-center justify-between gap-3 p-4 text-sm'}>
          <div>
            <span className="font-semibold text-[var(--text-primary)]">
              Booking assessment scope: {selectedBookingContext.bookingReference}
            </span>{' '}
            · {selectedBookingContext.opportunityTitle}
          </div>
          {onClearBookingContext && (
            <button
              type="button"
              className={secondary}
              onClick={() => {
                onClearBookingContext()
                setFilters(DEFAULT_FILTERS)
              }}
            >
              Show all college assessments
            </button>
          )}
        </section>
      )}

      {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

      {summary && (
        <section className="grid gap-4 sm:grid-cols-3 lg:grid-cols-6">
          {[
            { label: 'Total', value: summary.totalAssessments },
            { label: 'Awaiting review', value: summary.awaitingReviewCount },
            { label: 'Approved', value: summary.approvedCount },
            { label: 'Returned', value: summary.returnedCount },
            { label: 'Rejected', value: summary.rejectedCount },
            { label: 'Published', value: summary.publishedCount },
          ].map(card => (
            <div key={card.label} className={panel + ' p-4'}>
              <p className="text-xs font-medium text-[var(--text-muted)]">{card.label}</p>
              <p className="mt-1 text-2xl font-bold tabular-nums text-[var(--text-primary)]">{card.value.toLocaleString()}</p>
            </div>
          ))}
        </section>
      )}

      {sessionSummary && (
        <section className={panel + ' flex flex-wrap items-center justify-between gap-3 p-4 text-sm'}>
          <div>
            <p className="font-semibold text-[var(--text-primary)]">Session #{sessionSummary.sessionId} summary</p>
            <p className="mt-0.5 text-xs text-[var(--text-muted)]">
              {sessionSummary.eligibleVerifiedCount} verified participants · {sessionSummary.publishedCount} published
              {sessionSummary.averagePublishedScore !== null
                ? ` · Avg published score ${sessionSummary.averagePublishedScore.toFixed(2)} / 5`
                : ''}
            </p>
          </div>
        </section>
      )}

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        {!selectedBookingContext && collegeAdmin && (
          <label className="text-sm font-medium">
            Department
            <select
              className={field + ' mt-1'}
              value={filters.departmentId}
              onChange={event => setFilters(prev => ({ ...prev, departmentId: event.target.value, page: 0 }))}
            >
              <option value="">All</option>
              {departments.map(dept => (
                <option key={dept.id} value={dept.id}>{dept.name}</option>
              ))}
            </select>
          </label>
        )}
        {!selectedBookingContext && (
          <>
            <SelectFilter
              label="Exposure type"
              value={filters.exposureType}
              options={EXPOSURE_TYPES.map(item => item.value)}
              onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
            />
            <label className="text-sm font-medium">
              Session ID
              <input
                type="text"
                inputMode="numeric"
                maxLength={18}
                className={field + ' mt-1 w-28'}
                placeholder="Any"
                value={filters.sessionId}
                onChange={event =>
                  setFilters(prev => ({
                    ...prev,
                    sessionId: event.target.value.replace(/\D/g, ''),
                    page: 0,
                  }))
                }
              />
            </label>
          </>
        )}
        <SelectFilter
          label="Status"
          value={filters.status}
          options={COLLEGE_VISIBLE_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
        />
        {(filters.search || filters.departmentId || filters.exposureType || filters.sessionId || filters.status) && (
          <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
            Reset filters
          </button>
        )}
      </Filters>

      <Loading result={state}>
        <Table
          headers={[
            'Student',
            'Department',
            'Opportunity & industry',
            'Exposure type',
            'Score & grade',
            'Status',
            'Actions',
          ]}
          empty={
            apiUnavailable
              ? 'College assessment monitoring is currently unavailable on this backend.'
              : 'No assessments match these filters.'
          }
        >
          {!!records.length && records.map(item => (
            <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
              <td className="min-w-40">
                <p className="font-semibold text-[var(--text-primary)]">{item.studentName}</p>
                <p className="text-xs text-[var(--text-muted)]">{item.rollNumber ?? item.studentEmail}</p>
              </td>
              <td>{item.departmentName ?? 'Unassigned'}</td>
              <td className="min-w-44">
                <p className="font-medium">{item.opportunityTitle}</p>
                <p className="text-xs text-[var(--text-muted)]">{item.industryName ?? `Industry #${item.industryId}`}</p>
              </td>
              <td>{exposureTypeLabel(item.exposureType)}</td>
              <td>
                <p className="font-semibold tabular-nums">
                  {item.totalScore !== null ? `${item.totalScore}/${item.maxTotalScore}` : '—'}
                </p>
                {item.grade && <p className="text-xs text-[var(--text-muted)]">{humanize(item.grade)}</p>}
              </td>
              <td><Status value={item.status} /></td>
              <td>
                <button type="button" className={secondary} onClick={() => void openDetail(item)}>
                  {canReviewCollegeAssessment(item.status) ? 'Review' : 'Details'}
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
    </div>
  )
}
