import { useEffect, useState } from 'react'
import { ArrowLeft, CalendarCheck, ShieldAlert } from 'lucide-react'
import {
  ActionDialog,
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import type { Action } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import {
  cancelBooking,
  getStudentBooking,
  listApprovedParticipationRequestsForBooking,
  listStudentBookings,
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
import type { ParticipationRequest } from '../../types/request'
import BookingConfirmationView from './BookingConfirmationView'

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

function useStudentBookingData(filters: BookingFilterParams, revision: number) {
  const [bookings, setBookings] = useState<BookingServiceResult<BookingPage> | undefined>(undefined)
  const [approvedRequests, setApprovedRequests] = useState<
    BookingServiceResult<ParticipationRequest[]> | undefined
  >(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listStudentBookings(filters),
      listApprovedParticipationRequestsForBooking(),
    ])
      .then(([bookingRes, approvedRes]) => {
        if (!active) return
        setBookings(bookingRes)
        setApprovedRequests(approvedRes)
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
    data: bookings ? { bookings, approvedRequests } : undefined,
    failed,
    retry: () => {
      setBookings(undefined)
      setApprovedRequests(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

export default function StudentBookingPanel({
  onOpenRequestTab,
  onBrowseOpportunities,
  onViewPayment,
  onOpenAttendance,
}: {
  onOpenRequestTab: () => void
  onBrowseOpportunities: () => void
  onViewPayment: (booking: Booking) => void
  onOpenAttendance?: (booking: Booking) => void
}) {
  const [filters, setFilters] = useState<BookingFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedBooking, setSelectedBooking] = useState<Booking | null>(null)
  const [dialogAction, setDialogAction] = useState<Action | null>(null)
  const [notice, setNotice] = useState('')

  const state = useStudentBookingData(filters, revision)
  const bookingService = state.data?.bookings
  const approvedService = state.data?.approvedRequests
  const apiUnavailable = bookingService?.status === 'unavailable'
  const pageData = bookingService?.status === 'available' ? bookingService.data : null
  const bookings = pageData?.items ?? []
  const approvedRequests = approvedService?.status === 'available' ? approvedService.data : []

  async function openBookingDetails(item: Booking) {
    setSelectedBooking(item)
    setNotice('')
    try {
      const fresh = await getStudentBooking(item.id)
      setSelectedBooking(fresh)
    } catch (failure) {
      setNotice(formatApiError(failure, 'Loaded cached booking summary.'))
    }
  }

  if (selectedBooking) {
    const canCancel =
      selectedBooking.participantCount === 1
      && ['REQUESTED', 'APPROVED'].includes(selectedBooking.bookingStatus)
      && !apiUnavailable
    return (
      <div className="space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <button type="button" className={secondary} onClick={() => setSelectedBooking(null)}>
            <ArrowLeft size={16} aria-hidden="true" />
            Back to bookings
          </button>
          <div className="flex flex-wrap gap-2">
            <button type="button" className={secondary} onClick={() => onViewPayment(selectedBooking)}>
              View payment status
            </button>
            <button
              type="button"
              className={secondary}
              disabled={!canCancel}
              onClick={() =>
                setDialogAction({
                  title: 'Cancel booking',
                  description: `Request cancellation for booking ${selectedBooking.bookingReference}.`,
                  run: async reason => {
                    const result = await cancelBooking('student', selectedBooking.id, reason)
                    if (result.status === 'unavailable') throw new Error(result.reason)
                  },
                })
              }
            >
              Cancel booking
            </button>
          </div>
        </div>

        <BookingConfirmationView booking={selectedBooking} onOpenAttendance={onOpenAttendance} />

        {dialogAction && (
          <ActionDialog
            action={dialogAction}
            close={() => setDialogAction(null)}
            completed={() => {
              setDialogAction(null)
              setSelectedBooking(null)
              setNotice('Booking cancellation saved.')
              setRevision(value => value + 1)
            }}
          />
        )}
      </div>
    )
  }

  return (
    <div className="space-y-6">
      {notice && <p role="status" className="text-sm font-medium text-[var(--accent-primary)]">{notice}</p>}

      {bookingService?.status === 'unavailable' && <PendingNotice message={bookingService.reason} />}

      <section className={panel + ' p-5'}>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h3 className="flex items-center gap-2 text-base font-semibold">
              <CalendarCheck size={18} className="text-[var(--accent-primary)]" aria-hidden="true" />
              Approved participation requests → college bookings
            </h3>
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              Only colleges create industrial bookings. Approved participation requests are nominated by your college into scheduled bookings below.
            </p>
          </div>
          <div className="flex flex-wrap gap-2">
            <button type="button" className={secondary} onClick={onOpenRequestTab}>
              View my requests
            </button>
            <button type="button" className={secondary} onClick={onBrowseOpportunities}>
              Browse opportunities
            </button>
          </div>
        </div>

        {approvedRequests.length > 0 ? (
          <ul className="mt-4 divide-y divide-[var(--border-subtle)] border-t border-[var(--border-subtle)] pt-2 text-sm">
            {approvedRequests.map(req => (
              <li key={req.id} className="flex flex-wrap items-center justify-between gap-2 py-2.5">
                <div>
                  <p className="font-medium text-[var(--text-primary)]">{req.opportunityTitle}</p>
                  <p className="text-xs text-[var(--text-muted)]">
                    {exposureTypeLabel(req.exposureType)} · {req.sessionTitle ?? 'Session pending college allocation'}
                  </p>
                </div>
                <Status value={req.status} />
              </li>
            ))}
          </ul>
        ) : (
          <p className="mt-3 border-t border-[var(--border-subtle)] pt-3 text-xs text-[var(--text-muted)]">
            {approvedService?.status === 'unavailable'
              ? approvedService.reason
              : 'No approved participation requests are awaiting college booking allocation.'}
          </p>
        )}
      </section>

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
            'Opportunity',
            'Industry',
            'Exposure type',
            'Session',
            'Booked',
            'Booking status',
            'Payment',
            'Actions',
          ]}
          empty={
            apiUnavailable
              ? 'No bookings can be loaded yet. College-allocated bookings and confirmation passes will appear here once Developer 1 completes the Booking APIs.'
              : 'No bookings match your active search and filters.'
          }
        >
          {!!bookings.length && bookings.map(item => (
            <tr key={item.id} className="hover:bg-[var(--bg-surface-secondary)]">
              <td className="font-mono text-xs font-semibold">{item.bookingReference}</td>
              <td className="min-w-44 font-medium">{item.opportunityTitle}</td>
              <td>{item.industryName ?? `Industry #${item.industryId}`}</td>
              <td>{exposureTypeLabel(item.exposureType)}</td>
              <td className="whitespace-nowrap">
                {item.sessionStartAt ? dateTime(item.sessionStartAt) : item.sessionTitle ?? 'Pending'}
              </td>
              <td className="whitespace-nowrap">{dateTime(item.createdAt)}</td>
              <td><Status value={item.bookingStatus} /></td>
              <td><Status value={item.paymentStatus} /></td>
              <td>
                <button type="button" className={secondary} onClick={() => void openBookingDetails(item)}>
                  Details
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
    </div>
  )
}
