import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { CalendarClock, Pencil, Plus, ShieldAlert } from 'lucide-react'
import {
  createIndustryOpportunity,
  createOpportunitySession,
  listIndustryOpportunities,
  listOpportunitySessions,
  updateIndustryOpportunity,
  updateIndustryOpportunityStatus,
  updateOpportunitySession,
  updateOpportunitySessionStatus,
} from '../../services/opportunityService'
import { formatApiError } from '../../services/serviceHelpers'
import {
  DEFAULT_OPPORTUNITY_FORM,
  DEFAULT_SESSION_FORM,
  EXPOSURE_TYPES,
  exposureTypeLabel,
  validateOpportunityForm,
  validateSessionForm,
} from '../../types/opportunity'
import type {
  DeliveryMode,
  ExposureType,
  FieldErrors,
  Opportunity,
  OpportunityFilterParams,
  OpportunityFormValues,
  OpportunityPage,
  OpportunitySession,
  OpportunityStatus,
  PricingType,
  ServiceResult,
  SessionFormValues,
  SessionState,
} from '../../types/opportunity'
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
} from '../admin/AdminComponents'
import { dateTime, humanize } from '../admin/adminData'
import { utcIsoToLocalDateTimeInput } from '../../utils/dateTimeInput'

type ViewTab = 'directory' | 'create' | 'edit' | 'sessions'

const OPPORTUNITY_STATUSES: OpportunityStatus[] = ['DRAFT', 'PUBLISHED', 'PAUSED', 'ARCHIVED']
const PRICING_TYPES: PricingType[] = ['FREE', 'PAID']
const DELIVERY_MODES: DeliveryMode[] = ['ON_SITE', 'HYBRID', 'REMOTE']
const SESSION_STATES: SessionState[] = ['SCHEDULED', 'OPEN', 'FULL', 'CANCELLED', 'COMPLETED']

function PendingApiNotice({ message }: { message: string }) {
  return (
    <div
      role="status"
      className="mb-5 flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]"
    >
      <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
      <p>{message}</p>
    </div>
  )
}

