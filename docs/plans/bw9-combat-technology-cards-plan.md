# BW9 — Brood War Combat & Technology cards

The implementation plan for `docs/brood-war-plan.md §6`'s BW9 milestone: all 43 Brood War Combat
and Technology card designs authored onto M9's `Ability` hierarchy, and `SET-BW-006`'s deck
assembly completed so a Brood War game finally deals from a real 20-card Combat deck.

This is the expansion's analogue of M9, and — like M9 — it is split into many small,
independently-scoped sub-milestones rather than a handful of large ones. §4 explains the split
axis; §5 is the sub-milestone list.

> **Scope note.** BW9 authors *card content*. It does **not** build heroes (`HERO-BW-*`, BW10),
> Stage II/III Leadership cards (BW10/BW11), or Brood War Event cards (BW11). Where a card's
> printed text reaches into one of those (*Psionic Storm and Cloaking*'s "your Sarah Kerrigan hero
> gains Cloaking"), the clause is named here and explicitly handed to its owning milestone.

---

## 1. What the data actually says

The milestone brief in `docs/brood-war-plan.md §6` was written before the card data was read in
detail. Reading `docs/data/bw_combat_cards.ods` and `docs/data/bw_tech_cards.ods` against the
current `Ability`/`GainCondition`/`CardDef` surface reshapes the milestone substantially, and the
corrections are recorded here rather than silently absorbed — the same discipline
`docs/brood-war-plan.md`'s own revision note applies to D4/F4.

### 1.1 The 19 Combat cards need **zero** new vocabulary

Every one of the 19 Brood War Combat card designs (Zerg 7, Terran 7, Protoss 5) is expressible
with `Ability.Gain`, `Ability.Splash`, `Ability.MovesWorkerToUnavailablePool`, and the existing
`GainCondition` vocabulary. There is no new mechanic anywhere in the Combat half. Concretely:

| Race | # | Printed clause | Typed as |
|------|---|----------------|----------|
| Zerg | 6 | +1 attack vs. flying; Lurker front line → Ground Splash | `Gain` + `Splash(GROUND, OwnFrontLineIs)` |
| Zerg | 10/11/12 | *(no text)* | none |
| Zerg | 14 | Mutalisk → restricted Ground Splash; Devourer → +1 attack | `Splash` + `Gain` |
| Zerg | 19/20 | Lurker → Ground Splash; Devourer → +1/+2 health | `Splash` + `Gain` |
| Terran | 4/5 | Firebat → restricted Ground Splash (+1 attack on 5) | `Splash` (+ `Gain`) |
| Terran | 15 | Siege Tank → +1 health | `Gain` |
| Terran | 17/18 | +1 health; move a worker to the Unavailable Pool | `Gain` + `MovesWorkerToUnavailablePool` |
| Terran | 19 | +2 attack vs. flying; Valkyrie → Flying Splash | `Gain` + `Splash` |
| Terran | 20 | Flying Splash Damage | `Splash` |
| Protoss | 1 | Dark Templar → +1 attack | `Gain` |
| Protoss | 2 | Corsair → +2 health; Dark Templar → +1 attack and +2 health | two `Gain`s |
| Protoss | 9 | +1 attack vs. flying | `Gain` |
| Protoss | 19 | +1 health (reinforcement) | `Gain` |
| Protoss | 20 | Corsair → +1 attack vs. flying | `Gain` |

Two incidental confirmations worth recording:

- **Finding F5 holds exactly.** Brood War's replacement Terran 17/18 carry the same
  `KEY-BG-290` worker-move clause, so `Ability.MovesWorkerToUnavailablePool` keeps a carrier
  under both rulesets.
- **The Scourge card→unit migration is real.** Base-game Zerg Combat 10/11/12 are the three
  `Ability.Scourge` carriers (attack 0, the self-destruct clause printed on the *card*). Their
  Brood War replacements print ordinary values (7/5, 8/6, 9/6) and **no text at all** — because
  `bw_replaced_units.csv` moved the trait onto the Scourge *unit* as `KEY-BW-280` Sacrifice, which
  BW8.2 already implemented as `Ability.Sacrifice` on the unit's overlay entry. Nothing is lost;
  the two shapes are deliberately distinct and `Ability.Sacrifice`'s own Javadoc already says so.

**Consequence for the plan:** the Combat half is one homogeneous authoring task (BW9.1), not a
per-race series. All the design weight is in the Technology half.

### 1.2 The 24 Technology designs are where the work is

24 designs / **34** physical copies (Kerrigan 2, Zerg 10, Terran 10, Protoss 12). Eleven designs
need no new vocabulary; the other thirteen need eight distinct new or reshaped mechanisms. §5's
sub-milestone list is organized around exactly those mechanisms.

### 1.3 Corrections to `docs/brood-war-plan.md`

Three, all to be applied to that file when BW9 lands:

1. **§2's card table: 35 physical Technology copies → 34** (and the grand total 103 → 102).
   `bw_tech_cards.ods` holds 34 rows across 24 designs; the 35 was an arithmetic slip in the
   original plan. Owner-confirmed: the data is authoritative. The per-race Combat deck arithmetic
   is unaffected and still reconciles exactly against `SET-BW-006` (see §3, F1).
2. **§6's BW9 bullet lists *Metabolic Boost* as needing "a `GainCondition` over a computed
   comparison, not a printed fact"** — correct, and it turns out the base-game card of the same
   name has the same clause and was transcribed at M9 as a plain `OpposingFrontLineType(GROUND)`.
   BW9 corrects both (§2, D3).
3. **§6's BW9 bullet says "One faction-scoped Technology card: *Psionic Storm and Cloaking* is
   keyed to Kerrigan... a faction association is needed here."** Owner-confirmed: no new `Catalog`
   field is needed. The card sits in Kerrigan's own Technology deck and is ordinarily purchasable
   — it simply has no matching unit until the Sarah Kerrigan hero exists, so buying it early is a
   legal-but-pointless choice, not something the engine must prohibit (§2, D6).

---

## 2. Decisions settled with the repo owner

Answered during this planning session; recorded so no sub-milestone re-litigates them. Numbered
BW9-locally (`D1`…`D8`) to avoid collision with `docs/brood-war-plan.md §3`'s own `D1`…`D14`.

### D1 — All three "At the start of a battle" Technology cards consume `BTL-BG-030`'s one-ability slot

*Charon Boosters*, *Leg Enhancements* and *Restoration* all print "At the start of a battle:".
The first two are mandatory in tone ("your opponent **must** destroy..."), the third optional
("you **may** draw"). **Owner ruling: all three go through `Command.UseStartOfBattleAbility` and
consume the player's one start-of-battle ability per battle** (`BTL-BG-030`), exactly like
Observers, Scanner Sweep and Consume already do.

So a play-area technology's start-of-battle trigger is always a *used* ability, never an automatic
one, and a player holding both *Leg Enhancements* and *Consume* must choose between them in a
given battle. `LegalCommandGenerator` already enumerates start-of-battle abilities off
`Player.playAreaTechnologies` (`LegalCommandGenerator.java:1110`+); these three extend that same
enumeration rather than adding a parallel path.

### D2 — `UnitPredicate` becomes inert data; a query evaluates it

BW8.6 shipped `Ability.ForcesOpponentToDestroyMatchingUnit(UnitPredicate)` with `UnitPredicate`
deliberately stubbed to a single `Any` variant carrying a `boolean matches(UnitDefId)` method, and
explicitly deferred the real signature to BW9 (see `UnitPredicate`'s own Javadoc and
`docs/plans/bw8-new-combat-keywords-plan.md` BW9.6 item 1). The three real cards settle it:

| Card | Printed condition | Needs |
|------|-------------------|-------|
| Charon Boosters | "his participating flying units" | a unit *type* class |
| Feedback | "his assist units in the skirmish" | `UnitDef.assist`, and a skirmish-scoped candidate set |
| Leg Enhancements | "his ground units participating in the battle with cost (gas + mineral) less than the number of your Zealots in the battle" | catalog cost **and** a live count of the ability owner's own units in the battle |

`boolean matches(UnitDefId)` cannot express the third at all. **Decision: strip the behavior method
entirely.** `UnitPredicate` becomes pure, exportable, `switch`-able catalog data, and a new
evaluator in `engine.query` resolves candidates with full `GameState`/`Catalog`/`BattleFrame`
context. This is the same "typed data, never code" rule `Ability` itself already follows, for the
same reason (`Ability`'s own Javadoc: a Java handler object can never be exported by
`CatalogExporter`, typed data can).

### D3 — "Sufficient strength" is a real comparison, on **both** printings of Metabolic Boost

Brood War's *Metabolic Boost* reads "gain +2 health if your front-line Zergling unit has sufficient
strength to destroy an opposing ground unit." M9 transcribed the base-game card's near-identical
clause ("has sufficient strength vs. an enemy ground unit") as merely
`GainCondition.OpposingFrontLineType(GROUND)` — i.e. it checks only that the opponent is a ground
unit and never compares strength (see `TechCardFixtures.java`'s own comment on that entry).

**Owner ruling: implement the real comparison and apply it to both cards**, correcting the M9
reading rather than propagating it. This is a base-game behavior change and is treated as one:
its own sub-milestone (BW9.6), with an explicit before/after `Decider` test and a check that the
base-game golden replays either stay byte-identical or change for a stated, correct reason.

### D4 — `ForcesOpponentToDestroyMatchingUnit` carries its timing and scope as data

BW8.6 hard-classified the variant at `HookPoint.END_OF_DESTROY_UNITS` with a battle-wide candidate
set, and flagged in its own Javadoc that "BW9/BW10's four real cards may need reclassifying once
their own printed timings are known." They do — three different timings across three cards:

| Card | Timing | Candidate scope |
|------|--------|-----------------|
| Charon Boosters | `START_OF_BATTLE` (Step 2) | battle |
| Leg Enhancements | `START_OF_BATTLE` (Step 2) | battle |
| Feedback | `ON_CARDS_REVEALED` (Step 7, after Cancel, **before** value computation) | skirmish |
| *(BW10)* Zeratul | TBD at BW10 | TBD |

**Decision: two data fields on the variant** — `HookPoint timing` and a new
`CandidateScope { BATTLE, SKIRMISH }` enum. `HookRegistry.pointOf` reads the field for this one
variant instead of returning a constant. One resolution mechanism, one pending-decision facet, and
the three cards' differences expressed purely as catalog data.

**Correction (found during BW9.9 implementation): "before value computation" does not mean
"before the reveal."** This table row already said the right thing — Feedback lands "after Cancel,
before value computation" — but F4's own mechanical description below (written when `revealEvent`
was one atomic call bundling both the sub-step (a) reveal and sub-step (b) value computation)
collapsed "before value computation" into "before `revealEvent` is ever called," which also delays
the sub-step (a) card-identity reveal itself. Per `BTL-BG-210`, a card with no printed (italicized)
timing resolves during sub-step (b), which is *after* sub-step (a)'s reveal (`BTL-BG-150`) — and
Feedback's own printed text carries no such timing. The actual fix (BW9.9) splits sub-step (a) out
as its own event, `Event.CombatCardsFlipped`, emitted before the forced-destroy pause; `revealEvent`
itself now represents sub-step (b) alone, still deferred until after the destroy resolves.

### D5 — Feedback's "then canceled" clause is **implied**, not a second `Ability`

*Feedback*: "Your opponent must destroy 1 of his assist units in the skirmish. His Reinforcement
card is then canceled if he does not have any matching units."

Investigated against the current tree (findings in §3, F3/F4). The decisive facts: reinforcement
eligibility is recomputed **live** on every call rather than snapshotted, and an ineligible
reinforcement contributes *nothing at all* — not just no `Gain`, but no abilities either. So once
Feedback resolves at `ON_CARDS_REVEALED` (after the Cancel sub-step, before `revealEvent`), the
destroyed assist unit leaves `state.units()`, `CombatValueRules.reinforcementEligible` recomputes
`false` at value time, and the opponent's whole reinforcement goes inert on its own.

**Owner ruling: author Feedback with only the forced-destroy ability**, plus a `Decider` test
proving the opponent's reinforcement contributes zero bonus **and** zero abilities once its last
matching unit dies, and a written justification in the authoring audit — the same "implemented, but
deliberately not as an `Ability`" shape *Summon Archon*/*Guardian Aspect* already carry in
`AbilityAuthoringAuditTest.DELIBERATELY_DEFERRED`.

An explicit `Cancel` was considered and rejected: it would be a second mechanism enforcing a rule
the eligibility path already enforces, and the two would have to agree forever.

### D6 — *Psionic Storm and Cloaking* lives in Kerrigan's deck and is ordinarily purchasable

Owner ruling. The two copies join **Kerrigan's** Technology deck only — not Overmind's, not the
shared Zerg content — and `RCH-BG-060` purchase is *not* prohibited. The card matches only the
Sarah Kerrigan hero unit, so a player who buys it before BW10's hero exists simply owns a card
that never matches anything. That is a legal-but-pointless choice, not an engine concern.

**Consequence:** this is the first per-*faction* (rather than per-*race*) deck divergence in the
codebase. `CatalogFixtures.factionDecks()` currently builds identical content for both factions of
a race, and its own Javadoc argues that is correct because `SET-BW-006` names "Terran Combat 4",
not "Raynor Combat 4". That reasoning still holds for everything else — this card is the single
documented exception, keyed off `Faction.KERRIGAN`.

### D7 — Adopted interpretation of *Infest Command Center* (`INST-BW-050`)

"At the end of a battle, if you have a Queen present, you may destroy 1 Terran base in the area
and replace it with 1 of your Infested Command Centers." Owner ruling, to be recorded as an
interpretation note under `INST-BW-050` in `docs/rules.md`:

- **"Present"** = a Queen its owner still controls in the contested area *after* Step 9 resolves.
  A Queen destroyed during the battle does not enable the swap.
- **"Terran base"** = a base owned by a player whose `Faction.race()` is `TERRAN` (Raynor or
  Mengsk) — read literally, not as flavour for "any opposing base". A Protoss base is never a
  legal target.
- Fires whether the Zerg player attacked or defended.
- Blocked when the owner already has both of his Infested Command Centers on the board
  (`InstallationDef` already carries the count of 2, per A15).

### D8 — Maelstrom stores the blocking *player*, resolving blocked areas live

*Maelstrom*: "You may return this card to your Technology deck when an opponent reveals a Mobilize
order to prevent him from moving units into area(s) containing your Dark Archon unit(s)."

**Decision:** `Frame.ExecutionFrame` gains a set of `PlayerId`s who played Maelstrom against the
currently-revealed order; `MobilizeDecider` recomputes "areas containing that player's Dark
Archons" at each move. A snapshot of concrete `(planet, areaIndex)` pairs was considered and
rejected — it would be wrong the moment a Dark Archon is destroyed or moves mid-order, and it
duplicates derivable state, which `docs/architecture.md §4`'s normalization rule already forbids.

---

## 3. Findings from the current tree

Established by reading the code, not assumed.

**F1 — `SET-BW-006`'s deck arithmetic reconciles exactly, and BW9 is what closes it.** BW1 marked
every removed core card `ComponentAvailability.BASE_ONLY`
(`CombatCardFixtures.combatCardIndexesRemovedUnderBroodWar`,
`TechCardFixtures.techNamesRemovedUnderBroodWar`), but nothing has ever added the Brood War
replacements: `CatalogFixtures.factionDecks()` is still base-game-only, and BW3's own plan records
the "add" half as explicitly deferred to BW9
(`docs/plans/bw3-leadership-framework-setup-plan.md:223`). A Brood War game today therefore deals
from an *undersized* Combat deck (13 Zerg, 13 Terran, 15 Protoss). Adding the Brood War cards
restores all three to exactly 20:

| Race | Base | Removed | Added | Total |
|------|------|---------|-------|-------|
| Zerg | 18 | 5 (6, 10, 11, 12, 14) | 7 | **20** |
| Terran | 18 | 5 (4, 5, 15, 17, 18) | 7 | **20** |
| Protoss | 18 | 3 (1, 2, 9) | 5 | **20** |

This is the milestone's single sharpest completeness gate and becomes an assertion, not prose.

**F2 — `CardId`s are allocated by a running counter, so naive insertion renumbers the whole
catalog.** `factionDecks()` walks `Faction.values()` with a shared `int nextId = 3`. Appending
Brood War cards inside each faction's block would shift every subsequent faction's base-game ids
and break every golden replay that names a `CardId`. **BW9 allocates Brood War card ids from a
block that starts after all base-game ids** (a second pass over the factions), keeping every
existing id byte-identical. BW1 already set this precedent with the reserved `9101`–`9103` range
for the three F4 unlock carriers.

**F3 — Reinforcement eligibility is live, not snapshotted.**
`SkirmishResolutionDecider.activeAbilitiesFor` (`:295`) and `sideResult` (`:238`) each recompute
`CombatValueRules.reinforcementEligible` fresh on every invocation, against
`ownSupportingUnits(state, skirmish, controller)` (`:562`), which filters
`skirmish.supportingUnits()` by `state.units().get(unit) != null`. A destroyed supporting unit
therefore drops out of eligibility automatically, with no explicit bookkeeping. This is what makes
D5 correct.

**F4 — Step 7's sequence has exactly one existing pre-reveal pause, and it is the template.**
`decideResolveSkirmish` runs: `resolveCancels` (sub-step (a), attacker before defender per
`KEY-BG-060`; a canceled *standard* slot emits `Event.CancelReplacementAwaited` and pauses) →
`continueSkirmishResolution` → `revealEvent` (publishes both sides' final values) →
`resolveDestruction` (may pause on `ChooseSkirmishTarget`) → `resolveEndOfDestroyUnitsThenFinalize`.
Feedback must land between `resolveCancels` and `revealEvent`'s own *value computation*: at
`END_OF_DESTROY_UNITS` the opponent's reinforcement has already been folded into a *published*
`SkirmishCardsRevealed` and has already applied any capability strips, so canceling it there would
require retracting an emitted event. `CancelReplacementAwaited`'s pause-and-resume shape is the
exact precedent for the new pause point.

**Correction (BW9.9 implementation): this does not mean before `revealEvent`'s own sub-step (a)
card reveal too.** Written when `revealEvent` was one atomic call, this description conflated "no
retraction" (which only constrains *value* computation, sub-step (b)) with "before the whole
reveal" (sub-step (a) *and* (b)). `BTL-BG-210` defaults an untimed card to sub-step (b) — after
sub-step (a) — and Feedback's own printed text carries no italicized timing, so the correct
placement is after cards flip, before values compute. See D4's own correction note.

**F5 — `UnitIconSet` cannot express a unit *type* class, and three consumers now want one.**
`UnitIconSet` is `Specific(Set<UnitDefId>) | Any`, with `boolean matches(UnitDefId)`. *Disruptive
Web* ("all opposing ground units"), *Charon Boosters* ("his participating flying units") and
BW10's Zeratul ("his ground units") all need a type class. A `UnitDefId` is an opaque string id
carrying no type, so any `OfType` variant needs the catalog to resolve it. There are **17
`.matches(` call sites across 6 files** — a tractable sweep. Enumerating every ground unit id by
hand was rejected outright: it is silently wrong the moment a milestone adds a ground unit, which
is precisely the failure mode `docs/plans/gap-fix-assist-printed-unit-property-plan.md` cost three
milestones.

**F6 — `Ability.GrantsCollateralDamage` has no fields, and one card needs it conditional.**
BW8.3 shipped it fieldless ("every printed carrier grants the same three-way choice"). True of
*Siege Mode* and *Increased Reaver Capacity*, but **not** of *Improved Flyer attack*, whose two
copies read "If your front-line unit is a Guardian, gain [+1 attack and] Collateral Damage."
`Ability.Splash` already solved this exact problem with a `PVector<GainCondition> conditions`
field; `GrantsCollateralDamage` takes the same field for the same reason.

**F7 — `GainCondition.OwnFrontLineIs` is single-unit, and *Heal* needs a set.** "If your Medic is
supporting a front-line Marine, Firebat, or Ghost" is one condition over three unit types, and
`GainCondition`'s list is an AND-list by design (never an OR — see its own Javadoc), so three
conditions cannot express it. Generalizing `OwnFrontLineIs(UnitDefId)` to
`OwnFrontLineIs(UnitIconSet)` is preferred over adding a near-duplicate variant: it composes with
F5's new `OfType` for free, and every existing call site becomes `UnitIconSet.of(x)`.

**F8 — `Catalog.broodWarUnitOverlays()` is read at exactly one call site, and BW9 is the first
milestone that can build an Archon.** BW8 wired `UnitDefQuery.of` only into
`SkirmishResolutionDecider.innateAbilitiesFor` (the one site Scourge's Sacrifice needed) and named
the rest an explicitly BW9-owned gap (`docs/plans/bw8-new-combat-keywords-plan.md`, "Known gap this
milestone deliberately does not close"; `UnitDefQuery`'s own Javadoc). Protoss Archon's overlay
changes its **cost** (0m/1g → 0m/2g), and BW9 authors *Summon Archon and Dark Archon* — the only
way to build one. There are **52 raw `units().get(...)` reads across 19 files**. Owner ruling:
full sweep, every site either routed through `UnitDefQuery.of` or annotated with why the base entry
is correct there.

**F9 — D12's order-reveal reaction roster already exists and already names Maelstrom as its second
consumer.** `ExecutionDecider.orderRevealReactionRoster` (`:121`) is gated to
`OrderType.MOBILIZE` and currently enrolls only Conclave Fleet holders; its Javadoc says
"Maelstrom (BW9) extends this with a second, Technology-card-granted check later." BW9 adds that
check; no new mechanism.

**F10 — `Ability.SetsBothAttackToZero` is symmetric and unconditional; *Optic Flare* is neither.**
"If your opponent does not have a supporting unit in this skirmish, reduce **his** final attack
value to 0." The condition reads the *opposing* side's facts, which `GainCondition`'s vocabulary
deliberately does not cover (it reads only the ability owner's own facts — see
`Ability.Splash.requiresOpposingLacksDetector`'s own Javadoc for why that boundary exists and why
that card got a dedicated boolean gate rather than a `GainCondition` variant). *Optic Flare* takes
the same treatment: a dedicated, fieldless variant whose printed condition is part of its own
identity.

---

## 4. Why the split is by mechanism, and this fine

Owner-confirmed axis. Three reasons it beats the obvious per-race split:

1. **The Combat half is homogeneous** (§1.1) — 19 cards, one vocabulary, one test pattern. Splitting
   it by race would be three copies of the same task.
2. **The Technology half's real seams are mechanisms, not races.** A per-race split would bundle
   3–4 unrelated new mechanisms into each batch, and several vocabulary changes (`UnitIconSet
   .OfType`, the `UnitPredicate` reshape, the timing/scope fields) would each be needed by two
   different races' cards — landing twice, or landing in one race's batch and being consumed
   invisibly by another's.
3. **Most mechanism tasks touch disjoint files**, so they are individually reviewable and, in
   orchestration mode, largely parallelizable.

The infrastructure sub-milestones (BW9.9, BW9.10) deliberately land *before* the cards that consume
them, each proved against synthetic fixtures — the same sequencing BW8.6 used to de-risk BW9's own
inputs.

---

## 5. Sub-milestones

Eighteen. Each ends with `./gradlew verify` green, its own `Decider`/`Applier` tests, and — where
it changes a shape — a serialization round-trip and a `docs/api-reference.md` update.

Dependency edges are named explicitly; everything else may run in any order.

### BW9.1 — The 19 Brood War Combat cards

*Depends on: nothing.*

Author all 19 designs (§1.1) as `CombatCardFixtures` Brood War spec lists per race, alongside the
existing base-game lists, marked `ComponentAvailability.BROOD_WAR_ONLY`. Pure authoring: no new
`Ability`, no new `GainCondition`, no decider change.

- New per-race `BROOD_WAR_*_COMBAT_CARDS` lists and a `broodWarCombatCardSpecs(Race)` accessor
  mirroring `combatCardSpecs(Race)`.
- Printed card numbers are preserved (Brood War's Zerg 6 replaces core Zerg 6), so the display
  name stays `"Zerg Combat 6"` and the two are distinguished by `availability()`.
- Tests: one `Decider`/value test per design with a printed ability; a transcription test
  asserting values and icon sets against `docs/data/bw_combat_cards.ods` row-for-row.

**Rules:** `SET-BW-006` (Combat half, content).
**Exit:** all 19 designs exist as `CardDef.CombatCard`s in the catalog, each with typed effect data
or an empty ability list matching an empty `cardText`.

**As implemented.** Shipped as planned — zero new `Ability`/`GainCondition` vocabulary, zero
decider changes. `CombatCardFixtures` gained `BROOD_WAR_{ZERG,TERRAN,PROTOSS}_COMBAT_CARDS`
(7/7/5 = 19) and a `broodWarCombatCardSpecs(Race)` accessor, not yet wired into any faction's deck
(BW9.2's job).

- **One genuinely new thing: `BroodWarCombatCardEntry(int printedNumber, CombatCardSpec spec)`.**
  The base game's `combatCardSpecs(Race)` list relies on printed number = list position + 1; Brood
  War's per-race set is non-contiguous (Zerg replaces 6/10/11/12/14 and adds new 19/20), so printed
  number can't be recovered from position and is carried as data instead. `broodWarCombatCardSpecs`
  returns this pair type rather than a bare `CombatCardSpec` list.
- **One small DSL addition: `AbilityFixtures.splashRestrictedIf`.** Three designs (Zerg 14, Terran
  4/5) need a splash restricted to specific eligible targets *and* gated by a `GainCondition`
  together — the two existing `splash(...)` overloads each cover only one half, and giving them a
  shared varargs signature would make `splash(restriction, condition)` ambiguous between "restricted,
  no conditions" and "unrestricted, one condition". Not a new `Ability` variant — `Ability.Splash`'s
  existing five-field constructor already expresses this; only the authoring helper is new.
- **Confirms §1.1's "zero new vocabulary" finding held exactly**, including F5 (Terran 17/18 still
  carry `KEY-BG-290`'s worker-move clause) and the Scourge card→unit migration (Zerg 10/11/12 print
  ordinary values and no text — `KEY-BW-280` Sacrifice already lives on the unit via BW8.2's
  `broodWarUnitOverlays`).
- **Tests:** `BroodWarCombatCardCatalogTest` (engine.catalog, 20 tests) — row-for-row transcription
  of all 19 designs' values/matching-unit icons/card text against `docs/data/bw_combat_cards.ods`;
  every design's `abilities()` checked for equality against independently-raw-constructed `Ability`
  objects (not the same `AbilityFixtures` calls the production code uses, so the test can't pass by
  mirroring the SUT); every design carrying an `Ability.Gain` also gets a `ValuePipeline.compute`
  proof that its printed condition actually gates the bonus through a real card (both the "applies"
  and "doesn't apply" branch); a serialization round-trip for one `Standard` and one `Reinforcement`.
  Cards are built directly off `broodWarCombatCardSpecs`/`toCombatCard` since nothing is wired into
  `CatalogFixtures.m1Stub()` yet.
- No corrections to `docs/brood-war-plan.md` beyond §1.3's three already-recorded ones. No API
  contract changed (`CombatCardFixtures` stays internal, unexported until BW9.2 wires it into a
  faction deck), so `docs/api-reference.md` needs no update yet.

### BW9.2 — Ruleset-aware deck assembly (`SET-BW-006`'s "add" half)

*Depends on: BW9.1.*

The plumbing that turns authored cards into a real Brood War deck — closing the gap BW3 explicitly
deferred (F1).

- `CatalogFixtures.factionDecks()` gains a second pass appending each race's Brood War Combat cards
  and (as they land, BW9.3 onward) Technology cards, from a **reserved id block after all base-game
  ids** (F2), so no existing `CardId` moves.
- A per-faction extension hook for D6's Kerrigan divergence — unused until BW9.16, but built here
  so deck assembly has one shape rather than being reopened later.
- `SetupDecider`'s `splitFactionDecks` filters by `ComponentAvailability` via
  `CatalogAvailabilityQuery` (`docs/brood-war-plan.md §3` D2a's standing mechanism — **not** an
  inline `.filter(reachableUnder(...))`).
- **The completeness assertion:** under `Ruleset.broodWar`, every race's post-`SET-BG-090` Combat
  deck is exactly 20 cards, and under the base game exactly 18.

**Rules:** `SET-BW-006`, `SET-BG-090`, `SET-BG-100`.
**Exit:** a Brood War game deals a 20-card Combat deck for all three races; base-game golden
replays are byte-identical; no `CardId` in the exported catalog changed value.

**As implemented.** Shipped as planned, with one discovered gap fixed along the way (below).

- **`CatalogFixtures.factionDecks()` restructured into two passes.** The existing per-faction loop
  (base-game Combat + Technology cards) is unchanged and still claims ids `3..K` contiguously; a
  second loop over `Faction.values()` then appends, per faction, BW9.1's
  `CombatCardFixtures.broodWarCombatCardSpecs(race)` entries (ids `K+1...`) each marked
  `ComponentAvailability.BROOD_WAR_ONLY`, followed by `perFactionBroodWarTechCards(faction)` — the
  D6 per-faction hook, returning `List.of()` for every faction today (Kerrigan's own *Psionic Storm
  and Cloaking* is BW9.16's job). No existing base-game `CardId` moved, proved by a new
  min/max-id-ordering test rather than by re-deriving the exact allocated numbers (F2).
- **Found gap: `SetupDecider.splitFactionDecks` never filtered by `ComponentAvailability` at
  all.** Not a BW9.2 regression — it dates to before `ComponentAvailability` existed and was
  harmless as long as `catalog.factionCardPool()` held no `BROOD_WAR_ONLY` entries, which stayed
  true through BW8. Fixed by gating each pool card through `CatalogAvailabilityQuery.isReachable`
  before partitioning, mirroring `drawPlanets`'s existing use of the same query family (`docs/
  brood-war-plan.md §3` D2a) rather than an inline predicate. This is the actual mechanism behind
  the completeness assertion below, not the deck-assembly change alone.
- **The completeness assertion, proved end to end through the real `SPLIT_DECKS` cascade** (not by
  counting catalog entries): under `Ruleset.broodWar`, every one of the six factions' Combat draw
  pile is exactly 20 cards; under the base game, every one is exactly 18.
  `SetupDeciderBroodWarDeckAssemblyTest` (new file, `engine.reduce.decider`) covers all six
  factions under both rulesets, plus a "pool is exactly accounted for" regression under Brood War
  mirroring `SetupDeciderStartingHandsTest`'s existing base-game version of the same check.
- **`SetupDeciderStartingHandsTest`'s two pool-size assertions updated.** Both compared
  `splitZerg.technologyDeck().size() + splitZerg.combatCardDrawPile().size()` against
  `catalog.factionCardPool().get(faction).size()` directly — true only because the pool was
  previously 100% reachable under every ruleset. Now that the pool also carries `BROOD_WAR_ONLY`
  entries, both compare against the *reachable* subset of the pool instead (`CatalogAvailabilityQuery
  .isReachable(..., false)`), preserving the same base-game behavior the tests were already proving.
- **`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 43→44** and `catalog.golden.json` regenerated
  (`./gradlew catalogExport`) — the exported `Catalog` gained real content (19 new `CombatCard`
  entries across the six factions), following this project's standing convention of bumping the
  version on every `m1Stub()` content change, not only a shape change.
- No new `Command`/`Event`/`Rejection`/`PlayerView` field; `docs/api-reference.md` updated for the
  `Catalog` content/schema-version change and the `splitFactionDecks` gating fix (BW9.1/BW9.2 bullets
  added to the Scope/status blockquote).
- Verified with a clean `./gradlew verify`: full suite (1532+ tests) green, including every existing
  base-game golden replay test, byte-identical.

### BW9.3 — The eleven zero-new-vocabulary Technology designs

*Depends on: BW9.2.*

Author every Technology design expressible on today's vocabulary, and wire BW1's three already-
authored F4 unlock carriers into the decks they belong to.

| Design | Copies | Typed as |
|--------|--------|----------|
| Dark Swarm (Zerg) | 2 | `StripsGroundCapabilityExcept` (+ Dark Templar, new vs. the core card) |
| Lockdown (Terran) | 2 | `StripsOpposingCapability` (+ Valkyrie, Corsair) |
| Siege Mode (Terran) | 2 | `Splash(GROUND)` + `GrantsCollateralDamage` |
| Increased Reaver Capacity (Protoss) | 3 | `GrantsCollateralDamage` + `Splash(GROUND)` + `ReturnsToTechnologyDeck`; **three different printed value sets** (`SPO-BG-110` non-fungible copies) |
| Mind Control (Protoss) | 1 | `MindControlsOpponentFrontLine` (BW8.4) |
| Gamete Meiosis / Improved Reactors / Khaydarin Core | 1 each | `IncreasesCombatCardHandLimit(1)` + `GrantsRecharge(REINFORCEMENT)` (BW8.5/BW8.6) |
| Lurker Aspect / Guardian And Devourer Aspect / Summon Archon and Dark Archon | 1 each | `TechRequiredUnitUnlock` — **already authored at BW1**, wired into decks here |

This sub-milestone is where BW8's synthetic-fixture-only keywords finally get **real printed
carriers**: `KEY-BW-240` (Collateral Damage), `KEY-BW-260` (Mind Control), `KEY-BW-270` (Recharge),
and F12's hand-limit overlay. Each gets a test driving it through a real card rather than
`BattleDeciderTest`'s out-of-band fixtures.

**Rules:** `SET-BW-006`, `KEY-BW-240`, `KEY-BW-260`, `KEY-BW-270`, `SPO-BG-110`, `BLG-BG-070`…`090`.
**Exit:** 11 designs / 16 copies in the decks; every BW8 keyword has a real card exercising it.

**As implemented.** Shipped as planned, plus one restructuring of BW1's own out-of-band mechanism
(below) and one pre-existing test bug this milestone's own arithmetic exposed.

- **`TechCardFixtures` gained `BROOD_WAR_{ZERG,TERRAN,PROTOSS}_TECH_CARDS`** (5/5/6 = 16 copies
  across 11 designs) and a `broodWarTechCards(Race)` accessor mirroring `techCards(Race)` — no
  wrapper entry type needed the way `CombatCardFixtures.BroodWarCombatCardEntry` was (a Technology
  card's printed name is its own identity, never derived from list position). `CatalogFixtures
  .factionDecks()`'s existing second pass (BW9.2) now appends this list per race, right alongside
  `perFactionBroodWarTechCards`'s per-faction hook, from the same reserved id block.
- **BW1's three F4 unlock carriers moved into that same per-race list**, replacing their old
  standalone treatment: `CatalogFixtures.broodWarTechRequiredUnitUnlockCards()` (the fixed
  `9101`–`9103` ids, added directly to `cards()` outside `factionDecks()`/`factionCardPool()`) is
  gone entirely. *Lurker Aspect*, *Guardian And Devourer Aspect*, and *Summon Archon and Dark
  Archon* now go through the exact same per-faction duplication every other Brood War card gets —
  two Zerg-faction copies of the first two, two Protoss-faction copies of the third — rather than
  one shared catalog entry nobody's deck referenced. `BuildingModuleAuthoringAuditTest`'s own
  unlock-count regression guard was updated from "one shared copy each" to "two copies each, same
  as Guardian Aspect/Summon Archon" to match.
- **A new `AbilityFixtures.techPlayAreaUnlocks` (plural) helper** authors the two multi-unlock
  cards without a variadic-overload collision with the existing single-unlock `techPlayAreaUnlock`.
- **Four new `AbilityFixtures` one-line helpers** (`grantsCollateralDamage`,
  `mindControlsOpponentFrontLine`, `grantsRecharge`, `increasesCombatCardHandLimit`) — BW8 shipped
  these `Ability` variants but never gave them authoring-DSL wrappers, since nothing used them from
  a real card list until now.
- **Found and fixed a pre-existing test bug, the same shape BW9.2's own `F1` finding described**:
  `EngineTest#twoPlayerGalaxyPlacementRunsEndToEndThroughStartingForcesIntoTheFirstPlanningFrame`
  counted a faction's *whole* `factionCardPool()` Technology-card population, unfiltered by
  `ComponentAvailability`, and compared it against `Player.technologyDeck().size()` (which *is*
  filtered, by `SetupDecider.splitFactionDecks`). Harmless before this milestone because the pool
  held no `BROOD_WAR_ONLY` Technology cards; now fixed to gate through
  `CatalogAvailabilityQuery.isReachable(card, false)`, mirroring `SetupDeciderStartingHandsTest`'s
  own BW9.2 fix for the identical reason.
- **The completeness assertion, proved through the real `SPLIT_DECKS` cascade**
  (`SetupDeciderBroodWarDeckAssemblyTest`, extending BW9.2's own test): under Brood War, Zerg's
  Technology deck grows from 16 reachable base-game entries to 21 (+5: Dark Swarm ×2, Guardian And
  Devourer Aspect, Gamete Meiosis, Lurker Aspect), Terran's from 17 to 22 (+5: Lockdown ×2, Siege
  Mode ×2, Improved Reactors), Protoss's from 16 to 22 (+6: Increased Reaver Capacity ×3, Mind
  Control, Khaydarin Core, Summon Archon and Dark Archon) — matching this section's own 5/5/6 = 16
  copy count exactly. Base-game deck sizes (22/21/20) are unchanged and asserted byte-identical.
- **Every BW8 keyword now has a real-card proof**, not just its BW8 synthetic fixture (which stays,
  proving the mechanism's edge cases independent of any one card): `BattleDeciderTest` gained
  `collateralDamageFiresThroughTheRealSiegeModeCard`, `mindControlFiresThroughTheRealMindControlCard`,
  and `rechargeFiresThroughTheRealGameteMeiosisGrant`; `EventCardTurnQueryTest` gained
  `combatCardHandLimitIncludesAnActiveGameteMeiosisGrant` for F12's hand-limit half. One subtlety
  each test had to account for: Siege Mode/Lockdown/Increased Reaver Capacity keep their base-game
  printed name for a revised Brood War card, so a bare "first tech card named X" lookup silently
  returns the *base-game* copy — `BattleDeciderTest` gained a `broodWarTechCardNamed` helper
  filtering on `ComponentAvailability.BROOD_WAR_ONLY` specifically; Mind Control's reinforcement
  eligibility (`matchesSupportUnits`) needed a genuine Dark-Archon front line, unlike the BW8
  fixture's `UnitIconSet.any()`; Gamete Meiosis's Recharge proof needed the front-line values held
  neutral (reusing `rechargeState`'s own zero-attack pair) so mutual destruction wouldn't obscure
  the Recharge pause.
- **`BroodWarTechCardCatalogTest`** (new file, `engine.catalog`): row-for-row transcription of all
  11 designs against `docs/data/bw_tech_cards.ods` — cost, values, card text, and every `Ability`
  checked for equality against independently-raw-constructed `Ability` objects, the same
  can't-pass-by-mirroring-the-SUT discipline `BroodWarCombatCardCatalogTest` (BW9.1) established.
- **`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 44→45** and `catalog.golden.json` regenerated
  (`./gradlew catalogExport`) — real content growth (16 new `TechnologyCard` entries), following
  this project's standing convention.
- `docs/api-reference.md` updated: the `Catalog` schema-version bump, and a note that
  `GrantsCollateralDamage`/`MindControlsOpponentFrontLine`/`GrantsRecharge`/
  `IncreasesCombatCardHandLimit` are no longer synthetic-fixture-only.
- Verified with a clean `./gradlew verify`: full suite (1551+ tests) green, including every
  existing base-game golden replay test, byte-identical.

### BW9.4 — Conditional Collateral Damage → *Improved Flyer attack* ×2

*Depends on: BW9.3.*

F6: `Ability.GrantsCollateralDamage` gains `PVector<GainCondition> conditions`, evaluated by the
same `ValuePipeline#conditionsHold` path `Ability.Splash` already uses. Compact constructor keeps
the existing fieldless call sites (*Siege Mode*, *Increased Reaver Capacity*) unchanged.

Then author both copies, whose printed texts genuinely differ (`SPO-BG-110` again):

- copy 1: Guardian → +1 attack **and** Collateral Damage; Devourer → +1 health **and** Flying Splash
- copy 2: Guardian → Collateral Damage; Devourer → Flying Splash

**Rules:** `KEY-BW-240`, `SPO-BG-110`.
**Exit:** a Guardian front line triggers Collateral Damage and a Devourer front line does not, on
the same card, in the same battle.

**As implemented.** Shipped as planned. `Ability.GrantsCollateralDamage` gained `PVector<GainCondition>
conditions` plus a fieldless compact constructor, mirroring `Ability.Splash`'s own shape exactly;
`SkirmishResolutionDecider`'s end-of-Destroy-Units branch for the ability now gates on a new
`collateralDamageConditionsHold` helper (fed the identical facts `splashTriggersFor` already computes
for `Splash`'s own conditions) before checking for a legal candidate. Both copies were added to
`TechCardFixtures.BROOD_WAR_ZERG_TECH_CARDS`.

- **One corrected assumption while writing the `Decider`-level tests: unit type restrictions are
  real.** Guardian is air-to-ground only and Devourer is air-to-air only
  (`CatalogFixtures`'s own `UnitDef` entries), so the mechanism test's Guardian front line needed a
  *ground* opponent and the Devourer front line a *flying* one — a Guardian cannot legally destroy
  a flying unit at all (`CombatValueRules.canTarget`), which would have made that half of the proof
  vacuous.
- **One corrected assumption about `Event.SplashTriggerCredited`: it is not proof a `Splash` ability
  fired.** `SkirmishResolutionDecider.destroyOrCloak` emits it unconditionally for *any* ordinary
  destruction, crediting "this side destroyed the opposing front line" bookkeeping that a later,
  separate `evaluateSplashTriggers` pass (folded into `Event.SkirmishResolved.triggeredSplash`, not
  its own event) actually gates by conditions. Both new `Decider` tests were corrected to expect the
  credit event on the Guardian side too (it destroys the Marine via ordinary combat regardless of
  its own inapplicable Splash half) and to assert the *resolved* `triggeredSplash` list on the
  Devourer side.
- **Renumbering, expected and accepted.** Inserting two new entries into
  `BROOD_WAR_ZERG_TECH_CARDS` shifted every `CardId` allocated afterward in
  `CatalogFixtures#factionDecks()`'s second pass (Finding F2's own concern, but here **within**
  Brood War content added across two different sub-milestones rather than against base-game ids) —
  67 ids in the golden catalog moved. No production or test code names a Brood War `CardId` by raw
  number (`broodWarTechCardNamed`/`cardFor` both look up by printed name), so this is inert churn:
  `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 45→46 and `catalog.golden.json` regenerated, per
  that test's own drift-check contract.
- Two `Decider` tests added to `BattleDeciderTest` prove the mechanism through the real card (not
  just a synthetic double, unlike BW8.3's own `GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT`, which stays
  as the unconditional-grant fixture other tests still use): a Guardian front line pauses for
  `Command.ChooseCollateralDamageTarget`, a Devourer front line on the same card does not.
  `BroodWarTechCardCatalogTest` gained a transcription test for both copies' distinct ability lists
  and its own completeness count moved 5→7 (Zerg). `SetupDeciderBroodWarDeckAssemblyTest`'s Zerg
  Technology deck size moved 21→23 for the same reason.

### BW9.5 — `GainCondition.OwnFrontLineIs` over a set → *Heal* ×2

*Depends on: nothing (but composes with BW9.8).*

F7: generalize `OwnFrontLineIs(UnitDefId)` to `OwnFrontLineIs(UnitIconSet)`; every existing call
site becomes `UnitIconSet.of(x)`. Then author *Heal*: `Gain(0, 2, [OwnSupportingUnitIs(Medic),
OwnFrontLineIs({Marine, Firebat, Ghost})])`.

A mechanical refactor with no base-game behavior change, so it carries an explicit
"base-game golden replays byte-identical" check.

**Rules:** `KEY-BG-110`.
**Exit:** *Heal* grants +2 health for each of the three named front lines and nothing for a fourth.

**As implemented.** Shipped as planned, no surprises.

- **`GainCondition.OwnFrontLineIs(UnitDefId unit)` → `OwnFrontLineIs(UnitIconSet units)`** (F7).
  `AbilityFixtures.ownFrontLineIs` became a varargs `UnitDefId...` wrapper over `icons(...)`, so
  every existing single-unit call site (`Metabolic Boost`, the M9.2 Ultralisk-conditional Combat
  card, both BW9.4 *Improved Flyer attack* copies) needed no behavior change — only the two test
  files that raw-construct `Ability`/`GainCondition` independently of the DSL
  (`BroodWarCombatCardCatalogTest`, `BroodWarTechCardCatalogTest`) needed their bare `UnitDefId`
  arguments wrapped in `UnitIconSet.of(...)`, since those are deliberately not built through
  `AbilityFixtures`.
- **`ValuePipeline.conditionsHold`'s matching arm** changed from `frontLine.type().equals(c.unit())`
  to `c.units().matches(frontLine.type())` — the one production behavior site, and the only line
  that had to change to make every printed carrier keep working under the new shape.
- **Base-game behavior is unchanged and its golden replays byte-identical** — proved by a clean
  `./gradlew verify` with every pre-existing base-game test still green; only the *Catalog* export
  shape for this one condition changed (a nested `UnitIconSet` object instead of a bare unit-id
  string), which is a client/UI contract change, not a rules change.
- **`Heal` ×2** authored into `TechCardFixtures.BROOD_WAR_TERRAN_TECH_CARDS`: a reinforcement card
  (cost 0m/1g, matching the Medic as a *supporting* unit per `matches_support_units`), abilities
  `Gain(0, 2, [OwnSupportingUnitIs(Medic), OwnFrontLineIs({Marine, Firebat, Ghost})])` — exactly the
  two-condition shape §5's own brief named, needing no further mechanism.
- **Tests:** `GainConditionTest` updated for the new field/shape (`ownFrontLineIsCarriesItsUnits`,
  a new `ownFrontLineIsMatchesAnyUnitInItsSet`, and the round-trip case rewrapped). A new
  `ValuePipelineTest#gainOwnFrontLineIsConditionGatesOnAnyUnitInItsSet` proves the mechanism
  end-to-end through `ValuePipeline.compute` (not just data equality): the bonus applies for the
  first and third named front lines and not for a front line outside the set — mirroring the
  existing `OwnSupportingUnitIs`/`IsAttacker` mechanism tests' own shape, passed through the
  reinforcement-abilities slot (ungated by `BTL-BG-180`'s icon match, matching how `Heal`'s own
  card type works). `BroodWarTechCardCatalogTest` gained
  `healGrantsBonusForEachOfTheThreeNamedFrontLinesAndNothingForAFourth` (row-for-row transcription
  plus the same three-named/one-excluded proof at the catalog level) and its own completeness count
  moved 5→7 (Terran). `SetupDeciderBroodWarDeckAssemblyTest`'s Terran Technology deck size moved
  22→24 for the same reason.
- **`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 46→47** and `catalog.golden.json` regenerated
  (`./gradlew catalogExport`) — both the `OwnFrontLineIs` shape change and Heal's new content.
- `docs/api-reference.md` updated: a new BW9.5 bullet (shape change + schema bump), and the "rest
  of the expansion" pointer moved from BW9.5 to BW9.6.
- Verified with a clean `./gradlew verify`: full suite (1557 tests) green, including every existing
  base-game golden replay test, byte-identical.

### BW9.6 — "Sufficient strength" as a real comparison → *Metabolic Boost* (both printings)

*Depends on: nothing.*

D3. A new `GainCondition` expressing "the ability owner's own final attack is at least the
opposing side's final health" — `BTL-BG-200`'s own sufficiency test, reused rather than re-derived.

Care is needed on evaluation order: the condition gates a **health** bonus and reads **attack**, so
it does not feed itself, but it must be evaluated against the value state at the additive-bonus
stage of `ValuePipeline` and its exact position documented.

Applied to **both** the base-game and the Brood War *Metabolic Boost*, replacing M9's
`OpposingFrontLineType(GROUND)` reading. Because this changes base-game behavior, the sub-milestone
carries: a `Decider` test for each side of the comparison, and an explicit statement of whether any
base-game golden replay changed and why.

**Rules:** `KEY-BG-110`, `KEY-BG-130`, `BTL-BG-200`.
**Exit:** the bonus applies only when the Zergling can actually destroy the opposing ground unit;
the M9 mis-transcription is gone from both cards.

**As implemented.** Shipped as planned; the evaluation-order question turned out to have a real
answer, not just a documentation obligation.

- **`GainCondition.HasSufficientStrength()`** (fieldless): "own final attack ≥ opposing final
  health." `ValuePipeline.conditionsHold` gained two trailing `int` parameters, `ownFinalAttack`/
  `opposingFinalHealth`, to carry the values this one condition reads — every other variant reads
  only pre-derived facts already in scope. `compute`/`applyAdditiveBonuses` thread `opposingFinalHealth`
  through; `ownFinalAttack` needs no new parameter at the `compute` level, since it's just the
  running `attack` accumulator already local to `applyAdditiveBonuses`'s own loop — correct for
  every currently-printed carrier because Metabolic Boost only ever adds *health*, so nothing later
  in the same side's own ability list changes what "own final attack" means. Documented, not solved:
  Stage 4's own override (Stasis Field) can still zero the *true* final attack after this condition
  already ran — no printed card combines the two, so this is named in `applyAdditiveBonuses`'s own
  Javadoc rather than chased further.
- **The real cross-side dependency: `opposingFinalHealth` must be the opposing side's own fully
  resolved final health, not its pre-bonus base value** — reading BTL-BG-200 literally, "final
  health" already includes the opponent's own Gain bonuses (Improved Carapace, Bunker, Sunken
  Colony, …), and Stage 4 never modifies health (only attack), so a side's own `ValuePipeline
  .compute` output for `finalHealth` genuinely *is* BTL-BG-200's own value with no further caveat.
  Getting this right required a real ordering decision, not just a signature change:
  `SkirmishResolutionDecider.revealEvent` now always computes the **defender's** `SideResult`
  before the attacker's, and threads the defender's `finalHealth()` into the attacker's own
  `sideResult`/`ValuePipeline.compute` call. This is sound and not merely convenient: the only
  currently-printed carrier of `HasSufficientStrength` is `IsAttacker`-gated, so nothing on the
  defender's own side ever needs the reverse (the attacker's final health) — a true one-directional
  dependency, not an arbitrary tie-break. The defender's own (unused) `opposingFinalHealth` input,
  and both values at the two call sites that can never carry this condition at all today
  (`splashTriggersFor`/`collateralDamageConditionsHold`, since no printed `Splash`/
  `GrantsCollateralDamage` carries it), get sentinel values (`Integer.MIN_VALUE`/`MAX_VALUE`) chosen
  so the condition provably evaluates `false` rather than silently `true` if that ever changes.
- **One more documented, deliberately-unsolved gap:** `RuleId.SPO_BG_080`'s special-Mobilize-order
  +1 attack is applied by `sideResult` *after* `ValuePipeline.compute` returns (unchanged from
  before this milestone), so `HasSufficientStrength`'s own "own final attack" reading never sees
  it. No printed card combines Metabolic Boost with a special/gold Mobilize order's own bonus in
  the same skirmish, so this is named at both call sites rather than restructured.
- **Both printings corrected**, per D3: base-game `TechCardFixtures`'s own `Metabolic Boost` entry
  gained `hasSufficientStrength()` as a fourth AND-condition alongside the pre-existing three
  (`isAttacker`, `ownFrontLineIs(ZERGLING)`, `vsOpposingType(GROUND)` — the last one kept, since the
  printed text still names "an opposing **ground** unit" specifically). The Brood War printing
  (`bw_tech_cards.ods`: **one copy, not two**) joins `TechCardFixtures.BROOD_WAR_ZERG_TECH_CARDS`
  with the identical four-condition `Gain`.
- **Tests:** `GainConditionTest` round-trip; two new `ValuePipelineTest` mechanism proofs (the
  equals-or-exceeds comparison itself, and that `ownFinalAttack` reads the *running* accumulator —
  i.e. reflects an earlier attack-adding ability in the same list, not the pre-bonus base value);
  a `BroodWarTechCardCatalogTest` transcription proof for the real Brood War card; and — the sharpest
  proof, per this sub-milestone's own "Decider test for each side of the comparison" requirement —
  two `BattleDeciderTest` cases through the real base-game card and a real full `ResolveSkirmish`:
  one where the baseline attacker-attack-vs-defender-health pairing is already exactly sufficient
  (bonus applies), and one where the defender's own real Bunker reinforcement (`ownBaseInArea`,
  unrelated to Metabolic Boost) pushes his final health strictly above the attacker's final attack
  (bonus withheld) — the second case is the one that would have silently passed with a Stage-0
  (pre-bonus) reading instead of the real post-bonus one, so it's the regression test for the
  ordering decision above, not just for the condition's arithmetic.
- **No base-game golden replay changed.** No existing golden-replay fixture places Metabolic Boost
  in a scenario where the corrected condition disagrees with the old (wrong) one — `./gradlew
  verify` confirms every pre-existing base-game test, golden replays included, stays green.
- **`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 47→48** (new catalog content: the Brood War
  Metabolic Boost card, and the corrected base-game one's new fourth condition) and
  `catalog.golden.json` regenerated. `SetupDeciderBroodWarDeckAssemblyTest`'s Zerg Technology deck
  size moved 23→24 for the same reason.
- `docs/api-reference.md` updated: a new BW9.6 bullet, and the "rest of the expansion" pointer moved
  from BW9.6 to BW9.7.
- Verified with a clean `./gradlew verify`.

### BW9.7 — One-sided conditional attack override → *Optic Flare*

*Depends on: nothing.*

F10. A new fieldless `Ability` variant setting the **opposing** side's final attack to 0, gated on
the opposing side having no supporting unit in the skirmish — resolved at `ValuePipeline`'s
absolute-override stage alongside `SetsBothAttackToZero`. Fieldless and with the condition baked
into the variant's own identity, following `Splash.requiresOpposingLacksDetector`'s precedent for a
gate that reads the other side.

**Rules:** `BTL-BG-160`.
**Exit:** an unsupported opponent's attack drops to 0; a supported one's does not; the ability
owner's own attack is untouched either way.

**As implemented.** Shipped as planned, no surprises.

- **`Ability.SetsOpposingAttackToZeroIfUnsupported`** (fieldless), mapped to
  `HookPoint.COMPUTE_VALUES` alongside `SetsBothAttackToZero`. `ValuePipeline.applyOverrides` gained
  a trailing `Set<UnitId> ownSupportingUnits` parameter (threaded from `compute`'s own top-level
  parameter of the same name, the identical structural-presence reading
  `GainCondition.OwnSupportingUnitPresent` already uses) so Stage 4 can ask "does *this* side have a
  supporting unit" — the new override applies only when this side's own set is empty **and** the
  *opposing* side's active list carries the ability, keeping `SetsBothAttackToZero`'s own symmetric
  check (either side, unconditional) untouched.
- **`Optic Flare`** authored into `TechCardFixtures.BROOD_WAR_TERRAN_TECH_CARDS`: one copy only
  (`bw_tech_cards.ods` — unlike Heal/Lockdown's two), cost 1 mineral/1 gas, matching the Medic as a
  supporting unit, abilities `[SetsOpposingAttackToZeroIfUnsupported]`.
- **Tests:** `ValuePipelineTest#setsOpposingAttackToZeroIfUnsupportedOnlyZeroesAnUnsupportedOpponent`
  proves all three legs — an unsupported opponent's attack zeroes, a supported opponent's doesn't,
  and the ability owner's own attack is untouched even while itself unsupported.
  `BroodWarTechCardCatalogTest#opticFlareCarriesTheOpponentOnlyAttackOverride` transcribes the real
  card; its own completeness count moved 7→8 (Terran).
  `SetupDeciderBroodWarDeckAssemblyTest`'s Terran Technology deck size moved 24→25 (both factions).
- **`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 48→49** and `catalog.golden.json` regenerated
  (`./gradlew catalogExport`) — new catalog content only; inserting one entry into
  `BROOD_WAR_TERRAN_TECH_CARDS` shifted every `CardId` `CatalogFixtures#factionDecks()`'s second pass
  allocates afterward, the same inert-churn shape BW9.4 already established (no production or test
  code names a Brood War `CardId` by raw number).
- `docs/api-reference.md` updated: a new BW9.7 bullet, the `Ability`/`GainCondition` vocabulary
  lists in §9.4 gained `SetsOpposingAttackToZeroIfUnsupported` and (a pre-existing BW9.6 omission,
  fixed while touching this same list) `HasSufficientStrength`, and the "rest of the expansion"
  pointer moved from BW9.7 to BW9.8.
- Verified with a clean `./gradlew verify`: full suite green, including every existing base-game and
  Brood War golden replay/catalog test.

### BW9.8 — `UnitIconSet.OfType` + the `matches` sweep, and MOD-BG-050 suppression → *Disruptive Web* ×2

*Depends on: BW9.5 (both touch `UnitIconSet`/`OwnFrontLineIs`).*

F5. Two parts:

1. **`UnitIconSet` gains `record OfType(UnitType type)`.** Because a `UnitDefId` carries no type,
   `matches` changes signature from `matches(UnitDefId)` to `matches(UnitDef)`, and each of the 17
   call sites resolves its `UnitDef` first. This lands in `engine.catalog` (not `engine.query`), so
   the package dependency direction of `docs/architecture.md §9` is untouched — and it dovetails
   with BW9.17's overlay sweep, which pushes those same call sites through `UnitDefQuery.of`
   anyway.
2. **A new `Ability` suppressing `MOD-BG-050` Anti-aircraft Defenses** for the opposing side in
   this skirmish, read at the module-bonus site.

Then author both copies of *Disruptive Web*: `StripsOpposingCapability(OfType(GROUND), ground=false,
air=true)` + the suppression ability.

**Rules:** `GVF-BG-020`, `MOD-BG-050`.
**Exit:** every opposing ground unit loses air attack regardless of type, an opposing Air Support
module's +1-vs-flying bonus is suppressed for that skirmish only, and both are unaffected in a
skirmish where the card is not played.

**As implemented.** Shipped as planned, with one design decision beyond what the brief spelled
out: the Anti-aircraft Defenses grant itself needed a rework, not just its suppression.

- **`UnitIconSet.OfType(UnitType)`** added; `matches` changed signature from `matches(UnitDefId)` to
  `matches(UnitDef)` across all 17 production call sites (`BattleAbilityDecider`,
  `SkirmishArrangementDecider`, `SkirmishResolutionDecider` ×7, `ValuePipeline` ×4, `BattleQuery`,
  `CombatValueRules` ×3 via a new leading `Catalog` parameter on `reinforcementEligible`) — each
  resolves the unit's own `UnitDef` first, typically `catalog.units().get(id)`, exactly as planned.
  `ValuePipeline.activeAbilities`/`capabilityOverrides` (and their private `stripOpposingCapability`/
  `stripGroundExcept` helpers) also gained a leading `Catalog` parameter to reach the new signature.
  Test-only fallout: six catalog test files (`GainConditionTest`, `UnitIconSetTest`,
  `TechnologyOutcomeCatalogTest`, `CombatCardCatalogTest`, `BroodWarCombatCardCatalogTest`,
  `BroodWarTechCardCatalogTest`) call `matches` against bare `CatalogFixtures` constants and needed
  a small `unit(UnitDefId)`/`def(UnitDefId)` helper resolving through a cached `CatalogFixtures
  .m1Stub()` to keep compiling — mechanical, not part of the 17.
- **Corrected assumption: `MOD-BG-050`'s own grant had to stop being a generic `Ability.Gain`.**
  The brief's "read at the module-bonus site" undersold what that required — `Ability.Gain`
  instances carry no identity a suppression check could single out from other Gains in
  `playAreaAbilitiesFor`'s merged list, so Anti-aircraft Defenses is now the dedicated, fieldless
  `Ability.GrantsAntiAircraftDefensesIfOwnBaseInArea`, replacing `CatalogFixtures
  .AIR_SUPPORT_ABILITIES`'s old `Gain(1, 0, [OwnBaseInBattleArea, OpposingFrontLineType(FLYING)])`
  — the same "dedicated variant, condition baked into its own identity" treatment its own sibling
  `GrantsDetectorIfOwnBaseInArea` already has. `Ability.SuppressesOpposingAntiAircraftDefenses`
  (fieldless) is Disruptive Web's own half. Both classified at `HookPoint.COMPUTE_VALUES` (the
  Gain/`SetsOpposingAttackToZeroIfUnsupported` point), read together in `ValuePipeline
  .applyAdditiveBonuses`, which now also takes a trailing `PVector<Ability> opposingActiveAbilities`
  parameter (`compute` already had the value in scope) purely to run this one check.
- **`Disruptive Web` ×2** authored into `TechCardFixtures.BROOD_WAR_PROTOSS_TECH_CARDS`:
  `abilities(stripsOpposingCapability(false, true, UnitType.GROUND),
  suppressesOpposingAntiAircraftDefenses())`, plus a new `AbilityFixtures.stripsOpposingCapability`
  overload taking a `UnitType` (over `UnitIconSet.ofType`) alongside the existing `UnitDefId...`
  one.
- **Tests:** `UnitIconSetTest` gained `ofTypeMatchesEveryUnitOfThatTypeAndNoOther` and a
  serialization round-trip; `HookRegistryTest` gained
  `antiAircraftDefensesAndItsSuppressionFireAtComputeValues`; `BroodWarTechCardCatalogTest` gained
  `disruptiveWebStripsAirCapabilityFromEveryOpposingGroundUnitAndSuppressesAntiAircraftDefenses`
  (row-for-row transcription plus a ground/flying matches proof) and its own completeness count
  moved 6→8 (Protoss). `BuildingModuleAuthoringAuditTest`'s own Air Support shape assertion updated
  for the new dedicated ability. The sharpest proof, per this sub-milestone's own exit criterion:
  `BattleDeciderTest` gained
  `resolveSkirmishSuppressesAirSupportsAntiAircraftDefensesWhenDisruptiveWebIsPlayed`, a real
  `ResolveSkirmish` through a synthetic reinforcement carrying only the suppression half (isolating
  it from the ground-capability-strip half, already proven at the catalog level) — the attacker's
  Air Support module still owns a base in the area and still faces a flying front line, but his
  final attack stays the unboosted baseline rather than gaining the module's own +1, alongside the
  pre-existing `resolveSkirmishAppliesAirSupportsAntiAircraftDefensesGain` proving the unsuppressed
  case still applies the bonus. `SetupDeciderBroodWarDeckAssemblyTest`'s Protoss Technology deck
  size moved 22→24 (both factions).
- **`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 49→50** and `catalog.golden.json` regenerated
  (`./gradlew catalogExport`) — the `UnitIconSet.OfType` shape addition and the Air Support module's
  ability-shape change, plus Disruptive Web's new catalog content.
- `docs/api-reference.md` updated: a new BW9.8 bullet, `UnitIconSet`'s own entry gained the
  `matches(UnitDef)` signature note and `OfType`, the `Ability` vocabulary list in §9.4 gained
  `GrantsAntiAircraftDefensesIfOwnBaseInArea`/`SuppressesOpposingAntiAircraftDefenses`, and the
  "rest of the expansion" pointer moved from BW9.8 to BW9.9.
- Verified with a clean `./gradlew verify`: full suite green, including every existing base-game
  and Brood War golden replay/catalog test, byte-identical where no behavior changed.

### BW9.9 — Forced-destroy timing/scope fields and the pre-reveal pause point *(infrastructure)*

*Depends on: nothing. Blocks BW9.11.*

D4 + F4. No card content — the mechanism, proved against synthetic fixtures, exactly as BW8.6 did.

- `Ability.ForcesOpponentToDestroyMatchingUnit` gains `HookPoint timing` and
  `CandidateScope { BATTLE, SKIRMISH }`; `HookRegistry.pointOf` reads the field for this variant.
- `SKIRMISH` scope resolves candidates from the skirmish's own front-line + supporting units rather
  than `BattleQuery.unitsInContestedArea`.
- **A new pre-reveal pause point** in `decideResolveSkirmish`, between `resolveCancels` and
  `continueSkirmishResolution`, mirroring `Event.CancelReplacementAwaited`'s pause-and-resume shape.
  BW8.6's `PendingBattleDecision.SkirmishResolution.awaitingForcedDestroyChoice` facet,
  `Command.ChooseForcedDestroyTarget`, `Event.ForcedDestroyChoiceAwaited` and
  `Rejection.UnitNotAnEligibleCasualty` are all reused unchanged — only the insertion point becomes
  timing-dependent.
- `START_OF_BATTLE` timing routes through `BattleAbilityDecider`'s existing Step-2 machinery
  (per D1).
- The existing `END_OF_DESTROY_UNITS` path stays, for BW10's Zeratul.

**Rules:** `BTL-BG-130`, `BTL-BG-140`, `BTL-BG-030`.
**Exit:** a synthetic ability at each of the three timings resolves at the right point, with an
`Applier` fold test per pending facet and a serialization round-trip for the new frame shape; a
pre-reveal forced destroy is proven to change the subsequently-published `SkirmishCardsRevealed`
values.

#### As implemented — BW9.9

Landed close to the plan above, with three mechanism decisions the plan's own brevity left implicit
— real design forks, not deviations from anything the plan text actually specified — plus one
correction found by the owner after first landing (item 2 below).

1. **`timing` landed as a new catalog-owned enum, `engine.catalog.AbilityTiming`
   (`START_OF_BATTLE`/`ON_CARDS_REVEALED`/`END_OF_DESTROY_UNITS`), not a direct `HookPoint` field.**
   The plan's own "`HookPoint timing`" text, taken literally, would make `engine.catalog.Ability`
   depend on `engine.effect.HookPoint` — a `catalog → effect` edge that inverts `docs/architecture.md
   §9`'s "`catalog` depends on nothing" rule (`effect` already depends on `catalog`, not the other
   way). `HookRegistry.pointOf` now reads `f.timing()` through a small nested `switch` that
   translates each `AbilityTiming` constant to the real `HookPoint` the flow machine dispatches on
   — "reads the field for this variant" as the plan asked, just through a translation rather than a
   direct cast. `CandidateScope { BATTLE, SKIRMISH }` shipped exactly as planned, no such conflict
   (it's genuinely new catalog-only vocabulary).
2. **Correction: `ON_CARDS_REVEALED` first shipped fully pre-reveal, then was fixed to fire after
   cards flip but before values compute.** The first pass paused before `revealEvent` was ever
   called at all — literally before sub-step (a) — reading F4 (written when `revealEvent` was one
   atomic call) more strictly than D4's own table row ("after Cancel, **before value computation**")
   actually asked for. Flagged after landing: fully pre-reveal makes the client see a forced-destroy
   prompt with no visible cause (neither side's cards shown yet), and, checked against `docs/rules.md`
   directly, is flatly wrong — `BTL-BG-140` names three sub-steps, (a) reveal, (b) compare values,
   (c) destroy; `BTL-BG-210` says an untimed card resolves during sub-step (b), i.e. *after* (a);
   Feedback's own printed text (`docs/data/bw_tech_cards.ods`) carries no italicized timing at all.
   So Feedback belongs after the reveal, not before it. Fix: `revealEvent` now represents sub-step
   (b) alone; a new `Event.CombatCardsFlipped(order, skirmishIndex, attackerStandard,
   attackerReinforcement, defenderStandard, defenderReinforcement)` represents sub-step (a) alone
   (`BTL-BG-150`), fully public like `SkirmishCardsRevealed` itself, emitted immediately before the
   first forced-destroy pause a skirmish opens. Scoped narrowly: emitted only when an
   `ON_CARDS_REVEALED` trigger is actually about to pause (`resolvePreValueForcedDestroyThenContinue`
   gates it on `startSide == ATTACKER`, true only on a skirmish's first entry into that check, never
   a resumption) — every other skirmish, base game or Brood War alike, still gets sub-steps (a)/(b)
   bundled into one `SkirmishCardsRevealed`, unchanged, since nothing else needs the bare identity
   fact split out on its own (`CLAUDE.md`'s "split only on evidence" convention: the evidence is
   `BTL-BG-140`'s own three sub-steps plus this real second producer). D4/F4 above both carry their
   own correction notes recording this.
3. **`START_OF_BATTLE` needed a new top-level `PendingBattleDecision` variant, not a reuse of the
   Step-7 shapes.** `Command.ChooseForcedDestroyTarget`/`Event.ForcedDestroyChoiceAwaited`/
   `PendingBattleDecision.SkirmishResolution.awaitingForcedDestroyChoice` all carry (or are scoped
   to) a `skirmishIndex` — meaningless at Step 2, which precedes Step 5's skirmish arrangement
   entirely. New `PendingBattleDecision.StartOfBattleForcedDestroy(BattleSide abilityOwner)`, the
   same "disjoint top-level variant when the pause context is genuinely different" reasoning that
   already keeps `Retreat` separate from `SkirmishResolution`, plus a new `Frame.BattleFrame
   .pendingStartOfBattleForcedDestroy()` accessor mirroring `resolvingSkirmish()`/`pendingRetreat()`.
   A dedicated `Command.ChooseStartOfBattleForcedDestroyTarget(player, order, target: UnitId)` and
   `Event.StartOfBattleForcedDestroyChoiceAwaited(order, abilityOwner)` follow from that (no
   `skirmishIndex` to carry); `Rejection.UnitNotAnEligibleCasualty` is still reused as-is for the
   ineligible-target case (same payload shape, only the recomputation differs — BW8.6's own
   precedent for this exact reuse). One more new event, `Event.StartOfBattleForcedDestroyResolved
   (order)`, closes the pause: unlike `Event.RechargeChoiceResolved`'s own no-op sibling (Step 7's
   own terminal event, `SkirmishResolved`, already blanket-clears `pending` for every facet), Step 2
   has no such terminal event, so this one's own `Applier` fold must clear `pending` itself before
   `Command.UseStartOfBattleAbility`'s ordinary `closeStartOfBattleTurn` tail can safely resume.
   `decideUseStartOfBattleAbility` gained one more branch (`ForcesOpponentToDestroyMatchingUnit` at
   `START_OF_BATTLE`, always a free/empty payment) alongside its existing two Detector-grant
   branches; `LegalCommandGenerator` gained a matching `legalChooseStartOfBattleForcedDestroyTargets`
   and an extended `legalUseStartOfBattleAbilities` branch, both over-inclusive-enumerate-then-let-
   decide-filter, the same shape `legalChooseForcedDestroyTargets` already uses for Step 7.
4. **The Step-7 timing branch needed no new pending shape.** `decideChooseForcedDestroyTarget`
   determines which continuation to resume into (`resolvePreValueForcedDestroyThenContinue` for
   `ON_CARDS_REVEALED`, the existing `resolveEndOfDestroyUnitsThenFinalize` for
   `END_OF_DESTROY_UNITS`) by re-finding the triggering ability among the owner's own currently-active
   abilities and reading its `timing()` directly — `forcesOpponentToDestroyMatchingUnitAbility` was
   widened from searching only `HookPoint.END_OF_DESTROY_UNITS`-filtered abilities to searching all
   of `activeAbilitiesFor`'s own unfiltered list. This is exactly the "reused unchanged" the plan
   promised for `awaitingForcedDestroyChoice`/`Command.ChooseForcedDestroyTarget`/`Event
   .ForcedDestroyChoiceAwaited`: no field on any of those three gained a timing tag; only the
   decider's own resumption logic branches.
5. **`forcedDestroyCandidates` gained `Skirmish skirmish`/`BattleSide opposingSide` parameters** to
   support `CandidateScope.SKIRMISH`'s own pool (the opposing side's front-line unit plus `{@code
   ownSupportingUnits}` in that skirmish only) alongside the pre-existing `CandidateScope.BATTLE`
   pool (`BattleQuery.unitsInContestedArea`, unchanged). `resolveEndOfDestroyUnitsThenFinalize`'s own
   call site, `resolvePreValueForcedDestroyThenContinue` (new), and `decideChooseForcedDestroyTarget`
   all thread the extra parameters through.
6. **New tests**: `BattleDeciderTest` gained three `ON_CARDS_REVEALED`/`CandidateScope.SKIRMISH`
   cases (the pause fires right after `Event.CombatCardsFlipped` but before `SkirmishCardsRevealed`;
   `SKIRMISH` scope excludes a battle-wide reserve unit `CandidateScope.BATTLE`'s own existing test
   proves *is* legal; destroying a supporting unit before values compute changes the subsequently
   published `finalAttack` from 1 to 0) and nine `START_OF_BATTLE` cases (trigger pauses/fizzles,
   resolution destroys and continues Step 2's turn cycle, three rejections, two `Applier` fold
   tests). `GameStateSerializationTest` gained one round trip for `PendingBattleDecision
   .StartOfBattleForcedDestroy` — "the new frame shape" the plan's own exit criterion named. The one
   pre-existing fixture (`FORCES_DESTROY_REINFORCEMENT`, BW8.6) was updated to carry `AbilityTiming
   .END_OF_DESTROY_UNITS`/`CandidateScope.BATTLE` explicitly, proving every one of BW8.6's own nine
   tests still passes byte-identical under the new fields.
7. **`docs/data/wire-manifest.json` regenerated twice** (`WireManifestTest`, once per commit): the
   new `Command`, three new `Event`s (`StartOfBattleForcedDestroyChoiceAwaited`/`Resolved`, and
   `CombatCardsFlipped` from the item-2 correction), and the new `Rejection` all needed the committed
   manifest refreshed. `docs/api-reference.md` updated across both commits: new BW9.9 status
   paragraph (revised for the reveal/value-split correction), new `Command`/`Event`/`Rejection`/
   `PendingBattleDecision` rows, the `Ability` catalog prose widened, and the "rest of the expansion"
   pointer moved from BW9.9 to BW9.10. No `Catalog`/`CatalogExporter` schema change — neither
   `timing` nor `scope` is ever populated by a real exported card yet (BW9.11's job), matching
   BW8.6's own precedent.
- Verified with a clean `./gradlew verify`: full suite green, rule coverage unchanged at BW 45/82
  (every citation here reuses an already-implemented-and-tested rule ID, per the plan's own scope).

### BW9.10 — `UnitPredicate` as inert data + its query evaluator *(infrastructure)*

*Depends on: BW9.8 (`UnitType` vocabulary). Blocks BW9.11.*

D2. Strip `boolean matches(UnitDefId)` from `UnitPredicate`; the hierarchy becomes pure data with
the variants the three real cards need — a type class, an assist-unit test, and a
cost-below-a-live-unit-count comparison. A new `engine.query` evaluator resolves candidates with
full state/catalog/battle context and becomes the single reading for every forced-destroy candidate
set.

`CatalogExporter` exports the new variants; `docs/api-reference.md`'s `Catalog` section is updated.

**Rules:** none of its own — infrastructure BW9.11 and BW10 cite.
**Exit:** each variant has a query-level test against a synthetic fixture, independent of any real
card; `CatalogExporter` round-trips them.

#### As implemented — BW9.10

Landed exactly to plan; no forks or corrections.

- `UnitPredicate` lost `boolean matches(UnitDefId)` and its lone `Any` placeholder entirely — the
  sealed hierarchy is now `OfType(UnitType)` (Charon Boosters/BW10's Zeratul: "his participating
  flying units"/"his ground units"), `AssistUnit()` (Feedback: "his assist units in the skirmish"),
  and `CostBelowUnitCount(UnitType type, UnitDefId countedUnit)` (Leg Enhancements: "his ground
  units ... with cost ... less than the number of your Zealots in the battle").
- New `engine.query.UnitPredicateQuery.matches(GameState, Catalog, Frame.BattleFrame, PlayerId
  abilityOwner, UnitId candidate, UnitPredicate)` is the single evaluator: `candidate`'s own
  `UnitDef` is resolved via `UnitDefQuery.of` (`SET-BW-008`); `CostBelowUnitCount` alone reads
  `abilityOwner` and re-derives its live count of `countedUnit` from `BattleQuery
  .unitsInContestedArea(state, frame, abilityOwner)` — a fresh recomputation each call, not a
  snapshot, the same "pure given nothing else touches it between the trigger and a possible
  choose-and-destroy command" shape `forcedDestroyCandidates` itself already uses.
- Both existing candidate-computation call sites (`BattleAbilityDecider
  .startOfBattleForcedDestroyCandidates`, `SkirmishResolutionDecider.forcedDestroyCandidates`) and
  all four of the latter's own call sites now thread an `abilityOwnerController: PlayerId` through
  to `UnitPredicateQuery.matches`, alongside the `Catalog` `startOfBattleForcedDestroyCandidates`
  didn't previously need — an internal signature change only, `LegalCommandGenerator`'s own
  enumerations untouched (they already over-enumerate and let `decide` filter, per their own
  Javadoc, so they never called `.matches` directly).
- `CatalogExporter` needed no code change at all: its serializer walks any sealed-interface record
  by reflection (`sealedKindOf`/`serializeRecord`), so `OfType`/`AssistUnit`/`CostBelowUnitCount`
  export automatically once BW9.11 wires a real card to one — the same "generic, not per-variant"
  mechanism that already carried BW9.8's `UnitIconSet.OfType` with no exporter change, and the same
  reason neither that milestone nor this one added a dedicated `CatalogExporterTest` case: nothing
  in the exporter is variant-specific to test.
- `BattleDeciderTest`'s three pre-existing synthetic fixtures (`FORCES_DESTROY_REINFORCEMENT`,
  `FORCES_DESTROY_ON_REVEAL_REINFORCEMENT`, `FORCES_DESTROY_START_OF_BATTLE_TECH`, all BW8.6/BW9.9)
  swapped their retired `UnitPredicate.Any()` placeholder for `UnitPredicate.OfType(UnitType
  .GROUND)` — every candidate unit those mechanism tests use (Zerglings, Marines) is a ground unit,
  so this changes no test's own outcome, only which variant stands in for "matches everything these
  tests care about."
- New `UnitPredicateTest` (serialization round-trip per variant, `engine.catalog`, mirroring
  `UnitIconSetTest`'s own convention) and `UnitPredicateQueryTest` (`engine.query`, the plan's own
  exit criterion — each variant proved at its boundary against a synthetic Protoss fixture: `OfType`
  ground-vs-flying; `AssistUnit` High Templar-vs-Zealot; `CostBelowUnitCount`'s type gate, its
  strict-inequality boundary at an equal cost/count, and that it counts only the ability owner's own
  units, never the opponent's).
- `docs/api-reference.md`: new BW9.10 status paragraph, the live `Ability
  .ForcesOpponentToDestroyMatchingUnit` prose in the `Catalog` section rewritten to name the three
  real variants instead of the retired placeholder, and the "rest of the expansion" pointer moved
  from BW9.10 to BW9.11.
- Verified with a clean `./gradlew verify`: full suite green, rule coverage unchanged at BW 45/82
  (this sub-milestone cites no rule ID of its own, per its own scope note above).

### BW9.11 — The F13 trio: *Feedback* ×2, *Charon Boosters*, *Leg Enhancements*

*Depends on: BW9.9, BW9.10.*

Authoring only, onto the two infrastructure sub-milestones above.

- *Feedback* — `ON_CARDS_REVEALED`, `SKIRMISH` scope, assist-unit predicate. Plus D5's implied-cancel
  test: the opponent's reinforcement contributes **zero bonus and zero abilities** once its last
  matching unit dies, and a written justification entry in the authoring audit.
- *Charon Boosters* — `START_OF_BATTLE`, `BATTLE` scope, flying-type predicate, gated on the owner
  being the defender and having a Goliath in the battle; consumes `BTL-BG-030`'s slot (D1).
- *Leg Enhancements* — `START_OF_BATTLE`, `BATTLE` scope, ground type **and** cost below the live
  count of the owner's Zealots in the battle; gated on the owner being the attacker; consumes the
  slot (D1).

**Rules:** `BTL-BG-030`, `BTL-BG-130`, `GVF-BG-040`.
**Exit:** each card's printed eligibility predicate is tested at both its boundary conditions, and
the `BTL-BG-030` one-ability cap is proven to refuse a second start-of-battle ability in the same
battle.

#### As implemented — BW9.11

Landed close to the plan above, with one real design fork the plan's own brevity left implicit —
Charon Boosters/Leg Enhancements' printed usability conditions ("if you are the defender and have a
Goliath...", "if you are the attacker...") turned out not to be expressible on any vocabulary that
already existed.

1. **`Ability.ForcesOpponentToDestroyMatchingUnit` gained two trailing fields,
   `Optional<engine.state.BattleSide> requiredSide` and `UnitIconSet requiredOwnUnitPresent`,
   rather than folding the usability gate into `predicate` or a `GainCondition`.** D2's own table
   only ever named `predicate` as gating which of the *opponent's* units are legal targets;
   Charon Boosters/Leg Enhancements additionally gate whether the ability's own *owner* may use it
   at all — a genuinely different axis BW9.9/BW9.10 never anticipated. `GainCondition` was
   rejected outright: its whole vocabulary evaluates a `Gain`'s bonus, never a command's own
   legality, and threading it through `Command.UseStartOfBattleAbility` would mean a second
   evaluator for the same concept `BattleAbilityDecider` already owns. A three-argument
   constructor overload (`predicate`, `timing`, `scope` alone) keeps every one of BW9.9/BW9.10's
   own synthetic fixtures and Feedback's own real authoring unchanged, defaulting both new fields
   to "always satisfied" (`Optional.empty()`/`UnitIconSet.any()` — a battle participant always has
   at least one unit in the contested area, so an unconditional `UnitIconSet.any()` is a true
   no-op, not merely a stand-in).
2. **Both fields are consulted only in `BattleAbilityDecider.decideUseStartOfBattleAbility`**,
   checked in order (side first, then presence) before any candidate is computed, each with its
   own new `Rejection` (`ForcedDestroyAbilityWrongBattleSide`/`ForcedDestroyAbilityRequiredUnitAbsent`)
   — refusing outright consumes no `BTL-BG-030` slot, unlike a live fizzle (empty candidate set),
   which still counts as the turn's one action per D1. Neither `SkirmishResolutionDecider`'s own
   `ON_CARDS_REVEALED`/`END_OF_DESTROY_UNITS` paths gained any check: no printed card at either
   timing needs one yet, and there is no comparable "use" command at Step 7 to gate (a Combat card
   is simply placed, not activated).
3. **Leg Enhancements needed no `requiredOwnUnitPresent` at all**, confirming D1's own prediction:
   `UnitPredicate.CostBelowUnitCount`'s live Zealot-count comparison already evaluates false for
   every candidate when the owner controls zero Zealots, so the "if you are the attacker" gate
   stands alone as `requiredSide`.
4. **`AbilityFixtures` gained one predicate-construction trio (`matchingType`/`matchingAssistUnit`/
   `matchingCostBelowUnitCount`) and three `forcesOpponentToDestroyMatchingUnit` overloads** (no
   gate / side-only / side-plus-presence), mirroring every other keyword's own DSL-helper
   convention rather than hand-rolling `new Ability.ForcesOpponentToDestroyMatchingUnit(...)` at
   each of the three call sites.
5. **Feedback's own D5 implied-cancel test needed a real Dark Archon front line for the
   attacker.** The first draft gave the ability owner an ordinary Zergling front line and failed:
   Feedback is itself a Reinforcement card (`matching_units: dark_archon`), so
   `CombatValueRules.reinforcementEligible` judged Feedback itself ineligible for an owner with no
   Dark Archon anywhere in the skirmish, and the forced-destroy trigger never fired at all — a
   reminder that a Reinforcement-card `Ability`'s own eligibility gate (already-existing base-game
   mechanism) sits *in front of* any `Ability` it carries, forced-destroy included. Fixed by giving
   the attacker a Dark Archon front line; the real Ensnare (Zerg, matching a Queen) then proved
   D5's "zero bonus and zero abilities" claim directly via `Event.SkirmishCardsRevealed.SideResult
   .reinforcementEligible` flipping to `false`, `Ability.Gain(0, 1)`'s own health bonus disappearing,
   and `Ability.NullifiesOpposingSupport` no longer zeroing the opponent's own Hydralisk support
   contribution — proving the whole ability, not just its `Gain`, goes inert.
6. **`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 50→51**: the first milestone to populate
   `ForcesOpponentToDestroyMatchingUnit`'s two new fields (and `UnitPredicate`'s three BW9.10
   variants) on a real exported card. `docs/data/wire-manifest.json` regenerated for the two new
   `Rejection` variants; `docs/api-reference.md` updated (new BW9.11 status paragraph, `Ability`
   catalog prose, `Command`/`Rejection` table rows, the "rest of the expansion" pointer moved from
   BW9.11 to BW9.12).
7. **Correction (found in post-landing review): Step 2's own pending forced-destroy choice didn't
   block a second Step-2 action from the same player.** Charon Boosters/Leg Enhancements are the
   first *real* cards to ever reach the `START_OF_BATTLE` pause BW9.9 built — only a synthetic
   fixture had exercised it before, so the gap was invisible until real gameplay could reach it.
   `Event.StartOfBattleForcedDestroyChoiceAwaited`'s own `Applier` fold (correctly, by BW9.9's own
   design) leaves `Frame.BattleFrame.awaiting` pointed at the ability's own owner for the whole
   pause window — the turn only really closes once the opponent resolves `Command
   .ChooseStartOfBattleForcedDestroyTarget`. But `BattleDecider.currentAwaitedStep` — the shared
   choke point every other Step-2 command runs through — checked only `step`/`awaiting`, never
   `frame.pending()`, so the ability's own owner could submit a second Step-2 command (another
   `UseStartOfBattleAbility`, or simply `PassStartOfBattleAbilities`) while his own trigger's
   casualty choice was still unresolved, and have it accepted — silently granting a second
   start-of-battle action in violation of `BTL-BG-030`'s one-per-battle cap. Confirmed live before
   fixing: folding a real pause and then submitting `PassStartOfBattleAbilities` for the same
   player was wrongly accepted, advancing `awaiting` to the opponent out from under the still-open
   pause. Fix: `currentAwaitedStep` now refuses with a new `Rejection
   .StartOfBattleForcedDestroyChoicePending` whenever `frame.pending()` is a `PendingBattleDecision
   .StartOfBattleForcedDestroy` — checked once, centrally, so it covers all six Step-2 commands
   (`UseStartOfBattleAbility`/`UseConsume`/`UseEventCardStartOfBattleAbility`/`UseRetreatEventCard`/
   `PassStartOfBattleAbilities`/`UseGuardToken`) with no per-command duplication.
   `Command.ChooseStartOfBattleForcedDestroyTarget` itself is unaffected — it resolves via `BattleDecider
   .battleFrameTurn`, not `currentAwaitedStep`, so the new check never blocks its own resolution.
   `docs/data/wire-manifest.json` regenerated again for the new `Rejection`; `docs/api-reference.md`
   gained a dedicated bugfix paragraph plus the new rejection threaded through every affected
   command's own row. A regression test (`useStartOfBattleAbilityRefusesASecondActionWhileAForced
   DestroyChoiceIsStillPending`) proves both a second `UseStartOfBattleAbility` and a bare
   `PassStartOfBattleAbilities` are refused while the pause is open.
- Verified with a clean `./gradlew verify`: full suite green, rule coverage unchanged (every
  citation here reuses an already-implemented-and-tested rule ID, per the plan's own scope note).

### BW9.12 — *Restoration*

*Depends on: nothing.*

A new `Ability`: at start of battle, if the owner has a Medic in the battle, he may draw 1
additional Combat card. A used, optional start-of-battle ability consuming `BTL-BG-030`'s slot
(D1), routed through the existing `Command.UseStartOfBattleAbility` path and
`LegalCommandGenerator`'s existing play-area enumeration.

**Rules:** `BTL-BG-030`, `BTL-BG-040`.
**Exit:** the extra card is drawn from the owner's own Combat deck with the in-state `Rng`, is
refused without a Medic in the battle, and is refused as a second start-of-battle ability.

#### As implemented — BW9.12

Landed exactly to plan, with no design fork — unlike BW9.11's F13 trio, Restoration's own printed
usability gate ("if you have a Medic in the battle") is the same shape `Ability.DestroyForCombatCards`
(Consume) already carries, not a new axis.

1. **New `Ability.DrawsCombatCardsIfUnitPresent(UnitIconSet requiredUnitPresent, int cardsDrawn)`**,
   classified at `HookPoint.START_OF_BATTLE`. Deliberately not folded into `DestroyForCombatCards`
   itself: that ability always destroys something to draw, and Restoration destroys nothing — a
   third field defaulting to "no destruction" would make every existing Consume call site read an
   inert argument for a distinction only one card ever needed.
2. **`BattleAbilityDecider.decideUseStartOfBattleAbility` gained one more `else if` branch**,
   mirroring `Command.UseConsume`'s own tail: refuse a non-empty `Payment` (free ability), refuse
   `Rejection.RestorationRequiresUnitPresent` when no unit in the contested area matches
   `requiredUnitPresent`, otherwise draw `cardsDrawn` cards via the existing `BattleDecider
   .drawCombatCards`, fold the draw event locally (`Applier.applyAll`) before computing
   `closeStartOfBattleTurn`, and thread the advanced `Rng` through — the same "don't lose the bonus
   draw to a stale pre-draw pile" fix Consume's own defender-closes-Step-2 case already needed,
   confirmed live again here by a dedicated regression test
   (`useStartOfBattleAbilityRestorationAsTheDefenderClosingStepTwoDoesNotLoseItsOwnDrawToStepThrees`).
3. **`LegalCommandGenerator.legalUseStartOfBattleAbilities` gained the matching branch** (free
   payment, same as the forced-destroy pair) — the enumeration `decide` then filters down to
   whether a Medic is actually present, per that method's own "small enumerable pool, let decide
   filter" convention.
4. **One real Technology card**: `TechCardFixtures.BROOD_WAR_TERRAN_TECH_CARDS` gains Restoration
   (1 copy, 0 mineral/1 gas, matching `docs/data/bw_tech_cards.ods`'s single terran/play_area row).
   `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 51→52 (the new `Ability` variant plus the new
   catalog content); `catalog.golden.json` regenerated. `docs/data/wire-manifest.json` regenerated
   for the new `Rejection` variant. `docs/api-reference.md` updated (new BW9.12 status paragraph,
   `Ability` catalog prose, the `UseStartOfBattleAbility` command row and its rejection list, a new
   `RestorationRequiresUnitPresent` rejection-table row, the `CATALOG_SCHEMA_VERSION` figure, and the
   "rest of the expansion" pointer moved from BW9.12 to BW9.13).
5. **Fixture fallout**: `BroodWarTechCardCatalogTest`'s Terran completeness count moved 9→10, plus a
   dedicated `restorationDrawsAnExtraCombatCardIfAMedicIsPresent` catalog test built independent of
   `AbilityFixtures`'s own DSL, per that file's own "cannot pass merely by mirroring the production
   call" discipline. `SetupDeciderBroodWarDeckAssemblyTest`'s Terran (Raynor/Mengsk) Brood-War
   technology-deck size moved 26→27.
- Verified with a clean `./gradlew verify`: full suite green, rule coverage unchanged (every
  citation here reuses an already-implemented-and-tested rule ID, per the plan's own scope note).

### BW9.13 — *Pneumatic Carapace*

*Depends on: nothing.*

"When attacking, you may exceed the area's unit limit by 3 (instead of 2)." A new `Ability` read as
a per-player runtime overlay on `MOB-BG-090`'s allowance — the same "derived reading, not a stored
field" shape F12's hand-limit overlay uses. Consumed at `MobilizeDecider`'s limit check
(`MobilizeDecider.java:238`) and mirrored in `legalCommands`' movement enumeration.

**Rules:** `MOB-BG-090`, `UNIT-BG-010`.
**Exit:** an attacking owner may move a third unit past the limit and a non-owner may not; the
allowance does not apply when the owner is not attacking.

#### As implemented — BW9.13

Landed exactly to plan, with no design fork.

1. **New `Ability.IncreasesAttackerUnitLimitBonus(int amount)`**, classified at the new
   `HookPoint.MODIFIES_ATTACKER_UNIT_LIMIT` — the same "classified for exhaustiveness, queried
   directly" shape `IncreasesCombatCardHandLimit`'s `MODIFIES_COMBAT_CARD_HAND_LIMIT` already uses,
   since this grant is never consumed through a battle-time hook at all: the only play-area
   `Ability` in the catalog read at Mobilize time rather than skirmish-resolution time.
2. **New `ConstructionQuery.attackerUnitLimitBonus(state, catalog, player)`**, reading `player`'s
   own `BattleQuery.playAreaAbilitiesFor` (the same F12 hand-limit-overlay read
   `EventCardTurnQuery.combatCardHandLimit` already does) and taking `Math.max` of the printed
   allowance (2) and every held grant's `amount` — "instead of 2", not additive, though moot in
   practice since only one printed copy exists. `MobilizeDecider.decideDestination`'s own
   `MOB-BG-090` branch (`limit += 2`) now reads `limit += ConstructionQuery
   .attackerUnitLimitBonus(...)` — its only call site; `DefendDecider`'s sibling branch stays
   structurally unreachable there exactly as its own Javadoc already documents, so it needed no
   change.
3. **One real Technology card**: `TechCardFixtures.BROOD_WAR_ZERG_TECH_CARDS` gains Pneumatic
   Carapace (1 copy, 0 mineral/1 gas, matching `docs/data/bw_tech_cards.ods`'s single
   zerg/play_area row). `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 52→53 (the new `Ability`
   variant plus the new catalog content); `catalog.golden.json` regenerated. No wire-manifest
   change: no new/changed `Command`/`Event`/`Rejection` field, since the existing
   `Rejection.AreaUnitLimitExceeded` already carries `limit` as data. `docs/api-reference.md`
   updated (new BW9.13 status paragraph, the `Ability` catalog prose, the `CATALOG_SCHEMA_VERSION`
   figure, and the "rest of the expansion" pointer moved from BW9.13 to BW9.14).
4. **Fixture fallout**: `BroodWarTechCardCatalogTest`'s Zerg completeness count moved 8→9, plus a
   dedicated `pneumaticCarapaceRaisesTheAttackerUnitLimitAllowanceToThree` catalog test built
   independent of `AbilityFixtures`'s own DSL, per that file's own "cannot pass merely by mirroring
   the production call" discipline. `SetupDeciderBroodWarDeckAssemblyTest`'s Zerg (Overmind/
   Kerrigan) Brood-War technology-deck size moved 24→25. `MobilizeDeciderTest` gained a real-card
   `mobilizeFrameStateOnWithKerriganPneumaticCarapace` fixture and two Decider-level tests proving
   the raised limit end to end: a fifth attacker unit legal with the card, a sixth still refused.
- Verified with a clean `./gradlew verify`: full suite green, rule coverage unchanged (both cited
  rule IDs were already implemented and tested, per the plan's own scope note).

### BW9.14 — *Maelstrom*

*Depends on: nothing (D12's roster already exists, F9).*

- A new `Ability`, and `ExecutionDecider.orderRevealReactionRoster` extended to enroll players
  holding it (the second consumer its Javadoc already anticipates).
- A command playing it from the reaction window: the card returns to the owner's Technology deck
  and the owner is recorded on `Frame.ExecutionFrame` per D8.
- `MobilizeDecider` refuses moves into any area containing a recorded player's Dark Archon,
  recomputed live; `legalCommands` stops offering those destinations.

**Rules:** `EXEC-BG-030`, `MOB-BG-030`, `KEY-BG-120`.
**Exit:** a revealed Mobilize order enrolls a Maelstrom holder; playing it blocks exactly the areas
holding his Dark Archons for that order and no others; declining leaves movement unchanged; the new
frame field round-trips.

#### As implemented — BW9.14

Landed exactly to plan, with no design fork.

1. **New `Ability.BlocksOpposingMobilizeIntoOwnUnitAreas(UnitDefId requiredUnit)`**, classified at
   a new `HookPoint.ORDER_REVEAL_REACTION` — the same "classified for exhaustiveness, queried
   directly" shape `IncreasesAttackerUnitLimitBonus`'s `MODIFIES_ATTACKER_UNIT_LIMIT` already uses,
   since this grant fires outside any battle entirely, at Mobilize-order-reveal time.
   `requiredUnit` is data (Dark Archon) rather than a hardcoded reference, matching
   `RecallsOneUnit.destinationRequiresUnit`'s own precedent.
2. **`ExecutionDecider.orderRevealReactionRoster` extended**, exactly as F9 anticipated: alongside
   Conclave Fleet's `Player.leadershipCardsInPlayArea` scan, every seated non-revealer is now also
   checked via `BattleQuery.playAreaAbilitiesFor` for this ability, still gated to
   `OrderType.MOBILIZE` reveals only.
3. **New `Command.UseMaelstromReaction(PlayerId player, CardId card)`**, the "use" counterpart to
   `Command.DeclineOrderRevealReaction` (`ExecutionDecider.decideUseMaelstromReaction`): `card` must
   be one of `player`'s own owned `Player.playAreaTechnologies` (`Rejection
   .PlayAreaTechnologyNotOwned` otherwise) carrying this ability (new `Rejection.NotAMaelstromCard`
   otherwise). Emits the existing `Event.PlayAreaTechnologyReturnedToDeck` (`KEY-BG-120`, reused
   verbatim from Scanner Sweep) followed by a new `Event.MaelstromUsed(player)`.
4. **D8's storage decision, implemented literally**: `Frame.ExecutionFrame` gains a sixth field,
   `PSet<PlayerId> maelstromBlockers` (new convenience constructors preserve every pre-BW9.14 call
   site, defaulting it empty; `withMaelstromBlockers` is the one mutator). `Event.MaelstromUsed`'s
   own `ExecutionApplier.applyMaelstromUsed` fold does double duty: drains
   `pendingOrderRevealReactions` exactly like `applyOrderRevealReactionDeclined`, and adds `player`
   to `maelstromBlockers`. Scoped to one order's resolution by construction, the same way
   `pendingOrderRevealReactions` already is — a fresh `ExecutionFrame` starts empty on every reveal.
5. **`MobilizeDecider.decideDestination` gained a trailing `PSet<PlayerId> maelstromBlockers`
   parameter**, read by its two real Mobilize callers off the enclosing `Frame.ExecutionFrame`
   (`stack.get(1)`, always present once `currentMobilizeFrame` succeeds); `DefendDecider`'s own two
   callers pass an empty set, since Decision D12's reaction window is Execution-Phase-only and
   `Frame.DefendFrame` never sits above an `Frame.ExecutionFrame`. A non-empty set checks each
   blocker's own Dark Archon presence in the destination area live (`hasFriendlyUnitOfTypeInArea`,
   reused verbatim from Recall) against a new `MobilizeDecider.maelstromBlockedUnitType(catalog)` —
   a catalog-wide scan for the ability's own `requiredUnit`, deliberately **not** read off the
   blocker's current `Player.playAreaTechnologies`, since by move-check time the card itself has
   already left play area (`KEY-BG-120`'s own cost, step 3 above). A match refuses with a new
   `Rejection.BlockedByMaelstrom(planet, areaIndex, rule)`. No `legalCommands` change was needed
   beyond the new `legalUseMaelstromReaction` enumerator (below): `Command.MoveUnit`/`TransportUnit`
   already run every candidate through `Decider.decide`, so a blocked destination simply stops
   passing.
6. **One real Technology card**: `TechCardFixtures.BROOD_WAR_PROTOSS_TECH_CARDS` gains Maelstrom (1
   copy, 1 mineral/0 gas, matching `docs/data/bw_tech_cards.ods`'s single protoss/play_area row).
   `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 53→54; `catalog.golden.json` regenerated.
   `docs/data/wire-manifest.json` regenerated for the new `Command`/`Event`/`Rejection` shapes.
   `docs/api-reference.md` updated (new BW9.14 status paragraph, the `Ability` catalog prose, the D12
   mechanism note, the `ExecutionFrame`/`Command`/`Event`/`Rejection` table rows, the
   `CATALOG_SCHEMA_VERSION` figure, and the "rest of the expansion" pointer moved from BW9.14 to
   BW9.15).
7. **`LegalCommandGenerator.legalUseMaelstromReaction`**, mirroring `legalUseConclaveFleetReaction`'s
   own shape: for a player still on the pending roster, tries every owned `CardId` whose ability is
   Maelstrom-shaped.
8. **Fixture fallout**: `BroodWarTechCardCatalogTest`'s Protoss completeness count moved 11→12, plus
   a dedicated `maelstromBlocksMobilizeIntoAreasHoldingTheOwnersDarkArchon` catalog test built
   independent of `AbilityFixtures`'s own DSL. `SetupDeciderBroodWarDeckAssemblyTest`'s Protoss
   (Tassadar/Aldaris) Brood-War technology-deck size moved 27→28. `DeciderTest` gained the
   roster-open case (an opponent's Maelstrom in play area), the use/decline/refusal cases (not
   owned, wrong ability, none pending), and an `ApplierTest` fold test proving `Event.MaelstromUsed`
   both drains the roster and records the blocker. `MobilizeDeciderTest` gained a real-card
   `mobilizeFrameStateOnWithMaelstromBlocker` fixture and three Decider-level tests: a blocked
   `MoveUnit`, an unaffected destination without the blocker's Dark Archon, and a blocked
   `TransportUnit` (proving the shared `decideDestination` gate). `GameStateSerializationTest`
   gained a round-trip test for the new `maelstromBlockers` field.
- Verified with a clean `./gradlew verify`: full suite green, rule coverage unchanged (all three
  cited rule IDs were already implemented and tested, per the plan's own scope note).

### BW9.15 — *Infest Command Center*

*Depends on: nothing (BW4's `Installation` entity already exists).*

D7's adopted interpretation, plus the `docs/rules.md` note recording it under `INST-BW-050`.

- A new `Ability` firing at end of battle (Step 9 close-out), offering its owner an optional swap.
- A command naming the target base; events destroying it and placing an `Installation`.
- Gated on: a surviving Queen the owner controls in the contested area, a target base owned by a
  `TERRAN`-race faction in that area, and the owner's Infested Command Center component count
  (`InstallationDef` count 2, via `ComponentLimitQuery`).
- `INST-BW-050`'s "no base needed on that planet to build Infested Terrans" clause is verified
  against BW4's existing implementation and tested through a real card for the first time.

**Rules:** `INST-BW-050`, `INST-BW-010`, `BTL-BG-240`, `UNIT-BG-050`.
**Exit:** the swap fires only under all four gates; a Protoss base and a dead Queen each refuse it;
a third Infested Command Center is refused on component count.

#### As implemented — BW9.15

Landed to plan for the swap ability itself, plus one real gap found and fixed while closing out.

1. **New `Ability.OffersEndOfBattleInstallationSwap(requiredUnit: UnitDefId, targetBaseRace: Race,
   installation: InstallationDefId)`**, classified at a new `HookPoint.INSTALLATION_SWAP_OFFER` —
   the same "classified for exhaustiveness, queried directly" shape `ORDER_REVEAL_REACTION` already
   uses, since the grant fires at Step 9 close-out, outside the ordinary value pipeline entirely.
   Every field is data, mirroring `BlocksOpposingMobilizeIntoOwnUnitAreas`'s own precedent (D8).
2. **`BattleOutcomeDecider.concludeBattle` split**: the old body (healing draw, `Event
   .BattleConcluded`, `Event.OrderReturned`) moved verbatim to a new private `finalizeBattle`;
   `concludeBattle` itself is now a gate-checking wrapper — `maybeOfferInstallationSwap` checks
   both battle sides (attacker then defender, `BTL-BG-220` order) for an eligible grant
   (`BattleQuery.installationSwapOfferFor`, a new query reusing `playAreaAbilitiesFor`) and, if one
   holds, appends `Event.InstallationSwapOfferAwaited(order, holder)` instead of finalizing.
   `eligibleForInstallationSwap` checks all three live gates in one pass: `requiredUnit` (Queen)
   surviving in the contested area (`BattleQuery.unitsInContestedArea`), an opposing base owned by a
   `targetBaseRace` (Terran) faction there (`ConstructionQuery.enemyBaseInArea`), and an unspent
   component slot (`ComponentLimitQuery.installationComponentLimit`/`installationsInPlay`) — since
   all four gates are checked *before* the offer ever opens, a Protoss base, a dead Queen, or an
   exhausted component count each simply skip straight to `finalizeBattle` with no pause at all,
   rather than opening the offer and refusing the accept.
3. **New fourth `PendingBattleDecision.InstallationSwapOffer(holder: BattleSide)` variant**, disjoint
   from `Retreat` for the same reason `StartOfBattleForcedDestroy` already is (never opens until any
   owed retreat has already resolved). `Frame.BattleFrame.pendingInstallationSwapOffer()` narrows it,
   mirroring `pendingRetreat()`. **`BattleDecider.autoTransition`'s own `RESOLVE_RETREATS` guard
   changed from `frame.pendingRetreat().isEmpty()` to `frame.pending().isEmpty()`** — without this,
   the auto-transition loop would re-enter `concludeBattle` on the very next iteration after the
   offer opened (since `pendingRetreat()` narrows to `Retreat` only and stays empty regardless),
   re-emitting the same `InstallationSwapOfferAwaited` event forever until `MAX_AUTO_TRANSITION_ITERATIONS`
   throws — caught while writing the first Decider test, not left as a latent bug.
4. **Two new commands**: `Command.UseInfestCommandCenterSwap(player, order, target: BaseId)` —
   `target` must be `ConstructionQuery.enemyBaseInArea`'s own recomputed candidate (else the new
   `Rejection.BaseNotAnEligibleInstallationSwapTarget`) — and `Command
   .DeclineInfestCommandCenterSwap(player, order)`. Both check the pending offer names `player`'s
   own side (else the new `Rejection.NoInstallationSwapOfferPending`, or `Rejection.NotYourTurn`),
   then call `finalizeBattle` directly (never re-entering `concludeBattle`'s own gate, since at most
   one physical copy of the granting card exists in the whole catalog — only one side can ever be
   eligible in a given battle, so there is no second offer to chain into).
5. **Three new events.** `Event.InstallationSwapOfferAwaited(order, holder)` opens the pause.
   `Event.InstallationSwapOfferResolved(order, holder)` closes it — a bare event means declined,
   mirroring `CloakWithdrawalResolved`/`RechargeChoiceResolved`'s own shape — and, since Step 9
   close-out has no later terminal event that would otherwise do it, its own `Applier` fold clears
   `Frame.BattleFrame.pending` itself, the same reasoning `Event.StartOfBattleForcedDestroyResolved`
   already documents for Step 2. An accepted offer additionally emits `Event.BaseDestroyed` (reused
   verbatim — the existing generic fold already handles it) and a new `Event.InstallationSwapUsed
   (player, installation: InstallationId, planet, areaIndex)`, deliberately **not** a reuse of
   `Event.InstallationPlaced`: that event's own fold is Setup-specific (it also clears `Frame
   .SetupFrame.pendingInstallationDecision`, a shape this battle-time swap doesn't have), so sharing
   it would force one fold to guess which frame it's running under.
6. **One real Technology card**: `TechCardFixtures.BROOD_WAR_ZERG_TECH_CARDS` gains Infest Command
   Center (1 copy, 0 mineral/2 gas, matching `docs/data/bw_tech_cards.ods`'s single zerg/play_area
   row, matching unit "any"). `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 54→55;
   `catalog.golden.json` regenerated. `docs/data/wire-manifest.json` regenerated for the new
   `Command`/`Event`/`Rejection` shapes. `LegalCommandGenerator` gained
   `legalUseInfestCommandCenterSwaps`/`legalDeclineInfestCommandCenterSwaps`, mirroring
   `legalUseRecharges`/`legalDeclineRecharges`'s own "try it through `Decider.decide`" shape for
   Decline, but computing the one live candidate directly for Use rather than guessing.
7. **Found and fixed a real gap in `INST-BW-050`'s own second clause**, discovered while writing this
   sub-milestone's own close-out note rather than left for a later "gap-fix" pass: "a Zerg player
   must have an Infested Command Center on a planet to build Infested Terran units there, but he
   does not need a base on that planet" had never actually been implemented. Infested Terran carries
   no `BuildingDef`-level unlock and no `TechRequiredUnitUnlock` at all, so `ConstructionQuery
   .unitTypeUnlocked` always returned `false` for it and `BuildDecider.decideBuildUnit` refused
   every attempt as `UnitTypeNotUnlocked` — before its own separate friendly-base requirement was
   ever reached. The plan's own D7 note assumed this already worked "against BW4's existing
   implementation"; it didn't. Fixed: `InstallationDef` gains a trailing `unlocksUnits:
   PVector<UnitDefId>` field (mirrors `BuildingDef.unlocksUnits`'s own shape exactly — a bare
   `Optional` field can't round-trip through this record's plain, proxy-less `Serializable`, the
   same reason every other catalog "may unlock nothing" field already uses an empty collection
   instead), set to Infested Terran on Infested Command Center's own entry and empty on
   Overmind/Warp Gate. A new `ConstructionQuery.hasFriendlyInstallationUnlocking(state, catalog,
   player, planet, unit)` (planet-wide — mirrors `OrderPlacementQuery.hasFriendlyBase`'s own scope,
   not area-scoped) is computed once in `decideBuildUnit` and checked as an alternative to *both*
   the ordinary unlock test and the friendly-base requirement, since both printed facts are really
   the same one fact read twice. `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped a second time,
   55→56; `catalog.golden.json` regenerated again.
8. **Tests.** `BattleDeciderTest` gained a `retreatStateWithInfestCommandCenter`/
   `installationSwapOfferState` fixture pair and eight `Decider`-level tests: the offer opening
   after a genuinely-owed retreat resolves; a Protoss base, an absent Queen, and a maxed component
   count each independently suppressing the offer; accepting (destroys the base, places the
   installation, finalizes); declining (base/installation untouched, finalizes); a wrong-target
   refusal; a no-pending refusal; a wrong-player refusal. `BattleApplierTest` gained three fold
   tests for the new events. `GameStateSerializationTest` gained a round-trip test for the new
   `InstallationSwapOffer` pending variant. `BroodWarTechCardCatalogTest` gained a transcription
   test for the card and its own completeness count moved 9→10 (Zerg).
   `SetupDeciderBroodWarDeckAssemblyTest`'s Zerg Technology deck size moved 25→26. `DeciderTest`
   gained two tests for the gap-fix: Infested Terran buildable with no base given an owned Infested
   Command Center on the planet, and refused as unlocked with neither. `RuleCoverageReportTest`
   gained `INST-BW-050` to its own implemented/tested set (the first BW9.x sub-milestone whose own
   citations weren't already covered by an earlier base-game rule).
- Verified with a clean `./gradlew verify`: full suite green, including every existing base-game
  and Brood War golden replay, byte-identical.

### BW9.16 — *Psionic Storm and Cloaking* ×2 (Kerrigan's per-faction deck entry)

*Depends on: BW9.2.*

D6. Both copies enter **Kerrigan's** Technology deck via BW9.2's per-faction hook, ordinarily
purchasable. Typed as `Gain(2, 0)` + `GrantsDetector` + `Splash(GROUND_OR_FLYING)`, matching the
Sarah Kerrigan hero unit with a specialty support icon.

The printed clause "Your Sarah Kerrigan hero gains Cloaking" is **explicitly handed to BW10**: no
hero exists yet, so there is nothing for a `GrantsCloaking` to target. Recorded as a named, tracked
gap in this plan's own close-out rather than a silent omission — the same treatment BW8 gave
`HERO-BW-070`.

**Rules:** `SET-BW-006`, `RCH-BG-060`.
**Exit:** Kerrigan's deck contains both copies and Overmind's contains neither; the card is
purchasable; the hero clause is documented as BW10's.

#### As implemented — BW9.16

Landed exactly to plan, no design fork.

1. **New `TechCardFixtures.KERRIGAN_TECH_CARDS`**, a two-copy list living outside every per-race
   list (`ZERG_TECH_CARDS`/`BROOD_WAR_ZERG_TECH_CARDS`), reached through a new `TechCardFixtures
   .perFactionTechCards(Faction)` rather than `broodWarTechCards(Race)` — the one Technology design
   in the whole Brood War library keyed narrower than a race. Both copies reuse the base game's own
   *Psionic Storm* triple verbatim: `abilities(gain(2, 0), grantsDetector(),
   splash(SplashRestriction.GROUND_OR_FLYING))`.
2. **The printed `matching_units` column ("Sarah Kerrigan") has no `UnitDefId` to build a
   `UnitIconSet` from** — the hero doesn't exist until BW10. Resolved by calling `icons()` with no
   arguments, which `UnitIconSet.of(UnitDefId...)` already turns into an empty `Specific` set
   (matches nothing) — not a new `UnitIconSet` variant, and not a placeholder unit. Confirms §1.3's
   D6 correction: the card is legal to purchase and sits inert until BW10 gives it a hero to attach
   to, which is exactly what an empty match set already means to every consumer of `matchingUnits`.
3. **`CatalogFixtures.factionDecks()`'s existing D6 hook wired for real**: `perFactionBroodWarTechCards
   (Faction)` (built empty at BW9.2) now delegates to `TechCardFixtures.perFactionTechCards`, which
   returns `KERRIGAN_TECH_CARDS` for `Faction.KERRIGAN` and `List.of()` for every other faction —
   the deck-assembly pass itself (`ComponentAvailability.BROOD_WAR_ONLY` tagging, reserved-id-block
   placement) needed no change; it already ran this hook per faction, just over an empty list.
4. **`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 56→57** and `catalog.golden.json` regenerated
   (`./gradlew catalogExport`) — new content only (two `TechnologyCard` entries), no shape change.
   No `docs/data/wire-manifest.json` regeneration needed: no new `Command`/`Event`/`Rejection`.
5. **Tests.** `BroodWarTechCardCatalogTest` gained a `cardForFaction(Faction, String, int)` helper
   (mirroring `cardFor(Race, String, int)`) plus two tests: the real catalog card carries the
   `Gain`/`GrantsDetector`/`Splash` triple, costs 0/0, matches no real unit (checked against a
   Hydralisk), and every non-Kerrigan faction's `perFactionTechCards` stays empty.
   `SetupDeciderBroodWarDeckAssemblyTest`'s `aBroodWarGameHasTheExpandedTechnologyDeckSizePerRace`
   moved Kerrigan's own Technology deck size 26→28 (Overmind's stays 26, proving the hook is
   faction-scoped, not race-scoped, end to end through the real `SPLIT_DECKS` cascade).
   `AbilityAuthoringAuditTest` needed no change: the card already carries abilities, so it was never
   a candidate for `DELIBERATELY_DEFERRED` — that set is for cards with *no* typed `Ability` at all,
   not for a card whose printed text has one clause (the hero grant) still outside `Ability` scope.
- Verified with a clean `./gradlew verify`: full suite green, including every existing base-game
  and Brood War golden replay, byte-identical; rule coverage unchanged (`SET-BW-006`/`RCH-BG-060`
  were already implemented and tested).

### BW9.17 — The `broodWarUnitOverlays` full sweep

*Depends on: BW9.3 (Archon becomes buildable there).*

F8, owner-ruled as a full sweep and given its own sub-milestone so a large mechanical diff does not
obscure card content. All 52 `units().get(...)` reads across 19 files are either routed through
`UnitDefQuery.of` or annotated with why the base entry is correct at that site.

**Rules:** `SET-BW-008`, `BLG-BG-070`…`090`, `UNIT-BG-050`.
**Exit:** an Archon built under Brood War costs 2 gas everywhere cost is read; no
`catalog.units().get(...)` read remains unexamined; base-game behavior is unchanged and its golden
replays byte-identical.

#### As implemented — BW9.17

Landed close to plan, with one correction the audit itself surfaced.

1. **The real count was higher than planned** — 68 `catalog.units().get(...)` reads across the 19
   files this plan named (not 52; the plan's own count predated several intervening milestones).
   Every one was individually classified by which `UnitDef` field it reads: `cost`/`supportValue`
   are the only two fields either of the two overlay entries (Protoss Archon, Zerg Scourge) ever
   changes — `type`/`race`/`assist`/`canTargetGround`/`canTargetFlying`/`componentCount` and every
   `UnitIconSet`/`UnitPredicate` match (which only read `id`/`type`) never differ. Reads of the
   first two are now routed through `UnitDefQuery.of(catalog, broodWar, id)`; every other read
   keeps its plain `catalog.units().get(...)` form with a one-line comment recording why it's
   correct as-is — the "annotated with why the base entry is correct" half of the plan's own exit
   bar, applied at almost every site (`type`/`race`/`assist`/matching are structurally unaffected
   for this closed two-entry overlay map, not merely unaffected today).
2. **`CombatValueRules.finalValues` cannot call `UnitDefQuery.of` directly** — `docs/architecture.md
   §9`'s dependency direction has `rules` depend only on `state`/`catalog`, never `query`, and
   `UnitDefQuery` lives in `engine.query`. Not anticipated by this plan's own text. Resolved by
   giving `finalValues` (and `ValuePipeline.compute`, its one caller) a leading `boolean broodWar`
   parameter and an inline, package-private `unitDef` helper duplicating `UnitDefQuery.of`'s own
   one-line branch — the layering rule stays intact at the cost of one duplicated line, called out
   in both methods' own Javadoc rather than silently reused across a disallowed edge. This is the
   fix for Archon's own `supportValue` (2 base → 1 Brood War), the second of the two fields the
   overlay actually changes and the one the plan's own prose under-weighted next to `cost`.
3. **Archon's ordinary `Command.BuildUnit` cost read is real but structurally unreachable for
   Archon itself** — `ConstructionQuery.unitTypeUnlocked` never returns `true` for Archon except
   via an owned `TechRequiredUnitUnlock` (its `catalog.units()` cost never has building-unlock or
   catalog-lookup access outside a tech-required build entirely under both rulesets), which forces
   `BuildDecider.decideBuildUnit`'s tech-required branch — pricing from the owning Technology
   card's own printed `TechRequiredUnitUnlock.cost()` field instead (already ruleset-correct: base
   game's "Summon Archon" prints `Cost(0,1)`, Brood War's superseding "Summon Archon and Dark
   Archon" prints `Cost(0,2)`, as plain per-card data, not derived from `broodWarUnitOverlays()` at
   all). The `BuildDecider`/`LegalCommandGenerator` fixes on that flat-cost line are still correct,
   generic infrastructure — every other (non-tech-required) unit type reaches it — but the one
   command that *does* reach it for Archon specifically, uncontested by any tech-required path, is
   `Command.BuildUnitOntoLeadershipCard` (Conclave Fleet, D11): `LeadershipDecider
   .decideBuildUnitOntoLeadershipCard` gates on `unitTypeUnlocked` (so "Summon Archon" must still be
   owned) but then pays the flat `catalog.units()` cost, not the tech card's own discounted one —
   exactly the site this milestone's fix reaches and the new test exercises.
4. **Tests.** `CombatValueRulesTest` gained `archonsSupportValueFollowsItsOwnBroodWarOverlayEntry`
   (support 2 vs. 1, same standard card and front line, `broodWar` the only input that changes).
   `LeadershipDeciderOffBoardUnitsTest` gained
   `buildingArchonOntoConclaveFleetPaysItsCostForTheGoverningRuleset`: 1 gas succeeds under the base
   game, is refused with `Rejection.IncorrectResourcePayment(new Cost(0, 2), RuleId.RES_BG_020)`
   under Brood War (the overlay's own cost object, not the base one, surfaces in the rejection
   itself), and 2 gas succeeds there. No new `Catalog`/`Command`/`Event`/`Rejection` shape and no
   `CatalogExporter.CATALOG_SCHEMA_VERSION` bump — a pure internal-signature and call-site change.
5. `docs/api-reference.md` updated: a new BW9.17 status paragraph, the stale BW8.2/§9.1 notes
   claiming `UnitDefQuery.of` was "wired into exactly one call site" corrected to describe the full
   sweep, and the "rest of the expansion" pointer moved from BW9.17 to BW9.18.
- Verified with a clean `./gradlew verify`: full suite green (1644 tests), including every existing
  base-game and Brood War golden replay, byte-identical; rule coverage unchanged (`SET-BW-008` was
  already implemented and tested via BW8.2's Scourge overlay; this milestone widens its own
  citations without adding a new rule ID).

### BW9.18 — Close-out

*Depends on: everything above.*

- **The authoring audit**, at M9.8's bar: every one of the 43 Brood War designs has typed effect
  data or a written justification in `AbilityAuthoringAuditTest.DELIBERATELY_DEFERRED`.
- **The completeness assertions**: 20-card Combat decks for all three races under Brood War; 24
  Technology designs / 34 copies; both `SET-BW-006` consistency checks from
  `docs/brood-war-plan.md §5` as assertions.
- A Brood War golden replay exercising a battle with Brood War cards on both sides.
- `docs/brood-war-plan.md` corrected per §1.3; `docs/rules.md` gains D7's `INST-BW-050` note and
  D3's Metabolic Boost note; `docs/api-reference.md` updated (`Catalog` schema bump, new
  `Command`s/`Event`s/`Rejection`s, new `Frame` fields, "Scope / status" line); `CLAUDE.md`'s
  status bullet added; `./gradlew ruleCoverage` re-read.

**Exit:** `docs/brood-war-plan.md §6`'s own BW9 exit criterion — "every printed Brood War Combat
and Technology card has typed effect data or a written justification for having none."

#### As implemented — BW9.18

Landed as an audit-and-documentation close-out, with no production code changes at all — every
sub-milestone from BW9.1 through BW9.17 had already built its own real content and its own
completeness assertion as it landed, so BW9.18's job was to prove the *aggregate* bar and correct
the plan-doc/rules-doc drift the individual sub-milestones' own corrections hadn't propagated back
to yet.

1. **The authoring audit was already satisfied**, unchanged: `AbilityAuthoringAuditTest` iterates
   every `CardDef` in `CatalogFixtures.m1Stub()`, which has carried the full Brood War card library
   since BW9.16/BW9.17 landed, and its `DELIBERATELY_DEFERRED` set already named all three Brood
   War tech-required-unit-unlock designs (*Lurker Aspect*, *Guardian And Devourer Aspect*, *Summon
   Archon and Dark Archon*) alongside their base-game counterparts. Ran clean with no edits needed.
2. **New completeness assertions, `Bw9CloseOutTest`** (`src/test/java/engine/catalog/`):
   `nineteenCombatDesignsPlusTwentyFourTechnologyDesignsAccountForAllFortyThreeBroodWarCards` sums
   `CombatCardFixtures.broodWarCombatCardSpecs` across all three races (19) and the distinct design
   names across `TechCardFixtures.broodWarTechCards`/`perFactionTechCards` across every
   race/faction (24 designs, 34 copies — reconciling `docs/brood-war-plan.md §1.3` item 1's
   correction), asserting they sum to 43. `setBw006sCombatDeckArithmeticReconcilesForEveryRace`
   restates `SET-BW-006`'s own 18 − removed + added = 20 arithmetic at the catalog-spec layer,
   complementing (not replacing) `SetupDeciderBroodWarDeckAssemblyTest
   .aBroodWarGameDealsATwentyCardCombatDrawPileForEveryRace`'s pre-existing end-to-end proof through
   real `SetupStep.SPLIT_DECKS` deck assembly, which already covered this exact fact since BW9.2.
3. **A Brood War golden replay, `EngineTest
   .aBroodWarBattleWhereARealCombatCardOnEachSideMateriallyChangesTheOutcome`**: seeded directly at
   `Frame.BattleFrame` (`GuardTokenBattleDeciderTest`'s own shape — the point is battle mechanics,
   not re-proving Planning/Mobilize navigation the base-game golden replays already cover), a
   two-skirmish battle where a real Brood War Combat card on each side is the exact margin between
   survival and destruction: Zerg Combat 6's own Splash grant (Lurker front line) produces a second
   casualty ordinary combat alone never would; Terran Combat 15's own `Gain(0, 1,
   OwnFrontLineIs(SIEGE_TANK))` is the precise 7-vs-8 margin that saves the Siege Tank from the
   Mutalisk's own attack. One correction made while building this test, worth recording since it's
   a real trap: Terran Combat 4's own icon set includes Marine (not just Firebat), so a Marine
   front line takes its *major*, not minor, values — an earlier draft of this scenario picked that
   card assuming minor values applied and hit a real, correct `awaitingCloakWithdrawal` pause (the
   Lurker's own printed Cloaking correctly triggering on a computed mutual kill neither side's
   numbers were meant to produce). Swapped to Terran Combat 19 (icon set: Goliath/Valkyrie only, so
   Marine genuinely takes minor values) to keep the scenario's own two effects isolated.
4. **Docs corrected.** `docs/brood-war-plan.md`: §2's card table (35→34 Technology copies, grand
   total 103→102) and §5's own manifest row, both per §1.3 item 1; §6's BW9 bullet's stale "a
   faction association is needed" claim corrected to record Decision D6's actual resolution (no new
   `Catalog` field — BW9.16). `docs/rules.md`: an interpretation note under `INST-BW-050` recording
   D7's "present"/"Terran base" reading, and a correction note under `GVF-BG-030`'s own "sufficient
   strength" note recording D3's *Metabolic Boost* fix (already live in code since BW9.6 — this is
   the rules-reference catch-up). `docs/api-reference.md`: a new BW9.18 status paragraph (no
   `Catalog`/`Command`/`Event`/`Rejection` shape changed, so no schema bump — the brief's own
   "`Catalog` schema bump, new `Command`s/`Event`s/`Rejection`s, new `Frame` fields" line above was
   speculative boilerplate carried from the "closing out a milestone" checklist, not a real need
   this milestone turned out to have), the "rest of the expansion" pointer moved from BW9.18 to
   BW10, and a pre-existing, unrelated drift fixed in passing (§9.4's own "`CATALOG_SCHEMA_VERSION`
   is currently 56" line was stale since BW9.16 bumped it to 57 and nothing had corrected the
   summary line since). `CLAUDE.md`'s status bullet updated to **BW1–BW9 done**.
5. Verified with a clean `./gradlew verify`: full suite green, including the two new test files and
   every pre-existing base-game and Brood War golden replay, byte-identical. Rule coverage
   unchanged — BW9 cites no new rule IDs of its own beyond what BW9.1–BW9.17 already exercised (§6
   below).

---

## 6. Rule IDs in scope

BW9 has no `-BW-` rule IDs of its own beyond completing `SET-BW-006` and giving `INST-BW-050`,
`KEY-BW-240`, `KEY-BW-260` and `KEY-BW-270` their first real printed carriers. It is a content
milestone, and most of its citations are base-game IDs the cards exercise:

`SET-BW-006`, `SET-BW-008`, `INST-BW-050`, `INST-BW-010`, `KEY-BW-240`, `KEY-BW-260`,
`KEY-BW-270`, `SET-BG-090`, `SET-BG-100`, `RCH-BG-060`, `SPO-BG-110`, `BTL-BG-030`, `BTL-BG-040`,
`BTL-BG-130`, `BTL-BG-140`, `BTL-BG-160`, `BTL-BG-200`, `BTL-BG-240`, `GVF-BG-020`, `GVF-BG-040`,
`KEY-BG-110`, `KEY-BG-120`, `KEY-BG-130`, `MOD-BG-050`, `MOB-BG-030`, `MOB-BG-090`, `UNIT-BG-010`,
`UNIT-BG-050`, `EXEC-BG-030`, `BLG-BG-070`…`090`.

---

## 7. Known gaps this milestone deliberately does not close

Named now so they are not rediscovered as surprises.

- **The Sarah Kerrigan hero clause** on *Psionic Storm and Cloaking* (BW9.16) — no hero exists
  until BW10.
- **BW10's Zeratul** is the fourth F13 card; BW9.9's timing field is built to accept whatever
  timing it turns out to need, but that timing is not chosen here.
- **`Frame.ExecutionFrame`'s Maelstrom field is per-order** and cleared with the frame; if BW11's
  Stage III cards need a longer-lived movement prohibition, that is their own design problem, not a
  retrofit of this one.
