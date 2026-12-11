import type {
  Opportunity,
  OpportunityDetails,
  OpportunityDiscoveryFilters,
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

export async function listPublishedOpportunities(
  portal: 'student' | 'college',
  filters: OpportunityDiscoveryFilters,
): Promise<ServiceResult<OpportunityPage>> {
  void portal
  void filters
  return {
    status: 'unavailable',
    reason:
      'Opportunity Discovery backend endpoints are not available yet. Published opportunities and live availability will load once Developer 1 completes the Opportunity APIs.',
  }
}

export async function getPublishedOpportunityDetails(
  portal: 'student' | 'college',
  opportunityId: number,
): Promise<ServiceResult<OpportunityDetails>> {
  void portal
  void opportunityId
  return {
    status: 'unavailable',
    reason:
      'Opportunity details and scheduled sessions are unavailable until the Opportunity Discovery APIs are implemented.',
  }
}

export async function requestStudentParticipation(
  opportunityId: number,
  sessionId: number | null,
): Promise<ServiceResult<void>> {
  void opportunityId
  void sessionId
  return {
    status: 'unavailable',
    reason:
      'Student participation requests are disabled until the Participation Request API is implemented.',
  }
}

export async function createCollegeBookingDraft(
  opportunityId: number,
  sessionId: number | null,
): Promise<ServiceResult<void>> {
  void opportunityId
  void sessionId
  return {
    status: 'unavailable',
    reason:
      'College booking creation is disabled until the College Booking API is implemented.',
  }
}
