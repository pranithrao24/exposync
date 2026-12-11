import type { BookingStatus, PaymentStatus } from './booking'
import type { ExposureType, FieldErrors } from './opportunity'

export type AttendanceServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

/**
 * Provisional attendance statuses aligned with DATABASE_ARCHITECTURE.md:
 * EXPECTED -> CHECKED_IN -> CHECKED_OUT -> VERIFIED (or ABSENT).
 */
export type AttendanceStatus =
  | 'EXPECTED'
  | 'CHECKED_IN'
  | 'CHECKED_OUT'
  | 'VERIFIED'
  | 'ABSENT'

export type AttendanceMethod = 'SESSION_QR' | 'PARTICIPANT_QR' | 'MANUAL'

export type AttendanceCorrectionStatus = 'REQUESTED' | 'APPROVED' | 'REJECTED'

export const ATTENDANCE_STATUSES: AttendanceStatus[] = [
  'EXPECTED',
  'CHECKED_IN',
  'CHECKED_OUT',
  'VERIFIED',
  'ABSENT',
]

export type AttendanceQrToken = {
  token: string | null
  qrImageDataUrl: string | null
  method: AttendanceMethod
  bookingId: number | null
  sessionId: number
  issuedAt: string | null
  expiresAt: string | null
  revoked: boolean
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
  totalRegistered: number | null
  presentCount: number | null
  absentCount: number | null
  pendingCheckIns: number | null
  completedCount: number | null
  attendancePercentage: number | null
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

export type QrVerificationErrorCode =
  | 'INVALID_TOKEN'
  | 'EXPIRED_TOKEN'
  | 'DUPLICATE_CHECK_IN'
  | 'WRONG_SESSION'
  | 'UNAUTHORIZED'
  | 'UNAVAILABLE'

export type QrVerificationResult =
  | {
    verified: true
    participantName: string
    bookingReference: string
    attendanceStatus: AttendanceStatus
    occurredAt: string
    message: string
  }
  | {
    verified: false
    code: QrVerificationErrorCode
    message: string
  }

export function isBookingEligibleForAttendance(
  bookingStatus: BookingStatus,
  paymentStatus: PaymentStatus,
): { eligible: boolean; reason: string | null } {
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
  if (bookingStatus === 'APPROVED' && (paymentStatus === 'PENDING' || paymentStatus === 'FAILED')) {
    return {
      eligible: false,
      reason: 'Booking requires simulated payment settlement before attendance confirmation.',
    }
  }
  return { eligible: true, reason: null }
}

export function validateQrVerificationInput(
  sessionId: string,
  token: string,
): FieldErrors<{ sessionId: string; token: string }> {
  const errors: FieldErrors<{ sessionId: string; token: string }> = {}

  if (!sessionId) {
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
