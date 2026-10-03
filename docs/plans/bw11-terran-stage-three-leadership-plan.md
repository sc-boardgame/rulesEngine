# BW11 (part) — Terran Stage III Leadership cards

> **Scope:** the four Terran Stage III Leadership cards of `docs/brood-war-plan.md`'s BW11 —
> Raynor's *Psi-Disruptor* and *To The Bitter End*, Mengsk's *Scorched Earth Policy* and *Terran
> Civilization*. The Zerg and Protoss Stage III cards and the seven Brood War Event cards are
> separate slices of BW11, built in parallel. This slice is built on the Zerg slice
> (`docs/plans/bw11-zerg-stage-three-leadership-plan.md`), whose armed-card seam
> (`Player.armedLeadershipCards`) and leadership override of `ExecuteOrder` it reuses as is.
>
> **Exit:** each of the four cards has `Decider` tests, is offered at Stage III, and resolves
> end-to-end through `legalCommands`.

---

## 1. Printed text

| Card | Faction | Text (from `LeadershipCardFixtures`) |
|---|---|---|
| Psi-Disruptor | Raynor | Choose a planet with at least 1 friendly unit on it. All opposing units on the planet must immediately retreat (starting with the first player) to adjacent planet(s). Any units that are unable to retreat are destroyed. |
| To The Bitter End | Raynor | Each opponent loses 2 conquest points. |
| Scorched Earth Policy | Mengsk | Place 2 free Battlecruisers or Siege Tanks in any friendly area(s). Place in your play area. When you have a front-line Battlecruiser in a skirmish, gain Collateral Damage. |
| Terran Civilization | Mengsk | Build a free level 3 Barracks, Factory and Starport. Each time you reveal an order during the next Action Phase, you may execute it as if it were a special (gold) Build order. Then place it back in your pile of unused orders. |

**Rules touched:** `LEAD-BW-040`/`050` (reveal-and-resolve, one-time vs. play-area),
`BTL-BG-300`/`310` (retreat legality and admit-or-destroy, reused by Psi-Disruptor),
`UNIT-BG-050`/`UNIT-BW-015` (free-unit placement legality), `EXEC-BW-055` (bypassed by Terran
Civilization's override), `SPO-BG-050`…`110` (the special-order capabilities the override
grants), `WIN-BG-090` (a Psi-Disruptor victim can be eliminated).

---

## 2. Decisions

**D1 — Terran Civilization reuses the Zerg slice's Deathblow machinery.** Its order clause is
word for word Deathblow's with Build in place of Mobilize, so the card lists
`MayExecuteRevealedOrdersAsSpecialNextActionPhase(BUILD)` first: reveal arms it for
`NEXT_ACTION_PHASE` (`Event.LeadershipCardArmed`), `ExecuteOrder(player, order, Optional.of(BUILD),
true)` executes any revealed order as a special Build order, skipping `EXEC-BW-055`'s pool gate and
returning the token to unused, and the Zerg slice's expiry clears it when the next Regrouping
Phase begins. No Terran-specific command, event or state is needed for it.

**D2 — A card may list several effects, resolved in order.** Terran Civilization's free-buildings
clause is independent of its order clause, so it is a second effect, `GrantsTopLevelBuildings()`.
`LeadershipDecider.resolveEffect` now resolves every listed effect in order, each against the
board the previous one left, instead of only the first. Every other card lists at most one effect,
so nothing else changes; `LeadershipCardOfferingQuery.isOffered` still keys off the first.

**D3 — "a free level 3 Barracks, Factory and Starport" raises each track to its top reachable
level.** `TerranLeadershipQuery.topBuildingLevels` installs the highest printed level of each
Terran track available under the ruleset, never lowering one already built. One
`Event.BuildingsGrantedByLeadershipCard(player, card, buildingLevels)` carries the result.

**D4 — To The Bitter End is capped at zero.** One `Event.ConquestPointsLost(player, amount)` per
non-eliminated opponent in seating order, with `amount` already capped at the opponent's current
total.

