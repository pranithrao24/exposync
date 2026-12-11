import { createContext } from 'react'
import axios from 'axios'
import { api } from '../services/api'

export type Role = 'STUDENT' | 'COLLEGE_ADMIN' | 'FACULTY_COORDINATOR' | 'INDUSTRY_ADMIN'
  | 'INDUSTRY_SUPERVISOR' | 'INDUSTRY_MENTOR' | 'PLATFORM_ADMIN'
export type Portal = 'student' | 'college' | 'industry' | 'admin'
export const portalRoles: Record<Portal, Role[]> = {
  student: ['STUDENT'],
  college: ['COLLEGE_ADMIN', 'FACULTY_COORDINATOR'],
  industry: ['INDUSTRY_ADMIN', 'INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR'],
  admin: ['PLATFORM_ADMIN'],
}

type Account = {
  id: number
  organizationId: number | null
  roles: Role[]
  googleLinked: boolean
  passwordAvailable: boolean
}
type Session = { accessToken: string; account: Account }
export type Snapshot = { loading: boolean; account: Account | null }

const cookieRequest = { withCredentials: true, headers: { 'X-ExpoSync-Auth': '1' } }
const listeners = new Set<() => void>()
let session: Session | null = null
let snapshot: Snapshot = { loading: true, account: null }
let refreshInProgress: Promise<Session | null> | undefined
let initialization: Promise<Session | null> | undefined
let generation = 0

function setSession(value: Session | null) {
  session = value
  snapshot = { loading: false, account: value?.account ?? null }
  listeners.forEach(listener => listener())
}

export function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

function withCookieLock<T>(action: () => Promise<T>): Promise<T> {
  return navigator.locks ? navigator.locks.request('exposync-auth-cookie', action) : action()
}

async function refresh() {
  if (!refreshInProgress) {
    const currentGeneration = generation
    refreshInProgress = withCookieLock(async () => {
      if (currentGeneration !== generation) return null
      try {
        const response = await api.post<Session>('/auth/refresh', undefined, cookieRequest)
        if (currentGeneration !== generation) return null
        setSession(response.data)
        return response.data
      } catch (error) {
        if (currentGeneration === generation && axios.isAxiosError(error) && error.response?.status === 401) {
          setSession(null)
        }
        if (snapshot.loading) setSession(null)
        return null
      }
    }).finally(() => { refreshInProgress = undefined })
  }
  return refreshInProgress
}

export async function login(email: string, password: string) {
  const currentGeneration = ++generation
  const result = await withCookieLock(async () => {
    const response = await api.post<Session>('/auth/login', { email, password }, cookieRequest)
    if (currentGeneration !== generation) throw new Error('The login attempt was superseded.')
    setSession(response.data)
    return response.data.account
  })
  return result
}

export async function logout() {
  generation++
  await withCookieLock(() => api.post('/auth/logout', undefined, cookieRequest))
  setSession(null)
}

export async function authorized<T>(method: 'get' | 'post' | 'put' | 'patch' | 'delete', url: string, data?: unknown, responseType?: 'blob'): Promise<T> {
  const original = session
  if (!original) throw new Error('Sign in required')
  const request = (accessToken: string) => api.request<T>({
    method, url, data, responseType, headers: { Authorization: `Bearer ${accessToken}` },
  })
  try {
    return (await request(original.accessToken)).data
  } catch (error) {
    if (!axios.isAxiosError(error) || error.response?.status !== 401 || !session) throw error
    const renewed = session === original ? await refresh() : session
    if (!renewed || renewed.account.id !== original.account.id) throw error
    return (await request(renewed.accessToken)).data
  }
}

export const AuthContext = createContext<Snapshot | null>(null)
export const getSnapshot = () => snapshot

export function initializeSession() {
  initialization ??= refresh()
}

export function refreshSession() {
  return refresh()
}

export function homePortal(roles: Role[]): Portal {
  return (Object.keys(portalRoles) as Portal[]).find(portal =>
    portalRoles[portal].some(role => roles.includes(role))) ?? 'student'
}
