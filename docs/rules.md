# StarCraft: The Board Game — Rules Reference

A structured, ID-tagged reference of every hard rule in *StarCraft: The Board Game*
(Fantasy Flight Games, 2007), intended as the completeness checklist for the digital
implementation. Rules are restated concisely in our own words, not copied from the rulebook.

This is a **single growing document**. The **base game** is captured now; **Brood War**
expansion rules will later be merged into this same file, interleaved at their correct
locations. Source is encoded in every rule ID so nothing needs renumbering when Brood War
is added.

---

## Conventions

**Rule line format**

```
- **[PREFIX-SRC-NNN]** <one atomic, enforceable rule>
```

- **PREFIX** — a section code from the registry below (e.g. `MOB`, `CBT`).
- **SRC** — source token: **`BG`** = base game, **`BW`** = Brood War expansion.
  Every rule is tagged so its origin is unmistakable and greppable (e.g. `grep 'MOB-BW-'`).
- **NNN** — a shared ordering number **within each prefix**, gap-spaced by 10. A Brood War
  rule slots into a base-game gap at its correct position (e.g. `MOB-BW-015` sits between
  `MOB-BG-010` and `MOB-BG-020`). Base-game numbers are always multiples of 10.

**ID stability** — IDs are never renumbered or reused. If a rule is removed, leave a
tombstone (`~~[PREFIX-SRC-NNN]~~ (removed)`) rather than reassigning its number.

**Superseded / replaced rules** — when a Brood War rule replaces a base-game rule, the base
rule's **ID is struck through** and tagged with a bold pointer to its replacement, but its
**text is kept intact and legible**: the base rule still governs base-game-only play (the
`SRC` tag selects which ruleset is active). The replacing rule carries an italic
back-reference. This differs from a `(removed)` tombstone, which has no replacement. Pattern:

```
- ~~**[SPO-BG-020]**~~ **(replaced under Brood War → SPO-BW-025)** <original text kept intact>
- **[SPO-BW-025]** _(supersedes SPO-BG-020)_ <the Brood War rule>
```

**One rule per ID** — each ID captures a single independently-enforceable statement.

**Cross-references** — reference another rule by its bare ID (e.g. "see `UNIT-BG-030`").

**Reader aids are not rules.** Examples, tips, and clarifying flavor appear as blockquotes
with an italic label and **carry no ID**. They exist for a human reader, not for an
implementation checklist:

> _Example:_ illustrative walkthrough of a rule.
> _Tip:_ strategy advice from the rulebook (never a rule).
> _Note:_ clarification that helps understanding but adds no new constraint.

---

## Section prefix registry

Prefixes follow the rulebook's own top-to-bottom order. Brood War rules reuse these prefixes
(with the `BW` source tag) where they extend an existing topic, and may add new prefixes for
new subsystems.

| Prefix | Section |
|--------|---------|
| `CORE` | Core definitions that function as rules (adjacency, control, destroy, transports, resource cards, permanent resources, depletion) |
| `SET`  | Setup |
| `GAL`  | Setting up the galaxy + placing starting forces |
| `RND`  | The game round (phase structure) |
| `PLAN` | The Planning Phase + order placement + order stack |
| `EXEC` | The Execution Phase + obstructed orders + Event-card option |
| `REGR` | The Regrouping Phase (10 steps) |
| `WIN`  | Winning the game |
| `RES`  | Resources — spending, permanent resources, force mining |
| `BLD`  | The Build order |
| `UNIT` | Unit limits, unit build limits, component limits, voluntary destruction |
| `MOB`  | The Mobilize order + navigation / transporting |
| `RCH`  | The Research order |
| `CBT`  | Combat basics (battle, skirmish, front-line/supporting, combat cards) |
| `BTL`  | Resolving a battle (the 9-step sequence, retreats) |
| `GVF`  | Ground vs flying units + combat capabilities |
| `SPO`  | Special orders |
| `DEF`  | The Defend order + guard tokens (Brood War) |
| `BLG`  | Constructing buildings + building reference |
| `INST` | Installations (Brood War) |
| `KEY`  | Effects & abilities — keywords |
| `MOD`  | Module effects |
| `LEAD` | Leadership cards (Brood War) |
| `HERO` | Heroes (Brood War) |
| `VAR`  | Game variants |
| `SCEN` | Scenario play & game modes (Brood War) |

---

## Scope of this pass

- **In scope (base game):** all hard rules in the base-game rulebook (*StarCraft: The Board
  Game*, Fantasy Flight, 2007, pp. 2–44).
- **In scope (Brood War):** all hard rules in the *Brood War* expansion rulebook —
  the "Rules Changes", "How to Use This Expansion", "Optional Rules", and "Game Modes"
  sections. Brood War rules are tagged `BW` and merged into this same file at their correct
  locations. Per the Brood War rulebook, its rules **supersede** the core rules whenever the
  expansion is in play; a superseded base rule is marked (see the *Superseded / replaced
  rules* convention) but retained so base-only play remains fully specified.
- **Out of scope (component data, both games):** per-faction data printed on physical
  components — Faction Sheet layouts, individual Combat/Technology/Leadership card texts,
  per-unit attack/health values (the Brood War p. 18 combat-values table), and each faction's
  specific special-victory-objective wording. These live on the components, not in the rules
  text. **Exception:** each race's printed special abilities (Protoss Shields; Terran Liftoff
  and Versatility; Zerg Creep and Healing) are in scope and ID-tagged despite being
  Faction-Sheet text rather than rulebook text — unlike the rest of the excluded component
  data, they materially change core-mechanic legality or outcomes (Combat-card draw counts,
  hand limits, unit build limits, base movement) and so are tracked the same as any other hard
  rule.
- **Brood War scenarios** (pp. 13–16) are captured as rules, `SCEN-BW-100` and up.
- **Known source gap flagged inline:** the Brood War **building → unit mapping** lives on the
  new Faction Sheets, not in the rulebook text, so the `BLG` building-reference table can only
  be partially updated for Brood War (see the note at that table).
- **Reader aids only:** strategy "TIP" boxes.
- **Cross-check sources (not extracted):** the base game p. 48 Quick Reference / "Frequently
  Overlooked Rules" and the Brood War p. 20 Quick Reference are restatements used to verify
  completeness, not a source of new IDs.

---

## Table of contents

