import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, CheckCircle2, Plus, RotateCcw, ShieldAlert } from 'lucide-react'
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
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  completeIndustryProject,
  createIndustryProject,
  fetchEligibleIndustryMentors,
  listIndustryProjects,
  reviewProjectSubmission,
} from '../../services/projectService'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { ExposureType } from '../../types/opportunity'
import {
  DEFAULT_PROJECT_FORM,
  PROJECT_MODES,
  PROJECT_STATUSES,
  validateProjectForm,
} from '../../types/project'
import type {
  IndustryMentorOption,
  Project,
  ProjectFilterParams,
  ProjectFormValues,
  ProjectMode,
  ProjectPage,
  ProjectServiceResult,
} from '../../types/project'

type SubTab = 'directory' | 'create'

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

function useIndustryProjectResources(
  filters: ProjectFilterParams,
  canLoadStaffDirectory: boolean,
  revision: number,
) {
  const [data, setData] = useState<{
    projects: ProjectServiceResult<ProjectPage<Project>>
    mentors: IndustryMentorOption[]
    mentorsError: boolean
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listIndustryProjects(filters),
      canLoadStaffDirectory
        ? fetchEligibleIndustryMentors()
          .then(items => ({ items, error: false }))
          .catch(() => ({ items: [] as IndustryMentorOption[], error: true }))
        : Promise.resolve({ items: [] as IndustryMentorOption[], error: false }),
    ])
      .then(([projects, mentorRes]) => {
        if (!active) return
        setData({ projects, mentors: mentorRes.items, mentorsError: mentorRes.error })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, canLoadStaffDirectory, revision, retryCount])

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

