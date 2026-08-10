# Gap-fix plan: the guard token must not consume BTL-BG-030's shared start-of-battle slot

Not a numbered milestone — a modelling gap in the BW6 guard-token implementation (`BTL-BW-035`/
`DEF-BW-060`) and, incidentally, a confirmation that BW10.4's hero start-of-battle wiring
(`HERO-BW-030`) was already correct — reported by the user against the shipped code.

## The gap

`docs/rules.md` **`BTL-BG-030`**:

> Step 2: "start of battle" abilities are used first by the attacker, then by the defender; each
> player may use only **one** such ability per battle, even if he has several available.

`docs/rules.md` **`BTL-BW-035`**/**`DEF-BW-060`**:

> _(Brood War)_ Step 2: if the contested area contains a guard token placed there by a Defend
> order, the defender may discard it at the start of the battle to gain +2 health in each
> skirmish; this cannot be combined with other health-bonus abilities.

The user's report: discarding a guard token is supposed to be a decision the defender can make
*in addition to* their one normal `BTL-BG-030` start-of-battle ability (Observers, Consume, a
hero ability, ...) — not a substitute that eats the same slot. The shipped `Command.UseGuardToken`
did the opposite: it routed through the exact same shared-turn-slot machinery
(`BattleDecider.awaitedTurn` / `BattleAbilityDecider.closeStartOfBattleTurn`) as an ordinary
Technology-card start-of-battle ability, so using it consumed the defender's one `BTL-BG-030`
action and immediately advanced the battle out of Step 2 — confirmed by a test explicitly named
for this at the time: `BattleAbilityDeciderHeroTest.raynorAndAGuardTokenDiscardAreMutuallyExclusiveForBTLBG030sOwnReason`.

Separately checked and found already correct: Zeratul's hero ability (`HERO-BW-030`, BW10),
"At the start of a battle: If Zeratul is present, your opponent must destroy one of his ground
units," is supposed to count against the `BTL-BG-030` limit like any other Technology-card
ability, since his printed clause reads "At the start of a battle" — the same phrasing that
governs BW9's own Technology cards. `Command.UseHeroStartOfBattleAbility` (which both Zeratul and
Jim Raynor use) already went through the identical shared-slot machinery, so **no code change was
needed for Zeratul** — this plan only fixes the guard token.

**Hidden dependency uncovered while fixing this**: `DEF-BW-060`'s "may not be combined with any
other health-bonus ability" (a second guard token, Bunker, or Flawless Defense Plan) was, before
this fix, enforced with **zero independent check** — it only worked because the shared slot made a
second grant for the same side structurally unreachable. Decoupling guard-token-discard from that
slot without adding a replacement check would have silently let a defender stack a guard token
(+2 health) with Flawless Defense Plan (+2 health) for +4, introducing a new bug while fixing the
reported one. This plan closes that gap in the same pass.

**Deliberately out of scope**, flagged here so it's discoverable later
(`git log --grep=Gap-fix` / this file): Bunker Technology card's +3 health (a per-skirmish
`Ability.Gain`, not a Step-2 grant) still stacks unchecked with a guard token in
`ValuePipeline.applyAdditiveBonuses` — `DEF-BW-060`'s Bunker clause was never enforced in code, and
remains unenforced after this fix. It's a distinct code path (a Reinforcement Combat card played
in Step 6, long after Step 2 closes) that doesn't share any machinery with the guard-token/
Flawless-Defense-Plan collision this plan fixes.

## What changes, in one sentence

`Command.UseGuardToken` becomes a genuinely independent Step-2 action (gated only on "Step 2 is
still open and the acting player is the defender," via a new `BattleDecider.openStep` gate instead
of `awaitedTurn`, and it never calls `closeStartOfBattleTurn`), backed by a new
`Frame.BattleFrame.guardTokenHealthBonus: PSet<BattleSide>` field kept deliberately disjoint from
`battleWideBonus`, and a new explicit `Rejection.HealthBonusAlreadyGranted` check
(`BattleAbilityDecider.hasActiveHealthBonus`) replaces the shared slot's incidental protection
against combining two health-bonus grants.

## Files touched

- `src/main/java/engine/state/Frame.java` — `BattleFrame` record gains
  `PSet<BattleSide> guardTokenHealthBonus`, a new `withGuardTokenHealthBonus` method, and is
  threaded through every other `withX` method, the 6-arg convenience constructor, and the
  serialization proxy/`readResolve`. Kept disjoint from `battleWideBonus` (rather than merged into
  it) so an attack-only shared-slot grant (Raynor, Flawless Attack Plan) can still combine
  additively with a guard-token health grant, while the two health-bonus sources get cross-checked
  for collision.
- `src/main/java/engine/reduce/decider/BattleDecider.java` — new `OpenStepTurn` sealed interface +
  `openStep(state, order, player, step, rule)`: `currentBattleFrame` → step-match
  (`WrongBattleStep`) → `sideOf` (`NotABattleParticipant`) → `Ready`. Mirrors `awaitedTurn`'s own
  shape, minus the `awaiting`-cursor and pending-forced-destroy checks (both orthogonal to a guard
  token, which touches neither field).
- `src/main/java/engine/reduce/decider/BattleAbilityDecider.java`:
  - `decideUseGuardToken` now gates via `BattleDecider.openStep` instead of `awaitedTurn`, checks
    the new `hasActiveHealthBonus` helper before installing the grant, and no longer calls
    `closeStartOfBattleTurn` at all — the defender must still separately use/pass their own
    ordinary Step-2 action to close Step 2, exactly as before.
  - New `hasActiveHealthBonus(frame, side)`: true if `guardTokenHealthBonus.contains(side)` or an
    existing `battleWideBonus` entry for `side` has `healthBonus() > 0`. Not consulted by
    `decideUseHeroStartOfBattleAbility`: no currently-printed hero ability grants health, so the
    check would be dead code there today.
  - `decideUseEventCardStartOfBattleAbility`'s Flawless-Defense-Plan branch gained the symmetric
    check (refuses if the acting side already has an active health bonus and the new grant's own
    `healthBonus() > 0`) — Flawless Attack Plan is unaffected since it carries no health component.
  - New shared constant `GUARD_TOKEN_HEALTH_BONUS = new Ability.GrantsBattleWideBonus(0, 2)`.
- `src/main/java/engine/reduce/decider/SkirmishResolutionDecider.java` — `playAreaAbilitiesFor`
  folds in `guardTokenHealthBonus` as a second, separate `Ability` instance alongside
  `battleWideBonus`'s own entry; `ValuePipeline.applyAdditiveBonuses` already sums every
  `Ability.GrantsBattleWideBonus` instance it's handed, so no change was needed there for the two
  to combine additively.
- `src/main/java/engine/LegalCommandGenerator.java` — new `openBattleFrameAtStep(state, step)`
  helper (step-match only, ignores `awaiting`/`player`); `legalUseGuardToken` uses it instead of
  `openAwaitedBattleFrame`. Every other Step-2 generator is untouched.
- `src/main/java/engine/reduce/applier/BattleApplier.java` — new `installGuardTokenHealthBonus`
  helper; `applyGuardTokenDiscardedForHealthBonus` now installs into
  `guardTokenHealthBonus` instead of `battleWideBonus`. `Event.GuardTokenDiscardedForHealthBonus`
  keeps its existing `bonus` field for client expressiveness even though `apply` no longer reads
  it for magnitude.
- `src/main/java/engine/command/Rejection.java` — new `HealthBonusAlreadyGranted(RuleId rule)`,
  the first real code+test citation of `RuleId.DEF_BW_060` (previously comment-only).
- `src/main/java/engine/command/Command.java` — `UseGuardToken`/`UseHeroStartOfBattleAbility`
  javadoc corrected to describe the new independent-action model and confirm the hero path's
  slot-sharing is unchanged and intentional.

## Tests

- `GuardTokenBattleDeciderTest` — rewrote the "closes into step 3" test to assert the opposite (no
  step advance, `guardTokenHealthBonus` set, `battleWideBonus` untouched); added: guard token legal
  while `awaiting=ATTACKER` (the decoupling proof); guard token + Raynor succeed and combine
  additively; a second guard token for the same side refused with `HealthBonusAlreadyGranted`;
  guard-token-then-Flawless-Defense-Plan refused (the reachable collision direction); guard token +
  Flawless Attack Plan succeed and combine additively; and a test documenting that the *reverse*
  order (Flawless Defense Plan via the defender's own normal slot, then a guard token) can never
  actually surface `HealthBonusAlreadyGranted` — it hits `WrongBattleStep` first, since the
  defender's own normal-slot action always closes Step 2 regardless of which ability was used, so
  the guard-token window is already gone by the time the health-bonus check would matter.
- `BattleAbilityDeciderHeroTest` — inverted
  `raynorAndAGuardTokenDiscardAreMutuallyExclusiveForBTLBG030sOwnReason` (renamed
  `raynorAndAGuardTokenDiscardAreNowCompatibleSinceTheGuardTokenNoLongerSharesTheSlot`): guard token
  first, then Raynor, both succeed, both bonuses land on the frame.
- `BattleApplierTest` — `guardTokenDiscardedForHealthBonusRemovesTheTokenAndInstallsTheBonus`
  updated to assert `guardTokenHealthBonus` instead of `battleWideBonus`.
- `DefendOrderLegalCommandsTest` — new test proving `UseGuardToken` is offered to the defender via
  `Engine.legalCommands` even while `awaiting=ATTACKER`.
- `GameStateSerializationTest` — new round-trip test for a `BattleFrame` with a non-empty
  `guardTokenHealthBonus`.
- `EngineTest` — new end-to-end regression through the real `Engine` facade: guard token discarded,
  then Flawless Defense Plan attempted by the same defender via their own normal slot — refused
  with `HealthBonusAlreadyGranted`.

## Docs updated in the same commit

- `docs/api-reference.md` — `UseGuardToken` command row (independent-action model, ordering
  consequence, new rejection list); `UseEventCardStartOfBattleAbility`'s rejection list gains
  `HealthBonusAlreadyGranted`; new `HealthBonusAlreadyGranted` row in the Rejection table;
  `BattleFrame` row gains the new field; `GuardTokenDiscardedForHealthBonus` event row notes which
  field it now installs into; the BW6 milestone narrative blockquote and the BW10.4 hero-ability
  narrative blockquote both got inline corrections (not rewrites) pointing at this doc, since they
  stated the now-superseded design as fact.
- `docs/plans/bw6-defend-order-guard-tokens-plan.md` / `docs/plans/bw10-heroes-stage-two-leadership-plan.md`
  — short corrective notes appended near the now-incorrect rationale text, pointing here, per this
  repo's convention of leaving milestone plan docs as a historical record with corrections appended
  rather than rewritten.
- `docs/rules.md` — unchanged; `BTL-BG-030`/`BTL-BW-035`/`DEF-BW-060`'s printed text was always
  correct, only the code enforcing it was wrong (in opposite directions for the guard token vs.
  Zeratul).

## Non-negotiable properties

No rule evaluation moved into `apply`: the health-bonus collision is classified entirely in
`decide` (`hasActiveHealthBonus`, consulted by both `decideUseGuardToken` and
`decideUseEventCardStartOfBattleAbility`); `apply` only installs the side `decide` already put on
the event. No event-shape change (`Event.GuardTokenDiscardedForHealthBonus` keeps its existing
fields). No randomness or I/O touched. New state confined to one additional `Frame.BattleFrame`
field, folded the same mechanical way `battleWideDetector` already is.

## Exit criteria

1. A defender can discard a guard token and still separately use their own ordinary `BTL-BG-030`
   start-of-battle ability (or pass) in the same battle.
2. A defender cannot combine a guard token with a second guard token or with Flawless Defense Plan,
   in either reachable order — both refuse `Rejection.HealthBonusAlreadyGranted(RuleId.DEF_BW_060)`.
3. Zeratul's and Raynor's hero abilities are unchanged: both still consume `BTL-BG-030`'s shared
   slot exactly as before.
4. `./gradlew verify` clean; `RuleId.DEF_BW_060` shows `yes | yes` on the coverage dashboard
   (previously comment-only).
