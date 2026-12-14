import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import {
  ArrowLeft,
  Compass,
  Download,
  FileText,
  FolderKanban,
  RotateCcw,
  Send,
  ShieldAlert,
  Upload,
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
  applyForStudentProject,
  discoverStudentProjects,
  downloadStudentProjectAttachment,
  getStudentProject,
  listStudentProjectRequests,
  listStudentProjects,
  submitProjectDeliverable,
  withdrawStudentProjectRequest,
} from '../../services/projectService'
import { formatApiError } from '../../services/serviceHelpers'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import {
  DEFAULT_PROJECT_APPLY_FORM,
  DEFAULT_PROJECT_SUBMISSION_FORM,
  PROJECT_PARTICIPATION_STATUSES,
  PROJECT_STATUSES,
  SUBMISSION_FILE_ACCEPT,
  isProjectActiveExecution,
  validateProjectApplyForm,
  validateProjectSubmissionForm,
} from '../../types/project'
import type {
  Project,
  ProjectApplyFormValues,
  ProjectFilterParams,
  ProjectPage,
  ProjectParticipationRequest,
  ProjectServiceResult,
  ProjectSubmissionFormValues,
} from '../../types/project'

type StudentTab = 'enrolled' | 'discover' | 'requests'

const DEFAULT_FILTERS: ProjectFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  departmentId: '',
  opportunityId: '',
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

