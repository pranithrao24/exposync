import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import {
  ArrowLeft,
  CheckCircle2,
  ClipboardEdit,
  DoorClosed,
  DoorOpen,
  Lock,
  ShieldAlert,
  UserCheck,
  UserX,
} from 'lucide-react'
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
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  closeIndustryAttendanceWindow,
  decideAttendanceCorrection,
  finalizeIndustrySessionAttendance,
  generateIndustrySessionQr,
  getIndustrySessionRoster,
  listIndustryAttendanceOptions,
  openIndustryAttendanceWindow,
  regenerateIndustrySessionQr,
  revokeIndustrySessionQr,
  updateManualAttendance,
} from '../../services/attendanceService'
import { formatApiError } from '../../services/serviceHelpers'
import {
  ATTENDANCE_STATUSES,
  validateManualCorrectionInput,
} from '../../types/attendance'
import type {
  AttendanceCorrectionStatus,
  AttendanceFilterParams,
  AttendancePage,
  AttendanceQrToken,
  AttendanceServiceResult,
  AttendanceStatus,
  IndustryAttendanceRosterItem,
  SessionAttendanceSummary,
} from '../../types/attendance'
import type { Booking } from '../../types/booking'
import { EXPOSURE_TYPES } from '../../types/opportunity'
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

type ManualDialogConfig =
  | {
    kind: 'manual'
    participant: IndustryAttendanceRosterItem
    initialStatus: AttendanceStatus
  }
  | {
    kind: 'correction'
    participant: IndustryAttendanceRosterItem
    decision: Extract<AttendanceCorrectionStatus, 'APPROVED' | 'REJECTED'>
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

function AttendanceAuditModal({
  config,
  close,
  completed,
}: {
  config: ManualDialogConfig
  close: () => void
  completed: (updated: IndustryAttendanceRosterItem) => void
}) {
  const dialogRef = useRef<HTMLDialogElement>(null)
  const [targetStatus, setTargetStatus] = useState<AttendanceStatus>(
    config.kind === 'manual' ? config.initialStatus : config.participant.attendanceStatus,
  )
  const [reason, setReason] = useState('')
  const [touched, setTouched] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    dialogRef.current?.showModal()
  }, [])

  const validation = validateManualCorrectionInput(targetStatus, reason)

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setTouched(true)
    setError('')
    if (validation.reason || (config.kind === 'manual' && validation.targetStatus)) return

    setBusy(true)
    try {
      const response = config.kind === 'manual'
        ? await updateManualAttendance(config.participant.id, targetStatus, reason)
        : await decideAttendanceCorrection(config.participant.id, config.decision, reason)

      if (response.status === 'unavailable') {
        setError(response.reason)
        setBusy(false)
        return
      }
      completed(response.data)
    } catch (failure) {
      setError(formatApiError(failure, 'Could not save attendance update.'))
      setBusy(false)
    }
  }

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby="attendance-action-title"
      onCancel={event => {
        event.preventDefault()
        if (!busy) close()
      }}
      className="m-auto w-[calc(100%-2rem)] max-w-md max-h-[90dvh] overflow-y-auto rounded-xl border border-[var(--border-subtle)] p-6 text-[var(--text-primary)] shadow-2xl backdrop:bg-slate-950/50"
    >
      <h2 id="attendance-action-title" className="text-lg font-bold">
        {config.kind === 'manual'
          ? 'Manual attendance marking'
          : config.decision === 'APPROVED'
            ? 'Approve correction request'
            : 'Reject correction request'}
      </h2>
      <p className="mt-1 text-sm text-[var(--text-muted)]">
        {config.participant.studentName} · Ref {config.participant.bookingReference}
      </p>

      <form className="mt-4 space-y-4" onSubmit={event => void handleSubmit(event)} noValidate>
        {config.kind === 'manual' && (
          <label className="block text-sm font-medium">
            Target attendance status
            <select
              className={field + ' mt-1'}
              value={targetStatus}
              onChange={event => setTargetStatus(event.target.value as AttendanceStatus)}
              disabled={busy}
            >
              {ATTENDANCE_STATUSES.map(status => (
                <option key={status} value={status}>{humanize(status)}</option>
              ))}
            </select>
          </label>
        )}

        <label className="block text-sm font-medium">
          Audit reason (5–500 characters)
          <textarea
            rows={3}
            maxLength={500}
            className={field + ' mt-1'}
            value={reason}
            onChange={event => {
              setReason(event.target.value)
              setError('')
            }}
            onBlur={() => setTouched(true)}
            disabled={busy}
            placeholder="Describe the verification basis or supervisor instruction"
          />
          {touched && validation.reason && (
            <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{validation.reason}</span>
          )}
        </label>

        {error && <p role="alert" className="text-sm text-[var(--status-error-text)]">{error}</p>}

        <div className="flex justify-end gap-2">
          <button type="button" className={secondary} disabled={busy} onClick={close}>
            Cancel
          </button>
          <button type="submit" className={button} disabled={busy}>
            {busy ? 'Saving…' : 'Confirm'}
          </button>
        </div>
      </form>
    </dialog>
  )
}

