# M9 combat cards & keywords plan — detailed record

Every printed ability on every Combat and Technology card, expressed as typed data and dispatched
through the effect/hook system — which is born here, not at M8.

M8 built the nine-step battle driver and deliberately never read `CardDef#cardText`. M9 is the
milestone that reads it. The seam is mechanical: **if M9 adds a keyword-specific `if` to the M8
driver, the design has been violated.** Keywords are handlers, registered against named hook
points; the driver stays keyword-blind.

---

## Why the effect system lands here rather than at M8

`docs/implementation-plan.md` originally retired "bet 3" (the effect/hook system) at M8, on the
stated reasoning that its API should be "shaped by real combat handlers instead of speculation".
The M8/M9 re-split (see `docs/plans/m8-combat-core-plan.md`, "Why M8 and M9 were re-split") moved
every ability to M9 — and with it, every real handler. M8's only remaining hook candidate was the
attack/health computation, a single call site with a single implementation.

So the original *reasoning* is what puts the system here: at M9 there are roughly 60 real ability
instances across three races to shape the API against, including several that stress it hard. M8
therefore implemented `BTL-BG-160`/`170` as an ordinary `engine.rules` predicate, and M9.1's first
act is to route that predicate through the hook pipeline without changing its behavior.

---

## Confirmed scope boundary

**In scope:** all `KEY-BG-*` keywords; `BTL-BG-030` (start-of-battle abilities), `BTL-BG-210`
(ability timing), `BTL-BG-220` (simultaneous-ability ordering), `BTL-BG-240` (splash resolution);
`BTL-BG-160` terms (2) and (3), which M8 left evaluating to zero; `BTL-BG-180`'s ability gating,
whose icon match M8 already computes and carries on the event; `BTL-BG-290`'s all-Assist exception,
which M8 cites as unreachable.