- [CORE — Core definitions that function as rules](#core--core-definitions-that-function-as-rules)
- [SET — Setup](#set--setup)
- [GAL — Setting up the galaxy & placing starting forces](#gal--setting-up-the-galaxy--placing-starting-forces)
- [RND — The game round (phase structure)](#rnd--the-game-round-phase-structure)
- [PLAN — The Planning Phase, order placement & the order stack](#plan--the-planning-phase-order-placement--the-order-stack)
- [EXEC — The Execution Phase, obstructed orders & the Event-card option](#exec--the-execution-phase-obstructed-orders--the-event-card-option)
- [REGR — The Regrouping Phase (10 steps; 11 in Brood War)](#regr--the-regrouping-phase-10-steps-11-in-brood-war)
- [WIN — Winning the game](#win--winning-the-game)
- [RES — Resources: spending, permanent resources, force mining](#res--resources-spending-permanent-resources-force-mining)
- [BLD — The Build order](#bld--the-build-order)
- [UNIT — Unit limits, build limits, component limits, voluntary destruction](#unit--unit-limits-build-limits-component-limits-voluntary-destruction)
- [MOB — The Mobilize order, navigation & transporting](#mob--the-mobilize-order-navigation--transporting)
- [RCH — The Research order](#rch--the-research-order)
- [CBT — Combat basics](#cbt--combat-basics)
- [BTL — Resolving a battle (the 9-step sequence & retreats)](#btl--resolving-a-battle-the-9-step-sequence--retreats)
- [GVF — Ground vs flying units & combat capabilities](#gvf--ground-vs-flying-units--combat-capabilities)
- [SPO — Special orders](#spo--special-orders)
- [DEF — The Defend order & guard tokens (Brood War)](#def--the-defend-order--guard-tokens-brood-war)
- [BLG — Constructing buildings & building reference](#blg--constructing-buildings--building-reference)
- [INST — Installations (Brood War)](#inst--installations-brood-war)
- [KEY — Effects & abilities (keywords)](#key--effects--abilities-keywords)
- [MOD — Module effects](#mod--module-effects)
- [LEAD — Leadership cards (Brood War)](#lead--leadership-cards-brood-war)
- [HERO — Heroes (Brood War)](#hero--heroes-brood-war)
- [VAR — Game variants](#var--game-variants)
- [SCEN — Scenario play & game modes (Brood War)](#scen--scenario-play--game-modes-brood-war)

---

## CORE — Core definitions that function as rules

- **[CORE-BG-010]** A **unit** is a single plastic figure in one of the six faction colors. A
  Zergling or Scourge unit consists of two figures on one base but counts as a single unit.
- **[CORE-BG-020]** **Friendly** components belong to the acting player's faction; **enemy**
  components belong to any opposing player. There is no alliance between the two factions of
  the same race.
- **[CORE-BG-030]** A player **controls** an area if it contains his own units and/or bases and
  no enemy units or bases (a friendly area). An area containing an opposing player's units or
  bases is an enemy area, controlled by that opponent.
- **[CORE-BG-040]** Units may move freely between any two areas on the same planet; areas within
  a planet are not restricted by adjacency.
- **[CORE-BG-050]** Two planets are **adjacent** if and only if they are connected by a
  navigation route (normal or z-axis).
- **[CORE-BG-060]** When a unit, base, worker, or transport is **destroyed**, it is removed from
  the board and returned to its owner's pile of unused components (from which it may be
  rebuilt).
- **[CORE-BG-070]** A **transport** occupies a navigation route and acts as a bridge allowing
  units to move between the two planets it connects. Any two planets connected by a navigation
  route are adjacent regardless of transports.
- **[CORE-BG-080]** A transport is **not** a military unit and never participates in battles.
- **[CORE-BG-090]** A transport is immediately destroyed if there is no friendly base on either
  of the two planets connected by the navigation route it occupies.
- **[CORE-BG-100]** Each gas or mineral area has one corresponding **Resource card**. Harvesting
  a resource from an area is done by placing a worker on that area's Resource card.
- **[CORE-BG-110]** A Resource card's printed number is its **capacity**: the maximum number of
  workers that may be assigned to it.
- **[CORE-BG-120]** Each Resource card has a normal side and a **partially depleted** side; when
  an area becomes partially depleted, its Resource card is flipped to the partially-depleted
  side.
- **[CORE-BG-130]** When an area becomes fully **depleted**, its Resource card is removed from
  the game and returned to the box; that area can no longer provide resources.
- **[CORE-BG-140]** A **depletion token** marks an area's depletion status on the board:
  partially-depleted (yellow) side up after the first force mine, flipped to depleted (red)
  side up after the second.
- **[CORE-BG-150]** Each faction has two **permanent resources** printed on its Faction Sheet.
  They are treated as Resource cards except: they are not tied to any area (cannot be taken by
  opponents) and cannot be force mined. (Spending detail: see `RES-BG-*`.)

---

## SET — Setup

- **[SET-BW-005]** Brood War is played by combining all expansion components with the core
  game. Components not used during general setup are introduced by their own subsystem rules
  (`LEAD`, `DEF`, `INST`, `HERO`, `SCEN`, and the new-area rules under `UNIT`/`MOB`).
- **[SET-BW-006]** Combat/Technology card revisions: remove the revised core Combat and
  Technology cards listed in the Brood War setup and store them, then add each faction's Brood
  War Combat and Technology cards to the matching decks. Each faction's Combat deck now
  contains 20 cards instead of 18.
- **[SET-BW-007]** Building/module/order revisions: remove the revised core building tokens
  listed in the Brood War setup and store them, then add the Brood War building, module, and
  order tokens (including the Defend order and the new module types) to the matching factions'
  components.
- **[SET-BW-008]** Brood War Faction Sheets replace the core Faction Sheets. They carry
  updated unit statistics, a Special Order Pool, additional module spaces, and a Combat-deck
  space, and — unlike the core sheets — they do **not** print starting units or a special
  victory condition; those now come from Leadership cards (see `LEAD-BW-060`, `LEAD-BW-070`).
- **[SET-BW-009]** The Brood War Event cards and Resource cards are shuffled into the
  appropriate core decks and function exactly like their core counterparts.

- **[SET-BG-010]** Randomly determine the first player, who takes the first player token.
- **[SET-BG-020]** Starting with the first player and proceeding clockwise, each player chooses
  (or randomly determines) a faction and takes all of that faction's components.
- **[SET-BG-030]** Place the conquest track beside the play area and each faction's conquest
  marker on the "0" space.
- **[SET-BG-040]** Place the depletion tokens in a pile within reach of all players.
- **[SET-BG-050]** Separate the Event cards into Stage I, Stage II, and Stage III groups and
  shuffle each group separately.
- ~~**[SET-BG-060]**~~ **(replaced under Brood War → SET-BW-065)** In games of fewer than six
  players, remove cards from the Stage I and Stage II groups before assembling the deck:
  5 players → remove 5 from each; 4 players → 10 from each; 3 players → 15 from each;
  2 players → 20 from each. Removed cards are returned to the box unseen.
- **[SET-BW-065]** _(supersedes SET-BG-060)_ In games of fewer than six players, remove the
  following number of random cards from **each** of the Stage I and Stage II groups before
  assembling the deck: 6 players → 3 each; 5 players → 7 each; 4 players → 11 each; 3 players →
  15 each; 2 players → 19 each. (Brood War adds Event cards to the deck, so the per-count
  totals differ from the base game.) Removed cards are returned to the box unseen.
- **[SET-BG-070]** Assemble the **Event deck** by stacking the groups so Stage I is on top,
  Stage II in the middle, and Stage III on the bottom. The Event deck is never shuffled again
  during the game.
- **[SET-BW-075]** _(Brood War, unless the "No Leadership Cards" option is used — see
  `VAR-BW-190`)_ Add a **Choose Stage I Leadership Cards** step before galaxy setup: each
  player secretly chooses one Stage I Leadership card and all are revealed and resolved
  together (see `LEAD-BW-020`). A player's chosen Stage I card determines his starting units
  (see `LEAD-BW-060`).
- **[SET-BG-080]** Set up the galaxy (see `GAL-BG-*`).
- **[SET-BG-090]** Each player separates their faction's Technology cards (bearing the technology
  symbol) from their Combat cards to form a separate **Technology deck**; the remainder forms
  the **Combat deck**.
- **[SET-BG-100]** Each player shuffles their Combat deck and draws a starting hand of six Combat
  cards. (A player controlling a Terran faction draws eight instead of six.)

> _Note:_ Steps above follow the rulebook's numbered setup sequence. Galaxy setup (`GAL`) is
> executed at step `SET-BG-080`.
>
> _Note (Brood War revision lists — component data, `SET-BW-006`/`SET-BW-007`):_ the specific
> core cards removed are — Terran Combat 4, 5, 15, 17, 18 and Technology Siege Mode (×2),
> Lockdown (×2); Zerg Combat 6, 10, 11, 12, 14 and Technology Metabolic Boost, Improved Flyer
> Attack (×2), Dark Swarm (×2), Guardian Aspect; Protoss Combat 1, 2, 9 and Technology
> Increased Reaver Capacity (×3), Summon Archon. The specific core building tokens removed are
> — Terran Barracks II–III, Starport I–III; Protoss Gateway II–III, Robotics Facility I. (The
> Protoss Robotics Bay level II is added even though it has no core counterpart; see
> `BLG-BW-*`.)

---

## GAL — Setting up the galaxy & placing starting forces

- **[GAL-BG-010]** Randomize the planet tokens face-down. Starting with the first player and
  proceeding clockwise, each player draws two planet tokens, reveals them, and takes the two
  cardboard planets that correspond to those tokens.
- **[GAL-BG-020]** Return all drawn planet tokens to the box. In games of fewer than six
  players, also return any unused planets (and their tokens) and the components of any faction
  not in play.
- **[GAL-BG-030]** First round of planet placement: the first player places one of his two
  planets in the center of the table, and may then optionally place a base on any area of it.
- **[GAL-BG-040]** Continuing clockwise, each remaining player places one of his two planets
  adjacent to a planet already on the table, connecting them with a normal navigation route,
  and may then optionally place a base on any area of the planet just placed.
- **[GAL-BG-050]** A planet may be placed in any position/orientation as long as it connects via
  a normal navigation route to at least one planet already on the table.
- **[GAL-BG-060]** If a newly placed planet's position allows it to connect to more than one
  already-placed planet via normal navigation routes, all such possible routes **must** be
  placed (forced navigation route placement).
- **[GAL-BG-070]** Second round of planet placement: proceeds like the first but (a) in reverse
  order — the last player to place now places first, then continues counter-clockwise — and
  (b) each player places his remaining (second) planet.
- **[GAL-BG-080]** If a player did not place his base during the first round, he **must** place
  it on his second planet. Each player ends setup having placed exactly one base on one planet.
- **[GAL-BG-090]** Each player takes one z-axis navigation route (a matching pair of cardboard
  pieces sharing a color and number).
- **[GAL-BG-100]** Beginning with the first player and proceeding clockwise, each player places
  both ends of one z-axis navigation route: the major end into any available navigation-route
  slot on any planet, and the minor end into any available slot on any **other** planet.
- **[GAL-BG-110]** The two ends of the same z-axis navigation route may never connect to the
  same planet.
- **[GAL-BG-120]** If there are not enough available slots to legally place both ends of a
  player's z-axis route, neither end is placed and the route is returned to the box.
- **[GAL-BG-130]** Each player claims all Resource cards corresponding to the planet on which he
  placed his base, placing them non-depleted (normal) side up.
- ~~**[GAL-BG-140]**~~ **(replaced under Brood War → GAL-BW-145)** Beginning with the first
  player and clockwise, each player places his starting units (listed on the back of his
  Faction Sheet) on any areas of the planet containing his base, and places his single
  starting transport on any one navigation route connected to that planet.
- **[GAL-BW-145]** _(supersedes GAL-BG-140)_ Beginning with the first player and clockwise,
  each player places his starting units — now listed on his chosen **Stage I Leadership card**
  (see `LEAD-BW-060`), not the Faction Sheet — on any areas of the planet containing his base,
  and places his single starting transport on any one navigation route connected to that
  planet. (With the "No Leadership Cards" option, a player instead uses the units on his
  special-victory Leadership card; see `VAR-BW-190`.)
- **[GAL-BG-150]** Each player receives the listed number of worker tokens into his Worker Pool.
- **[GAL-BG-160]** When placing starting units, a player may not exceed any area's unit limit
  (see `UNIT-BG-010`).

---

## RND — The game round (phase structure)

- **[RND-BG-010]** The game is played over a series of game rounds.
- **[RND-BG-020]** Each round has three phases resolved in this order: 1) Planning,
  2) Execution, 3) Regrouping.
- **[RND-BG-030]** During the Planning Phase, players take turns placing order tokens
  face-down on planets until each player has placed exactly four orders.
- **[RND-BG-040]** During the Execution Phase, players take turns executing their placed orders
  one at a time.
- **[RND-BG-050]** During the Regrouping Phase, players retrieve workers, gain resource cards
  and conquest points, check victory, and prepare for the next round.

---

## PLAN — The Planning Phase, order placement & the order stack

- **[PLAN-BG-010]** During the Planning Phase, each player places exactly four orders on game
  board planets.
- **[PLAN-BG-015]** Each player owns a fixed number of order tokens per type, printed on his
  Faction Sheet: two normal tokens each of Build, Mobilize, and Research, plus one special token
  of each (usable per `SPO-BG-*`/`SPO-BW-*`, out of scope until M10/M12). A player may not place
  more orders of a given type in a round than he currently has unused tokens of that type; an
  executed token returns to his supply and becomes available again next round.
- **[PLAN-BG-020]** The first player places one order first; then, proceeding clockwise, each
  player places one order. This repeats for four cycles, so every player places one order per
  cycle for a total of four each.
- **[PLAN-BG-030]** Each order token is placed **face-down** so opponents cannot see its type.
- **[PLAN-BG-040]** A player may only place an order on a planet where he has at least one
  friendly unit or base, or on a planet adjacent to a planet where he has at least one friendly
  unit or base.
- **[PLAN-BG-050]** If one or more orders are already present on a planet, a newly placed order
  is stacked **on top** of the existing orders, forming an order stack. There is no limit to
  the number of orders in a stack.
- **[PLAN-BW-055]** _(Brood War)_ The **Defend order** is an exception to stacking: it is never
  placed in an order stack but is placed face-up and resolved immediately during the Planning
  Phase (see `DEF-BW-*`).

  > _Note (adopted interpretation):_ a Defend order **counts as one of the four orders** a player
  > places this Planning Phase (`PLAN-BG-010`) — it is an exception to *stacking* and to *timing*,
  > not to the four-order budget. So placing it consumes that player's turn in `PLAN-BG-020`'s
  > placement cycle, and a player who uses one places only three ordinary orders. `DEF-BW-050`
  > independently caps him at one Defend order per Planning Phase.
- **[PLAN-BG-060]** An order token's face may not be looked at by any player until it is executed.
  Players may, however, inspect the backs of tokens in a stack to see which factions they
  belong to and the order in which they were placed.
- ~~**[PLAN-BG-070]**~~ **(replaced under Brood War → SPO-BW-025)** A player may not place a
  **special order** unless he has built the prerequisite Research & Development module (see
  `SPO-BG-*`, `MOD-BG-*`).
- **[PLAN-BG-080]** Within an order stack, the first order placed is at the bottom and will be
  the **last** executed; the most recently placed order is on top and executed first.

> _Tip:_ To move to a planet and then build there, place the Build order first (bottom of the
> stack) and the Mobilize order on top, so Mobilize executes before Build.

> _Tip:_ Being the first player can be a disadvantage, because opponents can stack orders on
> top of yours and delay their execution.

---

## EXEC — The Execution Phase, obstructed orders & the Event-card option

- **[EXEC-BG-010]** During the Execution Phase, players take turns executing orders, starting
  with the first player and proceeding clockwise.
- **[EXEC-BG-020]** A player may only execute an order that is currently on **top** of an order
  stack (i.e. a visible order); an order beneath others cannot be executed until those above
  it have been executed.
- **[EXEC-BG-030]** On his turn, a player selects one of his executable (top-of-stack) orders,
  reveals it, executes it, and returns the token to his play area (revealing the next order
  below, if any).
- **[EXEC-BG-040]** A player **must** execute an order on his turn if able; passing is not
  allowed.
- **[EXEC-BG-050]** Instead of executing a revealed order's ability, the active player may
  choose to draw one Event card from the Event deck (the Event-card option). The order token is
  then returned to his play area without its ability being used.
- **[EXEC-BG-055]** To execute an order, a player must do at least one thing with it: a Build order
  must build at least one thing (worker, transport, unit, base, building or module), a Mobilize
  order must move at least one unit between areas. If he cannot or does not, he takes the
  Event-card option (`EXEC-BG-050`) instead and draws one Event card. _(designer's clarification,
  "Ambiguous rules HQ", p. 5; the rulebook does not say it)_

  > _Adopted interpretation:_ the card is drawn when the order ends, and a special order's token goes
  > back to the unused orders. A base can only be lifted once a unit has moved (`MOB-BG-130`). A
  > Build order granted by a Leadership card is no order token and draws nothing.
- **[EXEC-BW-055]** _(Brood War)_ When a revealed order is a **special (gold) order**, the
  active player must either execute it (subject to the Special Order Pool limit) or take the
  Event-card option; the pool governs how many special orders he may execute per round (see
  `SPO-BW-025`, `SPO-BW-035`).
- **[EXEC-BG-060]** A drawn Event card is placed face-down in front of the player without being
  looked at; it may not be read until the Play Event Cards step of the Regrouping Phase
  (`REGR-BG-140`).
- **[EXEC-BG-070]** A player is **obstructed** if none of his orders are on top of a stack (all
  are covered by opponents' orders). An obstructed player draws one Event card (per the
  Event-card option) instead of executing, and play continues.
- **[EXEC-BG-080]** Once a player has executed all four of his orders, he is never considered
  obstructed; if it is his turn but he has no orders left, his turn is simply skipped.

> _Note (Brood War terminology):_ the Brood War rulebook refers to the Execution Phase as the
> **"Action Phase."** They are the same phase; base-game IDs are not renamed.

---

## REGR — The Regrouping Phase (10 steps; 11 in Brood War)

- ~~**[REGR-BG-010]**~~ **(replaced under Brood War → REGR-BW-015)** The Regrouping Phase
  resolves the following steps in order: (1) Destroy Bases and Transports, (2) Lose Resource
  Cards, (3) Gain Resource Cards, (4) Retrieve Workers, (5) Gain Conquest Points, (6) Check for
  Normal Victory, (7) Check for Special Victory, (8) Play Event Cards, (9) Discard Combat
  Cards, (10) Pass the First Player Token.
- **[REGR-BW-015]** _(supersedes REGR-BG-010)_ The Regrouping Phase resolves **eleven** steps
  in order: (1) Destroy Bases, **Installations** and Transports, (2) Lose Resource Cards,
  (3) Gain Resource Cards, (4) Retrieve Workers **and Special Orders**, (5) **Choose Leadership
  Cards (if necessary)**, (6) Gain Conquest Points, (7) Check for Normal Victory, (8) Check for
  Special Victory, (9) Play Event Cards, (10) Discard Combat Cards, (11) Pass the First Player
  Token. Brood War adds installations to step 1 (see `REGR-BW-025`), special-order retrieval to
  step 4 (see `REGR-BW-105`), and the new Choose Leadership Cards step (see `REGR-BW-107`); the
  remaining base per-step rules (`REGR-BG-110`…`REGR-BG-190`) keep their content and shift up
  by one step number.

> _Note (rulebook inconsistency — needs an implementation decision):_ The p. 48 Quick Reference
> lists a **different** Regrouping order — Check for Special Victory (6), Play Event Cards (7),
> Discard Combat Cards (8), **Check for Normal Victory (9)**, Pass First Player Token (10) — i.e.
> it checks Normal Victory **after** Event cards are played, whereas the main text (captured
> here) checks Normal Victory at step 6, **before** Special Victory and Event cards. The main text
> is internally consistent with p. 17 ("Normal Victory at the end of Step 6"; "End-game Victory at
> the end of Step 8"), so `REGR-BG-010` follows the main text. Flagging because Event cards can
> change conquest points, so the two orderings can yield different outcomes.
>
> _Note:_ Brood War's own Quick Reference (`REGR-BW-015`) settles this for expansion play: it
> checks Normal Victory (step 7) **before** Special Victory (8) and Event cards (9) — i.e. the
> same relative order as the base-game main text, not the base-game Quick Reference.

- **[REGR-BG-020]** Step 1 (bases): simultaneously, any base in an area that also contains an
  enemy unit is destroyed.
- **[REGR-BW-025]** _(Brood War)_ Step 1 (installations): installations are destroyed at the
  same time and in the same manner as bases — any installation in an area that also contains an
  enemy unit is destroyed (see `INST-BW-030`).
- **[REGR-BG-030]** Step 1 (transports): after bases are destroyed, any transport that no longer
  has at least one friendly base on either of the two planets it connects is destroyed.
- **[REGR-BG-040]** Step 2: for each Resource card a player holds, he keeps it only if he has a
  base on the corresponding planet **and** the corresponding area contains no enemy unit or
  base; otherwise he loses that Resource card, returning it to the Resource deck.
- **[REGR-BG-050]** Step 2: if a player loses all Resource cards for a planet because he has no
  base there, he loses them all for that planet.
- **[REGR-BG-060]** Step 2: any workers present on a Resource card when it is lost are
  immediately destroyed.
- **[REGR-BG-070]** Step 3: for each planet where a player has a base, he gains the Resource card
  for every friendly area on that planet (if not already held).
- **[REGR-BG-080]** Step 3: if a player is the only player with a base on a planet, he also gains
  the Resource card for each empty area on that planet.
- **[REGR-BG-090]** Step 3: a Resource card gained for a partially-depleted area is taken with
  its partially-depleted (yellow) side up; otherwise normal side up.
- **[REGR-BG-100]** Step 4: players return all workers from their unavailable-workers area and
  from all Resource cards (including permanent resources) to their Worker Pool.
- **[REGR-BW-105]** _(Brood War)_ Step 4 also returns **special orders**: each player returns
  all special order tokens from his Special Order Pool to his pile of unused order tokens (see
  `SPO-BW-035`).
- **[REGR-BW-107]** _(Brood War)_ Step 5 — **Choose Leadership Cards (if necessary):** if a new
  game stage has been reached and players have not yet chosen a Leadership card for it, each
  player chooses one and all are revealed and resolved together (see `LEAD-BW-020`). If
  Leadership cards for the current stage were already chosen, this step is skipped. (Skipped
  entirely under the "No Leadership Cards" option, `VAR-BW-190`.)
- **[REGR-BG-110]** Step 5: each player gains conquest points equal to the sum of the conquest
  point values of all areas he controls (each conquest area shows a numeral in its conquest
  point icon).
  _Clarification (`docs/reference/Ambiguous_rules_HQ_revised.pdf`, "The Overmind"): the point for the Overmind's
  installation is gained in this step, not at the start of the phase, so not in a round whose Step 1
  destroyed it._
- **[REGR-BG-120]** Step 6: if one or more players have 15+ conquest points, the game ends
  immediately and the player with the most conquest points wins (see `WIN-BG-*`).
- **[REGR-BG-130]** Step 7: if any player has achieved his faction's special victory objective,
  the game ends immediately and that player wins (see `WIN-BG-*`).
- **[REGR-BG-140]** Step 8: players simultaneously and secretly read the Event cards they drew
  this round. Then, clockwise from the first player, each player may execute **one** of his
  Event cards; his remaining Event cards are revealed and discarded without effect.
  _Clarification (`docs/reference/Ambiguous_rules_HQ_revised.pdf`, "Versatile Strategy"): a player who takes Versatile Strategy
  with Informant may execute a second Event card in the same step, before the rest is discarded._

  > _Note:_ several Event cards granting free units (Scouting Party, Air Support, Invasion
  > Preparation, Reinforcements, Flagship) print one "OR" branch per race (e.g. Air Support: "1
  > free Wraith OR 1 free Mutalisk OR 1 free Scout"). This is read as the same effect
  > disambiguated for whichever race executes the card, not a strategic choice available to any
  > player regardless of race — a player can never possess a unit of a race other than his own
  > (no base-game mechanic grants or requires this), so only the branch matching the executing
  > player's own race is a legal resolution. The engine enforces this via `Rejection
  > .WrongRaceUpgrade` at the same call site that mints the gifted units.
- **[REGR-BG-145]** A Strategy Event card in a player's play area is discarded the moment that
  player executes a second Strategy Event card — a Strategy card's own printed closing clause
  ("You must discard this card if you execute another Strategy Event card"), printed identically
  on all eight Strategy designs.
- **[REGR-BG-150]** Step 8: an executed Event card is discarded after resolution unless it
  instructs the player to keep it in his play area.
- **[REGR-BG-160]** Step 8: a player who drew one or more "The End Draws Near" Event cards **must**
  play one this step (discarding any other Event cards without effect); if he holds more than
  one, he resolves all of them one at a time.
  _Clarification (official FAQ, "The End Draws Near"): several of them give the conquest point or the
  extra Event card only once._
- **[REGR-BG-170]** Step 8: a resolved "The End Draws Near" Event card is not discarded but
  placed in the common play area as a warning that the game is nearing its end (see
  `WIN-BG-*`).
- **[REGR-BG-180]** Step 9: each player discards Combat cards of his choice down to his hand
  limit of six (Terran factions have a hand limit of eight). Cards in a player's play area do
  not count toward the hand limit.
- **[REGR-BG-190]** Step 10: the first player passes the first player token to the player on his
  left.

> _Note:_ Some special abilities can increase a player's Combat-card hand limit.

---

## WIN — Winning the game

- **[WIN-BG-010]** A game can end in one of four ways: Normal Victory, Special Victory, End-game
  Victory, or Elimination Victory.
- **[WIN-BG-020]** Normal Victory: at the end of Regrouping Step 6, if one or more players have
  15+ conquest points, the game ends immediately and the player with the most conquest points
  wins.
- **[WIN-BG-030]** Normal Victory tiebreakers (in order): most total resources (count individual
  gas + minerals, not number of cards); then most areas controlled; then most bases in play;
  then most workers in the Worker Pool. If still tied, the tied players share the victory.
- **[WIN-BG-040]** Special Victory: at the end of Regrouping Step 7, if any player has achieved
  his faction's special victory objective, the game ends immediately and that player wins.
  _Clarification (official FAQ, "Special Victory"): if the galaxy has fewer areas of a kind than the
  objective names, controlling all of them is enough (at least one)._
- **[WIN-BW-045]** _(Brood War)_ A player may achieve his Special Victory only if he chose his
  faction's **Special Victory Leadership card** (a Stage I card; see `LEAD-BW-070`). A player
  who did not take that card can win only by conquest points. (Under Brood War this check
  occurs at Regrouping Step 8 rather than Step 7 due to the added Leadership step; see
  `REGR-BW-015`.)
- **[WIN-BG-050]** If two or more players achieve their special victory objective in the same
  Step 7, the one among them with the most conquest points wins; if tied on conquest points,
  use the Normal Victory tiebreakers.
- **[WIN-BG-060]** Stage III restriction: most special victory objectives may only be fulfilled
  during Stage III — checked only if the top card of the Event deck is a Stage III Event card.
  If the top card is Stage I or II, play continues normally even if a player has otherwise met
  his objective.
- **[WIN-BG-070]** End-game Victory: at the end of Regrouping Step 8, if two or more "The End
  Draws Near" cards are in the common play area, the game immediately ends and the player with
  the most conquest points wins (Normal Victory tiebreakers apply).
- **[WIN-BG-080]** Elimination Victory: if all players but one have been eliminated, the
  remaining player wins.
- **[WIN-BG-090]** A player is eliminated immediately if at any point he has no bases and no
  units on the board.
  > **Adopted interpretation:** units held on a Leadership card (Covert Operations, Conclave Fleet)
  > are not on the board, so they don't keep a player in the game.
- **[WIN-BG-100]** An eliminated player may not qualify for any victory condition, may not place
  orders, may not play Event cards, and may not otherwise affect the game. Any of his orders
  remaining in stacks are discarded without effect when they reach the top.
  > **Adopted interpretation:** a player may give up at any time. He qualifies for no victory from then
  > on, his team's included, and is eliminated: his pieces leave the board as soon as the order, battle
  > or Regrouping Phase in progress is over. If one side is left, it wins at once (`WIN-BG-080`).
- **[WIN-BG-110]** Aldaris special objective (exception): while the Aldaris faction is in play,
  all players other than Aldaris must accumulate 20 conquest points for a Normal Victory (the
  Aldaris player still needs only 15).
- **[WIN-BG-120]** Aldaris special objective (exception): while the Aldaris faction is in play,
  only the Aldaris player can achieve an End-game Victory. If two or more "The End Draws Near"
  cards are revealed and Aldaris is in play, Aldaris wins regardless of others' conquest points.
- **[WIN-BG-130]** The Aldaris special objective does not affect other factions' special victory
  objectives or the player-elimination victory condition.

> _Note:_ `WIN-BG-110`/`WIN-BG-120` change the victory conditions for **all** players, unlike
> other factions' special victory objectives which only affect their own player.

---

## RES — Resources: spending, permanent resources, force mining

- **[RES-BG-010]** Constructing workers, transports, units, bases, buildings, modules, or
  technologies requires paying a resource cost (in minerals and/or gas).
- **[RES-BG-020]** A player pays a resource cost by removing workers from his Worker Pool and
  placing them on Resource cards (or permanent resources); each worker placed pays one resource
  (mineral or gas, matching the card).
- **[RES-BG-030]** A player may assign workers to **any** of his Resource cards, not only those
  of the active planet.
- **[RES-BG-040]** A worker assigned to a Resource card remains there until the Regrouping Phase.
- **[RES-BG-050]** A player is limited by his number of workers and by each Resource card's
  capacity: he cannot harvest more resources per round than he has workers, nor assign more
  workers to a card than its capacity.
- **[RES-BG-060]** Permanent resources are treated as Resource cards, except they are never tied
  to an area (cannot be lost to opponents) and can never be force mined.
- **[RES-BG-070]** Force mining lets a player harvest one extra resource from a Resource card by
  assigning one worker beyond the card's capacity.
- **[RES-BG-080]** When a card is force mined, its owner immediately flips it to its
  partially-depleted (yellow) side and places a depletion token (partially-depleted side up) on
  the corresponding area.
- **[RES-BG-090]** If a partially-depleted Resource card is force mined again, the card is
  immediately removed from the game, any workers assigned to it are moved to the player's
  unavailable-workers area, and the area's depletion token is flipped to its depleted (red)
  side — the area is barren for the rest of the game.
- **[RES-BG-100]** A player may fully deplete a Resource card in a single Build or Research
  action by force mining it twice (assigning two workers beyond capacity for two extra
  resources), then removing the card and flipping its depletion token to depleted.
- **[RES-BW-105]** _(Brood War)_ **Resource tokens** represent stockpiles of minerals or gas.
  A player may discard a mineral or gas resource token at any time he is paying a resource cost
  to reduce that cost by one resource of the matching type; the remainder of the cost is paid
  normally with workers. Resource tokens are gained from certain Leadership and Event cards.

> _Tip:_ Because permanent resources can never be lost, assign workers to them first.
> _Tip:_ If you expect to lose an area to an opponent, consider depleting its resources to
> deny them.

---

## BLD — The Build order

- **[BLD-BG-010]** A Build order may: build workers, transports, and units; build one base;
  purchase one building; and purchase one module — subject to the sequence and prerequisites
  below.
- **[BLD-BG-020]** The Build order is resolved in this fixed sequence: (1) if the active player
  has a base on the active planet, build any number of workers/transports and build units up to
  his unit build limit; (2) if he has at least one friendly base or unit on the active planet,
  upgrade his bases by purchasing one building and/or one module; (3) if he has at least one
  friendly unit but no base on the active planet, build one new base.
- **[BLD-BG-030]** The three Build sub-steps must be done in the order above; a player may do any
  or all of them but cannot reorder them (e.g. cannot build a base and then build units there in
  the same order).
- **[BLD-BG-040]** Building workers, transports, or units requires a friendly base on the active
  planet.
- **[BLD-BG-050]** Purchasing base upgrades (buildings and modules) requires either a friendly
  unit or a friendly base on the active planet.
- **[BLD-BG-060]** Building a base requires at least one friendly unit on the active planet.
- **[BLD-BG-070]** If the active player has no base on the active planet, skip sub-step 1. If he
  has neither a base nor a friendly unit on the active planet, the Build order has no effect, and
  he draws an Event card (`EXEC-BG-055`).
- **[BLD-BG-080]** Building workers: pay their resource cost and place the new workers in the
  unavailable-workers area of the Faction Sheet; any number may be built.
- **[BLD-BG-090]** Building transports: pay the resource cost and place the transport directly on
  a navigation route (normal or z-axis) connected to the active planet.
- **[BLD-BG-100]** A player may have at most one transport on any given navigation route; the
  presence of an enemy transport on a route does not prevent building his own there.
- **[BLD-BG-110]** Building units: build up to the unit build limit; pay each unit's cost and
  place it on any friendly or empty area of the active planet, obeying that area's unit limit.
- **[BLD-BG-120]** Building a base: a player may build at most one base per Build order; select an
  area of the active planet containing at least one friendly unit, pay the base's cost, and
  place the base token there.
- **[BLD-BG-130]** A player may have only one base per planet; he may build another base on a
  planet only if his prior base there has been destroyed.
- **[BLD-BG-140]** A player may not build a base in an area that contains an enemy base.
- **[BLD-BG-150]** Upgrading bases: each Build order may purchase at most one building and/or one
  module (up to two upgrades total: one trapezoid building token plus one square module token).
- **[BLD-BG-160]** A base upgrade applies to **all** of the player's bases on the board, present
  and future; the building/module token is placed on the appropriate space of his Faction Sheet.

> _Tip:_ You can only build units where you have a base, and only build a base where you have a
> unit — so expand units outward to found new bases and capture resources/conquest points.

---

## UNIT — Unit limits, build limits, component limits, voluntary destruction

- **[UNIT-BG-010]** Each area has a unit limit (shown by yellow unit-limit icons); the number of
  units in an area may never exceed its limit, except when the active player is starting a battle
  (see `MOB-BG-090`).
- **[UNIT-BW-015]** _(Brood War)_ Some areas have a **specific unit-limit icon** marked with a
  ground or flying graphic (a ground-only or flying-only unit limit). Units may never enter, be
  built in, or occupy an area whose icon does not match their unit type (see `GVF-BG-010`).
  These areas are otherwise treated as normal areas.
- **[UNIT-BW-017]** _(Brood War)_ Installations and bases (including Terran bases) may never be
  constructed in, move into, or be present in a **flying** unit-limit area.
- **[UNIT-BG-020]** Unit limits restrict only units; bases are not units and do not count toward
  an area's unit limit.
- **[UNIT-BG-030]** Each player has a **unit build limit** — the number of units he may build in a
  single Build order. Terran and Protoss factions start with a unit build limit of two.
- **[UNIT-BG-040]** A player may only build unit types allowed by the buildings he has
  constructed; each building shows the unit types it enables. Every faction begins with one
  building pre-printed on its Faction Sheet.
- **[UNIT-BG-050]** A player is limited by the number of physical tokens and figures provided in
  the game; he can only field as many of a component as exist.
- **[UNIT-BG-060]** Exception to component limits: if depletion tokens run out, substitute any
  common markers (coins, etc.) to indicate partially-depleted or depleted areas.
- **[UNIT-BG-070]** During the active player's turn, except during a battle, he may voluntarily
  destroy his own units, bases, and transports (e.g. to make room for new ones under unit or
  component limits).
  > **Adopted interpretation:** a player is the active player while he executes an order, so not before
  > he executes a revealed order, and not in the Regrouping Phase.
- **[UNIT-BG-080]** Zerg factions have no Supply modules; instead a Zerg player's unit build
  limit equals twice the number of distinct building **types** on his Faction Sheet (multiple
  levels of the same type do not count). Zerg start with one building → build limit 2; with all
  three building types built → build limit 6.

- **[UNIT-BG-090]** _(house rule, not in the rulebook)_ **Units from Event cards:** a player who has
  too few unbuilt figures for the units an Event card gives him, or too little room in the area he
  chooses, may destroy his own units of the same types to make up for it. He destroys no more than it
  takes, and places all of the units in that one area.

> _Example:_ A Zerg player Mobilizing two Hydralisks into an area that already holds four of his
> Zerglings (unit limit 4) may voluntarily destroy two Zerglings so the Hydralisks can enter.
> _Note:_ Terran/Protoss build limit is raised by Supply modules; see `MOD-BG-020`.

---

## MOB — The Mobilize order, navigation & transporting

- **[MOB-BG-010]** A Mobilize order moves units to and/or among the areas of the active planet;
  if the movement ends with units in an area containing enemy units, a battle ensues.
- **[MOB-BG-020]** A Mobilize order is executed in two steps in this order: (1) Move Units,
  (2) Resolve Battle.
- **[MOB-BG-030]** During Move Units, a player may move friendly units from one or more areas of
  the active planet to one or more other areas of the active planet.
- **[MOB-BG-040]** During Move Units, a player may also transport friendly units from one or more
  areas of an adjacent planet onto areas of the active planet, provided he has a transport on the
  connecting navigation route.
- **[MOB-BG-050]** All units moved during a Mobilize order must end their movement on the active
  planet; a player may not transport units **from** the active planet to another planet.
- **[MOB-BG-060]** A player may move/transport units into any number of empty or friendly areas,
  but into only **one** enemy area — so a Mobilize order can start at most one battle. An area with
  only an enemy base or installation is an enemy area too (`CORE-BG-030`, `INST-BW-030`), although
  entering it starts no battle (`MOB-BG-010`) _(base rulebook pp. 6 and 24, Brood War rulebook
  p. 9)_.
- **[MOB-BG-070]** Transporting requires a friendly transport on the navigation route connecting
  the adjacent planet to the active planet; a single such transport allows any number of units to
  be transported across it.
- **[MOB-BG-080]** When transporting, units move directly from any area of the adjacent planet to
  any area of the active planet, and only ever onto the active planet.
- **[MOB-BG-090]** Unit limits apply during movement, with one exception: when starting a battle,
  the attacker may move units into the enemy area up to the area's unit limit **plus two**
  (defending units already present do not count toward the attacker's limit).
- **[MOB-BG-100]** Two planets connected by a z-axis navigation route are adjacent exactly as if
  connected by a normal route; there is no game-rule difference between z-axis and normal routes.
- **[MOB-BG-110]** A transport built on a z-axis navigation route must be placed on the major
  (larger) end of the route.
- **[MOB-BG-120]** A z-axis navigation route may be used by any player regardless of the color of
  the route's arrows; the arrow colors carry no ownership meaning.
- **[MOB-BW-125]** _(Brood War)_ Some Brood War planets are **large** (e.g. Moria, which has
  five areas that appear not to be adjacent to one another). There are no special movement
  rules on such planets: during a Mobilize order a player may move or transport units to any
  area on the planet, exactly as with `CORE-BG-040`.
- **[MOB-BW-135]** _(Brood War)_ A player with an **Offensive module** may destroy his own
  transport(s) to transport units into an area containing an enemy base while ignoring that
  opponent's "Limited Orbital Defense" Air Support ability (see `MOD-BW-140`, which overrides
  `MOD-BG-060` for that player).
- **[MOB-BG-130]** Racial ability — **Liftoff** (Terran): as part of a Mobilize order's Move
  Units step (`MOB-BG-030`), a Terran player who has a base on the active planet may relocate it
  to any other friendly area of that planet (`CORE-BG-030`). _(faction sheet: "When executing a
  Mobilize order if you have a base on the active planet, you may move it to any friendly area on
  the planet.")_

  > _Adopted interpretation:_ a Mobilize order is executed only once it has moved a unit
  > (`EXEC-BG-055`), so the base may move only after that. An order that moves no unit moves no base.

> _Note:_ Flipping a z-axis route's minor end to its "warning" side (when a transport occupies
> the major end) is only a visual reminder and has no rules effect.
> _Example:_ Attacking an area with unit limit 3, the attacker may move up to 5 units in.

---

## RCH — The Research order

- **[RCH-BG-010]** A Research order requires the active player to have a base on the active
  planet.

  > _Note:_ this gates the order's *execution*, not its placement — a Research order may be
  > placed on any planet legal under `PLAN-BG-040` (friendly unit or base, same planet or
  > adjacent), same as every other order type. If the player has no friendly base on the order's
  > own planet once it's revealed (e.g. the base was lost between placement and reveal), the
  > engine refuses `ExecuteOrder` outright, leaving `EXEC-BG-050`'s Event-card option as the only
  > legal way to resolve that revealed order.
- **[RCH-BG-020]** A Research order is executed in this fixed sequence: (1) draw an Event card
  (required), (2) draw three Combat cards (required), (3) purchase one technology (optional),
  (4) shuffle the Combat deck (only if a technology was purchased).
- **[RCH-BG-030]** Step 1: the active player must draw one Event card from the top of the Event
  deck and place it face-down without looking; it may not be read until the Play Event Cards step
  of the Regrouping Phase.
- **[RCH-BG-040]** Step 2: the active player must draw three Combat cards from the top of his
  Combat deck into his hand. _(The rulebook says "may"; the designer's clarification in "Ambiguous
  rules HQ", p. 5, requires the draw.)_
- **[RCH-BG-050]** Step 3: the active player may purchase one technology by paying its resource
  cost; he then gains **all** Technology cards of that same name from his Technology deck (paying
  the cost only once).
- **[RCH-BG-060]** A purchased technology must be announced to the other players and its effects
  explained; unless the technology instructs otherwise, the acquired cards are added to the
  active player's Combat deck and are thereafter considered Combat cards.
- **[RCH-BG-070]** Step 4: if a technology was purchased and its cards added to the Combat deck,
  the active player shuffles his Combat deck (including previously discarded Combat cards). If no
  technology was purchased, or the acquired cards went to his play area instead, he does not
  shuffle.
- **[RCH-BG-080]** If a player ever draws the last card of his Combat draw pile, he immediately
  shuffles all his discarded Combat cards to form a new Combat deck and, if necessary, continues
  drawing the remaining cards he is entitled to.

> _Note:_ The number of copies of a technology in a player's deck is shown by the dots at the
> bottom of each Technology card.

> _Note:_ The printed text doesn't say what happens if the discard pile is *also* empty when a
> draw is still owed. This is reachable, not just theoretical: hand-limit discard only happens at
> Regrouping Step 9 (`REGR-BG-180`), so within a single round a player can draw far more cards than
> his hand limit across several battles/Research orders before anything returns to a pile — every
> Combat card he owns can end up in his hand or face-down in an active skirmish at once. The engine
> resolves this two ways depending on the draw's shape: a fixed-count entitlement draw (Battle's
> own `BTL-BG-040` Step 3, `RCH-BG-040`'s own draw, Consume, `BTL-BG-340`'s healing draw) is
> automatic and mandatory, so it's simply capped short of the printed count (possibly zero) rather
> than refused (`BattleDecider.drawCombatCards`); a "find a standard card" search backing a genuine
> player command (`Command.PlaceCombatCardFromDeck`'s `BTL-BG-080` deck-play, Adaptive Strategy's
> `Command.UseAdaptiveStrategy`) is refused via `Rejection.NoStandardCombatCardRemaining` when no
> standard card is reachable in either pile at all, rather than reshuffling forever looking for one
> that isn't there.

---

## CBT — Combat basics

- **[CBT-BG-010]** A battle occurs when the active player moves units (via a Mobilize order) into
  an area containing enemy units. The active player is the **attacker**; the player whose units
  are attacked is the **defender**.
- **[CBT-BG-020]** A battle consists of one or more **skirmishes**, each an individual engagement
  resolved by the play of Combat cards.
- **[CBT-BG-030]** A battle ends once all its skirmishes are resolved: if no defending units
  remain in the area the attacker is victorious; if any defending units remain the defender is
  victorious and the attacker must retreat surviving units (see `BTL-BG-*`).
- **[CBT-BG-040]** To establish skirmishes, the attacker collects all units in the contested area
  (both attacker's and defender's) and arranges them into skirmishes, each pairing one attacking
  unit against one defending unit.
- **[CBT-BG-050]** The attacker must make as many skirmishes as possible, so the number of
  skirmishes equals the number of units on the smaller side (unless the Assist keyword applies —
  see `KEY-BG-*`).
- **[CBT-BG-060]** Units paired into a skirmish are **front-line units**; leftover units not
  initially paired are **supporting units**.
- **[CBT-BG-070]** Every unit in a battle must participate, either as a front-line unit or as a
  supporting unit.
- **[CBT-BG-080]** A supporting unit adds its **support value** (listed on its Faction Sheet) to
  the friendly front-line unit in the skirmish it is assigned to.
- **[CBT-BG-090]** The controller of the supporting units chooses which skirmish each supporting
  unit is assigned to (even though the attacker sets the front-line pairings). A supporting unit
  may be assigned to any skirmish, and multiple supporting units may be assigned to the same or
  different skirmishes.
- **[CBT-BG-100]** Normally only one player has supporting units in a battle; the only exception
  is when one or both players have units with the Assist keyword (see `KEY-BG-*`).
- **[CBT-BG-110]** A player's Combat deck contains two types of cards: standard Combat cards and
  reinforcement Combat cards.
- **[CBT-BG-120]** Each player must play exactly one standard Combat card face-down to each
  skirmish; a standard card establishes the base combat value of that player's unit in the
  skirmish.
- **[CBT-BG-130]** A reinforcement Combat card may only be played together with a standard Combat
  card in the same skirmish, to enhance the combat value or add abilities; it may not be the sole
  card in a skirmish.

---

## BTL — Resolving a battle (the 9-step sequence & retreats)

- **[BTL-BG-010]** A battle is resolved in this fixed sequence: (1) Place order token in contested
  area, (2) Use "start of battle" abilities, (3) Draw Combat cards, (4) Attacker establishes
  skirmishes, (5) Assign supporting units, (6) Place Combat cards, (7) Resolve skirmishes,
  (8) Resolve splash damage, (9) Resolve retreats.
- **[BTL-BG-020]** Step 1: the attacker takes his Mobilize order token off the stack and places it
  face-up in the contested area as a reminder of where the battle is taking place.
- **[BTL-BG-030]** Step 2: "start of battle" abilities are used first by the attacker, then by the
  defender; each player may use only **one** such ability per battle, even if he has several
  available.
- **[BTL-BW-035]** _(Brood War)_ Step 2: if the contested area contains a **guard token** placed
  there by a Defend order, the defender may discard it at the start of the battle to gain +2
  health in each skirmish; this cannot be combined with other health-bonus abilities (see
  `DEF-BW-060`).
- **[BTL-BG-040]** Step 3: the attacker draws three Combat cards and the defender draws one Combat
  card, adding them to their hands.
- **[BTL-BG-050]** Step 4: the attacker arranges the front-line skirmish pairings (see
  `CBT-BG-040`, `CBT-BG-050`).
- **[BTL-BG-060]** Step 5: supporting units are assigned to skirmishes by their controller; if
  both players have supporting units, the attacker assigns his first, then the defender. All units
  must participate as front-line or supporting.
- **[BTL-BW-065]** _(Brood War)_ Step 5: a defender who has built a **Defensive module** may,
  after match-ups have been made, switch any two of his own units between skirmishes
  (front-line or supporting, but not assist units), subject to the front-line targeting
  restriction (see `MOD-BW-120`).
- **[BTL-BG-070]** Step 6: the attacker first plays one or two Combat cards face-down to each
  skirmish, then the defender does the same. If a player plays two cards to a skirmish, one must
  be a standard card and the other a reinforcement card.
- **[BTL-BG-080]** A player may play a Combat card directly from the top of his Combat deck to a
  skirmish (face-down, unseen) instead of from his hand, but may play only **one** card this way
  per skirmish and may not add a reinforcement card from hand to a card played from the deck. (A
  reinforcement card left behind when its standard card was taken back returns to the hand.)
- **[BTL-BG-090]** Reinforcement eligibility: when a reinforcement card is revealed alongside its
  standard card, if none of the reinforcement's unit icons matches the skirmish's front-line unit,
  the reinforcement is discarded without effect.
- **[BTL-BG-100]** Reinforcement eligibility exception: if the reinforcement card bears a
  specialty support icon, it remains in effect if either a front-line **or** a supporting unit
  matches the designated unit icon.
- **[BTL-BG-110]** Once a reinforcement card's eligibility is confirmed (not discarded at the
  check), its ability remains in effect throughout the skirmish regardless of the fate of the
  units involved.
- **[BTL-BG-120]** Singleton reinforcement card: if a player plays a lone reinforcement card to a
  skirmish (by error, or when drawing from his deck), it is discarded and replaced by another card
  drawn from the top of his Combat deck; this repeats until a standard Combat card is drawn.
- **[BTL-BG-130]** Step 7: skirmishes are resolved one at a time; the attacker chooses which
  skirmish to resolve next.
- **[BTL-BG-140]** Each skirmish is resolved in three sub-steps: (a) reveal cards, (b) compare
  attack and health values, (c) destroy units and discard cards.
- **[BTL-BG-150]** Sub-step (a): both players simultaneously flip all Combat cards in the skirmish
  face-up.
- **[BTL-BG-160]** Sub-step (b): each player's final attack and health values are the sum of:
  (1) the major or minor attack/health printed on his standard Combat card, (2) bonuses from that
  card's special abilities, (3) bonuses from any reinforcement card, and (4) the combined support
  strength of his supporting units in the skirmish.
- **[BTL-BG-170]** A player uses the **major** attack/health values of his standard Combat card if
  one of the card's unit icons matches his front-line unit; otherwise he uses the **minor** values.
- **[BTL-BG-180]** A standard Combat card's special ability applies only if one of the card's unit
  icons matches the player's front-line unit; otherwise the ability is ignored.
- **[BTL-BG-190]** The "compare attack and health values" sub-step is the only point where card
  icon-matching is checked; once the operative values and abilities are determined they remain in
  effect until the end of the skirmish, even if the matching units are later eliminated.
- **[BTL-BG-200]** Sub-step (c): each player compares his final attack value to his opponent's
  final health value; if a player's final attack equals or exceeds the opponent's final health,
  the opposing front-line unit is destroyed. (Targeting exceptions: see `GVF-BG-*`; cloaking: see
  `KEY-BG-*`.)
- **[BTL-BW-205]** _(Brood War)_ Sub-step (c) additionally resolves the **Sacrifice**
  (`KEY-BW-280`) and **Collateral Damage** (`KEY-BW-240`) unit abilities during this
  Resolve-Skirmishes step, and the **Mind Control** card ability (`KEY-BW-260`) at the end of
  the "destroy units and discard cards" step.
- **[BTL-BG-210]** Combat card timing: a card whose effect specifies a timing (printed in italics)
  is resolved at that time instead of during sub-step (b).
- **[BTL-BG-220]** When both players have abilities resolving at the same time during combat, the
  attacker's are resolved before the defender's. At any other time, simultaneous abilities from
  multiple players resolve clockwise from the first player; a player with multiple simultaneous
  abilities chooses their order.
- **[BTL-BG-230]** Discarding: Combat cards are discarded face-up beside their owner's Combat deck
  as they are used. Exception: triggered splash damage cards are not discarded during the skirmish
  (see `KEY-BG-*`).
- **[BTL-BG-240]** Step 8: after all skirmishes are resolved, apply casualties from any triggered
  splash damage cards (see `KEY-BG-*`).
- **[BTL-BG-250]** Step 9: return all surviving units to the contested area, then determine the
  battle outcome (below).
- **[BTL-BG-260]** Outcome — attacker wins: if all defending units were destroyed and attacking
  units solely occupy the area, the attacker is successful (the defender loses the area's Resource
  card at Regrouping). If the number of attacking units now exceeds the area's unit limit, the
  attacker must retreat the excess units (his choice).
- **[BTL-BG-270]** Outcome — defender wins by survival: if all attacking units were destroyed and
  one or more defending units remain, the defender is victorious with no further effect.
- **[BTL-BG-280]** Outcome — mutual destruction: if every unit in the battle (both sides) was
  destroyed and the area is now empty, the defender has successfully defended.
- **[BTL-BG-290]** Outcome — both sides survive: if both attacking and defending units survived,
  the attack failed and all surviving attacking units must retreat. Exception: if all remaining
  defending units have the Assist keyword, the attacker is victorious and the defender must retreat
  instead.
- **[BTL-BG-300]** When a player must retreat, he moves all his surviving units to a **single**
  friendly or empty area on the active planet, **or** to a single friendly or empty area on an
  adjacent planet if he has a transport on the connecting navigation route.
- **[BTL-BG-310]** Any unit that cannot retreat is destroyed — e.g. if there is no eligible retreat
  area, or if the number of retreating units would exceed the destination area's unit limit.
- **[BTL-BG-320]** After retreats are resolved the battle is over; remove the order token from the
  contested area and continue the Execution Phase.
- **[BTL-BG-330]** Racial ability — **Shields** (Protoss): a Protoss faction draws 2 additional
  Combat cards during Step 3 (`BTL-BG-040`) whenever it is the defender — 3 cards total, instead
  of the printed 1.
- **[BTL-BG-340]** Racial ability — **Healing** (Zerg): a Zerg faction draws 1 Combat card at the
  end of every battle it participates in (win, lose, mutual destruction, or survival), once
  outcomes and retreats are resolved (`BTL-BG-320`).

> _Note:_ Because the attacker plays his Combat cards first, the defender can see whether the
> attacker used a reinforcement card (two cards) in a skirmish before committing his own.

---

## GVF — Ground vs flying units & combat capabilities

- **[GVF-BG-010]** Every unit has one of two types: **ground** or **flying**. (Physically, flying
  units stand on raised clear bases and show a field of stars; ground units have no clear base and
  show a rock texture.)
- **[GVF-BG-020]** Every unit has **combat capabilities** determining what it can target: a ground
  attack (tank-turret) icon means it can target ground units; a flying attack (rocket-blast) icon
  means it can target flying units. Both icons = can target both; neither icon = can target
  neither.
- **[GVF-BG-030]** Front-line targeting: if a player has sufficient strength and his front-line
  unit's combat capability allows it to target the opposing front-line unit, that opposing
  front-line unit is destroyed.
- **[GVF-BG-040]** Front-line targeting: if a player has sufficient strength but his front-line
  unit cannot target the opposing front-line unit, yet can target one of the opposing supporting
  units in the same skirmish, one such supporting unit is destroyed instead (the controller of
  those supporting units chooses which).
- **[GVF-BG-050]** Front-line targeting: if a player has sufficient strength but his front-line
  unit cannot target any opposing unit in the skirmish, no opposing unit is destroyed.
- **[GVF-BG-060]** Supporting targeting: a supporting unit adds its support value to its
  controller's final attack value only if it is capable of targeting the opposing front-line unit;
  if it cannot target that unit type, its support value is ignored (not added), though the
  supporting unit is otherwise still part of the skirmish.

> _Note:_ "Sufficient strength" means a player's final attack value equals or exceeds the
> opponent's final health value; whether a unit is actually destroyed then depends on the
> targeting rules above.

> _Correction (owner ruling, BW9.18/BW9.6, `docs/plans/bw9-combat-technology-cards-plan.md` D3):_
> the Technology card *Metabolic Boost* — both the base-game printing and its near-identical Brood
> War replacement — grants its own bonus "if your front-line Zergling unit has sufficient strength
> to destroy an opposing ground unit," which is this same final-attack-vs-final-health comparison,
> not merely "the opponent's front line is a ground unit." M9 originally transcribed the base-game
> card as the latter, weaker reading (`TechCardFixtures`'s own comment on that entry names the
> gap); BW9 corrects both cards to the real comparison.

---

## SPO — Special orders

- **[SPO-BG-010]** Building Research & Development modules allows a player to use special orders,
  which are more powerful versions of the standard orders.
- ~~**[SPO-BG-020]**~~ **(replaced under Brood War → SPO-BW-025)** During the Planning Phase, a
  player may place a number of special orders equal to the number of R&D modules he has built,
  but still no more than four orders total (standard and special combined).
- **[SPO-BW-025]** _(supersedes SPO-BG-020, PLAN-BG-070)_ During the Planning Phase a player may
  place **any** number of special (gold) order tokens, regardless of how many Research &
  Development modules he has built — still no more than four orders total (standard and special
  combined). Whether a placed special order may actually be executed is gated at reveal time by
  his Special Order Pool (see `SPO-BW-035`).
- ~~**[SPO-BG-030]**~~ **(replaced under Brood War → SPO-BW-025)** No faction begins the game
  with R&D modules, so no special orders can be placed during the first game round.
- **[SPO-BW-035]** _(supersedes SPO-BG-030; the Special Order Pool)_ When a player reveals a
  special order during the Execution ("Action") Phase he must either (a) **execute** it and then
  place the token in the "Special Order Pool" of his Faction Sheet, or (b) take the Event-card
  option (draw one Event card, returning the token to his unused orders). He may choose to
  execute only if the number of tokens already in his Special Order Pool is **less than** the
  number of special orders allowed by his R&D modules. Strategic areas do not raise this limit
  _(FAQ: the reference to them under "Execute Special Order" is to be ignored)_; they only affect
  orders on their own planet (see `SPO-BW-037`). Special Order Pool tokens are returned to his
  unused orders during Regrouping Step 4 (see `REGR-BW-105`). Thus a player may place special
  orders in the first round but, lacking a module, can execute them only on a planet where he
  controls a strategic area.
- **[SPO-BW-037]** _(Brood War)_ When a player controls a **strategic area** (gold hexagon), he
  may treat **all** order tokens he executes on that same planet as special orders; moreover,
  special orders he executes on that planet are **not** placed in his Special Order Pool but are
  returned directly to his unused orders (so they do not count against the `SPO-BW-035` limit).
- **[SPO-BG-040]** A special order provides all the capabilities of its standard counterpart plus
  additional capabilities.
- **[SPO-BG-050]** Special Build order: while executing it, the active player's unit build limit is
  increased by one.
- **[SPO-BG-060]** Special Build order: the active player receives a one-resource discount (one gas
  or one mineral) off the regular cost of a single acquired object (unit, base, transport,
  building, or module) — the discount applies to one object only.
- **[SPO-BG-070]** Special Mobilize order: when starting a battle, the active player may draw two
  additional Combat cards during Step 3 of battle resolution (five instead of three).
- **[SPO-BG-080]** Special Mobilize order: when starting a battle, the active player adds one to
  his final attack value in each skirmish of that battle.
- **[SPO-BG-090]** Special Research order: after resolving the standard Research capabilities but
  before placing any acquired Technology cards into the Combat deck, the active player must choose
  **one or the other** of the two additional capabilities below.
- **[SPO-BG-100]** Special Research capability (option A): draw one additional Event card.
- **[SPO-BG-110]** Special Research capability (option B): if a new technology was purchased, place
  one of its Technology cards directly into his hand instead of shuffling it into his Combat deck
  (any remaining new Technology cards are shuffled in normally).

> _Note:_ "One of its Technology cards" is the active player's own choice, not the engine's — a
> design's several physical copies are not guaranteed identical (e.g. Yamato Gun's two copies carry
> different attack values), so which copy goes to hand can matter.

---

## DEF — The Defend order & guard tokens (Brood War)

- **[DEF-BW-010]** The Defend order is a unique circular order token. Unlike other orders it is
  never placed in an order stack; it is placed **face-up** and resolved immediately during the
  Planning Phase (see `PLAN-BW-055`).
- **[DEF-BW-020]** During the Planning Phase a player resolves a Defend order by placing it in
  one **friendly** area on any planet.
- **[DEF-BW-030]** On placing the Defend order, the player may immediately move and/or transport
  units into the chosen area, exactly as if executing a Mobilize order on that planet (see
  `MOB-BG-030`, `MOB-BG-040`). Because the chosen area is friendly, this starts no battle.
- **[DEF-BW-040]** After moving units, the player places a **guard token** in the chosen area and
  returns the Defend order token to his pile of unused order tokens.
- **[DEF-BW-050]** Each player may execute only **one** Defend order per Planning Phase, and a
  Defend order may never be used for the Event-card option (drawing an Event card instead of
  resolving it).

  > _Note (adopted interpretation):_ the Fortified Position Event card executes a Defend order
  > during Regrouping Step 8. That order is outside any Planning Phase, so this cap neither limits
  > nor counts it; the area and guard-supply rules (`DEF-BW-020`/`040`) still apply.
- **[DEF-BW-060]** Guard token: at the start of a battle in the area, the defender may discard
  the guard token from that area to gain **+2 health** in each skirmish of the battle (see
  `BTL-BW-035`). This bonus may **not** be combined with any other health-bonus ability (e.g. a
  second guard token, a "Bunker" Technology card, or a "Flawless Defense Plan" Event card).
- **[DEF-BW-070]** A guard token is discarded if the player no longer controls its area.

  > _Note (adopted interpretation):_ "no longer controls its area" is judged at Regrouping Step 1,
  > the same moment and the same way an unguarded base/installation (`REGR-BG-020`/`REGR-BW-025`)
  > is judged — an enemy unit remains present in the token's area once this round's battles have
  > settled. No printed timing is more specific than this, and Step 1 is the point every other
  > "still controls this area, post-battle" fact in the game is already settled at.

---

## BLG — Constructing buildings & building reference

- **[BLG-BG-010]** Each faction can build buildings of three different building types; a built
  building is placed on the Faction Sheet building space matching its illustration.
- **[BLG-BG-020]** Each building has a level (first, second, or third). Some building types are
  available in all three levels; others only in first and second.
- **[BLG-BG-030]** The first time a player builds a given building type, he must build its
  first-level version; higher-level versions of that type may only be built later.
- **[BLG-BG-040]** Building levels may not be skipped; a higher-level building may only be built if
  the next-lower level of that type has already been built.
- **[BLG-BG-050]** A higher-level building token is placed on top of the lower-level token of the
  same type in the same Faction Sheet space.
- **[BLG-BG-060]** Each faction begins the game with one first-level building pre-printed on its
  Faction Sheet.
- **[BLG-BG-070]** Tech-required units (the Zerg Guardian and Protoss Archon) may not be built
  until their controller has acquired the required technology (indicated on the Faction Sheet).
- **[BLG-BG-080]** Once the required technology is acquired, a tech-required unit may be built on
  **any** planet — even one where the player has no base — during a Build order, as described on
  the relevant Technology card.
- **[BLG-BG-090]** Building a tech-required unit requires destroying specific existing friendly
  unit(s) on the active planet as an additional cost. "Existing" means a unit that was on the
  active planet before the Build order was executed; the new unit is placed in the area where a
  destroyed unit stood.
- **[BLG-BW-095]** _(Brood War)_ The Brood War building tokens replace the core building tokens
  and follow all core building rules (`BLG-BG-010`…`BLG-BG-060`). The only change is that some
  building **levels now enable more than one type of new unit**: if a unit's image is visible on
  a built building, its owner may build that unit type (the same "visible image" rule as the
  core game, now applied to multiple images per level).
- **[BLG-BW-097]** _(Brood War)_ A **Protoss Robotics Bay (level II)** is added to the available
  Protoss buildings, even though it has no counterpart in the core game; it follows all normal
  building-level rules (`BLG-BG-030`, `BLG-BG-040`).

**Building reference (which building enables which units):**

_Base game (`BG`):_

| Race | Building | Enables |
|------|----------|---------|
| Terran | Barracks | Marines, Firebats, Ghosts |
| Terran | Factory | Vultures, Goliaths, Siege Tanks |
| Terran | Starport | Wraiths, Science Vessels, Battlecruisers |
| Protoss | Gateway | Zealots, Dragoons, High Templars |
| Protoss | Robotics Facility | Reavers |
| Protoss | Stargate | Scouts, Arbiters, Carriers |
| Zerg | Spawning Pool | Zerglings, Hydralisks, Ultralisks |
| Zerg | Queen's Nest | Queens, Defilers |
| Zerg | Spire | Scourges, Mutalisks |

> _Note (Brood War building → unit mapping — component data, `BLG-BW-095`):_ Brood War adds new
> units (Terran Medics, Valkyries; Protoss Dark Templars, Dark Archons, Corsairs; Zerg Lurkers,
> Devourers, Infested Terrans) enabled by the revised/new building tokens. The exact building
> level that enables each new unit is printed on the new Faction Sheets and building tokens, not
> in the rulebook text, so it is **out of scope** for this pass (same treatment as base-game
> per-component data) and is not tabulated here. (Infested Terrans additionally require an
> Infested Command Center installation rather than a building; see `INST-BW-050`.)

---

## INST — Installations (Brood War)

- **[INST-BW-010]** Installations are tokens representing special facilities. Like bases, they
  are placed in areas and do not count toward an area's unit limit. There may be no more than one
  base **or** one installation in each area.
- **[INST-BW-020]** Installations are destroyed in the same manner as bases but otherwise do not
  function as bases: they do not provide resources from the planet.
- **[INST-BW-030]** An area that contains only an installation is considered controlled by the
  installation's owner. Installations are destroyed during Regrouping Step 1 alongside bases (see
  `REGR-BW-025`), and may never occupy a flying unit-limit area (see `UNIT-BW-017`).
- **[INST-BW-040]** The installations in this expansion are the **Infested Command Center**, the
  **Cerebrate**, the **Overmind**, and the **Warp Gate**. The rules for the Cerebrate, Overmind,
  and Warp Gate are printed on their corresponding Leadership card or scenario; the Infested
  Command Center rules are below.
- **[INST-BW-050]** **Infested Command Center:** it enters play via the Zerg "Infest Command
  Center" Technology card. A Zerg player must have an Infested Command Center on a planet to build
  Infested Terran units there, but he does **not** need a base on that planet to build Infested
  Terrans.

> _Interpretation note (owner ruling, BW9.18, `docs/plans/bw9-combat-technology-cards-plan.md` D7):_
> the "Infest Command Center" Technology card's own printed end-of-battle swap clause ("At the end
> of a battle, if you have a Queen present, you may destroy 1 Terran base in the area and replace
> it with 1 of your Infested Command Centers") resolves as follows. **"Present"** means a Queen its
> owner still controls in the contested area *after* Step 9 resolves — a Queen destroyed during the
> battle does not enable the swap. **"Terran base"** means a base owned by a player whose
> `Faction.race()` is `TERRAN` (Raynor or Mengsk), read literally rather than as flavour for "any
> opposing base" — a Protoss base is never a legal target. The offer fires whether the Zerg player
> attacked or defended, and is blocked once the owner already has both of his own Infested Command
> Centers on the board.

---

## KEY — Effects & abilities (keywords)

- **[KEY-BG-010]** A special ability granted to a unit by a Combat card lasts only until the end of
  the current skirmish.
- **[KEY-BG-020]** **Cloaking:** when a unit with cloaking would be destroyed in a skirmish, it is
  not removed; instead, during the Destroy Units step, its controller may withdraw it — removing it
  from the battle and moving it to a friendly or empty area on the active planet. A unit that is
  not withdrawn is destroyed.
  _Clarification (`docs/reference/Ambiguous_rules_HQ_revised.pdf`, "Cloaking"; official FAQ for Scourge): this also holds
  for a card that destroys the unit during the skirmish (Spawn Broodling, Feedback, Scourge), not for one
  before or after the skirmishes. If both sides withdraw, the defender goes first._
- **[KEY-BG-030]** A withdrawing cloaked unit that has no eligible area to move to, or whose move
  would exceed the destination area's unit limit, is destroyed instead.
- **[KEY-BG-040]** **Detector:** cancels the cloaking ability of enemy units in the same skirmish;
  if a player has any front-line or supporting unit with detector, opposing units' cloaking has no
  effect in that skirmish.

  > _Note (Science Vessel is a printed Detector unit, not a granted ability):_ Terran's **Science
  > Vessel** carries Detector as a printed Faction Sheet trait — no card grants it. This wasn't
  > previously recorded anywhere in this file (a transcription gap found alongside the `KEY-BG-080`
  > Assist gap-fix's own precedent). The engine models it via a new `UnitDef.abilities` field
  > (typed `Ability.Innate`, a narrower marker sub-interface of `Ability` for exactly this category
  > of unconditional, unit-intrinsic trait) rather than `UnitDef.assist`'s own plain-boolean
  > treatment, since Detector already has an existing `Ability`/`HookPoint` shape that a card grant
  > uses too — `engine.reduce.decider.SkirmishResolutionDecider#activeAbilitiesFor` folds a present unit's own
  > printed abilities into the same pooled, `HookPoint`-classified list a card/module grant
  > contributes to, so `hasActiveDetector` needs no unit-specific branch of its own.
- **[KEY-BG-050]** **Cancel:** a canceled card is sent to its owner's discard pile and its effects
  are ignored.
- **[KEY-BG-060]** When cancel abilities are resolved in a skirmish, they resolve before other
  abilities; if both players have cancel abilities, the attacker's resolve before the defender's.
- **[KEY-BG-070]** **vs.:** a benefit preceding the keyword "vs." takes effect only if the opposing
  front-line unit matches the description following "vs."; otherwise the ability has no effect.
- **[KEY-BG-080]** **Assist:** a unit with assist is always a supporting unit, never a front-line
  unit, and is left out of the attacker's initial skirmish match-ups.

  > _Note (Assist is component data, not a granted ability):_ Assist is a printed property of a
  > unit type, shown on the Faction Sheet next to that unit's combat stats — the same kind of
  > component data as its ground/flying type or its printed support value — not something a card
  > grants. The five base-game assist units are the five that cannot target ground or flying at
  > all: Zerg **Queen** and **Defiler**, Terran **Science Vessel**, and Protoss **High Templar**
  > and **Arbiter**. See `docs/plans/gap-fix-assist-printed-unit-property-plan.md` for the
  > modelling-error history this note records.
- **[KEY-BG-090]** When units with assist are present on both sides of a battle, both players assign
  supporting units (attacker first, then defender).
- **[KEY-BG-100]** Assist exception: if all of a player's units in a battle have the assist keyword,
  one of them is chosen as the front-line unit; that battle then has only one skirmish, with the
  rest of that player's assist units as supporting units in it.
- **[KEY-BG-110]** **Gain:** a card that instructs a player to gain attack and/or health adds that
  amount to his total (sometimes conditional on his front-line unit being a specific type).
- **[KEY-BG-120]** **Return to your technology deck:** such a card is returned to its owner's
  Technology deck after use instead of being discarded; it can be re-acquired later via a Research
  order.
- **[KEY-BG-130]** **Place in your play area:** such a Technology card is placed face-up in the
  player's play area when purchased (not shuffled into the Combat deck) and triggers as specified
  on the card.
- **[KEY-BG-140]** **Splash damage:** unlike other abilities, splash damage is not resolved during
  an individual skirmish; it accumulates across all skirmishes and is resolved at the end of the
  battle (Resolve Splash Damage step).
- **[KEY-BG-150]** Splash damage is triggered when a side whose Combat card bears the splash damage
  keyword destroys at least one opposing unit during the Destroy Units step of a skirmish.
  _Clarification (`docs/reference/Ambiguous_rules_HQ_revised.pdf`, "Spawn Broodling"; official FAQ for Scourge): a unit that
  only Spawn Broodling or a Scourge card destroys triggers no splash damage; it does if the side's attack would have
  destroyed it anyway._
- **[KEY-BG-160]** If an opposing unit is destroyed in a skirmish, each friendly card with the
  splash damage keyword in that skirmish is triggered (so a standard card and a reinforcement card
  that both have splash damage both trigger).
- **[KEY-BG-170]** Triggered splash damage cards are placed face-up near the battle (to count how
  many were triggered); splash damage cards that were not triggered are discarded normally.
- **[KEY-BG-180]** The splash damage keyword is always preceded by "ground," "flying," or
  "ground/flying," restricting the destroyed unit's type: ground splash → opponent destroys a
  ground unit; flying splash → a flying unit; ground/flying splash → either.
- **[KEY-BG-190]** Resolving splash damage: for each triggered splash card, the affected opponent
  must choose and destroy one of his units that survived the battle, of the specified type. The
  attacker chooses and destroys his affected units first, then the defender.
- **[KEY-BG-200]** When resolving splash damage, a player must destroy as many units as possible,
  applying ground-restricted and flying-restricted splash cards before ground/flying splash cards.
- **[KEY-BG-210]** After a triggered splash damage card is resolved, it is placed in its owner's
  discard pile.
- **[KEY-BG-220]** Destroying a cloaked unit still triggers splash damage even though the cloaked
  unit withdraws instead of being destroyed; cloaking only allows withdrawal during a skirmish, not
  during the Resolve Splash Damage step.
- **[KEY-BG-230]** **Specialty support icon:** found only on reinforcement cards (with a unit
  icon); the card's ability may be used if the portrayed unit is present in the skirmish as either
  the front-line or a supporting unit.
- **[KEY-BW-240]** _(Brood War)_ **Collateral Damage:** if a front-line unit with this ability is
  **not** destroyed during the Resolve Skirmishes step of a battle, its owner may immediately
  choose one of: destroy one enemy base in the area; destroy one enemy installation in the area;
  or destroy all enemy workers in the area (on the corresponding Resource card). This triggers
  immediately, even if the unit is later forced to retreat or withdraw from the area.
  _Clarification (`docs/reference/Ambiguous_rules_HQ_revised.pdf`, "Collateral Damage Timing"):
  Collateral Damage is checked for and triggered after **all** skirmishes are resolved, rather than
  after each individual skirmish — a front line destroyed in any skirmish of the step does not
  trigger it, and the owner chooses only once the last skirmish has resolved._
- **[KEY-BW-250]** _(Brood War)_ **Cloaking (unit trait):** a unit that lists Cloaking on its
  Faction Sheet is always considered to have the cloaking ability during battle (see
  `KEY-BG-020` for how cloaking resolves).
- **[KEY-BW-260]** _(Brood War)_ **Mind Control:** at the end of the "destroy units and discard
  cards" step, the opposing front-line unit is stolen — the player who used the Mind Control card
  takes the plastic figure and places one of his mind control tokens beneath it. While the token
  is present he treats the figure as his own; in battle a mind-controlled unit uses the top card
  of its **original** owner's Combat deck. Each Protoss faction may control at most two
  mind-controlled units at a time (it may voluntarily destroy units under its control). Hero
  units may never be mind-controlled (see `HERO-BW-070`).
  _Clarification (official FAQ, "Mind Control"; `docs/reference/Ambiguous_rules_HQ_revised.pdf`): the unit never uses a
  standard card from its controller's hand, but he may add a reinforcement card from his hand to the card
  from the deck. If the owner's Combat deck has no standard card left, a random one from the owner's hand is used._
- **[KEY-BW-270]** _(Brood War)_ **Recharge:** when the specified card type would be discarded,
  its owner may instead return it to his hand. Most Recharge abilities may be used only once per
  Action (Execution) Phase; mark a used card with a depletion token and remove that token at the
  end of the Action Phase.
  _Clarification (`BTL-BG-230`, `KEY-BG-210`): a triggered splash damage card is discarded only once its
  splash damage is resolved, so it can be returned to the hand only then, and the damage is still dealt._
- **[KEY-BW-280]** _(Brood War)_ **Sacrifice:** a front-line unit that lists Sacrifice on its
  Faction Sheet is automatically destroyed during the Resolve Skirmishes step regardless of
  whether the opponent has sufficient strength to destroy it. This ability is ignored if the
  sacrifice unit is unable to attack the opposing front-line unit (due to its attack capability;
  see `GVF-BG-*`).
  _Clarification (official FAQ, "Sacrifice"): it is ignored only if the unit can attack none of the
  opposing units in the skirmish, supporting units included, or if the unit it attacks (the front-line
  one where it can) is cloaked and no detector cancels that._
- **[KEY-BG-290]** **Move a worker to the Unavailable Pool:** such a card instructs its owner, if
  able (i.e., if he has at least one worker in his Worker Pool's available area), to move one
  worker from his Worker Pool to his unavailable-workers area; if no worker is available, the
  clause has no effect.

---

## MOD — Module effects

- **[MOD-BG-010]** There are three module types: Supply, Research & Development, and Air Support. A
  player may build only as many modules as there are module spaces on his Faction Sheet (this
  number varies by race).
- **[MOD-BG-020]** **Supply module:** each Supply module a player has built increases his unit build
  limit by one. (Zerg factions have no Supply modules.)
- **[MOD-BG-030]** **Research & Development module:** allows special orders — during the Planning
  Phase a player may place a number of special orders equal to the number of R&D modules built
  (still no more than four total orders).
- **[MOD-BG-040]** **Air Support module — Cloaking Detector:** all of the player's units in the same
  area as one of his bases gain the detector ability.
- **[MOD-BG-050]** **Air Support module — Anti-aircraft Defenses:** when a battle occurs in an area
  containing one of the player's bases, he gains +1 attack in each skirmish where the opposing
  front-line unit is a flying unit.
- **[MOD-BG-060]** **Air Support module — Limited Orbital Defense:** opponents may not transport
  units across navigation routes (from another planet) directly into an area containing one of the
  player's bases.
- **[MOD-BG-070]** Limited Orbital Defense does not stop opponents from transporting units into
  other areas of the active planet, nor from moving enemy units already on the active planet into
  the base's area normally.

  > _Note:_ "already on the active planet" is read as *present before this order's Move Units
  > step began*, not "arrived earlier this same order via transport." The engine enforces this by
  > allowing each unit at most one relocation (`Command.MoveUnit`, `TransportUnit`, or `UseRecall`)
  > per Mobilize order — otherwise a player could transport into an undefended area and immediately
  > walk the same unit into the protected base, bypassing `MOD-BG-060` in one order. This costs no
  > real expressiveness: neither intra-planet movement nor transporting has any adjacency
  > constraint (`MOB-BG-080`, `MOB-BW-125`), so a second hop for the same unit could never reach a
  > final position a single, direct command couldn't already reach.
- **[MOD-BW-110]** _(Brood War)_ Brood War adds three new module types — **Defensive**,
  **Assist**, and **Offensive** — available to every faction, in addition to the core Supply,
  Research & Development, and Air Support modules. Each new module's gas cost varies by race (as
  printed on the back of the token). They occupy module spaces and follow all module rules
  (`MOD-BG-010`); the Brood War Faction Sheets provide additional module spaces.
- **[MOD-BW-120]** _(Brood War)_ **Defensive module** (cost in gas — Zerg 2, Terran 2,
  Protoss 1): when defending, after match-ups have been made for a skirmish, the player may
  switch any two of his own units between skirmishes (front-line or support units, but not
  assist units). He may switch a unit into the front-line of a skirmish only if the opponent's
  front-line unit has the ability to attack it (see `BTL-BW-065`).
  _Clarification (`docs/reference/Ambiguous_rules_HQ_revised.pdf`, "Defensive Module"): he may also switch a
  skirmish's front-line unit with a supporting unit of the same skirmish._
- **[MOD-BW-130]** _(Brood War)_ **Assist module** (cost in gas — Zerg 2, Terran 1,
  Protoss 2): allows one of the player's assist units in an area to not count toward that area's
  unit limit, and allows a single assist unit to not count toward unit limits when he is
  attacking an area (see `UNIT-BG-010`, `MOB-BG-090`).

  > _Note (adopted interpretation, BW7.2):_ the two clauses are read as genuinely independent and
  > stackable, not one clause restated twice — the first ("an area," no once-per-order cap) exempts
  > a single already-*present* Assist unit at any unit-limit check (build, ordinary movement, an
  > Event-/Leadership-card unit placement, a battle retreat/cloak-withdrawal destination); the
  > second, scoped only to `MOB-BG-090`'s own attacker allowance, separately exempts a single
  > *arriving* Assist unit once per Mobilize order (`Frame.MobilizeFrame.assistModuleUsedThisOrder`).
  > A move that both leaves a resident Assist unit behind in its own area *and* brings in a
  > different arriving Assist unit can claim both exemptions at once — each clause's own printed
  > condition is independently satisfied.
- **[MOD-BW-140]** _(Brood War)_ **Offensive module** (cost in gas — Zerg 1, Terran 2,
  Protoss 2): allows the player to destroy one of his own transports to evade (ignore) an
  opponent's Air Support "Limited Orbital Defense" ability (`MOD-BG-060`). He transports any
  number of units into an area containing an enemy base, ignoring the opponent's Air Support
  module, and must then destroy **each** transport he used to move units into that area (see
  `MOB-BW-135`).

---

## LEAD — Leadership cards (Brood War)

- **[LEAD-BW-010]** Leadership cards provide each faction with unique one-time or ongoing
  abilities and are never randomized. They come in three stages (I, II, III); each player may use
  one Leadership card per stage, for up to three across a game (if it reaches Stage III).
- **[LEAD-BW-020]** Leadership cards are chosen during the "Choose Leadership Cards" steps of
  setup (`SET-BW-075`) and the Regrouping Phase (`REGR-BW-107`). At such a step every player looks
  at his own Leadership cards, secretly chooses one matching the current stage, and places it
  face-down; once all have chosen, the cards are revealed and resolved simultaneously.
- **[LEAD-BW-030]** If players have already chosen Leadership cards for the current stage, the
  Regrouping "Choose Leadership Cards" step is skipped.
- **[LEAD-BW-040]** Revealed Leadership cards are resolved starting with the first player and
  proceeding clockwise.
- **[LEAD-BW-050]** Most Leadership cards are one-time abilities that take effect immediately and
  are then removed from the game. A card reading "Place in your play area" stays in play for the
  rest of the game, as do cards with the "Special Victory" or "Hero" trait.
- **[LEAD-BW-060]** Each **Stage I** Leadership card specifies the units its player starts with
  during Galaxy Setup; these replace the core starting units (see `GAL-BW-145`).
- **[LEAD-BW-070]** **Special Victory trait:** each faction has exactly one Stage I Leadership
  card with this trait, granting the ability to complete the faction's special victory condition
  once Stage III is reached. A player who does not choose his Special Victory card can win only by
  conquest points (see `WIN-BW-045`).
- **[LEAD-BW-080]** **Hero trait:** each faction has at least one Stage II Leadership card with
  this trait, which provides a hero unit (see `HERO-BW-*`).
- **[LEAD-BW-090]** Players may look at any player's Leadership deck (their own or others') at any
  time, except during a "Choose Leadership Cards" step.

---

## HERO — Heroes (Brood War)

- **[HERO-BW-010]** A hero is represented by a normal plastic unit of a particular type with a
  hero token placed beneath it; heroes are granted by Stage II "Hero"-trait Leadership cards
  (`LEAD-BW-080`).
- **[HERO-BW-020]** When a player gains a hero, he takes a figure of the required type from his
  unbuilt figures, places it in any friendly area, and places a hero token beneath it. The token
  stays under the unit to mark it as a hero and moves with it.
- **[HERO-BW-030]** A hero functions as a normal unit of its type (e.g. it matches Combat cards
  of that type) and has all abilities listed on the Faction Sheet for that unit plus any granted
  by its Leadership card.
- **[HERO-BW-040]** If a player has no friendly area in which the hero can legally be placed (for
  example a ground hero when he controls only flying unit-limit areas), he cannot gain the hero.
- **[HERO-BW-050]** If a player does not have an unbuilt figure of the required type, he may
  destroy a friendly unit of that type in order to gain the hero.
  > He may not destroy a unit to make room for the hero while he still has an unbuilt figure of that
  > type, not even one of that type.
- **[HERO-BW-060]** Heroes are immune to splash damage: a non-hero unit must always be chosen to
  be destroyed by splash damage when possible, and if no other eligible unit exists the splash
  damage is ignored (see `KEY-BG-190`).
- **[HERO-BW-070]** Heroes are immune to the Mind Control ability (`KEY-BW-260`) and to all
  Technology-card abilities that destroy units (e.g. Protoss "Leg Enhancements" or Zerg "Spawn
  Broodling").
  _Clarification (`docs/reference/Ambiguous_rules_HQ_revised.pdf`, "Heroes"): this holds for the text of any
  opponent's card, Hero cards (Gantrithor), Event cards and Leadership cards included._

---

## VAR — Game variants

- **[VAR-BG-010]** **Galactic Conquest variant:** players do not acquire conquest points; the only
  way to win is an Elimination Victory (`WIN-BG-080`).
- **[VAR-BG-020]** Galactic Conquest: before setting up the Event deck, remove the three "The End
  Draws Near" Event cards and return them to the box.
- **[VAR-BG-030]** Galactic Conquest: when the last card of the Event deck is drawn, shuffle all
  Stage III Event cards in the discard pile to form a new Event deck and continue playing.
- **[VAR-BG-040]** The Galactic Conquest variant may be combined with the Team Play variant, playing
  until only one team is left standing.
- **[VAR-BG-050]** **Team Play variant:** used with four or six players; players are divided into
  teams of two. Each player controls his own faction but is allied with a teammate.
- **[VAR-BG-060]** Team Play: determine teammates before setup, then randomly assign each player a
  faction (so two players controlling factions of the same race are not necessarily teammates).
- **[VAR-BG-070]** Team Play seating: teammates sit as far apart as possible. Four players: Team 1,
  Team 2, Team 1, Team 2. Six players: Team 1, Team 2, Team 3, Team 1, Team 2, Team 3.
- **[VAR-BG-080]** Team Play: a player may not attack his teammates nor move into areas controlled
  by a teammate.
  > **Adopted interpretation:** an area is a teammate's while he controls it or has units in it. An
  > opponent's units standing on a teammate's base are neither, and may be attacked.
- **[VAR-BG-090]** Team Play: a teammate's areas are considered enemy areas for all game purposes.
- **[VAR-BG-095]** Team Play, only without the Brood War expansion (official FAQ, "Team Game
  Restriction"): a player may not build a base on a planet if that gives his team a base in every area
  of it.
- **[VAR-BG-100]** Team Play: a teammate's units, bases, and areas do not count toward a player's own
  special victory objective.
- **[VAR-BG-110]** Team Play — Special Victory: if either member of a team achieves its special
  victory objective (during the Check for Special Victory step), the team wins together. Tiebreak by
  each team's total (combined) conquest points, then by the Winning-the-Game tiebreakers combining
  both members' relevant elements.
- **[VAR-BG-120]** Team Play — End-game Victory: the game ends when two or more "The End Draws Near"
  cards are in the common play area at the end of the Play Event Cards step; the team with the most
  combined conquest points wins. Exception: if the Aldaris faction is in play, Aldaris' team
  automatically wins the end-game victory.
- **[VAR-BG-130]** Team Play — Elimination Victory: the game ends when all but one team have been
  eliminated.
- **[VAR-BG-140]** Team Play — Normal Victory: the game ends when one or more teams have accumulated
  a combined total of 30+ conquest points (raised to 40 if the Aldaris faction is in play, except
  Aldaris' own team, which still needs only 30). Tiebreak by combining both members' relevant
  elements.
- **[VAR-BG-150]** _(house rule, not in the rulebook)_ **Undo:** during his turn a player may undo his
  moves one after the other, the last one first, and play on from there.
  > **Adopted interpretation:** it ends with the turn, with a move of another player, and with a move
  > that let anybody see something hidden (a revealed order, a drawn or flipped card, a random result).
  > Such a move can't be undone, nor anything before it. In a battle the turn ends when the opponent has to decide. It
  > goes with every other variant and scenario.
- **[VAR-BG-160]** _(house rule, not in the rulebook)_ **AIs choose last:** AI players choose their
  factions after all other players, in seating order among themselves (changes `SET-BG-020`).
  > **Adopted interpretation:** only the order of that choice changes, not who goes first. A seat that
  > passes from an AI to a person before it has a faction is back in its normal place. It goes with every
  > other variant and scenario, and changes nothing where factions are dealt.
- **[VAR-BG-170]** _(house rule, not in the rulebook)_ **Teams choose factions:** in the Team Play
  variant the players choose their factions as in a normal game, instead of `VAR-BG-060`'s random
  assignment.
  > **Adopted interpretation:** the teams are still set before, and everybody chooses in the normal
  > order (`SET-BG-020`). Teammates may take factions of the same race. It needs Team Play and can't be
  > combined with Randomized Factions (`VAR-BW-160`).

**Brood War optional rules and game modes**

- **[VAR-BW-150]** _(Brood War)_ The Brood War **optional rules** are modular and do **not**
  supersede the core rules. Before setup all players must agree on which options to use; any
  option not agreed upon by everyone is not used. Any number of optional rules may be combined.
- **[VAR-BW-160]** _(Brood War, optional)_ **Randomized Factions:** players do not choose
  factions during setup; instead each is dealt one random Faction Sheet (the new sheets share a
  common back and can be shuffled). The dealt faction is played for the rest of the game.
- **[VAR-BW-170]** _(Brood War, optional)_ **Disposable Special Orders:** a player may always
  execute a special order regardless of how many R&D modules he has, at the cost of permanently
  losing the token. Whenever he executes a special order and cannot or does not wish to place it
  in his Special Order Pool, he removes the token from the game (returned to the box, unusable
  for the rest of the game).
- **[VAR-BW-180]** _(Brood War, optional)_ **More Starting Planet Tokens:** each player receives
  three starting planet tokens (and the corresponding tiles) instead of two during setup, but
  still places only two planets during Galaxy Setup; after each player has placed two, all other
  planet tiles are returned to the box.
  > **Adopted interpretation:** a player may keep any of the three back, and Emperor Arcturus I
  > chooses three planets instead of two.
- **[VAR-BW-185]** _(Brood War, optional)_ **Larger Galaxy:** each player receives three starting
  planet tokens/tiles; after each player has placed two planets, each player (starting with the
  first player, clockwise) places his third planet tile into the galaxy. Players still place only
  a single base (which may be on any of their three planets), the number of conquest points
  required for Normal Victory is raised to **25**, and players do not use their special-victory
  Leadership card. If combined with "No Leadership Cards", each player simply starts with the
  units listed on his special-victory Leadership card.
  > **Adopted interpretation:** the special-victory card can't be chosen at all, so a Larger Galaxy
  > has no Special Victory. The base may wait for the third planet, where it becomes mandatory. In Team
  > Play the team needs 50 points.
- **[VAR-BW-190]** _(Brood War, optional)_ **No Leadership Cards:** each player begins the game
  with his **special-victory** Leadership card, and the "Choose Leadership Cards" steps of setup
  (`SET-BW-075`) and Regrouping (`REGR-BW-107`) are skipped. Additionally, during event-deck
  setup remove "Subtle Planning" (Stage I), "Heroic Strategy" (Stage II), and "Inspiring
  Leadership" (Stage III), then remove **one fewer** than the normal number of random cards from
  each stage (see `SET-BW-065`).
- **[VAR-BW-200]** _(Brood War, game mode)_ **Survival:** a harsher Galactic Conquest variant —
  follow all Galactic Conquest rules (`VAR-BG-010`…`VAR-BG-030`) plus: a player is eliminated if
  at any time he has no bases in play; a destroyed base is removed from the game (returned to the
  box, not rebuildable); and conquest points are not accumulated — each time a player would gain
  a conquest point he instead gains a resource token of his choice (see `RES-BW-105`).
  > **Adopted interpretation:** a player takes the resource tokens owed to him during the Regrouping
  > Phase in which he earned them. The rest of his pieces leave the board with his last base. If the
  > last players left lose their last bases at the same moment, they share the victory.
- **[VAR-BW-205]** _(Brood War, FAQ)_ **Faster Survival:** to shorten a Survival game
  (`VAR-BW-200`), all but three bases of each faction go back to the box at the start, so a player
  builds no more than three bases in the entire game. His starting base is one of the three.
  >
  > _Clarification (official FAQ, "Survival"):_ a player without a base on the active planet may build
  > transports there if he controls an area of it.
- **[VAR-BW-210]** _(Brood War)_ The **game modes** (Survival `VAR-BW-200` and Scenario
  `SCEN-BW-*`) may not be used together with the optional rules (`VAR-BW-150`…`VAR-BW-190`), and
  at most one game mode may be used in a given game.

---

## SCEN — Scenario play & game modes (Brood War)

- **[SCEN-BW-010]** Scenario mode lets players play specific story-based missions instead of a
  normal game. Every scenario follows the general framework in this section plus the "Special
  Rules" and restrictions printed with that individual scenario.
- **[SCEN-BW-020]** Scenario setup replaces normal setup with this sequence: (1) randomly choose
  the first player; (2) each player chooses a faction from those the scenario lists; (3) gather
  faction components (a scenario may start a player with particular buildings or modules);
  (4) place the conquest-point track; (5) place the unused depletion, guard, and resource tokens
  to one side; (6) prepare the Event deck as the scenario directs (remove cards if specified,
  otherwise use it whole), then shuffle each stage and stack Stage I on II on III; (7) perform
  the scenario's specified Galaxy Setup (planets, z-axis routes, bases, and each faction's
  starting units); (8) separate each player's Technology and Combat cards, adding or placing any
  Technology cards the scenario specifies; (9) each player shuffles his Combat deck and draws up
  to his hand limit (normally 6). After factions are chosen, a new player becomes the first
  player as the scenario describes.
- **[SCEN-BW-030]** Victory conditions are defined per scenario; most scenarios use neither
  conquest points nor special victory conditions. Each scenario states what each faction (or team
  of factions) must do to win.
- **[SCEN-BW-040]** Each scenario specifies the first player and the play order (seating); after
  choosing factions, players seat themselves in that order.
- **[SCEN-BW-050]** Counting rounds: when a scenario lasts a set number of rounds, place an unused
  conquest marker on the "1" space of the conquest track during setup and advance it one space at
  the end of each Regrouping Phase.
- **[SCEN-BW-060]** Teams: many scenarios divide the factions into teams, which use the core Team
  Play rules (`VAR-BG-050`…`VAR-BG-140`).
- **[SCEN-BW-070]** Leadership cards are never used in a scenario unless the scenario specifies
  otherwise (e.g. a scenario that starts a player with a particular hero also starts him with the
  matching hero Leadership card).
- **[SCEN-BW-080]** Scenario items: certain scenarios use scenario item tokens. An item is
  carried by placing it beneath a unit; it moves with that unit and, if the unit is destroyed, is
  placed in the area where the unit was destroyed. To pick up an uncarried item, a player must
  control the item's area (friendly units, no enemy units or bases) and, while executing a
  Mobilize order, choose one of his units in that area to carry it. Each unit may carry only one
  item at a time, and a scenario may restrict which units can carry an item.
- **[SCEN-BW-090]** Scenario mode is a game mode: it may not be combined with the optional rules,
  and only one game mode may be used per game (see `VAR-BW-210`).

### Scenarios (Brood War pp. 13–16)

Corrections from the official FAQ (January 2009) are already part of the text below; each is marked
_(FAQ)_. The maps printed with the scenarios are data, in `engine.catalog.Scenarios`.

- **[SCEN-BW-100]** Starting forces: each faction places the units, bases and transports the
  scenario lists on the planet it names, in any areas of that planet that can take them, and gets
  the listed workers. The starting units printed on a Leadership card a scenario hands out are
  ignored _(FAQ)_.
- **[SCEN-BW-110]** Conquest point substitute (Desperate Alliance, Eye of the Storm): whenever a
  player would receive a conquest point, he receives a resource token of his choice instead.
- **[SCEN-BW-120]** Friendly teamplay (The Quest for Uraj & Khalis, Eye of the Storm): players may
  choose not to destroy a teammate's bases in friendly areas, and not to take Resource cards from a
  teammate.

#### The Quest for Uraj & Khalis (4 players)

- **[SCEN-BW-200]** Play order: Queen of Blades (first), Overmind, Tassadar, Arcturus Mengsk.
  Team 1 is the Queen of Blades and Tassadar, Team 2 the Overmind and Arcturus Mengsk. Queen of
  Blades: 2 Zerglings, 1 Hydralisk, the Kerrigan hero, 1 transport and 1 base on Antiga Prime,
  7 workers. Tassadar: 2 Zealots, the Zeratul hero, 1 transport and 1 base on Tarsonis _(FAQ)_,
  7 workers. Overmind: 1 Infested Command Center, 2 Hydralisks, 4 Zerglings, 1 transport, 1 base and
  the Khalis crystal on Torus, 8 workers. Arcturus Mengsk: 1 Vulture, 2 Marines, 1 Firebat,
  1 transport, 1 base and the Uraj crystal on Dylar IV, 8 workers.
- **[SCEN-BW-210]** Event deck: remove the three "The End Draws Near", "Inspiring Leadership" and
  "Subtle Planning", then 10 random Stage I and 11 random Stage II cards. When the Event deck runs
  out, the discarded Stage III cards are shuffled into a new one.
- **[SCEN-BW-220]** Team 1 wins if both crystals are in areas containing friendly bases on Antiga
  Prime and/or Tarsonis, and gains no conquest points.
- **[SCEN-BW-230]** Team 2 wins if Kerrigan and Zeratul are both destroyed, or if it reaches
  20 conquest points.

#### Eye of the Storm (3–6 players)

- **[SCEN-BW-300]** Play order: Jim Raynor (first), Arcturus Mengsk, Queen of Blades, Overmind,
  Aldaris, Tassadar. Team 1 is the two Zerg factions, Team 2 the Terran, Team 3 the Protoss. Queen
  of Blades: 3 Zerglings and 1 base on Paladino Belt; 2 Zerglings, 1 Ultralisk and 1 base on Hydrax
  _(FAQ)_; 2 transports on Torus; 7 workers. Overmind: 2 Zerglings, 1 Hydralisk and 1 base on Avernus
  Station; 2 Zerglings, 1 Lurker and 1 base on Antiga Prime _(FAQ)_; 2 transports and the Overmind
  installation, without its Leadership card, on Avernus Station _(FAQ)_; 7 workers. Jim Raynor:
  1 Vulture, 3 Marines, 1 base and 1 transport on Moria, 9 workers. Arcturus Mengsk: 2 Marines,
  2 Firebats, 1 base and 1 transport on Dylar IV _(FAQ)_, 8 workers. Tassadar: 2 Zealots, 1 Dragoon,
  1 base and 1 transport on Pridewater, 7 workers. Aldaris: 3 Zealots, 1 base and 1 transport on
  Bhekar Ro, 8 workers.
- **[SCEN-BW-310]** Event deck: remove every "The End Draws Near", "Inspiring Leadership",
  "Navigation Error", "Subtle Planning" and "Heroic Strategy". When the Event deck runs out, the
  discarded Stage III cards are shuffled into a new one.
- **[SCEN-BW-320]** Teams 2 and 3 win if they have a friendly unit in the area of the Overmind
  installation at the start of a Regrouping Phase. Team 1 wins if nobody else has by the end of the
  seventh game round. Collateral Damage cannot destroy the installation.
- **[SCEN-BW-330]** Teams 2 and 3 cannot use the starting resources printed on their Faction Sheets.
- **[SCEN-BW-340]** With five players Arcturus Mengsk is left out, with four Tassadar as well, with
  three the Queen of Blades too. The player left alone on a team also gets everything that belongs to
  the unused faction of his race: its starting forces and workers, its figures, transports and
  workers (treated as his own colour), and its order tokens. Whenever he would place one order he
  places two, eight in a Planning Phase. He uses only his own Combat and Technology decks _(FAQ)_.
- **[SCEN-BW-350]** With three players the Overmind may also use the starting resources printed on
  the Queen of Blades' Faction Sheet.

#### Desperate Alliance (2 players)

- **[SCEN-BW-400]** Play order: Jim Raynor (first), Overmind. Jim Raynor: the Jim Raynor hero,
  3 Marines and 1 base on Dylar IV (the base not in the conquest point area), the Air Support module,
  8 workers; he draws 6 Combat cards and puts both Bunkers into his hand. Overmind: 3 Zerglings and
  1 base on Pridewater, 3 Zerglings and 3 Hydralisks on Bhekar Ro, 6 workers. Nobody starts with a
  transport.
- **[SCEN-BW-410]** The Event deck is not used. At the end of setup each player secretly takes four
  of six cards; the rest return to the box. Jim Raynor: Scouting Party, Defensive Strategy, Retreat
  (Stage I), Flawless Defense Plan, Retreat (Stage II), Unconventional Strategy. Overmind: Preemptive
  Action, Scouting Party, Aggressive Strategy, Flawless Attack Plan, Double Time, Air Support. In each
  Play Event Cards step a player executes one of the four he has not used yet, no Stage II card before
  all his Stage I cards.
- **[SCEN-BW-420]** Whenever a player would draw an Event card, he draws two Combat cards instead.
- **[SCEN-BW-430]** The Overmind can only build Zerglings, Hydralisks and Mutalisks; Jim Raynor only
  Marines, Firebats, Medics and Vultures. Both may also use the figures of the other faction of their
  race.
- **[SCEN-BW-440]** Bunker repair: when Jim Raynor uses a special research order, he may spend 1 gas
  to take a Bunkers card from his deck or discard pile into his hand.
- **[SCEN-BW-450]** Entrenched Terrans: when Jim Raynor defends, an area with a guard token counts as
  having a base of his for playing Bunkers.
- **[SCEN-BW-460]** The bridge: to move from Antiga Prime to an area of Dylar IV without conquest
  points, a player must control the conquest point area of Dylar IV. No base can be built in or moved
  to that conquest point area.
- **[SCEN-BW-470]** The Overmind wins if the Terran base on Dylar IV or the Jim Raynor hero is
  destroyed. Jim Raynor wins if the Overmind has not won by the end of the fifth game round.

#### Trump Card (3 players)

- **[SCEN-BW-500]** Play order: Arcturus Mengsk (first), Jim Raynor, Aldaris. Jim Raynor: the Jim
  Raynor hero, 2 Marines, 1 Firebat, 1 Wraith and 1 base on Bhekar Ro, 8 workers. Arcturus Mengsk:
  2 Marines, 2 Firebats, 1 Vulture and 1 base on Dylar IV, 7 workers, the level II Barracks. Aldaris:
  2 Zealots, 1 Scout, the Fenix hero and 1 base on Pridewater, 8 workers. The Overmind, played by
  nobody: 2 Zerglings, 1 Hydralisk and 1 base each on Antiga Prime and Tarsonis, 6 workers, the
  Endless Hunger Leadership card, the level I Spire, and a transport on each of Torus–Dylar IV,
  Torus–Tarsonis and Torus–Antiga Prime.
- **[SCEN-BW-510]** Event deck: remove only Navigation Error x2, Refinery Bombardment x2, Advanced
  Reconnaissance x2, Versatile Strategy x2, Subtle Planning and Encrypted Data Chip (Stage I);
  Industrial Strategy, Refinery Sabotage x2, Rich Vein x2, Saboteur x2, Xel'Naga Artifact and one
  Heroic Strategy (Stage II); Materials Shortage, Informant x2, Double Time x2, Accelerated Progress
  x2 and Inspiring Leadership (Stage III).
- **[SCEN-BW-520]** Arcturus Mengsk wins with 12 conquest points, or once two "The End Draws Near"
  have been played. Aldaris wins if every Zerg base has been destroyed. Jim Raynor wins if the
  Confederate base on Dylar IV is destroyed or a Zerg unit moves to Dylar IV. Neither of these two
  gains conquest points.
- **[SCEN-BW-530]** Aldaris may not place orders on Dylar IV.
- **[SCEN-BW-540]** The Jim Raynor hero starts carrying the Psi Emitter, and nobody else can carry it.
  It is placed on the planet by itself as soon as he reaches Dylar IV.
- **[SCEN-BW-550]** The Overmind's figures are built and defended by the Jim Raynor player, but are
  not his forces, and he may not mobilize into an area with Overmind units or bases.
- **[SCEN-BW-560]** Overmind transports cannot be destroyed, moved, or used to evade Air Support, and
  no more can be built.
- **[SCEN-BW-570]** Overmind turn: before each Planning Phase the Overmind executes one Build order on
  each planet with a Zerg base, with its own workers and resources and by the normal rules except the
  build limits. Once the Psi Emitter is on Dylar IV, it first executes one Mobilize order on Torus or
  Dylar IV; instead of starting a battle, its units eliminate every non-Zerg unit in the one enemy
  area they may enter.
- **[SCEN-BW-580]** Overmind bases are destroyed like any other, but only while no Overmind unit is on
  the planet.
- **[SCEN-BW-590]** When Overmind units defend, the Jim Raynor player decides for them. He draws as
  many Overmind Combat cards as it has units there plus two, and discards them all after the battle.
  Overmind units that must retreat or withdraw are destroyed.
