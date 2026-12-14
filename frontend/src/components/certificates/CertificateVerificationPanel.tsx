import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Award, Camera, CameraOff, CheckCircle2, QrCode, RefreshCw, ShieldAlert, XCircle } from 'lucide-react'
import { Status, button, field, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import { verifyCertificatePublic } from '../../services/certificateService'
import { validateCertificateVerificationInput } from '../../types/certificate'
import type { CertificateVerificationResult } from '../../types/certificate'
import { exposureTypeLabel } from '../../types/opportunity'

type BarcodeDetectorLike = {
  detect: (source: HTMLVideoElement) => Promise<{ rawValue?: string }[]>
}

type BarcodeDetectorCtor = new (options?: { formats?: string[] }) => BarcodeDetectorLike

export default function CertificateVerificationPanel({
  initialReference = '',
  embedded = false,
}: {
  initialReference?: string
  embedded?: boolean
}) {
  const [referenceInput, setReferenceInput] = useState(initialReference)
  const [touched, setTouched] = useState(false)
  const [showErrors, setShowErrors] = useState(false)
  const [busy, setBusy] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')
  const [result, setResult] = useState<CertificateVerificationResult | null>(null)
  const [unavailableReason, setUnavailableReason] = useState('')

  const [scannerOpen, setScannerOpen] = useState(false)
  const [cameraMessage, setCameraMessage] = useState('')
  const videoRef = useRef<HTMLVideoElement | null>(null)
  const streamRef = useRef<MediaStream | null>(null)
  const timerRef = useRef<number | null>(null)
  const autoVerifiedRef = useRef('')
  const verifySeqRef = useRef(0)
  const mountedRef = useRef(true)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  function releaseCamera() {
    if (timerRef.current !== null) {
      window.clearInterval(timerRef.current)
      timerRef.current = null
    }
    if (streamRef.current) {
      streamRef.current.getTracks().forEach(track => track.stop())
      streamRef.current = null
    }
    if (videoRef.current) {
      videoRef.current.srcObject = null
    }
  }

  useEffect(() => {
    return () => {
      releaseCamera()
    }
  }, [])

  useEffect(() => {
    if (!scannerOpen) {
      releaseCamera()
    }
  }, [scannerOpen])

  const inputError = validateCertificateVerificationInput(referenceInput)

  async function runVerification(rawValue: string) {
    const trimmed = rawValue.trim()
    if (!trimmed) return
    const seq = ++verifySeqRef.current
    setBusy(true)
    setErrorMessage('')
    setUnavailableReason('')
    setResult(null)
    try {
      const response = await verifyCertificatePublic(trimmed)
      if (!mountedRef.current || verifySeqRef.current !== seq) return
      if (response.status === 'unavailable') {
        setUnavailableReason(response.reason)
      } else {
        setResult(response.data)
      }
    } catch (failure) {
      if (!mountedRef.current || verifySeqRef.current !== seq) return
      setErrorMessage(
        failure instanceof Error && failure.message
          ? failure.message
          : 'Unable to reach the certificate verification service right now.',
      )
    } finally {
      if (mountedRef.current && verifySeqRef.current === seq) {
        setBusy(false)
      }
    }
  }

  useEffect(() => {
    const seeded = initialReference.trim()
    if (!seeded || validateCertificateVerificationInput(seeded)) return
    if (autoVerifiedRef.current === seeded) return
    autoVerifiedRef.current = seeded
    setReferenceInput(seeded)
    setTouched(true)
    void runVerification(seeded)
  }, [initialReference])

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    if (busy) return
    setShowErrors(true)
    setTouched(true)
    if (inputError) return
    await runVerification(referenceInput)
  }

  async function openCameraScanner() {
    setCameraMessage('')
    const detectorCtor = (window as unknown as { BarcodeDetector?: BarcodeDetectorCtor }).BarcodeDetector
    if (!navigator.mediaDevices?.getUserMedia || !detectorCtor) {
      setCameraMessage(
        'Native camera QR scanning is not available in this browser. Enter the certificate reference or verification token manually below.',
      )
      return
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: 'environment' },
      })
      streamRef.current = stream
      setScannerOpen(true)
      const detector = new detectorCtor({ formats: ['qr_code'] })
      window.setTimeout(() => {
        if (videoRef.current) {
          videoRef.current.srcObject = stream
          void videoRef.current.play().catch(() => {})
        }
      }, 60)
      timerRef.current = window.setInterval(() => {
        const video = videoRef.current
        if (!video || video.readyState < 2) return
        void detector
          .detect(video)
          .then(codes => {
            const detected = codes.find(code => code.rawValue && code.rawValue.trim().length > 0)
            if (!detected?.rawValue) return
            const decoded = detected.rawValue.trim()
            setReferenceInput(decoded)
            setTouched(true)
            setScannerOpen(false)
            setCameraMessage('QR reference captured. Submit to request authoritative backend verification.')
          })
          .catch(() => {})
      }, 450)
    } catch {
      releaseCamera()
      setScannerOpen(false)
      setCameraMessage('Camera permission was denied or no camera is available. Enter the certificate reference manually.')
    }
  }

  return (
    <section className={panel + ' p-6'} aria-labelledby="certificate-verification-heading">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="max-w-2xl">
          <div className="inline-flex items-center gap-2 text-xs font-semibold tracking-wide text-[var(--accent-primary)] uppercase">
            <Award size={15} aria-hidden="true" />
            Certificate Authenticity Check
          </div>
          <h2 id="certificate-verification-heading" className="mt-1 text-lg font-semibold text-[var(--text-primary)]">
            Verify an ExpoSync certificate
          </h2>
          <p className="mt-1 text-sm text-[var(--text-muted)]">
            Enter a certificate public serial number or scan a backend-issued verification QR code. Verification results are confirmed exclusively by the ExpoSync backend.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {!scannerOpen ? (
            <button
              type="button"
              className={secondary + ' inline-flex items-center gap-2'}
              onClick={() => void openCameraScanner()}
            >
              <Camera size={16} aria-hidden="true" />
              Scan certificate QR
            </button>
          ) : (
            <button
              type="button"
              className={secondary + ' inline-flex items-center gap-2'}
              onClick={() => setScannerOpen(false)}
            >
              <CameraOff size={16} aria-hidden="true" />
              Close camera
            </button>
          )}
        </div>
      </div>

      {scannerOpen && (
        <div className="mt-4 space-y-2 rounded-xl border border-[var(--border-subtle)] bg-slate-950 p-4 text-white">
          <div className="flex items-center justify-between text-xs text-slate-300">
            <span>Camera scanner active (reads reference only; backend confirmation still required)</span>
            <QrCode size={15} aria-hidden="true" />
          </div>
          <video
            ref={videoRef}
            muted
            playsInline
            className="mx-auto max-h-64 w-full max-w-md rounded-lg bg-black object-cover"
          />
        </div>
      )}

      {cameraMessage && (
        <p role="status" className="mt-3 text-xs text-[var(--text-muted)]">
          {cameraMessage}
        </p>
      )}

      <form noValidate onSubmit={event => void handleSubmit(event)} className="mt-5 space-y-4">
        <label className="block">
          <span className="mb-1 block text-sm font-medium text-[var(--text-secondary)]">
            Certificate serial number or verification token
          </span>
          <div className="flex flex-col gap-3 sm:flex-row">
            <input
              type="text"
              value={referenceInput}
              onChange={event => setReferenceInput(event.target.value)}
              onBlur={() => setTouched(true)}
              placeholder="e.g. EXP-CERT-2026-000142"
              aria-invalid={(touched || showErrors) && Boolean(inputError)}
              className={field + ' flex-1'}
            />
            <button
              type="submit"
              disabled={busy}
              className={button + ' shrink-0'}
            >
              {busy ? 'Checking certificate…' : 'Verify certificate'}
            </button>
          </div>
          {(touched || showErrors) && inputError && (
            <span className="mt-1 block text-xs font-medium text-[var(--status-error-text)] dark:text-rose-400">{inputError}</span>
          )}
        </label>
      </form>

      {unavailableReason && (
        <div
          role="status"
          className="mt-5 flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]"
        >
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <div className="space-y-1">
            <p className="font-semibold">Backend verification API pending</p>
            <p>{unavailableReason}</p>
            {!embedded && (
              <p className="text-xs text-[var(--status-warning-text)]">
                Public verification lookup has not been enabled by the backend service yet.
              </p>
            )}
          </div>
        </div>
      )}

      {errorMessage && (
        <div role="alert" className="mt-5 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
          <span>{errorMessage}</span>
          <button
            type="button"
            className={secondary + ' inline-flex items-center gap-2 text-xs'}
            onClick={() => void runVerification(referenceInput)}
          >
            <RefreshCw size={14} aria-hidden="true" />
            Retry verification
          </button>
        </div>
      )}

      {result && (
        <div
          role="status"
          className={`mt-5 rounded-xl border p-4 text-sm ${
            result.outcome === 'VALID'
              ? 'border-emerald-500/40 bg-[var(--status-success-bg)] text-[var(--status-success-text)]'
              : result.outcome === 'REVOKED'
                ? 'border-rose-500/40 bg-[var(--status-error-bg)] text-[var(--status-error-text)]'
                : 'border-amber-500/40 bg-[var(--status-warning-bg)] text-[var(--status-warning-text)]'
          }`}
        >
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div className="flex items-start gap-2.5">
              {result.outcome === 'VALID' ? (
                <CheckCircle2 size={18} className="mt-0.5 shrink-0 text-emerald-700" aria-hidden="true" />
              ) : (
                <XCircle size={18} className="mt-0.5 shrink-0 text-[var(--status-error-text)]" aria-hidden="true" />
              )}
              <div>
                <p className="font-semibold">
                  {result.outcome === 'VALID'
                    ? 'Verified authentic ExpoSync certificate'
                    : result.outcome === 'REVOKED'
                      ? 'Certificate revoked'
                      : result.outcome === 'NOT_FOUND'
                        ? 'Certificate not found'
                        : 'Invalid verification reference'}
                </p>
                <p className="mt-1">{result.message}</p>
              </div>
            </div>
            {result.status && (
              <Status
                value={
                  result.status === 'ISSUED' || result.status === 'REISSUED'
                    ? 'VERIFIED'
                    : result.status === 'REVOKED'
                      ? 'REJECTED'
                      : result.status
                }
              />
            )}
          </div>

          {(result.outcome === 'VALID' || result.outcome === 'REVOKED') && (
            <dl className="mt-4 grid gap-3 border-t border-black/10 pt-3 text-xs sm:grid-cols-2 lg:grid-cols-3">
              <div>
                <dt className="opacity-75">Serial number</dt>
                <dd className="mt-0.5 font-mono font-semibold">{result.serialNumber ?? '—'}</dd>
              </div>
              <div>
                <dt className="opacity-75">Certificate title</dt>
                <dd className="mt-0.5 font-semibold">{result.certificateTitle ?? '—'}</dd>
              </div>
              <div>
                <dt className="opacity-75">Issuing organization</dt>
                <dd className="mt-0.5 font-semibold">{result.issuingOrganization ?? '—'}</dd>
              </div>
              <div>
                <dt className="opacity-75">Opportunity</dt>
                <dd className="mt-0.5 font-medium">{result.opportunityTitle ?? '—'}</dd>
              </div>
              <div>
                <dt className="opacity-75">Exposure category</dt>
                <dd className="mt-0.5 font-medium">
                  {result.exposureType ? exposureTypeLabel(result.exposureType) : '—'}
                </dd>
              </div>
              <div>
                <dt className="opacity-75">Issued date</dt>
                <dd className="mt-0.5 font-medium">{result.issuedAt ? dateTime(result.issuedAt) : '—'}</dd>
              </div>
              {result.recipientLabel && (
                <div>
                  <dt className="opacity-75">Recipient</dt>
                  <dd className="mt-0.5 font-medium">{result.recipientLabel}</dd>
                </div>
              )}
              {result.collegeName && (
                <div>
                  <dt className="opacity-75">College</dt>
                  <dd className="mt-0.5 font-medium">{result.collegeName}</dd>
                </div>
              )}
              {result.revokedAt && (
                <div>
                  <dt className="opacity-75">Revoked date</dt>
                  <dd className="mt-0.5 font-medium">{dateTime(result.revokedAt)}</dd>
                </div>
              )}
              {result.revocationReason && (
                <div className="sm:col-span-2">
                  <dt className="opacity-75">Revocation note</dt>
                  <dd className="mt-0.5 font-medium">{result.revocationReason}</dd>
                </div>
              )}
            </dl>
          )}
        </div>
      )}
    </section>
  )
}
