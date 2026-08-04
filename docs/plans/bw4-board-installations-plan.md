# BW4 — The Brood War board: unit-limit areas & installations

Working plan for `docs/brood-war-plan.md`'s BW4 (§6). This doc tracks the sub-milestone
breakdown chosen to make the milestone tractable in solo mode, mirroring how BW3/M6/M11 split
into numbered sub-milestones. Each sub-milestone lands as its own commit, with `./gradlew
verify` green at every commit.

## Scope recap (see brood-war-plan.md for full rule text)

- `UNIT-BW-015`: ground-only/flying-only areas (`AreaRestriction.GROUND_ONLY`/`FLYING_ONLY`,
  already printed catalog data since BW1) enforced at every entry point a unit can reach an
  area through — movement (`MoveUnit`), transport (`TransportUnit`), construction (`BuildUnit`
  and every other unit-minting command), starting-force placement (`PlaceStartingForces`),
  retreat/withdrawal destinations, Event-card unit gifts (`grantUnits`), and Recall
  (`UseRecall`). Hero placement is BW10's own consumer of this same check, not authored here.
- `UNIT-BW-017`: bases and installations barred from a flying-restricted area, including
  Terran Liftoff's destination (`LiftBase`).
- `INST-BW-010`…`050`: the new `Installation` state entity (mirrors `Base`'s own thin
  id+location shape), the one-base-**or**-one-installation-per-area cap, `INST-BW-030`'s
  installation-only-area control semantics, destruction alongside bases at Regrouping Step 1
  (`REGR-BW-025`), and the Infested Command Center's base-less Infested Terran construction
  (`INST-BW-050`).
- **F8's audit:** every "controls an area" / "enemy present" query re-derived with
  installations in the picture — `ConstructionQuery.isEnemyArea`/`hasEnemyUnitInArea`,
  `RegroupingQuery` (conquest points, Resource-card gain/loss, `REGR-BG-020` unguarded-base
  destruction), `WinQuery.isEliminated`, `MobilizeDecider.decideDestination` — each gets an
  explicit, individually-justified decision, cross-checked against D11's own off-board-unit
  table (`docs/brood-war-plan.md` §3 D11) so the two "is this thing on the board?" audits agree.
  In particular `WIN-BG-090` elimination counts *bases and units* — an installation-only player
  is **not** thereby saved from elimination, the mirror image of D11's "off-board figures do
  count" answer.
- **Stage I cards: The Overmind, Warp Gate** — both place an installation on resolution; the
  Warp Gate's end-of-Regrouping relocation is F6's third caller of the Move-Units-outside-an-
  `ExecutionFrame` extraction BW3.11 (Covert Operations) already needed once and BW6 (Defend
  order) will need again — worth confirming the extracted shape holds up under a third real
  caller here, not deferring it to BW6.

**Rules:** `UNIT-BW-015`/`017`, `INST-BW-010`…`050`, `REGR-BW-025`.

**Exit** (from `docs/brood-war-plan.md`): a battle, a Regrouping cascade, and a conquest-point
tally all behave correctly on a board holding installations and restricted areas;
`WIN-BG-090` elimination is explicitly tested against an installation-only player *and* against
a player holding only off-board units (D11).

## What already exists (BW1), not re-derived here

- `AreaDef(int unitLimit, AreaRestriction restriction, boolean strategic, int conquestPoints)`
  and `AreaRestriction` (`ANY`/`GROUND_ONLY`/`FLYING_ONLY`) — printed catalog data, already on
  every `PlanetDef.areas()` entry (`GalaxyFixtures`). BW4 adds the *enforcement*, not the data.
- `InstallationDefId`/`InstallationDef(id, race, printedName, componentCount)` — one real entry,
  the Infested Command Center. `Catalog.installations()`. No state entity yet; that's this
  milestone's own job (A12: "BW4 builds only the installation *entity*" — the Cerebrate/
  Overmind/Warp Gate rules texts already arrived with the BW1 data and are authored onto their
  own Leadership cards, not re-authored here).
- `UnitType.GROUND`/`FLYING` (`GVF-BG-010`) on every `UnitDef` — the match `UNIT-BW-015` reads
  against already exists; no catalog change needed for that part.

## Sub-milestones (commit boundaries)

