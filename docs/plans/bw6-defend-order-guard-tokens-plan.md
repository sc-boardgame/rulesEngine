# BW6 — The Defend order & guard tokens

Working plan for `docs/brood-war-plan.md`'s BW6 (§6). Landed in one solo-mode session (see
`docs/workflow.md`), not split into numbered sub-milestone commits the way BW3–BW5 were — the
milestone's own scope (one new command family, one new entity) stayed small enough to plan,
implement, test, and verify in a single pass.

## Scope recap (see brood-war-plan.md for full rule text)

- `Command.UseDefendOrder` (Decision D7): a Planning-Phase placement that spends one of the
  player's four order turns and resolves immediately — the `PLAN-BW-055` stacking exception, and
  the owner-confirmed interpretation that it still counts toward `PLAN-BG-010`'s four-order
  budget.
- `DEF-BW-030`'s embedded Move Units step (F6's surgery): making the Mobilize movement machinery
  reachable outside an `ExecutionFrame`.
- `GuardToken` entity (12 in the box), `DEF-BW-070`'s loss-of-control discard, and
  `BTL-BW-035`/`DEF-BW-060`'s +2-health start-of-battle option riding `BattleFrame.battleWideBonus`
  (F9).

**Rules:** `DEF-BW-010`…`070`, `PLAN-BW-055`, `BTL-BW-035`. All nine `RuleId` constants already
existed in the generated registry — no `RuleId`/`docs/rules.md` regeneration needed, beyond the
`DEF-BW-070` adopted-interpretation note this milestone added.

## Design decisions made while implementing

