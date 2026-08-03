# BW1 — Component data & catalog schema

Brood War plan reference: `docs/brood-war-plan.md` §6 "BW1 — Component data & catalog schema".

**Goal:** the full Brood War component library is real catalog data, and every schema change the
expansion needs is in place before any handler reads it — with zero base-game behavior change.

## As implemented

Landed as designed against `docs/brood-war-plan.md`'s own D2a/D2b/D9/F3/F4 decisions, with several
scope refinements made explicit below rather than left implicit.

### Schema

- **`ComponentAvailability`** (`BASE_ONLY`/`BOTH`/`BROOD_WAR_ONLY`, Decision D2a) — a new field on
  `UnitDef`, `PlanetDef`, `BuildingDef`, and every `CardDef` variant, added as a *trailing* canonical
  component with a convenience constructor overload preserving every existing base-game call site
  (all ~60 of them across `CatalogFixtures`/`CombatCardFixtures`/`TechCardFixtures` needed zero
  changes). `Catalog` itself never shrinks — a removed-under-Brood-War base-game card/building level
  stays a real, exported entry, just marked `BASE_ONLY`.
- **`AreaDef`/`AreaRestriction`** (Decision D9) — `PlanetDef.areas: List<AreaDef>` replaces the old
  parallel `areaCount`/`conquestPointValues`/`unitLimitPerArea` lists. `PlanetDef` keeps
  `areaCount()`/`conquestPointValues()`/`unitLimitPerArea()` as thin *derived* instance methods
  computed from `areas()` — a deliberate deviation from the plan's literal "replaces" wording: this
  avoided touching the ~40 existing read call sites across `BattleDecider`/`MobilizeDecider`/
  `SetupDecider`/`EventCardDecider`/`BuildDecider`/`LegalCommandGenerator`/`ConstructionQuery`/
  `RegroupingQuery`/`WinQuery` while still giving `AreaDef` genuine single-source-of-truth storage
  (the derived methods aren't record components, so `CatalogExporter`'s reflection-based export
  correctly emits only `areas` on the wire — the exported contract matches D9's intent exactly even
  though the in-process Java API keeps the old readers too).
- **`BuildingDef.unlocksUnits: PVector<UnitDefId>`** (Finding F3) replaces the old singular
  `unlocksUnit`. Same convenience-overload trick: a 7-arg constructor taking one `UnitDefId` wraps it
  into a one-element `PVector`, so all 23 existing base-game building entries needed zero changes.
  `ConstructionQuery.unitTypeUnlocked` is the one real behavioral call site, updated from `.equals`
  to `.contains`.
- **`TechnologyOutcome.PermanentPlayAreaEffect.unlock`** pluralized from `Optional<TechRequiredUnitUnlock>`
  to `PVector<TechRequiredUnitUnlock>` (Finding F4). `PVector` is natively `Serializable`, so the old
  `SerialProxy`/`writeReplace` indirection is gone outright — a genuine simplification, not just a
  type change. `ConstructionQuery.technologyUnlockFor`/`hasAnyTechRequiredUnitUnlock` and
  `LegalCommandGenerator.legalTechRequiredBuildUnit` (now a nested loop over every unlock a card
  carries, not just one) are the real behavioral call sites.
