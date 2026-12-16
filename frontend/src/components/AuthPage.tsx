import { useEffect, useRef, useState, type FormEvent } from 'react'
import { auth, type DevAccount } from '../api'
import { errorText } from '../format'
import { navigate } from '../router'
import { ThemeSwitch } from '../theme'

/**
 * Sign in or create an account. After either, the browser goes where the server says: back into an app's pending
 * "Sign in with Heimdall" (consent or straight back to the app), or to the account pages.
 */
export default function AuthPage({ mode, notice }: { mode: 'login' | 'signup'; notice?: string }) {
  const [login, setLogin] = useState('')
  const [email, setEmail] = useState('')
  const [displayName, setDisplayName] = useState('')
  // Passwords are read from the field only at submit, never kept in React state, and cleared right away.
  const passwordRef = useRef<HTMLInputElement>(null)
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)
  const [devAccounts, setDevAccounts] = useState<DevAccount[]>([])
  const [signupEnabled, setSignupEnabled] = useState(false)

  useEffect(() => {
    auth.devAccounts().then(setDevAccounts)
    auth.config().then((c) => setSignupEnabled(c.signupEnabled)).catch(() => undefined)
  }, [])

  async function go(action: () => Promise<{ next: string }>) {
    setPending(true)
    setError('')
    try {
      const { next } = await action()
      // A full page load: "next" may be the authorization server's /oauth2/authorize, not a UI page.
      window.location.assign(next || '/')
    } catch (err) {
      setError(errorText(err))
      setPending(false)
    }
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const field = passwordRef.current
    const secret = field?.value ?? ''
    if (field) field.value = ''
    if (mode === 'login') void go(() => auth.login(login.trim(), secret))
    else void go(() => auth.signup(login.trim(), email.trim(), displayName.trim(), secret))
  }

  const signup = mode === 'signup'
  return (
    <div className="login-screen">
      <ThemeSwitch className="login-theme" />
      <form className="login-card card" onSubmit={submit} aria-labelledby="login-title">
        <div className="login-brand">
          <img src="/favicon.svg" alt="" width={40} height={40} />
          <div>
            <h1 id="login-title" className="login-title">
              {signup ? 'Create your Heimdall account' : 'Sign in with Heimdall'}
            </h1>
            <div className="muted small">One account for every app that offers "Sign in with Heimdall"</div>
          </div>
        </div>
        {notice && !error && <div className="banner warn">{notice}</div>}
        {error && (
          <div role="alert" className="banner bad">
            {error}
          </div>
        )}
        {signup ? (
          <>
            <label className="field">
              <span>Name</span>
              <input value={displayName} onChange={(e) => setDisplayName(e.target.value)} autoComplete="name" required maxLength={100} autoFocus disabled={pending} />
            </label>
            <label className="field">
              <span>Username <span className="hint">3-40: a-z 0-9 . _ -</span></span>
              <input value={login} onChange={(e) => setLogin(e.target.value.toLowerCase())} autoComplete="username" autoCapitalize="none" spellCheck={false} required pattern="[a-z0-9][a-z0-9._\-]{2,39}" disabled={pending} />
            </label>
            <label className="field">
              <span>Email</span>
              <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" required disabled={pending} />
            </label>
          </>
        ) : (
          <label className="field">
            <span>Username or email</span>
            <input value={login} onChange={(e) => setLogin(e.target.value)} autoComplete="username" autoCapitalize="none" spellCheck={false} required autoFocus disabled={pending} />
          </label>
        )}
        <label className="field">
          <span>Password {signup && <span className="hint">at least 10 characters</span>}</span>
          <input type="password" ref={passwordRef} autoComplete={signup ? 'new-password' : 'current-password'} required minLength={signup ? 10 : undefined} disabled={pending} />
        </label>
        <button className="primary" type="submit" disabled={pending}>
          {pending ? (signup ? 'Creating…' : 'Signing in…') : signup ? 'Create account' : 'Sign in'}
        </button>
        {signupEnabled && (
          <p className="muted small login-note">
            {signup ? 'Have an account? ' : 'No account yet? '}
            <a href={signup ? '/login' : '/signup'} onClick={(e) => { e.preventDefault(); setError(''); navigate(signup ? '/login' : '/signup', true) }}>
              {signup ? 'Sign in' : 'Create one'}
            </a>
          </p>
        )}
        {!signup && <p className="muted small login-note">Five wrong passwords lock an account for 15 minutes.</p>}
        {!signup && devAccounts.length > 0 && (
          <div className="dev-login">
            <div className="dev-login-head">
              <span className="tag accent">dev</span>
              <span className="muted small">Quick login · HEIMDALL_DEV_LOGIN is on</span>
            </div>
            {devAccounts.map((a) => (
              <button type="button" className="dev-account" key={a.username} disabled={pending} onClick={() => { setLogin(a.username); void go(() => auth.login(a.username, a.password)) }}>
                <span className="avatar small">{a.username.slice(0, 1).toUpperCase()}</span>
                <span className="dev-cred">
                  <span>
                    <b>{a.username}</b>
                    <span className={`tag role ${a.role === 'admin' ? 'accent' : ''}`}>{a.role}</span>
                  </span>
                  <code className="dev-login-pass">{a.password}</code>
                </span>
                <span className="dev-go">→</span>
              </button>
            ))}
            <p className="muted small login-note">Development only: never turn this on where others can reach Heimdall.</p>
          </div>
        )}
      </form>
    </div>
  )
}
