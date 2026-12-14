import { Building2, Calendar, MapPin, Tag } from 'lucide-react'
import { Status, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime, humanize } from '../../pages/admin/adminData'
import { exposureTypeLabel } from '../../types/opportunity'
import type { Opportunity, OpportunitySession } from '../../types/opportunity'

export default function OpportunityCard({
  opportunity,
  audience,
  onSelect,
  onRequestParticipation,
  onCreateCollegeBooking,
}: {
  opportunity: Opportunity
  audience: 'student' | 'college'
  onSelect: (opportunity: Opportunity) => void
  onRequestParticipation?: (opportunity: Opportunity, session: OpportunitySession | null, sessions: OpportunitySession[]) => void
  onCreateCollegeBooking?: (opportunity: Opportunity, session: OpportunitySession | null, sessions: OpportunitySession[]) => void
}) {
  const sessionCount = opportunity.availableSessionsCount ?? opportunity.sessionCount
  const sessionText = sessionCount > 0
    ? `${sessionCount} ${sessionCount === 1 ? 'session' : 'sessions'} available`
    : 'No open sessions'

  return (
    <article className={panel + ' flex h-full flex-col justify-between p-5 transition-colors hover:border-teal-500'}>
      <div>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
            {exposureTypeLabel(opportunity.exposureType)}
          </span>
          <Status value={opportunity.status} />
        </div>

        <h3 className="mt-3 text-lg font-semibold text-[var(--text-primary)]">{opportunity.title}</h3>
        <p className="mt-1 flex items-center gap-1.5 text-sm font-medium text-[var(--text-secondary)]">
          <Building2 size={15} className="shrink-0 text-[var(--text-muted)]" aria-hidden="true" />
          <span>{opportunity.industryName?.trim() || `Industry #${opportunity.industryId}`}</span>
        </p>

        <p className="mt-3 line-clamp-3 text-sm leading-relaxed text-[var(--text-muted)]">{opportunity.description}</p>

        <dl className="mt-4 grid gap-2 text-xs text-[var(--text-muted)] sm:grid-cols-2">
          <div className="flex items-center gap-1.5">
            <MapPin size={14} className="shrink-0 text-[var(--text-muted)]" aria-hidden="true" />
            <span className="truncate">
              {opportunity.location?.trim()
                || (opportunity.deliveryMode === 'REMOTE' ? 'Remote' : 'Location unspecified')}
            </span>
          </div>
          <div className="flex items-center gap-1.5">
            <Tag size={14} className="shrink-0 text-[var(--text-muted)]" aria-hidden="true" />
            <span>
              {humanize(opportunity.deliveryMode)} ·{' '}
              {opportunity.pricingType === 'FREE' ? 'Free' : `${opportunity.currency} ${opportunity.basePrice}`}
            </span>
          </div>
          <div className="flex items-center gap-1.5 sm:col-span-2">
            <Calendar size={14} className="shrink-0 text-[var(--text-muted)]" aria-hidden="true" />
            <span>
              {sessionText}
              {opportunity.nextSessionStartAt ? ` · Next: ${dateTime(opportunity.nextSessionStartAt)}` : ''}
            </span>
          </div>
        </dl>
      </div>

      <div className="mt-5 flex flex-wrap items-center gap-2 border-t border-[var(--border-subtle)] pt-4">
        <button
          type="button"
          className={secondary + ' flex-1'}
          onClick={() => onSelect(opportunity)}
        >
          View details
        </button>
        <button
          type="button"
          className={secondary}
          disabled={
            audience === 'student'
              ? !onRequestParticipation
              : !onCreateCollegeBooking
          }
          onClick={() => {
            if (audience === 'student' && onRequestParticipation) {
              onRequestParticipation(opportunity, null, [])
            } else if (audience === 'college' && onCreateCollegeBooking) {
              onCreateCollegeBooking(opportunity, null, [])
            }
          }}
          title={
            audience === 'student'
              ? 'Open participation request form for this opportunity.'
              : 'Open college booking form for this opportunity.'
          }
        >
          {audience === 'student' ? 'Request participation' : 'Create booking'}
        </button>
      </div>
    </article>
  )
}
