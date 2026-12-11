import assert from 'node:assert/strict'
import { existsSync, readFileSync } from 'node:fs'
import { registerHooks } from 'node:module'
import { dirname, resolve } from 'node:path'
import test from 'node:test'
import { fileURLToPath, pathToFileURL } from 'node:url'
import axios from 'axios'
import { encode } from 'uqr'

registerHooks({
  resolve(specifier, context, nextResolve) {
    if (
      (specifier.startsWith('./') || specifier.startsWith('../'))
      && !specifier.endsWith('.ts')
      && !specifier.endsWith('.tsx')
      && !specifier.endsWith('.js')
      && context.parentURL?.startsWith('file:')
    ) {
      const candidate = resolve(dirname(fileURLToPath(context.parentURL)), `${specifier}.ts`)
      if (existsSync(candidate)) {
        return nextResolve(pathToFileURL(candidate).href, context)
      }
    }
    return nextResolve(specifier, context)
  },
})

const { buildApiQuery } = await import('../src/services/serviceHelpers.ts')
const {
  ATTENDANCE_STATUSES,
  ATTENDANCE_WINDOW_STATUSES,
  formatQrRemainingCountdown,
  isBookingEligibleForAttendance,
  isQrTokenUsable,
  mapQrHttpErrorToResult,
  validateManualCorrectionInput,
  validateQrVerificationInput,
} = await import('../src/types/attendance.ts')
const {
  DEFAULT_COLLEGE_BOOKING_FORM,
  calculateEstimatedTotal,
  validateCollegeBookingForm,
} = await import('../src/types/booking.ts')
const { canInitiateSimulatedPayment } = await import('../src/types/payment.ts')
const {
  DEFAULT_PARTICIPATION_FORM,
  PARTICIPATION_STATUSES,
  validateParticipationRequestForm,
} = await import('../src/types/request.ts')
const { buildQrVector } = await import('../src/utils/qrCode.ts')

test('buildApiQuery encodes present filter params and skips blanks', () => {
  const qs = buildApiQuery({
    search: 'robotics',
    exposureType: 'INDUSTRIAL_VISIT',
    status: '',
    departmentId: undefined,
    page: 0,
    size: 10,
  })
  assert.equal(qs, '?search=robotics&exposureType=INDUSTRIAL_VISIT&page=0&size=10')
  assert.equal(buildApiQuery({ status: '' }), '')
})

test('validateParticipationRequestForm matches backend StudentBookingController bounds', () => {
  const missingErrors = validateParticipationRequestForm(DEFAULT_PARTICIPATION_FORM, {
    requireOpportunity: true,
    requireSession: true,
    requireEligibilityAck: true,
    requireSafetyAck: true,
  })
  assert.ok(missingErrors.opportunityId)
  assert.ok(missingErrors.sessionId)
  assert.ok(missingErrors.reason)
  assert.ok(missingErrors.learningObjectives)
  assert.ok(missingErrors.eligibilityConfirmed)
  assert.ok(missingErrors.safetyAcknowledged)

  const okErrors = validateParticipationRequestForm(
    {
      opportunityId: '5',
      sessionId: '9',
      reason: 'Seeking hands-on industrial automation exposure.',
      learningObjectives: 'Learn ' + 'a'.repeat(1494),
      additionalNotes: 'N'.repeat(1000),
      eligibilityConfirmed: true,
      safetyAcknowledged: true,
    },
    {
      requireOpportunity: true,
      requireSession: true,
      requireEligibilityAck: true,
      requireSafetyAck: true,
    },
  )
  assert.deepEqual(okErrors, {})

  const overMaxErrors = validateParticipationRequestForm(
    {
      opportunityId: '5',
      sessionId: '9',
      reason: 'Seeking hands-on industrial automation exposure.',
      learningObjectives: 'L'.repeat(1501),
      additionalNotes: 'N'.repeat(1001),
      eligibilityConfirmed: true,
      safetyAcknowledged: true,
    },
    {
      requireOpportunity: true,
      requireSession: true,
      requireEligibilityAck: true,
      requireSafetyAck: true,
    },
  )
  assert.ok(overMaxErrors.learningObjectives)
  assert.ok(overMaxErrors.additionalNotes)
})

