import axios from 'axios'
import { authorized } from '../context/authSession'
import type {
  AdminSubscriptionAction,
  CreatePlanInput,
  OrganizationKind,
  OrganizationSubscription,
  OrganizationSubscriptionOverview,
  PlanAudience,
  SubscriptionAdminDetail,
  SubscriptionAdminFilterParams,
  SubscriptionAdminSummary,
  SubscriptionChangeAction,
  SubscriptionEntitlementSummary,
  SubscriptionPage,
  SubscriptionPaymentVerifyInput,
  SubscriptionPlan,
  SubscriptionPortal,
  SubscriptionServiceResult,
  SubscriptionTransactionRecord,
  UpdatePlanInput,
} from '../types/subscription'
import { buildApiQuery } from './serviceHelpers'

function isMissingSubscriptionEndpoint(failure: unknown): boolean {
  if (!axios.isAxiosError(failure)) return false
  const status = failure.response?.status
  if (status === 501) return true
  if (status !== 404) return false
  const data = failure.response?.data as { message?: unknown } | undefined
  if (typeof data?.message === 'string' && data.message.startsWith('No static resource')) {
    return true
  }
  return false
}

// --- Platform Admin (8 endpoints) ---

export async function listAdminSubscriptionPlans(
  audience?: PlanAudience | '',
  activeOnly?: boolean,
): Promise<SubscriptionServiceResult<SubscriptionPlan[]>> {
  const query = buildApiQuery({
    audience: audience || undefined,
    activeOnly: activeOnly === undefined ? undefined : String(activeOnly),
  })
  try {
    const data = await authorized<SubscriptionPlan[]>('get', `/admin/subscription-plans${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Admin subscription plans endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function createAdminSubscriptionPlan(
  input: CreatePlanInput,
): Promise<SubscriptionServiceResult<SubscriptionPlan>> {
  try {
    const data = await authorized<SubscriptionPlan>('post', '/admin/subscription-plans', input)
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Create subscription plan endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function updateAdminSubscriptionPlan(
  planId: number,
  input: UpdatePlanInput,
): Promise<SubscriptionServiceResult<SubscriptionPlan>> {
  try {
    const data = await authorized<SubscriptionPlan>(
      'put',
      `/admin/subscription-plans/${planId}`,
      input,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Update subscription plan endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function setAdminSubscriptionPlanStatus(
  planId: number,
  active: boolean,
  reason?: string,
): Promise<SubscriptionServiceResult<SubscriptionPlan>> {
  try {
    const data = await authorized<SubscriptionPlan>(
      'patch',
      `/admin/subscription-plans/${planId}/status`,
      { active, reason: reason?.trim() || undefined },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Plan status toggle endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listAdminSubscriptions(
  filters: SubscriptionAdminFilterParams,
): Promise<SubscriptionServiceResult<SubscriptionPage<OrganizationSubscription>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    organizationKind: filters.organizationKind,
    status: filters.status,
    planCode: filters.planCode?.trim(),
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<SubscriptionPage<OrganizationSubscription>>(
      'get',
      `/admin/subscriptions${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Admin subscriptions directory endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getAdminSubscriptionsSummary(): Promise<
  SubscriptionServiceResult<SubscriptionAdminSummary>
> {
  try {
    const data = await authorized<SubscriptionAdminSummary>('get', '/admin/subscriptions/summary')
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Admin subscriptions summary endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getAdminSubscriptionDetail(
  subscriptionId: number,
): Promise<SubscriptionServiceResult<SubscriptionAdminDetail>> {
  try {
    const data = await authorized<SubscriptionAdminDetail>(
      'get',
      `/admin/subscriptions/${subscriptionId}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Admin subscription detail endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function administerOrganizationSubscription(
  subscriptionId: number,
  action: AdminSubscriptionAction,
  reason: string,
): Promise<SubscriptionServiceResult<OrganizationSubscription>> {
  try {
    const data = await authorized<OrganizationSubscription>(
      'post',
      `/admin/subscriptions/${subscriptionId}/action`,
      { action, reason: reason.trim() },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Admin subscription action endpoint is not available yet.' }
    }
    throw failure
  }
}

// --- College (10 endpoints) & Industry (10 endpoints) ---

export async function listSubscriptionPlans(
  portalOrKind: SubscriptionPortal | OrganizationKind,
): Promise<SubscriptionServiceResult<SubscriptionPlan[]>> {
  const portal: SubscriptionPortal =
    portalOrKind === 'COLLEGE' || portalOrKind === 'college' ? 'college' : 'industry'
  try {
    const data = await authorized<SubscriptionPlan[]>('get', `/${portal}/subscription/plans`)
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Subscription catalog endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getCurrentOrganizationSubscription(
  portal: SubscriptionPortal,
): Promise<SubscriptionServiceResult<OrganizationSubscriptionOverview>> {
  try {
    const data = await authorized<OrganizationSubscriptionOverview>(
      'get',
      `/${portal}/subscription`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Organization subscription overview endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getOrganizationEntitlements(
  portal: SubscriptionPortal,
): Promise<SubscriptionServiceResult<SubscriptionEntitlementSummary>> {
  try {
    const data = await authorized<SubscriptionEntitlementSummary>(
      'get',
      `/${portal}/subscription/entitlements`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Organization entitlements endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function requestSubscriptionChange(
  portal: SubscriptionPortal,
  action: SubscriptionChangeAction,
  planId: number,
): Promise<SubscriptionServiceResult<OrganizationSubscription>> {
  try {
    const data = await authorized<OrganizationSubscription>(
      'post',
      `/${portal}/subscription/change`,
      { action, planId },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Subscription change endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function cancelOrganizationSubscription(
  portal: SubscriptionPortal,
  reason: string,
): Promise<SubscriptionServiceResult<OrganizationSubscription>> {
  try {
    const data = await authorized<OrganizationSubscription>(
      'post',
      `/${portal}/subscription/cancel`,
      { reason: reason.trim() },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Subscription cancellation endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listSubscriptionPayments(
  portal: SubscriptionPortal,
  page = 0,
  size = 20,
): Promise<SubscriptionServiceResult<SubscriptionPage<SubscriptionTransactionRecord>>> {
  const query = buildApiQuery({ page, size })
  try {
    const data = await authorized<SubscriptionPage<SubscriptionTransactionRecord>>(
      'get',
      `/${portal}/subscription/payments${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Subscription payments endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function initiateSubscriptionPayment(
  portal: SubscriptionPortal,
  subscriptionId: number,
): Promise<SubscriptionServiceResult<SubscriptionTransactionRecord>> {
  try {
    const data = await authorized<SubscriptionTransactionRecord>(
      'post',
      `/${portal}/subscription/${subscriptionId}/payments/initiate`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Subscription payment initiation endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function verifySubscriptionPayment(
  portal: SubscriptionPortal,
  paymentId: number,
  input: SubscriptionPaymentVerifyInput,
): Promise<SubscriptionServiceResult<SubscriptionTransactionRecord>> {
  try {
    const data = await authorized<SubscriptionTransactionRecord>(
      'post',
      `/${portal}/subscription/payments/${paymentId}/verify`,
      input,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Subscription payment verification endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function markSubscriptionPaymentFailed(
  portal: SubscriptionPortal,
  paymentId: number,
  failureReason?: string,
): Promise<SubscriptionServiceResult<SubscriptionTransactionRecord>> {
  try {
    const data = await authorized<SubscriptionTransactionRecord>(
      'post',
      `/${portal}/subscription/payments/${paymentId}/fail`,
      failureReason?.trim() ? { failureReason: failureReason.trim() } : undefined,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Subscription payment failure endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function retrySubscriptionPayment(
  portal: SubscriptionPortal,
  paymentId: number,
): Promise<SubscriptionServiceResult<SubscriptionTransactionRecord>> {
  try {
    const data = await authorized<SubscriptionTransactionRecord>(
      'post',
      `/${portal}/subscription/payments/${paymentId}/retry`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingSubscriptionEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Subscription payment retry endpoint is not available yet.' }
    }
    throw failure
  }
}
