# banking-system-sample

Spring Boot 4.1 sample banking REST API with JWT authentication and account-scoped authorization. The database is
PostgreSQL running in Docker; the app itself runs on the host.

## Prerequisites

- JDK 25
- Docker Desktop (running), with Docker Compose v2

## Run locally

```bash
cp .env.example .env          # once: database credentials (git-ignored), edit the values
docker compose up -d          # start PostgreSQL (container banking-postgres, port 5432)
docker compose ps             # wait until STATUS shows (healthy)
./mvnw spring-boot:run        # start the app on http://localhost:8080
```

The app drops and recreates the tables from `schema.sql` + `data.sql` on every start, so each start begins with
the two seeded test accounts (ids 1 and 2). Data does not survive an app restart.

`POSTGRES_DB`, `POSTGRES_USER` and `POSTGRES_PASSWORD` live in `.env`. Docker Compose reads the file to create the
database, and the app imports it (`spring.config.import` in `application.properties`), so both use the same login.
`.env` is git-ignored, and `.env.example` is the committed template. Environment variables with the same names
override the file. If you change the credentials after the container exists, run `docker compose down` and then
`docker compose up -d`, because Postgres only applies them when it creates the container.

Example request (the token must belong to the source account):

```bash
TOKEN=$(./scripts/dev-token.sh 1)
curl -X POST localhost:8080/api/v1/transfers \
  -H "Authorization: Bearer $TOKEN" -H "X-Correlation-Id: demo-1" -H "Content-Type: application/json" \
  -d '{"sourceId":1,"targetId":2,"amount":250.00}'
```

## Authentication

Every `/api/v1/**` request needs `Authorization: Bearer <JWT>` and `X-Correlation-Id`. The JWT must contain an
`accountId` claim and an expiration. Missing, invalid, expired or wrongly signed tokens return 401. A valid token for
another account returns 403 when used on `/accounts/{accountId}` or when `sourceId` differs from the token account.

HS256 is the default and uses `app.security.jwt.hmac-secret` from `application.properties`.
`scripts/dev-token.sh <accountId> [HS256|RS256]` mints a development token valid for 8 hours.

To use RS256 instead:

```bash
./scripts/gen-dev-rsa-keys.sh   # writes keys/dev-private.pem and keys/dev-public.pem (git-ignored)
# add these two lines to .env, then restart the app:
# JWT_ALGORITHM=RS256
# JWT_RSA_PUBLIC_KEY=file:keys/dev-public.pem
TOKEN=$(./scripts/dev-token.sh 1 RS256)
```

The app only reads the public key; `scripts/dev-token.sh` signs with the private one. Only one algorithm is active at
a time, so tokens minted with the other algorithm are rejected.

## Docker commands

```bash
docker compose up -d                                       # start PostgreSQL in the background
docker compose ps                                          # status and health
docker compose logs -f postgres                            # follow the database logs
docker compose exec postgres psql -U banking -d banking    # SQL shell (\dt lists tables, \q quits)
docker compose stop                                        # stop the container, keep it
docker compose down                                        # stop and remove the container
```

## Tests

```bash
./mvnw test      # unit tests only, no Docker needed
./mvnw verify    # unit + integration tests
```

Integration tests start their own throwaway PostgreSQL with Testcontainers, so Docker must be running, but
`docker compose up` is not needed and the dev database is never touched.
