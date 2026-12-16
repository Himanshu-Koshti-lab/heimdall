# Changelog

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
