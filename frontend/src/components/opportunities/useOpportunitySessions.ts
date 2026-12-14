import { useEffect, useRef, useState } from 'react'
import { getPublishedOpportunityDetails } from '../../services/opportunityService'
import { resolveOpportunitySessionFetchState } from '../../types/opportunity'
import type { Opportunity, OpportunitySession } from '../../types/opportunity'

export type OpportunitySessionsState = {
  sessions: OpportunitySession[]
  loading: boolean
  error: string
  retry: () => void
}

export function useOpportunitySessions(
  audience: 'student' | 'college',
  selectedOpportunity: Opportunity | null,
  initialSessions: OpportunitySession[],
): OpportunitySessionsState {
  const opportunityId = selectedOpportunity?.id ?? null
  const [retryCount, setRetryCount] = useState(0)
  const [fetchState, setFetchState] = useState<{
    key: string
    sessions: OpportunitySession[]
    error: string
  } | null>(null)
  const requestSeqRef = useRef(0)

  const hasInitialSessions = Boolean(
    opportunityId !== null
    && initialSessions.length > 0
    && initialSessions.every(item => item.opportunityId === opportunityId),
  )

  const currentKey = opportunityId !== null && !hasInitialSessions ? `${opportunityId}:${retryCount}` : null

  useEffect(() => {
    if (opportunityId === null || currentKey === null) return

    let active = true
    const requestId = ++requestSeqRef.current

    getPublishedOpportunityDetails(audience, opportunityId)
      .then(response => {
        if (!resolveOpportunitySessionFetchState({ requestId, latestRequestId: requestSeqRef.current, active })) {
          return
        }
        if (response.status === 'available') {
          setFetchState({ key: currentKey, sessions: response.data.sessions, error: '' })
        } else {
          setFetchState({ key: currentKey, sessions: [], error: response.reason })
        }
      })
      .catch(() => {
        if (!resolveOpportunitySessionFetchState({ requestId, latestRequestId: requestSeqRef.current, active })) {
          return
        }
        setFetchState({
          key: currentKey,
          sessions: [],
          error: 'Could not load scheduled sessions for this opportunity. Retry to continue.',
        })
      })

    return () => {
      active = false
    }
  }, [audience, currentKey, opportunityId])

  const resolved = currentKey !== null && fetchState?.key === currentKey ? fetchState : null
  const loading = currentKey !== null && resolved === null
  const error = resolved?.error ?? ''
  const sessions = opportunityId === null
    ? []
    : hasInitialSessions
      ? initialSessions
      : resolved?.sessions ?? []

  return {
    sessions,
    loading,
    error,
    retry: () => setRetryCount(count => count + 1),
  }
}
