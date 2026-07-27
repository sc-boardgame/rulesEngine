# Gap-fix plan: a reconnecting client can lose a face-up card's identity

Found while implementing the previous gap-fix ("Parasite's face-up clause vs. your Queen, and
`faceUp` made wire-visible", `CLAUDE.md`'s own "Current status" bullet, commit `21ad604`): that fix
made `faceUp` a real, persisted `Skirmish.CardPlacement` field and carried it through both the live
`EventRedactor` stream and `PlayerView`'s bootstrap/reconnect snapshot. But carrying the *flag*
through was only half the job — `PlayerView`'s own card-*identity* redaction never reads `faceUp`
at all, so the two channels can disagree about whether a viewer gets to see the actual `CardId`,
even though they now agree about the `faceUp` boolean itself. Not owned by any currently-planned
milestone; base-game (`-BG-`) scope, belongs before M12. Written to be picked up as its own small
pass whenever convenient — the exact milestone number isn't load-bearing.

## The gap

`docs/api-reference.md §6` already documents this as a known exception (added alongside the
previous fix): "`viewFor` and `EventRedactor` use the same redaction rules... with one known,
pre-existing exception."

`PlayerView.withoutHiddenBattleCards` (`src/main/java/engine/view/PlayerView.java:267-308`) decides
visibility for the side a viewer doesn't control purely by side ownership:

```java
Skirmish.CardPlacement attackerCards = viewer.equals(battleFrame.attacker())
        ? hideOwnDeckDrawnStandard(skirmish.attackerCards()) : blanked(skirmish.attackerCards());
```

`blanked` (`PlayerView.java:311-314`) unconditionally empties both card slots for that non-owning
viewer:

```java
private static Skirmish.CardPlacement blanked(Skirmish.CardPlacement placement) {
    return new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), placement.standardFromDeck(), placement.faceUp());
}
```

Compare `EventRedactor`'s equivalent live-stream case (`EventRedactor.java:322-327`), which extends
visibility to a non-owner once `faceUp` is true:

```java
case Event.StandardCardPlaced placed -> new RedactedEvent.StandardCardPlaced(
        placed.player(), placed.side(), placed.skirmishIndex(),
        placed.player().equals(viewer) || placed.faceUp() ? Optional.of(placed.card()) : Optional.empty(),
        placed.faceUp());
```

So today: a player who legitimately saw an opponent's card revealed via the live event stream
(Advanced Reconnaissance or Parasite forced it face-up) would, on reconnect, get a bootstrap
snapshot that has silently un-reveals it — `blanked` never checks `placement.faceUp()` before
wiping the identity.

A second, narrower instance of the same class of bug: `hideOwnDeckDrawnStandard`
(`PlayerView.java:323-328`) unconditionally hides a deck-drawn standard card from its own drawer:

```java
private static Skirmish.CardPlacement hideOwnDeckDrawnStandard(Skirmish.CardPlacement placement) {
    if (!placement.standardFromDeck()) {
        return placement;
    }
    return new Skirmish.CardPlacement(Optional.empty(), placement.reinforcement(), true, placement.faceUp());
}
```

But `EventRedactor`'s own `CombatCardPlacedFromDeck` case (`EventRedactor.java:331-334`) has **no**
owner-equality check at all — it is gated purely on `faceUp`, for every viewer including the
drawer:

```java
case Event.CombatCardPlacedFromDeck placed -> new RedactedEvent.CombatCardPlacedFromDeck(
        placed.player(), placed.side(), placed.skirmishIndex(),
        placed.faceUp() ? Optional.of(placed.standardCard()) : Optional.empty(),
        placed.combatCardDrawPile().size(), placed.discardPile());
```

So a forced-face-up deck-drawn standard (`BTL-BG-080`'s blind draw, overridden by a forcing
condition) is revealed to its own drawer via the live stream, but `hideOwnDeckDrawnStandard` would
still hide it from that same drawer on reconnect.

Both are the same root cause: `faceUp` became real, persisted state in the previous fix, but only
these two `PlayerView` helpers' own *identity*-redaction decisions were left un-updated (they
already carry `faceUp` through untouched as inert metadata — that part is done — but never branch
on it).

