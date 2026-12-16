import { useEffect, useState } from 'react'
import type { Me } from '../api'
import { initial } from '../format'
import { navigate } from '../router'
import { ThemeSwitch, ThemeToggle } from '../theme'

export type View = 'account' | 'connected' | 'apps' | 'users' | 'playground' | 'integrate'

export const TITLES: Record<View, string> = {
  account: 'Account',
  connected: 'Connected apps',
  apps: 'My apps',
  users: 'Users',
  playground: 'Playground',
  integrate: 'Integrate',
}

const PATHS: Record<View, string> = {
  account: '/account',
  connected: '/connected',
  apps: '/apps',
  users: '/users',
  playground: '/playground',
  integrate: '/integrate',
}

export function viewOf(path: string, admin: boolean): View {
  if (path.startsWith('/playground')) return 'playground'
  const found = (Object.keys(PATHS) as View[]).find((v) => path === PATHS[v] || path.startsWith(PATHS[v] + '/'))
  if (!found || (found === 'users' && !admin)) return 'account'
  return found
}

const GROUPS: { label: string; admin?: boolean; items: { id: View; glyph: string; hint: string }[] }[] = [
  {
    label: 'You',
    items: [
      { id: 'account', glyph: '◉', hint: 'Profile and password' },
      { id: 'connected', glyph: '⇄', hint: 'Apps you let in; revoke access' },
    ],
  },
  {
    label: 'Developers',
    items: [
      { id: 'apps', glyph: '▣', hint: 'Register apps: client id, secret, redirect URIs' },
      { id: 'playground', glyph: '▷', hint: 'Sign in with Heimdall and inspect the tokens' },
      { id: 'integrate', glyph: '{}', hint: 'Spring Boot, Express and SPA setup' },
    ],
  },
  { label: 'Admin', admin: true, items: [{ id: 'users', glyph: '⚇', hint: 'Accounts, roles, locks' }] },
]

const KEY = 'heimdall.sidebar'

function initiallyCollapsed() {
  try {
    return localStorage.getItem(KEY) === 'collapsed'
  } catch {
    return false
  }
}

/** Left rail, as in Red Skull and EDS. Collapses to icons with «, Ctrl+B (⌘B) or the [ key. */
export default function Sidebar({ view, me, onSignOut }: { view: View; me: Me; onSignOut: () => void }) {
  const admin = me.role === 'ADMIN'
  const [collapsed, setCollapsed] = useState(initiallyCollapsed)
  const toggle = () =>
    setCollapsed((c) => {
      try {
        localStorage.setItem(KEY, c ? 'expanded' : 'collapsed')
      } catch {
        // storage blocked: the choice lasts for this page only
      }
      return !c
    })

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && !e.altKey && e.key.toLowerCase() === 'b') {
        e.preventDefault()
        toggle()
        return
      }
      const t = e.target as HTMLElement
      if (e.key !== '[' || e.ctrlKey || e.metaKey || e.altKey || t.closest('input, textarea, select, [contenteditable]')) return
      toggle()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  return (
    <aside className={`sidebar ${collapsed ? 'collapsed' : ''}`} aria-label="Sidebar">
      <div className="sb-brand">
        <img src="/favicon.svg" alt="Heimdall" className="sb-logo" width={32} height={32} title={collapsed ? 'Heimdall · identity provider' : undefined} />
        <div className="sb-brand-text">
          <div className="sb-title">Heimdall</div>
          <div className="sb-sub">Identity provider</div>
        </div>
        <button className="icon sb-toggle" onClick={toggle} aria-expanded={!collapsed} aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'} title={`${collapsed ? 'Expand' : 'Collapse'} sidebar (Ctrl+B)`}>
          {collapsed ? '»' : '«'}
        </button>
      </div>

      <div className="sb-groups">
        {GROUPS.filter((g) => admin || !g.admin).map((g) => (
          <div key={g.label} className="sb-group">
            <div className="sb-section">
              <span>{g.label}</span>
            </div>
            <nav className="sb-nav" aria-label={g.label}>
              {g.items.map((n) => (
                <a
                  key={n.id}
                  href={PATHS[n.id]}
                  className={`nav-item ${view === n.id ? 'active' : ''}`}
                  onClick={(e) => {
                    e.preventDefault()
                    navigate(PATHS[n.id])
                  }}
                  title={collapsed ? TITLES[n.id] : n.hint}
                  aria-label={TITLES[n.id]}
                >
                  <span className="nav-glyph">{n.glyph}</span>
                  <span className="nav-label">{TITLES[n.id]}</span>
                </a>
              ))}
            </nav>
          </div>
        ))}
      </div>

      <div className="sb-session">
        <div className="sb-user" title={collapsed ? `${me.displayName} (${me.username})` : undefined}>
          <span className="avatar">{initial(me.displayName)}</span>
          <div className="sb-user-main">
            <div className="sb-user-name">
              {me.displayName}
              {admin && <span className="tag role accent">admin</span>}
            </div>
            <div className="sb-user-cap">{me.username}</div>
          </div>
        </div>
        {collapsed ? <ThemeToggle /> : <ThemeSwitch />}
        <div className="sb-actions single">
          <button className="sb-signout" onClick={onSignOut}>
            Sign out
          </button>
        </div>
      </div>
    </aside>
  )
}
