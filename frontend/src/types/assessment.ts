import type { AttendanceStatus, AttendanceWindowStatus } from './attendance'
import type { BookingStatus, PaymentStatus } from './booking'
import type { ExposureType, FieldErrors } from './opportunity'

export type AssessmentServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

/**
 * Confirmed V12 AssessmentStatus aligned with AssessmentModels.java.
 */
export type AssessmentStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'COLLEGE_REVIEW'
  | 'APPROVED'
  | 'RETURNED'
  | 'REJECTED'
  | 'PUBLISHED'

export type AssessmentReviewDecision = 'APPROVED' | 'RETURNED' | 'REJECTED'

export type AssessmentCriterionCode =
  | 'TECHNICAL_UNDERSTANDING'
  | 'PRACTICAL_PERFORMANCE'
  | 'PROFESSIONAL_BEHAVIOUR'
  | 'COMMUNICATION'
  | 'SAFETY_AWARENESS'
  | 'PARTICIPATION_ENGAGEMENT'

export const ASSESSMENT_STATUSES: AssessmentStatus[] = [
  'DRAFT',
  'SUBMITTED',
  'COLLEGE_REVIEW',
  'APPROVED',
  'RETURNED',
  'REJECTED',
  'PUBLISHED',
]

export const ASSESSMENT_REVIEW_DECISIONS: AssessmentReviewDecision[] = [
  'APPROVED',
  'RETURNED',
  'REJECTED',
]

export const ASSESSMENT_CRITERIA: ReadonlyArray<{
  code: AssessmentCriterionCode
  label: string
}> = [
  { code: 'TECHNICAL_UNDERSTANDING', label: 'Technical Understanding' },
  { code: 'PRACTICAL_PERFORMANCE', label: 'Practical Performance' },
  { code: 'PROFESSIONAL_BEHAVIOUR', label: 'Professional Behaviour' },
  { code: 'COMMUNICATION', label: 'Communication' },
  { code: 'SAFETY_AWARENESS', label: 'Safety Awareness' },
  { code: 'PARTICIPATION_ENGAGEMENT', label: 'Participation and Engagement' },
]

export const MIN_CRITERION_SCORE = 1
export const MAX_CRITERION_SCORE = 5
export const MAX_ASSESSMENT_SKILLS = 15

export type CriterionInput = {
  criterionCode: AssessmentCriterionCode
  score: number
  comment?: string | null
}

export type SkillRatingInput = {
  skillCode?: string | null
  skillName: string
  category?: string | null
  rating: number
  comment?: string | null
}

export type AssessmentUpsertPayload = {
  criterionScores: CriterionInput[]
  skillRatings: SkillRatingInput[]
  mentorFeedback: string | null
  improvementRecommendations: string | null
  internalNotes: string | null
}

export type CriterionScoreView = {
  criterionCode: AssessmentCriterionCode
  criterionLabel: string
  score: number
  maxScore: number
  comment: string | null
}

export type SkillRatingView = {
  id: number
  skillId: number
  skillCode: string
  skillName: string
  category: string | null
  rating: number
  comment: string | null
}

export type CollegeReviewView = {
  id: number
  decision: AssessmentReviewDecision
  rationale: string
  reviewerName: string
  reviewedAt: string
}

export type AssessmentAuditView = {
  id: number
  eventType: string
  previousStatus: AssessmentStatus | null
  newStatus: AssessmentStatus
  actorName: string
  details: string | null
  occurredAt: string
}

export type MentorAssignmentView = {
  id: number
  sessionId: number
  opportunityId: number
  mentorUserId: number
  mentorName: string
  mentorEmail: string
  active: boolean
  assignedAt: string
}

export type IndustryMentorStaffOption = {
  userId: number | null
  name: string
  email: string
  role: string
  status: string
}

export type AssessmentCandidate = {
  bookingParticipantId: number
  bookingId: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  sessionId: number
  sessionTitle: string | null
  sessionStartAt: string | null
  sessionEndAt: string | null
  collegeId: number
  collegeName: string | null
  departmentName: string | null
  studentUserId: number
  studentName: string
  studentEmail: string
  rollNumber: string | null
  bookingStatus: BookingStatus
  paymentStatus: PaymentStatus
  attendanceStatus: AttendanceStatus
  attendanceWindowStatus: AttendanceWindowStatus
  eligibleForDraft: boolean
  eligibleForPublish: boolean
  ineligibilityReason: string | null
  currentAssessmentId: number | null
  currentAssessmentVersion: number | null
  currentAssessmentStatus: AssessmentStatus | null
}

