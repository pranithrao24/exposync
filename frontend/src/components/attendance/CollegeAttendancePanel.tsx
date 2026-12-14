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
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  fetchCollegeDepartmentsForAttendance,
  listCollegeAttendanceRecords,
  listCollegeBookingAttendanceRecords,
} from '../../services/attendanceService'
import { ATTENDANCE_STATUSES } from '../../types/attendance'
import type {
  AttendanceFilterParams,
  AttendancePage,
  AttendanceServiceResult,
  CollegeAttendanceRecord,
  SessionAttendanceSummary,
} from '../../types/attendance'
import type { Booking } from '../../types/booking'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { CollegeDepartmentOption } from '../../types/request'
import AttendanceSummary from './AttendanceSummary'

const DEFAULT_FILTERS: AttendanceFilterParams = {
  search: '',
  exposureType: '',
  attendanceStatus: '',
  departmentId: '',
  opportunityId: '',
  sessionId: '',
  page: 0,
  size: 15,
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

function useCollegeAttendance(
  filters: AttendanceFilterParams,
  bookingId: number | null,
  revision: number,
) {
  const [data, setData] = useState<{
    attendance: AttendanceServiceResult<{
      summary: SessionAttendanceSummary
      records: AttendancePage<CollegeAttendanceRecord>
    }>
    departments: CollegeDepartmentOption[]
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      bookingId !== null
        ? listCollegeBookingAttendanceRecords(bookingId, filters)
        : listCollegeAttendanceRecords(filters),
      fetchCollegeDepartmentsForAttendance().catch(() => [] as CollegeDepartmentOption[]),
    ])
      .then(([attendance, departments]) => {
        if (!active) return
        setData({ attendance, departments })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, bookingId, revision, retryCount])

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

export default function CollegeAttendancePanel({
  collegeAdmin,
  selectedBookingContext = null,
  onClearBookingContext,
}: {
  collegeAdmin: boolean
  selectedBookingContext?: Booking | null
  onClearBookingContext?: () => void
}) {
  const [filters, setFilters] = useState<AttendanceFilterParams>(DEFAULT_FILTERS)
  const [revision] = useState(0)
  const [selectedRecord, setSelectedRecord] = useState<CollegeAttendanceRecord | null>(null)

  const bookingFilterId = selectedBookingContext ? selectedBookingContext.id : null
  const state = useCollegeAttendance(filters, bookingFilterId, revision)
  const attendanceService = state.data?.attendance
  const departments = state.data?.departments ?? []
  const apiUnavailable = attendanceService?.status === 'unavailable'
  const summary = attendanceService?.status === 'available' ? attendanceService.data.summary : null
  const pageData = attendanceService?.status === 'available' ? attendanceService.data.records : null
  const records = pageData?.items ?? []

  if (selectedRecord) {
    return (
      <div className="space-y-5">
        <button type="button" className={secondary} onClick={() => setSelectedRecord(null)}>
          <ArrowLeft size={16} aria-hidden="true" />
          Back to attendance records
        </button>

        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                  {exposureTypeLabel(selectedRecord.exposureType)}
                </span>
                <Status value={selectedRecord.attendanceStatus} />
              </div>
              <h3 className="mt-3 text-xl font-bold">{selectedRecord.studentName}</h3>
              <p className="mt-1 text-sm text-[var(--text-muted)]">
                {selectedRecord.departmentName ?? 'Unassigned department'}
                {selectedRecord.rollNumber ? ` · Roll ${selectedRecord.rollNumber}` : ''}
              </p>
            </div>
            <span className="font-mono text-xs font-semibold text-[var(--text-muted)]">
              Ref {selectedRecord.bookingReference}
            </span>
          </div>

          <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-3">
            <div>
              <dt className="text-[var(--text-muted)]">Opportunity</dt>
              <dd className="mt-1 font-medium">{selectedRecord.opportunityTitle}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Host industry</dt>
              <dd className="mt-1 font-medium">
                {selectedRecord.industryName ?? `Industry #${selectedRecord.industryId}`}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Scheduled session</dt>
              <dd className="mt-1 font-medium">
                {selectedRecord.sessionStartAt
                  ? dateTime(selectedRecord.sessionStartAt)
                  : selectedRecord.sessionTitle ?? '—'}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Check-in time</dt>
              <dd className="mt-1 font-medium">
                {selectedRecord.checkInAt ? dateTime(selectedRecord.checkInAt) : 'Not checked in'}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Check-out time</dt>
              <dd className="mt-1 font-medium">
                {selectedRecord.checkOutAt ? dateTime(selectedRecord.checkOutAt) : 'Not checked out'}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Verification & method</dt>
              <dd className="mt-1 font-medium">
                {selectedRecord.methodUsed ? humanize(selectedRecord.methodUsed) : '—'}
                {selectedRecord.verifiedAt ? ` · Verified ${dateTime(selectedRecord.verifiedAt)}` : ''}
              </dd>
            </div>
          </dl>
        </section>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <section className={panel + ' p-4 text-sm text-[var(--text-secondary)]'}>
        <p className="font-semibold text-[var(--text-primary)]">Read-only college attendance monitoring</p>
        <p className="mt-1">
          {collegeAdmin
            ? 'Review student attendance across your institution departments and confirmed or completed industry bookings.'
            : 'Review student attendance strictly within your assigned academic department.'}{' '}
          Attendance verification and window controls remain restricted to host industry staff.
        </p>
      </section>

      {selectedBookingContext && (
        <section className={panel + ' flex flex-wrap items-center justify-between gap-3 p-4 text-sm'}>
          <div>
            <span className="font-semibold text-[var(--text-primary)]">
              Booking attendance scope: {selectedBookingContext.bookingReference}
            </span>{' '}
            · {selectedBookingContext.opportunityTitle}
          </div>
          {onClearBookingContext && (
            <button
              type="button"
              className={secondary}
              onClick={() => {
                onClearBookingContext()
                setFilters(DEFAULT_FILTERS)
              }}
            >
              Show all college attendance
            </button>
          )}
        </section>
      )}

      {attendanceService?.status === 'unavailable' && <PendingNotice message={attendanceService.reason} />}

      <AttendanceSummary
        summary={summary}
        available={attendanceService?.status === 'available'}
        showWindowStatus={Boolean(filters.sessionId.trim() || selectedBookingContext)}
      />

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        {!selectedBookingContext && collegeAdmin && (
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
        {!selectedBookingContext && (
          <>
            <SelectFilter
              label="Exposure type"
              value={filters.exposureType}
              options={EXPOSURE_TYPES.map(item => item.value)}
              onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
            />
            <label className="text-sm font-medium">
              Opportunity ID
              <input
                type="text"
                inputMode="numeric"
                maxLength={18}
                className={field + ' mt-1 w-32'}
                placeholder="Any"
                value={filters.opportunityId}
                onChange={event =>
                  setFilters(prev => ({
                    ...prev,
                    opportunityId: event.target.value.replace(/\D/g, ''),
                    page: 0,
                  }))
                }
              />
            </label>
            <label className="text-sm font-medium">
              Session ID
              <input
                type="text"
                inputMode="numeric"
                maxLength={18}
                className={field + ' mt-1 w-32'}
                placeholder="Any"
                value={filters.sessionId}
                onChange={event =>
                  setFilters(prev => ({
                    ...prev,
                    sessionId: event.target.value.replace(/\D/g, ''),
                    page: 0,
                  }))
                }
              />
            </label>
          </>
        )}
        <SelectFilter
          label="Attendance status"
          value={filters.attendanceStatus}
          options={ATTENDANCE_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, attendanceStatus: value, page: 0 }))}
        />
        {(filters.search || filters.departmentId || filters.exposureType || filters.opportunityId || filters.sessionId || filters.attendanceStatus) && (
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
            'Opportunity & industry',
            'Exposure type',
            'Session',
            'Check-in',
            'Check-out',
            'Status',
            'Actions',
          ]}
          empty={
            apiUnavailable
              ? 'College attendance monitoring is currently unavailable on this backend.'
              : 'No attendance records match these filters.'
          }
        >
          {!!records.length && records.map(item => (
            <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
              <td className="min-w-40">
                <p className="font-semibold text-[var(--text-primary)]">{item.studentName}</p>
                <p className="text-xs text-[var(--text-muted)]">{item.rollNumber ?? item.studentEmail}</p>
              </td>
              <td>{item.departmentName ?? 'Unassigned'}</td>
              <td className="min-w-44">
                <p className="font-medium">{item.opportunityTitle}</p>
                <p className="text-xs text-[var(--text-muted)]">{item.industryName ?? `Industry #${item.industryId}`}</p>
              </td>
              <td>{exposureTypeLabel(item.exposureType)}</td>
              <td className="whitespace-nowrap">
                {item.sessionStartAt ? dateTime(item.sessionStartAt) : item.sessionTitle ?? '—'}
              </td>
              <td className="whitespace-nowrap">{item.checkInAt ? dateTime(item.checkInAt) : '—'}</td>
              <td className="whitespace-nowrap">{item.checkOutAt ? dateTime(item.checkOutAt) : '—'}</td>
              <td><Status value={item.attendanceStatus} /></td>
              <td>
                <button type="button" className={secondary} onClick={() => setSelectedRecord(item)}>
                  Details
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
