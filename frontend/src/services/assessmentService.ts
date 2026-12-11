import axios from 'axios'
import { authorized } from '../context/authSession'
import type {
  AssessmentCandidate,
  AssessmentFilterParams,
  AssessmentPage,
  AssessmentReviewDecision,
  AssessmentServiceResult,
  AssessmentUpsertPayload,
  CollegeAssessmentRecord,
  CollegeAssessmentResponse,
  IndustryAssessmentDetail,
  IndustryAssessmentItem,
  IndustryMentorStaffOption,
  MentorAssignmentView,
  SessionAssessmentSummary,
  StudentAssessmentResult,
  StudentVerifiedSkill,
} from '../types/assessment'
import type { Opportunity, OpportunitySession } from '../types/opportunity'
import type { CollegeDepartmentOption } from '../types/request'
import { listIndustryOpportunities, listOpportunitySessions } from './opportunityService'
import { fetchCollegeDepartmentsForRequests } from './requestService'
import { buildApiQuery } from './serviceHelpers'

function isMissingAssessmentEndpoint(failure: unknown): boolean {
  if (!axios.isAxiosError(failure)) return false
  const status = failure.response?.status
  if (status === 501) return true
  if (status !== 404) return false
  const message =
    typeof failure.response?.data === 'object'
    && failure.response?.data !== null
    && 'message' in failure.response.data
    && typeof (failure.response.data as { message?: unknown }).message === 'string'
      ? (failure.response.data as { message: string }).message
      : ''
  return message.toLowerCase().includes('no static resource')
}

/**
 * Confirmed backend API: GET /api/v1/college/departments (CollegeController.java).
 */
export async function fetchCollegeDepartmentsForAssessments(): Promise<CollegeDepartmentOption[]> {
  return fetchCollegeDepartmentsForRequests()
}

/**
 * Confirmed backend APIs:
 * - GET /api/v1/industry/opportunities
 * - GET /api/v1/industry/sessions
 */
export async function listIndustryAssessmentOptions(): Promise<
  AssessmentServiceResult<{
    opportunities: Opportunity[]
    sessionsByOpportunity: Record<number, OpportunitySession[]>
  }>
> {
  const [oppRes, sessRes] = await Promise.all([
    listIndustryOpportunities({
      search: '',
      exposureType: '',
      status: '',
      pricingType: '',
      page: 0,
      size: 100,
    }),
    listOpportunitySessions(null),
  ])

  if (oppRes.status === 'unavailable' || sessRes.status === 'unavailable') {
    return {
      status: 'unavailable',
      reason: 'Industry opportunity or session endpoints are unavailable on the current backend instance.',
    }
  }

  const sessionsByOpportunity: Record<number, OpportunitySession[]> = {}
  for (const session of sessRes.data) {
    if (!sessionsByOpportunity[session.opportunityId]) {
      sessionsByOpportunity[session.opportunityId] = []
    }
    sessionsByOpportunity[session.opportunityId].push(session)
  }

  return {
    status: 'available',
    data: {
      opportunities: oppRes.data.items,
      sessionsByOpportunity,
    },
  }
}

/**
 * Confirmed backend API: GET /api/v1/industry/staff?role=INDUSTRY_MENTOR&status=ACTIVE
 * Restricted to INDUSTRY_ADMIN; gracefully returns empty array for other roles.
 */
export async function listActiveIndustryMentors(): Promise<IndustryMentorStaffOption[]> {
  try {
    const query = buildApiQuery({ role: 'INDUSTRY_MENTOR', status: 'ACTIVE' })
    const items = await authorized<IndustryMentorStaffOption[]>('get', `/industry/staff${query}`)
    return items.filter(item => item.userId !== null)
  } catch {
    return []
  }
}

// ---------------------------------------------------------------------------
// Student Assessment & Verified Skills Endpoints (Read-only, PUBLISHED only)
// ---------------------------------------------------------------------------

/**
 * Confirmed backend API: GET /api/v1/student/assessments (StudentAssessmentController.java).
 */