test('validateCollegeBookingForm enforces remaining session capacity and student count', () => {
  assert.equal(calculateEstimatedTotal(250.5, 3), 751.5)
  const errors = validateCollegeBookingForm(
    {
      ...DEFAULT_COLLEGE_BOOKING_FORM,
      opportunityId: '5',
      sessionId: '9',
      departmentId: '2',
      departmentName: 'Mechanical Engineering',
      participantCount: '12',
      selectedStudentIds: [1, 2],
      reviewConfirmed: true,
    },
    {
      requireOpportunity: true,
      requireSession: true,
      hasDepartmentOptions: true,
      remainingSessionCapacity: 10,
    },
  )
  assert.match(errors.participantCount ?? '', /remaining session capacity \(10\)/)
})

test('PARTICIPATION_STATUSES and canInitiateSimulatedPayment follow backend rules', () => {
  assert.deepEqual(PARTICIPATION_STATUSES, [
    'SUBMITTED',
    'UNDER_REVIEW',
    'NOMINATED',
    'APPROVED',
    'REJECTED',
    'WITHDRAWN',
  ])
  const paidApproved = {
    id: 1,
    bookingReference: 'EXP-1',
    opportunityId: 5,
    opportunityTitle: 'Visit',
    exposureType: 'INDUSTRIAL_VISIT' as const,
    industryId: 3,
    industryName: 'Host',
    collegeId: 1,
    collegeName: 'College',
    sessionId: 9,
    sessionTitle: 'Morning',
    sessionStartAt: '2026-12-20T09:00:00Z',
    sessionEndAt: '2026-12-20T12:00:00Z',
    sessionCapacity: 30,
    sessionBookedCount: 2,
    location: 'Lab',
    departmentId: 1,
    departmentName: 'CSE',
    participantCount: 2,
    participants: [],
    pricingType: 'PAID' as const,
    perParticipantFee: 500,
    totalAmount: 1000,
    currency: 'INR',
    bookingStatus: 'APPROVED' as const,
    paymentStatus: 'PENDING' as const,
    eligibilityCriteria: null,
    safetyNotes: null,
    additionalRequirements: null,
    createdAt: '2026-12-11T09:00:00Z',
    updatedAt: '2026-12-11T09:00:00Z',
  }
  assert.equal(canInitiateSimulatedPayment(paidApproved), true)
  assert.equal(
    canInitiateSimulatedPayment({ ...paidApproved, bookingStatus: 'REQUESTED' }),
    false,
  )
  assert.equal(
    canInitiateSimulatedPayment({ ...paidApproved, pricingType: 'FREE', totalAmount: 0 }),
    false,
  )
})

test('attendance lifecycle enums, eligibility rules, and finalized restrictions match AttendanceService.java', () => {
  assert.deepEqual(ATTENDANCE_STATUSES, [
    'EXPECTED',
    'CHECKED_IN',
    'CHECKED_OUT',
    'VERIFIED',
    'ABSENT',
  ])
  assert.deepEqual(ATTENDANCE_WINDOW_STATUSES, [
    'NOT_OPENED',
    'OPEN',
    'CLOSED',
    'FINALIZED',
  ])

  assert.equal(isBookingEligibleForAttendance('CONFIRMED', 'NOT_REQUIRED', 'FREE').eligible, true)
  assert.equal(isBookingEligibleForAttendance('CONFIRMED', 'SUCCEEDED', 'PAID').eligible, true)
  assert.equal(isBookingEligibleForAttendance('CONFIRMED', 'PENDING', 'PAID').eligible, false)
  assert.equal(isBookingEligibleForAttendance('APPROVED', 'NOT_REQUIRED', 'FREE').eligible, false)
  assert.equal(isBookingEligibleForAttendance('COMPLETED', 'SUCCEEDED', 'PAID', { allowCompletedRead: false }).eligible, false)
  assert.equal(isBookingEligibleForAttendance('COMPLETED', 'SUCCEEDED', 'PAID', { allowCompletedRead: true }).eligible, true)
  assert.equal(isBookingEligibleForAttendance('CONFIRMED', 'NOT_REQUIRED', 'FREE', { sessionState: 'CANCELLED' }).eligible, false)
})

