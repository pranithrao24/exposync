import { useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import {
  ArrowUpRight, Award, BadgeCheck, Briefcase, CalendarCheck, ChevronDown, ChevronRight,
  ClipboardCheck, FolderKanban, GraduationCap, LayoutDashboard, LogOut, Menu, MessageSquare,
  PanelLeftClose, QrCode, Settings, ShieldAlert, User, X,
} from 'lucide-react'
import { Link, NavLink, Navigate, useLocation, useNavigate } from 'react-router'
import StudentBookingPanel from '../../components/bookings/StudentBookingPanel'
import OpportunityCatalogPanel from '../../components/opportunities/OpportunityCatalogPanel'
import PaymentSummaryPanel from '../../components/payments/PaymentSummaryPanel'
import StudentParticipationPanel from '../../components/requests/StudentParticipationPanel'
import { homePortal, portalRoles } from '../../context/authSession'
import { useAuth } from '../../context/useAuth'
import { GoogleConnection } from '../../layouts/PortalShell'
import {
  getStudentOverview,
  getStudentProfile,
  resolveCollegeName,
  verifyStudentPortalAccess,
} from '../../services/studentService'
import type { Booking } from '../../types/booking'
import type { Opportunity, OpportunitySession } from '../../types/opportunity'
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
  { key: 'messages', title: 'Messages', icon: MessageSquare },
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
  const collegeLabel = result.data?.collegeName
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
  const apiUnavailable = result.data?.profile.status === 'unavailable'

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

          <form
            className={panel + ' space-y-4 p-6'}
            onSubmit={event => event.preventDefault()}
          >
            <div>
              <h2 className="text-lg font-semibold">Emergency contact details</h2>
              <p className="mt-1 text-sm text-slate-600">
                Required before participating in on-site industrial visits, equipment sessions or training programs.
              </p>
            </div>
            <div className="grid gap-4 sm:grid-cols-3">
              <label className="block text-sm font-medium">
                Contact name
                <input
                  className={field + ' mt-1 disabled:bg-slate-50 disabled:text-slate-500'}
                  name="contactName"
                  maxLength={120}
                  defaultValue={profile?.emergencyContact?.contactName ?? ''}
                  placeholder="Pending API"
                  disabled={apiUnavailable}
                />
              </label>
              <label className="block text-sm font-medium">
                Relationship
                <input
                  className={field + ' mt-1 disabled:bg-slate-50 disabled:text-slate-500'}
                  name="relationship"
                  maxLength={80}
                  defaultValue={profile?.emergencyContact?.relationship ?? ''}
                  placeholder="Pending API"
                  disabled={apiUnavailable}
                />
              </label>
              <label className="block text-sm font-medium">
                Phone number
                <input
                  className={field + ' mt-1 disabled:bg-slate-50 disabled:text-slate-500'}
                  name="phone"
                  type="tel"
                  maxLength={40}
                  defaultValue={profile?.emergencyContact?.phone ?? ''}
                  placeholder="Pending API"
                  disabled={apiUnavailable}
                />
              </label>
            </div>
            <div className="flex flex-wrap items-center gap-3">
              <button type="submit" className={button} disabled={apiUnavailable}>
                Save emergency contact
              </button>
              {apiUnavailable && (
                <span className="text-xs text-slate-600">
                  Saving is disabled until the Student Emergency Contact endpoint is available.
                </span>
              )}
            </div>
          </form>

          <form
            className={panel + ' space-y-4 p-6'}
            onSubmit={event => event.preventDefault()}
          >
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div>
                <h2 className="text-lg font-semibold">Safety consent</h2>
                <p className="mt-1 text-sm text-slate-600">
                  Acknowledge workplace safety guidelines and institutional exposure policies for booked sessions.
                </p>
              </div>
              {profile?.safetyConsent?.accepted
                ? <Status value="VERIFIED" />
                : <span className="inline-block rounded-full bg-slate-100 px-2.5 py-1 text-xs font-semibold text-slate-700">
                  Status unavailable
                </span>}
            </div>
            <div className="rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm text-slate-700">
              Participants must follow host industry safety rules, supervisor instructions and personal protective
              requirements during industrial exposure activities. Consent records are versioned per booking once enabled.
            </div>
            <label className="flex items-start gap-3 text-sm">
              <input
                type="checkbox"
                className="mt-1"
                checked={profile?.safetyConsent?.accepted ?? false}
                onChange={() => {}}
                disabled={apiUnavailable}
              />
              <span className={apiUnavailable ? 'text-slate-500' : 'text-slate-800'}>
                I have read and agree to the ExpoSync industrial exposure safety guidelines.
              </span>
            </label>
            <div className="flex flex-wrap items-center gap-3">
              <button type="submit" className={button} disabled={apiUnavailable}>
                Submit safety consent
              </button>
              {apiUnavailable && (
                <span className="text-xs text-slate-600">
                  Submission is disabled until the Student Safety Consent endpoint is available.
                </span>
              )}
            </div>
          </form>
        </div>
      )}
    </Loading>
  )
}

type ModuleSpec = {
  heading: string
  summary: string
  dependency: string
  capabilities: string[]
  tableHeaders: string[]
  emptyMessage: string
}

const moduleSpecs: Record<
  Exclude<StudentModuleKey, '' | 'profile' | 'opportunities' | 'bookings' | 'settings'>,
  ModuleSpec
