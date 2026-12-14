import axios from 'axios'
import { lazy, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import {
  Award, BadgeCheck, Bell, BriefcaseBusiness, Building2, CalendarCheck, ChevronDown,
  ChevronRight, ClipboardCheck, ClipboardList, CreditCard, FilePlus2, FolderKanban, GraduationCap,
  LayoutDashboard, LogOut, Menu, MessageSquare, PanelLeftClose, QrCode, Settings, Star, Users, X,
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

const CollegeAssessmentPanel = lazy(() => import('../../components/assessments/CollegeAssessmentPanel'))
const CollegeAttendancePanel = lazy(() => import('../../components/attendance/CollegeAttendancePanel'))
const CollegeBookingPanel = lazy(() => import('../../components/bookings/CollegeBookingPanel'))
const CollegeCertificatePanel = lazy(() => import('../../components/certificates/CollegeCertificatePanel'))
const MessagingPanel = lazy(() => import('../../components/messaging/MessagingPanel'))
const NotificationsPanel = lazy(() => import('../../components/notifications/NotificationsPanel'))
const OpportunityCatalogPanel = lazy(() => import('../../components/opportunities/OpportunityCatalogPanel'))
const CollegeProjectPanel = lazy(() => import('../../components/projects/CollegeProjectPanel'))
const CollegeCustomRequestsPanel = lazy(() => import('../../components/requests/CollegeCustomRequestsPanel'))
const RequestReviewPanel = lazy(() => import('../../components/requests/RequestReviewPanel'))
const ReviewPanel = lazy(() => import('../../components/reviews/ReviewPanel'))
const OrganizationSubscriptionPanel = lazy(() => import('../../components/subscriptions/OrganizationSubscriptionPanel'))
import type { Booking } from '../../types/booking'
import type { Opportunity, OpportunitySession } from '../../types/opportunity'
import { authorized, homePortal, portalRoles } from '../../context/authSession'
import { useAuth } from '../../context/useAuth'
import { GoogleConnection } from '../../layouts/PortalShell'
import { Filters, Loading, Pagination, Status, Table, button, field, panel, secondary } from '../admin/AdminComponents'
import { dateTime, humanize, useAdminData } from '../admin/adminData'
import type { Page } from '../admin/adminData'

const root = '/portals/college'

type Overview = {
  collegeId: number
  collegeName: string
  accountName: string
  accountEmail: string
  totalDepartments: number
  totalStudents: number
  verifiedStudents: number
  pendingStudentRequests: number
  activeFacultyCoordinators: number
  recentActivity: Activity[]
}
type Profile = {
  collegeId: number
  collegeName: string
  verificationStatus: string
  address: string | null
  contactEmail: string | null
  contactPhone: string | null
  website: string | null
}
type Department = { id: number; name: string; active: boolean; studentCount: number; activeCoordinatorCount: number }
type Student = {
  id: number
  name: string
  email: string
  rollNumber: string | null
  departmentId: number | null
  departmentName: string | null
  emailVerified: boolean
  accountStatus: string
  verificationStatus: string
  registeredAt: string
}
type Review = { decision: string; reason: string | null; reviewerName: string; occurredAt: string }
type StudentDetails = { student: Student; history: Review[] }
type Pending = { id: number; name: string; kind: string; email: string }
type Activity = { id: number; action: string; targetType: string; targetId: number; details: string | null; occurredAt: string }
type Coordinator = {
  userId: number | null
  invitationId: number | null
  name: string
  email: string
  departmentId: number
  departmentName: string
  status: string
}

const allSections = [
  { key: '', title: 'Overview', icon: LayoutDashboard },
  { key: 'profile', title: 'College Profile', icon: Building2, adminOnly: true },
  { key: 'departments', title: 'Departments', icon: Building2, adminOnly: true },
  { key: 'coordinators', title: 'Faculty Coordinators', icon: Users, adminOnly: true },
  { key: 'students', title: 'Students', icon: GraduationCap },
  { key: 'verification', title: 'Student Verification', icon: ClipboardCheck },
  { key: 'opportunities', title: 'Opportunities', icon: BriefcaseBusiness },
  { key: 'bookings', title: 'Bookings', icon: CalendarCheck },
  { key: 'attendance', title: 'Attendance', icon: QrCode },
  { key: 'projects', title: 'Projects', icon: FolderKanban },
  { key: 'assessments', title: 'Assessments', icon: Award },
  { key: 'certificates', title: 'Certificates', icon: BadgeCheck },
  { key: 'custom-requests', title: 'Custom Requests', icon: FilePlus2 },
  { key: 'participation-requests', title: 'Participation Requests', icon: ClipboardList },
  { key: 'reviews', title: 'Reviews & Feedback', icon: Star },
  { key: 'messages', title: 'Messages', icon: MessageSquare },
  { key: 'notifications', title: 'Notifications', icon: Bell },
  { key: 'subscription', title: 'Subscription', icon: CreditCard },
  { key: 'settings', title: 'Account Settings', icon: Settings },
]

function errorText(failure: unknown, fallback: string) {
  if (!axios.isAxiosError(failure)) return fallback
  if (failure.response?.status === 409) return 'This record changed or conflicts with an existing record. Review the latest data and try again.'
  if (failure.response?.status === 403) return 'Your account does not have permission to make this change.'
  if (failure.response?.status === 404) return 'This record is no longer available in your college.'
  if (failure.response?.status === 503) return 'Email delivery is not configured. No invitation was created.'
  if (!failure.response) return 'ExpoSync could not be reached. Check your connection and try again.'
  return fallback
}

function RecentActivity({ events }: { events: Activity[] }) {
  return <Table headers={['Action', 'Target', 'Details', 'Time']} empty="No college activity has been recorded.">
    {!!events.length && events.map(event => <tr key={event.id}>
      <td className="font-medium">{humanize(event.action)}</td>
      <td>{humanize(event.targetType)} #{event.targetId}</td>
      <td className="max-w-64 break-words">{event.details ?? '—'}</td>
      <td className="whitespace-nowrap">{dateTime(event.occurredAt)}</td>
    </tr>)}
  </Table>
}

function OverviewPanel({ overview, failed, retry, isCollegeAdmin }: {
  overview?: Overview; failed?: boolean; retry: () => void; isCollegeAdmin: boolean
}) {
  const result = { data: overview, failed, retry }
  const summary = [
    { title: 'Departments', value: overview?.totalDepartments ?? 0, icon: Building2, accent: 'gold' as const },
    { title: 'Registered students', value: overview?.totalStudents ?? 0, icon: GraduationCap, accent: 'violet' as const },
    { title: 'Verified students', value: overview?.verifiedStudents ?? 0, icon: ClipboardCheck, accent: 'emerald' as const },
    { title: 'Pending verification', value: overview?.pendingStudentRequests ?? 0, icon: ClipboardCheck, link: 'verification', accent: 'amber' as const },
    { title: 'Active faculty coordinators', value: overview?.activeFacultyCoordinators ?? 0, icon: Users, accent: 'gold' as const },
  ]
  return <Loading result={result}>
    {overview && <>
      <PortalWelcomeBanner
        eyebrow={isCollegeAdmin ? 'College Administration' : 'Faculty Coordination'}
        heading={isCollegeAdmin
          ? 'Empowering the next generation of professionals.'
          : 'Guide learning beyond the classroom.'}
        description={isCollegeAdmin
          ? 'Coordinate departments, faculty nominations, student verification, bookings, and academic exposure oversight.'
          : 'Monitor department-scoped students, participation nominations, attendance, and assessment reviews.'}
      />
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
        {summary.map((item, idx) => (
          <MetricCard
            key={item.title}
            index={idx}
            label={item.title}
            value={item.value}
            icon={item.icon}
            accent={item.accent}
            to={item.link ? root + '/' + item.link : undefined}
          />
        ))}
      </div>
      <section className="mt-7">
        <h2 className="mb-3 text-lg font-semibold">Recent college activity</h2>
        <RecentActivity events={overview.recentActivity} />
      </section>
      <section className={panel + ' mt-7 p-5'}>
        <h2 className="font-semibold">Future integrations</h2>
        <p className="mt-2 text-sm text-[var(--text-muted)]">
          Industrial Opportunities, Participation Requests, Bookings, Attendance and Certificates are planned for later stages.
          These workflows are not available in this dashboard yet.
        </p>
      </section>
    </>}
  </Loading>
}

function ProfilePanel({ revision, saved }: { revision: number; saved: () => void }) {
  const result = useAdminData<Profile>('/college/profile', revision)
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
      await authorized('put', '/college/profile', {
        address: String(form.get('address')).trim(),
        contactEmail: String(form.get('contactEmail')).trim(),
        contactPhone: String(form.get('contactPhone')).trim(),
        website: String(form.get('website')).trim(),
      })
      setMessage('College profile saved.')
      saved()
    } catch (failure) {
      setError(errorText(failure, 'The college profile could not be saved. Check the contact details and try again.'))
    } finally {
      setBusy(false)
    }
  }

  return <Loading result={result}>
    {result.data && <form key={revision} className={panel + ' max-w-3xl space-y-4 p-6'} onSubmit={event => void submit(event)}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div><h2 className="text-lg font-semibold">Institution details</h2>
          <p className="mt-1 text-sm text-[var(--text-muted)]">Institution identity and verification status are managed by Platform Admin.</p></div>
        <Status value={result.data.verificationStatus} />
      </div>
      <label className="block text-sm font-medium">College name
        <input className={field + ' mt-1'} value={result.data.collegeName} readOnly aria-readonly="true" />
      </label>
      <label className="block text-sm font-medium">Address
        <textarea className={field + ' mt-1'} name="address" rows={3} maxLength={500}
          defaultValue={result.data.address ?? ''} disabled={busy} />
      </label>
      <div className="grid gap-4 sm:grid-cols-2">
        <label className="block text-sm font-medium">Contact email
          <input className={field + ' mt-1'} name="contactEmail" type="email" maxLength={254}
            defaultValue={result.data.contactEmail ?? ''} disabled={busy} />
        </label>
        <label className="block text-sm font-medium">Contact phone
          <input className={field + ' mt-1'} name="contactPhone" type="tel" maxLength={40}
            defaultValue={result.data.contactPhone ?? ''} disabled={busy} />
        </label>
      </div>
      <label className="block text-sm font-medium">Website
        <input className={field + ' mt-1'} name="website" type="url" maxLength={255}
          defaultValue={result.data.website ?? ''} disabled={busy} placeholder="https://example.edu" />
      </label>
      {message && <p role="status" className="text-sm text-[var(--accent-primary)]">{message}</p>}
      {error && <p role="alert" className="text-sm text-[var(--status-error-text)]">{error}</p>}
      <button className={button} disabled={busy}>{busy ? 'Saving…' : 'Save profile'}</button>
    </form>}
  </Loading>
}