test('QR validation, expiry checks, error mapping, and client-side QR encoding work accurately', () => {
  const now = new Date('2026-12-11T10:00:00Z').getTime()
  const baseToken = {
    token: 'opaque_token_sample_123456',
    qrImageDataUrl: null,
    method: 'SESSION_QR' as const,
    bookingId: null,
    sessionId: 9,
    issuedAt: '2026-12-11T09:58:00Z',
    expiresAt: '2026-12-11T10:03:00Z',
    revoked: false,
    windowStatus: 'OPEN' as const,
  }

  assert.equal(isQrTokenUsable(baseToken, now), true)
  assert.equal(formatQrRemainingCountdown(baseToken.expiresAt, now), '3m 00s remaining')
  assert.equal(isQrTokenUsable({ ...baseToken, revoked: true }, now), false)
  assert.equal(isQrTokenUsable({ ...baseToken, windowStatus: 'CLOSED' }, now), false)
  assert.equal(isQrTokenUsable({ ...baseToken, windowStatus: 'FINALIZED' }, now), false)
  assert.equal(isQrTokenUsable(baseToken, now + 4 * 60_000), false)
  assert.equal(formatQrRemainingCountdown(baseToken.expiresAt, now + 4 * 60_000), 'Expired')

  assert.deepEqual(validateQrVerificationInput('', 'valid_token_1234', { requireSession: false }), {})
  assert.ok(validateQrVerificationInput('', 'valid_token_1234', { requireSession: true }).sessionId)
  assert.ok(validateManualCorrectionInput('ABSENT', 'no').reason)
  assert.deepEqual(validateManualCorrectionInput('VERIFIED', 'Verified exit sign-out register.'), {})

  const qrMatrix = encode(baseToken.token, { ecc: 'M', border: 4 })
  assert.ok(qrMatrix.size >= 29)
  // Verify 4-module quiet zone around all 4 edges per ISO/IEC 18004
  for (let i = 0; i < qrMatrix.size; i += 1) {
    for (let b = 0; b < 4; b += 1) {
      assert.equal(qrMatrix.data[b][i], false)
      assert.equal(qrMatrix.data[qrMatrix.size - 1 - b][i], false)
      assert.equal(qrMatrix.data[i][b], false)
      assert.equal(qrMatrix.data[i][qrMatrix.size - 1 - b], false)
    }
  }
  // Verify top-left, top-right, and bottom-left 7x7 finder patterns
  const finderOrigins: [number, number][] = [
    [4, 4],
    [4, qrMatrix.size - 11],
    [qrMatrix.size - 11, 4],
  ]
  for (const [r0, c0] of finderOrigins) {
    assert.equal(qrMatrix.data[r0][c0], true)
    assert.equal(qrMatrix.data[r0 + 1][c0 + 1], false)
    assert.equal(qrMatrix.data[r0 + 3][c0 + 3], true)
  }

  const vector = buildQrVector(baseToken.token)
  assert.equal(vector.size, qrMatrix.size)
  assert.match(vector.path, /^M\d+ \d+h\d+v1h-\d+z/)
  assert.throws(() => buildQrVector('   '))

  const expiredErr = new axios.AxiosError(
    'Conflict',
    '409',
    undefined,
    undefined,
    { status: 409, statusText: 'Conflict', headers: {}, config: {} as never, data: { message: 'This QR token has expired.' } },
  )
  assert.equal(mapQrHttpErrorToResult(expiredErr).code, 'EXPIRED_TOKEN')

  const forbiddenErr = new axios.AxiosError(
    'Forbidden',
    '403',
    undefined,
    undefined,
    { status: 403, statusText: 'Forbidden', headers: {}, config: {} as never, data: { message: 'Forbidden' } },
  )
  assert.equal(mapQrHttpErrorToResult(forbiddenErr).code, 'UNAUTHORIZED')
})

