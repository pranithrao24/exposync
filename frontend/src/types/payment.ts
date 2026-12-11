import type { Booking, PaymentStatus } from './booking'

export type PaymentServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

/**
 * Prototype payment model aligned with PROTOTYPE_SCOPE.md and AGENTS.md rule 8:
 * college-managed simulated settlement only; no real card, CVV, bank or UPI PIN data.
 */
export type SimulatedPaymentMethod = 'COLLEGE_SIMULATED_SETTLEMENT'

export type SimulatedPaymentRecord = {
  id: number
  bookingId: number
  bookingReference: string
  opportunityTitle: string
  industryName: string | null
  participantCount: number
  perParticipantFee: number
  totalAmount: number
  currency: string
  paymentStatus: PaymentStatus
  paymentMethod: SimulatedPaymentMethod
  transactionReference: string | null
  failureReason: string | null
  simulated: true
  initiatedByName: string | null
  createdAt: string
  settledAt: string | null
}

export type PaymentFilterParams = {
  search: string
  status: string
  page: number
  size: number
}

export type PaymentPage = {
  items: SimulatedPaymentRecord[]
  total: number
  page: number
  size: number
}

export function canInitiateSimulatedPayment(booking: Booking): boolean {
  return (
    booking.pricingType === 'PAID'
    && booking.totalAmount > 0
    && booking.bookingStatus === 'APPROVED'
    && (booking.paymentStatus === 'PENDING' || booking.paymentStatus === 'FAILED')
  )
}
