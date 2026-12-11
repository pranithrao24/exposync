import type { ExposureType, FieldErrors } from './opportunity'

export const CERTIFICATE_STATUSES = ['ISSUED', 'REISSUED', 'REVOKED', 'EXPIRED'] as const
export type CertificateStatus = (typeof CERTIFICATE_STATUSES)[number]

export const CERTIFICATE_SOURCES = ['GENERATED'] as const
export type CertificateSource = (typeof CERTIFICATE_SOURCES)[number]

export const CERTIFICATE_ELIGIBILITY_STATUSES = ['ELIGIBLE', 'INELIGIBLE', 'ISSUED'] as const
export type CertificateEligibilityStatus = (typeof CERTIFICATE_ELIGIBILITY_STATUSES)[number]

export type CertificateVerificationOutcome =
  | 'VALID'
  | 'INVALID'
  | 'REVOKED'
  | 'NOT_FOUND'
  | 'UNAVAILABLE'

export const MAX_CERTIFICATE_TITLE_LENGTH = 160
export const MAX_CERTIFICATE_NOTES_LENGTH = 500
export const MAX_REVOCATION_REASON_LENGTH = 500

export type CertificateRecord = {
  id: number
  serialNumber: string
  title: string
  bookingParticipantId: number
  bookingId: number
  opportunityId: number
  opportunityTitle: string
  exposureType: ExposureType
  industryId: number
  industryName: string
  studentId: number
  studentName: string
  studentEmail: string | null
  rollNumber?: string | null
  collegeId: number | null
  collegeName: string | null
  departmentId: number | null
  departmentName: string | null
  sessionId: number | null
  sessionTitle?: string | null
  sessionLabel?: string | null
  sessionStartAt?: string | null
  sessionEndAt?: string | null
  scheduledDurationMinutes?: number | null
  verifiedDurationMinutes?: number | null
  assessmentVersion?: number | null
  overallScore?: number | null
  overallPercentage?: number | null
  grade?: string | null
  skillsSummary?: string | null
  source: CertificateSource
  completionDate: string | null
  issuedAt: string
  expiresAt: string | null
  status: CertificateStatus
  revokedAt: string | null
  revocationReason: string | null
  replacesCertificateId?: number | null
  issuedByName: string | null
  notes?: string | null
  downloadAvailable: boolean
  verificationToken: string | null
  verificationUrl: string | null
  verificationQrDataUrl: string | null
  underlyingEvidenceValid?: boolean
  eligibilityCriteriaSummary: string | null
  attendanceVerified: boolean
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
  collegeId?: number | null
  collegeName: string | null
  departmentId?: number | null
  departmentName: string | null
  attendanceVerified: boolean
  attendanceFinalized: boolean
  paymentSettled: boolean
  assessmentPublished: boolean
  assessmentApproved?: boolean | null
  collegeApproved: boolean
  eligibilityStatus: CertificateEligibilityStatus
  ineligibleReason: string | null
  existingCertificateId: number | null
  existingCertificateSerial?: string | null
  existingCertificateStatus: CertificateStatus | null
}

export type CertificateSummaryMetrics = {
  totalIssued: number
  activeValid: number
  revokedCount: number
  eligiblePendingIssuance: number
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
  collegeName: string | null
  recipientLabel: string | null
  completionDate: string | null
  issuedAt: string | null
  expiresAt: string | null
  status: CertificateStatus | null
  revokedAt: string | null
  revocationReason: string | null
  underlyingEvidenceValid?: boolean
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

export type CertificatePortalScope = 'student' | 'industry' | 'college'

export function certificateSourceLabel(source: CertificateSource): string {
  return source === 'GENERATED' ? 'Digitally generated' : String(source)
}

export function certificateCriteriaDescription(exposureType: ExposureType): string {
  switch (exposureType) {
    case 'INDUSTRIAL_VISIT':
      return 'Verified attendance inside a finalized session window, settled booking payment, published evaluation, and college approval required.'
    case 'LIVE_INDUSTRY_PROJECT':
      return 'Verified attendance inside a finalized session window, settled payment, published assessment, and college approval required.'
    case 'PRACTICAL_TRAINING':
    case 'SUPERVISED_EQUIPMENT_USAGE':
      return 'Verified attendance inside a finalized session window, settled payment, published practical assessment, and college approval required.'
    case 'PROFESSIONAL_SHADOWING':
      return 'Verified attendance inside a finalized session window, settled payment, published mentor evaluation, and college approval required.'
  }
}

export function canIssueOrRevokeCertificates(roles: readonly string[]): boolean {
  return roles.includes('INDUSTRY_ADMIN')
}

export function isRecipientEligibleForCertificate(recipient: Pick<
  CertificateEligibilityRecipient,
  'attendanceVerified' | 'attendanceFinalized' | 'paymentSettled' | 'assessmentPublished' | 'collegeApproved' | 'eligibilityStatus'
>): boolean {
  return (
    recipient.eligibilityStatus === 'ELIGIBLE' &&
    recipient.attendanceVerified &&
    recipient.attendanceFinalized &&
    recipient.paymentSettled &&
    recipient.assessmentPublished &&
    recipient.collegeApproved
  )
}

export function canDownloadCertificatePdf(certificate: Pick<CertificateRecord, 'downloadAvailable'>): boolean {
  return Boolean(certificate.downloadAvailable)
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
  if (title.length > 0 && (title.length < 3 || title.length > MAX_CERTIFICATE_TITLE_LENGTH)) {
    errors.title = `Certificate title must be between 3 and ${MAX_CERTIFICATE_TITLE_LENGTH} characters.`
  }
  if (!CERTIFICATE_SOURCES.includes(values.source)) {
    errors.source = 'Choose a valid certificate source.'
  }
  if (values.notes.trim().length > MAX_CERTIFICATE_NOTES_LENGTH) {
    errors.notes = `Notes must be ${MAX_CERTIFICATE_NOTES_LENGTH} characters or fewer.`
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
