import { lazy, useEffect, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import {
  ArrowUpRight, Award, BadgeCheck, Bell, Briefcase, CalendarCheck, ChevronDown, ChevronRight,
  ClipboardCheck, FolderKanban, GraduationCap, LayoutDashboard, LogOut, Menu, MessageSquare,
  PanelLeftClose, QrCode, Settings, ShieldAlert, Star, User, X,
} from 'lucide-react'
import { Link, NavLink, Navigate, useLocation, useNavigate } from 'react-router'
import NotificationBell from '../../components/notifications/NotificationBell'
import { RouteLoadGuard } from '../../components/RouteLoadGuard'
import { ThemeToggle } from '../../components/ui/ThemeToggle'

const StudentAssessmentPanel = lazy(() => import('../../components/assessments/StudentAssessmentPanel'))
const StudentAttendancePanel = lazy(() => import('../../components/attendance/StudentAttendancePanel'))
const StudentBookingPanel = lazy(() => import('../../components/bookings/StudentBookingPanel'))
const StudentCertificatePanel = lazy(() => import('../../components/certificates/StudentCertificatePanel'))
const MessagingPanel = lazy(() => import('../../components/messaging/MessagingPanel'))
const NotificationsPanel = lazy(() => import('../../components/notifications/NotificationsPanel'))
const OpportunityCatalogPanel = lazy(() => import('../../components/opportunities/OpportunityCatalogPanel'))
const StudentPassportPanel = lazy(() => import('../../components/passport/StudentPassportPanel'))
const PaymentSummaryPanel = lazy(() => import('../../components/payments/PaymentSummaryPanel'))
const StudentProjectPanel = lazy(() => import('../../components/projects/StudentProjectPanel'))
const StudentParticipationPanel = lazy(() => import('../../components/requests/StudentParticipationPanel'))
const ReviewPanel = lazy(() => import('../../components/reviews/ReviewPanel'))
import { homePortal, portalRoles } from '../../context/authSession'
import { useAuth } from '../../context/useAuth'
import { GoogleConnection } from '../../layouts/PortalShell'
import {
  getStudentOverview,
  getStudentProfile,
  resolveCollegeName,
  submitSafetyConsent,
  updateEmergencyContact,
  verifyStudentPortalAccess,
} from '../../services/studentService'
import { formatApiError } from '../../services/serviceHelpers'
import type { Booking } from '../../types/booking'
import type { Opportunity, OpportunitySession } from '../../types/opportunity'
import {
  DEFAULT_SAFETY_POLICY_VERSION,
  validateEmergencyContactInput,
  validateSafetyConsentInput,
} from '../../types/student'
import type {
  ServiceResult,
  StudentModuleKey,
  StudentOverview,
  StudentProfile,
} from '../../types/student'
import { Loading, Status, Table, button, field, panel, secondary } from '../admin/AdminComponents'
import { dateTime, humanize } from '../admin/adminData'

const root = '/portals/student'

type AuthAccount = NonNullable<ReturnType<typeof useAuth>['account']>

type SectionConfig = {
  key: StudentModuleKey
  title: string
  icon: typeof LayoutDashboard
}

const sections: SectionConfig[] = [
  { key: '', title: 'Overview', icon: LayoutDashboard },
  { key: 'profile', title: 'My Profile', icon: User },
  { key: 'opportunities', title: 'Opportunities', icon: Briefcase },
  { key: 'bookings', title: 'My Requests & Bookings', icon: CalendarCheck },
  { key: 'attendance', title: 'Attendance', icon: QrCode },
  { key: 'projects', title: 'Projects', icon: FolderKanban },
  { key: 'assessments', title: 'Assessments', icon: ClipboardCheck },
  { key: 'certificates', title: 'Certificates', icon: Award },
  { key: 'passport', title: 'Exposure Passport', icon: BadgeCheck },
  { key: 'reviews', title: 'Reviews & Feedback', icon: Star },
  { key: 'messages', title: 'Messages', icon: MessageSquare },
  { key: 'notifications', title: 'Notifications', icon: Bell },
  { key: 'settings', title: 'Account Settings', icon: Settings },
]

type StudentDashboardData = {
  collegeName: string | null
  overview: ServiceResult<StudentOverview>
  profile: ServiceResult<StudentProfile>
}

function useStudentDashboardData(organizationId: number | null) {
  const [data, setData] = useState<StudentDashboardData | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    let active = true

    Promise.all([
      resolveCollegeName(organizationId, controller.signal),
      getStudentOverview(),
      getStudentProfile(),
    ])
      .then(([collegeName, overview, profile]) => {
        if (!active || controller.signal.aborted) return
        setData({ collegeName, overview, profile })
        setFailed(false)
      })
      .catch(() => {
        if (!active || controller.signal.aborted) return
        setFailed(true)
      })

    return () => {
      active = false
      controller.abort()
    }
  }, [organizationId, retryCount])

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

