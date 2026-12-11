import { useEffect, useState } from 'react'
import { api } from '../../services/api'

export const field = 'mt-1 w-full rounded border border-slate-300 bg-white px-3 py-2 text-slate-900'
export const action = 'rounded bg-teal-700 px-4 py-2 font-semibold text-white hover:bg-teal-800 disabled:opacity-50'
export const documentTypes = '.pdf,.jpg,.jpeg,.png,application/pdf,image/jpeg,image/png'

export type GoogleStatus = { enabled: boolean; browserOrigin: string }
export type GoogleAvailability = { loading: boolean; status: GoogleStatus | null }

export function useGoogleAvailability(): GoogleAvailability {
  const [availability, setAvailability] = useState<GoogleAvailability>({ loading: true, status: null })
  useEffect(() => {
    const controller = new AbortController()
    api.get<GoogleStatus>('/auth/google/status', { signal: controller.signal })
      .then(({ data }) => setAvailability({ loading: false, status: data }))
      .catch(() => { if (!controller.signal.aborted) setAvailability({ loading: false, status: null }) })
    return () => controller.abort()
  }, [])
  return availability
}

export async function beginGoogleFlow(path: string, body?: object) {
  const { data } = await api.post<{ authorizationUrl: string }>(path, body ?? {})
  const target = new URL(data.authorizationUrl, window.location.origin)
  if (target.origin !== window.location.origin
    || target.pathname !== '/api/v1/oauth2/authorization/google'
    || target.search || target.hash) {
    throw new Error('Invalid Google authorization destination.')
  }
  window.location.assign(target.href)
}