function StudentProjectDetailView({
  project,
  enrolled,
  onBack,
  onRefresh,
}: {
  project: Project
  enrolled: boolean
  onBack: () => void
  onRefresh: (updated?: Project) => void
}) {
  const [notice, setNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)
  const [applyForm, setApplyForm] = useState<ProjectApplyFormValues>(DEFAULT_PROJECT_APPLY_FORM)
  const [applyErrors, setApplyErrors] = useState<Partial<Record<keyof ProjectApplyFormValues, string>>>({})
  const [applying, setApplying] = useState(false)

  const [subForm, setSubForm] = useState<ProjectSubmissionFormValues>(DEFAULT_PROJECT_SUBMISSION_FORM)
  const [subErrors, setSubErrors] = useState<Partial<Record<keyof ProjectSubmissionFormValues, string>>>({})
  const [submitting, setSubmitting] = useState(false)
  const [downloadingId, setDownloadingId] = useState<number | null>(null)

  const requireMilestone = project.milestones.length > 0
  const canSubmit = enrolled && isProjectActiveExecution(project.status)

  async function handleApply(event: FormEvent) {
    event.preventDefault()
    const errs = validateProjectApplyForm(applyForm)
    setApplyErrors(errs)
    if (Object.keys(errs).length > 0) return

    setApplying(true)
    setNotice(null)
    try {
      const result = await applyForStudentProject(project.id, applyForm)
      if (result.status === 'unavailable') {
        setNotice({ tone: 'error', text: result.reason })
        return
      }
      setApplyForm(DEFAULT_PROJECT_APPLY_FORM)
      setNotice({ tone: 'ok', text: 'Participation request submitted for college review.' })
      onRefresh()
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to submit application.') })
    } finally {
      setApplying(false)
    }
  }

  async function handleSubmitDeliverable(event: FormEvent) {
    event.preventDefault()
    const errs = validateProjectSubmissionForm(subForm, requireMilestone)
    setSubErrors(errs)
    if (Object.keys(errs).length > 0) return

    setSubmitting(true)
    setNotice(null)
    try {
      const result = await submitProjectDeliverable(project.id, subForm)
      if (result.status === 'unavailable') {
        setNotice({ tone: 'error', text: result.reason })
        return
      }
      setSubForm(DEFAULT_PROJECT_SUBMISSION_FORM)
      const fresh = await getStudentProject(project.id)
      onRefresh(fresh.status === 'available' ? fresh.data : undefined)
      setNotice({ tone: 'ok', text: `Deliverable revision #${result.data.revision} submitted.` })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to submit deliverable.') })
    } finally {
      setSubmitting(false)
    }
  }

  async function handleDownload(submissionId: number, fileName: string) {
    setDownloadingId(submissionId)
    setNotice(null)
    try {
      await downloadStudentProjectAttachment(project.id, submissionId, fileName)
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to download attachment.') })
    } finally {
      setDownloadingId(null)
    }
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <button type="button" className={secondary} onClick={onBack}>
          <ArrowLeft size={16} /> Back
        </button>
        <Status value={project.status} />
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
          {exposureTypeLabel(project.exposureType)} · {humanize(project.mode)}
          {project.teamName ? ` · ${project.teamName}` : ''}
        </p>
        <h2 className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{project.title}</h2>
        <p className="mt-1 text-sm text-[var(--text-muted)]">{project.industryName}</p>
        <p className="mt-4 text-sm leading-6 text-[var(--text-secondary)]">{project.description}</p>

        <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <dt className="text-[var(--text-muted)]">Timeline</dt>
            <dd className="mt-0.5 font-medium text-[var(--text-primary)]">{project.startDate} to {project.deadline}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Mentor</dt>
            <dd className="mt-0.5 font-medium text-[var(--text-primary)]">{project.mentorName ?? 'Not assigned'}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Capacity</dt>
            <dd className="mt-0.5 font-medium text-[var(--text-primary)]">{project.enrolledCount}/{project.capacity}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Progress</dt>
            <dd className="mt-0.5 font-medium text-[var(--text-primary)]">{project.progressPercent}%</dd>
          </div>
        </dl>

        <div className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm md:grid-cols-2">
          <div>
            <h3 className="font-semibold text-[var(--text-primary)]">Objectives</h3>
            <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{project.objectives}</p>
          </div>
          <div>
            <h3 className="font-semibold text-[var(--text-primary)]">Requirements & Instructions</h3>
            <p className="mt-1 text-[var(--text-secondary)]">{project.requirements || 'None specified.'}</p>
            {project.submissionInstructions && (
              <p className="mt-2 text-[var(--text-muted)]">{project.submissionInstructions}</p>
            )}
          </div>
        </div>
      </section>

      {project.milestones.length > 0 && (
        <section className={panel + ' p-5'}>
          <h3 className="text-lg font-semibold text-[var(--text-primary)]">Milestones</h3>
          <ul className="mt-3 space-y-2.5">
            {project.milestones.map(m => (
              <li key={m.id} className="rounded-lg border border-[var(--border-subtle)] p-3 text-sm">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <p className="font-semibold text-[var(--text-primary)]">#{m.sequenceNo} {m.title}</p>
                  <Status value={m.status} />
                </div>
                {m.description && <p className="mt-1 text-[var(--text-muted)]">{m.description}</p>}
                {m.dueDate && <p className="mt-1 text-xs text-[var(--text-muted)]">Due: {m.dueDate}</p>}
              </li>
            ))}
          </ul>
        </section>
      )}

      {!enrolled && project.status === 'ACTIVE' && (
        <form onSubmit={handleApply} className={panel + ' space-y-4 p-6'}>
          <h3 className="text-lg font-semibold text-[var(--text-primary)]">Apply for this project</h3>
          <label className="block text-sm font-medium text-[var(--text-secondary)]">
            Motivation & relevant background *
            <textarea
              rows={3}
              className={field + ' mt-1'}
              placeholder="Describe why you want to join this project (10–1000 chars)…"
              value={applyForm.motivation}
              onChange={e => setApplyForm(prev => ({ ...prev, motivation: e.target.value }))}
            />
            {applyErrors.motivation && (
              <span className="mt-1 block text-xs text-[var(--status-error-text)]">{applyErrors.motivation}</span>
            )}
          </label>
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Preferred team name (optional)
              <input
                className={field + ' mt-1'}
                value={applyForm.preferredTeamName}
                onChange={e => setApplyForm(prev => ({ ...prev, preferredTeamName: e.target.value }))}
              />
            </label>
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Linked booking ID (optional)
              <input
                type="number"
                min={1}
                className={field + ' mt-1'}
                value={applyForm.bookingId}
                onChange={e => setApplyForm(prev => ({ ...prev, bookingId: e.target.value }))}
              />
              {applyErrors.bookingId && (
                <span className="mt-1 block text-xs text-[var(--status-error-text)]">{applyErrors.bookingId}</span>
              )}
            </label>
          </div>
          <button type="submit" className={button} disabled={applying}>
            <Send size={15} /> {applying ? 'Submitting…' : 'Submit application'}
          </button>
        </form>
      )}

      {canSubmit && (
        <form onSubmit={handleSubmitDeliverable} className={panel + ' space-y-4 p-6'}>
          <h3 className="text-lg font-semibold text-[var(--text-primary)]">Submit deliverable</h3>
          {requireMilestone && (
            <label className="block text-sm font-medium text-[var(--text-secondary)]">
              Milestone *
              <select
                className={field + ' mt-1'}
                value={subForm.milestoneId}
                onChange={e => setSubForm(prev => ({ ...prev, milestoneId: e.target.value }))}
              >
                <option value="">Select milestone…</option>
                {project.milestones
                  .filter(m => m.status !== 'APPROVED')
                  .map(m => (
                    <option key={m.id} value={m.id}>
                      #{m.sequenceNo} {m.title} ({humanize(m.status)})
                    </option>
                  ))}
              </select>
              {subErrors.milestoneId && (
                <span className="mt-1 block text-xs text-[var(--status-error-text)]">{subErrors.milestoneId}</span>
              )}
            </label>
          )}
          <label className="block text-sm font-medium text-[var(--text-secondary)]">
            Text summary (optional if providing URL or file)
            <textarea
              rows={3}
              className={field + ' mt-1'}
              value={subForm.textContent}
              onChange={e => setSubForm(prev => ({ ...prev, textContent: e.target.value }))}
            />
            {subErrors.textContent && (
              <span className="mt-1 block text-xs text-[var(--status-error-text)]">{subErrors.textContent}</span>
            )}
          </label>
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Repository URL
              <input
                type="url"
                className={field + ' mt-1'}
                placeholder="https://github.com/..."
                value={subForm.repositoryUrl}
                onChange={e => setSubForm(prev => ({ ...prev, repositoryUrl: e.target.value }))}
              />
              {subErrors.repositoryUrl && (
                <span className="mt-1 block text-xs text-[var(--status-error-text)]">{subErrors.repositoryUrl}</span>
              )}
            </label>
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Demonstration URL
              <input
                type="url"
                className={field + ' mt-1'}
                placeholder="https://..."
                value={subForm.demonstrationUrl}
                onChange={e => setSubForm(prev => ({ ...prev, demonstrationUrl: e.target.value }))}
              />
              {subErrors.demonstrationUrl && (
                <span className="mt-1 block text-xs text-[var(--status-error-text)]">{subErrors.demonstrationUrl}</span>
              )}
            </label>
          </div>
          <label className="block text-sm font-medium text-[var(--text-secondary)]">
            Attachment (PDF, JPG, JPEG, PNG · max 2 MB)
            <input
              type="file"
              accept={SUBMISSION_FILE_ACCEPT}
              className="mt-1 block w-full text-sm text-[var(--text-secondary)]"
              onChange={e =>
                setSubForm(prev => ({ ...prev, attachment: e.target.files?.[0] ?? null }))
              }
            />
            {subErrors.attachment && (
              <span className="mt-1 block text-xs text-[var(--status-error-text)]">{subErrors.attachment}</span>
            )}
          </label>
          <label className="block text-sm font-medium text-[var(--text-secondary)]">
            Notes (optional)
            <input
              className={field + ' mt-1'}
              value={subForm.notes}
              onChange={e => setSubForm(prev => ({ ...prev, notes: e.target.value }))}
            />
          </label>
          <button type="submit" className={button} disabled={submitting}>
            <Upload size={15} /> {submitting ? 'Submitting…' : 'Submit deliverable'}
          </button>
        </form>
      )}

      {enrolled && (
        <section className={panel + ' p-5'}>
          <h3 className="text-lg font-semibold text-[var(--text-primary)]">
            Submission History ({project.submissions.length})
          </h3>
          {project.submissions.length === 0 ? (
            <p className="mt-3 text-sm text-[var(--text-muted)]">No submissions recorded yet.</p>
          ) : (
            <div className="mt-3 space-y-3">
              {project.submissions.map(sub => (
                <div key={sub.id} className="rounded-lg border border-[var(--border-subtle)] p-4 text-sm">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <p className="font-semibold text-[var(--text-primary)]">
                      Revision #{sub.revision}
                      {sub.milestoneTitle ? ` · ${sub.milestoneTitle}` : ''}
                    </p>
                    <div className="flex items-center gap-2">
                      <Status value={sub.status} />
                      {sub.reportFileName && (
                        <button
                          type="button"
                          className={secondary}
                          disabled={downloadingId === sub.id}
                          onClick={() => void handleDownload(sub.id, sub.reportFileName ?? 'attachment')}
                        >
                          <Download size={14} /> {sub.reportFileName}
                        </button>
                      )}
                    </div>
                  </div>
                  <p className="mt-1 text-xs text-[var(--text-muted)]">
                    {sub.submittedByName} · {dateTime(sub.submittedAt)}
                  </p>
                  {sub.textContent && <p className="mt-2 whitespace-pre-line text-[var(--text-secondary)]">{sub.textContent}</p>}
                  {sub.feedback.length > 0 && (
                    <ul className="mt-3 space-y-1.5 border-t border-[var(--border-subtle)] pt-2">
                      {sub.feedback.map(fb => (
                        <li key={fb.id} className="rounded bg-[var(--bg-surface-secondary)] p-2 text-xs">
                          <span className="font-semibold">{fb.authorName}:</span> {fb.comment}
                        </li>
                      ))}
                    </ul>
                  )}
                </div>
              ))}
            </div>
          )}
        </section>
      )}
    </div>
  )
}

