import { useEffect, useState } from 'react'
import { account, type ConsentInfo } from '../api'
import { errorText, initial } from '../format'
import { ThemeSwitch } from '../theme'

/**
 * "<App> wants to access your Heimdall account". The authorization server sends the browser here with client_id,
 * scope and state; the choice goes back to /oauth2/authorize as a plain form post (the authorization server's own
 * endpoint, protected by the state it issued). openid is always granted with the sign-in itself, so it is shown but
 * not a checkbox.
 */
export default function ConsentPage({ me }: { me: { username: string; displayName: string } }) {
  const params = new URLSearchParams(window.location.search)
  const clientId = params.get('client_id') ?? ''
  const state = params.get('state') ?? ''
  const scope = params.get('scope') ?? ''
  const [info, setInfo] = useState<ConsentInfo | null>(null)
  const [error, setError] = useState('')
  const [chosen, setChosen] = useState<Record<string, boolean>>({})

  useEffect(() => {
    account
      .consent(clientId, scope)
      .then((i) => {
        setInfo(i)
        setChosen(Object.fromEntries(i.scopes.filter((s) => s.scope !== 'openid').map((s) => [s.scope, true])))
      })
      .catch((e) => setError(errorText(e)))
  }, [clientId, scope])

  return (
    <div className="login-screen">
      <ThemeSwitch className="login-theme" />
      <form className="login-card card consent-card" method="post" action="/oauth2/authorize">
        <input type="hidden" name="client_id" value={clientId} />
        <input type="hidden" name="state" value={state} />
        <div className="consent-apps" aria-hidden>
          <span className="avatar big">{initial(info?.clientName ?? clientId)}</span>
          <span className="consent-link">⟷</span>
          <img src="/favicon.svg" alt="" width={44} height={44} />
        </div>
        {error && <div className="banner bad">{error}</div>}
        {info && (
          <>
            <div>
              <h1 className="login-title consent-title">
                <b>{info.clientName}</b> wants to access your Heimdall account
              </h1>
              <div className="muted small">
                Signed in as <b>{me.displayName}</b> ({me.username})
              </div>
            </div>
            {info.description && <p className="muted small login-note">{info.description}</p>}
            <div className="consent-scopes">
              <div className="muted small">This will allow {info.clientName} to:</div>
              {info.scopes.map((s) =>
                s.scope === 'openid' ? (
                  <div key={s.scope} className="consent-scope fixed">
                    <span className="consent-check">✓</span>
                    <span>{s.description}</span>
                  </div>
                ) : (
                  <label key={s.scope} className="consent-scope">
                    <input type="checkbox" name="scope" value={s.scope} checked={!!chosen[s.scope]} onChange={(e) => setChosen({ ...chosen, [s.scope]: e.target.checked })} />
                    <span>
                      {s.description}
                      <code className="consent-code">{s.scope}</code>
                      {s.alreadyGranted && <span className="tag">allowed before</span>}
                    </span>
                  </label>
                ),
              )}
            </div>
            <p className="muted small login-note">
              Registered by <b>{info.registeredBy}</b>
              {info.homepage && (
                <>
                  {' · '}
                  <a href={info.homepage} target="_blank" rel="noreferrer">
                    {info.homepage}
                  </a>
                </>
              )}
              . You can take this access back at any time under Connected apps.
            </p>
            <div className="consent-actions">
              <button type="button" onClick={() => deny(clientId, state)}>
                Cancel
              </button>
              <button type="submit" className="primary">
                Allow
              </button>
            </div>
          </>
        )}
        {!info && !error && <p className="muted">loading…</p>}
      </form>
    </div>
  )
}

/** Cancel: the same post without any scope, so the app gets error=access_denied. */
function deny(clientId: string, state: string) {
  const form = document.createElement('form')
  form.method = 'post'
  form.action = '/oauth2/authorize'
  for (const [name, value] of [['client_id', clientId], ['state', state]]) {
    const input = document.createElement('input')
    input.type = 'hidden'
    input.name = name
    input.value = value
    form.append(input)
  }
  document.body.append(form)
  form.submit()
}
