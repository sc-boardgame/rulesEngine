# CLAUDE.md

Guidance for AI agents working in this repository. Read this first, then the three design
docs it points to.

## What this is

A standalone, deterministic **rules engine** for a digital implementation of *StarCraft: The
Board Game* (Fantasy Flight, 2007) plus its *Brood War* expansion. Scope right now is the
**engine only** — a self-contained, pure core with no networking, no persistence backend, and
no UI. It is designed to later be wrapped by a multiplayer server, so every decision is made
as if this were the authoritative core of such a server, but none of that infrastructure
exists yet.

## Read these before writing code

The design is already worked out in depth. Do not re-derive it — read the source of truth:

- **`reference/rules.md`** — every hard rule, restated concisely and **ID-tagged**
  (`PLAN-BG-040`, `BTL-BG-010`, …). ~200 atomic, individually-enforceable rules. This is the
  **completeness checklist** the whole project is measured against. Base game is captured now;
  Brood War (`-BW-`) rules interleave into the same file with explicit supersede/replace
  semantics (a struck-through `-BG-` ID points to its `-BW-` replacement; both texts are kept).
- **`architecture.md`** — *what* the engine is: the state model, the `Engine` facade, the flow
  machine, the view projector, the effect/hook system, persistence. Rule IDs are cited
  throughout and should be cited from code and tests the same way.
- **`implementation-plan.md`** — *what to build first, in what order, and why*: milestones
  M0–M13, walking-skeleton-first. **This is the roadmap — consult it to know what milestone
  we're in and what's in/out of scope for the current work.**

When a design question comes up, the answer is very likely already in one of these three. Cite
the relevant section (e.g. "`architecture.md §5`") rather than inventing a new approach.

## Current status

**M2 complete — the flow machine, reducer, and Engine facade are proven end to end; M3 is next.**
The interaction machine now runs: `Flow` carries the `PStack<Frame> stack` (head = top) and
`PVector<InputRequest> open` M1 deferred; a sealed `Frame` (`PhaseFrame` outer / `TurnFrame`
inner) and sealed `InputRequest` (`AwaitTurnAction`) live in `engine.state` (kept free of any
`engine.command` dependency). `Engine` (facade) + `DefaultEngine` expose the three operations;
`Reducer.reduce` is the pure heart — an exhaustive pattern-match over the sealed `Frame`/`Command`
types that pops the `TurnFrame`, advances the `PhaseFrame` beneath (cycling players, or advancing
the phase in the fixed `RND-BG-020` order when all have acted), threads the seeded RNG in-state
via `engine.rng.Prng` (SplitMix64), emits typed `Event`s, and returns a sealed `ReduceOutcome`
(`Accepted` `ReduceResult` | `Rejected` with a `RuleId`-carrying `Rejection`). `LegalCommands`
(the offer/accept instrument) lives in `engine.reduce`; `ViewProjector.viewFor` is a first-pass
**non-redacting** passthrough (real per-player redaction is M3). The whole thing is driven by the
trivial `Pass` order from the `GameStateBuilder.twoPlayerPlanningStart()` fixture.

`./gradlew verify` is green (77 tests): layered per the plan — `PrngTest` (determinism), the
`legalCommands` property test (offered⇔accepted + "serializable-and-reloadable after every
command"), and a **golden 2-command replay** that folds to a known final state (RNG advanced
twice, exact event stream). Serialization round-trips cover every new shape. Coverage now
honestly lights up exactly **RND-BG-020** (phase order) and **RND-BG-030** (turn taking) — the
durable flow-machine rules, not phase *content*; the dashboard reports 2/345 implemented+tested.
The Brood War entity maps (installations, leadership, guard tokens) remain deferred to M12. The
immediate next step is **M3 — the Planning Phase** per `implementation-plan.md` §3 (real
face-down order placement, the view projector earning its keep, `legalCommands` for placements).

The M0 scaffolding remains: the Gradle project (Java 21, JUnit 5, PCollections) builds green,
the `architecture.md §10` package skeleton exists as documented `package-info.java` files, the
`RuleId` traceability registry + coverage dashboard are live, and verification runs **locally**
(no cloud CI) via the `verify` Gradle task and the git pre-push hook.

## Tech stack (decided)

- **Java 21+** — the design leans hard on `record` types (dumb immutable entities),
  `sealed interface` + pattern-matching `switch` (exhaustive handling of every `Command` /
  `Event` / `Frame`), so these are non-negotiable. See `architecture.md §2`.
