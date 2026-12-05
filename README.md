# LifeIndex

A personal growth tracker that turns daily goals and journal reflections into an illustrative index starting at 100. Built with Spring Boot, PostgreSQL and React, LifeIndex combines a stock-style dashboard with a searchable journal, animated charts, themes and milestone reminders. The index is a reflection tool, not a measure of personal worth.

## How it works

1. Commit a morning plan, then write an evening reflection describing what you achieved.
2. With consent, Gemini suggests goal completion percentages and a bounded progress assessment with an explanation. Unknown progress is left blank. Offline mode requires manual percentages.
3. Review or correct the suggested percentages, then confirm. Java calculates the index movement and saves the reflection and breakdown together.

## Architecture

```mermaid
flowchart LR
    UI[React dashboard] -->|REST / JWT| C[Controllers]
    C --> S[Services]
    S --> A[Gemini client]
    A -->|Validated JSON| S
    S --> E[Scoring engine]
    S --> R[JDBC repositories]
    R --> DB[(PostgreSQL)]
```

The controllers handle HTTP, services coordinate the workflow, repositories own SQL, and the scoring engine is pure Java. Flyway manages the database schema. Spring Security uses BCrypt and JWT for authentication.

A reflection is saved before the external API call, which runs **outside** the database transaction. The validated evaluation preview is stored on the server, so reviewing or correcting goal completion does not require another API call. The final transaction locks the user's row, checks the preview revision, inserts the growth event and marks the check-in evaluated. Editing the reflection invalidates its preview. A unique check-in ID prevents duplicate index updates. Failed requests can be retried manually; simultaneous preview requests can still make more than one provider call.

### Scoring

The model returns an assessment from −2 to +2; it never supplies a price. Three terms determine the percentage change:

- Progress: `0.5 × assessment` (zero when the assessment is ambiguous).
- Adaptation: `0.25 × (assessment − mean of last 7 eligible assessments)`; omitted with no history, ambiguous input or rest/context days.
- Goals: `2 × mean goal completion fraction − 1` (zero for an empty plan). All goals have equal weight, and each completion percentage is capped at 100. Partial progress counts. For example, 80% completion contributes +0.60%; an AI assessment of +2 adds +1.00% before adaptation.

The combined change is capped at ±3%, rounded to two decimal places after applying it to the index, and bounded to an index of 1–1 billion. Rest/context informs the assessment but no longer forces a zero score; committed goals still count. Necessary rest without commitments can be neutral. Scores are illustrative and depend on the reported intentions and evidence, not on moral judgments about activities.

`simple-v4` is the current version (same numeric formula as v3, with confirmed AI-suggested goal progress). Earlier events remain unchanged. Older unfinished drafts with a zero percentage are treated as unreported, because the old UI could not distinguish a deliberate zero from an untouched slider. Flyway migration V3 adds storage for the review preview. Previous entries are not re-evaluated.

## Run locally

Requirements: Docker Desktop (or Docker Engine with Compose). From the repository root:

```bash
if [ ! -f .env ]; then
  printf 'DB_PASSWORD=%s\nJWT_SECRET=%s\nAI_ANALYSIS_MODE=synthetic\n' \
    "$(openssl rand -hex 24)" "$(openssl rand -base64 48)" > .env
fi
docker compose up --build -d
```

Open **http://localhost:3001**. Backend: port 8082. PostgreSQL stays on the internal network. Stop with `docker compose down`, never `down -v` unless deliberately deleting your data.

Existing simplified-version users: keep your `.env` and Compose volume (`lifeindex-simple_simple_data`). Flyway validates and applies pending migrations automatically. Do not connect this version to the older Antigravity or MUB database.

### Gemini mode

Get a key from [Google AI Studio](https://aistudio.google.com/api-keys) and choose a structured-output model available to your project. Set these server-side values in `.env`:

```dotenv
AI_ANALYSIS_MODE=gemini
GEMINI_API_KEY=your_actual_key
GEMINI_MODEL=your_available_model_id
```

Recreate the backend (`docker compose up -d --force-recreate backend`) and enable external AI consent in Settings. Use fictional journal entries when testing free-tier APIs. Never commit `.env`. The provider is shown in each saved evaluation.

### Tests

```bash
cd backend && ./mvnw test -B
# From the repository root, with Compose running in synthetic mode:
python3 scripts/smoke_test.py
```

CI runs backend and frontend checks and a Compose smoke test covering authentication, goal locking, duplicate submissions, data ownership and index history. The smoke test does not call Gemini.

## Scope

Single-node portfolio application, with synchronous AI calls, manual retries and independent milestone reminders. No distributed queue, automatic milestone price changes or historical replay. Public hosting requires additional abuse protection and rate limiting; use synthetic mode for an unrestricted demo. Profile images are public by username, so upload non-sensitive images only.
