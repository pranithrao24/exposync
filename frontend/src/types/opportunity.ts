import { isEndAfterStart, isValidDateTimeInput } from '../utils/dateTimeInput.ts'

export const EXPOSURE_TYPES = [
  {
    value: 'INDUSTRIAL_VISIT',
    label: 'Industrial Visit',
    description: 'Guided facility walkthroughs and industry orientation visits.',
  },
  {
    value: 'PRACTICAL_TRAINING',
    label: 'Practical Training',
    description: 'Structured hands-on technical or operational training sessions.',
  },
  {
    value: 'PROFESSIONAL_SHADOWING',
    label: 'Professional Shadowing',
    description: 'Supervised observation of industry practitioners in live roles.',
  },
  {
    value: 'LIVE_INDUSTRY_PROJECT',
    label: 'Live Industry Project',
    description: 'Mentor-guided individual or team project deliverables.',
  },
  {
    value: 'SUPERVISED_EQUIPMENT_USAGE',
    label: 'Supervised Equipment Usage',
    description: 'Controlled laboratory or industrial equipment practice under supervision.',
  },
] as const

export type ExposureType = (typeof EXPOSURE_TYPES)[number]['value']

export type OpportunityStatus = 'DRAFT' | 'PUBLISHED' | 'PAUSED' | 'ARCHIVED'

export type DeliveryMode = 'ON_SITE' | 'HYBRID' | 'REMOTE'

export type PricingType = 'FREE' | 'PAID'

export type SessionState = 'SCHEDULED' | 'OPEN' | 'FULL' | 'CANCELLED' | 'COMPLETED'

export type OpportunitySession = {
  id: number
  opportunityId: number
  title: string
  startAt: string
  endAt: string
  capacity: number
  bookedCount: number
  pricingType: PricingType
  price: number
  currency: string
  state: SessionState
}

export type Opportunity = {
  id: number
  industryId: number
  industryName?: string | null
  title: string
  exposureType: ExposureType
  description: string
  deliveryMode: DeliveryMode
  location: string | null
  pricingType: PricingType
  basePrice: number
  currency: string
  eligibilityCriteria: string | null
  safetyNotes: string | null
  status: OpportunityStatus
  sessionCount: number
  availableSessionsCount?: number | null
  nextSessionStartAt?: string | null
  updatedAt: string
}

export type OpportunityDiscoveryFilters = {
  search: string
  exposureType: string
  location: string
  deliveryMode: string
  pricingType: string
  startDate: string
  endDate: string
  availability: string
  page: number
  size: number
}

export type OpportunityDetails = {
  opportunity: Opportunity
  sessions: OpportunitySession[]
}

export type OpportunityFormValues = {
  title: string
  exposureType: ExposureType
  description: string
  deliveryMode: DeliveryMode
  location: string
  pricingType: PricingType
  basePrice: string
  currency: string
  eligibilityCriteria: string
  safetyNotes: string
  status: OpportunityStatus
}

export type SessionFormValues = {
  opportunityId: string
  title: string
  startAt: string
  endAt: string
  capacity: string
  pricingType: PricingType
  price: string
  currency: string
  state: SessionState
}

export type OpportunityFilterParams = {
  search: string
  exposureType: string
  status: string
  pricingType: string
  page: number
  size: number
}

export type OpportunityPage = {
  items: Opportunity[]
  total: number
  page: number
  size: number
}

export type ServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

export type FieldErrors<T extends Record<string, string>> = Partial<Record<keyof T, string>>

export const DEFAULT_OPPORTUNITY_FORM: OpportunityFormValues = {
  title: '',
  exposureType: 'INDUSTRIAL_VISIT',
  description: '',
  deliveryMode: 'ON_SITE',
  location: '',
  pricingType: 'FREE',
  basePrice: '0',
  currency: 'INR',
  eligibilityCriteria: '',
  safetyNotes: '',
  status: 'DRAFT',
}

export const DEFAULT_SESSION_FORM: SessionFormValues = {
  opportunityId: '',
  title: '',
  startAt: '',
  endAt: '',
  capacity: '20',
  pricingType: 'FREE',
  price: '0',
  currency: 'INR',
  state: 'SCHEDULED',
}

export function exposureTypeLabel(type: string): string {
  return EXPOSURE_TYPES.find(item => item.value === type)?.label ?? type
}

