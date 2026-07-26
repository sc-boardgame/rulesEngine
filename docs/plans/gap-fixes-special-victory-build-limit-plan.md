# Gap-fixes plan: Special Victory (`WIN-BG-040`) and the Build-order area unit limit (`BLD-BG-110`)

Not a numbered milestone from `docs/implementation-plan.md` — this doc records two gaps found
during a post-M10 audit of what M11's own exit line ("the base game is genuinely feature-complete")
will actually claim once M11 closes. Neither gap is owned by any currently-planned milestone:
M11's confirmed scope is the 37 printed Event-card designs only (`docs/plans/m11-event-card-effects-plan.md`),
not faction win-condition catalog data or a Build-order legality fix, and M12/M13 are Brood War and
variants respectively. Both fixes are base-game (`-BG-`) scope and belong **before** M12, so that
M11's "feature-complete" claim is actually true when it's written down. Written to be picked up
later, as its own pass (call it **M11.7**, or fold into whichever milestone number is open when
this is implemented — the exact number isn't load-bearing, the scope is).

Audit method note (carried over from the conversation that produced this doc): the rule-coverage
dashboard (`./gradlew ruleCoverage`) is **not** reliable evidence that a rule is enforced — it
counts any `RuleId.X` citation as "implemented," including a citation inside a comment that
documents the rule as a *deliberate, unenforced no-op* (both `WIN-BG-040` and `BLD-BG-110` show
`yes`/`yes` today despite neither being enforced). Verify against the actual code path, not the
dashboard, when this is implemented.

---

## Part A — `BLD-BG-110`: area unit limit not enforced on ordinary Build orders

### The gap

`docs/rules.md`'s `BLD-BG-110`: "build up to the unit build limit; pay each unit's cost and place
it on any friendly or empty area of the active planet, **obeying that area's unit limit**." The
unit-build-limit clause (`UNIT-BG-030`/`080`) is enforced; the area-unit-limit clause is not.
`ConstructionQuery.unitCountInArea` — the real, tested `PlanetDef.unitLimitPerArea` check, already
used by `Command.PlaceStartingForces` (Setup, `GAL-BG-160`), `MobilizeDecider` (`UNIT-BG-010`/
`MOB-BG-090`), and every unit-placing path in `BattleDecider` (retreat, cloak withdrawal, the
battle-cancellation retreat) — is never called from `BuildDecider.decideBuildUnit`. Its own
Javadoc already says so: "Ordinary Build-order unit construction (`BLD-BG-110`) does not yet call
it, though — that area-unit-limit numeric check remains deferred there" (`ConstructionQuery.java`
class doc). Concretely: today a player can `BuildUnit` into an area already at (or past) its
printed cap and the command succeeds.

