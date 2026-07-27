# Gap-fix plan: `UNIT-BG-050` physical component-count limits

Not a numbered milestone from `docs/implementation-plan.md` — this doc records a gap found while
auditing "does anything stop a player from building more workers/bases/units/transports/modules
than the box has physical pieces for?" (base game only; M12/Brood War is a separate milestone and
untouched here). Belongs in the same pre-M12 gap-fix bucket as the other post-M11.6 fixes already
listed in `CLAUDE.md`'s "Current status".

## The gap

`docs/rules.md`'s **`UNIT-BG-050`**: "A player is limited by the number of physical tokens and
figures provided in the game; he can only field as many of a component as exist." Every relevant
catalog record carries the printed number needed to enforce this —

- `WorkerDef.componentCount` (15, every race)
- `TransportDef.componentCount` (7, every race)
- `BaseDef.componentCount` (6, every race)
- `ModuleDef.componentCount` (R&D 3, Supply 4 Terran / 3 Protoss, **Air Support 1** — every race)
- `UnitDef.componentCount` (per unit type, printed per-faction figure count)

— but **none of it is ever read outside its own record declaration.** Confirmed by three
independent checks, none of which should be trusted alone (the audit method note from
`docs/plans/gap-fixes-special-victory-build-limit-plan.md` applies again here — verify against
code, not the dashboard):

1. `grep -rn "componentCount()" src/main src/test` — zero call sites anywhere. The field is
   written to and read from catalog records/serialization only.
2. `RuleId.UNIT_BG_050`/`UNIT_BG_060` are cited exactly once each, inside `RuleId.java` itself —
   which `RuleCoverageReport.MAIN_EXCLUDED_FILES` explicitly excludes from the "implemented" scan
   (`src/main/java/engine/rules/RuleCoverageReport.java`). No decider, query, or rejection cites
   either constant. `build/reports/rule-coverage/coverage.md` shows both as `no | no`.
3. `BuildDecider.decideBuildWorkers`'s own Javadoc says so directly: "Any number may be built, so
   the only refusal paths are the shared Build-frame precondition and an illegal/incorrect
   payment." `decideBuildBase`/`decideBuildTransport`/`decideBuildUnit` likewise check every other
   printed constraint (one base per order/planet, route occupancy, area limits, unit-build limit,
   building unlock) but never a physical supply limit. `BuildDecider.classifyModulePurchase`
   checks `MOD-BG-010`'s combined Faction-Sheet space cap but not `ModuleDef.componentCount` (a
   different, narrower per-type cap the M10.3 plan doc explicitly flagged and deferred: "the
   general physical-component-limit gap... a pre-existing, cross-cutting gap this milestone does
   not adopt").

Concretely, today: a player can build workers past 15, transports past 7, bases past 6, buy a
second "Air Support" module when the whole race only has one token, or build more Marines/
Zerglings/whatever than that faction's printed figure count — all silently accepted.

**`UNIT-BG-060`** ("if depletion tokens run out, substitute any common markers") is **not part of
this gap** and needs no engine work at all — it's an instruction for the physical game's resource-
depletion markers, a different "component" than the five above, and `engine.state.Depletion`
already tracks NONE/PARTIALLY_DEPLETED/FULLY_DEPLETED as pure enum state with no token-supply
concept to run out of. Leave `RuleId.UNIT_BG_060` uncited; do not fold it into this fix.

## Centralized design

New query class **`engine.query.ComponentLimitQuery`** (mirrors `ConstructionQuery`'s existing
role for area/unit-count reads — this is a sibling concern, physical supply rather than board
occupancy, so it gets its own class rather than growing `ConstructionQuery`). Every call site
below — Build, Setup, and every Event-card gift path — reads live counts off `GameState` on demand
(no new tracked/decremented pool field anywhere): a destroyed worker/base/transport/unit simply
stops being counted the moment its `Event.*Destroyed` is folded, so capacity reopens automatically
with no extra plumbing, exactly as it already does for `ConstructionQuery.unitCountInArea`. This
satisfies "counted live from state" and "destruction frees it back up for free" as one and the same
mechanism.

