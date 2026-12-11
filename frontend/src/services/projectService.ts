import { authorized } from '../context/authSession'
import type {
  CollegeProjectMonitorRecord,
  IndustryMentorOption,
  Project,
  ProjectFilterParams,
  ProjectFormValues,
  ProjectPage,
  ProjectServiceResult,
  ProjectSubmission,
  ProjectSubmissionFormValues,
} from '../types/project'
import type { CollegeDepartmentOption } from '../types/request'
import { fetchCollegeDepartmentsForRequests } from './requestService'

const PENDING_PROJECT_API =
  'Project management, milestone submission and mentor review backend endpoints are not available yet on origin/feature/backend. Live project records and mutations remain disabled until Developer 1 implements them.'

type IndustryStaffApiItem = {
  userId: number | null
  invitationId: number | null
  name: string
  email: string
  role: string
  status: string
}

/**
 * Confirmed backend API: GET /api/v1/industry/staff?status=ACTIVE (IndustryController.java).
 * Restricted to INDUSTRY_ADMIN on the backend.
 */
export async function fetchEligibleIndustryMentors(): Promise<IndustryMentorOption[]> {
  const staff = await authorized<IndustryStaffApiItem[]>('get', '/industry/staff?status=ACTIVE')
  return staff
    .filter(
      item =>
        item.userId !== null
        && (item.role === 'INDUSTRY_MENTOR' || item.role === 'INDUSTRY_SUPERVISOR'),
    )
    .map(item => ({
      userId: item.userId as number,
      name: item.name,
      email: item.email,
      role: item.role,
    }))
}

/**
 * Confirmed backend API: GET /api/v1/college/departments (CollegeController.java).
 */
export async function fetchCollegeDepartmentsForProjects(): Promise<CollegeDepartmentOption[]> {
  return fetchCollegeDepartmentsForRequests()
}

export async function listStudentProjects(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<Project>>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_PROJECT_API,
  }
}

export async function submitProjectDeliverable(
  projectId: number,
  values: ProjectSubmissionFormValues,
): Promise<ProjectServiceResult<ProjectSubmission>> {
  void projectId
  void values
  return {
    status: 'unavailable',
    reason:
      'Project deliverable and file upload submissions are disabled until Developer 1 implements the Project Submission APIs.',
  }
}

export async function listIndustryProjects(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<Project>>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_PROJECT_API,
  }
}

export async function createIndustryProject(
  values: ProjectFormValues,
): Promise<ProjectServiceResult<Project>> {
  void values
  return {
    status: 'unavailable',
    reason: 'Creating industry projects is disabled until Developer 1 implements the Industry Project APIs.',
  }
}

export async function reviewProjectSubmission(
  projectId: number,
  submissionId: number,
  decision: 'APPROVE' | 'REQUEST_REVISION',
  feedback: string,
): Promise<ProjectServiceResult<void>> {
  void projectId
  void submissionId
  void decision
  void feedback
  return {
    status: 'unavailable',
    reason: 'Submission review and revision requests are disabled until the Project Review APIs are available.',
  }
}

export async function completeIndustryProject(
  projectId: number,
  reason: string,
): Promise<ProjectServiceResult<void>> {
  void projectId
  void reason
  return {
    status: 'unavailable',
    reason: 'Completing projects is disabled until Developer 1 implements the Project Completion API.',
  }
}

export async function listCollegeProjectMonitoring(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<CollegeProjectMonitorRecord>>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_PROJECT_API,
  }
}
