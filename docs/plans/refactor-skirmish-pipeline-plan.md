# Refactor: Step 7 skirmish resolution as an explicit stage machine

Standalone refactor between BW10.9 and BW11, in two parts: a structural pass, and a state pass whose
design was **revised against evidence the first pass produced**. Both landed — see "As implemented"
for the shape that actually shipped, which collapsed the revised design further still. Not a
milestone — no `CLAUDE.md` status bullet; find it via `git log --grep="Step 7"`.

## Why

`BTL-BG-140`'s Step 7 was a chain of methods each calling the next by name:

```
decideResolveSkirmish
  └─ resolveCancels                                   ⏸ CancelReplacementAwaited
  └─ resolvePreValueForcedDestroyThenContinue(side)   ⏸ ForcedDestroyChoiceAwaited
      └─ continueSkirmishResolution
          ├─ revealEvent
          ├─ resolveDestruction                       ⏸ SkirmishTargetChoiceAwaited
          └─ continueOrFinalize          ← cloak gate ⏸ CloakWithdrawalAwaited
              └─ resolveEndOfDestroyUnitsThenFinalize(side)
                                          ⏸ 3 more pauses
                  └─ finalizeSkirmish            ← 1-line pass-through
                      └─ checkRechargeOpportunities(side) ⏸ RechargeChoiceAwaited
                          └─ finishSkirmish → SkirmishResolved
```

Nine pause points, eight command handlers splicing into six different depths, and no single place
showing the rule's own ordering. `finalizeSkirmish` had decayed into a one-line pass-through while
`finishSkirmish` did the real work — the two carrying byte-identical Javadoc, the doc having drifted
because the seam was confusing.

Root cause: **Step 7's internal position was the only sub-phase position in the engine that isn't
modelled.** `BattleStep` and `RegroupingStep` are stored and event-advanced; Step 7's was
reconstructed each call from whichever `PendingBattleDecision.SkirmishResolution` facets happened to
be set.

## Part 1 — the driver (landed)

`engine.reduce.decider.SkirmishPipeline`: a `Stage` enum in rulebook order, and `resolveFrom`, a loop
that runs each stage and stops at the first that parks. **No stage handler names its successor** —
handlers answer only `CONTINUE` or `PAUSED`.

```
CANCELS → AWAIT_CANCEL_REPLACEMENTS → PRE_VALUE_FORCED_DESTROY → REVEAL
        → COMPARE_AND_DESTROY → AWAIT_TARGET_CHOICES → AWAIT_CLOAK_WITHDRAWALS
        → END_OF_DESTROY_UNITS → RECHARGE → DISCARD_AND_SPLASH
```

The three `AWAIT_*` stages are pure barrier gates for obligations both sides can owe at once.
`Cursor.after` is the single home of the `BTL-BG-220` attacker-then-defender handoff that had been
copy-pasted at four resume sites. `Ctx` replaces the seven-to-nine positional parameters every spine
method threaded, and gives the locally-advanced skirmish view one documented home.

`SkirmishResolutionDecider` keeps the command validators and the rule evaluation both the stages and
the validators share. `BattleDeciderDriverPurityTest.skirmishPipelineDriverStaysKeywordBlind` holds
`resolveFrom` to the same keyword-blindness bar as the `BattleStep` driver.

Behaviour-preserving; golden replays passed untouched.

**Rejected:** a source-scanning test asserting every `Stage` reaches the driver's switch. That switch
is an expression over an enum with no default, so javac already proves it — the test passed under a
perturbation and was deleted rather than kept as decoration.

## Part 1b — the cloak barrier gap-fix (landed)

`GVF-BG-040`/`KEY-BG-020`. `COMPARE_AND_DESTROY` can divert one side's destruction into a cloak
withdrawal while leaving the other owing a target choice; the settling commands may arrive in either
order, and only one order was safe. The old `continueOrFinalize` consulted `awaitingCloakWithdrawal`
and nothing else, so a cloak decision arriving first walked through into `Event.SkirmishResolved`,
whose fold blanket-clears `pending` — discarding the still-owed target choice and sparing a
supporting unit that should have died.

Fixed by a resume point, not a new check: `resumeAfterCloakWithdrawal` re-enters at
`AWAIT_TARGET_CHOICES`, the first barrier. Re-entering at an earlier barrier is always safe because a
barrier does no work of its own. Proven reachable through real commands (attacker's cloaked Lurker
cannot reach the flying Wraith but reaches the Marine supporting it; the Wraith reaches the Lurker).

