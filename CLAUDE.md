# CLAUDE.md

Guidance for AI agents working in this repository. Read this first, then the three design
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
- **`docs/implementation-plan.md`** — *what to build first, in what order, and why*: milestones
  M0–M13, walking-skeleton-first. **This is the roadmap — consult it to know what milestone
  we're in and what's in/out of scope for the current work.**

When a design question comes up, the answer is very likely already in one of these three. Cite
the relevant section (e.g. "`docs/architecture.md §5`") rather than inventing a new approach.

A fourth doc, **`docs/api-reference.md`**, is the field-by-field client/UI contract *derived*
from these three plus the actual `Command`/`Event`/`Rejection`/`PlayerView`/`Catalog` shapes —
it isn't source-of-truth design, so it's not required reading before writing code, but it must
be kept current whenever code changes the contract it documents. See the "`docs/api-reference.md`
is kept current..." convention below.

## Current status

**Keep this section skimmable — one bullet per milestone, not per detail.** This list is read by
every future agent as standing context, so it must stay cheap to read. The full rule-by-rule
history, every correction/gap, and the design rationale for a milestone belongs in that
milestone's own `docs/plans/m<n>-*.md` file, not here — write it there directly rather than
drafting it here and condensing later (see "Closing out a milestone" below). A bullet for a
finished milestone (or milestone group, like `M4.1–M4.7`) should be 3–6 lines: what it covers, the
handful of type/command names worth knowing without opening the code, and a pointer to the plan
doc for everything else. If a standalone fix happened between milestones, fold it into that
milestone's own bullet (or the next one's) in one sentence — its full account goes in the plan
doc's own "Standalone fixes" section, not inline here.

**M0–M5 done. M6.1–M6.10 done. M7.1–M7.3 done. M8.1–M8.7 done (M8 complete). M9.1–M9.8 done (M9
complete). M10.1–M10.5 done (M10 complete).**

- **M0** — project scaffolding, package skeleton, `RuleId` registry + coverage tooling.
- **M1** — full `GameState` data model (flat, ID-keyed records), the `engine.catalog` stub +
  `CatalogExporter`, and the `GameStateBuilder` test fixture. See `docs/architecture.md §4`/`§10`.
- **M2** — `Engine` facade, the `Decider.decide`/`Applier.apply` split, and the flow stack proven
  end-to-end on a trivial `Pass` order. See `docs/architecture.md §3.1`/`§5`.
- **M3** — Planning Phase (`PLAN-BG-*`) and the view projector's first real redaction. Also added
  `PLAN-BG-015` (order-token cap), baked `type`/`special` into `OrderId`, and replaced
  `Order.stackIndex` with `orderStacks` list order — all reflected directly in `docs/architecture.md
  §4`/`§6`, not just here.
- **M4.1–M4.7** — the full Execution Phase: order reveal/execute, the voluntary Event-card option,
  `Frame.BuildFrame` and real construction/purchase content (`BuildWorkers`/`BuildTransport`/
  `BuildUnit`/`BuildBase`/`PurchaseBuildingOrModule`), voluntary destruction
  (`DestroyUnit`/`DestroyBase`/`DestroyTransport`), and obstruction restored as a command-less,
  engine-driven cascade (`Decider.resolveObstruction`). Full rule-by-rule history, every
  correction, and the design rationale: `docs/plans/m4-build-order-plan.md`.
- **M5.1–M5.7** — the full Regrouping Phase and the win-condition family: catalog data + the
  `Flow.firstPlayer` fix; `Frame.RegroupingFrame`/`Frame.GameOverFrame`; the automatic
  destroy/lose/gain/retrieve cascade (Steps 1–4); conquest points, Normal Victory, and Special
  Victory's documented no-op (Steps 5–7); Play Event Cards and End-game Victory (Step 8);
  hand-limit discard, first-player pass, and the next round's Planning Phase (Steps 9–10) — the
  sub-milestone where a full base-game, no-combat round first ran end to end; and continuous
  Elimination/Elimination Victory. A standalone fix corrected `Faction`/`Race` terminology
  (`Catalog.leaders()` had conflated the two since M1).
  Full history: `docs/plans/m5-regrouping-plan.md`.
