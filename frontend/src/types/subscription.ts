export const SUBSCRIPTION_STATUSES = [
  'ACTIVE',
  'TRIAL',
  'PENDING_PAYMENT',
  'EXPIRED',
  'CANCELLED',
] as const
export type SubscriptionStatus = (typeof SUBSCRIPTION_STATUSES)[number]

export type SubscriptionPlan = {
  id: number
  code: string
  name: string
  audience: 'COLLEGE' | 'INDUSTRY' | 'BOTH'
  priceAmount: number
  currency: string
  billingInterval: string
  freeTier: boolean
  features: string[]
  maxOpportunities: number | null
  maxBookingsPerMonth: number | null
  maxCoordinatorsOrStaff: number | null
}

export type OrganizationSubscription = {
  id: number
  organizationId: number
  organizationName: string
  organizationKind: 'COLLEGE' | 'INDUSTRY'
  planId: number
  planCode: string
  planName: string
  status: SubscriptionStatus
  startsAt: string
  expiresAt: string | null
  usedOpportunities: number | null
  maxOpportunities: number | null
  usedBookingsThisMonth: number | null
  maxBookingsPerMonth: number | null
  usedStaffSeats: number | null
  maxStaffSeats: number | null
  latestPaymentReference: string | null
  latestPaymentStatus: string | null
}

export type SubscriptionHistoryItem = {
  id: number
  planName: string
  status: SubscriptionStatus
  startsAt: string
  endsAt: string | null
  amountPaid: number | null
  currency: string | null
  paymentReference: string | null
  recordedAt: string
}

export type SubscriptionAdminFilterParams = {
  search: string
  organizationKind: 'COLLEGE' | 'INDUSTRY' | ''
  status: SubscriptionStatus | ''
  page: number
  size: number
}

export type SubscriptionPage<T> = {
  items: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export type SubscriptionServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }
