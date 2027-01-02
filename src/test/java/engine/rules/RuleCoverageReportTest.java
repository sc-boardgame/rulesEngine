package engine.rules;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the coverage dashboard's core logic directly (not only via {@code main}/exit code), per
 * CLAUDE.md "Rule-ID traceability". M3 (docs/implementation-plan.md) is the first milestone to move
 * the dashboard off zero: the Planning Phase's {@code PLAN-BG-*} rules plus the
 * {@code CORE-BG-030}/{@code CORE-BG-050} presence/adjacency predicates they depend on.
 * {@code PLAN-BG-015} (the fixed per-type order-token supply) was added post-M3, correcting a
 * gap in M3's original order-placement enforcement. M4.2 (docs/plans/m4-build-order-plan.md) adds the
 * Execution Phase's {@code EXEC-BG-*} turn-taking rules plus the {@code RND-BG-030}/{@code
 * RND-BG-040} phase-gating checks {@code Decider} needed once both a {@code PlanningFrame} and an
 * {@code ExecutionFrame} shape exist. M4.1 (docs/plans/m4-build-order-plan.md) adds the resource-payment
 * core: {@code RES-BG-010}…{@code 100} and the Resource-card definitions {@code CORE-BG-100}…
 * {@code 150}, via {@code ResourcePaymentQuery}/{@code ResourcePaymentApplier}. M4.3
 * (docs/plans/m4-build-order-plan.md) adds the Event-card option: {@code EXEC-BG-050} (voluntary draw
 * instead of executing) and {@code EXEC-BG-060} (the drawn card's secrecy), via {@code
 * Command.RevealOrder}/{@code Command.TakeEventCardOption}/{@code Event.EventCardDrawn}.
 * {@code EXEC-BG-070} (obstruction) was implemented and then deliberately dropped again in the
 * M4.3 correction that split {@code Command.RevealOrder} out of {@code ExecuteOrder}/{@code
 * TakeEventCardOption} — a real architecture change (permitting command-less, engine-driven
 * turns) that's deferred to its own sub-milestone, M4.7 (docs/plans/m4-build-order-plan.md). M4.4
 * (docs/plans/m4-build-order-plan.md) adds the Build order's 3 fixed sub-steps: {@code BLD-BG-010}…
 * {@code 070}, via {@code Frame.BuildFrame}, {@code Command.PassBuildStep}, and
 * {@code engine.query.BuildOrderQuery}'s per-step reachability predicates. M4.5
 * (docs/plans/m4-build-order-plan.md) adds real construction/purchase content: {@code BLD-BG-080}…
 * {@code 160} and the stubbed unit build limit {@code UNIT-BG-030} (plus, as a side effect of
 * that stub's formula, the Supply module's build-limit bump {@code MOD-BG-020}), via the five new
 * construction commands joining M4.1's payment primitive with M4.4's frame. {@code
 * UNIT-BG-010}/{@code 020} (real per-area unit limits) and {@code UNIT-BG-040}/{@code 080}
 * (faction-gated unit types, Zerg's build-limit alternative) stay deliberately unimplemented at
 * this point — documented gaps (missing catalog data, missing faction identity), not silent
 * omissions; see {@code engine.query.ConstructionQuery}'s Javadoc. Both are reclaimed later, by
 * M6.9. M4.6 (docs/plans/m4-build-order-plan.md) adds voluntary
 * destruction, {@code UNIT-BG-070}, via {@code Command.DestroyUnit}/{@code DestroyBase}/{@code
 * DestroyTransport}; {@code UNIT-BG-050}/{@code 060} (physical component-count limits) and the
 * battle exclusion (no {@code Frame.BattleFrame} exists until M8) stay deliberately unimplemented,
 * same documented-gap treatment - see {@code Command.DestroyUnit}'s Javadoc. M4.7
 * (docs/plans/m4-build-order-plan.md) restores {@code EXEC-BG-070} (obstruction) for good: a command-less,
 * engine-driven cascade resolved entirely inside {@code Decider.decide}'s one dispatcher seam
 * (docs/architecture.md §3.1's cascade mechanism, its first real trigger), via the restored
 * {@code engine.query.ExecutionTurnQuery#isObstructed}. M5.2 (docs/plans/m5-regrouping-plan.md) adds the
 * Execution→Regrouping phase transition ({@code REGR-BG-010}, the phase-transition half of
 * {@code RND-BG-020}) via {@code Event.RegroupingPhaseBegan}/{@code Frame.RegroupingFrame}
 * (content-free: the ten-step cursor exists, but no step has real content until M5.3+), plus
 * {@code Frame.GameOverFrame}'s refuse-everything dispatch guard ({@code WIN-BG-010}, {@code
 * Rejection.GameOver}) and the {@code VictoryKind}-to-rule mapping it cites for each of the three
 * kinds the guard can already name ({@code WIN-BG-020}/{@code 070}/{@code 080}) — even though
 * nothing yet pushes {@code Frame.GameOverFrame} for real (that's M5.4/M5.5/M5.7). M5.4
 * (docs/plans/m5-regrouping-plan.md) adds Steps 5–7: conquest-point gain ({@code REGR-BG-110}),
 * the Normal Victory check and its full tiebreaker chain ({@code REGR-BG-120}, {@code
 * WIN-BG-020}/{@code 030}/{@code 110}) — the first real push of {@code Frame.GameOverFrame} — and
 * Special Victory's documented no-op ({@code REGR-BG-130}, {@code WIN-BG-040}/{@code 060}), via
 * {@code engine.query.WinQuery}. {@code WIN-BG-130} (Aldaris not affecting other factions'
 * Special Victory/Elimination) stays uncited — real work for M5.7. M5.5 (docs/plans/m5-regrouping-plan.md)
 * adds Step 8: the private per-owner reveal cascade ({@code REGR-BG-140}'s "simultaneously and
 * secretly read" half) plus the command-driven "play or decline" turn cycle ({@code REGR-BG-140}'s
 * turn-order half, {@code REGR-BG-150}, {@code REGR-BG-160}, {@code REGR-BG-170}), via {@code
 * Command.PlayEventCard}/{@code Command.DeclineEventCards} and {@code
 * engine.query.EventCardTurnQuery}, plus End-game Victory ({@code WIN-BG-070}, {@code WIN-BG-120}'s
 * Aldaris override) via {@code WinQuery#resolveEndGameVictory}. {@code RND-BG-050}
 * (Regrouping-Phase-active phase gating) is cited for the first time by {@code
 * RegroupingDecider}'s Step 8 precondition, the same role {@code RND-BG-030}/{@code 040} already
 * play for Planning/Execution. M5.6 (docs/plans/m5-regrouping-plan.md) adds Steps 9–10, closing
 * the round loop: the hand-limit assessment/discard cycle ({@code REGR-BG-180}) via {@code
 * Command.DiscardCombatCards} and {@code RegroupingDecider#assessHandLimits}, and the
 * first-player pass into the next round's Planning Phase ({@code REGR-BG-190}) via {@code
 * Event.FirstPlayerPassed}/{@code Event.PlanningPhaseBegan} — the continuation {@code
 * RegroupingDecider#resolveStepConclusions} folds in once Step 8 (and then Step 9) genuinely has
 * nothing left pending. M5.7 (docs/plans/m5-regrouping-plan.md) adds continuous elimination: {@code
 * WIN-BG-090} ({@code engine.query.WinQuery#isEliminated}, folded by a new private {@code
 * Decider.resolveElimination} cascade — checked after every command's own events fold, across
 * every phase, not just Regrouping Step 1) and its consequences, {@code WIN-BG-100} (enforced
 * structurally, not via a dedicated {@code Rejection}: {@code Decider.resolveObstruction}'s own
 * turn-skip loop force-advances an eliminated {@code Frame.ExecutionFrame.current} past his
 * remaining orders within the same {@code decide} call, so he can never again legitimately be the
 * player a later command is submitted as; Regrouping's Step 8/9/10 cursors and {@code
 * WinQuery#resolveNormalVictory} independently exclude him too), and {@code WIN-BG-080}
 * (already cited since M5.2's {@code Rejection.GameOver} mapping, now genuinely fires via {@code
 * WinQuery#eliminationVictoryWinner} the instant all but one player is eliminated). M6.3
 * (docs/plans/m6-setup-galaxy-plan.md) adds pre-galaxy Setup: {@code SET-BG-010} (first-player
 * determination, an auto-cascade folded from a new pre-dispatch seam in {@code Decider.decide} —
 * see {@code SetupDecider}'s own Javadoc for why this milestone, uniquely, needs one before
 * dispatch as well as after), {@code SET-BG-020}/{@code BLG-BG-060} (the Choose-Factions turn
 * cycle via {@code Command.ChooseFaction}, creating each player's {@code Player} entity for the
 * first time with the starting building already installed), and {@code SET-BG-050}/{@code 060}/
 * {@code 070} (Event-deck assembly: per-stage shuffle, per-player-count removal, and stacking),
 * via {@code SetupDecider}/{@code SetupApplier} and a new {@code engine.query.SetupQuery}. M6.4
 * (docs/plans/m6-setup-galaxy-plan.md) adds the galaxy's first step, {@code GAL-BG-010}/{@code
 * 020} (the planet-token draw: shuffle the full pool, deal two consecutive planets per player in
 * seating order, undrawn planets get no {@code Planet} entity at all) — another zero-agency
 * auto-cascade folded into {@code SetupDecider#resolveAutoSteps}, via {@code Event.PlanetsDrawn}.
 * M6.5 (docs/plans/m6-setup-galaxy-plan.md) adds the galaxy graph itself: two-round planet
 * placement ({@code GAL-BG-030}/{@code 040}/{@code 070}, via {@code Command.PlacePlanet} and a
 * newly-derived {@code SetupQuery#currentPlanetPlacer}/{@code RoundQuery#reverseSeatingOrder} for
 * round 2's reversed turn cycle), position/orientation and forced-route legality ({@code
 * GAL-BG-050}/{@code 060}, via the new {@code engine.query.GalaxyPlacementQuery}'s BFS position
 * derivation over {@code NavigationRoute.NormalRoute} edges — no position is ever stored), and the
 * optional-then-mandatory base decision with its automatic Resource-card claim ({@code
 * GAL-BG-080}/{@code 130}, via {@code Command.PlaceBase}/{@code Command.DeclineBasePlacement} and
 * a new {@code Frame.SetupFrame.pendingBaseDecision} blocking every other player's own placement
 * until the current placer resolves it, mirroring {@code Frame.ExecutionFrame.revealed}). M6.6
 * (docs/plans/m6-setup-galaxy-plan.md) adds z-axis route placement: {@code GAL-BG-090}/{@code 100}
 * (the turn cycle, via {@code Command.PlaceZAxisRoute} and a new {@code
 * SetupQuery#currentZAxisRoutePlacer}/{@code Frame.SetupFrame.pendingZAxisRoutePlacement} — the
 * one turn cursor in Setup that's genuinely stored rather than derived, since {@code GAL-BG-120}'s
 * forced bounce leaves no persistent footprint to derive "already attempted" from), {@code
 * GAL-BG-110} (the same-planet exclusion), and {@code GAL-BG-120} itself (the automatic bounce,
 * folded by {@code SetupDecider#resolveAutoSteps} as {@code Event.ZAxisRouteUnplaceable} the
 * instant zero legal placements remain for the current placer, via a new {@code
 * GalaxyPlacementQuery#anyZAxisPlacementPossible}). M6.7 (docs/plans/m6-setup-galaxy-plan.md)
 * closes out the galaxy's own content: {@code GAL-BG-140}/{@code 150}/{@code 160} (starting
 * units, the single starting transport, and the starting Worker Pool grant, via {@code
 * Command.PlaceStartingForces} and a new {@code SetupQuery#currentStartingForcesPlacer} — derived,
 * like {@code #currentFactionChooser}, from a structural fact rather than a stored cursor, since
 * {@code GAL-BG-140} grants exactly one transport per player and nothing before this step can ever
 * create one), and {@code UNIT-BG-010}/{@code 020} (the per-area unit limit — the first real
 * consumer anywhere in the engine of {@code PlanetDef.unitLimitPerArea}, M6.1's real catalog data,
 * via a new {@code ConstructionQuery#unitCountInArea}; ordinary Build-order construction's own
 * numeric check, {@code BLD-BG-110}, remains deferred for a later milestone). M6.9
 * (docs/implementation-plan.md) reclaims {@code UNIT-BG-040}/{@code 080}, replacing M4.5's stubs
 * now that {@code Player.faction} (M6.1) is real: a new {@code ConstructionQuery#unitTypeUnlocked}
 * (faction-gated unit types, via catalog {@code BuildingDef.unlocksUnit}/{@code track} lookups
 * against {@code Player.buildingLevels}, including three new level-one {@code BuildingDefId}
 * entries for each race's pre-printed {@code BuildingType.FIRST} building) and a real Zerg branch
 * in {@code ConstructionQuery#unitBuildLimit} (twice the count of distinct built building types,
 * rather than the Terran/Protoss Supply-module formula). {@code BLG-BG-050} (a higher-level
 * building token sits atop the lower-level one rather than replacing it) is cited for the first
 * time too, since {@code unitTypeUnlocked}'s "built level at or above the required level" check is
 * exactly that fact. M7.1 (docs/plans/m7-mobilize-plan.md) gives Mobilize its first real content:
 * {@code MOB-BG-010}/{@code 020} (committing to execute a Mobilize order pushes {@code
 * Frame.MobilizeFrame}, closed out by {@code Command.PassMobilizeStep}) and {@code MOB-BG-030}
 * (peaceful, intra-planet {@code Command.MoveUnit}, {@code CORE-BG-040} newly cited for "no
 * adjacency constraint within one planet"), via a new {@code MobilizeDecider}/{@code
 * MobilizeApplier} pair and {@code ConstructionQuery#unitCountInAreaExcluding}. M7.2
 * (docs/plans/m7-mobilize-plan.md) adds transporting: {@code MOB-BG-040}/{@code 070}/{@code 080}
 * (a new {@code Command.TransportUnit}, reusing {@code ConstructionQuery#routeConnectsToPlanet}/
 * {@code #hasOwnTransportOnRoute} verbatim from Build-order legality, and emitting the same {@code
 * Event.UnitMoved} {@code MoveUnit} does) plus {@code CORE-BG-050}/{@code 070}/{@code 080} and
 * {@code MOB-BG-050}/{@code 100}/{@code 110}/{@code 120}, all of which hold by construction with
 * no new code (no field ever names a destination other than the active planet; {@code
 * routeConnectsToPlanet}/{@code hasOwnTransportOnRoute} already treat z-axis and normal routes
 * identically) — cited directly in {@code Command.TransportUnit}'s own Javadoc and exercised by a
 * dedicated z-axis-route test proving the parity rather than just asserted. M7.3
 * (docs/plans/m7-mobilize-plan.md) closes out Mobilize with enemy-area entry: {@code MOB-BG-060}
 * (at most one enemy area per order, derived via a new {@code ConstructionQuery#enemyEngagementArea}
 * rather than stored) and {@code MOB-BG-090} (the attacker's own unit-limit-plus-two allowance,
 * via a new controller-filtered {@code ConstructionQuery#ownUnitCountInAreaExcluding} replacing
 * M7.1's unfiltered version, and a new {@code ConstructionQuery#otherControllerInArea} for the
 * defender lookup), plus the M8 seam itself: a deliberately minimal {@code Frame.BattleFrame},
 * pushed by a new {@code Event.BattleStarted} and immediately resolved by {@code
 * Command.PassMobilizeStep}'s own {@code decide} via the placeholder outcome (the attacker
 * automatically wins, reusing M4.6's {@code Event.UnitDestroyed}/{@code BaseDestroyed} verbatim for
 * the defender's wipeout) and a new {@code Event.BattleStubResolved} that pops it — never left
 * genuinely open across commands. A standalone fix between M7 and M8 adds {@code MOB-BG-130}, the
 * Terran racial ability Liftoff (a gap in the printed rulebook's out-of-scope Faction-Sheet text
 * that M7 missed): a new {@code Command.LiftBase}/{@code Event.BaseMoved} pair relocating a
 * player's own base within the active planet's Move Units step, gated on {@code Race.TERRAN} and a
 * genuinely friendly destination ({@code ConstructionQuery#isFriendlyArea}, narrower than the
 * friendly-or-empty destination {@code Command.MoveUnit} itself allows). M8.1
 * (docs/plans/m8-combat-core-plan.md) closes out its own deferred-tests gap: {@code
 * RuleId.GVF_BG_010}/{@code RuleId.GVF_BG_020}/{@code RuleId.GVF_BG_060} (a unit's printed
 * ground/flying type, target capabilities, and the support-value-contributes-nothing-if-it-
 * can't-target-the-front-line-unit fact), {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_110}/
 * {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130} (the printed support value, the Combat
 * deck's standard/reinforcement split, and each type's own printed shape), and {@code
 * RuleId.BTL_BG_100}/{@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170} (the specialty support
 * icon and the major/minor value split) — all pure catalog data with no {@code decide}/{@code
 * apply} logic of its own, exercised by new data-fidelity and serialization-round-trip tests
 * (
 * {@code engine.catalog.UnitDefCombatStatsTest}, {@code engine.catalog.UnitIconSetTest}, {@code
 * engine.catalog.CombatCardCatalogTest}, {@code engine.catalog.TechnologyOutcomeCatalogTest})
 * rather than by any reducer test, since none exists yet for these rules. M8.2
 * (docs/plans/m8-combat-core-plan.md) reshapes {@code Frame.BattleFrame} into the real nine-step
 * battle cursor and gives it real content for the first time: {@code RuleId.BTL_BG_010} (the
 * nine-step sequence itself — coverable now that every step, including the M9-scoped ones, is
 * modeled), {@code RuleId.BTL_BG_020} (Step 1, the order token's move into the contested area,
 * folded into {@code Event.OrderTokenPlacedInBattle}'s own frame push), {@code
 * RuleId.BTL_BG_040}/{@code RuleId.BTL_BG_330} (Step 3's Combat-card draw — three for the
 * attacker, one for the defender, three instead for a Protoss defender's Shields racial ability),
 * and {@code RuleId.RCH_BG_080} (the reshuffle-on-exhaustion a mid-draw empty pile triggers) —
 * via a new {@code BattleDecider}/{@code BattleApplier} pair mirroring {@code MobilizeDecider}/
 * {@code MobilizeApplier}'s own house style. Steps 4–9 stay out of reach until M8.3–M8.6: M8.2
 * closes each battle out immediately after Step 3 via a temporary, explicitly-marked-for-deletion
 * short-circuit ({@code Event.BattleShortCircuited}) reusing the same placeholder outcome the
 * deleted M7.3 stub ({@code Event.BattleStarted}/{@code BattleStubResolved}, both deleted) used.
 * M8.3 (docs/plans/m8-combat-core-plan.md) gives Steps 4–5 real commands, leaving {@code
 * Frame.BattleFrame} genuinely open across separate commands for the first time: {@code
 * RuleId.BTL_BG_050}/{@code RuleId.CBT_BG_040}/{@code RuleId.CBT_BG_050}/{@code
 * RuleId.CBT_BG_060} (Step 4's skirmish formation — {@code Command.PairSkirmish}/{@code
 * UnpairSkirmish}/{@code ConfirmArrangement}, freely revisable until confirmed maximal) and {@code
 * RuleId.BTL_BG_060}/{@code RuleId.CBT_BG_070}/{@code RuleId.CBT_BG_080}/{@code
 * RuleId.CBT_BG_090}/{@code RuleId.CBT_BG_100} (Step 5's support assignment — {@code
 * Command.AssignSupport}/{@code UnassignSupport}/{@code ConfirmSupport}, attacker then defender,
 * {@code CBT-BG-100}'s "normally only one side has supporting units" vacuously satisfied by {@code
 * CBT-BG-050}'s own arithmetic rather than separately enforced) — via a new {@code BattleQuery}
 * and six new {@code BattleDecider}/{@code BattleApplier} method pairs. M8.2's temporary
 * short-circuit moves forward accordingly, from immediately after Step 3 to immediately after
 * Step 5's defender confirmation, and {@code MobilizeDecider.decidePassMobilizeStep} no longer
 * folds the ordinary order-return/turn-advance tail in when a battle begins — the order stays in
 * progress until the battle itself concludes. A standalone fix lands alongside M8.3 itself: {@code
 * UNIT-BG-070}'s own "except during a battle" clause, vacuously true throughout M7–M8.2 (a {@code
 * Frame.BattleFrame} was never left open across separate commands until now), becomes newly
 * reachable and is enforced for the first time in {@code Decider#destroyPrecondition}. M8.4
 * (docs/plans/m8-combat-core-plan.md) gives Step 6 real commands: {@code RuleId.BTL_BG_070} (face-
 * down card placement from hand, freely revisable via {@code Command.PlaceStandardCard}/{@code
 * PlaceReinforcementCard}/{@code UnplaceCombatCard} until {@code Command.ConfirmCardPlacement}
 * closes each side's own half, attacker-fully-then-defender-fully), {@code RuleId.BTL_BG_080} (a
 * card played face-down from the top of a player's own Combat deck instead of from hand, via
 * {@code Command.PlaceCombatCardFromDeck}), and {@code RuleId.BTL_BG_120} (the singleton-
 * reinforcement redraw cascade, engine-driven with no player input) — {@code
 * RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130} (already cited since M8.1's catalog-only pass) now
 * gain real {@code decide}/test citations too. The temporary short-circuit moves forward once
 * more, from immediately after Step 5's defender confirmation to immediately after Step 6's.
 * M8.5 (docs/plans/m8-combat-core-plan.md) gives Step 7 its real content — the densest
 * sub-milestone: {@code RuleId.BTL_BG_130} (the attacker's choice of which not-yet-resolved
 * skirmish to resolve next, {@code Command.ResolveSkirmish}), {@code RuleId.BTL_BG_150} (sub-step
 * (a), simultaneous reveal), {@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code
 * RuleId.BTL_BG_180} (sub-step (b)'s final-value arithmetic and the major/minor icon-match
 * selector an ability would gate on), {@code RuleId.BTL_BG_190} (icon-matching frozen once
 * computed, not re-derived later), {@code RuleId.BTL_BG_200} (the sufficient-strength compare),
 * {@code RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}/{@code RuleId.BTL_BG_110} (reinforcement
 * eligibility, checked once at reveal and never revisited), and {@code RuleId.GVF_BG_030}/{@code
 * RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050} (front-line targeting's three branches — auto
 * destroy, {@code Command.ChooseSkirmishTarget}'s defending-controller choice among present
 * supporting units, or no destruction at all) — via a new {@code engine.rules.CombatValueRules}
 * pure calculator (Decision 8: an ordinary predicate, not an effect-system hook, since M8's only
 * caller is {@code BattleDecider} and M9 is what actually needs the extraction point) plus two new
 * {@code BattleDecider}/{@code BattleApplier} method pairs and a new {@code Frame.BattleFrame.
 * pendingResolution} cursor for the genuinely-cross-command {@code GVF-BG-040} target choice. The
 * temporary short-circuit moves forward a final time, from immediately after Step 6's defender
 * confirmation to {@code BattleDecider}'s own {@code finalizeSkirmish}, firing only once every
 * skirmish is resolved — still due for wholesale deletion at M8.6, once Steps 8–9's real outcome
 * classification and retreats replace it. M8.6 (docs/plans/m8-combat-core-plan.md) gives Steps 8–9
 * their real content and deletes that short-circuit ({@code Event.BattleShortCircuited}) for good:
 * {@code RuleId.BTL_BG_250} (Step 9's own outcome-classification/retreat hand-off, folded into
 * {@code BattleDecider#closeBattle}; Step 8's plain-text {@code BTL-BG-240}, ground/flying splash
 * damage, stays uncited — M9 scope, the same "skip the step, don't claim the rule" treatment
 * {@code BTL-BG-030} already gets), the four outcomes {@code RuleId.BTL_BG_260}/{@code
 * RuleId.BTL_BG_270}/{@code RuleId.BTL_BG_280}/{@code RuleId.BTL_BG_290} ({@code
 * BattleDecider#classify}, from both sides' own surviving units in the contested area), {@code
 * RuleId.BTL_BG_300}/{@code RuleId.BTL_BG_310} (retreat itself — a new {@code Command.Retreat},
 * voluntary destination choice among friendly-or-empty areas reachable same-planet or by a
 * player's own transport, with a new {@code Frame.BattleFrame.pendingRetreat} cursor genuinely
 * stored across commands the same way M8.5's {@code pendingResolution} is, and named units beyond
 * the destination's own remaining capacity force-destroyed instead), and {@code
 * RuleId.BTL_BG_320}/{@code RuleId.BTL_BG_340} (closing the battle out — popping {@code
 * Frame.BattleFrame} via a new {@code Event.BattleConcluded}, and a Zerg participant's own
 * unconditional Healing draw regardless of the outcome). A correctness finding drove the whole
 * milestone: the deleted short-circuit had bluntly destroyed the defender's base as part of
 * closing every battle, but real combat never touches bases at all — {@code REGR-BG-020} destroys
 * an enemy-occupied base at Regrouping Step 1, not during Mobilize's battle itself — so M8.6
 * genuinely leaves a defender's base standing through a lost battle, corrected in the very
 * {@code MobilizeDeciderTest} fixture the stub had gotten wrong. A related bug surfaced by the
 * Healing draw: computing it from {@code state.players()}'s discard pile directly missed the
 * just-finalized skirmish's own placed cards, since discarding them is still only pending in the
 * in-flight {@code events} list at that point in the same {@code decide} call, not yet folded into
 * {@code state} — fixed by threading the pending-discard sets through {@code closeBattle}/{@code
 * closeBattleFinal}/{@code maybeHealingDraw} explicitly rather than reading them back from state.
 * M8.7 (docs/plans/m8-combat-core-plan.md) closes M8 out: no new commands or events, just the
 * integration layer the milestone promised — a golden replay through a real resolved battle and a
 * mandatory retreat into the next Planning Phase, a multi-battle round proving {@code
 * RuleId.BTL_BG_020}/{@code RuleId.BTL_BG_320}'s token placement/removal across two independent
 * {@code Frame.BattleFrame} lifecycles, and {@code legalCommands} coverage of Step 7's {@code
 * GVF-BG-040} target choice and Step 9's retreat. Four rule IDs that were always true by
 * construction but never actually cited — {@code RuleId.CBT_BG_010} (a battle's own
 * attacker/defender definition, {@code BattleDecider#battleInitEvents}), {@code
 * RuleId.CBT_BG_020} ("a battle consists of one or more skirmishes", {@code
 * Frame.BattleFrame#skirmishes}), {@code RuleId.CBT_BG_030} (the end-of-battle definition {@code
 * BattleDecider#classify} implements as its four concrete outcomes), and {@code
 * RuleId.BTL_BG_140} (the three reveal/compare/destroy sub-steps {@code
 * SkirmishPipeline.Stage}'s own constants now name one-for-one) — get their citations here, the
 * only substantive change to production code this sub-milestone makes. Doc corrections (Decision
 * 7/8's `docs/architecture.md` §4/§5 and `docs/implementation-plan.md` M8/M9 edits) had already
 * landed during M8's own planning pass, ahead of M8.2, so M8.7 found nothing left to correct there.
 * M9.1 (docs/plans/m9-combat-cards-keywords-plan.md) is the effect/hook system's own birth: {@code
 * engine.effect} (new {@code HookPoint}/{@code HookRegistry}/{@code ValuePipeline}) and {@code
 * engine.catalog.Ability} (new sealed hierarchy, one variant so far) stand up {@code
 * RuleId.BTL_BG_160} sub-step (b) as Decision 6's ordered pipeline — capability modification, then
 * support modification, then additive bonuses, then absolute overrides — with zero behavior
 * change: every {@code BattleDecider} call site still supplies an empty ability list, since no
 * {@code CardDef} carries real {@code Ability} data until M9.2. Two rule IDs get their first real
 * citation: {@code RuleId.KEY_BG_110} (**Gain**, the pipeline's additive-bonus stage, exercised via
 * a synthetic ability since no card yet carries one) and {@code RuleId.KEY_BG_010} (an ability's
 * effect lasts only to the end of its skirmish — encoded structurally, since nothing in {@code
 * ValuePipeline}/{@code HookRegistry} stores ability state across calls, and tested directly).
 * {@code CombatValueRulesTest} and {@code BattleDeciderTest} both pass unchanged, the milestone's
 * own acceptance criterion. M9.5 (docs/plans/m9-combat-cards-keywords-plan.md) gives Step 2 its
 * real content: {@code RuleId.BTL_BG_030} (start-of-battle abilities, no longer auto-skipped —
 * {@code Command.UseStartOfBattleAbility}/{@code UseConsume}/{@code PassStartOfBattleAbilities},
 * attacker then defender, reusing {@code Frame.BattleFrame.awaiting}'s own Step-5 turn-flip shape
 * exactly), {@code RuleId.KEY_BG_120} (**Return to your Technology deck**: {@code
 * Event.SkirmishResolved} gained {@code returnedToTechnologyDeck}, routing {@code Ability.
 * ReturnsToTechnologyDeck}-bearing cards — Increased Carrier/Reaver Capacity, Nuke — into {@code
 * Player.technologyDeck} instead of the discard pile), and {@code RuleId.KEY_BG_130} (**Place in
 * your play area**: {@code TechnologyOutcome.PermanentPlayAreaEffect} gained an {@code abilities}
 * field, merged ungated into a side's active list via a new {@code SkirmishResolutionDecider.
 * playAreaAbilitiesFor} — Observers/Scanner Sweep/Consume's own Step-2 triggers, Cloaking Field/
 * Parasite's conditional keyword grants via two new {@code Ability} variants, Defense Matrix/
 * Metabolic Boost's {@code Gain} via two new {@code GainCondition} variants, and Recall's real
 * {@code engine.effect.HookPoint#AFTER_MOBILIZE_MOVE} consumer — {@code Command.UseRecall}, a new
 * {@code Frame.MobilizeFrame.recallUsed} cursor, proving Decision 3's "not battle-only" claim for
 * real). Guardian Aspect/Summon Archon (Build-order unlocks, M10 scope) stay deliberately
 * unauthored here, the same "no consumer exists yet" treatment M9.3 gave Nuke's own Step-8 clause.
 * Parasite's own face-up-play clause was later closed by a post-M11.6 gap-fix, once {@code
 * HookPoint#CARD_PLAY_CONSTRAINTS} had a real consumer (M11.1's Advanced Reconnaissance) to build
 * a second one alongside: {@code Ability.ForcesOpponentCardsFaceUpIfUnitPresent}, read directly
 * off the owner's own play-area abilities at each Combat-card placement site rather than a stored
 * {@code Frame.BattleFrame} flag, since which skirmish(es) qualify is per-skirmish, not
 * whole-battle like Advanced Reconnaissance's own grant.
 * The gap-fixes plan (docs/plans/gap-fixes-special-victory-build-limit-plan.md, picked up between
 * M10 and M11) closes two rules that had drifted through several milestones' own deferrals: Part A
 * gives {@code RuleId.BLD_BG_110}'s area-unit-limit clause a real {@code
 * BuildDecider.decideBuildUnit} check (the unit-build-limit clause was already enforced; only the
 * per-area numeric cap was missing), and Part B gives {@code RuleId.WIN_BG_040} real per-faction
 * catalog data ({@code engine.catalog.SpecialVictoryObjective}, hand-transcribed from {@code
 * docs/data/special_victory_conditions.json}) and wires {@code RegroupingDecider}'s Step 7 to
 * actually evaluate it — {@code RuleId.WIN_BG_050}'s simultaneous-achievement tiebreak and {@code
 * RuleId.WIN_BG_130}'s Aldaris non-interference (Aldaris carries no catalog objective at all, so
 * his presence structurally cannot gate another faction's own check) get their first genuine
 * citations here, not just a documented-no-op comment.
 * The component-count-limits gap-fix (docs/plans/gap-fix-component-count-limits-plan.md, pre-M12)
 * Step 1 gives {@code RuleId.UNIT_BG_050} its first real citations: a live, computed-from-state
 * check (new {@code engine.query.ComponentLimitQuery}) at every command/effect path that mints a
 * worker, base, transport, or module — {@code BuildDecider.decideBuildWorkers}/{@code
 * decideBuildBase}/{@code decideBuildTransport}/{@code classifyModulePurchase}, and {@code
 * EventCardDecider.resolveGrantsWorkersAndOptionallyUndepletesArea}/{@code grantTransports} for the
 * Rich Vein/transport-gift Event-card paths. {@code RuleId.UNIT_BG_060} stays deliberately uncited
 * — it names the physical game's own common-marker substitute for depleted resource tokens, not a
 * fact this digital engine's {@code Depletion} enum needs to enforce. Step 2 (units, gated on a
 * prerequisite {@code UnitId} ownership fix) is tracked separately in the same plan doc.
 */
class RuleCoverageReportTest {

    /**
     * Exactly what M3 + M4.1 + M4.2 + M4.3 + M4.4 + M4.5 + M4.6 + M4.7 + M5.1 + M5.2 + M5.3 + M5.4
     * + M5.5 + M5.6 + M5.7 + M6.3 + M6.4 + M6.5 + M6.6 + M6.7 + M6.8 + M6.9 + M7.1 + M7.2 + M7.3 +
     * the post-M7 Liftoff standalone fix + M8.1's catalog-only rules + M8.2 + M8.3 + M8.4 + M8.5 +
     * M8.6 + M8.7 + M9.1 + M9.2 + M9.3 + M9.4 + M9.5 + M9.6 + M9.7 + M9.8 + M10.1 (buildings:
     * level progression + tech-required units) + M10.2 (Research: the order, start to finish) +
     * M10.3 (Modules: space cap & Air Support) + M10.4 (Special orders: placement gated by R&D
     * modules, and all four capability bundles) implement and test.
     */
    private static final Set<String> IMPLEMENTED_RULES = Set.of(
            "SPO-BG-010", "SPO-BG-020", "SPO-BG-030", "SPO-BG-040", "SPO-BG-050", "SPO-BG-060",
            "SPO-BG-070", "SPO-BG-080", "SPO-BG-090", "SPO-BG-100", "SPO-BG-110", "MOD-BG-030",
            "CORE-BG-030", "CORE-BG-050", "CORE-BG-070", "CORE-BG-080",
            "PLAN-BG-010", "PLAN-BG-015", "PLAN-BG-020", "PLAN-BG-030", "PLAN-BG-040",
            "PLAN-BG-050", "PLAN-BG-060", "PLAN-BG-080",
            "RND-BG-020", "RND-BG-030", "RND-BG-040", "RND-BG-050",
            "EXEC-BG-010", "EXEC-BG-020", "EXEC-BG-030", "EXEC-BG-040", "EXEC-BG-050", "EXEC-BG-055",
            "EXEC-BG-060", "EXEC-BG-070", "EXEC-BG-080",
            "CORE-BG-100", "CORE-BG-110", "CORE-BG-120", "CORE-BG-130", "CORE-BG-140", "CORE-BG-150",
            "RES-BG-010", "RES-BG-020", "RES-BG-030", "RES-BG-040", "RES-BG-050",
            "RES-BG-060", "RES-BG-070", "RES-BG-080", "RES-BG-090", "RES-BG-100",
            "BLD-BG-010", "BLD-BG-020", "BLD-BG-030", "BLD-BG-040", "BLD-BG-050",
            "BLD-BG-060", "BLD-BG-070", "BLD-BG-080", "BLD-BG-090", "BLD-BG-100",
            "BLD-BG-110", "BLD-BG-120", "BLD-BG-130", "BLD-BG-140", "BLD-BG-150", "BLD-BG-160",
            "UNIT-BG-030", "MOD-BG-010", "MOD-BG-020", "MOD-BG-040", "MOD-BG-050", "MOD-BG-060",
            "MOD-BG-070", "UNIT-BG-070",
            "REGR-BG-010", "WIN-BG-010", "WIN-BG-020", "WIN-BG-030", "WIN-BG-040", "WIN-BG-050",
            "WIN-BG-060", "WIN-BG-070", "WIN-BG-080", "WIN-BG-090", "WIN-BG-100", "WIN-BG-110",
            "WIN-BG-120", "WIN-BG-130",
            "REGR-BG-020", "REGR-BG-030", "REGR-BG-040", "REGR-BG-050", "REGR-BG-060",
            "REGR-BG-070", "REGR-BG-080", "REGR-BG-090", "REGR-BG-100",
            "REGR-BG-110", "REGR-BG-120", "REGR-BG-130",
            "REGR-BG-140", "REGR-BG-145", "REGR-BG-150", "REGR-BG-160", "REGR-BG-170",
            "REGR-BG-180", "REGR-BG-190",
            "SET-BG-010", "SET-BG-020", "BLG-BG-010", "BLG-BG-020", "BLG-BG-030", "BLG-BG-040",
            "BLG-BG-060", "BLG-BG-070", "BLG-BG-080", "BLG-BG-090", "SET-BG-050", "SET-BG-060", "SET-BG-070",
            "GAL-BG-010", "GAL-BG-020",
            "GAL-BG-030", "GAL-BG-040", "GAL-BG-050", "GAL-BG-060", "GAL-BG-070", "GAL-BG-080", "GAL-BG-130",
            "GAL-BG-090", "GAL-BG-100", "GAL-BG-110", "GAL-BG-120",
            "GAL-BG-140", "GAL-BG-150", "GAL-BG-160", "UNIT-BG-010", "UNIT-BG-020",
            "SET-BG-090", "SET-BG-100", "UNIT-BG-040", "UNIT-BG-080", "UNIT-BG-090", "BLG-BG-050",
            "CORE-BG-040", "MOB-BG-010", "MOB-BG-020", "MOB-BG-030",
            "MOB-BG-040", "MOB-BG-050", "MOB-BG-060", "MOB-BG-070", "MOB-BG-080", "MOB-BG-090",
            "MOB-BG-100", "MOB-BG-110", "MOB-BG-120", "MOB-BG-130",
            "GVF-BG-010", "GVF-BG-020", "GVF-BG-030", "GVF-BG-040", "GVF-BG-050", "GVF-BG-060",
            "CBT-BG-010", "CBT-BG-020", "CBT-BG-030",
            "CBT-BG-040", "CBT-BG-050", "CBT-BG-060", "CBT-BG-070", "CBT-BG-080", "CBT-BG-090", "CBT-BG-100",
            "CBT-BG-110", "CBT-BG-120", "CBT-BG-130",
            "BTL-BG-010", "BTL-BG-020", "BTL-BG-040", "BTL-BG-050", "BTL-BG-060", "BTL-BG-070", "BTL-BG-080",
            "BTL-BG-090", "BTL-BG-100", "BTL-BG-110", "BTL-BG-120", "BTL-BG-130", "BTL-BG-140",
            "BTL-BG-150", "BTL-BG-160",
            "BTL-BG-170", "BTL-BG-180", "BTL-BG-190", "BTL-BG-200", "BTL-BG-230", "BTL-BG-330",
            "RCH-BG-080",
            "BTL-BG-250", "BTL-BG-260", "BTL-BG-270", "BTL-BG-280", "BTL-BG-290",
            "BTL-BG-300", "BTL-BG-310", "BTL-BG-320", "BTL-BG-340",
            "KEY-BG-010", "KEY-BG-070", "KEY-BG-110",
            "KEY-BG-050", "KEY-BG-060", "BTL-BG-210", "BTL-BG-220",
            "KEY-BG-020", "KEY-BG-030", "KEY-BG-040", "KEY-BG-230",
            "BTL-BG-030", "KEY-BG-120", "KEY-BG-130",
            "KEY-BG-080", "KEY-BG-090", "KEY-BG-100",
            "KEY-BG-140", "KEY-BG-150", "KEY-BG-160", "KEY-BG-170", "KEY-BG-180",
            "KEY-BG-190", "KEY-BG-200", "KEY-BG-210", "KEY-BG-220", "BTL-BG-240",
            "RCH-BG-010", "RCH-BG-020", "RCH-BG-030", "RCH-BG-040", "RCH-BG-050", "RCH-BG-060", "RCH-BG-070",
            // Post-M11.6 standalone fix: Terran Combat 17/18's worker-move clause.
            "KEY-BG-290",
            // Gap-fix (docs/plans/gap-fix-component-count-limits-plan.md) Step 1: physical
            // component-count limits for workers/bases/transports/modules.
            "UNIT-BG-050",
            // BW1 (docs/plans/bw1-component-data-catalog-schema-plan.md): the Brood War component
            // library and catalog schema — ComponentAvailability, AreaDef/AreaRestriction,
            // BuildingDef.unlocksUnits pluralization, FactionSheetDef. Each cited here is the
            // "data half" only (docs/brood-war-plan.md §6's own BW1 "Rules:" line) — a later
            // milestone builds the real behavioral consumer for UNIT-BW-015's restriction and
            // completes SET-BW-006's full 20-card-deck count (BW9).
            "SET-BW-005", "SET-BW-006", "SET-BW-007", "SET-BW-009", "SET-BW-065",
            "BLG-BW-095", "BLG-BW-097", "MOB-BW-125", "UNIT-BW-015",
            // BW2 (docs/plans/bw2-resource-tokens-payment-refactor-plan.md): resource tokens.
            "RES-BW-105",
            // BW3.3 (docs/plans/bw3-leadership-framework-setup-plan.md): the "Choose Leadership
            // Cards" simultaneous secret choice mechanism (Decision D3) — shared between Setup
            // and Regrouping, but neither phase wires it into its own step yet (BW3.4/BW3.5).
            "LEAD-BW-020",
            // BW3.4: SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS wired into the real Setup
            // auto-cascade (SET-BW-075), and starting units/workers sourced from the chosen
            // Stage I Leadership card instead of the Faction Sheet (GAL-BW-145).
            "SET-BW-075", "GAL-BW-145",
            // BW3.5: RegroupingStep.CHOOSE_LEADERSHIP_CARDS wired into the real eleven-step
            // Brood War Regrouping traversal (REGR-BW-015), and Special Victory (including
            // Aldaris's own WIN-BG-110/120 objective) gated on holding the chosen Special-
            // Victory-trait Leadership card (WIN-BW-045).
            "REGR-BW-015", "WIN-BW-045", "LEAD-BW-030",
            // BW4.1 (docs/plans/bw4-board-installations-plan.md): the Installation state entity
            // and INST-BW-010's one-base-or-one-installation-per-area cap query — no producer
            // wires it into any Decider yet (BW4.4's own job), so it's cited/tested standalone via
            // ConstructionQuery/ConstructionQueryTest.
            "INST-BW-010",
            // BW4.2: UNIT-BW-017 (bases/installations barred from a flying unit-limit area)
            // enforced at every base-minting/-moving entry point (BuildDecider.decideBuildBase,
            // MobilizeDecider.decideLiftBase). UNIT-BW-015 itself was already cited (BW1's "data
            // half") but is now a real behavioral consumer too, so it needed no new entry here.
            "UNIT-BW-017",
            // BW4.3: F8's control-semantics audit — REGR-BW-025's own parallel installation
            // destruction at Regrouping Step 1 (RegroupingDecider.destroyBasesAndTransports,
            // Event.InstallationDestroyed); INST-BW-030 (an installation-only area is controlled
            // by its owner) threaded through ConstructionQuery.isEnemyArea/otherControllerInArea
            // and RegroupingQuery.hasFriendlyPresenceInArea/isEmptyArea/controlsArea; INST-BW-020
            // (installations don't function as bases) recorded as the reason RegroupingQuery
            // .hasFriendlyBaseOnPlanet/Resource-card gain-loss deliberately stay base-only.
            "REGR-BW-025", "INST-BW-030", "INST-BW-020",
            // BW5.1/BW5.2 (docs/plans/bw5-special-order-pool-plan.md): the Special Order Pool —
            // SPO-BW-025 (Brood War drops SPO-BG-020's R&D-module placement gate entirely,
            // PlanningDecider.placementLegality), SPO-BW-035/SPO-BW-037 (Player.specialOrderPool,
            // SpecialOrderQuery.poolSize/poolCapacity/executesAsSpecial/controlsStrategicAreaOn,
            // every SPO-BG-050..110 capability call site swapped onto executesAsSpecial), EXEC-BW-055
            // (ExecutionDecider.decideExecuteOrder's pool-exhaustion gate, Rejection
            // .SpecialOrderPoolExhausted), and REGR-BW-105 (RegroupingDecider Step 4's own
            // Event.SpecialOrdersRetrievedFromPool sibling fold).
            "SPO-BW-025", "SPO-BW-035", "SPO-BW-037", "EXEC-BW-055", "REGR-BW-105",
            // BW6 (docs/plans/bw6-defend-order-guard-tokens-plan.md): the Defend order & guard
            // tokens — DEF-BW-010/020 (Command.UseDefendOrder, PlanningDecider
            // .decideUseDefendOrder), PLAN-BW-055 (the stacking/turn-consumption exception,
            // Frame.PlanningFrame.pending left untouched until Command.PassDefendMoveUnits),
            // DEF-BW-030 (Command.MoveUnitForDefend/TransportUnitForDefend, DefendDecider, reusing
            // MobilizeDecider.decideDestination — F6's own extraction), DEF-BW-040 (Frame
            // .DefendFrame, GuardToken/GuardTokenId, Catalog.guardTokenComponentLimit),
            // DEF-BW-050 (Frame.PlanningFrame.usedDefendOrderThisPhase), BTL-BW-035/DEF-BW-060
            // (Command.UseGuardToken, riding Frame.BattleFrame.battleWideBonus — F9), and
            // DEF-BW-070 (RegroupingDecider Step 1's guard-token loss-of-control discard).
            "DEF-BW-010", "DEF-BW-020", "DEF-BW-030", "DEF-BW-040", "DEF-BW-050", "DEF-BW-060",
            "DEF-BW-070", "PLAN-BW-055", "BTL-BW-035",
            // BW7.1 (docs/plans/bw7-new-modules-plan.md): the Defensive module — MOD-BW-120
            // (ModuleDef.availability/CatalogAvailabilityQuery gating classifyModulePurchase, the
            // 9 new catalog entries, Command.UseDefensiveModule/BattleDecider
            // .decideUseDefensiveModule, Frame.BattleFrame.defensiveModuleUsed) and BTL-BW-065
            // (the front-line targeting restriction via CombatValueRules.canTarget).
            "MOD-BW-120", "BTL-BW-065",
            // BW7.2 (docs/plans/bw7-new-modules-plan.md): the Assist module — MOD-BW-130's static
            // clause (ConstructionQuery.assistModuleDiscount/effectiveUnitCountInArea/
            // effectiveOwnUnitCountInAreaExcluding, consulted by BuildDecider, MobilizeDecider,
            // EventCardDecider, LeadershipDecider, and BattleDecider's retreat/cloak-withdrawal
            // destination checks) and its attacking clause (MobilizeDecider.decideDestination's own
            // MOB-BG-090 branch, Frame.MobilizeFrame.assistModuleUsedThisOrder, Event.UnitMoved
            // .usedAssistModuleForAttack).
            "MOD-BW-130",
            // BW7.3 (docs/plans/bw7-new-modules-plan.md): the Offensive module — MOD-BW-140/
            // MOB-BW-135 (Command.TransportUnit.useOffensiveModule, ConstructionQuery
            // .offensiveModuleOwned/ownTransportOnRoute, MobilizeDecider.decideTransportUnit's
            // override of blockedByLimitedOrbitalDefense whenever the destination contains an enemy
            // base, Frame.MobilizeFrame.offensiveModuleTransportsUsedThisOrder, Event.UnitMoved
            // .offensiveModuleTransportUsed, and Command.PassMobilizeStep's mandatory batch
            // Event.TransportDestroyed).
            "MOD-BW-140", "MOB-BW-135",
            // BW8.1 (docs/plans/bw8-new-combat-keywords-plan.md): Cloaking as a printed unit trait
            // (Lurker, Dark Templar) — proven to reach SkirmishResolutionDecider.isCloakedAndUndetected via the
            // existing innateAbilitiesFor pooling with no card in play at all; no new production
            // branch, just the closed loop.
            "KEY-BW-250",
            // BW8.2 (docs/plans/bw8-new-combat-keywords-plan.md): Sacrifice — Ability.Sacrifice
            // (Zerg Infested Terran's own printed trait, Zerg Scourge's own broodWarUnitOverlays()
            // entry resolved by the new engine.query.UnitDefQuery#of), SkirmishPipeline
            // .resolveEndOfDestroyUnitsAbilities's self-destruct branch gated by
            // CombatValueRules.canTarget.
            "KEY-BW-280",
            // BW8.3 (docs/plans/bw8-new-combat-keywords-plan.md): Collateral Damage —
            // Ability.GrantsCollateralDamage (card-granted only), the new
            // awaitingCollateralDamageChoice pause facet and Command.ChooseCollateralDamageTarget,
            // resolving one of CollateralDamageChoice's three variants (destroy the area's enemy
            // base/installation, or Event.WorkersDestroyedOnResourceCard for its own workers).
            "KEY-BW-240",
            // BW8.4 (docs/plans/bw8-new-combat-keywords-plan.md): Mind Control —
            // Unit.mindControlledBy, engine.query.UnitQuery#controllerOf (the one reading every
            // control-flavored rule now uses), the two-token cap
            // (ComponentLimitQuery#mindControlledUnitsInPlay/MIND_CONTROL_TOKEN_LIMIT),
            // Ability.MindControlsOpponentFrontLine's new end-of-Destroy-Units branch and
            // Event.UnitMindControlled, and the original-owner Combat-deck draw in
            // SkirmishArrangementDecider.decidePlaceCombatCardFromDeck.
            "KEY-BW-260",
            // BW8.5 (docs/plans/bw8-new-combat-keywords-plan.md): Recharge — Ability.GrantsRecharge
            // (play-area Technology grant only), BattleQuery#activeRechargeGrant/
            // SkirmishPipeline's RECHARGE stage pausing on Event.RechargeChoiceAwaited and
            // Command.UseRecharge emitting Event.CardRecharged, BattleApplier's
            // hand-instead-of-discard fold and its
            // Frame.ExecutionFrame#rechargeDepletedThisPhase depletion tracking (preserved, not
            // reset, across ExecutionApplier's own order-reveal/turn-advance frame reconstructions).
            "KEY-BW-270",
            // BW8.7 (docs/plans/bw8-new-combat-keywords-plan.md): the sub-step (c) timing all three
            // of Sacrifice/Collateral Damage/Mind Control resolve at —
            // SkirmishPipeline#resolveEndOfDestroyUnitsAbilities's own Javadoc, plus a
            // citation on each of the three's own BattleDeciderTest cases.
            "BTL-BW-205",
            // BW9.15 (docs/plans/bw9-combat-technology-cards-plan.md): Infest Command Center — the
            // Ability.OffersEndOfBattleInstallationSwap grant, BattleOutcomeDecider's Step 9
            // close-out installation-swap offer/use/decline (concludeBattle/finalizeBattle split),
            // and Command.UseInfestCommandCenterSwap/DeclineInfestCommandCenterSwap. Every other
            // rule the card's own mechanism cites (INST-BW-010, BTL-BG-240, UNIT-BG-050) was already
            // in this set.
            "INST-BW-050",
            // Citation-only gap-fix: these four base-game rules were already implemented (and
            // already exercised by an existing test) since the milestones named above, just never
            // cited by their own RuleId — RegroupingDecider's unsupported-transport destruction
            // (CORE-BG-090, alongside REGR-BG-030), Applier's unit/base/transport-destroyed folds
            // (CORE-BG-060, alongside UNIT-BG-070), UnitQuery#controllerOf's friendly/enemy
            // definition (CORE-BG-020, alongside KEY-BW-260), and PlanningDecider's base-game-only
            // R&D-module gate (PLAN-BG-070, the struck-through rule SPO-BG-020 restates, alongside
            // SPO-BG-020 itself).
            "CORE-BG-090", "CORE-BG-060", "CORE-BG-020", "PLAN-BG-070",
            // BW10.1 (docs/plans/bw10-heroes-stage-two-leadership-plan.md): the shared hero-gain
            // procedure every Hero-trait Stage II card instantiates — LeadershipCardEffect
            // .GrantsHero (HERO-BW-010), Frame.RegroupingFrame.pendingHeroPlacements/Command
            // .PlaceHero's placement legality (HERO-BW-020), LeadershipDecider#resolveGrantsHero's
            // "spent, not refused" reveal-time legality check (HERO-BW-040), and the destroy-a-
            // friendly-figure fallback (HERO-BW-050) — plus the Hero trait itself (LEAD-BW-080).
            "HERO-BW-010", "HERO-BW-020", "HERO-BW-040", "HERO-BW-050", "LEAD-BW-080",
            // BW10.2: the immunity sweep — a hero is never a splash casualty (HERO-BW-060) and
            // never a legal target of any destroy-ability regardless of source, nor of Mind
            // Control's own now-live gate (HERO-BW-070).
            "HERO-BW-060", "HERO-BW-070",
            // BW10.4 (docs/plans/bw10-heroes-stage-two-leadership-plan.md): the five hero combat
            // profiles — a hero "functions as a normal unit of its type ... plus any abilities
            // granted by its Leadership card" (front-line Gains, Fenix's matching extension,
            // Command.UseHeroStartOfBattleAbility for Raynor/Zeratul's own Step-2 clauses).
            "HERO-BW-030",
            // Citation-only gap-fix alongside BW10.11: MOD-BW-110's umbrella rule (the three new
            // module types share the Brood War Faction Sheets' module spaces) was already enforced
            // by BuildDecider.classifyModulePurchase since BW7, just never cited.
            "MOD-BW-110",
            // BW10.11 (Make Do With Little): the first typed citation of LEAD-BW-050's "a card
            // reading 'Place in your play area' stays in play for the rest of the game" — the
            // free-build grant (Rejection.NoFreeBuildGranted/FreeBuildAlreadyUsed) is read live off
            // Player.leadershipCardsInPlayArea.
            // BW10.13 (Khala Devotee): a "Place in your play area" card keeps granting its ability
            // every round (LEAD-BW-050) — the end-of-Planning rotation roster is read off
            // Player.leadershipCardsInPlayArea and refuses a player not on it.
            // BW10.12 (Tactical Mastery): the first reveal-time resolution to cite LEAD-BW-050's
            // "take effect immediately" — its special conquest-point tokens are placed before Step 6.
            // BW11 (docs/plans/bw11-zerg-stage-three-leadership-plan.md): the Zerg Stage III cards
            // — one-time effects that resolve at reveal or arm for a later phase (LEAD-BW-050).
            // BW11 Terran Stage III (docs/plans/bw11-terran-stage-three-leadership-plan.md): the
            // same split — To The Bitter End/Psi-Disruptor resolve at once, Terran Civilization arms
            // its order clause, Scorched Earth Policy stays in the play area (LEAD-BW-050).
            "LEAD-BW-050",
            // BW11 (docs/plans/bw11-protoss-stage-three-leadership-plan.md): the four Protoss
            // Stage III cards — one-time abilities (LEAD-BW-010) that take effect the instant
            // they are revealed (LEAD-BW-050, cited above).
            // BW11 Inspiring Leadership (docs/plans/bw11-brood-war-event-cards-plan.md §4): only a
            // Stage II card of the holder's own faction he has not used may be executed (LEAD-BW-010).
            "LEAD-BW-010",
            // BW11 (Subtle Planning, docs/plans/bw11-brood-war-event-cards-plan.md): its first
            // typed citation — the card works only at the Regrouping Phase's Choose Leadership
            // Cards step (REGR-BW-107), never Setup's.
            "REGR-BW-107",
            // BW12 (docs/plans/bw12-optional-rules-plan.md): the optional rules and game modes.
            "VAR-BG-010", "VAR-BG-020", "VAR-BG-030", "VAR-BG-040", "VAR-BG-050", "VAR-BG-060",
            "VAR-BG-070", "VAR-BG-080", "VAR-BG-090", "VAR-BG-095", "VAR-BG-100", "VAR-BG-110", "VAR-BG-120",
            "VAR-BG-130", "VAR-BG-140", "VAR-BG-150", "VAR-BG-160", "VAR-BG-170", "VAR-BW-150", "VAR-BW-160", "VAR-BW-170", "VAR-BW-180",
            "VAR-BW-185", "VAR-BW-190", "VAR-BW-200", "VAR-BW-205", "VAR-BW-210",
            // BW14 (docs/plans/bw14-scenarios-plan.md): the scenarios.
            "SCEN-BW-010", "SCEN-BW-020", "SCEN-BW-030", "SCEN-BW-040", "SCEN-BW-050", "SCEN-BW-060",
            "SCEN-BW-070", "SCEN-BW-080", "SCEN-BW-090", "SCEN-BW-100", "SCEN-BW-110", "SCEN-BW-120",
            "SCEN-BW-200", "SCEN-BW-210", "SCEN-BW-220", "SCEN-BW-230", "SCEN-BW-300", "SCEN-BW-310",
            "SCEN-BW-320", "SCEN-BW-330", "SCEN-BW-340", "SCEN-BW-350", "SCEN-BW-400", "SCEN-BW-410",
            "SCEN-BW-420", "SCEN-BW-430", "SCEN-BW-440", "SCEN-BW-450", "SCEN-BW-460", "SCEN-BW-470",
            "SCEN-BW-500", "SCEN-BW-510", "SCEN-BW-520", "SCEN-BW-530", "SCEN-BW-540", "SCEN-BW-550",
            "SCEN-BW-560", "SCEN-BW-570", "SCEN-BW-580", "SCEN-BW-590");


    @Test
    void m3ThroughM104AreImplementedAndTestedAndNothingElseIsYet() {
        RuleCoverageReport.Coverage coverage = RuleCoverageReport.compute();

        assertEquals(389, coverage.total());
        assertEquals(IMPLEMENTED_RULES, coverage.implementedIds());
        assertEquals(IMPLEMENTED_RULES, coverage.testedIds());
        assertEquals(389 - IMPLEMENTED_RULES.size(), coverage.unimplementedCount());
    }

    @Test
    void enumAndReferenceFileAreInParity() {
        RuleCoverageReport.Coverage coverage = RuleCoverageReport.compute();
        Set<String> problems = RuleCoverageReport.checkParity(coverage.allRules());
        assertTrue(problems.isEmpty(), () -> "parity problems: " + problems);
    }

    /**
     * Proves the scanner actually finds {@code RuleId.<CONST>} tokens (so the dashboard isn't
     * silently always-zero) by pointing it at a small in-memory/temp source snippet — entirely
     * separate from the real {@code src/main/java}/{@code src/test/java} trees, so this doesn't
     * affect the "everything unimplemented" assertion above.
     */
    @Test
    void scannerFindsRuleIdTokensInASourceSnippet(@TempDir Path tempDir) throws IOException {
        Path snippet = tempDir.resolve("SomeHandler.java");
        Files.writeString(snippet, """
                package example;

                class SomeHandler {
                    void handle() {
                        if (!condition()) {
                            reject(RuleId.CORE_BG_010);
                        }
                    }

                    private boolean condition() { return true; }
                    private void reject(Object id) { }
                }
                """);

        Set<String> found = RuleCoverageReport.scanReferences(tempDir, Set.of());

        assertTrue(found.contains("CORE_BG_010"));
    }

    @Test
    void scannerIgnoresExcludedFiles(@TempDir Path tempDir) throws IOException {
        Path snippet = tempDir.resolve("Excluded.java");
        Files.writeString(snippet, "class Excluded { Object x = RuleId.CORE_BG_010; }");

        Set<String> found = RuleCoverageReport.scanReferences(tempDir, Set.of("Excluded.java"));

        assertTrue(found.isEmpty());
    }
}
