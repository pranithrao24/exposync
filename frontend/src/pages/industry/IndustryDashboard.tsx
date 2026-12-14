import axios from 'axios'
import { lazy, useEffect, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import {
  Award, Bell, Building2, BriefcaseBusiness, CalendarCheck, ChevronDown, ChevronRight, ClipboardCheck,
  CreditCard, FolderKanban, Inbox, LayoutDashboard, LogOut, Menu, MessageSquare, PanelLeftClose,
  QrCode, Settings, Star, Users, X,
} from 'lucide-react'
import { Link, NavLink, Navigate, useLocation, useNavigate } from 'react-router'
import NotificationBell from '../../components/notifications/NotificationBell'
import { RouteLoadGuard } from '../../components/RouteLoadGuard'
import {
  MobileDrawerBackdrop,
  PortalWelcomeBanner,
} from '../../components/ui/DashboardChrome'
import {
  floatingSidebarClass,
  sidebarLogoClass,
  sidebarNavItemClass,
  topBarAvatarClass,
  topBarClass,
  useMobileDrawerEscape,
} from '../../components/ui/dashboardChromeStyles'
import { MetricCard } from '../../components/ui/MetricCard'
import { ThemeToggle } from '../../components/ui/ThemeToggle'

const IndustryAssessmentPanel = lazy(() => import('../../components/assessments/IndustryAssessmentPanel'))
const IndustryAttendancePanel = lazy(() => import('../../components/attendance/IndustryAttendancePanel'))
const IndustryBookingPanel = lazy(() => import('../../components/bookings/IndustryBookingPanel'))
const IndustryCertificatePanel = lazy(() => import('../../components/certificates/IndustryCertificatePanel'))
const MessagingPanel = lazy(() => import('../../components/messaging/MessagingPanel'))
const NotificationsPanel = lazy(() => import('../../components/notifications/NotificationsPanel'))
const IndustryProjectPanel = lazy(() => import('../../components/projects/IndustryProjectPanel'))
const RequestReviewPanel = lazy(() => import('../../components/requests/RequestReviewPanel'))
const ReviewPanel = lazy(() => import('../../components/reviews/ReviewPanel'))
const OrganizationSubscriptionPanel = lazy(() => import('../../components/subscriptions/OrganizationSubscriptionPanel'))
import type { Booking } from '../../types/booking'
import { authorized, homePortal, portalRoles } from '../../context/authSession'
import { useAuth } from '../../context/useAuth'
import { GoogleConnection } from '../../layouts/PortalShell'
import { Filters, Loading, SelectFilter, Status, Table, button, field, panel, secondary } from '../admin/AdminComponents'
import { dateTime, humanize, useAdminData } from '../admin/adminData'

const IndustryOpportunitiesPanel = lazy(() => import('./IndustryOpportunitiesPanel'))

const root = '/portals/industry'

type Overview = {
  industryId: number
  industryName: string
  accountName: string
  accountEmail: string
  industryRole: string
  canManageStaff: boolean
  activeSupervisors: number | null
  activeMentors: number | null
  pendingInvitations: number | null
  recentActivity: Activity[]
}
type IndustryProfile = {
  industryId: number
  industryName: string
  verificationStatus: string
  accountName: string
  accountEmail: string
  industryType: string | null
  description: string | null
  address: string | null
  contactEmail: string | null
  contactPhone: string | null
  website: string | null
}
type StaffMember = {
  userId: number | null
  invitationId: number | null
  name: string
  email: string
  role: string
  status: string
  accountStatus: string
  emailVerified: boolean
  createdAt: string
}
type Activity = { id: number; action: string; targetType: string; targetId: number; details: string | null; occurredAt: string }

const sections = [
  { key: '', title: 'Overview', icon: LayoutDashboard },
  { key: 'profile', title: 'Industry Profile', icon: Building2 },
  { key: 'opportunities', title: 'Opportunities', icon: BriefcaseBusiness },
  { key: 'bookings', title: 'Bookings', icon: CalendarCheck },
  { key: 'attendance', title: 'Attendance', icon: QrCode },
  { key: 'projects', title: 'Projects', icon: FolderKanban },
  { key: 'assessments', title: 'Assessments', icon: ClipboardCheck },
  { key: 'certificates', title: 'Certificates', icon: Award },
  { key: 'reviews', title: 'Reviews & Feedback', icon: Star },
  { key: 'messages', title: 'Messages', icon: MessageSquare },
  { key: 'notifications', title: 'Notifications', icon: Bell },
  { key: 'requests', title: 'Requests', icon: Inbox },
  { key: 'staff', title: 'Supervisors & Mentors', icon: Users, adminOnly: true },
  { key: 'subscription', title: 'Subscription', icon: CreditCard },
  { key: 'settings', title: 'Account Settings', icon: Settings },
]

function errorText(failure: unknown, fallback: string) {
  if (!axios.isAxiosError(failure)) return fallback
  if (failure.response?.status === 400) return 'Check the details and try again.'
  if (failure.response?.status === 403) return 'Your account does not have permission to make this change.'
  if (failure.response?.status === 404) return 'This record is no longer available in your industry.'
  if (failure.response?.status === 409) return 'This record conflicts with an existing account or has changed. Review the latest data.'
  if (failure.response?.status === 503) return 'Email delivery is not configured. No invitation was created.'
  if (!failure.response) return 'ExpoSync could not be reached. Check your connection and try again.'
  return fallback
}

function ActivityTable({ events }: { events: Activity[] }) {
  return <Table headers={['Action', 'Target', 'Details', 'Time']} empty="No industry activity has been recorded.">
    {!!events.length && events.map(event => <tr key={event.id}>
      <td className="font-medium">{humanize(event.action)}</td>
      <td>{humanize(event.targetType)} #{event.targetId}</td>
      <td className="max-w-64 break-words">{event.details ?? '—'}</td>
      <td className="whitespace-nowrap">{dateTime(event.occurredAt)}</td>
    </tr>)}
  </Table>
}

function OverviewPanel({ result }: { result: ReturnType<typeof useAdminData<Overview>> }) {
  const roleText = result.data?.industryRole ?? ''
  const banner = result.data?.canManageStaff
    ? {
        eyebrow: 'Industry Administration',
        heading: 'Shape the future of industry-ready talent.',
        description: 'Publish industrial exposure opportunities, coordinate staff invitations, approve bookings, and issue verified certificates.',
      }
    : roleText.includes('MENTOR') && !roleText.includes('SUPERVISOR')
      ? {
          eyebrow: 'Industry Mentorship',
          heading: 'Inspire, guide and develop emerging talent.',
          description: 'Review assigned live project submissions, evaluate participant skills, and provide structured mentor feedback.',
        }
      : {
          eyebrow: 'Industry Supervision',
          heading: 'Manage meaningful practical experiences.',
          description: 'Oversee assigned exposure sessions, verify participant attendance via QR passes, and monitor operational readiness.',
        }

  return <Loading result={result}>
    {result.data && <>
      <PortalWelcomeBanner eyebrow={banner.eyebrow} heading={banner.heading} description={banner.description} />
      {result.data.canManageStaff ? <>
        <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
          {[
            { title: 'Active supervisors', value: result.data.activeSupervisors ?? 0, icon: Users, accent: 'gold' as const },
            { title: 'Active mentors', value: result.data.activeMentors ?? 0, icon: Users, accent: 'emerald' as const },
            { title: 'Pending invitations', value: result.data.pendingInvitations ?? 0, icon: BriefcaseBusiness, accent: 'amber' as const },
          ].map((item, idx) => (
            <MetricCard
              key={item.title}
              index={idx}
              label={item.title}
              value={item.value}
              icon={item.icon}
              accent={item.accent}
            />
          ))}
        </div>
        <section className="mt-7">
          <h2 className="mb-3 text-lg font-semibold">Recent industry activity</h2>
          <ActivityTable events={result.data.recentActivity} />
        </section>
      </> : <section className={panel + ' p-6'}>
        <h2 className="text-lg font-semibold">Your industry account</h2>
        <p className="mt-2 text-sm text-[var(--text-muted)]">
          You are signed in as an industry {result.data.industryRole.split(', ').map(humanize).join(' / ')}.
          Staff administration is available to industry administrators.
        </p>
        <Link className={button + ' mt-5'} to={root + '/profile'}>View industry profile</Link>
      </section>}
    </>}
  </Loading>
}

function ProfilePanel({ revision, saved, editable }: { revision: number; saved: () => void; editable: boolean }) {
  const result = useAdminData<IndustryProfile>('/industry/profile', revision)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setBusy(true)
    setError('')
    setMessage('')
    try {
      await authorized('put', '/industry/profile', {
        industryType: String(form.get('industryType')).trim(),
        description: String(form.get('description')).trim(),
        address: String(form.get('address')).trim(),
        contactEmail: String(form.get('contactEmail')).trim(),
        contactPhone: String(form.get('contactPhone')).trim(),
        website: String(form.get('website')).trim(),
      })
      setMessage('Industry profile saved.')
      saved()
    } catch (failure) {
      setError(errorText(failure, 'The industry profile could not be saved. Check the contact details and try again.'))
    } finally {
      setBusy(false)
    }
  }

  return <Loading result={result}>
    {result.data && <form key={revision} className={panel + ' max-w-3xl space-y-4 p-6'}
      onSubmit={event => void submit(event)}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div><h2 className="text-lg font-semibold">Organization details</h2>
          <p className="mt-1 text-sm text-[var(--text-muted)]">
            Industry name and verification status are managed by Platform Admin.
            {editable ? '' : ' Only an industry administrator can edit profile details.'}
          </p></div>
        <Status value={result.data.verificationStatus} />
      </div>
      <label className="block text-sm font-medium">Industry name
        <input className={field + ' mt-1'} value={result.data.industryName} readOnly aria-readonly="true" />
      </label>
      <label className="block text-sm font-medium">Industry type
        <input className={field + ' mt-1'} name="industryType" maxLength={120}
          defaultValue={result.data.industryType ?? ''} disabled={!editable || busy} />
      </label>
      <label className="block text-sm font-medium">Description
        <textarea className={field + ' mt-1'} name="description" rows={3} maxLength={1000}
          defaultValue={result.data.description ?? ''} disabled={!editable || busy} />
      </label>
      <label className="block text-sm font-medium">Address
        <textarea className={field + ' mt-1'} name="address" rows={2} maxLength={500}
          defaultValue={result.data.address ?? ''} disabled={!editable || busy} />
      </label>
      <div className="grid gap-4 sm:grid-cols-2">
        <label className="block text-sm font-medium">Contact email
          <input className={field + ' mt-1'} name="contactEmail" type="email" maxLength={254}
            defaultValue={result.data.contactEmail ?? ''} disabled={!editable || busy} />
        </label>
        <label className="block text-sm font-medium">Contact phone
          <input className={field + ' mt-1'} name="contactPhone" type="tel" maxLength={40}
            defaultValue={result.data.contactPhone ?? ''} disabled={!editable || busy} />
        </label>
      </div>
      <label className="block text-sm font-medium">Website
        <input className={field + ' mt-1'} name="website" type="url" maxLength={255}
          defaultValue={result.data.website ?? ''} disabled={!editable || busy} placeholder="https://example.com" />
      </label>
      {message && <p role="status" className="text-sm text-[var(--accent-primary)]">{message}</p>}
      {error && <p role="alert" className="text-sm text-[var(--status-error-text)]">{error}</p>}
      {editable && <button className={button} disabled={busy}>{busy ? 'Saving…' : 'Save profile'}</button>}
    </form>}
  </Loading>
}

