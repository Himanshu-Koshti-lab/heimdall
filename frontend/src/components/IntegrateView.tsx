import { useEffect, useState } from 'react'
import { JsonView } from './ui'

/** How an app adds "Sign in with Heimdall": the discovery document does most of the work. */
export default function IntegrateView() {
  const [discovery, setDiscovery] = useState<Record<string, unknown> | null>(null)
  useEffect(() => {
    fetch('/.well-known/openid-configuration')
      .then((r) => r.json())
      .then(setDiscovery)
      .catch(() => setDiscovery(null))
  }, [])
  const issuer = (discovery?.issuer as string) ?? window.location.origin

  return (
    <div className="page integrate">
      <div className="card">
        <div className="card-head">
          <span className="card-title">How it works</span>
        </div>
        <div className="card-body">
          <ol className="steps">
            <li>
              Register your app under <b>My apps</b>: you get a <code>client_id</code> (and a <code>client_secret</code> for server-side apps). Add your callback as a redirect URI.
            </li>
            <li>
              Your app sends the browser to Heimdall (<code>/oauth2/authorize</code>). The person signs in here, and the first time allows your app in.
            </li>
            <li>
              Heimdall redirects back with a <code>code</code>; your app swaps it at <code>/oauth2/token</code> for an <b>ID token</b> (who signed in: <code>sub</code>, name, email) and an <b>access token</b>.
            </li>
            <li>
              Your app starts its own session for <code>sub</code>. APIs verify access tokens with the keys at <code>/oauth2/jwks</code>.
            </li>
          </ol>
          <p className="muted">
            Issuer: <code>{issuer}</code> · discovery <code>{issuer}/.well-known/openid-configuration</code>. Every OIDC library configures itself from that one URL.
          </p>
        </div>
      </div>

      <div className="grid-2 even">
        <Snippet
          title="Spring Boot (spring-boot-starter-oauth2-client)"
          sub="server-side, confidential client"
          code={`# application.yml
spring:
  security:
    oauth2:
      client:
        registration:
          heimdall:
            client-id: falcon
            client-secret: \${HEIMDALL_CLIENT_SECRET}
            scope: openid,profile,email
        provider:
          heimdall:
            issuer-uri: ${issuer}

# redirect URI to register in Heimdall:
#   http://localhost:8080/login/oauth2/code/heimdall
# then: http.oauth2Login(Customizer.withDefaults())`}
        />
        <Snippet
          title="Spring Boot API (resource server)"
          sub="verifies access tokens, no client needed"
          code={`# application.yml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: ${issuer}

# http.oauth2ResourceServer(r -> r.jwt(Customizer.withDefaults()))
# Scopes arrive as SCOPE_<name> authorities:
#   .requestMatchers("/orders/**").hasAuthority("SCOPE_orders:read")`}
        />
        <Snippet
          title="Express (openid-client v6)"
          sub="server-side, confidential client"
          code={`import * as client from 'openid-client'

const config = await client.discovery(
  new URL('${issuer}'), 'falcon', process.env.HEIMDALL_CLIENT_SECRET)

// GET /login
const verifier = client.randomPKCECodeVerifier()
req.session.verifier = verifier
res.redirect(client.buildAuthorizationUrl(config, {
  redirect_uri: 'http://localhost:8099/callback',
  scope: 'openid profile email',
  code_challenge: await client.calculatePKCECodeChallenge(verifier),
  code_challenge_method: 'S256',
}).href)

// GET /callback
const tokens = await client.authorizationCodeGrant(config,
  new URL(req.originalUrl, 'http://localhost:8099'),
  { pkceCodeVerifier: req.session.verifier })
req.session.user = tokens.claims()   // sub, name, email`}
        />
        <Snippet
          title="Machine to machine (client credentials)"
          sub="a confidential app with “Allow client credentials”"
          code={`curl -s -u orders-api:$SECRET \\
  -d grant_type=client_credentials \\
  -d scope=orders:read \\
  ${issuer}/oauth2/token
# → { "access_token": "eyJ…", "token_type": "Bearer", "expires_in": 899 }`}
        />
      </div>

      <div className="card">
        <div className="card-head">
          <span className="card-title">Discovery document</span>
          <span className="card-sub">/.well-known/openid-configuration</span>
        </div>
        <div className="card-body">{discovery ? <JsonView json={JSON.stringify(discovery, null, 2)} /> : <span className="muted">loading…</span>}</div>
      </div>
    </div>
  )
}

function Snippet({ title, sub, code }: { title: string; sub: string; code: string }) {
  const [copied, setCopied] = useState(false)
  return (
    <div className="card">
      <div className="card-head">
        <span className="card-title">{title}</span>
        <span className="card-sub">{sub}</span>
        <div className="spacer" />
        <button
          className="tiny"
          onClick={() => {
            void navigator.clipboard?.writeText(code)
            setCopied(true)
          }}
        >
          {copied ? 'Copied' : 'Copy'}
        </button>
      </div>
      <pre className="code-block">{code}</pre>
    </div>
  )
}
