import axios from 'axios'
import { authorized } from '../context/authSession'
import type {
  CertificateEligibilityRecipient,
  CertificateFilterParams,
  CertificateIssueFormValues,
  CertificatePage,
  CertificatePortalScope,
  CertificateRecord,
  CertificateServiceResult,
  CertificateSummaryMetrics,
  CertificateVerificationResult,
} from '../types/certificate'
import { api } from './api'
import { buildApiQuery, formatApiError } from './serviceHelpers'

function isMissingCertificateEndpoint(failure: unknown): boolean {
  if (!axios.isAxiosError(failure)) return false
  const status = failure.response?.status
  if (status === 501) return true
  if (status !== 404) return false
  const data = failure.response?.data as { message?: unknown; path?: unknown } | undefined
  if (typeof data?.message === 'string' && data.message.startsWith('No static resource')) {
    return true
  }
  return false
}

function normalizeCertificateRecord(record: CertificateRecord): CertificateRecord {
  return {
    ...record,
    sessionLabel: record.sessionLabel ?? record.sessionTitle ?? null,
    sessionTitle: record.sessionTitle ?? record.sessionLabel ?? null,
  }
}

function normalizeCertificatePage(
  page: CertificatePage<CertificateRecord>,
): CertificatePage<CertificateRecord> {
  return {
    ...page,
    items: page.items.map(normalizeCertificateRecord),
  }
}

export async function listStudentCertificates(
  filters: CertificateFilterParams,
): Promise<CertificateServiceResult<CertificatePage<CertificateRecord>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<CertificatePage<CertificateRecord>>('get', `/student/certificates${query}`)
    return { status: 'available', data: normalizeCertificatePage(data) }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Student certificate endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listStudentCertificateEligibility(): Promise<
  CertificateServiceResult<CertificateEligibilityRecipient[]>
> {
  try {
    const data = await authorized<CertificateEligibilityRecipient[]>(
      'get',
      '/student/certificates/eligibility',
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Student certificate eligibility endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listIndustryCertificates(
  filters: CertificateFilterParams,
): Promise<CertificateServiceResult<CertificatePage<CertificateRecord>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    sessionId: filters.sessionId ? Number(filters.sessionId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<CertificatePage<CertificateRecord>>('get', `/industry/certificates${query}`)
    return { status: 'available', data: normalizeCertificatePage(data) }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Industry certificate endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getIndustryCertificateSummary(
  opportunityId?: string,
  sessionId?: string,
): Promise<CertificateServiceResult<CertificateSummaryMetrics>> {
  const query = buildApiQuery({
    opportunityId: opportunityId ? Number(opportunityId) : undefined,
    sessionId: sessionId ? Number(sessionId) : undefined,
  })
  try {
    const data = await authorized<CertificateSummaryMetrics>(
      'get',
      `/industry/certificates/summary${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Industry certificate summary endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listEligibleCertificateRecipients(
  filters: Pick<CertificateFilterParams, 'search' | 'exposureType' | 'opportunityId' | 'sessionId' | 'page' | 'size'>,
): Promise<CertificateServiceResult<CertificatePage<CertificateEligibilityRecipient>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    sessionId: filters.sessionId ? Number(filters.sessionId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<CertificatePage<CertificateEligibilityRecipient>>(
      'get',
      `/industry/certificates/eligibility${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Industry certificate eligibility endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function listCollegeCertificates(
  filters: CertificateFilterParams,
): Promise<CertificateServiceResult<CertificatePage<CertificateRecord>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    status: filters.status,
    departmentId: filters.departmentId ? Number(filters.departmentId) : undefined,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    sessionId: filters.sessionId ? Number(filters.sessionId) : undefined,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<CertificatePage<CertificateRecord>>('get', `/college/certificates${query}`)
    return { status: 'available', data: normalizeCertificatePage(data) }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'College certificate endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getCertificateDetail(
  certificateId: number,
  portal: CertificatePortalScope = 'student',
): Promise<CertificateServiceResult<CertificateRecord>> {
  try {
    const data = await authorized<CertificateRecord>('get', `/${portal}/certificates/${certificateId}`)
    return { status: 'available', data: normalizeCertificateRecord(data) }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Certificate detail endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function issueIndustryCertificate(
  payload: CertificateIssueFormValues,
): Promise<CertificateServiceResult<CertificateRecord>> {
  try {
    const body: {
      bookingParticipantId: number
      title?: string
      notes?: string
    } = {
      bookingParticipantId: Number(payload.participantId),
    }
    if (payload.title.trim()) body.title = payload.title.trim()
    if (payload.notes.trim()) body.notes = payload.notes.trim()

    const data = await authorized<CertificateRecord>('post', '/industry/certificates', body)
    return { status: 'available', data: normalizeCertificateRecord(data) }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Certificate issuance endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function reissueIndustryCertificate(
  certificateId: number,
  options?: { title?: string; notes?: string },
): Promise<CertificateServiceResult<CertificateRecord>> {
  try {
    const body = options && (options.title?.trim() || options.notes?.trim())
      ? {
          ...(options.title?.trim() ? { title: options.title.trim() } : {}),
          ...(options.notes?.trim() ? { notes: options.notes.trim() } : {}),
        }
      : undefined
    const data = await authorized<CertificateRecord>(
      'post',
      `/industry/certificates/${certificateId}/reissue`,
      body,
    )
    return { status: 'available', data: normalizeCertificateRecord(data) }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Certificate reissue endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function revokeIndustryCertificate(
  certificateId: number,
  reason: string,
): Promise<CertificateServiceResult<CertificateRecord>> {
  try {
    const data = await authorized<CertificateRecord>(
      'post',
      `/industry/certificates/${certificateId}/revoke`,
      { reason: reason.trim() },
    )
    return { status: 'available', data: normalizeCertificateRecord(data) }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Certificate revocation endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function downloadCertificateFile(
  certificateId: number,
  portal: CertificatePortalScope = 'student',
  serialNumber?: string,
): Promise<CertificateServiceResult<{ blobUrl: string; fileName: string }>> {
  try {
    const blob = await authorized<Blob>(
      'get',
      `/${portal}/certificates/${certificateId}/download`,
      undefined,
      'blob',
    )
    if (!blob || blob.size === 0 || (blob.type && !blob.type.toLowerCase().includes('pdf'))) {
      throw new Error('Server did not return a valid PDF certificate file.')
    }
    const blobUrl = URL.createObjectURL(blob)
    const safeSerial = serialNumber ? serialNumber.replace(/[^A-Za-z0-9_-]/g, '') : String(certificateId)
    return {
      status: 'available',
      data: {
        blobUrl,
        fileName: `${safeSerial || `certificate-${certificateId}`}.pdf`,
      },
    }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Certificate PDF download endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function verifyCertificatePublic(
  referenceOrToken: string,
): Promise<CertificateServiceResult<CertificateVerificationResult>> {
  const query = buildApiQuery({ reference: referenceOrToken.trim() })
  try {
    const response = await api.get<CertificateVerificationResult>(`/public/certificates/verify${query}`)
    return { status: 'available', data: response.data }
  } catch (failure) {
    if (isMissingCertificateEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Public certificate verification endpoint is not available yet.',
      }
    }
    if (axios.isAxiosError(failure) && failure.response?.status === 429) {
      throw new Error('Too many verification requests from this connection. Please wait a minute and retry.')
    }
    throw new Error(formatApiError(failure, 'Could not verify certificate reference.'))
  }
}
