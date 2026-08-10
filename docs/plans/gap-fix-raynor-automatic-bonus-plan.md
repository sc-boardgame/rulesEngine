# Gap-fix plan: Jim Raynor's own bonus is automatic, not a BTL-BG-030 Step-2 ability

Not a numbered milestone — a modelling gap in the BW10.4 hero implementation (`HERO-BW-030`),
reported by the user against the shipped code, in the same conversation as (and immediately
following) `docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md`.

## The gap

`docs/plans/bw10-heroes-stage-two-leadership-plan.md`'s own D5 decision ruled that a hero's
start-of-battle clause consumes `BTL-BG-030`'s shared Step-2 slot whenever its printed text reads
"At the start of a battle" — the same phrasing BW9's Technology cards use — and applied that
reasoning to *both* Jim Raynor and Zeratul. Checking the real printed text
(`LeadershipCardFixtures.java`) shows the two are not actually parallel:

- **Zeratul**: *"...At the start of a battle: If Zeratul is present, your opponent must destroy
  one of his ground units."* — an imperative, discrete "use this ability" instruction, the exact
  phrasing `BTL-BG-030`'s own Technology cards use.
- **Jim Raynor**: *"...When it is present at the start of a battle, receive +1 attack in each
  skirmish..."* — no "At the start of a battle:" imperative, no "may," no optionality at all. It
  reads as an automatic condition, not a player-chosen Step-2 action.

The shipped code treated both identically: `Command.UseHeroStartOfBattleAbility` recognized
Raynor's `Ability.GrantsBattleWideBonus` clause exactly like Zeratul's
`Ability.ForcesOpponentToDestroyMatchingUnit`, consuming the shared slot and requiring a player
command to invoke. Per the user's correction: Raynor's bonus should never have competed for the
slot at all — it should apply automatically, with no command and no cost, whenever he's present in
the contested area as the battle opens.

## What changes, in one sentence

Jim Raynor's `Ability.GrantsBattleWideBonus` clause is computed automatically by
`BattleDecider#battleInitEvents` (Step 1, before Step 2 ever opens) instead of through
`Command.UseHeroStartOfBattleAbility`, installed onto a new dedicated
`Frame.BattleFrame.heroBattleWideBonus` field kept disjoint from the shared-slot's own
`battleWideBonus`; Zeratul's own clause is completely unaffected — still command-based, still
consumes the shared slot.

## Files touched

- `src/main/java/engine/state/Frame.java` — `BattleFrame` record gains
  `PMap<BattleSide, Ability.GrantsBattleWideBonus> heroBattleWideBonus`, a new
  `withHeroBattleWideBonus` method, threaded through every other `withX` method, the 6-arg
  convenience constructor, and the serialization proxy/`readResolve` — same mechanical treatment
  `guardTokenHealthBonus` already got in the sibling gap-fix. Kept disjoint from `battleWideBonus`
  for the identical reason: Raynor's automatic grant must combine additively with whatever
  `BTL-BG-030`'s shared slot separately grants the same side (e.g. Flawless Attack Plan), not be
  silently overwritten by it.
- `src/main/java/engine/reduce/decider/BattleDecider.java`:
  - `battleInitEvents` gains a `Catalog catalog` parameter and now emits any automatic hero grants
    right after `Event.OrderTokenPlacedInBattle`, via a new private helper.
  - New `heroPresenceGrantEvents(state, catalog, order, attacker, defender, planet, areaIndex)`: for
    each `BattleSide`, walks `BattleQuery.unitsInContestedArea` and emits one
    `Event.HeroBattleWideBonusGranted` per unit whose `CombatValueRules.heroAbilities` include a
    `GrantsBattleWideBonus`. Deliberately kept as a **separate method** from `battleInitEvents`
    itself (not inlined) — `BattleDeciderDriverPurityTest.noDriverMethodBranchesOnAKeywordAbility`
    asserts step-sequencing driver methods never reference `engine.catalog.Ability` in their own
    body text; the new logic genuinely needs to branch on `Ability.GrantsBattleWideBonus`, so it
    lives in its own non-driver helper the driver merely calls by name.
- `src/main/java/engine/reduce/decider/MobilizeDecider.java` — `decidePassMobilizeStep`'s
  `battleInitEvents` call site passes `catalog` through.
- `src/main/java/engine/reduce/decider/BattleAbilityDecider.java`:
  - `heroStartOfBattleAbilityOf` no longer recognizes `Ability.GrantsBattleWideBonus` — it now
    returns `Optional<Ability.ForcesOpponentToDestroyMatchingUnit>`, Zeratul-only.
  - `decideUseHeroStartOfBattleAbility` drops its `GrantsBattleWideBonus` branch entirely (dead
    code once `heroStartOfBattleAbilityOf` never returns one) and always delegates to
    `forcedDestroyStartOfBattle`. Naming Raynor now refuses with
    `Rejection.NotAHeroStartOfBattleAbility`, the same rejection a hero with no Step-2 clause at
    all gets (Fenix, The Norad II, Gantrithor).