function PendingApiNotice({ message }: { message: string }) {
  return (
    <div role="status" className="mb-5 flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950">
      <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
      <p>{message}</p>
    </div>
  )
}

function OverviewPanel({
  account,
  result,
}: {
  account: AuthAccount
  result: ReturnType<typeof useStudentDashboardData>
}) {
  const overview = result.data?.overview.status === 'available' ? result.data.overview.data : null
  const collegeLabel = overview?.collegeName
    ?? result.data?.collegeName
    ?? (account.organizationId !== null ? `College #${account.organizationId}` : null)

  const metrics = [
    {
      title: 'Total bookings',
      value: overview?.totalBookings !== null && overview?.totalBookings !== undefined
        ? overview.totalBookings.toLocaleString()
        : '—',
      helper: overview ? 'Confirmed & requested' : 'Pending booking API',
      icon: CalendarCheck,
      to: 'bookings',
    },
    {
      title: 'Completed exposures',
      value: overview?.completedExposures !== null && overview?.completedExposures !== undefined
        ? overview.completedExposures.toLocaleString()
        : '—',
      helper: overview ? 'Verified attendance' : 'Pending exposure API',
      icon: GraduationCap,
      to: 'passport',
    },
    {
      title: 'Certificates earned',
      value: overview?.certificatesEarned !== null && overview?.certificatesEarned !== undefined
        ? overview.certificatesEarned.toLocaleString()
        : '—',
      helper: overview ? 'Issued credentials' : 'Pending certificates API',
      icon: Award,
      to: 'certificates',
    },
    {
      title: 'Active projects',
      value: overview?.activeProjects !== null && overview?.activeProjects !== undefined
        ? overview.activeProjects.toLocaleString()
        : '—',
      helper: overview ? 'Current industry work' : 'Pending projects API',
      icon: FolderKanban,
      to: 'projects',
    },
  ]

  return (
    <Loading result={result}>
      {result.data && (
        <div className="space-y-6">
          <section className={panel + ' flex flex-wrap items-start justify-between gap-4 p-6'}>
            <div className="min-w-0">
              <h2 className="text-xl font-semibold text-slate-900">
                {overview?.fullName ? `Welcome back, ${overview.fullName}` : `Welcome back, Student #${account.id}`}
              </h2>
              <p className="mt-1 text-sm text-slate-600">
                {collegeLabel
                  ? `Enrolled college: ${collegeLabel}.`
                  : 'Authenticated student portal session.'}{' '}
                Track upcoming industrial exposure sessions, attendance, projects and verified credentials here.
              </p>
            </div>
            <div className="rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-sm">
              <p className="text-xs font-medium text-slate-500">Student verification status</p>
              <div className="mt-1.5 flex flex-wrap items-center gap-2">
                {overview?.verificationStatus
                  ? <Status value={overview.verificationStatus} />
                  : <span className="inline-block rounded-full bg-slate-200 px-2.5 py-1 text-xs font-semibold text-slate-700">
                    Unavailable (session active)
                  </span>}
              </div>
              {!overview?.verificationStatus && (
                <p className="mt-1.5 max-w-xs text-xs text-slate-600">
                  Detailed verification metadata is awaiting the Student Profile API.
                </p>
              )}
            </div>
          </section>

          {result.data.overview.status === 'unavailable' && (
            <PendingApiNotice message={result.data.overview.reason} />
          )}

          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            {metrics.map(item => (
              <Link
                key={item.title}
                to={`${root}/${item.to}`}
                className={panel + ' group block p-5 transition-colors hover:border-teal-500'}
              >
                <div className="flex items-center justify-between">
                  <span className="rounded-lg bg-teal-50 p-2.5 text-teal-800">
                    <item.icon size={19} aria-hidden="true" />
                  </span>
                  <ArrowUpRight size={17} className="text-slate-400 group-hover:text-teal-800" aria-hidden="true" />
                </div>
                <p className="mt-4 text-sm font-medium text-slate-600">{item.title}</p>
                <p className="mt-1 text-3xl font-bold tabular-nums text-slate-900">{item.value}</p>
                <p className="mt-2 text-xs text-slate-500">{item.helper}</p>
              </Link>
            ))}
          </div>

          <div className="grid gap-6 xl:grid-cols-2">
            <section className="min-w-0">
              <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-lg font-semibold">Upcoming exposure sessions</h2>
                <Link className="text-sm font-semibold text-teal-800 hover:underline" to={`${root}/bookings`}>
                  View bookings
                </Link>
              </div>
              <Table
                headers={['Opportunity', 'Exposure type', 'Schedule', 'Status']}
                empty="No upcoming exposure sessions available yet. Scheduled sessions will appear once booking APIs are connected."
              >
                {!!overview?.upcomingSessions.length && overview.upcomingSessions.map(session => (
                  <tr key={session.id}>
                    <td className="font-medium">{session.opportunityTitle}</td>
                    <td>{humanize(session.exposureType)}</td>
                    <td className="whitespace-nowrap">{dateTime(session.startsAt)}</td>
                    <td><Status value={session.status} /></td>
                  </tr>
                ))}
              </Table>
            </section>

            <section className="min-w-0">
              <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-lg font-semibold">Recent activity</h2>
                <Link className="text-sm font-semibold text-teal-800 hover:underline" to={`${root}/passport`}>
                  Exposure passport
                </Link>
              </div>
              <Table
                headers={['Activity', 'Module', 'Details', 'Time']}
                empty="No recent student activity recorded yet. Activity logs will populate once student workflows are connected."
              >
                {!!overview?.recentActivity.length && overview.recentActivity.map(event => (
                  <tr key={event.id}>
                    <td className="font-medium">{humanize(event.action)}</td>
                    <td>{humanize(event.module)}</td>
                    <td className="max-w-64 break-words">{event.details ?? '—'}</td>
                    <td className="whitespace-nowrap">{dateTime(event.occurredAt)}</td>
                  </tr>
                ))}
              </Table>
            </section>
          </div>
        </div>
      )}
    </Loading>
  )
}

