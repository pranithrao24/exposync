import { EXPOSURE_TYPES } from './opportunity'
import type { ExposureType, FieldErrors } from './opportunity'
import { isEndAfterStart, isValidDateTimeInput } from '../utils/dateTimeInput'

export type RequestServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

/**
 * Provisional statuses aligned with ExpoSync DATABASE_ARCHITECTURE.md.
 * Final enum names must match Developer 1's backend DTO contracts once implemented.
 */
export type ParticipationRequestStatus =
  | 'SUBMITTED'
  | 'UNDER_REVIEW'
  | 'NOMINATED'
  | 'APPROVED'
  | 'REJECTED'
  | 'WITHDRAWN'

export type CustomRequestStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'UNDER_REVIEW'
  | 'APPROVED'
  | 'REJECTED'
  | 'SCHEDULED'
  | 'WITHDRAWN'
  | 'CANCELLED'

export type ParticipationDecisionAction = 'UNDER_REVIEW' | 'NOMINATE' | 'APPROVE' | 'REJECT'

export type RequestDecisionAction = 'APPROVE' | 'REJECT'

export type CustomRequestDecisionAction = 'UNDER_REVIEW' | 'APPROVE' | 'REJECT'

export type CollegeScheduleResponseAction = 'ACCEPT' | 'DECLINE'

export type CollegeScheduleResponseState = 'PENDING' | 'ACCEPTED' | 'DECLINED'

export type CustomRequestHistoryEntry = {
  id: number
  actorId: number
  actorName: string
  fromStatus: string | null
  toStatus: string
  eventType: string
  remarks: string | null
  occurredAt: string
}

export type ParticipationRequest = {
  id: number
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string | null
  sessionId: number | null
  sessionTitle: string | null
  sessionStartAt: string | null
  sessionEndAt: string | null
  studentUserId: number
  studentName: string | null
  studentEmail: string | null
  collegeId: number
  collegeName: string | null
  departmentName: string | null
  rollNumber: string | null
  reason: string
  learningObjectives: string
  additionalNotes: string | null
  eligibilityConfirmed: boolean
  safetyAcknowledged: boolean
  status: ParticipationRequestStatus
  reviewerRemarks: string | null
  reviewedByName: string | null
  reviewedAt: string | null
  createdAt: string
  updatedAt: string
}

export type ParticipationRequestFormValues = {
  opportunityId: string
  sessionId: string
  reason: string
  learningObjectives: string
  additionalNotes: string
  eligibilityConfirmed: boolean
  safetyAcknowledged: boolean
}

export type IndustryOption = {
  id: number
  name: string
}

export type CollegeDepartmentOption = {
  id: number
  name: string
  active: boolean
}

export type CustomExposureRequest = {
  id: number
  collegeId: number
  collegeName: string | null
  industryId: number
  industryName: string | null
  requestedByName: string | null
  title: string
  exposureType: ExposureType
  description: string | null
  departmentId: number | null
  departmentName: string
  participantCount: number
  preferredStartDate: string
  preferredEndDate: string
  learningObjectives: string
  specialRequirements: string | null
  additionalNotes: string | null
  status: CustomRequestStatus
  reviewerRemarks: string | null
  reviewedByName: string | null
  reviewedAt: string | null
  proposedStartAt: string | null
  proposedEndAt: string | null
  proposedDeliveryMode: 'ON_SITE' | 'HYBRID' | 'REMOTE' | null
  proposedLocation: string | null
  proposedCapacity: number | null
  proposedPricingType: 'FREE' | 'PAID' | null
  proposedPrice: number | null
  proposedCurrency: string | null
  scheduleProposalNotes: string | null
  collegeScheduleResponse: CollegeScheduleResponseState | null
  collegeScheduleRemarks: string | null
  collegeScheduleRespondedAt: string | null
  resultingOpportunityId: number | null
  resultingSessionId: number | null
  scheduledAt: string | null
  history: CustomRequestHistoryEntry[]
  createdAt: string
  updatedAt: string
}

export type CustomRequestFormValues = {
  industryId: string
  title: string
  exposureType: ExposureType
  description: string
  departmentId: string
  departmentName: string
  participantCount: string
  preferredStartDate: string
  preferredEndDate: string
  learningObjectives: string
  specialRequirements: string
  additionalNotes: string
  submitImmediately: boolean
}

