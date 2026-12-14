import { useEffect, useState } from 'react'
import { Briefcase, ShieldAlert } from 'lucide-react'
import { SlideOverPanel } from '../ui/SlideOverPanel'
import {
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  field,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import { listPublishedOpportunities } from '../../services/opportunityService'
import { EXPOSURE_TYPES } from '../../types/opportunity'
import type {
  DeliveryMode,
  Opportunity,
  OpportunityDiscoveryFilters,
  OpportunityPage,
  OpportunitySession,
  PricingType,
  ServiceResult,
} from '../../types/opportunity'
import OpportunityCard from './OpportunityCard'
import OpportunityDetailView from './OpportunityDetailView'

const DELIVERY_MODES: DeliveryMode[] = ['ON_SITE', 'HYBRID', 'REMOTE']
const PRICING_TYPES: PricingType[] = ['FREE', 'PAID']
const AVAILABILITY_OPTIONS = ['AVAILABLE_ONLY', 'UPCOMING', 'ALL']

const DEFAULT_FILTERS: OpportunityDiscoveryFilters = {
  search: '',
  exposureType: '',
  location: '',
  deliveryMode: '',
  pricingType: '',
  startDate: '',
  endDate: '',
  availability: '',
  page: 0,
  size: 12,
}

function useDiscoveryDirectory(
  audience: 'student' | 'college',
  filters: OpportunityDiscoveryFilters,
) {
  const [data, setData] = useState<ServiceResult<OpportunityPage> | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listPublishedOpportunities(audience, filters)
      .then(response => {
        if (!active) return
        setData(response)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => {
      active = false
    }
  }, [audience, filters, retryCount])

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

export default function OpportunityCatalogPanel({
  audience,
  onRequestParticipation,
  onCreateCollegeBooking,
}: {
  audience: 'student' | 'college'
  onRequestParticipation?: (opportunity: Opportunity, session: OpportunitySession | null, sessions: OpportunitySession[]) => void
  onCreateCollegeBooking?: (opportunity: Opportunity, session: OpportunitySession | null, sessions: OpportunitySession[]) => void
}) {
  const [filters, setFilters] = useState<OpportunityDiscoveryFilters>(DEFAULT_FILTERS)
  const [selectedOpportunity, setSelectedOpportunity] = useState<Opportunity | null>(null)
  const directoryResult = useDiscoveryDirectory(audience, filters)

  const serviceResponse = directoryResult.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const opportunities = pageData?.items ?? []

  const dateRangeInvalid = Boolean(
    filters.startDate && filters.endDate && filters.endDate < filters.startDate,
  )
  const hasActiveFilters = Boolean(
    filters.search
    || filters.exposureType
    || filters.location
    || filters.deliveryMode
    || filters.pricingType
    || filters.startDate
    || filters.endDate
    || filters.availability,
  )

  return (
    <div className="space-y-5">
      <section className={panel + ' p-5'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="max-w-3xl">
            <h2 className="text-lg font-semibold text-[var(--text-primary)]">
              {audience === 'student'
                ? 'Discover verified industrial exposure opportunities'
                : 'Explore opportunities for college bookings and nominations'}
            </h2>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              {audience === 'student'
                ? 'Browse programs published by verified industries across all five exposure types and submit participation requests when enabled.'
                : 'Search verified industry programs, inspect session capacity and eligibility, and initiate college-managed bookings when enabled.'}
            </p>
          </div>
          <span className="inline-flex items-center gap-1.5 rounded-full bg-[var(--bg-surface-secondary)] px-3 py-1 text-xs font-semibold text-[var(--text-secondary)]">
            <Briefcase size={14} aria-hidden="true" />
            {audience === 'student' ? 'Student discovery' : 'College booking catalog'}
          </span>
        </div>

        <div className="mt-4 grid gap-2 sm:grid-cols-2 lg:grid-cols-5">
          {EXPOSURE_TYPES.map(item => (
            <button
              key={item.value}
              type="button"
              onClick={() =>
                setFilters(prev => ({
                  ...prev,
                  exposureType: prev.exposureType === item.value ? '' : item.value,
                  page: 0,
                }))
              }
              className={`rounded-lg border p-3 text-left text-xs transition-colors ${
                filters.exposureType === item.value
                  ? 'border-[var(--border-gold)] bg-[#B68B35]/15 text-[var(--text-primary)]'
                  : 'border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] text-[var(--text-secondary)] hover:border-[var(--border-gold)]'
              }`}
            >
              <p className="font-semibold">{item.label}</p>
              <p className="mt-1 text-[var(--text-muted)]">{item.description}</p>
            </button>
          ))}
        </div>
      </section>

      {serviceResponse?.status === 'unavailable' && (
        <div
          role="status"
          className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]"
        >
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>{serviceResponse.reason}</p>
        </div>
      )}

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        <SelectFilter
          label="Exposure type"
          value={filters.exposureType}
          options={EXPOSURE_TYPES.map(item => item.value)}
          onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
        />
        <label className="text-sm font-medium">
          Location
          <input
            type="text"
            maxLength={120}
            className={field + ' mt-1'}
            placeholder="City or facility"
            value={filters.location}
            onChange={event => setFilters(prev => ({ ...prev, location: event.target.value, page: 0 }))}
          />
        </label>
        <SelectFilter
          label="Delivery mode"
          value={filters.deliveryMode}
          options={DELIVERY_MODES}
          onChange={value => setFilters(prev => ({ ...prev, deliveryMode: value, page: 0 }))}
        />
        <SelectFilter
          label="Pricing"
          value={filters.pricingType}
          options={PRICING_TYPES}
          onChange={value => setFilters(prev => ({ ...prev, pricingType: value, page: 0 }))}
        />
        <label className="text-sm font-medium">
          From date
          <input
            type="date"
            className={field + ' mt-1'}
            value={filters.startDate}
            onChange={event => setFilters(prev => ({ ...prev, startDate: event.target.value, page: 0 }))}
          />
        </label>
        <label className="text-sm font-medium">
          To date
          <input
            type="date"
            className={field + ' mt-1'}
            value={filters.endDate}
            onChange={event => setFilters(prev => ({ ...prev, endDate: event.target.value, page: 0 }))}
          />
        </label>
        <SelectFilter
          label="Availability"
          value={filters.availability}
          options={AVAILABILITY_OPTIONS}
          onChange={value => setFilters(prev => ({ ...prev, availability: value, page: 0 }))}
        />
        {hasActiveFilters && (
          <button
            type="button"
            className={secondary}
            onClick={() => setFilters(DEFAULT_FILTERS)}
          >
            Reset filters
          </button>
        )}
      </Filters>

      {dateRangeInvalid && (
        <p role="alert" className="text-sm text-[var(--status-error-text)]">
          The end date must be on or after the start date.
        </p>
      )}

      <Loading result={directoryResult}>
        {opportunities.length > 0 ? (
          <>
            <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
              {opportunities.map(item => (
                <OpportunityCard
                  key={item.id}
                  opportunity={item}
                  audience={audience}
                  onSelect={setSelectedOpportunity}
                  onRequestParticipation={onRequestParticipation}
                  onCreateCollegeBooking={onCreateCollegeBooking}
                />
              ))}
            </div>
            {pageData && (
              <Pagination
                data={pageData}
                onPage={nextPage => setFilters(prev => ({ ...prev, page: nextPage }))}
              />
            )}
          </>
        ) : (
          <section className={panel + ' p-8 text-center'}>
            <h3 className="text-base font-semibold text-[var(--text-primary)]">
              {apiUnavailable ? 'Opportunity catalog unavailable' : 'No matching opportunities found'}
            </h3>
            <p className="mx-auto mt-2 max-w-xl text-sm text-[var(--text-muted)]">
              {apiUnavailable
                ? 'Published industrial opportunities will appear here once Developer 1 completes the Opportunity Discovery backend APIs. No placeholder or fabricated listings are shown.'
                : 'Try adjusting your keyword search, exposure type, location, dates or availability filters.'}
            </p>
            <div className="mt-5 flex flex-wrap justify-center gap-3">
              {hasActiveFilters && (
                <button
                  type="button"
                  className={secondary}
                  onClick={() => setFilters(DEFAULT_FILTERS)}
                >
                  Reset filters
                </button>
              )}
              <button
                type="button"
                className={secondary}
                disabled
              >
                {audience === 'student'
                  ? 'Request participation (pending API)'
                  : 'Create college booking (pending API)'}
              </button>
            </div>
          </section>
        )}
      </Loading>

      <SlideOverPanel
        open={selectedOpportunity !== null}
        title={selectedOpportunity?.title ?? 'Opportunity details'}
        subtitle={selectedOpportunity?.industryName ?? undefined}
        onClose={() => setSelectedOpportunity(null)}
      >
        {selectedOpportunity && (
          <OpportunityDetailView
            audience={audience}
            opportunity={selectedOpportunity}
            onBack={() => setSelectedOpportunity(null)}
            onRequestParticipation={onRequestParticipation}
            onCreateCollegeBooking={onCreateCollegeBooking}
          />
        )}
      </SlideOverPanel>
    </div>
  )
}
