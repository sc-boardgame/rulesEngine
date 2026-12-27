# CLAUDE.md

Guidance for AI agents working in this repository. Read this first, then the four design
docs it points to.

## What this is

A standalone, deterministic **rules engine** for a digital implementation of *StarCraft: The
Board Game* (Fantasy Flight, 2007) plus its *Brood War* expansion. Scope right now is the
**engine only** — a self-contained, pure core with no networking and no UI. It is designed to
later be wrapped by a multiplayer server, so every decision is made
as if this were the authoritative core of such a server, but none of that infrastructure
exists yet.

## Read these before writing code

The design is already worked out in depth. Do not re-derive it — read the source of truth:

- **`docs/rules.md`** — every hard rule, restated concisely and **ID-tagged**
  (`PLAN-BG-040`, `BTL-BG-010`, …). ~200 atomic, individually-enforceable rules. This is the
  **completeness checklist** the whole project is measured against. Base game is captured now;
  Brood War (`-BW-`) rules interleave into the same file with explicit supersede/replace
  semantics (a struck-through `-BG-` ID points to its `-BW-` replacement; both texts are kept).
- **`docs/architecture.md`** — *what* the engine is: the state model, the `Engine` facade, the flow
  machine, the view projector, the effect/hook system. Rule IDs are cited throughout and should
  be cited from code and tests the same way.
- **`docs/implementation-plan.md`** — *what to build first, in what order, and why*: the base
  game's milestones M0–M12, walking-skeleton-first. **This is the roadmap — consult it to know
  what milestone we're in and what's in/out of scope for the current work.**
- **`docs/brood-war-plan.md`** — the same thing for the *Brood War* expansion: milestones
  BW1–BW14, covering every `-BW-` rule ID (including `VAR-BW-*`/`SCEN-BW-*`) and all 92 printed
  Brood War card designs. A standalone companion to the base-game plan, not a section of it.
  Consult it whenever the work is expansion-scoped. **It was re-derived against the real component
  data in `docs/data/bw_*` after that data landed** — the milestone numbers, D4 and F4 all changed
  in that pass, so treat any BW milestone number quoted elsewhere in this file or in
  `docs/plans/` as predating the revision unless it agrees with the plan.

When a design question comes up, the answer is very likely already in one of these four. Cite
the relevant section (e.g. "`docs/architecture.md §5`") rather than inventing a new approach.

A fifth doc, **`docs/api-reference.md`**, is the field-by-field client/UI contract *derived*
from these four plus the actual `Command`/`Event`/`Rejection`/`PlayerView`/`Catalog` shapes —
it isn't source-of-truth design, so it's not required reading before writing code, but it must
be kept current whenever code changes the contract it documents. See the "`docs/api-reference.md`
is kept current..." convention below.

## Current status

**Keep this section skimmable — one line per milestone, no more.** This list is read by every
future agent as standing context, so it must stay cheap to read. The full rule-by-rule history,
every correction/gap, and the design rationale for a milestone belongs in that milestone's own
`docs/plans/m<n>-*.md` / `docs/plans/bw<n>-*.md` file — write it there directly. Standalone fixes
and gap-fixes between milestones don't get their own bullet here; find them via git history
(`git log --grep=Gap-fix`) or `docs/plans/gap-fix-*.md`.

**Base game (M0–M11): feature-complete**, including Event-card effects.

- M0 — project scaffolding, `RuleId` registry + coverage tooling.
- M1 — `GameState` data model, `engine.catalog` + `CatalogExporter`, `GameStateBuilder` fixture.
- M2 — `Engine` facade, `Decider`/`Applier` split, the flow stack.
- M3 — Planning Phase, first real view-projector redaction.
- M4 — Execution Phase: order reveal/execute, Build orders, obstruction. `docs/plans/m4-build-order-plan.md`
- M5 — Regrouping Phase and the full win-condition family. `docs/plans/m5-regrouping-plan.md`
- M6 — Setup and the galaxy, start to finish. `docs/plans/m6-setup-galaxy-plan.md`
- M7 — Mobilize's Move Units step. `docs/plans/m7-mobilize-plan.md`
- M8 — Combat core, start to finish. `docs/plans/m8-combat-core-plan.md`
- M9 — Effect/hook system and Combat/Technology card keywords. `docs/plans/m9-combat-cards-keywords-plan.md`
- M10 — Research, Modules, and Buildings. `docs/plans/m10-research-modules-buildings-plan.md`
- M11 — Event-card effects, closing out base-game scope. `docs/plans/m11-event-card-effects-plan.md`

