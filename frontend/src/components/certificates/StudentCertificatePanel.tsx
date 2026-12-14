import { useEffect, useRef, useState } from 'react'
import { Award, CheckCircle2, RefreshCw, ShieldAlert } from 'lucide-react'
import {
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  button,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  downloadCertificateFile,
  getCertificateDetail,
  listStudentCertificateEligibility,
  listStudentCertificates,
} from '../../services/certificateService'
import { formatApiError } from '../../services/serviceHelpers'
import {
  CERTIFICATE_STATUSES,
  certificateCriteriaDescription,
  certificateSourceLabel,
} from '../../types/certificate'
import type {
  CertificateEligibilityRecipient,
  CertificateFilterParams,
  CertificatePage,
  CertificateRecord,
  CertificateServiceResult,
} from '../../types/certificate'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import CertificateDetailView from './CertificateDetailView'
import CertificateVerificationPanel from './CertificateVerificationPanel'

type StudentCertTab = 'directory' | 'eligibility' | 'verify'

const DEFAULT_FILTERS: CertificateFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  departmentId: '',
  opportunityId: '',
  sessionId: '',
  page: 0,
  size: 10,
}

function PendingNotice({ message }: { message: string }) {
  return (
    <div
      role="status"
      className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]"
    >
      <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
      <p>{message}</p>
    </div>
  )
}

