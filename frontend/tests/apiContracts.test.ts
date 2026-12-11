import assert from 'node:assert/strict'
import { existsSync, readFileSync } from 'node:fs'
import { registerHooks } from 'node:module'
import { dirname, resolve } from 'node:path'
import test from 'node:test'
import { fileURLToPath, pathToFileURL } from 'node:url'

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

test('confirmed backend paths exist in bookingService, requestService, paymentService, and opportunityService', () => {
  const servicesDir = resolve(dirname(fileURLToPath(import.meta.url)), '../src/services')
  const bookingSrc = readFileSync(resolve(servicesDir, 'bookingService.ts'), 'utf8')
  const requestSrc = readFileSync(resolve(servicesDir, 'requestService.ts'), 'utf8')
  const opportunitySrc = readFileSync(resolve(servicesDir, 'opportunityService.ts'), 'utf8')
  const paymentSrc = readFileSync(resolve(servicesDir, 'paymentService.ts'), 'utf8')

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
})
