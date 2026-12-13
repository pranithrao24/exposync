import type { ExposureType, FieldErrors } from './opportunity'

export const REVIEW_MODERATION_STATUSES = ['PUBLISHED', 'REPORTED', 'HIDDEN', 'REMOVED'] as const
export type ReviewModerationStatus = (typeof REVIEW_MODERATION_STATUSES)[number]

export const MAX_REVIEW_COMMENT_LENGTH = 1500
export const MAX_REVIEW_RESPONSE_LENGTH = 1000
export const MAX_MODERATION_REASON_LENGTH = 500

export type EligibleReviewTarget = {
  bookingParticipantId?: number
  bookingId: number
  bookingReference?: string | null
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  sessionId?: number | null
  sessionTitle?: string | null
  industryId: number
  industryName: string
  completedAt: string | null
  existingReviewId: number | null
}

export type ReviewRecord = {
  id: number
  bookingId: number
  bookingParticipantId?: number
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string
  collegeId: number | null
  collegeName: string | null
  departmentName: string | null
  reviewerDisplayName: string
  rating: number
  comment: string
  createdAt: string
  updatedAt: string | null
  industryResponse: string | null
  industryRespondedAt: string | null
  moderationStatus: ReviewModerationStatus
  moderationReason: string | null
  reportCount: number
  editableByStudent: boolean
}

export type ReviewRatingSummary = {
  averageRating: number | null
  totalReviews: number | null
  completeAggregate: boolean
  distribution?: Partial<Record<number, number>>
}

export type ReviewOverviewResponse = {
  page: ReviewPage<ReviewRecord>
  summary: ReviewRatingSummary
}

export type ReviewFilterParams = {
  search: string
  rating: string
  exposureType: ExposureType | ''
  moderationStatus: ReviewModerationStatus | ''
  departmentId: string
  opportunityId: string
  page: number
  size: number
}

export type ReviewFormValues = {
  bookingId: string
  bookingParticipantId?: string
  rating: string
  comment: string
}

export const DEFAULT_REVIEW_FORM: ReviewFormValues = {
  bookingId: '',
  bookingParticipantId: '',
  rating: '5',
  comment: '',
}

export type ReviewPage<T> = {
  items: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export type ReviewServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

export function isReviewEditableByStudent(
  review: Pick<ReviewRecord, 'editableByStudent' | 'moderationStatus'>,
): boolean {
  return (
    review.editableByStudent &&
    review.moderationStatus !== 'HIDDEN' &&
    review.moderationStatus !== 'REMOVED'
  )
}

export function canIndustryRespondOrReport(roles: readonly string[]): boolean {
  return roles.includes('INDUSTRY_ADMIN') || roles.includes('INDUSTRY_SUPERVISOR')
}

export function canModerateReviews(roles: readonly string[]): boolean {
  return roles.includes('PLATFORM_ADMIN')
}

export function validateReviewForm(values: ReviewFormValues): FieldErrors<ReviewFormValues> {
  const errors: FieldErrors<ReviewFormValues> = {}
  if (!values.bookingId.trim()) {
    errors.bookingId = 'Select an eligible completed exposure booking.'
  }
  const rating = Number(values.rating)
  if (!Number.isInteger(rating) || rating < 1 || rating > 5) {
    errors.rating = 'Select a rating between 1 and 5.'
  }
  const comment = values.comment.trim()
  if (comment.length < 10 || comment.length > MAX_REVIEW_COMMENT_LENGTH) {
    errors.comment = `Written feedback must be between 10 and ${MAX_REVIEW_COMMENT_LENGTH} characters.`
  }
  return errors
}

export function validateReviewResponse(response: string): string | null {
  const trimmed = response.trim()
  if (trimmed.length < 3) return 'Enter a response of at least 3 characters.'
  if (trimmed.length > MAX_REVIEW_RESPONSE_LENGTH) {
    return `Response must be ${MAX_REVIEW_RESPONSE_LENGTH} characters or fewer.`
  }
  return null
}

export function validateModerationReason(reason: string): string | null {
  const trimmed = reason.trim()
  if (trimmed.length < 5) return 'Enter a moderation reason of at least 5 characters.'
  if (trimmed.length > MAX_MODERATION_REASON_LENGTH) {
    return `Moderation reason must be ${MAX_MODERATION_REASON_LENGTH} characters or fewer.`
  }
  return null
}

export function validateReportReason(reason: string): string | null {
  const trimmed = reason.trim()
  if (trimmed.length < 5) return 'Enter a report reason of at least 5 characters.'
  if (trimmed.length > MAX_MODERATION_REASON_LENGTH) {
    return `Report reason must be ${MAX_MODERATION_REASON_LENGTH} characters or fewer.`
  }
  return null
}
