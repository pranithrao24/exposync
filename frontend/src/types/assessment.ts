import type { ExposureType, FieldErrors } from './opportunity'
import { isSupportedSubmissionFile, isValidHttpUrl } from './project'

export type AssessmentServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

/**
 * Provisional assessment lifecycle statuses aligned with DATABASE_ARCHITECTURE.md:
 * DRAFT -> SUBMITTED -> COLLEGE_REVIEW -> APPROVED | RETURNED | REJECTED (plus PUBLISHED).
 */
export type AssessmentStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'COLLEGE_REVIEW'
  | 'APPROVED'
  | 'RETURNED'
  | 'REJECTED'
  | 'PUBLISHED'

export type AssessmentSubmissionStatus = 'NOT_STARTED' | 'SUBMITTED' | 'LATE' | 'EVALUATED'

export const ASSESSMENT_STATUSES: AssessmentStatus[] = [
  'DRAFT',
  'SUBMITTED',
  'COLLEGE_REVIEW',
  'APPROVED',
  'RETURNED',
  'REJECTED',
  'PUBLISHED',
]

export type RubricCriterion = {
  id: number
  skillName: string
  maxScore: number
  awardedScore: number | null
  comment: string | null
}

export type StudentAssessment = {
  id: number
  title: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  projectId: number | null
  projectTitle: string | null
  industryId: number
  industryName: string | null
  mentorName: string | null
  instructions: string
  criteriaSummary: string
  maxMarks: number
  deadline: string
  submissionStatus: AssessmentSubmissionStatus
  assessmentStatus: AssessmentStatus
  resultsPublished: boolean
  awardedMarks: number | null
  grade: string | null
  mentorFeedback: string | null
  rubricScores: RubricCriterion[]
  submittedAt: string | null
  evaluatedAt: string | null
}

export type IndustryAssessmentItem = {
  id: number
  title: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  projectId: number | null
  projectTitle: string | null
  instructions: string
  criteriaSummary: string
  maxMarks: number
  deadline: string
  assignedCount: number
  evaluatedCount: number
  assessmentStatus: AssessmentStatus
  resultsPublished: boolean
}

export type IndustryAssessmentCandidate = {
  id: number
  assessmentId: number
  studentUserId: number
  studentName: string
  studentEmail: string
  collegeName: string | null
  departmentName: string | null
  submissionText: string | null
  submissionFileName: string | null
  repositoryUrl: string | null
  demonstrationUrl: string | null
  submittedAt: string | null
  draftMarks: number | null
  draftGrade: string | null
  draftFeedback: string | null
  rubricScores: RubricCriterion[]
  evaluationStatus: AssessmentStatus
  resultsPublished: boolean
}

export type CollegeAssessmentMonitorRecord = {
  id: number
  studentUserId: number
  studentName: string
  studentEmail: string
  rollNumber: string | null
  departmentId: number | null
  departmentName: string | null
  assessmentId: number
  assessmentTitle: string
  opportunityTitle: string
  exposureType: ExposureType
  industryName: string | null
  mentorName: string | null
  assessmentStatus: AssessmentStatus
  resultsPublished: boolean
  awardedMarks: number | null
  maxMarks: number
  grade: string | null
  mentorFeedback: string | null
  evaluatedAt: string | null
}

export type AssessmentFilterParams = {
  search: string
  exposureType: string
  status: string
  departmentId: string
  opportunityId: string
  page: number
  size: number
}

export type AssessmentPage<T> = {
  items: T[]
  total: number
  page: number
  size: number
}

export type AssessmentFormValues = {
  title: string
  opportunityId: string
  projectId: string
  instructions: string
  criteriaSummary: string
  maxMarks: string
  deadline: string
}

export type AssessmentSubmissionFormValues = {
  textContent: string
  repositoryUrl: string
  demonstrationUrl: string
  notes: string
  attachment: File | null
}

export type AssessmentEvaluationFormValues = {
  marks: string
  grade: string
  feedback: string
}

export const DEFAULT_ASSESSMENT_FORM: AssessmentFormValues = {
  title: '',
  opportunityId: '',
  projectId: '',
  instructions: '',
  criteriaSummary: '',
  maxMarks: '100',
  deadline: '',
}

export const DEFAULT_ASSESSMENT_SUBMISSION_FORM: AssessmentSubmissionFormValues = {
  textContent: '',
  repositoryUrl: '',
  demonstrationUrl: '',
  notes: '',
  attachment: null,
}

