# StarCraft: The Board Game rules engine

[![CI](https://github.com/sc-boardgame/rulesEngine/actions/workflows/ci.yml/badge.svg)](https://github.com/sc-boardgame/rulesEngine/actions/workflows/ci.yml)
[![CodeQL](https://github.com/sc-boardgame/rulesEngine/actions/workflows/codeql.yml/badge.svg)](https://github.com/sc-boardgame/rulesEngine/security/code-scanning)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/sc-boardgame/rulesEngine/badge)](https://scorecard.dev/viewer/?uri=github.com/sc-boardgame/rulesEngine)
[![Security Rating](https://sonarcloud.io/api/project_badges/measure?project=sc-boardgame_rulesEngine&metric=security_rating)](https://sonarcloud.io/summary/overall?id=sc-boardgame_rulesEngine)
[![License](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)

A rules engine for *StarCraft: The Board Game* (Fantasy Flight Games, 2007) and its *Brood War*
expansion, written in Java. It covers the base game, the expansion, the optional rules and the
printed scenarios.

This is a library with no networking and no user interface. To play a game, use the
[`server`](https://github.com/sc-boardgame/server) with the
[`ui-browser`](https://github.com/sc-boardgame/ui-browser) or
[`ui-console`](https://github.com/sc-boardgame/ui-console) client.

The project is split into [`rulesEngine`](https://github.com/sc-boardgame/rulesEngine) (the
rules), [`server`](https://github.com/sc-boardgame/server) (runs one game),
[`ui-browser`](https://github.com/sc-boardgame/ui-browser) and
[`ui-console`](https://github.com/sc-boardgame/ui-console) (the clients) and
[`ai`](https://github.com/sc-boardgame/ai) (computer players).

## How it works

Everything goes through one interface:

```java
public interface Engine {
    ReduceResult reduce(GameState state, Command command);          // apply a move, or reject it
    PlayerView viewFor(GameState state, PlayerId player);           // what this player may see
    List<Command> legalCommands(GameState state, PlayerId player);  // what this player may do now
    PlayerId actingAs(GameState state, PlayerId seat);              // whose moves this seat makes
}
```

- **Deterministic.** `reduce` has no side effects, and shuffles and other random results come from a
  seed stored in the game state. Replaying the same commands always gives the same game.
- **Hidden information stays hidden.** `viewFor` removes everything a player must not know, such as
  other players' hands.
- **Traceable.** Every rule has an ID in [`docs/rules.md`](docs/rules.md) (for example
  `PLAN-BG-040`). Code and tests refer to these IDs, and a coverage report lists which rules are
  implemented and tested.

## Getting started

You need a Java 25 JDK. Gradle comes with the repository.

```sh
git clone https://github.com/sc-boardgame/rulesEngine
cd rulesEngine
./gradlew verify        # compile, run all tests, write the rule coverage report
./gradlew test          # tests only
```

If Gradle doesn't find your JDK, add
`org.gradle.java.installations.paths=/path/to/jdk-25` to `~/.gradle/gradle.properties`.

## Documentation

- [`docs/api-reference.md`](docs/api-reference.md): every command, event, rejection and view. Start
  here to use the engine.
- [`docs/rules.md`](docs/rules.md): all game rules with their IDs.
- [`docs/architecture.md`](docs/architecture.md): how the engine is designed.
- [`docs/implementation-plan.md`](docs/implementation-plan.md) and
  [`docs/brood-war-plan.md`](docs/brood-war-plan.md): the order in which it was built.

## Contributing

Bug reports and pull requests are welcome; start with [CONTRIBUTING.md](CONTRIBUTING.md). Report
security problems privately, as described in [SECURITY.md](SECURITY.md).

## License

[AGPL-3.0-or-later](LICENSE). This is an unofficial fan project, not affiliated with Blizzard
Entertainment or Fantasy Flight Games. Game artwork, card text and rules belong to their owners
and are not covered by the license; see [NOTICE](NOTICE).