function DepartmentPanel() {
  const [search, setSearch] = useState('')
  const [revision, setRevision] = useState(0)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const result = useAdminData<Department[]>('/college/departments?search=' + encodeURIComponent(search), revision)

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const formElement = event.currentTarget
    const form = new FormData(formElement)
    setBusy(true)
    setError('')
    setMessage('')
    try {
      await authorized('post', '/college/departments', { name: String(form.get('name')).trim() })
      formElement.reset()
      setMessage('Department created.')
      setRevision(value => value + 1)
    } catch (failure) {
      setError(errorText(failure, 'Department could not be created. Check its name and try again.'))
    } finally {
      setBusy(false)
    }
  }

  return <>
    <form className={panel + ' mb-5 flex flex-wrap items-end gap-3 p-4'} onSubmit={event => void create(event)}>
      <label className="min-w-56 flex-1 text-sm font-medium">New department
        <input className={field + ' mt-1'} name="name" maxLength={120} required disabled={busy} />
      </label>
      <button className={button} disabled={busy}>{busy ? 'Creating…' : 'Create department'}</button>
    </form>
    {message && <p role="status" className="mb-3 text-sm text-[var(--accent-primary)]">{message}</p>}
    {error && <p role="alert" className="mb-3 text-sm text-[var(--status-error-text)]">{error}</p>}
    <Filters onSearch={setSearch}>{null}</Filters>
    <Loading result={result}>
      <Table headers={['Department', 'Students', 'Active coordinators', 'Status', 'Actions']} empty="No departments match this search.">
        {!!result.data?.length && result.data.map(department => <DepartmentRow key={department.id} department={department}
          changed={() => setRevision(value => value + 1)} />)}
      </Table>
    </Loading>
  </>
}

