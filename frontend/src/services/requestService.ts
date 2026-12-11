import axios from 'axios'
import { authorized } from '../context/authSession'
import type {
  CollegeDepartmentOption,
  CustomExposureRequest,
  CustomRequestFormValues,
  IndustryOption,
  ParticipationDecisionAction,
  ParticipationRequest,
  ParticipationRequestFormValues,
  RequestDecisionAction,
  RequestFilterParams,
  RequestPage,
  RequestServiceResult,
} from '../types/request'
import { buildApiQuery, isServiceUnavailableError } from './serviceHelpers'

const PENDING_CUSTOM_REQUEST_API =
  'College Custom Exposure Request backend endpoints are not available yet on origin/feature/backend. Submission and live status tracking remain disabled until Developer 1 implements them.'

/**
 * Confirmed backend API: GET /api/v1/college/departments (CollegeController.java).
 */
export async function fetchCollegeDepartmentsForRequests(): Promise<CollegeDepartmentOption[]> {
  return authorized<CollegeDepartmentOption[]>('get', '/college/departments')
}

export async function listVerifiedIndustriesForCustomRequest(): Promise<RequestServiceResult<IndustryOption[]>> {
  return {
    status: 'unavailable',
    reason:
      'A college-accessible Verified Industries lookup endpoint is not available yet. Target industry selection is disabled until Developer 1 exposes it.',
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

export async function listCollegeCustomRequests(
  filters: RequestFilterParams,
): Promise<RequestServiceResult<RequestPage<CustomExposureRequest>>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_CUSTOM_REQUEST_API,
  }
}

export async function submitCollegeCustomRequest(
  values: CustomRequestFormValues,
): Promise<RequestServiceResult<CustomExposureRequest>> {
  void values
  return {
    status: 'unavailable',
    reason: PENDING_CUSTOM_REQUEST_API,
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
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_CUSTOM_REQUEST_API,
  }
}

export async function decideCustomRequest(
  requestId: number,
  action: RequestDecisionAction,
  remarks: string,
): Promise<RequestServiceResult<void>> {
  void requestId
  void action
  void remarks
  return {
    status: 'unavailable',
    reason: 'Custom request approval actions remain disabled until Developer 1 implements the Industry Custom Request APIs.',
  }
}
