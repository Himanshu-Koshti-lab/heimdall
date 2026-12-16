import { useEffect, useRef, useState } from 'react'
import { errorText } from '../format'
import { navigate } from '../router'
import { JsonView, type Notify } from './ui'

/**
 * A real "Sign in with Heimdall" round trip from the browser, as any single-page app would do it: the built-in
 * public client heimdall-playground, authorization code + PKCE (S256), then /oauth2/token and /userinfo. Nothing
 * here uses Heimdall's own session API.
 */
const CLIENT_ID = 'heimdall-playground'
const PENDING = 'heimdall.playground.pending'
const RESULT = 'heimdall.playground.result'

interface Result {
  tokens: Record<string, unknown>
  idClaims: Record<string, unknown> | null
  accessClaims: Record<string, unknown> | null
  userinfo: unknown
  at: string
}

const b64url = (bytes: Uint8Array) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
const random = (n = 32) => b64url(crypto.getRandomValues(new Uint8Array(n)))
const claims = (jwt: unknown): Record<string, unknown> | null => {
  if (typeof jwt !== 'string' || jwt.split('.').length !== 3) return null
  const part = jwt.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
  return JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(part), (c) => c.charCodeAt(0))))
}

export default function PlaygroundView({ notify }: { notify: Notify }) {
  const [scopes, setScopes] = useState({ profile: true, email: true })
  const [forceConsent, setForceConsent] = useState(false)
  const [result, setResult] = useState<Result | null>(() => {
    try {
      return JSON.parse(sessionStorage.getItem(RESULT) ?? 'null')
    } catch {
      return null
    }
  })
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const redirectUri = `${window.location.origin}/playground/callback`
  const handled = useRef(false)

  // Back from Heimdall with ?code=…&state=… (or ?error=…): finish the round trip.
  useEffect(() => {
    if (window.location.pathname !== '/playground/callback' || handled.current) return
    handled.current = true
    const q = new URLSearchParams(window.location.search)
    const pending = JSON.parse(sessionStorage.getItem(PENDING) ?? 'null') as { state: string; verifier: string; nonce: string } | null
    sessionStorage.removeItem(PENDING)
    navigate('/playground', true)
    if (q.get('error')) {
      setError(`${q.get('error')}${q.get('error_description') ? `: ${q.get('error_description')}` : ''}${q.get('error') === 'access_denied' ? ' (you pressed Cancel on the consent page)' : ''}`)
      return
    }
    if (!pending || pending.state !== q.get('state')) {
      setError('The state does not match the request this page sent: start again')
      return
    }
    setBusy(true)
    void (async () => {
      try {
        const res = await fetch('/oauth2/token', {
          method: 'POST',
          headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
          body: new URLSearchParams({ grant_type: 'authorization_code', code: q.get('code') ?? '', redirect_uri: redirectUri, client_id: CLIENT_ID, code_verifier: pending.verifier }),
        })
        const tokens = await res.json()
        if (!res.ok) throw new Error(`${tokens.error}: ${tokens.error_description ?? res.statusText}`)
        const idClaims = claims(tokens.id_token)
        if (idClaims?.nonce !== pending.nonce) throw new Error('The ID token nonce does not match: refusing it')
        const info = await fetch('/userinfo', { headers: { Authorization: `Bearer ${tokens.access_token}` } })
        const r: Result = { tokens, idClaims, accessClaims: claims(tokens.access_token), userinfo: info.ok ? await info.json() : `${info.status} ${info.statusText}`, at: new Date().toISOString() }
        sessionStorage.setItem(RESULT, JSON.stringify(r))
        setResult(r)
        notify('Signed in to the Playground with Heimdall')
      } catch (e) {
        setError(errorText(e))
      } finally {
        setBusy(false)
      }
    })()
  }, [notify, redirectUri])

  async function start() {
    setError('')
    const verifier = random(48)
    const challenge = b64url(new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier))))
    const state = random(16)
    const nonce = random(16)
    sessionStorage.setItem(PENDING, JSON.stringify({ state, verifier, nonce }))
    const scope = ['openid', ...Object.entries(scopes).filter(([, on]) => on).map(([s]) => s)].join(' ')
    const params = new URLSearchParams({ response_type: 'code', client_id: CLIENT_ID, redirect_uri: redirectUri, scope, state, nonce, code_challenge: challenge, code_challenge_method: 'S256' })
    if (forceConsent) params.set('prompt', 'consent')
    window.location.assign(`/oauth2/authorize?${params}`)
  }

  function signOut() {
    const idToken = result?.tokens.id_token
    sessionStorage.removeItem(RESULT)
    setResult(null)
    if (typeof idToken === 'string') {
      // RP-initiated logout: ends the Heimdall session too, then returns here (a registered post-logout URI).
      const q = new URLSearchParams({ id_token_hint: idToken, post_logout_redirect_uri: `${window.location.origin}/playground` })
      window.location.assign(`/connect/logout?${q}`)
    }
  }

  return (
    <div className="page">
      <div className="card">
        <div className="card-head">
          <span className="card-title">1 · Start</span>
          <span className="card-sub">
            client <code>{CLIENT_ID}</code> · public · PKCE S256 · redirect <code>{redirectUri}</code>
          </span>
        </div>
        <div className="card-body playground-start">
          <div className="checks">
            <label>
              <input type="checkbox" checked disabled /> openid
            </label>
            <label>
              <input type="checkbox" checked={scopes.profile} onChange={(e) => setScopes({ ...scopes, profile: e.target.checked })} /> profile
            </label>
            <label>
              <input type="checkbox" checked={scopes.email} onChange={(e) => setScopes({ ...scopes, email: e.target.checked })} /> email
            </label>
            <label title="prompt=consent is not supported by every server; Heimdall asks once per app and scope set">
              <input type="checkbox" checked={forceConsent} onChange={(e) => setForceConsent(e.target.checked)} /> prompt=consent
            </label>
          </div>
          <button className="primary sign-in-with" onClick={() => void start()} disabled={busy}>
            <img src="/favicon.svg" alt="" width={18} height={18} /> Sign in with Heimdall
          </button>
          {result && (
            <button onClick={signOut} title="/connect/logout with id_token_hint: also ends your Heimdall session">
              Sign out (RP-initiated logout)
            </button>
          )}
        </div>
        {busy && <div className="banner warn">Swapping the code for tokens…</div>}
        {error && <div className="banner bad">{error}</div>}
      </div>
      {result && (
        <>
          <div className="grid-2 even">
            <div className="card">
              <div className="card-head">
                <span className="card-title">2 · ID token claims</span>
                <span className="card-sub">who signed in (for the app)</span>
              </div>
              <div className="card-body">
                <JsonView json={JSON.stringify(result.idClaims, null, 2)} />
              </div>
            </div>
            <div className="card">
              <div className="card-head">
                <span className="card-title">3 · /userinfo</span>
                <span className="card-sub">called with the access token</span>
              </div>
              <div className="card-body">
                <JsonView json={JSON.stringify(result.userinfo, null, 2)} />
              </div>
            </div>
          </div>
          <div className="grid-2 even">
            <div className="card">
              <div className="card-head">
                <span className="card-title">Access token claims</span>
                <span className="card-sub">what APIs verify (JWT, RS256, keys at /oauth2/jwks)</span>
              </div>
              <div className="card-body">
                <JsonView json={JSON.stringify(result.accessClaims, null, 2)} />
              </div>
            </div>
            <div className="card">
              <div className="card-head">
                <span className="card-title">Token response</span>
                <span className="card-sub">raw /oauth2/token answer</span>
              </div>
              <div className="card-body">
                <JsonView json={JSON.stringify(result.tokens, null, 2)} />
              </div>
            </div>
          </div>
        </>
      )}
    </div>
  )
}