**Card ability authoring in scope:** all 54 standard/reinforcement Combat-card designs **and** all
Technology-card designs. A Technology card in a Combat deck *is* a Combat card (`RCH-BG-060`), and
the Technology cards carry the hardest abilities in the game — `Stasis Field` nullifying both
players' attack values, `Lockdown` and `Dark Swarm` stripping attack capabilities, `Spawn
Broodling` forcing an opponent's choice, `Nuke` reaching into the splash step. Designing the
`Ability` hierarchy against only the plain Combat cards would design it against the easy half of
the data and guarantee reshaping later. Nothing can *purchase* a technology until M10, but every
Technology ability is fully testable here from a fixture that seeds one into a Combat deck.

**Out of scope:**

- **All `-BW-` rules.** `KEY-BW-240`…`280` (Collateral Damage, Cloaking as a unit trait, Mind
  Control, Recharge, Sacrifice), `BTL-BW-035`/`065`/`205`, `MOD-BW-*`. M12 per the standing BG/BW
  convention. Handlers gate on `Ruleset`; no BW branch is authored.
- **Technology *purchase*** (`RCH-BG-050`/`060`/`070`/`080`) — M10.
- **`MOD-BG-040`/`050`** (Air Support: Cloaking Detector, Anti-aircraft Defenses) — M10, per M8's
  own scope decision. They will land as three ordinary handlers on the hook points M9 establishes.
- **`SPO-BG-070`/`080`** (Special Mobilize's extra card draws and +1 attack) — M10.
- **Event-card effects** — their own milestone. See "The Event-card gap" below.

---

## The Event-card gap (a finding, and the new M11 milestone)

`RegroupingDecider.java:355` states that Event-card effects "are content-free no-ops until the hook
system, **M8+**". Reading every milestone M0–M13, **no milestone actually claims them.** All 39
Event-card designs in `docs/data/event_cards.ods` carry real rules text with real mechanical
effect: `Flawless Defense Plan` grants +2 health in each skirmish of a battle; `Retreat` cancels a
battle outright before cards are drawn; `Scouting Party` grants free units; `Stalling Tactic`
grants a conquest point; `Stellar Maelstrom` destroys transports on a route. M5.5 implemented
`REGR-BG-140`'s *flow* correctly and left every card's content inert.

This is a milestone-sized hole, agreed to become **its own milestone** rather than being folded
into M9 or M10.

**Placement, settled: it becomes `M11`, after M10.** The natural reading of "after M9" would slot
it immediately after this milestone, but a dependency audit places it after M10
(Research/technologies/modules/special orders) instead:

- `Base Construction` — "immediately purchase one building or module at a discount" → needs M10's
  purchase flow.
- `Technological Advance` / `Technological Breakthrough` — "purchase/receive the technology of your
  choice" → needs M10's `RCH-BG-050`/`060`.
- `Unconventional Strategy` — "use each of your special orders each Planning Phase, no matter how
  many R&D modules" → needs M10's `SPO-BG-*` and `MOD-BG-030`.

Placing it after M10 means every Event card lands with its dependencies already present and none
need stubbing.

At the time this milestone was scoped, it was numbered **`M10.5`** rather than inserted as a new
`M11`, so nothing downstream would renumber: a since-removed "Persistence upgrade" milestone held
`M11`, with Brood War at `M12` and variants at `M13`. A sequential insert would have rewritten 52
references across 8 Java files and 4 *finished* plan docs (m4–m7), where changing "M12" to "M13"
would edit a historical record rather than a forward plan. The project already uses fractional
numbering throughout (M4.1…M6.10), and the `.5` was self-documenting: it marked a milestone added
after the original plan was written.

That constraint no longer applies: persistence — how history is stored, durable command logs,
undo/reconnection caches — was found to never be this engine's responsibility (it belongs to
whatever server wraps `Engine`), so the "Persistence upgrade" milestone was removed outright
rather than renumbered. With `M11` free, this milestone was renumbered from `M10.5` to `M11`;
Brood War and variants keep their existing `M12`/`M13` numbers unchanged.

---

## Full base-game rule inventory (verbatim, BG only)

### Effects & abilities (`KEY` prefix)

- **`KEY-BG-010`** A special ability granted to a unit by a Combat card lasts only until the end of
  the current skirmish.
- **`KEY-BG-020`** **Cloaking:** when a unit with cloaking would be destroyed in a skirmish, it is
  not removed; instead, during the Destroy Units step, its controller may withdraw it — removing it
  from the battle and moving it to a friendly or empty area on the active planet.
- **`KEY-BG-030`** A withdrawing cloaked unit with no eligible area, or whose move would exceed the
  destination's unit limit, is destroyed instead.
- **`KEY-BG-040`** **Detector:** cancels the cloaking ability of enemy units in the same skirmish;
  one front-line or supporting unit with detector suffices.
- **`KEY-BG-050`** **Cancel:** a canceled card is sent to its owner's discard pile and its effects
  are ignored.
- **`KEY-BG-060`** Cancel abilities resolve before other abilities; if both players have them, the
  attacker's resolve first.
- **`KEY-BG-070`** **vs.:** a benefit preceding "vs." takes effect only if the opposing front-line
  unit matches the description following it.
- **`KEY-BG-080`** **Assist:** a unit with assist is always a supporting unit, never a front-line
  unit, and is left out of the attacker's initial match-ups.
- **`KEY-BG-090`** When assist units are present on both sides, both players assign supporting units
  (attacker first, then defender).
- **`KEY-BG-100`** Assist exception: if *all* of a player's units in a battle have assist, one is
  chosen as the front-line unit; that battle then has only one skirmish.
- **`KEY-BG-110`** **Gain:** a card instructing a player to gain attack and/or health adds that
  amount to his total, sometimes conditional on his front-line unit's type.
- **`KEY-BG-120`** **Return to your technology deck:** the card returns to its owner's Technology
  deck after use instead of being discarded; it can be re-acquired later.
- **`KEY-BG-130`** **Place in your play area:** such a Technology card is placed face-up when
  purchased (not shuffled into the Combat deck) and triggers as specified.
- **`KEY-BG-140`** **Splash damage:** not resolved during an individual skirmish; it accumulates
  across all skirmishes and resolves at the end of the battle.
- **`KEY-BG-150`** Splash is triggered when a side whose card bears the keyword destroys at least
  one opposing unit during the Destroy Units step of a skirmish.
- **`KEY-BG-160`** If an opposing unit is destroyed, *each* friendly card with the keyword in that
  skirmish triggers (a standard and a reinforcement both bearing it both trigger).
- **`KEY-BG-170`** Triggered splash cards are placed face-up near the battle to count them;
  untriggered splash cards are discarded normally.
- **`KEY-BG-180`** The keyword is always preceded by "ground", "flying", or "ground/flying",
  restricting the destroyed unit's type.
- **`KEY-BG-190`** Resolving splash: for each triggered card, the affected opponent must choose and
  destroy one of his units that survived the battle, of the specified type. The attacker resolves
  his first, then the defender.
- **`KEY-BG-200`** A player must destroy as many units as possible, applying ground-restricted and
  flying-restricted cards before ground/flying cards.
- **`KEY-BG-210`** After a triggered splash card is resolved it goes to its owner's discard pile.
- **`KEY-BG-220`** Destroying a cloaked unit still triggers splash even though the cloaked unit
  withdraws; cloaking allows withdrawal during a skirmish, not during splash resolution.
- **`KEY-BG-230`** **Specialty support icon:** found only on reinforcement cards; the ability may be
  used if the portrayed unit is in the skirmish as either the front-line or a supporting unit.

### Battle rules M8 deferred to M9

- **`BTL-BG-030`** Step 2: "start of battle" abilities, attacker first then defender; each player
  may use only **one** per battle even if several are available.
- **`BTL-BG-160`** terms (2) and (3): bonuses from the standard card's special abilities, and
  bonuses from any reinforcement card. *(M8 shipped terms (1) and (4).)*
- **`BTL-BG-180`** A standard card's special ability applies only if one of its unit icons matches
  the player's front-line unit; otherwise the ability is ignored. *(M8 computes the match and
  carries it on the event; M9 consumes it.)*
- **`BTL-BG-210`** A card whose effect specifies a timing (printed in italics) resolves at that time
  instead of during sub-step (b).
- **`BTL-BG-220`** Simultaneous abilities: the attacker's resolve before the defender's; otherwise
  clockwise from the first player; a player orders his own.
- **`BTL-BG-230`** *(exception clause only)* Triggered splash cards are not discarded during the
  skirmish. *(M8 shipped the main clause.)*
- **`BTL-BG-240`** Step 8: apply casualties from triggered splash damage cards.
- **`BTL-BG-290`** *(exception clause only)* If all remaining defending units have Assist, the
  attacker is victorious and the defender retreats instead.

---

## The hook-point catalogue, derived from the real card data

This is the evidence base for the hook API, read off the 39 Event, 54 Combat and ~40 Technology
card texts rather than guessed. Each hook point below is named by at least two real cards.

| Hook point | Fires | Real consumers |
|---|---|---|
| `startOfBattle` | `BTL-BG-030`, step 2 | Consume, Observers, Scanner Sweep, Flawless Defense/Attack Plan, Retreat (event), Advanced Reconnaissance |
| `cardPlayConstraints` | before step 6 | Parasite (opponent must play face-up), Advanced Reconnaissance (opponent plays first *and* face-up) |
| `onCardsRevealed` / cancel | `BTL-BG-150`, before all other abilities (`KEY-BG-060`) | Hallucination, EMP Shockwave |
| `modifyCapabilities` | before value computation | Lockdown, Dark Swarm (units lose ground/air attack capability mid-skirmish) |
| `modifySupport` | before value computation | Ensnare (opposing support values reduced to 0) |
| `computeValues` | `BTL-BG-160` sub-step (b) | the bulk of all cards; Stasis Field (sets both finals to 0) |
| `grantKeyword` | during value computation | Burrow, Cloaking Field (Terran & Protoss), Psionic Storm, Plague, Ensnare, Parasite |
| `endOfDestroyUnits` | `BTL-BG-210` timing | Scourge, Nuke, Spawn Broodling |
| `onUnitDestroyed` | `KEY-BG-150`, splash trigger | every splash-bearing card |
| `resolveEndOfBattle` | `BTL-BG-240`, step 8 | splash resolution; Nuke's extra casualties |
| `onCardDiscarded` | `BTL-BG-230` | `KEY-BG-120` "return to your technology deck" (Increased Carrier/Reaver Capacity, Nuke) |
| `afterMobilizeMove` | outside any battle | Recall ("after moving units during a Mobilize order") |

**Two structural consequences.**

1. **The effect system is not battle-only.** `Recall` fires during a Mobilize order with no battle
   in sight, and several Event cards fire in Planning and Regrouping. The registry must not be
   scoped to `BattleFrame`.
2. **Value computation cannot be a flat sum.** `BTL-BG-160` reads as an additive sum of four terms,
   but `Stasis Field` *sets* both players' final attack to 0 and `Ensnare` *zeroes* opposing
   support. The pipeline needs ordered, layered modifiers — capability changes, then support
   changes, then additive bonuses, then overrides — not `sum(terms)`. This is the single most
   important thing M8's ordinary predicate must be refactored into at M9.1.

---

## Codebase findings that drove the design

### Finding 1 — `cardText` is already captured verbatim and is the authoring source

Every `CardDef` has carried `cardText` since M6.10 as deliberately inert data. M9 does not parse it
— parsing English is neither deterministic nor testable. It is the **human authoring reference**:
each card's typed `Ability` list is hand-written against its printed text, and the text stays in
the record as the reviewable ground truth a test can be read against.

### Finding 2 — `TechnologyOutcome` already models `KEY-BG-130`

`TechnologyOutcome` is a sealed pair of `JoinsCombatDeck` and `PermanentPlayAreaEffect`, and the
ODS `type` column already distinguishes `play_area` cards. So `KEY-BG-130`'s "place in your play
area" is *modeled* but has no behavior. M9.5 gives the play-area cards their triggers; M10 gives
them their purchase path.

### Finding 3 — `KEY-BG-120` has no home in state yet

"Return to your technology deck after use" applies to `Increased Carrier Capacity`, `Increased
Reaver Capacity` and `Nuke`. `Player` has `combatCardDrawPile`, `hand` and `discardPile` — but the
Technology deck is a catalog-derived pool, not a per-player mutable state field. M9.5 must
establish where a returned card lives. This is the one genuine new state shape M9 needs.

### Finding 4 — Assist reaches back into M8.3's formation code

`KEY-BG-080` removes assist units from the attacker's match-up pool entirely; `KEY-BG-100` collapses
an all-assist side to a single skirmish; `KEY-BG-090` makes both-sides support assignment (M8's
`CBT-BG-100` "normally only one player" observation) actually reachable; `BTL-BG-290`'s exception
inverts the outcome. No base-game *unit* has assist printed on its Faction Sheet — it arrives via
card abilities — so M8's formation code is correct as shipped, and M9.6 extends it rather than
correcting it. Sequencing Assist late (Decision 4) keeps that extension against a proven API.

### Finding 5 — splash is the only cross-skirmish accumulator in the base game

Everything else in `KEY-BG-*` is skirmish-local and dies at `KEY-BG-010`'s end-of-skirmish
boundary. Splash alone accumulates into a battle-level collection (`KEY-BG-140`/`170`) and resolves
at step 8. M8's `BattleFrame` already reserves a `triggeredSplash` collection for exactly this, so
M9.7 fills a slot rather than reshaping the frame.

---

## Decisions locked in

**1. Abilities are typed data, hand-authored, with no code escape hatch.** A sealed `Ability`
hierarchy in `engine.catalog`, authored per card alongside the existing `cardText`. Every genuine
one-off gets its own record variant — `Nuke`, `Scourge`, `Stasis Field`, `Spawn Broodling` included
— rather than routing to a `CustomAbility(cardId)` handler. The deciding argument is
`docs/architecture.md` §10: the catalog is exported to clients by `CatalogExporter`, and a Java
handler object can never be exported, whereas typed data can. It also keeps the hierarchy
exhaustively `switch`-able (so a new variant fails the build until every dispatcher handles it) and
serializable. Cost: perhaps 6–10 extra records for cards appearing once or twice each. Accepted.

**2. M9 authors Technology-card abilities; M10 makes them purchasable.** Per the scope boundary
above — a Technology card in a Combat deck is a Combat card, the hardest abilities live there, and
they are fully testable from a seeded fixture without any purchase flow.

**3. The effect/hook registry is not scoped to battles.** `Recall` (`afterMobilizeMove`) and the
Event cards prove the hook points span phases. The registry lives in `engine.effect` and is
dispatched from wherever the relevant fact is decided, per `docs/architecture.md` §9's dependency
direction (`reduce → effect`, `effect → state/catalog/query/rules`).

**4. M9 is sequenced hook-system → skirmish-local keywords → Assist → Splash.** Build and prove the
API on the local keywords first, then take the two structurally invasive families last, when the
API is proven and the blast radius is understood. Assist precedes Splash because Assist changes
formation (early in the battle) and Splash changes step 8 (late).

**5. Hook dispatch runs through `decide`'s existing cascade loop.** Per `docs/architecture.md`
§3.1: each hook reaction is one more automatically-implied fact, emitted as an event and folded
through `Applier.apply` before checking what fires next. No new control-flow mechanism is invented,
and `CLAUDE.md`'s non-negotiable #5 holds — every hook handler is rule evaluation and therefore
lives in `decide`, never in `apply`.

**6. Value computation becomes an ordered modifier pipeline, not a sum.** Per the hook catalogue's
second structural consequence. The order is: capability modification → support modification →
additive bonuses → absolute overrides. M9.1 refactors M8's flat predicate into this shape as its
first act, with M8's tests unchanged and still passing — a behavior-preserving refactor that proves
the pipeline before any keyword uses it.

---

## The eight sub-milestones

### M9.1 — The `effect` package: hook registry, `Ability` hierarchy, and the value pipeline

**Goal:** the system, with zero behavior change. The riskiest design work, done against no
keywords, so a mistake is cheap to correct.

- `engine.effect`: the hook registry and dispatch, keyed by the hook points in the catalogue above.
- `engine.catalog.Ability`: the sealed hierarchy, initially with only the variants M9.2 needs.
- Refactor M8's attack/health predicate into Decision 6's ordered pipeline. **M8's entire test suite
  passes unchanged** — this is the acceptance criterion.
- `KEY-BG-010`: an ability granted by a card lasts only to end of skirmish. Encoded as the pipeline's
  lifetime boundary, so no handler can accidentally leak state across skirmishes.

**Exit:** the hook system exists, dispatches, and computes exactly what M8 computed.

**As implemented.** `engine.catalog.Ability` is a new sealed interface with exactly one variant,
`Gain(int attackBonus, int healthBonus)` (`KEY-BG-110`'s unconditional case; the conditional "vs."
form, `KEY-BG-070`, is left for M9.2 to design as its own variant) — the minimum Java requires a
sealed type to have, and the first thing M9.2 needs. It carries no dependency on `engine.effect`
(catalog depends on nothing, per `docs/architecture.md §9`); no `CardDef` yet carries a non-empty
ability list — that per-card wiring is M9.2's.

`engine.effect` gained three files. `HookPoint` is a 12-value enum naming every hook point from
this doc's own catalogue table, so the full seam is named up front even though only one point gets
real dispatch this sub-milestone. `HookRegistry.pointOf`/`.at` is the "registration" the design
calls for: since `Ability` is plain data (Decision 1), there is nothing to register *as code* —
`HookRegistry` itself is the exhaustive `switch` deciding which point each `Ability` variant fires
at (`Gain` → `COMPUTE_VALUES`), so a new variant fails the build here until this file says where it
fires. `ValuePipeline.compute` is `BTL-BG-160` sub-step (b) reshaped into Decision 6's four ordered
stages (capability modification → support modification → additive bonuses → absolute overrides);
today only the additive-bonus stage has a real consumer (`Gain`), so the other three stages are
identity functions with a Javadoc pointer to the M9.4 abilities that will fill them
(Lockdown/Dark Swarm, Ensnare, Stasis Field respectively) — deliberately not pre-built ahead of
those variants existing.

The refactor is a new caller, not a changed method: `CombatValueRules.finalValues` is untouched
(term (1)/(4) — the base card value and support total), so `CombatValueRules` and its own test
class (`CombatValueRulesTest`) are byte-for-byte unmodified. `BattleDecider.sideResult` now calls
`ValuePipeline.compute` instead, passing an empty `PVector<Ability>` (`TreePVector.empty()`) at
its one call site — so `BattleDeciderTest` and every M8 golden replay observe identical output,
satisfying the acceptance criterion directly rather than by inspection alone. `KEY-BG-010` is
encoded structurally: neither `ValuePipeline` nor `HookRegistry` has a field, cache, or other seam
that could carry an ability's effect past the single call it was supplied for — proven by a direct
test (`ValuePipelineTest.anAbilitySuppliedForOneCallHasNoEffectOnANextCallThatOmitsIt`) rather than
left as an incidental property of the code shape.

New tests: `AbilityTest` (a plain serialization round-trip, matching every other catalog type's own
convention), `HookRegistryTest`, and `ValuePipelineTest` (zero-behavior-change parity against
`CombatValueRules.finalValues` for both the major- and minor-value cases, a real `Gain` bonus
applying correctly, and the `KEY-BG-010` statelessness proof). `RuleCoverageReportTest`'s milestone
snapshot renamed `m3ThroughM87…` → `m3ThroughM91…`, gaining `KEY-BG-010`/`KEY-BG-110`'s first real
citations (184 implemented/tested, up from 182). `./gradlew verify` is clean: 652 tests, no
regressions — `CombatValueRulesTest` and `BattleDeciderTest` pass completely unmodified.

### M9.2 — Value-modifying abilities (the bulk of the card set)

**Goal:** `BTL-BG-160` terms (2) and (3), which M8 left at zero.

- `KEY-BG-110` **Gain** (+N attack / +N health), `KEY-BG-070` **vs.** (conditional on the opposing
  front-line unit's type), and `BTL-BG-180`'s ability gating (consuming the icon match M8 already
  carries on the event).
- Reinforcement bonuses (`BTL-BG-160` term 3), on top of M8's eligibility checks.
- Base-relative conditions: `Bunker`, `Shield Battery`, `Sunken Colony` ("if you have a base in the
  area of the battle").
- Covers the large majority of all 54 Combat-card designs.

**Exit:** every purely additive/conditional card computes its real values.

**As implemented.** `engine.catalog.GainCondition` is a new small sealed hierarchy — four
primitive gates (`OwnFrontLineIs`, `OpposingFrontLineType` [`KEY-BG-070` **vs.**],
`OwnSupportingUnitPresent`, `OwnBaseInBattleArea`) that AND together on an `Ability.Gain`, rather
than one `Ability` variant per printed condition-combination: `KEY-BG-070`/`KEY-BG-110` both
describe the same additive-bonus mechanic gated by different printed text, and real cards combine
two conditions at once (e.g. "if your front-line unit is a Dragoon, gain +1 attack vs. a flying
unit" is `OwnFrontLineIs` + `OpposingFrontLineType` together) — composing primitives covers every
printed combination without a combinatorial explosion of near-duplicate `Gain`-shaped variants.
This reads as a refinement of Decision 1 rather than a departure from it: Decision 1's own driving
concerns (catalog exportability, exhaustive `switch`-ability, serializability) all hold for
`GainCondition` exactly as they do for `Ability` itself, and `HookRegistry`'s classification switch
is untouched — conditions don't change *where* an ability fires, only whether it applies once
there. `Ability.Gain` gained a third field, `conditions: PVector<GainCondition>` (empty = the
unconditional case), via a new 2-arg secondary constructor delegating to the 3-arg canonical one —
every M9.1 call site (`new Ability.Gain(attack, health)`) compiles unchanged, the same secondary-
constructor convention `Frame.BattleFrame` already established across M8's own sub-milestones.

`CardDef.CombatCard.Standard`/`Reinforcement` and `TechnologyOutcome.JoinsCombatDeckAsStandard`/
`AsReinforcement` each gained an `abilities: PVector<Ability>` field the same way — a legacy
constructor defaulting to empty keeps every M8.1-vintage call site (`CatalogFixtures`'s own
`COMBAT_CARD_1`/`TECH_CARD_1` stub, `CatalogExporterTest`, `CombatValueRulesTest`) compiling with
no edits. `CatalogExporter` needed no changes at all beyond bumping `CATALOG_SCHEMA_VERSION` to 17
and regenerating the golden file: its reflection-based walk already serializes any `PVector`
(a `Collection`) and any sealed record (tagged `"kind"`) generically, so `Ability`/`GainCondition`
export correctly with zero exporter-specific code.

`engine.effect.ValuePipeline.compute` now takes `standardAbilities`/`reinforcementAbilities` as two
separate lists rather than one pre-merged one, because `RuleId.BTL_BG_180`'s gate on the *standard*
card's own abilities needs `majorUsed` — computed early, directly from `standard.matchingUnits()`
against `frontLine`, before stage 1/2 run (both are still identity functions, so recomputing the
same one-line predicate `CombatValueRules.finalValues` also computes internally costs nothing and
duplicates no branching logic). A reinforcement's abilities carry no further gate inside the
pipeline at all: the caller (`BattleDecider.sideResult`) only ever supplies them once
`CombatValueRules.reinforcementEligible` already holds, so `RuleId.BTL_BG_090`/`100`'s eligibility
check and `RuleId.BTL_BG_180`'s icon-match check stay each in their own place rather than merging
into one combined gate. `sideResult` itself was reordered to compute `reinforcementEligible`
*before* building the ability list (previously it ran after `ValuePipeline.compute`, when M8 had
no ability data to gate) and gained one new query, `ConstructionQuery.hasFriendlyBaseInArea` (the
mirror image of the existing `hasEnemyBaseInArea`), for `GainCondition.OwnBaseInBattleArea`
(Bunker/Shield Battery/Sunken Colony). `Decider`/`Applier`'s split is untouched: every fact
`ValuePipeline` needs was already computable inside `decide` from state already in scope, and
`Event.SkirmishCardsRevealed.SideResult` already carried plain `finalAttack`/`finalHealth` ints, so
`Applier` still just installs whatever `decide` computed, unchanged since M8.5.

**Card authoring, by scope.** Every `KEY-BG-110`/`070` case among the 54 Combat-card designs plus
the in-scope Technology cards got a real `Ability.Gain`: both halves of the "vs." + own-front-line
combination (Zerg Combat 5, Terran Combat 9/15, Protoss Combat 5), the plain "vs." cases (Protoss
Combat 7/9, Terran Combat 2/3, Zerg Combat 6), the plain own-front-line cases (Terran Combat
11–14/16, Zerg Combat 7/9), the "if you have a supporting unit" case (Zerg Combat 17/18, a
condition this milestone's own scope list didn't name up front but that `KEY-BG-110`'s "sometimes
conditional" text already covers), the two unconditional reinforcement cases (Protoss Combat
17/18), and the three base-relative Technology cards (Bunker, Shield Battery, Sunken Colony —
Sunken Colony combining `OwnBaseInBattleArea` with `OpposingFrontLineType(GROUND)`). Four more
Technology cards (Psionic Storm, Irradiate, Ensnare, Improved Carapace) carry a genuine printed
`Gain` alongside a keyword this milestone doesn't cover yet (Detector, Splash, support
nullification) — each got only its `Gain` portion authored now, with the rest of its `cardText`
left for M9.4/M9.7 to fill in as a second `Ability` list entry, since a card's `abilities` list is
additive across sub-milestones by design, not a single milestone's one-shot transcription. Every
card whose *entire* printed ability is out of scope (Cancel: Hallucination, EMP Shockwave; Splash:
the fifteen-plus splash-bearing standard/reinforcement/technology cards; Cloaking/Detector: Burrow,
Cloaking Field ×2, Parasite; capability-stripping: Lockdown, Dark Swarm; support-override: Stasis
Field; end-of-Destroy-Units-step: the three Scourge standard cards, Spawn Broodling, Nuke;
start-of-battle/play-area: Consume, Observers, Recall, Defense Matrix, Scanner Sweep, Guardian
Aspect, Metabolic Boost, Summon Archon) keeps an empty `abilities` list, unchanged from M9.1,
exactly as `docs/plans/m9-combat-cards-keywords-plan.md`'s own sub-milestone map assigns.

**A genuine finding, left open.** Terran Combat 17/18's printed text — "Gain +1 health and, if
able, move one worker from your Worker Pool to your Unavailable Pool" — names a state shape
(`docs/rules.md` has a `Worker Pool` but no `Unavailable Pool` anywhere) that no rule ID in
`docs/rules.md` currently describes, unlike `KEY-BG-120`'s already-named-but-unmodeled Technology
deck return (M9's own Finding 3). Only the card's `Gain(0, 1)` portion is authored; the worker-move
clause is left as unauthored `cardText` with an inline comment flagging the gap, since it affects
no `BTL-BG-160` value and inventing a state shape for a single card's flavor mechanic on the spot
would be exactly the design-on-the-fly `CLAUDE.md` warns against — a real gap for a future
milestone (or its own standalone fix) to size and place, not this one to guess at.

**Resolved (post-M11.6, pre-M12 standalone fix).** `docs/rules.md` gained `KEY-BG-290` ("Move a
worker to the Unavailable Pool"), and Terran Combat 17/18 now also carry `Ability
.MovesWorkerToUnavailablePool` — classified at `HookPoint.END_OF_DESTROY_UNITS` and resolved by
`BattleDecider` alongside Scourge/Nuke (once per skirmish, independent of destruction), applied via
a new `Event.WorkerMovedToUnavailablePool`. See `CLAUDE.md`'s own "Current status" gap-fix bullet.

**A standalone correction, in the same pass.** M8.6's `EngineTest` golden replay
(`aFullRoundWithARealResolvedBattleAndAMandatoryRetreatFoldsThroughRegroupingIntoTheNextPlanningPhase`)
scripted its Battlecruiser side onto Terran Combat 12 (`RAYNOR` pool index 11), which M9.2's own
authoring gives a real `Gain(+1 attack, +1 health)` ability ("if your front-line unit is a
Battlecruiser, gain +1 health and +1 attack") — enough to let that side destroy the attacking
Ultralisk outright and invalidate the test's whole scripted "both survive, mandatory retreat"
narrative. Fixed by pointing the fixture at Terran Combat 11 (index 10) instead: its own printed
ability ("...gain +1 health", no attack bonus) computes to the exact same final (7, 8) the test
already hardcoded, so the fix is a one-line index change plus a comment, not a rewritten test.

New tests: `engine.catalog.GainConditionTest` (serialization round-trips for all four variants,
matching every other catalog type's own convention); `AbilityTest` gained the 2-arg constructor's
unconditional-shape proof and a `Gain`-with-conditions serialization round-trip;
`ValuePipelineTest` gained six cases — `RuleId.BTL_BG_180`'s standard-card gate (silent in the
minor-values case), an eligible reinforcement's unconditional term-(3) bonus, `RuleId.KEY_BG_070`'s
own vs.-type gate, a real-catalog-data proof of `RuleId.KEY_BG_110`'s own-front-line condition
(`ZERG_STANDARD_GUARDIAN`'s Ultralisk-only bonus, contrasted against the Guardian front-line case
`BattleDeciderTest` already exercised at M8.5), and both the base-in-area and supporting-unit-
present conditions; `BattleDeciderTest` gained three `Command.ResolveSkirmish`-level cases proving
the same real catalog data end to end through the real facade (own-front-line gain, an eligible
reinforcement's gain, and the vs.-type gate), each asserting only the `Event.SkirmishCardsRevealed`
reveal event rather than the full destruction/outcome cascade, which isn't what those tests are
about. `./gradlew verify` is clean: 667 tests (up from 652), no regressions; rule coverage is 185
implemented/tested (up from 184 — `KEY-BG-070` is the only newly-cited rule ID, since `KEY-BG-110`
was already cited at M9.1 and `BTL-BG-180` was already implemented+tested since M8.7).

### M9.3 — Cancel, timing, and simultaneous-ability ordering

**Goal:** the resolution-order rules — the part most likely to produce subtle, order-dependent bugs,
taken early while the API is still malleable.

- `KEY-BG-050`/`060` **Cancel** (Hallucination, EMP Shockwave), resolving before all other abilities,
  attacker's before defender's.
- `BTL-BG-210` timing cards: an italic-timed effect resolves at its stated time, not sub-step (b).
- `BTL-BG-220` simultaneous ordering: attacker before defender in battle; clockwise from the first
  player otherwise; a player orders his own.
- `endOfDestroyUnits` hook and its three consumers: Scourge, Nuke, Spawn Broodling.

**Exit:** ordering is deterministic and rule-cited at every point two abilities could contend.

**As implemented.** Two new `Ability` variants beyond `Cancel`: `Ability.Scourge()` (no fields —
every printed copy is identical) and `Ability.SpawnBroodling(UnitIconSet eligibleTargets)`, both
classified by `HookRegistry.pointOf` to `HookPoint.END_OF_DESTROY_UNITS`; `Ability.Cancel(CombatCardSlot
target)` reuses `engine.state.CombatCardSlot` rather than a duplicate catalog-local enum (the same
kind of `engine.state` ID-type reference `CardDef`'s own `CardId` key already makes). `ValuePipeline`
gained a public `activeAbilities` (extracted from `compute`'s own private logic) so `BattleDecider`
can look up a side's currently-active end-of-Destroy-Units abilities without duplicating `BTL-BG-180`'s
icon-match gate.

**Cancel (`KEY-BG-050`/`060`).** `BattleDecider.resolveCancels` evaluates strictly attacker-then-
defender against the skirmish's own placement as submitted, attacker's result checked first and
felt immediately by the defender's own evaluation (a Cancel-bearing card the attacker's own Cancel
just canceled never itself resolves) — proven directly by
`attackersCancelResolvesBeforeDefendersOwnAndCanPreemptIt`. A card carrying Cancel is gated by the
same eligibility every other ability of its kind already has: `BTL-BG-180`'s icon match if it's the
standard card, `BTL-BG-090`/`100` reinforcement eligibility otherwise — Hallucination/EMP Shockwave
both carry it on their reinforcement, so both go through the latter gate, proven directly rather than
assumed. Canceling `CombatCardSlot.REINFORCEMENT` (EMP Shockwave) is a same-call, no-pause fold: the
card is discarded immediately (`Event.CombatCardCanceled`) and simply absent from the value
computation that follows in the same `decide` call. Canceling `CombatCardSlot.STANDARD` (Hallucination)
is not: `CBT-BG-120`'s "exactly one standard card" is mandatory, so the affected side owes a genuine
replacement — a new stored cursor, `Frame.BattleFrame.pendingCancelReplacement`
(`Frame.PendingCancelReplacement(skirmishIndex, awaitingReplacement: PSet<BattleSide>)`, a `PSet`
because a mirrored double-Hallucination exchange can cancel *both* sides' standard cards in the same
skirmish at once), mirroring `pendingResolution`'s own "genuine stored cursor" precedent exactly.
(**Superseded** post-M9.7 — this doc's own "Standalone fixes" entry folds it, four siblings, and
the growing-telescoping-constructor risk they created together into one
`Optional<PendingBattleDecision>`.)

**The replacement itself reuses `Command.PlaceStandardCard`/`PlaceCombatCardFromDeck` rather than
new commands** — Hallucination's own printed text ("a new one, from his choice of his hand or the
top of his deck") is exactly those two mechanisms, just legal outside their ordinary `BattleStep.
PLACE_COMBAT_CARDS` context. A new `BattleDecider.currentCardPlacementContext` (a `PlacementContext`
sealed result, mirroring `AwaitedStepCheck`) tries the ordinary Step 6 context first, then a
`BattleStep.RESOLVE_SKIRMISHES`-plus-matching-`pendingCancelReplacement` context; `LegalCommandGenerator`
gained the same dual try (`openCancelReplacementFor`, `addLegalStandardCardPlacements`/
`addLegalPlaceCombatCardFromDeck` factored out for both). Once every awaiting side has replaced
(`Event.CancelReplacementFulfilled` narrows `awaitingReplacement`, clearing it once empty), Step 7
resolution of that skirmish continues in the very same `decide` call
(`BattleDecider.fulfillCancelReplacement` → `continueSkirmishResolution`, a new shared tail both
`decideResolveSkirmish`'s straight-through path and the replacement-fulfilled path call).

**A real, load-bearing bug fix `KEY-BG-050` exposed:** `BattleQuery.isSkirmishResolved` had checked
only the *attacker's* own standard slot for emptiness (`BTL-BG-230`'s "both sides always resolved
together" made that equivalent to checking either side, pre-M9.3). Once Cancel can empty exactly one
side's own slot mid-resolution, that single-sided check would misread a paused, defender-owed
skirmish as already resolved. Fixed to take the frame and skirmish index directly and check `frame`'s
own `pendingCancelReplacement`/`pendingEndOfDestroyUnitsChoice` first (never misread a genuinely
paused skirmish, including the both-sides-canceled-at-once case a bare "both slots empty" check would
still get wrong), falling back to "both sides' standard slots empty" otherwise. `BattleApplier.
updateCardPlacement` — reused by the replacement fold, now firing mid-Step-7 for the first time —
was also fixed to preserve every pending cursor via the full field-listing constructor rather than
the short, field-defaulting one every other M8.3/M8.4-vintage caller in that class still uses (safe
for those only because none of the four pending fields is ever set at the steps they fire in).

**Timing and ordering (`BTL-BG-210`/`220`), Scourge and Spawn Broodling.** `BattleDecider.
resolveEndOfDestroyUnitsThenFinalize` runs once Step 7 sub-step (c)'s ordinary `GVF-BG-*` destruction
is fully known (called from both `continueSkirmishResolution`'s no-target-choice-needed path and
`decideChooseSkirmishTarget`'s own last-choice-resolved tail), processing attacker's then defender's
own active end-of-Destroy-Units abilities in that fixed order (`BTL-BG-220`, no more specific rule
governing this pair than the general one — unlike Cancel's own `KEY-BG-060` instance of the same
principle). Scourge (a card-text-fixed, no-field `Ability`) is deterministic: if its own front-line
survived combat, it self-destructs, and if the opposing front-line is flying, destroys that too,
checked against a `destroyed` accumulator that unions this call's own not-yet-applied destructions
with `!state.units().containsKey(unit)` for anything already folded from an earlier call. Spawn
Broodling is not deterministic — it names a real player choice — so it pauses the skirmish
(`Event.EndOfDestroyUnitsCasualtyAwaited`, a new `Frame.PendingEndOfDestroyUnitsChoice(skirmishIndex,
abilityOwner)` cursor mirroring `pendingResolution`'s own shape) for a new `Command.
ChooseEndOfDestroyUnitsCasualty`, whose own `decide` branch destroys the chosen unit and — since
`BTL-BG-220`'s ordering means an attacker-owned trigger is always the one that paused — either
continues into the defender's own abilities (`resolveEndOfDestroyUnitsThenFinalize` again, `startSide
= DEFENDER`) or finalizes directly (a defender-owned trigger has nothing left to hand off to).
`Command.ResolveSkirmish` also gained two new pre-checks (mirroring its existing `pendingResolution`
guard) refusing to open a second skirmish while any one of the three Step-7 pending cursors is
outstanding on another — proven directly by
`resolveSkirmishRefusesWhileAnotherSkirmishOwesA{CancelReplacement,EndOfDestroyUnitsChoice}`.
(`pendingEndOfDestroyUnitsChoice` itself: **superseded** post-M9.7, same consolidation as
`pendingCancelReplacement` above — see this doc's own "Standalone fixes" entry, which also
documents a real bug this field had: no applier ever cleared it, closed for free by the
consolidation's own whole-cursor clear on `Event.SkirmishResolved`.) A
same-side, multiple-simultaneous-end-of-Destroy-Units-abilities case (`BTL-BG-220`'s own "a player
with multiple simultaneous abilities chooses their order" clause) is deliberately left unhandled:
processed in a fixed standard-then-reinforcement order instead of offering a choice, since no card
combination in the shipped base-game data can actually reach it (Scourge's own matching unit and
Spawn Broodling's own matching unit never coincide as one side's front line at once) — a documented
scope narrowing, not a silent gap.

**Card authoring.** Hallucination and EMP Shockwave (both Protoss/Terran Technology reinforcements)
got their real `Ability.Cancel` (`STANDARD`/`REINFORCEMENT` respectively); the three Zerg Scourge
standard combat cards got `Ability.Scourge()`; Spawn Broodling (Zerg Technology reinforcement) got
`Ability.SpawnBroodling` with its full printed eligible-unit list resolved against this catalog's own
`UnitDef.type()` data (`Zerg ground units` = Zergling/Hydralisk/Ultralisk/Defiler — Queen and Scourge
are both printed `UnitType.FLYING` here). EMP Shockwave's own "gain +3 attack vs. an Archon unit or
+1 attack vs. any other Protoss unit" clause needs a `GainCondition` this milestone's vocabulary
doesn't have (a specific-opposing-unit-or-race gate, distinct from `KEY-BG-070`'s ground/flying
"vs."); only its `Cancel` portion is authored, mirroring M9.2's own "author what the vocabulary
covers, leave the rest for later" treatment. Nuke is left **fully** unauthored: its own end-of-
Destroy-Units trigger condition is Scourge's own ("front-line not destroyed"), but its consequence
reaches into Step 8's own casualty resolution (M9.7's own bullet names "Nuke's extra casualties"
explicitly) and its "return to your Technology deck after use" clause needs Finding 3's still-unbuilt
state shape (M9.5) — a card genuinely split across three sub-milestones by design, not a guess. The
`END_OF_DESTROY_UNITS` hook point is still evidenced by two real consumers (Scourge, Spawn Broodling)
even so, satisfying the hook catalogue's own "named by at least two real card designs" bar.

**Testing/serialization mechanics that needed a fixture of their own:** Hallucination/EMP
Shockwave/Spawn Broodling are Technology cards — `catalog.cards()` resolves their real ids to
`CardDef.TechnologyCard`, never `CombatCard`, since `RCH-BG-060` purchase (M10) is what would ever
put one in a player's actual Combat deck. Per this plan doc's own "fully testable here from a
fixture that seeds one into a Combat deck" claim, tests inject plain `CombatCard.Reinforcement` test
doubles carrying the same `Ability` data under a fresh `CardId`, into a copy of the real catalog
(`BattleDeciderTest.withExtraCards`) — the same technique `ValuePipelineTest` already used at M9.2
for Bunker/Shield Battery/Sunken Colony, just made reusable and applied at the `Command.
ResolveSkirmish` integration level this time. `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped to 18
(new `Ability` variants; the golden file was regenerated). `./gradlew verify` is clean: 693 tests (up
from 667); rule coverage is 189 implemented/tested (up from 185 — `KEY-BG-050`/`060`, `BTL-BG-210`/
`220`).

