# Running a milestone

This doc is the step-by-step protocol for turning a milestone brief into committed, tested code.
`CLAUDE.md`'s "Working style" section names the one-line rule (solo mode by default; run this
workflow whenever the user says "go implement M\<n\>") — this file is the full protocol it points
to.

Two modes are available. **Solo mode is the default.** When the user says **"go implement
M\<n\>"**, that is the whole brief — plan and execute it in solo mode **without asking follow-up
questions unless something is genuinely blocking** (a real ambiguity or an irreversible/
outward-facing action — not a choice you can make from the design docs). Switch to orchestration
mode only when the user explicitly asks for it (e.g. "go implement M\<n\> with orchestration",
"...with subagents").

Whichever mode is used, the bar is the same: the milestone must be planned against the design
docs, implemented, tested with the full layered test suite, and reviewed against the standing
conventions before it's committed. The modes differ only in *who* does the work, not in how
thoroughly it's checked.

## Solo mode (default)

You implement the milestone yourself, in the currently selected agent/model, with no subagents
spawned. You are doing all six of the orchestration-mode roles below in your own context instead
of delegating them — nothing about planning, testing, or review gets skipped or abbreviated
because no subagents are involved.

**Track these six steps with the task tools (`TaskCreate`/`TaskUpdate`), every time — one task
per step below, created before you start step 1 and marked in-progress/completed as you move
through them.** This is not optional bookkeeping: it's how progress through a milestone stays
legible mid-run and after a context compaction. Do this even though you're not delegating to
subagents.

1. **Plan.** Read the milestone's section in `docs/implementation-plan.md`, the rule IDs it covers in
   `docs/rules.md`, and the relevant `docs/architecture.md` sections. Restate the goal, the rules
   in scope, and the exit criterion before writing code. Don't re-derive the design — cite it.
2. **Implement.** Write the code, citing rule IDs (`RuleId.<CONST>`) per the traceability
   convention, keeping purity discipline and the package dependency direction (`docs/architecture.md
   §9`) intact as you go.
3. **Test.** Write the full layered test suite per rule ID (`Decider.decide` unit tests,
   `legalCommands` property tests, golden replay tests, `Applier.apply` fold tests) plus a
   serialization round-trip test for any new state shape, per the standing conventions above.
4. **Verify.** Run a clean `./gradlew verify` yourself. Don't trust "it compiles" — read back the
   load-bearing code and exercise both the success and failure paths of anything that gates (a
   test that should fail must actually fail).
5. **Review.** Re-read your own diff as if reviewing someone else's PR: rule-ID coverage, purity,
   BG/BW gating, dependency direction, the standing conventions above — including whether
   `docs/api-reference.md` needs updating for any contract change this milestone made. Fix
   anything you find rather than letting it ride.
6. **Commit & report.** Commit directly to `main` in logically-scoped commits and end with a
   detailed report, per "Closing out a milestone" below.

## Orchestration mode (opt-in, ask for it by name)

Reach for this when a milestone is large enough, or has enough independent/parallelizable
subtasks, that spreading the implementation across subagents is worth the coordination overhead
— or whenever the user asks for it explicitly.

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
   milestone's section in `docs/implementation-plan.md` plus the rule IDs it covers in
   `docs/rules.md` and the relevant `docs/architecture.md` sections; restate the goal, the rules
   in scope, and the exit criterion; then decompose into scoped subtasks with explicit
   dependencies and file ownership (which subtasks can run in parallel because they touch
   disjoint files, which must be sequenced because they share one). Don't re-derive the design —
   cite it. De-risk any infra-shaped or cross-cutting unknown yourself before the graph is handed
   off (a new shared type, a build/toolchain change, a tricky parse) — a wrong guess there would
   mislead every downstream worker.

3. **Context Builder** (you, or an `Explore`/`general-purpose` subagent per task)
   For each task node, prepares the minimal, self-contained brief its Coding Worker needs: the
   layout facts (sources under `src/main/java/`, tests under `src/test/java/`), the exact files to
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
   direction (`reduce → rules/query/effect`, etc., per `docs/architecture.md §9`) still holds, and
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

## Closing out a milestone

- **Commit directly to `main` in logically-scoped commits** (one concern per commit), each
  message citing the relevant `docs/architecture.md`/rule references. Keep the working tree
  clean. (Never add a `Co-Authored-By: Claude ...` trailer — see `CLAUDE.md`'s "Working style".)
- **Write the detailed record straight into the milestone's plan doc, not into `CLAUDE.md`.**
  Append an "As implemented" note under that sub-milestone's own section in
  `docs/plans/m<n>-*.md` — what shipped, every correction/gap discovered, the design rationale —
  the same depth this project has always produced, it just doesn't belong in `CLAUDE.md` itself
  (see `CLAUDE.md`'s "Current status"). If the plan doc doesn't yet have a place for it (a
  milestone outside any existing plan doc, or a standalone fix between milestones), add one — a
  `### M<n>.<k>` section or a `## Standalone fixes` section, following the existing files'
  pattern.
- **Then update `CLAUDE.md`'s "Current status"** with a short bullet (3–6 lines) per the rule
  stated there, pointing at the plan doc for detail — write it condensed the first time, not as a
  full report to be shrunk down later.
- **Update `docs/api-reference.md` for any contract change this milestone made** — new/changed
  `Command`s, `Event`s, `Rejection`s, `PlayerView`/`RedactedEvent` fields, `GameState` shape, or
  `Catalog`/`CatalogExporter` schema version, plus the doc's own "Scope / status" line if the
  milestone moves that boundary. If the milestone touched none of those shapes, no update is
  needed — but check, don't assume. This is a required step, not optional cleanup; see
  `CLAUDE.md`'s corresponding convention.
- **End with a detailed report to the user** (chat, not a file) of what changed, how it was
  verified, any corrections made during the Integrator/Verifier passes, and what the next
  milestone is — this is where the full narrative belongs, not in `CLAUDE.md`.
- **Uphold the standing conventions** (rule-ID traceability, purity discipline, layered tests,
  continuous serialization round-trips, BG/BW gating, `legalCommands` per phase, keeping
  `docs/api-reference.md` current) and keep the rule-coverage dashboard (`./gradlew
  ruleCoverage`) as the objective progress metric.
