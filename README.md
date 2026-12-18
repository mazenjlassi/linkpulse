# LinkPulse

A production-oriented URL shortener, click-analytics platform and **React dashboard** built with **Spring Boot 3.5**, **Java 21**, **PostgreSQL**, **Redis**, and **React 18 + TypeScript**.

The redirect hot path is designed around Redis: cache-aside with jittered TTLs, negative caching, stampede protection via a distributed lock, explicit after-commit invalidation, versioned analytics caches, and atomic token-bucket rate limiting. Click analytics are recorded asynchronously so a redirect never waits for analytics writes. The React SPA ships in the same Compose stack behind nginx: the UI lives under `/app/`, while root paths stay free for short links (`/{shortCode}`) and `/api/` is proxied to Spring Boot on the same origin.

---

## Table of contents

- [Features](#features)
- [Tech stack](#tech-stack)
- [Architecture](#architecture)
- [Quick start](#quick-start)
- [Configuration](#configuration)
- [API reference](#api-reference)
- [Frontend](#frontend)
- [Caching deep dive](#caching-deep-dive)
- [Click tracking pipeline](#click-tracking-pipeline)
- [Data model](#data-model)
- [Security](#security)
- [Observability](#observability)
- [Testing](#testing)
- [Load testing](#load-testing)
- [Trade-offs and future work](#trade-offs-and-future-work)
- [Project layout](#project-layout)

---

## Features

- **Auth & users** – registration, login, short-lived JWT access tokens (HS256, 15 min), rotating single-use refresh tokens (7 days, SHA-256 hashed at rest, reuse detection revokes the whole token family), logout, `USER`/`ADMIN` roles, account disabling that takes effect immediately.
- **URL management** – random Base62 short codes or validated custom aliases, optional expiry, title, enable/disable, update, delete, paginated listing (newest first) with an `active` filter; every link is owned by a user and other users get `404` on direct access.
- **Redirect engine** – `GET /{shortCode}` resolves via Redis first, falls back to PostgreSQL, caches the result, publishes an asynchronous click event, and answers `302 Found` with `Location` and `Cache-Control: no-store`. Disabled/expired links return `410 Gone` with a machine-readable `reason`; unknown codes return `404`.
- **Analytics** – total clicks, clicks per day (zero-filled series), per hour-of-day (24 buckets), breakdown by device, browser, OS and referrer, recent clicks, top links, and a per-user dashboard, all over an arbitrary UTC date range (default last 30 days, max 366).
- **Admin module** – list users and all links (with owners), disable/enable users, disable/enable abusive links, and a system stats endpoint combining database counts, cache effectiveness, click-pipeline health, rate-limiter counters and Redis `INFO`.
- **Rate limiting** – atomic Redis token bucket via a Lua script (server-side `TIME`) keyed per user on URL creation, returning `429` with `Retry-After`.
- **Web UI (React)** – sign in/register, dashboard with click trends and top links, link CRUD with copy-to-clipboard, create/edit modals and enable/disable/delete actions, per-link analytics (daily/hourly charts, device/browser/OS/referrer breakdowns, recent clicks, 7/30/90-day presets and validated custom ranges), and an admin console with users, all links and live Redis/cache/rate-limiter telemetry.
- **Observability** – Spring Boot Actuator health probes, Prometheus metrics including custom cache/redirect/pipeline metrics, OpenAPI/Swagger UI, and a provisioned Grafana dashboard.
- **Ops** – multi-stage `Dockerfile`s for the backend and frontend, `docker-compose.yml` with PostgreSQL, Redis (LRU + memory cap), app, nginx-served React frontend, Prometheus and Grafana, plus a k6 load test.

---

## Tech stack

| Concern | Choice |
|---|---|
| Language / runtime | Java 21 |
| Framework | Spring Boot 3.5.16 (Web MVC, Security, Data JPA, Data Redis, Actuator, Validation) |
| Database | PostgreSQL (Flyway migrations, Hibernate `ddl-auto: validate`) |
| Cache / rate limit | Redis 7.4 (`StringRedisTemplate`, Lua scripts) |
| Auth | Spring Security + JJWT 0.12.7 (HS256) |
| API docs | springdoc-openapi 2.10.2 (Swagger UI at `/swagger-ui.html`) |
| Frontend | React 18.3, TypeScript 5.6, Vite 5, React Router 6, Recharts 2, lucide-react (plain CSS design system, no UI framework) |
| Frontend serving | nginx 1.27 (static SPA under `/app/` + same-origin proxy to Spring Boot) |
| Metrics | Micrometer + Prometheus registry |
| Tests | JUnit 5, Mockito, AssertJ, Awaitility, real PostgreSQL + Redis integration tests; Vitest for frontend libraries |
| Load test | k6 |

---

## Architecture

LinkPulse is a modular monolith. Packages under `com.linkpulse` are organised by feature, each with its own controller/service/repository/DTOs:

```
com.linkpulse
├── auth/          register/login/refresh/logout, JWT filter, refresh-token entity
├── user/          User entity, Role, UserPrincipal, /api/users/me
├── url/           short URL CRUD, ShortCodeGenerator, code policy, repository
├── redirect/      redirect hot path, stampede lock, RedirectCacheStats
├── cache/         RedirectCache, AnalyticsCache, CacheKeys, CachedUrl
├── analytics/     analytics queries + response cache, click entities, async tracking pipeline
├── ratelimit/     RedisRateLimiter (Lua token bucket), RateLimitDecision
├── admin/         admin users/links/stats endpoints and service
├── config/        AppProperties, SecurityConfig, AsyncConfig, OpenApiConfig, BootstrapAdmin
└── common/        error model, exception handler, validators, after-commit transaction hooks
```

The React frontend under `frontend/` is a separate Vite project. In production its static build is served by nginx at `/app/` on the same origin as the API, so root paths (`/{shortCode}`) remain redirects and no CORS configuration is needed.

### Request flows

**Redirect (hot path)**

```
Client ──GET /{code}──► RedirectController
                          │
                          ▼
                     RedirectService
                          │  GET url:{code}
                  ┌───────┴────────┐
                HIT               MISS
                  │                │  SET lock:url:{code} NX PX 3000
                  │                ├─ acquired ─► double-check cache ─► SELECT short_urls ─► SET url:{code} ─► unlock (Lua)
                  │                └─ busy ─────► poll cache briefly ─► fallback SELECT if holder stalls
                  ▼
         valid? ─yes─► publish ClickRecordedEvent (async) ─► 302 + Location + Cache-Control: no-store
           │no
           ├─ inactive ─► 410 {"details":{"reason":"INACTIVE"}}
           ├─ expired  ─► 410 {"details":{"reason":"EXPIRED"}}
           └─ missing  ─► 404 (negative entry cached 30 s)
```

**Click persistence (async)**

`ClickRecordedEvent` → `ClickTrackingListener` (`@Async("analyticsExecutor")`) → `ClickTrackingService.recordClick` in one transaction:

1. Parse the User-Agent into device type, browser, OS; reduce Referer to its host (or `null`).
2. `INSERT INTO click_events`.
3. `INSERT INTO daily_click_stats ... ON CONFLICT (short_url_id, day) DO UPDATE SET clicks = daily_click_stats.clicks + 1`.
4. `UPDATE short_urls SET total_clicks = total_clicks + 1 WHERE id = ?`.

If the bounded executor queue is full, the event is rejected and counted (`linkpulse_clicks_dropped_total`); the redirect is never slowed or failed. Click writes do not touch the redirect cache and do not invalidate analytics caches (analytics are cached for 60 s).

**Link mutations**

Create/update/delete/admin status changes run inside a transaction. After commit, `TransactionHooks.afterCommit(...)` evicts `url:{code}` and bumps `analytics:user:{userId}:version` (Redis `INCR`, 30-day TTL). Bumping a single version counter invalidates every cached analytics response for that user in O(1).

---

## Quick start

### Docker Compose (frontend + app + PostgreSQL + Redis + Prometheus + Grafana)

```bash
docker compose up --build -d
curl http://localhost:3000/actuator/health
```

| Service | URL | Notes |
|---|---|---|
| LinkPulse web UI | http://localhost:3000/app/ | React dashboard (http://localhost:3000/ redirects to `/app/`); short links resolve at `http://localhost:3000/{shortCode}` |
| LinkPulse API | http://localhost:3000 (via nginx) · http://localhost:8080 (direct) | Swagger UI at http://localhost:3000/swagger-ui.html |
| Prometheus | http://localhost:9090 | scrapes `app:8080/actuator/prometheus` |
| Grafana | http://localhost:3001 | `admin` / `admin` (override with `GRAFANA_PASSWORD`); dashboard **LinkPulse — Redirects, Cache & Analytics** is provisioned |

Ports can be changed with `FRONTEND_PORT` (default `3000`), `GRAFANA_PORT` (default `3001`) and `POSTGRES_PORT`/`REDIS_PORT`. `BASE_URL` defaults to `http://localhost:3000` in Compose so generated short links point at the nginx entry point; if you change `FRONTEND_PORT`, set `BASE_URL` to match.

Default compose settings create an admin account `admin@linkpulse.local` / `admin12345` (override with `ADMIN_EMAIL` / `ADMIN_PASSWORD`) and use development-only secrets. For anything beyond local use, set `JWT_SECRET` (≥ 32 bytes), `POSTGRES_PASSWORD`, `ADMIN_PASSWORD`, `GRAFANA_PASSWORD` and `BASE_URL` in the environment or a `.env` file.

Postgres data, Prometheus data and Grafana state live in named volumes (`docker compose down -v` resets them).

### Running locally without Docker

Requirements: Java 21, Maven 3.9+, PostgreSQL (14+), Redis 7+, and for the UI Node.js 22 + npm.

```bash
createdb linkpulse          # or CREATE DATABASE linkpulse;
mvn spring-boot:run          # Flyway applies V1__init.sql on startup
```

In a second terminal, start the Vite dev server (it proxies `/api`, `/actuator`, `/v3` and `/swagger-ui` to `http://localhost:8080`):

```bash
cd frontend
npm install
npm run dev                  # http://localhost:5173/app/
```

Environment overrides (all have local defaults):

```bash
export DB_URL=jdbc:postgresql://localhost:5432/linkpulse
export DB_USER=linkpulse DB_PASSWORD=linkpulse
export REDIS_HOST=localhost REDIS_PORT=6379
export JWT_SECRET=change-me-to-a-long-random-secret-at-least-32-bytes
export BASE_URL=http://localhost:8080
export ADMIN_EMAIL=admin@linkpulse.local ADMIN_PASSWORD=admin12345
mvn spring-boot:run
```

> Note: the repository was initially developed in a sandbox without a Docker daemon, using Java 21 + Maven 3.9.16 + PostgreSQL 18 + Redis 7.4 natively. The full Compose stack was later built and started with Docker 29.10 + Compose 5.8 and smoke-tested end-to-end (nginx-served React UI, API proxy, short-link redirects, Swagger, admin stats, Prometheus scraping and Grafana health); the local non-Docker workflow above remains supported.

---

## Configuration

Key settings in `src/main/resources/application.yml` (override via environment variables or `--property=value`):

| Property | Env var | Default | Purpose |
|---|---|---|---|
| `server.port` | `SERVER_PORT` | `8080` | HTTP port |
| `spring.datasource.url` | `DB_URL` | `jdbc:postgresql://localhost:5432/linkpulse` | PostgreSQL JDBC URL |
| `spring.datasource.username/password` | `DB_USER` / `DB_PASSWORD` | `linkpulse` / `linkpulse` | DB credentials |
| `spring.data.redis.host/port/database` | `REDIS_HOST` / `REDIS_PORT` / `REDIS_DB` | `localhost` / `6379` / `0` | Redis connection |
| `linkpulse.base-url` | `BASE_URL` | `http://localhost:8080` (Compose: `http://localhost:3000`) | Prefix for `shortUrl` in responses |
| `linkpulse.security.jwt.secret` | `JWT_SECRET` | dev secret (32+ bytes) | HS256 signing key — **must change in production** |
| `linkpulse.security.jwt.access-ttl` | — | `15m` | Access token lifetime |
| `linkpulse.security.jwt.refresh-ttl` | — | `7d` | Refresh token lifetime |
| `linkpulse.cache.redirect.enabled` | `CACHE_REDIRECT_ENABLED` | `true` | Set `false` to bypass Redis on redirects (load-test baseline) |
| `linkpulse.cache.redirect.ttl` | — | `30m` | Base redirect cache TTL |
| `linkpulse.cache.redirect.jitter` | — | `5m` | ± random jitter applied to the base TTL |
| `linkpulse.cache.redirect.negative-ttl` | — | `30s` | TTL for cached "not found" entries |
| `linkpulse.cache.redirect.inactive-ttl` | — | `2m` | TTL for disabled/expired tombstones |
| `linkpulse.cache.redirect.lock-ttl` | — | `3s` | Stampede lock lease (`SET NX PX`) |
| `linkpulse.cache.redirect.lock-wait-attempts` / `lock-wait-interval-ms` | — | `12` / `25` | How long waiters poll the cache before falling back to PostgreSQL |
| `linkpulse.cache.analytics.ttl` | — | `60s` | Analytics response cache TTL |
| `linkpulse.cache.analytics.version-ttl` | — | `30d` | TTL of the per-user analytics version key |
| `linkpulse.rate-limit.url-create.enabled` | `RATE_LIMIT_ENABLED` | `true` | Toggle rate limiting |
| `linkpulse.rate-limit.url-create.capacity` | — | `20` | Burst size (tokens) |
| `linkpulse.rate-limit.url-create.refill-per-minute` | — | `20` | Sustained rate (tokens/minute) |
| `linkpulse.analytics.async.enabled` | `ANALYTICS_ASYNC_ENABLED` | `true` | `false` runs click writes on the request thread |
| `linkpulse.analytics.async.core-pool-size` / `max-pool-size` / `queue-capacity` | — | `2` / `4` / `5000` | Click executor sizing (bounded queue) |
| `linkpulse.bootstrap-admin.email` / `password` | `ADMIN_EMAIL` / `ADMIN_PASSWORD` | empty | If both set, creates an ADMIN account at startup when absent |

---

## API reference

Base URL: `http://localhost:8080`. All request/response bodies are JSON. Interactive docs: `/swagger-ui.html`, OpenAPI JSON: `/v3/api-docs`.

Errors use one shape (`details` and null fields omitted):

```json
{
  "timestamp": "2026-12-18T12:00:00Z",
  "status": 429,
  "error": "Too Many Requests",
  "message": "Rate limit exceeded for URL creation. Try again later.",
  "path": "/api/urls",
  "details": { "retryAfterSeconds": "3" }
}
```

### Auth

| Method | Path | Auth | Description |
|---|---|---|---|
| `POST` | `/api/auth/register` | public | Create account (`email`, `password` 8–72). `201` + tokens. `409` if email exists. |
| `POST` | `/api/auth/login` | public | `200` + tokens. `401` bad credentials, `403` account disabled. |
| `POST` | `/api/auth/refresh` | public | Rotate refresh token (`refreshToken`). Old token is revoked; reuse of a revoked token revokes all active refresh tokens for that user (`401`). |
| `POST` | `/api/auth/logout` | bearer | Revoke the presented refresh token (`204`, idempotent). |
| `GET` | `/api/users/me` | bearer | Current user profile (`id`, `email`, `role`, `enabled`, `createdAt`). |

```bash
curl -s -X POST http://localhost:8080/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"password123"}'
# {"accessToken":"eyJ...","refreshToken":"...","tokenType":"Bearer","expiresIn":900}

TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"password123"}' | jq -r .accessToken)
```

### Short URLs (authenticated)

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/urls` | Create link. Body: `originalUrl` (required, http/https only), `customAlias` (optional, `[A-Za-z0-9_-]{3,32}`, not reserved), `title` (optional), `expiresAt` (optional future instant). `201`. Rate limited (token bucket, 20 burst / 20 per minute per user). `409` if alias is taken, `400` if validation fails. |
| `GET` | `/api/urls?page=0&size=20&active=true` | Paginated list of your links (newest first). `size` capped at 100. `active` is optional. |
| `GET` | `/api/urls/{id}` | Fetch one link (`404` if missing or not yours). |
| `PUT` | `/api/urls/{id}` | Replace `originalUrl`, `title`, `expiresAt`, `active`. Short code is immutable. `200`. |
| `DELETE` | `/api/urls/{id}` | Delete link and its analytics (cascade). `204`. |

Response:

```json
{
  "id": 1,
  "shortUrl": "http://localhost:8080/demo-link",
  "shortCode": "demo-link",
  "originalUrl": "https://example.com/some/long/path",
  "title": "Demo",
  "active": true,
  "expired": false,
  "totalClicks": 0,
  "expiresAt": null,
  "createdAt": "2026-12-18T11:30:00Z",
  "updatedAt": "2026-12-18T11:30:00Z"
}
```

```bash
curl -s -X POST http://localhost:8080/api/urls \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"originalUrl":"https://example.com/some/long/path","customAlias":"demo-link","title":"Demo"}'

curl -s -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/urls?page=0&size=10&active=true"

curl -s -X PUT http://localhost:8080/api/urls/1 \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"originalUrl":"https://example.com/changed","title":null,"expiresAt":null,"active":true}'

curl -s -X DELETE -o /dev/null -w '%{http_code}\n' \
  -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/urls/1
```

### Redirect (public)

`GET /{shortCode}` where the code matches `[A-Za-z0-9_-]{3,32}`.

| Case | Status | Notes |
|---|---|---|
| Active link | `302` | `Location: <originalUrl>`, `Cache-Control: no-store`, `Pragma: no-cache`, empty body. Counts a click asynchronously. |
| Disabled link | `410` | JSON error with `details.reason = "INACTIVE"`. |
| Expired link | `410` | JSON error with `details.reason = "EXPIRED"`. |
| Unknown code | `404` | JSON error; negatively cached for 30 s. |
| Malformed / reserved code | `404` | Rejected before touching cache or DB. Reserved words: `api, actuator, swagger-ui, swagger-ui.html, v3, error, favicon.ico, health, metrics, prometheus, robots.txt, login, register, static, assets, webjars, admin, urls, analytics, users, auth`. |

```bash
curl -i http://localhost:8080/demo-link
# HTTP/1.1 302
# Location: https://example.com/some/long/path
# Cache-Control: no-store
# Pragma: no-cache
```

### Analytics (authenticated; admin may read any link)

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/analytics/{linkId}?from=YYYY-MM-DD&to=YYYY-MM-DD` | Per-link analytics. Defaults to the last 30 UTC days ending today. `from` must not be after `to`; span must be ≤ 366 days (else `400`). Non-owner → `404`. |
| `GET` | `/api/analytics/dashboard?from=...&to=...` | Aggregated dashboard over all of your links. |

Per-link response fields: `linkId, shortCode, originalUrl, totalClicks` (all-time), `from, to, clicksInPeriod, averageClicksPerDay`, `clicksPerDay[]` (one zero-filled entry per day), `clicksPerHour[]` (24 UTC hour-of-day buckets), `byDevice[], byBrowser[], byOs[], byReferrer[]` (name + clicks, descending), `recentClicks[]` (latest 10 raw events regardless of range).

Dashboard fields: `totalLinks, activeLinks, totalClicks, from, to, clicksInPeriod, averageClicksPerDay, clicksPerDay[], topLinks[]` (top 5 by clicks in the period), `recentClicks[]`.

```bash
curl -s -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/analytics/1?from=2026-11-19&to=2026-12-18"
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/analytics/dashboard
```

Coordinated Universal Time (UTC) is used for day boundaries and hourly buckets. Referrers are reduced to their host (`https://www.github.com/org/repo` → `github.com`); requests without a `Referer` are grouped as `direct`.

### Admin (`ROLE_ADMIN` required)

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/admin/users?page=&size=` | Paginated users, newest first (no password hashes). |
| `PATCH` | `/api/admin/users/{id}/status` | Body `{"enabled": false}`. Disabling revokes all refresh tokens; existing access tokens stop working immediately because the JWT filter reloads the user row each request. Cannot disable your own account (`400`). |
| `GET` | `/api/admin/urls?page=&size=` | Paginated links across all users, newest first, with `ownerId` and `ownerEmail`. |
| `PATCH` | `/api/admin/urls/{id}/status` | Body `{"active": false}`. Evicts the redirect cache entry and bumps the owner's analytics version after commit; the link immediately returns `410 INACTIVE`. |
| `GET` | `/api/admin/stats` | System statistics (see below). |

`GET /api/admin/stats` returns `totalUsers, enabledUsers, totalLinks, activeLinks, totalClicks, clicksToday`, `redirectCache {enabled, hits, misses, hitRatio, dbLoads, stampedeWaits, stampedeFallbacks, cacheErrors}`, `analyticsCache {hits, misses, hitRatio}`, `clickPipeline {asyncEnabled, recorded, dropped, failed}`, `rateLimiter {rejected, failOpen}`, `redis {usedMemoryHuman, connectedClients, uptimeSeconds}`, and `topLinks` (all-time top 5).

```bash
curl -s -X PATCH http://localhost:8080/api/admin/urls/2/status \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"active":false}'
curl -s -H "Authorization: Bearer $ADMIN_TOKEN" http://localhost:8080/api/admin/stats
```

### Actuator (public in this project)

| Path | Description |
|---|---|
| `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` | Health and Kubernetes probes (DB + Redis checks). Details only for authorized callers. |
| `/actuator/prometheus` | Prometheus exposition format. |
| `/actuator/metrics` | Micrometer metric listing. |
| `/actuator/info` | Application info. |

> Exposure of Actuator endpoints is intentional for the local/demo topology so Prometheus can scrape without credentials. In production, restrict `/actuator/**` at the network/gateway layer or secure it with Spring Security before exposing the service publicly.

---

## Frontend

`frontend/` contains the React + TypeScript dashboard for the API. It is served under `/app/` so short links keep the root of the origin (`http://localhost:3000/launch-2026` → redirect, `http://localhost:3000/app/links` → SPA).

| Route | Access | What it does |
|---|---|---|
| `/login`, `/register` | public | Sign in or create an account (registration signs in automatically). Disabled or rate-limited accounts get clear API error messages. |
| `/` | signed in | Dashboard: total/active links, clicks in range, all-time clicks, average per day, an area chart of clicks per day, top links and the latest 10 clicks across all links. |
| `/links` | signed in | Paginated link library with All/Active/Disabled filter, copy short link, create/edit modal (destination, title, custom alias, expiry, enabled toggle), quick enable/disable and delete with confirmation. |
| `/links/:id` | signed in (owner or admin) | Per-link analytics: clicks in range, average/day, all-time total, peak UTC hour, daily area chart, 24-hour bar chart, breakdown cards for device/browser/OS/referrer, and recent clicks. |
| `/admin` | `ADMIN` only | Overview tiles + live redis telemetry (redirect cache hit ratio, DB loads, stampede waits/fallbacks/cache errors, analytics cache, click pipeline, rate limiter, Redis memory/clients/uptime, all-time top links), plus user and link management with disable/enable actions. Non-admin users see an in-app "Admins only" panel. |

Design and engineering notes:

- **Visual system**: self-contained dark theme in `src/styles.css` (violet → cyan accents, glassy cards, skeleton loaders, modals, toasts, responsive sidebar drawer, reduced-motion support). No Tailwind or external font CDN; icons come from `lucide-react` and charts from `recharts`.
- **Auth**: access/refresh token pair stored in `localStorage` under `linkpulse.auth`. `src/lib/api.ts` attaches the bearer token, and on `401` runs a **single-flight** `POST /api/auth/refresh` (refresh tokens rotate on every use, so concurrent 401s share one refresh call), then retries the original request once; if refresh fails, tokens are cleared and the app returns to `/login`.
- **Date ranges**: 7/30/90-day presets and custom UTC date inputs validated client-side (valid calendar dates, start ≤ end, ≤ 366 days) before hitting the analytics API.
- **Same-origin proxying**: in production nginx (`frontend/nginx.conf`) serves the built SPA at `/app/` with an SPA fallback and long-lived caching for hashed assets, proxies `/api/`, `/actuator/`, `/v3/` and `/swagger-ui/` to `app:8080`, and forwards every other root path to `app:8080` as a short-link redirect. In development Vite proxies the same prefixes to `http://localhost:8080`. Because UI and API share an origin in both modes, the backend needs no CORS changes.
- **Types**: `src/types.ts` mirrors the backend DTOs (`ShortUrl`, `DashboardAnalytics`, `LinkAnalytics`, `AdminStats`, `PageResponse<T>`, …).

```bash
cd frontend
npm install
npm run dev        # http://localhost:5173/app/ (proxies API to localhost:8080)
npm test           # Vitest: date/format helpers and the API client (refresh, errors, 429)
npm run build      # tsc --noEmit + production bundle in dist/
```

In Docker Compose the multi-stage `frontend/Dockerfile` builds the bundle on Node 22 and serves it from nginx on port 3000.

---

## Caching deep dive

All keys are defined in `CacheKeys`:

| Key | Written by | TTL | Purpose |
|---|---|---|---|
| `url:{code}` | Redirect miss path, after-commit evict | 30 min ± 5 min jitter; capped by link expiry | Cached redirect payload (`CachedUrl` JSON: `found, id, originalUrl, active, expiresAt`) |
| `lock:url:{code}` | Miss path (`SET NX PX`) | 3 s lease | Stampede lock for a single short code |
| `analytics:user:{userId}:version` | After-commit link mutations (`INCR`) | 30 days | Per-user analytics namespace version |
| `analytics:link:{linkId}:v{n}:{from}:{to}` | Analytics GET | 60 s | Cached per-link analytics response |
| `analytics:user:{userId}:v{n}:dashboard:{from}:{to}` | Dashboard GET | 60 s | Cached dashboard response |
| `rl:url-create:{userId}` | Rate limiter Lua | idle TTL ≈ time to refill a full bucket | Token-bucket hash (`tokens`, `ts`) |

### Cache-aside with negative caching and tombstones

- Cache hit: the resolved `CachedUrl` is checked for `found`, `active`, and expiry at request time, so a link expiring while its cache entry is still alive still returns `410 EXPIRED` (`expiresAt` is stored in the payload).
- Not found: the miss is cached as `{"found":false,...}` for 30 s to shield PostgreSQL from enumeration and typo floods.
- Disabled or expired: cached for 2 minutes as an inactive/invalid tombstone. Because disabling a link through the API evicts the key after commit, correctness does not depend on the tombstone TTL; the TTL only bounds staleness for out-of-band DB changes (e.g. an admin editing the database directly).
- Positive entries get `ttl + random(0, jitter)` (30 min ± 5 min) to avoid synchronized expiry of keys created together, spread the refill load, and keep Redis memory eviction from being clustered. The TTL is clamped to `[1s, timeUntilExpiry]` when the link has an `expiresAt` that is still in the future, and switched to the 2-minute tombstone TTL if the link has already expired.
- Every key in Redis has a TTL, which is why the bundled Redis runs with `maxmemory-policy volatile-lru`: under memory pressure only expiring keys are evicted, never persistent state. (LinkPulse keeps all durable state in PostgreSQL; Redis holds only caches, locks, rate buckets and version counters, all reconstructible.)

### Stampede protection

When a popular code expires or is evicted under high concurrency, a naive cache-aside implementation fires N `SELECT`s for the same row. `RedirectService` coordinates through Redis:

1. On a cache miss, try `SET lock:url:{code} <uuid> NX PX 3000`.
2. **Lock acquired**: double-check `url:{code}` (someone may have populated it between the `GET` and the `SET`), load from PostgreSQL on a second miss, `SET url:{code} <payload> PX <ttl>` (via `StringRedisTemplate.opsForValue().set`), then release the lock in a `finally` block using a compare-and-delete **Lua script** that only deletes the lock if the token matches (preventing a slow holder from deleting someone else's lock after its lease expired).
3. **Lock busy**: the other request is already loading. Waiters record `stampedeWaits`, sleep `lock-wait-interval-ms` (25 ms) and re-check the cache up to `lock-wait-attempts` (12) times, then return the populated entry. If the holder fails or stalls, they fall back to a direct PostgreSQL read (`stampedeFallbacks`) so redirects never deadlock.
4. **Redis unavailable**: cache reads/writes and lock acquisition catch `DataAccessException`, increment `cacheErrors`, and serve directly from PostgreSQL (fail-open for the redirect path).

`StampedeIntegrationTest` fires 24 simultaneous requests for an uncached code and proves that `dbLoadsTotal` increased by exactly 1, every response was a valid `302`, and the lock key was released.

### Explicit invalidation after commit

Writing to the cache before the database transaction commits can re-cache stale data if the transaction rolls back, or race with a concurrent reader that repopulates the old row. Link mutations therefore register `TransactionHooks.afterCommit(...)` callbacks:

- `redirectCache.evict(shortCode)` on create/update/delete and admin enable/disable;
- `analyticsCache.bumpVersion(userId)` on update/delete and admin status changes.

If a transaction rolls back, no callbacks run. If eviction itself fails (Redis down), the error is logged and counted; the cache TTL bounds the staleness once Redis recovers.

### Versioned analytics cache

Analytics responses are expensive (several grouped queries over `click_events` plus the daily rollups) but tolerate seconds of staleness. They are cached for 60 s under a key that embeds the user's analytics version. Any link-owner-visible mutation (update, delete, admin disable) `INCR`s `analytics:user:{userId}:version`; subsequent reads compute `v{n+1}` and miss the old entries immediately, without scanning or deleting keys. Old-version entries simply expire after 60 s. User clicks deliberately do **not** bump the version: fresh clicks appear within one TTL window, which keeps the redirect path free of invalidation fan-out. Corrupt cached JSON is evicted and treated as a miss; Redis errors degrade to a cache miss.

### Rate limiting (atomic token bucket in Lua)

`POST /api/urls` is guarded by `scripts/token_bucket.lua` executed with `EVALSHA`/`EVAL` through Spring Data Redis. Key `rl:url-create:{userId}`, capacity 20 tokens, refill 20 tokens/minute (0.333/s), 1 token per request.

- The Lua script runs atomically inside Redis, so refill and consume can never race between app instances.
- Time comes from Redis `TIME`, not the application clock, so skewed instances share one consistent view of elapsed time.
- The bucket hash stores `tokens` and `ts`; the key TTL is set from the time needed to refill the bucket, so idle users leave no state behind.
- Returns `{allowed, remainingTokens, retryAfterSeconds}`. On denial `RateLimitExceededException` maps to `429 Too Many Requests` with `Retry-After`. On Redis errors the limiter **fails open** (allows the request, counts `linkpulse_rate_limit_fail_open_total`), prioritising availability of URL creation over strict enforcement during a Redis outage.
- The limiter runs before request validation, so invalid attempts still consume tokens, preventing validation-error probing from bypassing the limit.

---

## Click tracking pipeline

- `RedirectController` publishes a Spring `ClickRecordedEvent(linkId, clickedAt, referrerHeader, userAgentHeader)` after resolving the link. With async enabled (default) this is a hand-off to a bounded `ThreadPoolTaskExecutor` (`analytics-*`, core 2, max 4, queue 5000); with `linkpulse.analytics.async.enabled=false` it runs synchronously on the request thread, which makes integration tests deterministic.
- `UserAgentParser` classifies device (`DESKTOP`, `MOBILE`, `TABLET`, `BOT`, `OTHER`), browser (`CHROME`, `FIREFOX`, `SAFARI`, `EDGE`, `OPERA`, `OTHER`) and OS (`WINDOWS`, `MACOS`, `LINUX`, `ANDROID`, `IOS`, `OTHER`). `ReferrerNormalizer` extracts the host or `null` (displayed as `direct`).
- `ClickTrackingService.recordClick` is one `@Transactional` unit: raw event insert, daily rollup upsert (`ON CONFLICT ... DO UPDATE SET clicks = clicks + 1`), and atomic `total_clicks` increment. The all-time counter never scans `click_events`.
- Failure handling: the listener catches every exception (missing link due to a concurrent delete, DB hiccup) so a bad click never harms the executor or surfaces to the user; failures increment `linkpulse_clicks_failed_total`. Rejected executions (queue full) increment `linkpulse_clicks_dropped_total` — deliberate load shedding that protects redirect latency.
- The daily rollup powers the zero-filled per-day series and period totals directly; raw events power hourly, breakdown and recent-click queries within the selected range.

---

## Data model

`V1__init.sql`:

- **users** – `id` identity PK, unique `email`, `password_hash` (BCrypt), `role` (`USER`/`ADMIN`), `enabled`, `created_at`.
- **refresh_tokens** – `user_id` FK cascade, unique `token_hash` (SHA-256 hex of the opaque token), `expires_at`, `revoked`, `created_at`; index on `user_id`.
- **short_urls** – `user_id` FK cascade, `original_url`, unique `short_code`, `title`, `active`, `total_clicks`, `expires_at`, timestamps. Indexes: `(user_id, created_at DESC)` for listing, `(user_id, total_clicks DESC)` for ranking.
- **click_events** – `short_url_id` FK cascade, `clicked_at`, `referrer`, `device_type`, `browser`, `operating_system`. Index `(short_url_id, clicked_at DESC)` serves recent clicks, hourly buckets and breakdown queries for a link + window.
- **daily_click_stats** – unique `(short_url_id, day)` for atomic upserts and range sums; index on `day` for admin daily totals.

Timestamps are `TIMESTAMPTZ` (UTC); Hibernate runs with `ddl-auto: validate` against the Flyway-managed schema.

---

## Security

- **Passwords**: BCrypt hashing.
- **Access tokens**: HS256 JWTs with `sub` (user id), `email`, `role`, `iss`, `iat`, `exp` (15 min). `JwtAuthenticationFilter` validates signature/expiry and then reloads the user by id from PostgreSQL on every request, so disabling an account or changing its role takes effect on the next request; disabled accounts get `401` with message `Account is disabled`.
- **Refresh tokens**: 256-bit random opaque tokens; only their SHA-256 hash is stored. Refresh rotates the token under a pessimistic row lock (`SELECT ... FOR UPDATE` on the hash lookup): the presented token is revoked and a new one issued. Presenting an already-revoked token is treated as theft/reuse and revokes **all** active refresh tokens for that user. Expired/revoked/unknown tokens yield `401`; refresh by a disabled account yields `403 AccountDisabledException`. Logout revokes only the presented token (idempotent, `204`).
- **Authorization**: `/api/auth/**`, Swagger/OpenAPI, `/actuator/health|info|prometheus|metrics`, and redirects are public; `/api/admin/**` requires `ROLE_ADMIN`; all other `/api/**` requires authentication. Ownership is enforced in services (cross-user access returns `404` to avoid leaking ids); admins may read any link's analytics.
- **HTTP responses**: API errors are JSON (`401`/`403` use the same `ApiError` shape via custom authentication entry point and access denied handler), redirects carry `Cache-Control: no-store` + `Pragma: no-cache` so clients/CDNs do not cache them and every visit is counted.
- **Input validation**: Bean Validation on all request DTOs; URLs must be absolute `http`/`https` with a host; custom aliases are constrained and checked against reserved words case-insensitively; analytics date ranges are bounded.

---

## Observability

### Metrics

Custom metrics exported at `/actuator/prometheus` (all tagged `application="linkpulse"`, plus standard JVM, HikariCP, HTTP server and Redis metrics):

| Metric | Type | Meaning |
|---|---|---|
| `linkpulse_cache_redirect_hits_total` | counter | Redirect lookups served from Redis (including double-check hits) |
| `linkpulse_cache_redirect_misses_total` | counter | Redirect lookups that missed the cache (or cache disabled) |
| `linkpulse_cache_redirect_hit_ratio` | gauge | hits / (hits + misses) |
| `linkpulse_redirect_db_loads_total` | counter | Short-link rows loaded from PostgreSQL |
| `linkpulse_redirect_stampede_waits_total` | counter | Requests that waited for a lock holder |
| `linkpulse_redirect_stampede_fallbacks_total` | counter | Waiters that timed out and read PostgreSQL directly |
| `linkpulse_cache_errors_total` | counter | Redis errors on the redirect path |
| `linkpulse_cache_analytics_hits_total` / `_misses_total` / `linkpulse_cache_analytics_hit_ratio` | counters / gauge | Analytics response cache effectiveness |
| `linkpulse_clicks_recorded_total` | counter | Clicks persisted |
| `linkpulse_clicks_failed_total` | counter | Click events that failed to persist |
| `linkpulse_clicks_dropped_total` | counter | Click events rejected because the async queue was full |
| `linkpulse_rate_limit_rejected_total` | counter | Requests rejected with `429` |
| `linkpulse_rate_limit_fail_open_total` | counter | Requests allowed because Redis rate limiting was unavailable |

### Prometheus & Grafana

- `monitoring/prometheus/prometheus.yml` scrapes `app:8080/actuator/prometheus` every 15 s (plus Prometheus itself).
- Grafana is provisioned with a Prometheus datasource (`http://prometheus:9090`) and the dashboard `monitoring/grafana/dashboards/linkpulse.json` (13 panels): request rate, p95 latency, redirect cache hit ratio, DB loads/s, hits vs misses, latency percentiles, DB loads & stampede protection, async click pipeline (recorded/dropped/failed), analytics cache effectiveness, rate limiting decisions, JVM heap, HikariCP connections, and requests by status code.

---

## Testing

```bash
# Backend: unit + integration tests (requires local PostgreSQL and Redis as described below)
mvn test

# Backend: unit tests only (fast, no PostgreSQL/Redis needed)
mvn test -Dtest='!*IntegrationTest'

# Frontend (Node 22): library + API-client tests and production build
cd frontend && npm test && npm run build
```

The backend suite has **131 tests** and the frontend has **24 Vitest tests**, all passing:

- **Unit tests (Mockito + JUnit 5, no Spring context)**: `UserAgentParserTest` (12), `ReferrerNormalizerTest` (4), `UrlValidatorTest` (12), `ShortCodeGeneratorTest` (3), `JwtServiceTest` (5), `UrlServiceTest` (13), `AuthServiceTest` (10), `RedirectServiceTest` (9), `RedirectCacheTest` (6), `AnalyticsServiceTest` (8), `ClickTrackingServiceTest` (2), `ClickTrackingListenerTest` (2), `RedisRateLimiterTest` (4).
- **Integration tests** (`@SpringBootTest(RANDOM_PORT)` against real PostgreSQL + Redis):
  - `AuthIntegrationTest` – register/login/profile, validation, refresh rotation + reuse detection, logout, JSON `401`, disabled account handling.
  - `UrlIntegrationTest` – create/pagination/`active` filter, update/delete, authorization isolation, validation, rate limiter.
  - `RedirectIntegrationTest` – `302` headers, cache key content and jittered TTL bounds, cache hit proven by mutating PostgreSQL behind the app's back, update/delete eviction, disable (`410 INACTIVE`) and re-enable, expiry (`410 EXPIRED`) and TTL capped to remaining lifetime, negative cache, malformed/reserved codes touched neither cache nor DB.
  - `StampedeIntegrationTest` – 24 concurrent requests for a cold code → exactly one DB load, all `302`, lock released.
  - `AnalyticsIntegrationTest` – click aggregation into link analytics and dashboard, zero-filled daily series, hourly distribution, breakdowns, referrers, date-range validation, versioned cache TTL and invalidation after link update, clicks do not bump the version, ownership `404` vs admin `200`.
  - `RateLimitIntegrationTest` – dedicated context with capacity 3: 3 × `201`, then `429` + `Retry-After`, no extra DB row, Redis bucket structure, per-user buckets, invalid requests consume tokens.
  - `AdminIntegrationTest` – `403` for `USER`/`401` anonymous, paginated users, disabling a user blocks access and revokes refresh tokens, self-disable rejected, admin blocks link with immediate cache eviction + version bump + `410`, re-enable, stats payload incl. Redis `INFO`.
  - `AsyncClickTrackingIntegrationTest` – dedicated context with the real async executor: redirects return immediately, AssertJ/Awaitility waits until clicks are persisted, deleted-link click failures are isolated, failure metric increments.
  - `ObservabilityIntegrationTest` – health probes, Prometheus custom metric names, OpenAPI document and Swagger UI, JSON errors for unknown API paths and wrong methods.
- **Frontend tests** (Vitest, Node environment, mocked `fetch`):
  - `dates.test.ts` – UTC date math across month/leap/year boundaries, presets, range validation (≤ 366 days, ordering, invalid calendar dates).
  - `format.test.ts` – number/percent/compact/date/relative/uptime formatting and `datetime-local` round-tripping.
  - `api.test.ts` – bearer attachment, JSON/204 handling, single-flight rotating refresh on 401 with retry, token clearing on refresh failure, structured error parsing (`details`, `Retry-After`/429).

### Integration test environment

Integration tests use the `test` profile (`src/test/resources/application-test.yml`): database `linkpulse_test`, Redis database `15`, synchronous click tracking (`analytics.async.enabled=false`), high rate-limit capacity, short lock-wait intervals, `base-url: http://short.test`. `AbstractIntegrationTest` truncates all tables (`RESTART IDENTITY CASCADE`) and flushes Redis DB 15 before each test.

Defaults expect:

- PostgreSQL at `localhost:5432`, user/password `linkpulse`/`linkpulse`, database `linkpulse_test`;
- Redis at `localhost:6379` (DB 15 is flushed — do not point tests at a Redis instance whose DB 15 you care about).

Override with `DB_URL`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT` (and `REDIS_PASSWORD` if needed) environment variables or `-D` system properties.

---

## Load testing

`loadtest/redirect-load.js` (k6) hits a configured short code with constant virtual users, does not follow redirects, and asserts `302`, a `Location` header and `Cache-Control: no-store`.

```bash
# Cached instance wired to PostgreSQL + Redis
BASE_URL=http://localhost:8080 SHORT_CODE=demo-link VUS=50 DURATION=20s k6 run loadtest/redirect-load.js

# Baseline: same jar started with the redirect cache disabled
java -jar target/linkpulse.jar --server.port=8081 --linkpulse.cache.redirect.enabled=false
BASE_URL=http://localhost:8081 SHORT_CODE=demo-link VUS=50 DURATION=20s k6 run loadtest/redirect-load.js
```

### Measured results

Environment: single Linux host (8 vCPU, 16 GB RAM), k6, LinkPulse (Spring Boot 3.5 on Java 21), PostgreSQL 18 and Redis 7.4 **co-located**; 50 VUs, 20 s per run, same warm short code and destination. Two instances of the same jar: port 8080 with Redis redirect cache enabled, port 8081 with `linkpulse.cache.redirect.enabled=false` (every redirect reads PostgreSQL). Values below are from consecutive post-drain runs to avoid cross-run interference from background click writes:

| Metric (20 s, 50 VUs) | Cached (Redis) | No cache (PostgreSQL each request) | Difference |
|---|---|---|---|
| Requests | 296,896 | 207,179 | +43% |
| Throughput | **14,842 req/s** | **10,357 req/s** | **+43%** |
| Avg latency | 3.22 ms | 4.65 ms | −31% |
| p50 | 2.96 ms | 3.69 ms | −20% |
| p95 | 5.77 ms | 10.79 ms | −47% |
| p99 | 8.30 ms | 13.87 ms | −40% |
| Failed requests | 0.00% | 0.00% | — |
| Redirect cache hits / misses (instance counters) | 709,189 / 3 (≈100% hit ratio across all runs) | 0 / 484,526 (`dbLoads` = 484,526) | — |

An earlier post-drain pair showed the same trend (13,712 req/s / p95 6.45 ms cached vs 10,244 req/s / p95 11.06 ms uncached). The hit ratio was effectively 100% on the cached instance: only 3 DB loads occurred across ~709k cached-instance redirects (cache warmings).

**Reading the numbers honestly:**

- The throughput gap (+43%) and latency gap (p95 almost halved) are real and consistently reproducible, but the absolute numbers are limited by the test harness rather than by LinkPulse: k6, the app JVM, PostgreSQL and Redis share one 8-vCPU machine, and the redirect path also performs an async click hand-off and HTTP response per request. On separate hosts, the database-backed path would bottleneck earlier while the Redis path would scale further.
- Under this extreme synthetic load, click events far exceed what the click pipeline can persist (millions of redirects in 20 s vs thousands of transactional click inserts per second). The bounded queue (5000) intentionally sheds events: metrics showed `linkpulse_clicks_dropped_total` rising while persisted `click_events`, `daily_click_stats` and `total_clicks` stayed exactly consistent with `linkpulse_clicks_recorded_total`, and `redirect` latency remained stable with zero failed requests. That is the designed back-pressure behaviour — redirect availability is prioritised over perfect analytics under overload. `linkpulse_clicks_dropped_total` and `linkpulse_clicks_failed_total` are exported specifically so this is visible in monitoring.
- Analytics are counted asynchronously, so immediately after a very short burst the `totalClicks` metric may lag until the queue drains; in these tests all recorded clicks were fully visible in the database afterwards.

---

## Trade-offs and future work

- **Single-node Redis** in Compose: the lock and token bucket use atomic Redis primitives and work across multiple app instances sharing one Redis, but Redis itself is not replicated here. Production would use a managed Redis/ElastiCache with persistence or accept losing only reconstructible caches/rate buckets on failover. The redirect path is fail-open to Redis outages; rate limiting and analytics caching are fail-open as well.
- **No distributed transaction between redirect and analytics**: by design, click persistence is at-most-once and may drop under overload (`linkpulse_clicks_dropped_total`). A production-scale variant could put a durable queue (Kafka/SQS) between the redirect and click writer; the event boundary (`ClickRecordedEvent`) is already isolated.
- **Analytics granularity**: `daily_click_stats` pre-aggregates only per-day totals. Hourly, breakdown and recent queries scan `click_events` for the selected range; at very large link volumes, hourly rollup tables or approximate distinct counts would be the next step. `click_events` also has no retention policy yet.
- **Lock lease vs slow DB**: if the lock holder takes longer than `lock-ttl` (3 s), waiters fall back to PostgreSQL (still correct, just extra load); the 3 s lease is far above normal indexed lookups.
- **JWT access token revocation**: disabling a user takes effect immediately because the filter reloads the user row, but a deleted user or role demotion is simply reflected by that reload as well. This costs one indexed DB lookup per authenticated request; a short-lived user cache with invalidation would be the optimisation if that lookup ever matters. Access tokens are stateless otherwise.
- **Frontend token storage**: the SPA keeps access and refresh tokens in `localStorage`, which is simple and works with the same-origin API but is readable by any XSS on the origin. A production hardening step is moving the refresh token to an `HttpOnly; Secure; SameSite` cookie with CSRF protection and keeping only the short-lived access token in memory.
- **Frontend test scope**: Vitest covers pure logic and the API client; component/page rendering is not covered by automated DOM tests (no jsdom/Testing Library), and the UI was exercised manually against the running backend.
- **No email verification / password reset**: out of scope for this brief.
- **Actuator exposure**: convenient for the demo/Compose stack; restrict at the network layer in production.
- Possible additions: OpenAPI-generated TypeScript client, BRIN/partitioning on `click_events`, GeoIP enrichment, custom domains, Redis Cluster support, Testcontainers-based test profile for CI (the current integration tests accept env overrides for exactly this).

---

## Project layout

```
linkpulse/
├── pom.xml
├── Dockerfile
├── .dockerignore
├── docker-compose.yml
├── loadtest/
│   └── redirect-load.js              # k6 redirect load test
├── monitoring/
│   ├── prometheus/prometheus.yml
│   └── grafana/
│       ├── provisioning/datasources/prometheus.yml
│       ├── provisioning/dashboards/dashboards.yml
│       └── dashboards/linkpulse.json # 13-panel dashboard
├── frontend/
│   ├── Dockerfile                    # Node 22 build → nginx 1.27
│   ├── nginx.conf                    # SPA at /app/, API proxy, short-link pass-through
│   ├── package.json
│   ├── vite.config.ts                # base /app/, dev proxy to :8080
│   └── src/
│       ├── lib/                      # api client, dates, formatting (+ Vitest tests)
│       ├── context/                  # AuthContext, ToastContext
│       ├── components/               # layout, charts, modals, tables, admin overview
│       ├── pages/                    # Login, Register, Dashboard, Links, Analytics, Admin, 404
│       ├── App.tsx / main.tsx
│       └── styles.css                # design system
└── src/
    ├── main/
    │   ├── java/com/linkpulse/…      # modular monolith (see Architecture)
    │   └── resources/
    │       ├── application.yml
    │       ├── scripts/token_bucket.lua
    │       └── db/migration/V1__init.sql
    └── test/
        ├── java/com/linkpulse/…      # unit + integration tests
        └── resources/application-test.yml
```