**F6's surgery, resolved:** rather than growing `Frame.MobilizeFrame` an explicit owner field (the
plan's other option), the Defend order got its own sibling frame, `Frame.DefendFrame(PlanetId
planet, int areaIndex, PSet<UnitId> movedThisOrder)`, pushed directly above `Frame.PlanningFrame`
instead of an `ExecutionFrame`. Two reasons this beat widening `MobilizeFrame`:

1. A Defend order never has an `OrderId` (Decision D7) — `MobilizeFrame.order()` would have had to
   become `Optional<OrderId>`, a wire-shape change to an already-heavily-tested base-game frame,
   for a fact only the Defend branch needs.
2. Defend's own movement is genuinely narrower than an ordinary Mobilize order's (confined to one
   area, no Recall/Liftoff reachable, no Resolve Battle sub-step) — a distinct frame type makes
   those differences structural rather than runtime-conditional on a shared shape.

The actual code reuse F6 asked for happened one level down: `MobilizeDecider.decideDestination`
(the shared `MoveUnit`/`TransportUnit` legality — area bounds, `AreaRestrictionQuery`, the
friendly/enemy-area unit-limit math) was widened from taking a concrete `Frame.MobilizeFrame` to
taking its two relevant fields (`PlanetId planet, PSet<UnitId> movedThisOrder`) directly, so both
`MobilizeFrame`- and `DefendFrame`-backed callers share one implementation. `DefendDecider`'s own
`decideMoveUnitForDefend`/`decideTransportUnitForDefend` call it with the frame's own `areaIndex`
as a fixed destination (no destination parameter on `Command.MoveUnitForDefend`/
`TransportUnitForDefend` at all, since `DEF-BW-030` never allows landing anywhere else).

**"Whose turn" with no `order`/`player` field on `DefendFrame`:** mirrors how `MobilizeFrame`
already reads its owner off the enclosing `ExecutionFrame.current` rather than storing it — a
`DefendFrame` reads it off the enclosing `Frame.PlanningFrame.pending().get(0)`. This only works
because `Command.UseDefendOrder`'s own `decide` deliberately does **not** touch `pending` — the
whole point of `PLAN-BW-055`'s adopted interpretation (see below) is that the acting player stays
at the head of the placement cycle for the entire Defend sequence, so `pending.get(0)` is a valid,
stable "whose turn" read for as long as the `DefendFrame` stays open.

**`PLAN-BW-055` adopted interpretation, made concrete:** a Defend order "spends a placement turn
but is never an `Order` entity" cashes out as: `Command.UseDefendOrder` pushes `Frame.DefendFrame`
without draining `Frame.PlanningFrame.pending`; only `Command.PassDefendMoveUnits` — once the
guard token is actually placed — pops the frame and runs the same turn-advance-or-phase-end tail
`Command.PlaceOrder`'s own last-placement-this-round case uses (extracted into a new shared
`PlanningDecider.planningTurnTail`). This means the whole multi-command Defend sequence (place,
zero or more moves, guard-token close) is one indivisible Planning-Phase turn from every other
player's point of view — nobody else can act until it closes, exactly like an ordinary order
placement already behaves as a single atomic command.

**`FactionSheetDef.defendOrderTokenCount`, wired for real:** initially added as a printed-data
field per D7 ("gains a Defend entry via `FactionSheetDef`") but not actually read anywhere — a
review pass caught this (the ruleset gate was checking `state.ruleset().broodWar()` directly
instead). Fixed to read `FactionSheetQuery.forPlayer(...).defendOrderTokenCount() <= 0` as
`UseDefendOrder`'s reachability gate, the same role `FactionSheetDef.normalOrderTokenCounts.get
(OrderType.STAR)` already plays for the Star order (BW5.3) — one printed-data read serves as both
the ruleset gate and the physical-component gate at once, since the field is `0` on every
base-game sheet and `1` on every Brood War sheet regardless of faction. New `Rejection
.NoDefendOrderTokenAvailable`, kept distinct from `Rejection.ComponentNotAvailableUnderRuleset`
(that one is documented specifically against `ComponentAvailability`'s `HasAvailability` catalog
marker, which a Faction Sheet scalar never carries).

**Guard tokens are a genuinely shared 12-token box supply**, not per-faction — confirmed by
`docs/brood-war-plan.md`'s own Decision-11 resolution table. `GuardTokenId(PlayerId owner, int
index)` still mirrors `BaseId`'s per-owner indexing (each token in play belongs to exactly one
owner), but the component-limit check (`Command.UseDefendOrder`, before any unit is moved) counts
`state.guardTokens().size()` across every owner at once — a new `ComponentLimitQuery
.guardTokensInPlay` and `Catalog.guardTokenComponentLimit` (mirroring `ordersPerRound`'s own
"genuinely separate ruleset-scoped scalar" shape, not a `HasAvailability` catalog component).

**`BTL-BW-035`'s guard-token bonus reuses `Frame.BattleFrame.battleWideBonus` verbatim** (F9's own
prediction, confirmed): `Command.UseGuardToken` installs the same `Ability.GrantsBattleWideBonus
(0, 2)` shape Flawless Defense Plan already grants, via a new `Event
.GuardTokenDiscardedForHealthBonus` (distinct from `Event.BattleWideBonusGranted` only because that
one's `EventCardId card` field has no guard-token analogue). `DEF-BW-060`'s "may not combine with
any other health-bonus ability" needed no explicit check at all — `BTL-BG-030`'s existing "one
Step-2 action per side per battle" cap already makes a second grant for the same side structurally
unreachable, the same way it already covered Flawless Defense Plan vs. a hypothetical second
grant.

> **Correction** (see `docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md`): both claims
> above were wrong, reported by the user against the shipped code. A guard token is not actually
> one of `BTL-BG-030`'s shared-slot "start of battle" abilities at all — the defender is meant to be
> able to discard it *in addition to* their own ordinary Step-2 action, not instead of it. Riding
> `battleWideBonus`/the shared turn-slot for "free" `DEF-BW-060` enforcement, as done here, wrongly
> made the guard token consume that slot too. Fixed post-hoc: the bonus now installs onto its own
> `Frame.BattleFrame.guardTokenHealthBonus` field, kept disjoint from `battleWideBonus`, and
> `DEF-BW-060`'s no-combine rule is enforced by an explicit check instead. See that doc for the
> full fix.

**`DEF-BW-070`'s "no longer controls its area" timing**, resolved by adopted interpretation
(`docs/rules.md` gained the note): judged at Regrouping Step 1, the exact same moment and the same
`RegroupingQuery.hasEnemyUnitInArea` trigger an unguarded base/installation is judged by
(`REGR-BG-020`/`REGR-BW-025`) — the natural point every other "still controls this area,
post-battle" fact in the game is already settled at, and the only point base/installation loss is
already checked. `RegroupingDecider.destroyBasesAndTransports` grew a third loop alongside its
existing base/installation ones, emitting a new `Event.GuardTokenDiscarded`.

## Exit criterion (met)

A Brood War Planning Phase in which a player resolves a Defend order, transports units in, and
places a guard token (`DefendDeciderTest`); a later battle in that area where discarding the token
grants +2 health in every skirmish and is refused for the attacker or a token outside the contested
area (`GuardTokenBattleDeciderTest`); a Regrouping Phase in which an unguarded token is discarded
the same way an unguarded base is (`RegroupingDeciderTest
.guardTokenSharingAnAreaWithAnEnemyUnitIsDiscarded`); and `legalCommands` genuinely surfacing every
one of the five new commands (`DefendOrderLegalCommandsTest`).

## As implemented

**State layer:** `GuardTokenId`/`GuardToken` (mirroring `BaseId`/`Base`), `GameState.guardTokens`
(16th entity map), `Frame.DefendFrame` (new sealed `Frame` permit), `Frame.PlanningFrame
.usedDefendOrderThisPhase` (new roster field, `DEF-BW-050`), `FactionSheetDef
.defendOrderTokenCount`, `Catalog.guardTokenComponentLimit` (21st component).
`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 40→41.

