import type { PaymentStatus } from './booking'
import type { PaymentRecord } from './payment'

export const SUBSCRIPTION_STATUSES = [
  'ACTIVE',
  'TRIAL',
  'PENDING_PAYMENT',
  'EXPIRED',
  'CANCELLED',
] as const
export type SubscriptionStatus = (typeof SUBSCRIPTION_STATUSES)[number]

export const PLAN_AUDIENCES = ['COLLEGE', 'INDUSTRY', 'BOTH'] as const
export type PlanAudience = (typeof PLAN_AUDIENCES)[number]

export const BILLING_INTERVALS = ['FREE_TIER', 'MONTHLY', 'YEARLY', 'ONGOING'] as const
export type BillingInterval = (typeof BILLING_INTERVALS)[number]

export const SUBSCRIPTION_CHANGE_ACTIONS = ['ACTIVATE', 'RENEW', 'UPGRADE'] as const
export type SubscriptionChangeAction = (typeof SUBSCRIPTION_CHANGE_ACTIONS)[number]

export const ADMIN_SUBSCRIPTION_ACTIONS = ['ACTIVATE', 'SUSPEND', 'EXPIRE'] as const
export type AdminSubscriptionAction = (typeof ADMIN_SUBSCRIPTION_ACTIONS)[number]

export type OrganizationKind = 'COLLEGE' | 'INDUSTRY'
export type SubscriptionPortal = 'college' | 'industry'

export type SubscriptionPlan = {
  id: number
  code: string
  name: string
  description: string | null
  audience: PlanAudience
  priceAmount: number
  currency: string
  billingInterval: BillingInterval
  durationMonths: number | null
  freeTier: boolean
  trialDays: number
  active: boolean
  features: string[]
  maxOpportunities: number | null
  maxBookingsPerMonth: number | null
  maxStaffSeats: number | null
  createdAt?: string | null
  updatedAt?: string | null
}

export type OrganizationSubscription = {
  id: number
  subscriptionReference: string
  organizationId: number
  organizationName: string
  organizationKind: OrganizationKind
  planId: number
  planCode: string
  planName: string
  status: SubscriptionStatus
  startsAt: string
  expiresAt: string | null
  cancelledAt: string | null
  freeTier: boolean
  priceAmount: number
  currency: string
  billingInterval: BillingInterval
  usedOpportunities: number | null
  maxOpportunities: number | null
  usedBookingsThisMonth: number | null
  maxBookingsPerMonth: number | null
  usedStaffSeats: number | null
  maxStaffSeats: number | null
  latestPaymentReference: string | null
  latestPaymentStatus: string | null
  createdAt: string
}

export type SubscriptionHistoryItem = {
  id: number
  subscriptionReference: string
  planName: string
  status: SubscriptionStatus
  startsAt: string
  endsAt: string | null
  amountPaid: number | null
  currency: string | null
  paymentReference: string | null
  recordedAt: string
}

export type SubscriptionEntitlementSummary = {
  organizationId: number
  organizationName: string
  organizationKind: OrganizationKind
  subscriptionStatus: SubscriptionStatus | null
  planCode: string | null
  planName: string | null
  freeInitialAccess: boolean
  effectiveAccess: boolean
  features: string[]
  usedOpportunities: number | null
  maxOpportunities: number | null
  usedBookingsThisMonth: number | null
  maxBookingsPerMonth: number | null
  usedStaffSeats: number | null
  maxStaffSeats: number | null
  startsAt: string | null
  expiresAt: string | null
  enforcementPolicy: string
}

export type OrganizationSubscriptionOverview = {
  current: OrganizationSubscription | null
  pendingCheckout: OrganizationSubscription | null
  history: SubscriptionHistoryItem[]
  entitlements: SubscriptionEntitlementSummary
}

export type SubscriptionStatusHistoryEntry = {
  id: number
  subscriptionId: number
  eventType: string
  previousStatus: string | null
  newStatus: SubscriptionStatus
  actorUserId: number | null
  actorName: string | null
  reason: string | null
  occurredAt: string
}

export type SubscriptionPaymentAttemptEntry = {
  id: number
  attemptNumber: number
  eventType: string
  status: PaymentStatus
  providerOrderId: string | null
  providerPaymentId: string | null
  details: string | null
  occurredAt: string
}

