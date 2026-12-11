import axios from 'axios'
import { authorized } from '../context/authSession'
import type {
  BookingPaymentSummary,
  PaymentFilterParams,
  PaymentPage,
  PaymentRecord,
  PaymentServiceResult,
  PaymentVerifyInput,
} from '../types/payment'
import { buildApiQuery, isServiceUnavailableError } from './serviceHelpers'

/**
 * Confirmed backend APIs:
 * - GET /api/v1/student/payments (StudentPaymentController.java)
 * - GET /api/v1/college/payments (CollegePaymentController.java)
 * - GET /api/v1/industry/payments (IndustryPaymentController.java)
 */
export async function listSimulatedPayments(
  portal: 'student' | 'college' | 'industry',
  filters: PaymentFilterParams,
): Promise<PaymentServiceResult<PaymentPage>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      status: filters.status,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<PaymentPage>('get', `/${portal}/payments${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Payment history endpoints are not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend APIs:
 * - GET /api/v1/college/payments/{id} (CollegePaymentController.java)
 * - GET /api/v1/industry/payments/{id} (IndustryPaymentController.java)
 */
export async function getPaymentRecord(
  portal: 'college' | 'industry',
  paymentId: number,
): Promise<PaymentRecord> {
  return authorized<PaymentRecord>('get', `/${portal}/payments/${paymentId}`)
}

/**
 * Confirmed backend API: GET /api/v1/{student|college|industry}/bookings/{bookingId}/payment.
 */
export async function getBookingPaymentSummary(
  portal: 'student' | 'college' | 'industry',
  bookingId: number,
): Promise<BookingPaymentSummary> {
  return authorized<BookingPaymentSummary>('get', `/${portal}/bookings/${bookingId}/payment`)
}

/**
 * Confirmed backend API: POST /api/v1/college/bookings/{bookingId}/payments/initiate (CollegePaymentController.java).
 */
export async function initiateSimulatedPayment(
  bookingId: number,
  acknowledgementNote: string,
): Promise<PaymentServiceResult<PaymentRecord>> {
  try {
    const data = await authorized<PaymentRecord>(
      'post',
      `/college/bookings/${bookingId}/payments/initiate`,
      { acknowledgementNote: acknowledgementNote.trim() || null },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Payment initiation endpoint is unavailable on the current backend instance.',
      }
    }
    if (axios.isAxiosError(failure) && failure.response?.status === 503) {
      return {
        status: 'unavailable',
        reason: 'Razorpay Test Mode credentials are not configured on the backend host (HTTP 503).',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/college/payments/{id}/verify (CollegePaymentController.java).
 */
export async function verifyCollegePayment(
  paymentId: number,
  input: PaymentVerifyInput,
): Promise<PaymentRecord> {
  return authorized<PaymentRecord>('post', `/college/payments/${paymentId}/verify`, input)
}

/**
 * Confirmed backend API: POST /api/v1/college/payments/{id}/fail (CollegePaymentController.java).
 */
export async function markCollegePaymentFailed(
  paymentId: number,
  failureReason?: string,
): Promise<PaymentRecord> {
  return authorized<PaymentRecord>('post', `/college/payments/${paymentId}/fail`, {
    failureReason: failureReason?.trim() || null,
  })
}

/**
 * Confirmed backend API: POST /api/v1/college/payments/{id}/retry (CollegePaymentController.java).
 */
export async function retrySimulatedPayment(
  paymentId: number,
  bookingId: number,
  acknowledgementNote?: string,
): Promise<PaymentServiceResult<PaymentRecord>> {
  void bookingId
  try {
    const data = await authorized<PaymentRecord>('post', `/college/payments/${paymentId}/retry`, {
      acknowledgementNote: acknowledgementNote?.trim() || null,
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Retrying payments is unavailable on the current backend instance.',
      }
    }
    if (axios.isAxiosError(failure) && failure.response?.status === 503) {
      return {
        status: 'unavailable',
        reason: 'Razorpay Test Mode credentials are not configured on the backend host (HTTP 503).',
      }
    }
    throw failure
  }
}
