import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { CreditCard, Receipt, RefreshCw, ShieldAlert, XCircle } from 'lucide-react'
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
import { dateTime } from '../../pages/admin/adminData'
import {
  getBookingPaymentSummary,
  initiateSimulatedPayment,
  listSimulatedPayments,
  markCollegePaymentFailed,
  retrySimulatedPayment,
  verifyCollegePayment,
} from '../../services/paymentService'
import { formatApiError } from '../../services/serviceHelpers'
import { PAYMENT_STATUSES } from '../../types/booking'
import type { Booking } from '../../types/booking'
import { canInitiateSimulatedPayment } from '../../types/payment'
import type {
  BookingPaymentSummary,
  PaymentFilterParams,
  PaymentPage,
  PaymentRecord,
  PaymentServiceResult,
  PaymentVerifyInput,
} from '../../types/payment'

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
      className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950"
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
}: {
  mode: 'student' | 'college' | 'industry'
  canSettlePayments: boolean
  selectedBooking?: Booking | null
  onClearBooking?: () => void
}) {
  const [filters, setFilters] = useState<PaymentFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [acknowledged, setAcknowledged] = useState(false)
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  const [actionError, setActionError] = useState('')
  const [actionStatus, setActionStatus] = useState('')
  const [activeTransaction, setActiveTransaction] = useState<PaymentRecord | null>(null)
  const [receiptRecord, setReceiptRecord] = useState<PaymentRecord | null>(null)
  const [verifyInput, setVerifyInput] = useState<PaymentVerifyInput>({
    providerOrderId: '',
    providerPaymentId: '',
    providerSignature: '',
  })

  const paymentResult = usePaymentsData(mode, selectedBooking?.id ?? null, filters, revision)
  const serviceResponse = paymentResult.data?.list
  const bookingSummary = paymentResult.data?.bookingSummary ?? null
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const payments = pageData?.items ?? []

  const currentTransaction = activeTransaction ?? bookingSummary?.latestTransaction ?? null
  const authoritativeAllowed = bookingSummary
    ? bookingSummary.paymentAllowed
    : Boolean(selectedBooking && canInitiateSimulatedPayment(selectedBooking))
  const providerConfigured = bookingSummary ? bookingSummary.providerConfigured : true
  const initiateDisabled =
    !canSettlePayments
    || apiUnavailable
    || busy
    || !selectedBooking
    || !authoritativeAllowed
    || !providerConfigured
    || !acknowledged

  async function handleInitiateOrder(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (initiateDisabled || !selectedBooking) return
    setBusy(true)
    setActionError('')
    setActionStatus('')
    try {
      const response = await initiateSimulatedPayment(selectedBooking.id, note.trim())
      if (response.status === 'unavailable') {
        setActionError(response.reason)
        return
      }
      const record = response.data
      setActiveTransaction(record)
      setVerifyInput({
        providerOrderId: record.providerOrderId ?? '',
        providerPaymentId: '',
        providerSignature: '',
      })
      if (record.paymentStatus === 'SUCCEEDED') {
        setReceiptRecord(record)
        setActionStatus('Payment verified and settled.')
      } else {
        setActionStatus(
          `Test payment order initiated (status: ${record.paymentStatus}). Booking remains APPROVED until backend checkout verification or webhook capture completes.`,
        )
      }
      setRevision(value => value + 1)
    } catch (failure) {
      setActionError(
        formatApiError(failure, 'Payment initiation could not be completed. Review booking status and try again.'),
      )
    } finally {
      setBusy(false)
    }
  }

  async function handleVerifyCheckout(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!canSettlePayments || !currentTransaction || busy) return
    if (
      !verifyInput.providerOrderId.trim()
      || !verifyInput.providerPaymentId.trim()
      || !verifyInput.providerSignature.trim()
    ) {
      setActionError('Enter providerOrderId, providerPaymentId, and providerSignature from Razorpay Test Checkout.')
      return
    }
    setBusy(true)
    setActionError('')
    setActionStatus('')
    try {
      const verified = await verifyCollegePayment(currentTransaction.id, {
        providerOrderId: verifyInput.providerOrderId.trim(),
        providerPaymentId: verifyInput.providerPaymentId.trim(),
        providerSignature: verifyInput.providerSignature.trim(),
      })
      setActiveTransaction(verified)
      if (verified.paymentStatus === 'SUCCEEDED') {
        setReceiptRecord(verified)
        setActionStatus('Payment signature and capture verified by backend. Booking transitioned to CONFIRMED.')
      } else {
        setActionStatus(`Payment status updated: ${verified.paymentStatus}.`)
      }
      setRevision(value => value + 1)
    } catch (failure) {
      setActionError(formatApiError(failure, 'Payment verification failed. Check checkout signature and status.'))
    } finally {
      setBusy(false)
    }
  }

  async function handleMarkFailed(paymentId: number) {
    if (!canSettlePayments || busy) return
    setBusy(true)
    setActionError('')
    setActionStatus('')
    try {
      const updated = await markCollegePaymentFailed(paymentId, 'Checkout cancelled or failed by operator.')
      setActiveTransaction(updated)
      setActionStatus('Payment marked FAILED. You may initiate a retry attempt.')
      setRevision(value => value + 1)
    } catch (failure) {
      setActionError(formatApiError(failure, 'Could not mark payment as failed.'))
    } finally {
      setBusy(false)
    }
  }

  async function handleRetry(record: PaymentRecord) {
    if (!canSettlePayments || apiUnavailable || busy) return
    setBusy(true)
    setActionError('')
    setActionStatus('')
    try {
      const response = await retrySimulatedPayment(record.id, record.bookingId, note.trim())
      if (response.status === 'unavailable') {
        setActionError(response.reason)
        return
      }
      setActiveTransaction(response.data)
      setVerifyInput({
        providerOrderId: response.data.providerOrderId ?? '',
        providerPaymentId: '',
        providerSignature: '',
      })
      setActionStatus(
        `Retry payment order initiated (attempt #${response.data.attemptNumber ?? 2}, status: ${response.data.paymentStatus}). Awaiting Razorpay verification.`,
      )
      setRevision(value => value + 1)
    } catch (failure) {
      setActionError(formatApiError(failure, 'Retry failed. Please check payment status and try again.'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-6">
      <section className="flex items-start gap-3 rounded-xl border border-slate-200 bg-slate-100 p-4 text-sm text-slate-800">
        <CreditCard size={18} className="mt-0.5 shrink-0 text-teal-800" aria-hidden="true" />
        <div>
          <p className="font-semibold">College Booking Payments (Razorpay Test Mode / Prototype Settlement)</p>
          <p className="mt-1 text-slate-600">
            Paid college bookings remain <span className="font-mono">PENDING</span> until a College Administrator initiates a Razorpay Test Mode order (<span className="font-mono">rzp_test_*</span>) and the backend verifies checkout signature & server-side capture (<span className="font-mono">SUCCEEDED</span>). No real card numbers, CVV, banking credentials, or UPI PINs are stored or collected here.
          </p>
        </div>
      </section>

      {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

      {selectedBooking && (
        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                Booking payment summary
              </span>
              <h3 className="mt-2 text-lg font-semibold">{selectedBooking.opportunityTitle}</h3>
              <p className="mt-1 text-sm text-slate-600">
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

          <dl className="mt-4 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-2 lg:grid-cols-5">
            <div>
              <dt className="text-slate-500">Participants</dt>
              <dd className="mt-1 font-medium">{bookingSummary?.participantCount ?? selectedBooking.participantCount}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Per-participant fee</dt>
              <dd className="mt-1 font-medium">
                {selectedBooking.pricingType === 'FREE'
                  ? 'Free'
                  : `${bookingSummary?.currency ?? selectedBooking.currency} ${(bookingSummary?.perParticipantFee ?? selectedBooking.perParticipantFee).toLocaleString()}`}
              </dd>
            </div>
            <div>
              <dt className="text-slate-500">Total amount</dt>
              <dd className="mt-1 text-base font-bold text-slate-900">
                {selectedBooking.pricingType === 'FREE'
                  ? 'Free'
                  : `${bookingSummary?.currency ?? selectedBooking.currency} ${(bookingSummary?.totalAmount ?? selectedBooking.totalAmount).toLocaleString()}`}
              </dd>
            </div>
            <div>
              <dt className="text-slate-500">Booking status</dt>
              <dd className="mt-1"><Status value={bookingSummary?.bookingStatus ?? selectedBooking.bookingStatus} /></dd>
            </div>
            <div>
              <dt className="text-slate-500">Payment status</dt>
              <dd className="mt-1"><Status value={bookingSummary?.paymentStatus ?? selectedBooking.paymentStatus} /></dd>
            </div>
          </dl>

          {mode === 'college' && (
            <div className="mt-5 space-y-5 border-t border-slate-100 pt-4">
              {!canSettlePayments && (
                <p className="text-sm text-slate-600">
                  Payment initiation and checkout verification require College Administrator authority.
                </p>
              )}
              {selectedBooking.pricingType === 'FREE' && (
                <p className="text-sm text-slate-600">
                  This is a free exposure program; no payment settlement is required.
                </p>
              )}
              {bookingSummary && !bookingSummary.providerConfigured && (
                <PendingNotice message="Razorpay Test Mode keys (EXPOSYNC_RAZORPAY_KEY_ID / SECRET) are not configured on the backend host. Order initiation is disabled." />
              )}

              <form className="space-y-4" onSubmit={event => void handleInitiateOrder(event)}>
                <label className="block text-sm font-medium">
                  Internal accounting acknowledgement note (optional)
                  <input
                    className={field + ' mt-1'}
                    maxLength={500}
                    value={note}
                    onChange={event => setNote(event.target.value)}
                    disabled={!canSettlePayments || apiUnavailable || busy || !authoritativeAllowed || !providerConfigured}
                    placeholder="Reference note for college accounting"
                  />
                </label>
                <label className="flex items-start gap-3 text-sm">
                  <input
                    type="checkbox"
                    className="mt-1"
                    checked={acknowledged}
                    onChange={event => setAcknowledged(event.target.checked)}
                    disabled={!canSettlePayments || apiUnavailable || busy || !authoritativeAllowed || !providerConfigured}
                  />
                  <span>
                    Confirm initiation of Razorpay Test Mode checkout order for this approved college booking.
                  </span>
                </label>
                <button type="submit" className={button} disabled={initiateDisabled}>
                  {busy ? 'Initiating test order…' : 'Initiate Razorpay test payment'}
                </button>
              </form>

              {currentTransaction && currentTransaction.paymentStatus === 'INITIATED' && canSettlePayments && (
                <form
                  className="space-y-4 rounded-xl border border-slate-200 bg-slate-50 p-4"
                  onSubmit={event => void handleVerifyCheckout(event)}
                >
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <p className="text-sm font-semibold text-slate-900">
                        Verify Razorpay Test Checkout ({currentTransaction.providerOrderId ?? currentTransaction.paymentReference})
                      </p>
                      <p className="mt-1 text-xs text-slate-600">
                        Submit the Razorpay order ID, payment ID, and HMAC signature returned after Test Checkout completion to verify settlement on the backend.
                      </p>
                    </div>
                    <button
                      type="button"
                      className={secondary + ' text-xs'}
                      disabled={busy}
                      onClick={() => void handleMarkFailed(currentTransaction.id)}
                    >
                      <XCircle size={14} aria-hidden="true" />
                      Mark failed / cancel checkout
                    </button>
                  </div>
                  <div className="grid gap-3 sm:grid-cols-3">
                    <label className="block text-xs font-medium">
                      Provider Order ID *
                      <input
                        className={field + ' mt-1 font-mono text-xs'}
                        value={verifyInput.providerOrderId}
                        onChange={event =>
                          setVerifyInput(prev => ({ ...prev, providerOrderId: event.target.value }))
                        }
                        placeholder="order_test_..."
                      />
                    </label>
                    <label className="block text-xs font-medium">
                      Provider Payment ID *
                      <input
                        className={field + ' mt-1 font-mono text-xs'}
                        value={verifyInput.providerPaymentId}
                        onChange={event =>
                          setVerifyInput(prev => ({ ...prev, providerPaymentId: event.target.value }))
                        }
                        placeholder="pay_test_..."
                      />
                    </label>
                    <label className="block text-xs font-medium">
                      Provider Signature *
                      <input
                        className={field + ' mt-1 font-mono text-xs'}
                        value={verifyInput.providerSignature}
                        onChange={event =>
                          setVerifyInput(prev => ({ ...prev, providerSignature: event.target.value }))
                        }
                        placeholder="hmac_sha256_hex"
                      />
                    </label>
                  </div>
                  <button type="submit" className={button + ' text-xs'} disabled={busy}>
                    {busy ? 'Verifying…' : 'Verify checkout with backend'}
                  </button>
                </form>
              )}
            </div>
          )}
        </section>
      )}

      {actionStatus && <p role="status" className="text-sm font-medium text-teal-800">{actionStatus}</p>}
      {actionError && <p role="alert" className="text-sm text-rose-800">{actionError}</p>}

      {receiptRecord && receiptRecord.paymentStatus === 'SUCCEEDED' && (
        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <span className="inline-flex items-center gap-1.5 rounded-full bg-emerald-50 px-2.5 py-1 text-xs font-semibold text-emerald-800">
                <Receipt size={13} aria-hidden="true" />
                Verified payment receipt {receiptRecord.testMode ? '(Test Mode)' : ''}
              </span>
              <h3 className="mt-2 text-lg font-semibold">{receiptRecord.opportunityTitle}</h3>
            </div>
            <button type="button" className={secondary} onClick={() => setReceiptRecord(null)}>
              Close receipt
            </button>
          </div>
          <dl className="mt-4 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-slate-500">Transaction / Payment ref</dt>
              <dd className="mt-1 font-mono text-xs font-semibold">
                {receiptRecord.transactionReference ?? receiptRecord.paymentReference ?? '—'}
              </dd>
            </div>
            <div>
              <dt className="text-slate-500">Booking reference</dt>
              <dd className="mt-1 font-medium">{receiptRecord.bookingReference}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Settled amount</dt>
              <dd className="mt-1 font-semibold">
                {receiptRecord.currency} {receiptRecord.totalAmount.toLocaleString()}
              </dd>
            </div>
            <div>
              <dt className="text-slate-500">Settled at</dt>
              <dd className="mt-1 font-medium">
                {receiptRecord.settledAt ? dateTime(receiptRecord.settledAt) : '—'}
              </dd>
            </div>
          </dl>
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
            <tr key={item.id} className="hover:bg-slate-50">
              <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
              <td>
                <p className="font-medium">{item.opportunityTitle}</p>
                {item.failureReason && <p className="text-xs text-rose-700">{item.failureReason}</p>}
                {item.reconciliationRequired && (
                  <p className="text-xs font-medium text-amber-800">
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
                  {item.paymentStatus === 'SUCCEEDED' && (
                    <button type="button" className={secondary} onClick={() => setReceiptRecord(item)}>
                      <Receipt size={14} aria-hidden="true" />
                      Receipt
                    </button>
                  )}
                  {mode === 'college' && canSettlePayments && item.paymentStatus === 'FAILED' && (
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
