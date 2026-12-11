import type { Booking, BookingStatus, PaymentStatus } from './booking'
import type { PricingType } from './opportunity'

export const RAZORPAY_CHECKOUT_URL = 'https://checkout.razorpay.com/v1/checkout.js'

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

export type RazorpayCheckoutSuccessPayload = {
  razorpay_payment_id: string
  razorpay_order_id: string
  razorpay_signature: string
}

export type RazorpayCheckoutFailedPayload = {
  error?: {
    code?: string
    description?: string
    reason?: string
    source?: string
    step?: string
    metadata?: {
      order_id?: string
      payment_id?: string
    }
  }
}

export type RazorpayCheckoutOptions = {
  key: string
  amount: number
  currency: string
  order_id: string
  name: string
  description: string
  notes?: Record<string, string>
  theme?: { color?: string }
  handler: (payload: RazorpayCheckoutSuccessPayload) => void
  modal?: {
    ondismiss?: () => void
  }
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

export function validateOrderForTestCheckout(record: PaymentRecord): string | null {
  if (record.paymentStatus !== 'INITIATED') {
    return 'Only INITIATED payment orders can open Razorpay Test Checkout.'
  }
  const key = record.providerKeyId?.trim() ?? ''
  if (!key) {
    return 'Backend did not return a Razorpay public checkout key (providerKeyId).'
  }
  if (!key.startsWith('rzp_test_')) {
    return 'Only Razorpay Test Mode public keys (rzp_test_*) are permitted in ExpoSync.'
  }
  const orderId = record.providerOrderId?.trim() ?? ''
  if (!orderId || orderId.startsWith('PENDING-')) {
    return 'Backend has not assigned a confirmed Razorpay order ID yet.'
  }
  const amountMinor = record.amountMinor
  if (typeof amountMinor !== 'number' || !Number.isInteger(amountMinor) || amountMinor <= 0) {
    return 'Backend did not return a valid authoritative payable amount in currency subunits.'
  }
  if (!record.currency?.trim()) {
    return 'Backend did not return a valid currency code.'
  }
  return null
}

export function canResumeInitiatedCheckout(
  record: PaymentRecord | null,
  bookingStatus: BookingStatus | undefined,
  canSettlePayments: boolean,
): boolean {
  if (!canSettlePayments || !record) return false
  const effectiveBookingStatus = bookingStatus ?? record.bookingStatus
  if (effectiveBookingStatus !== 'APPROVED') return false
  return validateOrderForTestCheckout(record) === null
}

export function canRetryPayment(
  record: PaymentRecord,
  canSettlePayments: boolean,
): boolean {
  if (!canSettlePayments || record.paymentStatus !== 'FAILED') return false
  if (record.reconciliationRequired) return false
  if (
    record.bookingStatus
    && ['CANCELLED', 'REJECTED', 'EXPIRED', 'CONFIRMED', 'COMPLETED'].includes(record.bookingStatus)
  ) {
    return false
  }
  return true
}

export function mapRazorpayCallbackToVerifyInput(
  payload: RazorpayCheckoutSuccessPayload,
): PaymentVerifyInput | null {
  const providerOrderId = payload.razorpay_order_id?.trim() ?? ''
  const providerPaymentId = payload.razorpay_payment_id?.trim() ?? ''
  const providerSignature = payload.razorpay_signature?.trim() ?? ''
  if (!providerOrderId || !providerPaymentId || !providerSignature) {
    return null
  }
  return {
    providerOrderId,
    providerPaymentId,
    providerSignature,
  }
}

export function buildRazorpayCheckoutOptions(
  record: PaymentRecord,
  callbacks: {
    onSuccess: (payload: RazorpayCheckoutSuccessPayload) => void
    onDismiss: () => void
  },
): RazorpayCheckoutOptions {
  const validationError = validateOrderForTestCheckout(record)
  if (validationError) {
    throw new Error(validationError)
  }
  return {
    key: record.providerKeyId!.trim(),
    amount: record.amountMinor!,
    currency: record.currency.trim().toUpperCase(),
    order_id: record.providerOrderId!.trim(),
    name: 'ExpoSync',
    description: `${record.opportunityTitle} (${record.bookingReference})`,
    notes: {
      bookingReference: record.bookingReference,
      ...(record.paymentReference ? { paymentReference: record.paymentReference } : {}),
    },
    theme: {
      color: '#0f766e',
    },
    handler: callbacks.onSuccess,
    modal: {
      ondismiss: callbacks.onDismiss,
    },
  }
}
