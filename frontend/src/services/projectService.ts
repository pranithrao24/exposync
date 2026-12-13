import { authorized } from '../context/authSession'
import type { CollegeDepartmentOption } from '../types/request'
import type {
  CollegeProjectMonitorRecord,
  CollegeRequestDecision,
  IndustryMentorOption,
  MilestoneRequest,
  Project,
  ProjectApplyFormValues,
  ProjectFilterParams,
  ProjectFormValues,
  ProjectMilestone,
  ProjectPage,
  ProjectParticipationRequest,
  ProjectServiceResult,
  ProjectSubmission,
  ProjectSubmissionFormValues,
  SubmissionDecision,
} from '../types/project'
import {
  buildApiQuery,
  isCollectionEndpointUnavailable,
  isResourceEndpointUnavailable,
  triggerBlobDownload,
} from './serviceHelpers'

export const PROJECT_UNAVAILABLE_MESSAGE =
  'Live industry project endpoints are not yet available on the connected backend.'

type IndustryStaffRecord = {
  userId: number
  name: string
  email: string
  role: string
  status: string
}

type CollegeStudentSummary = {
  studentUserId?: number
  userId?: number
  id: number
  fullName?: string
  name?: string
  email: string
  rollNumber?: string | null
  departmentId?: number | null
  departmentName?: string | null
  verificationStatus?: string
}

export type CollegeStudentOption = {
  userId: number
  name: string
  email: string
  rollNumber: string | null
  departmentId: number | null
  departmentName: string | null
}

function buildProjectRequestBody(values: ProjectFormValues, includePublishAndMilestones: boolean) {
  const capacityNum = Number(values.capacity)
  const payload: Record<string, unknown> = {
    title: values.title.trim(),
    description: values.description.trim(),
    opportunityId: values.opportunityId ? Number(values.opportunityId) : null,
    exposureType: values.exposureType,
    mode: values.mode,
    teamName: values.teamName.trim() || null,
    mentorUserId: values.mentorUserId ? Number(values.mentorUserId) : null,
    objectives: values.objectives.trim(),
    requirements: values.requirements.trim() || null,
    submissionInstructions: values.submissionInstructions.trim() || null,
    capacity: Number.isInteger(capacityNum) && capacityNum >= 1 ? capacityNum : values.mode === 'TEAM' ? 5 : 1,
    startDate: values.startDate,
    deadline: values.deadline,
  }
  if (includePublishAndMilestones) {
    payload.publish = values.publish
    payload.milestones = values.milestones.map((m, index) => ({
      title: m.title.trim(),
      description: m.description.trim() || null,
      dueDate: m.dueDate || null,
      sequenceNo: m.sequenceNo ?? index + 1,
    }))
  }
  return payload
}

export function buildStudentSubmissionPayload(
  values: ProjectSubmissionFormValues,
): FormData | Record<string, unknown> {
  if (values.attachment) {
    const form = new FormData()
    if (values.milestoneId) form.set('milestoneId', values.milestoneId)
    if (values.textContent.trim()) form.set('textContent', values.textContent.trim())
    if (values.repositoryUrl.trim()) form.set('repositoryUrl', values.repositoryUrl.trim())
    if (values.demonstrationUrl.trim()) form.set('demonstrationUrl', values.demonstrationUrl.trim())
    if (values.notes.trim()) form.set('notes', values.notes.trim())
    form.set('attachment', values.attachment)
    return form
  }

  return {
    milestoneId: values.milestoneId ? Number(values.milestoneId) : null,
    textContent: values.textContent.trim() || null,
    repositoryUrl: values.repositoryUrl.trim() || null,
    demonstrationUrl: values.demonstrationUrl.trim() || null,
    notes: values.notes.trim() || null,
  }
}

export async function fetchEligibleIndustryMentors(): Promise<IndustryMentorOption[]> {
  const staff = await authorized<IndustryStaffRecord[]>('get', '/industry/staff')
  return staff
    .filter(
      member =>
        member.status === 'ACTIVE' &&
        (member.role === 'INDUSTRY_MENTOR' || member.role === 'INDUSTRY_SUPERVISOR'),
    )
    .map(member => ({
      userId: member.userId,
      name: member.name,
      email: member.email,
      role: member.role,
    }))
}

export async function fetchCollegeDepartmentsForProjects(): Promise<CollegeDepartmentOption[]> {
  return authorized<CollegeDepartmentOption[]>('get', '/college/departments')
}