export type SubscriptionTransactionRecord = {
  id: number
  paymentReference: string
  subscriptionId: number
  subscriptionReference: string
  organizationId: number
  organizationName: string
  organizationKind: OrganizationKind
  planName: string
  amount: number
  amountMinor: number
  currency: string
  subscriptionStatus: SubscriptionStatus
  paymentStatus: PaymentStatus
  provider: string
  providerKeyId: string | null
  providerOrderId: string | null
  providerPaymentId: string | null
  attemptNumber: number
  failureReason: string | null
  reconciliationRequired: boolean
  reconciliationReason: string | null
  testMode: boolean
  initiatedByName: string | null
  verifiedAt: string | null
  settledAt: string | null
  createdAt: string
  updatedAt: string
  attempts: SubscriptionPaymentAttemptEntry[]
}

export type SubscriptionAdminDetail = {
  subscription: OrganizationSubscription
  history: SubscriptionStatusHistoryEntry[]
  transactions: SubscriptionTransactionRecord[]
}

export type SubscriptionAdminSummary = {
  totalSubscriptions: number
  totalActive: number
  totalTrial: number
  totalPendingPayment: number
  totalExpired: number
  totalCancelled: number
  collegeSubscriptions: number
  industrySubscriptions: number
  freeTierActiveCount: number
  paidTierActiveCount: number
}

export type CreatePlanInput = {
  code: string
  name: string
  description?: string | null
  audience: PlanAudience
  priceAmount: number
  currency: string
  billingInterval: BillingInterval
  durationMonths: number | null
  freeTier: boolean
  trialDays: number
  maxOpportunities: number | null
  maxBookingsPerMonth: number | null
  maxStaffSeats: number | null
  features: string[]
}

export type UpdatePlanInput = Omit<CreatePlanInput, 'code'>

export type SubscriptionPlanFormValues = {
  code: string
  name: string
  description: string
  audience: PlanAudience
  priceAmount: string
  currency: string
  billingInterval: BillingInterval
  durationMonths: string
  freeTier: boolean
  trialDays: string
  maxOpportunities: string
  maxBookingsPerMonth: string
  maxStaffSeats: string
  featuresText: string
}

export const DEFAULT_PLAN_FORM: SubscriptionPlanFormValues = {
  code: '',
  name: '',
  description: '',
  audience: 'BOTH',
  priceAmount: '0',
  currency: 'INR',
  billingInterval: 'MONTHLY',
  durationMonths: '1',
  freeTier: false,
  trialDays: '0',
  maxOpportunities: '',
  maxBookingsPerMonth: '',
  maxStaffSeats: '',
  featuresText: '',
}

export type SubscriptionAdminFilterParams = {
  search: string
  organizationKind: OrganizationKind | ''
  status: SubscriptionStatus | ''
  planCode?: string
  page: number
  size: number
}

