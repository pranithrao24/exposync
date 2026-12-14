import { lazy } from 'react'
import { BrowserRouter, Link, Route, Routes } from 'react-router'
import { RouteLoadGuard } from './components/RouteLoadGuard'
import { AuthProvider } from './context/AuthContext'
import { ThemeProvider } from './context/ThemeContext'
import { ToastProvider } from './context/ToastContext'
import LandingPage from './pages/public/LandingPage'

const LoginPage = lazy(() =>
  import('./pages/auth/AuthPages').then(module => ({ default: module.LoginPage })),
)
const RegistrationPage = lazy(() =>
  import('./pages/auth/AuthPages').then(module => ({ default: module.RegistrationPage })),
)
const GoogleCallbackPage = lazy(() => import('./pages/auth/GoogleCallbackPage'))
const EmailVerificationPage = lazy(() => import('./pages/auth/EmailVerificationPage'))
const FacultyInvitationPage = lazy(() => import('./pages/auth/FacultyInvitationPage'))
const IndustryInvitationPage = lazy(() => import('./pages/auth/IndustryInvitationPage'))
const ApplicationPage = lazy(() => import('./pages/auth/ApplicationPage'))
const CertificateVerificationPage = lazy(() => import('./pages/public/CertificateVerificationPage'))
const SharedPassportPage = lazy(() => import('./pages/public/SharedPassportPage'))

const AdminDashboard = lazy(() => import('./pages/admin/AdminDashboard'))
const CollegeDashboard = lazy(() => import('./pages/college/CollegeDashboard'))
const IndustryDashboard = lazy(() => import('./pages/industry/IndustryDashboard'))
const StudentDashboard = lazy(() => import('./pages/student/StudentDashboard'))

export default function App() {
  return (
    <ThemeProvider>
      <ToastProvider>
        <BrowserRouter>
        <AuthProvider>
        <RouteLoadGuard label="Loading ExpoSync…">
          <Routes>
            <Route path="/" element={<LandingPage />} />
            <Route path="/login" element={<LoginPage />} />
            <Route path="/register" element={<RegistrationPage />} />
            <Route path="/auth/google/callback" element={<GoogleCallbackPage />} />
            <Route path="/verify-email" element={<EmailVerificationPage />} />
            <Route path="/faculty-invite" element={<FacultyInvitationPage />} />
            <Route path="/industry-invite" element={<IndustryInvitationPage />} />
            <Route path="/application" element={<ApplicationPage />} />
            <Route path="/verify-certificate" element={<CertificateVerificationPage />} />
            <Route path="/shared-passport" element={<SharedPassportPage />} />
            <Route path="/portals/admin/*" element={<AdminDashboard />} />
            <Route path="/portals/college/*" element={<CollegeDashboard />} />
            <Route path="/portals/industry/*" element={<IndustryDashboard />} />
            <Route path="/portals/student/*" element={<StudentDashboard />} />
            <Route
              path="*"
              element={
                <main className="p-8">
                  <h1 className="text-2xl">Page unavailable</h1>
                  <Link to="/">Return to ExpoSync</Link>
                </main>
              }
            />
          </Routes>
        </RouteLoadGuard>
        </AuthProvider>
        </BrowserRouter>
      </ToastProvider>
    </ThemeProvider>
  )
}
