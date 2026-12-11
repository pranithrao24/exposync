import axios from 'axios'

export function buildApiQuery(
  params: Record<string, string | number | boolean | undefined | null>,
): string {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && String(value) !== '') {
      query.set(key, String(value))
    }
  }
  const encoded = query.toString()
  return encoded ? `?${encoded}` : ''
}

export function isServiceUnavailableError(failure: unknown): boolean {
  return axios.isAxiosError(failure) && (failure.response?.status === 404 || failure.response?.status === 501)
}

export function formatApiError(failure: unknown, fallback: string): string {
  if (!axios.isAxiosError(failure)) {
    return failure instanceof Error && failure.message ? failure.message : fallback
  }
  const status = failure.response?.status
  const serverMessage =
    typeof failure.response?.data === 'object' &&
    failure.response?.data !== null &&
    'message' in failure.response.data &&
    typeof (failure.response.data as { message?: unknown }).message === 'string'
      ? (failure.response.data as { message: string }).message
      : null

  if (serverMessage) return serverMessage
  if (status === 400) return 'Check the submitted details and try again.'
  if (status === 401) return 'Your session has expired. Sign in again to continue.'
  if (status === 403) return 'Your account role or institution scope does not permit this action.'
  if (status === 404) return 'The requested record was not found or is outside your institution scope.'
  if (status === 409) return 'This request conflicts with current capacity, status rules, or an existing record.'
  if (status === 503) return 'The backend service or external provider is currently unavailable.'
  if (!failure.response) return 'ExpoSync backend could not be reached. Check connectivity and try again.'
  return fallback
}
