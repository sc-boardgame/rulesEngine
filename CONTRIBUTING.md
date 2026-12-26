# Contributing

Read [`CLAUDE.md`](CLAUDE.md) and the design docs it points to ([`docs/rules.md`](docs/rules.md), [`docs/architecture.md`](docs/architecture.md)). Every rule is ID-tagged; code and tests cite those IDs.

A Java 24 JDK (the build pins the toolchain).

```sh
./gradlew verify        # compile + all tests + rule-coverage report (the gate)
./gradlew test          # tests only
```

- Open an issue first for larger changes.
- PR titles follow [Conventional Commits](https://www.conventionalcommits.org/) (`fix:`, `feat:`, ...); PRs are squash-merged.
- Logic changes need tests.
- No artwork, card scans or rulebook pages from the published game.

Contributions are licensed under the [AGPL-3.0-or-later](LICENSE).
