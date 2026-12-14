import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import {
  ArrowLeft,
  Compass,
  Download,
  FileText,
  FolderKanban,
  RotateCcw,
  ShieldAlert,
  UserPlus,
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
  decideCollegeProjectRequest,
  downloadCollegeProjectAttachment,
  fetchCollegeDepartmentsForProjects,
  fetchCollegeStudentsForProjects,
  getCollegeProject,
  listCollegeAvailableProjects,
  listCollegeProjectMonitoring,
  listCollegeProjectRequests,
  nominateCollegeStudentForProject,
} from '../../services/projectService'
import type { CollegeStudentOption } from '../../services/projectService'
import { formatApiError } from '../../services/serviceHelpers'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import { PROJECT_PARTICIPATION_STATUSES, PROJECT_STATUSES } from '../../types/project'
import type {
  CollegeProjectMonitorRecord,
  CollegeRequestDecision,
  Project,
  ProjectFilterParams,
  ProjectPage,
  ProjectParticipationRequest,
  ProjectServiceResult,
} from '../../types/project'
import type { CollegeDepartmentOption } from '../../types/request'

type CollegeTab = 'monitoring' | 'available' | 'requests'

const DEFAULT_FILTERS: ProjectFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  departmentId: '',
  opportunityId: '',
  page: 0,
  size: 15,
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

