import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import {
  ArrowLeft,
  CalendarCheck,
  CheckCircle2,
  Edit3,
  Plus,
  RotateCcw,
  Save,
  Send,
  ShieldAlert,
  XCircle,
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
  cancelCollegeCustomRequest,
  fetchCollegeDepartmentsForRequests,
  getCollegeCustomRequest,
  listCollegeCustomRequests,
  listVerifiedIndustriesForCustomRequest,
  respondToCustomRequestSchedule,
  submitCollegeCustomRequest,
  submitCollegeCustomRequestDraft,
  updateCollegeCustomRequestDraft,
  withdrawCollegeCustomRequest,
} from '../../services/requestService'
import { formatApiError } from '../../services/serviceHelpers'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { ExposureType } from '../../types/opportunity'
import {
  CUSTOM_REQUEST_STATUSES,
  DEFAULT_CUSTOM_REQUEST_FORM,
  formatCustomScheduleSummary,
  validateCustomRequestForm,
} from '../../types/request'
import type {
  CollegeDepartmentOption,
  CollegeScheduleResponseAction,
  CustomExposureRequest,
  CustomRequestFormValues,
  IndustryOption,
  RequestFilterParams,
  RequestPage,
  RequestServiceResult,
} from '../../types/request'

type SubTab = 'history' | 'create' | 'edit'

const DEFAULT_FILTERS: RequestFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  industryId: '',
  page: 0,
  size: 10,
}