> = {
  attendance: {
    heading: 'QR attendance & manual corrections',
    summary:
      'Check in and out of active sessions using rotating session QR codes or your participant QR pass, and request manual corrections when needed.',
    dependency: 'Pending Attendance QR & Correction endpoints from Developer 1.',
    capabilities: [
      'Scan rotating host session QR challenges or display your participant QR code',
      'Track check-in, check-out and verified attendance records per session',
      'Submit documented manual attendance correction requests for review',
    ],
    tableHeaders: ['Session', 'Method', 'Check-in', 'Check-out', 'Status'],
    emptyMessage: 'No attendance sessions or scan events are recorded yet.',
  },
  projects: {
    heading: 'Live industry projects & milestones',
    summary:
      'Collaborate in individual or team industry projects, view assigned mentors, and upload milestone deliverables.',
    dependency: 'Pending Project, Team & Milestone Submission endpoints from Developer 1.',
    capabilities: [
      'View assigned individual or team project workspace and mentor details',
      'Track milestone sequence numbers, due dates and revision history',
      'Submit milestone deliverables and inspect mentor feedback',
    ],
    tableHeaders: ['Project', 'Mode / Team', 'Next milestone', 'Due date', 'Status'],
    emptyMessage: 'No active or completed industry projects are assigned yet.',
  },
  assessments: {
    heading: 'Skill assessments & college reviews',
    summary:
      'Inspect industry supervisor rubric evaluations and verify college review approval before skills enter your passport.',
    dependency: 'Pending Assessment & College Review endpoints from Developer 1.',
    capabilities: [
      'View skill rubric scores and assessor feedback per exposure',
      'Track college review status (Submitted, College Review, Approved, Returned)',
      'Review only college-approved outcomes eligible for Exposure Passport credit',
    ],
    tableHeaders: ['Exposure', 'Assessor', 'Score summary', 'College review', 'Status'],
    emptyMessage: 'No industry assessments or college reviews are available yet.',
  },
  certificates: {
    heading: 'Exposure certificates',
    summary:
      'Access digitally generated and uploaded completion certificates tied to verified bookings and approved assessments.',
    dependency: 'Pending Certificate issuance & download endpoints from Developer 1.',
    capabilities: [
      'View issued certificates with unique public serial numbers',
      'Download verified PDF or image certificate files',
      'Check certificate validity and revocation state',
    ],
    tableHeaders: ['Certificate', 'Exposure / Program', 'Source', 'Issued', 'Status'],
    emptyMessage: 'No certificates have been issued to your account yet.',
  },
  passport: {
    heading: 'Verified exposure passport',
    summary:
      'Your cumulative record of verified industrial exposure, approved skill assessments and earned certificates with revocable public sharing.',
    dependency: 'Pending Exposure Passport & Public Verification Link endpoints from Developer 1.',
    capabilities: [
      'Review verified activity records backed by attendance, assessments and certificates',
      'Generate, copy or revoke student-controlled public passport verification links',
      'Control minimal disclosure preferences for external recruiters and reviewers',
    ],
    tableHeaders: ['Record type', 'Program / Industry', 'Verified evidence', 'Date', 'State'],
    emptyMessage: 'No verified exposure passport records are available yet.',
  },
  messages: {
    heading: 'Messages & exposure threads',
    summary:
      'Communicate within authorized threads linked to your bookings, custom requests or project teams.',
    dependency: 'Pending Messaging & Notification endpoints from Developer 1.',
    capabilities: [
      'Read and reply to college coordinator and industry mentor messages',
      'Keep communication scoped to verified bookings and project memberships',
      'Receive delivery status updates across in-app, email and SMS channels',
    ],
    tableHeaders: ['Thread', 'Participant scope', 'Last message', 'Updated'],
    emptyMessage: 'No conversations are available yet.',
  },
}

function PlaceholderModulePanel({ sectionKey }: { sectionKey: keyof typeof moduleSpecs }) {
  const spec = moduleSpecs[sectionKey]
  return (
    <div className="space-y-6">
      <PendingApiNotice message={`${spec.dependency} Interactive actions are disabled until backend integration is ready.`} />

      <section className={panel + ' p-6'}>
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="max-w-2xl">
            <h2 className="text-lg font-semibold">{spec.heading}</h2>
            <p className="mt-2 text-sm text-slate-600">{spec.summary}</p>
          </div>
          <span className="inline-block rounded-full bg-slate-100 px-3 py-1 text-xs font-semibold text-slate-700">
            Upcoming integration
          </span>
        </div>
        <ul className="mt-4 list-disc space-y-1.5 pl-5 text-sm text-slate-700">
          {spec.capabilities.map(item => (
            <li key={item}>{item}</li>
          ))}
        </ul>
        <div className="mt-5 flex flex-wrap gap-3">
          <button type="button" className={secondary} disabled>
            Action unavailable (pending API)
          </button>
          <Link to={root} className={secondary}>
            Back to overview
          </Link>
        </div>
      </section>

      <Table headers={spec.tableHeaders} empty={spec.emptyMessage}>
        {null}
      </Table>
    </div>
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
    case 'settings':
      content = <AccountSettingsPanel account={account} collegeName={dashboardState.data?.collegeName ?? null} />
      break
    default:
      content = <PlaceholderModulePanel sectionKey={section.key} />
  }

  const headerInstitution = dashboardState.data?.collegeName ?? 'Student portal'

  return (
    <div className="min-h-dvh bg-slate-50 text-slate-900 lg:flex">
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
        <header className="flex min-h-16 items-center justify-between gap-3 border-b border-slate-200 bg-white px-4 sm:px-8">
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

          <details className="relative">
            <summary className="flex cursor-pointer list-none items-center gap-2 rounded-lg px-2 py-1 text-sm font-semibold hover:bg-slate-100">
              <span className="grid size-8 place-items-center rounded-full bg-teal-100 text-xs text-teal-900">ST</span>
              <span className="hidden max-w-40 truncate sm:inline">{`Student #${account.id}`}</span>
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
          {content}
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
