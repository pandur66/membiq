import { NavLink, Outlet, useNavigate } from 'react-router'
import { useAuth } from '../features/auth/AuthContext'
import { Button } from './ui'

const NAV = [
  { to: '/members', label: 'Associados' },
  { to: '/imports', label: 'Importar' },
  { to: '/invitations', label: 'Convites' },
  { to: '/deliveries', label: 'Envios' },
  { to: '/organisation', label: 'Organização' },
  { to: '/users', label: 'Utilizadores' },
]

export function AppShell() {
  const { session, logout } = useAuth()
  const navigate = useNavigate()
  return (
    <div className="min-h-screen">
      <header className="border-b border-line bg-white">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center gap-6 px-6 py-3">
          <div>
            <p className="font-display text-lg font-semibold text-accent">Membiq</p>
            {session.organizationName && <p className="text-xs text-muted">{session.organizationName}</p>}
          </div>
          <nav aria-label="Principal" className="flex gap-1">
            {NAV.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  `rounded-md px-3 py-2 text-sm font-medium ${isActive ? 'bg-accent-soft text-accent-strong' : 'text-ink hover:bg-surface'}`
                }
              >
                {item.label}
              </NavLink>
            ))}
          </nav>
          <div className="ml-auto flex items-center gap-3 text-sm">
            <span className="text-muted">{session.displayName}</span>
            <Button variant="secondary" onClick={() => void logout().then(() => navigate('/login'))}>
              Terminar sessão
            </Button>
          </div>
        </div>
      </header>
      <main className="mx-auto max-w-6xl p-6">
        <Outlet />
      </main>
    </div>
  )
}
