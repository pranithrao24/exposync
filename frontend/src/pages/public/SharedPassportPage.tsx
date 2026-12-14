import { useEffect, useState } from 'react'
import axios from 'axios'
import { Award, CheckCircle2, Download, ExternalLink, ShieldAlert, ShieldCheck } from 'lucide-react'
import { Link, useSearchParams } from 'react-router'
import { ThemeToggle } from '../../components/ui/ThemeToggle'
import { button, panel, secondary } from '../admin/AdminComponents'
import { dateTime, humanize } from '../admin/adminData'
import {
  downloadPublicSharedPassportPdf,
  fetchPublicSharedPassport,
} from '../../services/passportService'
import { exposureTypeLabel } from '../../types/opportunity'
import type { PublicPassportResponse } from '../../types/passport'

type LoadState =
  | { kind: 'missing_token' }
  | { kind: 'loading' }
  | { kind: 'loaded'; data: PublicPassportResponse }
  | { kind: 'not_found'; message: string }
  | { kind: 'rate_limited'; message: string }
  | { kind: 'error'; message: string }

function extractErrorMessage(failure: unknown, fallback: string): string {
  if (!axios.isAxiosError(failure)) return fallback
  const data = failure.response?.data as { message?: unknown } | undefined
  if (typeof data?.message === 'string' && data.message.trim()) {
    return data.message
  }
  return fallback
}

