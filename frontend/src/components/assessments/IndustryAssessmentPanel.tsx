import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import {
  ArrowLeft,
  CheckCircle2,
  ClipboardCheck,
  Plus,
  RotateCcw,
  Send,
  ShieldAlert,
  Trash2,
  UserPlus,
  Users,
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
  assignSessionMentor,
  createIndustryAssessment,
  getIndustryAssessment,
  getIndustrySessionAssessmentSummary,
  listActiveIndustryMentors,
  listIndustryAssessmentCandidates,
  listIndustryAssessmentOptions,
  listIndustryAssessments,
  listSessionMentors,
  publishAssessmentResults,
  removeSessionMentor,
  reviseIndustryAssessment,
  submitIndustryAssessment,
  updateIndustryAssessmentDraft,
} from '../../services/assessmentService'
import { formatApiError } from '../../services/serviceHelpers'
import {
  ASSESSMENT_CRITERIA,
  ASSESSMENT_STATUSES,
  MAX_ASSESSMENT_SKILLS,
  canEditAssessmentDraft,
  canPublishAssessment,
  canReviseAssessment,
  canSubmitAssessment,
  validateAssessmentEvaluationInputs,
} from '../../types/assessment'
import type {
  AssessmentCandidate,
  AssessmentCriterionCode,
  AssessmentFilterParams,
  AssessmentPage,
  AssessmentServiceResult,
  AssessmentUpsertPayload,
  IndustryAssessmentDetail,
  IndustryAssessmentItem,
  IndustryMentorStaffOption,
  MentorAssignmentView,
  SessionAssessmentSummary,
  SkillRatingInput,
} from '../../types/assessment'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import type { Opportunity, OpportunitySession } from '../../types/opportunity'

type SubTab = 'assessments' | 'candidates'

type CriterionDraft = {
  score: string
  comment: string
}

type SkillDraft = {
  skillName: string
  skillCode: string
  category: string
  rating: string
  comment: string
}

const DEFAULT_FILTERS: AssessmentFilterParams = {
  search: '',
  exposureType: '',
  status: '',
  departmentId: '',
  opportunityId: '',
  sessionId: '',
  eligibleOnly: true,
  page: 0,
  size: 10,
}

