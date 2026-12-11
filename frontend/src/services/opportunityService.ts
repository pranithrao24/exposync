import axios from 'axios'
import { authorized } from '../context/authSession'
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

function buildQuery(params: Record<string, string | number | undefined | null>): string {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && String(value) !== '') {
      query.set(key, String(value))
    }
  }
  const encoded = query.toString()
  return encoded ? `?${encoded}` : ''
}

function isEndpointUnavailable(failure: unknown): boolean {
  return axios.isAxiosError(failure) && (failure.response?.status === 404 || failure.response?.status === 501)
}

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

function toSessionPayload(values: SessionFormValues) {
  return {
    title: values.title.trim(),
    startAt: values.startAt,
    endAt: values.endAt,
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
    const query = buildQuery({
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
    if (isEndpointUnavailable(failure)) {
      return {
        status: 'unavailable',
        reason: 'Industry Opportunity endpoints are not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function createIndustryOpportunity(
  values: OpportunityFormValues,
): Promise<ServiceResult<Opportunity>> {
  try {
    const data = await authorized<Opportunity>('post', '/industry/opportunities', toOpportunityPayload(values))
    return { status: 'available', data }
  } catch (failure) {
    if (isEndpointUnavailable(failure)) {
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
    if (isEndpointUnavailable(failure)) {
      return {
        status: 'unavailable',
        reason: 'Updating opportunities is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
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
    if (isEndpointUnavailable(failure)) {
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
    if (isEndpointUnavailable(failure)) {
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
): Promise<ServiceResult<OpportunitySession>> {
  try {
    const data = await authorized<OpportunitySession>(
      'put',
      `/industry/opportunities/${opportunityId}/sessions/${sessionId}`,
      toSessionPayload(values),
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isEndpointUnavailable(failure)) {
      return {
        status: 'unavailable',
        reason: 'Updating scheduled sessions is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function listPublishedOpportunities(
  portal: 'student' | 'college',
  filters: OpportunityDiscoveryFilters,
): Promise<ServiceResult<OpportunityPage>> {
  try {
    const query = buildQuery({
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
    if (isEndpointUnavailable(failure)) {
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
    if (isEndpointUnavailable(failure)) {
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