function ProfileInteractiveForms({
  profile,
  profileUnavailable,
  persistedContactNotice,
  persistedConsentNotice,
  onContactSaved,
  onConsentSaved,
}: {
  profile: StudentProfile | null
  profileUnavailable: boolean
  persistedContactNotice: { tone: 'ok' | 'error'; text: string } | null
  persistedConsentNotice: { tone: 'ok' | 'error'; text: string } | null
  onContactSaved: (message: string) => void
  onConsentSaved: (message: string) => void
}) {
  const [contactName, setContactName] = useState(profile?.emergencyContact?.contactName ?? '')
  const [relationship, setRelationship] = useState(profile?.emergencyContact?.relationship ?? '')
  const [phone, setPhone] = useState(profile?.emergencyContact?.phone ?? '')
  const [contactErrors, setContactErrors] = useState<{ contactName?: string; relationship?: string; phone?: string }>({})
  const [contactErrorNotice, setContactErrorNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)
  const [savingContact, setSavingContact] = useState(false)

  const [consentAccepted, setConsentAccepted] = useState(profile?.safetyConsent?.accepted ?? false)
  const [consentErrorNotice, setConsentErrorNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)
  const [savingConsent, setSavingConsent] = useState(false)

  const policyVersion = profile?.safetyConsent?.policyVersion || DEFAULT_SAFETY_POLICY_VERSION
  const contactNotice = contactErrorNotice ?? persistedContactNotice
  const consentNotice = consentErrorNotice ?? persistedConsentNotice

  async function handleEmergencyContactSubmit(event: FormEvent) {
    event.preventDefault()
    const errs = validateEmergencyContactInput({ contactName, relationship, phone })
    setContactErrors(errs)
    if (Object.keys(errs).length > 0) return

    setSavingContact(true)
    setContactErrorNotice(null)
    try {
      const res = await updateEmergencyContact({ contactName, relationship, phone })
      if (res.status === 'unavailable') {
        setContactErrorNotice({ tone: 'error', text: res.reason })
        return
      }
      onContactSaved('Emergency contact details saved.')
    } catch (failure) {
      setContactErrorNotice({ tone: 'error', text: formatApiError(failure, 'Unable to save emergency contact.') })
    } finally {
      setSavingContact(false)
    }
  }

  async function handleSafetyConsentSubmit(event: FormEvent) {
    event.preventDefault()
    const policyErr = validateSafetyConsentInput(policyVersion)
    if (policyErr) {
      setConsentErrorNotice({ tone: 'error', text: policyErr })
      return
    }
    setSavingConsent(true)
    setConsentErrorNotice(null)
    try {
      const res = await submitSafetyConsent({ policyVersion, accepted: consentAccepted })
      if (res.status === 'unavailable') {
        setConsentErrorNotice({ tone: 'error', text: res.reason })
        return
      }
      onConsentSaved(
        res.data.accepted
          ? `Safety consent accepted (${res.data.policyVersion}).`
          : `Safety consent withdrawn (${res.data.policyVersion}).`,
      )
    } catch (failure) {
      setConsentErrorNotice({ tone: 'error', text: formatApiError(failure, 'Unable to update safety consent.') })
    } finally {
      setSavingConsent(false)
    }
  }

  return (
    <>
      <form
        className={panel + ' space-y-4 p-6'}
        onSubmit={e => void handleEmergencyContactSubmit(e)}
      >
        <div>
          <h2 className="text-lg font-semibold">Emergency contact details</h2>
          <p className="mt-1 text-sm text-slate-600">
            Required before participating in on-site industrial visits, equipment sessions or training programs.
          </p>
        </div>
        {contactNotice && (
          <div
            role={contactNotice.tone === 'error' ? 'alert' : 'status'}
            className={`rounded-lg border p-3 text-sm ${
              contactNotice.tone === 'error'
                ? 'border-rose-200 bg-rose-50 text-rose-900'
                : 'border-emerald-200 bg-emerald-50 text-emerald-900'
            }`}
          >
            {contactNotice.text}
          </div>
        )}
        <div className="grid gap-4 sm:grid-cols-3">
          <label className="block text-sm font-medium">
            Contact name
            <input
              className={field + ' mt-1 disabled:bg-slate-50 disabled:text-slate-500'}
              name="contactName"
              maxLength={120}
              value={contactName}
              onChange={e => setContactName(e.target.value)}
              placeholder="Full name"
              disabled={profileUnavailable || savingContact}
            />
            {contactErrors.contactName && (
              <span className="mt-1 block text-xs text-rose-700">{contactErrors.contactName}</span>
            )}
          </label>
          <label className="block text-sm font-medium">
            Relationship
            <input
              className={field + ' mt-1 disabled:bg-slate-50 disabled:text-slate-500'}
              name="relationship"
              maxLength={80}
              value={relationship}
              onChange={e => setRelationship(e.target.value)}
              placeholder="e.g. Parent, Guardian"
              disabled={profileUnavailable || savingContact}
            />
            {contactErrors.relationship && (
              <span className="mt-1 block text-xs text-rose-700">{contactErrors.relationship}</span>
            )}
          </label>
          <label className="block text-sm font-medium">
            Phone number
            <input
              className={field + ' mt-1 disabled:bg-slate-50 disabled:text-slate-500'}
              name="phone"
              type="tel"
              maxLength={40}
              value={phone}
              onChange={e => setPhone(e.target.value)}
              placeholder="+91 98765 43210"
              disabled={profileUnavailable || savingContact}
            />
            {contactErrors.phone && (
              <span className="mt-1 block text-xs text-rose-700">{contactErrors.phone}</span>
            )}
          </label>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <button type="submit" className={button} disabled={profileUnavailable || savingContact}>
            {savingContact ? 'Saving…' : 'Save emergency contact'}
          </button>
        </div>
      </form>

      <form
        className={panel + ' space-y-4 p-6'}
        onSubmit={e => void handleSafetyConsentSubmit(e)}
      >
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 className="text-lg font-semibold">Safety consent</h2>
            <p className="mt-1 text-sm text-slate-600">
              Acknowledge workplace safety guidelines and institutional exposure policies (Policy {policyVersion}).
            </p>
          </div>
          {profile?.safetyConsent?.accepted
            ? <Status value="VERIFIED" />
            : <span className="inline-block rounded-full bg-slate-100 px-2.5 py-1 text-xs font-semibold text-slate-700">
              {profile?.safetyConsent ? 'Withdrawn' : 'Not accepted'}
            </span>}
        </div>
        {consentNotice && (
          <div
            role={consentNotice.tone === 'error' ? 'alert' : 'status'}
            className={`rounded-lg border p-3 text-sm ${
              consentNotice.tone === 'error'
                ? 'border-rose-200 bg-rose-50 text-rose-900'
                : 'border-emerald-200 bg-emerald-50 text-emerald-900'
            }`}
          >
            {consentNotice.text}
          </div>
        )}
        <div className="rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm text-slate-700">
          Participants must follow host industry safety rules, supervisor instructions and personal protective
          requirements during industrial exposure activities.
          {profile?.safetyConsent?.acceptedAt && (
            <p className="mt-2 text-xs text-slate-600">
              Accepted at (UTC): <strong>{profile.safetyConsent.acceptedAt}</strong>
            </p>
          )}
        </div>
        <label className="flex items-start gap-3 text-sm">
          <input
            type="checkbox"
            className="mt-1"
            checked={consentAccepted}
            onChange={e => setConsentAccepted(e.target.checked)}
            disabled={profileUnavailable || savingConsent}
          />
          <span className="text-slate-800">
            I have read and agree to the ExpoSync industrial exposure safety guidelines ({policyVersion}).
          </span>
        </label>
        <div className="flex flex-wrap items-center gap-3">
          <button type="submit" className={button} disabled={profileUnavailable || savingConsent}>
            {savingConsent
              ? 'Updating…'
              : consentAccepted
                ? 'Save safety consent'
                : 'Record withdrawal / Save'}
          </button>
        </div>
      </form>
    </>
  )
}

