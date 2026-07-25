# M8 combat core plan — detailed record

The battle engine: `BTL-BG-*`'s nine-step sequence, `CBT-BG-*`'s skirmish formation, and
`GVF-BG-*`'s ground/flying targeting, driven end to end by real commands over real catalog data.

This is the largest single milestone in the project and the one `docs/implementation-plan.md §4`
names as the highest-risk. It is also the milestone where the M7.3 battle stub
(`Event.BattleStubResolved`, `docs/plans/m7-mobilize-plan.md`'s Decision 6) is deleted wholesale
and replaced by the real thing.

---

## Why M8 and M9 were re-split before planning started

`docs/implementation-plan.md`'s original M8/M9 bullets contradicted each other and contradicted the
real card data. Three specific defects, all found during this milestone's survey pass:

1. **The same rules were claimed by both milestones.** M8's effect-system bullet claimed
   `BTL-BG-160`…`190` (major/minor values, icon matching); M9's bullet independently claimed
   `BTL-BG-170`/`180`. Only one milestone can own a rule.
2. **M8's stated exit was unachievable as written.** It promised a battle resolved "using *plain*
   combat cards (no keywords yet)". There is no such card. Every one of the 54 standard combat-card
   designs in `docs/data/*_combat_cards.ods` carries major *and* minor attack/health values plus a
   matching-unit icon list, and roughly half carry printed ability text. "Plain" describes nothing
   in the real component set.
3. **M8 could not do its own job without M9's data.** `BTL-BG-070` requires playing "one or two"
   cards to a skirmish, where the second must be a reinforcement — so M8 structurally needs the
   standard-vs-reinforcement distinction that M9's bullet claimed via `CBT-BG-110`…`130`.

**The re-split, agreed before planning:** the seam is *structure vs. printed ability text*.

- **M8 owns everything readable from the ODS columns** — card `type`, `major_attack`,
  `major_health`, `minor_attack`, `minor_health`, `matching_units`, `matches_support_units` — plus
  the whole nine-step driver, skirmish formation, targeting, outcomes and retreats. **M8 never
  reads `cardText`.**
- **M9 owns `cardText` and nothing else** — every `KEY-BG-*` keyword, ability timing
  (`BTL-BG-210`), simultaneous-ability ordering (`BTL-BG-220`), start-of-battle abilities
  (`BTL-BG-030`), and splash resolution (`BTL-BG-240`), each expressed as a typed `Ability` and
  dispatched through the effect/hook system.

That seam is mechanically checkable: **if M8 code touches `CardDef#cardText`, the split has been
violated.**

---

## Confirmed scope boundary (base game only; Brood War ignored throughout)

Every `-BW-` rule in the battle family is out of scope and stays out: `BTL-BW-035` (guard tokens),
`BTL-BW-065` (Defensive module unit-switching), `BTL-BW-205` (Sacrifice, Collateral Damage, Mind
Control timing), `KEY-BW-240`…`280`, `MOD-BW-110`…`140`. They land at M12 as a data/flag merge per
the standing BG/BW convention — handlers written in M8 gate on `Ruleset` rather than assuming base
game, but no BW branch is authored.

**Also explicitly not in scope, though adjacent:**

- `MOD-BG-040`/`050` (Air Support: Cloaking Detector, Anti-aircraft Defenses) are battle-affecting
  but stay at **M10** as originally planned. Nothing in M8 or M9 can produce a module — a module
  only exists once a Build order purchases one — so neither milestone can be blocked by them, and
  by M10 the M9 hook API is proven, so all three Air Support abilities land as ordinary handlers
  rather than as pressure on an unproven API. `MOD-BG-060` (Limited Orbital Defense) gates
  transporting, which is M7 territory that already shipped without it.
- `SPO-BG-070`/`080` (Special Mobilize: draw two extra Combat cards, +1 attack per skirmish) are
  battle-affecting but belong to M10's special-order family. M8's card-draw count and attack
  computation are written so these are additive later, not so that they are anticipated now.
- `RCH-BG-*` technology purchase stays at M10. M9 authors the `Ability` values for Technology
  cards, but nothing can acquire one until M10.

---

## Full base-game rule inventory (verbatim, BG only)

### Combat basics (`CBT` prefix) — all of it is M8

- **`CBT-BG-010`** A battle occurs when the active player moves units (via a Mobilize order) into
  an area containing enemy units. The active player is the **attacker**; the player whose units are
  attacked is the **defender**.
- **`CBT-BG-020`** A battle consists of one or more **skirmishes**, each an individual engagement
  resolved by the play of Combat cards.
- **`CBT-BG-030`** A battle ends once all its skirmishes are resolved: if no defending units remain
  in the area the attacker is victorious; if any defending units remain the defender is victorious
  and the attacker must retreat surviving units.
- **`CBT-BG-040`** To establish skirmishes, the attacker collects all units in the contested area
  (both sides') and arranges them into skirmishes, each pairing one attacking unit against one
  defending unit.
- **`CBT-BG-050`** The attacker must make as many skirmishes as possible, so the number of
  skirmishes equals the number of units on the smaller side (unless Assist applies — `KEY-BG-*`).
- **`CBT-BG-060`** Units paired into a skirmish are **front-line units**; leftover units not
  initially paired are **supporting units**.
- **`CBT-BG-070`** Every unit in a battle must participate, as a front-line or a supporting unit.
- **`CBT-BG-080`** A supporting unit adds its **support value** (Faction Sheet) to the friendly
  front-line unit in the skirmish it is assigned to.
- **`CBT-BG-090`** The controller of the supporting units chooses which skirmish each is assigned
  to (even though the attacker sets the front-line pairings). Any skirmish; multiple supporting
  units may share one.
- **`CBT-BG-100`** Normally only one player has supporting units in a battle; the only exception is
  Assist (`KEY-BG-*`).
- **`CBT-BG-110`** A Combat deck contains two card types: standard and reinforcement.
- **`CBT-BG-120`** Each player must play exactly one standard Combat card face-down to each
  skirmish; it establishes the base combat value of that player's unit.
- **`CBT-BG-130`** A reinforcement card may only be played together with a standard card in the
  same skirmish; it may not be the sole card in a skirmish.

### Resolving a battle (`BTL` prefix) — M8 owns all but four

- **`BTL-BG-010`** Fixed nine-step sequence: (1) place order token in contested area, (2) use
  "start of battle" abilities, (3) draw Combat cards, (4) attacker establishes skirmishes,
  (5) assign supporting units, (6) place Combat cards, (7) resolve skirmishes, (8) resolve splash
  damage, (9) resolve retreats.
- **`BTL-BG-020`** Step 1: the attacker takes his Mobilize order token off the stack and places it
  face-up in the contested area.
- **`BTL-BG-030`** Step 2: "start of battle" abilities, attacker first then defender; each player
  may use only **one** per battle. → **M9**
- **`BTL-BG-040`** Step 3: the attacker draws three Combat cards, the defender draws one, into
  their hands.
- **`BTL-BG-050`** Step 4: the attacker arranges the front-line pairings.
- **`BTL-BG-060`** Step 5: supporting units are assigned by their controller; if both players have
  them, attacker assigns first, then defender. All units must participate.
- **`BTL-BG-070`** Step 6: the attacker first plays one or two Combat cards face-down to each
  skirmish, then the defender does the same. Two cards means one standard and one reinforcement.
- **`BTL-BG-080`** A player may play a card directly from the top of his Combat deck (face-down,
  unseen) instead of from his hand — only **one** card this way per skirmish, and no reinforcement
  from hand may be added to a card played from the deck.
- **`BTL-BG-090`** Reinforcement eligibility: when revealed alongside its standard card, if none of
  the reinforcement's unit icons matches the skirmish's front-line unit, it is discarded without
  effect.
- **`BTL-BG-100`** Eligibility exception: a reinforcement bearing a specialty support icon remains
  in effect if either a front-line **or** a supporting unit matches.
- **`BTL-BG-110`** Once eligibility is confirmed, the ability remains in effect throughout the
  skirmish regardless of the fate of the units involved.
- **`BTL-BG-120`** Singleton reinforcement: a lone reinforcement played to a skirmish is discarded
  and replaced by another card drawn from the top of the Combat deck; repeat until a standard
  card is drawn.
- **`BTL-BG-130`** Step 7: skirmishes are resolved one at a time; the attacker chooses which is
  next.
- **`BTL-BG-140`** Each skirmish resolves in three sub-steps: (a) reveal cards, (b) compare attack
  and health values, (c) destroy units and discard cards.
- **`BTL-BG-150`** Sub-step (a): both players simultaneously flip all cards in the skirmish face-up.
- **`BTL-BG-160`** Sub-step (b): final attack and health are the sum of (1) major or minor printed
  values, (2) that card's special-ability bonuses, (3) reinforcement bonuses, (4) combined support
  strength of supporting units in the skirmish. *(M8 implements (1) and (4); M9 adds (2) and (3).)*
- **`BTL-BG-170`** Use the **major** values if one of the card's unit icons matches the front-line
  unit; otherwise the **minor** values.
- **`BTL-BG-180`** A standard card's special ability applies only if one of its unit icons matches
  the front-line unit. *(M8 computes the match; M9 consumes it.)*
- **`BTL-BG-190`** The compare sub-step is the only point where icon-matching is checked; the
  operative values and abilities then hold until end of skirmish, even if matching units die.
- **`BTL-BG-200`** Sub-step (c): each player compares his final attack to the opponent's final
  health; at or above, the opposing front-line unit is destroyed. (Targeting exceptions `GVF-BG-*`;
  cloaking `KEY-BG-*`.)
- **`BTL-BG-210`** A card whose effect specifies a timing (printed in italics) resolves at that
  time instead of during sub-step (b). → **M9**
- **`BTL-BG-220`** Simultaneous abilities: the attacker's resolve before the defender's; otherwise
  clockwise from the first player; a player orders his own. → **M9**
- **`BTL-BG-230`** Combat cards are discarded face-up beside their owner's Combat deck as used.
  Exception: triggered splash cards are not discarded during the skirmish.
- **`BTL-BG-240`** Step 8: apply casualties from triggered splash damage cards. → **M9**
- **`BTL-BG-250`** Step 9: return all surviving units to the contested area, then determine the
  outcome.
- **`BTL-BG-260`** Outcome — attacker wins: all defenders destroyed and attackers solely occupy the
  area (the defender loses the area's Resource card at Regrouping). If attacking units now exceed
  the area's unit limit, the attacker retreats the excess (his choice).
- **`BTL-BG-270`** Outcome — defender wins by survival: all attackers destroyed, one or more
  defenders remain; no further effect.
- **`BTL-BG-280`** Outcome — mutual destruction: every unit on both sides destroyed and the area is
  empty; the defender has successfully defended.
- **`BTL-BG-290`** Outcome — both sides survive: the attack failed and all surviving attackers must
  retreat. Exception: if all remaining defenders have Assist, the attacker is victorious and the
  defender retreats instead. *(The Assist exception is M9.)*
- **`BTL-BG-300`** A retreating player moves all his surviving units to a **single** friendly or
  empty area on the active planet, **or** to a single friendly or empty area on an adjacent planet
  if he has a transport on the connecting navigation route.
- **`BTL-BG-310`** Any unit that cannot retreat is destroyed — no eligible area, or the retreat
  would exceed the destination's unit limit.
- **`BTL-BG-320`** After retreats the battle is over; remove the order token from the contested
  area and continue the Execution Phase.
- **`BTL-BG-330`** Racial ability — **Shields** (Protoss): draws 2 additional Combat cards during
  Step 3 (`BTL-BG-040`) whenever defending — 3 total instead of 1. *(Added post-plan, during the
  M7→M8 racial-ability audit — see "Codebase findings" below. Not yet implemented; folds into
  Step 3's own sub-milestone once M8 starts.)*
- **`BTL-BG-340`** Racial ability — **Healing** (Zerg): draws 1 Combat card at the end of every
  battle participated in, once outcomes/retreats are resolved (`BTL-BG-320`). *(Same audit; not yet
  implemented; folds into Step 9's own sub-milestone.)*

### Ground vs. flying (`GVF` prefix) — all of it is M8

- **`GVF-BG-010`** Every unit is **ground** or **flying**.
- **`GVF-BG-020`** Every unit has combat capabilities: a ground-attack icon means it can target
  ground units; a flying-attack icon means it can target flying units. Both, either, or **neither**
  are all legal.
- **`GVF-BG-030`** Sufficient strength + capability to target the opposing front-line unit → that
  unit is destroyed.
- **`GVF-BG-040`** Sufficient strength, cannot target the opposing front-line unit, but can target
  one of the opposing *supporting* units in the skirmish → one such supporting unit is destroyed
  instead (its controller chooses which).
- **`GVF-BG-050`** Sufficient strength but cannot target any opposing unit in the skirmish → no
  opposing unit is destroyed.
- **`GVF-BG-060`** A supporting unit adds its support value only if it is capable of targeting the
  opposing front-line unit; otherwise its value is ignored, though it remains part of the skirmish.

---

## Codebase findings that drove the design

### Finding 1 — unit combat stats do not exist anywhere in the repo

`engine.catalog.UnitDef` is `(id, race, printedName, cost, componentCount)`. It carries **no**
ground/flying type (`GVF-BG-010`), **no** target capabilities (`GVF-BG-020`), and **no** support
value (`CBT-BG-080`). Its own Javadoc has said since M1 that "combat stats arrive with M7/M8".

Critically, the data does not exist in `docs/data/` either — `factions.ods` carries only starting
units, transports and workers. Every other milestone's real content came from user-supplied source
material rather than being researched from memory (`docs/plans/m6-setup-galaxy-plan.md`'s
Decision 2), and that convention holds here: the data was supplied rather than researched.
**Delivered** as `docs/data/units.csv` ahead of M8.1; see Decision 1 for the schema consequences.

### Finding 2 — combat card values were deliberately deferred, and the data is already on hand

`CardDef.CombatCard` is `(id, printedName, cardText)`. `CatalogFixtures#factionDecks`' Javadoc says
outright that content is "scoped to names, costs, deck-composition counts, and printed text …
combat values (`CBT-BG-110`…`130`) stay out until M8/M9 wire up the effect/hook system that would
read them."

Unlike Finding 1, this is a pure schema gap: `docs/data/*_combat_cards.ods` and `*_tech_cards.ods`
already carry every needed column. M8.1 ingests them. Two transcription hazards to handle:

- **`matching_units` casing is inconsistent** in the source (`"Marine;ghost;firebat"`), and the
  literal `"Any"`/`"any"` appears as a wildcard. Normalize to `UnitDefId` at transcription time,
  with `Any` becoming an explicit wildcard variant rather than a magic id.
- **Blank value columns are meaningful**, not missing: every `reinforcement` row has all four
  attack/health cells empty, because a reinforcement card has no printed base values at all. The
  schema must make that structurally impossible to confuse with a zero (Decision 4).

### Finding 3 — the Protoss Archon has no `UnitDefId`

`CatalogFixtures` defines seven Protoss units (Zealot, Dragoon, High Templar, Reaver, Scout,
Arbiter, Carrier). The Archon is absent — yet Protoss combat cards #12–#15 name it in
`matching_units`, and the `Summon Archon` technology exists to build them. The Zerg Guardian, the
other tech-required unit, *is* defined. This is a genuine M6.10 gap, and M8's icon-matching tests
would have an untestable hole without it. M8.1 adds `PROTOSS_ARCHON`.

### Finding 4 — `docs/architecture.md` §5's commit/reveal primitive has two wrong consumers

§5 states the reusable simultaneous commit/reveal frame is needed for three moments: Leadership
selection (`LEAD-BW-020`), face-down combat-card placement (`BTL-BG-070`), and the Event-card play
step (`REGR-BG-140`). Verified against `docs/rules.md`, **two of the three are not simultaneous**:

- `BTL-BG-070` is explicitly **sequential**: "the attacker **first** plays one or two Combat cards
  face-down to each skirmish, **then** the defender does the same." Its own trailing note makes the
  asymmetry the point: *"Because the attacker plays his Combat cards first, the defender can see
  whether the attacker used a reinforcement card (two cards) in a skirmish before committing his
  own."* Modeling it as simultaneous would delete a real informational advantage the rules grant.
- `REGR-BG-140` is simultaneous only in its *reading* step, which carries no decision: "players
  simultaneously and secretly read the Event cards they drew this round. **Then, clockwise from the
  first player**, each player may execute one." The decision is sequential, and M5.5 already
  implemented it that way, correctly.
- `LEAD-BW-020` is the genuine article — "each player chooses one and all are revealed and resolved
  together" — and it is **Brood War, M12**.

So the primitive has exactly one real consumer in the entire ruleset, four milestones out. M8
builds none of it; §5 is corrected instead (Decision 7).

### Finding 5 — `engine.catalog.Side` already means something else

`Side` is `NORTH/EAST/SOUTH/WEST`, a planet's connector sides, referenced by
`state.RouteEndpoint#side`. The battle's attacker/defender axis — which `docs/architecture.md` §5
sketches as `awaiting: Side` — cannot reuse that name. M8 introduces `state.BattleSide`
(`ATTACKER`/`DEFENDER`); §5's sketch is corrected alongside Finding 4's edit.

### Finding 6 — `Player`'s card fields are already correctly shaped for combat

`Player` holds `combatCardDrawPile` as an ordered `PVector<CardId>`, with `hand` and `discardPile`
as `PSet<CardId>`. The ordered draw pile is exactly what `BTL-BG-080`'s "top of his Combat deck"
needs, and `RCH-BG-080`'s reshuffle-on-exhaustion already has a home. No `Player` schema change is
required by M8 — a card played face-down into a skirmish simply leaves `hand` and lives in the
`BattleFrame`, which is the "explicit location change" model `docs/architecture.md` §6 prescribes
for hidden→revealed transitions, and needs no `revealed` flag (§6 forbids one).

### Finding 7 — the M7.3 stub is designed to be deleted, and says so

`Frame.BattleFrame` is `(attacker, defender, planet, areaIndex)` with no step cursor and no
skirmish state, pushed and popped inside a single `Command.PassMobilizeStep` call.
`MobilizeDecider#decidePassMobilizeStep` emits `BattleStarted`, then `UnitDestroyed`/`BaseDestroyed`
for everything the defender owns in the area, then `BattleStubResolved`. Both the frame's Javadoc
and `docs/plans/m7-mobilize-plan.md`'s Decision 6 state M8 deletes this wholesale.

`Event.BattleStarted` is reusable (its fields survive); `Event.BattleStubResolved` is deleted along
with every test that asserts the placeholder outcome. `Event.UnitDestroyed`/`BaseDestroyed` are
reused verbatim by real combat, exactly as M7.3's Finding 4 anticipated.

### Finding 8 — the pairing space is factorial, and `legalCommands` must not enumerate it

`CBT-BG-040`/`050` has the attacker pair N attacking units against M defending ones. With
`MOB-BG-090`'s limit-plus-two allowance the attacker can field up to seven units, so a 7-vs-5
battle has 2,520 distinct arrangements. `LegalCommandGenerator` enumerates full cross products
elsewhere (`legalPlaceStartingForces`) but explicitly refuses to for large spaces — its own Javadoc
contrasts its "small, fully enumerable space" against "M4.5's payment fields".

A single bundled `ArrangeSkirmishes(List<Pairing>)` command would force that same carve-out
precisely where the property tests are most valuable. Incremental pairing keeps each step's option
count at O(N×M) ≤ 49 (Decision 5).

### Finding 9 — two racial abilities belong in Step 3 and Step 9, discovered after this plan was written

A post-M7 audit of each race's printed Faction-Sheet special abilities (see
`docs/plans/m7-mobilize-plan.md`'s "Standalone fixes" section, which fixed the Terran one — Liftoff
— immediately, since it was a gap in already-shipped M7) found two more that land squarely in M8's
own scope: **Shields** (Protoss, `BTL-BG-330`) adds +2 to the defender's Step 3 draw
(`BTL-BG-040`) whenever the defender is Protoss; **Healing** (Zerg, `BTL-BG-340`) draws 1 Combat
card at the end of every battle a Zerg faction participates in (win, lose, mutual destruction, or
survival), once `BTL-BG-320` resolves. Both are race-sheet passives rather than printed card text,
so — per this plan's own M8/M9 seam ("structure vs. printed ability text") — they belong in M8, not
M9's keyword-ability system, even though M8's original inventory above didn't name them (`docs/
rules.md` hadn't captured either as a rule ID until the same audit). Whoever picks up M8 should
fold `BTL-BG-330` into Step 3's own sub-milestone and `BTL-BG-340` into Step 9's, gated on
`player.faction().race()` the same way `MOB-BG-130`'s Liftoff fix gates on `Race.TERRAN`.

---

## Decisions locked in

**1. Unit combat stats come from a user-supplied data file; M8 does not start without it.**
`docs/data/units.csv` (or `.ods`), covering all base-game units — the 24 currently defined plus the
missing Protoss Archon, 25 in total:

```
unit_id | type | ground_attack | flying_attack | support
terran_marine         | ground | TRUE  | TRUE  | 1
terran_science_vessel | flying | FALSE | FALSE | 2
terran_siege_tank     | ground | TRUE  | FALSE | 3
protoss_archon        | ground | TRUE  | TRUE  | ?
zerg_guardian         | flying | TRUE  | FALSE | ?
```

`type` is `GVF-BG-010`'s ground/flying. `ground_attack`/`flying_attack` are `GVF-BG-020`'s *target*
capabilities — what the unit can shoot at, **not** its own type — and both being `FALSE` is legal
and expected (`GVF-BG-020` says so explicitly). `support` is `CBT-BG-080`'s Faction Sheet support
value. Base game only; Brood War units wait for M12, matching how planets and cards were handled.

**Delivered** as `docs/data/units.csv`, all 25 rows. Two things about the real data that the schema
must respect:

- **A blank `support` cell means "nothing printed on the Faction Sheet", and is not the same as
  `0`.** Five units are blank — Queen, Defiler, Science Vessel, High Templar, Arbiter — and they
  are exactly the five that can target neither ground nor flying. The Scourge, by contrast, carries
  an explicit printed `0`. So the source data genuinely distinguishes "no value printed" from "a
  printed zero", and `UnitDef` models `supportValue` as an **optional**, absent for those five,
  using the serialization-proxy pattern `Frame.ExecutionFrame`/`Planet`/`ResourceCard` already
  establish (neither `Optional` nor `OptionalInt` is itself `Serializable`).
- **The distinction is currently behaviour-neutral, and that is fine.** `GVF-BG-060` already
  ignores a supporting unit that cannot target the opposing front-line unit, so all five absent
  units contribute nothing regardless of how the field is modeled. The optional exists for fidelity
  to the printed component, per `docs/architecture.md` §4 principle 1 — the catalog records what is
  printed. Any rule reading the field must treat absent as "contributes nothing" explicitly rather
  than silently defaulting it to `0`, so that a future ability which grants or modifies support
  cannot accidentally turn a blank into a real zero.

**2. M8 never reads `CardDef#cardText`.** The M8/M9 seam is structure vs. printed ability text, and
this is its mechanical test. M8 reads `type`, the four value columns, `matching_units` and
`matches_support_units`; `cardText` stays inert data until M9.

**3. All mid-battle state lives inside `Frame.BattleFrame`.** Not in a `GameState.skirmishes`
id-keyed map. The decisive argument is `docs/architecture.md` §4 principle 2: *"Ids are
pre-existing and catalog-bound, never minted… No monotonic counter mints a new id at runtime."* A
skirmish is created and destroyed within one battle and has no printed physical component, so a
`SkirmishId` map would have to mint ids at runtime and violate that principle. Battle state's
lifetime is exactly the frame's lifetime, `BuildFrame` already sets the precedent of a frame
holding per-order tallies, and frames are `Serializable`, so save/resume mid-skirmish still works —
the property §5 explicitly claims for this design. Skirmishes are addressed positionally by their
index in the frame's `PVector`.

**4. A skirmish's card slots are typed, so a reinforcement can never masquerade as a standard.**
`CardDef.CombatCard` gains a sealed split rather than a nullable-value record, so
`CBT-BG-120`/`130`'s "exactly one standard, optionally one reinforcement" is enforced by the type
system instead of by a runtime check, and Finding 2's empty value columns become structurally
unrepresentable rather than zero-valued.

**5. Skirmish arrangement is incremental and fully revisable.** `Command.PairSkirmish` and
`Command.UnpairSkirmish` may be issued in any order while step 4 is open, and
`Command.ConfirmArrangement` closes it — rejected unless `CBT-BG-050`'s "as many skirmishes as
possible" is satisfied. This keeps `legalCommands` bounded (Finding 8) while preserving the
atomicity of the attacker's decision: nothing is committed until he confirms, so he may pair,
inspect, unpair and re-pair freely. Support assignment takes the same shape
(`AssignSupport`/`UnassignSupport`/`ConfirmSupport`).

**6. `BattleStep` carries all nine of `BTL-BG-010`'s steps; steps 2 and 8 auto-skip in M8.** Both
are pure M9 content, but omitting them would mean `BTL-BG-010` — the rule that *defines* the
sequence — could not honestly be marked covered, and M9 would have to reshape the enum and every
test referencing it. M8 advances through them emitting only the step-advance event, offering no
legal commands. This is the project's established "skeleton before content" split (M4.4→M4.5 for
Build sub-steps; M6.2's content-free `SetupFrame`).

**7. `docs/architecture.md` §5 is corrected; the commit/reveal primitive moves to M12.** Per
Finding 4: §5's paragraph is rewritten to record that `BTL-BG-070` is sequential face-down,
`REGR-BG-140`'s execution is sequential clockwise, and `LEAD-BW-020` is the sole genuine consumer.
The stale "commit/reveal" clause in §4 principle 3's id-earning test is dropped in the same edit,
and §5's `awaiting: Side` sketch becomes `awaiting: BattleSide` per Finding 5.

**8. The effect/hook system is *not* born at M8; it moves to M9.** The original plan's premise was
that the effect system should be "driven by real needs" — but under the re-split those needs are
now entirely M9's. M8's only hook-handler candidate would be the attack/health computation, which
has exactly one caller; an API shaped by one artificial consumer is precisely the speculative
generality the plan warns against. M8 implements `BTL-BG-160`/`170` as an ordinary `engine.rules`
predicate. M9 extracts the hook API with ~20 real abilities in hand.
`docs/implementation-plan.md`'s M8 heading and its "bet 3 is born at M8" note are edited to match.

**9. `BTL-BG-080` and `BTL-BG-120` are both M8.** Neither reads ability text: `BTL-BG-080` is a
card-placement *source*, and `BTL-BG-120` keys only on the standard/reinforcement type that
Decision 4 already makes structural. `BTL-BG-120`'s redraw is an engine-driven cascade with no
player input, matching `Decider.resolveObstruction`'s command-less pattern from M4.7.

**10. M8's exit is a full round including a real battle, proven by golden replay.** Not a battle in
isolation. The `BattleFrame`-pushed-above-`MobilizeFrame`-above-`ExecutionFrame` seam is exactly
what the M7.3 stub was papering over, and frame-stack bugs hide precisely there. This mirrors
M5.6's precedent — the sub-milestone where a full no-combat round first ran end to end.

**11. Step 6 card placement is incremental and revisable from hand, matching Decision 5's shape,
not atomic per skirmish.** The original per-skirmish `PlaceCombatCards(skirmishIndex, standard,
Optional<reinforcement>)` forced a player to decide a skirmish's reinforcement in the same command
as its mandatory standard card — but real play fills every skirmish's standard card first, then
loops back to consider reinforcements once the whole board is visible, exactly the incremental
pattern Decision 5 already established for arrangement and support. `Command.PlaceStandardCard`/
`Command.PlaceReinforcementCard` (hand) replace the bundled command; `Command.UnplaceCombatCard`
lets a player pull either back to hand before confirming. `Command.PlaceCombatCardFromDeck`
(`BTL-BG-080`) is unaffected and stays a single committed action — a deck draw consumes the seeded
`Rng` (with `BTL-BG-120`'s reshuffle-on-exhaustion cascade), so undoing it would mean reversing
random state already spent, unlike a hand placement which is a pure reassignment. Because
splitting the bundle removes the atomicity that used to signal "this skirmish is done," the turn
can no longer auto-advance from attacker to defender the instant every skirmish has a standard
card — a player who has more standards to place but wants to place a reinforcement on an
already-filled skirmish first would otherwise get cut off. A new `Command.ConfirmCardPlacement`
closes the acting side's turn, rejected unless every one of that side's skirmishes holds a standard
card; confirming flips `awaiting` from attacker to defender, or closes Step 6 into Step 7 on the
defender's confirm.

---

## The seven sub-milestones

### M8.1 — Catalog: unit combat stats, combat-card values, and the missing Archon

**Goal:** every printed fact M8 needs, in the catalog, with no `decide`/`apply` logic anywhere. A
pure data-and-schema pass, mirroring M6.1 (schema) and M6.10 (content) in one step because the
source material is already in hand for cards and arriving for units.

- Extend `UnitDef` with `UnitType type` (`GROUND`/`FLYING`, `GVF-BG-010`), `boolean
  canTargetGround`/`canTargetFlying` (`GVF-BG-020`), and an **optional** `supportValue`
  (`CBT-BG-080`) — absent, not zero, for the five units with nothing printed (Decision 1);
  transcribe all 25 units from `docs/data/units.csv`.
- ~~Add `PROTOSS_ARCHON` to `CatalogFixtures`~~ — **done ahead of M8**, alongside the units.csv
  delivery. It follows the Zerg Guardian's shape exactly: an id and a `UnitDef`, with no building's
  `unlocksUnit` pointing at it, since both are tech-required units (`BLG-BG-070`) gated on a
  technology rather than a building level. Neither is buildable until M10 implements
  `BLG-BG-070`/`080`, which is correct today — `ConstructionQuery.unitTypeUnlocked` finds no
  enabling building and rejects the build.
- Split `CardDef.CombatCard` into `CombatCard.Standard` (major/minor attack/health, matching-unit
  icons) and `CombatCard.Reinforcement` (matching-unit icons, specialty-support flag) per
  Decision 4. Introduce `UnitIconSet` with an explicit `Any` wildcard rather than a magic id
  (Finding 2).
- Transcribe all 54 combat-card designs and the standard/reinforcement type of every Technology
  card from `docs/data/*.ods`. `cardText` stays exactly as it is — untouched, unread.
- `CatalogExporter` gains the new fields so a future client sees them.

**Exit:** `Catalog` answers "is this unit flying", "can it target flying", "what is its support
value", "is this card standard or reinforcement", "what are its major values", "which unit icons
does it bear" for every base-game unit and card. Serialization round-trips for every changed shape.
No behavior change anywhere — the full existing suite passes untouched.

**As implemented:**

- `UnitDef` gained `type`/`canTargetGround`/`canTargetFlying`/`supportValue` (the last an
  `Optional<Integer>` via the standard `writeReplace`/`readResolve` proxy, per Decision 1); all 25
  units transcribed from `docs/data/units.csv`. `PROTOSS_ARCHON` was already present from before
  M8 started, as the plan's own text notes.
- New `UnitType` (`GROUND`/`FLYING`) and `UnitIconSet` (`Specific`/`Any`) types. `UnitIconSet.of`
  deliberately uses a `LinkedHashSet` over the call-site argument order rather than `Set.of(...)`:
  the latter randomizes iteration order per JVM run by design, which made `CatalogExporter`'s
  output nondeterministic across runs the first time the golden file was regenerated — caught by
  re-running `catalogExport` three times and diffing, not by a written test (see "deferred" below).
- `CardDef.CombatCard` split into `CombatCard.Standard`/`CombatCard.Reinforcement` per Decision 4.
  All 54 combat-card designs (18 per race) transcribed from `docs/data/*_combat_cards.ods` into a
  new per-race `CombatCardValues` list in `CatalogFixtures`, aligned index-for-index with the
  pre-existing `*_COMBAT_CARD_TEXT` lists so `cardText` itself needed no re-transcription.
- `TechnologyOutcome.JoinsCombatDeck` (a bare marker) split into `JoinsCombatDeckAsStandard`/
  `JoinsCombatDeckAsReinforcement`, each carrying the same combat-face fields `CombatCard`'s own
  split does — a Technology card in a Combat deck is a Combat card (`RCH-BG-060`), and the source
  data confirms per-copy values sometimes differ (e.g. Increased Carrier Capacity's three copies
  are 9/8/5/6, 9/9/5/6, 10/9/5/6), so each copy is transcribed individually rather than looped. A
  `play_area` row's `matching_units` column is deliberately never transcribed — that card is never
  played into a skirmish, so the fact is structurally inert (a scope boundary, not an oversight).
- `CatalogExporter` gained `Optional` handling (unwrap-or-null) and bumped to schema version 16;
  the golden file was regenerated and its stability re-verified across repeated runs.
- **Follow-up pass (closing the deferral above):** four new test classes under
  `src/test/java/engine/catalog/` — `UnitDefCombatStatsTest` (all 25 units' `type`/
  `canTargetGround`/`canTargetFlying`/`supportValue` against `docs/data/units.csv`, plus
  `UnitDef`'s `Optional<Integer>` proxy round-tripping present, absent, and printed-zero support
  values distinctly), `UnitIconSetTest` (`Specific`/`Any` matching plus serialization round-trips
  for both), `CombatCardCatalogTest` (18-card-per-faction/16-standard-plus-2-reinforcement counts,
  first/last-card spot checks per race including the Archon-naming card, and round-trips for both
  `CombatCard` variants), and `TechnologyOutcomeCatalogTest` (Increased Carrier Capacity's three
  distinct-valued copies, a reinforcement and a play-area tech card, and round-trips for both new
  `TechnologyOutcome` variants). The exit criterion's "serialization round-trips for every changed
  shape" is now met. The ten rule-ID citations (`GVF-BG-010`/`020`/`060`, `CBT-BG-080`/`110`/`120`/
  `130`, `BTL-BG-100`/`160`/`170`) were converted from plain dashed text to real
  `RuleId.<CONST>` tokens across `UnitDef`/`CardDef`/`TechnologyOutcome`/`UnitIconSet`/`UnitType`/
  `CatalogFixtures` Javadoc and the new test classes' own Javadoc, and
  `RuleCoverageReportTest`'s locked set now includes all ten (142 rules implemented and tested,
  up from 132). `./gradlew verify` is clean (512 tests).

### M8.2 — `BattleFrame` reshape, the nine-step skeleton, and steps 1–3

**Goal:** delete the M7.3 stub and stand up the real frame, then implement the two steps that need
no player input beyond starting the battle.

- Delete `Event.BattleStubResolved`, `MobilizeDecider`'s placeholder outcome, and every test
  asserting it (Finding 7).
- Reshape `Frame.BattleFrame` per Decision 3: `(step, awaiting, order, planet, areaIndex, attacker,
  defender, skirmishes, …)`. Add `state.BattleStep` (nine constants, Decision 6),
  `state.BattleSide` (Finding 5), and the `Skirmish` record.
- **Step 1** (`BTL-BG-020`): the Mobilize order token moves from its stack to the contested area.
  `Event.OrderTokenPlacedInBattle`. This is a real state change with a real consumer —
  `BTL-BG-320` removes it — not a cosmetic reminder.
- **Step 2**: auto-skip (`Event.BattleStepAdvanced` only). M9 fills it.
- **Step 3** (`BTL-BG-040`): attacker draws three, defender draws one. Reuses `RCH-BG-080`'s
  reshuffle-on-exhaustion. `Event.CombatCardsDrawn`, redacted per-player by the view projector.
  Fold in `BTL-BG-330` here too (Finding 9): a Protoss defender draws 2 more (3 total).

- A temporary short-circuit ends the battle after step 3 so the flow stays observable, explicitly
  marked for deletion in M8.6 — the same technique M7.3 used, and deleted the same way.

**Exit:** entering an enemy area pushes a real nine-step `BattleFrame`, the order token relocates,
both players' hands grow by the right amounts from the right decks, and the battle terminates
through the documented short-circuit.

**As implemented:**

- `Frame.BattleFrame` reshaped exactly per Decision 3: `(step: BattleStep, awaiting:
  Optional<BattleSide>, order, planet, areaIndex, attacker, defender, skirmishes: PVector<Skirmish>)`,
  with the same `Optional`-via-serialization-proxy pattern `ExecutionFrame`/`SetupFrame` already
  use. New `state.BattleStep` (nine constants, Decision 6 — steps 2/8 documented as content-free
  until M9), `state.BattleSide` (`ATTACKER`/`DEFENDER`, Finding 5), and `state.Skirmish` — the
  last deliberately minimal (`attackerUnit`/`defenderUnit` only, `CBT-BG-040`'s bare pairing),
  empty throughout M8.2 since nothing produces one until M8.3's `Command.PairSkirmish`.
- `Event.BattleStarted`/`BattleStubResolved` deleted wholesale, along with every test asserting
  the M7.3 placeholder outcome (`MobilizeDeciderTest`, `MobilizeApplierTest`, `EventRedactorTest`,
  `GameStateFixtures`, `RuleCoverageReportTest`) — replaced by four new events: `Event.
  OrderTokenPlacedInBattle` (Step 1, `BTL-BG-020` — the frame push itself *is* the token's
  presence in the contested area; no separate location field needed since `BTL-BG-320`'s removal
  is just the matching pop), `Event.BattleStepAdvanced` (mirrors `BuildStepAdvanced`/
  `RegroupingStepAdvanced`), `Event.CombatCardsDrawn` (Step 3, `BTL-BG-040`/`BTL-BG-330`), and
  `Event.BattleShortCircuited` — M8.2's own temporary placeholder-outcome terminator, explicitly
  named apart from the deleted `BattleStubResolved` so its M8.6 deletion is equally easy to find.
- New `reduce.decider.BattleDecider`/`reduce.applier.BattleApplier` pair, mirroring `MobilizeDecider`/
  `MobilizeApplier`'s house style: `BattleDecider.battleInitEvents` builds the whole Step 1–3
  cascade plus the short-circuit's placeholder outcome (reusing `Event.UnitDestroyed`/
  `BaseDestroyed` verbatim); `MobilizeDecider.decidePassMobilizeStep` calls it exactly where the
  old `battleStubEvents` private helper used to live. `BattleApplier` owns the frame push/step
  advance/card-draw fold/pop; `MobilizeApplier` no longer touches `Frame.BattleFrame` at all.
- Step 3's draw (`BTL-BG-040`) is *not* itself a shuffle — `RCH-BG-080` only fires (and only then
  consumes `Rng`) if a player's draw pile runs out mid-draw, in which case his discard pile is
  Fisher–Yates-shuffled into a fresh draw pile and drawing continues; `Event.CombatCardsDrawn.rng`
  always carries the current generator either way (unchanged when no reshuffle happened), the
  same "always-present field, sometimes a no-op fold" shape already established for other events.
  `BTL-BG-330` (Protoss Shields) is a one-line `player.faction().race() == Race.PROTOSS ? 3 : 1`
  check on the defender's draw count; the attacker's own draw is unconditionally three regardless
  of race.
- New `Applier.withHandDiscardAndCombatCardDrawPile` — installs a Combat-card draw's full outcome
  (hand, draw pile, *and* discard pile together, since a mid-draw reshuffle moves cards between
  the latter two in one event `withHandAndCombatCardDrawPile` alone couldn't express).
- View redaction: `RedactedEvent.CombatCardsDrawn` mirrors `FactionDecksSplit`/`StartingHandDrawn`'s
  own private-reveal treatment for `hand`/`combatCardDrawPile`, but also carries `discardPile`
  verbatim for every viewer — the first Combat-card event to mix a private and a public field,
  since a discarded Combat card is face-up (`BTL-BG-230`) while a drawn one isn't.
  `OrderTokenPlacedInBattle`/`BattleStepAdvanced`/`BattleShortCircuited` are all fully public,
  matching every other physical-board-act event.
- Test coverage: `MobilizeDeciderTest`'s two former battle-stub tests now assert the full Step
  1–3-plus-short-circuit event sequence exactly (decks sized so no reshuffle fires, keeping `rng`
  predictable), plus a new Protoss-Shields test. New `BattleDeciderTest` covers what an exact
  event-list assertion can't — the no-engagement empty-list case and `RCH-BG-080`'s
  reshuffle-on-exhaustion (asserted structurally: every card is accounted for across
  hand/drawPile/discardPile, `rng` changes). New `BattleApplierTest` replaces the two tests
  `MobilizeApplierTest` used to own, plus fold tests for `BattleStepAdvanced`/`CombatCardsDrawn`.
  `EventRedactorTest`/`GameStateFixtures` updated to match. `./gradlew verify` is clean (520
  tests); rule coverage is 147 implemented/tested (up from 142) — `BTL-BG-010` (the nine-step
  sequence, now honestly coverable per Decision 6's own reasoning), `BTL-BG-020`, `BTL-BG-040`,
  `BTL-BG-330`, and `RCH-BG-080`.

### M8.3 — Steps 4–5: skirmish formation and support assignment

**Goal:** `CBT-BG-040`…`100`'s structure — the part of combat with no cards in it at all.

- **Step 4** (`BTL-BG-050`, `CBT-BG-040`/`050`/`060`): `Command.PairSkirmish`,
  `Command.UnpairSkirmish`, `Command.ConfirmArrangement` (Decision 5). `ConfirmArrangement` is
  rejected unless the number of skirmishes equals the smaller side's unit count (`CBT-BG-050`).
  Only the attacker acts; `awaiting` is `ATTACKER` throughout.
- **Step 5** (`BTL-BG-060`, `CBT-BG-080`/`090`/`100`): `Command.AssignSupport`,
  `UnassignSupport`, `ConfirmSupport`. `awaiting` runs attacker-then-defender. `CBT-BG-070`'s
  "every unit must participate" is the confirm gate: no unassigned leftovers.
- `CBT-BG-100`'s "normally only one player has supporting units" is an observation, not a
  constraint — its only exception is Assist (M9), so M8 enforces nothing here and cites it as
  vacuously satisfied.
- New `BattleQuery` in `engine.query`: unpaired units per side, unassigned supporting units, whether
  an arrangement is complete.

**Exit:** an attacker can freely pair, unpair, re-pair and confirm; both players assign support in
the right order; every unit in the contested area ends up either front-line or supporting.

**As implemented:**

- Six new commands landed exactly as planned: `Command.PairSkirmish`/`UnpairSkirmish`/
  `ConfirmArrangement` (Step 4, attacker-only) and `Command.AssignSupport`/`UnassignSupport`/
  `ConfirmSupport` (Step 5, attacker-then-defender). `Skirmish` gained `supportingUnits: PSet<UnitId>`
  (a flat set rather than split by side — the only rule that ever needs to know which side a
  supporting unit belongs to, `CBT-BG-080`'s "the *friendly* front-line unit", is answerable at read
  time by comparing controllers, and Assist's eventual both-sides-support case, M9, needs exactly
  this unsplit shape). New `engine.query.BattleQuery`: `unitsInContestedArea`, `frontLineUnits`,
  `supportingUnits`, `unpairedUnits`, `arrangementComplete` (`CBT-BG-050`), `unassignedSupportCandidates`,
  `supportAssignmentComplete` (`CBT-BG-070`), and `skirmishIndexOfSupportingUnit` (the fact `decide`
  resolves before authoring `Event.SupportUnassigned`, so `Applier` never searches for it itself —
  docs/architecture.md §3.1). New `BattleDecider`/`BattleApplier` method pairs mirror the rest of the
  house style; `Frame.BattleFrame.awaiting` (present but always empty through M8.2) becomes real via
  a new `Event.BattleSideAwaited`, kept deliberately separate from `Event.BattleStepAdvanced` since it
  has a second, step-change-independent producer (the attacker's own `ConfirmSupport`, which flips
  `awaiting` without advancing the step at all) — CLAUDE.md's event-granularity convention's own
  "split on real evidence of a second producer" test.
- **The M8.2 short-circuit moved forward, and `Command.PassMobilizeStep` had to change with it.**
  `Frame.BattleFrame`'s own Javadoc had already flagged this: M8.2 kept the frame "never left
  genuinely open across commands" only *for now*; M8.3 is what makes it genuinely open. Once Steps
  4–5 have real commands, `MobilizeDecider.decidePassMobilizeStep` can no longer fold the ordinary
  order-return/turn-advance tail in in the same `decide` call that starts a battle — the order stays
  in progress until the battle itself concludes. `BattleDecider.battleInitEvents` now stops at the
  `BattleStepAdvanced(ESTABLISH_SKIRMISHES)` advance; `decidePassMobilizeStep` returns that list
  as-is instead of wrapping it in `ExecutionDecider.returnOrderAndAdvance` whenever it's non-empty.
  M8.2's own temporary short-circuit (`Event.BattleShortCircuited`, still explicitly marked for
  wholesale deletion at M8.6) now fires from `BattleDecider.decideConfirmSupport` instead, the instant
  the defender's own confirmation closes Step 5 and opens the still-content-free `PLACE_COMBAT_CARDS`
  — and that same call site is now the one that folds in the deferred order-return/turn-advance tail,
  reusing `ExecutionDecider.returnOrderAndAdvance` exactly as `decidePassMobilizeStep` used to.
- **A standalone fix landed alongside M8.3 itself, not deferred:** `UNIT-BG-070`'s own "except during
  a battle" clause. `Command.DestroyUnit`'s Javadoc had documented this as a deliberate, harmless gap
  since M8.2 — harmless because a `Frame.BattleFrame` was never left open across separate commands, so
  "except during a battle" was vacuously true. M8.3 is exactly the change that makes it newly
  reachable (a player could otherwise destroy a unit mid-arrangement, e.g. one already referenced by a
  `Skirmish`, corrupting the frame), so `Decider#destroyPrecondition` now refuses `DestroyUnit`/
  `DestroyBase`/`DestroyTransport` outright (`Rejection.CannotDestroyDuringBattle`) whenever any
  `Frame.BattleFrame` sits anywhere on the stack.
- `CBT-BG-100`'s vacuous satisfaction turned out to be *provably* vacuous, not just unenforced:
  `CBT-BG-050` always leaves at most one side with leftover units (equal front-line counts leave
  neither side any), so the "both sides have supporting units" case CBT-BG-100 calls abnormal can
  never arise from these commands at all without Assist (M9). Nothing needed to special-case it;
  `BattleDeciderTest` documents this reasoning directly on the test that exercises the shape.
- **View redaction:** `RedactedEvent.SkirmishPaired`/`SkirmishUnpaired`/`BattleSideAwaited`/
  `SupportAssigned`/`SupportUnassigned` are all fully public — front-line pairings and support
  assignments are open, physical acts at the table, the same treatment every other M7/M8.2 board
  event already gets. No hidden information exists yet at Steps 4–5; the first genuinely hidden
  battle fact is Step 6's face-down cards (M8.4).
- `LegalCommandGenerator` gained six new candidate generators. `legalPairSkirmishes` tries every
  unpaired-attacker × unpaired-defender pair (`BattleQuery.unpairedUnits`, kept to O(N×M) per
  Finding 8, shrinking further as pairs are made — never the factorial full-arrangement space);
  `legalAssignSupport` similarly tries every one of the awaited side's own unassigned candidates ×
  every skirmish index. `legalConfirmArrangement`/`legalConfirmSupport` each try at most one
  candidate, exactly like `legalPassBuildStep`.
- Test coverage: `BattleDeciderTest` gained 22 new decide-level tests (one accept path and every
  distinct reject path per rule ID, per CLAUDE.md's standing convention), `BattleApplierTest` gained
  5 new fold tests, `EventRedactorTest` gained 5 new redaction tests, `DeciderTest` gained the
  `CannotDestroyDuringBattle` test, `EngineTest` gained two `legalCommands` integration tests driving
  the full incremental pair/confirm and assign/confirm cycles through the real facade (proving the
  offered-candidate set shrinks exactly as units get paired/assigned, and that `awaiting` genuinely
  gates who's offered what), plus a new serialization round-trip for a populated `Skirmish.
  supportingUnits`/`Frame.BattleFrame.awaiting`. `MobilizeDeciderTest`'s two former exact-event-list
  battle tests were reshaped: one now asserts the trimmed Steps 1–4 event list with no trailing tail,
  the other walks a full battle from `Command.PassMobilizeStep` through Steps 4–5's real commands to
  exercise the relocated short-circuit and its deferred tail end to end. `./gradlew verify` is clean
  (559 tests); rule coverage is 155 implemented/tested (up from 147) — `BTL-BG-050`, `BTL-BG-060`,
  `CBT-BG-040`, `CBT-BG-050`, `CBT-BG-060`, `CBT-BG-070`, `CBT-BG-090`, `CBT-BG-100`.

### M8.4 — Step 6: face-down card placement

**Goal:** `BTL-BG-070`/`080`/`120` and `CBT-BG-110`…`130` — cards enter skirmishes, and nobody can
see them.

- `Command.PlaceStandardCard(skirmishIndex, cardId)`/`Command.PlaceReinforcementCard(skirmishIndex,
  cardId)` from hand, `Command.PlaceCombatCardFromDeck(skirmishIndex)` for `BTL-BG-080`, and
  `Command.UnplaceCombatCard(skirmishIndex, slot)` to pull a hand-placed card back before
  confirming — all per-skirmish, freely revisable while the acting side's turn is open, per
  Decision 11. `Command.ConfirmCardPlacement` closes it, rejected unless every one of the acting
  side's skirmishes holds a standard card; `awaiting` runs attacker-fully-then-defender-fully per
  `BTL-BG-070` (Finding 4 — sequential, not simultaneous), advanced only by confirmation rather
  than inferred from fill state.
- `PlaceReinforcementCard` is rejected if the skirmish's standard slot is empty or was filled by
  `PlaceCombatCardFromDeck` (`BTL-BG-080`'s "may not add a reinforcement card from hand to a card
  played from the deck") or already holds a reinforcement (`CBT-BG-130`'s "at most one").
  `UnplaceCombatCard` only targets hand-placed slots — a deck-played card is committed the moment
  it's drawn (Decision 11).
- `BTL-BG-080`'s two restrictions: at most one deck-played card per skirmish, and no hand
  reinforcement may accompany a deck-played card.
- `BTL-BG-120`'s singleton-reinforcement cascade: a deck draw yielding a lone reinforcement
  discards and redraws until a standard appears — engine-driven, no command, per Decision 9.
- **View redaction** (`docs/architecture.md` §6): a placed card is visible to its owner and opaque
  to everyone else until `BTL-BG-150` reveals it. No `revealed` flag — visibility is computed by
  comparing viewer to owner at projection time. `PlayerView` and `EventRedactor` both need this,
  the same pairing M6.8's hand-redaction fix established.

**Exit:** both players fill every skirmish with a legal card set, from hand or deck, freely
revising hand-placed cards before confirming; an opponent's `viewFor` shows counts and backs only;
the singleton cascade resolves without player input.

**As implemented:**

- `state.CombatCardSlot` (`STANDARD`/`REINFORCEMENT`); `state.Skirmish` gained `attackerCards`/
  `defenderCards: CardPlacement` (nested record: `standard`/`reinforcement: Optional<CardId>`,
  `standardFromDeck: boolean`, with the usual `Optional`-via-serialization-proxy pattern) plus a
  `cardsOf(BattleSide)` accessor. The old 2-/3-arg `Skirmish` constructors are kept as convenience
  overloads defaulting both `CardPlacement`s to empty — every M8.2/M8.3 call site (`BattleApplier`,
  three test files) still compiles unchanged.
- Five new commands exactly as planned (`Command.PlaceStandardCard`/`PlaceReinforcementCard`/
  `PlaceCombatCardFromDeck`/`UnplaceCombatCard`/`ConfirmCardPlacement`), plus ten new `Rejection`
  variants (`CardNotStandardCard`/`CardNotReinforcementCard`/`SkirmishAlreadyHasStandardCard`/
  `SkirmishStandardCardMissing`/`SkirmishStandardCardFromDeck`/`SkirmishAlreadyHasReinforcementCard`/
  `CombatCardSlotEmpty`/`CannotUnplaceCardPlayedFromDeck`/`CardPlacementIncomplete`) — `CardNotInHand`
  turned out to already exist (Regrouping's hand-limit discard), reused as-is rather than duplicated.
- Four new events (`Event.StandardCardPlaced`/`ReinforcementCardPlaced`/`CombatCardUnplaced`/
  `CombatCardPlacedFromDeck`), each carrying **both** `player` and `BattleSide side` — a genuinely
  new shape for this milestone group: `Applier` needs `side` to pick `Skirmish.attackerCards` vs.
  `defenderCards`, and `EventRedactor` (which never sees `GameState`, only the event and the
  viewer) needs `player` to judge visibility, and neither is derivable from the other without
  re-deriving a fact `decide` already computed. `CombatCardPlacedFromDeck` bundles the whole
  `BTL-BG-120` singleton-redraw cascade (zero or more discarded reinforcements folded into the
  final `discardPile`, plus any `RCH-BG-080` reshuffle) into one event, mirroring
  `Event.CombatCardsDrawn`'s own "whole draw-plus-reshuffle outcome in one event" shape — no
  per-cascade-iteration event, since nothing else ever needs to observe an intermediate step.
- `BattleDecider`: five new `decide*` methods; `StepFiveCheck`/`currentStepFive` generalized to
  `AwaitedStepCheck`/`currentAwaitedStep(state, order, player, step, rule)` (now parameterized by
  `BattleStep`) so Step 5 and Step 6 share the same "whose turn, right step, right side" helper.
  **`decideConfirmSupport`'s defender-confirm tail changed**: it no longer short-circuits the
  battle — it now just advances to `PLACE_COMBAT_CARDS` and awaits the attacker
  (`Event.BattleSideAwaited(ATTACKER)`), with no order-return tail. The M8.2-vintage temporary
  short-circuit (destroy the defender's units/base in the contested area, `Event.
  BattleShortCircuited`, the deferred `ExecutionDecider.returnOrderAndAdvance` tail) moved forward
  once more, to `decideConfirmCardPlacement`'s own defender-confirm branch — the same "moves
  forward exactly one step every sub-milestone" pattern M8.2→M8.3 already established. **This is
  the one behavior change that ripples backward into already-passing tests** (see below).
- `BattleQuery.hasStandardCard`/`cardPlacementComplete`.
- `BattleApplier`: four new `apply*` methods plus a shared `updateCardPlacement`/
  `withCardRemovedFromHand` pair; `Applier.withHand(Player, PSet<CardId>)` (hand-only mutation, no
  draw-pile/discard-pile touch, unlike `withHandDiscardAndCombatCardDrawPile`).
  `Decider`/`Applier`'s main dispatch switches both extended.
- `RedactedEvent`/`EventRedactor`: the four new events redact to `Optional<CardId>` (present only
  for the viewer who is the event's own `player`) — the milestone's first genuinely hidden battle
  fact, same treatment `CombatCardsDrawn.hand` already gets. `CombatCardPlacedFromDeck`'s
  `discardPile` stays verbatim for everyone (face-up, `BTL-BG-230`).
- `PlayerView` gained `withoutHiddenBattleCards` (redacts the bootstrap/reconnect channel's own
  `Frame.BattleFrame.skirmishes` the same way — the pairing M6.8's hand-redaction fix established:
  event-stream redaction alone isn't enough, the full-state projection needs the same treatment).
  `standardFromDeck` is deliberately **not** blanked — it's a physically observable fact (the
  deck's own count drops), not a hidden one.
- `LegalCommandGenerator`: five new `legal*` methods plus a shared `openAwaitedBattleFrame`/
  `sortedHand` pair, mirroring the M8.3 section's own style (small enumerable spaces: hand × 
  skirmish-index for the two hand-placement commands, filtered by catalog card type first;
  skirmish-index alone for the deck-play; skirmish-index × `CombatCardSlot` for unplace; at most
  one for confirm).

- **Test pass (closing the sub-milestone out):** `BattleDeciderTest` gained 25 new tests — one
  accept path and every distinct reject path per rule ID for each of the five commands
  (`CardNotStandardCard`/`CardNotReinforcementCard`/`SkirmishAlreadyHasStandardCard`/
  `SkirmishStandardCardMissing`/`SkirmishStandardCardFromDeck`/`SkirmishAlreadyHasReinforcementCard`/
  `CombatCardSlotEmpty`/`CannotUnplaceCardPlayedFromDeck`/`CardPlacementIncomplete`, plus the reused
  `CardNotInHand`/`SkirmishIndexOutOfRange`), including `BTL-BG-120`'s singleton-cascade redraw
  (structural set-accounting, mirroring `aDrawThatExhaustsThePileReshufflesTheDiscardPileAndContinuesDrawing`
  since the shuffled outcome isn't practical to hand-compute) and a combined cascade-plus-reshuffle
  case. `BattleApplierTest` gained 4 fold tests. `EventRedactorTest` gained 4 owner-sees/
  opponent-doesn't tests. `GameStateSerializationTest` gained a populated-`CardPlacement` round-trip
  (hand-placed standard+reinforcement on one side, a deck-played standard on the other). `EngineTest`
  gained a new `legalCommands` integration test walking Step 6's full attacker-then-defender cycle
  through the real facade (`Command.PlaceStandardCard`/`PlaceCombatCardFromDeck` offered only to the
  awaited side, replaced by `Command.UnplaceCombatCard`/`ConfirmCardPlacement` once a standard is
  placed, `awaiting` handing off correctly on confirm).
- **The short-circuit's forward move rippled into five pre-existing tests, as expected** (not
  regressions): `BattleDeciderTest`'s old
  `confirmSupportByTheDefenderClosesTheBattleWithTheTemporaryShortCircuit` is now
  `confirmSupportByTheDefenderHandsAwaitingToTheAttackerAndOpensStepSixWithNoTrailingTail`, asserting
  the trimmed `[BattleStepAdvanced(PLACE_COMBAT_CARDS), BattleSideAwaited(ATTACKER)]` tail; the
  short-circuit assertion now lives on a new `decideConfirmCardPlacement` test,
  `confirmCardPlacementByTheDefenderClosesStepSixWithTheTemporaryShortCircuit`.
  `MobilizeDeciderTest`'s walk-through test (renamed
  `confirmingCardPlacementAfterAnEnemyEngagementDestroysTheDefendersBaseToo`) now walks all the way
  through Steps 4–6's real commands, including each side placing and confirming a real catalog
  standard card from hand (a new `playerWithCombatCardsAndHand` fixture helper, since the pre-existing
  `KERRIGAN_CARD_*`/`RAYNOR_CARD_*` draw-pile ids are never catalog-resolved and can't be placed).
  `EngineTest`'s two battle-init golden-replay tests grew the same Step 6 tail. `RuleCoverageReportTest`
  gained `BTL-BG-070`/`080`/`120` (renamed `m3ThroughM84AreImplementedAndTestedAndNothingElseIsYet`);
  `CBT-BG-120`/`130` keep their M8.1 catalog-only citations but now also carry real `decide`/test
  citations.
- `./gradlew verify` is clean (595 tests); rule coverage is 158 implemented/tested (up from 155).

### M8.5 — Step 7: skirmish resolution, values, and targeting

**Goal:** the arithmetic and the killing. The densest sub-milestone, and the one whose tests matter
most.

- `Command.ResolveSkirmish(skirmishIndex)` — `BTL-BG-130`'s "the attacker chooses which skirmish to
  resolve next".
- Sub-step (a), `BTL-BG-150`: reveal every card in the skirmish. `Event.SkirmishCardsRevealed`.
- Sub-step (b), `BTL-BG-160`/`170`/`190`: final attack and health. M8 computes term (1) — major
  values if a card icon matches the front-line unit, else minor (`BTL-BG-170`) — and term (4), the
  support sum, gated by `GVF-BG-060` (a supporting unit contributes only if it can target the
  opposing front-line unit). Terms (2) and (3) are M9's and evaluate to zero here.
  `BTL-BG-180`'s icon match is *computed and carried on the event* for M9 to consume, but nothing
  reads it yet. `BTL-BG-190`'s freeze is why the computed values live on the event rather than
  being recomputed later.
- Reinforcement eligibility, `BTL-BG-090`/`100`/`110`: icon matching against the front-line unit,
  with `matches_support_units` (the specialty support icon) widening the check to supporting units
  per `BTL-BG-100`. Purely structural — no ability text is read.
- Sub-step (c), `BTL-BG-200` + `GVF-BG-030`/`040`/`050`: sufficient strength, then targeting.
  `GVF-BG-040`'s "destroy a supporting unit instead" needs the *defending* controller's choice, so
  it is a real command (`Command.ChooseSplashTarget`-style), not an automatic pick.
- `BTL-BG-230`: cards discard to their owner's discard pile as used.

**Exit:** every skirmish resolves with correct major/minor selection, correct support totals under
`GVF-BG-060`, and correct destruction under all three `GVF-BG-030`/`040`/`050` branches.

**As implemented:**

- New `engine.rules.CombatValueRules` — the first real occupant of the `engine.rules` package
  beyond the `RuleId` registry infrastructure itself (Decision 8: an ordinary predicate/calculator,
  not an effect-system hook, since M8's only caller is `BattleDecider` and M9 is what actually
  needs the extraction point once ~20 real abilities are in hand). `SideValues(majorUsed,
  finalAttack, finalHealth)` implements `BTL-BG-160`/`170`/`180` — `majorUsed` deliberately answers
  both the major/minor selector and the (not-yet-consumed) ability-applicability gate with the same
  one boolean, since the same icon-match test decides both. `TargetOutcome` is a sealed
  `DestroyFrontLine`/`ChooseAmongSupportingUnits(candidates)`/`NoDestruction` implementing
  `GVF-BG-030`/`040`/`050`. `finalValues` folds in `GVF-BG-060`'s gated support total (a supporting
  unit contributes only if it can target the *opposing* front-line unit's type); `reinforcementEligible`
  implements `BTL-BG-090`/`100` (front-line icon match, or `matchesSupportUnits`' widened supporting-unit
  match) and is deliberately never re-invoked once true (`BTL-BG-110`).
- `Frame.BattleFrame` gains its first new field since M8.2: `pendingResolution:
  Optional<Frame.PendingSkirmishResolution>` (`skirmishIndex`, `awaitingChoice: PSet<BattleSide>`) —
  present only mid-resolution of one skirmish while `GVF-BG-040` still owes one or both sides' own
  target choice. A genuine stored cursor (mirrors `SetupFrame.pendingZAxisRoutePlacement`'s own
  precedent for exactly this shape of problem), *not* a general "which skirmish is resolved" ledger:
  that fact is derived instead (`BattleQuery.isSkirmishResolved`/`unresolvedSkirmishIndices` read a
  resolved skirmish's own now-emptied `Skirmish.CardPlacement`, since `Event.SkirmishResolved`
  clears it — no second stored flag needed). A new 8-arg convenience constructor (defaulting
  `pendingResolution` to empty) keeps every M8.2–M8.4 call site that builds a frame without it
  compiling unchanged — only the two new events that actually set or clear it use the full 9-arg
  form. **Superseded** by the post-M9.7 `PendingBattleDecision` consolidation — see
  `docs/plans/m9-combat-cards-keywords-plan.md`'s own "Standalone fixes" entry — which folds this
  field, four more added the same way across M8.6–M9.4, and the telescoping-constructor risk they
  created together into one `Optional<PendingBattleDecision>`.
- Two new commands exactly as planned, `Command.ResolveSkirmish(skirmishIndex)` (attacker-only,
  `BTL-BG-130`) and `Command.ChooseSkirmishTarget(skirmishIndex, target)` (`GVF-BG-040`, whichever
  side `pendingResolution.awaitingChoice` names) — plus five new `Rejection` variants
  (`SkirmishResolutionPending`/`SkirmishAlreadyResolved`/`NoSkirmishTargetChoicePending`/
  `NotAwaitingTargetChoice`/`UnitNotAValidTarget`).
- Three new events. `Event.SkirmishCardsRevealed(skirmishIndex, attacker: SideResult, defender:
  SideResult)` is sub-steps (a)+(b) bundled into one (`BTL-BG-150`'s simultaneous flip and
  `BTL-BG-160`…`190`'s frozen values are one atomic fact, the same "no second producer" reasoning
  CLAUDE.md's event-granularity convention already applies elsewhere); nested `SideResult` mirrors
  `Skirmish.CardPlacement`'s own nested-record precedent rather than fourteen flat fields.
  `Event.SkirmishTargetChoiceAwaited(skirmishIndex, awaiting)` and `Event.SkirmishResolved
  (skirmishIndex)` close out sub-step (c). Since neither `Command`/`Event` interface actually
  extends `Serializable` (only `GameState` and its own nested state types need the
  serialization-proxy treatment), `SideResult`'s `Optional<CardId> reinforcement` field needed no
  proxy at all — a simpler shape than every `Optional`-bearing *state* record in this codebase.
- `BattleDecider`: two new `decide*` methods plus four private helpers (`revealEvent`/`sideResult`/
  `resolveDestruction`/`finalizeSkirmish`, plus a shared `ownSupportingUnits` also used by
  `decideChooseSkirmishTarget`). `resolveDestruction` evaluates both directions of a skirmish in one
  pass, appending an immediate `UnitDestroyed` for whichever side(s) resolve without a choice
  (`GVF-BG-030`/`050`) and collecting the rest into the returned `awaiting` set;
  `decideChooseSkirmishTarget` recomputes candidates fresh via `CombatValueRules.targetOutcome`
  rather than storing them, safe because nothing else touches a skirmish's cards or supporting
  units between `Command.ResolveSkirmish` and this command (and `ownSupportingUnits` already
  filters through `state.units()`, so an already-applied destroy on the *other* side never leaks
  into a stale candidate set). **`decideConfirmCardPlacement`'s defender-confirm tail changed
  again**: it no longer short-circuits the battle at all — it just opens `RESOLVE_SKIRMISHES` with
  no order-return tail, the same shape M8.4 already gave `decideConfirmSupport`. The M8.2-vintage
  temporary short-circuit (`Event.BattleShortCircuited`, the placeholder "attacker automatically
  wins" outcome, the deferred `ExecutionDecider.returnOrderAndAdvance` tail) moved forward a final
  time, into a new private `finalizeSkirmish`, fired only once `BattleQuery.unresolvedSkirmishIndices`
  shows the skirmish just closed was the last one open — still due for wholesale deletion at M8.6.
- `BattleQuery.isSkirmishResolved`/`unresolvedSkirmishIndices` (new, derived-not-stored per above).
- `BattleApplier`: three new `apply*` methods. `applySkirmishCardsRevealed` is a genuine no-op fold
  — `decide` already computed everything the event carries from state `Applier` doesn't need to
  touch again, and no `GameState` field represents "revealed" at all (visibility is a view-projector
  concern derived from `pendingResolution`, not a persisted fact). `applySkirmishTargetChoiceAwaited`
  installs the new `pendingResolution`; `applySkirmishResolved` moves both sides' own placed cards to
  their owner's discard pile (`BTL-BG-230`) via a new `discardSkirmishCards` helper, clears the
  skirmish's own `CardPlacement` back to empty, and clears `pendingResolution`.
  `Decider`/`Applier`'s main dispatch switches both extended.
- `LegalCommandGenerator`: two new `legal*` methods — `legalResolveSkirmishes` tries every
  `BattleQuery.unresolvedSkirmishIndices` entry (small, bounded); `legalChooseSkirmishTargets` tries
  every unit in the pending skirmish's own `supportingUnits()` as a candidate and lets `decide`
  filter, the same "small enumerable pool" shape `legalAssignSupport` already established.
- `PlayerView.withoutHiddenBattleCards`: a skirmish currently named by `pendingResolution` is no
  longer blanked for a non-owning viewer — its cards are already public (`BTL-BG-150`), the same
  fact `EventRedactor` already gives `Event.SkirmishCardsRevealed` (not redacted at all, the mirror
  image of `StandardCardPlaced`'s hidden treatment). Fixing this surfaced a real bug worth flagging
  for its own sake: the method's existing frame-rebuild call was still using the old 8-arg
  constructor, which — now that it silently defaults `pendingResolution` to empty — would have
  dropped a genuinely pending target choice from every redacted view. Caught before it shipped by
  reading the surrounding code rather than trusting the compiler alone (the 8-arg overload compiles
  fine either way); fixed by threading `battleFrame.pendingResolution()` through explicitly.
- **Rule-ID citation self-correction:** the first draft of `CombatValueRules` and its new
  `BattleDecider`/`Event`/`Frame` Javadoc cited rules as bare hyphenated text (`` `GVF-BG-030` ``)
  rather than the typed `RuleId.<CONST>` tokens CLAUDE.md's traceability convention requires and the
  coverage scanner actually greps for — caught during the milestone's own review pass and corrected
  throughout before committing, not left for a follow-up.
- **Test-fixture correction ripple, three distinct causes, five pre-existing tests affected** (the
  same "moved forward" ripple M8.3→M8.4 already produced, now one milestone later):
  1. Two-orders-on-one-planet-stack fixtures must push the order that stays "in progress" *last*
     (`isTopOfStack` reads the tail of the list) — got this backwards in a first draft of the new
     M8.5 tests, producing an `IndexOutOfBoundsException` inside `Decider.resolveObstruction` rather
     than a clean rejection, since the wrong order ended up returned out from under a stack that
     still (incorrectly) held it underneath another.
  2. Making Step 7 combat real means the *attacker's* own front-line unit can now genuinely die too
     (`GVF-BG-030` is symmetric) — unlike the deleted placeholder, which only ever destroyed the
     defender's. `MobilizeDeciderTest`'s walkthrough and both `EngineTest` battle-facade golden
     replays needed an attacker/Kerrigan base added (mirroring the base the defender/Raynor side
     already had) so a real mutual kill doesn't also trigger `RuleId.WIN_BG_080`'s Elimination
     Victory cascade, which none of those tests are about.
  3. `Decider.decide`'s top-level wrapper auto-cascades a trivial Regrouping Phase to completion the
     instant `Event.RegroupingPhaseBegan` is the last order of the Execution Phase (M5.6's own "full
     round runs end to end" precedent) — a single-order fixture reaching M8.5's short-circuit now
     triggers this automatically, where it previously ended cleanly at `RegroupingPhaseBegan` itself
     under M8.2–M8.4's older, earlier-firing short-circuit. Fixed the same way the pre-existing
     `BattleDeciderTest`/`MobilizeDeciderTest` short-circuit fixtures already did: add a second,
     untouched order so the tail is a plain `ExecutionTurnAdvanced` hand-off instead.
  `BattleDeciderTest`'s old `confirmCardPlacementByTheDefenderClosesStepSixWithTheTemporaryShortCircuit`
  is now `confirmCardPlacementByTheDefenderClosesStepSixAndOpensStepSevenWithNoTrailingTail`,
  trimmed to its own one-event tail; the short-circuit assertion now lives on a new
  `resolveSkirmishRevealsCardsDestroysBothMatchedFrontLinesAndClosesTheOnlyRemainingSkirmish`.
  `MobilizeDeciderTest`'s own walkthrough (renamed
  `resolvingTheOnlySkirmishAfterAnEnemyEngagementDestroysTheDefendersBaseToo`) now walks through a
  real `Command.ResolveSkirmish` instead of stopping at `ConfirmCardPlacement`.
- **New test file, a new layered-test tier for this milestone:** `engine.rules.CombatValueRulesTest`
  (12 tests) exercises `CombatValueRules` directly against real catalog unit stats — major/minor
  selection, `GVF-BG-060` support gating (including the one real-catalog case that can't isolate
  "absent support value" from "also incapable of targeting," per Decision 1's own note),
  `BTL-BG-090`/`100`/`110` reinforcement eligibility, and all three `GVF-BG-030`/`040`/`050`
  targeting branches — ahead of `BattleDeciderTest`'s own decide-level integration coverage
  (mirrors the precedent `engine.query.*QueryTest` files already set for pure predicates, not yet
  used inside `engine.rules` before this milestone). `BattleDeciderTest` itself gained 13 new tests:
  five `Command.ResolveSkirmish` rejection paths, the mutual-`GVF-BG-030`-kill accept/finalize path,
  a "battle stays open with a second skirmish still unresolved" path, a `GVF-BG-040`
  pending-target-choice path (also proving `GVF-BG-060`'s support gating end to end through
  `decide`), and `Command.ChooseSkirmishTarget`'s own accept path plus four rejections.
  `GameStateSerializationTest`'s two pre-existing `Frame.BattleFrame` fixtures (built via the full
  8-arg constructor, now 9-arg) needed no change at all — they already relied on the new convenience
  overload keeping the old call sites compiling.
- `./gradlew verify` is clean (620 tests, up from 595); rule coverage is 169 implemented/tested (up
  from 158): `GVF-BG-030`/`040`/`050`, `BTL-BG-090`/`110`/`130`/`150`/`180`/`190`/`200`/`230` are
  newly implemented and tested (`BTL-BG-100`/`160`/`170`/`GVF-BG-060` already had catalog-only
  citations since M8.1 and now also carry real `decide`/test citations).

### M8.6 — Steps 8–9: outcomes, retreats, and closing the battle

**Goal:** the battle ends and control returns to the Execution Phase. Deletes M8.2's short-circuit.

- **Step 8**: auto-skip (`BTL-BG-240` is M9's splash resolution).
- **Step 9** (`BTL-BG-250`): survivors return to the contested area; the outcome is classified.
- The four outcomes, `BTL-BG-260`…`290`: attacker wins (plus the excess-units-over-limit retreat),
  defender wins by survival, mutual destruction, both sides survive (attacker retreats).
  `BTL-BG-290`'s all-Assist exception is M9's and is cited as unreachable in M8.
  **Classification happens in `decide` and rides on the event** — `apply` may not judge an outcome
  (`CLAUDE.md`'s non-negotiable #5).
- Retreats, `BTL-BG-300`/`310`: `Command.Retreat(destination)` to a single friendly or empty area
  on the active planet, or across a transport to an adjacent planet — reusing
  `ConstructionQuery.routeConnectsToPlanet`/`hasOwnTransportOnRoute` verbatim, exactly as M7.2 did.
  `BTL-BG-310` destroys anything that cannot retreat: no eligible area, or the destination's unit
  limit would be exceeded.
- `BTL-BG-320`: the order token leaves the contested area, the `BattleFrame` pops, and the
  underlying `MobilizeFrame` resumes its ordinary turn-advance tail.
- Fold in `BTL-BG-340` here too (Finding 9): every Zerg participant draws 1 Combat card once
  outcomes/retreats are resolved, regardless of which of the four outcomes above occurred.

**Exit:** all four outcomes reachable and correct; retreats work within and across planets; a
resolved battle pops cleanly back into the Execution Phase and the order returns normally.

**As implemented:**

- New `engine.state.BattleOutcome` enum (`ATTACKER_WINS`, `DEFENDER_WINS_BY_SURVIVAL`,
  `MUTUAL_DESTRUCTION`, `BOTH_SURVIVE`), each constant's own doc citing its `BTL-BG-2X0` rule in
  plain text — `BattleDecider.classify()` carries the typed `RuleId.BTL_BG_2X0` citations instead,
  the same split `BattleOutcome`'s sibling enums already use elsewhere in the codebase.
- `Frame.BattleFrame` gains its second cursor field since M8.2: `pendingRetreat:
  Optional<PendingRetreat>` (`side`, `requiredCount`) — a genuine stored cursor for the same reason
  `pendingResolution` (M8.5) is: once `Event.BattleOutcomeDetermined` classifies the outcome,
  nothing else in state records who still owes a retreat or how many units it covers. A new 9-arg
  convenience constructor (defaulting `pendingRetreat` to empty) keeps every M8.2–M8.5 call site
  compiling unchanged, mirroring M8.5's own 8-arg-to-9-arg precedent one field further. **Renamed**
  (not superseded) by the post-M9.7 `PendingBattleDecision` consolidation to
  `PendingBattleDecision.Retreat`, moved off `Frame` entirely — see
  `docs/plans/m9-combat-cards-keywords-plan.md`'s own "Standalone fixes" entry;
  `pendingRetreat` stays the accessor name on `BattleFrame`.
- Three new events replace the deleted `Event.BattleShortCircuited` wholesale:
  `Event.BattleOutcomeDetermined(outcome)` (Step 9's classification, `decide` judges and the event
  just carries the verdict — CLAUDE.md's non-negotiable #5), `Event.RetreatPending(side,
  requiredCount)` (installs `pendingRetreat`), and `Event.BattleConcluded(planet, areaIndex,
  attacker, defender)` (the frame pop, replacing the deleted placeholder's own fold exactly). All
  three are fully public in `EventRedactor`/`RedactedEvent` — a battle's classified outcome and its
  conclusion are never hidden information.
- One new command, `Command.Retreat(units, route, destAreaIndex)` — the destination is either
  `destAreaIndex` of the active planet (`route` empty) or of whichever planet sits on `route`'s far
  end (a new `ConstructionQuery.otherEndOfRoute`, mirroring `routeConnectsToPlanet`'s own
  `NormalRoute`/`ZAxisRoute` switch), reusing `routeConnectsToPlanet`/`hasOwnTransportOnRoute`
  verbatim from `Command.TransportUnit`'s own cross-planet eligibility check, exactly as planned.
  `units` are listed in the priority order the player wants them retreated; as many as fit within
  the destination's own remaining unit-limit capacity retreat (`Event.UnitMoved`), any beyond that
  are destroyed instead (`BTL-BG-310`, `Event.UnitDestroyed`) — all computed in `decide`, `apply`
  only folds the events. Three new `Rejection` variants (`NoRetreatPending`,
  `RetreatUnitCountMismatch`, `RetreatDestinationSameArea`).
- `BattleDecider`: `finalizeSkirmish` (M8.5) now feeds into a new `closeBattle`, which auto-skips
  Step 8 (`BTL-BG-240` stays uncited — M9 scope, the same "skip the step, don't claim the rule"
  treatment `BTL-BG-030` already gets), opens Step 9, classifies the outcome from both sides'
  surviving units in the contested area (a new `survivors`/`classify` pair) and emits
  `BattleOutcomeDetermined`. `requiredRetreatCount` implements `BTL-BG-260`/`290`'s two shapes (the
  attacker's own excess-over-the-area's-printed-limit for `ATTACKER_WINS`, the attacker's full
  survivor count for `BOTH_SURVIVE`, zero for the other two outcomes — the base game never sends the
  defender into a retreat of his own). When a retreat is owed but `hasAnyRetreatDestination` finds
  no legal destination anywhere for the attacker, `closeBattle` force-destroys the required units
  directly instead of ever offering `Command.Retreat` (`BTL-BG-310`'s "no eligible retreat area"
  branch) rather than leaving an unwinnable state open. `decideRetreat` validates step, pending
  cursor, side, exact unit count/ownership, and destination (route-or-same-planet, area range,
  friendly-or-empty, not-the-same-area), then splits the named units by the destination's remaining
  capacity before calling a new `closeBattleFinal`. `closeBattleFinal` threads `Rng` through a new
  `maybeHealingDraw` for the attacker then the defender (`BTL-BG-340`, unconditional — a losing Zerg
  participant still heals) before appending `BattleConcluded` and folding in the ordinary
  order-return/turn-advance tail via `ExecutionDecider.returnOrderAndAdvance`, the tail
  `MobilizeDecider.decidePassMobilizeStep` has deferred since M8.3.
- `BattleApplier`: `applyBattleShortCircuited` is deleted; `applyBattleOutcomeDetermined` is a
  genuine no-op fold (mirrors `applySkirmishCardsRevealed`'s own precedent — `decide` already
  computed everything from state `apply` doesn't need to touch again), `applyRetreatPending`
  installs `pendingRetreat`, and `applyBattleConcluded` pops the frame exactly as the deleted
  placeholder's fold did.
- `LegalCommandGenerator.legalRetreats`: every `pending.requiredCount()`-sized combination of the
  retreat-owing side's own units in the contested area (small by construction — bounded by the
  area's own printed unit limit plus at most `MOB-BG-090`'s +2, never large enough to need
  Finding 8's "don't enumerate a factorial space" treatment), cross-producted against every
  candidate destination (every other same-planet area, or every area reachable via a player's own
  transport route) and tried through `Decider.decide` — the same "small enumerable pool, let decide
  filter" shape `legalAssignSupport`/`legalChooseSkirmishTargets` already established.
- **Correctness finding: battles never destroy bases.** The deleted M8.2 placeholder had bluntly
  destroyed the defender's base as part of every short-circuited battle — plausible-looking, since
  the physical game *does* eventually remove a losing player's base from a contested area, but
  `REGR-BG-020` does that at Regrouping Phase Step 1 (destroy a base if its area contains enemy
  presence), not during Mobilize's battle itself. Real M8.6 combat correctly leaves both sides'
  bases standing through the battle; `MobilizeDeciderTest`'s own walkthrough fixture (renamed
  `resolvingTheOnlySkirmishAfterAnEnemyEngagementLeavesTheDefendersBaseUntouched`) was rewritten to
  assert the defender's base survives, replacing its old (incorrect, stub-era) assertion that it
  didn't.
- **Bug found and fixed during implementation: the Healing draw's discard-pile blind spot.**
  `maybeHealingDraw` initially read `state.players()`'s discard pile directly — but at the point
  `closeBattle` runs, the just-finalized skirmish's own placed cards are only pending discard in the
  in-flight `events` list (`Event.SkirmishResolved`'s own fold, not yet applied), not yet reflected
  in `state`. A reshuffle-eligible draw against an apparently-empty discard pile threw
  `IndexOutOfBoundsException` the first time a Zerg participant's own healing draw needed to
  reshuffle from a pile that, in truth, was about to gain a card in the very same fold. Fixed by
  threading `attackerPendingDiscard`/`defenderPendingDiscard` (`PSet<CardId>`, computed from the
  just-resolved skirmish's own `Skirmish.CardPlacement` by a new `placedCards` helper) through
  `closeBattle`/`closeBattleFinal`/`maybeHealingDraw` explicitly, folding them onto a temporary
  "effective" `Player` object's discard pile before drawing — deliberately a direct `new
  Player(...)` canonical-constructor call rather than reaching for any `Applier` helper, preserving
  the `decide`/`apply` package boundary (`decide` never mutates real state; this is a throwaway
  local value used only to compute what the real draw will see once `SkirmishResolved` actually
  folds).
- **Test-fixture invariant, surfaced by two new retreat tests:** `ExecutionApplier.removeOrderToken`
  pops a planet's order stack by blind LIFO position (`existingStack.minus(existingStack.size() -
  1)`), not by id match — whichever order is being "returned" must genuinely be the last-appended
  entry in that planet's own stack. A first draft of the new `Command.Retreat` test fixtures added a
  second order *after* `ORDER`, silently corrupting the stack (`ORDER` ended up buried underneath
  instead of on top) and producing an `IndexOutOfBoundsException` deep in
  `Decider.resolveObstruction` rather than a clean assertion failure — the same class of fixture bug
  M8.5's own "As implemented" note already flagged once. Fixed by adding any other order *before*
  `ORDER` in every retreat-flow test that needs the order-return tail to fire at all (pure-rejection
  tests never reach that code path and need no orders).
- **Real-catalog-vs-test-fixture discovery:** a `chooseSkirmishTargetDestroysTheChosenCandidateAndAwaitsTheAttackersMandatoryRetreat`
  test originally assumed no legal retreat destination existed, reasoning from the test fixture's
  own `.planet(PLANET, 2)` builder call (which only affects `Planet` depletion-tracking state, not
  area count) — but every area-limit legality check reads `catalog.planets()` instead, and the real
  catalog `PlanetDef` for Pridewater has `areaCount = 3`. Rewritten to exercise the real two-call
  `RetreatPending` → `Command.Retreat` flow instead of the wrong force-destroy branch.
- A new `resolveSkirmishDestroysOnlyTheAttackersFrontLineAndClosesOutADefenderSurvivalWin` test
  closes out `BattleDeciderTest`'s own outcome coverage: `TERRAN_STANDARD_3`'s major (5, 5) survives
  the attacker's major-4 Zergling attack by exactly one point of health while still meeting the
  Zergling's own major-5 health, the one card pairing among the real catalog's printed Terran
  Combat-card values that isolates `BTL-BG-270` (`DEFENDER_WINS_BY_SURVIVAL`) cleanly from
  `BTL-BG-280` (`MUTUAL_DESTRUCTION`, already covered by the Step 7 matched-pairing test).
- `./gradlew verify` is clean (634 tests, up from 620); rule coverage is 178 implemented/tested (up
  from 169): `BTL-BG-250`/`260`/`270`/`280`/`290`/`300`/`310`/`320`/`340` are newly implemented and
  tested (`BTL-BG-330` already had both since M8.2; `BTL-BG-240` stays deliberately uncited, M9
  scope).

### M8.7 — Integration, property tests, golden replay, and doc corrections

**Goal:** M8's real exit criterion (Decision 10), plus the documentation debt this milestone
uncovered.

- **Golden replay:** a full round — `GameState.newGame` bootstrap, Planning, Execution including a
  real resolved battle, Regrouping — folded from a recorded command log to a known final state.
- **`legalCommands` property tests** across every battle step: every offered command is accepted,
  every accepted command was offered, and state stays serializable-and-reloadable after each.
- **Multi-battle round:** two different players each resolve a battle in the same round, proving
  order-token handling (`BTL-BG-020`/`320`) and back-to-back `BattleFrame` lifecycles.
- **Doc corrections:** `docs/architecture.md` §5's commit/reveal paragraph and §4 principle 3's
  id-earning clause (Decision 7); §5's `awaiting: Side` → `BattleSide` (Finding 5);
  `docs/implementation-plan.md`'s M8/M9 bullets and the "bet 3 born at M8" note (Decision 8).
- `./gradlew ruleCoverage` confirms every M8-scoped rule ID has both an implementation and a test
  citation.

**Exit:** M8 is done.

**As implemented:**

- **Doc corrections were already clean.** Both `docs/architecture.md` edits (Decision 7's §5
  commit/reveal correction and its §4 principle 3 id-earning clause, Finding 5's `awaiting:
  BattleSide`) and `docs/implementation-plan.md`'s M8/M9 re-split (Decision 8's "bet 3 born at
  M9" note) had already landed during M8's own planning pass, ahead of M8.2 — this sub-milestone
  found nothing left to correct in either file.
- **Four rule IDs were true by construction since earlier sub-milestones but never actually
  cited:** `CBT-BG-010` (a battle's own attacker/defender trigger — the non-empty branch of
  `BattleDecider#battleInitEvents`), `CBT-BG-020` ("a battle consists of one or more skirmishes" —
  `Frame.BattleFrame#skirmishes`), `CBT-BG-030` (the end-of-battle definition
  `BattleDecider#classify`'s four concrete outcomes implement), and `BTL-BG-140` (the
  reveal/compare/destroy three-sub-step shape spanning `decideResolveSkirmish`/
  `decideChooseSkirmishTarget`). Each got a `RuleId.<CONST>` Javadoc citation at its real home in
  `BattleDecider`/`Frame`, plus a matching test-side citation — the coverage scanner counts
  Javadoc tokens the same as code, so no behavior changed, only traceability.
- **Golden replay** (`EngineTest.aFullRoundWithARealResolvedBattleAndAMandatoryRetreatFolds
  ThroughRegroupingIntoTheNextPlanningPhase`): a full round — Planning's eight placements,
  Execution including a genuinely resolved battle (Kerrigan's Ultralisk vs. Raynor's
  Battlecruiser, engineered so neither's final attack reaches the other's final health —
  `BattleOutcome.BOTH_SURVIVE` — forcing `BTL-BG-290`'s mandatory full retreat, the one outcome
  branch no earlier sub-milestone's tests had driven through the real facade), Regrouping —
  through the real facade alone, folding straight into the next round's `Frame.PlanningFrame`
  with no further commands (nobody drew an Event card; Kerrigan's two Zerg Healing draws land her
  hand exactly at the six-card limit, not over it) — mirroring `aBuildOrderPurchasesAModuleThen
  FoundsABaseAcrossItsSubSteps`'s own "the whole cascade needs zero further commands" shape.
- **Multi-battle round** (`EngineTest.twoDifferentPlayersEachResolveABattleInTheSameRoundThrough
  TheEngineFacade`): Kerrigan attacks Raynor on one planet, then (after the turn hands off)
  Raynor attacks Kerrigan back on another, both battles using the same proven mutual-destruction
  combat-card combo with the roles reversed — proving `BTL-BG-020`/`320`'s token placement and
  removal across two independent `Frame.BattleFrame` lifecycles in the same round, with the
  second battle's own conclusion (the round's last order) cascading straight into the next
  Planning Phase.
- **`legalCommands` coverage of the two steps no earlier sub-milestone's `EngineTest` had reached
  through the facade:** `legalCommandsOffersChooseSkirmishTargetThenRetreatAcrossStepsSevenAndNine`
  reuses `BattleDeciderTest`'s own proven Guardian-vs-Wraith-plus-Marine fixture (a front-line
  that can only reach a supporting unit, `GVF-BG-040`) to prove `Command.ChooseSkirmishTarget` is
  offered only to the defender naming the one legal candidate, and that the resulting
  `BattleOutcome.BOTH_SURVIVE` then offers `Command.Retreat` only to the attacker into a real
  friendly-or-empty destination — closing the last real gap `legalCommandsOffersPairSkirmish
  AndConfirmArrangementDuringStepFour`/`...CardPlacementCommandsGatedByTheAwaitedSideDuringStepSix`
  (M8.3/M8.4) left open at Steps 7 and 9.
- No production behavior changed beyond the four new `RuleId` citations — M8.7 is purely the
  integration/traceability layer the milestone always promised. `./gradlew verify` is clean (641
  tests, up from 634); rule coverage is 182 implemented/tested (up from 178).

---

## Suggested execution order

M8.1 is a hard prerequisite for everything. Its input data (`docs/data/units.csv`, the card value
columns in `docs/data/*.ods`) is all in hand, so nothing external gates the milestone.
M8.2 must precede M8.3–M8.6, which are strictly sequential (each step's state is the next step's
input). M8.7 closes out.

```
M8.1  ──►  M8.2  ──►  M8.3  ──►  M8.4  ──►  M8.5  ──►  M8.6  ──►  M8.7
(data)     (frame)    (form)     (cards)    (resolve)  (outcome)  (integrate)
```

The one parallelizable seam: M8.1's card-value transcription is independent of its unit-stat
transcription, so the two halves can land in either order or in parallel.

---

## Verification (applies to every sub-milestone when implemented)

Per `CLAUDE.md`'s standing conventions:

1. **Unit tests per rule ID** against `Decider.decide` — the completeness backbone. Every rule in
   the inventory above gets at least one accept-path and one reject-path test.
2. **`legalCommands` property tests** — every offered command accepted, every accepted command
   offered, state serializable after each.
3. **Golden replay** — recorded command log folds to a known final state.
4. **`Applier.apply` fold tests** — given a state and an event, the exact expected next state,
   independent of whether `decide` would ever produce that event.
5. **Serialization round-trip** for every new state shape in the milestone that introduces it —
   `BattleFrame`, `Skirmish`, `BattleStep`, `BattleSide`, and every changed `CardDef`/`UnitDef`.
6. **BG/BW gating** — handlers consult `Ruleset`; no base-game assumption is hard-coded.
7. **`./gradlew verify` clean**, with both success and failure paths of anything that gates
   exercised (a test that should fail must actually fail).

## Standalone fixes

### `Decider`'s cascade seam generalized into one auto-transition loop (after M8.7)

A gap discovered while auditing `BattleDecider` for the same "did a leaf forget to call the shared
close-out" bug class M8.3's own Finding 7 had already flagged once (the deleted M8.2 stub): as
Steps 6–9 each got real commands across M8.4–M8.6, the "battle just concluded, return the order and
advance the turn" logic had to migrate leaf-to-leaf, and by M8.7 four independent call sites —
`decideConfirmCardPlacement`'s zero-skirmish branch, `finalizeSkirmish` (itself reached from both
`decideResolveSkirmish` and `decideChooseSkirmishTarget`), and `decideRetreat` — each independently
reached `closeBattle`/`closeBattleFinal` inline. `Decider.decide` had the matching shape on the
cross-cutting side: a fixed 4-stage pipeline (`resolveElimination → resolveObstruction →
resolveRegroupingCascade → resolveTrailingSetupCascade`), plus `ExecutionDecider
.returnOrderAndAdvance` called inline by five separate leaves across three files. Both were
instances of the same underlying problem `docs/architecture.md §3.1` had already named and reserved
a seam for (`react(state)`, "deliberately not built yet") but never actually built.

Resolved by generalizing that seam project-wide: `Decider.runAutoTransitions`/`fireAutoTransition`
— a single fixed-point loop over a pure router keyed on the flow stack's top frame, checking
elimination first every iteration against a fixed pre-command reference state — replaces the four
named pipeline stages, and `BattleDecider.autoTransition` (two arms: outcome determination once
every skirmish is resolved — vacuously true for a zero-skirmish undefended area too, removing
`decideConfirmCardPlacement`'s own special case for it — and conclusion once nothing is pending)
replaces the four leaf-owned call sites. `ExecutionDecider.returnOrderAndAdvance` is deleted
entirely: every terminal leaf (Research/empty-Build in `ExecutionDecider`, `BuildDecider`'s
step-closing branch, `MobilizeDecider`'s no-battle branch, `BattleDecider`'s battle-conclusion)
now emits only a bare `Event.OrderReturned` and stops; `Decider.closeOrderTail` supplies the
turn-advance-or-phase-end tail uniformly, on the very next loop iteration, once the order is
genuinely gone from `state.orders()` — a state shape `ExecutionApplier.applyOrderReturned` already
left safely stale (it never itself cleared `Frame.ExecutionFrame.revealed`; only the tail event
does), so no new `Event`/`Applier` fold was needed anywhere in this refactor.

Two correctness subtleties surfaced only once the design was actually traced against the test
suite, both fixed before landing: (1) elimination has to be checked on **every** loop iteration,
not once before or after the loop — `WIN_BG_100`'s forced-discard branch needs a same-command
elimination (e.g. a voluntary destroy command zeroing out the *current* player) to be visible to
`resolveObstruction` within the same `decide` call, and a single pre-loop check (the naively
"obvious" position) also silently stopped seeing eliminations `BattleDecider`'s own forced-
retreat-destruction produces mid-loop — a real, previously-latent gap (no test had ever exercised
`closeBattle`'s "no eligible retreat destination" branch at all) that this reordering closes as a
byproduct. (2) The pre-dispatch seam (needed only for `SetupDecider.resolveAutoSteps`, since a
fresh `GameState.newGame` bootstrap has no prior command to have produced its first state) must
stay narrowly Setup-scoped, not the full generalized loop: running every arm pre-dispatch too
eagerly resolved hand-built test fixtures that deliberately sit mid-cascade (e.g. a `BattleFrame`
with every skirmish already resolved, built to isolate one Step-7/9 rule in isolation) out from
under the very command the test means to exercise against them, before that command was ever
dispatched.

`./gradlew verify` stayed clean throughout (638 tests, one new — `BattleDeciderTest`'s
`confirmCardPlacementByTheDefenderOverAGenuinelyEmptySkirmishListClosesTheBattleWithNoRetreat`,
closing the coverage gap the deleted zero-skirmish special case left behind); rule coverage is
unchanged (182/182) — a pure internal restructuring, no rule behavior changed, no new `RuleId`
citations. See `docs/architecture.md §3.1` for the seam's own updated description.

### The owner's draw-pile order leak (order-blinding, post-M8.7)

Live client work (`ui-console`) surfaced a per-player-visibility gap none of the milestone
tests had caught: `PlayerView` (via `withoutHiddenCards`) passed the **viewer's own**
`combatCardDrawPile` through verbatim — an *ordered* `PVector` naming every future draw —
and `EventRedactor` did the same on the owner branches of `FactionDecksSplit`/
`StartingHandDrawn`/`CombatCardsDrawn`. Owner-only was the right *visibility* call (M6.8),
but order is future randomness, the exact leak class M6.3 closed for `state.rng()`/
`state.eventDeck()`. The pile's *composition* is legitimately owner-derivable in the physical
game (printed pool minus everything seen), so the fix preserves content and destroys order:
`PlayerView.orderBlinded(pile)` re-sorts a copy by `CardId.index`, applied in the view's own
projection and shared by the redactor's three owner branches. No wire-shape change (the codec
and the wire manifest are untouched). Two new tests
(`PlayerViewTest.ownDrawPileKeepsItsContentButLosesItsOrder`,
`EventRedactorTest.ownDrawPileInEventsIsOrderBlinded`) pin the behavior.

Landed alongside: test repairs for the standalone fixture correction `a579299` (permanent
MINERAL resource capacity 2 → 4 in `CatalogFixtures`), which had left
`CatalogExporterTest`'s golden file and two query-test expectations
(`ResourcePaymentQueryTest.aPermanentResourceMayNeverBeForceMined`,
`WinQueryTest.totalResourcesSumsOwnedCardCapacitiesPlusPermanentResources`) asserting the old
capacity.

### Draw-pile composition hidden entirely, count-only (supersedes order-blinding, post-M8.7)

A follow-up request tightened the fix above further: order-blinding still handed a face-down
pile's *composition* to its own owner, on the theory (borrowed from the physical game) that it's
derivable from the printed faction pool minus everything already seen. The user rejected that for
the digital engine — a hidden pile should read as opaque even to its owner, exactly like
`state.eventDeck()` already does; a client should see a count and nothing else. This supersedes,
not just extends, the order-blinding fix: `PlayerView.orderBlinded` is deleted, and both
`combatCardDrawPile` and `technologyDeck` (a face-down pile that had never gotten the order-leak
fix at all, since a `PSet` carries no order to begin with, but still leaked full composition) are
now blanked to empty for **every** player in `PlayerView`, including the viewer's own — not just
non-viewers, as `withoutHiddenCards` did before M6.8's own hand-redaction precedent. Two new
uniform fields, `combatCardDrawPileSizes`/`technologyDeckSizes` (`PMap<PlayerId, Integer>`, one
entry per player, viewer included — unlike `handSizes`, which omits the viewer's own since his hand
stays visible in full), carry the opaque count replacement.

The same tightening applies to the wire event shapes: `RedactedEvent.FactionDecksSplit`/
`StartingHandDrawn`/`CombatCardsDrawn`/`CombatCardPlacedFromDeck` drop their owner-gated
`PSet<CardId>`/`PVector<CardId>` pile fields in favor of a plain `int` size — public to *every*
viewer uniformly, not just the pile's owner, since a count is not sensitive information (the same
"opponents' hands as counts" precedent `handSizes` already sets). `hand` and a battle's placed
`standardCard` are unaffected — both are genuinely different from a face-down draw pile (a hand is
held, a placed card is a single revealed-later fact) and keep their existing owner-only redaction.
`docs/data/wire-manifest.json` was regenerated (`WireManifestTest`'s drift alarm caught the four
changed record shapes); dependent clients (`ui-console`) need the same field-shape update.

Event cards were checked against the same standard and found already consistent: `state.eventDeck()`
was already blanked to empty with only `eventDeckSize` surviving (M6.3), a player's own
`DrawnUnread` cards were already opaque counts even to their own holder (`drawnEventCardCounts`,
stricter than a Combat/Technology pile ever was), and `Revealed` cards are the hand-equivalent (a
player's own already-read cards) and correctly keep full identity for their owner. No change
needed there.

Tests: `PlayerViewTest.ownDrawPileKeepsItsContentButLosesItsOrder` is replaced by
`ownDrawPileAndTechnologyDeckAreHiddenEntirelyButTheirSizeIsExposed`;
`opponentHandAndDecksAreRedactedButOwnHandStaysVisible` gained size-field assertions.
`EventRedactorTest.ownDrawPileInEventsIsOrderBlinded` is deleted outright (no more order to blind);
`combatCardsDrawnHidesHandAndDrawPileFromEveryoneButTheDrawingPlayer`,
`combatCardPlacedFromDeckHidesTheStandardCardButNotTheDiscardPile`,
`factionDecksSplitIsFullOnlyForTheOwnerHimself`, and `startingHandDrawnIsFullOnlyForTheOwnerHimself`
are renamed and rewritten for the new size-is-public/identity-is-never-exposed shape. `./gradlew
verify` is clean (643 tests); rule coverage unchanged (182/182) — a pure redaction tightening, no
rule behavior changed, no new `RuleId` citations.
