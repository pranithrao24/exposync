import { authorized } from '../context/authSession'
import type {
  CollegeDepartmentOption,
  CustomExposureRequest,
  CustomRequestFormValues,
  IndustryOption,
  ParticipationRequest,
  ParticipationRequestFormValues,
  RequestDecisionAction,
  RequestFilterParams,
  RequestPage,
  RequestServiceResult,
} from '../types/request'

const PENDING_PARTICIPATION_API =
  'Participation Request backend endpoints are not available yet on origin/feature/backend. Submission, withdrawal and live status history are disabled until Developer 1 implements them.'

const PENDING_CUSTOM_REQUEST_API =
  'College Custom Exposure Request backend endpoints are not available yet on origin/feature/backend. Submission and live status tracking are disabled until Developer 1 implements them.'

/**
 * Confirmed backend API: GET /api/v1/college/departments (CollegeController.java).
 * Accessible to COLLEGE_ADMIN and FACULTY_COORDINATOR.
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

export async function listStudentParticipationRequests(
  filters: RequestFilterParams,
): Promise<RequestServiceResult<RequestPage<ParticipationRequest>>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_PARTICIPATION_API,
  }
}

export async function submitStudentParticipationRequest(
  values: ParticipationRequestFormValues,
): Promise<RequestServiceResult<ParticipationRequest>> {
  void values
  return {
    status: 'unavailable',
    reason: PENDING_PARTICIPATION_API,
  }
}

export async function withdrawStudentParticipationRequest(
  requestId: number,
): Promise<RequestServiceResult<void>> {
  void requestId
  return {
    status: 'unavailable',
    reason: 'Withdrawing participation requests is disabled until the Participation Request API is available.',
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

export async function listIncomingParticipationRequests(
  portal: 'college' | 'industry',
  filters: RequestFilterParams,
): Promise<RequestServiceResult<RequestPage<ParticipationRequest>>> {
  void portal
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_PARTICIPATION_API,
  }
}

export async function decideParticipationRequest(
  portal: 'college' | 'industry',
  requestId: number,
  action: RequestDecisionAction,
  remarks: string,
): Promise<RequestServiceResult<void>> {
  void portal
  void requestId
  void action
  void remarks
  return {
    status: 'unavailable',
    reason: 'Participation request review actions are disabled until Developer 1 implements the review APIs.',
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
    reason: 'Custom request approval actions are disabled until Developer 1 implements the Industry Custom Request APIs.',
  }
}
