import axios from 'axios'
import { authorized } from '../context/authSession'
import type {
  EligibleReviewTarget,
  ReviewFilterParams,
  ReviewFormValues,
  ReviewOverviewResponse,
  ReviewRatingSummary,
  ReviewRecord,
  ReviewServiceResult,
} from '../types/review'
import { buildApiQuery } from './serviceHelpers'

function isMissingReviewEndpoint(failure: unknown): boolean {
  if (!axios.isAxiosError(failure)) return false
  const status = failure.response?.status
  if (status === 501) return true
  if (status !== 404) return false
  const data = failure.response?.data as { message?: unknown } | undefined
  if (typeof data?.message === 'string' && data.message.startsWith('No static resource')) {
    return true
  }
  return false
}

export async function listEligibleReviewTargets(): Promise<
  ReviewServiceResult<EligibleReviewTarget[]>
> {
  try {
    const data = await authorized<EligibleReviewTarget[]>('get', '/student/reviews/eligible')
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingReviewEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Eligible review targets endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listReviewsByRole(
  roleMode: 'student' | 'college' | 'industry' | 'admin',
  filters: ReviewFilterParams,
): Promise<ReviewServiceResult<ReviewOverviewResponse>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    rating: filters.rating,
    exposureType: filters.exposureType,
    moderationStatus: filters.moderationStatus,
    departmentId:
      roleMode === 'college' && filters.departmentId ? Number(filters.departmentId) : undefined,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<ReviewOverviewResponse>('get', `/${roleMode}/reviews${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingReviewEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Reviews directory endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function submitStudentReview(
  values: ReviewFormValues,
): Promise<ReviewServiceResult<ReviewRecord>> {
  try {
    const body: {
      bookingId: number
      bookingParticipantId?: number
      rating: number
      comment: string
    } = {
      bookingId: Number(values.bookingId),
      rating: Number(values.rating),
      comment: values.comment.trim(),
    }
    if (values.bookingParticipantId && Number(values.bookingParticipantId) > 0) {
      body.bookingParticipantId = Number(values.bookingParticipantId)
    }
    const data = await authorized<ReviewRecord>('post', '/student/reviews', body)
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingReviewEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Student review submission endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function updateStudentReview(
  reviewId: number,
  values: Pick<ReviewFormValues, 'rating' | 'comment'>,
): Promise<ReviewServiceResult<ReviewRecord>> {
  try {
    const data = await authorized<ReviewRecord>('put', `/student/reviews/${reviewId}`, {
      rating: Number(values.rating),
      comment: values.comment.trim(),
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingReviewEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Student review update endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function respondToIndustryReview(
  reviewId: number,
  responseText: string,
): Promise<ReviewServiceResult<ReviewRecord>> {
  try {
    const data = await authorized<ReviewRecord>(
      'post',
      `/industry/reviews/${reviewId}/response`,
      { responseText: responseText.trim() },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingReviewEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Industry review response endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function reportIndustryReview(
  reviewId: number,
  reason: string,
): Promise<ReviewServiceResult<ReviewRecord>> {
  try {
    const data = await authorized<ReviewRecord>(
      'post',
      `/industry/reviews/${reviewId}/report`,
      { reason: reason.trim() },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingReviewEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Industry review report endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function moderateReportedReview(
  reviewId: number,
  decision: 'PUBLISH' | 'HIDE' | 'REMOVE',
  reason: string,
): Promise<ReviewServiceResult<ReviewRecord>> {
  try {
    const data = await authorized<ReviewRecord>('post', `/admin/reviews/${reviewId}/moderate`, {
      decision,
      reason: reason.trim(),
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingReviewEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Review moderation endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listOpportunityReviews(
  opportunityId: number,
  page = 0,
  size = 5,
): Promise<ReviewServiceResult<ReviewOverviewResponse>> {
  const query = buildApiQuery({ page, size })
  try {
    const data = await authorized<ReviewOverviewResponse>(
      'get',
      `/opportunities/${opportunityId}/reviews${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingReviewEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Opportunity reviews endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getIndustryRatingSummary(
  industryId: number,
): Promise<ReviewServiceResult<ReviewRatingSummary>> {
  try {
    const data = await authorized<ReviewRatingSummary>(
      'get',
      `/industries/${industryId}/rating-summary`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingReviewEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Industry rating summary endpoint is not available yet.' }
    }
    throw failure
  }
}