Flagged and deferred twice already, and never picked back up: `docs/plans/m4-build-order-plan.md`
("not enforced in M4... tracked here so it isn't lost" pattern applied to the sibling `BLG-BG-030`/
`040`/`MOD-BG-010` deferrals) and `docs/plans/m6-setup-galaxy-plan.md:697` ("`BLD-BG-110`'s
ordinary Build-order use remains deferred, not this milestone's job"). M10 closed every other M4
deferral (`BLG-BG-030`/`040`, `UNIT-BG-040`/`080`, `MOD-BG-010`'s space cap) but never this one —
it fell through a real crack between M4/M6/M10, not a decision anyone made to leave it out.

### Fix

Single-file change, `BuildDecider.decideBuildUnit` (`src/main/java/engine/reduce/decider/BuildDecider.java`,
around the existing `ConstructionQuery.isFriendlyOrEmptyArea` check ~line 172): immediately after
that friendly-or-empty check and before the tech-unlock/destroy-cost branch, add

```java
PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
int limit = planetDef.unitLimitPerArea().get(build.areaIndex());
if (ConstructionQuery.unitCountInArea(state, frame.planet(), build.areaIndex()) + 1 > limit) {
    return new Decider.DecideOutcome.Refused(
            new Rejection.AreaUnitLimitExceeded(frame.planet(), build.areaIndex(), limit, RuleId.BLD_BG_110));
}
```

`Rejection.AreaUnitLimitExceeded(PlanetId, int, int, RuleId)` already exists (reused verbatim from
`MobilizeDecider`/`BattleDecider`) — no new `Rejection` or `RuleId` needed.

**Open question to resolve during implementation, not here:** a tech-required unit's destroy-cost
(`BLG-BG-090`) destroys other units in the *same* area as part of the same `BuildUnit` command
(`Command.BuildUnit.destroys()`). Decide whether the limit check should read the area's occupancy
*before* or *net of* that destroy-cost (i.e. can a player destroy a unit and build its replacement
in the same area in one command when the area is exactly at cap?). The printed rule doesn't
obviously answer this — check whether the physical rulebook's FAQ/errata says anything, and if not,
default to "net of the destroy-cost" (compute occupancy after folding the destroy events first),
since that's the more permissive, closer-to-table-experience reading and mirrors how
`BattleDecider`'s own retreat/withdrawal checks read post-cascade occupancy rather than pre-cascade.

No change needed to `BuildBase`/`BuildTransport`/`PurchaseBuildingOrModule` — `unitCountInArea`'s
own doc confirms bases never count against the area unit limit (`UNIT-BG-020`), and buildings/
modules aren't placed as board units at all.

### Tests

- `Decider.decide` unit test: `BuildUnit` into an area already at its printed limit is refused
  with `Rejection.AreaUnitLimitExceeded`/`RuleId.BLD_BG_110`; one unit under the limit succeeds;
  exactly at the limit minus one succeeds and fills it.
- A regression test for the tech-required-unit destroy-cost interaction above, whichever way that
  open question is resolved.
- `legalCommands` property test: `BuildUnit` into a full area is not offered as legal.
- No new state shape, so no new serialization round-trip test is needed.

### Exit

`BLD-BG-110` fully enforced (unit-build-limit clause already was; area-unit-limit clause now is
too) — the pattern already proven at every other unit-placement site (Setup, Mobilize, Battle) now
holds at Build too.

---

## Part B — `WIN-BG-040`: Special Victory has no real per-faction objectives

### The gap

`engine.state.VictoryKind` has no `SPECIAL` variant, by explicit design — its own Javadoc: "no
catalog data modeling any faction's objective yet... add it when the milestone that gives Special
Victory real conditions lands, not speculatively now." `RegroupingDecider`'s Step 7 is a
documented, permanent no-op:

```java
// Step 7 (RuleId.REGR_BG_130/RuleId.WIN_BG_040): a documented no-op — no catalog data
// models any faction's special-victory objective yet ... so this step can never fire.
```

`WinQuery.isTopEventCardStageIII` — the real, tested `WIN-BG-060` Stage III gate — exists and is
unit-tested but is never called from `RegroupingDecider`, since there is nothing for it to gate
yet. `WIN-BG-050` (simultaneous-achievement tiebreak) and `WIN-BG-130` (the Aldaris carve-out
clarifying its threshold change doesn't block *other* factions' Special Victory) are both
correctly unimplemented for the same reason — neither is meaningful until `WIN-BG-040` has real
objectives to check.

Nobody currently owns this. M11's confirmed scope is the 37 printed **Event cards**
(`docs/plans/m11-event-card-effects-plan.md`'s "Confirmed scope boundary") — faction Special
Victory objectives are a different data family (per-faction, not per-card) and were never in that
list. M12 is Brood War (`-BW-` rules only; `WIN-BW-045`'s Leadership-card gate is explicitly *its*
scope, not this one's). M13 is variants. So `WIN-BG-040` sits in a gap between all three.

### What's needed

**1. Source the six factions' printed objective text.** Not in any `docs/data/*.ods` file
today (checked `factions.ods` — it only has starting units/transports/workers, no objective
text). Each of the six base-game factions (`engine.catalog.Faction`: `OVERMIND`, `KERRIGAN`,
`RAYNOR`, `MENGSK`, `TASSADAR`, `ALDARIS`) has a Special Victory condition printed on its Faction
Sheet in the physical game. This needs hand-transcription from the physical rulebook/Faction
Sheets the same way `event_cards.ods` was populated from source material — **do not fabricate or
guess the objective text**; source it for real before writing any evaluator logic, the same
discipline M9/M11 applied to Combat/Technology/Event-card text.

**2. A per-faction objective evaluator, not pure data.** Unlike Event-card effects (which mostly
reduce to threshold/count checks the hook system already models), the six Special Victory
objectives are structurally distinct from each other (a rough sketch, to confirm against the
sourced text: some are "control N specific planets," some are resource/tech thresholds, some are
combat-outcome counts) — this is the same shape problem M9's `Ability` sealed hierarchy solved for
per-card behavior, not a flat data table. Model it the same way: a small sealed interface (e.g.
`SpecialVictoryObjective`) with one variant per distinct *mechanism* (not necessarily one per
faction, if two objectives share a shape), each holding whatever typed parameters it needs, plus
one `WinQuery` method per variant kind that reads `GameState` and returns whether `player` has met
it. Attach one `SpecialVictoryObjective` per `Faction` as new catalog data (`Catalog.java` /
`CatalogFixtures.java`, mirroring how `Ability` data is attached to cards).

**3. Wire `RegroupingDecider` Step 7 for real:**
- Replace the no-op with a real check: for each non-eliminated player, evaluate their faction's
  `SpecialVictoryObjective` against the state as of Step 7 (`REGR-BG-130`).
- Gate by `WinQuery.isTopEventCardStageIII` (`WIN-BG-060`) — already implemented, just needs to be
  called from here instead of nowhere.
- If exactly one player qualifies, that player wins (`Event.GameEnded(VictoryKind.SPECIAL,
  singleton)`).
- If two or more qualify simultaneously, apply `WIN-BG-050`'s tiebreak: most conquest points,
  then fall through to the existing `WIN-BG-030` Normal Victory tiebreaker chain
  (`WinQuery.resolveNormalVictoryWinners`'s chain is already written generically enough to reuse —
  confirm it doesn't assume Normal Victory's own 15/20-point threshold anywhere before reusing it
  verbatim).
- Apply `WIN-BG-130`: Aldaris being in play (and its own 20-point Normal Victory threshold change)
  must not gate or suppress *other* factions' Special Victory checks — verify `WinQuery`'s existing
  `isAldarisInPlay`/threshold logic isn't accidentally read by the new Step 7 code.

**4. Add `VictoryKind.SPECIAL`** — the enum's own Javadoc already names this as the trigger
condition for adding it ("add it when the milestone that gives Special Victory real conditions
lands"). Update the Javadoc rather than just adding the constant.

**5. `docs/api-reference.md`** — `VictoryKind`'s wire values and `Event.GameEnded`/
`RedactedEvent.GameEnded`'s documented `kind` enum need the new `SPECIAL` value added, per
CLAUDE.md's standing "kept current in the same commit as the contract change" convention.

### Explicitly out of scope for this pass

- **`WIN-BW-045`** (Brood War Special Victory Leadership-card gate) — M12 scope, per the standing
  BG/BW convention; don't add any `Ruleset.broodWar()` gating now, same as M11's own Event-card
  pass added none.
- **`VAR-BG-*`/`VAR-BG-110`** (Team Play's shared Special Victory) — M13 scope.
- Nothing here should touch the Event-card system M11 is landing in parallel; the two are
  independent (Special Victory objectives are Faction Sheet text, not Event-card text), just
  co-located in this doc because both were found in the same audit pass.

### Tests

- `Decider.decide`/`RegroupingDecider` unit test per faction: a state engineered to satisfy that
  faction's objective, with a Stage III card on top of the Event deck, produces
  `Event.GameEnded(VictoryKind.SPECIAL, {that player})` at Step 7.
- Stage-gate test: the same satisfied-objective state, but with a Stage I/II card on top, does
  **not** end the game (`WIN-BG-060`).
- Simultaneous-achievement test: two players both satisfy their objectives in the same Step 7 —
  resolves via `WIN-BG-050`'s conquest-point tiebreak, then the `WIN-BG-030` chain if still tied.
- Aldaris non-interference test (`WIN-BG-130`): Aldaris in play, a *different* player satisfies
  their own objective — that player still wins; Aldaris's presence doesn't block it.
- `legalCommands`/property test: no command-shape change expected (Step 7 stays command-less, per
  `REGR-BG-130`'s existing automatic-cascade shape), so the existing property-test harness should
  cover this for free — confirm it does rather than assuming.
- Golden replay: extend or add one golden log that actually reaches a Special Victory ending,
  since none of today's golden replays can (`VictoryKind.SPECIAL` didn't exist to reach).
- Serialization round-trip for the new `SpecialVictoryObjective` catalog shape and the
  `VictoryKind.SPECIAL` enum value.

### Exit

Every base-game faction's printed Special Victory objective is real, tested catalog data and
logic; `RegroupingDecider` Step 7 can actually fire; `WIN-BG-040`/`050`/`060`/`130` go from
documented no-ops to enforced rules. Combined with Part A, this is what actually closes the gap
between "M11 says the base game is feature-complete" and it being true.

---

## As implemented

Both parts landed together, in one pass, as planned.

**Part A.** `BuildDecider.decideBuildUnit` now checks `PlanetDef.unitLimitPerArea` after resolving
the tech-required-unit destroy-cost (not before, as the sketch snippet had it) — the open question
was resolved in the permissive direction: occupancy is read net of this same command's own
`destroys`, so destroying a unit and building its replacement in the same area at exactly the cap
is legal. `ConstructionQuery.unitCountInArea` needed no change; only the new call site. Four new
`DeciderTest` cases cover at-limit refusal, one-under-limit success, the net-of-destroy-cost
regression, and one new `EngineTest` `legalCommands` case confirming a full area is never offered.

**Part B.** `engine.catalog.SpecialVictoryObjective` is a 4-variant sealed interface (not 6 — Raynor/
Kerrigan share `AreasControlledAtLeast`'s shape, differing only by `AreaKind`), attached to
`Catalog.specialVictoryObjectives` (new 22nd component, `Map<Faction, SpecialVictoryObjective>`,
no entry for `ALDARIS`). `WinQuery.meetsSpecialVictoryObjective` dispatches to one `meets*` method
per variant; `WinQuery.resolveSpecialVictoryWinners` extracts `resolveNormalVictoryWinners`'s own
tiebreak chain into a shared `applyTiebreakChain` starting from an arbitrary candidate set (proven
not to read either victory kind's own threshold, so reuse is safe). `RegroupingDecider`'s Step 7
replaces the old no-op comment with a real `checkSpecialVictory`, gated first by
`WinQuery.isTopEventCardStageIII` (cheap short-circuit, and confirms every pre-existing Regrouping
fixture's own event-deck top card is Stage I/II by construction, so this change was safe against
the whole existing suite by inspection before a single test ran). `VictoryKind.SPECIAL` added
(ordinal position matches `WIN-BG-010`'s own printed listing order); `Decider.victoryRuleId` and
`GameStateFixtures.twoPlayerGameOver(VictoryKind)` needed no new fixture, just the new argument.

Two real bugs surfaced by the `CatalogExporterTest` golden-file diff, both fixed in
`CatalogExporter` itself (schema version 25 → 26):
1. `AreasControlledAtLeast`'s own `AreaKind kind` field name collided with the exporter's
   sealed-interface `"kind"` tag key, silently overwriting it — renamed to `areaKind`.
2. `isIdLike`'s "id unwrap rule" was, until now, never exercised by a sealed variant with exactly
   one primitive/`String` component (`BasesOnDistinctPlanetsAtLeast`/
   `FullyControlsDistinctPlanetsAtLeast`, both a bare `int`) — it unwrapped them to a bare scalar,
   losing their own `"kind"` tag the same way. Fixed generically: the id-unwrap rule now checks
   `sealedKindOf(type) == null` first, so it only ever fires for a genuine non-sealed id wrapper
   (`CardId`, `PlanetDefId`), never a sealed data variant. Zero behavior change for every existing
   catalog shape (none had previously triggered this combination).

Test coverage: `WinQueryTest` gained one `meetsSpecialVictoryObjective` case per faction (all 5)
plus the Aldaris/eliminated-player false cases and a `resolveSpecialVictoryWinners` tiebreak case;
`RegroupingDeciderStepsFiveThroughSevenTest` gained the Stage III gate (satisfied-but-wrong-stage
vs. satisfied-during-stage-III), the `WIN-BG-050` simultaneous-qualifier tiebreak, and the
`WIN-BG-130` Aldaris-non-interference integration test, each through the real `Decider.decide`
cascade seam; `SpecialVictoryObjectiveTest` gave every variant a serialization round-trip
(mirroring `AbilityTest`'s own per-variant treatment) and `GameStateSerializationTest` gained one
for `VictoryKind.SPECIAL`. `RuleCoverageReportTest`'s `IMPLEMENTED_RULES` set gained `WIN-BG-050`/
`WIN-BG-130` — both now genuinely cited from real logic (the shared tiebreak chain; the structural
absence of an Aldaris catalog entry) and exercised by the tests above, not a documented no-op.

Deliberately skipped: a full Setup-through-Regrouping `Engine`-facade golden replay reaching a
Special Victory ending. The `RegroupingDeciderStepsFiveThroughSevenTest` integration tests already
exercise the identical production seam (`Decider.decide` → the real cascade → `Event.GameEnded`)
against real catalog data via `Command.PassBuildStep`; a full multi-round golden replay would prove
the same fact at many times the fixture cost for no additional coverage of the code this plan
touched.

No changes were needed to `docs/rules.md`, `docs/architecture.md`, or the `RuleId` enum — every
rule ID this plan closes already existed, tagged as a documented gap.
