import { BadgeCheck, Building2, CheckCircle2, Clock, FolderKanban, GraduationCap, ShieldAlert } from 'lucide-react'
import { Status, panel } from '../../pages/admin/AdminComponents'
import { humanize } from '../../pages/admin/adminData'
import { EXPOSURE_TYPES } from '../../types/opportunity'
import type { PassportStudentIdentity, PassportSummaryMetrics } from '../../types/passport'
import type { StudentOverview, StudentProfile } from '../../types/student'

function metricDisplay(value: number | null): string {
  return value === null ? '—' : String(value)
}

export default function PassportSummary({
  profile,
  overview,
  studentIdentity = null,
  summary,
  historyApiAvailable,
}: {
  profile: StudentProfile | null
  overview: StudentOverview | null
  studentIdentity?: PassportStudentIdentity | null
  summary: PassportSummaryMetrics
  historyApiAvailable: boolean
}) {
  const fullName = studentIdentity?.studentName ?? profile?.fullName ?? overview?.fullName ?? null
  const collegeName = studentIdentity?.collegeName ?? profile?.collegeName ?? overview?.collegeName ?? null
  const departmentName = studentIdentity?.departmentName ?? profile?.departmentName ?? overview?.departmentName ?? null
  const rollNumber = studentIdentity?.rollNumber ?? profile?.rollNumber ?? overview?.rollNumber ?? null
  const verificationStatus = profile?.verificationStatus ?? overview?.verificationStatus ?? (studentIdentity ? 'VERIFIED' : null)
  const email = studentIdentity?.studentEmail ?? profile?.email ?? overview?.email ?? null

  return (
    <div className="space-y-6">
      <section className="expo-bg-midnight relative overflow-hidden rounded-2xl border border-[#B68B35]/60 p-6 text-[#FAF7F0] shadow-[var(--shadow-gold)]">
        <div aria-hidden="true" className="expo-bg-aurora pointer-events-none absolute inset-0" />
        <div aria-hidden="true" className="expo-pattern-grid pointer-events-none absolute inset-0 opacity-30" />
        <div className="relative z-10 flex flex-wrap items-start justify-between gap-4">
          <div className="space-y-2">
            <div className="inline-flex items-center gap-2 text-xs font-bold tracking-[0.14em] text-[#E8C779] uppercase">
              <BadgeCheck size={16} aria-hidden="true" />
              Consolidated Student Exposure Portfolio
            </div>
            <h2 className="text-xl font-bold text-[#FAF7F0] sm:text-2xl">
              {fullName ?? 'Student Exposure Passport'}
            </h2>
            <div className="flex flex-wrap items-center gap-x-5 gap-y-1 text-sm text-[#D4C5AA]">
              <span className="inline-flex items-center gap-1.5">
                <GraduationCap size={15} className="text-[#E8C779]" aria-hidden="true" />
                {collegeName ?? 'College profile unavailable'}
                {departmentName ? ` · ${departmentName}` : ''}
              </span>
              {rollNumber && (
                <span>Roll No: <strong className="font-mono text-[#FAF7F0]">{rollNumber}</strong></span>
              )}
              {email && <span>{email}</span>}
            </div>
          </div>
          {verificationStatus ? (
            <div className="text-right">
              <span className="mb-1 block text-xs font-medium text-[#D4C5AA]">Student verification</span>
              <Status value={verificationStatus} />
            </div>
          ) : (
            <span className="rounded-full border border-[#55462B] bg-[#171717] px-3 py-1 text-xs font-semibold text-[#D4C5AA]">
              Verification status: —
            </span>
          )}
        </div>

        <dl className="relative z-10 mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-6">
          <div className="rounded-xl border border-[#55462B] bg-[#171717]/90 p-4">
            <dt className="text-xs font-medium text-[#B9AD98]">Completed exposures</dt>
            <dd className="expo-metric-value mt-1 text-2xl font-bold text-[#E8C779]">
              {metricDisplay(summary.totalCompletedExposures)}
            </dd>
          </div>
          <div className="rounded-xl border border-[#55462B] bg-[#171717]/90 p-4">
            <dt className="flex items-center gap-1.5 text-xs font-medium text-[#B9AD98]">
              <Building2 size={13} aria-hidden="true" className="text-[#E8C779]" />
              Industries engaged
            </dt>
            <dd className="expo-metric-value mt-1 text-2xl font-bold text-[#FAF7F0]">
              {metricDisplay(summary.industriesEngaged)}
            </dd>
          </div>
          <div className="rounded-xl border border-[#55462B] bg-[#171717]/90 p-4">
            <dt className="flex items-center gap-1.5 text-xs font-medium text-[#B9AD98]">
              <Clock size={13} aria-hidden="true" className="text-[#E8C779]" />
              Verified exposure hours
            </dt>
            <dd className="expo-metric-value mt-1 text-2xl font-bold text-[#FAF7F0]">
              {metricDisplay(summary.verifiedExposureHours)}
            </dd>
            {summary.scheduledExposureHours != null && (
              <dd className="mt-0.5 text-xs text-[#B9AD98]">
                Scheduled: {summary.scheduledExposureHours}h
              </dd>
            )}
          </div>
          <div className="rounded-xl border border-[#55462B] bg-[#171717]/90 p-4">
            <dt className="text-xs font-medium text-[#B9AD98]">Certificates earned</dt>
            <dd className="expo-metric-value mt-1 text-2xl font-bold text-[#E8C779]">
              {metricDisplay(summary.certificatesEarned)}
            </dd>
          </div>
          <div className="rounded-xl border border-[#55462B] bg-[#171717]/90 p-4">
            <dt className="flex items-center gap-1.5 text-xs font-medium text-[#B9AD98]">
              <FolderKanban size={13} aria-hidden="true" className="text-[#E8C779]" />
              Projects completed
            </dt>
            <dd className="expo-metric-value mt-1 text-2xl font-bold text-[#FAF7F0]">
              {metricDisplay(summary.projectsCompleted)}
            </dd>
          </div>
          <div className="rounded-xl border border-[#55462B] bg-[#171717]/90 p-4">
            <dt className="text-xs font-medium text-[#B9AD98]">Verified skills</dt>
            <dd className="expo-metric-value mt-1 text-2xl font-bold text-[#FAF7F0]">
              {metricDisplay(summary.verifiedSkillsCount)}
            </dd>
          </div>
        </dl>

        {!historyApiAvailable && (
          <div className="relative z-10 mt-4 flex items-start gap-2 rounded-lg border border-amber-500/40 bg-amber-500/15 p-3 text-xs text-amber-200">
            <ShieldAlert size={15} className="mt-0.5 shrink-0 text-amber-300" aria-hidden="true" />
            <p>
              Verified exposure hours, engaged industries, project completions and skills cannot be computed from scheduled session durations alone and remain shown as <span className="font-mono font-semibold">—</span> until verified passport records are available.
            </p>
          </div>
        )}
      </section>

      <section className={panel + ' p-6'}>
        <h3 className="text-base font-semibold text-[var(--text-primary)]">Exposure category coverage</h3>
        <p className="mt-1 text-sm text-[var(--text-muted)]">
          Coverage updates automatically from verified exposure completions across all five ExpoSync categories.
        </p>
        <div className="mt-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
          {EXPOSURE_TYPES.map(item => {
            const covered = summary.exposureTypesCovered.includes(item.value)
            return (
              <div
                key={item.value}
                className={`rounded-xl border p-3 text-sm ${
                  covered
                    ? 'border-emerald-500/40 bg-[var(--status-success-bg)] text-[var(--status-success-text)]'
                    : 'border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] text-[var(--text-secondary)]'
                }`}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="font-semibold">{item.label}</span>
                  {covered && <CheckCircle2 size={15} className="shrink-0 text-emerald-600 dark:text-emerald-400" aria-hidden="true" />}
                </div>
                <p className="mt-1 text-xs opacity-85">
                  {covered ? 'Verified exposure recorded' : historyApiAvailable ? 'No verified record yet' : humanize('PENDING_API')}
                </p>
              </div>
            )
          })}
        </div>
      </section>
    </div>
  )
}