function ProfilePanel({
  account,
  result,
}: {
  account: AuthAccount
  result: ReturnType<typeof useStudentDashboardData>
}) {
  const profile = result.data?.profile.status === 'available' ? result.data.profile.data : null
  const collegeValue = profile?.collegeName
    ?? result.data?.collegeName
    ?? (account.organizationId !== null ? `College #${account.organizationId}` : 'Unavailable')
  const profileUnavailable = result.data?.profile.status === 'unavailable'
  const profileFormKey = `${profile?.studentId ?? 'none'}-${profile?.emergencyContact?.contactName ?? ''}-${profile?.emergencyContact?.phone ?? ''}-${profile?.safetyConsent?.accepted ?? ''}-${profile?.safetyConsent?.acceptedAt ?? ''}`

  const [persistedContactNotice, setPersistedContactNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)
  const [persistedConsentNotice, setPersistedConsentNotice] = useState<{ tone: 'ok' | 'error'; text: string } | null>(null)

  useEffect(() => {
    if (!persistedContactNotice) return
    const timer = window.setTimeout(() => setPersistedContactNotice(null), 5000)
    return () => window.clearTimeout(timer)
  }, [persistedContactNotice])

  useEffect(() => {
    if (!persistedConsentNotice) return
    const timer = window.setTimeout(() => setPersistedConsentNotice(null), 5000)
    return () => window.clearTimeout(timer)
  }, [persistedConsentNotice])

  return (
    <Loading result={result}>
      {result.data && (
        <div className="max-w-4xl space-y-6">
          {result.data.profile.status === 'unavailable' && (
            <PendingApiNotice message={result.data.profile.reason} />
          )}

          <section className={panel + ' p-6'}>
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div>
                <h2 className="text-lg font-semibold">Academic & identity profile</h2>
                <p className="mt-1 text-sm text-slate-600">
                  Your institution affiliation and verified academic details are managed with your college.
                </p>
              </div>
              {profile?.verificationStatus
                ? <Status value={profile.verificationStatus} />
                : <span className="inline-block rounded-full bg-slate-100 px-2.5 py-1 text-xs font-semibold text-slate-700">
                  Verification details unavailable
                </span>}
            </div>

            <div className="mt-5 grid gap-4 sm:grid-cols-2">
              <label className="block text-sm font-medium">
                Full name
                <input
                  className={field + ' mt-1 bg-slate-50 text-slate-600'}
                  value={profile?.fullName ?? ''}
                  placeholder="Unavailable — pending Student Profile API"
                  readOnly
                  aria-readonly="true"
                />
              </label>
              <label className="block text-sm font-medium">
                Email address
                <input
                  className={field + ' mt-1 bg-slate-50 text-slate-600'}
                  type="email"
                  value={profile?.email ?? ''}
                  placeholder="Unavailable — pending Student Profile API"
                  readOnly
                  aria-readonly="true"
                />
              </label>
              <label className="block text-sm font-medium">
                College
                <input
                  className={field + ' mt-1 bg-slate-50 text-slate-900'}
                  value={collegeValue}
                  readOnly
                  aria-readonly="true"
                />
              </label>
              <label className="block text-sm font-medium">
                Department
                <input
                  className={field + ' mt-1 bg-slate-50 text-slate-600'}
                  value={profile?.departmentName ?? ''}
                  placeholder="Unavailable — pending Student Profile API"
                  readOnly
                  aria-readonly="true"
                />
              </label>
              <label className="block text-sm font-medium sm:col-span-2">
                Roll number
                <input
                  className={field + ' mt-1 bg-slate-50 text-slate-600'}
                  value={profile?.rollNumber ?? ''}
                  placeholder="Unavailable — pending Student Profile API"
                  readOnly
                  aria-readonly="true"
                />
              </label>
            </div>
          </section>

          <ProfileInteractiveForms
            key={profileFormKey}
            profile={profile}
            profileUnavailable={profileUnavailable}
            persistedContactNotice={persistedContactNotice}
            persistedConsentNotice={persistedConsentNotice}
            onContactSaved={message => {
              setPersistedContactNotice({ tone: 'ok', text: message })
              result.retry()
            }}
            onConsentSaved={message => {
              setPersistedConsentNotice({ tone: 'ok', text: message })
              result.retry()
            }}
          />
        </div>
      )}
    </Loading>
  )
}

