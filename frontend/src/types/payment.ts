import type { Booking, BookingStatus, PaymentStatus } from './booking'
import type { PricingType } from './opportunity'

export type PaymentServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

export type PaymentAttemptEntry = {
  id: number
  attemptNumber: number
  eventType: string
  status: PaymentStatus
  providerOrderId: string | null
  providerPaymentId: string | null
  details: string | null
  occurredAt: string
}

export type PaymentRecord = {
  id: number
  paymentReference?: string
  bookingId: number
  bookingReference: string
  opportunityTitle: string
  industryId?: number
  industryName: string | null
  collegeId?: number
  collegeName?: string | null
  participantCount: number
  perParticipantFee: number
  totalAmount: number
  amountMinor?: number
  currency: string
  bookingStatus?: BookingStatus
  paymentStatus: PaymentStatus
  provider?: string
  providerKeyId?: string | null
  providerOrderId?: string | null
  providerPaymentId?: string | null
  transactionReference: string | null
  attemptNumber?: number
  acknowledgementNote?: string | null
  failureReason: string | null
  reconciliationRequired?: boolean
  reconciliationReason?: string | null
  testMode?: boolean
  initiatedByName: string | null
  verifiedAt?: string | null
  createdAt: string
  settledAt: string | null
  updatedAt?: string
  attempts?: PaymentAttemptEntry[]
}

export type SimulatedPaymentRecord = PaymentRecord

export type BookingPaymentSummary = {
  bookingId: number
  bookingReference: string
  opportunityTitle: string
  pricingType: PricingType
  participantCount: number
  perParticipantFee: number
  totalAmount: number
  amountMinor: number
  currency: string
  bookingStatus: BookingStatus
  paymentStatus: PaymentStatus
  paymentAllowed: boolean
  providerConfigured: boolean
  latestTransaction: PaymentRecord | null
}

export type PaymentVerifyInput = {
  providerOrderId: string
  providerPaymentId: string
  providerSignature: string
}

export type PaymentFilterParams = {
  search: string
  status: string
  page: number
  size: number
}

export type PaymentPage = {
  items: PaymentRecord[]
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
