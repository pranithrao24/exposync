import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Camera, CameraOff, CheckCircle2, QrCode, ShieldAlert, XCircle } from 'lucide-react'
import { Status, button, field, panel, secondary } from '../../pages/admin/AdminComponents'
import { dateTime } from '../../pages/admin/adminData'
import { verifyAttendanceQrToken } from '../../services/attendanceService'
import { validateQrVerificationInput } from '../../types/attendance'
import type { QrVerificationErrorCode, QrVerificationResult } from '../../types/attendance'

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
    case 'DUPLICATE_CHECK_IN':
      return 'Duplicate check-in'
    case 'WRONG_SESSION':
      return 'Wrong session'
    case 'UNAUTHORIZED':
      return 'Unauthorized verification'
    default:
      return 'Verification unavailable'
  }
}

export default function QrVerificationPanel({
  selectedSessionId,
  canVerify,
  apiUnavailable,
  onVerified,
}: {
  selectedSessionId: string
  canVerify: boolean
  apiUnavailable: boolean
  onVerified: () => void
}) {
  const [token, setToken] = useState('')
  const [touched, setTouched] = useState(false)
  const [showErrors, setShowErrors] = useState(false)
  const [busyAction, setBusyAction] = useState<'CHECK_IN' | 'CHECK_OUT' | null>(null)
  const [result, setResult] = useState<QrVerificationResult | null>(null)
  const [validationNotice, setValidationNotice] = useState('')

  const [scannerOpen, setScannerOpen] = useState(false)
  const [cameraMessage, setCameraMessage] = useState('')
  const videoRef = useRef<HTMLVideoElement | null>(null)
  const streamRef = useRef<MediaStream | null>(null)
  const timerRef = useRef<number | null>(null)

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

  async function openCameraScanner() {
    setCameraMessage('')
    const detectorCtor = (window as unknown as { BarcodeDetector?: BarcodeDetectorCtor }).BarcodeDetector
    if (!navigator.mediaDevices?.getUserMedia || !detectorCtor) {
      setCameraMessage(
        'Camera QR decoding is not supported natively in this browser without external QR libraries. Enter the QR token manually below.',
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
      }, 0)
      timerRef.current = window.setInterval(() => {
        const video = videoRef.current
        if (!video || video.readyState < 2) return
        void detector.detect(video).then(codes => {
          const decoded = codes.find(item => item.rawValue)?.rawValue?.trim()
          if (decoded) {
            setToken(decoded)
            setCameraMessage('QR value captured. Submit below for authoritative backend verification.')
            setScannerOpen(false)
          }
        }).catch(() => {})
      }, 500)
    } catch {
      releaseCamera()
      setScannerOpen(false)
      setCameraMessage('Camera permission denied or unavailable. Enter the QR token manually below.')
    }
  }

  const errors = validateQrVerificationInput(selectedSessionId, token)
  const hasErrors = Object.keys(errors).length > 0
  const verificationDisabled = !canVerify || apiUnavailable || busyAction !== null || !selectedSessionId

  function validateNow() {
    setShowErrors(true)
    setResult(null)
    if (hasErrors) {
      setValidationNotice('Resolve the validation issues below before verifying.')
    } else {
      setValidationNotice(
        apiUnavailable
          ? 'Session and token format are valid. Backend verification remains disabled until the Attendance Verification API is implemented.'
          : 'Ready to verify against the backend.',
      )
    }
  }

  async function submitVerification(action: 'CHECK_IN' | 'CHECK_OUT', event?: FormEvent) {
    event?.preventDefault()
    setShowErrors(true)
    setValidationNotice('')
    setResult(null)
    if (hasErrors || verificationDisabled) return

    setBusyAction(action)
    try {
      const response = await verifyAttendanceQrToken(Number(selectedSessionId), token.trim(), action)
      setResult(response)
      if (response.verified) {
        setToken('')
        setTouched(false)
        setShowErrors(false)
        onVerified()
      }
    } catch {
      setResult({
        verified: false,
        code: 'UNAVAILABLE',
        message: 'Verification request failed. Check connectivity and try again.',
      })
    } finally {
      setBusyAction(null)
    }
  }

  return (
    <section className={panel + ' space-y-4 p-6'}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h3 className="flex items-center gap-2 text-lg font-semibold">
            <QrCode size={18} className="text-teal-800" aria-hidden="true" />
            QR attendance verification
          </h3>
          <p className="mt-1 text-sm text-slate-600">
            Scan a participant QR pass or enter the backend-issued token to record check-in or check-out.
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
        <div role="status" className="flex items-start gap-3 rounded-lg border border-amber-200 bg-amber-50 p-3.5 text-sm text-amber-950">
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>Your current role cannot verify or modify attendance records.</p>
        </div>
      )}

      {cameraMessage && <p role="status" className="text-sm text-slate-700">{cameraMessage}</p>}

      {scannerOpen && (
        <div className="rounded-lg border border-slate-200 bg-slate-950 p-3 text-white">
          <video ref={videoRef} className="mx-auto max-h-64 w-full max-w-md rounded object-cover" muted playsInline />
          <p className="mt-2 text-center text-xs text-slate-300">
            Camera stream stops automatically when closed or when navigating away. Decoded tokens still require backend verification.
          </p>
        </div>
      )}

      <form className="space-y-4" onSubmit={event => void submitVerification('CHECK_IN', event)} noValidate>
        {(showErrors || !selectedSessionId) && errors.sessionId && (
          <p role="alert" className="text-xs text-rose-800">{errors.sessionId}</p>
        )}

        <label className="block text-sm font-medium">
          QR attendance token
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
            placeholder="Paste or scan backend-issued attendance token"
          />
          {(showErrors || touched) && errors.token && (
            <span role="alert" className="mt-1 block text-xs text-rose-800">{errors.token}</span>
          )}
        </label>

        {validationNotice && (
          <p role="status" className={`text-sm ${hasErrors ? 'text-rose-800' : 'text-teal-800'}`}>
            {validationNotice}
          </p>
        )}

        {result && (
          result.verified ? (
            <div role="status" className="flex items-start gap-3 rounded-lg border border-emerald-200 bg-emerald-50 p-4 text-sm text-emerald-950">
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
            <div role="alert" className="flex items-start gap-3 rounded-lg border border-rose-200 bg-rose-50 p-4 text-sm text-rose-950">
              <XCircle size={18} className="mt-0.5 shrink-0 text-rose-700" aria-hidden="true" />
              <div>
                <p className="font-semibold">{errorLabel(result.code)}</p>
                <p className="mt-0.5">{result.message}</p>
              </div>
            </div>
          )
        )}

        <div className="flex flex-wrap items-center gap-3">
          <button type="submit" className={button} disabled={verificationDisabled}>
            {busyAction === 'CHECK_IN' ? 'Verifying check-in…' : 'Verify check-in'}
          </button>
          <button
            type="button"
            className={secondary}
            disabled={verificationDisabled}
            onClick={() => void submitVerification('CHECK_OUT')}
          >
            {busyAction === 'CHECK_OUT' ? 'Verifying check-out…' : 'Verify check-out'}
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