function useOpportunityDirectory(filters: OpportunityFilterParams, revision: number) {
  const [result, setResult] = useState<ServiceResult<OpportunityPage> | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listIndustryOpportunities(filters)
      .then(response => {
        if (!active) return
        setResult(response)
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
    data: result,
    failed,
    retry: () => {
      setResult(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

function useSessionsData(opportunityId: number | null, revision: number) {
  const [result, setResult] = useState<ServiceResult<OpportunitySession[]> | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listOpportunitySessions(opportunityId)
      .then(response => {
        if (!active) return
        setResult(response)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => {
      active = false
    }
  }, [opportunityId, revision, retryCount])

  return {
    data: result,
    failed,
    retry: () => {
      setResult(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

function toOpportunityFormValues(opportunity: Opportunity | null): OpportunityFormValues {
  if (!opportunity) return { ...DEFAULT_OPPORTUNITY_FORM }
  return {
    title: opportunity.title,
    exposureType: opportunity.exposureType,
    description: opportunity.description,
    deliveryMode: opportunity.deliveryMode,
    location: opportunity.location ?? '',
    pricingType: opportunity.pricingType,
    basePrice: String(opportunity.basePrice),
    currency: opportunity.currency,
    eligibilityCriteria: opportunity.eligibilityCriteria ?? '',
    safetyNotes: opportunity.safetyNotes ?? '',
    status: opportunity.status,
  }
}

function toSessionFormValues(
  session: OpportunitySession | null,
  selectedOpportunityId: number | null,
): SessionFormValues {
  if (!session) {
    return {
      ...DEFAULT_SESSION_FORM,
      opportunityId: selectedOpportunityId ? String(selectedOpportunityId) : '',
    }
  }
  return {
    opportunityId: String(session.opportunityId),
    title: session.title,
    startAt: utcIsoToLocalDateTimeInput(session.startAt),
    endAt: utcIsoToLocalDateTimeInput(session.endAt),
    capacity: String(session.capacity),
    pricingType: session.pricingType,
    price: String(session.price),
    currency: session.currency,
    state: session.state,
  }
}

function OpportunityFormView({
  mode,
  editable,
  apiUnavailable,
  initialOpportunity,
  onSaved,
  onCancel,
}: {
  mode: 'create' | 'edit'
  editable: boolean
  apiUnavailable: boolean
  initialOpportunity: Opportunity | null
  onSaved: () => void
  onCancel: () => void
}) {
  const [values, setValues] = useState<OpportunityFormValues>(() =>
    toOpportunityFormValues(mode === 'edit' ? initialOpportunity : null),
  )
  const [touched, setTouched] = useState<Partial<Record<keyof OpportunityFormValues, boolean>>>({})
  const [showAllErrors, setShowAllErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)

  const errors: FieldErrors<OpportunityFormValues> = validateOpportunityForm(values)
  const hasErrors = Object.keys(errors).length > 0
  const selectedExposure = EXPOSURE_TYPES.find(item => item.value === values.exposureType)
  const writeDisabled = !editable || apiUnavailable || busy

  function setField<K extends keyof OpportunityFormValues>(key: K, nextValue: OpportunityFormValues[K]) {
    setValues(prev => ({ ...prev, [key]: nextValue }))
    setValidationNotice('')
    setSubmitError('')
  }

  function markTouched(key: keyof OpportunityFormValues) {
    setTouched(prev => ({ ...prev, [key]: true }))
  }

  function visibleError(key: keyof OpportunityFormValues): string | undefined {
    return (showAllErrors || touched[key]) ? errors[key] : undefined
  }

  function validateNow() {
    setShowAllErrors(true)
    setSubmitError('')
    if (hasErrors) {
      setValidationNotice('Fix the highlighted fields below before saving.')
    } else {
      setValidationNotice(
        apiUnavailable
          ? 'All opportunity fields are valid. Saving remains disabled until the Industry Opportunities API is available.'
          : 'All opportunity fields are valid.',
      )
    }
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setShowAllErrors(true)
    setValidationNotice('')
    setSubmitError('')
    if (hasErrors) {
      setValidationNotice('Fix the highlighted fields below before saving.')
      return
    }
    if (writeDisabled) return

    setBusy(true)
    try {
      const response = mode === 'create'
        ? await createIndustryOpportunity(values)
        : initialOpportunity
          ? await updateIndustryOpportunity(initialOpportunity.id, values)
          : { status: 'unavailable' as const, reason: 'No opportunity selected to update.' }

      if (response.status === 'unavailable') {
        setSubmitError(response.reason)
        return
      }
      onSaved()
    } catch (failure) {
      setSubmitError(formatApiError(failure, 'The opportunity could not be saved. Review the details and try again.'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="max-w-4xl space-y-5">
      {!editable && (
        <PendingApiNotice message="Only Industry Administrators can create or modify opportunities." />
      )}
      {apiUnavailable && editable && (
        <PendingApiNotice
          message={
            mode === 'edit' && !initialOpportunity
              ? 'No saved opportunity can be loaded yet because the Industry Opportunities API is pending. You can inspect and validate the edit form below; saving is disabled.'
              : 'Opportunity submission is disabled until Developer 1 implements the Industry Opportunities API. Client-side validation is active.'
          }
        />
      )}

      <form className={panel + ' space-y-5 p-6'} onSubmit={event => void handleSubmit(event)} noValidate>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 className="text-lg font-semibold">
              {mode === 'create' ? 'Create industrial opportunity' : 'Edit industrial opportunity'}
            </h2>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              Configure exposure type, delivery details, free or paid pricing, and participant eligibility.
            </p>
          </div>
          <Status value={values.status} />
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <label className="block text-sm font-medium sm:col-span-2">
            Opportunity title
            <input
              className={field + ' mt-1'}
              name="title"
              maxLength={160}
              value={values.title}
              onChange={event => setField('title', event.target.value)}
              onBlur={() => markTouched('title')}
              disabled={!editable || busy}
              aria-invalid={Boolean(visibleError('title'))}
              placeholder="e.g. Precision CNC & Automation Plant Visit"
              required
            />
            {visibleError('title') && (
              <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('title')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Exposure type
            <select
              className={field + ' mt-1'}
              name="exposureType"
              value={values.exposureType}
              onChange={event => setField('exposureType', event.target.value as ExposureType)}
              onBlur={() => markTouched('exposureType')}
              disabled={!editable || busy}
              aria-invalid={Boolean(visibleError('exposureType'))}
            >
              {EXPOSURE_TYPES.map(item => (
                <option key={item.value} value={item.value}>{item.label}</option>
              ))}
            </select>
            {selectedExposure && (
              <span className="mt-1 block text-xs text-[var(--text-muted)]">{selectedExposure.description}</span>
            )}
            {visibleError('exposureType') && (
              <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('exposureType')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Publication status
            <select
              className={field + ' mt-1'}
              name="status"
              value={values.status}
              onChange={event => setField('status', event.target.value as OpportunityStatus)}
              disabled={!editable || busy}
            >
              {(mode === 'create' ? (['DRAFT', 'PUBLISHED'] as OpportunityStatus[]) : OPPORTUNITY_STATUSES).map(item => (
                <option key={item} value={item}>{humanize(item)}</option>
              ))}
            </select>
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Description
            <textarea
              className={field + ' mt-1'}
              name="description"
              rows={4}
              maxLength={2000}
              value={values.description}
              onChange={event => setField('description', event.target.value)}
              onBlur={() => markTouched('description')}
              disabled={!editable || busy}
              aria-invalid={Boolean(visibleError('description'))}
              placeholder="Describe practical learning outcomes, host supervision, and schedule overview."
              required
            />
            {visibleError('description') && (
              <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('description')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Delivery mode
            <select
              className={field + ' mt-1'}
              name="deliveryMode"
              value={values.deliveryMode}
              onChange={event => setField('deliveryMode', event.target.value as DeliveryMode)}
              disabled={!editable || busy}
            >
              {DELIVERY_MODES.map(item => (
                <option key={item} value={item}>{humanize(item)}</option>
              ))}
            </select>
          </label>

          <label className="block text-sm font-medium">
            Facility / Location
            <input
              className={field + ' mt-1'}
              name="location"
              maxLength={255}
              value={values.location}
              onChange={event => setField('location', event.target.value)}
              onBlur={() => markTouched('location')}
              disabled={!editable || busy}
              aria-invalid={Boolean(visibleError('location'))}
              placeholder={values.deliveryMode === 'REMOTE' ? 'Optional for remote' : 'Plant, lab, or site address'}
            />
            {visibleError('location') && (
              <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('location')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Program pricing
            <select
              className={field + ' mt-1'}
              name="pricingType"
              value={values.pricingType}
              onChange={event => {
                const next = event.target.value as PricingType
                setValues(prev => ({
                  ...prev,
                  pricingType: next,
                  basePrice: next === 'FREE' ? '0' : prev.basePrice === '0' ? '' : prev.basePrice,
                }))
                setValidationNotice('')
              }}
              disabled={!editable || busy}
            >
              <option value="FREE">Free</option>
              <option value="PAID">Paid (college-settled)</option>
            </select>
          </label>

          {values.pricingType === 'PAID' ? (
            <div className="grid grid-cols-3 gap-2">
              <label className="col-span-2 block text-sm font-medium">
                Base fee
                <input
                  className={field + ' mt-1'}
                  name="basePrice"
                  inputMode="decimal"
                  value={values.basePrice}
                  onChange={event => setField('basePrice', event.target.value)}
                  onBlur={() => markTouched('basePrice')}
                  disabled={!editable || busy}
                  aria-invalid={Boolean(visibleError('basePrice'))}
                  placeholder="500.00"
                />
                {visibleError('basePrice') && (
                  <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('basePrice')}</span>
                )}
              </label>
              <label className="block text-sm font-medium">
                Currency
                <input
                  className={field + ' mt-1 uppercase'}
                  name="currency"
                  maxLength={3}
                  value={values.currency}
                  onChange={event => setField('currency', event.target.value.toUpperCase())}
                  onBlur={() => markTouched('currency')}
                  disabled={!editable || busy}
                  aria-invalid={Boolean(visibleError('currency'))}
                />
                {visibleError('currency') && (
                  <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('currency')}</span>
                )}
              </label>
            </div>
          ) : (
            <div className="flex items-end">
              <p className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-3 py-2 text-xs text-[var(--text-muted)]">
                Free exposure program (no fee charged to participating colleges).
              </p>
            </div>
          )}

          <label className="block text-sm font-medium sm:col-span-2">
            Eligibility criteria (optional)
            <textarea
              className={field + ' mt-1'}
              name="eligibilityCriteria"
              rows={2}
              maxLength={500}
              value={values.eligibilityCriteria}
              onChange={event => setField('eligibilityCriteria', event.target.value)}
              onBlur={() => markTouched('eligibilityCriteria')}
              disabled={!editable || busy}
              aria-invalid={Boolean(visibleError('eligibilityCriteria'))}
              placeholder="Allowed departments, academic years, or safety prerequisites."
            />
            {visibleError('eligibilityCriteria') && (
              <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('eligibilityCriteria')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Safety & PPE requirements (optional)
            <textarea
              className={field + ' mt-1'}
              name="safetyNotes"
              rows={2}
              maxLength={1000}
              value={values.safetyNotes}
              onChange={event => setField('safetyNotes', event.target.value)}
              onBlur={() => markTouched('safetyNotes')}
              disabled={!editable || busy}
              aria-invalid={Boolean(visibleError('safetyNotes'))}
              placeholder="Protective footwear, lab safety briefing, or age/equipment restrictions."
            />
            {visibleError('safetyNotes') && (
              <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('safetyNotes')}</span>
            )}
          </label>
        </div>

        {validationNotice && (
          <p role="status" className={`text-sm ${hasErrors ? 'text-[var(--status-error-text)]' : 'text-[var(--accent-primary)]'}`}>
            {validationNotice}
          </p>
        )}
        {submitError && <p role="alert" className="text-sm text-[var(--status-error-text)]">{submitError}</p>}

        <div className="flex flex-wrap items-center gap-3">
          <button type="submit" className={button} disabled={writeDisabled}>
            {busy ? 'Saving…' : mode === 'create' ? 'Save opportunity' : 'Update opportunity'}
          </button>
          {editable && (
            <button type="button" className={secondary} onClick={validateNow} disabled={busy}>
              Validate fields
            </button>
          )}
          <button type="button" className={secondary} onClick={onCancel} disabled={busy}>
            Back to directory
          </button>
        </div>
      </form>
    </div>
  )
}

function ScheduledSessionsView({
  opportunities,
  selectedOpportunity,
  onSelectOpportunity,
  editable,
}: {
  opportunities: Opportunity[]
  selectedOpportunity: Opportunity | null
  onSelectOpportunity: (opportunity: Opportunity | null) => void
  editable: boolean
}) {
  const [revision, setRevision] = useState(0)
  const [editingSession, setEditingSession] = useState<OpportunitySession | null>(null)
  const [values, setValues] = useState<SessionFormValues>(() =>
    toSessionFormValues(null, selectedOpportunity?.id ?? null),
  )
  const [touched, setTouched] = useState<Partial<Record<keyof SessionFormValues, boolean>>>({})
  const [showAllErrors, setShowAllErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)

  const sessionsResult = useSessionsData(selectedOpportunity?.id ?? null, revision)
  const sessionsService = sessionsResult.data
  const sessionsApiUnavailable = sessionsService?.status === 'unavailable'
  const sessions = sessionsService?.status === 'available' ? sessionsService.data : []

  const errors: FieldErrors<SessionFormValues> = validateSessionForm(values, opportunities.length > 0)
  const hasErrors = Object.keys(errors).length > 0
  const writeDisabled = !editable || sessionsApiUnavailable || busy || !selectedOpportunity

  function setField<K extends keyof SessionFormValues>(key: K, nextValue: SessionFormValues[K]) {
    setValues(prev => ({ ...prev, [key]: nextValue }))
    setValidationNotice('')
    setSubmitError('')
  }

  function markTouched(key: keyof SessionFormValues) {
    setTouched(prev => ({ ...prev, [key]: true }))
  }

  function visibleError(key: keyof SessionFormValues): string | undefined {
    return (showAllErrors || touched[key]) ? errors[key] : undefined
  }

  function handleOpportunityChange(rawId: string) {
    const match = opportunities.find(item => String(item.id) === rawId) ?? null
    onSelectOpportunity(match)
    setEditingSession(null)
    setValues(toSessionFormValues(null, match?.id ?? null))
    setShowAllErrors(false)
    setValidationNotice('')
  }

  function validateNow() {
    setShowAllErrors(true)
    setSubmitError('')
    if (hasErrors) {
      setValidationNotice('Fix the highlighted session fields below.')
    } else {
      setValidationNotice(
        sessionsApiUnavailable || !selectedOpportunity
          ? 'All session fields are valid. Persistence remains disabled until the Opportunity Sessions API is connected.'
          : 'All session fields are valid.',
      )
    }
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setShowAllErrors(true)
    setValidationNotice('')
    setSubmitError('')
    if (hasErrors) {
      setValidationNotice('Fix the highlighted session fields below.')
      return
    }
    if (writeDisabled || !selectedOpportunity) return

    setBusy(true)
    try {
      const response = editingSession
        ? await updateOpportunitySession(selectedOpportunity.id, editingSession.id, values, editingSession)
        : await createOpportunitySession(selectedOpportunity.id, values)
      if (response.status === 'unavailable') {
        setSubmitError(response.reason)
        return
      }
      setEditingSession(null)
      setValues(toSessionFormValues(null, selectedOpportunity.id))
      setShowAllErrors(false)
      setRevision(value => value + 1)
    } catch (failure) {
      setSubmitError(formatApiError(failure, 'The scheduled session could not be saved. Try again.'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-6">
      {sessionsService?.status === 'unavailable' && <PendingApiNotice message={sessionsService.reason} />}

      <section className={panel + ' p-5'}>
        <div className="flex flex-wrap items-end justify-between gap-4">
          <label className="min-w-64 flex-1 text-sm font-medium">
            Target opportunity
            <select
              className={field + ' mt-1'}
              value={selectedOpportunity ? String(selectedOpportunity.id) : ''}
              onChange={event => handleOpportunityChange(event.target.value)}
              disabled={opportunities.length === 0}
            >
              <option value="">
                {opportunities.length ? 'Select an opportunity' : 'No saved opportunities loaded yet'}
              </option>
              {opportunities.map(item => (
                <option key={item.id} value={item.id}>
                  {item.title} ({exposureTypeLabel(item.exposureType)})
                </option>
              ))}
            </select>
          </label>
          {selectedOpportunity && (
            <div className="text-sm text-[var(--text-muted)]">
              <span className="font-medium text-[var(--text-primary)]">{exposureTypeLabel(selectedOpportunity.exposureType)}</span>
              {' · '}
              <Status value={selectedOpportunity.status} />
            </div>
          )}
        </div>
      </section>

      <Loading result={sessionsResult}>
        <Table
          headers={['Session', 'Start', 'End', 'Capacity', 'Fee', 'State', 'Actions']}
          empty={
            selectedOpportunity
              ? 'No scheduled sessions exist for this opportunity yet.'
              : 'No scheduled sessions can be loaded until an opportunity is saved and selected.'
          }
        >
          {!!sessions.length && sessions.map(session => (
            <tr key={session.id}>
              <td className="font-medium">{session.title}</td>
              <td className="whitespace-nowrap">{dateTime(session.startAt)}</td>
              <td className="whitespace-nowrap">{dateTime(session.endAt)}</td>
              <td>{session.bookedCount}/{session.capacity}</td>
              <td>{session.pricingType === 'FREE' ? 'Free' : `${session.currency} ${session.price}`}</td>
              <td><Status value={session.state} /></td>
              <td>
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    className={secondary}
                    disabled={!editable || sessionsApiUnavailable}
                    onClick={() => {
                      setEditingSession(session)
                      setValues(toSessionFormValues(session, session.opportunityId))
                    }}
                  >
                    Edit
                  </button>
                  {editable && session.state === 'SCHEDULED' && (
                    <button
                      type="button"
                      className={secondary}
                      onClick={() => {
                        void updateOpportunitySessionStatus(session.opportunityId, session.id, 'OPEN')
                          .then(() => setRevision(value => value + 1))
                          .catch(failure => setSubmitError(formatApiError(failure, 'Could not open session.')))
                      }}
                    >
                      Open
                    </button>
                  )}
                  {editable && ['SCHEDULED', 'OPEN', 'FULL'].includes(session.state) && (
                    <button
                      type="button"
                      className={secondary}
                      onClick={() => {
                        void updateOpportunitySessionStatus(session.opportunityId, session.id, 'CANCELLED')
                          .then(() => setRevision(value => value + 1))
                          .catch(failure => setSubmitError(formatApiError(failure, 'Could not cancel session.')))
                      }}
                    >
                      Cancel
                    </button>
                  )}
                </div>
              </td>
            </tr>
          ))}
        </Table>
      </Loading>

      {editable && (
        <form className={panel + ' max-w-4xl space-y-4 p-6'} onSubmit={event => void handleSubmit(event)} noValidate>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-lg font-semibold">
              {editingSession ? 'Edit scheduled session' : 'Schedule new session'}
            </h2>
            {editingSession && (
              <button
                type="button"
                className={secondary}
                onClick={() => {
                  setEditingSession(null)
                  setValues(toSessionFormValues(null, selectedOpportunity?.id ?? null))
                }}
              >
                Cancel edit
              </button>
            )}
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <label className="block text-sm font-medium sm:col-span-2">
              Session / batch label
              <input
                className={field + ' mt-1'}
                name="sessionTitle"
                maxLength={120}
                value={values.title}
                onChange={event => setField('title', event.target.value)}
                onBlur={() => markTouched('title')}
                disabled={busy}
                aria-invalid={Boolean(visibleError('title'))}
                placeholder="e.g. Morning Batch A"
              />
              {visibleError('title') && (
                <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('title')}</span>
              )}
            </label>

            <label className="block text-sm font-medium">
              Start date & time
              <input
                type="datetime-local"
                className={field + ' mt-1'}
                name="startAt"
                value={values.startAt}
                onChange={event => setField('startAt', event.target.value)}
                onBlur={() => markTouched('startAt')}
                disabled={busy}
                aria-invalid={Boolean(visibleError('startAt'))}
              />
              {visibleError('startAt') && (
                <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('startAt')}</span>
              )}
            </label>

            <label className="block text-sm font-medium">
              End date & time
              <input
                type="datetime-local"
                className={field + ' mt-1'}
                name="endAt"
                value={values.endAt}
                onChange={event => setField('endAt', event.target.value)}
                onBlur={() => markTouched('endAt')}
                disabled={busy}
                aria-invalid={Boolean(visibleError('endAt'))}
              />
              {visibleError('endAt') && (
                <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('endAt')}</span>
              )}
            </label>

            <label className="block text-sm font-medium">
              Seat capacity
              <input
                type="number"
                min={1}
                max={5000}
                step={1}
                className={field + ' mt-1'}
                name="capacity"
                value={values.capacity}
                onChange={event => setField('capacity', event.target.value)}
                onBlur={() => markTouched('capacity')}
                disabled={busy}
                aria-invalid={Boolean(visibleError('capacity'))}
              />
              {visibleError('capacity') && (
                <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('capacity')}</span>
              )}
            </label>

            <label className="block text-sm font-medium">
              Session state
              <select
                className={field + ' mt-1'}
                name="state"
                value={values.state}
                onChange={event => setField('state', event.target.value as SessionState)}
                disabled={busy || !editingSession}
              >
                {SESSION_STATES.map(state => (
                  <option key={state} value={state}>{humanize(state)}</option>
                ))}
              </select>
            </label>

            <label className="block text-sm font-medium">
              Session pricing
              <select
                className={field + ' mt-1'}
                name="sessionPricingType"
                value={values.pricingType}
                onChange={event => {
                  const next = event.target.value as PricingType
                  setValues(prev => ({
                    ...prev,
                    pricingType: next,
                    price: next === 'FREE' ? '0' : prev.price === '0' ? '' : prev.price,
                  }))
                  setValidationNotice('')
                }}
                disabled={busy}
              >
                <option value="FREE">Free</option>
                <option value="PAID">Paid</option>
              </select>
            </label>

            {values.pricingType === 'PAID' && (
              <div className="grid grid-cols-3 gap-2">
                <label className="col-span-2 block text-sm font-medium">
                  Session fee
                  <input
                    className={field + ' mt-1'}
                    name="price"
                    inputMode="decimal"
                    value={values.price}
                    onChange={event => setField('price', event.target.value)}
                    onBlur={() => markTouched('price')}
                    disabled={busy}
                    aria-invalid={Boolean(visibleError('price'))}
                    placeholder="250.00"
                  />
                  {visibleError('price') && (
                    <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('price')}</span>
                  )}
                </label>
                <label className="block text-sm font-medium">
                  Currency
                  <input
                    className={field + ' mt-1 uppercase'}
                    name="sessionCurrency"
                    maxLength={3}
                    value={values.currency}
                    onChange={event => setField('currency', event.target.value.toUpperCase())}
                    onBlur={() => markTouched('currency')}
                    disabled={busy}
                    aria-invalid={Boolean(visibleError('currency'))}
                  />
                  {visibleError('currency') && (
                    <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{visibleError('currency')}</span>
                  )}
                </label>
              </div>
            )}
          </div>

          {validationNotice && (
            <p role="status" className={`text-sm ${hasErrors ? 'text-[var(--status-error-text)]' : 'text-[var(--accent-primary)]'}`}>
              {validationNotice}
            </p>
          )}
          {submitError && <p role="alert" className="text-sm text-[var(--status-error-text)]">{submitError}</p>}

          <div className="flex flex-wrap items-center gap-3">
            <button type="submit" className={button} disabled={writeDisabled}>
              {busy ? 'Saving…' : editingSession ? 'Save session changes' : 'Save session'}
            </button>
            <button type="button" className={secondary} onClick={validateNow} disabled={busy}>
              Validate session
            </button>
          </div>
        </form>
      )}
    </div>
  )
}

export default function IndustryOpportunitiesPanel({ editable }: { editable: boolean }) {
  const [tab, setTab] = useState<ViewTab>('directory')
  const [filters, setFilters] = useState<OpportunityFilterParams>({
    search: '',
    exposureType: '',
    status: '',
    pricingType: '',
    page: 0,
    size: 20,
  })
  const [revision, setRevision] = useState(0)
  const [selectedOpportunity, setSelectedOpportunity] = useState<Opportunity | null>(null)
  const [banner, setBanner] = useState('')

  const directoryResult = useOpportunityDirectory(filters, revision)
  const serviceResponse = directoryResult.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const opportunities = pageData?.items ?? []

  const tabs: { key: ViewTab; label: string; adminOnly?: boolean }[] = [
    { key: 'directory', label: 'Directory' },
    { key: 'create', label: 'Create opportunity', adminOnly: true },
    { key: 'edit', label: 'Edit opportunity', adminOnly: true },
    { key: 'sessions', label: 'Scheduled sessions' },
  ]
  const visibleTabs = tabs.filter(item => !item.adminOnly || editable)

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2" role="tablist" aria-label="Opportunity management views">
          {visibleTabs.map(item => (
            <button
              key={item.key}
              type="button"
              role="tab"
              aria-selected={tab === item.key}
              className={tab === item.key ? button : secondary}
              onClick={() => {
                setBanner('')
                setTab(item.key)
              }}
            >
              {item.label}
            </button>
          ))}
        </div>
        {editable && tab === 'directory' && (
          <button
            type="button"
            className={button}
            onClick={() => {
              setBanner('')
              setTab('create')
            }}
          >
            <Plus size={16} aria-hidden="true" />
            New opportunity
          </button>
        )}
      </div>

      {banner && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{banner}</p>}

      {tab === 'directory' && (
        <div className="space-y-5">
          {serviceResponse?.status === 'unavailable' && <PendingApiNotice message={serviceResponse.reason} />}

          <section className={panel + ' p-4'}>
            <h2 className="text-sm font-semibold text-[var(--text-primary)]">Supported industrial exposure types</h2>
            <div className="mt-3 grid gap-2 sm:grid-cols-2 lg:grid-cols-5">
              {EXPOSURE_TYPES.map(item => (
                <button
                  key={item.value}
                  type="button"
                  onClick={() =>
                    setFilters(prev => ({
                      ...prev,
                      exposureType: prev.exposureType === item.value ? '' : item.value,
                      page: 0,
                    }))
                  }
                  className={`rounded-lg border p-3 text-left text-xs transition-colors ${
                    filters.exposureType === item.value
                      ? 'border-[var(--border-gold)] bg-[#B68B35]/15 text-[var(--text-primary)]'
                      : 'border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] text-[var(--text-secondary)] hover:border-[var(--border-gold)]/60'
                  }`}
                >
                  <p className="font-semibold">{item.label}</p>
                  <p className="mt-1 text-[var(--text-muted)]">{item.description}</p>
                </button>
              ))}
            </div>
          </section>

          <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
            <SelectFilter
              label="Exposure type"
              value={filters.exposureType}
              options={EXPOSURE_TYPES.map(item => item.value)}
              onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
            />
            <SelectFilter
              label="Status"
              value={filters.status}
              options={OPPORTUNITY_STATUSES}
              onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
            />
            <SelectFilter
              label="Pricing"
              value={filters.pricingType}
              options={PRICING_TYPES}
              onChange={value => setFilters(prev => ({ ...prev, pricingType: value, page: 0 }))}
            />
            {(filters.search || filters.exposureType || filters.status || filters.pricingType) && (
              <button
                type="button"
                className={secondary}
                onClick={() =>
                  setFilters({
                    search: '',
                    exposureType: '',
                    status: '',
                    pricingType: '',
                    page: 0,
                    size: 20,
                  })
                }
              >
                Reset filters
              </button>
            )}
          </Filters>

          <Loading result={directoryResult}>
            <Table
              headers={['Opportunity', 'Exposure type', 'Delivery', 'Pricing', 'Sessions', 'Status', 'Actions']}
              empty={
                apiUnavailable
                  ? 'No opportunities can be loaded yet. Created programs and scheduled sessions will appear here once backend Opportunity APIs are ready.'
                  : 'No opportunities match the active search and filters.'
              }
            >
              {!!opportunities.length && opportunities.map(item => (
                <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
                  <td className="min-w-52">
                    <p className="font-semibold text-[var(--text-primary)]">{item.title}</p>
                    {item.location && <p className="text-xs text-[var(--text-muted)]">{item.location}</p>}
                  </td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td>{humanize(item.deliveryMode)}</td>
                  <td>{item.pricingType === 'FREE' ? 'Free' : `${item.currency} ${item.basePrice}`}</td>
                  <td>{item.sessionCount.toLocaleString()}</td>
                  <td><Status value={item.status} /></td>
                  <td>
                    <div className="flex flex-wrap gap-2">
                      {editable && (
                        <button
                          type="button"
                          className={secondary}
                          onClick={() => {
                            setSelectedOpportunity(item)
                            setTab('edit')
                          }}
                        >
                          <Pencil size={14} aria-hidden="true" />
                          Edit
                        </button>
                      )}
                      {editable && item.status !== 'PUBLISHED' && item.status !== 'ARCHIVED' && (
                        <button
                          type="button"
                          className={secondary}
                          onClick={() => {
                            void updateIndustryOpportunityStatus(item.id, 'PUBLISHED')
                              .then(() => {
                                setBanner(`Published "${item.title}".`)
                                setRevision(value => value + 1)
                              })
                              .catch(failure => setBanner(formatApiError(failure, 'Could not publish opportunity.')))
                          }}
                        >
                          Publish
                        </button>
                      )}
                      {editable && item.status === 'PUBLISHED' && (
                        <button
                          type="button"
                          className={secondary}
                          onClick={() => {
                            void updateIndustryOpportunityStatus(item.id, 'PAUSED')
                              .then(() => {
                                setBanner(`Paused "${item.title}".`)
                                setRevision(value => value + 1)
                              })
                              .catch(failure => setBanner(formatApiError(failure, 'Could not pause opportunity.')))
                          }}
                        >
                          Pause
                        </button>
                      )}
                      <button
                        type="button"
                        className={secondary}
                        onClick={() => {
                          setSelectedOpportunity(item)
                          setTab('sessions')
                        }}
                      >
                        <CalendarClock size={14} aria-hidden="true" />
                        Sessions
                      </button>
                    </div>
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
      )}

      {tab === 'create' && (
        <OpportunityFormView
          key="create"
          mode="create"
          editable={editable}
          apiUnavailable={apiUnavailable}
          initialOpportunity={null}
          onSaved={() => {
            setBanner('Opportunity saved.')
            setRevision(value => value + 1)
            setTab('directory')
          }}
          onCancel={() => setTab('directory')}
        />
      )}

      {tab === 'edit' && (
        <OpportunityFormView
          key={`edit-${selectedOpportunity?.id ?? 'none'}`}
          mode="edit"
          editable={editable}
          apiUnavailable={apiUnavailable}
          initialOpportunity={selectedOpportunity}
          onSaved={() => {
            setBanner('Opportunity updated.')
            setRevision(value => value + 1)
            setTab('directory')
          }}
          onCancel={() => setTab('directory')}
        />
      )}

      {tab === 'sessions' && (
        <ScheduledSessionsView
          opportunities={opportunities}
          selectedOpportunity={selectedOpportunity}
          onSelectOpportunity={setSelectedOpportunity}
          editable={editable}
        />
      )}
    </div>
  )
}
