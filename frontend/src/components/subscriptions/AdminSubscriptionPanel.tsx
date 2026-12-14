import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowLeft, CreditCard, Plus, RefreshCw, ShieldAlert, ShieldCheck } from 'lucide-react'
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
  administerOrganizationSubscription,
  createAdminSubscriptionPlan,
  getAdminSubscriptionDetail,
  getAdminSubscriptionsSummary,
  listAdminSubscriptionPlans,
  listAdminSubscriptions,
  setAdminSubscriptionPlanStatus,
  updateAdminSubscriptionPlan,
} from '../../services/subscriptionService'
import { formatApiError } from '../../services/serviceHelpers'
import {
  BILLING_INTERVALS,
  DEFAULT_PLAN_FORM,
  PLAN_AUDIENCES,
  SUBSCRIPTION_STATUSES,
  formatSubscriptionQuota,
  validatePlanForm,
} from '../../types/subscription'
import type {
  AdminSubscriptionAction,
  BillingInterval,
  OrganizationSubscription,
  PlanAudience,
  SubscriptionAdminDetail,
  SubscriptionAdminFilterParams,
  SubscriptionAdminSummary,
  SubscriptionPage,
  SubscriptionPlan,
  SubscriptionPlanFormValues,
  SubscriptionServiceResult,
} from '../../types/subscription'

type AdminSubTab = 'subscriptions' | 'plans'

const DEFAULT_FILTERS: SubscriptionAdminFilterParams = {
  search: '',
  organizationKind: '',
  status: '',
  planCode: '',
  page: 0,
  size: 10,
}

function useAdminSubscriptionWorkspace(
  filters: SubscriptionAdminFilterParams,
  audienceFilter: PlanAudience | '',
  revision: number,
) {
  const [data, setData] = useState<{
    subscriptions: SubscriptionServiceResult<SubscriptionPage<OrganizationSubscription>>
    summary: SubscriptionServiceResult<SubscriptionAdminSummary>
    plans: SubscriptionServiceResult<SubscriptionPlan[]>
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listAdminSubscriptions(filters),
      getAdminSubscriptionsSummary(),
      listAdminSubscriptionPlans(audienceFilter),
    ])
      .then(([subscriptions, summary, plans]) => {
        if (!active) return
        setData({ subscriptions, summary, plans })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, audienceFilter, revision, retryCount])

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

function toPlanFormValues(plan: SubscriptionPlan): SubscriptionPlanFormValues {
  return {
    code: plan.code,
    name: plan.name,
    description: plan.description ?? '',
    audience: plan.audience,
    priceAmount: String(plan.priceAmount),
    currency: plan.currency,
    billingInterval: plan.billingInterval,
    durationMonths: plan.durationMonths === null ? '' : String(plan.durationMonths),
    freeTier: plan.freeTier,
    trialDays: String(plan.trialDays),
    maxOpportunities: plan.maxOpportunities === null ? '' : String(plan.maxOpportunities),
    maxBookingsPerMonth: plan.maxBookingsPerMonth === null ? '' : String(plan.maxBookingsPerMonth),
    maxStaffSeats: plan.maxStaffSeats === null ? '' : String(plan.maxStaffSeats),
    featuresText: plan.features.join('\n'),
  }
}

