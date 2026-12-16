# Configuration

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | 8096 | HTTP port |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | local Docker DB (`make db`) | PostgreSQL; Flyway creates the schema |
| `HEIMDALL_ISSUER` | empty (from each request) | The one URL that browsers **and** apps use for Heimdall: it becomes `iss`. Set it whenever Heimdall runs behind a proxy, ingress or port-forward |
| `HEIMDALL_ADMIN_USERNAME` / `HEIMDALL_ADMIN_PASSWORD` | admin / – | Creates the first admin; with no admin and no password, Heimdall refuses to start |
| `HEIMDALL_DEMO_USERNAME` / `HEIMDALL_DEMO_PASSWORD` | demo / – | Optional plain user |
| `HEIMDALL_SIGNUP_ENABLED` | true | Self sign-up on the sign-in page |
| `HEIMDALL_DEV_LOGIN` | false (true in the `dev` profile) | **Development only**: one-click logins on the sign-in page |
| `SPRING_PROFILES_ACTIVE` | (none) | `dev` turns on dev login and debug logs of refused OAuth2 requests (`application-dev.yml`). Set by `make backend` and the kind dev overlay; never in a real environment |
| `HEIMDALL_ACCESS_TOKEN_MINUTES` | 15 | Access and ID token lifetime |
| `HEIMDALL_REFRESH_TOKEN_DAYS` | 30 | Refresh token lifetime (rotated on every use) |
| `HEIMDALL_PLAYGROUND_ORIGINS` | `http://localhost:8096,http://localhost:5178` | Where the UI runs: the Playground client gets `<origin>/playground/callback` |
| `HEIMDALL_SESSION_MINUTES` | 60 | Idle timeout of the Heimdall browser session |
| `HEIMDALL_SECURE_COOKIE` | false | Mark the session cookie Secure (behind HTTPS) |
