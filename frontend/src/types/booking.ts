import axios from 'axios'
import type { ExposureType, FieldErrors, PricingType } from './opportunity'

export type BookingServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

/**
 * Provisional booking statuses aligned with DATABASE_ARCHITECTURE.md:
 * DRAFT -> REQUESTED -> APPROVED -> CONFIRMED -> COMPLETED (plus REJECTED / EXPIRED / CANCELLED).
 */
export type BookingStatus =
  | 'DRAFT'
  | 'REQUESTED'
  | 'APPROVED'
  | 'CONFIRMED'
  | 'COMPLETED'
  | 'REJECTED'
  | 'EXPIRED'
  | 'CANCELLED'

export type BookingDecisionAction = 'APPROVE' | 'CONFIRM' | 'REJECT'

export type BookingHistoryEntry = {
  id: number
  actorId: number
  actorName: string
  fromStatus: string | null
  toStatus: string
  reason: string | null
  occurredAt: string
}
export type PaymentStatus =
  | 'NOT_REQUIRED'
  | 'PENDING'
  | 'INITIATED'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'REFUNDED'

export const BOOKING_STATUSES: BookingStatus[] = [
  'DRAFT',
  'REQUESTED',
  'APPROVED',
  'CONFIRMED',
  'COMPLETED',
  'REJECTED',
  'EXPIRED',
  'CANCELLED',
]

export const PAYMENT_STATUSES: PaymentStatus[] = [
  'NOT_REQUIRED',
  'PENDING',
  'INITIATED',
  'SUCCEEDED',
  'FAILED',
  'REFUNDED',
]

export type ApprovedCollegeStudent = {
  id: number
  name: string
  email: string
  rollNumber: string | null
  departmentId: number | null
  departmentName: string | null
  verificationStatus: string
}

export type BookingParticipant = {
  userId: number
  name: string
  email: string
  rollNumber: string | null
  departmentName: string | null
  nominationId: number | null
}

export type Booking = {
  id: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string | null
  collegeId: number
  collegeName: string | null
  sessionId: number | null
  sessionTitle: string | null
  sessionStartAt: string | null
  sessionEndAt: string | null
  sessionCapacity: number | null
  sessionBookedCount: number | null
  location: string | null
  departmentId: number | null
  departmentName: string | null
  participantCount: number
  participants: BookingParticipant[]
  pricingType: PricingType
  perParticipantFee: number
  totalAmount: number
  currency: string
  bookingStatus: BookingStatus
  paymentStatus: PaymentStatus
  eligibilityCriteria: string | null
  safetyNotes: string | null
  additionalRequirements: string | null
  approvedParticipationRequestId?: number | null
  decisionReason?: string | null
  decisionAt?: string | null
  statusHistory?: BookingHistoryEntry[]
  createdAt: string
  updatedAt: string
}

export type CollegeBookingFormValues = {
  opportunityId: string
  sessionId: string
  departmentId: string
  departmentName: string
  participantCount: string
  selectedStudentIds: number[]
  additionalRequirements: string
  approvedParticipationRequestId?: string
  submitImmediately: boolean
  reviewConfirmed: boolean
}

export type BookingFilterParams = {
  search: string
  exposureType: string
  bookingStatus: string
  paymentStatus: string
  page: number
  size: number
}

export type BookingPage = {
  items: Booking[]
  total: number
  page: number
  size: number
}

export const DEFAULT_COLLEGE_BOOKING_FORM: CollegeBookingFormValues = {
  opportunityId: '',
  sessionId: '',
  departmentId: '',
  departmentName: '',
  participantCount: '1',
  selectedStudentIds: [],
  additionalRequirements: '',
  approvedParticipationRequestId: '',
  submitImmediately: true,
  reviewConfirmed: false,
}

export function calculateEstimatedTotal(perParticipantFee: number, participantCount: number): number {
  if (!Number.isFinite(perParticipantFee) || perParticipantFee <= 0 || participantCount <= 0) return 0
  return Math.round(perParticipantFee * participantCount * 100) / 100
}

export function filterStudentIdsByDepartment(
  selectedStudentIds: number[],
  students: ApprovedCollegeStudent[],
  departmentId: string,
): number[] {
  if (!departmentId) return selectedStudentIds
  const allowedIds = new Set(
    students
      .filter(student => String(student.departmentId ?? '') === departmentId)
      .map(student => student.id),
  )
  return selectedStudentIds.filter(id => allowedIds.has(id))
}

export function validateCollegeBookingForm(
  values: CollegeBookingFormValues,
  options: {
    requireOpportunity: boolean
    requireSession: boolean
    hasDepartmentOptions: boolean
    remainingSessionCapacity: number | null
    eligibleSessionIds?: number[]
  },
): FieldErrors<
  Record<
    Exclude<keyof CollegeBookingFormValues, 'selectedStudentIds' | 'submitImmediately' | 'approvedParticipationRequestId'>,
    string
  >
