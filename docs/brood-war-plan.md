# StarCraft: Brood War — Expansion Implementation Plan

The roadmap for the *Brood War* expansion layer, milestone by milestone. This is a **standalone
companion to `docs/implementation-plan.md`**, not a section of it: the base game's plan (M0–M11)
is finished and closed, and Brood War is large enough — 82 rule IDs, six new subsystems, a second
complete component library, and 92 individually-authored card designs — that folding it back in as
"M12" would have understated it by an order of magnitude.

> **Revision note (post-data).** This plan was first written against `docs/rules.md` alone, before
> any Brood War component data existed. The data has since landed in `docs/data/` (`bw_planets.csv`,
> `bw_units.csv`, `bw_replaced_units.csv`, `bw_buildings.ods`, `bw_modules_spaces.ods`,
> `bw_combat_cards.ods`, `bw_tech_cards.ods`, `bw_event_cards.ods`, `bw_leadership_cards.ods`) and
> the plan was re-derived against it. Most of the original structure survived; what changed is
> recorded honestly rather than silently — see §3 (D4 and F4 were **wrong**, D8 moved earlier, D11–D14
> are new) and §6 (the milestone list grew from 12 to 14, because the Leadership card family turned
> out to be as large as M9 and M11 combined). Verified-correct predictions are marked as such in §4
> so a future reader knows which parts of the original guesswork the data actually vindicated.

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
  the `VAR-BW-*`/`SCEN-BW-*` half of its old M13 moves here too (BW12/BW13/BW14).
- `docs/api-reference.md` remains the client/UI contract and is updated in the same commit as any
  contract change, exactly as during the base game.
- Per-milestone detailed records go in `docs/plans/bw<n>-*.md`, following the existing
  `docs/plans/m<n>-*.md` convention (`docs/workflow.md`, "Closing out a milestone").

Milestones here are numbered **BW1…BW14** rather than continuing the `M` sequence, so a bare
number is never ambiguous about which plan it belongs to.

---

## 1. What Brood War actually is, mechanically

Six things, in rough order of how deeply they cut into the existing engine:

1. **A second component library.** New units, planets, buildings, modules, Combat/Technology
   cards, Event cards, Resource cards, order tokens — *plus* replacement Faction Sheets that
   restate printed per-faction numbers, *plus* an explicit removal list of core components that
   leave the game (`SET-BW-006`/`007`). Brood War is not purely additive.
2. **Leadership cards** (`LEAD-BW-*`) — a new 42-card family, chosen simultaneously and secretly at
   three points in a game, that now owns two facts the core Faction Sheet used to print: a
   player's starting units (`LEAD-BW-060`, `GAL-BW-145`) and his access to a Special Victory at
   all (`LEAD-BW-070`, `WIN-BW-045`). This makes Leadership a **Setup blocker**, not an optional
   extra: no Brood War game can place starting forces without it. With the data in hand it is also
   the expansion's largest single body of work — see §4, F16.
3. **New board vocabulary** — ground-only/flying-only unit-limit areas (`UNIT-BW-015`/`017`),
   strategic areas (`SPO-BW-037`), and installations (`INST-BW-*`), a base-like token that
   controls an area but yields no resources.
4. **Two reworked order systems** — the Special Order Pool replaces the R&D-module placement gate
   entirely (`SPO-BW-025`/`035`/`037`, superseding `SPO-BG-020`/`030` and `PLAN-BG-070`), and the
   **Defend order** (`DEF-BW-*`) introduces the first order resolved during the *Planning* Phase,
   never stacked, never revealed. A third order token — the **Star order** — arrives via a single
   Leadership card and has no rulebook rule at all (D13).
5. **New combat vocabulary** — three modules (`MOD-BW-110`…`140`), five keywords
   (`KEY-BW-240`…`280`), and guard tokens (`BTL-BW-035`). Mind Control (`KEY-BW-260`) is the one
   rule in the whole expansion that changes a *core state invariant*: a unit can be controlled by
   someone other than its owner. Leadership adds a second such change (D11: a unit can be off the
   board entirely).
6. **Heroes, optional rules, and game modes** — `HERO-BW-*` (a marked unit granted by a Stage II
   Leadership card), `VAR-BW-150`…`210`, `SCEN-BW-*`.

What Brood War notably does **not** do: it doesn't change the phase structure (`RND-BG-020`), the
battle's nine steps (`BTL-BG-010`), the Build order's three sub-steps (`BLD-BG-020`), resource
harvesting/force mining (`RES-BG-*`), or conquest scoring. The spine holds.

---

## 2. Scope

**In scope: all 82 `-BW-` rule IDs**, i.e. every rule in `docs/rules.md` whose `SRC` segment is
`BW`, plus every `-BG-` rule those supersede (both branches must keep working — see §3, D1) — plus
the printed card content that carries no rule ID of its own, which is the bulk of the actual work:

| Family | Distinct designs | Physical copies | Milestone |
|--------|-----------------|-----------------|-----------|
| Combat cards | 19 | 19 | BW9 |
| Technology cards | 24 | 34 | BW9 |
| Event cards | 7 | 7 | BW11 |
| Leadership cards | 42 | 42 | BW3 / BW4 / BW5 / BW10 / BW11 |
| **Total** | **92** | **102** | |

For calibration: M9 authored 54 Combat-card designs across 8 sub-milestones and M11 authored 37
Event-card designs across 6. Brood War's 92 is those two milestones put together.

**Out of scope, permanently:**

- **Individual scenario content** (Brood War pp. 13–16). `docs/rules.md`'s own scope note already
  excludes these — they're image-only pages of per-scenario setup. BW14 implements the
  `SCEN-BW-*` *framework* only, and a scenario becomes a data file a future milestone (or a user)
  supplies.
- **`VAR-BG-*`** (base-game Team Play, Galactic Conquest) — those stay in
  `docs/implementation-plan.md`'s M12. `VAR-BW-200` Survival and `SCEN-BW-060` both *reference*
  Team Play, so BW13 depends on that milestone landing first, or on Team Play being stubbed.

