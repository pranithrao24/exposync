import type {
  OrganizationSubscription,
  SubscriptionAdminFilterParams,
  SubscriptionHistoryItem,
  SubscriptionPage,
  SubscriptionPlan,
  SubscriptionServiceResult,
} from '../types/subscription'

const PENDING_SUBSCRIPTION_API =
  'Subscription plan and organization billing endpoints are pending from Developer 1. Plan activation, upgrades, renewals and simulated subscription payments remain disabled until backend endpoints are implemented.'

export async function listSubscriptionPlans(
  organizationKind?: 'COLLEGE' | 'INDUSTRY',
): Promise<SubscriptionServiceResult<SubscriptionPlan[]>> {
  void organizationKind
  return { status: 'unavailable', reason: PENDING_SUBSCRIPTION_API }
}

export async function getCurrentOrganizationSubscription(
  portal: 'college' | 'industry',
): Promise<
  SubscriptionServiceResult<{
    current: OrganizationSubscription | null
    history: SubscriptionHistoryItem[]
  }>
> {
  void portal
  return { status: 'unavailable', reason: PENDING_SUBSCRIPTION_API }
}

export async function requestSubscriptionChange(
  portal: 'college' | 'industry',
  action: 'ACTIVATE' | 'RENEW' | 'UPGRADE',
  planId: number,
): Promise<SubscriptionServiceResult<OrganizationSubscription>> {
  void portal
  void action
  void planId
  return { status: 'unavailable', reason: PENDING_SUBSCRIPTION_API }
}

export async function cancelOrganizationSubscription(
  portal: 'college' | 'industry',
  reason: string,
): Promise<SubscriptionServiceResult<OrganizationSubscription>> {
  void portal
  void reason
  return { status: 'unavailable', reason: PENDING_SUBSCRIPTION_API }
}

export async function listAdminSubscriptions(
  filters: SubscriptionAdminFilterParams,
): Promise<SubscriptionServiceResult<SubscriptionPage<OrganizationSubscription>>> {
  void filters
  return { status: 'unavailable', reason: PENDING_SUBSCRIPTION_API }
}

export async function administerOrganizationSubscription(
  subscriptionId: number,
  action: 'ACTIVATE' | 'SUSPEND' | 'EXPIRE',
  reason: string,
): Promise<SubscriptionServiceResult<OrganizationSubscription>> {
  void subscriptionId
  void action
  void reason
  return { status: 'unavailable', reason: PENDING_SUBSCRIPTION_API }
}
