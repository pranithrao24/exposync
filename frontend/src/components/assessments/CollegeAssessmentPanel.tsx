import { useEffect, useState } from 'react'
import { ArrowLeft, ShieldAlert } from 'lucide-react'
import {
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  field,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  fetchCollegeDepartmentsForAssessments,
  listCollegeAssessmentMonitoring,
} from '../../services/assessmentService'
import { ASSESSMENT_STATUSES } from '../../types/assessment'
import type {
  AssessmentFilterParams,
  AssessmentPage,
  AssessmentServiceResult,
  CollegeAssessmentMonitorRecord,
} from '../../types/assessment'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { CollegeDepartmentOption } from '../../types/request'

const DEFAULT_FILTERS: AssessmentFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  departmentId: '',
  opportunityId: '',
  page: 0,
  size: 15,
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

function useCollegeAssessments(filters: AssessmentFilterParams, revision: number) {
  const [data, setData] = useState<{
    records: AssessmentServiceResult<AssessmentPage<CollegeAssessmentMonitorRecord>>
    departments: CollegeDepartmentOption[]
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listCollegeAssessmentMonitoring(filters),
      fetchCollegeDepartmentsForAssessments().catch(() => [] as CollegeDepartmentOption[]),
    ])
      .then(([records, departments]) => {
        if (!active) return
        setData({ records, departments })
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

export default function CollegeAssessmentPanel({ collegeAdmin }: { collegeAdmin: boolean }) {
  const [filters, setFilters] = useState<AssessmentFilterParams>(DEFAULT_FILTERS)
  const [revision] = useState(0)
  const [selected, setSelected] = useState<CollegeAssessmentMonitorRecord | null>(null)

  const state = useCollegeAssessments(filters, revision)
  const serviceResponse = state.data?.records
  const departments = state.data?.departments ?? []
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const records = pageData?.items ?? []

  if (selected) {
    return (
      <div className="space-y-5">
        <button type="button" className={secondary} onClick={() => setSelected(null)}>
          <ArrowLeft size={16} aria-hidden="true" />
          Back to assessment monitoring
        </button>

        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                  {exposureTypeLabel(selected.exposureType)}
                </span>
                <Status value={selected.assessmentStatus} />
              </div>
              <h3 className="mt-3 text-xl font-bold">{selected.assessmentTitle}</h3>
              <p className="mt-1 text-sm text-slate-600">
                {selected.studentName} · {selected.departmentName ?? 'Unassigned department'}
                {selected.rollNumber ? ` · Roll ${selected.rollNumber}` : ''}
              </p>
            </div>
            <div className="rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-sm">
              <p className="text-xs text-slate-500">Published score</p>
              <p className="mt-1 text-lg font-bold">
                {selected.resultsPublished && selected.awardedMarks !== null
                  ? `${selected.awardedMarks} / ${selected.maxMarks}`
                  : 'Unpublished'}
              </p>
            </div>
          </div>

          <dl className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-3">
            <div>
              <dt className="text-slate-500">Opportunity & industry</dt>
              <dd className="mt-1 font-medium">
                {selected.opportunityTitle} ({selected.industryName ?? 'Industry'})
              </dd>
            </div>
            <div>
              <dt className="text-slate-500">Assessor / mentor</dt>
              <dd className="mt-1 font-medium">{selected.mentorName ?? '—'}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Evaluated at</dt>
              <dd className="mt-1 font-medium">
                {selected.evaluatedAt ? dateTime(selected.evaluatedAt) : '—'}
              </dd>
            </div>
          </dl>

          {selected.resultsPublished && selected.mentorFeedback && (
            <div className="mt-4 border-t border-slate-100 pt-4 text-sm">
              <p className="font-semibold text-slate-800">Authorized mentor feedback</p>
              <p className="mt-1 whitespace-pre-line text-slate-700">{selected.mentorFeedback}</p>
            </div>
          )}
        </section>
      </div>
    )
  }

  return (
    <div className="space-y-5">
      <section className={panel + ' p-4 text-sm text-slate-700'}>
        <p className="font-semibold text-slate-900">Read-only assessment & performance monitoring</p>
        <p className="mt-1">
          {collegeAdmin
            ? 'Review student assessment completion and published outcomes across your college.'
            : 'Review student assessment completion and published outcomes within your assigned department.'}{' '}
          Industry marks and evaluations cannot be modified from this view.
        </p>
      </section>

      {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        {collegeAdmin && (
          <label className="text-sm font-medium">
            Department
            <select
              className={field + ' mt-1'}
              value={filters.departmentId}
              onChange={event => setFilters(prev => ({ ...prev, departmentId: event.target.value, page: 0 }))}
            >
              <option value="">All</option>
              {departments.map(dept => (
                <option key={dept.id} value={dept.id}>{dept.name}</option>
              ))}
            </select>
          </label>
        )}
        <SelectFilter
          label="Exposure type"
          value={filters.exposureType}
          options={EXPOSURE_TYPES.map(item => item.value)}
          onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
        />
        <SelectFilter
          label="Assessment status"
          value={filters.status}
          options={ASSESSMENT_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
        />
        {(filters.search || filters.departmentId || filters.exposureType || filters.status) && (
          <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
            Reset filters
          </button>
        )}
      </Filters>

      <Loading result={state}>
        <Table
          headers={[
            'Student',
            'Department',
            'Assessment & opportunity',
            'Mentor',
            'Published score',
            'Status',
            'Actions',
          ]}
          empty={
            apiUnavailable
              ? 'No college assessment records can be loaded yet. Assessment completion and published student outcomes will appear here once Developer 1 completes the Assessment APIs.'
              : 'No student assessment records match these filters.'
          }
        >
          {!!records.length && records.map(item => (
            <tr key={item.id} className="hover:bg-slate-50">
              <td className="min-w-40">
                <p className="font-semibold text-slate-900">{item.studentName}</p>
                <p className="text-xs text-slate-500">{item.rollNumber ?? item.studentEmail}</p>
              </td>
              <td>{item.departmentName ?? 'Unassigned'}</td>
              <td className="min-w-44">
                <p className="font-medium">{item.assessmentTitle}</p>
                <p className="text-xs text-slate-500">{item.opportunityTitle}</p>
              </td>
              <td>{item.mentorName ?? '—'}</td>
              <td>
                {item.resultsPublished && item.awardedMarks !== null
                  ? `${item.awardedMarks}/${item.maxMarks}${item.grade ? ` (${item.grade})` : ''}`
                  : 'Unpublished'}
              </td>
              <td><Status value={item.assessmentStatus} /></td>
              <td>
                <button type="button" className={secondary} onClick={() => setSelected(item)}>
                  View
                </button>
              </td>
            </tr>
          ))}
        </Table>
        {pageData && (
          <Pagination
            data={pageData}
            onPage={nextPage => setFilters(prev => ({ ...prev, page: nextPage }))}
          />
        )}
      </Loading>
    </div>
  )
}