**Deliberately deferred within this plan** (see each milestone's exit criterion): nothing. Every
`-BW-` ID and every printed card has a named home below.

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

**The standing mechanism for D2a is `engine.query.CatalogAvailabilityQuery`** (added post-BW1, a
gap-fix pass found three real call sites — the planet pool, the building-based unit-unlock scan,
building purchase — that had each hand-rolled the same `.filter(reachableUnder(...))` predicate
inline). Every `PlanetDef`/`BuildingDef`/`UnitDef`/`CardDef` implements the shared `HasAvailability`
marker interface; a new call site enumerating "all of X" to find legal options calls
`CatalogAvailabilityQuery.reachable(state, catalog.xs())` instead of re-deriving the filter, and a
call site checking one already-resolved entry calls `CatalogAvailabilityQuery.isReachable(state,
def)`. This mirrors `FactionSheetQuery`'s own "one place that branches on `Ruleset.broodWar()`"
shape for D2b below — the general rule going forward: **no decider/query call site should read
`.availability().reachableUnder(...)` directly; it always goes through `CatalogAvailabilityQuery`.**
Deliberately *not* pursued: pre-filtering `Catalog` itself into a per-ruleset instance at game
creation (considered and rejected — it would reverse `docs/architecture.md §10`/`§11`'s explicit
"one ruleset-independent instance, no parallel copy" design and break the existing `Decider`-level
test pattern of one shared full-catalog fixture with `Ruleset` toggled on `GameState`, e.g.
`SetupDeciderTest.aBaseGameGameNeverDrawsABroodWarPlanet`, which proves the *decider* filters
correctly against a catalog that genuinely contains the other ruleset's components).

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

> **Data check (`bw_replaced_units.csv`).** The overlay's *scope* is far smaller than anticipated:
> exactly **two** units are restatted under Brood War — Zerg Scourge (gains the printed Sacrifice
> keyword, support 0) and Protoss Archon. Every other existing unit carries over verbatim. The
> mechanism is still the right one — `SET-BW-008` genuinely reprints the sheet — but nobody should
> budget for a wholesale re-stat pass.
>
> `startingUnits`/`startingWorkers`/`startingTransports` leave `FactionSheetDef` **entirely** under
> Brood War rather than being restated on it: `bw_leadership_cards.ods` carries all three per Stage I
> card (e.g. *Forward Planning*: 6 Zerglings, 8 workers, 2 transports). `LEAD-BW-060` only names
> starting units; the data shows workers and transports move with them.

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

> **Data revision — the choice is not always simultaneous.** The Brood War Event card **Subtle
> Planning** (Stage I) reads: *"During the 'Choose Leadership cards' step of the Regrouping Phase,
> you may discard this card to choose your Leadership card after all other players have revealed
> theirs."* So the roster can close with one player still un-chosen, and the reveal happens in two
> waves. The pending-choice frame therefore needs a **deferred-chooser slot** from the start
> (BW3), even though the card that fills it is authored at BW11 — exactly the shape
> `Frame.BattleFrame.pendingAdaptiveDraw` already uses for M11.2's Adaptive Strategy. Building the
> seam late would mean rewriting the reveal path after five milestones depend on it.

### D4 — Cloaking and Sacrifice are printed unit traits; Collateral Damage is not

`KEY-BW-250` says a unit "that lists Cloaking on its Faction Sheet" always has it; `KEY-BW-280`'s
Sacrifice reads the same way. These are the same category as `UnitDef.assist` — printed component
data next to a unit's combat stats, not something a card grants.

`bw_units.csv`'s `keywords` column settles which traits are actually printed, and on which units:

| Trait | Units that print it | Vehicle |
|-------|--------------------|---------|
| Cloaking (`KEY-BW-250`) | Zerg Lurker, Protoss Dark Templar | `Ability.Innate` (below) |
| Sacrifice (`KEY-BW-280`) | Zerg Infested Terran, Zerg Scourge (restatted, `bw_replaced_units.csv`) | BW8's call (below) |
| Collateral Damage (`KEY-BW-240`) | **none** | not a unit trait at all |
| Detector (`KEY-BG-040`) | none among the new units | n/a (owner-confirmed: the column would have carried it) |

**Cloaking uses `Ability.Innate`.** The base game's own Science Vessel gap-fix
(`docs/plans/gap-fix-detector-innate-unit-ability-plan.md`) needed exactly this "printed,
unconditional, unit-intrinsic trait" treatment for `KEY-BG-040` Detector, and added
`UnitDef.abilities: PVector<Ability.Innate>` — a marker sub-interface of `Ability` narrowing which
variants may be attached directly to a unit type, folded by `BattleDecider.activeAbilitiesFor` into
the same pooled, `HookPoint`-classified list a card/module grant already contributes to. Cloaking is
the same kind of "grant a keyword for the skirmish" mechanic as Detector, so it extends
`Ability.Innate`'s `permits` list (the existing `Ability.GrantsCloaking(UnitIconSet targets)` may fit
directly, or a zero-arg sibling if an innate grant turns out not to need a `targets` field). No new
decider plumbing — `isCloakedAndUndetected` already reads whatever `activeAbilitiesFor` pools.

**Sacrifice's vehicle is BW8's call.** It fires at `BTL-BG-210`'s Resolve Skirmishes timing, which no
existing `Ability`/`HookPoint` shape covers today. Whether it gets a new `Ability.Innate` variant
(extending the vehicle) or a plain `boolean` field is decided when it's built, against the timing it
actually needs, not here in the abstract.

**Collateral Damage was mis-predicted and is corrected here.** The original version of this decision
assumed all three keywords read the same way. They don't: no unit prints Collateral Damage. Its only
carriers in the whole expansion are cards — Terran *Siege Mode*, Zerg *Improved Flyer Attack* (via a
Guardian front line), the *Heroic Strategy* Event card, and Mengsk's *Scorched Earth Policy*
Leadership card. So it is an ordinary `Ability` variant in M9's existing hierarchy, authored at BW8
(the keyword's own mechanics) and consumed by BW9/BW11 (the cards that grant it). **It never touches
`UnitDef`.**

This split is the explicit lesson of two gap-fixes read together:
`docs/plans/gap-fix-assist-printed-unit-property-plan.md` (Assist was modelled backwards as a
card-granted ability for three milestones because the transcription source lacked a column — the
"never a real grant" bug a printed field fixes) and the Science Vessel Detector gap-fix above (an
`Ability`-shaped trait that already flows through a real, exercised pipeline is *not* the same bug).
Note that the data has now inoculated against both failure modes in the same pass: it proves Cloaking
and Sacrifice **are** printed, and proves Collateral Damage **isn't** — neither of which was
inferable from the rulebook text alone.

### D5 — Mind Control: `controller` returns to `Unit`, `owner` stays on `UnitId`

`UnitId` bakes `(owner, type, index)` as a permanent mint-time identity — the component-limit
gap-fix deliberately dropped `Unit.controller` at the time, noting "a future Mind Control field
belongs on `Unit` when M12 actually needs it." It now does: `bw_tech_cards.ods` confirms Protoss
**Mind Control**, a reinforcement Technology card costing 2 mineral / 2 gas, matching Dark Archon.

Shape: `Unit` gains `Optional<PlayerId> mindControlledBy`. `id.owner()` stays the original owner,
which is exactly what `KEY-BW-260`'s "uses the top card of its **original** owner's Combat deck"
and `ComponentLimitQuery`'s physical-piece counting both need; a new `UnitQuery.controllerOf`
returns `mindControlledBy.orElse(id.owner())` and becomes the reading every *control*-flavored
rule uses — `CORE-BG-030` area control, `UNIT-BG-010` area limits, `REGR-BG-020`'s enemy-unit
test, `WIN-BG-090` elimination. Auditing those call sites is a first-class task of BW8, not a
side effect. It is deliberately the *same* audit D11's off-board units force, and the two land
together where possible.

### D6 — "Executes as a special order" is a query, never a mutation

`SPO-BW-037` lets a player treat *every* order he executes on a planet with a strategic area he
controls as a special order. `OrderId.special` is part of the physical token's identity and must
not be rewritten. So a new `SpecialOrderQuery.executesAsSpecial(state, catalog, order)` —
`order.special() || controlsStrategicAreaOn(order.planet())` — becomes the single reading, and
every `SPO-BG-050`…`110` capability site switches from `order.special()` to it.

D13's Star order adds a third disjunct (its owner *may choose* to execute it as special), and
Mengsk's *Terran Civilization* / Kerrigan's *Deathblow* Stage III cards add a fourth (every order
revealed next Action Phase may be executed as a gold Build / Mobilize order). All four resolve
through this one query.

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
per-type token counts gain a Defend entry via `FactionSheetDef` (D2b) — **owner-confirmed: exactly
one Defend token per faction**, so `DEF-BW-050`'s once-per-phase cap and the physical component
count agree by construction and neither needs to police the other.

### D8 — Resource tokens make payment a record, not a raw map *(moved to BW2)*

`RES-BW-105` lets a player discard a mineral/gas token to shave one resource off *any* cost. Every
paying command today carries a bare `Map<ResourceCardId, Integer> payment` — seven commands
(`BuildWorkers`, `BuildTransport`, `BuildUnit`, `BuildBase`, `PurchaseBuildingOrModule`,
`PurchaseTechnology`, `UseStartOfBattleAbility`, `UseIndustrialStrategy`). Rather than bolting a
parallel `Map<ResourceType, Integer> tokenPayment` onto each, the map becomes one
`engine.command.Payment(Map<ResourceCardId,Integer> workers, Map<ResourceType,Integer> tokens)`
record, threaded through `ResourcePaymentQuery`/`ResourcePaymentApplier` once.

This is a **wire-contract break** across seven commands — the largest single client-visible change
in the expansion. It is done once, early.

> **Data revision — "early" now means BW2, not BW8.** The original plan parked this with heroes at
> the end on the theory that resource tokens were a late-game nicety. The data says otherwise: three
> separate consumers land in the expansion's *first* content milestones. Raynor's **Storage
> Facilities** is a **Stage I Leadership card** ("At the start of the game, receive 3 resource tokens
> of your choice"; then 1 per Worker-Pool worker each Regrouping, max 3) — meaning tokens must exist
> before Brood War Setup can even resolve a legal Stage I choice. The Stage I/II Event cards
> **Encrypted Data Chip** and **Xel'Naga Artifact** both grant tokens, and `VAR-BW-200` Survival
> converts conquest points into them. So resource tokens and the `Payment` refactor become BW2,
> immediately after the data, where the wire break is cheapest and nothing downstream has to
> pretend the field isn't there yet.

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

> **Data check — confirmed exactly.** `bw_planets.csv` carries precisely these four per-area
> columns (`conquest_points`, `unit_limit`, `unit_type` ∈ {ANY, GROUND, FLYING}, `strategic_area`
> as an area index). Six Brood War planets; three of them (Erebus Station, Gehenna Station, Hydrax)
> have a strategic area, three do not — so `boolean strategic` on `AreaDef` is the right shape, not
> a per-planet field. Area mineral/gas stay *out* of `AreaDef`, as in the base game: they are
> `ResourceCardDef` data keyed by `AreaResourceCardId`, and `bw_planets.csv` supplies them in the
> same columns `planets.csv` already does.

### D10 — One step enum per phase; the ruleset selects the traversal

`REGR-BW-015` inserts an eleventh step and renumbers the rest. `RegroupingStep` gains one value,
`CHOOSE_LEADERSHIP_CARDS`, positioned between `RETRIEVE_WORKERS` and `GAIN_CONQUEST_POINTS`; the
base-game path skips it (`RegroupingDecider`'s step-advance consults `Ruleset`). No second enum,
no renumbering of the other nine — they are symbolic, so `REGR-BW-015`'s "shift up by one step
number" is purely a documentation fact, not a code change. `SetupStep` gains
`CHOOSE_STAGE_I_LEADERSHIP_CARDS` (`SET-BW-075`) on the same principle.

### D11 — A unit may be off the board; `Unit`'s location becomes a sealed type *(new)*

Two Stage I Leadership cards hold real plastic figures somewhere that is not an area:

- **Covert Operations** (Raynor): *"Place 3 Ghosts on this card. When you resolve a Mobilize order,
  you may move any Ghost(s) from this card to the active planet (as if they were on the planet).
  When you build a Ghost, you may place it on this card."*
- **Conclave Fleet** (Aldaris): *"Whenever you build a unit, you may place it on this card rather
  than on a planet. When any player's Mobilize order is revealed, you may move any units from this
  card to a friendly area containing one of your bases."*

`engine.state.Unit` is `(UnitId id, PlanetId planet, int areaIndex)` — location is mandatory, and
every reader dereferences it unconditionally. Neither an `Optional<PlanetId>` nor a sentinel planet
is acceptable: the first makes ~every call site handle an absence it will forget to handle, and the
second is precisely the "quiet field nobody reads" trap the Assist gap-fix cost three milestones.

**Decision:** `Unit` carries a sealed location:

```java
public sealed interface UnitLocation extends Serializable {
    record InArea(PlanetId planet, int areaIndex) implements UnitLocation {}
    record HeldOnLeadershipCard(LeadershipCardId card) implements UnitLocation {}
}
```

The old `planet`/`areaIndex` components are **removed**, not deprecated, so the compiler enumerates
every reader and each one is decided explicitly. The standing answers, to be asserted by test in the
milestone that lands this (BW3):

| Reading | Off-board unit counts? | Why |
|---------|------------------------|-----|
| `ComponentLimitQuery` (`UNIT-BG-050`) | **yes** | it is a physical figure out of the box |
| `CORE-BG-030` area control | no | it is in no area |
| `UNIT-BG-010`/`020` area unit limits | no | same |
| `REGR-BG-020` unguarded-base destruction | no | same |
| `WIN-BG-090` elimination | **yes** | the rule counts "bases and units," and a player with figures on a card has not physically lost them — decided deliberately, alongside `INST-BW-030`'s mirror-image answer in F8 |
| Battle participation | no | it is not on the planet |

This is the second of the expansion's two core-invariant changes (D5 is the other) and the two
audits are deliberately scheduled to overlap where they touch the same query.

### D12 — A reaction window when an order is revealed *(new)*

Two independent consumers, in two different card families, need to interrupt another player's
Execution turn at the moment an order is revealed:

- **Maelstrom** (Protoss Technology, play area): *"You may return this card to your Technology deck
  when an opponent reveals a Mobilize order to prevent him from moving units into area(s)
  containing your Dark Archon unit(s)."*
- **Conclave Fleet** (Aldaris Stage I Leadership): *"When **any** player's Mobilize order is
  revealed, you may move any units from this card to a friendly area containing one of your bases."*

Two named consumers is exactly the evidence bar `CLAUDE.md`'s event-granularity convention sets for
building a seam rather than special-casing one card. The engine has no interrupt point here today:
`Command.RevealOrder` emits its event and the revealing player proceeds straight to
`Command.ExecuteOrder` / `TakeEventCardOption`.

**Shape:** after `Event.OrderRevealed`, `Frame.ExecutionFrame` gains a pending-reaction roster of
the players who *could* respond, and `ExecuteOrder`/`TakeEventCardOption` are refused until it
drains. This is structurally identical to M11.6's
`Frame.PlanningFrame.pendingPreemptiveActionChoices`/`pendingUnexpectedActionChoices` — a roster
gating an ordinary command until each listed player has acted or declined — so the precedent, the
redaction treatment, and the `LegalCommandGenerator` enumeration are all already established. Built
in BW3 (Conclave Fleet is a Stage I card); Maelstrom rides it unchanged at BW9.

Only players with a live reaction available are enrolled, so an ordinary reveal in a game with no
such card in play enrolls nobody and the roster is a no-op — base-game replays stay byte-identical.

### D13 — The Star order is a real `OrderType` with an execution-time choice *(new)*

Mengsk's Stage I Leadership card **The Sons Of Korhal**: *"You may use the Star order token. When
executing it, you may choose to use it as a Mobilize, Research, or Build order. You may choose to
treat it as a special order (following all special order rules and restrictions)."*

This token appears in **no rule in `docs/rules.md`** — it is printed only on the card. Owner-confirmed
scope: **exactly one Star token, Mengsk only, obtainable only via this card.**

**Shape:** `OrderType` gains `STAR`. `OrderId` bakes `type`, so a Star token is placed, stacked and
revealed as a Star order like any other — its type is only resolved at execution, via a new field on
`Command.ExecuteOrder` naming the chosen effective type, validated against `OrderType.STAR` (and
refused as a no-op field on every other type). D6's `executesAsSpecial` gains the third disjunct.
`FactionSheetDef` carries the count (1 for Mengsk, 0 otherwise) but the token only enters the unused
pile when the card resolves, so a Mengsk player who chose a different Stage I card never has one.

`docs/rules.md` gains an adopted-interpretation note under `SPO-BW-*` when BW5 lands this, recording
that the Star order has no rulebook rule and is implemented from card text alone.

### D14 — Leadership card effects are read at their own call site, not through the hook system

Following M11's own finding for `EventCardEffect`: a new `LeadershipCardEffect` sealed hierarchy on
`LeadershipCardDef`, read directly at each overridden rule's own call site through a
`LeadershipQuery` in the mould of `EventCardTurnQuery`, rather than routed through
`HookRegistry`/`HookPoint`. The hook system exists for battle-time value/keyword computation; a
Leadership card that changes how the galaxy is set up, how many orders a player may place, or which
Regrouping steps run has no hook point to hang on and would need one invented per card.

The `Ability` hierarchy is still the right vehicle for the *battle-time* clauses several Leadership
cards carry (hero combat bonuses, *Scorched Earth Policy*'s Collateral Damage grant) — those are
authored as `Ability` instances referenced from the `LeadershipCardEffect`, not as a parallel
mechanism.

---

## 4. Codebase findings that drive the plan

Established by reading the current tree and the Brood War data, not assumed. Findings marked
**[confirmed]** were predicted before the data existed and the data bore them out; **[corrected]**
means the data proved the original finding wrong.

**F1 — the BG/BW gating bet is currently untested.** One call site (above). Every other "gate on
`Ruleset`" claim in the codebase is aspirational. Expect the first two milestones to surface
places where a base-game assumption was hard-coded after all; budget for it rather than treating
each as a surprise.

**F2 — `Ruleset.broodWar == true` is not currently reachable for a real game.** `Command`
has no way to set it (it's a `GameState.newGame` parameter), and `SetupDecider` has no BW branch.
BW3's exit criterion is precisely "it now is."

**F3 — `BuildingDef.unlocksUnit` is singular. [confirmed]** `BLG-BW-095`'s whole content is that a
Brood War building level can show more than one unit image. `PVector<UnitDefId> unlocksUnits` plus a
one-line change in `ConstructionQuery.unitTypeUnlocked`. `bw_buildings.ods` confirms: Terran Barracks
III shows four units (marine, firebat, medic, ghost), Protoss Gateway III shows four (zealot,
dragoon, dark_templar, high_templar).

**F4 — the Brood War removal list deletes both `TechRequiredUnitUnlock` carriers, BW replaces them,
and the replacement does *not* fit the existing shape. [corrected]** `SET-BW-006`'s list removes
Protoss *Summon Archon* and Zerg *Guardian Aspect* — precisely the two Technology cards that carry
`BLG-BG-070`/`080`/`090`'s tech-required-unit unlocks (M10.1). The original finding concluded
`TechRequiredUnitUnlock` "survives the expansion unchanged in shape." `bw_tech_cards.ods` shows it
does not. The three replacement carriers are:

| Card | Unlocks | Cost | Destroys |
|------|---------|------|----------|
| Zerg *Lurker Aspect* (0m/1g) | Lurker | 1m/1g | 1 Hydralisk |
| Zerg *Guardian And Devourer Aspect* (0m/1g) | **Guardian** and **Devourer** | each its own | 1 Mutalisk each |
| Protoss *Summon Archon and Dark Archon* (0m/1g) | **Archon** and **Dark Archon** | each its own | **2 High Templars** / **1 Dark Templar** |

Two of the three unlock *two* units, with **different destroy targets and counts per unlocked unit**.
So `TechnologyOutcome.PermanentPlayAreaEffect.unlock` changes from
`Optional<TechRequiredUnitUnlock>` to `PVector<TechRequiredUnitUnlock>` (BW1), and
`ConstructionQuery.technologyUnlockFor` searches the list rather than matching a single entry.
`TechRequiredUnitUnlock`'s *own* record shape is unchanged — it already carries a per-unlock `Cost`,
`destroys` and `destroyCount`, which is exactly what the two-unit cards need.

Also corrected: **there is no "Destroyer" unit anywhere in the Brood War data** — A5's original
"Dark Archon, Destroyer, and Devourer" was a transcription slip for the list above.

**F5 — the removal list also deletes Terran Combat 17/18,** the only carriers of
`KEY-BG-290`/`Ability.MovesWorkerToUnavailablePool` (a gap-fix landed only weeks ago). **[corrected,
favorably]** `bw_combat_cards.ods` shows Brood War's replacement Terran 17 and 18 carry the *same*
clause ("Gain +1 health and, if able, move one worker from your Worker Pool to your Unavailable
Pool"), so the ability keeps a carrier under both rulesets after all. The `Ability` variant stays
regardless — it is correct base-game behavior.

**F6 — Move Units is reachable only from an `ExecutionFrame`.** `MobilizeFrame` carries no
`player` field by design ("this frame's lifetime is bounded within one player's turn, so read the
enclosing `ExecutionFrame.current`"). `DEF-BW-030` needs the *same* movement machinery during the
**Planning** Phase, where no `ExecutionFrame` exists. Either `MobilizeFrame` grows an explicit
owner or a sibling frame does; BW6 decides, but the coupling is real and is the single largest
piece of surgery the Defend order requires. D11's off-board units add a second caller of the same
machinery (Covert Operations moves Ghosts *into* a Mobilize order's active planet), and Tassadar's
*Warp Gate* adds a third (end-of-Regrouping relocation) — so the extraction is worth doing properly
at its first consumer rather than three times.

**F7 — `HookPoint.ON_CARD_DISCARDED` already exists** with one consumer
(`Ability.ReturnsToTechnologyDeck`, `KEY-BG-120`). `KEY-BW-270` Recharge is a second consumer of
exactly that seam — the hook system needs no new point, only a new `Ability` variant plus
once-per-Action-Phase tracking. That tracking's natural home is `Frame.ExecutionFrame`: it is
constructed fresh each Execution Phase and discarded at its end, so "remove the depletion token at
the end of the Action Phase" holds by construction rather than by an explicit clearing step.
**[confirmed]** — three cards carry it (Zerg *Gamete Meiosis*, Terran *Improved Reactors*, Protoss
*Khaydarin Core*), one per race, all with identical text.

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
base-game play. **[confirmed, and cheaper than expected]** — the six Special-Victory Leadership
cards' printed objectives are *verbatim* the existing `docs/data/special_victory_conditions.json`
texts (including Aldaris's non-standard "opponents need 20 points / two 'The End Draws Near' cards
wins" shape). So no new objective data is authored at all: `WIN-BW-045` is purely a change of gate,
and `Catalog.specialVictoryObjectives` can be referenced from the Leadership card rather than
duplicated onto it.

**F11 — `Unit` has no representation for a figure that is off the board.** See D11. Two Stage I
Leadership cards need one; `Unit(UnitId, PlanetId, int)` cannot express it.

**F12 — the Combat-card hand limit is static catalog data, and three cards change it.**
`Catalog.combatCardHandLimit` is a `Map<Race, Integer>` read directly at the `REGR-BG-180`
hand-limit discard. *Gamete Meiosis* / *Improved Reactors* / *Khaydarin Core* each read "Your hand
limit is increased by 1" (the same three cards as F7). Needs a per-player runtime overlay derived
from `Player.playAreaTechnologies`, in the `EventCardTurnQuery` mould — a derived reading, not a
stored field.

**F13 — there is no "your opponent must destroy one of his units" `Ability`, and four cards need
one.** Protoss *Leg Enhancements* ("1 of his ground units participating in the battle with cost
(gas + mineral) less than the number of your Zealots in the battle"), Terran *Charon Boosters* ("1
of his participating flying units", when defending with a Goliath), Protoss *Feedback* ("1 of his
assist units in the skirmish", then cancel his Reinforcement card if he has no matching units left),
and Tassadar's *Zeratul* hero ("your opponent must destroy one of his ground units"). The nearest
existing variant, `Ability.DestroyForCombatCards`, destroys the *ability owner's* unit for a
benefit. This is a genuinely new shape with a per-card eligibility predicate and a real opponent
choice — closest in spirit to `KEY-BG-190` splash's casualty choice. Authored at BW8, consumed at
BW9/BW10.

**F14 — M11.6's pending-roster frames are the template for D12.**
`Frame.PlanningFrame.pendingPreemptiveActionChoices`/`pendingUnexpectedActionChoices` already
implement "a roster of players who may react, gating an ordinary command until it drains,"
including the redaction and `LegalCommandGenerator` treatment. D12's order-reveal window copies it
onto `Frame.ExecutionFrame` rather than inventing a mechanism.

**F15 — Mengsk's *Emperor Arcturus I* resolves upstream of the step that chose it.** *"Before
players receive starting planet tokens, you may select which starting planet tokens you receive
(instead of drawing them randomly). You may then choose to give the first player token to any
player."* `SET-BW-075` puts the Stage I Leadership choice after `SET-BG-010` (first player) and
before `SET-BG-080`/`GAL-BG-010` (galaxy setup) — so the planet-token clause is correctly ordered,
but the first-player clause *retroactively reassigns* a token already handed out, and every
"starting with the first player, clockwise" ordering downstream (including `LEAD-BW-040`'s own
resolution order) must read the post-reassignment value. `SetupStep` sequencing and the seating
derivation both need an explicit test for this; it is the one Stage I card that reaches backwards.

**F16 — Leadership is the expansion's largest work item by a wide margin.** 42 cards
(6 factions × 3 Stage I + 2 Stage II + 2 Stage III), each with unique printed text, collectively
touching: setup ordering and first-player assignment, planet-token selection, z-axis route
placement *for other players*, starting base counts, permanent resources, off-board unit holding,
three token entities (Overmind, Cerebrate, Warp Gate) plus special conquest-point tokens, the
Planning-Phase order budget and stack ordering, execute-as-special upgrades, opponents' order
placement, the Normal Victory threshold, which Regrouping steps run at all, forced planet-wide
retreats, mass transport placement, Combat-deck search, resource-token generation, Resource-card
undepletion, Event-deck draws, and seven distinct heroes with bespoke combat behavior. The original
plan gave this one sub-bullet ("BW9.2"). §6 gives it five milestones' worth of surface, split by
stage — which is also the natural dependency order, since Stage I resolves at Setup and Stage III
consumes nearly every other subsystem.

**F17 — Tassadar has two heroes and no non-hero Stage II card.** `LEAD-BW-080` says "at least one
Stage II Leadership card with the Hero trait"; the data shows Overmind, Kerrigan, Raynor, Mengsk and
Aldaris have exactly one each, and Tassadar has two (*Zeratul*, *Gantrithor*) — so a Tassadar player
is guaranteed a hero and chooses *which*. Seven heroes total, each with distinct behavior, including
timings nothing in the engine covers today: *Gantrithor*'s on-destruction trigger, *Fenix*'s
**overridden Combat-card icon-match set** ("is able to use High Templar and Dragoon combat cards"),
*Sarah Kerrigan*'s "uses the major values of all Combat cards and does **not** have the Sacrifice
ability" (an override of a printed unit trait — D4's Sacrifice vehicle must be overridable per unit
instance, not only per unit type), and *Torrasque*'s end-of-Regrouping respawn. Heroes are not the
small subsystem the original plan grouped with resource tokens.

---

## 5. The data manifest — status

**Data landed first, as planned, supplied by the repo owner** (`docs/data/`, commits `3e8013d`
and `8deed4e`). The table below is the original content checklist with each row's actual status.

| # | Content required | Arrived as | Status |
|---|------------------|-----------|--------|
| 1 | New units with full combat stats; printed `cloaking`/`sacrifice`/`collateral_damage` traits; BW-revised stats for existing units | `bw_units.csv` (8 new units), `bw_replaced_units.csv` (Scourge, Archon) | ✅ complete — `keywords` column carries the traits; Detector is in scope of the same column and legitimately occurs on no BW unit (owner-confirmed) |
| 2 | BW planets: per-area unit limit, ground/flying/any restriction, strategic-area flag, conquest points | `bw_planets.csv` (6 planets) | ✅ complete — confirms D9 exactly |
| 3 | BW Faction Sheets: order-token counts incl. Defend, module spaces, hand limit, starting workers/transports | `bw_modules_spaces.ods` (Zerg 5, Terran 6, Protoss 6) + owner answers | ✅ resolved — starting workers/transports moved to Leadership cards (D2b); **one Defend token per faction**, **one Star token, Mengsk only via *The Sons Of Korhal*** (D13); no other order-count or hand-limit change under BW |
| 4 | Buildings per `(race, track, level)`: cost and the **list** of units each level unlocks | `bw_buildings.ods` (8 rows) | ✅ complete — Terran Starport I is a physically larger token with **no rules or content change**, so the base-game row stands unmodified under BW (owner-confirmed); Zerg has no BW building changes at all, since all three new Zerg units arrive via Technology cards or an installation |
| 5 | Defensive/Assist/Offensive module gas costs per race | — | ✅ **struck** — already printed in `MOD-BW-120`/`130`/`140` themselves (Zerg 2/2/1, Terran 2/1/2, Protoss 1/2/2). No data file needed |
| 6 | BW Combat + Technology cards with full printed text, incl. the new tech-required-unit unlocks | `bw_combat_cards.ods` (19), `bw_tech_cards.ods` (24 designs / 34 copies) | ✅ complete — deck counts reconcile against `SET-BW-006` (see below) |
| 7 | BW Event cards with printed text; `SET-BW-065`'s removal counts | `bw_event_cards.ods` (7: 3 Stage I, 3 Stage II, 1 Stage III) | ✅ complete — reconciles against `SET-BW-065` (see below) |
| 8 | Leadership cards per faction × stage: name, traits, printed text, Stage I starting roster, SV objective | `bw_leadership_cards.ods` (42) | ✅ complete — also supplies starting workers and transports, which `LEAD-BW-060` doesn't mention |
| 9 | The four installations, with component counts and the printed rules text for Cerebrate/Overmind/Warp Gate | rules text on the Leadership cards themselves (A12, confirmed) + owner answers | ✅ resolved — **2 Infested Command Centers per Zerg faction**; the Cerebrate, Overmind and Warp Gate are one-per-card by construction |
| 10 | BW Resource cards | `bw_planets.csv`'s `mineral`/`gas` columns | ✅ **struck as a separate item** — resource cards are per-area planet data in this project, exactly as `planets.csv` supplies them for the base game |
| 11 | Token component counts (guard, mind control, hero, special conquest point) | owner answers | ✅ resolved — **12 guard tokens**, **2 mind-control tokens per Protoss faction**; hero tokens, Overmind/Cerebrate/Warp Gate tokens and Mengsk's 2 special conquest-point tokens are supply-unconstrained by construction (no game state can demand more than the box provides), so `UNIT-BG-050`-style limits are not modelled for them |

**Two independent consistency checks the data passes**, both usable as completeness gates:

- **`SET-BW-006` deck counts.** Removed 5 Terran / 5 Zerg / 3 Protoss core Combat+Technology cards
  (per `docs/rules.md`'s revision-list note); added 7 / 7 / 5. 18 − 5 + 7 = **20** per deck for all
  three races, exactly as `SET-BW-006` states.
- **`SET-BW-065` removal counts.** Brood War removes 3 more cards per stage at every player count
  than the base game does (6 players: 0 → 3; 5: 5 → 7 is +2 net of the base game's own +2 …), which
  reconciles with the data's 3 new Stage I and 3 new Stage II Event cards.

**Why this list was load-bearing:** `docs/rules.md`'s own scope notes exclude items 1, 3, 4 and 9
as component data unobtainable from the rulebook text — they are exactly the gaps that produced
the Assist modelling error (§8). Two of this plan's original decisions (D4's Collateral Damage,
F4's unlock shape) were wrong in precisely that way and were caught by the data before any code
was written, which is the whole point of BW1 preceding everything.

---

## 6. Milestones

Each milestone ends feature-complete and tested for its scope, with rule-ID coverage as the
objective metric — the same bar every base-game milestone met.

**How Leadership cards are scheduled.** Stage I cards resolve *at Setup* (`SET-BW-075`,
`LEAD-BW-050`), so a Brood War game cannot start until they work — but four of the eighteen depend
on subsystems built later. Rather than stub them twice, **each Stage I card is authored in the
milestone that owns its mechanic**, and the leadership deck's availability filter withholds a card
until its effect exists. BW5 carries the completeness gate that closes the set:

| Stage I card | Authored at | Because |
|--------------|-------------|---------|
| 15 cards (all six SV cards; Endless Hunger, Forward Planning, Glimpse Of The Future, Covert Operations, Storage Facilities, Emperor Arcturus I, Conclave Fleet, Riches Of Aiur, Orbital Platform) | **BW3** | need only Setup, base-game mechanics, BW2's resource tokens, or BW3's own new seams (D11, D12) |
| The Overmind, Warp Gate | **BW4** | both place an installation token (`INST-BW-040`) |
| The Sons Of Korhal | **BW5** | the Star order's "treat as special" clause needs the Special Order Pool (D13, D6) |

### BW1 — Component data & catalog schema

**Goal:** the full Brood War component library is real catalog data, and every schema change the
expansion needs is in place *before* any handler reads it.

- Ingest §5's data (already in `docs/data/`) into `engine.catalog`.
- `ComponentAvailability` on every component family (D2a); `FactionSheetDef` consolidation and
  the two-unit Brood War stat overlay (D2b).
- `AreaDef`/`AreaRestriction` replacing `PlanetDef`'s parallel lists (D9) — a base-game refactor
  with no base-game behavior change.
- `BuildingDef.unlocksUnits` (F3); `TechnologyOutcome.PermanentPlayAreaEffect.unlock` pluralized
  (F4); `UnitDef` gains its printed Cloaking/Sacrifice traits per D4 (**no** Collateral Damage
  field); `ModuleType` gains `DEFENSIVE`, `ASSIST`, `OFFENSIVE`; `OrderType` gains `STAR` (D13);
  `InstallationDef`/`LeadershipCardDef`/`LeadershipCardEffect` catalog types.
- `CatalogExporter` schema bump; `docs/api-reference.md`'s `Catalog` section updated.

**Rules:** `SET-BW-005`/`006`/`007`/`009` (data half), `BLG-BW-095`/`097`, `MOB-BW-125` (proven a
no-op — Moria's five areas need no movement rule), plus the data half of `UNIT-BW-015`.

**Exit:** `./gradlew verify` green with zero behavior change to base-game play; the exported
catalog contains the complete BG+BW library, each component marked with its availability; both
`SET-BW-006` consistency checks from §5 pass as assertions, not prose; a round-trip test proves
every new catalog shape serializes.

### BW2 — Resource tokens & the payment refactor

**Goal:** get the expansion's one wire-contract break out of the way before anything depends on it,
and make `RES-BW-105` real.

- **D8's `Payment` record refactor** across all seven paying commands, `ResourcePaymentQuery`,
  `ResourcePaymentApplier`, `LegalCommandGenerator`'s payment enumeration, and
  `docs/api-reference.md`.
- `RES-BW-105`: `Player.resourceTokens`, gain and spend paths, the one-token-shaves-one-resource
  rule, and token-assisted payments offered by `legalCommands`.

**Rules:** `RES-BW-105`.

**Exit:** a purchase pays partly in tokens and partly in workers, `legalCommands` offers the
token-assisted payment alongside the worker-only one, and every base-game golden replay is
byte-identical once mechanically re-encoded to the new `Payment` shape.

### BW3 — Leadership framework, the Brood War Setup path & 15 Stage I cards

**Goal:** a Brood War game can be created, set up, and reach its first Planning Phase. This is the
expansion's walking skeleton, and Leadership has to be in it because `GAL-BW-145` cannot resolve
without a Stage I card.

- The Leadership subsystem's framework: `LeadershipCardId`, per-faction 7-card decks, `Player`
  leadership state, the simultaneous hidden choice (D3) **including its deferred-chooser slot**,
  stage derivation from the Event deck, `LEAD-BW-030`'s skip, and `LEAD-BW-040`'s clockwise
  resolution order.
- **D11** — `UnitLocation` sealed type and the full reader audit it forces (Covert Operations,
  Conclave Fleet).
- **D12** — the order-reveal reaction window on `Frame.ExecutionFrame` (Conclave Fleet is its first
  consumer; Maelstrom rides it at BW9).
- `SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS` (`SET-BW-075`); `RegroupingStep
  .CHOOSE_LEADERSHIP_CARDS` (`REGR-BW-107`) and the eleven-step traversal (`REGR-BW-015`, D10).
- BW deck/token assembly filtered by availability (`SET-BW-006`/`007`/`009`), `SET-BW-065`'s
  removal counts, `SET-BW-008`'s Faction Sheet swap wired through `FactionSheetDef`.
- `WIN-BW-045`: Special Victory gated on holding the SV-trait card (F10 — no new objective data).
- **15 Stage I card effects** per the table above, including F15's first-player reassignment.

**Rules:** `SET-BW-008`/`065`/`075`, `GAL-BW-145`, `LEAD-BW-010`…`090`, `REGR-BW-015`/`107`,
`WIN-BW-045`.

**Exit:** a golden replay drives a full Brood War game from `newGame` through Setup and one
complete round (Planning → Execution → eleven-step Regrouping), with no BW subsystem beyond
Leadership in play; each of the 15 authored Stage I cards has a `Decider` test; the base-game
golden replays are byte-identical to before.

### BW4 — The Brood War board: unit-limit areas & installations

**Goal:** the new board vocabulary, and the control-semantics audit it forces.

- `UNIT-BW-015`: ground-only/flying-only areas enforced at every entry point — movement,
  transport, construction, starting-force placement, retreat/withdrawal destinations,
  Event-card unit gifts, hero placement (BW10 consumes this).
- `UNIT-BW-017`: bases and installations barred from flying areas, including Terran Liftoff's
  destination.
- `INST-BW-010`…`050`: the `Installation` entity, one-base-or-one-installation-per-area, the
  control semantics of `INST-BW-030`, destruction alongside bases (`REGR-BW-025`), and the
  Infested Command Center's base-less Infested Terran construction (`INST-BW-050`).
- **F8's audit:** every "controls an area" / "enemy present" query re-derived with installations in
  the picture, each decision written down with its rule citation — cross-checked against D11's own
  table so the two "is this thing on the board?" audits agree.
- **Stage I cards: The Overmind, Warp Gate** (both place an installation; the Warp Gate's
  end-of-Regrouping relocation is F6's third caller of the movement machinery).

**Rules:** `UNIT-BW-015`/`017`, `INST-BW-010`…`050`, `REGR-BW-025`.

**Exit:** a battle, a Regrouping cascade, and a conquest-point tally all behave correctly on a
board holding installations and restricted areas; `WIN-BG-090` elimination is explicitly tested
against an installation-only player *and* against a player holding only off-board units (D11).

### BW5 — Special orders reworked: the pool, strategic areas & the Star order

**Goal:** replace the base game's R&D-module placement gate with the pool, and close the Stage I set.

- `SPO-BW-025` supersedes `SPO-BG-020`/`SPO-BG-030`/`PLAN-BG-070`: any number of gold tokens may
  be *placed*; execution is what's gated.
- `SPO-BW-035`: `Player.specialOrderPool`, the reveal-time execute-or-Event-card choice
  (`EXEC-BW-055`), the `R&D modules + strategic areas controlled` allowance, and the pool's
  return at Regrouping step 4 (`REGR-BW-105`).
- `SPO-BW-037`: strategic areas, via D6's `executesAsSpecial` query, plus the "returned directly
  to unused orders" exemption.
- **D13's Star order**: `OrderType.STAR`, the execution-time type choice, its optional special
  treatment, and the `docs/rules.md` adopted-interpretation note.
- **Stage I card: The Sons Of Korhal** — and with it, the **Stage I completeness gate**: all 18
  Stage I cards authored, every one reachable in a real Setup, none withheld by availability.

**Rules:** `SPO-BW-025`/`035`/`037`, `EXEC-BW-055`, `REGR-BW-105`.

**Exit:** a Brood War round in which a player places three gold orders in round 1, executes none
(empty pool, no modules), and takes the Event-card option for each; a later round in which a
strategic area upgrades an ordinary Build order into a special one without consuming the pool; a
Mengsk player executes a Star order as a special Research order; and an assertion that the Stage I
Leadership pool is complete for all six factions.

### BW6 — The Defend order & guard tokens

**Goal:** the first order resolved during the Planning Phase.

- `Command.UseDefendOrder` (D7): a Planning-Phase placement that spends one of the player's four
  order turns and resolves immediately, the `PLAN-BW-055` stacking exception, `DEF-BW-050`'s
  once-per-phase flag, and the Event-card-option prohibition.
- `DEF-BW-030`'s embedded Move Units step — **F6's surgery**: making the Mobilize movement
  machinery reachable outside an `ExecutionFrame`, with `MOB-BG-030`/`040`'s rules intact and
  `MOB-BG-060`'s enemy-area clause structurally unreachable (the target area is friendly by
  `DEF-BW-020`). BW3 and BW4 have each already added a caller, so the extraction is informed by
  three real consumers rather than designed for one.
- `GuardToken` entity (12 in the box), `DEF-BW-070`'s loss-of-control discard, and
  `BTL-BW-035`/`DEF-BW-060`'s +2-health start-of-battle option riding `BattleFrame.battleWideBonus`
  (F9).

**Rules:** `DEF-BW-010`…`070`, `PLAN-BW-055`, `BTL-BW-035`.

**Exit:** a Planning Phase in which a player resolves a Defend order, transports units in, and
places a guard token; a later battle in that area where discarding the token grants +2 health in
every skirmish and is refused in combination with a second health bonus.

### BW7 — The new modules

**Goal:** `MOD-BW-110`'s three new module types, each with a real effect.

- `MOD-BW-120` Defensive: the Step-5 post-match-up unit switch (`BTL-BW-065`), with the
  front-line targeting restriction and the assist-unit exclusion.
- `MOD-BW-130` Assist: assist units exempted from area unit limits, both statically and when
  attacking (`UNIT-BG-010`, `MOB-BG-090`). Note Brood War adds two more assist units (Terran Medic,
  Protoss Dark Archon) to the base game's five.
- `MOD-BW-140` Offensive + `MOB-BW-135`: transport-destroying evasion of Limited Orbital Defense,
  overriding `MOD-BG-060` for that player and destroying *each* transport used.

**Rules:** `MOD-BW-110`…`140`, `BTL-BW-065`, `MOB-BW-135`.

**Exit:** each module measurably changes the rule it governs, with the base-game behavior
unchanged when the module isn't built.

### BW8 — The new combat keywords

**Goal:** `KEY-BW-240`…`280`, the state-invariant change Mind Control forces, and the new `Ability`
shapes BW9/BW10's cards will need.

- `KEY-BW-250` Cloaking as a printed unit trait (Lurker, Dark Templar) feeding the existing
  `KEY-BG-020`/`030` withdrawal machinery via `Ability.Innate` (D4).
- `KEY-BW-280` Sacrifice (Infested Terran, Scourge) at `BTL-BW-205`'s Resolve-Skirmishes timing —
  vehicle chosen here (D4), and **overridable per unit instance**, since Sarah Kerrigan's hero
  Infested Terran explicitly does not have it (F17).
- `KEY-BW-240` Collateral Damage as a card-granted `Ability` (**not** a unit trait — D4), including
  its three-way choice (enemy base / installation / all workers in the area) and its "triggers even
  if the unit later retreats" clause.
- `KEY-BW-260` Mind Control: D5's `Unit.mindControlledBy`, the `UnitQuery.controllerOf` audit
  across every control-flavored rule, the two-token cap per Protoss faction (2 physical tokens —
  the cap and the component count are the same fact), the original-owner Combat-deck draw, and
  `HERO-BW-070` immunity (asserted here, satisfied in BW10).
- `KEY-BW-270` Recharge on the existing `ON_CARD_DISCARDED` hook, with per-Action-Phase tracking
  on `Frame.ExecutionFrame` (F7).
- **F13's new `Ability`**: "your opponent must destroy one of his units matching <predicate>", with
  its per-card eligibility predicate and opponent choice.
- **F12's hand-limit overlay**, derived from `Player.playAreaTechnologies`.

**Rules:** `KEY-BW-240`…`280`, `BTL-BW-205`.

**Exit:** each keyword has a `Decider` test per branch and an `Applier` fold test; a
mind-controlled unit is proven to count for its controller in area control and for its owner in
component limits, and to draw from its owner's deck.

### BW9 — Brood War Combat & Technology cards

**Goal:** all 43 Combat and Technology card designs authored onto M9's `Ability` hierarchy —
the expansion's analogue of M9. Sub-milestones by race are likely.

- 19 Combat cards (Zerg 7, Terran 7, Protoss 5), `SET-BW-006`'s 20-cards-per-deck count as the
  completeness check.
- 24 Technology card designs / 34 physical copies, including the copies-differ cases the base game
  already handles (`SPO-BG-110`'s non-fungible copies: *Increased Reaver Capacity* ×3 and *Improved
  Flyer Attack* ×2 have **different printed text and values per copy**).
- The three F4 tech-required-unit unlock carriers on BW1's pluralized shape.
- *Maelstrom* on BW3's order-reveal reaction window (D12); *Infest Command Center*'s end-of-battle
  base→installation swap on BW4's `Installation` entity.
- Extend the `Ability` hierarchy only where a printed text genuinely has no existing variant. Known
  gaps beyond F13: *Optic Flare*'s final-attack-to-zero (conditional on the opponent having no
  supporting unit — `Ability.SetsBothAttackToZero` is close but not conditional), *Metabolic
  Boost*'s "if your front-line Zergling has sufficient strength to destroy an opposing ground unit"
  (a `GainCondition` over a *computed comparison*, not a printed fact), and *Pneumatic Carapace*'s
  "exceed the area's unit limit by 3 instead of 2" (`MOB-BG-090`).
- One faction-scoped Technology card: *Psionic Storm and Cloaking* is keyed to **Kerrigan**, not to
  Zerg, and enters play only via the Sarah Kerrigan hero granting it free. (Correction, `docs/plans/
  bw9-combat-technology-cards-plan.md §1.3` item 3: owner-confirmed no new `Catalog` field is
  needed — the card sits in Kerrigan's own Technology deck and is ordinarily purchasable, per
  Decision D6; it simply matches no unit until the Sarah Kerrigan hero exists.)

**Exit:** every printed Brood War Combat and Technology card has typed effect data or a written
justification for having none, the bar M9.8 set.

### BW10 — Heroes & Stage II Leadership cards

**Goal:** `HERO-BW-*` and the 12 Stage II cards, seven of which *are* heroes.

- `HERO-BW-010`…`070`: hero tokens on ordinary figures, gained from Stage II Leadership cards,
  legal-placement failure (`HERO-BW-040`), the destroy-a-friendly-unit fallback (`HERO-BW-050`),
  splash immunity (`HERO-BW-060`) as a constraint on `KEY-BG-190`'s casualty choice, and
  Mind-Control/destroy-ability immunity (`HERO-BW-070`).
- The seven heroes' own behavior (F17), including the three timings with no existing seam:
  *Gantrithor*'s on-destruction trigger, *Fenix*'s overridden Combat-card icon-match set, and
  *Torrasque*'s end-of-Regrouping respawn. Plus *Sarah Kerrigan*'s printed-trait suppression and
  free two-card research, and *The Norad II*'s Combat-deck search.
- The five non-hero Stage II cards: *Cerebrate Doggath* (a free 5th order each Planning Phase, plus
  an installation), *Hasten The End* (draw 4 Event cards), *Make Do With Little* (a free worker or
  transport per Build order; R&D and Supply modules each count double), *Tactical Mastery* (two
  special conquest-point tokens that make an area provide 1 conquest point — a runtime overlay on
  `AreaDef.conquestPoints`), *Khala Devotee* (move a stack's bottom order token to its top).

**Exit:** a hero survives a splash resolution that destroys a non-hero beside it and is refused as
a Mind Control target; each of the 12 Stage II cards has a `Decider` test.

### BW11 — Stage III Leadership cards & Brood War Event cards

**Goal:** the last card content — the 12 Stage III cards (which consume nearly every subsystem
built so far) and the 7 Brood War Event cards.

- **Stage III Leadership** (12 cards): *The Swarm Flies* / *Return To Aiur* (transport
  destruction / mass placement plus a one-round destruction immunity), *Teeming Spawn* /
  *Terran Civilization* (immediate free Build orders, free level-3 buildings, and
  execute-every-order-as-gold), *Subtle Influence* / *Deathblow* / *The Will Of The Conclave*
  (next-Planning-Phase order-placement modifiers, including one that constrains **opponents**),
  *Psi-Disruptor* / *Ultimate Sacrifice* (forced planet-wide retreat with destroy-if-unable; area
  wipe), *To The Bitter End* (opponents lose 2 conquest points), *Scorched Earth Policy* (free
  units plus a Collateral Damage grant), *Destiny* (skip this Regrouping Phase's two victory
  checks).
- **Brood War Event cards** (7), authored onto M11's existing `EventCardEffect`: *Desperate
  Measures* (a special order returns to unused instead of the pool — BW5), *Encrypted Data Chip* /
  *Xel'Naga Artifact* (resource tokens plus a free named-technology purchase — BW2, BW9),
  *Subtle Planning* (D3's deferred chooser — BW3's seam finally gets its consumer), *Fortified
  Position* (execute a Defend order — BW6), *Heroic Strategy* (a Strategy card under
  `REGR-BG-145`'s mutual exclusion, granting Collateral Damage conditionally — BW8),
  *Inspiring Leadership* (execute one of your **unused** Stage II Leadership cards — BW10).
- **Authoring audit**: every printed-text card of every family — Combat, Technology, Event,
  Leadership — has typed data or a written justification for having none, the same bar M9.8 set,
  now across all 92 designs.

**Exit:** zero cards with printed mechanical text and no typed effect.

### BW12 — Optional rules

**Goal:** `VAR-BW-150`…`190` as `Variant` flags.

- `VAR-BW-150`'s agree-before-setup framing and `VAR-BW-210`'s mutual-exclusion validated at
  setup, not encoded in the `Variant` type (as `Variant`'s own javadoc already commits to).
- `VAR-BW-160` Randomized Factions, `VAR-BW-170` Disposable Special Orders (a second execution
  path through BW5's pool), `VAR-BW-180`/`185` More Starting Planet Tokens / Larger Galaxy
  (including its 25-point Normal Victory clause), `VAR-BW-190` No Leadership Cards (which must
  interact correctly with BW3's Setup path and `VAR-BW-185`).

> **Adopted interpretation — `VAR-BW-185`'s "players do not use their special-victory Leadership
> card".** The card is *not choosable at all* under Larger Galaxy: since `LEAD-BW-070`/`WIN-BW-045`
> make holding it the sole route to a Special Victory, Larger Galaxy simply has no Special Victory
> — consistent with its raised 25-point Normal Victory threshold. When combined with `VAR-BW-190`
> (No Leadership Cards), that rule's own text resolves the overlap explicitly: the player "starts
> with the units listed on his special-victory Leadership card," i.e. the card is read *only* as a
> starting-unit roster and its Special Victory trait stays inert. Recorded as a note on
> `VAR-BW-185` in `docs/rules.md` when this milestone lands.
>
> Note the data makes `VAR-BW-190` cheaper than it reads: since the SV card also carries starting
> workers and transports (D2b), "start with the units listed on your special-victory card" resolves
> the whole starting roster from one card, with no fallback to `FactionSheetDef` needed.

**Rules:** `VAR-BW-150`…`190`, `VAR-BW-210` (the optional-rule half).

**Exit:** each flag measurably changes the rule it governs and is rule-ID-covered; illegal
combinations are refused at setup.

### BW13 — Survival & full-expansion integration

**Goal:** the Survival game mode, and proof the whole expansion holds together. **This is the
expansion's real close-out milestone** — everything but the scenario framework is done here.

- `VAR-BW-200` Survival (base-less elimination, removed-from-game bases, conquest points →
  resource tokens via BW2) — depends on `VAR-BG-010`…`030` Galactic Conquest from
  `docs/implementation-plan.md`'s M12.
- `VAR-BW-210`'s mutual exclusion between game modes and optional rules.
- Full-expansion golden replays; the BG/BW parity matrix (D1) audited end to end;
  `docs/api-reference.md` and `CLAUDE.md` brought current.

**Rules:** `VAR-BW-200`/`210`.

**Exit:** every `-BW-` ID except `SCEN-BW-*` is implemented **and** tested, every superseded
`-BG-` ID is still implemented and tested, and a full Brood War game — Leadership across all three
stages, installations, Defend orders, the special-order pool, the Star order, new modules and
keywords, heroes — runs end to end from a recorded command log.

### BW14 — Scenario framework (last, deliberately shallow)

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
  fact about the game. This plan's own D4 and F4 were wrong in exactly that way and the data caught
  both before a line of code — which is the argument, restated with evidence rather than analogy.
- **The wire break (BW2) second.** `Payment` touches seven commands and `RES-BW-105`'s tokens are
  a *Stage I Leadership* prerequisite; doing it before Leadership rather than after heroes means
  one refactor instead of a refactor plus a retrofit.
- **Leadership framework third because Setup blocks on it** (`GAL-BW-145`/`LEAD-BW-060`), not
  because it is easy. This is the mirror image of the base game's M6, which could come *after* the
  round loop precisely because base-game Setup had no downstream dependents. Keeping it early
  preserves the walking skeleton: a real Brood War game runs end to end at BW3, which is the only
  way F1's untested `Ruleset` bet gets exercised early enough to matter.
- **Leadership cards are scheduled by stage, and Stage I by dependency.** Stage I resolves at
  Setup, so it can't wait; Stage II is where the heroes live, so it pairs with `HERO-BW-*`; Stage
  III consumes nearly every other subsystem, so it comes after them. Four Stage I cards are
  authored later than BW3 with an explicit completeness gate at BW5, rather than stubbed twice.
- **The board (BW4) before the orders that move across it** (BW5/BW6): unit-limit restrictions and
  installations change what "a legal destination" and "controls an area" mean, and both the Defend
  order and the special-order pool read those meanings.
- **Card content (BW9–BW11) last among the mechanical milestones**, exactly as M9/M11 came after
  the systems they feed: a Leadership or Combat card whose effect needs a subsystem is cheaper to
  author once the subsystem exists than to stub twice. BW8 deliberately front-loads the *new*
  `Ability` shapes those cards need (F12, F13) so BW9–BW11 are authoring, not design.
- **Variants and game modes (BW12/BW13) after the rules they toggle**, unchanged from the base
  game's own reasoning: they are switches over a complete rule set, and half of `VAR-BW-*` toggles
  subsystems BW3–BW11 build.
- **Scenarios (BW14) are dead last and deliberately shallow.** They are the lowest-priority part
  of the expansion, no scenario content exists in any transcribed form, and the framework has no
  consumer until some does. Putting them last means BW13 is a genuine close-out: the expansion is
  playable and fully covered except for nine framework IDs with no content behind them.
- **The two core-invariant changes (D5 Mind Control, D11 off-board units) are audited against the
  same queries.** D11 lands at BW3 because Setup needs it; D5 at BW8 because Mind Control does; F8's
  installation audit at BW4 sits between them and cross-checks both. Three passes over "what counts
  as present in an area" is one more than ideal, but each is forced by its own milestone's
  dependency and each is cheaper than deferring the whole question.

---

## 8. Questions resolved during planning

Answered by the repo owner; recorded here so no future milestone re-litigates them. A1–A12 date
from this plan's original planning session; A13–A18 from the post-data review.

**A1 — A Defend order counts as one of the four Planning-Phase orders.** It is an exception to
stacking and to timing, not to the four-order budget. Folded into D7 and BW6, and recorded as a
note on `PLAN-BW-055` in `docs/rules.md`.

**A2 — Brood War does not add factions.** The same six leaders, with new abilities and restated
sheets — so `Faction` is unchanged and `FactionSheetDef`'s `(Faction, RuleSource)` keying (D2b)
holds. Confirmed by `bw_leadership_cards.ods`, whose six `faction` values are exactly the existing
`Faction` constants.

**A3 — No racial ability is restated,** with one exception that is already a `-BW-` rule: the
faction's individual (special) victory condition is no longer active by default, but comes from a
Stage I Leadership card choice (`LEAD-BW-070`, `WIN-BW-045`). Terran's hand limit and Liftoff,
Protoss Shields, Zerg Creep/Healing and `UNIT-BG-080`'s build limit all carry over unchanged.

**A4 — All component data will be supplied before implementation starts.** Delivered; §5 records
what arrived and in what form.

**A5 — Summon Archon / Guardian Aspect are replaced by new Brood War technologies.**
**Corrected by the data:** the replacements are *Lurker Aspect*, *Guardian And Devourer Aspect*,
and *Summon Archon and Dark Archon*; there is **no Destroyer unit**. Two of the three unlock two
units apiece with different destroy costs, so `TechRequiredUnitUnlock` does **not** survive
unchanged in shape — see F4.

**A6 — `VAR-BW-185` Larger Galaxy: the special-victory card is not used at all,** so Larger Galaxy
has no Special Victory; combined with `VAR-BW-190` it degrades to a starting-unit roster only. See
BW12's adopted-interpretation note.

**A7 — D8's `Payment` refactor is approved.** Seven commands' wire shape changes once — **at BW2**,
moved earlier than originally planned (see D8's data revision).

**A8 — D9's `AreaDef` refactor is approved.** Base-game `PlanetDef` consolidates at BW1; the data
confirms the four-field shape exactly.

**A9 — Mind Control's two-unit cap is Protoss-specific** — it is that card's own printed text, not
a general per-race rule, so no generic per-player cap is needed (BW8). A15 makes it a component
count as well.

**A10 — Scenarios are the last milestone and need not be fully worked out.** Split out as BW14,
deliberately shallow, with `SCEN-BW-080`'s items explicitly droppable.

**A11 — BW9 stays a milestone of this plan** rather than being promoted to its own doc. Still true,
though the card-content work is now three milestones (BW9, BW10, BW11) rather than one.

**A12 — The Cerebrate/Overmind/Warp Gate rules texts arrive with the BW1 data** and are authored
with their Leadership cards; BW4 builds only the installation *entity*. Confirmed — the texts are on
the cards in `bw_leadership_cards.ods`, exactly as `INST-BW-040` says.

**A13 — Order tokens: one Defend token per faction; one Star token, Mengsk only.** The Defend
token's count and `DEF-BW-050`'s once-per-phase cap are the same constraint from two directions.
The Star order is obtainable only via Mengsk's *The Sons Of Korhal* Stage I Leadership card, and has
no rule in `docs/rules.md` at all — see D13.

**A14 — Terran Starport I is unchanged under Brood War.** The Brood War token is physically larger
but identical in content, so the base-game `(terran, STARPORT, 1)` row stands as-is under both
rulesets despite `SET-BW-007`'s removal list naming "Starport I–III". No BW replacement row is
needed and none is missing.

**A15 — Component counts: 2 Infested Command Centers per Zerg faction; 12 guard tokens; 2 mind
control tokens per Protoss faction.** Hero tokens, the Overmind/Cerebrate/Warp Gate tokens and
Mengsk's two special conquest-point tokens are supply-unconstrained by construction — no reachable
game state can demand more than the box provides — so they get no `UNIT-BG-050`-style limit.

**A16 — `bw_units.csv`'s `keywords` column covers Detector too;** it simply occurs on no Brood War
unit, so an always-false reading is correct and is not an Assist-style transcription gap.

**A17 — Protoss Robotics Bay I → Corsair is correct as transcribed,** despite the Corsair being a
flying unit on what was the base game's Reaver track. `bw_buildings.ods` stands as authored.

**A18 — Collateral Damage is card-granted, not a printed unit trait** (established by the data, not
by a separate ruling, but recorded here because it reverses a locked-in decision). See D4.

### Still open

Nothing blocking. Two items to settle at their own milestone rather than now: Sacrifice's vehicle
(`Ability.Innate` variant vs. plain `boolean`), decided at BW8 against the timing it actually needs
(D4); and whether `SCEN-BW-080`'s scenario items are built at all, decided at BW14 (A10).

---

## 9. Deferred / explicitly out of scope

- **Individual scenario setups** (`docs/rules.md`, "Scope of this pass") — data, not code.
- **`VAR-BG-*`** base-game variants — `docs/implementation-plan.md` M12.
- **Networking, UI, persistence** — outside the engine's scope entirely, unchanged since M0.
