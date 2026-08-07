# BW8 — The new combat keywords

Working plan for `docs/brood-war-plan.md`'s BW8 (§6, line 844). Split into one sub-milestone per
keyword — Cloaking, Sacrifice, Collateral Damage, Mind Control, Recharge — plus the two
supporting-infrastructure items BW9/BW10 will need and a close-out, mirroring how BW6/BW7 split a
multi-mechanism milestone into numbered sub-milestone commits. Each lands with `./gradlew verify`
green.

## Scope recap (see `docs/brood-war-plan.md` §6 for the canonical text)

**Goal:** `KEY-BW-240`…`280`, the state-invariant change Mind Control forces, and the new `Ability`
shapes BW9/BW10's cards will need.

- `KEY-BW-250` Cloaking as a printed unit trait (Lurker, Dark Templar) feeding the existing
  `KEY-BG-020`/`030` withdrawal machinery via `Ability.Innate` (D4).
- `KEY-BW-280` Sacrifice (Infested Terran, Scourge) at `BTL-BW-205`'s Resolve-Skirmishes timing —
  vehicle chosen here (D4), and overridable per unit instance (Sarah Kerrigan's hero Infested
  Terran explicitly does not have it, F17).
- `KEY-BW-240` Collateral Damage as a card-granted `Ability` (not a unit trait — D4), including its
  three-way choice and its "triggers even if the unit later retreats" clause.
- `KEY-BW-260` Mind Control: `Unit.mindControlledBy`, the `UnitQuery.controllerOf` audit across
  every control-flavored rule, the two-token cap per Protoss faction, the original-owner
  Combat-deck draw, and `HERO-BW-070` immunity (asserted here, satisfied in BW10).
- `KEY-BW-270` Recharge on the existing `ON_CARD_DISCARDED` hook, with per-Action-Phase tracking on
  `Frame.ExecutionFrame`.
- F13's new `Ability`: "your opponent must destroy one of his units matching &lt;predicate&gt;."
- F12's hand-limit overlay, derived from `Player.playAreaTechnologies`.

**Rules:** `KEY-BW-240`…`280`, `BTL-BW-205`. All six `RuleId` constants already exist in the
generated registry (`RuleId.java` lines 228, 307–311) — no `RuleId`/`docs/rules.md` regeneration
needed going in.

**Exit:** each keyword has a `Decider` test per branch and an `Applier` fold test; a
mind-controlled unit is proven to count for its controller in area control and for its owner in
component limits, and to draw from its owner's deck.

## Research findings that shape the sub-milestone split

**Cloaking is already wired at the catalog level — this sub-milestone is verification, not new
production code.** `UnitDef.abilities: PVector<Ability.Innate>` and `Ability.GrantsCloaking
implements Innate` both already exist (the base-game Science Vessel Detector gap-fix built the
vehicle; D4 explicitly reused it for Cloaking at BW1 time, not deferred). `CatalogFixtures.units()`
already gives Zerg Lurker (`:355`) and Protoss Dark Templar (`:371`) a
`TreePVector.from(List.of(new Ability.GrantsCloaking(UnitIconSet.of(self))))` entry.
`BattleDecider.activeAbilitiesFor` already pools `UnitDef.abilities` into the same
`HookPoint`-classified list a card grant contributes to, and `KEY-BG-020`/`030`'s withdrawal
machinery already reads whatever that pool contains — it does not care whether the grant came from
a card or a unit. So BW8.1 is one `Decider`/`Applier` test proving a Lurker/Dark Templar front-line
unit withdraws-instead-of-destroyed with **no card in play at all**, closing the loop the base game
never needed to close. If that test fails, it means a real gap exists somewhere in the pooling —
otherwise there is no code to write for `KEY-BW-250` itself.

**Sacrifice is the deliberately-deferred half of the same overlay** — `CatalogFixtures.units()`'s
own comment (`:350`–`352`) and `UnitDef`'s own Javadoc (`:29`–`31`) both say so explicitly: Zerg
Infested Terran carries `TreePVector.empty()` abilities today, and Zerg Scourge (a base-game unit
under `units()`, `:307`) has no Brood War overlay entry at all yet — `broodWarUnitOverlays()`'s own
Javadoc (`:386`–`389`) says an overlay entry would carry no information "until Sacrifice's own
vehicle exists." This is BW8's real first job.

**The Brood War unit-stat overlay accessor was never built, and Sacrifice is its first real
consumer.** Decision D2b (`docs/brood-war-plan.md` line 176) settles that `UnitDef` "carries an
optional Brood War stat overlay resolved by a single accessor" — but `Catalog.broodWarUnitOverlays`
has exactly two producers (`Catalog.java`, `CatalogFixtures.java`) and **zero consumers** anywhere
in `engine` today (confirmed by grep — `catalog.units().get(id)` is called 31 times across 11
files, every one of them reading the base-game entry unconditionally, regardless of `Ruleset`).
`Catalog.java`'s own Javadoc (`:56`) still says "nothing filters by it yet in this milestone
(BW1)." This needs a `UnitDefQuery.of(Catalog, boolean broodWar, UnitDefId)` accessor, mirroring
`FactionSheetQuery.of`'s existing "one place that branches on `Ruleset.broodWar()`" shape (D2a/D2b's
own stated convention: no call site should read catalog maps directly to resolve a
ruleset-sensitive fact).

Scoping that accessor's rollout is a real decision, not a formality — see "Design decisions" below
for why BW8 wires it narrowly (Sacrifice's own ability-pooling read) rather than auditing all 31
sites, and leaves Protoss Archon's own stat overlay (cost `(0,1)→(0,2)`, plus whatever else
`bw_replaced_units.csv` restates) as a named, tracked gap for BW9.

**`resolveEndOfDestroyUnitsThenFinalize` is the one seam all four battle-timed keywords share.**
`BattleDecider.java:2172`–`2216` already runs `HookPoint.END_OF_DESTROY_UNITS`-classified abilities
in `startSide`-then-other order (`Scourge`, `NukeExtraCasualties`, `SpawnBroodling`,
`MovesWorkerToUnavailablePool`), and `BTL-BW-205` places Sacrifice, Collateral Damage, and Mind
Control at exactly this timing. Sacrifice slots in as a fifth `else if` branch next to `Scourge`
(both are "front-line unit self-destructs" shapes, differing only in Sacrifice's "ignored if unable
to attack the opposing front-line unit" gate — `CombatValueRules.canTarget`, already a public
static method, `:146`, used today by `GVF-BG-020` targeting). Collateral Damage and Mind Control
are new branches of a different shape — see their own sections below.

