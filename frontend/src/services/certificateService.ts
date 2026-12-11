import type {
  CertificateEligibilityRecipient,
  CertificateFilterParams,
  CertificateIssueFormValues,
  CertificatePage,
  CertificateRecord,
  CertificateServiceResult,
  CertificateVerificationResult,
} from '../types/certificate'

const PENDING_STUDENT_CERTIFICATES =
  'Student certificate endpoints are not implemented on the backend yet. Certificate issuance, verification and downloads will enable automatically once Developer 1 completes the certificate module.'

const PENDING_INDUSTRY_CERTIFICATES =
  'Industry certificate management endpoints are not implemented on the backend yet. Eligible recipient tracking, certificate issuance, reissue and revocation remain disabled until Developer 1 completes the certificate module.'

const PENDING_COLLEGE_CERTIFICATES =
  'College certificate monitoring endpoints are not implemented on the backend yet. Student certificate tracking remains read-only and disabled until Developer 1 completes the certificate module.'

const PENDING_CERTIFICATE_VERIFICATION =
  'Public certificate verification endpoint is not implemented on the backend yet. Locally scanned or entered serial numbers cannot be confirmed until Developer 1 publishes the verification API.'

export async function listStudentCertificates(
  filters: CertificateFilterParams,
): Promise<CertificateServiceResult<CertificatePage<CertificateRecord>>> {
  void filters
  return { status: 'unavailable', reason: PENDING_STUDENT_CERTIFICATES }
}

export async function listStudentCertificateEligibility(): Promise<
  CertificateServiceResult<CertificateEligibilityRecipient[]>
> {
  return { status: 'unavailable', reason: PENDING_STUDENT_CERTIFICATES }
}

export async function listIndustryCertificates(
  filters: CertificateFilterParams,
): Promise<CertificateServiceResult<CertificatePage<CertificateRecord>>> {
  void filters
  return { status: 'unavailable', reason: PENDING_INDUSTRY_CERTIFICATES }
}

export async function listEligibleCertificateRecipients(
  filters: Pick<CertificateFilterParams, 'search' | 'opportunityId' | 'sessionId' | 'page' | 'size'>,
): Promise<CertificateServiceResult<CertificatePage<CertificateEligibilityRecipient>>> {
  void filters
  return { status: 'unavailable', reason: PENDING_INDUSTRY_CERTIFICATES }
}

export async function listCollegeCertificates(
  filters: CertificateFilterParams,
): Promise<CertificateServiceResult<CertificatePage<CertificateRecord>>> {
  void filters
  return { status: 'unavailable', reason: PENDING_COLLEGE_CERTIFICATES }
}

export async function getCertificateDetail(
  certificateId: number,
): Promise<CertificateServiceResult<CertificateRecord>> {
  void certificateId
  return { status: 'unavailable', reason: PENDING_STUDENT_CERTIFICATES }
}

export async function issueIndustryCertificate(
  payload: CertificateIssueFormValues,
): Promise<CertificateServiceResult<CertificateRecord>> {
  void payload
  return { status: 'unavailable', reason: PENDING_INDUSTRY_CERTIFICATES }
}

export async function reissueIndustryCertificate(
  certificateId: number,
): Promise<CertificateServiceResult<CertificateRecord>> {
  void certificateId
  return { status: 'unavailable', reason: PENDING_INDUSTRY_CERTIFICATES }
}

export async function revokeIndustryCertificate(
  certificateId: number,
  reason: string,
): Promise<CertificateServiceResult<CertificateRecord>> {
  void certificateId
  void reason
  return { status: 'unavailable', reason: PENDING_INDUSTRY_CERTIFICATES }
}

export async function downloadCertificateFile(
  certificateId: number,
): Promise<CertificateServiceResult<{ blobUrl: string; fileName: string }>> {
  void certificateId
  return { status: 'unavailable', reason: PENDING_STUDENT_CERTIFICATES }
}

export async function verifyCertificatePublic(
  referenceOrToken: string,
): Promise<CertificateServiceResult<CertificateVerificationResult>> {
  void referenceOrToken
  return { status: 'unavailable', reason: PENDING_CERTIFICATE_VERIFICATION }
}
