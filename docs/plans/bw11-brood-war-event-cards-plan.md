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

### Subtle Planning

*"Place in your play area. During the 'Choose Leadership cards' step of the Regrouping Phase, you
may discard this card to choose your Leadership card after all other players have revealed
theirs."*

- **Effect.** `EventCardEffect.DefersOwnLeadershipChoiceUntilOthersReveal()`, a marker like Double
  Time's: executing the card at Step 9 only puts it in the play area (`REGR-BG-150`).
- **Command.** `Command.UseSubtlePlanning(player, card)` → `Event.SubtlePlanningUsed(player, card)`:
  the card is discarded and the player moves from `PendingLeadershipChoice.awaiting` to `deferred`
  (BW3's seam). Refused with `NoLeadershipChoicePending(REGR-BW-107)` unless a roster is open on a
  `RegroupingFrame`, `NotAwaitingLeadershipChoice(LEAD-BW-020)` once the player has committed, and
  `WrongEventCardEffectCommand(LEAD-BW-020)` unless the card is his own play-area Subtle Planning.
- **Two waves.** `LeadershipDecider.closeRoster` runs whenever `awaiting` empties, from either a
  commit or a deferral. It reveals and resolves everyone who committed (`LEAD-BW-040`, unchanged),
  then emits `LeadershipChoiceOpened(stage, deferred)`: a fresh roster for the deferred players,
  answered with ordinary `ChooseLeadershipCard`s. The Regrouping cascade already waits on an open
  roster, so Step 6 runs only once the second wave has closed.
- **Teeming Spawn.** A revealed Teeming Spawn's Build order still opens last, after the re-opened
  roster, so its `BuildFrame` sits above the `RegroupingFrame` and the deferred player chooses once
  that Build order ends.
- **Legal commands.** `LegalCommandGenerator.legalUseSubtlePlanning` offers the command to the
  card's holder while `decide` accepts it.
- Schema 75→76 (the effect on the card's catalog entry). `REGR-BW-107` gains its first typed
  citation.

#### Readings adopted for Subtle Planning

- **Use it before committing.** "Choose after all other players have revealed" only makes sense for
  a player who hasn't chosen yet, so a player who already committed can't use it.
- **Any time while still awaiting.** The holder may use it even after everyone else has committed;
  commits are secret, so this is no different from using it first. The first wave then reveals in
  the same command.
- **"Revealed" includes resolved.** The other cards are revealed and resolved together
  (`LEAD-BW-020`), so the deferred player chooses after their effects are on the board, including a
  Teeming Spawn Build order.
- **Deferred cards resolve last.** The deferred player's card resolves on its own after the first
  wave, not in its seat's clockwise slot.
- **Regrouping only.** The card names the Regrouping Phase's step, so Setup's Stage I roster
  (`SET-BW-075`) refuses it. It cannot be held then anyway.
- **A lone holder.** If nobody else is choosing, the card can still be used; nothing is revealed and
  the roster re-opens for the holder.

### Heroic Strategy

- **Effect.** `EventCardEffect.GrantsBattleAbilities(PVector<Ability>)` — a Strategy card's
  standing battle grant. `SkirmishResolutionDecider.playAreaAbilitiesFor` pools it from the
  holder's active Strategy card (`EventCardTurnQuery.activeStrategyEffects`) alongside his
  play-area technologies and modules. It deliberately does not use `EventCardDef.abilities`, which
  means "discard at the start of a battle to use" (`Command.UseEventCardStartOfBattleAbility`).
  Executing the card resolves with no immediate event; `REGR-BG-145`'s supersede and
  `REGR-BG-150`'s play-area placement are the existing Strategy machinery, unchanged.
- **The grant.** One `Ability.GrantsCollateralDamage` whose `conditions` is a single
  `GainCondition.AnyOf(ExceedsOpposingHealthBy(3), OwnFrontLineIsAnyHero())`. The OR has to live
  inside one grant: two grants would let one skirmish trigger `KEY-BW-240` twice. `KEY-BW-240`'s
  own rules (the front line must survive Destroy Units, at least one candidate must exist, the
  owner chooses base / installation / all workers) are the existing BW8.3 path, untouched.
- **Health values.** `ExceedsOpposingHealthBy` compares the two front lines' final health as
  revealed at `BTL-BG-180` (`Event.SkirmishCardsRevealed`). The pipeline can park before the
  check (a target choice, a cloak withdrawal, an earlier ability's pause) and resume in a later
  command after the opposing front line is destroyed, so the values can't be recomputed then.
  `Skirmish` gains `revealedFinalHealth: PMap<BattleSide, Integer>`, folded verbatim from the
  reveal event; the pipeline reads `ctx.revealed` when the reveal ran in the same call and the
  stored map otherwise. Every value-computation-time caller of `ValuePipeline.conditionsHold`
  passes `Integer.MIN_VALUE` as own health, so the condition never holds inside a `Gain`/`Splash`.
- `CATALOG_SCHEMA_VERSION` 76→77 (new `EventCardEffect` and `GainCondition` variants in the
  export). No new `Command`/`Event`/`Rejection`; no wire-manifest change.

#### Readings adopted

- **"Exceed your opponent's health by 3 or more"** compares the skirmish's two front-line units'
  final health values (after Combat cards and every bonus), as revealed: own − opposing ≥ 3. It
  does not sum supporting units, and it is evaluated per skirmish, as printed ("in skirmishes
  where…").
- **"A front-line hero unit"** is the holder's own front line in that skirmish being any hero
  (`Unit.heroFrom` present), whichever Leadership card granted it.
- **Either side.** The holder gains it whether attacking or defending.
- **Timing.** The grant fires at the existing end-of-Destroy-Units point, per skirmish, like every
  other Collateral Damage source. The reference PDF's "checked after all skirmishes" ruling for
  Collateral Damage timing applies to every source equally and is out of scope here.

### Fortified Position

"Immediately execute a Defend order, then place it back in your pile of unused order tokens."

**As implemented.** `EventCardEffect.ExecutesDefendOrder()` on the card;
`EventCardResolution.DefendOrderChoice(planet, areaIndex)` names the friendly area. Resolving it
emits the ordinary `Event.DefendOrderBegan`, so the card runs BW6's own Defend flow from Step 8:
`Frame.DefendFrame` opens above the `Frame.RegroupingFrame`, the holder moves units in with
`MoveUnitForDefend`/`TransportUnitForDefend`, and `PassDefendMoveUnits` places the guard token.

Generalising the Defend flow, without changing what happens in the Planning Phase:

- `Frame.DefendFrame` gains a leading `PlayerId player`. BW6 read the owner off
  `PlanningFrame.pending().get(0)`; at Step 8 the card has already left the holder's hand, so
  nothing else names him. On the Planning path the two always agree.
- `DefendDecider.placementLegality` holds the checks both entry points share (token on the
  faction sheet, area on the planet, genuinely friendly, guard supply). `UseDefendOrder` keeps its
  Planning-only checks (turn, `DEF-BW-050`) in front of it, with unchanged rejections.
- `DefendDecider.currentDefendFrame` accepts the frame above either a Planning turn the owner
  holds or the `RegroupingFrame` at `PLAY_EVENT_CARDS`. `PassDefendMoveUnits` runs
  `planningTurnTail` over Planning and `EventCardDecider.finishEventCardTurn` over Regrouping.
- `Event.GuardTokenPlaced` marks `usedDefendOrderThisPhase` only when it pops back to a
  `PlanningFrame`.
- `finishEventCardTurn` waits while a Defend order is open, the same way it waits for Accelerated
  Progress's drawn card. The Regrouping cascade already stops while anything but the
  `RegroupingFrame` is on top, so Step 9 starts only after the guard token is placed.
- `LegalCommandGenerator` offers one `DefendOrderChoice` per friendly area, and the Defend
  commands to the frame's owner whichever frame sits beneath it.

`CATALOG_SCHEMA_VERSION` 77→78 (the card's effect).

#### Readings adopted

- **`DEF-BW-050` doesn't apply.** Its cap is one Defend order per Planning Phase; this one runs in
  the Regrouping Phase, so it neither needs nor uses that Planning Phase's allowance.
  `DEF-BW-020`'s "during the Planning Phase" is the card's own override.
- **Same area rule as a placed Defend order.** The area must be genuinely friendly (`DEF-BW-020`),
  and the shared 12-token guard supply applies (`DEF-BW-040`).
- **No legal Defend order means no effect.** If no friendly area exists or the guard supply is
  empty, the card may be executed with no resolution and does nothing. Otherwise a choice is
  required. This matters for Accelerated Progress, which must execute whatever it draws.
- **The token goes back by construction.** A Defend order is never an `Order` entity, so "place it
  back in your pile of unused order tokens" needs no state change.
- **It must be the last card a command resolves.** With Versatile Strategy's two cards, a card
  named after Fortified Position would be force-discarded when its Defend order closes the turn,
  so that order is refused with `IllegalEventCardSelection`. `legalCommands` also offers the pair
  with Fortified Position second.

Tests: `FortifiedPositionTest` (decider, through the cascade), `DefendOrderLegalCommandsTest`,
`ApplierTest.guardTokenPlacedAboveARegroupingFramePopsItWithoutTouchingTheFrameBeneath`.

### Inspiring Leadership

"Immediately select and execute one of your unused Stage II Leadership cards."

- **Catalog.** `EventCardEffect.ExecutesUnusedStageIILeadershipCard()` on the card's fixture entry.
  `CATALOG_SCHEMA_VERSION` 78→79 (renumber at merge time).
- **Resolution.** `EventCardResolution.ExecuteLeadershipCardChoice(card, placements)`. `card` must be
  a Stage II card of the holder's faction that he has not chosen (`LEAD-BW-010`) and that the engine
  offers. `EventCardDecider.resolveEffect` hands it to `LeadershipDecider.resolveUnusedStageIICard`.
- **Recording the card.** New `Event.UnusedLeadershipCardExecuted(player, eventCard, card,
  keptInPlayArea)`. It folds exactly as `LeadershipCardsRevealed` folds a chosen card: into
  `Player.chosenLeadershipCards`, and into `leadershipCardsInPlayArea` when the card stays in play
  (`LEAD-BW-050`). Every ongoing Stage II effect already reads one of those two sets (Make Do With
  Little, Khala Devotee, Cerebrate Doggath's free order, Tactical Mastery's debt, Torrasque's
  respawn), so none of them needed a second lookup. No new `Player` field and no state-shape change.
- **Resolving the card.** The card's own effect then resolves through `LeadershipDecider
  .resolveEffect`, the same code a Choose Leadership Cards reveal uses. The one difference is
  placements. An Event card commits every choice up front (`GainUnitsChoice` carries its area the
  same way), so the hero, Cerebrate Doggath's token and Tactical Mastery's tokens ride on
  `placements`. They are validated by the very commands a reveal leaves them to: `decidePlaceHero`
  (after `HeroPlacementPending` opens the roster), `SetupDecider.decidePlaceInstallation` (after
  `InstallationDecisionPending`), and the token placement shared with `PlaceConquestPointToken`. The
  emitted events are the ones the reveal plus those commands would emit, so clients see nothing new
  beyond the one recording event.
- **Why not reuse the pending rosters.** `pendingHeroPlacements` is a `PSet<PlayerId>` that assumes
  one Stage II card per player. A Tassadar player who chose Zeratul and executes Gantrithor holds two
  hero cards, so a roster entry could not say which hero is owed. Committing the placement in the
  same command avoids that, and keeps Tactical Mastery's Step 5 hold untouched.
- **Widened lookups.** Code that took "the" Stage II card now names the hero clause it serves:
  `LeadershipChoiceQuery.heroCardWhere` (respawn, free research, Combat-deck search, `PlaceHero`'s
  legal commands) and `HeroRetaliationQuery`, which now reads the destroyed unit's own `heroFrom`.
  `heroGrantEffect` is gone.

#### Readings adopted for Inspiring Leadership

- **"Unused" means not chosen.** Each faction has two Stage II cards and chooses one, so the other is
  unused. If a player never chose a Stage II card, both are unused.
- **Optional to play, mandatory once played.** Playing the Event card is the usual Step 8 "may"
  (`REGR-BG-140`); once played, the player must name a card.
- **A hero or token with nowhere legal to go is spent.** Same as `HERO-BW-040` and BW10's D2. A
  Cerebrate token with no legal area is also spent, rather than leaving an unanswerable decision open.
- **Tactical Mastery's tokens count from the next Regrouping Phase.** Step 8 comes after this
  phase's Step 6 conquest-point gain, so the tokens are placed now and first count next round.
- **Hasten The End's four cards wait.** They are drawn face down (`EXEC-BG-060`) after this Step 8
  already revealed its cards, so they are read and played at the next Regrouping Phase.
- **Cerebrate Doggath's free order starts next Planning Phase.** Step 10 of the same Regrouping
  Phase already sees the token on the board.
- **Fenix's "or on your Conclave Fleet card"** is not modelled, at reveal or here (BW10 never
  authored it).

#### Tests for Inspiring Leadership

`InspiringLeadershipTest` (decider: a play-area card, Hasten The End, refusals, a second hero with
its own card's abilities, a spent hero, Kerrigan's free research through the widened lookup,
Torrasque's respawn beside Cerebrate Doggath, Cerebrate Doggath's token and free order, Tactical
Mastery's tokens and their refusals, `legalCommands`), and `InspiringLeadershipApplierTest` (fold).
