import { BrowserRouter, Link, Route, Routes } from 'react-router'
import { AuthProvider } from './context/AuthContext'
import { portalRoles } from './context/authSession'
import type { Portal } from './context/authSession'
import { PortalShell } from './layouts/PortalShell'
import { LoginPage, RegistrationPage } from './pages/auth/AuthPages'
import GoogleCallbackPage from './pages/auth/GoogleCallbackPage'
import EmailVerificationPage from './pages/auth/EmailVerificationPage'
import LandingPage from './pages/public/LandingPage'
import AdminDashboard from './pages/admin/AdminDashboard'

export default function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <Routes>
          <Route path="/" element={<LandingPage />} />
          <Route path="/login" element={<LoginPage />} />
          <Route path="/register" element={<RegistrationPage />} />
          <Route path="/auth/google/callback" element={<GoogleCallbackPage />} />
          <Route path="/verify-email" element={<EmailVerificationPage />} />
          <Route path="/portals/admin/*" element={<AdminDashboard />} />
          {(Object.keys(portalRoles) as Portal[]).filter(portal => portal !== 'admin').map(portal =>
            <Route key={portal} path={`/portals/${portal}`} element={<PortalShell portal={portal} />} />)}
          <Route path="*" element={<main className="p-8"><h1 className="text-2xl">Page unavailable</h1><Link to="/">Return to ExpoSync</Link></main>} />
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  )
}
