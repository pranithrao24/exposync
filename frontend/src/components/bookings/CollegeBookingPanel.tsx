import { lazy, useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, CalendarCheck, CreditCard, Plus, ShieldAlert } from 'lucide-react'
import { RouteLoadGuard } from '../RouteLoadGuard'
import {
  ActionDialog,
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
import type { Action } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  cancelBooking,
  fetchApprovedCollegeStudents,
  fetchCollegeDepartmentsForBooking,
  getCollegeBooking,
  isBookingConflictError,
  isUncertainBookingOutcomeError,
  listCollegeBookings,
  recoverCollegeBookingAfterUncertainOutcome,
  submitCollegeBooking,
  submitCollegeDraftBooking,
  updateCollegeBookingParticipants,
} from '../../services/bookingService'
import { formatApiError } from '../../services/serviceHelpers'
import {
  BOOKING_STATUSES,
  DEFAULT_COLLEGE_BOOKING_FORM,
  PAYMENT_STATUSES,
  calculateEstimatedTotal,
  filterStudentIdsByDepartment,
  validateCollegeBookingForm,
} from '../../types/booking'
import type {
  ApprovedCollegeStudent,
  Booking,
  BookingFilterParams,
  BookingPage,
  BookingServiceResult,
  CollegeBookingFormValues,
} from '../../types/booking'
import {
  EXPOSURE_TYPES,
  exposureTypeLabel,
  filterEligibleBookingSessions,
  resolveInitialSessionSelection,
} from '../../types/opportunity'
import type { Opportunity, OpportunitySession } from '../../types/opportunity'
import type { CollegeDepartmentOption } from '../../types/request'
import { useOpportunitySessions } from '../opportunities/useOpportunitySessions'
import BookingConfirmationView from './BookingConfirmationView'

const PaymentSummaryPanel = lazy(() => import('../payments/PaymentSummaryPanel'))

type SubTab = 'history' | 'create' | 'payments'

