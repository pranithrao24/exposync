import { EXPOSURE_TYPES } from './opportunity'
import type { ExposureType, FieldErrors } from './opportunity'

export type ProjectServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

/**
 * Project & submission statuses aligned with V16 PROJECT_API_CONTRACT.md.
 */
export type ProjectMode = 'INDIVIDUAL' | 'TEAM'

export type ProjectStatus =
  | 'DRAFT'
  | 'ACTIVE'
  | 'IN_REVIEW'
  | 'REVISION_REQUESTED'
  | 'COMPLETED'
  | 'ARCHIVED'
  | 'CANCELLED'

export type MilestoneStatus = 'PENDING' | 'SUBMITTED' | 'REVISION_REQUESTED' | 'APPROVED'

export type SubmissionStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'UNDER_REVIEW'
  | 'REVISION_REQUESTED'
  | 'APPROVED'

export type SubmissionDecision = 'APPROVE' | 'REQUEST_REVISION'

export type ProjectParticipationStatus =
  | 'SUBMITTED'
  | 'NOMINATED'
  | 'APPROVED'
  | 'REJECTED'
  | 'WITHDRAWN'

export type ProjectParticipantStatus = 'ACTIVE' | 'REMOVED' | 'COMPLETED'

export type CollegeRequestDecision = 'NOMINATE' | 'APPROVE' | 'REJECT'

export const PROJECT_STATUSES: ProjectStatus[] = [
  'DRAFT',
  'ACTIVE',
  'IN_REVIEW',
  'REVISION_REQUESTED',
  'COMPLETED',
  'ARCHIVED',
  'CANCELLED',
]

export const PROJECT_PARTICIPATION_STATUSES: ProjectParticipationStatus[] = [
  'SUBMITTED',
  'NOMINATED',
  'APPROVED',
  'REJECTED',
  'WITHDRAWN',
]

export const PROJECT_MODES: ProjectMode[] = ['INDIVIDUAL', 'TEAM']

export const SUBMISSION_FILE_ACCEPT = '.pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png'
export const MAX_SUBMISSION_FILE_BYTES = 2 * 1024 * 1024 // 2,097,152 bytes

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

export type MilestoneRequest = {
  title: string
  description: string
  dueDate: string
  sequenceNo?: number | null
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
  collegeName: string
  departmentName: string | null
  teamName: string | null
}

export type Project = {
  id: number
  title: string
  description: string
  opportunityId: number | null
  opportunityTitle: string | null
  exposureType: ExposureType
  industryId: number
  industryName: string
  mentorUserId: number | null
  mentorName: string | null
  mentorEmail: string | null
  mode: ProjectMode
  teamName: string | null
  objectives: string
  requirements: string | null
  submissionInstructions: string | null
  capacity: number
  enrolledCount: number
  startDate: string
  deadline: string
  progressPercent: number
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
  industryName: string
  mentorName: string | null
  deadline: string
  progressPercent: number
  submissionStatus: SubmissionStatus | 'NOT_SUBMITTED'
  projectStatus: ProjectStatus
}

export type ProjectParticipationRequest = {
  id: number
  projectId: number
  projectTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string
  collegeId: number
  collegeName: string
  departmentId: number | null
  departmentName: string | null
  studentUserId: number
  studentName: string
  studentEmail: string
  rollNumber: string | null
  bookingId: number | null
  motivation: string
  preferredTeamName: string | null
  status: ProjectParticipationStatus
  reviewerRemarks: string | null
  reviewedAt: string | null
  createdAt: string
  updatedAt: string
}

export type ProjectFilterParams = {
  search: string
  exposureType: string
  status: string
  departmentId: string
  opportunityId: string
  industryId?: string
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
  capacity: string
  startDate: string
  deadline: string
  publish: boolean
  milestones: MilestoneRequest[]
}

export type ProjectSubmissionFormValues = {
  milestoneId: string
  textContent: string
  repositoryUrl: string
  demonstrationUrl: string
  notes: string
  attachment: File | null
}

export type ProjectApplyFormValues = {
  motivation: string
  preferredTeamName: string
  bookingId: string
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
  capacity: '1',
  startDate: '',
  deadline: '',
  publish: false,
  milestones: [],
}

export const DEFAULT_PROJECT_SUBMISSION_FORM: ProjectSubmissionFormValues = {
  milestoneId: '',
  textContent: '',
  repositoryUrl: '',
  demonstrationUrl: '',
  notes: '',
  attachment: null,
}

export const DEFAULT_PROJECT_APPLY_FORM: ProjectApplyFormValues = {
  motivation: '',
  preferredTeamName: '',
  bookingId: '',
}

export function isProjectMutable(status: ProjectStatus): boolean {
  return status === 'DRAFT' || status === 'ACTIVE' || status === 'IN_REVIEW' || status === 'REVISION_REQUESTED'
}

export function isProjectActiveExecution(status: ProjectStatus): boolean {
  return status === 'ACTIVE' || status === 'IN_REVIEW' || status === 'REVISION_REQUESTED'
}

