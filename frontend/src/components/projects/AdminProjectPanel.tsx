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
import { getAdminProject, listAdminProjects } from '../../services/projectService'
import { formatApiError } from '../../services/serviceHelpers'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import { PROJECT_STATUSES } from '../../types/project'
import type { Project, ProjectFilterParams, ProjectPage, ProjectServiceResult } from '../../types/project'

const DEFAULT_FILTERS: ProjectFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  departmentId: '',
  opportunityId: '',
  industryId: '',
  page: 0,
  size: 20,
}

export default function AdminProjectPanel() {
  const [filters, setFilters] = useState<ProjectFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [result, setResult] = useState<ProjectServiceResult<ProjectPage<Project>> | undefined>(undefined)
  const [selected, setSelected] = useState<Project | null>(null)
  const [detailError, setDetailError] = useState<string | null>(null)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    let active = true
    listAdminProjects(filters)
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

  async function handleView(projectId: number) {
    setDetailError(null)
    try {
      const res = await getAdminProject(projectId)
      if (res.status === 'available') setSelected(res.data)
      else setDetailError(res.reason)
    } catch (failure) {
      setDetailError(formatApiError(failure, 'Unable to load project details.'))
    }
  }

  if (selected) {
    return (
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <button type="button" className={secondary} onClick={() => setSelected(null)}>
            <ArrowLeft size={16} /> Back to all projects
          </button>
          <Status value={selected.status} />
        </div>
        <section className={panel + ' p-6'}>
          <p className="text-xs font-semibold tracking-wider text-[var(--accent-primary)] uppercase">
            {exposureTypeLabel(selected.exposureType)} · {humanize(selected.mode)} · Read-only Oversight
          </p>
          <h2 className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{selected.title}</h2>
          <p className="mt-1 text-sm text-[var(--text-muted)]">{selected.industryName}</p>
          <p className="mt-4 text-sm leading-6 text-[var(--text-secondary)]">{selected.description}</p>
          <dl className="mt-4 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-[var(--text-muted)]">Timeline</dt>
              <dd className="mt-0.5 font-medium">{selected.startDate} to {selected.deadline}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Mentor</dt>
              <dd className="mt-0.5 font-medium">{selected.mentorName ?? 'Unassigned'}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Capacity</dt>
              <dd className="mt-0.5 font-medium">{selected.enrolledCount}/{selected.capacity}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Updated</dt>
              <dd className="mt-0.5 font-medium">{dateTime(selected.updatedAt)}</dd>
            </div>
          </dl>
        </section>
      </div>
    )
  }

  if (failed) {
    return (
      <div className={panel + ' p-6 text-sm'}>
        <p className="text-[var(--status-error-text)]">Unable to load platform projects.</p>
        <button type="button" className={secondary + ' mt-3'} onClick={() => setRevision(r => r + 1)}>
          <RotateCcw size={15} /> Retry
        </button>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <p className="text-sm text-[var(--text-muted)]">
        Read-only cross-organization oversight of live industry projects.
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
          options={PROJECT_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
        />
      </Filters>

      <Loading result={{ data: result?.status === 'available' ? result.data : undefined, failed, retry: () => setRevision(r => r + 1) }}>
        {result?.status === 'available' && (
          <>
            <Table
              headers={['Project', 'Industry', 'Mode', 'Capacity', 'Deadline', 'Status', 'Action']}
              empty="No projects match the current filters."
            >
              {result.data.items.map(project => (
                <tr key={project.id}>
                  <td>
                    <p className="font-semibold text-[var(--text-primary)]">{project.title}</p>
                    <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(project.exposureType)}</p>
                  </td>
                  <td>{project.industryName}</td>
                  <td>{humanize(project.mode)}</td>
                  <td>{project.enrolledCount}/{project.capacity}</td>
                  <td className="whitespace-nowrap">{project.deadline}</td>
                  <td><Status value={project.status} /></td>
                  <td>
                    <button type="button" className={secondary} onClick={() => void handleView(project.id)}>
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