## Part 2 — REVISED: what the state pass should actually be

The approved plan called for a `Stage` cursor stored in `SkirmishResolution`, advanced by a new
`Event.SkirmishStageAdvanced`. **Building Part 1 produced evidence that this is the wrong shape, and
it was not implemented.**

### Why the stage cursor does not pay for itself

The pipeline can only be parked *on an obligation*, and every obligation is already a facet. So the
stage is derivable from which facet is set — a stored copy could never disagree with the facets
except by bug:

| Parked at | Facet already saying so |
|---|---|
| `AWAIT_CANCEL_REPLACEMENTS` | `awaitingCancelReplacement` |
| `AWAIT_TARGET_CHOICES` | `awaitingTargetChoice` |
| `AWAIT_CLOAK_WITHDRAWALS` | `awaitingCloakWithdrawal` |
| `RECHARGE` | `awaitingRechargeChoice` |
| `END_OF_DESTROY_UNITS` | one of three facets (see below) |
| `PRE_VALUE_FORCED_DESTROY` | `awaitingForcedDestroyChoice` — **ambiguous, see D4** |

Crucially it would **not** fix the defect it was meant to. Defect D2 (stale facets) arises when the
attacker's Spawn Broodling pause is followed, in the same call, by the defender's Collateral Damage
pause — *both facets live, both at stage `END_OF_DESTROY_UNITS`*. A stage field cannot disambiguate
facets that share a stage. Cost would have been a `GameState` shape change, a new event on every
pause, serialization, api-reference and wire-manifest churn, and weakened golden replays — for no
behavioural gain.

### What the real state change is

Model the pause itself, not the position. The three end-of-destroy facets are **mutually exclusive at
any instant** (exactly one ability pauses at a time), so collapsing them into one variant-carrying
facet makes staleness unrepresentable rather than merely cleared:

```java
record SkirmishResolution(
        int skirmishIndex,
        PSet<BattleSide> awaitingCancelReplacement,
        PSet<BattleSide> awaitingTargetChoice,
        PMap<BattleSide, UnitId> awaitingCloakWithdrawal,
        Optional<PreValueForcedDestroy> awaitingPreValueForcedDestroy,   // D4: own facet, own stage
        Optional<EndOfDestroyPause> awaitingEndOfDestroyPause,           // D2: one facet, not three
        Optional<BattleSide> awaitingRechargeChoice
)

/** Which end-of-Destroy-Units ability parked the skirmish, whose it is, and where to resume. */
record EndOfDestroyPause(Kind kind, BattleSide side, int abilityIndex) {   // D3: index, not side-only
    enum Kind { SPAWN_BROODLING, COLLATERAL_DAMAGE, FORCED_DESTROY }
}
```

This fixes three defects at once and needs no new event — the existing `*Awaited` events carry the
extra components.

### The defects it addresses

- **D2 — stale facets.** `awaitingEndOfDestroyChoice`, `awaitingCollateralDamageChoice`,
  `awaitingForcedDestroyChoice`, `awaitingRechargeChoice` are only ever written `Optional.of(...)`;
  no applier branch clears them. `LegalCommandGenerator` gates purely on facet presence
  (`:1749`, `:1792`, `:1827`), so a stale facet can offer an already-answered command. One
  variant-carrying facet makes the three-way case unrepresentable; `awaitingRechargeChoice` still
  needs an explicit clear.
- **D3 — skipped abilities.** `resolveEndOfDestroyUnitsAbilities` resumes at *side* granularity, so a
  side with two pausing end-of-destroy abilities only ever resolves the first (attacker pauses →
  resume runs the defender; defender pauses → straight to `RECHARGE`). `abilityIndex` resumes after
  the ability that paused. Needs a fixture with two pausing abilities on one side to confirm
  reachability with printed cards.
- **D4 — forced-destroy timing ambiguity (found during Part 2 design).**
  `awaitingForcedDestroyChoice` is written at *both* `PRE_VALUE_FORCED_DESTROY` and
  `END_OF_DESTROY_UNITS`. `decideChooseForcedDestroyTarget` disambiguates by re-deriving the ability
  and reading its `timing()` — taking the *first* `ForcesOpponentToDestroyMatchingUnit` in the active
  list regardless of timing, so a side holding one of each would resume at the wrong stage. Splitting
  the facet by stage removes the re-derivation entirely.
