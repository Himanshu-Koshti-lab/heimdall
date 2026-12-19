# Heimdall

OIDC identity provider ("Sign in with Heimdall"). Backend `backend/` (Spring Boot 4.2, Spring Security 7 authorization server, JdbcClient, Flyway), UI `frontend/` (React 19 + Vite, design system shared with EDS/Red Skull, ocean-blue accent).

- Ports: backend 8096, Vite 5178, local Postgres 15496 (`make db`, `DB=local`), kind port-forward 8196.
- kind: infra-dev, database from PGaas (registry heimdall/dev, pgaas-agent sidecar), see docs/deployment.md. HEIMDALL_ISSUER in dev = http://localhost:8196.
- The principal's name is the user UUID (becomes `sub`). Sign-in is a JSON API (`/api/auth/login`) that puts the authentication into the HTTP session (`SessionLogin`); it must include a `FactorGrantedAuthority` (password) or ID tokens fail (auth_time).
- Custom token claims must be JSON-natural types (String, Boolean, Integer): Long/Instant break the stored authorization or Nimbus.
- `LocalhostRedirects`: Spring refuses `localhost` redirect URIs; we allow exact matches.
- Tests: `make test` (Docker for Testcontainers).
