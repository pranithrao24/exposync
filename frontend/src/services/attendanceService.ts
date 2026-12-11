import type {
  AttendanceCorrectionStatus,
  AttendanceFilterParams,
  AttendancePage,
  AttendanceQrToken,
  AttendanceServiceResult,
  AttendanceStatus,
  CollegeAttendanceRecord,
  IndustryAttendanceRosterItem,
  QrVerificationResult,
  SessionAttendanceSummary,
  StudentAttendanceRecord,
} from '../types/attendance'
import type { Opportunity, OpportunitySession } from '../types/opportunity'
import type { CollegeDepartmentOption } from '../types/request'
import { fetchCollegeDepartmentsForRequests } from './requestService'

const PENDING_ATTENDANCE_API =
  'Attendance and QR verification backend endpoints are not available yet on origin/feature/backend. Live attendance records, QR token issuance and check-in actions remain disabled until Developer 1 implements them.'

/**
 * Confirmed backend API: GET /api/v1/college/departments (CollegeController.java).
 */
export async function fetchCollegeDepartmentsForAttendance(): Promise<CollegeDepartmentOption[]> {
  return fetchCollegeDepartmentsForRequests()
}

export async function listStudentAttendanceRecords(
  filters: AttendanceFilterParams,
): Promise<AttendanceServiceResult<AttendancePage<StudentAttendanceRecord>>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_ATTENDANCE_API,
  }
}

export async function getStudentAttendanceQr(
  bookingId: number,
  sessionId: number,
): Promise<AttendanceServiceResult<AttendanceQrToken>> {
  void bookingId
  void sessionId
  return {
    status: 'unavailable',
    reason:
      'Attendance QR issuance requires the backend Attendance QR endpoint. No client-side QR token is generated.',
  }
}

export async function refreshStudentAttendanceQr(
  bookingId: number,
  sessionId: number,
): Promise<AttendanceServiceResult<AttendanceQrToken>> {
  void bookingId
  void sessionId
  return {
    status: 'unavailable',
    reason: 'Refreshing attendance QR tokens is disabled until the Attendance QR API is implemented.',
  }
}

export async function listIndustryAttendanceOptions(): Promise<
  AttendanceServiceResult<{ opportunities: Opportunity[]; sessionsByOpportunity: Record<number, OpportunitySession[]> }>
> {
  return {
    status: 'unavailable',
    reason: PENDING_ATTENDANCE_API,
  }
}

export async function getIndustrySessionRoster(
  sessionId: number | null,
  filters: AttendanceFilterParams,
): Promise<
  AttendanceServiceResult<{
    summary: SessionAttendanceSummary
    roster: AttendancePage<IndustryAttendanceRosterItem>
  }>
> {
  void sessionId
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_ATTENDANCE_API,
  }
}

export async function getIndustrySessionQr(
  sessionId: number,
): Promise<AttendanceServiceResult<AttendanceQrToken>> {
  void sessionId
  return {
    status: 'unavailable',
    reason: 'Session QR challenge issuance requires the backend Attendance QR API.',
  }
}

export async function verifyAttendanceQrToken(
  sessionId: number,
  token: string,
  action: 'CHECK_IN' | 'CHECK_OUT',
): Promise<QrVerificationResult> {
  void sessionId
  void token
  void action
  return {
    verified: false,
    code: 'UNAVAILABLE',
    message:
      'QR attendance verification is unavailable until Developer 1 implements the Attendance Verification API.',
  }
}

export async function updateManualAttendance(
  rosterItemId: number,
  nextStatus: AttendanceStatus,
  reason: string,
): Promise<AttendanceServiceResult<void>> {
  void rosterItemId
  void nextStatus
  void reason
  return {
    status: 'unavailable',
    reason: 'Manual attendance marking and corrections are disabled until the Attendance API is available.',
  }
}

export async function decideAttendanceCorrection(
  rosterItemId: number,
  decision: Extract<AttendanceCorrectionStatus, 'APPROVED' | 'REJECTED'>,
  reason: string,
): Promise<AttendanceServiceResult<void>> {
  void rosterItemId
  void decision
  void reason
  return {
    status: 'unavailable',
    reason: 'Attendance correction review is disabled until the Attendance Correction API is available.',
  }
}

export async function listCollegeAttendanceRecords(
  filters: AttendanceFilterParams,
): Promise<
  AttendanceServiceResult<{
    summary: SessionAttendanceSummary
    records: AttendancePage<CollegeAttendanceRecord>
  }>
> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_ATTENDANCE_API,
  }
}
