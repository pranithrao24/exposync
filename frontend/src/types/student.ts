export type CollegeOption = {
  id: number
  name: string
}

export type ServiceResult<T> =
  | { status: 'available'; data: T }
  | { status: 'unavailable'; reason: string }

export type StudentOverview = {
  studentId?: number
  fullName: string | null
  email?: string | null
  collegeId?: number | null
  collegeName?: string | null
  departmentId?: number | null
  departmentName?: string | null
  rollNumber?: string | null
  accountStatus?: string | null
  verificationStatus: string | null
  totalBookings: number | null
  completedExposures: number | null
  certificatesEarned: number | null
  activeProjects: number | null
  upcomingSessions: UpcomingSession[]
  recentActivity: StudentActivity[]
}

export type UpcomingSession = {
  id: number
  opportunityTitle: string
  exposureType: string
  startsAt: string
  status: string
}

export type StudentActivity = {
  id: number
  action: string
  module: string
  details: string | null
  occurredAt: string
}

export type EmergencyContact = {
  id?: number
  contactName: string
  relationship: string
  phone: string
}

export type SafetyConsent = {
  policyVersion: string
  accepted: boolean
  acceptedAt: string | null
}

export const DEFAULT_SAFETY_POLICY_VERSION = '2026-v1'

export function normalizeContactField(value: string): string {
  return value.trim().replace(/\s+/g, ' ')
}

function hasControlChars(value: string): boolean {
  for (let i = 0; i < value.length; i += 1) {
    const code = value.charCodeAt(i)
    if (code < 32 || code === 127) return true
  }
  return false
}

export function validateEmergencyContactInput(contact: {
  contactName: string
  relationship: string
  phone: string
}): { contactName?: string; relationship?: string; phone?: string } {
  const errors: { contactName?: string; relationship?: string; phone?: string } = {}

  const name = normalizeContactField(contact.contactName)
  if (hasControlChars(contact.contactName) || name.length < 2 || name.length > 120) {
    errors.contactName = 'Enter a contact name between 2 and 120 characters.'
  }

  const rel = normalizeContactField(contact.relationship)
  if (hasControlChars(contact.relationship) || rel.length < 2 || rel.length > 80) {
    errors.relationship = 'Enter a relationship between 2 and 80 characters.'
  }

  const phone = normalizeContactField(contact.phone)
  const digits = phone.replace(/\D/g, '')
  if (
    hasControlChars(contact.phone) ||
    phone.length < 7 ||
    phone.length > 40 ||
    !/^[+]?[0-9(][0-9\s().-]*[0-9)]$/.test(phone) ||
    digits.length < 7 ||
    digits.length > 15
  ) {
    errors.phone = 'Enter a valid phone number (7–40 characters, 7–15 digits).'
  }

  return errors
}

export function validateSafetyConsentInput(policyVersion: string): string | null {
  const trimmed = policyVersion.trim()
  if (!trimmed || trimmed.length > 32 || !/^[A-Za-z0-9._-]+$/.test(trimmed)) {
    return 'Invalid safety policy version.'
  }
  return null
}

export type StudentProfile = {
  studentId?: number
  fullName: string | null
  email: string | null
  collegeId: number | null
  collegeName: string | null
  departmentId?: number | null
  departmentName: string | null
  rollNumber: string | null
  accountStatus?: string | null
  verificationStatus: string | null
  emailVerified?: boolean
  registeredAt?: string | null
  emergencyContact: EmergencyContact | null
  safetyConsent: SafetyConsent | null
}

export type StudentModuleKey =
  | ''
  | 'profile'
  | 'opportunities'
  | 'bookings'
  | 'attendance'
  | 'projects'
  | 'assessments'
  | 'certificates'
  | 'passport'
  | 'messages'
  | 'notifications'
  | 'reviews'
  | 'settings'
