import axios from 'axios'
import { authorized } from '../context/authSession'
import { api } from './api'
import { isCollectionEndpointUnavailable } from './serviceHelpers'
import type {
  CollegeOption,
  EmergencyContact,
  SafetyConsent,
  ServiceResult,
  StudentOverview,
  StudentProfile,
} from '../types/student'
import { normalizeContactField } from '../types/student'

const PENDING_STUDENT_API =
  'Student profile data is currently unavailable. Please try again later.'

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

export async function updateEmergencyContact(
  contact: EmergencyContact,
): Promise<ServiceResult<EmergencyContact>> {
  try {
    const data = await authorized<EmergencyContact>('put', '/student/emergency-contact', {
      contactName: normalizeContactField(contact.contactName),
      relationship: normalizeContactField(contact.relationship),
      phone: normalizeContactField(contact.phone),
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return {
        status: 'unavailable',
        reason: 'Emergency contact saving is not yet available on the connected backend.',
      }
    }
    throw failure
  }
}

export async function submitSafetyConsent(
  consent: { policyVersion: string; accepted: boolean },
  method: 'post' | 'put' = 'post',
): Promise<ServiceResult<SafetyConsent>> {
  try {
    const data = await authorized<SafetyConsent>(method, '/student/safety-consent', {
      policyVersion: consent.policyVersion.trim(),
      accepted: consent.accepted,
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return {
        status: 'unavailable',
        reason: 'Safety consent submission is not yet available on the connected backend.',
      }
    }
    throw failure
  }
}