function FinalizeAttendanceDialog({
  sessionLabel,
  busy,
  error,
  onConfirm,
  onCancel,
}: {
  sessionLabel: string
  busy: boolean
  error: string
  onConfirm: () => void
  onCancel: () => void
}) {
  const dialogRef = useRef<HTMLDialogElement>(null)

  useEffect(() => {
    dialogRef.current?.showModal()
  }, [])

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby="finalize-attendance-title"
      onCancel={event => {
        event.preventDefault()
        if (!busy) onCancel()
      }}
      className="m-auto w-[calc(100%-2rem)] max-w-lg max-h-[90dvh] overflow-y-auto rounded-xl border border-[var(--border-subtle)] p-6 text-[var(--text-primary)] shadow-2xl backdrop:bg-slate-950/50"
    >
      <h2 id="finalize-attendance-title" className="text-lg font-bold">Finalize session attendance</h2>
      <p className="mt-2 text-sm text-[var(--text-secondary)]">
        You are about to permanently finalize attendance for <span className="font-semibold">{sessionLabel}</span>.
      </p>
      <ul className="mt-3 list-disc space-y-1 pl-5 text-sm text-[var(--text-muted)]">
        <li>Attendance becomes immutable once finalized and active session/participant QR tokens are revoked.</li>
        <li>Remaining expected participants without check-in are marked absent.</li>
        <li>Participants with completed check-out are promoted to verified attendance; incomplete check-ins are preserved for audit without verification.</li>
        <li>Confirmed bookings on this session with settled eligibility transition to completed.</li>
      </ul>
      {error && <p role="alert" className="mt-3 text-sm text-[var(--status-error-text)]">{error}</p>}
      <div className="mt-5 flex justify-end gap-2">
        <button type="button" className={secondary} disabled={busy} onClick={onCancel}>
          Cancel
        </button>
        <button type="button" className={button} disabled={busy} onClick={onConfirm}>
          {busy ? 'Finalizing…' : 'Finalize attendance'}
        </button>
      </div>
    </dialog>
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
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    const sessionNum = selectedSessionId ? Number(selectedSessionId) : null
    Promise.all([
      listIndustryAttendanceOptions(),
      getIndustrySessionRoster(sessionNum, filters),
    ])
      .then(([optRes, rosterRes]) => {
        if (!active) return
        setOptions(optRes)
        setRosterState(rosterRes)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [selectedSessionId, filters, revision, retryCount])

  return {
    data: options && rosterState ? { options, rosterState } : undefined,
    failed,
    retry: () => {
      setOptions(undefined)
      setRosterState(undefined)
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
  const [dialogConfig, setDialogConfig] = useState<ManualDialogConfig | null>(null)
  const [finalizeModalOpen, setFinalizeModalOpen] = useState(false)
  const [finalizeBusy, setFinalizeBusy] = useState(false)
  const [finalizeError, setFinalizeError] = useState('')
  const [windowBusy, setWindowBusy] = useState(false)
  const [qrBusy, setQrBusy] = useState(false)
  const [sessionQrState, setSessionQrState] = useState<AttendanceQrToken | null>(null)
  const [inspectedItem, setInspectedItem] = useState<IndustryAttendanceRosterItem | null>(null)
  const [notice, setNotice] = useState('')
  const [actionError, setActionError] = useState('')
  const mountedRef = useRef(true)
  const selectedSessionRef = useRef(selectedSessionId)
  const qrSeqRef = useRef(0)
  const qrLockRef = useRef(false)
  const windowLockRef = useRef(false)

  useEffect(() => {
    selectedSessionRef.current = selectedSessionId
  }, [selectedSessionId])

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  const state = useIndustryAttendanceState(selectedSessionId, filters, revision)
  const optionsService = state.data?.options
  const rosterService = state.data?.rosterState
  const apiUnavailable = optionsService?.status === 'unavailable' || rosterService?.status === 'unavailable'

  const opportunities = optionsService?.status === 'available' ? optionsService.data.opportunities : []
  const sessions =
    optionsService?.status === 'available' && selectedOpportunityId
      ? (optionsService.data.sessionsByOpportunity[Number(selectedOpportunityId)] ?? [])
      : []

  const selectedSession = sessions.find(item => String(item.id) === selectedSessionId) ?? null
  const summary = rosterService?.status === 'available' ? rosterService.data.summary : null
  const windowStatus = summary?.windowStatus ?? 'NOT_OPENED'
  const isFinalized = Boolean(selectedSessionId && windowStatus === 'FINALIZED')
  const rosterPage = rosterService?.status === 'available' ? rosterService.data.roster : null
  const rosterItems = rosterPage?.items ?? []

  function clearFeedback() {
    setNotice('')
    setActionError('')
  }

  async function handleWindowAction(action: 'open' | 'close') {
    if (!selectedSessionId || !canVerify || windowBusy || windowLockRef.current) return
    windowLockRef.current = true
    clearFeedback()
    setWindowBusy(true)
    const targetSession = selectedSessionId
    try {
      const sessionNum = Number(targetSession)
      const windowData = action === 'open'
        ? await openIndustryAttendanceWindow(sessionNum)
        : await closeIndustryAttendanceWindow(sessionNum)
      if (!mountedRef.current) return
      if (action === 'close') {
        qrSeqRef.current += 1
        setSessionQrState(null)
      }
      setNotice(`Attendance window ${humanize(windowData.status).toLowerCase()} for ${windowData.opportunityTitle}.`)
      setRevision(value => value + 1)
    } catch (failure) {
      if (mountedRef.current) {
        setActionError(formatApiError(failure, `Could not ${action} attendance window.`))
      }
    } finally {
      windowLockRef.current = false
      if (mountedRef.current) {
        setWindowBusy(false)
      }
    }
  }

  async function handleFinalizeAttendance() {
    if (!selectedSessionId || !canCorrect || finalizeBusy || windowLockRef.current) return
    windowLockRef.current = true
    setFinalizeError('')
    setFinalizeBusy(true)
    try {
      const windowData = await finalizeIndustrySessionAttendance(Number(selectedSessionId))
      if (!mountedRef.current) return
      qrSeqRef.current += 1
      setSessionQrState(null)
      setFinalizeModalOpen(false)
      setNotice(`Attendance finalized for ${windowData.opportunityTitle}. Eligible bookings have been completed.`)
      setRevision(value => value + 1)
    } catch (failure) {
      if (mountedRef.current) {
        setFinalizeError(formatApiError(failure, 'Could not finalize session attendance.'))
      }
    } finally {
      windowLockRef.current = false
      if (mountedRef.current) {
        setFinalizeBusy(false)
      }
    }
  }

  async function handleSessionQrAction(action: 'generate' | 'regenerate' | 'revoke') {
    if (!selectedSessionId || !canVerify || qrBusy || qrLockRef.current) return
    qrLockRef.current = true
    clearFeedback()
    setQrBusy(true)
    const seq = ++qrSeqRef.current
    const targetSession = selectedSessionId
    try {
      const sessionNum = Number(targetSession)
      if (action === 'generate') {
        const res = await generateIndustrySessionQr(sessionNum)
        if (!mountedRef.current || qrSeqRef.current !== seq || selectedSessionRef.current !== targetSession) return
        if (res.status === 'unavailable') {
          setActionError(res.reason)
          return
        }
        setSessionQrState(res.data)
        setNotice('Session QR token generated. Display or share this pass for live check-in.')
      } else if (action === 'regenerate') {
        const tokenData = await regenerateIndustrySessionQr(sessionNum)
        if (!mountedRef.current || qrSeqRef.current !== seq || selectedSessionRef.current !== targetSession) return
        setSessionQrState(tokenData)
        setNotice('Session QR token regenerated and previous session tokens revoked.')
      } else {
        const tokenData = await revokeIndustrySessionQr(sessionNum)
        if (!mountedRef.current || qrSeqRef.current !== seq || selectedSessionRef.current !== targetSession) return
        setSessionQrState(tokenData)
        setNotice('Active session QR tokens revoked.')
      }
    } catch (failure) {
      if (mountedRef.current && qrSeqRef.current === seq) {
        setActionError(formatApiError(failure, `Could not ${action} session QR token.`))
      }
    } finally {
      qrLockRef.current = false
      if (mountedRef.current) {
        setQrBusy(false)
      }
    }
  }

  if (inspectedItem) {
    return (
      <div className="space-y-6">
        <button type="button" className={secondary} onClick={() => setInspectedItem(null)}>
          <ArrowLeft size={16} aria-hidden="true" />
          Back to attendance roster
        </button>

        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <Status value={inspectedItem.attendanceStatus} />
                {inspectedItem.correctionStatus && (
                  <Status value={inspectedItem.correctionStatus} />
                )}
              </div>
              <h3 className="mt-3 text-xl font-bold">{inspectedItem.studentName}</h3>
              <p className="mt-1 text-sm text-[var(--text-muted)]">
                {inspectedItem.collegeName ?? 'College'} · {inspectedItem.departmentName ?? 'Department'} · Ref {inspectedItem.bookingReference}
              </p>
            </div>
            <p className="text-sm text-[var(--text-muted)]">{inspectedItem.opportunityTitle}</p>
          </div>

          <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-[var(--text-muted)]">Verification method</dt>
              <dd className="mt-1 font-medium">{inspectedItem.methodUsed ? humanize(inspectedItem.methodUsed) : '—'}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Check-in</dt>
              <dd className="mt-1 font-medium">{inspectedItem.checkInAt ? dateTime(inspectedItem.checkInAt) : '—'}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Check-out</dt>
              <dd className="mt-1 font-medium">{inspectedItem.checkOutAt ? dateTime(inspectedItem.checkOutAt) : '—'}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Verified at</dt>
              <dd className="mt-1 font-medium">{inspectedItem.verifiedAt ? dateTime(inspectedItem.verifiedAt) : '—'}</dd>
            </div>
          </dl>

          {inspectedItem.correctionReason && (
            <div className="mt-4 border-t border-[var(--border-subtle)] pt-4 text-sm">
              <p className="font-semibold text-[var(--text-primary)]">Latest audit / correction remarks</p>
              <p className="mt-1 text-[var(--text-secondary)]">{inspectedItem.correctionReason}</p>
            </div>
          )}
        </section>

        <section className="space-y-3">
          <h4 className="text-base font-semibold">Participant attendance audit trail</h4>
          <Table
            headers={['Event', 'Previous status', 'New status', 'Method', 'Actor', 'Reason', 'Timestamp']}
            empty="No attendance audit events recorded for this participant yet."
          >
            {!!inspectedItem.auditHistory?.length && inspectedItem.auditHistory.map(entry => (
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

  return (
    <div className="space-y-6">
      {!canVerify && (
        <PendingNotice message="Your industry role has read-only attendance visibility. Window management, QR verification and manual updates require Industry Administrator or Supervisor authority." />
      )}

      {selectedBookingContext && (
        <section className={panel + ' flex flex-wrap items-center justify-between gap-3 p-4 text-sm'}>
          <div>
            <span className="font-semibold text-[var(--text-primary)]">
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

      {notice && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{notice}</p>}
      {actionError && (
        <div role="alert" className="rounded-xl border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
          {actionError}
        </div>
      )}

      {rosterService?.status === 'unavailable' && <PendingNotice message={rosterService.reason} />}

      <section className={panel + ' space-y-4 p-5'}>
        <div className="grid gap-4 sm:grid-cols-2">
          <label className="block text-sm font-medium">
            Opportunity
            <select
              className={field + ' mt-1'}
              value={selectedOpportunityId}
              onChange={event => {
                qrSeqRef.current += 1
                setSelectedOpportunityId(event.target.value)
                setSelectedSessionId('')
                setSessionQrState(null)
                clearFeedback()
              }}
              disabled={opportunities.length === 0}
            >
              <option value="">
                {opportunities.length ? 'All opportunities' : 'No opportunities loaded'}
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
              onChange={event => {
                qrSeqRef.current += 1
                setSelectedSessionId(event.target.value)
                setSessionQrState(null)
                clearFeedback()
              }}
              disabled={!selectedOpportunityId || sessions.length === 0}
            >
              <option value="">
                {sessions.length ? 'All sessions' : 'No scheduled sessions for selection'}
              </option>
              {sessions.map(session => (
                <option key={session.id} value={session.id}>
                  {session.title} ({dateTime(session.startAt)})
                </option>
              ))}
            </select>
          </label>
        </div>

        {selectedSessionId && (
          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-[var(--border-subtle)] pt-4">
            <div className="flex flex-wrap items-center gap-2 text-sm">
              <span className="font-medium text-[var(--text-secondary)]">Attendance window:</span>
              <Status value={windowStatus} />
              {selectedSession && (
                <span className="text-xs text-[var(--text-muted)]">
                  · Session state: {humanize(selectedSession.state)}
                </span>
              )}
            </div>

            {canVerify && !isFinalized && (
              <div className="flex flex-wrap gap-2">
                {(windowStatus === 'NOT_OPENED' || windowStatus === 'CLOSED') && (
                  <button
                    type="button"
                    className={button}
                    disabled={windowBusy || apiUnavailable}
                    onClick={() => void handleWindowAction('open')}
                  >
                    <DoorOpen size={15} aria-hidden="true" />
                    {windowStatus === 'CLOSED' ? 'Reopen window' : 'Open attendance window'}
                  </button>
                )}
                {windowStatus === 'OPEN' && (
                  <button
                    type="button"
                    className={secondary}
                    disabled={windowBusy || apiUnavailable}
                    onClick={() => void handleWindowAction('close')}
                  >
                    <DoorClosed size={15} aria-hidden="true" />
                    Close window
                  </button>
                )}
                {canCorrect && (windowStatus === 'OPEN' || windowStatus === 'CLOSED') && (
                  <button
                    type="button"
                    className={secondary}
                    disabled={windowBusy || finalizeBusy || apiUnavailable}
                    onClick={() => {
                      setFinalizeError('')
                      setFinalizeModalOpen(true)
                    }}
                  >
                    <Lock size={15} aria-hidden="true" />
                    Finalize session
                  </button>
                )}
              </div>
            )}
          </div>
        )}

        {isFinalized && (
          <PendingNotice message="Attendance for this session is FINALIZED and immutable. All QR issuance, check-in, and manual changes are locked." />
        )}
      </section>

      <AttendanceSummary
        summary={summary}
        available={rosterService?.status === 'available'}
        showWindowStatus={Boolean(selectedSessionId)}
      />

      <div className="grid gap-6 xl:grid-cols-2">
        <QrVerificationPanel
          mode="industry"
          selectedSessionId={selectedSessionId}
          canVerify={canVerify}
          apiUnavailable={apiUnavailable || isFinalized || (Boolean(selectedSessionId) && windowStatus !== 'OPEN')}
          onVerified={() => {
            setNotice('Participant QR attendance recorded.')
            setRevision(value => value + 1)
          }}
        />

        <AttendanceQrView
          title="Host session QR challenge"
          description="Open the session attendance window and generate a rotating SESSION_QR token for participating students."
          qrToken={
            !isFinalized
            && windowStatus === 'OPEN'
            && sessionQrState?.sessionId === Number(selectedSessionId)
              ? sessionQrState
              : null
          }
          unavailableReason={
            !selectedSessionId
              ? 'Select a scheduled session above to open attendance and generate its session QR challenge.'
              : isFinalized
                ? 'Attendance is finalized; session QR challenges are permanently disabled.'
                : windowStatus !== 'OPEN'
                  ? 'Open the session attendance window before generating a session QR token.'
                  : null
          }
          eligible={Boolean(selectedSessionId) && !isFinalized}
          ineligibilityReason="Select an active session to manage its session QR token."
          onGenerate={() => void handleSessionQrAction('generate')}
          generateLabel="Generate session QR"
          onRefresh={() => void handleSessionQrAction('regenerate')}
          refreshLabel="Regenerate session QR"
          onRevoke={() => void handleSessionQrAction('revoke')}
          actionBusy={qrBusy}
          canMutate={canVerify && Boolean(selectedSessionId) && windowStatus === 'OPEN' && !isFinalized}
        />
      </div>

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        {!selectedSessionId && (
          <SelectFilter
            label="Exposure type"
            value={filters.exposureType}
            options={EXPOSURE_TYPES.map(item => item.value)}
            onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
          />
        )}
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
              ? 'Industry attendance roster could not be loaded on the current backend.'
              : 'No confirmed eligible participants match these filters.'
          }
        >
          {!!rosterItems.length && rosterItems.map(item => {
            const rowLocked = isFinalized || (selectedSessionId ? windowStatus === 'NOT_OPENED' : false)
            return (
              <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
                <td className="min-w-44">
                  <p className="font-semibold text-[var(--text-primary)]">{item.studentName}</p>
                  <p className="text-xs text-[var(--text-muted)]">{item.rollNumber ?? item.studentEmail}</p>
                </td>
                <td>
                  <p>{item.collegeName ?? '—'}</p>
                  {item.departmentName && <p className="text-xs text-[var(--text-muted)]">{item.departmentName}</p>}
                </td>
                <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
                <td className="whitespace-nowrap">{item.checkInAt ? dateTime(item.checkInAt) : '—'}</td>
                <td className="whitespace-nowrap">{item.checkOutAt ? dateTime(item.checkOutAt) : '—'}</td>
                <td>
                  <Status value={item.attendanceStatus} />
                  {item.correctionStatus && (
                    <p className="mt-1 text-xs text-[var(--text-muted)]">Correction: {item.correctionStatus}</p>
                  )}
                </td>
                <td>
                  <div className="flex flex-wrap gap-2">
                    <button type="button" className={secondary} onClick={() => setInspectedItem(item)}>
                      Audit log
                    </button>
                    {canVerify && (
                      <>
                        <button
                          type="button"
                          className={secondary}
                          disabled={apiUnavailable || rowLocked}
                          onClick={() =>
                            setDialogConfig({
                              kind: 'manual',
                              participant: item,
                              initialStatus: 'CHECKED_IN',
                            })
                          }
                        >
                          <UserCheck size={14} aria-hidden="true" />
                          Check in
                        </button>
                        <button
                          type="button"
                          className={secondary}
                          disabled={apiUnavailable || rowLocked}
                          onClick={() =>
                            setDialogConfig({
                              kind: 'manual',
                              participant: item,
                              initialStatus: 'ABSENT',
                            })
                          }
                        >
                          <UserX size={14} aria-hidden="true" />
                          Absent
                        </button>
                        <button
                          type="button"
                          className={secondary}
                          disabled={apiUnavailable || rowLocked}
                          onClick={() =>
                            setDialogConfig({
                              kind: 'manual',
                              participant: item,
                              initialStatus: item.attendanceStatus,
                            })
                          }
                        >
                          <ClipboardEdit size={14} aria-hidden="true" />
                          Update
                        </button>
                      </>
                    )}
                    {canCorrect && item.correctionStatus === 'REQUESTED' && (
                      <>
                        <button
                          type="button"
                          className={secondary}
                          disabled={apiUnavailable || rowLocked}
                          onClick={() =>
                            setDialogConfig({
                              kind: 'correction',
                              participant: item,
                              decision: 'APPROVED',
                            })
                          }
                        >
                          <CheckCircle2 size={14} aria-hidden="true" />
                          Approve correction
                        </button>
                        <button
                          type="button"
                          className={secondary}
                          disabled={apiUnavailable || rowLocked}
                          onClick={() =>
                            setDialogConfig({
                              kind: 'correction',
                              participant: item,
                              decision: 'REJECTED',
                            })
                          }
                        >
                          Reject correction
                        </button>
                      </>
                    )}
                  </div>
                </td>
              </tr>
            )
          })}
        </Table>
        {rosterPage && (
          <Pagination
            data={rosterPage}
            onPage={nextPage => setFilters(prev => ({ ...prev, page: nextPage }))}
          />
        )}
      </Loading>

      {dialogConfig && (
        <AttendanceAuditModal
          config={dialogConfig}
          close={() => setDialogConfig(null)}
          completed={updated => {
            setDialogConfig(null)
            setNotice(`Updated attendance for ${updated.studentName} to ${humanize(updated.attendanceStatus)}.`)
            setRevision(value => value + 1)
          }}
        />
      )}

      {finalizeModalOpen && selectedSessionId && (
        <FinalizeAttendanceDialog
          sessionLabel={
            selectedSession
              ? `${selectedSession.title} (${dateTime(selectedSession.startAt)})`
              : `Session #${selectedSessionId}`
          }
          busy={finalizeBusy}
          error={finalizeError}
          onConfirm={() => void handleFinalizeAttendance()}
          onCancel={() => setFinalizeModalOpen(false)}
        />
      )}
    </div>
  )
}
