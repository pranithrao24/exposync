import { useEffect, useState } from 'react'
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
import { downloadCertificateFile, listCollegeCertificates } from '../../services/certificateService'
import { fetchCollegeDepartmentsForRequests } from '../../services/requestService'
import { CERTIFICATE_STATUSES } from '../../types/certificate'
import type {
  CertificateFilterParams,
  CertificatePage,
  CertificateRecord,
  CertificateServiceResult,
} from '../../types/certificate'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { CollegeDepartmentOption } from '../../types/request'
import CertificateDetailView from './CertificateDetailView'
import CertificateVerificationPanel from './CertificateVerificationPanel'

type CollegeCertTab = 'directory' | 'verify'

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
      className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950"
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
    departments: CollegeDepartmentOption[]
    departmentsError: boolean
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listCollegeCertificates(filters),
      collegeAdmin
        ? fetchCollegeDepartmentsForRequests()
          .then(items => ({ items, error: false }))
          .catch(() => ({ items: [] as CollegeDepartmentOption[], error: true }))
        : Promise.resolve({ items: [] as CollegeDepartmentOption[], error: false }),
    ])
      .then(([certificates, departments]) => {
        if (!active) return
        setData({
          certificates,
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

  async function handleDownload(certificate: CertificateRecord) {
    setNotice('')
    const result = await downloadCertificateFile(certificate.id)
    if (result.status === 'unavailable') {
      setNotice(result.reason)
      return
    }
    const anchor = document.createElement('a')
    anchor.href = result.data.blobUrl
    anchor.download = result.data.fileName
    anchor.click()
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
          aria-selected={subTab === 'verify'}
          className={subTab === 'verify' ? button : secondary}
          onClick={() => setSubTab('verify')}
        >
          Verify certificate
        </button>
      </div>

      <div role="status" className="rounded-xl border border-slate-200 bg-slate-100 p-4 text-sm text-slate-800">
        College Administrators and Faculty Coordinators have read-only monitoring access. Certificates can only be issued or revoked by authorized Industry Administrators.
      </div>

      {notice && <PendingNotice message={notice} />}

      {resource.failed ? (
        <div role="alert" className={panel + ' flex flex-wrap items-center justify-between gap-4 p-6'}>
          <span className="text-sm text-rose-700">Failed to load college certificate monitoring data.</span>
          <button type="button" className={secondary + ' inline-flex items-center gap-2'} onClick={resource.retry}>
            <RefreshCw size={15} aria-hidden="true" />
            Retry
          </button>
        </div>
      ) : (
        <Loading result={resource}>
          <div className="space-y-6">
            {certResult?.status === 'unavailable' && subTab === 'directory' && (
              <PendingNotice message={certResult.reason} />
            )}

            {subTab === 'directory' && (
              <section className={panel + ' space-y-5 p-6'}>
                <div className="flex flex-wrap items-start justify-between gap-4">
                  <div>
                    <h2 className="text-lg font-semibold text-slate-900">College student certificate monitoring</h2>
                    <p className="mt-1 text-sm text-slate-600">
                      Review certificates earned by students across college departments and partner industries.
                    </p>
                  </div>
                  <span className="inline-flex items-center gap-1.5 rounded-full bg-slate-100 px-3 py-1 text-xs font-semibold text-slate-700">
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
                              <p className="font-semibold text-slate-900">{item.studentName}</p>
                              <p className="text-xs text-slate-500">{item.departmentName ?? '—'}</p>
                            </td>
                            <td>
                              <p className="font-medium text-slate-900">{item.opportunityTitle}</p>
                              <p className="text-xs text-slate-500">{exposureTypeLabel(item.exposureType)}</p>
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
                                onClick={() => setSelectedCertificate(item)}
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
                  <div className="rounded-xl border border-dashed border-slate-300 bg-slate-50 p-8 text-center text-sm text-slate-600">
                    Student certificate monitoring records will populate once Developer 1 implements college certificate endpoints.
                  </div>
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
