import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Alert, Button, Card, TextField } from '../../components/ui'
import { ApiError, apiFetch, errorMessage } from '../../lib/api'
import type { Organisation } from '../../lib/types'

type Values = { name: string; legalName: string; primaryColor: string; contactEmail: string; websiteUrl: string; partnerDirectoryUrl: string; timezone: string }

function toValues(o: Organisation): Values {
  return {
    name: o.name,
    legalName: o.legalName ?? '',
    primaryColor: o.primaryColor,
    contactEmail: o.contactEmail ?? '',
    websiteUrl: o.websiteUrl ?? '',
    partnerDirectoryUrl: o.partnerDirectoryUrl ?? '',
    timezone: o.timezone,
  }
}

export default function OrganisationPage() {
  const [organisation, setOrganisation] = useState<Organisation>()
  const [values, setValues] = useState<Values>()
  const [error, setError] = useState<ApiError | string>()
  const [saved, setSaved] = useState(false)
  const [busy, setBusy] = useState(false)
  const [logoVersion, setLogoVersion] = useState(0)
  const fileInput = useRef<HTMLInputElement>(null)

  useEffect(() => {
    apiFetch<Organisation>('/api/v1/admin/organization')
      .then((o) => {
        setOrganisation(o)
        setValues(toValues(o))
      })
      .catch((e) => setError(errorMessage(e)))
  }, [])

  if (!organisation || !values) {
    return error ? <Alert>{typeof error === 'string' ? error : error.message}</Alert> : <p className="text-muted">A carregar…</p>
  }

  const set = (key: keyof Values) => (e: React.ChangeEvent<HTMLInputElement>) => {
    setSaved(false)
    setValues((v) => (v ? { ...v, [key]: e.target.value } : v))
  }
  const fieldError = (field: string) => (error instanceof ApiError ? error.fieldMessage(field) : undefined)
  const general = typeof error === 'string' ? error : error instanceof ApiError && error.fieldErrors.length === 0 ? error.message : undefined

  async function save(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      const updated = await apiFetch<Organisation>('/api/v1/admin/organization', { method: 'PATCH', json: values })
      setOrganisation(updated)
      setValues(toValues(updated))
      setSaved(true)
    } catch (e) {
      setError(e instanceof ApiError ? e : errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  async function uploadLogo(file: File) {
    setError(undefined)
    const form = new FormData()
    form.append('file', file)
    try {
      setOrganisation(await apiFetch<Organisation>('/api/v1/admin/organization/logo', { method: 'PUT', form }))
      setLogoVersion((v) => v + 1)
    } catch (e) {
      setError(e instanceof ApiError ? e : errorMessage(e))
    } finally {
      if (fileInput.current) fileInput.current.value = ''
    }
  }

  async function removeLogo() {
    setError(undefined)
    try {
      await apiFetch<void>('/api/v1/admin/organization/logo', { method: 'DELETE' })
      setOrganisation({ ...organisation!, hasLogo: false, logoUrl: null })
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="space-y-6">
      <h1 className="text-2xl font-semibold">Organização</h1>
      {general && <Alert>{general}</Alert>}
      {saved && <Alert tone="success">Alterações guardadas.</Alert>}

      <Card>
        <form onSubmit={save} className="space-y-4" noValidate>
          <div className="grid gap-4 sm:grid-cols-2">
            <TextField label="Nome" required value={values.name} onChange={set('name')} error={fieldError('name')} />
            <TextField label="Designação legal" value={values.legalName} onChange={set('legalName')} error={fieldError('legalName')} />
            <TextField label="Email de contacto" type="email" value={values.contactEmail} onChange={set('contactEmail')} error={fieldError('contactEmail')} />
            <TextField label="Sítio web" type="url" placeholder="https://" value={values.websiteUrl} onChange={set('websiteUrl')} error={fieldError('websiteUrl')} />
            <TextField label="Diretório de parceiros" type="url" placeholder="https://" value={values.partnerDirectoryUrl} onChange={set('partnerDirectoryUrl')} error={fieldError('partnerDirectoryUrl')} />
            <TextField label="Fuso horário" value={values.timezone} onChange={set('timezone')} error={fieldError('timezone')} hint="Por exemplo, Europe/Lisbon." />
            <div className="space-y-1">
              <TextField label="Cor principal" value={values.primaryColor} onChange={set('primaryColor')} error={fieldError('primaryColor')} hint="Formato #RRGGBB. Usada no cartão e nas páginas dos associados, não nesta área." />
              <span aria-hidden="true" className="inline-block h-6 w-12 rounded border border-line" style={{ backgroundColor: /^#[0-9a-fA-F]{6}$/.test(values.primaryColor) ? values.primaryColor : 'transparent' }} />
            </div>
          </div>
          <Button type="submit" disabled={busy || !values.name.trim()}>{busy ? 'A guardar…' : 'Guardar alterações'}</Button>
        </form>
      </Card>

      <Card className="space-y-4">
        <h2 className="text-lg font-semibold">Logótipo</h2>
        {organisation.hasLogo && organisation.logoUrl ? (
          <img src={`${organisation.logoUrl}?v=${logoVersion}`} alt={`Logótipo de ${organisation.name}`} className="h-24 w-auto max-w-xs rounded border border-line bg-white object-contain p-2" />
        ) : (
          <p className="text-sm text-muted">Sem logótipo.</p>
        )}
        <div className="space-y-1">
          <label htmlFor="logo-file" className="block text-sm font-medium">Carregar imagem</label>
          <input id="logo-file" ref={fileInput} type="file" accept="image/png,image/jpeg" className="block text-sm" onChange={(e) => e.target.files?.[0] && void uploadLogo(e.target.files[0])} />
          <p className="text-xs text-muted">PNG ou JPEG, até 512 KB, entre 16 e 2000 píxeis.</p>
        </div>
        {organisation.hasLogo && <Button variant="secondary" onClick={() => void removeLogo()}>Remover logótipo</Button>}
      </Card>
    </div>
  )
}