Two shapes of check, split across the two steps below:

- **Step 1 (workers/bases/transports/modules):** each is a flat per-player (or per-player-and-
  module-type) total against one printed number — no board location involved.
- **Step 2 (units):** per-player-**and**-per-unit-type, because `UnitDef.componentCount` is
  printed per unit type, not a race-wide total, and because units are the one component with
  *multiple, structurally different* entry points (ordinary Build, Setup starting forces, and four
  separate Event-card gift/relocation paths) rather than Build's single path.

**Ownership note carried into both steps:** `BaseId`/`TransportId` embed `owner` directly, so "how
many does this player have" is a direct id filter. `UnitId` doesn't — a real gap in its own right,
fixed as a prerequisite in Step 0 below before Step 2's per-unit-type counting depends on it.

---

## Step 0 — give `UnitId` a real, permanent `owner` (prerequisite for Step 2)

### The problem this fixes

Today, `UnitId(UnitDefId type, int index)` carries no owner; current control lives on
`Unit.controller()` instead, documented as mutable "because Mind Control (`KEY-BW-260`) can change
it later." That design has three real costs, found while scoping Step 2:

1. **No BG mechanic ever changes it.** Mind Control is M12/Brood War scope, not implemented and
   not about to be. Modeling `controller` as mutable today buys nothing and only invites the wrong
   question ("counting by controller — is that safe?") into a fix that shouldn't have to answer it.
2. **Index assignment is under-scoped.** Two factions of the same race share unit types (both
   Terran factions build the same `"terran_marine"` `UnitDefId`), and `BuildDecider.nextUnitIndex`/
   `EventCardDecider.mintUnitIds`' own `nextUnitIndex` take `max(index) + 1` filtered only by
   *type*, across **both** factions' tokens at once — unlike `nextBaseIndex`/`nextTransportIndex`,
   which already filter by `.owner().equals(owner)` first. Not a correctness bug (ids stay unique),
   but a real inconsistency with the sibling id types, and it means per-owner unit counting can't be
   a cheap id-only filter the way base/transport counting already is.
3. **Events already work around the gap.** `Event.UnitDestroyed(PlayerId player, UnitId unit)`
   carries a `player` field `Applier.applyUnitDestroyed` never even reads — it exists purely so a
   client can tell whose casualty this is, because `UnitId` alone can't say. That redundancy is a
   symptom of the same missing fact this step adds directly to the id.

### The change

- **`UnitId` becomes `(PlayerId owner, UnitDefId type, int index)`** — same `(owner, index)` shape
  `BaseId`/`TransportId` already use, plus the `type` unique to units. `owner` is a permanent,
  mint-time fact (never mutated), so it belongs on the id per `docs/architecture.md §4`'s own
  ownership convention — the same reasoning that already put `owner` on `BaseId`/`TransportId`.
- **`Unit` drops the `controller` field entirely**, becoming `(UnitId id, PlanetId planet, int
  areaIndex)` — a thin id+location record with nothing duplicated in the value, exactly matching
  `Base`/`Transport`'s existing shape. Every current read of `unit.controller()` becomes
  `unit.id().owner()`.
- **Index assignment becomes per-`(owner, type)`**, matching `nextBaseIndex`/`nextTransportIndex`:
  `nextUnitIndex(state, owner, type)` filters `state.units().keySet()` by both fields before taking
  `max(index) + 1`. Each player's own token sequence for a shared type now starts at 0 independently
  of the other same-race faction's sequence — a real, incidental improvement, not just a rename.
- **No `mindControlledBy` (or any mutable-control field) added now.** When M12 actually needs Mind
  Control, add it then as its own explicit field on `Unit`, e.g. `Optional<PlayerId>
  mindControlledBy` — current controller for legality/targeting becomes the derived read
  `unit.mindControlledBy().orElse(unit.id().owner())`, and anything that only ever wants "whose
  faction color is this piece" (rendering, or any future UI-facing projection) keeps using
  `unit.id().owner()` unconditionally, untouched by whether the unit is currently mind-controlled.
  This is a forward-compatibility property this step buys, not something it needs to implement.

