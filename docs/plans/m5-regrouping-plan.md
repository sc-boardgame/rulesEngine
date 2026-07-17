# M5 build-order plan — detailed record

This file is the full detail behind `docs/implementation-plan.md`'s condensed M5 section, in the same
spirit as `docs/plans/m4-build-order-plan.md`. Read `docs/implementation-plan.md`'s M5 entry first for the short
version; come here for the rule text, the codebase findings that drove the split, the design
decisions locked in with the user, and the rationale.

## Why M5 was split

`docs/implementation-plan.md`'s M5 bundles the entire Regrouping Phase (ten steps, `REGR-BG-*`) plus
the whole `WIN-BG-*` win-condition family into one milestone with a single exit criterion — and
that exit criterion is explicitly **"first vertical slice complete."** Regrouping is the least
uniform phase built so far: some of its ten steps are fully automatic (no player decides
anything), two are genuinely interactive (event cards, hand-limit discard), and the win-condition
checks that hang off it (`WIN-BG-*`) introduce a state shape — "the game is over" — that nothing
in `docs/architecture.md` has designed yet. Splitting this into one undifferentiated milestone risks
repeating M3's `PLAN-BG-015` miss or M4's obstruction detour, where a real gap surfaces only after
code already shipped around it. This plan inventories the rule-ID scope, the concrete codebase
gaps M5 has to close, the three design decisions the user made explicitly, and the resulting
seven-sub-milestone split.

## Confirmed scope boundary (base game only; Brood War ignored throughout)