function PendingNotice({ message }: { message: string }) {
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

function useIndustryAssessmentData(
  tab: SubTab,
  filters: AssessmentFilterParams,
  selectedSessionId: string,
  canManageAssessments: boolean,
  canLoadStaffDirectory: boolean,
  revision: number,
) {
  const [data, setData] = useState<{
    options: AssessmentServiceResult<{
      opportunities: Opportunity[]
      sessionsByOpportunity: Record<number, OpportunitySession[]>
    }>
    assessments: AssessmentServiceResult<AssessmentPage<IndustryAssessmentItem>> | null
    candidates: AssessmentServiceResult<AssessmentPage<AssessmentCandidate>> | null
    sessionSummary: SessionAssessmentSummary | null
    mentors: MentorAssignmentView[]
    staffMentors: IndustryMentorStaffOption[]
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    const sessionNum = selectedSessionId ? Number(selectedSessionId) : null
    Promise.all([
      listIndustryAssessmentOptions(),
      tab === 'assessments' ? listIndustryAssessments(filters) : Promise.resolve(null),
      tab === 'candidates' ? listIndustryAssessmentCandidates(filters) : Promise.resolve(null),
      sessionNum ? getIndustrySessionAssessmentSummary(sessionNum).catch(() => null) : Promise.resolve(null),
      sessionNum ? listSessionMentors(sessionNum).catch(() => [] as MentorAssignmentView[]) : Promise.resolve([] as MentorAssignmentView[]),
      canManageAssessments && canLoadStaffDirectory ? listActiveIndustryMentors() : Promise.resolve([] as IndustryMentorStaffOption[]),
    ])
      .then(([options, assessments, candidates, sessionSummary, mentors, staffMentors]) => {
        if (!active) return
        setData({ options, assessments, candidates, sessionSummary, mentors, staffMentors })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [tab, filters, selectedSessionId, canManageAssessments, canLoadStaffDirectory, revision, retryCount])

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

function buildInitialCriteriaDraft(detail: IndustryAssessmentDetail | null): Record<AssessmentCriterionCode, CriterionDraft> {
  const draft = {} as Record<AssessmentCriterionCode, CriterionDraft>
  for (const criterion of ASSESSMENT_CRITERIA) {
    const existing = detail?.criterionScores.find(item => item.criterionCode === criterion.code)
    draft[criterion.code] = {
      score: existing ? String(existing.score) : '',
      comment: existing?.comment ?? '',
    }
  }
  return draft
}

function buildInitialSkillsDraft(detail: IndustryAssessmentDetail | null): SkillDraft[] {
  if (!detail?.skillRatings.length) return []
  return detail.skillRatings.map(skill => ({
    skillName: skill.skillName,
    skillCode: skill.skillCode,
    category: skill.category ?? '',
    rating: String(skill.rating),
    comment: skill.comment ?? '',
  }))
}

function PublishAssessmentDialog({
  studentName,
  busy,
  error,
  onConfirm,
  onCancel,
}: {
  studentName: string
  busy: boolean
  error: string
  onConfirm: (reason: string) => void
  onCancel: () => void
}) {
  const dialogRef = useRef<HTMLDialogElement>(null)
  const [reason, setReason] = useState('')

  useEffect(() => {
    dialogRef.current?.showModal()
  }, [])

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    onConfirm(reason)
  }

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby="publish-assessment-title"
      onCancel={event => {
        event.preventDefault()
        if (!busy) onCancel()
      }}
      className="m-auto w-[calc(100%-2rem)] max-w-md max-h-[90dvh] overflow-y-auto rounded-xl border border-[var(--border-subtle)] p-6 text-[var(--text-primary)] shadow-2xl backdrop:bg-slate-950/50"
    >
      <h2 id="publish-assessment-title" className="text-lg font-bold">Publish assessment results</h2>
      <p className="mt-2 text-sm text-[var(--text-secondary)]">
        Publish finalized evaluation results for <span className="font-semibold">{studentName}</span>? Published results become visible to the student and immutable.
      </p>
      <form className="mt-4 space-y-4" onSubmit={handleSubmit}>
        <label className="block text-sm font-medium">
          Publication note (optional)
          <input
            className={field + ' mt-1'}
            maxLength={500}
            value={reason}
            onChange={event => setReason(event.target.value)}
            disabled={busy}
            placeholder="Optional audit note"
          />
        </label>
        {error && <p role="alert" className="text-sm text-[var(--status-error-text)]">{error}</p>}
        <div className="flex justify-end gap-2">
          <button type="button" className={secondary} disabled={busy} onClick={onCancel}>
            Cancel
          </button>
          <button type="submit" className={button} disabled={busy}>
            {busy ? 'Publishing…' : 'Publish results'}
          </button>
        </div>
      </form>
    </dialog>
  )
}

function AssessmentEditorView({
  mode,
  candidate,
  initialDetail,
  canEvaluate,
  canPublish,
  onBack,
  onChanged,
}: {
  mode: 'create' | 'detail'
  candidate: AssessmentCandidate | null
  initialDetail: IndustryAssessmentDetail | null
  canEvaluate: boolean
  canPublish: boolean
  onBack: () => void
  onChanged: () => void
}) {
  const [detail, setDetail] = useState<IndustryAssessmentDetail | null>(initialDetail)
  const [criteria, setCriteria] = useState<Record<AssessmentCriterionCode, CriterionDraft>>(() =>
    buildInitialCriteriaDraft(initialDetail),
  )
  const [skills, setSkills] = useState<SkillDraft[]>(() => buildInitialSkillsDraft(initialDetail))
  const [mentorFeedback, setMentorFeedback] = useState(() => initialDetail?.mentorFeedback ?? '')
  const [recommendations, setRecommendations] = useState(
    () => initialDetail?.improvementRecommendations ?? '',
  )
  const [internalNotes, setInternalNotes] = useState(() => initialDetail?.internalNotes ?? '')

  const [showErrors, setShowErrors] = useState(false)
  const [busy, setBusy] = useState(false)
  const [actionError, setActionError] = useState('')
  const [notice, setNotice] = useState('')
  const [publishDialogOpen, setPublishDialogOpen] = useState(false)
  const [publishError, setPublishError] = useState('')

  const mountedRef = useRef(true)
  const actionLockRef = useRef(false)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  function syncFormFromDetail(next: IndustryAssessmentDetail) {
    setDetail(next)
    setCriteria(buildInitialCriteriaDraft(next))
    setSkills(buildInitialSkillsDraft(next))
    setMentorFeedback(next.mentorFeedback ?? '')
    setRecommendations(next.improvementRecommendations ?? '')
    setInternalNotes(next.internalNotes ?? '')
  }

  useEffect(() => {
    if (mode !== 'detail' || !initialDetail?.id) return
    let active = true
    getIndustryAssessment(initialDetail.id)
      .then(fresh => {
        if (!active || !mountedRef.current) return
        syncFormFromDetail(fresh)
      })
      .catch(failure => {
        if (!active || !mountedRef.current) return
        setActionError(formatApiError(failure, 'Loaded cached assessment summary.'))
      })
    return () => { active = false }
  }, [mode, initialDetail?.id])

  const isEditable = canEvaluate && (detail === null || canEditAssessmentDraft(detail.status))
  const canSubmit = Boolean(detail && canEvaluate && canSubmitAssessment(detail.status))
  const canRevise = Boolean(detail && canEvaluate && canReviseAssessment(detail.status))
  const publishPermitted = Boolean(
    detail && canPublishAssessment(detail.status, detail.attendanceWindowStatus, canPublish),
  )

  function buildPayload(): AssessmentUpsertPayload {
    const criterionScores = ASSESSMENT_CRITERIA
      .filter(item => criteria[item.code]?.score.trim() !== '')
      .map(item => ({
        criterionCode: item.code,
        score: Number(criteria[item.code].score),
        comment: criteria[item.code].comment.trim() || null,
      }))

    const skillRatings: SkillRatingInput[] = skills.map(item => ({
      skillCode: item.skillCode.trim() || null,
      skillName: item.skillName.trim(),
      category: item.category.trim() || null,
      rating: Number(item.rating),
      comment: item.comment.trim() || null,
    }))

    return {
      criterionScores,
      skillRatings,
      mentorFeedback: mentorFeedback.trim() || null,
      improvementRecommendations: recommendations.trim() || null,
      internalNotes: internalNotes.trim() || null,
    }
  }

  const payload = buildPayload()
  const draftErrors = validateAssessmentEvaluationInputs(payload, { strictForSubmit: false })
  const submitErrors = validateAssessmentEvaluationInputs(payload, { strictForSubmit: true })

  async function handleSaveDraft(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setShowErrors(true)
    setActionError('')
    setNotice('')
    if (Object.keys(draftErrors).length > 0 || !isEditable || actionLockRef.current) return

    actionLockRef.current = true
    setBusy(true)
    try {
      const saved = detail
        ? await updateIndustryAssessmentDraft(detail.id, payload)
        : await createIndustryAssessment(candidate!.bookingParticipantId, payload)
      if (!mountedRef.current) return
      syncFormFromDetail(saved)
      setShowErrors(false)
      setNotice(`Saved draft evaluation (v${saved.version}).`)
      onChanged()
    } catch (failure) {
      if (mountedRef.current) {
        setActionError(formatApiError(failure, 'Could not save draft assessment.'))
      }
    } finally {
      actionLockRef.current = false
      if (mountedRef.current) setBusy(false)
    }
  }

  async function handleSubmitForReview() {
    if (!detail || !canSubmit || busy || actionLockRef.current) return
    setShowErrors(true)
    setActionError('')
    setNotice('')
    if (Object.keys(submitErrors).length > 0) return

    actionLockRef.current = true
    setBusy(true)
    try {
      const updatedDraft = await updateIndustryAssessmentDraft(detail.id, payload)
      const submitted = await submitIndustryAssessment(updatedDraft.id)
      if (!mountedRef.current) return
      syncFormFromDetail(submitted)
      setShowErrors(false)
      setNotice('Assessment submitted for institutional college review.')
      onChanged()
    } catch (failure) {
      if (mountedRef.current) {
        setActionError(formatApiError(failure, 'Could not submit assessment for college review.'))
      }
    } finally {
      actionLockRef.current = false
      if (mountedRef.current) setBusy(false)
    }
  }

  async function handleRevise() {
    if (!detail || !canRevise || busy || actionLockRef.current) return
    actionLockRef.current = true
    setBusy(true)
    setActionError('')
    setNotice('')
    try {
      const nextVersion = await reviseIndustryAssessment(detail.id)
      if (!mountedRef.current) return
      syncFormFromDetail(nextVersion)
      setNotice(`Created revised draft v${nextVersion.version} from returned assessment.`)
      onChanged()
    } catch (failure) {
      if (mountedRef.current) {
        setActionError(formatApiError(failure, 'Could not create revised assessment draft.'))
      }
    } finally {
      actionLockRef.current = false
      if (mountedRef.current) setBusy(false)
    }
  }

  async function handlePublish(reason: string) {
    if (!detail || !publishPermitted || busy || actionLockRef.current) return
    actionLockRef.current = true
    setBusy(true)
    setPublishError('')
    try {
      const published = await publishAssessmentResults(detail.id, reason)
      if (!mountedRef.current) return
      syncFormFromDetail(published)
      setPublishDialogOpen(false)
      setNotice('Assessment results officially published to the student.')
      onChanged()
    } catch (failure) {
      if (mountedRef.current) {
        setPublishError(formatApiError(failure, 'Could not publish assessment results.'))
      }
    } finally {
      actionLockRef.current = false
      if (mountedRef.current) setBusy(false)
    }
  }

  const headerName = detail?.studentName ?? candidate?.studentName ?? 'Participant'
  const headerRef = detail?.bookingReference ?? candidate?.bookingReference ?? '—'
  const headerOpp = detail?.opportunityTitle ?? candidate?.opportunityTitle ?? 'Exposure assessment'

  return (
    <div className="space-y-6">
      <button type="button" className={secondary} onClick={onBack}>
        <ArrowLeft size={16} aria-hidden="true" />
        Back to assessments
      </button>

      {notice && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{notice}</p>}
      {actionError && <p role="alert" className="text-sm text-[var(--status-error-text)]">{actionError}</p>}

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              {detail && <Status value={detail.status} />}
              {detail && <Status value={detail.attendanceStatus} />}
              {detail && <Status value={detail.attendanceWindowStatus} />}
              {detail && (
                <span className="rounded-full bg-[var(--bg-surface-secondary)] px-2.5 py-0.5 text-xs font-medium text-[var(--text-secondary)]">
                  Version {detail.version}
                </span>
              )}
            </div>
            <h3 className="mt-3 text-xl font-bold">{headerName}</h3>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              {headerOpp} · Ref {headerRef}
            </p>
          </div>

          <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-4 py-3 text-sm">
            <p className="text-xs text-[var(--text-muted)]">Authoritative score</p>
            <p className="mt-1 text-lg font-bold text-[var(--text-primary)]">
              {detail?.totalScore !== null && detail?.totalScore !== undefined
                ? `${detail.totalScore}/${detail.maxTotalScore}`
                : 'Draft'}
              {detail?.overallPercentage !== null && detail?.overallPercentage !== undefined
                ? ` (${detail.overallPercentage.toFixed(1)}%)`
                : ''}
            </p>
            {detail?.grade && (
              <p className="text-xs font-semibold text-[var(--accent-primary)]">{humanize(detail.grade)}</p>
            )}
          </div>
        </div>

        {detail?.collegeReview && (
          <div className="mt-4 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm">
            <p className="font-semibold text-[var(--text-primary)]">
              Latest college review: {humanize(detail.collegeReview.decision)}
            </p>
            <p className="mt-1 text-[var(--text-secondary)]">{detail.collegeReview.rationale}</p>
            <p className="mt-1 text-xs text-[var(--text-muted)]">
              {detail.collegeReview.reviewerName} · {dateTime(detail.collegeReview.reviewedAt)}
            </p>
          </div>
        )}

        {detail && detail.status === 'APPROVED' && detail.attendanceWindowStatus !== 'FINALIZED' && (
          <div className="mt-4">
            <PendingNotice message="Assessment is college-approved, but publication requires finalized session attendance (AttendanceWindowStatus: FINALIZED)." />
          </div>
        )}

        {(canRevise || publishPermitted) && (
          <div className="mt-4 flex flex-wrap gap-2 border-t border-[var(--border-subtle)] pt-4">
            {canRevise && (
              <button type="button" className={button} disabled={busy} onClick={() => void handleRevise()}>
                <RotateCcw size={15} aria-hidden="true" />
                {busy ? 'Creating revision…' : 'Create revised draft (v+1)'}
              </button>
            )}
            {publishPermitted && (
              <button
                type="button"
                className={button}
                disabled={busy}
                onClick={() => {
                  setPublishError('')
                  setPublishDialogOpen(true)
                }}
              >
                <CheckCircle2 size={15} aria-hidden="true" />
                Publish results
              </button>
            )}
          </div>
        )}
      </section>

      <form className={panel + ' space-y-6 p-6'} onSubmit={event => void handleSaveDraft(event)} noValidate>
        <div className="space-y-4">
          <h4 className="text-base font-semibold">Evaluation rubric (1–5 integer scale)</h4>
          {showErrors && (draftErrors.criteria || submitErrors.criteria) && (
            <p role="alert" className="text-xs text-[var(--status-error-text)]">
              {draftErrors.criteria ?? submitErrors.criteria}
            </p>
          )}
          <div className="grid gap-4 lg:grid-cols-2">
            {ASSESSMENT_CRITERIA.map(item => (
              <div key={item.code} className="rounded-lg border border-[var(--border-subtle)] p-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-sm font-semibold text-[var(--text-primary)]">{item.label}</span>
                  <select
                    aria-label={`${item.label} score`}
                    className={field + ' w-28'}
                    value={criteria[item.code]?.score ?? ''}
                    disabled={!isEditable || busy}
                    onChange={event =>
                      setCriteria(prev => ({
                        ...prev,
                        [item.code]: { ...prev[item.code], score: event.target.value },
                      }))
                    }
                  >
                    <option value="">Unscored</option>
                    {[1, 2, 3, 4, 5].map(val => (
                      <option key={val} value={val}>{val} / 5</option>
                    ))}
                  </select>
                </div>
                <input
                  className={field + ' mt-2 text-xs'}
                  maxLength={500}
                  disabled={!isEditable || busy}
                  placeholder="Optional criterion observation (max 500 chars)"
                  value={criteria[item.code]?.comment ?? ''}
                  onChange={event =>
                    setCriteria(prev => ({
                      ...prev,
                      [item.code]: { ...prev[item.code], comment: event.target.value },
                    }))
                  }
                />
              </div>
            ))}
          </div>
        </div>

        <div className="space-y-3 border-t border-[var(--border-subtle)] pt-5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h4 className="text-base font-semibold">Skill ratings ({skills.length} / {MAX_ASSESSMENT_SKILLS})</h4>
            {isEditable && skills.length < MAX_ASSESSMENT_SKILLS && (
              <button
                type="button"
                className={secondary}
                disabled={busy}
                onClick={() =>
                  setSkills(prev => [
                    ...prev,
                    { skillName: '', skillCode: '', category: '', rating: '4', comment: '' },
                  ])
                }
              >
                <Plus size={14} aria-hidden="true" />
                Add skill rating
              </button>
            )}
          </div>

          {showErrors && (draftErrors.skills || submitErrors.skills) && (
            <p role="alert" className="text-xs text-[var(--status-error-text)]">
              {draftErrors.skills ?? submitErrors.skills}
            </p>
          )}

          {skills.length === 0 ? (
            <p className="text-sm text-[var(--text-muted)]">
              No skill ratings added yet. At least 1 skill rating is required before submitting for college review.
            </p>
          ) : (
            <div className="space-y-3">
              {skills.map((skill, index) => (
                <div key={index} className="grid gap-3 rounded-lg border border-[var(--border-subtle)] p-3 sm:grid-cols-12">
                  <input
                    className={field + ' sm:col-span-4'}
                    maxLength={120}
                    disabled={!isEditable || busy}
                    placeholder="Skill name *"
                    value={skill.skillName}
                    onChange={event =>
                      setSkills(prev => prev.map((entry, idx) => (idx === index ? { ...entry, skillName: event.target.value } : entry)))
                    }
                  />
                  <input
                    className={field + ' sm:col-span-3'}
                    maxLength={80}
                    disabled={!isEditable || busy}
                    placeholder="Category (optional)"
                    value={skill.category}
                    onChange={event =>
                      setSkills(prev => prev.map((entry, idx) => (idx === index ? { ...entry, category: event.target.value } : entry)))
                    }
                  />
                  <select
                    aria-label={`Skill rating ${index + 1}`}
                    className={field + ' sm:col-span-2'}
                    value={skill.rating}
                    disabled={!isEditable || busy}
                    onChange={event =>
                      setSkills(prev => prev.map((entry, idx) => (idx === index ? { ...entry, rating: event.target.value } : entry)))
                    }
                  >
                    {[1, 2, 3, 4, 5].map(val => (
                      <option key={val} value={val}>{val} / 5</option>
                    ))}
                  </select>
                  <input
                    className={field + ' sm:col-span-2'}
                    maxLength={500}
                    disabled={!isEditable || busy}
                    placeholder="Comment"
                    value={skill.comment}
                    onChange={event =>
                      setSkills(prev => prev.map((entry, idx) => (idx === index ? { ...entry, comment: event.target.value } : entry)))
                    }
                  />
                  {isEditable && (
                    <button
                      type="button"
                      className={secondary + ' sm:col-span-1'}
                      aria-label={`Remove skill ${index + 1}`}
                      disabled={busy}
                      onClick={() => setSkills(prev => prev.filter((_, idx) => idx !== index))}
                    >
                      <Trash2 size={14} aria-hidden="true" />
                    </button>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="space-y-4 border-t border-[var(--border-subtle)] pt-5">
          <label className="block text-sm font-medium">
            Mentor feedback (10–1500 characters for submission)
            <textarea
              rows={3}
              maxLength={1500}
              className={field + ' mt-1'}
              disabled={!isEditable || busy}
              value={mentorFeedback}
              onChange={event => setMentorFeedback(event.target.value)}
              placeholder="Summarize technical understanding, safety adherence, and participation"
            />
            {showErrors && (draftErrors.mentorFeedback || submitErrors.mentorFeedback) && (
              <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">
                {draftErrors.mentorFeedback ?? submitErrors.mentorFeedback}
              </span>
            )}
          </label>

          <label className="block text-sm font-medium">
            Improvement recommendations (optional, max 1000 chars)
            <textarea
              rows={2}
              maxLength={1000}
              className={field + ' mt-1'}
              disabled={!isEditable || busy}
              value={recommendations}
              onChange={event => setRecommendations(event.target.value)}
            />
          </label>

          <label className="block text-sm font-medium">
            Industry internal notes (hidden from college & student, max 1000 chars)
            <textarea
              rows={2}
              maxLength={1000}
              className={field + ' mt-1'}
              disabled={!isEditable || busy}
              value={internalNotes}
              onChange={event => setInternalNotes(event.target.value)}
            />
          </label>
        </div>

        {isEditable && (
          <div className="flex flex-wrap gap-3">
            <button type="submit" className={secondary} disabled={busy}>
              {busy ? 'Saving…' : detail ? 'Save draft changes' : 'Save initial draft'}
            </button>
            {canSubmit && (
              <button
                type="button"
                className={button}
                disabled={busy}
                onClick={() => void handleSubmitForReview()}
              >
                <Send size={15} aria-hidden="true" />
                Submit for college review
              </button>
            )}
          </div>
        )}
      </form>

      {!!detail?.auditHistory.length && (
        <section className="space-y-3">
          <h4 className="text-base font-semibold">Assessment audit trail</h4>
          <Table headers={['Event', 'From', 'To', 'Actor', 'Details', 'Time']} empty="">
            {detail.auditHistory.map(entry => (
              <tr key={entry.id}>
                <td className="font-medium">{humanize(entry.eventType)}</td>
                <td>{entry.previousStatus ? <Status value={entry.previousStatus} /> : '—'}</td>
                <td><Status value={entry.newStatus} /></td>
                <td>{entry.actorName}</td>
                <td>{entry.details ?? '—'}</td>
                <td className="whitespace-nowrap">{dateTime(entry.occurredAt)}</td>
              </tr>
            ))}
          </Table>
        </section>
      )}

      {publishDialogOpen && detail && (
        <PublishAssessmentDialog
          studentName={detail.studentName}
          busy={busy}
          error={publishError}
          onConfirm={reason => void handlePublish(reason)}
          onCancel={() => setPublishDialogOpen(false)}
        />
      )}
    </div>
  )
}

export default function IndustryAssessmentPanel({
  canManageAssessments,
  canEvaluate,
  canPublish,
  canLoadStaffDirectory = false,
}: {
  canManageAssessments: boolean
  canEvaluate: boolean
  canPublish: boolean
  canLoadStaffDirectory?: boolean
}) {
  const [tab, setTab] = useState<SubTab>('assessments')
  const [selectedOpportunityId, setSelectedOpportunityId] = useState('')
  const [selectedSessionId, setSelectedSessionId] = useState('')
  const [filters, setFilters] = useState<AssessmentFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)

  const [mentorUserIdInput, setMentorUserIdInput] = useState('')
  const [mentorBusy, setMentorBusy] = useState(false)
  const [mentorError, setMentorError] = useState('')
  const [notice, setNotice] = useState('')

  const [editorState, setEditorState] = useState<{
    mode: 'create' | 'detail'
    candidate: AssessmentCandidate | null
    detail: IndustryAssessmentDetail | null
  } | null>(null)

  const panelMountedRef = useRef(true)
  const openSeqRef = useRef(0)
  const mentorLockRef = useRef(false)

  useEffect(() => {
    panelMountedRef.current = true
    return () => {
      panelMountedRef.current = false
    }
  }, [])

  const effectiveFilters: AssessmentFilterParams = {
    ...filters,
    opportunityId: selectedOpportunityId,
    sessionId: selectedSessionId,
  }

  const state = useIndustryAssessmentData(
    tab,
    effectiveFilters,
    selectedSessionId,
    canManageAssessments,
    canLoadStaffDirectory,
    revision,
  )

  const optionsService = state.data?.options
  const assessmentsService = state.data?.assessments
  const candidatesService = state.data?.candidates
  const sessionSummary = state.data?.sessionSummary ?? null
  const sessionMentors = state.data?.mentors ?? []
  const staffMentors = state.data?.staffMentors ?? []

  const apiUnavailable =
    assessmentsService?.status === 'unavailable' || candidatesService?.status === 'unavailable'

  const opportunities = optionsService?.status === 'available' ? optionsService.data.opportunities : []
  const sessions =
    optionsService?.status === 'available' && selectedOpportunityId
      ? (optionsService.data.sessionsByOpportunity[Number(selectedOpportunityId)] ?? [])
      : []

  const assessmentPage = assessmentsService?.status === 'available' ? assessmentsService.data : null
  const assessmentItems = assessmentPage?.items ?? []
  const candidatePage = candidatesService?.status === 'available' ? candidatesService.data : null
  const candidateItems = candidatePage?.items ?? []

  async function handleAssignMentor(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const mentorId = Number(mentorUserIdInput)
    if (!selectedSessionId || !Number.isInteger(mentorId) || mentorId <= 0 || mentorBusy || mentorLockRef.current) return
    mentorLockRef.current = true
    setMentorBusy(true)
    setMentorError('')
    setNotice('')
    try {
      const assigned = await assignSessionMentor(Number(selectedSessionId), mentorId)
      if (!panelMountedRef.current) return
      setMentorUserIdInput('')
      setNotice(`Assigned mentor ${assigned.mentorName} to session.`)
      setRevision(value => value + 1)
    } catch (failure) {
      if (panelMountedRef.current) {
        setMentorError(formatApiError(failure, 'Could not assign mentor to this session.'))
      }
    } finally {
      mentorLockRef.current = false
      if (panelMountedRef.current) setMentorBusy(false)
    }
  }

  async function handleRemoveMentor(mentorUserId: number, name: string) {
    if (!selectedSessionId || mentorBusy || mentorLockRef.current) return
    mentorLockRef.current = true
    setMentorBusy(true)
    setMentorError('')
    setNotice('')
    try {
      await removeSessionMentor(Number(selectedSessionId), mentorUserId)
      if (!panelMountedRef.current) return
      setNotice(`Removed mentor ${name} from session.`)
      setRevision(value => value + 1)
    } catch (failure) {
      if (panelMountedRef.current) {
        setMentorError(formatApiError(failure, 'Could not remove mentor assignment.'))
      }
    } finally {
      mentorLockRef.current = false
      if (panelMountedRef.current) setMentorBusy(false)
    }
  }

  async function openAssessmentById(assessmentId: number) {
    const seq = ++openSeqRef.current
    setNotice('')
    setMentorError('')
    try {
      const detail = await getIndustryAssessment(assessmentId)
      if (!panelMountedRef.current || openSeqRef.current !== seq) return
      setEditorState({ mode: 'detail', candidate: null, detail })
    } catch (failure) {
      if (panelMountedRef.current && openSeqRef.current === seq) {
        setMentorError(formatApiError(failure, 'Could not load assessment detail.'))
      }
    }
  }

  if (editorState) {
    return (
      <AssessmentEditorView
        mode={editorState.mode}
        candidate={editorState.candidate}
        initialDetail={editorState.detail}
        canEvaluate={canEvaluate}
        canPublish={canPublish}
        onBack={() => setEditorState(null)}
        onChanged={() => setRevision(value => value + 1)}
      />
    )
  }

  return (
    <div className="space-y-6">
      {!canPublish && (
        <PendingNotice message="Evaluation drafts and review submissions are enabled for Supervisors and assigned Mentors. Official result publication is restricted to Industry Administrators." />
      )}

      {notice && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{notice}</p>}
      {mentorError && <p role="alert" className="text-sm text-[var(--status-error-text)]">{mentorError}</p>}

      {(assessmentsService?.status === 'unavailable' || candidatesService?.status === 'unavailable') && (
        <PendingNotice
          message={
            assessmentsService?.status === 'unavailable'
              ? assessmentsService.reason
              : candidatesService?.status === 'unavailable'
                ? candidatesService.reason
                : 'Assessment API is unavailable.'
          }
        />
      )}

      <section className={panel + ' space-y-4 p-5'}>
        <div className="grid gap-4 sm:grid-cols-2">
          <label className="block text-sm font-medium">
            Opportunity filter
            <select
              className={field + ' mt-1'}
              value={selectedOpportunityId}
              onChange={event => {
                setSelectedOpportunityId(event.target.value)
                setSelectedSessionId('')
              }}
              disabled={opportunities.length === 0}
            >
              <option value="">All opportunities</option>
              {opportunities.map(item => (
                <option key={item.id} value={item.id}>{item.title}</option>
              ))}
            </select>
          </label>

          <label className="block text-sm font-medium">
            Scheduled session filter
            <select
              className={field + ' mt-1'}
              value={selectedSessionId}
              onChange={event => setSelectedSessionId(event.target.value)}
              disabled={!selectedOpportunityId || sessions.length === 0}
            >
              <option value="">All sessions</option>
              {sessions.map(session => (
                <option key={session.id} value={session.id}>
                  {session.title} ({dateTime(session.startAt)})
                </option>
              ))}
            </select>
          </label>
        </div>

        {selectedSessionId && sessionSummary && (
          <div className="grid gap-3 border-t border-[var(--border-subtle)] pt-4 text-xs sm:grid-cols-4 lg:grid-cols-8">
            <div className="rounded bg-[var(--bg-surface-secondary)] p-2.5">
              <p className="text-[var(--text-muted)]">Verified</p>
              <p className="mt-0.5 text-base font-bold">{sessionSummary.eligibleVerifiedCount}</p>
            </div>
            <div className="rounded bg-[var(--bg-surface-secondary)] p-2.5">
              <p className="text-[var(--text-muted)]">Drafts</p>
              <p className="mt-0.5 text-base font-bold">{sessionSummary.draftedCount}</p>
            </div>
            <div className="rounded bg-[var(--bg-surface-secondary)] p-2.5">
              <p className="text-[var(--text-muted)]">Submitted</p>
              <p className="mt-0.5 text-base font-bold">{sessionSummary.submittedCount}</p>
            </div>
            <div className="rounded bg-[var(--bg-surface-secondary)] p-2.5">
              <p className="text-[var(--text-muted)]">Approved</p>
              <p className="mt-0.5 text-base font-bold">{sessionSummary.approvedCount}</p>
            </div>
            <div className="rounded bg-[var(--bg-surface-secondary)] p-2.5">
              <p className="text-[var(--text-muted)]">Returned</p>
              <p className="mt-0.5 text-base font-bold">{sessionSummary.returnedCount}</p>
            </div>
            <div className="rounded bg-[var(--bg-surface-secondary)] p-2.5">
              <p className="text-[var(--text-muted)]">Rejected</p>
              <p className="mt-0.5 text-base font-bold">{sessionSummary.rejectedCount}</p>
            </div>
            <div className="rounded bg-[var(--bg-surface-secondary)] p-2.5">
              <p className="text-[var(--text-muted)]">Published</p>
              <p className="mt-0.5 text-base font-bold">{sessionSummary.publishedCount}</p>
            </div>
            <div className="rounded bg-[var(--bg-surface-secondary)] p-2.5">
              <p className="text-[var(--text-muted)]">Avg score</p>
              <p className="mt-0.5 text-base font-bold">
                {sessionSummary.averagePublishedScore !== null ? sessionSummary.averagePublishedScore.toFixed(2) : '—'}
              </p>
            </div>
          </div>
        )}

        {selectedSessionId && canManageAssessments && (
          <div className="space-y-3 border-t border-[var(--border-subtle)] pt-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="flex items-center gap-2 text-sm font-semibold text-[var(--text-primary)]">
                <Users size={15} className="text-[var(--accent-primary)]" aria-hidden="true" />
                Session mentor assignments ({sessionMentors.length})
              </h3>
              <form className="flex flex-wrap items-center gap-2" onSubmit={event => void handleAssignMentor(event)}>
                {staffMentors.length > 0 ? (
                  <select
                    aria-label="Select industry mentor"
                    className={field + ' w-56'}
                    value={mentorUserIdInput}
                    onChange={event => setMentorUserIdInput(event.target.value)}
                    disabled={mentorBusy}
                  >
                    <option value="">Select active mentor</option>
                    {staffMentors.map(member => (
                      <option key={member.userId!} value={member.userId!}>
                        {member.name} ({member.email})
                      </option>
                    ))}
                  </select>
                ) : (
                  <input
                    type="text"
                    inputMode="numeric"
                    className={field + ' w-44'}
                    placeholder="Mentor user ID"
                    value={mentorUserIdInput}
                    onChange={event => setMentorUserIdInput(event.target.value.replace(/\D/g, ''))}
                    disabled={mentorBusy}
                  />
                )}
                <button type="submit" className={secondary} disabled={mentorBusy || !mentorUserIdInput}>
                  <UserPlus size={14} aria-hidden="true" />
                  Assign mentor
                </button>
              </form>
            </div>

            {sessionMentors.length > 0 && (
              <div className="flex flex-wrap gap-2">
                {sessionMentors.map(mentor => (
                  <span
                    key={mentor.id}
                    className="inline-flex items-center gap-2 rounded-full border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-3 py-1 text-xs font-medium text-[var(--text-primary)]"
                  >
                    {mentor.mentorName}
                    <button
                      type="button"
                      className="text-[var(--status-error-text)] hover:text-[var(--status-error-text)]"
                      aria-label={`Unassign ${mentor.mentorName}`}
                      disabled={mentorBusy}
                      onClick={() => void handleRemoveMentor(mentor.mentorUserId, mentor.mentorName)}
                    >
                      ×
                    </button>
                  </span>
                ))}
              </div>
            )}
          </div>
        )}
      </section>

      <div className="flex flex-wrap gap-2 border-b border-[var(--border-subtle)] pb-4" role="tablist" aria-label="Industry assessment views">
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'assessments'}
          className={tab === 'assessments' ? button : secondary}
          onClick={() => setTab('assessments')}
        >
          <ClipboardCheck size={16} aria-hidden="true" />
          Assessments
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'candidates'}
          className={tab === 'candidates' ? button : secondary}
          onClick={() => setTab('candidates')}
        >
          <Plus size={16} aria-hidden="true" />
          Eligible Candidates
        </button>
      </div>

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        <SelectFilter
          label="Exposure type"
          value={filters.exposureType}
          options={EXPOSURE_TYPES.map(item => item.value)}
          onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
        />
        {tab === 'assessments' ? (
          <SelectFilter
            label="Status"
            value={filters.status}
            options={ASSESSMENT_STATUSES}
            onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
          />
        ) : (
          <label className="flex items-center gap-2 pb-2 text-sm font-medium">
            <input
              type="checkbox"
              checked={Boolean(filters.eligibleOnly)}
              onChange={event => setFilters(prev => ({ ...prev, eligibleOnly: event.target.checked, page: 0 }))}
            />
            Eligible for draft only
          </label>
        )}
        {(filters.search || filters.exposureType || filters.status) && (
          <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
            Reset filters
          </button>
        )}
      </Filters>

      <Loading result={state}>
        {tab === 'assessments' ? (
          <>
            <Table
              headers={[
                'Participant',
                'Opportunity & ref',
                'Exposure type',
                'Version',
                'Score & grade',
                'Status',
                'Actions',
              ]}
              empty={
                apiUnavailable
                  ? 'Industry assessments are unavailable on this backend.'
                  : 'No assessments match these filters.'
              }
            >
              {!!assessmentItems.length && assessmentItems.map(item => (
                <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
                  <td className="min-w-44">
                    <p className="font-semibold text-[var(--text-primary)]">{item.studentName}</p>
                    <p className="text-xs text-[var(--text-muted)]">
                      {item.collegeName ?? 'College'} · {item.rollNumber ?? item.studentEmail}
                    </p>
                  </td>
                  <td>
                    <p className="font-medium">{item.opportunityTitle}</p>
                    <p className="font-mono text-xs text-[var(--text-muted)]">{item.bookingReference}</p>
                  </td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td>v{item.version}</td>
                  <td>
                    <p className="font-semibold tabular-nums">
                      {item.totalScore !== null ? `${item.totalScore}/${item.maxTotalScore}` : 'Draft'}
                    </p>
                    {item.grade && <p className="text-xs text-[var(--text-muted)]">{humanize(item.grade)}</p>}
                  </td>
                  <td><Status value={item.status} /></td>
                  <td>
                    <button
                      type="button"
                      className={secondary}
                      onClick={() => void openAssessmentById(item.id)}
                    >
                      {canEditAssessmentDraft(item.status) ? 'Edit evaluation' : 'Details'}
                    </button>
                  </td>
                </tr>
              ))}
            </Table>
            {assessmentPage && (
              <Pagination
                data={assessmentPage}
                onPage={nextPage => setFilters(prev => ({ ...prev, page: nextPage }))}
              />
            )}
          </>
        ) : (
          <>
            <Table
              headers={[
                'Participant',
                'Opportunity & ref',
                'Attendance',
                'Eligibility',
                'Current assessment',
                'Actions',
              ]}
              empty={
                apiUnavailable
                  ? 'Assessment candidate roster is unavailable on this backend.'
                  : 'No participants match these candidate filters.'
              }
            >
              {!!candidateItems.length && candidateItems.map(candidate => (
                <tr key={candidate.bookingParticipantId} className="hover:bg-[var(--bg-surface-secondary)]">
                  <td className="min-w-44">
                    <p className="font-semibold text-[var(--text-primary)]">{candidate.studentName}</p>
                    <p className="text-xs text-[var(--text-muted)]">
                      {candidate.collegeName ?? 'College'} · {candidate.rollNumber ?? candidate.studentEmail}
                    </p>
                  </td>
                  <td>
                    <p className="font-medium">{candidate.opportunityTitle}</p>
                    <p className="font-mono text-xs text-[var(--text-muted)]">{candidate.bookingReference}</p>
                  </td>
                  <td>
                    <Status value={candidate.attendanceStatus} />
                    <p className="mt-1 text-xs text-[var(--text-muted)]">
                      Window: {humanize(candidate.attendanceWindowStatus)}
                    </p>
                  </td>
                  <td>
                    {candidate.eligibleForDraft ? (
                      <span className="text-xs font-semibold text-[var(--status-success-text)]">Eligible</span>
                    ) : (
                      <span className="text-xs text-[var(--status-error-text)]">
                        {candidate.ineligibilityReason ?? 'Requires VERIFIED attendance'}
                      </span>
                    )}
                  </td>
                  <td>
                    {candidate.currentAssessmentStatus ? (
                      <div>
                        <Status value={candidate.currentAssessmentStatus} />
                        {candidate.currentAssessmentVersion && (
                          <p className="mt-1 text-xs text-[var(--text-muted)]">v{candidate.currentAssessmentVersion}</p>
                        )}
                      </div>
                    ) : 'None'}
                  </td>
                  <td>
                    {candidate.currentAssessmentId ? (
                      <button
                        type="button"
                        className={secondary}
                        onClick={() => void openAssessmentById(candidate.currentAssessmentId!)}
                      >
                        Open evaluation
                      </button>
                    ) : (
                      <button
                        type="button"
                        className={button}
                        disabled={!canEvaluate || !candidate.eligibleForDraft || apiUnavailable}
                        onClick={() =>
                          setEditorState({
                            mode: 'create',
                            candidate,
                            detail: null,
                          })
                        }
                      >
                        Create draft
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </Table>
            {candidatePage && (
              <Pagination
                data={candidatePage}
                onPage={nextPage => setFilters(prev => ({ ...prev, page: nextPage }))}
              />
            )}
          </>
        )}
      </Loading>
    </div>
  )
}