**Brood War (`docs/brood-war-plan.md`): BW1–BW9 done.** All 43 Brood War Combat and Technology
card designs are authored and `SET-BW-006`'s 20-card-per-race Combat deck is real; Stage II/III
Leadership cards, heroes, and Brood War Event cards are later milestones' job — see
`docs/brood-war-plan.md` for what's next.

- BW1 — Component data & catalog schema. `docs/plans/bw1-component-data-catalog-schema-plan.md`
- BW2 — Resource tokens & the `Payment` refactor. `docs/plans/bw2-resource-tokens-payment-refactor-plan.md`
- BW3 — Leadership card framework, Brood War Setup, 15 Stage I cards. `docs/plans/bw3-leadership-framework-setup-plan.md`
- BW4 — The Brood War board: unit-limit areas & installations. `docs/plans/bw4-board-installations-plan.md`
- BW5 — Special orders reworked: the pool, strategic areas, the Star order. `docs/plans/bw5-special-order-pool-plan.md`
- BW6 — The Defend order & guard tokens. `docs/plans/bw6-defend-order-guard-tokens-plan.md`
- BW7 — The new modules: Defensive, Assist, Offensive. `docs/plans/bw7-new-modules-plan.md`
- BW8 — The new combat keywords: Cloaking, Sacrifice, Collateral Damage, Mind Control, Recharge, plus BW9/BW10 supporting `Ability` infrastructure. `docs/plans/bw8-new-combat-keywords-plan.md`
- BW9 — All 43 Brood War Combat and Technology card designs, deck assembly completed. `docs/plans/bw9-combat-technology-cards-plan.md`
- BW12/BW13 — The optional rules and game modes (`Ruleset.variants`), base-game variants included. `docs/plans/bw12-optional-rules-plan.md`
- BW14 — The printed scenarios, Trump Card still missing. `docs/plans/bw14-scenarios-plan.md`

