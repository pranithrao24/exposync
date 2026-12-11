import { EXPOSURE_TYPES } from './opportunity'
import type { ExposureType, FieldErrors } from './opportunity'

export type ProjectServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

/**
 * Provisional project & submission statuses aligned with DATABASE_ARCHITECTURE.md.
 */
export type ProjectMode = 'INDIVIDUAL' | 'TEAM'

export type ProjectStatus =
  | 'DRAFT'
  | 'ACTIVE'
  | 'IN_REVIEW'
  | 'REVISION_REQUESTED'
  | 'COMPLETED'
  | 'ARCHIVED'

export type MilestoneStatus = 'PENDING' | 'SUBMITTED' | 'REVISION_REQUESTED' | 'APPROVED'

export type SubmissionStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'UNDER_REVIEW'
  | 'REVISION_REQUESTED'
  | 'APPROVED'

export const PROJECT_STATUSES: ProjectStatus[] = [
  'DRAFT',
  'ACTIVE',
  'IN_REVIEW',
  'REVISION_REQUESTED',
  'COMPLETED',
  'ARCHIVED',
]

export const PROJECT_MODES: ProjectMode[] = ['INDIVIDUAL', 'TEAM']

export const SUBMISSION_FILE_ACCEPT = '.pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png'
export const MAX_SUBMISSION_FILE_BYTES = 2 * 1024 * 1024

export type IndustryMentorOption = {
  userId: number
  name: string
  email: string
  role: string
}

export type ProjectMilestone = {
  id: number
  sequenceNo: number
  title: string
  description: string | null
  dueDate: string | null
  status: MilestoneStatus
}

export type ProjectFeedback = {
  id: number
  authorName: string
  authorRole: string
  comment: string
  revisionRequested: boolean
  createdAt: string
}

export type ProjectSubmission = {
  id: number
  projectId: number
  milestoneId: number | null
  milestoneTitle: string | null
  revision: number
  textContent: string | null
  reportFileName: string | null
  repositoryUrl: string | null
  demonstrationUrl: string | null
  notes: string | null
  status: SubmissionStatus
  submittedByName: string
  submittedAt: string
  feedback: ProjectFeedback[]
}

export type ProjectParticipant = {
  userId: number
  name: string
  email: string
  rollNumber: string | null
  collegeName: string | null
  departmentName: string | null
  teamName: string | null
}

export type Project = {
  id: number
  title: string
  description: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string | null
  mentorUserId: number | null
  mentorName: string | null
  mentorEmail: string | null
  mode: ProjectMode
  teamName: string | null
  objectives: string
  requirements: string | null
  submissionInstructions: string | null
  startDate: string
  deadline: string
  progressPercent: number | null
  status: ProjectStatus
  participants: ProjectParticipant[]
  milestones: ProjectMilestone[]
  submissions: ProjectSubmission[]
  feedbackHistory: ProjectFeedback[]
  updatedAt: string
}

export type CollegeProjectMonitorRecord = {
  id: number
  studentUserId: number
  studentName: string
  studentEmail: string
  rollNumber: string | null
  departmentId: number | null
  departmentName: string | null
  projectId: number
  projectTitle: string
  opportunityTitle: string
  exposureType: ExposureType
  industryName: string | null
  mentorName: string | null
  deadline: string
  progressPercent: number | null
  submissionStatus: SubmissionStatus | 'NOT_SUBMITTED'
  projectStatus: ProjectStatus
}

export type ProjectFilterParams = {
  search: string
  exposureType: string
  status: string
  departmentId: string
  opportunityId: string
  page: number
  size: number
}

export type ProjectPage<T> = {
  items: T[]
  total: number
  page: number
  size: number
}

export type ProjectFormValues = {
  title: string
  description: string
  opportunityId: string
  exposureType: ExposureType
  mode: ProjectMode
  teamName: string
  mentorUserId: string
  objectives: string
  requirements: string
  submissionInstructions: string
  startDate: string
  deadline: string
  milestonesSummary: string
}

export type ProjectSubmissionFormValues = {
  milestoneId: string
  textContent: string
  repositoryUrl: string
  demonstrationUrl: string
  notes: string
  attachment: File | null
}

