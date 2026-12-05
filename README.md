# LifeIndex

**Adaptive personal growth simulator**

LifeIndex turns daily goals and journal reflections into a stock-style personal growth index starting at 100. It uses Gemini to understand reported progress and a deterministic Java scoring engine to calculate explainable index movements. The index is a reflection tool, not a measure of personal worth.

<!-- After deployment, add the Live Demo link here. -->
<!-- Add a dashboard screenshot: ![LifeIndex dashboard](docs/dashboard.png) -->

## Features

- **Daily check-ins:** commit morning goals, write evening reflections and track milestones.
- **AI-assisted evaluation:** Gemini suggests goal completion percentages and contextual assessments for review before saving.
- **Adaptive scoring:** partial achievements and recent performance influence a versioned scoring formula.
- **Consistent updates:** atomic PostgreSQL transactions prevent duplicate index movements.
- **Interactive dashboard:** animated charts, searchable journal history, score breakdowns and light/dark themes.

## Architecture

```mermaid
flowchart TD
    UI[React dashboard] -->|REST / JWT| C[Controllers]
    C --> S[Services]
    S --> A[Gemini API client]
    A -->|Structured JSON| S
    S --> E[Scoring engine]
    S --> R[JDBC repositories]
    R --> DB[(PostgreSQL)]
```

The backend follows a layered Spring Boot architecture. Repositories handle SQL, Flyway manages migrations, and Spring Security handles JWT authentication with BCrypt password hashing.

Journal drafts are saved before calling Gemini, outside the database transaction. The validated preview is stored for review; unknown goal progress requires user input. Confirmation locks the user's database row, checks the preview revision and saves the growth event atomically. A unique check-in ID prevents duplicate index updates.

### Scoring

Gemini returns a progress assessment from −2 to +2, not an index price. Java combines three percentage-point contributions:

- Progress: `0.5 × assessment`
- Adaptation: `0.25 × (assessment − mean of last 7 eligible assessments)`
- Goals: `2 × mean goal completion fraction − 1`

Context and available history determine which terms apply. Daily movement is capped at ±3%. Historical scores retain their original scoring version.

For example, studying 8 hours toward a 10-hour goal with an assessment of +2 and no historical baseline yields **+1.60%**, moving the index from 100.00 to 101.60.

## Run locally

Requirements: Docker with Compose, Bash and OpenSSL.

```bash
if [ ! -f .env ]; then
  printf 'DB_PASSWORD=%s\nJWT_SECRET=%s\nAI_ANALYSIS_MODE=synthetic\n' \
    "$(openssl rand -hex 24)" "$(openssl rand -base64 48)" > .env
fi
docker compose up --build -d
```

Open [http://localhost:3001](http://localhost:3001). The default offline mode requires no API key. Stop with `docker compose down` to preserve database data.

### Enable Gemini

Create a key in [Google AI Studio](https://aistudio.google.com/api-keys) and configure `.env` with an available structured-output model:

```dotenv
AI_ANALYSIS_MODE=gemini
GEMINI_API_KEY=your_api_key
GEMINI_MODEL=your_available_model_id
```

Run `docker compose up -d --force-recreate backend` and enable AI consent in Settings. Never commit `.env`; use fictional entries when testing free-tier APIs.

## Tests

```bash
(cd backend && ./mvnw test -B)
# With Compose running in synthetic mode:
python3 scripts/smoke_test.py
```

GitHub Actions runs backend tests, frontend build checks and a Compose smoke test covering authentication, goal locking, duplicate submissions, data ownership and index history.

## Scope

Single-node application with synchronous AI calls, manual retries and milestone reminders. Concurrent preview requests may repeat API calls, but not index updates. Public hosting needs abuse protection and rate limits; use offline mode for an unrestricted demo. Profile images are public.