export type IndustryAssessmentItem = {
  id: number
  version: number
  bookingParticipantId: number
  bookingId: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  sessionId: number
  sessionTitle: string | null
  collegeId: number
  collegeName: string | null
  departmentName: string | null
  studentUserId: number
  studentName: string
  studentEmail: string
  rollNumber: string | null
  evaluatorName: string
  status: AssessmentStatus
  resultsPublished: boolean
  totalScore: number | null
  maxTotalScore: number
  overallScore: number | null
  overallPercentage: number | null
  grade: string | null
  submittedAt: string | null
  finalizedAt: string | null
  updatedAt: string
}

export type IndustryAssessmentDetail = {
  id: number
  version: number
  currentVersion: boolean
  previousVersionId: number | null
  bookingParticipantId: number
  bookingId: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  sessionId: number
  sessionTitle: string | null
  industryId: number
  industryName: string | null
  collegeId: number
  collegeName: string | null
  departmentId: number | null
  departmentName: string | null
  studentUserId: number
  studentName: string
  studentEmail: string
  rollNumber: string | null
  evaluatorUserId: number
  evaluatorName: string
  status: AssessmentStatus
  resultsPublished: boolean
  totalScore: number | null
  maxTotalScore: number
  overallScore: number | null
  overallPercentage: number | null
  grade: string | null
  mentorFeedback: string | null
  improvementRecommendations: string | null
  internalNotes: string | null
  attendanceStatus: AttendanceStatus
  attendanceWindowStatus: AttendanceWindowStatus
  submittedAt: string | null
  finalizedAt: string | null
  createdAt: string
  updatedAt: string
  criterionScores: CriterionScoreView[]
  skillRatings: SkillRatingView[]
  collegeReview: CollegeReviewView | null
  auditHistory: AssessmentAuditView[]
}

export type SessionAssessmentSummary = {
  sessionId: number
  eligibleVerifiedCount: number
  draftedCount: number
  submittedCount: number
  collegeReviewCount: number
  approvedCount: number
  returnedCount: number
  rejectedCount: number
  publishedCount: number
  averagePublishedScore: number | null
}

export type CollegeAssessmentRecord = {
  id: number
  version: number
  bookingParticipantId: number
  bookingId: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  sessionId: number
  sessionTitle: string | null
  industryId: number
  industryName: string | null
  departmentId: number | null
  departmentName: string | null
  studentUserId: number
  studentName: string
  studentEmail: string
  rollNumber: string | null
  evaluatorName: string
  status: AssessmentStatus
  resultsPublished: boolean
  totalScore: number | null
  maxTotalScore: number
  overallScore: number | null
  overallPercentage: number | null
  grade: string | null
  mentorFeedback: string | null
  improvementRecommendations: string | null
  submittedAt: string | null
  finalizedAt: string | null
  criterionScores: CriterionScoreView[]
  skillRatings: SkillRatingView[]
  collegeReview: CollegeReviewView | null
}

export type CollegeAssessmentSummary = {
  totalAssessments: number
  awaitingReviewCount: number
  approvedCount: number
  returnedCount: number
  rejectedCount: number
  publishedCount: number
}

export type CollegeAssessmentResponse = {
  summary: CollegeAssessmentSummary
  records: AssessmentPage<CollegeAssessmentRecord>
}

export type StudentAssessmentResult = {
  id: number
  version: number
  bookingParticipantId: number
  bookingId: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  sessionId: number
  sessionTitle: string | null
  sessionStartAt: string | null
  sessionEndAt: string | null
  industryId: number
  industryName: string | null
  evaluatorName: string
  status: AssessmentStatus
  resultsPublished: boolean
  totalScore: number | null
  maxTotalScore: number
  overallScore: number | null
  overallPercentage: number | null
  grade: string | null
  mentorFeedback: string | null
  improvementRecommendations: string | null
  attendanceStatus: AttendanceStatus
  attendanceWindowStatus: AttendanceWindowStatus
  eligibleForCredentialEvidence: boolean
  finalizedAt: string | null
  criterionScores: CriterionScoreView[]
  skillRatings: SkillRatingView[]
}

export type StudentVerifiedSkill = {
  assessmentId: number
  skillId: number
  skillCode: string
  skillName: string
  category: string | null
  rating: number
  comment: string | null
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryName: string | null
  verifiedAt: string | null
}

export type AssessmentFilterParams = {
  search: string
  exposureType: string
  status: string
  departmentId: string
  opportunityId: string
  sessionId: string
  eligibleOnly?: boolean
  page: number
  size: number
}

export type AssessmentPage<T> = {
  items: T[]
  total: number
  page: number
  size: number
}

export type AssessmentEvaluationValidationErrors = FieldErrors<{
  criteria: string
  skills: string
  mentorFeedback: string
  improvementRecommendations: string
  internalNotes: string
}>

export function canEditAssessmentDraft(status: AssessmentStatus): boolean {
  return status === 'DRAFT'
}

