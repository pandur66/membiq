import { useState, type FormEvent } from 'react'
import { Alert, Button, TextField } from '../../components/ui'
import { ApiError, errorMessage } from '../../lib/api'
import type { Member } from '../../lib/types'

export type MemberFormValues = {
  membershipNumber: string
  firstName: string
  lastName: string
  email: string
  validFrom: string
  validUntil: string
  externalReference: string
}

export function toFormValues(member?: Member): MemberFormValues {
  return {
    membershipNumber: member?.membershipNumber ?? '',
    firstName: member?.firstName ?? '',
    lastName: member?.lastName ?? '',
    email: member?.email ?? '',
    validFrom: member?.validFrom ?? '',
    validUntil: member?.validUntil ?? '',
    externalReference: member?.externalReference ?? '',
  }
}

/** API body: empty optional strings clear the value; empty dates become JSON null (clear) on edit, absent on create. */
export function toPayload(values: MemberFormValues, editing: boolean) {
  const date = (v: string) => (v ? v : editing ? null : undefined)
  return {
    membershipNumber: values.membershipNumber.trim(),
    firstName: values.firstName.trim(),
    lastName: values.lastName.trim(),
    email: editing ? values.email.trim() : values.email.trim() || undefined,
    validFrom: date(values.validFrom),
    validUntil: date(values.validUntil),
    externalReference: editing ? values.externalReference.trim() : values.externalReference.trim() || undefined,
  }
}

type Props = {
  initial: MemberFormValues
  submitLabel: string
  onSubmit: (values: MemberFormValues) => Promise<void>
  onCancel: () => void
}

export function MemberForm({ initial, submitLabel, onSubmit, onCancel }: Props) {
  const [values, setValues] = useState(initial)
  const [error, setError] = useState<ApiError | string>()
  const [busy, setBusy] = useState(false)

  const set = (key: keyof MemberFormValues) => (e: React.ChangeEvent<HTMLInputElement>) =>
    setValues((v) => ({ ...v, [key]: e.target.value }))

  const fieldError = (field: string) => (error instanceof ApiError ? error.fieldMessage(field) : undefined)
  const duplicate = error instanceof ApiError && error.code === 'DUPLICATE_MEMBERSHIP_NUMBER' ? error.message : undefined
  const general =
    typeof error === 'string' ? error : error instanceof ApiError && !duplicate && error.fieldErrors.length === 0 ? error.message : undefined

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      await onSubmit(values)
    } catch (e) {
      setError(e instanceof ApiError ? e : errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={submit} className="space-y-4" noValidate>
      {general && <Alert>{general}</Alert>}
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="Número de associado" required value={values.membershipNumber} onChange={set('membershipNumber')} error={duplicate ?? fieldError('membershipNumber')} />
        <TextField label="Referência externa" value={values.externalReference} onChange={set('externalReference')} error={fieldError('externalReference')} />
        <TextField label="Primeiro nome" required autoComplete="off" value={values.firstName} onChange={set('firstName')} error={fieldError('firstName')} />
        <TextField label="Apelido" required autoComplete="off" value={values.lastName} onChange={set('lastName')} error={fieldError('lastName')} />
        <TextField label="Email" type="email" autoComplete="off" value={values.email} onChange={set('email')} error={fieldError('email')} hint="Pode ser partilhado por vários associados da mesma família." />
        <div />
        <TextField label="Válido desde" type="date" value={values.validFrom} onChange={set('validFrom')} error={fieldError('validFrom')} />
        <TextField label="Válido até" type="date" value={values.validUntil} onChange={set('validUntil')} error={fieldError('validUntil')} />
      </div>
      <div className="flex gap-3">
        <Button type="submit" disabled={busy || !values.membershipNumber.trim() || !values.firstName.trim() || !values.lastName.trim()}>
          {busy ? 'A guardar…' : submitLabel}
        </Button>
        <Button variant="secondary" onClick={onCancel}>Cancelar</Button>
      </div>
    </form>
  )
}