- **Gradle with the Kotlin DSL** (`build.gradle.kts`).
- **JUnit 5** for tests.
- **PCollections** for the normalized state maps — *persistent* (structure-sharing immutable)
  collections, so consecutive game states share structure instead of deep-copying on every
  micro-step of combat. This is a deliberate choice over Vavr: the engine models
  optionality/errors with its own sealed types (the typed `Rejection` hierarchy), so Vavr's
  functional wrappers would be redundant; PCollections does just the one job the design needs.

## Non-negotiable properties

Every change must preserve these (from `architecture.md §1`):

- **Deterministic** — `reduce` is a pure function; no I/O, never mutates its input. All
  randomness flows through a **seeded `Rng` carried in state**, never `Math.random()` or
  ambient randomness.
- **Serializable** — state is normalized, ID-keyed records; **all cross-entity relationships
  are IDs**, never object references. No entity holds a pointer to another entity.
- **Replayable** — the command log re-folds through the reducer to regenerate state.
- **Per-player visibility** — hidden info is stripped on the way out by the view projector, not
  handled in the reducer. The reducer always operates on full state.

If a change would break one of these, stop and reconsider — they underpin everything downstream.

## Conventions (uphold on every milestone)

These are the standing rules from `implementation-plan.md §2`:

- **Rule-ID traceability.** Every reducer branch, rule predicate, and effect handler cites the
  rule ID(s) it implements; every test is tagged with the ID(s) it exercises. The mechanism is
  a **generated/checked `RuleId` enum** (one constant per ID in `reference/rules.md`), and IDs
  are **cited by passing those typed constants around in code** — into typed `Rejection`s
  (e.g. `new NoFriendlyPresence(RuleId.PLAN_BG_040)`, as in `architecture.md §3`), into handler
  registrations, and referenced by value in tests. A **coverage report** cross-checks the enum
  against `rules.md` and reports which IDs have an implementation reference and a test — this is
  the project's progress dashboard. Prefer the typed constant over a bare string or comment so
  a typo won't compile.
- **Purity discipline.** No I/O in `reduce`; no mutation of inputs; randomness only through the
  in-state `Rng`.
- **Layered tests:** (1) unit tests per rule ID — the completeness backbone; (2) property tests
  via `legalCommands` — every offered command is accepted and every accepted command was
  offered, plus "state stays serializable-and-reloadable after every command"; (3) golden
  replay tests — a recorded command log folds to a known final state.
- **Serialization is proven continuously.** Every new state shape gets a round-trip
  (serialize → deserialize → equals) test in the same milestone that introduces it.
- **BG/BW as config from day one.** Even while only the base game is implemented, handlers gate
  on `Ruleset` (see `architecture.md §8`) rather than hard-coding base-game assumptions, so the
  Brood War milestone (M12) is a data/flag merge, not a rewrite.
- **`legalCommands` is a testing instrument, not an afterthought.** Implement it alongside each
  phase; it powers the property tests above and makes bots/UI free later.

## Package layout

Java sources live under `gameServer/` (per `architecture.md §10`):

```
gameServer/
  engine/
    state/         records: GameState, Entities, Flow, Rng, Ruleset, Visibility, entity records
    command/       sealed Command hierarchy + typed Rejection
    event/         sealed Event hierarchy (the deltas)
    reduce/        the reducer + per-phase/step/frame handlers (the flow machine)
    rules/         pure predicates & value calculators (return typed results, cite rule IDs)
    query/         pure reads: adjacency, control, legal targets, order-placement legality
    effect/        hook points + card/keyword/module handler registry
    view/          the per-player view projector (redaction)
    rng/           seeded PRNG
    Engine.java    the facade (reduce / viewFor / legalCommands)
  persistence/     command log + in-memory state-stack cache (behind the facade)
```

Dependency direction: `reduce` depends on `rules`, `query`, `effect`; `rules` and `query`
depend only on `state`; `effect` handlers depend on `state` + `query` + `rules`. Nothing
depends on `persistence` or `view` except the facade. Entities never depend on anything.

## Build & test commands

Gradle (Kotlin DSL) with the committed wrapper. Java main sources live under `gameServer/`
(that directory is the source root); tests live under `gameServerTest/`.

```
./gradlew verify        # THE gate: compile + all tests + rule-coverage dashboard (run this)
./gradlew build         # compile + run the JUnit 5 suite
./gradlew test          # run the JUnit 5 suite only
./gradlew ruleCoverage  # print the rule-ID coverage dashboard; writes
                        #   build/reports/rule-coverage/coverage.md
```

