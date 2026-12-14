import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import {
  Archive,
  ArrowLeft,
  CheckCircle2,
  Download,
  Edit3,
  Plus,
  RotateCcw,
  Send,
  ShieldAlert,
  Trash2,
  UserPlus,
  XCircle,
} from 'lucide-react'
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
  addIndustryProjectMilestone,
  assignIndustryProjectMentor,
  assignIndustryProjectParticipant,
  cancelIndustryProject,
  closeIndustryProject,
  completeIndustryProject,
  createIndustryProject,
  downloadIndustryProjectAttachment,
  fetchEligibleIndustryMentors,
  getIndustryProject,
  listIndustryProjects,
  publishIndustryProject,
  removeIndustryProjectParticipant,
  reviewProjectSubmission,
  updateIndustryProject,
} from '../../services/projectService'
import { formatApiError } from '../../services/serviceHelpers'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { ExposureType } from '../../types/opportunity'
import {
  DEFAULT_PROJECT_FORM,
  PROJECT_MODES,
  PROJECT_STATUSES,
  canCompleteProject,
  isProjectActiveExecution,
  isProjectMutable,
  validateMilestoneRequest,
  validateProjectForm,
  validateSubmissionReviewForm,
} from '../../types/project'
import type {
  IndustryMentorOption,
  MilestoneRequest,
  Project,
  ProjectFilterParams,
  ProjectFormValues,
  ProjectMode,
  ProjectPage,
  ProjectServiceResult,
  SubmissionDecision,
} from '../../types/project'

type SubTab = 'directory' | 'create' | 'edit'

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