function DepartmentRow({ department, changed }: { department: Department; changed: () => void }) {
  const [editing, setEditing] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function rename(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const name = String(new FormData(event.currentTarget).get('name')).trim()
    setBusy(true)
    setError('')
    try {
      await authorized('put', '/college/departments/' + department.id, { name })
      setEditing(false)
      changed()
    } catch (failure) {
      setError(errorText(failure, 'The department name could not be saved.'))
    } finally {
      setBusy(false)
    }
  }

  async function toggle() {
    setBusy(true)
    setError('')
    try {
      await authorized('patch', '/college/departments/' + department.id + '/status', { active: !department.active })
      changed()
    } catch (failure) {
      setError(errorText(failure, 'Department status could not be updated.'))
    } finally {
      setBusy(false)
    }
  }

  return <tr>
    <td className="min-w-56">
      {editing ? <form className="flex gap-2" onSubmit={event => void rename(event)}>
        <input className={field} name="name" defaultValue={department.name} maxLength={120} required disabled={busy} />
        <button className={secondary} disabled={busy}>Save</button>
        <button type="button" className={secondary} disabled={busy} onClick={() => setEditing(false)}>Cancel</button>
      </form> : <span className="font-medium">{department.name}</span>}
      {error && <p role="alert" className="mt-1 text-xs text-[var(--status-error-text)]">{error}</p>}
    </td>
    <td>{department.studentCount.toLocaleString()}</td>
    <td>{department.activeCoordinatorCount.toLocaleString()}</td>
    <td><Status value={department.active ? 'ACTIVE' : 'INACTIVE'} /></td>
    <td><div className="flex flex-wrap gap-2">
      {!editing && <button className={secondary} disabled={busy} onClick={() => setEditing(true)}>Edit</button>}
      <button className={secondary} disabled={busy}
        onClick={() => void toggle()}>{department.active ? 'Deactivate' : 'Activate'}</button>
    </div></td>
  </tr>
}

