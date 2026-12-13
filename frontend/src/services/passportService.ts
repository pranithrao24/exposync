import axios from 'axios'
import { authorized } from '../context/authSession'
import type { ExposureType } from '../types/opportunity'
import type {
  BackendPassportExposureEntry,
  CollegeCredentialOverviewResponse,
  CollegeCredentialSummary,
  CreatePassportShareRequest,
  ExposurePassportData,
  PassportExposureEntry,
  PassportFilterParams,
  PassportPage,
  PassportServiceResult,
  PassportShareCreatedResponse,
  PassportShareSummary,
  PassportStudentIdentity,
  PublicPassportResponse,
  StudentPassportResponse,
} from '../types/passport'
import { api } from './api'
import {
  buildApiQuery,
  isCollectionEndpointUnavailable,
  isResourceEndpointUnavailable,
  triggerBlobDownload,
} from './serviceHelpers'
import { getStudentOverview, getStudentProfile } from './studentService'

function isMissingPassportEndpoint(failure: unknown): boolean {
  if (!axios.isAxiosError(failure)) return false
  const status = failure.response?.status
  if (status === 501) return true
  if (status !== 404) return false
  const data = failure.response?.data as { message?: unknown } | undefined
  if (typeof data?.message === 'string' && data.message.startsWith('No static resource')) {
    return true
  }
  return false
}

export function mapPassportExposureEntry(entry: BackendPassportExposureEntry): PassportExposureEntry {
  const verifiedHours =
    entry.verifiedDurationMinutes !== null && entry.verifiedDurationMinutes !== undefined
      ? Number((entry.verifiedDurationMinutes / 60).toFixed(2))
      : null
  const assessmentParts: string[] = []
  if (entry.grade) assessmentParts.push(entry.grade)
  if (entry.overallScore !== null && entry.overallScore !== undefined) {
    assessmentParts.push(`Score ${entry.overallScore}`)
  }
  if (entry.overallPercentage !== null && entry.overallPercentage !== undefined) {
    assessmentParts.push(`${entry.overallPercentage}%`)
  }

  return {
    id: entry.bookingParticipantId,
    opportunityId: entry.opportunityId,
    opportunityTitle: entry.opportunityTitle,
    exposureType: entry.exposureType,
    industryId: entry.industryId,
    industryName: entry.industryName,
    completionDate: entry.verifiedAt ?? entry.sessionEndAt,
    attendanceSummary: `${entry.attendanceStatus} (${entry.attendanceWindowStatus})`,
    verifiedHours,
    projectTitle: entry.sessionTitle,
    projectStatus: entry.bookingReference,
    assessmentTitle: `Assessment v${entry.assessmentVersion}`,
    assessmentResultLabel: assessmentParts.length > 0 ? assessmentParts.join(' · ') : null,
    certificateId: entry.certificateId,
    certificateSerialNumber: entry.certificateSerialNumber,
    certificateStatus: entry.certificateStatus,
    skills: entry.skills.map(skill => `${skill.skillName} (${skill.rating}/5)`),
    verifiedAt: entry.verifiedAt,
    studentName: entry.studentName,
    rollNumber: entry.rollNumber,
    departmentName: entry.departmentName,
  }
}

