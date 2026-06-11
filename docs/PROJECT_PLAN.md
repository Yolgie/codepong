# CodePong — Product & Delivery Blueprint

## 1. Vision

CodePong is an offline-first LAN party game for programmers: everyone gets a
coding challenge at the same time, solves it on their own machine for their own
generated input, and the first correct submission wins the round.

The project will be open source under GPL-3.0.

---

## 2. Core Gameplay Summary

1. Organizer starts one Dockerized server in LAN.
2. Participants open the web app, enter display name, receive a secret token.
3. Players run a **pre-game test round** to validate local tooling and API
   calls using the same input/submit endpoints as normal rounds.
4. Organizer starts gameplay based on event setting:
   - manual start by organizer, or
   - auto-start when all players are in ready state.
5. Live rounds begin:
   - players read problem statement/standings in the web UI,
   - fetch personalized input via direct REST call from their own tooling
     (not via UI submission form),
   - compute answer locally in any language/tool,
   - submit answer via direct REST call,
   - first correct answer wins.
6. Non-winners perform forfeit (honor-based).
7. Next round pacing:
   - **Relaxed**: organizer advances manually.
   - **Stress**: auto-advance after a visible countdown
     (default 10 s, configurable).

---

## 3. Game Modes

### 3.1 Casual Session (Free-for-all)

- All active players race every round.
- Difficulty ramps over time via the organizer-built playlist (see §10);
  each challenge carries a difficulty rating (1–5) to inform playlist order.
- Late joins allowed: a late player simply has no score for past rounds.

### 3.2 MVP Tournament Mode (simplified, low-config)

- Joining is locked once the starter phase begins.
- If player count is **<= 8**: direct quarter/semi/final style elimination
  path.
- If player count is **> 8**:
  1. Run starter free-for-all phase for **X problems** (default X = 3).
  2. On each starter problem, only the first **Y solvers** (default Y = 8)
     score advancement points; the solver at rank *r* earns `Y − r + 1`
     points (first gets Y, Y-th gets 1). All others forfeit.
  3. After X problems, check ranking.
  4. If there is a clear top 8, seed quarterfinals.
  5. If ties around the cutoff prevent a clear top 8, run additional
     tie-breaker rounds only for players still mathematically able to finish
     in the top 8.
  6. Players with no remaining path to top 8 are eliminated from tie-breaker
     rounds.
  7. Ties fully inside the top 8 can be left unresolved for seeding
     (deterministic tie seed policy).
  8. Continue with quarterfinal → semifinal → final.

**Bracket mechanics:**

- Seeding is standard: 1v8, 2v7, 3v6, 4v5. No bronze/3rd-place match in MVP.
- Matches are **best-of-N**: N configurable per event, ≥ 1, **odd enforced**
  (default 1). Match winner = majority of legs.
- **Legs are synchronized across matches**: one bracket round = one leg = one
  challenge raced simultaneously by all unresolved matches in parallel.
  Within each match, the first correct submission wins that leg
  independently. A match that has already clinched its majority sits out the
  remaining legs.
- A bracket round closes when every match is resolved — by a correct answer
  or by **organizer judgment** (declare a winner manually). This single
  primitive covers no-solve rounds, dropouts, dead laptops, and disputes.
  There are no automatic round timeouts.
- Players not in an active match (eliminated, or waiting between phases)
  receive `409` from the input endpoint and follow via the spectator view.
