import { useState } from 'react'
import { Award, Calendar, CheckCircle2, ClipboardCheck, FolderKanban } from 'lucide-react'
import { SlideOverPanel } from '../ui/SlideOverPanel'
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

  return (
    <section className={panel + ' space-y-5 p-6'}>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h3 className="flex items-center gap-2 text-lg font-semibold text-[var(--text-primary)]">
            <Calendar size={18} className="text-[var(--accent-primary)]" aria-hidden="true" />
            Chronological verified exposure history
          </h3>
          <p className="mt-1 text-sm text-[var(--text-muted)]">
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
          <span className="mb-1 block font-medium text-[var(--text-secondary)]">Partner industry</span>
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
          <span className="mb-1 block font-medium text-[var(--text-secondary)]">Completed from</span>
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
          <span className="mb-1 block font-medium text-[var(--text-secondary)]">Completed to</span>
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
        <p role="alert" className="text-xs font-medium text-[var(--status-error-text)]">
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
                    <p className="font-semibold text-[var(--text-primary)]">{item.opportunityTitle}</p>
                    <p className="text-xs text-[var(--text-muted)]">{item.industryName}</p>
                  </td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td className="text-xs text-[var(--text-secondary)]">
                    <p>{item.attendanceSummary ?? 'Verified'}</p>
                    <p className="text-[var(--text-muted)]">Hours: {item.verifiedHours ?? '—'}</p>
                  </td>
                  <td className="text-xs text-[var(--text-secondary)]">
                    <p>{item.projectTitle ?? 'No project'}</p>
                    <p className="text-[var(--text-muted)]">{item.assessmentResultLabel ?? 'No assessment'}</p>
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
          <p className="text-xs text-[var(--text-muted)]">
            Showing page {filters.page + 1} of {Math.max(1, totalPages)}
          </p>
        </>
      ) : (
        <div className="rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-8 text-center text-sm text-[var(--text-muted)]">
          Verified exposure records, attendance logs, approved assessments and earned certificates will populate chronologically once verified exposure records are available.
        </div>
      )}

      <SlideOverPanel
        open={selectedEntry !== null}
        title={selectedEntry?.opportunityTitle ?? 'Exposure details'}
        subtitle={selectedEntry ? `${selectedEntry.industryName} · Completed ${dateTime(selectedEntry.completionDate)}` : undefined}
        onClose={() => setSelectedEntry(null)}
      >
        {selectedEntry && (
          <div className="space-y-5">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] pb-4">
              <span className="rounded-full border border-[#B68B35]/45 bg-[#B68B35]/15 px-3 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                {exposureTypeLabel(selectedEntry.exposureType)}
              </span>
              {selectedEntry.certificateSerialNumber && onOpenCertificates && (
                <button type="button" className={secondary + ' text-xs'} onClick={onOpenCertificates}>
                  View certificate ({selectedEntry.certificateSerialNumber})
                </button>
              )}
            </div>

            <dl className="grid gap-3 text-sm">
              <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4">
                <dt className="flex items-center gap-1.5 font-semibold text-[var(--text-primary)]">
                  <CheckCircle2 size={15} className="text-emerald-600 dark:text-emerald-400" aria-hidden="true" />
                  Verified attendance
                </dt>
                <dd className="mt-1 text-[var(--text-secondary)]">{selectedEntry.attendanceSummary ?? '—'}</dd>
                <dd className="mt-1 text-xs text-[var(--text-muted)]">
                  Verified hours: {selectedEntry.verifiedHours ?? '—'}
                </dd>
              </div>
              <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4">
                <dt className="flex items-center gap-1.5 font-semibold text-[var(--text-primary)]">
                  <FolderKanban size={15} className="text-[var(--accent-primary)]" aria-hidden="true" />
                  Project completion
                </dt>
                <dd className="mt-1 text-[var(--text-secondary)]">{selectedEntry.projectTitle ?? 'Not applicable'}</dd>
                {selectedEntry.projectStatus && (
                  <dd className="mt-1 text-xs text-[var(--text-muted)]">{selectedEntry.projectStatus}</dd>
                )}
              </div>
              <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4">
                <dt className="flex items-center gap-1.5 font-semibold text-[var(--text-primary)]">
                  <ClipboardCheck size={15} className="text-[var(--accent-primary)]" aria-hidden="true" />
                  Published assessment
                </dt>
                <dd className="mt-1 text-[var(--text-secondary)]">{selectedEntry.assessmentTitle ?? 'Not applicable'}</dd>
                {selectedEntry.assessmentResultLabel && (
                  <dd className="mt-1 text-xs font-medium text-[var(--text-secondary)]">{selectedEntry.assessmentResultLabel}</dd>
                )}
              </div>
            </dl>

            {selectedEntry.skills.length > 0 && (
              <div>
                <h4 className="text-sm font-semibold text-[var(--text-primary)]">Verified skills &amp; competencies</h4>
                <div className="mt-2 flex flex-wrap gap-2">
                  {selectedEntry.skills.map(skill => (
                    <span
                      key={skill}
                      className="rounded-full border border-[#B68B35]/40 bg-[#B68B35]/15 px-3 py-1 text-xs font-medium text-[var(--accent-primary)]"
                    >
                      {skill}
                    </span>
                  ))}
                </div>
              </div>
            )}
          </div>
        )}
      </SlideOverPanel>
    </section>
  )
}