function toProjectFormValues(project: Project): ProjectFormValues {
  return {
    title: project.title,
    description: project.description,
    opportunityId: project.opportunityId ? String(project.opportunityId) : '',
    exposureType: project.exposureType,
    mode: project.mode,
    teamName: project.teamName ?? '',
    mentorUserId: project.mentorUserId ? String(project.mentorUserId) : '',
    objectives: project.objectives,
    requirements: project.requirements ?? '',
    submissionInstructions: project.submissionInstructions ?? '',
    capacity: String(project.capacity),
    startDate: project.startDate,
    deadline: project.deadline,
    publish: project.status !== 'DRAFT',
    milestones: project.milestones.map(m => ({
      title: m.title,
      description: m.description ?? '',
      dueDate: m.dueDate ?? '',
      sequenceNo: m.sequenceNo,
    })),
  }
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
      .then(([projects, mentorResult]) => {
        if (!active) return
        setData({ projects, mentors: mentorResult.items, mentorsError: mentorResult.error })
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

function ProjectDetailView({
  project,
  mentors,
  canManageProjects,
  canReviewSubmissions,
  apiUnavailable,
  onBack,
  onEdit,
  onUpdated,
}: {
  project: Project
  mentors: IndustryMentorOption[]
  canManageProjects: boolean
  canReviewSubmissions: boolean
  apiUnavailable: boolean
  onBack: () => void
  onEdit: () => void
  onUpdated: (updated: Project) => void
}) {
  const [notice, setNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)
  const [busyKey, setBusyKey] = useState<string | null>(null)

  // Mentor assignment state
  const [mentorInput, setMentorInput] = useState(project.mentorUserId ? String(project.mentorUserId) : '')

  // Add milestone form state
  const [milestoneForm, setMilestoneForm] = useState<MilestoneRequest>({
    title: '',
    description: '',
    dueDate: '',
    sequenceNo: undefined,
  })

  // Assign participant form state
  const [participantStudentId, setParticipantStudentId] = useState('')
  const [participantBookingId, setParticipantBookingId] = useState('')
  const [participantTeamName, setParticipantTeamName] = useState(project.teamName ?? '')

  // Submission review state
  const [activeSubmissionId, setActiveSubmissionId] = useState<number | null>(null)
  const [reviewDecision, setReviewDecision] = useState<SubmissionDecision>('APPROVE')
  const [reviewFeedback, setReviewFeedback] = useState('')

  // Lifecycle ActionDialog state
  const [lifecycleAction, setLifecycleAction] = useState<{
    kind: 'complete' | 'close' | 'cancel' | 'removeParticipant'
    title: string
    label: string
    studentUserId?: number
  } | null>(null)

  const mutable = isProjectMutable(project.status)
  const activeExecution = isProjectActiveExecution(project.status)

  async function refreshProject() {
    const fresh = await getIndustryProject(project.id)
    if (fresh.status === 'available') {
      onUpdated(fresh.data)
    }
  }

  async function handlePublish() {
    setBusyKey('publish')
    setNotice(null)
    try {
      const result = await publishIndustryProject(project.id)
      if (result.status === 'unavailable') {
        setNotice({ tone: 'error', text: result.reason })
        return
      }
      onUpdated(result.data)
      setNotice({ tone: 'ok', text: 'Project published and moved to ACTIVE.' })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to publish project.') })
    } finally {
      setBusyKey(null)
    }
  }

  async function handleAssignMentor(event: FormEvent) {
    event.preventDefault()
    const mentorId = Number(mentorInput)
    if (!Number.isInteger(mentorId) || mentorId < 1) {
      setNotice({ tone: 'error', text: 'Select or enter a valid mentor user ID.' })
      return
    }
    setBusyKey('mentor')
    setNotice(null)
    try {
      const result = await assignIndustryProjectMentor(project.id, mentorId)
      if (result.status === 'unavailable') {
        setNotice({ tone: 'error', text: result.reason })
        return
      }
      onUpdated(result.data)
      setNotice({ tone: 'ok', text: 'Project mentor assignment updated.' })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to assign mentor.') })
    } finally {
      setBusyKey(null)
    }
  }

  async function handleAddMilestone(event: FormEvent) {
    event.preventDefault()
    const err = validateMilestoneRequest(milestoneForm, project.startDate, project.deadline)
    if (err) {
      setNotice({ tone: 'error', text: err })
      return
    }
    setBusyKey('milestone')
    setNotice(null)
    try {
      const result = await addIndustryProjectMilestone(project.id, milestoneForm)
      if (result.status === 'unavailable') {
        setNotice({ tone: 'error', text: result.reason })
        return
      }
      setMilestoneForm({ title: '', description: '', dueDate: '', sequenceNo: undefined })
      await refreshProject()
      setNotice({ tone: 'ok', text: `Milestone "${result.data.title}" added.` })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to add milestone.') })
    } finally {
      setBusyKey(null)
    }
  }

  async function handleAssignParticipant(event: FormEvent) {
    event.preventDefault()
    const studentId = Number(participantStudentId)
    if (!Number.isInteger(studentId) || studentId < 1) {
      setNotice({ tone: 'error', text: 'Enter a valid student user ID.' })
      return
    }
    const bookingId = participantBookingId.trim() ? Number(participantBookingId.trim()) : null
    if (bookingId !== null && (!Number.isInteger(bookingId) || bookingId < 1)) {
      setNotice({ tone: 'error', text: 'Booking ID must be a positive number.' })
      return
    }
    setBusyKey('participant')
    setNotice(null)
    try {
      const result = await assignIndustryProjectParticipant(project.id, {
        studentUserId: studentId,
        bookingId,
        teamName: participantTeamName,
      })
      if (result.status === 'unavailable') {
        setNotice({ tone: 'error', text: result.reason })
        return
      }
      setParticipantStudentId('')
      setParticipantBookingId('')
      onUpdated(result.data)
      setNotice({ tone: 'ok', text: 'Participant assigned to project.' })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to assign participant.') })
    } finally {
      setBusyKey(null)
    }
  }

  async function handleReviewSubmit(event: FormEvent, submissionId: number) {
    event.preventDefault()
    const err = validateSubmissionReviewForm(reviewDecision, reviewFeedback)
    if (err) {
      setNotice({ tone: 'error', text: err })
      return
    }
    setBusyKey(`review-${submissionId}`)
    setNotice(null)
    try {
      const result = await reviewProjectSubmission(project.id, submissionId, reviewDecision, reviewFeedback)
      if (result.status === 'unavailable') {
        setNotice({ tone: 'error', text: result.reason })
        return
      }
      setActiveSubmissionId(null)
      setReviewFeedback('')
      await refreshProject()
      setNotice({ tone: 'ok', text: 'Submission review recorded.' })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to review submission.') })
    } finally {
      setBusyKey(null)
    }
  }

  async function handleDownloadAttachment(submissionId: number, fileName: string) {
    setBusyKey(`download-${submissionId}`)
    setNotice(null)
    try {
      await downloadIndustryProjectAttachment(project.id, submissionId, fileName)
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to download attachment.') })
    } finally {
      setBusyKey(null)
    }
  }

  const dialogAction: Action | null = lifecycleAction
    ? {
        title: lifecycleAction.title,
        description: `Provide a reason or note for ${lifecycleAction.title.toLowerCase()}.`,
        run: async reason => {
          if (lifecycleAction.kind === 'complete') {
            const res = await completeIndustryProject(project.id, reason)
            if (res.status === 'unavailable') throw new Error(res.reason)
            onUpdated(res.data)
            setNotice({ tone: 'ok', text: 'Project marked COMPLETED.' })
          } else if (lifecycleAction.kind === 'close') {
            const res = await closeIndustryProject(project.id, reason)
            if (res.status === 'unavailable') throw new Error(res.reason)
            onUpdated(res.data)
            setNotice({ tone: 'ok', text: 'Project archived.' })
          } else if (lifecycleAction.kind === 'cancel') {
            if (!reason || reason.trim().length < 3) {
              throw new Error('Provide a cancellation reason of at least 3 characters.')
            }
            const res = await cancelIndustryProject(project.id, reason)
            if (res.status === 'unavailable') throw new Error(res.reason)
            onUpdated(res.data)
            setNotice({ tone: 'ok', text: 'Project cancelled.' })
          } else if (lifecycleAction.kind === 'removeParticipant' && lifecycleAction.studentUserId) {
            const res = await removeIndustryProjectParticipant(
              project.id,
              lifecycleAction.studentUserId,
              reason,
            )
            if (res.status === 'unavailable') throw new Error(res.reason)
            onUpdated(res.data)
            setNotice({ tone: 'ok', text: 'Participant removed from project.' })
          }
        },
      }
    : null

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <button type="button" className={secondary} onClick={onBack}>
          <ArrowLeft size={16} /> Back to projects
        </button>
        <div className="flex flex-wrap items-center gap-2">
          <Status value={project.status} />
          {canManageProjects && mutable && (
            <button type="button" className={secondary} onClick={onEdit} disabled={apiUnavailable}>
              <Edit3 size={15} /> Edit project
            </button>
          )}
          {canManageProjects && project.status === 'DRAFT' && (
            <button
              type="button"
              className={button}
              disabled={apiUnavailable || busyKey === 'publish'}
              onClick={() => void handlePublish()}
            >
              <Send size={15} /> {busyKey === 'publish' ? 'Publishing…' : 'Publish'}
            </button>
          )}
          {canManageProjects && canCompleteProject(project) && (
            <button
              type="button"
              className={button}
              disabled={apiUnavailable || busyKey !== null}
              onClick={() =>
                setLifecycleAction({
                  kind: 'complete',
                  title: 'Complete project',
                  label: 'Mark completed',
                })
              }
            >
              <CheckCircle2 size={15} /> Complete
            </button>
          )}
          {canManageProjects && mutable && (
            <button
              type="button"
              className="inline-flex items-center gap-2 rounded-lg border border-rose-300 bg-[var(--status-error-bg)] px-3 py-2 text-sm font-semibold text-[var(--status-error-text)] hover:bg-rose-100 disabled:opacity-60"
              disabled={apiUnavailable || busyKey !== null}
              onClick={() =>
                setLifecycleAction({
                  kind: 'cancel',
                  title: 'Cancel project',
                  label: 'Cancel project',
                })
              }
            >
              <XCircle size={15} /> Cancel
            </button>
          )}
          {canManageProjects && project.status !== 'ARCHIVED' && project.status !== 'CANCELLED' && (
            <button
              type="button"
              className={secondary}
              disabled={apiUnavailable || busyKey !== null}
              onClick={() =>
                setLifecycleAction({
                  kind: 'close',
                  title: 'Archive project',
                  label: 'Archive project',
                })
              }
            >
              <Archive size={15} /> Archive
            </button>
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
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <p className="text-xs font-semibold tracking-wider text-[var(--accent-primary)] uppercase">
              {exposureTypeLabel(project.exposureType)} · {humanize(project.mode)}
              {project.teamName ? ` · ${project.teamName}` : ''}
            </p>
            <h2 className="mt-1 text-2xl font-bold tracking-tight text-[var(--text-primary)]">{project.title}</h2>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              {project.opportunityTitle ? `Opportunity: ${project.opportunityTitle}` : 'Independent Industry Project'}
            </p>
          </div>
          <div className="text-right text-sm text-[var(--text-muted)]">
            <p>
              Capacity: <strong className="text-[var(--text-primary)]">{project.enrolledCount}/{project.capacity}</strong>
            </p>
            <p className="mt-1">
              Progress: <strong className="text-[var(--text-primary)]">{project.progressPercent}%</strong>
            </p>
          </div>
        </div>

        <p className="mt-4 text-sm leading-6 text-[var(--text-secondary)]">{project.description}</p>

        <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <dt className="text-[var(--text-muted)]">Timeline</dt>
            <dd className="mt-0.5 font-medium text-[var(--text-primary)]">{project.startDate} to {project.deadline}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Assigned Mentor</dt>
            <dd className="mt-0.5 font-medium text-[var(--text-primary)]">{project.mentorName ?? 'Not assigned'}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Participants</dt>
            <dd className="mt-0.5 font-medium text-[var(--text-primary)]">{project.participants.length} active</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Last Updated</dt>
            <dd className="mt-0.5 font-medium text-[var(--text-primary)]">{dateTime(project.updatedAt)}</dd>
          </div>
        </dl>

        <div className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm md:grid-cols-2">
          <div>
            <h3 className="font-semibold text-[var(--text-primary)]">Objectives</h3>
            <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{project.objectives}</p>
          </div>
          <div>
            <h3 className="font-semibold text-[var(--text-primary)]">Requirements & Submission Instructions</h3>
            <p className="mt-1 text-[var(--text-secondary)]">{project.requirements || 'No prerequisites specified.'}</p>
            {project.submissionInstructions && (
              <p className="mt-2 text-[var(--text-muted)]">{project.submissionInstructions}</p>
            )}
          </div>
        </div>

        {canManageProjects && mutable && (
          <form onSubmit={handleAssignMentor} className="mt-5 flex flex-wrap items-end gap-3 border-t border-[var(--border-subtle)] pt-4">
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Assign or change mentor
              {mentors.length > 0 ? (
                <select
                  className={field + ' mt-1 min-w-60'}
                  value={mentorInput}
                  onChange={e => setMentorInput(e.target.value)}
                >
                  <option value="">Select mentor…</option>
                  {mentors.map(m => (
                    <option key={m.userId} value={m.userId}>
                      {m.name} ({humanize(m.role)})
                    </option>
                  ))}
                </select>
              ) : (
                <input
                  type="number"
                  min={1}
                  className={field + ' mt-1 w-48'}
                  placeholder="Mentor user ID"
                  value={mentorInput}
                  onChange={e => setMentorInput(e.target.value)}
                />
              )}
            </label>
            <button type="submit" className={secondary} disabled={apiUnavailable || busyKey === 'mentor'}>
              {busyKey === 'mentor' ? 'Assigning…' : 'Update mentor'}
            </button>
          </form>
        )}
      </section>

      <div className="grid gap-6 xl:grid-cols-2">
        <section className={panel + ' p-5'}>
          <h3 className="text-lg font-semibold text-[var(--text-primary)]">
            Milestones ({project.milestones.length})
          </h3>
          {project.milestones.length === 0 ? (
            <p className="mt-3 text-sm text-[var(--text-muted)]">No milestones defined for this project.</p>
          ) : (
            <ul className="mt-3 space-y-3">
              {project.milestones.map(m => (
                <li key={m.id} className="rounded-lg border border-[var(--border-subtle)] p-3 text-sm">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <p className="font-semibold text-[var(--text-primary)]">
                      #{m.sequenceNo} {m.title}
                    </p>
                    <Status value={m.status} />
                  </div>
                  {m.description && <p className="mt-1 text-[var(--text-muted)]">{m.description}</p>}
                  {m.dueDate && <p className="mt-1 text-xs text-[var(--text-muted)]">Due: {m.dueDate}</p>}
                </li>
              ))}
            </ul>
          )}

          {canManageProjects && mutable && (
            <form onSubmit={handleAddMilestone} className="mt-4 space-y-3 border-t border-[var(--border-subtle)] pt-4">
              <h4 className="text-sm font-semibold text-[var(--text-primary)]">Add milestone</h4>
              <div className="grid gap-3 sm:grid-cols-2">
                <input
                  className={field}
                  placeholder="Milestone title (3–160 chars)"
                  value={milestoneForm.title}
                  onChange={e => setMilestoneForm(prev => ({ ...prev, title: e.target.value }))}
                />
                <input
                  type="date"
                  className={field}
                  value={milestoneForm.dueDate}
                  onChange={e => setMilestoneForm(prev => ({ ...prev, dueDate: e.target.value }))}
                />
              </div>
              <input
                className={field}
                placeholder="Optional description"
                value={milestoneForm.description}
                onChange={e => setMilestoneForm(prev => ({ ...prev, description: e.target.value }))}
              />
              <button type="submit" className={secondary} disabled={apiUnavailable || busyKey === 'milestone'}>
                <Plus size={15} /> {busyKey === 'milestone' ? 'Adding…' : 'Add milestone'}
              </button>
            </form>
          )}
        </section>

        <section className={panel + ' p-5'}>
          <h3 className="text-lg font-semibold text-[var(--text-primary)]">
            Participants ({project.participants.length})
          </h3>
          {project.participants.length === 0 ? (
            <p className="mt-3 text-sm text-[var(--text-muted)]">No active participants enrolled yet.</p>
          ) : (
            <ul className="mt-3 space-y-3">
              {project.participants.map(p => (
                <li key={p.userId} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--border-subtle)] p-3 text-sm">
                  <div>
                    <p className="font-semibold text-[var(--text-primary)]">{p.name}</p>
                    <p className="text-xs text-[var(--text-muted)]">
                      {p.collegeName}
                      {p.departmentName ? ` · ${p.departmentName}` : ''}
                      {p.rollNumber ? ` · ${p.rollNumber}` : ''}
                      {p.teamName ? ` · Team: ${p.teamName}` : ''}
                    </p>
                  </div>
                  {canManageProjects && activeExecution && (
                    <button
                      type="button"
                      className="inline-flex items-center gap-1 rounded-lg border border-rose-500/40 px-2.5 py-1 text-xs font-semibold text-[var(--status-error-text)] hover:bg-[var(--status-error-bg)]"
                      onClick={() =>
                        setLifecycleAction({
                          kind: 'removeParticipant',
                          title: `Remove ${p.name}`,
                          label: 'Remove participant',
                          studentUserId: p.userId,
                        })
                      }
                    >
                      <Trash2 size={13} /> Remove
                    </button>
                  )}
                </li>
              ))}
            </ul>
          )}

          {canManageProjects && activeExecution && (
            <form onSubmit={handleAssignParticipant} className="mt-4 space-y-3 border-t border-[var(--border-subtle)] pt-4">
              <h4 className="text-sm font-semibold text-[var(--text-primary)]">Assign participant</h4>
              <div className="grid gap-3 sm:grid-cols-3">
                <input
                  type="number"
                  min={1}
                  className={field}
                  placeholder="Student user ID"
                  value={participantStudentId}
                  onChange={e => setParticipantStudentId(e.target.value)}
                />
                <input
                  type="number"
                  min={1}
                  className={field}
                  placeholder="Booking ID (optional)"
                  value={participantBookingId}
                  onChange={e => setParticipantBookingId(e.target.value)}
                />
                <input
                  className={field}
                  placeholder="Team name (optional)"
                  value={participantTeamName}
                  onChange={e => setParticipantTeamName(e.target.value)}
                />
              </div>
              <button type="submit" className={secondary} disabled={apiUnavailable || busyKey === 'participant'}>
                <UserPlus size={15} /> {busyKey === 'participant' ? 'Assigning…' : 'Assign student'}
              </button>
            </form>
          )}
        </section>
      </div>

      <section className={panel + ' p-5'}>
        <h3 className="text-lg font-semibold text-[var(--text-primary)]">
          Submissions & Mentor Review ({project.submissions.length})
        </h3>
        {project.submissions.length === 0 ? (
          <p className="mt-3 text-sm text-[var(--text-muted)]">No student deliverable submissions yet.</p>
        ) : (
          <div className="mt-4 space-y-4">
            {project.submissions.map(sub => (
              <div key={sub.id} className="rounded-xl border border-[var(--border-subtle)] p-4 text-sm">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div>
                    <p className="font-semibold text-[var(--text-primary)]">
                      {sub.submittedByName} · Revision #{sub.revision}
                      {sub.milestoneTitle ? ` · ${sub.milestoneTitle}` : ''}
                    </p>
                    <p className="text-xs text-[var(--text-muted)]">Submitted {dateTime(sub.submittedAt)}</p>
                  </div>
                  <div className="flex items-center gap-2">
                    <Status value={sub.status} />
                    {sub.reportFileName && (
                      <button
                        type="button"
                        className={secondary}
                        disabled={busyKey === `download-${sub.id}`}
                        onClick={() => void handleDownloadAttachment(sub.id, sub.reportFileName ?? 'attachment')}
                      >
                        <Download size={14} /> {sub.reportFileName}
                      </button>
                    )}
                  </div>
                </div>
                {sub.textContent && <p className="mt-3 whitespace-pre-line text-[var(--text-secondary)]">{sub.textContent}</p>}
                <div className="mt-2 flex flex-wrap gap-4 text-xs">
                  {sub.repositoryUrl && (
                    <a href={sub.repositoryUrl} target="_blank" rel="noopener noreferrer" className="text-[var(--accent-primary)] underline">
                      Repository link
                    </a>
                  )}
                  {sub.demonstrationUrl && (
                    <a href={sub.demonstrationUrl} target="_blank" rel="noopener noreferrer" className="text-[var(--accent-primary)] underline">
                      Demonstration link
                    </a>
                  )}
                </div>
                {sub.notes && <p className="mt-2 text-xs text-[var(--text-muted)]">Notes: {sub.notes}</p>}

                {sub.feedback.length > 0 && (
                  <ul className="mt-3 space-y-2 border-t border-[var(--border-subtle)] pt-3">
                    {sub.feedback.map(fb => (
                      <li key={fb.id} className="rounded-lg bg-[var(--bg-surface-secondary)] p-2.5 text-xs">
                        <span className="font-semibold text-[var(--text-primary)]">{fb.authorName}</span>{' '}
                        <span className="text-[var(--text-muted)]">({humanize(fb.authorRole)}) · {dateTime(fb.createdAt)}</span>
                        <p className="mt-1 text-[var(--text-secondary)]">{fb.comment}</p>
                      </li>
                    ))}
                  </ul>
                )}

                {canReviewSubmissions && activeExecution && sub.status !== 'APPROVED' && (
                  <div className="mt-3 border-t border-[var(--border-subtle)] pt-3">
                    {activeSubmissionId === sub.id ? (
                      <form onSubmit={e => void handleReviewSubmit(e, sub.id)} className="space-y-3">
                        <div className="flex flex-wrap gap-3">
                          <select
                            className={field + ' max-w-xs'}
                            value={reviewDecision}
                            onChange={e => setReviewDecision(e.target.value as SubmissionDecision)}
                          >
                            <option value="APPROVE">Approve submission</option>
                            <option value="REQUEST_REVISION">Request revision</option>
                          </select>
                        </div>
                        <textarea
                          rows={3}
                          className={field}
                          placeholder="Enter review feedback (3–2000 characters)…"
                          value={reviewFeedback}
                          onChange={e => setReviewFeedback(e.target.value)}
                        />
                        <div className="flex gap-2">
                          <button type="submit" className={button} disabled={busyKey === `review-${sub.id}`}>
                            {busyKey === `review-${sub.id}` ? 'Submitting…' : 'Submit review'}
                          </button>
                          <button
                            type="button"
                            className={secondary}
                            onClick={() => {
                              setActiveSubmissionId(null)
                              setReviewFeedback('')
                            }}
                          >
                            Cancel
                          </button>
                        </div>
                      </form>
                    ) : (
                      <button
                        type="button"
                        className={secondary}
                        onClick={() => {
                          setActiveSubmissionId(sub.id)
                          setReviewDecision('APPROVE')
                          setReviewFeedback('')
                        }}
                      >
                        Review submission
                      </button>
                    )}
                  </div>
                )}
              </div>
            ))}
          </div>
        )}
      </section>

      {dialogAction && (
        <ActionDialog
          action={dialogAction}
          close={() => setLifecycleAction(null)}
          completed={() => setLifecycleAction(null)}
        />
      )}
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
  const [selected, setSelected] = useState<Project | null>(null)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [form, setForm] = useState<ProjectFormValues>(DEFAULT_PROJECT_FORM)
  const [formErrors, setFormErrors] = useState<Partial<Record<keyof ProjectFormValues, string>>>({})
  const [saving, setSaving] = useState(false)
  const [saveMessage, setSaveMessage] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)

  const { data, failed, retry } = useIndustryProjectResources(filters, canLoadStaffDirectory, revision)
  const apiUnavailable = data?.projects.status === 'unavailable'
  const pageData = data?.projects.status === 'available' ? data.projects.data : null
  const mentors = data?.mentors ?? []

  function startCreate() {
    setForm(DEFAULT_PROJECT_FORM)
    setFormErrors({})
    setSaveMessage(null)
    setEditingId(null)
    setTab('create')
  }

  function startEdit(project: Project) {
    setForm(toProjectFormValues(project))
    setFormErrors({})
    setSaveMessage(null)
    setEditingId(project.id)
    setTab('edit')
  }

  async function handleSaveProject(event: FormEvent) {
    event.preventDefault()
    const isEdit = tab === 'edit' && editingId !== null
    const errors = validateProjectForm(form, { isEdit })
    setFormErrors(errors)
    if (Object.keys(errors).length > 0) return

    setSaving(true)
    setSaveMessage(null)
    try {
      const result = isEdit
        ? await updateIndustryProject(editingId, form)
        : await createIndustryProject(form)
      if (result.status === 'unavailable') {
        setSaveMessage({ tone: 'error', text: result.reason })
        return
      }
      setSelected(result.data)
      setRevision(r => r + 1)
      setTab('directory')
      setSaveMessage({
        tone: 'ok',
        text: isEdit ? 'Project updated.' : 'Project created.',
      })
    } catch (failure) {
      setSaveMessage({ tone: 'error', text: formatApiError(failure, 'Unable to save project.') })
    } finally {
      setSaving(false)
    }
  }

  if (failed) {
    return (
      <div className={panel + ' p-6 text-sm'}>
        <p className="text-[var(--status-error-text)]">Unable to load industry project resources.</p>
        <button type="button" className={secondary + ' mt-3'} onClick={retry}>
          <RotateCcw size={15} /> Retry
        </button>
      </div>
    )
  }

  if (tab === 'create' || tab === 'edit') {
    const isEdit = tab === 'edit'
    return (
      <div className="space-y-4">
        <button type="button" className={secondary} onClick={() => setTab('directory')}>
          <ArrowLeft size={16} /> Back to projects
        </button>
        <form onSubmit={handleSaveProject} className={panel + ' space-y-5 p-6'}>
          <h2 className="text-xl font-bold text-[var(--text-primary)]">
            {isEdit ? 'Edit project' : 'Create live industry project'}
          </h2>
          {saveMessage && (
            <div
              role="alert"
              className="rounded-lg border border-rose-500/40 bg-[var(--status-error-bg)] p-3 text-sm text-[var(--status-error-text)]"
            >
              {saveMessage.text}
            </div>
          )}

          <div className="grid gap-4 md:grid-cols-2">
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Project title *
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
                {EXPOSURE_TYPES.map(item => (
                  <option key={item.value} value={item.value}>{item.label}</option>
                ))}
              </select>
            </label>

            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Project mode *
              <select
                className={field + ' mt-1'}
                value={form.mode}
                onChange={e => {
                  const mode = e.target.value as ProjectMode
                  setForm(prev => ({
                    ...prev,
                    mode,
                    capacity: prev.capacity === '1' && mode === 'TEAM' ? '5' : prev.capacity,
                  }))
                }}
              >
                {PROJECT_MODES.map(mode => (
                  <option key={mode} value={mode}>{humanize(mode)}</option>
                ))}
              </select>
            </label>

            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Team name {form.mode === 'TEAM' ? '*' : '(optional)'}
              <input
                className={field + ' mt-1'}
                value={form.teamName}
                onChange={e => setForm(prev => ({ ...prev, teamName: e.target.value }))}
              />
              {formErrors.teamName && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.teamName}</span>}
            </label>

            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Linked opportunity ID (optional)
              <input
                type="number"
                min={1}
                className={field + ' mt-1'}
                value={form.opportunityId}
                onChange={e => setForm(prev => ({ ...prev, opportunityId: e.target.value }))}
              />
            </label>

            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Capacity (1–500) *
              <input
                type="number"
                min={1}
                max={500}
                className={field + ' mt-1'}
                value={form.capacity}
                onChange={e => setForm(prev => ({ ...prev, capacity: e.target.value }))}
              />
              {formErrors.capacity && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.capacity}</span>}
            </label>

            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Start date *
              <input
                type="date"
                className={field + ' mt-1'}
                value={form.startDate}
                onChange={e => setForm(prev => ({ ...prev, startDate: e.target.value }))}
              />
              {formErrors.startDate && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.startDate}</span>}
            </label>

            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Deadline *
              <input
                type="date"
                className={field + ' mt-1'}
                value={form.deadline}
                onChange={e => setForm(prev => ({ ...prev, deadline: e.target.value }))}
              />
              {formErrors.deadline && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.deadline}</span>}
            </label>

            {mentors.length > 0 && (
              <label className="text-sm font-medium text-[var(--text-secondary)]">
                Assigned mentor (optional)
                <select
                  className={field + ' mt-1'}
                  value={form.mentorUserId}
                  onChange={e => setForm(prev => ({ ...prev, mentorUserId: e.target.value }))}
                >
                  <option value="">Assign later</option>
                  {mentors.map(m => (
                    <option key={m.userId} value={m.userId}>
                      {m.name} ({humanize(m.role)})
                    </option>
                  ))}
                </select>
              </label>
            )}
          </div>

          <label className="block text-sm font-medium text-[var(--text-secondary)]">
            Description *
            <textarea
              rows={3}
              className={field + ' mt-1'}
              value={form.description}
              onChange={e => setForm(prev => ({ ...prev, description: e.target.value }))}
            />
            {formErrors.description && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.description}</span>}
          </label>

          <label className="block text-sm font-medium text-[var(--text-secondary)]">
            Objectives *
            <textarea
              rows={3}
              className={field + ' mt-1'}
              value={form.objectives}
              onChange={e => setForm(prev => ({ ...prev, objectives: e.target.value }))}
            />
            {formErrors.objectives && <span className="mt-1 block text-xs text-[var(--status-error-text)]">{formErrors.objectives}</span>}
          </label>

          <div className="grid gap-4 md:grid-cols-2">
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Requirements (optional)
              <textarea
                rows={2}
                className={field + ' mt-1'}
                value={form.requirements}
                onChange={e => setForm(prev => ({ ...prev, requirements: e.target.value }))}
              />
            </label>
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Submission instructions (optional)
              <textarea
                rows={2}
                className={field + ' mt-1'}
                value={form.submissionInstructions}
                onChange={e => setForm(prev => ({ ...prev, submissionInstructions: e.target.value }))}
              />
            </label>
          </div>

          {!isEdit && (
            <>
              <div className="space-y-3 rounded-xl border border-[var(--border-subtle)] p-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-semibold text-[var(--text-primary)]">Structured milestones (optional)</h3>
                  <button
                    type="button"
                    className={secondary}
                    onClick={() =>
                      setForm(prev => ({
                        ...prev,
                        milestones: [
                          ...prev.milestones,
                          { title: '', description: '', dueDate: '', sequenceNo: prev.milestones.length + 1 },
                        ],
                      }))
                    }
                  >
                    <Plus size={14} /> Add milestone
                  </button>
                </div>
                {formErrors.milestones && (
                  <p className="text-xs text-[var(--status-error-text)]">{formErrors.milestones}</p>
                )}
                {form.milestones.map((m, index) => (
                  <div key={index} className="grid gap-2 rounded-lg bg-[var(--bg-surface-secondary)] p-3 sm:grid-cols-4">
                    <input
                      className={field}
                      placeholder="Title"
                      value={m.title}
                      onChange={e =>
                        setForm(prev => ({
                          ...prev,
                          milestones: prev.milestones.map((item, idx) =>
                            idx === index ? { ...item, title: e.target.value } : item,
                          ),
                        }))
                      }
                    />
                    <input
                      className={field}
                      placeholder="Description"
                      value={m.description}
                      onChange={e =>
                        setForm(prev => ({
                          ...prev,
                          milestones: prev.milestones.map((item, idx) =>
                            idx === index ? { ...item, description: e.target.value } : item,
                          ),
                        }))
                      }
                    />
                    <input
                      type="date"
                      className={field}
                      value={m.dueDate}
                      onChange={e =>
                        setForm(prev => ({
                          ...prev,
                          milestones: prev.milestones.map((item, idx) =>
                            idx === index ? { ...item, dueDate: e.target.value } : item,
                          ),
                        }))
                      }
                    />
                    <button
                      type="button"
                      className={secondary}
                      onClick={() =>
                        setForm(prev => ({
                          ...prev,
                          milestones: prev.milestones.filter((_, idx) => idx !== index),
                        }))
                      }
                    >
                      Remove
                    </button>
                  </div>
                ))}
              </div>

              <label className="flex items-center gap-2 text-sm font-medium text-[var(--text-primary)]">
                <input
                  type="checkbox"
                  checked={form.publish}
                  onChange={e => setForm(prev => ({ ...prev, publish: e.target.checked }))}
                />
                Publish immediately (set status to ACTIVE)
              </label>
            </>
          )}

          <div className="flex gap-3">
            <button type="submit" className={button} disabled={saving}>
              {saving ? 'Saving…' : isEdit ? 'Save changes' : 'Create project'}
            </button>
            <button type="button" className={secondary} onClick={() => setTab('directory')}>
              Cancel
            </button>
          </div>
        </form>
      </div>
    )
  }

  if (selected) {
    return (
      <ProjectDetailView
        project={selected}
        mentors={mentors}
        canManageProjects={canManageProjects}
        canReviewSubmissions={canReviewSubmissions}
        apiUnavailable={apiUnavailable}
        onBack={() => setSelected(null)}
        onEdit={() => startEdit(selected)}
        onUpdated={updated => {
          setSelected(updated)
          setRevision(r => r + 1)
        }}
      />
    )
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-xl font-bold text-[var(--text-primary)]">Industry projects</h2>
          <p className="text-sm text-[var(--text-muted)]">
            Create projects, manage milestones and participants, review deliverables, and finalize completion.
          </p>
        </div>
        {canManageProjects && (
          <button type="button" className={button} onClick={startCreate} disabled={apiUnavailable}>
            <Plus size={16} /> New project
          </button>
        )}
      </div>

      {data?.projects.status === 'unavailable' && <UnavailableNotice message={data.projects.reason} />}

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
          options={PROJECT_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
        />
      </Filters>

      <Loading result={{ data: pageData, failed, retry }}>
        {pageData && (
          <>
            <Table
              headers={['Project', 'Mode', 'Mentor', 'Capacity', 'Deadline', 'Status', 'Action']}
              empty="No industry projects match the current filters."
            >
              {pageData.items.map(project => (
                <tr key={project.id}>
                  <td>
                    <p className="font-semibold text-[var(--text-primary)]">{project.title}</p>
                    <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(project.exposureType)}</p>
                  </td>
                  <td>{humanize(project.mode)}</td>
                  <td>{project.mentorName ?? 'Unassigned'}</td>
                  <td>{project.enrolledCount}/{project.capacity}</td>
                  <td className="whitespace-nowrap">{project.deadline}</td>
                  <td><Status value={project.status} /></td>
                  <td>
                    <button
                      type="button"
                      className={secondary}
                      onClick={() => setSelected(project)}
                    >
                      View
                    </button>
                  </td>
                </tr>
              ))}
            </Table>
            <Pagination
              data={pageData}
              onPage={page => setFilters(prev => ({ ...prev, page }))}
            />
          </>
        )}
      </Loading>
    </div>
  )
}
