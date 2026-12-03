import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import type { MembershipStatus } from '../lib/types'
import { StatusBadge } from './StatusBadge'

const LABELS: Record<MembershipStatus, string> = { ACTIVE: 'Ativo', SUSPENDED: 'Suspenso', EXPIRED: 'Expirado', TERMINATED: 'Cessado' }

test.each(Object.entries(LABELS))('%s is shown with text and an icon, not colour alone', (status, label) => {
  const { container } = render(<StatusBadge status={status as MembershipStatus} />)
  expect(screen.getByText(label)).toBeInTheDocument()
  const icon = container.querySelector('svg')
  expect(icon).not.toBeNull()
  expect(icon).toHaveAttribute('aria-hidden', 'true')
})
