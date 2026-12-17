# Deployment Preparation — PolyglotMesh

This guide prepares a production-like, same-origin deployment of PolyglotMesh:
an nginx web container serves the built React frontend and proxies `/api/` to a
private Spring Boot backend container, which stores saved programs in a named
H2 volume. It also records exactly what was and was not verified on the
development machine.

> **Verification boundary (17 December 2026).** The backend production profile,
> CORS behavior, packaged jar and frontend builds were exercised on the
> development machine: the full backend suite passed 293 tests, a live
> production-profile jar passed 46/46 checks and the frontend passed 91 tests,
> lint and both builds. **Docker and nginx are not installed there**, so the
> Dockerfiles, compose file and nginx configuration were statically prepared
> and reviewed but **not built or run**. Validate them with `docker compose
> build` and `docker compose up` on a Docker-capable host before relying on
> them.

---

## 1. Topology

```
Browser
   │  HTTPS (terminate TLS at the edge / load balancer or add TLS to nginx)
   ▼
web container (nginx :80)
   ├── /              -> built frontend files (SPA fallback to index.html)
   ├── /api/          -> backend:8080 (private compose network)
   └── /actuator/health -> backend:8080 (public health probe)
                         everything else under /actuator is blocked

backend container (Spring Boot + Spring profile "prod" :8080)
   └── /app/data/polyglotmesh* -> named volume "polyglotmesh-data"
```

- **Same-origin browser traffic.** The frontend is built with
  `VITE_API_BASE_URL=/`, so it requests `/api/...` from nginx on its own origin.
  No cross-origin preflight is needed in this topology.
- **Only `web` publishes a host port** (`POLYGLOTMESH_HTTP_PORT`, default
  `8080`). `backend` has no published port and is reachable only on the compose
  network.
- **SPA routes work on reload.** nginx falls back to `index.html` for React
  Router paths such as `/login`, `/register` and `/workspace`.
- **Request size.** nginx allows up to 2 MiB so the backend's 1 MiB guarded-body
  limit still returns its own JSON `413 ApiError` rather than an nginx HTML page.
- **Execution timeout.** nginx's `/api/` read timeout is 120 s, above the
  frontend's 90 s execution timeout.

## 2. Supplied deployment files

| File | Purpose |
|---|---|
| `backend/Dockerfile` | Runtime image for the prebuilt executable jar, non-root `polyglotmesh` user, `/app/data` data directory, `SPRING_PROFILES_ACTIVE=prod` |
| `backend/.dockerignore` | Sends only the packaged jar from `backend/target/` into the build context |
| `backend/src/main/resources/application-prod.properties` | Production profile: disables OpenAPI/Swagger UI, exposes only `health,info` actuator endpoints, trusts forwarded headers for HTTPS cookie security |
| `frontend/Dockerfile` | Multi-stage Node 22 build (`npm ci`, `npm run build` with `VITE_API_BASE_URL=/`) and nginx runtime |
| `frontend/nginx.conf` | SPA serving, `/api/` reverse proxy, health-only actuator exposure, security headers, blocked docs/metrics paths and preservation of an edge proxy's `X-Forwarded-Proto: https` |
| `frontend/.dockerignore` | Excludes local `node_modules`, `dist` and `.env*` files from the image build |
| `docker-compose.yml` | Private backend + public nginx web service + persistent named H2 volume |
| `.env.example` | Compose secret/database/port/CORS template; copy to gitignored `.env` |
| `frontend/.env.example` | Frontend API base URL template for local development |

No real secret, database file, generated jar, `dist/` directory or `.env` file is
committed.

## 3. Environment variables