export default function SharedPassportPage() {
  const [searchParams] = useSearchParams()
  const token = (searchParams.get('token') ?? '').trim()
  const [state, setState] = useState<LoadState>(token ? { kind: 'loading' } : { kind: 'missing_token' })
  const [downloading, setDownloading] = useState(false)
  const [downloadError, setDownloadError] = useState('')

  useEffect(() => {
    let meta = document.querySelector('meta[name="referrer"]')
    const created = !meta
    const previous = meta?.getAttribute('content') ?? null
    if (!meta) {
      meta = document.createElement('meta')
      meta.setAttribute('name', 'referrer')
      document.head.appendChild(meta)
    }
    meta.setAttribute('content', 'no-referrer')
    return () => {
      if (created) {
        meta?.remove()
      } else if (previous !== null) {
        meta?.setAttribute('content', previous)
      }
    }
  }, [])

  useEffect(() => {
    if (!token) return
    const controller = new AbortController()
    fetchPublicSharedPassport(token, controller.signal)
      .then(data => {
        if (!controller.signal.aborted) {
          setState({ kind: 'loaded', data })
        }
      })
      .catch(failure => {
        if (controller.signal.aborted) return
        if (axios.isAxiosError(failure)) {
          const status = failure.response?.status
          if (status === 400) {
            setState({
              kind: 'missing_token',
            })
            return
          }
          if (status === 404) {
            setState({
              kind: 'not_found',
              message: extractErrorMessage(
                failure,
                'This shared exposure passport link is invalid or no longer available.',
              ),
            })
            return
          }
          if (status === 429) {
            setState({
              kind: 'rate_limited',
              message: extractErrorMessage(
                failure,
                'Too many verification requests. Please wait a moment and try again.',
              ),
            })
            return
          }
        }
        setState({
          kind: 'error',
          message: 'Unable to load this shared exposure passport right now. Please try again later.',
        })
      })
    return () => {
      controller.abort()
    }
  }, [token])

  const effectiveState: LoadState = !token ? { kind: 'missing_token' } : state

  async function handleDownloadPdf() {
    if (!token) return
    setDownloading(true)
    setDownloadError('')
    try {
      await downloadPublicSharedPassportPdf(token)
    } catch (failure) {
      setDownloadError(extractErrorMessage(failure, 'Unable to download shared passport PDF.'))
    } finally {
      setDownloading(false)
    }
  }

  return (
    <div className="min-h-dvh bg-[var(--bg-page)] text-[var(--text-primary)]">
      <header className="border-b border-[var(--border-subtle)] bg-[var(--bg-surface)]">
        <div className="mx-auto flex max-w-5xl items-center justify-between px-4 py-4 sm:px-8">
          <Link to="/" referrerPolicy="no-referrer" className="flex items-center gap-2 font-bold text-[var(--text-primary)]">
            <ShieldCheck className="text-[var(--accent-primary)]" size={22} aria-hidden="true" />
            <span>ExpoSync</span>
          </Link>
          <div className="flex items-center gap-2.5">
            <ThemeToggle compact />
            <Link to="/verify-certificate" referrerPolicy="no-referrer" className={secondary + ' text-xs'}>
              Verify a certificate
            </Link>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-5xl space-y-6 px-4 py-8 sm:px-8">
        {effectiveState.kind === 'loading' && (
          <div role="status" className={panel + ' p-8 text-center text-sm text-[var(--text-muted)]'}>
            Verifying shared exposure passport…
          </div>
        )}

        {effectiveState.kind === 'missing_token' && (
          <section role="alert" className={panel + ' space-y-3 p-8'}>
            <div className="flex items-center gap-2 text-[var(--status-warning-text)] dark:text-amber-300">
              <ShieldAlert size={20} aria-hidden="true" />
              <h1 className="text-lg font-bold">Valid share token required</h1>
            </div>
            <p className="text-sm text-[var(--text-secondary)]">
              Open a complete ExpoSync shared passport URL containing a valid token query parameter.
            </p>
          </section>
        )}

        {effectiveState.kind === 'not_found' && (
          <section role="status" className={panel + ' space-y-3 p-8'}>
            <div className="flex items-center gap-2 text-[var(--text-primary)]">
              <ShieldAlert size={20} className="text-amber-700" aria-hidden="true" />
              <h1 className="text-lg font-bold">Shared passport unavailable</h1>
            </div>
            <p className="text-sm text-[var(--text-muted)]">{effectiveState.message}</p>
          </section>
        )}

        {effectiveState.kind === 'rate_limited' && (
          <section role="alert" className={panel + ' space-y-3 p-8'}>
            <h1 className="text-lg font-bold text-[var(--status-error-text)]">Rate limit exceeded</h1>
            <p className="text-sm text-[var(--text-muted)]">{effectiveState.message}</p>
          </section>
        )}

        {effectiveState.kind === 'error' && (
          <section role="alert" className={panel + ' space-y-3 p-8'}>
            <h1 className="text-lg font-bold text-[var(--status-error-text)]">Verification service unavailable</h1>
            <p className="text-sm text-[var(--text-muted)]">{effectiveState.message}</p>
          </section>
        )}

        {effectiveState.kind === 'loaded' && (
          <>
            <section className={panel + ' space-y-4 p-6'}>
              <div className="flex flex-wrap items-start justify-between gap-4">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="inline-flex items-center gap-1 rounded-full bg-[#B68B35]/15 px-2.5 py-1 text-xs font-semibold text-[var(--accent-primary)]">
                      <CheckCircle2 size={13} aria-hidden="true" /> Verified Exposure Passport
                    </span>
                    <span className="rounded-full bg-[var(--bg-surface-secondary)] px-2.5 py-1 text-xs font-semibold text-[var(--text-secondary)]">
                      {humanize(effectiveState.data.visibilityScope)}
                    </span>
                    {!effectiveState.data.student.publicNameDisclosed && (
                      <span className="rounded-full bg-[var(--bg-surface-secondary)] px-2.5 py-1 text-xs text-[var(--text-muted)]">
                        Name masked by student
                      </span>
                    )}
                  </div>
                  <h1 className="mt-3 text-2xl font-bold text-[var(--text-primary)]">
                    {effectiveState.data.student.studentDisplayName}
                  </h1>
                  <p className="mt-1 text-sm text-[var(--text-muted)]">
                    {effectiveState.data.student.collegeName}
                    {effectiveState.data.student.departmentName ? ` · ${effectiveState.data.student.departmentName}` : ''}
                  </p>
                </div>

                <div className="flex flex-col items-end gap-2">
                  <button
                    type="button"
                    className={button + ' text-xs'}
                    disabled={downloading}
                    onClick={() => void handleDownloadPdf()}
                  >
                    <Download size={14} aria-hidden="true" />
                    {downloading ? 'Downloading PDF…' : 'Download PDF'}
                  </button>
                  {effectiveState.data.expiresAt && (
                    <p className="text-xs text-[var(--text-muted)]">Expires: {dateTime(effectiveState.data.expiresAt)}</p>
                  )}
                </div>
              </div>

              {downloadError && (
                <p role="alert" className="text-xs text-[var(--status-error-text)]">{downloadError}</p>
              )}

              <dl className="grid gap-4 border-t border-[var(--border-subtle)] pt-4 sm:grid-cols-2 lg:grid-cols-5">
                <div>
                  <dt className="text-xs text-[var(--text-muted)]">Verified exposures</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.totalVerifiedExposures}</dd>
                </div>
                <div>
                  <dt className="text-xs text-[var(--text-muted)]">Industries engaged</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.industriesEngaged}</dd>
                </div>
                <div>
                  <dt className="text-xs text-[var(--text-muted)]">Verified hours</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.totalVerifiedHours}</dd>
                </div>
                <div>
                  <dt className="text-xs text-[var(--text-muted)]">Verified skills</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.verifiedSkillsCount}</dd>
                </div>
                <div>
                  <dt className="text-xs text-[var(--text-muted)]">Valid certificates</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.issuedValidCertificatesCount}</dd>
                </div>
              </dl>
            </section>

            <section className={panel + ' p-6'}>
              <h2 className="text-lg font-semibold text-[var(--text-primary)]">
                Verified Exposures ({effectiveState.data.exposures.length})
              </h2>
              {effectiveState.data.exposures.length === 0 ? (
                <p className="mt-3 text-sm text-[var(--text-muted)]">No verified exposures recorded yet.</p>
              ) : (
                <div className="mt-4 space-y-4">
                  {effectiveState.data.exposures.map((exp, idx) => (
                    <article key={`${exp.opportunityTitle}-${idx}`} className="rounded-xl border border-[var(--border-subtle)] p-4 text-sm">
                      <div className="flex flex-wrap items-start justify-between gap-2">
                        <div>
                          <p className="text-xs font-semibold text-[var(--accent-primary)] uppercase">
                            {exposureTypeLabel(exp.exposureType)}
                          </p>
                          <h3 className="mt-0.5 text-base font-bold text-[var(--text-primary)]">{exp.opportunityTitle}</h3>
                          <p className="text-xs text-[var(--text-muted)]">
                            {exp.industryName} · {exp.sessionTitle}
                          </p>
                        </div>
                        <p className="text-xs text-[var(--text-muted)]">Verified {dateTime(exp.verifiedAt)}</p>
                      </div>

                      <div className="mt-3 flex flex-wrap gap-4 text-xs text-[var(--text-secondary)]">
                        <span>Scheduled: {exp.scheduledDurationMinutes} min</span>
                        {exp.verifiedDurationMinutes !== null && (
                          <span>Verified duration: {exp.verifiedDurationMinutes} min</span>
                        )}
                        {exp.grade !== null && <span>Grade: {exp.grade}</span>}
                        {exp.overallScore !== null && <span>Score: {exp.overallScore}</span>}
                        {exp.overallPercentage !== null && <span>Percentage: {exp.overallPercentage}%</span>}
                      </div>

                      {exp.certificateSerialNumber && (
                        <div className="mt-3 flex flex-wrap items-center gap-3 rounded-lg bg-[var(--bg-surface-secondary)] px-3 py-2 text-xs">
                          <span className="inline-flex items-center gap-1 font-semibold text-[var(--text-primary)]">
                            <Award size={14} aria-hidden="true" />
                            Certificate {exp.certificateSerialNumber} ({exp.certificateStatus ?? 'ISSUED'})
                          </span>
                          <Link
                            to={`/verify-certificate?reference=${encodeURIComponent(exp.certificateSerialNumber)}`}
                            referrerPolicy="no-referrer"
                            className="inline-flex items-center gap-1 font-semibold text-[var(--accent-primary)] hover:underline"
                          >
                            Verify <ExternalLink size={12} aria-hidden="true" />
                          </Link>
                        </div>
                      )}
                    </article>
                  ))}
                </div>
              )}
            </section>

            <section className={panel + ' p-6'}>
              <h2 className="text-lg font-semibold text-[var(--text-primary)]">
                Verified Skills ({effectiveState.data.skills.length})
              </h2>
              {effectiveState.data.skills.length === 0 ? (
                <p className="mt-3 text-sm text-[var(--text-muted)]">No verified skills recorded yet.</p>
              ) : (
                <ul className="mt-3 grid gap-3 sm:grid-cols-2">
                  {effectiveState.data.skills.map((skill, idx) => (
                    <li key={`${skill.skillName}-${idx}`} className="rounded-lg border border-[var(--border-subtle)] p-3 text-sm">
                      <div className="flex items-center justify-between gap-2">
                        <p className="font-semibold text-[var(--text-primary)]">{skill.skillName}</p>
                        {skill.rating !== null && (
                          <span className="rounded bg-[#B68B35]/15 px-2 py-0.5 text-xs font-semibold text-[var(--accent-primary)]">
                            {skill.rating}/5
                          </span>
                        )}
                      </div>
                      <p className="mt-1 text-xs text-[var(--text-muted)]">
                        {skill.industryName} · {exposureTypeLabel(skill.exposureType)}
                      </p>
                    </li>
                  ))}
                </ul>
              )}
            </section>
          </>
        )}
      </main>
    </div>
  )
}
