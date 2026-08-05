# BW7 — The new modules

Working plan for `docs/brood-war-plan.md`'s BW7 (§6, line 827). Split into one sub-milestone per
module — Defensive, Assist, Offensive — plus a close-out, mirroring how BW3/BW5 split a
multi-mechanism milestone into numbered sub-milestone commits. Each lands with `./gradlew verify`
green.

## Scope recap (see `docs/brood-war-plan.md` §6 for the canonical text)

**Goal:** `MOD-BW-110`'s three new module types, each with a real effect.

- `MOD-BW-120` **Defensive**: Step-5 post-match-up unit switch (`BTL-BW-065`), with the front-line
  targeting restriction and the assist-unit exclusion.
- `MOD-BW-130` **Assist**: assist units exempted from area unit limits, both statically and when
  attacking (`UNIT-BG-010`, `MOB-BG-090`). Brood War adds two more assist units (Terran Medic,
  Protoss Dark Archon) to the base game's five.
- `MOD-BW-140` **Offensive** + `MOB-BW-135`: transport-destroying evasion of Limited Orbital
  Defense, overriding `MOD-BG-060` for that player and destroying *each* transport used.

**Rules:** `MOD-BW-110`…`140`, `BTL-BW-065`, `MOB-BW-135`. All seven `RuleId` constants already
exist in the generated registry (`RuleId.java` lines 183, 213, 320–323) — no
`RuleId`/`docs/rules.md` regeneration needed going in.

**Exit:** each module measurably changes the rule it governs, with base-game behavior unchanged
when the module isn't built.

## Research findings that shape the sub-milestone split

**`ModuleDef` has no catalog data for the three new types yet, and no availability gate at all.**
`CatalogFixtures.modules()` (`src/main/java/engine/catalog/CatalogFixtures.java:626`) mints
entries only for `SUPPLY`/`RESEARCH_AND_DEVELOPMENT`/`AIR_SUPPORT`; `catalog.modules().get(id)`
returns `null` for every `(race, DEFENSIVE|ASSIST|OFFENSIVE)` combination today, under either
ruleset. `BuildDecider.classifyModulePurchase` already refuses a `null` lookup
(`Rejection.WrongRaceUpgrade`), which is *why* the three new types are already unreachable — not
because anything gates on `Ruleset.broodWar()`. Once BW7 adds real entries, that accidental gate
disappears, and `ModuleDef` needs a real one: unlike `BuildingDef`/`UnitDef`/`PlanetDef`/`CardDef`,
it does **not** implement `HasAvailability` yet, even though Decision D2a (`docs/brood-war-plan.md`
line 137) already names `ModuleDef` in the availability list — BW1 just never needed it, since it
added no module content. `classifyModulePurchase` also never calls
`CatalogAvailabilityQuery.isReachable`, unlike `classifyBuildingPurchase`'s equivalent check.
Closing this is now real work, not a formality: without it, a base-game ruleset game could build a
Defensive/Assist/Offensive module the instant its `ModuleDef` exists.

**Gas costs are fully specified; physical component counts are owner-confirmed at 1.** `MOD-BW-120`/
`130`/`140` print each race's cost directly (Defensive: Zerg 2, Terran 2, Protoss 1; Assist:
Zerg 2, Terran 1, Protoss 2; Offensive: Zerg 1, Terran 2, Protoss 2 — all gas, so
`new Cost(0, n)`), and `docs/brood-war-plan.md`'s own data manifest (§5, row 5) confirms this row
was struck as needing no data file. `ModuleDef.componentCount` — the physical-token count
`ComponentLimitQuery.moduleComponentLimit` reads for `UNIT-BG-050` — has no printed source in
`docs/rules.md`/`docs/data/`, but the owner has confirmed it directly: **each faction may build
only one of each new module type**, so all 9 new entries (Defensive/Assist/Offensive × 3 races)
carry `componentCount = 1`. This is a real rule, not just a token-supply fact: it means "own the
module" and "own exactly one" are the same condition, so nothing in any of the three modules' own
behavior needs to reason about a count greater than one, or about a per-module-copy scaling — see
BW7.1's swap cardinality below, which this directly settles.

