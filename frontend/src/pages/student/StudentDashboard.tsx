import { lazy, useEffect, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import {
  Award, BadgeCheck, Bell, Briefcase, CalendarCheck, ChevronDown, ChevronRight,
  ClipboardCheck, FolderKanban, GraduationCap, LayoutDashboard, LogOut, Menu, MessageSquare,
  PanelLeftClose, QrCode, Settings, ShieldAlert, ShieldCheck, Star, User, X,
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
    <div role="status" className="mb-5 flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]">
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
      accent: 'gold' as const,
    },
    {
      title: 'Completed exposures',
      value: overview?.completedExposures !== null && overview?.completedExposures !== undefined
        ? overview.completedExposures.toLocaleString()
        : '—',
      helper: overview ? 'Verified attendance' : 'Pending exposure API',
      icon: GraduationCap,
      to: 'passport',
      accent: 'emerald' as const,
    },
    {
      title: 'Certificates earned',
      value: overview?.certificatesEarned !== null && overview?.certificatesEarned !== undefined
        ? overview.certificatesEarned.toLocaleString()
        : '—',
      helper: overview ? 'Issued credentials' : 'Pending certificates API',
      icon: Award,
      to: 'certificates',
      accent: 'amber' as const,
    },
    {
      title: 'Active projects',
      value: overview?.activeProjects !== null && overview?.activeProjects !== undefined
        ? overview.activeProjects.toLocaleString()
        : '—',
      helper: overview ? 'Current industry work' : 'Pending projects API',
      icon: FolderKanban,
      to: 'projects',
      accent: 'violet' as const,
    },
  ]

  return (
    <Loading result={result}>
      {result.data && (
        <div className="space-y-6">
          <PortalWelcomeBanner
            eyebrow={overview?.fullName ? `Welcome back, ${overview.fullName}` : `Welcome back, Student #${account.id}`}
            heading="Your professional journey starts here."
            description={`${
              collegeLabel ? `Enrolled college: ${collegeLabel}. ` : 'Authenticated student portal session. '
            }Track upcoming industrial exposure sessions, attendance, projects, and verified credentials here.`}
            rightSlot={
              <div className="rounded-xl border border-[#55462B] bg-[#171717]/90 px-4 py-3 text-sm backdrop-blur-sm">
                <p className="text-xs font-medium text-[#D4C5AA]">Student verification status</p>
                <div className="mt-1.5 flex flex-wrap items-center gap-2">
                  {overview?.verificationStatus
                    ? <Status value={overview.verificationStatus} />
                    : <span className="inline-block rounded-full border border-[#55462B] bg-[#242424] px-2.5 py-1 text-xs font-semibold text-[#FAF7F0]">
                      Unavailable (session active)
                    </span>}
                </div>
                {!overview?.verificationStatus && (
                  <p className="mt-1.5 max-w-xs text-xs text-[#B9AD98]">
                    Detailed verification metadata is awaiting the Student Profile API.
                  </p>
                )}
              </div>
            }
          />

          {result.data.overview.status === 'unavailable' && (
            <PendingApiNotice message={result.data.overview.reason} />
          )}

          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            {metrics.map((item, idx) => (
              <MetricCard
                key={item.title}
                index={idx}
                label={item.title}
                value={item.value}
                hint={item.helper}
                icon={item.icon}
                accent={item.accent}
                to={`${root}/${item.to}`}
              />
            ))}
          </div>

          <section className="expo-bg-midnight relative overflow-hidden rounded-2xl border border-[#B68B35]/60 p-5 text-[#FAF7F0] shadow-[var(--shadow-gold)] sm:p-6">
            <div aria-hidden="true" className="expo-bg-aurora pointer-events-none absolute inset-0" />
            <div className="relative z-10 flex flex-wrap items-center justify-between gap-4">
              <div className="flex items-start gap-4">
                <span className="grid size-12 shrink-0 place-items-center rounded-xl bg-gradient-to-br from-[#B68B35] to-[#E8C779] text-[#080808] shadow-sm">
                  <ShieldCheck size={24} aria-hidden="true" />
                </span>
                <div>
                  <p className="text-xs font-bold tracking-[0.14em] text-[#E8C779] uppercase">
                    Verified Credential Portfolio
                  </p>
                  <h3 className="mt-1 text-lg font-bold text-[#FAF7F0]">Digital Exposure Passport</h3>
                  <p className="mt-1 max-w-2xl text-sm text-[#D4C5AA]">
                    Inspect your verified exposures, endorsed skills, official certificates, PDF export, and privacy-controlled share links.
                  </p>
                </div>
              </div>
              <Link to={`${root}/passport`} className="expo-btn-gold rounded-xl px-4 py-2.5 text-sm font-bold">
                Open Passport
              </Link>
            </div>
          </section>

          <div className="grid gap-6 xl:grid-cols-2">
            <section className="min-w-0">
              <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
                <h2 className="text-lg font-semibold">Upcoming exposure sessions</h2>
                <Link className="text-sm font-semibold text-[var(--accent-primary)] hover:underline" to={`${root}/bookings`}>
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
                <Link className="text-sm font-semibold text-[var(--accent-primary)] hover:underline" to={`${root}/passport`}>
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
          <p className="mt-1 text-sm text-[var(--text-muted)]">
            Required before participating in on-site industrial visits, equipment sessions or training programs.
          </p>
        </div>
        {contactNotice && (
          <div
            role={contactNotice.tone === 'error' ? 'alert' : 'status'}
            className={`rounded-lg border p-3 text-sm ${
              contactNotice.tone === 'error'
                ? 'border-rose-500/40 bg-[var(--status-error-bg)] text-[var(--status-error-text)]'
                : 'border-emerald-500/40 bg-[var(--status-success-bg)] text-[var(--status-success-text)]'
            }`}
          >
            {contactNotice.text}
          </div>
        )}
        <div className="grid gap-4 sm:grid-cols-3">
          <label className="block text-sm font-medium">
            Contact name
            <input
              className={field + ' mt-1 disabled:bg-[var(--bg-surface-secondary)] disabled:text-[var(--text-muted)]'}
              name="contactName"
              maxLength={120}
              value={contactName}
              onChange={e => setContactName(e.target.value)}
              placeholder="Full name"
              disabled={profileUnavailable || savingContact}
            />
            {contactErrors.contactName && (
              <span className="mt-1 block text-xs text-[var(--status-error-text)]">{contactErrors.contactName}</span>
            )}
          </label>
          <label className="block text-sm font-medium">
            Relationship
            <input
              className={field + ' mt-1 disabled:bg-[var(--bg-surface-secondary)] disabled:text-[var(--text-muted)]'}
              name="relationship"
              maxLength={80}
              value={relationship}
              onChange={e => setRelationship(e.target.value)}
              placeholder="e.g. Parent, Guardian"
              disabled={profileUnavailable || savingContact}
            />
            {contactErrors.relationship && (
              <span className="mt-1 block text-xs text-[var(--status-error-text)]">{contactErrors.relationship}</span>
            )}
          </label>
          <label className="block text-sm font-medium">
            Phone number
            <input
              className={field + ' mt-1 disabled:bg-[var(--bg-surface-secondary)] disabled:text-[var(--text-muted)]'}
              name="phone"
              type="tel"
              maxLength={40}
              value={phone}
              onChange={e => setPhone(e.target.value)}
              placeholder="+91 98765 43210"
              disabled={profileUnavailable || savingContact}
            />
            {contactErrors.phone && (
              <span className="mt-1 block text-xs text-[var(--status-error-text)]">{contactErrors.phone}</span>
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
            <p className="mt-1 text-sm text-[var(--text-muted)]">
              Acknowledge workplace safety guidelines and institutional exposure policies (Policy {policyVersion}).
            </p>
          </div>
          {profile?.safetyConsent?.accepted
            ? <Status value="VERIFIED" />
            : <span className="inline-block rounded-full bg-[var(--bg-surface-secondary)] px-2.5 py-1 text-xs font-semibold text-[var(--text-secondary)]">
              {profile?.safetyConsent ? 'Withdrawn' : 'Not accepted'}
            </span>}
        </div>
        {consentNotice && (
          <div
            role={consentNotice.tone === 'error' ? 'alert' : 'status'}
            className={`rounded-lg border p-3 text-sm ${
              consentNotice.tone === 'error'
                ? 'border-rose-500/40 bg-[var(--status-error-bg)] text-[var(--status-error-text)]'
                : 'border-emerald-500/40 bg-[var(--status-success-bg)] text-[var(--status-success-text)]'
            }`}
          >
            {consentNotice.text}
          </div>
        )}
        <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-secondary)]">
          Participants must follow host industry safety rules, supervisor instructions and personal protective
          requirements during industrial exposure activities.
          {profile?.safetyConsent?.acceptedAt && (
            <p className="mt-2 text-xs text-[var(--text-muted)]">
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
          <span className="text-[var(--text-primary)]">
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
                <p className="mt-1 text-sm text-[var(--text-muted)]">
                  Your institution affiliation and verified academic details are managed with your college.
                </p>
              </div>
              {profile?.verificationStatus
                ? <Status value={profile.verificationStatus} />
                : <span className="inline-block rounded-full bg-[var(--bg-surface-secondary)] px-2.5 py-1 text-xs font-semibold text-[var(--text-secondary)]">
                  Verification details unavailable
                </span>}
            </div>

            <div className="mt-5 grid gap-4 sm:grid-cols-2">
              <label className="block text-sm font-medium">
                Full name
                <input
                  className={field + ' mt-1 bg-[var(--bg-surface-secondary)] text-[var(--text-muted)]'}
                  value={profile?.fullName ?? ''}
                  placeholder="Unavailable — pending Student Profile API"
                  readOnly
                  aria-readonly="true"
                />
              </label>
              <label className="block text-sm font-medium">
                Email address
                <input
                  className={field + ' mt-1 bg-[var(--bg-surface-secondary)] text-[var(--text-muted)]'}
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
                  className={field + ' mt-1 bg-[var(--bg-surface-secondary)] text-[var(--text-primary)]'}
                  value={collegeValue}
                  readOnly
                  aria-readonly="true"
                />
              </label>
              <label className="block text-sm font-medium">
                Department
                <input
                  className={field + ' mt-1 bg-[var(--bg-surface-secondary)] text-[var(--text-muted)]'}
                  value={profile?.departmentName ?? ''}
                  placeholder="Unavailable — pending Student Profile API"
                  readOnly
                  aria-readonly="true"
                />
              </label>
              <label className="block text-sm font-medium sm:col-span-2">
                Roll number
                <input
                  className={field + ' mt-1 bg-[var(--bg-surface-secondary)] text-[var(--text-muted)]'}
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
            <dt className="text-[var(--text-muted)]">Account ID</dt>
            <dd className="mt-1 font-medium">#{account.id}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">College</dt>
            <dd className="mt-1 font-medium">{collegeDisplay}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Roles</dt>
            <dd className="mt-1 font-medium">{account.roles.map(humanize).join(', ')}</dd>
          </div>
          <div>
            <dt className="text-[var(--text-muted)]">Password sign-in</dt>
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
  useMobileDrawerEscape(mobileOpen, () => setMobileOpen(false))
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
          <div className="flex flex-wrap gap-2 border-b border-[var(--border-subtle)] pb-4" role="tablist" aria-label="Requests and bookings sections">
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
        className="sr-only focus:not-sr-only focus:fixed focus:left-2 focus:top-2 focus:z-50 focus:bg-[var(--bg-surface)] focus:p-3"
      >
        Skip to content
      </a>
      <MobileDrawerBackdrop open={mobileOpen} onClose={() => setMobileOpen(false)} />
      <aside id="student-sidebar" className={floatingSidebarClass(mobileOpen, collapsed)}>
        <div className="flex h-20 items-center justify-between border-b border-[#55462B]/40 px-5">
          <Link
            to={root}
            aria-label="ExpoSync student dashboard"
            onClick={() => setMobileOpen(false)}
            className="flex items-center gap-3"
          >
            <span className={sidebarLogoClass}>
              <GraduationCap size={20} aria-hidden="true" />
            </span>
            <span className={`text-lg font-bold tracking-tight ${collapsed ? 'lg:hidden' : ''}`}>ExpoSync</span>
          </Link>
          <button
            type="button"
            className="rounded p-2 text-[#D4C5AA] hover:bg-[#B68B35]/15 lg:hidden"
            aria-label="Close navigation"
            onClick={() => setMobileOpen(false)}
          >
            <X size={20} />
          </button>
        </div>
        <nav aria-label="Student portal" className="space-y-1 px-3 py-4">
          {sections.map(item => (
            <NavLink
              key={item.key}
              to={item.key ? `${root}/${item.key}` : root}
              end
              aria-label={item.title}
              title={collapsed ? item.title : undefined}
              onClick={() => setMobileOpen(false)}
              className={({ isActive }) => sidebarNavItemClass(isActive, collapsed)}
            >
              <item.icon size={19} className="shrink-0" aria-hidden="true" />
              <span className={collapsed ? 'lg:hidden' : ''}>{item.title}</span>
            </NavLink>
          ))}
        </nav>
      </aside>

      <div className="min-w-0 flex-1">
        <header className={topBarClass}>
          <div className="flex min-w-0 items-center gap-2 sm:gap-3">
            <button
              type="button"
              className="shrink-0 rounded-lg p-2 text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)] lg:hidden"
              aria-label="Open navigation"
              aria-controls="student-sidebar"
              aria-expanded={mobileOpen}
              onClick={() => setMobileOpen(!mobileOpen)}
            >
              <Menu size={20} />
            </button>
            <button
              type="button"
              className="hidden shrink-0 rounded-lg p-2 text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)] lg:block"
              aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
              aria-controls="student-sidebar"
              aria-expanded={!collapsed}
              onClick={() => setCollapsed(!collapsed)}
            >
              <PanelLeftClose size={20} />
            </button>
            <span className="truncate text-sm font-semibold text-[var(--text-secondary)]">{headerInstitution}</span>
          </div>

          <div className="flex shrink-0 items-center gap-1.5 sm:gap-2">
            <ThemeToggle compact />
            <NotificationBell notificationsPath={`${root}/notifications`} />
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
              <span className={topBarAvatarClass}>ST</span>
              <span className="hidden max-w-40 truncate sm:inline">{headerAccountName}</span>
              <ChevronDown size={15} aria-hidden="true" />
            </summary>
            <div className={panel + ' expo-modal-in absolute right-0 z-30 mt-2 w-48 border-[var(--border-gold)]/45 p-1 shadow-[var(--shadow-lg)]'}>
              <Link
                to={`${root}/profile`}
                onClick={event => event.currentTarget.closest('details')?.removeAttribute('open')}
                className="block rounded px-3 py-2 text-sm text-[var(--text-primary)] hover:bg-[var(--bg-surface-secondary)]"
              >
                My profile
              </Link>
              <Link
                to={`${root}/settings`}
                onClick={event => event.currentTarget.closest('details')?.removeAttribute('open')}
                className="block rounded px-3 py-2 text-sm text-[var(--text-primary)] hover:bg-[var(--bg-surface-secondary)]"
              >
                Account settings
              </Link>
              <button
                type="button"
                onClick={() => void signOut()}
                disabled={signingOut}
                className="flex w-full items-center gap-2 rounded px-3 py-2 text-left text-sm text-[var(--text-primary)] hover:bg-[var(--bg-surface-secondary)]"
              >
                <LogOut size={15} aria-hidden="true" />
                {signingOut ? 'Signing out…' : 'Sign out'}
              </button>
            </div>
          </details>
          </div>
        </header>

        <main id="student-content" className="mx-auto w-full max-w-[94rem] px-4 py-7 sm:px-8">
          <nav aria-label="Breadcrumb" className="mb-3 flex items-center gap-2 text-sm text-[var(--text-muted)]">
            <Link to={root} className="hover:underline">Student portal</Link>
            <ChevronRight size={14} aria-hidden="true" />
            <span aria-current="page" className="font-medium text-[var(--text-primary)]">{section.title}</span>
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
