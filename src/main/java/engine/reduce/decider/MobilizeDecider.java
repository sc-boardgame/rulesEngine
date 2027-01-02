package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDefId;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.BattleQuery;
import engine.query.ConstructionQuery;
import engine.query.OrderUseQuery;
import engine.query.ScenarioQuery;
import engine.query.SpecialOrderQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.query.VariantQuery;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * Mobilize-order movement ({@code MOB-BG-010}…{@code 100}, {@code 110}, {@code 120}, {@code
 * CORE-BG-040}, {@code UNIT-BG-010}/{@code 020}): the Move Units step, both intra-planet ({@code
 * Command.MoveUnit}) and cross-planet via transport ({@code Command.TransportUnit}), including
 * enemy-area entry ({@code MOB-BG-060}/{@code 090}); plus the step-close-out {@code
 * Command.PassMobilizeStep}, which hands off to {@link BattleDecider} when Move Units left the
 * acting player's units coexisting with an enemy's in some area of the planet.
 */
final class MobilizeDecider {

    private MobilizeDecider() {
    }

    /**
     * {@code RuleId.CORE_BG_040}/{@code RuleId.MOB_BG_030}: {@code move.unit()} must be {@code
     * move.player()}'s own and currently on the open {@code Frame.MobilizeFrame}'s active planet
     * ({@code Rejection.UnitNotOnActivePlanet} — no adjacency constraint applies within one
     * planet); the destination must be an <em>other</em> area than the one the unit is already in
     * ({@code Rejection.UnitAlreadyInArea}); the destination is then checked by {@link #decideDestination} exactly as {@code
     * Command.TransportUnit} checks its own.
     */
    static Decider.DecideOutcome decideMoveUnit(GameState state, Catalog catalog, Command.MoveUnit move) {
        MobilizeFrameCheck check = currentMobilizeFrame(state, move.player(), move.order());
        if (check instanceof MobilizeFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.MobilizeFrame frame = ((MobilizeFrameCheck.Ok) check).frame();

        Unit unit = state.units().get(move.unit());
        if (unit == null || !UnitQuery.controllerOf(unit).equals(move.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOwnedByPlayer(move.unit(), RuleId.MOB_BG_030));
        }
        if (!UnitLocationQuery.isOnPlanet(unit, frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOnActivePlanet(move.unit(), frame.planet(), RuleId.CORE_BG_040));
        }
        if (UnitLocationQuery.isInArea(unit, frame.planet(), move.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitAlreadyInArea(
                    move.unit(), frame.planet(), move.destAreaIndex(), RuleId.MOB_BG_030));
        }

        return decideDestination(
                state, catalog, move.player(), frame.planet(), frame.movedThisOrder(), move.unit(),
                move.destAreaIndex(), RuleId.MOB_BG_030, frame.assistModuleUsedThisOrder(), Optional.empty(),
                maelstromBlockers(state));
    }

    /**
     * {@code RuleId.MOB_BG_040}/{@code RuleId.MOB_BG_070}: {@code transport.unit()} must be
     * {@code transport.player()}'s own and currently on some planet other than the open {@code
     * Frame.MobilizeFrame}'s active planet ({@code Rejection.UnitAlreadyOnActivePlanet} — {@code
     * Command.MoveUnit} is the command for a unit already there); {@code transport.route()} must
     * connect both that planet and the active planet ({@code ConstructionQuery.routeConnectsToPlanet},
     * checked against both ends — {@code Rejection.RouteNotConnected}, mirroring {@code
     * BuildDecider}'s own use of the same query); and {@code transport.player()} must have a
     * friendly transport already on {@code route} ({@code ConstructionQuery.hasOwnTransportOnRoute}
     * — {@code Rejection.NoFriendlyTransportOnRoute}); and {@code transport.destAreaIndex()} must
     * not be blocked by an opponent's Air Support Limited Orbital Defense ({@code RuleId.MOD_BG_060},
     * {@code ConstructionQuery.blockedByLimitedOrbitalDefense} — {@code
     * Rejection.BlockedByLimitedOrbitalDefense}), unless {@code transport.useOffensiveModule()}
     * overrides it ({@code RuleId.MOD_BW_140}/{@code RuleId.MOB_BW_135}, BW7.3): the flag requires {@code
     * transport.player()} to own an Offensive module ({@code ConstructionQuery.offensiveModuleOwned}
     * — {@code Rejection.ModuleNotOwned}, checked regardless of the destination), and, only when
     * {@code destAreaIndex} genuinely contains an enemy base ({@code
     * ConstructionQuery.hasEnemyBaseInArea} — the printed trigger, independent of whether Air
     * Support would actually have blocked this move), unconditionally skips the Limited Orbital
     * Defense check and resolves the fungible transport actually used ({@code
     * ConstructionQuery.ownTransportOnRoute}) onto {@link #decideDestination}'s own trailing
     * parameter, for {@code Command.PassMobilizeStep} to destroy later. A destination with no enemy
     * base leaves the flag inert — nothing there could have blocked the move in the first place, so
     * no transport is ever named for destruction. The destination is then checked by {@link
     * #decideDestination}, identically to {@code Command.MoveUnit}'s own.
     */
    static Decider.DecideOutcome decideTransportUnit(GameState state, Catalog catalog, Command.TransportUnit transport) {
        MobilizeFrameCheck check = currentMobilizeFrame(state, transport.player(), transport.order());
        if (check instanceof MobilizeFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.MobilizeFrame frame = ((MobilizeFrameCheck.Ok) check).frame();

        Unit unit = state.units().get(transport.unit());
        if (unit == null || !UnitQuery.controllerOf(unit).equals(transport.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOwnedByPlayer(transport.unit(), RuleId.MOB_BG_040));
        }
        if (UnitLocationQuery.isOnPlanet(unit, frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitAlreadyOnActivePlanet(transport.unit(), frame.planet(), RuleId.MOB_BG_040));
        }
        Optional<UnitLocation.InArea> unitLocation = unit.inArea();
        if (unitLocation.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitHeldOnLeadershipCard(transport.unit(), RuleId.MOB_BG_040));
        }
        if (!ConstructionQuery.routeConnectsToPlanet(state, transport.route(), frame.planet())
                || !ConstructionQuery.routeConnectsToPlanet(state, transport.route(), unitLocation.get().planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.RouteNotConnected(transport.route(), RuleId.MOB_BG_040));
        }
        if (!ConstructionQuery.hasOwnTransportOnRoute(state, transport.player(), transport.route())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyTransportOnRoute(transport.route(), RuleId.MOB_BG_070));
        }
        if (ScenarioQuery.isBridgeClosed(
                state, catalog, transport.player(), frame.planet(), transport.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.BridgeClosed(
                    frame.planet(), transport.destAreaIndex(), RuleId.SCEN_BW_460));
        }
        if (transport.useOffensiveModule()
                && !ConstructionQuery.offensiveModuleOwned(state.players().get(transport.player()))) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.ModuleNotOwned(ModuleType.OFFENSIVE, RuleId.MOD_BW_140));
        }
        // RuleId.SCEN_BW_560: nor may his transports be "used to evade opposing Air Support modules".
        if (transport.useOffensiveModule() && ScenarioQuery.isUnplayedOvermind(state, transport.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_560));
        }
        boolean overridesLimitedOrbitalDefense = transport.useOffensiveModule() && ConstructionQuery.hasEnemyBaseInArea(
                state, transport.player(), frame.planet(), transport.destAreaIndex());
        if (!overridesLimitedOrbitalDefense && ConstructionQuery.blockedByLimitedOrbitalDefense(
                state, transport.player(), frame.planet(), transport.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.BlockedByLimitedOrbitalDefense(
                    frame.planet(), transport.destAreaIndex(), RuleId.MOD_BG_060));
        }
        Optional<TransportId> offensiveModuleTransportUsed = overridesLimitedOrbitalDefense
                ? ConstructionQuery.ownTransportOnRoute(state, transport.player(), transport.route())
                : Optional.empty();

        return decideDestination(
                state, catalog, transport.player(), frame.planet(), frame.movedThisOrder(), transport.unit(),
                transport.destAreaIndex(), RuleId.MOB_BG_040, frame.assistModuleUsedThisOrder(),
                offensiveModuleTransportUsed, maelstromBlockers(state));
    }

    /**
     * (Decisions D8/D12, BW9.14) the currently-open {@code Frame.ExecutionFrame}'s own {@code
     * maelstromBlockers} — always present here since {@link #currentMobilizeFrame} already
     * established a {@code Frame.MobilizeFrame} directly above one. Empty on every base-game replay
     * and every Brood War game with no Maelstrom in play, by construction.
     */
    static PSet<PlayerId> maelstromBlockers(GameState state) {
        return ((Frame.ExecutionFrame) state.flow().stack().get(1)).maelstromBlockers();
    }

    /**
     * The destination-area legality {@code Command.MoveUnit} and {@code Command.TransportUnit}
     * share verbatim once each has confirmed {@code unit}'s eligibility to move at all: first,
     * {@code unit} must not have already been relocated once this order ({@link
     * #alreadyMovedRejection}, below). Then {@code destAreaIndex} must be a valid area of {@code
     * frame.planet()} ({@code Rejection.AreaIndexOutOfRange}, cited with whichever {@code rule}
     * names the calling command's own move-legality rule). An enemy area — units, a base or an
     * installation — is refused if {@code player} already entered a <em>different</em> one this
     * order ({@code RuleId.MOB_BG_060}, {@code ConstructionQuery.isSecondEnemyArea}; {@code
     * Rejection.SecondEnemyAreaThisOrder}). A destination with no enemy unit
     * present — friendly, empty, or occupied only by an enemy base ({@code RuleId.MOB_BG_010}: a
     * base alone never triggers a battle, {@code ConstructionQuery.hasEnemyUnitInArea}) — is
     * checked against the ordinary {@code RuleId.UNIT_BG_010} per-area limit. A destination with an
     * enemy unit present is an attack, subject to {@code RuleId.MOB_BG_090} — {@code
     * player}'s own unit count already there, plus this move, must stay within the area's printed
     * limit <em>plus {@code ConstructionQuery.attackerUnitLimitBonus}</em> (printed +2, or +3 with
     * BW9.13's Pneumatic Carapace; controller-filtered {@code
     * ConstructionQuery.effectiveOwnUnitCountInAreaExcluding}, so a unit already occupying its own
     * destination isn't double-counted and the defender's own units present don't count against
     * the attacker).
     *
     * <p>F6 (BW6): parameterized over {@code planet}/{@code movedThisOrder} directly rather than a
     * concrete {@code Frame.MobilizeFrame}, so {@code DefendDecider}'s own narrower Move Units
     * sibling — {@code DEF-BW-030}, reachable from a {@code Frame.DefendFrame} sitting directly
     * above a {@code Frame.PlanningFrame} rather than a {@code Frame.MobilizeFrame} above an {@code
     * ExecutionFrame} — can reuse this exact legality logic instead of re-deriving it. Both callers
     * pass their own frame's own two fields straight through.
     *
     * <p>BW7.2, {@code RuleId.MOD_BW_130}: the ordinary per-area limit and {@code MOB-BG-090}'s own
     * expanded one are both checked against {@code ConstructionQuery.effectiveOwnUnitCountInAreaExcluding}
     * rather than the raw count, so the Assist module's static clause (one already-present Assist
     * unit never counts toward either limit) applies uniformly. The {@code MOB-BG-090} branch alone
     * also carries the module's narrower <em>attacking</em> clause — a single <em>arriving</em>
     * Assist unit exempted from the limit too, at most once per order ({@code
     * assistModuleUsedThisOrder}, read off the caller's own frame; {@code DefendDecider}'s calls
     * pass {@code false} — DEF-BW-020's destination is always friendly, so this branch is
     * structurally unreachable there, same reasoning as the Limited Orbital Defense check above).
     * {@link Event.UnitMoved#usedAssistModuleForAttack} carries whichever {@code decide} judged.
     *
     * <p>{@code offensiveModuleTransportUsed} ({@code RuleId.MOD_BW_140}, BW7.3): passed straight
     * through onto the returned {@link Event.UnitMoved} when the move succeeds — {@code
     * MobilizeDecider.decideTransportUnit} is the only caller that ever resolves a non-empty value;
     * every other caller (this class's own {@code Command.MoveUnit}, {@code
     * Command.UseRecall}, {@code DefendDecider}'s both callers) passes {@code Optional.empty()}.
     *
     * <p>{@code maelstromBlockers} (Decisions D8/D12, BW9.14, {@code KEY-BG-120}): before any of the
     * checks above, {@code destAreaIndex} is refused ({@code Rejection.BlockedByMaelstrom}) if it
     * currently holds a Dark Archon belonging to any player in this set — recomputed live against
     * the real board on every call, never snapshotted, so a Dark Archon that arrives or leaves
     * mid-order changes the answer on the very next move. Always empty for {@code DefendDecider}'s
     * own two callers (D12's reaction window is Execution-Phase-only; {@code Frame.DefendFrame}
     * never sits above an {@code Frame.ExecutionFrame}).
     */
    static Decider.DecideOutcome decideDestination(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, PSet<UnitId> movedThisOrder,
            UnitId unit, int destAreaIndex, RuleId rule, boolean assistModuleUsedThisOrder,
            Optional<TransportId> offensiveModuleTransportUsed, PSet<PlayerId> maelstromBlockers) {
        Optional<Rejection> alreadyMoved = alreadyMovedRejection(movedThisOrder, unit, rule);
        if (alreadyMoved.isPresent()) {
            return new Decider.DecideOutcome.Refused(alreadyMoved.get());
        }
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
        if (destAreaIndex < 0 || destAreaIndex >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(planet, destAreaIndex, rule));
        }
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType unitType = catalog.units().get(unit.type()).type();
        if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(destAreaIndex), unitType)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaRestrictsUnitType(planet, destAreaIndex, RuleId.UNIT_BW_015));
        }
        if (VariantQuery.isHeldByTeammate(state, player, planet, destAreaIndex)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaHeldByTeammate(planet, destAreaIndex, RuleId.VAR_BG_080));
        }
        if (ScenarioQuery.isOvermindsArea(state, player, planet, destAreaIndex)) {
            return new Decider.DecideOutcome.Refused(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_550));
        }
        Optional<Rejection> blocked = maelstromRejection(state, catalog, maelstromBlockers, planet, destAreaIndex, rule);
        if (blocked.isPresent()) {
            return new Decider.DecideOutcome.Refused(blocked.get());
        }
        if (ConstructionQuery.isSecondEnemyArea(state, player, planet, movedThisOrder, destAreaIndex)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SecondEnemyAreaThisOrder(planet, destAreaIndex, RuleId.MOB_BG_060));
        }
        int limit = planetDef.unitLimitPerArea().get(destAreaIndex);
        RuleId limitRule = RuleId.UNIT_BG_010;
        boolean attacking = false;
        if (ConstructionQuery.hasEnemyUnitInArea(state, player, planet, destAreaIndex)) {
            limit += ConstructionQuery.attackerUnitLimitBonus(state, catalog, player);
            limitRule = RuleId.MOB_BG_090;
            attacking = true;
        }
        boolean usedAssistModuleForAttack = attacking && !assistModuleUsedThisOrder
                && ConstructionQuery.assistModuleOwned(state.players().get(player))
                && BattleQuery.hasAssist(catalog, unit);
        int projected =
                ConstructionQuery.effectiveOwnUnitCountInAreaExcluding(state, catalog, player, planet, destAreaIndex, unit)
                        + 1 - (usedAssistModuleForAttack ? 1 : 0);
        if (projected > limit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaUnitLimitExceeded(planet, destAreaIndex, limit, limitRule));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.UnitMoved(
                unit, planet, destAreaIndex, usedAssistModuleForAttack, offensiveModuleTransportUsed)));
    }

    /**
     * (Decisions D8/D12, BW9.14, {@code KEY-BG-120}) {@code Rejection.BlockedByMaelstrom} if {@code
     * destAreaIndex} currently holds a Dark Archon of any player in {@code maelstromBlockers}.
     * Shared with {@code LeadershipDecider}'s Covert Operations move-off-card, which follows the
     * same Move Units destination rules.
     */
    static Optional<Rejection> maelstromRejection(
            GameState state, Catalog catalog, PSet<PlayerId> maelstromBlockers, PlanetId planet, int destAreaIndex,
            RuleId rule) {
        if (!maelstromBlockers.isEmpty()) {
            UnitDefId blockedUnitType = maelstromBlockedUnitType(catalog);
            for (PlayerId blocker : maelstromBlockers) {
                if (hasFriendlyUnitOfTypeInArea(state, blocker, planet, destAreaIndex, blockedUnitType)) {
                    return Optional.of(new Rejection.BlockedByMaelstrom(planet, destAreaIndex, rule));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * {@code unit} must not already be in {@code movedThisOrder} — each unit may be relocated (by
     * {@code Command.MoveUnit}, {@code TransportUnit}, or {@code UseRecall}, or their Defend-order
     * siblings) at most once per order's Move Units step ({@code Rejection.UnitAlreadyMovedThisOrder}).
     * Shared by {@link #decideDestination} and {@link #decideUseRecall} so both paths — and their
     * combinations — are covered by one check.
     */
    private static Optional<Rejection> alreadyMovedRejection(PSet<UnitId> movedThisOrder, UnitId unit, RuleId rule) {
        if (movedThisOrder.contains(unit)) {
            return Optional.of(new Rejection.UnitAlreadyMovedThisOrder(unit, rule));
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.MOB_BG_130} — the Terran racial ability Liftoff: {@code lift.player()} must be
     * a {@link Race#TERRAN} faction ({@code Rejection.RaceLacksAbility}); {@code lift.base()} must
     * be his own ({@code Rejection.BaseNotOwnedByPlayer}, reused verbatim from {@code
     * Command.DestroyBase}) and currently on the open {@code Frame.MobilizeFrame}'s active planet
     * ({@code Rejection.BaseNotOnActivePlanet}, mirroring {@code Rejection.UnitNotOnActivePlanet});
     * {@code lift.destAreaIndex()} must be a valid area of that planet ({@code
     * Rejection.AreaIndexOutOfRange}) that is genuinely friendly ({@code
     * ConstructionQuery.isFriendlyArea}, {@code RuleId.CORE_BG_030}) — an empty area is refused
     * ({@code Rejection.AreaNotFriendly}), unlike {@code Command.MoveUnit}'s destination. Before all
     * that a unit must have moved in this order ({@code Rejection.NoUnitMovedYet}): without one the
     * order is not executed at all ({@code RuleId.EXEC_BG_055}).
     */
    static Decider.DecideOutcome decideLiftBase(GameState state, Catalog catalog, Command.LiftBase lift) {
        MobilizeFrameCheck check = currentMobilizeFrame(state, lift.player(), lift.order());
        if (check instanceof MobilizeFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.MobilizeFrame frame = ((MobilizeFrameCheck.Ok) check).frame();

        Player player = state.players().get(lift.player());
        if (player.faction().race() != Race.TERRAN) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.RaceLacksAbility(player.faction().race(), RuleId.MOB_BG_130));
        }

        Base base = state.bases().get(lift.base());
        if (base == null || !base.id().owner().equals(lift.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.BaseNotOwnedByPlayer(lift.base(), RuleId.MOB_BG_130));
        }
        if (!base.planet().equals(frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.BaseNotOnActivePlanet(lift.base(), frame.planet(), RuleId.MOB_BG_130));
        }
        if (frame.movedThisOrder().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoUnitMovedYet(lift.order(), RuleId.MOB_BG_130));
        }

        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        if (lift.destAreaIndex() < 0 || lift.destAreaIndex() >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(frame.planet(), lift.destAreaIndex(), RuleId.MOB_BG_130));
        }
        if (!AreaRestrictionQuery.permitsBaseOrInstallation(planetDef.areas().get(lift.destAreaIndex()))) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsBaseOrInstallation(
                    frame.planet(), lift.destAreaIndex(), RuleId.UNIT_BW_017));
        }
        if (ScenarioQuery.isBaseForbidden(state, catalog, frame.planet(), lift.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsBaseOrInstallation(
                    frame.planet(), lift.destAreaIndex(), RuleId.SCEN_BW_460));
        }
        if (!ConstructionQuery.isFriendlyArea(state, lift.player(), frame.planet(), lift.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaNotFriendly(frame.planet(), lift.destAreaIndex(), RuleId.MOB_BG_130));
        }

        return new Decider.DecideOutcome.Decided(
                List.of(new Event.BaseMoved(lift.base(), frame.planet(), lift.destAreaIndex())));
    }

    /**
     * {@code KEY-BG-130} (Recall): {@code use.player()} must own Recall in his {@code
     * Player.playAreaTechnologies}, and the open {@code Frame.MobilizeFrame.recallUsed} must not
     * already be {@code true} ({@code Rejection.RecallAlreadyUsed} — usable at most once per
     * order). {@code use.unit()} must be his own, on any planet (no adjacency or same-planet
     * restriction, unlike {@code Command.MoveUnit}/{@code TransportUnit}); {@code
     * use.destAreaIndex()} must be a valid area of the active planet containing one of his own
     * Arbiters (the card's own printed destination condition, checked directly rather than via
     * {@code ConstructionQuery.isFriendlyOrEmptyArea} — an owned Arbiter there already implies a
     * legal destination) and stay within {@code UNIT-BG-010}'s ordinary per-area limit (no printed
     * exception the way {@code MOB-BG-090}'s enemy-area allowance is). Emits {@code
     * Event.UnitMoved} (reused verbatim) then {@code Event.RecallUsed}. Also refused if {@code
     * use.unit()} already relocated once this order ({@code alreadyMovedRejection}) — the same
     * once-per-unit-per-order rule {@code Command.MoveUnit}/{@code TransportUnit} obey — and if the
     * area would be this order's second enemy area ({@code RuleId.MOB_BG_060}): the card waives
     * adjacency and transports, not that cap.
     */
    static Decider.DecideOutcome decideUseRecall(GameState state, Catalog catalog, Command.UseRecall use) {
        MobilizeFrameCheck check = currentMobilizeFrame(state, use.player(), use.order());
        if (check instanceof MobilizeFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.MobilizeFrame frame = ((MobilizeFrameCheck.Ok) check).frame();
        if (frame.recallUsed()) {
            return new Decider.DecideOutcome.Refused(new Rejection.RecallAlreadyUsed(RuleId.KEY_BG_130));
        }
        Optional<Rejection> alreadyMoved = alreadyMovedRejection(frame.movedThisOrder(), use.unit(), RuleId.KEY_BG_130);
        if (alreadyMoved.isPresent()) {
            return new Decider.DecideOutcome.Refused(alreadyMoved.get());
        }

        Player player = state.players().get(use.player());
        Optional<Ability.RecallsOneUnit> recall = ownedRecallAbility(catalog, player);
        if (recall.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.RecallNotOwned(RuleId.KEY_BG_130));
        }

        Unit unit = state.units().get(use.unit());
        if (unit == null || !UnitQuery.controllerOf(unit).equals(use.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotOwnedByPlayer(use.unit(), RuleId.KEY_BG_130));
        }

        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        if (use.destAreaIndex() < 0 || use.destAreaIndex() >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(frame.planet(), use.destAreaIndex(), RuleId.KEY_BG_130));
        }
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType recalledUnitType = catalog.units().get(use.unit().type()).type();
        if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(use.destAreaIndex()), recalledUnitType)) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsUnitType(
                    frame.planet(), use.destAreaIndex(), RuleId.UNIT_BW_015));
        }
        if (!hasFriendlyUnitOfTypeInArea(
                state, use.player(), frame.planet(), use.destAreaIndex(), recall.get().destinationRequiresUnit())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyArbiterInArea(frame.planet(), use.destAreaIndex(), RuleId.KEY_BG_130));
        }
        if (ConstructionQuery.isSecondEnemyArea(
                state, use.player(), frame.planet(), frame.movedThisOrder(), use.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.SecondEnemyAreaThisOrder(
                    frame.planet(), use.destAreaIndex(), RuleId.MOB_BG_060));
        }
        int limit = planetDef.unitLimitPerArea().get(use.destAreaIndex());
        int projected = ConstructionQuery.effectiveOwnUnitCountInAreaExcluding(
                state, catalog, use.player(), frame.planet(), use.destAreaIndex(), use.unit()) + 1;
        if (projected > limit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaUnitLimitExceeded(frame.planet(), use.destAreaIndex(), limit, RuleId.UNIT_BG_010));
        }

        return new Decider.DecideOutcome.Decided(List.of(
                new Event.UnitMoved(use.unit(), frame.planet(), use.destAreaIndex()),
                new Event.RecallUsed(use.order())));
    }

    /** {@code player}'s own owned {@code Ability.RecallsOneUnit}, if any of his {@code Player.playAreaTechnologies} carries one. */
    private static Optional<Ability.RecallsOneUnit> ownedRecallAbility(Catalog catalog, Player player) {
        for (CardId card : player.playAreaTechnologies()) {
            if (catalog.cards().get(card) instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect) {
                for (Ability ability : effect.abilities()) {
                    if (ability instanceof Ability.RecallsOneUnit recall) {
                        return Optional.of(recall);
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** Whether {@code player} controls a unit of exactly {@code type} in this exact area — Recall's own printed destination condition. */
    private static boolean hasFriendlyUnitOfTypeInArea(
            GameState state, PlayerId player, PlanetId planet, int areaIndex, UnitDefId type) {
        for (Unit unit : state.units().values()) {
            if (UnitQuery.controllerOf(unit).equals(player) && UnitLocationQuery.isInArea(unit, planet, areaIndex)
                    && unit.id().type().equals(type)) {
                return true;
            }
        }
        return false;
    }

    /**
     * (Decisions D8/D12, BW9.14) the unit type Protoss Maelstrom's own printed ability blocks
     * movement into — Dark Archon — read as a catalog-wide fact rather than from any specific
     * owner's current {@code Player.playAreaTechnologies}, since by the time this runs the card that
     * granted a live block has already left the play area ({@code KEY-BG-120}'s own cost); the
     * ability's printed target unit is invariant catalog data regardless of who currently owns (or
     * no longer owns) the one card that carries it.
     */
    private static UnitDefId maelstromBlockedUnitType(Catalog catalog) {
        for (CardDef card : catalog.cards().values()) {
            if (card instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect) {
                for (Ability ability : effect.abilities()) {
                    if (ability instanceof Ability.BlocksOpposingMobilizeIntoOwnUnitAreas blocks) {
                        return blocks.requiredUnit();
                    }
                }
            }
        }
        throw new IllegalStateException(
                "Maelstrom blockers pending but no Ability.BlocksOpposingMobilizeIntoOwnUnitAreas in catalog");
    }

    /**
     * {@code RuleId.MOB_BG_020}: Move Units is a Mobilize order's only interactive sub-step. If
     * Move Units left {@code pass.player()}'s units coexisting with some other player's in an area
     * of the planet ({@code ConstructionQuery.enemyEngagementArea} — at most one such area can
     * exist, {@code MOB-BG-060}), {@link BattleDecider#battleInitEvents} inserts the real Steps 1–4
     * of the battle sequence and this command's own {@code decide} call ends there, leaving {@code
     * Frame.BattleFrame} genuinely open for {@code Command.PairSkirmish}/{@code
     * ConfirmArrangement}/etc. — the order is <em>not</em> returned yet, since the battle it just
     * started isn't over; {@code Decider}'s own auto-transition loop closes the order out once the
     * battle itself concludes ({@code BattleDecider.autoTransition}). Otherwise (no engagement)
     * this emits a bare {@code Event.OrderReturned}, exactly like ordinary order resolution does —
     * {@code Decider.closeOrderTail} supplies the turn-advance-or-phase-end tail. An order that moved
     * no unit ends with the Event-card option instead ({@code RuleId.EXEC_BG_055}).
     *
     * <p>{@code RuleId.MOD_BW_140}/{@code RuleId.MOB_BW_135} (BW7.3): whichever transports the Offensive
     * module spent this order ({@code frame.offensiveModuleTransportsUsedThisOrder()}) are
     * destroyed first, via one {@code Event.TransportDestroyed} per transport — a mandatory,
     * order-scoped consequence of the whole maneuver rather than of each individual {@code
     * Command.TransportUnit}, prepended ahead of either branch below.
     */
    static Decider.DecideOutcome decidePassMobilizeStep(GameState state, Catalog catalog, Command.PassMobilizeStep pass) {
        MobilizeFrameCheck check = currentMobilizeFrame(state, pass.player(), pass.order());
        if (check instanceof MobilizeFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.MobilizeFrame frame = ((MobilizeFrameCheck.Ok) check).frame();
        List<Event> events = new ArrayList<>();
        for (TransportId transport : frame.offensiveModuleTransportsUsedThisOrder()) {
            events.add(new Event.TransportDestroyed(pass.player(), transport));
        }
        if (ScenarioQuery.isUnplayedOvermind(state, pass.player())) {
            events.addAll(ScenarioDecider.overrun(state, frame.planet()));
            events.add(new Event.OrderReturned(pass.order(), frame.planet()));
            return new Decider.DecideOutcome.Decided(events);
        }
        List<Event> battleInit = BattleDecider.battleInitEvents(state, catalog, pass.order(), pass.player(), frame.planet());
        if (!battleInit.isEmpty()) {
            events.addAll(battleInit);
            return new Decider.DecideOutcome.Decided(events);
        }
        if (OrderUseQuery.endingDrawsEventCard(state, pass.player())) {
            events.addAll(ExecutionDecider.closeUnusedOrder(state, pass.order(), frame.planet()));
            return new Decider.DecideOutcome.Decided(events);
        }
        events.add(new Event.OrderReturned(pass.order(), frame.planet(),
                SpecialOrderQuery.returnsToSpecialOrderPool(state, catalog, pass.order(), frame.planet())));
        return new Decider.DecideOutcome.Decided(events);
    }

    /** Why {@code player} is not executing Mobilize {@code order} right now, if he is not. */
    static Optional<Rejection> noMobilizeInProgress(GameState state, PlayerId player, OrderId order) {
        return currentMobilizeFrame(state, player, order) instanceof MobilizeFrameCheck.Refused refused
                ? Optional.of(refused.rejection()) : Optional.empty();
    }

    /** Rule evaluation's result for locating the open mobilize frame: the frame itself, or why there isn't one. */
    private sealed interface MobilizeFrameCheck {
        record Ok(Frame.MobilizeFrame frame) implements MobilizeFrameCheck {
        }

        record Refused(Rejection rejection) implements MobilizeFrameCheck {
        }
    }

    /**
     * The shared frame-lookup every Mobilize command needs: a {@code Frame.MobilizeFrame} for
     * exactly {@code order} is open on top of the stack (else {@code
     * Rejection.NoMobilizeInProgress}, {@code RuleId.MOB_BG_010}), belonging to {@code player}
     * (else {@code Rejection.NotYourTurn}, {@code RuleId.EXEC_BG_010}, reading "current" off the
     * {@code ExecutionFrame} the mobilize frame always sits directly above) — mirrors {@code
     * BuildDecider#currentBuildFrame} exactly.
     */
    private static MobilizeFrameCheck currentMobilizeFrame(GameState state, PlayerId player, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.MobilizeFrame mobilizeFrame)
                || !mobilizeFrame.order().equals(order)) {
            return new MobilizeFrameCheck.Refused(new Rejection.NoMobilizeInProgress(order, RuleId.MOB_BG_010));
        }
        Frame.ExecutionFrame executionFrame = (Frame.ExecutionFrame) stack.get(1);
        if (!executionFrame.current().equals(player)) {
            return new MobilizeFrameCheck.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), player, RuleId.EXEC_BG_010));
        }
        return new MobilizeFrameCheck.Ok(mobilizeFrame);
    }
}