const DEFAULT_FILTERS: BookingFilterParams = {
  search: '',
  exposureType: '',
  bookingStatus: '',
  paymentStatus: '',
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

function useCollegeBookingResources(filters: BookingFilterParams, revision: number) {
  const [data, setData] = useState<{
    bookings: BookingServiceResult<BookingPage>
    departments: CollegeDepartmentOption[]
    departmentsError: boolean
    students: ApprovedCollegeStudent[]
    studentsError: boolean
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listCollegeBookings(filters),
      fetchCollegeDepartmentsForBooking()
        .then(items => ({ items: items.filter(item => item.active), error: false }))
        .catch(() => ({ items: [] as CollegeDepartmentOption[], error: true })),
      fetchApprovedCollegeStudents()
        .then(items => ({ items, error: false }))
        .catch(() => ({ items: [] as ApprovedCollegeStudent[], error: true })),
    ])
      .then(([bookings, deptRes, studentRes]) => {
        if (!active) return
        setData({
          bookings,
          departments: deptRes.items,
          departmentsError: deptRes.error,
          students: studentRes.items,
          studentsError: studentRes.error,
        })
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

function CreateCollegeBookingForm({
  canManageBookings,
  selectedOpportunity,
  selectedSession,
  availableSessions,
  departments,
  departmentsError,
  students,
  studentsError,
  apiUnavailable,
  onClearSelection,
  onBrowseOpportunities,
  onSubmitted,
  onCancel,
}: {
  canManageBookings: boolean
  selectedOpportunity: Opportunity | null
  selectedSession: OpportunitySession | null
  availableSessions: OpportunitySession[]
  departments: CollegeDepartmentOption[]
  departmentsError: boolean
  students: ApprovedCollegeStudent[]
  studentsError: boolean
  apiUnavailable: boolean
  onClearSelection: () => void
  onBrowseOpportunities: () => void
  onSubmitted: (message?: string) => void
  onCancel: () => void
}) {
  const [values, setValues] = useState<CollegeBookingFormValues>(() => ({
    ...DEFAULT_COLLEGE_BOOKING_FORM,
    opportunityId: selectedOpportunity ? String(selectedOpportunity.id) : '',
    sessionId: selectedSession ? String(selectedSession.id) : '',
  }))
  const [touched, setTouched] = useState<Record<string, boolean>>({})
  const [showAllErrors, setShowAllErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)
  const submittingRef = useRef(false)

  const {
    sessions: loadedSessions,
    loading: sessionsLoading,
    error: sessionsError,
    retry: retrySessions,
  } = useOpportunitySessions('college', selectedOpportunity, availableSessions)

  const eligibleSessions = filterEligibleBookingSessions(loadedSessions, selectedOpportunity?.id)
  const autoSessionId = resolveInitialSessionSelection(
    eligibleSessions,
    selectedSession,
    selectedOpportunity?.id,
  )
  const effectiveSessionId = values.sessionId && eligibleSessions.some(item => String(item.id) === values.sessionId)
    ? values.sessionId
    : autoSessionId
  const effectiveValues: CollegeBookingFormValues = effectiveSessionId === values.sessionId
    ? values
    : { ...values, sessionId: effectiveSessionId }

  const activeSession = eligibleSessions.find(item => String(item.id) === effectiveValues.sessionId) ?? null
  const remainingCapacity = activeSession
    ? Math.max(0, activeSession.capacity - activeSession.bookedCount)
    : null

  const pricingType = activeSession?.pricingType ?? selectedOpportunity?.pricingType ?? 'FREE'
  const perParticipantFee = activeSession?.price ?? selectedOpportunity?.basePrice ?? 0
  const currency = activeSession?.currency ?? selectedOpportunity?.currency ?? 'INR'
  const numericCount = Number(effectiveValues.participantCount)
  const validCount = Number.isInteger(numericCount) && numericCount > 0 ? numericCount : 0
  const estimatedTotal = pricingType === 'FREE' ? 0 : calculateEstimatedTotal(perParticipantFee, validCount)

  const filteredStudents = effectiveValues.departmentId
    ? students.filter(student => String(student.departmentId ?? '') === effectiveValues.departmentId)
    : students

  const hasDepartments = departments.length > 0
  const errors = validateCollegeBookingForm(effectiveValues, {
    requireOpportunity: Boolean(selectedOpportunity),
    requireSession: Boolean(selectedOpportunity),
    hasDepartmentOptions: hasDepartments,
    remainingSessionCapacity: remainingCapacity,
    eligibleSessionIds: eligibleSessions.map(item => item.id),
  })
  const hasErrors = Object.keys(errors).length > 0
  const writeDisabled =
    !canManageBookings
    || apiUnavailable
    || busy
    || !selectedOpportunity
    || sessionsLoading
    || Boolean(sessionsError)
    || eligibleSessions.length === 0

  function setField<K extends keyof CollegeBookingFormValues>(key: K, nextValue: CollegeBookingFormValues[K]) {
    setValues(prev => ({ ...prev, [key]: nextValue }))
    setValidationNotice('')
    setSubmitError('')
  }

  function markTouched(key: string) {
    setTouched(prev => ({ ...prev, [key]: true }))
  }

  function visibleError(key: keyof typeof errors) {
    return (showAllErrors || touched[key]) ? errors[key] : undefined
  }

  function toggleStudent(studentId: number) {
    setValues(prev => {
      const exists = prev.selectedStudentIds.includes(studentId)
      const nextSelected = exists
        ? prev.selectedStudentIds.filter(id => id !== studentId)
        : [...prev.selectedStudentIds, studentId]
      return {
        ...prev,
        selectedStudentIds: nextSelected,
      }
    })
    setValidationNotice('')
  }

  function validateNow() {
    setShowAllErrors(true)
    setSubmitError('')
    if (hasErrors || !selectedOpportunity) {
      setValidationNotice(
        !selectedOpportunity
          ? 'Select a published opportunity from the Opportunities catalog before submitting.'
          : 'Fix the highlighted booking fields below.',
      )
    } else {
      setValidationNotice(
        apiUnavailable
          ? 'All booking fields are valid. Submission remains disabled until the College Booking API is implemented.'
          : 'All booking fields are valid.',
      )
    }
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setShowAllErrors(true)
    setValidationNotice('')
    setSubmitError('')
    if (hasErrors || writeDisabled || submittingRef.current) return

    submittingRef.current = true
    setBusy(true)
    try {
      const response = await submitCollegeBooking(effectiveValues)
      if (response.status === 'unavailable') {
        setSubmitError(response.reason)
        return
      }
      onSubmitted('College booking submitted.')
    } catch (failure) {
      if (isUncertainBookingOutcomeError(failure)) {
        const recovery = await recoverCollegeBookingAfterUncertainOutcome(effectiveValues)
        if (recovery.status === 'recovered') {
          onSubmitted(
            `Request timed out on the client, but booking ${recovery.booking.bookingReference} was created and confirmed in Booking History.`,
          )
          return
        }
        setSubmitError(
          recovery.status === 'ambiguous'
            ? 'The booking request timed out and multiple matching bookings exist. Refresh Booking History before retrying.'
            : 'The booking request timed out and its outcome is uncertain — it may have succeeded on the server. Refresh Booking History before retrying.',
        )
        return
      }

      if (isBookingConflictError(failure)) {
        const baseMessage = formatApiError(
          failure,
          'This request conflicts with current capacity or an existing booking.',
        )
        const recovery = await recoverCollegeBookingAfterUncertainOutcome(effectiveValues)
        if (recovery.status === 'recovered') {
          setSubmitError(
            `${baseMessage} A matching booking (${recovery.booking.bookingReference}, status: ${recovery.booking.bookingStatus}) already exists in Booking History.`,
          )
          return
        }
        setSubmitError(`${baseMessage} Refresh Booking History to verify existing bookings.`)
        return
      }

      setSubmitError(formatApiError(failure, 'The booking could not be created. Review session capacity and try again.'))
    } finally {
      submittingRef.current = false
      setBusy(false)
    }
  }

  return (
    <div className="max-w-5xl space-y-5">
      {!canManageBookings && (
        <PendingNotice message="Your role does not have permission to create industrial bookings." />
      )}
      {canManageBookings && apiUnavailable && (
        <PendingNotice message="College booking submission is disabled until Developer 1 implements the College Booking APIs. Client-side validation and department/student lookup are active." />
      )}

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h3 className="text-lg font-semibold">Selected opportunity & host industry</h3>
            {selectedOpportunity ? (
              <div className="mt-2 space-y-1 text-sm">
                <p className="font-semibold text-[var(--text-primary)]">{selectedOpportunity.title}</p>
                <p className="text-[var(--text-muted)]">
                  {selectedOpportunity.industryName ?? `Industry #${selectedOpportunity.industryId}`} ·{' '}
                  {exposureTypeLabel(selectedOpportunity.exposureType)}
                </p>
                <p className="text-xs text-[var(--text-muted)]">
                  Pricing: {pricingType === 'FREE' ? 'Free' : `${currency} ${perParticipantFee.toLocaleString()} per participant`}
                </p>
              </div>
            ) : (
              <p className="mt-2 text-sm text-[var(--text-muted)]">
                No opportunity selected yet. Browse Opportunities to pick a published program and scheduled session.
              </p>
            )}
          </div>
          <div className="flex flex-wrap gap-2">
            <button type="button" className={secondary} onClick={onBrowseOpportunities}>
              Browse opportunities
            </button>
            {selectedOpportunity && (
              <button type="button" className={secondary} onClick={onClearSelection}>
                Clear selection
              </button>
            )}
          </div>
        </div>
      </section>

      <form className={panel + ' space-y-5 p-6'} onSubmit={event => void handleSubmit(event)} noValidate>
        <h3 className="text-lg font-semibold">College booking configuration</h3>

        <div className="grid gap-4 sm:grid-cols-2">
          <label className="block text-sm font-medium sm:col-span-2">
            Scheduled session
            <select
              className={field + ' mt-1'}
              name="sessionId"
              value={effectiveValues.sessionId}
              onChange={event => setField('sessionId', event.target.value)}
              onBlur={() => markTouched('sessionId')}
              disabled={!canManageBookings || sessionsLoading || eligibleSessions.length === 0 || busy}
              aria-invalid={Boolean(visibleError('sessionId'))}
            >
              <option value="">
                {sessionsLoading
                  ? 'Loading scheduled sessions…'
                  : eligibleSessions.length
                    ? 'Select a scheduled session'
                    : 'No open scheduled sessions available'}
              </option>
              {eligibleSessions.map(session => {
                const seatsLeft = Math.max(0, session.capacity - session.bookedCount)
                return (
                  <option key={session.id} value={session.id}>
                    {session.title} ({dateTime(session.startAt)} · {seatsLeft}/{session.capacity} seats left)
                  </option>
                )
              })}
            </select>
            {sessionsError && (
              <div role="alert" className="mt-2 flex flex-wrap items-center gap-2 text-xs text-[var(--status-error-text)]">
                <span>{sessionsError}</span>
                <button type="button" className={secondary} onClick={retrySessions}>
                  Retry loading sessions
                </button>
              </div>
            )}
            {!sessionsLoading && !sessionsError && selectedOpportunity && eligibleSessions.length === 0 && (
              <span className="mt-1 block text-xs text-[var(--status-warning-text)]">
                No open scheduled sessions with available capacity were found for this opportunity.
              </span>
            )}
            {activeSession && (
              <span className="mt-1 block text-xs text-[var(--text-muted)]">
                Remaining session capacity: {remainingCapacity} of {activeSession.capacity} seats.
              </span>
            )}
            {visibleError('sessionId') && (
              <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('sessionId')}</span>
            )}
          </label>

          {hasDepartments ? (
            <label className="block text-sm font-medium">
              College department
              <select
                className={field + ' mt-1'}
                name="departmentId"
                value={values.departmentId}
                onChange={event => {
                  const nextDeptId = event.target.value
                  const dept = departments.find(item => String(item.id) === nextDeptId)
                  setValues(prev => ({
                    ...prev,
                    departmentId: nextDeptId,
                    departmentName: dept?.name ?? '',
                    selectedStudentIds: filterStudentIdsByDepartment(prev.selectedStudentIds, students, nextDeptId),
                  }))
                  setValidationNotice('')
                }}
                onBlur={() => markTouched('departmentId')}
                disabled={!canManageBookings || busy}
                aria-invalid={Boolean(visibleError('departmentId'))}
              >
                <option value="">Select active college department</option>
                {departments.map(dept => (
                  <option key={dept.id} value={dept.id}>{dept.name}</option>
                ))}
              </select>
              {visibleError('departmentId') && (
                <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('departmentId')}</span>
              )}
            </label>
          ) : (
            <label className="block text-sm font-medium">
              Department or academic program
              <input
                className={field + ' mt-1'}
                name="departmentName"
                maxLength={120}
                value={values.departmentName}
                onChange={event => setField('departmentName', event.target.value)}
                onBlur={() => markTouched('departmentName')}
                disabled={!canManageBookings || busy}
                aria-invalid={Boolean(visibleError('departmentName'))}
                placeholder="e.g. Computer Science"
              />
              {departmentsError && (
                <span className="mt-1 block text-xs text-[var(--text-muted)]">
                  Departments endpoint unavailable; enter academic program manually.
                </span>
              )}
              {visibleError('departmentName') && (
                <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('departmentName')}</span>
              )}
            </label>
          )}

          <label className="block text-sm font-medium">
            Number of participants
            <input
              type="number"
              min={1}
              max={500}
              step={1}
              className={field + ' mt-1'}
              name="participantCount"
              value={values.participantCount}
              onChange={event => setField('participantCount', event.target.value)}
              onBlur={() => markTouched('participantCount')}
              disabled={!canManageBookings || busy}
              aria-invalid={Boolean(visibleError('participantCount'))}
            />
            {visibleError('participantCount') && (
              <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('participantCount')}</span>
            )}
          </label>
        </div>

        <section className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h4 className="text-sm font-semibold text-[var(--text-primary)]">Student selection / nomination</h4>
              <p className="text-xs text-[var(--text-muted)]">
                Verified & approved students loaded from your college directory ({filteredStudents.length} available).
              </p>
            </div>
            {values.selectedStudentIds.length > 0 && (
              <button
                type="button"
                className={secondary}
                onClick={() => setField('participantCount', String(values.selectedStudentIds.length))}
              >
                Match participant count ({values.selectedStudentIds.length})
              </button>
            )}
          </div>

          {studentsError ? (
            <p className="mt-3 text-xs text-[var(--text-muted)]">
              Approved student directory could not be loaded right now. You can still specify total participant count.
            </p>
          ) : filteredStudents.length === 0 ? (
            <p className="mt-3 text-xs text-[var(--text-muted)]">
              No approved students match the current department filter.
            </p>
          ) : (
            <div className="mt-3 max-h-48 space-y-2 overflow-y-auto rounded border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-3">
              {filteredStudents.map(student => (
                <label key={student.id} className="flex items-center justify-between gap-3 text-sm">
                  <span className="flex items-center gap-2">
                    <input
                      type="checkbox"
                      checked={values.selectedStudentIds.includes(student.id)}
                      onChange={() => toggleStudent(student.id)}
                      disabled={!canManageBookings || busy}
                    />
                    <span className="font-medium text-[var(--text-primary)]">{student.name}</span>
                    <span className="text-xs text-[var(--text-muted)]">{student.rollNumber ?? student.email}</span>
                  </span>
                  <span className="text-xs text-[var(--text-muted)]">{student.departmentName ?? 'Unassigned'}</span>
                </label>
              ))}
            </div>
          )}
          {visibleError('selectedStudentIds') && (
            <p role="alert" className="mt-2 text-xs text-[var(--status-error-text)]">{visibleError('selectedStudentIds')}</p>
          )}
        </section>

        <label className="block text-sm font-medium">
          Additional requirements (optional)
          <textarea
            className={field + ' mt-1'}
            name="additionalRequirements"
            rows={3}
            maxLength={1000}
            value={values.additionalRequirements}
            onChange={event => setField('additionalRequirements', event.target.value)}
            onBlur={() => markTouched('additionalRequirements')}
            disabled={!canManageBookings || busy}
            aria-invalid={Boolean(visibleError('additionalRequirements'))}
            placeholder="Faculty escort details, transport timing or equipment prerequisites."
          />
          {visibleError('additionalRequirements') && (
            <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('additionalRequirements')}</span>
          )}
        </label>

        <section className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4">
          <h4 className="text-sm font-semibold text-[var(--text-primary)]">Booking fee & review summary</h4>
          <dl className="mt-3 grid gap-4 text-sm sm:grid-cols-4">
            <div>
              <dt className="text-[var(--text-muted)]">Participants</dt>
              <dd className="mt-1 font-medium">{validCount || '—'}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Per-participant fee</dt>
              <dd className="mt-1 font-medium">
                {pricingType === 'FREE' ? 'Free' : `${currency} ${perParticipantFee.toLocaleString()}`}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Estimated total</dt>
              <dd className="mt-1 font-bold text-[var(--text-primary)]">
                {pricingType === 'FREE' ? 'Free' : `${currency} ${estimatedTotal.toLocaleString()}`}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Selected students</dt>
              <dd className="mt-1 font-medium">{values.selectedStudentIds.length}</dd>
            </div>
          </dl>
          <p className="mt-2 text-xs text-[var(--text-muted)]">
            Client-side fee estimate only. Authoritative capacity and total amount are confirmed by the backend upon submission.
          </p>

          <label className="mt-3 flex items-start gap-3 text-sm">
            <input
              type="checkbox"
              className="mt-1"
              checked={values.submitImmediately}
              onChange={event => setField('submitImmediately', event.target.checked)}
              disabled={!canManageBookings || busy}
            />
            <span>
              Submit immediately and reserve {validCount || 1} seat(s). Uncheck to save as a draft without reserving session capacity yet.
            </span>
          </label>

          <label className="mt-4 flex items-start gap-3 text-sm">
            <input
              type="checkbox"
              className="mt-1"
              checked={values.reviewConfirmed}
              onChange={event => setField('reviewConfirmed', event.target.checked)}
              onBlur={() => markTouched('reviewConfirmed')}
              disabled={!canManageBookings || busy}
            />
            <span>I have reviewed the participant count, department assignment and estimated booking fee.</span>
          </label>
          {visibleError('reviewConfirmed') && (
            <p role="alert" className="mt-1 text-xs text-[var(--status-error-text)]">{visibleError('reviewConfirmed')}</p>
          )}
        </section>

        {validationNotice && (
          <p role="status" className={`text-sm ${hasErrors || !selectedOpportunity ? 'text-[var(--status-error-text)]' : 'text-[var(--accent-primary)]'}`}>
            {validationNotice}
          </p>
        )}
        {submitError && <p role="alert" className="text-sm text-[var(--status-error-text)]">{submitError}</p>}

        <div className="flex flex-wrap items-center gap-3">
          <button type="submit" className={button} disabled={writeDisabled}>
            <CalendarCheck size={16} aria-hidden="true" />
            {busy ? 'Submitting…' : 'Submit college booking'}
          </button>
          {canManageBookings && (
            <button type="button" className={secondary} onClick={validateNow} disabled={busy}>
              Validate booking
            </button>
          )}
          <button type="button" className={secondary} onClick={onCancel} disabled={busy}>
            Back to history
          </button>
        </div>
      </form>
    </div>
  )
}

