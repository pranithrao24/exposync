import { authorized } from '../context/authSession'
import type {
  Opportunity,
  OpportunityDetails,
  OpportunityDiscoveryFilters,
  OpportunityFilterParams,
  OpportunityFormValues,
  OpportunityPage,
  OpportunitySession,
  OpportunityStatus,
  ServiceResult,
  SessionFormValues,
  SessionState,
} from '../types/opportunity'
import { buildApiQuery, isServiceUnavailableError } from './serviceHelpers'
import { localDateTimeInputToUtcIso } from '../utils/dateTimeInput'

function toOpportunityPayload(values: OpportunityFormValues) {
  return {
    title: values.title.trim(),
    exposureType: values.exposureType,
    description: values.description.trim(),
    deliveryMode: values.deliveryMode,
    location: values.location.trim() || null,
    pricingType: values.pricingType,
    basePrice: values.pricingType === 'FREE' ? 0 : Number(values.basePrice),
    currency: values.currency.trim().toUpperCase() || 'INR',
    eligibilityCriteria: values.eligibilityCriteria.trim() || null,
    safetyNotes: values.safetyNotes.trim() || null,
    status: values.status,
  }
}

function toSessionPayload(
  values: SessionFormValues,
  originalSession?: Pick<OpportunitySession, 'startAt' | 'endAt'> | null,
) {
  const startAt = localDateTimeInputToUtcIso(values.startAt, originalSession?.startAt) ?? values.startAt
  const endAt = localDateTimeInputToUtcIso(values.endAt, originalSession?.endAt) ?? values.endAt
  return {
    title: values.title.trim(),
    startAt,
    endAt,
    capacity: Number(values.capacity),
    pricingType: values.pricingType,
    price: values.pricingType === 'FREE' ? 0 : Number(values.price),
    currency: values.currency.trim().toUpperCase() || 'INR',
    state: values.state,
  }
}

export async function listIndustryOpportunities(
  filters: OpportunityFilterParams,
): Promise<ServiceResult<OpportunityPage>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      status: filters.status,
      pricingType: filters.pricingType,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<OpportunityPage>('get', `/industry/opportunities${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Industry Opportunity endpoints are not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function getIndustryOpportunity(
  opportunityId: number,
): Promise<Opportunity> {
  return authorized<Opportunity>('get', `/industry/opportunities/${opportunityId}`)
}

export async function createIndustryOpportunity(
  values: OpportunityFormValues,
): Promise<ServiceResult<Opportunity>> {
  try {
    const data = await authorized<Opportunity>('post', '/industry/opportunities', toOpportunityPayload(values))
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Creating opportunities is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function updateIndustryOpportunity(
  opportunityId: number,
  values: OpportunityFormValues,
): Promise<ServiceResult<Opportunity>> {
  try {
    const data = await authorized<Opportunity>(
      'put',
      `/industry/opportunities/${opportunityId}`,
      toOpportunityPayload(values),
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Updating opportunities is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function updateIndustryOpportunityStatus(
  opportunityId: number,
  status: OpportunityStatus,
): Promise<Opportunity> {
  return authorized<Opportunity>('patch', `/industry/opportunities/${opportunityId}/status`, { status })
}

export async function listOpportunitySessions(
  opportunityId: number | null,
): Promise<ServiceResult<OpportunitySession[]>> {
  try {
    const path = opportunityId !== null
      ? `/industry/opportunities/${opportunityId}/sessions`
      : '/industry/sessions'
    const data = await authorized<OpportunitySession[]>('get', path)
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Opportunity Sessions endpoints are not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function createOpportunitySession(
  opportunityId: number,
  values: SessionFormValues,
): Promise<ServiceResult<OpportunitySession>> {
  try {
    const data = await authorized<OpportunitySession>(
      'post',
      `/industry/opportunities/${opportunityId}/sessions`,
      toSessionPayload(values),
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Creating scheduled sessions is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function updateOpportunitySession(
  opportunityId: number,
  sessionId: number,
  values: SessionFormValues,
  originalSession?: Pick<OpportunitySession, 'startAt' | 'endAt'> | null,
): Promise<ServiceResult<OpportunitySession>> {
  try {
    const data = await authorized<OpportunitySession>(
      'put',
      `/industry/opportunities/${opportunityId}/sessions/${sessionId}`,
      toSessionPayload(values, originalSession),
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Updating scheduled sessions is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function updateOpportunitySessionStatus(
  opportunityId: number,
  sessionId: number,
  state: SessionState,
): Promise<OpportunitySession> {
  return authorized<OpportunitySession>(
    'patch',
    `/industry/opportunities/${opportunityId}/sessions/${sessionId}/status`,
    { state },
  )
}

export async function listPublishedOpportunities(
  portal: 'student' | 'college',
  filters: OpportunityDiscoveryFilters,
): Promise<ServiceResult<OpportunityPage>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      location: filters.location.trim(),
      deliveryMode: filters.deliveryMode,
      pricingType: filters.pricingType,
      startDate: filters.startDate,
      endDate: filters.endDate,
      availability: filters.availability,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<OpportunityPage>('get', `/${portal}/opportunities${query}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Opportunity Discovery endpoints are not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function getPublishedOpportunityDetails(
  portal: 'student' | 'college',
  opportunityId: number,
): Promise<ServiceResult<OpportunityDetails>> {
  try {
    const data = await authorized<OpportunityDetails>('get', `/${portal}/opportunities/${opportunityId}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Opportunity details are unavailable on the current backend instance.',
      }
    }
    throw failure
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
    reason: 'Use StudentParticipationPanel to submit participation requests with reason and acknowledgements.',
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
    reason: 'Use CollegeBookingPanel to configure and submit college bookings.',
  }
}
