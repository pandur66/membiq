import { BrowserRouter, Navigate, Route, Routes } from 'react-router'
import { AppShell } from './components/AppShell'
import { AuthProvider } from './features/auth/AuthContext'
import ForgotPasswordPage from './features/auth/ForgotPasswordPage'
import LoginPage from './features/auth/LoginPage'
import MfaChallengePage from './features/auth/MfaChallengePage'
import MfaEnrolPage from './features/auth/MfaEnrolPage'
import { RequireAuth, RequirePasswordSession } from './features/auth/RequireAuth'
import ResetPasswordPage from './features/auth/ResetPasswordPage'
import ImportPage from './features/imports/ImportPage'
import DeliveriesPage from './features/invitations/DeliveriesPage'
import InvitationsPage from './features/invitations/InvitationsPage'
import ClaimPage from './features/claim/ClaimPage'
import ValidatePage from './features/validation/ValidatePage'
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
            <Route path="/imports" element={<ImportPage />} />
            <Route path="/invitations" element={<InvitationsPage />} />
            <Route path="/deliveries" element={<DeliveriesPage />} />
            <Route path="/organisation" element={<OrganisationPage />} />
            <Route path="/users" element={<UsersPage />} />
          </Route>
        </Route>
        <Route path="*" element={<Navigate to="/members" replace />} />
      </Routes>
    </AuthProvider>
  )
}

/** Public member page (no admin session, no auth context). The token travels in the URL fragment. */
export function ClaimRoutes() {
  return (
    <Routes>
      <Route path="/claim/:organizationSlug" element={<ClaimPage />} />
    </Routes>
  )
}

/** Public partner page behind the QR code (plan D11): no session, no chrome, the token is in the URL fragment. */
export function ValidationRoutes() {
  return (
    <Routes>
      <Route path="/v" element={<ValidatePage />} />
    </Routes>
  )
}

// The SPA lives under /admin (single origin, ADR 0003).
export default function App() {
  // The validation page is exactly /v (not a prefix: /v3/api-docs is the API documentation).
  if (window.location.pathname === '/v' || window.location.pathname === '/v/') {
    return (
      <BrowserRouter>
        <ValidationRoutes />
      </BrowserRouter>
    )
  }
  // The claim page is served from /claim/... (ADR 0003), outside the /admin basename.
  if (window.location.pathname.startsWith('/claim/')) {
    return (
      <BrowserRouter>
        <ClaimRoutes />
      </BrowserRouter>
    )
  }
  return (
    <BrowserRouter basename="/admin">
      <AppRoutes />
    </BrowserRouter>
  )
}
