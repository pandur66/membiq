import type { MembershipStatus } from '../lib/types'

// Status is never conveyed by colour alone: every state has an icon and a text label (ADR 0008).
const STATUS: Record<MembershipStatus, { label: string; style: string; icon: string }> = {
  ACTIVE: { label: 'Ativo', style: 'bg-green-50 text-ok border-ok/40', icon: 'M5 13l4 4L19 7' },
  SUSPENDED: { label: 'Suspenso', style: 'bg-amber-50 text-warn border-warn/40', icon: 'M8 6v12M16 6v12' },
  EXPIRED: { label: 'Expirado', style: 'bg-slate-100 text-muted border-line', icon: 'M12 7v5l3 2M12 3a9 9 0 100 18 9 9 0 000-18z' },
  TERMINATED: { label: 'Cessado', style: 'bg-red-50 text-danger border-danger/40', icon: 'M6 6l12 12M18 6L6 18' },
}

export function statusLabel(status: MembershipStatus): string {
  return STATUS[status].label
}

export function StatusBadge({ status }: { status: MembershipStatus }) {
  const { label, style, icon } = STATUS[status]
  return (
    <span className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-xs font-medium ${style}`}>
      <svg aria-hidden="true" viewBox="0 0 24 24" className="h-3.5 w-3.5" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
        <path d={icon} />
      </svg>
      {label}
    </span>
  )
}
