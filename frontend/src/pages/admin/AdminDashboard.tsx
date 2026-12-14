import { lazy, useState } from 'react'
import { Link, NavLink, Navigate, useLocation, useNavigate } from 'react-router'
import {
  Activity, Bell, Building2, ChevronDown, ChevronRight, ClipboardCheck, CreditCard, Factory, FolderKanban, GraduationCap, Inbox,
  LayoutDashboard, LogOut, Menu, PanelLeftClose, Settings, ShieldCheck, Star, Users, X,
} from 'lucide-react'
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
import { homePortal } from '../../context/authSession'
import { useAuth } from '../../context/useAuth'
import { GoogleConnection } from '../../layouts/PortalShell'
import { Loading, Pagination, Status, Table, panel, secondary } from './AdminComponents'
import { dateTime, humanize, useAdminData } from './adminData'
import type { Audit, Overview, Page, Person } from './adminData'

const NotificationsPanel = lazy(() => import('../../components/notifications/NotificationsPanel'))
const ReviewPanel = lazy(() => import('../../components/reviews/ReviewPanel'))
const AdminSubscriptionPanel = lazy(() => import('../../components/subscriptions/AdminSubscriptionPanel'))
const AdminProjectPanel = lazy(() => import('../../components/projects/AdminProjectPanel'))
const AdminCustomRequestsPanel = lazy(() => import('../../components/requests/AdminCustomRequestsPanel'))
const Organizations = lazy(() =>
  import('./Directories').then(module => ({ default: module.Organizations })),
)
const People = lazy(() =>
  import('./Directories').then(module => ({ default: module.People })),
)

const root = '/portals/admin'
const sections = [
  { key: '', title: 'Overview', icon: LayoutDashboard },
  { key: 'colleges', title: 'Colleges', icon: Building2 },
  { key: 'industries', title: 'Industries', icon: Factory },
  { key: 'students', title: 'Students', icon: GraduationCap },
  { key: 'users', title: 'User management', icon: Users },
  { key: 'verification', title: 'Verification requests', icon: ClipboardCheck },
  { key: 'projects', title: 'Live projects', icon: FolderKanban },
  { key: 'custom-requests', title: 'Custom requests', icon: Inbox },
  { key: 'reviews', title: 'Review moderation', icon: Star },
  { key: 'subscriptions', title: 'Subscriptions', icon: CreditCard },
  { key: 'notifications', title: 'Notifications', icon: Bell },
  { key: 'audit', title: 'Audit logs', icon: Activity },
  { key: 'settings', title: 'Account settings', icon: Settings },
]

const summary = [
  { key: 'colleges', title: 'Registered colleges', icon: Building2, verified: 'verifiedColleges', to: 'colleges', accent: 'gold' },
  { key: 'industries', title: 'Registered industries', icon: Factory, verified: 'verifiedIndustries', to: 'industries', accent: 'emerald' },
  { key: 'students', title: 'Registered students', icon: GraduationCap, to: 'students', accent: 'violet' },
  { key: 'activeUsers', title: 'Active users', icon: Users, to: 'users', accent: 'gold' },
  { key: 'pendingOrganizations', title: 'Pending approvals', icon: ClipboardCheck, to: 'verification', accent: 'amber' },
  { key: 'restrictedUsers', title: 'Suspended or disabled users', icon: ShieldCheck, to: 'users', accent: 'rose' },
] as const

function OverviewPanel() {
  const result = useAdminData<Overview>('/admin/overview')
  return <Loading result={result}>
    {result.data && <>
      <PortalWelcomeBanner
        eyebrow="Platform Governance"
        heading="Oversee the ExpoSync ecosystem."
        description="Monitor institutional verification, active user governance, review moderation, and audit activity across all portals."
      />
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
        {summary.map((item, idx) => <MetricCard
          key={item.key}
          index={idx}
          label={item.title}
          value={result.data!.statistics[item.key]}
          hint={'verified' in item ? `${result.data!.statistics[item.verified].toLocaleString()} verified` : undefined}
          icon={item.icon}
          accent={item.accent}
          to={root + '/' + item.to}
        />)}
      </div>
      <div className="mt-7 grid gap-6 xl:grid-cols-2">
        <section className="min-w-0"><h2 className="mb-3 text-lg font-semibold">Recent registrations</h2>
          <Table headers={['Applicant', 'Institution type', 'Registered']} empty="No registrations yet.">
            {!!result.data.recentRegistrations.length && result.data.recentRegistrations.map(registration => <tr key={registration.id}>
              <td className="font-medium">{registration.name}</td><td>{humanize(registration.type)}</td>
              <td className="whitespace-nowrap text-[var(--text-muted)]">{dateTime(registration.createdAt)}</td>
            </tr>)}
          </Table>
        </section>
        <section className="min-w-0">
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-lg font-semibold">Recent administrative activity</h2>
            <Link className="text-sm font-semibold text-[var(--accent-primary)] hover:underline" to={root + '/audit'}>View audit logs</Link>
          </div>
          <AuditTable events={result.data.recentActivity} compact />
        </section>
      </div>
    </>}
  </Loading>
}