**`Skirmish`/`Frame.BattleFrame` already have the seam Defensive needs (F9, confirmed).** Step 5
(`BattleStep.ASSIGN_SUPPORT`) already runs a real attacker-then-defender turn structure —
`Frame.BattleFrame.awaiting` names whose turn it is, `Command.ConfirmSupport` is how each side
closes out his own turn (`BattleDecider.decideConfirmSupport`,
`src/main/java/engine/reduce/decider/BattleDecider.java:826`), and the defender's own confirmation
is what closes Step 5 into Step 6. Since `BTL-BW-065` is defender-only and timed "after match-ups
have been made" (i.e. any time from Step 4's close onward), the natural gate is: `Command
.UseDefensiveModule` is legal whenever `frame.step() == ASSIGN_SUPPORT && frame.awaiting() ==
Optional.of(BattleSide.DEFENDER)` — the defender's own turn, before he confirms — with no new
`BattleStep` and no new pause mechanism. This also means it composes for free with the existing
`AssignSupport`/`UnassignSupport` commands, which are legal on exactly the same turn.

**`CombatValueRules.canTarget(UnitDef, UnitType)` is the front-line targeting restriction,
verbatim.** `BTL-BW-065`'s "only if the opponent's front-line unit has the ability to attack it" is
`GVF-BG-020`'s own capability check — already a public static method
(`src/main/java/engine/rules/CombatValueRules.java:146`), used today by `BTL-BG-200`'s targeting
and `BTL-BG-060`'s support-value gate. No new capability logic needed, only a new call site.

**The Assist module's exemption fans out across a real, already-mapped set of call sites.** Every
place that currently reads `planetDef.unitLimitPerArea().get(areaIndex)` directly and compares it
to a live unit count is a candidate the static clause ("one assist unit doesn't count toward the
area's unit limit") could touch:

| Site | What it checks |
|---|---|
| `MobilizeDecider.decideDestination` (`MobilizeDecider.java:183`, shared by `MoveUnit`/`TransportUnit`/`DefendDecider`) | ordinary movement destination, **and** (via the `limit += 2` branch at line 191) `MOB-BG-090`'s attacker allowance — the rule's *second*, narrower clause |
| `BuildDecider` (`BuildDecider.java:250`, `BLD-BG-110`) | building a unit into an area the player already occupies |
| `EventCardDecider` (`EventCardDecider.java:957`, `:1162`) | unit-gift Event cards placing units into an area |
| `LeadershipDecider.areaUnitLimitRejection` (`LeadershipDecider.java:635`) | off-board-card units returning to the board (Covert Operations, Warp Gate relocation, etc.) |
| `BattleDecider` (`BattleDecider.java:382`, `:2360`, `:2490`, `:2577`) | Recall destination, mid-battle checks, retreat destination, cloak withdrawal destination |
| `SetupDecider` (`SetupDecider.java:751`, `GAL-BG-160`) | starting-forces placement — moot, since no module exists this early |

Not all of these are equally load-bearing (a module can't be built before Setup ends, so
`SetupDecider`'s site is unreachable by construction), but the two clauses' natural scope is:

- **The static clause** governs *any* site counting "how many of the player's own units currently
  sit in this area" against the area's own limit — i.e. every row above except the `MOB-BG-090`
  sub-branch.
- **The attacking clause** governs specifically `MOB-BG-090`'s `limit += 2` branch, and is scoped
  to "a single assist unit," once per order — narrower than the static clause, which has no
  once-per-order cap (it holds for as long as an assist unit occupies the area).

Recommended shape: a discount on the *count*, not a bump on the *limit* — the limit is unchanged;
what changes is whether one already-present assist unit is tallied against it. A new
`ConstructionQuery` (or sibling) helper wrapping the existing `unitCountInArea`/
`ownUnitCountInAreaExcluding` pair, consulted at each of the static-clause sites, keeps the "one
query, many call sites" shape this project already uses for `AreaRestrictionQuery`/
`CatalogAvailabilityQuery`. The attacking clause's own once-per-order bookkeeping likely needs a
new `Frame.MobilizeFrame` field, mirroring `movedThisOrder`'s existing per-order roster.

**Offensive module composes with existing primitives almost directly, and its scope is narrower
than it first looks (owner-clarified).** `MOD-BG-060`/`MOD-BW-140` only ever govern *transporting
across a navigation route* — `MOD-BG-070`'s own carve-out already confirms Limited Orbital Defense
never touches same-planet movement (`Command.MoveUnit`) at all, and `ConstructionQuery
.blockedByLimitedOrbitalDefense` is consulted only from `MobilizeDecider.decideTransportUnit`'s
cross-planet path (`ConstructionQuery.java:359`; see that method's own Javadoc). So the Offensive
module has nothing to do and nothing to destroy for an attack mounted from a unit already on the
active planet — the "at most one enemy area" attack `MOB-BG-060` already allows there needs no
override, since nothing was blocking it. The module's entire relevance is the cross-planet case:
transporting into an area containing an enemy base, where `blockedByLimitedOrbitalDefense` would
otherwise refuse the move. There, invoking the module always overrides the block for that
destination and destroys the transport(s) actually used to get there — it isn't conditioned on
first proving a block would have applied; "moving units across a route into an enemy base's area"
*is* the trigger, matching the printed text's own framing ("ignoring the opponent's Air Support
module... into an area containing an enemy base"). `Command.DestroyTransport`/`Event
.TransportDestroyed` (`Command.java:552`, `Event.java:525`) already model voluntary transport
destruction — `UNIT-BG-070` — so no new entity or destruction plumbing is needed, only a new
*mandatory, order-scoped* trigger for it. `MOD-BW-140`'s "must then destroy **each** transport he
used" reads as a batch consequence of the whole maneuver, not of each individual `TransportUnit`
command — consistent with BW6's `DEF-BW-070`/`MOD-BG-070` precedent of tracking a per-order set on
`Frame.MobilizeFrame` (`movedThisOrder`) and resolving it at the frame's own natural close, here
`Command.PassMobilizeStep` (`MobilizeDecider.decidePassMobilizeStep`,
`src/main/java/engine/reduce/decider/MobilizeDecider.java:377`) rather than mid-order. This matches
[[feedback_defer_to_natural_event]]'s standing preference: enrich the order's existing close-out
event rather than retrofit an immediate one.

## Sub-milestones (commit boundaries)

1. **BW7.1 — Defensive module.** Ships the schema work every module needs (`ModuleDef.availability`
   via `HasAvailability`, `classifyModulePurchase`'s `CatalogAvailabilityQuery.isReachable` check,
   all 9 new catalog entries at `componentCount = 1`) alongside its own behavior, since it's the
   first module and bears the one-time cost. `Command.UseDefensiveModule` (or equivalent), gated on
   `ASSIGN_SUPPORT`/`awaiting == DEFENDER` per the F9 finding above; the assist-unit exclusion
   (`!BattleQuery.hasAssist`) and the front-line targeting restriction (`CombatValueRules
   .canTarget`); a new `Event` expressive enough for a client to redraw both skirmishes' rosters
   without recomputing the swap itself. The swap is a flat, once-per-battle capability with no
   scaling question at all — `componentCount = 1` means "owns the module" and "owns exactly one"
   are the same fact, settled by the owner above.
2. **BW7.2 — Assist module.** The two-clause unit-limit exemption from the fan-out table above: the
   static clause's shared query plus its call-site audit (mirroring F8's installation audit — every
   site individually confirmed, not assumed), and the attacking clause's once-per-order tracking on
   `Frame.MobilizeFrame`. Also: verify/add the two new Brood War assist units (Terran Medic, Protoss
   Dark Archon) actually carry `UnitDef.assist = true` in `bw_units.csv`'s transcription — this
   module is meaningless if they don't.
3. **BW7.3 — Offensive module.** `Command.TransportUnit` gains a trailing flag (e.g.
   `useOffensiveModule`, mirroring `useSpecialDiscount`'s own trailing-boolean precedent) that skips
   `blockedByLimitedOrbitalDefense` when the mover owns an Offensive module and the destination
   contains an enemy base; `Frame.MobilizeFrame` accumulates the transports used this way;
   `Command.PassMobilizeStep` emits the mandatory `Event.TransportDestroyed` batch for each
   accumulated transport before closing the order. No legality branch is needed for "used when not
   actually blocked" — same-planet movement never reaches this flag at all (no transport involved,
   per the research finding above), so every reachable use of the flag is the cross-planet,
   into-an-enemy-base-area case the module exists for.
4. **BW7.4 — Verify, review, close-out.** Clean `./gradlew verify`; a standing-conventions
   self-review (rule-ID citations, purity, the BG/BW no-op proof — a base-game ruleset game must be
   unable to reach any of the three modules at all); `docs/api-reference.md` updated for the new
   `Command`/`Event`/`Rejection` shapes and the `ModuleDef`/`CatalogExporter` schema bump; the
   `CLAUDE.md` status bullet.

## Design decisions settled by the repo owner

- **Component count:** every faction may build only one of each new module type — all 9 new
  `ModuleDef` entries (Defensive/Assist/Offensive × 3 races) carry `componentCount = 1`. This
  doubles as the answer to whether any of the three modules' effects stack: they can't, since a
  player can never own more than one copy of any of them.
- **Offensive module's scope:** same-planet movement never involves a transport at all (`MOD-BG-070`
  already carves it out of Limited Orbital Defense entirely), so the module is only ever relevant
  when transporting across a navigation route into an area containing an enemy base — the one case
  `blockedByLimitedOrbitalDefense` actually fires. Using the module there always overrides the block
  for that move, at the cost of destroying the transport(s) used; there is no "invoked but nothing
  was blocking" case to adjudicate.

## Exit criterion (from `docs/brood-war-plan.md`, unchanged)

Each module measurably changes the rule it governs, with an explicit test proving base-game
behavior is unchanged when the module isn't built — the same BG/BW no-op proof every prior Brood
War milestone has required (D1).

## As implemented — BW7.1

Landed as scoped, with one naming correction found while writing the decider: the "already used
this battle" rejection needed its own dedicated type (`Rejection.DefensiveModuleAlreadyUsed`)
rather than reusing an unrelated existing one — no design-level surprise, just a naming pass.

**Schema work (shared by all three modules, BW7.1 pays it once):** `ModuleDef` gained a trailing
`availability: ComponentAvailability` field and now implements `HasAvailability` (a convenience
4-arg overload keeps every existing base-game call site unchanged, defaulting `BOTH`);
`BuildDecider.classifyModulePurchase` now checks `CatalogAvailabilityQuery.isReachable` the same
way `classifyBuildingPurchase` already did, closing the accidental gate BW1 left open ("once BW7
adds real entries, that accidental gate disappears... unless it's replaced with a real one" — see
this plan's own research findings above). `CatalogFixtures.modules()` gained all 9 new entries
(Defensive/Assist/Offensive × Zerg/Terran/Protoss), each `componentCount = 1`,
`ComponentAvailability.BROOD_WAR_ONLY`, printed gas-only cost per `MOD-BW-120`/`130`/`140`, no
`Ability` data (Defensive's effect is command-gated; Assist/Offensive are still schema-only pending
BW7.2/7.3). `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 41→42; golden catalog JSON and
`docs/data/wire-manifest.json` regenerated.