export default function StudentProjectPanel() {
  const [tab, setTab] = useState<StudentTab>('enrolled')
  const [filters, setFilters] = useState<ProjectFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selected, setSelected] = useState<{ project: Project; enrolled: boolean } | null>(null)
  const [notice, setNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)
  const [withdrawingId, setWithdrawingId] = useState<number | null>(null)

  const [projectsResult, setProjectsResult] = useState<ProjectServiceResult<ProjectPage<Project>> | undefined>(undefined)
  const [requestsResult, setRequestsResult] = useState<ProjectServiceResult<ProjectPage<ProjectParticipationRequest>> | undefined>(undefined)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    let active = true
    if (tab === 'requests') {
      listStudentProjectRequests(filters)
        .then(res => {
          if (!active) return
          setRequestsResult(res)
          setFailed(false)
        })
        .catch(() => {
          if (active) setFailed(true)
        })
    } else {
      const loader = tab === 'discover' ? discoverStudentProjects(filters) : listStudentProjects(filters)
      loader
        .then(res => {
          if (!active) return
          setProjectsResult(res)
          setFailed(false)
        })
        .catch(() => {
          if (active) setFailed(true)
        })
    }
    return () => { active = false }
  }, [tab, filters, revision])

  async function handleOpenProject(projectId: number, enrolled: boolean) {
    try {
      const res = await getStudentProject(projectId)
      if (res.status === 'available') {
        setSelected({ project: res.data, enrolled })
      } else {
        setNotice({ tone: 'error', text: res.reason })
      }
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to load project details.') })
    }
  }

  async function handleWithdraw(requestId: number) {
    setWithdrawingId(requestId)
    setNotice(null)
    try {
      const res = await withdrawStudentProjectRequest(requestId)
      if (res.status === 'unavailable') {
        setNotice({ tone: 'error', text: res.reason })
        return
      }
      setNotice({ tone: 'ok', text: 'Project application withdrawn.' })
      setRevision(r => r + 1)
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to withdraw application.') })
    } finally {
      setWithdrawingId(null)
    }
  }

  if (selected) {
    return (
      <StudentProjectDetailView
        project={selected.project}
        enrolled={selected.enrolled}
        onBack={() => setSelected(null)}
        onRefresh={updated => {
          if (updated) setSelected({ project: updated, enrolled: selected.enrolled })
          setRevision(r => r + 1)
        }}
      />
    )
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap gap-2">
        <button
          type="button"
          className={tab === 'enrolled' ? button : secondary}
          onClick={() => { setTab('enrolled'); setFilters(DEFAULT_FILTERS) }}
        >
          <FolderKanban size={15} /> My Projects
        </button>
        <button
          type="button"
          className={tab === 'discover' ? button : secondary}
          onClick={() => { setTab('discover'); setFilters(DEFAULT_FILTERS) }}
        >
          <Compass size={15} /> Discover Projects
        </button>
        <button
          type="button"
          className={tab === 'requests' ? button : secondary}
          onClick={() => { setTab('requests'); setFilters(DEFAULT_FILTERS) }}
        >
          <FileText size={15} /> My Applications
        </button>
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

      {failed ? (
        <div className={panel + ' p-6 text-sm'}>
          <p className="text-[var(--status-error-text)]">Unable to load project data.</p>
          <button type="button" className={secondary + ' mt-3'} onClick={() => setRevision(r => r + 1)}>
            <RotateCcw size={15} /> Retry
          </button>
        </div>
      ) : tab === 'requests' ? (
        <>
          {requestsResult?.status === 'unavailable' && <UnavailableNotice message={requestsResult.reason} />}
          <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
            <SelectFilter
              label="Status"
              value={filters.status}
              options={PROJECT_PARTICIPATION_STATUSES}
              onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
            />
          </Filters>
          <Loading result={{ data: requestsResult?.status === 'available' ? requestsResult.data : undefined, failed, retry: () => setRevision(r => r + 1) }}>
            {requestsResult?.status === 'available' && (
              <>
                <Table
                  headers={['Project', 'Industry', 'Submitted', 'Status', 'Remarks', 'Action']}
                  empty="You have not submitted any project applications yet."
                >
                  {requestsResult.data.items.map(req => (
                    <tr key={req.id}>
                      <td>
                        <p className="font-semibold text-[var(--text-primary)]">{req.projectTitle}</p>
                        <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(req.exposureType)}</p>
                      </td>
                      <td>{req.industryName}</td>
                      <td className="whitespace-nowrap">{dateTime(req.createdAt)}</td>
                      <td><Status value={req.status} /></td>
                      <td className="max-w-xs text-xs text-[var(--text-muted)]">{req.reviewerRemarks ?? '—'}</td>
                      <td>
                        {(req.status === 'SUBMITTED' || req.status === 'NOMINATED') && (
                          <button
                            type="button"
                            className={secondary}
                            disabled={withdrawingId === req.id}
                            onClick={() => void handleWithdraw(req.id)}
                          >
                            {withdrawingId === req.id ? 'Withdrawing…' : 'Withdraw'}
                          </button>
                        )}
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
        </>
      ) : (
        <>
          {projectsResult?.status === 'unavailable' && <UnavailableNotice message={projectsResult.reason} />}
          <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
            <SelectFilter
              label="Exposure type"
              value={filters.exposureType}
              options={EXPOSURE_TYPES.map(t => t.value)}
              onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
            />
            {tab === 'enrolled' && (
              <SelectFilter
                label="Status"
                value={filters.status}
                options={PROJECT_STATUSES}
                onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
              />
            )}
          </Filters>
          <Loading result={{ data: projectsResult?.status === 'available' ? projectsResult.data : undefined, failed, retry: () => setRevision(r => r + 1) }}>
            {projectsResult?.status === 'available' && (
              <>
                <Table
                  headers={['Project', 'Industry', 'Mode', 'Capacity', 'Deadline', 'Status', 'Action']}
                  empty={
                    tab === 'discover'
                      ? 'No active projects are currently open for applications.'
                      : 'You are not enrolled in any live industry projects yet.'
                  }
                >
                  {projectsResult.data.items.map(project => (
                    <tr key={project.id}>
                      <td>
                        <p className="font-semibold text-[var(--text-primary)]">{project.title}</p>
                        <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(project.exposureType)}</p>
                      </td>
                      <td>{project.industryName}</td>
                      <td>{humanize(project.mode)}</td>
                      <td>{project.enrolledCount}/{project.capacity}</td>
                      <td className="whitespace-nowrap">{project.deadline}</td>
                      <td><Status value={project.status} /></td>
                      <td>
                        <button
                          type="button"
                          className={secondary}
                          onClick={() => void handleOpenProject(project.id, tab === 'enrolled')}
                        >
                          {tab === 'discover' ? 'View & Apply' : 'Open'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </Table>
                <Pagination
                  data={projectsResult.data}
                  onPage={page => setFilters(prev => ({ ...prev, page }))}
                />
              </>
            )}
          </Loading>
        </>
      )}
    </div>
  )
}
