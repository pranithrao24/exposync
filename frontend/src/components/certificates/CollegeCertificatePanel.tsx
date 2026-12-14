import { useEffect, useRef, useState } from 'react'
import { Award, RefreshCw, ShieldAlert } from 'lucide-react'
import {
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  button,
  field,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  downloadCertificateFile,
  getCertificateDetail,
  listCollegeCertificates,
} from '../../services/certificateService'
import {
  getCollegeCredentialSummary,
  listCollegeCredentialExposures,
} from '../../services/passportService'
import { fetchCollegeDepartmentsForRequests } from '../../services/requestService'
import { formatApiError } from '../../services/serviceHelpers'
import { CERTIFICATE_STATUSES } from '../../types/certificate'
import type {
  CertificateFilterParams,
  CertificatePage,
  CertificateRecord,
  CertificateServiceResult,
} from '../../types/certificate'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type {
  CollegeCredentialOverviewResponse,
  CollegeCredentialSummary,
  PassportServiceResult,
} from '../../types/passport'
import type { CollegeDepartmentOption } from '../../types/request'
import CertificateDetailView from './CertificateDetailView'
import CertificateVerificationPanel from './CertificateVerificationPanel'

type CollegeCertTab = 'directory' | 'exposures' | 'verify'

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

function useCollegeCertificatesData(
  filters: CertificateFilterParams,
  collegeAdmin: boolean,
  revision: number,
) {
  const [data, setData] = useState<{
    certificates: CertificateServiceResult<CertificatePage<CertificateRecord>>
    exposures: PassportServiceResult<CollegeCredentialOverviewResponse>
    summary: PassportServiceResult<CollegeCredentialSummary>
    departments: CollegeDepartmentOption[]
    departmentsError: boolean
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listCollegeCertificates(filters),
      listCollegeCredentialExposures({
        search: filters.search,
        exposureType: filters.exposureType,
        departmentId: filters.departmentId,
        opportunityId: filters.opportunityId,
        sessionId: filters.sessionId,
        page: filters.page,
        size: filters.size,
      }),
      getCollegeCredentialSummary(),
      collegeAdmin
        ? fetchCollegeDepartmentsForRequests()
          .then(items => ({ items, error: false }))
          .catch(() => ({ items: [] as CollegeDepartmentOption[], error: true }))
        : Promise.resolve({ items: [] as CollegeDepartmentOption[], error: false }),
    ])
      .then(([certificates, exposures, summary, departments]) => {
        if (!active) return
        setData({
          certificates,
          exposures,
          summary,
          departments: departments.items,
          departmentsError: departments.error,
        })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, collegeAdmin, revision, retryCount])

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

