import { lazy, useEffect, useState } from 'react'
import { ArrowLeft, CheckCircle2, CreditCard, ShieldAlert, XCircle } from 'lucide-react'
import { RouteLoadGuard } from '../RouteLoadGuard'
import {
  ActionDialog,
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  button,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import type { Action } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  cancelBooking,
  confirmIndustryBooking,
  decideIndustryBooking,
  getIndustryBooking,
  listIndustryBookings,
} from '../../services/bookingService'
import { formatApiError } from '../../services/serviceHelpers'
import { BOOKING_STATUSES, PAYMENT_STATUSES } from '../../types/booking'
import type {
  Booking,
  BookingFilterParams,
  BookingPage,
  BookingServiceResult,
} from '../../types/booking'
import { EXPOSURE_TYPES, exposureTypeLabel } from '../../types/opportunity'
import BookingConfirmationView from './BookingConfirmationView'

const PaymentSummaryPanel = lazy(() => import('../payments/PaymentSummaryPanel'))

const DEFAULT_FILTERS: BookingFilterParams = {
  search: '',
  exposureType: '',
  bookingStatus: '',
  paymentStatus: '',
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

function useIndustryBookings(filters: BookingFilterParams, revision: number) {
  const [data, setData] = useState<BookingServiceResult<BookingPage> | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listIndustryBookings(filters)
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
  }, [filters, revision, retryCount])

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