export type CustomRequestScheduleFormValues = {
  startAt: string
  endAt: string
  deliveryMode: 'ON_SITE' | 'HYBRID' | 'REMOTE'
  location: string
  capacity: string
  pricingType: 'FREE' | 'PAID'
  price: string
  currency: string
  notes: string
  opportunityTitle?: string
  sessionTitle?: string
  eligibilityCriteria?: string
  safetyNotes?: string
}

export type RequestFilterParams = {
  search: string
  exposureType: string
  status: string
  industryId?: string
  collegeId?: string
  page: number
  size: number
}

export type RequestPage<T> = {
  items: T[]
  total: number
  page: number
  size: number
}

export const PARTICIPATION_STATUSES: ParticipationRequestStatus[] = [
  'SUBMITTED',
  'UNDER_REVIEW',
  'NOMINATED',
  'APPROVED',
  'REJECTED',
  'WITHDRAWN',
]

export const CUSTOM_REQUEST_STATUSES: CustomRequestStatus[] = [
  'DRAFT',
  'SUBMITTED',
  'UNDER_REVIEW',
  'APPROVED',
  'REJECTED',
  'SCHEDULED',
  'WITHDRAWN',
  'CANCELLED',
]

export const DEFAULT_PARTICIPATION_FORM: ParticipationRequestFormValues = {
  opportunityId: '',
  sessionId: '',
  reason: '',
  learningObjectives: '',
  additionalNotes: '',
  eligibilityConfirmed: false,
  safetyAcknowledged: false,
}

export const DEFAULT_CUSTOM_REQUEST_FORM: CustomRequestFormValues = {
  industryId: '',
  title: '',
  exposureType: 'INDUSTRIAL_VISIT',
  description: '',
  departmentId: '',
  departmentName: '',
  participantCount: '25',
  preferredStartDate: '',
  preferredEndDate: '',
  learningObjectives: '',
  specialRequirements: '',
  additionalNotes: '',
  submitImmediately: true,
}

export function validateParticipationRequestForm(
  values: ParticipationRequestFormValues,
  options: {
    requireOpportunity: boolean
    requireSession: boolean
    requireEligibilityAck: boolean
    requireSafetyAck: boolean
  },
): FieldErrors<Record<keyof ParticipationRequestFormValues, string>> {
  const errors: FieldErrors<Record<keyof ParticipationRequestFormValues, string>> = {}

  if (options.requireOpportunity && !values.opportunityId) {
    errors.opportunityId = 'Select an opportunity from the catalog before submitting.'
  }

  if (options.requireSession && !values.sessionId) {
    errors.sessionId = 'Select a scheduled session.'
  }

  const reason = values.reason.trim()
  if (reason.length < 10) {
    errors.reason = 'Provide your reason for participation (at least 10 characters).'
  } else if (reason.length > 1000) {
    errors.reason = 'Reason must be 1000 characters or fewer.'
  }

  const objectives = values.learningObjectives.trim()
  if (objectives.length < 10) {
    errors.learningObjectives = 'Describe your learning objectives (at least 10 characters).'
  } else if (objectives.length > 1500) {
    errors.learningObjectives = 'Learning objectives must be 1500 characters or fewer.'
  }

  if (values.additionalNotes.trim().length > 1000) {
    errors.additionalNotes = 'Additional notes must be 1000 characters or fewer.'
  }

  if (options.requireEligibilityAck && !values.eligibilityConfirmed) {
    errors.eligibilityConfirmed = 'Confirm that you meet the eligibility requirements.'
  }

  if (options.requireSafetyAck && !values.safetyAcknowledged) {
    errors.safetyAcknowledged = 'Acknowledge the safety guidelines before submitting.'
  }

  return errors
}

