import { useCallback, useEffect, useState } from 'react'
import { auth, SIGNED_OUT, type Me } from './api'
import { navigate, usePath } from './router'
import AuthPage from './components/AuthPage'
import ChoosePage from './components/ChoosePage'
import ConsentPage from './components/ConsentPage'
import Sidebar, { TITLES, viewOf, type View } from './components/Sidebar'
import { AccountView, ConnectedView } from './components/AccountView'
import AppsView from './components/AppsView'
import UsersView from './components/UsersView'
import UserMenu from './components/UserMenu'
import PlaygroundView from './components/PlaygroundView'
import IntegrateView from './components/IntegrateView'
import { Toast, type Notify } from './components/ui'
import AboutButton from './components/About'

/**
 * Pages: /login and /signup (anyone), /choose and /consent (during an app's sign-in), and the signed-in console: account,
 * connected apps, my apps, users (admin), playground and integration guide.
 */
export default function App() {
  const path = usePath()
  const [me, setMe] = useState<Me | null | undefined>(undefined)
  const [notice, setNotice] = useState<string>()

  const reload = useCallback(() => auth.me().then(setMe).catch(() => setMe(null)), [])
  useEffect(() => {
    void reload()
    const signedOut = () => {
      setMe(null)
      setNotice('Your session ended. Please sign in again.')
    }
    window.addEventListener(SIGNED_OUT, signedOut)
    return () => window.removeEventListener(SIGNED_OUT, signedOut)
  }, [reload])

  if (me === undefined)
    return (
      <div className="login-screen">
        <p className="muted">
          connecting<span className="cursor" />
        </p>
      </div>
    )
  if (path === '/signup' && !me) return <AuthPage mode="signup" />
  if (!me) return <AuthPage mode="login" notice={notice} />
  if (path === '/consent') return <ConsentPage me={me} />
  if (path === '/choose') return <ChoosePage me={me} />
  if (path === '/login' || path === '/signup') {
    navigate('/', true)
    return null
  }
  return (
    <Console
      me={me}
      path={path}
      onMe={setMe}
      onSignOut={() => {
        void auth.logout().finally(() => {
          setNotice(undefined)
          setMe(null)
          navigate('/login', true)
        })
      }}
    />
  )
}

function Console({ me, path, onMe, onSignOut }: { me: Me; path: string; onMe: (m: Me) => void; onSignOut: () => void }) {
  const admin = me.role === 'ADMIN'
  const view: View = viewOf(path, admin)
  const [toast, setToast] = useState<{ message: string; tone: 'ok' | 'bad' } | null>(null)
  const notify: Notify = useCallback((message, tone = 'ok') => setToast({ message, tone }), [])

  return (
    <div className="shell">
      <Sidebar view={view} me={me} />
      <main className="workspace">
        <header className="topbar">
          <div className="crumbs">
            <h1>{TITLES[view]}</h1>
          </div>
          <span className="muted small">{SUBTITLES[view]}</span>
          <AboutButton />
          <UserMenu me={me} onSignOut={onSignOut} />
        </header>
        <div className="scroll-area">
          {view === 'account' && <AccountView me={me} onMe={onMe} notify={notify} />}
          {view === 'connected' && <ConnectedView notify={notify} />}
          {view === 'apps' && <AppsView me={me} notify={notify} />}
          {view === 'users' && admin && <UsersView me={me} notify={notify} />}
          {view === 'playground' && <PlaygroundView notify={notify} />}
          {view === 'integrate' && <IntegrateView />}
        </div>
        <footer className="statusbar">
          <span className="seg">
            <span className="dot small ok" /> {window.location.host}
          </span>
          <span className="seg">OpenID Connect · OAuth 2.1</span>
          <span className="seg" title="Your account id: the subject (sub) every app receives">
            sub <code>{me.id}</code>
          </span>
        </footer>
      </main>
      {toast && <Toast message={toast.message} tone={toast.tone} onClose={() => setToast(null)} />}
    </div>
  )
}

const SUBTITLES: Record<View, string> = {
  account: 'Your profile and password',
  connected: 'Apps you signed in to with Heimdall, and what they may see',
  apps: 'Register apps that offer "Sign in with Heimdall"',
  users: 'Every Heimdall account',
  playground: 'Try the whole sign-in round trip and look at the tokens',
  integrate: 'Add "Sign in with Heimdall" to your app',
}