export default function IndustryBookingPanel({
  canManage,
  onOpenAttendance,
}: {
  canManage: boolean
  onOpenAttendance?: (booking: Booking) => void
}) {
  const [filters, setFilters] = useState<BookingFilterParams>(DEFAULT_FILTERS)
  const [tab, setTab] = useState<'bookings' | 'payments'>('bookings')
  const [revision, setRevision] = useState(0)
  const [selectedBooking, setSelectedBooking] = useState<Booking | null>(null)
  const [paymentBooking, setPaymentBooking] = useState<Booking | null>(null)
  const [dialogAction, setDialogAction] = useState<Action | null>(null)
  const [notice, setNotice] = useState('')

  const state = useIndustryBookings(filters, revision)
  const serviceResponse = state.data
  const apiUnavailable = serviceResponse?.status === 'unavailable'
  const pageData = serviceResponse?.status === 'available' ? serviceResponse.data : null
  const bookings = pageData?.items ?? []

  async function openBookingDetails(item: Booking) {
    setSelectedBooking(item)
    setNotice('')
    try {
      const fresh = await getIndustryBooking(item.id)
      setSelectedBooking(fresh)
    } catch (failure) {
      setNotice(formatApiError(failure, 'Loaded cached booking details.'))
    }
  }

  if (selectedBooking) {
    const canApprove =
      canManage && selectedBooking.bookingStatus === 'REQUESTED' && !apiUnavailable
    const canConfirm =
      canManage
      && ['REQUESTED', 'APPROVED'].includes(selectedBooking.bookingStatus)
      && (selectedBooking.pricingType === 'FREE' || selectedBooking.paymentStatus === 'SUCCEEDED')
      && !apiUnavailable
    const canReject =
      canManage && ['REQUESTED', 'APPROVED'].includes(selectedBooking.bookingStatus) && !apiUnavailable
    const canCancel =
      canManage
      && ['REQUESTED', 'APPROVED', 'CONFIRMED'].includes(selectedBooking.bookingStatus)
      && !apiUnavailable
    const awaitingPaymentForConfirm =
      selectedBooking.pricingType === 'PAID'
      && selectedBooking.bookingStatus === 'APPROVED'
      && selectedBooking.paymentStatus !== 'SUCCEEDED'

    return (
      <div className="space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <button type="button" className={secondary} onClick={() => setSelectedBooking(null)}>
            <ArrowLeft size={16} aria-hidden="true" />
            Back to incoming bookings
          </button>
          {selectedBooking.pricingType === 'PAID' && (
            <button
              type="button"
              className={secondary}
              onClick={() => {
                setPaymentBooking(selectedBooking)
                setSelectedBooking(null)
                setTab('payments')
              }}
            >
              <CreditCard size={16} aria-hidden="true" />
              Payment details
            </button>
          )}
        </div>

        {!canManage && (
          <PendingNotice message="Only Industry Administrators can confirm or cancel incoming college bookings." />
        )}

        {awaitingPaymentForConfirm && (
          <PendingNotice message="This paid booking is APPROVED and awaits verified payment settlement (paymentStatus: SUCCEEDED) before confirmation." />
        )}

        <section className={panel + ' flex flex-wrap items-center justify-between gap-4 p-5'}>
          <div className="text-sm">
            <p className="font-semibold text-[var(--text-primary)]">Session capacity & status</p>
            <p className="mt-1 text-[var(--text-muted)]">
              {selectedBooking.sessionCapacity !== null && selectedBooking.sessionBookedCount !== null
                ? `${selectedBooking.sessionBookedCount}/${selectedBooking.sessionCapacity} seats booked`
                : `${selectedBooking.participantCount} participants in this booking`}
            </p>
          </div>
          {canManage && (
            <div className="flex flex-wrap gap-2">
              {canApprove && (
                <button
                  type="button"
                  className={secondary}
                  onClick={() =>
                    setDialogAction({
                      title: 'Approve incoming booking',
                      description: `Approve booking ${selectedBooking.bookingReference} (seats remain reserved).`,
                      run: async remarks => {
                        await decideIndustryBooking(selectedBooking.id, 'APPROVE', remarks)
                      },
                    })
                  }
                >
                  Approve
                </button>
              )}
              <button
                type="button"
                className={button}
                disabled={!canConfirm}
                onClick={() =>
                  setDialogAction({
                    title: 'Confirm incoming booking',
                    description: `Confirm booking ${selectedBooking.bookingReference} from ${
                      selectedBooking.collegeName ?? `College #${selectedBooking.collegeId}`
                    }.`,
                    run: async remarks => {
                      const result = await confirmIndustryBooking(selectedBooking.id, remarks)
                      if (result.status === 'unavailable') throw new Error(result.reason)
                    },
                  })
                }
              >
                <CheckCircle2 size={16} aria-hidden="true" />
                Confirm booking
              </button>
              <button
                type="button"
                className={secondary}
                disabled={!canReject}
                onClick={() =>
                  setDialogAction({
                    title: 'Reject booking',
                    description: `Reject booking ${selectedBooking.bookingReference} and release reserved seats.`,
                    run: async remarks => {
                      await decideIndustryBooking(selectedBooking.id, 'REJECT', remarks)
                    },
                  })
                }
              >
                Reject
              </button>
              <button
                type="button"
                className={secondary}
                disabled={!canCancel}
                onClick={() =>
                  setDialogAction({
                    title: 'Cancel booking',
                    description: `Cancel booking ${selectedBooking.bookingReference} and release allocated session seats.`,
                    run: async reason => {
                      const result = await cancelBooking('industry', selectedBooking.id, reason)
                      if (result.status === 'unavailable') throw new Error(result.reason)
                    },
                  })
                }
              >
                <XCircle size={16} aria-hidden="true" />
                Cancel booking
              </button>
            </div>
          )}
        </section>

        <BookingConfirmationView booking={selectedBooking} onOpenAttendance={onOpenAttendance} />

        {dialogAction && (
          <ActionDialog
            action={dialogAction}
            close={() => setDialogAction(null)}
            completed={() => {
              setDialogAction(null)
              setSelectedBooking(null)
              setNotice('Booking decision saved.')
              setRevision(value => value + 1)
            }}
          />
        )}
      </div>
    )
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap gap-2 border-b border-[var(--border-subtle)] pb-4" role="tablist" aria-label="Industry booking sections">
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'bookings'}
          className={tab === 'bookings' ? button : secondary}
          onClick={() => setTab('bookings')}
        >
          Incoming Bookings
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'payments'}
          className={tab === 'payments' ? button : secondary}
          onClick={() => setTab('payments')}
        >
          <CreditCard size={16} aria-hidden="true" />
          Payments (Read-only)
        </button>
      </div>

      {!canManage && tab === 'bookings' && (
        <PendingNotice message="Your role has read-only access to incoming bookings. Confirmation and cancellation are restricted to Industry Administrators." />
      )}

      {tab === 'payments' ? (
        <RouteLoadGuard compact label="Loading payment summary…">
          <PaymentSummaryPanel
            mode="industry"
            canSettlePayments={false}
            selectedBooking={paymentBooking}
            onClearBooking={() => setPaymentBooking(null)}
          />
        </RouteLoadGuard>
      ) : (
        <>
          {notice && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{notice}</p>}

          {serviceResponse?.status === 'unavailable' && <PendingNotice message={serviceResponse.reason} />}

      <Filters onSearch={value => setFilters(prev => ({ ...prev, search: value, page: 0 }))}>
        <SelectFilter
          label="Exposure type"
          value={filters.exposureType}
          options={EXPOSURE_TYPES.map(item => item.value)}
          onChange={value => setFilters(prev => ({ ...prev, exposureType: value, page: 0 }))}
        />
        <SelectFilter
          label="Booking status"
          value={filters.bookingStatus}
          options={BOOKING_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, bookingStatus: value, page: 0 }))}
        />
        <SelectFilter
          label="Payment status"
          value={filters.paymentStatus}
          options={PAYMENT_STATUSES}
          onChange={value => setFilters(prev => ({ ...prev, paymentStatus: value, page: 0 }))}
        />
        {(filters.search || filters.exposureType || filters.bookingStatus || filters.paymentStatus) && (
          <button type="button" className={secondary} onClick={() => setFilters(DEFAULT_FILTERS)}>
            Reset filters
          </button>
        )}
      </Filters>

      <Loading result={state}>
        <Table
          headers={[
            'Booking ref',
            'College & participants',
            'Opportunity',
            'Exposure type',
            'Session & capacity',
            'Booking status',
            'Payment',
            'Actions',
          ]}
          empty={
            apiUnavailable
              ? 'No incoming bookings can be loaded yet. College-submitted bookings will appear here once Developer 1 completes the Industry Booking APIs.'
              : 'No incoming bookings match these filters.'
          }
        >
          {!!bookings.length && bookings.map(item => (
            <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
              <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
              <td className="min-w-44">
                <p className="font-semibold text-[var(--text-primary)]">{item.collegeName ?? `College #${item.collegeId}`}</p>
                <p className="text-xs text-[var(--text-muted)]">
                  {item.participantCount} students{item.departmentName ? ` · ${item.departmentName}` : ''}
                </p>
              </td>
              <td>{item.opportunityTitle}</td>
              <td>{exposureTypeLabel(item.exposureType)}</td>
              <td className="whitespace-nowrap">
                <p>{item.sessionStartAt ? dateTime(item.sessionStartAt) : item.sessionTitle ?? 'Pending'}</p>
                {item.sessionCapacity !== null && item.sessionBookedCount !== null && (
                  <p className="text-xs text-[var(--text-muted)]">
                    {item.sessionBookedCount}/{item.sessionCapacity} seats
                  </p>
                )}
              </td>
              <td><Status value={item.bookingStatus} /></td>
              <td><Status value={item.paymentStatus} /></td>
              <td>
                <button type="button" className={secondary} onClick={() => void openBookingDetails(item)}>
                  View
                </button>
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
        </>
      )}
    </div>
  )
}
