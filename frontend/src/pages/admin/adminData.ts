import { useEffect, useState } from 'react'
import { authorized } from '../../context/authSession'

export type Page<T> = { items: T[]; total: number; page: number; size: number }
export type Organization = {
  id: number; name: string; kind: 'COLLEGE' | 'INDUSTRY'; status: string;
  verifiedAt: string | null; studentCount: number; staffCount: number; applicationRevision: number
}
export type Person = {
  id: number; name: string | null; email: string; roles: string | null; status: string; emailVerified: boolean;
  googleLinked: boolean; organizationId: number | null; organization: string | null;
  institutionApproved: boolean; createdAt: string
}
export type Evidence = {
  id: number; category: string; createdAt: string; accepted: boolean | null; reviewedAt: string | null; reviewReason: string | null;
  mediaType: string; applicationRevision: number
}
export type OrganizationDetails = { organization: Organization; representatives: Person[]; documents: Evidence[]; previousDocuments: Evidence[] }
export type Audit = {
  id: number; actorId: number; action: string; targetType: string; targetId: number;
  occurredAt: string; outcome: string; reason: string | null
}
export type Overview = {
  statistics: Record<'colleges' | 'verifiedColleges' | 'industries' | 'verifiedIndustries' |
    'students' | 'activeUsers' | 'pendingOrganizations' | 'restrictedUsers', number>
  recentRegistrations: { id: number; name: string; type: string; createdAt: string }[]
  recentActivity: Audit[]
}

type Result<T> = { key: string; data?: T; failed?: boolean }

export function useAdminData<T>(path: string, revision = 0) {
  const key = path + '#' + revision
  const [result, setResult] = useState<Result<T>>({ key: '' })
  const [retry, setRetry] = useState(0)
  useEffect(() => {
    let active = true
    authorized<T>('get', path).then(data => {
      if (active) setResult({ key, data })
    }).catch(() => {
      if (active) setResult({ key, failed: true })
    })
    return () => { active = false }
  }, [path, key, retry])
  return {
    data: result.key === key ? result.data : undefined,
    failed: result.key === key && result.failed,
    retry: () => { setResult({ key: '' }); setRetry(value => value + 1) },
  }
}

export const humanize = (value: string) =>
  value.toLowerCase().replaceAll('_', ' ').replace(/^./, first => first.toUpperCase())

export const dateTime = (value: string) => new Intl.DateTimeFormat(undefined, {
  month: 'short', day: 'numeric', year: 'numeric', hour: 'numeric', minute: '2-digit',
}).format(new Date(value.endsWith('Z') ? value : value + 'Z'))
