import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import {
  DEFAULT_COLLEGE_BOOKING_FORM,
  filterStudentIdsByDepartment,
  validateCollegeBookingForm,
} from '../src/types/booking.ts'
import type { ApprovedCollegeStudent } from '../src/types/booking.ts'
import {
  filterEligibleBookingSessions,
  isSessionEligibleForBooking,
  resolveInitialSessionSelection,
  resolveOpportunitySessionFetchState,
  validateSessionForm,
} from '../src/types/opportunity.ts'
import type { OpportunitySession } from '../src/types/opportunity.ts'
import {
  isEndAfterStart,
  isValidDateTimeInput,
  localDateTimeInputToUtcIso,
  parseLocalDateTimeInput,
} from '../src/utils/dateTimeInput.ts'

function readSrc(relativePath: string): string {
  return readFileSync(new URL(`../src/${relativePath}`, import.meta.url), 'utf8')
}

const FIXED_NOW_MS = Date.parse('2026-06-15T00:00:00.000Z')

const SAMPLE_SESSIONS: OpportunitySession[] = [
  {
    id: 101,
    opportunityId: 10,
    title: 'Morning Batch',
    startAt: '2026-06-15T04:30:00.000Z',
    endAt: '2026-06-15T07:30:00.000Z',
    capacity: 25,
    bookedCount: 10,
    pricingType: 'FREE',
    price: 0,
    currency: 'INR',
    state: 'OPEN',
  },
  {
    id: 102,
    opportunityId: 10,
    title: 'Full Batch',
    startAt: '2026-06-16T04:30:00.000Z',
    endAt: '2026-06-16T07:30:00.000Z',
    capacity: 20,
    bookedCount: 20,
    pricingType: 'FREE',
    price: 0,
    currency: 'INR',
    state: 'OPEN',
  },
  {
    id: 103,
    opportunityId: 10,
    title: 'Cancelled Batch',
    startAt: '2026-06-17T04:30:00.000Z',
    endAt: '2026-06-17T07:30:00.000Z',
    capacity: 20,
    bookedCount: 0,
    pricingType: 'FREE',
    price: 0,
    currency: 'INR',
    state: 'CANCELLED',
  },
  {
    id: 104,
    opportunityId: 10,
    title: 'Scheduled Upcoming Batch',
    startAt: '2026-06-18T04:30:00.000Z',
    endAt: '2026-06-18T07:30:00.000Z',
    capacity: 20,
    bookedCount: 5,
    pricingType: 'FREE',
    price: 0,
    currency: 'INR',
    state: 'SCHEDULED',
  },
  {
    id: 105,
    opportunityId: 10,
    title: 'Completed Batch',
    startAt: '2026-06-19T04:30:00.000Z',
    endAt: '2026-06-19T07:30:00.000Z',
    capacity: 20,
    bookedCount: 10,
    pricingType: 'FREE',
    price: 0,
    currency: 'INR',
    state: 'COMPLETED',
  },
  {
    id: 106,
    opportunityId: 10,
    title: 'Expired Batch',
    startAt: '2026-06-14T04:30:00.000Z',
    endAt: '2026-06-14T07:30:00.000Z',
    capacity: 20,
    bookedCount: 0,
    pricingType: 'FREE',
    price: 0,
    currency: 'INR',
    state: 'OPEN',
  },
  {
    id: 0,
    opportunityId: 10,
    title: 'Invalid ID Batch',
    startAt: '2026-06-20T04:30:00.000Z',
    endAt: '2026-06-20T07:30:00.000Z',
    capacity: 20,
    bookedCount: 0,
    pricingType: 'FREE',
    price: 0,
    currency: 'INR',
    state: 'OPEN',
  },
  {
    id: 201,
    opportunityId: 20,
    title: 'Other Opportunity Batch',
    startAt: '2026-06-19T04:30:00.000Z',
    endAt: '2026-06-19T07:30:00.000Z',
    capacity: 15,
    bookedCount: 0,
    pricingType: 'FREE',
    price: 0,
    currency: 'INR',
    state: 'OPEN',
  },
]

