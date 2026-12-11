import type {
  PaymentFilterParams,
  PaymentPage,
  PaymentServiceResult,
  SimulatedPaymentRecord,
} from '../types/payment'

const PENDING_PAYMENT_API =
  'Simulated Payment backend endpoints are not available yet on origin/feature/backend. Payment history, simulated settlement and receipts remain disabled until Developer 1 implements them.'

export async function listSimulatedPayments(
  portal: 'student' | 'college',
  filters: PaymentFilterParams,
): Promise<PaymentServiceResult<PaymentPage>> {
  void portal
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_PAYMENT_API,
  }
}

export async function initiateSimulatedPayment(
  bookingId: number,
  acknowledgementNote: string,
): Promise<PaymentServiceResult<SimulatedPaymentRecord>> {
  void bookingId
  void acknowledgementNote
  return {
    status: 'unavailable',
    reason:
      'Simulated payment settlement is disabled until Developer 1 implements the Simulated Payment API.',
  }
}

export async function retrySimulatedPayment(
  paymentId: number,
  bookingId: number,
): Promise<PaymentServiceResult<SimulatedPaymentRecord>> {
  void paymentId
  void bookingId
  return {
    status: 'unavailable',
    reason:
      'Retrying simulated payments is disabled until Developer 1 implements the Simulated Payment API.',
  }
}
