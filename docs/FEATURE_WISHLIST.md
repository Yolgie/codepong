# CodePong — Feature Wishlist

## Purpose
This document captures intentionally deferred ideas so the MVP plan stays focused while preserving future direction.

## Version 2 candidates

### Configurable round timeout
- Add an optional per-round maximum duration.
- If the timer expires before any correct solution is submitted, support configurable outcomes such as:
  - no winner for the round,
  - easiest fallback challenge,
  - shared forfeit for all active players,
  - organizer decision.
- Timeout behavior should be configurable per event or tournament stage.

### Richer archive exports
- Support both machine-readable JSON and human-friendly CSV/HTML summaries.
- Optionally sign archive exports with an event checksum.

### Problem pack versioning
- Add semantic versioning for problem packs.
- Record pack version in event archive metadata.

### Tournament presets
- Quick presets for 8-player, 16-player, and 32-player events.
- Auto-seeding helpers for uneven player counts.

### Optional anti-cheat telemetry
- Lightweight logging/analytics for suspicious submission patterns.
- Keep disabled by default for social/fun events.

### Hint generation mechanism
- Add an optional hint flow separate from strict validation logic.
- Candidate API shape: `generateHintFor(input, submittedOutput, expectedOutput): String`.
- Keep hints disabled by default and configurable per event/challenge.

### Large-round pre-generation optimization
- Optimize pre-generation of player inputs + expected outputs for large groups/rounds.
- Explore prewarm and batching strategies to keep startup and round transitions without noticeable delays.

### Secret recovery improvements
- Replace organizer-visible plain secret sharing with safer recovery flows.
- Candidate approach: one-time recovery links/tokens with short expiration.
- Add audit events for secret recovery actions.

### Persistence and performance phase
- Evaluate durable storage after MVP (embedded DB or external DB).
- Benchmark archive generation and large-event runtime behavior.

## Discussion items for later
- exact archive format and retention policy,
- exact problem pack schema,
- organizer moderation tools during active rounds.