**Local verification, not cloud CI.** `verify` is the single local gate and also runs
automatically from the `.githooks/pre-push` hook. The hook is activated per-clone with
`git config core.hooksPath .githooks` (already set on this machine); bypass in an emergency
with `git push --no-verify`.

**Rule-ID traceability is enforced by the build.** `RuleId` (in `engine.rules`) is a generated
enum with one constant per ID in `reference/rules.md`; `RuleIdRegistryTest` fails the build if
the enum and the reference file ever drift. Cite rules from code and tests with the typed
constants (e.g. `RuleId.CORE_BG_010`) — the coverage report counts those `RuleId.<CONST>`
citations to report what is implemented and tested. If you add or renumber a rule in
`reference/rules.md`, regenerate `RuleId.java` via `engine.rules.RuleIdSourceGenerator`
(its `main` in `gameServerTest/`).

## Working style

- **Commit directly to `main`** — no feature branches for this project.
- Follow the milestone order in `implementation-plan.md`. Don't skip ahead to the interesting
  rules (combat) before the risky spine (flow machine + hidden-info/RNG) is proven — that
  sequencing is the whole point of the plan (`§1`, `§4`).
- Each milestone ends feature-complete and tested for its scope, with rule-ID coverage as the
  objective progress metric.
- **Run every milestone with the orchestration workflow below.** When the user says something
  like "go implement M1", that is the whole brief — plan and execute it that way without asking
  for more.

## Running a milestone (orchestration workflow)

This is how milestones are implemented in this repo. The user's standing expectation is: they
say **"go implement M\<n\>"** and you take it from there, in this exact style, **without asking
follow-up questions unless something is genuinely blocking** (a real ambiguity or an
irreversible/outward-facing action — not a choice you can make from the design docs).

**You are the orchestrator (strong model). Delegate implementation to subagents.**

- **Stay the orchestrator on the strong (Opus) model.** Do the planning, sequencing, review,
  and integration yourself. Tokens are finite: do **not** pour the bulk implementation into your
  own context — hand the actual coding to **subagents on cheaper models suited to the task**
  (`sonnet` for real Java implementation; `haiku` for mechanical/boilerplate). Reserve the strong
  model for orchestration and review.
- **Plan first, from the source of truth.** You already have what you need: `architecture.md`,
  `implementation-plan.md`, and `reference/rules.md`. Read the milestone's section, restate its
  goal / rules / exit criterion, and break it into scoped subtasks. Don't re-derive the design.
- **De-risk the critical path yourself before delegating.** Anything infra-shaped or
  cross-cutting where a wrong guess would block or mislead every subagent (build/toolchain
  changes, a new shared type, a tricky parse, a network/tooling unknown) — prove it yourself
  first and establish a green baseline, so subagents start on solid ground.
- **Give subagents complete, self-contained specs.** They start cold with none of this
  conversation's context. Spell out: the layout facts (sources under `gameServer/`, tests under
  `gameServerTest/`), exact files to create, the rule IDs in scope and how to cite them
  (`RuleId.<CONST>`), the tests expected, the build/verify commands, and a crisp definition of
  done. Tell each subagent which files it owns so parallel agents don't collide; sequence agents
  that share a file. Have each run `./gradlew verify` and report results back.
- **Review every change thoroughly — this is non-negotiable.** Do not trust a subagent's
  "it's green" at face value. Read the load-bearing code yourself, run a **clean/uncached**
  `./gradlew verify`, and exercise both the success **and** failure paths of anything that gates
  (a test that should fail must actually fail). Correct course or send the subagent back before
  committing. Subagents may catch mistakes in your brief — treat that as a win and fix the brief.
- **Commit directly to `main` in logically-scoped commits** (one concern per commit), each
  message citing the relevant `architecture.md`/rule references, with the standard
  `Co-Authored-By` trailer. Keep the working tree clean.
- **Track progress with the task tools** (one task per subtask; mark in-progress/completed as you
  go) so the run is legible.
- **End with a detailed report** of what changed, how it was verified, any corrections made, and
  what the next milestone is.
- **Uphold the standing conventions** (rule-ID traceability, purity discipline, layered tests,
  continuous serialization round-trips, BG/BW gating, `legalCommands` per phase) and keep the
  rule-coverage dashboard (`./gradlew ruleCoverage`) as the objective progress metric.