function AccountSettingsPanel({
  account,
  collegeName,
}: {
  account: AuthAccount
  collegeName: string | null
}) {
  const collegeDisplay = collegeName
    ?? (account.organizationId !== null ? `College #${account.organizationId}` : 'Unavailable')

  return (
    <div className="space-y-6">
      <section className={panel + ' p-6'}>
        <h2 className="text-lg font-semibold">Student account</h2>
        <dl className="mt-4 grid gap-4 text-sm sm:grid-cols-2">
          <div>
            <dt className="text-slate-500">Account ID</dt>
            <dd className="mt-1 font-medium">#{account.id}</dd>
          </div>
          <div>
            <dt className="text-slate-500">College</dt>
            <dd className="mt-1 font-medium">{collegeDisplay}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Roles</dt>
            <dd className="mt-1 font-medium">{account.roles.map(humanize).join(', ')}</dd>
          </div>
          <div>
            <dt className="text-slate-500">Password sign-in</dt>
            <dd className="mt-1 font-medium">{account.passwordAvailable ? 'Enabled' : 'Google sign-in only'}</dd>
          </div>
        </dl>
      </section>

      <GoogleConnection
        portal="student"
        googleLinked={account.googleLinked}
        passwordAvailable={account.passwordAvailable}
      />
    </div>
  )
}

