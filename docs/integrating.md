# Integrating an app

Issuer (local): `http://localhost:8096`, discovery at `/.well-known/openid-configuration`.

## Endpoints

| Endpoint | Purpose |
|---|---|
| `GET /oauth2/authorize` | Start sign-in (authorization code; PKCE S256 required for public clients) |
| `POST /oauth2/token` | Code → tokens; refresh; client credentials |
| `GET /oauth2/jwks` | Public keys that sign tokens (RS256) |
| `GET /userinfo` | Claims about the user, with the access token |
| `POST /oauth2/revoke` | Revoke a token |
| `POST /oauth2/introspect` | Ask whether a token is still active (confidential clients) |
| `GET /connect/logout` | RP-initiated logout: `id_token_hint` + a registered `post_logout_redirect_uri` |

## What people see when your app sends them to Heimdall

| Situation | Page |
|---|---|
| Not signed in at Heimdall | the sign-in page; after the password, straight on (no chooser) |
| Signed in at Heimdall already | **Choose an account**: "Continue as Rhea Winter" or "Use another account" (which signs them out of Heimdall and asks for a password) |
| First sign-in to an app that asks for consent | then the consent page ("*App* wants to access your Heimdall account") |

The `prompt` parameter of `/oauth2/authorize` changes this:

| `prompt` | Effect |
|---|---|
| (none) | as above |
| `login` | always ask for the password, even when signed in at Heimdall |
| `none` | no chooser: a signed-in person goes straight back with a code (for silent renewal). Not fully supported yet: someone who is not signed in gets the sign-in page instead of `error=login_required` |

**Signing out.** Your app's own "Sign out" should end only your app's session, as with "Sign in with Google": the
person stays signed in to Heimdall and to other apps, and the chooser asks next time. Offer `GET /connect/logout`
(RP-initiated logout) as a separate "Sign out of Heimdall too" for shared computers. Falcon does both.

## Client types

| Type | For | Authentication | Grants |
|---|---|---|---|
| confidential | server-side apps (Spring Boot, Express) | `client_secret_basic` or `client_secret_post` | authorization_code, refresh_token, optionally client_credentials |
| public | SPAs, mobile, CLIs | none: PKCE (S256) required | authorization_code |

Redirect URIs must match exactly. Plain http is accepted only for `localhost` and `127.0.0.1`.

## Scopes and claims

| Scope | Claims (ID token and /userinfo) |
|---|---|
| `openid` (always) | `sub`: the account UUID, stable across renames |
| `profile` | `name`, `preferred_username` |
| `email` | `email`, `email_verified` (always false for now) |
| your own, e.g. `orders:read` | in the access token's `scope`; Spring resource servers see `SCOPE_orders:read` |

Access tokens are JWTs that last 15 minutes. Refresh tokens last 30 days and rotate on every use.

## Spring Boot app (sign-in)

```yaml
spring:
  security:
    oauth2:
      client:
        registration:
          heimdall:
            client-id: falcon
            client-secret: ${HEIMDALL_CLIENT_SECRET}
            scope: openid,profile,email
        provider:
          heimdall:
            issuer-uri: http://localhost:8096
```

```java
http.oauth2Login(Customizer.withDefaults());
// The redirect URI to register: {baseUrl}/login/oauth2/code/heimdall
```

## Spring Boot API (verify access tokens)

```yaml
spring.security.oauth2.resourceserver.jwt.issuer-uri: http://localhost:8096
```

```java
http.oauth2ResourceServer(r -> r.jwt(Customizer.withDefaults()));
```

## Express (openid-client v6)

```js
import * as client from 'openid-client'
const config = await client.discovery(new URL('http://localhost:8096'), 'falcon', process.env.HEIMDALL_CLIENT_SECRET)
// login: buildAuthorizationUrl(config, { redirect_uri, scope: 'openid profile email', code_challenge, code_challenge_method: 'S256' })
// callback: const tokens = await client.authorizationCodeGrant(config, currentUrl, { pkceCodeVerifier })
//           tokens.claims() → { sub, name, email, ... }
```

## SPA (public client)

Look at `frontend/src/components/PlaygroundView.tsx`: it generates the PKCE verifier and state, redirects to `/oauth2/authorize`, then swaps the code at `/oauth2/token` and checks the nonce. A library such as `oidc-client-ts` does the same.

## Machine to machine

```bash
curl -u orders-api:$SECRET -d grant_type=client_credentials -d scope=orders:read http://localhost:8096/oauth2/token
```

`sub` is the client id.