export async function fetchCollegeStudentsForProjects(): Promise<CollegeStudentOption[]> {
  const page = await authorized<{ items: CollegeStudentSummary[] }>('get', '/college/students?size=50&page=0')
  return (page.items ?? []).map(item => ({
    userId: item.studentUserId ?? item.userId ?? item.id,
    name: item.fullName ?? item.name ?? item.email,
    email: item.email,
    rollNumber: item.rollNumber ?? null,
    departmentId: item.departmentId ?? null,
    departmentName: item.departmentName ?? null,
  }))
}

// ============================================================================
// Industry Project Endpoints (14)
// ============================================================================

export async function listIndustryProjects(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<Project>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<ProjectPage<Project>>('get', `/industry/projects${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function getIndustryProject(
  projectId: number,
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>('get', `/industry/projects/${projectId}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function createIndustryProject(
  values: ProjectFormValues,
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>(
      'post',
      '/industry/projects',
      buildProjectRequestBody(values, true),
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function updateIndustryProject(
  projectId: number,
  values: ProjectFormValues,
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>(
      'put',
      `/industry/projects/${projectId}`,
      buildProjectRequestBody(values, false),
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function publishIndustryProject(
  projectId: number,
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>('post', `/industry/projects/${projectId}/publish`)
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function assignIndustryProjectMentor(
  projectId: number,
  mentorUserId: number,
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>(
      'post',
      `/industry/projects/${projectId}/mentor`,
      { mentorUserId },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function addIndustryProjectMilestone(
  projectId: number,
  milestone: MilestoneRequest,
): Promise<ProjectServiceResult<ProjectMilestone>> {
  try {
    const data = await authorized<ProjectMilestone>(
      'post',
      `/industry/projects/${projectId}/milestones`,
      {
        title: milestone.title.trim(),
        description: milestone.description.trim() || null,
        dueDate: milestone.dueDate || null,
        sequenceNo: milestone.sequenceNo ?? null,
      },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function assignIndustryProjectParticipant(
  projectId: number,
  payload: { studentUserId: number; bookingId?: number | null; teamName?: string | null },
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>('post', `/industry/projects/${projectId}/participants`, {
      studentUserId: payload.studentUserId,
      bookingId: payload.bookingId ?? null,
      teamName: payload.teamName?.trim() || null,
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function removeIndustryProjectParticipant(
  projectId: number,
  studentUserId: number,
  reason?: string,
): Promise<ProjectServiceResult<Project>> {
  const query = buildApiQuery({ reason: reason?.trim() || undefined })
  try {
    const data = await authorized<Project>(
      'delete',
      `/industry/projects/${projectId}/participants/${studentUserId}${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function reviewProjectSubmission(
  projectId: number,
  submissionId: number,
  decision: SubmissionDecision,
  feedback: string,
): Promise<ProjectServiceResult<ProjectSubmission>> {
  try {
    const data = await authorized<ProjectSubmission>(
      'post',
      `/industry/projects/${projectId}/submissions/${submissionId}/review`,
      { decision, feedback: feedback.trim() },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function downloadIndustryProjectAttachment(
  projectId: number,
  submissionId: number,
  fileName: string,
): Promise<void> {
  const blob = await authorized<Blob>(
    'get',
    `/industry/projects/${projectId}/submissions/${submissionId}/attachment`,
    undefined,
    'blob',
  )
  triggerBlobDownload(blob, fileName || `submission-${submissionId}`)
}

export async function completeIndustryProject(
  projectId: number,
  reason?: string,
): Promise<ProjectServiceResult<Project>> {
  try {
    const body = reason?.trim() ? { reason: reason.trim() } : undefined
    const data = await authorized<Project>('post', `/industry/projects/${projectId}/complete`, body)
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function closeIndustryProject(
  projectId: number,
  reason?: string,
): Promise<ProjectServiceResult<Project>> {
  try {
    const body = reason?.trim() ? { reason: reason.trim() } : undefined
    const data = await authorized<Project>('post', `/industry/projects/${projectId}/close`, body)
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function cancelIndustryProject(
  projectId: number,
  reason: string,
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>('post', `/industry/projects/${projectId}/cancel`, {
      reason: reason.trim(),
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

// ============================================================================
// College Project Endpoints (7)
// ============================================================================

export async function listCollegeProjectMonitoring(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<CollegeProjectMonitorRecord>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    departmentId: filters.departmentId ? Number(filters.departmentId) : undefined,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<ProjectPage<CollegeProjectMonitorRecord>>(
      'get',
      `/college/projects${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function listCollegeAvailableProjects(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<Project>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<ProjectPage<Project>>('get', `/college/projects/available${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function listCollegeProjectRequests(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<ProjectParticipationRequest>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<ProjectPage<ProjectParticipationRequest>>(
      'get',
      `/college/projects/requests${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function getCollegeProject(
  projectId: number,
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>('get', `/college/projects/${projectId}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function decideCollegeProjectRequest(
  requestId: number,
  payload: { decision: CollegeRequestDecision; remarks?: string; teamName?: string },
): Promise<ProjectServiceResult<ProjectParticipationRequest>> {
  try {
    const data = await authorized<ProjectParticipationRequest>(
      'post',
      `/college/projects/requests/${requestId}/decision`,
      {
        decision: payload.decision,
        remarks: payload.remarks?.trim() || null,
        teamName: payload.teamName?.trim() || null,
      },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function nominateCollegeStudentForProject(
  projectId: number,
  payload: {
    studentUserId: number
    bookingId?: number | null
    teamName?: string | null
    remarks?: string | null
  },
): Promise<ProjectServiceResult<ProjectParticipationRequest>> {
  try {
    const data = await authorized<ProjectParticipationRequest>(
      'post',
      `/college/projects/${projectId}/nominations`,
      {
        studentUserId: payload.studentUserId,
        bookingId: payload.bookingId ?? null,
        teamName: payload.teamName?.trim() || null,
        remarks: payload.remarks?.trim() || null,
      },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function downloadCollegeProjectAttachment(
  projectId: number,
  submissionId: number,
  fileName: string,
): Promise<void> {
  const blob = await authorized<Blob>(
    'get',
    `/college/projects/${projectId}/submissions/${submissionId}/attachment`,
    undefined,
    'blob',
  )
  triggerBlobDownload(blob, fileName || `submission-${submissionId}`)
}

// ============================================================================
// Student Project Endpoints (8 routes / 9 handlers)
// ============================================================================

export async function discoverStudentProjects(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<Project>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<ProjectPage<Project>>('get', `/student/projects/discover${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function listStudentProjects(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<Project>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<ProjectPage<Project>>('get', `/student/projects${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function listStudentProjectRequests(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<ProjectParticipationRequest>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<ProjectPage<ProjectParticipationRequest>>(
      'get',
      `/student/projects/requests${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function getStudentProject(
  projectId: number,
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>('get', `/student/projects/${projectId}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function applyForStudentProject(
  projectId: number,
  values: ProjectApplyFormValues,
): Promise<ProjectServiceResult<ProjectParticipationRequest>> {
  try {
    const data = await authorized<ProjectParticipationRequest>(
      'post',
      `/student/projects/${projectId}/requests`,
      {
        motivation: values.motivation.trim(),
        preferredTeamName: values.preferredTeamName.trim() || null,
        bookingId: values.bookingId.trim() ? Number(values.bookingId.trim()) : null,
      },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function withdrawStudentProjectRequest(
  requestId: number,
): Promise<ProjectServiceResult<ProjectParticipationRequest>> {
  try {
    const data = await authorized<ProjectParticipationRequest>(
      'post',
      `/student/projects/requests/${requestId}/withdraw`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function submitProjectDeliverable(
  projectId: number,
  values: ProjectSubmissionFormValues,
): Promise<ProjectServiceResult<ProjectSubmission>> {
  try {
    const data = await authorized<ProjectSubmission>(
      'post',
      `/student/projects/${projectId}/submissions`,
      buildStudentSubmissionPayload(values),
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function downloadStudentProjectAttachment(
  projectId: number,
  submissionId: number,
  fileName: string,
): Promise<void> {
  const blob = await authorized<Blob>(
    'get',
    `/student/projects/${projectId}/submissions/${submissionId}/attachment`,
    undefined,
    'blob',
  )
  triggerBlobDownload(blob, fileName || `submission-${submissionId}`)
}

// ============================================================================
// Platform Admin Project Endpoints (2)
// ============================================================================

export async function listAdminProjects(
  filters: ProjectFilterParams,
): Promise<ProjectServiceResult<ProjectPage<Project>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    industryId: filters.industryId ? Number(filters.industryId) : undefined,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<ProjectPage<Project>>('get', `/admin/projects${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}

export async function getAdminProject(
  projectId: number,
): Promise<ProjectServiceResult<Project>> {
  try {
    const data = await authorized<Project>('get', `/admin/projects/${projectId}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PROJECT_UNAVAILABLE_MESSAGE }
    }
    throw failure
  }
}
