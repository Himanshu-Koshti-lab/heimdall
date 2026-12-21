import type { AboutContent } from './About'

export const ABOUT: AboutContent = {
  app: 'Heimdall',
  tagline: 'Sign in with Heimdall',
  intro:
    'An OpenID Connect identity provider. Your app puts a "Sign in with Heimdall" button on its login page, the way apps offer "Sign in with Google". People keep one Heimdall account, and your app never sees their password: it gets an ID token that says who they are, and an access token your APIs can check.',
  diagramTitle: 'How sign-in works (authorization code + PKCE)',
  nodes: [
    { id: 'heimdall', col: 1, row: 0, title: 'Heimdall', sub: 'OIDC provider', tone: 'accent' },
    { id: 'person', col: 0, row: 1, title: 'Person', sub: 'in a browser', tone: 'violet' },
    { id: 'app', col: 1, row: 1, title: 'Your app', sub: 'OIDC client', tone: 'ok' },
    { id: 'api', col: 2, row: 1, title: 'Your API', sub: 'resource server', tone: 'sky' },
  ],
  steps: [
    { from: 'person', to: 'app', label: 'Sign in with Heimdall', detail: 'clicks the button' },
    { from: 'app', to: 'heimdall', lane: -1, label: 'redirect to /oauth2/authorize', detail: 'client_id, scope, PKCE S256' },
    { from: 'person', to: 'heimdall', label: 'signs in and consents', detail: 'the password stays at Heimdall', at: { x: 285, y: 24, anchor: 'middle' } },
    { from: 'heimdall', to: 'app', lane: 1, label: 'code → POST /oauth2/token', detail: 'ID token + access token' },
    { from: 'app', to: 'api', label: 'calls with access token', detail: 'Bearer JWT, RS256, 15 min' },
    { from: 'api', to: 'heimdall', label: 'checks the signature', detail: 'GET /oauth2/jwks (cached)', at: { x: 815, y: 24, anchor: 'middle' } },
  ],
  stepsTitle: 'Add "Sign in with Heimdall" in four steps',
  cards: [
    {
      title: 'Register your app',
      body: 'In Heimdall open My apps and register the app. Give it a name, the redirect URI and the client type: confidential for server-side apps (Spring Boot, Express), public for SPAs and CLIs (PKCE required).',
      code: 'redirect URI (Spring Boot):  {baseUrl}/login/oauth2/code/heimdall\nscopes:                      openid profile email',
      note: 'Redirect URIs must match exactly. Plain http is accepted only for `localhost`.',
    },
    {
      title: 'Keep the client secret',
      body: 'A confidential client gets its secret once. Store it in a Secret or CI variable, never in git.',
      code: 'kubectl create secret generic orders-heimdall \\\n  --from-literal=HEIMDALL_CLIENT_SECRET="$SECRET"',
    },
    {
      title: 'Add the sign-in to your app',
      body: 'Point your OIDC library at the issuer: discovery at `/.well-known/openid-configuration` gives it every endpoint. The ID token’s `sub` is the account UUID, stable across renames.',
      code: 'issuer:  http://localhost:8196        # kind (local backend: :8096)\nclient:  orders  +  $HEIMDALL_CLIENT_SECRET',
    },
    {
      title: 'Sign out the friendly way',
      body: 'Your own "Sign out" should end only your app’s session: the person stays signed in to Heimdall and the chooser asks next time. Offer `GET /connect/logout` as "Sign out of Heimdall too" for shared computers.',
    },
  ],
  codeTitle: 'Use it from your code',
  stacks: [
    {
      name: 'Spring Boot app',
      hint: 'Sign-in with `spring-boot-starter-oauth2-client`:',
      code: 'spring:\n  security:\n    oauth2:\n      client:\n        registration:\n          heimdall:\n            client-id: orders\n            client-secret: ${HEIMDALL_CLIENT_SECRET}\n            scope: openid,profile,email\n        provider:\n          heimdall:\n            issuer-uri: http://localhost:8196\n\n// http.oauth2Login(Customizer.withDefaults());',
    },
    {
      name: 'Spring Boot API',
      hint: 'An API only checks access tokens (`spring-boot-starter-oauth2-resource-server`). Your own scopes arrive as `SCOPE_orders:read`.',
      code: 'spring.security.oauth2.resourceserver.jwt.issuer-uri: http://localhost:8196\n\n// http.oauth2ResourceServer(r -> r.jwt(Customizer.withDefaults()));',
    },
    {
      name: 'Express',
      hint: 'With `openid-client` v6:',
      code: "import * as client from 'openid-client'\n\nconst config = await client.discovery(\n  new URL('http://localhost:8196'), 'orders', process.env.HEIMDALL_CLIENT_SECRET)\n// login:    client.buildAuthorizationUrl(config, { redirect_uri, scope: 'openid profile email',\n//                                                code_challenge, code_challenge_method: 'S256' })\n// callback: const tokens = await client.authorizationCodeGrant(config, url, { pkceCodeVerifier })\n//           tokens.claims()  // { sub, name, email, … }",
    },
    {
      name: 'Machine to machine',
      hint: 'Client credentials: no person involved, `sub` is the client id.',
      code: 'curl -u orders-api:$SECRET \\\n  -d grant_type=client_credentials -d scope=orders:read \\\n  http://localhost:8196/oauth2/token',
    },
  ],
  talks: [
    ['Browser → your app', 'clicks "Sign in with Heimdall"', 'on sign-in', 'your app’s own session cookie'],
    ['Your app → Heimdall', 'redirect to `/oauth2/authorize`', 'on sign-in', '`state`, `nonce`, PKCE S256; exact redirect URI'],
    ['Browser → Heimdall', 'password, account chooser, consent', 'once per app, then the chooser', 'password RSA-OAEP encrypted, lockout after 5 tries'],
    ['Your app → Heimdall', '`POST /oauth2/token` (code → tokens, refresh)', 'after the redirect back; refresh before expiry', 'client secret (or PKCE for public clients); refresh tokens rotate'],
    ['Your API → Heimdall', '`GET /oauth2/jwks`', 'once, then cached', 'tokens are RS256-signed JWTs'],
  ],
  foot: 'Endpoints: `/oauth2/authorize`, `/oauth2/token`, `/oauth2/jwks`, `/userinfo`, `/oauth2/revoke`, `/oauth2/introspect`, `/connect/logout`. Full guide: `docs/integrating.md`.',
}
