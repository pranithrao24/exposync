import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ShieldAlert, Star } from 'lucide-react'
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
import { fetchCollegeDepartmentsForRequests } from '../../services/requestService'
import {
  listEligibleReviewTargets,
  listReviewsByRole,
  moderateReportedReview,
  reportIndustryReview,
  respondToIndustryReview,
  submitStudentReview,
  updateStudentReview,
} from '../../services/reviewService'
import { formatApiError } from '../../services/serviceHelpers'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { CollegeDepartmentOption } from '../../types/request'
import {
  DEFAULT_REVIEW_FORM,
  MAX_REVIEW_COMMENT_LENGTH,
  MAX_REVIEW_RESPONSE_LENGTH,
  REVIEW_MODERATION_STATUSES,
  isReviewEditableByStudent,
  validateReviewForm,
  validateReviewResponse,
} from '../../types/review'
import type {
  EligibleReviewTarget,
  ReviewFilterParams,
  ReviewFormValues,
  ReviewPage,
  ReviewRatingSummary,
  ReviewRecord,
  ReviewServiceResult,
} from '../../types/review'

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

function useReviewPanelData(
  roleMode: 'student' | 'college' | 'industry' | 'admin',
  filters: ReviewFilterParams,
  collegeAdmin: boolean,
  revision: number,
) {
  const [data, setData] = useState<{
    reviews: ReviewServiceResult<{ page: ReviewPage<ReviewRecord>; summary: ReviewRatingSummary }>
    eligible: ReviewServiceResult<EligibleReviewTarget[]> | null
    departments: CollegeDepartmentOption[]
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listReviewsByRole(roleMode, filters),
      roleMode === 'student' ? listEligibleReviewTargets() : Promise.resolve(null),
      roleMode === 'college' && collegeAdmin
        ? fetchCollegeDepartmentsForRequests().catch(() => [] as CollegeDepartmentOption[])
        : Promise.resolve([] as CollegeDepartmentOption[]),
    ])
      .then(([reviews, eligible, departments]) => {
        if (!active) return
        setData({ reviews, eligible, departments })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [roleMode, filters, collegeAdmin, revision, retryCount])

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

export default function ReviewPanel({
  roleMode,
  canRespond = false,
  canModerate = false,
  collegeAdmin = false,
}: {
  roleMode: 'student' | 'college' | 'industry' | 'admin'
  canRespond?: boolean
  canModerate?: boolean
  collegeAdmin?: boolean
}) {
  const [filters, setFilters] = useState<ReviewFilterParams>({
    search: '',
    rating: '',
    exposureType: '',
    moderationStatus: roleMode === 'admin' ? 'REPORTED' : '',
    departmentId: '',
    opportunityId: '',
    page: 0,
    size: 10,
  })
  const [revision, setRevision] = useState(0)
  const [formValues, setFormValues] = useState<ReviewFormValues>(DEFAULT_REVIEW_FORM)
  const [editingReviewId, setEditingReviewId] = useState<number | null>(null)
  const [touched, setTouched] = useState<Record<string, boolean>>({})
  const [showErrors, setShowErrors] = useState(false)
  const [busy, setBusy] = useState(false)
  const [actionMessage, setActionMessage] = useState('')

  const [respondingId, setRespondingId] = useState<number | null>(null)
  const [responseText, setResponseText] = useState('')
  const [responseTouched, setResponseTouched] = useState(false)

  const [moderationAction, setModerationAction] = useState<Action | null>(null)
  const submitLockRef = useRef(false)

  const resource = useReviewPanelData(roleMode, filters, collegeAdmin, revision)
  const reviewsResult = resource.data?.reviews
  const eligibleResult = resource.data?.eligible
  const apiUnavailable = reviewsResult?.status !== 'available'

  const formErrors = validateReviewForm(formValues)
  const responseError = validateReviewResponse(responseText)

  async function handleStudentSubmit(event: FormEvent) {
    event.preventDefault()
    setShowErrors(true)
    if (Object.keys(formErrors).length > 0 || apiUnavailable || submitLockRef.current) return
    submitLockRef.current = true
    setBusy(true)
    setActionMessage('')
    try {
      const response = editingReviewId !== null
        ? await updateStudentReview(editingReviewId, {
          rating: formValues.rating,
          comment: formValues.comment,
        })
        : await submitStudentReview(formValues)
      if (response.status === 'unavailable') {
        setActionMessage(response.reason)
      } else {
        setFormValues(DEFAULT_REVIEW_FORM)
        setEditingReviewId(null)
        setTouched({})
        setShowErrors(false)
        setRevision(value => value + 1)
        setActionMessage('Exposure feedback saved.')
      }
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Could not save review. Verify completion eligibility and try again.'))
    } finally {
      submitLockRef.current = false
      setBusy(false)
    }
  }

  async function handleIndustryResponse(event: FormEvent, reviewId: number) {
    event.preventDefault()
    setResponseTouched(true)
    if (responseError || apiUnavailable || submitLockRef.current) return
    submitLockRef.current = true
    setBusy(true)
    setActionMessage('')
    try {
      const response = await respondToIndustryReview(reviewId, responseText.trim())
      if (response.status === 'unavailable') {
        setActionMessage(response.reason)
      } else {
        setRespondingId(null)
        setResponseText('')
        setResponseTouched(false)
        setRevision(value => value + 1)
        setActionMessage('Industry response saved.')
      }
    } catch (failure) {
      setActionMessage(formatApiError(failure, 'Could not save industry response.'))
    } finally {
      submitLockRef.current = false
      setBusy(false)
    }
  }

  function startIndustryReport(review: ReviewRecord) {
    if (!canRespond) return
    setModerationAction({
      title: `Report review #${review.id}`,
      description: `Flag review for ${review.opportunityTitle} for Platform Administrator review. Enter a reason (5–500 characters).`,
      run: async reason => {
        const result = await reportIndustryReview(review.id, reason)
        if (result.status === 'unavailable') {
          setActionMessage(result.reason)
        } else {
          setActionMessage('Review flagged for Platform Administrator moderation.')
        }
      },
    })
  }

  function startModeration(review: ReviewRecord, decision: 'PUBLISH' | 'HIDE' | 'REMOVE') {
    if (!canModerate) return
    setModerationAction({
      title: `${decision === 'PUBLISH' ? 'Approve & keep' : decision === 'HIDE' ? 'Hide' : 'Remove'} review #${review.id}`,
      description: `Review for ${review.opportunityTitle} (${review.industryName}). Enter a moderation audit reason.`,
      run: async reason => {
        const result = await moderateReportedReview(review.id, decision, reason)
        if (result.status === 'unavailable') {
          setActionMessage(result.reason)
        } else {
          setActionMessage(`Review moderation updated (${decision}).`)
        }
      },
    })
  }

  const summary = reviewsResult?.status === 'available' ? reviewsResult.data.summary : null
  const reviewPage = reviewsResult?.status === 'available' ? reviewsResult.data.page : null
  const eligibleTargets = eligibleResult?.status === 'available' ? eligibleResult.data : []

  return (
    <div className="space-y-6">
      {roleMode === 'college' && (
        <div role="status" className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-primary)]">
          College Administrators and Faculty Coordinators monitor verified student exposure feedback in read-only mode.
        </div>
      )}

      {actionMessage && <PendingNotice message={actionMessage} />}

      <Loading result={resource}>
        <div className="space-y-6">
          {apiUnavailable && (
            <PendingNotice
              message={
                reviewsResult?.status === 'unavailable'
                  ? reviewsResult.reason
                  : 'Review and rating endpoints are pending Developer 1 implementation.'
              }
            />
          )}

          {(roleMode === 'industry' || roleMode === 'college') && (
            <section className={panel + ' p-5'}>
              <div className="grid gap-4 sm:grid-cols-3">
                <div>
                  <p className="text-xs font-medium text-[var(--text-muted)]">Authoritative average rating</p>
                  <p className="mt-1 flex items-center gap-1.5 text-2xl font-bold text-[var(--text-primary)]">
                    <Star size={18} className="text-amber-500" aria-hidden="true" />
                    {summary?.completeAggregate && summary.averageRating !== null
                      ? `${summary.averageRating.toFixed(1)} / 5`
                      : '—'}
                  </p>
                </div>
                <div>
                  <p className="text-xs font-medium text-[var(--text-muted)]">Total verified reviews</p>
                  <p className="mt-1 text-2xl font-bold text-[var(--text-primary)]">
                    {summary?.totalReviews !== null && summary?.totalReviews !== undefined
                      ? summary.totalReviews
                      : '—'}
                  </p>
                </div>
                <div className="flex items-center text-xs text-[var(--text-muted)]">
                  {summary?.completeAggregate
                    ? 'Computed from published backend review records.'
                    : 'Aggregate ratings are withheld until complete backend review data is available.'}
                </div>
              </div>
            </section>
          )}

          {roleMode === 'student' && (
            <section className={panel + ' space-y-4 p-6'}>
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div>
                  <h2 className="text-lg font-semibold text-[var(--text-primary)]">
                    {editingReviewId !== null ? 'Edit your feedback' : 'Submit feedback for a completed exposure'}
                  </h2>
                  <p className="mt-1 text-sm text-[var(--text-muted)]">
                    Reviews are limited to verified participants of completed exposures (one review per booking unless backend rules allow edits).
                  </p>
                </div>
                {editingReviewId !== null && (
                  <button
                    type="button"
                    className={secondary + ' text-xs'}
                    onClick={() => {
                      setEditingReviewId(null)
                      setFormValues(DEFAULT_REVIEW_FORM)
                    }}
                  >
                    Cancel edit
                  </button>
                )}
              </div>

              <form noValidate onSubmit={event => void handleStudentSubmit(event)} className="grid gap-4 sm:grid-cols-2">
                <label className="block text-sm">
                  <span className="mb-1 block font-medium text-[var(--text-primary)]">Completed exposure *</span>
                  <select
                    value={formValues.bookingId}
                    onChange={event => {
                      const bookingId = event.target.value
                      const chosen = eligibleTargets.find(item => String(item.bookingId) === bookingId)
                      setFormValues(current => ({
                        ...current,
                        bookingId,
                        bookingParticipantId: chosen?.bookingParticipantId
                          ? String(chosen.bookingParticipantId)
                          : '',
                      }))
                    }}
                    onBlur={() => setTouched(current => ({ ...current, bookingId: true }))}
                    disabled={apiUnavailable || editingReviewId !== null}
                    className={field}
                  >
                    <option value="">
                      {eligibleTargets.length > 0 ? 'Select completed opportunity' : 'No eligible completed bookings loaded'}
                    </option>
                    {eligibleTargets.map(target => (
                      <option
                        key={target.bookingId}
                        value={String(target.bookingId)}
                        disabled={target.existingReviewId !== null && editingReviewId === null}
                      >
                        {target.opportunityTitle} ({target.industryName}
                        {target.existingReviewId ? ' · Already reviewed' : ''})
                      </option>
                    ))}
                  </select>
                  {(touched.bookingId || showErrors) && formErrors.bookingId && (
                    <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.bookingId}</span>
                  )}
                </label>

                <label className="block text-sm">
                  <span className="mb-1 block font-medium text-[var(--text-primary)]">Rating (1–5) *</span>
                  <select
                    value={formValues.rating}
                    onChange={event => setFormValues(current => ({ ...current, rating: event.target.value }))}
                    onBlur={() => setTouched(current => ({ ...current, rating: true }))}
                    className={field}
                  >
                    <option value="5">5 — Excellent</option>
                    <option value="4">4 — Good</option>
                    <option value="3">3 — Satisfactory</option>
                    <option value="2">2 — Needs improvement</option>
                    <option value="1">1 — Poor</option>
                  </select>
                  {(touched.rating || showErrors) && formErrors.rating && (
                    <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.rating}</span>
                  )}
                </label>

                <label className="block text-sm sm:col-span-2">
                  <span className="mb-1 flex items-center justify-between font-medium text-[var(--text-primary)]">
                    <span>Written feedback *</span>
                    <span className="text-xs font-normal text-[var(--text-muted)]">
                      {formValues.comment.length} / {MAX_REVIEW_COMMENT_LENGTH}
                    </span>
                  </span>
                  <textarea
                    rows={3}
                    maxLength={MAX_REVIEW_COMMENT_LENGTH}
                    value={formValues.comment}
                    onChange={event => setFormValues(current => ({ ...current, comment: event.target.value }))}
                    onBlur={() => setTouched(current => ({ ...current, comment: true }))}
                    placeholder="Share practical learning takeaways, supervision quality and facility readiness"
                    className={field}
                  />
                  {(touched.comment || showErrors) && formErrors.comment && (
                    <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.comment}</span>
                  )}
                </label>

                <div className="sm:col-span-2">
                  <button type="submit" disabled={apiUnavailable || busy} className={button}>
                    {apiUnavailable
                      ? 'Submit unavailable (pending API)'
                      : busy
                        ? 'Saving…'
                        : editingReviewId !== null
                          ? 'Update review'
                          : 'Submit review'}
                  </button>
                </div>
              </form>
            </section>
          )}

          <section className={panel + ' space-y-5 p-6'}>
            <div className="flex flex-wrap items-center justify-between gap-3">
              <h2 className="text-lg font-semibold text-[var(--text-primary)]">
                {roleMode === 'student'
                  ? 'Your review history'
                  : roleMode === 'industry'
                    ? 'Received feedback'
                    : roleMode === 'college'
                      ? 'Student exposure feedback'
                      : 'Reported review queue'}
              </h2>
            </div>

            <Filters onSearch={search => setFilters(current => ({ ...current, search, page: 0 }))}>
              {roleMode === 'college' && resource.data && resource.data.departments.length > 0 && (
                <label className="text-sm font-medium">
                  Department
                  <select
                    aria-label="Department"
                    className={field + ' mt-1'}
                    value={filters.departmentId}
                    onChange={event =>
                      setFilters(current => ({ ...current, departmentId: event.target.value, page: 0 }))
                    }
                  >
                    <option value="">All</option>
                    {resource.data.departments.map(dept => (
                      <option key={dept.id} value={String(dept.id)}>
                        {dept.name}
                      </option>
                    ))}
                  </select>
                </label>
              )}
              <SelectFilter
                label="Exposure type"
                value={filters.exposureType}
                onChange={value =>
                  setFilters(current => ({
                    ...current,
                    exposureType: value as ReviewFilterParams['exposureType'],
                    page: 0,
                  }))
                }
                options={EXPOSURE_TYPES.map(item => item.value)}
              />
              <SelectFilter
                label="Rating"
                value={filters.rating}
                onChange={value => setFilters(current => ({ ...current, rating: value, page: 0 }))}
                options={['5', '4', '3', '2', '1']}
              />
              {roleMode === 'admin' && (
                <SelectFilter
                  label="Moderation state"
                  value={filters.moderationStatus}
                  onChange={value =>
                    setFilters(current => ({
                      ...current,
                      moderationStatus: value as ReviewFilterParams['moderationStatus'],
                      page: 0,
                    }))
                  }
                  options={[...REVIEW_MODERATION_STATUSES]}
                />
              )}
            </Filters>

            {reviewPage ? (
              <>
                <Table
                  headers={[
                    'Opportunity & industry',
                    'Reviewer',
                    'Rating',
                    'Feedback & response',
                    'Date & status',
                    'Actions',
                  ]}
                  empty="No reviews match the selected filters."
                >
                  {reviewPage.items.length > 0
                    ? reviewPage.items.map(item => (
                      <tr key={item.id}>
                        <td>
                          <p className="font-semibold text-[var(--text-primary)]">{item.opportunityTitle}</p>
                          <p className="text-xs text-[var(--text-muted)]">
                            {item.industryName} · {exposureTypeLabel(item.exposureType)}
                          </p>
                        </td>
                        <td>
                          <p className="font-medium text-[var(--text-primary)]">{item.reviewerDisplayName}</p>
                          <p className="text-xs text-[var(--text-muted)]">{item.departmentName ?? item.collegeName ?? '—'}</p>
                        </td>
                        <td className="whitespace-nowrap font-semibold text-[var(--text-primary)]">{item.rating} / 5</td>
                        <td className="max-w-md space-y-2 text-xs text-[var(--text-secondary)]">
                          <p>{item.comment}</p>
                          {item.industryResponse && (
                            <p className="rounded bg-[var(--bg-surface-secondary)] p-2 text-[var(--text-primary)]">
                              <strong>Industry reply:</strong> {item.industryResponse}
                            </p>
                          )}
                          {respondingId === item.id && (
                            <form onSubmit={event => void handleIndustryResponse(event, item.id)} className="space-y-2 pt-1">
                              <textarea
                                rows={2}
                                maxLength={MAX_REVIEW_RESPONSE_LENGTH}
                                value={responseText}
                                onChange={event => setResponseText(event.target.value)}
                                onBlur={() => setResponseTouched(true)}
                                placeholder="Write official industry response"
                                className={field}
                              />
                              {responseTouched && responseError && (
                                <span className="block text-[var(--status-error-text)]">{responseError}</span>
                              )}
                              <div className="flex gap-2">
                                <button type="submit" disabled={apiUnavailable || busy} className={button + ' text-xs'}>
                                  Save response
                                </button>
                                <button type="button" className={secondary + ' text-xs'} onClick={() => setRespondingId(null)}>
                                  Cancel
                                </button>
                              </div>
                            </form>
                          )}
                        </td>
                        <td>
                          <p className="text-xs text-[var(--text-muted)]">{dateTime(item.createdAt)}</p>
                          <div className="mt-1">
                            <Status
                              value={
                                item.moderationStatus === 'PUBLISHED'
                                  ? 'VERIFIED'
                                  : item.moderationStatus === 'REMOVED'
                                    ? 'REJECTED'
                                    : 'PENDING'
                              }
                            />
                          </div>
                        </td>
                        <td>
                          <div className="flex flex-wrap gap-2">
                            {roleMode === 'student' && isReviewEditableByStudent(item) && (
                              <button
                                type="button"
                                className={secondary + ' text-xs'}
                                disabled={apiUnavailable}
                                onClick={() => {
                                  setEditingReviewId(item.id)
                                  setFormValues({
                                    bookingId: String(item.bookingId),
                                    bookingParticipantId: item.bookingParticipantId
                                      ? String(item.bookingParticipantId)
                                      : '',
                                    rating: String(item.rating),
                                    comment: item.comment,
                                  })
                                }}
                              >
                                Edit
                              </button>
                            )}
                            {roleMode === 'industry' && canRespond && (
                              <>
                                <button
                                  type="button"
                                  className={secondary + ' text-xs'}
                                  disabled={apiUnavailable}
                                  onClick={() => {
                                    setRespondingId(item.id)
                                    setResponseText(item.industryResponse ?? '')
                                    setResponseTouched(false)
                                  }}
                                >
                                  {item.industryResponse ? 'Edit response' : 'Respond'}
                                </button>
                                <button
                                  type="button"
                                  className={secondary + ' text-xs'}
                                  disabled={apiUnavailable}
                                  onClick={() => startIndustryReport(item)}
                                >
                                  Report
                                </button>
                              </>
                            )}
                            {roleMode === 'admin' && canModerate && (
                              <>
                                <button
                                  type="button"
                                  className={secondary + ' text-xs'}
                                  disabled={apiUnavailable}
                                  onClick={() => startModeration(item, 'PUBLISH')}
                                >
                                  Keep
                                </button>
                                <button
                                  type="button"
                                  className={secondary + ' text-xs'}
                                  disabled={apiUnavailable}
                                  onClick={() => startModeration(item, 'HIDE')}
                                >
                                  Hide
                                </button>
                              </>
                            )}
                          </div>
                        </td>
                      </tr>
                    ))
                    : null}
                </Table>
                <Pagination
                  data={{
                    items: reviewPage.items,
                    page: reviewPage.page,
                    size: reviewPage.size,
                    total: reviewPage.totalElements,
                  }}
                  onPage={page => setFilters(current => ({ ...current, page }))}
                />
              </>
            ) : (
              <div className="rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-8 text-center text-sm text-[var(--text-muted)]">
                Review records will load once Developer 1 completes the review and rating endpoints.
              </div>
            )}
          </section>
        </div>
      </Loading>

      {moderationAction && (
        <ActionDialog
          action={moderationAction}
          close={() => setModerationAction(null)}
          completed={() => {
            setModerationAction(null)
            setRevision(value => value + 1)
          }}
        />
      )}
    </div>
  )
}
