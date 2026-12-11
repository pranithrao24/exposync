import type {
  ExposurePassportData,
  PassportFilterParams,
  PassportServiceResult,
  PassportShareLink,
} from '../types/passport'
import { getStudentOverview, getStudentProfile } from './studentService'

const PENDING_PASSPORT_MESSAGE =
  'Exposure passport history, verified hours, skills and revocable sharing endpoints are pending from Developer 1. Authenticated student profile metrics are displayed where available.'

export async function getStudentExposurePassport(
  filters: PassportFilterParams,
): Promise<PassportServiceResult<ExposurePassportData>> {
  void filters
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
      summary: {
        totalCompletedExposures: overview?.completedExposures ?? null,
        industriesEngaged: null,
        verifiedExposureHours: null,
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
      exportAvailable: false,
      revision: null,
      lastUpdatedAt: null,
      historyApiAvailable: false,
      shareApiAvailable: false,
    },
  }
}

export function passportPendingReason(): string {
  return PENDING_PASSPORT_MESSAGE
}

export async function createPassportShareLink(
  visibilityScope: 'MINIMAL_VERIFIED' | 'FULL_PORTFOLIO',
): Promise<PassportServiceResult<PassportShareLink>> {
  void visibilityScope
  return {
    status: 'unavailable',
    reason: 'Passport public verification link creation is pending Developer 1 passport APIs.',
  }
}

export async function revokePassportShareLink(
  linkId: number,
): Promise<PassportServiceResult<PassportShareLink>> {
  void linkId
  return {
    status: 'unavailable',
    reason: 'Passport sharing revocation is pending Developer 1 passport APIs.',
  }
}

export async function downloadOfficialPassportPdf(): Promise<
  PassportServiceResult<{ blobUrl: string; fileName: string }>
> {
  return {
    status: 'unavailable',
    reason: 'Official passport export is pending Developer 1 passport APIs.',
  }
}
