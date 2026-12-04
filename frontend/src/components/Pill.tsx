// Generic status pill: always icon + text + colour (ADR 0008).
export type Tone = 'ok' | 'warn' | 'danger' | 'neutral'

const TONES: Record<Tone, string> = {
  ok: 'bg-green-50 text-ok border-ok/40',
  warn: 'bg-amber-50 text-warn border-warn/40',
  danger: 'bg-red-50 text-danger border-danger/40',
  neutral: 'bg-slate-100 text-muted border-line',
}

const ICONS: Record<Tone, string> = {
  ok: 'M5 13l4 4L19 7',
  warn: 'M12 7v5l3 2M12 3a9 9 0 100 18 9 9 0 000-18z',
  danger: 'M6 6l12 12M18 6L6 18',
  neutral: 'M5 12h14',
}

export function Pill({ tone, label }: { tone: Tone; label: string }) {
  return (
    <span className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-xs font-medium ${TONES[tone]}`}>
      <svg aria-hidden="true" viewBox="0 0 24 24" className="h-3.5 w-3.5" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
        <path d={ICONS[tone]} />
      </svg>
      {label}
    </span>
  )
}
