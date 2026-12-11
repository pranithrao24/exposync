import { useEffect, useState } from 'react'
import { ArrowLeft, Calendar, ShieldAlert } from 'lucide-react'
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
import {
  getStudentAttendanceQr,
  listStudentAttendanceRecords,
  refreshStudentAttendanceQr,
} from '../../services/attendanceService'
import {
  ATTENDANCE_STATUSES,
  isBookingEligibleForAttendance,
} from '../../types/attendance'
import type {
  AttendanceFilterParams,
  AttendancePage,
  AttendanceQrToken,
  AttendanceServiceResult,
  StudentAttendanceRecord,
} from '../../types/attendance'
import type { Booking } from '../../types/booking'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import AttendanceQrView from './AttendanceQrView'

const DEFAULT_FILTERS: AttendanceFilterParams = {
  search: '',
  exposureType: '',
  attendanceStatus: '',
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

function useStudentAttendance(filters: AttendanceFilterParams, revision: number) {
  const [data, setData] = useState<
    AttendanceServiceResult<AttendancePage<StudentAttendanceRecord>> | undefined
  >(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listStudentAttendanceRecords(filters)
      .then(response => {
        if (!active) return
        setData(response)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => {
      active = false
    }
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

function StudentAttendanceDetail({
  record,
  onBack,
}: {
  record: StudentAttendanceRecord
  onBack: () => void
}) {
  const [qrState, setQrState] = useState<AttendanceServiceResult<AttendanceQrToken> | undefined>(undefined)
  const [refreshBusy, setRefreshBusy] = useState(false)

  const eligibility = record.eligibleForAttendance
    ? isBookingEligibleForAttendance(record.bookingStatus, record.paymentStatus)
    : { eligible: false, reason: record.ineligibilityReason ?? 'Ineligible booking status.' }

  useEffect(() => {
    if (!eligibility.eligible) return
    let active = true
    getStudentAttendanceQr(record.bookingId, record.sessionId)
      .then(res => { if (active) setQrState(res) })
      .catch(() => {
        if (active) {
          setQrState({ status: 'unavailable', reason: 'Could not load attendance QR.' })
        }
      })
    return () => { active = false }
  }, [eligibility.eligible, record.bookingId, record.sessionId])

  async function refreshQr() {
    if (!eligibility.eligible || refreshBusy) return
    setRefreshBusy(true)
    try {
      const res = await refreshStudentAttendanceQr(record.bookingId, record.sessionId)
      setQrState(res)
    } finally {
      setRefreshBusy(false)
    }
  }

  return (
    <div className="space-y-6">
      <button type="button" className={secondary} onClick={onBack}>
        <ArrowLeft size={16} aria-hidden="true" />
        Back to attendance records
      </button>

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                {exposureTypeLabel(record.exposureType)}
              </span>
              <Status value={record.attendanceStatus} />
            </div>
            <h3 className="mt-3 text-xl font-bold">{record.opportunityTitle}</h3>
            <p className="mt-1 text-sm text-slate-600">
              {record.industryName ?? `Industry #${record.industryId}`} · Ref {record.bookingReference}
            </p>
          </div>
          <div className="rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-sm">
            <p className="text-xs text-slate-500">Attendance eligibility</p>
            <p className="mt-1 font-semibold text-slate-900">
              {eligibility.eligible ? 'Eligible' : 'Not eligible'}
            </p>
          </div>
        </div>

        <dl className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <dt className="text-slate-500">Session schedule</dt>
            <dd className="mt-1 font-medium">
              {record.sessionStartAt ? dateTime(record.sessionStartAt) : record.sessionTitle ?? '—'}
            </dd>
          </div>
          <div>
            <dt className="text-slate-500">Verification method</dt>
            <dd className="mt-1 font-medium">{record.methodUsed ? humanize(record.methodUsed) : '—'}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Check-in timestamp</dt>
            <dd className="mt-1 font-medium">{record.checkInAt ? dateTime(record.checkInAt) : 'Not checked in'}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Check-out timestamp</dt>
            <dd className="mt-1 font-medium">{record.checkOutAt ? dateTime(record.checkOutAt) : 'Not checked out'}</dd>
          </div>
        </dl>
      </section>

      <AttendanceQrView
        title="Participant attendance QR"
        description="Present your backend-issued QR pass to the host industry supervisor for check-in or check-out."
        qrToken={qrState?.status === 'available' ? qrState.data : null}
        unavailableReason={qrState?.status === 'unavailable' ? qrState.reason : null}
        eligible={eligibility.eligible}
        ineligibilityReason={eligibility.reason}
        loading={eligibility.eligible && qrState === undefined}
        onRefresh={() => void refreshQr()}
        refreshBusy={refreshBusy}
      />
    </div>
  )
}

export default function StudentAttendancePanel({
  selectedBookingContext = null,
  onClearBookingContext,
  onViewBookings,
}: {
  selectedBookingContext?: Booking | null
  onClearBookingContext?: () => void
  onViewBookings?: () => void
}) {
  const [filters, setFilters] = useState<AttendanceFilterParams>(DEFAULT_FILTERS)
  const [revision] = useState(0)
  const [selectedRecord, setSelectedRecord] = useState<StudentAttendanceRecord | null>(null)
  const [contextQrState, setContextQrState] = useState<AttendanceServiceResult<AttendanceQrToken> | undefined>(undefined)

  const state = useStudentAttendance(filters, revision)
  const serviceResponse = state.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const records = pageData?.items ?? []

  const contextEligibility = selectedBookingContext
    ? isBookingEligibleForAttendance(selectedBookingContext.bookingStatus, selectedBookingContext.paymentStatus)
    : null

  useEffect(() => {
    if (!selectedBookingContext || !contextEligibility?.eligible || !selectedBookingContext.sessionId) {
      return
    }
    let active = true
    getStudentAttendanceQr(selectedBookingContext.id, selectedBookingContext.sessionId)
      .then(res => { if (active) setContextQrState(res) })
      .catch(() => {
        if (active) setContextQrState({ status: 'unavailable', reason: 'Could not load attendance QR.' })
      })
    return () => { active = false }
  }, [selectedBookingContext, contextEligibility?.eligible])

  if (selectedRecord) {
    return <StudentAttendanceDetail record={selectedRecord} onBack={() => setSelectedRecord(null)} />
  }

  return (
    <div className="space-y-6">
      {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

      {selectedBookingContext && contextEligibility && (
        <div className="space-y-4">
          <section className={panel + ' flex flex-wrap items-start justify-between gap-4 p-5'}>
            <div>
              <p className="text-xs font-semibold uppercase tracking-wide text-slate-500">
                Selected booking · {selectedBookingContext.bookingReference}
              </p>
              <h3 className="mt-1 text-lg font-semibold">{selectedBookingContext.opportunityTitle}</h3>
              <p className="mt-1 flex items-center gap-1.5 text-sm text-slate-600">
                <Calendar size={14} aria-hidden="true" />
                <span>
                  {selectedBookingContext.sessionStartAt
                    ? dateTime(selectedBookingContext.sessionStartAt)
                    : 'Session schedule pending'}
                </span>
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Status value={selectedBookingContext.bookingStatus} />
              {onClearBookingContext && (
                <button type="button" className={secondary} onClick={onClearBookingContext}>
                  Clear selection
                </button>
              )}
            </div>
          </section>

          <AttendanceQrView
            title="Booking attendance QR"
            description="Only confirmed and payment-settled bookings are eligible for QR attendance check-in."
            qrToken={contextQrState?.status === 'available' ? contextQrState.data : null}
            unavailableReason={
              contextEligibility.eligible
                ? (contextQrState?.status === 'unavailable'
                  ? contextQrState.reason
                  : !selectedBookingContext.sessionId
                    ? 'A scheduled session ID is required for attendance QR issuance.'
                    : null)
                : null
            }
            eligible={contextEligibility.eligible}
            ineligibilityReason={contextEligibility.reason}
            loading={contextEligibility.eligible && Boolean(selectedBookingContext.sessionId) && contextQrState === undefined}
          />
        </div>
      )}

      {!selectedBookingContext && (
        <section className={panel + ' flex flex-wrap items-center justify-between gap-4 p-5'}>
          <div>
            <h3 className="text-base font-semibold">Upcoming confirmed sessions & QR eligibility</h3>
            <p className="mt-1 text-sm text-slate-600">
              Cancelled, rejected, expired or unpaid bookings are excluded from attendance QR check-in.
            </p>
          </div>
          {onViewBookings && (
            <button type="button" className={secondary} onClick={onViewBookings}>
              View my bookings
            </button>
          )}
        </section>
      )}

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        <SelectFilter
          label="Exposure type"
          value={filters.exposureType}
          options={EXPOSURE_TYPES.map(item => item.value)}
          onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
        />
        <SelectFilter
          label="Attendance status"
          value={filters.attendanceStatus}
          options={ATTENDANCE_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, attendanceStatus: value, page: 0 }))}
        />
        {(filters.search || filters.exposureType || filters.attendanceStatus) && (
          <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
            Reset filters
          </button>
        )}
      </Filters>

      <Loading result={state}>
        <Table
          headers={[
            'Opportunity',
            'Exposure type',
            'Session',
            'Booking ref',
            'Eligibility',
            'Check-in',
            'Check-out',
            'Status',
            'Actions',
          ]}
          empty={
            apiUnavailable
              ? 'No attendance records can be loaded yet. Confirmed exposure sessions, QR tokens and check-in history will appear here once Developer 1 completes the Attendance APIs.'
              : 'No attendance records match these filters.'
          }
        >
          {!!records.length && records.map(item => {
            const eligibility = item.eligibleForAttendance
              ? isBookingEligibleForAttendance(item.bookingStatus, item.paymentStatus)
              : { eligible: false, reason: item.ineligibilityReason }
            return (
              <tr key={item.id} className="hover:bg-slate-50">
                <td className="min-w-44">
                  <p className="font-semibold text-slate-900">{item.opportunityTitle}</p>
                  <p className="text-xs text-slate-500">{item.industryName ?? `Industry #${item.industryId}`}</p>
                </td>
                <td>{exposureTypeLabel(item.exposureType)}</td>
                <td className="whitespace-nowrap">
                  {item.sessionStartAt ? dateTime(item.sessionStartAt) : item.sessionTitle ?? '—'}
                </td>
                <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
                <td>{eligibility.eligible ? 'Eligible' : 'Ineligible'}</td>
                <td className="whitespace-nowrap">{item.checkInAt ? dateTime(item.checkInAt) : '—'}</td>
                <td className="whitespace-nowrap">{item.checkOutAt ? dateTime(item.checkOutAt) : '—'}</td>
                <td><Status value={item.attendanceStatus} /></td>
                <td>
                  <button type="button" className={secondary} onClick={() => setSelectedRecord(item)}>
                    Details
                  </button>
                </td>
              </tr>
            )
          })}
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
