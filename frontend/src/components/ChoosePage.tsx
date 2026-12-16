import { useEffect, useState } from 'react'
import { account, type ChooserInfo, type Me } from '../api'
import { errorText, initial } from '../format'
import { ThemeSwitch } from '../theme'

/**
 * "Choose an account to continue to <App>", like Google's account chooser. An app sent a browser that is already
 * signed in at Heimdall; instead of signing it in silently, Heimdall asks: continue as this person, or use another
 * account (sign out here, then the app's request shows the sign-in page).
 */
export default function ChoosePage({ me }: { me: Me }) {
  const next = new URLSearchParams(window.location.search).get('continue') ?? ''
  const [info, setInfo] = useState<ChooserInfo | null>(null)
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)

  useEffect(() => {
    account
      .chooser(next)
      .then(setInfo)
      .catch((e) => setError(errorText(e)))
  }, [next])

  async function go(call: (next: string) => Promise<{ next: string }>) {
    setPending(true)
    setError('')
    try {
      const { next: url } = await call(next)
      // A full page load: the authorization server takes it from here.
      window.location.assign(url)
    } catch (e) {
      setError(errorText(e))
      setPending(false)
    }
  }

  return (
    <div className="login-screen">
      <ThemeSwitch className="login-theme" />
      <div className="login-card card consent-card">
        <div className="consent-apps" aria-hidden>
          <span className="avatar big">{initial(info?.clientName ?? '?')}</span>
          <span className="consent-link">⟷</span>
          <img src="/favicon.svg" alt="" width={44} height={44} />
        </div>
        {error && <div className="banner bad">{error}</div>}
        {info && (
          <>
            <div>
              <h1 className="login-title consent-title">Choose an account</h1>
              <div className="muted small">
                to continue to <b className="accent-text">{info.clientName}</b>
              </div>
            </div>
            <div className="chooser-list">
              <button type="button" className="chooser-account" disabled={pending} onClick={() => go(account.choose)} autoFocus>
                <span className="avatar">{initial(me.displayName || me.username)}</span>
                <span className="chooser-who">
                  <b>{me.displayName || me.username}</b>
                  <span className="muted small">{me.email || me.username}</span>
                </span>
                <span className="chooser-go">Continue →</span>
              </button>
              <button type="button" className="chooser-account other" disabled={pending} onClick={() => go(account.chooseOther)}>
                <span className="avatar ghost">+</span>
                <span className="chooser-who">
                  <b>Use another account</b>
                  <span className="muted small">signs you out of Heimdall here first</span>
                </span>
              </button>
            </div>
            <p className="muted small login-note">
              Continuing signs you in to {info.clientName} with this Heimdall account
              {info.homepage && (
                <>
                  {' ('}
                  <a href={info.homepage} target="_blank" rel="noreferrer">
                    {info.homepage}
                  </a>
                  {')'}
                </>
              )}
              .
            </p>
          </>
        )}
        {!info && !error && <p className="muted">loading…</p>}
      </div>
    </div>
  )
}
