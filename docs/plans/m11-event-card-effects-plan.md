# M11 Event-card effects plan — detailed record

The last hole in base-game feature-completeness (`docs/implementation-plan.md`'s own M10 exit
criterion): every printed Event card design gets its actual mechanical text, replacing the inert
no-op `Event.EventCardExecuted` has been since M5.5. `RegroupingDecider`'s own Step 8 flow
(`RuleId.REGR_BG_140`…`170`) is real and tested; only the content of "resolve its effect" was ever
missing. Once this lands, **the base game is genuinely feature-complete** — no milestone after this
touches base-game scope again before Brood War (M12).

Unlike M8/M9/M10, this milestone adds no rule IDs to `docs/rules.md` beyond one narrow gap (below)
— `docs/rules.md §"Scope of this pass"` explicitly excludes "individual Combat/Technology/
Leadership card texts" as component data, and Event cards are the same kind of component. M9's
`KEY-BG-*` prefix is not a counterexample: those IDs capture the rulebook's own generic keyword
*glossary* entries (Cloaking, Cancel, Assist, ...), each referenced by many cards, not per-card
texts. Event cards have no such glossary in `docs/rules.md` today except the "Strategy" mutual-
exclusion clause, which **is** a generic, printed-eight-times rule and earns the one new ID this
milestone adds (Finding 4, below). Everything else is authored the same way M9 authored Combat/
Technology-card `Ability` data: hand-transcribed typed data cited back to `EventCardDef.cardText`,
with `RuleId` citations only where a card's effect touches an *already-ID'd* generic rule (resource
depletion, unit/area limits, resource spending, the endgame check, ...).

---

## Confirmed scope boundary

**In scope:** all 37 real Event-card designs in `CatalogFixtures.STAGE_I_EVENT_CARDS`/
`STAGE_II_EVENT_CARDS`/`STAGE_III_EVENT_CARDS` (Finding 1 below reconciles this count against
`docs/implementation-plan.md`'s "39"), split across six sub-milestones by mechanism family
(Decision 4):

- **M11.1** — battle-modifier cards (4 designs): Advanced Reconnaissance, Flawless Defense Plan,
  Flawless Attack Plan, Retreat.
- **M11.2** — the Strategy family (8 designs) and its mutual-exclusion rule.
- **M11.3** — unit-gift cards (5 designs): Scouting Party, Air Support, Invasion Preparation,
  Reinforcements, Flagship.
- **M11.4** — resource/transport/galaxy cards (8 designs): Emergency Rerouting, Navigation Error,
  Refinery Bombardement, Refinery Sabotage, Rich Vein, Stellar Maelstrom, Materials Shortage,
  Surprise Assault.
- **M11.5** — purchase cards (4 designs): Base Construction, Technological Advance, Brilliant
  Engineering, Technological Breakthrough.
- **M11.6** — Planning-phase cards, meta/cross-player/recursive cards, and close-out (8 designs):
  Preemptive Action, Unexpected Action, Saboteur, Informant, Accelerated Progress, Stalling Tactic,
  The End Draws Near, Double Time.

4 + 8 + 5 + 8 + 4 + 8 = 37.

Also in scope, per the answered questions above: **Navigation Error's runtime galaxy-topology
mutation** (Decision 2 — no carve-out) and **the full cross-player/recursive family** — Saboteur,
Informant, Accelerated Progress, Progressive Strategy's own Regrouping-start draw (Decision 3 — a
single reentrant "resolve one Event card for player X" helper, not a special-cased one-off per
recursive card).

**Out of scope:**

- **All `-BW-` rules** — M12, per the standing BG/BW convention. Nothing in the 70-card base-game
  Event deck is Brood-War-specific, so this milestone adds no new `Ruleset.broodWar()` gates of its
  own; existing gates (e.g. around Setup) are untouched.
- **`VAR-BG-*`/`VAR-BW-*` variant flags** (Galactic Conquest, Team Play) — M13. Team Play's own
  Event-card wrinkles (if any) are that milestone's problem, not this one's.
- **Leadership cards** (Brood War, `LEAD-BW-*`) — a different card family entirely, M12 scope.

---

## Full Event-card inventory (verbatim, by mechanism family)

Source: `CatalogFixtures.STAGE_I_EVENT_CARDS`/`STAGE_II_EVENT_CARDS`/`STAGE_III_EVENT_CARDS`
(transcribed from `docs/data/event_cards.ods` at M6.10). `count` is the number of physical copies
in that stage's deck; `keep` is `keepInPlayArea`. Two typos in the shipped source text
(`Refinery Bombardement`, `paprtially`/`chose`/`friendy`) are preserved verbatim — not this
milestone's concern to correct, same treatment M9's own transcription gave existing typos.

### M11.1 — Battle-modifier cards

- **Advanced Reconnaissance** (Stage I, ×2, keep) — "Discard at the start of a battle: Your
  opponent must play his Combat cards first in the battle, and he must place them all faceup."
- **Flawless Defense Plan** (Stage I, ×2, keep) — "Discard at the start of a battle: In this
  battle, you gain +2 health in each skirmish."
- **Flawless Attack Plan** (Stage II, ×2, keep) — "Discard at the start of a battle: In this
  battle, you gain +2 attack in each skirmish."
- **Retreat** (Stage I ×2 **and** Stage II ×2, keep — the one design reprinted across two stages,
  4 physical copies total) — "Discard at the start of a battle: The battle is canceled and no
  cards are drawn. Move all of your units from the area into one friendly or empty area on the
  same planet. Units in excess of the unit limit are destroyed."

### M11.2 — The Strategy family

Every design below opens with "Strategy Place in your play area." and closes with "You must
discard this card if you execute another Strategy Event card." (a few say "event" lowercase — the
same clause either way).

- **Aggressive Strategy** (Stage I, ×2) — "Your Combat card hand limit is increased by 1. In
  addition, you may draw 1 additional Combat card each time you start a battle."
- **Defensive Strategy** (Stage I, ×2) — "Whenever an opponent starts a battle against you, you
  may draw 2 additional Combat cards."
- **Versatile Strategy** (Stage I, ×2) — "You may execute 2 Event cards during each future
  Regrouping Phase (instead of 1)."
- **Adaptive Strategy** (Stage II, ×1) — "When playing a Combat card directly from your deck, you
  may draw 2, look at them, and choose 1 to play and 1 to discard."
- **Industrial Strategy** (Stage II, ×1) — "At the start of each Regrouping Phase: You may spend 1
  mineral and 1 gas to gain 1 conquest point."
- **Progressive Strategy** (Stage II, ×2) — "At the start of each Regrouping Phase: You may draw
  the top card of the Event deck."
- **Specialized Strategy** (Stage II, ×1) — "At the start of each Regrouping Phase: Choose up to 2
  Combat cards from your discard pile or deck and add them to your hand."
- **Unconventional Strategy** (Stage III, ×1) — "You may use each of your special orders each
  Planning Phase (no matter how many R&D modules you have)."

### M11.3 — Unit-gift cards

- **Scouting Party** (Stage I, ×2) — "Immediately gain the following units in one friendly or
  empty area. 2 free Marines OR 2 free Zerglings OR 1 free Zealot."
- **Air Support** (Stage II, ×2) — "Immediately gain the following units in one friendly or empty
  area. 1 free Wraith OR 1 free Mutalisk OR 1 free Scout"
- **Invasion Preparation** (Stage II, ×2) — "Immediately gain 1 free transport in each of two
  different navigation routes OR Gain 1 free Wraith, Scout, or Mutalisk in one friendly area."
- **Reinforcements** (Stage II, ×2) — "Immediately gain the following units in one friendly or
  empty area. 1 free Marine and 1 free Siege Tank OR 1 free Hydralisk and 1 free Ultralisk OR 1
  free Zealot and 1 free Reaver"
- **Flagship** (Stage III, ×2) — "Immediately gain the following units in one friendly or empty
  area. 1 free Battlecruiser OR 1 free Guardian and 1 free Scourge OR 1 free Carrier"

### M11.4 — Resource/transport/galaxy cards

- **Emergency Rerouting** (Stage I, ×2) — "Move up to 2 of your transports to any other navigation
  routes OR Gain 1 free transport on any navigation route."
- **Navigation Error** (Stage I, ×2) — "Choose either end of any z-axis navigation route. Switch
  its location with either end of any other z-axis navigation route. Transports on these routes
  move as well. Both ends of a z-axis navigation route may never connect to the same planet."
- **Refinery Bombardement** (Stage I, ×2) — "Choose one resource-providing area. If the resource
  is partially depleted, deplete it. If the resource is undepleted, partially deplete it."
- **Refinery Sabotage** (Stage II, ×2) — "Choose up to two resource-providing areas. In each of the
  areas, if the resource is partially depleted, deplete it. If the resource is undepleted,
  partially deplete it."
- **Rich Vein** (Stage II, ×2) — "Immediately gain 2 free workers and place them in your Worker
  Pool area. You may then remove a partially depleted token from one resource of your choice. (If
  you do, also flip the corresponding Resource card faceup.)"
- **Stellar Maelstrom** (Stage II, ×2) — "Immediately choose one navigation route. Any transports
  in the navigation route are destroyed."
- **Materials Shortage** (Stage III, ×1) — "Choose up to three resource-providing areas. In each of
  the areas, if the resource is paprtially depleted, deplete it. If the resource is undepleted,
  partially deplete it."
- **Surprise Assault** (Stage III, ×2) — "Immediately choose one area. You may move up to two of
  your units from the chose area to one empty or friendy area on any planet. Units in excess of
  the unit limit are destroyed."

### M11.5 — Purchase cards

- **Base Construction** (Stage I, ×2) — "Immediately purchase one building or module at a discount
  of 1 resource."
- **Technological Advance** (Stage I, ×2) — "Immediately purchase the technology of your choice at
  a discount of 1 resource. You may choose to add one of the purchased cards directly to your
  hand. Then shuffle your discard pile into your Combat deck."
- **Brilliant Engineering** (Stage II, ×1) — "Immediately receive one free building or module."
- **Technological Breakthrough** (Stage III, ×2) — "Immediately receive the technology of your
  choice for free. You may choose to add any of the newly gained Technology cards directly into
  your hand. Then shuffle your discard pile into your Combat deck."

### M11.6 — Planning-phase, meta/cross-player/recursive cards, and close-out

- **Preemptive Action** (Stage I, ×1, keep) — "Discard at the start of the Planning Phase: Place
  one of your orders on any planet (according to normal placement rules). You will still place 4
  more orders during this planning phase."
- **Unexpected Action** (Stage II, ×1, keep) — "Discard at the end of the Planning Phase: Place one
  of your orders on any planet (according to normal placement rules). This will be the fifth order
  you place this phase."
