# SC Board Game Engine

[![CI](https://github.com/sc-boardgame/rulesEngine/actions/workflows/ci.yml/badge.svg)](https://github.com/sc-boardgame/rulesEngine/actions/workflows/ci.yml)
[![CodeQL](https://github.com/sc-boardgame/rulesEngine/actions/workflows/codeql.yml/badge.svg)](https://github.com/sc-boardgame/rulesEngine/security/code-scanning)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/sc-boardgame/rulesEngine/badge)](https://scorecard.dev/viewer/?uri=github.com/sc-boardgame/rulesEngine)
[![Security Rating](https://sonarcloud.io/api/project_badges/measure?project=sc-boardgame_rulesEngine&metric=security_rating)](https://sonarcloud.io/summary/overall?id=sc-boardgame_rulesEngine)
[![License](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)

A standalone, deterministic rules engine for a digital implementation of *StarCraft: The Board
Game* (Fantasy Flight, 2007) and its *Brood War* expansion.

This is the engine only — a pure, self-contained core with no networking or UI. It knows the
rules and nothing else: the [`server`](https://github.com/sc-boardgame/server) wraps it to make a game playable over the
network.

## What it solves

A board game's rules are the hard part to get right, and the easy part to accidentally entangle
with transport, storage, and rendering. This engine keeps them separate by exposing one facade:

```java
public interface Engine {
    ReduceResult reduce(GameState state, Command command);   // command -> events (or a rejection)
    PlayerView viewFor(GameState state, PlayerId player);    // redacted view for one player
    List<Command> legalCommands(GameState state, PlayerId player);  // what this seat may do now
}
```

`reduce` is a pure function of `(state, command)`: no I/O, no mutation, no ambient randomness
(all randomness flows through a seeded `Rng` carried in state). That buys four things a networked
multiplayer game needs anyway — determinism, replayability from a command log, serializable
state, and hidden information stripped on the way out rather than trusted to the client.

Every rule in the game is ID-tagged (`PLAN-BG-040`, `BTL-BG-010`, …) in
[`docs/rules.md`](docs/rules.md), cited from the code that implements it, and tracked by a
coverage report — so "how much of the game works" is a number, not a guess.

## Quickstart

Requires a **Java 21+** JDK. The Gradle wrapper is committed.

```sh
./gradlew verify        # THE gate: compile + full test suite + rule-coverage report
./gradlew test          # tests only
./gradlew ruleCoverage  # coverage dashboard -> build/reports/rule-coverage/coverage.md
```

There is no `main` — the engine is a library. To drive it, start from
[`docs/api-reference.md`](docs/api-reference.md), or run the [`server`](https://github.com/sc-boardgame/server) and play
through the [`ui-console`](https://github.com/sc-boardgame/ui-console) terminal client.

## Docs

- [`docs/api-reference.md`](docs/api-reference.md) — the client/UI data contract: every
  `Command`, `Rejection`, `Event`, the redacted `PlayerView`, `GameState`, and the static
  `Catalog`.
- [`docs/rules.md`](docs/rules.md) — every game rule, ID-tagged; the completeness checklist.
- [`docs/architecture.md`](docs/architecture.md) — the state model, the facade, the flow machine.
- [`docs/implementation-plan.md`](docs/implementation-plan.md) — the build roadmap and milestone
  status.
- [`CLAUDE.md`](CLAUDE.md) — contributor/agent guidance.

## License

[AGPL-3.0-or-later](LICENSE). Unofficial fan project, not affiliated with Blizzard
Entertainment or Fantasy Flight Games; see [NOTICE](NOTICE).