**Rule coverage drifts every milestone — don't trust a number in prose.** Run `./gradlew
ruleCoverage` (or read `build/reports/rule-coverage/coverage.md`) for the current count instead of
this doc's last snapshot.

## Tech stack (decided)

- **Java 21+** — the design leans hard on `record` types (dumb immutable entities),
  `sealed interface` + pattern-matching `switch` (exhaustive handling of every `Command` /
  `Event` / `Frame`), so these are non-negotiable. See `docs/architecture.md §2`.
- **Gradle with the Kotlin DSL** (`build.gradle.kts`).
- **JUnit 5** for tests.
- **PCollections** for the normalized state maps — *persistent* (structure-sharing immutable)
  collections, so consecutive game states share structure instead of deep-copying on every
  micro-step of combat. This is a deliberate choice over Vavr: the engine models
  optionality/errors with its own sealed types (the typed `Rejection` hierarchy), so Vavr's
  functional wrappers would be redundant; PCollections does just the one job the design needs.

## Non-negotiable properties

Every change must preserve these (from `docs/architecture.md §1`):

- **Deterministic** — `reduce` is a pure function; no I/O, never mutates its input. All
  randomness flows through a **seeded `Rng` carried in state**, never `Math.random()` or
  ambient randomness.
- **Serializable** — state is normalized, ID-keyed records; **all cross-entity relationships
  are IDs**, never object references. No entity holds a pointer to another entity.
- **Replayable** — the command log re-folds through the reducer to regenerate state.
- **Per-player visibility** — hidden info is stripped on the way out by the view projector, not
  handled in the reducer. The reducer always operates on full state.
- **All domain logic lives in `decide`; `apply` is a mechanical fold.** `decide` is the only
  place a rule is evaluated, and it must emit events expressive enough that a client *could*
  update its UI from the event alone, without recomputing any game logic itself — this is a
  bar for event *expressiveness*, not a mandate that a future client's rendering must be
  event-sourced rather than treating the redacted view (`docs/architecture.md §6`) as its
  source of truth and events as animation cues; that consumption choice is deferred to the UI
  milestone. `apply`/`Applier` may
  only install what an event already carries — no query call that evaluates a rule (classifies
  an outcome, computes "who's next", judges whether a threshold was crossed) may live inside
  `apply`. If `apply` needs a fact like that, `decide` computes it first and puts it on the
  event. See `docs/architecture.md §3.1`.

**This list is absolute.** None of these five may be relaxed, worked around, or quietly
narrowed "just for this milestone" — not by inventing an exception, not because a shortcut is
more convenient, not even if existing code already violates one (flag the violation instead of
matching it). The only way any of these is ever set aside is if the user explicitly asks to
relax this specific property, in this specific instance, after being told what breaks. Silence,
an ambiguous request, or "the user probably wants this to ship faster" is never consent. If you
are about to write code that would violate one of these, stop and ask first.

## Conventions (uphold on every milestone)

These are the standing rules from `docs/implementation-plan.md §2`:

- **Rule-ID traceability.** Every reducer branch, rule predicate, and effect handler cites the
  rule ID(s) it implements; every test is tagged with the ID(s) it exercises. The mechanism is
  a **generated/checked `RuleId` enum** (one constant per ID in `docs/rules.md`), and IDs
  are **cited by passing those typed constants around in code** — into typed `Rejection`s
  (e.g. `new NoFriendlyPresence(RuleId.PLAN_BG_040)`, as in `docs/architecture.md §3`), into handler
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
  (`docs/architecture.md §3.1`).
- **Serialization is proven continuously.** Every new state shape gets a round-trip
  (serialize → deserialize → equals) test in the same milestone that introduces it.
- **BG/BW as config from day one.** Even while only the base game is implemented, handlers gate
  on `Ruleset` (see `docs/architecture.md §7`) rather than hard-coding base-game assumptions, so the
  Brood War plan (`docs/brood-war-plan.md`) is a data/flag merge, not a rewrite.
- **`legalCommands` is a testing instrument, not an afterthought.** Implement it alongside each
  phase; it powers the property tests above and makes bots/UI free later.
- **Event granularity: split only on evidence, not speculation.** Before bundling several facts
  into one `Event` record (or leaving them bundled), check whether `docs/rules.md` already
  names a second rule ID or a concrete future milestone that needs part of the fact
  independently — with a different value, or no value, for the rest. Split along that seam when
  such evidence exists (e.g. `Event.EventCardDrawn`'s `next` field duplicates
  `Event.OrderExecuted`'s, and the future Research order's `RCH-BG-030` draw needs the bare card
  fact without either `next` or `EXEC-BG-050`'s order-forfeiture field — real, named evidence to
  extract a shared turn-advance event and slim the draw event down). Do not atomize a record
  whose sub-facts are always produced together by the same one rule with no known second
  producer (e.g. `OrderPlaced`'s stack-append and schedule-advance) — that's designing for a
  hypothetical, not the real second use, the same over-engineering CLAUDE.md's top-level
  guidance already warns against.
- **`docs/api-reference.md` is kept current in the same commit as the contract change.** It is
  the field-by-field contract client/UI developers build against (`Engine` facade, every
  `Command`/`Rejection`, every `Event` and its redacted wire form, `PlayerView`, `GameState`,
  `Catalog`), and unlike `docs/rules.md`/`docs/architecture.md` it has no build-time check
  keeping it honest — nothing fails if it drifts. Treat any change to one of those shapes as
  incomplete until the reference reflects it: a new/changed `Command`, `Event`, `Rejection`,
  `PlayerView`/`RedactedEvent` field, `GameState` shape, or `Catalog`/`CatalogExporter` schema
  version gets its corresponding table/section updated right there, not deferred. The doc's own
  "Scope / status" line, in the intro blockquote before §1, names the latest milestone
  implemented — bump it whenever a milestone that changes the contract closes. See "Closing out
  a milestone" below, where updating this doc is a standing step, not an afterthought.

## Package layout

Java sources live under `src/main/java/engine/`, split into `state/`, `catalog/`, `command/`,
`event/`, `reduce/{decider,applier}/`, `rules/`, `query/`, `effect/`, `view/`, `rng/`, plus the
`Engine` facade. Full per-package contents and the dependency direction between them (`reduce`
depends on `rules`/`query`/`effect`/`catalog`; `catalog` depends on nothing; nothing depends on
`view` except the facade) are documented once, in `docs/architecture.md §9` — read that rather
than this file for the definitive layout.

## Build & test commands

Gradle (Kotlin DSL) with the committed wrapper, using the standard Maven/Gradle source layout:
Java main sources live under `src/main/java/`; tests live under `src/test/java/`.

```
./gradlew verify        # THE gate: compile + all tests + rule-coverage dashboard (run this)
./gradlew build         # compile + run the JUnit 5 suite
./gradlew test          # run the JUnit 5 suite only
./gradlew ruleCoverage  # print the rule-ID coverage dashboard; writes
                        #   build/reports/rule-coverage/coverage.md