export function canCompleteProject(project: Project): boolean {
  if (!isProjectActiveExecution(project.status)) return false
  if (project.enrolledCount < 1 || project.participants.length < 1) return false
  const hasApproved = project.submissions.some(s => s.status === 'APPROVED')
  if (!hasApproved) return false
  if (project.milestones.some(m => m.status !== 'APPROVED')) return false
  return true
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

export function validateMilestoneRequest(
  milestone: MilestoneRequest,
  startDate?: string,
  deadline?: string,
): string | null {
  const title = milestone.title.trim()
  if (title.length < 3 || title.length > 160) {
    return 'Milestone title must be between 3 and 160 characters.'
  }
  if (milestone.description.trim().length > 1000) {
    return 'Milestone description must be 1000 characters or fewer.'
  }
  if (milestone.dueDate) {
    if (startDate && milestone.dueDate < startDate) {
      return 'Milestone due date must be on or after the project start date.'
    }
    if (deadline && milestone.dueDate > deadline) {
      return 'Milestone due date must be on or before the project deadline.'
    }
  }
  if (milestone.sequenceNo !== undefined && milestone.sequenceNo !== null) {
    if (!Number.isInteger(milestone.sequenceNo) || milestone.sequenceNo < 1 || milestone.sequenceNo > 100) {
      return 'Milestone sequence number must be between 1 and 100.'
    }
  }
  return null
}

export function validateProjectForm(
  values: ProjectFormValues,
  options: { requireOpportunity?: boolean; requireMentor?: boolean; isEdit?: boolean } = {},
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

  if (values.mode === 'TEAM') {
    const team = values.teamName.trim()
    if (team.length < 2 || team.length > 120) {
      errors.teamName = 'Enter a team or group name between 2 and 120 characters.'
    }
  } else if (values.teamName.trim().length > 120) {
    errors.teamName = 'Team name must be 120 characters or fewer.'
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

  const capacityNum = Number(values.capacity)
  if (!Number.isInteger(capacityNum) || capacityNum < 1 || capacityNum > 500) {
    errors.capacity = 'Capacity must be a whole number between 1 and 500.'
  }

  if (!values.startDate) errors.startDate = 'Select a project start date.'
  if (!values.deadline) {
    errors.deadline = 'Select a project deadline.'
  } else if (values.startDate && values.deadline < values.startDate) {
    errors.deadline = 'Project deadline must be on or after the start date.'
  }

  if (!options.isEdit && values.milestones.length > 0) {
    const seqSet = new Set<number>()
    for (const milestone of values.milestones) {
      const msg = validateMilestoneRequest(milestone, values.startDate, values.deadline)
      if (msg) {
        errors.milestones = msg
        break
      }
      if (milestone.sequenceNo) {
        if (seqSet.has(milestone.sequenceNo)) {
          errors.milestones = 'Milestone sequence numbers must be unique.'
          break
        }
        seqSet.add(milestone.sequenceNo)
      }
    }
  }

  return errors
}

export function validateProjectApplyForm(
  values: ProjectApplyFormValues,
): FieldErrors<Record<keyof ProjectApplyFormValues, string>> {
  const errors: FieldErrors<Record<keyof ProjectApplyFormValues, string>> = {}
  const motivation = values.motivation.trim()
  if (motivation.length < 10) errors.motivation = 'Enter at least 10 characters explaining your interest.'
  else if (motivation.length > 1000) errors.motivation = 'Motivation must be 1000 characters or fewer.'

  if (values.preferredTeamName.trim().length > 120) {
    errors.preferredTeamName = 'Preferred team name must be 120 characters or fewer.'
  }
  if (values.bookingId.trim() && (!Number.isInteger(Number(values.bookingId)) || Number(values.bookingId) < 1)) {
    errors.bookingId = 'Booking ID must be a positive number.'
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
  } else if (repo.length > 500) {
    errors.repositoryUrl = 'Repository URL must be 500 characters or fewer.'
  }

  if (demo && !isValidHttpUrl(demo)) {
    errors.demonstrationUrl = 'Enter a valid http:// or https:// demonstration URL.'
  } else if (demo.length > 500) {
    errors.demonstrationUrl = 'Demonstration URL must be 500 characters or fewer.'
  }

  if (values.attachment && !isSupportedSubmissionFile(values.attachment)) {
    errors.attachment = 'Select a PDF, JPG, JPEG, or PNG file up to 2 MB.'
  }

  if (values.notes.trim().length > 1000) {
    errors.notes = 'Submission notes must be 1000 characters or fewer.'
  }

  return errors
}

export function validateSubmissionReviewForm(
  decision: SubmissionDecision,
  feedback: string,
): string | null {
  const trimmed = feedback.trim()
  if (trimmed.length < 3) {
    return decision === 'REQUEST_REVISION'
      ? 'Enter revision feedback of at least 3 characters.'
      : 'Enter review feedback of at least 3 characters.'
  }
  if (trimmed.length > 2000) {
    return 'Feedback must be 2000 characters or fewer.'
  }
  return null
}