export async function getStudentExposurePassport(
  filters: PassportFilterParams,
): Promise<PassportServiceResult<ExposurePassportData>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    industryName: filters.industryName.trim(),
    dateFrom: filters.dateFrom,
    dateTo: filters.dateTo,
    page: filters.page,
    size: filters.size,
  })

  try {
    const [response, sharesResult] = await Promise.all([
      authorized<StudentPassportResponse>('get', `/student/passport${query}`),
      listPassportShareLinks().catch(() => ({
        status: 'unavailable' as const,
        reason: 'Sharing unavailable',
      })),
    ])
    const coveredTypes = Object.entries(response.summary.exposureTypeBreakdown ?? {})
      .filter(([, count]) => typeof count === 'number' && count > 0)
      .map(([type]) => type as ExposureType)
    const shareAvailable = sharesResult.status === 'available'

    return {
      status: 'available',
      data: {
        profile: null,
        overview: null,
        studentIdentity: response.student,
        summary: {
          totalCompletedExposures: response.summary.totalVerifiedExposures,
          industriesEngaged: response.summary.industriesEngaged,
          verifiedExposureHours: response.summary.totalVerifiedHours,
          scheduledExposureHours: response.summary.totalScheduledHours,
          certificatesEarned: response.summary.issuedValidCertificatesCount,
          projectsCompleted: null,
          exposureTypesCovered: coveredTypes,
          verifiedSkillsCount: response.summary.verifiedSkillsCount,
        },
        exposures: response.exposures.items.map(mapPassportExposureEntry),
        totalElements: response.exposures.totalElements,
        totalPages: response.exposures.totalPages,
        skills: response.skills.map(skill => ({
          id: skill.skillId,
          name: skill.skillName,
          category: skill.category,
          exposureType: skill.exposureType,
          verifiedByIndustry: skill.industryName,
          verifiedAt: skill.verifiedAt,
          rating: skill.rating,
        })),
        shareLinks: shareAvailable ? sharesResult.data : [],
        publicRecipientNameConsent: response.student.publicRecipientNameConsent,
        exportAvailable: shareAvailable,
        revision: null,
        lastUpdatedAt: response.lastUpdatedAt,
        historyApiAvailable: true,
        shareApiAvailable: shareAvailable,
      },
    }
  } catch (failure) {
    if (!isMissingPassportEndpoint(failure)) {
      throw failure
    }
  }

  const [profileResult, overviewResult] = await Promise.all([
    getStudentProfile(),
    getStudentOverview(),
  ])

  const profile = profileResult.status === 'available' ? profileResult.data : null
  const overview = overviewResult.status === 'available' ? overviewResult.data : null

  return {
    status: 'available',
    data: {
      profile,
      overview,
      studentIdentity: null,
      summary: {
        totalCompletedExposures: overview?.completedExposures ?? null,
        industriesEngaged: null,
        verifiedExposureHours: null,
        scheduledExposureHours: null,
        certificatesEarned: overview?.certificatesEarned ?? null,
        projectsCompleted: null,
        exposureTypesCovered: [],
        verifiedSkillsCount: null,
      },
      exposures: [],
      totalElements: 0,
      totalPages: 0,
      skills: [],
      shareLinks: [],
      publicRecipientNameConsent: null,
      exportAvailable: false,
      revision: null,
      lastUpdatedAt: null,
      historyApiAvailable: false,
      shareApiAvailable: false,
    },
  }
}