| Variable | Where | Required | Default / notes |
|---|---|---|---|
| `POLYGLOTMESH_JWT_SECRET` | backend | **Yes** | At least 32 random bytes. Backend fails fast when missing or short. Generate with `openssl rand -base64 48`. Never commit it. |
| `SPRING_PROFILES_ACTIVE` | backend | In compose/Dockerfile | `prod`. Removes Swagger/OpenAPI and metrics exposure and enables trusted proxy headers. |
| `POLYGLOTMESH_DB_URL` | backend | No | `jdbc:h2:file:/app/data/polyglotmesh;DB_CLOSE_ON_EXIT=FALSE` in compose. Keep it under `/app/data` to use the persistent volume. |
| `POLYGLOTMESH_DB_USERNAME` | backend | No | `sa` |
| `POLYGLOTMESH_DB_PASSWORD` | backend | No | Empty by default. Supply a secret through the deployment environment for stronger database isolation. |
| `POLYGLOTMESH_CORS_ALLOWED_ORIGINS` | backend | No for same-origin | Comma-separated **exact** browser origins. Development default: `http://localhost:5173,http://127.0.0.1:5173`. Only needed when the browser calls the API cross-origin. Wildcards are never allowed with credentials. |
| `POLYGLOTMESH_HTTP_PORT` | compose | No | Host port published by nginx, default `8080`. |
| `VITE_API_BASE_URL` | frontend build | No | Build-time only. Default when unset: `http://localhost:8080` (local development). Compose passes `/` for same-origin requests behind nginx. Do not set it to an empty string; use `/` for same-origin. |

Additional backend settings in `application.properties` remain overridable via
environment variables (for example `SERVER_PORT`,
`POLYGLOTMESH_SECURITY_MAX_REQUEST_BYTES`, execution/rate-limit properties).
The database driver is pinned to H2 in this build; using another database
requires adding its JDBC driver and verifying the schema.

## 4. Container deployment runbook

These commands are for a machine with Docker Engine and Docker Compose v2.
They were **not executed during Day 31** because Docker is absent on the
development machine.

```powershell
# From the repository root
Copy-Item .env.example .env
# Edit .env and set POLYGLOTMESH_JWT_SECRET to a long random value, e.g.
#   openssl rand -base64 48

# Build the backend jar first: the backend image packages this artifact.
Set-Location backend
mvn -DskipTests package
Set-Location ..

# Build images and start the stack
docker compose build
docker compose up -d

# Check status and logs
docker compose ps
docker compose logs backend
```

Open `http://localhost:8080` (or the port set in `POLYGLOTMESH_HTTP_PORT`),
register an account, save a program and run it.

### Post-start checks

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health   # status UP
curl.exe -i http://localhost:8080/v3/api-docs             # expect 404
curl.exe -i http://localhost:8080/actuator/metrics        # expect 404
curl.exe -i http://localhost:8080/swagger-ui.html         # expect 404
```

Also confirm in the browser that `/workspace` still loads after a full page
reload (SPA fallback) and that Save / Save Changes / Delete work through the
same-origin `/api/programs` path.

### TLS and forwarded headers

The supplied nginx container listens on plain HTTP. For any non-local
deployment, terminate TLS at a trusted edge proxy/load balancer in front of
`web`, or add TLS to nginx. When TLS terminates at the edge, make sure the edge
sends `X-Forwarded-Proto: https` to nginx: the supplied `nginx.conf` preserves
that exact value through a `map` and otherwise forwards its own scheme
(`http`). If `web` is reachable directly, only rely on the `Secure` flag when
the site is actually served over HTTPS.

The `prod` profile sets `server.forward-headers-strategy=native` so Spring's
`request.isSecure()` is true behind that trusted proxy and the session cookie
receives the `Secure` flag. **Do not publish the backend port directly** when
using the prod profile: a directly reachable backend would trust client-supplied
forwarded headers. The supplied compose file keeps the backend on the private
network and has nginx overwrite `X-Forwarded-Host` and `X-Forwarded-For`, and
forward `X-Forwarded-Proto` from the trusted edge (or its own `http` scheme).

### Data volume, backup and removal

- The H2 database lives in the named volume `polyglotmesh-data` mounted at
  `/app/data`. `docker compose down` keeps the volume; `docker compose down -v`
  permanently deletes it.
- Back up the volume (or the `polyglotmesh*.mv.db` file) before upgrades.
- Saving a new program is durable at the database-row level, but **accounts
  remain in memory** (see limitations below).

## 5. Local production-profile verification without containers

The backend production profile can be exercised directly on the packaged jar
with a temporary H2 file and port:

```powershell
$env:POLYGLOTMESH_JWT_SECRET = "replace-with-at-least-32-random-bytes"
$env:SPRING_PROFILES_ACTIVE = "prod"
$env:SERVER_PORT = "18080"
$env:POLYGLOTMESH_DB_URL = "jdbc:h2:file:C:/temp/polyglotmesh-day31;DB_CLOSE_ON_EXIT=FALSE"
& "$env:JAVA_HOME\bin\java.exe" -jar backend/target/polyglotmesh-backend-0.0.1-SNAPSHOT.jar
```

In this mode `/actuator/health` returns `200`, while `/actuator/metrics`,
`/v3/api-docs` and `/swagger-ui.html` return `404`. Do not expose this process
directly to untrusted networks; the production profile expects the private
reverse-proxy arrangement above.

For a same-origin frontend build:

```powershell
Set-Location frontend
$env:VITE_API_BASE_URL = "/"
npm ci
npm run build
```

Serve `dist/` behind the supplied nginx configuration (or an equivalent reverse
proxy). Plain `npm run preview` does not proxy `/api`; use the default local
development flow (`npm run dev` with `VITE_API_BASE_URL` unset or
`http://localhost:8080`) for local browser testing without a proxy.

