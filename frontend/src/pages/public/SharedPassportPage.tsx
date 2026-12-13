import { useEffect, useState } from 'react'
import axios from 'axios'
import { Award, CheckCircle2, Download, ExternalLink, ShieldAlert, ShieldCheck } from 'lucide-react'
import { Link, useSearchParams } from 'react-router'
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
    <div className="min-h-dvh bg-slate-50 text-slate-900">
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-5xl items-center justify-between px-4 py-4 sm:px-8">
          <Link to="/" referrerPolicy="no-referrer" className="flex items-center gap-2 font-bold text-slate-900">
            <ShieldCheck className="text-teal-700" size={22} aria-hidden="true" />
            <span>ExpoSync</span>
          </Link>
          <Link to="/verify-certificate" referrerPolicy="no-referrer" className={secondary + ' text-xs'}>
            Verify a certificate
          </Link>
        </div>
      </header>

      <main className="mx-auto max-w-5xl space-y-6 px-4 py-8 sm:px-8">
        {effectiveState.kind === 'loading' && (
          <div role="status" className={panel + ' p-8 text-center text-sm text-slate-600'}>
            Verifying shared exposure passport…
          </div>
        )}

        {effectiveState.kind === 'missing_token' && (
          <section role="alert" className={panel + ' space-y-3 p-8'}>
            <div className="flex items-center gap-2 text-amber-800">
              <ShieldAlert size={20} aria-hidden="true" />
              <h1 className="text-lg font-bold">Valid share token required</h1>
            </div>
            <p className="text-sm text-slate-600">
              Open a complete ExpoSync shared passport URL containing a valid token query parameter.
            </p>
          </section>
        )}

        {effectiveState.kind === 'not_found' && (
          <section role="status" className={panel + ' space-y-3 p-8'}>
            <div className="flex items-center gap-2 text-slate-800">
              <ShieldAlert size={20} className="text-amber-700" aria-hidden="true" />
              <h1 className="text-lg font-bold">Shared passport unavailable</h1>
            </div>
            <p className="text-sm text-slate-600">{effectiveState.message}</p>
          </section>
        )}

        {effectiveState.kind === 'rate_limited' && (
          <section role="alert" className={panel + ' space-y-3 p-8'}>
            <h1 className="text-lg font-bold text-rose-800">Rate limit exceeded</h1>
            <p className="text-sm text-slate-600">{effectiveState.message}</p>
          </section>
        )}

        {effectiveState.kind === 'error' && (
          <section role="alert" className={panel + ' space-y-3 p-8'}>
            <h1 className="text-lg font-bold text-rose-800">Verification service unavailable</h1>
            <p className="text-sm text-slate-600">{effectiveState.message}</p>
          </section>
        )}

        {effectiveState.kind === 'loaded' && (
          <>
            <section className={panel + ' space-y-4 p-6'}>
              <div className="flex flex-wrap items-start justify-between gap-4">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="inline-flex items-center gap-1 rounded-full bg-teal-50 px-2.5 py-1 text-xs font-semibold text-teal-900">
                      <CheckCircle2 size={13} aria-hidden="true" /> Verified Exposure Passport
                    </span>
                    <span className="rounded-full bg-slate-100 px-2.5 py-1 text-xs font-semibold text-slate-700">
                      {humanize(effectiveState.data.visibilityScope)}
                    </span>
                    {!effectiveState.data.student.publicNameDisclosed && (
                      <span className="rounded-full bg-slate-100 px-2.5 py-1 text-xs text-slate-600">
                        Name masked by student
                      </span>
                    )}
                  </div>
                  <h1 className="mt-3 text-2xl font-bold text-slate-900">
                    {effectiveState.data.student.studentDisplayName}
                  </h1>
                  <p className="mt-1 text-sm text-slate-600">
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
                    <p className="text-xs text-slate-500">Expires: {dateTime(effectiveState.data.expiresAt)}</p>
                  )}
                </div>
              </div>

              {downloadError && (
                <p role="alert" className="text-xs text-rose-700">{downloadError}</p>
              )}

              <dl className="grid gap-4 border-t border-slate-100 pt-4 sm:grid-cols-2 lg:grid-cols-5">
                <div>
                  <dt className="text-xs text-slate-500">Verified exposures</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.totalVerifiedExposures}</dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500">Industries engaged</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.industriesEngaged}</dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500">Verified hours</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.totalVerifiedHours}</dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500">Verified skills</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.verifiedSkillsCount}</dd>
                </div>
                <div>
                  <dt className="text-xs text-slate-500">Valid certificates</dt>
                  <dd className="mt-1 text-xl font-bold">{effectiveState.data.summary.issuedValidCertificatesCount}</dd>
                </div>
              </dl>
            </section>

            <section className={panel + ' p-6'}>
              <h2 className="text-lg font-semibold text-slate-900">
                Verified Exposures ({effectiveState.data.exposures.length})
              </h2>
              {effectiveState.data.exposures.length === 0 ? (
                <p className="mt-3 text-sm text-slate-500">No verified exposures recorded yet.</p>
              ) : (
                <div className="mt-4 space-y-4">
                  {effectiveState.data.exposures.map((exp, idx) => (
                    <article key={`${exp.opportunityTitle}-${idx}`} className="rounded-xl border border-slate-200 p-4 text-sm">
                      <div className="flex flex-wrap items-start justify-between gap-2">
                        <div>
                          <p className="text-xs font-semibold text-teal-800 uppercase">
                            {exposureTypeLabel(exp.exposureType)}
                          </p>
                          <h3 className="mt-0.5 text-base font-bold text-slate-900">{exp.opportunityTitle}</h3>
                          <p className="text-xs text-slate-600">
                            {exp.industryName} · {exp.sessionTitle}
                          </p>
                        </div>
                        <p className="text-xs text-slate-500">Verified {dateTime(exp.verifiedAt)}</p>
                      </div>

                      <div className="mt-3 flex flex-wrap gap-4 text-xs text-slate-700">
                        <span>Scheduled: {exp.scheduledDurationMinutes} min</span>
                        {exp.verifiedDurationMinutes !== null && (
                          <span>Verified duration: {exp.verifiedDurationMinutes} min</span>
                        )}
                        {exp.grade !== null && <span>Grade: {exp.grade}</span>}
                        {exp.overallScore !== null && <span>Score: {exp.overallScore}</span>}
                        {exp.overallPercentage !== null && <span>Percentage: {exp.overallPercentage}%</span>}
                      </div>

                      {exp.certificateSerialNumber && (
                        <div className="mt-3 flex flex-wrap items-center gap-3 rounded-lg bg-slate-50 px-3 py-2 text-xs">
                          <span className="inline-flex items-center gap-1 font-semibold text-slate-800">
                            <Award size={14} aria-hidden="true" />
                            Certificate {exp.certificateSerialNumber} ({exp.certificateStatus ?? 'ISSUED'})
                          </span>
                          <Link
                            to={`/verify-certificate?reference=${encodeURIComponent(exp.certificateSerialNumber)}`}
                            referrerPolicy="no-referrer"
                            className="inline-flex items-center gap-1 font-semibold text-teal-800 hover:underline"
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
              <h2 className="text-lg font-semibold text-slate-900">
                Verified Skills ({effectiveState.data.skills.length})
              </h2>
              {effectiveState.data.skills.length === 0 ? (
                <p className="mt-3 text-sm text-slate-500">No verified skills recorded yet.</p>
              ) : (
                <ul className="mt-3 grid gap-3 sm:grid-cols-2">
                  {effectiveState.data.skills.map((skill, idx) => (
                    <li key={`${skill.skillName}-${idx}`} className="rounded-lg border border-slate-200 p-3 text-sm">
                      <div className="flex items-center justify-between gap-2">
                        <p className="font-semibold text-slate-900">{skill.skillName}</p>
                        {skill.rating !== null && (
                          <span className="rounded bg-teal-50 px-2 py-0.5 text-xs font-semibold text-teal-900">
                            {skill.rating}/5
                          </span>
                        )}
                      </div>
                      <p className="mt-1 text-xs text-slate-600">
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