export function validateOpportunityForm(values: OpportunityFormValues): FieldErrors<OpportunityFormValues> {
  const errors: FieldErrors<OpportunityFormValues> = {}
  const title = values.title.trim()
  const description = values.description.trim()
  const location = values.location.trim()

  if (title.length < 3) {
    errors.title = 'Enter an opportunity title of at least 3 characters.'
  } else if (title.length > 160) {
    errors.title = 'Title must be 160 characters or fewer.'
  }

  if (!EXPOSURE_TYPES.some(item => item.value === values.exposureType)) {
    errors.exposureType = 'Select one of the five supported exposure types.'
  }

  if (description.length < 10) {
    errors.description = 'Enter a description of at least 10 characters.'
  } else if (description.length > 2000) {
    errors.description = 'Description must be 2000 characters or fewer.'
  }

  if (values.deliveryMode !== 'REMOTE' && location.length === 0) {
    errors.location = 'Location is required for on-site or hybrid opportunities.'
  } else if (location.length > 255) {
    errors.location = 'Location must be 255 characters or fewer.'
  }

  if (values.pricingType === 'PAID') {
    const amount = Number(values.basePrice)
    if (!values.basePrice.trim() || Number.isNaN(amount) || amount <= 0) {
      errors.basePrice = 'Enter a positive fee amount for paid programs.'
    } else if (!/^\d+(\.\d{1,2})?$/.test(values.basePrice.trim())) {
      errors.basePrice = 'Use up to two decimal places for the fee amount.'
    }
    if (!/^[A-Z]{3}$/.test(values.currency.trim().toUpperCase())) {
      errors.currency = 'Enter a 3-letter currency code (for example INR or USD).'
    }
  }

  if (values.eligibilityCriteria.trim().length > 500) {
    errors.eligibilityCriteria = 'Eligibility criteria must be 500 characters or fewer.'
  }

  if (values.safetyNotes.trim().length > 1000) {
    errors.safetyNotes = 'Safety notes must be 1000 characters or fewer.'
  }

  return errors
}

export function validateSessionForm(
  values: SessionFormValues,
  requireOpportunitySelection: boolean,
): FieldErrors<SessionFormValues> {
  const errors: FieldErrors<SessionFormValues> = {}

  if (requireOpportunitySelection && !values.opportunityId) {
    errors.opportunityId = 'Select a saved opportunity first.'
  }

  if (values.title.trim().length < 2) {
    errors.title = 'Enter a session label (at least 2 characters).'
  } else if (values.title.trim().length > 120) {
    errors.title = 'Session label must be 120 characters or fewer.'
  }

  if (!values.startAt) {
    errors.startAt = 'Select a session start date and time.'
  } else if (!isValidDateTimeInput(values.startAt)) {
    errors.startAt = 'Enter a valid session start date and time.'
  }

  if (!values.endAt) {
    errors.endAt = 'Select a session end date and time.'
  } else if (!isValidDateTimeInput(values.endAt)) {
    errors.endAt = 'Enter a valid session end date and time.'
  } else if (values.startAt && isValidDateTimeInput(values.startAt) && !isEndAfterStart(values.startAt, values.endAt)) {
    errors.endAt = 'End time must be after the start time.'
  }

  const capacity = Number(values.capacity)
  if (!values.capacity.trim() || !Number.isInteger(capacity) || capacity < 1 || capacity > 5000) {
    errors.capacity = 'Capacity must be a whole number between 1 and 5000.'
  }

  if (values.pricingType === 'PAID') {
    const price = Number(values.price)
    if (!values.price.trim() || Number.isNaN(price) || price <= 0) {
      errors.price = 'Enter a positive session fee for paid sessions.'
    } else if (!/^\d+(\.\d{1,2})?$/.test(values.price.trim())) {
      errors.price = 'Use up to two decimal places for the fee.'
    }
    if (!/^[A-Z]{3}$/.test(values.currency.trim().toUpperCase())) {
      errors.currency = 'Enter a 3-letter currency code (for example INR or USD).'
    }
  }

  return errors
}

export function isSessionEligibleForBooking(
  session: OpportunitySession,
  nowMs: number = Date.now(),
): boolean {
  if (!Number.isInteger(session.id) || session.id <= 0) {
    return false
  }
  if (session.state !== 'OPEN' && session.state !== 'SCHEDULED') {
    return false
  }
  if (Math.max(0, session.capacity - session.bookedCount) <= 0) {
    return false
  }
  const endMs = Date.parse(session.endAt)
  return !Number.isNaN(endMs) && endMs > nowMs
}

export function filterEligibleBookingSessions(
  sessions: OpportunitySession[],
  opportunityId?: number | null,
  nowMs: number = Date.now(),
): OpportunitySession[] {
  return sessions.filter(
    session =>
      (opportunityId == null || session.opportunityId === opportunityId)
      && isSessionEligibleForBooking(session, nowMs),
  )
}

export function resolveInitialSessionSelection(
  sessions: OpportunitySession[],
  preferredSession?: OpportunitySession | null,
  opportunityId?: number | null,
  nowMs: number = Date.now(),
): string {
  const eligible = filterEligibleBookingSessions(sessions, opportunityId, nowMs)
  if (preferredSession && eligible.some(item => item.id === preferredSession.id)) {
    return String(preferredSession.id)
  }
  if (eligible.length === 1) {
    return String(eligible[0].id)
  }
  return ''
}

export function resolveOpportunitySessionFetchState(params: {
  requestId: number
  latestRequestId: number
  active: boolean
}): boolean {
  return params.active && params.requestId === params.latestRequestId
}
