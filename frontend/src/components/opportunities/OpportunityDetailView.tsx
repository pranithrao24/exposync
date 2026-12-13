import { useEffect, useState } from 'react'
import { ArrowLeft, Building2, CalendarCheck, MapPin, ShieldAlert, ShieldCheck, Star, Users } from 'lucide-react'
import { Loading, Status, Table, button, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  createCollegeBookingDraft,
  getPublishedOpportunityDetails,
} from '../../services/opportunityService'
import { getIndustryRatingSummary, listOpportunityReviews } from '../../services/reviewService'
import { exposureTypeLabel } from '../../types/opportunity'
import type { Opportunity, OpportunityDetails, OpportunitySession, ServiceResult } from '../../types/opportunity'
import type { ReviewOverviewResponse, ReviewRatingSummary, ReviewServiceResult } from '../../types/review'

export default function OpportunityDetailView({
  audience,
  opportunity,
  onBack,
  onRequestParticipation,
  onCreateCollegeBooking,
}: {
  audience: 'student' | 'college'
  opportunity: Opportunity
  onBack: () => void
  onRequestParticipation?: (opportunity: Opportunity, session: OpportunitySession | null, sessions: OpportunitySession[]) => void
  onCreateCollegeBooking?: (opportunity: Opportunity, session: OpportunitySession | null, sessions: OpportunitySession[]) => void
}) {
  const [result, setResult] = useState<ServiceResult<OpportunityDetails> | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)
  const [actionMessage, setActionMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const [reviewsState, setReviewsState] = useState<{
    reviews: ReviewServiceResult<ReviewOverviewResponse> | null
    industrySummary: ReviewServiceResult<ReviewRatingSummary> | null
  }>({ reviews: null, industrySummary: null })

  useEffect(() => {
    let active = true
    Promise.all([
      listOpportunityReviews(opportunity.id, 0, 5).catch(() => null),
      getIndustryRatingSummary(opportunity.industryId).catch(() => null),
    ]).then(([reviews, industrySummary]) => {
      if (!active) return
      setReviewsState({ reviews, industrySummary })
    })
    return () => {
      active = false
    }
  }, [opportunity.id, opportunity.industryId])

  useEffect(() => {
    let active = true
    getPublishedOpportunityDetails(audience, opportunity.id)
      .then(response => {
        if (!active) return
        setResult(response)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => {
      active = false
    }
  }, [audience, opportunity.id, retryCount])

  const details = result?.status === 'available' ? result.data : null
  const item = details?.opportunity ?? opportunity
  const sessions = details?.sessions ?? []
  const collegeBookingReady = audience === 'college' && Boolean(onCreateCollegeBooking)
  const collegeBookingDisabled = result?.status !== 'available' || busy
  const studentRequestReady = audience === 'student' && Boolean(onRequestParticipation)

  async function handleAction(session: OpportunitySession | null) {
    if (audience === 'student') {
      if (onRequestParticipation) {
        onRequestParticipation(item, session, sessions)
      }
      return
    }
    if (onCreateCollegeBooking) {
      onCreateCollegeBooking(item, session, sessions)
      return
    }
    setBusy(true)
    setActionMessage('')
    try {
      const response = await createCollegeBookingDraft(item.id, session?.id ?? null)
      if (response.status === 'unavailable') {
        setActionMessage(response.reason)
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-6">
      <button type="button" className={secondary} onClick={onBack}>
        <ArrowLeft size={16} aria-hidden="true" />
        Back to opportunities
      </button>

      {result?.status === 'unavailable' && (
        <div
          role="status"
          className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950"
        >
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>{result.reason}</p>
        </div>
      )}

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="min-w-0 max-w-3xl">
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                {exposureTypeLabel(item.exposureType)}
              </span>
              <Status value={item.status} />
            </div>
            <h2 className="mt-3 text-2xl font-bold text-slate-900">{item.title}</h2>
            <p className="mt-1 flex items-center gap-1.5 text-sm font-medium text-slate-700">
              <Building2 size={16} className="text-slate-500" aria-hidden="true" />
              <span>{item.industryName?.trim() || `Industry #${item.industryId}`}</span>
            </p>
          </div>

          <div className="rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-sm">
            <p className="text-xs font-medium text-slate-500">Program fee</p>
            <p className="mt-1 text-lg font-bold text-slate-900">
              {item.pricingType === 'FREE' ? 'Free' : `${item.currency} ${item.basePrice}`}
            </p>
          </div>
        </div>

        <p className="mt-4 text-sm leading-relaxed text-slate-700">{item.description}</p>

        <dl className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-3">
          <div>
            <dt className="text-slate-500">Delivery mode</dt>
            <dd className="mt-1 font-medium">{humanize(item.deliveryMode)}</dd>
          </div>
          <div>
            <dt className="flex items-center gap-1 text-slate-500">
              <MapPin size={14} aria-hidden="true" /> Location
            </dt>
            <dd className="mt-1 font-medium">
              {item.location?.trim() || (item.deliveryMode === 'REMOTE' ? 'Remote' : 'Unspecified')}
            </dd>
          </div>
          <div>
            <dt className="text-slate-500">Scheduled sessions</dt>
            <dd className="mt-1 font-medium">
              {(item.availableSessionsCount ?? item.sessionCount).toLocaleString()}
            </dd>
          </div>
        </dl>

        <div className="mt-5 flex flex-wrap items-center gap-3 border-t border-slate-100 pt-4">
          <button
            type="button"
            className={button}
            disabled={audience === 'student' ? !studentRequestReady : (!collegeBookingReady && collegeBookingDisabled)}
            onClick={() => void handleAction(null)}
          >
            <CalendarCheck size={16} aria-hidden="true" />
            {audience === 'student' ? 'Request participation' : 'Create college booking'}
          </button>
          <span className="text-xs text-slate-600">
            {audience === 'student'
              ? 'Opens the participation request form (submission awaits the Participation Request API).'
              : collegeBookingReady
                ? 'Opens the college booking form (submission awaits the College Booking API).'
                : 'College bookings are disabled until the College Booking API is available.'}
          </span>
        </div>
        {actionMessage && <p role="status" className="mt-3 text-sm text-amber-900">{actionMessage}</p>}
      </section>

      <div className="grid gap-6 lg:grid-cols-2">
        <section className={panel + ' p-6'}>
          <h3 className="flex items-center gap-2 text-lg font-semibold">
            <Users size={18} className="text-teal-800" aria-hidden="true" />
            Eligibility requirements
          </h3>
          <p className="mt-3 whitespace-pre-line text-sm leading-relaxed text-slate-700">
            {item.eligibilityCriteria?.trim() || 'No specific department or prerequisite restrictions listed.'}
          </p>
        </section>

        <section className={panel + ' p-6'}>
          <h3 className="flex items-center gap-2 text-lg font-semibold">
            <ShieldCheck size={18} className="text-teal-800" aria-hidden="true" />
            Safety instructions
          </h3>
          <p className="mt-3 whitespace-pre-line text-sm leading-relaxed text-slate-700">
            {item.safetyNotes?.trim() || 'Follow standard host industry workplace safety instructions and PPE rules.'}
          </p>
        </section>
      </div>

      <section className="space-y-3">
        <h3 className="text-lg font-semibold">Scheduled sessions</h3>
        <Loading
          result={{
            data: result,
            failed,
            retry: () => {
              setResult(undefined)
              setFailed(false)
              setRetryCount(count => count + 1)
            },
          }}
        >
          <Table
            headers={['Session', 'Start', 'End', 'Capacity', 'Remaining', 'Pricing', 'State', 'Action']}
            empty="No scheduled sessions are available for this opportunity yet."
          >
            {!!sessions.length && sessions.map(session => {
              const remaining = Math.max(0, session.capacity - session.bookedCount)
              return (
                <tr key={session.id}>
                  <td className="font-medium">{session.title}</td>
                  <td className="whitespace-nowrap">{dateTime(session.startAt)}</td>
                  <td className="whitespace-nowrap">{dateTime(session.endAt)}</td>
                  <td>{session.bookedCount}/{session.capacity}</td>
                  <td>{remaining}</td>
                  <td>{session.pricingType === 'FREE' ? 'Free' : `${session.currency} ${session.price}`}</td>
                  <td><Status value={session.state} /></td>
                  <td>
                    <button
                      type="button"
                      className={secondary}
                      disabled={
                        (audience === 'student'
                          ? !studentRequestReady
                          : (!collegeBookingReady && collegeBookingDisabled))
                        || remaining === 0
                        || session.state !== 'OPEN'
                      }
                      onClick={() => void handleAction(session)}
                    >
                      {audience === 'student' ? 'Request seat' : 'Book session'}
                    </button>
                  </td>
                </tr>
              )
            })}
          </Table>
        </Loading>
      </section>

      {reviewsState.reviews?.status === 'available' && (
        <section className={panel + ' space-y-4 p-6'}>
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h3 className="flex items-center gap-2 text-lg font-semibold">
                <Star size={18} className="text-amber-600" aria-hidden="true" />
                Verified participant reviews
              </h3>
              <p className="text-xs text-slate-600">
                Feedback from verified participants who completed this exposure.
              </p>
            </div>
            <div className="flex flex-wrap gap-4 text-xs text-slate-700">
              <span>
                Opportunity rating:{' '}
                <strong>
                  {reviewsState.reviews.data.summary.averageRating !== null
                    ? `${reviewsState.reviews.data.summary.averageRating.toFixed(2)} / 5`
                    : 'No ratings yet'}
                </strong>{' '}
                ({reviewsState.reviews.data.summary.totalReviews ?? 0})
              </span>
              {reviewsState.industrySummary?.status === 'available' && (
                <span>
                  Partner industry overall:{' '}
                  <strong>
                    {reviewsState.industrySummary.data.averageRating !== null
                      ? `${reviewsState.industrySummary.data.averageRating.toFixed(2)} / 5`
                      : 'No ratings yet'}
                  </strong>{' '}
                  ({reviewsState.industrySummary.data.totalReviews ?? 0})
                </span>
              )}
            </div>
          </div>

          {reviewsState.reviews.data.page.items.length > 0 ? (
            <ul className="space-y-3">
              {reviewsState.reviews.data.page.items.map(review => (
                <li key={review.id} className="rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="font-semibold text-slate-900">
                      {review.reviewerDisplayName} · {review.rating}/5
                    </span>
                    <span className="text-xs text-slate-500">{dateTime(review.createdAt)}</span>
                  </div>
                  <p className="mt-1 whitespace-pre-line text-slate-700">{review.comment}</p>
                  {review.industryResponse && (
                    <div className="mt-2 rounded border border-slate-200 bg-white p-2.5 text-xs text-slate-700">
                      <span className="font-semibold text-slate-900">Industry response: </span>
                      {review.industryResponse}
                    </div>
                  )}
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-sm text-slate-600">No published reviews for this opportunity yet.</p>
          )}
        </section>
      )}
    </div>
  )
}