export default function AdminSubscriptionPanel() {
  const [subTab, setSubTab] = useState<AdminSubTab>('subscriptions')
  const [filters, setFilters] = useState<SubscriptionAdminFilterParams>(DEFAULT_FILTERS)
  const [audienceFilter, setAudienceFilter] = useState<PlanAudience | ''>('')
  const [revision, setRevision] = useState(0)
  const [adminAction, setAdminAction] = useState<Action | null>(null)
  const [notice, setNotice] = useState('')
  const [detail, setDetail] = useState<SubscriptionAdminDetail | null>(null)

  const [planFormOpen, setPlanFormOpen] = useState(false)
  const [editingPlanId, setEditingPlanId] = useState<number | null>(null)
  const [planValues, setPlanValues] = useState<SubscriptionPlanFormValues>(DEFAULT_PLAN_FORM)
  const [planTouched, setPlanTouched] = useState<Record<string, boolean>>({})
  const [planShowErrors, setPlanShowErrors] = useState(false)
  const [planBusy, setPlanBusy] = useState(false)

  const detailSeqRef = useRef(0)
  const saveLockRef = useRef(false)

  const resource = useAdminSubscriptionWorkspace(filters, audienceFilter, revision)
  const subscriptionsResult = resource.data?.subscriptions
  const summaryResult = resource.data?.summary
  const plansResult = resource.data?.plans
  const apiUnavailable =
    subscriptionsResult?.status === 'unavailable' || plansResult?.status === 'unavailable'

  const planErrors = validatePlanForm(planValues, editingPlanId === null)

  async function openSubscriptionDetail(subscriptionId: number) {
    setNotice('')
    const seq = ++detailSeqRef.current
    try {
      const response = await getAdminSubscriptionDetail(subscriptionId)
      if (detailSeqRef.current !== seq) return
      if (response.status === 'unavailable') {
        setNotice(response.reason)
      } else {
        setDetail(response.data)
      }
    } catch (failure) {
      if (detailSeqRef.current === seq) {
        setNotice(formatApiError(failure, 'Could not load subscription details.'))
      }
    }
  }

  function openAdminAction(subscription: OrganizationSubscription, action: AdminSubscriptionAction) {
    setAdminAction({
      title: `${humanize(action)} subscription for ${subscription.organizationName}`,
      description: `Plan: ${subscription.planName} (${subscription.organizationKind}). Enter an administrative audit reason.`,
      run: async reason => {
        const res = await administerOrganizationSubscription(subscription.id, action, reason)
        if (res.status === 'unavailable') {
          setNotice(res.reason)
        } else {
          setNotice(`Subscription updated (${action}).`)
          if (detail?.subscription.id === subscription.id) {
            void openSubscriptionDetail(subscription.id)
          }
        }
      },
    })
  }

  function openPlanStatusAction(plan: SubscriptionPlan) {
    const nextActive = !plan.active
    setAdminAction({
      title: `${nextActive ? 'Activate' : 'Deactivate'} plan ${plan.code}`,
      description: nextActive
        ? `Make ${plan.name} available for new organization activations and upgrades.`
        : `Deactivating ${plan.name} preserves existing subscriptions but blocks new activations or upgrades.`,
      run: async reason => {
        const res = await setAdminSubscriptionPlanStatus(plan.id, nextActive, reason)
        if (res.status === 'unavailable') {
          setNotice(res.reason)
        } else {
          setNotice(`Plan ${plan.code} ${nextActive ? 'activated' : 'deactivated'}.`)
        }
      },
    })
  }

  async function handleSavePlan(event: FormEvent) {
    event.preventDefault()
    setPlanShowErrors(true)
    if (Object.keys(planErrors).length > 0 || saveLockRef.current) return
    saveLockRef.current = true
    setPlanBusy(true)
    setNotice('')

    const features = planValues.featuresText
      .split(/\r?\n/)
      .map(line => line.trim())
      .filter(Boolean)

    const basePayload = {
      name: planValues.name.trim(),
      description: planValues.description.trim() || null,
      audience: planValues.audience,
      priceAmount: Number(planValues.priceAmount),
      currency: planValues.currency.trim().toUpperCase(),
      billingInterval: planValues.billingInterval,
      durationMonths:
        planValues.billingInterval === 'FREE_TIER' || planValues.billingInterval === 'ONGOING'
          ? null
          : Number(planValues.durationMonths),
      freeTier: planValues.freeTier,
      trialDays: Number(planValues.trialDays || '0'),
      maxOpportunities: planValues.maxOpportunities.trim() ? Number(planValues.maxOpportunities) : null,
      maxBookingsPerMonth: planValues.maxBookingsPerMonth.trim()
        ? Number(planValues.maxBookingsPerMonth)
        : null,
      maxStaffSeats: planValues.maxStaffSeats.trim() ? Number(planValues.maxStaffSeats) : null,
      features,
    }

    try {
      const response = editingPlanId === null
        ? await createAdminSubscriptionPlan({ code: planValues.code.trim(), ...basePayload })
        : await updateAdminSubscriptionPlan(editingPlanId, basePayload)
      if (response.status === 'unavailable') {
        setNotice(response.reason)
      } else {
        setPlanFormOpen(false)
        setEditingPlanId(null)
        setPlanValues(DEFAULT_PLAN_FORM)
        setPlanTouched({})
        setPlanShowErrors(false)
        setRevision(value => value + 1)
        setNotice(`Plan ${response.data.code} saved.`)
      }
    } catch (failure) {
      setNotice(formatApiError(failure, 'Could not save subscription plan.'))
    } finally {
      saveLockRef.current = false
      setPlanBusy(false)
    }
  }

  if (detail) {
    const sub = detail.subscription
    return (
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <button
            type="button"
            className={secondary + ' inline-flex items-center gap-2'}
            onClick={() => setDetail(null)}
          >
            <ArrowLeft size={15} aria-hidden="true" />
            Back to subscriptions
          </button>
          <div className="flex flex-wrap gap-2">
            <button type="button" className={secondary + ' text-xs'} onClick={() => openAdminAction(sub, 'ACTIVATE')}>
              Activate
            </button>
            <button type="button" className={secondary + ' text-xs'} onClick={() => openAdminAction(sub, 'SUSPEND')}>
              Suspend
            </button>
            <button type="button" className={secondary + ' text-xs'} onClick={() => openAdminAction(sub, 'EXPIRE')}>
              Expire
            </button>
          </div>
        </div>

        <section className={panel + ' space-y-4 p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <p className="font-mono text-xs text-[var(--text-muted)]">{sub.subscriptionReference}</p>
              <h2 className="text-xl font-bold text-[var(--text-primary)]">{sub.organizationName}</h2>
              <p className="text-sm text-[var(--text-muted)]">
                {humanize(sub.organizationKind)} · {sub.planName} ({sub.planCode})
              </p>
            </div>
            <Status value={sub.status} />
          </div>
          <dl className="grid gap-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-xs text-[var(--text-muted)]">Billing</dt>
              <dd className="font-medium">{sub.freeTier ? 'Free tier' : `${sub.currency} ${sub.priceAmount}`}</dd>
            </div>
            <div>
              <dt className="text-xs text-[var(--text-muted)]">Validity</dt>
              <dd className="font-medium">
                {dateTime(sub.startsAt)} – {sub.expiresAt ? dateTime(sub.expiresAt) : 'Ongoing'}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-[var(--text-muted)]">Staff seats</dt>
              <dd className="font-medium">{formatSubscriptionQuota(sub.usedStaffSeats, sub.maxStaffSeats)}</dd>
            </div>
            <div>
              <dt className="text-xs text-[var(--text-muted)]">Latest payment</dt>
              <dd className="font-mono text-xs">{sub.latestPaymentReference ?? '—'}</dd>
            </div>
          </dl>
        </section>

        <section className={panel + ' space-y-3 p-6'}>
          <h3 className="text-base font-semibold text-[var(--text-primary)]">Lifecycle audit history</h3>
          <Table headers={['Event', 'Transition', 'Actor', 'Reason', 'Timestamp']} empty="No status events recorded.">
            {detail.history.map(item => (
              <tr key={item.id}>
                <td className="font-medium">{humanize(item.eventType)}</td>
                <td>{item.previousStatus ? `${item.previousStatus} → ${item.newStatus}` : item.newStatus}</td>
                <td>{item.actorName ?? 'System'}</td>
                <td className="text-xs text-[var(--text-muted)]">{item.reason ?? '—'}</td>
                <td className="text-xs text-[var(--text-muted)]">{dateTime(item.occurredAt)}</td>
              </tr>
            ))}
          </Table>
        </section>

        <section className={panel + ' space-y-3 p-6'}>
          <h3 className="text-base font-semibold text-[var(--text-primary)]">Payment transactions</h3>
          <Table headers={['Reference', 'Provider order', 'Amount', 'Status', 'Created']} empty="No payment transactions.">
            {detail.transactions.map(tx => (
              <tr key={tx.id}>
                <td className="font-mono text-xs">{tx.paymentReference}</td>
                <td className="font-mono text-xs">{tx.providerOrderId ?? '—'}</td>
                <td>{tx.currency} {tx.amount}</td>
                <td><Status value={tx.paymentStatus} /></td>
                <td className="text-xs text-[var(--text-muted)]">{dateTime(tx.createdAt)}</td>
              </tr>
            ))}
          </Table>
        </section>

        {adminAction && (
          <ActionDialog
            action={adminAction}
            close={() => setAdminAction(null)}
            completed={() => {
              setAdminAction(null)
              setRevision(value => value + 1)
            }}
          />
        )}
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div role="tablist" aria-label="Platform subscription views" className="flex flex-wrap gap-2">
        <button
          type="button"
          role="tab"
          aria-selected={subTab === 'subscriptions'}
          className={subTab === 'subscriptions' ? button : secondary}
          onClick={() => setSubTab('subscriptions')}
        >
          Organization subscriptions
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={subTab === 'plans'}
          className={subTab === 'plans' ? button : secondary}
          onClick={() => setSubTab('plans')}
        >
          Subscription plans
        </button>
      </div>

      {notice && (
        <div role="status" className="flex items-start gap-3 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-primary)]">
          <ShieldCheck size={18} className="mt-0.5 shrink-0 text-[var(--accent-primary)]" aria-hidden="true" />
          <p>{notice}</p>
        </div>
      )}

      {resource.failed ? (
        <div role="alert" className={panel + ' flex flex-wrap items-center justify-between gap-4 p-6'}>
          <span className="text-sm text-[var(--status-error-text)]">Failed to load subscription management data.</span>
          <button type="button" className={secondary + ' inline-flex items-center gap-2'} onClick={resource.retry}>
            <RefreshCw size={15} aria-hidden="true" />
            Retry
          </button>
        </div>
      ) : (
        <Loading result={resource}>
          <div className="space-y-6">
            {apiUnavailable && (
              <div role="status" className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]">
                <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
                <p>
                  {subscriptionsResult?.status === 'unavailable'
                    ? subscriptionsResult.reason
                    : plansResult?.status === 'unavailable'
                      ? plansResult.reason
                      : 'Subscription administration APIs are unavailable.'}
                </p>
              </div>
            )}

            {summaryResult?.status === 'available' && (
              <dl className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
                <div className={panel + ' p-4'}>
                  <dt className="text-xs text-[var(--text-muted)]">Total subscriptions</dt>
                  <dd className="mt-1 text-2xl font-bold text-[var(--text-primary)]">{summaryResult.data.totalSubscriptions}</dd>
                  <dd className="mt-0.5 text-xs text-[var(--text-muted)]">
                    {summaryResult.data.collegeSubscriptions} college · {summaryResult.data.industrySubscriptions} industry
                  </dd>
                </div>
                <div className={panel + ' p-4'}>
                  <dt className="text-xs text-[var(--text-muted)]">Active & trial</dt>
                  <dd className="mt-1 text-2xl font-bold text-emerald-700">
                    {summaryResult.data.totalActive + summaryResult.data.totalTrial}
                  </dd>
                  <dd className="mt-0.5 text-xs text-[var(--text-muted)]">
                    {summaryResult.data.freeTierActiveCount} free · {summaryResult.data.paidTierActiveCount} paid
                  </dd>
                </div>
                <div className={panel + ' p-4'}>
                  <dt className="text-xs text-[var(--text-muted)]">Pending payment</dt>
                  <dd className="mt-1 text-2xl font-bold text-amber-700">{summaryResult.data.totalPendingPayment}</dd>
                </div>
                <div className={panel + ' p-4'}>
                  <dt className="text-xs text-[var(--text-muted)]">Expired / cancelled</dt>
                  <dd className="mt-1 text-2xl font-bold text-[var(--text-secondary)]">
                    {summaryResult.data.totalExpired + summaryResult.data.totalCancelled}
                  </dd>
                </div>
              </dl>
            )}

            {subTab === 'subscriptions' && (
              <div className="space-y-5">
                <Filters onSearch={search => setFilters(current => ({ ...current, search, page: 0 }))}>
                  <SelectFilter
                    label="Organization type"
                    value={filters.organizationKind}
                    onChange={value =>
                      setFilters(current => ({
                        ...current,
                        organizationKind: value as SubscriptionAdminFilterParams['organizationKind'],
                        page: 0,
                      }))
                    }
                    options={['COLLEGE', 'INDUSTRY']}
                  />
                  <SelectFilter
                    label="Subscription status"
                    value={filters.status}
                    onChange={value =>
                      setFilters(current => ({
                        ...current,
                        status: value as SubscriptionAdminFilterParams['status'],
                        page: 0,
                      }))
                    }
                    options={[...SUBSCRIPTION_STATUSES]}
                  />
                  <label className="text-sm font-medium">
                    Plan code
                    <input
                      type="text"
                      value={filters.planCode ?? ''}
                      onChange={event =>
                        setFilters(current => ({ ...current, planCode: event.target.value, page: 0 }))
                      }
                      placeholder="e.g. COLLEGE_PRO_MONTHLY"
                      className={field + ' mt-1'}
                    />
                  </label>
                </Filters>

                <section className={panel + ' p-6'}>
                  {subscriptionsResult?.status === 'available' ? (
                    <>
                      <Table
                        headers={['Organization', 'Type', 'Plan', 'Validity', 'Status', 'Actions']}
                        empty="No organization subscriptions match the selected filters."
                      >
                        {subscriptionsResult.data.items.map(item => (
                          <tr key={item.id}>
                            <td>
                              <p className="font-semibold text-[var(--text-primary)]">{item.organizationName}</p>
                              <p className="font-mono text-xs text-[var(--text-muted)]">{item.subscriptionReference}</p>
                            </td>
                            <td>{humanize(item.organizationKind)}</td>
                            <td>
                              <p className="font-medium text-[var(--text-primary)]">{item.planName}</p>
                              <p className="font-mono text-xs text-[var(--text-muted)]">{item.planCode}</p>
                            </td>
                            <td className="text-xs text-[var(--text-muted)]">
                              {dateTime(item.startsAt)} – {item.expiresAt ? dateTime(item.expiresAt) : 'Ongoing'}
                            </td>
                            <td><Status value={item.status} /></td>
                            <td>
                              <div className="flex flex-wrap gap-2">
                                <button
                                  type="button"
                                  className={secondary + ' text-xs'}
                                  onClick={() => void openSubscriptionDetail(item.id)}
                                >
                                  Details
                                </button>
                                <button
                                  type="button"
                                  disabled={apiUnavailable}
                                  className={secondary + ' text-xs'}
                                  onClick={() => openAdminAction(item, 'ACTIVATE')}
                                >
                                  Activate
                                </button>
                                <button
                                  type="button"
                                  disabled={apiUnavailable}
                                  className={secondary + ' text-xs'}
                                  onClick={() => openAdminAction(item, 'SUSPEND')}
                                >
                                  Suspend
                                </button>
                                <button
                                  type="button"
                                  disabled={apiUnavailable}
                                  className={secondary + ' text-xs'}
                                  onClick={() => openAdminAction(item, 'EXPIRE')}
                                >
                                  Expire
                                </button>
                              </div>
                            </td>
                          </tr>
                        ))}
                      </Table>
                      <Pagination
                        data={{
                          items: subscriptionsResult.data.items,
                          page: subscriptionsResult.data.page,
                          size: subscriptionsResult.data.size,
                          total: subscriptionsResult.data.totalElements,
                        }}
                        onPage={page => setFilters(current => ({ ...current, page }))}
                      />
                    </>
                  ) : (
                    <div className="rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-8 text-center text-sm text-[var(--text-muted)]">
                      Organization subscription records will appear once the subscription administration API is available.
                    </div>
                  )}
                </section>
              </div>
            )}

            {subTab === 'plans' && (
              <div className="space-y-5">
                <div className="flex flex-wrap items-end justify-between gap-3">
                  <SelectFilter
                    label="Audience filter"
                    value={audienceFilter}
                    onChange={value => setAudienceFilter(value as PlanAudience | '')}
                    options={[...PLAN_AUDIENCES]}
                  />
                  <button
                    type="button"
                    className={button + ' inline-flex items-center gap-2'}
                    disabled={apiUnavailable}
                    onClick={() => {
                      setEditingPlanId(null)
                      setPlanValues(DEFAULT_PLAN_FORM)
                      setPlanTouched({})
                      setPlanShowErrors(false)
                      setPlanFormOpen(current => !current)
                    }}
                  >
                    <Plus size={16} aria-hidden="true" />
                    {planFormOpen ? 'Close plan editor' : 'Create plan'}
                  </button>
                </div>

                {planFormOpen && (
                  <section className={panel + ' space-y-4 p-6'}>
                    <h2 className="flex items-center gap-2 text-lg font-semibold text-[var(--text-primary)]">
                      <CreditCard size={18} className="text-[var(--accent-primary)]" aria-hidden="true" />
                      {editingPlanId === null ? 'Create subscription plan' : `Edit plan ${planValues.code}`}
                    </h2>
                    <form noValidate onSubmit={event => void handleSavePlan(event)} className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Plan code *</span>
                        <input
                          type="text"
                          value={planValues.code}
                          disabled={editingPlanId !== null || planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, code: event.target.value }))}
                          onBlur={() => setPlanTouched(current => ({ ...current, code: true }))}
                          className={field + ' disabled:opacity-60'}
                          placeholder="e.g. INDUSTRY_PRO_MONTHLY"
                        />
                        {(planTouched.code || planShowErrors) && planErrors.code && (
                          <span className="mt-1 block text-xs text-[var(--status-error-text)]">{planErrors.code}</span>
                        )}
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Plan name *</span>
                        <input
                          type="text"
                          value={planValues.name}
                          disabled={planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, name: event.target.value }))}
                          onBlur={() => setPlanTouched(current => ({ ...current, name: true }))}
                          className={field}
                        />
                        {(planTouched.name || planShowErrors) && planErrors.name && (
                          <span className="mt-1 block text-xs text-[var(--status-error-text)]">{planErrors.name}</span>
                        )}
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Audience *</span>
                        <select
                          value={planValues.audience}
                          disabled={planBusy}
                          onChange={event =>
                            setPlanValues(current => ({ ...current, audience: event.target.value as PlanAudience }))
                          }
                          className={field}
                        >
                          {PLAN_AUDIENCES.map(aud => (
                            <option key={aud} value={aud}>{humanize(aud)}</option>
                          ))}
                        </select>
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Billing interval *</span>
                        <select
                          value={planValues.billingInterval}
                          disabled={planBusy}
                          onChange={event =>
                            setPlanValues(current => ({
                              ...current,
                              billingInterval: event.target.value as BillingInterval,
                            }))
                          }
                          className={field}
                        >
                          {BILLING_INTERVALS.map(interval => (
                            <option key={interval} value={interval}>{humanize(interval)}</option>
                          ))}
                        </select>
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Price amount *</span>
                        <input
                          type="number"
                          min="0"
                          step="0.01"
                          value={planValues.priceAmount}
                          disabled={planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, priceAmount: event.target.value }))}
                          className={field}
                        />
                        {(planTouched.priceAmount || planShowErrors) && planErrors.priceAmount && (
                          <span className="mt-1 block text-xs text-[var(--status-error-text)]">{planErrors.priceAmount}</span>
                        )}
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Currency (3-letter) *</span>
                        <input
                          type="text"
                          maxLength={3}
                          value={planValues.currency}
                          disabled={planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, currency: event.target.value }))}
                          className={field}
                        />
                        {(planTouched.currency || planShowErrors) && planErrors.currency && (
                          <span className="mt-1 block text-xs text-[var(--status-error-text)]">{planErrors.currency}</span>
                        )}
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Duration months</span>
                        <input
                          type="number"
                          min="1"
                          value={planValues.durationMonths}
                          disabled={planBusy || planValues.billingInterval === 'FREE_TIER' || planValues.billingInterval === 'ONGOING'}
                          onChange={event => setPlanValues(current => ({ ...current, durationMonths: event.target.value }))}
                          className={field + ' disabled:opacity-60'}
                        />
                        {(planTouched.durationMonths || planShowErrors) && planErrors.durationMonths && (
                          <span className="mt-1 block text-xs text-[var(--status-error-text)]">{planErrors.durationMonths}</span>
                        )}
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Trial days</span>
                        <input
                          type="number"
                          min="0"
                          value={planValues.trialDays}
                          disabled={planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, trialDays: event.target.value }))}
                          className={field}
                        />
                      </label>

                      <label className="flex items-center gap-2 pt-6 text-sm font-medium">
                        <input
                          type="checkbox"
                          checked={planValues.freeTier}
                          disabled={planBusy}
                          onChange={event =>
                            setPlanValues(current => ({
                              ...current,
                              freeTier: event.target.checked,
                              priceAmount: event.target.checked ? '0' : current.priceAmount,
                            }))
                          }
                        />
                        Free initial tier
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Max opportunities (blank = unlimited)</span>
                        <input
                          type="number"
                          min="0"
                          value={planValues.maxOpportunities}
                          disabled={planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, maxOpportunities: event.target.value }))}
                          className={field}
                        />
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Max bookings / month</span>
                        <input
                          type="number"
                          min="0"
                          value={planValues.maxBookingsPerMonth}
                          disabled={planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, maxBookingsPerMonth: event.target.value }))}
                          className={field}
                        />
                      </label>

                      <label className="block text-sm">
                        <span className="mb-1 block font-medium">Max staff seats</span>
                        <input
                          type="number"
                          min="0"
                          value={planValues.maxStaffSeats}
                          disabled={planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, maxStaffSeats: event.target.value }))}
                          className={field}
                        />
                      </label>

                      <label className="block text-sm sm:col-span-2 lg:col-span-3">
                        <span className="mb-1 block font-medium">Description</span>
                        <input
                          type="text"
                          maxLength={500}
                          value={planValues.description}
                          disabled={planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, description: event.target.value }))}
                          className={field}
                        />
                      </label>

                      <label className="block text-sm sm:col-span-2 lg:col-span-3">
                        <span className="mb-1 block font-medium">Features (one per line)</span>
                        <textarea
                          rows={3}
                          value={planValues.featuresText}
                          disabled={planBusy}
                          onChange={event => setPlanValues(current => ({ ...current, featuresText: event.target.value }))}
                          className={field}
                        />
                      </label>

                      <div className="flex flex-wrap gap-2 sm:col-span-2 lg:col-span-3">
                        <button type="submit" disabled={planBusy || apiUnavailable} className={button}>
                          {planBusy ? 'Saving…' : editingPlanId === null ? 'Create plan' : 'Update plan'}
                        </button>
                        <button
                          type="button"
                          className={secondary}
                          onClick={() => {
                            setPlanFormOpen(false)
                            setEditingPlanId(null)
                          }}
                        >
                          Cancel
                        </button>
                      </div>
                    </form>
                  </section>
                )}

                <section className={panel + ' p-6'}>
                  {plansResult?.status === 'available' ? (
                    <Table
                      headers={['Plan & code', 'Audience', 'Pricing', 'Quotas', 'State', 'Actions']}
                      empty="No subscription plans configured."
                    >
                      {plansResult.data.map(plan => (
                        <tr key={plan.id}>
                          <td>
                            <p className="font-semibold text-[var(--text-primary)]">{plan.name}</p>
                            <p className="font-mono text-xs text-[var(--text-muted)]">{plan.code}</p>
                          </td>
                          <td>{humanize(plan.audience)}</td>
                          <td>
                            {plan.freeTier ? 'Free' : `${plan.currency} ${plan.priceAmount}`}
                            <p className="text-xs text-[var(--text-muted)]">{humanize(plan.billingInterval)}</p>
                          </td>
                          <td className="text-xs text-[var(--text-muted)]">
                            <p>Opp: {plan.maxOpportunities ?? 'Unlimited'}</p>
                            <p>Bookings/mo: {plan.maxBookingsPerMonth ?? 'Unlimited'}</p>
                            <p>Staff: {plan.maxStaffSeats ?? 'Unlimited'}</p>
                          </td>
                          <td>
                            <Status value={plan.active ? 'ACTIVE' : 'INACTIVE'} />
                          </td>
                          <td>
                            <div className="flex flex-wrap gap-2">
                              <button
                                type="button"
                                className={secondary + ' text-xs'}
                                onClick={() => {
                                  setEditingPlanId(plan.id)
                                  setPlanValues(toPlanFormValues(plan))
                                  setPlanShowErrors(false)
                                  setPlanFormOpen(true)
                                }}
                              >
                                Edit
                              </button>
                              <button
                                type="button"
                                className={secondary + ' text-xs'}
                                onClick={() => openPlanStatusAction(plan)}
                              >
                                {plan.active ? 'Deactivate' : 'Activate'}
                              </button>
                            </div>
                          </td>
                        </tr>
                      ))}
                    </Table>
                  ) : (
                    <div className="rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-8 text-center text-sm text-[var(--text-muted)]">
                      Subscription plan catalog is unavailable.
                    </div>
                  )}
                </section>
              </div>
            )}
          </div>
        </Loading>
      )}

      {adminAction && (
        <ActionDialog
          action={adminAction}
          close={() => setAdminAction(null)}
          completed={() => {
            setAdminAction(null)
            setRevision(value => value + 1)
          }}
        />
      )}
    </div>
  )
}
