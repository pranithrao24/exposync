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