function StaffPanel() {
  const [revision, setRevision] = useState(0)
  const [search, setSearch] = useState('')
  const [role, setRole] = useState('')
  const [status, setStatus] = useState('')
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const params = new URLSearchParams({ search, role, status })
  const result = useAdminData<StaffMember[]>('/industry/staff?' + params, revision)

  async function invite(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const formElement = event.currentTarget
    const form = new FormData(formElement)
    setBusy(true)
    setError('')
    setMessage('')
    try {
      await authorized('post', '/industry/staff', {
        displayName: String(form.get('displayName')).trim(),
        email: String(form.get('email')).trim(),
        role: String(form.get('role')),
      })
      formElement.reset()
      setMessage('Invitation email queued. The invitee chooses their password or signs in with their existing industry account.')
      setRevision(value => value + 1)
    } catch (failure) {
      setError(errorText(failure, 'The staff invitation could not be created. Check the details and email configuration.'))
    } finally {
      setBusy(false)
    }
  }

  return <>
    <form className={panel + ' mb-5 grid gap-3 p-4 sm:grid-cols-2 xl:grid-cols-4'} onSubmit={event => void invite(event)}>
      <label className="text-sm font-medium">Staff member name
        <input className={field + ' mt-1'} name="displayName" maxLength={120} required disabled={busy} />
      </label>
      <label className="text-sm font-medium">Email
        <input className={field + ' mt-1'} name="email" type="email" maxLength={254} required disabled={busy} />
      </label>
      <label className="text-sm font-medium">Role
        <select className={field + ' mt-1'} name="role" required disabled={busy}>
          <option value="INDUSTRY_SUPERVISOR">Supervisor</option>
          <option value="INDUSTRY_MENTOR">Mentor</option>
        </select>
      </label>
      <button className={button + ' self-end'} disabled={busy}>{busy ? 'Sending…' : 'Invite staff member'}</button>
    </form>
    <p className="mb-4 text-sm text-[var(--text-muted)]">
      Existing accounts can only join the same industry and must accept while signed in. Invitations expire after 24 hours.
    </p>
    {message && <p role="status" className="mb-3 text-sm text-[var(--accent-primary)]">{message}</p>}
    {error && <p role="alert" className="mb-3 text-sm text-[var(--status-error-text)]">{error}</p>}
    <Filters onSearch={setSearch}>
      <SelectFilter label="Role" value={role} options={['INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR']} onChange={setRole} />
      <SelectFilter label="Status" value={status} options={['INVITED', 'ACTIVE', 'INACTIVE']} onChange={setStatus} />
    </Filters>
    <Loading result={result}>
      <Table headers={['Staff member', 'Role', 'Status', 'Account', 'Email verification', 'Action']}
        empty="No supervisors, mentors or pending invitations match these filters.">
        {!!result.data?.length && result.data.map(member => <StaffRow key={`${member.role}-${member.userId ?? member.invitationId}`}
          member={member} changed={() => setRevision(value => value + 1)} />)}
      </Table>
    </Loading>
  </>
}

