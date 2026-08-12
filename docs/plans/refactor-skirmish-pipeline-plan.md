# Refactor: Step 7 skirmish resolution as an explicit stage machine

Standalone refactor between BW10.9 and BW11, in two parts: an already-landed structural pass, and a
still-open state pass whose design was **revised against evidence the first pass produced**. Not a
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
- Part 2 — **started, then paused mid-change. See the handoff below.**

Rule coverage unchanged through `9ac2d2d` at 303/351 implemented, 303 tested.

---

# HANDOFF — Part 2 is paused mid-change

**Last good commit: `9ac2d2d`.** Everything through it is committed, green, and self-consistent.

> ⚠️ **The working tree on top of `9ac2d2d` does not compile.** Two files are modified and
> uncommitted; the ~19 call sites that consume them have not been updated yet. Either finish the
> list below, or `git checkout -- src/main/java/engine/state/PendingBattleDecision.java
> src/main/java/engine/event/Event.java` to get back to green and restart. **Do not commit the tree
> as it stands.**

## Design settled during the paused work

The revised Part 2 above proposed *two* new facets (`awaitingPreValueForcedDestroy` +
`awaitingEndOfDestroyPause`). Implementation collapsed that further, and **that is the shape now
half-built**: all four ability pauses are mutually exclusive in time, so they share **one** slot.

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

`kind` fixes **D4** (the two forced-destroy timings stop sharing a facet, so the decider no longer
re-derives timing by grabbing the first matching ability). One slot fixes **D2** (staleness
unrepresentable). `abilityIndex` fixes **D3** (resume at the ability *after* the one that paused).
`withAwaitingAbilityChoice`/`withAwaitingRechargeChoice` each clear the other — the pipeline is
parked on exactly one thing at a time.

## Done (uncommitted, in the working tree)

1. **`engine/state/PendingBattleDecision.java`** — `SkirmishResolution` reshaped as above; new
   nested `AbilityPause` record + `Kind` enum; `beginning`/`hasOutstanding`/`withX`/`SerialProxy`
   all updated; Javadoc rewritten to explain the one-slot rationale.
2. **`engine/event/Event.java`** — `EndOfDestroyUnitsCasualtyAwaited`, `CollateralDamageChoiceAwaited`
   and `ForcedDestroyChoiceAwaited` each gained a trailing `int abilityIndex`; new
   `PreValueForcedDestroyChoiceAwaited(order, skirmishIndex, abilityOwner, abilityIndex)` split out
   of `ForcedDestroyChoiceAwaited`, which is now end-of-Destroy-Units only.

## Remaining — main sources (the 19 current compile errors)

3. **`engine/reduce/applier/BattleApplier.java`** (`:477`, `:485`, `:493`) — the three `apply*Awaited`
   folds build `new AbilityPause(Kind.X, event.side(), event.abilityIndex())` and call
   `withAwaitingAbilityChoice`. `Kind` is a literal per branch, exactly as mechanical as today's
   `withAwaitingCollateralDamageChoice(Optional.of(event.side()))` — no rule evaluation enters
   `apply`. Add a fourth fold for `PreValueForcedDestroyChoiceAwaited`. Make
   `applyRechargeChoiceResolved` (`:366`, currently a deliberate no-op) actually clear
   `awaitingRechargeChoice` — that is D2's recharge half.
4. **`engine/reduce/applier/Applier.java`** (`:138`–`:145`) — dispatch the new event.
5. **`engine/reduce/decider/SkirmishPipeline.java`** (`:447`, `:774`, `:796`, `:811`) — emit the
   ability index. `resolveEndOfDestroyUnitsAbilitiesFor` and `resolvePreValueForcedDestroyFor` must
   iterate with an index and emit it. `Cursor` needs a third component (`int abilityIndex`, default
   0) and a `Cursor.afterAbility(stage, side, index)` → `(stage, side, index + 1)`; the per-side
   stages start their loop at that index and reset to 0 for the other side. `Cursor.after` keeps its
   current meaning for `RECHARGE`.