1. **BW4.1 — `Installation` state entity + placement.**
   `engine.state.Installation(InstallationId id, PlanetId planet, int areaIndex)`, mirroring
   `Base`'s own shape exactly, and `InstallationId(PlayerId owner, int index)` mirroring
   `BaseId`. `GameState.installations: PMap<InstallationId, Installation>`. New
   `ComponentLimitQuery` entry for `installationsInPlay` (`UNIT-BG-050`, reusing the existing
   per-owner-per-type counting convention BW1's component-limit gap-fix established). No
   producer yet — this step is the data shape plus its serialization round-trip test, proven
   with a hand-built fixture the way BW3.1's `UnitLocation` step was. `INST-BW-010`'s
   one-base-or-one-installation-per-area cap becomes a real `OrderPlacementQuery`/
   `ConstructionQuery` check here (a peer to the existing base-presence check), since both The
   Overmind/Warp Gate (BW4.4) and the Infested Command Center's own future entry point
   (`INST-BW-050`, its Technology card doesn't ship until BW9) will need it enforced correctly
   from the start rather than retrofitted.

2. **BW4.2 — Ground/flying area restriction (`UNIT-BW-015`/`017`).**
   A single shared `engine.query.AreaRestrictionQuery.permits(AreaDef, UnitType | "base" |
   "installation")`-shaped check (exact name TBD at implementation time — mirrors
   `ComponentLimitQuery`'s "one query, many call sites" house style), then threaded through
   every entry point named in the scope recap above: `MobilizeDecider.decideDestination` (the
   natural first call site — it already centralizes `MoveUnit`/`TransportUnit`/`UseRecall`'s
   shared destination check per the `MOD-BG-070` gap-fix), `BuildDecider`'s unit-construction
   branches, `SetupDecider.decidePlaceStartingForces`, retreat/withdrawal destination
   resolution in `BattleDecider`, and `EventCardDecider.grantUnits`. `UNIT-BW-017` (bases/
   installations barred from a flying area) gets its own narrower check reused at
   `BuildDecider.decideBuildBase`, `MobilizeDecider.decideLiftBase`'s destination, and BW4.1's
   own installation placement. A base-game board has no `GROUND_ONLY`/`FLYING_ONLY` area at
   all, so every one of these checks is a no-op under `Ruleset.BASE_GAME` by construction — no
   `Ruleset` branch needed anywhere in this step, the same "structurally unreachable" pattern
   D12's reaction-window roster and `MOB-BG-060`'s Defend-order exception both already rely on.

3. **BW4.3 — F8's control-semantics audit.**
   `INST-BW-030` (installation-only area is controlled by its owner) threaded through
   `ConstructionQuery.isEnemyArea`/`hasEnemyUnitInArea` (an installation counts as a
   controlling presence alongside a base, the same way `isEnemyArea` already treats a base
   without a unit), `RegroupingQuery` (conquest-point tally, Resource-card gain/loss must read
   an installation-controlled area as controlled), `REGR-BW-025` (installations destroyed at
   Regrouping Step 1 alongside bases whenever an enemy unit shares the area — same trigger
   `REGR-BG-020`/`030` already uses, extended to installations rather than duplicated), and
   `WinQuery.isEliminated` (`WIN-BG-090` counts bases *and* units — an installation without a
   base does **not** by itself save a player from elimination if he holds no base and no unit
   anywhere; write this down explicitly since it is the one place F8 and D11 give mirror-image
   answers and it would be easy to accidentally reuse D11's off-board-unit "yes, still counts"
   answer here by analogy). Each call site gets one line recording the decision and its rule
   citation, the same audit-table discipline D11 used in `docs/brood-war-plan.md` §3.

4. **BW4.4 — The Overmind, Warp Gate.**
   The two Stage I Leadership cards withheld since BW3 (`LeadershipCardDef.effect` currently
   absent for both — BW3's scope recap named them explicitly deferred). Both place an
   installation on resolution, wired onto BW4.1's new entity. Warp Gate's end-of-Regrouping
   relocation is F6's third real caller of the Move-Units extraction; if BW3.11's Covert
   Operations plumbing doesn't already generalize cleanly to a third caller, fix the shared
   helper here rather than special-casing Warp Gate — BW6's Defend order is the fourth
   consumer waiting behind this one and shouldn't inherit a two-caller-only abstraction.

5. **BW4.5 — Verify, review, close-out.**
   Full layered suite per touched rule ID (`Decider.decide` unit tests for each new/changed
   branch, `legalCommands` property tests, golden replay tests, `Applier.apply` fold tests),
   serialization round-trip for `Installation`/`InstallationId`, a golden replay proving a
   battle + Regrouping cascade + conquest-point tally on a board holding both an installation
   and a restricted area (the milestone's own stated exit criterion), and the two elimination
   tests D11/F8 both call for (installation-only player; off-board-only player). Clean
   `./gradlew verify`, self-review against the standing conventions (rule-ID citations, BG/BW
   gating, purity, dependency direction), `docs/api-reference.md` update for the new
   `Installation` state shape and any `Command`/`Event`/`Rejection` additions, plan-doc
   "As implemented" note, `CLAUDE.md` status bullet, final report.

## Design notes carried from research (not repeated in brood-war-plan.md)

- `Installation` deliberately mirrors `Base`'s shape field-for-field (`id`, `planet`,
  `areaIndex`, owner resolved via `id`) rather than introducing any new modeling idiom —
  `INST-BW-020`'s "destroyed the same way as a base, but doesn't function as one" is expressed
  entirely in which queries read it (resource yield: no; area-control/destruction-trigger/
  component-limit: yes), not in its stored shape.
  `InstallationId(PlayerId owner, int index)` mirrors `BaseId` for the same reason.
- Only one installation entry point exists inside this milestone's own scope (The Overmind/
  Warp Gate, BW4.4); the Infested Command Center (`INST-BW-050`) is real catalog data already
  but its own Technology card doesn't get authored until BW9, and the Cerebrate is a Stage II
  card (BW10). BW4.1's placement/cap logic should be written to serve all three without
  modification, but no more content than The Overmind/Warp Gate ships here.
- `WIN-BG-090` vs. `INST-BW-030`: resist the temptation to treat "controls an area" and "counts
  toward elimination" as the same predicate reused twice — F8 and D11 already establish they
  diverge (off-board units: count toward elimination, don't control an area; installations:
  control an area, don't independently save from elimination past `WIN-BG-090`'s own bases-and-
  units count). Keep the two queries textually separate even where their current answers could
  be collapsed, so a future rule change to one doesn't silently change the other.

## As implemented

BW4.1–BW4.3 landed as scoped above, with one shape deviation from this doc's own design notes:
`InstallationId` ended up `(PlayerId owner, InstallationDefId type, int index)`, mirroring `UnitId`
rather than `BaseId` (the doc above says `(PlayerId owner, int index)`) — `INST-BW-040` names four
distinct installation types, and a single player can hold more than one type at once (e.g. a Zerg
player's Infested Command Center alongside an Overmind), so `type` has to be tracked per token the
same way it is for units. `ComponentLimitQuery.installationsInPlay`/`installationComponentLimit`,
`ConstructionQuery.hasBaseOrInstallationInArea`, and the whole F8 audit
(`isEnemyArea`/`otherControllerInArea`/`hasFriendlyPresenceInArea`/`isEmptyArea`/`isEliminated`)
all landed exactly as scoped.

**BW4.4** authored The Overmind and Warp Gate, closing the milestone's last content gap. Two new
`InstallationDefId` catalog entries (`OVERMIND_TOKEN`/`WARP_GATE_TOKEN`, `componentCount` 1 each,
one-per-card by construction — `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 38→39) and two new
`LeadershipCardEffect` variants:

- `PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay(InstallationDefId)` (The
  Overmind). The "place your token after starting units" half needed a genuinely new Setup
  mechanism, not present in either design note above: a `Frame.SetupFrame.pendingInstallationDecision`
  (`Frame.PendingInstallationDecision(player, installation)`) mirroring `pendingBaseDecision`'s own
  "opens after a placement, blocks the next player's turn until resolved" shape, opened by
  `Event.InstallationDecisionPending` the instant `Command.PlaceStartingForces` resolves for a
  holder (`LeadershipChoiceQuery.installationToPlaceAfterStartingForces`), and closed by the new
  `Command.PlaceInstallation(player, planet, areaIndex)`/`Event.InstallationPlaced` — mandatory, no
  decline branch, since neither card's own text carries a "may." `SetupQuery
  .currentStartingForcesPlacer` and `SetupDecider.resolveStartingForcesStep` both gained the same
  explicit pending-decision guard `maybeAdvancePastRound` already used for `pendingBaseDecision`.
  The conquest-point half is *not* granted at Step 5 (`GAIN_CONQUEST_POINTS`) alongside the ordinary
  area tally, a genuine design decision this doc's own scope recap left open: "at the start of each
  Regrouping Phase" is read literally, before Step 1's own destruction cascade can run, mirroring
  Storage Facilities' own precedent of snapshotting state at `Event.RegroupingPhaseBegan`'s own
  construction (before Step 4 retrieves workers) rather than at the moment its own step opens. A new
  `LeadershipChoiceQuery.overmindConquestPointGrantHolder` finds the one seated player, if any, whose
  installation is still on the board right then; `Decider.closeOrderTail`/`resolveObstruction` (the
  two call sites that construct `Event.RegroupingPhaseBegan`) fold in a sibling
  `Event.ConquestPointsGained(holder, 1)` alongside it. No new `RuleId` — Overmind's own printed text
  isn't itself an assigned rule ID beyond the generic `INST-BW-*` family.
- `PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd(InstallationDefId)` (Warp
  Gate). Same post-starting-forces placement mechanism as The Overmind's own. The end-of-Regrouping
  relocation turned out **not** to be F6's predicted third caller of BW3.11's off-board
  Move-Units-from-a-Leadership-card extraction (`Command.MoveUnitsFromLeadershipCard`/
  `UseConclaveFleetReaction`) — Warp Gate never mints a unit onto or holds one on its own card at
  all (D11 doesn't apply here); "move any units from this area" is an ordinary on-board area-to-area
  relocation of whatever already-placed units happen to share the installation's own area. The one
  piece of BW3.11 machinery it genuinely does reuse is `LeadershipDecider.areaUnitLimitRejection`
  (already shared by both Covert Operations/Conclave Fleet call sites, now a third). A new
  `Frame.RegroupingFrame.pendingWarpGateRelocationChoices` roster (a sixth `PSet<PlayerId>` field,
  mirroring `pendingUndepleteChoices` field-for-field) opens via `Event.WarpGateRelocationChoiceOpened`
  alongside `Event.UndepleteChoiceOpened` the instant Step 9 opens (`LeadershipChoiceQuery
  .pendingWarpGateRelocationChoiceRoster` — the holder, only if his installation is still on the
  board with at least one unit sharing its area), resolved by `Command.UseWarpGateRelocation(player,
  units, planet, areaIndex)`/`Event.UnitsRelocatedByWarpGate` or `Command
  .DeclineWarpGateRelocation`/`Event.WarpGateRelocationDeclined` — two commands rather than reusing
  `UndepleteResourceCards`'s own empty-collection decline convention, since a genuine relocation
  always needs a real destination pair that an empty-collection shape can't cleanly represent as
  "n/a." `UNIT-BW-015`'s ground/flying restriction is enforced at the destination the same as every
  other unit-movement entry point. No dedicated rule ID exists for Warp Gate's own printed text
  either; every new `Rejection`/`Event` here cites `RuleId.REGR_BG_190`, the same "no dedicated ID"
  reuse Riches Of Aiur's own end-of-Regrouping undeplete choice already established for an
  identically-timed mechanism.

Every one of the 18 Stage I Leadership cards is now authored except The Sons Of Korhal (BW5).

**BW4.5** closed the milestone: `LegalCommandGenerator` gained enumerators for all three new
commands (`legalPlaceInstallations` tries every area of every placed planet, since "any friendly
area" isn't scoped to one planet the way a base decision is; `legalUseWarpGateRelocation`/
`legalDeclineWarpGateRelocation`), a dedicated `LeadershipDeciderInstallationTest` covers the full
layered set (placement legality and its five rejections, the Setup-cascade block, the conquest-point
query and its end-to-end `RegroupingPhaseBegan` wiring, the relocation roster query, and
use/decline plus their rejections), two new `GameStateSerializationTest` round-trips
(`pendingInstallationDecision`, `pendingWarpGateRelocationChoices`), and pre-existing tests/fixtures
updated for the now-smaller "deferred" roster (`LeadershipCardCatalogTest`,
`LeadershipDeciderTest.refusedWhenCardIsDeferredToALaterMilestone` retargeted from The Overmind to
The Sons Of Korhal, `BroodWarComponentDataTest`, the catalog golden file, and the wire manifest).
`docs/api-reference.md` updated throughout (§3.10/§4/§5.1/§5.5/§5.6/§5.8/§5.10/§7/§8.1/§8.2/§8.3/
§8.6/§9.1/§9.2/§9.4) — the doc had not been touched since before BW3, so this pass also closed two
small pre-existing drifts found along the way (`Event.RegroupingPhaseBegan`'s own row was missing
Storage Facilities' `pendingResourceTokenChoices` field entirely, and the JSON export example still
quoted schema version 37). Clean `./gradlew verify` (265/265 BG+BW rule IDs implemented-and-tested,
unchanged from before BW4.4 — no new `RuleId` was needed).
