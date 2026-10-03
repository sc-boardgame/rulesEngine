# BW11 (part) — Brood War Event cards

> **Scope:** the seven Brood War Event cards of `docs/brood-war-plan.md`'s BW11, authored onto
> M11's existing `EventCardEffect` framework (`docs/plans/m11-event-card-effects-plan.md`). Stage III
> Leadership cards are separate BW11 work.
>
> **Exit:** each of the seven cards has typed effect data and `Decider` tests for its resolution.

---

## 1. Rules

`SET-BW-009` (the Brood War Event cards are shuffled into the core deck and function exactly like
their core counterparts), `SET-BW-065` (Brood War's own per-player-count removal table), and the
Event-card rules they plug into: `REGR-BG-140`…`170`, `REGR-BG-145` (Heroic Strategy is a Strategy
card).

## 2. Shared seam (landed first, one PR)

- **Catalog.** `EventCardDef` gains a trailing `availability: ComponentAvailability` and implements
  `HasAvailability` (Decision D2a, the same marker every other component family carries). The 70
  base-game designs are `BOTH`; the seven Brood War designs are `BROOD_WAR_ONLY` and are minted
  **after** every base-game card (ids 71–77), so no base-game card's id moves.
- **Deck assembly.** `SetupDecider.assembleEventDeck` filters the pool through
  `CatalogAvailabilityQuery.reachable` and, under Brood War, removes
  `Catalog.broodWarEventDeckRemovalCounts` (a new 22nd component, `SET-BW-065`: 2→19, 3→15, 4→11,
  5→7, 6→3) instead of `SET-BG-060`'s counts. Six players now remove three cards per stage, exactly
  the three Brood War designs each of Stage I/II gains.
- **Inert until authored.** Every Brood War design ships with empty `effects`/`abilities`, so
  executing it resolves through `EventCardDecider.resolveEffect`'s no-effect fallthrough. Each
  card's own sub-milestone adds its `EventCardEffect` variant to its `EventCardFixtures` entry.
- `CATALOG_SCHEMA_VERSION` 72→73 (after Terran 71, Protoss 72).

## 3. The cards and the split

Each row is one parallel thread, branching from the seam. Every thread touches the same shared
files (`EventCardEffect`, `EventCardDecider.resolveEffect`, `Event`/`Command`/`Rejection`,
`LegalCommandGenerator`, `EventRedactor`/`RedactedEvent`, `wire-manifest.json`,
`docs/api-reference.md`, `RuleCoverageReportTest`, the schema version): append, don't reorder, and
take the next free schema number when merging.

| Card | Stage | What it needs | Reuses |
|---|---|---|---|
| Encrypted Data Chip + Xel'Naga Artifact | I / II | One effect: fixed or chosen resource tokens, then an optional free technology from a printed list | `Event.ResourceTokensGranted`; `resolveGrantsTechnology`'s free purchase |
| Desperate Measures | I | A play-area card used on one's own revealed **gold** order: discard it, execute the order past the Special Order Pool gate, token back to unused | Deathblow's `ExecutionFrame.starTreatedAsSpecial` path; Double Time's revealed-order command shape |
| Subtle Planning | I | Play-area card; at a Regrouping "Choose Leadership Cards" step, discard to choose after everyone else reveals | `PendingLeadershipChoice.deferred`, built for exactly this in BW3 |
| Fortified Position | II | Execute a Defend order during Step 8 (move units in, place a guard token) | `DefendDecider`/`Frame.DefendFrame`, today reachable only above a `PlanningFrame` |
| Heroic Strategy | II | Strategy card granting Collateral Damage in a skirmish where its holder's final health exceeds the opponent's by 3+, or its front line is a hero | `Ability.GrantsCollateralDamage` at end-of-Destroy-Units; `SkirmishCardsRevealed`'s final health |
| Inspiring Leadership | III | Execute one of the holder's unused Stage II Leadership cards from Step 8 | `LeadershipDecider.resolveEffect`; the Step 5 pending rosters (hero placement, installation, conquest tokens) |

### Readings adopted for ambiguous text

- **Named technologies are per race.** Each card lists one technology per race (Encrypted Data
  Chip: Zerg *Parasite*, Protoss *Cloaking Field*, Terran *Restoration*; Xel'Naga Artifact: Zerg
  *Consume*, Terran *Defense Matrix*, Protoss *Maelstrom*). This follows `REGR-BG-140`'s note on the
  base game's per-race OR lists: only the holder's own race's entry is a legal choice. Terran also
  owns a technology named *Cloaking Field*, which this reading excludes.
- **"Defensive Matrix"** is the printed Event-card spelling of the Terran technology catalogued as
  *Defense Matrix*; it names that card.

## 4. As implemented

### Encrypted Data Chip, Xel'Naga Artifact

- `EventCardEffect.GrantsResourceTokensThenOffersFreeRaceTechnology(tokens, tokensOfChosenType,
  technologyByRace)`: Encrypted Data Chip is `({}, 1, {ZERG: Parasite, PROTOSS: Cloaking Field,
  TERRAN: Restoration})`, Xel'Naga Artifact `({MINERAL: 2, GAS: 1}, 0, {ZERG: Consume, TERRAN: Defense
  Matrix, PROTOSS: Maelstrom})`.
- `EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice(chosenTokenType, takeTechnology)`.
  `EventCardDecider` emits `Event.ResourceTokensGranted` (`RES-BW-105`) and, when taken,
  `Event.TechnologyGrantedByEventCard` with empty payments, legality from
  `ResearchDecider.classifyTechnologyPurchase` (`RCH-BG-050`). No new event or rejection.
- `legalCommands` offers each token type crossed with declining and, while the race's technology is
  still in the deck, taking it.
- Tests: `EventCardDeciderResourceTechnologyGrantTest`.

### Desperate Measures

`EventCardEffect.ExecutesRevealedSpecialOrderOutsidePool()` is a marker on the
card's catalog entry, never dispatched through `resolveEffect`: executing the card at Step 8 only
places it in the play area, the same shape as Double Time. The effect is its own command,
`Command.UseDesperateMeasures(player, order, card)`, a stand-in for `ExecuteOrder` on a revealed
gold order. `ExecutionDecider.decideUseDesperateMeasures` checks the token is gold and the card is
the player's own play-area Desperate Measures, then runs `decideExecuteOrder` with the
`SPO-BW-035` pool gate skipped, behind a leading `Event.DesperateMeasuresUsed`. That event discards
the card and sets `ExecutionFrame.starTreatedAsSpecial`, the flag Deathblow already uses, so
`SpecialOrderQuery.returnsToSpecialOrderPool` sends the token back to unused whenever the order
closes. Rules cited: `EXEC-BW-055`, `SPO-BW-035`. `CATALOG_SCHEMA_VERSION` 74→75.

#### Readings adopted

- **The pool limit is not checked.** "Execute it and place it back in your pile of unused order
  tokens (instead of in your special order pool)" is read as executing the order whatever the pool
  holds, following the rules HQ's ruling on `SPO-BW-037`'s same wording ("since they are not placed
  into the special order pool after use, … you don't need the R&D Module (same wording for the
  event card: Desperate measures)"). The card is also usable while the pool still has room, to save
  the slot.
- **Only gold tokens.** "A special order" is read as a gold token. An ordinary order promoted by a
  strategic area (`SPO-BW-037`) or by Deathblow already returns to unused, and a Star order is
  never gold, so the card has nothing to add there; `UseDesperateMeasures` refuses a non-gold token
  with `NotASpecialOrder`.
- **One card per order.** The command discards exactly one Desperate Measures card; there is only
  one printed copy.