> & {
  selectedStudentIds?: string
} {
  const errors: FieldErrors<
    Record<
      Exclude<keyof CollegeBookingFormValues, 'selectedStudentIds' | 'submitImmediately' | 'approvedParticipationRequestId'>,
      string
    >
  > & {
    selectedStudentIds?: string
  } = {}

  if (options.requireOpportunity && !values.opportunityId) {
    errors.opportunityId = 'Select an opportunity from the catalog before creating a booking.'
  }

  if (options.requireSession) {
    if (!values.sessionId) {
      errors.sessionId = 'Select a scheduled session for this booking.'
    } else if (options.eligibleSessionIds) {
      const numericSessionId = Number(values.sessionId)
      if (!Number.isInteger(numericSessionId) || numericSessionId <= 0 || !options.eligibleSessionIds.includes(numericSessionId)) {
        errors.sessionId = 'Select an open scheduled session with available capacity.'
      }
    }
  }

  if (options.hasDepartmentOptions) {
    if (!values.departmentId && values.departmentName.trim().length < 2) {
      errors.departmentId = 'Select a college department or enter an academic program.'
    }
  } else if (values.departmentName.trim().length < 2) {
    errors.departmentName = 'Enter the college department or academic program (at least 2 characters).'
  } else if (values.departmentName.trim().length > 120) {
    errors.departmentName = 'Department or academic program must be 120 characters or fewer.'
  }

  const count = Number(values.participantCount)
  if (!values.participantCount.trim() || !Number.isInteger(count) || count < 1 || count > 500) {
    errors.participantCount = 'Participant count must be a whole number between 1 and 500.'
  } else if (options.remainingSessionCapacity !== null && count > options.remainingSessionCapacity) {
    errors.participantCount = `Participant count exceeds remaining session capacity (${options.remainingSessionCapacity}).`
  }

  if (Number.isInteger(count) && count > 0 && values.selectedStudentIds.length > count) {
    errors.selectedStudentIds = 'Selected students cannot exceed the total number of participants.'
  }

  if (values.additionalRequirements.trim().length > 1000) {
    errors.additionalRequirements = 'Additional requirements must be 1000 characters or fewer.'
  }

  if (!values.reviewConfirmed) {
    errors.reviewConfirmed = 'Review and confirm the booking summary before submitting.'
  }

  return errors
}

export type CollegeBookingRecoveryResult =
  | { status: 'recovered'; booking: Booking }
  | { status: 'ambiguous' }
  | { status: 'not_found' }

export function isUncertainBookingOutcomeError(failure: unknown): boolean {
  if (!axios.isAxiosError(failure)) return false
  return !failure.response || failure.code === 'ECONNABORTED' || failure.code === 'ERR_NETWORK'
}

export function isBookingConflictError(failure: unknown): boolean {
  return axios.isAxiosError(failure) && failure.response?.status === 409
}

export function findUnambiguousMatchingBooking(
  items: Booking[],
  values: CollegeBookingFormValues,
): { kind: 'matched'; booking: Booking } | { kind: 'ambiguous' } | { kind: 'none' } {
  const oppId = Number(values.opportunityId)
  const sessId = Number(values.sessionId)
  const count = Number(values.participantCount)
  const deptId = values.departmentId ? Number(values.departmentId) : null
  const approvedRequestId = values.approvedParticipationRequestId
    ? Number(values.approvedParticipationRequestId)
    : null
  const selectedIds = values.selectedStudentIds

  const candidates = items.filter(item => {
    if (item.opportunityId !== oppId || item.sessionId !== sessId) return false
    if (item.bookingStatus === 'CANCELLED' || item.bookingStatus === 'REJECTED' || item.bookingStatus === 'EXPIRED') {
      return false
    }
    if (
      approvedRequestId !== null &&
      item.approvedParticipationRequestId != null &&
      item.approvedParticipationRequestId !== approvedRequestId
    ) {
      return false
    }
    if (item.participantCount !== count) return false
    if (deptId !== null && item.departmentId !== null && item.departmentId !== deptId) return false
    if (selectedIds.length > 0) {
      const participantIds = new Set(item.participants.map(p => p.userId))
      if (!selectedIds.every(id => participantIds.has(id))) return false
    }
    return true
  })

  if (candidates.length === 1) return { kind: 'matched', booking: candidates[0] }
  if (candidates.length > 1) return { kind: 'ambiguous' }
  return { kind: 'none' }
}

export async function recoverCollegeBookingAfterUncertainOutcome(
  values: CollegeBookingFormValues,
  listFn: (filters: BookingFilterParams) => Promise<BookingServiceResult<BookingPage>>,
): Promise<CollegeBookingRecoveryResult> {
  try {
    const pageSize = 20
    const maxPages = 5
    const allItems: Booking[] = []

    for (let page = 0; page < maxPages; page += 1) {
      const result = await listFn({
        search: '',
        exposureType: '',
        bookingStatus: '',
        paymentStatus: '',
        page,
        size: pageSize,
      })
      if (result.status !== 'available') return { status: 'not_found' }
      allItems.push(...result.data.items)
      if (result.data.items.length < pageSize || allItems.length >= result.data.total) {
        break
      }
    }

    const match = findUnambiguousMatchingBooking(allItems, values)
    if (match.kind === 'matched') return { status: 'recovered', booking: match.booking }
    if (match.kind === 'ambiguous') return { status: 'ambiguous' }
    return { status: 'not_found' }
  } catch {
    return { status: 'not_found' }
  }
}
