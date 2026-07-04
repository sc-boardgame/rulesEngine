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

**M3 complete — the Planning Phase runs end to end: real face-down order placement, hidden-info
redaction, and the first `engine.query` content; M4 (the Execution Phase) is next.** The M2 `Pass`
walking skeleton is superseded (not extended): `Command.PlaceOrder(player, planet, type)`,
`Event.OrderPlaced(id, owner, planet, type, stackPosition)`, and `InputRequest.AwaitOrderPlacement`
replace `Pass`/`TurnPassed`/`AwaitTurnAction`, and `Rejection.NoFriendlyPresence` joins the typed
hierarchy. No new `Frame` type: the `PhaseFrame`'s `pending` is seeded with the flat 8-turn cycle
`[p1,p2,…]` and `pending.minus(player)` cycles it (four orders each, PLAN-BG-010/020). New entity
IDs are minted deterministically from a monotonic `long nextOrderSeq` on `GameState` — `Decider`
reads it (`"o"+seq`), `Applier` bumps it (the convention every future created-entity kind reuses).
`Decider.decide` now evaluates a placement: wrong player → `NotActivePlayer` (RND-BG-030),
`SPECIAL_*` → `UnexpectedCommand` (out of scope until M4, PLAN-BG-010), off-presence →
`NoFriendlyPresence` (PLAN-BG-040), else `OrderPlaced` with `stackPosition` = current stack size,
plus a paired `PhaseAdvanced` when the placement empties `pending`. `Applier.apply` owns the entity
writes too now: it records the `Order`, appends it on top of the planet's `OrderStack`
(PLAN-BG-050/080), bumps the counter, and cycles the turn; `applyPhaseAdvanced` is **phase-aware**
and **parks** at the Execution boundary (pushes the new `PhaseFrame` only — no `TurnFrame`, no open
request; Execution's turn structure is M4). `engine.query.OrderPlacement` (the package's first
content) supplies the pure presence/adjacency reads (`hasPresence`/`isAdjacent`/`canPlaceOrder`,
PLAN-BG-040) that both `Decider` and `LegalCommands` call through. `decide`'s internal
cascade-loop is still **deliberately not built** — no M3 rule needs it (M6's shuffles at the
earliest). The view projector now earns its keep: distinct **redacted view types** in
`engine.view` (`OrderView`/`EventView`, chosen over Optional-nulled canonical records per
`architecture.md` §6) — `PlayerView` exposes the public entity maps plus a redacted
`PMap<OrderId, OrderView>` whose `face` is present iff the viewer owns the token (PLAN-BG-030/060),
and `ViewProjector.redact` / `Engine.redact` produce per-player `EventView` deltas; `reduce` still
returns full canonical events (log/applier truth), redaction is a separate on-the-way-out step.
View types are **not** `Serializable` (`Optional` isn't, and views are transient projections, not
persisted state). The whole thing is driven from the `twoPlayerPlanningStart()` fixture.