function CollegeProjectDetailView({
  project,
  students,
  onBack,
  onNominated,
}: {
  project: Project
  students: CollegeStudentOption[]
  onBack: () => void
  onNominated: () => void
}) {
  const [notice, setNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)
  const [studentUserId, setStudentUserId] = useState('')
  const [bookingId, setBookingId] = useState('')
  const [teamName, setTeamName] = useState(project.teamName ?? '')
  const [remarks, setRemarks] = useState('')
  const [nominating, setNominating] = useState(false)
  const [downloadingId, setDownloadingId] = useState<number | null>(null)

  async function handleNominate(event: FormEvent) {
    event.preventDefault()
    const sid = Number(studentUserId)
    if (!Number.isInteger(sid) || sid < 1) {
      setNotice({ tone: 'error', text: 'Select or enter a valid student user ID.' })
      return
    }
    const bid = bookingId.trim() ? Number(bookingId.trim()) : null
    if (bid !== null && (!Number.isInteger(bid) || bid < 1)) {
      setNotice({ tone: 'error', text: 'Booking ID must be a positive number.' })
      return
    }
    setNominating(true)
    setNotice(null)
    try {
      const res = await nominateCollegeStudentForProject(project.id, {
        studentUserId: sid,
        bookingId: bid,
        teamName,
        remarks,
      })
      if (res.status === 'unavailable') {
        setNotice({ tone: 'error', text: res.reason })
        return
      }
      setStudentUserId('')
      setBookingId('')
      setRemarks('')
      setNotice({ tone: 'ok', text: `Student nominated and enrolled (${res.data.status}).` })
      onNominated()
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to nominate student.') })
    } finally {
      setNominating(false)
    }
  }

  async function handleDownload(submissionId: number, fileName: string) {
    setDownloadingId(submissionId)
    setNotice(null)
    try {
      await downloadCollegeProjectAttachment(project.id, submissionId, fileName)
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
        </p>
        <h2 className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{project.title}</h2>
        <p className="mt-1 text-sm text-[var(--text-muted)]">{project.industryName}</p>
        <p className="mt-4 text-sm leading-6 text-[var(--text-secondary)]">{project.description}</p>
        <dl className="mt-4 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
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
      </section>

      {project.status === 'ACTIVE' && (
        <form onSubmit={handleNominate} className={panel + ' space-y-4 p-6'}>
          <h3 className="text-lg font-semibold text-[var(--text-primary)]">Nominate & enroll student</h3>
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Student *
              {students.length > 0 ? (
                <select
                  className={field + ' mt-1'}
                  value={studentUserId}
                  onChange={e => setStudentUserId(e.target.value)}
                >
                  <option value="">Select student…</option>
                  {students.map(s => (
                    <option key={s.userId} value={s.userId}>
                      {s.name} ({s.rollNumber ?? s.email})
                    </option>
                  ))}
                </select>
              ) : (
                <input
                  type="number"
                  min={1}
                  className={field + ' mt-1'}
                  placeholder="Student user ID"
                  value={studentUserId}
                  onChange={e => setStudentUserId(e.target.value)}
                />
              )}
            </label>
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Booking ID (optional)
              <input
                type="number"
                min={1}
                className={field + ' mt-1'}
                value={bookingId}
                onChange={e => setBookingId(e.target.value)}
              />
            </label>
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Team name (optional)
              <input
                className={field + ' mt-1'}
                value={teamName}
                onChange={e => setTeamName(e.target.value)}
              />
            </label>
            <label className="text-sm font-medium text-[var(--text-secondary)]">
              Remarks (optional)
              <input
                className={field + ' mt-1'}
                value={remarks}
                onChange={e => setRemarks(e.target.value)}
              />
            </label>
          </div>
          <button type="submit" className={button} disabled={nominating}>
            <UserPlus size={15} /> {nominating ? 'Nominating…' : 'Nominate student'}
          </button>
        </form>
      )}

      {project.participants.length > 0 && (
        <section className={panel + ' p-5'}>
          <h3 className="text-lg font-semibold text-[var(--text-primary)]">
            Enrolled Institution Students ({project.participants.length})
          </h3>
          <ul className="mt-3 space-y-2">
            {project.participants.map(p => (
              <li key={p.userId} className="rounded-lg border border-[var(--border-subtle)] p-3 text-sm">
                <p className="font-semibold text-[var(--text-primary)]">{p.name}</p>
                <p className="text-xs text-[var(--text-muted)]">
                  {p.departmentName ?? 'Department N/A'}
                  {p.rollNumber ? ` · ${p.rollNumber}` : ''}
                  {p.teamName ? ` · Team: ${p.teamName}` : ''}
                </p>
              </li>
            ))}
          </ul>
        </section>
      )}

      {project.submissions.length > 0 && (
        <section className={panel + ' p-5'}>
          <h3 className="text-lg font-semibold text-[var(--text-primary)]">
            Scoped Student Submissions ({project.submissions.length})
          </h3>
          <div className="mt-3 space-y-3">
            {project.submissions.map(sub => (
              <div key={sub.id} className="rounded-lg border border-[var(--border-subtle)] p-3 text-sm">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <p className="font-semibold text-[var(--text-primary)]">
                    {sub.submittedByName} · Revision #{sub.revision}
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
                {sub.textContent && <p className="mt-2 text-[var(--text-secondary)]">{sub.textContent}</p>}
              </div>
            ))}
          </div>
        </section>
      )}
    </div>
  )
}

export default function CollegeProjectPanel({ collegeAdmin }: { collegeAdmin: boolean }) {
  const [tab, setTab] = useState<CollegeTab>('monitoring')
  const [filters, setFilters] = useState<ProjectFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selected, setSelected] = useState<Project | null>(null)
  const [notice, setNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)
  const [busyId, setBusyId] = useState<number | null>(null)
  const [rejectRemarksById, setRejectRemarksById] = useState<Record<number, string>>({})

  const [departments, setDepartments] = useState<CollegeDepartmentOption[]>([])
  const [students, setStudents] = useState<CollegeStudentOption[]>([])
  const [monitoringResult, setMonitoringResult] = useState<
    ProjectServiceResult<ProjectPage<CollegeProjectMonitorRecord>> | undefined
  >(undefined)
  const [availableResult, setAvailableResult] = useState<
    ProjectServiceResult<ProjectPage<Project>> | undefined
  >(undefined)
  const [requestsResult, setRequestsResult] = useState<
    ProjectServiceResult<ProjectPage<ProjectParticipationRequest>> | undefined
  >(undefined)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    let active = true
    Promise.all([
      fetchCollegeDepartmentsForProjects().catch(() => [] as CollegeDepartmentOption[]),
      fetchCollegeStudentsForProjects().catch(() => [] as CollegeStudentOption[]),
    ]).then(([depts, studs]) => {
      if (!active) return
      setDepartments(depts)
      setStudents(studs)
    })
    return () => { active = false }
  }, [])

  useEffect(() => {
    let active = true
    if (tab === 'monitoring') {
      listCollegeProjectMonitoring(filters)
        .then(res => {
          if (!active) return
          setMonitoringResult(res)
          setFailed(false)
        })
        .catch(() => { if (active) setFailed(true) })
    } else if (tab === 'available') {
      listCollegeAvailableProjects(filters)
        .then(res => {
          if (!active) return
          setAvailableResult(res)
          setFailed(false)
        })
        .catch(() => { if (active) setFailed(true) })
    } else {
      listCollegeProjectRequests(filters)
        .then(res => {
          if (!active) return
          setRequestsResult(res)
          setFailed(false)
        })
        .catch(() => { if (active) setFailed(true) })
    }
    return () => { active = false }
  }, [tab, filters, revision])

  async function handleOpenProject(projectId: number) {
    setNotice(null)
    try {
      const res = await getCollegeProject(projectId)
      if (res.status === 'available') setSelected(res.data)
      else setNotice({ tone: 'error', text: res.reason })
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to load project details.') })
    }
  }

  async function handleRequestDecision(requestId: number, decision: CollegeRequestDecision) {
    const remarks = (rejectRemarksById[requestId] ?? '').trim()
    if (decision === 'REJECT' && remarks.length < 3) {
      setNotice({ tone: 'error', text: 'Enter rejection remarks (at least 3 characters) before rejecting.' })
      return
    }
    setBusyId(requestId)
    setNotice(null)
    try {
      const res = await decideCollegeProjectRequest(requestId, { decision, remarks })
      if (res.status === 'unavailable') {
        setNotice({ tone: 'error', text: res.reason })
        return
      }
      setNotice({ tone: 'ok', text: `Request updated to ${res.data.status}.` })
      setRevision(r => r + 1)
    } catch (failure) {
      setNotice({ tone: 'error', text: formatApiError(failure, 'Unable to update request decision.') })
    } finally {
      setBusyId(null)
    }
  }

  if (selected) {
    return (
      <CollegeProjectDetailView
        project={selected}
        students={students}
        onBack={() => setSelected(null)}
        onNominated={() => setRevision(r => r + 1)}
      />
    )
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap gap-2">
        <button
          type="button"
          className={tab === 'monitoring' ? button : secondary}
          onClick={() => { setTab('monitoring'); setFilters(DEFAULT_FILTERS) }}
        >
          <FolderKanban size={15} /> Student Monitoring
        </button>
        <button
          type="button"
          className={tab === 'available' ? button : secondary}
          onClick={() => { setTab('available'); setFilters(DEFAULT_FILTERS) }}
        >
          <Compass size={15} /> Available Projects
        </button>
        <button
          type="button"
          className={tab === 'requests' ? button : secondary}
          onClick={() => { setTab('requests'); setFilters(DEFAULT_FILTERS) }}
        >
          <FileText size={15} /> Participation Requests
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
          <p className="text-[var(--status-error-text)]">Unable to load college project data.</p>
          <button type="button" className={secondary + ' mt-3'} onClick={() => setRevision(r => r + 1)}>
            <RotateCcw size={15} /> Retry
          </button>
        </div>
      ) : tab === 'monitoring' ? (
        <>
          {monitoringResult?.status === 'unavailable' && <UnavailableNotice message={monitoringResult.reason} />}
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
            {collegeAdmin && departments.length > 0 && (
              <label className="text-sm font-medium">
                Department
                <select
                  aria-label="Department"
                  className={field + ' mt-1'}
                  value={filters.departmentId}
                  onChange={e => setFilters(prev => ({ ...prev, departmentId: e.target.value, page: 0 }))}
                >
                  <option value="">All</option>
                  {departments.map(d => (
                    <option key={d.id} value={String(d.id)}>{d.name}</option>
                  ))}
                </select>
              </label>
            )}
          </Filters>
          <Loading result={{ data: monitoringResult?.status === 'available' ? monitoringResult.data : undefined, failed, retry: () => setRevision(r => r + 1) }}>
            {monitoringResult?.status === 'available' && (
              <>
                <Table
                  headers={['Student', 'Project', 'Industry', 'Progress', 'Submission', 'Status', 'Action']}
                  empty="No student project records match the current filters."
                >
                  {monitoringResult.data.items.map(rec => (
                    <tr key={rec.id}>
                      <td>
                        <p className="font-semibold text-[var(--text-primary)]">{rec.studentName}</p>
                        <p className="text-xs text-[var(--text-muted)]">
                          {rec.rollNumber ?? rec.studentEmail}
                          {rec.departmentName ? ` · ${rec.departmentName}` : ''}
                        </p>
                      </td>
                      <td>
                        <p className="font-medium text-[var(--text-primary)]">{rec.projectTitle}</p>
                        <p className="text-xs text-[var(--text-muted)]">{rec.opportunityTitle}</p>
                      </td>
                      <td>{rec.industryName}</td>
                      <td>{rec.progressPercent}%</td>
                      <td><Status value={rec.submissionStatus} /></td>
                      <td><Status value={rec.projectStatus} /></td>
                      <td>
                        <button
                          type="button"
                          className={secondary}
                          onClick={() => void handleOpenProject(rec.projectId)}
                        >
                          View
                        </button>
                      </td>
                    </tr>
                  ))}
                </Table>
                <Pagination
                  data={monitoringResult.data}
                  onPage={page => setFilters(prev => ({ ...prev, page }))}
                />
              </>
            )}
          </Loading>
        </>
      ) : tab === 'available' ? (
        <>
          {availableResult?.status === 'unavailable' && <UnavailableNotice message={availableResult.reason} />}
          <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
            <SelectFilter
              label="Exposure type"
              value={filters.exposureType}
              options={EXPOSURE_TYPES.map(t => t.value)}
              onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
            />
          </Filters>
          <Loading result={{ data: availableResult?.status === 'available' ? availableResult.data : undefined, failed, retry: () => setRevision(r => r + 1) }}>
            {availableResult?.status === 'available' && (
              <>
                <Table
                  headers={['Project', 'Industry', 'Mode', 'Capacity', 'Deadline', 'Action']}
                  empty="No active projects are currently available."
                >
                  {availableResult.data.items.map(project => (
                    <tr key={project.id}>
                      <td>
                        <p className="font-semibold text-[var(--text-primary)]">{project.title}</p>
                        <p className="text-xs text-[var(--text-muted)]">{exposureTypeLabel(project.exposureType)}</p>
                      </td>
                      <td>{project.industryName}</td>
                      <td>{humanize(project.mode)}</td>
                      <td>{project.enrolledCount}/{project.capacity}</td>
                      <td className="whitespace-nowrap">{project.deadline}</td>
                      <td>
                        <button
                          type="button"
                          className={secondary}
                          onClick={() => void handleOpenProject(project.id)}
                        >
                          View & Nominate
                        </button>
                      </td>
                    </tr>
                  ))}
                </Table>
                <Pagination
                  data={availableResult.data}
                  onPage={page => setFilters(prev => ({ ...prev, page }))}
                />
              </>
            )}
          </Loading>
        </>
      ) : (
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
                  headers={['Student', 'Project', 'Motivation', 'Submitted', 'Status', 'Decision']}
                  empty="No student project participation requests match the current filters."
                >
                  {requestsResult.data.items.map(req => (
                    <tr key={req.id}>
                      <td>
                        <p className="font-semibold text-[var(--text-primary)]">{req.studentName}</p>
                        <p className="text-xs text-[var(--text-muted)]">{req.rollNumber ?? req.studentEmail}</p>
                      </td>
                      <td>
                        <p className="font-medium text-[var(--text-primary)]">{req.projectTitle}</p>
                        <p className="text-xs text-[var(--text-muted)]">{req.industryName}</p>
                      </td>
                      <td className="max-w-xs text-xs text-[var(--text-muted)]">{req.motivation}</td>
                      <td className="whitespace-nowrap text-xs">{dateTime(req.createdAt)}</td>
                      <td><Status value={req.status} /></td>
                      <td>
                        {(req.status === 'SUBMITTED' || req.status === 'NOMINATED') ? (
                          <div className="space-y-1.5">
                            <input
                              className={field + ' text-xs'}
                              placeholder="Remarks (required to reject)"
                              value={rejectRemarksById[req.id] ?? ''}
                              onChange={e =>
                                setRejectRemarksById(prev => ({ ...prev, [req.id]: e.target.value }))
                              }
                            />
                            <div className="flex flex-wrap gap-1.5">
                              {req.status === 'SUBMITTED' && (
                                <button
                                  type="button"
                                  className={secondary}
                                  disabled={busyId === req.id}
                                  onClick={() => void handleRequestDecision(req.id, 'NOMINATE')}
                                >
                                  Nominate
                                </button>
                              )}
                              <button
                                type="button"
                                className={button}
                                disabled={busyId === req.id}
                                onClick={() => void handleRequestDecision(req.id, 'APPROVE')}
                              >
                                Approve
                              </button>
                              <button
                                type="button"
                                className="rounded-lg border border-rose-500/40 px-2.5 py-1.5 text-xs font-semibold text-[var(--status-error-text)] hover:bg-[var(--status-error-bg)]"
                                disabled={busyId === req.id}
                                onClick={() => void handleRequestDecision(req.id, 'REJECT')}
                              >
                                Reject
                              </button>
                            </div>
                          </div>
                        ) : (
                          <span className="text-xs text-[var(--text-muted)]">{req.reviewerRemarks ?? '—'}</span>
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
      )}
    </div>
  )
}
