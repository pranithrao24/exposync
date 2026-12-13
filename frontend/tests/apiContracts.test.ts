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

const {
  ASSESSMENT_CRITERIA,
  ASSESSMENT_REVIEW_DECISIONS,
  ASSESSMENT_STATUSES,
  canEditAssessmentDraft,
  canPublishAssessment,
  canReviewCollegeAssessment,
  canReviseAssessment,
  canSubmitAssessment,
  validateAssessmentEvaluationInputs,
  validateCollegeReviewInput,
} = await import('../src/types/assessment.ts')
const {
  CERTIFICATE_ELIGIBILITY_STATUSES,
  CERTIFICATE_SOURCES,
  CERTIFICATE_STATUSES,
  canDownloadCertificatePdf,
  canIssueOrRevokeCertificates,
  isRecipientEligibleForCertificate,
  validateCertificateVerificationInput,
  validateRevocationReason,
} = await import('../src/types/certificate.ts')
const { validatePassportDateRange, validatePassportShareInput } = await import('../src/types/passport.ts')
const {
  CONVERSATION_CONTEXT_TYPES,
  canAccessMessagingPortal,
  canStudentMessageContext,
  validateMessageBody,
  validateNewConversationForm,
} = await import('../src/types/message.ts')
const {
  NOTIFICATION_TYPES,
  resolveSafeNotificationRoute,
} = await import('../src/types/notification.ts')
const {
  REVIEW_MODERATION_STATUSES,
  canIndustryRespondOrReport,
  canModerateReviews,
  isReviewEditableByStudent,
  validateModerationReason,
  validateReportReason,
  validateReviewForm,
  validateReviewResponse,
} = await import('../src/types/review.ts')
const {
  ADMIN_SUBSCRIPTION_ACTIONS,
  BILLING_INTERVALS,
  DEFAULT_PLAN_FORM,
  PLAN_AUDIENCES,
  SUBSCRIPTION_CHANGE_ACTIONS,
  SUBSCRIPTION_STATUSES,
  canAccessOrganizationSubscription,
  canInitiateSubscriptionPayment,
  canManageOrganizationSubscription,
  canManagePlatformSubscriptions,
  canRetrySubscriptionPayment,
  formatSubscriptionQuota,
  toSubscriptionRazorpayRecord,
  validatePlanForm,
} = await import('../src/types/subscription.ts')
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
const {
  buildRazorpayCheckoutOptions,
  canInitiateSimulatedPayment,
  canResumeInitiatedCheckout,
  canRetryPayment,
  mapRazorpayCallbackToVerifyInput,
  validateOrderForTestCheckout,
} = await import('../src/types/payment.ts')
const {
  isCheckoutOpen,
  loadRazorpayCheckoutScript,
  openRazorpayTestCheckout,
  resetCheckoutLock,
} = await import('../src/utils/razorpayCheckout.ts')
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

test('Razorpay Test Checkout validation, options, callback mapping, resume, and retry rules align with backend', () => {
  const sampleInitiated = {
    id: 71,
    paymentReference: 'PAY-1001',
    bookingId: 41,
    bookingReference: 'EXP-41',
    opportunityTitle: 'Robotics Lab Exposure',
    industryName: 'Host Robotics',
    participantCount: 4,
    perParticipantFee: 500,
    totalAmount: 2000,
    amountMinor: 200000,
    currency: 'inr',
    bookingStatus: 'APPROVED' as const,
    paymentStatus: 'INITIATED' as const,
    providerKeyId: 'rzp_test_syntheticKey123',
    providerOrderId: 'order_synthetic_71',
    transactionReference: null,
    attemptNumber: 1,
    failureReason: null,
    initiatedByName: 'College Admin',
    createdAt: '2026-12-11T10:00:00Z',
    settledAt: null,
  }

  assert.equal(validateOrderForTestCheckout(sampleInitiated), null)
  assert.match(
    validateOrderForTestCheckout({ ...sampleInitiated, providerKeyId: 'rzp_live_forbidden' }) ?? '',
    /Test Mode/i,
  )
  assert.match(
    validateOrderForTestCheckout({ ...sampleInitiated, providerOrderId: 'PENDING-PAY-1001' }) ?? '',
    /order ID/i,
  )
  assert.match(
    validateOrderForTestCheckout({ ...sampleInitiated, paymentStatus: 'SUCCEEDED' }) ?? '',
    /INITIATED/i,
  )

  const options = buildRazorpayCheckoutOptions(sampleInitiated, {
    onSuccess: () => {},
    onDismiss: () => {},
  })
  assert.equal(options.key, 'rzp_test_syntheticKey123')
  assert.equal(options.amount, 200000)
  assert.equal(options.currency, 'INR')
  assert.equal(options.order_id, 'order_synthetic_71')
  assert.equal(options.notes?.bookingReference, 'EXP-41')

  assert.deepEqual(
    mapRazorpayCallbackToVerifyInput({
      razorpay_order_id: 'order_synthetic_71',
      razorpay_payment_id: 'pay_synthetic_71',
      razorpay_signature: 'sig_synthetic_abc',
    }),
    {
      providerOrderId: 'order_synthetic_71',
      providerPaymentId: 'pay_synthetic_71',
      providerSignature: 'sig_synthetic_abc',
    },
  )
  assert.equal(
    mapRazorpayCallbackToVerifyInput({
      razorpay_order_id: 'order_synthetic_71',
      razorpay_payment_id: ' ',
      razorpay_signature: 'sig_synthetic_abc',
    }),
    null,
  )

  assert.equal(canResumeInitiatedCheckout(sampleInitiated, 'APPROVED', true), true)
  assert.equal(canResumeInitiatedCheckout(sampleInitiated, 'APPROVED', false), false)
  assert.equal(canResumeInitiatedCheckout(sampleInitiated, 'CANCELLED', true), false)

  const sampleFailed = { ...sampleInitiated, paymentStatus: 'FAILED' as const }
  assert.equal(canRetryPayment(sampleFailed, true), true)
  assert.equal(canRetryPayment(sampleFailed, false), false)
  assert.equal(canRetryPayment({ ...sampleFailed, reconciliationRequired: true }, true), false)
  assert.equal(canRetryPayment({ ...sampleFailed, bookingStatus: 'CONFIRMED' }, true), false)
})