function AuditTable({ events, compact }: { events?: Audit[]; compact?: boolean }) {
  const headers = compact ? ['Action', 'Target', 'Time'] : ['Action', 'Actor ID', 'Target', 'Time', 'Outcome', 'Reason']
  return <Table headers={headers} empty="No administrative activity has been recorded.">
    {!!events?.length && events.map(event => <tr key={event.id}>
      <td className="font-medium">{humanize(event.action)}</td>
      {!compact && <td>{event.actorId}</td>}
      <td className="whitespace-nowrap">{humanize(event.targetType)} #{event.targetId}</td>
      <td className="whitespace-nowrap">{dateTime(event.occurredAt)}</td>
      {!compact && <><td><Status value={event.outcome} /></td><td className="min-w-36 break-words">{event.reason ?? '—'}</td></>}
    </tr>)}
  </Table>
}

function AuditLog() {
  const [page, onPage] = useState(0)
  const result = useAdminData<Page<Audit>>('/admin/audit?page=' + page)
  return <Loading result={result}>
    <AuditTable events={result.data?.items} />
    {result.data && <Pagination data={result.data} onPage={onPage} />}
  </Loading>
}

function AccountSettings({ id, googleLinked, passwordAvailable }: {
  id: number; googleLinked: boolean; passwordAvailable: boolean
}) {
  const profile = useAdminData<Person>('/admin/users/' + id)
  return <>
    <Loading result={profile}>
      {profile.data && <section className={panel + ' p-5'}><h2 className="text-lg font-semibold">Administrator profile</h2>
        <dl className="mt-4 grid gap-4 text-sm sm:grid-cols-2">
          <div><dt className="text-[var(--text-muted)]">Email</dt><dd className="break-all font-medium">{profile.data.email}</dd></div>
          <div><dt className="text-[var(--text-muted)]">Access</dt><dd className="font-medium">Platform administrator</dd></div>
        </dl>
      </section>}
    </Loading>
    <GoogleConnection portal="admin" googleLinked={googleLinked} passwordAvailable={passwordAvailable} />
  </>
}