export const DEFAULT_PROJECT_FORM: ProjectFormValues = {
  title: '',
  description: '',
  opportunityId: '',
  exposureType: 'LIVE_INDUSTRY_PROJECT',
  mode: 'INDIVIDUAL',
  teamName: '',
  mentorUserId: '',
  objectives: '',
  requirements: '',
  submissionInstructions: '',
  startDate: '',
  deadline: '',
  milestonesSummary: '',
}

export const DEFAULT_PROJECT_SUBMISSION_FORM: ProjectSubmissionFormValues = {
  milestoneId: '',
  textContent: '',
  repositoryUrl: '',
  demonstrationUrl: '',
  notes: '',
  attachment: null,
}

export function isValidHttpUrl(value: string): boolean {
  try {
    const parsed = new URL(value)
    return parsed.protocol === 'https:' || parsed.protocol === 'http:'
  } catch {
    return false
  }
}

export function isSupportedSubmissionFile(file: File): boolean {
  const validMime = ['application/pdf', 'image/jpeg', 'image/png'].includes(file.type)
  const validExt = /\.(pdf|jpe?g|png)$/i.test(file.name)
  return (validMime || validExt) && file.size > 0 && file.size <= MAX_SUBMISSION_FILE_BYTES
}

export function validateProjectForm(
  values: ProjectFormValues,
  options: { requireOpportunity: boolean; requireMentor: boolean },
): FieldErrors<Record<keyof ProjectFormValues, string>> {
  const errors: FieldErrors<Record<keyof ProjectFormValues, string>> = {}

  const title = values.title.trim()
  if (title.length < 3) errors.title = 'Enter a project title of at least 3 characters.'
  else if (title.length > 160) errors.title = 'Project title must be 160 characters or fewer.'

  const description = values.description.trim()
  if (description.length < 10) errors.description = 'Enter a project description of at least 10 characters.'
  else if (description.length > 2000) errors.description = 'Description must be 2000 characters or fewer.'

  if (options.requireOpportunity && !values.opportunityId) {
    errors.opportunityId = 'Select an associated opportunity.'
  }

  if (!EXPOSURE_TYPES.some(item => item.value === values.exposureType)) {
    errors.exposureType = 'Select a valid exposure type.'
  }

  if (values.mode === 'TEAM' && values.teamName.trim().length < 2) {
    errors.teamName = 'Enter a team or group name for team projects.'
  }

  if (options.requireMentor && !values.mentorUserId) {
    errors.mentorUserId = 'Select an assigned industry mentor.'
  }

  const objectives = values.objectives.trim()
  if (objectives.length < 10) errors.objectives = 'Describe project objectives (at least 10 characters).'
  else if (objectives.length > 1500) errors.objectives = 'Objectives must be 1500 characters or fewer.'

  if (values.requirements.trim().length > 1500) {
    errors.requirements = 'Requirements must be 1500 characters or fewer.'
  }

  if (values.submissionInstructions.trim().length > 1000) {
    errors.submissionInstructions = 'Submission instructions must be 1000 characters or fewer.'
  }

  if (!values.startDate) errors.startDate = 'Select a project start date.'
  if (!values.deadline) {
    errors.deadline = 'Select a project deadline.'
  } else if (values.startDate && values.deadline < values.startDate) {
    errors.deadline = 'Project deadline must be on or after the start date.'
  }

  return errors
}

export function validateProjectSubmissionForm(
  values: ProjectSubmissionFormValues,
  requireMilestone: boolean,
): FieldErrors<Record<keyof ProjectSubmissionFormValues, string>> {
  const errors: FieldErrors<Record<keyof ProjectSubmissionFormValues, string>> = {}

  if (requireMilestone && !values.milestoneId) {
    errors.milestoneId = 'Select the task or milestone for this submission.'
  }

  const text = values.textContent.trim()
  const repo = values.repositoryUrl.trim()
  const demo = values.demonstrationUrl.trim()

  if (!text && !repo && !demo && !values.attachment) {
    errors.textContent = 'Provide a text report, file attachment, repository link, or demonstration link.'
  } else if (text && text.length < 10) {
    errors.textContent = 'Text submission must be at least 10 characters when provided.'
  } else if (text.length > 5000) {
    errors.textContent = 'Text submission must be 5000 characters or fewer.'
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
    errors.notes = 'Submission notes must be 1000 characters or fewer.'
  }

  return errors
}
