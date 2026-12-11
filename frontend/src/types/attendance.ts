import axios from 'axios'
import type { BookingStatus, PaymentStatus } from './booking'
import type { ExposureType, FieldErrors, PricingType } from './opportunity'

export type AttendanceServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

/**
 * Backend AttendanceStatus aligned with AttendanceModels.java & V11__attendance_and_qr_verification.sql.
 */
export type AttendanceStatus =
  | 'EXPECTED'
  | 'CHECKED_IN'
  | 'CHECKED_OUT'
  | 'VERIFIED'
  | 'ABSENT'

export type AttendanceMethod = 'SESSION_QR' | 'PARTICIPANT_QR' | 'MANUAL'

export type AttendanceCorrectionStatus = 'REQUESTED' | 'APPROVED' | 'REJECTED'

export type AttendanceWindowStatus = 'NOT_OPENED' | 'OPEN' | 'CLOSED' | 'FINALIZED'

export type QrAction = 'CHECK_IN' | 'CHECK_OUT'

export const ATTENDANCE_STATUSES: AttendanceStatus[] = [
  'EXPECTED',
  'CHECKED_IN',
  'CHECKED_OUT',
  'VERIFIED',
  'ABSENT',
]

export const ATTENDANCE_WINDOW_STATUSES: AttendanceWindowStatus[] = [
  'NOT_OPENED',
  'OPEN',
  'CLOSED',
  'FINALIZED',
]

export type AttendanceAuditEntry = {
  id: number
  eventType: string
  previousStatus: AttendanceStatus | null
  newStatus: AttendanceStatus
  methodUsed: AttendanceMethod | null
  actorName: string
  reason: string | null
  occurredAt: string
}

export type AttendanceQrToken = {
  token: string | null
  qrImageDataUrl: string | null
  method: AttendanceMethod
  bookingId: number | null
  sessionId: number
  issuedAt: string | null
  expiresAt: string | null
  revoked: boolean
  windowStatus: AttendanceWindowStatus
}

export type StudentAttendanceRecord = {
  id: number
  bookingId: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string | null
  sessionId: number
  sessionTitle: string | null
  sessionStartAt: string | null
  sessionEndAt: string | null
  location: string | null
  bookingStatus: BookingStatus
  paymentStatus: PaymentStatus
  eligibleForAttendance: boolean
  ineligibilityReason: string | null
  attendanceStatus: AttendanceStatus
  methodUsed: AttendanceMethod | null
  checkInAt: string | null
  checkOutAt: string | null
  verifiedAt: string | null
  qrTokenAvailable: boolean
  windowStatus: AttendanceWindowStatus
  auditHistory: AttendanceAuditEntry[]
}

export type IndustryAttendanceRosterItem = {
  id: number
  bookingId: number
  bookingReference: string
  studentUserId: number
  studentName: string
  studentEmail: string
  rollNumber: string | null
  collegeName: string | null
  departmentName: string | null
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  sessionId: number
  attendanceStatus: AttendanceStatus
  methodUsed: AttendanceMethod | null
  checkInAt: string | null
  checkOutAt: string | null
  verifiedAt: string | null
  correctionStatus: AttendanceCorrectionStatus | null
  correctionReason: string | null
  auditHistory: AttendanceAuditEntry[]
}

export type CollegeAttendanceRecord = {
  id: number
  studentUserId: number
  studentName: string
  studentEmail: string
  rollNumber: string | null
  departmentId: number | null
  departmentName: string | null
  bookingId: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string | null
  sessionId: number
  sessionTitle: string | null
  sessionStartAt: string | null
  sessionEndAt: string | null
  attendanceStatus: AttendanceStatus
  methodUsed: AttendanceMethod | null
  checkInAt: string | null
  checkOutAt: string | null
  verifiedAt: string | null
}

export type SessionAttendanceSummary = {
  totalRegistered: number
  presentCount: number
  absentCount: number
  pendingCheckIns: number
  completedCount: number
  attendancePercentage: number
  windowStatus: AttendanceWindowStatus
}

