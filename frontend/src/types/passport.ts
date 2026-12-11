import type { CertificateStatus } from './certificate'
import type { ExposureType } from './opportunity'
import type { StudentOverview, StudentProfile } from './student'

export const PASSPORT_RECORD_TYPES = ['ATTENDANCE', 'PROJECT', 'ASSESSMENT', 'CERTIFICATE'] as const
export type PassportRecordType = (typeof PASSPORT_RECORD_TYPES)[number]

export type PassportSummaryMetrics = {
  totalCompletedExposures: number | null
  industriesEngaged: number | null
  verifiedExposureHours: number | null
  certificatesEarned: number | null
  projectsCompleted: number | null
  exposureTypesCovered: ExposureType[]
  verifiedSkillsCount: number | null
}

export type PassportExposureEntry = {
  id: number
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string
  completionDate: string
  attendanceSummary: string | null
  verifiedHours: number | null
  projectTitle: string | null
  projectStatus: string | null
  assessmentTitle: string | null
  assessmentResultLabel: string | null
  certificateId: number | null
  certificateSerialNumber: string | null
  certificateStatus: CertificateStatus | null
  skills: string[]
  verifiedAt: string | null
}

export type PassportSkill = {
  id: number
  name: string
  category: string | null
  exposureType: ExposureType
  verifiedByIndustry: string
  verifiedAt: string | null
}

export type PassportShareLink = {
  id: number
  verificationUrl: string
  visibilityScope: 'MINIMAL_VERIFIED' | 'FULL_PORTFOLIO'
  expiresAt: string | null
  createdAt: string
  revokedAt: string | null
  active: boolean
}

export type PassportFilterParams = {
  search: string
  exposureType: ExposureType | ''
  industryName: string
  dateFrom: string
  dateTo: string
  page: number
  size: number
}

export type ExposurePassportData = {
  profile: StudentProfile | null
  overview: StudentOverview | null
  summary: PassportSummaryMetrics
  exposures: PassportExposureEntry[]
  totalElements: number
  totalPages: number
  skills: PassportSkill[]
  shareLinks: PassportShareLink[]
  exportAvailable: boolean
  revision: number | null
  lastUpdatedAt: string | null
  historyApiAvailable: boolean
  shareApiAvailable: boolean
}

export type PassportServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

export function validatePassportDateRange(dateFrom: string, dateTo: string): string | null {
  if (!dateFrom || !dateTo) return null
  if (dateFrom > dateTo) {
    return 'Start date must be on or before end date.'
  }
  return null
}
