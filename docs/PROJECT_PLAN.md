# CodePong — Product & Delivery Blueprint

## 1. Vision
CodePong is an offline-first LAN party game for programmers: everyone gets a coding challenge at the same time, solves it on their own machine for their own generated input, and the first correct submission wins the round.

The project will be open source under GPL-3.0.

---

## 2. Core Gameplay Summary
1. Organizer starts one Dockerized server in LAN.
2. Participants open the web app, enter display name, receive a secret token.
3. Players run a **pre-game test round** to validate local tooling and API calls using the same input/submit endpoints as normal rounds.
4. Organizer starts gameplay based on event setting:
   - manual start by organizer, or
   - auto-start when all players are in ready state.
5. Live rounds begin:
   - players read problem statement/standings in the web UI,
   - fetch personalized input via direct REST call from their own tooling (not via UI submission form),
   - compute answer locally in any language/tool,
   - submit answer via direct REST call,
   - first correct answer wins.
6. Non-winners perform forfeit (honor-based).
7. Next round pacing:
   - **Relaxed**: organizer advances manually.
   - **Stress**: auto-advance after 10 seconds.

---

## 3. Game Modes

## 3.1 Casual Session (Free-for-all)
- All active players race every round.
- Difficulty ramps over time.

## 3.2 MVP Tournament Mode (simplified, low-config)
- If player count is **<= 8**: direct quarter/semi/final style elimination path.
- If player count is **> 8**:
  1. Run starter free-for-all phase for **X problems**.
  2. On each starter problem, only the first **Y solvers** score advancement points; all others forfeit.
  3. After X problems, check ranking.
  4. If there is a clear top 8, seed quarterfinals.
  5. If ties around the cutoff prevent a clear top 8, run additional tie-breaker rounds only for players still mathematically able to finish in the top 8.
  6. Players with no remaining path to top 8 are eliminated from tie-breaker rounds.
  7. Ties fully inside the top 8 can be left unresolved for seeding (random/deterministic tie seed policy).
  8. Continue with quarterfinal → semifinal → final.
- Architecture remains modular and pluggable for maintainability.

---

## 4. Functional Requirements

## 4.1 MVP
- Join page (name input + token generation).
- Event lobby with participant list.
- Rankings/tournament tree always visible in-player below problem panel and on a dedicated spectator page for stream/non-participants.
- Organizer view includes a secure recovery action to reveal any specific participant secret on demand (not permanently visible by default).
- Round engine with relaxed/stress pacing.
- First-round start policy configurable per event:
  - manual organizer start,
  - or auto-start when all registered players are ready.
- If auto-start countdown is running and any player becomes unready, countdown is immediately canceled.
- REST APIs for input fetch + answer submission (called directly by participant tooling, not by web form workflow).
- Unlimited submissions with throttle defaults:
  - max 2 submissions per 5 seconds,
  - then 5-second cooldown for additional attempts.
- Honor-based forfeit tracking.
- Basic stats: solve time, solves, forfeits, wins.
- Test round behavior (same API semantics as normal rounds):
  - static/easy configured challenge (example: add two ints < 20),
  - uses the same input and submit endpoints as regular rounds,
  - does **not** stop after first correct answer; all players can still submit and be validated,
  - if a ready player later submits a wrong answer in test round, they become unready again,
  - no forfeits,
  - marks players ready after successful submission.
- End-of-event archive export (without exposing challenge packs or hidden validators).

---

## 5. Architecture Proposal (big picture)
- Frontend: reactive web app (player + organizer views).
- Player UI responsibility: formatted problem statement + standings only (no in-UI input fetch/submit flow).
- Backend: Kotlin + **Ktor**.
- Runtime state store (MVP): in-memory maps/lists.
- Realtime updates: WebSocket or SSE.
- Challenge engine: local challenge modules behind a common interface.
- Deployment: single Docker image, LAN-hosted, fully offline runtime.

Diagrams are split into dedicated files:
- `docs/diagrams/system_context.puml`
- `docs/diagrams/round_lifecycle.puml`
- `docs/diagrams/tournament_flow.puml`
- `docs/diagrams/casual_session_flow.puml`

---

## 6. Tech Stack (confirmed)
- Backend: Kotlin + Ktor.
- State/persistence in MVP: in-memory only (no DB required).
- Frontend: React + TypeScript + Vite.
- Testing:
  - backend: JUnit 5 + Kotest,
  - frontend: Vitest + Playwright.

Rationale:
- Ktor keeps the service lightweight and focused.
- In-memory state is sufficient for MVP scale and event lifecycle.
- Persistence/DB decisions are intentionally out of MVP scope.

---

