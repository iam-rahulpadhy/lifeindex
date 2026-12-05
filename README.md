# LifeIndex

LifeIndex turns a daily plan and an evening journal into an illustrative personal progress index starting at 100. It keeps the glassmorphic MUB interface, with themes, animated charts, a searchable logbook, and milestone reminders. The index is a reflection tool, not a measure of personal worth.

## How it works

Commit up to ten goals for the day, record which ones you completed, and write a reflection. Gemini (when configured and consented to) extracts a bounded assessment and a short summary. Java calculates the index change; the model never supplies an index price. Offline mode uses goal completion only and is explicitly labelled as a synthetic demonstration.

```mermaid
flowchart LR
    UI[React dashboard] -->|REST / JWT| API[Spring Boot]
    API --> DB[(PostgreSQL)]
    API -->|Consented journal| AI[Gemini API]
    AI -->|Validated JSON| S[Java scoring]
    S -->|Atomic history update| DB
    API -->|Index and history| UI
```

The scoring policy uses three simple terms:

- Progress: `0.5 × assessment`, with assessment in `[-2, 2]`.
- Adaptation: `0.25 × (assessment − mean of last 7 eligible assessments)`, only when history exists.
- Goals: `2 × completion ratio − 1`, or zero for an empty plan.

Ambiguous assessments contribute no progress or adaptation; a marked rest day is neutral. The total is capped at ±3%, applied to the previous index and rounded to two decimals. The index is bounded between 1 and 1 billion. The displayed applied percentage reflects actual rounded movement.

The backend saves the reflection before calling the model. The network request runs **outside** the database transaction. A second transaction locks the user's row, checks that the draft has not changed, and atomically inserts the growth record and marks the check-in evaluated. A unique check-in ID prevents duplicate growth records. If the API fails, the saved draft can be submitted again. Concurrent requests can still make duplicate external calls; there is no durable worker or exactly-once provider guarantee.

## Stack

Java 21, Spring Boot, Spring JDBC, PostgreSQL, Flyway, BCrypt/JWT, Java HttpClient, React/TypeScript, Tailwind, Docker Compose. No JPA/Hibernate, message broker or background job queue.

## Run locally

This rewrite uses a **new database schema and isolated Compose project** (`lifeindex-simple`, volume `lifeindex-simple_simple_data`). Do not point it at the old LifeIndex or MUB database. Old accounts and records are not migrated. Register a fresh local account.

From the project directory, create local secrets (only if `.env` doesn't exist):

```bash
if [ ! -f .env ]; then
  printf 'DB_PASSWORD=%s\nJWT_SECRET=%s\nAI_ANALYSIS_MODE=synthetic\n' \
    "$(openssl rand -hex 24)" "$(openssl rand -base64 48)" > .env
fi
docker compose up --build -d
docker compose ps
```

Open **http://localhost:3001**. The backend is available on localhost:8082. If either port is occupied, set `FRONTEND_PORT` or `BACKEND_PORT` in `.env`. PostgreSQL is not exposed on a host port.

Test with fictional data first. Stop with `docker compose down` (without `-v`, which would delete this version's data).

### Enable Gemini (optional)

Create a key in Google AI Studio: https://aistudio.google.com/api-keys. Choose a model your API project currently permits for structured output. No model ID or paid subscription is assumed. Put the key and exact model ID only in `.env`:

```dotenv
AI_ANALYSIS_MODE=gemini
GEMINI_API_KEY=your_actual_key
GEMINI_MODEL=your_available_model_id
```

Run `docker compose up -d --force-recreate backend`, refresh the page, enable external AI consent in Settings, then submit a fictional reflection. Offline mode needs no key. Do not send sensitive personal information to a free-tier API. Profile images are public by username; upload only non-sensitive images.

### Tests

```bash
cd backend && ./mvnw test -B
# From the project root, while Compose is running in synthetic mode:
python3 scripts/smoke_test.py
```

The smoke test creates and deletes two temporary accounts, checks authentication, ownership, goal locking, concurrent duplicate submission, growth history, milestones and account deletion through the frontend proxy. It does not call Gemini. For a custom frontend port, set `LIFEINDEX_URL=http://localhost:YOUR_PORT`.

## Scope

Milestones are independent deadlines, with no automatic bonuses or penalties. The application has no password-reset email, anonymous sandbox, automatic background retry, distributed leases, or historical event replay. It is a local/portfolio prototype. Public hosting requires rate limits, abuse protection and additional security testing; leave public demos in synthetic mode unless those controls are in place.

## Verification of this rewrite

- Java source and test syntax parsed with JDK 21; the pure scoring class compiled and passed six examples plus 10,000 randomized invariant checks.
- All 23 TypeScript files passed syntax parsing. Original CSS and Tailwind configuration are unchanged.
- Full Maven compilation/tests, frontend typecheck/build, PostgreSQL smoke test, Docker startup, browser appearance and live Gemini evaluation remain unverified in the rewrite environment because dependency downloads and Docker were unavailable. Run the local tests before replacing the old repository or deploying.
