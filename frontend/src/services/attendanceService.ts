import axios from 'axios'
import { authorized } from '../context/authSession'
import { mapQrHttpErrorToResult } from '../types/attendance'
import type {
  AttendanceCorrectionStatus,
  AttendanceFilterParams,
  AttendancePage,
  AttendanceQrToken,
  AttendanceServiceResult,
  AttendanceStatus,
  AttendanceWindow,
  CollegeAttendanceResponse,
  IndustryAttendanceRosterItem,
  IndustryRosterResponse,
  QrAction,
  QrVerificationResult,
  StudentAttendanceRecord,
} from '../types/attendance'
import type { Opportunity, OpportunitySession } from '../types/opportunity'
import type { CollegeDepartmentOption } from '../types/request'
import { listIndustryOpportunities, listOpportunitySessions } from './opportunityService'
import { fetchCollegeDepartmentsForRequests } from './requestService'
import { buildApiQuery } from './serviceHelpers'

function isMissingAttendanceEndpoint(failure: unknown): boolean {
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
export async function fetchCollegeDepartmentsForAttendance(): Promise<CollegeDepartmentOption[]> {
  return fetchCollegeDepartmentsForRequests()
}

/**
 * Confirmed backend API: GET /api/v1/student/attendance (StudentAttendanceController.java).
 */
export async function listStudentAttendanceRecords(
  filters: AttendanceFilterParams,
): Promise<AttendanceServiceResult<AttendancePage<StudentAttendanceRecord>>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      attendanceStatus: filters.attendanceStatus,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<AttendancePage<StudentAttendanceRecord>>(
      'get',
      `/student/attendance${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Student attendance API is not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/student/attendance/{participantId} (StudentAttendanceController.java).
 */
export async function getStudentAttendanceRecord(
  participantId: number,
): Promise<StudentAttendanceRecord> {
  return authorized<StudentAttendanceRecord>('get', `/student/attendance/${participantId}`)
}

/**
 * Confirmed backend API: GET /api/v1/student/bookings/{bookingId}/attendance/qr?sessionId=...
 * Strictly read-only status metadata (`token: null`).
 */
export async function getStudentAttendanceQr(
  bookingId: number,
  sessionId: number,
): Promise<AttendanceServiceResult<AttendanceQrToken>> {
  try {
    const query = buildApiQuery({ sessionId })
    const data = await authorized<AttendanceQrToken>(
      'get',
      `/student/bookings/${bookingId}/attendance/qr${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Attendance QR endpoint is not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/student/bookings/{bookingId}/attendance/qr?sessionId=...
 * Issues an initial or rotated opaque PARTICIPANT_QR pass.
 */
export async function issueStudentAttendanceQr(
  bookingId: number,
  sessionId: number,
): Promise<AttendanceServiceResult<AttendanceQrToken>> {
  try {
    const query = buildApiQuery({ sessionId })
    const data = await authorized<AttendanceQrToken>(
      'post',
      `/student/bookings/${bookingId}/attendance/qr${query}`,
      { sessionId },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Attendance QR issuance endpoint is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/student/bookings/{bookingId}/attendance/qr/refresh?sessionId=...
 * Rotates an existing PARTICIPANT_QR pass and revokes prior tokens for the session.
 */
export async function refreshStudentAttendanceQr(
  bookingId: number,
  sessionId: number,
): Promise<AttendanceServiceResult<AttendanceQrToken>> {
  try {
    const query = buildApiQuery({ sessionId })
    const data = await authorized<AttendanceQrToken>(
      'post',
      `/student/bookings/${bookingId}/attendance/qr/refresh${query}`,
      { sessionId },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Attendance QR refresh endpoint is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/student/attendance/qr-submit (StudentAttendanceController.java).
 */
export async function submitStudentSessionQr(
  token: string,
  action: QrAction = 'CHECK_IN',
): Promise<QrVerificationResult> {
  try {
    return await authorized<QrVerificationResult>('post', '/student/attendance/qr-submit', {
      token: token.trim(),
      action,
    })
  } catch (failure) {
    return mapQrHttpErrorToResult(failure)
  }
}

/**
 * Confirmed backend APIs:
 * - GET /api/v1/industry/opportunities
 * - GET /api/v1/industry/sessions
 */
export async function listIndustryAttendanceOptions(): Promise<
  AttendanceServiceResult<{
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
      reason: 'Industry opportunity or session catalog API is unavailable on the current backend instance.',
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
 * Confirmed backend APIs:
 * - GET /api/v1/industry/sessions/{sessionId}/attendance (when sessionId is selected)
 * - GET /api/v1/industry/attendance/roster (across all industry sessions)
 */
export async function getIndustrySessionRoster(
  sessionId: number | null,
  filters: AttendanceFilterParams,
): Promise<AttendanceServiceResult<IndustryRosterResponse>> {
  try {
    const query = buildApiQuery({
      sessionId: sessionId ?? undefined,
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      attendanceStatus: filters.attendanceStatus,
      page: filters.page,
      size: filters.size,
    })
    const path =
      sessionId !== null
        ? `/industry/sessions/${sessionId}/attendance${buildApiQuery({
          search: filters.search.trim(),
          exposureType: filters.exposureType,
          attendanceStatus: filters.attendanceStatus,
          page: filters.page,
          size: filters.size,
        })}`
        : `/industry/attendance/roster${query}`

    const data = await authorized<IndustryRosterResponse>('get', path)
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Industry attendance roster API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/industry/sessions/{sessionId}/attendance/window/open
 */
export async function openIndustryAttendanceWindow(
  sessionId: number,
): Promise<AttendanceWindow> {
  return authorized<AttendanceWindow>('post', `/industry/sessions/${sessionId}/attendance/window/open`)
}

/**
 * Confirmed backend API: POST /api/v1/industry/sessions/{sessionId}/attendance/window/close
 */
export async function closeIndustryAttendanceWindow(
  sessionId: number,
): Promise<AttendanceWindow> {
  return authorized<AttendanceWindow>('post', `/industry/sessions/${sessionId}/attendance/window/close`)
}

/**
 * Confirmed backend API: POST /api/v1/industry/sessions/{sessionId}/attendance/finalize
 * Restricted to INDUSTRY_ADMIN.
 */
export async function finalizeIndustrySessionAttendance(
  sessionId: number,
): Promise<AttendanceWindow> {
  return authorized<AttendanceWindow>('post', `/industry/sessions/${sessionId}/attendance/finalize`)
}

/**
 * Confirmed backend API: POST /api/v1/industry/sessions/{sessionId}/attendance/qr
 * Generates a rotated SESSION_QR token.
 */
export async function generateIndustrySessionQr(
  sessionId: number,
): Promise<AttendanceServiceResult<AttendanceQrToken>> {
  try {
    const data = await authorized<AttendanceQrToken>(
      'post',
      `/industry/sessions/${sessionId}/attendance/qr`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Industry session QR endpoint is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/industry/sessions/{sessionId}/attendance/qr/regenerate
 */
export async function regenerateIndustrySessionQr(
  sessionId: number,
): Promise<AttendanceQrToken> {
  return authorized<AttendanceQrToken>(
    'post',
    `/industry/sessions/${sessionId}/attendance/qr/regenerate`,
  )
}

/**
 * Confirmed backend API: POST /api/v1/industry/sessions/{sessionId}/attendance/qr/revoke
 */
export async function revokeIndustrySessionQr(
  sessionId: number,
): Promise<AttendanceQrToken> {
  return authorized<AttendanceQrToken>(
    'post',
    `/industry/sessions/${sessionId}/attendance/qr/revoke`,
  )
}

/**
 * Confirmed backend API: POST /api/v1/industry/sessions/{sessionId}/attendance/verify-qr
 */
export async function verifyAttendanceQrToken(
  sessionId: number,
  token: string,
  action: QrAction,
): Promise<QrVerificationResult> {
  try {
    return await authorized<QrVerificationResult>(
      'post',
      `/industry/sessions/${sessionId}/attendance/verify-qr`,
      { token: token.trim(), action },
    )
  } catch (failure) {
    return mapQrHttpErrorToResult(failure)
  }
}

/**
 * Confirmed backend API: POST /api/v1/industry/attendance/{participantId}/manual
 */
export async function updateManualAttendance(
  participantId: number,
  targetStatus: AttendanceStatus,
  reason: string,
): Promise<AttendanceServiceResult<IndustryAttendanceRosterItem>> {
  try {
    const data = await authorized<IndustryAttendanceRosterItem>(
      'post',
      `/industry/attendance/${participantId}/manual`,
      { targetStatus, reason: reason.trim() },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Manual attendance marking API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/industry/attendance/{participantId}/correction-decision
 * Restricted to INDUSTRY_ADMIN.
 */
export async function decideAttendanceCorrection(
  participantId: number,
  decision: Extract<AttendanceCorrectionStatus, 'APPROVED' | 'REJECTED'>,
  reason: string,
): Promise<AttendanceServiceResult<IndustryAttendanceRosterItem>> {
  try {
    const data = await authorized<IndustryAttendanceRosterItem>(
      'post',
      `/industry/attendance/${participantId}/correction-decision`,
      { decision, reason: reason.trim() },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Attendance correction decision API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/college/attendance (CollegeAttendanceController.java).
 */
export async function listCollegeAttendanceRecords(
  filters: AttendanceFilterParams,
): Promise<AttendanceServiceResult<CollegeAttendanceResponse>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      attendanceStatus: filters.attendanceStatus,
      departmentId: filters.departmentId.trim(),
      opportunityId: filters.opportunityId.trim(),
      sessionId: filters.sessionId.trim(),
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<CollegeAttendanceResponse>('get', `/college/attendance${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'College attendance monitoring API is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/college/bookings/{bookingId}/attendance (CollegeAttendanceController.java).
 */
export async function listCollegeBookingAttendanceRecords(
  bookingId: number,
  filters: Pick<AttendanceFilterParams, 'search' | 'attendanceStatus' | 'page' | 'size'>,
): Promise<AttendanceServiceResult<CollegeAttendanceResponse>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      attendanceStatus: filters.attendanceStatus,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<CollegeAttendanceResponse>(
      'get',
      `/college/bookings/${bookingId}/attendance${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingAttendanceEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'College booking attendance endpoint is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}