## Fix

Single file, `src/main/java/engine/view/PlayerView.java`. Both helpers gain a `faceUp` escape
hatch, mirroring `EventRedactor`'s own gates exactly:

```java
/** {@code skirmish.cardsOf(side)} with its card identities blanked — unless {@code faceUp}, which
 * already made them public knowledge via the live event stream (see {@code EventRedactor}'s own
 * matching gate); {@code standardFromDeck} is kept regardless. */
private static Skirmish.CardPlacement blanked(Skirmish.CardPlacement placement) {
    if (placement.faceUp()) {
        return placement;
    }
    return new Skirmish.CardPlacement(Optional.empty(), Optional.empty(), placement.standardFromDeck(), false);
}

/** Own-side view of a placement: full visibility, except a deck-drawn standard stays hidden from
 * its own drawer too (BTL-BG-080 is a blind draw) — unless {@code faceUp} overrode that blind draw
 * for everyone, drawer included (mirrors EventRedactor's own CombatCardPlacedFromDeck gate, which
 * carries no owner exception at all). */
private static Skirmish.CardPlacement hideOwnDeckDrawnStandard(Skirmish.CardPlacement placement) {
    if (!placement.standardFromDeck() || placement.faceUp()) {
        return placement;
    }
    return new Skirmish.CardPlacement(Optional.empty(), placement.reinforcement(), true, placement.faceUp());
}
```

No other file changes: `Skirmish.CardPlacement` already carries `faceUp`; no new `Command`/`Event`/
`Rejection`/`RuleId`; no `CatalogExporter`/`WireManifest` impact (this only changes redaction
*logic*, not any wire shape's field list — `RedactedEvent`/`PlayerView`'s own record shapes are
unchanged).

### Docs

- `docs/api-reference.md §6` — remove the "one known, pre-existing exception" caveat added by the
  previous fix (both callers now agree); §7's redaction bullet needs no change (still accurate:
  "card identities blanked... unless already revealed" already covers this once the fix lands,
  reading "revealed" to include "forced face-up", which it will).
- `CLAUDE.md` "Current status" — fold the resolution into the existing gap-fix bullet (or add a
  one-clause follow-up) once this lands, per the standing "fold a standalone fix into the nearest
  bullet" convention.

## Tests

- **`PlayerViewTest`** — `aForcedFaceUpCardPlacementSurvivesBothPlayersOwnBootstrapView` (added by
  the previous fix) currently asserts the non-owner's `standard` reads `Optional.empty()`; that
  assertion **must flip** to `Optional.of(standardCard)` once this lands — it was written to match
  the gap, not the intended behavior, and its own Javadoc says so explicitly.
- Add a sibling to `aDeckDrawnStandardCardIsHiddenFromItsOwnDrawersOwnView` (line 192) —
  e.g. `aForcedFaceUpDeckDrawnStandardCardIsRevealedToItsOwnDrawersOwnView` — building a
  `Skirmish.CardPlacement` with `standardFromDeck=true, faceUp=true`, asserting the *drawer's own*
  bootstrap view now shows `Optional.of(standardCard)` (unlike the existing `faceUp=false` sibling
  test, which stays hidden).
- Re-run `aFreshlyBootstrappedViewAgreesWithTheRedactedEventHistory` unchanged — a good sanity net
  that the two channels stay in lockstep generally, though its own fixture data doesn't currently
  cover a forced-face-up scenario specifically (the two tests above are the real regression guard).

## Exit

`PlayerView` and `EventRedactor` agree on card-identity visibility for every `faceUp` combination,
closing `docs/api-reference.md §6`'s own documented exception for good — a reconnecting client
never loses a card identity it had already legitimately seen revealed, and never gains one it
hadn't.
