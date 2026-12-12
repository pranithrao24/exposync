import { useEffect, useRef, useState } from 'react'
import { CreditCard, RefreshCw, ShieldAlert, ShieldCheck } from 'lucide-react'
import {
  ActionDialog,
  Loading,
  Pagination,
  Status,
  Table,
  button,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import type { Action } from '../../pages/admin/AdminComponents'
import { dateTime, humanize } from '../../pages/admin/adminData'
import { formatApiError } from '../../services/serviceHelpers'
import {
  cancelOrganizationSubscription,
  getCurrentOrganizationSubscription,
  getOrganizationEntitlements,
  initiateSubscriptionPayment,
  listSubscriptionPayments,
  listSubscriptionPlans,
  markSubscriptionPaymentFailed,
  requestSubscriptionChange,
  retrySubscriptionPayment,
  verifySubscriptionPayment,
} from '../../services/subscriptionService'
import {
  canInitiateSubscriptionPayment,
  canRetrySubscriptionPayment,
  formatSubscriptionQuota,
  toSubscriptionRazorpayRecord,
} from '../../types/subscription'
import type {
  OrganizationSubscriptionOverview,
  SubscriptionEntitlementSummary,
  SubscriptionPage,
  SubscriptionPlan,
  SubscriptionPortal,
  SubscriptionServiceResult,
  SubscriptionTransactionRecord,
} from '../../types/subscription'
import { openRazorpayTestCheckout } from '../../utils/razorpayCheckout'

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

function useOrgSubscriptionData(
  portal: SubscriptionPortal,
  paymentsPage: number,
  revision: number,
) {
  const [data, setData] = useState<{
    plans: SubscriptionServiceResult<SubscriptionPlan[]>
    overview: SubscriptionServiceResult<OrganizationSubscriptionOverview>
    entitlements: SubscriptionServiceResult<SubscriptionEntitlementSummary>
    payments: SubscriptionServiceResult<SubscriptionPage<SubscriptionTransactionRecord>>
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listSubscriptionPlans(portal),
      getCurrentOrganizationSubscription(portal),
      getOrganizationEntitlements(portal),
      listSubscriptionPayments(portal, paymentsPage, 10),
    ])
      .then(([plans, overview, entitlements, payments]) => {
        if (!active) return
        setData({ plans, overview, entitlements, payments })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [portal, paymentsPage, revision, retryCount])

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

export default function OrganizationSubscriptionPanel({
  portal,
  canManage,
}: {
  portal: SubscriptionPortal
  canManage: boolean
}) {
  const [paymentsPage, setPaymentsPage] = useState(0)
  const [revision, setRevision] = useState(0)
  const [actionMessage, setActionMessage] = useState('')
  const [actionTone, setActionTone] = useState<'info' | 'success'>('info')
  const [busyPlanId, setBusyPlanId] = useState<number | null>(null)
  const [paymentBusy, setPaymentBusy] = useState(false)
  const [cancelAction, setCancelAction] = useState<Action | null>(null)

  const mountedRef = useRef(true)
  const mutationLockRef = useRef(false)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  const resource = useOrgSubscriptionData(portal, paymentsPage, revision)
  const plansResult = resource.data?.plans
  const overviewResult = resource.data?.overview
  const entitlementsResult = resource.data?.entitlements
  const paymentsResult = resource.data?.payments
  const apiUnavailable =
    plansResult?.status === 'unavailable' || overviewResult?.status === 'unavailable'

  const plans = plansResult?.status === 'available' ? plansResult.data : []
  const overview = overviewResult?.status === 'available' ? overviewResult.data : null
  const entitlements =
    entitlementsResult?.status === 'available'
      ? entitlementsResult.data
      : overview?.entitlements ?? null
  const current = overview?.current ?? null
  const pendingCheckout = overview?.pendingCheckout ?? null
  const history = overview?.history ?? []

  async function launchRazorpayCheckout(tx: SubscriptionTransactionRecord) {
    if (!tx.providerKeyId || !tx.providerOrderId) {
      setActionTone('info')
      setActionMessage(
        tx.reconciliationReason ??
          'Razorpay test-mode checkout is not configured on the backend right now. Existing free access remains unaffected.',
      )
      return
    }

    await openRazorpayTestCheckout(toSubscriptionRazorpayRecord(tx), {
      onSuccess: payload => {
        void (async () => {
          try {
            const verified = await verifySubscriptionPayment(portal, tx.id, {
              providerOrderId: payload.razorpay_order_id,
              providerPaymentId: payload.razorpay_payment_id,
              providerSignature: payload.razorpay_signature,
            })
            if (!mountedRef.current) return
            if (verified.status === 'unavailable') {
              setActionTone('info')
              setActionMessage(verified.reason)
            } else {
              setActionTone('success')
              setActionMessage(
                `Subscription payment verified (${verified.data.paymentStatus}). Authoritative plan state refreshed.`,
              )
              setRevision(value => value + 1)
            }
          } catch (failure) {
            if (mountedRef.current) {
              setActionTone('info')
              setActionMessage(
                formatApiError(failure, 'Payment callback verification failed. Refresh or retry.'),
              )
              setRevision(value => value + 1)
            }
          } finally {
            mutationLockRef.current = false
            if (mountedRef.current) setPaymentBusy(false)
          }
        })()
      },
      onFailed: payload => {
        void (async () => {
          try {
            await markSubscriptionPaymentFailed(portal, tx.id, payload.error?.description)
            if (mountedRef.current) {
              setActionTone('info')
              setActionMessage(payload.error?.description ?? 'Razorpay test payment failed.')
              setRevision(value => value + 1)
            }
          } catch {
            // Keep modal state recoverable
          } finally {
            mutationLockRef.current = false
            if (mountedRef.current) setPaymentBusy(false)
          }
        })()
      },
      onDismiss: () => {
        mutationLockRef.current = false
        if (mountedRef.current) {
          setPaymentBusy(false)
          setActionTone('info')
          setActionMessage('Razorpay checkout closed before completion.')
          setRevision(value => value + 1)
        }
      },
    })
  }

  async function handlePlanAction(action: 'ACTIVATE' | 'RENEW' | 'UPGRADE', planId: number) {
    if (!canManage || apiUnavailable || mutationLockRef.current) return
    mutationLockRef.current = true
    setBusyPlanId(planId)
    setActionMessage('')
    try {
      const response = await requestSubscriptionChange(portal, action, planId)
      if (!mountedRef.current) return
      if (response.status === 'unavailable') {
        setActionTone('info')
        setActionMessage(response.reason)
      } else {
        setRevision(value => value + 1)
        setActionTone('success')
        setActionMessage(
          response.data.status === 'PENDING_PAYMENT'
            ? `Pending checkout created for ${response.data.planName}. Complete Razorpay test payment below to activate.`
            : `Subscription updated to ${response.data.planName} (${response.data.status}).`,
        )
      }
    } catch (failure) {
      if (mountedRef.current) {
        setActionTone('info')
        setActionMessage(formatApiError(failure, 'Could not update organization subscription.'))
      }
    } finally {
      mutationLockRef.current = false
      if (mountedRef.current) setBusyPlanId(null)
    }
  }

  async function handleInitiateCheckout(subscriptionId: number) {
    if (!canManage || apiUnavailable || mutationLockRef.current) return
    mutationLockRef.current = true
    setPaymentBusy(true)
    setActionMessage('')
    try {
      const response = await initiateSubscriptionPayment(portal, subscriptionId)
      if (!mountedRef.current) return
      if (response.status === 'unavailable') {
        mutationLockRef.current = false
        setPaymentBusy(false)
        setActionTone('info')
        setActionMessage(response.reason)
        return
      }
      await launchRazorpayCheckout(response.data)
    } catch (failure) {
      mutationLockRef.current = false
      if (mountedRef.current) {
        setPaymentBusy(false)
        setActionTone('info')
        setActionMessage(formatApiError(failure, 'Could not initiate subscription Razorpay checkout.'))
      }
    }
  }

  async function handleRetryPayment(paymentId: number) {
    if (!canManage || apiUnavailable || mutationLockRef.current) return
    mutationLockRef.current = true
    setPaymentBusy(true)
    setActionMessage('')
    try {
      const response = await retrySubscriptionPayment(portal, paymentId)
      if (!mountedRef.current) return
      if (response.status === 'unavailable') {
        mutationLockRef.current = false
        setPaymentBusy(false)
        setActionTone('info')
        setActionMessage(response.reason)
        return
      }
      await launchRazorpayCheckout(response.data)
    } catch (failure) {
      mutationLockRef.current = false
      if (mountedRef.current) {
        setPaymentBusy(false)
        setActionTone('info')
        setActionMessage(formatApiError(failure, 'Could not retry subscription payment.'))
      }
    }
  }

  function openCancelDialog() {
    if (!canManage || apiUnavailable || !current) return
    setCancelAction({
      title: `Cancel ${current.planName} subscription`,
      description: 'Provide a reason before cancelling your organization subscription. Existing credentials and workflows remain preserved.',
      run: async reason => {
        const result = await cancelOrganizationSubscription(portal, reason)
        if (result.status === 'unavailable') {
          setActionTone('info')
          setActionMessage(result.reason)
        } else {
          setActionTone('success')
          setActionMessage('Organization subscription cancelled.')
        }
      },
    })
  }

  return (
    <div className="space-y-6">
      {!canManage && (
        <div role="status" className="rounded-xl border border-slate-200 bg-slate-100 p-4 text-sm text-slate-800">
          Read-only access: subscription upgrades, renewals, payments, and cancellations require organization administrator permissions.
        </div>
      )}

      {actionMessage && (
        actionTone === 'success' ? (
          <div role="status" className="flex items-start gap-3 rounded-xl border border-emerald-200 bg-emerald-50 p-4 text-sm text-emerald-950">
            <ShieldCheck size={18} className="mt-0.5 shrink-0 text-emerald-700" aria-hidden="true" />
            <p>{actionMessage}</p>
          </div>
        ) : (
          <PendingNotice message={actionMessage} />
        )
      )}

      {resource.failed ? (
        <div role="alert" className={panel + ' flex flex-wrap items-center justify-between gap-4 p-6'}>
          <span className="text-sm text-rose-700">Failed to load subscription details.</span>
          <button type="button" className={secondary + ' inline-flex items-center gap-2'} onClick={resource.retry}>
            <RefreshCw size={15} aria-hidden="true" />
            Retry
          </button>
        </div>
      ) : (
        <Loading result={resource}>
          <div className="space-y-6">
            {apiUnavailable && (
              <PendingNotice
                message={
                  plansResult?.status === 'unavailable'
                    ? plansResult.reason
                    : overviewResult?.status === 'unavailable'
                      ? overviewResult.reason
                      : 'Subscription APIs are currently unavailable.'
                }
              />
            )}

            {entitlements && (
              <section className="rounded-xl border border-teal-200 bg-teal-50/70 p-4 text-sm text-teal-950">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <p className="font-semibold">
                    Access policy:{' '}
                    {entitlements.freeInitialAccess
                      ? 'Free initial access enabled'
                      : entitlements.effectiveAccess
                        ? 'Active entitlement access'
                        : 'Restricted'}
                  </p>
                  <span className="rounded-full bg-white px-2.5 py-0.5 text-xs font-medium text-teal-900">
                    Effective access: {entitlements.effectiveAccess ? 'Enabled' : 'Disabled'}
                  </span>
                </div>
                <p className="mt-1 text-xs text-teal-900">{entitlements.enforcementPolicy}</p>
              </section>
            )}

            {pendingCheckout && (
              <section className={panel + ' border-amber-300 bg-amber-50/40 p-6 space-y-3'}>
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div>
                    <p className="text-xs font-semibold tracking-wide text-amber-800 uppercase">
                      Pending upgrade / renewal checkout
                    </p>
                    <h2 className="mt-1 text-lg font-bold text-slate-900">
                      {pendingCheckout.planName} ({pendingCheckout.currency} {pendingCheckout.priceAmount})
                    </h2>
                    <p className="font-mono text-xs text-slate-600">{pendingCheckout.subscriptionReference}</p>
                  </div>
                  <Status value={pendingCheckout.status} />
                </div>
                {canInitiateSubscriptionPayment(pendingCheckout, canManage) && (
                  <div className="flex flex-wrap gap-3">
                    <button
                      type="button"
                      className={button + ' inline-flex items-center gap-2'}
                      disabled={paymentBusy || apiUnavailable}
                      onClick={() => void handleInitiateCheckout(pendingCheckout.id)}
                    >
                      <CreditCard size={16} aria-hidden="true" />
                      {paymentBusy ? 'Processing checkout…' : 'Pay with Razorpay (Test Mode)'}
                    </button>
                  </div>
                )}
              </section>
            )}

            <section className={panel + ' space-y-5 p-6'}>
              <div className="flex flex-wrap items-start justify-between gap-4">
                <div>
                  <h2 className="text-lg font-semibold text-slate-900">Current organization subscription</h2>
                  <p className="mt-1 text-sm text-slate-600">
                    Existing platform workflows remain accessible under the documented prototype entitlement policy. Paid plan upgrades use Razorpay Test Mode without real financial charges.
                  </p>
                </div>
                {current ? <Status value={current.status} /> : <span className="text-xs font-medium text-slate-500">Status: Free initial access</span>}
              </div>

              <dl className="grid gap-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
                <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
                  <dt className="text-xs text-slate-500">Active plan</dt>
                  <dd className="mt-1 font-semibold text-slate-900">
                    {current?.planName ?? entitlements?.planName ?? 'Free initial access'}
                  </dd>
                </div>
                <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
                  <dt className="text-xs text-slate-500">Validity period</dt>
                  <dd className="mt-1 font-medium text-slate-900">
                    {current
                      ? `${dateTime(current.startsAt)} – ${current.expiresAt ? dateTime(current.expiresAt) : 'Ongoing'}`
                      : 'Ongoing'}
                  </dd>
                </div>
                <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
                  <dt className="text-xs text-slate-500">
                    {portal === 'industry' ? 'Opportunity usage' : 'Monthly booking usage'}
                  </dt>
                  <dd className="mt-1 font-medium text-slate-900">
                    {portal === 'industry'
                      ? formatSubscriptionQuota(
                        entitlements?.usedOpportunities ?? current?.usedOpportunities,
                        entitlements?.maxOpportunities ?? current?.maxOpportunities,
                      )
                      : formatSubscriptionQuota(
                        entitlements?.usedBookingsThisMonth ?? current?.usedBookingsThisMonth,
                        entitlements?.maxBookingsPerMonth ?? current?.maxBookingsPerMonth,
                      )}
                  </dd>
                </div>
                <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
                  <dt className="text-xs text-slate-500">Staff / coordinator seats</dt>
                  <dd className="mt-1 font-medium text-slate-900">
                    {formatSubscriptionQuota(
                      entitlements?.usedStaffSeats ?? current?.usedStaffSeats,
                      entitlements?.maxStaffSeats ?? current?.maxStaffSeats,
                    )}
                  </dd>
                </div>
              </dl>

              {current && canManage && (
                <div className="flex flex-wrap gap-3">
                  <button
                    type="button"
                    disabled={apiUnavailable || busyPlanId !== null || paymentBusy}
                    className={secondary}
                    onClick={() => void handlePlanAction('RENEW', current.planId)}
                  >
                    Renew current plan
                  </button>
                  {canInitiateSubscriptionPayment(current, canManage) && (
                    <button
                      type="button"
                      disabled={apiUnavailable || paymentBusy}
                      className={button + ' inline-flex items-center gap-2'}
                      onClick={() => void handleInitiateCheckout(current.id)}
                    >
                      <CreditCard size={16} aria-hidden="true" />
                      {paymentBusy ? 'Opening checkout…' : 'Complete Razorpay test payment'}
                    </button>
                  )}
                  {current.status !== 'CANCELLED' && (
                    <button
                      type="button"
                      disabled={apiUnavailable || paymentBusy}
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
              <div>
                <h2 className="flex items-center gap-2 text-lg font-semibold text-slate-900">
                  <CreditCard size={18} className="text-teal-700" aria-hidden="true" />
                  Available subscription plans
                </h2>
                <p className="mt-1 text-xs text-slate-600">
                  Authoritative plan tiers, quotas and billing options loaded from the backend catalog.
                </p>
              </div>

              {plans.length > 0 ? (
                <div className="grid gap-4 md:grid-cols-3">
                  {plans.map(plan => {
                    const isCurrent = current?.planId === plan.id && current.status === 'ACTIVE'
                    const actionType = current ? 'UPGRADE' : 'ACTIVATE'
                    return (
                      <article key={plan.id} className="flex flex-col justify-between rounded-xl border border-slate-200 bg-slate-50 p-5">
                        <div>
                          <div className="flex items-start justify-between gap-2">
                            <h3 className="font-semibold text-slate-900">{plan.name}</h3>
                            {plan.freeTier && <Status value="ACTIVE" />}
                          </div>
                          {plan.description && (
                            <p className="mt-1 text-xs text-slate-600">{plan.description}</p>
                          )}
                          <p className="mt-2 text-xl font-bold text-slate-900">
                            {plan.freeTier ? 'Free' : `${plan.currency} ${plan.priceAmount}`}
                            <span className="text-xs font-normal text-slate-500"> / {humanize(plan.billingInterval)}</span>
                          </p>
                          <p className="mt-1 text-xs text-slate-600">
                            {portal === 'industry'
                              ? `Opportunities: ${plan.maxOpportunities ?? 'Unlimited'}`
                              : `Bookings/mo: ${plan.maxBookingsPerMonth ?? 'Unlimited'}`}{' '}
                            · Staff seats: {plan.maxStaffSeats ?? 'Unlimited'}
                          </p>
                          <ul className="mt-3 list-disc space-y-1 pl-4 text-xs text-slate-700">
                            {plan.features.map(feature => (
                              <li key={feature}>{feature}</li>
                            ))}
                          </ul>
                        </div>
                        <button
                          type="button"
                          disabled={!canManage || apiUnavailable || isCurrent || busyPlanId === plan.id || paymentBusy}
                          className={button + ' mt-4 w-full text-xs'}
                          onClick={() => void handlePlanAction(actionType, plan.id)}
                        >
                          {isCurrent
                            ? 'Current plan'
                            : busyPlanId === plan.id
                              ? 'Updating…'
                              : current
                                ? 'Upgrade to plan'
                                : 'Activate plan'}
                        </button>
                      </article>
                    )
                  })}
                </div>
              ) : (
                <div className="rounded-xl border border-dashed border-slate-300 bg-slate-50 p-8 text-center text-sm text-slate-600">
                  No subscription plans are available right now.
                </div>
              )}
            </section>

            <section className={panel + ' space-y-4 p-6'}>
              <h2 className="text-lg font-semibold text-slate-900">Subscription history</h2>
              <Table
                headers={['Reference', 'Plan', 'Status', 'Start', 'End', 'Payment ref', 'Amount']}
                empty="No subscription history has been recorded yet."
              >
                {history.map(entry => (
                  <tr key={entry.id}>
                    <td className="font-mono text-xs">{entry.subscriptionReference}</td>
                    <td className="font-medium">{entry.planName}</td>
                    <td><Status value={entry.status} /></td>
                    <td className="text-xs">{dateTime(entry.startsAt)}</td>
                    <td className="text-xs">{entry.endsAt ? dateTime(entry.endsAt) : 'Ongoing'}</td>
                    <td className="font-mono text-xs">{entry.paymentReference ?? '—'}</td>
                    <td>
                      {entry.amountPaid !== null && entry.currency
                        ? `${entry.currency} ${entry.amountPaid}`
                        : 'Free'}
                    </td>
                  </tr>
                ))}
              </Table>
            </section>

            <section className={panel + ' space-y-4 p-6'}>
              <h2 className="text-lg font-semibold text-slate-900">Subscription payment transactions (Test Mode)</h2>
              {paymentsResult?.status === 'available' ? (
                <>
                  <Table
                    headers={['Payment ref', 'Plan', 'Amount', 'Status', 'Failure / note', 'Actions']}
                    empty="No subscription payment transactions recorded yet."
                  >
                    {paymentsResult.data.items.map(tx => (
                      <tr key={tx.id}>
                        <td>
                          <p className="font-mono text-xs">{tx.paymentReference}</p>
                          <p className="text-xs text-slate-500">Attempt #{tx.attemptNumber}</p>
                        </td>
                        <td>{tx.planName}</td>
                        <td>{tx.currency} {tx.amount}</td>
                        <td><Status value={tx.paymentStatus} /></td>
                        <td className="text-xs text-slate-600">{tx.failureReason ?? tx.reconciliationReason ?? '—'}</td>
                        <td>
                          {canRetrySubscriptionPayment(tx, canManage) ? (
                            <button
                              type="button"
                              className={secondary + ' text-xs'}
                              disabled={paymentBusy}
                              onClick={() => void handleRetryPayment(tx.id)}
                            >
                              Retry payment
                            </button>
                          ) : canManage && tx.paymentStatus === 'PENDING' && tx.providerKeyId && tx.providerOrderId ? (
                            <button
                              type="button"
                              className={secondary + ' text-xs'}
                              disabled={paymentBusy}
                              onClick={() => {
                                if (mutationLockRef.current) return
                                mutationLockRef.current = true
                                setPaymentBusy(true)
                                void launchRazorpayCheckout(tx)
                              }}
                            >
                              Resume checkout
                            </button>
                          ) : (
                            <span className="text-xs text-slate-500">—</span>
                          )}
                        </td>
                      </tr>
                    ))}
                  </Table>
                  <Pagination
                    data={{
                      items: paymentsResult.data.items,
                      page: paymentsResult.data.page,
                      size: paymentsResult.data.size,
                      total: paymentsResult.data.totalElements,
                    }}
                    onPage={setPaymentsPage}
                  />
                </>
              ) : (
                <p className="text-sm text-slate-600">
                  {paymentsResult?.status === 'unavailable'
                    ? paymentsResult.reason
                    : 'Payment history unavailable.'}
                </p>
              )}
            </section>
          </div>
        </Loading>
      )}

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
