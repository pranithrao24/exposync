import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { CreditCard, Receipt, RefreshCw, ShieldAlert } from 'lucide-react'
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
  initiateSimulatedPayment,
  listSimulatedPayments,
  retrySimulatedPayment,
} from '../../services/paymentService'
import { PAYMENT_STATUSES } from '../../types/booking'
import type { Booking } from '../../types/booking'
import { canInitiateSimulatedPayment } from '../../types/payment'
import type {
  PaymentFilterParams,
  PaymentPage,
  PaymentServiceResult,
  SimulatedPaymentRecord,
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
  mode: 'student' | 'college',
  filters: PaymentFilterParams,
  revision: number,
) {
  const [data, setData] = useState<PaymentServiceResult<PaymentPage> | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listSimulatedPayments(mode, filters)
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
  }, [mode, filters, revision, retryCount])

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
  mode: 'student' | 'college'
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
  const [actionSuccess, setActionSuccess] = useState('')
  const [receiptRecord, setReceiptRecord] = useState<SimulatedPaymentRecord | null>(null)

  const paymentResult = usePaymentsData(mode, filters, revision)
  const serviceResponse = paymentResult.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const payments = pageData?.items ?? []

  const bookingEligible = Boolean(selectedBooking && canInitiateSimulatedPayment(selectedBooking))
  const settleDisabled =
    !canSettlePayments
    || apiUnavailable
    || busy
    || !selectedBooking
    || !bookingEligible
    || !acknowledged

  async function handleSimulatePayment(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (settleDisabled || !selectedBooking) return
    setBusy(true)
    setActionError('')
    setActionSuccess('')
    try {
      const response = await initiateSimulatedPayment(selectedBooking.id, note.trim())
      if (response.status === 'unavailable') {
        setActionError(response.reason)
        return
      }
      setReceiptRecord(response.data)
      setActionSuccess('Simulated payment recorded.')
      setRevision(value => value + 1)
    } catch {
      setActionError('Simulated payment could not be processed. Review the booking status and try again.')
    } finally {
      setBusy(false)
    }
  }

  async function handleRetry(record: SimulatedPaymentRecord) {
    if (!canSettlePayments || apiUnavailable || busy) return
    setBusy(true)
    setActionError('')
    setActionSuccess('')
    try {
      const response = await retrySimulatedPayment(record.id, record.bookingId)
      if (response.status === 'unavailable') {
        setActionError(response.reason)
        return
      }
      setReceiptRecord(response.data)
      setActionSuccess('Simulated payment retry completed.')
      setRevision(value => value + 1)
    } catch {
      setActionError('Retry failed. Please check payment status and try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-6">
      <section className="flex items-start gap-3 rounded-xl border border-slate-200 bg-slate-100 p-4 text-sm text-slate-800">
        <CreditCard size={18} className="mt-0.5 shrink-0 text-teal-800" aria-hidden="true" />
        <div>
          <p className="font-semibold">Simulated College-Managed Payments (Prototype)</p>
          <p className="mt-1 text-slate-600">
            ExpoSync supports free and paid programs with college-managed simulated settlements initially. No real card numbers, CVV, banking credentials, or UPI PINs are collected.
          </p>
        </div>
      </section>

      {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

      {selectedBooking && (
        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <span className="inline-block rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                Simulated payment summary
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
              <dd className="mt-1 font-medium">{selectedBooking.participantCount}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Per-participant fee</dt>
              <dd className="mt-1 font-medium">
                {selectedBooking.pricingType === 'FREE'
                  ? 'Free'
                  : `${selectedBooking.currency} ${selectedBooking.perParticipantFee.toLocaleString()}`}
              </dd>
            </div>
            <div>
              <dt className="text-slate-500">Total amount</dt>
              <dd className="mt-1 text-base font-bold text-slate-900">
                {selectedBooking.pricingType === 'FREE'
                  ? 'Free'
                  : `${selectedBooking.currency} ${selectedBooking.totalAmount.toLocaleString()}`}
              </dd>
            </div>
            <div>
              <dt className="text-slate-500">Booking status</dt>
              <dd className="mt-1"><Status value={selectedBooking.bookingStatus} /></dd>
            </div>
            <div>
              <dt className="text-slate-500">Payment status</dt>
              <dd className="mt-1"><Status value={selectedBooking.paymentStatus} /></dd>
            </div>
          </dl>

          {mode === 'college' && (
            <form className="mt-5 space-y-4 border-t border-slate-100 pt-4" onSubmit={event => void handleSimulatePayment(event)}>
              {!canSettlePayments && (
                <p className="text-sm text-slate-600">
                  Simulated payment settlement requires College Administrator authority.
                </p>
              )}
              {selectedBooking.pricingType === 'FREE' && (
                <p className="text-sm text-slate-600">
                  This is a free exposure program; no simulated payment settlement is required.
                </p>
              )}
              <label className="block text-sm font-medium">
                Internal settlement note (optional)
                <input
                  className={field + ' mt-1'}
                  maxLength={250}
                  value={note}
                  onChange={event => setNote(event.target.value)}
                  disabled={!canSettlePayments || apiUnavailable || busy || !bookingEligible}
                  placeholder="Reference note for college accounting"
                />
              </label>
              <label className="flex items-start gap-3 text-sm">
                <input
                  type="checkbox"
                  className="mt-1"
                  checked={acknowledged}
                  onChange={event => setAcknowledged(event.target.checked)}
                  disabled={!canSettlePayments || apiUnavailable || busy || !bookingEligible}
                />
                <span>
                  Confirm simulated college-managed settlement for this booking (prototype mode; no real financial transaction).
                </span>
              </label>
              <div className="flex flex-wrap items-center gap-3">
                <button type="submit" className={button} disabled={settleDisabled}>
                  {busy ? 'Recording simulated payment…' : 'Confirm simulated payment'}
                </button>
                {apiUnavailable && (
                  <span className="text-xs text-slate-600">
                    Disabled until the Simulated Payment API is implemented.
                  </span>
                )}
              </div>
            </form>
          )}
        </section>
      )}

      {actionSuccess && <p role="status" className="text-sm font-medium text-teal-800">{actionSuccess}</p>}
      {actionError && <p role="alert" className="text-sm text-rose-800">{actionError}</p>}

      {receiptRecord && receiptRecord.paymentStatus === 'SUCCEEDED' && receiptRecord.transactionReference && (
        <section className={panel + ' p-6'}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <span className="inline-flex items-center gap-1.5 rounded-full bg-emerald-50 px-2.5 py-1 text-xs font-semibold text-emerald-800">
                <Receipt size={13} aria-hidden="true" />
                Simulated payment receipt
              </span>
              <h3 className="mt-2 text-lg font-semibold">{receiptRecord.opportunityTitle}</h3>
            </div>
            <button type="button" className={secondary} onClick={() => setReceiptRecord(null)}>
              Close receipt
            </button>
          </div>
          <dl className="mt-4 grid gap-4 border-t border-slate-100 pt-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <dt className="text-slate-500">Transaction reference</dt>
              <dd className="mt-1 font-mono text-xs font-semibold">{receiptRecord.transactionReference}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Booking reference</dt>
              <dd className="mt-1 font-medium">{receiptRecord.bookingReference}</dd>
            </div>
            <div>
              <dt className="text-slate-500">Simulated amount</dt>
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
              ? 'No payment records can be loaded yet. Simulated settlement history and receipts will appear here once Developer 1 implements the Payment APIs.'
              : 'No payment records match these filters.'
          }
        >
          {!!payments.length && payments.map(item => (
            <tr key={item.id} className="hover:bg-slate-50">
              <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
              <td>
                <p className="font-medium">{item.opportunityTitle}</p>
                {item.failureReason && <p className="text-xs text-rose-700">{item.failureReason}</p>}
              </td>
              <td>{item.participantCount}</td>
              <td>{item.totalAmount === 0 ? 'Free' : `${item.currency} ${item.totalAmount.toLocaleString()}`}</td>
              <td><Status value={item.paymentStatus} /></td>
              <td className="font-mono text-xs">{item.transactionReference ?? '—'}</td>
              <td>
                <div className="flex flex-wrap gap-2">
                  {item.paymentStatus === 'SUCCEEDED' && item.transactionReference && (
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
