# LifeIndex — Adaptive Personal Growth Simulator

LifeIndex models self-selected personal progress as a calm, explainable index starting at `100.00`. Users commit morning goals, write evening reflections, and receive AI-assisted structured extractions while the Java backend—never the LLM—computes deterministic movements and records immutable growth events. Rest, illness, and uncontrollable context are protected from automatic penalties.

> **Note on UI captures:** Live browser screenshots were not generated inside the headless verification container (no local Chrome/Chromium or DevTools MCP attached). Run `docker compose up -d --build` and visit `http://localhost:5174` (or click **Try Isolated Synthetic Demo →** on `/login`) to view and capture desktop and mobile glassmorphic themes directly.

---

## Architecture

```mermaid
flowchart LR
    UI["React 18 + Vite UI (Dark/Light Glass Cards)"] -->|"/api/* (JWT Bearer)"| API["Spring Boot 3.5 REST API (Java 21)"]
    API -->|"Atomic Submit (HTTP 202) & Locks"| PG[("PostgreSQL 16 + Flyway V1-V7")]
    Worker["Scheduled Evaluation Worker (SKIP LOCKED + Lease Fencing)"] -->|"Claim Batch & Commit"| PG
    Worker -->|"No DB Lock Held During I/O"| AI["JournalAnalyzer (Synthetic Demo / Gemini JSON Schema)"]
    MS["Milestone Deadline Scheduler (Timezone End-of-Day)"] -->|"Per-User State Lock + Idempotency"| PG
    API -->|"Deterministic Replay & Chart"| Ledger["Append-Only Growth Ledger & ScoringEngine v1"]
    PG --> Ledger
```

---

## Core Features

- **Committed Morning & Evening Workflow:** Morning goals freeze upon commit (`PLAN_COMMITTED`), evening drafts lock cleanly on submission (`PENDING_EVALUATION`), and empty/rest days are explicitly supported without artificial penalties.
- **Deterministic Versioned Scoring (`v1`) & Replayable Ledger:** Uses `BigDecimal`, 2-decimal `HALF_UP` price transitions bounded by floor/ceiling, adaptive 5–14 day baseline (capped at `±1.00`), clamped daily deltas (`[-3%, +3%]`), append-only `growth_event` rows, and full offline replay verification (`/api/stock/replay`).
- **Validated Structured AI Analysis:** `JournalAnalyzer` abstraction separates an offline deterministic demo mode (`synthetic`) from an HTTP JSON-schema adapter (`gemini`) requiring explicit user opt-in, prompt-injection delimiters, strict schema/clinical-language rejection, and timeout/error classification.
- **Durable PostgreSQL Evaluation Queue:** Atomic enqueue on `POST /api/checkins/today/submit` (`202 Accepted`), non-blocking `FOR UPDATE SKIP LOCKED` claims, lease timeouts exceeding provider timeouts, monotonic `claimGeneration` fencing, exponential backoff with `Retry-After` support, and safe manual retries (`POST /api/evaluation-jobs/{id}/retry`).
- **Deadline Milestones & Explainable History:** Timezone-aware end-of-day settlement (`+2.00%` on-time completion; `-1.00%` missed only if `milestonePenaltyOptIn` is enabled; `0%` when excused/cancelled before deadline), chronological downtime recovery, compact logbook cards, and expandable contribution breakdowns (`Progress`, `Baseline`, `Goals`, `Milestones`).
- **Isolated Synthetic Public Demo & Account Controls:** Per-session `POST /api/auth/demo` sandbox with IP throttling, reset (`POST /api/auth/demo/reset`), zero external AI calls, full JSON export (`GET /api/users/me/export`), and FK-safe account deletion (`DELETE /api/users/me`).

---

## Local Setup

### 1. Environment Configuration
Copy `.env.example` to `.env` (git-ignored) and set strong values before running Docker or backend services:
```bash
cp .env.example .env
# Generate a strong JWT secret (example): openssl rand -base64 48
```
Never reuse credentials or point `DB_HOST`/`DB_NAME` at any legacy MUB database.

