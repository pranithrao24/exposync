import { Building2, Calendar, MapPin, QrCode, ShieldCheck, Users } from 'lucide-react'
import { Status, Table, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import { isBookingEligibleForAttendance } from '../../types/attendance'
import type { Booking } from '../../types/booking'
import { exposureTypeLabel } from '../../types/opportunity'

export default function BookingConfirmationView({
  booking,
  onOpenAttendance,
  onOpenAssessments,
}: {
  booking: Booking
  onOpenAttendance?: (booking: Booking) => void
  onOpenAssessments?: (booking: Booking) => void
}) {
  const totalDisplay = booking.pricingType === 'FREE'
    ? 'Free'
    : `${booking.currency} ${booking.totalAmount.toLocaleString()}`

  const attendanceAccess = isBookingEligibleForAttendance(
    booking.bookingStatus,
    booking.paymentStatus,
    booking.pricingType,
    { allowCompletedRead: booking.bookingStatus === 'COMPLETED' },
  )

  return (
    <div className="space-y-6">
      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                {exposureTypeLabel(booking.exposureType)}
              </span>
              <Status value={booking.bookingStatus} />
              <Status value={booking.paymentStatus} />
            </div>
            <p className="mt-3 text-xs font-semibold uppercase tracking-wide text-[var(--text-muted)]">
              Booking reference: {booking.bookingReference}
            </p>
            <h3 className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{booking.opportunityTitle}</h3>
            <p className="mt-1 flex items-center gap-1.5 text-sm font-medium text-[var(--text-secondary)]">
              <Building2 size={16} className="text-[var(--text-muted)]" aria-hidden="true" />
              <span>{booking.industryName ?? `Industry #${booking.industryId}`}</span>
            </p>
          </div>

          <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-4 py-3 text-sm">
            <p className="text-xs font-medium text-[var(--text-muted)]">Total amount</p>
            <p className="mt-1 text-lg font-bold text-[var(--text-primary)]">{totalDisplay}</p>
            {booking.pricingType === 'PAID' && (
              <p className="mt-0.5 text-xs text-[var(--text-muted)]">
                {booking.participantCount} × {booking.currency} {booking.perParticipantFee.toLocaleString()}
              </p>
            )}
          </div>
        </div>

        <dl className="mt-5 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <dt className="flex items-center gap-1 text-[var(--text-muted)]">
              <Calendar size={14} aria-hidden="true" /> Scheduled date & time
            </dt>
            <dd className="mt-1 font-medium">
              {booking.sessionStartAt
                ? `${dateTime(booking.sessionStartAt)}${booking.sessionEndAt ? ` – ${dateTime(booking.sessionEndAt)}` : ''}`
                : 'Schedule pending'}
            </dd>
          </div>
          <div>
            <dt className="flex items-center gap-1 text-[var(--text-muted)]">
              <MapPin size={14} aria-hidden="true" /> Location
            </dt>
            <dd className="mt-1 font-medium">{booking.location?.trim() || 'Specified on session'}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">College & department</dt>
            <dd className="mt-1 font-medium">
              {booking.collegeName ?? `College #${booking.collegeId}`}
              {booking.departmentName ? ` · ${booking.departmentName}` : ''}
            </dd>
          </div>
          <div>
            <dt className="flex items-center gap-1 text-[var(--text-muted)]">
              <Users size={14} aria-hidden="true" /> Participants
            </dt>
            <dd className="mt-1 font-medium">{booking.participantCount.toLocaleString()} allocated</dd>
          </div>
        </dl>

        {booking.additionalRequirements && (
          <div className="mt-4 border-t border-[var(--border-subtle)] pt-4 text-sm">
            <h4 className="font-semibold text-[var(--text-primary)]">Additional requirements</h4>
            <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{booking.additionalRequirements}</p>
          </div>
        )}

        {booking.decisionReason && (
          <div className="mt-4 border-t border-[var(--border-subtle)] pt-4 text-sm">
            <h4 className="font-semibold text-[var(--text-primary)]">Latest decision remarks</h4>
            <p className="mt-1 whitespace-pre-line text-[var(--text-secondary)]">{booking.decisionReason}</p>
            {booking.decisionAt && (
              <p className="mt-1 text-xs text-[var(--text-muted)]">Recorded: {dateTime(booking.decisionAt)}</p>
            )}
          </div>
        )}
      </section>

      {booking.statusHistory && booking.statusHistory.length > 0 && (
        <section className="space-y-3">
          <h4 className="text-base font-semibold">Booking status history</h4>
          <Table headers={['To status', 'From status', 'Actor', 'Reason', 'Timestamp']} empty="">
            {booking.statusHistory.map(entry => (
              <tr key={entry.id}>
                <td><Status value={entry.toStatus} /></td>
                <td>{entry.fromStatus ? <Status value={entry.fromStatus} /> : '—'}</td>
                <td>{entry.actorName}</td>
                <td>{entry.reason ?? '—'}</td>
                <td className="whitespace-nowrap">{dateTime(entry.occurredAt)}</td>
              </tr>
            ))}
          </Table>
        </section>
      )}

      <div className="grid gap-6 lg:grid-cols-2">
        <section className={panel + ' p-6'}>
          <h4 className="flex items-center gap-2 text-base font-semibold">
            <Users size={17} className="text-[var(--accent-primary)]" aria-hidden="true" />
            Eligibility requirements
          </h4>
          <p className="mt-2 whitespace-pre-line text-sm text-[var(--text-secondary)]">
            {booking.eligibilityCriteria?.trim() || 'No specific eligibility restrictions recorded.'}
          </p>
        </section>

        <section className={panel + ' p-6'}>
          <h4 className="flex items-center gap-2 text-base font-semibold">
            <ShieldCheck size={17} className="text-[var(--accent-primary)]" aria-hidden="true" />
            Safety instructions
          </h4>
          <p className="mt-2 whitespace-pre-line text-sm text-[var(--text-secondary)]">
            {booking.safetyNotes?.trim() || 'Follow standard host industry workplace safety instructions and PPE rules.'}
          </p>
        </section>
      </div>

      <section className="space-y-3">
        <h4 className="text-base font-semibold">Participant roster</h4>
        <Table
          headers={['Participant', 'Email', 'Roll number', 'Department']}
          empty="No individual participant roster records were returned with this booking."
        >
          {!!booking.participants.length && booking.participants.map(participant => (
            <tr key={participant.userId}>
              <td className="font-medium">{participant.name}</td>
              <td className="break-all">{participant.email}</td>
              <td>{participant.rollNumber ?? '—'}</td>
              <td>{participant.departmentName ?? '—'}</td>
            </tr>
          ))}
        </Table>
      </section>

      <section className={panel + ' flex flex-wrap items-center justify-between gap-4 p-5 text-sm text-[var(--text-secondary)]'}>
        <div className="flex items-start gap-3">
          <QrCode size={18} className="mt-0.5 shrink-0 text-[var(--text-muted)]" aria-hidden="true" />
          <div>
            <p className="font-semibold text-[var(--text-primary)]">Attendance & QR verification</p>
            <p className="mt-1">
              {booking.bookingStatus === 'COMPLETED'
                ? 'This booking is completed. Attendance history and timestamps remain available for review.'
                : attendanceAccess.eligible
                  ? 'Attendance QR verification and check-in controls are enabled when the host session window opens.'
                  : attendanceAccess.reason}
            </p>
          </div>
        </div>
        <div className="flex flex-wrap gap-2">
          {onOpenAttendance && attendanceAccess.eligible && booking.sessionId && (
            <button type="button" className={secondary} onClick={() => onOpenAttendance(booking)}>
              {booking.bookingStatus === 'COMPLETED' ? 'View attendance history' : 'Open attendance'}
            </button>
          )}
          {onOpenAssessments && ['CONFIRMED', 'COMPLETED'].includes(booking.bookingStatus) && (
            <button type="button" className={secondary} onClick={() => onOpenAssessments(booking)}>
              Open assessments
            </button>
          )}
        </div>
      </section>
    </div>
  )
}
