# BW10 — Heroes & Stage II Leadership cards

> **Scope:** `docs/brood-war-plan.md` §6's BW10 — the `HERO-BW-*` family and all 12 Stage II
> Leadership cards, seven of which *are* heroes. This is the second of the three card-content
> milestones (BW9 → BW10 → BW11) and the one that finally gives `UnitQuery.isHero` something real
> to read.
>
> **Exit (unchanged from `docs/brood-war-plan.md`):** a hero survives a splash resolution that
> destroys a non-hero beside it and is refused as a Mind Control target; each of the 12 Stage II
> cards has a `Decider` test.

---

## 1. Scope recap

**Rules in scope:** `HERO-BW-010`…`070`, `LEAD-BW-080`. Every one of the seven is cited exactly
once today — in `RuleId.java` itself — so the whole family is uncovered going in.

**Also touched, without changing their meaning:** `KEY-BG-190` (splash casualty choice gains a
hero exclusion), `KEY-BW-260` (BW8's Mind Control gate goes live), `BTL-BG-030` (a second,
non-card source of start-of-battle abilities), `PLAN-BG-010`/`020`/`080` (Cerebrate's free order,
Khala Devotee's stack rotation), `REGR-BG-110`/`WIN-BG-030` (Tactical Mastery's conquest-point
overlay), `MOD-BG-020`/`030` and `SPO-BW-035` (Make Do With Little's module doubling),
`INST-BW-010`…`040` (the Cerebrate token), `RCH-BG-060` (Kerrigan's free research),
`UNIT-BG-050`/`UNIT-BW-015` (hero placement legality), `REGR-BG-190` (the end-of-Regrouping slot
Torrasque shares with the Warp Gate).

**Out of scope, deliberately:** the 12 Stage III cards and the 7 Brood War Event cards — BW11.
*Inspiring Leadership* (BW11) executes an **unused** Stage II card and is the one BW11 card that
reads back into this milestone's data; nothing here needs to anticipate it beyond leaving
unchosen Stage II cards addressable, which `Player.chosenLeadershipCards` already does by
omission.

---

## 2. What the data actually says

Transcribed from `docs/data/bw_leadership_cards.ods`, `stage == 2`. Twelve cards: two per faction,
seven with the Hero trait (`LEAD-BW-080`), five without. **Tassadar's are both heroes** (F17) —
every other faction has exactly one hero and one non-hero.

### 2.1 The five non-hero cards

| Faction | Card | Printed mechanic | Where it lands |
|---|---|---|---|
| Overmind | **Cerebrate Doggath** | Play area. Place the Cerebrate token in any friendly area. While in play: 1 free order at the start of each Planning Phase, not counting against the four. | New `InstallationDef`; a prepended entry in the Planning schedule |
| Kerrigan | **Hasten The End** | Draw the top 4 cards from the Event deck. | Four `Event.EventCardDrawn`, resolved at reveal |
| Raynor | **Make Do With Little** | Play area. Each Build order → 1 free worker or transport. R&D and Supply modules each count as 2. | `BuildFrame` flag + a derived module-count query |
| Mengsk | **Tactical Mastery** | Play area. Place 2 special conquest-point tokens in any 2 areas with no printed conquest points; such an area provides 1 conquest point. | New token entity + a conquest-point overlay |
| Aldaris | **Khala Devotee** | Play area. At the end of each Planning Phase, may move one order stack's bottom token to its top. | New end-of-Planning pending decision |

### 2.2 The seven heroes, clause by clause

Every hero card opens with the same sentence — *"Hero: Place a \<unit\> with a hero token
underneath it in any friendly area"* — which is `HERO-BW-020` verbatim and is therefore **shared
machinery, authored once** (BW10.1). What differs is the trailing clauses. Decomposed by *timing*,
because timing is what decides where each clause lives in the engine:

| Hero | Figure | On gain | Start of battle (`BTL-BG-030` Step 2) | Front-line, per skirmish | Other timing |
|---|---|---|---|---|---|
| **Torrasque** (Overmind) | Ultralisk | — | — | — | End of each Regrouping Phase: respawn if not in play |
| **Sarah Kerrigan** (Kerrigan) | Infested Terran | may research both *Psionic Storm and Cloaking* copies free | — | — | Uses **major** values of all Combat cards; does **not** have Sacrifice |
| **Jim Raynor** (Raynor) | Vulture | — | present → +1 attack in **each** skirmish | +2 health | — |
| **The Norad II** (Mengsk) | Battlecruiser | search Combat deck for 1 card → hand, reshuffle | — | +1 health | — |
| **Fenix** (Aldaris) | Dragoon (or onto *Conclave Fleet*) | — | — | +2 health | May use High Templar **and** Dragoon Combat cards |
| **Zeratul** (Tassadar) | Dark Templar | — | present → opponent must destroy one of his ground units | +1 attack, +1 health | — |
| **Gantrithor** (Tassadar) | Carrier | — | — | +1 health | On destruction: may destroy 1 enemy unit/base/installation on the same planet |

Read the table column-wise and the milestone's shape falls out: **one** shared gain procedure,
**five** ordinary front-line `Ability.Gain`s, **two** Step-2 abilities, and **four** genuinely new
timings (respawn, on-destruction, printed-trait suppression, on-gain grants).

### 2.3 Corrections to earlier docs

1. **`AbilityTiming.END_OF_DESTROY_UNITS`'s javadoc is stale.** It reads *"BW8.6's own original
   classification — `BTL-BG-210`, kept for BW10's Zeratul."* Zeratul prints *"At the start of a
   battle:"*, so he is `START_OF_BATTLE`, exactly like Leg Enhancements. The enum constant stays
   (it costs nothing and the classification is coherent), but the javadoc's claim about its
   consumer is wrong and gets corrected in BW10.4. **No BW10 card uses it**, which makes it the
   milestone's one genuinely unconsumed piece of vocabulary — flagged in §7 rather than removed.
2. **`docs/brood-war-plan.md` §6 BW10 lists Fenix's clause as "overridden Combat-card icon-match
   set."** The data is narrower and additive: Fenix *is* a Dragoon, so Dragoon cards already match
   by type; the card only *adds* High Templar. Modelled as an extension, not a replacement (D4).
3. **`docs/brood-war-plan.md` §6 BW10 describes Tactical Mastery as "a runtime overlay on
   `AreaDef.conquestPoints`."** Correct, and the overlay's read set is wider than that phrasing
   suggests — it must also be seen by special-victory objectives phrased as "areas that provide
   conquest points" (D8).

---

## 3. Decisions settled with the repo owner

### D1 — A hero is a field on `Unit`, and its placement is chosen *after* the reveal

`Unit` grows `Optional<LeadershipCardId> heroFrom`, mirroring D5's `mindControlledBy`
field-for-field (same `SerialProxy` treatment, same "legacy constructors default it to empty"
compatibility trick, same `withHeroFrom` accessor for the relocate-an-existing-unit sites). This
is `HERO-BW-020`'s "the token stays under the unit and moves with it" expressed structurally: a
unit's location changes, its hero-ness rides along for free, and no separate entity has to be kept
in sync. Naming the *granting card* rather than a bare boolean is what makes `UnitIconSet.Hero`
(D4) and per-hero ability lookup possible with no second map.

Placement is **not** carried in `Command.ChooseLeadershipCard.resolution` (the Emperor Arcturus I
/ Storage Facilities precedent). Instead the reveal opens a `pendingHeroPlacements` roster on
`Frame.RegroupingFrame`, drained by a dedicated `Command.PlaceHero`. Three reasons:

- `HERO-BW-040`/`050` must read **post-reveal** state, and `LEAD-BW-040` resolves cards clockwise,
  so an earlier player's resolution can legitimately change a later player's legal area set.
- Kerrigan's free research and The Norad II's deck search are *separate* choices that happen at
  gain time; a roster gives all three a home without a three-field resolution record.
- It matches how BW4 already handled the structurally identical Overmind/Warp Gate installation
  placement — a decision opened by the card's resolution, not carried into it.

Stage II is only ever reached through `REGR-BW-107`, never at Setup (`SET-BW-075` is Stage I
only), so the roster lives on `RegroupingFrame` alone. No `SetupFrame` variant is needed.

### D2 — An unplaceable hero is spent, not refused

`HERO-BW-040` is judged at **resolution** time against live state. No legal area → no roster
entry, no hero, and the card is still that player's Stage II choice (`LEAD-BW-050` keeps a
Hero-trait card in the play area regardless). Refusing the *commit* was rejected: it would judge
against pre-reveal state, and it would leave a Tassadar player — whose only two Stage II cards are
both heroes — with no legal choice at all.

An explicit `Event.HeroPlacementImpossible(player, card)` is emitted so a client can render "no
hero gained" without recomputing the legality itself (`docs/architecture.md §3.1`'s event-
expressiveness bar).

### D3 — `HERO-BW-070`'s destroy-immunity is uniform, whatever the source

The printed text says "all **Technology-card** abilities that destroy units," but Zeratul's own
hero ability uses the *same* `Ability.ForcesOpponentToDestroyMatchingUnit` variant as Leg
Enhancements, Charon Boosters and Feedback. **Owner ruling: a hero is never a legal target of a
forced-destroy ability, regardless of whether its source is a Technology card, a Leadership card,
or a hero.** One uniform filter in the candidate-set query; no provenance field on the ability
record, no per-call-site source tracking.

This extends to `Ability.SpawnBroodling`, the other named carrier in `HERO-BW-070`. It does **not**
extend to ordinary combat destruction, to `KEY-BW-280` Sacrifice, or to area-wipe effects — heroes
die in battle like anything else (which is precisely what makes Gantrithor's and Torrasque's
clauses meaningful). Splash is covered separately and explicitly by `HERO-BW-060`.

> **Amended in BW11 (owner ruling, 2026-10-03):** heroes cannot die to Ultimate Sacrifice's area
> wipe either. See `docs/plans/bw11-protoss-stage-three-leadership-plan.md` and the designer ruling
> in `docs/reference/Ambiguous_rules_HQ_revised.pdf` ("Killing a Hero with Abilities").

Consistent with BW8's own "Mind Control reads as full control, uniformly, with no per-rule
carve-out" ruling: this project resolves hero/control edge cases with one rule, not a table of
exceptions.

### D4 — `UnitIconSet.matches` takes the `Unit`; Kerrigan's clause is standard-cards-only

Today `matchingUnits().matches(catalog.units().get(frontLine.type()))` sees only the unit **type**,
which cannot distinguish a hero Dragoon from an ordinary one. `UnitIconSet.matches` is swept to
accept the `Unit` instance alongside its `UnitDef`, which unlocks a `UnitIconSet.Hero(
LeadershipCardId)` variant. Three separate printed texts pay for that sweep immediately:

- ***Psionic Storm and Cloaking***'s `matchingUnits`, parked at `icons()` (empty) by BW9.16
  precisely because "the Sarah Kerrigan hero" had no expressible form. It becomes
  `UnitIconSet.Hero(SARAH_KERRIGAN)`, and its trailing "Your Sarah Kerrigan hero gains Cloaking"
  clause becomes `Ability.GrantsCloaking(UnitIconSet.Hero(SARAH_KERRIGAN))` — BW9's own named
  hand-off, closed here.