### M9.4 — Cloaking, Detector, and the capability/support modifiers

**Goal:** the abilities that change what units *are*, not what values they have.

- `KEY-BG-020`/`030` **Cloaking** (withdraw instead of dying; destroyed if nowhere to go or the
  destination is full) and `KEY-BG-040` **Detector** (cancels enemy cloaking in the skirmish).
- `KEY-BG-230` **specialty support icon**, widening reinforcement eligibility to supporting units
  (M8 already reads the `matches_support_units` column; M9 gives it its ability meaning).
- Capability stripping: `Lockdown`, `Dark Swarm` — units lose ground/air attack capability, feeding
  back into `GVF-BG-020`'s targeting mid-skirmish.
- Support nullification: `Ensnare`; absolute override: `Stasis Field`. These prove Decision 6's
  pipeline ordering end to end.

**Exit:** targeting and support respond correctly to mid-skirmish capability changes; cloaked units
withdraw or die per `KEY-BG-030`.

**As implemented.** Six new `Ability` variants: `GrantsCloaking(UnitIconSet targets)`/
`GrantsDetector()` (both `HookPoint.GRANT_KEYWORD`), `StripsOpposingCapability(UnitIconSet targets,
boolean ground, boolean air)`/`StripsGroundCapabilityExcept(UnitIconSet exempt)` (both
`HookPoint.MODIFY_CAPABILITIES` — two variants rather than one shared shape, since Lockdown's
inclusion-listed "opposing side only" and Dark Swarm's exemption-listed "both sides" are genuinely
different targeting shapes, not one ability with two parameterizations), `NullifiesOpposingSupport()`
(`HookPoint.MODIFY_SUPPORT`), and `SetsBothAttackToZero()` (`HookPoint.COMPUTE_VALUES`, alongside
`Gain`).

