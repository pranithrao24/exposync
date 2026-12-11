import { useEffect, useState } from 'react'
import { CreditCard, ShieldAlert } from 'lucide-react'
import {
  ActionDialog,
  Loading,
  Status,
  Table,
  button,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import type { Action } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  cancelOrganizationSubscription,
  getCurrentOrganizationSubscription,
  listSubscriptionPlans,
  requestSubscriptionChange,
} from '../../services/subscriptionService'
import type {
  OrganizationSubscription,
  SubscriptionHistoryItem,
  SubscriptionPlan,
  SubscriptionServiceResult,
} from '../../types/subscription'

function PendingNotice({ message }: { message: string }) {
  return (
    <div
      role="status"
      className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950"
    >
      <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
      <p>{message}</p>
    </div>
  )
}

function useOrgSubscriptionData(portal: 'college' | 'industry', revision: number) {
  const [data, setData] = useState<{
    plans: SubscriptionServiceResult<SubscriptionPlan[]>
    currentState: SubscriptionServiceResult<{
      current: OrganizationSubscription | null
      history: SubscriptionHistoryItem[]
    }>
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listSubscriptionPlans(portal === 'college' ? 'COLLEGE' : 'INDUSTRY'),
      getCurrentOrganizationSubscription(portal),
    ])
      .then(([plans, currentState]) => {
        if (!active) return
        setData({ plans, currentState })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [portal, revision, retryCount])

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

function usageLabel(used: number | null | undefined, limit: number | null | undefined): string {
  const u = used === null || used === undefined ? '—' : String(used)
  const l = limit === null || limit === undefined ? 'Unlimited / —' : String(limit)
  return `${u} / ${l}`
}

export default function OrganizationSubscriptionPanel({
  portal,
  canManage,
}: {
  portal: 'college' | 'industry'
  canManage: boolean
}) {
  const [revision, setRevision] = useState(0)
  const [actionMessage, setActionMessage] = useState('')
  const [busyPlanId, setBusyPlanId] = useState<number | null>(null)
  const [cancelAction, setCancelAction] = useState<Action | null>(null)

  const resource = useOrgSubscriptionData(portal, revision)
  const plansResult = resource.data?.plans
  const currentResult = resource.data?.currentState
  const apiUnavailable =
    plansResult?.status === 'unavailable' || currentResult?.status === 'unavailable'

  const plans = plansResult?.status === 'available' ? plansResult.data : []
  const current = currentResult?.status === 'available' ? currentResult.data.current : null
  const history = currentResult?.status === 'available' ? currentResult.data.history : []

  async function handlePlanAction(action: 'ACTIVATE' | 'RENEW' | 'UPGRADE', planId: number) {
    if (!canManage || apiUnavailable) return
    setBusyPlanId(planId)
    setActionMessage('')
    try {
      const response = await requestSubscriptionChange(portal, action, planId)
      if (response.status === 'unavailable') {
        setActionMessage(response.reason)
      } else {
        setRevision(value => value + 1)
        setActionMessage(`Subscription ${action.toLowerCase()} request processed.`)
      }
    } finally {
      setBusyPlanId(null)
    }
  }

  function openCancelDialog() {
    if (!canManage || apiUnavailable || !current) return
    setCancelAction({
      title: `Cancel ${current.planName} subscription`,
      description: 'Provide a reason before cancelling your organization subscription.',
      run: async reason => {
        const result = await cancelOrganizationSubscription(portal, reason)
        if (result.status === 'unavailable') {
          setActionMessage(result.reason)
        } else {
          setActionMessage('Organization subscription cancelled.')
        }
      },
    })
  }

  return (
    <div className="space-y-6">
      {!canManage && (
        <div role="status" className="rounded-xl border border-slate-200 bg-slate-100 p-4 text-sm text-slate-800">
          Subscription upgrades, renewals and cancellations require organization administrator permissions.
        </div>
      )}

      {actionMessage && <PendingNotice message={actionMessage} />}

      <Loading result={resource}>
        <div className="space-y-6">
          {apiUnavailable && (
            <PendingNotice
              message={
                plansResult?.status === 'unavailable'
                  ? plansResult.reason
                  : currentResult?.status === 'unavailable'
                    ? currentResult.reason
                    : 'Subscription APIs are currently unavailable.'
              }
            />
          )}

          <section className={panel + ' space-y-5 p-6'}>
            <div className="flex flex-wrap items-start justify-between gap-4">
              <div>
                <h2 className="text-lg font-semibold text-slate-900">Current organization subscription</h2>
                <p className="mt-1 text-sm text-slate-600">
                  ExpoSync provides a free initial subscription tier for colleges and industries. Paid plan upgrades use backend-simulated billing without collecting card credentials.
                </p>
              </div>
              {current ? <Status value={current.status} /> : <span className="text-xs font-medium text-slate-500">Status: —</span>}
            </div>

            <dl className="grid gap-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
              <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
                <dt className="text-xs text-slate-500">Active plan</dt>
                <dd className="mt-1 font-semibold text-slate-900">{current?.planName ?? '—'}</dd>
              </div>
              <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
                <dt className="text-xs text-slate-500">Validity period</dt>
                <dd className="mt-1 font-medium text-slate-900">
                  {current ? `${dateTime(current.startsAt)} – ${current.expiresAt ? dateTime(current.expiresAt) : 'Ongoing'}` : '—'}
                </dd>
              </div>
              <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
                <dt className="text-xs text-slate-500">
                  {portal === 'industry' ? 'Opportunity usage' : 'Monthly booking usage'}
                </dt>
                <dd className="mt-1 font-medium text-slate-900">
                  {portal === 'industry'
                    ? usageLabel(current?.usedOpportunities, current?.maxOpportunities)
                    : usageLabel(current?.usedBookingsThisMonth, current?.maxBookingsPerMonth)}
                </dd>
              </div>
              <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
                <dt className="text-xs text-slate-500">Staff / coordinator seats</dt>
                <dd className="mt-1 font-medium text-slate-900">
                  {usageLabel(current?.usedStaffSeats, current?.maxStaffSeats)}
                </dd>
              </div>
            </dl>

            {current && canManage && (
              <div className="flex flex-wrap gap-3">
                <button
                  type="button"
                  disabled={apiUnavailable || busyPlanId !== null}
                  className={secondary}
                  onClick={() => void handlePlanAction('RENEW', current.planId)}
                >
                  Renew current plan
                </button>
                {current.status !== 'CANCELLED' && (
                  <button
                    type="button"
                    disabled={apiUnavailable}
                    className="rounded-lg border border-rose-300 bg-white px-4 py-2 text-sm font-semibold text-rose-700 hover:bg-rose-50 disabled:opacity-50"
                    onClick={openCancelDialog}
                  >
                    Cancel subscription
                  </button>
                )}
              </div>
            )}
          </section>

          <section className={panel + ' space-y-4 p-6'}>
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h2 className="flex items-center gap-2 text-lg font-semibold text-slate-900">
                  <CreditCard size={18} className="text-teal-700" aria-hidden="true" />
                  Available subscription plans
                </h2>
                <p className="mt-1 text-xs text-slate-600">
                  Authoritative plan tiers, quotas and simulated billing references load strictly from the backend catalog.
                </p>
              </div>
            </div>

            {plans.length > 0 ? (
              <div className="grid gap-4 md:grid-cols-3">
                {plans.map(plan => {
                  const isCurrent = current?.planId === plan.id
                  return (
                    <article key={plan.id} className="flex flex-col justify-between rounded-xl border border-slate-200 bg-slate-50 p-5">
                      <div>
                        <div className="flex items-start justify-between gap-2">
                          <h3 className="font-semibold text-slate-900">{plan.name}</h3>
                          {plan.freeTier && <Status value="ACTIVE" />}
                        </div>
                        <p className="mt-2 text-xl font-bold text-slate-900">
                          {plan.freeTier ? 'Free' : `${plan.currency} ${plan.priceAmount}`}
                          <span className="text-xs font-normal text-slate-500"> / {plan.billingInterval}</span>
                        </p>
                        <ul className="mt-3 list-disc space-y-1 pl-4 text-xs text-slate-700">
                          {plan.features.map(feature => (
                            <li key={feature}>{feature}</li>
                          ))}
                        </ul>
                      </div>
                      <button
                        type="button"
                        disabled={!canManage || apiUnavailable || isCurrent || busyPlanId === plan.id}
                        className={button + ' mt-4 w-full text-xs'}
                        onClick={() => void handlePlanAction(current ? 'UPGRADE' : 'ACTIVATE', plan.id)}
                      >
                        {isCurrent ? 'Current plan' : current ? 'Select upgrade' : 'Activate plan'}
                      </button>
                    </article>
                  )
                })}
              </div>
            ) : (
              <div className="rounded-xl border border-dashed border-slate-300 bg-slate-50 p-8 text-center text-sm text-slate-600">
                No subscription plans are available until Developer 1 publishes the subscription catalog API.
              </div>
            )}
          </section>

          <section className={panel + ' space-y-4 p-6'}>
            <h2 className="text-lg font-semibold text-slate-900">Subscription & billing history</h2>
            <Table
              headers={['Plan', 'Status', 'Start', 'End', 'Simulated payment ref', 'Amount']}
              empty="No subscription billing history has been recorded yet."
            >
              {history.length > 0
                ? history.map(entry => (
                  <tr key={entry.id}>
                    <td className="font-medium">{entry.planName}</td>
                    <td><Status value={entry.status} /></td>
                    <td>{dateTime(entry.startsAt)}</td>
                    <td>{entry.endsAt ? dateTime(entry.endsAt) : '—'}</td>
                    <td className="font-mono text-xs">{entry.paymentReference ?? '—'}</td>
                    <td>
                      {entry.amountPaid !== null && entry.currency
                        ? `${entry.currency} ${entry.amountPaid}`
                        : '—'}
                    </td>
                  </tr>
                ))
                : null}
            </Table>
          </section>
        </div>
      </Loading>

      {cancelAction && (
        <ActionDialog
          action={cancelAction}
          close={() => setCancelAction(null)}
          completed={() => {
            setCancelAction(null)
            setRevision(value => value + 1)
          }}
        />
      )}
    </div>
  )
}