- **Zeratul**'s "if Zeratul is present" gate becomes `requiredOwnUnitPresent =
  UnitIconSet.Hero(ZERATUL)` on the *existing* `ForcesOpponentToDestroyMatchingUnit` record. No
  new ability variant at all.
- **Every hero's front-line gain** becomes `Ability.Gain(a, h, [GainCondition.OwnFrontLineIs(
  UnitIconSet.Hero(<card>))])` — reusing `GainCondition.OwnFrontLineIs`, which already takes a
  `UnitIconSet` (BW9.5 widened it). This also self-solves the pooling problem: `innateAbilitiesFor`
  pools a *supporting* unit's abilities into the front line's pool, and a supporting Gantrithor's
  `OwnFrontLineIs(Hero(GANTRITHOR))` correctly evaluates false.

**Kerrigan's "uses the major values of all Combat cards" applies to standard cards only** —
reinforcement cards print no major/minor values, so the clause cannot apply to them. Her
eligibility for the reinforcement *Psionic Storm and Cloaking* comes from `UnitIconSet.Hero`
matching, not from this clause. **Fenix's clause applies to both** standard and reinforcement
matching, since "is able to use ... combat cards" is about matching, not about values.

### D5 — Hero start-of-battle clauses consume `BTL-BG-030`'s one-ability slot

Directly governed by `docs/plans/bw9-combat-technology-cards-plan.md` **D1**, which already ruled
that all three "At the start of a battle" Technology cards consume the slot — *including the two
that are mandatory in tone* ("your opponent **must** destroy…"). Raynor and Zeratul print exactly
that trigger phrase, and each card internally distinguishes it from a separate "when this hero is
a front-line unit" clause. The card is telling us which clause is a Step-2 ability.

Consequences, all of them simplifications:

- **`Frame.BattleFrame.battleWideBonus` needs no shape change.** Raynor installs the single
  `PMap<BattleSide, Ability.GrantsBattleWideBonus>` entry through the existing
  `Event.BattleWideBonusGranted` path.
- **Raynor and a discarded guard token are mutually exclusive because of `BTL-BG-030` itself**, not
  an invented restriction. F9's structural enforcement of `DEF-BW-060`'s "may not be combined with
  any other health-bonus ability" stays honest and untouched.
- Invoking the ability is **optional** (the player chooses which of his available Step-2 abilities
  to spend); its *effect*, once invoked, is mandatory — Zeratul's opponent must destroy.

> **Correction** (see `docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md`): the
> "Raynor and a discarded guard token are mutually exclusive" bullet above was wrong — a guard
> token was never actually supposed to be one of `BTL-BG-030`'s shared-slot abilities in the first
> place (that was BW6's own gap, not this milestone's), so the two are genuinely compatible and now
> combine additively. This milestone's own conclusion about the *heroes* — that Raynor's and
> Zeratul's clauses do consume `BTL-BG-030`'s slot — was correct and is unchanged.

> **Second correction** (see `docs/plans/gap-fix-raynor-automatic-bonus-plan.md`): the previous
> correction's own closing claim — that Raynor's clause consuming `BTL-BG-030`'s slot "was correct
> and is unchanged" — was itself wrong, reported by the user directly against the shipped code.
> This section's opening premise ("Raynor and Zeratul print exactly that trigger phrase") doesn't
> hold up against the real printed text in `LeadershipCardFixtures.java`: Zeratul's clause reads "At
> the start of a battle: If Zeratul is present, your opponent must destroy…", but Raynor's reads
> "When it is present at the start of a battle, receive +1 attack…" — no "At the start of a
> battle:" imperative, no "may," no optionality. Only Zeratul's clause is actually one of
> `BTL-BG-030`'s Step-2 abilities. Raynor's own bonus is now granted automatically at battle-init
> time, with no command, no cost, and no slot consumed — `Command.UseHeroStartOfBattleAbility` no
> longer recognizes his clause at all (refuses with `NotAHeroStartOfBattleAbility`). Zeratul is
> unaffected; everything else in this D5 section about him stands.

`Command.UseStartOfBattleAbility` names a `CardId` and a hero is not a card, so BW10 adds a
sibling command naming a `UnitId`. BW6 set a shape precedent with `Command.UseGuardToken` — a
non-card Step-2 action naming a `GuardTokenId` — though, per the correction above, `UseGuardToken`
no longer shares `awaitedTurn`/`closeStartOfBattleTurn` the way `UseHeroStartOfBattleAbility` still
does.

### D6 — Torrasque's respawn is a full `HERO-BW-020` gain with a narrower area set

A respawn needs an unbuilt Ultralisk figure; `HERO-BW-050`'s destroy-a-friendly-Ultralisk fallback
is available again; `UNIT-BG-050` component limits and `UNIT-BW-015` ground/flying restrictions
apply. The *only* difference from the original placement is the legal-area set: an area containing
one of the owner's bases or Overmind installations, rather than any friendly area. It rides the
same end-of-Regrouping roster slot the Warp Gate relocation already occupies (opened after Step 9,
gating Step 10).

### D7 — Cerebrate's free order is prepended, before `PLAN-BG-020`'s cycle

"At the start of each Planning Phase" is read as a **position**, not merely a frequency: one extra
entry for the Cerebrate owner at the head of `Frame.PlanningFrame.pending`, ahead of the ordinary
first-player-clockwise cycle. It obeys every ordinary placement rule — `PLAN-BG-040`'s friendly
presence, `SPO-BW-025`'s special-order rules, `PLAN-BG-050`/`080` stacking, and `PLAN-BW-055`'s
Defend exception — and simply isn't counted against `PLAN-BG-010`'s four.

### D8 — Tactical Mastery's tokens go anywhere and count everywhere

"Any 2 areas not already containing conquest points" is literal: the only restriction is
`AreaDef.conquestPoints == 0`, and the owner may place them on areas he does not control. Once
placed the tokens are **owner-neutral** — whoever controls the area gains the point.

The derived overlay is read by `REGR-BG-110`'s Step-5 tally, `WIN-BG-030`'s "most areas
controlled" tiebreaker, **and** special-victory objectives phrased as "areas that provide conquest
points" (Kerrigan's *A New Power Rising*). Placement is permanent; no printed text removes them.

### D9 — Make Do With Little doubles rule-effect readings only

A derived `effectiveModuleCount(state, catalog, player, type)` doubles R&D and Supply at the sites
where a module's *ability* is read — `ConstructionQuery.unitBuildLimit` (`MOD-BG-020`) and
`SpecialOrderQuery`'s special-order allowance (`MOD-BG-030` / `SPO-BW-035`).
`ComponentLimitQuery` keeps reading the raw stored count: that governs how many physical module
tokens exist, which no card changes. `Player.moduleCounts` itself is never rewritten — storing the
doubled value would break the "this field means modules built" invariant every other rule assumes.

### D10 — Khala Devotee may rotate *any* order stack

"An order stack" is unqualified, and order stacks are shared across players anyway (`PLAN-BG-050`
stacks every player's orders on one planet together), so "your own stack" isn't a well-defined
notion. A single-order stack is a legal but no-op choice; declining is always available.

### D11 — The Norad II's search reveals the searching player's own draw pile, to him alone

`PlayerView` blanks every player's `combatCardDrawPile` down to a size. While a Norad II search is
pending, the projector unredacts **that one player's own** pile for **that one player's** view, and
re-redacts once the search resolves. Opponents continue to see a size only. This mirrors the
physical game (you fan your own deck), keeps the legality check in `decide` reading real state, and
avoids leaking the same information implicitly through `legalCommands` enumeration.

### D12 — Gantrithor triggers on *any* destruction, and retaliates planet-wide

Combat resolution, a forced-destroy ability, a Regrouping base-loss cascade, an Event card — all
of them fire the trigger. The retaliation may name any enemy unit, base, or installation anywhere
on that planet, not merely in the contested area, exactly as printed. Because destruction happens
in and out of battle, the pending decision is a **frame pushed on the flow stack** rather than a
`PendingBattleDecision` facet (§5, BW10.5).

---

## 4. Findings from the current tree

**F1 — `UnitQuery.isHero(Unit)` already exists and already has a live consumer.** BW8.4 wrote it
returning `false` unconditionally, with the Mind Control eligibility gate calling it and citing
`RuleId.HERO_BW_070`. BW10 changes *what it reads*, not where it is called from — exactly as BW8
promised. Its javadoc's "until BW10 gives `Unit` a hero marker to read" clause is deleted here.

**F2 — `LeadershipCardOfferingQuery.isResolvable` and `LeadershipDecider.resolveEffect` are a
matched pair with a `default -> false` / `default -> throw` guard.** Every sub-milestone that
authors a card extends *both*, in lockstep, one case at a time. This is the milestone's
completeness ratchet: an unauthored Stage II card is structurally unchoosable, and an authored one
that forgot its resolution branch throws rather than silently no-oping. Twelve cards → twelve
paired extensions.

**F3 — `innateAbilitiesFor` is the designed hook for per-instance ability overrides.** BW8.2's
`Ability.Sacrifice` javadoc says so explicitly: Sacrifice was made an `Innate` rather than a card
grant *so that* `HERO-BW-070`'s future per-instance override (Kerrigan's Infested Terran lacking
it) would have this pooling seam to hook into. Kerrigan's suppression is a filter applied at
exactly that site — the seam was built for her.

**F4 — `GainCondition.OwnFrontLineIs` already takes a `UnitIconSet`.** BW9.5 widened it from a
single `UnitDefId` for *Heal*. Combined with D4's `UnitIconSet.Hero`, all five heroes' front-line
gains need **zero** new `GainCondition` variants and **zero** new `Ability` variants.

**F5 — the end-of-Regrouping roster slot already exists and already has two occupants.**
`RegroupingDecider` opens `pendingUndepleteChoices` (Riches Of Aiur) and
`pendingWarpGateRelocationChoices` (Warp Gate) after Step 9, and gates Step 10 on both draining.
Torrasque's respawn is a third occupant of the same slot, following the same open-roster /
gate-Step-10 shape verbatim.

**F6 — `Event.EventCardDrawn(player, card)` is context-free.** `ExecutionDecider` already emits it
from two distinct call sites with no order or forfeiture context attached — precisely the
granularity CLAUDE.md's event-granularity convention argued for. *Hasten The End* is a third
caller, emitting four of them, needing no new event.

**F7 — `GuardToken` is the template for Tactical Mastery's tokens.** A thin
`(Id, PlanetId, int areaIndex)` record in its own `GameState` map, with an owner baked into the id
— BW6 built exactly this shape for a placed, area-scoped, non-unit token. Reusing it avoids
inventing a general-purpose "area reference" type the codebase has so far done without.

**F8 — no Cerebrate `InstallationDef` exists yet.** `CatalogFixtures` defines
`INFESTED_COMMAND_CENTER`, `OVERMIND_TOKEN` and `WARP_GATE_TOKEN`. `INST-BW-040` names four
installations; the Cerebrate is the missing one, deferred by BW4 because its granting card is
Stage II. It is one-per-card by construction, `unlocksUnits` empty.

**F9 — `Frame.PlanningFrame.pending` is a flat schedule, not a per-player counter.** The whole
round's placement order is computed once in `RegroupingDecider` and installed verbatim by
`RegroupingApplier.applyPlanningPhaseBegan`. Both Cerebrate's extra turn (D7) and — later —
BW11's *The Will Of The Conclave* are schedule-construction changes in `decide`, with the applier
untouched. This is the right shape for both; nothing needs restructuring.

**F10 — the four `matchingUnits()` read sites are already enumerated.** `CombatValueRules:80`
(`majorUsed`), `CombatValueRules:111`/`118` (reinforcement eligibility), `ValuePipeline:98`, and
`SkirmishResolutionDecider:875`/`1000`. BW9.8 already performed one `matches` sweep (for
`UnitIconSet.OfType`), so the site list is known-good and recent; D4's sweep re-walks the same set
with a wider parameter.

---

## 5. Sub-milestones

Split by **mechanism**, not by card, so each commit lands one testable capability. Sub-milestones
BW10.1–BW10.3 are infrastructure with no playable card of their own; every later one closes at
least one printed card.

### BW10.1 — The hero marker and the `HERO-BW-020`/`040`/`050` gain procedure *(infrastructure)*

- `Unit.heroFrom: Optional<LeadershipCardId>` + `withHeroFrom` + `SerialProxy` update; legacy
  constructors keep defaulting the new field, per D5's own compatibility pattern.
- `UnitQuery.isHero` reads it for real; stale javadoc deleted.
- `LeadershipCardEffect.GrantsHero(UnitDefId figure, PVector<Ability> abilities, …)` — the shared
  shape all seven heroes instantiate. Bespoke gain-time and out-of-combat facts ride as further
  fields (free technologies, combat-deck search, respawn rule, extra placement destination),
  keeping combat-time facts in `abilities` where `innateAbilitiesFor` can pool them.
- `Frame.RegroupingFrame.pendingHeroPlacements` + `Event.HeroPlacementPending` /
  `Command.PlaceHero(player, card, planet, areaIndex, Optional<UnitId> destroyedForFigure)` /
  `Event.HeroPlaced` / `Event.HeroPlacementImpossible` (D2).
- Placement legality: friendly area, `UNIT-BW-015` ground/flying, `UNIT-BG-010` area unit limit,
  `UNIT-BG-050` component limit, and `HERO-BW-050`'s destroy-a-friendly-of-that-type fallback when
  no unbuilt figure remains.
- `LeadershipCardOfferingQuery` / `LeadershipDecider.resolveEffect` paired extension (F2).
- Serialization round-trip for `Unit`'s new shape; `Applier` fold tests for both new events.

**Rules:** `HERO-BW-010`/`020`/`040`/`050`, `LEAD-BW-080`.

### BW10.2 — `HERO-BW-060`/`070`: the immunity sweep

- `BattleQuery.splashCasualtyCandidates` excludes heroes; when the pool empties as a result, the
  splash is **ignored** rather than falling through to a hero (`HERO-BW-060`'s own second clause) —
  reusing the existing empty-pool auto-skip.
- BW8's Mind Control gate goes live with no code change at its call site; a test proves a hero is
  refused and an ordinary unit is not.
- `UnitPredicateQuery`'s candidate sets exclude heroes for every
  `ForcesOpponentToDestroyMatchingUnit`, whatever the source (D3), and for `SpawnBroodling`.

**Rules:** `HERO-BW-060`, `HERO-BW-070`, `KEY-BG-190`, `KEY-BW-260`.

**This sub-milestone alone satisfies the `docs/brood-war-plan.md` exit criterion's first half.**

#### As implemented (BW10.1 + BW10.2)

Landed together in one pass. Matched the plan above closely; the deviations and one real gap-fix:

- **`GrantsHero`'s "…" stayed unfilled.** Shipped as `GrantsHero(UnitDefId figure, PVector<Ability>
  abilities)` — two fields, not the wider shape §5's bullet gestured at. The bespoke gain-time
  fields (free technologies, combat-deck search, respawn rule, extra placement destination) are
  deliberately deferred to the sub-milestone that actually needs each one (BW10.4/BW10.6/BW10.7/
  BW10.8) rather than added speculatively now — CLAUDE.md's "split only on evidence" convention,
  and exactly the incremental-field-addition shape `RegroupingFrame`'s own `pendingWarpGateRelocationChoices`
  already set precedent for. All seven hero cards' `abilities` are empty until BW10.4/BW10.6 land.
- **`pendingHeroPlacements` is `PSet<PlayerId>`, not a `(player, card)` pair roster.** The granting
  card is always derivable from `player.chosenLeadershipCards()` (`LeadershipChoiceQuery
  .heroGrantEffect`, mirroring `undepleteEffect`/`warpGateRelocationEffect`'s own precedent) since a
  player is dealt exactly one Stage II card — a roster of bare `PlayerId`s was enough, matching
  every other BW10-predecessor roster's own shape.
- **Real gap-fix found and closed in the same pass:
  `RegroupingApplier.applyRegroupingStepAdvanced` was silently discarding every `Frame
  .RegroupingFrame` pending-choice roster on *every* step transition** (`new Frame.RegroupingFrame(
  event.step())`, the one-arg legacy constructor, defaults every trailing field to empty). This had
  never been caught because every roster authored before BW10.1 — `pendingResourceTokenChoices`,
  `pendingUndepleteChoices`, `pendingWarpGateRelocationChoices` — happens to open and drain within a
  single step (mostly at Step 9, immediately before the Step 9→10 check, with no intervening
  `RegroupingStepAdvanced` between opening and draining). A hero placement genuinely doesn't fit
  that shape: it opens at Step 5 (a card's own reveal) and may not drain until well after Steps 6–9
  have each fired their own step-advance event. Fixed by making `applyRegroupingStepAdvanced`
  preserve every pending-* field except `owesDiscard` (Step 9-only, repopulated from scratch there)
  across the step transition, instead of wiping the whole frame. Caught by
  `LeadershipDeciderHeroTest`'s own reveal-then-cascade tests before it ever reached a golden replay
  — first with a `ClassCastException` (the frame had already become a `PlanningFrame`, roster and
  all, by the time the test tried to read it back), which is what surfaced the bug.
- **Step 10 now also gates on `pendingHeroPlacements` draining**, alongside
  `pendingUndepleteChoices`/`pendingWarpGateRelocationChoices` — a necessary consequence of the
  gap-fix above, not called out as its own bullet in §5's plan text.
- Splash's own empty-pool auto-skip needed zero code change, exactly as predicted — proved directly
  at the query layer (`BattleQueryHeroTest`) rather than through the full decider cascade, since
  `BattleDeciderTest`'s own splash fixtures are heavyweight and the query is the one place D3's
  filter actually lives.
- Mind Control's gate needed zero code change too, exactly as predicted (F1) — proved via a cloned
  `BattleDeciderTest` fixture (`mindControlDoesNotTriggerWhenTheOpposingFrontLineIsAHero`).
- `UnitPredicateQuery.matches`'s new hero-exclusion check required `UnitPredicateQueryTest`'s own
  synthetic candidate `UnitId`s to become real minted units (`state.units().get(candidate)` is no
  longer safe to call on a unit that was never placed in `GameState.units`) — a fixture-honesty
  fix, not a design change; every real call site already passes a genuine live unit.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 57→58 (the seven `GrantsHero` catalog entries);
  golden files (`catalog.golden.json`, `docs/data/wire-manifest.json`) regenerated; `RuleCoverageReportTest`'s
  `IMPLEMENTED_RULES` gained `HERO-BW-010/020/040/050/060/070`, `LEAD-BW-080`.
- `docs/api-reference.md` updated: §3.10 (`PlaceHero`), §4 (`NoHeroPlacementPending`), §5.10
  (`HeroPlacementPending`/`HeroPlacementImpossible`/`HeroPlaced`), §8.2 (`RegroupingFrame`'s new
  field plus the step-advance-preservation fix), §8.3 (`Unit.heroFrom`), §9.2/§9.4 (`GrantsHero`,
  schema version), plus a new BW10.1/BW10.2 paragraph in the intro "Scope / status" blockquote.
- Deferred to later BW10 sub-milestones, unchanged from the plan: every hero's own combat
  profile/front-line gain (BW10.4), Kerrigan's suppression/major-values/free-research (BW10.6),
  Torrasque's respawn (BW10.7), The Norad II's deck search (BW10.8), and the five non-hero Stage II
  cards (BW10.9–BW10.13).

### BW10.3 — Hero-aware Combat-card matching, and BW9.16's backfill *(infrastructure)*

- `UnitIconSet.matches` sweep to take the `Unit` instance (F10's four sites), plus the new
  `UnitIconSet.Hero(LeadershipCardId)` variant.
- `Ability.ExtendsCombatCardMatching(UnitIconSet extra)` (Fenix) and
  `Ability.UsesMajorCombatCardValues()` (Kerrigan, standard cards only — D4).
- **Backfill:** *Psionic Storm and Cloaking* ×2 get `matchingUnits = UnitIconSet.Hero(
  SARAH_KERRIGAN)` and a real `Ability.GrantsCloaking(UnitIconSet.Hero(SARAH_KERRIGAN))`, closing
  BW9.16's explicitly-named hand-off.
- `CatalogExporter` schema version bump.

#### As implemented (BW10.3)

Shipped as planned, with the interface sweep landing wider than F10's own four sites — a real
consequence of `matches` being one interface method, not a per-call-site choice:

- **`UnitIconSet.matches(UnitDef unit, Unit instance)`** — every one of the ~20 production call
  sites across `catalog`/`rules`/`effect`/`query`/`reduce.decider` was touched, the same "one
  interface method, every caller updates" shape BW9.8's own `matches` sweep already set precedent
  for. Only the sites that read a `matchingUnits()` field off a Combat/Technology card (F10's own
  four — `CombatValueRules.finalValues`/`reinforcementEligible`, `ValuePipeline.activeAbilities`,
  and `SkirmishResolutionDecider`'s own two `matchingUnits()` reads for splash/cancel eligibility)
  plus `SkirmishResolutionDecider.isCloakedAndUndetected`'s `GrantsCloaking.targets()` read (a
  genuine fifth site, not named in F10 — needed because BW10.3's own backfill constructs a
  `Hero`-typed `GrantsCloaking` grant, and leaving that site non-hero-aware would have made the
  backfill type-correct but functionally inert) resolve and pass the real live `Unit`. Every other
  call site (`StripsOpposingCapability`/`StripsGroundCapabilityExcept` targets,
  `GrantsDetectorIfUnitPresent`/`ForcesOpponentCardsFaceUpIfUnitPresent`/`DestroyForCombatCards`/
  `DrawsCombatCardsIfUnitPresent` required-unit gates, `ForcesOpponentToDestroyMatchingUnit
  .requiredOwnUnitPresent`, `Ability.Splash`/`SpawnBroodling` eligible-target checks,
  `GainCondition.OwnFrontLineIs`) passes `null` for `instance`, each site commented with *why* —
  no printed card constructs a `Hero`-typed value there yet. Two of these are explicitly BW10.4's
  own job to wire for real: `BattleAbilityDecider`'s `ForcesOpponentToDestroyMatchingUnit
  .requiredOwnUnitPresent` gate (Zeratul's own ability, authored in BW10.4, reads exactly this
  site) already threads the live `Unit` through regardless, since `state`/the candidate `UnitId`
  were both already in scope there at zero extra cost — `GainCondition.OwnFrontLineIs` inside
  `ValuePipeline.conditionsHold` stays `null` and is flagged for BW10.4's five hero front-line
  `Gain`s to revisit, since wiring it there would have meant threading a `PMap<UnitId, Unit>`
  through `capabilityOverrides`/`conditionsHold` and every one of their own callers for no
  BW10.3-era consumer.
- **`CombatValueRules.finalValues`/`reinforcementEligible` and `ValuePipeline.compute`/
  `activeAbilities` each gained a leading `PMap<UnitId, Unit> units` parameter** (the caller's own
  `GameState.units()`, threaded straight through) rather than a `GameState` — keeps both classes'
  existing "pure functions over `Catalog` + primitives" shape intact, matching `docs/architecture.md
  §9`'s dependency direction (`rules`/`effect` depend on `state`/`catalog`, never wrap a whole
  `GameState`). `capabilityOverrides`/`conditionsHold` and their private helpers deliberately did
  **not** gain the parameter (see above) — `null` stayed correct for every site they touch.
- **`Ability.ExtendsCombatCardMatching(UnitIconSet extra)`/`Ability.UsesMajorCombatCardValues()`**
  shipped as plain data, classified at a new `HookPoint.MODIFIES_COMBAT_CARD_MATCHING` —
  "classified for exhaustiveness, queried directly," the same treatment `ORDER_REVEAL_REACTION`/
  `INSTALLATION_SWAP_OFFER` already established, since both abilities must be read *before* a
  side's active-ability list even exists (matching decides what becomes active — dispatching them
  through the ordinary `HookRegistry.at` active-list scan would be circular). Genuinely unconsumed
  until BW10.4 (Fenix)/BW10.6 (Kerrigan).
- **Backfill landed exactly as planned**, plus the fifth call-site wiring above so it's not just
  type-correct but actually functions once BW10.6 places a Sarah Kerrigan hero in a skirmish.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 58→59; `catalog.golden.json` regenerated.
- **Tests:** `UnitIconSetTest` gained `Hero` matching + serialization-round-trip cases;
  `AbilityTest` gained round-trip cases for both new variants; `HookRegistryTest` gained a
  classification proof for `MODIFIES_COMBAT_CARD_MATCHING`; `BroodWarTechCardCatalogTest`'s own
  *Psionic Storm and Cloaking* test rewritten from "matches no unit yet" to prove the `Hero` match
  against a real synthetic hero `Unit` and the full `abilities()` list including the new
  `GrantsCloaking`. Every other touched test file (`GainConditionTest`, `TechnologyOutcomeCatalogTest`,
  `CombatCardCatalogTest`, `BroodWarCombatCardCatalogTest`, `ValuePipelineTest`,
  `CombatValueRulesTest`) is mechanical fallout from the signature sweep — `, null` appended at
  every pre-existing `.matches(...)` call, a `PMap<UnitId, Unit>` (usually `NO_UNITS`, an empty
  map) threaded to every touched `finalValues`/`reinforcementEligible`/`compute`/`activeAbilities`
  call — no behavioral change to what any of those tests already proved.
- `docs/api-reference.md` updated: a new BW10.3 paragraph in the intro "Scope / status" blockquote,
  §9.2's `UnitIconSet`/`Ability` entries, and §9.4's schema-version history.

### BW10.4 — The five hero combat profiles

Jim Raynor, The Norad II, Fenix, Zeratul, Gantrithor's front-line gains, plus the two Step-2
abilities.

- `innateAbilitiesFor` pools a hero unit's own `GrantsHero.abilities`, self-gated by
  `GainCondition.OwnFrontLineIs(UnitIconSet.Hero(...))` (F4) — no new `Ability`/`GainCondition`
  variants for any of the five gains.
- `Command.UseHeroStartOfBattleAbility(player, order, UnitId hero)` (D5), mirroring
  `Command.UseGuardToken`'s non-card Step-2 shape; `LegalCommandGenerator` enumerates heroes as a
  second start-of-battle source alongside `Player.playAreaTechnologies`.
- Raynor → the existing `Ability.GrantsBattleWideBonus(1, 0)` and `Event.BattleWideBonusGranted`.
- Zeratul → the existing `ForcesOpponentToDestroyMatchingUnit(UnitPredicate.OfType(GROUND),
  START_OF_BATTLE, BATTLE, Optional.empty(), UnitIconSet.Hero(ZERATUL))`. Zero new vocabulary.
- `AbilityTiming.END_OF_DESTROY_UNITS`'s javadoc corrected (§2.3 item 1).
- Explicit test: Raynor's +1 attack and a guard-token discard are mutually exclusive **for
  `BTL-BG-030`'s reason**, and the guard token remains combinable with everything BW6 said it was.
  **Correction** (see `docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md`): this test
  was inverted post-hoc — Raynor and a guard token are genuinely compatible, since a guard token
  was never actually one of `BTL-BG-030`'s shared-slot abilities. The rest of this bullet's own
  claim (Raynor's clause itself consumes `BTL-BG-030`'s slot) is unchanged.
  **Second correction** (see `docs/plans/gap-fix-raynor-automatic-bonus-plan.md`): that "unchanged"
  claim was itself wrong — Raynor's clause never actually consumed `BTL-BG-030`'s slot correctly in
  the first place; his own printed text carries no optionality, unlike Zeratul's. His bonus is now
  granted automatically at battle-init, not through `Command.UseHeroStartOfBattleAbility` at all,
  and this test was replaced accordingly.

#### As implemented (BW10.4)

Shipped close to plan, with one real bug caught by the layered tests and one deliberate deviation
from D5's own event choice:

- **`Event.HeroBattleWideBonusGranted`, not a reused `Event.BattleWideBonusGranted`.** D5 said
  "Raynor installs the single `PMap<BattleSide, Ability.GrantsBattleWideBonus>` entry through the
  existing `Event.BattleWideBonusGranted` path" — true of the *fold*, false of the *event itself*:
  `BattleWideBonusGranted`'s own `EventCardId card` field has no analogue for a hero (a unit, not a
  card), exactly the reasoning `GuardTokenDiscardedForHealthBonus` already gave for its own split
  from that same event. `HeroBattleWideBonusGranted(order, side, hero: UnitId, bonus)` is the third
  sibling in that family; `BattleApplier` factors a shared `installBattleWideBonus` helper all three
  now fold through.
- **A Tassadar player can legally own both Zeratul (hero) and Leg Enhancements** (a Protoss
  Technology printing the identical `ForcesOpponentToDestroyMatchingUnit` shape) **at once** — not
  anticipated in §5's own bullet list. `BattleAbilityDecider#startOfBattleForcedDestroyAbility`'s
  "recompute, don't persist" design (D4/BW9.9) assumed exactly one such source per player; with a
  second now possible, `Event.StartOfBattleForcedDestroyChoiceAwaited` and `PendingBattleDecision
  .StartOfBattleForcedDestroy` both grew a trailing `Optional<UnitId> heroSource` so the later
  `ChooseStartOfBattleForcedDestroyTarget` recomputes from the right source — `heroAbilities` when
  present, the old `Player.playAreaTechnologies` scan otherwise. `PendingBattleDecision
  .StartOfBattleForcedDestroy` needed a `SerialProxy` for the new `Optional` field (plain `Optional`
  isn't `Serializable`) — the same treatment `SkirmishResolution`'s own `Optional<BattleSide>`
  facets already use; caught immediately by `GameStateSerializationTest`'s
  `NotSerializableException`, not discovered later.
- **Real bug caught by `SkirmishResolutionDeciderHeroTest`:** the first cut of `innateAbilitiesFor`'s
  hero-pooling filtered out abilities classified `HookPoint.START_OF_BATTLE` to avoid double-counting
  Raynor's own whole-battle bonus (once via `Frame.BattleFrame.battleWideBonus`, again if pooled as
  "always active"). `Ability.GrantsBattleWideBonus` is actually classified `HookPoint.COMPUTE_VALUES`
  (it's read additively once installed, not dispatched at Step 2), so that filter missed it entirely
  — Raynor's bonus would have applied twice in every skirmish he's present in. Fixed by filtering on
  ability *identity* (`instanceof GrantsBattleWideBonus`, or `ForcesOpponentToDestroyMatchingUnit` at
  `START_OF_BATTLE`) instead of `HookPoint`. `excludesJimRaynorsOwnStartOfBattleBattleWideGrant`
  failed against the buggy version before this fix landed.
- **`CombatValueRules.reinforcementEligible`'s Fenix extension** (`matchesOrExtended`) only ever
  needs to test `UnitIconSet.Specific`-vs-`Specific` overlap: both shipped High Templar-only
  Reinforcement cards (Hallucination, Psionic Storm) and Fenix's own `extra` field are `Specific`
  singletons in the real data, so `Collections.disjoint` on their `units()` sets is the whole
  implementation — no general `UnitIconSet` overlap API was added for a shape nothing prints.
  `CombatValueRules.finalValues`'s own `majorUsed` read needs no equivalent call: no shipped Standard
  card is printed exclusively for a unit a hero's `ExtendsCombatCardMatching` could reach.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 59→60 — no new shape, but real `Catalog` content
  (five heroes' `GrantsHero.abilities` filled in), the same "content, not just shape" bump BW9.2/9.3
  already established; `catalog.golden.json` regenerated (its own `m1Stub()` embeds the real
  Leadership card library, so the five heroes' entries changed there too).
- `RuleCoverageReportTest.IMPLEMENTED_RULES` gained `HERO-BW-030`; `docs/data/wire-manifest.json`
  regenerated for the new `Command`/`Event`/`Rejection` shapes.
- `docs/api-reference.md` updated: a new BW10.4 paragraph in the intro "Scope / status" blockquote,
  a new §3.12 (`UseHeroStartOfBattleAbility`), §4's `NotAHeroStartOfBattleAbility` row, §5.9's
  `HeroBattleWideBonusGranted` row and the updated `StartOfBattleForcedDestroyChoiceAwaited` row,
  §8.2's `PendingBattleDecision.StartOfBattleForcedDestroy` row, and §9.4's schema-version history.
- Deferred to later BW10 sub-milestones, unchanged from the plan: Gantrithor's on-destruction trigger
  (BW10.5), Kerrigan's suppression/major-values/free-research (BW10.6), Torrasque's respawn (BW10.7),
  The Norad II's deck search (BW10.8), and the five non-hero Stage II cards (BW10.9–BW10.13).

### BW10.5 — Gantrithor's on-destruction trigger *(new timing)*

The milestone's largest new seam. Per D12 the trigger fires wherever a unit dies, so:

- A shared "did this destruction remove a hero with an on-destruction ability" helper that every
  unit-destruction site calls — combat destroy, forced destroy, splash, Sacrifice, the
  `REGR-BW-025` cascade, Event cards, `BLG-BG-090`'s build-cost destruction, and
  `HERO-BW-050`'s own destroy-a-friendly fallback. Auditing that site list *is* the work.
- `Frame.HeroRetaliationFrame` pushed on the flow stack by whichever event destroyed him, popped
  by `Command.ChooseHeroRetaliationTarget` / `Command.DeclineHeroRetaliation`. A frame rather than
  a `PendingBattleDecision` facet, because destruction happens outside battles too.
- `Ability.OnDestructionDestroyEnemyOnPlanet()`.

#### As implemented (BW10.5)

Shipped the three planned pieces (`Frame.HeroRetaliationFrame`, `Ability
.OnDestructionDestroyEnemyOnPlanet`, the two new commands), but the "shared helper every
unit-destruction site calls" bullet above shipped structurally differently from how it reads —
found during implementation, not a corner cut:

- **The helper is not threaded into each site; `Decider` calls it once, twice.** Manually wiring
  the (roughly a dozen) `Event.UnitDestroyed`-authoring call sites this milestone's own text lists
  turned out to have a real ordering hazard: several of them are followed, later in the very same
  `decide` call, by more events that assume the flow stack's top frame hasn't changed underneath
  them (`BattleApplier.replaceBattleFrame`, for one — `SkirmishResolutionDecider.destroyOrCloak`'s
  own trailing `Event.SplashTriggerCredited` is exactly such a follower). Inserting `Event
  .HeroRetaliationPending` (which pushes the new frame) any earlier than the very end of a batch
  would pop that frame out from under a fold that still expects the old top frame. Instead,
  `Decider` gained one private `appendHeroRetaliationTriggers(state, catalog, events)`, called from
  exactly two places — its own cascade seams: `decide()`'s own dispatch-result handling, and
  `runAutoTransitions`'s own per-`fireAutoTransition`-iteration `step` — each time scanning the
  finished batch for `Event.UnitDestroyed` and appending any resulting `HeroRetaliationPending`/
  `HeroRetaliationImpossible` strictly after everything else in that batch. This covers every real
  site automatically, including ones this milestone's own planning text didn't enumerate (e.g.
  `BattleOutcomeDecider`'s Retreat-destination-unavailable destroy, reached only through
  `runAutoTransitions`), with no risk of the ordering bug a hand-wired version would have shipped —
  proved directly by `BattleDeciderTest.useConsumeDestroyingGantrithorTriggersHisOwnRetaliation`,
  which destroys Gantrithor via Consume (whose own trailing `Event.CombatCardsDrawn`/
  `BattleSideAwaited` are exactly this hazard) and asserts the retaliation event lands last.
  Termination: each `Event.UnitDestroyed` is scanned exactly once (a given `UnitId` is destroyed at
  most once, ever), so — unlike `resolveEliminationAgainst`'s own before/after state diff — no
  persistent "already fired" flag is needed to avoid re-triggering on a later cascade iteration.
- **Two of the plan's own named sites turn out to be permanently unreachable for Gantrithor, not
  merely unaudited.** Splash (`HERO-BW-060` already excludes heroes from
  `BattleQuery.splashCasualtyCandidates`) and every `ForcesOpponentToDestroyMatchingUnit`/
  `SpawnBroodling` candidate site — i.e. `Command.ChooseForcedDestroyTarget`, `Command
  .ChooseStartOfBattleForcedDestroyTarget`, `Command.ChooseEndOfDestroyUnitsCasualty` — inherit
  `HERO-BW-070`/Decision D3's own uniform hero-exclusion filter (`UnitPredicateQuery.matches`), so
  none of them can ever destroy a hero at all, regardless of this milestone. The generic scan
  handles this for free (it simply never finds a matching `Event.UnitDestroyed` there); no dead code
  needed writing to "handle" these.
- **`HERO-BW-050`'s own destroy-a-friendly fallback is a real, if narrow, gap.** `Event.HeroPlaced
  .destroyedForFigure` bundles that destruction into a non-`UnitDestroyed` event, so the generic scan
  doesn't see it. Left unwired deliberately: the only `LeadershipCardEffect.GrantsHero` card printing
  a Carrier figure is Gantrithor's own, so this fallback can only ever be invoked while *placing*
  Gantrithor himself — before he exists to be the fallback's own destroy target. Permanently
  unreachable given the current 7-hero roster, not merely "unlikely" — recorded here rather than
  silently dropped, per this project's own audit discipline.
- **A second, narrower edge case, also left unclosed:** `HeroRetaliationQuery.candidates` is judged
  against the batch's own pre-destruction `state` at trigger time, not re-checked at the moment
  `Event.HeroRetaliationPending` vs `Impossible` is chosen. If the *only* enemy on Gantrithor's
  planet dies in the very same batch that destroys Gantrithor (a mutual-kill skirmish, in
  principle), the trigger fires `Pending` rather than `Impossible`. This self-heals rather than
  breaking anything: `HeroRetaliationDecider` recomputes `candidates` fresh (against the real,
  fully-folded state) the moment `ChooseHeroRetaliationTarget`/`DeclineHeroRetaliation` is actually
  submitted, so the player simply finds no eligible target and declines. No test forces this exact
  interleaving; flagged here rather than engineered around, since doing so would mean threading
  "destroyed earlier in this same batch" context through the query for a case that never leaves the
  player stuck.
- `HeroRetaliationTarget` (`DestroyUnit`/`DestroyBase`/`DestroyInstallation`) lives in `engine.state`,
  not `engine.command` — unlike `CollateralDamageChoice`'s own `Command`-only three-way choice, both
  `Command.ChooseHeroRetaliationTarget` and `Event.HeroRetaliationTargetDestroyed` need it, and
  `docs/architecture.md §9` keeps `command`/`event` from depending on each other.
  `HeroRetaliationQuery.candidates` reads `UnitQuery.controllerOf` for units (Mind Control's own
  controller-not-owner reading, `KEY-BW-260`) and plain ownership for bases/installations.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 60→61 (Gantrithor's own `GrantsHero.abilities`
  gaining the new ability); `catalog.golden.json`/`docs/data/wire-manifest.json` regenerated.
- `docs/api-reference.md` updated: a new BW10.5 paragraph in the intro "Scope / status" blockquote,
  §3.13 (`ChooseHeroRetaliationTarget`/`DeclineHeroRetaliation`), §4 (`NoHeroRetaliationPending`/
  `HeroRetaliationTargetNotEligible`), §5.10 (all four new events), §8.2 (`Frame
  .HeroRetaliationFrame`), §9.2/§9.4 (`Ability.OnDestructionDestroyEnemyOnPlanet`,
  `HookPoint.HERO_ON_DESTRUCTION`, schema-version history).
- Deferred to later BW10 sub-milestones, unchanged from the plan: Kerrigan's suppression/major-
  values/free-research (BW10.6), Torrasque's respawn (BW10.7), The Norad II's deck search (BW10.8),
  and the five non-hero Stage II cards (BW10.9–BW10.13).

### BW10.6 — Sarah Kerrigan

- Suppression: `GrantsHero` carries the printed traits this hero instance **lacks**, filtered at
  `innateAbilitiesFor` (F3 — the seam BW8.2 built for exactly this). Test: an ordinary Infested
  Terran self-destructs at `BTL-BW-205`; Kerrigan's does not.
- `Ability.UsesMajorCombatCardValues()` wired into `majorUsed` (BW10.3's variant, consumed here).
- On gain: optionally research both *Psionic Storm and Cloaking* copies free, reusing
  `ResearchDecider`'s existing `RCH-BG-060` gain/routing path with no payment.

#### As implemented (BW10.6)

Shipped as planned, with the free-research offer landing as a genuinely new gain-time pending
decision rather than folded into `Command.PlaceHero`'s own resolution — the shape D1 already called
for ("Kerrigan's free research... [is a] separate choice that happens at gain time; a roster gives
all three a home"):

- **`GrantsHero` grew two trailing fields, not one shared "bespoke facts" bag**:
  `suppressedTraits: PVector<Ability>` (the printed traits this hero instance lacks) and
  `freeResearchTechName: Optional<String>` (the Technology design her own clause offers) — two
  independently-empty fields rather than a combined structure, since Torrasque/Jim Raynor/The Norad
  II/Fenix/Zeratul/Gantrithor all pass `TreePVector.empty()`/`Optional.empty()` for both and gain no
  shared meaning from bundling them. `AbilityFixtures` gained two matching one-line helpers
  (`sacrifice()`, `usesMajorCombatCardValues()`) purely so `LeadershipCardFixtures` reads the same
  as every other hero's own fixture entry.
- **Suppression is filtered at `innateAbilitiesFor`'s own printed-ability read, not `heroInnateAbilities`.**
  A new private `printedAbilitiesFor(catalog, broodWar, unitId, instance)` wraps the existing
  `UnitDefQuery.of(...).abilities()` read and removes anything found in `CombatValueRules
  .heroSuppressedTraits(catalog, instance)` (a new public method, mirroring `heroAbilities` field for
  field) — `Ability.Sacrifice`'s own no-argument shape makes set membership by `equals` exactly
  right, no identity/provenance tracking needed. Proved directly at the seam
  (`SkirmishResolutionDeciderHeroTest`, mirroring BW10.4/BW10.5's own house style) rather than
  through a full `BTL-BW-205` skirmish resolution — cheaper and just as conclusive, since the
  self-destruct branch reads `endOfDestroyUnitsAbilities`, which is `activeAbilitiesFor`, which is
  `innateAbilitiesFor` — the one seam this milestone touches.
- **`majorUsed` wiring landed exactly as planned**: `CombatValueRules.finalValues` ORs in a new
  private `usesMajorCombatCardValues(catalog, instance)` scan of `heroAbilities` alongside the
  existing icon-match read — standard-cards-only by construction, since `finalValues` is never
  called for a Reinforcement card.
- **The free-research offer is genuinely new machinery**, not a reuse of `pendingHeroPlacements`:
  `Frame.RegroupingFrame` gained a ninth `pendingFreeHeroResearch: PSet<PlayerId>` roster (the same
  "legacy constructor defaults the new field to empty" compatibility shape every earlier roster
  already established, including a fresh 8-arg legacy constructor for the shape that was canonical
  before this milestone), preserved across step transitions by `RegroupingApplier
  .applyRegroupingStepAdvanced` and gating Step 10 exactly like `pendingHeroPlacements` (same
  reasoning: the offer opens well before Step 9, at `Command.PlaceHero`'s own tail). Two new
  commands (`ResearchFreeHeroTechnology`/`DeclineFreeHeroTechnology`), one new rejection
  (`NoFreeHeroResearchPending`), three new events (`FreeHeroResearchPending`/
  `TechnologyGrantedByHeroGain`/`FreeHeroResearchDeclined`).
- **The offer opens only once the hero is actually placed, and only when a copy remains** — read
  directly off `ResearchDecider.classifyTechnologyPurchase` (package-visible, reused verbatim) at
  the end of `decidePlaceHero`, mirroring D2's own "nothing to offer, nothing opens" reasoning for
  an impossible placement. Never offered on the `Event.HeroPlacementImpossible` path, since
  `decidePlaceHero` is unreachable there — the "you may **then** research" clause reads as
  conditioned on the placement actually happening.
- **`Event.TechnologyGrantedByHeroGain` is its own event, not a reused `TechnologyPurchased`/
  `TechnologyGrantedByEventCard`** — same reasoning `HeroBattleWideBonusGranted` (BW10.4) already
  gave for its own split from `BattleWideBonusGranted`: the natural "owner" field here is a
  `LeadershipCardId`, not an `OrderId` or `EventCardId`, and unlike either sibling this grant is
  *never* anything but free, so it carries no payment fields at all rather than always-empty ones.
  `LeadershipDecider` gained a `buildFreeResearchEvent` helper mirroring `ResearchDecider
  .buildPurchaseEvent`/`EventCardDecider.buildTechnologyGrantedEvent`'s own `COMBAT_DECK`-reshuffle-
  vs-`PLAY_AREA` routing verbatim, one field narrower.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 61→62 (`GrantsHero`'s two new fields, plus real
  content on Kerrigan's own entry); `catalog.golden.json`/`docs/data/wire-manifest.json`
  regenerated.
- `docs/api-reference.md` updated: a new BW10.6 paragraph in the intro "Scope / status" blockquote,
  a new §3.14 (`ResearchFreeHeroTechnology`/`DeclineFreeHeroTechnology`), §4's
  `NoFreeHeroResearchPending` row, §5.10's three new event rows, §8.2's `RegroupingFrame` row (the
  new field plus the Step-10-gate note), §9.2's `GrantsHero` entry, and §9.4's schema-version
  history.
- Deferred to later BW10 sub-milestones, unchanged from the plan: Torrasque's respawn (BW10.7), The
  Norad II's deck search (BW10.8), and the five non-hero Stage II cards (BW10.9–BW10.13).

### BW10.7 — Torrasque's respawn

End-of-Regrouping roster alongside the Warp Gate (F5); `Command.RespawnHero`; D6's full gain
procedure with the narrower base-or-Overmind area set.

#### As implemented (BW10.7)

Shipped as planned, with two shape choices the plan text didn't spell out and one real bug caught
by the layered tests:

- **`GrantsHero` grew a fifth field, `respawnsAtEndOfRegrouping: boolean`** — not a `PVector<Ability>`
  or an `Optional`, since the clause is a bare "does this hero respawn" fact with no further data
  (unlike `freeResearchTechName`'s design name or `suppressedTraits`' ability list). `true` only on
  Torrasque's own entry; all six other hero cards pass `false`, the same "independently-empty
  trailing field" shape BW10.6 already established for `suppressedTraits`/`freeResearchTechName`.
- **A new roster, not a reuse of `pendingHeroPlacements`.** `Frame.RegroupingFrame` gained a tenth
  field, `pendingHeroRespawn: PSet<PlayerId>` (the same "legacy constructor defaults it to empty"
  compatibility shape every earlier roster established, including a fresh 9-arg legacy
  constructor for the shape canonical before this milestone), opened by
  `RegroupingDecider.resolveStepConclusions` at the same juncture as
  `pendingWarpGateRelocationChoices`/`pendingUndepleteChoices` (the instant Step 9 begins) and
  preserved across step transitions by `RegroupingApplier.applyRegroupingStepAdvanced` — the same
  fix BW10.1 already made generic for every pending-* field, so no repeat of that gap-fix was
  needed here.
- **`LeadershipChoiceQuery.pendingHeroRespawnRoster`** scans every seated player for a chosen
  Stage II card whose `GrantsHero.respawnsAtEndOfRegrouping` is `true`, that hero's own figure
  currently absent from `state.units()` (`Unit.heroFrom` names his card), and
  `hasLegalHeroRespawnArea` finding at least one legal area right now — mirroring
  `pendingWarpGateRelocationChoiceRoster`'s own "a holder with nothing eligible is never asked a
  meaningless choice" shape. No `Event.HeroRespawnImpossible` sibling was added: an ineligible
  holder is simply never added to the roster, the same silent-exclusion treatment Warp Gate's own
  roster already uses (unlike `HeroPlacementImpossible`, which exists because the *initial* gain
  is a one-time, mandatory-on-reveal effect that needs an explicit "you got nothing" event; a
  declined-or-ineligible respawn recurs every Regrouping Phase, so there's nothing terminal to
  announce).
- **`LeadershipChoiceQuery.isBaseOrOvermindInstallationArea`** — D6's narrower area predicate,
  public (not `hasLegalHeroRespawnArea`'s own private helper) since `LeadershipDecider
  .decideRespawnHero` needed it directly for `Command.RespawnHero`'s own area-legality rejection,
  the same "query owns the predicate, decider calls it twice — once for 'does an area exist',
  once for 'is *this* area legal'" shape `hasLegalHeroPlacement`/`decidePlaceHero` already use for
  `ConstructionQuery.isFriendlyArea`. Reads the player's own bases directly, plus (if he chose it)
  the Overmind's own Stage I installation card's `installation()` field via the existing
  `installationOf` helper — not a hardcoded `CatalogFixtures.OVERMIND_TOKEN` reference, keeping the
  query data-driven like every other `LeadershipChoiceQuery` method.
- **`Command.RespawnHero` carries no `card` field**, unlike `Command.PlaceHero` — derived from
  `Player.chosenLeadershipCards` the same way `Command.ResearchFreeHeroTechnology` already does
  (BW10.1's own D1 reasoning: "a player is dealt exactly one Stage II card"). `Command
  .DeclineHeroRespawn` mirrors `Command.DeclineWarpGateRelocation`'s own "a genuine placement
  always needs a real destination, so declining is its own command" reasoning.
- **`Event.HeroRespawned`, not a reused `Event.HeroPlaced`** — the fold is identical (mint the
  figure, set `heroFrom`) but the roster it drains differs (`pendingHeroRespawn`, not
  `pendingHeroPlacements`), a genuine fold-behavior difference and the same reasoning BW10.4's
  `HeroBattleWideBonusGranted` already gave for its own split from `BattleWideBonusGranted`.
  `LeadershipApplier.applyHeroRespawned` is `applyHeroPlaced` verbatim with the roster swapped.
- **`decideRespawnHero` reuses `decidePlaceHero`'s own rejection ordering and citations** (area
  index range, area-type legality, `UNIT-BW-015` ground/flying, area unit limit, then
  `HERO-BW-050`'s component-limit/destroy-fallback), citing `RuleId.HERO_BW_020`/`HERO_BW_050`
  throughout — matching `NoHeroPlacementPending`'s own choice of `HERO_BW_020` (the base gain
  rule) over `HERO_BW_030` (the "bespoke additional ability" rule `NoFreeHeroResearchPending`/
  `NoHeroRetaliationPending` use), since D6 frames the respawn as "a full HERO-BW-020 gain," not a
  separate ability.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 62→63 (the new field, plus real content — `true`
  — on Torrasque's own entry); `catalog.golden.json`/`docs/data/wire-manifest.json` regenerated.
- `docs/api-reference.md` updated: a new BW10.7 paragraph in the intro "Scope / status" blockquote,
  §3.10's `RespawnHero`/`DeclineHeroRespawn` rows, §4's `NoHeroRespawnPending`/
  `AreaLacksBaseOrOvermindInstallation` rows, §5.10's three new event rows, §8.2's `RegroupingFrame`
  row (the new field plus the Step-10-gate note), §9.2's `GrantsHero` entry, and §9.4's
  schema-version history.
- Deferred to later BW10 sub-milestones, unchanged from the plan: The Norad II's deck search
  (BW10.8), and the five non-hero Stage II cards (BW10.9–BW10.13).

### BW10.8 — The Norad II's Combat-deck search

`PendingCombatDeckSearch` on `RegroupingFrame`; `Command.SearchCombatDeck(player, card)`; reshuffle
through the in-state `Rng`; D11's `PlayerView` reveal and its `EventRedactor` treatment.

#### As implemented (BW10.8)

Shipped close to plan, with the field/roster shapes following BW10.6/BW10.7's own precedent
exactly and one real leanness deviation:

- **`GrantsHero` grew a sixth field, `searchesCombatDeckForOneCard: boolean`** — not a richer
  shape, the same "independently-empty boolean trailing field" precedent
  `respawnsAtEndOfRegrouping` (BW10.7) already set. `true` only on The Norad II's own entry; all
  six other hero cards pass `false`.
- **A new roster, not a reuse of `pendingFreeHeroResearch`.** `Frame.RegroupingFrame` gained an
  eleventh field, `pendingCombatDeckSearch: PSet<PlayerId>` (the same "legacy constructor defaults
  it to empty" compatibility shape every earlier roster established, including a fresh 10-arg
  legacy constructor for the shape canonical before this milestone), opened by
  `LeadershipDecider.decidePlaceHero`'s own tail — the same juncture `pendingFreeHeroResearch`
  opens at (BW10.6) — gated on `!player.combatCardDrawPile().isEmpty()` rather than "a copy of a
  named design remains," the search's own equivalent of D2's "nothing to offer, nothing opens."
  Every one of `RegroupingFrame`'s ten pre-existing `with*` methods was swept to thread the new
  field through instead of silently dropping it — deliberately avoiding a repeat of BW10.1's own
  gap-fix (§5, "As implemented (BW10.1+BW10.2)"), where a new roster field was added to the record
  but not to those methods' own delegating constructor calls, so it does not need rediscovering via
  a failing test this time. `RegroupingApplier.applyRegroupingStepAdvanced` and
  `RegroupingDecider.resolveStepConclusions`'s own Step 10 gate were both extended alongside
  `pendingHeroRespawn`, the same two sites BW10.6/BW10.7 each already touched.
- **`Command.SearchCombatDeck` carries no `catalog`-consuming logic**, so
  `LeadershipDecider.decideSearchCombatDeck` dropped the `Catalog` parameter entirely — leaner than
  every other hero-gain-time decider method, matching `decideDeclineHeroRespawn`'s/
  `decideDeclineFreeHeroTechnology`'s own no-`Catalog` shape rather than `decideResearchFreeHeroTechnology`'s
  (which genuinely needs it for `ResearchDecider.classifyTechnologyPurchase`). The granting card is
  derived from `Player.chosenLeadershipCards` the same way `Command.RespawnHero`/
  `ResearchFreeHeroTechnology` already do (a player is dealt exactly one Stage II card).
- **Mandatory, so no decline command** — unlike Kerrigan's "may" research offer or Torrasque's
  "may" respawn, The Norad II's own clause carries no "may" ("Then search your deck... Then
  reshuffle"), so `Command.SearchCombatDeck` is the only command naming this roster, mirroring
  Raynor's own automatic-bonus precedent (BW10.4's second correction) for "mandatory, once
  triggered" printed text.
- **`Event.CombatCardSearchedByHero` is its own event, not a reused `TechnologyGrantedByHeroGain`**
  — same reasoning `HeroRespawned`/`HeroBattleWideBonusGranted` already gave for their own splits:
  the fold differs in a way that matters ("your deck" reshuffles the draw pile alone, never merging
  in the discard pile the way a technology grant's `TechnologyDestination.COMBAT_DECK` routing
  does), and the natural identity here (a searched Combat card) has no payment/destination fields to
  share with either sibling.
- **`LegalCommandGenerator.legalSearchCombatDeck`** enumerates `Command.SearchCombatDeck(player,
  card)` over the searching player's own `combatCardDrawPile` (a new `sortedCombatCardDrawPile`
  helper, mirroring `sortedHand`'s own deterministic-order shape) — the same
  enumerate-the-real-pile pattern Step 6's `addLegalStandardCardPlacements` already uses for a
  hand, tried only for the one player actually asking (`Engine.legalCommands(state, player)` is
  always scoped to a single querying player), so no cross-player leak is possible through this path
  either.
- **Decision D11 landed exactly as planned, with the unredaction living in
  `PlayerView.withoutHiddenCards`** — a new private `hasOpenCombatDeckSearch(state, viewer)` check
  (top frame is a `RegroupingFrame` with `viewer` on its own `pendingCombatDeckSearch`) lets that
  one method thread `viewer`'s own real `combatCardDrawPile` through instead of the ordinary
  `TreePVector.empty()` blank — re-redacted automatically the instant the roster drains, since the
  check re-evaluates on every fresh `viewFor` call. `EventRedactor`'s own
  `Event.CombatCardSearchedByHero` case hides `found`/`hand` from every non-searcher the same way
  `CombatCardsDrawn` already hides its own `hand` — an ordinary Combat-card hand fact, not a public
  "announcement rule" grant like a technology purchase.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 63→64 (the new field, plus real content — `true`
  — on The Norad II's own entry); `catalog.golden.json`/`docs/data/wire-manifest.json`
  regenerated.
- **Tests:** `LeadershipDeciderNoradIITest` (mirroring `LeadershipDeciderKerriganTest`'s own house
  style) covers the reveal-time offer (opened/withheld on an empty draw pile), a successful search
  (event fields, hand/draw-pile fold, roster drain), both refusals, and a defensive proof that
  `decideSearchCombatDeck` reads only the open roster, never the granting card's own clause (unlike
  `decideResearchFreeHeroTechnology`'s explicit grant check). `PlayerViewTest` gained
  `ownDrawPileIsUnredactedWhileACombatDeckSearchIsPendingForThatViewerAlone` (D11, proved from both
  the searcher's and an opponent's own view). `GameStateSerializationTest` gained the
  `pendingCombatDeckSearch` round-trip case every earlier roster field already has.
- `docs/api-reference.md` updated: a new BW10.8 paragraph in the intro "Scope / status"
  blockquote, a new §3.15 (`SearchCombatDeck`), §4's `NoCombatDeckSearchPending`/
  `CardNotInCombatDeckDrawPile` rows, §5.10's `CombatDeckSearchPending`/`CombatCardSearchedByHero`
  rows, §6's `CombatCardSearchedByHero` redaction row, §7's `PlayerView` D11 bullet, §8.2's
  `RegroupingFrame` row (the new field plus the Step-10-gate note), §9.2's `GrantsHero` entry, and
  §9.4's schema-version history.
- Deferred to later BW10 sub-milestones, unchanged from the plan: Cerebrate Doggath (BW10.9) and
  the four remaining non-hero Stage II cards (BW10.10–BW10.13).

### BW10.9 — Cerebrate Doggath

New Cerebrate `InstallationDef` (F8); installation placement resolved at reveal (Stage II resolves
mid-game, so unlike the Overmind's Setup-time placement there is nothing to wait for); D7's
prepended schedule entry, computed in `decide` and installed verbatim by the untouched applier
(F9); "while the token is in play" derived from the `Installation` still existing.

#### As implemented (BW10.9)

Shipped as planned, plus one gap-fix caught by the milestone's own test suite (not a plan
correction — the plan's own shape was right).

- **Catalog**: `CatalogFixtures.CEREBRATE_TOKEN` (Race.ZERG, `componentCount` 1, `unlocksUnits`
  empty) — the fourth `installations()` entry, following `INFESTED_COMMAND_CENTER`/
  `OVERMIND_TOKEN`/`WARP_GATE_TOKEN`'s own precedent exactly. A new `LeadershipCardEffect`
  variant, `PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay(InstallationDefId
  installation)`, replaces Cerebrate Doggath's own previously-empty `effects` list.
- **Reveal-time placement, on a `RegroupingFrame` rather than a `SetupFrame`**: `Frame
  .RegroupingFrame` grows a twelfth field, `pendingInstallationDecision`
  (`Optional<Frame.PendingInstallationDecision>`) — the same shape `Frame.SetupFrame` already
  carries. `LeadershipDecider#resolveEffect` opens it directly (`Event
  .InstallationDecisionPending`) the instant the card resolves, rather than deferring to a later
  step the way The Overmind/Warp Gate defer to `SetupDecider.decidePlaceStartingForces` — Stage II
  resolves mid-game, so (per the plan's own framing) there's nothing to wait for. Both
  `SetupDecider.decidePlaceInstallation` and `SetupApplier`'s `applyInstallationDecisionPending`/
  `applyInstallationPlaced` widen to read/write whichever frame is actually at the stack head
  (`SetupFrame` or `RegroupingFrame`) rather than hard-casting to `SetupFrame` — `Command
  .PlaceInstallation`/`Event.InstallationDecisionPending`/`InstallationPlaced` are reused verbatim,
  unchanged in shape, exactly as F8 anticipated no new command/event would be needed.
- **Gap-fix, caught before commit by this milestone's own reveal test**: `RegroupingApplier
  .applyRegroupingStepAdvanced` constructs a fresh `RegroupingFrame` on every step advance and was
  already threading every other pending-* roster through unchanged (BW10.1's own fix for exactly
  this failure mode) — but the new field was left out of that hand-written argument list, so a
  `pendingInstallationDecision` opened at Step 5's reveal was silently dropped the moment the
  cascade advanced to Step 6. Fixed by adding it to that constructor call. `RegroupingDecider
  .resolveStepConclusions`'s own Step 10 close-out gate also picked up a `pendingInstallationDecision
  .isEmpty()` conjunct, alongside `pendingHeroPlacements`/`pendingFreeHeroResearch`/
  `pendingHeroRespawn`/`pendingCombatDeckSearch` — the same "opened well before Step 9, must still
  drain before the round can close" reasoning BW10.1 already established, extended here rather than
  narrowed for this one card.
- **The free order (D7)**: `LeadershipChoiceQuery.cerebrateFreeOrderGrantHolder` mirrors
  `overmindConquestPointGrantHolder`'s own shape exactly — the one seated player, if any, whose
  chosen card grants the effect *and* whose own installation is still on the board. `RegroupingDecider
  .resolveStep10` reads it live, after the first-player pass, and prepends the holder's id to the
  freshly-computed `RoundQuery.fullPlacementSchedule` before installing it onto `Event
  .PlanningPhaseBegan`'s own `pending` field — a pure schedule-construction change in `decide`, with
  `RegroupingApplier.applyPlanningPhaseBegan` untouched, exactly as F9 predicted.
- **Tests**: `LeadershipDeciderCerebrateDoggathTest` (offering, reveal-opens-decision, placement
  against a `RegroupingFrame`, the free-order query, and both prepend/no-prepend Step 10 outcomes,
  the latter two calling `RegroupingDecider.resolveStepConclusions` directly — a same-package
  package-private seam, mirroring how `RegroupingDeciderTest` already exercises the cascade without
  going through a full `Decider.decide` command); a new `BroodWarComponentDataTest` case for the
  Cerebrate's own one-per-card component count; a `GameStateSerializationTest` round trip for the
  new `RegroupingFrame` field, mirroring `pendingCombatDeckSearch`'s own BW10.8 precedent.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 64→65 (the new `LeadershipCardEffect` variant plus
  a fourth `installations()` entry); `catalog.golden.json` regenerated via `./gradlew catalogExport`.
  `docs/api-reference.md` updated: a new BW10.9 paragraph in the intro "Scope / status" blockquote,
  the `PlaceInstallation`/`NoInstallationDecisionPending`/`InstallationDecisionPending`/
  `InstallationPlaced`/`PendingInstallationDecision` rows widened to cover both frame types, the
  `RegroupingFrame` row's new field, the `installations` catalog row, the new
  `LeadershipCardEffect` bullet in §9.2, and §9.4's schema-version history.
- Deferred to later BW10 sub-milestones, unchanged from the plan: the four remaining non-hero
  Stage II cards (BW10.10–BW10.13).

### BW10.10 — Hasten The End

Four `Event.EventCardDrawn` at reveal (F6), capped at the remaining deck size. Explicit tests for
the two orderings this creates: the drawn cards are playable at Step 8 of the *same* Regrouping
Phase, and a draw that flips the deck's top card into a new stage correctly moves
`LeadershipChoiceQuery.currentStage` for the *next* phase without re-opening the one in progress.

#### As implemented (BW10.10)

Shipped as planned; no new command, event, rejection or frame field.

- **Catalog**: a new `LeadershipCardEffect.DrawsEventCards(int count)` variant; Hasten The End's
  own entry carries `DrawsEventCards(4)` instead of an empty `effects` list.
  `LeadershipCardOfferingQuery.isResolvable` and `LeadershipDecider#resolveEffect` gain their
  paired case (F2).
- **Resolution**: `LeadershipDecider.resolveDrawsEventCards` emits one `Event.EventCardDrawn` per
  card off the top of the reveal-time working state's deck, capped at `eventDeck().size()`
  (`SET-BG-070`: the deck is never reshuffled, so a short deck yields what it holds). Since
  `LeadershipDecider` already resolves cards against a working state folded clockwise
  (`LEAD-BW-040`), the draws see every earlier card's own resolution.
- **The two orderings**: the cards land `DrawnUnread`, so the same cascade that closes Step 5
  reveals them at Step 9 (`EventCardsRevealedToOwner`) and they are playable in this same
  Regrouping Phase. A draw into a new stage moves `currentStage` immediately, but nothing in the
  cascade re-reads it before the next Regrouping Phase's own Step 5 check, so the step in progress
  is never re-opened.
- **Tests**: `LeadershipDeciderHastenTheEndTest` covers the authored effect and offering, the
  four-card draw in deck order, the short-deck cap, Step 9 playability in the same phase, and the
  stage flip.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 65→66; `catalog.golden.json` regenerated.
  `docs/api-reference.md` updated: a BW10.10 paragraph in the "Scope / status" blockquote, the
  `EventCardDrawn` row, the `LeadershipCardEffectNotYetAvailable` row, a §9.2 bullet, and §9.4's
  schema-version history.

### BW10.11 — Make Do With Little

D9's `effectiveModuleCount` query and its two consumer sites; the free-worker-or-transport per
Build order as a `BuildFrame` flag plus a free-build command path.

#### As implemented (BW10.11)

Shipped as planned, with one extra consumer site and a citation-only gap-fix alongside.

- **Catalog**: a new marker `LeadershipCardEffect` variant,
  `GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules()`, replaces Make Do With
  Little's previously-empty `effects` list. Like The Sons Of Korhal's `GrantsStarOrderToken`, it
  resolves to no event at reveal; the grant is `Player.leadershipCardsInPlayArea` membership itself
  (`LEAD-BW-050`), read by the new `LeadershipChoiceQuery.hasMakeDoWithLittle`.
- **The free build**: two commands rather than a flag on `BuildWorkers`/`BuildTransport`, so no
  existing command shape changes — `Command.BuildFreeWorker(player, order)` and
  `Command.BuildFreeTransport(player, order, route)`. Each runs its paid sibling's own
  `UNITS`-step, friendly-base (`BLD-BG-040`), route (`BLD-BG-090`/`100`) and component-limit
  (`UNIT-BG-050`) checks, behind a shared `freeBuildPrecondition` (`Rejection.NoFreeBuildGranted`/
  `FreeBuildAlreadyUsed`, both citing `LEAD-BW-050`). Each emits a new `Event.FreeBuildClaimed(order)`
  (sets the new trailing `Frame.BuildFrame.freeBuildUsed`) followed by the ordinary
  `WorkersBuilt`/`TransportBuilt` with empty `payments`/`tokensSpent`, so clients render the free
  piece exactly like a paid one. A 9-arg legacy `BuildFrame` constructor defaults the flag to
  `false`; every `BuildApplier`/`LeadershipApplier` reconstruction threads it through, so it
  survives step advances and later purchases in the same order. Workers are never counted against
  the unit build limit, so "free worker" needs no `unitsBuilt` interaction.
- **D9's module doubling**: `ModuleQuery.effectiveModuleCount(state, catalog, player, type)` (a new
  query class) doubles `SUPPLY`/`RESEARCH_AND_DEVELOPMENT` for the card's holder. Consumers: the
  two planned sites — `ConstructionQuery.unitBuildLimit` (`MOD-BG-020`; its signature gains
  `state`/`catalog`) and `SpecialOrderQuery.poolCapacity` (`MOD-BG-030`/`SPO-BW-035`) — plus
  `PlanningDecider`'s base-game-only R&D placement gate (`SPO-BG-020`), for consistency; it can never
  fire for a real holder, since the card only exists under Brood War. `Player.moduleCounts`,
  `MOD-BG-010`'s space cap and `ComponentLimitQuery` keep the raw count.
- **`MOD-BW-110` citation gap-fix**: the umbrella rule was already enforced since BW7 (the three
  new module types are catalog entries reachable only under Brood War, and share the Brood War
  sheets' larger `moduleSpaceLimit`) but never cited. `BuildDecider.classifyModulePurchase` now
  cites `RuleId.MOD_BW_110` on a Brood War `ModuleSpaceExhausted`, `MOD-BG-010` otherwise.
- **Tests**: `LeadershipDeciderMakeDoWithLittleTest` (offering, reveal keeps it in the play area,
  free worker and free transport accepted, second claim refused, no-card refusal, ordinary
  construction rules still apply, `legalCommands` offers it only while unclaimed, the doubled
  module reads at both consumer sites, and the `MOD-BW-110` refusal); an `ApplierTest` fold for
  `FreeBuildClaimed` surviving a step advance; a `GameStateSerializationTest` round trip for the new
  `BuildFrame` field. `RuleCoverageReportTest` gains `MOD-BW-110` and `LEAD-BW-050`.
- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 67→68 (after BW10.10/BW10.13 landed first); `catalog.golden.json` and
  `docs/data/wire-manifest.json` regenerated. `docs/api-reference.md` updated: a BW10.11 paragraph
  in the intro blockquote, the two new §3.4 command rows, the two new rejections, the
  `FreeBuildClaimed` event row, the `BuildFrame` row, the `Upgrade.Module`/`ModuleSpaceExhausted`
  rows' `MOD-BW-110` note, the new §9.2 bullet, and §9.4's schema-version history.

### BW10.12 — Tactical Mastery

F7's token entity and `GameState` map; the two-area placement choice at reveal with D8's
`AreaDef.conquestPoints == 0` restriction; the conquest-point overlay query swept into
`RegroupingQuery.conquestPointsControlled`, `WIN-BG-030`'s tiebreaker, and the special-victory
objective evaluator.

#### As implemented (BW10.12)

Shipped to plan on the state side (F7's `GuardToken` template), with two corrections to the plan's
own text and one timing decision the plan left open.

- **State**: `ConquestPointTokenId(PlayerId owner, int index)` and `ConquestPointToken(id, planet,
  areaIndex)`, mirroring `GuardTokenId`/`GuardToken` exactly, in a new 17th `GameState` field,
  `conquestPointTokens`. Every `new GameState(...)` site (main and test) threads it through;
  `Applier.withConquestPointTokens` is the one writer.
- **Catalog**: `LeadershipCardEffect.PlacesConquestPointTokensAtResolution(int tokens)`, authored
  on Tactical Mastery with `tokens = 2`, paired in `LeadershipCardOfferingQuery`/`LeadershipDecider
  #resolveEffect` (F2). `CATALOG_SCHEMA_VERSION` 68→69 (rebased past BW10.10/BW10.11/BW10.13).
- **Timing — placement blocks Step 6.** `REGR-BW-107`'s Choose Leadership Cards step precedes the
  conquest-point gain, and a token "is considered to provide 1 conquest point," so a token placed
  after the tally would silently miss the phase it was gained in. `RegroupingDecider
  .resolveStepConclusions` therefore holds at `CHOOSE_LEADERSHIP_CARDS` until
  `LeadershipChoiceQuery.pendingConquestPointTokenRoster` is empty, and `Command
  .PlaceConquestPointToken` is legal only in that window. This differs from heroes and the Cerebrate
  token, which drain any time before Step 10; neither can change area control (both go into a
  friendly area), so neither needed the hold.
- **No frame roster — the debt is derived.** Rather than a 13th `RegroupingFrame` field,
  `LeadershipChoiceQuery.conquestPointTokensOwed` reads the debt live: the card's printed count,
  less the tokens its holder already placed, capped by how many areas could still take one (D2's
  "spent, not refused" reading for an unplaceable token). The tokens are permanent, so once both are
  down the debt reads zero for the rest of the game with nothing to drain. The reveal still emits
  `Event.ConquestPointTokenPlacementPending(player, card, tokens)` for client expressiveness; its
  fold is a no-op, the same shape `HeroPlacementImpossible` already uses.
- **One command per token**, `Command.PlaceConquestPointToken(player, planet, areaIndex)`, rather
  than one command naming both areas: it keeps `legalCommands` linear in the number of areas.
  Eligibility (`isEligibleConquestPointTokenArea`): a placed planet, an in-range area, and
  `RegroupingQuery.conquestPointValue == 0`, so the printed-zero rule and "not already holding a
  token" are one check. Rejections: `NoConquestPointTokenPlacementPending` (cites `LEAD-BW-050`,
  newly cited and tested by this card) and `IllegalConquestPointTokenArea` (`REGR-BG-110`).
- **The overlay**: `RegroupingQuery.conquestPointValue(state, def, planet, areaIndex)` = printed
  value + tokens in the area. Read by `conquestPointsControlled` (Step 6) and `WinQuery`'s
  `CONQUEST_POINT` Special Victory filter (D8's "areas that provide conquest points").
- **Correction to D8/§5's read set: `WIN-BG-030`'s tiebreaker is unaffected.** "Most areas
  controlled" counts areas, not points, and the tiebreak's leading conquest-point comparison reads
  `Player.conquestPoints`, already accumulated through Step 6. No change was needed there.
- **Correction to the plan's note that BW11's *Inspiring Leadership* needs nothing here**: it can
  execute Tactical Mastery without it being the chosen card. `conquestPointTokensOwed` finds the
  effect through `Player.chosenLeadershipCards`, so BW11 will need to widen that lookup.
- **`LeadershipDeciderTest.refusedWhenCardIsDeferredToALaterMilestone`** used Tactical Mastery as
  its still-unauthored example; it now picks whichever Stage II/III card is still unoffered at run
  time (and is skipped once none is), since the rest are being authored in parallel.
- **Tests**: `LeadershipDeciderTacticalMasteryTest` (offering; the reveal's debt event and Step 5
  hold; both placements, the second releasing the cascade with the token counted in Step 6's gain;
  refusals for a printed-value area, an existing token, an out-of-range area, a planet still in
  hand, a player owing nothing, and the wrong step; the cap; `legalCommands`; the overlay through
  both readers). `GameStateSerializationTest.conquestPointTokenRoundTripsThroughSerialization`.
- `docs/api-reference.md`: BW10.12 status paragraph, §3.16, §4's two rejections, §5.10's two
  events, §8.1/§8.3/§8.6's new field, entity and id, §9.2's effect, §9.4's version history.
  `docs/data/wire-manifest.json` regenerated (one command, two events, two rejections), so
  ui-console's own manifest check will need the same update.

### BW10.13 — Khala Devotee

End-of-Planning-Phase pending decision, draining before any order is revealed;
`Command.RotateOrderStack(player, planet)` over any stack (D10); `Event.OrderStackRotated`.

#### As implemented (BW10.13)

- **`LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd`**, a marker effect: no resolution
  at reveal. The holder is read off `Player.leadershipCardsInPlayArea` (`LEAD-BW-050`, the Sons Of
  Korhal precedent for an ongoing play-area capability) by
  `LeadershipChoiceQuery.orderStackRotationRoster`.
- **Sequenced after Unexpected Action, not alongside it.** Both are "end of the Planning Phase"
  windows; the rotation runs last so it sees the round's final stacks (including any Unexpected
  Action bonus order). `PlanningDecider.orderStackRotationOrExecution` is the one shared tail, used by
  `planningTurnTail` (no Unexpected Action holders) and `EventCardDecider.closePlanningPhaseIfReady`
  (the Unexpected Action roster just drained). It opens
  `Event.OrderStackRotationChoicesOpened` onto a new `Frame.PlanningFrame.pendingOrderStackRotationChoices`
  roster, or begins Execution directly when nobody holds the card.
- **A decline command was added** alongside `Command.RotateOrderStack` — the card says "may", and
  the roster has to drain either way: `Command.DeclineOrderStackRotation` /
  `Event.OrderStackRotationDeclined`, the Unexpected Action roster's own use/decline shape.
- `Event.OrderStackRotated(player, planet)` carries no `OrderId`: the rotation is a mechanical
  bottom-to-top move the `Applier` folds, and the stack's back-side order is public anyway
  (`PLAN-BG-060`). A planet with no stack is refused with a new `Rejection.NoOrderStackOnPlanet`
  (`PLAN-BG-050`); a one-token stack is a legal no-op (D10).
- Tests: `KhalaDevoteeTest`.

### BW10.14 — Close-out

- **Completeness gate:** all 12 Stage II cards `isOffered`, for all six factions, with no card
  withheld — the Stage II analogue of BW5.3's Stage I gate.
- Golden replay: a Brood War game reaching a Stage II Regrouping Phase, choosing Leadership cards,
  placing a hero, and fighting a battle it participates in.
- `docs/api-reference.md` (new commands, events, rejections, the `PlayerView` search-reveal field,
  `GameState`'s new token map, the `Catalog` schema bump) and `CLAUDE.md`'s status bullet.

---

## 6. Rule IDs in scope

**Newly implemented and tested:** `HERO-BW-010`, `020`, `030`, `040`, `050`, `060`, `070`;
`LEAD-BW-080`.

**Re-exercised, unchanged in meaning:** `KEY-BG-190`, `KEY-BW-260`, `BTL-BG-030`, `PLAN-BG-010`,
`020`, `040`, `050`, `080`, `REGR-BG-110`, `REGR-BG-190`, `WIN-BG-030`, `MOD-BG-020`, `MOD-BG-030`,
`SPO-BW-035`, `INST-BW-010`…`040`, `RCH-BG-060`, `UNIT-BG-010`, `UNIT-BG-050`, `UNIT-BW-015`,
`LEAD-BW-020`, `030`, `040`, `050`.

`HERO-BW-030` ("a hero functions as a normal unit of its type … plus any granted by its Leadership
card") is not a single call site but a **negative** property: it is discharged by the fact that
`heroFrom` changes nothing about how a unit is read anywhere except the sites BW10.2/10.3/10.4
deliberately touch. Its test is a hero proving indistinguishable from an ordinary figure of the
same type at movement, transport, build-limit, area-control and combat-value sites.

---

## 7. Known gaps this milestone deliberately does not close

- **`AbilityTiming.END_OF_DESTROY_UNITS` ends BW10 with no consumer.** BW8.6 introduced it and
  reserved it for Zeratul; §2.3 shows Zeratul is `START_OF_BATTLE` instead. The constant is kept —
  it is a coherent classification and removing it would churn a sealed enum for nothing — but it is
  flagged here rather than silently rediscovered. BW11's Stage III cards are its next candidate
  consumer.
- **Hero tokens are not component-limited.** Per `docs/brood-war-plan.md` §5 item 11, hero tokens
  are supply-unconstrained by construction (no game state can demand more than the box provides), so
  no `UNIT-BG-050`-style limit is modelled for the token itself. The *figure* underneath it is
  fully component-limited, which is what `HERO-BW-050` is about.
- **BW11's *Inspiring Leadership*** ("execute one of your unused Stage II Leadership cards")
  consumes this milestone's data and is not anticipated here beyond leaving unchosen Stage II cards
  addressable by omission from `Player.chosenLeadershipCards`.