test('Session eligibility matches backend rules (OPEN/SCHEDULED with capacity and endAt > now, excluding full/cancelled/completed/expired/invalid/other-opportunity)', () => {
  assert.equal(isSessionEligibleForBooking(SAMPLE_SESSIONS[0], FIXED_NOW_MS), true)
  assert.equal(isSessionEligibleForBooking(SAMPLE_SESSIONS[1], FIXED_NOW_MS), false) // full
  assert.equal(isSessionEligibleForBooking(SAMPLE_SESSIONS[2], FIXED_NOW_MS), false) // cancelled
  assert.equal(isSessionEligibleForBooking(SAMPLE_SESSIONS[3], FIXED_NOW_MS), true) // scheduled upcoming
  assert.equal(isSessionEligibleForBooking(SAMPLE_SESSIONS[4], FIXED_NOW_MS), false) // completed
  assert.equal(isSessionEligibleForBooking(SAMPLE_SESSIONS[5], FIXED_NOW_MS), false) // expired
  assert.equal(isSessionEligibleForBooking(SAMPLE_SESSIONS[6], FIXED_NOW_MS), false) // id=0 invalid

  const eligible = filterEligibleBookingSessions(SAMPLE_SESSIONS, 10, FIXED_NOW_MS)
  assert.deepEqual(eligible.map(item => item.id), [101, 104])
  assert.equal(resolveInitialSessionSelection(SAMPLE_SESSIONS, SAMPLE_SESSIONS[0], 10, FIXED_NOW_MS), '101')
  assert.equal(resolveInitialSessionSelection(SAMPLE_SESSIONS, SAMPLE_SESSIONS[2], 10, FIXED_NOW_MS), '')
  assert.equal(resolveInitialSessionSelection([SAMPLE_SESSIONS[0]], null, 10, FIXED_NOW_MS), '101')
})

test('Stale session fetch responses are ignored when requestId is superseded or unmounted', () => {
  assert.equal(resolveOpportunitySessionFetchState({ requestId: 2, latestRequestId: 2, active: true }), true)
  assert.equal(resolveOpportunitySessionFetchState({ requestId: 1, latestRequestId: 2, active: true }), false)
  assert.equal(resolveOpportunitySessionFetchState({ requestId: 2, latestRequestId: 2, active: false }), false)
})

test('Mandatory session validation stays active with empty session lists and rejects 0/non-numeric/ineligible session IDs', () => {
  const emptyListErrors = validateCollegeBookingForm(
    {
      ...DEFAULT_COLLEGE_BOOKING_FORM,
      opportunityId: '10',
      sessionId: '',
      departmentId: '5',
      departmentName: 'Computer Science',
      participantCount: '5',
      reviewConfirmed: true,
    },
    {
      requireOpportunity: true,
      requireSession: true,
      hasDepartmentOptions: true,
      remainingSessionCapacity: null,
      eligibleSessionIds: [],
    },
  )
  assert.match(emptyListErrors.sessionId ?? '', /Select a scheduled session/i)

  for (const badId of ['0', '-5', 'abc', '103', '201']) {
    const errors = validateCollegeBookingForm(
      {
        ...DEFAULT_COLLEGE_BOOKING_FORM,
        opportunityId: '10',
        sessionId: badId,
        departmentId: '5',
        departmentName: 'Computer Science',
        participantCount: '5',
        reviewConfirmed: true,
      },
      {
        requireOpportunity: true,
        requireSession: true,
        hasDepartmentOptions: true,
        remainingSessionCapacity: 15,
        eligibleSessionIds: [101, 104],
      },
    )
    assert.match(errors.sessionId ?? '', /open scheduled session/i)
  }

  // Legitimate college-wide booking (departmentName without departmentId) and excess capacity check
  const collegeWideErrors = validateCollegeBookingForm(
    {
      ...DEFAULT_COLLEGE_BOOKING_FORM,
      opportunityId: '10',
      sessionId: '101',
      departmentId: '',
      departmentName: 'All Engineering Departments',
      participantCount: '10',
      submitImmediately: false,
      reviewConfirmed: true,
    },
    {
      requireOpportunity: true,
      requireSession: true,
      hasDepartmentOptions: true,
      remainingSessionCapacity: 15,
      eligibleSessionIds: [101, 104],
    },
  )
  assert.deepEqual(collegeWideErrors, {})

  const capacityErrors = validateCollegeBookingForm(
    {
      ...DEFAULT_COLLEGE_BOOKING_FORM,
      opportunityId: '10',
      sessionId: '101',
      departmentId: '5',
      departmentName: 'Computer Science',
      participantCount: '16',
      reviewConfirmed: true,
    },
    {
      requireOpportunity: true,
      requireSession: true,
      hasDepartmentOptions: true,
      remainingSessionCapacity: 15,
      eligibleSessionIds: [101, 104],
    },
  )
  assert.match(capacityErrors.participantCount ?? '', /remaining session capacity \(15\)/i)
})