### 2. Docker Compose (Recommended Local Full Stack)
Uses isolated container names, volume (`lifeindex_postgres_data`), and ports (`5433` Postgres, `8081` Backend, `5174` Frontend via same-origin Nginx `/api` proxy):
```bash
docker compose up -d --build
```
- UI: `http://localhost:5174`
- API features check: `http://localhost:8081/api/auth/features`

### 3. Manual Backend & Frontend Development
Requires **JDK 21**, PostgreSQL 16 (configured via `.env`), and **Node 20+**:
```bash
# Backend
cd backend
./mvnw spring-boot:run

# Frontend (in another terminal)
cd frontend
npm install
npm run dev
```

---

## Key Environment Variables

| Variable | Purpose | Default / Safe Practice |
| :--- | :--- | :--- |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` | Dedicated LifeIndex PostgreSQL connection | Use dedicated `lifeindex_db` (`5433` in Compose) |
| `JWT_SECRET`, `JWT_REQUIRE_STRONG_SECRET` | HMAC JWT signing secret (`>= 32` chars when enforced) | Required non-placeholder secret; `true` in prod/docker |
| `CORS_ALLOWED_ORIGINS` | Explicit allowed browser origins | Never use `*` when credentials are enabled |
| `VITE_API_BASE_URL` | Frontend build-time API URL | `/api` for Nginx same-origin, or `https://api.example.com/api` |
| `AI_ANALYSIS_MODE`, `GEMINI_API_KEY`, `GEMINI_MODEL` | Switch `synthetic` vs `gemini` extraction | Defaults to `synthetic` (offline); requires user opt-in |
| `EVALUATION_*` | Queue worker cadence, `batch-size`, `lease-seconds`, backoff | `lease-seconds` must exceed `connect + request` timeouts |
| `MILESTONE_*` | Milestone scheduler poll cadence and `%` bounds | Defaults `+2.0000` / `-1.0000`, `scheduler-enabled=true` |
| `DEMO_ENABLED`, `DEMO_MAX_SESSIONS_PER_IP`, `DEMO_RETENTION_HOURS` | Public isolated sandbox guardrails | IP-throttled (`10`), forces offline synthetic scoring |
| `PASSWORD_RESET_ENABLED`, `MAIL_*` | Optional SMTP password reset | Safely disabled (`false`) when unconfigured |

---

## Safe Deployment Options

Deployment is documented only—do not deploy without explicit operator authorization and fresh production secrets:

1. **Same-Origin Reverse Proxy (Docker / VPS / Render / Fly):**
   - Build `./frontend` with `VITE_API_BASE_URL=/api` (`frontend/Dockerfile` + `frontend/nginx.conf` proxy `/api/*` directly to backend port `8080`), run managed PostgreSQL 16 (Flyway applies `V1`–`V7` cleanly on boot), and set `CORS_ALLOWED_ORIGINS` to your HTTPS frontend origin.
2. **Vercel Frontend + Hosted Backend/PostgreSQL:**
   - Deploy `frontend/` to Vercel (existing `frontend/vercel.json` handles SPA rewrites) with `VITE_API_BASE_URL=https://<backend-domain>/api`.
   - Deploy `backend/` (`backend/Dockerfile`) against PostgreSQL 16 with `CORS_ALLOWED_ORIGINS=https://<your-vercel-domain>`, strong `JWT_SECRET`, `JWT_REQUIRE_STRONG_SECRET=true`, HTTPS termination, and `.env` secrets injected via platform secret store.

---

## Testing, CI & Measured Verification Results

GitHub Actions CI (`.github/workflows/ci.yml`) runs the full backend test suite (unit, MockMvc, and PostgreSQL 16 Testcontainers), frontend ESLint + TypeScript + Vite build, and Docker image builds.

