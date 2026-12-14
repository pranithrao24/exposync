import { useEffect, useRef, useState } from 'react'
import { ArrowLeft, Award, CheckCircle2, ShieldAlert, Sparkles } from 'lucide-react'
import {
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  button,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  getStudentAssessment,
  listStudentAssessments,
  listStudentVerifiedSkills,
} from '../../services/assessmentService'
import { formatApiError } from '../../services/serviceHelpers'
import type {
  AssessmentFilterParams,
  AssessmentPage,
  AssessmentServiceResult,
  StudentAssessmentResult,
  StudentVerifiedSkill,
} from '../../types/assessment'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'

type StudentTab = 'assessments' | 'skills'

const DEFAULT_FILTERS: Pick<AssessmentFilterParams, 'search' | 'exposureType' | 'page' | 'size'> = {
  search: '',
  exposureType: '',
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

function useStudentAssessmentsData(
  filters: Pick<AssessmentFilterParams, 'search' | 'exposureType' | 'page' | 'size'>,
  revision: number,
) {
  const [data, setData] = useState<{
    assessments: AssessmentServiceResult<AssessmentPage<StudentAssessmentResult>>
    skills: AssessmentServiceResult<StudentVerifiedSkill[]>
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listStudentAssessments(filters),
      listStudentVerifiedSkills(),
    ])
      .then(([assessments, skills]) => {
        if (!active) return
        setData({ assessments, skills })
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
  onBack,
}: {
  assessment: StudentAssessmentResult
  onBack: () => void
}) {
  const [detail, setDetail] = useState<StudentAssessmentResult>(assessment)
  const [detailWarning, setDetailWarning] = useState('')
  const mountedRef = useRef(true)

  useEffect(() => {
    mountedRef.current = true
    let active = true
    getStudentAssessment(assessment.id)
      .then(fresh => {
        if (!active || !mountedRef.current) return
        setDetail(fresh)
        setDetailWarning('')
      })
      .catch(failure => {
        if (!active || !mountedRef.current) return
        setDetailWarning(formatApiError(failure, 'Showing cached published assessment details.'))
      })
    return () => {
      active = false
      mountedRef.current = false
    }
  }, [assessment.id])

  return (
    <div className="space-y-6">
      <button type="button" className={secondary} onClick={onBack}>
        <ArrowLeft size={16} aria-hidden="true" />
        Back to published assessments
      </button>

      {detailWarning && <PendingNotice message={detailWarning} />}

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                {exposureTypeLabel(detail.exposureType)}
              </span>
              <Status value={detail.status} />
              <Status value={detail.attendanceStatus} />
              <span className="rounded-full bg-[var(--bg-surface-secondary)] px-2.5 py-0.5 text-xs font-medium text-[var(--text-secondary)]">
                Version {detail.version}
              </span>
            </div>
            <h3 className="mt-3 text-xl font-bold">{detail.opportunityTitle}</h3>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              {detail.industryName ?? `Industry #${detail.industryId}`} · Ref {detail.bookingReference}
              {detail.sessionTitle ? ` · ${detail.sessionTitle}` : ''}
            </p>
          </div>

          <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-4 py-3 text-sm">
            <p className="text-xs text-[var(--text-muted)]">Published score & grade</p>
            <p className="mt-1 text-lg font-bold text-[var(--text-primary)]">
              {detail.totalScore !== null
                ? `${detail.totalScore}/${detail.maxTotalScore}`
                : '—'}
              {detail.overallPercentage !== null ? ` (${detail.overallPercentage.toFixed(1)}%)` : ''}
            </p>
            {detail.grade && (
              <p className="text-xs font-semibold text-[var(--accent-primary)]">{humanize(detail.grade)}</p>
            )}
          </div>
        </div>

        <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <dt className="text-[var(--text-muted)]">Evaluator</dt>
            <dd className="mt-1 font-medium">{detail.evaluatorName}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Overall score (1–5)</dt>
            <dd className="mt-1 font-medium">
              {detail.overallScore !== null ? `${detail.overallScore.toFixed(2)} / 5.00` : '—'}
            </dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Finalized at</dt>
            <dd className="mt-1 font-medium">
              {detail.finalizedAt ? dateTime(detail.finalizedAt) : '—'}
            </dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Credential readiness</dt>
            <dd className="mt-1 flex items-center gap-1.5 font-medium">
              <CheckCircle2
                size={15}
                className={detail.eligibleForCredentialEvidence ? 'text-emerald-700' : 'text-[var(--text-muted)]'}
                aria-hidden="true"
              />
              <span>
                {detail.eligibleForCredentialEvidence
                  ? 'Verified credential evidence'
                  : 'Pending verified attendance'}
              </span>
            </dd>
          </div>
        </dl>

        {detail.mentorFeedback && (
          <div className="mt-5 border-t border-[var(--border-subtle)] pt-4 text-sm">
            <h4 className="font-semibold text-[var(--text-primary)]">Mentor feedback</h4>
            <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{detail.mentorFeedback}</p>
          </div>
        )}

        {detail.improvementRecommendations && (
          <div className="mt-4 border-t border-[var(--border-subtle)] pt-4 text-sm">
            <h4 className="font-semibold text-[var(--text-primary)]">Improvement recommendations</h4>
            <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{detail.improvementRecommendations}</p>
          </div>
        )}
      </section>

      <section className="space-y-3">
        <h4 className="text-base font-semibold">Evaluation criteria breakdown</h4>
        <Table
          headers={['Criterion', 'Score', 'Comments']}
          empty="No criterion scores returned."
        >
          {!!detail.criterionScores.length && detail.criterionScores.map(item => (
            <tr key={item.criterionCode}>
              <td className="font-medium">{item.criterionLabel}</td>
              <td className="font-semibold tabular-nums">{item.score} / {item.maxScore}</td>
              <td>{item.comment ?? '—'}</td>
            </tr>
          ))}
        </Table>
      </section>

      <section className="space-y-3">
        <h4 className="text-base font-semibold">Verified skill outcomes</h4>
        <Table
          headers={['Skill', 'Category', 'Rating', 'Comments']}
          empty="No skill ratings recorded on this assessment."
        >
          {!!detail.skillRatings.length && detail.skillRatings.map(skill => (
            <tr key={skill.id}>
              <td>
                <p className="font-medium">{skill.skillName}</p>
                <p className="font-mono text-xs text-[var(--text-muted)]">{skill.skillCode}</p>
              </td>
              <td>{skill.category ?? 'General'}</td>
              <td className="font-semibold tabular-nums">{skill.rating} / 5</td>
              <td>{skill.comment ?? '—'}</td>
            </tr>
          ))}
        </Table>
      </section>
    </div>
  )
}

export default function StudentAssessmentPanel() {
  const [tab, setTab] = useState<StudentTab>('assessments')
  const [filters, setFilters] = useState(DEFAULT_FILTERS)
  const [revision] = useState(0)
  const [selected, setSelected] = useState<StudentAssessmentResult | null>(null)

  const state = useStudentAssessmentsData(filters, revision)
  const assessmentService = state.data?.assessments
  const skillService = state.data?.skills
  const apiUnavailable = assessmentService?.status === 'unavailable'
  const pageData = assessmentService?.status === 'available' ? assessmentService.data : null
  const assessments = pageData?.items ?? []
  const skills = skillService?.status === 'available' ? skillService.data : []

  if (selected) {
    return (
      <StudentAssessmentDetail
        assessment={selected}
        onBack={() => setSelected(null)}
      />
    )
  }

  return (
    <div className="space-y-6">
      <section className={panel + ' flex items-start gap-3 p-4 text-sm text-[var(--text-secondary)]'}>
        <Award size={18} className="mt-0.5 shrink-0 text-[var(--accent-primary)]" aria-hidden="true" />
        <p>
          Finalized assessment scores, mentor feedback, and verified skills appear here only after college review and official industry publication (<span className="font-mono">PUBLISHED</span>). Draft evaluations and internal notes are hidden.
        </p>
      </section>

      <div className="flex flex-wrap gap-2 border-b border-[var(--border-subtle)] pb-4" role="tablist" aria-label="Student assessment sections">
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'assessments'}
          className={tab === 'assessments' ? button : secondary}
          onClick={() => setTab('assessments')}
        >
          <Award size={16} aria-hidden="true" />
          Published Assessments
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'skills'}
          className={tab === 'skills' ? button : secondary}
          onClick={() => setTab('skills')}
        >
          <Sparkles size={16} aria-hidden="true" />
          Verified Skills ({skills.length})
        </button>
      </div>

      {assessmentService?.status === 'unavailable' && <PendingNotice message={assessmentService.reason} />}

      {tab === 'skills' ? (
        <Loading result={state}>
          <Table
            headers={['Skill', 'Category', 'Rating', 'Opportunity & industry', 'Exposure type', 'Verified at']}
            empty={
              apiUnavailable
                ? 'Verified skills are unavailable on this backend.'
                : 'No verified skills have been published from completed exposures yet.'
            }
          >
            {!!skills.length && skills.map(skill => (
              <tr key={`${skill.assessmentId}-${skill.skillId}`} className="hover:bg-[var(--bg-surface-secondary)]">
                <td>
                  <p className="font-semibold text-[var(--text-primary)]">{skill.skillName}</p>
                  <p className="font-mono text-xs text-[var(--text-muted)]">{skill.skillCode}</p>
                </td>
                <td>{skill.category ?? 'General'}</td>
                <td className="font-semibold tabular-nums">{skill.rating} / 5</td>
                <td>
                  <p className="font-medium">{skill.opportunityTitle}</p>
                  <p className="text-xs text-[var(--text-muted)]">{skill.industryName ?? 'Industry host'}</p>
                </td>
                <td>{exposureTypeLabel(skill.exposureType)}</td>
                <td className="whitespace-nowrap">{skill.verifiedAt ? dateTime(skill.verifiedAt) : '—'}</td>
              </tr>
            ))}
          </Table>
        </Loading>
      ) : (
        <>
          <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
            <SelectFilter
              label="Exposure type"
              value={filters.exposureType}
              options={EXPOSURE_TYPES.map(item => item.value)}
              onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
            />
            {(filters.search || filters.exposureType) && (
              <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
                Reset filters
              </button>
            )}
          </Filters>

          <Loading result={state}>
            <Table
              headers={[
                'Opportunity',
                'Exposure type',
                'Booking ref',
                'Score & grade',
                'Status',
                'Finalized',
                'Actions',
              ]}
              empty={
                apiUnavailable
                  ? 'Published student assessments are unavailable on the current backend.'
                  : 'No published assessments are available for your account yet.'
              }
            >
              {!!assessments.length && assessments.map(item => (
                <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
                  <td className="min-w-44">
                    <p className="font-semibold text-[var(--text-primary)]">{item.opportunityTitle}</p>
                    <p className="text-xs text-[var(--text-muted)]">{item.industryName ?? `Industry #${item.industryId}`}</p>
                  </td>
                  <td>{exposureTypeLabel(item.exposureType)}</td>
                  <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
                  <td>
                    <p className="font-semibold tabular-nums">
                      {item.totalScore !== null ? `${item.totalScore}/${item.maxTotalScore}` : '—'}
                      {item.overallPercentage !== null ? ` (${item.overallPercentage.toFixed(1)}%)` : ''}
                    </p>
                    {item.grade && <p className="text-xs text-[var(--text-muted)]">{humanize(item.grade)}</p>}
                  </td>
                  <td><Status value={item.status} /></td>
                  <td className="whitespace-nowrap">{item.finalizedAt ? dateTime(item.finalizedAt) : '—'}</td>
                  <td>
                    <button type="button" className={secondary} onClick={() => setSelected(item)}>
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
          </Loading>
        </>
      )}
    </div>
  )
}
