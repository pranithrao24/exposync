import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, FolderKanban, ShieldAlert, Upload } from 'lucide-react'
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
import { listStudentProjects, submitProjectDeliverable } from '../../services/projectService'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import {
  DEFAULT_PROJECT_SUBMISSION_FORM,
  PROJECT_STATUSES,
  SUBMISSION_FILE_ACCEPT,
  validateProjectSubmissionForm,
} from '../../types/project'
import type {
  Project,
  ProjectFilterParams,
  ProjectPage,
  ProjectServiceResult,
  ProjectSubmissionFormValues,
} from '../../types/project'

const DEFAULT_FILTERS: ProjectFilterParams = {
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

function useStudentProjects(filters: ProjectFilterParams, revision: number) {
  const [data, setData] = useState<ProjectServiceResult<ProjectPage<Project>> | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listStudentProjects(filters)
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

function ProjectDetailView({
  project,
  apiUnavailable,
  onBack,
  onSubmitted,
}: {
  project: Project
  apiUnavailable: boolean
  onBack: () => void
  onSubmitted: () => void
}) {
  const [values, setValues] = useState<ProjectSubmissionFormValues>(DEFAULT_PROJECT_SUBMISSION_FORM)
  const [touched, setTouched] = useState<Record<string, boolean>>({})
  const [showErrors, setShowErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)

  const errors = validateProjectSubmissionForm(values, project.milestones.length > 0)
  const hasErrors = Object.keys(errors).length > 0
  const writeDisabled = apiUnavailable || busy

  function setField<K extends keyof ProjectSubmissionFormValues>(
    key: K,
    nextValue: ProjectSubmissionFormValues[K],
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
          ? 'Submission fields and attachment are valid. Upload and submission remain disabled until the Project Submission API is available.'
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
      const response = await submitProjectDeliverable(project.id, values)
      if (response.status === 'unavailable') {
        setSubmitError(response.reason)
        return
      }
      onSubmitted()
    } catch {
      setSubmitError('Deliverable submission failed. Please try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-6">
      <button type="button" className={secondary} onClick={onBack}>
        <ArrowLeft size={16} aria-hidden="true" />
        Back to projects
      </button>

      {apiUnavailable && (
        <PendingNotice message="Project deliverable submission and file uploads are disabled until Developer 1 implements the Project Submission APIs." />
      )}

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="max-w-3xl">
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                {exposureTypeLabel(project.exposureType)}
              </span>
              <span className="inline-block rounded-full bg-slate-100 px-2.5 py-1 text-xs font-semibold text-slate-700">
                {humanize(project.mode)}{project.teamName ? ` · ${project.teamName}` : ''}
              </span>
              <Status value={project.status} />
            </div>
            <h3 className="mt-3 text-2xl font-bold">{project.title}</h3>
            <p className="mt-1 text-sm text-slate-600">
              {project.industryName ?? `Industry #${project.industryId}`} · {project.opportunityTitle}
            </p>
          </div>
          <div className="rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-sm">
            <p className="text-xs text-slate-500">Progress</p>
            <p className="mt-1 text-lg font-bold">
              {project.progressPercent !== null ? `${project.progressPercent}%` : '—'}
            </p>
          </div>
        </div>

        <p className="mt-4 text-sm leading-relaxed text-slate-700">{project.description}</p>

        <dl className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-3">
          <div>
            <dt className="text-slate-500">Assigned mentor</dt>
            <dd className="mt-1 font-medium">{project.mentorName ?? 'Not assigned yet'}</dd>
            {project.mentorEmail && <dd className="text-xs text-slate-500">{project.mentorEmail}</dd>}
          </div>
          <div>
            <dt className="text-slate-500">Start date</dt>
            <dd className="mt-1 font-medium">{project.startDate}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Deadline</dt>
            <dd className="mt-1 font-medium">{project.deadline}</dd>
          </div>
        </dl>

        <div className="mt-5 grid gap-4 border-t border-slate-100 pt-4 text-sm lg:grid-cols-2">
          <div>
            <h4 className="font-semibold text-slate-800">Project objectives</h4>
            <p className="mt-1 whitespace-pre-line text-slate-700">{project.objectives}</p>
          </div>
          <div>
            <h4 className="font-semibold text-slate-800">Project requirements & instructions</h4>
            <p className="mt-1 whitespace-pre-line text-slate-700">
              {project.requirements ?? project.submissionInstructions ?? 'Follow mentor milestone guidelines.'}
            </p>
          </div>
        </div>
      </section>

      <section className="space-y-3">
        <h4 className="text-base font-semibold">Tasks & milestones</h4>
        <Table
          headers={['#', 'Task / Milestone', 'Due date', 'Status']}
          empty="No milestones or tasks have been published for this project yet."
        >
          {!!project.milestones.length && project.milestones.map(m => (
            <tr key={m.id}>
              <td>{m.sequenceNo}</td>
              <td>
                <p className="font-medium">{m.title}</p>
                {m.description && <p className="text-xs text-slate-500">{m.description}</p>}
              </td>
              <td className="whitespace-nowrap">{m.dueDate ?? '—'}</td>
              <td><Status value={m.status} /></td>
            </tr>
          ))}
        </Table>
      </section>

      <form className={panel + ' space-y-4 p-6'} onSubmit={event => void handleSubmit(event)} noValidate>
        <h4 className="flex items-center gap-2 text-lg font-semibold">
          <Upload size={18} className="text-teal-800" aria-hidden="true" />
          Submit deliverable / revision
        </h4>
        {project.submissionInstructions && (
          <p className="text-sm text-slate-600">{project.submissionInstructions}</p>
        )}

        <div className="grid gap-4 sm:grid-cols-2">
          <label className="block text-sm font-medium sm:col-span-2">
            Milestone / task
            <select
              className={field + ' mt-1'}
              value={values.milestoneId}
              onChange={event => setField('milestoneId', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, milestoneId: true }))}
              disabled={project.milestones.length === 0 || busy}
              aria-invalid={Boolean((showErrors || touched.milestoneId) && errors.milestoneId)}
            >
              <option value="">
                {project.milestones.length ? 'Select milestone' : 'No milestones loaded'}
              </option>
              {project.milestones.map(m => (
                <option key={m.id} value={m.id}>
                  #{m.sequenceNo} {m.title}
                </option>
              ))}
            </select>
            {(showErrors || touched.milestoneId) && errors.milestoneId && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.milestoneId}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Text submission / summary report
            <textarea
              className={field + ' mt-1'}
              rows={4}
              maxLength={5000}
              value={values.textContent}
              onChange={event => setField('textContent', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, textContent: true }))}
              disabled={busy}
              aria-invalid={Boolean((showErrors || touched.textContent) && errors.textContent)}
              placeholder="Summarize implementation progress, findings, or deliverable notes."
            />
            {(showErrors || touched.textContent) && errors.textContent && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.textContent}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Repository link (optional)
            <input
              type="url"
              className={field + ' mt-1'}
              value={values.repositoryUrl}
              onChange={event => setField('repositoryUrl', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, repositoryUrl: true }))}
              disabled={busy}
              aria-invalid={Boolean((showErrors || touched.repositoryUrl) && errors.repositoryUrl)}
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
              onBlur={() => setTouched(prev => ({ ...prev, demonstrationUrl: true }))}
              disabled={busy}
              aria-invalid={Boolean((showErrors || touched.demonstrationUrl) && errors.demonstrationUrl)}
              placeholder="https://..."
            />
            {(showErrors || touched.demonstrationUrl) && errors.demonstrationUrl && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.demonstrationUrl}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Project report / attachment (PDF, JPG, JPEG, PNG up to 2 MB)
            <input
              type="file"
              accept={SUBMISSION_FILE_ACCEPT}
              className={field + ' mt-1'}
              disabled={busy}
              onChange={event => {
                const file = event.target.files?.[0] ?? null
                setField('attachment', file)
                setTouched(prev => ({ ...prev, attachment: true }))
              }}
            />
            {(showErrors || touched.attachment) && errors.attachment && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.attachment}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Submission notes (optional)
            <textarea
              className={field + ' mt-1'}
              rows={2}
              maxLength={1000}
              value={values.notes}
              onChange={event => setField('notes', event.target.value)}
              disabled={busy}
              placeholder="Revision summary or questions for your mentor."
            />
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
            {busy ? 'Submitting…' : 'Submit deliverable'}
          </button>
          <button type="button" className={secondary} onClick={validateNow} disabled={busy}>
            Validate submission
          </button>
        </div>
      </form>

      <section className="space-y-3">
        <h4 className="text-base font-semibold">Submission history & mentor feedback</h4>
        <Table
          headers={['Rev', 'Milestone', 'Deliverable', 'Submitted', 'Status', 'Feedback']}
          empty="No project submissions recorded yet."
        >
          {!!project.submissions.length && project.submissions.map(sub => (
            <tr key={sub.id}>
              <td>v{sub.revision}</td>
              <td>{sub.milestoneTitle ?? 'General'}</td>
              <td className="text-xs">
                {sub.reportFileName && <p>File: {sub.reportFileName}</p>}
                {sub.repositoryUrl && <p className="break-all">Repo: {sub.repositoryUrl}</p>}
                {sub.demonstrationUrl && <p className="break-all">Demo: {sub.demonstrationUrl}</p>}
                {sub.textContent && <p className="line-clamp-2">{sub.textContent}</p>}
              </td>
              <td className="whitespace-nowrap">{dateTime(sub.submittedAt)}</td>
              <td><Status value={sub.status} /></td>
              <td className="max-w-60 text-xs">
                {sub.feedback.length ? sub.feedback.map(fb => fb.comment).join(' · ') : '—'}
              </td>
            </tr>
          ))}
        </Table>
      </section>
    </div>
  )
}