export default function AdminDashboard() {
  const { account, loading, logout } = useAuth()
  const path = useLocation().pathname
  const navigate = useNavigate()
  const [collapsed, setCollapsed] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)
  useMobileDrawerEscape(mobileOpen, () => setMobileOpen(false))
  const [logoutError, setLogoutError] = useState(false)
  const [signingOut, setSigningOut] = useState(false)
  const admin = account?.roles.includes('PLATFORM_ADMIN')
  const section = sections.find(item => path === (item.key ? root + '/' + item.key : root) || path === (item.key ? root + '/' + item.key + '/' : root + '/'))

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

  if (loading) return <main className="p-8" role="status">Checking your session…</main>
  if (!account) return <Navigate to="/login" replace />
  if (!admin) return <Navigate to={'/portals/' + homePortal(account.roles)} replace />
  if (!section) return <Navigate to={root} replace />

  let content
  switch (section.key) {
    case 'colleges': content = <Organizations key="college" kind="COLLEGE" />; break
    case 'industries': content = <Organizations key="industry" kind="INDUSTRY" />; break
    case 'verification': content = <Organizations key="queue" queue />; break
    case 'students': content = <People key="students" students actor={account.id} />; break
    case 'users': content = <People key="users" actor={account.id} />; break
    case 'projects': content = <AdminProjectPanel />; break
    case 'custom-requests': content = <AdminCustomRequestsPanel />; break
    case 'reviews': content = <ReviewPanel roleMode="admin" canModerate />; break
    case 'subscriptions': content = <AdminSubscriptionPanel />; break
    case 'notifications':
      content = (
        <NotificationsPanel
          onNavigateType={type => {
            if (type === 'ORGANIZATION_APPROVAL') navigate(root + '/verification')
            else if (type === 'SUBSCRIPTION_UPDATE') navigate(root + '/subscriptions')
            else navigate(root + '/audit')
          }}
        />
      )
      break
    case 'audit': content = <AuditLog />; break
    case 'settings': content = <AccountSettings id={account.id} googleLinked={account.googleLinked} passwordAvailable={account.passwordAvailable} />; break
    default: content = <OverviewPanel />
  }

  return <div className="min-h-dvh bg-[var(--bg-page)] text-[var(--text-primary)] lg:flex">
    <a href="#admin-content" className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-50 focus:bg-[var(--bg-surface)] focus:p-3">Skip to content</a>
    <MobileDrawerBackdrop open={mobileOpen} onClose={() => setMobileOpen(false)} />
    <aside id="admin-sidebar" className={floatingSidebarClass(mobileOpen, collapsed)}>
      <div className="flex h-20 items-center justify-between border-b border-[#55462B]/40 px-5">
        <Link to={root} aria-label="ExpoSync dashboard" onClick={() => setMobileOpen(false)} className="flex items-center gap-3">
          <span className={sidebarLogoClass}><ShieldCheck size={20} /></span>
          <span className={`text-lg font-bold tracking-tight ${collapsed ? 'lg:hidden' : ''}`}>ExpoSync</span>
        </Link>
        <button type="button" className="rounded p-2 text-[#D4C5AA] hover:bg-[#B68B35]/15 lg:hidden" aria-label="Close navigation" onClick={() => setMobileOpen(false)}><X size={20} /></button>
      </div>
      <nav aria-label="Administration" className="space-y-1 px-3 py-4">
        {sections.map(item => <NavLink to={item.key ? root + '/' + item.key : root} key={item.key} end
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
            aria-controls="admin-sidebar" aria-expanded={mobileOpen} onClick={() => setMobileOpen(!mobileOpen)}><Menu size={20} /></button>
          <button type="button" className="hidden shrink-0 rounded-lg p-2 text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)] lg:block"
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'} aria-controls="admin-sidebar" aria-expanded={!collapsed}
            onClick={() => setCollapsed(!collapsed)}><PanelLeftClose size={20} /></button>
          <span className="truncate text-sm font-semibold text-[var(--text-secondary)]">Platform Admin</span>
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
            <span className={topBarAvatarClass}>PA</span>
            <span className="hidden sm:inline">Administrator</span><ChevronDown size={15} />
          </summary>
          <div className={panel + ' expo-modal-in absolute right-0 z-30 mt-2 w-48 border-[var(--border-gold)]/45 p-1 shadow-[var(--shadow-lg)]'}>
            <Link to={root + '/settings'} onClick={event => event.currentTarget.closest('details')?.removeAttribute('open')}
              className="block rounded px-3 py-2 text-sm text-[var(--text-primary)] hover:bg-[var(--bg-surface-secondary)]">Account settings</Link>
            <button type="button" onClick={() => void signOut()} disabled={signingOut} className="flex w-full items-center gap-2 rounded px-3 py-2 text-left text-sm text-[var(--text-primary)] hover:bg-[var(--bg-surface-secondary)]">
              <LogOut size={15} /> {signingOut ? 'Signing out…' : 'Sign out'}
            </button>
          </div>
        </details>
        </div>
      </header>
      <main id="admin-content" className="mx-auto w-full max-w-[94rem] px-4 py-7 sm:px-8">
        <nav aria-label="Breadcrumb" className="mb-3 flex items-center gap-2 text-sm text-[var(--text-muted)]">
          <Link to={root} className="hover:underline">Administration</Link><ChevronRight size={14} />
          <span aria-current="page" className="font-medium text-[var(--text-primary)]">{section.title}</span>
        </nav>
        <h1 className="mb-6 text-3xl font-bold tracking-tight">{section.title}</h1>
        {logoutError && <div className="mb-4 flex items-center gap-3" role="alert">
          <p>Server sign-out could not be confirmed.</p><button className={secondary} onClick={() => void signOut()}>Retry sign out</button>
        </div>}
        <RouteLoadGuard compact label={`Loading ${section.title.toLowerCase()}…`}>
          {content}
        </RouteLoadGuard>
      </main>
    </div>
  </div>
}
