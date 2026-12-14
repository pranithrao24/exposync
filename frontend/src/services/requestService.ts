import axios from 'axios'
import { authorized } from '../context/authSession'
import { localDateTimeInputToUtcIso } from '../utils/dateTimeInput'
import type {
  CollegeDepartmentOption,
  CollegeScheduleResponseAction,
  CustomExposureRequest,
  CustomRequestDecisionAction,
  CustomRequestFormValues,
  CustomRequestScheduleFormValues,
  IndustryOption,
  ParticipationDecisionAction,
  ParticipationRequest,
  ParticipationRequestFormValues,
  RequestFilterParams,
  RequestPage,
  RequestServiceResult,
} from '../types/request'
import {
  buildApiQuery,
  isCollectionEndpointUnavailable,
  isResourceEndpointUnavailable,
  isServiceUnavailableError,
} from './serviceHelpers'

const PENDING_CUSTOM_REQUEST_API =
  'Custom exposure request endpoints are not yet available on the connected backend.'

/**
 * Confirmed backend API: GET /api/v1/college/departments (CollegeController.java).
 */
export async function fetchCollegeDepartmentsForRequests(): Promise<CollegeDepartmentOption[]> {
  return authorized<CollegeDepartmentOption[]>('get', '/college/departments')
}

export async function listVerifiedIndustriesForCustomRequest(): Promise<RequestServiceResult<IndustryOption[]>> {
  try {
    const data = await authorized<IndustryOption[]>('get', '/college/industries')
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/student/participation-requests (StudentBookingController.java).
 */
export async function listStudentParticipationRequests(
  filters: RequestFilterParams,
): Promise<RequestServiceResult<RequestPage<ParticipationRequest>>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      status: filters.status,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<RequestPage<ParticipationRequest>>(
      'get',
      `/student/participation-requests${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Student participation request endpoints are not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/student/participation-requests (StudentBookingController.java).
 */
export async function submitStudentParticipationRequest(
  values: ParticipationRequestFormValues,
): Promise<RequestServiceResult<ParticipationRequest>> {
  try {
    const data = await authorized<ParticipationRequest>('post', '/student/participation-requests', {
      opportunityId: Number(values.opportunityId),
      sessionId: values.sessionId ? Number(values.sessionId) : null,
      reason: values.reason.trim(),
      learningObjectives: values.learningObjectives.trim(),
      additionalNotes: values.additionalNotes.trim() || null,
      eligibilityConfirmed: values.eligibilityConfirmed,
      safetyAcknowledged: values.safetyAcknowledged,
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Submitting participation requests is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/student/participation-requests/{id}/withdraw (StudentBookingController.java).
 */
export async function withdrawStudentParticipationRequest(
  requestId: number,
): Promise<RequestServiceResult<ParticipationRequest>> {
  try {
    const data = await authorized<ParticipationRequest>(
      'post',
      `/student/participation-requests/${requestId}/withdraw`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (axios.isAxiosError(failure) && failure.response?.status === 501) {
      return {
        status: 'unavailable',
        reason: 'Withdrawing participation requests is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

function buildCollegeCustomRequestBody(values: CustomRequestFormValues, includeSubmitFlag: boolean) {
  const payload: Record<string, unknown> = {
    industryId: Number(values.industryId),
    title: values.title.trim(),
    exposureType: values.exposureType,
    description: values.description.trim() || null,
    departmentId: values.departmentId ? Number(values.departmentId) : null,
    departmentName: values.departmentName.trim() || null,
    participantCount: Number(values.participantCount),
    preferredStartDate: values.preferredStartDate,
    preferredEndDate: values.preferredEndDate,
    learningObjectives: values.learningObjectives.trim(),
    specialRequirements: values.specialRequirements.trim() || null,
    additionalNotes: values.additionalNotes.trim() || null,
  }
  if (includeSubmitFlag) {
    payload.submitImmediately = values.submitImmediately
  }
  return payload
}

export async function listCollegeCustomRequests(
  filters: RequestFilterParams,
): Promise<RequestServiceResult<RequestPage<CustomExposureRequest>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    industryId: filters.industryId ? Number(filters.industryId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<RequestPage<CustomExposureRequest>>(
      'get',
      `/college/custom-requests${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function getCollegeCustomRequest(
  requestId: number,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const data = await authorized<CustomExposureRequest>('get', `/college/custom-requests/${requestId}`)
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function submitCollegeCustomRequest(
  values: CustomRequestFormValues,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const data = await authorized<CustomExposureRequest>(
      'post',
      '/college/custom-requests',
      buildCollegeCustomRequestBody(values, true),
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function updateCollegeCustomRequestDraft(
  requestId: number,
  values: CustomRequestFormValues,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const data = await authorized<CustomExposureRequest>(
      'put',
      `/college/custom-requests/${requestId}`,
      buildCollegeCustomRequestBody(values, false),
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function submitCollegeCustomRequestDraft(
  requestId: number,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const data = await authorized<CustomExposureRequest>(
      'post',
      `/college/custom-requests/${requestId}/submit`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function respondToCustomRequestSchedule(
  requestId: number,
  decision: CollegeScheduleResponseAction,
  remarks?: string,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const data = await authorized<CustomExposureRequest>(
      'post',
      `/college/custom-requests/${requestId}/respond-schedule`,
      { decision, remarks: remarks?.trim() || null },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function cancelCollegeCustomRequest(
  requestId: number,
  reason?: string,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const body = reason?.trim() ? { reason: reason.trim() } : undefined
    const data = await authorized<CustomExposureRequest>(
      'post',
      `/college/custom-requests/${requestId}/cancel`,
      body,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function withdrawCollegeCustomRequest(
  requestId: number,
  reason?: string,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const body = reason?.trim() ? { reason: reason.trim() } : undefined
    const data = await authorized<CustomExposureRequest>(
      'post',
      `/college/custom-requests/${requestId}/withdraw`,
      body,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: GET /api/v1/college/participation-requests or GET /api/v1/industry/participation-requests.
 */
export async function listIncomingParticipationRequests(
  portal: 'college' | 'industry',
  filters: RequestFilterParams,
): Promise<RequestServiceResult<RequestPage<ParticipationRequest>>> {
  try {
    const query = buildApiQuery({
      search: filters.search.trim(),
      exposureType: filters.exposureType,
      status: filters.status,
      page: filters.page,
      size: filters.size,
    })
    const data = await authorized<RequestPage<ParticipationRequest>>(
      'get',
      `/${portal}/participation-requests${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Participation request review endpoints are not reachable on the current backend instance.',
      }
    }
    throw failure
  }
}

/**
 * Confirmed backend API: POST /api/v1/{portal}/participation-requests/{id}/decision.
 */
export async function decideParticipationRequest(
  portal: 'college' | 'industry',
  requestId: number,
  action: ParticipationDecisionAction,
  remarks: string,
): Promise<RequestServiceResult<ParticipationRequest>> {
  try {
    const data = await authorized<ParticipationRequest>(
      'post',
      `/${portal}/participation-requests/${requestId}/decision`,
      {
        action,
        remarks: remarks.trim() || null,
      },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isServiceUnavailableError(failure)) {
      return {
        status: 'unavailable',
        reason: 'Participation request decision endpoint is unavailable on the current backend instance.',
      }
    }
    throw failure
  }
}

export async function listIncomingCustomRequests(
  filters: RequestFilterParams,
): Promise<RequestServiceResult<RequestPage<CustomExposureRequest>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    collegeId: filters.collegeId ? Number(filters.collegeId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<RequestPage<CustomExposureRequest>>(
      'get',
      `/industry/custom-requests${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function getIncomingCustomRequest(
  requestId: number,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const data = await authorized<CustomExposureRequest>(
      'get',
      `/industry/custom-requests/${requestId}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function decideCustomRequest(
  requestId: number,
  action: CustomRequestDecisionAction,
  remarks: string,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const data = await authorized<CustomExposureRequest>(
      'post',
      `/industry/custom-requests/${requestId}/decision`,
      { action, remarks: remarks.trim() || null },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function proposeCustomRequestSchedule(
  requestId: number,
  values: CustomRequestScheduleFormValues,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const data = await authorized<CustomExposureRequest>(
      'post',
      `/industry/custom-requests/${requestId}/propose-schedule`,
      {
        startAt: localDateTimeInputToUtcIso(values.startAt) ?? values.startAt,
        endAt: localDateTimeInputToUtcIso(values.endAt) ?? values.endAt,
        deliveryMode: values.deliveryMode,
        location: values.deliveryMode === 'REMOTE' ? values.location.trim() || null : values.location.trim(),
        capacity: Number(values.capacity),
        pricingType: values.pricingType,
        price: values.pricingType === 'FREE' ? 0 : Number(values.price),
        currency: (values.currency.trim() || 'INR').toUpperCase(),
        notes: values.notes.trim() || null,
      },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function confirmCustomRequestSchedule(
  requestId: number,
  values?: Partial<CustomRequestScheduleFormValues>,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const payload = values
      ? {
          opportunityTitle: values.opportunityTitle?.trim() || null,
          sessionTitle: values.sessionTitle?.trim() || null,
          startAt: values.startAt ? (localDateTimeInputToUtcIso(values.startAt) ?? values.startAt) : null,
          endAt: values.endAt ? (localDateTimeInputToUtcIso(values.endAt) ?? values.endAt) : null,
          deliveryMode: values.deliveryMode || null,
          location: values.location?.trim() || null,
          capacity: values.capacity ? Number(values.capacity) : null,
          pricingType: values.pricingType || null,
          price: values.pricingType === 'FREE' ? 0 : values.price ? Number(values.price) : null,
          currency: values.currency?.trim().toUpperCase() || null,
          eligibilityCriteria: values.eligibilityCriteria?.trim() || null,
          safetyNotes: values.safetyNotes?.trim() || null,
        }
      : {}
    const data = await authorized<CustomExposureRequest>(
      'post',
      `/industry/custom-requests/${requestId}/schedule`,
      payload,
    )
    if (
      data.status === 'SCHEDULED' &&
      (data.resultingOpportunityId == null || data.resultingSessionId == null)
    ) {
      try {
        const refreshed = await getIncomingCustomRequest(requestId)
        if (refreshed.status === 'available') {
          return { status: 'available', data: refreshed.data }
        }
      } catch {
        // Return the original confirmed response if detail refresh fails.
      }
    }
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function listAdminCustomRequests(
  filters: RequestFilterParams,
): Promise<RequestServiceResult<RequestPage<CustomExposureRequest>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    industryId: filters.industryId ? Number(filters.industryId) : undefined,
    collegeId: filters.collegeId ? Number(filters.collegeId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<RequestPage<CustomExposureRequest>>(
      'get',
      `/admin/custom-requests${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}

export async function getAdminCustomRequest(
  requestId: number,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  try {
    const data = await authorized<CustomExposureRequest>(
      'get',
      `/admin/custom-requests/${requestId}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return { status: 'unavailable', reason: PENDING_CUSTOM_REQUEST_API }
    }
    throw failure
  }
}