### Blast radius (checked, not assumed)

- **Construction sites** (only 3 in `src/main/java`, all update to pass `owner` positionally):
  `BuildDecider.decideBuildUnit` (`new UnitId(build.unit(), nextUnitIndex(...))` →
  `new UnitId(build.player(), build.unit(), nextUnitIndex(state, build.player(), build.unit()))`),
  `EventCardDecider.mintUnitIds`, `SetupDecider.decidePlaceStartingForces`.
- **`Unit` construction** (4 sites, all appliers): `BuildApplier`, `SetupApplier`,
  `MobilizeApplier`, `RegroupingApplier` — each drops the `controller`/third-argument it currently
  passes.
- **`.controller()` reads** (31 occurrences across 12 main files: `LegalCommandGenerator`,
  `BattleQuery`, `ConstructionQuery`, `OrderPlacementQuery`, `RegroupingQuery`, `WinQuery`,
  `MobilizeApplier`, `BattleDecider`, `BuildDecider`, `Decider`, `EventCardDecider`,
  `MobilizeDecider`) — each becomes `.id().owner()`, a mechanical rename with no logic change,
  since `owner()` and the old `controller()` hold the identical value for every unit that exists
  before this step (nothing today ever made them differ).
- **No record-pattern deconstruction of `UnitId` anywhere** (checked: only `new UnitId(...)`
  construction call sites exist, no `case UnitId(var a, var b)`-style patterns), so adding the third
  component breaks no pattern match, only positional constructor calls.
- **Test fixtures**: ~25 `new UnitId(...)`/`new Unit(...)` call sites in `src/test/java` need the
  same mechanical update — expected, not a design risk.

### Wire/serialization impact

`UnitId`/`Unit` are both part of persisted `GameState` — this is a genuine state-shape change, so
it needs the standard treatment CLAUDE.md already requires for any new state shape: a fresh
serialize→deserialize→equals round-trip test, and a `docs/api-reference.md` update wherever
`UnitId`'s/`Unit`'s wire fields are documented (redacted events, `PlayerView`, any `Event` payload
carrying a bare `UnitId`). Existing golden-replay logs that construct `UnitId`/`Unit` values
directly (not just through commands) will need updating to the new shape; ones that only ever go
through commands/events need no change to the recorded log itself.

**Not done in this step:** ripping the now-redundant `PlayerId` field out of `Event.UnitDestroyed`
(and any sibling event with the same pattern) — that's a real, valid follow-up once `owner()` makes
it derivable, but changing an already-shipped event shape with no functional bug attached is a
separate judgment call, not something this fix should bundle in on the side.

### Tests

- Update every existing test that constructs `UnitId`/`Unit` directly (~25 in `src/test/java`) to
  the new shape — mechanical, no new coverage by itself.
- New/updated serialization round-trip test for both `UnitId` and `Unit`.
- A same-race, two-faction regression test proving per-owner index scoping actually changed: both
  Raynor and Mengsk build a Marine; each gets `index == 0` under its own `owner`, not `0`/`1` under
  a shared counter — the concrete, observable fact Step 0 changes.
- Full `./gradlew verify` pass after the mechanical `.controller()` → `.id().owner()` rename, since
  this step is not expected to change any decided outcome anywhere — a good regression gate before
  Step 1/2's actual new checks land on top.

---

## Step 1 — workers, bases, transports, modules

### Entry points (every site that mints one, confirmed by grep across `src/main/java/engine/reduce/decider/`)