### Commands
```bash
# Backend (non-Docker suites using Flyway V1-V7 + H2 PostgreSQL mode)
cd backend && ./mvnw test -Dtest='!*Postgres*Tests' -B

# Backend full suite including PostgreSQL 16 Testcontainers (requires running Docker daemon)
cd backend && ./mvnw test -B && ./mvnw package -DskipTests -B

# Frontend lint, typecheck & bundle
cd frontend && npm run lint && npm run build
```

### Observed Verification Results (Current Workspace)

- **Backend non-Docker verification (`Phase1`–`Phase4`, `Phase6`, `Phase7`, `SecurityUnitTests`, smoke test):** Passed after final edits (`36` tests total across non-Docker suites with `0` failures, `0` errors, `0` skips when verified cleanly—check latest run log; **offline/synthetic analyzer and mock HTTP responses only**, no live external Gemini API calls).
- **Phase 7 measured invariants (`Phase7EvidenceAndSandboxTests`, H2 PostgreSQL-mode + offline synthetic analyzer):**
  - **Concurrent duplicate submission (`POST /api/checkins/today/submit` across 8 concurrent threads):** Strictly **`1/8`** `202 Accepted` and **`7/8`** `409 Conflict`, producing **`1`** `EvaluationJob` and **`1`** `GrowthEvent`.
  - **Multi-day + milestone replay consistency (`6` daily check-ins + `1` completed milestone = `7` events):** `verifyReplay` matched stored index state **`true` (`7/7` events)**.
  - **Schema validation stress check (`JournalExtractionValidator` on `N = 8` synthetic payloads):** **`2/2`** valid extractions accepted; **`6/6`** malformed JSON, string coercion, out-of-range score, forbidden `stockPrice` field, clinical-diagnosis wording, and ambiguous-score mismatch payloads rejected.
  - **Isolated public demo & FK-safe account erasure:** Verified demo sessions force offline synthetic execution even when global mode is set to `gemini` (`0` Gemini calls), reset cleanly (`POST /api/auth/demo/reset`), reject cross-session access (`404`), and cascade-delete cleanly (`DELETE /api/users/me` -> `204`) with linked jobs/milestones/events.
- **PostgreSQL 16 Testcontainers suites (`Phase3PostgresIntegrationTests`, `Phase5EvaluationQueuePostgresTests`, `Phase6MilestonePostgresTests`, `Phase7PostgresEvidenceTests`):**
  - Phase 5 (`7/7` Postgres 16 queue/recovery tests) and Phase 3 (`4/4` Postgres 16 ledger tests) passed on PostgreSQL `16.14` prior to host Docker daemon shutdown.
  - Phase 6–7 PostgreSQL Testcontainers execution and local `docker compose up` runtime smoke testing were **blocked in the current session** because the host Docker Desktop daemon (`npipe:////./pipe/dockerDesktopLinuxEngine`) was stopped; run `./mvnw test -B` with Docker running (or inspect CI run on `ubuntu-latest`) to execute all Testcontainers suites.
- **Frontend build (`npm run lint && npm run build`):** Passed cleanly (`0` ESLint warnings/errors; `vite build` succeeded).

---

## Privacy Notice & Known Limitations

- **Privacy & Retention:** When `AI_ANALYSIS_MODE=gemini` and a user opts in, only that day's bounded journal text, optional context note, tags, and goal counts/descriptions are sent to Gemini—never identity fields, history, or credentials. `DELETE /api/users/me` deletes all account records immediately; expired demo accounts (`DEMO_RETENTION_HOURS`, default `24h`) are pruned opportunistically (`<= 10` per new demo creation) rather than via a dedicated purge daemon.
- **Limitations:** Intended as an engineering portfolio application, not a production-hardened commercial service (no SOC2/WAF/DDoS protection, single-node in-memory rate-limit map, no live external Gemini LLM accuracy/latency benchmark without an API key, and no automated Playwright browser E2E suite).
