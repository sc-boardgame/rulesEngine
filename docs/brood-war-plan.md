# StarCraft: Brood War — Expansion Implementation Plan

The roadmap for the *Brood War* expansion layer, milestone by milestone. This is a **standalone
companion to `docs/implementation-plan.md`**, not a section of it: the base game's plan (M0–M11)
is finished and closed, and Brood War is large enough — 82 rule IDs, six new subsystems, a second
complete component library — that folding it back in as "M12" would have understated it by an
order of magnitude.

**Relationship to the other docs — unchanged:**

- `docs/rules.md` remains the single source of truth for every rule, base game and expansion
  alike. Brood War rules are already interleaved there, tagged `-BW-`, with explicit
  supersede/replace semantics against the `-BG-` rules they override. **This plan never restates a
  rule as authority — it cites the ID.**
- `docs/architecture.md` remains the engine's design. Brood War adds state shapes and handlers; it
  does not fork the architecture. `§7`/`§8`'s `Ruleset` gating is the mechanism this whole plan
  leans on, and this is where that day-one bet finally gets paid.
- `docs/implementation-plan.md` keeps M0–M11 (the base game) and M12 (base-game variants —
  `VAR-BG-*` only). Its old "M12 — Brood War layer" section is **deleted**, replaced by this file;
  the `VAR-BW-*`/`SCEN-BW-*` half of its old M13 moves here too (BW10/BW11).
- `docs/api-reference.md` remains the client/UI contract and is updated in the same commit as any
  contract change, exactly as during the base game.
- Per-milestone detailed records go in `docs/plans/bw<n>-*.md`, following the existing
  `docs/plans/m<n>-*.md` convention (`docs/workflow.md`, "Closing out a milestone").

Milestones here are numbered **BW1…BW12** rather than continuing the `M` sequence, so a bare
number is never ambiguous about which plan it belongs to.

---

## 1. What Brood War actually is, mechanically

Six things, in rough order of how deeply they cut into the existing engine:

1. **A second component library.** New units, planets, buildings, modules, Combat/Technology
   cards, Event cards, Resource cards, order tokens — *plus* replacement Faction Sheets that
   restate printed per-faction numbers, *plus* an explicit removal list of core components that
   leave the game (`SET-BW-006`/`007`). Brood War is not purely additive.
2. **Leadership cards** (`LEAD-BW-*`) — a new card family, chosen simultaneously and secretly at
   three points in a game, that now owns two facts the core Faction Sheet used to print: a
   player's starting units (`LEAD-BW-060`, `GAL-BW-145`) and his access to a Special Victory at
   all (`LEAD-BW-070`, `WIN-BW-045`). This makes Leadership a **Setup blocker**, not an optional
   extra: no Brood War game can place starting forces without it.
3. **New board vocabulary** — ground-only/flying-only unit-limit areas (`UNIT-BW-015`/`017`),
   strategic areas (`SPO-BW-037`), and installations (`INST-BW-*`), a base-like token that
   controls an area but yields no resources.
4. **Two reworked order systems** — the Special Order Pool replaces the R&D-module placement gate
   entirely (`SPO-BW-025`/`035`/`037`, superseding `SPO-BG-020`/`030` and `PLAN-BG-070`), and the
   **Defend order** (`DEF-BW-*`) introduces the first order resolved during the *Planning* Phase,
   never stacked, never revealed.
5. **New combat vocabulary** — three modules (`MOD-BW-110`…`140`), five keywords
   (`KEY-BW-240`…`280`), and guard tokens (`BTL-BW-035`). Mind Control (`KEY-BW-260`) is the one
   rule in the whole expansion that changes a *core state invariant*: a unit can be controlled by
   someone other than its owner.
6. **Heroes, optional rules, and game modes** — `HERO-BW-*` (a marked unit granted by a Stage II
   Leadership card), `VAR-BW-150`…`210`, `SCEN-BW-*`.

What Brood War notably does **not** do: it doesn't change the phase structure (`RND-BG-020`), the
battle's nine steps (`BTL-BG-010`), the Build order's three sub-steps (`BLD-BG-020`), resource
harvesting/force mining (`RES-BG-*`), or conquest scoring. The spine holds.

---

## 2. Scope

**In scope: all 82 `-BW-` rule IDs**, i.e. every rule in `docs/rules.md` whose `SRC` segment is
`BW`, plus every `-BG-` rule those supersede (both branches must keep working — see §3, D1).

**Out of scope, permanently:**

- **Individual scenario content** (Brood War pp. 13–16). `docs/rules.md`'s own scope note already
  excludes these — they're image-only pages of per-scenario setup. BW11 implements the
  `SCEN-BW-*` *framework* only, and a scenario becomes a data file a future milestone (or a user)
  supplies.
- **`VAR-BG-*`** (base-game Team Play, Galactic Conquest) — those stay in
  `docs/implementation-plan.md`'s M12. `VAR-BW-200` Survival and `SCEN-BW-060` both *reference*
  Team Play, so BW11 depends on that milestone landing first, or on Team Play being stubbed.

