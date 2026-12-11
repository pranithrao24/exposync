import type {
  EligibleReviewTarget,
  ReviewFilterParams,
  ReviewFormValues,
  ReviewPage,
  ReviewRatingSummary,
  ReviewRecord,
  ReviewServiceResult,
} from '../types/review'

const PENDING_REVIEW_API =
  'Review and rating endpoints are pending from Developer 1. Submission, editing, industry responses and moderation remain disabled until backend endpoints are available.'

export async function listEligibleReviewTargets(): Promise<
  ReviewServiceResult<EligibleReviewTarget[]>
> {
  return { status: 'unavailable', reason: PENDING_REVIEW_API }
}

export async function listReviewsByRole(
  roleMode: 'student' | 'college' | 'industry' | 'admin',
  filters: ReviewFilterParams,
): Promise<
  ReviewServiceResult<{
    page: ReviewPage<ReviewRecord>
    summary: ReviewRatingSummary
  }>
> {
  void roleMode
  void filters
  return { status: 'unavailable', reason: PENDING_REVIEW_API }
}

export async function submitStudentReview(
  values: ReviewFormValues,
): Promise<ReviewServiceResult<ReviewRecord>> {
  void values
  return { status: 'unavailable', reason: PENDING_REVIEW_API }
}

export async function updateStudentReview(
  reviewId: number,
  values: Pick<ReviewFormValues, 'rating' | 'comment'>,
): Promise<ReviewServiceResult<ReviewRecord>> {
  void reviewId
  void values
  return { status: 'unavailable', reason: PENDING_REVIEW_API }
}

export async function respondToIndustryReview(
  reviewId: number,
  responseText: string,
): Promise<ReviewServiceResult<ReviewRecord>> {
  void reviewId
  void responseText
  return { status: 'unavailable', reason: PENDING_REVIEW_API }
}

export async function moderateReportedReview(
  reviewId: number,
  decision: 'PUBLISH' | 'HIDE' | 'REMOVE',
  reason: string,
): Promise<ReviewServiceResult<ReviewRecord>> {
  void reviewId
  void decision
  void reason
  return { status: 'unavailable', reason: PENDING_REVIEW_API }
}
