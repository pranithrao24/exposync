import { useEffect, useRef, useState } from 'react'
import {
  Activity,
  ArrowRight,
  Award,
  Building2,
  CheckCircle2,
  Compass,
  Factory,
  GraduationCap,
  Layers,
  Lock,
  Menu,
  ShieldCheck,
  Sparkles,
  X,
} from 'lucide-react'
import { Link } from 'react-router'
import heroIllustration from '../../assets/exposures/hero-ecosystem.svg'
import { Flashcard } from '../../components/ui/Flashcard'
import { InfoModal } from '../../components/ui/InfoModal'
import { ThemeToggle } from '../../components/ui/ThemeToggle'
import { api } from '../../services/api'
import { EXPOSURE_TYPES, STAKEHOLDERS, WORKFLOW_STEPS } from './landingData'
import type { ExposureTypeInfo } from './landingData'

const NAV_LINKS = [
  { href: '#home', label: 'Home' },
  { href: '#about', label: 'About' },
  { href: '#exposures', label: 'Exposure Types' },
  { href: '#how-it-works', label: 'How It Works' },
  { href: '#passport', label: 'Passport' },
]

export default function LandingPage() {
  const [message, setMessage] = useState('Checking backend connectivity…')
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)
  const [selectedExposure, setSelectedExposure] = useState<ExposureTypeInfo | null>(null)
  const [workflowVisible, setWorkflowVisible] = useState(() => typeof IntersectionObserver === 'undefined')
  const workflowRef = useRef<HTMLElement>(null)

  useEffect(() => {
    const request = new AbortController()
    api
      .get<{ status: string; application: string }>('/health', { signal: request.signal })
      .then(({ data }) => {
        if (!request.signal.aborted) {
          setMessage(
            data?.status === 'UP' && data.application === 'ExpoSync'
              ? 'Backend connected'
              : 'Backend unavailable',
          )
        }
      })
      .catch(() => {
        if (!request.signal.aborted) setMessage('Backend unavailable')
      })
    return () => request.abort()
  }, [])

  useEffect(() => {
    if (workflowVisible || typeof IntersectionObserver === 'undefined' || !workflowRef.current) return
    const observer = new IntersectionObserver(
      entries => {
        if (entries.some(entry => entry.isIntersecting)) {
          setWorkflowVisible(true)
          observer.disconnect()
        }
      },
      { threshold: 0.1 },
    )
    observer.observe(workflowRef.current)
    return () => observer.disconnect()
  }, [workflowVisible])

  return (
    <div className="min-h-dvh bg-[var(--bg-page)] text-[var(--text-primary)]">
      {/* Sticky Navigation */}
      <header className="sticky top-0 z-40 border-b border-[var(--border-subtle)] bg-[var(--bg-surface)]/90 backdrop-blur-md">
        <div className="mx-auto flex max-w-7xl items-center justify-between gap-4 px-4 py-3 sm:px-6 lg:px-8">
          <a href="#home" className="flex items-center gap-2.5 font-bold tracking-tight text-[var(--text-primary)]">
            <span className="grid size-9 place-items-center rounded-xl bg-gradient-to-br from-[#0F172A] to-[#2563EB] text-white shadow-sm">
              <ShieldCheck size={19} aria-hidden="true" />
            </span>
            <span className="text-lg">ExpoSync</span>
          </a>

          <nav aria-label="Primary sections" className="hidden items-center gap-6 lg:flex">
            {NAV_LINKS.map(item => (
              <a
                key={item.href}
                href={item.href}
                className="text-sm font-medium text-[var(--text-secondary)] hover:text-[#2563EB] dark:hover:text-[#38BDF8] expo-focus-transition"
              >
                {item.label}
              </a>
            ))}
          </nav>

          <div className="flex items-center gap-2 sm:gap-3">
            <ThemeToggle compact />
            <Link
              to="/login"
              className="hidden rounded-lg border border-[var(--btn-secondary-border)] bg-[var(--btn-secondary-bg)] px-3.5 py-2 text-sm font-semibold text-[var(--btn-secondary-text)] hover:bg-[var(--btn-secondary-hover)] sm:inline-flex expo-focus-transition"
            >
              Sign in
            </Link>
            <Link
              to="/register"
              className="hidden rounded-lg bg-[var(--btn-primary-bg)] px-3.5 py-2 text-sm font-semibold text-[var(--btn-primary-text)] shadow-sm hover:bg-[var(--btn-primary-hover)] sm:inline-flex expo-focus-transition"
            >
              Create an account
            </Link>
            <button
              type="button"
              onClick={() => setMobileMenuOpen(prev => !prev)}
              aria-label={mobileMenuOpen ? 'Close menu' : 'Open menu'}
              aria-expanded={mobileMenuOpen}
              className="inline-flex items-center justify-center rounded-lg border border-[var(--border-subtle)] p-2 text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)] lg:hidden"
            >
              {mobileMenuOpen ? <X size={20} aria-hidden="true" /> : <Menu size={20} aria-hidden="true" />}
            </button>
          </div>
        </div>

        {mobileMenuOpen && (
          <div className="expo-slide-up border-t border-[var(--border-subtle)] bg-[var(--bg-surface)] px-4 py-4 lg:hidden">
            <nav aria-label="Mobile sections" className="flex flex-col gap-2">
              {NAV_LINKS.map(item => (
                <a
                  key={item.href}
                  href={item.href}
                  onClick={() => setMobileMenuOpen(false)}
                  className="rounded-lg px-3 py-2 text-sm font-medium text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)]"
                >
                  {item.label}
                </a>
              ))}
              <div className="mt-2 flex flex-wrap gap-2 border-t border-[var(--border-subtle)] pt-3 sm:hidden">
                <Link
                  to="/login"
                  onClick={() => setMobileMenuOpen(false)}
                  className="flex-1 rounded-lg border border-[var(--btn-secondary-border)] px-3 py-2 text-center text-sm font-semibold text-[var(--btn-secondary-text)]"
                >
                  Sign in
                </Link>
                <Link
                  to="/register"
                  onClick={() => setMobileMenuOpen(false)}
                  className="flex-1 rounded-lg bg-[var(--btn-primary-bg)] px-3 py-2 text-center text-sm font-semibold text-white"
                >
                  Create an account
                </Link>
              </div>
            </nav>
          </div>
        )}
      </header>

      <main>
        {/* Hero Section */}
        <section
          id="home"
          className="relative overflow-hidden bg-gradient-to-br from-[#0F172A] via-[#172554] to-[#1D4ED8] px-4 py-14 text-white sm:px-6 sm:py-20 lg:px-8 lg:py-24"
        >
          <div aria-hidden="true" className="pointer-events-none absolute -top-24 right-0 size-96 rounded-full bg-[#38BDF8]/15 blur-3xl" />
          <div aria-hidden="true" className="pointer-events-none absolute -bottom-24 left-0 size-80 rounded-full bg-[#10B981]/15 blur-3xl" />

          <div className="relative mx-auto grid max-w-7xl items-center gap-12 lg:grid-cols-12">
            <div className="lg:col-span-7">
              <div className="expo-slide-up inline-flex items-center gap-2 rounded-full border border-sky-400/30 bg-slate-900/50 px-3.5 py-1.5 text-xs font-semibold text-sky-200">
                <Activity size={15} aria-hidden="true" />
                <span role="status">{message}</span>
              </div>

              <h1 className="expo-slide-up mt-6 text-3xl font-bold leading-tight tracking-tight sm:text-5xl lg:text-6xl">
                Learn Beyond the Classroom.
                <span className="mt-1 block text-[#38BDF8]">Experience the Real World.</span>
              </h1>

              <p className="expo-slide-up mt-5 max-w-2xl text-base leading-relaxed text-slate-200 sm:text-lg">
                ExpoSync connects students, colleges and industries through meaningful practical experiences, verified
                skills and professional exposure opportunities.
              </p>

              <div className="expo-slide-up mt-8 flex flex-wrap gap-3">
                <Link
                  to="/register"
                  className="inline-flex items-center gap-2 rounded-xl bg-[#38BDF8] px-5 py-3 text-sm font-bold text-[#0F172A] shadow-md hover:bg-sky-300 expo-focus-transition"
                >
                  Create an account
                  <ArrowRight size={16} aria-hidden="true" />
                </Link>
                <Link
                  to="/login"
                  className="inline-flex items-center gap-2 rounded-xl border border-white/25 bg-white/10 px-5 py-3 text-sm font-semibold text-white hover:bg-white/20 expo-focus-transition"
                >
                  Sign in
                </Link>
                <a
                  href="#how-it-works"
                  className="inline-flex items-center gap-2 rounded-xl border border-sky-300/30 px-5 py-3 text-sm font-semibold text-sky-100 hover:bg-white/10 expo-focus-transition"
                >
                  How It Works
                </a>
                <Link
                  to="/verify-certificate"
                  className="inline-flex items-center gap-2 rounded-xl border border-emerald-300/30 bg-emerald-500/15 px-4 py-3 text-sm font-semibold text-emerald-100 hover:bg-emerald-500/25 expo-focus-transition"
                >
                  Verify certificate
                </Link>
              </div>
            </div>

            <div className="relative lg:col-span-5">
              <div className="expo-fade-in overflow-hidden rounded-2xl border border-white/15 bg-slate-900/60 p-2 shadow-2xl">
                <img
                  src={heroIllustration}
                  alt="ExpoSync ecosystem connecting students, colleges, and industries"
                  width={640}
                  height={400}
                  className="h-auto w-full rounded-xl"
                />
              </div>

              <div className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-3">
                <div className="expo-float rounded-xl border border-white/15 bg-slate-900/80 p-3 backdrop-blur-sm">
                  <div className="flex items-center gap-2 text-xs font-semibold text-sky-300">
                    <GraduationCap size={15} aria-hidden="true" />
                    Students
                  </div>
                  <p className="mt-1 text-xs text-slate-300">Verified exposure &amp; skills</p>
                </div>
                <div className="expo-float rounded-xl border border-white/15 bg-slate-900/80 p-3 backdrop-blur-sm [animation-delay:1s]">
                  <div className="flex items-center gap-2 text-xs font-semibold text-emerald-300">
                    <Building2 size={15} aria-hidden="true" />
                    Colleges
                  </div>
                  <p className="mt-1 text-xs text-slate-300">Coordinated bookings &amp; reviews</p>
                </div>
                <div className="expo-float rounded-xl border border-white/15 bg-slate-900/80 p-3 backdrop-blur-sm [animation-delay:2s]">
                  <div className="flex items-center gap-2 text-xs font-semibold text-amber-300">
                    <Factory size={15} aria-hidden="true" />
                    Industries
                  </div>
                  <p className="mt-1 text-xs text-slate-300">Sessions, QR &amp; evaluations</p>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* About ExpoSync */}
        <section id="about" className="mx-auto max-w-7xl px-4 py-16 sm:px-6 lg:px-8">
          <div className="max-w-2xl">
            <p className="text-xs font-bold uppercase tracking-wider text-[#2563EB] dark:text-[#38BDF8]">About ExpoSync</p>
            <h2 className="mt-2 text-2xl font-bold sm:text-3xl">Bridging Academic Theory and Practical Industry Exposure</h2>
            <p className="mt-3 text-sm leading-relaxed text-[var(--text-secondary)] sm:text-base">
              ExpoSync replaces fragmented spreadsheets and paper attendance with a single verified workflow connecting
              students, colleges, and industry partners.
            </p>
          </div>

          <div className="mt-8 grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
            {[
              {
                title: 'Closing the Practical Gap',
                body: 'Connect classroom coursework directly to live production environments, mentored projects, and lab instrumentation.',
                icon: Compass,
                color: 'bg-blue-100 text-blue-700 dark:bg-blue-500/20 dark:text-blue-300',
              },
              {
                title: 'Streamlined Coordination',
                body: 'Replace scattered emails with structured participation requests, faculty nominations, and institutional bookings.',
                icon: Layers,
                color: 'bg-emerald-100 text-emerald-700 dark:bg-emerald-500/20 dark:text-emerald-300',
              },
              {
                title: 'Verified Practical Skills',
                body: 'Dual QR attendance and rubric-backed assessments ensure every recorded skill reflects actual participation.',
                icon: ShieldCheck,
                color: 'bg-violet-100 text-violet-700 dark:bg-violet-500/20 dark:text-violet-300',
              },
              {
                title: 'Centralized Exposure Record',
                body: 'Completed visits, trainings, projects, and certificates flow automatically into each student’s Exposure Passport.',
                icon: Sparkles,
                color: 'bg-amber-100 text-amber-800 dark:bg-amber-500/20 dark:text-amber-300',
              },
            ].map(card => (
              <article
                key={card.title}
                className="expo-hover-lift rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6 shadow-[var(--shadow-sm)]"
              >
                <span className={`grid size-11 place-items-center rounded-xl ${card.color}`}>
                  <card.icon size={21} aria-hidden="true" />
                </span>
                <h3 className="mt-4 text-lg font-semibold">{card.title}</h3>
                <p className="mt-2 text-sm leading-relaxed text-[var(--text-secondary)]">{card.body}</p>
              </article>
            ))}
          </div>
        </section>

        {/* Five Exposure Types */}
        <section id="exposures" className="border-y border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] py-16">
          <div className="mx-auto max-w-7xl px-4 sm:px-6 lg:px-8">
            <div className="max-w-2xl">
              <p className="text-xs font-bold uppercase tracking-wider text-[#2563EB] dark:text-[#38BDF8]">
                Five Exposure Categories
              </p>
              <h2 className="mt-2 text-2xl font-bold sm:text-3xl">Structured Formats for Real-World Learning</h2>
              <p className="mt-3 text-sm text-[var(--text-secondary)] sm:text-base">
                Explore how ExpoSync supports five distinct industrial exposure formats. Select any category to view
                learning outcomes and illustrative examples.
              </p>
            </div>

            <div className="mt-8 grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
              {EXPOSURE_TYPES.map(item => (
                <article
                  key={item.id}
                  className={`expo-hover-lift group flex flex-col overflow-hidden rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] shadow-[var(--shadow-sm)] ${item.borderClass}`}
                >
                  <div className="relative aspect-[16/10] overflow-hidden bg-slate-900">
                    <img
                      src={item.image}
                      alt={`${item.title} illustration`}
                      width={640}
                      height={400}
                      loading="lazy"
                      className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                    />
                  </div>
                  <div className="flex flex-1 flex-col p-6">
                    <div className="flex items-center justify-between gap-2">
                      <span className={`inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-xs font-semibold ${item.badgeClass}`}>
                        <item.icon size={14} aria-hidden="true" />
                        {item.title}
                      </span>
                    </div>
                    <h3 className="mt-3 text-lg font-semibold">{item.title}</h3>
                    <p className="mt-2 flex-1 text-sm leading-relaxed text-[var(--text-secondary)]">{item.shortDesc}</p>
                    <button
                      type="button"
                      onClick={() => setSelectedExposure(item)}
                      className="mt-5 inline-flex items-center gap-1.5 self-start rounded-lg border border-[var(--btn-secondary-border)] bg-[var(--btn-secondary-bg)] px-3.5 py-2 text-sm font-semibold text-[var(--btn-secondary-text)] hover:border-[#2563EB] hover:text-[#2563EB] dark:hover:text-[#38BDF8] expo-focus-transition"
                    >
                      Learn More
                      <ArrowRight size={15} aria-hidden="true" />
                    </button>
                  </div>
                </article>
              ))}
            </div>
          </div>
        </section>

        {/* Stakeholder Flashcards */}
        <section id="stakeholders" className="mx-auto max-w-7xl px-4 py-16 sm:px-6 lg:px-8">
          <div className="max-w-2xl">
            <p className="text-xs font-bold uppercase tracking-wider text-[#2563EB] dark:text-[#38BDF8]">
              Platform Stakeholders
            </p>
            <h2 className="mt-2 text-2xl font-bold sm:text-3xl">Role-Based Portals Built for Collaboration</h2>
            <p className="mt-3 text-sm text-[var(--text-secondary)] sm:text-base">
              Click or press Enter on any card to flip between role summaries and key capabilities.
            </p>
          </div>

          <div className="mt-8 grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
            {STAKEHOLDERS.map(card => (
              <Flashcard
                key={card.title}
                title={card.title}
                summary={card.summary}
                details={card.details}
                accentClass={card.accentClass}
                iconBgClass={card.iconBgClass}
                icon={card.icon}
              />
            ))}
          </div>
        </section>

        {/* How ExpoSync Works */}
        <section
          id="how-it-works"
          ref={workflowRef}
          className="border-y border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] py-16"
        >
          <div className="mx-auto max-w-7xl px-4 sm:px-6 lg:px-8">
            <div className="max-w-2xl">
              <p className="text-xs font-bold uppercase tracking-wider text-[#2563EB] dark:text-[#38BDF8]">
                How ExpoSync Works
              </p>
              <h2 className="mt-2 text-2xl font-bold sm:text-3xl">From Discovery to Verified Exposure Passport</h2>
              <p className="mt-3 text-sm text-[var(--text-secondary)] sm:text-base">
                Every verified exposure follows a traceable workflow. Individual exposure workflows may vary by exposure
                type and institution.
              </p>
            </div>

            <ol className="mt-10 grid gap-4 md:grid-cols-2 lg:grid-cols-4">
              {WORKFLOW_STEPS.map((item, index) => (
                <li
                  key={item.step}
                  style={{ transitionDelay: `${index * 55}ms` }}
                  className={`relative rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-sm)] transition-all duration-300 ${
                    workflowVisible ? 'translate-y-0 opacity-100' : 'translate-y-2 opacity-90'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className={`inline-flex size-9 items-center justify-center rounded-xl ${item.badgeClass}`}>
                      <item.icon size={18} aria-hidden="true" />
                    </span>
                    <span className="text-xs font-bold text-[var(--text-muted)]">Step {item.step}</span>
                  </div>
                  <h3 className="mt-4 text-base font-semibold">{item.title}</h3>
                  <p className="mt-1.5 text-sm leading-relaxed text-[var(--text-secondary)]">{item.description}</p>
                </li>
              ))}
            </ol>
          </div>
        </section>

        {/* Digital Exposure Passport Showcase */}
        <section id="passport" className="mx-auto max-w-7xl px-4 py-16 sm:px-6 lg:px-8">
          <div className="grid items-center gap-10 lg:grid-cols-12">
            <div className="lg:col-span-5">
              <p className="text-xs font-bold uppercase tracking-wider text-[#2563EB] dark:text-[#38BDF8]">
                Digital Exposure Passport
              </p>
              <h2 className="mt-2 text-2xl font-bold sm:text-3xl">A Portable, Tamper-Resistant Exposure Record</h2>
              <p className="mt-3 text-sm leading-relaxed text-[var(--text-secondary)] sm:text-base">
                ExpoSync dynamically compiles verified exposures, attendance, published assessments, endorsed skills, and
                valid certificates into an official PDF or privacy-controlled public share link.
              </p>
              <ul className="mt-5 space-y-2.5 text-sm text-[var(--text-secondary)]">
                {[
                  'Verified exposure timeline compiled from finalized records',
                  'Privacy-masked sharing (MINIMAL_VERIFIED) and instant revocation',
                  'Official PDF export and public certificate authenticity checks',
                ].map(point => (
                  <li key={point} className="flex items-start gap-2.5">
                    <CheckCircle2 size={17} aria-hidden="true" className="mt-0.5 shrink-0 text-[#10B981]" />
                    <span>{point}</span>
                  </li>
                ))}
              </ul>
            </div>

            <div className="lg:col-span-7">
              <div className="overflow-hidden rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] shadow-[var(--shadow-lg)]">
                <div className="bg-gradient-to-r from-[#0F172A] to-[#1D4ED8] px-6 py-5 text-white">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2 text-sm font-semibold">
                      <ShieldCheck size={18} aria-hidden="true" className="text-[#38BDF8]" />
                      ExpoSync Digital Exposure Passport
                    </div>
                    <span className="rounded-full bg-white/15 px-3 py-0.5 text-xs font-semibold text-sky-100">
                      Illustrative Preview Data
                    </span>
                  </div>
                  <p className="mt-3 text-lg font-bold">Sample Student Profile</p>
                  <p className="text-xs text-slate-300">Illustrative Department · Masked Public View</p>
                </div>

                <div className="space-y-4 p-6">
                  <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="text-sm font-semibold">Industrial Automation Walkthrough (Sample)</span>
                      <span className="rounded-full bg-[var(--status-success-bg)] px-2.5 py-0.5 text-xs font-semibold text-[var(--status-success-text)]">
                        Attendance Verified
                      </span>
                    </div>
                    <p className="mt-1 text-xs text-[var(--text-muted)]">
                      Assessment: Published · Certificate: Verified Serial Representation
                    </p>
                  </div>

                  <div className="grid gap-3 sm:grid-cols-2">
                    <div className="rounded-xl border border-[var(--border-subtle)] p-4">
                      <div className="flex items-center gap-2 text-xs font-semibold text-[#2563EB] dark:text-[#38BDF8]">
                        <Award size={15} aria-hidden="true" />
                        Verified Skills
                      </div>
                      <p className="mt-1.5 text-sm font-medium">Industrial Telemetry &amp; Safety (Sample)</p>
                    </div>
                    <div className="rounded-xl border border-[var(--border-subtle)] p-4">
                      <div className="flex items-center gap-2 text-xs font-semibold text-[#10B981]">
                        <Lock size={15} aria-hidden="true" />
                        Privacy-Controlled Sharing
                      </div>
                      <p className="mt-1.5 text-xs text-[var(--text-secondary)]">
                        Students choose scope, expiry, and can revoke share links immediately.
                      </p>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* Final Call-to-Action */}
        <section className="mx-auto max-w-7xl px-4 pb-16 sm:px-6 lg:px-8">
          <div className="rounded-2xl bg-gradient-to-r from-[#0F172A] via-[#1E3A8A] to-[#2563EB] px-6 py-10 text-white shadow-[var(--shadow-lg)] sm:px-10">
            <div className="flex flex-col items-start justify-between gap-6 lg:flex-row lg:items-center">
              <div className="max-w-xl">
                <h2 className="text-2xl font-bold sm:text-3xl">Ready to Explore ExpoSync?</h2>
                <p className="mt-2 text-sm text-sky-100 sm:text-base">
                  Sign in to your portal, register a new student or institutional account, or verify an issued
                  certificate.
                </p>
              </div>
              <div className="flex flex-wrap gap-3">
                <Link
                  to="/register"
                  className="rounded-xl bg-[#38BDF8] px-5 py-2.5 text-sm font-bold text-[#0F172A] hover:bg-sky-300 expo-focus-transition"
                >
                  Create an account
                </Link>
                <Link
                  to="/login"
                  className="rounded-xl border border-white/30 bg-white/10 px-5 py-2.5 text-sm font-semibold text-white hover:bg-white/20 expo-focus-transition"
                >
                  Sign in
                </Link>
                <Link
                  to="/verify-certificate"
                  className="rounded-xl border border-white/20 px-4 py-2.5 text-sm font-semibold text-sky-100 hover:bg-white/10 expo-focus-transition"
                >
                  Verify certificate
                </Link>
              </div>
            </div>
          </div>
        </section>
      </main>

      {/* Footer */}
      <footer className="border-t border-[var(--border-subtle)] bg-[var(--bg-surface)] py-10">
        <div className="mx-auto grid max-w-7xl gap-8 px-4 sm:grid-cols-2 sm:px-6 lg:grid-cols-4 lg:px-8">
          <div className="sm:col-span-2">
            <div className="flex items-center gap-2 font-bold text-[var(--text-primary)]">
              <span className="grid size-8 place-items-center rounded-lg bg-[#2563EB] text-white">
                <ShieldCheck size={17} aria-hidden="true" />
              </span>
              <span>ExpoSync</span>
            </div>
            <p className="mt-3 max-w-md text-sm text-[var(--text-secondary)]">
              A Digital Platform for Industry–Academia Collaboration and Practical Industrial Exposure.
            </p>
          </div>

          <div>
            <h3 className="text-xs font-bold uppercase tracking-wider text-[var(--text-muted)]">Platform</h3>
            <ul className="mt-3 space-y-2 text-sm">
              <li><Link to="/login" className="text-[var(--text-secondary)] hover:text-[#2563EB] dark:hover:text-[#38BDF8]">Sign in</Link></li>
              <li><Link to="/register" className="text-[var(--text-secondary)] hover:text-[#2563EB] dark:hover:text-[#38BDF8]">Create an account</Link></li>
              <li><Link to="/verify-certificate" className="text-[var(--text-secondary)] hover:text-[#2563EB] dark:hover:text-[#38BDF8]">Verify certificate</Link></li>
              <li><Link to="/verify-email" className="text-[var(--text-secondary)] hover:text-[#2563EB] dark:hover:text-[#38BDF8]">Verify email</Link></li>
            </ul>
          </div>

          <div>
            <h3 className="text-xs font-bold uppercase tracking-wider text-[var(--text-muted)]">Exposure Types</h3>
            <ul className="mt-3 space-y-2 text-sm">
              {EXPOSURE_TYPES.map(item => (
                <li key={item.id}>
                  <a href="#exposures" className="text-[var(--text-secondary)] hover:text-[#2563EB] dark:hover:text-[#38BDF8]">
                    {item.title}
                  </a>
                </li>
              ))}
            </ul>
          </div>
        </div>
      </footer>

      {/* Learn More Informational Modal */}
      <InfoModal
        open={selectedExposure !== null}
        title={selectedExposure?.title ?? ''}
        onClose={() => setSelectedExposure(null)}
      >
        {selectedExposure && (
          <div className="space-y-5">
            <div className="overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-slate-900">
              <img
                src={selectedExposure.image}
                alt={`${selectedExposure.title} illustration`}
                width={640}
                height={400}
                className="aspect-[16/10] w-full object-cover"
              />
            </div>

            <div>
              <h4 className="text-sm font-bold uppercase tracking-wider text-[#2563EB] dark:text-[#38BDF8]">
                What It Means
              </h4>
              <p className="mt-1.5 text-sm leading-relaxed text-[var(--text-secondary)]">
                {selectedExposure.whatItMeans}
              </p>
            </div>

            <div>
              <h4 className="text-sm font-bold uppercase tracking-wider text-[#10B981]">
                What Students Can Learn
              </h4>
              <ul className="mt-2 space-y-1.5 text-sm text-[var(--text-secondary)]">
                {selectedExposure.whatStudentsLearn.map(point => (
                  <li key={point} className="flex items-start gap-2">
                    <CheckCircle2 size={15} aria-hidden="true" className="mt-0.5 shrink-0 text-[#10B981]" />
                    <span>{point}</span>
                  </li>
                ))}
              </ul>
            </div>

            <div>
              <h4 className="text-sm font-bold uppercase tracking-wider text-[#8B5CF6]">Key Benefits</h4>
              <ul className="mt-2 space-y-1.5 text-sm text-[var(--text-secondary)]">
                {selectedExposure.keyBenefits.map(benefit => (
                  <li key={benefit} className="flex items-start gap-2">
                    <Sparkles size={15} aria-hidden="true" className="mt-0.5 shrink-0 text-[#8B5CF6]" />
                    <span>{benefit}</span>
                  </li>
                ))}
              </ul>
            </div>

            <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-secondary)]">
              {selectedExposure.illustrativeExample}
            </div>
          </div>
        )}
      </InfoModal>
    </div>
  )
}
