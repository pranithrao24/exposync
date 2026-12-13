import axios from 'axios'
import { authorized } from '../context/authSession'
import type {
  ApprovedCollegeStudent,
  Booking,
  BookingDecisionAction,
  BookingFilterParams,
  BookingPage,
  BookingServiceResult,
  CollegeBookingFormValues,
  CollegeBookingRecoveryResult,
} from '../types/booking'
import {
  findUnambiguousMatchingBooking,
  isBookingConflictError,
  isUncertainBookingOutcomeError,
  recoverCollegeBookingAfterUncertainOutcome as recoverCollegeBookingWithList,
} from '../types/booking'
import type { CollegeDepartmentOption, ParticipationRequest } from '../types/request'
import { fetchCollegeDepartmentsForRequests } from './requestService'
import { buildApiQuery, isServiceUnavailableError } from './serviceHelpers'

export {
  findUnambiguousMatchingBooking,
  isBookingConflictError,
  isUncertainBookingOutcomeError,
}
export type { CollegeBookingRecoveryResult }

/**
 * Confirmed backend API: GET /api/v1/college/departments (CollegeController.java).
 */
export async function fetchCollegeDepartmentsForBooking(): Promise<CollegeDepartmentOption[]> {
  return fetchCollegeDepartmentsForRequests()
}

/**
 * Confirmed backend API: GET /api/v1/college/students (CollegeController.java).
 */
export async function fetchApprovedCollegeStudents(
  departmentId?: number | null,
): Promise<ApprovedCollegeStudent[]> {
  const query = buildApiQuery({
    verificationStatus: 'APPROVED',
    page: 0,
    size: 100,
    departmentId: departmentId ?? undefined,
  })
  const page = await authorized<{ items: ApprovedCollegeStudent[] }>('get', `/college/students${query}`)
  return page.items
}

/**
 * Confirmed backend API: GET /api/v1/student/bookings (StudentBookingController.java).
 */