export default function CollegeBookingPanel({
  canManageBookings,
  canSettlePayments,
  selectedOpportunity,
  selectedSession,
  availableSessions,
  onClearSelection,
  onBrowseOpportunities,
  onOpenAttendance,
  onOpenAssessments,
}: {
  canManageBookings: boolean
  canSettlePayments: boolean
  selectedOpportunity: Opportunity | null
  selectedSession: OpportunitySession | null
  availableSessions: OpportunitySession[]
  onClearSelection: () => void
  onBrowseOpportunities: () => void
  onOpenAttendance?: (booking: Booking) => void
  onOpenAssessments?: (booking: Booking) => void
}) {
  const [tab, setTab] = useState<SubTab>(() => (selectedOpportunity ? 'create' : 'history'))
  const [filters, setFilters] = useState<BookingFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedBooking, setSelectedBooking] = useState<Booking | null>(null)
  const [paymentBooking, setPaymentBooking] = useState<Booking | null>(null)
  const [dialogAction, setDialogAction] = useState<Action | null>(null)
  const [notice, setNotice] = useState('')

  const [rosterEditing, setRosterEditing] = useState(false)
  const [draftRosterIds, setDraftRosterIds] = useState<number[]>([])
  const [rosterBusy, setRosterBusy] = useState(false)
  const [detailBusy, setDetailBusy] = useState(false)

  const state = useCollegeBookingResources(filters, revision)
  const bookingService = state.data?.bookings
  const apiUnavailable = bookingService?.status === 'unavailable'
  const pageData = bookingService?.status === 'available' ? bookingService.data : null
  const bookings = pageData?.items ?? []

  async function openBookingDetails(item: Booking) {
    setSelectedBooking(item)
    setRosterEditing(false)
    setDraftRosterIds(item.participants.map(p => p.userId))
    setNotice('')
    try {
      const fresh = await getCollegeBooking(item.id)
      setSelectedBooking(fresh)
      setDraftRosterIds(fresh.participants.map(p => p.userId))
    } catch (failure) {
      setNotice(formatApiError(failure, 'Loaded cached booking details.'))
    }
  }

  async function handleSubmitDraft() {
    if (!selectedBooking || detailBusy || apiUnavailable) return
    setDetailBusy(true)
    setNotice('')
    try {
      const updated = await submitCollegeDraftBooking(selectedBooking.id)
      setSelectedBooking(updated)
      setNotice(`Draft booking ${updated.bookingReference} submitted and seats reserved.`)
      setRevision(value => value + 1)
    } catch (failure) {
      setNotice(formatApiError(failure, 'Could not submit draft booking.'))
    } finally {
      setDetailBusy(false)
    }
  }

  async function handleSaveRoster() {
    if (!selectedBooking || rosterBusy || apiUnavailable) return
    setRosterBusy(true)
    setNotice('')
    try {
      const updated = await updateCollegeBookingParticipants(selectedBooking.id, draftRosterIds)
      setSelectedBooking(updated)
      setRosterEditing(false)
      setNotice('Participant roster updated.')
      setRevision(value => value + 1)
    } catch (failure) {
      setNotice(formatApiError(failure, 'Could not update participant roster.'))
    } finally {
      setRosterBusy(false)
    }
  }

  if (selectedBooking) {
    const canCancel =
      canManageBookings
      && ['DRAFT', 'REQUESTED', 'APPROVED', 'CONFIRMED'].includes(selectedBooking.bookingStatus)
      && !apiUnavailable
    const canSubmitDraft = canManageBookings && selectedBooking.bookingStatus === 'DRAFT' && !apiUnavailable
    const canEditRoster =
      canManageBookings
      && ['DRAFT', 'REQUESTED', 'APPROVED'].includes(selectedBooking.bookingStatus)
      && !apiUnavailable
    const rosterStudents = state.data?.students ?? []
    return (
      <div className="space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <button type="button" className={secondary} onClick={() => setSelectedBooking(null)}>
            <ArrowLeft size={16} aria-hidden="true" />
            Back to bookings
          </button>
          <div className="flex flex-wrap gap-2">
            {canSubmitDraft && (
              <button
                type="button"
                className={button}
                disabled={detailBusy}
                onClick={() => void handleSubmitDraft()}
              >
                {detailBusy ? 'Submitting draft…' : 'Submit draft & reserve seats'}
              </button>
            )}
            {canEditRoster && (
              <button
                type="button"
                className={secondary}
                onClick={() => {
                  setDraftRosterIds(selectedBooking.participants.map(p => p.userId))
                  setRosterEditing(current => !current)
                }}
              >
                {rosterEditing ? 'Close roster editor' : 'Edit participants'}
              </button>
            )}
            {selectedBooking.pricingType === 'PAID' && (
              <button
                type="button"
                className={button}
                onClick={() => {
                  setPaymentBooking(selectedBooking)
                  setSelectedBooking(null)
                  setTab('payments')
                }}
              >
                <CreditCard size={16} aria-hidden="true" />
                Manage payment
              </button>
            )}
            <button
              type="button"
              className={secondary}
              disabled={!canCancel}
              onClick={() =>
                setDialogAction({
                  title: 'Cancel college booking',
                  description: `Cancel booking ${selectedBooking.bookingReference} for ${selectedBooking.opportunityTitle}.`,
                  run: async reason => {
                    const result = await cancelBooking('college', selectedBooking.id, reason)
                    if (result.status === 'unavailable') throw new Error(result.reason)
                  },
                })
              }
            >
              Cancel booking
            </button>
          </div>
        </div>

        {notice && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{notice}</p>}

        {rosterEditing && (
          <section className={panel + ' space-y-3 p-5'}>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h4 className="text-sm font-semibold text-[var(--text-primary)]">
                Update booking participants ({draftRosterIds.length} / {selectedBooking.participantCount} max)
              </h4>
              <button
                type="button"
                className={button + ' text-xs'}
                disabled={rosterBusy || draftRosterIds.length > selectedBooking.participantCount}
                onClick={() => void handleSaveRoster()}
              >
                {rosterBusy ? 'Saving roster…' : 'Save participant roster'}
              </button>
            </div>
            <div className="max-h-48 space-y-2 overflow-y-auto rounded border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-3">
              {rosterStudents.map(student => (
                <label key={student.id} className="flex items-center justify-between gap-3 text-sm">
                  <span className="flex items-center gap-2">
                    <input
                      type="checkbox"
                      checked={draftRosterIds.includes(student.id)}
                      onChange={() =>
                        setDraftRosterIds(current =>
                          current.includes(student.id)
                            ? current.filter(id => id !== student.id)
                            : [...current, student.id],
                        )
                      }
                    />
                    <span className="font-medium text-[var(--text-primary)]">{student.name}</span>
                    <span className="text-xs text-[var(--text-muted)]">{student.rollNumber ?? student.email}</span>
                  </span>
                  <span className="text-xs text-[var(--text-muted)]">{student.departmentName ?? 'Unassigned'}</span>
                </label>
              ))}
            </div>
          </section>
        )}

        <BookingConfirmationView
          booking={selectedBooking}
          onOpenAttendance={onOpenAttendance}
          onOpenAssessments={onOpenAssessments}
        />

        {dialogAction && (
          <ActionDialog
            action={dialogAction}
            close={() => setDialogAction(null)}
            completed={() => {
              setDialogAction(null)
              setSelectedBooking(null)
              setNotice('Booking cancelled.')
              setRevision(value => value + 1)
            }}
          />
        )}
      </div>
    )
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2" role="tablist" aria-label="College booking sections">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'history'}
            className={tab === 'history' ? button : secondary}
            onClick={() => setTab('history')}
          >
            Booking History
          </button>
          {canManageBookings && (
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'create'}
              className={tab === 'create' ? button : secondary}
              onClick={() => setTab('create')}
            >
              <Plus size={16} aria-hidden="true" />
              Create Booking
            </button>
          )}
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'payments'}
            className={tab === 'payments' ? button : secondary}
            onClick={() => setTab('payments')}
          >
            <CreditCard size={16} aria-hidden="true" />
            Payments
          </button>
        </div>
        <button type="button" className={secondary} onClick={onBrowseOpportunities}>
          Browse Opportunities
        </button>
      </div>

      {notice && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{notice}</p>}

      {tab === 'payments' ? (
        <RouteLoadGuard compact label="Loading payments…">
          <PaymentSummaryPanel
            mode="college"
            canSettlePayments={canSettlePayments}
            selectedBooking={paymentBooking}
            onClearBooking={() => setPaymentBooking(null)}
            onPaymentUpdated={updated => {
              setRevision(value => value + 1)
              setPaymentBooking(current =>
                current && current.id === updated.bookingId
                  ? {
                    ...current,
                    paymentStatus: updated.paymentStatus,
                    bookingStatus: updated.bookingStatus ?? current.bookingStatus,
                  }
                  : current,
              )
            }}
          />
        </RouteLoadGuard>
      ) : (
        <Loading result={state}>
          {state.data && (
            tab === 'create' ? (
              <CreateCollegeBookingForm
                key={`${selectedOpportunity?.id ?? 'none'}-${selectedSession?.id ?? 'none'}`}
                canManageBookings={canManageBookings}
                selectedOpportunity={selectedOpportunity}
                selectedSession={selectedSession}
                availableSessions={availableSessions}
                departments={state.data.departments}
                departmentsError={state.data.departmentsError}
                students={state.data.students}
                studentsError={state.data.studentsError}
                apiUnavailable={apiUnavailable}
                onClearSelection={onClearSelection}
                onBrowseOpportunities={onBrowseOpportunities}
                onSubmitted={message => {
                  onClearSelection()
                  setNotice(message ?? 'College booking submitted.')
                  setRevision(value => value + 1)
                  setTab('history')
                }}
                onCancel={() => setTab('history')}
              />
            ) : (
              <div className="space-y-5">
                {bookingService?.status === 'unavailable' && <PendingNotice message={bookingService.reason} />}

                <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
                  <SelectFilter
                    label="Exposure type"
                    value={filters.exposureType}
                    options={EXPOSURE_TYPES.map(item => item.value)}
                    onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
                  />
                  <SelectFilter
                    label="Booking status"
                    value={filters.bookingStatus}
                    options={BOOKING_STATUSES}
                    onChange={value => setFilters(prev => ({ ...prev, bookingStatus: value, page: 0 }))}
                  />
                  <SelectFilter
                    label="Payment status"
                    value={filters.paymentStatus}
                    options={PAYMENT_STATUSES}
                    onChange={value => setFilters(prev => ({ ...prev, paymentStatus: value, page: 0 }))}
                  />
                  {(filters.search || filters.exposureType || filters.bookingStatus || filters.paymentStatus) && (
                    <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
                      Reset filters
                    </button>
                  )}
                </Filters>

                <Table
                  headers={[
                    'Booking ref',
                    'Opportunity',
                    'Industry',
                    'Exposure type',
                    'Participants',
                    'Total',
                    'Booking status',
                    'Payment',
                    'Actions',
                  ]}
                  empty={
                    apiUnavailable
                      ? 'No college bookings can be loaded yet. Submitted bookings will appear here once Developer 1 completes the College Booking APIs.'
                      : 'No college bookings match these filters.'
                  }
                >
                  {!!bookings.length && bookings.map(item => (
                    <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
                      <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
                      <td className="min-w-44 font-medium">{item.opportunityTitle}</td>
                      <td>{item.industryName ?? `Industry #${item.industryId}`}</td>
                      <td>{exposureTypeLabel(item.exposureType)}</td>
                      <td>{item.participantCount}</td>
                      <td>{item.pricingType === 'FREE' ? 'Free' : `${item.currency} ${item.totalAmount.toLocaleString()}`}</td>
                      <td><Status value={item.bookingStatus} /></td>
                      <td><Status value={item.paymentStatus} /></td>
                      <td>
                        <button type="button" className={secondary} onClick={() => void openBookingDetails(item)}>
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
              </div>
            )
          )}
        </Loading>
      )}
    </div>
  )
}