`./gradlew verify` is green (91 tests): layered per the plan — `decide` unit tests per rule ID
(presence/adjacency placement, off-presence/wrong-player/`SPECIAL_*` rejections, stacking,
8th-order phase advance), the `legalCommands` property test (offered⇔accepted +
"serializable-and-reloadable after every command" across a full 8-placement game), `Applier` fold
tests (order added / stack appended / counter bumped / turn cycled / parking `PhaseAdvanced`),
a **golden 8-command replay** to a known final state (exact event stream, both stacks correct,
parked at Execution, `Rng` carried untouched — first real consumption is M6's shuffle), and view
tests that fail if redaction were a passthrough. Serialization round-trips cover every new
persisted shape. Coverage now lights up exactly **RND-BG-020/030** plus **PLAN-BG-010/020/030/040/
050/060/080** — 9/345 implemented+tested. The Brood War entity maps (installations, leadership,
guard tokens) remain deferred to M12. The immediate next step is **M4 — the Execution Phase** per
`implementation-plan.md` §4 (revealing and resolving the parked order stacks top-first).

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
- **Layered tests:** (1) unit tests per rule ID against `Decider.decide` — the completeness
  backbone; (2) property tests via `legalCommands` — every offered command is accepted and every
  accepted command was offered, plus "state stays serializable-and-reloadable after every
  command"; (3) golden replay tests — a recorded command log folds to a known final state; (4)
  apply-fold tests against `Applier.apply` — given a state and an event, the exact expected next
  state, independent of whether `decide` would ever legally produce that event
  (`architecture.md §3.1`).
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
    reduce/        Decider (decide: rule evaluation -> events|rejection) + Applier (apply: the
                   deterministic event fold -> state) + per-phase/step/frame handlers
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

**Six roles, one loop.** You (the strong/Opus model) are always the **Orchestrator** and never
disappear into implementation work yourself. Every other role is a delegation — most are
subagents, some are just a distinct pass you make in your own orchestrator context. Tokens are
finite: do not pour bulk implementation into your own context.

1. **Orchestrator (you — strong model, never delegated away)**
   Owns the task graph, its dependencies, and the state of the run end to end: which tasks are
   planned, in progress, blocked, integrated, or verified. Drives every other role, resolves
   blocking ambiguities (asking the user only when a role surfaces one that's genuinely
   irreversible or underspecified in the design docs), and is the only role that commits to
   `main`. Track the task graph with the task tools (one task per node in the graph; mark
   in-progress/completed as roles report back) so the run is legible.

2. **Planner** (you, or a `Plan`-type subagent for a large/ambiguous milestone)
   Converts the milestone brief into an implementation plan and a **task graph**: read the
   milestone's section in `implementation-plan.md` plus the rule IDs it covers in
   `reference/rules.md` and the relevant `architecture.md` sections; restate the goal, the rules
   in scope, and the exit criterion; then decompose into scoped subtasks with explicit
   dependencies and file ownership (which subtasks can run in parallel because they touch
   disjoint files, which must be sequenced because they share one). Don't re-derive the design —
   cite it. De-risk any infra-shaped or cross-cutting unknown yourself before the graph is handed
   off (a new shared type, a build/toolchain change, a tricky parse) — a wrong guess there would
   mislead every downstream worker.

3. **Context Builder** (you, or an `Explore`/`general-purpose` subagent per task)
   For each task node, prepares the minimal, self-contained brief its Coding Worker needs: the
   layout facts (sources under `gameServer/`, tests under `gameServerTest/`), the exact files to
   create or touch, the rule IDs in scope and how to cite them (`RuleId.<CONST>`), the existing
   types/signatures it must interoperate with, the tests expected, and a crisp definition of
   done. Coding Workers start cold with none of this conversation's context, so under-specifying
   here is the most common cause of a bad implementation — spell it out rather than assuming the
   worker will infer it.

4. **Coding Workers (multiple, run in parallel where the graph allows)**
   Each implements exactly one independent task from the graph, from its Context Builder brief.
   Use subagents on cheaper models suited to the task (`sonnet` for real Java implementation,
   `haiku` for mechanical/boilerplate) — reserve the strong model for orchestration/planning/
   review. Launch independent tasks as parallel `Agent` calls in a single message; sequence
   tasks that share a file rather than parallelizing them. Each worker runs `./gradlew verify`
   itself before reporting back, but that self-report is not the gate (see Verifier below).

5. **Integrator (you)**
   Once a batch of Coding Workers reports back, merge their changes into one coherent tree:
   check for edits that collided or drifted from their brief, confirm the package dependency
   direction (`reduce → rules/query/effect`, etc., per `architecture.md §10`) still holds, and
   reconcile any two workers' output that touches a shared boundary (e.g. both extending the
   same sealed interface). This is where you catch integration bugs no single worker could see.

6. **Verifier/Reviewer (you, running a clean build, plus your own review pass)**
   Do not trust a worker's "it's green" at face value. Run a **clean/uncached** `./gradlew
   verify` yourself, read the load-bearing code, and exercise both the success **and** failure
   paths of anything that gates (a test that should fail must actually fail). Check the standing
   conventions below were upheld. Either **approve** (proceed to commit) or **generate follow-up
   tasks** — new nodes fed back into the task graph (step 1) and routed to a fresh Coding Worker
   — rather than patching everything yourself. Subagents catching mistakes in your own brief is
   a win, not a failure; fix the brief and re-run the affected task.

**Closing out a milestone:**

- **Commit directly to `main` in logically-scoped commits** (one concern per commit), each
  message citing the relevant `architecture.md`/rule references, with the standard
  `Co-Authored-By` trailer. Keep the working tree clean.
- **End with a detailed report** of what changed, how it was verified, any corrections made
  during the Integrator/Verifier passes, and what the next milestone is.
- **Uphold the standing conventions** (rule-ID traceability, purity discipline, layered tests,
  continuous serialization round-trips, BG/BW gating, `legalCommands` per phase) and keep the
  rule-coverage dashboard (`./gradlew ruleCoverage`) as the objective progress metric.