- **D5 — redaction under-reveal.** `PlayerView.withoutHiddenBattleCards:230-237` infers "this
  skirmish's cards are public" from `awaitingTargetChoice` being non-empty, because
  `Event.SkirmishCardsRevealed` folds to nothing. A skirmish that reveals and then parks on a *cloak
  withdrawal* keeps its cards hidden, contradicting `BTL-BG-150`. Fix: a `cardsRevealed` flag set by
  folding `SkirmishCardsRevealed`/`CombatCardsFlipped`. Independent of the above; own commit.

### Explicitly out of scope

- **Fold-as-you-go** (folding each event into a local scratch state as emitted, as
  `RegroupingDecider:68-131` does). Would delete `destroyedUnitsSoFar`, `splashCreditedThisCall` and
  the `destroyed` overlay, but changes what `activeAbilitiesFor` and the candidate pools see mid-call,
  bearing directly on `BTL-BG-190` ("once the operative values and abilities are determined they
  remain in effect ... even if the matching units are later eliminated"). Needs a rule-by-rule
  argument, not a refactor.
- An explicit `SkirmishResolutionOpened` per skirmish, which would let
  `BattleQuery.isSkirmishResolved:341-347` drop its derived "both standard slots empty" proxy — costs
  an event on every skirmish and changes every golden replay.
- Moving the leaf rule queries out of `SkirmishResolutionDecider` into `engine.query`.

## As implemented

- `f1b4bc2` — Part 1. `SkirmishPipeline` extracted; `SkirmishResolutionDecider` 1736 → 955 lines;
  behaviour-preserving, golden replays untouched; 1772 tests green.
- `bf6cf41` — Part 1b. Cloak barrier gap-fix, two failing-first tests; 1774 tests green.
- `9ac2d2d` — this document.
- Part 2 — landed. Shape, defects closed and reachability findings below; 1783 tests green.

Rule coverage unchanged throughout at 303/351 implemented, 303 tested.

### Part 2 — the shape that landed

The revised design above proposed *two* new facets (`awaitingPreValueForcedDestroy` +
`awaitingEndOfDestroyPause`). Implementation collapsed that further: all four ability pauses are
mutually exclusive in time, so they share **one** slot.

```java
// PendingBattleDecision.SkirmishResolution — 8 components → 6
record SkirmishResolution(
        int skirmishIndex,
        PSet<BattleSide> awaitingCancelReplacement,
        PSet<BattleSide> awaitingTargetChoice,
        PMap<BattleSide, UnitId> awaitingCloakWithdrawal,
        Optional<AbilityPause> awaitingAbilityChoice,   // replaces THREE facets
        Optional<BattleSide> awaitingRechargeChoice
)

record AbilityPause(Kind kind, BattleSide side, int abilityIndex) {
    enum Kind { PRE_VALUE_FORCED_DESTROY, SPAWN_BROODLING, COLLATERAL_DAMAGE, FORCED_DESTROY }
}
```

`withAwaitingAbilityChoice`/`withAwaitingRechargeChoice` each clear the other — the pipeline is
parked on exactly one thing at a time. `Cursor` gained a third component and a
`Cursor.afterAbility(stage, side, index)` → `(stage, side, index + 1)`; the two ability-iterating
stages start their loop at that index and reset to 0 when they hand to the other side.
`Cursor.after` keeps its meaning for whole-side handoffs and for `RECHARGE`.

No new state-carrying event: the existing `*Awaited` events each gained a trailing `abilityIndex`,
and `ForcedDestroyChoiceAwaited`'s `ON_CARDS_REVEALED` half split into a new
`Event.PreValueForcedDestroyChoiceAwaited`. `SkirmishResolutionDecider
.forcesOpponentToDestroyMatchingUnitAbility` and its `timing()` re-derivation are gone — `kind` says
which stage to resume into — and `spawnBroodlingAbility` likewise, replaced by indexing the
recomputed list.

### Defects closed

- **D2 — stale facets.** Closed twice over: one slot makes a lingering ability pause
  unrepresentable, and `BattleApplier.applyRechargeChoiceResolved` (a deliberate no-op before)
  now clears `awaitingRechargeChoice`. `LegalCommandGenerator` gates on the pause's `kind`, not on
  bare facet presence — the offering end of the same defect.
- **D3 — skipped abilities. Reachable with printed cards; a live bug, now fixed.** A Zerg side with
  a Guardian front line and a supporting Queen can hold Improved Flyer attack (standard, Brood War
  — Collateral Damage gated on exactly that front line) *and* Spawn Broodling (reinforcement, base
  game — eligible via the Queen). Settling the first used to hand straight to the other side, so
  the second never ran and a supporting Marine survived a Spawn Broodling that should have killed
  it. `BattleDeciderTest#bothOfOneSidesPausingEndOfDestroyAbilitiesResolve` (plus its
  `aSideCanOweTwoPausingEndOfDestroyUnitsAbilitiesAtOnce` anchor) was written against `9ac2d2d`
  first and observed failing there.
- **D4 — forced-destroy timing ambiguity. NOT reachable with printed cards; hardening, not a live
  bug fixed.** No printed design carries an end-of-Destroy-Units forced destroy at all — Feedback is
  `ON_CARDS_REVEALED`, and Charon Boosters / Leg Enhancements / Zeratul are all `START_OF_BATTLE` —
  and Feedback, the only skirmish-pausing copy, is a Reinforcement, which
  `SkirmishResolutionDecider.activeAbilitiesFor` always orders ahead of the play-area and hero
  grants. So the old "first ability of this type" scan always happened to find the one that paused.
  `BattleDeciderTest#forcedDestroyResumesAtTheTimingThatActuallyPaused` uses synthetic cards
  (`FORCES_DESTROY_ON_REVEAL_STANDARD` + `FORCES_DESTROY_REINFORCEMENT`) to put the two timings in
  the order that exposes the re-derivation; it too was watched failing against `9ac2d2d`, where the
  command is refused outright because it is validated against the wrong ability's candidate pool.

### Redaction decision

`abilityIndex` is **dropped** in the redacted wire form rather than passed through. It hides
nothing — it is a position in a `HookRegistry`-filtered ability list, revealing no card, unit or
choice — but it also means nothing off-engine: the client never receives that list, and the event's
own type already says which keyword paused. It exists only as the pipeline's resume position, so
putting it on the wire would oblige every client to carry a field it can only ignore.
`Event.PreValueForcedDestroyChoiceAwaited` *does* get its own `RedactedEvent` variant, because a
client animating a skirmish has to tell a pre-reveal pause from a post-destruction one.

## Still open

Nothing — D5 (below) was the last item and is now closed.

### D5 — closed

**Reachable with printed cards; a live bug, now fixed.** `PlayerView.withoutHiddenBattleCards`
inferred "cards are public" from `awaitingTargetChoice` being non-empty, so a skirmish that reveals
and then parks on a *cloak withdrawal* — or an ability pause, or Recharge, all of which coexist with
an empty `awaitingTargetChoice` just as easily — kept its cards hidden, against `BTL-BG-150`'s "both
players simultaneously flip... face-up" making publicity permanent from the reveal instant onward,
independent of whichever barrier the skirmish parks on afterward.

Fixed exactly as planned: `Skirmish` gained a `cardsRevealed` boolean (a 7th component; a
compatibility 6-arg constructor defaults it `false` so every pre-reveal call site — Step 5
arrangement, Cancel-replacement local views, redaction rebuilds of still-hidden skirmishes — needed
no change). `BattleApplier.applySkirmishCardsRevealed`/`applyCombatCardsFlipped` stopped being
no-op folds and now set it. `withoutHiddenBattleCards` reads it per-skirmish directly, dropping the
`resolvingSkirmish()`/`awaitingTargetChoice` derivation entirely.

One adjacent regression the fix itself had to avoid: `applySplashTriggerCredited` rebuilds its
skirmish from scratch *after* reveal (mid-Destroy-Units-step) using the full constructor, so it now
carries `cardsRevealed` forward explicitly — left to the compatibility constructor's default, it
would have silently re-hidden an already-public skirmish's cards the moment a splash trigger landed.
`applySkirmishResolved`'s own post-resolution `cleared` skirmish was left defaulting to `false`
deliberately: cards are already emptied by that point, so the flag's value there is inert, the same
"stale, not read again" treatment `splashTriggeredBy` already gets in that fold.

Tests: `BattleApplierTest` covers both folds setting the flag and the `applySplashTriggerCredited`
preservation case; `PlayerViewTest#aRevealedSkirmishStaysVisibleToBothPlayersEvenWhenItParksOnACloakWithdrawalInstead`
reproduces the exact scenario above end-to-end; `GameStateSerializationTest` round-trips the flag set
`true` (not just its default). 1784 tests green; rule coverage unchanged at 303/351 implemented, 303
tested.