test('Razorpay script loader handles failures and checkout prevents simultaneous instances across dismiss/success', async () => {
  const prevWindow = globalThis.window
  const prevDocument = globalThis.document
  resetCheckoutLock()

  try {
    const scriptListeners: Record<string, (() => void)[]> = {}
    const fakeScript = {
      src: '',
      async: false,
      parentNode: { removeChild: () => {} },
      addEventListener(event: string, fn: () => void) {
        scriptListeners[event] = scriptListeners[event] ?? []
        scriptListeners[event].push(fn)
      },
      removeEventListener(event: string, fn: () => void) {
        scriptListeners[event] = (scriptListeners[event] ?? []).filter(item => item !== fn)
      },
    }
    const fakeScripts: { src: string }[] = []

    const fakeWindow: Record<string, unknown> = {
      setTimeout: globalThis.setTimeout,
      clearTimeout: globalThis.clearTimeout,
    }
    Object.assign(globalThis, {
      window: fakeWindow,
      document: {
        scripts: fakeScripts,
        head: {
          appendChild(node: { src: string }) {
            fakeScripts.push(node)
          },
        },
        createElement() {
          return fakeScript
        },
      },
    })

    // 1. Script failure clears promise cleanly
    const failedLoad = loadRazorpayCheckoutScript(500)
    assert.equal(fakeScripts.length, 1)
    scriptListeners.error?.forEach(fn => fn())
    await assert.rejects(failedLoad, /Could not load official Razorpay Checkout script/)

    // 2. Subsequent load sets mock window.Razorpay and prevents simultaneous modal instances
    let lastOptions: { handler: (p: unknown) => void; modal?: { ondismiss?: () => void } } | null = null
    fakeWindow.Razorpay = class MockRazorpay {
      constructor(opts: { handler: (p: unknown) => void; modal?: { ondismiss?: () => void } }) {
        lastOptions = opts
      }
      on() {}
      open() {}
    }

    const orderRecord = {
      id: 72,
      paymentReference: 'PAY-1002',
      bookingId: 42,
      bookingReference: 'EXP-42',
      opportunityTitle: 'AI-Free Automation Tour',
      industryName: 'Plant',
      participantCount: 2,
      perParticipantFee: 250,
      totalAmount: 500,
      amountMinor: 50000,
      currency: 'INR',
      bookingStatus: 'APPROVED' as const,
      paymentStatus: 'INITIATED' as const,
      providerKeyId: 'rzp_test_syntheticKey123',
      providerOrderId: 'order_synthetic_72',
      transactionReference: null,
      failureReason: null,
      initiatedByName: 'Admin',
      createdAt: '2026-12-11T10:00:00Z',
      settledAt: null,
    }

    let dismissedCount = 0
    await openRazorpayTestCheckout(orderRecord, {
      onSuccess: () => {},
      onFailed: () => {},
      onDismiss: () => {
        dismissedCount += 1
      },
    })
    assert.equal(isCheckoutOpen(), true)
    await assert.rejects(
      openRazorpayTestCheckout(orderRecord, {
        onSuccess: () => {},
        onFailed: () => {},
        onDismiss: () => {},
      }),
      /already active/i,
    )
    lastOptions?.modal?.ondismiss?.()
    assert.equal(dismissedCount, 1)
    assert.equal(isCheckoutOpen(), false)
  } finally {
    resetCheckoutLock()
    Object.assign(globalThis, { window: prevWindow, document: prevDocument })
  }
})

test('assessment lifecycle transitions, role publication gates, rubric/skill validation, and college review align with V12', () => {
  assert.deepEqual(ASSESSMENT_STATUSES, [
    'DRAFT',
    'SUBMITTED',
    'COLLEGE_REVIEW',
    'APPROVED',
    'RETURNED',
    'REJECTED',
    'PUBLISHED',
  ])
  assert.equal(ASSESSMENT_CRITERIA.length, 6)
  assert.deepEqual(ASSESSMENT_REVIEW_DECISIONS, ['APPROVED', 'RETURNED', 'REJECTED'])

  assert.equal(canEditAssessmentDraft('DRAFT'), true)
  assert.equal(canEditAssessmentDraft('SUBMITTED'), false)
  assert.equal(canEditAssessmentDraft('PUBLISHED'), false)
  assert.equal(canSubmitAssessment('DRAFT'), true)
  assert.equal(canSubmitAssessment('APPROVED'), false)
  assert.equal(canReviseAssessment('RETURNED'), true)
  assert.equal(canReviseAssessment('REJECTED'), false)
  assert.equal(canReviewCollegeAssessment('SUBMITTED'), true)
  assert.equal(canReviewCollegeAssessment('COLLEGE_REVIEW'), true)
  assert.equal(canReviewCollegeAssessment('DRAFT'), false)

  // Publication requires INDUSTRY_ADMIN (hasPublishRole), APPROVED status, and FINALIZED attendance
  assert.equal(canPublishAssessment('APPROVED', 'FINALIZED', true), true)
  assert.equal(canPublishAssessment('APPROVED', 'OPEN', true), false)
  assert.equal(canPublishAssessment('SUBMITTED', 'FINALIZED', true), false)
  assert.equal(canPublishAssessment('APPROVED', 'FINALIZED', false), false)

  const partialDraftErrors = validateAssessmentEvaluationInputs(
    {
      criterionScores: [{ criterionCode: 'TECHNICAL_UNDERSTANDING', score: 4 }],
      skillRatings: [],
      mentorFeedback: null,
      improvementRecommendations: null,
      internalNotes: null,
    },
    { strictForSubmit: false },
  )
  assert.deepEqual(partialDraftErrors, {})

  const shortDraftFeedbackErrors = validateAssessmentEvaluationInputs(
    {
      criterionScores: [],
      skillRatings: [],
      mentorFeedback: 'ok',
      improvementRecommendations: null,
      internalNotes: null,
    },
    { strictForSubmit: false },
  )
  assert.ok(shortDraftFeedbackErrors.mentorFeedback)

  const submitErrors = validateAssessmentEvaluationInputs(
    {
      criterionScores: [{ criterionCode: 'TECHNICAL_UNDERSTANDING', score: 6 }],
      skillRatings: [],
      mentorFeedback: 'Short',
      improvementRecommendations: null,
      internalNotes: null,
    },
    { strictForSubmit: true },
  )
  assert.ok(submitErrors.criteria)
  assert.ok(submitErrors.skills)
  assert.ok(submitErrors.mentorFeedback)

  const validSubmitErrors = validateAssessmentEvaluationInputs(
    {
      criterionScores: ASSESSMENT_CRITERIA.map(c => ({ criterionCode: c.code, score: 5 })),
      skillRatings: [{ skillName: 'PLC Troubleshooting', rating: 5 }],
      mentorFeedback: 'Demonstrated safe equipment setup and clear technical understanding.',
      improvementRecommendations: 'Document calibration tolerances.',
      internalNotes: 'Recommended for advanced batch.',
    },
    { strictForSubmit: true },
  )
  assert.deepEqual(validSubmitErrors, {})

  assert.ok(validateCollegeReviewInput('APPROVED', 'ok').rationale)
  assert.deepEqual(validateCollegeReviewInput('RETURNED', 'Add clearer safety feedback.'), {})
})

