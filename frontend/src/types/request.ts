import { EXPOSURE_TYPES } from './opportunity'
import type { ExposureType, FieldErrors } from './opportunity'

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
  | 'SUBMITTED'
  | 'UNDER_REVIEW'
  | 'APPROVED'
  | 'REJECTED'
  | 'SCHEDULED'
  | 'WITHDRAWN'

export type ParticipationDecisionAction = 'UNDER_REVIEW' | 'NOMINATE' | 'APPROVE' | 'REJECT'

export type RequestDecisionAction = 'APPROVE' | 'REJECT'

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
  resultingOpportunityId: number | null
  resultingSessionId: number | null
  createdAt: string
  updatedAt: string
}

export type CustomRequestFormValues = {
  industryId: string
  title: string
  exposureType: ExposureType
  departmentId: string
  departmentName: string
  participantCount: string
  preferredStartDate: string
  preferredEndDate: string
  learningObjectives: string
  specialRequirements: string
  additionalNotes: string
}

export type RequestFilterParams = {
  search: string
  exposureType: string
  status: string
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
  'SUBMITTED',
  'UNDER_REVIEW',
  'APPROVED',
  'REJECTED',
  'SCHEDULED',
  'WITHDRAWN',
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
  departmentId: '',
  departmentName: '',
  participantCount: '25',
  preferredStartDate: '',
  preferredEndDate: '',
  learningObjectives: '',
  specialRequirements: '',
  additionalNotes: '',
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

  if (values.specialRequirements.trim().length > 1000) {
    errors.specialRequirements = 'Special requirements must be 1000 characters or fewer.'
  }

  if (values.additionalNotes.trim().length > 1000) {
    errors.additionalNotes = 'Additional notes must be 1000 characters or fewer.'
  }

  return errors
}
