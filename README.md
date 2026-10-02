<div align="center">
  <h1>LifeIndex</h1>
  <p><em>Adaptive Personal Growth Simulator — progress tracked calmly as an explainable index starting at 100.</em></p>
</div>

---

## Phase 1 Foundation

LifeIndex evolves the My Unfinished Business (MUB) workspace into an adaptive personal growth simulator while preserving its glassmorphic monochrome design system.

### Local Setup (Dedicated LifeIndex Database)

1. Copy `.env.example` to `.env` and set `DB_PASSWORD` and a strong `JWT_SECRET` (for example, `openssl rand -base64 48`). Never commit `.env`.
2. Ensure you use a dedicated database (`lifeindex_db`) and never connect to any existing MUB database.
3. With Docker Compose (uses isolated ports `5433`, `8081`, `5174`):
   ```bash
   docker compose up --build
   ```
4. Or run backend and frontend separately:
   ```bash
   cd backend && ./mvnw spring-boot:run
   cd frontend && npm install && npm run dev
   ```