- **`FactionSheetDef`** (Decision D2b) consolidates the seven old per-faction/per-race `Catalog`
  fields (`normalOrderTokenCounts`, `specialOrderTokenCounts`, `combatCardHandLimit`,
  `startingUnits`, `startingWorkers`, `startingTransports`, `moduleSpaceLimit`) into one record.
  **Deviation from the plan's own "(Faction, RuleSource)" tuple-key phrasing:** `engine.catalog` may
  not depend on `engine.rules.RuleSource` at all (`docs/architecture.md §9`: "catalog depends on
  nothing") — implemented instead as two parallel `Map<Faction, FactionSheetDef>` fields on
  `Catalog` (`factionSheets`/`broodWarFactionSheets`), which keeps the same per-faction lookup
  ergonomics every other `Catalog` field already has. `engine.query.FactionSheetQuery` is the new
  single resolution point (`of(catalog, faction, broodWar)` / `forPlayer(state, catalog, player)`)
  every consumer reads through — `PlanningDecider.placementLegality`, `SetupDecider
  .drawStartingHands`/`decidePlaceStartingForces`, `BuildDecider.classifyModulePurchase` (which
  gained a `GameState state` parameter it didn't need before, threaded through its two callers in
  `BuildDecider`/`EventCardDecider`), `EventCardTurnQuery.combatCardHandLimit`,
  `LegalCommandGenerator.legalPlaceStartingForces`.
- **`Catalog.broodWarUnitOverlays: Map<UnitDefId, UnitDef>`** (Decision D2b's own "optional Brood War
  stat overlay") — as small as the real data turned out to be: exactly one entry, Protoss Archon
  (support 2→1, cost 0/1→0/2 gas). Zerg Scourge carries **no** overlay entry at all: its only printed
  delta under Brood War is gaining the Sacrifice keyword, and Sacrifice's own vehicle is explicitly
  deferred to BW8 (see "Scope decisions" below) — an overlay entry with identical stats to the base
  entry would carry no new information.
- **`InstallationDef`/`InstallationDefId`** (`INST-BW-010`…`050`) — the type exists, but only **one**
  real entry: the Infested Command Center (Zerg, 2 physical tokens, owner-confirmed). The other three
  named installations (Cerebrate, Overmind, Warp Gate) are minted only once their own granting Stage
  I Leadership card is authored (BW3/BW4) — see "Scope decisions."
- `OrderType` gains `STAR` (Decision D13, schema only); `ModuleType` gains `DEFENSIVE`/`ASSIST`/
  `OFFENSIVE` (schema only, no `ModuleDef` until BW7).
- `CatalogExporter.CATALOG_SCHEMA_VERSION` 36 → 37; golden file regenerated.

### Real component data ingested

- **8 new units** (`docs/data/bw_units.csv`): Zerg Lurker/Infested Terran/Devourer, Terran
  Medic/Valkyrie, Protoss Dark Templar/Corsair/Dark Archon — all `BROOD_WAR_ONLY`. Lurker and Dark
  Templar carry the printed Cloaking trait (`KEY-BW-250`) via `Ability.GrantsCloaking` now also
  marked `Ability.Innate` (reusing the existing per-card vehicle rather than inventing a zero-arg
  sibling, per D4's own "may fit directly" option — this gets the Cloaking withdraw/detect machinery
  `BattleDecider` already has for free, the instant a real Brood War battle can reach one of these
  units, with no new plumbing).
- **6 new planets** (`docs/data/bw_planets.csv`): Avernus Station, Erebus Station, Gehenna Station,
  Hydrax, Moria, Paladino Belt — full `AreaDef` data (unit limit, ground/flying restriction,
  strategic flag, conquest points) plus their own `ResourceCardDef` areas via the existing
  `resourceCards()` mechanism, unchanged (`SET-BW-009`'s Resource-card half). Confirms Decision D9's
  own prediction exactly: 3 of 6 planets have one strategic area (Erebus, Gehenna, Hydrax), 3 have
  none (Avernus, Moria, Paladino Belt).
- **8 new/replacement building levels** (`docs/data/bw_buildings.ods`): Terran Barracks II/III and
  Starport II/III, Protoss Gateway II/III, and the wholly new two-level Protoss Robotics Bay —
  reachable only under a Brood War ruleset (marked `BROOD_WAR_ONLY`). Of the rulebook's own 8
  physically-removed core tokens (Terran Barracks II–III/Starport I–III, Protoss Gateway II–III/
  Robotics Facility I), only **7** carry a real *data* change and are marked `BASE_ONLY`: Terran
  Starport I's own token swap is a same-content, physically-larger reprint (owner-confirmed,
  `docs/brood-war-plan.md §5` item 4) and stays `BOTH`.
- **`bw_modules_spaces.ods`**: Brood War's own per-race module-space caps (Zerg 5, Terran 6,
  Protoss 6 — each strictly larger than its base-game counterpart, matching the three new module
  types).
- **3 Brood War Finding-F4 tech-required-unit-unlock cards** (`docs/data/bw_tech_cards.ods`): Lurker
  Aspect, Guardian And Devourer Aspect, Summon Archon and Dark Archon — real `CardDef.TechnologyCard`
  entries with verbatim printed text and correct unlock costs (each unlocked unit's own printed
  build cost, including Archon's Brood-War-restatted 0m/2g, not the base game's 0m/1g). **Not** wired
  into any faction's `factionDecks()`/`factionCardPool()` — see "Scope decisions."

## Scope decisions (deviations from a literal reading of the plan, each deliberate)

The plan's own BW1 "Rules:" line (`docs/brood-war-plan.md §6`) names `SET-BW-005/006/007/009` (data
half), `BLG-BW-095/097`, `MOB-BW-125` (a no-op), and the data half of `UNIT-BW-015` — eight rule IDs.
Several of BW1's own top-level bullets read more broadly than that line (e.g. "`UnitDef` gains its
printed Cloaking/Sacrifice traits", "`InstallationDef`/`LeadershipCardDef`/`LeadershipCardEffect`
catalog types"). Where the bullets and the "Rules:" line disagreed, this milestone followed the
narrower, more specific "Rules:" line and recorded why:

1. **Sacrifice is not modeled on `UnitDef` yet**, even though the summary bullet mentions it
   alongside Cloaking. Decision D4's own detailed text is explicit and more authoritative than the
   summary: *"Sacrifice's vehicle is BW8's call… decided when it's built, against the timing it
   actually needs, not here in the abstract."* Zerg Infested Terran and Scourge (restatted) both
   print Sacrifice in `docs/data/bw_units.csv`/`bw_replaced_units.csv`, but no field for it exists on
   `UnitDef` as of this milestone.
2. **The full 19-Combat/35-Technology-copy Brood War card library is not ingested.** The milestone
   table (`docs/brood-war-plan.md §2`) assigns "Combat cards" and "Technology cards" to **BW9**
   explicitly — the direct analogue of the base game's own M8.1 (catalog stats) → M9 (`Ability`
   content) split, except here the *data* half also waits for BW9 rather than landing early the way
   M8.1's did, because (a) wiring 54 new physical cards into `factionDecks()` before `SET-BW-006`'s
   own ruleset-aware deck assembly exists (BW3) would make them wrongly reachable in a base-game
   game, and (b) BW1's own exit criterion only asks for the *removal*-list counts to reconcile, which
   needed no new card content at all. The three F4 tech-required-unit-unlock cards are the sole
   exception, named explicitly by BW9's own bullet ("The three F4 tech-required-unit unlock carriers
   on BW1's pluralized shape") as something BW1, not BW9, delivers.
3. **`LeadershipCardDef`/`LeadershipCardEffect`/`LeadershipCardId` are not created at all.** BW3's own
   bullet explicitly owns `LeadershipCardId` ("The Leadership subsystem's framework: `LeadershipCardId`,
   per-faction 7-card decks, `Player` leadership state…"). A `LeadershipCardDef` keyed by an id that
   doesn't exist yet cannot be built without inventing a premature, throwaway shape — deferred whole.
4. **`InstallationDef` gets exactly one entry**, not four. `INST-BW-040` names Cerebrate/Overmind/Warp
   Gate as printed on their own Leadership cards (not built) or scenario text; only the Infested
   Command Center has real, card-independent component data (`INST-BW-050`, an owner-confirmed
   component count) available now.
5. **`SET-BW-008` is not cited as covered.** The `FactionSheetDef`/`broodWarFactionSheets` mechanism
   that implements its Faction-Sheet-replacement text is real, but `SET-BW-008` isn't fully honored
   until Leadership (BW3) supplies real Brood War starting units/workers/transports — this
   milestone's own Brood War sheets deliberately leave those three fields empty/zero (Decision D2b's
   own "moves onto the Leadership card" note), so a Brood War Setup still can't complete.
