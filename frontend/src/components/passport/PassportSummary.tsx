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
      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="space-y-2">
            <div className="inline-flex items-center gap-2 text-xs font-semibold tracking-wider text-teal-700 uppercase">
              <BadgeCheck size={16} aria-hidden="true" />
              Consolidated Student Exposure Portfolio
            </div>
            <h2 className="text-xl font-bold text-slate-900">
              {fullName ?? 'Student Exposure Passport'}
            </h2>
            <div className="flex flex-wrap items-center gap-x-5 gap-y-1 text-sm text-slate-600">
              <span className="inline-flex items-center gap-1.5">
                <GraduationCap size={15} className="text-slate-500" aria-hidden="true" />
                {collegeName ?? 'College profile unavailable'}
                {departmentName ? ` · ${departmentName}` : ''}
              </span>
              {rollNumber && (
                <span>Roll No: <strong className="font-mono text-slate-900">{rollNumber}</strong></span>
              )}
              {email && <span>{email}</span>}
            </div>
          </div>
          {verificationStatus ? (
            <div className="text-right">
              <span className="mb-1 block text-xs font-medium text-slate-500">Student verification</span>
              <Status value={verificationStatus} />
            </div>
          ) : (
            <span className="rounded-full bg-slate-100 px-3 py-1 text-xs font-semibold text-slate-700">
              Verification status: —
            </span>
          )}
        </div>

        <dl className="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-6">
          <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
            <dt className="text-xs font-medium text-slate-500">Completed exposures</dt>
            <dd className="mt-1 text-2xl font-bold text-slate-900">
              {metricDisplay(summary.totalCompletedExposures)}
            </dd>
          </div>
          <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
            <dt className="flex items-center gap-1.5 text-xs font-medium text-slate-500">
              <Building2 size={13} aria-hidden="true" />
              Industries engaged
            </dt>
            <dd className="mt-1 text-2xl font-bold text-slate-900">
              {metricDisplay(summary.industriesEngaged)}
            </dd>
          </div>
          <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
            <dt className="flex items-center gap-1.5 text-xs font-medium text-slate-500">
              <Clock size={13} aria-hidden="true" />
              Verified exposure hours
            </dt>
            <dd className="mt-1 text-2xl font-bold text-slate-900">
              {metricDisplay(summary.verifiedExposureHours)}
            </dd>
            {summary.scheduledExposureHours != null && (
              <dd className="mt-0.5 text-xs text-slate-500">
                Scheduled: {summary.scheduledExposureHours}h
              </dd>
            )}
          </div>
          <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
            <dt className="text-xs font-medium text-slate-500">Certificates earned</dt>
            <dd className="mt-1 text-2xl font-bold text-slate-900">
              {metricDisplay(summary.certificatesEarned)}
            </dd>
          </div>
          <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
            <dt className="flex items-center gap-1.5 text-xs font-medium text-slate-500">
              <FolderKanban size={13} aria-hidden="true" />
              Projects completed
            </dt>
            <dd className="mt-1 text-2xl font-bold text-slate-900">
              {metricDisplay(summary.projectsCompleted)}
            </dd>
          </div>
          <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
            <dt className="text-xs font-medium text-slate-500">Verified skills</dt>
            <dd className="mt-1 text-2xl font-bold text-slate-900">
              {metricDisplay(summary.verifiedSkillsCount)}
            </dd>
          </div>
        </dl>

        {!historyApiAvailable && (
          <div className="mt-4 flex items-start gap-2 rounded-lg border border-amber-200 bg-amber-50 p-3 text-xs text-amber-950">
            <ShieldAlert size={15} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
            <p>
              Verified exposure hours, engaged industries, project completions and skills cannot be computed from scheduled session durations alone and remain shown as <span className="font-mono font-semibold">—</span> until Developer 1 connects the passport ledger API.
            </p>
          </div>
        )}
      </section>

      <section className={panel + ' p-6'}>
        <h3 className="text-base font-semibold text-slate-900">Exposure category coverage</h3>
        <p className="mt-1 text-sm text-slate-600">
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
                    ? 'border-emerald-200 bg-emerald-50 text-emerald-950'
                    : 'border-slate-200 bg-slate-50 text-slate-700'
                }`}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="font-semibold">{item.label}</span>
                  {covered && <CheckCircle2 size={15} className="shrink-0 text-emerald-700" aria-hidden="true" />}
                </div>
                <p className="mt-1 text-xs opacity-80">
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