## 7. Domain Model (logical model)
- `Event`: mode, status, currentRound, config.
- `Player`: displayName, token/secret, readiness, status.
- `Round`: challenge id, startedAt, closedAt, winner.
- `PlayerRoundInput`: player-specific input + seed.
- `Submission`: answer, timestamp, verdict, throttle state.
- `ForfeitRecord`: player + round + forfeit status.
- `TournamentState`: starter phase standings, tie-break state, bracket slots.

Implementation detail for MVP: model lives in-memory; keep interfaces repository-like so DB can be introduced later without rewriting core logic.

---

## 8. API Design Sketch
- `[No Auth] GET /api/events` — list all currently running events (all events are public) so players can select the correct one.
- `[Admin/Auth] POST /api/events/create` — create and configure a new event before it starts.
- `[No Auth] POST /api/events/{eventId}/join` — register participant and return player token/secret.
- `[No Auth] GET /api/events/{eventId}/rounds/current` — fetch public active round metadata (no player-private data and no hidden metadata such as seeds).
- `[Player Auth] GET /api/events/{eventId}/input` — fetch player-specific generated input for the player’s current round (or pre-game test round); intended for direct use by participant tooling/scripts.
- `[Player Auth] POST /api/events/{eventId}/submit` — submit computed answer for the player’s current round (or pre-game test round); intended for direct use by participant tooling/scripts.
- `[No Auth] GET /api/events/{eventId}/scoreboard` — get public ranking, stats, and tournament table/tree state.
- `[Player Auth] GET /api/events/{eventId}/archive` — download final event archive JSON after event close (available indefinitely while server runs).
- `[Admin/Auth] POST /api/events/{eventId}/organizer/player/{playerId}/reveal-secret` — on-demand secret recovery for one player.
- `[Admin/Auth] POST /api/events/{eventId}/organizer/next-round` — manual round advance (relaxed mode).
- `[Admin/Auth] POST /api/events/{eventId}/organizer/mode` — switch between relaxed and stress pacing modes.
- `[No Auth] GET /api/events/{eventId}/spectator/standings` — public/spectator-friendly rankings and bracket view.

Auth model:
- Player Auth = event-scoped player bearer secret.
- Admin/Auth = organizer bearer secret.
- No Auth = intentionally public endpoint.

---

## 9. Precomputation and validation strategy (MVP)
- Winner verification should not run expensive validator logic at submit time.
- For each player+round, generate `PlayerRoundData` (input + expected result) before round start (or at latest before first fetch).
- Submission verification path in MVP: compare submitted output with precomputed expected output.
- Operational target: precomputation should complete with no noticeable delay to players during event flow.
- Optimization strategy should preserve zero noticeable delay during events.

---

## 10. TDD & Automation Plan
Full testability is a top-level project goal and a release gate for MVP features.
Functional-style implementation is preferred where practical (pure functions, immutable data, minimal shared mutable state) to improve testability.
- Red/green/refactor loop for every feature.
- Unit tests: generators, validators, ranking, throttling.
- Integration tests: round progression, stress mode timer, tournament starter→top8 transition.
- E2E tests: join, test round, solve/submit, scoreboard updates.
- CI: lint + tests + Docker build.

---

## 11. Security, Fairness, and Recovery
- Hash stored secrets where feasible.
- Server-side verification for all submissions.
- Throttling discourages brute-force answers.
- Fun-first anti-cheat stance for MVP.
- Organizer secret visibility for account recovery.
- Recovery remains organizer-assisted in MVP.

---

## 12. Event Archive
- End-of-event archive downloadable by participants.
- Includes outcomes, scores, and stats.
- Excludes challenge package internals and hidden validator logic.
- Archive format for MVP is fixed to JSON.
- Archive remains downloadable indefinitely while the server process is running.

---

## 13. Delivery Roadmap
## Phase 0 — Foundation
- Repo scaffolding, CI, coding standards, Docker baseline.

## Phase 1 — MVP Game Loop
- Join/auth, test round, live rounds, winner logic, forfeit flow, scoreboard.

## Phase 2 — MVP Tournament
- Starter phase (X/Y), tie-break rounds, top-8 bracket path.

## Phase 3 — MVP Polish
- UX improvements, observability, archive UX, organizer controls.

---

## 14. Key Decisions (MVP)
- Tech stack: Kotlin + Ktor.
- Runtime persistence: in-memory state only (no DB in MVP).
- Event model: fully offline LAN runtime.
- Player interaction model: UI for problem/standings; direct REST tooling for input+submit.
- Tournament model: starter phase (X/Y) to clear top-8, then quarter/semi/final.
- Challenge contract: deterministic `generateInput(eventSeed, playerId)` producing `PlayerRoundData` and normalized text validation.
- Visibility/security: all events public, but no hidden metadata (e.g., seeds) exposed in public round endpoints.
- Archive policy: JSON archive downloadable indefinitely while server is running.