export function validateCustomRequestForm(
  values: CustomRequestFormValues,
  options: {
    requireIndustry: boolean
    hasDepartmentOptions: boolean
  },
): FieldErrors<Record<keyof CustomRequestFormValues, string>> {
  const errors: FieldErrors<Record<keyof CustomRequestFormValues, string>> = {}

  if (options.requireIndustry && !values.industryId) {
    errors.industryId = 'Select a verified target industry.'
  }

  const title = values.title.trim()
  if (title.length < 3) {
    errors.title = 'Enter a request title of at least 3 characters.'
  } else if (title.length > 160) {
    errors.title = 'Request title must be 160 characters or fewer.'
  }

  if (!EXPOSURE_TYPES.some(item => item.value === values.exposureType)) {
    errors.exposureType = 'Select one of the five supported exposure types.'
  }

  if (options.hasDepartmentOptions) {
    if (!values.departmentId && values.departmentName.trim().length < 2) {
      errors.departmentId = 'Select a department or enter an academic program.'
    }
  } else if (values.departmentName.trim().length < 2) {
    errors.departmentName = 'Enter the department or academic program (at least 2 characters).'
  } else if (values.departmentName.trim().length > 120) {
    errors.departmentName = 'Department or program name must be 120 characters or fewer.'
  }

  const count = Number(values.participantCount)
  if (!values.participantCount.trim() || !Number.isInteger(count) || count < 1 || count > 500) {
    errors.participantCount = 'Participant count must be a whole number between 1 and 500.'
  }

  if (!values.preferredStartDate) {
    errors.preferredStartDate = 'Select a preferred start date.'
  }

  if (!values.preferredEndDate) {
    errors.preferredEndDate = 'Select a preferred end date.'
  } else if (values.preferredStartDate && values.preferredEndDate < values.preferredStartDate) {
    errors.preferredEndDate = 'Preferred end date must be on or after the start date.'
  }

  const objectives = values.learningObjectives.trim()
  if (objectives.length < 10) {
    errors.learningObjectives = 'Describe the learning objectives (at least 10 characters).'
  } else if (objectives.length > 1500) {
    errors.learningObjectives = 'Learning objectives must be 1500 characters or fewer.'
  }

  if (values.description.trim().length > 2000) {
    errors.description = 'Description must be 2000 characters or fewer.'
  }

  if (values.specialRequirements.trim().length > 1000) {
    errors.specialRequirements = 'Special requirements must be 1000 characters or fewer.'
  }

  if (values.additionalNotes.trim().length > 1000) {
    errors.additionalNotes = 'Additional notes must be 1000 characters or fewer.'
  }

  return errors
}

export function validateCustomRequestScheduleForm(
  values: CustomRequestScheduleFormValues,
  minCapacity: number,
): FieldErrors<Record<keyof CustomRequestScheduleFormValues, string>> {
  const errors: FieldErrors<Record<keyof CustomRequestScheduleFormValues, string>> = {}
  if (!values.startAt.trim()) {
    errors.startAt = 'Select a start date and time.'
  } else if (!isValidDateTimeInput(values.startAt)) {
    errors.startAt = 'Enter a valid start date and time.'
  }
  if (!values.endAt.trim()) {
    errors.endAt = 'Select an end date and time.'
  } else if (!isValidDateTimeInput(values.endAt)) {
    errors.endAt = 'Enter a valid end date and time.'
  } else if (values.startAt && isValidDateTimeInput(values.startAt) && !isEndAfterStart(values.startAt, values.endAt)) {
    errors.endAt = 'End time must be after the start time.'
  }

  if (values.deliveryMode !== 'REMOTE' && !values.location.trim()) {
    errors.location = 'Location is required for on-site or hybrid sessions.'
  } else if (values.location.trim().length > 255) {
    errors.location = 'Location must be 255 characters or fewer.'
  }

  const cap = Number(values.capacity)
  if (!Number.isInteger(cap) || cap < minCapacity || cap > 5000) {
    errors.capacity = `Capacity must be between ${minCapacity} and 5000.`
  }

  const priceNum = Number(values.price || '0')
  if (values.pricingType === 'FREE') {
    if (priceNum !== 0) errors.price = 'Price must be 0 for FREE sessions.'
  } else if (Number.isNaN(priceNum) || priceNum <= 0 || priceNum > 99999999.99) {
    errors.price = 'Price must be greater than 0 and up to 99,999,999.99.'
  }

  const currency = values.currency.trim().toUpperCase()
  if (currency && !/^[A-Z]{3}$/.test(currency)) {
    errors.currency = 'Currency must be a 3-letter ISO code (e.g. INR).'
  }

  if (values.notes.trim().length > 500) {
    errors.notes = 'Notes must be 500 characters or fewer.'
  }
  return errors
}

export function formatCustomScheduleSummary(request: {
  resultingOpportunityId: number | null | undefined
  resultingSessionId: number | null | undefined
}): string {
  const parts: string[] = []
  if (typeof request.resultingOpportunityId === 'number' && request.resultingOpportunityId > 0) {
    parts.push(`Opportunity #${request.resultingOpportunityId}`)
  }
  if (typeof request.resultingSessionId === 'number' && request.resultingSessionId > 0) {
    parts.push(`Session #${request.resultingSessionId}`)
  }
  return parts.length > 0
    ? parts.join(' · ')
    : 'Scheduled (identifiers unavailable in this response; check Opportunities).'
}
