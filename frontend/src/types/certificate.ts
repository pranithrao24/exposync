import type { ExposureType, FieldErrors } from './opportunity'

export const CERTIFICATE_STATUSES = ['ISSUED', 'REISSUED', 'REVOKED', 'EXPIRED'] as const
export type CertificateStatus = (typeof CERTIFICATE_STATUSES)[number]

export const CERTIFICATE_SOURCES = ['GENERATED', 'UPLOADED'] as const
export type CertificateSource = (typeof CERTIFICATE_SOURCES)[number]

export const CERTIFICATE_ELIGIBILITY_STATUSES = ['ELIGIBLE', 'INELIGIBLE', 'ISSUED'] as const
export type CertificateEligibilityStatus = (typeof CERTIFICATE_ELIGIBILITY_STATUSES)[number]

export type CertificateVerificationOutcome =
  | 'VALID'
  | 'INVALID'
  | 'REVOKED'
  | 'NOT_FOUND'
  | 'UNAVAILABLE'

export const CERTIFICATE_FILE_ACCEPT = '.pdf,.png,.jpg,.jpeg'
export const MAX_CERTIFICATE_TITLE_LENGTH = 160
export const MAX_REVOCATION_REASON_LENGTH = 500

export type CertificateRecord = {
  id: number
  serialNumber: string
  title: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string
  studentId: number
  studentName: string
  studentEmail: string | null
  collegeId: number | null
  collegeName: string | null
  departmentId: number | null
  departmentName: string | null
  sessionId: number | null
  sessionLabel: string | null
  source: CertificateSource
  completionDate: string | null
  issuedAt: string
  expiresAt: string | null
  status: CertificateStatus
  revokedAt: string | null
  revocationReason: string | null
  issuedByName: string | null
  downloadAvailable: boolean
  verificationToken: string | null
  verificationUrl: string | null
  verificationQrDataUrl: string | null
  eligibilityCriteriaSummary: string | null
  attendanceVerified: boolean
  projectRequired: boolean
  projectCompleted: boolean | null
  assessmentRequired: boolean
  assessmentApproved: boolean | null
}

export type CertificateEligibilityRecipient = {
  participantId: number
  bookingId: number
  bookingReference: string
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  sessionId: number | null
  sessionLabel: string | null
  studentId: number
  studentName: string
  studentEmail: string | null
  collegeName: string | null
  departmentName: string | null
  attendanceVerified: boolean
  projectRequired: boolean
  projectCompleted: boolean | null
  assessmentRequired: boolean
  assessmentApproved: boolean | null
  completionStatus: string
  eligibilityStatus: CertificateEligibilityStatus
  ineligibleReason: string | null
  existingCertificateId: number | null
  existingCertificateStatus: CertificateStatus | null
}

export type CertificateFilterParams = {
  search: string
  exposureType: ExposureType | ''
  status: CertificateStatus | ''
  departmentId: string
  opportunityId: string
  sessionId: string
  page: number
  size: number
}

export type CertificateIssueFormValues = {
  opportunityId: string
  sessionId: string
  participantId: string
  source: CertificateSource
  title: string
  notes: string
}

export const DEFAULT_CERTIFICATE_ISSUE_FORM: CertificateIssueFormValues = {
  opportunityId: '',
  sessionId: '',
  participantId: '',
  source: 'GENERATED',
  title: '',
  notes: '',
}

export type CertificateVerificationResult = {
  outcome: CertificateVerificationOutcome
  serialNumber: string | null
  certificateTitle: string | null
  opportunityTitle: string | null
  exposureType: ExposureType | null
  issuingOrganization: string | null
  recipientLabel: string | null
  issuedAt: string | null
  expiresAt: string | null
  status: CertificateStatus | null
  revokedAt: string | null
  revocationReason: string | null
  message: string
}

export type CertificatePage<T> = {
  items: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export type CertificateServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

export function certificateSourceLabel(source: CertificateSource): string {
  return source === 'UPLOADED' ? 'Uploaded document' : 'Digitally generated'
}

export function certificateCriteriaDescription(exposureType: ExposureType): string {
  switch (exposureType) {
    case 'INDUSTRIAL_VISIT':
      return 'Verified attendance check-in/check-out and confirmed visit completion required.'
    case 'LIVE_INDUSTRY_PROJECT':
      return 'Verified attendance, completed project deliverables, and approved evaluation required.'
    case 'PRACTICAL_TRAINING':
    case 'SUPERVISED_EQUIPMENT_USAGE':
      return 'Verified attendance and approved practical assessment/supervisor sign-off required.'
    case 'PROFESSIONAL_SHADOWING':
      return 'Verified attendance and mentor completion confirmation required.'
  }
}

export function validateCertificateIssueForm(
  values: CertificateIssueFormValues,
): FieldErrors<CertificateIssueFormValues> {
  const errors: FieldErrors<CertificateIssueFormValues> = {}
  if (!values.opportunityId.trim()) {
    errors.opportunityId = 'Select an industrial opportunity.'
  }
  if (!values.sessionId.trim()) {
    errors.sessionId = 'Select a scheduled session.'
  }
  if (!values.participantId.trim()) {
    errors.participantId = 'Select an eligible participant.'
  }
  const title = values.title.trim()
  if (title.length < 3 || title.length > MAX_CERTIFICATE_TITLE_LENGTH) {
    errors.title = `Certificate title must be between 3 and ${MAX_CERTIFICATE_TITLE_LENGTH} characters.`
  }
  if (!CERTIFICATE_SOURCES.includes(values.source)) {
    errors.source = 'Choose a valid certificate source.'
  }
  return errors
}

export function validateRevocationReason(reason: string): string | null {
  const trimmed = reason.trim()
  if (trimmed.length < 5) {
    return 'Provide a revocation reason of at least 5 characters.'
  }
  if (trimmed.length > MAX_REVOCATION_REASON_LENGTH) {
    return `Revocation reason must be ${MAX_REVOCATION_REASON_LENGTH} characters or fewer.`
  }
  return null
}

export function validateCertificateVerificationInput(value: string): string | null {
  const trimmed = value.trim()
  if (trimmed.length < 4) {
    return 'Enter a certificate serial number or verification token (at least 4 characters).'
  }
  if (trimmed.length > 256) {
    return 'Verification reference must be 256 characters or fewer.'
  }
  return null
}
