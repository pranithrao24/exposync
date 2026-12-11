import { useContext } from 'react'
import { AuthContext, login, logout, refreshSession } from './authSession'

export function useAuth() {
  const state = useContext(AuthContext)
  if (!state) throw new Error('AuthProvider is required')
  return { ...state, login, logout, refreshSession }
}