**D5 — Scorched Earth Policy places one unit per command.** The reveal opens
`Frame.RegroupingFrame.pendingFreeUnitPlacement(player, card, remaining = 2)`
(`Event.FreeUnitPlacementPending`), drained by `Command.PlaceFreeLeadershipUnit(player, unit,
planet, areaIndex)`, one `Event.FreeLeadershipUnitPlaced` each. Each placement must be a friendly
area, respect `UNIT-BW-015` and the area unit limit, and have an unbuilt figure left
(`UNIT-BG-050`). When no legal placement remains (at reveal or between placements), the rest is
forfeited and `Event.FreeUnitPlacementEnded(player, card, unplaced)` closes the decision — the
same "spent, not refused" stance as BW10's hero placement. The card stays in the play area; its
Collateral Damage clause is a `playAreaAbilities` list `BattleQuery.playAreaAbilitiesFor` merges
in, so the existing BW8 keyword handles it.

**D6 — Psi-Disruptor reuses the battle retreat, minus the same-planet option.** The reveal opens
`Frame.RegroupingFrame.pendingPsiDisruptor` at `ChoosingPlanet`
(`Event.PsiDisruptorPlanetChoicePending`), or emits `Event.PsiDisruptorImpossible` when the holder
has no unit anywhere. `Command.ChoosePsiDisruptorPlanet` picks a planet where the holder controls
a unit; the opponents controlling units there form a retreat queue in seating order from the
first player (`Event.PsiDisruptorPlanetChosen`). Each opponent in turn answers
`Command.RetreatFromPsiDisruptor(player, units, route, destAreaIndex)` — all of his units on the
planet, across a route touching it that carries one of his own transports, into one
friendly-or-empty area beyond it (`BTL-BG-300`); units over the destination's unit limit are
destroyed (`BTL-BG-310`). An opponent with no legal destination loses every unit there at once
without a command. `Event.PsiDisruptorResolved` closes the decision.

**D7 — These decisions gate Step 6.** `RegroupingDecider`'s Step 5 continuation waits for
`pendingFreeUnitPlacement` and `pendingPsiDisruptor` to drain as well as the leadership roster, so
To The Bitter End and Psi-Disruptor resolve before conquest points are counted.

---

## 3. As implemented

- **State:** `Frame.RegroupingFrame.pendingFreeUnitPlacement`/`pendingPsiDisruptor` with the new
  `Frame.PendingFreeUnitPlacement` record and the sealed `Frame.PendingPsiDisruptor`
  (`ChoosingPlanet`, `Retreating`), carried across step advances like every other pending field.
  Round-trip test in `GameStateSerializationTest`.
- **Commands:** `PlaceFreeLeadershipUnit`, `ChoosePsiDisruptorPlanet`, `RetreatFromPsiDisruptor`,
  all enumerated by `LegalCommandGenerator`. Terran Civilization's override is the Zerg slice's
  `ExecuteOrder` form.
- **Rejections:** `NoFreeUnitPlacementPending`, `IllegalFreeUnitType`,
  `NoPsiDisruptorDecisionPending`, `NoFriendlyUnitOnPlanet`, `PsiDisruptorRetreatUnitsMismatch`.
- **Events:** `ConquestPointsLost`, `BuildingsGrantedByLeadershipCard`, `FreeUnitPlacementPending`,
  `FreeLeadershipUnitPlaced`, `FreeUnitPlacementEnded`, `PsiDisruptorPlanetChoicePending`,
  `PsiDisruptorImpossible`, `PsiDisruptorPlanetChosen`, `PsiDisruptorRetreatResolved`,
  `PsiDisruptorResolved` — all public, folded by `TerranLeadershipApplier`.
- **Catalog:** four new `LeadershipCardEffect` variants (`GrantsTopLevelBuildings`,
  `OpponentsLoseConquestPoints`, `PlacesFreeUnitsAndGrantsPlayAreaAbilities`,
  `ForcesOpponentsToRetreatFromChosenPlanet`) and the four authored cards;
  `CatalogExporter.CATALOG_SCHEMA_VERSION` 70→71.
- **Code:** `TerranLeadershipDecider`, `TerranLeadershipApplier`, `TerranLeadershipQuery`, plus
  small hooks in `LeadershipDecider` (multi-effect resolution, the four cases), `RegroupingDecider`
  (Step 5 gate), `RegroupingApplier` (step-advance carry-over) and `BattleQuery` (play-area
  abilities from Leadership cards).
- **Tests:** `TerranStageThreeLeadershipTest` covers all four cards, every refusal, Terran
  Civilization's pool bypass, Scorched Earth Policy's forfeit and Collateral Damage grant, and the
  Psi-Disruptor overflow and elimination edges.