export function canSubmitAssessment(status: AssessmentStatus): boolean {
  return status === 'DRAFT'
}

export function canReviseAssessment(status: AssessmentStatus): boolean {
  return status === 'RETURNED'
}

export function canReviewCollegeAssessment(status: AssessmentStatus): boolean {
  return status === 'SUBMITTED' || status === 'COLLEGE_REVIEW'
}

export function canPublishAssessment(
  status: AssessmentStatus,
  attendanceWindowStatus: AttendanceWindowStatus,
  hasPublishRole: boolean,
): boolean {
  return hasPublishRole && status === 'APPROVED' && attendanceWindowStatus === 'FINALIZED'
}

export function validateAssessmentEvaluationInputs(
  payload: AssessmentUpsertPayload,
  options: { strictForSubmit: boolean },
): AssessmentEvaluationValidationErrors {
  const errors: AssessmentEvaluationValidationErrors = {}
  const seenCriteria = new Set<AssessmentCriterionCode>()

  for (const entry of payload.criterionScores) {
    if (!ASSESSMENT_CRITERIA.some(item => item.code === entry.criterionCode)) {
      errors.criteria = 'Unsupported assessment criterion selected.'
      break
    }
    if (seenCriteria.has(entry.criterionCode)) {
      errors.criteria = `Duplicate criterion entry: ${entry.criterionCode}.`
      break
    }
    seenCriteria.add(entry.criterionCode)
    if (!Number.isInteger(entry.score) || entry.score < MIN_CRITERION_SCORE || entry.score > MAX_CRITERION_SCORE) {
      errors.criteria = 'Every scored criterion must be a whole number between 1 and 5.'
      break
    }
    if ((entry.comment?.trim().length ?? 0) > 500) {
      errors.criteria = 'Criterion comments must be 500 characters or fewer.'
      break
    }
  }

  if (!errors.criteria && options.strictForSubmit && seenCriteria.size < ASSESSMENT_CRITERIA.length) {
    errors.criteria = `Score all ${ASSESSMENT_CRITERIA.length} criteria (1–5) before submitting for college review.`
  }

  if (payload.skillRatings.length > MAX_ASSESSMENT_SKILLS) {
    errors.skills = `At most ${MAX_ASSESSMENT_SKILLS} skill ratings can be recorded.`
  } else {
    for (const skill of payload.skillRatings) {
      const name = skill.skillName.trim()
      if (!name || name.length > 120) {
        errors.skills = 'Each skill rating requires a skill name (1–120 characters).'
        break
      }
      if (!Number.isInteger(skill.rating) || skill.rating < MIN_CRITERION_SCORE || skill.rating > MAX_CRITERION_SCORE) {
        errors.skills = `Skill "${name}" rating must be between 1 and 5.`
        break
      }
      if ((skill.comment?.trim().length ?? 0) > 500) {
        errors.skills = 'Skill rating comments must be 500 characters or fewer.'
        break
      }
    }
    if (!errors.skills && options.strictForSubmit && payload.skillRatings.length === 0) {
      errors.skills = 'Add at least 1 skill rating (1–5) before submitting for college review.'
    }
  }

  const feedback = payload.mentorFeedback?.trim() ?? ''
  if (options.strictForSubmit) {
    if (feedback.length < 10) {
      errors.mentorFeedback = 'Submitting for college review requires mentor feedback of at least 10 characters.'
    } else if (feedback.length > 1500) {
      errors.mentorFeedback = 'Mentor feedback must be 1500 characters or fewer.'
    }
  } else if (feedback.length > 0 && (feedback.length < 5 || feedback.length > 1500)) {
    errors.mentorFeedback = 'When provided on a draft, mentor feedback must be between 5 and 1500 characters.'
  }

  if ((payload.improvementRecommendations?.trim().length ?? 0) > 1000) {
    errors.improvementRecommendations = 'Improvement recommendations must be 1000 characters or fewer.'
  }

  if ((payload.internalNotes?.trim().length ?? 0) > 1000) {
    errors.internalNotes = 'Internal notes must be 1000 characters or fewer.'
  }

  return errors
}

export function validateCollegeReviewInput(
  decision: string,
  rationale: string,
): FieldErrors<{ decision: string; rationale: string }> {
  const errors: FieldErrors<{ decision: string; rationale: string }> = {}
  if (!ASSESSMENT_REVIEW_DECISIONS.includes(decision as AssessmentReviewDecision)) {
    errors.decision = 'Select APPROVED, RETURNED, or REJECTED.'
  }
  const cleaned = rationale.trim()
  if (cleaned.length < 5 || cleaned.length > 1000) {
    errors.rationale = 'College review rationale must be between 5 and 1000 characters.'
  }
  return errors
}