function CoordinatorPanel() {
  const [revision, setRevision] = useState(0)
  const [search, setSearch] = useState('')
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const coordinators = useAdminData<Coordinator[]>('/college/coordinators?search=' + encodeURIComponent(search), revision)
  const departments = useAdminData<Department[]>('/college/departments')

  async function invite(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const formElement = event.currentTarget
    const form = new FormData(formElement)
    setBusy(true)
    setError('')
    setMessage('')
    try {
      await authorized('post', '/college/coordinators', {
        displayName: String(form.get('displayName')).trim(),
        email: String(form.get('email')).trim(),
        departmentId: Number(form.get('departmentId')),
      })
      formElement.reset()
      setMessage('Invitation email queued. The coordinator can set a password using the link in that email.')
      setRevision(value => value + 1)
    } catch (failure) {
      setError(errorText(failure, 'The invitation could not be created. Check the details and email configuration.'))
    } finally {
      setBusy(false)
    }
  }

  return <>
    <form className={panel + ' mb-5 grid gap-3 p-4 sm:grid-cols-2 xl:grid-cols-4'} onSubmit={event => void invite(event)}>
      <label className="text-sm font-medium">Coordinator name
        <input className={field + ' mt-1'} name="displayName" maxLength={120} required disabled={busy} />
      </label>
      <label className="text-sm font-medium">Email
        <input className={field + ' mt-1'} name="email" type="email" maxLength={254} required disabled={busy} />
      </label>
      <label className="text-sm font-medium">Department
        <select className={field + ' mt-1'} name="departmentId" required disabled={busy || departments.data === undefined}>
          <option value="">Select department</option>
          {departments.data?.filter(item => item.active).map(item =>
            <option key={item.id} value={item.id}>{item.name}</option>)}
        </select>
      </label>
      <button className={button + ' self-end'} disabled={busy || !departments.data?.some(item => item.active)}>
        {busy ? 'Sending…' : 'Invite coordinator'}
      </button>
    </form>
    {departments.failed && <p role="alert" className="mb-3 text-sm text-[var(--status-error-text)]">Departments could not be loaded for assignment.</p>}
    {message && <p role="status" className="mb-3 text-sm text-[var(--accent-primary)]">{message}</p>}
    {error && <p role="alert" className="mb-3 text-sm text-[var(--status-error-text)]">{error}</p>}
    <Filters onSearch={setSearch}>{null}</Filters>
    <Loading result={coordinators}>
      <Table headers={['Coordinator', 'Department', 'Status', 'Assignment', 'Account']} empty="No faculty coordinators or pending invitations match this search.">
        {!!coordinators.data?.length && coordinators.data.map(row => <CoordinatorRow key={`${row.status}-${row.userId ?? row.invitationId}`}
          coordinator={row} departments={departments.data ?? []} changed={() => {
            setRevision(value => value + 1)
          }} />)}
      </Table>
    </Loading>
  </>
}