function CreateProjectForm({
  canManageProjects,
  mentors,
  mentorsError,
  apiUnavailable,
  onCreated,
  onCancel,
}: {
  canManageProjects: boolean
  mentors: IndustryMentorOption[]
  mentorsError: boolean
  apiUnavailable: boolean
  onCreated: () => void
  onCancel: () => void
}) {
  const [values, setValues] = useState<ProjectFormValues>(DEFAULT_PROJECT_FORM)
  const [touched, setTouched] = useState<Record<string, boolean>>({})
  const [showErrors, setShowErrors] = useState(false)
  const [validationNotice, setValidationNotice] = useState('')
  const [submitError, setSubmitError] = useState('')
  const [busy, setBusy] = useState(false)

  const errors = validateProjectForm(values, {
    requireOpportunity: false,
    requireMentor: mentors.length > 0,
  })
  const hasErrors = Object.keys(errors).length > 0
  const writeDisabled = !canManageProjects || apiUnavailable || busy

  function setField<K extends keyof ProjectFormValues>(key: K, nextValue: ProjectFormValues[K]) {
    setValues(prev => ({ ...prev, [key]: nextValue }))
    setValidationNotice('')
    setSubmitError('')
  }

  function visibleError(key: keyof ProjectFormValues) {
    return (showErrors || touched[key]) ? errors[key] : undefined
  }

  function validateNow() {
    setShowErrors(true)
    setSubmitError('')
    if (hasErrors) {
      setValidationNotice('Fix the highlighted project fields below.')
    } else {
      setValidationNotice(
        apiUnavailable
          ? 'All project fields are valid. Creation remains disabled until the Industry Project API is implemented.'
          : 'All project fields are valid.',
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
      const response = await createIndustryProject(values)
      if (response.status === 'unavailable') {
        setSubmitError(response.reason)
        return
      }
      onCreated()
    } catch {
      setSubmitError('Project could not be created. Please review the form and try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="max-w-4xl space-y-5">
      {apiUnavailable && (
        <PendingNotice message="Project creation is disabled until Developer 1 implements the Industry Project APIs. Mentor selection uses confirmed active Industry staff when available." />
      )}

      <form className={panel + ' space-y-5 p-6'} onSubmit={event => void handleSubmit(event)} noValidate>
        <h3 className="text-lg font-semibold">Create industry project</h3>

        <div className="grid gap-4 sm:grid-cols-2">
          <label className="block text-sm font-medium sm:col-span-2">
            Project title
            <input
              className={field + ' mt-1'}
              maxLength={160}
              value={values.title}
              onChange={event => setField('title', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, title: true }))}
              disabled={!canManageProjects || busy}
              aria-invalid={Boolean(visibleError('title'))}
              placeholder="e.g. Industrial IoT Telemetry Prototype"
            />
            {visibleError('title') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('title')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Exposure type
            <select
              className={field + ' mt-1'}
              value={values.exposureType}
              onChange={event => setField('exposureType', event.target.value as ExposureType)}
              disabled={!canManageProjects || busy}
            >
              {EXPOSURE_TYPES.map(item => (
                <option key={item.value} value={item.value}>{item.label}</option>
              ))}
            </select>
          </label>

          <label className="block text-sm font-medium">
            Project mode
            <select
              className={field + ' mt-1'}
              value={values.mode}
              onChange={event => setField('mode', event.target.value as ProjectMode)}
              disabled={!canManageProjects || busy}
            >
              {PROJECT_MODES.map(mode => (
                <option key={mode} value={mode}>{humanize(mode)}</option>
              ))}
            </select>
          </label>

          {values.mode === 'TEAM' && (
            <label className="block text-sm font-medium sm:col-span-2">
              Team / group label
              <input
                className={field + ' mt-1'}
                maxLength={120}
                value={values.teamName}
                onChange={event => setField('teamName', event.target.value)}
                onBlur={() => setTouched(prev => ({ ...prev, teamName: true }))}
                disabled={!canManageProjects || busy}
                aria-invalid={Boolean(visibleError('teamName'))}
                placeholder="e.g. Cohort Team A"
              />
              {visibleError('teamName') && (
                <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('teamName')}</span>
              )}
            </label>
          )}

          <label className="block text-sm font-medium sm:col-span-2">
            Assigned industry mentor
            <select
              className={field + ' mt-1'}
              value={values.mentorUserId}
              onChange={event => setField('mentorUserId', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, mentorUserId: true }))}
              disabled={!canManageProjects || mentors.length === 0 || busy}
              aria-invalid={Boolean(visibleError('mentorUserId'))}
            >
              <option value="">
                {mentors.length
                  ? 'Select active mentor or supervisor'
                  : mentorsError
                    ? 'Could not load active staff directory'
                    : 'No active mentors loaded (invite mentors under Supervisors & Mentors)'}
              </option>
              {mentors.map(m => (
                <option key={m.userId} value={m.userId}>
                  {m.name} ({humanize(m.role)} · {m.email})
                </option>
              ))}
            </select>
            {visibleError('mentorUserId') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('mentorUserId')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Start date
            <input
              type="date"
              className={field + ' mt-1'}
              value={values.startDate}
              onChange={event => setField('startDate', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, startDate: true }))}
              disabled={!canManageProjects || busy}
              aria-invalid={Boolean(visibleError('startDate'))}
            />
            {visibleError('startDate') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('startDate')}</span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Deadline
            <input
              type="date"
              className={field + ' mt-1'}
              value={values.deadline}
              onChange={event => setField('deadline', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, deadline: true }))}
              disabled={!canManageProjects || busy}
              aria-invalid={Boolean(visibleError('deadline'))}
            />
            {visibleError('deadline') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('deadline')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Description
            <textarea
              className={field + ' mt-1'}
              rows={3}
              maxLength={2000}
              value={values.description}
              onChange={event => setField('description', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, description: true }))}
              disabled={!canManageProjects || busy}
              aria-invalid={Boolean(visibleError('description'))}
              placeholder="Project scope, deliverables, and collaboration expectations."
            />
            {visibleError('description') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('description')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Learning objectives
            <textarea
              className={field + ' mt-1'}
              rows={2}
              maxLength={1500}
              value={values.objectives}
              onChange={event => setField('objectives', event.target.value)}
              onBlur={() => setTouched(prev => ({ ...prev, objectives: true }))}
              disabled={!canManageProjects || busy}
              aria-invalid={Boolean(visibleError('objectives'))}
              placeholder="Technical and practical outcomes students should achieve."
            />
            {visibleError('objectives') && (
              <span role="alert" className="mt-1 block text-xs text-rose-800">{visibleError('objectives')}</span>
            )}
          </label>

          <label className="block text-sm font-medium sm:col-span-2">
            Project requirements & submission instructions (optional)
            <textarea
              className={field + ' mt-1'}
              rows={2}
              maxLength={1500}
              value={values.requirements}
              onChange={event => setField('requirements', event.target.value)}
              disabled={!canManageProjects || busy}
              placeholder="Deliverable format, safety rules, or milestone schedule."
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
            {busy ? 'Creating…' : 'Create project'}
          </button>
          {canManageProjects && (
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

export default function IndustryProjectPanel({
  canManageProjects,
  canLoadStaffDirectory,
  canReviewSubmissions,
}: {
  canManageProjects: boolean
  canLoadStaffDirectory: boolean
  canReviewSubmissions: boolean
}) {
  const [tab, setTab] = useState<SubTab>('directory')
  const [filters, setFilters] = useState<ProjectFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedProject, setSelectedProject] = useState<Project | null>(null)
  const [dialogAction, setDialogAction] = useState<Action | null>(null)
  const [notice, setNotice] = useState('')

  const state = useIndustryProjectResources(filters, canLoadStaffDirectory, revision)
  const projectService = state.data?.projects
  const apiUnavailable = projectService?.status === 'unavailable'
  const pageData = projectService?.status === 'available' ? projectService.data : null
  const projects = pageData?.items ?? []

  if (selectedProject) {
    return (
      <div className="space-y-6">
        <button type="button" className={secondary} onClick={() => setSelectedProject(null)}>
          <ArrowLeft size={16} aria-hidden="true" />
          Back to project directory
        </button>

        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                  {exposureTypeLabel(selectedProject.exposureType)}
                </span>
                <Status value={selectedProject.status} />
              </div>
              <h3 className="mt-3 text-xl font-bold">{selectedProject.title}</h3>
              <p className="mt-1 text-sm text-slate-600">
                Mentor: {selectedProject.mentorName ?? 'Unassigned'} · {selectedProject.startDate} to{' '}
                {selectedProject.deadline}
              </p>
            </div>
            {canManageProjects && selectedProject.status !== 'COMPLETED' && (
              <button
                type="button"
                className={button}
                disabled={apiUnavailable}
                onClick={() =>
                  setDialogAction({
                    title: 'Mark project completed',
                    description: `Record completion for "${selectedProject.title}".`,
                    run: async reason => {
                      const res = await completeIndustryProject(selectedProject.id, reason)
                      if (res.status === 'unavailable') throw new Error(res.reason)
                    },
                  })
                }
              >
                <CheckCircle2 size={16} aria-hidden="true" />
                Complete project
              </button>
            )}
          </div>
          <p className="mt-4 text-sm text-slate-700">{selectedProject.description}</p>
        </section>

        <section className="space-y-3">
          <h4 className="text-base font-semibold">Assigned participants</h4>
          <Table
            headers={['Student', 'College', 'Department', 'Team']}
            empty="No participants assigned to this project yet."
          >
            {!!selectedProject.participants.length && selectedProject.participants.map(p => (
              <tr key={p.userId}>
                <td className="font-medium">{p.name}</td>
                <td>{p.collegeName ?? '—'}</td>
                <td>{p.departmentName ?? '—'}</td>
                <td>{p.teamName ?? humanize(selectedProject.mode)}</td>
              </tr>
            ))}
          </Table>
        </section>

        <section className="space-y-3">
          <h4 className="text-base font-semibold">Student submissions & mentor reviews</h4>
          <Table
            headers={['Rev', 'Submitted by', 'Deliverable', 'Submitted', 'Status', 'Actions']}
            empty="No student deliverables submitted yet."
          >
            {!!selectedProject.submissions.length && selectedProject.submissions.map(sub => (
              <tr key={sub.id}>
                <td>v{sub.revision}</td>
                <td>{sub.submittedByName}</td>
                <td className="text-xs">
                  {sub.reportFileName && <p>File: {sub.reportFileName}</p>}
                  {sub.repositoryUrl && <p className="break-all">Repo: {sub.repositoryUrl}</p>}
                </td>
                <td className="whitespace-nowrap">{dateTime(sub.submittedAt)}</td>
                <td><Status value={sub.status} /></td>
                <td>
                  {canReviewSubmissions && (
                    <div className="flex flex-wrap gap-2">
                      <button
                        type="button"
                        className={secondary}
                        disabled={apiUnavailable}
                        onClick={() =>
                          setDialogAction({
                            title: 'Approve submission',
                            description: `Record mentor approval feedback for ${sub.submittedByName} (v${sub.revision}).`,
                            run: async feedback => {
                              const res = await reviewProjectSubmission(
                                selectedProject.id,
                                sub.id,
                                'APPROVE',
                                feedback,
                              )
                              if (res.status === 'unavailable') throw new Error(res.reason)
                            },
                          })
                        }
                      >
                        Approve
                      </button>
                      <button
                        type="button"
                        className={secondary}
                        disabled={apiUnavailable}
                        onClick={() =>
                          setDialogAction({
                            title: 'Request revision',
                            description: `Provide revision instructions for ${sub.submittedByName}.`,
                            run: async feedback => {
                              const res = await reviewProjectSubmission(
                                selectedProject.id,
                                sub.id,
                                'REQUEST_REVISION',
                                feedback,
                              )
                              if (res.status === 'unavailable') throw new Error(res.reason)
                            },
                          })
                        }
                      >
                        <RotateCcw size={14} aria-hidden="true" />
                        Request revision
                      </button>
                    </div>
                  )}
                </td>
              </tr>
            ))}
          </Table>
        </section>

        {dialogAction && (
          <ActionDialog
            action={dialogAction}
            close={() => setDialogAction(null)}
            completed={() => {
              setDialogAction(null)
              setSelectedProject(null)
              setNotice('Project action saved.')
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
        <div className="flex flex-wrap gap-2" role="tablist" aria-label="Industry project views">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'directory'}
            className={tab === 'directory' ? button : secondary}
            onClick={() => setTab('directory')}
          >
            Project Directory
          </button>
          {canManageProjects && (
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'create'}
              className={tab === 'create' ? button : secondary}
              onClick={() => setTab('create')}
            >
              <Plus size={16} aria-hidden="true" />
              Create Project
            </button>
          )}
        </div>
      </div>

      {!canManageProjects && (
        <PendingNotice message="As an Industry Mentor, you can monitor and review submissions on projects assigned to you. Creating projects and assigning mentors require Industry Administrator or Supervisor authority." />
      )}

      {notice && <p role="status" className="text-sm font-medium text-teal-800">{notice}</p>}

      <Loading result={state}>
        {state.data && (
          tab === 'create' ? (
            <CreateProjectForm
              canManageProjects={canManageProjects}
              mentors={state.data.mentors}
              mentorsError={state.data.mentorsError}
              apiUnavailable={apiUnavailable}
              onCreated={() => {
                setNotice('Project created.')
                setRevision(value => value + 1)
                setTab('directory')
              }}
              onCancel={() => setTab('directory')}
            />
          ) : (
            <div className="space-y-5">
              {projectService?.status === 'unavailable' && <PendingNotice message={projectService.reason} />}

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

              <Table
                headers={['Project', 'Exposure type', 'Mode', 'Mentor', 'Deadline', 'Progress', 'Status', 'Actions']}
                empty={
                  apiUnavailable
                    ? 'No industry projects can be loaded yet. Projects and mentor assignments will appear here once Developer 1 completes the Project APIs.'
                    : 'No industry projects match these filters.'
                }
              >
                {!!projects.length && projects.map(item => (
                  <tr key={item.id} className="hover:bg-slate-50">
                    <td className="min-w-48">
                      <p className="font-semibold text-slate-900">{item.title}</p>
                      <p className="text-xs text-slate-500">{item.opportunityTitle}</p>
                    </td>
                    <td>{exposureTypeLabel(item.exposureType)}</td>
                    <td>{humanize(item.mode)}</td>
                    <td>{item.mentorName ?? 'Unassigned'}</td>
                    <td className="whitespace-nowrap">{item.deadline}</td>
                    <td>{item.progressPercent !== null ? `${item.progressPercent}%` : '—'}</td>
                    <td><Status value={item.status} /></td>
                    <td>
                      <button type="button" className={secondary} onClick={() => setSelectedProject(item)}>
                        Manage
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
