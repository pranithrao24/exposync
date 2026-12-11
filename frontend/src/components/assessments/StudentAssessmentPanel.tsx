import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, Award, ShieldAlert, Upload } from 'lucide-react'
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
import { listStudentAssessments, submitStudentAssessment } from '../../services/assessmentService'
import {
  ASSESSMENT_STATUSES,
  DEFAULT_ASSESSMENT_SUBMISSION_FORM,
  validateAssessmentSubmissionForm,
} from '../../types/assessment'
import type {
  AssessmentFilterParams,
  AssessmentPage,
  AssessmentServiceResult,
  AssessmentSubmissionFormValues,
  StudentAssessment,
} from '../../types/assessment'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import { SUBMISSION_FILE_ACCEPT } from '../../types/project'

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

function useStudentAssessments(filters: AssessmentFilterParams, revision: number) {
  const [data, setData] = useState<
    AssessmentServiceResult<AssessmentPage<StudentAssessment>> | undefined
  >(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listStudentAssessments(filters)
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

function StudentAssessmentDetail({
  assessment,
  apiUnavailable,
  onBack,
  onSubmitted,
}: {
  assessment: StudentAssessment
  apiUnavailable: boolean
  onBack: () => void
  onSubmitted: () => void
}) {
  const [values, setValues] = useState<AssessmentSubmissionFormValues>(DEFAULT_ASSESSMENT_SUBMISSION_FORM)
  const [touched, setTouched] = useState<Record<string, boolean>>({})
  const [showErrors, setShowErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)

  const errors = validateAssessmentSubmissionForm(values)
  const hasErrors = Object.keys(errors).length > 0
  const writeDisabled = apiUnavailable || busy || assessment.resultsPublished

  function setField<K extends keyof AssessmentSubmissionFormValues>(
    key: K,
    nextValue: AssessmentSubmissionFormValues[K],
  ) {
    setValues(prev => ({ ...prev, [key]: nextValue }))
    setValidationNotice('')
    setSubmitError('')
  }

  function validateNow() {
    setShowErrors(true)
    setSubmitError('')
    if (hasErrors) {
      setValidationNotice('Fix the highlighted submission fields below.')
    } else {
      setValidationNotice(
        apiUnavailable
          ? 'Submission fields and file attachment are valid. Submission remains disabled until the Assessment Submission API is available.'
          : 'Submission fields are valid.',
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
      const response = await submitStudentAssessment(assessment.id, values)
      if (response.status === 'unavailable') {
        setSubmitError(response.reason)
        return
      }
      onSubmitted()
    } catch {
      setSubmitError('Assessment submission failed. Please try again.')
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

      {apiUnavailable && (
        <PendingNotice message="Assessment submission is disabled until Developer 1 implements the Assessment APIs." />
      )}

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="max-w-3xl">
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                {exposureTypeLabel(assessment.exposureType)}
              </span>
              <Status value={assessment.assessmentStatus} />
              <Status value={assessment.submissionStatus} />
            </div>
            <h3 className="mt-3 text-2xl font-bold">{assessment.title}</h3>
            <p className="mt-1 text-sm text-slate-600">
              {assessment.industryName ?? `Industry #${assessment.industryId}`} · {assessment.opportunityTitle}
              {assessment.projectTitle ? ` · ${assessment.projectTitle}` : ''}
            </p>
          </div>
          <div className="rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-sm">
            <p className="text-xs text-slate-500">Maximum marks</p>
            <p className="mt-1 text-lg font-bold">{assessment.maxMarks}</p>
          </div>
        </div>

        <dl className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-3">
          <div>
            <dt className="text-slate-500">Assessor / mentor</dt>
            <dd className="mt-1 font-medium">{assessment.mentorName ?? 'Assigned supervisor'}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Deadline</dt>
            <dd className="mt-1 font-medium">{dateTime(assessment.deadline)}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Submitted at</dt>
            <dd className="mt-1 font-medium">
              {assessment.submittedAt ? dateTime(assessment.submittedAt) : 'Not submitted'}
            </dd>
          </div>
        </dl>

        <div className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm lg:grid-cols-2">
          <div>
            <h4 className="font-semibold text-slate-800">Instructions</h4>
            <p className="mt-1 whitespace-pre-line text-slate-700">{assessment.instructions}</p>
          </div>
          <div>
            <h4 className="font-semibold text-slate-800">Evaluation criteria</h4>
            <p className="mt-1 whitespace-pre-line text-slate-700">{assessment.criteriaSummary}</p>
          </div>
        </div>
      </section>

      <section className={panel + ' p-6'}>
        <h4 className="flex items-center gap-2 text-lg font-semibold">
          <Award size={18} className="text-teal-800" aria-hidden="true" />
          Published evaluation & results
        </h4>
        {assessment.resultsPublished ? (
          <div className="mt-4 space-y-4">
            <dl className="grid gap-4 text-sm sm:grid-cols-3">
              <div>
                <dt className="text-slate-500">Awarded marks</dt>
                <dd className="mt-1 text-lg font-bold text-slate-900">
                  {assessment.awardedMarks !== null ? `${assessment.awardedMarks} / ${assessment.maxMarks}` : '—'}
                </dd>
              </div>
              <div>
                <dt className="text-slate-500">Grade</dt>
                <dd className="mt-1 font-semibold">{assessment.grade ?? '—'}</dd>
              </div>
              <div>
                <dt className="text-slate-500">Published at</dt>
                <dd className="mt-1 font-medium">
                  {assessment.evaluatedAt ? dateTime(assessment.evaluatedAt) : '—'}
                </dd>
              </div>
            </dl>
            {assessment.mentorFeedback && (
              <div className="rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm">
                <p className="font-semibold text-slate-800">Mentor feedback</p>
                <p className="mt-1 whitespace-pre-line text-slate-700">{assessment.mentorFeedback}</p>
              </div>
            )}
            {assessment.rubricScores.length > 0 && (
              <Table headers={['Skill / Criterion', 'Score', 'Comments']} empty="No rubric breakdown.">
                {assessment.rubricScores.map(item => (
                  <tr key={item.id}>
                    <td className="font-medium">{item.skillName}</td>
                    <td>
                      {item.awardedScore !== null ? `${item.awardedScore} / ${item.maxScore}` : `— / ${item.maxScore}`}
                    </td>
                    <td>{item.comment ?? '—'}</td>
                  </tr>
                ))}
              </Table>
            )}
          </div>
        ) : (
          <p className="mt-2 text-sm text-slate-600">
            Results have not been published yet. Draft marks and internal reviews are not visible until approved and published.
          </p>
        )}
      </section>

      {!assessment.resultsPublished && (
        <form className={panel + ' space-y-4 p-6'} onSubmit={event => void handleSubmit(event)} noValidate>
          <h4 className="flex items-center gap-2 text-lg font-semibold">
            <Upload size={18} className="text-teal-800" aria-hidden="true" />
            Assessment submission
          </h4>
          <label className="block text-sm font-medium">
            Written submission / reflection
            <textarea
              className={field + ' mt-1'}
              rows={4}
              maxLength={5000}
              value={values.textContent}
              onChange={event => setField('textContent', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, textContent: true }))}
              disabled={busy}
              aria-invalid={Boolean((showErrors || touched.textContent) && errors.textContent)}
              placeholder="Provide your assessment response or deliverable summary."
            />
            {(showErrors || touched.textContent) && errors.textContent && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.textContent}</span>
            )}
          </label>

          <div className="grid gap-4 sm:grid-cols-2">
            <label className="block text-sm font-medium">
              Repository link (optional)
              <input
                type="url"
                className={field + ' mt-1'}
                value={values.repositoryUrl}
                onChange={event => setField('repositoryUrl', event.target.value)}
                disabled={busy}
                placeholder="https://github.com/..."
              />
              {(showErrors || touched.repositoryUrl) && errors.repositoryUrl && (
                <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.repositoryUrl}</span>
              )}
            </label>

            <label className="block text-sm font-medium">
              Demonstration link (optional)
              <input
                type="url"
                className={field + ' mt-1'}
                value={values.demonstrationUrl}
                onChange={event => setField('demonstrationUrl', event.target.value)}
                disabled={busy}
                placeholder="https://..."
              />
              {(showErrors || touched.demonstrationUrl) && errors.demonstrationUrl && (
                <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.demonstrationUrl}</span>
              )}
            </label>
          </div>

          <label className="block text-sm font-medium">
            Attachment (PDF, JPG, JPEG, PNG up to 2 MB)
            <input
              type="file"
              accept={SUBMISSION_FILE_ACCEPT}
              className={field + ' mt-1'}
              disabled={busy}
              onChange={event => {
                setField('attachment', event.target.files?.[0] ?? null)
                setTouched(prev => ({ ...prev, attachment: true }))
              }}
            />
            {(showErrors || touched.attachment) && errors.attachment && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.attachment}</span>
            )}
          </label>

          {validationNotice && (
            <p role="status" className={`text-sm ${hasErrors ? 'text-rose-800' : 'text-teal-800'}`}>
              {validationNotice}
            </p>
          )}
          {submitError && <p role="alert" className="text-sm text-rose-800">{submitError}</p>}

          <div className="flex flex-wrap gap-3">
            <button type="submit" className={button} disabled={writeDisabled}>
              {busy ? 'Submitting…' : 'Submit assessment'}
            </button>
            <button type="button" className={secondary} onClick={validateNow} disabled={busy}>
              Validate submission
            </button>
          </div>
        </form>
      )}
    </div>
  )
}

