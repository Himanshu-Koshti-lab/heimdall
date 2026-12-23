# Changelog

## 1.4.1 — 2026-12-23
### Changed
- **Bolder text.** The base font weight is 500 instead of 400, so body text no longer looks faint.

## 1.4.0 (2026-12-22)
### Added
- **About** (`ⓘ About` at the top right, `#about`): how an app adds "Sign in with Heimdall". A moving diagram plays the messages
  between your app and Heimdall in order, followed by the steps with copyable snippets, code examples and a
  who-talks-to-whom table. No API change.

### Removed
- **Dark theme.** Heimdall is light only: the Dark / Light switch is gone from the sign-in, sign-up, account
  chooser and consent pages and from the profile menu, and a saved `heimdall.theme` choice is ignored.

### Fixed
- Email and password boxes (sign-up, Account, Users) had no input style (plain white boxes); they now match the
  other inputs.

## 1.3.0 (2026-12-19)
### Changed
- **Ocean-blue palette.** The accent is now the shared scale `#0077b6 #0096c7 #00b4d8 #48cae4 #90e0ef #ade8f4
  #caf0f8` (cyan on dark with dark text on solid buttons, deep ocean blue on light), like Vault Manager 2.5.0.
  Highlights, glows, the avatar and the favicon follow it; status colours are unchanged.
- **Light theme by default.** Until you pick one with the Dark / Light switch, the app opens in the light theme
  (it used to follow the system setting). A saved choice is kept.

## 1.2.0 (2026-12-19)

### Changed
- **Full width.** The pages use the whole window, as in Red Skull: no padding and no frames round the content. The
  sections of a page and its two columns are split by thin lines instead of gaps.

## 1.1.0 (2026-12-18)

### Changed
- **Profile menu at the top right.** Your avatar at the right end of the top bar opens a menu with your name, the
  admin tag and username, the **Dark / Light** switch, **Account** and **Sign out**. It closes on Escape or a click
  elsewhere. The sidebar no longer has the session block at its foot: it is navigation only, expanded or collapsed.

## 1.0.0 (2026-12-17)

Google-like sign-in across apps: an **account chooser** when an app sends someone already signed in, and no more quick
login.

### Breaking
- Quick login is gone (`HEIMDALL_DEV_LOGIN`, `GET /api/auth/dev-accounts`); `/api/auth/config` answers only
  `signupEnabled`. The kind dev overlay and `make backend` no longer create the `demo` user.
- An app that sends an already signed-in browser to `/oauth2/authorize` now gets the account chooser first instead of
  a silent sign-in. Use `prompt=none` for silent renewal.

### Added
- **Account chooser** ("Choose an account to continue to *App*"): when an app sends a browser that is already signed
  in at Heimdall to `/oauth2/authorize`, Heimdall asks first: **Continue** as that person, or **Use another account**
  (signs out of Heimdall, then the sign-in page). Not shown right after the password was typed for that request, nor
  for `prompt=none` (which still shows the sign-in page to someone signed out: `login_required` is not implemented);
  `prompt=login` always asks for the password.
- Spring profile `dev` (`application-dev.yml`): debug logs of refused OAuth2 requests; set by `make backend` and the
  kind dev overlay.

### Fixed
- Connected apps and the users count on My apps also show apps that do not ask for consent, once someone signed in
  to them (before, only apps with a saved consent appeared, so they could not be removed).

## 0.1.0 (2026-12-16)

First version: an OpenID Connect identity provider. Other apps offer "Sign in with Heimdall".

- Spring Authorization Server with JDBC clients, authorizations and consents; signing keys in PostgreSQL.
- Sign-in, sign-up, lockout, encrypted passwords; account and password pages.
- React consent page; Connected apps with revoke.
- My apps: register confidential or public clients, show the secret once, rotate it, delete the app; admins see all apps.
- Users admin page; Playground (PKCE round trip, tokens, userinfo, RP-initiated logout); Integrate page.
- Integration tests covering the whole flow on PostgreSQL in Testcontainers.
- Runs in kind (infra-dev) with its database from PGaas (registry heimdall/dev, pgaas-agent sidecar); `make pgaas-token`, `make deploy`, `make port-forward` (:8196). `make backend` uses the same PGaas database, `DB=local` a Docker PostgreSQL (#2).
- README with a screenshot gallery (#1); docs: integrating, configuration, deployment, security.