function UnavailableNotice({ message }: { message: string }) {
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

function toFormValues(req: CustomExposureRequest): CustomRequestFormValues {
  return {
    industryId: String(req.industryId),
    title: req.title,
    exposureType: req.exposureType,
    description: req.description ?? '',
    departmentId: req.departmentId ? String(req.departmentId) : '',
    departmentName: req.departmentName,
    participantCount: String(req.participantCount),
    preferredStartDate: req.preferredStartDate,
    preferredEndDate: req.preferredEndDate,
    learningObjectives: req.learningObjectives,
    specialRequirements: req.specialRequirements ?? '',
    additionalNotes: req.additionalNotes ?? '',
    submitImmediately: false,
  }
}

export default function CollegeCustomRequestsPanel({ canSubmit = true }: { canSubmit?: boolean }) {
  const [tab, setTab] = useState<SubTab>('history')
  const [filters, setFilters] = useState<RequestFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selected, setSelected] = useState<CustomExposureRequest | null>(null)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [form, setForm] = useState<CustomRequestFormValues>(DEFAULT_CUSTOM_REQUEST_FORM)
  const [formErrors, setFormErrors] = useState<Partial<Record<keyof CustomRequestFormValues, string>>>({})
  const [saving, setSaving] = useState(false)
  const [notice, setNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)

  const [busyAction, setBusyAction] = useState<string | null>(null)
  const [actionReason, setActionReason] = useState('')
  const [scheduleRemarks, setScheduleRemarks] = useState('')

  const [requestsResult, setRequestsResult] = useState<
    RequestServiceResult<RequestPage<CustomExposureRequest>> | undefined
  >(undefined)
  const [industriesResult, setIndustriesResult] = useState<
    RequestServiceResult<IndustryOption[]> | undefined
  >(undefined)
  const [departments, setDepartments] = useState<CollegeDepartmentOption[]>([])
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    let active = true
    Promise.all([
      listCollegeCustomRequests(filters),
      listVerifiedIndustriesForCustomRequest(),
      fetchCollegeDepartmentsForRequests().catch(() => [] as CollegeDepartmentOption[]),
    ])
      .then(([reqs, inds, depts]) => {
        if (!active) return
        setRequestsResult(reqs)
        setIndustriesResult(inds)
        setDepartments(depts.filter(d => d.active))
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, revision])

  const industries = industriesResult?.status === 'available' ? industriesResult.data : []
  const apiUnavailable = requestsResult?.status === 'unavailable'

  function startCreate() {
    setForm(DEFAULT_CUSTOM_REQUEST_FORM)
    setFormErrors({})
    setNotice(null)
    setEditingId(null)
    setTab('create')
  }

  function startEdit(req: CustomExposureRequest) {
    setForm(toFormValues(req))
    setFormErrors({})
    setNotice(null)
    setEditingId(req.id)
    setTab('edit')
  }

  async function handleSave(event: FormEvent, submitNow: boolean) {
    event.preventDefault()
    const payload: CustomRequestFormValues = { ...form, submitImmediately: submitNow }
    const errs = validateCustomRequestForm(payload, {
      requireIndustry: true,
      hasDepartmentOptions: departments.length > 0,
    })
    setFormErrors(errs)
    if (Object.keys(errs).length > 0) return

    setSaving(true)
    setNotice(null)
    try {
      const isEdit = tab === 'edit' && editingId !== null
      const res = isEdit
        ? await updateCollegeCustomRequestDraft(editingId, payload)
        : await submitCollegeCustomRequest(payload)
      if (res.status === 'unavailable') {
        setNotice({ tone: 'error', text: res.reason })
        return
      }
      setSelected(res.data)
      setTab('history')
      setRevision(r => r + 1)
      setNotice({
        tone: 'ok',
        text: isEdit
          ? 'Draft updated.'
          : submitNow
            ? 'Custom exposure request submitted to target industry.'
            : 'Custom exposure request saved as draft.',
      })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to save custom request.') })
    } finally {
      setSaving(false)
    }
  }

  async function handleOpenDetail(requestId: number) {
    setNotice(null)
    try {
      const res = await getCollegeCustomRequest(requestId)
      if (res.status === 'available') {
        setSelected(res.data)
      } else {
        setNotice({ tone: 'error', text: res.reason })
      }
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to load request details.') })
    }
  }

  async function handleSubmitDraft(requestId: number) {
    setBusyAction('submit-draft')
    setNotice(null)
    try {
      const res = await submitCollegeCustomRequestDraft(requestId)
      if (res.status === 'unavailable') {
        setNotice({ tone: 'error', text: res.reason })
        return
      }
      setSelected(res.data)
      setRevision(r => r + 1)
      setNotice({ tone: 'ok', text: 'Draft submitted to industry.' })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to submit draft.') })
    } finally {
      setBusyAction(null)
    }
  }

  async function handleScheduleResponse(requestId: number, decision: CollegeScheduleResponseAction) {
    if (decision === 'DECLINE' && scheduleRemarks.trim().length < 3) {
      setNotice({ tone: 'error', text: 'Enter remarks (at least 3 characters) when declining a schedule proposal.' })
      return
    }
    setBusyAction(`respond-${decision}`)
    setNotice(null)
    try {
      const res = await respondToCustomRequestSchedule(requestId, decision, scheduleRemarks)
      if (res.status === 'unavailable') {
        setNotice({ tone: 'error', text: res.reason })
        return
      }
      setScheduleRemarks('')
      setSelected(res.data)
      setRevision(r => r + 1)
      setNotice({
        tone: 'ok',
        text: decision === 'ACCEPT' ? 'Proposed schedule accepted.' : 'Proposed schedule declined.',
      })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to respond to schedule.') })
    } finally {
      setBusyAction(null)
    }
  }

  async function handleCancelOrWithdraw(requestId: number, kind: 'cancel' | 'withdraw') {
    setBusyAction(kind)
    setNotice(null)
    try {
      const res =
        kind === 'cancel'
          ? await cancelCollegeCustomRequest(requestId, actionReason)
          : await withdrawCollegeCustomRequest(requestId, actionReason)
      if (res.status === 'unavailable') {
        setNotice({ tone: 'error', text: res.reason })
        return
      }
      setActionReason('')
      setSelected(res.data)
      setRevision(r => r + 1)
      setNotice({
        tone: 'ok',
        text: kind === 'cancel' ? 'Custom request cancelled.' : 'Custom request withdrawn.',
      })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, `Unable to ${kind} request.`) })
    } finally {
      setBusyAction(null)
    }
  }

  if (failed) {
    return (
      <div className={panel + ' p-6 text-sm'}>
        <p className="text-[var(--status-error-text)]">Unable to load custom exposure requests.</p>
        <button type="button" className={secondary + ' mt-3'} onClick={() => setRevision(r => r + 1)}>
          <RotateCcw size={15} /> Retry
        </button>
      </div>
    )
  }

  if (tab === 'create' || tab === 'edit') {
    const isEdit = tab === 'edit'
    return (
      <div className="space-y-4">
        <button type="button" className={secondary} onClick={() => setTab('history')}>
          <ArrowLeft size={16} /> Back to custom requests
        </button>

        <form onSubmit={e => void handleSave(e, true)} className={panel + ' space-y-5 p-6'}>
          <h2 className="text-xl font-bold text-[var(--text-primary)]">
            {isEdit ? 'Edit draft custom request' : 'New custom exposure request'}
          </h2>
          {notice && (
            <div role="alert" className="rounded-lg border border-rose-500/40 bg-[var(--status-error-bg)] p-3 text-sm text-[var(--status-error-text)]">
              {notice.text}
            </div>
          )}

          <div className="grid gap-4 md:grid-cols-2">
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Target verified industry *
              <select
                className={field + ' mt-1'}
                value={form.industryId}
                onChange={e => setForm(prev => ({ ...prev, industryId: e.target.value }))}
              >
                <option value="">Select industry…</option>
                {industries.map(ind => (
                  <option key={ind.id} value={ind.id}>{ind.name}</option>
                ))}
              </select>
              {formErrors.industryId && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.industryId}</span>}
            </label>

            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Request title *
              <input
                className={field + ' mt-1'}
                value={form.title}
                onChange={e => setForm(prev => ({ ...prev, title: e.target.value }))}
              />
              {formErrors.title && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.title}</span>}
            </label>

            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Exposure type *
              <select
                className={field + ' mt-1'}
                value={form.exposureType}
                onChange={e => setForm(prev => ({ ...prev, exposureType: e.target.value as ExposureType }))}
              >
                {EXPOSURE_TYPES.map(t => (
                  <option key={t.value} value={t.value}>{t.label}</option>
                ))}
              </select>
            </label>

            {departments.length > 0 ? (
              <label className="text-sm font-medium text-[var(--text-secondary)]">
                Department *
                <select
                  className={field + ' mt-1'}
                  value={form.departmentId}
                  onChange={e => {
                    const dept = departments.find(d => String(d.id) === e.target.value)
                    setForm(prev => ({
                      ...prev,
                      departmentId: e.target.value,
                      departmentName: dept?.name ?? prev.departmentName,
                    }))
                  }}
                >
                  <option value="">Select department…</option>
                  {departments.map(d => (
                    <option key={d.id} value={d.id}>{d.name}</option>
                  ))}
                </select>
                {formErrors.departmentId && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.departmentId}</span>}
              </label>
            ) : (
              <label className="text-sm font-medium text-[var(--text-secondary)]">
                Department / Academic program *
                <input
                  className={field + ' mt-1'}
                  value={form.departmentName}
                  onChange={e => setForm(prev => ({ ...prev, departmentName: e.target.value }))}
                />
                {formErrors.departmentName && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.departmentName}</span>}
              </label>
            )}

            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Participant count (1–500) *
              <input
                type="number"
                min={1}
                max={500}
                className={field + ' mt-1'}
                value={form.participantCount}
                onChange={e => setForm(prev => ({ ...prev, participantCount: e.target.value }))}
              />
              {formErrors.participantCount && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.participantCount}</span>}
            </label>

            <div className="grid grid-cols-2 gap-3">
              <label className="text-sm font-medium text-[var(--text-secondary)]">
                Preferred start *
                <input
                  type="date"
                  className={field + ' mt-1'}
                  value={form.preferredStartDate}
                  onChange={e => setForm(prev => ({ ...prev, preferredStartDate: e.target.value }))}
                />
                {formErrors.preferredStartDate && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.preferredStartDate}</span>}
              </label>
              <label className="text-sm font-medium text-[var(--text-secondary)]">
                Preferred end *
                <input
                  type="date"
                  className={field + ' mt-1'}
                  value={form.preferredEndDate}
                  onChange={e => setForm(prev => ({ ...prev, preferredEndDate: e.target.value }))}
                />
                {formErrors.preferredEndDate && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.preferredEndDate}</span>}
              </label>
            </div>
          </div>

          <label className="block text-sm font-medium text-[var(--text-secondary)]">
            Description (optional)
            <textarea
              rows={2}
              className={field + ' mt-1'}
              value={form.description}
              onChange={e => setForm(prev => ({ ...prev, description: e.target.value }))}
            />
          </label>

          <label className="block text-sm font-medium text-[var(--text-secondary)]">
            Learning objectives *
            <textarea
              rows={3}
              className={field + ' mt-1'}
              value={form.learningObjectives}
              onChange={e => setForm(prev => ({ ...prev, learningObjectives: e.target.value }))}
            />
            {formErrors.learningObjectives && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.learningObjectives}</span>}
          </label>

          <div className="grid gap-4 md:grid-cols-2">
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Special requirements (optional)
              <textarea
                rows={2}
                className={field + ' mt-1'}
                value={form.specialRequirements}
                onChange={e => setForm(prev => ({ ...prev, specialRequirements: e.target.value }))}
              />
            </label>
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Additional notes (optional)
              <textarea
                rows={2}
                className={field + ' mt-1'}
                value={form.additionalNotes}
                onChange={e => setForm(prev => ({ ...prev, additionalNotes: e.target.value }))}
              />
            </label>
          </div>

          <div className="flex flex-wrap gap-3">
            {!isEdit && (
              <button type="submit" className={button} disabled={saving}>
                <Send size={15} /> {saving ? 'Submitting…' : 'Submit request'}
              </button>
            )}
            <button
              type="button"
              className={isEdit ? button : secondary}
              disabled={saving}
              onClick={e => void handleSave(e, false)}
            >
              <Save size={15} /> {saving ? 'Saving…' : isEdit ? 'Save draft' : 'Save as draft'}
            </button>
            <button type="button" className={secondary} onClick={() => setTab('history')}>
              Cancel
            </button>
          </div>
        </form>
      </div>
    )
  }

  if (selected) {
    const canModifyActive =
      selected.status === 'DRAFT' ||
      selected.status === 'SUBMITTED' ||
      selected.status === 'UNDER_REVIEW' ||
      selected.status === 'APPROVED'
    const hasPendingProposal =
      (selected.status === 'UNDER_REVIEW' || selected.status === 'APPROVED') &&
      selected.collegeScheduleResponse === 'PENDING'

    return (
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <button type="button" className={secondary} onClick={() => setSelected(null)}>
            <ArrowLeft size={16} /> Back to custom requests
          </button>
          <div className="flex flex-wrap items-center gap-2">
            <Status value={selected.status} />
            {canSubmit && selected.status === 'DRAFT' && (
              <>
                <button type="button" className={secondary} onClick={() => startEdit(selected)}>
                  <Edit3 size={15} /> Edit draft
                </button>
                <button
                  type="button"
                  className={button}
                  disabled={busyAction === 'submit-draft'}
                  onClick={() => void handleSubmitDraft(selected.id)}
                >
                  <Send size={15} /> {busyAction === 'submit-draft' ? 'Submitting…' : 'Submit draft'}
                </button>
              </>
            )}
          </div>
        </div>

        {notice && (
          <div
            role={notice.tone === 'error' ? 'alert' : 'status'}
            className={`rounded-xl border p-4 text-sm ${
              notice.tone === 'error'
                ? 'border-rose-500/40 bg-[var(--status-error-bg)] text-[var(--status-error-text)]'
                : 'border-emerald-500/40 bg-[var(--status-success-bg)] text-[var(--status-success-text)]'
            }`}
          >
            {notice.text}
          </div>
        )}

        <section className={panel + ' p-6'}>
          <p className="text-xs font-semibold tracking-wider text-[var(--accent-primary)] uppercase">
            {exposureTypeLabel(selected.exposureType)} · {selected.departmentName}
          </p>
          <h2 className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{selected.title}</h2>
          <p className="mt-1 text-sm text-[var(--text-muted)]">
            Target industry: <strong>{selected.industryName ?? `Industry #${selected.industryId}`}</strong>
          </p>
          {selected.description && <p className="mt-3 text-sm text-[var(--text-secondary)]">{selected.description}</p>}

          <dl className="mt-4 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-[var(--text-muted)]">Students</dt>
              <dd className="mt-0.5 font-medium">{selected.participantCount}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Preferred Dates</dt>
              <dd className="mt-0.5 font-medium">{selected.preferredStartDate} to {selected.preferredEndDate}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Requested By</dt>
              <dd className="mt-0.5 font-medium">{selected.requestedByName ?? '—'}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Updated</dt>
              <dd className="mt-0.5 font-medium">{dateTime(selected.updatedAt)}</dd>
            </div>
          </dl>

          <div className="mt-4 space-y-2 border-t border-[var(--border-subtle)] pt-4 text-sm">
            <p><strong>Learning objectives:</strong> {selected.learningObjectives}</p>
            {selected.specialRequirements && (
              <p><strong>Special requirements:</strong> {selected.specialRequirements}</p>
            )}
            {selected.reviewerRemarks && (
              <p><strong>Industry remarks:</strong> {selected.reviewerRemarks}</p>
            )}
          </div>
        </section>

        {selected.proposedStartAt && (
          <section className={panel + ' space-y-3 p-5'}>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-lg font-semibold text-[var(--text-primary)]">Industry Schedule Proposal</h3>
              {selected.collegeScheduleResponse && <Status value={selected.collegeScheduleResponse} />}
            </div>
            <dl className="grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-4">
              <div>
                <dt className="text-[var(--text-muted)]">Proposed Window</dt>
                <dd className="font-medium">{dateTime(selected.proposedStartAt)} – {dateTime(selected.proposedEndAt ?? '')}</dd>
              </div>
              <div>
                <dt className="text-[var(--text-muted)]">Delivery & Location</dt>
                <dd className="font-medium">
                  {humanize(selected.proposedDeliveryMode ?? '')}
                  {selected.proposedLocation ? ` · ${selected.proposedLocation}` : ''}
                </dd>
              </div>
              <div>
                <dt className="text-[var(--text-muted)]">Capacity & Pricing</dt>
                <dd className="font-medium">
                  {selected.proposedCapacity} seats ·{' '}
                  {selected.proposedPricingType === 'PAID'
                    ? `${selected.proposedCurrency ?? 'INR'} ${selected.proposedPrice}`
                    : 'FREE'}
                </dd>
              </div>
              {selected.scheduleProposalNotes && (
                <div>
                  <dt className="text-[var(--text-muted)]">Notes</dt>
                  <dd className="font-medium">{selected.scheduleProposalNotes}</dd>
                </div>
              )}
            </dl>

            {canSubmit && hasPendingProposal && (
              <div className="space-y-3 border-t border-[var(--border-subtle)] pt-3">
                <input
                  className={field}
                  placeholder="Schedule response remarks (required if declining)…"
                  value={scheduleRemarks}
                  onChange={e => setScheduleRemarks(e.target.value)}
                />
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    className={button}
                    disabled={busyAction !== null}
                    onClick={() => void handleScheduleResponse(selected.id, 'ACCEPT')}
                  >
                    <CheckCircle2 size={15} /> Accept schedule
                  </button>
                  <button
                    type="button"
                    className="inline-flex items-center gap-2 rounded-lg border border-rose-500/40 px-3 py-2 text-sm font-semibold text-[var(--status-error-text)] hover:bg-[var(--status-error-bg)]"
                    disabled={busyAction !== null}
                    onClick={() => void handleScheduleResponse(selected.id, 'DECLINE')}
                  >
                    <XCircle size={15} /> Decline schedule
                  </button>
                </div>
              </div>
            )}
          </section>
        )}

        {selected.status === 'SCHEDULED' && (
          <section className="rounded-xl border border-emerald-500/40 bg-[var(--status-success-bg)] p-5 text-sm text-[var(--status-success-text)]">
            <div className="flex items-center gap-2 font-semibold">
              <CalendarCheck size={17} /> Exposure Scheduled
            </div>
            <p className="mt-1 font-medium">
              {formatCustomScheduleSummary(selected)}
              {selected.scheduledAt ? ` (${dateTime(selected.scheduledAt)})` : ''}
            </p>
            <p className="mt-1 text-xs text-[var(--status-success-text)]">
              Scheduling creates or links an industry opportunity and session; create a college booking separately from Bookings or Opportunities when ready.
            </p>
          </section>
        )}

        {canSubmit && canModifyActive && (
          <section className={panel + ' space-y-3 p-5'}>
            <h3 className="text-sm font-semibold text-[var(--text-primary)]">Cancel or withdraw request</h3>
            <input
              className={field}
              placeholder="Optional reason…"
              value={actionReason}
              onChange={e => setActionReason(e.target.value)}
            />
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                className={secondary}
                disabled={busyAction !== null}
                onClick={() => void handleCancelOrWithdraw(selected.id, 'withdraw')}
              >
                Withdraw
              </button>
              <button
                type="button"
                className="rounded-lg border border-rose-500/40 px-3 py-2 text-sm font-semibold text-[var(--status-error-text)] hover:bg-[var(--status-error-bg)]"
                disabled={busyAction !== null}
                onClick={() => void handleCancelOrWithdraw(selected.id, 'cancel')}
              >
                Cancel request
              </button>
            </div>
          </section>
        )}

        {selected.history.length > 0 && (
          <section className={panel + ' p-5'}>
            <h3 className="text-lg font-semibold text-[var(--text-primary)]">Status History</h3>
            <ul className="mt-3 space-y-2 text-sm">
              {selected.history.map(entry => (
                <li key={entry.id} className="rounded-lg border border-[var(--border-subtle)] p-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="font-semibold">{humanize(entry.eventType)}</span>
                    <span className="text-xs text-[var(--text-muted)]">{dateTime(entry.occurredAt)}</span>
                  </div>
                  <p className="mt-1 text-xs text-[var(--text-muted)]">
                    {entry.actorName}
                    {entry.fromStatus ? ` · ${humanize(entry.fromStatus)} -> ${humanize(entry.toStatus)}` : ` · ${humanize(entry.toStatus)}`}
                  </p>
                  {entry.remarks && <p className="mt-1 text-xs text-[var(--text-secondary)]">{entry.remarks}</p>}
                </li>
              ))}
            </ul>
          </section>
        )}
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-xl font-bold text-[var(--text-primary)]">Custom exposure requests</h2>
          <p className="text-sm text-[var(--text-muted)]">
            Request tailored industrial visits, training cohorts, or equipment sessions from verified industries.
          </p>
        </div>
        {canSubmit && (
          <button type="button" className={button} onClick={startCreate} disabled={apiUnavailable}>
            <Plus size={16} /> New custom request
          </button>
        )}
      </div>

      {notice && (
        <div
          role={notice.tone === 'error' ? 'alert' : 'status'}
          className={`rounded-xl border p-4 text-sm ${
            notice.tone === 'error'
              ? 'border-rose-500/40 bg-[var(--status-error-bg)] text-[var(--status-error-text)]'
              : 'border-emerald-500/40 bg-[var(--status-success-bg)] text-[var(--status-success-text)]'
          }`}
        >
          {notice.text}
        </div>
      )}

      {requestsResult?.status === 'unavailable' && <UnavailableNotice message={requestsResult.reason} />}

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
          options={CUSTOM_REQUEST_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
        />
      </Filters>

      <Loading result={{ data: requestsResult?.status === 'available' ? requestsResult.data : undefined, failed, retry: () => setRevision(r => r + 1) }}>
        {requestsResult?.status === 'available' && (
          <>
            <Table
              headers={['Title', 'Industry', 'Department', 'Students', 'Preferred Dates', 'Status', 'Action']}
              empty="No custom exposure requests found."
            >
              {requestsResult.data.items.map(req => (
                <tr key={req.id}>
                  <td>
                    <p className="font-semibold text-[var(--text-primary)]">{req.title}</p>
                    <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(req.exposureType)}</p>
                  </td>
                  <td>{req.industryName ?? `Industry #${req.industryId}`}</td>
                  <td>{req.departmentName}</td>
                  <td>{req.participantCount}</td>
                  <td className="whitespace-nowrap text-xs">{req.preferredStartDate} to {req.preferredEndDate}</td>
                  <td><Status value={req.status} /></td>
                  <td>
                    <button type="button" className={secondary} onClick={() => void handleOpenDetail(req.id)}>
                      View
                    </button>
                  </td>
                </tr>
              ))}
            </Table>
            <Pagination
              data={requestsResult.data}
              onPage={page => setFilters(prev => ({ ...prev, page }))}
            />
          </>
        )}
      </Loading>
    </div>
  )
}
