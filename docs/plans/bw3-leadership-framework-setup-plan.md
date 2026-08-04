# BW3 — Leadership framework, the Brood War Setup path & 15 Stage I cards

Working plan for `docs/brood-war-plan.md`'s BW3 (§6). This doc tracks the sub-milestone
breakdown chosen to make a milestone of this size tractable in solo mode, mirroring how
M6/M11 split into numbered sub-milestones. Each sub-milestone lands as its own commit(s),
with `./gradlew verify` green at every commit.

## Scope recap (see brood-war-plan.md for full rule text)

- Leadership framework: `LeadershipCardId`, per-faction 7-card decks, `Player` leadership
  state, D3's simultaneous secret choice (with a deferred-chooser slot for the not-yet-authored
  *Subtle Planning* Event card), stage derivation, `LEAD-BW-030` skip, `LEAD-BW-040` clockwise
  resolution.
- D11: `UnitLocation` sealed type + full reader audit.
- D12: order-reveal reaction window on `Frame.ExecutionFrame`.
- `SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS` (`SET-BW-075`), `RegroupingStep
  .CHOOSE_LEADERSHIP_CARDS` (`REGR-BW-107`), the eleven-step traversal (`REGR-BW-015`, D10).
- Real (not just data-marked) `SET-BW-006`/`007`/`009`/`065` deck/token assembly.
- `WIN-BW-045`: Special Victory gated on holding the SV-trait Leadership card (F10).
- 15 Stage I card effects (of 18 total — The Overmind/Warp Gate wait for BW4's installations,
  The Sons Of Korhal waits for BW5's Special Order Pool).

## Data source

`docs/data/bw_leadership_cards.ods` (42 rows), extracted via a one-off Python/ElementTree
script (ods is a zip of XML) into `/tmp/ods_extract/leadership_dump.tsv` for transcription —
not checked in; the catalog fixture is the durable transcription.

## The 15 Stage I cards in scope, grouped by mechanism

| Group | Cards | Mechanism |
|---|---|---|
| SV-trait only | The Swarm, A New Power Rising, Raynor's Raiders, Terran Dominion, Predestined, Domination | flag consumed by `WIN-BW-045`; Predestined reuses Aldaris's existing `WIN-BG-110`/`120` override — no new `SpecialVictoryObjective` data (F10) |
| Permanent resources | Endless Hunger (1 mineral, 1 gas), Orbital Platform (2 mineral) | per-player granted permanent resource cards beyond `Catalog.permanentResources()`'s fixed 2 |
| Setup-flow | Forward Planning (2 bases), Glimpse Of The Future (controls other players' z-axis placement + extra transports), Emperor Arcturus I (F15: retroactive planet-token/first-player choice, resolves *before* `SET-BW-075` even though the card is chosen there) | deep `SetupDecider` integration |
| Resource tokens | Storage Facilities (3 at game start, +1/worker each Regrouping, max 3) | BW2's `Player.resourceTokens` |
| Regrouping-end | Riches Of Aiur (undeplete up to 2 cards at Regrouping end; immune to opponents' depletion Event cards) | new Regrouping-close trigger + a read-site gate on the existing depletion Event-card family |
| Off-board (D11) | Covert Operations (3 Ghosts off-board, move to planet on Mobilize, build-to-card), Conclave Fleet (any built unit to card, D12 reaction window to move to a friendly base area on any Mobilize reveal) | `UnitLocation.HeldOnLeadershipCard` + Build/Mobilize integration |

Deferred (catalog data present, no `LeadershipCardEffect`, withheld from `legalCommands` by
the same "authored only once its effect exists" pattern BW1 already established for its own
deferred content):
- The Overmind, Warp Gate (BW4 — installations)
- The Sons Of Korhal (BW5 — Special Order Pool)
- All 12 Stage II and 12 Stage III cards (BW10/BW11)

## Sub-milestones (commit boundaries)

1. **BW3.1 — D11 `UnitLocation`.** `Unit(UnitId, PlanetId, int)` → `Unit(UnitId, UnitLocation)`.
   Compiler-forced reader audit; no behavior change (nothing mints `HeldOnLeadershipCard` yet).
2. **BW3.2 — Leadership catalog framework.** `LeadershipCardId`, `LeadershipCardDef`,
   `LeadershipCardEffect` (sealed, mirrors `EventCardEffect`), all 42 cards ingested, 15
   Stage-I-in-scope ones get a real `effect`.
3. **BW3.3 — D3 choice mechanism.** Generic stage-agnostic "choose one, reveal together,
   resolve clockwise" machinery, stored-and-redacted.
4. **BW3.4 — Setup path wiring.** `SET-BW-075` step insertion, `GAL-BW-145`, real BW deck/
   building/order-token assembly.
5. **BW3.5 — Regrouping wiring + `WIN-BW-045`.**
6. **BW3.6 — D12 reaction window** (built ahead of its only BW3 consumer, Conclave Fleet).
7. **BW3.7 — the 6 SV-trait cards.**
8. **BW3.8 — the 2 permanent-resource cards.**
9. **BW3.9 — the 3 setup-flow cards.**
10. **BW3.10 — Storage Facilities + Riches Of Aiur.**
11. **BW3.11 — Covert Operations + Conclave Fleet.**
12. **BW3.12 — verify/review/close-out.**

## Design notes carried from research (not repeated in brood-war-plan.md)

- `LeadershipCardId(Faction faction, Stage stage, int index)` — cards are per-faction,
  never randomized, so a compound printed-position id (mirroring how per-faction combat/tech
  cards are transcribed) is cheaper than a name-based id and gives `index` meaning identical to
  `CardId`'s own "physical copy" role.
- Player gains: `chosenLeadershipCards: PSet<LeadershipCardId>` (every card ever chosen, across
  all stages so far — backs `LEAD-BW-030`'s skip and `LEAD-BW-070`/`WIN-BW-045`'s gate) and
  `leadershipCardsInPlayArea: PSet<LeadershipCardId>` (the subset that stays in play per
  `LEAD-BW-050` — explicit "place in play area" text, SV trait, or Hero trait).
- Permanent resources: `Player.grantedPermanentResources: PVector<ResourceCardDef>`, read
  through a widened `ResourcePaymentQuery` (index space extends past
  `catalog.permanentResources().size()`) and `WinQuery.totalResources`.
- D12's roster lives on `Frame.ExecutionFrame`, structurally identical to
  `Frame.PlanningFrame.pendingPreemptiveActionChoices`/`pendingUnexpectedActionChoices` (F14).

## As implemented

### BW3.1 — D11 `UnitLocation`

`engine.state.UnitLocation` (sealed: `InArea(PlanetId, int)` / `HeldOnLeadershipCard
(LeadershipCardId)`) plus `engine.state.LeadershipCardId(Faction, Stage, int)` (a bare id, no
catalog data yet — that's BW3.2). `Unit(UnitId, PlanetId, int)` becomes `Unit(UnitId,
UnitLocation)` with the old three-arg shape kept as a convenience constructor delegating to
`InArea` — this meant every *construction* call site (`SetupApplier`/`BuildApplier`/
`MobilizeApplier`/`RegroupingApplier`, every test fixture) needed no change at all; only
*readers* of `.planet()`/`.areaIndex()` did, exactly the "compiler enumerates every reader" bar
D11 sets. `Unit.inArea()` (`Optional<UnitLocation.InArea>`) is the one narrowing accessor,
mirroring `Frame.BattleFrame#resolvingSkirmish`'s existing style for a sealed field.

New `engine.query.UnitLocationQuery` (`isOnPlanet`/`isInArea`) is the one place every ordinary
(on-planet-only) rule reads through — `RegroupingQuery`, `ConstructionQuery`, `BattleQuery`,
`OrderPlacementQuery`, `BuildDecider`, `BattleDecider`, `MobilizeDecider`, `EventCardDecider`,
`LegalCommandGenerator` (10 files, ~30 call sites) all switched to it, each now correctly reading
"false" for an off-board unit — area control, area unit limits, `REGR-BG-020`, and battle
participation. `engine.query.ComponentLimitQuery` and `WinQuery.isEliminated`/
`eliminationVictoryWinner` needed **no change**: both already count by presence in
`GameState.units()`'s keyset/values, never by location, so they already gave D11's "yes, counts
off-board" answer for free.

One new `Rejection.UnitHeldOnLeadershipCard(UnitId, RuleId)`: `Command.TransportUnit` needs an
actual source `PlanetId` for its route-connectivity check, which an off-board unit has none of —
refused rather than crashing, structurally unreachable today (nothing mints `HeldOnLeadershipCard`
until BW3.11) but a real, correctly-typed answer once it is. `Command.MoveUnit` needed no new
rejection — its existing `Rejection.UnitNotOnActivePlanet` already reads correctly for "not on
this planet," on-board-elsewhere or off-board alike.

No base-game behavior change (nothing mints `HeldOnLeadershipCard` yet); one new serialization
round-trip test (`GameStateSerializationTest.unitHeldOnLeadershipCardRoundTripsThroughSerialization`)
proves the new sealed variant survives regardless. Wire-manifest regenerated for the new
`Rejection` variant (`docs/data/wire-manifest.json`).

### BW3.2 — Leadership catalog framework

`engine.catalog.LeadershipCardDef` (mirrors `EventCardDef`'s own shape exactly) and
`engine.catalog.LeadershipCardEffect` (sealed, mirrors `EventCardEffect`), plus a new
`engine.catalog.LeadershipCardFixtures` (mirrors `EventCardFixtures`) transcribing all 42 cards
from `docs/data/bw_leadership_cards.ods` (extracted via a one-off Python/ElementTree script into a
TSV, not checked in) into `Catalog.leadershipCards`. `CatalogExporter.CATALOG_SCHEMA_VERSION`
bumped 37 → 38 (the exporter itself is fully generic/reflection-based, so needed no per-field
code); both the wire manifest and the golden catalog export were regenerated.

Every card's printed data (name, starting roster, `specialVictoryTrait`/`heroTrait`/
`keepInPlayArea` traits, card text) is transcribed regardless of whether its mechanic is authored
— `LeadershipCardEffect` is what's actually deferred: 8 non-trivial variants cover the 9 BW3-scoped
Stage I cards that need one (`GrantsPermanentResources` shared by Endless Hunger/Orbital Platform;
one variant each for Forward Planning, Glimpse Of The Future, Emperor Arcturus I, Storage
Facilities, Riches Of Aiur, Covert Operations, Conclave Fleet); the 6 Special-Victory-trait cards
need no effect variant at all, just the flag (F10: the objective itself already lives in
`Catalog.specialVictoryObjectives`); The Overmind/Warp Gate/The Sons Of Korhal (BW4/BW5) are
transcribed with empty `effects` and `specialVictoryTrait = false`, the same "authored in the
milestone that owns its mechanic" withholding BW1 established for its own deferred content.
`LeadershipCardCatalogTest` proves the whole table's shape (42 cards, 3+2+2 per faction, one
Special-Victory card per faction, one Hero-trait Stage II card per faction except Tassadar's two
— seven heroes total, confirming F17 — and exactly the 15 BW3-scoped Stage I cards carrying a
real effect or the SV flag, the other 3 carrying neither).

No `Command`/`Event`/`Rejection`/behavior change yet — pure catalog data, unreachable from any
handler until BW3.3 builds the choice mechanism.

### BW3.3 — D3 simultaneous secret Leadership-card choice

New `engine.state.PendingLeadershipChoice(Stage, PMap<PlayerId,LeadershipCardId> committed,
PSet<PlayerId> awaiting, PSet<PlayerId> deferred)` — `deferred` is Subtle Planning's (BW11) own
seam, built now and always empty, mirroring `Frame.BattleFrame.pendingAdaptiveDraw`'s "seam built
early, consumer later" precedent. Added as an `Optional` field to *both* `Frame.SetupFrame` and
`Frame.RegroupingFrame` (new `SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS`/`RegroupingStep
.CHOOSE_LEADERSHIP_CARDS` enum constants, schema-only — nothing transitions into them yet, that's
BW3.4/BW3.5), so the one `LeadershipDecider`/`LeadershipApplier` implementation genuinely serves
both phases per D3's own "share the one implementation" note; a new `engine.query
.LeadershipChoiceQuery.pendingChoice` (mirrors `RoundQuery`'s "structural navigation, safe from
both Decider and Applier" precedent) locates whichever frame currently carries one.

New `Command.ChooseLeadershipCard(player, card)`, `Event.LeadershipChoiceOpened`/
`LeadershipCardCommitted`/`LeadershipCardsRevealed`, four new `Rejection` variants
(`NoLeadershipChoicePending`/`NotAwaitingLeadershipChoice`/`WrongLeadershipCardFactionOrStage`/
`LeadershipCardEffectNotYetAvailable`), all citing `RuleId.LEAD_BW_020` (no more granular ID
exists per failure mode). `LeadershipDecider.decideChooseLeadershipCard`: refuses unless a
roster is open, the player is in `awaiting`, the card matches his own faction/the roster's stage,
and the card is offered (new `engine.query.LeadershipCardOfferingQuery.isOffered` — a
Special-Victory-trait card needs no effect at all, F10; an effect-carrying card is offered only
once `isResolvable` recognizes that variant, extended one line per later sub-milestone as each
`LeadershipCardEffect` is authored). Commits are hidden (`EventRedactor`/`PlayerView` blank every
`committed` entry but the viewer's own — a new `PlayerView.withoutHiddenLeadershipChoices` mirrors
`withoutHiddenBattleCards`'s "stored-but-redacted" pattern for a different sealed-frame pair)
until the roster empties, at which point the same command's own event batch also reveals
everyone's choice, folds `Player.chosenLeadershipCards`/`leadershipCardsInPlayArea` (`LEAD-BW-050`:
the latter only for cards with `keepInPlayArea`), and resolves each chosen card's own
`LeadershipCardEffect` in `LEAD-BW-040`'s clockwise-from-first-player order (`RoundQuery
.seatingOrder`) — via `Applier.applyAll` previewing cumulative state between resolutions, the same
"decide previews its own multi-event batch" pattern `EventCardDecider.resolveCard` already uses.
`LeadershipDecider.resolveEffect`'s dispatch is a plain `if (effects.isEmpty()) return List.of();
throw ...` for now (no card offered today carries a real effect) — genuinely unreachable rather
than a placeholder, since the offering gate excludes every not-yet-resolvable variant; the switch
proper lands with BW3.8's first real `LeadershipCardEffect` case.

`Player` gains two trailing `PSet<LeadershipCardId>` fields (`chosenLeadershipCards`/
`leadershipCardsInPlayArea`) — the single largest mechanical diff of this sub-milestone, since
`Player` is a 13-(now 15-)field record with ~200 direct construction call sites across the
codebase; a scripted balanced-paren rewrite handled the append, but every genuine "copy an
existing `Player` and change one field" helper (`Applier`'s thirteen `withXxx` methods,
`ResourcePaymentApplier`, `PlayerView`) needed a manual follow-up fix to thread the two new fields
through from the source `player` rather than blanking them — caught by re-deriving the "which
call sites already read `player.something()` for other fields but got a blind `HashTreePSet
.empty()` insert for these two" pattern, since a blind script insert is correct only at a
brand-new-Player construction site, never a copy-with-modification one. Test-only
`PlaytestFixtures` enrichers were left blanking the two new fields (and `resourceTokens`), matching
that file's own pre-existing convention of not bothering to preserve every field.

Full layered coverage: `LeadershipDeciderTest` (refusal per precondition, single-commit vs
last-commit-reveals-and-resolves, identical behavior on both frame types, `openChoice`'s roster
derivation) and a `GameStateSerializationTest` round-trip for a populated `PendingLeadershipChoice`
on both frame shapes. `RuleCoverageReportTest`'s `IMPLEMENTED_RULES` snapshot and the wire manifest
both regenerated for the new citation/shapes.

### BW3.4 — Setup path wiring (`SET-BW-075`, `GAL-BW-145`)

`SetupDecider.assembleEventDeck` now branches its trailing `Event.SetupStepAdvanced` target on
`state.ruleset().broodWar()`: `SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS` under Brood War,
straight to `DRAW_PLANETS` under the base game (unchanged). A new `resolveLeadershipChoiceStep`
case in `resolveAutoSteps` opens the Stage I roster (`LeadershipDecider.openChoice`) the moment
that step is reached with no roster yet open, then — the *same* case, re-entered by the auto-
cascade's own loop — correctly falls through to "await real commands" once one is; a new
`LeadershipChoiceQuery.alreadyChosenForStage` (derived from `Player.chosenLeadershipCards`, the
same fact `LEAD-BW-030`'s Regrouping-side skip will read in BW3.5) tells the *next* pass through
this step, after the roster has genuinely closed, to advance to `DRAW_PLANETS` — distinguishing
"never opened" from "opened and resolved" without a second stored flag.

`GAL-BW-145`: `SetupDecider.decidePlaceStartingForces` now resolves its starting roster/worker
grant through a small `StartingRoster(units, workers)` record and a new `startingRosterFor`
helper — the base game's own `FactionSheetDef` under `!broodWar`, or (under Brood War) the
player's own chosen Stage I `LeadershipCardDef` (`player.chosenLeadershipCards()` filtered to
`Stage.I`, guaranteed present since `SET-BW-075` always resolves upstream of `PLACE_STARTING_FORCES`).

**Explicitly deferred, not silently dropped** (all three genuinely blocked on missing catalog
data, not an oversight): `SET-BW-006`/`007`'s "add the Brood War Combat/Technology/building
tokens" half (BW9 hasn't ingested the 19 Combat + 24 Technology Brood War card designs yet —
`splitFactionDecks` still reads the base-game-only `factionCardPool`, unchanged, since the
*removal* half these rules also need was already fully handled at BW1 via
`ComponentAvailability`); `SET-BW-009`'s "Event cards... shuffled into the appropriate core
decks" half (`EventCardDef` carries no `ComponentAvailability` field at all yet — genuinely
BW11's own content; the Resource-card half of `SET-BW-009` was already complete at BW1, via the
same planet-availability filter `drawPlanets` already applies); `SET-BW-065`'s own
player-count → removal-count table (its numbers assume the Brood War Event cards are already in
the 70-card pool, which they aren't until BW11 — using them today would remove the wrong count
relative to what's actually there, so `assembleEventDeck` keeps `SET-BG-060`'s base-game table
under both rulesets for now, a correctness call, not a gap).

New tests: `SetupDeciderTest` (two Brood-War-specific cascade tests — opening the roster stops
short of drawing planets, and both seats choosing cascades on through to `PLACE_PLANETS_ROUND_1`,
mirroring the file's own base-game sibling tests) and `StartingForcesDeciderTest` (a Brood War
placement sourcing its roster from a chosen Stage I card, same shape as the base-game fixture but
provably different data). Two `LeadershipDeciderTest` fixtures needed correction once this
sub-milestone's own auto-cascade became reachable: a `SetupFrame` sitting at
`CHOOSE_STAGE_I_LEADERSHIP_CARDS` with no roster yet open is no longer a genuine "nothing
pending" state under Brood War (the pre-dispatch cascade would open one before the command under
test ever ran) — switched to a `Frame.PlanningFrame` fixture instead, and the
reveal-and-resolve test now asserts only its own leading two events rather than the full
downstream cascade tail.

### BW3.5 — `RegroupingStep.CHOOSE_LEADERSHIP_CARDS` (`REGR-BW-015`) + `WIN-BW-045`

`RegroupingDecider.resolveSteps1Through7` now, after Step 4 (`RETRIEVE_WORKERS`), checks (Brood
War only) `LeadershipChoiceQuery.needsChoiceThisRegroupingPhase` — a new query combining `{@code
LEAD-BW-030}`'s "already chosen for this stage" skip (`alreadyChosenForStage`, the same derived
fact `SET-BW-075` already reads) with a new `currentStage` read of the Event deck's own top card
(mirroring `WinQuery.isTopEventCardStageIII`'s identical shape). If a fresh roster genuinely needs
opening, the method emits the `RegroupingStepAdvanced(CHOOSE_LEADERSHIP_CARDS)`/
`LeadershipChoiceOpened` pair and returns early, pausing; otherwise (the base game always, or
Brood War once `LEAD-BW-030` skips) it falls straight through to a new `continueFromGainConquestPoints`
— the old Steps 5–7 body, extracted verbatim, renumbered to 6–8 per `REGR-BW-015`. Base-game replays
stay byte-identical: the `CHOOSE_LEADERSHIP_CARDS` step-advance event is conditionally emitted at
all (mirrors `SetupDecider.assembleEventDeck`'s own conditional next-step choice), never a visited-
but-instantly-passed-through marker. `RegroupingDecider.resolveStepConclusions` — the existing seam
that resumes Steps 9/10 once a command interrupts them — gained a matching first check: once a
genuinely-opened roster's `pendingLeadershipChoice` empties (a real `Command.ChooseLeadershipCard`
closed it), it resumes via the same `continueFromGainConquestPoints`, reusing `Decider`'s existing
`runAutoTransitions` fixed-point loop (which already re-invokes `resolveRegroupingCascade` — and
therefore `resolveStepConclusions` — on every iteration) rather than adding any new cascade-
triggering machinery to `Decider` itself.

`WIN-BW-045`: `WinQuery.meetsSpecialVictoryObjective` now also requires (Brood War only) that the
player has chosen a Leadership card carrying the Special Victory trait (`LEAD-BW-070`) among his
`chosenLeadershipCards` — a new shared `hasSpecialVictoryTraitCardChosen` helper. Aldaris's own
special objective (`WIN-BG-110`/`120`, expressed as a game-wide Normal-Victory-threshold raise and
an End-game-Victory override rather than a Regrouping Step 8 achievement check) needed the *same*
gate: `WinQuery.isAldarisInPlay` (its two real consumers, `normalVictoryThreshold` and
`resolveEndGameVictoryWinners`) now takes a `Catalog` and, under Brood War, also requires Aldaris
to have chosen "Predestined" — otherwise a Brood War game where Aldaris didn't choose his own SV
card would still, wrongly, raise every other player's threshold to 20 and reserve End-game Victory
for him alone. `normalVictoryThreshold` gained a `Catalog` parameter to reach it (one real call
site, `RegroupingDecider.checkNormalVictory`, already had `catalog` in scope).

New tests: `RegroupingDeciderLeadershipTest` (opens-and-pauses, base game never opens at all,
`LEAD-BW-030`'s skip, and `resolveStepConclusions`'s own resume) and two `WinQueryTest` additions
(an otherwise-qualifying board state failing without the chosen SV card and passing with it, for
both an ordinary faction and Aldaris's own differently-shaped objective).

### BW3.6 — Decision D12's order-reveal reaction window

Built ahead of its only BW3 consumer (Conclave Fleet, BW3.11) so that milestone's remaining work
is just the "use" reaction command plus off-board unit minting. `Frame.ExecutionFrame` gains a
third field, `PSet<PlayerId> pendingOrderRevealReactions` (a 2-arg convenience constructor
preserves every existing base-game call site, defaulting it empty — `withPendingOrderRevealReactions`
is the one mutator). `Command.RevealOrder`'s decider (`ExecutionDecider.decideRevealOrder`) gained
a `Catalog` parameter and now, after emitting `Event.OrderRevealed`, computes a new private
`orderRevealReactionRoster(state, catalog, revealer, type)`: for a Mobilize reveal only
(`type != MOBILIZE` short-circuits to `List.of()`, since no other order type has a printed reaction
today), every other player in seating order — skipping eliminated players — whose
`Player.leadershipCardsInPlayArea` holds a card whose first `LeadershipCardEffect` is
`HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal` (Conclave Fleet's own shape) joins the roster.
A non-empty roster appends `Event.OrderRevealReactionsOpened(pending)`; an empty one appends
nothing, so a base-game replay (no Leadership cards exist at all) stays byte-identical by
construction — `orderRevealReactionRoster` returns `List.of()` for every player, always.

`Command.DeclineOrderRevealReaction(PlayerId player)` is the new command: `ExecutionDecider
.decideDeclineOrderRevealReaction` refuses `Rejection.WrongPhase` unless a `Frame.ExecutionFrame`
sits on top of the stack, and `Rejection.NoOrderRevealReactionPending(player, rule)` unless
`player` is actually on the open roster; otherwise it emits `Event.OrderRevealReactionDeclined
(player)`. Both `decideExecuteOrder` and `decideTakeEventCardOption` gained an identical new gate,
checked right after their existing `OrderNotRevealed` guard: `Rejection.OrderRevealReactionPending
(RuleId.EXEC_BG_030)` refuses either command outright while any reaction is still pending — Step
resolution genuinely pauses on the reveal until every reactor has used-or-declined. No real base-
game rule ID exists for this Brood-War-only gate, so both new rejections cite `RuleId.EXEC_BG_030`
(the same "no dedicated ID" treatment several earlier Brood-War gap-fixes already used) — the D12
mechanism itself has no rules.md entry of its own since it is an engine-level scheduling device,
not a printed rule.

`ExecutionApplier` gained two matching folds — `applyOrderRevealReactionsOpened` (installs the
roster via `withPendingOrderRevealReactions`) and `applyOrderRevealReactionDeclined` (removes just
the declining player, `frame.pendingOrderRevealReactions().minus(event.player())`) — both wired into
`Applier.java`'s dispatch switch right after `Event.OrderRevealed`. Both events are fully public
(who might react, and who declined, are never hidden information): `EventRedactor` and
`RedactedEvent` gained matching pass-through cases/records with no redaction. `LegalCommandGenerator`
gained `legalDeclineOrderRevealReactions`, brute-forcing the one candidate `Command
.DeclineOrderRevealReaction(player)` through `Decider.decide` exactly like every other single-
candidate legal-command helper in the class.

New tests: `DeciderTest` gained the roster-open case (Mobilize reveal with an opponent's Conclave
Fleet in play area), the non-Mobilize negative case (same card, Build order, no roster opens), the
`ExecuteOrder`/`TakeEventCardOption` pending-reaction refusals, and the decline success/refusal
(no-pending, wrong-phase) cases; `ApplierTest` gained the two fold tests (`OrderRevealReactionsOpened`
installs the roster; `OrderRevealReactionDeclined` drains just the declining player). Regenerated
`docs/data/wire-manifest.json` for the new `Command`/`Event`/`RedactedEvent` shapes.

### BW3.7 — the 6 Special-Victory-trait Stage I cards

No new production code: the six SV-trait cards (The Swarm, A New Power Rising, Raynor's Raiders,
Terran Dominion, Predestined, Domination) were already fully functional as an emergent property of
BW3.2–BW3.5 — `LeadershipCardOfferingQuery.isOffered` already returns `true` for a
`specialVictoryTrait` card with no `LeadershipCardEffect` needed at all (F10), `LeadershipDecider
.resolveEffect`'s empty-effects branch already folds nothing beyond the standing chosen/play-area
bookkeeping, and `WinQuery.meetsSpecialVictoryObjective`'s `WIN-BW-045` gate (BW3.5) already reads
exactly this trait. One new capstone test, `LeadershipDeciderTest
.everyFactionsSpecialVictoryCardIsOfferedAndResolvesToChosenAndInPlayArea`, proves it for all six
factions at once: every SV card is offered, and a six-player roster choosing them all resolves
`chosenLeadershipCards`/`leadershipCardsInPlayArea` correctly for every one.

### BW3.8 — the 2 permanent-resource Stage I cards (Endless Hunger, Orbital Platform)

No new `Player` field, deliberately: a granted permanent resource is fully derived from `Player
.chosenLeadershipCards` via a new `LeadershipChoiceQuery.grantedPermanentResources(state, catalog,
player)` — for each chosen card whose own effect is `LeadershipCardEffect.GrantsPermanentResources`,
its `resources()` are collected. `LeadershipDecider.resolveEffect`'s new case for this variant
returns no trailing event at all (`List.of()`): choosing the card, already folded via the same
command's `Event.LeadershipCardsRevealed`, is the only fact the grant needs — the same reasoning
that made BW3.7's SV-trait cards need no event either. `LeadershipCardOfferingQuery.isResolvable`
gained its first real case (not just `default -> false`), a template BW3.9–BW3.11's own effects
follow.

`ResourceCardId.PermanentResourceId(PlayerId owner, int index)`'s index space now extends past
`catalog.permanentResources()`'s own fixed two: a new `ResourcePaymentQuery.availableResourceCards
(GameState, Catalog, PlayerId)` overload (the existing 2-arg one is unchanged, base-two-only, for
callers with no `Catalog` in scope) and a widened `defOf` (now `(GameState, Catalog,
ResourceCardId)` — the `PermanentResourceId` itself already names its owner, so no separate
`player` parameter was needed) resolve a granted index against `grantedPermanentResources`. A
granted resource is still never force-minable (`RES-BG-060`) — `classify`'s own `instanceof
PermanentResourceId` branch already covers *any* index, base or granted, with no change needed.
Every call site with the narrowing 2-arg `capacityOf`/`typeOf`/`availableResourceCards` shape
threaded `state`/`catalog` through instead (`BuildDecider.classifyPayment`,
`LegalCommandGenerator.headroom`/`candidateCardsOfType` — the latter now also *enumerates* granted
indices, so a construction command can actually be paid with them via `legalCommands`, not just
accepted if hand-authored). `WinQuery.totalResources` sums granted capacities into `RuleId.WIN_BG_030`'s
own tiebreaker too.

New tests: two `ResourcePaymentQueryTest` additions (a chosen grant card widens `availableResourceCards`
with the right capacity/type, resolves correctly, and still can't be force-mined; a player with no
grant card has nothing beyond the base two) and a `LeadershipDeciderTest` addition (Orbital
Platform's own full choose/resolve cycle, checked by reading `grantedPermanentResources` back off
the post-fold state).

### BW3.9 — the 3 Setup-flow Stage I cards (Forward Planning, Glimpse Of The Future, Emperor Arcturus I)

The most Setup-flow-invasive of BW3's remaining card work, per the milestone table's own call.
`LeadershipCardOfferingQuery.isResolvable` gained three more real cases (all `true`, no new
resolution event needed for the first two — see below); `LeadershipDecider.resolveEffect` gained
matching cases.

**Forward Planning** (`LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet`) needed no new
state or event at all — a pure standing-modifier read at its two real Setup call sites via a new
`LeadershipChoiceQuery.grantsSecondBasePerPlanet(state, catalog, player)`. `SetupDecider
.decidePlacePlanet`'s own `alreadyHasBase` gate becomes `!alreadyHasBase || forwardPlanning`, so a
second (or later) placement still offers `Event.BaseDecisionPending`; `decideDeclineBasePlacement`
(which gained a `Catalog` parameter — its one new call site, `Decider.java`'s dispatch, needed
updating) now refuses the card's own holder outright with a new `Rejection
.ForwardPlanningBaseIsMandatory(RuleId.GAL_BG_080)`, in *either* round, since the printed text
("you receive 2 bases... place 1 of them on each") is never optional the way an ordinary player's
round-1 decision is.

**Glimpse Of The Future**
(`LeadershipCardEffect.ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute`) also
needed no new state/event, but touches two decide methods more deeply. A new `LeadershipChoiceQuery
.zAxisRouteController(state, catalog)` finds the one seated player (if any) holding the card — at
most one is ever possible, since it's Kerrigan's own and a faction is claimed by at most one seat.
`SetupDecider.decidePlaceZAxisRoute`'s turn check now accepts *either* `SetupQuery
.currentZAxisRoutePlacer` himself *or* the controller acting on his behalf — but `Event
.ZAxisRouteCreated`'s own owner field is always the real nominal placer (`routeOwner`, read off
`currentZAxisRoutePlacer` before the authorization branch), never `command.player()`, so submitting
on someone else's behalf never reassigns the route itself. `decidePlaceStartingForces` needed a
real shape change to carry this: `Event.StartingForcesPlaced.transport`/`route` (a single pair)
widened to `transports: Map<TransportId, RouteId>` (mirroring `Event.TransportsGrantedByEventCard`'s
own shape) — an ordinary player still gets exactly one entry, but the Glimpse holder ignores
`command.transportRoute()` entirely and instead receives one freshly-minted transport per
navigation route already connected to his base planet (`ConstructionQuery.routeConnectsToPlanet`
enumerated over `state.routes().keySet()`), his own printed text overriding rather than adding to
the ordinary single grant. `SetupApplier.applyStartingForcesPlaced`, `EventRedactor`/`RedactedEvent
.StartingForcesPlaced` (both fully public, no redaction change), and the handful of existing
`ApplierTest`/`StartingForcesDeciderTest` call sites all followed the widened shape.

**Emperor Arcturus I** (`LeadershipCardEffect.SelectsOwnStartingPlanetsAndMayReassignFirstPlayer`,
F15) is the one card needing a genuine extra player choice, and the one place BW3 introduces a
second sealed "resolution" hierarchy: `engine.state.LeadershipCardResolution` (one variant,
`SelectsStartingPlanetsAndReassignsFirstPlayer(Optional<PVector<PlanetDefId>> chosenPlanets,
Optional<PlayerId> newFirstPlayer)` — both printed powers are independently optional, matching
"you *may* select... you *may then* choose"). Deliberately placed in `engine.state`, not
`engine.command` alongside its sibling `EventCardResolution`: unlike an `EventCardResolution`
(read-and-discarded within the one command that names it), this needs to survive from the moment
its owner commits until the moment the whole roster reveals and resolves — a *different* player's
command in general (whoever is last to commit) — so it has to live on `PendingLeadershipChoice`
itself (a new trailing `resolutions: PMap<PlayerId, LeadershipCardResolution>` field, folded by
`LeadershipApplier.applyLeadershipCardCommitted` alongside `committed`/`awaiting`), and `engine.state`
may not depend on `engine.command` (`docs/architecture.md §9`'s dependency direction) the way
`Command.ChooseLeadershipCard` (which already depends on `engine.state` for `LeadershipCardId`
itself) can depend the other way. `Command.ChooseLeadershipCard` gained a matching trailing
`Optional<LeadershipCardResolution> resolution` (2-arg convenience constructor preserves every
existing call site); `Event.LeadershipCardCommitted` gained the identical field, hidden from every
other viewer the same way `card` itself already is (`EventRedactor`/`RedactedEvent`/`PlayerView`'s
`withoutHiddenLeadershipChoices` all updated in lockstep — the last of these also needed a matching
redacted `resolutions` map on the frame-level bootstrap/reconnect path, not just the event stream).

`LeadershipDecider.decideChooseLeadershipCard` validates `command.resolution()` eagerly at commit
time via a new `validResolution` helper: `Optional.empty()` is always legal (declining both
powers, or naming a card that doesn't need one at all); a present resolution is legal only for
Emperor Arcturus I's own effect, and only if each present field is itself genuinely legal —
`chosenPlanets` names exactly two distinct planets from `CatalogAvailabilityQuery.reachable`,
`newFirstPlayer` names a currently seated player — refused otherwise with a new `Rejection
.IllegalLeadershipCardResolution(card, RuleId.LEAD_BW_020)`, mirroring `Rejection
.IllegalEventCardResolution`'s identical role. The reveal-and-resolve loop threads the closing
roster's full `resolutions` map through to `resolveEffect`, which now takes an `Optional
<LeadershipCardResolution>` alongside the card — Emperor Arcturus I's own case resolves both
powers *immediately*, in the same command, right there in seating order alongside every other
chosen card's own resolution (F15: "resolves upstream of the step that chose it" turns out to mean
"resolves eagerly within this same command, ahead of `SetupStep.DRAW_PLANETS`, the next auto-step,
ever running"): `chosenPlanets` reuses `Event.PlanetsDrawn` verbatim — a `Map.of(player,
chosenPlanets)` hand plus its own `areaCounts`, `state.rng()` unchanged (no shuffle involved,
folded as a no-op through `Event#rngAfter`'s existing generic mechanism) — since `SetupApplier
.applyPlanetsDrawn`'s own fold is purely additive per player and was already safe to call more than
once in a game; `newFirstPlayer` emits a new `Event.FirstPlayerReassigned(player)`, folded by a new
`SetupApplier.applyFirstPlayerReassigned` mirroring `applyFirstPlayerDetermined`'s identical
one-line `Flow.firstPlayer` overwrite. Both are fully public — `EventRedactor`/`RedactedEvent`
gained a matching pass-through case/record for `FirstPlayerReassigned`. Because `RoundQuery
.seatingOrder(working)` is read *once*, before the reveal-and-resolve loop begins, reassigning
`Flow.firstPlayer` mid-loop never retroactively reorders *this* roster's own resolution sequence —
only every later "starting with the first player, clockwise" derivation downstream of it, exactly
F15's own distinction.

`SetupDecider.drawPlanets` (`DRAW_PLANETS`, the step immediately following `SET-BW-075`'s own
Stage I choice) needed no new state to honor this — `Planet.inPlayerHand` already carries the fact
live: it now computes `alreadyAssigned`/`alreadyDealt` by scanning `state.planets().values()` for
any planet already claimed by a player's hand (structurally only ever Arcturus's own two, this
early in Setup), excludes those from its own shuffle pool, and skips that player entirely when
dealing two-per-seat to everyone else — so a genuinely undersized remaining pool never causes an
index-out-of-bounds the way an unconditional deal would.

New tests (`SetupDeciderLeadershipStageOneCardsTest`, new file): Forward Planning's
`BaseDecisionPending` firing on a second placement despite already having a base, and its decline
refusal in round 1; Glimpse Of The Future's cross-player `PlaceZAxisRoute` (owner stays the real
nominal placer) and its multi-transport `PlaceStartingForces` grant (two connected routes, two
transports, `command.transportRoute()` ignored); Emperor Arcturus I's resolution validation (valid,
wrong planet count, unseated first player, present-on-a-card-that-needs-none), the full commit-then-
reveal cycle proving `PlanetsDrawn`/`FirstPlayerReassigned` both fire, and `drawPlanets` itself
skipping an already-dealt player and excluding his planets from the pool.

### BW3.10 — Storage Facilities + Riches Of Aiur

Both cards needed a genuine new mechanism — a recurring, per-Regrouping-Phase player choice —
distinct from every prior BW3 card, which resolved once and for all at Leadership-choice time.
`Frame.RegroupingFrame` gained two more trailing `PSet<PlayerId>` rosters,
`pendingResourceTokenChoices`/`pendingUndepleteChoices` (canonical arity grows to six; every prior
convenience constructor preserved, defaulting both empty), each gating `Decider`'s own Regrouping
cascade the identical way `pendingStrategyChoices`/`pendingLeadershipChoice` already do — chosen
over a non-blocking "submit any time" command specifically because Steps 1–7 (and, for Riches Of
Aiur, the Step 9→10 close) can otherwise resolve a whole Regrouping Phase automatically with zero
real commands in between, closing the window before an un-gated command could ever be submitted.

**Storage Facilities** (`LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase`)
has two distinct timings sharing one event, `Event.ResourceTokensGranted(player, tokens)`: the
mandatory one-time "at the start of the game" grant, and the recurring "at the start of each
Regrouping Phase" grant. Unlike every earlier BW3 resolution (all optional), the game-start grant is
mandatory, so `LeadershipDecider.validResolution` gained a real per-effect branch requiring `LeadershipCardResolution
.GrantsResourceTokensChoice(tokens)` to be present and sum to exactly `atGameStart` — a second real
variant on that sealed interface, alongside Emperor Arcturus I's own. The recurring grant is
triggered by a new `Command.ChooseRegroupingResourceTokens(player, tokens)`, legal only while
`player` — the card's own holder, at most one per game (Raynor-locked) — sits on the open
`pendingResourceTokenChoices` roster, itself computed by a new `LeadershipChoiceQuery
.pendingResourceTokenChoiceRoster` at `Event.RegroupingPhaseBegan` (which gained a second trailing
`PVector<PlayerId>` field mirroring `pendingStrategyChoices`'s own shape) — only when `min(Player
.workerPool.available, maxPerRegroupingPhase) > 0`, so a holder with an empty pool is never asked a
meaningless choice. The cap itself is read *live* off `Player.workerPool.available` at
`decide`-time rather than snapshotted anywhere: since the gate blocks Steps 1–7 (including Step 4's
own worker retrieval) until this roster drains, the live count can never have moved from its
true "start of the Regrouping Phase" value by the time the command is decided — a derive-don't-store
simplification the gate ordering itself makes safe. `LeadershipApplier.applyResourceTokensGranted`
adds the tokens onto `Player.resourceTokens` (BW2's own field) and, only if a `Frame.RegroupingFrame`
genuinely has the player on this roster, drains him from it — a no-op for the game-start grant, since
no `RegroupingFrame` is on the stack yet at Setup.

**Riches Of Aiur** (`LeadershipCardEffect
.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion`) needed no immediate
resolution at all when chosen — both printed clauses are read/triggered from elsewhere. The
end-of-Regrouping undeplete clause opens its own `pendingUndepleteChoices` roster the instant Step 9
(Discard Combat Cards) opens — a new `Event.UndepleteChoiceOpened(pending)` folded by
`RegroupingDecider.resolveStepConclusions` right after that step's own `RegroupingStepAdvanced`,
computed by `LeadershipChoiceQuery.pendingUndepleteChoiceRoster` (the holder, but only if `LeadershipChoiceQuery
.hasAnyUndepletableResourceCard` finds at least one of his own currently-`PARTIALLY_DEPLETED`
Resource cards — mirroring the "never ask a meaningless choice" precedent above). A new `Command
.UndepleteResourceCards(player, cards)` — `cards` may be empty, the printed "you may" declined —
resolves it: up to `maxCardsPerRegroupingPhase` of the player's own `PARTIALLY_DEPLETED` cards step
back to `Depletion.NONE` via a new `Event.ResourceCardsUndepletedByLeadershipCard`, folded by
`RegroupingApplier.applyResourceCardsUndepletedByLeadershipCard` (reusing that file's own private
`withDepletion` helper) with the same conditional roster-drain shape as Storage Facilities' fold.
`RegroupingDecider`'s own Step 10 gate (`resolveStep10`'s guard) now also requires
`pendingUndepleteChoices().isEmpty()`, alongside `owesDiscard().isEmpty()`.

The immunity clause ("your resources may not be depleted by opponents' Event cards") is a pure
read-site gate: a new `LeadershipChoiceQuery.hasResourceDepletionImmunity(state, catalog, owner)`,
checked in `EventCardDecider.resolveDepleteAreas` (Refinery Bombardement/Sabotage, Materials
Shortage) for each named area's current `ResourceCard.owner()` — refused with the same `Rejection
.IllegalEventCardResolution` the method's other validation failures already use if that owner holds
Riches Of Aiur and isn't the player playing the depleting card himself (self-depletion, never
reachable via a printed card today, is deliberately left unblocked rather than special-cased).

New tests (`LeadershipDeciderResourceTokensAndUndepleteTest`, new file): Storage Facilities' mandatory
game-start resolution (valid, empty, wrong total), the recurring roster's worker-gated membership,
`ChooseRegroupingResourceTokens`'s cap/no-pending refusals and its accepted grant; Riches Of Aiur's
eligibility-gated roster membership, `UndepleteResourceCards`'s accepted undeplete and accepted
decline (both proven via the Regrouping cascade auto-advancing all the way to the next Planning
Phase once the single-player roster drains — a stronger proof than reading the roster back, since a
still-open roster would have stalled the cascade at the `RegroupingFrame` instead), the wrong-owner
refusal, and the opponent-depletion-immunity refusal via `EventCardDecider.decidePlayEventCard`
directly.

### BW3.11 — Covert Operations + Conclave Fleet (D11's off-board units, D12's first real consumer)

The two designs Decision D11 (`UnitLocation.HeldOnLeadershipCard`, BW3.1) was built for, and
Decision D12's (order-reveal reaction window, BW3.6) own first real consumer. Both share a common
new query, `engine.query.UnitLocationQuery.unitsHeldOnCard(state, owner, card)` (D11's third reader,
alongside `isOnPlanet`/`isInArea`), and a common new event pair — `Event.UnitsMintedOnLeadershipCard`
(mints fresh units directly onto a card) and `Event.UnitsMovedFromLeadershipCard` (rewrites held
units onto `InArea(planet, areaIndex)`) — plus one new command shape shared by both cards' own build-
redirect clause.

**Covert Operations** (`LeadershipCardEffect.HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard`)
has three printed clauses. "Place 3 Ghosts on this card" is mandatory, no player choice, so
`LeadershipDecider.resolveEffect` mints them immediately (`resolveCovertOperationsInitialGrant`,
minting fresh `UnitId`s the same "decide mints, apply installs" way every other unit-granting site
already does) via `Event.UnitsMintedOnLeadershipCard`, folded by a new `LeadershipApplier
.applyUnitsMintedOnLeadershipCard`. "When you resolve a Mobilize order, you may move any Ghost(s)
from this card to the active planet" is a new `Command.MoveUnitsFromLeadershipCard(player, order,
units, areaIndex)`, legal only while a `Frame.MobilizeFrame` for the card owner's own `order` is
open — deliberately self-contained rather than reusing `MobilizeDecider`'s own private frame-check/
destination helpers (both `private`, and duplicating the ~10-line turn-check was cheaper than
widening a `private sealed` interface's visibility). Emits `Event.UnitsMovedFromLeadershipCard`,
whose fold also joins `Frame.MobilizeFrame.movedThisOrder` — the same same-order double-move
loophole an earlier gap-fix closed for `MoveUnit`/`TransportUnit`/`UseRecall` stays closed here too.
"When you build a Ghost, you may place it on this card instead" is the build-redirect clause,
below.

**Conclave Fleet** (`LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal`) has
two printed clauses and starts with nothing on the card at all — unlike Covert Operations, its own
"build a unit, place it on this card" grant (below) is the *only* way it ever holds anything, so
skipping that clause was never an option. "When any player's Mobilize order is revealed, you may
move any units from this card to a friendly area containing one of your bases" is D12's real first
consumer: a new `Command.UseConclaveFleetReaction(player, units, planet, areaIndex)`, the "use"
counterpart `Command.DeclineOrderRevealReaction` (BW3.6) already anticipated — legal only while
`player` is still on the open `Frame.ExecutionFrame.pendingOrderRevealReactions` roster, and only
into an area holding one of his own bases (a new `hasOwnBaseInArea` scan, since "friendly area
containing a base" is a stricter, area-level fact than the existing planet-level `OrderPlacementQuery
.hasFriendlyBase`). Reuses `Event.UnitsMovedFromLeadershipCard` verbatim — its fold's *other*
conditional branch (drain `pendingOrderRevealReactions` when an `Frame.ExecutionFrame` is open, vs.
join `movedThisOrder` when a `Frame.MobilizeFrame` is open) is what makes one event shape safe for
both cards' otherwise-unrelated legality windows, since a real game only ever has one of the two
frames open when either command is actually submitted.

**The shared build-redirect** ("whenever you build a unit, you may place it on this card rather
than on a planet") is a new `Command.BuildUnitOntoLeadershipCard(player, order, unit, card, payment,
useSpecialDiscount)` — `Command.BuildUnit` with `areaIndex` replaced by `card` — and a matching
`Event.UnitBuiltOntoLeadershipCard` mirroring `Event.UnitBuilt`'s own shape (unit id, payments,
`unitsBuiltThisOrder`, discount/token facts) minus the planet/area fields a card-held unit has none
of. `LeadershipDecider.decideBuildUnitOntoLeadershipCard` reuses `BuildDecider`'s own shared
preconditions directly — `buildFramePrecondition`/`discountPrecondition`/`classifyPayment`/
`nextUnitIndex` all widened from `private` to package-private for this one cross-file reuse — for
every check `Command.BuildUnit`'s own ordinary (non-tech-required) path already makes: unlock,
build limit, friendly base, component limit, payment. **Deliberately narrower than `BuildUnit`
itself: no tech-required-unit destroy-cost path at all** — "when you build a unit" reads most
naturally as ordinary Build-order construction, and no printed card describes redirecting a tech-
required unit's own destroy-cost construction onto a card, so that combination was cut rather than
half-supported. A new `acceptsBuildRedirect` check gates `command.card()` itself: must be one of
`player`'s own chosen cards, present in his play area, and its own effect must cover `command.unit()`
— Conclave Fleet accepts any type, Covert Operations only its own printed `unitType` (Ghost) —
refused otherwise with a new `Rejection.IllegalLeadershipCardBuildDestination`.

`LeadershipCardOfferingQuery.isResolvable` and `LeadershipDecider.resolveEffect`'s switch both
close out at 9/9 real cases — every Stage I card with a printed `LeadershipCardEffect` object is now
resolvable, so the old `refusedWhenCardEffectNotYetAuthored` test (which needed a card with a real,
still-unresolvable effect to exist) lost its only remaining target and was deleted outright rather
than repointed at a Stage II/III card — every such card currently has *no* effect object at all
(BW10/BW11 haven't transcribed one yet), making it a structural duplicate of the neighboring
`refusedWhenCardIsDeferredToALaterMilestone` test instead of a distinct scenario.

New tests (`LeadershipDeciderOffBoardUnitsTest`, new file): Covert Operations' mandatory initial
mint (3 Ghosts, held on the card), the Mobilize-time move (accepted, folding `movedThisOrder`; and
refused for units not actually held there); Conclave Fleet's D12 reaction (accepted, draining the
roster; refused for an area with no own base; refused with nothing pending); the build-redirect's
own destination gate (Conclave Fleet accepts an arbitrary unit type; Covert Operations refuses the
wrong one, `Rejection.IllegalLeadershipCardBuildDestination`).