export type AttendanceWindow = {
  id: number | null
  sessionId: number
  opportunityId: number
  opportunityTitle: string
  status: AttendanceWindowStatus
  openedAt: string | null
  closedAt: string | null
  finalizedAt: string | null
  summary: SessionAttendanceSummary
}

export type AttendanceFilterParams = {
  search: string
  exposureType: string
  attendanceStatus: string
  departmentId: string
  opportunityId: string
  sessionId: string
  page: number
  size: number
}

export type AttendancePage<T> = {
  items: T[]
  total: number
  page: number
  size: number
}

export type IndustryRosterResponse = {
  summary: SessionAttendanceSummary
  roster: AttendancePage<IndustryAttendanceRosterItem>
}

export type CollegeAttendanceResponse = {
  summary: SessionAttendanceSummary
  records: AttendancePage<CollegeAttendanceRecord>
}

export type QrVerificationErrorCode =
  | 'INVALID_TOKEN'
  | 'EXPIRED_TOKEN'
  | 'REVOKED_TOKEN'
  | 'DUPLICATE_CHECK_IN'
  | 'WRONG_SESSION'
  | 'WINDOW_CLOSED'
  | 'INELIGIBLE'
  | 'UNAUTHORIZED'
  | 'UNAVAILABLE'

export type QrVerificationResult =
  | {
    verified: true
    code: string | null
    participantName: string
    bookingReference: string
    attendanceStatus: AttendanceStatus
    occurredAt: string
    message: string
  }
  | {
    verified: false
    code: QrVerificationErrorCode
    participantName?: string | null
    bookingReference?: string | null
    attendanceStatus?: AttendanceStatus | null
    occurredAt?: string | null
    message: string
  }

export function isBookingEligibleForAttendance(
  bookingStatus: BookingStatus,
  paymentStatus: PaymentStatus,
  pricingType?: PricingType,
  options?: { allowCompletedRead?: boolean; sessionState?: string | null },
): { eligible: boolean; reason: string | null } {
  if (options?.sessionState === 'CANCELLED') {
    return {
      eligible: false,
      reason: 'Attendance is unavailable for cancelled exposure sessions.',
    }
  }
  if (['CANCELLED', 'REJECTED', 'EXPIRED'].includes(bookingStatus)) {
    return {
      eligible: false,
      reason: `Attendance is unavailable for ${bookingStatus.toLowerCase()} bookings.`,
    }
  }
  if (bookingStatus === 'DRAFT' || bookingStatus === 'REQUESTED') {
    return {
      eligible: false,
      reason: 'Booking must be confirmed before attendance is enabled.',
    }
  }
  if (bookingStatus === 'APPROVED') {
    return {
      eligible: false,
      reason: 'Booking requires payment settlement and confirmation before attendance is enabled.',
    }
  }
  if (bookingStatus === 'COMPLETED' && !options?.allowCompletedRead) {
    return {
      eligible: false,
      reason: 'Attendance has already been completed and locked for this booking.',
    }
  }
  const requiresPaidSettlement =
    pricingType === 'PAID' || (pricingType === undefined && paymentStatus !== 'NOT_REQUIRED')
  if (requiresPaidSettlement && paymentStatus !== 'SUCCEEDED') {
    return {
      eligible: false,
      reason: 'Paid booking requires verified payment settlement before attendance is enabled.',
    }
  }
  return { eligible: true, reason: null }
}

export function isQrTokenUsable(qrToken: AttendanceQrToken | null, nowMs: number): boolean {
  if (!qrToken || !qrToken.token || qrToken.revoked) return false
  if (qrToken.windowStatus === 'CLOSED' || qrToken.windowStatus === 'FINALIZED') return false
  if (qrToken.expiresAt && new Date(qrToken.expiresAt).getTime() <= nowMs) return false
  return true
}

