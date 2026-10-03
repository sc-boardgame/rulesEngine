# BW11 (partial) — the Protoss Stage III Leadership cards

Part of `docs/brood-war-plan.md` §BW11. Covers only the four Protoss Stage III cards; the Zerg and
Terran Stage III cards and the Brood War Event cards are separate work.

| Faction | Index | Card | `LeadershipCardEffect` |
|---|---|---|---|
| Aldaris | 0 | The Will Of The Conclave | `DoublesOrderPlacementNextPlanningPhase()` |
| Aldaris | 1 | Destiny | `SkipsThisRegroupingPhaseVictoryChecks()` |
| Tassadar | 0 | Return To Aiur | `PlacesTransportsAndGrantsTransportImmunityNextRound(8)` |
| Tassadar | 1 | Ultimate Sacrifice | `SacrificesUnitToDestroyAllUnitsInAreaOnSamePlanet()` |

Rules: `LEAD-BW-010` (a Stage III card is a one-time ability) and `LEAD-BW-050` (it takes effect
the instant it is revealed). None of the four cards has a rule ID of its own in `docs/rules.md`.

## Shared Stage III seams

Built small, so the Zerg and Terran Stage III cards can reuse them:

- **`Frame.RegroupingFrame.leadershipCardsRevealedThisPhase`.** `LeadershipCardsRevealed`'s fold
  records every card revealed at this Regrouping Phase's Step 5. Cards whose effect lands later in
  the same phase (Destiny at Steps 7/8, The Will Of The Conclave at Step 10) read it through
  `StageThreeLeadershipQuery.revealedThisPhaseWith`, so a card revealed in an earlier phase never
  acts again.
- **`Frame.RegroupingFrame.pendingLeadershipCardResolutions`.** A generic post-reveal choice
  roster, opened by `Event.LeadershipCardResolutionPending`. The Step 5→6 advance waits until it
  drains, because these cards say "immediately".
- **`GameState.transportImmunity`** and `StageThreeLeadershipQuery.hasTransportImmunity`. Every
  involuntary transport-destruction site must skip a protected player's transports. These are
  Regrouping Step 1's unsupported-transport check, Stellar Maelstrom and The Swarm Flies.
- **`RegroupingFrame.withStep`.** `RegroupingStepAdvanced`'s fold now carries every pending roster
  over through this one method, instead of re-listing them field by field.

## Interpretations

1. **The Will Of The Conclave.** "Place 2 orders each time you would normally place 1" is
   implemented by doubling each of the holder's entries in the Step 10 schedule into an adjacent
   pair. The second entry of each pair is optional (`Command.DeclineBonusOrderPlacement`), since
   "may" applies per turn. A player's entries always come in pairs and each turn pops one entry,
   so an odd count of his remaining entries means the head is a pair's second half; no extra
   cursor is stored. Only active (non-eliminated) holders are doubled. The doubling happens before
   Cerebrate Doggath's free order is prepended, so that free order is never doubled.
2. **Destiny.** `Event.VictoryChecksSkippedByLeadershipCard` is emitted right after the advance to
   `CHECK_NORMAL_VICTORY`, and both checks are skipped. Elimination is not a victory check and is
   unaffected.
3. **Return To Aiur, immunity window.** "During the next round" is read as "from the reveal until
   the end of the next round's Regrouping Phase". `Flow.round` is never incremented in this engine,
   so the window is a countdown of Regrouping Phases (2 at the grant, decremented at each Step 10,
   removed at 0) rather than a round number. Immunity is granted at reveal, before the placement,
   so the new transports are protected at once.
4. **Return To Aiur, placement.** Up to 8 transports, on any routes, each obeying `BLD-BG-100` (one
   own transport per route) and `UNIT-BG-050` (the component limit), measured after the voluntary
   destruction. Destroying first is legal only when the player cannot place all 8 as things stand.
   Protoss have 7 transports, so in practice it is always legal. The placement is mandatory once
   opened but may be empty ("up to 8"), so no separate decline command is needed.
5. **Ultimate Sacrifice.** Mandatory once opened (no "may"). It opens nothing when the holder
   controls no unit on the board. The chosen area may be the sacrificed unit's own area. Every unit
   there is destroyed, friendly or enemy, **except heroes**. Owner ruling (2026-10-03): heroes
   cannot die to Ultimate Sacrifice. This matches the designer ruling compiled in
   `docs/reference/Ambiguous_rules_HQ_revised.pdf` ("Killing a Hero with Abilities": heroes are
   immune to opponents' cards that kill through card text, Leadership cards included). The owner's
   ruling covers the player's own heroes in the area too. A hero may still be the sacrificed unit:
   the ruling is about dying to the wipe, and paying the cost is voluntary destruction (our
   interpretation, not part of the ruling). A sacrificed Gantrithor still triggers his retaliation
   through `Decider`'s generic post-processing.
6. **Ordering deviation from `LEAD-BW-040`.** Post-reveal choices resolve after every eager reveal
   resolution of the same Step 5, not interleaved in clockwise order. This only matters if two
   players' Stage III cards interact within the same reveal. It is a small, deliberate
   simplification that keeps the roster generic.

## As implemented

- Catalog: four effect records; `CATALOG_SCHEMA_VERSION` 71→72.
- Commands: `UseReturnToAiur`, `UseUltimateSacrifice`, `DeclineBonusOrderPlacement`.
- Rejections: `NoLeadershipCardResolutionPending`, `NoBonusOrderPlacementPending`.
- Events: `LeadershipCardResolutionPending`, `TransportImmunityGranted`,
  `TransportImmunityCountedDown`, `TransportsPlacedByLeadershipCard`, `UltimateSacrificeResolved`,
  `VictoryChecksSkippedByLeadershipCard`, `DoubleOrderPlacementGranted`,
  `BonusOrderPlacementDeclined`. All fully public.
- Code: `StageThreeLeadershipDecider`, `StageThreeLeadershipApplier`, `StageThreeLeadershipQuery`.
  Hooks in `LeadershipDecider.resolveEffect`, `RegroupingDecider` (Steps 1, 5→6, 7/8, 10),
  `EventCardDecider` (Stellar Maelstrom) and `LegalCommandGenerator`.
- Tests: `LeadershipDeciderProtossStageThreeTest`, plus immunity cases in `RegroupingDeciderTest`
  and `EventCardDeciderResourceTransportGalaxyTest`, and a serialization round trip in
  `GameStateSerializationTest`. `LEAD-BW-010` and `LEAD-BW-050` are now implemented and tested.