6. **`engine/reduce/decider/SkirmishResolutionDecider.java`** (`:697`, `:700`, `:809`, `:812`,
   `:913`, `:916`) — the three `decideChoose*` validators read `awaitingAbilityChoice`, check
   `kind` matches the command, and resume via `Cursor.afterAbility`. **Delete
   `forcesOpponentToDestroyMatchingUnitAbility` (`:955`) and its `timing()` re-derivation entirely**
   — that is the D4 fix; `kind` now says which stage to resume into. `spawnBroodlingAbility` can
   likewise be replaced by indexing `endOfDestroyUnitsAbilities` at `abilityIndex`.
7. **`engine/LegalCommandGenerator.java`** (`:1749`, `:1753`, `:1792`, `:1796`, `:1827`, `:1831`) —
   gate on `awaitingAbilityChoice` **plus its `kind`**, not on bare facet presence. This is the
   line that actually closes D2 at the offering end.

## Remaining — tests

8. **`GameStateSerializationTest`** (`:1003`–`:1162`) — the per-facet round-trips reference the
   removed facets. Replace with `awaitingAbilityChoice` coverage across all four `Kind`s and a
   non-zero `abilityIndex`, keeping the all-facets-together case.
9. **`BattleApplierTest`** — fold tests for the three changed events plus the new one; add one
   asserting a second `*Awaited` **replaces** the first (the D2 property), and one asserting
   `RechargeChoiceResolved` now clears its facet.
10. **`BattleDeciderTest`** — mechanical updates to the ~22 constructor call sites for the three
    changed events. `cloakWithdrawalResolvedFirstDoesNotFinalizeAnOutstandingTargetChoice` and its
    anchor must stay green untouched.
11. **New — D3 reachability fixture.** A side holding **two** pausing end-of-Destroy-Units abilities
    (e.g. Spawn Broodling + Collateral Damage on one side). Assert both resolve. **Write it against
    `9ac2d2d` first and watch it fail** — D3 is structurally certain but has not yet been shown
    reachable with printed cards. If no printed combination reaches it, say so in the commit message
    and keep the fix as hardening rather than claiming a live bug fixed.
12. **New — D4 reachability fixture.** A side holding a `ON_CARDS_REVEALED` forced destroy *and* an
    end-of-Destroy-Units one, proving the old code resumed at the wrong stage. Same "fail first"
    discipline; same honesty caveat if unreachable with printed cards.

## Remaining — docs

13. **`docs/api-reference.md`** — the `Event` tables for the three changed events + the new one, and
    the `GameState`/`PendingBattleDecision` section. Same commit as the change, per `CLAUDE.md`.
14. **`docs/data/wire-manifest.json`** — `:131`, `:145`, `:163` gain `abilityIndex`; add
    `PreValueForcedDestroyChoiceAwaited`. `WireManifestTest` fails until this matches.
15. **`engine/view/RedactedEvent.java`** (`:1104`, `:1108`) **+ `EventRedactor.java`** (`:362`,
    `:364`) — mirror the new components and add the new event. Check whether `abilityIndex` should
    be redacted: it is a position in a list the client cannot see, so it leaks nothing, but state
    that reasoning explicitly rather than passing it through by default.

## Still open after this, untouched

- **D5 — redaction under-reveal.** `PlayerView.withoutHiddenBattleCards:230-237` infers
  "cards are public" from `awaitingTargetChoice` being non-empty, so a skirmish that reveals and then
  parks on a *cloak withdrawal* keeps its cards hidden, against `BTL-BG-150`. Fix is a `cardsRevealed`
  flag set by folding `SkirmishCardsRevealed`/`CombatCardsFlipped` (both currently no-op folds).
  Fully independent of the above — can be done first if a smaller change is wanted.

## Verification

`./gradlew verify` after each commit. Rule coverage must stay at 303/351 implemented / 303 tested
(`./gradlew ruleCoverage`, diff `build/reports/rule-coverage/coverage.md`). Unlike Parts 1 and 1b,
golden replays are **not** an exact gate here — the event stream changes shape — so the per-rule
`BattleDeciderTest` cases and the `legalCommands` accept/offer property tests carry the weight.