**Commands:** `UseDefendOrder`, `MoveUnitForDefend`, `TransportUnitForDefend`,
`PassDefendMoveUnits`, `UseGuardToken` — five new, no existing command shape changed.

**Events:** `DefendOrderBegan`, `GuardTokenPlaced`, `GuardTokenDiscardedForHealthBonus`,
`GuardTokenDiscarded` — all four fully public (a Defend order's token is placed face-up, and a
guard token sits openly on the board), so `EventRedactor`/`RedactedEvent`/`PlayerView` needed only
verbatim pass-through, no new redaction case.

**Rejections:** `NoDefendOrderTokenAvailable`, `DefendOrderAlreadyUsedThisPhase`,
`GuardTokenComponentLimitExceeded`, `NoDefendOrderInProgress`, `GuardTokenNotInContestedArea`.

**Deciders:** `PlanningDecider.decideUseDefendOrder` plus the extracted `planningTurnTail` helper;
a new `DefendDecider` (`decideMoveUnitForDefend`/`decideTransportUnitForDefend`/
`decidePassDefendMoveUnits`); `MobilizeDecider.decideDestination` widened to take `(planet,
movedThisOrder)` instead of a concrete `Frame.MobilizeFrame` (package-private now, reused by
`DefendDecider`); `BattleDecider.decideUseGuardToken`; `RegroupingDecider
.destroyBasesAndTransports`'s new guard-token loop.

**Appliers:** `PlanningApplier.applyDefendOrderBegan`/`applyGuardTokenPlaced`;
`BattleApplier.applyGuardTokenDiscardedForHealthBonus`; `Applier.applyGuardTokenDiscarded`
(alongside the other bare entity-removal folds); `MobilizeApplier.applyUnitMoved` widened to fold
`Event.UnitMoved` into `Frame.DefendFrame.movedThisOrder` too, alongside its existing
`MobilizeFrame` case.

**`LegalCommandGenerator`:** five new enumerators (`legalUseDefendOrder`/
`legalMoveUnitsForDefend`/`legalTransportUnitsForDefend`/`legalPassDefendMoveUnits`/
`legalUseGuardToken`), all the same "brute-force the candidate space, let `decide` filter" style
every existing enumerator uses; a new `openDefendFrame` helper mirroring `openMobilizeFrame`.

**Tests:** `DefendDeciderTest` (DEF-BW-010…070, PLAN-BW-055), `GuardTokenBattleDeciderTest`
(BTL-BW-035/DEF-BW-060), a new case in `RegroupingDeciderTest` (DEF-BW-070), `DefendOrderLegalCommandsTest`
(the `legalCommands` property-test layer), plus `Applier.apply` fold tests in `ApplierTest`/
`BattleApplierTest`/`MobilizeApplierTest` and serialization round-trips for `GuardToken`/
`Frame.DefendFrame` in `GameStateSerializationTest`. `RuleCoverageReportTest.IMPLEMENTED_RULES`
gained all nine rule IDs.

**Verified:** clean `./gradlew verify` (compile, full suite, rule-coverage dashboard); catalog
golden JSON and `docs/data/wire-manifest.json` regenerated for the schema/wire-shape changes;
`docs/api-reference.md` updated throughout (§3.11 new command table, §4/§5 new
Rejection/Event rows, §8 `GameState`/`Frame`/entity/id shapes, §9 `Catalog`/`FactionSheetDef`
schema, the intro blockquote's own BW6 paragraph).

**Next milestone:** BW7 — the new modules (`MOD-BW-110`'s Defensive/Assist/Offensive types).
