# Deployment (kind)

Heimdall runs in the local kind cluster in **infra-dev**, next to PGaas, vault-manager and Hawkeye. Its database comes from **PGaas** and is delivered by a pgaas-agent sidecar.

```mermaid
flowchart LR
  B[Browser] -- port-forward :8196 --> H[heimdall :8096]
  subgraph pod [heimdall pod, infra-dev]
    H
    A[pgaas-agent sidecar :9080]
  end
  A -- "token: Secret heimdall-pgaas-token" --> P[PGaas :8090]
  P -- "signed credentials → Service heimdall-pgaas-agent" --> A
  A -- writes Secret heimdall-db --> H
  H --> DB[(heimdall-dev-host-request-db)]
```

## First time

1. The PGaas registry must list Heimdall (PGaas repo, `registry/databases.json`):
   ```json
   {"app": "heimdall", "env": "dev", "url": "http://heimdall-pgaas-agent.infra-dev.svc.cluster.local:8080"}
   ```
2. A PGaas admin issues the app token (PGaas → Registry → heimdall/dev → Issue token). Store it in the cluster without echoing it:
   ```bash
   make pgaas-token
   ```
3. Deploy, then open the UI:
   ```bash
   make deploy          # image → kind load → kubectl apply -k deploy/overlays/dev → wait for the database
   make port-forward    # http://localhost:8196
   ```

## What runs

| Object | Purpose |
|---|---|
| Deployment `heimdall` | 1 replica: the app, plus pgaas-agent as a native sidecar |
| Service `heimdall` :8096 | the app |
| Service `heimdall-pgaas-agent` :8080 → sidecar :9080 | the address in the PGaas registry (`publishNotReadyAddresses`, so the first delivery can arrive before the app is Ready) |
| ServiceAccount, Role, RoleBinding `heimdall-pgaas-agent` | the agent may write only the Secret `heimdall-db` |
| Secret `heimdall-pgaas-token` | the PGaas app token (`make pgaas-token`) |
| Secret `heimdall-db` | `SPRING_DATASOURCE_*`, written by the agent |
| Secret `heimdall-logins-*` | dev-only first passwords (admin, demo), from the overlay |

## The issuer in kind

Every token carries `iss`, and an app checks it against the issuer it was configured with. In dev the issuer is `http://localhost:8196`, the port-forward address, because that is where browsers reach Heimdall.

An app **inside** the cluster cannot reach `localhost:8196`. Such an app keeps `issuer-uri: http://localhost:8196` for checking tokens, but points its server-to-server calls (token, JWKS, userinfo) at `http://heimdall.infra-dev.svc.cluster.local:8096`. Spring Boot does this when the provider's `authorization-uri` (browser) and `token-uri` / `jwk-set-uri` / `user-info-uri` (server) are set separately. An ingress with one real hostname would remove the split.

## Local run on the same database

`make backend` reads the Secret `heimdall-db` and port-forwards PGaas's PostgreSQL to `localhost:15432` (`scripts/pgaas-db.sh`), so the local run shares users, apps and the signing key with the in-cluster Heimdall. `make backend DB=local` uses a Docker PostgreSQL of its own instead (`make db` first).

## Remove

```bash
make undeploy   # Heimdall's own objects and Secrets; the shared namespace and the database in PGaas stay
```