| Component | Command/effect path | Decider method |
|---|---|---|
| Worker | `Command.BuildWorkers` | `BuildDecider.decideBuildWorkers` |
| Worker | Rich Vein event card (`GrantsWorkersAndOptionallyUndepletesArea`) | `EventCardDecider.resolveGrantsWorkersAndOptionallyUndepletesArea` |
| Base | `Command.BuildBase` | `BuildDecider.decideBuildBase` |
| Base | `Command.PlaceBase` (Setup) | `SetupDecider.decidePlaceBase` — **no check needed**, see below |
| Transport | `Command.BuildTransport` | `BuildDecider.decideBuildTransport` |
| Transport | `Command.PlaceStartingForces` (Setup) | `SetupDecider.decidePlaceStartingForces` — **no check needed**, see below |
| Transport | Scouting Party/Air Support/Invasion Preparation/Reinforcements/Flagship/Emergency Rerouting gift (`GainTransportsChoice`) | `EventCardDecider.grantTransports` — **one shared helper**, already the single site both card families funnel through |
| Module | `Command.PurchaseBuildingOrModule` (module branch) | `BuildDecider.classifyModulePurchase` — **already the one shared site**: Base Construction/Brilliant Engineering event cards call this exact method too (per its own Javadoc), so one change covers both a Build-order purchase and a card-funded purchase |

Workers also enter play at Setup (`Command.PlaceStartingForces` grants each player their starting
worker count) and modules never do (no module is pre-built at Setup). Bases/transports/workers at
Setup are **fixed, printed starting-force sizes with no player choice that could ever exceed
`componentCount`** (starting forces are well under 6 bases / 7 transports / 15 workers per faction)
— confirmed by reading `SetupDecider.decidePlaceStartingForces`/`decidePlaceBase` before writing
this table, not assumed. No check is added at either Setup site; a comment at each should say why,
the same way `gap-fixes-special-victory-build-limit-plan.md`'s Part A left `BuildBase`/
`BuildTransport`/`PurchaseBuildingOrModule` untouched with a one-line reason rather than silence.

### New query methods (`ComponentLimitQuery`)

```java
int workersInPlay(Player player);              // workerPool().available() + unavailable() + working().values() sum
int workerComponentLimit(Catalog catalog, Player player);   // catalog.workers().get(player.faction().race()).componentCount()

int basesInPlay(GameState state, PlayerId owner);           // count of state.bases() keys with id.owner().equals(owner)
int baseComponentLimit(Catalog catalog, Player player);

int transportsInPlay(GameState state, PlayerId owner);      // count of state.transports() keys with id.owner().equals(owner)
int transportComponentLimit(Catalog catalog, Player player);

int modulesInPlay(Player player, ModuleType type);          // player.moduleCounts().getOrDefault(type, 0)
int moduleComponentLimit(Catalog catalog, ModuleDefId id);  // catalog.modules().get(id).componentCount()
```

Every `*ComponentLimit` method takes the already-resolved `Player`/`Catalog` rather than a
`PlayerId` + `GameState` — matches how `classifyModulePurchase` and friends already have `Player`
in hand at every call site, no extra lookup needed.

### New `Rejection`s

```java
record WorkerComponentLimitExceeded(int limit, RuleId rule) implements Rejection {}
record BaseComponentLimitExceeded(int limit, RuleId rule) implements Rejection {}
record TransportComponentLimitExceeded(int limit, RuleId rule) implements Rejection {}
record ModuleComponentLimitExceeded(ModuleDefId module, int limit, RuleId rule) implements Rejection {}
```

(`ModuleComponentLimitExceeded` names the module, since a player can be short on one module type
while having room on another; the other three don't need to name the component — there's only one
worker/base/transport type per player.) All four cite `RuleId.UNIT_BG_050`.

### Fix, one call site each

- `BuildDecider.decideBuildWorkers`: after resolving `perWorker`/`totalCost`, before payment
  classification, check `ComponentLimitQuery.workersInPlay(player) + build.count() >
  ComponentLimitQuery.workerComponentLimit(catalog, player)` → `Refused(WorkerComponentLimitExceeded)`.
- `BuildDecider.decideBuildBase`: after the existing `BLD-BG-120`/`130`/`140` checks, before
  payment, check `basesInPlay(state, build.player()) + 1 > baseComponentLimit(...)`.
- `BuildDecider.decideBuildTransport`: after the existing route checks, before payment, check
  `transportsInPlay(state, build.player()) + 1 > transportComponentLimit(...)`.