export type SubscriptionPaymentVerifyInput = {
  providerOrderId: string
  providerPaymentId: string
  providerSignature: string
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

export function canAccessOrganizationSubscription(roles: readonly string[]): boolean {
  return roles.some(role =>
    [
      'COLLEGE_ADMIN',
      'FACULTY_COORDINATOR',
      'INDUSTRY_ADMIN',
      'INDUSTRY_SUPERVISOR',
      'INDUSTRY_MENTOR',
    ].includes(role),
  )
}

export function canManageOrganizationSubscription(roles: readonly string[]): boolean {
  return roles.includes('COLLEGE_ADMIN') || roles.includes('INDUSTRY_ADMIN')
}

export function canManagePlatformSubscriptions(roles: readonly string[]): boolean {
  return roles.includes('PLATFORM_ADMIN')
}

export function canInitiateSubscriptionPayment(
  subscription: Pick<OrganizationSubscription, 'status' | 'freeTier'> | null | undefined,
  canManage: boolean,
): boolean {
  return Boolean(
    canManage && subscription && subscription.status === 'PENDING_PAYMENT' && !subscription.freeTier,
  )
}

export function canRetrySubscriptionPayment(
  tx: Pick<SubscriptionTransactionRecord, 'paymentStatus'>,
  canManage: boolean,
): boolean {
  return canManage && tx.paymentStatus === 'FAILED'
}

export function formatSubscriptionQuota(
  used: number | null | undefined,
  limit: number | null | undefined,
): string {
  const usedDisplay = used === null || used === undefined ? '—' : String(used)
  const limitDisplay = limit === null || limit === undefined ? 'Unlimited' : String(limit)
  return `${usedDisplay} / ${limitDisplay}`
}

export function toSubscriptionRazorpayRecord(tx: SubscriptionTransactionRecord): PaymentRecord {
  return {
    id: tx.id,
    paymentReference: tx.paymentReference,
    bookingId: tx.subscriptionId,
    bookingReference: tx.subscriptionReference,
    opportunityTitle: tx.planName,
    collegeName: tx.organizationName,
    industryName: 'ExpoSync Platform Subscription',
    participantCount: 1,
    perParticipantFee: tx.amount,
    totalAmount: tx.amount,
    amountMinor: tx.amountMinor,
    currency: tx.currency,
    paymentStatus: tx.paymentStatus,
    bookingStatus: 'APPROVED',
    provider: tx.provider,
    providerKeyId: tx.providerKeyId,
    providerOrderId: tx.providerOrderId,
    providerPaymentId: tx.providerPaymentId,
    transactionReference: tx.paymentReference,
    attemptNumber: tx.attemptNumber,
    failureReason: tx.failureReason,
    reconciliationRequired: tx.reconciliationRequired,
    reconciliationReason: tx.reconciliationReason,
    testMode: tx.testMode,
    initiatedByName: tx.initiatedByName,
    verifiedAt: tx.verifiedAt,
    settledAt: tx.settledAt,
    createdAt: tx.createdAt,
    updatedAt: tx.updatedAt,
    attempts: [],
  }
}

export function validatePlanForm(
  values: SubscriptionPlanFormValues,
  isCreate: boolean,
): Partial<Record<keyof SubscriptionPlanFormValues, string>> {
  const errors: Partial<Record<keyof SubscriptionPlanFormValues, string>> = {}
  if (isCreate) {
    const code = values.code.trim()
    if (code.length < 3 || code.length > 48) {
      errors.code = 'Plan code must be between 3 and 48 characters.'
    }
  }
  const name = values.name.trim()
  if (name.length < 2 || name.length > 120) {
    errors.name = 'Plan name must be between 2 and 120 characters.'
  }
  if (values.description.trim().length > 500) {
    errors.description = 'Description must be 500 characters or fewer.'
  }
  if (!PLAN_AUDIENCES.includes(values.audience)) {
    errors.audience = 'Select a valid plan audience.'
  }
  if (!BILLING_INTERVALS.includes(values.billingInterval)) {
    errors.billingInterval = 'Select a valid billing interval.'
  }
  const price = Number(values.priceAmount)
  if (!Number.isFinite(price) || price < 0) {
    errors.priceAmount = 'Price must be zero or greater.'
  }
  if (values.freeTier && price !== 0) {
    errors.priceAmount = 'Free tier plans must have price 0.'
  }
  if (!values.freeTier && price <= 0) {
    errors.priceAmount = 'Paid plans must have a positive price.'
  }
  const currency = values.currency.trim()
  if (currency.length !== 3) {
    errors.currency = 'Currency must be a 3-letter ISO code (e.g. INR).'
  }
  if (values.billingInterval !== 'FREE_TIER' && values.billingInterval !== 'ONGOING') {
    const months = Number(values.durationMonths)
    if (!Number.isInteger(months) || months < 1) {
      errors.durationMonths = 'Duration months must be at least 1.'
    }
  }
  const trial = Number(values.trialDays || '0')
  if (!Number.isInteger(trial) || trial < 0) {
    errors.trialDays = 'Trial days must be 0 or greater.'
  }
  for (const key of ['maxOpportunities', 'maxBookingsPerMonth', 'maxStaffSeats'] as const) {
    const raw = values[key].trim()
    if (raw) {
      const parsed = Number(raw)
      if (!Number.isInteger(parsed) || parsed < 0) {
        errors[key] = 'Quota must be a non-negative whole number (leave blank for unlimited).'
      }
    }
  }
  return errors
}