test('confirmed backend paths exist in bookingService, requestService, paymentService, opportunityService, and attendanceService', () => {
  const servicesDir = resolve(dirname(fileURLToPath(import.meta.url)), '../src/services')
  const bookingSrc = readFileSync(resolve(servicesDir, 'bookingService.ts'), 'utf8')
  const requestSrc = readFileSync(resolve(servicesDir, 'requestService.ts'), 'utf8')
  const opportunitySrc = readFileSync(resolve(servicesDir, 'opportunityService.ts'), 'utf8')
  const paymentSrc = readFileSync(resolve(servicesDir, 'paymentService.ts'), 'utf8')
  const attendanceSrc = readFileSync(resolve(servicesDir, 'attendanceService.ts'), 'utf8')

  assert.match(requestSrc, /\/student\/participation-requests/)
  assert.match(requestSrc, /\/withdraw/)
  assert.match(requestSrc, /\/\$\{portal\}\/participation-requests\/\$\{requestId\}\/decision/)

  assert.match(bookingSrc, /\/student\/participation-requests\/approved/)
  assert.match(bookingSrc, /\/college\/bookings\/\$\{bookingId\}\/submit/)
  assert.match(bookingSrc, /\/college\/bookings\/\$\{bookingId\}\/participants/)
  assert.match(bookingSrc, /\/industry\/bookings\/\$\{bookingId\}\/decision/)
  assert.match(bookingSrc, /\/industry\/bookings\/\$\{bookingId\}\/confirm/)
  assert.match(bookingSrc, /\/industry\/sessions\/\$\{sessionId\}\/bookings/)
  assert.match(bookingSrc, /\/\$\{portal\}\/bookings\/\$\{bookingId\}\/cancel/)

  assert.match(opportunitySrc, /\/industry\/opportunities\/\$\{opportunityId\}\/status/)
  assert.match(opportunitySrc, /\/industry\/opportunities\/\$\{opportunityId\}\/sessions\/\$\{sessionId\}\/status/)

  assert.match(paymentSrc, /\/college\/bookings\/\$\{bookingId\}\/payments\/initiate/)
  assert.match(paymentSrc, /\/college\/payments\/\$\{paymentId\}\/verify/)
  assert.match(paymentSrc, /\/college\/payments\/\$\{paymentId\}\/retry/)

  // 19 V11 attendance endpoints + industry options endpoints
  assert.match(attendanceSrc, /\/student\/attendance\$\{query\}/)
  assert.match(attendanceSrc, /\/student\/attendance\/\$\{participantId\}/)
  assert.match(attendanceSrc, /\/student\/bookings\/\$\{bookingId\}\/attendance\/qr\$\{query\}/)
  assert.match(attendanceSrc, /\/student\/bookings\/\$\{bookingId\}\/attendance\/qr\/refresh\$\{query\}/)
  assert.match(attendanceSrc, /\/student\/attendance\/qr-submit/)
  assert.match(attendanceSrc, /\/college\/attendance\$\{query\}/)
  assert.match(attendanceSrc, /\/college\/bookings\/\$\{bookingId\}\/attendance\$\{query\}/)
  assert.match(attendanceSrc, /\/industry\/sessions\/\$\{sessionId\}\/attendance\/window\/open/)
  assert.match(attendanceSrc, /\/industry\/sessions\/\$\{sessionId\}\/attendance\/window\/close/)
  assert.match(attendanceSrc, /\/industry\/sessions\/\$\{sessionId\}\/attendance\/finalize/)
  assert.match(attendanceSrc, /\/industry\/sessions\/\$\{sessionId\}\/attendance\/qr`/)
  assert.match(attendanceSrc, /\/industry\/sessions\/\$\{sessionId\}\/attendance\/qr\/regenerate/)
  assert.match(attendanceSrc, /\/industry\/sessions\/\$\{sessionId\}\/attendance\/qr\/revoke/)
  assert.match(attendanceSrc, /\/industry\/attendance\/roster\$\{query\}/)
  assert.match(attendanceSrc, /\/industry\/sessions\/\$\{sessionId\}\/attendance\$\{buildApiQuery/)
  assert.match(attendanceSrc, /\/industry\/sessions\/\$\{sessionId\}\/attendance\/verify-qr/)
  assert.match(attendanceSrc, /\/industry\/attendance\/\$\{participantId\}\/manual/)
  assert.match(attendanceSrc, /\/industry\/attendance\/\$\{participantId\}\/correction-decision/)
})