export async function listStudentPassportExposures(
  filters: PassportFilterParams,
): Promise<PassportServiceResult<PassportPage<PassportExposureEntry>>> {
  const query = buildApiQuery({
    search: filters.search.trim(),
    exposureType: filters.exposureType,
    industryName: filters.industryName.trim(),
    dateFrom: filters.dateFrom,
    dateTo: filters.dateTo,
    page: filters.page,
    size: filters.size,
  })
  try {
    const data = await authorized<PassportPage<BackendPassportExposureEntry>>(
      'get',
      `/student/passport/exposures${query}`,
    )
    return {
      status: 'available',
      data: {
        ...data,
        items: data.items.map(mapPassportExposureEntry),
      },
    }
  } catch (failure) {
    if (isMissingPassportEndpoint(failure)) {
      return { status: 'unavailable', reason: 'Student passport exposure ledger endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function updateStudentPassportPreferences(
  publicRecipientNameConsent: boolean,
): Promise<PassportServiceResult<PassportStudentIdentity>> {
  try {
    const data = await authorized<PassportStudentIdentity>(
      'put',
      '/student/passport/preferences',
      { publicRecipientNameConsent },
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingPassportEndpoint(failure)) {
      return {
        status: 'unavailable',
        reason: 'Passport public verification privacy preference endpoint is not available yet.',
      }
    }
    throw failure
  }
}

export async function listCollegeCredentialExposures(filters: {
  search?: string
  exposureType?: ExposureType | ''
  departmentId?: string
  opportunityId?: string
  sessionId?: string
  page?: number
  size?: number
}): Promise<PassportServiceResult<CollegeCredentialOverviewResponse>> {
  const query = buildApiQuery({
    search: filters.search?.trim(),
    exposureType: filters.exposureType,
    departmentId: filters.departmentId ? Number(filters.departmentId) : undefined,
    opportunityId: filters.opportunityId ? Number(filters.opportunityId) : undefined,
    sessionId: filters.sessionId ? Number(filters.sessionId) : undefined,
    page: filters.page ?? 0,
    size: filters.size ?? 10,
  })
  try {
    const data = await authorized<CollegeCredentialOverviewResponse>(
      'get',
      `/college/credentials/exposures${query}`,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingPassportEndpoint(failure)) {
      return { status: 'unavailable', reason: 'College credential exposures endpoint is not available yet.' }
    }
    throw failure
  }
}

export async function getCollegeCredentialSummary(): Promise<
  PassportServiceResult<CollegeCredentialSummary>
> {
  try {
    const data = await authorized<CollegeCredentialSummary>('get', '/college/credentials/summary')
    return { status: 'available', data }
  } catch (failure) {
    if (isMissingPassportEndpoint(failure)) {
      return { status: 'unavailable', reason: 'College credential summary endpoint is not available yet.' }
    }
    throw failure
  }
}

export function passportPendingReason(): string {
  return 'Exposure passport ledger APIs are currently unavailable. Authenticated student profile metrics are displayed where available.'
}

export async function listPassportShareLinks(): Promise<
  PassportServiceResult<PassportShareSummary[]>
> {
  try {
    const data = await authorized<PassportShareSummary[]>('get', '/student/passport/shares')
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return {
        status: 'unavailable',
        reason: 'Passport share link management is not yet available on the connected backend.',
      }
    }
    throw failure
  }
}

export async function createPassportShareLink(
  input: CreatePassportShareRequest,
): Promise<PassportServiceResult<PassportShareCreatedResponse>> {
  try {
    const data = await authorized<PassportShareCreatedResponse>('post', '/student/passport/shares', {
      visibilityScope: input.visibilityScope,
      label: input.label?.trim() || null,
      expiresAt: input.expiresAt || null,
    })
    return { status: 'available', data }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return {
        status: 'unavailable',
        reason: 'Passport share link creation is not yet available on the connected backend.',
      }
    }
    throw failure
  }
}

export async function revokePassportShareLink(
  shareId: number,
  reason?: string,
): Promise<PassportServiceResult<PassportShareSummary>> {
  try {
    const body = reason?.trim() ? { reason: reason.trim() } : undefined
    const data = await authorized<PassportShareSummary>(
      'post',
      `/student/passport/shares/${shareId}/revoke`,
      body,
    )
    return { status: 'available', data }
  } catch (failure) {
    if (isResourceEndpointUnavailable(failure)) {
      return {
        status: 'unavailable',
        reason: 'Passport share link revocation is not yet available on the connected backend.',
      }
    }
    throw failure
  }
}

export async function downloadOfficialPassportPdf(): Promise<
  PassportServiceResult<{ fileName: string }>
> {
  try {
    const blob = await authorized<Blob>('get', '/student/passport/export/pdf', undefined, 'blob')
    const fileName = 'exposync-exposure-passport.pdf'
    triggerBlobDownload(blob, fileName)
    return { status: 'available', data: { fileName } }
  } catch (failure) {
    if (isCollectionEndpointUnavailable(failure)) {
      return {
        status: 'unavailable',
        reason: 'Official backend passport PDF export is not yet available on the connected backend.',
      }
    }
    throw failure
  }
}

export async function fetchPublicSharedPassport(
  token: string,
  signal?: AbortSignal,
): Promise<PublicPassportResponse> {
  const response = await api.get<PublicPassportResponse>('/public/passport', {
    params: { token },
    signal,
  })
  return response.data
}

export async function downloadPublicSharedPassportPdf(token: string): Promise<void> {
  const response = await api.get<Blob>('/public/passport/pdf', {
    params: { token },
    responseType: 'blob',
  })
  triggerBlobDownload(response.data, 'exposync-shared-exposure-passport.pdf')
}
