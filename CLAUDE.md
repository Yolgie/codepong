# CLAUDE.md — CodePong

CodePong is an offline-first LAN party game for programmers: every player races to
solve the same coding challenge on their own machine against personally generated
input; first correct submission wins. License: GPL-3.0.

Authoritative specs (read before implementing a feature):
- `docs/PROJECT_PLAN.md` — product scope, architecture, contracts, config defaults, roadmap

## Stack

- Backend: Kotlin + Ktor, in-memory state only (no DB in MVP)
- Frontend: React + TypeScript + Vite
- Tests: JUnit 5 + Kotest (backend), Vitest + Playwright (frontend)
- Build: Gradle (Kotlin DSL); single Docker image via multi-stage build
  (Vite build output served as Ktor static resources; dev mode uses the Vite
  dev server proxying `/api` to Ktor)
- Realtime: SSE (not WebSocket). All mutations go through REST.

## Architecture invariants — never violate these

1. **One actor per event owns all mutable state.** Every state mutation is a
   `Command` sent through the event's `Channel`. No locks, no concurrent
   collections, no shared mutable state anywhere else.
2. **The state machine is a pure function:**
   `reduce(state: EventState, cmd: Command): Pair<EventState, List<Effect>>`.
   `EventState` is an immutable data class tree. `reduce` performs no I/O, reads
   no clocks, launches no coroutines. Timestamps and randomness enter as fields
   on the incoming `Command`.
3. **Effects are values, executed only by the actor loop** after `reduce`
   returns: SSE notifications, timer scheduling, logging. Timers are scheduled
   commands sent back into the same channel (e.g. `RoundAdvanceTimerFired`),
   and are cancelled by id — never by sleeping coroutines holding state.
4. **Reads never enter the channel.** The actor publishes each new `EventState`
   to a `StateFlow`; queries and the SSE stream consume immutable snapshots.
5. **"First correct wins" = first correct `Submit` command dequeued.** No other
   ordering mechanism exists or is needed.
6. **`EventState` stays serializable** (kotlinx.serialization) even though MVP
   never persists it — snapshot-on-mutation lands in Phase 3.

## Challenge contract

- One Kotlin file per challenge in the `challenges` package, implementing the
  `Challenge` interface; registered in a plain list. No runtime loading, no
  separate module, no abstraction beyond the interface.
- `generate(roundSeed, playerSeed): PlayerRoundData(input: String, expectedAnswer: String)`
- **Fairness by construction:** all structural parameters (input length, token
  counts, value ranges, base mix) derive from `roundSeed` only; `playerSeed`
  varies content within that fixed structure. This is a code-review rule.
- Seed derivation: `roundSeed = hash(eventSeed, challengeId)`,
  `playerSeed = hash(roundSeed, playerId)`.
- Statements are Markdown with at least one worked example (sample input →
  sample output).
- Every registered challenge automatically runs the shared property test:
  100 seeds → deterministic (same seed twice = same output), input non-empty,
  `expectedAnswer == expectedAnswer.trim()` and contains no newline.

## Answer validation

Server applies `trim()` to the submission, then exact case-sensitive string
comparison against the precomputed answer. Nothing else. This rule appears in
the README and in every statement footer.

## API ergonomics — the API is the gameplay

- Every player-facing endpoint must work as a single `curl` one-liner:
  bearer header only, no cookies, no CSRF, CORS wide open.
- `GET .../input` returns `text/plain` (raw puzzle input, no JSON envelope);
  round metadata goes in response headers (`X-Round-Id`, ...).
- `POST .../submit` accepts the answer as a raw text body; responds with a JSON
  verdict.
- Honest HTTP semantics: `429` + `Retry-After` (throttled), `409` (round not
  active for this player / already won), `401` (bad token) — each with a
  one-line human-readable body.
- README ships a "competitor's toolkit": copy-paste fetch→solve→submit snippets
  for bash/curl, Python, and Kotlin script, verified against the test round.

## Coding style

- Functional Kotlin: immutable data classes, sealed hierarchies for
  `Command`/`Effect`/verdicts, expression bodies, no `lateinit`, no mutable
  collections in domain code, exceptions only at the edges (Ktor handlers).
- Domain logic must be testable without coroutines, clocks, or Ktor: most tests
  call `reduce` directly.
- Every configurable value has a sensible default and appears in the config
  table in `docs/PROJECT_PLAN.md` §16. No hidden knobs.

## Quality gates (CI blocks on all of these)

- ktlint + detekt clean
- Backend coverage ≥ 80% (Kover); reducer and challenge code near 100%
- All tests green: unit, integration (round progression, stress timer,
  tournament transitions), Playwright E2E (join → test round → solve →
  scoreboard)
- Docker image builds
- TDD: red/green/refactor per feature; tests land in the same commit as the
  code they cover

## Workflow

- Work phase by phase per `docs/PROJECT_PLAN.md` §17; do not pull later-phase
  scope forward.
- When a spec gap is found, propose the decision and record it in
  `docs/PROJECT_PLAN.md` rather than silently choosing.
- Keep diagrams in `docs/diagrams/*.puml` in sync with structural changes.