## 6. Security checklist before exposure

1. **TLS at the edge** and verify the session cookie has `Secure`, `HttpOnly`
   and `SameSite=Lax` on HTTPS responses.
2. **Keep the backend private**; expose only nginx, and keep `/v3/api-docs`,
   `/swagger-ui*` and `/actuator/metrics` blocked as supplied.
3. **Use a unique strong JWT secret** from a secret manager or deployment
   environment. Rotating it invalidates all existing sessions.
4. **Replace or protect the default H2 credentials** and persist/back up the
   volume.
5. **Set exact CORS origins only if cross-origin access is actually required.**
   Never use `*` with credentials.
6. **Decide on authentication persistence** before treating saved programs as
   production-durable (see next section).
7. **Review execution isolation.** Java and native programs are
   process-isolated, not OS-sandboxed; use a disposable, network-restricted
   host/container with resource limits for untrusted public code. The supplied
   image does not install native compilers/interpreters, so C, C++, Rust, Go
   and R report `available: false` there unless a derived image adds them.

## 7. Known deployment limitations

1. **Accounts are still in memory.** `UserStore` is process-local. Although
   program rows persist in H2, after a backend restart previously registered
   accounts are gone; re-registering an email gets a new account UUID and old
   rows are not reachable through the API. Container restarts therefore have
   the same account-continuity limitation as local restarts. Account
   persistence/migration is required before saved programs are durable for end
   users across restarts.
2. **The supplied container artifacts are not runtime-verified here.** Docker
   and nginx were unavailable on the development machine. The compose file,
   Dockerfiles and nginx configuration received static review only; container
   builds, health checks, permissions and proxy behavior must be validated on
   a host with Docker.
3. **Single-instance storage.** Embedded H2 file mode is intended for one
   backend instance; it is not a shared clustered database. There is no schema
   migration tool (idempotent `schema.sql` only).
4. **Native language availability differs by host/image.** The base backend
   image embeds Java, Python and JavaScript runtimes. C, C++, Rust, Go and R
   require toolchains on the host/derived image; Ruby is not implemented as an
   executor. `GET /api/languages` reports the truth per process.
5. **Execution limits are per process and in memory.** Rate/concurrency limits
   reset on restart and are not shared across replicas.
6. **No server-side logout revocation.** Logout clears the browser cookie;
   stateless JWTs remain valid until expiry if copied elsewhere. Rate limiting,
   login throttling and account lockout are not implemented.
