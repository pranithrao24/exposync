import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import {
  AlertTriangle,
  CreditCard,
  Eye,
  Receipt,
  RefreshCw,
  ShieldAlert,
  XCircle,
} from 'lucide-react'
import {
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
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  getBookingPaymentSummary,
  getPaymentRecord,
  initiateSimulatedPayment,
  listSimulatedPayments,
  markCollegePaymentFailed,
  retrySimulatedPayment,
  verifyCollegePayment,
} from '../../services/paymentService'
import { formatApiError } from '../../services/serviceHelpers'
import { PAYMENT_STATUSES } from '../../types/booking'
import type { Booking } from '../../types/booking'
import {
  canInitiateSimulatedPayment,
  canResumeInitiatedCheckout,
  canRetryPayment,
  mapRazorpayCallbackToVerifyInput,
  validateOrderForTestCheckout,
} from '../../types/payment'
import type {
  BookingPaymentSummary,
  PaymentFilterParams,
  PaymentPage,
  PaymentRecord,
  PaymentServiceResult,
  RazorpayCheckoutFailedPayload,
  RazorpayCheckoutSuccessPayload,
} from '../../types/payment'
import {
  openRazorpayTestCheckout,
  resetCheckoutLock,
} from '../../utils/razorpayCheckout'

const DEFAULT_FILTERS: PaymentFilterParams = {
  search: '',
  status: '',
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

function usePaymentsData(
  mode: 'student' | 'college' | 'industry',
  bookingId: number | null,
  filters: PaymentFilterParams,
  revision: number,
) {
  const [data, setData] = useState<{
    list: PaymentServiceResult<PaymentPage>
    bookingSummary: BookingPaymentSummary | null
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listSimulatedPayments(mode, filters),
      bookingId !== null
        ? getBookingPaymentSummary(mode, bookingId).catch(() => null)
        : Promise.resolve(null),
    ])
      .then(([list, bookingSummary]) => {
        if (!active) return
        setData({ list, bookingSummary })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => {
      active = false
    }
  }, [mode, bookingId, filters, revision, retryCount])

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

export default function PaymentSummaryPanel({
  mode,
  canSettlePayments,
  selectedBooking = null,
  onClearBooking,
  onPaymentUpdated,
}: {
  mode: 'student' | 'college' | 'industry'
  canSettlePayments: boolean
  selectedBooking?: Booking | null
  onClearBooking?: () => void
  onPaymentUpdated?: (record: PaymentRecord) => void
}) {
  const [filters, setFilters] = useState<PaymentFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [acknowledged, setAcknowledged] = useState(false)
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  const [busyLabel, setBusyLabel] = useState('')
  const [actionError, setActionError] = useState('')
  const [actionStatus, setActionStatus] = useState('')
  const [activeTransaction, setActiveTransaction] = useState<{
    bookingId: number
    record: PaymentRecord
  } | null>(null)
  const [detailRecord, setDetailRecord] = useState<PaymentRecord | null>(null)
  const [receiptRecord, setReceiptRecord] = useState<PaymentRecord | null>(null)

  const mountedRef = useRef(true)
  const actionLockRef = useRef(false)
  const lastCheckoutFailureRef = useRef<string | null>(null)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
      resetCheckoutLock()
    }
  }, [])

  const paymentResult = usePaymentsData(mode, selectedBooking?.id ?? null, filters, revision)
  const serviceResponse = paymentResult.data?.list
  const bookingSummary = paymentResult.data?.bookingSummary ?? null
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const payments = pageData?.items ?? []

  const scopedActiveTransaction =
    selectedBooking && activeTransaction?.bookingId === selectedBooking.id
      ? activeTransaction.record
      : null
  const currentTransaction = scopedActiveTransaction ?? bookingSummary?.latestTransaction ?? null

  const authoritativeAllowed = bookingSummary
    ? bookingSummary.paymentAllowed
    : Boolean(selectedBooking && canInitiateSimulatedPayment(selectedBooking))
  const providerConfigured = bookingSummary ? bookingSummary.providerConfigured : true
  const effectiveBookingStatus = bookingSummary?.bookingStatus ?? selectedBooking?.bookingStatus
  const canResume = canResumeInitiatedCheckout(
    currentTransaction,
    effectiveBookingStatus,
    canSettlePayments && mode === 'college',
  )
  const initiateDisabled =
    !canSettlePayments
    || mode !== 'college'
    || apiUnavailable
    || busy
    || !selectedBooking
    || !authoritativeAllowed
    || !providerConfigured
    || !acknowledged

  function applyUpdatedTransaction(record: PaymentRecord) {
    setActiveTransaction({ bookingId: record.bookingId, record })
    if (record.paymentStatus === 'SUCCEEDED') {
      setReceiptRecord(record)
    }
    setRevision(value => value + 1)
    onPaymentUpdated?.(record)
  }

  async function submitBackendVerification(
    paymentId: number,
    payload: RazorpayCheckoutSuccessPayload,
  ) {
    const mapped = mapRazorpayCallbackToVerifyInput(payload)
    if (!mapped) {
      if (mountedRef.current) {
        setActionError('Checkout callback omitted required Razorpay verification fields.')
      }
      return
    }

    actionLockRef.current = true
    if (mountedRef.current) {
      setBusy(true)
      setBusyLabel('Verifying signature and capture with backend…')
      setActionError('')
    }
    try {
      const verified = await verifyCollegePayment(paymentId, mapped)
      if (!mountedRef.current) return
      applyUpdatedTransaction(verified)
      if (verified.paymentStatus === 'SUCCEEDED') {
        if (verified.reconciliationRequired) {
          setActionStatus(
            verified.reconciliationReason
              ?? 'Payment succeeded, but booking confirmation was skipped for reconciliation because the booking was no longer APPROVED.',
          )
        } else {
          setActionStatus(
            'Payment signature and capture verified by backend. Booking transitioned to CONFIRMED.',
          )
        }
      } else {
        setActionStatus(`Backend updated transaction status to ${verified.paymentStatus}.`)
      }
    } catch (failure) {
      if (!mountedRef.current) return
      setActionError(
        formatApiError(
          failure,
          'Backend payment verification failed. Pending transaction was not marked settled.',
        ),
      )
      setRevision(value => value + 1)
    } finally {
      actionLockRef.current = false
      if (mountedRef.current) {
        setBusy(false)
        setBusyLabel('')
      }
    }
  }

  async function recordCheckoutFailure(paymentId: number, reason: string, prefixNotice?: string) {
    if (actionLockRef.current) return
    actionLockRef.current = true
    if (mountedRef.current) {
      setBusy(true)
      setBusyLabel('Reconciling payment status with backend…')
      setActionError('')
    }
    try {
      const updated = await markCollegePaymentFailed(paymentId, reason)
      if (!mountedRef.current) return
      applyUpdatedTransaction(updated)
      if (updated.paymentStatus === 'SUCCEEDED') {
        setActionStatus(
          updated.reconciliationReason
            ?? 'Backend reconciled a captured Razorpay payment and marked this booking SUCCEEDED.',
        )
      } else {
        setActionStatus(
          prefixNotice
            ?? 'Payment attempt marked FAILED on backend. You can initiate a retry when ready.',
        )
      }
    } catch (failure) {
      if (!mountedRef.current) return
      setActionError(formatApiError(failure, 'Could not record payment failure with backend.'))
      setRevision(value => value + 1)
    } finally {
      actionLockRef.current = false
      if (mountedRef.current) {
        setBusy(false)
        setBusyLabel('')
      }
    }
  }

  async function launchRazorpayCheckout(record: PaymentRecord) {
    const orderError = validateOrderForTestCheckout(record)
    if (orderError) {
      setActionError(orderError)
      return
    }

    lastCheckoutFailureRef.current = null
    setActionError('')
    setActionStatus('Opening official Razorpay Test Checkout…')
    try {
      await openRazorpayTestCheckout(record, {
        onSuccess: payload => {
          lastCheckoutFailureRef.current = null
          void submitBackendVerification(record.id, payload)
        },
        onFailed: (payload: RazorpayCheckoutFailedPayload) => {
          const message =
            payload.error?.description?.trim()
            || payload.error?.reason?.trim()
            || 'Razorpay Test Checkout reported a payment failure.'
          lastCheckoutFailureRef.current = message
          if (mountedRef.current) {
            setActionError(message)
          }
        },
        onDismiss: () => {
          if (!mountedRef.current) return
          const recordedError = lastCheckoutFailureRef.current
          lastCheckoutFailureRef.current = null
          if (recordedError) {
            void recordCheckoutFailure(
              record.id,
              recordedError,
              'Payment failed during checkout and was reconciled cleanly with backend.',
            )
            return
          }
          // Per checkout lifecycle contract: simple dismissal keeps order INITIATED for safe resume or explicit failure.
          setActionStatus(
            `Razorpay Checkout closed before completion. Order ${record.providerOrderId} remains INITIATED so you can resume or reconcile safely.`,
          )
          setRevision(value => value + 1)
        },
      })
    } catch (failure) {
      if (!mountedRef.current) return
      setActionError(
        formatApiError(
          failure,
          'Could not open Razorpay Test Checkout. Your initiated order remains available to resume.',
        ),
      )
      setActionStatus('')
    }
  }

  async function handleInitiateOrder(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (initiateDisabled || !selectedBooking || actionLockRef.current) return
    actionLockRef.current = true
    setBusy(true)
    setBusyLabel('Creating Razorpay test order…')
    setActionError('')
    setActionStatus('')
    let initiatedRecord: PaymentRecord | null = null
    try {
      const response = await initiateSimulatedPayment(selectedBooking.id, note.trim())
      if (!mountedRef.current) return
      if (response.status === 'unavailable') {
        setActionError(response.reason)
        return
      }
      initiatedRecord = response.data
      applyUpdatedTransaction(initiatedRecord)
      setActionStatus(
        `Order ${initiatedRecord.providerOrderId ?? initiatedRecord.paymentReference} initiated in Test Mode.`,
      )
    } catch (failure) {
      if (!mountedRef.current) return
      setActionError(
        formatApiError(
          failure,
          'Payment initiation could not be completed. Review booking status and try again.',
        ),
      )
    } finally {
      actionLockRef.current = false
      if (mountedRef.current) {
        setBusy(false)
        setBusyLabel('')
      }
    }

    if (initiatedRecord && mountedRef.current && initiatedRecord.paymentStatus === 'INITIATED') {
      await launchRazorpayCheckout(initiatedRecord)
    }
  }

  async function handleRetry(record: PaymentRecord) {
    if (!canSettlePayments || mode !== 'college' || apiUnavailable || busy || actionLockRef.current) return
    actionLockRef.current = true
    setBusy(true)
    setBusyLabel('Creating retry test order…')
    setActionError('')
    setActionStatus('')
    let retryRecord: PaymentRecord | null = null
    try {
      const response = await retrySimulatedPayment(record.id, record.bookingId, note.trim())
      if (!mountedRef.current) return
      if (response.status === 'unavailable') {
        setActionError(response.reason)
        return
      }
      retryRecord = response.data
      applyUpdatedTransaction(retryRecord)
      setActionStatus(
        `Retry attempt #${retryRecord.attemptNumber ?? 2} initiated (order ${retryRecord.providerOrderId ?? ''}).`,
      )
    } catch (failure) {
      if (!mountedRef.current) return
      setActionError(formatApiError(failure, 'Retry failed. Check backend reconciliation status and try again.'))
    } finally {
      actionLockRef.current = false
      if (mountedRef.current) {
        setBusy(false)
        setBusyLabel('')
      }
    }

    if (retryRecord && mountedRef.current && retryRecord.paymentStatus === 'INITIATED') {
      await launchRazorpayCheckout(retryRecord)
    }
  }

  async function openTransactionDetail(item: PaymentRecord) {
    setDetailRecord(item)
    if (mode === 'student') return
    try {
      const fresh = await getPaymentRecord(mode, item.id)
      if (mountedRef.current) {
        setDetailRecord(fresh)
      }
    } catch {
      // Preserve loaded row if detail refresh fails.
    }
  }

  return (
    <div className="space-y-6">
      <section className="flex items-start gap-3 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-primary)]">
        <CreditCard size={18} className="mt-0.5 shrink-0 text-[var(--accent-primary)]" aria-hidden="true" />
        <div>
          <p className="font-semibold">Booking Payments (Razorpay Test Mode)</p>
          <p className="mt-1 text-[var(--text-muted)]">
            Authorized College Administrators initiate backend-verified Razorpay Test Mode orders (<span className="font-mono">rzp_test_*</span>) for approved paid bookings. Orders stay <span className="font-mono">INITIATED</span> until the backend verifies both cryptographic signature and upstream capture (<span className="font-mono">SUCCEEDED</span>). No real card details, CVVs, or UPI PINs are stored by ExpoSync.
          </p>
        </div>
      </section>

      {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

      {selectedBooking && (
        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <span className="inline-block rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                Booking payment summary
              </span>
              <h3 className="mt-2 text-lg font-semibold">{selectedBooking.opportunityTitle}</h3>
              <p className="mt-1 text-sm text-[var(--text-muted)]">
                Booking reference: {selectedBooking.bookingReference} ·{' '}
                {selectedBooking.industryName ?? `Industry #${selectedBooking.industryId}`}
              </p>
            </div>
            {onClearBooking && (
              <button type="button" className={secondary} onClick={onClearBooking}>
                Clear selection
              </button>
            )}
          </div>

          <dl className="mt-4 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-5">
            <div>
              <dt className="text-[var(--text-muted)]">Participants</dt>
              <dd className="mt-1 font-medium">{bookingSummary?.participantCount ?? selectedBooking.participantCount}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Per-participant fee</dt>
              <dd className="mt-1 font-medium">
                {(bookingSummary?.pricingType ?? selectedBooking.pricingType) === 'FREE'
                  ? 'Free'
                  : `${bookingSummary?.currency ?? selectedBooking.currency} ${(bookingSummary?.perParticipantFee ?? selectedBooking.perParticipantFee).toLocaleString()}`}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Authoritative payable</dt>
              <dd className="mt-1 text-base font-bold text-[var(--text-primary)]">
                {(bookingSummary?.pricingType ?? selectedBooking.pricingType) === 'FREE'
                  ? 'Free'
                  : `${bookingSummary?.currency ?? selectedBooking.currency} ${(bookingSummary?.totalAmount ?? selectedBooking.totalAmount).toLocaleString()}`}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Booking status</dt>
              <dd className="mt-1"><Status value={bookingSummary?.bookingStatus ?? selectedBooking.bookingStatus} /></dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Payment status</dt>
              <dd className="mt-1"><Status value={bookingSummary?.paymentStatus ?? selectedBooking.paymentStatus} /></dd>
            </div>
          </dl>

          {mode === 'college' && (
            <div className="mt-5 space-y-5 border-t border-[var(--border-subtle)] pt-4">
              {!canSettlePayments && (
                <p className="text-sm text-[var(--text-muted)]">
                  Faculty Coordinators have read-only payment visibility. Payment initiation, checkout, and retry require College Administrator authority.
                </p>
              )}

              {(bookingSummary?.pricingType ?? selectedBooking.pricingType) === 'FREE' && (
                <p className="text-sm text-[var(--text-muted)]">
                  This is a free exposure program; no payment or checkout action is required.
                </p>
              )}

              {bookingSummary && !bookingSummary.providerConfigured && (
                <PendingNotice message="Razorpay Test Mode keys (EXPOSYNC_RAZORPAY_KEY_ID / SECRET) are not configured on the backend host. Test Checkout is disabled." />
              )}

              {currentTransaction?.reconciliationRequired && (
                <div role="alert" className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]">
                  <AlertTriangle size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
                  <p>
                    {currentTransaction.reconciliationReason
                      ?? 'Payment settled while the booking was no longer APPROVED. Reconcile manually before retrying.'}
                  </p>
                </div>
              )}

              {canSettlePayments && canResume && currentTransaction && (
                <div className="space-y-3 rounded-xl border border-[var(--border-gold)]/50 bg-[#B68B35]/15/70 p-4 text-sm">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <p className="font-semibold text-[var(--text-primary)]">
                        Initiated test order awaiting verification ({currentTransaction.paymentReference})
                      </p>
                      <p className="mt-1 text-xs text-[var(--accent-primary)]">
                        Order <span className="font-mono">{currentTransaction.providerOrderId}</span> · Amount{' '}
                        {currentTransaction.currency} {currentTransaction.totalAmount.toLocaleString()} · Order creation does not mark the booking settled until backend verification succeeds.
                      </p>
                    </div>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <button
                      type="button"
                      className={button}
                      disabled={busy || apiUnavailable}
                      onClick={() => void launchRazorpayCheckout(currentTransaction)}
                    >
                      <CreditCard size={15} aria-hidden="true" />
                      {busy ? busyLabel || 'Processing…' : 'Resume Razorpay Test Checkout'}
                    </button>
                    <button
                      type="button"
                      className={secondary}
                      disabled={busy || apiUnavailable}
                      onClick={() =>
                        void recordCheckoutFailure(
                          currentTransaction.id,
                          'Payment attempt cancelled before Razorpay completion.',
                        )
                      }
                    >
                      <XCircle size={15} aria-hidden="true" />
                      Cancel / reconcile attempt
                    </button>
                  </div>
                </div>
              )}

              {canSettlePayments
                && currentTransaction?.paymentStatus === 'FAILED'
                && canRetryPayment(
                  { ...currentTransaction, bookingStatus: effectiveBookingStatus },
                  canSettlePayments,
                ) && (
                <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
                  <div>
                    <p className="font-semibold">Latest payment attempt failed</p>
                    <p className="mt-0.5 text-xs">
                      {currentTransaction.failureReason ?? 'Previous Razorpay checkout attempt did not succeed.'}
                    </p>
                  </div>
                  <button
                    type="button"
                    className={button}
                    disabled={busy || apiUnavailable || !providerConfigured}
                    onClick={() => void handleRetry(currentTransaction)}
                  >
                    <RefreshCw size={15} aria-hidden="true" />
                    {busy ? busyLabel || 'Retrying…' : 'Retry payment (Test Mode)'}
                  </button>
                </div>
              )}

              {canSettlePayments && !canResume && authoritativeAllowed && providerConfigured && (
                <form className="space-y-4" onSubmit={event => void handleInitiateOrder(event)}>
                  <label className="block text-sm font-medium">
                    Internal accounting acknowledgement note (optional)
                    <input
                      className={field + ' mt-1'}
                      maxLength={500}
                      value={note}
                      onChange={event => setNote(event.target.value)}
                      disabled={busy || apiUnavailable}
                      placeholder="Reference note for college accounting"
                    />
                  </label>
                  <label className="flex items-start gap-3 text-sm">
                    <input
                      type="checkbox"
                      className="mt-1"
                      checked={acknowledged}
                      onChange={event => setAcknowledged(event.target.checked)}
                      disabled={busy || apiUnavailable}
                    />
                    <span>
                      Initiate a Razorpay Test Mode order (<span className="font-mono">rzp_test_*</span>) and verify settlement via backend signature check.
                    </span>
                  </label>
                  <button type="submit" className={button} disabled={initiateDisabled}>
                    <CreditCard size={15} aria-hidden="true" />
                    {busy ? busyLabel || 'Initiating…' : 'Pay with Razorpay (Test Mode)'}
                  </button>
                </form>
              )}
            </div>
          )}
        </section>
      )}

      {actionStatus && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{actionStatus}</p>}
      {actionError && <p role="alert" className="text-sm text-[var(--status-error-text)]">{actionError}</p>}

      {receiptRecord && receiptRecord.paymentStatus === 'SUCCEEDED' && (
        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <span className="inline-flex items-center gap-1.5 rounded-full bg-[var(--status-success-bg)] px-2.5 py-1 text-xs font-semibold text-[var(--status-success-text)]">
                <Receipt size={13} aria-hidden="true" />
                Verified payment receipt {receiptRecord.testMode ? '(Test Mode)' : ''}
              </span>
              <h3 className="mt-2 text-lg font-semibold">{receiptRecord.opportunityTitle}</h3>
              <p className="mt-1 text-xs text-[var(--text-muted)]">
                {receiptRecord.industryName ?? 'Host industry'}
                {receiptRecord.collegeName ? ` · ${receiptRecord.collegeName}` : ''}
              </p>
            </div>
            <button type="button" className={secondary} onClick={() => setReceiptRecord(null)}>
              Close receipt
            </button>
          </div>
          <dl className="mt-4 grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-[var(--text-muted)]">Transaction / Payment ref</dt>
              <dd className="mt-1 font-mono text-xs font-semibold">
                {receiptRecord.transactionReference ?? receiptRecord.paymentReference ?? '—'}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Booking reference</dt>
              <dd className="mt-1 font-medium">{receiptRecord.bookingReference}</dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Verified amount</dt>
              <dd className="mt-1 font-semibold">
                {receiptRecord.currency} {receiptRecord.totalAmount.toLocaleString()} ({receiptRecord.participantCount} participants)
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Settled at</dt>
              <dd className="mt-1 font-medium">
                {receiptRecord.settledAt ? dateTime(receiptRecord.settledAt) : '—'}
              </dd>
            </div>
          </dl>
          <p className="mt-4 border-t border-[var(--border-subtle)] pt-3 text-xs text-[var(--text-muted)]">
            Receipt summary reflects backend-verified settlement values only. Tax invoices and downloadable PDF receipts are not generated in Test Mode.
          </p>
        </section>
      )}

      {detailRecord && (
        <section className={panel + ' space-y-4 p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <Status value={detailRecord.paymentStatus} />
                {detailRecord.bookingStatus && <Status value={detailRecord.bookingStatus} />}
                {detailRecord.testMode && (
                  <span className="rounded-full bg-[var(--bg-surface-secondary)] px-2.5 py-0.5 text-xs font-medium text-[var(--text-secondary)]">
                    Razorpay Test Mode
                  </span>
                )}
              </div>
              <h3 className="mt-2 text-lg font-semibold">
                {detailRecord.opportunityTitle} · {detailRecord.bookingReference}
              </h3>
            </div>
            <button type="button" className={secondary} onClick={() => setDetailRecord(null)}>
              Close details
            </button>
          </div>

          <dl className="grid gap-4 border-t border-[var(--border-subtle)] pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-[var(--text-muted)]">Payment reference</dt>
              <dd className="mt-1 font-mono text-xs font-semibold">
                {detailRecord.paymentReference ?? detailRecord.transactionReference ?? '—'}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Order / Provider ID</dt>
              <dd className="mt-1 font-mono text-xs">
                {detailRecord.providerOrderId ?? 'Redacted / N/A'}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Amount</dt>
              <dd className="mt-1 font-semibold">
                {detailRecord.currency} {detailRecord.totalAmount.toLocaleString()}
              </dd>
            </div>
            <div>
              <dt className="text-[var(--text-muted)]">Created / Settled</dt>
              <dd className="mt-1">
                {dateTime(detailRecord.createdAt)}
                {detailRecord.settledAt ? ` → Settled ${dateTime(detailRecord.settledAt)}` : ''}
              </dd>
            </div>
          </dl>

          {!!detailRecord.attempts?.length && (
            <div className="space-y-2 border-t border-[var(--border-subtle)] pt-4">
              <h4 className="text-sm font-semibold text-[var(--text-primary)]">Attempt history</h4>
              <Table headers={['Attempt', 'Event', 'Status', 'Order ID', 'Details', 'Time']} empty="">
                {detailRecord.attempts.map(entry => (
                  <tr key={entry.id}>
                    <td>#{entry.attemptNumber}</td>
                    <td>{humanize(entry.eventType)}</td>
                    <td><Status value={entry.status} /></td>
                    <td className="font-mono text-xs">{entry.providerOrderId ?? '—'}</td>
                    <td>{entry.details ?? '—'}</td>
                    <td className="whitespace-nowrap">{dateTime(entry.occurredAt)}</td>
                  </tr>
                ))}
              </Table>
            </div>
          )}
        </section>
      )}

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        <SelectFilter
          label="Payment status"
          value={filters.status}
          options={PAYMENT_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, status: value, page: 0 }))}
        />
        {(filters.search || filters.status) && (
          <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
            Reset filters
          </button>
        )}
      </Filters>

      <Loading result={paymentResult}>
        <Table
          headers={['Booking ref', 'Opportunity', 'Participants', 'Amount', 'Status', 'Transaction ref', 'Actions']}
          empty={
            apiUnavailable
              ? 'No payment records can be loaded yet.'
              : 'No payment records match these filters.'
          }
        >
          {!!payments.length && payments.map(item => (
            <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
              <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
              <td>
                <p className="font-medium">{item.opportunityTitle}</p>
                {item.failureReason && <p className="text-xs text-[var(--status-error-text)]">{item.failureReason}</p>}
                {item.reconciliationRequired && (
                  <p className="text-xs font-medium text-[var(--status-warning-text)]">
                    Reconciliation flagged{item.reconciliationReason ? `: ${item.reconciliationReason}` : ''}
                  </p>
                )}
              </td>
              <td>{item.participantCount}</td>
              <td>{item.totalAmount === 0 ? 'Free' : `${item.currency} ${item.totalAmount.toLocaleString()}`}</td>
              <td><Status value={item.paymentStatus} /></td>
              <td className="font-mono text-xs">
                {item.transactionReference ?? item.paymentReference ?? '—'}
              </td>
              <td>
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    className={secondary}
                    onClick={() => void openTransactionDetail(item)}
                  >
                    <Eye size={14} aria-hidden="true" />
                    Details
                  </button>
                  {item.paymentStatus === 'SUCCEEDED' && (
                    <button type="button" className={secondary} onClick={() => setReceiptRecord(item)}>
                      <Receipt size={14} aria-hidden="true" />
                      Receipt
                    </button>
                  )}
                  {mode === 'college'
                    && canResumeInitiatedCheckout(item, item.bookingStatus, canSettlePayments) && (
                    <button
                      type="button"
                      className={button}
                      disabled={apiUnavailable || busy}
                      onClick={() => void launchRazorpayCheckout(item)}
                    >
                      <CreditCard size={14} aria-hidden="true" />
                      Resume Checkout
                    </button>
                  )}
                  {mode === 'college' && canRetryPayment(item, canSettlePayments) && (
                    <button
                      type="button"
                      className={secondary}
                      disabled={apiUnavailable || busy}
                      onClick={() => void handleRetry(item)}
                    >
                      <RefreshCw size={14} aria-hidden="true" />
                      Retry
                    </button>
                  )}
                </div>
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
    </div>
  )
}