- **Saboteur** (Stage II, ×2) — "Choose one Event card in an opponent's play area and discard it
  from play."
- **Informant** (Stage III, ×2) — "Immediately take one Event card that is in an opponent's play
  area and execute it (place it in your play area instead)."
- **Accelerated Progress** (Stage III, ×2) — "Draw the top card of the Event deck and immediately
  execute it."
- **Stalling Tactic** (Stage III, ×3) — "Gain 1 conquest point and shuffle this card back into the
  Event card deck."
- **The End Draws Near** (Stage III, ×3, `EventCardKind.END_DRAWS_NEAR`) — "You must immediately
  execute this card and place it into the common play area. You may either gain 1 conquest point
  OR execute another Event card. If two or more The End Draws Near cards are in the common play
  area at the end of the Play Event Cards step, the game ends."
- **Double Time** (Stage III, ×2, keep) — "Immediately before executing one of your orders: You
  may discard this card to remove all of your workers from your Resource cards and place them in
  your Worker Pool area."

---

## Codebase findings that drove the design

### Finding 1 — the real count is 37 designs, not 39

`docs/implementation-plan.md`'s M11 section says "the 39 Event-card designs." The actual data
(`CatalogFixtures`, transcribed from the user's own `docs/data/event_cards.ods` at M6.10) has 38
`EventCardSpec` entries — 13 Stage I + 15 Stage II + 10 Stage III — but one name, **Retreat**,
appears twice (once in each of Stage I and Stage II) as the same design reprinted across two
stages, identical text both times. That leaves **37 unique designs**. `docs/implementation-plan.md`
will get its own one-line correction as part of this milestone's close-out; nothing here should
guess at why "39" was originally written (most likely a manual miscount before the real data
arrived at M6.10, since the sentence predates that milestone).

### Finding 2 — `Ability`/`HookRegistry` is combat/Mobilize-scoped end to end; most cards don't fit it

Every one of `HookPoint`'s 12 values (`engine/effect/HookPoint.java`) fires from inside a battle or
a Mobilize order's Move Units step. Every `Ability` variant (`engine/catalog/Ability.java`)
expresses a combat-value/keyword modifier — a bonus, a capability strip, a card-return rule — none
of them carry an interactive per-command player choice (which area, which unit, which resource
card). The 33 non-battle-modifier designs above (M11.2–M11.6) are one-shot actions requiring
exactly that kind of choice, the same shape `Command.BuildUnit`/`Command.PurchaseTechnology`
already have — not a value-pipeline modifier. Forcing them through new `HookPoint`s would mean
inventing `Ability` variants that somehow carry command-shaped interactivity, which the hierarchy
was never designed for (confirmed by Decision 1's hybrid split, below).

The 4 M11.1 designs, by contrast, fit the *existing* combat seams cleanly:

- **Flawless Defense/Attack Plan** ("discard at the start of a battle: gain a bonus") is the same
  shape as Observers/Scanner Sweep/Consume (`BTL-BG-030`, M9.5) — a start-of-battle choice resolved
  through `Command.UseStartOfBattleAbility`/`PassStartOfBattleAbilities`'s existing attacker-then-
  defender turn cycle (`BattleDecider.closeStartOfBattleTurn`). The bonus itself is `Ability.Gain`
  applied for the whole battle, the same shape `Frame.BattleFrame.battleWideDetector` already gives
  Observers/Scanner Sweep's own whole-battle grant — no new `HookPoint` needed, just a new `Ability`
  source (an Event card, not a Technology card) feeding the same start-of-battle turn cycle.
- **Retreat** ("discard at the start of a battle: cancel the battle") is the same turn cycle's
  first genuine full-battle-cancellation option — nothing currently short-circuits a battle before
  Step 3's Combat-card draw, so this is new branch logic in `BattleDecider.battleInitEvents`'s
  Step 2 window, not a new hook point.
- **Advanced Reconnaissance** ("opponent must play Combat cards first, face-up") is
  `HookPoint.CARD_PLAY_CONSTRAINTS` itself — declared by M9.1's own hook catalogue, cited nowhere
  in the codebase since (confirmed: zero references to `CARD_PLAY_CONSTRAINTS` outside
  `HookPoint.java` itself). This card is that hook point's first real consumer, gating Step 6's
  existing attacker-then-defender ordering (`BTL-BG-070`/`080`) and forcing face-up placement
  rather than the ordinary face-down default.

### Finding 3 — the flow machine already has the right shape for every new trigger point M11 needs

- **Start of a battle** — M9.5's Step 2 turn cycle (above) already exists; M11.1 only adds new
  `Ability` sources into it.
- **Start of each Regrouping Phase** — five of the eight Strategy cards (Industrial/Progressive/
  Specialized Strategy, plus Aggressive/Defensive Strategy's own always-on modifiers) trigger here.
  `RegroupingDecider`'s Step 1–7 automatic cascade (`docs/architecture.md §3.1`'s
  `runAutoTransitions`) is the right seam to extend: one more automatically-implied fact per
  Strategy-holding player, folded in before Step 8's existing reveal cascade, mirroring how Step 1's
  destroy/lose/gain/retrieve cascade already folds in multiple players' facts in sequence.
- **Start/end of the Planning Phase** — Preemptive Action/Unexpected Action need a genuinely new
  trigger point `PlanningDecider` has never had (every other Planning-phase fact is either the
  five-order cap itself or a per-command check) — a small, contained addition: a per-player check
  at Planning-phase-open (mirrors Setup/Regrouping's own phase-open cascades) and at the moment
  every player has finished placing (already a derivable condition, `PlanningFrame.pending`).
- **Immediately before executing an order** — Double Time is the one design that needs a trigger
  `ExecutionDecider` has never had (a hook between "order revealed" and "order committed to
  execution"). Contained to one new optional command offered at that exact point, gated on holding
  the card.

No new `Frame` variant is needed for any of these — each is a small addition to an existing
decider's own automatic-cascade or turn-cycle logic, the same "extend, don't reinvent" pattern
`docs/architecture.md §3.1`'s `runAutoTransitions` was built to support.

### Finding 4 — the Strategy mutual-exclusion clause is the one genuine rules-text gap

`docs/rules.md §"Scope of this pass"` excludes "individual Combat/Technology/Leadership card
texts" as component data — Event cards get the same treatment, which is why this milestone adds no
`EVCD-BG-*`/similar prefix for the 37 designs' own effects (Finding 1's "39" correction aside).
But the Strategy family's closing clause ("You must discard this card if you execute another
Strategy Event card") is printed identically on all 8 designs — a generic, glossary-shaped rule
`docs/rules.md` has no ID for today (confirmed: no hit for "strategy" in `docs/rules.md` outside a
`_Tip:_` reader aid and an unrelated Brood War card-removal table). This earns exactly one new ID,
gap-numbered into the existing `REGR` sequence: `REGR-BG-145` ("A Strategy Event card in a player's
play area is discarded the moment that player executes a second Strategy Event card — 145`, between
`REGR-BG-140` and `REGR-BG-150`). `RuleId.java` is regenerated via `RuleIdSourceGenerator` once this
line lands, per the standing convention.

### Finding 5 — the state model already has almost everything M11 needs; the gaps are narrow and named

- **Resource depletion** (Refinery Bombardement/Sabotage, Materials Shortage): `Depletion`
  (`NONE`/`PARTIALLY_DEPLETED`/`FULLY_DEPLETED`) and its step-up logic already exist
  (`ResourcePaymentApplier.withDepletion`, M1/M5) — these three cards just choose which area(s) to
  step up, no new state shape.
- **Navigation routes and transports** (Navigation Error, Emergency Rerouting, Stellar Maelstrom):
  `NavigationRoute` is already a top-level `RouteId`-keyed `GameState` entity (not embedded in
  `Planet`), and `Transport(TransportId, RouteId)` is a thin id+location record — moving a
  transport is just replacing its `route` field. Galaxy adjacency/orientation is derived from route
  endpoints on every read, never cached (an M6 standalone fix specifically corrected this from a
  stored-orientation design) — so Navigation Error's runtime endpoint swap needs no cache
  invalidation anywhere else in the engine. This is the finding behind Decision 2's "include it,
  it's tractable."
- **Cross-player play-area visibility** (Saboteur/Informant): `EventCardLocation.InPlayArea
  (PlayerId owner)` already names the owner; `PlayerView`/`EventRedactor` already treat
  `InPlayArea` cards as fully public (`EventCardLocation`'s own Javadoc: "Fully public — revealing
  these cards is the whole point of this rule" describes `EventCardsDiscardedUnexecuted`, and
  `InPlayArea` cards are visible by the same reasoning — a played Strategy/kept card sits face-up
  on the table). So Saboteur/Informant need no new visibility plumbing, only new cross-player
  command legality (a command whose `player` is not the card's own owner).
- **What's missing, narrowly:** (a) a way for an `EventCardId` to move *back into* `GameState
  .eventDeck()` from a resolved location (Stalling Tactic) — today's `EventCardLocation` sealed
  interface only models "not in the deck"; re-entering the deck is a `GameState.eventCards` map
  removal plus an `eventDeck` insertion-and-shuffle, the same shape a Combat-deck reshuffle already
  has, just for a different deck; (b) a genuinely new `RegroupingFrame` pending-choice cursor for
  any card whose resolution needs more than one command (the same "worth a stored cursor" bar
  `Frame.BattleFrame.pendingResolution`/`pendingCloakWithdrawal` already met at M8.5/M9.4).

### Finding 6 — recursive execution needs one reentrant helper, not four special cases

Accelerated Progress ("draw the top card of the Event deck and immediately execute it"), Informant
("take an opponent's card and execute it"), and Progressive Strategy's own "draw the top card of
the Event deck" at Regrouping-start all bottom out in the same primitive: **resolve one concrete
`EventCardId` for a given player, right now**, which itself may draw/reveal a further card (an
Accelerated Progress drawn by a Progressive Strategy trigger; an Informant-stolen card that happens
to be another Informant), or may turn out to be a mandatory "The End Draws Near" (`REGR-BG-160`'s
existing "must be played" rule applies regardless of *how* the player came to hold it). One shared
`EventCardDecider` helper — call it `resolveCard(state, catalog, player, card)` — returns the
events for executing exactly one card and is called both from the ordinary Step 8 turn cycle and
from every recursive trigger, so nesting is a property of the call graph, not a hand-rolled
per-card special case. A dedicated test exercises at least one genuine nesting chain (e.g.
Accelerated Progress drawing a second Accelerated Progress) to prove the recursion actually
terminates and folds correctly, rather than assuming it from the shared-helper shape alone.

---

## Decisions locked in

**1. Hybrid architecture split (confirmed with the user).** `Ability`/`HookRegistry` is reused only
for the 4 M11.1 battle-modifier designs, wired into M9.5's existing start-of-battle turn cycle and
the still-unconsumed `CARD_PLAY_CONSTRAINTS` hook point — no new `HookPoint` values. The other 33
designs get a new sealed `engine.catalog.EventCardEffect` hierarchy (the same "typed data, hand-
authored, no code escape hatch" reasoning `Ability` was built on — `CatalogExporter` still can't
export a Java handler) dispatched by a new `EventCardDecider`/`EventCardApplier` pair (this pair
didn't actually land until a post-M11.2 revision — see "Post-M11.2 architecture revision," below,
`EventCardApplier` in the end rejected as unnecessary), reusing
existing commands/queries wherever a card's effect is genuinely the same action a player could
already take (`Command.PurchaseBuildingOrModule`/`PurchaseTechnology` with a discount/free flag —
the exact M10.4 `useSpecialDiscount` pattern — for the M11.5 purchase cards; `Command.MoveUnit`/
`TransportUnit`-shaped logic for Surprise Assault/Emergency Rerouting). Persistent Strategy
modifiers (hand limit, order-count gating, per-Regrouping event-card-execution count) are read as
direct queries against a player's `InPlayArea` Event cards at the exact existing check site
(`Catalog.combatCardHandLimit`'s call site, `SPO-BG-020`'s R&D-count gate, `EventCardTurnQuery
.mandatoryCards`'s sibling), never through the hook system — they are numeric overrides of an
existing rule, not new dispatched behavior.

**2. Navigation Error is in scope, unmodified (confirmed with the user).** Finding 5's derived-not-
stored adjacency model makes the runtime endpoint swap contained: a new `Event
.NavigationRouteEndpointsSwapped` mutates the two `NavigationRoute.ZAxisRoute` records directly (plus
moving any transports on either route, per the card's own text), and the "never connect the same
planet twice" constraint is checked in `decide` the same way every other placement legality is.

**3. The full cross-player/recursive family is in scope, generalized (confirmed with the user).**
One reentrant `EventCardDecider.resolveCard` helper (Finding 6) backs Accelerated Progress,
Informant, and Progressive Strategy's own draw — proven by a nesting test, not assumed safe.

**4. Sub-milestones are grouped by mechanism family, matching M9/M10's own granularity (confirmed
with the user).** M11.1 (battle modifiers) → M11.2 (Strategy) → M11.3 (unit gifts) → M11.4
(resource/transport/galaxy) → M11.5 (purchases) → M11.6 (Planning-phase + meta/cross-player/
recursive + close-out), in that order — battle modifiers first because M9.5's turn cycle already
exists and needs the least new infrastructure; Strategy second because M11.3–M11.6's own per-card
effects don't depend on it; purchases late because they're the most mechanically similar to
already-shipped M10 flows and carry the least risk; the recursive/meta family and close-out last
because Informant/Accelerated Progress can reach into every other family's own resolution path
(an Informant-stolen card could be *any* of the other 36 designs) and should only be built once
those paths are proven.

**5. One new `RuleId`: `REGR_BG_145`** (Finding 4) for the Strategy mutual-exclusion clause — added
to `docs/rules.md`, regenerated into `RuleId.java` via `RuleIdSourceGenerator` before M11.1 starts
(every sub-milestone cites it wherever a Strategy card's own discard-on-conflict fires, even though
the trigger condition itself is first authored in M11.2).

**6. `EventCardDef` gains two new fields: `strategy: boolean` and `effects: PVector<EventCardEffect>`.**
`strategy` mirrors `keepInPlayArea`'s own flat-boolean shape (every Strategy card already sets
`keepInPlayArea = true`, so `strategy` is a second, independent boolean rather than a third
`EventCardKind` value — a Strategy card's Step 8 discard-or-keep behavior is ordinary `NORMAL`;
only the *later*, cross-Regrouping discard-on-conflict is special). `effects` mirrors `CardDef`'s
own `abilities` field exactly — authored per design, empty for the 4 M11.1 designs (which carry
`Ability` data instead, on a synthetic per-card `CardDef`-shaped wrapper or directly referenced from
`EventCardDef` — exact shape is an M11.1 implementation call, not pinned here).

**7. Stalling Tactic's "shuffle this card back into the Event card deck" reuses the Combat-deck
reshuffle shape (`RCH-BG-080`), applied to `GameState.eventDeck` instead.** A new `Event
.EventCardShuffledBackIntoDeck` removes the card from `GameState.eventCards` (it becomes, again, "a
card in the deck," which per `docs/architecture.md §4`'s "Event Card" section carries no `EventCard`
entry at all) and reinserts its id into `eventDeck` at a `Rng`-drawn shuffled position — the same
`Rng`-consumption discipline every other reshuffle already follows.

**8. A new `RegroupingFrame` pending-choice cursor is added only when a design's own resolution
needs more than one command.** Most of the 33 non-battle-modifier designs resolve in a single
`decide` call once their one choice is known (an area, a unit, a resource card, a route) — these
need no new cursor, the same "derive, don't store" bar every other milestone has held to. Designs
whose printed text is genuinely a sequence of choices (e.g. Rich Vein's mandatory gain followed by
an optional undeplete) still resolve in one command via an `Optional` field on that command, the
same shape `Command.BuildUnit`'s `destroys` field already uses — a new stored `Frame` cursor is
reserved for a design that turns out to need a genuine cross-command pause (expected candidate:
none of the 33 confirmed yet; if M11.3–M11.6's own implementation passes find one, it follows
`Frame.BattleFrame.pendingResolution`'s own precedent, not a new ad hoc shape).

---

## Sub-milestone breakdown

### M11.1 — Battle-modifier cards

**Goal:** Advanced Reconnaissance, Flawless Defense Plan, Flawless Attack Plan, Retreat.

- Wire `HookPoint.CARD_PLAY_CONSTRAINTS` for real (Advanced Reconnaissance): Step 6's attacker-then-
  defender card-placement order and face-down default both become conditional on whether the
  opponent holds an active Advanced Reconnaissance grant.
- Extend M9.5's start-of-battle turn cycle (`Command.UseStartOfBattleAbility`/
  `PassStartOfBattleAbilities`) with two new options: playing Flawless Defense/Attack Plan (an
  `Ability.Gain` applied battle-wide, the same shape Observers'/Scanner Sweep's whole-battle grant
  already uses) and playing Retreat (a new battle-cancellation branch — no order token returned to
  unused status, matching `BTL-BG-030`'s own framing of "a start-of-battle choice," but the battle
  itself never opens Step 3).
- All four designs are "discard at the start of a battle" cards held in a player's play area since
  a prior Regrouping Phase — `Command.UseStartOfBattleAbility`'s existing `CardId ability` field
  already generalizes over Technology-card and Event-card sources; confirm this holds without a
  signature change, or widen it minimally if not.

**Exit:** a battle where the attacker plays Advanced Reconnaissance and the defender plays Flawless
Defense Plan resolves correctly end to end; a Retreat cancels a battle before any card is drawn,
with excess-unit destruction on the retreat destination proven by a dedicated test.

**As implemented.** Shipped close to plan, with two corrections the implementation pass surfaced:

- **`Command.UseStartOfBattleAbility`'s `CardId ability` field does *not* generalize over Event
  cards** (Finding above hedged this as "confirm... or widen it minimally if not" — it needed
  widening). `CardId`/`EventCardId` are distinct record types, not a shared marker interface, so
  two new commands were added instead: `Command.UseEventCardStartOfBattleAbility(player, order,
  EventCardId card)` (Advanced Reconnaissance/Flawless Defense Plan/Flawless Attack Plan — one
  shape covers all three, none needing further player-chosen data) and
  `Command.UseRetreatEventCard(player, order, EventCardId card, int destAreaIndex)` (Retreat's own
  destination choice). Both close Step 2 through the existing `closeStartOfBattleTurn`/
  `concludeBattle` tails unchanged, so `BTL-BG-030`'s "one ability per player per battle" cap is
  inherited for free rather than re-implemented.
- **Flawless Defense/Attack Plan are not `Ability.Gain`** — a new `Ability.GrantsBattleWideBonus(int
  attackBonus, int healthBonus)` was authored instead, classified `HookPoint.COMPUTE_VALUES` the
  same as `Gain`, but sourced from a new `Frame.BattleFrame.battleWideBonus` (a
  `PMap<BattleSide, Ability.GrantsBattleWideBonus>`) rather than a card placed in any one skirmish —
  `Gain`'s own per-skirmish-card shape doesn't carry a "which side, for the whole battle" scope.
  `ValuePipeline.applyAdditiveBonuses` needed a second branch to actually consume it — the first
  implementation of the whole-battle grant silently no-opped until a dedicated `ResolveSkirmish`
  test caught it (`resolveSkirmishAppliesFlawlessDefensePlansWholeBattleHealthBonusToTheGrantedSideOnly`),
  the kind of bug the layered-test convention exists to catch. Advanced Reconnaissance similarly
  got its own `Ability.ForcesOpponentCardsFirstFaceUp()` and Retreat its own
  `Ability.CancelsBattleBeforeCombatCardsDrawn()` — all three new `Ability` variants live on
  `EventCardDef`'s own new `PVector<Ability> abilities` field (Decision 6's open question,
  resolved: a direct field, not a synthetic `CardDef` wrapper).
- **Advanced Reconnaissance's own lasting effect** — forcing the opponent to place Combat cards
  first and face-up for the rest of the battle — is tracked via a second new `Frame.BattleFrame`
  field, `Optional<BattleSide> mustPlayCardsFirstFaceUp`, read back at the Step 5→6 transition
  (`BattleDecider.decideConfirmSupport`'s own tail, previously hardcoded to open Step 6 awaiting
  the attacker) and at the Step 6 confirm handoff (`decideConfirmCardPlacement`, previously
  hardcoded "attacker confirms first"). Both were generalized to "whichever side
  `mustPlayCardsFirstFaceUp` names, defaulting to the attacker" rather than special-cased. The
  face-up fact itself is a new `boolean faceUp` field on `Event.StandardCardPlaced`/
  `ReinforcementCardPlaced`/`CombatCardPlacedFromDeck` — `decide` computes it
  (`BattleDecider.mustPlayFaceUp`), and `EventRedactor` reveals the card to every viewer once it's
  `true`, the same "decide computes the fact, the event carries it" seam every other redaction
  decision already follows (no new state read inside `EventRedactor`, which takes no `GameState`
  parameter by design).
- **`REGR-BG-145`** (Decision 5) was added to `docs/rules.md`/`RuleId.java` as planned, ahead of any
  citation — it stays in the coverage dashboard's "unimplemented" bucket until M11.2 actually
  gates a Strategy card's discard-on-conflict with it.
- Golden-file fallout handled in the same pass: `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped
  24→25 (`EventCardDef.abilities` is reflection-exported), `catalog.golden.json` and
  `docs/data/wire-manifest.json` regenerated, and the two hardcoded rule-count tests
  (`RulesReferenceTest`, `RuleCoverageReportTest`) bumped 349→350.

### M11.2 — The Strategy family

**Goal:** all 8 Strategy designs and the mutual-exclusion rule (`RuleId.REGR_BG_145`).

- `EventCardDef.strategy` (Decision 6); the discard-on-conflict check fires wherever a Strategy
  card is newly placed into a player's play area (Step 8's own `Event.EventCardExecuted`, plus
  Informant's cross-player variant in M11.6) — a new `Event.StrategyCardSuperseded` when it fires.
- Aggressive Strategy/Defensive Strategy: read directly at `Catalog.combatCardHandLimit`'s call
  site and at Step 3's Combat-card-draw call site respectively — a per-player override, not a hook.
- Versatile Strategy: `EventCardTurnQuery`'s own per-Regrouping execution count gains a Strategy-
  aware override (2 instead of 1).
- Industrial/Progressive/Specialized Strategy: a new automatic Regrouping-phase-open cascade step
  (Finding 3) offering each Strategy-holder's own choice before Step 1's existing cascade.
- Adaptive Strategy: gates `Command.PlaceCombatCardFromDeck`'s existing draw-from-deck path with an
  optional draw-2-choose-1 sub-choice.
- Unconventional Strategy: a direct override at `SPO-BG-020`'s own R&D-module-count gate.

**Exit:** a golden replay carries two Strategy cards through the same player's play area, proving
the older one is discarded the instant the second is executed; each of the 8 designs' own modifier
is proven by a direct `Decider.decide` test against the exact rule it overrides.

**As implemented.** Shipped close to plan, standing up the `EventCardEffect` sealed hierarchy
(Decision 1's "other 33 designs" typed-data vocabulary) a milestone earlier than that decision's own
prose implied, since the 8 Strategy designs needed it immediately — `IncreasesCombatCardHandLimit`,
`GrantsBonusCombatCardDrawWhenStartingBattle`/`WhenBattledAgainst`,
`IncreasesEventCardsExecutedPerRegroupingPhase`, `OffersDrawTwoChooseOneFromDeck`,
`OffersConquestPointForResourceCostAtRegroupingOpen`, `OffersEventCardDrawAtRegroupingOpen`,
`OffersCombatCardRecoveryAtRegroupingOpen`, `IgnoresResearchModuleCapForSpecialOrders` — read via
new `EventCardTurnQuery` accessors (`activeStrategyCard`/`activeStrategyEffects`,
`combatCardHandLimit`, `eventCardExecutionLimit`, `bonusCombatCardDraw`), never through
`engine.effect.HookRegistry`, exactly as Decision 1 specified. A few corrections and one genuine
scope call the implementation pass surfaced:

- **`Command.PlayEventCard`'s shape changed** from a single `EventCardId card` to `PVector<EventCardId>
  cards` (a secondary single-card constructor keeps every pre-M11.2 call site compiling unchanged).
  Versatile Strategy's "execute 2 instead of 1" is resolved as *one command naming up to the limit's
  many cards*, not a cross-command pause — avoids inventing a new stored turn-counter, and reuses the
  exact precedent the mandatory "The End Draws Near" case already established (multiple cards
  resolved together in one command). `EventCardTurnQuery.eventCardExecutionLimit` is read once,
  against the *pre*-command state, so a player can't bootstrap his own Versatile Strategy card's
  bonus into the very same command that first plays it.
- **`REGR-BG-145`'s own discard-on-conflict** is folded card-by-card inside `decidePlayEventCard`'s
  execution loop (via a local `Applier.apply` fold between cards), not as a single end-of-command
  pass — needed so two Strategy cards named in the very same multi-card command still supersede each
  other correctly, in order.
- **Industrial/Progressive/Specialized Strategy's "at the start of each Regrouping Phase" choice**
  needed a genuinely new pause the plan's own Finding 3 anticipated but didn't fully specify the
  shape of: `Frame.RegroupingFrame` gained a second roster field, `pendingStrategyChoices`
  (`PSet<PlayerId>`, mirroring `owesDiscard`'s own shape), populated by `decide` the instant `Event.
  RegroupingPhaseBegan` fires (both of `Decider`'s own construction sites) and read back by
  `Decider.resolveRegroupingCascade`'s own trigger condition — Steps 1–7's automatic cascade now also
  requires `pendingStrategyChoices.isEmpty()`, so the common case (nobody holds one of the three
  cards) is unaffected, and a holder's own pending choice genuinely blocks the round from advancing
  until `Command.UseIndustrialStrategy`/`UseProgressiveStrategy`/`UseSpecializedStrategy`/
  `DeclineStrategyChoice` resolves it (`Event.StrategyChoiceResolved` closes the roster entry, either
  alone or trailing whichever specific event fired). `Event.RegroupingPhaseBegan` itself gained the
  `pendingStrategyChoices` field to carry the roster atomically with the frame's own creation (a
  no-arg convenience constructor keeps every pre-M11.2 call site compiling unchanged).
- **Adaptive Strategy's "draw 2, look at them, choose 1" is a genuine two-command pause**, not a
  single-command choice — the player can't declare a preference about two cards he hasn't seen yet in
  the same command that reveals them via `Rng`. `Frame.BattleFrame` gained `pendingAdaptiveDraw`
  (`Optional<AdaptiveStrategyDraw>`, a new small state record: `side`, `skirmishIndex`, and the two
  candidates), set by the new `Command.UseAdaptiveStrategy`/`Event.AdaptiveStrategyCardsDrawn` (the
  same singleton reinforcement-skip cascade `Command.PlaceCombatCardFromDeck` already uses, run
  twice) and cleared by `Command.ChooseAdaptiveStrategyCard`/`Event.AdaptiveStrategyCardChosen`,
  which places the chosen candidate and discards the other (always publicly visible once discarded,
  `BTL-BG-230`). Scoped to the ordinary Step 6 placement path only — not offered for a Cancel
  replacement (`KEY-BG-050`), since Adaptive Strategy's own printed text is "when playing a Combat
  card directly from your deck," the ordinary action, not a Hallucination reissue.
- **`BattleDecider.drawCombatCardsForBattle`/`closeStartOfBattleTurn`/`decidePassStartOfBattleAbilities`
  all gained a `Catalog catalog` parameter** (none previously needed one) so Aggressive/Defensive
  Strategy's own bonus draw counts could be read via `EventCardTurnQuery` at the Step 3 draw call
  site — threaded through every call site, including the three pre-existing `BattleDeciderTest`
  driver-level tests.
- **`EventCardTurnQuery.combatCardHandLimit`** replaces every direct `Catalog.combatCardHandLimit()
  .get(race)` call site Aggressive Strategy's own bonus needs to reach (`RegroupingDecider`'s Step 9
  assessment and discard handling, `LegalCommandGenerator`'s own canonical discard offer) — Setup's
  initial hand deal (`SetupDecider`) is untouched, since no Strategy card can be in play yet.
- Golden-file fallout handled in the same pass: `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped
  26→27 (`EventCardDef.strategy`/`effects` are reflection-exported), `catalog.golden.json` and
  `docs/data/wire-manifest.json` regenerated, and `RuleCoverageReportTest`'s hardcoded rule set
  gained `"REGR-BG-145"` (243 of 350 rules now implemented and tested).

### Post-M11.2 architecture revision — Decision 1, extracting `EventCardDecider`

After M11.2 shipped, a user review of the resulting code (not a test failure, not a coverage gap)
flagged that Decision 1's "other 33 designs get a new `EventCardDecider`/`EventCardApplier` pair"
never actually happened: M11.1/M11.2's own `decide` logic landed directly inside `RegroupingDecider`
(≈10 methods: the four `UseXStrategy`/`DeclineStrategyChoice` deciders, `decidePlayEventCard`/
`decideDeclineEventCards`, their shared preconditions, `strategyChoiceRoster`) and `BattleDecider`
(the four M11.1/M11.2 battle-triggered commands). With 25 more designs still ahead in M11.3–M11.6,
nearly all of them resolving through Step 8's turn cycle the same way, the concern was that this
would keep compounding — `RegroupingDecider` accumulating Event-card content until "what does this
file do" gets genuinely muddy, the same failure mode `Ability`/`HookRegistry` was built at M9 to
avoid for Combat/Technology cards.

Re-evaluating found two genuinely different kinds of code had been conflated under "lives in the
triggering phase's decider":

- **Turn-cycle wiring** — recognizing a pending choice is owed, folding the result back into that
  phase's own cascade (`RegroupingDecider.resolveRegroupingCascade`'s `pendingStrategyChoices` gate,
  `BattleDecider.closeStartOfBattleTurn`). This is genuinely phase-shaped (Finding 3's reasoning
  still holds) and correctly stays where it is.
- **Effect resolution** — "what Industrial Strategy actually does," "what Retreat actually does."
  This is Event-card domain logic that only *happens* to trigger from a phase's cascade; it doesn't
  touch that phase's own rules at all.

The fix: a new `EventCardDecider` (`engine.reduce.decider`, package-private, mirroring every other
phase `*Decider`'s own shape) now owns every Event-card command's effect-resolution `decide` logic
that RegroupingDecider used to carry — moved verbatim, no behavior change (rule-coverage stayed at
243/243 tested before and after): `strategyChoiceRoster`, `decideUseIndustrialStrategy`/
`decideUseProgressiveStrategy`/`decideUseSpecializedStrategy`/`decideDeclineStrategyChoice` and
their shared `strategyChoicePrecondition`/`activeEffectOfType`, `decidePlayEventCard`/
`decideDeclineEventCards` and their shared `step8Precondition`. `RegroupingDecider` keeps only the
cascade/turn-cycle machinery those methods used to sit beside. `Decider.dispatch`'s switch and its
two `Event.RegroupingPhaseBegan` construction sites were repointed accordingly; no `Command`/
`Event`/`Rejection` shape changed, so no `docs/api-reference.md`/golden-file update was needed.

**`BattleDecider`'s four M11.1/M11.2 battle-triggered commands were deliberately left in place** —
this is a real, evaluated boundary, not an oversight matching the Regrouping side. Every one of
them (`decideUseEventCardStartOfBattleAbility`/`decideUseRetreatEventCard`/`decideUseAdaptiveStrategy`/
`decideChooseAdaptiveStrategyCard`) closes out through `closeStartOfBattleTurn`/`concludeBattle`/
`currentAwaitedStep`/`currentCardPlacementContext` — private helpers `BattleDecider` uses pervasively
for its own non-Event-card commands too (support assignment, card placement, retreats), not helpers
incidentally shared with Event cards. Extracting these four would mean loosening several private
members (including a private sealed `AwaitedStepCheck` interface) purely so a sibling file could
reach them, spreading one turn-cycle's own protocol across two files for zero real coupling
reduction — worse for readability, not better. It's also a closed, one-time cost: nothing in
M11.3–M11.6 adds another battle-triggered design, so `BattleDecider`'s Event-card surface area stops
growing here, unlike `RegroupingDecider`'s. `EventCardApplier` was considered and rejected: the
`apply`-side Event-card code already scattered across `RegroupingApplier`/`BattleApplier` is
mechanical field-installs with no judgment calls (`CLAUDE.md`'s own "apply is a mechanical fold"
property), so there's no analogous "domain logic living somewhere it doesn't belong" problem to fix
there — moving it would be reorganization for its own sake, the over-engineering `CLAUDE.md`'s
top-level guidance already warns against.

**Going forward:** M11.3–M11.6's own new Event-card commands land in `EventCardDecider` from the
start, not in `RegroupingDecider`/`PlanningDecider`/`ExecutionDecider` — those phase deciders should
only ever gain a thin trigger point (a precondition check, a call out to `EventCardDecider`, folding
the returned events into their own cascade), the same shape Preemptive/Unexpected Action's Planning-
phase triggers and Double Time's pre-order-execution trigger (M11.6) should follow when they land.

### M11.3 — Unit-gift cards

**Goal:** Scouting Party, Air Support, Invasion Preparation, Reinforcements, Flagship.

- A shared `EventCardEffect.GainUnits(PVector<UnitGiftOption> options)` record (Decision 1's "one
  record per shared shape" reasoning) where `UnitGiftOption` is a small list of `(UnitDefId,
  count)` pairs — one option per printed "OR" branch. `Command.ResolveEventCard`-shaped choice
  names the chosen option and the destination area, reusing `UNIT-BG-010`'s existing area-limit
  check (`ConstructionQuery.unitCountInArea`) verbatim — a gifted unit is not exempt from the
  ordinary area cap.
- Invasion Preparation's own "OR gain a transport in each of two routes" branch needs a
  `TransportGiftOption` alternative inside the same option list, or a second `EventCardEffect`
  variant if the shapes don't unify cleanly — a real implementation call, not pinned here.

**Exit:** each of the 5 designs' own unit/transport gift resolves into a legal destination area,
rejected if the area is already full; a golden replay exercises at least one multi-unit gift
(Reinforcements) and confirms both units land atomically.

**As implemented.** Shipped close to plan, landing in the post-M11.2 `EventCardDecider` from the
start (per that revision's own "going forward" note) rather than `RegroupingDecider`:

- **`EventCardEffect.GainUnits(PVector<UnitGiftOption> options)`** shipped as planned —
  `UnitGiftOption(PVector<UnitGift> units)`/`UnitGift(UnitDefId unit, int count)` (new top-level
  `engine.catalog` records, sibling to `EventCardEffect`, mirroring `GainCondition`'s own precedent
  rather than nesting inside `EventCardEffect`) bundle a branch's unit type/count line(s) together
  so a two-unit-type branch (Reinforcements/Flagship) still lands atomically. Invasion
  Preparation's own "OR gain a transport" branch resolved to the plan's second option, a distinct
  `EventCardEffect.GainUnitsOrTransports(PVector<UnitGiftOption> unitOptions, int
  transportRouteCount)` — the unit/transport shapes didn't unify cleanly enough to share one
  record without an awkward `Optional` field.
- **The player's choice travels on `Command.PlayEventCard` itself, not a separate `ResolveEventCard`
  command** — the plan's own hedge ("a real implementation call, not pinned here") resolved toward
  Decision 8's "resolve in one command" bar: since a unit-gift card's *execution* and its *gift* are
  the same rule-evaluation instant (`EventCardExecuted`'s own resultLocation and the gift's
  destination are decided together), splitting them into two commands would need a new stored
  `Frame` pause for zero benefit. `Command.PlayEventCard` gained a `Map<EventCardId,
  EventCardResolution> resolutions` field (keyed by card, so a Versatile-Strategy-boosted two-card
  command can carry two different resolutions at once) plus a new `(PlayerId, EventCardId,
  EventCardResolution)` convenience constructor; the two pre-M11.3 constructors now default
  `resolutions` to `Map.of()`. New sealed `engine.command.EventCardResolution`:
  `GainUnitsChoice(int optionIndex, PlanetId planet, int areaIndex)` (all 5 designs' own unit
  branch) and `GainTransportsChoice(PSet<RouteId> routes)` (Invasion Preparation's transport
  branch).
- **Two new events, both trailing `EventCardExecuted` in the same command, both fully public:**
  `Event.UnitsGrantedByEventCard(PlayerId player, EventCardId card, PSet<UnitId> units, PlanetId
  planet, int areaIndex)` and `Event.TransportsGrantedByEventCard(PlayerId player, EventCardId
  card, Map<TransportId,RouteId> transportRoutes)` — the latter pairs each minted `TransportId`
  with its own route directly (mirroring `Event.StartingForcesPlaced#unitAreas`'s own "decide
  mints, apply installs" pairing) rather than two parallel collections, closing off a
  positional-mismatch risk a `PSet<TransportId>` + separate `PVector<RouteId>` shape would have
  invited. Both fold through new `RegroupingApplier` methods (`applyUnitsGrantedByEventCard`/
  `applyTransportsGrantedByEventCard`) — mechanical installs, no `EventCardApplier` needed, matching
  the post-M11.2 revision's own reasoning for leaving `apply`-side Event-card code where it already
  sits.
- **Destination legality reuses `BuildDecider`'s own checks verbatim, not new ones:**
  `ConstructionQuery.isFriendlyOrEmptyArea`/`unitCountInArea` plus the generic `Rejection
  .AreaOccupiedByEnemy`/`AreaUnitLimitExceeded` (both already `(PlanetId, int, RuleId)`-shaped,
  reusable outside Build) for the unit branch; `ConstructionQuery.hasOwnTransportOnRoute` plus the
  generic `Rejection.TransportAlreadyOnRoute` (citing `RuleId.BLD_BG_100`, which — despite its
  `BLD` prefix — is the standing "at most one transport per route" rule, not a Build-specific one)
  for the transport branch. A new `Rejection.IllegalEventCardResolution(EventCardId card, RuleId
  rule)` covers every other malformed-resolution case (missing entry, out-of-range option index,
  wrong route count, wrong `EventCardResolution` variant for the effect), citing `RuleId.REGR_BG_140`
  since no per-card rule ID exists to cite instead.
- **`LegalCommandGenerator.legalPlayEventCards`** now crosses each tried card against its own
  candidate `EventCardResolution`s (every printed option × every friendly-or-empty galaxy area for
  a unit branch; every distinct-route combination of the printed size for a transport branch) via a
  new `resolutionCombinations` helper — a card needing no resolution contributes nothing to the
  cross, so the existing Strategy-card enumeration is unaffected. Over-limit/enemy-occupied
  destinations are left for `Decider.decide` itself to reject, the same "enumerate broadly, let
  decide filter" shape `legalPlaceOrders` already uses.
- **Two pre-existing M11.2 tests used "Scouting Party"/"Air Support" as a stand-in for "an ordinary
  card with no effect"** (`RegroupingDeciderStrategyTest`) — both broke once those two designs
  gained real `effects`, since the commands they built carried no resolution. Repointed to "Base
  Construction"/"Emergency Rerouting" (still-empty-`effects` Stage I designs), no other change —
  the tests' own intent (an ordinary, non-Strategy card) was unaffected.
- Golden-file fallout handled in the same pass: `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped
  27→28 (`GainUnits`/`GainUnitsOrTransports` and the `UnitGiftOption`/`UnitGift` data they carry are
  reflection-exported), `catalog.golden.json` regenerated via the `catalogExport` Gradle task, and
  `docs/data/wire-manifest.json` regenerated (`PlayEventCard.resolutions`, the new `Rejection
  .IllegalEventCardResolution`, and the two new `RedactedEvent` variants all changed the wire
  contract). No new `RuleId` — this milestone's own effects are component data, the same "no rules.md
  entry" treatment M11.2's own Strategy-modifier variants got (Finding 4's `REGR-BG-145` remains the
  one exception). Rule coverage stayed at 243/243 tested, unchanged.
- Tests: `EventCardDeciderUnitGiftTest` (new, `engine.reduce.decider`) covers all 5 designs at the
  `Decider.decide` level — both success paths (including Reinforcements' atomic two-unit-type
  grant) and every rejection (`IllegalEventCardResolution`'s three shapes, `AreaOccupiedByEnemy`,
  `AreaUnitLimitExceeded`, `TransportAlreadyOnRoute`) — plus apply-fold tests for both new events
  independent of `decide`. `EngineTest` gained the exit criterion's own golden-replay test
  (Reinforcements' multi-unit gift through the real facade) and a `legalCommands` test proving a
  `GainUnitsChoice` is offered for a legal area and withheld for one already at its printed limit.

### M11.4 — Resource/transport/galaxy cards

**Goal:** Emergency Rerouting, Navigation Error, Refinery Bombardement, Refinery Sabotage, Rich
Vein, Stellar Maelstrom, Materials Shortage, Surprise Assault.

- Refinery Bombardement/Sabotage/Materials Shortage share one `EventCardEffect.DepleteAreas(int
  maxAreas)` record (1/2/3 respectively) — resolves via the existing `Depletion` step-up logic
  (Finding 5), rejecting a choice of more areas than printed.
- Rich Vein: worker gift (reuses `BuildWorkers`'s own worker-creation shape) plus an `Optional`
  chosen area whose `Depletion` steps *down* one level — the one card in the whole milestone that
  reverses depletion; confirm no existing rule assumes depletion is monotonic before authoring this
  (a real risk worth a dedicated look, not assumed safe).
- Emergency Rerouting/Stellar Maelstrom: `Transport.route` reassignment/destruction, reusing
  `MOB-BG-*`'s existing route-adjacency queries for "any other navigation route" legality.
- Navigation Error: `Event.NavigationRouteEndpointsSwapped` (Decision 2) — swaps two
  `RouteEndpoint`s across two `ZAxisRoute` records and relocates any transports on either route;
  the "never connect the same planet twice" check runs against the *post*-swap state.
- Surprise Assault: reuses `Command.MoveUnit`'s own destination-legality shape but, per its printed
  text, allows a destination on *any* planet (unlike ordinary Move Units' own-planet restriction) —
  confirm this is a deliberately named exception in the effect's own Javadoc, not silently
  overbroad.

**Exit:** a golden replay exercises Navigation Error's endpoint swap and confirms galaxy adjacency
(`GalaxyPlacementQuery`) recomputes correctly with no stale cache; each depletion-family card is
proven against `CORE-BG-120`/`130`/`140`'s existing rule IDs.

**As implemented.** Shipped close to plan, in `EventCardDecider`/`RegroupingApplier` (the post-M11.2
architecture's own home for every Event-card effect), with a few real corrections the plan's own
hedges anticipated:

- **`EventCardEffect.DepleteAreas` gained a second field, `boolean optional`,** not in the plan's own
  sketch: Refinery Bombardement's printed "Choose one" is genuinely mandatory (exactly `maxAreas`
  named), while Refinery Sabotage/Materials Shortage's own "Choose up to two/three" is optional
  (`0..maxAreas`) — one shared record still, `optional` distinguishing the two rather than two
  separate records, since every other field (the depletion step-up itself) is identical. Resolved via
  `EventCardResolution.DepleteAreasChoice(PSet<ResourceCardId.AreaResourceCardId> areas)`; each named
  area must still be resource-providing (`Catalog.resourceCards` membership) and not already {@code
  FULLY_DEPLETED}, folding to `Event.AreasDepletedByEventCard(PlayerId player, EventCardId card,
  Map<AreaResourceCardId,Depletion> depletions)` — one batched event, mirroring the existing
  `Map<ResourceCardId,CardPayment> payments` shape every construction event already uses, not a
  per-area event. `RegroupingApplier.applyAreasDepletedByEventCard` installs each area's new
  `Depletion` and drops any live `resourceCards` entry stepping to `FULLY_DEPLETED` — a no-op removal
  if the area was never claimed by a base, confirmed safe by re-reading `CORE-BG-130`/`RES-BG-090`'s
  own "removed from the game" wording against `ResourcePaymentApplier`'s identical existing fold.
- **Rich Vein's worker gift lands in `WorkerPool.available`, not `unavailable`** — a real correction
  to the plan's own "reuses `BuildWorkers`'s own worker-creation shape" reading. `BLD-BG-080`'s
  ordinary Build Workers order places new workers unavailable until Regrouping's own retrieve step,
  but Rich Vein's printed text says "place them in your Worker Pool area" — the same destination
  `SetupApplier.applyStartingForcesPlaced` already gives a game's starting workers, a stronger and
  more directly on-point precedent than `BuildWorkers`. New `Event.WorkersGrantedByEventCard(PlayerId
  player, EventCardId card, int workers)` (mandatory, always fires) plus the optional
  `Event.AreaUndepletedByEventCard(PlayerId player, EventCardId card, AreaResourceCardId area)`
  (`EventCardResolution.UndepleteAreaChoice(Optional<AreaResourceCardId> area)`, only when named) —
  the one card in the milestone reversing `Depletion`, confirmed safe since nothing else in the
  codebase treats `Depletion` as monotonic (`ResourcePaymentQuery`/`ResourcePaymentApplier` only ever
  step it up; nothing asserts it can't step down).
- **Emergency Rerouting/Stellar Maelstrom needed no `MOB-BG-*` route-adjacency reuse at all** — the
  plan's own hedge. Neither card's printed text carries an adjacency restriction ("any other
  navigation route[s]", "one navigation route"), so both resolve against the same bare
  existence/ownership checks M11.3's own `grantTransports` already established
  (`state.routes().containsKey`, `ConstructionQuery.hasOwnTransportOnRoute`/`Rejection
  .TransportAlreadyOnRoute`, `RuleId.BLD_BG_100`). New `EventCardEffect
  .RelocatesOrGrantsTransports(int maxTransportsToRelocate, int grantedTransportCount)` dispatches
  between `EventCardResolution.RelocateTransportsChoice(Map<TransportId,RouteId> moves)` (new) and
  the existing `GainTransportsChoice` (reused verbatim, `grantTransports` unchanged) — exactly
  `resolveGainUnitsOrTransports`'s own dispatch shape. The relocate branch's own legality check is
  against the *final* per-player route configuration (every transport, moved or not), not folded
  move-by-move, so two transports swapping into each other's own vacated routes in the same command
  are correctly accepted — a real edge case, proven by a dedicated test, not assumed safe. Stellar
  Maelstrom's own `EventCardEffect.DestroysTransportsOnChosenRoute()` needed no new event at all:
  every transport on the chosen route (any owner) destroys via the existing, fully generic `Event
  .TransportDestroyed(PlayerId, TransportId)` already used for voluntary destruction, one per
  transport found.
- **Navigation Error needed no field at all for "transports on these routes move as well"** — the
  plan's own sketch named a relocation as part of the event; in fact nothing about a `Transport`
  needs updating, since `Transport(TransportId, RouteId)` names only the route's id, never a
  snapshot of its endpoints — once `NavigationRouteEndpointsSwapped` mutates the route's own
  `RouteEndpoint`s, every transport "on" that route id is automatically on the new endpoints for
  free. `Event.NavigationRouteEndpointsSwapped(PlayerId player, EventCardId card, RouteId routeA,
  boolean routeAMajorEnd, RouteEndpoint newRouteAEndpoint, RouteId routeB, boolean routeBMajorEnd,
  RouteEndpoint newRouteBEndpoint)` (`EventCardResolution.SwapZAxisRouteEndpointsChoice`) swaps
  exactly the two named ends; `RuleId.GAL_BG_110` (Setup's own `PlaceZAxisRoute` rejection,
  `Rejection.ZAxisEndpointsShareSamePlanet`, reused verbatim rather than a new ID) is re-checked
  against each route's *post*-swap configuration. A dedicated `EngineTest` golden replay confirms
  `GalaxyPlacementQuery.derivePlacements` — which walks `NormalRoute` edges only — returns byte-for-
  byte identical placements before and after the swap, proving Finding 5's "no cache invalidation
  anywhere else" claim rather than assuming it.
- **Surprise Assault reuses `Event.UnitMoved`/`UnitDestroyed` directly, not a new `MoveUnit`-shaped
  command/event** — a simpler resolution than the plan's own "reuses `Command.MoveUnit`'s own
  destination-legality shape" phrasing suggested. `EventCardEffect
  .RelocatesUpToNUnitsToAnyPlanet(int maxUnits)` resolves via `EventCardResolution
  .RelocateUnitsChoice(PVector<UnitId> units, PlanetId planet, int areaIndex)` — the card's own
  "chosen area" is derived from the named units' own shared location rather than tracked as a
  separate field (Decision 8: no state for a choice with no consequence beyond the units that
  actually move), and the capacity-vs-destroy split against the destination's printed unit limit is
  exactly `BattleDecider.decideUseRetreatEventCard`'s own shape, reused by inspection rather than by
  a shared helper (the two call sites differ enough — same-planet-only vs. any-planet, mandatory-all
  vs. up-to-two — that extracting one would cost more than it saved).
- **A real `LegalCommandGenerator` bug caught by testing, not inspection:** `depleteAreasChoices`/
  `undepleteAreaChoices` originally iterated `Catalog.resourceCards()` — the *whole* real galaxy's
  resource areas — and called `state.planets().get(area.planet())` unguarded, NPE-ing the instant a
  test (or any legitimate partial-galaxy state, e.g. mid-Setup) didn't have every catalog planet
  placed. Fixed by filtering to `state.planets().containsKey(area.planet())` first — a genuine
  robustness gap the M11.3 unit-gift candidate generators never hit, since `gainUnitsChoices` already
  iterated `state.planets().keySet()` (state-scoped) rather than the catalog's full galaxy.
- **No new `RuleId`** — this milestone's own effects are component data, the same "no rules.md entry"
  treatment M11.2/M11.3 got. Every rejection reuses an existing ID: `RuleId.REGR_BG_140` (the generic
  `IllegalEventCardResolution` catch-all, exactly M11.3's own precedent), `RuleId.UNIT_BG_010`
  (destination area legality), `RuleId.BLD_BG_100` (transport-per-route), `RuleId.GAL_BG_110`
  (z-axis same-planet). Rule coverage stayed at 243/243 tested, unchanged.
- Golden-file fallout handled in the same pass: `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped
  28→29 (the six new `EventCardEffect` variants are reflection-exported), `catalog.golden.json`
  regenerated, and `docs/data/wire-manifest.json` regenerated (the five new `RedactedEvent` variants
  changed the wire contract; `PlayEventCard`'s own shape is unchanged, only what its `resolutions`
  map can now carry). Two pre-existing `RegroupingDeciderStrategyTest` cases used "Emergency
  Rerouting" as a stand-in for "an ordinary card with no effect" (M11.3's own repointing, itself a
  repoint from Scouting Party/Air Support) — repointed again to "Technological Advance" (still an
  empty-`effects` Stage I design, M11.5 territory), no other change.
- Tests: `EventCardDeciderResourceTransportGalaxyTest` (new, `engine.reduce.decider`) covers all 8
  designs at the `Decider.decide` level — success paths (including the swap-vs-conflict transport
  relocation distinction, the mandatory-vs-optional `DepleteAreas` size check, and the
  capacity-vs-destroy split) and their rejections — plus apply-fold tests for all five new events
  independent of `decide`. `EngineTest` gained the exit criterion's own golden-replay test (Navigation
  Error's endpoint swap through the real facade, `GalaxyPlacementQuery` before/after equality) and a
  `legalCommands` test proving a `DepleteAreasChoice` is offered for an eligible area and withheld for
  an already-`FULLY_DEPLETED` one.

### M11.5 — Purchase cards

**Goal:** Base Construction, Technological Advance, Brilliant Engineering, Technological
Breakthrough.

- All four reuse M10's existing purchase commands (`Command.PurchaseBuildingOrModule`/
  `PurchaseTechnology`) with a new discount/free-of-charge flag sourced from "this purchase is
  funded by Event card X" — the exact `SPO-BG-060`/M10.4 `useSpecialDiscount` pattern, generalized
  from "one resource off" to also cover "entirely free" (Brilliant Engineering, Technological
  Breakthrough).
- Technological Advance/Breakthrough's own "add one purchased card directly to hand, then reshuffle
  the rest" clause reuses `SPO-BG-110`/M10.4's own "pull one already-shuffled-in card back to hand"
  design (Decision-equivalent, not re-litigated) rather than holding cards in limbo pending the
  choice.

**Exit:** a golden replay purchases a building at Base Construction's discount and a free
technology at Technological Breakthrough, confirming the discount/free-of-charge flag never leaks
into an ordinary (non-Event-card-funded) purchase's own cost check.

**As implemented.** Shipped in `EventCardDecider`/`RegroupingApplier` (the post-M11.2
architecture's own home for every Event-card effect), with one real correction the plan's own
hedge anticipated:

- **`Command.PurchaseBuildingOrModule`/`PurchaseTechnology` turned out not reusable at all** — the
  plan's own "reuse M10's existing purchase commands" phrasing. Both commands, and the events they
  emit (`Event.BuildingPurchased`/`ModulePurchased`/`TechnologyPurchased`), are structurally
  coupled to an open `Frame.BuildFrame`/`Frame.ResearchFrame`: `decidePurchaseBuildingOrModule`/
  `decidePurchaseTechnology` both look up that frame as their first step, and `Applier` folds each
  event by mutating the frame it assumes is open (`buildingPurchased`/`modulePurchased`/
  `purchasedCombatDeckCards`). An Event-card-funded purchase during Regrouping's Play Event Cards
  step has no such frame open at all, so reusing either shape verbatim would have crashed on the
  frame cast. This mirrors M11.3's/M11.4's own precedent (the plan's hedges resolving differently
  once real) rather than a new kind of gap. Two new `EventCardEffect` variants instead:
  `GrantsBuildingOrModule(boolean free)` (Base Construction `false`, Brilliant Engineering `true`)
  and `GrantsTechnology(boolean free)` (Technological Advance `false`, Technological Breakthrough
  `true`) — one boolean each, since the discount amount is always exactly the standing
  `SPO-BG-060` "one resource" and never a variable printed number. Two new
  `EventCardResolution` variants carry the player's own choice: `PurchaseBuildingOrModuleChoice
  (Command.PurchaseBuildingOrModule.Upgrade upgrade, Map<ResourceCardId,Integer> payment)` (reusing
  `Upgrade`'s own `Building`/`Module` shape verbatim — no reason to duplicate it) and
  `PurchaseTechnologyChoice(String techName, Map<ResourceCardId,Integer> payment, boolean
  addOneToHand)`.
- **The race/level/module-space/technology-deck-membership legality checks are still reused
  verbatim** — just not through the two Command deciders themselves. `BuildDecider` gained two new
  package-private helpers, `classifyBuildingPurchase`/`classifyModulePurchase` (each returning a
  small `Ok(def)`/`Failed(rejection)` result), factored directly out of
  `decidePurchaseBuildingOrModule`'s own two branches — that method now calls them too, so the
  ordinary Build-order purchase path and the new Event-card path share one implementation of
  `RuleId.BLG_BG_010`/`BLG_BG_040`/`MOD_BG_010`, never two. `ResearchDecider` gained the same
  treatment: `classifyTechnologyPurchase` (returning matching design copies, shared cost, and
  `TechnologyOutcome`), factored out of `decidePurchaseTechnology`, which now calls it too
  (`RuleId.RCH_BG_050`). Every existing `BuildDeciderTest`/`ResearchDeciderTest` case kept passing
  unchanged — the extraction is behavior-preserving by construction, not just by test result.
- **The discount/free arithmetic reuses `BuildDecider.classifyPayment`'s existing
  `useSpecialDiscount` overload verbatim, with the cost itself forced to `Cost(0, 0)` for the free
  branch** — no new payment-classification logic at all. `useSpecialDiscount = !effect.free()`:
  a discount effect gets the standing "full cost, or one resource less" arithmetic; a free effect
  gets a zero cost with the discount flag off, which only ever accepts an empty payment (a
  nonzero payment against a zero cost fails the ordinary exact-match branch) — `Brilliant
  EngineeringRejectsAnAttemptToPayForTheFreeGrant` proves this isn't assumed safe.
- **Technological Advance/Breakthrough's own "add one purchased card directly to hand" is a
  boolean on `PurchaseTechnologyChoice`, never a second command** — `SPO-BG-110`'s own "no player
  choice among fungible copies of the same design" precedent (Decision 9) means there's nothing
  for a player to choose beyond "yes/no," so this resolves in the same command as the purchase
  itself, exactly Decision 8's "resolve in one command" bar. Legal only when the granted
  technology's own `TechnologyOutcome` routes to the Combat deck (never a
  `TechnologyOutcome.PermanentPlayAreaEffect` design, which never enters a drawable deck at all) —
  refused via the same `IllegalEventCardResolution` catch-all M11.3/M11.4 already established,
  proven by `technologicalAdvanceRejectsAddingToHandForAPlayAreaTechnology`. "Then shuffle your
  discard pile into your Combat deck" needed no handling of its own: it's already what an ordinary
  `JoinsCombatDeckAsStandard`/`AsReinforcement` purchase's own `RCH-BG-070` reshuffle does, reused
  verbatim by a new `EventCardDecider.buildTechnologyGrantedEvent` mirroring
  `ResearchDecider.buildPurchaseEvent`'s own routing exactly, minus the `OrderId` an Event-card
  purchase never has.
- **Four new events, all fully public, mirroring their M10 counterparts minus the `OrderId`/open-frame
  coupling:** `Event.BuildingGrantedByEventCard`/`ModuleGrantedByEventCard` (mirror `BuildingPurchased`/
  `ModulePurchased`), `Event.TechnologyGrantedByEventCard` (mirrors `TechnologyPurchased`), and
  `Event.TechnologyCardMovedToHandByEventCard` (mirrors `TechnologyCardMovedToHand`, trailing
  `TechnologyGrantedByEventCard` only when `addOneToHand` was named and legal). All four fold in
  `RegroupingApplier` — mechanical installs (`ResourcePaymentApplier.applyResourcePayment` plus the
  same `Player`-field writes `BuildApplier`/`ResearchApplier` already use), never touching any
  `Frame.BuildFrame`/`Frame.ResearchFrame`, since none is open. No `EventCardApplier` needed, the
  same post-M11.2 reasoning M11.3/M11.4 already established.
- **A real `LegalCommandGenerator` gap caught by review, not testing:** the first draft of
  `grantsBuildingOrModuleChoices`/`grantsTechnologyChoices`'s own canonical-payment helper only ever
  tried the *discounted* cost, never the plain printed cost — so a zero-cost item (any first-level
  building/module/technology, printed `Cost(0, 0)`) was never offered under a non-free effect at
  all, since neither "one mineral less" nor "one gas less" is satisfiable when both are already
  zero. Fixed by trying the undiscounted cost first, falling back to the one-resource-discount only
  if that fails — `legalCommandsOffersAZeroCostBuildingForBaseConstructionEvenWithNoWorkers` (in
  `EngineTest`) is the regression test, added specifically because the existing
  `ZERG_SPAWNING_POOL_2`-based test (cost `(1, 0)`) never exercised the zero-cost path.
- **No new `RuleId`** — this milestone's own effects are component data, the same "no rules.md
  entry" treatment M11.2–M11.4 got. Every rejection reuses an existing ID: `RuleId.BLG_BG_010`/
  `BLG_BG_040` (building race/level), `RuleId.MOD_BG_010` (module race/space), `RuleId.RCH_BG_050`
  (technology-deck membership), `RuleId.RES_BG_020` (payment arithmetic, via `classifyPayment`),
  and `RuleId.REGR_BG_140` (the generic `IllegalEventCardResolution` catch-all, M11.3's own
  precedent). Rule coverage stayed at 243/243 tested, unchanged.
- Golden-file fallout handled in the same pass: `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped
  29→30 (the two new `EventCardEffect` variants are reflection-exported), `catalog.golden.json`
  regenerated via the `catalogExport` Gradle task, and `docs/data/wire-manifest.json` regenerated
  (the four new `RedactedEvent` variants changed the wire contract; no `Command`/`Rejection`
  changed shape at all this milestone, since every new choice travels on `PlayEventCard`'s
  already-existing `resolutions` field). Two pre-existing `RegroupingDeciderStrategyTest` cases used
  "Base Construction"/"Technological Advance" as a stand-in for "an ordinary card with no effect"
  (M11.4's own repointing, itself a repoint from Emergency Rerouting, itself from Scouting
  Party/Air Support) — repointed to "Saboteur"/"Informant" (M11.6-territory designs, still
  empty-`effects`), no other change.
- Tests: `EventCardDeciderPurchaseTest` (new, `engine.reduce.decider`) covers all 4 designs at the
  `Decider.decide` level — discount/free success paths for both building and module branches, the
  "add one to hand" success and its play-area-technology rejection, the missing-resolution
  rejection for both effects, wrong-race and not-in-deck rejections, and paying against a free
  grant — plus apply-fold tests for all four new events independent of `decide`. `EngineTest` gained
  the exit criterion's own golden-replay tests (Base Construction's discounted building purchase
  and Technological Breakthrough's free technology purchase, both through the real facade), a
  `legalCommands` test proving a `PurchaseBuildingOrModuleChoice` is offered, and the zero-cost
  regression test above.

### M11.6 — Planning-phase, meta/cross-player/recursive cards, and close-out

**Goal:** Preemptive Action, Unexpected Action, Saboteur, Informant, Accelerated Progress, Stalling
Tactic, The End Draws Near, Double Time — plus M11's own integration/audit pass.

- Preemptive Action/Unexpected Action: the new Planning-phase-open/Planning-phase-close trigger
  points (Finding 3), each offering an extra `Command.PlaceOrder` beyond `PLAN-BG-015`'s ordinary
  cap for the card-holder only.
- Double Time: the new pre-order-execution trigger point (Finding 3), offered once per order,
  discarding the card and moving all of the player's workers off his Resource cards
  (`ResourcePaymentApplier`'s existing worker-placement shape, reversed).
- Saboteur/Informant: new cross-player-legal commands (`command.player() != card's owner`) —
  Saboteur discards; Informant re-homes the card into the acting player's own play area and
  immediately calls `EventCardDecider.resolveCard` (Finding 6) on it.
- Accelerated Progress: draws the top of `eventDeck` and calls the same `resolveCard` helper.
- Stalling Tactic: Decision 7's reshuffle-back-into-`eventDeck` event, plus the ordinary conquest-
  point gain.
- The End Draws Near: already-real `REGR-BG-160`/`170`/`WIN-BG-070` machinery gets its final
  content — "gain 1 conquest point OR execute another Event card" is the one choice that was never
  wired, resolved via the same `resolveCard` helper when the player chooses the second branch.
- Close-out: the M9.8/M10.5-style integration pass — a full-round golden replay carrying a Strategy
  card, a battle-modifier card, a unit-gift card, and a recursive Accelerated Progress chain through
  the real facade; `legalCommands` coverage for every new command family; `docs/implementation-
  plan.md`'s "39" correction (Finding 1); `docs/api-reference.md` updated for every new
  `Command`/`Event`/`EventCardDef` field; `CLAUDE.md`'s "Current status" bullet for M11.

**Exit (whole milestone):** every one of the 37 real Event-card designs resolves correctly when
executed through the real facade, proven by at least one test per design; the base game is
genuinely feature-complete (`docs/implementation-plan.md`'s own M11 exit criterion).

**As implemented.** Shipped close to plan, landing entirely in `EventCardDecider`/`PlanningDecider`/
`PlanningApplier`/`RegroupingApplier` (no new decider files needed), with several real corrections
and scope calls the implementation pass surfaced:

- **`Frame.PlanningFrame` gained two new rosters**, mirroring `Frame.RegroupingFrame
  .pendingStrategyChoices`'s own "genuine stored cursor" shape exactly: `pendingPreemptiveActionChoices`
  (populated the instant `Event.PlanningPhaseBegan` fires, computed by a new `EventCardDecider
  .preemptiveActionRoster` at both of that event's construction sites — `RegroupingDecider
  .resolveStep10`, and `SetupDecider`'s own first-ever-Planning-Phase site, which is provably always
  empty since no Event card can be held before Execution has ever run) and
  `pendingUnexpectedActionChoices` (populated inline, inside `PlanningDecider.decidePlaceOrder`
  itself, the instant `pending` empties out — not via a generic auto-cascade check, since "not yet
  computed" and "computed and already empty" would otherwise be indistinguishable without a third
  state). Ordinary `Command.PlaceOrder` is refused (`Rejection.PreemptiveActionChoicePending`) while
  the first roster is nonempty; the second pauses `Event.ExecutionPhaseBegan` behind a new `Event
  .PlanningPhaseCloseChoicesOpened` until it clears. `PlanningDecider` gained two extracted, package-
  private static helpers other call sites needed too — `placementLegality` (every ordinary
  placement check `decidePlaceOrder` already ran, now shared with `Command.UsePreemptiveAction`/
  `UseUnexpectedAction`) and `nextOrderId` — the same "extract, don't duplicate" precedent M11.5's
  `classifyBuildingPurchase`/`classifyModulePurchase` set.
- **Five new commands** (`Command.UsePreemptiveAction`/`DeclinePreemptiveAction`/
  `UseUnexpectedAction`/`DeclineUnexpectedAction`/`UseDoubleTime`) land in `EventCardDecider` from
  the start, per the post-M11.2 revision's own "going forward" note — `PlanningDecider`/
  `ExecutionDecider` gained only the thin trigger wiring Finding 3 anticipated (`decidePlaceOrder`'s
  own roster gate and inline close-of-phase check; `Command.UseDoubleTime`'s own legality reads
  `Frame.ExecutionFrame` directly, needing no new trigger point in `ExecutionDecider` at all). Three
  new rejections back all five: `Rejection.PreemptiveActionChoicePending`, `NoPlanningPhaseChoiceOwed`
  (not-on-roster, shared by all four Preemptive/Unexpected commands), and
  `WrongEventCardEffectCommand` (wrong card named, shared by all three "single active card" grants
  including Double Time) — all citing `RuleId.PLAN_BG_010`/`EXEC_BG_030`, the closest existing IDs,
  the same "no dedicated ID, cite the nearest umbrella one" precedent `NoStrategyChoiceOwed(RuleId
  .REGR_BG_010)` already set. `Event.PreemptiveActionUsed`/`UnexpectedActionUsed` each bundle the
  order placement, the card's own discard, and the roster-closing fact into one event (CLAUDE.md's
  event-granularity convention: all three are co-produced by this one printed effect with no other
  producer) — folded via new `PlanningApplier` helpers (`installBonusOrder`, mirroring `applyOrderPlaced`'s
  own orders/orderStacks fold but never touching `pending`; `discardEventCard`) rather than reusing
  `Event.OrderPlaced` verbatim, since that event's own `Applier` fold always decrements `pending`'s
  head — wrong for a bonus order sitting outside that schedule entirely.
- **Finding 6's reentrant helper shipped as `EventCardDecider.resolveCard(state, catalog, player,
  card, resolutions)`**, replacing `decidePlayEventCard`'s own inline per-card loop body wholesale
  (moved verbatim, then extended): executes exactly one card — its own `EventCardExecuted` plus
  whatever `resolveEffect` returns (now itself taking the *whole* `resolutions` map, not just one
  card's entry, so a recursive call can look up its own nested card's entry the same way) — folding
  `RuleId.REGR_BG_145`'s Strategy-supersede check at every level of recursion, not just the top one.
  `decidePlayEventCard`'s loop is now a thin `for (card : toExecute) resolveCard(...)` call.
  Accelerated Progress (`resolveDrawsAndExecutesTopEventCard`), Informant
  (`resolveStealsAndExecutesOpponentsEventCard`), and The End Draws Near's own `ExecuteAnotherEventCardChoice`
  branch (`resolveEndDrawsNearChoice`) each call `resolveCard` once more — a dedicated test
  (`acceleratedProgressChainTerminatesWhenTheDrawnCardIsAnotherAcceleratedProgress`) proves a
  genuine two-level nesting chain folds correctly in order, per the plan's own requirement.
- **A real double-execution bug caught by writing that nesting test, not by inspection.**
  `decidePlayEventCard`'s own per-card loop originally had no way to notice that an earlier card's
  own nested `resolveCard` call (via The End Draws Near's "execute another card" branch) had already
  consumed a card also named directly in `toExecute` (legal when a player holds two mandatory The
  End Draws Near copies at once, since the mandatory check forces *all* of them into `toExecute`
  together) — it would silently try to re-execute an already-`InCommonPlayArea` card a second time,
  failing confusingly deep inside `resolveEffect` instead of being refused outright. Fixed by
  checking, at the top of each loop iteration, that the card is still genuinely `Revealed(player)`
  before calling `resolveCard` at all — refused with `Rejection.EventCardNotHeld` otherwise, reusing
  the exact rejection the top-of-method "do you hold this at all" check already used. A second,
  related bug in the same area: the end-of-turn "force-discard leftover held cards" pass computed
  `remaining` as `held.stream().filter(id -> !toExecute.contains(id))` — a card swept out of
  `Revealed` via nested recursion without ever being named in `toExecute` directly (exactly the
  "execute another *held* card" case) would still show up in `remaining` and get incorrectly
  force-discarded a second time. Fixed by additionally filtering against the *post-loop* state,
  not just static membership in `toExecute` — caught by
  `theEndDrawsNearMayExecuteAnotherHeldCardInstead`'s own exact-events assertion, not a dedicated
  regression test of its own.
- **No separate "stolen" event for Informant** — the plan's own hedge about needing one for
  expressiveness resolved toward "no": re-executing the target under the acting player via
  `resolveCard` already fully overwrites its location, and `EventCardLocation.InPlayArea` cards are
  already fully public either way (Finding 5), so a client diffing state already sees the ownership
  change unambiguously from `EventCardExecuted`'s own `player` field alone.
- **Stalling Tactic's reshuffle reuses `BattleDecider.shuffle` verbatim**, exactly as Decision 7
  anticipated, applied to `EventCardId` instead of `CardId` — `Event
  .EventCardShuffledBackIntoDeck(PlayerId player, EventCardId card, PVector<EventCardId> eventDeck,
  Rng rng)` removes the card's own `GameState.eventCards` entry entirely and installs the freshly
  shuffled deck; `Applier.apply`'s own generic `rngAfter()` wrapper installs the consumed `Rng`
  automatically, so the fold itself never touches it directly. Redacted to `eventDeckSize` only,
  the same `EventDeckAssembled` treatment (the full order would leak every future draw).
- **The close-out integration bar was met at a narrower grain than the plan's own single-round
  phrasing suggested.** Rather than one golden replay literally carrying a Strategy card, a
  battle-modifier card, a unit-gift card, and a recursive Accelerated Progress chain all in the same
  round (which would need a live battle *and* a Versatile-Strategy-boosted multi-card Step 8 turn in
  one fixture, disproportionate to what it would additionally prove), each of the 37 designs'
  correctness is proven by a direct `EventCardDecider.decide*`/`Decider.decide` test (the same bar
  M11.2's own close-out set: "each design's own modifier is proven by a direct test against the
  exact rule it overrides"), with two supplementary `EngineTest` golden replays through the real
  facade — Preemptive Action's own bonus-order placement, and Accelerated Progress's own two-level
  recursive chain (the one novel, highest-risk mechanism this milestone added) — plus `legalCommands`
  coverage for all three of the new command families (Preemptive Action, Unexpected Action, Double
  Time).
- **`docs/implementation-plan.md`'s "39" correction (Finding 1) was already in place** — a prior
  milestone's close-out had already applied it to the M11 section's own prose; verified, not
  re-fixed.
- Golden-file fallout handled in the same pass: `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped
  30→31 (the eight new `EventCardEffect` variants are reflection-exported, the last of the 37
  designs' own `effects`/`abilities` to go from empty to real), `catalog.golden.json` regenerated via
  the `catalogExport` Gradle task, and `docs/data/wire-manifest.json` regenerated (five new commands,
  nine new `RedactedEvent` variants, and three new `Rejection` variants all changed the wire
  contract). No new `RuleId` — every M11.6 rejection reuses an existing ID, the same "component
  data, no rules.md entry" treatment M11.2–M11.5 already established. Rule coverage stayed at
  243/243 tested, unchanged.
- **Two pre-existing `RegroupingDeciderStrategyTest` cases used "Saboteur"/"Informant" as the last
  stand-in for "an ordinary card with no effect"** (M11.5's own repointing, itself repointed from
  Emergency Rerouting, itself from Scouting Party/Air Support) — since M11.6 gives every remaining
  design real content, there is genuinely no "ordinary, no-resolution" design left anywhere in the
  37-card deck *except* the four M11.1 battle-modifier designs, whose printed effect lives on
  `EventCardDef.abilities` rather than `effects` and is therefore never dispatched through
  `resolveEffect` at all. Repointed to "Advanced Reconnaissance"/"Flawless Defense Plan" — the two
  tests' own expected `EventCardExecuted.resultLocation` changed from `Discarded()` to
  `InPlayArea(KERRIGAN)` accordingly (both M11.1 designs are `keepInPlayArea = true`), with no other
  change to either test's own intent.
- Tests: `EventCardDeciderPlanningAndMetaTest` (new, `engine.reduce.decider`) covers all 8 designs
  at the `Decider.decide` level — every success path, the roster/wrong-card/not-revealed rejections,
  the Accelerated Progress recursion proof, and the double-execution guard — plus apply-fold tests
  for every new event. `GameStateSerializationTest` gained a round-trip test for `Frame.PlanningFrame`'s
  two new rosters populated together. `EngineTest` gained two through-the-facade golden replays
  (Preemptive Action, the Accelerated Progress chain) and two `legalCommands` tests (Preemptive
  Action gated by its roster and withholding ordinary `PlaceOrder` while pending; Double Time gated
  by whether an order is currently revealed).