- **M6.1–M6.10** — Setup and the galaxy, start to finish: catalog & state schema
  (`Player.faction`, real galaxy data); `Frame.SetupFrame` and the `GameState.newGame` bootstrap
  factory; first-player determination, faction choice, and Event-deck assembly; the planet-token
  draw; the two-round planet+base placement with forced navigation routes and automatic
  Resource-card claiming; `Command.PlaceZAxisRoute`'s open-slot legality (`GAL-BG-090`–`120`), via a
  new `Frame.SetupFrame.pendingZAxisRoutePlacement` — the one Setup turn cursor that's genuinely
  stored rather than derived, since `GAL-BG-120`'s forced bounce leaves no state to derive "already
  attempted" from; and `Command.PlaceStartingForces` (`GAL-BG-140`/`150`/`160`) — one bundled
  command placing a player's whole starting-unit roster, transport, and worker grant together,
  the first real consumer anywhere in the engine of `PlanetDef.unitLimitPerArea`
  (`UNIT-BG-010`/`020`, via new `ConstructionQuery.unitCountInArea`); and the Technology/Combat
  deck split plus the starting hand draw (`SET-BG-090`/`100`, `Event.FactionDecksSplit`/
  `Event.StartingHandDrawn`), closing `SetupFrame` out into the game's first-ever
  `Frame.PlanningFrame` — the exact gap this milestone group's own exit criterion named, and the
  point a full game can now run from `GameState.newGame` through commands alone with no fixture
  anywhere in the path. Two standalone fixes corrected the planet connector-side model: printed
  per-side connectors (not a summed slot count) and BFS-derived (not stored) orientation. A third,
  companion fix landed alongside M6.8 itself: `PlayerView` had exposed every player's hand/deck
  fields verbatim to every viewer since M4.3 — harmless while those fields were always empty, but a
  real breach of per-player visibility the instant M6.8 gives them content, so `PlayerView`/`
  EventRedactor` now redact them (owner-only identity, opaque counts or nothing otherwise). M6.9
  closed the group out by reclaiming `UNIT-BG-040`/`080` in ongoing Build-order legality (not just
  Setup): `ConstructionQuery.unitTypeUnlocked` gates `BuildUnit` on a same-race `BuildingDef` the
  player has actually built (`BLG-BG-050`'s "higher level leaves the lower one buildable too"), and
  `unitBuildLimit` gives Zerg their real twice-distinct-building-types formula instead of the
  Terran/Protoss Supply-module one — replacing M4.5's always-allow/uniform stubs now that
  `Player.faction` (M6.1) is real. Needed three new level-one `BuildingDefId` catalog entries
  (`BuildingType.FIRST`'s pre-printed starting building) that turned out to be missing entirely.
  M6.10 closed the group out once the user's source material (`docs/data/*`) arrived: the real
  12-planet galaxy, all six factions' real Combat/Technology decks and the real 70-card Event
  deck, and real per-faction starting units/workers/transports — a pure data substitution against
  M6.1's schema, landed in three passes with no `decide`/`apply` logic changes beyond fixing one
  latent `EventCardKind`/`WIN-BG-070` bug the real data exposed. Full history:
  `docs/plans/m6-setup-galaxy-plan.md`.
- **M7.1–M7.3** — Mobilize's Move Units step, start to finish: `Command.ExecuteOrder` commits a
  Mobilize order to a new `Frame.MobilizeFrame` unconditionally (unlike Build's reachable-sub-step
  guard). `Command.MoveUnit`/`Command.PassMobilizeStep` (M7.1) let a player relocate his own units
  freely within one planet (`MOB-BG-010`/`020`/`030`, `CORE-BG-040`), enforcing the ordinary
  `UNIT-BG-010` area unit limit for the first time outside Setup. `Command.TransportUnit` (M7.2)
  adds the second way a unit joins Move Units — in from an adjacent planet across a friendly
  transport (`MOB-BG-040`/`070`/`080`), reusing `ConstructionQuery.routeConnectsToPlanet`/
  `hasOwnTransportOnRoute` verbatim from Build-order legality and sharing `MoveUnit`'s own
  destination-legality check via a new private `decideDestination`; z-axis parity and the
  never-leave-the-active-planet/never-a-combatant rules (`MOB-BG-050`/`100`/`110`/`120`,
  `CORE-BG-070`/`080`) hold by construction, with no new code, since no command field can ever name
  a destination other than the active planet. M7.3 closes the milestone out with enemy-area entry
  and the M8 seam: `decideDestination` now allows a destination that's an enemy area, subject to
  `MOB-BG-060`'s one-enemy-area-per-order cap (derived, not stored, via a new
  `ConstructionQuery.enemyEngagementArea`) and `MOB-BG-090`'s attacker unit-limit-plus-two allowance
  (a new controller-filtered `ConstructionQuery.ownUnitCountInAreaExcluding`, replacing M7.1's
  unfiltered version outright); closing Move Units into that state pushes a deliberately minimal
  `Frame.BattleFrame` (`Event.BattleStarted`) and immediately resolves it via a placeholder outcome
  — the attacker automatically wins, reusing `Event.UnitDestroyed`/`BaseDestroyed` verbatim for the
  defender's wipeout — then pops it again (`Event.BattleStubResolved`), all within
  `Command.PassMobilizeStep`'s own `decide` call; M8 is expected to delete this stub wholesale once
  real combat replaces it. New `MobilizeDecider`/`MobilizeApplier` pair mirrors
  `BuildDecider`/`BuildApplier`'s house style throughout. A large, purely mechanical test ripple
  followed M7.1: `OrderType.MOBILIZE` had stood in throughout the suite as a generic
  no-op-execution order type (obstruction/Regrouping-cascade fixtures, one `EngineTest` golden
  replay) since M4.2 — those now use `OrderType.RESEARCH` (still a no-op until M10) or thread the
  extra `PassMobilizeStep` Mobilize's real content now requires. A standalone fix added the Terran
  racial ability Liftoff (`MOB-BG-130`, a gap in the shipped M7 scope): `Command.LiftBase`/
  `Event.BaseMoved` relocate a player's own base within Move Units, gated on `Race.TERRAN` and a
  genuinely friendly destination (`ConstructionQuery.isFriendlyArea`, `CORE-BG-030`) rather than
  `MoveUnit`'s friendly-or-empty one. Full history: `docs/plans/m7-mobilize-plan.md`.
- **M8.1** — the catalog-only data/schema pass: `UnitDef` gained combat stats
  (`type`/`canTargetGround`/`canTargetFlying`/`supportValue`, the last an `Optional<Integer>`) for
  all 25 base-game units; `CardDef.CombatCard` split into `Standard`/`Reinforcement` and all 54
  combat-card designs were transcribed; `TechnologyOutcome.JoinsCombatDeck` split the same way
  into `JoinsCombatDeckAsStandard`/`AsReinforcement`. New `UnitType`/`UnitIconSet` types.
  `CatalogExporter` handles `Optional` and is at schema version 16. A follow-up pass closed the
  sub-milestone out: four new `engine.catalog` test classes (`UnitDefCombatStatsTest`,
  `UnitIconSetTest`, `CombatCardCatalogTest`, `TechnologyOutcomeCatalogTest`) cover data fidelity
  and serialization round-trips, and the ten new rule IDs (`GVF-BG-010`/`020`/`060`,
  `CBT-BG-080`/`110`/`120`/`130`, `BTL-BG-100`/`160`/`170`) are cited as real `RuleId.<CONST>`
  tokens in both main and test sources. `./gradlew verify` is clean (512 tests); rule coverage is
  142 implemented/tested (up from 132). Full detail: `docs/plans/m8-combat-core-plan.md`'s M8.1
  "As implemented" note.
- **M8.2** — `Frame.BattleFrame` reshaped into the real nine-step battle cursor, plus Steps 1–3:
  new `state.BattleStep`/`BattleSide`/`Skirmish` types; `Event.OrderTokenPlacedInBattle`/
  `BattleStepAdvanced`/`CombatCardsDrawn`/`BattleShortCircuited` replace the deleted M7.3 stub
  (`Event.BattleStarted`/`BattleStubResolved`) wholesale, via a new `BattleDecider`/`BattleApplier`
  pair (`MobilizeDecider.decidePassMobilizeStep` now delegates to `BattleDecider.battleInitEvents`
  instead of owning the battle-stub sequence itself). Step 3's Combat-card draw
  (`BTL-BG-040`/`BTL-BG-330`'s Protoss Shields) reuses `RCH-BG-080`'s reshuffle-on-exhaustion,
  consuming `Rng` only when a draw pile actually runs out mid-draw. Since M8.3–M8.6 haven't given
  Steps 4–9 real commands yet, every battle still closes via a temporary, explicitly-marked
  short-circuit reusing the same placeholder outcome the deleted stub used — `Event.
  BattleShortCircuited` is due for deletion at M8.6, same as its predecessor. `./gradlew verify`
  is clean (520 tests); rule coverage is 147 implemented/tested (up from 142). Full detail:
  `docs/plans/m8-combat-core-plan.md`'s M8.2 "As implemented" note.
- **M8.3** — Steps 4–5: skirmish formation and support assignment, the first battle steps genuinely
  left open across separate commands (`Frame.BattleFrame`'s own M8.2 Javadoc had already flagged this
  as the point it stops being "never left open"). Six new commands: `Command.PairSkirmish`/
  `UnpairSkirmish`/`ConfirmArrangement` (Step 4, attacker-only, freely revisable until confirmed
  maximal — `CBT-BG-050`) and `Command.AssignSupport`/`UnassignSupport`/`ConfirmSupport` (Step 5,
  attacker then defender via a new `Event.BattleSideAwaited`). New `engine.query.BattleQuery` and
  `Skirmish.supportingUnits: PSet<UnitId>`. Because a battle can no longer close within one `decide`
  call, `MobilizeDecider.decidePassMobilizeStep` stopped folding the order-return/turn-advance tail
  in when a battle begins — the order stays in progress until `BattleDecider.decideConfirmSupport`'s
  own tail closes it out, which is also where M8.2's temporary short-circuit now fires (moved forward
  from immediately after Step 3 to immediately after Step 5; still due for wholesale deletion at
  M8.6). A standalone fix landed alongside M8.3 itself, not deferred: `UNIT-BG-070`'s "except during a
  battle" clause — vacuously true through M8.2, since no `Frame.BattleFrame` was ever left open across
  commands until now — is enforced for the first time (`Rejection.CannotDestroyDuringBattle`).
  `./gradlew verify` is clean (559 tests); rule coverage is 155 implemented/tested (up from 147).
  Full detail: `docs/plans/m8-combat-core-plan.md`'s M8.3 "As implemented" note.
- **M8.4** — Step 6: face-down card placement (`BTL-BG-070`/`080`/`120`, `CBT-BG-120`/`130`). Five
  new commands: `Command.PlaceStandardCard`/`PlaceReinforcementCard` (from hand)/
  `PlaceCombatCardFromDeck` (`BTL-BG-080`)/`UnplaceCombatCard`/`ConfirmCardPlacement`, freely
  revisable per side until confirmed, attacker-fully-then-defender-fully. New `state.CombatCardSlot`
  and `Skirmish.attackerCards`/`defenderCards: CardPlacement` (a nested record splitting the
  mandatory standard card from the optional reinforcement, since a reinforcement's blank printed
  values must stay structurally unrepresentable — Decision 4). `BTL-BG-120`'s singleton-
  reinforcement redraw is an engine-driven cascade folded into one `Event.CombatCardPlacedFromDeck`,
  mirroring `Event.CombatCardsDrawn`'s own draw-plus-reshuffle shape. The temporary short-circuit
  (still due for wholesale deletion at M8.6) moved forward once more, from immediately after Step 5
  to immediately after Step 6's defender confirmation; `decideConfirmSupport`'s own defender-confirm
  tail no longer closes the battle, only hands `awaiting` to the attacker. `PlayerView` and
  `EventRedactor` both gained the milestone's first genuinely hidden battle fact: a placed card's
  identity is visible only to its own owner until `BTL-BG-150` reveals it (M8.5). `./gradlew verify`
  is clean (595 tests); rule coverage is 158 implemented/tested (up from 155). Full detail:
  `docs/plans/m8-combat-core-plan.md`'s M8.4 "As implemented" note.
- **M8.5** — Step 7: skirmish resolution, values, and targeting (`BTL-BG-090`/`100`/`110`/`130`/
  `150`–`200`/`230`, `GVF-BG-030`/`040`/`050`/`060`) — the densest sub-milestone. New
  `engine.rules.CombatValueRules`, the package's first real occupant beyond the `RuleId` registry:
  a pure calculator (not an effect-system hook — Decision 8, deferred to M9) for major/minor value
  selection, `GVF-BG-060`'s gated support total, reinforcement eligibility, and the three
  `GVF-BG-030`/`040`/`050` targeting branches. `Command.ResolveSkirmish`/`ChooseSkirmishTarget`
  (`Event.SkirmishCardsRevealed`/`SkirmishTargetChoiceAwaited`/`SkirmishResolved`) resolve skirmishes
  one at a time, attacker's choice; `GVF-BG-040`'s "destroy a supporting unit instead" is a genuine
  cross-command target choice, tracked via a new `Frame.BattleFrame.pendingResolution` cursor —
  everything else ("is this skirmish already resolved") is derived from the skirmish's own emptied
  `Skirmish.CardPlacement` rather than a second stored flag. `decideConfirmCardPlacement` no longer
  short-circuits the battle at all; the M8.2-vintage placeholder outcome moved forward a final time,
  into a new `finalizeSkirmish`, firing only once every skirmish is genuinely resolved — still due
  for wholesale deletion at M8.6. A new `engine.rules.CombatValueRulesTest` opens a layered-test
  tier this package didn't have before. `./gradlew verify` is clean (620 tests); rule coverage is
  169 implemented/tested (up from 158). Full detail: `docs/plans/m8-combat-core-plan.md`'s M8.5
  "As implemented" note.
- **M8.6** — Steps 8–9: outcomes, retreats, and closing the battle (`BTL-BG-250`–`BTL-BG-320`,
  `BTL-BG-340`), deleting M8.2's placeholder short-circuit (`Event.BattleShortCircuited`) wholesale.
  New `state.BattleOutcome` (`ATTACKER_WINS`/`DEFENDER_WINS_BY_SURVIVAL`/`MUTUAL_DESTRUCTION`/
  `BOTH_SURVIVE`); `Event.BattleOutcomeDetermined`/`RetreatPending`/`BattleConcluded` replace the
  deleted event; `Frame.BattleFrame.pendingRetreat` is the milestone's own genuine stored cursor
  (mirrors M8.5's `pendingResolution`). `Command.Retreat` moves a player's own units to a friendly-
  or-empty area, same-planet or across a transport, reusing `Command.TransportUnit`'s own route
  legality; units beyond the destination's remaining capacity are destroyed instead (`BTL-BG-310`).
  A Zerg participant's Healing draw (`BTL-BG-340`) now fires unconditionally at battle close. A real
  correctness finding: the deleted stub had incorrectly destroyed the defender's base as part of
  every battle — real combat never touches bases at all (`REGR-BG-020` does that later, at
  Regrouping Step 1), so M8.6 correctly leaves both sides' bases standing. `./gradlew verify` is
  clean (634 tests); rule coverage is 178 implemented/tested (up from 169). Full detail:
  `docs/plans/m8-combat-core-plan.md`'s M8.6 "As implemented" note.
- **M8.7** — closes M8 out: integration only, no new commands/events. Two new `EngineTest` golden
  replays through the real facade — a full round (Planning/Execution/Regrouping) carrying a real
  resolved battle through `BTL-BG-290`'s mandatory full retreat into the next Planning Phase, and a
  multi-battle round proving `BTL-BG-020`/`320`'s order-token placement/removal across two
  independent `Frame.BattleFrame` lifecycles with two different attackers — plus a `legalCommands`
  test closing the last steps (7's `GVF-BG-040` target choice, 9's retreat) no earlier
  sub-milestone's facade-level tests had reached. Four rule IDs that were already true by
  construction but never actually cited got their `RuleId.<CONST>` citations: `CBT-BG-010`/`020`/
  `030` (a battle's own attacker/defender trigger, its skirmish-based definition, and its
  end-of-battle outcome classification) and `BTL-BG-140` (the reveal/compare/destroy three-sub-step
  shape). The `docs/architecture.md`/`docs/implementation-plan.md` doc corrections Decision 7/8
  called for had already landed during M8's own planning pass, ahead of M8.2, so M8.7 found nothing
  left to correct there. `./gradlew verify` is clean (641 tests); rule coverage is 182
  implemented/tested (up from 178) — every M8-scoped rule ID now has both an implementation and a
  test citation, with only the four M9-deferred ones (`BTL-BG-030`/`210`/`220`/`240`, all
  ability-text-dependent) still open. Full detail: `docs/plans/m8-combat-core-plan.md`'s M8.7 "As
  implemented" note. A standalone fix after M8.7 generalized `Decider`'s cascade seam (the fixed
  4-stage pipeline, plus `BattleDecider`'s own four leaf-owned battle-conclusion call sites) into
  one `runAutoTransitions`/`fireAutoTransition` fixed-point loop — `docs/architecture.md §3.1`'s
  predicted `react(state)` seam, finally built; see that plan doc's own "Standalone fixes" section.
- **M9.1** — the effect/hook system is born: `engine.effect` (`HookPoint`, a 12-value enum naming
  every hook point `docs/plans/m9-combat-cards-keywords-plan.md`'s card-derived catalogue names;
  `HookRegistry`, the exhaustive `switch` that classifies which point each `Ability` variant fires
  at, since `Ability` is plain data with no code escape hatch and no dependency on `effect`;
  `ValuePipeline`, `BTL-BG-160` sub-step (b) reshaped into Decision 6's four ordered stages —
  capability modification, support modification, additive bonuses, absolute overrides) and
  `engine.catalog.Ability` (new sealed hierarchy, one variant so far: `Gain`, `KEY-BG-110`'s
  unconditional case). Zero behavior change: `CombatValueRules.finalValues` is untouched;
  `BattleDecider.sideResult` now calls `ValuePipeline.compute` with an always-empty ability list
  (no `CardDef` carries real `Ability` data until M9.2), so `CombatValueRulesTest`/
  `BattleDeciderTest` and every M8 golden replay pass byte-for-byte unmodified — the milestone's own
  acceptance criterion. `KEY-BG-010` (an ability's effect lasts only to end of skirmish) is encoded
  structurally — no field in `ValuePipeline`/`HookRegistry` can carry state across calls — and
  proven by a direct test rather than left as an incidental property. `./gradlew verify` is clean
  (652 tests); rule coverage is 184 implemented/tested (up from 182). Full detail:
  `docs/plans/m9-combat-cards-keywords-plan.md`'s M9.1 "As implemented" note.
- **M9.2** — `BTL-BG-160` terms (2)/(3), the bulk of the card set: `KEY-BG-110` **Gain** and
  `KEY-BG-070` **vs.** both flow through one `Ability.Gain(attackBonus, healthBonus, conditions)`,
  gated by a new small sealed `engine.catalog.GainCondition` (`OwnFrontLineIs`,
  `OpposingFrontLineType`, `OwnSupportingUnitPresent`, `OwnBaseInBattleArea`) that ANDs together
  rather than one `Ability` variant per printed condition-combination. `CardDef.CombatCard.Standard`/
  `Reinforcement` and `TechnologyOutcome.JoinsCombatDeckAsStandard`/`AsReinforcement` each gained a
  real `abilities: PVector<Ability>` field (legacy constructors keep every M8.1-vintage call site
  compiling). `ValuePipeline.compute` now takes the standard and reinforcement card's ability lists
  separately, applying `RuleId.BTL_BG_180`'s icon-match gate to the former (computed early, ahead of
  the still-identity stages 1/2) while the latter carries no further gate — `BattleDecider.sideResult`
  only ever supplies it once `CombatValueRules.reinforcementEligible` already holds. Real ability data
  now covers the large majority of the 54 Combat-card designs plus the base-relative Technology cards
  (Bunker/Shield Battery/Sunken Colony, via a new `ConstructionQuery.hasFriendlyBaseInArea`); cards
  whose whole printed text is out of scope (Cancel, Splash, Cloaking/Detector, capability-stripping,
  start-of-battle/play-area, end-of-Destroy-Units-step) keep an empty `abilities` list for M9.3–M9.7 to
  fill in, and a few technology cards got only their `Gain` portion authored, leaving a keyword
  alongside it for a later sub-milestone — a card's `abilities` list accumulates across sub-milestones
  by design. A genuine finding was left open rather than guessed at: Terran Combat 17/18's "move a
  worker to your Unavailable Pool" clause names a state shape no rule ID describes yet. A standalone
  fix repointed an M8.6 `EngineTest` golden replay at a different real Battlecruiser card after M9.2's
  own authoring gave its original card a combat-relevant ability. `./gradlew verify` is clean (667
  tests, up from 652); rule coverage is 185 implemented/tested (up from 184). Full detail:
  `docs/plans/m9-combat-cards-keywords-plan.md`'s M9.2 "As implemented" note.
- **M9.3** — `KEY-BG-050`/`060` **Cancel**, `BTL-BG-210`/`220` timing and simultaneous-ability
  ordering, Scourge, and Spawn Broodling: two new `Ability` variants (`Cancel(CombatCardSlot
  target)`, `Scourge()`, `SpawnBroodling(UnitIconSet eligibleTargets)`) classified to a new-real
  `HookPoint.ON_CARDS_REVEALED`/`END_OF_DESTROY_UNITS` dispatch. `BattleDecider.resolveCancels`
  resolves attacker-then-defender, strictly enough that the attacker's own Cancel can preempt a
  Cancel-bearing card the defender never gets to fire. Canceling a reinforcement is a same-call
  no-op fold; canceling the mandatory standard card opens a genuine new stored cursor, `Frame.
  BattleFrame.pendingCancelReplacement`, resolved by reusing `Command.PlaceStandardCard`/
  `PlaceCombatCardFromDeck` outside their ordinary Step 6 context (Hallucination's own printed
  "play a new one, from hand or the top of your deck") rather than new commands. End-of-Destroy-
  Units abilities (Scourge's deterministic self-destruct-plus-kill-if-flying; Spawn Broodling's
  genuine forced-casualty player choice, a new `Command.ChooseEndOfDestroyUnitsCasualty` and its
  own `Frame.PendingEndOfDestroyUnitsChoice` cursor) resolve in the same attacker-then-defender
  order. A real bug fix fell out of Cancel's own new mid-resolution pause: `BattleQuery.
  isSkirmishResolved` had checked only the attacker's own standard slot for emptiness — harmless
  before Cancel could ever empty just one side's, wrong the instant it can. Nuke is deliberately
  left fully unauthored — its own consequence reaches into M9.7's Step-8 casualty resolution and
  M9.5's technology-deck-return state shape, a card split across three sub-milestones by design,
  not a guess. `./gradlew verify` is clean (693 tests, up from 667); rule coverage is 189
  implemented/tested (up from 185). Full detail: `docs/plans/m9-combat-cards-keywords-plan.md`'s
  M9.3 "As implemented" note.
- **M9.4** — Cloaking, Detector, and the capability/support/override modifiers, closing out the
  four `ValuePipeline` stages M9.1 left as identities: six new `Ability` variants
  (`GrantsCloaking`/`GrantsDetector`, `StripsOpposingCapability`/`StripsGroundCapabilityExcept`,
  `NullifiesOpposingSupport`, `SetsBothAttackToZero`). Lockdown/Ensnare/Stasis Field are all
  cross-side effects, so `ValuePipeline.compute` gained an `opposingActiveAbilities` parameter and a
  new `CombatValueRules.CapabilityOverrides` record; `targetOutcome`/`canTarget` each gained an
  overrides-aware overload so front-line targeting honors a stripped capability the same way the
  support-total stage does. Cloaking's own withdraw-or-die choice is a genuine new player decision:
  `Frame.BattleFrame.pendingCloakWithdrawal` (a `PMap<BattleSide, UnitId>`, since both front lines
  can destroy each other while both cloaked) and two new commands, `Command.WithdrawCloakedUnit`/
  `DeclineCloakWithdrawal`, resolved through a new shared continuation, `BattleDecider.
  continueOrFinalize`, replacing the three former direct calls into the Step-7 finalize tail. A
  standalone fix landed alongside it: `PlayerView.withoutHiddenBattleCards` had silently dropped
  every pending battle cursor newer than `pendingResolution` from a player's own view since M8.6 —
  harmless while they stayed empty in every fixture exercised so far, a real visibility bug the
  instant one holds real state. `./gradlew verify` is clean (725 tests, up from 693); rule coverage
  is 193 implemented/tested (up from 189). Full detail: `docs/plans/m9-combat-cards-keywords-plan.md`'s
  M9.4 "As implemented" note.
- **M9.5** — `BTL-BG-030` Step 2 stops auto-skipping: `Command.UseStartOfBattleAbility`/
  `UseConsume`/`PassStartOfBattleAbilities` reuse Step 5's own attacker-then-defender turn-flip
  machinery (`Frame.BattleFrame.awaiting`/`Event.BattleSideAwaited`) via a new shared
  `BattleDecider.closeStartOfBattleTurn`. Seven new `Ability` variants cover Observers/Scanner
  Sweep/Consume (`START_OF_BATTLE`), Cloaking Field/Parasite's conditional keyword grants
  (`GRANT_KEYWORD`, distinct from M9.4's unconditional ones), `KEY-BG-120`'s `ReturnsToTechnologyDeck`,
  and Recall's `RecallsOneUnit` (`AFTER_MOBILIZE_MOVE` — the milestone's own proof the hook system
  isn't battle-only, via a new `Command.UseRecall`/`Frame.MobilizeFrame.recallUsed`). Two new
  `GainCondition` variants (`OwnSupportingUnitIs`, `IsAttacker`) give Defense Matrix/Metabolic Boost
  their own text; a new `BattleDecider.playAreaAbilitiesFor` feeds every owned play-area
  technology's abilities into both `ValuePipeline` and the GRANT_KEYWORD path ungated by
  `BTL-BG-180`'s icon match, since no skirmish card carries them at all. `Event.SkirmishResolved`
  gained `returnedToTechnologyDeck`, routing `KEY-BG-120` cards into `Player.technologyDeck`
  (already real state since the M1 stub — Finding 3 was stale) instead of the discard pile. A real
  bug was found and fixed: Consume's own draw and Step 2's closing draw both read `state` directly,
  so the defender (always the side that closes Step 2) using Consume would silently lose its own
  draw to a stale re-derivation — fixed by folding Consume's event locally first, the same
  cascade-and-recheck seam `Decider.resolveObstruction` already uses. Guardian Aspect/Summon Archon
  (Build-order unlocks, M10 scope) and Parasite's own face-up-play clause
  (`HookPoint.CARD_PLAY_CONSTRAINTS`, no consumer yet) stay deliberately unauthored. `./gradlew
  verify` is clean (770 tests, up from 725); rule coverage is 196 implemented/tested (up from 193).
  Full detail: `docs/plans/m9-combat-cards-keywords-plan.md`'s M9.5 "As implemented" note.
- **M9.6** — Assist (`KEY-BG-080`/`090`/`100`, `BTL-BG-290`'s exception), the first keyword family
  that reaches back into M8.3's formation code. A genuine finding preceded any code: no shipped
  Combat/Technology card or unit carries Assist at all, and the timing explains why — `KEY-BG-080`
  must be known before Step 4 formation, well before any per-skirmish card is ever placed or
  revealed, so only a permanent play-area technology (`Ability.GrantsAssist`, tested via a synthetic
  fixture) can ever be its source. `engine.query.BattleQuery` gained `hasAssist` and rewrote
  `unpairedUnits`/`arrangementComplete` around a front-line-eligible-count formula that derives
  `KEY-BG-100`'s "only one skirmish" exception for free from `min()`; `KEY-BG-090`'s "both sides
  assign support" needed zero new code, falling out of M8.3's already-generic `AssignSupport`
  machinery once `KEY-BG-080` can leave both sides with leftover units. `BattleOutcome` gained
  `ATTACKER_WINS_BY_DEFENDER_ASSIST`; a new `retreatingSide` helper generalizes
  `concludeBattleOutcome` off its old attacker-only assumption — `Event.RetreatPending`/
  `Command.Retreat` needed no changes at all, having been generic over `BattleSide` since M8.6.
  Full detail: `docs/plans/m9-combat-cards-keywords-plan.md`'s M9.6 "As implemented" note.
- **M9.7** — Splash damage (`KEY-BG-140`–`220`, `BTL-BG-230`'s exception, `BTL-BG-240`), the base
  game's only cross-skirmish accumulator and the milestone that finally makes Step 8 real. New
  `SplashRestriction` enum (`GROUND`/`FLYING`/`GROUND_OR_FLYING`, replacing an `Optional<UnitType>`
  to dodge serialization-proxy ceremony) backs `Ability.Splash`, which reuses `GainCondition`'s own
  vocabulary for its printed conditions; `Ability.NukeExtraCasualties` is Nuke's own distinct
  `BTL-BG-210` trigger. A new top-level `engine.state.TriggeredSplash` (`CardTriggered`/
  `ExtraCasualty`) backs `Frame.BattleFrame.triggeredSplash` — one field serving both the Steps 4–7
  accumulator role and the Step 8 resolution-queue role. `KEY-BG-150`'s own trigger condition needed
  a genuine new stored fact, `Skirmish.splashTriggeredBy`, credited via a new `Event.
  SplashTriggerCredited` fired from `destroyOrCloak` (covering `KEY-BG-220`'s "cloaking doesn't save
  the trigger") and Scourge/Spawn Broodling — a real bug surfaced and was fixed while wiring this:
  `finalizeSkirmish`'s first draft re-derived the skirmish via a narrow `Applier.applyAll` fold that
  silently dropped an outer caller's own already-built events (a Cancel replacement's own card
  placement), fixed by threading the caller's own accumulated event list throughout instead.
  `BattleQuery.nextSplashEntry` computes `KEY-BG-190`/`200`'s own resolution order (attacker before
  defender, type-restricted before unrestricted) fresh every call; a new `Command.
  ChooseSplashCasualty` plus an auto-skip path (`BattleDecider.autoTransitionSplash`) for an entry
  with no eligible candidate close out Step 8's own `KEY-BG-210`/`BTL-BG-240` resolution. Eleven real
  Combat cards, five Technology cards, and Irradiate/Nuke are now fully authored; Spider Mines' own
  opponent-lacks-Detector gate stays deliberately unauthored (no `GainCondition` for it yet), the
  same "author what the vocabulary covers" treatment M9.2 established. `./gradlew verify` is clean
  (793 tests, up from 782); rule coverage is 209 implemented/tested (up from 199). Full detail:
  `docs/plans/m9-combat-cards-keywords-plan.md`'s M9.7 "As implemented" note. A standalone fix after
  M9.7 consolidated `Frame.BattleFrame`'s five separately-added `Optional<...>` pending-cursor
  fields (`pendingResolution`/`pendingRetreat`/`pendingCancelReplacement`/
  `pendingEndOfDestroyUnitsChoice`/`pendingCloakWithdrawal`) into one `Optional<PendingBattleDecision>`
  — a new sealed type with `SkirmishResolution` (Step 7's four genuinely concurrent facets) and
  `Retreat` (Step 9) variants — closing off the telescoping-constructor bug class that had already
  caused two separate per-player-visibility bugs, and fixing a third, previously-latent one
  (`pendingEndOfDestroyUnitsChoice` was never cleared by any applier) for free; see that plan doc's
  own "Standalone fixes" section.

- **M9.8** — closes M9 out: the authoring audit found the catalog closer to complete than the
  M9.2–M9.7 notes' own running gap list suggested — only Spider Mines' own opponent-lacks-Detector
  clause was genuinely closeable (a new `Ability.Splash.requiresOpposingLacksDetector` boolean,
  backed by a new shared `BattleDecider.hasActiveDetector` helper), and a new
  `AbilityAuthoringAuditTest` (`everyCardWithPrintedTextHasAtLeastOneTypedAbility`) makes that bar a
  real mechanical gate rather than a manually-tracked list — with a narrow, cited two-entry allowlist
  for Summon Archon/Guardian Aspect, whose whole printed text is a Build-order unlock (M10 scope, not
  `engine.effect` territory at all). A new `EngineTest` golden replay carries a full round through a
  three-skirmish battle where Gain, Splash, and `BTL-BG-210`'s own Scourge timing each materially
  change which units survive — Cloaking was the first family attempted but proved unreachable through
  the real facade (every shipped `GrantsCloaking` source is a Technology card, and Technology cards
  can't yet be placed into a skirmish — that's M10's own purchase-flow scope). `legalCommands` gained
  direct coverage for `Command.UseStartOfBattleAbility`/`WithdrawCloakedUnit`/
  `DeclineCloakWithdrawal`/`ChooseSplashCasualty`, and a new `BattleDeciderDriverPurityTest` reads
  `BattleDecider`'s own committed source to prove every step-sequencing method is genuinely blind to
  `Ability` content (verified to actually catch a regression, not pass vacuously). Doc corrections
  turned out to already be current. `./gradlew verify` is clean (807 tests, up from 793); rule
  coverage holds at 209 implemented/tested — `KEY-BG-*`/M9-scoped `BTL-BG-*` needed no new rule IDs.
  Full detail: `docs/plans/m9-combat-cards-keywords-plan.md`'s M9.8 "As implemented" note.
- **M10.1** — buildings: level progression and the two tech-required units, closing the gaps M4.1/
  M6.9's own `BuildingDef`/`ConstructionQuery` Javadocs had long flagged as deferred here.
  `BuildDecider.decidePurchaseBuildingOrModule`'s `Building` branch now enforces `BLG-BG-030`/
  `040` (`def.level()` must be exactly one above the player's current level on `def.track()`) via a
  new `Rejection.BuildingLevelSkipped`. `Command.BuildUnit` gained a `Set<UnitId> destroys` field
  (empty for an ordinary unit) so a tech-required unit's `BLG-BG-090` destroy-cost commits
  atomically with its construction, reusing `Event.UnitDestroyed` verbatim; a new
  `TechnologyOutcome.PermanentPlayAreaEffect.unlock: Optional<TechRequiredUnitUnlock>` field (a new
  `TechRequiredUnitUnlock(UnitDefId unit, Cost cost, UnitDefId destroys, int destroyCount)` record)
  finally authors Summon Archon/Guardian Aspect's whole printed text — the two cards M9.8's own
  `AbilityAuthoringAuditTest` deliberately left unauthored — via a new `ConstructionQuery.
  technologyUnlockFor`/`unitTypeUnlocked`'s second branch, not an `Ability` at all. A real, plan-
  flagged finding: `BLG-BG-080`'s "even one where the player has no base" needed `engine.query.
  BuildOrderQuery.isReachable` itself widened (a new `Catalog` parameter, threaded through
  `ExecutionDecider`/`BuildDecider`'s dispatch), since `BuildStep.UNITS` had been gated on a
  friendly base outright since M4.4 — a base-less planet could never even reach the Build order's
  Units step otherwise. `./gradlew verify` is clean (817 tests, up from 807); rule coverage is 216
  implemented/tested (up from 209). Full detail:
  `docs/plans/m10-research-modules-buildings-plan.md`'s M10.1 "As implemented" note.
- **M10.2** — Research: the fourth order-execution flow, start to finish (`RCH-BG-010`–`080`).
  `PlanningDecider.decidePlaceOrder` gates Research placement on a friendly *base*, not just
  presence (`Rejection.NoFriendlyBase`); `ExecutionDecider.decideExecuteOrder`'s Research branch
  commits unconditionally, mirroring Mobilize, pushing a new `Frame.ResearchFrame(order, planet,
  ResearchStep step)` and folding in Step 1's mandatory Event-card draw. New `ResearchDecider`/
  `ResearchApplier` pair: `Command.DrawResearchCombatCards`/`PassResearchStep` (Step 2, reusing
  `BattleDecider.drawCombatCards`/`shuffle`, widened to package-private) and `Command.
  PurchaseTechnology`/`PassResearchStep` (Step 3) — each of Research's two remaining sub-steps is a
  single all-or-nothing action, so `ResearchFrame` needed no per-order tally field the way
  `BuildFrame` does. `Event.TechnologyPurchased` carries the full post-purchase deck/pile snapshot
  and is the one M10.2 event whose card identities stay public for every viewer (`RCH-BG-060`'s own
  "must be announced"), unlike an ordinary hand draw. Special Research (`SPO-BG-090`–`110`) was
  deliberately cut from this sub-milestone's own plan-doc bullet list — unreachable until M10.4
  wires real special-order placement — landing at M10.4 instead. A large, purely mechanical test
  ripple followed: `OrderType.RESEARCH` had stood in throughout the suite as the last inert
  no-op-execution order type since M7.1 made Mobilize real; those fixtures now use a genuinely
  reachable-nothing `OrderType.BUILD` order or `Command.TakeEventCardOption`'s order-type-agnostic
  forfeiture. `./gradlew verify` is clean (840 tests, up from 817); rule coverage is 223
  implemented/tested (up from 216). Full detail:
  `docs/plans/m10-research-modules-buildings-plan.md`'s M10.2 "As implemented" note.
- **M10.3** — Modules: the space cap and Air Support's two abilities (`MOD-BG-010`/`040`/`050`/
  `060`/`070`; `020`/`030` already covered elsewhere). New `Catalog.moduleSpaceLimit: Map<Race,
  Integer>` (Protoss 5, Terran 5, Zerg 3); `BuildDecider`'s module-purchase branch refuses past it
  with a new `Rejection.ModuleSpaceExhausted`. New `ModuleDef.abilities` field — empty for every
  module except Air Support, which carries `Ability.Gain(1, 0, [OwnBaseInBattleArea,
  OpposingFrontLineType(FLYING)])` (Anti-aircraft Defenses) and a new no-field `Ability.
  GrantsDetectorIfOwnBaseInArea()` (Cloaking Detector); both merge into combat value/keyword
  resolution through `BattleQuery.playAreaAbilitiesFor` itself (extended, not duplicated) with no
  `ValuePipeline` signature change. Limited Orbital Defense is a direct query, not a hook-dispatched
  `Ability` (it fires during Mobilize, before any battle exists): new `ConstructionQuery.
  blockedByLimitedOrbitalDefense`, consulted only from `MobilizeDecider.decideTransportUnit`'s
  cross-planet path, so its two carve-outs (other areas of the planet; ordinary same-planet
  `MoveUnit`) hold by construction. `./gradlew verify` is clean (849 tests, up from 840); rule
  coverage is 228 implemented/tested (up from 223). Full detail:
  `docs/plans/m10-research-modules-buildings-plan.md`'s M10.3 "As implemented" note.
- **M10.4** — Special orders: R&D-module-gated placement and all four capability bundles
  (`SPO-BG-010`…`110`). `Command.PlaceOrder` gained a plain trailing `boolean special`;
  `PlanningDecider` gates a special placement on `SPO-BG-020`'s own count (special orders placed
  this round, any type, strictly less than built R&D modules — `SPO-BG-030`'s "none round 1" falls
  out for free). Special Build (`SPO-BG-050`/`060`): `ConstructionQuery.unitBuildLimit`'s own +1,
  plus a `useSpecialDiscount` flag on all five construction/purchase commands paying one resource
  short of printed cost, backed by a new `Frame.BuildFrame.specialDiscountUsed` cursor. Special
  Mobilize (`SPO-BG-070`/`080`) needed no new state at all — `Frame.BattleFrame.order().special()`
  already carries the fact — so `BattleDecider`'s own attacker draw count and final-attack
  computation just read it directly. Special Research (`SPO-BG-090`…`110`) gave `Frame.
  ResearchFrame` a third `ResearchStep` (`SPECIAL_CAPABILITY`) and a new `purchasedCombatDeckCards`
  field, plus a new `Command.ChooseSpecialResearchCapability`/`Event.TechnologyCardMovedToHand`
  pair for the either/or draw-a-card-vs-move-a-card-to-hand choice — resolved via a simpler,
  behaviorally-equivalent design than the plan's own literal reading (the purchase reshuffles
  normally; the hand-move choice just pulls one already-shuffled-in card back out, rather than
  holding gained cards in limbo pending the choice). A standalone fix closed a real visibility gap
  the milestone's own feature exposed for the first time: `RedactedEvent.OrderRevealed` had never
  carried `OrderId.special`, harmless while it was always `false`. `./gradlew verify` is clean (874
  tests, up from 849); rule coverage is 240 implemented/tested (up from 228). Full detail:
  `docs/plans/m10-research-modules-buildings-plan.md`'s M10.4 "As implemented" note.
- **Standalone fix (post-M10.4)** — `BuildDecider.decidePurchaseBuildingOrModule` had never
  checked that a purchased `BuildingDef`/`ModuleDef` belonged to the acting player's own race
  (`RuleId.BLG_BG_010`/`MOD_BG_010`): a Protoss player could buy a Terran Barracks, and a Zerg
  player could buy a Supply module even though `MOD-BG-020` says Zerg factions have none. Fixed
  with a new `Rejection.WrongRaceUpgrade(Race attempted, Race playerRace, RuleId rule)`, checked
  in both branches before any level/space-cap logic. The module branch needed a sharper guard
  than the building branch: `ModuleDefId` bakes race into the key itself, so a same-race key with
  no catalog entry at all (Zerg naming `ModuleDefId(ZERG, SUPPLY)`) doesn't trip a plain
  race-mismatch check — the guard is `def == null || module.id().race() != player.faction().race()`
  (catalog lookup moved earlier, before the space-cap check, so `def` is available for the
  comparison), refusing that case too instead of falling through to a null-`def` dereference.
  `LegalCommandGenerator.legalPurchaseBuildingOrModule` needed no change — it already filters
  every candidate through `Decider.decide`, so cross-race entries drop out of the offered set for
  free. `docs/api-reference.md`'s `PurchaseBuildingOrModule`/`Rejection` tables cover
  `WrongRaceUpgrade`. `./gradlew verify` is clean (878 tests, up from 874); rule coverage holds at
  240 implemented/tested (`BLG_BG_010`/`MOD_BG_010` already had citations elsewhere).
- **M10.5** — closes M10 out: integration and audit only, no new rules. A new full-round
  `EngineTest` golden replay exercises a Research order (both draws, a Combat-deck purchase), a
  special Research order (a play-area purchase plus the `SPO-BG-100` capability choice), a special
  Build order (`SPO-BG-060`'s discount), and a special Mobilize order (a real battle proving
  `SPO-BG-070`'s five-card draw and `SPO-BG-080`'s +1 attack), back to back through the real
  facade. New `ResearchEngineTest`/`legalCommands` coverage closes the gap the exhaustive
  `EngineTest` property test's own candidate list never reached (`PurchaseTechnology`/
  `PassResearchStep`/`DrawResearchCombatCards`/`ChooseSpecialResearchCapability`). A new
  `engine.catalog.BuildingModuleAuthoringAuditTest` mechanically checks `BuildingDef`/`ModuleDef`/
  `TechnologyOutcome.PermanentPlayAreaEffect` data integrity (level ladders, race matches, the
  module-space cap, Air Support's abilities, the two named tech-unlock cards) — it caught a real
  authoring slip in the test itself (one physical copy per faction, not a flat two-card list) on
  its first run. Doc corrections closed out three more stale "M10 is still future work" references
  found alongside the one the plan doc already named. `./gradlew verify` is clean (886 tests, up
  from 878); rule coverage holds at 240 implemented/tested — **M10 is complete, and the base game
  is feature-complete except Event-card effects.** Full detail:
  `docs/plans/m10-research-modules-buildings-plan.md`'s M10.5 "As implemented" note.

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
  Brood War milestone (M12) is a data/flag merge, not a rewrite.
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

Java sources live under `src/main/java/` (per `docs/architecture.md §9`):

```
src/main/java/
  engine/
    state/         records: GameState, Flow, Rng, Ruleset, Player, Unit, Order, Base, Transport,
                   Planet, NavigationRoute, ResourceCard, EventCard, CardId, entity ids
    catalog/       static, non-serialized per-faction/unit/card/planet/technology definitions
                   (CardDef, UnitDef, PlanetDef, ...) aggregated in one Catalog root record,
                   referenced by id from state; CatalogExporter (Catalog -> JSON for clients)
                   lives here too — docs/architecture.md §10
    command/       sealed Command hierarchy + typed Rejection
    event/         sealed Event hierarchy (the deltas)
    reduce/
      decider/     Decider (decide: rule evaluation -> events|rejection) + one per-phase sibling
                   per Frame-producing phase (PlanningDecider, ExecutionDecider, BuildDecider)
      applier/     Applier (apply: the deterministic event fold -> state) + one per-phase sibling
                   mirroring decider/ (PlanningApplier, ExecutionApplier, BuildApplier), plus
                   ResourcePaymentApplier (a shared fold primitive, not tied to one phase)
    rules/         pure predicates & value calculators (return typed results, cite rule IDs)
    query/         pure reads: adjacency, control, legal targets, order-placement legality
    effect/        hook points + card/keyword/module handler registry
    view/          the per-player view projector (redaction)
    rng/           seeded PRNG
    Engine.java    the facade (reduce / viewFor / legalCommands)
```

Dependency direction: `reduce` depends on `rules`, `query`, `effect`, `catalog`; `rules` and
`query` depend only on `state` and `catalog`; `effect` handlers depend on `state` + `catalog` +
`query` + `rules`. Nothing depends on `view` except the facade. Entities never
depend on anything; `catalog` depends on nothing.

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

**Local verification, not cloud CI.** `verify` is the single local gate and also runs
automatically from the `.githooks/pre-push` hook. The hook is activated per-clone with
`git config core.hooksPath .githooks` (already set on this machine); bypass in an emergency
with `git push --no-verify`.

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
- **Run every milestone with the workflow below.** When the user says something like "go
  implement M1", that is the whole brief — plan and execute it that way without asking for more.
  Default to solo mode; switch to orchestration mode only when the user asks for it by name.

## Running a milestone

Two modes are available for turning a milestone brief into committed, tested code. **Solo mode
is the default.** When the user says **"go implement M\<n\>"**, that is the whole brief — plan
and execute it in solo mode **without asking follow-up questions unless something is genuinely
blocking** (a real ambiguity or an irreversible/outward-facing action — not a choice you can make
from the design docs). Switch to orchestration mode only when the user explicitly asks for it
(e.g. "go implement M\<n\> with orchestration", "...with subagents").

Whichever mode is used, the bar is the same: the milestone must be planned against the design
docs, implemented, tested with the full layered test suite, and reviewed against the standing
conventions before it's committed. The modes differ only in *who* does the work, not in how
thoroughly it's checked.

### Solo mode (default)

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

### Orchestration mode (opt-in, ask for it by name)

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

**Closing out a milestone:**

- **Commit directly to `main` in logically-scoped commits** (one concern per commit), each
  message citing the relevant `docs/architecture.md`/rule references, with the standard
  `Co-Authored-By` trailer. Keep the working tree clean.
- **Write the detailed record straight into the milestone's plan doc, not into `CLAUDE.md`.**
  Append an "As implemented" note under that sub-milestone's own section in
  `docs/plans/m<n>-*.md` — what shipped, every correction/gap discovered, the design rationale —
  the same depth this project has always produced, it just doesn't belong in `CLAUDE.md` itself
  (see "Current status" above). If the plan doc doesn't yet have a place for it (a milestone
  outside any existing plan doc, or a standalone fix between milestones), add one — a
  `### M<n>.<k>` section or a `## Standalone fixes` section, following the existing files'
  pattern.
- **Then update `CLAUDE.md`'s "Current status"** with a short bullet (3–6 lines) per the rule
  stated there, pointing at the plan doc for detail — write it condensed the first time, not as a
  full report to be shrunk down later.
- **Update `docs/api-reference.md` for any contract change this milestone made** — new/changed
  `Command`s, `Event`s, `Rejection`s, `PlayerView`/`RedactedEvent` fields, `GameState` shape, or
  `Catalog`/`CatalogExporter` schema version, plus the doc's own "Scope / status" line if the
  milestone moves that boundary. If the milestone touched none of those shapes, no update is
  needed — but check, don't assume. This is a required step, not optional cleanup; see the
  standing convention above.
- **End with a detailed report to the user** (chat, not a file) of what changed, how it was
  verified, any corrections made during the Integrator/Verifier passes, and what the next
  milestone is — this is where the full narrative belongs, not in `CLAUDE.md`.
- **Uphold the standing conventions** (rule-ID traceability, purity discipline, layered tests,
  continuous serialization round-trips, BG/BW gating, `legalCommands` per phase, keeping
  `docs/api-reference.md` current) and keep the rule-coverage dashboard (`./gradlew
  ruleCoverage`) as the objective progress metric.