function StudentDashboardContent({ account }: { account: AuthAccount }) {
  const { logout } = useAuth()
  const path = useLocation().pathname
  const navigate = useNavigate()
  const [collapsed, setCollapsed] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)
  const [logoutError, setLogoutError] = useState(false)
  const [signingOut, setSigningOut] = useState(false)
  const [participationSelection, setParticipationSelection] = useState<{
    opportunity: Opportunity
    session: OpportunitySession | null
    sessions: OpportunitySession[]
  } | null>(null)
  const [bookingsSubTab, setBookingsSubTab] = useState<'requests' | 'bookings' | 'payments'>('requests')
  const [selectedPaymentBooking, setSelectedPaymentBooking] = useState<Booking | null>(null)
  const [attendanceBookingContext, setAttendanceBookingContext] = useState<Booking | null>(null)
  const dashboardState = useStudentDashboardData(account.organizationId)

  const section = sections.find(item =>
    path === (item.key ? `${root}/${item.key}` : root)
    || path === (item.key ? `${root}/${item.key}/` : `${root}/`))

  async function signOut() {
    setSigningOut(true)
    setLogoutError(false)
    try {
      await logout()
      navigate('/login', { replace: true })
    } catch {
      setLogoutError(true)
      setSigningOut(false)
    }
  }

  if (!section) return <Navigate to={root} replace />

  let content: ReactNode
  switch (section.key) {
    case '':
      content = <OverviewPanel account={account} result={dashboardState} />
      break
    case 'profile':
      content = <ProfilePanel account={account} result={dashboardState} />
      break
    case 'opportunities':
      content = (
        <OpportunityCatalogPanel
          audience="student"
          onRequestParticipation={(opportunity, session, sessions) => {
            setParticipationSelection({ opportunity, session, sessions })
            setBookingsSubTab('requests')
            navigate(`${root}/bookings`)
          }}
        />
      )
      break
    case 'bookings':
      content = (
        <div className="space-y-6">
          <div className="flex flex-wrap gap-2 border-b border-slate-200 pb-4" role="tablist" aria-label="Requests and bookings sections">
            <button
              type="button"
              role="tab"
              aria-selected={bookingsSubTab === 'requests'}
              className={bookingsSubTab === 'requests' ? button : secondary}
              onClick={() => setBookingsSubTab('requests')}
            >
              Participation Requests
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={bookingsSubTab === 'bookings'}
              className={bookingsSubTab === 'bookings' ? button : secondary}
              onClick={() => setBookingsSubTab('bookings')}
            >
              Bookings
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={bookingsSubTab === 'payments'}
              className={bookingsSubTab === 'payments' ? button : secondary}
              onClick={() => setBookingsSubTab('payments')}
            >
              Payments
            </button>
          </div>

          {bookingsSubTab === 'requests' && (
            <StudentParticipationPanel
              accountId={account.id}
              collegeName={dashboardState.data?.collegeName ?? null}
              selectedOpportunity={participationSelection?.opportunity ?? null}
              selectedSession={participationSelection?.session ?? null}
              availableSessions={participationSelection?.sessions ?? []}
              onClearSelection={() => setParticipationSelection(null)}
              onBrowseOpportunities={() => navigate(`${root}/opportunities`)}
            />
          )}

          {bookingsSubTab === 'bookings' && (
            <StudentBookingPanel
              onOpenRequestTab={() => setBookingsSubTab('requests')}
              onBrowseOpportunities={() => navigate(`${root}/opportunities`)}
              onViewPayment={booking => {
                setSelectedPaymentBooking(booking)
                setBookingsSubTab('payments')
              }}
              onOpenAttendance={booking => {
                setAttendanceBookingContext(booking)
                navigate(`${root}/attendance`)
              }}
            />
          )}

          {bookingsSubTab === 'payments' && (
            <PaymentSummaryPanel
              mode="student"
              canSettlePayments={false}
              selectedBooking={selectedPaymentBooking}
              onClearBooking={() => setSelectedPaymentBooking(null)}
            />
          )}
        </div>
      )
      break
    case 'attendance':
      content = (
        <StudentAttendancePanel
          selectedBookingContext={attendanceBookingContext}
          onClearBookingContext={() => setAttendanceBookingContext(null)}
          onViewBookings={() => {
            setBookingsSubTab('bookings')
            navigate(`${root}/bookings`)
          }}
        />
      )
      break
    case 'projects':
      content = <StudentProjectPanel />
      break
    case 'assessments':
      content = <StudentAssessmentPanel />
      break
    case 'certificates':
      content = (
        <StudentCertificatePanel
          onOpenPassport={() => navigate(`${root}/passport`)}
        />
      )
      break
    case 'passport':
      content = (
        <StudentPassportPanel
          onOpenCertificates={() => navigate(`${root}/certificates`)}
          onOpenAttendance={() => navigate(`${root}/attendance`)}
          onOpenProjects={() => navigate(`${root}/projects`)}
          onOpenAssessments={() => navigate(`${root}/assessments`)}
        />
      )
      break
    case 'reviews':
      content = <ReviewPanel roleMode="student" />
      break
    case 'messages':
      content = (
        <MessagingPanel
          portal="student"
          onOpenContext={contextType => {
            if (contextType === 'PARTICIPATION_REQUEST') navigate(`${root}/requests`)
            else if (contextType === 'OPPORTUNITY') navigate(`${root}/opportunities`)
            else navigate(`${root}/bookings`)
          }}
        />
      )
      break
    case 'notifications':
      content = (
        <NotificationsPanel
          onNavigateType={type => {
            if (type === 'CERTIFICATE_ISSUANCE') navigate(`${root}/certificates`)
            else if (type === 'ASSESSMENT_RESULT') navigate(`${root}/assessments`)
            else if (type === 'PROJECT_ASSIGNMENT' || type === 'SUBMISSION_FEEDBACK') navigate(`${root}/projects`)
            else if (type === 'ATTENDANCE' || type === 'UPCOMING_SESSION') navigate(`${root}/attendance`)
            else if (type === 'INCOMING_MESSAGE') navigate(`${root}/messages`)
            else if (type === 'ACCOUNT_VERIFICATION' || type === 'STUDENT_APPROVAL') navigate(`${root}/profile`)
            else navigate(`${root}/bookings`)
          }}
        />
      )
      break
    case 'settings':
      content = <AccountSettingsPanel account={account} collegeName={dashboardState.data?.collegeName ?? null} />
      break
    default:
      content = null
  }

  const overviewData = dashboardState.data?.overview.status === 'available'
    ? dashboardState.data.overview.data
    : null
  const headerInstitution = overviewData?.collegeName ?? dashboardState.data?.collegeName ?? 'Student portal'
  const headerAccountName = overviewData?.fullName ?? `Student #${account.id}`

  return (
    <div className="min-h-dvh bg-[var(--bg-page)] text-[var(--text-primary)] lg:flex">
      <a
        href="#student-content"
        className="sr-only focus:not-sr-only focus:fixed focus:left-2 focus:top-2 focus:z-50 focus:bg-white focus:p-3"
      >
        Skip to content
      </a>
      <aside
        id="student-sidebar"
        className={`${mobileOpen ? 'block' : 'hidden'} bg-slate-950 text-white lg:sticky lg:top-0 lg:block lg:h-dvh lg:shrink-0 lg:overflow-y-auto ${collapsed ? 'lg:w-20' : 'lg:w-64'}`}
      >
        <div className="flex h-20 items-center justify-between px-5">
          <Link
            to={root}
            aria-label="ExpoSync student dashboard"
            onClick={() => setMobileOpen(false)}
            className="flex items-center gap-3"
          >
            <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-teal-400 text-slate-950">
              <GraduationCap size={20} aria-hidden="true" />
            </span>
            <span className={`text-lg font-bold tracking-tight ${collapsed ? 'lg:hidden' : ''}`}>ExpoSync</span>
          </Link>
          <button
            type="button"
            className="rounded p-2 hover:bg-white/10 lg:hidden"
            aria-label="Close navigation"
            onClick={() => setMobileOpen(false)}
          >
            <X size={20} />
          </button>
        </div>
        <nav aria-label="Student portal" className="space-y-1 px-3 pb-5">
          {sections.map(item => (
            <NavLink
              key={item.key}
              to={item.key ? `${root}/${item.key}` : root}
              end
              aria-label={item.title}
              title={collapsed ? item.title : undefined}
              onClick={() => setMobileOpen(false)}
              className={({ isActive }) =>
                `flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium ${
                  isActive ? 'bg-teal-400/15 text-teal-200' : 'text-slate-300 hover:bg-white/10 hover:text-white'
                } ${collapsed ? 'lg:justify-center' : ''}`
              }
            >
              <item.icon size={19} className="shrink-0" aria-hidden="true" />
              <span className={collapsed ? 'lg:hidden' : ''}>{item.title}</span>
            </NavLink>
          ))}
        </nav>
      </aside>

      <div className="min-w-0 flex-1">
        <header className="flex min-h-16 items-center justify-between gap-3 border-b border-[var(--border-subtle)] bg-[var(--bg-surface)] px-4 sm:px-8">
          <div className="flex min-w-0 items-center gap-3">
            <button
              type="button"
              className="rounded-lg p-2 text-slate-700 hover:bg-slate-100 lg:hidden"
              aria-label="Open navigation"
              aria-controls="student-sidebar"
              aria-expanded={mobileOpen}
              onClick={() => setMobileOpen(!mobileOpen)}
            >
              <Menu size={20} />
            </button>
            <button
              type="button"
              className="hidden rounded-lg p-2 text-slate-700 hover:bg-slate-100 lg:block"
              aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
              aria-controls="student-sidebar"
              aria-expanded={!collapsed}
              onClick={() => setCollapsed(!collapsed)}
            >
              <PanelLeftClose size={20} />
            </button>
            <span className="truncate text-sm font-semibold text-slate-700">{headerInstitution}</span>
          </div>

          <div className="flex items-center gap-2">
            <ThemeToggle compact />
            <NotificationBell notificationsPath={`${root}/notifications`} />
            <details
              className="relative"
              onKeyDown={event => {
                if (event.key === 'Escape') event.currentTarget.removeAttribute('open')
              }}
            >
            <summary className="flex cursor-pointer list-none items-center gap-2 rounded-lg px-2 py-1 text-sm font-semibold hover:bg-slate-100">
              <span className="grid size-8 place-items-center rounded-full bg-teal-100 text-xs text-teal-900">ST</span>
              <span className="hidden max-w-40 truncate sm:inline">{headerAccountName}</span>
              <ChevronDown size={15} aria-hidden="true" />
            </summary>
            <div className={panel + ' absolute right-0 z-10 mt-2 w-48 p-1'}>
              <Link
                to={`${root}/profile`}
                onClick={event => event.currentTarget.closest('details')?.removeAttribute('open')}
                className="block rounded px-3 py-2 text-sm hover:bg-slate-50"
              >
                My profile
              </Link>
              <Link
                to={`${root}/settings`}
                onClick={event => event.currentTarget.closest('details')?.removeAttribute('open')}
                className="block rounded px-3 py-2 text-sm hover:bg-slate-50"
              >
                Account settings
              </Link>
              <button
                type="button"
                onClick={() => void signOut()}
                disabled={signingOut}
                className="flex w-full items-center gap-2 rounded px-3 py-2 text-left text-sm hover:bg-slate-50"
              >
                <LogOut size={15} aria-hidden="true" />
                {signingOut ? 'Signing out…' : 'Sign out'}
              </button>
            </div>
          </details>
          </div>
        </header>

        <main id="student-content" className="mx-auto w-full max-w-[94rem] px-4 py-7 sm:px-8">
          <nav aria-label="Breadcrumb" className="mb-3 flex items-center gap-2 text-sm text-slate-500">
            <Link to={root} className="hover:underline">Student portal</Link>
            <ChevronRight size={14} aria-hidden="true" />
            <span aria-current="page" className="font-medium text-slate-800">{section.title}</span>
          </nav>
          <h1 className="mb-6 text-3xl font-bold tracking-tight">{section.title}</h1>
          {logoutError && (
            <div className="mb-4 flex flex-wrap items-center gap-3" role="alert">
              <p>Server sign-out could not be confirmed.</p>
              <button type="button" className={secondary} onClick={() => void signOut()}>Retry sign out</button>
            </div>
          )}
          <RouteLoadGuard compact label={`Loading ${section.title.toLowerCase()}…`}>
            {content}
          </RouteLoadGuard>
        </main>
      </div>
    </div>
  )
}