export default function StudentProjectPanel() {
  const [filters, setFilters] = useState<ProjectFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedProject, setSelectedProject] = useState<Project | null>(null)
  const [notice, setNotice] = useState('')

  const state = useStudentProjects(filters, revision)
  const serviceResponse = state.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const projects = pageData?.items ?? []

  if (selectedProject) {
    return (
      <ProjectDetailView
        project={selectedProject}
        apiUnavailable={apiUnavailable}
        onBack={() => setSelectedProject(null)}
        onSubmitted={() => {
          setSelectedProject(null)
          setNotice('Project deliverable submitted.')
          setRevision(value => value + 1)
        }}
      />
    )
  }

  return (
    <div className="space-y-5">
      <section className={panel + ' flex items-start gap-3 p-4 text-sm text-slate-700'}>
        <FolderKanban size={18} className="mt-0.5 shrink-0 text-teal-800" aria-hidden="true" />
        <p>
          Projects apply where assigned to your confirmed industrial exposure (such as Live Industry Projects or Practical Training).
        </p>
      </section>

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
          label="Project status"
          value={filters.status}
          options={PROJECT_STATUSES}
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
          headers={['Project', 'Exposure type', 'Mentor', 'Mode', 'Deadline', 'Progress', 'Status', 'Actions']}
          empty={
            apiUnavailable
              ? 'No assigned projects can be loaded yet. Live industry projects, milestones and submission history will appear here once Developer 1 completes the Project APIs.'
              : 'No projects match these filters.'
          }
        >
          {!!projects.length && projects.map(item => (
            <tr key={item.id} className="hover:bg-slate-50">
              <td className="min-w-48">
                <p className="font-semibold text-slate-900">{item.title}</p>
                <p className="text-xs text-slate-500">{item.industryName ?? `Industry #${item.industryId}`}</p>
              </td>
              <td>{exposureTypeLabel(item.exposureType)}</td>
              <td>{item.mentorName ?? 'Unassigned'}</td>
              <td>{humanize(item.mode)}</td>
              <td className="whitespace-nowrap">{item.deadline}</td>
              <td>{item.progressPercent !== null ? `${item.progressPercent}%` : '—'}</td>
              <td><Status value={item.status} /></td>
              <td>
                <button type="button" className={secondary} onClick={() => setSelectedProject(item)}>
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