export default function StudentAssessmentPanel() {
  const [filters, setFilters] = useState<AssessmentFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selected, setSelected] = useState<StudentAssessment | null>(null)
  const [notice, setNotice] = useState('')

  const state = useStudentAssessments(filters, revision)
  const serviceResponse = state.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const assessments = pageData?.items ?? []

  if (selected) {
    return (
      <StudentAssessmentDetail
        assessment={selected}
        apiUnavailable={apiUnavailable}
        onBack={() => setSelected(null)}
        onSubmitted={() => {
          setSelected(null)
          setNotice('Assessment submission recorded.')
          setRevision(value => value + 1)
        }}
      />
    )
  }

  return (
    <div className="space-y-5">
      {notice && <p role="status" className="text-sm font-medium text-teal-800">{notice}</p>}

      {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        <SelectFilter
          label="Exposure type"
          value={filters.exposureType}
          options={EXPOSURE_TYPES.map(item => item.value)}
          onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
        />
        <SelectFilter
          label="Assessment status"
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
          headers={[
            'Assessment',
            'Exposure type',
            'Deadline',
            'Submission',
            'Result',
            'Status',
            'Actions',
          ]}
          empty={
            apiUnavailable
              ? 'No assessments can be loaded yet. Assigned assessments, submission instructions and published evaluations will appear here once Developer 1 completes the Assessment APIs.'
              : 'No assessments match these filters.'
          }
        >
          {!!assessments.length && assessments.map(item => (
            <tr key={item.id} className="hover:bg-slate-50">
              <td className="min-w-48">
                <p className="font-semibold text-slate-900">{item.title}</p>
                <p className="text-xs text-slate-500">{item.opportunityTitle}</p>
              </td>
              <td>{exposureTypeLabel(item.exposureType)}</td>
              <td className="whitespace-nowrap">{dateTime(item.deadline)}</td>
              <td><Status value={item.submissionStatus} /></td>
              <td>
                {item.resultsPublished
                  ? (item.awardedMarks !== null ? `${item.awardedMarks}/${item.maxMarks}` : item.grade ?? 'Published')
                  : 'Unpublished'}
              </td>
              <td><Status value={item.assessmentStatus} /></td>
              <td>
                <button type="button" className={secondary} onClick={() => setSelected(item)}>
                  Open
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