export async function listStudentBookings(
  filters: BookingFilterParams,
): Promise<BookingServiceResult<BookingPage>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      bookingStatus: filters.bookingStatus,
      paymentStatus: filters.paymentStatus,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<BookingPage>('get', `/student/bookings${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Student bookings endpoint is not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/student/bookings/{id} (StudentBookingController.java).
 */
export async function getStudentBooking(bookingId: number): Promise<Booking> {
  return authorized<Booking>('get', `/student/bookings/${bookingId}`)
}

/**
 * Confirmed backend API: GET /api/v1/student/participation-requests/approved (StudentBookingController.java).
 */
export async function listApprovedParticipationRequestsForBooking(): Promise<
  BookingServiceResult<ParticipationRequest[]>
> {
  try {
    const data = await authorized<ParticipationRequest[]>('get', '/student/participation-requests/approved')
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Approved participation requests endpoint is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/college/bookings (CollegeBookingController.java).
 */
export async function listCollegeBookings(
  filters: BookingFilterParams,
): Promise<BookingServiceResult<BookingPage>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      bookingStatus: filters.bookingStatus,
      paymentStatus: filters.paymentStatus,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<BookingPage>('get', `/college/bookings${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'College bookings endpoint is not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/college/bookings/{id} (CollegeBookingController.java).
 */
export async function getCollegeBooking(bookingId: number): Promise<Booking> {
  return authorized<Booking>('get', `/college/bookings/${bookingId}`)
}

export async function recoverCollegeBookingAfterUncertainOutcome(
  values: CollegeBookingFormValues,
  listFn: (filters: BookingFilterParams) => Promise<BookingServiceResult<BookingPage>> = listCollegeBookings,
): Promise<CollegeBookingRecoveryResult> {
  return recoverCollegeBookingWithList(values, listFn)
}

/**
 * Confirmed backend API: POST /api/v1/college/bookings (CollegeBookingController.java).
 */
export async function submitCollegeBooking(
  values: CollegeBookingFormValues,
): Promise<BookingServiceResult<Booking>> {
  try {
    const data = await authorized<Booking>('post', '/college/bookings', {
      opportunityId: Number(values.opportunityId),
      sessionId: Number(values.sessionId),
      departmentId: values.departmentId ? Number(values.departmentId) : null,
      departmentName: values.departmentName.trim() || null,
      participantCount: Number(values.participantCount),
      selectedStudentIds: values.selectedStudentIds,
      additionalRequirements: values.additionalRequirements.trim() || null,
      approvedParticipationRequestId: values.approvedParticipationRequestId
        ? Number(values.approvedParticipationRequestId)
        : null,
      submitImmediately: values.submitImmediately,
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Creating college bookings is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/college/bookings/{id}/submit (CollegeBookingController.java).
 */
export async function submitCollegeDraftBooking(
  bookingId: number,
): Promise<Booking> {
  return authorized<Booking>('post', `/college/bookings/${bookingId}/submit`)
}

/**
 * Confirmed backend API: PUT /api/v1/college/bookings/{id}/participants (CollegeBookingController.java).
 */
export async function updateCollegeBookingParticipants(
  bookingId: number,
  selectedStudentIds: number[],
): Promise<Booking> {
  return authorized<Booking>('put', `/college/bookings/${bookingId}/participants`, {
    selectedStudentIds,
  })
}

/**
 * Confirmed backend API: GET /api/v1/industry/bookings (IndustryBookingController.java).
 */
export async function listIndustryBookings(
  filters: BookingFilterParams,
): Promise<BookingServiceResult<BookingPage>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      bookingStatus: filters.bookingStatus,
      paymentStatus: filters.paymentStatus,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<BookingPage>('get', `/industry/bookings${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Industry bookings endpoint is not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/industry/bookings/{id} (IndustryBookingController.java).
 */
export async function getIndustryBooking(bookingId: number): Promise<Booking> {
  return authorized<Booking>('get', `/industry/bookings/${bookingId}`)
}

/**
 * Confirmed backend API: GET /api/v1/industry/sessions/{sessionId}/bookings (IndustryBookingController.java).
 */
export async function listIndustrySessionBookings(sessionId: number): Promise<Booking[]> {
  return authorized<Booking[]>('get', `/industry/sessions/${sessionId}/bookings`)
}

/**
 * Confirmed backend API: POST /api/v1/industry/bookings/{id}/confirm (IndustryBookingController.java).
 */
export async function confirmIndustryBooking(
  bookingId: number,
  remarks: string,
): Promise<BookingServiceResult<Booking>> {
  try {
    const data = await authorized<Booking>('post', `/industry/bookings/${bookingId}/confirm`, {
      remarks: remarks.trim() || null,
    })
    return { status: 'available', data }
  } catch (failure) {
    if (axios.isAxiosError(failure) && failure.response?.status === 501) {
      return {
        status: 'unavailable',
        reason: 'Confirming bookings is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/industry/bookings/{id}/decision (IndustryBookingController.java).
 */
export async function decideIndustryBooking(
  bookingId: number,
  action: BookingDecisionAction,
  remarks: string,
): Promise<Booking> {
  return authorized<Booking>('post', `/industry/bookings/${bookingId}/decision`, {
    action,
    remarks: remarks.trim() || null,
  })
}

/**
 * Confirmed backend API: POST /api/v1/{student|college|industry}/bookings/{id}/cancel.
 */
export async function cancelBooking(
  portal: 'student' | 'college' | 'industry',
  bookingId: number,
  reason: string,
): Promise<BookingServiceResult<Booking>> {
  try {
    const data = await authorized<Booking>('post', `/${portal}/bookings/${bookingId}/cancel`, {
      reason: reason.trim(),
    })
    return { status: 'available', data }
  } catch (failure) {
    if (axios.isAxiosError(failure) && failure.response?.status === 501) {
      return {
        status: 'unavailable',
        reason: 'Booking cancellation is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}