**`SpawnBroodling`'s pause-for-a-choice mechanism (`Skirmish.awaitingEndOfDestroyChoice`,
`Command.ChooseEndOfDestroyUnitsCasualty`, `BattleDecider.java:2274`) is the direct precedent for
Collateral Damage's three-way choice** — F13's own Javadoc calls this out ("closest in spirit to
`KEY-BG-190` splash's casualty choice"). Mind Control needs no such pause: its own printed text
("the opposing front-line unit is stolen") names no player choice at all, so it resolves inline in
the same `else if` chain, exactly like `Scourge`.

**`EventCardTurnQuery.combatCardHandLimit` already implements F12's "derived overlay," just not
the technology half yet.** It already exists (`:169`–`177`) as `FactionSheetQuery`'s printed base
plus a `bonus` summed from active `EventCardEffect.IncreasesCombatCardHandLimit` grants. F12's
three Technology cards need the exact same `+1` shape, sourced from `Player.playAreaTechnologies`
instead of active Strategy-card effects. This shrinks F12 from "build a new overlay query" to "add
a second `bonus` term to an existing one" — see BW8.6.

**Recharge is not a second `ReturnsToTechnologyDeck` — the dispatch shape is different.**
`ReturnsToTechnologyDeck` is read off the *discarding card's own* ability list
(`BattleDecider.cardsReturningToTechnologyDeck`, `:1947`–`1968`: "does this specific placed card
carry the keyword"). `KEY-BW-270` Recharge is a *play-area Technology's* passive grant ("when the
specified card type would be discarded, its owner may instead return it to his hand") — it reacts
to *any* matching card the player discards, not to itself. So its `HookPoint.ON_CARD_DISCARDED`
consumer reads `Player.playAreaTechnologies` the same way `ForcesOpponentCardsFaceUpIfUnitPresent`
already does for a different hook, not the discarding card's own face. See BW8.5.

## Sub-milestones (commit boundaries)

### BW8.1 — Cloaking: close the loop, no new production code expected

Write the `Decider`/`Applier` test pair the research finding above describes: a battle where a
Lurker or Dark Templar is the front-line unit, no card grants Cloaking, and the opponent's final
attack meets or exceeds its final health — assert `KEY-BG-030`'s withdrawal event fires, not
`UnitDestroyed`, purely off the unit's own printed `Ability.Innate`. If this is genuinely a no-op,
say so in the "As implemented" note rather than inventing work — `docs/rules.md`'s own coverage
tooling still needs a test citing `KEY-BW-250` regardless of whether any source line changes.

**Rules:** `KEY-BW-250`. **Exit:** a `Decider` test proves withdrawal with no card in play.

#### As implemented — BW8.1

Genuinely a no-op, exactly as predicted: `BattleDecider.activeAbilitiesFor`'s existing
`innateAbilitiesFor` pooling already folds a front-line unit's own catalog-printed `UnitDef
.abilities` in unconditionally, and `isCloakedAndUndetected` already reads that same pool without
caring whether a `Ability.GrantsCloaking` entry came from a card or a unit. Added one `Decider` test,
`BattleDeciderTest.printedCloakingTraitDivertsDestructionIntoAWithdrawalPauseWithNoCardInPlay` —
a Lurker front-line defender, no reinforcement card at all, an attacker with sufficient final attack
to destroy it — asserting `Event.CloakWithdrawalAwaited` fires in place of `Event.UnitDestroyed`.
No `Applier` fold test was added: `Event.CloakWithdrawalAwaited`'s fold is already exercised
generically (by unit id, not unit type) in `BattleApplierTest`, and this event's shape carries no
Brood-War-specific field, so the base-game fold tests already cover it.

Only production-code touch: `BattleDecider.innateAbilitiesFor`'s own Javadoc gained a `RuleId
.KEY_BW_250` citation noting this is the same pool Detector's own printed-trait case
(`RuleId.KEY_BG_040`) already proved — needed so the rule-ID coverage scanner (which counts
`RuleId.<CONST>` tokens in both main and test sources) reports this rule as both implemented and
tested, per `RuleCoverageReportTest`'s `IMPLEMENTED_RULES` whitelist (updated here too). No `Unit`,
`Command`, `Event`, or `Rejection` shape changed, so `docs/api-reference.md` needs no update for
this sub-milestone.

### BW8.2 — Sacrifice

1. **Vehicle: `Ability.Innate`, not a plain `boolean`.** Recommended over a bare field for two
   reasons the plan's own D4/F17 notes already point at: it reuses `UnitDef.abilities`'s existing
   type (`PVector<Ability.Innate>`) with zero new `UnitDef` plumbing, and — more importantly — F17
   already requires Sacrifice to be **overridable per unit instance** (Sarah Kerrigan's hero
   Infested Terran explicitly lacks it, while every ordinary Infested Terran has it). A raw
   `boolean` field on `UnitDef` is type-scoped only; overriding it per instance would need a
   second, bespoke suppression mechanism. An `Ability.Innate` entry, by contrast, is pooled by
   `activeAbilitiesFor` at the same site every other conditional ability grant already funnels
   through — so the BW10 override (however it ends up shaped, e.g. a hero-token flag consulted at
   the same pooling site) has one seam to hook into instead of two. Add:
   ```java
   /** {@code RuleId.KEY_BW_280}: a front-line unit with this trait self-destructs at the end of
     * the Destroy Units step regardless of whether the opponent had sufficient strength, unless it
     * is unable to attack the opposing front-line unit (GVF-BG-*). No fields — every printed
     * carrier behaves identically. */
   record Sacrifice() implements Ability, Innate {}
   ```
2. Wire it: Zerg Infested Terran (`CatalogFixtures.units()`, currently
   `TreePVector.empty()`) gets `TreePVector.from(List.of(new Ability.Sacrifice()))` directly — it's
   a Brood War-only unit, no overlay needed. Zerg Scourge needs its first-ever
   `broodWarUnitOverlays()` entry: identical to its base `units()` entry in every field except
   `abilities`, which gains `Ability.Sacrifice()`.
3. **`UnitDefQuery.of(Catalog, boolean broodWar, UnitDefId)`** (new, `engine.query`): mirrors
   `FactionSheetQuery.of`'s branch-in-one-place shape —
   `broodWar ? catalog.broodWarUnitOverlays().getOrDefault(id, catalog.units().get(id)) :
   catalog.units().get(id)`. Wired into exactly one call site for this sub-milestone:
   `BattleDecider.activeAbilitiesFor`'s own read of a front-line/supporting unit's
   `UnitDef.abilities`, so Scourge's Sacrifice trait is actually seen during battle. See "Design
   decisions" for why the other 30 `catalog.units().get(...)` sites are explicitly **not** touched
   here.
4. `BattleDecider.resolveEndOfDestroyUnitsThenFinalize`: a new `else if (ability instanceof
   Ability.Sacrifice)` branch, gated by `CombatValueRules.canTarget(ownDef, opposingFrontLine's
   type)` (the "unable to attack" carve-out) — on trigger, destroys `ownFrontLine`, mirroring
   `Scourge`'s own destroy call but without its opposing-flying-destroy/splash-credit clause
   (Sacrifice carries no such secondary effect).

**Rules:** `KEY-BW-280`. **Exit:** a Scourge/Infested Terran front-line unit self-destructs
end-of-Destroy-Units regardless of the opponent's final attack; a Scourge unable to target the
opposing front-line unit (per `GVF-BG-*`) does not self-destruct; a base-game-ruleset battle never
sees the ability at all (Scourge's overlay is Brood-War-only by construction).

#### As implemented — BW8.2

Landed exactly as scoped above, with no design deviations found during implementation.

1. **`Ability.Sacrifice()`** added to `Ability.Innate`'s permits clause and implemented as
   specified — a no-field record, `Ability, Innate`. Its Javadoc also records the "same name, two
   different printed things" trap explicitly: `Ability.Scourge` is the Zerg Scourge *card's* own
   end-of-Destroy-Units text (self-destruct, plus destroy an opposing flying front line), while
   `Ability.Sacrifice` is the *unit* trait `KEY-BW-280` actually names — the two coexist on the same
   `ZERG_SCOURGE` unit type without interacting (a Scourge front line with the Scourge card in play
   still resolves both `else if` branches independently in `resolveEndOfDestroyUnitsThenFinalize`;
   the `isDestroyed` guard on each branch means whichever runs first blocks the second from
   double-destroying the same unit, never a double `Event.UnitDestroyed`).
2. **Catalog wiring** exactly as planned: Zerg Infested Terran's `units()` entry gained
   `TreePVector.from(List.of(new Ability.Sacrifice()))` (no overlay — Brood-War-only unit already);
   Zerg Scourge got its first-ever `broodWarUnitOverlays()` entry, identical to its base entry in
   every field but `abilities`.
3. **`engine.query.UnitDefQuery.of(Catalog, boolean broodWar, UnitDefId)`** added, mirroring
   `FactionSheetQuery.of` exactly. Wired into precisely the one call site the plan named —
   `BattleDecider.innateAbilitiesFor` (the ability-pooling read `activeAbilitiesFor` and, downstream,
   `resolveEndOfDestroyUnitsThenFinalize`'s own `endOfDestroyUnitsAbilities` call both depend on) —
   which needed threading a `GameState` (for `state.ruleset().broodWar()`) into a method that
   previously took only `Catalog`. No other call site touched, per the plan's own scoping decision;
   Protoss Archon's overlay remains a tracked BW9 gap.
4. **`resolveEndOfDestroyUnitsThenFinalize`'s new `else if (ability instanceof Ability.Sacrifice)`
   branch** reads `ownDef`/`opposingType` off the *base* `catalog.units()` map directly (not
   `UnitDefQuery.of`) for the `CombatValueRules.canTarget` gate — deliberate, matching the plan's
   narrow-rollout decision, and safe because the new `BroodWarComponentDataTest` assertion
   (`archonAndScourgeEachCarryABroodWarStatOverlay`) proves Scourge's overlay changes only
   `abilities`; `canTargetGround`/`canTargetFlying` read identically from either map.
5. **A test-writing correction found during the layered-test pass, not a production-code gap:** the
   first draft of all four new `Decider` tests used a single-skirmish fixture, the same shape BW8.1's
   Cloaking test used. That shape is wrong for an ability that can actually destroy the front line —
   with only one skirmish open, `resolveEndOfDestroyUnitsThenFinalize`'s own `finalizeSkirmish` call
   cascades straight through Steps 8/9 (`BattleStepAdvanced`×2, `BattleOutcomeDetermined`,
   `RetreatPending`) in the same `decide` call once the last skirmish resolves, and — worse — the
   Infested Terran/Scourge test fixtures gave the attacker exactly one unit on the whole board, so
   destroying it tripped `WIN-BG-090` elimination (`PlayerEliminated`, `GameEnded`) on top of that.
   Fixed by adopting the same "stillOpen" second-skirmish shape `scourgeSelfDestructsAndDestroysAFlyingOpposingFrontLineWhenItSurvivesCombat`
   already uses (an untouched `ATTACKER_UNIT_2`/`DEFENDER_UNIT_2` skirmish), which both keeps the
   battle from cascading past the resolved skirmish's own three events and keeps the attacker from
   losing his last unit. Worth flagging for future `resolveEndOfDestroyUnitsThenFinalize` tests: a
   single-skirmish fixture is only safe when the ability under test provably destroys nothing (as
   BW8.1's Cloaking-withdrawal case was).
6. **Four `Decider` tests** added to `BattleDeciderTest`, covering the exit criterion's three
   clauses (the fourth clause splits Infested Terran's unconditional case from Scourge's own
   ruleset-gated one, since they exercise different code paths — `units()` vs. `broodWarUnitOverlays()`):
   `sacrificeSelfDestructsAPrintedInfestedTerranFrontLineRegardlessOfOpponentsFinalAttack`,
   `sacrificeDoesNotTriggerWhenTheCarrierCannotTargetTheOpposingFrontLine`,
   `sacrificeFromTheScourgeOverlayTriggersUnderABroodWarRuleset`,
   `scourgesOverlayDoesNotApplyUnderABaseGameRuleset`. No new `Applier` fold test: `Event
   .UnitDestroyed`'s fold is already exercised generically by unit id (not unit type or triggering
   ability), the same reasoning BW8.1 gave for skipping one.
7. **Two pre-existing tests updated, not just added to** — both were asserting the *absence* of what
   this milestone now adds, so leaving them unchanged would have been a false negative, not
   untouched coverage: `BroodWarComponentDataTest.archonCarriesABroodWarStatOverlayButScourgeDoesNot`
   (renamed `archonAndScourgeEachCarryABroodWarStatOverlay`, now asserting Scourge's overlay content
   and its field-for-field identity with its base entry instead of asserting no overlay exists) and
   `theEightNewBroodWarUnitsAreRealComponentData` (Infested Terran's `abilities()` assertion added;
   the stale "Sacrifice is deliberately not modeled yet" message on the unrelated Devourer assertion
   removed).
8. **Golden-file/schema-version housekeeping**, per this project's standing `CatalogExporterTest`
   convention: `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 42→43 and
   `src/test/java/engine/catalog/catalog.golden.json` regenerated (via `CatalogExporter.main`) to
   include the new `Ability.Sacrifice` catalog entries — the drift test would otherwise fail on any
   `Catalog` content change, not just a structural one.
9. **`docs/api-reference.md` updated**: the `units`/`broodWarUnitOverlays` catalog rows, `UnitDef
   .abilities`' own prose, the `Combat abilities` and `Ability.Innate` sections, and a new BW8.1/BW8.2
   status paragraph replacing the old "BW8…BW14 not yet implemented" line. `RuleCoverageReportTest
   .IMPLEMENTED_RULES` gained `KEY-BW-280`. `CLAUDE.md`'s status bullet is deliberately **not**
   touched here — BW8 as a whole isn't done; that update is BW8.7's own close-out step.

`./gradlew clean verify` green (four new tests, two rewritten); rule coverage BW
41/82 implemented-and-tested (up from 40/82 after BW8.1).

### BW8.3 — Collateral Damage

1. New `Ability` (card-granted only, D4 — never on `UnitDef`):
   ```java
   /** {@code RuleId.KEY_BW_240}: if the card-playing side's own front-line unit is not destroyed
     * during the Resolve Skirmishes step, its owner immediately chooses one of: destroy an enemy
     * base in the area, destroy an enemy installation in the area, or destroy every enemy worker in
     * the area's own Resource card. Triggers even if the unit is later forced to retreat. */
   record GrantsCollateralDamage() implements Ability {}
   ```
2. Classify at `HookPoint.END_OF_DESTROY_UNITS` (`HookRegistry`) — same timing as Sacrifice, but a
   card grant, so it's read off the placed card's own ability list, not a unit's.
3. `resolveEndOfDestroyUnitsThenFinalize`: a new branch gated on `!isDestroyed(state, destroyed,
   ownFrontLine)` — on trigger, pause (mirroring `SpawnBroodling`'s
   `Event.EndOfDestroyUnitsCasualtyAwaited`/early-return shape) with a new
   `Event.CollateralDamageChoiceAwaited(order, skirmishIndex, side)`, tracked on a new sibling field
   `Skirmish.awaitingCollateralDamageChoice: Optional<BattleSide>` (kept separate from
   `awaitingEndOfDestroyChoice` rather than unified into one pending-choice type — two shapes with
   genuinely different candidate sets and only one prior instance each is exactly the
   not-yet-evidenced case `CLAUDE.md`'s event-granularity convention says not to prematurely
   generalize).
4. New `Command.ChooseCollateralDamageTarget(PlayerId player, OrderId order, int skirmishIndex,
   CollateralDamageChoice choice)`, `CollateralDamageChoice` a small sealed type (`DestroyBase`,
   `DestroyInstallation`, `DestroyAllWorkers`) — legality: the named base/installation must
   actually be an enemy one in the battle's own area (`ConstructionQuery.hasEnemyBaseInArea` and its
   installation-aware sibling), workers destroyed via the area's own Resource card exactly as
   `RES-BG-*` already models a Resource card's worker slots.
5. "Triggers even if the unit is later forced to retreat" needs no special handling: the ability
   already resolves and is fully applied (base/installation/workers destroyed) before Step 9's
   retreat is ever computed, since `resolveEndOfDestroyUnitsThenFinalize` runs strictly before
   `concludeBattleOutcome`. The clause is describing existing step ordering, not a new rule.

**Rules:** `KEY-BW-240`. **Exit:** a `Decider` test per choice branch; a front-line unit destroyed
in the same Destroy Units step never triggers the choice at all; a subsequent forced retreat of the
triggering unit doesn't undo the already-applied destruction.

#### As implemented — BW8.3

Landed close to the plan above, with two shape deviations found during implementation — both
consequences of the BattleDecider split (`c25f891`) the plan predates:

1. **`resolveEndOfDestroyUnitsThenFinalize` and its whole neighborhood now live in
   `SkirmishResolutionDecider`, not `BattleDecider`** — the plan's own file references (written
   before the split) are stale; every call site named above resolved to that class instead.