export function formatQrRemainingCountdown(expiresAt: string | null, nowMs: number): string {
  if (!expiresAt) return 'No expiry timestamp'
  const diffSeconds = Math.floor((new Date(expiresAt).getTime() - nowMs) / 1000)
  if (diffSeconds <= 0) return 'Expired'
  const mins = Math.floor(diffSeconds / 60)
  const secs = diffSeconds % 60
  return `${mins}m ${String(secs).padStart(2, '0')}s remaining`
}

export function mapQrHttpErrorToResult(failure: unknown): QrVerificationResult {
  if (!axios.isAxiosError(failure) || !failure.response) {
    return {
      verified: false,
      code: 'UNAVAILABLE',
      message: 'ExpoSync backend could not be reached. Check connectivity and try again.',
    }
  }

  const status = failure.response.status
  const rawMessage =
    typeof failure.response.data === 'object'
    && failure.response.data !== null
    && 'message' in failure.response.data
    && typeof (failure.response.data as { message?: unknown }).message === 'string'
      ? (failure.response.data as { message: string }).message
      : ''

  const lower = rawMessage.toLowerCase()
  let code: QrVerificationErrorCode = 'INVALID_TOKEN'

  if (status === 401 || status === 403) {
    code = 'UNAUTHORIZED'
  } else if (status === 501 || status === 503) {
    code = 'UNAVAILABLE'
  } else if (lower.includes('expired')) {
    code = 'EXPIRED_TOKEN'
  } else if (lower.includes('revoked')) {
    code = 'REVOKED_TOKEN'
  } else if (lower.includes('already been recorded') || lower.includes('duplicate')) {
    code = 'DUPLICATE_CHECK_IN'
  } else if (lower.includes('different session')) {
    code = 'WRONG_SESSION'
  } else if (lower.includes('window') || lower.includes('grace period')) {
    code = 'WINDOW_CLOSED'
  } else if (
    lower.includes('must check in before checking out')
    || lower.includes('eligibility')
    || lower.includes('confirmed')
    || lower.includes('paid')
    || lower.includes('completed')
  ) {
    code = 'INELIGIBLE'
  } else if (status === 404) {
    code = lower.includes('no static resource') ? 'UNAVAILABLE' : 'WRONG_SESSION'
  } else if (status >= 500) {
    code = 'UNAVAILABLE'
  }

  return {
    verified: false,
    code,
    message:
      rawMessage
      || (status === 403
        ? 'Your role or scope does not permit QR attendance verification.'
        : status === 401
          ? 'Your session has expired. Sign in again to continue.'
          : 'QR attendance verification failed.'),
  }
}

export function validateQrVerificationInput(
  sessionId: string,
  token: string,
  options?: { requireSession?: boolean },
): FieldErrors<{ sessionId: string; token: string }> {
  const errors: FieldErrors<{ sessionId: string; token: string }> = {}
  const requireSession = options?.requireSession ?? true

  if (requireSession && !sessionId) {
    errors.sessionId = 'Select an active scheduled session before verifying QR attendance.'
  }

  const trimmed = token.trim()
  if (!trimmed) {
    errors.token = 'Enter or scan a backend-issued QR attendance token.'
  } else if (trimmed.length < 8) {
    errors.token = 'Attendance QR token appears incomplete (minimum 8 characters).'
  } else if (trimmed.length > 512) {
    errors.token = 'Attendance QR token exceeds the 512-character limit.'
  }

  return errors
}

export function validateManualCorrectionInput(
  targetStatus: string,
  reason: string,
): FieldErrors<{ targetStatus: string; reason: string }> {
  const errors: FieldErrors<{ targetStatus: string; reason: string }> = {}

  if (!ATTENDANCE_STATUSES.includes(targetStatus as AttendanceStatus)) {
    errors.targetStatus = 'Select a valid attendance status.'
  }

  const trimmedReason = reason.trim()
  if (trimmedReason.length < 5) {
    errors.reason = 'Provide a clear audit reason (at least 5 characters).'
  } else if (trimmedReason.length > 500) {
    errors.reason = 'Reason must be 500 characters or fewer.'
  }

  return errors
}
