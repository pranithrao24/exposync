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
import engineeringLabImg from '../../assets/images/engineering-lab.jpg'
import heroIndustrialVisitImg from '../../assets/images/hero-industrial-visit.jpg'
import studentsCollabImg from '../../assets/images/students-collab.jpg'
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

  const healthConnected = message === 'Backend connected'

  return (
    <div className="min-h-dvh bg-[var(--bg-page)] text-[var(--text-primary)]">
      {/* Floating Rounded Navigation */}
      <div className="sticky top-0 z-40 px-3 pt-3 sm:px-6 lg:px-8">
        <header className="expo-glass mx-auto max-w-7xl rounded-2xl border border-[var(--border-gold)]/35 shadow-[var(--shadow-md)]">
          <div className="flex items-center justify-between gap-4 px-4 py-3 sm:px-6">
            <a href="#home" className="flex items-center gap-2.5 font-bold tracking-tight text-[var(--text-primary)]">
              <span className="grid size-9 place-items-center rounded-xl bg-gradient-to-br from-[#B68B35] to-[#E8C779] text-[#080808] shadow-sm">
                <ShieldCheck size={19} aria-hidden="true" />
              </span>
              <span className="text-lg">ExpoSync</span>
            </a>

            <nav aria-label="Primary sections" className="hidden items-center gap-6 lg:flex">
              {NAV_LINKS.map(item => (
                <a
                  key={item.href}
                  href={item.href}
                  className="group relative py-1 text-sm font-medium text-[var(--text-secondary)] hover:text-[var(--accent-primary)] expo-focus-transition"
                >
                  <span>{item.label}</span>
                  <span
                    aria-hidden="true"
                    className="pointer-events-none absolute inset-x-0 bottom-0 h-0.5 origin-left scale-x-0 bg-gradient-to-r from-[#B68B35] to-[#E8C779] transition-transform duration-200 group-hover:scale-x-100"
                  />
                </a>
              ))}
            </nav>

            <div className="flex items-center gap-2 sm:gap-3">
              <ThemeToggle compact />
              <Link
                to="/login"
                className="expo-btn-outline-gold hidden rounded-xl px-3.5 py-2 text-sm font-semibold sm:inline-flex"
              >
                Sign in
              </Link>
              <Link
                to="/register"
                className="expo-btn-gold hidden rounded-xl px-4 py-2 text-sm font-semibold sm:inline-flex"
              >
                Create account
              </Link>
              <button
                type="button"
                className="rounded-xl border border-[var(--border-subtle)] p-2 text-[var(--text-primary)] hover:border-[var(--border-gold)] lg:hidden"
                aria-label={mobileMenuOpen ? 'Close navigation menu' : 'Open navigation menu'}
                aria-expanded={mobileMenuOpen}
                aria-controls="landing-mobile-nav"
                onClick={() => setMobileMenuOpen(prev => !prev)}
              >
                {mobileMenuOpen ? <X size={19} aria-hidden="true" /> : <Menu size={19} aria-hidden="true" />}
              </button>
            </div>
          </div>

          {mobileMenuOpen && (
            <div
              id="landing-mobile-nav"
              className="expo-slide-up border-t border-[var(--border-subtle)] px-4 py-4 lg:hidden"
            >
              <nav aria-label="Mobile sections" className="flex flex-col gap-1">
                {NAV_LINKS.map(item => (
                  <a
                    key={item.href}
                    href={item.href}
                    onClick={() => setMobileMenuOpen(false)}
                    className="rounded-xl px-3 py-2 text-sm font-medium text-[var(--text-secondary)] hover:bg-[var(--bg-surface-secondary)] hover:text-[var(--accent-primary)]"
                  >
                    {item.label}
                  </a>
                ))}
              </nav>
              <div className="mt-4 grid grid-cols-2 gap-2 border-t border-[var(--border-subtle)] pt-4">
                <Link
                  to="/login"
                  onClick={() => setMobileMenuOpen(false)}
                  className="expo-btn-outline-gold rounded-xl px-3 py-2 text-center text-sm font-semibold"
                >
                  Sign in
                </Link>
                <Link
                  to="/register"
                  onClick={() => setMobileMenuOpen(false)}
                  className="expo-btn-gold rounded-xl px-3 py-2 text-center text-sm font-semibold"
                >
                  Create account
                </Link>
              </div>
            </div>
          )}
        </header>
      </div>

      <main>
        {/* Cinematic Hero Section */}
        <section
          id="home"
          className="expo-bg-midnight relative -mt-20 overflow-hidden pt-32 pb-20 text-[#FAF7F0] sm:pt-36 sm:pb-24"
        >
          <div aria-hidden="true" className="expo-pattern-grid pointer-events-none absolute inset-0 opacity-45" />
          <div aria-hidden="true" className="expo-bg-aurora pointer-events-none absolute inset-0" />
          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-x-0 bottom-0 h-px bg-gradient-to-r from-transparent via-[#B68B35]/70 to-transparent"
          />

          <div className="relative mx-auto grid max-w-7xl items-center gap-12 px-4 sm:px-6 lg:grid-cols-12 lg:px-8">
            <div className="expo-slide-up lg:col-span-6">
              <div className="inline-flex items-center gap-2 rounded-full border border-[#55462B] bg-[#171717]/85 px-3.5 py-1.5 text-xs font-semibold text-[#E8C779]">
                <Sparkles size={14} aria-hidden="true" />
                <span>Industry–Academia Collaboration Platform</span>
              </div>

              <h1 className="expo-editorial-title mt-6 tracking-tight text-[#FAF7F0]">
                Beyond the Classroom.{' '}
                <span className="bg-gradient-to-r from-[#B68B35] via-[#E8C779] to-[#F5E6C8] bg-clip-text text-transparent">
                  Towards Excellence.
                </span>
              </h1>

              <p className="mt-5 max-w-xl text-base leading-relaxed text-[#D4C5AA] sm:text-lg">
                Connect with industries, gain meaningful practical experience and build verified professional
                credentials through ExpoSync.
              </p>

              <div className="mt-8 flex flex-wrap items-center gap-3">
                <Link
                  to="/register"
                  className="expo-btn-gold inline-flex items-center gap-2 rounded-xl px-6 py-3 text-sm font-bold"
                >
                  Create an account
                  <ArrowRight size={16} aria-hidden="true" />
                </Link>
                <a
                  href="#how-it-works"
                  className="inline-flex items-center gap-2 rounded-xl border border-[#55462B] bg-[#171717]/80 px-5 py-3 text-sm font-semibold text-[#FAF7F0] hover:border-[#E8C779] hover:bg-[#242424] expo-focus-transition"
                >
                  How It Works
                </a>
                <Link
                  to="/verify-certificate"
                  className="inline-flex items-center gap-2 rounded-xl border border-[#353535] px-4 py-3 text-sm font-semibold text-[#D4C5AA] hover:border-[#B68B35] hover:text-[#FAF7F0] expo-focus-transition"
                >
                  Verify certificate
                </Link>
              </div>

              <div className="mt-8 flex flex-wrap items-center gap-3 text-xs">
                <span
                  role="status"
                  className={`inline-flex items-center gap-2 rounded-full border px-3 py-1.5 font-semibold ${
                    healthConnected
                      ? 'border-emerald-500/40 bg-emerald-500/15 text-emerald-300'
                      : 'border-[#55462B] bg-[#171717]/90 text-[#D4C5AA]'
                  }`}
                >
                  <Activity size={14} aria-hidden="true" />
                  {message}
                </span>
                <span className="text-[#B9AD98]">
                  Supporting verified colleges, industries &amp; students
                </span>
              </div>
            </div>

            <div className="expo-fade-in relative lg:col-span-6">
              <div className="relative overflow-hidden rounded-3xl border border-[#B68B35]/45 bg-[#080808] p-2 shadow-[var(--shadow-gold)]">
                <div className="relative overflow-hidden rounded-2xl">
                  <img
                    src={heroIndustrialVisitImg}
                    alt="Engineering trainees and supervisors wearing safety hard hats and protective eyewear reviewing an inspection checklist inside an industrial facility"
                    width={1280}
                    height={851}
                    className="aspect-[4/3] w-full object-cover object-[center_20%]"
                  />
                  <div
                    aria-hidden="true"
                    className="pointer-events-none absolute inset-0 bg-gradient-to-t from-[#080808]/75 via-[#080808]/15 to-transparent"
                  />
                </div>

                {/* Floating Glass Stakeholder Cards */}
                <div className="mt-2 grid gap-2 sm:grid-cols-3">
                  <div className="expo-float rounded-xl border border-[#55462B] bg-[#171717]/90 p-3 backdrop-blur-md">
                    <div className="flex items-center gap-2 text-xs font-semibold text-[#E8C779]">
                      <GraduationCap size={14} aria-hidden="true" />
                      <span>Students</span>
                    </div>
                    <p className="mt-1 text-xs text-[#D4C5AA]">Verified skills &amp; Passport</p>
                  </div>
                  <div
                    style={{ animationDelay: '1.2s' }}
                    className="expo-float rounded-xl border border-[#55462B] bg-[#171717]/90 p-3 backdrop-blur-md"
                  >
                    <div className="flex items-center gap-2 text-xs font-semibold text-[#E8C779]">
                      <Building2 size={14} aria-hidden="true" />
                      <span>Colleges</span>
                    </div>
                    <p className="mt-1 text-xs text-[#D4C5AA]">Cohort bookings &amp; oversight</p>
                  </div>
                  <div
                    style={{ animationDelay: '2.4s' }}
                    className="expo-float rounded-xl border border-[#55462B] bg-[#171717]/90 p-3 backdrop-blur-md"
                  >
                    <div className="flex items-center gap-2 text-xs font-semibold text-[#E8C779]">
                      <Factory size={14} aria-hidden="true" />
                      <span>Industries</span>
                    </div>
                    <p className="mt-1 text-xs text-[#D4C5AA]">Sessions, QR &amp; certificates</p>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* About ExpoSync — Asymmetric Bento Grid */}
        <section id="about" className="mx-auto max-w-7xl px-4 py-16 sm:px-6 sm:py-20 lg:px-8">
          <div className="max-w-2xl">
            <p className="expo-eyebrow">About ExpoSync</p>
            <h2 className="mt-2 text-3xl font-bold tracking-tight sm:text-4xl">
              Structured bridges from academic learning to real industry practice
            </h2>
            <p className="mt-3 text-base text-[var(--text-secondary)]">
              ExpoSync replaces fragmented emails and manual registers with one verified workspace for discovery,
              institutional approvals, attendance, evaluations, and credentials.
            </p>
          </div>

          <div className="mt-10 grid gap-5 lg:grid-cols-12">
            {/* Large editorial feature card */}
            <article className="expo-card-glow relative overflow-hidden rounded-3xl border border-[var(--border-subtle)] bg-[#080808] text-[#FAF7F0] lg:col-span-7">
              <img
                src={engineeringLabImg}
                alt="Modern university engineering laboratory equipped for practical training"
                width={1280}
                height={853}
                loading="lazy"
                className="h-64 w-full object-cover opacity-80 sm:h-80"
              />
              <div
                aria-hidden="true"
                className="pointer-events-none absolute inset-0 bg-gradient-to-t from-[#080808] via-[#080808]/60 to-transparent"
              />
              <div className="relative -mt-24 p-6 sm:p-8">
                <span className="inline-flex items-center gap-1.5 rounded-full border border-[#B68B35]/50 bg-[#171717]/90 px-3 py-1 text-xs font-semibold text-[#E8C779]">
                  <Compass size={13} aria-hidden="true" />
                  Academic-to-Industry Alignment
                </span>
                <h3 className="mt-3 text-xl font-bold text-[#FAF7F0] sm:text-2xl">
                  Bridging Classroom Theory and Production Reality
                </h3>
                <p className="mt-2 text-sm leading-relaxed text-[#D4C5AA]">
                  Students transition from theoretical coursework to supervised industrial visits, practical workshops,
                  and live engineering projects coordinated directly with verified partner organizations.
                </p>
              </div>
            </article>

            {/* Right stacked bento cards */}
            <div className="grid gap-5 lg:col-span-5">
              <article className="expo-card-glow rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6 shadow-[var(--shadow-sm)]">
                <span className="grid size-11 place-items-center rounded-xl bg-[#B68B35]/15 text-[var(--accent-primary)]">
                  <Building2 size={21} aria-hidden="true" />
                </span>
                <h3 className="mt-4 text-lg font-semibold">Centralized College–Industry Coordination</h3>
                <p className="mt-2 text-sm leading-relaxed text-[var(--text-secondary)]">
                  Institutional verification, department nominations, seat bookings, and custom exposure proposals live
                  in one structured workflow.
                </p>
              </article>

              <article className="expo-card-glow rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-6 shadow-[var(--shadow-sm)]">
                <span className="grid size-11 place-items-center rounded-xl bg-emerald-500/15 text-emerald-700 dark:text-emerald-300">
                  <Award size={21} aria-hidden="true" />
                </span>
                <h3 className="mt-4 text-lg font-semibold">Verified Skills &amp; Digital Credentials</h3>
                <p className="mt-2 text-sm leading-relaxed text-[var(--text-secondary)]">
                  Dual-validated QR attendance, mentor rubric assessments, and serial-verified PDF certificates compile
                  into each student’s Digital Exposure Passport.
                </p>
              </article>
            </div>
          </div>
        </section>

        {/* Five Exposure Types — Asymmetric Interactive Cards */}
        <section
          id="exposures"
          className="border-y border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] py-16 sm:py-20"
        >
          <div className="mx-auto max-w-7xl px-4 sm:px-6 lg:px-8">
            <div className="flex flex-wrap items-end justify-between gap-4">
              <div className="max-w-2xl">
                <p className="expo-eyebrow">Exposure Categories</p>
                <h2 className="mt-2 text-3xl font-bold tracking-tight sm:text-4xl">
                  Five pathways to real-world capability
                </h2>
              </div>
              <p className="text-sm text-[var(--text-muted)]">
                Select any category to inspect learning outcomes and workflow details.
              </p>
            </div>

            <div className="mt-10 grid gap-6 md:grid-cols-2 lg:grid-cols-6">
              {EXPOSURE_TYPES.map((item, idx) => {
                const spanClass = idx < 2 ? 'lg:col-span-3' : 'lg:col-span-2'
                return (
                  <article
                    key={item.id}
                    className={`expo-tilt-card group flex flex-col overflow-hidden rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] shadow-[var(--shadow-sm)] ${spanClass} ${item.borderClass}`}
                  >
                    <div className="relative aspect-[16/10] overflow-hidden bg-[#080808]">
                      <img
                        src={item.image}
                        alt={item.imageAlt}
                        width={1280}
                        height={853}
                        loading="lazy"
                        className="h-full w-full object-cover object-[center_22%] transition-transform duration-300 group-hover:scale-105"
                      />
                      <div
                        aria-hidden="true"
                        className="pointer-events-none absolute inset-0 bg-gradient-to-t from-[#080808]/55 via-transparent to-transparent"
                      />
                      <span
                        className={`absolute top-3 left-3 inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-xs font-semibold ${item.badgeClass}`}
                      >
                        <item.icon size={13} aria-hidden="true" />
                        {item.title}
                      </span>
                    </div>

                    <div className="flex flex-1 flex-col justify-between p-6">
                      <div>
                        <h3 className="text-xl font-semibold text-[var(--text-primary)]">{item.title}</h3>
                        <p className="mt-2 text-sm leading-relaxed text-[var(--text-secondary)]">
                          {item.shortDesc}
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={() => setSelectedExposure(item)}
                        className="expo-btn-outline-gold mt-5 inline-flex w-fit items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold"
                      >
                        Learn More
                        <ArrowRight size={15} aria-hidden="true" />
                      </button>
                    </div>
                  </article>
                )
              })}
            </div>
          </div>
        </section>

        {/* Stakeholder Interactive 3D Flashcards */}
        <section className="mx-auto max-w-7xl px-4 py-16 sm:px-6 sm:py-20 lg:px-8">
          <div className="grid items-end gap-8 lg:grid-cols-12">
            <div className="lg:col-span-7">
              <p className="expo-eyebrow">Who Uses ExpoSync</p>
              <h2 className="mt-2 text-3xl font-bold tracking-tight sm:text-4xl">
                Designed around every stakeholder in the exposure lifecycle
              </h2>
              <p className="mt-3 max-w-2xl text-base text-[var(--text-secondary)]">
                Flip any role card with click, tap, Enter, or Space to compare portal capabilities.
              </p>
            </div>
            <div className="overflow-hidden rounded-2xl border border-[var(--border-gold)]/40 bg-[#080808] lg:col-span-5">
              <img
                src={studentsCollabImg}
                alt="Engineering students collaborating in a technical workshop"
                width={1280}
                height={853}
                loading="lazy"
                className="h-36 w-full object-cover opacity-90"
              />
            </div>
          </div>

          <div className="mt-10 grid gap-5 sm:grid-cols-2 xl:grid-cols-4">
            {STAKEHOLDERS.map(role => (
              <Flashcard
                key={role.title}
                title={role.title}
                summary={role.summary}
                details={role.details}
                accentClass={role.accentClass}
                iconBgClass={role.iconBgClass}
                icon={role.icon}
              />
            ))}
          </div>
        </section>

        {/* Golden Exposure Workflow Timeline */}
        <section
          id="how-it-works"
          ref={workflowRef}
          className="border-y border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] py-16 sm:py-20"
        >
          <div className="mx-auto max-w-7xl px-4 sm:px-6 lg:px-8">
            <div className="max-w-3xl">
              <p className="expo-eyebrow">How ExpoSync Works</p>
              <h2 className="mt-2 text-3xl font-bold tracking-tight sm:text-4xl">
                An eight-stage golden journey from discovery to verified Passport
              </h2>
              <p className="mt-3 text-sm text-[var(--text-muted)]">
                Note: Actual workflow stages vary by exposure type — for example, live industry projects use
                application, milestone submissions, and mentor reviews instead of session seat bookings.
              </p>
            </div>

            <div className="relative mt-12">
              {/* Vertical golden spine */}
              <div
                aria-hidden="true"
                className="pointer-events-none absolute top-4 bottom-4 left-5 w-0.5 bg-gradient-to-b from-[#B68B35] via-[#E8C779] to-[#B68B35]/30 lg:left-1/2 lg:-translate-x-px"
              />

              <ol className="space-y-6 lg:space-y-8">
                {WORKFLOW_STEPS.map((item, index) => {
                  const isLeft = index % 2 === 0
                  return (
                    <li
                      key={item.step}
                      style={{ transitionDelay: `${index * 60}ms` }}
                      className={`relative grid items-center gap-4 pl-14 transition-all duration-500 lg:grid-cols-2 lg:gap-10 lg:pl-0 ${
                        workflowVisible ? 'translate-y-0 opacity-100' : 'translate-y-4 opacity-0'
                      }`}
                    >
                      {/* Numbered gold milestone node */}
                      <span
                        aria-hidden="true"
                        className="absolute top-5 left-0 grid size-10 place-items-center rounded-full border-2 border-[#E8C779] bg-[#080808] text-xs font-bold text-[#E8C779] shadow-[var(--shadow-gold)] lg:top-1/2 lg:left-1/2 lg:-translate-x-1/2 lg:-translate-y-1/2"
                      >
                        {item.step}
                      </span>

                      <div className={isLeft ? 'lg:pr-8' : 'lg:col-start-2 lg:pl-8'}>
                        <div className="expo-card-glow rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] p-5 shadow-[var(--shadow-sm)]">
                          <div className="flex items-center justify-between gap-3">
                            <span className="inline-flex items-center gap-1.5 rounded-full border border-[#B68B35]/40 bg-[#B68B35]/10 px-2.5 py-0.5 text-xs font-semibold text-[var(--accent-primary)]">
                              Stage {item.step}
                            </span>
                            <span className={`grid size-8 place-items-center rounded-lg ${item.badgeClass}`}>
                              <item.icon size={16} aria-hidden="true" />
                            </span>
                          </div>
                          <h3 className="mt-3 text-base font-semibold text-[var(--text-primary)]">{item.title}</h3>
                          <p className="mt-1.5 text-sm leading-relaxed text-[var(--text-secondary)]">
                            {item.description}
                          </p>
                        </div>
                      </div>
                    </li>
                  )
                })}
              </ol>
            </div>
          </div>
        </section>

        {/* Signature Digital Exposure Passport Showcase */}
        <section id="passport" className="mx-auto max-w-7xl px-4 py-16 sm:px-6 sm:py-20 lg:px-8">
          <div className="grid items-center gap-10 lg:grid-cols-12">
            <div className="lg:col-span-5">
              <p className="expo-eyebrow">Digital Exposure Passport</p>
              <h2 className="mt-2 text-3xl font-bold tracking-tight sm:text-4xl">
                Privacy-controlled proof of practical industrial experience
              </h2>
              <p className="mt-4 text-base leading-relaxed text-[var(--text-secondary)]">
                Students compile verified exposures, skill assessments, and official certificates into a portable
                credential with granular visibility controls.
              </p>
              <ul className="mt-6 space-y-3 text-sm text-[var(--text-secondary)]">
                <li className="flex items-start gap-2.5">
                  <Lock size={17} aria-hidden="true" className="mt-0.5 shrink-0 text-[var(--accent-primary)]" />
                  <span>
                    Supports revocable share links with <strong className="text-[var(--text-primary)]">MINIMAL_VERIFIED</strong> or{' '}
                    <strong className="text-[var(--text-primary)]">FULL_PORTFOLIO</strong> visibility.
                  </span>
                </li>
                <li className="flex items-start gap-2.5">
                  <Award size={17} aria-hidden="true" className="mt-0.5 shrink-0 text-emerald-600 dark:text-emerald-400" />
                  <span>
                    Includes official backend-generated PDF exports and public serial verification for certificates.
                  </span>
                </li>
                <li className="flex items-start gap-2.5">
                  <Layers size={17} aria-hidden="true" className="mt-0.5 shrink-0 text-[var(--accent-primary)]" />
                  <span>
                    No sensitive emergency contacts or internal student records are exposed on public shared links.
                  </span>
                </li>
              </ul>
            </div>

            <div className="lg:col-span-7">
              <div className="expo-bg-midnight relative overflow-hidden rounded-3xl border border-[#B68B35]/65 p-6 text-[#FAF7F0] shadow-[var(--shadow-gold)] sm:p-8">
                <div aria-hidden="true" className="expo-bg-aurora pointer-events-none absolute inset-0" />
                <div className="relative z-10">
                  <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#55462B] pb-4">
                    <div className="flex items-center gap-2.5">
                      <span className="grid size-9 place-items-center rounded-xl bg-gradient-to-br from-[#B68B35] to-[#E8C779] text-[#080808]">
                        <ShieldCheck size={18} aria-hidden="true" />
                      </span>
                      <div>
                        <p className="text-sm font-bold tracking-tight text-[#FAF7F0]">
                          ExpoSync Digital Exposure Passport
                        </p>
                        <p className="text-xs text-[#D4C5AA]">Royal Black &amp; Gold Credential Preview</p>
                      </div>
                    </div>
                    <span className="rounded-full border border-[#E8C779]/50 bg-[#B68B35]/20 px-3 py-1 text-[11px] font-bold tracking-wider text-[#E8C779] uppercase">
                      Illustrative Sample
                    </span>
                  </div>

                  <div className="mt-5 grid gap-4 sm:grid-cols-2">
                    <div className="rounded-2xl border border-[#55462B] bg-[#171717]/90 p-4">
                      <p className="text-xs font-medium text-[#B9AD98]">Illustrative Holder</p>
                      <p className="mt-1 text-base font-semibold text-[#FAF7F0]">Demo Engineering Student</p>
                      <p className="mt-0.5 text-xs text-[#D4C5AA]">Sample Institution · Verified Cohort</p>
                    </div>
                    <div className="rounded-2xl border border-[#55462B] bg-[#171717]/90 p-4">
                      <p className="text-xs font-medium text-[#B9AD98]">Visibility Mode</p>
                      <p className="mt-1 text-base font-semibold text-[#E8C779]">MINIMAL_VERIFIED</p>
                      <p className="mt-0.5 text-xs text-[#D4C5AA]">Time-limited · Revocable share</p>
                    </div>
                  </div>

                  <div className="mt-4 rounded-2xl border border-[#55462B] bg-[#171717]/80 p-4">
                    <p className="text-xs font-semibold tracking-wider text-[#E8C779] uppercase">
                      Illustrative Verified Skills &amp; Exposures
                    </p>
                    <div className="mt-3 flex flex-wrap gap-2">
                      {[
                        'PLC & Telemetry Basics',
                        'Industrial Safety Compliance',
                        'Supervised Equipment Ops',
                        'Certificate Serial Verified',
                      ].map(skill => (
                        <span
                          key={skill}
                          className="rounded-full border border-[#55462B] bg-[#242424] px-3 py-1 text-xs font-medium text-[#FAF7F0]"
                        >
                          {skill}
                        </span>
                      ))}
                    </div>
                  </div>

                  <p className="mt-4 text-xs text-[#B9AD98]">
                    All sample fields above are illustrative only. Actual Passports display live backend records and
                    never expose private student contacts or raw share tokens.
                  </p>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* Closing CTA */}
        <section className="mx-auto max-w-7xl px-4 pb-16 sm:px-6 lg:px-8">
          <div className="expo-bg-midnight relative overflow-hidden rounded-3xl border border-[#B68B35]/50 p-8 text-[#FAF7F0] shadow-[var(--shadow-gold)] sm:p-12">
            <div aria-hidden="true" className="expo-bg-aurora pointer-events-none absolute inset-0" />
            <div aria-hidden="true" className="expo-pattern-grid pointer-events-none absolute inset-0 opacity-35" />
            <div className="relative z-10 flex flex-wrap items-center justify-between gap-6">
              <div className="max-w-2xl">
                <p className="text-xs font-bold tracking-[0.14em] text-[#E8C779] uppercase">Get Started</p>
                <h2 className="mt-2 text-2xl font-bold tracking-tight text-[#FAF7F0] sm:text-4xl">
                  Ready to connect academic learning with verified industry exposure?
                </h2>
                <p className="mt-3 text-sm leading-relaxed text-[#D4C5AA] sm:text-base">
                  Register as a student, college, or industry partner, or verify an issued ExpoSync certificate.
                </p>
              </div>
              <div className="flex flex-wrap gap-3">
                <Link to="/register" className="expo-btn-gold rounded-xl px-5 py-3 text-sm font-bold">
                  Create an account
                </Link>
                <Link
                  to="/login"
                  className="rounded-xl border border-[#55462B] bg-[#171717]/85 px-5 py-3 text-sm font-semibold text-[#FAF7F0] hover:border-[#E8C779] hover:bg-[#242424] expo-focus-transition"
                >
                  Sign in
                </Link>
                <Link
                  to="/verify-certificate"
                  className="rounded-xl border border-[#353535] px-4 py-3 text-sm font-semibold text-[#D4C5AA] hover:border-[#B68B35] hover:text-[#FAF7F0] expo-focus-transition"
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
              <span className="grid size-8 place-items-center rounded-lg bg-gradient-to-br from-[#B68B35] to-[#E8C779] text-[#080808]">
                <ShieldCheck size={17} aria-hidden="true" />
              </span>
              <span>ExpoSync</span>
            </div>
            <p className="mt-3 max-w-md text-sm text-[var(--text-secondary)]">
              A Digital Platform for Industry–Academia Collaboration and Practical Industrial Exposure.
            </p>
            <p className="mt-3 text-xs text-[var(--text-muted)]">
              Photography: vicwag (CC0), U.S. Navy &amp; ENERGY.GOV (Public domain), Prabhupuducherry (CC BY-SA 3.0), Social Bazaari &amp; Robolab tech (CC BY-SA 4.0), AIU Kuwait (CC BY-SA 4.0), and Southern Arkansas University (CC BY-SA 3.0) via Wikimedia Commons. Typography: Outfit &amp; DM Sans (SIL OFL 1.1).
            </p>
          </div>

          <div>
            <h3 className="text-xs font-bold tracking-wider text-[var(--text-muted)] uppercase">Platform</h3>
            <ul className="mt-3 space-y-2 text-sm">
              <li>
                <Link to="/login" className="text-[var(--text-secondary)] hover:text-[var(--accent-primary)]">
                  Sign in
                </Link>
              </li>
              <li>
                <Link to="/register" className="text-[var(--text-secondary)] hover:text-[var(--accent-primary)]">
                  Create an account
                </Link>
              </li>
              <li>
                <Link
                  to="/verify-certificate"
                  className="text-[var(--text-secondary)] hover:text-[var(--accent-primary)]"
                >
                  Verify certificate
                </Link>
              </li>
              <li>
                <Link to="/verify-email" className="text-[var(--text-secondary)] hover:text-[var(--accent-primary)]">
                  Verify email
                </Link>
              </li>
            </ul>
          </div>

          <div>
            <h3 className="text-xs font-bold tracking-wider text-[var(--text-muted)] uppercase">Exposure Types</h3>
            <ul className="mt-3 space-y-2 text-sm">
              {EXPOSURE_TYPES.map(item => (
                <li key={item.id}>
                  <a href="#exposures" className="text-[var(--text-secondary)] hover:text-[var(--accent-primary)]">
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
            <div className="overflow-hidden rounded-xl border border-[var(--border-gold)]/40 bg-[#080808]">
              <img
                src={selectedExposure.image}
                alt={selectedExposure.imageAlt}
                width={1280}
                height={853}
                className="aspect-[16/10] w-full object-cover object-[center_22%]"
              />
            </div>

            <div>
              <h4 className="text-sm font-bold tracking-wider text-[var(--accent-primary)] uppercase">
                What It Means
              </h4>
              <p className="mt-1.5 text-sm leading-relaxed text-[var(--text-secondary)]">
                {selectedExposure.whatItMeans}
              </p>
            </div>

            <div>
              <h4 className="text-sm font-bold tracking-wider text-emerald-700 uppercase dark:text-emerald-300">
                What Students Can Learn
              </h4>
              <ul className="mt-2 space-y-1.5 text-sm text-[var(--text-secondary)]">
                {selectedExposure.whatStudentsLearn.map(point => (
                  <li key={point} className="flex items-start gap-2">
                    <CheckCircle2 size={15} aria-hidden="true" className="mt-0.5 shrink-0 text-emerald-600 dark:text-emerald-400" />
                    <span>{point}</span>
                  </li>
                ))}
              </ul>
            </div>

            <div>
              <h4 className="text-sm font-bold tracking-wider text-violet-700 uppercase dark:text-violet-300">
                Key Benefits
              </h4>
              <ul className="mt-2 space-y-1.5 text-sm text-[var(--text-secondary)]">
                {selectedExposure.keyBenefits.map(benefit => (
                  <li key={benefit} className="flex items-start gap-2">
                    <Sparkles size={15} aria-hidden="true" className="mt-0.5 shrink-0 text-violet-600 dark:text-violet-400" />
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