- Off-bracket casual play for eliminated players: explicitly post-MVP. The
  model already supports it (eliminated players are "not in an active
  match"), but it is out of MVP scope.
- Architecture remains modular and pluggable for maintainability.

---

## 4. Functional Requirements

### 4.1 MVP

- Join page (name input + token generation). Display names are trimmed,
  1–24 characters; duplicates are rejected at join with a friendly error.
- Event lobby with participant list.
- Rankings/tournament tree always visible in-player below problem panel and
  on a dedicated spectator page for stream/non-participants.
- Organizer view includes a secure recovery action to reveal any specific
  participant secret on demand (not permanently visible by default).
- Round engine with relaxed/stress pacing (see §11 for exact semantics).
- First-round start policy configurable per event:
  - manual organizer start,
  - or auto-start when all registered players are ready.
- If auto-start countdown is running and any player becomes unready, the
  countdown is immediately canceled.
- REST APIs for input fetch + answer submission (called directly by
  participant tooling, not by web form workflow). See §8 for ergonomics
  requirements.
- Unlimited submissions with throttle defaults:
  - max 2 submissions per 5 seconds,
  - then 5-second cooldown for additional attempts.
- Honor-based forfeit tracking.
- Basic stats: solve time, solves, forfeits, wins.
- Test round behavior (same API semantics as normal rounds):
  - static/easy configured challenge (add two ints < 20),
  - uses the same input and submit endpoints as regular rounds,
  - does **not** stop after first correct answer; all players can still
    submit and be validated,
  - if a ready player later submits a wrong answer in test round, they
    become unready again,
  - no forfeits,
  - marks players ready after successful submission.
- End-of-event archive export (without exposing challenge packs or hidden
  validators).

---

## 5. Architecture

### 5.1 Big picture

- Frontend: reactive web app (player + organizer + spectator views).
- Player UI responsibility: formatted problem statement + standings only
  (no in-UI input fetch/submit flow).
- Backend: Kotlin + **Ktor**.
- Runtime state store (MVP): in-memory, owned exclusively by per-event actors.
- Realtime updates: **SSE** (decided; not WebSocket). All client→server
  interaction is REST; SSE only fans out state to player, organizer, and
  spectator views.
- Challenge engine: local challenge implementations behind a common interface
  (see §10).
- Deployment: single Docker image, LAN-hosted, fully offline runtime.

### 5.2 Concurrency model (binding)

- **One actor (coroutine) per event owns all mutable state.** Every state
  mutation is a `Command` sent through the event's `Channel`.
  Request/response uses a `CompletableDeferred` carried on the command.
  No locks, no concurrent collections, no shared mutable state elsewhere.
- The core state machine is a **pure function**:

  ```
  reduce(state: EventState, cmd: Command): Pair<EventState, List<Effect>>
  ```

  `EventState` is an immutable data class tree. `reduce` performs no I/O,
  reads no clocks, launches no coroutines; timestamps and randomness enter
  as fields on the incoming `Command`.
- **Effects are values** (SSE push, schedule/cancel timer, log entry),
  executed only by the actor loop after `reduce` returns. Timers fire
  commands back into the same channel (e.g. `RoundAdvanceTimerFired`) and
  are cancelled by id.
- **Reads bypass the channel:** the actor publishes each new `EventState` to
  a `StateFlow`; queries and SSE consume immutable snapshots.
- **"First correct answer wins" = first correct `Submit` command dequeued.**
  Deterministic, auditable, race-free by construction. No other ordering
  mechanism exists.
- `EventState` is kotlinx-serializable from day one, even though MVP never
  persists it (enables Phase 3 snapshots cheaply).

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
- Frontend delivery: multi-stage Docker build; Vite production output is
  copied into the Ktor image and served as static resources → single image,
  fully offline. Dev mode: Vite dev server proxies `/api` to Ktor.

Rationale:

- Ktor keeps the service lightweight and focused.
- In-memory state is sufficient for MVP scale and event lifecycle.
- Persistence/DB decisions are intentionally out of MVP scope.

---

## 7. Domain Model (logical model)

- `Event`: mode, status, currentRound, config.
- `Player`: displayName, token/secret, readiness, status.
- `Round`: challenge id, startedAt, closedAt, winner.
- `Match` (tournament): players, leg scores, winner, status.
- `PlayerRoundInput`: player-specific input + seed.
- `Submission`: answer, timestamp, verdict, throttle state.
- `ForfeitRecord`: player + round + forfeit status.
- `TournamentState`: starter phase standings, tie-break state, bracket slots,
  matches.
- `Command` / `Effect`: sealed hierarchies driving the reducer (§5.2).

Implementation detail for MVP: the model lives in-memory inside `EventState`;
keep boundaries repository-like so a DB can be introduced later without
rewriting core logic.

---

## 8. API Design

### 8.1 Endpoints

- `[No Auth] GET /api/events` — list all currently running events (all events
  are public) so players can select the correct one.
- `[Admin] POST /api/events/create` — create and configure a new event before
  it starts.
- `[No Auth] POST /api/events/{eventId}/join` — register participant and
  return player token/secret.
- `[No Auth] GET /api/events/{eventId}/rounds/current` — fetch public active
  round metadata (no player-private data and no hidden metadata such as
  seeds).
- `[Player] GET /api/events/{eventId}/input` — fetch player-specific generated
  input for the player's current round (or pre-game test round); intended for
  direct use by participant tooling/scripts.
- `[Player] POST /api/events/{eventId}/submit` — submit computed answer for
  the player's current round (or pre-game test round); intended for direct
  use by participant tooling/scripts.
- `[No Auth] GET /api/events/{eventId}/scoreboard` — public ranking, stats,
  and tournament table/tree state.
- `[Player] GET /api/events/{eventId}/archive` — download final event archive
  JSON after event close (available indefinitely while server runs).
- `[Admin] POST /api/events/{eventId}/organizer/player/{playerId}/reveal-secret`
  — on-demand secret recovery for one player.
- `[Admin] POST /api/events/{eventId}/organizer/next-round` — manual round
  advance (relaxed mode).
- `[Admin] POST /api/events/{eventId}/organizer/mode` — switch between relaxed
  and stress pacing modes.
- `[Admin] POST /api/events/{eventId}/organizer/matches/{matchId}/resolve` —
  declare a match/leg winner manually (organizer judgment; see §3.2).
- `[No Auth] GET /api/events/{eventId}/spectator/standings` —
  public/spectator-friendly rankings and bracket view.
- `[No Auth] GET /health` — health endpoint.

Auth model:

- Player = event-scoped player bearer secret.
- Admin = organizer bearer secret.
- No Auth = intentionally public endpoint.

### 8.2 Tooling ergonomics (binding)

The API **is** the gameplay; it is designed for scripting, not REST purity:

- Every player-facing endpoint must work as a single `curl` one-liner:
  bearer header only, no cookies, no CSRF, CORS wide open, stable paths,
  no versioning ceremony.
- `GET .../input` returns `text/plain` — the raw puzzle input, no JSON
  envelope, pipeable straight into a solver. Round metadata travels in
  response headers (`X-Round-Id`, ...).
- `POST .../submit` accepts the answer as a raw text body (no JSON wrapping
  required) and responds with a JSON verdict
  (`correct` / `incorrect` / `throttled`, plus rank and solve time on win).
- Honest HTTP semantics for live failure cases: `429` + `Retry-After`
  (throttled), `409` (round not active for this player / already decided),
  `401` (bad token) — each with a one-line human-readable body.
- The README ships a **"competitor's toolkit"**: copy-paste
  fetch → solve → submit snippets for bash/curl, Python, and Kotlin script,
  verified against the test round.

---

## 9. Precomputation and Validation Strategy (MVP)

- Winner verification must not run expensive validator logic at submit time.
- For each player+round, generate `PlayerRoundData` (input + expected answer)
  before round start (or at latest before first fetch).
- Submission verification path: server applies `trim()` to the submitted
  answer, then **exact, case-sensitive** string comparison against the
  precomputed expected answer. Nothing else — no case folding, no inner
  whitespace collapsing, no numeric interpretation ("042" ≠ "42"). This rule
  is stated in the README and in every statement footer.
- Operational target: precomputation completes with no noticeable delay to
  players during event flow (see §12 for numbers).

---

## 10. Challenge Contract

- Challenges are Kotlin classes, **one file per challenge**, in a plain
  `challenges` package within the main source set, implementing the
  `Challenge` interface and registered in a simple list. No runtime loading,
  no separate Gradle module (split later when useful), no further
  abstraction.
- Interface:
  - `id`, `title`
  - `difficulty: Int` (1–5; organizer-facing input for playlist building)
  - `statement`: Markdown with **at least one worked example**
    (sample input → sample output)
  - `generate(roundSeed, playerSeed): PlayerRoundData(input: String, expectedAnswer: String)`
- Input is a plain string (single- or multi-line); the answer is always a
  single-line string.
- Seed derivation: `roundSeed = hash(eventSeed, challengeId)` (shared by all
  players in a round), `playerSeed = hash(roundSeed, playerId)`.
- **Fairness by construction:** all structural parameters (input length,
  token counts, value ranges, base mix) derive from `roundSeed` only;
  `playerSeed` varies content within that fixed structure, so every player
  gets a same-shaped problem. This is a documented authoring rule enforced
  in code review.
- Shared property test applied automatically to every registered challenge:
  100 seeds → deterministic (same seed twice = same output), input
  non-empty, `expectedAnswer == expectedAnswer.trim()`, no newline in the
  answer.
- MVP ships 4 challenges: test-round (add two ints < 20), digit sum in a
  noisy string, adjacent-digit numbers, mixed-base numbers (hex/oct via
  prefix).
- Future (post-MVP): a webform feeding a review queue for community
  challenge submissions; the `Challenge` interface is the stable boundary
  this would target (e.g. via a templated, data-driven implementation).
  The review step is the security boundary for any submitted logic.

---

## 11. Pacing Modes (exact semantics)

- Pacing affects **only the gap between rounds**. Rounds themselves have no
  time limit in either mode; organizer judgment is the fallback (§3.2).
- **Relaxed:** after a round resolves, the event waits in "round finished"
  state until the organizer advances manually.
- **Stress:** the moment a round resolves (winner found; in brackets: all
  matches of the leg resolved), a countdown starts (default 10 s,
  configurable) and the next round opens automatically. The countdown is
  prominently visible to everyone.
- Switching to relaxed mid-countdown cancels the pending advance. The
  auto-start countdown (all-ready start policy) is likewise cancelled the
  moment any player unreadies.
- Implementation: round resolution emits a `ScheduleRoundAdvance(gap)`
  effect; the timer fires a command back into the event actor's channel.

---

## 12. Non-Functional Requirements

### 12.1 Scale & performance

- Smooth at 30 concurrent players; must not break at 100.
- Submission verdict < 100 ms.
- Scoreboard/SSE updates visible < 1 s.
- Per-round precomputation (100 × generate+solve) < 2 s, off the hot path.
- JVM heap capped at 512 MB; the server runs on an organizer's laptop.
- The server clock is authoritative for everything; no client time is
  trusted.

### 12.2 Resilience

- MVP: server crash = event lost. Explicitly accepted.
- Phase 3: **snapshot-on-mutation** — after each `reduce`, debounced (≤ 1/s)
  JSON serialization of `EventState` to disk; restore offered on startup.
  Doubles as a debugging artifact (replay reported bugs from a snapshot).
  Kept cheap by `EventState` being serializable from day one (§5.2).

### 12.3 Observability

- Structured log line for every submission: player, round, verdict,
  timestamp.
- `GET /health` endpoint.
- Organizer-visible event log (joins, round transitions, judgments).
- No metrics stack in MVP.

### 12.4 Usability

- Player UI works on phones (checking standings from the couch).
- Spectator view legible on a beamer; stress countdown prominently visible.

---

## 13. TDD & Automation Plan

Full testability is a top-level project goal and a release gate for MVP
features. Functional-style implementation is preferred (pure functions,
immutable data, minimal shared mutable state); the reducer architecture
(§5.2) makes most domain tests plain function calls — no coroutines, clocks,
or Ktor needed.

- Red/green/refactor loop for every feature; tests land in the same commit
  as the code they cover.
- Unit tests: reducer (the bulk), generators, validators, ranking,
  throttling, seeding.
- Integration tests: round progression, stress-mode timer, auto-start
  countdown cancellation, tournament starter → top-8 transition,
  best-of-N leg flow, organizer judgment.
- E2E tests (Playwright): join, test round, solve/submit, scoreboard
  updates.
- Quality gates (CI blocks on all): ktlint + detekt clean; backend coverage
  ≥ 80 % (Kover) with reducer and challenge code near 100 %; all tests
  green; Docker image builds.

---

## 14. Security, Fairness, and Recovery

- Trust model (explicit): plain HTTP on a trusted LAN; tokens are
  technically sniffable on the wire. Accepted for the fun-first scope.
- Hash stored secrets where feasible.
- Server-side verification for all submissions.
- Throttling discourages brute-force answers.
- Fun-first anti-cheat stance for MVP.
- Organizer secret visibility for account recovery (on-demand reveal, not
  permanently displayed). Recovery remains organizer-assisted in MVP.
- Admin secret: generated at startup and printed to stdout/container logs;
  overridable via `CODEPONG_ADMIN_SECRET` so restarts keep it stable.

---

## 15. Event Archive

- End-of-event archive downloadable by participants.
- Includes outcomes, scores, and stats.
- Excludes challenge package internals and hidden validator logic.
- Archive format for MVP is fixed to JSON.
- Archive remains downloadable indefinitely while the server process is
  running.

---

## 16. Configuration Defaults

Every configurable value has a sensible default and appears here; no hidden
knobs.

| Key | Default | Notes |
|---|---|---|
| `mode` | `casual` | `casual` \| `tournament` |
| `pacing` | `relaxed` | `relaxed` \| `stress`, switchable live |
| `stressGapSeconds` | `10` | inter-round countdown in stress mode |
| `startPolicy` | `manual` | `manual` \| `autoWhenAllReady` |
| `autoStartCountdownSeconds` | `10` | for `autoWhenAllReady` |
| `playlist` | — (required) | ordered challenge ids; difficulty shown to organizer |
| `starterProblems` (X) | `3` | tournament starter phase length |
| `starterScorers` (Y) | `8` | first Y solvers score per starter problem |
| `matchLength` (N) | `1` | best-of-N per bracket match; odd enforced |
| `throttleMaxSubmissions` | `2` | per window |
| `throttleWindowSeconds` | `5` | |
| `throttleCooldownSeconds` | `5` | after window exceeded |
| `port` | `8080` | env `CODEPONG_PORT` |
| `adminSecret` | generated + printed | env `CODEPONG_ADMIN_SECRET` |
| `bind` | `0.0.0.0` | LAN-hosted |
| JVM heap | `512m` | set in the Docker image |

---

## 17. Delivery Roadmap

### Phase 0 — Foundation

- Repo scaffolding, CI (lint + tests + Docker build), coding standards,
  Docker baseline (multi-stage with frontend embed).

### Phase 1 — MVP Game Loop

- `EventState` / `Command` / `Effect` types and the reducer (TDD,
  reducer-first), actor loop, challenge contract + 4 shipped challenges +
  shared property test, join/auth, test round, live rounds, winner logic,
  forfeit flow, scoreboard, SSE.

### Phase 2 — MVP Tournament

- Starter phase (X/Y scoring), tie-break rounds, top-8 bracket path with
  best-of-N synchronized legs, organizer judgment endpoint.

### Phase 3 — MVP Polish

- UX improvements, observability, archive UX, organizer controls,
  snapshot-on-mutation persistence + restore.

---

## 18. Key Decisions (MVP)

- Tech stack: Kotlin + Ktor; React + TypeScript + Vite; single Docker image.
- Runtime persistence: in-memory state only; crash = event lost (snapshots in
  Phase 3).
- Concurrency: one actor per event + pure
  `reduce(state, cmd) → (state, effects)`; reads via `StateFlow` snapshots;
  first correct command dequeued wins.
- Realtime: SSE; all mutations via REST.
- Event model: fully offline LAN runtime.
- Player interaction model: UI for problem/standings; direct REST tooling for
  input+submit; every player endpoint curl-one-liner-able.
- Tournament model: starter phase (X=3 / Y=8, `Y − rank + 1` points) to clear
  a top 8, then 1v8/2v7/3v6/4v5 quarter/semi/final; best-of-N matches
  (odd N, default 1) with synchronized parallel legs; organizer judgment as
  the universal fallback; no round timeouts; no bronze match.
- Challenge contract: Kotlin interface, one file per challenge, registry
  list; deterministic two-level seeds (structure from `roundSeed`, content
  from `playerSeed`); Markdown statement with worked example; shared
  property test.
- Validation: precomputed expected answers; `trim()` then exact
  case-sensitive match.
- Visibility/security: all events public; no hidden metadata (e.g., seeds)
  in public round endpoints; plain-HTTP-on-trusted-LAN trust model stated
  explicitly.
- Archive policy: JSON archive downloadable indefinitely while the server is
  running.
- Configuration: every knob has a default (§16).