- `BuildDecider.classifyModulePurchase`: after the existing `MOD-BG-010` space-cap check, add
  `modulesInPlay(player, id.type()) + 1 > moduleComponentLimit(catalog, id)` →
  `Failed(ModuleComponentLimitExceeded)`. Lands in `ModulePurchaseLegality`, so both the ordinary
  Build-order path and the Event-card-funded path get it from this one change.
- `EventCardDecider.resolveGrantsWorkersAndOptionallyUndepletesArea` (Rich Vein): before adding
  `Event.WorkersGrantedByEventCard`, check `workersInPlay(player) + effect.workers() >
  workerComponentLimit(...)`. **Open question to resolve during implementation:** the printed card
  text is presumably not optional/refusable the way a purchase is — confirm from the sourced card
  text whether a worker gift that would exceed the limit is (a) simply capped at whatever room
  remains, or (b) refused/replayed some other way, rather than assuming `Rejection` is even the
  right shape here. Every other gift/purchase path in this plan is a player-issued command that can
  legitimately be refused; this one triggers automatically off event-card resolution, so it may
  need a capping event field instead of a hard refusal. Don't guess — check the card's printed
  wording first.
- `EventCardDecider.grantTransports`: before minting, check `transportsInPlay(state, player) +
  requiredCount > transportComponentLimit(...)` → `Refused(TransportComponentLimitExceeded)` (this
  one *is* a player-issued `EventCardResolution`, so a hard refusal is unambiguous, unlike the Rich
  Vein worker gift above).

### Tests

- New `ComponentLimitQueryTest` (mirroring `WinQueryTest`'s style — direct unit tests of the pure
  counting functions): one case per method, including a destroyed-then-recounted case proving the
  live count drops (build a fixture with N workers/bases/transports/modules, destroy one, recount).
- `DeciderTest`: one refusal case + one at-the-limit-succeeds case per new call site above (7 call
  sites × 2 ≈ 14 new cases), each tagged with `RuleId.UNIT_BG_050`.
- `legalCommands`/`EngineTest` property case: a fixture at each component's cap doesn't offer the
  corresponding Build/gift command as legal.
- Serialization: no new state shape (only new `Rejection` records, which aren't part of
  `GameState`), so no new round-trip test needed.

---

## Step 2 — units

Depends on Step 0 (`UnitId` gaining a real `owner`) — the query below is a pure id-keySet filter
because of it, exactly like `basesInPlay`/`transportsInPlay` in Step 1.

### Entry points

| Path | Decider method | Notes |
|---|---|---|
| `Command.BuildUnit` | `BuildDecider.decideBuildUnit` | Already nets tech-required-unit destroy-cost against the *area* limit; the new check is a second, independent cap (supply, not area) |
| `Command.PlaceStartingForces` (Setup) | `SetupDecider.decidePlaceStartingForces` | Fixed starting-force size — **no check needed**, same reasoning as Step 1's Setup sites, but confirm against the real per-faction starting counts before assuming, since starting units are more numerous than starting bases/transports |
| Scouting Party/Air Support/Invasion Preparation/Reinforcements/Flagship gift (`GainUnitsChoice`) | `EventCardDecider.grantUnits` | Single shared helper both `resolveGainUnits` and `resolveGainUnitsOrTransports` (Invasion Preparation) funnel through |

Tech-required-unit unlocks (Summon Archon, Guardian Aspect) route through `decideBuildUnit`'s
existing destroy-cost branch — they *destroy* existing units of one type and *build* one of
another, so they're already covered by this same call site; no separate handling needed. Spawn
Broodling (`BattleDecider.decideChooseEndOfDestroyUnitsCasualty`) only destroys a unit, never mints
one — confirmed by reading it; not an entry point.

### New query methods

```java
int unitsInPlay(GameState state, PlayerId owner, UnitDefId type);  // count of state.units().keySet() with matching id.owner() and id.type() — no Unit value load needed, mirrors basesInPlay/transportsInPlay
int unitComponentLimit(Catalog catalog, UnitDefId type);           // catalog.units().get(type).componentCount()
```

