import type {
  Opportunity,
  OpportunityFilterParams,
  OpportunityFormValues,
  OpportunityPage,
  OpportunitySession,
  ServiceResult,
  SessionFormValues,
} from '../types/opportunity'

const PENDING_OPPORTUNITY_API =
  'Industry Opportunity & Session backend endpoints are not available yet. Persistence actions remain disabled until Developer 1 implements the opportunity APIs.'

export async function listIndustryOpportunities(
  filters: OpportunityFilterParams,
): Promise<ServiceResult<OpportunityPage>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_OPPORTUNITY_API,
  }
}

export async function createIndustryOpportunity(
  values: OpportunityFormValues,
): Promise<ServiceResult<Opportunity>> {
  void values
  return {
    status: 'unavailable',
    reason: 'Creating opportunities is disabled until the Industry Opportunities API is implemented.',
  }
}

export async function updateIndustryOpportunity(
  opportunityId: number,
  values: OpportunityFormValues,
): Promise<ServiceResult<Opportunity>> {
  void opportunityId
  void values
  return {
    status: 'unavailable',
    reason: 'Updating opportunities is disabled until the Industry Opportunities API is implemented.',
  }
}

export async function listOpportunitySessions(
  opportunityId: number | null,
): Promise<ServiceResult<OpportunitySession[]>> {
  void opportunityId
  return {
    status: 'unavailable',
    reason: 'Loading scheduled sessions is disabled until the Opportunity Sessions API is implemented.',
  }
}

export async function createOpportunitySession(
  opportunityId: number,
  values: SessionFormValues,
): Promise<ServiceResult<OpportunitySession>> {
  void opportunityId
  void values
  return {
    status: 'unavailable',
    reason: 'Creating scheduled sessions is disabled until the Opportunity Sessions API is implemented.',
  }
}

export async function updateOpportunitySession(
  opportunityId: number,
  sessionId: number,
  values: SessionFormValues,
): Promise<ServiceResult<OpportunitySession>> {
  void opportunityId
  void sessionId
  void values
  return {
    status: 'unavailable',
    reason: 'Updating scheduled sessions is disabled until the Opportunity Sessions API is implemented.',
  }
}