test('Department change prunes nominated students outside the newly selected department', () => {
  const students: ApprovedCollegeStudent[] = [
    { id: 1, name: 'Asha', email: 'asha@example.edu', departmentId: 10, departmentName: 'CSE', rollNumber: 'CS01' },
    { id: 2, name: 'Bala', email: 'bala@example.edu', departmentId: 20, departmentName: 'ECE', rollNumber: 'EC01' },
    { id: 3, name: 'Chitra', email: 'chitra@example.edu', departmentId: 10, departmentName: 'CSE', rollNumber: 'CS02' },
  ]

  assert.deepEqual(filterStudentIdsByDepartment([1, 2, 3], students, '10'), [1, 3])
  assert.deepEqual(filterStudentIdsByDepartment([1, 2, 3], students, '20'), [2])
  assert.deepEqual(filterStudentIdsByDepartment([1, 2, 3], students, ''), [1, 2, 3])
})

test('Booking panels wire session loading, retry, duplicate-submit locks, and error handling contracts', () => {
  const collegePanelSrc = readSrc('components/bookings/CollegeBookingPanel.tsx')
  const studentPanelSrc = readSrc('components/requests/StudentParticipationPanel.tsx')
  const hookSrc = readSrc('components/opportunities/useOpportunitySessions.ts')
  const requestSvcSrc = readSrc('services/requestService.ts')

  assert.match(hookSrc, /getPublishedOpportunityDetails\(audience, opportunityId\)/)
  assert.match(collegePanelSrc, /useOpportunitySessions\('college', selectedOpportunity, availableSessions\)/)
  assert.match(collegePanelSrc, /sessionsLoading[\s\S]*Boolean\(sessionsError\)/)
  assert.match(collegePanelSrc, /Retry loading sessions/)
  assert.match(collegePanelSrc, /submittingRef\.current/)
  assert.match(collegePanelSrc, /isUncertainBookingOutcomeError\(failure\)/)
  assert.match(collegePanelSrc, /isBookingConflictError\(failure\)/)
  assert.match(studentPanelSrc, /useOpportunitySessions\('student', selectedOpportunity, availableSessions\)/)
  assert.match(studentPanelSrc, /Retry loading sessions/)
  assert.match(studentPanelSrc, /submittingRef\.current/)
  assert.match(requestSvcSrc, /localDateTimeInputToUtcIso\(values\.startAt\)/)
  assert.match(requestSvcSrc, /values\.startAt \? \(localDateTimeInputToUtcIso\(values\.startAt\) \?\? values\.startAt\) : null/)
})