function StaffRow({ member, changed }: { member: StaffMember; changed: () => void }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function update() {
    setBusy(true)
    setError('')
    try {
      if (member.userId !== null) {
        await authorized('patch', `/industry/staff/${member.userId}/status`, {
          role: member.role,
          active: member.status !== 'ACTIVE',
        })
      } else if (member.invitationId !== null) {
        await authorized('post', `/industry/invitations/${member.invitationId}/revoke`)
      }
      changed()
    } catch (failure) {
      setError(errorText(failure, 'The staff status could not be updated.'))
    } finally {
      setBusy(false)
    }
  }

  return <tr>
    <td className="min-w-48"><p className="font-medium">{member.name}</p>
      <p className="text-xs text-[var(--text-muted)]">{member.email}</p>
      {error && <p role="alert" className="mt-1 text-xs text-[var(--status-error-text)]">{error}</p>}
    </td>
    <td>{humanize(member.role)}</td>
    <td><Status value={member.status} /></td>
    <td><Status value={member.accountStatus} /></td>
    <td>{member.emailVerified ? 'Verified' : 'Not verified'}</td>
    <td>{member.userId !== null || member.invitationId !== null
      ? <button className={secondary} disabled={busy} onClick={() => void update()}>
        {busy ? 'Updating…' : member.invitationId !== null ? 'Revoke invitation'
          : member.status === 'ACTIVE' ? 'Deactivate' : 'Reactivate'}
      </button> : '—'}</td>
  </tr>
}

