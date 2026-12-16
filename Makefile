.PHONY: db db-stop backend frontend build run test image clean

VERSION := $(shell awk '/<artifactId>heimdall<\/artifactId>/{f=1} f && /<version>/{gsub(/.*<version>|<\/version>.*/, ""); print; exit}' backend/pom.xml)
IMAGE ?= heimdall:$(VERSION)

## Local development: `make db`, then `make backend` and `make frontend` in two terminals, open http://localhost:5178.
## Small JVMs for development: Maven only launches the app, the app gets a 256 MiB heap, serial GC and C1 only.
DEV_MAVEN_OPTS ?= -Xmx192m -XX:+UseSerialGC -XX:TieredStopAtLevel=1
DEV_JVM_ARGS ?= -Xms64m -Xmx256m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k

## Development logins (admin + demo user), offered on the sign-in page for one-click sign-in. Created on first start.
DEV_LOGINS ?= HEIMDALL_DEV_LOGIN=true HEIMDALL_ADMIN_PASSWORD=admin-dev-password HEIMDALL_DEMO_PASSWORD=demo-dev-password

## PostgreSQL in Docker on localhost:15496 (database/user heimdall, password heimdall-local).
db:
	docker compose up -d --wait heimdall-postgres

db-stop:
	docker compose stop heimdall-postgres

backend:
	cd backend && MAVEN_OPTS="$(DEV_MAVEN_OPTS)" $(DEV_LOGINS) ./mvnw spring-boot:run -Dspring-boot.run.jvmArguments="$(DEV_JVM_ARGS)"

frontend:
	cd frontend && npm install && npm run dev

## One jar with the UI bundled in: http://localhost:8096 (dev logins off; HEIMDALL_ADMIN_PASSWORD for the first start).
build:
	cd frontend && npm ci && npm run build
	cd backend && ./mvnw -q -DskipTests package

run: build
	java -jar backend/target/heimdall-$(VERSION).jar

## Backend tests (need Docker: the integration test starts its own PostgreSQL) and the UI type check + lint.
test:
	cd backend && ./mvnw -q test
	cd frontend && npm run build && npm run lint

image:
	docker build -t $(IMAGE) .

clean:
	rm -rf backend/target frontend/dist
