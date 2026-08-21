# Carry the victory explanation on `Event.GameEnded`

Standalone contract enrichment after BW9, landed in one pass. Not a milestone — no `CLAUDE.md`
status bullet; find it via `git log --grep="victory explanation"`.

## Why

All four of `WIN-BG-010`'s endings collapsed to the same two facts: `Event.GameEnded(VictoryKind
kind, PSet<PlayerId> winners)`, mirrored onto `Frame.GameOverFrame(kind, winners)` and re-encoded as
`Rejection.GameOver(rule)`. Everything about *why* the game ended was computed inside `WinQuery` and
then discarded — which players tripped the condition, which rung of `WIN-BG-030`'s chain decided it
and on what numbers, each player's own `WIN-BG-110` threshold, whether `WIN-BG-120`'s Aldaris
override fired.

Two of the five tiebreak metrics — `WinQuery.totalResources` (a catalog capacity sum) and
`RegroupingQuery.controlledAreaCount` (a galaxy-wide control scan) — are **not derivable by a client
from a `PlayerView`** without re-running engine logic. That put the event against
`docs/architecture.md §3.1`'s standing bar that `decide` emit events expressive enough for a client
to update its UI from the event alone. A faithful end-of-game screen was impossible to render from
the contract as it stood.

## Shape

A sealed `VictoryResolution` in `engine.state` replaces `kind` on both the event and the frame — one
variant per ending, each carrying only what its own rule produced:

```java
sealed interface VictoryResolution extends Serializable {
    VictoryKind kind();                       // projection, not a component
    record Normal(PMap<PlayerId,Integer> thresholds, PSet<PlayerId> crossers, Tiebreak tiebreak);
    record Special(PSet<PlayerId> qualifiers, Tiebreak tiebreak);
    record EndGame(int endDrawsNearCards, boolean aldarisOverride, Optional<Tiebreak> tiebreak);
    record Elimination(PlayerId survivor);
}
record Tiebreak(Optional<Tiebreaker> decidedBy, PMap<PlayerId,VictoryStandings> standings);
record VictoryStandings(int conquestPoints, int totalResources,
                        int areasControlled, int basesInPlay, int workers);
enum Tiebreaker { CONQUEST_POINTS, TOTAL_RESOURCES, AREAS_CONTROLLED, BASES_IN_PLAY, WORKERS }
```

Sealed rather than extra fields on a flat record, because the endings genuinely produce different
facts: Elimination has no tiebreak chain at all, End-game has no player-side trigger, and the
Aldaris override skips the chain outright. A flat shape would be a bag of fields vacuous for at
least one ending each. Same treatment `Ability`/`PendingBattleDecision`/`SpecialVictoryObjective`
already get.

Three decisions worth recording:

- **`VictoryKind` was kept**, as `VictoryResolution.kind()` — a pure projection, not a record
  component, so it never reaches `WireManifest` (which reads components only). It stays the cheap
  tag `Decider.victoryRuleId` switches on and the enum a non-Java client can read.
- **All five metrics are filled for every candidate**, even when the chain exits on the first rung.
  A partial trace would have re-opened the very gap this change exists to close, and the extra work
  is one pure pass. The chain reads the snapshot rather than re-querying state per rung, so the
  standings a client receives are exactly the numbers the chain judged on.
- **The resolution lives on the frame too**, not only the event. `RegroupingApplier.applyGameEnded`
  copies it across — still a mechanical install, no rule evaluated in `apply` — so a client
  reconnecting through `viewFor` after the final event reads why the game ended, not merely that it
  did.

`decidedBy` is empty in two situations, told apart by the winner count rather than a third enum
constant: one winner means the pool held a lone candidate; several means it stayed tied through all
five rungs and `WIN-BG-030`'s shared victory applies.

## As implemented

- **`WinQuery`**: `applyTiebreakChain` became `runTiebreakChain`, returning a private
  `TiebreakChain(winners, tiebreak)`; the three `resolve*Winners` methods became
  `resolveNormalVictory`/`resolveSpecialVictory`/`resolveEndGameVictory`, each returning the new
  `engine.query.VictoryOutcome(resolution, winners)`. `narrowToMax` and the five metric methods are
  unchanged and still the only place a metric is computed.
- **Deciders compute nothing new.** `checkNormalVictory` already looped over threshold-crossers (it
  now collects them instead of breaking on the first); `checkSpecialVictory` already built
  `qualifiers` as a local; `finishEventCardTurn` already had the common-play-area count in hand.
- **`java.util.Optional` is not `Serializable`**, so `Tiebreak` and `VictoryResolution.EndGame` each
  carry a `writeReplace`/`readResolve` proxy — the pattern `ResourceCard` established. This was
  caught by the round-trip test, which is exactly its job.
- **Redaction is untouched.** Every fact the resolution carries is already public, so
  `EventRedactor` maps `GameEnded` to its redacted form unchanged and no `PlayerView` frame
  redaction was needed.
- **Rule coverage is byte-identical before and after** — this adds expressiveness to rules already
  implemented and tested, not new rules.
- **Wire manifest**: `GameEnded`'s fields became `["resolution", "winners"]`. Downstream `ui-console`
  must catch up before its own `wireManifest.test.ts` passes.

Tests: `WinQueryTest` asserts `decidedBy` per rung plus both empty-`decidedBy` cases, the standings'
completeness, the Aldaris override carrying no chain, and crossers/thresholds riding through;
`RegroupingDeciderStepsFiveThroughSevenTest` pins crossers on the one fixture where "who ended it"
and "who won it" are different players, and qualifiers on the dual-qualifier fixture;
`RegroupingDeciderStepEightTest` pins the card count and the override; `ApplierTest` asserts the
frame gets the resolution copied across untouched; `GameStateSerializationTest` round-trips every
variant.

The decider tests deliberately do **not** spell the whole `GameEnded` out inside their list
equalities — a five-metric snapshot per candidate would bury what each test is about. A shared
`assertCascadeEndsWith` pins prefix, kind and winners; `WinQueryTest` owns the standings contract.

## Deliberately out of scope

- `Rejection.GameOver` gaining winners — the rule ID already encodes the kind, and a client wanting
  the reasoning reads the frame.
- Naming the achieved `SpecialVictoryObjective` on the event — fixed catalog data, resolvable from
  the winner's faction via `Catalog.specialVictoryObjectives`.
- Team Play / Galactic Conquest victory shapes (`VAR-BG-110`…`140`) — M12's job. `VictoryResolution`
  is the seam they extend; nothing here forecloses it.