test('Invalid dates, empty values, and invalid start/end ordering are rejected', () => {
  assert.equal(parseLocalDateTimeInput(''), null)
  assert.equal(parseLocalDateTimeInput('2026-02-30T10:00'), null)
  assert.equal(parseLocalDateTimeInput('2026-13-01T10:00'), null)
  assert.equal(parseLocalDateTimeInput('not-a-date'), null)
  assert.equal(isValidDateTimeInput(''), false)
  assert.equal(isValidDateTimeInput('2026-02-30T10:00'), false)
  assert.equal(isValidDateTimeInput('2026-02-28T10:00'), true)
  assert.equal(isEndAfterStart('2026-06-15T10:00', '2026-06-15T10:00'), false)
  assert.equal(isEndAfterStart('2026-06-15T10:00', '2026-06-15T09:59'), false)
  assert.equal(isEndAfterStart('2026-06-15T10:00', '2026-06-15T12:00'), true)
  assert.equal(localDateTimeInputToUtcIso('2026-02-30T10:00'), null)
  assert.equal(localDateTimeInputToUtcIso(''), null)

  const formErrors = validateSessionForm(
    {
      opportunityId: '10',
      title: 'Batch A',
      startAt: '2026-02-30T10:00',
      endAt: '2026-02-28T12:00',
      capacity: '25',
      pricingType: 'FREE',
      price: '0',
      currency: 'INR',
      state: 'SCHEDULED',
    },
    true,
  )
  assert.match(formErrors.startAt ?? '', /valid session start/i)
})

function runInTimezone(tz: string, script: string): string {
  return execFileSync(process.execPath, ['--input-type=module', '-e', script], {
    env: { ...process.env, TZ: tz },
    encoding: 'utf8',
  }).trim()
}

test('UTC/local conversion and unchanged timestamp round-trip work across Asia/Kolkata, UTC, and America/New_York including DST', () => {
  const script = `
    import assert from 'node:assert/strict';
    import {
      utcIsoToLocalDateTimeInput,
      localDateTimeInputToUtcIso,
    } from './src/utils/dateTimeInput.ts';

    const winterUtc = '2026-01-15T14:30:45.123Z';
    const summerDstUtc = '2026-07-15T14:30:45.123Z';

    const winterLocal = utcIsoToLocalDateTimeInput(winterUtc);
    const summerLocal = utcIsoToLocalDateTimeInput(summerDstUtc);

    // Unchanged round trip preserves original UTC instant and second/millisecond precision
    assert.equal(localDateTimeInputToUtcIso(winterLocal, winterUtc), winterUtc);
    assert.equal(localDateTimeInputToUtcIso(summerLocal, summerDstUtc), summerDstUtc);
    // Repeated conversion of unchanged value remains idempotent (never double-converted)
    assert.equal(utcIsoToLocalDateTimeInput(localDateTimeInputToUtcIso(winterLocal, winterUtc)), winterLocal);

    console.log(JSON.stringify({
      tz: process.env.TZ,
      winterLocal,
      summerLocal,
      editedWinterUtc: localDateTimeInputToUtcIso('2026-01-15T10:00', winterUtc),
      editedSummerUtc: localDateTimeInputToUtcIso('2026-07-15T10:00', summerDstUtc),
    }));
  `

  const ist = JSON.parse(runInTimezone('Asia/Kolkata', script))
  assert.equal(ist.winterLocal, '2026-01-15T20:00')
  assert.equal(ist.summerLocal, '2026-07-15T20:00')
  assert.equal(ist.editedWinterUtc, '2026-01-15T04:30:00.000Z')
  assert.equal(ist.editedSummerUtc, '2026-07-15T04:30:00.000Z')

  const utc = JSON.parse(runInTimezone('UTC', script))
  assert.equal(utc.winterLocal, '2026-01-15T14:30')
  assert.equal(utc.summerLocal, '2026-07-15T14:30')
  assert.equal(utc.editedWinterUtc, '2026-01-15T10:00:00.000Z')
  assert.equal(utc.editedSummerUtc, '2026-07-15T10:00:00.000Z')

  const ny = JSON.parse(runInTimezone('America/New_York', script))
  assert.equal(ny.winterLocal, '2026-01-15T09:30')
  assert.equal(ny.summerLocal, '2026-07-15T10:30')
  assert.equal(ny.editedWinterUtc, '2026-01-15T15:00:00.000Z')
  assert.equal(ny.editedSummerUtc, '2026-07-15T14:00:00.000Z')
})
