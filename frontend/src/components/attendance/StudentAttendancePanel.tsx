import { useEffect, useRef, useState } from 'react'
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
  getStudentAttendanceRecord,
  issueStudentAttendanceQr,
  listStudentAttendanceRecords,
  refreshStudentAttendanceQr,
} from '../../services/attendanceService'
import { formatApiError } from '../../services/serviceHelpers'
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
import QrVerificationPanel from './QrVerificationPanel'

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
      className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]"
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
  onSubmittedQr,
}: {
  record: StudentAttendanceRecord
  onBack: () => void
  onSubmittedQr: () => void
}) {
  const [detail, setDetail] = useState<StudentAttendanceRecord>(record)
  const [detailError, setDetailError] = useState('')
  const [qrState, setQrState] = useState<AttendanceServiceResult<AttendanceQrToken> | undefined>(undefined)
  const [qrBusy, setQrBusy] = useState(false)
  const [qrActionError, setQrActionError] = useState('')
  const [detailRevision, setDetailRevision] = useState(0)
  const mountedRef = useRef(true)
  const qrSeqRef = useRef(0)
  const qrLockRef = useRef(false)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  const liveMutationEligibility =
    detail.eligibleForAttendance
      ? isBookingEligibleForAttendance(detail.bookingStatus, detail.paymentStatus, undefined, {
        allowCompletedRead: false,
      })
      : { eligible: false, reason: detail.ineligibilityReason ?? 'This booking is not eligible for live QR attendance.' }

  const canIssueQr = liveMutationEligibility.eligible && detail.windowStatus !== 'FINALIZED' && detail.windowStatus !== 'CLOSED'

  useEffect(() => {
    let active = true
    getStudentAttendanceRecord(record.id)
      .then(fresh => {
        if (!active) return
        setDetail(fresh)
        setDetailError('')
      })
      .catch(failure => {
        if (!active) return
        setDetailError(formatApiError(failure, 'Showing summary record; full detail could not be refreshed.'))
      })
    return () => { active = false }
  }, [record.id, detailRevision])

  useEffect(() => {
    const seq = ++qrSeqRef.current
    if (!canIssueQr) return
    let active = true
    getStudentAttendanceQr(detail.bookingId, detail.sessionId)
      .then(res => {
        if (active && mountedRef.current && qrSeqRef.current === seq) {
          setQrState(res)
        }
      })
      .catch(failure => {
        if (active && mountedRef.current && qrSeqRef.current === seq) {
          setQrState({
            status: 'unavailable',
            reason: formatApiError(failure, 'Could not load attendance QR status.'),
          })
        }
      })
    return () => {
      active = false
    }
  }, [canIssueQr, detail.bookingId, detail.sessionId])

  async function handleGenerateQr() {
    if (!canIssueQr || qrBusy || qrLockRef.current) return
    qrLockRef.current = true
    const seq = ++qrSeqRef.current
    setQrBusy(true)
    setQrActionError('')
    try {
      const res = await issueStudentAttendanceQr(detail.bookingId, detail.sessionId)
      if (mountedRef.current && qrSeqRef.current === seq) {
        setQrState(res)
      }
    } catch (failure) {
      if (mountedRef.current && qrSeqRef.current === seq) {
        setQrActionError(formatApiError(failure, 'Could not generate participant QR pass.'))
      }
    } finally {
      qrLockRef.current = false
      if (mountedRef.current) {
        setQrBusy(false)
      }
    }
  }

  async function handleRefreshQr() {
    if (!canIssueQr || qrBusy || qrLockRef.current) return
    qrLockRef.current = true
    const seq = ++qrSeqRef.current
    setQrBusy(true)
    setQrActionError('')
    try {
      const res = await refreshStudentAttendanceQr(detail.bookingId, detail.sessionId)
      if (mountedRef.current && qrSeqRef.current === seq) {
        setQrState(res)
      }
    } catch (failure) {
      if (mountedRef.current && qrSeqRef.current === seq) {
        setQrActionError(formatApiError(failure, 'Could not refresh participant QR pass.'))
      }
    } finally {
      qrLockRef.current = false
      if (mountedRef.current) {
        setQrBusy(false)
      }
    }
  }

  return (
    <div className="space-y-6">
      <button type="button" className={secondary} onClick={onBack}>
        <ArrowLeft size={16} aria-hidden="true" />
        Back to attendance records
      </button>

      {detailError && <PendingNotice message={detailError} />}

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                {exposureTypeLabel(detail.exposureType)}
              </span>
              <Status value={detail.attendanceStatus} />
              <Status value={detail.windowStatus} />
            </div>
            <h3 className="mt-3 text-xl font-bold">{detail.opportunityTitle}</h3>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              {detail.industryName ?? `Industry #${detail.industryId}`} · Ref {detail.bookingReference}
              {detail.location ? ` · ${detail.location}` : ''}
            </p>
          </div>
          <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-4 py-3 text-sm">
            <p className="text-xs text-[var(--text-muted)]">Attendance state</p>
            <p className="mt-1 font-semibold text-[var(--text-primary)]">
              {detail.bookingStatus === 'COMPLETED'
                ? 'Completed (read-only history)'
                : liveMutationEligibility.eligible
                  ? 'Eligible for check-in/out'
                  : 'Ineligible for check-in'}
            </p>
          </div>
        </div>

        <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <dt className="text-[var(--text-muted)]">Session schedule</dt>
            <dd className="mt-1 font-medium">
              {detail.sessionStartAt ? dateTime(detail.sessionStartAt) : detail.sessionTitle ?? '—'}
            </dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Verification method</dt>
            <dd className="mt-1 font-medium">{detail.methodUsed ? humanize(detail.methodUsed) : '—'}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Check-in timestamp</dt>
            <dd className="mt-1 font-medium">{detail.checkInAt ? dateTime(detail.checkInAt) : 'Not checked in'}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Check-out / verification</dt>
            <dd className="mt-1 font-medium">
              {detail.verifiedAt
                ? `Verified ${dateTime(detail.verifiedAt)}`
                : detail.checkOutAt
                  ? `Checked out ${dateTime(detail.checkOutAt)}`
                  : 'Not checked out'}
            </dd>
          </div>
        </dl>
      </section>

      {qrActionError && (
        <div role="alert" className="rounded-xl border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
          {qrActionError}
        </div>
      )}

      {detail.bookingStatus === 'COMPLETED' || detail.windowStatus === 'FINALIZED' ? (
        <PendingNotice message="Attendance for this session is completed and locked. Historical timestamps and your audit trail remain preserved below." />
      ) : (
        <div className="grid gap-6 xl:grid-cols-2">
          <AttendanceQrView
            title="Participant attendance QR"
            description="Generate and present your personal QR pass to the host industry supervisor for check-in or check-out."
            qrToken={canIssueQr && qrState?.status === 'available' ? qrState.data : null}
            unavailableReason={qrState?.status === 'unavailable' ? qrState.reason : null}
            eligible={liveMutationEligibility.eligible}
            ineligibilityReason={liveMutationEligibility.reason}
            loading={canIssueQr && qrState === undefined}
            onGenerate={() => void handleGenerateQr()}
            generateLabel="Generate QR pass"
            onRefresh={() => void handleRefreshQr()}
            refreshLabel="Refresh QR pass"
            actionBusy={qrBusy}
            canMutate={canIssueQr}
          />

          <QrVerificationPanel
            mode="student"
            canVerify={canIssueQr}
            apiUnavailable={false}
            onVerified={() => {
              setDetailRevision(value => value + 1)
              onSubmittedQr()
            }}
          />
        </div>
      )}

      <section className="space-y-3">
        <h4 className="text-base font-semibold">Attendance audit history</h4>
        <Table
          headers={['Event', 'Previous status', 'New status', 'Method', 'Actor', 'Remarks', 'Timestamp']}
          empty="No attendance events have been recorded for this session yet."
        >
          {!!detail.auditHistory?.length && detail.auditHistory.map(entry => (
            <tr key={entry.id}>
              <td className="font-medium">{humanize(entry.eventType)}</td>
              <td>{entry.previousStatus ? <Status value={entry.previousStatus} /> : '—'}</td>
              <td><Status value={entry.newStatus} /></td>
              <td>{entry.methodUsed ? humanize(entry.methodUsed) : '—'}</td>
              <td>{entry.actorName}</td>
              <td>{entry.reason ?? '—'}</td>
              <td className="whitespace-nowrap">{dateTime(entry.occurredAt)}</td>
            </tr>
          ))}
        </Table>
      </section>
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
  const [revision, setRevision] = useState(0)
  const [selectedRecord, setSelectedRecord] = useState<StudentAttendanceRecord | null>(null)
  const [contextQrState, setContextQrState] = useState<AttendanceServiceResult<AttendanceQrToken> | undefined>(undefined)
  const [contextQrBusy, setContextQrBusy] = useState(false)
  const [contextQrError, setContextQrError] = useState('')
  const panelMountedRef = useRef(true)
  const contextQrSeqRef = useRef(0)
  const contextQrLockRef = useRef(false)

  useEffect(() => {
    panelMountedRef.current = true
    return () => {
      panelMountedRef.current = false
    }
  }, [])

  const state = useStudentAttendance(filters, revision)
  const serviceResponse = state.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const records = pageData?.items ?? []

  const contextEligibility = selectedBookingContext
    ? isBookingEligibleForAttendance(
      selectedBookingContext.bookingStatus,
      selectedBookingContext.paymentStatus,
      selectedBookingContext.pricingType,
      { allowCompletedRead: false },
    )
    : null

  useEffect(() => {
    const seq = ++contextQrSeqRef.current
    if (!selectedBookingContext || !contextEligibility?.eligible || !selectedBookingContext.sessionId) {
      return
    }
    let active = true
    getStudentAttendanceQr(selectedBookingContext.id, selectedBookingContext.sessionId)
      .then(res => {
        if (active && panelMountedRef.current && contextQrSeqRef.current === seq) {
          setContextQrState(res)
        }
      })
      .catch(failure => {
        if (active && panelMountedRef.current && contextQrSeqRef.current === seq) {
          setContextQrState({
            status: 'unavailable',
            reason: formatApiError(failure, 'Could not load attendance QR status.'),
          })
        }
      })
    return () => { active = false }
  }, [selectedBookingContext, contextEligibility?.eligible])

  async function handleContextIssueQr(refresh: boolean) {
    if (!selectedBookingContext?.sessionId || !contextEligibility?.eligible || contextQrBusy || contextQrLockRef.current) return
    contextQrLockRef.current = true
    const seq = ++contextQrSeqRef.current
    setContextQrBusy(true)
    setContextQrError('')
    try {
      const res = refresh
        ? await refreshStudentAttendanceQr(selectedBookingContext.id, selectedBookingContext.sessionId)
        : await issueStudentAttendanceQr(selectedBookingContext.id, selectedBookingContext.sessionId)
      if (panelMountedRef.current && contextQrSeqRef.current === seq) {
        setContextQrState(res)
      }
    } catch (failure) {
      if (panelMountedRef.current && contextQrSeqRef.current === seq) {
        setContextQrError(formatApiError(failure, 'Could not generate attendance QR pass.'))
      }
    } finally {
      contextQrLockRef.current = false
      if (panelMountedRef.current) {
        setContextQrBusy(false)
      }
    }
  }

  if (selectedRecord) {
    return (
      <StudentAttendanceDetail
        record={selectedRecord}
        onBack={() => setSelectedRecord(null)}
        onSubmittedQr={() => setRevision(value => value + 1)}
      />
    )
  }

  return (
    <div className="space-y-6">
      {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

      {selectedBookingContext && contextEligibility && (
        <div className="space-y-4">
          <section className={panel + ' flex flex-wrap items-start justify-between gap-4 p-5'}>
            <div>
              <p className="text-xs font-semibold uppercase tracking-wide text-[var(--text-muted)]">
                Selected booking · {selectedBookingContext.bookingReference}
              </p>
              <h3 className="mt-1 text-lg font-semibold">{selectedBookingContext.opportunityTitle}</h3>
              <p className="mt-1 flex items-center gap-1.5 text-sm text-[var(--text-muted)]">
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

          {contextQrError && (
            <div role="alert" className="rounded-xl border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
              {contextQrError}
            </div>
          )}

          <AttendanceQrView
            title="Booking participant QR pass"
            description="Only confirmed and payment-settled bookings are eligible for live attendance QR check-in."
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
            ineligibilityReason={
              selectedBookingContext.bookingStatus === 'COMPLETED'
                ? 'This booking is completed. Select its record in the table below to view your preserved attendance history.'
                : contextEligibility.reason
            }
            loading={contextEligibility.eligible && Boolean(selectedBookingContext.sessionId) && contextQrState === undefined}
            onGenerate={() => void handleContextIssueQr(false)}
            onRefresh={() => void handleContextIssueQr(true)}
            actionBusy={contextQrBusy}
            canMutate={contextEligibility.eligible && Boolean(selectedBookingContext.sessionId)}
          />
        </div>
      )}

      {!selectedBookingContext && (
        <section className={panel + ' flex flex-wrap items-center justify-between gap-4 p-5'}>
          <div>
            <h3 className="text-base font-semibold">Confirmed sessions & QR check-in</h3>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              Cancelled, rejected, expired or unsettled bookings are excluded from live QR attendance. Historical records remain viewable after booking completion.
            </p>
          </div>
          {onViewBookings && (
            <button type="button" className={secondary} onClick={onViewBookings}>
              View my bookings
            </button>
          )}
        </section>
      )}

      <QrVerificationPanel
        mode="student"
        canVerify={!apiUnavailable}
        apiUnavailable={apiUnavailable}
        onVerified={() => setRevision(value => value + 1)}
      />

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
              ? 'No attendance records could be loaded from the current backend.'
              : 'No attendance records match these filters.'
          }
        >
          {!!records.length && records.map(item => {
            const readEligibility = isBookingEligibleForAttendance(
              item.bookingStatus,
              item.paymentStatus,
              undefined,
              { allowCompletedRead: true },
            )
            return (
              <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
                <td className="min-w-44">
                  <p className="font-semibold text-[var(--text-primary)]">{item.opportunityTitle}</p>
                  <p className="text-xs text-[var(--text-muted)]">{item.industryName ?? `Industry #${item.industryId}`}</p>
                </td>
                <td>{exposureTypeLabel(item.exposureType)}</td>
                <td className="whitespace-nowrap">
                  {item.sessionStartAt ? dateTime(item.sessionStartAt) : item.sessionTitle ?? '—'}
                </td>
                <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
                <td>
                  {item.bookingStatus === 'COMPLETED'
                    ? 'Completed (History)'
                    : item.eligibleForAttendance && readEligibility.eligible
                      ? 'Eligible'
                      : 'Ineligible'}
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
