import { useEffect, useState } from 'react'
import { ArrowLeft, RotateCcw, ShieldAlert } from 'lucide-react'
import {
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import { dateTime, humanize } from '../../pages/admin/adminData'
import { getAdminCustomRequest, listAdminCustomRequests } from '../../services/requestService'
import { formatApiError } from '../../services/serviceHelpers'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import { CUSTOM_REQUEST_STATUSES } from '../../types/request'
import type {
  CustomExposureRequest,
  RequestFilterParams,
  RequestPage,
  RequestServiceResult,
} from '../../types/request'

const DEFAULT_FILTERS: RequestFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  industryId: '',
  collegeId: '',
  page: 0,
  size: 20,
}

export default function AdminCustomRequestsPanel() {
  const [filters, setFilters] = useState<RequestFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [result, setResult] = useState<
    RequestServiceResult<RequestPage<CustomExposureRequest>> | undefined
  >(undefined)
  const [selected, setSelected] = useState<CustomExposureRequest | null>(null)
  const [detailError, setDetailError] = useState<string | null>(null)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    let active = true
    listAdminCustomRequests(filters)
      .then(res => {
        if (!active) return
        setResult(res)
        setFailed(false)
      })
      .catch(() => {
        if (active) setFailed(true)
      })
    return () => { active = false }
  }, [filters, revision])

  async function handleView(requestId: number) {
    setDetailError(null)
    try {
      const res = await getAdminCustomRequest(requestId)
      if (res.status === 'available') setSelected(res.data)
      else setDetailError(res.reason)
    } catch (failure) {
      setDetailError(formatApiError(failure, 'Unable to load custom request details.'))
    }
  }

  if (selected) {
    return (
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <button type="button" className={secondary} onClick={() => setSelected(null)}>
            <ArrowLeft size={16} /> Back to custom requests
          </button>
          <Status value={selected.status} />
        </div>
        <section className={panel + ' p-6'}>
          <p className="text-xs font-semibold tracking-wider text-[var(--accent-primary)] uppercase">
            {exposureTypeLabel(selected.exposureType)} · {selected.departmentName} · Read-only Oversight
          </p>
          <h2 className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{selected.title}</h2>
          <p className="mt-1 text-sm text-[var(--text-muted)]">
            {selected.collegeName ?? `College #${selected.collegeId}`} {'->'}{' '}
            {selected.industryName ?? `Industry #${selected.industryId}`}
          </p>
          <dl className="mt-4 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-[var(--text-muted)]">Students</dt>
              <dd className="mt-0.5 font-medium">{selected.participantCount}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Preferred Dates</dt>
              <dd className="mt-0.5 font-medium">{selected.preferredStartDate} to {selected.preferredEndDate}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Schedule Result</dt>
              <dd className="mt-0.5 font-medium">
                {selected.resultingSessionId
                  ? `Opp #${selected.resultingOpportunityId} / Session #${selected.resultingSessionId}`
                  : 'Not scheduled'}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Updated</dt>
              <dd className="mt-0.5 font-medium">{dateTime(selected.updatedAt)}</dd>
            </div>
          </dl>
          <div className="mt-4 space-y-2 border-t border-[var(--border-subtle)] pt-4 text-sm">
            <p><strong>Learning objectives:</strong> {selected.learningObjectives}</p>
            {selected.reviewerRemarks && (
              <p><strong>Reviewer remarks:</strong> {selected.reviewerRemarks}</p>
            )}
          </div>
          {selected.history.length > 0 && (
            <div className="mt-4 border-t border-[var(--border-subtle)] pt-4">
              <h3 className="text-sm font-semibold text-[var(--text-primary)]">History</h3>
              <ul className="mt-2 space-y-1 text-xs text-[var(--text-muted)]">
                {selected.history.map(item => (
                  <li key={item.id}>
                    <strong>{humanize(item.eventType)}</strong> by {item.actorName} · {dateTime(item.occurredAt)}
                  </li>
                ))}
              </ul>
            </div>
          )}
        </section>
      </div>
    )
  }

  if (failed) {
    return (
      <div className={panel + ' p-6 text-sm'}>
        <p className="text-[var(--status-error-text)]">Unable to load custom exposure requests.</p>
        <button type="button" className={secondary + ' mt-3'} onClick={() => setRevision(r => r + 1)}>
          <RotateCcw size={15} /> Retry
        </button>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <p className="text-sm text-[var(--text-muted)]">
        Read-only cross-organization oversight of college custom exposure requests.
      </p>

      {result?.status === 'unavailable' && (
        <div role="status" className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]">
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>{result.reason}</p>
        </div>
      )}

      {detailError && (
        <div role="alert" className="rounded-xl border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
          {detailError}
        </div>
      )}

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        <SelectFilter
          label="Exposure type"
          value={filters.exposureType}
          options={EXPOSURE_TYPES.map(t => t.value)}
          onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
        />
        <SelectFilter
          label="Status"
          value={filters.status}
          options={CUSTOM_REQUEST_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
        />
      </Filters>

      <Loading result={{ data: result?.status === 'available' ? result.data : undefined, failed, retry: () => setRevision(r => r + 1) }}>
        {result?.status === 'available' && (
          <>
            <Table
              headers={['Title', 'College', 'Industry', 'Students', 'Preferred Dates', 'Status', 'Action']}
              empty="No custom exposure requests match the current filters."
            >
              {result.data.items.map(req => (
                <tr key={req.id}>
                  <td>
                    <p className="font-semibold text-[var(--text-primary)]">{req.title}</p>
                    <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(req.exposureType)}</p>
                  </td>
                  <td>{req.collegeName ?? `College #${req.collegeId}`}</td>
                  <td>{req.industryName ?? `Industry #${req.industryId}`}</td>
                  <td>{req.participantCount}</td>
                  <td className="whitespace-nowrap text-xs">{req.preferredStartDate} to {req.preferredEndDate}</td>
                  <td><Status value={req.status} /></td>
                  <td>
                    <button type="button" className={secondary} onClick={() => void handleView(req.id)}>
                      Inspect
                    </button>
                  </td>
                </tr>
              ))}
            </Table>
            <Pagination
              data={result.data}
              onPage={page => setFilters(prev => ({ ...prev, page }))}
            />
          </>
        )}
      </Loading>
    </div>
  )
}
