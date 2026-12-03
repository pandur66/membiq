import { BrowserRouter, Navigate, Route, Routes } from 'react-router'
import { AppShell } from './components/AppShell'
import { AuthProvider } from './features/auth/AuthContext'
import ForgotPasswordPage from './features/auth/ForgotPasswordPage'
import LoginPage from './features/auth/LoginPage'
import MfaChallengePage from './features/auth/MfaChallengePage'
import MfaEnrolPage from './features/auth/MfaEnrolPage'
import { RequireAuth, RequirePasswordSession } from './features/auth/RequireAuth'
import ResetPasswordPage from './features/auth/ResetPasswordPage'
import MemberCreatePage from './features/members/MemberCreatePage'
import MemberDetailPage from './features/members/MemberDetailPage'
import MembersPage from './features/members/MembersPage'
import OrganisationPage from './features/organisation/OrganisationPage'
import UsersPage from './features/users/UsersPage'

/** Routes without the router, so tests can mount them in a MemoryRouter. */
export function AppRoutes() {
  return (
    <AuthProvider>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/forgot-password" element={<ForgotPasswordPage />} />
        <Route path="/reset-password" element={<ResetPasswordPage />} />
        <Route element={<RequirePasswordSession />}>
          <Route path="/mfa" element={<MfaChallengePage />} />
          <Route path="/mfa/enrol" element={<MfaEnrolPage />} />
        </Route>
        <Route element={<RequireAuth />}>
          <Route element={<AppShell />}>
            <Route path="/members" element={<MembersPage />} />
            <Route path="/members/new" element={<MemberCreatePage />} />
            <Route path="/members/:memberId" element={<MemberDetailPage />} />
            <Route path="/organisation" element={<OrganisationPage />} />
            <Route path="/users" element={<UsersPage />} />
          </Route>
        </Route>
        <Route path="*" element={<Navigate to="/members" replace />} />
      </Routes>
    </AuthProvider>
  )
}

// The SPA lives under /admin (single origin, ADR 0003).
export default function App() {
  return (
    <BrowserRouter basename="/admin">
      <AppRoutes />
    </BrowserRouter>
  )
}
