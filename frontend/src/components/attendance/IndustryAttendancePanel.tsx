import { useEffect, useState } from 'react'
import { CheckCircle2, ClipboardEdit, ShieldAlert, UserCheck, UserX } from 'lucide-react'
import {
  ActionDialog,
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
import type { Action } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  decideAttendanceCorrection,
  getIndustrySessionQr,
  getIndustrySessionRoster,
  listIndustryAttendanceOptions,
  updateManualAttendance,
} from '../../services/attendanceService'
import { ATTENDANCE_STATUSES } from '../../types/attendance'
import type {
  AttendanceFilterParams,
  AttendancePage,
  AttendanceQrToken,
  AttendanceServiceResult,
  IndustryAttendanceRosterItem,
  SessionAttendanceSummary,
} from '../../types/attendance'
import type { Booking } from '../../types/booking'
import type { Opportunity, OpportunitySession } from '../../types/opportunity'
import AttendanceQrView from './AttendanceQrView'
import AttendanceSummary from './AttendanceSummary'
import QrVerificationPanel from './QrVerificationPanel'

const DEFAULT_FILTERS: AttendanceFilterParams = {
  search: '',
  exposureType: '',
  attendanceStatus: '',
  departmentId: '',
  opportunityId: '',
  sessionId: '',
  page: 0,
  size: 20,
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

function useIndustryAttendanceState(
  selectedSessionId: string,
  filters: AttendanceFilterParams,
  revision: number,
) {
  const [options, setOptions] = useState<
    AttendanceServiceResult<{
      opportunities: Opportunity[]
      sessionsByOpportunity: Record<number, OpportunitySession[]>
    }> | undefined
  >(undefined)
  const [rosterState, setRosterState] = useState<
    AttendanceServiceResult<{
      summary: SessionAttendanceSummary
      roster: AttendancePage<IndustryAttendanceRosterItem>
    }> | undefined
  >(undefined)
  const [sessionQr, setSessionQr] = useState<AttendanceServiceResult<AttendanceQrToken> | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    const sessionNum = selectedSessionId ? Number(selectedSessionId) : null
    Promise.all([
      listIndustryAttendanceOptions(),
      getIndustrySessionRoster(sessionNum, filters),
      sessionNum ? getIndustrySessionQr(sessionNum) : Promise.resolve(undefined),
    ])
      .then(([optRes, rosterRes, qrRes]) => {
        if (!active) return
        setOptions(optRes)
        setRosterState(rosterRes)
        setSessionQr(qrRes)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [selectedSessionId, filters, revision, retryCount])

  return {
    data: options && rosterState ? { options, rosterState, sessionQr } : undefined,
    failed,
    retry: () => {
      setOptions(undefined)
      setRosterState(undefined)
      setSessionQr(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

export default function IndustryAttendancePanel({
  canVerify,
  canCorrect,
  selectedBookingContext = null,
  onClearBookingContext,
}: {
  canVerify: boolean
  canCorrect: boolean
  selectedBookingContext?: Booking | null
  onClearBookingContext?: () => void
}) {
  const [selectedOpportunityId, setSelectedOpportunityId] = useState(() =>
    selectedBookingContext ? String(selectedBookingContext.opportunityId) : '',
  )
  const [selectedSessionId, setSelectedSessionId] = useState(() =>
    selectedBookingContext?.sessionId ? String(selectedBookingContext.sessionId) : '',
  )
  const [filters, setFilters] = useState<AttendanceFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [dialogAction, setDialogAction] = useState<Action | null>(null)
  const [notice, setNotice] = useState('')

  const state = useIndustryAttendanceState(selectedSessionId, filters, revision)
  const optionsService = state.data?.options
  const rosterService = state.data?.rosterState
  const apiUnavailable = optionsService?.status === 'unavailable' || rosterService?.status === 'unavailable'

  const opportunities = optionsService?.status === 'available' ? optionsService.data.opportunities : []
  const sessions =
    optionsService?.status === 'available' && selectedOpportunityId
      ? (optionsService.data.sessionsByOpportunity[Number(selectedOpportunityId)] ?? [])
      : []

  const summary = rosterService?.status === 'available' ? rosterService.data.summary : null
  const rosterPage = rosterService?.status === 'available' ? rosterService.data.roster : null
  const rosterItems = rosterPage?.items ?? []

  return (
    <div className="space-y-6">
      {!canVerify && (
        <PendingNotice message="Your industry role has read-only attendance visibility. QR verification and attendance updates require Industry Administrator or Supervisor authority." />
      )}

      {selectedBookingContext && (
        <section className={panel + ' flex flex-wrap items-center justify-between gap-3 p-4 text-sm'}>
          <div>
            <span className="font-semibold text-slate-900">
              Booking context: {selectedBookingContext.bookingReference}
            </span>{' '}
            · {selectedBookingContext.opportunityTitle}
          </div>
          {onClearBookingContext && (
            <button type="button" className={secondary} onClick={onClearBookingContext}>
              Clear booking filter
            </button>
          )}
        </section>
      )}

      {notice && <p role="status" className="text-sm font-medium text-teal-800">{notice}</p>}

      {rosterService?.status === 'unavailable' && <PendingNotice message={rosterService.reason} />}

      <section className={panel + ' grid gap-4 p-5 sm:grid-cols-2'}>
        <label className="block text-sm font-medium">
          Opportunity
          <select
            className={field + ' mt-1'}
            value={selectedOpportunityId}
            onChange={event => {
              setSelectedOpportunityId(event.target.value)
              setSelectedSessionId('')
            }}
            disabled={opportunities.length === 0}
          >
            <option value="">
              {opportunities.length ? 'Select an opportunity' : 'No opportunities loaded yet'}
            </option>
            {opportunities.map(item => (
              <option key={item.id} value={item.id}>{item.title}</option>
            ))}
          </select>
        </label>

        <label className="block text-sm font-medium">
          Scheduled session
          <select
            className={field + ' mt-1'}
            value={selectedSessionId}
            onChange={event => setSelectedSessionId(event.target.value)}
            disabled={sessions.length === 0}
          >
            <option value="">
              {sessions.length ? 'Select a scheduled session' : 'No scheduled sessions loaded'}
            </option>
            {sessions.map(session => (
              <option key={session.id} value={session.id}>
                {session.title} ({dateTime(session.startAt)})
              </option>
            ))}
          </select>
        </label>
      </section>

      <AttendanceSummary summary={summary} available={rosterService?.status === 'available'} />

      <div className="grid gap-6 xl:grid-cols-2">
        <QrVerificationPanel
          selectedSessionId={selectedSessionId}
          canVerify={canVerify}
          apiUnavailable={apiUnavailable}
          onVerified={() => {
            setNotice('QR attendance verification recorded.')
            setRevision(value => value + 1)
          }}
        />

        <AttendanceQrView
          title="Host session QR challenge"
          description="Display a rotating backend-issued session QR when participants check in via session scan."
          qrToken={state.data?.sessionQr?.status === 'available' ? state.data.sessionQr.data : null}
          unavailableReason={
            selectedSessionId
              ? (state.data?.sessionQr?.status === 'unavailable' ? state.data.sessionQr.reason : null)
              : 'Select an active scheduled session to display its backend-issued QR challenge.'
          }
          eligible={Boolean(selectedSessionId)}
          ineligibilityReason="Select an active session to inspect session QR availability."
        />
      </div>

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        <SelectFilter
          label="Attendance status"
          value={filters.attendanceStatus}
          options={ATTENDANCE_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, attendanceStatus: value, page: 0 }))}
        />
        {(filters.search || filters.attendanceStatus) && (
          <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
            Reset filters
          </button>
        )}
      </Filters>

      <Loading result={state}>
        <Table
          headers={[
            'Participant',
            'College',
            'Booking ref',
            'Check-in',
            'Check-out',
            'Status',
            'Actions',
          ]}
          empty={
            apiUnavailable
              ? 'No confirmed participant roster can be loaded yet. Confirmed booking participants and attendance statuses will appear here once Developer 1 completes the Attendance APIs.'
              : 'No participants match these filters.'
          }
        >
          {!!rosterItems.length && rosterItems.map(item => (
            <tr key={item.id} className="hover:bg-slate-50">
              <td className="min-w-44">
                <p className="font-semibold text-slate-900">{item.studentName}</p>
                <p className="text-xs text-slate-500">{item.rollNumber ?? item.studentEmail}</p>
              </td>
              <td>
                <p>{item.collegeName ?? '—'}</p>
                {item.departmentName && <p className="text-xs text-slate-500">{item.departmentName}</p>}
              </td>
              <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
              <td className="whitespace-nowrap">{item.checkInAt ? dateTime(item.checkInAt) : '—'}</td>
              <td className="whitespace-nowrap">{item.checkOutAt ? dateTime(item.checkOutAt) : '—'}</td>
              <td>
                <Status value={item.attendanceStatus} />
                {item.correctionStatus && (
                  <p className="mt-1 text-xs text-slate-600">Correction: {item.correctionStatus}</p>
                )}
              </td>
              <td>
                <div className="flex flex-wrap gap-2">
                  {canVerify && (
                    <>
                      <button
                        type="button"
                        className={secondary}
                        disabled={apiUnavailable}
                        onClick={() =>
                          setDialogAction({
                            title: 'Mark participant present',
                            description: `Record manual check-in for ${item.studentName} (${item.bookingReference}).`,
                            run: async reason => {
                              const res = await updateManualAttendance(item.id, 'CHECKED_IN', reason)
                              if (res.status === 'unavailable') throw new Error(res.reason)
                            },
                          })
                        }
                      >
                        <UserCheck size={14} aria-hidden="true" />
                        Present
                      </button>
                      <button
                        type="button"
                        className={secondary}
                        disabled={apiUnavailable}
                        onClick={() =>
                          setDialogAction({
                            title: 'Mark participant absent',
                            description: `Mark ${item.studentName} absent for ${item.bookingReference}.`,
                            run: async reason => {
                              const res = await updateManualAttendance(item.id, 'ABSENT', reason)
                              if (res.status === 'unavailable') throw new Error(res.reason)
                            },
                          })
                        }
                      >
                        <UserX size={14} aria-hidden="true" />
                        Absent
                      </button>
                    </>
                  )}
                  {canCorrect && (
                    <button
                      type="button"
                      className={secondary}
                      disabled={apiUnavailable}
                      onClick={() =>
                        setDialogAction({
                          title: 'Verify / correct attendance',
                          description: `Record an authorized attendance verification or correction for ${item.studentName}.`,
                          run: async reason => {
                            const res = item.correctionStatus === 'REQUESTED'
                              ? await decideAttendanceCorrection(item.id, 'APPROVED', reason)
                              : await updateManualAttendance(item.id, 'VERIFIED', reason)
                            if (res.status === 'unavailable') throw new Error(res.reason)
                          },
                        })
                      }
                    >
                      {item.correctionStatus === 'REQUESTED'
                        ? <CheckCircle2 size={14} aria-hidden="true" />
                        : <ClipboardEdit size={14} aria-hidden="true" />}
                      {item.correctionStatus === 'REQUESTED' ? 'Approve correction' : 'Correct'}
                    </button>
                  )}
                </div>
              </td>
            </tr>
          ))}
        </Table>
        {rosterPage && (
          <Pagination
            data={rosterPage}
            onPage={nextPage => setFilters(prev => ({ ...prev, page: nextPage }))}
          />
        )}
      </Loading>

      {dialogAction && (
        <ActionDialog
          action={dialogAction}
          close={() => setDialogAction(null)}
          completed={() => {
            setDialogAction(null)
            setNotice('Attendance update recorded.')
            setRevision(value => value + 1)
          }}
        />
      )}
    </div>
  )
}
