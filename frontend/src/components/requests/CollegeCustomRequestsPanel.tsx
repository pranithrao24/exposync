import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, Plus, ShieldAlert } from 'lucide-react'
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
import { dateTime } from '../../pages/admin/adminData'
import {
  fetchCollegeDepartmentsForRequests,
  listCollegeCustomRequests,
  listVerifiedIndustriesForCustomRequest,
  submitCollegeCustomRequest,
} from '../../services/requestService'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { ExposureType } from '../../types/opportunity'
import {
  CUSTOM_REQUEST_STATUSES,
  DEFAULT_CUSTOM_REQUEST_FORM,
  validateCustomRequestForm,
} from '../../types/request'
import type {
  CollegeDepartmentOption,
  CustomExposureRequest,
  CustomRequestFormValues,
  IndustryOption,
  RequestFilterParams,
  RequestPage,
  RequestServiceResult,
} from '../../types/request'

type SubView = 'list' | 'create'

const DEFAULT_FILTERS: RequestFilterParams = {
  search: '',
  exposureType: '',
  status: '',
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

function useCustomRequestResources(filters: RequestFilterParams, revision: number) {
  const [data, setData] = useState<{
    history: RequestServiceResult<RequestPage<CustomExposureRequest>>
    industries: RequestServiceResult<IndustryOption[]>
    departments: CollegeDepartmentOption[]
    departmentsError: boolean
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listCollegeCustomRequests(filters),
      listVerifiedIndustriesForCustomRequest(),
      fetchCollegeDepartmentsForRequests()
        .then(items => ({ items: items.filter(item => item.active), error: false }))
        .catch(() => ({ items: [] as CollegeDepartmentOption[], error: true })),
    ])
      .then(([history, industries, deptResult]) => {
        if (!active) return
        setData({
          history,
          industries,
          departments: deptResult.items,
          departmentsError: deptResult.error,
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

function CustomRequestDetailView({
  request,
  onBack,
}: {
  request: CustomExposureRequest
  onBack: () => void
}) {
  return (
    <div className="space-y-5">
      <button type="button" className={secondary} onClick={onBack}>
        <ArrowLeft size={16} aria-hidden="true" />
        Back to custom requests
      </button>

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                {exposureTypeLabel(request.exposureType)}
              </span>
              <Status value={request.status} />
            </div>
            <h3 className="mt-3 text-xl font-bold text-slate-900">{request.title}</h3>
            <p className="mt-1 text-sm text-slate-600">
              Target industry: {request.industryName ?? `Industry #${request.industryId}`}
            </p>
          </div>
          <div className="rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-sm">
            <p className="text-xs text-slate-500">Participating students</p>
            <p className="mt-1 text-lg font-bold">{request.participantCount}</p>
          </div>
        </div>

        <dl className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-3">
          <div>
            <dt className="text-slate-500">Department / Program</dt>
            <dd className="mt-1 font-medium">{request.departmentName}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Preferred dates</dt>
            <dd className="mt-1 font-medium">
              {request.preferredStartDate} to {request.preferredEndDate}
            </dd>
          </div>
          <div>
            <dt className="text-slate-500">Submitted</dt>
            <dd className="mt-1 font-medium">{dateTime(request.createdAt)}</dd>
          </div>
        </dl>

        <div className="mt-5 space-y-4 border-t border-slate-100 pt-4 text-sm">
          <div>
            <h4 className="font-semibold text-slate-800">Learning objectives</h4>
            <p className="mt-1 whitespace-pre-line text-slate-700">{request.learningObjectives}</p>
          </div>
          {request.specialRequirements && (
            <div>
              <h4 className="font-semibold text-slate-800">Special requirements</h4>
              <p className="mt-1 whitespace-pre-line text-slate-700">{request.specialRequirements}</p>
            </div>
          )}
          {request.additionalNotes && (
            <div>
              <h4 className="font-semibold text-slate-800">Additional notes</h4>
              <p className="mt-1 whitespace-pre-line text-slate-700">{request.additionalNotes}</p>
            </div>
          )}
        </div>
      </section>

      <section className={panel + ' p-6'}>
        <h4 className="text-base font-semibold">Industry review & schedule outcome</h4>
        {request.reviewerRemarks ? (
          <div className="mt-2 space-y-1 text-sm">
            <p className="text-slate-700">{request.reviewerRemarks}</p>
            <p className="text-xs text-slate-500">
              {request.reviewedByName ?? 'Industry reviewer'}
              {request.reviewedAt ? ` · ${dateTime(request.reviewedAt)}` : ''}
            </p>
          </div>
        ) : (
          <p className="mt-2 text-sm text-slate-600">No industry review remarks recorded yet.</p>
        )}
      </section>
    </div>
  )
}

function CustomRequestForm({
  canSubmit,
  industries,
  industriesUnavailableReason,
  departments,
  departmentsError,
  apiUnavailable,
  onSubmitted,
  onCancel,
}: {
  canSubmit: boolean
  industries: IndustryOption[]
  industriesUnavailableReason: string | null
  departments: CollegeDepartmentOption[]
  departmentsError: boolean
  apiUnavailable: boolean
  onSubmitted: () => void
  onCancel: () => void
}) {
  const [values, setValues] = useState<CustomRequestFormValues>(DEFAULT_CUSTOM_REQUEST_FORM)
  const [touched, setTouched] = useState<Partial<Record<keyof CustomRequestFormValues, boolean>>>({})
  const [showAllErrors, setShowAllErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)

  const hasDepartments = departments.length > 0
  const errors = validateCustomRequestForm(values, {
    requireIndustry: industries.length > 0,
    hasDepartmentOptions: hasDepartments,
  })
  const hasErrors = Object.keys(errors).length > 0
  const selectedExposure = EXPOSURE_TYPES.find(item => item.value === values.exposureType)
  const writeDisabled = !canSubmit || apiUnavailable || Boolean(industriesUnavailableReason) || busy

  function setField<K extends keyof CustomRequestFormValues>(key: K, nextValue: CustomRequestFormValues[K]) {
    setValues(prev => ({ ...prev, [key]: nextValue }))
    setValidationNotice('')
    setSubmitError('')
  }

  function markTouched(key: keyof CustomRequestFormValues) {
    setTouched(prev => ({ ...prev, [key]: true }))
  }

  function visibleError(key: keyof CustomRequestFormValues) {
    return (showAllErrors || touched[key]) ? errors[key] : undefined
  }

  function validateNow() {
    setShowAllErrors(true)
    setSubmitError('')
    if (hasErrors) {
      setValidationNotice('Fix the highlighted fields below.')
    } else {
      setValidationNotice(
        apiUnavailable || industriesUnavailableReason
          ? 'All custom request fields are valid. Submission remains disabled until backend Custom Request and Verified Industry endpoints are available.'
          : 'All custom request fields are valid.',
      )
    }
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setShowAllErrors(true)
    setValidationNotice('')
    setSubmitError('')
    if (hasErrors || writeDisabled) return

    setBusy(true)
    try {
      const response = await submitCollegeCustomRequest(values)
      if (response.status === 'unavailable') {
        setSubmitError(response.reason)
        return
      }
      onSubmitted()
    } catch {
      setSubmitError('The custom exposure request could not be submitted. Please try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="max-w-4xl space-y-5">
      {!canSubmit && (
        <PendingNotice message="Only College Administrators can submit college-wide custom exposure requests." />
      )}
      {canSubmit && (apiUnavailable || industriesUnavailableReason) && (
        <PendingNotice
          message={
            industriesUnavailableReason
              ?? 'Custom exposure request submission is disabled until Developer 1 implements the backend Custom Request endpoints.'
          }
        />
      )}

      <form className={panel + ' space-y-5 p-6'} onSubmit={event => void handleSubmit(event)} noValidate>
        <div>
          <h3 className="text-lg font-semibold">Request custom industrial exposure</h3>
          <p className="mt-1 text-sm text-slate-600">
            Propose a tailored visit, training, shadowing, live project or supervised equipment session for your students.
          </p>
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <label className="block text-sm font-medium sm:col-span-2">
            Target verified industry
            <select
              className={field + ' mt-1'}
              name="industryId"
              value={values.industryId}
              onChange={event => setField('industryId', event.target.value)}
              onBlur={() => markTouched('industryId')}
              disabled={!canSubmit || industries.length === 0 || busy}
              aria-invalid={Boolean(visibleError('industryId'))}
            >
              <option value="">
                {industries.length ? 'Select target industry' : 'Verified industries lookup pending backend API'}
              </option>
              {industries.map(item => (
                <option key={item.id} value={item.id}>{item.name}</option>
              ))}
            </select>
            {visibleError('industryId') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('industryId')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Request title
            <input
              className={field + ' mt-1'}
              name="title"
              maxLength={160}
              value={values.title}
              onChange={event => setField('title', event.target.value)}
              onBlur={() => markTouched('title')}
              disabled={!canSubmit || busy}
              aria-invalid={Boolean(visibleError('title'))}
              placeholder="e.g. Third-Year Robotics & PLC Practical Training Cohort"
            />
            {visibleError('title') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('title')}</span>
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
              disabled={!canSubmit || busy}
              aria-invalid={Boolean(visibleError('exposureType'))}
            >
              {EXPOSURE_TYPES.map(item => (
                <option key={item.value} value={item.value}>{item.label}</option>
              ))}
            </select>
            {selectedExposure && (
              <span className="mt-1 block text-xs text-slate-600">{selectedExposure.description}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Number of participating students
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
              disabled={!canSubmit || busy}
              aria-invalid={Boolean(visibleError('participantCount'))}
            />
            {visibleError('participantCount') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('participantCount')}</span>
            )}
          </label>

          {hasDepartments ? (
            <label className="block text-sm font-medium sm:col-span-2">
              Department
              <select
                className={field + ' mt-1'}
                name="departmentId"
                value={values.departmentId}
                onChange={event => {
                  const dept = departments.find(item => String(item.id) === event.target.value)
                  setValues(prev => ({
                    ...prev,
                    departmentId: event.target.value,
                    departmentName: dept?.name ?? '',
                  }))
                  setValidationNotice('')
                }}
                onBlur={() => markTouched('departmentId')}
                disabled={!canSubmit || busy}
                aria-invalid={Boolean(visibleError('departmentId'))}
              >
                <option value="">Select active college department</option>
                {departments.map(dept => (
                  <option key={dept.id} value={dept.id}>{dept.name}</option>
                ))}
              </select>
              {visibleError('departmentId') && (
                <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('departmentId')}</span>
              )}
            </label>
          ) : (
            <label className="block text-sm font-medium sm:col-span-2">
              Department or academic program
              <input
                className={field + ' mt-1'}
                name="departmentName"
                maxLength={120}
                value={values.departmentName}
                onChange={event => setField('departmentName', event.target.value)}
                onBlur={() => markTouched('departmentName')}
                disabled={!canSubmit || busy}
                aria-invalid={Boolean(visibleError('departmentName'))}
                placeholder="e.g. Mechanical Engineering"
              />
              {departmentsError && (
                <span className="mt-1 block text-xs text-slate-600">
                  Active college departments could not be loaded; enter the academic program name manually.
                </span>
              )}
              {visibleError('departmentName') && (
                <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('departmentName')}</span>
              )}
            </label>
          )}

          <label className="block text-sm font-medium">
            Preferred start date
            <input
              type="date"
              className={field + ' mt-1'}
              name="preferredStartDate"
              value={values.preferredStartDate}
              onChange={event => setField('preferredStartDate', event.target.value)}
              onBlur={() => markTouched('preferredStartDate')}
              disabled={!canSubmit || busy}
              aria-invalid={Boolean(visibleError('preferredStartDate'))}
            />
            {visibleError('preferredStartDate') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('preferredStartDate')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Preferred end date
            <input
              type="date"
              className={field + ' mt-1'}
              name="preferredEndDate"
              value={values.preferredEndDate}
              onChange={event => setField('preferredEndDate', event.target.value)}
              onBlur={() => markTouched('preferredEndDate')}
              disabled={!canSubmit || busy}
              aria-invalid={Boolean(visibleError('preferredEndDate'))}
            />
            {visibleError('preferredEndDate') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('preferredEndDate')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Learning objectives
            <textarea
              className={field + ' mt-1'}
              name="learningObjectives"
              rows={3}
              maxLength={1500}
              value={values.learningObjectives}
              onChange={event => setField('learningObjectives', event.target.value)}
              onBlur={() => markTouched('learningObjectives')}
              disabled={!canSubmit || busy}
              aria-invalid={Boolean(visibleError('learningObjectives'))}
              placeholder="Outline curriculum outcomes, equipment exposure or mentor supervision goals."
            />
            {visibleError('learningObjectives') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('learningObjectives')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Special requirements (optional)
            <textarea
              className={field + ' mt-1'}
              name="specialRequirements"
              rows={2}
              maxLength={1000}
              value={values.specialRequirements}
              onChange={event => setField('specialRequirements', event.target.value)}
              onBlur={() => markTouched('specialRequirements')}
              disabled={!canSubmit || busy}
              aria-invalid={Boolean(visibleError('specialRequirements'))}
              placeholder="Accessibility accommodations, faculty escort notes, or lab safety clearances."
            />
            {visibleError('specialRequirements') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('specialRequirements')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Additional notes (optional)
            <textarea
              className={field + ' mt-1'}
              name="additionalNotes"
              rows={2}
              maxLength={1000}
              value={values.additionalNotes}
              onChange={event => setField('additionalNotes', event.target.value)}
              onBlur={() => markTouched('additionalNotes')}
              disabled={!canSubmit || busy}
              aria-invalid={Boolean(visibleError('additionalNotes'))}
              placeholder="Flexible batch dates or academic calendar constraints."
            />
            {visibleError('additionalNotes') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('additionalNotes')}</span>
            )}
          </label>
        </div>

        {validationNotice && (
          <p role="status" className={`text-sm ${hasErrors ? 'text-rose-800' : 'text-teal-800'}`}>
            {validationNotice}
          </p>
        )}
        {submitError && <p role="alert" className="text-sm text-rose-800">{submitError}</p>}

        <div className="flex flex-wrap items-center gap-3">
          <button type="submit" className={button} disabled={writeDisabled}>
            {busy ? 'Submitting…' : 'Submit custom request'}
          </button>
          {canSubmit && (
            <button type="button" className={secondary} onClick={validateNow} disabled={busy}>
              Validate request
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

export default function CollegeCustomRequestsPanel({ canSubmit }: { canSubmit: boolean }) {
  const [subView, setSubView] = useState<SubView>('list')
  const [filters, setFilters] = useState<RequestFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedRequest, setSelectedRequest] = useState<CustomExposureRequest | null>(null)

  const resources = useCustomRequestResources(filters, revision)
  const historyResponse = resources.data?.history
  const industriesResponse = resources.data?.industries
  const apiUnavailable = historyResponse?.status === 'unavailable'
  const pageData = historyResponse?.status === 'available' ? historyResponse.data : null
  const requests = pageData?.items ?? []

  if (selectedRequest) {
    return <CustomRequestDetailView request={selectedRequest} onBack={() => setSelectedRequest(null)} />
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2" role="tablist" aria-label="College custom request views">
          <button
            type="button"
            role="tab"
            aria-selected={subView === 'list'}
            className={subView === 'list' ? button : secondary}
            onClick={() => setSubView('list')}
          >
            Request History
          </button>
          {canSubmit && (
            <button
              type="button"
              role="tab"
              aria-selected={subView === 'create'}
              className={subView === 'create' ? button : secondary}
              onClick={() => setSubView('create')}
            >
              <Plus size={16} aria-hidden="true" />
              New Custom Request
            </button>
          )}
        </div>
      </div>

      <Loading result={resources}>
        {resources.data && (
          subView === 'create' ? (
            <CustomRequestForm
              canSubmit={canSubmit}
              industries={industriesResponse?.status === 'available' ? industriesResponse.data : []}
              industriesUnavailableReason={
                industriesResponse?.status === 'unavailable' ? industriesResponse.reason : null
              }
              departments={resources.data.departments}
              departmentsError={resources.data.departmentsError}
              apiUnavailable={apiUnavailable}
              onSubmitted={() => {
                setRevision(value => value + 1)
                setSubView('list')
              }}
              onCancel={() => setSubView('list')}
            />
          ) : (
            <div className="space-y-5">
              {historyResponse?.status === 'unavailable' && <PendingNotice message={historyResponse.reason} />}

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
                  options={CUSTOM_REQUEST_STATUSES}
                  onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
                />
                {(filters.search || filters.exposureType || filters.status) && (
                  <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
                    Reset filters
                  </button>
                )}
              </Filters>

              <Table
                headers={['Request title', 'Target industry', 'Exposure type', 'Students', 'Preferred dates', 'Status', 'Actions']}
                empty={
                  apiUnavailable
                    ? 'No custom exposure requests can be loaded yet. Submitted requests will appear here once Developer 1 completes the College Custom Request API.'
                    : 'No custom exposure requests match these filters.'
                }
              >
                {!!requests.length && requests.map(item => (
                  <tr key={item.id} className="hover:bg-slate-50">
                    <td className="min-w-48">
                      <p className="font-semibold text-slate-900">{item.title}</p>
                      <p className="text-xs text-slate-500">{item.departmentName}</p>
                    </td>
                    <td>{item.industryName ?? `Industry #${item.industryId}`}</td>
                    <td>{exposureTypeLabel(item.exposureType)}</td>
                    <td>{item.participantCount}</td>
                    <td className="whitespace-nowrap">{item.preferredStartDate} – {item.preferredEndDate}</td>
                    <td><Status value={item.status} /></td>
                    <td>
                      <button type="button" className={secondary} onClick={() => setSelectedRequest(item)}>
                        View details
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
    </div>
  )
}
