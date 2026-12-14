import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Camera, CameraOff, CheckCircle2, QrCode, ShieldAlert, XCircle } from 'lucide-react'
import { Status, button, field, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import { submitStudentSessionQr, verifyAttendanceQrToken } from '../../services/attendanceService'
import { validateQrVerificationInput } from '../../types/attendance'
import type { QrAction, QrVerificationErrorCode, QrVerificationResult } from '../../types/attendance'

type BarcodeDetectorLike = {
  detect: (source: HTMLVideoElement) => Promise<{ rawValue?: string }[]>
}

type BarcodeDetectorCtor = new (options?: { formats?: string[] }) => BarcodeDetectorLike

function errorLabel(code: QrVerificationErrorCode): string {
  switch (code) {
    case 'INVALID_TOKEN':
      return 'Invalid QR token'
    case 'EXPIRED_TOKEN':
      return 'Expired QR token'
    case 'REVOKED_TOKEN':
      return 'Revoked QR token'
    case 'DUPLICATE_CHECK_IN':
      return 'Duplicate attendance action'
    case 'WRONG_SESSION':
      return 'Wrong session'
    case 'WINDOW_CLOSED':
      return 'Attendance window closed'
    case 'INELIGIBLE':
      return 'Not eligible for attendance'
    case 'UNAUTHORIZED':
      return 'Unauthorized verification'
    default:
      return 'Verification unavailable'
  }
}

export default function QrVerificationPanel({
  mode = 'industry',
  selectedSessionId = '',
  canVerify,
  apiUnavailable,
  onVerified,
}: {
  mode?: 'industry' | 'student'
  selectedSessionId?: string
  canVerify: boolean
  apiUnavailable: boolean
  onVerified: () => void
}) {
  const [token, setToken] = useState('')
  const [touched, setTouched] = useState(false)
  const [showErrors, setShowErrors] = useState(false)
  const [busyAction, setBusyAction] = useState<QrAction | null>(null)
  const [result, setResult] = useState<QrVerificationResult | null>(null)
  const [validationNotice, setValidationNotice] = useState('')

  const [scannerOpen, setScannerOpen] = useState(false)
  const [cameraMessage, setCameraMessage] = useState('')
  const videoRef = useRef<HTMLVideoElement | null>(null)
  const streamRef = useRef<MediaStream | null>(null)
  const timerRef = useRef<number | null>(null)
  const mountedRef = useRef(true)
  const scanAttemptRef = useRef(0)
  const submitLockRef = useRef(false)

  function releaseCamera() {
    scanAttemptRef.current += 1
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
    mountedRef.current = true
    return () => {
      mountedRef.current = false
      releaseCamera()
    }
  }, [])

  useEffect(() => {
    if (!scannerOpen) {
      releaseCamera()
    }
  }, [scannerOpen])

  async function openCameraScanner() {
    setCameraMessage('')
    if (!window.isSecureContext) {
      setCameraMessage(
        'Camera access requires HTTPS or localhost. Enter or paste the backend QR token manually below.',
      )
      return
    }
    const detectorCtor = (window as unknown as { BarcodeDetector?: BarcodeDetectorCtor }).BarcodeDetector
    if (!navigator.mediaDevices?.getUserMedia || !detectorCtor) {
      setCameraMessage(
        'Native camera BarcodeDetector QR scanning is unavailable in this browser. Paste or type the backend-issued QR token below.',
      )
      return
    }
    const attemptId = ++scanAttemptRef.current
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: 'environment' },
      })
      if (!mountedRef.current || scanAttemptRef.current !== attemptId) {
        stream.getTracks().forEach(track => track.stop())
        return
      }
      streamRef.current = stream
      setScannerOpen(true)
      const detector = new detectorCtor({ formats: ['qr_code'] })
      window.setTimeout(() => {
        if (!mountedRef.current || scanAttemptRef.current !== attemptId) return
        if (videoRef.current) {
          videoRef.current.srcObject = stream
          void videoRef.current.play().catch(() => {})
        }
      }, 0)
      timerRef.current = window.setInterval(() => {
        const video = videoRef.current
        if (!mountedRef.current || !video || video.readyState < 2) return
        void detector.detect(video).then(codes => {
          if (!mountedRef.current || scanAttemptRef.current !== attemptId) return
          const decoded = codes.find(item => item.rawValue)?.rawValue?.trim()
          if (decoded) {
            setToken(decoded)
            setCameraMessage('QR value captured cleanly. Submit check-in or check-out below for backend verification.')
            setScannerOpen(false)
          }
        }).catch(() => {})
      }, 500)
    } catch {
      if (!mountedRef.current) return
      releaseCamera()
      setScannerOpen(false)
      setCameraMessage('Camera permission was denied or no camera device is available. Enter the QR token manually below.')
    }
  }

  const requireSession = mode === 'industry'
  const errors = validateQrVerificationInput(selectedSessionId, token, { requireSession })
  const hasErrors = Object.keys(errors).length > 0
  const verificationDisabled =
    !canVerify
    || apiUnavailable
    || busyAction !== null
    || (requireSession && !selectedSessionId)

  function validateNow() {
    setShowErrors(true)
    setResult(null)
    if (hasErrors) {
      setValidationNotice('Resolve the validation issues below before submitting.')
    } else {
      setValidationNotice(
        apiUnavailable
          ? 'Token format is valid. Attendance submission is currently disabled.'
          : 'Token format is valid and ready for authoritative backend verification.',
      )
    }
  }

  async function submitVerification(action: QrAction, event?: FormEvent) {
    event?.preventDefault()
    setShowErrors(true)
    setValidationNotice('')
    setResult(null)
    if (submitLockRef.current || hasErrors || verificationDisabled) return

    submitLockRef.current = true
    setBusyAction(action)
    try {
      const response = mode === 'student'
        ? await submitStudentSessionQr(token.trim(), action)
        : await verifyAttendanceQrToken(Number(selectedSessionId), token.trim(), action)
      if (!mountedRef.current) return
      setResult(response)
      if (response.verified) {
        setToken('')
        setTouched(false)
        setShowErrors(false)
        onVerified()
      }
    } catch {
      if (!mountedRef.current) return
      setResult({
        verified: false,
        code: 'UNAVAILABLE',
        message: 'Verification request failed. Check connectivity and try again.',
      })
    } finally {
      submitLockRef.current = false
      if (mountedRef.current) {
        setBusyAction(null)
      }
    }
  }

  return (
    <section className={panel + ' space-y-4 p-6'}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h3 className="flex items-center gap-2 text-lg font-semibold">
            <QrCode size={18} className="text-[var(--accent-primary)]" aria-hidden="true" />
            {mode === 'student' ? 'Scan or enter host session QR' : 'Verify participant QR pass'}
          </h3>
          <p className="mt-1 text-sm text-[var(--text-muted)]">
            {mode === 'student'
              ? 'Scan or paste the host industry session QR token to record your check-in or check-out.'
              : 'Scan or enter a student participant QR pass to verify check-in or check-out for the selected session.'}
          </p>
        </div>

        {canVerify && (
          <button
            type="button"
            className={secondary}
            onClick={() => {
              if (scannerOpen) {
                setScannerOpen(false)
              } else {
                void openCameraScanner()
              }
            }}
          >
            {scannerOpen ? <CameraOff size={15} aria-hidden="true" /> : <Camera size={15} aria-hidden="true" />}
            {scannerOpen ? 'Close camera' : 'Scan with camera'}
          </button>
        )}
      </div>

      {!canVerify && (
        <div role="status" className="flex items-start gap-3 rounded-lg border border-amber-500/40 bg-[var(--status-warning-bg)] p-3.5 text-sm text-[var(--status-warning-text)]">
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>Your current role or booking state cannot submit QR attendance verification.</p>
        </div>
      )}

      {cameraMessage && <p role="status" className="text-sm text-[var(--text-secondary)]">{cameraMessage}</p>}

      {scannerOpen && (
        <div className="rounded-lg border border-[var(--border-subtle)] bg-slate-950 p-3 text-white">
          <video ref={videoRef} className="mx-auto max-h-64 w-full max-w-md rounded object-cover" muted playsInline />
          <p className="mt-2 text-center text-xs text-slate-300">
            Camera access requires HTTPS or localhost and stops automatically when closed or navigating away.
          </p>
        </div>
      )}

      <form className="space-y-4" onSubmit={event => void submitVerification('CHECK_IN', event)} noValidate>
        {requireSession && (showErrors || !selectedSessionId) && errors.sessionId && (
          <p role="alert" className="text-xs text-[var(--status-error-text)]">{errors.sessionId}</p>
        )}

        <label className="block text-sm font-medium">
          {mode === 'student' ? 'Session QR token' : 'Participant QR token'}
          <input
            className={field + ' mt-1 font-mono text-xs'}
            name="attendanceToken"
            maxLength={512}
            value={token}
            onChange={event => {
              setToken(event.target.value)
              setValidationNotice('')
              setResult(null)
            }}
            onBlur={() => setTouched(true)}
            disabled={!canVerify || busyAction !== null}
            aria-invalid={Boolean((showErrors || touched) && errors.token)}
            placeholder={
              mode === 'student'
                ? 'Paste or scan host session QR token'
                : 'Paste or scan student participant QR token'
            }
          />
          {(showErrors || touched) && errors.token && (
            <span role="alert" className="mt-1 block text-xs text-[var(--status-error-text)]">{errors.token}</span>
          )}
        </label>

        {validationNotice && (
          <p role="status" className={`text-sm ${hasErrors ? 'text-[var(--status-error-text)]' : 'text-[var(--accent-primary)]'}`}>
            {validationNotice}
          </p>
        )}

        {result && (
          result.verified ? (
            <div role="status" className="flex items-start gap-3 rounded-lg border border-emerald-500/40 bg-[var(--status-success-bg)] p-4 text-sm text-[var(--status-success-text)]">
              <CheckCircle2 size={18} className="mt-0.5 shrink-0 text-emerald-700" aria-hidden="true" />
              <div className="space-y-1">
                <p className="font-semibold">{result.message}</p>
                <p>
                  {result.participantName} · Ref {result.bookingReference} · {dateTime(result.occurredAt)}
                </p>
                <Status value={result.attendanceStatus} />
              </div>
            </div>
          ) : (
            <div role="alert" className="flex items-start gap-3 rounded-lg border border-rose-500/40 bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
              <XCircle size={18} className="mt-0.5 shrink-0 text-[var(--status-error-text)]" aria-hidden="true" />
              <div>
                <p className="font-semibold">{errorLabel(result.code)}</p>
                <p className="mt-0.5">{result.message}</p>
              </div>
            </div>
          )
        )}

        <div className="flex flex-wrap items-center gap-3">
          <button type="submit" className={button} disabled={verificationDisabled}>
            {busyAction === 'CHECK_IN' ? 'Checking in…' : mode === 'student' ? 'Check in' : 'Verify check-in'}
          </button>
          <button
            type="button"
            className={secondary}
            disabled={verificationDisabled}
            onClick={() => void submitVerification('CHECK_OUT')}
          >
            {busyAction === 'CHECK_OUT' ? 'Checking out…' : mode === 'student' ? 'Check out' : 'Verify check-out'}
          </button>
          {canVerify && (
            <button type="button" className={secondary} onClick={validateNow} disabled={busyAction !== null}>
              Validate input
            </button>
          )}
        </div>
      </form>
    </section>
  )
}