function CoordinatorRow({ coordinator, departments, changed }: {
  coordinator: Coordinator; departments: Department[]; changed: () => void
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const manage = coordinator.userId !== null

  async function assign(departmentId: number) {
    if (!coordinator.userId) return
    setBusy(true)
    setError('')
    try {
      await authorized('put', `/college/coordinators/${coordinator.userId}/department`, { departmentId })
      changed()
    } catch (failure) {
      setError(errorText(failure, 'The department assignment could not be updated.'))
    } finally {
      setBusy(false)
    }
  }

  async function toggle() {
    if (!coordinator.userId) return
    setBusy(true)
    setError('')
    try {
      await authorized('patch', `/college/coordinators/${coordinator.userId}/status`, {
        active: coordinator.status !== 'ACTIVE',
      })
      changed()
    } catch (failure) {
      setError(errorText(failure, 'Coordinator status could not be updated.'))
    } finally {
      setBusy(false)
    }
  }

  return <tr>
    <td className="min-w-48"><p className="font-medium">{coordinator.name}</p><p className="text-xs text-[var(--text-muted)]">{coordinator.email}</p>
      {error && <p role="alert" className="mt-1 text-xs text-[var(--status-error-text)]">{error}</p>}</td>
    <td>{coordinator.departmentName}</td>
    <td><Status value={coordinator.status} /></td>
    <td>{manage ? <select aria-label={`Department for ${coordinator.name}`} className={field + ' min-w-48'}
      value={coordinator.departmentId} disabled={busy} onChange={event => void assign(Number(event.target.value))}>
      {departments.filter(item => item.active).map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
    </select> : '—'}</td>
    <td>{manage && <button className={secondary} disabled={busy} onClick={() => void toggle()}>
      {coordinator.status === 'ACTIVE' ? 'Deactivate' : 'Reactivate'}
    </button>}</td>
  </tr>
}

function StudentsPanel({ collegeAdmin }: { collegeAdmin: boolean }) {
  const [page, setPage] = useState(0)
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState('')
  const [departmentId, setDepartmentId] = useState('')
  const [revision, setRevision] = useState(0)
  const [selected, setSelected] = useState<number | null>(null)
  const departments = useAdminData<Department[]>('/college/departments')
  const params = new URLSearchParams({ search, verificationStatus: status, page: String(page), size: '20' })
  if (departmentId) params.set('departmentId', departmentId)
  const result = useAdminData<Page<Student>>('/college/students?' + params, revision)

  if (selected !== null) return <StudentDetail id={selected} collegeAdmin={collegeAdmin}
    departments={departments.data ?? []} back={() => setSelected(null)} changed={() => setRevision(value => value + 1)} />

  return <>
    <Filters onSearch={value => { setSearch(value); setPage(0) }}>
      <label className="text-sm font-medium">Verification status
        <select className={field + ' mt-1'} value={status} onChange={event => { setStatus(event.target.value); setPage(0) }}>
          <option value="">All</option>
          {['EMAIL_UNVERIFIED', 'PENDING', 'APPROVED', 'REJECTED'].map(value =>
            <option key={value} value={value}>{humanize(value)}</option>)}
        </select>
      </label>
      {collegeAdmin && <label className="text-sm font-medium">Department
        <select className={field + ' mt-1'} value={departmentId} onChange={event => { setDepartmentId(event.target.value); setPage(0) }}>
          <option value="">All</option>{departments.data?.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
        </select>
      </label>}
    </Filters>
    <Loading result={result}>
      <Table headers={['Student', 'Roll number', 'Department', 'Verification', 'Account', 'Registered']} empty="No students match these filters.">
        {!!result.data?.items.length && result.data.items.map(student => <tr key={student.id} className="hover:bg-[var(--bg-surface-secondary)]">
          <td><button className="text-left font-semibold text-[var(--accent-primary)] hover:underline" onClick={() => setSelected(student.id)}>
            {student.name}</button><p className="text-xs text-[var(--text-muted)]">{student.email}</p></td>
          <td>{student.rollNumber ?? '—'}</td><td>{student.departmentName ?? 'Unassigned'}</td>
          <td><Status value={student.verificationStatus} /></td><td><Status value={student.accountStatus} /></td>
          <td className="whitespace-nowrap">{dateTime(student.registeredAt)}</td>
        </tr>)}
      </Table>
      {result.data && <Pagination data={result.data} onPage={setPage} />}
    </Loading>
  </>
}

function StudentDetail({ id, collegeAdmin, departments, back, changed }: {
  id: number; collegeAdmin: boolean; departments: Department[]; back: () => void; changed: () => void
}) {
  const [revision, setRevision] = useState(0)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const result = useAdminData<StudentDetails>('/college/students/' + id, revision)

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const rawDepartment = String(form.get('departmentId'))
    setBusy(true)
    setError('')
    setMessage('')
    try {
      await authorized('patch', '/college/students/' + id, {
        rollNumber: String(form.get('rollNumber')).trim(),
        departmentId: rawDepartment ? Number(rawDepartment) : null,
      })
      setMessage('Student details saved.')
      setRevision(value => value + 1)
      changed()
    } catch (failure) {
      setError(errorText(failure, 'Student details could not be updated.'))
    } finally {
      setBusy(false)
    }
  }

  return <>
    <button className={secondary + ' mb-4'} onClick={back}>Back to student directory</button>
    <Loading result={result}>
      {result.data && <>
        <section className={panel + ' p-5'}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div><h2 className="text-xl font-semibold">{result.data.student.name}</h2>
              <p className="mt-1 break-all text-sm text-[var(--text-muted)]">{result.data.student.email}</p></div>
            <Status value={result.data.student.verificationStatus} />
          </div>
          <dl className="mt-5 grid gap-4 text-sm sm:grid-cols-2 lg:grid-cols-3">
            <div><dt className="text-[var(--text-muted)]">Account status</dt><dd className="mt-1 font-medium">{humanize(result.data.student.accountStatus)}</dd></div>
            <div><dt className="text-[var(--text-muted)]">Email verification</dt><dd className="mt-1 font-medium">{result.data.student.emailVerified ? 'Verified' : 'Not verified'}</dd></div>
            <div><dt className="text-[var(--text-muted)]">Registered</dt><dd className="mt-1 font-medium">{dateTime(result.data.student.registeredAt)}</dd></div>
          </dl>
        </section>
        {collegeAdmin && <form key={revision} className={panel + ' mt-5 grid gap-4 p-5 sm:grid-cols-2'} onSubmit={event => void save(event)}>
          <label className="text-sm font-medium">Roll number
            <input className={field + ' mt-1'} name="rollNumber" maxLength={80}
              defaultValue={result.data.student.rollNumber ?? ''} disabled={busy} />
          </label>
          <label className="text-sm font-medium">Department
            <select className={field + ' mt-1'} name="departmentId" defaultValue={result.data.student.departmentId ?? ''}
              disabled={busy}>
              <option value="">Unassigned</option>
              {departments.map(item => <option key={item.id} value={item.id} disabled={!item.active}>
                {item.name}{item.active ? '' : ' (inactive)'}
              </option>)}
            </select>
          </label>
          <div className="sm:col-span-2">
            {message && <p role="status" className="mb-2 text-sm text-[var(--accent-primary)]">{message}</p>}
            {error && <p role="alert" className="mb-2 text-sm text-[var(--status-error-text)]">{error}</p>}
            <button className={button} disabled={busy}>{busy ? 'Saving…' : 'Save student details'}</button>
          </div>
        </form>}
        <section className="mt-6">
          <h3 className="mb-3 text-lg font-semibold">Verification history</h3>
          <Table headers={['Outcome', 'Reason', 'Reviewed by', 'Time']} empty="No verification decisions have been recorded.">
            {!!result.data.history.length && result.data.history.map((review, index) => <tr key={`${review.occurredAt}-${index}`}>
              <td><Status value={review.decision} /></td><td className="max-w-64 break-words">{review.reason ?? '—'}</td>
              <td>{review.reviewerName}</td><td className="whitespace-nowrap">{dateTime(review.occurredAt)}</td>
            </tr>)}
          </Table>
        </section>
      </>}
    </Loading>
  </>
}

function VerificationPanel() {
  const [revision, setRevision] = useState(0)
  const [selected, setSelected] = useState<number | null>(null)
  const [message, setMessage] = useState('')
  const result = useAdminData<Pending[]>('/verification/students', revision)

  if (selected !== null) return <VerificationReview id={selected}
    back={() => setSelected(null)} completed={outcome => {
      setSelected(null)
      setRevision(value => value + 1)
      setMessage(outcome)
    }} />

  return <>
    {message && <p role="status" className="mb-4 text-sm text-[var(--accent-primary)]">{message}</p>}
    <p className="mb-4 text-sm text-[var(--text-muted)]">Only email-verified students from your college appear here. Review submitted details before making a decision.</p>
    <Loading result={result}>
      <Table headers={['Student', 'Email', 'Type', 'Action']} empty="No student registrations are awaiting verification.">
        {!!result.data?.length && result.data.map(student => <tr key={student.id}>
          <td className="font-medium">{student.name}</td><td className="break-all">{student.email}</td>
          <td>{humanize(student.kind)}</td><td><button className={secondary} onClick={() => setSelected(student.id)}>Review</button></td>
        </tr>)}
      </Table>
    </Loading>
  </>
}

function VerificationReview({ id, back, completed }: {
  id: number; back: () => void; completed: (message: string) => void
}) {
  const [busy, setBusy] = useState(false)
  const [confirmed, setConfirmed] = useState(false)
  const [reason, setReason] = useState('')
  const [error, setError] = useState('')
  const result = useAdminData<StudentDetails>('/college/students/' + id)

  async function decide(decision: 'approve' | 'reject') {
    setBusy(true)
    setError('')
    try {
      if (decision === 'approve') {
        await authorized('post', `/verification/students/${id}/approve`, { identityAndEmailVerified: true })
      } else {
        await authorized('post', `/verification/students/${id}/reject`, { reason: reason.trim() })
      }
      completed(decision === 'approve' ? 'Student registration approved.' : 'Student registration rejected with reason.')
    } catch (failure) {
      setError(errorText(failure, 'The decision could not be saved. Reload the pending queue and try again.'))
      setBusy(false)
    }
  }

  return <>
    <button className={secondary + ' mb-4'} onClick={back}>Back to verification queue</button>
    <Loading result={result}>
      {result.data && <div className="space-y-5">
        <section className={panel + ' p-5'}>
          <h2 className="text-xl font-semibold">{result.data.student.name}</h2>
          <p className="mt-1 break-all text-sm text-[var(--text-muted)]">{result.data.student.email}</p>
          <dl className="mt-5 grid gap-4 text-sm sm:grid-cols-2">
            <div><dt className="text-[var(--text-muted)]">Roll number</dt><dd className="mt-1 font-medium">{result.data.student.rollNumber ?? 'Not provided'}</dd></div>
            <div><dt className="text-[var(--text-muted)]">Department</dt><dd className="mt-1 font-medium">{result.data.student.departmentName ?? 'Not assigned'}</dd></div>
            <div><dt className="text-[var(--text-muted)]">Email ownership</dt><dd className="mt-1 font-medium">{result.data.student.emailVerified ? 'Verified' : 'Not verified'}</dd></div>
            <div><dt className="text-[var(--text-muted)]">Registration status</dt><dd className="mt-1 font-medium">{humanize(result.data.student.accountStatus)}</dd></div>
          </dl>
        </section>
        <section className={panel + ' p-5'}>
          <h3 className="font-semibold">Previous decisions</h3>
          {!result.data.history.length && <p className="mt-2 text-sm text-[var(--text-muted)]">No previous verification outcomes.</p>}
          {result.data.history.map((review, index) => <div key={`${review.occurredAt}-${index}`} className="mt-3 border-t border-[var(--border-subtle)] pt-3">
            <Status value={review.decision} /><p className="mt-2 text-sm">{review.reason ?? 'No reason recorded.'}</p>
            <p className="mt-1 text-xs text-[var(--text-muted)]">{review.reviewerName} · {dateTime(review.occurredAt)}</p>
          </div>)}
        </section>
        <section className={panel + ' space-y-4 p-5'}>
          <label className="flex items-start gap-3 text-sm">
            <input type="checkbox" checked={confirmed} onChange={event => setConfirmed(event.target.checked)} disabled={busy} className="mt-1" />
            <span>I confirmed the applicant’s identity and affiliation before approving this student.</span>
          </label>
          <button className={button} disabled={busy || !confirmed} onClick={() => void decide('approve')}>
            {busy ? 'Saving…' : 'Approve student'}
          </button>
          <label className="block text-sm font-medium">Rejection reason
            <textarea className={field + ' mt-1'} rows={3} maxLength={500} required value={reason}
              onChange={event => setReason(event.target.value)} disabled={busy} />
          </label>
          <button className={secondary} disabled={busy || reason.trim().length === 0} onClick={() => void decide('reject')}>
            Reject registration
          </button>
          {error && <p role="alert" className="text-sm text-[var(--status-error-text)]">{error}</p>}
        </section>
      </div>}
    </Loading>
  </>
}

function AccountSettings({ overview, account }: { overview?: Overview; account: { id: number; googleLinked: boolean; passwordAvailable: boolean } }) {
  return <>
    <section className={panel + ' p-5'}>
      <h2 className="text-lg font-semibold">College administrator account</h2>
      <dl className="mt-4 grid gap-4 text-sm sm:grid-cols-2">
        <div><dt className="text-[var(--text-muted)]">Name</dt><dd className="mt-1 font-medium">{overview?.accountName ?? '—'}</dd></div>
        <div><dt className="text-[var(--text-muted)]">Email</dt><dd className="mt-1 break-all font-medium">{overview?.accountEmail ?? '—'}</dd></div>
        <div><dt className="text-[var(--text-muted)]">College</dt><dd className="mt-1 font-medium">{overview?.collegeName ?? '—'}</dd></div>
      </dl>
    </section>
    <GoogleConnection portal="college" googleLinked={account.googleLinked} passwordAvailable={account.passwordAvailable} />
  </>
}

function CollegeDashboardContent({ account }: { account: NonNullable<ReturnType<typeof useAuth>['account']> }) {
  const { logout } = useAuth()
  const path = useLocation().pathname
  const navigate = useNavigate()
  const [collapsed, setCollapsed] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)
  useMobileDrawerEscape(mobileOpen, () => setMobileOpen(false))
  const [logoutError, setLogoutError] = useState(false)
  const [signingOut, setSigningOut] = useState(false)
  const [revision, setRevision] = useState(0)
  const [bookingSelection, setBookingSelection] = useState<{
    opportunity: Opportunity
    session: OpportunitySession | null
    sessions: OpportunitySession[]
  } | null>(null)
  const [attendanceBookingContext, setAttendanceBookingContext] = useState<Booking | null>(null)
  const [assessmentBookingContext, setAssessmentBookingContext] = useState<Booking | null>(null)
  const overviewResult = useAdminData<Overview>('/college/overview', revision)
  const collegeAdmin = account.roles.includes('COLLEGE_ADMIN')
  const sections = allSections.filter(section => !section.adminOnly || collegeAdmin)
  const section = sections.find(item =>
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
    case 'profile': content = <ProfilePanel revision={revision} saved={() => setRevision(value => value + 1)} />; break
    case 'departments': content = <DepartmentPanel />; break
    case 'coordinators': content = <CoordinatorPanel />; break
    case 'students': content = <StudentsPanel collegeAdmin={collegeAdmin} />; break
    case 'verification': content = <VerificationPanel />; break
    case 'opportunities':
      content = (
        <OpportunityCatalogPanel
          audience="college"
          onCreateCollegeBooking={(opportunity, session, sessions) => {
            setBookingSelection({ opportunity, session, sessions })
            navigate(`${root}/bookings`)
          }}
        />
      )
      break
    case 'bookings':
      content = (
        <CollegeBookingPanel
          canManageBookings
          canSettlePayments={collegeAdmin}
          selectedOpportunity={bookingSelection?.opportunity ?? null}
          selectedSession={bookingSelection?.session ?? null}
          availableSessions={bookingSelection?.sessions ?? []}
          onClearSelection={() => setBookingSelection(null)}
          onBrowseOpportunities={() => navigate(`${root}/opportunities`)}
          onOpenAttendance={booking => {
            setAttendanceBookingContext(booking)
            navigate(`${root}/attendance`)
          }}
          onOpenAssessments={booking => {
            setAssessmentBookingContext(booking)
            navigate(`${root}/assessments`)
          }}
        />
      )
      break
    case 'attendance':
      content = (
        <CollegeAttendancePanel
          collegeAdmin={collegeAdmin}
          selectedBookingContext={attendanceBookingContext}
          onClearBookingContext={() => setAttendanceBookingContext(null)}
        />
      )
      break
    case 'projects':
      content = <CollegeProjectPanel collegeAdmin={collegeAdmin} />
      break
    case 'assessments':
      content = (
        <CollegeAssessmentPanel
          collegeAdmin={collegeAdmin}
          selectedBookingContext={assessmentBookingContext}
          onClearBookingContext={() => setAssessmentBookingContext(null)}
        />
      )
      break
    case 'certificates':
      content = <CollegeCertificatePanel collegeAdmin={collegeAdmin} />
      break
    case 'custom-requests': content = <CollegeCustomRequestsPanel canSubmit />; break
    case 'participation-requests': content = <RequestReviewPanel portal="college" canApprove />; break
    case 'reviews': content = <ReviewPanel roleMode="college" collegeAdmin={collegeAdmin} />; break
    case 'messages':
      content = (
        <MessagingPanel
          portal="college"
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
            if (type === 'SUBSCRIPTION_UPDATE' && collegeAdmin) navigate(`${root}/subscription`)
            else if (type === 'INCOMING_MESSAGE') navigate(`${root}/messages`)
            else if (type === 'CUSTOM_REQUEST') navigate(`${root}/custom-requests`)
            else if (type === 'PARTICIPATION_REQUEST') navigate(`${root}/participation-requests`)
            else if (type === 'STUDENT_APPROVAL') navigate(`${root}/verification`)
            else navigate(`${root}/bookings`)
          }}
        />
      )
      break
    case 'subscription':
      content = <OrganizationSubscriptionPanel portal="college" canManage={collegeAdmin} />
      break
    case 'settings': content = <AccountSettings overview={overviewResult.data} account={account} />; break
    default: content = <OverviewPanel overview={overviewResult.data} failed={overviewResult.failed} retry={overviewResult.retry} isCollegeAdmin={collegeAdmin} />
  }

  return <div className="min-h-dvh bg-[var(--bg-page)] text-[var(--text-primary)] lg:flex">
    <a href="#college-content" className="sr-only focus:not-sr-only focus:fixed focus:left-2 focus:top-2 focus:z-50 focus:bg-[var(--bg-surface)] focus:p-3">Skip to content</a>
    <MobileDrawerBackdrop open={mobileOpen} onClose={() => setMobileOpen(false)} />
    <aside id="college-sidebar" className={floatingSidebarClass(mobileOpen, collapsed)}>
      <div className="flex h-20 items-center justify-between border-b border-[#55462B]/40 px-5">
        <Link to={root} aria-label="ExpoSync college dashboard" onClick={() => setMobileOpen(false)} className="flex items-center gap-3">
          <span className={sidebarLogoClass}><Building2 size={20} /></span>
          <span className={`text-lg font-bold tracking-tight ${collapsed ? 'lg:hidden' : ''}`}>ExpoSync</span>
        </Link>
        <button type="button" className="rounded p-2 text-[#D4C5AA] hover:bg-[#B68B35]/15 lg:hidden" aria-label="Close navigation" onClick={() => setMobileOpen(false)}><X size={20} /></button>
      </div>
      <nav aria-label="College portal" className="space-y-1 px-3 py-4">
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
            aria-controls="college-sidebar" aria-expanded={mobileOpen} onClick={() => setMobileOpen(!mobileOpen)}><Menu size={20} /></button>
          <button type="button" className="hidden shrink-0 rounded-lg p-2 text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)] lg:block"
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'} aria-controls="college-sidebar" aria-expanded={!collapsed}
            onClick={() => setCollapsed(!collapsed)}><PanelLeftClose size={20} /></button>
          <span className="truncate text-sm font-semibold text-[var(--text-secondary)]">{overviewResult.data?.collegeName ?? 'College portal'}</span>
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
            <span className={topBarAvatarClass}>CO</span>
            <span className="hidden max-w-40 truncate sm:inline">{overviewResult.data?.accountName ?? 'College account'}</span><ChevronDown size={15} />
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
      <main id="college-content" className="mx-auto w-full max-w-[94rem] px-4 py-7 sm:px-8">
        <nav aria-label="Breadcrumb" className="mb-3 flex items-center gap-2 text-sm text-[var(--text-muted)]">
          <Link to={root} className="hover:underline">College portal</Link><ChevronRight size={14} />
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

export default function CollegeDashboard() {
  const { account, loading } = useAuth()
  if (loading) return <main className="p-8" role="status">Checking your session…</main>
  if (!account) return <Navigate to="/login" replace />
  const allowed = account.roles.some(role => portalRoles.college.includes(role))
  if (!allowed) return <Navigate to={`/portals/${homePortal(account.roles)}`} replace />
  return <CollegeDashboardContent account={account} />
}
