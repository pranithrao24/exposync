import type { CertificateStatus } from './certificate'
import type { ExposureType } from './opportunity'
import type { StudentOverview, StudentProfile } from './student'

export const PASSPORT_RECORD_TYPES = ['ATTENDANCE', 'PROJECT', 'ASSESSMENT', 'CERTIFICATE'] as const
export type PassportRecordType = (typeof PASSPORT_RECORD_TYPES)[number]

export type PassportStudentIdentity = {
  studentUserId: number
  studentName: string
  studentEmail: string | null
  collegeId: number | null
  collegeName: string | null
  departmentId: number | null
  departmentName: string | null
  rollNumber: string | null
  publicRecipientNameConsent: boolean
}

export type BackendPassportSummaryMetrics = {
  totalVerifiedExposures: number
  industriesEngaged: number
  totalVerifiedMinutes: number
  totalVerifiedHours: number
  totalScheduledMinutes: number
  totalScheduledHours: number
  verifiedSkillsCount: number
  issuedValidCertificatesCount: number
  exposureTypeBreakdown: Partial<Record<ExposureType, number>>
}

export type BackendPassportSkillItem = {
  skillId: number
  skillCode: string
  skillName: string
  category: string | null
  rating: number
  comment: string | null
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryName: string
  verifiedAt: string | null
}

export type BackendPassportExposureEntry = {
  bookingParticipantId: number
  bookingId: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  sessionId: number
  sessionTitle: string
  sessionStartAt: string
  sessionEndAt: string
  industryId: number
  industryName: string
  collegeId: number
  collegeName: string
  departmentId: number | null
  departmentName: string | null
  studentName: string
  rollNumber: string | null
  bookingStatus: string
  paymentStatus: string
  attendanceStatus: string
  attendanceWindowStatus: string
  scheduledDurationMinutes: number
  verifiedDurationMinutes: number | null
  assessmentId: number
  assessmentVersion: number
  overallScore: number | null
  overallPercentage: number | null
  grade: string | null
  mentorFeedback: string | null
  skills: BackendPassportSkillItem[]
  certificateId: number | null
  certificateSerialNumber: string | null
  certificateStatus: CertificateStatus | null
  credentialEligible: boolean
  verifiedAt: string | null
}

export type PassportPage<T> = {
  items: T[]
  totalElements: number
  page: number
  size: number
  totalPages: number
}

export type StudentPassportResponse = {
  student: PassportStudentIdentity
  summary: BackendPassportSummaryMetrics
  exposures: PassportPage<BackendPassportExposureEntry>
  skills: BackendPassportSkillItem[]
  lastUpdatedAt: string | null
}

export type CollegeCredentialSummary = {
  verifiedExposuresCount: number
  uniqueStudentsCount: number
  issuedValidCertificatesCount: number
  revokedCertificatesCount: number
}

export type CollegeCredentialOverviewResponse = {
  summary: CollegeCredentialSummary
  exposures: PassportPage<BackendPassportExposureEntry>
}

export type PassportSummaryMetrics = {
  totalCompletedExposures: number | null
  industriesEngaged: number | null
  verifiedExposureHours: number | null
  scheduledExposureHours?: number | null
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
  studentName?: string
  rollNumber?: string | null
  departmentName?: string | null
}

export type PassportSkill = {
  id: number
  name: string
  category: string | null
  exposureType: ExposureType
  verifiedByIndustry: string
  verifiedAt: string | null
  rating?: number | null
}

export type PassportShareScope = 'MINIMAL_VERIFIED' | 'FULL_PORTFOLIO'
export type PassportShareStatus = 'ACTIVE' | 'EXPIRED' | 'REVOKED'

export type CreatePassportShareRequest = {
  visibilityScope: PassportShareScope
  label: string | null
  expiresAt: string | null
}

export type PassportShareCreatedResponse = {
  id: number
  shareToken: string
  verificationUrl: string
  maskedToken: string
  visibilityScope: PassportShareScope
  label: string | null
  status: PassportShareStatus
  active: boolean
  expiresAt: string | null
  createdAt: string
  revokedAt: string | null
}

export type PassportShareSummary = {
  id: number
  maskedToken: string
  visibilityScope: PassportShareScope
  label: string | null
  status: PassportShareStatus
  active: boolean
  expiresAt: string | null
  createdAt: string
  revokedAt: string | null
  revocationReason: string | null
  lastAccessedAt: string | null
  accessCount: number
}

export type PassportShareLink = PassportShareSummary

export type PublicPassportIdentity = {
  studentDisplayName: string
  publicNameDisclosed: boolean
  collegeName: string
  departmentName: string | null
}

export type PublicPassportSkillItem = {
  skillName: string
  category: string | null
  exposureType: ExposureType
  industryName: string
  rating: number | null
  verifiedAt: string
}

export type PublicPassportExposureItem = {
  opportunityTitle: string
  exposureType: ExposureType
  industryName: string
  sessionTitle: string
  sessionStartAt: string
  sessionEndAt: string
  scheduledDurationMinutes: number
  verifiedDurationMinutes: number | null
  grade: string | null
  overallScore: number | null
  overallPercentage: number | null
  certificateSerialNumber: string | null
  certificateStatus: CertificateStatus | null
  certificateVerificationUrl: string | null
  verifiedAt: string
  skills: PublicPassportSkillItem[]
}

export type PublicPassportResponse = {
  visibilityScope: PassportShareScope
  expiresAt: string | null
  generatedAt: string
  student: PublicPassportIdentity
  summary: BackendPassportSummaryMetrics
  exposures: PublicPassportExposureItem[]
  skills: PublicPassportSkillItem[]
  lastUpdatedAt: string | null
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
  studentIdentity: PassportStudentIdentity | null
  summary: PassportSummaryMetrics
  exposures: PassportExposureEntry[]
  totalElements: number
  totalPages: number
  skills: PassportSkill[]
  shareLinks: PassportShareLink[]
  publicRecipientNameConsent: boolean | null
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

function hasControlChars(value: string): boolean {
  for (let i = 0; i < value.length; i += 1) {
    const code = value.charCodeAt(i)
    if (code < 32 || code === 127) return true
  }
  return false
}

export function validatePassportShareInput(label: string, expiresAtLocal: string): string | null {
  if (hasControlChars(label)) {
    return 'Share label contains unsupported characters.'
  }
  if (label.trim().length > 120) {
    return 'Share label must be 120 characters or fewer.'
  }
  if (expiresAtLocal.trim()) {
    const parsed = new Date(expiresAtLocal)
    if (Number.isNaN(parsed.getTime()) || parsed.getTime() <= Date.now()) {
      return 'Expiration date and time must be in the future.'
    }
  }
  return null
}