### New `Rejection`

```java
record UnitComponentLimitExceeded(UnitDefId unit, int limit, RuleId rule) implements Rejection {}
```

Cites `RuleId.UNIT_BG_050`.

### Fix

- `BuildDecider.decideBuildUnit`: add the check after the existing `BLD-BG-110` area-limit check
  (which nets against this same command's own `destroys`), reading occupancy the same "net of this
  command's own destroy-cost" way area-limit already does for tech-required units — a tech-required
  unit destroys units of a *different* type than it builds, so the destroy-cost never reduces the
  *built* type's own in-play count; confirm this reading holds (it should, since destroy-cost and
  build-type are always different `UnitDefId`s for every printed unlock) rather than assuming it
  needs the same net-of adjustment area-limit does.
- `EventCardDecider.grantUnits`: after the existing area-limit check, before minting, check each
  distinct `UnitDefId` in `option.units()`: `unitsInPlay(state, player, gift.unit()) + gift.count() >
  unitComponentLimit(catalog, gift.unit())` → `Refused(UnitComponentLimitExceeded)`.

### Tests

- `ComponentLimitQueryTest`: `unitsInPlay`/`unitComponentLimit` cases, including a
  destroyed-then-recounted case (mirrors Step 1's pattern).
- `DeciderTest`: refusal + at-the-limit-succeeds for `BuildUnit`; same pair for an Event-card unit
  gift (`grantUnits`), tagged `RuleId.UNIT_BG_050`.
- A tech-required-unit regression case: building an Archon/Guardian Aspect at the *High
  Templar*/whatever-it-destroys component limit still succeeds (destroy-cost is a different type,
  doesn't interact with the *built* type's own cap) and building one at the *Archon*/*Guardian
  Aspect* component limit itself is refused.
- `legalCommands`/`EngineTest`: a fixture at a unit type's cap doesn't offer `BuildUnit` (or the
  relevant event-card gift) for that type as legal.

---

## Out of scope for this pass

- **`UNIT-BG-060`** — not applicable to a digital engine at all, see "The gap" above.
- **Buildings** — `BuildingDef` has no `componentCount` field; each race's three building tracks
  are one physical piece each, upgraded in place (level 1→2→3), not a countable pool. Nothing to
  enforce.
- **Mind Control itself (`KEY-BW-260`)** — M12/Brood War scope. Step 0 gives `Unit` room to add its
  own `mindControlledBy`-style field then without disturbing `id().owner()`, but no such field is
  added now and no `Ruleset.broodWar()` branch is put in place speculatively.
- **Removing `Event.UnitDestroyed`'s now-redundant `PlayerId player` field** (and any sibling event
  with the same pattern) — a valid follow-up once Step 0 makes it derivable from `unit.owner()`, but
  changing an already-shipped event shape with no functional bug attached is its own judgment call,
  not bundled into this fix (see Step 0's own "Not done in this step" note).
- **`VAR-BG-*`/`VAR-BW-*` variants** (e.g. Team Play sharing a component pool across teammates,
  if that's even how the physical variant works) — M13, and unconfirmed without sourcing the
  variant rules first.

## Exit

`UNIT-BG-050` goes from a documented-but-uncited catalog field to a real, centrally-implemented
check at every command/effect path that mints a worker, base, transport, module, or unit — proven
by `ComponentLimitQueryTest` plus `DeciderTest`/`EngineTest` cases at each of the ~9 call sites
above, not just a `RuleId` citation. Coverage dashboard should move `UNIT-BG-050` from `no | no` to
`yes | yes` for real this time (verify against the actual call sites per this doc's own audit-method
note, not just the dashboard number). Along the way, `UnitId` gains the same permanent `owner` fact
`BaseId`/`TransportId` already had, `Unit` stops carrying a mutable field for a mechanic (Mind
Control) that doesn't exist yet, and unit-index assignment becomes correctly per-owner — none of
which change any currently-decided outcome, but all of which remove real, load-bearing gaps this
plan's own research surfaced.
