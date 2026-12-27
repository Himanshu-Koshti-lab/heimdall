# Heimdall

*Pronounced **HAYM-dahl** (/ˈheɪmdɑːl/).* Named after the Norse god who guards Bifröst, the bridge into Asgard, and decides who may cross.

An **OpenID Connect identity provider**: other apps put a **"Sign in with Heimdall"** button on their login page, the same way apps offer "Sign in with Google". People keep one Heimdall account; apps never see their password.

Spring Boot 4.2 (Spring Authorization Server, part of Spring Security 7) + React/Vite, PostgreSQL.

**Watch the video** (66 seconds, with sound):

https://github.com/user-attachments/assets/1208027c-646b-447f-abc3-e79ae7c8a1d1

![Consent page](docs/screenshots/consent.png)

**ⓘ About** (top right, or `#about`) shows how an app adds "Sign in with Heimdall": a moving diagram of who talks to whom, the steps with copyable snippets, code examples and how each call is secured.

| The About page | Who talks to whom, in order |
|---|---|
| ![About: what Heimdall is and how to connect your app](docs/screenshots/about.png) | ![The moving diagram of the messages between your app and Heimdall](docs/screenshots/about-flow.gif) |

More screenshots are in the [gallery](#screenshots) below.

## What it does

- **OAuth 2.1 + OpenID Connect 1.0**: authorization code + PKCE, refresh tokens (rotated), client credentials, discovery, JWKS, userinfo, token revocation and introspection, RP-initiated logout.
- **Accounts**: sign-up (can be switched off), sign-in by username or email, lockout after 5 wrong passwords, profile and password pages. Passwords leave the browser only RSA-OAEP encrypted, under a single-use nonce (as in PGaas and EDS).
- **Account chooser**: an app that sends someone already signed in to Heimdall gets "Choose an account: Continue as *you* / Use another account" first, like Google's, instead of a silent sign-in (`prompt=login` asks for the password; `prompt=none` skips the chooser).
- **Consent page**: "*App* wants to access your Heimdall account", with one checkbox per scope. **Connected apps** lists the apps you allowed, with a button to take the access back.
- **My apps** (a developer console): anyone can register apps and gets a client id, plus a secret (shown once, stored as bcrypt) for server-side apps. Admins see every app.
- **Playground**: a built-in public client that runs the whole round trip in the browser and shows the ID token, access token and `/userinfo`.
- **Integrate**: copy-paste setup for Spring Boot (client and resource server), Express (openid-client) and client credentials.
- **Users** (admin): roles, disable/enable, unlock, reset password, delete.

The token's `sub` is the account's UUID, so it stays the same when someone changes their email. Signing keys live in the database, so tokens survive restarts and replicas.

## Run it locally

```bash
make db                  # PostgreSQL in Docker on localhost:15496
make backend DB=local    # Spring Boot on :8096, profile dev, first admin admin / admin-dev-password
make frontend            # Vite on http://localhost:5178 (proxies the API and every OAuth endpoint)
```

Once Heimdall is deployed to kind, a plain `make backend` uses its PGaas database instead.

Sign in as `admin` / `admin-dev-password` (or create an account on the sign-up page), then open **Playground** and press **Sign in with Heimdall**.

Or run a single jar with the UI built in: `make run DB=local`, then open http://localhost:8096 (set `HEIMDALL_ADMIN_PASSWORD` for the first start).

`make test` runs the integration tests, which drive the whole flow against a real PostgreSQL in Testcontainers (Docker needed), plus the UI type check and lint.

## Add "Sign in with Heimdall" to an app

1. Register the app under **My apps** and add its callback as a redirect URI, e.g. `http://localhost:8080/login/oauth2/code/heimdall` for Spring Boot.
2. Point the app's OIDC library at the issuer. Everything else comes from discovery:

```yaml
# Spring Boot (spring-boot-starter-oauth2-client), then http.oauth2Login(...)
spring.security.oauth2.client:
  registration.heimdall:
    client-id: falcon
    client-secret: ${HEIMDALL_CLIENT_SECRET}
    scope: openid,profile,email
  provider.heimdall.issuer-uri: http://localhost:8096
```

There are more examples on the **Integrate** page and in [docs/integrating.md](docs/integrating.md).

## Screenshots

All screenshots are from a local run. Heimdall has one theme, light.

### Signing in

| Sign in | Create an account |
|---|---|
| ![Sign-in page](docs/screenshots/login.png) | ![Sign-up page](docs/screenshots/signup.png) |

**Account chooser:** an app sends you to Heimdall while you are signed in there: continue as yourself, or use another
account (like Google's).

![Choose an account to continue to Falcon](docs/screenshots/choose.png)

**Consent:** the first time an app asks, people choose what it may see.

![Consent page](docs/screenshots/consent.png)

**Playground:** a real round trip with PKCE: the ID token claims, `/userinfo`, the access token and the raw token response.

![Playground with decoded tokens](docs/screenshots/playground.png)

### Your account

| Account | Connected apps |
|---|---|
| ![Profile and password](docs/screenshots/account.png) | ![Apps you signed in to, with Remove access](docs/screenshots/connected.png) |

Your avatar at the top right opens the profile menu: who is signed in, **Account** and **Sign out**.

![Profile menu](docs/screenshots/profile-menu.png)

### Developers

| My apps | Register an app |
|---|---|
| ![Registered apps](docs/screenshots/apps.png) | ![Register app dialog](docs/screenshots/register-app.png) |

| Client secret (shown once) | Integrate |
|---|---|
| ![Client id and secret](docs/screenshots/client-secret.png) | ![Integration snippets](docs/screenshots/integrate.png) |

### Admin

![Users: roles, disable, unlock, reset password](docs/screenshots/users.png)

## Run it in kind

Heimdall's database comes from [PGaas](https://github.com/Himanshu-Koshti-lab/PGaas) (registry entry `heimdall/dev`), delivered by a pgaas-agent sidecar. Heimdall runs in the `infra-dev` namespace.

```bash
make pgaas-token     # once: the app token a PGaas admin issued for heimdall/dev
make deploy
make port-forward    # http://localhost:8196 (the issuer in dev)
```

Details are in [docs/deployment.md](docs/deployment.md).

## Docs

- [docs/integrating.md](docs/integrating.md): endpoints, scopes, claims, client types, Spring Boot / Express / SPA
- [docs/configuration.md](docs/configuration.md): environment variables
- [docs/deployment.md](docs/deployment.md): kind, PGaas database, the issuer inside the cluster
- [docs/security.md](docs/security.md): what is protected how, and what is not done yet

## Ports

| | |
|---|---|
| Backend (and the built UI) | 8096 |
| Vite dev server | 5178 |
| Local PostgreSQL (`DB=local`) | 15496 |
| kind port-forward | 8196 |