**Deliberately deferred within this plan** (see each milestone's exit criterion): nothing. Every
`-BW-` ID has a named home below.

---

## 3. Cross-cutting decisions locked in

These are decided once here and upheld by every milestone, exactly as
`docs/implementation-plan.md §2` does for the base game.

### D1 — `Ruleset.broodWar` gates behavior; both branches stay tested

`Ruleset.broodWar` is currently read at exactly **one** call site in the whole engine
(`PlanningDecider`'s `SPO-BG-020` special-order gate). Every base-game milestone honored the
"gate on `Ruleset`, don't hard-code" convention in *shape* without ever exercising it. Brood War
is where that bet pays off or doesn't.

The standing rule for this plan: **every superseded `-BG-` rule keeps its implementation and its
tests.** A supersession is a branch, never a replacement. Concretely, each superseded pair gets:

- one `Decider` test per branch, each citing its own `RuleId` constant (so the coverage dashboard
  shows both `SPO-BG-020` and `SPO-BW-025` as `yes | yes`);
- a golden replay per ruleset wherever the pair changes a whole-phase flow (Setup, Regrouping).

The superseded pairs, for reference: `SET-BG-060`→`SET-BW-065`, `GAL-BG-140`→`GAL-BW-145`,
`PLAN-BG-070`+`SPO-BG-020`+`SPO-BG-030`→`SPO-BW-025`/`035`, `REGR-BG-010`→`REGR-BW-015`.

### D2 — Component availability is per-component metadata; *revisions* are a per-ruleset overlay

`docs/architecture.md §11` fixes the `Catalog` as ruleset-independent: it holds the full physical
component library and never shrinks or forks. `SET-BW-006`/`007`/`009` don't threaten that — they
just mean a component knows which rulesets it's legal in.

**D2a — availability.** `CardDef`, `BuildingDef`, `ModuleDef`, `PlanetDef`, `EventCardDef`,
`UnitDef`, and the new `LeadershipCardDef`/`InstallationDef` each carry an availability marker:

```java
public enum ComponentAvailability { BASE_ONLY, BOTH, BROOD_WAR_ONLY }
```

Setup filters by it when assembling decks, token piles, and the planet pool. `CatalogExporter`
exports the field verbatim and still exports everything — a client fetches one library and learns
which pieces a given match uses from the match's own `Ruleset`.

**D2b — revision.** `SET-BW-008` is a *restatement*, not an add/remove: the Brood War Faction
Sheet reprints a faction's unit statistics, module spaces, order-token counts, and (under
`LEAD-BW-060`) drops starting units and the special-victory objective entirely. Availability
metadata can't express "the same Marine, restatted."

So the per-faction printed numbers currently scattered across seven `Catalog` fields
(`normalOrderTokenCounts`, `specialOrderTokenCounts`, `combatCardHandLimit`, `startingUnits`,
`startingWorkers`, `startingTransports`, `moduleSpaceLimit`) consolidate into one
`FactionSheetDef`, keyed by `(Faction, RuleSource)` — modelling `SET-BW-008`'s "the Brood War
sheets replace the core sheets" as literally one swap of one record. Per-unit stat revisions ride
the same mechanism: `UnitDef` keeps one id per physical figure (so `UnitIconSet` and every
Combat-card icon match stay unambiguous) and carries an optional Brood War stat overlay resolved
by a single accessor.

**Why not a filtered `Catalog` view per ruleset:** it would touch every `Catalog catalog`
parameter in the engine (~every `Decider`/`query` signature) to solve a problem that lives at
about a dozen real read sites. Ruleset-aware accessors on `Catalog` are the smaller change and
keep the exported aggregate identical.

### D3 — Simultaneous secret choice is stored-and-redacted, not committed-and-revealed

`docs/architecture.md §5` deferred a "commit/reveal primitive" to Brood War on the grounds that
`LEAD-BW-020` is its only genuine consumer. Implemented as: a player's chosen `LeadershipCardId`
is written into the pending-choice frame as it is committed; `EventRedactor`/`PlayerView` hide
other players' entries until the roster is full; one reveal event then resolves them in seating
order (`LEAD-BW-040`). No cryptographic commitment — the engine is the authority, so a
stored-but-redacted choice is already unforgeable, and the existing redaction layer is exactly
the mechanism `docs/architecture.md §6` built for this. `SET-BW-075` and `REGR-BW-107` share the
one implementation.

### D4 — Cloaking, Sacrifice and Collateral Damage are printed unit properties; vehicle chosen per trait

`KEY-BW-250` says a unit "that lists Cloaking on its Faction Sheet" always has it;
`KEY-BW-280`'s Sacrifice and `KEY-BW-240`'s Collateral Damage read the same way. These are the
same category as `UnitDef.assist` — printed component data next to a unit's combat stats, not
something a card grants — but this revision (superseding the original plain-boolean-only version
of this decision) splits the *vehicle* per trait rather than mandating one shape for all three,
following the precedent the base game's own Science Vessel gap-fix established
(`docs/plans/gap-fix-detector-innate-unit-ability-plan.md`): Terran's Science Vessel needed exactly
this "printed, unconditional, unit-intrinsic trait" treatment for `KEY-BG-040` Detector, and since
Detector already had (and still has) a real `Ability`/`HookPoint` shape and consumer — Cloaking
being the same kind of "cancel/grant a keyword for the skirmish" mechanic as Detector — that fix
added `UnitDef.abilities: PVector<Ability.Innate>`, a marker sub-interface of `Ability` narrowing
which variants may be attached directly to a unit type, folded by `BattleDecider
.activeAbilitiesFor` into the same pooled, `HookPoint`-classified list a card/module grant already
contributes to. **Cloaking (`KEY-BW-250`) should use the same vehicle**: extend `Ability.Innate`'s
`permits` list with a `GrantsCloaking`-shaped variant (the existing `GrantsCloaking(UnitIconSet
targets)` already fits, or a zero-arg sibling if an innate grant turns out not to need a `targets`
field) — no new decider plumbing, `isCloakedAndUndetected` already reads whatever `activeAbilitiesFor`
pools.

Sacrifice (`KEY-BW-280`) and Collateral Damage (`KEY-BW-240`) are a different case: they fire at
`BTL-BG-210`'s Resolve Skirmishes timing, not skirmish value/keyword computation, and no existing
`Ability`/`HookPoint` shape covers that timing today. Whether they get a new `Ability.Innate`
variant (extending the vehicle) or a plain `boolean` field (the original, narrower version of this
decision) is left an open call for BW7 itself — pick whichever the timing actually needs once it's
built, rather than deciding it here in the abstract.

This split is the explicit lesson of two gap-fixes read together:
`docs/plans/gap-fix-assist-printed-unit-property-plan.md` (Assist was modelled backwards as a
card-granted ability for three milestones because the transcription source lacked a column — the
"never a real grant" bug a plain boolean fixes) and the Science Vessel Detector gap-fix above (an
`Ability`-shaped trait that already flows through a real, exercised pipeline is *not* the same bug —
reusing that pipeline via a narrowed `Ability.Innate` slot is sound, not a repeat of Assist's
mistake). The `cloaking` column lands with the data (BW1) either way; `sacrifice`/
`collateral_damage` land as whatever field shape BW7 settles on.

### D5 — Mind Control: `controller` returns to `Unit`, `owner` stays on `UnitId`

`UnitId` bakes `(owner, type, index)` as a permanent mint-time identity — the component-limit
gap-fix deliberately dropped `Unit.controller` at the time, noting "a future Mind Control field
belongs on `Unit` when M12 actually needs it." It now does.

Shape: `Unit` gains `Optional<PlayerId> mindControlledBy`. `id.owner()` stays the original owner,
which is exactly what `KEY-BW-260`'s "uses the top card of its **original** owner's Combat deck"
and `ComponentLimitQuery`'s physical-piece counting both need; a new `UnitQuery.controllerOf`
returns `mindControlledBy.orElse(id.owner())` and becomes the reading every *control*-flavored
rule uses — `CORE-BG-030` area control, `UNIT-BG-010` area limits, `REGR-BG-020`'s enemy-unit
test, `WIN-BG-090` elimination. Auditing those call sites is a first-class task of BW7, not a
side effect.

### D6 — "Executes as a special order" is a query, never a mutation

`SPO-BW-037` lets a player treat *every* order he executes on a planet with a strategic area he
controls as a special order. `OrderId.special` is part of the physical token's identity and must
not be rewritten. So a new `SpecialOrderQuery.executesAsSpecial(state, catalog, order)` —
`order.special() || controlsStrategicAreaOn(order.planet())` — becomes the single reading, and
every `SPO-BG-050`…`110` capability site switches from `order.special()` to it.

### D7 — The Defend order spends a placement turn but is never an `Order` entity

`DEF-BW-010`/`040`: the token is placed face-up, resolved immediately, and returned to the unused
pile in the same breath — it never sits in an order stack, is never revealed, and no `Order`
record ever persists. Modelling it as `OrderType.DEFEND` would push a face-down/reveal/stack
lifecycle onto something that has none, and would leak into `RedactedOrder`, `ExecutionTurnQuery`,
and every stack-walking query.

**It does, however, consume one of `PLAN-BG-010`'s four orders** (owner-confirmed interpretation
— see `docs/rules.md`'s `PLAN-BW-055` note). So a Defend order is a *placement turn* in
`Frame.PlanningFrame.pending`'s cycle that happens to resolve immediately instead of leaving a
face-down token behind: the player consumes his turn, moves units, drops a guard token, and the
cycle advances exactly as it would after an ordinary `Command.PlaceOrder`. A player who spends
all four turns on Defend orders would place no ordinary orders at all — except that `DEF-BW-050`
caps him at one per Planning Phase.

Shape: a Planning-Phase `Command.UseDefendOrder`, a once-per-phase flag on `Frame.PlanningFrame`
(`DEF-BW-050`), and a new `GuardToken` entity as the only persistent footprint. `PLAN-BG-015`'s
per-type token counts gain a Defend entry via `FactionSheetDef` (D2b).

### D8 — Resource tokens make payment a record, not a raw map

`RES-BW-105` lets a player discard a mineral/gas token to shave one resource off *any* cost. Every
paying command today carries a bare `Map<ResourceCardId, Integer> payment` — seven commands
(`BuildWorkers`, `BuildTransport`, `BuildUnit`, `BuildBase`, `PurchaseBuildingOrModule`,
`PurchaseTechnology`, `UseStartOfBattleAbility`, `UseIndustrialStrategy`). Rather than bolting a
parallel `Map<ResourceType, Integer> tokenPayment` onto each, the map becomes one
`engine.command.Payment(Map<ResourceCardId,Integer> workers, Map<ResourceType,Integer> tokens)`
record, threaded through `ResourcePaymentQuery`/`ResourcePaymentApplier` once.

This is a **wire-contract break** across seven commands — the largest single client-visible change
in the expansion. It is done once, early (BW8), rather than incrementally.

### D9 — Per-area printed data consolidates into `AreaDef`

`PlanetDef` currently carries two index-aligned `List`s (`conquestPointValues`,
`unitLimitPerArea`). `UNIT-BW-015` adds a per-area unit-*type* restriction and `SPO-BW-037` adds a
strategic-area flag, which would make four parallel lists indexed by the same `areaIndex`. They
become one:

```java
public record AreaDef(int unitLimit, AreaRestriction restriction, boolean strategic, int conquestPoints) {}
public enum AreaRestriction { ANY, GROUND_ONLY, FLYING_ONLY }
```

`PlanetDef.areas()` replaces `areaCount`/`conquestPointValues`/`unitLimitPerArea`. This is a
base-game shape refactor with no base-game behavior change (every base-game area is
`ANY`/non-strategic), and it lands in BW1 before anything reads the new fields.

### D10 — One step enum per phase; the ruleset selects the traversal

`REGR-BW-015` inserts an eleventh step and renumbers the rest. `RegroupingStep` gains one value,
`CHOOSE_LEADERSHIP_CARDS`, positioned between `RETRIEVE_WORKERS` and `GAIN_CONQUEST_POINTS`; the
base-game path skips it (`RegroupingDecider`'s step-advance consults `Ruleset`). No second enum,
no renumbering of the other nine — they are symbolic, so `REGR-BW-015`'s "shift up by one step
number" is purely a documentation fact, not a code change. `SetupStep` gains
`CHOOSE_STAGE_I_LEADERSHIP_CARDS` (`SET-BW-075`) on the same principle.

---

## 4. Codebase findings that drive the plan

Established by reading the current tree, not assumed.

**F1 — the BG/BW gating bet is currently untested.** One call site (above). Every other "gate on
`Ruleset`" claim in the codebase is aspirational. Expect the first two milestones to surface
places where a base-game assumption was hard-coded after all; budget for it rather than treating
each as a surprise.

**F2 — `Ruleset.broodWar == true` is not currently reachable for a real game.** `Command`
has no way to set it (it's a `GameState.newGame` parameter), and `SetupDecider` has no BW branch.
BW2's exit criterion is precisely "it now is."

**F3 — `BuildingDef.unlocksUnit` is singular.** `BLG-BW-095`'s whole content is that a Brood War
building level can show more than one unit image. `PVector<UnitDefId> unlocksUnits` plus a
one-line change in `ConstructionQuery.unitTypeUnlocked`.

**F4 — the Brood War removal list deletes both `TechRequiredUnitUnlock` carriers, and BW replaces
them.** `SET-BW-006`'s list removes Protoss *Summon Archon* and Zerg *Guardian Aspect* — precisely
the two Technology cards that carry `BLG-BG-070`/`080`/`090`'s tech-required-unit unlocks (M10.1).
Owner-confirmed: Brood War Technology cards reintroduce the mechanic with new carriers, enabling
the summoning of a **Dark Archon**, a **Destroyer**, and a **Devourer**. So `TechRequiredUnitUnlock`
(M10.1's structured catalog field) survives the expansion unchanged in shape and gains new
instances in BW1's data; `BLG-BG-070`/`080`/`090` keep a carrier under both rulesets, and
`BLG-BG-080`'s base-less construction path sits alongside `INST-BW-050`'s Infested Command Center
as the expansion's two ways to build without a base.

**F5 — the removal list also deletes Terran Combat 17/18,** the only carriers of
`KEY-BG-290`/`Ability.MovesWorkerToUnavailablePool` (a gap-fix landed only weeks ago). Under BW
that ability likewise has no carrier unless a BW card reintroduces it. The `Ability` variant stays
regardless — it is correct base-game behavior.

**F6 — Move Units is reachable only from an `ExecutionFrame`.** `MobilizeFrame` carries no
`player` field by design ("this frame's lifetime is bounded within one player's turn, so read the
enclosing `ExecutionFrame.current`"). `DEF-BW-030` needs the *same* movement machinery during the
**Planning** Phase, where no `ExecutionFrame` exists. Either `MobilizeFrame` grows an explicit
owner or a sibling frame does; BW5 decides, but the coupling is real and is the single largest
piece of surgery the Defend order requires.

**F7 — `HookPoint.ON_CARD_DISCARDED` already exists** with one consumer
(`Ability.ReturnsToTechnologyDeck`, `KEY-BG-120`). `KEY-BW-270` Recharge is a second consumer of
exactly that seam — the hook system needs no new point, only a new `Ability` variant plus
once-per-Action-Phase tracking. That tracking's natural home is `Frame.ExecutionFrame`: it is
constructed fresh each Execution Phase and discarded at its end, so "remove the depletion token at
the end of the Action Phase" holds by construction rather than by an explicit clearing step.

**F8 — installations force an audit of every "controls an area" reading.** `INST-BW-030` makes an
installation-only area controlled by its owner. The queries that judge control or enemy presence —
`ConstructionQuery.isEnemyArea` / `hasEnemyUnitInArea`, `RegroupingQuery` (conquest points,
Resource-card gain/loss), `WinQuery.isEliminated`, `MobilizeDecider.decideDestination` — were all
written against "units and/or bases" and each needs an explicit, individually-justified decision
about installations. Note in particular that `WIN-BG-090` elimination counts *bases and units*, so
an installation-only player is still eliminated; that is a deliberate answer, not an oversight.

**F9 — `Skirmish`/`BattleFrame` already have the seams the new modules need.** `BTL-BW-065`'s
defensive-module unit switch is a new Step-5 command over the existing `skirmishes` vector, and
its front-line targeting restriction reuses `GVF-BG-*` logic verbatim.
`Frame.BattleFrame.battleWideBonus` (M11.1's Flawless Defense/Attack Plan) is the exact shape
`BTL-BW-035`'s guard-token +2 health needs, including `DEF-BW-060`'s "may not be combined with any
other health-bonus ability" — which the existing single-entry-per-side map already enforces
structurally.

**F10 — `Catalog.specialVictoryObjectives` is keyed by `Faction`,** with Aldaris carrying no
entry. Under `WIN-BW-045`/`LEAD-BW-070` the objective moves onto a Stage I Leadership card, so the
gate becomes "does this player hold his faction's Special-Victory-trait Leadership card in play,"
and the objective data hangs off `LeadershipCardDef`. The base-game map stays, unchanged, for
base-game play.

---

## 5. The data manifest

**Data lands first (BW1), supplied by the repo owner.** Confirmed: everything below will exist
before implementation starts, so nothing downstream is fixture-guessed and no milestone stubs a
card. **Format is the supplier's choice** — CSV, ODS, JSON, or transcribed images — and BW1's
first task is agreeing the ingest shape against whatever arrives, then transcribing it into
`docs/data/` in the style the base game already uses. The table below is therefore a *content*
checklist, not a file-layout mandate; the suggested files are only a starting point.

| # | Content required | Suggested home | Feeds |
|---|------------------|----------------|-------|
| 1 | New units (Medic, Valkyrie, Corsair, Dark Templar, Dark Archon, Lurker, Devourer, Destroyer, Infested Terran) with full combat stats; the printed `cloaking`/`sacrifice`/`collateral_damage` traits for every unit; Brood War-revised stats for existing units; a `BG`/`BW` source marker | `units.csv` (extend) | `SET-BW-008`, `KEY-BW-240`/`250`/`280`, D2b, D4 |
| 2 | Brood War planets: areas with per-area unit limit, ground/flying/any restriction, strategic-area flag, conquest points; source marker | `planets.csv` (extend) | `UNIT-BW-015`/`017`, `SPO-BW-037`, `MOB-BW-125`, D9 |
| 3 | Brood War Faction Sheets, per faction: order-token counts by type incl. Defend, module spaces, Combat-card hand limit, starting workers/transports, building tracks | `faction_sheets.csv` (new) | `SET-BW-008`, `PLAN-BG-015`, `MOD-BG-010`, D2b |
| 4 | Buildings per `(race, track, level)`: cost, the **list** of units each level unlocks, source marker; incl. Protoss Robotics Bay II and the `SET-BW-007` removals | `buildings.csv` (new) | `BLG-BW-095`/`097`, `SET-BW-007`, F3 |
| 5 | Defensive/Assist/Offensive module gas costs per race | `modules.csv` (new) | `MOD-BW-110`…`140` |
| 6 | Brood War Combat + Technology cards per faction with full printed text — **including the new tech-required-unit unlocks for Dark Archon / Destroyer / Devourer** (F4) — plus an explicit removed-under-BW marker on the core cards `SET-BW-006` names | `*_combat_cards.ods` / `*_tech_cards.ods` (extend) | `SET-BW-006`, D2a, F4, BW9 |
| 7 | Brood War Event cards with printed text; `SET-BW-065`'s removal counts per player count | `event_cards.ods` (extend) | `SET-BW-009`, `SET-BW-065` |
| 8 | Leadership cards, per faction × stage: name, traits (`SPECIAL_VICTORY`, `HERO`, `PLACE_IN_PLAY_AREA`), full printed text, the Stage I **starting unit roster**, and the special-victory objective text on the SV-trait cards | `leadership_cards.*` (new) | `LEAD-BW-*`, `GAL-BW-145`, `WIN-BW-045`, `HERO-BW-*` |
| 9 | The four installations, with component counts **and the printed rules text for the Cerebrate, Overmind and Warp Gate** — which `INST-BW-040` puts on their Leadership card or scenario rather than in the rulebook | `installations.*` (new) | `INST-BW-040`/`050` |
| 10 | Brood War Resource cards | `resource_cards` (extend) | `SET-BW-009` |

**Why this list is load-bearing:** `docs/rules.md`'s own scope notes exclude items 1, 3, 4 and 9
as component data unobtainable from the rulebook text — they are exactly the gaps that produced
the Assist modelling error (§7). BW1 does not begin until they are in hand.

---

## 6. Milestones

Each milestone ends feature-complete and tested for its scope, with rule-ID coverage as the
objective metric — the same bar every base-game milestone met.

### BW1 — Component data & catalog schema

**Goal:** the full Brood War component library is real catalog data, and every schema change the
expansion needs is in place *before* any handler reads it.

- Transcribe §5's data manifest (repo owner) and ingest it.
- `ComponentAvailability` on every component family (D2a); `FactionSheetDef` consolidation and
  the per-unit Brood War stat overlay (D2b).
- `AreaDef`/`AreaRestriction` replacing `PlanetDef`'s parallel lists (D9) — a base-game refactor
  with no base-game behavior change.
- `BuildingDef.unlocksUnits` (F3); new `UnitDef` trait columns (D4); `ModuleType` gains
  `DEFENSIVE`, `ASSIST`, `OFFENSIVE`; `InstallationDef`/`LeadershipCardDef` catalog types.
- `CatalogExporter` schema bump; `docs/api-reference.md`'s `Catalog` section updated.

**Rules:** `SET-BW-005`/`006`/`007`/`009` (data half), `BLG-BW-095`/`097`, `MOB-BW-125` (proven a
no-op — large planets need no movement rule), plus the data half of `UNIT-BW-015`.

**Exit:** `./gradlew verify` green with zero behavior change to base-game play; the exported
catalog contains the complete BG+BW library, each component marked with its availability; a round
-trip test proves every new catalog shape serializes.

### BW2 — Ruleset activation: Leadership cards & the Brood War Setup path

**Goal:** a Brood War game can be created, set up, and reach its first Planning Phase. This is the
expansion's walking skeleton, and Leadership has to be in it because `GAL-BW-145` cannot resolve
without a Stage I card.

- The Leadership subsystem's *framework*: `LeadershipCardId`, per-faction decks, `Player`
  leadership state, the simultaneous hidden choice (D3), stage derivation from the Event deck,
  and `LEAD-BW-040`'s clockwise resolution order. Individual card *effects* are BW9 — this
  milestone authors only the two effects Setup itself needs (`LEAD-BW-060` starting units and the
  `SPECIAL_VICTORY` trait).
- `SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS` (`SET-BW-075`); `RegroupingStep
  .CHOOSE_LEADERSHIP_CARDS` (`REGR-BW-107`) and the eleven-step traversal (`REGR-BW-015`, D10).
- BW deck/token assembly filtered by availability (`SET-BW-006`/`007`/`009`), `SET-BW-065`'s
  removal counts, `SET-BW-008`'s Faction Sheet swap wired through `FactionSheetDef`.
- `WIN-BW-045`: Special Victory gated on holding the SV-trait card.

**Rules:** `SET-BW-008`/`065`/`075`, `GAL-BW-145`, `LEAD-BW-010`…`090`, `REGR-BW-015`/`107`,
`WIN-BW-045`.

**Exit:** a golden replay drives a full Brood War game from `newGame` through Setup and one
complete round (Planning → Execution → eleven-step Regrouping), with no BW subsystem beyond
Leadership in play; the base-game golden replays are byte-identical to before.

### BW3 — The Brood War board: unit-limit areas & installations

**Goal:** the new board vocabulary, and the control-semantics audit it forces.

- `UNIT-BW-015`: ground-only/flying-only areas enforced at every entry point — movement,
  transport, construction, starting-force placement, retreat/withdrawal destinations,
  Event-card unit gifts, hero placement (BW8 consumes this).
- `UNIT-BW-017`: bases and installations barred from flying areas, including Terran Liftoff's
  destination.
- `INST-BW-010`…`050`: the `Installation` entity, one-base-or-one-installation-per-area, the
  control semantics of `INST-BW-030`, destruction alongside bases (`REGR-BW-025`), and the
  Infested Command Center's base-less Infested Terran construction (`INST-BW-050`).
- **F8's audit:** every "controls an area" / "enemy present" query re-derived with installations in
  the picture, each decision written down with its rule citation.

**Rules:** `UNIT-BW-015`/`017`, `INST-BW-010`…`050`, `REGR-BW-025`.

**Exit:** a battle, a Regrouping cascade, and a conquest-point tally all behave correctly on a
board holding installations and restricted areas; `WIN-BG-090` elimination is explicitly tested
against an installation-only player.

### BW4 — Special orders reworked: the Special Order Pool & strategic areas

**Goal:** replace the base game's R&D-module placement gate with the pool.

- `SPO-BW-025` supersedes `SPO-BG-020`/`SPO-BG-030`/`PLAN-BG-070`: any number of gold tokens may
  be *placed*; execution is what's gated.
- `SPO-BW-035`: `Player.specialOrderPool`, the reveal-time execute-or-Event-card choice
  (`EXEC-BW-055`), the `R&D modules + strategic areas controlled` allowance, and the pool's
  return at Regrouping step 4 (`REGR-BW-105`).
- `SPO-BW-037`: strategic areas, via D6's `executesAsSpecial` query, plus the "returned directly
  to unused orders" exemption.

**Rules:** `SPO-BW-025`/`035`/`037`, `EXEC-BW-055`, `REGR-BW-105`.

**Exit:** a Brood War round in which a player places three gold orders in round 1, executes none
(empty pool, no modules), and takes the Event-card option for each; and a later round in which a
strategic area upgrades an ordinary Build order into a special one without consuming the pool.

### BW5 — The Defend order & guard tokens

**Goal:** the first order resolved during the Planning Phase.

- `Command.UseDefendOrder` (D7): a Planning-Phase placement that spends one of the player's four
  order turns and resolves immediately, the `PLAN-BW-055` stacking exception, `DEF-BW-050`'s
  once-per-phase flag, and the Event-card-option prohibition.
- `DEF-BW-030`'s embedded Move Units step — **F6's surgery**: making the Mobilize movement
  machinery reachable outside an `ExecutionFrame`, with `MOB-BG-030`/`040`'s rules intact and
  `MOB-BG-060`'s enemy-area clause structurally unreachable (the target area is friendly by
  `DEF-BW-020`).
- `GuardToken` entity, `DEF-BW-070`'s loss-of-control discard, and `BTL-BW-035`/`DEF-BW-060`'s
  +2-health start-of-battle option riding `BattleFrame.battleWideBonus` (F9).

**Rules:** `DEF-BW-010`…`070`, `PLAN-BW-055`, `BTL-BW-035`.

**Exit:** a Planning Phase in which a player resolves a Defend order, transports units in, and
places a guard token; a later battle in that area where discarding the token grants +2 health in
every skirmish and is refused in combination with a second health bonus.

### BW6 — The new modules

**Goal:** `MOD-BW-110`'s three new module types, each with a real effect.

- `MOD-BW-120` Defensive: the Step-5 post-match-up unit switch (`BTL-BW-065`), with the
  front-line targeting restriction and the assist-unit exclusion.
- `MOD-BW-130` Assist: assist units exempted from area unit limits, both statically and when
  attacking (`UNIT-BG-010`, `MOB-BG-090`).
- `MOD-BW-140` Offensive + `MOB-BW-135`: transport-destroying evasion of Limited Orbital Defense,
  overriding `MOD-BG-060` for that player and destroying *each* transport used.

**Rules:** `MOD-BW-110`…`140`, `BTL-BW-065`, `MOB-BW-135`.

**Exit:** each module measurably changes the rule it governs, with the base-game behavior
unchanged when the module isn't built.

### BW7 — The new combat keywords

**Goal:** `KEY-BW-240`…`280` and the state-invariant change Mind Control forces.

- `KEY-BW-250` Cloaking as a printed unit trait feeding the existing `KEY-BG-020`/`030`
  withdrawal machinery (D4).
- `KEY-BW-280` Sacrifice and `KEY-BW-240` Collateral Damage at `BTL-BW-205`'s Resolve-Skirmishes
  timing, including Collateral Damage's three-way choice (enemy base / installation / all workers
  in the area) and its "triggers even if the unit later retreats" clause.
- `KEY-BW-260` Mind Control: D5's `Unit.mindControlledBy`, the `UnitQuery.controllerOf` audit
  across every control-flavored rule, the two-unit cap per Protoss faction, the original-owner
  Combat-deck draw, and `HERO-BW-070` immunity (asserted here, satisfied in BW8).
- `KEY-BW-270` Recharge on the existing `ON_CARD_DISCARDED` hook, with per-Action-Phase tracking
  on `Frame.ExecutionFrame` (F7).

**Rules:** `KEY-BW-240`…`280`, `BTL-BW-205`.

**Exit:** each keyword has a `Decider` test per branch and an `Applier` fold test; a
mind-controlled unit is proven to count for its controller in area control and for its owner in
component limits, and to draw from its owner's deck.

### BW8 — Heroes & resource tokens

**Goal:** the last two mechanical subsystems, both small but both cross-cutting.

- `HERO-BW-010`…`070`: hero tokens on ordinary figures, gained from Stage II Leadership cards,
  legal-placement failure (`HERO-BW-040`), the destroy-a-friendly-unit fallback (`HERO-BW-050`),
  splash immunity (`HERO-BW-060`) as a constraint on `KEY-BG-190`'s casualty choice, and
  Mind-Control/destroy-ability immunity (`HERO-BW-070`).
- `RES-BW-105` resource tokens and **D8's `Payment` record refactor** across all seven paying
  commands, `ResourcePaymentQuery`, `LegalCommandGenerator`'s payment enumeration, and
  `docs/api-reference.md`.

**Rules:** `HERO-BW-010`…`070`, `RES-BW-105`.

**Exit:** a hero survives a splash resolution that destroys a non-hero beside it and is refused as
a Mind Control target; a purchase pays partly in tokens and partly in workers, and
`legalCommands` offers the token-assisted payment.

### BW9 — Brood War card content

**Goal:** every printed Brood War card has typed effect data — the expansion's analogue of
M9 + M11, and the milestone most likely to need sub-milestones of its own.

- **BW9.1** — Combat and Technology cards for all six factions (`SET-BW-006`'s two-extra-per-deck
  count is the completeness check), authored onto M9's `Ability` hierarchy, extending it only
  where a printed text genuinely has no existing variant.
- **BW9.2** — Leadership card effects, all three stages, onto the framework BW2 built. Expect a
  new `LeadershipCardEffect` hierarchy in the mould of M11's `EventCardEffect` — read at each
  overridden rule's own call site rather than through the hook system, per M11's own finding.
  This is also where the **Cerebrate, Overmind and Warp Gate** installations get their behavior:
  `INST-BW-040` puts their rules on a Leadership card, not in the rulebook, so BW3 builds the
  installation *entity* and these three get their effects here (data manifest item 9).
- **BW9.3** — Brood War Event cards (`SET-BW-009`), authored onto M11's existing
  `EventCardEffect`.
- **BW9.4** — authoring audit: every printed-text card of every family has typed data or a written
  justification for having none, the same bar M9.8 set.

**Exit:** zero cards with printed mechanical text and no typed effect.

### BW10 — Optional rules

**Goal:** `VAR-BW-150`…`190` as `Variant` flags.

- `VAR-BW-150`'s agree-before-setup framing and `VAR-BW-210`'s mutual-exclusion validated at
  setup, not encoded in the `Variant` type (as `Variant`'s own javadoc already commits to).
- `VAR-BW-160` Randomized Factions, `VAR-BW-170` Disposable Special Orders (a second execution
  path through BW4's pool), `VAR-BW-180`/`185` More Starting Planet Tokens / Larger Galaxy
  (including its 25-point Normal Victory clause), `VAR-BW-190` No Leadership Cards (which must
  interact correctly with BW2's Setup path and `VAR-BW-185`).

> **Adopted interpretation — `VAR-BW-185`'s "players do not use their special-victory Leadership
> card".** The card is *not choosable at all* under Larger Galaxy: since `LEAD-BW-070`/`WIN-BW-045`
> make holding it the sole route to a Special Victory, Larger Galaxy simply has no Special Victory
> — consistent with its raised 25-point Normal Victory threshold. When combined with `VAR-BW-190`
> (No Leadership Cards), that rule's own text resolves the overlap explicitly: the player "starts
> with the units listed on his special-victory Leadership card," i.e. the card is read *only* as a
> starting-unit roster and its Special Victory trait stays inert. Recorded as a note on
> `VAR-BW-185` in `docs/rules.md` when this milestone lands.

**Rules:** `VAR-BW-150`…`190`, `VAR-BW-210` (the optional-rule half).

**Exit:** each flag measurably changes the rule it governs and is rule-ID-covered; illegal
combinations are refused at setup.

### BW11 — Survival & full-expansion integration

**Goal:** the Survival game mode, and proof the whole expansion holds together. **This is the
expansion's real close-out milestone** — everything but the scenario framework is done here.

- `VAR-BW-200` Survival (base-less elimination, removed-from-game bases, conquest points →
  resource tokens) — depends on `VAR-BG-010`…`030` Galactic Conquest from
  `docs/implementation-plan.md`'s M12.
- `VAR-BW-210`'s mutual exclusion between game modes and optional rules.
- Full-expansion golden replays; the BG/BW parity matrix (D1) audited end to end;
  `docs/api-reference.md` and `CLAUDE.md` brought current.

**Rules:** `VAR-BW-200`/`210`.

**Exit:** every `-BW-` ID except `SCEN-BW-*` is implemented **and** tested, every superseded
`-BG-` ID is still implemented and tested, and a full Brood War game — Leadership, installations,
Defend orders, the special-order pool, new modules and keywords, heroes — runs end to end from a
recorded command log.

### BW12 — Scenario framework (last, deliberately shallow)

**Goal:** close the last nine rule IDs without over-building for content that doesn't exist.

Scenarios are explicitly low-priority (owner-confirmed) and no individual scenario is transcribed
anywhere — `docs/rules.md` excludes them as image-only pages. So this milestone implements the
`SCEN-BW-*` framework only, and does not attempt to make any particular scenario playable:

- `SCEN-BW-020`'s replacement setup sequence, `SCEN-BW-030`'s per-scenario victory conditions as a
  pluggable shape, `SCEN-BW-040` seating, `SCEN-BW-050` round counting (the one existing consumer
  of `Flow.round`, which `docs/architecture.md §5` has carried unused since M2 for exactly this),
  `SCEN-BW-060` teams via M12's Team Play, `SCEN-BW-070`'s Leadership-off default,
  `SCEN-BW-090`'s mode exclusivity.
- `SCEN-BW-080` **scenario items** are implemented last within this milestone and may be dropped
  from it entirely: they are the only framework rule that adds a persistent board entity, and
  there is no scenario data that would exercise one. Decide at the milestone, not now.

**Rules:** `SCEN-BW-010`…`090`.

**Exit:** the framework is rule-ID-covered and a synthetic test scenario runs end to end; real
scenario content stays data, supplied later or never.

---

## 7. Sequencing rationale at a glance

- **Data first (BW1), unconditionally.** The Assist gap-fix cost three milestones of wrong
  modelling because a transcription source was missing one column and the absence was read as a
  fact about the game. Brood War introduces three more printed unit traits, a per-area restriction,
  a strategic-area flag, and multi-unit building unlocks — every one of them the same failure mode.
  Real data before any handler.
- **Leadership is second because Setup blocks on it** (`GAL-BW-145`/`LEAD-BW-060`), not because it
  is easy. This is the mirror image of the base game's M6, which could come *after* the round loop
  precisely because base-game Setup had no downstream dependents.
- **The board (BW3) before the orders that move across it** (BW4/BW5): unit-limit restrictions and
  installations change what "a legal destination" and "controls an area" mean, and both the Defend
  order and the special-order pool read those meanings.
- **Card content (BW9) last among the mechanical milestones**, exactly as M9/M11 came after the
  systems they feed: a Leadership or Combat card whose effect needs a subsystem is cheaper to
  author once the subsystem exists than to stub twice.
- **Variants and game modes (BW10/BW11) after the rules they toggle**, unchanged from the base
  game's own reasoning: they are switches over a complete rule set, and half of `VAR-BW-*` toggles
  subsystems BW2–BW8 build.
- **Scenarios (BW12) are dead last and deliberately shallow.** They are the lowest-priority part
  of the expansion, no scenario content exists in any transcribed form, and the framework has no
  consumer until some does. Putting them last means BW11 is a genuine close-out: the expansion is
  playable and fully covered except for nine framework IDs with no content behind them.
- **Mind Control (BW7) is the only milestone that changes a core invariant.** It is placed after
  the board and order milestones so the control-semantics audit (D5/F8) happens once, against a
  board that already knows about installations, rather than twice.

---

## 8. Questions resolved during planning

Answered by the repo owner in this plan's own planning session; recorded here so no future
milestone re-litigates them.

**A1 — A Defend order counts as one of the four Planning-Phase orders.** It is an exception to
stacking and to timing, not to the four-order budget. Folded into D7 and BW5, and recorded as a
note on `PLAN-BW-055` in `docs/rules.md`.

**A2 — Brood War does not add factions.** The same six leaders, with new abilities and restated
sheets — so `Faction` is unchanged and `FactionSheetDef`'s `(Faction, RuleSource)` keying (D2b)
holds.

**A3 — No racial ability is restated,** with one exception that is already a `-BW-` rule: the
faction's individual (special) victory condition is no longer active by default, but comes from a
Stage I Leadership card choice (`LEAD-BW-070`, `WIN-BW-045`). Terran's hand limit and Liftoff,
Protoss Shields, Zerg Creep/Healing and `UNIT-BG-080`'s build limit all carry over unchanged.

**A4 — All component data will be supplied before implementation starts,** format to be agreed at
BW1. §5 is therefore a content checklist, not a file-layout mandate.

**A5 — Summon Archon / Guardian Aspect are replaced by new Brood War technologies** enabling the
Dark Archon, Destroyer, and Devourer. `TechRequiredUnitUnlock` survives unchanged in shape (F4).

**A6 — `VAR-BW-185` Larger Galaxy: the special-victory card is not used at all,** so Larger Galaxy
has no Special Victory; combined with `VAR-BW-190` it degrades to a starting-unit roster only. See
BW10's adopted-interpretation note.

**A7 — D8's `Payment` refactor is approved.** Seven commands' wire shape changes once, at BW8.

**A8 — D9's `AreaDef` refactor is approved.** Base-game `PlanetDef` consolidates at BW1.

**A9 — Mind Control's two-unit cap is Protoss-specific** — it is that card's own printed text, not
a general per-race rule, so no generic per-player cap is needed (BW7).

**A10 — Scenarios are the last milestone and need not be fully worked out.** Split out as BW12,
deliberately shallow, with `SCEN-BW-080`'s items explicitly droppable.

**A11 — BW9 stays a milestone of this plan** rather than being promoted to its own doc. Revisit
only if it actually grows past M9+M11 in practice.

**A12 — The Cerebrate/Overmind/Warp Gate rules texts arrive with the BW1 data** and are authored
at BW9.2; BW3 builds only the installation entity.

### Still open

Nothing blocking. The one item to settle at BW1 is the ingest shape for whatever format the
component data arrives in (A4).

---

## 9. Deferred / explicitly out of scope

- **Individual scenario setups** (`docs/rules.md`, "Scope of this pass") — data, not code.
- **`VAR-BG-*`** base-game variants — `docs/implementation-plan.md` M12.
- **Networking, UI, persistence** — outside the engine's scope entirely, unchanged since M0.