```

**`verify` is the one gate, run in two places.** Locally it runs from the `.githooks/pre-push`
hook — activated per-clone with `git config core.hooksPath .githooks` (already set on this
machine), bypassable in an emergency with `git push --no-verify`. On GitHub it runs again from
`.github/workflows/ci.yml`, on every pull request and on every push to `main`. Same
command either way; the cloud run is a second pair of eyes on a pushed branch, not a replacement
for the local one.

**Rule-ID traceability is enforced by the build.** `RuleId` (in `engine.rules`) is a generated
enum with one constant per ID in `docs/rules.md`; `RuleIdRegistryTest` fails the build if
the enum and the reference file ever drift. Cite rules from code and tests with the typed
constants (e.g. `RuleId.CORE_BG_010`) — the coverage report counts those `RuleId.<CONST>`
citations to report what is implemented and tested. If you add or renumber a rule in
`docs/rules.md`, regenerate `RuleId.java` via `engine.rules.RuleIdSourceGenerator`
(its `main` in `src/test/java/`).

## Working style

- **Commit directly to `main`** — no feature branches for this project.
- **Never add a `Co-Authored-By: Claude ...` trailer (or any AI-attribution trailer) to commit
  messages in this repo.** This overrides Claude Code's default commit template. Commit
  messages should read as this project's own — this is a durable, standing instruction, not a
  one-time cleanup.
- Follow the milestone order in `docs/implementation-plan.md`. Don't skip ahead to the interesting
  rules (combat) before the risky spine (flow machine + hidden-info/RNG) is proven — that
  sequencing is the whole point of the plan (`§1`, `§4`).
- Each milestone ends feature-complete and tested for its scope, with rule-ID coverage as the
  objective progress metric.
- **Run every milestone with the workflow in `docs/workflow.md`.** When the user says something
  like "go implement M1", that is the whole brief — plan and execute it that way without asking
  for more. Default to solo mode; switch to orchestration mode only when the user asks for it by
  name.

## Running a milestone

**Full step-by-step protocol: `docs/workflow.md`.** Two modes: **solo mode is the default** —
when the user says "go implement M\<n\>", that's the whole brief, execute it solo without asking
follow-up questions unless something is genuinely blocking. **Orchestration mode** (spreading
implementation across subagent roles) is opt-in — switch to it only when the user asks for it by
name (e.g. "...with orchestration", "...with subagents"). Both modes hit the same bar before
commit — planned against the design docs, implemented, tested with the full layered suite,
reviewed against the standing conventions — they differ only in *who* does the work.
`docs/workflow.md` also holds the "closing out a milestone" checklist (plan-doc "As implemented"
note, `CLAUDE.md` status bullet, `docs/api-reference.md` update, final report to the user).