export default function CollegeCertificatePanel({ collegeAdmin }: { collegeAdmin: boolean }) {
  const [subTab, setSubTab] = useState<CollegeCertTab>('directory')
  const [filters, setFilters] = useState<CertificateFilterParams>(DEFAULT_FILTERS)
  const [revision] = useState(0)
  const [selectedCertificate, setSelectedCertificate] = useState<CertificateRecord | null>(null)
  const [verifySeed, setVerifySeed] = useState('')
  const [notice, setNotice] = useState('')

  const resource = useCollegeCertificatesData(filters, collegeAdmin, revision)
  const detailSeqRef = useRef(0)

  async function openDetail(certificate: CertificateRecord) {
    setSelectedCertificate(certificate)
    setNotice('')
    const seq = ++detailSeqRef.current
    try {
      const result = await getCertificateDetail(certificate.id, 'college')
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
      const result = await downloadCertificateFile(certificate.id, 'college', certificate.serialNumber)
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

  const certResult = resource.data?.certificates
  const apiUnavailable = certResult?.status !== 'available'

  if (selectedCertificate) {
    return (
      <div className="space-y-4">
        {notice && <PendingNotice message={notice} />}
        <CertificateDetailView
          certificate={selectedCertificate}
          apiUnavailable={apiUnavailable}
          canReissue={false}
          canRevoke={false}
          onBack={() => setSelectedCertificate(null)}
          onDownload={handleDownload}
          onVerifyReference={reference => {
            setSelectedCertificate(null)
            setVerifySeed(reference)
            setSubTab('verify')
          }}
        />
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div role="tablist" aria-label="College certificate views" className="flex flex-wrap gap-2">
        <button
          type="button"
          role="tab"
          aria-selected={subTab === 'directory'}
          className={subTab === 'directory' ? button : secondary}
          onClick={() => setSubTab('directory')}
        >
          Student certificates
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={subTab === 'exposures'}
          className={subTab === 'exposures' ? button : secondary}
          onClick={() => setSubTab('exposures')}
        >
          Verified exposures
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

      <div role="status" className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-primary)]">
        College Administrators and Faculty Coordinators have read-only monitoring access. Certificates can only be issued or revoked by authorized Industry Administrators.
      </div>

      {notice && <PendingNotice message={notice} />}

      {resource.failed ? (
        <div role="alert" className={panel + ' flex flex-wrap items-center justify-between gap-4 p-6'}>
          <span className="text-sm text-[var(--status-error-text)]">Failed to load college certificate monitoring data.</span>
          <button type="button" className={secondary + ' inline-flex items-center gap-2'} onClick={resource.retry}>
            <RefreshCw size={15} aria-hidden="true" />
            Retry
          </button>
        </div>
      ) : (
        <Loading result={resource}>
          <div className="space-y-6">
            {resource.data?.summary.status === 'available' && (
              <dl className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
                <div className={panel + ' p-4'}>
                  <dt className="text-xs font-medium text-[var(--text-muted)]">Verified exposures</dt>
                  <dd className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{resource.data.summary.data.verifiedExposuresCount}</dd>
                </div>
                <div className={panel + ' p-4'}>
                  <dt className="text-xs font-medium text-[var(--text-muted)]">Unique students</dt>
                  <dd className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{resource.data.summary.data.uniqueStudentsCount}</dd>
                </div>
                <div className={panel + ' p-4'}>
                  <dt className="text-xs font-medium text-[var(--text-muted)]">Valid certificates</dt>
                  <dd className="mt-1 text-2xl font-bold text-emerald-700">{resource.data.summary.data.issuedValidCertificatesCount}</dd>
                </div>
                <div className={panel + ' p-4'}>
                  <dt className="text-xs font-medium text-[var(--text-muted)]">Revoked certificates</dt>
                  <dd className="mt-1 text-2xl font-bold text-[var(--status-error-text)]">{resource.data.summary.data.revokedCertificatesCount}</dd>
                </div>
              </dl>
            )}

            {certResult?.status === 'unavailable' && subTab === 'directory' && (
              <PendingNotice message={certResult.reason} />
            )}

            {subTab === 'directory' && (
              <section className={panel + ' space-y-5 p-6'}>
                <div className="flex flex-wrap items-start justify-between gap-4">
                  <div>
                    <h2 className="text-lg font-semibold text-[var(--text-primary)]">College student certificate monitoring</h2>
                    <p className="mt-1 text-sm text-[var(--text-muted)]">
                      Review certificates earned by students across college departments and partner industries.
                    </p>
                  </div>
                  <span className="inline-flex items-center gap-1.5 rounded-full bg-[var(--bg-surface-secondary)] px-3 py-1 text-xs font-semibold text-[var(--text-secondary)]">
                    <Award size={14} aria-hidden="true" />
                    {certResult?.status === 'available'
                      ? `${certResult.data.totalElements} records`
                      : 'Pending API'}
                  </span>
                </div>

                <Filters onSearch={search => setFilters(current => ({ ...current, search, page: 0 }))}>
                  {resource.data && resource.data.departments.length > 0 && (
                    <label className="text-sm font-medium">
                      Department
                      <select
                        aria-label="Department"
                        className={field + ' mt-1'}
                        value={filters.departmentId}
                        onChange={event =>
                          setFilters(current => ({ ...current, departmentId: event.target.value, page: 0 }))
                        }
                      >
                        <option value="">All</option>
                        {resource.data.departments.map(department => (
                          <option key={department.id} value={String(department.id)}>
                            {department.name}
                          </option>
                        ))}
                      </select>
                    </label>
                  )}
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
                    label="Status"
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

                {certResult?.status === 'available' ? (
                  <>
                    <Table
                      headers={[
                        'Student & department',
                        'Opportunity & type',
                        'Issuing industry',
                        'Serial number',
                        'Issued',
                        'Status',
                        'Action',
                      ]}
                      empty="No student certificates match the selected filters."
                    >
                      {certResult.data.items.length > 0
                        ? certResult.data.items.map(item => (
                          <tr key={item.id}>
                            <td>
                              <p className="font-semibold text-[var(--text-primary)]">{item.studentName}</p>
                              <p className="text-xs text-[var(--text-muted)]">{item.departmentName ?? '—'}</p>
                            </td>
                            <td>
                              <p className="font-medium text-[var(--text-primary)]">{item.opportunityTitle}</p>
                              <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(item.exposureType)}</p>
                            </td>
                            <td>{item.industryName}</td>
                            <td className="font-mono text-xs">{item.serialNumber}</td>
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
                                View
                              </button>
                            </td>
                          </tr>
                        ))
                        : null}
                    </Table>
                    <Pagination
                      data={{
                        items: certResult.data.items,
                        page: certResult.data.page,
                        size: certResult.data.size,
                        total: certResult.data.totalElements,
                      }}
                      onPage={page => setFilters(current => ({ ...current, page }))}
                    />
                  </>
                ) : (
                  <div className="rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-8 text-center text-sm text-[var(--text-muted)]">
                    Student certificate monitoring records will populate once Developer 1 implements college certificate endpoints.
                  </div>
                )}
              </section>
            )}

            {subTab === 'exposures' && (
              <section className={panel + ' space-y-5 p-6'}>
                <div>
                  <h2 className="text-lg font-semibold text-[var(--text-primary)]">Verified credential exposures</h2>
                  <p className="mt-1 text-sm text-[var(--text-muted)]">
                    Students who completed verified attendance, college-approved assessments, and credential eligibility checks.
                  </p>
                </div>
                {resource.data?.exposures.status === 'available' ? (
                  <>
                    <Table
                      headers={[
                        'Student & department',
                        'Opportunity & industry',
                        'Verified hours',
                        'Assessment',
                        'Certificate',
                      ]}
                      empty="No verified credential exposures found."
                    >
                      {resource.data.exposures.data.exposures.items.length > 0
                        ? resource.data.exposures.data.exposures.items.map(entry => (
                          <tr key={entry.bookingParticipantId}>
                            <td>
                              <p className="font-semibold text-[var(--text-primary)]">{entry.studentName}</p>
                              <p className="text-xs text-[var(--text-muted)]">
                                {entry.departmentName ?? '—'}
                                {entry.rollNumber ? ` · ${entry.rollNumber}` : ''}
                              </p>
                            </td>
                            <td>
                              <p className="font-medium text-[var(--text-primary)]">{entry.opportunityTitle}</p>
                              <p className="text-xs text-[var(--text-muted)]">
                                {entry.industryName} · {exposureTypeLabel(entry.exposureType)}
                              </p>
                            </td>
                            <td>
                              {entry.verifiedDurationMinutes != null
                                ? `${Number((entry.verifiedDurationMinutes / 60).toFixed(2))}h`
                                : 'Manual'}
                            </td>
                            <td>
                              {entry.grade ?? 'Published'}
                              {entry.overallScore != null ? ` (${entry.overallScore})` : ''}
                            </td>
                            <td className="font-mono text-xs">
                              {entry.certificateSerialNumber ?? 'Eligible (pending issue)'}
                            </td>
                          </tr>
                        ))
                        : null}
                    </Table>
                    <Pagination
                      data={{
                        items: resource.data.exposures.data.exposures.items,
                        page: resource.data.exposures.data.exposures.page,
                        size: resource.data.exposures.data.exposures.size,
                        total: resource.data.exposures.data.exposures.totalElements,
                      }}
                      onPage={page => setFilters(current => ({ ...current, page }))}
                    />
                  </>
                ) : (
                  <PendingNotice
                    message={
                      resource.data?.exposures.status === 'unavailable'
                        ? resource.data.exposures.reason
                        : 'College credential exposures endpoint is unavailable.'
                    }
                  />
                )}
              </section>
            )}

            {subTab === 'verify' && <CertificateVerificationPanel initialReference={verifySeed} embedded />}
          </div>
        </Loading>
      )}
    </div>
  )
}
