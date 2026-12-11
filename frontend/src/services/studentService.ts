import axios from 'axios'
import { authorized } from '../context/authSession'
import { api } from './api'
import type {
  CollegeOption,
  EmergencyContact,
  SafetyConsent,
  ServiceResult,
  StudentOverview,
  StudentProfile,
} from '../types/student'

const PENDING_STUDENT_API =
  'Student backend APIs are not available yet. Live data will appear automatically once Developer 1 completes the student endpoints.'

export function verifyStudentPortalAccess() {
  return authorized<{ status: string }>('get', '/portals/student')
}

export async function fetchVerifiedColleges(signal?: AbortSignal): Promise<CollegeOption[]> {
  const { data } = await api.get<CollegeOption[]>('/auth/colleges', { signal })
  return data
}

export async function resolveCollegeName(
  organizationId: number | null,
  signal?: AbortSignal,
): Promise<string | null> {
  if (organizationId === null) return null
  const colleges = await fetchVerifiedColleges(signal)
  return colleges.find(college => college.id === organizationId)?.name ?? null
}

export async function getStudentOverview(): Promise<ServiceResult<StudentOverview>> {
  try {
    const data = await authorized<StudentOverview>('get', '/student/overview')
    return { status: 'available', data }
  } catch (failure) {
    if (axios.isAxiosError(failure) && (failure.response?.status === 403 || failure.response?.status === 404)) {
      return { status: 'unavailable', reason: PENDING_STUDENT_API }
    }
    throw failure
  }
}

export async function getStudentProfile(): Promise<ServiceResult<StudentProfile>> {
  try {
    const data = await authorized<StudentProfile>('get', '/student/profile')
    return { status: 'available', data }
  } catch (failure) {
    if (axios.isAxiosError(failure) && (failure.response?.status === 403 || failure.response?.status === 404)) {
      return { status: 'unavailable', reason: PENDING_STUDENT_API }
    }
    throw failure
  }
}

export async function updateEmergencyContact(contact: EmergencyContact): Promise<ServiceResult<EmergencyContact>> {
  void contact
  return {
    status: 'unavailable',
    reason: 'Emergency contact saving is disabled until the Student Profile API is implemented.',
  }
}

export async function submitSafetyConsent(consent: SafetyConsent): Promise<ServiceResult<SafetyConsent>> {
  void consent
  return {
    status: 'unavailable',
    reason: 'Safety consent submission is disabled until the Student Safety Consent API is implemented.',
  }
}