6. **`SPO-BW-037` (the strategic-area flag's own "executes as special" rule) and `KEY-BW-250`'s own
   full behavioral wiring are not cited**, even though `AreaDef.strategic` and the Cloaking `Ability`
   grant are both real, tested data. Both rule IDs' own real *consumer* — `SpecialOrderQuery
   .executesAsSpecial` (BW5) and a genuine Brood War battle reaching a Lurker/Dark Templar (no
   milestone before BW3 can reach one) — don't exist yet. `UNIT-BW-015` gets the "(data half)"
   treatment explicitly instead, matching the plan's own precedent.
7. **A naming bug in the existing base-game catalog was fixed in passing**: `CatalogFixtures
   .PROTOSS_ROBOTICS_BAY_1` was a pre-existing mistranscription (its `printedName` was "Robotics
   Bay"; `docs/rules.md`'s own base-game reference table names it "Robotics Facility"). This
   collided directly with Brood War's own, genuinely different, two-level "Robotics Bay" (`BLG-BW-097`)
   needing the real name for its own building family on the same track. Renamed the base-game
   constant/id to `PROTOSS_ROBOTICS_FACILITY_1` and corrected its `printedName`; the real
   `PROTOSS_ROBOTICS_BAY_1`/`_2` ids now name the genuine Brood War family.

## Test-fixture fallout (pre-existing tests, not new bugs)

- Five `DeciderTest` fixtures (`firstPlayerGovernsTheExpectedPlacerEvenWhenTurnOrderDiffers` and
  four siblings) built a `GameState` via `GameStateBuilder` with **no** `.player(...)` entries at
  all, relying on `PlanningDecider.placementLegality` never needing to resolve a real `Player.faction()`
  for its order-token-cap check — true only because that check used to read a flat,
  faction-independent `Map<OrderType, Integer>`. Once it genuinely became per-faction data
  (`FactionSheetDef`), these fixtures needed a real `.player(emptyPlayer(...))` entry — a legitimate
  tightening this milestone's own design change forces, not a workaround.
- `PlaytestFixtures.withOneOfEachUnitType` (used by several `PlaytestFixturesTest`/integration
  fixtures) now filters out `BROOD_WAR_ONLY` units, so "one of each unit type" keeps meaning the
  25-design base-game roster it always has, rather than silently growing to 33 the moment Brood War
  units entered the catalog.
- `UnitDefCombatStatsTest`'s two "exactly N" assertions (25 units, 5 assist units) now scope to
  `ComponentAvailability.BOTH` explicitly, with a companion `broodWarAddsTwoMoreAssistUnits` test
  (Medic, Dark Archon — Finding F5's own confirmed count of 7 total) rather than just raising the
  numbers in place, so a reader can tell the base-game fact from the Brood War one.
- `BuildingModuleAuthoringAuditTest.everyRaceTrackBuildingFamilyFormsAContiguousLevelLadder` now
  checks the ladder once per ruleset (`BOTH` levels plus that ruleset's own `BASE_ONLY`/
  `BROOD_WAR_ONLY` levels) instead of grouping by raw `ComponentAvailability` — Barracks/Starport/
  Gateway keep their base-game name under Brood War while only their *higher* levels are replaced,
  so level 1 (`BOTH`) must still open both rulesets' own ladders.
- `AbilityAuthoringAuditTest.DELIBERATELY_DEFERRED` gained the three new tech-required-unit-unlock
  card names, the same "whole text is a Build-order unlock, not an `Ability`" treatment Summon
  Archon/Guardian Aspect already got.

## New tests

- `engine.catalog.BroodWarComponentDataTest` (22 tests): `ComponentAvailability` markings reconcile
  against `docs/rules.md`'s own named revision lists (`SET-BW-006`/`007`); the 8 new units' real data
  and Cloaking grant; the Archon overlay (and Scourge's deliberate lack of one); the 6 new planets'
  `AreaDef` data, the 3-strategic/3-not split, `AreaRestriction` on Avernus Station; base-game areas
  staying unrestricted/non-strategic; `BuildingDef.unlocksUnits` pluralization (Terran Barracks III's
  four unit images) and the Robotics Bay two-level family; `FactionSheetDef` correctness for both
  rulesets (including Mengsk's own Star-order count); the one real `InstallationDef` entry; Brood War
  planets' `ResourceCardDef` reuse (`SET-BW-009`); serialization round-trips for every new shape
  (`AreaDef`-bearing `PlanetDef`, multi-unlock `BuildingDef`, `FactionSheetDef`, `InstallationDef`).
- `MobilizeDeciderTest.moriasFiveAreasNeedNoSpecialMovementRuleEvenAcrossTheWholePlanet` — proves
  `MOB-BW-125`'s "no special movement rule" by moving a unit directly from Moria's area 0 to area 3
  through the real `Decider`, unchanged.
- `TechnologyOutcomeCatalogTest.permanentPlayAreaEffectWithTwoUnlocksRoundTripsThroughSerialization` —
  the two-unlocks-per-card shape Finding F4 needed the pluralization for.

## Standalone fix (same session, post-commit): three real base-game leaks closed

The initial "zero base-game behavior change" claim was checked by running the full suite, but not
by auditing every place that enumerates a catalog map wholesale (as opposed to looking up one
already-known id) — the actual risk BW1 introduces, since `Catalog` grew several maps that now hold
more than one `ComponentAvailability` value. Asked to double-check, an audit of every `catalog
.planets()`/`.buildings()`/`.units()`/`.cards()` enumeration site found three real regressions, all
now fixed:

1. **`SetupDecider.drawPlanets`** built the planet-draw pool from `catalog.planets().keySet()`
   unfiltered — a base-game game's own Setup could draw one of the 6 new Brood War planets. Fixed by
   filtering the pool through `ComponentAvailability.reachableUnder(state.ruleset().broodWar())`.
2. **`ConstructionQuery.unitTypeUnlocked`** iterated `catalog.buildings().values()` unfiltered,
   matching on `(race, track, level)` alone. Several Brood War replacement building levels share
   their base-game predecessor's exact `(track, level)` while unlocking one extra unit (Terran
   Barracks III's Brood War replacement also unlocks Medic; Gateway III also unlocks Dark Templar;
   Starport II also unlocks Valkyrie; the new Robotics Bay I shares Robotics Facility I's own
   `(SECOND, 1)` and unlocks Corsair) — so a base-game player who had genuinely built the *real*,
   base-game level was wrongly credited with the Brood War building's own extra unlock too. Fixed
   with the same `reachableUnder` filter, added to the loop's existing `(race, unlocksUnits)` guard.
3. **`BuildDecider.classifyBuildingPurchase`** had no availability check at all — a hand-submitted
   `Command.PurchaseBuildingOrModule` naming a Brood-War-only `BuildingDefId` directly (e.g. the new
   Robotics Bay) would have been *accepted* by `decide()` even in a base-game game, and therefore
   also offered by `legalCommands` (which only adds a candidate once `decide()` accepts it). Fixed
   with an explicit check, refused with a new `Rejection.ComponentNotAvailableUnderRuleset` — the
   milestone's first new `Rejection` variant (wire manifest regenerated, `docs/api-reference.md`
   updated). `classifyBuildingPurchase` gained a `GameState state` parameter for this, threaded
   through its two callers (`BuildDecider`/`EventCardDecider`, mirroring `classifyModulePurchase`'s
   own earlier parameter addition in the main pass).

Added `ComponentAvailability.reachableUnder(boolean broodWar)` as the one shared predicate both
fixes use, rather than repeating the three-way `BOTH`/ruleset-match logic inline at each site.

**Everything else was re-audited and confirmed already safe by construction**, not just by absence
of a failing test: `LegalCommandGenerator`'s own `catalog.units()`/`catalog.buildings()`
enumerations (building candidate lists to try against `Decider.decide`) inherit both fixes
automatically, since they only keep a candidate once `decide()` itself accepts it.
`RegroupingQuery`/`WinQuery`'s own `catalog.planets().values()` scans stay safe because a Brood War
planet can now never enter `state.planets()` in a base-game game in the first place (fix #1) — the
scan itself doesn't need its own filter. `catalog.cards()` has no wholesale-enumeration site at all
in production code; the 3 new Brood War tech-required-unit-unlock cards and the 13
`BASE_ONLY`-marked base-game cards are only ever reached by an id a player already legitimately
owns (hand/deck/`playAreaTechnologies`), and none of those collections can ever contain one of the
3 new cards (they aren't wired into any `factionCardPool`). `catalog.modules()` carries no new
Brood War entries yet (BW1 only added the `ModuleType` enum constants, not `ModuleDef`s), so nothing
to leak there either.

Two new regression tests prove each fix directly rather than relying on the absence of a symptom:
`SetupDeciderTest.aBaseGameGameNeverDrawsABroodWarPlanet` (a full 6-player draw — the entire
base-game pool — never turns up a Brood War planet) and `DeciderTest
.medicIsNotUnlockedByBaseGameBarracksThreeEvenThoughTheBroodWarReplacementSharesItsLevel` /
`DeciderTest.roboticsBayIsNotPurchasableUnderTheBaseGameRuleset`. Full suite green afterward (1200
tests). The lesson for the rest of the expansion: any milestone that adds Brood-War-only entries to
an existing `Catalog` map must audit every *wholesale* enumeration of that map, not just believe
"nothing filters by availability yet" is automatically safe — it's only safe where nothing already
enumerated the map unconditionally before the new entries existed.

## Second standalone fix (same session): centralized the three sites behind `CatalogAvailabilityQuery`

The three fixes above each hand-rolled their own `.filter(reachableUnder(...))`/loop-guard inline,
duplicating the same predicate. Asked whether decider/query code could instead just ask "give me the
planets/buildings for this game" without branching on `Ruleset.broodWar()` itself, two designs were
weighed:

- **Pre-filter `Catalog` itself into a per-ruleset instance at game creation** (`Catalog.forRuleset
  (full, broodWar)`, fed into `Engine`/`CatalogExporter` once per game) — rejected. This would
  reverse `docs/architecture.md §10`/`§11`'s explicit "one ruleset-independent `Catalog` instance,
  no parallel copy" design, and would break the existing `Decider`-level test pattern used
  throughout the suite (one shared full-catalog fixture, `Ruleset` toggled per test) — including
  this milestone's own `aBaseGameGameNeverDrawsABroodWarPlanet`, which proves the *decider* filters
  correctly against a catalog that genuinely still contains the other ruleset's components. A
  pre-filtered catalog couldn't even express that scenario: the Brood War planet wouldn't exist in
  the base-game catalog instance to test against.
- **A shared query helper, `Catalog` unchanged** — adopted. New `engine.catalog.HasAvailability`
  marker interface (`ComponentAvailability availability()`), implemented by `PlanetDef`/
  `BuildingDef`/`UnitDef` and extended by `CardDef`, lets one generic method work across every
  family: `engine.query.CatalogAvailabilityQuery.reachable(Map<K, V extends HasAvailability>,
  boolean broodWar)` (plus a `GameState`-resolving overload) for enumeration sites, and
  `isReachable(HasAvailability, boolean)` (plus its own `GameState` overload) for a single
  already-resolved entry — mirroring `FactionSheetQuery`'s existing "one place that branches on
  `Ruleset.broodWar()`" shape, which does the equivalent job for D2b's whole-sheet revision rather
  than D2a's per-component inclusion/exclusion.

All three call sites (`SetupDecider.drawPlanets`, `ConstructionQuery.unitTypeUnlocked`,
`BuildDecider.classifyBuildingPurchase`) migrated to it; no other behavior change (`./gradlew
verify` green, same 253/253 implemented/tested rule-ID counts as before). `docs/brood-war-plan.md`
§3 Decision D2a records this as the standing pattern: a new call site needing to know which catalog
entries a game can reach calls `CatalogAvailabilityQuery` rather than reading
`.availability().reachableUnder(...)` inline.

## Rule-ID coverage

`RuleCoverageReportTest.IMPLEMENTED_RULES` gained exactly the eight rule IDs the plan's own "Rules:"
line names: `SET-BW-005`, `SET-BW-006`, `SET-BW-007`, `SET-BW-009`, `BLG-BW-095`, `BLG-BW-097`,
`MOB-BW-125`, `UNIT-BW-015`. Total: BG 245/269, BW 8/82, both implemented-and-tested (`./gradlew
ruleCoverage`).

## Verification

`./gradlew verify` green (compile + full suite, 1195 tests + rule-coverage dashboard). Confirmed
zero base-game behavior change: every pre-existing test suite passes unchanged in intent (the
`DeciderTest`/`PlaytestFixtures`/audit-test fixture updates above are additive fixture completions
or ruleset-scoping fixes, not behavior changes to any base-game `Decider`/`Applier`). `Ruleset
.broodWar()` remains unreachable via any real Setup path (`GameState.newGame` has no Brood War
branch yet) — exactly as Finding F2 predicted.

## Next milestone

**BW2** — the resource-token/`Payment` refactor (Decision D8), moved earlier in the revised plan
because three Stage I Leadership/Event-card designs need it immediately once Leadership (BW3) lands.
