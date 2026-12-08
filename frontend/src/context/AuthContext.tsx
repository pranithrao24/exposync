import { useEffect, useSyncExternalStore } from 'react'
import type { ReactNode } from 'react'
import { AuthContext, getSnapshot, initializeSession, subscribe } from './authSession'

export function AuthProvider({ children }: { children: ReactNode }) {
  const state = useSyncExternalStore(subscribe, getSnapshot)
  useEffect(() => { initializeSession() }, [])
  return <AuthContext.Provider value={state}>{children}</AuthContext.Provider>
}