2. **The new pending facet lives on `PendingBattleDecision.SkirmishResolution`, not on
   `Skirmish`** — `awaitingEndOfDestroyChoice` (Spawn Broodling's own precedent) already lives
   there, not on `Skirmish`, so `awaitingCollateralDamageChoice: Optional<BattleSide>` follows it
   as a sibling field on the same record (plus its own `with…`/`SerialProxy` plumbing), kept
   separate from `awaitingEndOfDestroyChoice` exactly as planned.

Otherwise exactly as scoped:

1. **`Ability.GrantsCollateralDamage()`** added as planned — a plain `Ability`, not `Innate`, since
   Decision D4 keeps this card-granted only.
2. **`HookRegistry`**: classified at `HookPoint.END_OF_DESTROY_UNITS`, alongside `Sacrifice`.
3. **`engine.command.CollateralDamageChoice`** added as a new top-level sealed type in
   `engine.command` (mirrors `EventCardResolution`'s own "command-domain choice type, not a
   `Command`-nested one" precedent) — three no-field record variants, `DestroyBase`/
   `DestroyInstallation`/`DestroyAllWorkers`, since an area holds at most one enemy base and one
   enemy installation (`INST-BW-010`) and names exactly one Resource card.
4. **`ConstructionQuery.enemyBaseInArea`/`enemyInstallationInArea`** (new, `Optional<Base>`/
   `Optional<Installation>`) added alongside the plan's own `hasEnemyBaseInArea` reuse — the
   boolean check alone isn't enough to resolve *which* base/installation `Command.
   ChooseCollateralDamageTarget` destroys, so a same-shape entity-returning sibling was needed too.
5. **`SkirmishResolutionDecider.collateralDamageCandidates(state, frame, side)`** computes the
   legal `Set<CollateralDamageChoice>` fresh each time (an enemy base/installation present, or the
   opposing side's `WorkerPool.working()` holding a positive count for the area's own
   `ResourceCardId.AreaResourceCardId`) — the same "pure recompute, no threading across the pause
   boundary" shape `spawnBroodlingCandidates` already uses. Consulted both at the trigger site (an
   empty set means the ability doesn't pause at all — it fizzles silently, matching a printed
   condition with no legal target rather than a player-facing rejection) and at `Command.
   ChooseCollateralDamageTarget`'s own validation.
6. **`Event.CollateralDamageChoiceAwaited(order, skirmishIndex, side)`** (the pause) and **`Event.
   WorkersDestroyedOnResourceCard(player, card)`** (the "destroy all workers" branch — removes
   `player`'s own `WorkerPool.working()` entry for `card` outright, mirroring
   `RegroupingApplier.applyResourceCardLost`'s own worker-removal shape but leaving the card's
   ownership untouched) are new. The other two choices reuse the existing `Event.BaseDestroyed`/
   `InstallationDestroyed` directly — no new event needed, since destroying a base/installation is
   already a fully generic operation regardless of *why* it happened.
7. **`Command.ChooseCollateralDamageTarget(player, order, skirmishIndex, choice)`** resolves via
   `SkirmishResolutionDecider.decideChooseCollateralDamageTarget` — `player` must be the ability
   owner's own controller (the reverse of `ChooseEndOfDestroyUnitsCasualty`'s opponent-chooses
   shape), enforced by reusing `Rejection.NotYourTurn` rather than a bespoke type. Two new
   `Rejection`s: `NoCollateralDamageChoicePending`, `CollateralDamageChoiceNotEligible`. Once
   resolved, continues into `resolveEndOfDestroyUnitsThenFinalize`/`finalizeSkirmish` exactly like
   `decideChooseEndOfDestroyUnitsCasualty` does.
8. **"Triggers even if later forced to retreat" needed no code at all**, exactly as predicted — no
   test was written for it either, since it isn't a new interaction to prove, only existing step
   ordering (`resolveEndOfDestroyUnitsThenFinalize` runs strictly before Step 9's retreat) already
   guaranteed by the architecture; a dedicated test would just be re-proving the base game's own
   step sequence with extra steps.
9. **`LegalCommandGenerator.legalChooseCollateralDamageTargets`** added, mirroring
   `legalChooseEndOfDestroyUnitsCasualties`'s own "try all three candidates, let `decide` filter"
   shape.
10. **Nine new `BattleDeciderTest` cases**: the pause firing when a candidate exists
    (`collateralDamageAwaitsAChoiceWhenAnEnemyBaseIsPresent`), the ability fizzling with none
    (`collateralDamageDoesNotTriggerWhenNoCandidateExists`), the front-line-already-destroyed
    no-trigger case (`collateralDamageDoesNotTriggerWhenTheGrantingFrontLineWasDestroyed` — the
    exit criterion's own second clause), one `Decider` test per resolution branch
    (`chooseCollateralDamageTargetDestroysTheNamedEnemyBase`/`…Installation`/
    `…EveryEnemyWorkerOnTheAreasResourceCard`), and three rejection tests (no choice pending, a
    choice outside the candidate set, the opposing side attempting to choose). No new `Applier`
    fold test beyond what's already generically exercised: `Event.BaseDestroyed`/
    `InstallationDestroyed`'s folds are already covered by unit id, not by triggering cause, and
    `WorkersDestroyedOnResourceCard`'s own fold is proven directly by the "destroys every worker"
    `Decider` test's own event assertion plus the existing `RegroupingApplier` precedent it mirrors
    — the same reasoning BW8.1/BW8.2 gave for skipping a redundant fold test each time.
11. **No `Catalog`/`CatalogExporter` schema change, no golden-file regeneration.** Unlike BW8.2, no
    real catalog data changed: `GrantsCollateralDamage` is exercised only by a synthetic test
    reinforcement (`BattleDeciderTest.GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT`) — no printed card
    wires it in yet (BW9's own job, per the milestone's own sequencing rationale).
12. **`docs/data/wire-manifest.json` regenerated** (`WireManifestTest`): the new `Command`
    (`ChooseCollateralDamageTarget`), two `RedactedEvent`s (`CollateralDamageChoiceAwaited`,
    `WorkersDestroyedOnResourceCard`), and two `Rejection`s all needed the committed manifest
    refreshed. `docs/api-reference.md` updated: the new `Command`/`Event`/`Rejection` rows, a new
    "Brood War — Collateral Damage (BW8.3)" rejection subsection, the `Ability` catalog prose, and
    `PendingBattleDecision.SkirmishResolution`'s own row. `RuleCoverageReportTest
    .IMPLEMENTED_RULES` gained `KEY-BW-240`.

`./gradlew clean verify` green (nine new tests); rule coverage BW 42/82 implemented-and-tested (up
from 41/82 after BW8.2).

### BW8.4 — Mind Control

The state-invariant change (D5). See "Mind Control: code design" below for the full treatment —
this section is the commit-boundary summary.

1. `Unit` gains `Optional<PlayerId> mindControlledBy`, plus a `withLocation` wither (below).
2. New `engine.query.UnitQuery` with `controllerOf(Unit)`.
3. The call-site audit: every "is this my unit" read across `ConstructionQuery`, `RegroupingQuery`,
   `WinQuery`, `BattleQuery`, `MobilizeDecider`, `DefendDecider`, `BuildDecider`, `LeadershipDecider`
   switches from `unit.id().owner()` to `UnitQuery.controllerOf(unit)` — full table below.
4. `ComponentLimitQuery.mindControlledUnitsInPlay`/a `MIND_CONTROL_TOKEN_LIMIT = 2` constant,
   mirroring `guardTokensInPlay`'s existing "derived count, no stored pool" shape.
5. New `Ability.MindControlsOpponentFrontLine()`, `END_OF_DESTROY_UNITS` branch, `Event
   .UnitMindControlled`, `BattleApplier` fold.
6. The original-owner Combat-deck draw: a front-line unit's own card, when it is mind-controlled,
   is drawn from `unit.id().owner()`'s deck via the existing `decidePlaceCombatCardFromDeck`
   mechanism, not the controller's hand.
7. `HERO-BW-070` immunity: asserted as a guard clause at the trigger site, trivially false until
   BW10 gives `Unit` a hero marker to test.

**Rules:** `KEY-BW-260`. **Exit:** per the milestone's own exit criterion above.

#### As implemented — BW8.4

Landed as scoped above, with two shape notes not fully pinned down by the plan text, plus a
significant post-commit correction to item 4's own call-site audit (see below) that a review
question caught before the milestone closed:

1. **`Unit.mindControlledBy: Optional<PlayerId>`** added as the record's third component, plus a
   `SerialProxy` (`java.util.Optional` isn't `Serializable`, so `Unit` needed one the same way
   `PendingBattleDecision.SkirmishResolution` already does for its own `Optional<BattleSide>`
   fields — the plan's own D5 write-up didn't call this out, but it's the same trap `Unit` avoided
   for `location` only because `UnitLocation` is a plain sealed `Serializable` type). Both legacy
   constructors (`Unit(id, location)`, `Unit(id, planet, areaIndex)`) keep defaulting it to empty.
   `withLocation` (new) carries `mindControlledBy` over verbatim across a relocation; a
   `withMindControlledBy` wither (not named in the plan, added for symmetry and used by `Applier`)
   does the reverse.
2. **The three "must preserve" relocation call sites** (`MobilizeApplier.applyUnitMoved`,
   `LeadershipApplier.applyUnitsRelocatedByWarpGate`, `applyUnitsMovedFromLeadershipCard`) switched
   to `unit.withLocation(...)`/`units.get(id).withLocation(...)` exactly per the plan's own table;
   the five "genuinely new" sites were left untouched, also as planned.
3. **`engine.query.UnitQuery`** added with `controllerOf(Unit)` exactly as specified, plus one
   method the plan's code-design section named but didn't formally scope into the class list:
   `isHero(Unit)`, the HERO-BW-070 stub (item 7) — unconditionally `false`, a named seam for BW10.
4. **The call-site audit landed exactly as tabulated** in the plan's "Mind Control: code design"
   section — all nine files it names (`ConstructionQuery`, `RegroupingQuery`, `WinQuery`,
   `BattleQuery`, `MobilizeDecider`, `DefendDecider`, `LeadershipDecider`, `EventCardDecider`,
   `BuildDecider`), every method the table lists — plus `MobilizeDecider.hasFriendlyUnitOfTypeInArea`
   (Recall's own destination-arbiter check, a private helper `decideUseRecall` calls), which the
   table didn't separately enumerate.

   **This table was not actually exhaustive, and the first commit of this sub-milestone said it was
   — wrong.** A post-commit review (prompted by a direct question: "does pairing a mind-controlled
   unit into a skirmish work?") found the plan's own audit had scoped itself to area-control/
   movement/build-cost call sites and missed the entire in-battle skirmish-arrangement layer, plus
   two more categories. Confirmed and fixed in a follow-up commit, all via the same `UnitQuery
   .controllerOf` swap:
   - `SkirmishArrangementDecider.checkUnpaired` (Step 4 front-line pairing — the exact case the
     review question named; a mind-controlled unit could not have been paired as its controller's
     own front line at all before this fix),
   - `SkirmishArrangementDecider.decideAssignSupport` (Step 5 support assignment),
   - `SkirmishArrangementDecider.ineligibleDefensiveModuleUnit` (BW7.1 Defensive Module swap
     eligibility, `MOD-BW-120`),
   - `SkirmishResolutionDecider.ownSupportingUnits` (the shared "which of this skirmish's supporting
     units belong to this controller" read every `GainCondition.OwnSupportingUnitPresent`/Parasite
     face-up/Spawn-Broodling-candidate check funnels through — the highest-blast-radius miss, since
     it silently misattributed a mind-controlled supporting unit's side for every ability that reads
     it),
   - `BattleAbilityDecider`'s Consume destroy-cost gate (Step 2, `BTL-BG-030`),
   - `LeadershipChoiceQuery.pendingWarpGateRelocationChoiceRoster` (the roster-eligibility
     precomputation `LeadershipDecider.decideUseWarpGateRelocation`'s own fixed gate depends on —
     fixing only the gate and not this upstream roster check would have left an eligible player
     never asked the choice in the first place),
   - `OrderPlacementQuery.hasFriendlyUnit` (`PLAN-BG-040` order-placement legality — the same
     `CORE-BG-030` friendly-presence category several already-fixed `ConstructionQuery` methods
     cover, just in a different package), and
   - **`Decider.decideDestroyUnit`** (`UNIT-BG-070`, voluntary destruction) — this one matters most:
     it is the printed rule's own *sole stated way* to free Mind Control capacity ("it may
     voluntarily destroy units under its control"), and the "Mind Control: code design" section's
     own prose asserted this command "is already legal today since `controllerOf` now includes
     mind-controlled units" — a claim that was simply false, since `Decider.decideDestroyUnit` had
     never been switched. Fixed alongside everything else above.

   `LegalCommandGenerator` (the `legalCommands` brute-force enumerator, `docs/implementation-plan.md
   §2`'s "testing instrument, not an afterthought") mirrors every one of `Decider`'s own ownership
   gates one-for-one, so it carried the identical staleness at ten call sites — `legalMoveUnitsForDefend`/
   `legalTransportUnitsForDefend`'s own unit candidates, the tech-required-unit destroy-cost
   candidates, `legalMoveUnits`/`legalTransportUnits`'s own candidates, `legalUseRecall`'s
   candidates, `legalUnassignSupport`'s candidates, `legalDestroyUnits`'s candidates, Surprise
   Assault's `relocateUnitsChoices` grouping, and `legalUseWarpGateRelocation`'s held-unit set. All
   ten switched to `UnitQuery.controllerOf` too, so `legalCommands` and `decide` agree again (per
   `docs/implementation-plan.md §2`'s own "every offered command is accepted and every accepted
   command was offered" property).

   `ComponentLimitQuery.unitsInPlay` and the Combat-deck draw's owner read remain the only two
   reads left on `id().owner()`, exactly as designed — everything else in the engine that asks "is
   this the player's own unit" now reads `controllerOf`.
5. **A production-code null-guard the plan didn't anticipate:** `decidePlaceCombatCardFromDeck`'s
   new mind-control check reads `state.units().get(frontLineUnitId)`, which several pre-existing
   `Command.PlaceCombatCardFromDeck` tests leave unregistered (those fixtures only ever cared about
   the skirmish's own card-placement state, never `state.units()`, since nothing read it before this
   milestone). Rather than retrofit `.unit(...)` calls onto every unrelated pre-existing fixture,
   the read treats a missing unit as "not mind-controlled" (`frontLineUnit != null &&
   frontLineUnit.mindControlledBy().isPresent()`) — harmless for a real reachable game state, where
   a front-line unit's own id always names a real `Unit` (it had to exist to be paired at Step 4).
6. **`Ability.MindControlsOpponentFrontLine`'s own trigger condition is narrower than a first
   reading of the plan's Javadoc draft suggested.** The printed rule (`KEY-BW-260`) names no
   condition on the card-playing side's own front-line unit surviving — unlike `GrantsCollateralDamage`'s
   own "if not destroyed" printed gate — so the implemented branch does **not** check `ownFrontLine`
   at all. It gates on three things only: the *opposing* front-line unit not already destroyed this
   same call (nothing to steal otherwise — can happen if a same-side ability, e.g. Scourge's own
   splash-style secondary destroy, resolved first), the two-token cap
   (`ComponentLimitQuery.mindControlledUnitsInPlay(state, ownController) <
   ComponentLimitQuery.MIND_CONTROL_TOKEN_LIMIT`), and `!UnitQuery.isHero(...)`. No player choice
   either way, so — like `Sacrifice`/`Scourge` — it resolves inline in
   `SkirmishResolutionDecider.resolveEndOfDestroyUnitsThenFinalize`'s own `else if` chain rather than
   pausing.
7. **The original-owner Combat-deck draw** landed in
   `SkirmishArrangementDecider.decidePlaceCombatCardFromDeck` (the plan's own file references
   predate the BW8.3-noted `BattleDecider` split): the skirmish's own front-line unit for `side` is
   read once, up front, and `Event.CombatCardPlacedFromDeck`'s own `player` field — previously
   always `place.player()` — now carries the resolved deck owner (`frontLineUnitId.owner()` when
   mind-controlled, else `place.player()` unchanged). `place.player()` itself still gates legality
   (the controller, unchanged) — only which deck the draw/reshuffle reads from and writes back to
   changed. This is a narrow *semantic* widening of an existing field, not a new one: every
   non-mind-controlled placement (100% of games until BW9 authors a real Mind Control card) sees
   `player` unchanged from today.
8. **`Event.UnitMindControlled(UnitId unit, PlayerId newController)`** added, folded by a new
   `BattleApplier.applyUnitMindControlled` (`unit.withMindControlledBy(Optional.of(newController))`,
   installed via `Applier.withUnits`). Fully public: `RedactedEvent.UnitMindControlled` (new, same
   two fields) and `EventRedactor`'s new case pass both fields through verbatim — no hiding, the
   same treatment `UnitDestroyed` already gets.
9. **Twelve new tests**: four `BattleDeciderTest` `Decider` cases covering the trigger, the
   two-token-cap fizzle, the already-destroyed fizzle, and the original-owner Combat-deck draw; one
   `BattleDeciderTest` `Applier` fold case for `Event.UnitMindControlled`; a new
   `engine.query.UnitQueryTest` (three cases: `controllerOf` with/without a mind controller,
   `isHero`'s BW10 stub); two new `ComponentLimitQueryTest` cases (`mindControlledUnitsInPlay`
   counts by controller; `unitsInPlay` still counts by original owner); one new
   `ConstructionQueryTest` case (area control follows the controller, not the original owner); one
   new `WinQueryTest` case (`isEliminated` treats a mind-controlled unit as its controller's, per
   D5's own explicit `WIN-BG-090` call-out, including rewriting that method's own stale Javadoc,
   which asserted an owner-based read the new behavior makes false). No `Applier` fold test beyond
   the one above was needed for anything else — every other new/changed read is a pure query, tested
   directly.
10. **A new `GameStateBuilder.mindControlledUnit(UnitId, PlanetId, int, PlayerId)` test-fixture
    method** (mirrors `.unit(...)`'s own shape) — needed since the existing builder had no way to
    mint a unit with `mindControlledBy` already set; used by all of the new tests above that need
    one.
11. **No `Catalog`/`CatalogExporter` schema change, no golden-file regeneration** — like BW8.3,
    `MindControlsOpponentFrontLine` is exercised only by a synthetic test reinforcement
    (`GRANTS_MIND_CONTROL_REINFORCEMENT`), no printed card wires it in yet (BW9's own job).
12. **`docs/data/wire-manifest.json` regenerated** (`WireManifestTest`): the new `Event`
    (`UnitMindControlled`) and its `RedactedEvent` mirror needed the committed manifest refreshed —
    no new `Command`/`Rejection` this sub-milestone. `docs/api-reference.md` updated: `Unit`'s own
    record shape and prose (§8.3), the new `Event`/`RedactedEvent` rows and the widened
    `CombatCardPlacedFromDeck` row (§5.9/§6), `PlaceCombatCardFromDeck`'s own command row (§3.7),
    the `Ability` catalog prose (§9.2), and a new BW8.4 status paragraph replacing the old
    "BW8.4…BW14 not yet implemented" line. `RuleCoverageReportTest.IMPLEMENTED_RULES` gained
    `KEY-BW-260` — care was taken to cite `HERO-BW-070` only as plain text, never as the typed
    `RuleId.HERO_BW_070` constant, in every new comment/Javadoc, since the coverage scanner is a
    textual `RuleId\.[A-Z_]+` regex over comments too and BW10, not BW8.4, is the milestone that
    actually implements-and-tests that rule. `CLAUDE.md`'s status bullet is deliberately **not**
    touched here — BW8 as a whole isn't done; that update is BW8.7's own close-out step.
13. **Five more tests from the post-commit audit fix (item 4's addendum)**: `BattleDeciderTest`
    gained `pairSkirmishAcceptsAMindControlledUnitAsItsControllersOwnFrontLine` (Step 4) and
    `assignSupportAcceptsAMindControlledUnitAsItsControllersOwnLeftoverUnit` (Step 5) — the two cases
    the prompting review question named; `DeciderTest` gained
    `destroyUnitByItsMindControllerIsAccepted` (`UNIT-BG-070`, proving the printed rule's own stated
    capacity-release mechanism actually works); and a new `engine.MindControlLegalCommandsTest`
    (mirroring `AssistModuleLegalCommandsTest`'s own "generator surfaces exactly what decide now
    accepts" style) proves `Engine.legalCommands` offers both `Command.PairSkirmish` and `Command
    .DestroyUnit` for a mind-controlled unit, closing the loop on the `LegalCommandGenerator` fix
    too. `ownSupportingUnits`, the Defensive Module swap, Consume's destroy-cost, and the Warp Gate
    roster fix are not separately tested — each is a one-line `id().owner()` → `controllerOf` swap in
    a method a pre-existing test already exercises for the ordinary (non-mind-controlled) case, and
    no BW8.4 test fixture builds a mind-controlled unit through any of those four paths specifically;
    left as a named, tracked gap rather than a false claim of coverage.

`./gradlew clean verify` green (17 new tests); rule coverage BW 43/82 implemented-and-tested (up
from 42/82 after BW8.3).

### BW8.5 — Recharge

1. New `Ability`:
   ```java
   /** {@code RuleId.KEY_BW_270}: while this play-area Technology is active, its owner may return a
     * discarded card matching {@code cardType} to his hand instead of his discard pile — at most
     * once per Action (Execution) Phase, tracked by a depletion token. */
   record GrantsRecharge(CombatCardSlot cardType) implements Ability {}
   ```
   (`CombatCardSlot` — `STANDARD`/`REINFORCEMENT` — reused from `Ability.Cancel`'s own precedent
   rather than a duplicate enum; confirm against the real card text at BW9 whether it needs a
   race/unit-type qualifier too, since F7 only confirms "the same three cards, one per race,
   identical text" without quoting the exact wording.)
2. `HookRegistry`: `Ability.GrantsRecharge -> HookPoint.ON_CARD_DISCARDED`.
3. Dispatch: wherever `ON_CARD_DISCARDED` currently fires (`BattleApplier`'s `SkirmishResolved`
   fold, per `cardsReturningToTechnologyDeck`'s own site), add a second read —
   `Player.playAreaTechnologies` for an active, **not-yet-depleted** `GrantsRecharge` matching the
   discarded card's slot — alongside the existing self-referential `ReturnsToTechnologyDeck` read.
   A card can't have both (nothing in the base or Brood War library grants a card the choice), so
   no ordering rule is needed between them, but note it explicitly in the fold's own Javadoc since
   it's a real (if currently vacuous) interaction to have considered.
4. Per-Action-Phase tracking: `Frame.ExecutionFrame` gains `PSet<CardId> rechargeDepletedThisPhase`
   (or per-player if two players could each hold a copy simultaneously — confirm against F7's "one
   per race" fact, which means at most one player per race, but a 2v2-race-overlap game state is
   never reachable under `SET-BW-*`'s faction-uniqueness rules, so a flat `PSet<CardId>` keyed by
   the granting Technology card's own id is sufficient and simpler than a per-player map). Since
   `Frame.ExecutionFrame` is constructed fresh each Execution Phase and discarded at its end (F7),
   "remove the depletion token at the end of the Action Phase" holds by construction — no explicit
   clearing step needed.

**Rules:** `KEY-BW-270`. **Exit:** a discarded card matching an active Recharge grant returns to
its owner's hand instead of his discard pile, once per Action Phase; a second matching discard in
the same phase discards normally.

#### As implemented — BW8.5

Landed with one real gap in the plan's own reasoning found and fixed *before* the first commit
(caught by the repo owner reviewing the first pass, not by a test), plus the same "verify F7's own
lifetime claim against the real code" correction BW8.2/8.4 each needed for their own inherited
plan assumptions:

1. **The plan's own dispatch design — "add a second read... alongside the existing self-referential
   `ReturnsToTechnologyDeck` read," with no `Command`/pause at all — was wrong, and the first
   implementation pass built exactly that wrong design before it was caught.** Recharge fires at
   most once per Action Phase, so an automatic "recharge the first matching card unconditionally"
   design burns the phase's one use on whatever discards first — even if the owner would rather
   have saved it for a stronger card discarded later, in a different battle, the same phase. That
   scarcity is exactly what makes the printed "may" a real choice, not a costless freebie like
   Recall/Consume (this project's own precedent for an automatic "may"): declining costs nothing,
   and a genuine choice needs a real pause. Corrected to mirror `Command.WithdrawCloakedUnit`/
   `DeclineCloakWithdrawal`'s own accept/decline shape instead — see the redesigned steps below,
   which fully replace the plan's own dispatch/tracking design (steps 2–3 above) rather than
   supplementing it. `SkirmishResolved` never gained a `recharged` field at all in the shipped
   design (an earlier draft of this note said it did; that draft's own commit was corrected before
   landing) — a recharged card leaves its skirmish's `Skirmish.CardPlacement` *before*
   `SkirmishResolved` ever fires, via its own dedicated event, so that event needs no new field.
2. **F7's own claim that `Frame.ExecutionFrame` "is constructed fresh each Execution Phase and
   discarded at its end" is false.** `ExecutionApplier.applyOrderRevealed` and its private
   `withExecutionFrameCurrent` (the turn-advance fold) *both* reconstruct a brand-new
   `Frame.ExecutionFrame` via the 2-arg convenience constructor every time an order is revealed or
   a turn advances to the next player — i.e., potentially several times within one Execution Phase,
   not just once at phase start. A depletion set living directly on this frame with no further
   handling would have been silently wiped the instant a second order was revealed or the turn
   passed to another player — the same "quiet field nobody preserves" failure mode BW8.4's own
   `Unit.mindControlledBy` table was written to catch, just missed here because F7 asserted the
   frame's lifetime without checking it. Fixed by adding `Frame.ExecutionFrame
   .withRechargeDepletedThisPhase` and threading the prior frame's own value through explicitly at
   both reconstruction sites — `Event.ExecutionPhaseBegan`'s own fresh-frame mint (once per round)
   remains the *only* site that actually starts it empty.
3. **`Ability.GrantsRecharge(CombatCardSlot cardType)`** added exactly as planned — a play-area-only
   `Ability` (never `Innate`), reusing `engine.state.CombatCardSlot` per `Ability.Cancel`'s own
   precedent. `HookRegistry` classifies it at `HookPoint.ON_CARD_DISCARDED`, alongside
   `ReturnsToTechnologyDeck`.
4. **`Frame.ExecutionFrame` gained a fifth field, `PSet<CardId> rechargeDepletedThisPhase`** (plus
   a `SerialProxy` update and a 4-arg convenience constructor preserving the pre-BW8.5 shape for
   existing test call sites) — the play-area Technology cards that have already *actually recharged
   a card* this Action Phase (not merely offered the choice — declining spends no token).
5. **`engine.query.ExecutionTurnQuery.currentExecutionFrame(GameState)`** (new): finds the
   `Frame.ExecutionFrame` by scanning `state.flow().stack()` rather than assuming a fixed depth —
   mirrors `SpecialOrderQuery.starOrderTreatedAsSpecial`'s own scan, needed here because a battle
   triggered by a Mobilize order's own Move Units step sits under *both* a `Frame.BattleFrame` and
   a `MobilizeFrame`, not just one frame above the `ExecutionFrame`.
6. **`engine.query.BattleQuery.activeRechargeGrant(state, catalog, owner, slot, alreadyDepleted)`**
   (new): `owner`'s own active, not-yet-depleted `Ability.GrantsRecharge` matching `slot`, scanning
   `Player.playAreaTechnologies()` the same way `playAreaAbilitiesFor` already does, but returning
   the granting `CardId` (not just the ability) since both the pause check and the eventual choice
   resolution need to know exactly which card's own depletion token is at stake.
7. **The real mechanism, replacing the plan's own automatic-swap design: a pause, resolved by two
   new `Command`s.** `SkirmishResolutionDecider.finalizeSkirmish` no longer goes straight to
   splash-evaluation-and-`SkirmishResolved` (renamed `finishSkirmish` for that tail); it first calls
   new `checkRechargeOpportunities`, which checks attacker-then-defender (mirroring
   `resolveEndOfDestroyUnitsThenFinalize`'s own `sidesToProcess` resumption shape) for a card
   matching `BattleQuery.activeRechargeGrant`, and on the first match emits `Event
   .RechargeChoiceAwaited(order, skirmishIndex, side, slot, card, grantingTechnology)` and returns —
   no `SkirmishResolved` yet. New `Command.UseRecharge`/`DeclineRecharge(player, order,
   skirmishIndex)`, resolved by `SkirmishResolutionDecider.decideRechargeChoice` (mirroring
   `decideChooseCollateralDamageTarget`'s own "validate the pending side, then continue" shape,
   reusing `Rejection.NotYourTurn` for the wrong-player case and a new `Rejection
   .NoRechargeChoicePending` for no-pause-at-all): both emit a bare `Event.RechargeChoiceResolved`
   (the same "bare event means declined" shape `Event.CloakWithdrawalResolved` already uses);
   accepting also emits `Event.CardRecharged(order, skirmishIndex, side, slot, card,
   grantingTechnology)`. Either way, resolution continues into `checkRechargeOpportunities` for the
   *other* side (if the resolved side was the attacker) or straight to `finishSkirmish` (if it was
   the defender) — so a decline is never re-offered the same card within this same skirmish, and a
   fresh grant can still pause for the *other* side or a *later* skirmish.
8. **`Event.CardRecharged`'s own `Applier` fold removes the card from its skirmish's `Skirmish
   .CardPlacement` outright** (mirroring `Event.CombatCardCanceled`'s own early-removal precedent
   exactly, switch-on-`slot` included) — so by the time `Event.SkirmishResolved` fires, the card is
   already gone from `placement` and that event's own discard fold needs zero changes from its
   pre-BW8.5 shape. The fold also adds the card to hand and folds the granting card into
   `rechargeDepletedThisPhase` via a new private `BattleApplier.withRechargeDepleted` (the same
   stack-scanning shape as point 5). `Event.RechargeChoiceAwaited`'s own fold installs the new
   `PendingBattleDecision.SkirmishResolution.awaitingRechargeChoice: Optional<BattleSide>` facet;
   `Event.RechargeChoiceResolved`'s fold is a deliberate no-op (a fresh `RechargeChoiceAwaited` for
   the other side, or `SkirmishResolved`'s own full-pending clear, always follows in the same
   `decide` call either way, so nothing needs to explicitly narrow this facet).
9. **`RedactedEvent`/`EventRedactor`** gained the three new events verbatim — fully public, the same
   treatment Collateral Damage's own new events already got (a card recharging to hand is exactly
   as visible as an ordinary discard).
10. **`LegalCommandGenerator`** gained `legalUseRecharges`/`legalDeclineRecharges`, mirroring
    `legalWithdrawCloakedUnits`/`legalDeclineCloakWithdrawals`'s own single-candidate shape exactly.
11. **Nine new tests**, all `BattleDeciderTest` `Decider` cases except two `ApplierTest` fold cases:
    a pause fires on a matching discard (`rechargeAwaitsAChoiceWhenAnActiveGrantMatchesTheDiscardedCard`);
    accepting moves the card to hand and depletes the grant
    (`useRechargeReturnsTheCardToHandAndDepletesTheGrant`); declining discards normally *and* leaves
    the grant available for a later matching discard the same phase
    (`declineRechargeDiscardsNormallyAndLeavesTheGrantAvailableForALaterDiscard` — the test that
    directly proves point 1's correction); a slot mismatch never pauses at all
    (`rechargeIsNeverOfferedWhenTheActiveGrantsSlotDoesNotMatchTheDiscardedCard`); an *accepted*
    recharge is not offered again the same phase
    (`rechargeIsNotOfferedASecondTimeInTheSameActionPhaseOnceItHasActuallyRecharged`); both
    rejections (`useRechargeRejectionsCoverNoPendingChoiceAndTheWrongPlayer`); plus the two
    `ApplierTest` cases proving point 2's fix directly
    (`orderRevealedPreservesRechargeDepletedThisPhase`,
    `executionTurnAdvancedPreservesRechargeDepletedThisPhaseAcrossTheAdvance`). The Recharge
    fixtures needed their own dedicated zero-attack card pair per skirmish (`RECHARGE_ATTACKER
    _CARD`/`RECHARGE_DEFENDER_CARD`, `..._2`) rather than reusing `ZERG_STANDARD_1`/
    `TERRAN_STANDARD_1`: those two real cards' own printed values mutually destroy `ATTACKER_UNIT`/
    `DEFENDER_UNIT`, triggering Splash noise unrelated to what these tests check. A synthetic
    `CardDef.TechnologyCard` fixture (two variants, one per `CombatCardSlot`) stands in for the real
    Recharge card, mirroring `GRANTS_COLLATERAL_DAMAGE_REINFORCEMENT`/
    `GRANTS_MIND_CONTROL_REINFORCEMENT`'s own precedent.
12. **No `Catalog`/`CatalogExporter` schema change, no golden-file regeneration** — like BW8.3/8.4,
    `GrantsRecharge` is exercised only by the synthetic fixture above, no real catalog data changed.
13. **`docs/data/wire-manifest.json` regenerated** (`WireManifestTest`): the two new `Command`s,
    three new `RedactedEvent`s, and the new `Rejection` all needed the committed manifest refreshed.
    `docs/api-reference.md` updated: the new `Command`/`Event`/`Rejection`/pending-facet rows,
    `Frame.ExecutionFrame`'s own row, the `Ability` catalog prose, and a new BW8.5 status paragraph
    replacing the old "BW8.5…BW14 not yet implemented" line. `RuleCoverageReportTest
    .IMPLEMENTED_RULES` gained `KEY-BW-270`. `CLAUDE.md`'s status bullet is deliberately **not**
    touched here — BW8 as a whole isn't done; that update is BW8.7's own close-out step.

`./gradlew clean verify` green (nine new tests); rule coverage BW 44/82 implemented-and-tested (up
from 43/82 after BW8.4).

### BW8.6 — Supporting `Ability` infrastructure for BW9/BW10 (F12, F13)

1. **F13 — the opponent-must-destroy `Ability`.** New variant, closest in shape to
   `Ability.Splash`'s casualty choice but opponent-facing rather than a battle-wide accumulator:
   ```java
   /** Four printed cards' shared shape: at a card-specified timing, the ability owner's opponent
     * must choose and destroy one of his own units in the battle matching {@code predicate}. */
   record ForcesOpponentToDestroyMatchingUnit(UnitPredicate predicate) implements Ability {}
   ```
   `predicate` needs to express at least three different printed conditions (Leg
   Enhancements' cost comparison against the caster's own Zealot count, Charon Boosters' "flying
   units participating," Feedback's "assist units in the skirmish") — likely its own small sealed
   type rather than reusing `UnitIconSet`, since none of these are a fixed enumerated unit list.
   Defer the predicate's exact shape to BW9/BW10, when the four real cards pin down what it must
   express; BW8 only needs to prove the choose-and-destroy mechanism itself (reusing
   `SpawnBroodling`/Collateral Damage's own pause-and-`Command`-resolve shape) against a synthetic
   catalog fixture, the same way BW6/BW7 proved their own mechanisms before the real card library
   existed.
2. **F12 — hand-limit overlay.** Extend `EventCardTurnQuery.combatCardHandLimit` (`:169`) with a
   second bonus term reading `Player.playAreaTechnologies` for an
   `Ability.IncreasesCombatCardHandLimit(int amount)` grant (new, small — lives in
   `TechnologyOutcome.PermanentPlayAreaEffect.abilities` alongside `GrantsRecharge` on the same
   three cards), summed the same way the existing Strategy-card bonus already is. No new query
   class — this is a two-line change to an existing method plus the new `Ability` variant.

**Rules:** none of BW8's own — this is infrastructure BW9 (F13's four cards) and BW9's technology
trio (F12/F7's Recharge cards) will cite once authored. **Exit:** both `Ability` variants exist and
have a synthetic-fixture `Decider`/`Applier` test proving the mechanism, independent of any real
card.

#### As implemented — BW8.6

Landed close to the plan above, with the predicate/hook-point shape settled more concretely than the
plan's own draft, plus one mechanism correction found while writing the first test:

1. **F13's `UnitPredicate`** landed as its own new top-level sealed type, `engine.catalog
   .UnitPredicate` (not nested in `Ability`, mirroring `UnitIconSet`'s own top-level placement) —
   `matches(UnitDefId)`, one shipped variant, `Any` (matches every type). The plan's own "likely its
   own small sealed type rather than reusing `UnitIconSet`" call was confirmed correct: none of the
   four real cards' printed conditions (a cost comparison against the caster's own Zealot count,
   "flying units participating," "assist units in the skirmish," a bare ground-unit restriction) are
   expressible as a fixed enumerated unit list, and several need battle/game-state context a pure
   `matches(UnitDefId)` signature can't carry — left as a named, tracked gap for whichever of BW9/BW10
   authors the first real card, rather than guessing the eventual signature now.
2. **`Ability.ForcesOpponentToDestroyMatchingUnit(UnitPredicate predicate)`** added exactly as
   planned, classified at `HookPoint.END_OF_DESTROY_UNITS` for this sub-milestone's own mechanism
   proof (the plan's own "BW9/BW10's four real cards may need reclassifying once their own printed
   timings are known" caveat carried into its Javadoc verbatim). Its trigger condition mirrors Mind
   Control's own shape, not Collateral Damage's: the printed text (per `docs/brood-war-plan.md`
   line 581's F13 excerpt) names no condition on the ability owner's own front-line unit surviving,
   so the branch in `SkirmishResolutionDecider.resolveEndOfDestroyUnitsThenFinalize` checks only
   whether the recomputed candidate set is nonempty.
3. **The candidate set is genuinely battle-wide**, per the plan's own framing ("one of his own units
   in the battle") — a new `forcedDestroyCandidates(state, catalog, frame, opposingController,
   ability, destroyed)` reads `engine.query.BattleQuery.unitsInContestedArea(state, frame,
   opposingController)` (already `UnitQuery.controllerOf`-aware, so a mind-controlled unit counts for
   its controller here too) rather than `Skirmish.supportingUnits()`/front-line pool the way
   `spawnBroodlingCandidates` does. This is the one property every new test is built to exercise
   directly — a reserve unit belonging to no skirmish at all is still a legal candidate.
4. **New pending facet, `PendingBattleDecision.SkirmishResolution
   .awaitingForcedDestroyChoice: Optional<BattleSide>`**, kept separate from
   `awaitingEndOfDestroyChoice` for the same reason Collateral Damage's own facet was (BW8.3): a
   genuinely different candidate set, this time battle-wide rather than skirmish-scoped. Full
   `with…`/`hasOutstanding()`/`SerialProxy` plumbing added alongside the other six facets.
5. **`Command.ChooseForcedDestroyTarget(player, order, skirmishIndex, target: UnitId)`**, **`Event
   .ForcedDestroyChoiceAwaited(order, skirmishIndex, abilityOwner: BattleSide)`**, and
   **`Rejection.NoForcedDestroyChoicePending(rule)`** added, all mirroring
   `ChooseEndOfDestroyUnitsCasualty`'s own shapes one-for-one. The ineligible-target rejection
   deliberately does **not** get a new variant: `Rejection.UnitNotAnEligibleCasualty(UnitId target,
   RuleId rule)` is reused as-is (its Javadoc widened to name both commands) — the payload shape is
   identical, only the recomputation behind it differs, the same "same shape, different
   recomputation" reuse `CollateralDamageChoiceNotEligible` deliberately did **not** get away with
   (there the payload type itself differed).
6. **No new `RuleId`, as scoped** — every `Rejection`/rejection-adjacent construction in the new
   `decideChooseForcedDestroyTarget` cites the existing `RuleId.BTL_BG_210` ("Combat card timing: a
   card whose effect specifies a timing... is resolved at that time"), the same generic timing rule
   `ChooseEndOfDestroyUnitsCasualty`'s own rejections already cite — an honest citation (F13's
   ability genuinely is one more instance of that general rule), not a new implemented-rule claim;
   confirmed the rule-coverage dashboard stayed at BW 44/82 before and after this sub-milestone.
7. **F12's `Ability.IncreasesCombatCardHandLimit(int amount)`** added exactly as planned — play-area
   only, never `Innate`. `EventCardTurnQuery.combatCardHandLimit` gained a second bonus term reading
   `BattleQuery.playAreaAbilitiesFor(state, catalog, player)` (reused rather than a fresh
   `Player.playAreaTechnologies` scan — it already pools play-area-technology abilities the same way
   `activeRechargeGrant` needs, so this was a genuine two-line change, not a new query). **One new
   `HookPoint` constant, `MODIFIES_COMBAT_CARD_HAND_LIMIT`**, added for `HookRegistry`'s own
   exhaustive-switch requirement — not a plan-text item, but unavoidable: every `Ability` variant
   needs a classification, and none of the eleven existing points describe an outside-battle,
   Regrouping-phase-only timing. Like `GrantsRecharge`'s own `ON_CARD_DISCARDED`, nothing actually
   dispatches through `HookRegistry.at(HookPoint.MODIFIES_COMBAT_CARD_HAND_LIMIT, …)` — the
   classification exists for exhaustiveness/documentation only, the read is direct.
8. **A mechanism correction found while writing the first `Decider` test, not a design deviation
   from the plan's own text — an omission the plan's brevity left implicit.** The very first test
   attempt used `Command.ChooseForcedDestroyTarget` against a single-skirmish fixture and got a
   longer-than-expected event list: resolving the battle's *last* skirmish through any successful
   `Decider.decide` call — not just `Command.ResolveSkirmish` — reruns `Decider`'s own top-level
   `runAutoTransitions` cascade (`BattleDecider.autoTransition`), the same mechanism BW8.2's own
   "As implemented" note already flagged for `Command.ResolveSkirmish` specifically. Every new test
   that resolves a candidate now either (a) keeps a second, untouched skirmish open (the same
   "stillOpen" shape BW8.2/8.3/8.4 already established) so the auto-transition finds unfinished work
   and stops, or (b) asserts by `noneMatch` on the one event type under test rather than an exact
   list, when the fixture's own emptiness condition (a mutual real-card destruction) makes a
   "stillOpen" second skirmish impossible to combine with a genuinely empty battle-wide candidate set
   (see point 3 — a live unit in *any* untouched skirmish is itself always a valid battle-wide
   candidate, so the two techniques are mutually exclusive for this one ability, unlike Collateral
   Damage's own area-level, not unit-based, candidates).
9. **Nine new tests**: two `BattleDeciderTest` `Decider` cases for the trigger
   (`forcedDestroyAwaitsAChoiceScopedToTheWholeBattleNotJustTheSkirmish`, proving the battle-wide
   read directly with an off-skirmish reserve unit) and the fizzle
   (`forcedDestroyDoesNotTriggerWhenTheOpponentHasNoUnitsInTheContestedArea`); one resolution case
   (`chooseForcedDestroyTargetDestroysABattleWideReserveUnitNotInTheSkirmishItself`); three rejection
   cases (no choice pending, the ability owner's own attempt, a target outside the candidate set);
   one `Applier` fold case (`applyForcedDestroyChoiceAwaitedInstallsThePendingFacet`); one
   `EventCardTurnQueryTest` case for F12 proving the technology bonus sums correctly alongside the
   printed base for the holder and leaves a non-holder untouched; and a new dedicated serialization
   round-trip test, `battleFrameWithAPendingForcedDestroyChoiceRoundTripsThroughSerialization`
   (`GameStateSerializationTest`, mirroring `battleFrameWithAPendingEndOfDestroyUnitsChoice…`'s own
   single-facet shape) — added because the existing "every facet populated" round-trip test
   (`battleFrameWithASkirmishResolutionHavingEveryFacetPopulatedRoundTripsThroughSerialization`) was
   found, while reviewing where to add coverage, to already predate BW8.3/BW8.5's own facets and was
   left as-is rather than retrofitted (out of this sub-milestone's own scope — flagged here as a
   pre-existing gap, not fixed).
10. **No `Catalog`/`CatalogExporter` schema change, no golden-file regeneration** — like BW8.3/8.4/8.5,
    both new `Ability` variants are exercised only by synthetic test fixtures
    (`FORCES_DESTROY_REINFORCEMENT` in `BattleDeciderTest`, `GRANTS_HAND_LIMIT_TECH` in
    `EventCardTurnQueryTest`), no real card wires either in yet (BW9's own job).
11. **`docs/data/wire-manifest.json` regenerated** (`WireManifestTest`): the new `Command`
    (`ChooseForcedDestroyTarget`), one new `RedactedEvent` (`ForcedDestroyChoiceAwaited`), and one new
    `Rejection` (`NoForcedDestroyChoicePending`) needed the committed manifest refreshed.
    `docs/api-reference.md` updated: the new `Command`/`Event`/`Rejection` rows, the widened
    `UnitNotAnEligibleCasualty` reuse note, `PendingBattleDecision.SkirmishResolution`'s own row, the
    `Ability` catalog prose, and a new BW8.6 status paragraph replacing the old "the rest of the
    expansion... is not yet implemented" lead-in. `CLAUDE.md`'s status bullet is deliberately **not**
    touched here — BW8 as a whole isn't done; that update is BW8.7's own close-out step.

`./gradlew clean verify` green (nine new tests); rule coverage BW 44/82 implemented-and-tested,
unchanged from BW8.5 — this sub-milestone cites no new rule ID, exactly as scoped.

### BW8.7 — Verify, review, close-out

Clean `./gradlew verify`; a standing-conventions self-review (rule-ID citations, purity, the BG/BW
no-op proof — a base-game ruleset game must be unable to reach Mind Control's state at all, since
`Unit.mindControlledBy` stays `Optional.empty()` forever without a Brood War-only card to set it);
`docs/api-reference.md` updated for the new `Command`/`Event`/`Rejection` shapes, the `Unit`/
`Skirmish`/`Frame.ExecutionFrame` shape changes, and the `Ability`/`Catalog` schema notes; the
`CLAUDE.md` status bullet.

#### As implemented — BW8.7

`./gradlew verify` was already clean going in (all six BW8.1–8.6 sub-milestones land with a green
build). The self-review found two real, concrete gaps — not the general sweep of a first review —
each fixed here:

1. **`RuleId.BTL_BW_205` was never cited as a typed constant**, anywhere in `src/main`/`src/test`,
   despite the rule being fully implemented: `SkirmishResolutionDecider
   .resolveEndOfDestroyUnitsThenFinalize` is exactly `BTL-BW-205`'s own sub-step (c) placement of
   Sacrifice/Collateral Damage (Resolve Skirmishes) and Mind Control (end of Destroy Units), and its
   Javadoc already named the rule by its bare dashed string, but the coverage scanner
   (`RuleCoverageReport`'s `RuleId\.([A-Z][A-Z0-9_]*)` token match) only counts the typed form. Fixed
   by citing `{@code RuleId.BTL_BW_205}` in that method's own Javadoc (implemented) and in each of
   the three BW8.2/8.3/8.4 `BattleDeciderTest` cases that already proves that timing
   (`sacrificeSelfDestructsAPrintedInfestedTerranFrontLineRegardlessOfOpponentsFinalAttack`,
   `collateralDamageAwaitsAChoiceWhenAnEnemyBaseIsPresent`,
   `mindControlStealsTheOpposingFrontLineUnitAtEndOfDestroyUnits`) — tested, not just implemented.
   `RuleCoverageReportTest.IMPLEMENTED_RULES` gained `BTL-BW-205`; the dashboard moved 44/82→45/82.
2. **Two new state shapes had no dedicated serialization round-trip test**, the one standing
   convention BW8.1–8.6 each otherwise followed without exception —
   `Unit.mindControlledBy` and `Frame.ExecutionFrame.rechargeDepletedThisPhase` were each proven by
   an `Applier`/`Decider` test but not by `GameStateSerializationTest`'s own "one test per new state
   shape" pattern (`unitIdOwnerRoundTripsThroughSerialization`,
   `executionFrameWithStarTreatedAsSpecialRoundTripsThroughSerialization`, etc.). Fixed by adding
   `mindControlledUnitRoundTripsThroughSerialization` (via `GameStateBuilder.mindControlledUnit`,
   already built for BW8.4's own decider tests) and
   `executionFrameWithRechargeDepletedThisPhaseRoundTripsThroughSerialization`, mirroring the
   existing fixtures' own style exactly.

The BG/BW no-op proof itself needed no new test: `MindControlsOpponentFrontLine` is a card-granted
`Ability` (never `Ability.Innate`) and — confirmed by `grep -rn
"MindControlsOpponentFrontLine" src/main/java/engine/catalog` — no real `Catalog`/`CatalogFixtures`
entry (only `BattleDeciderTest`'s own synthetic test fixture) grants it under either `Ruleset`
today. `Unit.mindControlledBy` is therefore unreachable in every actual game right now, base game
or Brood War, by construction (no producer exists yet) rather than by a `Ruleset` gate — exactly
what BW9's real Mind Control card authoring is expected to close, at which point the card's own
`ComponentAvailability.BROOD_WAR_ONLY` (via `CatalogAvailabilityQuery`, Decision D2a) becomes the
mechanism that keeps a base-game deck from ever drawing it.

`docs/api-reference.md` gained a **"BW8 is complete"** closing paragraph (mirroring BW7's own) and
`CLAUDE.md`'s Brood War status list gained a BW8 bullet. Rule-ID coverage: **BW1–BW8 done, 45/82
Brood War rule IDs implemented and tested** (290/351 overall).

---

## Mind Control: code design

This is BW8's one core-invariant change (D5), so it gets its own section rather than living only
in the sub-milestone list above.

### Why `Unit.mindControlledBy`, not a separate token entity

Brood War already has a precedent for "a token that marks a state change on an existing entity"
in `GuardToken` (BW6) — but a guard token has independent existence: its own id, its own area, a
`Command.DiscardGuardToken` that consumes it for a combat bonus, state that outlives the unit it
was placed near. A mind control token has none of that. Every fact about it — which unit, whose
control, whether it's still in effect — is fully described by "this one unit's controller differs
from its owner," and it disappears the instant the unit does, with no separate lifecycle of its
own. `A15`'s "2 mind control tokens per Protoss faction" is a physical-component-supply fact, the
same category `ComponentLimitQuery` already tracks for bases/transports/modules — a *derived
count* (how many units currently have `mindControlledBy == Optional.of(this player)`), never a
tracked pool. So `Unit` gains one field; no new entity, no new id type, no new `GameState` map.

### The field, and the constructor-compatibility trap

```java
public record Unit(UnitId id, UnitLocation location, Optional<PlayerId> mindControlledBy)
        implements Serializable {

    /** {@code mindControlledBy} starts empty — every existing 2-arg call site keeps compiling. */
    public Unit(UnitId id, UnitLocation location) {
        this(id, location, Optional.empty());
    }

    /** {@code mindControlledBy} starts empty — every existing 3-arg call site keeps compiling. */
    public Unit(UnitId id, PlanetId planet, int areaIndex) {
        this(id, new UnitLocation.InArea(planet, areaIndex), Optional.empty());
    }

    public Optional<UnitLocation.InArea> inArea() { /* unchanged */ }

    /** {@code this} with {@code location} replaced — {@code mindControlledBy} carried over verbatim. */
    public Unit withLocation(UnitLocation newLocation) {
        return new Unit(id, newLocation, mindControlledBy);
    }
}
```

Keeping both existing constructors as defaulting overloads means every current call site — every
test fixture, `SetupApplier`, `BuildApplier`, `RegroupingApplier`'s Event-card unit grants — needs
**zero changes**: they're all minting brand-new units that were never mind-controlled, so
`Optional.empty()` is exactly correct there, and the compiler doesn't force a decision at sites
that have nothing to decide.

The trap is the *other* kind of call site: reconstructing an **existing** unit at a new location.
`grep -n "new Unit(" src/main/java/engine` turns up exactly eight call sites; three of them
relocate a pre-existing unit rather than minting one:

| Site | What it does | Must preserve `mindControlledBy`? |
|---|---|---|
| `MobilizeApplier.applyUnitMoved:41` | The **single shared** relocation fold behind `Event.UnitMoved` — ordinary Move, Transport, retreat, Recall, cloak-withdrawal repositioning all route through this one applier | **Yes** — this is the highest-traffic site by far |
| `LeadershipApplier.applyUnitsRelocatedByWarpGate:135` | Warp Gate's end-of-Regrouping relocation | **Yes** |
| `LeadershipApplier.applyUnitsMovedFromLeadershipCard:171` | Covert Operations/Conclave Fleet moving a unit from a card onto the board | **Yes** |
| `LeadershipApplier.applyUnitsMintedOnLeadershipCard:154` | Mints a **new** unit held on a card | No — genuinely new |
| `LeadershipApplier.applyUnitBuiltOntoLeadershipCard:204` | Mints a **new** built unit onto a card | No — genuinely new |
| `RegroupingApplier.applyUnitsGrantedByEventCard:207` | Mints **new** units from an Event-card gift | No — genuinely new |
| `BuildApplier.applyUnitBuilt:90` | Mints a **new** built unit | No — genuinely new |
| `SetupApplier` (starting forces):254 | Mints **new** units at Setup | No — genuinely new |

Before this milestone every one of these was correct by accident, because `mindControlledBy`
didn't exist yet. Once it does, the three "Yes" rows must switch from `new Unit(unit.id(), ...)`
to `unit.withLocation(...)` — otherwise `MobilizeApplier.applyUnitMoved` silently clears a mind
control token the instant its holder is moved, which is exactly the "quiet field nobody preserves"
failure mode `docs/brood-war-plan.md`'s own D11 Javadoc already warns about (and would be an easy
miss without walking every `new Unit(` call site explicitly, which is why this table exists rather
than a general "remember to preserve it" instruction). The five "No" rows are left as plain
constructor calls — correct as-is, and a reviewer diffing this milestone should see them
untouched, not needlessly converted.

### `UnitQuery.controllerOf`, and the full audit

```java
package engine.query;

/** {@code docs/brood-war-plan.md} §3 Decision D5: the one reading every control-flavored rule uses. */
public final class UnitQuery {
    private UnitQuery() {}

    public static PlayerId controllerOf(Unit unit) {
        return unit.mindControlledBy().orElse(unit.id().owner());
    }
}
```

The owner's own framing settles the scope question directly: Mind Control reads as full control,
"as if it was the owner's own unit," with no carve-out — so the audit is **every** site that
currently reads `unit.id().owner()` to answer "is this the player's own unit" for a
command/movement/battle/area-control purpose switches to `controllerOf`. The only reads that stay
on `id().owner()` are the two the rule's own printed text requires to stay on the *original*
owner:

- **`ComponentLimitQuery.unitsInPlay`/`unitComponentLimit`** — physical box-component supply.
  `UNIT-BG-050` counts a faction's own figures regardless of who currently commands them; a
  mind-controlled unit doesn't stop being the original owner's physical token.
- **Mind Control's own "original owner's Combat deck" draw** — the printed exception the rule
  itself carves out (see below). Every other combat-card mechanic (hand limit, discard, deck
  reshuffle) still belongs to whoever's deck it physically is, which is `id().owner()` by
  definition — this isn't really a carve-out from `controllerOf`, it's simply never asking the
  control question in the first place.

Every other site switches. The full table, by file:

| File / method | Rule | What changes |
|---|---|---|
| `ConstructionQuery.isEnemyArea` | `CORE-BG-030` | The units loop's owner-filter |
| `ConstructionQuery.ownUnitCountInAreaExcluding` | `CORE-BG-040`/`UNIT-BG-010`/`MOB-BG-090` | Owner-filter → controller-filter |
| `ConstructionQuery.assistModuleDiscount` | `MOD-BW-130` | The `hasAssistUnit` owner-filter |
| `ConstructionQuery.hasEnemyUnitInArea` | `MOB-BG-010` | Owner-filter |
| `ConstructionQuery.enemyEngagementArea` | `MOB-BG-060` | The outer owner-equality check |
| `ConstructionQuery.otherControllerInArea` | `CORE-BG-030`/`MOB-BG-060` | The units branch's owner read |
| `ConstructionQuery.hasFriendlyUnitInArea` | `BLD-BG-120` | Owner-filter |
| `RegroupingQuery.hasEnemyUnitInArea` | `REGR-BG-020` (named explicitly in D5) | Owner-filter |
| `RegroupingQuery.hasFriendlyPresenceInArea` | (`INST-BW-030`'s own dependency) | Owner-filter |
| `WinQuery.isEliminated` | `WIN-BG-090` (named explicitly in D5) | The `units()` owner-filter — **and its own Javadoc**, which currently asserts the opposite (see below) |
| `BattleQuery.unitsInContestedArea` | `CBT-BG-040` | The `controller` param's own filter — this is the site that actually makes a mind-controlled unit fight for its new side |
| `MobilizeDecider.decideMoveUnit` | `MOB-BG-030` | The `UnitNotOwnedByPlayer` ownership gate |
| `MobilizeDecider.decideTransportUnit` | `MOB-BG-040` | Same gate |
| `MobilizeDecider.decideUseRecall` | `KEY-BG-130` | Same gate, for Recall's named unit |
| `DefendDecider`'s Move/Transport gates | `DEF-BW-*` (mirrors `MobilizeDecider`) | Same gate, twice |
| `LeadershipDecider.decideUseWarpGateRelocation` | `REGR-BG-190` | The `inWarpGateArea` owner-filter |
| `EventCardDecider`'s `RelocatesUpToNUnitsToAnyPlanet` handler | `REGR-BG-140` | The per-unit ownership gate |
| `BuildDecider.validateDestroyCost` | `BLG-BG-090` | The destroy-cost ownership gate — **confirmed in scope**, see below |

`WinQuery.isEliminated`'s existing Javadoc (`:41`–`52`) currently reads: "via the plain `units()`
owner filter below, since `UnitLocation` never gates this method at all." That sentence is about
D11 (off-board units still count), not about controller — it happens to also assert the read is
owner-based, which this milestone makes false. The Javadoc needs rewriting alongside the code:
under Mind Control, a player who has lost every unit and base of his own, but currently controls
someone else's mind-controlled figures, is *not* eliminated (he has forces on the board, exactly
as `WIN-BG-090`'s "no bases and no units" reads once "his units" means "units he controls"), and
the player who lost the figures *to* Mind Control is one step closer to elimination for having
fewer of his own. This is the direct, intended consequence of "treats the figure as his own" and
is exactly why D5 named `WIN-BG-090` explicitly rather than leaving it to a general sweep.

`BuildDecider.validateDestroyCost` (`BLG-BG-090`, tech-required-unit build costs — "destroy one of
your own existing units of type X") was the one genuinely arguable row before this discussion:
unlike an area-control or movement rule, a build cost reads like it might mean "your own permanent
stockpile," closer to `ComponentLimitQuery`'s physical-piece framing. Settled per the owner's own
reading above — Mind Control is full control with no carve-out, so a mind-controlled unit is a
legal destroy-cost payment too. This makes the rule genuinely uniform: **every** "your own unit"
read in the entire ruleset is `controllerOf`, with the sole two exceptions being physical-component
counting and Mind Control's own printed deck-draw text — both textually mandated, not judgment
calls.

### The two-unit cap, and what happens when it's already full

```java
// ComponentLimitQuery, alongside guardTokensInPlay's identical "derived count, no stored pool" shape
/** {@code KEY-BW-260}: {@code controller}'s live count of units he currently mind-controls — a
  * derived scan, mirroring every other {@code *InPlay} count in this class. */
public static int mindControlledUnitsInPlay(GameState state, PlayerId controller) {
    return (int) state.units().values().stream()
            .filter(u -> u.mindControlledBy().equals(Optional.of(controller)))
            .count();
}

public static final int MIND_CONTROL_TOKEN_LIMIT = 2; // A9/A15: Protoss-specific, not race-wide
```

`A9` settles that this is the card's own printed cap, not a `Ruleset`-wide rule, so it belongs next
to the ability's own trigger check, not in a generic per-player limit anywhere else. When the
`Ability.MindControlsOpponentFrontLine` branch in `resolveEndOfDestroyUnitsThenFinalize` fires,
compute `mindControlledUnitsInPlay(state, ownController)` first: at `MIND_CONTROL_TOKEN_LIMIT`
already, the ability simply does not trigger — no event, no error, no refusal (there's no command
being refused; this is an automatic end-of-step effect, not a player action). This mirrors
Collateral Damage's own "if not destroyed" gate: a printed condition on whether the effect happens
at all, not a legality check on a command. The only stated way to free capacity is the card's own
"may voluntarily destroy units under its control" clause (an ordinary destroy-your-own-unit
command, already legal today since `controllerOf` now includes mind-controlled units) — there is no
rule anywhere about a mind-controlled unit reverting to its original owner, so `mindControlledBy`
is sticky until the unit is destroyed.

### The original-owner Combat-deck draw

`KEY-BW-260`'s own text: "in battle a mind-controlled unit uses the top card of its **original**
owner's Combat deck." Read literally, this isn't "the controller picks from his own hand as
usual" — a Protoss controller holding a mind-controlled Zergling has no card in his own Protoss
deck whose icon even matches a Zergling, so the rule routes around hand-based placement entirely
and draws directly from the *other* player's deck instead. That is exactly the shape
`BattleDecider.decidePlaceCombatCardFromDeck` (`:1047`–`1100`) already implements for a different
trigger (a Cancel replacement): draw from `state.players().get(<deck owner>).combatCardDrawPile()`,
cascade past reinforcement cards, reshuffle from discard on an empty draw pile,
`Rejection.NoStandardCombatCardRemaining` if none exist anywhere.

The needed change is narrow: when the skirmish's own front-line unit for a side is
mind-controlled, `PlaceCombatCardFromDeck`'s deck-owner parameter becomes
`frontLineUnit.id().owner()` instead of `place.player()` — i.e. the same mechanism, sourced from a
different player's deck for that one skirmish. `place.player()` (the command issuer) stays the
controller, since it's still the controller's own turn to place a card in his own skirmish; only
*which deck it's drawn from* changes. This needs its own `Decider` test asserting a mind-controlled
unit's card comes from the original owner's `combatCardDrawPile`/`discardPile`, not the
controller's.

### `HERO-BW-070` immunity — asserted, not enforced, this milestone

No unit can be a hero yet (`HERO-BW-*` is entirely BW10 scope — no marker field exists on `Unit`
today). BW8 still needs the trigger site to have a place for the check to live, so the
`MindControlsOpponentFrontLine` branch's eligibility test is written as a named boolean — e.g. `!
isHero(state, opposingFrontLine)` — backed by a `UnitQuery`/`BattleQuery` method that returns
`false` unconditionally until BW10 gives it a real field to read. This is deliberately *not* a
speculative stub with no consumer: the consumer (this trigger site) exists now, cites
`RuleId.HERO_BW_070` in its own rejection/gate, and has a test asserting "an ordinary unit can be
mind-controlled" — BW10 then only has to change what `isHero` reads, not add a new call site to an
ability that predates heroes.

### Known gap this milestone deliberately does not close

`Catalog.broodWarUnitOverlays()` (Protoss Archon's own stat revision — cost, and whatever else
`bw_replaced_units.csv` restates) stays unconsumed at every one of its ~30 other read sites
(`BuildDecider`'s cost lookups, `CombatValueRules`'s value computation, etc.). BW8 wires
`UnitDefQuery.of` into exactly the one site Sacrifice needs (`activeAbilitiesFor`'s ability
pooling) because Scourge's own overlay changes *only* its ability list — every other field is
identical to its base entry, so no other site's behavior is actually wrong for Scourge today.
Archon's overlay is a different, larger fact: its cost and possibly other stats genuinely differ,
and nothing exercises an Archon under a Brood War ruleset until BW9 authors *Summon Archon and Dark
Archon* (the only way to build one). Auditing all ~30 sites now, for a unit no BW8 test can even
build yet, is exactly the kind of work-not-yet-evidenced-by-a-real-consumer this project's own
conventions warn against. **BW9 owns closing this gap** when it authors that Technology card and
needs an Archon's Brood War stats to be correct for the first time — flagged here so it isn't
silently rediscovered as a surprise regression later.

## Design decisions settled by the repo owner

- **Mind Control reads as full control, uniformly, with no per-rule carve-out.** Every "your own
  unit" check in the ruleset — including `BLG-BG-090`'s build-cost destruction — accepts a
  mind-controlled unit. The only two exceptions (`ComponentLimitQuery`'s physical-piece counts, and
  Mind Control's own "original owner's Combat deck" draw) are textually mandated by the printed
  rules themselves, not judgment calls.
- **Sacrifice's vehicle is `Ability.Innate`**, matching Cloaking's own precedent, chosen so F17's
  future per-instance override (Sarah Kerrigan) has one existing pooling seam to hook into instead
  of a second bespoke mechanism.
- **The Brood War unit-stat overlay accessor (`UnitDefQuery.of`) is wired narrowly** — Sacrifice's
  one real read site — not swept across all ~30 `catalog.units().get(...)` call sites. Archon's own
  overlay stays a named, tracked gap owned by BW9.

## Exit criterion (from `docs/brood-war-plan.md`, unchanged)

Each keyword has a `Decider` test per branch and an `Applier` fold test; a mind-controlled unit is
proven to count for its controller in area control and for its owner in component limits, and to
draw from its owner's deck.