function AccountSettings({ overview, account }: {
  overview?: Overview
  account: { id: number; roles: string[]; googleLinked: boolean; passwordAvailable: boolean }
}) {
  return <>
    <section className={panel + ' p-5'}>
      <h2 className="text-lg font-semibold">Industry account</h2>
      <dl className="mt-4 grid gap-4 text-sm sm:grid-cols-2">
        <div><dt className="text-[var(--text-muted)]">Name</dt><dd className="mt-1 font-medium">{overview?.accountName ?? '—'}</dd></div>
        <div><dt className="text-[var(--text-muted)]">Email</dt><dd className="mt-1 break-all font-medium">{overview?.accountEmail ?? '—'}</dd></div>
        <div><dt className="text-[var(--text-muted)]">Industry</dt><dd className="mt-1 font-medium">{overview?.industryName ?? '—'}</dd></div>
        <div><dt className="text-[var(--text-muted)]">Roles</dt><dd className="mt-1 font-medium">{account.roles.map(humanize).join(', ')}</dd></div>
      </dl>
    </section>
    <GoogleConnection portal="industry" googleLinked={account.googleLinked} passwordAvailable={account.passwordAvailable} />
  </>
}

function IndustryDashboardContent({ account }: { account: NonNullable<ReturnType<typeof useAuth>['account']> }) {
  const { logout } = useAuth()
  const path = useLocation().pathname
  const navigate = useNavigate()
  const [collapsed, setCollapsed] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)
  useMobileDrawerEscape(mobileOpen, () => setMobileOpen(false))
  const [logoutError, setLogoutError] = useState(false)
  const [signingOut, setSigningOut] = useState(false)
  const [revision, setRevision] = useState(0)
  const [attendanceBookingContext, setAttendanceBookingContext] = useState<Booking | null>(null)
  const overviewResult = useAdminData<Overview>('/industry/overview', revision)
  const industryAdmin = account.roles.includes('INDUSTRY_ADMIN')
  const isSupervisor = account.roles.includes('INDUSTRY_SUPERVISOR')
  const canVerifyAttendance = industryAdmin || isSupervisor
  const canManageProjects = industryAdmin || isSupervisor
  const canManageAssessments = industryAdmin || isSupervisor
  const visibleSections = sections.filter(item => !item.adminOnly || industryAdmin)
  const section = visibleSections.find(item =>
    path === (item.key ? root + '/' + item.key : root)
    || path === (item.key ? root + '/' + item.key + '/' : root + '/'))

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
    case 'profile': content = <ProfilePanel revision={revision} saved={() => setRevision(value => value + 1)} editable={industryAdmin} />; break
    case 'opportunities': content = <IndustryOpportunitiesPanel editable={industryAdmin} />; break
    case 'bookings':
      content = (
        <IndustryBookingPanel
          canManage={industryAdmin}
          onOpenAttendance={booking => {
            setAttendanceBookingContext(booking)
            navigate(`${root}/attendance`)
          }}
        />
      )
      break
    case 'attendance':
      content = (
        <IndustryAttendancePanel
          canVerify={canVerifyAttendance}
          canCorrect={industryAdmin}
          selectedBookingContext={attendanceBookingContext}
          onClearBookingContext={() => setAttendanceBookingContext(null)}
        />
      )
      break
    case 'projects':
      content = (
        <IndustryProjectPanel
          canManageProjects={canManageProjects}
          canLoadStaffDirectory={industryAdmin}
          canReviewSubmissions
        />
      )
      break
    case 'assessments':
      content = (
        <IndustryAssessmentPanel
          canManageAssessments={canManageAssessments}
          canEvaluate
          canPublish={industryAdmin}
          canLoadStaffDirectory={industryAdmin}
        />
      )
      break
    case 'certificates':
      content = (
        <IndustryCertificatePanel
          canIssue={industryAdmin}
          canRevoke={industryAdmin}
        />
      )
      break
    case 'reviews':
      content = <ReviewPanel roleMode="industry" canRespond={industryAdmin} />
      break
    case 'messages':
      content = (
        <MessagingPanel
          portal="industry"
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
            if (type === 'SUBSCRIPTION_UPDATE' && industryAdmin) navigate(`${root}/subscription`)
            else if (type === 'INCOMING_MESSAGE') navigate(`${root}/messages`)
            else if (type === 'CUSTOM_REQUEST' && industryAdmin) navigate(`${root}/requests`)
            else navigate(`${root}/bookings`)
          }}
        />
      )
      break
    case 'requests': content = <RequestReviewPanel portal="industry" canApprove={industryAdmin} />; break
    case 'staff': content = <StaffPanel />; break
    case 'subscription':
      content = <OrganizationSubscriptionPanel portal="industry" canManage={industryAdmin} />
      break
    case 'settings': content = <AccountSettings overview={overviewResult.data} account={account} />; break
    default: content = <OverviewPanel result={overviewResult} />
  }

  return <div className="min-h-dvh bg-[var(--bg-page)] text-[var(--text-primary)] lg:flex">
    <a href="#industry-content" className="sr-only focus:not-sr-only focus:fixed focus:left-2 focus:top-2 focus:z-50 focus:bg-[var(--bg-surface)] focus:p-3">Skip to content</a>
    <MobileDrawerBackdrop open={mobileOpen} onClose={() => setMobileOpen(false)} />
    <aside id="industry-sidebar" className={floatingSidebarClass(mobileOpen, collapsed)}>
      <div className="flex h-20 items-center justify-between border-b border-[#55462B]/40 px-5">
        <Link to={root} aria-label="ExpoSync industry dashboard" onClick={() => setMobileOpen(false)} className="flex items-center gap-3">
          <span className={sidebarLogoClass}><Building2 size={20} /></span>
          <span className={`text-lg font-bold tracking-tight ${collapsed ? 'lg:hidden' : ''}`}>ExpoSync</span>
        </Link>
        <button type="button" className="rounded p-2 text-[#D4C5AA] hover:bg-[#B68B35]/15 lg:hidden" aria-label="Close navigation" onClick={() => setMobileOpen(false)}><X size={20} /></button>
      </div>
      <nav aria-label="Industry portal" className="space-y-1 px-3 py-4">
        {visibleSections.map(item => <NavLink to={item.key ? root + '/' + item.key : root} key={item.key} end
          aria-label={item.title} title={collapsed ? item.title : undefined} onClick={() => setMobileOpen(false)}
          className={({ isActive }) => sidebarNavItemClass(isActive, collapsed)}>
          <item.icon size={19} className="shrink-0" /><span className={collapsed ? 'lg:hidden' : ''}>{item.title}</span>
        </NavLink>)}
      </nav>
    </aside>
    <div className="min-w-0 flex-1">
      <header className={topBarClass}>
        <div className="flex min-w-0 items-center gap-2 sm:gap-3">
          <button type="button" className="shrink-0 rounded-lg p-2 text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)] lg:hidden" aria-label="Open navigation"
            aria-controls="industry-sidebar" aria-expanded={mobileOpen} onClick={() => setMobileOpen(!mobileOpen)}><Menu size={20} /></button>
          <button type="button" className="hidden shrink-0 rounded-lg p-2 text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)] lg:block"
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'} aria-controls="industry-sidebar" aria-expanded={!collapsed}
            onClick={() => setCollapsed(!collapsed)}><PanelLeftClose size={20} /></button>
          <span className="truncate text-sm font-semibold text-[var(--text-secondary)]">{overviewResult.data?.industryName ?? 'Industry portal'}</span>
        </div>
        <div className="flex shrink-0 items-center gap-1.5 sm:gap-2">
          <ThemeToggle compact />
          <NotificationBell notificationsPath={root + '/notifications'} />
          <details
            className="relative"
            onKeyDown={event => {
              if (event.key === 'Escape') {
                event.currentTarget.removeAttribute('open')
                event.currentTarget.querySelector('summary')?.focus()
              }
            }}
          >
          <summary className="flex cursor-pointer list-none items-center gap-2 rounded-lg px-2 py-1 text-sm font-semibold hover:bg-[var(--bg-surface-secondary)]">
            <span className={topBarAvatarClass}>IN</span>
            <span className="hidden max-w-40 truncate sm:inline">{overviewResult.data?.accountName ?? 'Industry account'}</span><ChevronDown size={15} />
          </summary>
          <div className={panel + ' expo-modal-in absolute right-0 z-30 mt-2 w-48 border-[var(--border-gold)]/45 p-1 shadow-[var(--shadow-lg)]'}>
            <Link to={root + '/settings'} onClick={event => event.currentTarget.closest('details')?.removeAttribute('open')}
              className="block rounded px-3 py-2 text-sm text-[var(--text-primary)] hover:bg-[var(--bg-surface-secondary)]">Account settings</Link>
            <button type="button" onClick={() => void signOut()} disabled={signingOut}
              className="flex w-full items-center gap-2 rounded px-3 py-2 text-left text-sm text-[var(--text-primary)] hover:bg-[var(--bg-surface-secondary)]">
              <LogOut size={15} /> {signingOut ? 'Signing out…' : 'Sign out'}
            </button>
          </div>
        </details>
        </div>
      </header>
      <main id="industry-content" className="mx-auto w-full max-w-[94rem] px-4 py-7 sm:px-8">
        <nav aria-label="Breadcrumb" className="mb-3 flex items-center gap-2 text-sm text-[var(--text-muted)]">
          <Link to={root} className="hover:underline">Industry portal</Link><ChevronRight size={14} />
          <span aria-current="page" className="font-medium text-[var(--text-primary)]">{section.title}</span>
        </nav>
        <h1 className="mb-6 text-3xl font-bold tracking-tight">{section.title}</h1>
        {logoutError && <div className="mb-4 flex flex-wrap items-center gap-3" role="alert">
          <p>Server sign-out could not be confirmed.</p><button className={secondary} onClick={() => void signOut()}>Retry sign out</button>
        </div>}
        <RouteLoadGuard compact label={`Loading ${section.title.toLowerCase()}…`}>
          {content}
        </RouteLoadGuard>
      </main>
    </div>
  </div>
}

export default function IndustryDashboard() {
  const { account, loading } = useAuth()
  const [authorizedKey, setAuthorizedKey] = useState('')
  const [errorKey, setErrorKey] = useState('')
  const key = account?.roles.some(role => portalRoles.industry.includes(role)) ? `${account.id}:industry` : ''
  useEffect(() => {
    if (!key) return
    let active = true
    authorized('get', '/portals/industry')
      .then(() => { if (active) setAuthorizedKey(key) })
      .catch(() => { if (active) setErrorKey(key) })
    return () => { active = false }
  }, [key])

  if (loading) return <main className="p-8" role="status">Checking your session…</main>
  if (!account) return <Navigate to="/login" replace />
  if (!key) return <Navigate to={`/portals/${homePortal(account.roles)}`} replace />
  if (errorKey === key) return <main className="p-8"><p role="alert">The server could not authorize this portal.</p></main>
  if (authorizedKey !== key) return <main className="p-8" role="status">Checking Industry portal access…</main>
  return <IndustryDashboardContent account={account} />
}
