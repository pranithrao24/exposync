import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, CheckCircle2, Plus, ShieldAlert } from 'lucide-react'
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
  createIndustryAssessment,
  listAssessmentCandidates,
  listIndustryAssessments,
  publishAssessmentResults,
  saveDraftAssessmentEvaluation,
} from '../../services/assessmentService'
import {
  ASSESSMENT_STATUSES,
  DEFAULT_ASSESSMENT_FORM,
  DEFAULT_EVALUATION_FORM,
  validateAssessmentEvaluationForm,
  validateAssessmentForm,
} from '../../types/assessment'
import type {
  AssessmentEvaluationFormValues,
  AssessmentFilterParams,
  AssessmentFormValues,
  AssessmentPage,
  AssessmentServiceResult,
  IndustryAssessmentCandidate,
  IndustryAssessmentItem,
} from '../../types/assessment'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'

type SubTab = 'directory' | 'create'

const DEFAULT_FILTERS: AssessmentFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  departmentId: '',
  opportunityId: '',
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

function useIndustryAssessments(filters: AssessmentFilterParams, revision: number) {
  const [data, setData] = useState<
    AssessmentServiceResult<AssessmentPage<IndustryAssessmentItem>> | undefined
  >(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listIndustryAssessments(filters)
      .then(response => {
        if (!active) return
        setData(response)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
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

function CreateAssessmentForm({
  canManageAssessments,
  apiUnavailable,
  onCreated,
  onCancel,
}: {
  canManageAssessments: boolean
  apiUnavailable: boolean
  onCreated: () => void
  onCancel: () => void
}) {
  const [values, setValues] = useState<AssessmentFormValues>(DEFAULT_ASSESSMENT_FORM)
  const [touched, setTouched] = useState<Record<string, boolean>>({})
  const [showErrors, setShowErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)

  const errors = validateAssessmentForm(values, false)
  const hasErrors = Object.keys(errors).length > 0
  const writeDisabled = !canManageAssessments || apiUnavailable || busy

  function setField<K extends keyof AssessmentFormValues>(key: K, nextValue: AssessmentFormValues[K]) {
    setValues(prev => ({ ...prev, [key]: nextValue }))
    setValidationNotice('')
    setSubmitError('')
  }

  function visibleError(key: keyof AssessmentFormValues) {
    return (showErrors || touched[key]) ? errors[key] : undefined
  }

  function validateNow() {
    setShowErrors(true)
    setSubmitError('')
    if (hasErrors) {
      setValidationNotice('Fix the highlighted assessment fields below.')
    } else {
      setValidationNotice(
        apiUnavailable
          ? 'All assessment fields are valid. Creation remains disabled until the Industry Assessment API is implemented.'
          : 'All assessment fields are valid.',
      )
    }
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setShowErrors(true)
    setValidationNotice('')
    setSubmitError('')
    if (hasErrors || writeDisabled) return

    setBusy(true)
    try {
      const response = await createIndustryAssessment(values)
      if (response.status === 'unavailable') {
        setSubmitError(response.reason)
        return
      }
      onCreated()
    } catch {
      setSubmitError('Assessment could not be created. Please review the form and try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="max-w-4xl space-y-5">
      {apiUnavailable && (
        <PendingNotice message="Assessment creation is disabled until Developer 1 implements the Industry Assessment APIs." />
      )}

      <form className={panel + ' space-y-5 p-6'} onSubmit={event => void handleSubmit(event)} noValidate>
        <h3 className="text-lg font-semibold">Create assessment</h3>

        <div className="grid gap-4 sm:grid-cols-2">
          <label className="block text-sm font-medium sm:col-span-2">
            Assessment title
            <input
              className={field + ' mt-1'}
              maxLength={160}
              value={values.title}
              onChange={event => setField('title', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, title: true }))}
              disabled={!canManageAssessments || busy}
              aria-invalid={Boolean(visibleError('title'))}
              placeholder="e.g. Final Practical Safety & Quality Assessment"
            />
            {visibleError('title') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('title')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Maximum marks
            <input
              type="number"
              min={1}
              max={1000}
              className={field + ' mt-1'}
              value={values.maxMarks}
              onChange={event => setField('maxMarks', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, maxMarks: true }))}
              disabled={!canManageAssessments || busy}
              aria-invalid={Boolean(visibleError('maxMarks'))}
            />
            {visibleError('maxMarks') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('maxMarks')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Submission deadline
            <input
              type="datetime-local"
              className={field + ' mt-1'}
              value={values.deadline}
              onChange={event => setField('deadline', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, deadline: true }))}
              disabled={!canManageAssessments || busy}
              aria-invalid={Boolean(visibleError('deadline'))}
            />
            {visibleError('deadline') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('deadline')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Assessment instructions
            <textarea
              className={field + ' mt-1'}
              rows={3}
              maxLength={1500}
              value={values.instructions}
              onChange={event => setField('instructions', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, instructions: true }))}
              disabled={!canManageAssessments || busy}
              aria-invalid={Boolean(visibleError('instructions'))}
              placeholder="Describe what participants must submit or demonstrate."
            />
            {visibleError('instructions') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('instructions')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Evaluation criteria
            <textarea
              className={field + ' mt-1'}
              rows={3}
              maxLength={1000}
              value={values.criteriaSummary}
              onChange={event => setField('criteriaSummary', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, criteriaSummary: true }))}
              disabled={!canManageAssessments || busy}
              aria-invalid={Boolean(visibleError('criteriaSummary'))}
              placeholder="Rubric skills, safety adherence, technical accuracy, and documentation quality."
            />
            {visibleError('criteriaSummary') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('criteriaSummary')}</span>
            )}
          </label>
        </div>

        {validationNotice && (
          <p role="status" className={`text-sm ${hasErrors ? 'text-rose-800' : 'text-teal-800'}`}>
            {validationNotice}
          </p>
        )}
        {submitError && <p role="alert" className="text-sm text-rose-800">{submitError}</p>}

        <div className="flex flex-wrap gap-3">
          <button type="submit" className={button} disabled={writeDisabled}>
            {busy ? 'Creating…' : 'Create assessment'}
          </button>
          {canManageAssessments && (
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

function AssessmentEvaluationDetail({
  assessment,
  canEvaluate,
  canPublish,
  apiUnavailable,
  onBack,
  onChanged,
}: {
  assessment: IndustryAssessmentItem
  canEvaluate: boolean
  canPublish: boolean
  apiUnavailable: boolean
  onBack: () => void
  onChanged: () => void
}) {
  const [candidatesState, setCandidatesState] = useState<
    AssessmentServiceResult<IndustryAssessmentCandidate[]> | undefined
  >(undefined)
  const [selectedCandidate, setSelectedCandidate] = useState<IndustryAssessmentCandidate | null>(null)
  const [evalValues, setEvalValues] = useState<AssessmentEvaluationFormValues>(DEFAULT_EVALUATION_FORM)
  const [rubricScores, setRubricScores] = useState<Record<number, string>>({})
  const [showErrors, setShowErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)
  const [dialogAction, setDialogAction] = useState<Action | null>(null)

  useEffect(() => {
    let active = true
    listAssessmentCandidates(assessment.id)
      .then(res => { if (active) setCandidatesState(res) })
      .catch(() => {
        if (active) {
          setCandidatesState({ status: 'unavailable', reason: 'Could not load assigned students.' })
        }
      })
    return () => { active = false }
  }, [assessment.id])

  const candidates = candidatesState?.status === 'available' ? candidatesState.data : []
  const errors = validateAssessmentEvaluationForm(
    evalValues,
    assessment.maxMarks,
    selectedCandidate?.rubricScores ?? [],
    rubricScores,
  )
  const hasErrors = Object.keys(errors).length > 0

  async function saveDraft(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setShowErrors(true)
    setValidationNotice('')
    setSubmitError('')
    if (hasErrors || !selectedCandidate || !canEvaluate || apiUnavailable || busy) return

    setBusy(true)
    try {
      const res = await saveDraftAssessmentEvaluation(
        assessment.id,
        selectedCandidate.id,
        evalValues,
        rubricScores,
      )
      if (res.status === 'unavailable') {
        setSubmitError(res.reason)
        return
      }
      onChanged()
    } catch {
      setSubmitError('Could not save draft evaluation.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-6">
      <button type="button" className={secondary} onClick={onBack}>
        <ArrowLeft size={16} aria-hidden="true" />
        Back to assessments
      </button>

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                {exposureTypeLabel(assessment.exposureType)}
              </span>
              <Status value={assessment.assessmentStatus} />
            </div>
            <h3 className="mt-3 text-xl font-bold">{assessment.title}</h3>
            <p className="mt-1 text-sm text-slate-600">
              {assessment.opportunityTitle} · Max marks: {assessment.maxMarks} · Deadline: {dateTime(assessment.deadline)}
            </p>
          </div>
          {canPublish && !assessment.resultsPublished && (
            <button
              type="button"
              className={button}
              disabled={apiUnavailable}
              onClick={() =>
                setDialogAction({
                  title: 'Publish assessment results',
                  description: `Publish approved results for "${assessment.title}" to students and colleges.`,
                  run: async reason => {
                    const res = await publishAssessmentResults(assessment.id, reason)
                    if (res.status === 'unavailable') throw new Error(res.reason)
                  },
                })
              }
            >
              <CheckCircle2 size={16} aria-hidden="true" />
              Publish results
            </button>
          )}
        </div>
        <p className="mt-4 text-sm text-slate-700">{assessment.instructions}</p>
      </section>

      <section className="space-y-3">
        <h4 className="text-base font-semibold">Assigned students & submissions</h4>
        <Table
          headers={['Student', 'College', 'Submitted', 'Draft marks', 'Status', 'Actions']}
          empty="No assigned student submissions available yet."
        >
          {!!candidates.length && candidates.map(cand => (
            <tr key={cand.id}>
              <td>
                <p className="font-medium">{cand.studentName}</p>
                <p className="text-xs text-slate-500">{cand.studentEmail}</p>
              </td>
              <td>{cand.collegeName ?? '—'}</td>
              <td className="whitespace-nowrap">{cand.submittedAt ? dateTime(cand.submittedAt) : 'Not submitted'}</td>
              <td>{cand.draftMarks !== null ? `${cand.draftMarks} / ${assessment.maxMarks}` : '—'}</td>
              <td><Status value={cand.evaluationStatus} /></td>
              <td>
                <button
                  type="button"
                  className={secondary}
                  onClick={() => {
                    setSelectedCandidate(cand)
                    setEvalValues({
                      marks: cand.draftMarks !== null ? String(cand.draftMarks) : '',
                      grade: cand.draftGrade ?? '',
                      feedback: cand.draftFeedback ?? '',
                    })
                    const initRubrics: Record<number, string> = {}
                    cand.rubricScores.forEach(item => {
                      initRubrics[item.id] = item.awardedScore !== null ? String(item.awardedScore) : ''
                    })
                    setRubricScores(initRubrics)
                  }}
                >
                  Evaluate
                </button>
              </td>
            </tr>
          ))}
        </Table>
      </section>

      {selectedCandidate && (
        <form className={panel + ' space-y-4 p-6'} onSubmit={event => void saveDraft(event)} noValidate>
          <h4 className="text-lg font-semibold">Draft evaluation · {selectedCandidate.studentName}</h4>
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="block text-sm font-medium">
              Marks (0 – {assessment.maxMarks})
              <input
                type="number"
                min={0}
                max={assessment.maxMarks}
                step="0.5"
                className={field + ' mt-1'}
                value={evalValues.marks}
                onChange={event => setEvalValues(prev => ({ ...prev, marks: event.target.value }))}
                disabled={!canEvaluate || busy}
              />
              {showErrors && errors.marks && (
                <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.marks}</span>
              )}
            </label>
            <label className="block text-sm font-medium">
              Grade (optional)
              <input
                className={field + ' mt-1'}
                maxLength={24}
                value={evalValues.grade}
                onChange={event => setEvalValues(prev => ({ ...prev, grade: event.target.value }))}
                disabled={!canEvaluate || busy}
                placeholder="e.g. A / Pass"
              />
            </label>
          </div>
          <label className="block text-sm font-medium">
            Mentor feedback
            <textarea
              className={field + ' mt-1'}
              rows={3}
              maxLength={1500}
              value={evalValues.feedback}
              onChange={event => setEvalValues(prev => ({ ...prev, feedback: event.target.value }))}
              disabled={!canEvaluate || busy}
            />
            {showErrors && errors.feedback && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.feedback}</span>
            )}
          </label>
          {showErrors && errors.rubric && (
            <p role="alert" className="text-xs text-rose-800">{errors.rubric}</p>
          )}
          {validationNotice && (
            <p role="status" className={`text-sm ${hasErrors ? 'text-rose-800' : 'text-teal-800'}`}>
              {validationNotice}
            </p>
          )}
          {submitError && <p role="alert" className="text-sm text-rose-800">{submitError}</p>}
          <div className="flex flex-wrap gap-3">
            <button type="submit" className={button} disabled={!canEvaluate || apiUnavailable || busy}>
              Save draft evaluation
            </button>
            <button
              type="button"
              className={secondary}
              onClick={() => {
                setShowErrors(true)
                setValidationNotice(hasErrors ? 'Fix highlighted evaluation fields.' : 'Evaluation fields are valid.')
              }}
            >
              Validate evaluation
            </button>
          </div>
        </form>
      )}

      {dialogAction && (
        <ActionDialog
          action={dialogAction}
          close={() => setDialogAction(null)}
          completed={() => {
            setDialogAction(null)
            onChanged()
          }}
        />
      )}
    </div>
  )
}

export default function IndustryAssessmentPanel({
  canManageAssessments,
  canEvaluate,
  canPublish,
}: {
  canManageAssessments: boolean
  canEvaluate: boolean
  canPublish: boolean
}) {
  const [tab, setTab] = useState<SubTab>('directory')
  const [filters, setFilters] = useState<AssessmentFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedAssessment, setSelectedAssessment] = useState<IndustryAssessmentItem | null>(null)
  const [notice, setNotice] = useState('')

  const state = useIndustryAssessments(filters, revision)
  const serviceResponse = state.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const items = pageData?.items ?? []

  if (selectedAssessment) {
    return (
      <AssessmentEvaluationDetail
        assessment={selectedAssessment}
        canEvaluate={canEvaluate}
        canPublish={canPublish}
        apiUnavailable={apiUnavailable}
        onBack={() => setSelectedAssessment(null)}
        onChanged={() => {
          setSelectedAssessment(null)
          setNotice('Assessment updated.')
          setRevision(value => value + 1)
        }}
      />
    )
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2" role="tablist" aria-label="Industry assessment views">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'directory'}
            className={tab === 'directory' ? button : secondary}
            onClick={() => setTab('directory')}
          >
            Assessments
          </button>
          {canManageAssessments && (
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'create'}
              className={tab === 'create' ? button : secondary}
              onClick={() => setTab('create')}
            >
              <Plus size={16} aria-hidden="true" />
              Create Assessment
            </button>
          )}
        </div>
      </div>

      {!canPublish && (
        <PendingNotice message="Draft evaluations are saved per assignment. Publishing assessment results to students and colleges requires Industry Administrator authority." />
      )}

      {notice && <p role="status" className="text-sm font-medium text-teal-800">{notice}</p>}

      {tab === 'create' ? (
        <CreateAssessmentForm
          canManageAssessments={canManageAssessments}
          apiUnavailable={apiUnavailable}
          onCreated={() => {
            setNotice('Assessment created.')
            setRevision(value => value + 1)
            setTab('directory')
          }}
          onCancel={() => setTab('directory')}
        />
      ) : (
        <div className="space-y-5">
          {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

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
              options={ASSESSMENT_STATUSES}
              onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
            />
            {(filters.search || filters.exposureType || filters.status) && (
              <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
                Reset filters
              </button>
            )}
          </Filters>

          <Loading result={state}>
            <Table
              headers={['Assessment', 'Exposure type', 'Max marks', 'Deadline', 'Assigned', 'Status', 'Actions']}
              empty={
                apiUnavailable
                  ? 'No assessments can be loaded yet. Created assessments, rubric evaluations and published results will appear here once Developer 1 completes the Assessment APIs.'
                  : 'No assessments match these filters.'
              }
            >
              {!!items.length && items.map(item => (
                <tr key={item.id} className="hover:bg-slate-50">
                  <td className="min-w-48">
                    <p className="font-semibold text-slate-900">{item.title}</p>
                    <p className="text-xs text-slate-500">{item.opportunityTitle}</p>
                  </td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td>{item.maxMarks}</td>
                  <td className="whitespace-nowrap">{dateTime(item.deadline)}</td>
                  <td>{item.evaluatedCount}/{item.assignedCount}</td>
                  <td><Status value={item.assessmentStatus} /></td>
                  <td>
                    <button type="button" className={secondary} onClick={() => setSelectedAssessment(item)}>
                      Review & grade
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
      )}
    </div>
  )
}