export const DEFAULT_EVALUATION_FORM: AssessmentEvaluationFormValues = {
  marks: '',
  grade: '',
  feedback: '',
}

export function validateAssessmentForm(
  values: AssessmentFormValues,
  requireOpportunity: boolean,
): FieldErrors<Record<keyof AssessmentFormValues, string>> {
  const errors: FieldErrors<Record<keyof AssessmentFormValues, string>> = {}

  const title = values.title.trim()
  if (title.length < 3) errors.title = 'Enter an assessment title of at least 3 characters.'
  else if (title.length > 160) errors.title = 'Assessment title must be 160 characters or fewer.'

  if (requireOpportunity && !values.opportunityId) {
    errors.opportunityId = 'Select an associated opportunity.'
  }

  const instructions = values.instructions.trim()
  if (instructions.length < 10) errors.instructions = 'Enter assessment instructions (at least 10 characters).'
  else if (instructions.length > 1500) errors.instructions = 'Instructions must be 1500 characters or fewer.'

  const criteria = values.criteriaSummary.trim()
  if (criteria.length < 5) errors.criteriaSummary = 'Enter evaluation criteria (at least 5 characters).'
  else if (criteria.length > 1000) errors.criteriaSummary = 'Criteria must be 1000 characters or fewer.'

  const max = Number(values.maxMarks)
  if (!values.maxMarks.trim() || !Number.isFinite(max) || max < 1 || max > 1000) {
    errors.maxMarks = 'Maximum marks must be between 1 and 1000.'
  }

  if (!values.deadline) {
    errors.deadline = 'Select an assessment deadline.'
  }

  return errors
}

export function validateAssessmentSubmissionForm(
  values: AssessmentSubmissionFormValues,
): FieldErrors<Record<keyof AssessmentSubmissionFormValues, string>> {
  const errors: FieldErrors<Record<keyof AssessmentSubmissionFormValues, string>> = {}
  const text = values.textContent.trim()
  const repo = values.repositoryUrl.trim()
  const demo = values.demonstrationUrl.trim()

  if (!text && !repo && !demo && !values.attachment) {
    errors.textContent = 'Provide written work, an attachment, a repository link, or a demonstration link.'
  } else if (text && text.length < 10) {
    errors.textContent = 'Text submission must be at least 10 characters when provided.'
  }

  if (repo && !isValidHttpUrl(repo)) {
    errors.repositoryUrl = 'Enter a valid http:// or https:// repository URL.'
  }

  if (demo && !isValidHttpUrl(demo)) {
    errors.demonstrationUrl = 'Enter a valid http:// or https:// demonstration URL.'
  }

  if (values.attachment && !isSupportedSubmissionFile(values.attachment)) {
    errors.attachment = 'Select a PDF, JPG, JPEG, or PNG file up to 2 MB.'
  }

  if (values.notes.trim().length > 1000) {
    errors.notes = 'Notes must be 1000 characters or fewer.'
  }

  return errors
}

export function validateAssessmentEvaluationForm(
  values: AssessmentEvaluationFormValues,
  authoritativeMaxMarks: number,
  rubricItems: RubricCriterion[],
  rubricInputs: Record<number, string>,
): FieldErrors<Record<keyof AssessmentEvaluationFormValues, string>> & { rubric?: string } {
  const errors: FieldErrors<Record<keyof AssessmentEvaluationFormValues, string>> & { rubric?: string } = {}

  const marks = Number(values.marks)
  if (!values.marks.trim() || Number.isNaN(marks) || marks < 0 || marks > authoritativeMaxMarks) {
    errors.marks = `Marks must be between 0 and ${authoritativeMaxMarks}.`
  }

  for (const item of rubricItems) {
    const raw = rubricInputs[item.id] ?? ''
    if (raw.trim() !== '') {
      const score = Number(raw)
      if (Number.isNaN(score) || score < 0 || score > item.maxScore) {
        errors.rubric = `Rubric score for "${item.skillName}" must be between 0 and ${item.maxScore}.`
        break
      }
    }
  }

  const feedback = values.feedback.trim()
  if (feedback.length < 5) {
    errors.feedback = 'Enter mentor evaluation feedback (at least 5 characters).'
  } else if (feedback.length > 1500) {
    errors.feedback = 'Feedback must be 1500 characters or fewer.'
  }

  return errors
}