test('confirmed backend paths exist in bookingService, requestService, paymentService, opportunityService, attendanceService, and assessmentService', () => {
  const servicesDir = resolve(dirname(fileURLToPath(import.meta.url)), '../src/services')
  const bookingSrc = readFileSync(resolve(servicesDir, 'bookingService.ts'), 'utf8')
  const requestSrc = readFileSync(resolve(servicesDir, 'requestService.ts'), 'utf8')
  const opportunitySrc = readFileSync(resolve(servicesDir, 'opportunityService.ts'), 'utf8')
  const paymentSrc = readFileSync(resolve(servicesDir, 'paymentService.ts'), 'utf8')
  const attendanceSrc = readFileSync(resolve(servicesDir, 'attendanceService.ts'), 'utf8')
  const assessmentSrc = readFileSync(resolve(servicesDir, 'assessmentService.ts'), 'utf8')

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
  assert.match(paymentSrc, /\/college\/payments\/\$\{paymentId\}\/fail/)
  assert.match(paymentSrc, /\/college\/payments\/\$\{paymentId\}\/retry/)
  assert.match(paymentSrc, /\/\$\{portal\}\/payments\/\$\{paymentId\}/)
  assert.match(paymentSrc, /\/\$\{portal\}\/bookings\/\$\{bookingId\}\/payment/)
  assert.doesNotMatch(paymentSrc, /\/payments\/webhooks\/razorpay/)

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

  // 21 V12 assessment endpoints (Industry 13 + College 5 + Student 3)
  assert.match(assessmentSrc, /\/student\/assessments\$\{query\}/)
  assert.match(assessmentSrc, /\/student\/assessments\/\$\{assessmentId\}/)
  assert.match(assessmentSrc, /\/student\/skills/)
  assert.match(assessmentSrc, /\/industry\/assessments\/candidates\$\{query\}/)
  assert.match(assessmentSrc, /\/industry\/sessions\/\$\{filters\.sessionId\.trim\(\)\}\/assessments\/candidates/)
  assert.match(assessmentSrc, /\/industry\/sessions\/\$\{sessionId\}\/mentors/)
  assert.match(assessmentSrc, /\/industry\/sessions\/\$\{sessionId\}\/mentors\/\$\{mentorUserId\}/)
  assert.match(assessmentSrc, /\/industry\/assessments\$\{query\}/)
  assert.match(assessmentSrc, /\/industry\/assessments\/\$\{assessmentId\}/)
  assert.match(assessmentSrc, /\/industry\/sessions\/\$\{sessionId\}\/assessments\/summary/)
  assert.match(assessmentSrc, /'\/industry\/assessments'/)
  assert.match(assessmentSrc, /\/industry\/assessments\/\$\{assessmentId\}\/submit/)
  assert.match(assessmentSrc, /\/industry\/assessments\/\$\{assessmentId\}\/revise/)
  assert.match(assessmentSrc, /\/industry\/assessments\/\$\{assessmentId\}\/publish/)
  assert.match(assessmentSrc, /\/college\/assessments\$\{query\}/)
  assert.match(assessmentSrc, /\/college\/assessments\/\$\{assessmentId\}/)
  assert.match(assessmentSrc, /\/college\/bookings\/\$\{bookingId\}\/assessments\$\{query\}/)
  assert.match(assessmentSrc, /\/college\/sessions\/\$\{sessionId\}\/assessments\/summary/)
  assert.match(assessmentSrc, /\/college\/assessments\/\$\{assessmentId\}\/review/)

  const certificateSrc = readFileSync(resolve(servicesDir, 'certificateService.ts'), 'utf8')
  const passportSrc = readFileSync(resolve(servicesDir, 'passportService.ts'), 'utf8')

  // 16 V13 certificate endpoints (Industry 8 + Student 4 + College 3 + Public 1)
  assert.match(certificateSrc, /\/industry\/certificates\/eligibility\$\{query\}/)
  assert.match(certificateSrc, /\/industry\/certificates\$\{query\}/)
  assert.match(certificateSrc, /\/industry\/certificates\/summary\$\{query\}/)
  assert.match(certificateSrc, /'\/industry\/certificates'/)
  assert.match(certificateSrc, /\/industry\/certificates\/\$\{certificateId\}\/reissue/)
  assert.match(certificateSrc, /\/industry\/certificates\/\$\{certificateId\}\/revoke/)
  assert.match(certificateSrc, /\/student\/certificates\$\{query\}/)
  assert.match(certificateSrc, /'\/student\/certificates\/eligibility'/)
  assert.match(certificateSrc, /\/college\/certificates\$\{query\}/)
  assert.match(certificateSrc, /\/\$\{portal\}\/certificates\/\$\{certificateId\}`/)
  assert.match(certificateSrc, /\/\$\{portal\}\/certificates\/\$\{certificateId\}\/download`/)
  assert.match(certificateSrc, /\/public\/certificates\/verify\$\{query\}/)

  // 5 V13 passport and college credential endpoints
  assert.match(passportSrc, /\/student\/passport\$\{query\}/)
  assert.match(passportSrc, /\/student\/passport\/exposures\$\{query\}/)
  assert.match(passportSrc, /'\/student\/passport\/preferences'/)
  assert.match(passportSrc, /\/college\/credentials\/exposures\$\{query\}/)
  assert.match(passportSrc, /'\/college\/credentials\/summary'/)

  const messageSrc = readFileSync(resolve(servicesDir, 'messageService.ts'), 'utf8')
  const notificationSrc = readFileSync(resolve(servicesDir, 'notificationService.ts'), 'utf8')
  const reviewSrc = readFileSync(resolve(servicesDir, 'reviewService.ts'), 'utf8')

  // 16 V14 messaging endpoints (Student 4 + College 4 + Industry 4 + Shared 4)
  assert.match(messageSrc, /\/\$\{portal\}\/messages\/conversations\$\{query\}/)
  assert.match(messageSrc, /\/\$\{portal\}\/messages\/recipients`/)
  assert.match(messageSrc, /\/\$\{portal\}\/messages\/unread-count`/)
  assert.match(messageSrc, /\/\$\{portal\}\/messages\/conversations`/)
  assert.match(messageSrc, /\/messages\/conversations\/\$\{conversationId\}`/)
  assert.match(messageSrc, /\/messages\/conversations\/\$\{conversationId\}\/messages\$\{query\}/)
  assert.match(messageSrc, /\/messages\/conversations\/\$\{conversationId\}\/messages`/)
  assert.match(messageSrc, /\/messages\/conversations\/\$\{conversationId\}\/read`/)

  // 4 V14 notification endpoints
  assert.match(notificationSrc, /'\/notifications\/summary'/)
  assert.match(notificationSrc, /\/notifications\$\{query\}/)
  assert.match(notificationSrc, /\/notifications\/\$\{notificationId\}\/read`/)
  assert.match(notificationSrc, /'\/notifications\/read-all'/)

  const subscriptionSrc = readFileSync(resolve(servicesDir, 'subscriptionService.ts'), 'utf8')
  // 28 V15 subscription endpoints (Admin 8 + College 10 + Industry 10)
  assert.match(subscriptionSrc, /\/admin\/subscription-plans\$\{query\}/)
  assert.match(subscriptionSrc, /'\/admin\/subscription-plans'/)
  assert.match(subscriptionSrc, /\/admin\/subscription-plans\/\$\{planId\}`/)
  assert.match(subscriptionSrc, /\/admin\/subscription-plans\/\$\{planId\}\/status`/)
  assert.match(subscriptionSrc, /\/admin\/subscriptions\$\{query\}/)
  assert.match(subscriptionSrc, /'\/admin\/subscriptions\/summary'/)
  assert.match(subscriptionSrc, /\/admin\/subscriptions\/\$\{subscriptionId\}`/)
  assert.match(subscriptionSrc, /\/admin\/subscriptions\/\$\{subscriptionId\}\/action`/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription\/plans`/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription`/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription\/entitlements`/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription\/change`/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription\/cancel`/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription\/payments\$\{query\}/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription\/\$\{subscriptionId\}\/payments\/initiate`/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription\/payments\/\$\{paymentId\}\/verify`/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription\/payments\/\$\{paymentId\}\/fail`/)
  assert.match(subscriptionSrc, /\/\$\{portal\}\/subscription\/payments\/\$\{paymentId\}\/retry`/)

  // 12 V14 review and discovery endpoints
  assert.match(reviewSrc, /'\/student\/reviews\/eligible'/)
  assert.match(reviewSrc, /\/\$\{roleMode\}\/reviews\$\{query\}/)
  assert.match(reviewSrc, /'\/student\/reviews'/)
  assert.match(reviewSrc, /\/student\/reviews\/\$\{reviewId\}`/)
  assert.match(reviewSrc, /\/industry\/reviews\/\$\{reviewId\}\/response`/)
  assert.match(reviewSrc, /\/industry\/reviews\/\$\{reviewId\}\/report`/)
  assert.match(reviewSrc, /\/admin\/reviews\/\$\{reviewId\}\/moderate`/)
  assert.match(reviewSrc, /\/opportunities\/\$\{opportunityId\}\/reviews\$\{query\}/)
  assert.match(reviewSrc, /\/industries\/\$\{industryId\}\/rating-summary`/)
})

test('certificate eligibility, role permissions, verification validation, and passport date checks match V13', () => {
  assert.deepEqual([...CERTIFICATE_STATUSES], ['ISSUED', 'REISSUED', 'REVOKED', 'EXPIRED'])
  assert.deepEqual([...CERTIFICATE_SOURCES], ['GENERATED'])
  assert.deepEqual([...CERTIFICATE_ELIGIBILITY_STATUSES], ['ELIGIBLE', 'INELIGIBLE', 'ISSUED'])

  assert.equal(canIssueOrRevokeCertificates(['INDUSTRY_ADMIN']), true)
  assert.equal(canIssueOrRevokeCertificates(['INDUSTRY_SUPERVISOR']), false)
  assert.equal(canIssueOrRevokeCertificates(['INDUSTRY_MENTOR']), false)
  assert.equal(canIssueOrRevokeCertificates(['COLLEGE_ADMIN']), false)
  assert.equal(canIssueOrRevokeCertificates(['STUDENT']), false)

  assert.equal(
    isRecipientEligibleForCertificate({
      attendanceVerified: true,
      attendanceFinalized: true,
      paymentSettled: true,
      assessmentPublished: true,
      collegeApproved: true,
      eligibilityStatus: 'ELIGIBLE',
    }),
    true,
  )
  assert.equal(
    isRecipientEligibleForCertificate({
      attendanceVerified: true,
      attendanceFinalized: false,
      paymentSettled: true,
      assessmentPublished: true,
      collegeApproved: true,
      eligibilityStatus: 'INELIGIBLE',
    }),
    false,
  )
  assert.equal(
    isRecipientEligibleForCertificate({
      attendanceVerified: true,
      attendanceFinalized: true,
      paymentSettled: false,
      assessmentPublished: true,
      collegeApproved: true,
      eligibilityStatus: 'ELIGIBLE',
    }),
    false,
  )

  assert.equal(canDownloadCertificatePdf({ downloadAvailable: true }), true)
  assert.equal(canDownloadCertificatePdf({ downloadAvailable: false }), false)
  assert.ok(validateRevocationReason('bad'))
  assert.equal(validateRevocationReason('Issued against wrong participant record.'), null)
  assert.ok(validateCertificateVerificationInput('ab'))
  assert.equal(validateCertificateVerificationInput('EXP-CERT-2026-1234ABCD'), null)
  assert.ok(validatePassportDateRange('2026-12-15', '2026-12-01'))
  assert.equal(validatePassportDateRange('2026-12-01', '2026-12-15'), null)
})

test('messaging, notification, and review contracts enforce role scoping, safe navigation, and validation per V14', () => {
  assert.deepEqual([...CONVERSATION_CONTEXT_TYPES], ['BOOKING', 'PARTICIPATION_REQUEST', 'OPPORTUNITY'])
  assert.equal(canAccessMessagingPortal(['STUDENT']), true)
  assert.equal(canAccessMessagingPortal(['COLLEGE_ADMIN']), true)
  assert.equal(canAccessMessagingPortal(['INDUSTRY_ADMIN']), true)
  assert.equal(canAccessMessagingPortal(['PLATFORM_ADMIN']), false)

  assert.equal(canStudentMessageContext('BOOKING'), true)
  assert.equal(canStudentMessageContext('PARTICIPATION_REQUEST'), true)
  assert.equal(canStudentMessageContext('OPPORTUNITY'), false)

  assert.ok(validateMessageBody('   '))
  assert.equal(validateMessageBody('Confirming arrival at 09:00 AM.'), null)
  assert.ok(
    validateNewConversationForm({
      recipientUserId: '',
      contextType: 'BOOKING',
      contextId: '',
      subject: 'Hi',
      initialMessage: '',
    }).recipientUserId,
  )
  assert.deepEqual(
    validateNewConversationForm({
      recipientUserId: '22',
      contextType: 'BOOKING',
      contextId: '12',
      subject: 'Schedule query',
      initialMessage: 'Confirming morning arrival roster.',
    }),
    {},
  )

  assert.ok(NOTIFICATION_TYPES.includes('REVIEW_MODERATION'))
  assert.equal(resolveSafeNotificationRoute('/portals/student/bookings', 'student'), '/portals/student/bookings')
  assert.equal(resolveSafeNotificationRoute('/portals/industry/bookings', 'student'), null)
  assert.equal(resolveSafeNotificationRoute('https://evil.example/phish', 'student'), null)
  assert.equal(resolveSafeNotificationRoute('//evil.example/phish', 'college'), null)

  assert.deepEqual([...REVIEW_MODERATION_STATUSES], ['PUBLISHED', 'REPORTED', 'HIDDEN', 'REMOVED'])
  assert.equal(isReviewEditableByStudent({ editableByStudent: true, moderationStatus: 'PUBLISHED' }), true)
  assert.equal(isReviewEditableByStudent({ editableByStudent: true, moderationStatus: 'REPORTED' }), true)
  assert.equal(isReviewEditableByStudent({ editableByStudent: true, moderationStatus: 'HIDDEN' }), false)
  assert.equal(isReviewEditableByStudent({ editableByStudent: true, moderationStatus: 'REMOVED' }), false)

  assert.equal(canIndustryRespondOrReport(['INDUSTRY_ADMIN']), true)
  assert.equal(canIndustryRespondOrReport(['INDUSTRY_SUPERVISOR']), true)
  assert.equal(canIndustryRespondOrReport(['INDUSTRY_MENTOR']), false)
  assert.equal(canModerateReviews(['PLATFORM_ADMIN']), true)
  assert.equal(canModerateReviews(['INDUSTRY_ADMIN']), false)

  assert.ok(validateReviewForm({ bookingId: '', bookingParticipantId: '', rating: '6', comment: 'short' }).comment)
  assert.deepEqual(
    validateReviewForm({
      bookingId: '14',
      bookingParticipantId: '55',
      rating: '5',
      comment: 'Well-organized workshop with clear safety supervision.',
    }),
    {},
  )
  assert.ok(validateReviewResponse('ok'))
  assert.equal(validateReviewResponse('Thank you for attending our workshop.'), null)
  assert.ok(validateReportReason('bad'))
  assert.equal(validateReportReason('Contains unrelated promotional links.'), null)
  assert.ok(validateModerationReason('no'))
  assert.equal(validateModerationReason('Verified violation of review guidelines.'), null)
})

test('subscription contracts enforce V15 roles, plan validation, quotas, and Razorpay checkout mapping', () => {
  assert.deepEqual([...SUBSCRIPTION_STATUSES], ['ACTIVE', 'TRIAL', 'PENDING_PAYMENT', 'EXPIRED', 'CANCELLED'])
  assert.deepEqual([...PLAN_AUDIENCES], ['COLLEGE', 'INDUSTRY', 'BOTH'])
  assert.deepEqual([...BILLING_INTERVALS], ['FREE_TIER', 'MONTHLY', 'YEARLY', 'ONGOING'])
  assert.deepEqual([...SUBSCRIPTION_CHANGE_ACTIONS], ['ACTIVATE', 'RENEW', 'UPGRADE'])
  assert.deepEqual([...ADMIN_SUBSCRIPTION_ACTIONS], ['ACTIVATE', 'SUSPEND', 'EXPIRE'])

  assert.equal(canAccessOrganizationSubscription(['STUDENT']), false)
  assert.equal(canAccessOrganizationSubscription(['FACULTY_COORDINATOR']), true)
  assert.equal(canAccessOrganizationSubscription(['INDUSTRY_SUPERVISOR']), true)
  assert.equal(canAccessOrganizationSubscription(['INDUSTRY_MENTOR']), true)
  assert.equal(canManageOrganizationSubscription(['FACULTY_COORDINATOR']), false)
  assert.equal(canManageOrganizationSubscription(['INDUSTRY_SUPERVISOR']), false)
  assert.equal(canManageOrganizationSubscription(['COLLEGE_ADMIN']), true)
  assert.equal(canManageOrganizationSubscription(['INDUSTRY_ADMIN']), true)
  assert.equal(canManagePlatformSubscriptions(['PLATFORM_ADMIN']), true)
  assert.equal(canManagePlatformSubscriptions(['COLLEGE_ADMIN']), false)

  assert.equal(formatSubscriptionQuota(2, null), '2 / Unlimited')
  assert.equal(formatSubscriptionQuota(0, 0), '0 / 0')
  assert.equal(formatSubscriptionQuota(null, null), '— / Unlimited')

  assert.equal(canInitiateSubscriptionPayment({ status: 'PENDING_PAYMENT', freeTier: false }, true), true)
  assert.equal(canInitiateSubscriptionPayment({ status: 'PENDING_PAYMENT', freeTier: false }, false), false)
  assert.equal(canInitiateSubscriptionPayment({ status: 'ACTIVE', freeTier: false }, true), false)
  assert.equal(canRetrySubscriptionPayment({ paymentStatus: 'FAILED' }, true), true)
  assert.equal(canRetrySubscriptionPayment({ paymentStatus: 'SUCCEEDED' }, true), false)

  assert.ok(validatePlanForm({ ...DEFAULT_PLAN_FORM, code: 'ab', name: 'X', priceAmount: '0' }, true).code)
  assert.deepEqual(
    validatePlanForm(
      {
        ...DEFAULT_PLAN_FORM,
        code: 'COLLEGE_PRO_MONTHLY',
        name: 'College Pro Monthly',
        audience: 'COLLEGE',
        priceAmount: '1499',
        currency: 'INR',
        billingInterval: 'MONTHLY',
        durationMonths: '1',
        freeTier: false,
        maxBookingsPerMonth: '100',
        maxStaffSeats: '25',
      },
      true,
    ),
    {},
  )

  const adapted = toSubscriptionRazorpayRecord({
    id: 91,
    paymentReference: 'SUBPAY-001',
    subscriptionId: 14,
    subscriptionReference: 'SUB-001',
    organizationId: 1,
    organizationName: 'VNR Engineering College',
    organizationKind: 'COLLEGE',
    planName: 'College Pro Monthly',
    amount: 1499,
    amountMinor: 149900,
    currency: 'INR',
    subscriptionStatus: 'PENDING_PAYMENT',
    paymentStatus: 'PENDING',
    provider: 'RAZORPAY',
    providerKeyId: 'rzp_test_123',
    providerOrderId: 'order_123',
    providerPaymentId: null,
    attemptNumber: 1,
    failureReason: null,
    reconciliationRequired: false,
    reconciliationReason: null,
    testMode: true,
    initiatedByName: 'College Admin',
    verifiedAt: null,
    settledAt: null,
    createdAt: '2026-12-12T10:00:00Z',
    updatedAt: '2026-12-12T10:00:00Z',
    attempts: [],
  })
  assert.equal(adapted.providerKeyId, 'rzp_test_123')
  assert.equal(adapted.providerOrderId, 'order_123')
  assert.equal(adapted.amountMinor, 149900)
  assert.equal(adapted.totalAmount, 1499)
  assert.equal(adapted.transactionReference, 'SUBPAY-001')
})

const {
  DEFAULT_PROJECT_FORM,
  DEFAULT_PROJECT_SUBMISSION_FORM,
  PROJECT_STATUSES,
  validateMilestoneRequest,
  validateProjectApplyForm,
  validateProjectForm,
  validateProjectSubmissionForm,
  validateSubmissionReviewForm,
} = await import('../src/types/project.ts')

const {
  CUSTOM_REQUEST_STATUSES,
  formatCustomScheduleSummary,
  validateCustomRequestScheduleForm,
} = await import('../src/types/request.ts')

const {
  DEFAULT_SAFETY_POLICY_VERSION,
  validateEmergencyContactInput,
  validateSafetyConsentInput,
} = await import('../src/types/student.ts')

test('V16 project contracts cover 31 endpoints, CANCELLED status, structured milestones, and JSON vs multipart payloads', () => {
  assert.ok(PROJECT_STATUSES.includes('CANCELLED'))
  assert.deepEqual(
    validateProjectForm({
      ...DEFAULT_PROJECT_FORM,
      title: 'Vibration Fault Classifier',
      description: 'Build and validate a bearing fault classifier using telemetry samples.',
      mode: 'TEAM',
      teamName: 'Reliability Squad',
      objectives: 'Deliver documented model and evaluation report.',
      capacity: '5',
      startDate: '2027-02-01',
      deadline: '2027-03-15',
      milestones: [
        { title: 'Baseline Report', description: 'Initial FFT plots', dueDate: '2027-02-15', sequenceNo: 1 },
      ],
    }),
    {},
  )
  assert.ok(
    validateMilestoneRequest(
      { title: 'Late milestone', description: '', dueDate: '2027-04-01' },
      '2027-02-01',
      '2027-03-15',
    ),
  )
  assert.deepEqual(
    validateProjectApplyForm({
      motivation: 'Completed vibration lab and ready for telemetry modeling.',
      preferredTeamName: 'Reliability Squad',
      bookingId: '12',
    }),
    {},
  )
  assert.equal(validateSubmissionReviewForm('REQUEST_REVISION', 'ok'), 'Enter revision feedback of at least 3 characters.')
  assert.equal(validateSubmissionReviewForm('APPROVE', 'Clean feature methodology.'), null)
  assert.ok(
    validateProjectSubmissionForm(
      {
        ...DEFAULT_PROJECT_SUBMISSION_FORM,
        milestoneId: '21',
        textContent: 'Extracted RMS and spectral peaks across bearings.',
      },
      true,
    ).milestoneId === undefined,
  )

  const projectServiceSrc = readFileSync(resolve(process.cwd(), 'src/services/projectService.ts'), 'utf8')
  const expectedProjectSnippets = [
    '/industry/projects',
    '/industry/projects/${projectId}',
    '/industry/projects/${projectId}/publish',
    '/industry/projects/${projectId}/mentor',
    '/industry/projects/${projectId}/milestones',
    '/industry/projects/${projectId}/participants',
    '/industry/projects/${projectId}/participants/${studentUserId}',
    '/industry/projects/${projectId}/submissions/${submissionId}/review',
    '/industry/projects/${projectId}/submissions/${submissionId}/attachment',
    '/industry/projects/${projectId}/complete',
    '/industry/projects/${projectId}/close',
    '/industry/projects/${projectId}/cancel',
    '/college/projects/available',
    '/college/projects/requests',
    '/college/projects/${projectId}',
    '/college/projects/requests/${requestId}/decision',
    '/college/projects/${projectId}/nominations',
    '/college/projects/${projectId}/submissions/${submissionId}/attachment',
    '/student/projects/discover',
    '/student/projects',
    '/student/projects/requests',
    '/student/projects/${projectId}',
    '/student/projects/${projectId}/requests',
    '/student/projects/requests/${requestId}/withdraw',
    '/student/projects/${projectId}/submissions',
    '/student/projects/${projectId}/submissions/${submissionId}/attachment',
    '/admin/projects',
    '/admin/projects/${projectId}',
    'new FormData()',
    "form.set('attachment', values.attachment)",
  ]
  for (const snippet of expectedProjectSnippets) {
    assert.ok(projectServiceSrc.includes(snippet), `Missing V16 snippet in projectService.ts: ${snippet}`)
  }
})

test('V17 custom exposure request contracts cover 16 endpoints, DRAFT/CANCELLED, action field, and schedule validation', () => {
  assert.ok(CUSTOM_REQUEST_STATUSES.includes('DRAFT'))
  assert.ok(CUSTOM_REQUEST_STATUSES.includes('CANCELLED'))
  assert.deepEqual(
    validateCustomRequestScheduleForm(
      {
        startAt: '2027-02-11T09:30',
        endAt: '2027-02-11T13:30',
        deliveryMode: 'ON_SITE',
        location: 'Plant 2 Metrology Wing',
        capacity: '35',
        pricingType: 'FREE',
        price: '0',
        currency: 'INR',
        notes: 'Arrive 15 minutes early.',
      },
      30,
    ),
    {},
  )
  assert.ok(
    validateCustomRequestScheduleForm(
      {
        startAt: '2027-02-11T09:30',
        endAt: '2027-02-11T13:30',
        deliveryMode: 'ON_SITE',
        location: '',
        capacity: '10',
        pricingType: 'FREE',
        price: '0',
        currency: 'INR',
        notes: '',
      },
      30,
    ).location,
  )

  const requestServiceSrc = readFileSync(resolve(process.cwd(), 'src/services/requestService.ts'), 'utf8')
  const expectedRequestSnippets = [
    '/college/industries',
    '/college/custom-requests',
    '/college/custom-requests/${requestId}',
    '/college/custom-requests/${requestId}/submit',
    '/college/custom-requests/${requestId}/respond-schedule',
    '/college/custom-requests/${requestId}/cancel',
    '/college/custom-requests/${requestId}/withdraw',
    '/industry/custom-requests',
    '/industry/custom-requests/${requestId}',
    '/industry/custom-requests/${requestId}/decision',
    '{ action, remarks: remarks.trim() || null }',
    '/industry/custom-requests/${requestId}/propose-schedule',
    '/industry/custom-requests/${requestId}/schedule',
    '/admin/custom-requests',
    '/admin/custom-requests/${requestId}',
  ]
  for (const snippet of expectedRequestSnippets) {
    assert.ok(requestServiceSrc.includes(snippet), `Missing V17 snippet in requestService.ts: ${snippet}`)
  }
})

test('V18 emergency contact and safety consent contracts validate inputs and support PUT/POST without acceptedAt', () => {
  assert.deepEqual(
    validateEmergencyContactInput({
      contactName: 'Kiran Rao',
      relationship: 'Parent',
      phone: '+91 98765 43210',
    }),
    {},
  )
  assert.ok(
    validateEmergencyContactInput({
      contactName: 'A',
      relationship: 'Parent',
      phone: '123',
    }).contactName,
  )
  assert.equal(validateSafetyConsentInput(DEFAULT_SAFETY_POLICY_VERSION), null)
  assert.ok(validateSafetyConsentInput('bad version!'))

  const studentServiceSrc = readFileSync(resolve(process.cwd(), 'src/services/studentService.ts'), 'utf8')
  assert.ok(studentServiceSrc.includes("authorized<EmergencyContact>('put', '/student/emergency-contact'"))
  assert.ok(studentServiceSrc.includes("authorized<SafetyConsent>(method, '/student/safety-consent'"))
  assert.ok(studentServiceSrc.includes("method: 'post' | 'put' = 'post'"))
  assert.ok(!studentServiceSrc.includes('acceptedAt:'))
})

test('V19 passport PDF, revocable sharing, and public shared passport enforce token hygiene and MINIMAL_VERIFIED privacy', () => {
  assert.equal(validatePassportShareInput('Campus Placement', '2099-01-31T23:59'), null)
  assert.ok(validatePassportShareInput('Past expiry', '2020-01-01T00:00'))

  const passportServiceSrc = readFileSync(resolve(process.cwd(), 'src/services/passportService.ts'), 'utf8')
  const expectedPassportSnippets = [
    '/student/passport/export/pdf',
    '/student/passport/shares',
    '/student/passport/shares/${shareId}/revoke',
    '/public/passport',
    '/public/passport/pdf',
  ]
  for (const snippet of expectedPassportSnippets) {
    assert.ok(passportServiceSrc.includes(snippet), `Missing V19 snippet in passportService.ts: ${snippet}`)
  }

  const appSrc = readFileSync(resolve(process.cwd(), 'src/App.tsx'), 'utf8')
  assert.ok(appSrc.includes('path="/shared-passport"'))

  const sharedPageSrc = readFileSync(resolve(process.cwd(), 'src/pages/public/SharedPassportPage.tsx'), 'utf8')
  assert.ok(sharedPageSrc.includes("meta.setAttribute('content', 'no-referrer')"))
  assert.ok(sharedPageSrc.includes('skill.rating !== null'))
  assert.ok(sharedPageSrc.includes('exp.grade !== null'))
  assert.ok(sharedPageSrc.includes('exp.overallScore !== null'))
  assert.ok(!sharedPageSrc.includes('localStorage'))
})

const {
  findUnambiguousMatchingBooking,
  isBookingConflictError,
  isUncertainBookingOutcomeError,
  recoverCollegeBookingAfterUncertainOutcome,
} = await import('../src/types/booking.ts')

test('Phase 14.5 Task 1: college booking timeout and HTTP 409 safe recovery', async () => {
  const formValues = {
    ...DEFAULT_COLLEGE_BOOKING_FORM,
    opportunityId: '1',
    sessionId: '1',
    departmentId: '1',
    participantCount: '1',
    selectedStudentIds: [4],
  }

  const sampleBooking = {
    id: 1,
    bookingReference: 'EXP-1E754D7C53',
    opportunityId: 1,
    opportunityTitle: 'FINAL DEMO',
    exposureType: 'INDUSTRIAL_VISIT' as const,
    industryId: 2,
    industryName: 'ExpoSync Demo Manufacturing',
    collegeId: 1,
    collegeName: 'ExpoSync Demo Institute',
    sessionId: 1,
    sessionTitle: 'Batch 1',
    sessionStartAt: '2026-12-13T08:43:00Z',
    sessionEndAt: '2026-12-13T08:53:00Z',
    sessionCapacity: 10,
    sessionBookedCount: 1,
    location: 'Bengaluru',
    departmentId: 1,
    departmentName: 'CSE',
    participantCount: 1,
    participants: [{ userId: 4, name: 'Student', email: 's@e.com', rollNumber: '1', departmentName: 'CSE', nominationId: 1 }],
    pricingType: 'FREE' as const,
    perParticipantFee: 0,
    totalAmount: 0,
    currency: 'INR',
    bookingStatus: 'REQUESTED' as const,
    paymentStatus: 'NOT_REQUIRED' as const,
    additionalRequirements: null,
    reviewerRemarks: null,
    submittedAt: null,
    confirmedAt: null,
    cancelledAt: null,
    createdAt: '2026-12-13T08:40:00Z',
    updatedAt: '2026-12-13T08:40:00Z',
    history: [],
  }

  assert.equal(isUncertainBookingOutcomeError({ isAxiosError: true, code: 'ECONNABORTED', response: undefined }), true)
  assert.equal(isUncertainBookingOutcomeError({ isAxiosError: true, response: { status: 400 } }), false)
  assert.equal(isBookingConflictError({ isAxiosError: true, response: { status: 409 } }), true)
  assert.equal(isBookingConflictError({ isAxiosError: true, response: { status: 400 } }), false)

  assert.equal(findUnambiguousMatchingBooking([sampleBooking], formValues).kind, 'matched')
  assert.equal(
    findUnambiguousMatchingBooking([sampleBooking, { ...sampleBooking, id: 2, bookingReference: 'EXP-2' }], formValues).kind,
    'ambiguous',
  )
  assert.equal(findUnambiguousMatchingBooking([], formValues).kind, 'none')

  const recovered = await recoverCollegeBookingAfterUncertainOutcome(formValues, async () => ({
    status: 'available',
    data: { items: [sampleBooking], total: 1, page: 0, size: 20 },
  }))
  assert.equal(recovered.status, 'recovered')

  const ambiguous = await recoverCollegeBookingAfterUncertainOutcome(formValues, async () => ({
    status: 'available',
    data: { items: [sampleBooking, { ...sampleBooking, id: 2 }], total: 2, page: 0, size: 20 },
  }))
  assert.equal(ambiguous.status, 'ambiguous')

  const notFound = await recoverCollegeBookingAfterUncertainOutcome(formValues, async () => ({
    status: 'available',
    data: { items: [], total: 0, page: 0, size: 20 },
  }))
  assert.equal(notFound.status, 'not_found')

  const paginated = await recoverCollegeBookingAfterUncertainOutcome(formValues, async filters => ({
    status: 'available',
    data: {
      items:
        filters.page === 0
          ? Array.from({ length: 20 }, (_, i) => ({
              ...sampleBooking,
              id: 100 + i,
              bookingReference: `EXP-OTHER-${i}`,
              sessionId: 999,
            }))
          : [sampleBooking],
      total: 21,
      page: filters.page,
      size: 20,
    },
  }))
  assert.equal(paginated.status, 'recovered')
  if (paginated.status === 'recovered') {
    assert.equal(paginated.booking.bookingReference, 'EXP-1E754D7C53')
  }

  const panelSrc = readFileSync(resolve(process.cwd(), 'src/components/bookings/CollegeBookingPanel.tsx'), 'utf8')
  assert.ok(panelSrc.includes('submittingRef.current'))
})

test('Phase 14.5 Task 2: emergency contact feedback survives refresh and cleans up 5s timer', () => {
  const studentDashSrc = readFileSync(resolve(process.cwd(), 'src/pages/student/StudentDashboard.tsx'), 'utf8')
  assert.ok(studentDashSrc.includes('persistedContactNotice'))
  assert.ok(studentDashSrc.includes('window.setTimeout(() => setPersistedContactNotice(null), 5000)'))
  assert.ok(studentDashSrc.includes('window.clearTimeout(timer)'))
  assert.ok(studentDashSrc.includes("setContactErrorNotice({ tone: 'error'"))
})

test('Phase 14.5 Task 3: custom request schedule identifiers handle both, one, or neither without null/undefined', () => {
  assert.equal(
    formatCustomScheduleSummary({ resultingOpportunityId: 24, resultingSessionId: 31 }),
    'Opportunity #24 · Session #31',
  )
  assert.equal(
    formatCustomScheduleSummary({ resultingOpportunityId: 24, resultingSessionId: null }),
    'Opportunity #24',
  )
  assert.equal(
    formatCustomScheduleSummary({ resultingOpportunityId: null, resultingSessionId: 31 }),
    'Session #31',
  )
  const neither = formatCustomScheduleSummary({ resultingOpportunityId: null, resultingSessionId: null })
  assert.ok(!neither.includes('null') && !neither.includes('undefined') && !neither.includes('#'))

  const requestServiceSrc = readFileSync(resolve(process.cwd(), 'src/services/requestService.ts'), 'utf8')
  assert.ok(requestServiceSrc.includes('getIncomingCustomRequest(requestId)'))
})
