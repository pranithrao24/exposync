import { authorized } from '../context/authSession'
import type {
  ApprovedCollegeStudent,
  Booking,
  BookingFilterParams,
  BookingPage,
  BookingServiceResult,
  CollegeBookingFormValues,
} from '../types/booking'
import type { CollegeDepartmentOption, ParticipationRequest } from '../types/request'
import { fetchCollegeDepartmentsForRequests } from './requestService'

const PENDING_BOOKING_API =
  'Booking management backend endpoints are not available yet on origin/feature/backend. Live booking records, submissions and status transitions remain disabled until Developer 1 implements them.'

/**
 * Confirmed backend API: GET /api/v1/college/departments (CollegeController.java).
 */
export async function fetchCollegeDepartmentsForBooking(): Promise<CollegeDepartmentOption[]> {
  return fetchCollegeDepartmentsForRequests()
}

/**
 * Confirmed backend API: GET /api/v1/college/students (CollegeController.java).
 * Fetches verified/approved students in the caller's college (or department for coordinators).
 */
export async function fetchApprovedCollegeStudents(
  departmentId?: number | null,
): Promise<ApprovedCollegeStudent[]> {
  const params = new URLSearchParams({
    verificationStatus: 'APPROVED',
    page: '0',
    size: '100',
  })
  if (departmentId) params.set('departmentId', String(departmentId))
  const page = await authorized<{ items: ApprovedCollegeStudent[] }>('get', `/college/students?${params}`)
  return page.items
}

export async function listStudentBookings(
  filters: BookingFilterParams,
): Promise<BookingServiceResult<BookingPage>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_BOOKING_API,
  }
}

export async function listApprovedParticipationRequestsForBooking(): Promise<
  BookingServiceResult<ParticipationRequest[]>
> {
  return {
    status: 'unavailable',
    reason:
      'Approved participation requests cannot be loaded until the Participation Request & Booking APIs are implemented.',
  }
}

export async function listCollegeBookings(
  filters: BookingFilterParams,
): Promise<BookingServiceResult<BookingPage>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_BOOKING_API,
  }
}

export async function submitCollegeBooking(
  values: CollegeBookingFormValues,
): Promise<BookingServiceResult<Booking>> {
  void values
  return {
    status: 'unavailable',
    reason: 'Submitting college bookings is disabled until Developer 1 implements the College Booking API.',
  }
}

export async function listIndustryBookings(
  filters: BookingFilterParams,
): Promise<BookingServiceResult<BookingPage>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_BOOKING_API,
  }
}

export async function confirmIndustryBooking(
  bookingId: number,
  remarks: string,
): Promise<BookingServiceResult<void>> {
  void bookingId
  void remarks
  return {
    status: 'unavailable',
    reason: 'Confirming bookings is disabled until Developer 1 implements the Industry Booking API.',
  }
}

export async function cancelBooking(
  portal: 'student' | 'college' | 'industry',
  bookingId: number,
  reason: string,
): Promise<BookingServiceResult<void>> {
  void portal
  void bookingId
  void reason
  return {
    status: 'unavailable',
    reason: 'Cancelling bookings is disabled until Developer 1 implements the Booking Cancellation API.',
  }
}