M5 owns the Regrouping Phase end-to-end (`REGR-BG-*`, the ten-step base-game order — not
`REGR-BW-015`'s eleven), the win-condition family (`WIN-BG-*`), and closing the
`Flow.firstPlayer`/turn-rotation gap described below.

**Explicitly out of scope, confirmed by precedent already set in M4:**
- Special Victory's actual per-faction objective conditions (`WIN-BG-040`, `REGR-BG-130`) — no
  catalog data models a faction's special-victory condition at all (same category of gap M4.5
  punted `UNIT-BG-010`/`020`/`040`/`080` on: the data doesn't exist yet). The step still runs and
  is rule-ID-cited, but it can never fire — documented, not silently skipped.
- All Brood War additions (`REGR-BW-*`, `WIN-BW-045`, Leadership, installations, the Special Order
  Pool) — **M12** scope, confirmed by `docs/implementation-plan.md`.
- Real per-card Event-card effects (an executed card's actual text) — the effect/hook system
  doesn't exist until M8, so every executed Event card resolves as a content-free no-op this
  milestone, mirroring M4.4 shipping `BuildFrame`'s sub-steps content-free before M4.5 filled them
  in. `EventCardDef`'s `kind`/`stage`/`keepInPlayArea` (below) are real, load-bearing catalog data
  even though the *effect text* itself is still unmodeled.
- Real Setup/Galaxy (`GAL-BG-*`, `SET-BG-*`) — **M6** scope; M5, like M3/M4, keeps testing against
  `GameStateBuilder` fixtures.

## Full base-game rule inventory (verbatim, BG only)

### The Regrouping Phase order (`REGR` prefix)

- **REGR-BG-010** The Regrouping Phase resolves ten steps in order: (1) Destroy Bases and
  Transports, (2) Lose Resource Cards, (3) Gain Resource Cards, (4) Retrieve Workers, (5) Gain
  Conquest Points, (6) Check for Normal Victory, (7) Check for Special Victory, (8) Play Event
  Cards, (9) Discard Combat Cards, (10) Pass the First Player Token.
- **REGR-BG-020** Step 1 (bases): simultaneously, any base in an area that also contains an enemy
  unit is destroyed.
- **REGR-BG-030** Step 1 (transports): after bases are destroyed, any transport that no longer has
  at least one friendly base on either of the two planets it connects is destroyed.
- **REGR-BG-040** Step 2: for each Resource card a player holds, he keeps it only if he has a base
  on the corresponding planet **and** the corresponding area contains no enemy unit or base;
  otherwise he loses that Resource card, returning it to the Resource deck.
- **REGR-BG-050** Step 2: if a player loses all Resource cards for a planet because he has no base
  there, he loses them all for that planet. (A corollary of `REGR-BG-040`'s own per-card check,
  not independent logic — see "Decisions locked in" below.)
- **REGR-BG-060** Step 2: any workers present on a Resource card when it is lost are immediately
  destroyed.
- **REGR-BG-070** Step 3: for each planet where a player has a base, he gains the Resource card for
  every friendly area on that planet (if not already held).
- **REGR-BG-080** Step 3: if a player is the only player with a base on a planet, he also gains the
  Resource card for each empty area on that planet.
- **REGR-BG-090** Step 3: a Resource card gained for a partially-depleted area is taken with its
  partially-depleted (yellow) side up; otherwise normal side up.
- **REGR-BG-100** Step 4: players return all workers from their unavailable-workers area and from
  all Resource cards (including permanent resources) to their Worker Pool.
- **REGR-BG-110** Step 5: each player gains conquest points equal to the sum of the conquest point
  values of all areas he controls (each conquest area shows a numeral in its conquest point icon).
- **REGR-BG-120** Step 6: if one or more players have 15+ conquest points, the game ends
  immediately and the player with the most conquest points wins (`WIN-BG-*`).
- **REGR-BG-130** Step 7: if any player has achieved his faction's special victory objective, the
  game ends immediately and that player wins (`WIN-BG-*`).
- **REGR-BG-140** Step 8: players simultaneously and secretly read the Event cards they drew this
  round. Then, clockwise from the first player, each player may execute **one** of his Event
  cards; his remaining Event cards are revealed and discarded without effect.
- **REGR-BG-150** Step 8: an executed Event card is discarded after resolution unless it instructs
  the player to keep it in his play area.
- **REGR-BG-160** Step 8: a player who drew one or more "The End is Near" Event cards **must** play
  one this step (discarding any other Event cards without effect); if he holds more than one, he
  resolves all of them one at a time.
- **REGR-BG-170** Step 8: a resolved "The End Draws Near" Event card is not discarded but placed in
  the common play area as a warning the game is nearing its end (`WIN-BG-*`).
- **REGR-BG-180** Step 9: each player discards Combat cards of his choice down to his hand limit of
  six (Terran factions have a hand limit of eight). Cards in a player's play area do not count.
- **REGR-BG-190** Step 10: the first player passes the first player token to the player on his
  left.

Round structure context (not M5 rules themselves, cited for the transitions M5 has to emit):
`RND-BG-020` (three phases), `RND-BG-050` (Regrouping's own one-line summary).

### Winning the game (`WIN` prefix)

- **WIN-BG-010** A game can end in one of four ways: Normal Victory, Special Victory, End-game
  Victory, or Elimination Victory.
- **WIN-BG-020** Normal Victory: at the end of Regrouping Step 6, if one or more players have 15+
  conquest points, the game ends immediately and the player with the most conquest points wins.
- **WIN-BG-030** Normal Victory tiebreakers (in order): most total resources (individual gas +
  minerals, not card count); then most areas controlled; then most bases in play; then most
  workers in the Worker Pool. If still tied, the tied players share the victory.
- **WIN-BG-040** Special Victory: at the end of Regrouping Step 7, if any player has achieved his
  faction's special victory objective, the game ends immediately and that player wins. **(Out of
  scope — no catalog data models a faction's objective; see above.)**
- **WIN-BG-050** If two or more players achieve special victory in the same Step 7, most conquest
  points wins; if tied, Normal Victory tiebreakers. **(Vacuous while `WIN-BG-040` can never fire —
  cited for completeness, not implemented as live logic.)**
- **WIN-BG-060** Stage III restriction: most special victory objectives may only be fulfilled
  during Stage III — checked only if the top card of the Event deck is a Stage III card. **(The
  gating condition — "is the top card Stage III" — is real, implementable logic once
  `EventCardDef.stage` exists; what it gates, `WIN-BG-040`, is not.)**
- **WIN-BG-070** End-game Victory: at the end of Regrouping Step 8, if two or more "The End Draws
  Near" cards are in the common play area, the game ends immediately and the player with the most
  conquest points wins (Normal Victory tiebreakers apply).
- **WIN-BG-080** Elimination Victory: if all players but one have been eliminated, the remaining
  player wins.
- **WIN-BG-090** A player is eliminated immediately if at any point he has no bases and no units on
  the board.
- **WIN-BG-100** An eliminated player may not qualify for any victory condition, may not place
  orders, may not play Event cards, and may not otherwise affect the game. Any of his orders
  remaining in stacks are discarded without effect when they reach the top.
- **WIN-BG-110** Aldaris exception: while Aldaris is in play, all other players need 20 conquest
  points for a Normal Victory (Aldaris still needs only 15).
- **WIN-BG-120** Aldaris exception: while Aldaris is in play, only Aldaris can achieve an End-game
  Victory; if two-plus "The End Draws Near" cards are revealed and Aldaris is in play, Aldaris wins
  regardless of others' conquest points.
- **WIN-BG-130** The Aldaris special objective does not affect other factions' special victory or
  the elimination condition.

Tie-in, already implemented (`CORE-BG-030`): "a player controls an area if it contains his own
units and/or bases and no enemy units or bases" — `WIN-BG-030`'s "areas controlled" tiebreaker and
`REGR-BG-110`'s conquest-point sum both read this directly; no new control primitive needed.

## Codebase findings that drove the split

### Finding 1 — `Flow.firstPlayer` is a fully inert field today; `REGR-BG-190` will silently do
nothing unless this is fixed

`Flow` already carries both `firstPlayer` and `turnOrder`, and `firstPlayer`'s own Javadoc already
says it's "genuinely stateful once player elimination can skip seats, so it can't be recomputed
from `round` by formula" — but nothing reads it. Grepping the codebase today:

- `Decider.decidePlaceOrder` seeds `Event.ExecutionPhaseBegan`'s first-to-act player from
  `state.flow().turnOrder().get(0)` (`Decider.java:177`), not `flow.firstPlayer()`.
- `Decider.expectedPlacer` seeds the very first Planning-Phase placer the same way
  (`Decider.java:704`).
- `Applier.applyOrderPlaced`'s `fullPlacementSchedule(flow.turnOrder())` (`Applier.java:92`) builds
  the whole round's placement cycle straight off `turnOrder`, again ignoring `firstPlayer`.
- Every single `withFlow(...)` call across `Applier` copies `flow.firstPlayer()` through
  unchanged — nothing has ever assigned it a new value, because nothing needed to before a round
  could end.

This has been harmless through M1–M4 only because every fixture and every test happens to have
`turnOrder.get(0)` already equal to `firstPlayer`. The moment `REGR-BG-190` actually rotates
`firstPlayer` for round 2, this becomes a live bug: Planning and Execution will keep starting from
`turnOrder[0]` forever, silently ignoring the rotation. **M5 must fix this as part of implementing
`REGR-BG-190`** — every "who starts this cycle" computation needs to resolve `turnOrder` rotated to
begin at `firstPlayer`'s index, not index 0 unconditionally.

### Finding 2 — no terminal/"game over" state exists anywhere in `Flow`/`Frame`

`Frame`'s sealed interface is `PlanningFrame | ExecutionFrame | BuildFrame` today; nothing
represents "the game has ended." **Locked in with the user:** a new `Frame.GameOverFrame(kind,
winners)` variant (see "Decisions locked in").

### Finding 3 — Event cards carry zero catalog data

`state.EventCard`/`EventCardLocation` (M1) model *where* a card is, but nothing about *what kind*
it is. There is no `EventCardDef` at all — `Catalog` has no `Map<EventCardId, EventCardDef>` (or
equivalent) the way it has `CardDef` for Combat/Technology cards. Without this, `REGR-BG-160`
("must play a drawn 'The End is Near' card"), `REGR-BG-170` ("The End Draws Near" → common play
area), and `WIN-BG-060`/`070` (Stage III gating, End-game Victory) have no way to distinguish a
drawn card from any other. **Locked in with the user:** add a minimal `EventCardDef` (see
"Decisions locked in").

### Finding 4 — no per-area conquest-point data, no per-faction combat-card hand limit

`PlanetDef` (M1) is `(id, printedName, areaCount)` — an area-count stub, same "illustrative, real
data arrives at M6" status `ConstructionQuery`'s own Javadoc already documents for connector
layout. Nothing gives an area a conquest-point value, so `REGR-BG-110`/`WIN-BG-020` have nothing to
sum. Separately, `REGR-BG-180`'s hand limit (6, or 8 for Terran) has no catalog home — `Catalog`
already solved the identical "per-faction printed number" shape for order-token counts
(`normalOrderTokenCounts`) and per-faction unit/building/worker/base/module costs (M4.1), so this
is the same pattern, not a new one.

### Finding 5 — Aldaris is already a modeled base-game leader; `WIN-BG-110`/`120` are cheaper than
they look

`CatalogFixtures.leaders()` already maps `aldaris` → `Faction.ALDARIS`, one of the six base-game
leaders (two per race) already fixture-registered — Aldaris is **not** Brood War content in
this codebase's own catalog, contrary to a first-glance assumption. Since `PlayerId` **is** the
leader's name (`docs/architecture.md` §4's id convention), "is Aldaris in play" is just
`state.players().containsKey(new PlayerId("aldaris"))` — no new catalog data needed at all.
`WIN-BG-110`/`120` are therefore in scope for M5, not deferred as Brood War content.

### Finding 6 — Steps 1–4 (and 5–7) need no player command at all; this is the first real use of
`docs/architecture.md` §3.1's predicted (and still unbuilt) `react()` cascade

`docs/architecture.md` §3.1 predicts a private `decide`-internal cascade loop "when a future fact is
only decidable once an earlier fact in the same command is already settled," guessing it would
first be needed at "M6's setup shuffles at the earliest, more likely M8's combat hooks." Regrouping
Steps 1→4 are exactly this shape, earlier than that guess: transports (Step 1b) can only be
evaluated for destruction once bases (Step 1a) have already been folded; lost/gained Resource
cards (Steps 2–3) depend on the post-Step-1 base picture; conquest points (Step 5) depend on the
post-Step-4 board. None of these steps ever needs a player's input — they're a deterministic
function of the state Regrouping was entered with. **Locked in with the user (implicitly, via the
sub-milestone split below):** the whole Steps 1–7 chain folds automatically inside one `decide`
call once `Event.RegroupingPhaseBegan` fires, using exactly the local-scratch-state-fold-and-repeat
shape `resolveObstruction` (M4.7) already established — the second real user of that pattern, not
a new one invented for M5.

## Decisions locked in

Three explicit design questions were put to the user; answers below, plus the design calls made by
the plan itself (mirroring how M4.1's Gap 3 and M4.5's three corrections were recorded).

1. **Game-over representation:** a new sealed `Frame.GameOverFrame(VictoryKind kind, Set<PlayerId>
   winners)`, pushed as the new stack top the instant any victory condition fires. `winners` is a
   `Set`, not a single `PlayerId`, so it covers `WIN-BG-030`'s "tied players share the victory" and
   `WIN-BG-080`'s single-survivor Elimination Victory with the same shape. Once on top, `Decider`
   refuses every subsequent command with a new `Rejection.GameOver` — checked once, at the very top
   of the public `decide` dispatcher (the same seam `resolveObstruction`, M4.7, already
   established), before any command-specific branch runs.
   ```java
   enum VictoryKind { NORMAL, END_GAME, ELIMINATION }
   // no SPECIAL variant yet — WIN-BG-040 is out of scope this milestone (Finding above);
   // adding VictoryKind.SPECIAL is real work for whichever milestone gives Special Victory
   // real per-faction conditions, not a speculative enum value sitting unused today.
   record GameOverFrame(VictoryKind kind, PSet<PlayerId> winners) implements Frame {}
   ```
2. **Event-card depth:** add a minimal, real `EventCardDef`:
   ```java
   public record EventCardDef(EventCardKind kind, Stage stage, boolean keepInPlayArea) {}
   public enum EventCardKind { NORMAL, END_IS_NEAR, END_DRAWS_NEAR }
   public enum Stage { I, II, III }
   ```
   enough to implement `REGR-BG-150`/`160`/`170` and `WIN-BG-060`/`070` for real. Executing a
   `NORMAL` card is still a content-free no-op (discarded unless `keepInPlayArea`) — real per-card
   effect text waits for the hook system (M8+), the same split M4.4→M4.5 already used for Build
   sub-steps.
3. **Elimination scope:** full continuous `WIN-BG-090`/`100` (not Regrouping-Step-1-only), because
   M4.6's voluntary `DestroyUnit`/`DestroyBase`/`DestroyTransport` can already zero a player out
   today, outside Regrouping entirely. **Explicitly sequenced as the milestone's own last
   sub-milestone**, per direct instruction — mirroring M4.7's own sequencing (obstruction was the
   one sub-milestone that changed `decide`'s internal dispatch shape, done last, after the rest of
   the order-execution machinery already worked). M5.7 is the same kind of cross-cutting,
   dispatch-seam change, and lands after M5.1–M5.6 already close the round loop.

Additional design calls made by this plan, following established precedent rather than inventing
new shapes:

4. **`REGR-BG-050` is not separate logic.** It's a plain-English restatement of what `REGR-BG-040`'s
   own per-card check already implies (no base on the planet ⟹ every card on that planet fails the
   "has a base on the corresponding planet" test) — implemented once, cited under both rule IDs,
   not as two code paths.
5. **Steps 1–4's destruction reuses M4.6's existing `Event.UnitDestroyed`/`BaseDestroyed`/
   `TransportDestroyed`**, generalizing their Javadoc off "player voluntarily destroyed" framing
   rather than minting parallel Regrouping-only event types for the identical state change. This
   follows the precedent `Event.OrderReturned` already set (one event shape, reused across the
   real-execution and Event-card-forfeiture producers) — the fact recorded ("this base is gone")
   doesn't change shape because a game rule, rather than a player, caused it.
6. **New events needed, no existing analog:** `ResourceCardLost(player, card)`,
   `ResourceCardGained(player, card)` (`decide` reads `Planet.depletion` to know which side is up
   per `REGR-BG-090` — no new field on `ResourceCard` itself, consistent with "no redundant state"),
   `WorkersRetrieved(player)`, `ConquestPointsGained(player, amount)`,
   `RegroupingPhaseBegan`/`RegroupingStepAdvanced` (mirroring `ExecutionPhaseBegan`/
   `BuildStepAdvanced`'s existing shape), `EventCardsRevealedToOwner(player, cards)` (the private,
   owner-only reveal — see #7), `EventCardExecuted(player, card, kept)`,
   `EventCardsDiscardedUnexecuted(player, cards)`, `CombatCardsDiscarded(player, cards)`,
   `FirstPlayerPassed(next)`, `PlanningPhaseBegan(firstPlayer, pending)` (closing this milestone's
   version of the "next round's Planning Phase needs its own explicit event" gap flagged in
   `docs/implementation-plan.md`'s M5 entry — the M6 entry's game-start version of the same gap is out
   of scope here). `pending` is `decide`'s freshly-computed full placement schedule for the new round
   (seating order rotated to `firstPlayer`, cycled `Catalog.ordersPerRound` times — a new `PLAN-BG-010`
   catalog fact, replacing today's hardcoded `Applier.ORDERS_PER_PLAYER`/`fullPlacementSchedule`), so
   `Applier` installs `Frame.PlanningFrame(event.pending())` verbatim with zero `Catalog` dependency of
   its own — closing the standing violation where `Applier.applyOrderPlaced`'s empty-stack branch
   re-derives this schedule itself instead of installing a fact `decide` already computed.
   `GameEnded(kind, winners)` (folds `Frame.GameOverFrame`).
7. **The Event-card step (`REGR-BG-140`) does *not* need `docs/architecture.md` §5's general reusable
   commit/reveal frame**, despite being one of that section's own three named examples. On
   inspection, nothing here requires synchronizing *between* players: the "simultaneous secret
   read" is really N independent, order-irrelevant private reveals (each player learns his own
   drawn cards' identities — genuinely new knowledge, since `DrawnUnread` is hidden even from its
   own owner — but nobody needs to wait on anybody else for it), so it auto-cascades exactly like
   Steps 1–4 the moment Step 8 opens. What follows — "clockwise, each player may execute one" — is
   a strictly sequential, fully public turn order, the same *shape* `PlanningFrame`/`ExecutionFrame`
   already use (a `PlayerId` queue cursor on the frame), not a simultaneous-commit structure at all.
   Building the general primitive now, for a single call site that turns out not to need
   simultaneity, would be exactly the speculative-abstraction CLAUDE.md's top-level guidance warns
   against — deferred until a genuine second consumer (face-down combat cards, M8; Leadership
   selection, M12) actually needs synchronized multi-player commit/reveal.
8. **The hand-limit discard step (`REGR-BG-180`) also gets a bespoke shape, not the general
   primitive** — a `PSet<PlayerId>` "still owes a discard" roster on `RegroupingFrame` (order
   genuinely doesn't matter here, unlike Step 8's turn order, since no player's discard choice can
   affect another's legality), cleared as each player submits `Command.DiscardCombatCards` with
   zero or more cards. A player already at-or-under his hand limit is removed from the roster
   automatically when the step opens (no forced empty command needed from him) — mirroring how
   `ExecutionTurnQuery.nextTurn` already silently skips a player with nothing to do
   (`EXEC-BG-080`'s precedent) rather than requiring a no-op command.

## The seven sub-milestones

### M5.1 — Catalog data & the `Flow.firstPlayer` fix

**Rules:** none directly (infrastructure the rest of M5 depends on) — but unblocks `REGR-BG-110`
(conquest points), `REGR-BG-180` (hand limit), `REGR-BG-190`/`RND-BG-*` (rotation), and
`WIN-BG-060`/`160`/`170` (Event-card kind/stage).

**Work:**
- `PlanetDef` grows a per-area conquest-point field (e.g. `List<Integer> conquestPointValues`,
  0 where an area has no icon) — same "illustrative but real-shaped" stub status
  `ConstructionQuery`'s Javadoc already documents for this record, extended rather than replaced.
- New `Catalog.eventCards: Map<EventCardId, EventCardDef>` (`kind`/`stage`/`keepInPlayArea`, per
  "Decisions locked in" #2) plus `CatalogFixtures` entries covering all three `EventCardKind`s.
- New `Catalog.combatCardHandLimit: Map<Faction, Integer>` (6 default, 8 Terran) — same shape as
  `normalOrderTokenCounts`.
- **Fix `Flow.firstPlayer`'s inertness (Finding 1):** `Decider.decidePlaceOrder`,
  `Decider.expectedPlacer`, and `Applier.applyOrderPlaced`'s `fullPlacementSchedule` all rotate
  `turnOrder` to start at `firstPlayer`'s index, not hardcode index 0. Add a small
  `RoundQuery.seatingOrder(state)`-style helper (or fold into `ExecutionTurnQuery`) so this logic
  lives in exactly one place rather than being re-derived three times.
- Serialization round-trip test for the two new catalog record shapes (they're non-serialized
  catalog data, so this is really "does `CatalogExporter` handle them," not a `GameState`
  round-trip — see M5's Verification section).

**Exit:** the new catalog fields exist, are covered by `CatalogFixtures`, and export cleanly
through `CatalogExporter`; a regression test proves `firstPlayer` (not `turnOrder[0]`) now
determines the Planning/Execution starting player when the two differ.

**As implemented:** per-area conquest-point values landed on `PlanetDef` (`REGR-BG-110`/
`WIN-BG-020`), a real `EventCardDef` (`kind`/`stage`/`keepInPlayArea`), and per-faction
`Catalog.combatCardHandLimit` (`REGR-BG-180`) — infrastructure the rest of M5 depended on, no rule
IDs cited as implemented yet at this sub-milestone. `Flow.firstPlayer` was fixed for real: a new
`RoundQuery.seatingOrder` rotates `turnOrder` to start at `firstPlayer`, used by
`Decider.decidePlaceOrder`/`expectedPlacer` and `Applier.applyOrderPlaced`.

### M5.2 — `RegroupingFrame`/`GameOverFrame` skeletons & the Execution→Regrouping transition

**Rules:** `REGR-BG-010` (the step sequence itself), the phase-transition half of `RND-BG-020`.

**Work:**
- `Frame.RegroupingFrame(step, ...)` — a monotonic step cursor mirroring `BuildFrame`'s shape
  (docs/architecture.md §5's own prediction), content-free at this sub-milestone (every step is a
  stub no-op advance).
- `Frame.GameOverFrame(kind, winners)` (Decisions locked in #1) and the `decide`-dispatch guard
  that refuses everything once it's the stack top (`Rejection.GameOver`) — introduced now, even
  though nothing pushes it until M5.4, so every later sub-milestone can rely on the guard already
  being live (same reasoning M4.2 introduced the `ExecutionFrame` shape before M4.3–M4.7 filled in
  its real behavior).
- `Event.RegroupingPhaseBegan` — emitted by `decide` alongside whatever event closes out the
  Execution Phase's last order (mirroring `ExecutionPhaseBegan`'s existing precedent exactly).
  `Applier` replaces the stack top with a fresh `Frame.RegroupingFrame` at its first step.
- `Event.RegroupingStepAdvanced(step)` (mirrors `Event.BuildStepAdvanced`) for the stub steps.

**Exit:** the last order of the Execution Phase returning pushes a `RegroupingFrame` (no
`ExecutionFrame` left on the stack); `GameOverFrame`'s refuse-everything guard is unit-tested
directly (construct a state with it on top, assert every `Command` variant is refused) even though
nothing in the engine can produce that state yet.

**As implemented:** the Execution Phase's last order returning emits `Event.RegroupingPhaseBegan`
(mirroring `ExecutionPhaseBegan`) across all three closing branches (`ExecuteOrder`'s no-op return,
`PassBuildStep`'s last sub-step, `TakeEventCardOption`'s forfeiture); `Applier` folds it into a
content-free `RegroupingFrame` at the first of ten fixed steps, with `Event.RegroupingStepAdvanced`
to advance through the rest once M5.3+ fill them in. `Frame.GameOverFrame(VictoryKind,
PSet<PlayerId>)` and its `WIN-BG-010` refuse-everything dispatch guard (`Rejection.GameOver`)
landed at the same seam `resolveObstruction` occupies, even though nothing pushed the frame for
real until M5.4/M5.5/M5.7.

### M5.3 — Steps 1–4: the automatic destroy/lose/gain/retrieve cascade

**Rules:** `REGR-BG-020`/`030`/`040`/`050`/`060`/`070`/`080`/`090`/`100`.

**Work:**
- New `engine.query.RegroupingQuery` (mirrors `ConstructionQuery`'s house style): per-area
  friendly/enemy checks reused from `ConstructionQuery` where possible, plus the new predicates
  Steps 2–3 need (does a Resource card's owner still have a base on its planet; is a player the
  sole base-holder on a planet, for `REGR-BG-080`'s empty-area grant).
  Steps 2-3-4 are folded once, in `RegroupingPhaseBegan`, via `Decider`'s cascade-loop.
- Reuses `Event.UnitDestroyed`/`BaseDestroyed`/`TransportDestroyed` for Step 1 (Decisions locked in
  #5, Javadoc generalized off "voluntary").
- New events: `Event.ResourceCardLost(player, card)`, `Event.ResourceCardGained(player, card)`
  (`decide` reads `Planet.depletion` for which side is up, per `REGR-BG-090` — no new field on
  `ResourceCard`), `Event.WorkersRetrieved(player)`.
- The cascade seam: `decide` folds Step 1's events against a local scratch copy, checks Step 2's
  predicates against the post-Step-1 state, folds those, checks Step 3 against the post-Step-2
  state, and so on through Step 4 — the same local-fold-and-recheck shape `resolveObstruction`
  (M4.7) established, applied to a *sequence* of steps instead of a *repeated* single check.

**Exit:** a fixture where a base loses its only defender mid-round correctly cascades through
transport destruction → Resource-card loss → the surviving-player's Resource-card gain → worker
retrieval, all inside one `reduce` call, with no command needed beyond whatever closed out
Execution.

**As implemented:** the first real use of the predicted-but-unbuilt cascade-loop seam
(`docs/architecture.md §3.1`) applied to a fixed step *sequence* rather than `resolveObstruction`'s
own repeated single check. New `engine.query.RegroupingQuery` (per-area friendly/enemy/empty/
sole-base-holder predicates, mirroring `ConstructionQuery`'s house style) and new sibling
`RegroupingDecider`/`RegroupingApplier` classes (promoted out of `Decider`/`ExecutionApplier`,
where M5.2 had temporarily parked the phase-began/step-advance folds for lack of a sibling yet) —
`Decider`'s public `decide` seam folds `RegroupingDecider.resolveSteps1Through4` in immediately
once a command's own events leave the flow stack on a freshly-opened `RegroupingFrame` at its
first step, so the whole cascade completes inside the same `reduce` call that ended the Execution
Phase. Reuses M4.6's `UnitDestroyed`/`BaseDestroyed`/`TransportDestroyed` for Step 1's rule-driven
(not voluntary) destruction; three new events — `ResourceCardLost`/`ResourceCardGained`/
`WorkersRetrieved` — cover Steps 2–4, all fully public per the view projector. `REGR-BG-090`'s
partially-depleted-side fact needn't be carried on `ResourceCardGained` at all — it's already
`Planet.depletion`, read directly wherever a card's yield matters, never duplicated onto the card
itself. `Event.WorkersRetrieved` is only ever emitted for a player who actually has something to
retrieve, matching the codebase's standing precedent against emitting no-op events. Step 3's gain
iterates catalog-defined Resource cards only (`Catalog.resourceCards()` keys), not every area
`0..areaCount-1` of a planet — `CORE-BG-100` means not every area has a Resource card at all.

### M5.4 — Steps 5–7: conquest points, Normal Victory, Special Victory (stub) → `GameOverFrame`

**Rules:** `REGR-BG-110`/`120`/`130`, `WIN-BG-010`/`020`/`030`/`050`/`060`/`080` (partially — the
Elimination half of `080` waits for M5.7)/`090` (cited, not enforced continuously yet)/`110`/`120`/
`130`.

**Work:**
- `Event.ConquestPointsGained(player, amount)` — `decide` sums `RegroupingQuery`'s per-area
  conquest values over areas the player controls (`CORE-BG-030`, already implemented).
  `WIN-BG-110`: Aldaris's presence (`state.players().containsKey(new PlayerId("aldaris"))`, Finding
  5) raises the Normal Victory threshold to 20 for every other player, still 15 for Aldaris itself.
- Normal Victory check (`WIN-BG-020`): any player at/above their threshold → compute winner(s) via
  `WIN-BG-030`'s tiebreaker chain (total resources → areas controlled → bases in play → workers in
  pool → share the victory) → emit `Event.GameEnded(NORMAL, winners)`, folded by `Applier` into
  `Frame.GameOverFrame`.
- Special Victory (Step 7, `WIN-BG-040`): runs as a documented no-op — the step advances, cited
  against its rule IDs, but the check can never fire (Finding: no per-faction objective data).
  `WIN-BG-060`'s Stage III gate is still implemented for real (reads `EventCardDef.stage` off the
  event deck's top card) even though what it would gate is stubbed — keeps the logic honest for
  whenever Special Victory's real conditions land.

**Exit:** a fixture with a player at 15+ (and separately, one with Aldaris in play needing 20)
correctly ends the game with the right winner(s), including a tie-share fixture exercising the
full `WIN-BG-030` tiebreaker chain; a fixture below every threshold instead advances cleanly into
Step 7 and then Step 8 without a spurious `GameOverFrame`.

**As implemented:** the first real push of `Frame.GameOverFrame`. `RegroupingDecider`'s M5.3
cascade method was renamed `resolveSteps1Through4` → `resolveSteps1Through7`, continuing the same
local-fold-and-recheck seam through the three new steps rather than adding a second cascade entry
point. New `engine.query.WinQuery` (mirrors `RegroupingQuery`'s house style): Aldaris's presence
(`WIN-BG-110`, a bare `PlayerId` lookup per Finding 5), the per-player Normal Victory threshold (15,
or 20 for everyone but Aldaris while Aldaris is in play), and `WIN-BG-030`'s four-deep tiebreaker
chain. Two new events: `Event.ConquestPointsGained(player, amount)` (skipped for a zero
contribution) and `Event.GameEnded(kind, winners)`, folded into `Frame.GameOverFrame` as the flow
stack's sole remaining frame. `WIN-BG-020`'s winner is whoever has the most conquest points overall
once the game ends — not gated by whether that specific player crossed their own threshold, since
`WIN-BG-110`'s raised Aldaris threshold only governs *whether* the game ends, not *who* wins it (a
fixture in `RegroupingDeciderStepsFiveThroughSevenTest` exercises this directly). "Total resources"
(`WIN-BG-030`'s first tiebreaker) is defined as `ResourceCardDef.capacity()` summed over every
Resource card a player owns plus their two permanent resources, confirmed with the user as the only
quantity meaningful at the point Step 6 checks it. `WIN-BG-060`'s Stage III gate
(`WinQuery.isTopEventCardStageIII`) is implemented and unit-tested but not called from Step 7 —
`WIN-BG-040`'s Special Victory has no catalog-modeled per-faction objective yet, so the step can
never fire. `WIN-BG-120`/`130` stayed deliberately uncited, real work for M5.5/M5.7.

### M5.5 — Step 8: Play Event Cards

**Rules:** `REGR-BG-140`/`150`/`160`/`170`, `WIN-BG-070`.

**Work:**
- `Event.EventCardsRevealedToOwner(player, cards)` — the private, owner-only reveal (Decisions
  locked in #7), auto-cascaded for every player the instant Step 8 opens, no command needed. The
  view projector redacts `cards` to nothing for every non-owner viewer, full identities for the
  owner — the third structurally distinct kind of hidden information after face-down orders
  (M3) and the opaque `DrawnUnread` draw itself (M4.3).
- `RegroupingFrame` grows a `PVector<PlayerId> eventCardTurnOrder`-style pending cursor (same shape
  `PlanningFrame`/`ExecutionFrame` already use), seeded clockwise from `Flow.firstPlayer`.
- `Command.PlayEventCard(player, card)` / `Command.DeclineEventCards(player)` — `RuleId
  .REGR_BG_160` refuses `DeclineEventCards` outright if the player holds an `END_IS_NEAR` card
  (must play one). Executing a `NORMAL` card is a no-op beyond discard-or-keep
  (`EventCardDef.keepInPlayArea`); executing `END_DRAWS_NEAR` additionally moves it to
  `EventCardLocation.InCommonPlayArea()` (`REGR-BG-170`) rather than discarding.
- `Event.EventCardExecuted(player, card, kept)`, `Event.EventCardsDiscardedUnexecuted(player,
  cards)` (the player's remaining drawn cards, revealed to everyone and discarded, per
  `REGR-BG-140`'s second half).
- End-game Victory (`WIN-BG-070`): after each `END_DRAWS_NEAR` resolution, check whether
  `InCommonPlayArea` now holds two-plus cards → `Event.GameEnded(END_GAME, winners)` via
  `WIN-BG-030`'s tiebreakers (`WIN-BG-120`'s Aldaris override: if Aldaris is in play, Aldaris alone
  wins regardless of conquest points).

**Exit:** a multi-player fixture exercises the full clockwise cycle — one player executes a normal
card and keeps it, one is forced to play an `END_IS_NEAR` card, one declines entirely (his other
drawn cards revealed-and-discarded) — and a separate fixture proves the second `END_DRAWS_NEAR`
card ends the game via `WIN-BG-070`.

**As implemented:** the private "simultaneously and secretly read" reveal (`REGR-BG-140`'s first
half) folds automatically into `RegroupingDecider.resolveSteps1Through7`'s existing cascade the
instant it lands on `RegroupingStep.PLAY_EVENT_CARDS`: one `Event.EventCardsRevealedToOwner` per
player (seating order) who currently holds a `DrawnUnread` card, folded into a new
`EventCardLocation.Revealed(player)` — a third structurally distinct kind of hidden information,
after face-down orders (M3) and the opaque `DrawnUnread` draw itself (M4.3), and the first whose
redaction genuinely depends on who's asking. The turn-order half of `REGR-BG-140` ended up as a new
`engine.query.EventCardTurnQuery` derived entirely from `state.eventCards()`, not a stored roster
on `Frame.RegroupingFrame` — a deliberate deviation from this plan's own sketch of a stored
`eventCardTurnOrder` field: the derived shape needs no new frame field at all and sidesteps the
awkward "when exactly does the cursor pop" question a stored field would raise for
`RuleId.REGR_BG_160`'s multi-card mandatory case. Two new commands,
`Command.PlayEventCard`/`Command.DeclineEventCards`, both resolve a player's *entire* Step 8 turn
atomically in one command — including every mandatory "The End is Near" card they hold — followed
by force-discarding whatever they still hold (`Event.EventCardsDiscardedUnexecuted`). Three new
events cover this: `Event.EventCardsRevealedToOwner`, `Event.EventCardExecuted(player, card,
resultLocation)` (carrying the already-classified `EventCardLocation`, reusing the existing sealed
type rather than a bare `kept: boolean` since a boolean can't express three outcomes), and
`Event.EventCardsDiscardedUnexecuted(player, cards)`. `RuleId.WIN_BG_070`'s End-game Victory check
runs inline in `RegroupingDecider.decidePlayEventCard` right after an optional "The End Draws Near"
card resolves, via a new `WinQuery.resolveEndGameVictoryWinners`.

### M5.6 — Steps 9–10: hand-limit discard, first-player pass, next round's Planning Phase

**Rules:** `REGR-BG-180`/`190`.

**Work:**
- `RegroupingFrame` grows a `PSet<PlayerId> stillOwesDiscard`-style roster (Decisions locked in
  #8), computed when Step 9 opens (`Player.combatCardDrawPile`/`hand` size vs.
  `Catalog.combatCardHandLimit.get(faction)`, via `catalog.leaders()`) — a player already at-or-
  under is never added to it.
- `Command.DiscardCombatCards(player, Set<CardId>)` — legal while `player` is still on the roster;
  removes him once his hand is at-or-under the limit (may take more than one command if he
  overshoots/undershoots, but a single correctly-sized submission is the common case).
- `Event.CombatCardsDiscarded(player, cards)`.
- Step 10: `Event.FirstPlayerPassed(next)` — `next` is whoever in `turnOrder` follows the current
  `firstPlayer` (M5.1's rotation fix makes this meaningful for the first time).
  `Applier` updates `Flow.firstPlayer`.
- Closing the `docs/implementation-plan.md`-flagged gap: `decide` emits `Event.PlanningPhaseBegan
  (firstPlayer, pending)` alongside `FirstPlayerPassed`, mirroring `ExecutionPhaseBegan`'s existing
  precedent, rather than `Applier` inferring the new round's `PlanningFrame` from an empty stack.
  `Applier` pops `RegroupingFrame` and pushes `Frame.PlanningFrame(event.pending())` at this event.
- **Also fixes a standing violation, not just the missing-event gap:** today `Applier.applyOrderPlaced`'s
  empty-stack branch re-derives the fresh round's placement schedule itself
  (`Applier.ORDERS_PER_PLAYER` + `fullPlacementSchedule`, `Applier.java:40-41`/`429-438`) — `Applier`
  evaluating `PLAN-BG-010` on its own rather than installing a fact `decide` computed, the same kind
  of violation CLAUDE.md's "apply is a mechanical fold" property forbids elsewhere. Fix alongside the
  event addition: promote "orders per player per round" to a new `Catalog.ordersPerRound` fact (not
  derivable from `normalOrderTokenCounts`, which sums to 6 — 2 each of Build/Mobilize/Research per
  `PLAN-BG-015` — a genuinely separate number, constant across BG/BW per `SPO-BW-025`'s "still no more
  than four orders total"); `decide` computes the schedule (`RoundQuery.seatingOrder` ×
  `catalog.ordersPerRound()`) and stamps it onto `Event.PlanningPhaseBegan.pending`; delete
  `Applier.ORDERS_PER_PLAYER`/`fullPlacementSchedule` and the `RoundQuery` import from `Applier`
  entirely — `Applier.applyOrderPlaced` no longer has an empty-stack branch to worry about, since
  `PlanningFrame` is now always pushed by `PlanningPhaseBegan`, never inferred from an empty stack.

**Exit — this sub-milestone is where `docs/implementation-plan.md`'s M5 exit criterion is actually
met:** a full base-game, no-combat round runs end to end (Planning → Build → Regrouping → next
round's first player rotated and a fresh Planning Phase open), driven entirely by commands, with
correct redacted views and a re-foldable command log.

**As implemented:** `Frame.RegroupingFrame` grew a `PSet<PlayerId> owesDiscard` roster (order
genuinely doesn't matter here, unlike Step 8's turn order) — a bespoke shape, not
`docs/architecture.md` §5's general commit/reveal primitive. Step 9 opens by folding one
`Event.HandLimitExceeded` per player (seating order) whose Combat-card hand exceeds their faction's
`Catalog.combatCardHandLimit` (keyed by `Faction.race()`), skipped for an empty hand; a new
`Command.DiscardCombatCards(player, Set<CardId>)` lets a still-owing player discard down to it,
emitting `Event.CombatCardsDiscarded` and, once satisfied, `Event.HandLimitSatisfied`.
`RegroupingDecider.resolveStepConclusions` is the new cascade continuation, folded in from
`Decider`'s existing cascade seam after *every* command: once Step 8 genuinely has nothing left
pending it opens Step 9's assessment; once Step 9's roster empties out it folds Step 10
(`Event.FirstPlayerPassed(next)`) and, in the same beat, the new round's
`Event.PlanningPhaseBegan(firstPlayer, pending)`. This also closed the standing violation flagged
above: "orders per player per round" was promoted to a new `Catalog.ordersPerRound` fact (4,
genuinely separate from `normalOrderTokenCounts`'s 6-token sum) and a new
`RoundQuery.fullPlacementSchedule` helper; `decide` (via `resolveStep10`) is now the only place
that ever builds this schedule, so `Applier.applyOrderPlaced` always finds a `Frame.PlanningFrame`
already on top and just advances its `pending`.

### M5.7 — Elimination (`WIN-BG-090`/`100`) & Elimination Victory (`WIN-BG-080`), continuous

**Rules:** `WIN-BG-080`/`090`/`100`.

**Work:** (sequenced last, per explicit instruction — mirrors M4.7's own late sequencing)
- A private `Decider` helper (`resolveElimination`, or folded into the same seam
  `resolveObstruction` already occupies at the top of the public `decide` dispatcher) — checked
  after *every* command's own decided events fold, across every phase, not just Regrouping's Step
  1. This is the fix for the gap Finding 6 flags implicitly: M4.6's `DestroyUnit`/`DestroyBase`/
  `DestroyTransport` can already zero a player out today, unflagged, mid-Execution-Phase.
- `Event.PlayerEliminated(player)` — folded by `Applier` onto a new `Player.eliminated: boolean`
  field (the one new `GameState`-shape addition this sub-milestone needs; a serialization
  round-trip test comes with it, per the standing convention).
- `WIN-BG-100`'s consequences: `Decider` refuses `PlaceOrder`/`RevealOrder`/`ExecuteOrder`/
  `TakeEventCardOption`/every construction command/`PlayEventCard` for an eliminated player
  (`Rejection.PlayerEliminated`); `ExecutionTurnQuery.nextTurn`/`isObstructed` treat an eliminated
  player's remaining orders as if already resolved (discarded without effect when they'd otherwise
  reach the top) rather than ever offering them a turn.
- `WIN-BG-080`: after any elimination, if exactly one non-eliminated player remains,
  `Event.GameEnded(ELIMINATION, {survivor})`.

**Exit:** a fixture where a player voluntarily destroys his last unit and base (via M4.6's existing
commands) mid-Execution-Phase is immediately flagged eliminated within the same `reduce` call, can
no longer place/execute/play anything, and — in a three-player fixture where a second player is
separately eliminated — the sole survivor triggers `WIN-BG-080` without needing to wait for
Regrouping at all.

**As implemented:** sequenced last, deliberately, mirroring M4.7's own late sequencing — the one
sub-milestone that changes `decide`'s dispatch shape rather than adding content inside
`RegroupingFrame`. A new `Decider.resolveElimination` seam folds first in the public `decide`
dispatcher — before `resolveObstruction`/`resolveRegroupingCascade` — scanning every not-yet-
eliminated player (via a new `WinQuery.isEliminated`) against a `before`/`after` state pair rather
than `after` alone: only a genuine transition from "had a base or unit" to "has neither" flags
`Event.PlayerEliminated`. Checked after *every* command, across every phase, since M4.6's voluntary
destroy commands can already zero a player out mid-Execution-Phase on their own.
`WinQuery.eliminationVictoryWinner` checks whether exactly one non-eliminated player remains out of
a roster of at least two — if so, `Event.GameEnded(ELIMINATION, {survivor})` fires without waiting
for Regrouping. No new `Rejection` exists for `WIN-BG-100`'s consequences — a design choice made
explicitly with the user, since it should never legally be an eliminated player's turn in the first
place. That guarantee comes from `resolveObstruction`'s own turn-skip loop, extended with a second,
higher-priority trigger: an eliminated `current` with any order left is force-advanced past within
the same `decide` call that eliminated them, discarding one reachable order per iteration with no
`Event.EventCardDrawn` penalty. The "still has an order" guard mirrors `isObstructed`'s own
zero-orders guard for the same reason (M4.7's vacuous-obstruction bug, recurring in a new form) —
caught by a real `test` run mid-milestone (an `OutOfMemoryError`) before this shipped, the fix
doubling as the milestone's regression test. Three further seams needed their own
`Player.eliminated` filter: Regrouping's Step 8 opening reveal force-discards an eliminated
player's drawn cards instead of ever revealing them; Step 9's `assessHandLimits` never adds them to
the `owesDiscard` roster; Step 10's `resolveStep10` filters them out of the next round's placement
schedule. `WinQuery.resolveNormalVictoryWinners`'s candidate list is filtered the same way. The one
new `GameState` shape needed: `Player.eliminated: boolean`, threaded through every `Applier`
copy-constructor helper and every `new Player(...)` call site (~30 call sites).

## Standalone fixes

### Faction/Race terminology (between M5.4 and M5.5)

`engine.catalog.Faction` had been a 3-value enum (`ZERG`/`TERRAN`/`PROTOSS`) since M1, actually
modeling **race**; `docs/rules.md` reserves "faction" for the six individual playable leaders (two
share each race — `CORE-BG-020`), a distinction the catalog never had a type for.
`Catalog.leaders(): Map<PlayerId, Faction>` collapsed all six leaders straight to their race, so
Kerrigan and Overmind were, as implemented, indistinguishable. Fixed by renaming the old enum to
`Race` (every def record/field that was actually race-scoped — `WorkerDef`/`TransportDef`/
`BaseDef`/`UnitDef`/`BuildingDef`/`ModuleDefId`, plus `Catalog.workers`/`transports`/`bases`/
`combatCardHandLimit` — follows), and introducing a real 6-value `Faction` enum
(`OVERMIND`/`KERRIGAN`/`RAYNOR`/`MENGSK`/`TASSADAR`/`ALDARIS`, base game only; Brood War's roster is
deferred to M12), each exposing its `Race` via `race()`. `Catalog.leaders()` is now
`Map<PlayerId, Faction>` for real; `BuildDecider`/`LegalCommandGenerator`'s per-race cost lookups go
through `faction.race()`. `engine.state.Player` still gets no `faction` field — that stays M6
scope, this fix only corrected the types. `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 7→8 (the
exported `"faction"` key on unit/building/worker/transport/base/module defs is now `"race"`, and
`leaders` now exports each player's real six-value faction instead of its race) with the golden
file regenerated to match.

## Suggested execution order

M5.1 → M5.2 → M5.3 → M5.4 → M5.5 → M5.6 → M5.7, each run as its own solo-mode milestone. M5.1
unblocks everything downstream (catalog data, the `firstPlayer` fix); M5.2 lays the frame
skeleton every later sub-milestone pushes into; M5.3 and M5.5 are each self-contained cascades;
M5.7 is last regardless of how the rest lands, exactly as M4.7 was — it is the one sub-milestone
that changes `decide`'s dispatch shape rather than adding content within the existing
`RegroupingFrame`.

## Verification (applies to every sub-milestone when implemented)

Per the standing conventions (`CLAUDE.md`, `docs/implementation-plan.md` §2): unit tests per rule ID
against `Decider.decide`; `legalCommands` property tests (every offered command accepted, every
accepted command offered) for M5.5/M5.6's new interactive commands; golden replay tests once a
full round (M5.6) exists; `Applier.apply` fold tests for every new event, independent of whether
`decide` would legally produce it; a serialization round-trip test for every new/changed state
shape (`Frame.RegroupingFrame`, `Frame.GameOverFrame`, `Player.eliminated`); `./gradlew verify`
clean before each sub-milestone's commit; rule-ID coverage checked via `./gradlew ruleCoverage`
against this file's inventory, not a remembered count.
