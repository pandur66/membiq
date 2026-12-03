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
