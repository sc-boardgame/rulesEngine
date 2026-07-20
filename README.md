# SC Board Game Engine

A standalone, deterministic rules engine for a digital implementation of *StarCraft: The
Board Game* (Fantasy Flight, 2007) and its *Brood War* expansion.

This is the engine only: a pure, self-contained core with no networking, persistence
backend, or UI. It's built to later be wrapped by a multiplayer server, so every decision
is made as if this were the authoritative core of one.

## Interface

Clients interact with the engine through a single facade, `engine.Engine`:

```java
public interface Engine {
    // Apply one command and get back the resulting events (or a rejection).
    ReduceResult reduce(GameState state, Command command);

    // A redacted view of state for one player, with hidden information stripped.
    PlayerView viewFor(GameState state, PlayerId player);

    // Every command a player may legally issue right now.
    List<Command> legalCommands(GameState state, PlayerId player);
}
```

`reduce` is a pure function of `(state, command) -> events`: no I/O, no mutation, no
ambient randomness. Replaying a command log through it regenerates the exact same state,
which is what makes the engine deterministic and serializable.

## Documentation

- [`docs/api-reference.md`](docs/api-reference.md) — the exact client/UI data contract:
  the `Engine` facade, every `Command`, `Rejection`, `Event`, the redacted `PlayerView`,
  the full `GameState` model, and the static `Catalog`.
- [`docs/rules.md`](docs/rules.md) — every game rule, ID-tagged, the completeness
  checklist the engine is measured against.
- [`docs/architecture.md`](docs/architecture.md) — the state model, the `Engine` facade,
  and how the pieces fit together.
- [`docs/implementation-plan.md`](docs/implementation-plan.md) — the build roadmap and
  current milestone status.

## Building and testing

```
./gradlew verify        # compile + full test suite + rule-coverage report
./gradlew build         # compile + run tests
./gradlew ruleCoverage  # rule-ID coverage dashboard
```

Requires Java 21+. See `CLAUDE.md` for full contributor/agent guidance.