- `src/main/java/engine/reduce/applier/BattleApplier.java` — `applyHeroBattleWideBonusGranted`
  installs into `heroBattleWideBonus` instead of the shared `installBattleWideBonus` helper.
- `src/main/java/engine/reduce/decider/SkirmishResolutionDecider.java` —
  `playAreaAbilitiesFor` folds in `frame.heroBattleWideBonus()` as a third additive source
  alongside `battleWideBonus`/`guardTokenHealthBonus`; `heroInnateAbilities`'s own filter and
  javadoc updated for accuracy (behavior unchanged — Raynor's clause was already excluded from the
  per-skirmish pool, for the same "whole-battle, not per-skirmish" reason, before and after).
- `src/main/java/engine/command/Command.java` / `Rejection.java` / `event/Event.java` — javadoc
  corrections on `UseHeroStartOfBattleAbility`, `NotAHeroStartOfBattleAbility`, and
  `HeroBattleWideBonusGranted` describing the new automatic-grant model.

## Tests

- `BattleDeciderTest` — three new tests directly against `battleInitEvents`: Raynor present for the
  attacker grants the bonus at the right position in the event list; symmetric for the defender;
  Zeratul present (no `GrantsBattleWideBonus` clause) grants nothing automatically, exact 3-event
  list unchanged from before this fix.
- `BattleAbilityDeciderHeroTest` — removed the two Raynor-via-command tests (their premise no
  longer holds); added a refusal test (`Command.UseHeroStartOfBattleAbility` naming Raynor →
  `NotAHeroStartOfBattleAbility`); updated the applier-fold test to assert installation into
  `heroBattleWideBonus`, not `battleWideBonus`; removed the guard-token/Raynor interaction test
  (moved to `GuardTokenBattleDeciderTest`, see below).
- `GuardTokenBattleDeciderTest` — `useGuardTokenThenRaynorsHeroAbilityBothSucceedAndCombine`
  rewritten as `useGuardTokenCombinesAdditivelyWithRaynorsAutomaticBonus`: installs Raynor's grant
  directly via `Event.HeroBattleWideBonusGranted` (simulating battle-init having already run,
  matching this file's existing decider-unit-test style of starting from an already-open
  `Frame.BattleFrame`), then discards a guard token, and asserts both bonuses coexist in their own
  disjoint fields.
- `SkirmishResolutionDeciderHeroTest` — no behavioral change; `excludesJimRaynorsOwnStartOfBattleBattleWideGrant`
  still passes unmodified (only its class javadoc was corrected for accuracy).

## Docs updated in the same commit

- `docs/api-reference.md`: `UseHeroStartOfBattleAbility` command row (Raynor no longer reachable);
  `NotAHeroStartOfBattleAbility` rejection row; `HeroBattleWideBonusGranted` event row (now
  automatic, installs to the new field); `BattleFrame` row gains `heroBattleWideBonus`; the BW10.4
  milestone narrative blockquote gets an inline correction (not a rewrite) pointing at this doc.
- `docs/plans/bw10-heroes-stage-two-leadership-plan.md`: a second corrective note appended near D5
  (the first, from the guard-token gap-fix, covered the guard-token/Raynor interaction claim; this
  one covers the "both Raynor's and Zeratul's clauses print 'At the start of a battle'" claim
  itself, which was the root mistake both prior corrections trace back to).
- `docs/rules.md`: no change — no rule ID's printed text changed; only the code's classification of
  which clause consumes `BTL-BG-030`'s slot was wrong.

## Non-negotiable properties

No rule evaluation moved into `apply`: the classification (which unit's `heroAbilities` include a
`GrantsBattleWideBonus`, for which side) happens entirely in `heroPresenceGrantEvents` at decide
time; `apply` only installs the `side`/`bonus` the event already carries. No event-shape change
(`Event.HeroBattleWideBonusGranted` keeps its existing fields — only *where* `apply` installs them,
and *what* emits the event, changed). No randomness or I/O touched. New state confined to one
additional `Frame.BattleFrame` field, folded the same mechanical way `guardTokenHealthBonus`
already is.

## Exit criteria

1. A hero with `Ability.GrantsBattleWideBonus` (currently only Jim Raynor) grants his bonus
   automatically the instant a battle opens, with no player command and no cost — provable directly
   against `BattleDecider.battleInitEvents`.
2. `Command.UseHeroStartOfBattleAbility` naming Raynor is refused with
   `NotAHeroStartOfBattleAbility`; naming Zeratul is unaffected by this change.
3. Raynor's automatic bonus combines additively with a guard token's health bonus and with
   whatever `BTL-BG-030`'s shared Step-2 slot separately grants the same side.
4. `./gradlew verify` clean, including `BattleDeciderDriverPurityTest` (the new automatic-grant
   logic stays out of the step-sequencing driver's own body).
