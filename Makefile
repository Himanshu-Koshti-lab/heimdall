.PHONY: db db-stop backend frontend build run test image kind-load pgaas-token check-token deploy status port-forward undeploy clean

# Recipes use bash: `source` and /dev/tcp in scripts/pgaas-db.sh.
SHELL := /bin/bash

VERSION := $(shell awk '/<artifactId>heimdall<\/artifactId>/{f=1} f && /<version>/{gsub(/.*<version>|<\/version>.*/, ""); print; exit}' backend/pom.xml)
IMAGE ?= heimdall:$(VERSION)

## Local development: `make backend` and `make frontend` in two terminals, open http://localhost:5178.
## The database: DB=pgaas (default) is Heimdall's PGaas database from kind (scripts/pgaas-db.sh; `make deploy` must
## have run once), shared with the in-cluster Heimdall. DB=local is a Docker PostgreSQL of its own (`make db` first).
DB ?= pgaas
ifeq ($(DB),pgaas)
WITH_DB := source scripts/pgaas-db.sh &&
else
WITH_DB :=
endif
## Small JVMs for development: Maven only launches the app, the app gets a 256 MiB heap, serial GC and C1 only.
DEV_MAVEN_OPTS ?= -Xmx192m -XX:+UseSerialGC -XX:TieredStopAtLevel=1
DEV_JVM_ARGS ?= -Xms64m -Xmx256m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k

## Development: Spring profile "dev" (one-click logins, debug logs of refused OAuth2 requests) and the dev passwords
## of the admin and demo user, created on first start.
DEV_LOGINS ?= SPRING_PROFILES_ACTIVE=dev HEIMDALL_ADMIN_PASSWORD=admin-dev-password HEIMDALL_DEMO_PASSWORD=demo-dev-password

## PostgreSQL in Docker on localhost:15496 (database/user heimdall, password heimdall-local).
db:
	docker compose up -d --wait heimdall-postgres

db-stop:
	docker compose stop heimdall-postgres

backend:
	$(WITH_DB) cd backend && MAVEN_OPTS="$(DEV_MAVEN_OPTS)" $(DEV_LOGINS) ./mvnw spring-boot:run -Dspring-boot.run.jvmArguments="$(DEV_JVM_ARGS)"

frontend:
	cd frontend && npm install && npm run dev

## One jar with the UI bundled in: http://localhost:8096 (dev logins off; HEIMDALL_ADMIN_PASSWORD for the first start).
build:
	cd frontend && npm ci && npm run build
	cd backend && ./mvnw -q -DskipTests package

run: build
	$(WITH_DB) java -jar backend/target/heimdall-$(VERSION).jar

## Backend tests (need Docker: the integration test starts its own PostgreSQL) and the UI type check + lint.
test:
	cd backend && ./mvnw -q test
	cd frontend && npm run build && npm run lint

image:
	docker build -t $(IMAGE) .

# ---- kind --------------------------------------------------------------------------------------------------------
# Heimdall in the local kind cluster: namespace infra-$(ENV), its database from PGaas (same namespace),
# manifests in deploy/overlays/$(ENV)/.
#   make pgaas-token    store the app token a PGaas admin issued for heimdall/dev (once; asks for it, does not echo it)
#   make deploy         image → load into kind → apply → wait for the database
#   make port-forward   open http://localhost:$(LOCAL_PORT) (the issuer in dev)
#   make undeploy       delete Heimdall (the shared namespace and the database in PGaas stay)
KIND_CLUSTER ?= learn
ENV          ?= dev
NS           := infra-$(ENV)
OVERLAY      := deploy/overlays/$(ENV)
# Local port per environment: dev 8196 (8096 is the local run). Must match HEIMDALL_ISSUER in the overlay.
LOCAL_PORT   ?= 8196

kind-load: image
	kind load docker-image $(IMAGE) --name $(KIND_CLUSTER)

## The token from PGaas → Registry → heimdall/dev → issue token. pgaas-agent uses it to ask for the database.
pgaas-token:
	@kubectl apply -f $(OVERLAY)/namespace.yaml >/dev/null
	@printf "PGaas app token for heimdall/$(ENV): "; stty -echo 2>/dev/null; read token; stty echo 2>/dev/null; echo; \
	  test -n "$$token" || { echo "no token given"; exit 1; }; \
	  kubectl -n $(NS) create secret generic heimdall-pgaas-token --from-literal=PGAAS_TOKEN="$$token" \
	    --dry-run=client -o yaml | kubectl apply -f - >/dev/null && echo "secret/heimdall-pgaas-token saved"
	@kubectl -n $(NS) rollout restart deploy/heimdall >/dev/null 2>&1 || true

check-token:
	@kubectl -n $(NS) get secret heimdall-pgaas-token >/dev/null 2>&1 || \
	  { echo "No PGaas app token yet: ask a PGaas admin to issue one for heimdall/$(ENV), then run: make pgaas-token"; exit 1; }

deploy: kind-load check-token
	@# Same image tag after a rebuild: if it was already running, restart it so the pod picks up the new image.
	@existed=$$(kubectl -n $(NS) get deploy/heimdall -o name 2>/dev/null); \
	  kubectl apply -k $(OVERLAY) && \
	  if [ -n "$$existed" ]; then kubectl -n $(NS) rollout restart deploy/heimdall; fi
	@# Heimdall waits for the Secret heimdall-db, which its pgaas-agent sidecar writes once PGaas sends the credentials.
	kubectl -n $(NS) rollout status deploy/heimdall --timeout=300s || \
	  { echo "Still waiting for the database: kubectl -n $(NS) logs deploy/heimdall -c pgaas-agent"; exit 1; }
	@echo "Now: make port-forward  ->  http://localhost:$(LOCAL_PORT)"

status:
	kubectl -n $(NS) get pods,svc -l app.kubernetes.io/part-of=heimdall -o wide
	@db=$$(kubectl -n $(NS) get secret heimdall-db -o jsonpath='{.data.PGDATABASE}' 2>/dev/null | base64 -d); \
	  echo "database: $${db:-not delivered yet (kubectl -n $(NS) logs deploy/heimdall -c pgaas-agent)}"

port-forward:
	kubectl -n $(NS) port-forward svc/heimdall $(LOCAL_PORT):8096

## The namespace is shared with the other infra apps, so only Heimdall's own objects go. The database stays in PGaas.
undeploy:
	kubectl -n $(NS) delete -k deploy/base --ignore-not-found
	kubectl -n $(NS) delete secret -l app.kubernetes.io/part-of=heimdall --ignore-not-found
	kubectl -n $(NS) delete secret/heimdall-pgaas-token secret/heimdall-db --ignore-not-found

clean:
	rm -rf backend/target frontend/dist
