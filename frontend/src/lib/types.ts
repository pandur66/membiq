export type Role = 'OWNER' | 'ADMIN'

export type MfaState = 'NOT_REQUIRED' | 'ENROLMENT_REQUIRED' | 'CHALLENGE_REQUIRED' | 'VERIFIED'

export type Session = {
  authenticated: boolean
  displayName: string | null
  email: string | null
  role: Role | null
  organizationName: string | null
  mfa: MfaState | null
}

export type MembershipStatus = 'ACTIVE' | 'SUSPENDED' | 'EXPIRED' | 'TERMINATED'

export type Member = {
  id: string
  membershipNumber: string
  firstName: string
  lastName: string
  email: string | null
  status: MembershipStatus
  validFrom: string | null
  validUntil: string | null
  externalReference: string | null
  createdAt: string
  updatedAt: string
}

export type MemberEvent = {
  id: string
  eventType: 'MEMBER_CREATED' | 'STATUS_CHANGED'
  previousStatus: string | null
  newStatus: string
  reason: string | null
  performedBy: string | null
  createdAt: string
}

export type Page<T> = {
  items: T[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export type Organisation = {
  id: string
  name: string
  legalName: string | null
  slug: string
  primaryColor: string
  contactEmail: string | null
  websiteUrl: string | null
  partnerDirectoryUrl: string | null
  timezone: string
  hasLogo: boolean
  logoUrl: string | null
}

export type OrgUser = {
  userId: string
  email: string
  displayName: string
  role: Role
  status: 'ACTIVE' | 'DISABLED'
  mfaEnabled: boolean
}

export type ImportMode = 'CREATE_ONLY' | 'UPDATE_MATCHING'
export type ImportDelimiter = 'AUTO' | 'COMMA' | 'SEMICOLON'

export type ImportIssue = { row: number; field: string | null; code: string; message: string }

export type ImportRow = {
  row: number
  action: 'CREATE' | 'UPDATE' | 'UNCHANGED'
  membershipNumber: string
  firstName: string
  lastName: string
  status: MembershipStatus | null
  changedFields: string[]
}

export type ImportView = {
  id: string
  filename: string
  mode: ImportMode
  status: 'PREVIEWED' | 'COMMITTING' | 'COMPLETED' | 'FAILED'
  totalRows: number
  acceptedRows: number
  rejectedRows: number
  createRows: number
  updateRows: number
  unchangedRows: number
  defaultedStatusRows: number
  createdAt: string
  expiresAt: string
  completedAt: string | null
  errors: ImportIssue[]
  warnings: ImportIssue[]
  rows: ImportRow[]
}

export type InvitationState = 'NOT_INVITED' | 'QUEUED' | 'PENDING' | 'CONSUMED' | 'EXPIRED' | 'REVOKED' | 'FAILED'

export type InvitationRow = {
  memberId: string
  membershipNumber: string
  firstName: string
  lastName: string
  memberStatus: MembershipStatus
  hasEmail: boolean
  state: InvitationState
  expiresAt: string | null
  lastSentAt: string | null
}

export type InvitationSkipReason = 'NOT_FOUND' | 'NOT_ACTIVE' | 'NO_EMAIL' | 'ALREADY_QUEUED'

export type InvitationResult = { queued: number; skipped: { memberId: string; reason: InvitationSkipReason }[] }

export type OutboxStatus = 'QUEUED' | 'PROCESSING' | 'COMPLETED' | 'FAILED'

export type OutboxItem = {
  id: string
  memberId: string
  membershipNumber: string
  memberName: string
  template: 'MEMBER_INVITATION' | 'MEMBER_NEW_LINK'
  status: OutboxStatus
  attemptCount: number
  lastErrorCode: string | null
  createdAt: string
  availableAt: string
  completedAt: string | null
  attempts: { attemptNo: number; outcome: 'SENT' | 'FAILED_TRANSIENT' | 'FAILED_PERMANENT'; errorCode: string | null; createdAt: string }[]
}

export type ClaimPreview = {
  organizationName: string
  primaryColor: string
  memberDisplayName: string
  membershipNumberMasked: string
  validUntil: string | null
  sessionExpiresAt: string
}