function useStudentCertificatesData(filters: CertificateFilterParams, revision: number) {
  const [data, setData] = useState<{
    certificates: CertificateServiceResult<CertificatePage<CertificateRecord>>
    eligibility: CertificateServiceResult<CertificateEligibilityRecipient[]>
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listStudentCertificates(filters),
      listStudentCertificateEligibility(),
    ])
      .then(([certificates, eligibility]) => {
        if (!active) return
        setData({ certificates, eligibility })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, revision, retryCount])

  return {
    data,
    failed,
    retry: () => {
      setData(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

export default function StudentCertificatePanel({
  onOpenPassport,
}: {
  onOpenPassport?: () => void
}) {
  const [subTab, setSubTab] = useState<StudentCertTab>('directory')
  const [filters, setFilters] = useState<CertificateFilterParams>(DEFAULT_FILTERS)
  const [revision] = useState(0)
  const [selectedCertificate, setSelectedCertificate] = useState<CertificateRecord | null>(null)
  const [verifySeed, setVerifySeed] = useState('')
  const [notice, setNotice] = useState('')

  const resource = useStudentCertificatesData(filters, revision)
  const detailSeqRef = useRef(0)

  async function openDetail(certificate: CertificateRecord) {
    setSelectedCertificate(certificate)
    setNotice('')
    const seq = ++detailSeqRef.current
    try {
      const result = await getCertificateDetail(certificate.id, 'student')
      if (detailSeqRef.current !== seq) return
      if (result.status === 'available') {
        setSelectedCertificate(result.data)
      }
    } catch (failure) {
      if (detailSeqRef.current !== seq) return
      setNotice(formatApiError(failure, 'Loaded cached certificate details.'))
    }
  }

  async function handleDownload(certificate: CertificateRecord) {
    setNotice('')
    try {
      const result = await downloadCertificateFile(certificate.id, 'student', certificate.serialNumber)
      if (result.status === 'unavailable') {
        setNotice(result.reason)
        return
      }
      const anchor = document.createElement('a')
      anchor.href = result.data.blobUrl
      anchor.download = result.data.fileName
      anchor.click()
      window.setTimeout(() => URL.revokeObjectURL(result.data.blobUrl), 1000)
    } catch (failure) {
      setNotice(formatApiError(failure, 'Could not download certificate PDF.'))
    }
  }

  if (selectedCertificate) {
    const apiUnavailable = resource.data?.certificates.status !== 'available'
    return (
      <div className="space-y-4">
        {notice && <PendingNotice message={notice} />}
        <CertificateDetailView
          certificate={selectedCertificate}
          apiUnavailable={apiUnavailable}
          onBack={() => setSelectedCertificate(null)}
          onDownload={handleDownload}
          onOpenPassport={onOpenPassport}
          onVerifyReference={reference => {
            setSelectedCertificate(null)
            setVerifySeed(reference)
            setSubTab('verify')
          }}
        />
      </div>
    )
  }

  const certificatesResult = resource.data?.certificates
  const eligibilityResult = resource.data?.eligibility
  const apiUnavailable =
    certificatesResult?.status === 'unavailable' || eligibilityResult?.status === 'unavailable'

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div role="tablist" aria-label="Student certificate sections" className="flex flex-wrap gap-2">
          <button
            type="button"
            role="tab"
            aria-selected={subTab === 'directory'}
            className={subTab === 'directory' ? button : secondary}
            onClick={() => setSubTab('directory')}
          >
            My certificates
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={subTab === 'eligibility'}
            className={subTab === 'eligibility' ? button : secondary}
            onClick={() => setSubTab('eligibility')}
          >
            Completion & eligibility
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={subTab === 'verify'}
            className={subTab === 'verify' ? button : secondary}
            onClick={() => setSubTab('verify')}
          >
            Verify certificate
          </button>
        </div>

        {onOpenPassport && (
          <button type="button" className={secondary} onClick={onOpenPassport}>
            View exposure passport
          </button>
        )}
      </div>

      {notice && <PendingNotice message={notice} />}

      {resource.failed ? (
        <div role="alert" className={panel + ' flex flex-wrap items-center justify-between gap-4 p-6'}>
          <span className="text-sm text-[var(--status-error-text)]">Could not load certificate records. Please try again.</span>
          <button type="button" className={secondary + ' inline-flex items-center gap-2'} onClick={resource.retry}>
            <RefreshCw size={15} aria-hidden="true" />
            Retry
          </button>
        </div>
      ) : (
        <Loading result={resource}>
          <div className="space-y-6">
            {apiUnavailable && subTab !== 'verify' && (
              <PendingNotice
                message={
                  certificatesResult?.status === 'unavailable'
                    ? certificatesResult.reason
                    : eligibilityResult?.status === 'unavailable'
                      ? eligibilityResult.reason
                      : 'Certificate services are currently unavailable.'
                }
              />
            )}

            {subTab === 'directory' && (
              <section className={panel + ' space-y-5 p-6'}>
                <div className="flex flex-wrap items-start justify-between gap-4">
                  <div>
                    <h2 className="text-lg font-semibold text-[var(--text-primary)]">Issued exposure certificates</h2>
                    <p className="mt-1 text-sm text-[var(--text-muted)]">
                      Review verified certificates issued upon completion of eligible industrial exposure programs.
                    </p>
                  </div>
                  <span className="inline-flex items-center gap-1.5 rounded-full bg-[var(--bg-surface-secondary)] px-3 py-1 text-xs font-semibold text-[var(--text-secondary)]">
                    <Award size={14} aria-hidden="true" />
                    {certificatesResult?.status === 'available'
                      ? `${certificatesResult.data.totalElements} issued`
                      : 'Awaiting backend API'}
                  </span>
                </div>

                <Filters onSearch={search => setFilters(current => ({ ...current, search, page: 0 }))}>
                  <SelectFilter
                    label="Exposure type"
                    value={filters.exposureType}
                    onChange={value =>
                      setFilters(current => ({
                        ...current,
                        exposureType: value as CertificateFilterParams['exposureType'],
                        page: 0,
                      }))
                    }
                    options={EXPOSURE_TYPES.map(item => item.value)}
                  />
                  <SelectFilter
                    label="Certificate status"
                    value={filters.status}
                    onChange={value =>
                      setFilters(current => ({
                        ...current,
                        status: value as CertificateFilterParams['status'],
                        page: 0,
                      }))
                    }
                    options={[...CERTIFICATE_STATUSES]}
                  />
                </Filters>

                {certificatesResult?.status === 'available' ? (
                  <>
                    <Table
                      headers={[
                        'Certificate & serial',
                        'Opportunity & type',
                        'Issuing industry',
                        'Source',
                        'Completed',
                        'Issued',
                        'Status',
                        'Action',
                      ]}
                      empty="No certificates match the selected filters yet."
                    >
                      {certificatesResult.data.items.length > 0
                        ? certificatesResult.data.items.map(item => (
                          <tr key={item.id}>
                            <td className="min-w-44">
                              <p className="font-semibold text-[var(--text-primary)]">{item.title}</p>
                              <p className="font-mono text-xs text-[var(--text-muted)]">{item.serialNumber}</p>
                            </td>
                            <td>
                              <p className="font-medium text-[var(--text-primary)]">{item.opportunityTitle}</p>
                              <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(item.exposureType)}</p>
                            </td>
                            <td>{item.industryName}</td>
                            <td>{certificateSourceLabel(item.source)}</td>
                            <td>{item.completionDate ? dateTime(item.completionDate) : '—'}</td>
                            <td>{dateTime(item.issuedAt)}</td>
                            <td>
                              <Status
                                value={
                                  item.status === 'ISSUED' || item.status === 'REISSUED'
                                    ? 'VERIFIED'
                                    : item.status === 'REVOKED'
                                      ? 'REJECTED'
                                      : item.status
                                }
                              />
                            </td>
                            <td>
                                <button
                                type="button"
                                className={secondary + ' text-xs'}
                                onClick={() => void openDetail(item)}
                              >
                                Preview
                              </button>
                            </td>
                          </tr>
                        ))
                        : null}
                    </Table>
                    <Pagination
                      data={{
                        items: certificatesResult.data.items,
                        page: certificatesResult.data.page,
                        size: certificatesResult.data.size,
                        total: certificatesResult.data.totalElements,
                      }}
                      onPage={page => setFilters(current => ({ ...current, page }))}
                    />
                  </>
                ) : (
                  <div className="rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-8 text-center text-sm text-[var(--text-muted)]">
                    No issued certificates can be loaded until the student certificate directory endpoint is available.
                  </div>
                )}
              </section>
            )}

            {subTab === 'eligibility' && (
              <div className="space-y-6">
                <section className={panel + ' p-6'}>
                  <h2 className="text-lg font-semibold text-[var(--text-primary)]">Your exposure completion & eligibility</h2>
                  <p className="mt-1 text-sm text-[var(--text-muted)]">
                    Certificate issuance depends on authoritative backend completion verification. Attendance alone does not unlock certificates where projects or assessments are required.
                  </p>

                  {eligibilityResult?.status === 'available' ? (
                    <div className="mt-4">
                      <Table
                        headers={[
                          'Opportunity & booking ref',
                          'Exposure type',
                          'Attendance',
                          'Payment',
                          'Assessment & college',
                          'Eligibility',
                        ]}
                        empty="No completed or in-progress bookings evaluated for certification yet."
                      >
                        {eligibilityResult.data.length > 0
                          ? eligibilityResult.data.map(item => (
                            <tr key={item.participantId}>
                              <td>
                                <p className="font-semibold text-[var(--text-primary)]">{item.opportunityTitle}</p>
                                <p className="font-mono text-xs text-[var(--text-muted)]">{item.bookingReference}</p>
                              </td>
                              <td>{exposureTypeLabel(item.exposureType)}</td>
                              <td>
                                {item.attendanceVerified && item.attendanceFinalized
                                  ? 'Verified & finalized'
                                  : item.attendanceVerified
                                    ? 'Verified (window open)'
                                    : 'Pending'}
                              </td>
                              <td>{item.paymentSettled ? 'Settled' : 'Pending'}</td>
                              <td>
                                {item.assessmentPublished && item.collegeApproved
                                  ? 'Published & approved'
                                  : item.assessmentPublished
                                    ? 'Awaiting college approval'
                                    : 'Pending'}
                              </td>
                              <td>
                                <Status
                                  value={
                                    item.eligibilityStatus === 'ISSUED' || item.eligibilityStatus === 'ELIGIBLE'
                                      ? 'VERIFIED'
                                      : 'PENDING'
                                  }
                                />
                                {item.ineligibleReason && (
                                  <p className="mt-1 text-xs text-[var(--text-muted)]">{item.ineligibleReason}</p>
                                )}
                              </td>
                            </tr>
                          ))
                          : null}
                      </Table>
                    </div>
                  ) : (
                    <div className="mt-4 rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-6 text-sm text-[var(--text-muted)]">
                      Individual eligibility tracking will populate once Developer 1 publishes exposure completion & certificate eligibility records.
                    </div>
                  )}
                </section>

                <section className={panel + ' p-6'}>
                  <h3 className="flex items-center gap-2 text-base font-semibold text-[var(--text-primary)]">
                    <CheckCircle2 size={17} className="text-[var(--accent-primary)]" aria-hidden="true" />
                    Certification criteria by exposure category
                  </h3>
                  <dl className="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
                    {EXPOSURE_TYPES.map(item => (
                      <div key={item.value} className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm">
                        <dt className="font-semibold text-[var(--text-primary)]">{item.label}</dt>
                        <dd className="mt-1 text-xs text-[var(--text-muted)]">{certificateCriteriaDescription(item.value)}</dd>
                      </div>
                    ))}
                  </dl>
                </section>
              </div>
            )}

            {subTab === 'verify' && <CertificateVerificationPanel initialReference={verifySeed} embedded />}
          </div>
        </Loading>
      )}
    </div>
  )
}
