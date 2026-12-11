import { useState } from 'react'
import { ArrowLeft, Award, Calendar, CheckCircle2, ClipboardCheck, FolderKanban } from 'lucide-react'
import {
  Filters,
  Pagination,
  SelectFilter,
  Status,
  Table,
  field,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import { validatePassportDateRange } from '../../types/passport'
import type { PassportExposureEntry, PassportFilterParams } from '../../types/passport'

export default function ExposureHistory({
  entries,
  totalElements,
  totalPages,
  filters,
  historyApiAvailable,
  onFilterChange,
  onOpenCertificates,
  onOpenAttendance,
  onOpenProjects,
  onOpenAssessments,
}: {
  entries: PassportExposureEntry[]
  totalElements: number
  totalPages: number
  filters: PassportFilterParams
  historyApiAvailable: boolean
  onFilterChange: (updater: (current: PassportFilterParams) => PassportFilterParams) => void
  onOpenCertificates?: () => void
  onOpenAttendance?: () => void
  onOpenProjects?: () => void
  onOpenAssessments?: () => void
}) {
  const [selectedEntry, setSelectedEntry] = useState<PassportExposureEntry | null>(null)
  const dateRangeError = validatePassportDateRange(filters.dateFrom, filters.dateTo)

  if (selectedEntry) {
    return (
      <section className={panel + ' space-y-5 p-6'}>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <button
            type="button"
            className={secondary + ' inline-flex items-center gap-2'}
            onClick={() => setSelectedEntry(null)}
          >
            <ArrowLeft size={15} aria-hidden="true" />
            Back to exposure history
          </button>
          {selectedEntry.certificateSerialNumber && onOpenCertificates && (
            <button type="button" className={secondary} onClick={onOpenCertificates}>
              View certificate ({selectedEntry.certificateSerialNumber})
            </button>
          )}
        </div>

        <div className="border-b border-slate-200 pb-4">
          <p className="text-xs font-semibold tracking-wide text-teal-700 uppercase">
            {exposureTypeLabel(selectedEntry.exposureType)}
          </p>
          <h3 className="mt-1 text-xl font-bold text-slate-900">{selectedEntry.opportunityTitle}</h3>
          <p className="mt-1 text-sm text-slate-600">
            Partner Industry: <strong className="text-slate-900">{selectedEntry.industryName}</strong> · Completed {dateTime(selectedEntry.completionDate)}
          </p>
        </div>

        <dl className="grid gap-4 text-sm sm:grid-cols-2 lg:grid-cols-3">
          <div className="rounded-lg border border-slate-200 bg-slate-50 p-4">
            <dt className="flex items-center gap-1.5 font-semibold text-slate-800">
              <CheckCircle2 size={15} className="text-teal-700" aria-hidden="true" />
              Verified attendance
            </dt>
            <dd className="mt-1 text-slate-700">{selectedEntry.attendanceSummary ?? '—'}</dd>
            <dd className="mt-1 text-xs text-slate-500">
              Verified hours: {selectedEntry.verifiedHours ?? '—'}
            </dd>
          </div>
          <div className="rounded-lg border border-slate-200 bg-slate-50 p-4">
            <dt className="flex items-center gap-1.5 font-semibold text-slate-800">
              <FolderKanban size={15} className="text-teal-700" aria-hidden="true" />
              Project completion
            </dt>
            <dd className="mt-1 text-slate-700">{selectedEntry.projectTitle ?? 'Not applicable'}</dd>
            {selectedEntry.projectStatus && (
              <dd className="mt-1 text-xs text-slate-500">{selectedEntry.projectStatus}</dd>
            )}
          </div>
          <div className="rounded-lg border border-slate-200 bg-slate-50 p-4">
            <dt className="flex items-center gap-1.5 font-semibold text-slate-800">
              <ClipboardCheck size={15} className="text-teal-700" aria-hidden="true" />
              Published assessment
            </dt>
            <dd className="mt-1 text-slate-700">{selectedEntry.assessmentTitle ?? 'Not applicable'}</dd>
            {selectedEntry.assessmentResultLabel && (
              <dd className="mt-1 text-xs font-medium text-slate-700">{selectedEntry.assessmentResultLabel}</dd>
            )}
          </div>
        </dl>

        {selectedEntry.skills.length > 0 && (
          <div>
            <h4 className="text-sm font-semibold text-slate-900">Verified skills & competencies</h4>
            <div className="mt-2 flex flex-wrap gap-2">
              {selectedEntry.skills.map(skill => (
                <span key={skill} className="rounded-full border border-teal-200 bg-teal-50 px-3 py-1 text-xs font-medium text-teal-900">
                  {skill}
                </span>
              ))}
            </div>
          </div>
        )}
      </section>
    )
  }

  return (
    <section className={panel + ' space-y-5 p-6'}>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h3 className="flex items-center gap-2 text-lg font-semibold text-slate-900">
            <Calendar size={18} className="text-teal-700" aria-hidden="true" />
            Chronological verified exposure history
          </h3>
          <p className="mt-1 text-sm text-slate-600">
            Verified industrial engagements linked with attendance, project evaluations, assessments and certificates.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {onOpenAttendance && (
            <button type="button" className={secondary + ' text-xs'} onClick={onOpenAttendance}>
              Attendance logs
            </button>
          )}
          {onOpenProjects && (
            <button type="button" className={secondary + ' text-xs'} onClick={onOpenProjects}>
              Projects
            </button>
          )}
          {onOpenAssessments && (
            <button type="button" className={secondary + ' text-xs'} onClick={onOpenAssessments}>
              Assessments
            </button>
          )}
          {onOpenCertificates && (
            <button type="button" className={secondary + ' inline-flex items-center gap-1.5 text-xs'} onClick={onOpenCertificates}>
              <Award size={14} aria-hidden="true" />
              Certificates
            </button>
          )}
        </div>
      </div>

      <div className="grid gap-3 md:grid-cols-3">
        <label className="text-sm">
          <span className="mb-1 block font-medium text-slate-700">Partner industry</span>
          <input
            type="text"
            value={filters.industryName}
            onChange={event =>
              onFilterChange(current => ({ ...current, industryName: event.target.value, page: 0 }))
            }
            placeholder="Filter by industry name"
            className={field}
          />
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium text-slate-700">Completed from</span>
          <input
            type="date"
            value={filters.dateFrom}
            onChange={event =>
              onFilterChange(current => ({ ...current, dateFrom: event.target.value, page: 0 }))
            }
            className={field}
          />
        </label>
        <label className="text-sm">
          <span className="mb-1 block font-medium text-slate-700">Completed to</span>
          <input
            type="date"
            value={filters.dateTo}
            onChange={event =>
              onFilterChange(current => ({ ...current, dateTo: event.target.value, page: 0 }))
            }
            className={field}
          />
        </label>
      </div>

      {dateRangeError && (
        <p role="alert" className="text-xs font-medium text-rose-700">
          {dateRangeError}
        </p>
      )}

      <Filters onSearch={search => onFilterChange(current => ({ ...current, search, page: 0 }))}>
        <SelectFilter
          label="Exposure type"
          value={filters.exposureType}
          onChange={value =>
            onFilterChange(current => ({
              ...current,
              exposureType: value as PassportFilterParams['exposureType'],
              page: 0,
            }))
          }
          options={EXPOSURE_TYPES.map(item => item.value)}
        />
      </Filters>

      {historyApiAvailable ? (
        <>
          <Table
            headers={[
              'Completion date',
              'Opportunity & industry',
              'Exposure type',
              'Attendance & hours',
              'Project / assessment',
              'Certificate',
              'Details',
            ]}
            empty="No verified exposure records match your selected filters."
          >
            {entries.length > 0
              ? entries.map(item => (
                <tr key={item.id}>
                  <td>{dateTime(item.completionDate)}</td>
                  <td>
                    <p className="font-semibold text-slate-900">{item.opportunityTitle}</p>
                    <p className="text-xs text-slate-500">{item.industryName}</p>
                  </td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td className="text-xs text-slate-700">
                    <p>{item.attendanceSummary ?? 'Verified'}</p>
                    <p className="text-slate-500">Hours: {item.verifiedHours ?? '—'}</p>
                  </td>
                  <td className="text-xs text-slate-700">
                    <p>{item.projectTitle ?? 'No project'}</p>
                    <p className="text-slate-500">{item.assessmentResultLabel ?? 'No assessment'}</p>
                  </td>
                  <td>
                    {item.certificateStatus ? (
                      <Status
                        value={
                          item.certificateStatus === 'ISSUED' || item.certificateStatus === 'REISSUED'
                            ? 'VERIFIED'
                            : item.certificateStatus
                        }
                      />
                    ) : (
                      '—'
                    )}
                  </td>
                  <td>
                    <button
                      type="button"
                      className={secondary + ' text-xs'}
                      onClick={() => setSelectedEntry(item)}
                    >
                      Inspect
                    </button>
                  </td>
                </tr>
              ))
              : null}
          </Table>
          <Pagination
            data={{
              items: entries,
              page: filters.page,
              size: filters.size,
              total: totalElements,
            }}
            onPage={page => onFilterChange(current => ({ ...current, page }))}
          />
          <p className="text-xs text-slate-500">
            Showing page {filters.page + 1} of {Math.max(1, totalPages)}
          </p>
        </>
      ) : (
        <div className="rounded-xl border border-dashed border-slate-300 bg-slate-50 p-8 text-center text-sm text-slate-600">
          Verified exposure records, attendance logs, approved assessments and earned certificates will populate chronologically once Developer 1 implements the exposure passport endpoints.
        </div>
      )}
    </section>
  )
}