export default function StudentDashboard() {
  const { account, loading } = useAuth()
  const [authorizedKey, setAuthorizedKey] = useState('')
  const [errorKey, setErrorKey] = useState('')
  const [retryCount, setRetryCount] = useState(0)
  const key = account?.roles.some(role => portalRoles.student.includes(role)) ? `${account.id}:student` : ''

  useEffect(() => {
    if (!key) return
    let active = true
    verifyStudentPortalAccess()
      .then(() => { if (active) setAuthorizedKey(key) })
      .catch(() => { if (active) setErrorKey(key) })
    return () => { active = false }
  }, [key, retryCount])

  if (loading) return <main className="p-8" role="status">Checking your session…</main>
  if (!account) return <Navigate to="/login" replace />
  if (!key) return <Navigate to={`/portals/${homePortal(account.roles)}`} replace />
  if (errorKey === key) {
    return (
      <main className="p-8">
        <p role="alert">The server could not authorize this portal.</p>
        <button
          type="button"
          className={secondary + ' mt-3'}
          onClick={() => {
            setErrorKey('')
            setRetryCount(count => count + 1)
          }}
        >
          Try again
        </button>
      </main>
    )
  }
  if (authorizedKey !== key) return <main className="p-8" role="status">Checking Student portal access…</main>
  return <StudentDashboardContent account={account} />
}
