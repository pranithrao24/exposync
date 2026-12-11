import { CheckCircle2, Clock, Percent, UserCheck, UserX, Users } from 'lucide-react'
import { Status, panel } from '../../pages/admin/AdminComponents'
import type { SessionAttendanceSummary } from '../../types/attendance'

export default function AttendanceSummary({
  summary,
  available,
  showWindowStatus = false,
}: {
  summary: SessionAttendanceSummary | null
  available: boolean
  showWindowStatus?: boolean
}) {
  const formatCount = (value: number | null | undefined) =>
    available && value !== null && value !== undefined ? value.toLocaleString() : '—'

  const percentageText =
    available && summary?.attendancePercentage !== null && summary?.attendancePercentage !== undefined
      ? `${summary.attendancePercentage.toFixed(1)}%`
      : '—'

  const cards = [
    { label: 'Total registered participants', value: formatCount(summary?.totalRegistered), icon: Users },
    { label: 'Present participants', value: formatCount(summary?.presentCount), icon: UserCheck },
    { label: 'Absent participants', value: formatCount(summary?.absentCount), icon: UserX },
    { label: 'Pending check-ins', value: formatCount(summary?.pendingCheckIns), icon: Clock },
    { label: 'Completed attendance', value: formatCount(summary?.completedCount), icon: CheckCircle2 },
    { label: 'Attendance percentage', value: percentageText, icon: Percent },
  ]

  return (
    <section className="space-y-3">
      {available && showWindowStatus && summary?.windowStatus && (
        <div className={panel + ' flex flex-wrap items-center justify-between gap-2 px-4 py-3 text-sm'}>
          <span className="font-medium text-slate-700">Session attendance window</span>
          <Status value={summary.windowStatus} />
        </div>
      )}
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-6">
        {cards.map(card => (
          <div key={card.label} className={panel + ' p-4'}>
            <span className="inline-grid rounded-lg bg-teal-50 p-2 text-teal-800">
              <card.icon size={17} aria-hidden="true" />
            </span>
            <p className="mt-3 text-xs font-medium text-slate-600">{card.label}</p>
            <p className="mt-1 text-2xl font-bold tabular-nums text-slate-900">{card.value}</p>
          </div>
        ))}
      </div>
      {!available && (
        <p className="text-xs text-slate-600">
          Attendance counts and percentages will display once verified attendance records are returned by the backend.
        </p>
      )}
    </section>
  )
}