Cloaking/Detector are boolean traits, not numeric bonuses, so they never enter `ValuePipeline.compute`
at all — `BattleDecider.isCloakedAndUndetected` reads a side's `GRANT_KEYWORD`-classified active
abilities directly at the one moment they matter: immediately before a would-be destruction. The
capability/support/override stages, by contrast, needed a real design change `ValuePipeline` didn't
yet support: Lockdown/Ensnare/Stasis Field are all *cross-side* effects (the card that strips/nullifies/
zeroes lives on one side but affects the other's own computation), so `ValuePipeline.compute` gained
two new parameters — `opposingActiveAbilities` and a new `CombatValueRules.CapabilityOverrides`
record (`PSet<UnitId> groundStripped`/`airStripped`) — neither of which M9.1's original four-stage
signature could express. `BattleDecider.revealEvent` computes both sides' active-ability lists once
and a single skirmish-wide `CapabilityOverrides` once (via the new public `ValuePipeline.
capabilityOverrides`), then supplies each side's own `SideResult` call with the *other* side's list —
mirroring `activeAbilitiesFor`, a new shared helper that replaced `endOfDestroyUnitsAbilities`'s own
duplicate reconstruction of a side's active list wholesale. `CombatValueRules.targetOutcome`/
`canTarget` each gained an overrides-aware overload (the un-overridden ones stay byte-for-byte
identical, still exactly what `CombatValueRulesTest` exercises) so front-line targeting (`GVF-BG-030`/
`040`/`050`) honors a stripped capability exactly the same way `ValuePipeline`'s own support-total
stage does.

Cloaking's own withdraw-or-die decision is a genuine new player choice, not a silent substitution:
`Frame.BattleFrame.pendingCloakWithdrawal` (a new `Optional<PendingCloakWithdrawal>`, the record's
13th field — **superseded** post-M9.7 by the `PendingBattleDecision` consolidation, this doc's own
"Standalone fixes" entry) names, per `BattleSide`, exactly which unit is up for a decision — a
`PMap<BattleSide, UnitId>` rather than a single pair, since both sides' own front lines can
simultaneously destroy each other while both cloaked, a real reachable case given the shipped card
data. `BattleDecider.
destroyOrCloak` is the one seam every would-be destruction in Step 7 now passes through (`
resolveDestruction`'s two branches, `decideChooseSkirmishTarget`'s own GVF-BG-040 resolution) —
cloaked-and-undetected diverts into `Event.CloakWithdrawalAwaited` if a legal friendly-or-empty
destination exists anywhere on the active planet (`hasFriendlyOrEmptyAreaOtherThan`, reused verbatim
from `hasAnyRetreatDestination`'s own `BTL-BG-300` existence check), or falls through to an ordinary
`Event.UnitDestroyed` otherwise — `KEY-BG-030`'s own "no eligible area, destroyed instead" as an
automatic consequence, not a punishment for a failed attempt. Two new commands, `Command.
WithdrawCloakedUnit`/`DeclineCloakWithdrawal`, resolve a pending decision (destination legality
mirrors `Command.Retreat`'s own, minus its cross-planet/transport branch — `KEY-BG-020` never leaves
the active planet); a new shared continuation, `BattleDecider.continueOrFinalize`, is the one seam
every path that might finish a skirmish's Step 7 resolution converges through — it replaces the three
former direct calls to `resolveEndOfDestroyUnitsThenFinalize`, checking both "did this call just open
a new cloak pause" and "does `frame`'s own pre-existing `pendingCloakWithdrawal` still name an
unresolved side" before proceeding.

A standalone fix landed alongside M9.4, not deferred: `PlayerView.withoutHiddenBattleCards` had
reconstructed the redacted `Frame.BattleFrame` via the short constructor that defaults every pending
field newer than `pendingResolution` to empty since M8.6 introduced `pendingRetreat` — invisible while
those fields stayed empty in every M8.6–M9.3 fixture exercised so far, but a real per-player-visibility
bug the instant one holds real state during a battle a player is actually viewing (a retreat, a Cancel
replacement, an end-of-Destroy-Units choice, or now a cloak withdrawal, silently vanishing from that
player's own view). Now reconstructed with every pending field preserved; a new `PlayerViewTest` proves
it directly rather than leaving it to be caught by accident. This entire bug class — a field-defaulting
constructor silently dropping a newly-added pending cursor — is what the post-M9.7
`PendingBattleDecision` consolidation (this doc's own "Standalone fixes" entry) closes off
structurally: one `pending` field, always carried forward by `withSkirmishes` and every other wither.

`./gradlew verify` is clean (725 tests, up from 693); rule coverage is 193 implemented/tested (up from
189) — `KEY-BG-020`/`030`/`040`/`230` all get their first real citations.

### M9.5 — Start-of-battle abilities, play-area technologies, and card return

**Goal:** `BTL-BG-030`'s step 2 — no longer auto-skipped — plus the two card-lifecycle keywords.

- `BTL-BG-030`: `Command.UseStartOfBattleAbility`, attacker then defender, **one per player per
  battle** even when several are available. Step 2 stops auto-skipping.
- `KEY-BG-130` play-area technologies get their triggers: Consume, Observers, Parasite, Metabolic
  Boost, Recall, Defense Matrix, Scanner Sweep, Guardian Aspect, Summon Archon, Cloaking Field
  (Protoss).
- `KEY-BG-120` "return to your technology deck after use" — resolving Finding 3's missing state
  shape. Serialization round-trip for whatever shape lands.
- `Recall`'s `afterMobilizeMove` hook, proving Decision 3's "not battle-only" claim with a real
  non-battle consumer.

**Exit:** step 2 is interactive and correctly limited to one ability per player; play-area cards
trigger; returned cards are re-acquirable.

**As implemented.** Step 2 stops auto-skipping by reusing Step 5's own turn-flip machinery
verbatim: `battleInitEvents` now opens `BattleStep.START_OF_BATTLE_ABILITIES` and emits `Event.
BattleSideAwaited(ATTACKER)` instead of racing straight through to the Step 3 draw, and three new
commands — `Command.UseStartOfBattleAbility`/`UseConsume`/`PassStartOfBattleAbilities` — share
`BattleDecider.currentAwaitedStep` (the exact helper `ConfirmSupport` already used) and a new
`closeStartOfBattleTurn` tail: the attacker's own action hands `awaiting` to the defender via
`Event.BattleSideAwaited`; the defender's closes Step 2 into Step 3's draw, extracted from the
former `battleInitEvents` body into a reusable `drawCombatCardsForBattle`. `BTL-BG-030`'s own
"one per player" cap holds by construction, the same way M8's step cursor already enforces
turn order — no separate counter needed.

Seven new `Ability` variants: `ReturnsToTechnologyDeck` (`KEY-BG-120`, `ON_CARD_DISCARDED`),
`GrantsBattleWideDetectorForCost`/`GrantsBattleWideDetectorForCardReturn`/`DestroyForCombatCards`
(all `START_OF_BATTLE` — Observers/Scanner Sweep/Consume), `GrantsCloakingIfSupportingUnitPresent`/
`GrantsDetectorIfUnitPresent` (both `GRANT_KEYWORD` — Cloaking Field/Parasite's own conditional
grants, distinct from M9.4's unconditional `GrantsCloaking`/`GrantsDetector`), and `RecallsOneUnit`
(`AFTER_MOBILIZE_MOVE`). Two new `GainCondition` variants extend Defense Matrix/Metabolic Boost's
own printed text: `OwnSupportingUnitIs` (a specific supporting unit type, narrower than M9.2's
`OwnSupportingUnitPresent`) and `IsAttacker` (the one role-based gate the shipped data actually
needs — no card conditions a `Gain` on being the *defender* instead). `ValuePipeline.compute`/
`activeAbilities` both gained an `isAttacker`/`playAreaAbilities` parameter respectively; play-area
abilities are appended **ungated** by `BTL-BG-180`'s icon match, since no card in the skirmish
carries them at all — `BattleDecider.playAreaAbilitiesFor` (new) collects a controller's owned
`Player.playAreaTechnologies`' own ability lists, called from both `sideResult` (value computation)
and `activeAbilitiesFor` (the GRANT_KEYWORD/END_OF_DESTROY_UNITS path `isCloakedAndUndetected`
already used), so a Cloaking Field/Parasite/Defense Matrix grant reaches every consumer through the
one seam. `TechnologyOutcome.PermanentPlayAreaEffect` gained the `abilities` field this all needs
(a legacy no-arg constructor keeps `techPlayArea`'s own pre-M9.5 call sites compiling).

**`KEY-BG-120`'s Finding 3 turned out to already be resolved**: `Player.technologyDeck` has existed
since the M1 stub (populated for real since M6.8's `SET-BG-090`) — the plan's own Finding 3 was
stale by the time M9.5 landed, not a gap to fill. `Event.SkirmishResolved` gained a
`returnedToTechnologyDeck: PSet<CardId>` field, computed by a new `BattleDecider.
cardsReturningToTechnologyDeck` (checked directly against a card's own full ability list, not
`ValuePipeline`'s `BTL-BG-180` gate — the keyword fires whenever a card was genuinely used,
regardless of whether its own major/minor ability applied that time) and installed by
`BattleApplier.applySkirmishResolved`/`discardSkirmishCards`'s own split fold (a new `Applier.
withDiscardPileAndTechnologyDeck`). A legacy 2-arg constructor on the event keeps every pre-M9.5
call site compiling. Increased Carrier/Reaver Capacity (×3 each) and Nuke are authored with
`ReturnsToTechnologyDeck` now; their own splash/Step-8 clauses stay unauthored, M9.7 scope exactly
as M9.3 left them.

**Recall** (`KEY-BG-130`, proving Decision 3's "not battle-only" claim for real): `Command.
UseRecall` fires during an open `Frame.MobilizeFrame` (no battle in sight), gated on a new,
genuinely stored cursor, `Frame.MobilizeFrame.recallUsed` (a legacy 2-arg constructor mirrors every
other milestone's own field-growth pattern), and on owning `Ability.RecallsOneUnit` among `Player.
playAreaTechnologies` — the ability carries its own `destinationRequiresUnit: UnitDefId` (an
Arbiter) as a field rather than a hardcoded catalog constant in `MobilizeDecider`, the same
"deciders operate generically off ability data" discipline every other conditional `Ability`
variant already follows. Reuses `Event.UnitMoved` verbatim for the relocation itself (no origin
field to generalize — it never had one) plus a new `Event.RecallUsed` for the flag flip.

**A genuine bug found and fixed during implementation:** `Command.UseConsume`'s own Combat-card
draw and Step 2's own turn-closing draw (`drawCombatCardsForBattle`) both read `state.players()`
directly; when the *defender* is the one who uses Consume — always the side that closes Step 2,
per `BTL-BG-030`'s attacker-then-defender order — the closing draw was reading the pre-Consume,
stale player record, so its own `Event.CombatCardsDrawn` would re-derive from the same undrawn pile
and silently overwrite Consume's own draw once `Applier` folded the later event over the earlier
one. Fixed by folding Consume's own event onto a local copy of `state` via `Applier.applyAll`
before computing the closing draw — the same cascade-and-recheck seam `Decider.resolveObstruction`/
`RegroupingDecider`'s own multi-step folds already use — and proven directly by a new regression
test asserting the closing draw's own final hand/pile reflect both draws correctly, not a
re-derivation that would lose or duplicate cards.

**Two genuine gaps, left undirected by design, not by oversight:** Guardian Aspect and Summon
Archon (`BLG-BG-070`/`080`/`090`'s own Build-order unlock) carry no `Ability` at all — this is not
combat or Mobilize content, and "acquired the required technology" needs M10's own Research/
purchase flow to mean anything at all; unauthored, the same "no consumer exists yet" treatment M9.3
gave Nuke's own Step-8-reaching clause. Parasite's own "opponent must play his Combat cards faceup"
clause needs `HookPoint.CARD_PLAY_CONSTRAINTS`, whose only other named consumer (Advanced
Reconnaissance) isn't in the shipped card data either, and no Step-6 command yet enforces "played
face-up" at all — only Parasite's own Detector-grant portion is authored, mirroring M9.2/M9.3's own
"author what the vocabulary covers" treatment.

`./gradlew verify` is clean (770 tests, up from 725); rule coverage is 196 implemented/tested (up
from 193 — `BTL-BG-030`/`KEY-BG-120`/`KEY-BG-130` all get their first real citations).

### M9.6 — Assist

**Goal:** `KEY-BG-080`/`090`/`100` plus `BTL-BG-290`'s exception — the first family that reaches
back into M8's formation code (Finding 4).

- `KEY-BG-080`: assist units are excluded from the attacker's match-up pool entirely, extending
  M8.3's `CBT-BG-040`/`050` formation.
- `KEY-BG-090`: both-sides support assignment becomes genuinely reachable, making M8's
  vacuously-satisfied `CBT-BG-100` citation real.
- `KEY-BG-100`: an all-assist side collapses to one front-line unit and one skirmish.
- `BTL-BG-290` exception: all remaining defenders have assist → the attacker wins and the *defender*
  retreats. Inverts M8.6's outcome classification.

**Exit:** all four Assist rules hold, and M8's outcome classifier handles the inversion.

**As implemented.** A genuine finding surfaced before any code was written: Finding 4's own claim
that Assist "arrives via card abilities" doesn't hold against the real shipped data —
`docs/data/*_combat_cards.ods`/`*_tech_cards.ods` (all six factions) and `docs/data/units.csv`
contain zero instances of the word "assist," in any card's printed text or any unit's Faction
Sheet, transcription errors aside. Re-deriving the timing resolves why: `KEY-BG-080` must be known
before `BattleStep.ESTABLISH_SKIRMISHES` (Step 4) even opens, well before any Combat card is ever
placed (Step 6) or revealed (Step 7) — so a per-skirmish card, the source every other M9.2–M9.5
keyword uses, could never grant it in time to affect formation regardless of what the data
contains. A permanent play-area technology (already owned when the battle begins, per M9.5's own
`Player.playAreaTechnologies`) is the only source shape the ability's own timing allows. `Ability.
GrantsAssist(UnitIconSet targets)` is authored as that shape and classified at `HookPoint.
GRANT_KEYWORD` alongside Cloaking/Detector (Decision 1 still holds — typed data, no code escape
hatch — Assist just has no shipped card instantiating it yet, the same "authored ahead of/
independent from real card evidence" treatment this project already gives Nuke and other
data-incomplete cards). `KEY-BG-080`/`090`/`100`/`BTL-BG-290`'s exception are implemented and
proven with a synthetic play-area technology test double (`BattleDeciderTest`'s own
`GRANTS_ASSIST_ANY`/`HYDRALISK`/`MARINE_TECHNOLOGY`), mirroring the same test-double convention
M9.3/M9.4 already established for keywords tested independent of one specific real printed card.

`engine.query.BattleQuery` gained the read side: `hasAssist` (a unit's type against its
controller's own `playAreaAbilitiesFor` — moved here from a private `BattleDecider` copy of the
same name, since a formation-time read belongs in `query` per `docs/architecture.md §9`'s
dependency direction, not `reduce`), a private `frontLineEligibleCount` (`KEY-BG-080`'s exclusion,
or `KEY-BG-100`'s one-unit exception when a side's non-Assist count is zero), and `unpairedUnits`/
`arrangementComplete` rewritten against both. `KEY-BG-100`'s own "that battle then has only one
skirmish" needed no separate special case at all: capping either side's own eligible count to 1
already caps `arrangementComplete`'s `min(attackerCount, defenderCount)` — and so the whole
battle's skirmish count — to 1 by construction. `KEY-BG-090` needed no code of its own either
(Finding 4 undersold this): once `KEY-BG-080` can leave *both* sides with more front-line-eligible
units than the capped skirmish count allows, M8.3's own `unassignedSupportCandidates`/
`AssignSupport`/`ConfirmSupport` machinery — already generic over which side has leftover units,
per-side asymmetry was only ever a consequence of the old unconditional `min()`, never a hardcoded
rule — handles both sides having supporting units simultaneously with zero changes, making the
`CBT-BG-100` citation `BattleDeciderTest`'s own M8.3-vintage comment called "vacuously satisfied"
genuinely real for the first time.

`BattleDecider.decidePairSkirmish`/`checkUnpaired` gained a new `Rejection.UnitHasAssist` for a
named unit currently outside the eligible pool; `decideConfirmArrangement` now threads `Catalog`
through to `BattleQuery.arrangementComplete`. `BattleOutcome` gained a fifth value,
`ATTACKER_WINS_BY_DEFENDER_ASSIST` (`BTL-BG-290`'s own exception, kept distinct from plain
`ATTACKER_WINS` — "no defending units remain" — since the defender's own units are still standing,
just forced to retreat); `classify` computes it directly (every one of the defender's own
survivors has Assist); a new `retreatingSide(BattleOutcome)` replaces `concludeBattleOutcome`'s old
attacker-only assumption, and `requiredRetreatCount` now reads a `retreatingSurvivorCount` generic
over whichever side `retreatingSide` names. Both needed zero changes: `Event.RetreatPending`/
`Frame.PendingRetreat` were already generic over `BattleSide` since M8.6 (a forward-compatible
shape, not this milestone's own addition), and `Command.Retreat`'s own legality already reads
`pending.side()` to resolve the acting player, so the defender's own retreat flows through the
exact same command unmodified. `docs/data/wire-manifest.json` picked up `UnitHasAssist`'s own
field shape; `CatalogExporter`'s own schema version needed no bump, since no real `CardDef` in
`CatalogFixtures` carries `Ability.GrantsAssist` — the exported catalog's byte content is
unchanged. `./gradlew verify` is clean (782 tests, up from 770); rule coverage is 199
implemented/tested (up from 196).

**Superseded (post-M11.6, pre-M12).** This section's own modelling choice — Assist as a play-area-
technology-granted `Ability.GrantsAssist` — was a genuine error, not a later rule change: Assist is
a printed, owner-neutral property of a unit type, the same kind of component data as its ground/
flying type, not something a card grants. `docs/plans/gap-fix-assist-printed-unit-property-plan.md`
records the modelling error and its fix (a printed `UnitDef.assist`, `Ability.GrantsAssist` deleted
outright). This note is left in place as an accurate historical record of what M9.6 actually built
and why — see the gap-fix plan for the corrected model.

### M9.7 — Splash damage

**Goal:** `KEY-BG-140`…`220`, `BTL-BG-240`, `BTL-BG-230`'s exception — the only cross-skirmish
accumulator in the base game (Finding 5). Step 8 stops auto-skipping.

- Trigger and accumulation: `KEY-BG-150`/`160` (every splash-bearing card in a skirmish that
  destroyed an opposing unit triggers), `KEY-BG-170` (triggered cards held aside, untriggered
  discarded normally), `BTL-BG-230`'s exception.
- `KEY-BG-180` type restriction (ground / flying / ground-or-flying), plus the per-card narrower
  restrictions the real data carries ("can only destroy a Marine, Zealot, or Zergling").
- `KEY-BG-190` resolution: the affected opponent chooses which of his surviving units to destroy —
  a real command. Attacker resolves his first, then the defender.
- `KEY-BG-200` "as many as possible", applying restricted cards before unrestricted ones — a
  genuine constraint-ordering rule, not a preference.
- `KEY-BG-220`: destroying a cloaked unit still triggers splash; cloaking does not save a unit at
  splash time.
- `Plague`'s override ("triggered regardless of whether you destroyed a unit") and `Nuke`'s
  extra casualties, both landing on this step.

**Exit:** splash accumulates across skirmishes and resolves correctly at step 8 under all
restriction and ordering rules.

**As implemented.** A new `SplashRestriction` enum (`GROUND`/`FLYING`/`GROUND_OR_FLYING`) replaces
the `Optional<UnitType>` the design sketch implied — `KEY-BG-180`'s own text names exactly three
cases, and this project avoids `Optional` inside anything that ends up nested in serialized state
to sidestep the serialization-proxy ceremony that would otherwise need. `Ability.Splash(restriction,
eligibleTargets, triggersWithoutDestruction, conditions)` reuses `GainCondition`'s own AND-list
vocabulary for the printed condition a few splash cards carry (Archon-conditional Protoss
cards use `OwnFrontLineIs`) rather than inventing a parallel vocabulary; `triggersWithoutDestruction`
is Plague's own override. `Ability.NukeExtraCasualties` is Nuke's own `BTL-BG-210`-timed trigger,
distinct from `Splash` itself: its own consequence — two unrestricted, cardless casualties owed at
Step 8 — has no card of its own to discard once resolved.

Finding 5 (`docs/plans/m9-combat-cards-keywords-plan.md`'s own text) turned out stale a second time
here, the same way Finding 3 did at M9.5: `Frame.BattleFrame` reserved no `triggeredSplash`
collection at M8.2 after all — M9.7 adds one for real, `PVector<TriggeredSplash>`, backed by a new
top-level `engine.state.TriggeredSplash` sealed type (`CardTriggered`/`ExtraCasualty`) rather than a
raw `CardId` list, precisely so `TriggeredSplash.CardTriggered` can round-trip to `Ability.Splash`'s
own catalog data without `engine.state` ever holding a catalog *value* type (only ids, per
`docs/architecture.md §9`). One field serves both the battle-wide accumulator role (Steps 4–7,
grows) and the Step-8 resolution queue role (shrinks) — the two phases never overlap.

`KEY-BG-150`'s own trigger condition ("a side... destroys an opposing unit") turned out to need a
genuine new stored fact, `Skirmish.splashTriggeredBy: PSet<BattleSide>`, credited via a new `Event.
SplashTriggerCredited` fired every time `destroyOrCloak` decides an opposing unit's fate (destroy or
cloak-withdraw alike — `KEY-BG-220`'s own "cloaking does not save a unit at trigger time") and by
Scourge's cross-kill / Spawn Broodling's forced casualty. This was not optional: a cloak-withdrawn
or -declined victim leaves no other footprint in `GameState` distinguishing "was targeted for
destruction" from "was never targeted at all" (the same class of gap `Frame.BattleFrame.
pendingCloakWithdrawal`'s own Javadoc already argues for), and `KEY-BG-150`'s own evaluation happens
only once, at each skirmish's end-of-Destroy-Units-step tail (`BattleDecider.finalizeSkirmish`,
`evaluateSplashTriggers`) — by which point a same-call destruction could easily be several stack
frames removed from where the field needs reading. A real correctness bug surfaced and was fixed
during this: `finalizeSkirmish`'s first draft tried reconstructing the "effective" skirmish via
`Applier.applyAll` against the events accumulated in only its own immediate caller, which silently
dropped an outer caller's own already-built events (a Cancel replacement's `StandardCardPlaced`/
`CancelReplacementFulfilled`) and threw `NoSuchElementException` reading a card placement that
hadn't been folded in — fixed by threading the *caller's own accumulated `events` list* everywhere
(a signature change to `resolveEndOfDestroyUnitsThenFinalize`, which now mutates and returns the
same list rather than building a fresh one) and reading `Skirmish.splashTriggeredBy()` from the
already-correct local `skirmish` parameter every other Step 7 helper already uses, unioned with a
same-call scan of `events` for `Event.SplashTriggerCredited` (`splashCreditedThisCall`) — never from
a fresh `Applier.applyAll` fold at all. `Ability.NukeExtraCasualties`'s own consequence uses the
same "emit immediately, don't accumulate locally" fix for the identical reason (a Nuke-on-one-side/
Spawn-Broodling-on-the-other skirmish is real, reachable card data, not a hypothetical).

`BattleQuery.nextSplashEntry` computes `KEY-BG-190`/`KEY-BG-200`'s own resolution order (attacker-
triggered entries before defender-triggered; within a group, type-restricted before unrestricted,
stable on ties) fresh every call rather than storing an index — `Command.ChooseSplashCasualty`'s own
`decide` names exactly the resolved entry on `Event.SplashCasualtyResolved`, and `Applier` removes it
via `PVector.minus(Object)` (confirmed to remove a single first-matching occurrence, correct even
when several structurally-identical `ExtraCasualty` entries are queued) rather than re-deriving
"which one," honoring `apply`'s own "only ever installs what the event already carries" rule.
`BattleDecider.autoTransitionSplash` auto-resolves an entry with an empty candidate pool (`KEY-BG-
200`'s own "as many as possible") with no player command at all, mirroring `RESOLVE_RETREATS`'s own
established "offer a command only when a genuine choice exists" shape; `autoTransition`'s own former
two-arm router grew a third arm for `RESOLVE_SPLASH_DAMAGE`, and `concludeBattleOutcome` lost its own
leading `BattleStepAdvanced(RESOLVE_SPLASH_DAMAGE)` line now that a dedicated arm owns that
transition.

Card authoring: all eleven real base-game standard/reinforcement Combat cards carrying Splash
(Protoss 11/12/15/16 unconditional, 13/14 Archon-conditional; Terran 4/6; Zerg 14/15/16) plus five
Technology cards (Increased Reaver Capacity ×3, Psionic Storm ×2, Siege Mode ×2, Plague ×2 — the
last with `triggersWithoutDestruction`) and Irradiate ×2 (whose "or Zerg unit" restriction resolves,
per `docs/plans/m9-combat-cards-keywords-plan.md`'s own Spawn Broodling precedent for "or Zerg ground
units," to all eight Zerg units regardless of type, since Irradiate carries no "ground" qualifier)
and Nuke (`Ability.NukeExtraCasualties` alongside its own already-shipped `ReturnsToTechnologyDeck`)
are now real. Spider Mines' own "if none of your opponent's units in this skirmish have the Detector
ability" gate is deliberately left unauthored: it needs a `GainCondition` this milestone's own
vocabulary doesn't have (every existing condition reads the card's own side, not the opponent's) —
the same "author what the vocabulary covers, leave the rest for later" treatment M9.2 already
established for EMP Shockwave's own vs.-Archon gate.

A new `BattleApplierTest`/`BattleDeciderTest`/`GameStateSerializationTest` layer covers `Skirmish.
splashTriggeredBy`/`Frame.BattleFrame.triggeredSplash`'s own serialization round-trip, the trigger/
accumulation/discard-deferral mechanics (`KEY-BG-140`/`150`/`160`/`170`, `BTL-BG-230`), Plague's own
override, Step 8's own ordering/restriction/discard-vs-technology-deck resolution (`KEY-BG-180`/
`190`/`200`/`210`, `BTL-BG-240`), and the auto-skip path for an entry with no eligible candidate.
Twelve pre-existing `BattleDeciderTest`/`MobilizeDeciderTest` golden-event-list assertions needed
updating for the new `Event.SplashTriggerCredited` events real combat destruction now always
produces alongside `Event.UnitDestroyed`/`CloakWithdrawalAwaited` — a purely mechanical ripple, the
same kind M9.1's own Scourge/Assist landings caused. `./gradlew verify` is clean (793 tests, up from
782); rule coverage is 209 implemented/tested (up from 199).

### M9.8 — Ability authoring audit, integration, and doc corrections

**Goal:** completeness — the thing this milestone is actually measured on.

- **Authoring audit:** every one of the 54 Combat-card designs and every Technology-card design has
  a typed `Ability` list, cross-checked card-by-card against its printed `cardText`. A test asserts
  no card with non-empty `cardText` has an empty ability list — the mechanical guard against a
  silently unimplemented card.
- **Golden replay:** a full round including a battle in which keyword abilities of at least three
  different families materially change the outcome.
- **`legalCommands` property tests** across the new commands (`UseStartOfBattleAbility`, cloaking
  withdrawal, splash target selection).
- **Driver-purity check:** the M8 battle driver contains no keyword-specific branching — the stated
  exit criterion from `docs/implementation-plan.md`'s original M9 bullet, and the one worth
  asserting deliberately rather than assuming.
- **Doc corrections:** `docs/implementation-plan.md`'s M9 bullet, the "bet 3 born at M8" note in §4
  (already edited at M8.7, confirmed here), and the Event-card milestone insertion with its
  downstream renumbering once its placement is settled.
- `./gradlew ruleCoverage` confirms every `KEY-BG-*` and every M9-scoped `BTL-BG-*` rule has both an
  implementation and a test citation.

**Exit:** M9 is done, and the base game's combat is feature-complete.

**As implemented.** The authoring audit found the catalog closer to complete than the M9.2–M9.7
"as implemented" notes' own running list of gaps suggested: cross-checking every card's `cardText`
against its `abilities` list (a new `engine.catalog.AbilityAuthoringAuditTest`,
`everyCardWithPrintedTextHasAtLeastOneTypedAbility`) found exactly one genuinely closeable gap —
Spider Mines' own "if none of your opponent's units in this skirmish have the Detector ability,
gain Ground Splash Damage" (flagged unauthored at M9.7) — plus two designs that are correctly,
permanently out of scope. Terran Combat 17/18's own "move a worker to your Unavailable Pool" and
EMP Shockwave's own "vs. an Archon/other Protoss unit" clauses (both flagged at M9.2) turned out to
already carry a non-empty `abilities` list from their own already-authored `Gain`/`Cancel` portion,
so the audit's actual bar — "no card with non-empty `cardText` and an empty ability list," the
literal guard the test enforces — was already met for both; only their own secondary clauses stay
textually uncaptured, exactly as those notes already said.

Spider Mines closes via a new `Ability.Splash.requiresOpposingLacksDetector` boolean, deliberately
*not* a new `GainCondition` variant: `GainCondition`'s existing vocabulary (and its one evaluator,
`ValuePipeline.conditionsHold`) reads only the card-playing side's own facts, while this clause
needs the *opposing* side's whole-battle Detector state (`Frame.BattleFrame.battleWideDetector`,
Observers/Scanner Sweep) — context no other `GainCondition` has ever needed. A new
`BattleDecider.hasActiveDetector` helper (shared with, and extracted from, `isCloakedAndUndetected`'s
own opposing-side check — a real generalization, not just new code) backs both. Summon Archon/
Guardian Aspect stay deliberately unauthored: their whole printed text is a Build-order unlock
(`BLG-BG-070`/`080`/`090`), which is `engine.query.ConstructionQuery`/`Command.BuildUnit` territory
(M10 scope), not `engine.effect`'s `HookPoint`/`Ability` vocabulary at all — authoring them now would
guess at a shape M10's own design hasn't set yet, the exact trap CLAUDE.md's own standing feedback
about not retrofitting ahead of a milestone's real design pass warns against. The guard test carries
a narrow, cited two-entry allowlist for exactly these two designs, with a second test
(`deliberatelyDeferredCardsAreStillUnauthored`) proving the exception stays exactly that size.

The golden replay (`EngineTest.
aFullRoundWithABattleWhereThreeDifferentKeywordFamiliesEachMateriallyChangeTheOutcome`) carries a
full round through the real facade with a three-skirmish battle, each skirmish isolating one
keyword family and proving it changes the actual outcome, not just fires inertly: Gain (`Terran
Combat 12`'s own `ownFrontLineIs(BATTLECRUISER)` bonus is the only reason the Battlecruiser's attack
reaches the Ultralisk's health at all — 7 alone falls short, 8 doesn't), Splash (`Zerg Combat 14`
destroys a second, untouched Marine at Step 8 that ordinary combat alone never touches), and
`BTL-BG-210`'s own Scourge timing (`Zerg Combat 10` mutually destroys both front lines at
end-of-Destroy-Units despite neither one's own printed attack/health threatening the other in
ordinary combat). Cloaking/Detector was the first family attempted for the third skirmish, but
proved structurally impossible to reach through the real facade: every shipped source of
`Ability.GrantsCloaking` is a Technology card (Burrow/Cloaking Field), and `Command.
PlaceStandardCard`/`PlaceReinforcementCard` both require `catalog.cards().get(card) instanceof
CardDef.CombatCard`, which a `CardDef.TechnologyCard` never satisfies — Technology cards can only
ever join the Combat deck as playable cards through `RCH-BG-070`'s own purchase flow, which is M10
scope and doesn't exist yet. Scourge substitutes as the third family for exactly this milestone
group's reason: `BTL-BG-210` was already this milestone's own established third timing family
(alongside Gain and Splash), and its two shipped Combat cards make it reachable without conjuring
synthetic catalog data into an `EngineTest`-level test, which every other golden replay in that file
deliberately avoids.

`legalCommands` gained direct coverage for the three M9.5–M9.7 commands the original M9 plan named
but no earlier sub-milestone's own facade-level test had reached: `Command.
UseStartOfBattleAbility` (Scanner Sweep, free — `Command.UseConsume`, tested since M9.5, is a
different command), `Command.WithdrawCloakedUnit`/`DeclineCloakWithdrawal` (a hand-built
mid-withdrawal `Frame.BattleFrame`, mirroring `BattleDeciderTest.cloakWithdrawalPendingState`'s own
shape but through `engine.legalCommands`), and `Command.ChooseSplashCasualty` (via a bare
`TriggeredSplash.ExtraCasualty` entry, sidestepping the need for a real splash-bearing card
reference).

The driver-purity check (`engine.reduce.decider.BattleDeciderDriverPurityTest`) reads `BattleDecider.
java`'s own committed source rather than infer purity from the tests above passing: every method
that ever emits `Event.BattleStepAdvanced` (ten of them, traced by hand against `grep -n
"BattleStepAdvanced("` and pinned by exact signature string so the lookup can't drift onto a call
site instead of a definition) is asserted to contain no direct reference to `engine.catalog.Ability`
at all — proven to actually catch a regression, not just pass vacuously, by injecting a fake
`Ability` reference into `autoTransition` and confirming the test fails before reverting the
injection.

Doc corrections turned out to already be current: the §4 "bet 3 born at M9" note and M10.5's own
placement/renumbering were both already correct (confirmed by re-reading, no edit needed) — M8.7's
own doc-correction pass had already landed everything M9.8's own bullet asked to check.

A schema-version bump (`CatalogExporter.CATALOG_SCHEMA_VERSION` 21 → 22) and a regenerated golden
file (`src/test/java/engine/catalog/catalog.golden.json`) followed mechanically from `Ability.
Splash`'s new field, per `CatalogExporterTest`'s own drift alarm. `./gradlew verify` is clean (807
tests, up from 793); rule coverage holds at 209 implemented/tested (`KEY-BG-*`/M9-scoped
`BTL-BG-*` needed no new rule IDs — Spider Mines' fix lands under the already-covered
`KEY-BG-140`…`220`).

---

## Suggested execution order

M9.1 gates everything. M9.2–M9.5 are largely independent of one another once the API exists and
could be parallelized across workers if orchestration mode is used, though they share the
`Ability` hierarchy file and so must be sequenced at that one seam. M9.6 and M9.7 are deliberately
last and strictly ordered.

```
M9.1 ──┬──► M9.2 ──┐
(system)│  (values) │
        ├──► M9.3 ──┤
        │  (order)  │
        ├──► M9.4 ──┼──► M9.6 ──► M9.7 ──► M9.8
        │ (cloaking)│   (assist)  (splash)  (audit)
        └──► M9.5 ──┘
          (start/play-area)
```

---

## Verification (applies to every sub-milestone when implemented)

Per `CLAUDE.md`'s standing conventions, plus two specific to this milestone:

1. **Unit tests per rule ID** against `Decider.decide` — every `KEY-BG-*` rule gets an accept-path
   and a reject/no-effect-path test.
2. **`legalCommands` property tests** — every offered command accepted, every accepted command
   offered, state serializable after each.
3. **Golden replay** — a recorded log folds to a known final state, with keywords changing outcomes.
4. **`Applier.apply` fold tests** — exact expected next state per event, independent of `decide`.
5. **Serialization round-trip** for every new state shape (the `KEY-BG-120` return pool; the
   triggered-splash accumulator's contents).
6. **Per-card authoring test** — every card with printed text has typed abilities (M9.8).
7. **Driver-purity test** — no keyword-specific branching in the M8 battle driver (M9.8).
8. **BG/BW gating** — handlers consult `Ruleset`; no `-BW-` keyword is authored.
9. **`./gradlew verify` clean**, with both success and failure paths of anything that gates
   exercised.

---

## Standalone fixes

### `BattleFrame`'s five pending-cursor fields consolidated into one `PendingBattleDecision` (after M9.7)

`Frame.BattleFrame` accumulated five separate `Optional<...>` cursor fields, each wrapping its own
dedicated record, one per sub-milestone between M8.5 and M9.4: `pendingResolution` (M8.5, `GVF-BG-040`
target choice), `pendingRetreat` (M8.6, `BTL-BG-260`/`290`), `pendingCancelReplacement` (M9.3,
`KEY-BG-050` Cancel), `pendingEndOfDestroyUnitsChoice` (M9.3, `BTL-BG-210` Spawn Broodling), and
`pendingCloakWithdrawal` (M9.4, `KEY-BG-020`). Each addition grew the record's own `withX` wither
count and its `SerialProxy`'s positional field list by one — by M9.4 the record carried fifteen
fields, eleven of them withers re-listing every other field positionally on each call — and the
design cost was not merely cosmetic: **two separate per-player-visibility bugs** (documented above,
M8.5's own frame-rebuild fix and M9.4's `PlayerView.withoutHiddenBattleCards` fix) were both caused by
exactly the same failure mode — a short, field-defaulting constructor or wither silently dropping a
pending field a caller never knew to preserve, the instant a new one was added after that call site
was written.

**The consolidation.** A new top-level `engine.state.PendingBattleDecision` (mirroring
`TriggeredSplash`'s own already-established own-file sealed-type precedent) replaces all five fields
with one `Optional<PendingBattleDecision> pending` on `BattleFrame`. Two variants, not five:

- `SkirmishResolution(skirmishIndex, awaitingCancelReplacement, awaitingTargetChoice,
  awaitingCloakWithdrawal, awaitingEndOfDestroyChoice)` — Step 7's four facets, **fields of one
  record rather than sealed alternatives of their own**, because they are not mutually exclusive.
  Tracing `BattleDecider.continueSkirmishResolution`/`resolveDestruction` shows a single skirmish's
  own destruction can open a cloak-withdrawal pause for one side (a destroyed-but-cloaked front line)
  *and* leave the other side still owing a `GVF-BG-040` target choice, both set in the same `decide`
  call — genuinely concurrent facets of resolving one skirmish, all sharing that skirmish's own index,
  not alternative states of it. Only `Command.ResolveSkirmish`'s own guard (a second skirmish never
  opens while any facet of the first is outstanding) keeps more than one `SkirmishResolution` from
  ever existing at once — that invariant is exactly what collapses cleanly to a single
  `frame.resolvingSkirmish().isPresent()` check, replacing the four separate `isPresent()` checks
  `decideResolveSkirmish` used to run.
- `Retreat(side, requiredCount)` — Step 9, moved off `Frame` verbatim (same fields, same accessor
  name `pendingRetreat()` on `BattleFrame`). Never coexists with a `SkirmishResolution`: by the time
  any retreat is owed, Step 7 has already closed every skirmish out.

Two derived accessors on `BattleFrame` — `resolvingSkirmish()` and `pendingRetreat()` — narrow
`pending` to each variant, so the bulk of the ~40 read sites across `BattleDecider`/`BattleQuery`/
`LegalCommandGenerator`/`PlayerView` migrated mechanically (`frame.pendingResolution().get().
awaitingChoice()` → `frame.resolvingSkirmish().get().awaitingTargetChoice()`, etc.) without a
control-flow change anywhere. `BattleApplier`'s write side is the one genuine behavior change: every
facet-setting applier now does get-or-create against `pending` (install a fresh `SkirmishResolution.
beginning(skirmishIndex)` if none is open, or narrow the existing one's own facet), and — the
substantive fix — `applySkirmishResolved` now clears the **whole** `pending` cursor at once rather
than just `pendingResolution`, since every facet belongs to the one now-finished skirmish.

**A real bug fixed for free.** `pendingEndOfDestroyUnitsChoice` was never cleared by any applier at
all before this fix — only `pendingResolution` was ever reset to empty on `Event.SkirmishResolved`.
After a Spawn Broodling-triggered skirmish, the field would stay populated indefinitely, which would
have blocked `decideResolveSkirmish`'s guard and `BattleQuery.isSkirmishResolved` from ever treating a
later skirmish as resolvable — a latent, previously-unexercised gap (no end-to-end Spawn-Broodling
battle test existed). Under the grouped model this is closed structurally: `Event.SkirmishResolved`
clearing the whole `pending` cursor clears every facet, including one nothing else ever explicitly
reset. A new `BattleApplierTest` (`skirmishResolvedClearsAPopulatedAwaitingEndOfDestroyChoiceEntirely`)
proves the fix directly — install the facet, fire `SkirmishResolved`, assert `pending` comes back
empty — rather than leaving the fix to be inferred from the surrounding refactor.

**`BattleQuery.isSkirmishResolved` simplifies and generalizes.** Its old two special-case checks
(`pendingCancelReplacement`, `pendingEndOfDestroyUnitsChoice`, each necessary because those two
facets can leave a skirmish's own `Skirmish.CardPlacement.standard` slot prematurely empty — a
canceled-but-not-yet-replaced standard card) collapse to one: if `resolvingSkirmish()` names this
skirmish index, it isn't resolved, full stop. This is a genuine generalization, not just a
simplification — it now also short-circuits for `awaitingTargetChoice`/`awaitingCloakWithdrawal`,
which the old code never checked at all (safely, since neither ever empties a standard slot
prematurely — both occur only after `BTL-BG-150`'s reveal, past the point cards would be cleared —
so the derived "both standard slots empty" fallback already answered correctly for those two; the
generalization changes no observable answer, confirmed by the existing suite passing unchanged).

**`PlayerView.withoutHiddenBattleCards` preserved exactly**, not just made safer: the "is this
skirmish already revealed to everyone" check is deliberately gated on `awaitingTargetChoice`
specifically (`resolvingSkirmish().filter(p -> !p.awaitingTargetChoice().isEmpty())`), not on
`resolvingSkirmish()`'s bare presence — a skirmish mid-`awaitingCancelReplacement` has *not* yet had
its cards revealed (Cancel resolves before the reveal, `KEY-BG-050`), so treating bare presence as
"already public" would have leaked an unrevealed card's identity, a regression the byte-for-byte-
preservation requirement this refactor was held to would not have caught by test count alone.

**Test churn was almost entirely mechanical.** ~13 `withPendingX(...)` call sites became
`withPending(...)`; ~36 `new Frame.PendingX(...)` constructions became `PendingBattleDecision.
Retreat(...)`/`SkirmishResolution.beginning(...).withAwaitingX(...)`; ~19 `.pendingX()` reads became
`.resolvingSkirmish()`/`.pendingRetreat()`. Three genuinely new tests were added rather than merely
migrated: the Spawn-Broodling clearing regression above; a `GameStateSerializationTest` round-trip
with all four `SkirmishResolution` facets populated at once (the prior suite only ever round-tripped
one facet at a time); and a `BattleApplierTest` proving two facets — `awaitingCloakWithdrawal` and
`awaitingTargetChoice` — genuinely coexist in one `pending` after the two events that set them each
fold, the direct evidence for why the four Step-7 facets had to become fields of one record rather
than sealed alternatives. One existing `PlayerViewTest` (`everyPendingBattleCursorSurvivesAPlayersOwnView`)
split into two: it had combined `RetreatPending` and `CloakWithdrawalAwaited` into a single frame to
exercise the old "every field, independently" bug — a combination the single-`pending` field's own
mutual exclusion (Step 7 vs. Step 9) can no longer represent, since setting the second event's
cursor would just overwrite the first's — so the two are now proven independently.

**Documentation.** `docs/architecture.md §5`'s `BattleFrame` bullet (previously silent on every
cursor) now names `pending`/`PendingBattleDecision` and the coexistence rationale; a separate,
pre-existing inconsistency in the same section — prose asserting "no field on `GameState` [holds] a
stored 'awaiting X' marker" sitting immediately above worked examples reading `BattleFrame.awaiting`
directly — was corrected in the same pass (the disclaimed type is a *separate* `InputRequest`
structure parallel to `Frame`, never a frame storing its own genuinely-undeniable cursor). The five
superseded-field notes above (M8.5, M8.6, M9.3, M9.4) are left as written — this project's standing
convention is to not rewrite milestone history — each with a forward pointer added to this entry.

`./gradlew verify` is clean (797 tests, up from 793 — one bug-fix regression test, one
all-facets-at-once serialization test, one facet-coexistence test, and a net one more from splitting
the `PlayerViewTest` combination above); rule coverage is unchanged at 209/209 — a pure internal
restructuring, no rule behavior changed, no `RuleId` added or removed.