**State layer:** `Frame.BattleFrame` gained a trailing `boolean defensiveModuleUsed` field (plus a
`withDefensiveModuleUsed` wither, `SerialProxy` support, and a round-trip test in
`GameStateSerializationTest`) — the module's `componentCount == 1` means "owns it" and "hasn't
spent it yet" together fully gate reuse, so a plain boolean (not a count) suffices, exactly as
scoped. `engine.query.BattleQuery` gained a new `UnitPosition(int skirmishIndex, boolean
frontLine)` record and `positionOf(Frame.BattleFrame, UnitId)` — a unified front-line-or-support
locator, generalizing the existing `skirmishIndexOfSupportingUnit` shape to also cover front-line.

**Command:** `Command.UseDefensiveModule(PlayerId player, OrderId order, UnitId unitA, UnitId
unitB)` — one new variant, no existing shape changed. Gated exactly per the F9 finding: legal
whenever `BattleStep.ASSIGN_SUPPORT` is open and the acting side is genuinely the awaited
*defender* (checked via the shared `currentAwaitedStep` helper plus an explicit `side !=
BattleSide.DEFENDER` refusal, mirroring `decideUseGuardToken`'s own shape) — composes for free
with `AssignSupport`/`UnassignSupport`, no new `BattleStep` or pause mechanism, exactly as
predicted.

**Decider:** `BattleDecider.decideUseDefensiveModule` plus a package-private
`ineligibleDefensiveModuleUnit` helper (owner/location via the same check
`decideAssignSupport` uses, then `BattleQuery.hasAssist`, then `BattleQuery.positionOf`). The
front-line targeting restriction reuses `CombatValueRules.canTarget(UnitDef, UnitType)` verbatim,
exactly as the research findings predicted — no new capability logic needed. Rejection order:
awaited-step/side → module owned → not yet used this battle → each unit's own eligibility → same-
skirmish check → per-unit target-eligibility check.

**Event/Applier:** `Event.DefensiveModuleUnitsSwapped(OrderId order, PlayerId player, UnitId
unitA, int skirmishIndexA, boolean frontLineA, UnitId unitB, int skirmishIndexB, boolean
frontLineB)` carries both units' full before-state, so `BattleApplier
.applyDefensiveModuleUnitsSwapped` only ever installs positions `decide` already computed — no
target-eligibility or role lookup of its own (docs/architecture.md §3.1) — and sets
`defensiveModuleUsed = true` unconditionally, the same "the event *is* the used-fact" shape
`Event.RecallUsed`'s own applier already uses. Fully public (no hidden info about who's front-line/
support), so `EventRedactor`/`RedactedEvent` needed only verbatim pass-through, mirroring
`SupportAssigned`/`SupportUnassigned`.

**Rejections:** `ModuleNotOwned(ModuleType, RuleId)` (reusable by Assist/Offensive too),
`DefensiveModuleDefenderOnly`, `DefensiveModuleAlreadyUsed`, `UnitNotFrontLineOrSupport`,
`DefensiveModuleUnitsMustDifferSkirmishes`, `DefensiveModuleTargetIneligible` — six new; the owner/
location and Assist-exclusion checks reuse the existing `UnitNotInContestedArea`/`UnitHasAssist`
verbatim.

**`LegalCommandGenerator`:** `legalUseDefensiveModule` tries every unordered pair from the
defender's own non-Assist, currently-positioned units (via `positionOf`), letting `decide` filter
— the same "brute-force the candidate space" style every existing Step 4–6 enumerator already
uses.

**Tests:** `DefensiveModuleBattleDeciderTest` (every rejection branch, the happy-path swap with
exact event/fold assertions, and a dedicated `Applier.apply`-only fold test independent of
`decide`), `DeciderTest.defensiveModuleIsNotPurchasableUnderTheBaseGameRuleset` (the BG/BW no-op
proof, mirroring the existing Robotics Bay regression), `DefensiveModuleLegalCommandsTest` (the
`legalCommands` property-test layer), and `GameStateSerializationTest
.battleFrameWithDefensiveModuleUsedRoundTripsThroughSerialization`. A new `PlaytestFixtures
.withModule(Player, ModuleType)` single-module enricher supports all of the above.
`RuleCoverageReportTest.IMPLEMENTED_RULES` gained `MOD-BW-120`/`BTL-BW-065`.

**Verified:** clean `./gradlew verify` (1411 tests, 0 failures); catalog golden JSON and
`docs/data/wire-manifest.json` regenerated; `docs/api-reference.md` updated throughout (§3.7 new
command row, §4 new Rejection rows, §5 new Event row, §8 `BattleFrame` shape, §9 `Catalog`/
`ModuleDef`/`ModuleType` schema, the intro blockquote's own BW7.1 paragraph).

**Next:** BW7.2 (the Assist module — the two-clause unit-limit exemption fan-out), BW7.3 (the
Offensive module — `Command.TransportUnit`'s trailing flag and the mandatory per-order transport
destruction), BW7.4 (verify/review/close-out — the `CLAUDE.md` "Current status" bullet for the
whole BW7 milestone).

## As implemented — BW7.2

Landed as scoped, resolving the plan's own open question about the two clauses' relationship: they
are genuinely independent and stackable, not one clause phrased twice (recorded as an adopted
interpretation in `docs/rules.md` under `MOD-BW-130`) — a move that both leaves a resident Assist
unit behind in its own area *and* brings in a different arriving Assist unit can claim both
exemptions in the same command.

**Shared query (`engine.query.ConstructionQuery`):** four new methods carry the whole milestone.
`assistModuleOwned(Player)` is the flat prerequisite both clauses share. `assistModuleDiscount(state,
catalog, player, planet, areaIndex)` is the static clause itself — `1` if the module is owned and
`player` currently controls at least one Assist unit (`BattleQuery.hasAssist`, same-package, no new
dependency) already resident in that exact area, else `0`; deliberately state-derived (pre-move) so
it never credits the unit currently being placed itself. `effectiveUnitCountInArea`/
`effectiveOwnUnitCountInAreaExcluding` are `unitCountInArea`/`ownUnitCountInAreaExcluding` less that
discount, floored at zero — drop-in replacements everywhere the static clause applies, since the
limit itself never changes, only which raw count is compared against it (the plan's own
"recommended shape").

**Static clause fan-out — every site in the plan's own table, `SetupDecider`'s alone confirmed moot
by construction (no module can exist before Setup ends):** `BuildDecider.decideBuildUnit`
(`BLD-BG-110`, via `effectiveUnitCountInArea`); `MobilizeDecider.decideDestination`'s own ordinary
*and* `MOB-BG-090` branches, plus `decideUseRecall` (`KEY-BG-130`) — both via
`effectiveOwnUnitCountInAreaExcluding`; `EventCardDecider`'s unit-gift resolver (`grantUnits`) and
Surprise Assault's relocate resolver; `LeadershipDecider.areaUnitLimitRejection` (gained a `player`
parameter, threaded through all three off-board-return call sites — Covert Operations,
`UseConclaveFleetReaction`, `UseWarpGateRelocation`); and `BattleDecider`'s
`decideUseRetreatEventCard`/`decideRetreat`/`decideWithdrawCloakedUnit` destination checks, plus
`requiredRetreatCount`'s own `ATTACKER_WINS` excess-over-limit branch (gained `state`/
`retreatingPlayer` parameters to reach the discount — the one site the plan's own research flagged
as needing to discount the *count*, `retreatingSurvivorCount`, rather than a destination's raw
occupancy).

**Attacking clause (`MobilizeDecider.decideDestination`'s own `MOB-BG-090` branch only):** a new
`Frame.MobilizeFrame.assistModuleUsedThisOrder` boolean (5th field; the 2-/3-arg convenience
constructors still default it `false`) tracks the once-per-order spend. `decideDestination` gained a
trailing `assistModuleUsedThisOrder` parameter (both `MobilizeDecider` call sites pass
`frame.assistModuleUsedThisOrder()`; `DefendDecider`'s two calls pass a hardcoded `false`, since
`DEF-BW-020` confines a Defend destination to a friendly area, so the branch is structurally
unreachable there — the same reasoning already given for Limited Orbital Defense's own harmless
unreachability from a Defend order). Within the enemy-area branch, the arriving `unit` itself
additionally loses 1 from the projected count when it's an Assist unit
(`BattleQuery.hasAssist(catalog, unit)`), the module is owned, and the flag isn't already set —
computed *before* the limit check so a refused move never falsely "spends" the exemption (no event
is emitted for a `Refused` outcome, so nothing is ever folded).

**Event/Applier:** `Event.UnitMoved` gained a trailing `usedAssistModuleForAttack` boolean (4th
field; the pre-existing 3-arg shape survives as a convenience overload defaulting `false`, mirroring
`Skirmish.CardPlacement.faceUp`'s own precedent) rather than a sibling `RecallUsed`-style event —
the fact is intrinsically tied to *this* arrival, not a separate command/decision, so bundling it
onto the same event that already reports the arrival was the closer fit. `MobilizeApplier
.applyUnitMoved` folds it onto `Frame.MobilizeFrame.assistModuleUsedThisOrder` alongside its existing
`movedThisOrder` fold, only when a `Frame.MobilizeFrame` sits on top — the event *is* the used-fact,
so no rule judgment happens in `apply` (`docs/architecture.md §3.1`). Fully public: `RedactedEvent
.UnitMoved` gained the same 4th field, and `EventRedactor`/`PlayerView` pass it through verbatim —
Assist-module use is a capability fact, never hidden information.

**No new `Command`/`Rejection`.** Every site keeps refusing with the same `Rejection
.AreaUnitLimitExceeded` it always did — only the raw count feeding that comparison changed, so no
wire-contract addition was needed beyond `Event.UnitMoved`'s own new field.

**Tests:** `ConstructionQueryTest` (direct unit tests of all four new query methods); decider-level
discount tests in `MobilizeDeciderTest` (static clause plus three attacking-clause tests — success,
a non-Assist arrival that still doesn't qualify, and the once-per-order cap already spent),
`DeciderTest` (`BLD-BG-110`, plus the BG/BW no-op purchase proof mirroring the Defensive module's
own), `EventCardDeciderResourceTransportGalaxyTest`/`EventCardDeciderUnitGiftTest`,
`LeadershipDeciderOffBoardUnitsTest`, and `BattleDeciderTest` (retreat, cloak withdrawal, and
`requiredRetreatCount`'s own `ATTACKER_WINS` branch, reached through a full `ConfirmCardPlacement`
battle-close flow since the method itself is private); an `Applier.apply`-only fold test pair in
`MobilizeApplierTest`; a `GameStateSerializationTest` round trip for the new `MobilizeFrame` field; an
`EventRedactorTest` pass-through case; and a new `AssistModuleLegalCommandsTest` proving
`LegalCommandGenerator`'s existing brute-force `Command.MoveUnit` enumerator surfaces exactly the
discount-dependent move with the module owned and never without it — no enumerator changes were
needed, since it already tries every candidate through `Decider.decide` itself.
`RuleCoverageReportTest.IMPLEMENTED_RULES` gained `MOD-BW-130`.

**`docs/rules.md`:** gained an adopted-interpretation note under `MOD-BW-130` recording the
independent-and-stackable reading of its two clauses.

**Verified:** clean `./gradlew verify` (1438 tests, 0 failures); no catalog schema change (the
Assist module's own catalog data already landed in BW7.1); `docs/data/wire-manifest.json`
regenerated for `Event.UnitMoved`'s new field; `docs/api-reference.md` updated throughout (§5
`Event.UnitMoved` row, §8 `MobilizeFrame` shape, §9 `ModuleType`/`modules` rows, a new intro
blockquote BW7.2 paragraph).

**Next:** BW7.3 (the Offensive module — `Command.TransportUnit`'s trailing flag and the mandatory
per-order transport destruction), BW7.4 (verify/review/close-out — the `CLAUDE.md` "Current status"
bullet for the whole BW7 milestone).

## As implemented — BW7.3

Landed as scoped, resolving both open questions the plan flagged along the way.

**Schema/query work:** `ConstructionQuery` gained `offensiveModuleOwned(Player)` (mirroring
`assistModuleOwned` exactly) and `ownTransportOnRoute(state, player, route): Optional<TransportId>`
— the lowest-index transport among however many of `player`'s own share `route`, a deterministic
pick since every transport is fungible (same "no player choice among fungible copies" precedent
`RCH-BG-050`'s multi-copy purchase already established). The catalog data itself needed no work at
all: BW7.1 had already minted all 9 module entries including the 3 Offensive ones (`componentCount
= 1`, `BROOD_WAR_ONLY`, printed gas cost per race), confirmed unchanged here.

**Command:** `Command.TransportUnit` gained a trailing `boolean useOffensiveModule` field (6th
field; the pre-existing 5-arg shape survives as a convenience overload defaulting `false`,
mirroring `Event.UnitMoved`'s own `usedAssistModuleForAttack`/`Skirmish.CardPlacement.faceUp`
precedent) rather than a standalone command — the module modifies one specific move, not a
free-standing decision.

**Decider:** `MobilizeDecider.decideTransportUnit` — resolved the plan's own open scoping question
in the "no case to adjudicate" direction it predicted: `useOffensiveModule` requires the module
owned (`Rejection.ModuleNotOwned(OFFENSIVE, MOD_BW_140)`) unconditionally, regardless of the
destination; then, if and only if `destAreaIndex` genuinely contains an enemy base
(`ConstructionQuery.hasEnemyBaseInArea` — the printed trigger, read independent of whether Air
Support is actually built there), the ordinary `blockedByLimitedOrbitalDefense` check is skipped
outright and `ownTransportOnRoute` resolves the transport now mandated for destruction. A
destination with no enemy base leaves the flag inert — nothing there could have blocked the move,
so nothing is named — confirmed by a dedicated test alongside a second proving the override still
fires (and still destroys a transport) even when the enemy base has no Air Support built at all,
exactly the "no case to adjudicate" reading. `decideDestination` gained a trailing
`Optional<TransportId> offensiveModuleTransportUsed` parameter (every other caller — `decideMoveUnit`,
`decideUseRecall`'s inline path, both `DefendDecider` call sites — passes `Optional.empty()`),
bundled directly onto the `Event.UnitMoved` it returns on success.

**Event/Applier:** `Event.UnitMoved` gained a trailing `Optional<TransportId>
offensiveModuleTransportUsed` field (5th field; both existing 3-/4-arg convenience constructors
default it empty) — bundled onto the same event that already reports the arrival, the same
"intrinsically tied to this arrival" reasoning BW7.2's `usedAssistModuleForAttack` boolean already
established, rather than a sibling `RecallUsed`-style event. `Frame.MobilizeFrame` gained a
trailing `PSet<TransportId> offensiveModuleTransportsUsedThisOrder` (6th field; 2-/3-arg convenience
constructors default it empty), folded by `MobilizeApplier.applyUnitMoved` whenever the field is
present and a `Frame.MobilizeFrame` sits on top — a set, not a count, so the plan's own predicted
dedup (reusing the same physical transport twice in one order destroys it only once) falls out for
free from `PSet.plus`'s own idempotence, proven by a dedicated two-`TransportUnit` test. Fully
public: `RedactedEvent.UnitMoved` gained the same 5th field, `EventRedactor`/`PlayerView` pass it
through verbatim.

**`Command.PassMobilizeStep`:** prepends one `Event.TransportDestroyed(pass.player(), transport)`
per member of `frame.offensiveModuleTransportsUsedThisOrder()` ahead of either the battle-init
events or the ordinary `Event.OrderReturned` tail — the mandatory, order-scoped batch consequence
the plan called for, reusing `Event.TransportDestroyed`/`Command.DestroyTransport`'s existing
voluntary-destruction shape verbatim rather than a new entity/event.

**No new `Command`/`Rejection` shape beyond the one field addition and the reused
`Rejection.ModuleNotOwned`** (already established by BW7.1's Defensive module).
`LegalCommandGenerator.legalTransportUnits` gained a `useOffensiveModule ∈ {false, true}` cross
product alongside its existing route/unit/area enumeration, mirroring BW5.4's own Star-order
boolean cross product.

**Tests:** `ConstructionQueryTest` (direct unit tests of `offensiveModuleOwned`/
`ownTransportOnRoute`, including the multi-transport lowest-index pick and cross-player exclusion);
`MobilizeDeciderTest` (module-not-owned rejection, flag-not-set regression, the override succeeding
against a genuine Air-Support block, the override firing with no Air Support built at all, the
no-enemy-base inert case, a full `TransportUnit`-then-`PassMobilizeStep` cycle proving the mandatory
destruction, and the same-transport-twice dedup case); `MobilizeApplierTest` (fold tests for both
the present and empty cases); `EventRedactorTest` (pass-through); `GameStateSerializationTest` (a
new `MobilizeFrame` round trip); `OffensiveModuleLegalCommandsTest` (the `legalCommands` property
layer, mirroring `AssistModuleLegalCommandsTest`'s own style); `DeciderTest
.offensiveModuleIsNotPurchasableUnderTheBaseGameRuleset` (the BG/BW no-op purchase proof, mirroring
the Defensive/Assist modules' own). `RuleCoverageReportTest.IMPLEMENTED_RULES` gained
`MOD-BW-140`/`MOB-BW-135`.

**Verified:** clean `./gradlew verify` (1458 tests, 0 failures); no catalog schema change;
`docs/data/wire-manifest.json` regenerated for `Command.TransportUnit`/`Event.UnitMoved`'s new
fields; `docs/api-reference.md` updated throughout (§3.5 `TransportUnit` row, §4 `ModuleNotOwned`
row, §5 `UnitMoved` row, §8 `MobilizeFrame` shape, §9 `ModuleType`/`modules` rows, a new intro
blockquote BW7.3 paragraph closing out BW7).

**Next:** BW7.4 (verify/review/close-out — the `CLAUDE.md` "Current status" bullet for the whole
BW7 milestone). **BW7 itself is functionally complete: all three new module types (`MOD-BW-110`…
`140`) have a real, tested effect** — BW7.4 is a review/documentation pass, not new behavior.

## As implemented — BW7.4

Review/close-out pass, as scoped — no behavior change, no findings that required a fix.

**Clean build:** `./gradlew clean verify` — 1458 tests, 0 failures, matching BW7.3's own count
exactly (confirming the close-out pass introduced no regression). `./gradlew ruleCoverage`: BW
82 total, 39 implemented/39 tested.

**Standing-conventions self-review (no defects found):**

- **Rule-ID traceability.** `RuleId.MOD_BW_120`/`BTL_BW_065`/`MOD_BW_130`/`MOD_BW_140`/
  `MOB_BW_135` are all cited from every layer they touch (`Command`, `Event`, `RedactedEvent`,
  `Frame`, the relevant `Decider`s, `ConstructionQuery`, `LegalCommandGenerator`) — confirmed by
  grep, not assumed. `MOD-BW-110` itself is the coverage dashboard's one `no`/`no` row in this
  family, and correctly so: it's the family's own header/overview line (parallel to `MOD-BG-010`
  and the many other `CORE-BG-*`/`SET-BG-*` header rows already carrying `no`/`no`), not an
  independently-enforceable rule — everything it announces is covered by `MOD-BW-120`/`130`/`140`
  individually.
- **Purity discipline.** Spot-checked `BattleApplier.applyDefensiveModuleUnitsSwapped` and
  `MobilizeApplier.applyUnitMoved`: both only install positions/flags the corresponding `Event`
  already carries (`frontLineA`/`frontLineB`, `usedAssistModuleForAttack`,
  `offensiveModuleTransportUsed`) — no eligibility check, role lookup, or other rule judgment
  inside `apply`, per `docs/architecture.md §3.1`.
- **BG/BW no-op proof.** All three modules have a dedicated `DeciderTest` proving a base-game
  ruleset game can't purchase them at all (`defensiveModuleIsNotPurchasableUnderTheBaseGameRuleset`/
  `assistModule…`/`offensiveModule…`), each explicitly mirroring the prior one.
- **Serialization.** Every new state field — `Frame.BattleFrame.defensiveModuleUsed`,
  `Frame.MobilizeFrame.assistModuleUsedThisOrder`,
  `Frame.MobilizeFrame.offensiveModuleTransportsUsedThisOrder` — has its own round-trip test in
  `GameStateSerializationTest`.
- **`docs/rules.md`.** `MOD-BW-130`'s adopted-interpretation note (the two clauses are independent
  and stackable, BW7.2) is in place under its own rule entry.
- **`docs/api-reference.md`.** Already fully current — each of BW7.1/7.2/7.3 updated it in its own
  commit (new `Command`/`Event`/`Rejection` rows, `Frame` shapes, the `ModuleType`/`modules`
  catalog rows, and the intro blockquote's own BW7.1/7.2/7.3 paragraphs, the last of which already
  states "BW7 is complete"). No further edit needed — checked, not assumed.

**No code changes this sub-milestone** — the review found the prior three sub-milestones' own
self-verification passes to have been accurate and complete.

**Verified:** clean `./gradlew clean verify` (1458 tests, 0 failures).

**Next:** BW8 — the new combat keywords (`KEY-BW-240`…`280`), per `docs/brood-war-plan.md`.