export async function listStudentAssessments(
  filters: Pick<AssessmentFilterParams, 'search' | 'exposureType' | 'page' | 'size'>,
): Promise<AssessmentServiceResult<AssessmentPage<StudentAssessmentResult>>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<AssessmentPage<StudentAssessmentResult>>(
      'get',
      `/student/assessments${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAssessmentEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Student assessment API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/student/assessments/{assessmentId}.
 */
export async function getStudentAssessment(assessmentId: number): Promise<StudentAssessmentResult> {
  return authorized<StudentAssessmentResult>('get', `/student/assessments/${assessmentId}`)
}

/**
 * Confirmed backend API: GET /api/v1/student/skills (StudentAssessmentController.java).
 */
export async function listStudentVerifiedSkills(): Promise<AssessmentServiceResult<StudentVerifiedSkill[]>> {
  try {
    const data = await authorized<StudentVerifiedSkill[]>('get', '/student/skills')
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAssessmentEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Student verified skills API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

// ---------------------------------------------------------------------------
// Industry Assessment, Candidate, Mentor Assignment & Publication Endpoints
// ---------------------------------------------------------------------------

/**
 * Confirmed backend APIs:
 * - GET /api/v1/industry/sessions/{sessionId}/assessments/candidates (when sessionId is present)
 * - GET /api/v1/industry/assessments/candidates (across sessions)
 */
export async function listIndustryAssessmentCandidates(
  filters: AssessmentFilterParams,
): Promise<AssessmentServiceResult<AssessmentPage<AssessmentCandidate>>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      opportunityId: filters.opportunityId.trim(),
      eligibleOnly: filters.eligibleOnly ? true : undefined,
      page: filters.page,
      size: filters.size,
    })
    const path = filters.sessionId.trim()
      ? `/industry/sessions/${filters.sessionId.trim()}/assessments/candidates${buildApiQuery({
        search: filters.search.trim(),
        eligibleOnly: filters.eligibleOnly ? true : undefined,
        page: filters.page,
        size: filters.size,
      })}`
      : `/industry/assessments/candidates${query}`
    const data = await authorized<AssessmentPage<AssessmentCandidate>>('get', path)
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAssessmentEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Industry assessment candidates API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/industry/sessions/{sessionId}/mentors
 */
export async function listSessionMentors(sessionId: number): Promise<MentorAssignmentView[]> {
  return authorized<MentorAssignmentView[]>('get', `/industry/sessions/${sessionId}/mentors`)
}

/**
 * Confirmed backend API: POST /api/v1/industry/sessions/{sessionId}/mentors
 */
export async function assignSessionMentor(
  sessionId: number,
  mentorUserId: number,
): Promise<MentorAssignmentView> {
  return authorized<MentorAssignmentView>('post', `/industry/sessions/${sessionId}/mentors`, {
    mentorUserId,
  })
}

/**
 * Confirmed backend API: DELETE /api/v1/industry/sessions/{sessionId}/mentors/{mentorUserId}
 */
export async function removeSessionMentor(
  sessionId: number,
  mentorUserId: number,
): Promise<void> {
  await authorized<void>('delete', `/industry/sessions/${sessionId}/mentors/${mentorUserId}`)
}

/**
 * Confirmed backend API: GET /api/v1/industry/assessments
 */
export async function listIndustryAssessments(
  filters: AssessmentFilterParams,
): Promise<AssessmentServiceResult<AssessmentPage<IndustryAssessmentItem>>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      status: filters.status,
      sessionId: filters.sessionId.trim(),
      opportunityId: filters.opportunityId.trim(),
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<AssessmentPage<IndustryAssessmentItem>>(
      'get',
      `/industry/assessments${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAssessmentEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Industry assessments API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/industry/assessments/{assessmentId}
 */
export async function getIndustryAssessment(
  assessmentId: number,
): Promise<IndustryAssessmentDetail> {
  return authorized<IndustryAssessmentDetail>('get', `/industry/assessments/${assessmentId}`)
}

/**
 * Confirmed backend API: GET /api/v1/industry/sessions/{sessionId}/assessments/summary
 */
export async function getIndustrySessionAssessmentSummary(
  sessionId: number,
): Promise<SessionAssessmentSummary> {
  return authorized<SessionAssessmentSummary>('get', `/industry/sessions/${sessionId}/assessments/summary`)
}

/**
 * Confirmed backend API: POST /api/v1/industry/assessments
 */
export async function createIndustryAssessment(
  bookingParticipantId: number,
  payload: AssessmentUpsertPayload,
): Promise<IndustryAssessmentDetail> {
  return authorized<IndustryAssessmentDetail>('post', '/industry/assessments', {
    bookingParticipantId,
    ...payload,
  })
}

/**
 * Confirmed backend API: PUT /api/v1/industry/assessments/{assessmentId}
 */
export async function updateIndustryAssessmentDraft(
  assessmentId: number,
  payload: AssessmentUpsertPayload,
): Promise<IndustryAssessmentDetail> {
  return authorized<IndustryAssessmentDetail>('put', `/industry/assessments/${assessmentId}`, payload)
}

/**
 * Confirmed backend API: POST /api/v1/industry/assessments/{assessmentId}/submit
 */
export async function submitIndustryAssessment(
  assessmentId: number,
): Promise<IndustryAssessmentDetail> {
  return authorized<IndustryAssessmentDetail>('post', `/industry/assessments/${assessmentId}/submit`)
}

/**
 * Confirmed backend API: POST /api/v1/industry/assessments/{assessmentId}/revise
 */
export async function reviseIndustryAssessment(
  assessmentId: number,
): Promise<IndustryAssessmentDetail> {
  return authorized<IndustryAssessmentDetail>('post', `/industry/assessments/${assessmentId}/revise`)
}

/**
 * Confirmed backend API: POST /api/v1/industry/assessments/{assessmentId}/publish
 * Restricted to INDUSTRY_ADMIN and requires attendanceWindowStatus === 'FINALIZED'.
 */
export async function publishAssessmentResults(
  assessmentId: number,
  reason?: string,
): Promise<IndustryAssessmentDetail> {
  return authorized<IndustryAssessmentDetail>('post', `/industry/assessments/${assessmentId}/publish`, {
    reason: reason?.trim() || null,
  })
}

// ---------------------------------------------------------------------------
// College Assessment Monitoring & Review Endpoints
// ---------------------------------------------------------------------------

/**
 * Confirmed backend API: GET /api/v1/college/assessments
 */
export async function listCollegeAssessmentMonitoring(
  filters: AssessmentFilterParams,
): Promise<AssessmentServiceResult<CollegeAssessmentResponse>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      status: filters.status,
      departmentId: filters.departmentId.trim(),
      opportunityId: filters.opportunityId.trim(),
      sessionId: filters.sessionId.trim(),
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<CollegeAssessmentResponse>('get', `/college/assessments${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAssessmentEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'College assessment API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/college/assessments/{assessmentId}
 */
export async function getCollegeAssessment(
  assessmentId: number,
): Promise<CollegeAssessmentRecord> {
  return authorized<CollegeAssessmentRecord>('get', `/college/assessments/${assessmentId}`)
}

/**
 * Confirmed backend API: GET /api/v1/college/bookings/{bookingId}/assessments
 */
export async function listCollegeBookingAssessments(
  bookingId: number,
  filters: Pick<AssessmentFilterParams, 'search' | 'status' | 'page' | 'size'>,
): Promise<AssessmentServiceResult<CollegeAssessmentResponse>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      status: filters.status,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<CollegeAssessmentResponse>(
      'get',
      `/college/bookings/${bookingId}/assessments${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAssessmentEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'College booking assessments API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/college/sessions/{sessionId}/assessments/summary
 */
export async function getCollegeSessionAssessmentSummary(
  sessionId: number,
): Promise<SessionAssessmentSummary> {
  return authorized<SessionAssessmentSummary>('get', `/college/sessions/${sessionId}/assessments/summary`)
}

/**
 * Confirmed backend API: POST /api/v1/college/assessments/{assessmentId}/review
 * Authorized for COLLEGE_ADMIN and department-scoped FACULTY_COORDINATOR.
 */
export async function reviewCollegeAssessment(
  assessmentId: number,
  decision: AssessmentReviewDecision,
  rationale: string,
): Promise<CollegeAssessmentRecord> {
  return authorized<CollegeAssessmentRecord>('post', `/college/assessments/${assessmentId}/review`, {
    decision,
    rationale: rationale.trim(),
  })
}
