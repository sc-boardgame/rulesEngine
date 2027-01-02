package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.AreaDef;
import engine.catalog.Catalog;
import engine.catalog.InstallationDefId;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.BattleQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.ScenarioQuery;
import engine.query.SpecialOrderQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.BattleOutcome;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.InstallationId;
import engine.state.OrderId;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.RouteId;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;
import org.pcollections.PSet;

/**
 * {@code BTL-BG-010}'s Steps 9–10, once every skirmish is resolved: {@link
 * BattleDecider#autoTransitionSplash} reaches {@link #concludeBattleOutcome} once every triggered
 * splash-damage entry has cleared, which classifies the outcome, opens whichever retreat it owes
 * ({@code Command.Retreat}) and whichever cloak-withdrawal pauses a skirmish still left mid-resolution
 * ({@code Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal}), and {@link #concludeBattle}
 * closes the battle out once nothing further is pending.
 */
final class BattleOutcomeDecider {

    private BattleOutcomeDecider() {
    }

    /**
     * {@code RuleId.BTL_BG_250} (Steps 8–9): {@code Decider}'s own auto-transition loop's
     * router arm ({@code BattleDecider.autoTransitionSplash}) reaches this once every triggered
     * splash-damage casualty is resolved ({@code BTL-BG-240},
     * {@code frame.triggeredSplash()} vacuously empty when nothing ever triggered), opens Step 9,
     * classifies the outcome from both sides' surviving units in the contested area ({@link
     * Event.BattleOutcomeDetermined} — {@code decide} judges, the event just carries the verdict;
     * see {@link #classify}), then either leaves nothing further owed (no retreat owed, {@code
     * RuleId.BTL_BG_270}/{@code RuleId.BTL_BG_280} — {@code autoTransition}'s own third arm
     * concludes the battle on the very next loop iteration, once {@code pendingRetreat} is seen
     * still empty) or hands off to whichever retreat the outcome requires ({@code
     * RuleId.BTL_BG_260}'s excess-only retreat, {@code RuleId.BTL_BG_290}'s full mandatory one —
     * owed by the defender instead of the attacker under {@code KEY-BG-100}'s Assist exception, see
     * {@link #retreatingSide}) — see {@link #requiredRetreatCount}. This never looks back at its
     * own not-yet-applied events: it only ever runs *after* the prior loop iteration's own {@code
     * Applier.applyAll} has already folded {@code Event.UnitDestroyed}/{@code
     * Event.SkirmishResolved}/{@code Event.SplashCasualtyResolved} (which already move every
     * placed/triggered card to its owner's discard pile or Technology deck — see {@code
     * BattleApplier.applySkirmishResolved}/{@code applySplashCasualtyResolved}), so {@code
     * state.units()}/{@code state.players()} are already accurate.
     */
    static List<Event> concludeBattleOutcome(GameState state, Catalog catalog, Frame.BattleFrame frame) {
        List<Event> events = new ArrayList<>();
        events.add(new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS));

        List<UnitId> attackerSurvivors = survivors(state, frame, frame.attacker());
        List<UnitId> defenderSurvivors = survivors(state, frame, frame.defender());

        BattleOutcome outcome = classify(catalog, attackerSurvivors, defenderSurvivors);
        events.add(new Event.BattleOutcomeDetermined(frame.order(), outcome));

        BattleSide retreatingSide = retreatingSide(outcome);
        if (retreatingSide == null) {
            return events;
        }
        PlayerId retreatingPlayer = retreatingSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        List<UnitId> retreatingSurvivors = retreatingSide == BattleSide.ATTACKER ? attackerSurvivors : defenderSurvivors;

        int requiredRetreatCount =
                requiredRetreatCount(state, catalog, frame, outcome, retreatingPlayer, retreatingSurvivors.size());
        if (requiredRetreatCount == 0) {
            return events;
        }
        if (!hasAnyRetreatDestination(state, catalog, retreatingPlayer, frame.planet(), frame.areaIndex())) {
            if (outcome == BattleOutcome.ATTACKER_WINS) {
                loseAttackerExcess(state, frame, requiredRetreatCount, events);
                return events;
            }
            for (UnitId unit : retreatingSurvivors) {
                events.add(new Event.UnitDestroyed(retreatingPlayer, unit,
                        new UnitLossCause.CouldNotLeave(UnitLossCause.Obstacle.NO_AREA)));
            }
            if (retreatingSide == BattleSide.DEFENDER) {
                openAttackerExcessRetreat(Applier.applyAll(state, events), catalog, frame, events);
            }
            return events;
        }
        events.add(new Event.RetreatPending(frame.order(), retreatingSide, requiredRetreatCount));
        return events;
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.UNIT_BG_010}: how many of the attacker's own units in
     * the contested area exceed its printed unit limit once the defender is gone ({@code
     * MOB-BG-090}'s +2 allowance ends with the battle), less {@code MOD-BW-130}'s Assist-module
     * discount — the same count {@link #requiredRetreatCount} owes for {@code ATTACKER_WINS}.
     */
    static int attackerExcess(GameState state, Catalog catalog, Frame.BattleFrame frame) {
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        int limit = planetDef.unitLimitPerArea().get(frame.areaIndex());
        int count = BattleQuery.unitsInContestedArea(state, frame, frame.attacker()).size();
        int discount = ConstructionQuery.assistModuleDiscount(state, catalog, frame.attacker(), frame.planet(), frame.areaIndex());
        return Math.max(0, (count - discount) - limit);
    }

    /**
     * {@code RuleId.BTL_BG_260}: the attacker is victorious by {@code KEY-BG-100}'s Assist exception
     * ({@code BTL-BG-290}), and {@code after} is the state once the defender's own retreat (or its
     * {@code BTL-BG-310} destruction) has resolved. The attacker now solely occupies the area, so
     * he owes {@code BTL-BG-260}'s excess-only retreat exactly as an ordinary {@code ATTACKER_WINS}
     * does — without this, an attack made at {@code MOB-BG-090}'s limit-plus-two stayed over the
     * limit for the rest of the game (ui-browser#98). Appends {@link Event.RetreatPending} for the
     * attacker and returns {@code true} when he has somewhere to retreat to; otherwise the excess is
     * lost ({@link #loseAttackerExcess}). Returns {@code false} when nothing is in excess.
     */
    private static boolean openAttackerExcessRetreat(
            GameState after, Catalog catalog, Frame.BattleFrame frame, List<Event> events) {
        int excess = attackerExcess(after, catalog, frame);
        if (excess == 0) {
            return false;
        }
        if (!hasAnyRetreatDestination(after, catalog, frame.attacker(), frame.planet(), frame.areaIndex())) {
            return loseAttackerExcess(after, frame, excess, events);
        }
        events.add(new Event.RetreatPending(frame.order(), BattleSide.ATTACKER, excess));
        return true;
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310}: the attacker must lose {@code excess} of
     * his own units in the contested area, and {@code docs/reference/Ambiguous_rules_HQ_revised.pdf}
     * ("Retreat Event Card") lets him decide which. Appends {@link Event.ExcessUnitLossPending} and
     * returns {@code true}; when his units there are all alike there is nothing to decide, so it
     * destroys them directly and returns {@code false}.
     */
    static boolean loseAttackerExcess(GameState state, Frame.BattleFrame frame, int excess, List<Event> events) {
        List<UnitId> attackers = BattleQuery.unitsInContestedArea(state, frame, frame.attacker());
        if (!allAlike(state, attackers)) {
            events.add(new Event.ExcessUnitLossPending(frame.order(), BattleSide.ATTACKER, excess));
            return true;
        }
        for (UnitId unit : attackers.subList(0, excess)) {
            events.add(new Event.UnitDestroyed(frame.attacker(), unit, new UnitLossCause.OverUnitLimit()));
        }
        return false;
    }

    /** {@code RuleId.BTL_BG_310}: why a unit of {@code type} that had to go to {@code destination} was lost instead. */
    static UnitLossCause couldNotEnter(AreaDef destination, UnitType type) {
        return new UnitLossCause.CouldNotLeave(AreaRestrictionQuery.permitsUnit(destination, type)
                ? UnitLossCause.Obstacle.AREA_FULL : UnitLossCause.Obstacle.AREA_RESTRICTED);
    }

    /** Whether {@code units} differ in nothing but their figure number: same owner and type, and no hero or mind-controlled unit apart from the rest. */
    private static boolean allAlike(GameState state, List<UnitId> units) {
        return units.stream()
                .map(id -> state.units().get(id))
                .map(unit -> List.of(unit.id().owner(), unit.id().type(), unit.heroFrom(), unit.mindControlledBy()))
                .distinct()
                .count() <= 1;
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310} (Step 9): {@code destroy.player()} must be
     * whichever side the open {@code Frame.BattleFrame.pendingExcessUnitLoss} names, and {@code
     * destroy.units()} exactly that many of his own units in the contested area. A choice that would
     * leave the area over its unit limit is refused, which only happens when it gives up the one
     * Assist unit {@code MOD-BW-130} doesn't count. Closes the battle once resolved.
     */
    static Decider.DecideOutcome decideDestroyExcessUnits(
            GameState state, Catalog catalog, Command.DestroyExcessUnits destroy) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, destroy.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.pendingExcessUnitLoss().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoExcessUnitLossPending(RuleId.BTL_BG_260));
        }
        PendingBattleDecision.ExcessUnitLoss pending = frame.pendingExcessUnitLoss().get();
        PlayerId expected = pending.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!destroy.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, destroy.player(), RuleId.BTL_BG_260));
        }
        List<UnitId> units = destroy.units();
        if (units.size() != pending.requiredCount() || new HashSet<>(units).size() != units.size()) {
            return new Decider.DecideOutcome.Refused(new Rejection.RetreatUnitCountMismatch(
                    pending.requiredCount(), units.size(), RuleId.BTL_BG_260));
        }
        List<UnitId> inArea = BattleQuery.unitsInContestedArea(state, frame, destroy.player());
        List<Event> events = new ArrayList<>();
        for (UnitId unit : units) {
            if (!inArea.contains(unit)) {
                return new Decider.DecideOutcome.Refused(new Rejection.UnitNotInContestedArea(
                        unit, frame.planet(), frame.areaIndex(), RuleId.BTL_BG_260));
            }
            events.add(new Event.UnitDestroyed(destroy.player(), unit, new UnitLossCause.OverUnitLimit()));
        }
        GameState after = Applier.applyAll(state, events);
        if (attackerExcess(after, catalog, frame) > 0) {
            int limit = catalog.planets().get(new PlanetDefId(frame.planet().name()))
                    .unitLimitPerArea().get(frame.areaIndex());
            return new Decider.DecideOutcome.Refused(new Rejection.AreaUnitLimitExceeded(
                    frame.planet(), frame.areaIndex(), limit, RuleId.BTL_BG_260));
        }
        return new Decider.DecideOutcome.Decided(concludeBattle(after, catalog, frame, events));
    }

    /**
     * {@code controller}'s own units in {@code frame}'s contested area. Reads {@code state}
     * directly with no "destroyed so far this call" bookkeeping: {@link #concludeBattleOutcome}
     * only ever runs after the prior auto-transition loop iteration's own destruction/resolution
     * events are already folded, so {@code state.units()} is already accurate — see that method's
     * own Javadoc.
     */
    private static List<UnitId> survivors(GameState state, Frame.BattleFrame frame, PlayerId controller) {
        return BattleQuery.unitsInContestedArea(state, frame, controller);
    }

    /**
     * {@code RuleId.CBT_BG_030}'s own end-of-battle definition ("a battle ends once all its
     * skirmishes are resolved: if no defending units remain the attacker is victorious; if any
     * remain the defender is victorious and the attacker must retreat"), refined to the five
     * concrete outcomes both survivor lists imply: {@code RuleId.BTL_BG_290} (both sides have
     * survivors — or, {@code RuleId.KEY_BG_100}'s exception, both sides have survivors but every one
     * of the defender's own has Assist), {@code RuleId.BTL_BG_260} (only the attacker does), {@code
     * RuleId.BTL_BG_270} (only the defender does), or {@code RuleId.BTL_BG_280} (neither does — the
     * area is empty).
     */
    private static BattleOutcome classify(
            Catalog catalog, List<UnitId> attackerSurvivors, List<UnitId> defenderSurvivors) {
        boolean attackerAlive = !attackerSurvivors.isEmpty();
        boolean defenderAlive = !defenderSurvivors.isEmpty();
        if (attackerAlive && defenderAlive) {
            boolean allDefenderSurvivorsHaveAssist = defenderSurvivors.stream()
                    .allMatch(unit -> BattleQuery.hasAssist(catalog, unit));
            return allDefenderSurvivorsHaveAssist
                    ? BattleOutcome.ATTACKER_WINS_BY_DEFENDER_ASSIST : BattleOutcome.BOTH_SURVIVE;
        }
        if (attackerAlive) {
            return BattleOutcome.ATTACKER_WINS;
        }
        if (defenderAlive) {
            return BattleOutcome.DEFENDER_WINS_BY_SURVIVAL;
        }
        return BattleOutcome.MUTUAL_DESTRUCTION;
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290}/{@code RuleId.KEY_BG_100}: which side
     * owes a retreat for {@code outcome} — the attacker for the ordinary {@code BOTH_SURVIVE}/{@code
     * ATTACKER_WINS} cases (the latter often owing none at all, see {@link #requiredRetreatCount}),
     * the defender for {@code BTL-BG-290}'s Assist exception, or {@code null} when neither owes one
     * ({@code DEFENDER_WINS_BY_SURVIVAL}/{@code MUTUAL_DESTRUCTION} — no attacking survivors either
     * way).
     */
    private static BattleSide retreatingSide(BattleOutcome outcome) {
        return switch (outcome) {
            case BOTH_SURVIVE, ATTACKER_WINS -> BattleSide.ATTACKER;
            case ATTACKER_WINS_BY_DEFENDER_ASSIST -> BattleSide.DEFENDER;
            case DEFENDER_WINS_BY_SURVIVAL, MUTUAL_DESTRUCTION -> null;
        };
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290}: how many of the retreating side's own
     * {@code retreatingSurvivorCount} units in the contested area must retreat — every one of them
     * ({@code BOTH_SURVIVE}, or {@code KEY-BG-100}'s exception, {@code
     * ATTACKER_WINS_BY_DEFENDER_ASSIST} — {@code retreatingSurvivorCount} is already the defender's
     * own count there, per {@link #retreatingSide}), just the amount over the area's own printed
     * unit limit ({@code ATTACKER_WINS}, never negative — only the attacker ever retreats for this
     * one), or none at all ({@code DEFENDER_WINS_BY_SURVIVAL}/{@code MUTUAL_DESTRUCTION} — {@link
     * #retreatingSide} already returns {@code null} for both, so {@link #concludeBattleOutcome}
     * never actually reaches this method for them; the switch still names them for exhaustiveness).
     * {@code RuleId.MOD_BW_130} (BW7.2): the {@code ATTACKER_WINS} branch discounts {@code
     * retreatingSurvivorCount} itself via {@code ConstructionQuery.assistModuleDiscount} (a
     * discount on the count, not a bump on the limit — the same shape every other area-occupancy
     * check in this file uses), so one of {@code retreatingPlayer}'s own Assist units surviving in
     * the contested area doesn't count against the excess either.
     */
    private static int requiredRetreatCount(
            GameState state, Catalog catalog, Frame.BattleFrame frame, BattleOutcome outcome,
            PlayerId retreatingPlayer, int retreatingSurvivorCount) {
        return switch (outcome) {
            case BOTH_SURVIVE, ATTACKER_WINS_BY_DEFENDER_ASSIST -> retreatingSurvivorCount;
            case ATTACKER_WINS -> {
                PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
                int limit = planetDef.unitLimitPerArea().get(frame.areaIndex());
                int discount = ConstructionQuery.assistModuleDiscount(state, catalog, retreatingPlayer, frame.planet(), frame.areaIndex());
                yield Math.max(0, (retreatingSurvivorCount - discount) - limit);
            }
            case DEFENDER_WINS_BY_SURVIVAL, MUTUAL_DESTRUCTION -> 0;
        };
    }

    /**
     * {@code RuleId.BTL_BG_300}: whether {@code player} has at least one legal retreat
     * destination anywhere — a friendly-or-empty area of {@code planet} other than {@code
     * excludeAreaIndex}, or a friendly-or-empty area of any planet reachable via a route
     * connecting to {@code planet} that {@code player} has his own transport on ({@code
     * ConstructionQuery.otherEndOfRoute}, mirroring {@code Command.TransportUnit}'s own
     * eligibility check). Existence only — {@code Command.Retreat} itself validates the specific
     * destination {@code player} actually names.
     */
    private static boolean hasAnyRetreatDestination(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int excludeAreaIndex) {
        if (ScenarioQuery.isUnplayedOvermind(state, player)) {
            return false;
        }
        if (hasFriendlyOrEmptyAreaOtherThan(state, catalog, player, planet, excludeAreaIndex)) {
            return true;
        }
        for (RouteId route : state.routes().keySet()) {
            if (!ConstructionQuery.hasOwnTransportOnRoute(state, player, route)) {
                continue;
            }
            Optional<PlanetId> other = ConstructionQuery.otherEndOfRoute(state, route, planet);
            if (other.isPresent() && IntStream.range(
                    0, catalog.planets().get(new PlanetDefId(other.get().name())).areaCount()).anyMatch(area ->
                            ConstructionQuery.isFriendlyOrEmptyArea(state, player, other.get(), area)
                                    && !ScenarioQuery.isBridgeClosed(state, catalog, player, other.get(), area))) {
                return true;
            }
        }
        return false;
    }

    /** Every area of {@code planet} except {@code excludeAreaIndex}, tried against {@code ConstructionQuery.isFriendlyOrEmptyArea}. */
    private static boolean hasFriendlyOrEmptyAreaOtherThan(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int excludeAreaIndex) {
        // RuleId.SCEN_BW_590: his units "forced to withdraw or retreat are instead destroyed".
        if (ScenarioQuery.isUnplayedOvermind(state, player)) {
            return false;
        }
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
        for (int area = 0; area < planetDef.areaCount(); area++) {
            if (area != excludeAreaIndex && ConstructionQuery.isFriendlyOrEmptyArea(state, player, planet, area)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.BTL_BG_300}/{@code RuleId.BTL_BG_310} (Step 9): {@code retreat.player()}
     * must be whichever side the open {@code Frame.BattleFrame.pendingRetreat} currently names;
     * {@code retreat.units()} must be exactly that many of his own units currently in the
     * contested area, no duplicates. The destination is {@code retreat.destAreaIndex()} of the
     * active planet (rejected if it's the same area — not a retreat at all) when {@code
     * retreat.route()} is empty, or of whichever planet sits on that route's far end otherwise —
     * reusing {@code ConstructionQuery.routeConnectsToPlanet}/{@code hasOwnTransportOnRoute}/{@code
     * otherEndOfRoute} exactly as {@code Command.TransportUnit} does — and must be
     * friendly-or-empty. As many of {@code retreat.units()}, in the order given, as fit within the
     * destination's own remaining capacity actually retreat ({@code Event.UnitMoved}); any beyond
     * that capacity are destroyed instead ({@code BTL-BG-310}). Closes the battle once resolved.
     */
    static Decider.DecideOutcome decideRetreat(GameState state, Catalog catalog, Command.Retreat retreat) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, retreat.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.step() != BattleStep.RESOLVE_RETREATS) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.BTL_BG_300));
        }
        if (frame.pendingRetreat().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoRetreatPending(RuleId.BTL_BG_300));
        }
        PendingBattleDecision.Retreat pending = frame.pendingRetreat().get();
        PlayerId expected = pending.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!retreat.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, retreat.player(), RuleId.BTL_BG_300));
        }

        List<UnitId> units = retreat.units();
        if (units.size() != pending.requiredCount() || new HashSet<>(units).size() != units.size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.RetreatUnitCountMismatch(pending.requiredCount(), units.size(), RuleId.BTL_BG_300));
        }
        Set<UnitId> ownUnitsInArea = new HashSet<>(BattleQuery.unitsInContestedArea(state, frame, retreat.player()));
        for (UnitId unit : units) {
            if (!ownUnitsInArea.contains(unit)) {
                return new Decider.DecideOutcome.Refused(new Rejection.UnitNotInContestedArea(
                        unit, frame.planet(), frame.areaIndex(), RuleId.BTL_BG_300));
            }
        }

        PlanetId destinationPlanet;
        if (retreat.route().isPresent()) {
            RouteId route = retreat.route().get();
            if (!ConstructionQuery.routeConnectsToPlanet(state, route, frame.planet())) {
                return new Decider.DecideOutcome.Refused(new Rejection.RouteNotConnected(route, RuleId.BTL_BG_300));
            }
            if (!ConstructionQuery.hasOwnTransportOnRoute(state, retreat.player(), route)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.NoFriendlyTransportOnRoute(route, RuleId.BTL_BG_300));
            }
            Optional<PlanetId> other = ConstructionQuery.otherEndOfRoute(state, route, frame.planet());
            if (other.isEmpty()) {
                return new Decider.DecideOutcome.Refused(new Rejection.RouteNotConnected(route, RuleId.BTL_BG_300));
            }
            destinationPlanet = other.get();
        } else {
            if (retreat.destAreaIndex() == frame.areaIndex()) {
                return new Decider.DecideOutcome.Refused(new Rejection.RetreatDestinationSameArea(RuleId.BTL_BG_300));
            }
            destinationPlanet = frame.planet();
        }

        PlanetDef destPlanetDef = catalog.planets().get(new PlanetDefId(destinationPlanet.name()));
        if (retreat.destAreaIndex() < 0 || retreat.destAreaIndex() >= destPlanetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(destinationPlanet, retreat.destAreaIndex(), RuleId.BTL_BG_300));
        }
        AreaDef destArea = destPlanetDef.areas().get(retreat.destAreaIndex());
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, retreat.player(), destinationPlanet, retreat.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(destinationPlanet, retreat.destAreaIndex(), RuleId.BTL_BG_300));
        }

        if (retreat.route().isPresent() && ScenarioQuery.isBridgeClosed(
                state, catalog, retreat.player(), destinationPlanet, retreat.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.BridgeClosed(
                    destinationPlanet, retreat.destAreaIndex(), RuleId.SCEN_BW_460));
        }

        int limit = destPlanetDef.unitLimitPerArea().get(retreat.destAreaIndex());
        int occupied = ConstructionQuery.effectiveUnitCountInArea(
                state, catalog, retreat.player(), destinationPlanet, retreat.destAreaIndex());
        int capacity = Math.max(0, limit - occupied);

        // RuleId.BTL_BG_310, both of its clauses, applied the same way: "any unit that cannot
        // retreat is destroyed — e.g. if there is no eligible retreat area, or if the number of
        // retreating units would exceed the destination area's unit limit."
        //
        // The unit-limit clause was already a destroy (the `capacity` count below). The
        // area-RESTRICTION clause (RuleId.UNIT_BW_015: a ground unit may never occupy a
        // flying-only area, or vice versa) used to REFUSE the whole command instead — which is a
        // different rule for the same sentence, and it deadlocked real games. A retreat is
        // BTL-BG-300's single destination for every retreating unit, so a mixed ground/flying
        // stack retreating on a Brood War board frequently has NO area that admits all of it: on
        // hydrax, a Zerg Queen (flying) and a Zergling (ground) retreating together were refused
        // at every one of the planet's own areas and at every area across every route the player
        // had a transport on. `RetreatPending` was already on the frame by then, and nothing else
        // is legal during RESOLVE_RETREATS, so no seat had a single legal command and the game
        // could not progress (rulesEngine#27 deadlock 3).
        //
        // `hasAnyRetreatDestination` — the gate that decides whether a retreat is owed at all
        // rather than an outright destruction — never applied the restriction either, so the two
        // now agree: an area the player may retreat INTO is one that is friendly-or-empty, and
        // which of his units survive the move is BTL-BG-310's question, not a legality question.
        int placed = 0;
        List<Event> events = new ArrayList<>();
        for (UnitId unit : units) {
            // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
            UnitType type = catalog.units().get(unit.type()).type();
            boolean admitted = AreaRestrictionQuery.permitsUnit(destArea, type) && placed < capacity;
            if (admitted) {
                placed++;
                events.add(new Event.UnitMoved(unit, destinationPlanet, retreat.destAreaIndex()));
            } else {
                events.add(new Event.UnitDestroyed(retreat.player(), unit, couldNotEnter(destArea, type)));
            }
        }
        GameState after = Applier.applyAll(state, events);
        if (pending.side() == BattleSide.DEFENDER && openAttackerExcessRetreat(after, catalog, frame, events)) {
            return new Decider.DecideOutcome.Decided(events);
        }
        return new Decider.DecideOutcome.Decided(concludeBattle(after, catalog, frame, events));
    }

    /** Rule evaluation's result for a {@code Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal}: the frame, acting side, and the pending unit, or why it's refused. */
    private sealed interface CloakWithdrawalCheck {
        record Ok(Frame.BattleFrame frame, BattleSide side, UnitId unit) implements CloakWithdrawalCheck {
        }

        record Refused(Rejection rejection) implements CloakWithdrawalCheck {
        }
    }

    /**
     * {@code RuleId.KEY_BG_020}: the shared legality {@code Command.WithdrawCloakedUnit}/
     * {@code DeclineCloakWithdrawal} both need: an open {@code Frame.BattleFrame} for exactly {@code
     * order}, {@code player} is one of its two combatants, and {@code frame.resolvingSkirmish()}'s
     * own {@code awaitingCloakWithdrawal} names {@code skirmishIndex} and {@code player}'s own side.
     */
    private static CloakWithdrawalCheck currentCloakWithdrawal(
            GameState state, OrderId order, PlayerId player, int skirmishIndex, RuleId rule) {
        BattleDecider.BattleFrameCheck check = BattleDecider.currentBattleFrame(state, order);
        if (check instanceof BattleDecider.BattleFrameCheck.Refused refused) {
            return new CloakWithdrawalCheck.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleDecider.BattleFrameCheck.Ok) check).frame();
        Optional<BattleSide> side = BattleDecider.sideOf(frame, player);
        if (side.isEmpty()) {
            return new CloakWithdrawalCheck.Refused(new Rejection.NotABattleParticipant(player, rule));
        }
        if (frame.resolvingSkirmish().isEmpty()
                || frame.resolvingSkirmish().get().skirmishIndex() != skirmishIndex
                || !frame.resolvingSkirmish().get().awaitingCloakWithdrawal().containsKey(side.get())) {
            return new CloakWithdrawalCheck.Refused(new Rejection.NoCloakWithdrawalPending(rule));
        }
        // The defender withdraws first (docs/reference/Ambiguous_rules_HQ_revised.pdf), and a target
        // choice he still owes may yet end in a withdrawal.
        if (side.get() == BattleSide.ATTACKER
                && (frame.resolvingSkirmish().get().awaitingCloakWithdrawal().containsKey(BattleSide.DEFENDER)
                        || frame.resolvingSkirmish().get().awaitingTargetChoice().contains(BattleSide.DEFENDER))) {
            return new CloakWithdrawalCheck.Refused(new Rejection.NotYourTurn(frame.defender(), player, rule));
        }
        UnitId unit = frame.resolvingSkirmish().get().awaitingCloakWithdrawal().get(side.get());
        return new CloakWithdrawalCheck.Ok(frame, side.get(), unit);
    }

    /**
     * {@code RuleId.KEY_BG_020}: {@code withdraw.player()} — named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} for his side —
     * moves his own pending unit to {@code withdraw.destAreaIndex()} of the active planet, which
     * must be a different, friendly-or-empty area within its own printed unit limit ({@code
     * RuleId.KEY_BG_030}, mirroring {@code Command.Retreat}'s own destination legality). Once every
     * side named in {@code awaitingWithdrawal} has resolved, this skirmish's resolution continues
     * ({@link SkirmishResolutionDecider#resumeAfterCloakWithdrawal}, which hands back to {@code
     * SkirmishPipeline} at its cloak-withdrawal barrier).
     */
    static Decider.DecideOutcome decideWithdrawCloakedUnit(
            GameState state, Catalog catalog, Command.WithdrawCloakedUnit withdraw) {
        CloakWithdrawalCheck check =
                currentCloakWithdrawal(state, withdraw.order(), withdraw.player(), withdraw.skirmishIndex(), RuleId.KEY_BG_020);
        if (check instanceof CloakWithdrawalCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        CloakWithdrawalCheck.Ok ok = (CloakWithdrawalCheck.Ok) check;
        Frame.BattleFrame frame = ok.frame();

        Optional<Rejection> refusal = withdrawalRefusal(
                state, catalog, withdraw.player(), ok.unit(), frame, withdraw.destAreaIndex());
        if (refusal.isPresent()) {
            return new Decider.DecideOutcome.Refused(refusal.get());
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.UnitMoved(ok.unit(), frame.planet(), withdraw.destAreaIndex()));
        events.add(new Event.CloakWithdrawalResolved(withdraw.order(), withdraw.skirmishIndex(), ok.side()));
        return settleCloakWithdrawal(state, catalog, frame, withdraw.skirmishIndex(), events);
    }

    /**
     * {@code RuleId.KEY_BG_020}/{@code RuleId.KEY_BG_030}: why {@code unit} may not withdraw to
     * {@code destAreaIndex} of the battle's own planet, empty if it may.
     */
    private static Optional<Rejection> withdrawalRefusal(
            GameState state, Catalog catalog, PlayerId player, UnitId unit, Frame.BattleFrame frame, int destAreaIndex) {
        PlanetId planet = frame.planet();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
        if (destAreaIndex < 0 || destAreaIndex >= planetDef.areaCount()) {
            return Optional.of(new Rejection.AreaIndexOutOfRange(planet, destAreaIndex, RuleId.KEY_BG_020));
        }
        if (destAreaIndex == frame.areaIndex()) {
            return Optional.of(new Rejection.RetreatDestinationSameArea(RuleId.KEY_BG_020));
        }
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType unitType = catalog.units().get(unit.type()).type();
        if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(destAreaIndex), unitType)) {
            return Optional.of(new Rejection.AreaRestrictsUnitType(planet, destAreaIndex, RuleId.UNIT_BW_015));
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, player, planet, destAreaIndex)) {
            return Optional.of(new Rejection.AreaOccupiedByEnemy(planet, destAreaIndex, RuleId.KEY_BG_020));
        }
        int limit = planetDef.unitLimitPerArea().get(destAreaIndex);
        int occupied = ConstructionQuery.effectiveUnitCountInArea(state, catalog, player, planet, destAreaIndex);
        if (occupied + 1 > limit) {
            return Optional.of(new Rejection.AreaUnitLimitExceeded(planet, destAreaIndex, limit, RuleId.KEY_BG_030));
        }
        return Optional.empty();
    }

    /** {@code RuleId.KEY_BG_030}: whether {@code unit} has any area to withdraw to; if not, cloaking can't save it. */
    static boolean canWithdrawCloakedUnit(
            GameState state, Catalog catalog, PlayerId player, UnitId unit, Frame.BattleFrame frame) {
        // RuleId.SCEN_BW_590: his units "forced to withdraw or retreat are instead destroyed".
        if (ScenarioQuery.isUnplayedOvermind(state, player)) {
            return false;
        }
        int areaCount = catalog.planets().get(new PlanetDefId(frame.planet().name())).areaCount();
        return IntStream.range(0, areaCount)
                .anyMatch(area -> withdrawalRefusal(state, catalog, player, unit, frame, area).isEmpty());
    }

    /**
     * {@code RuleId.KEY_BG_020}: {@code decline.player()} — named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} for his side —
     * declines to withdraw his own pending unit, so the destruction it was avoiding happens.
     * Mirrors {@link #decideWithdrawCloakedUnit}'s own tail, with the destruction in place of the
     * move.
     */
    static Decider.DecideOutcome decideDeclineCloakWithdrawal(
            GameState state, Catalog catalog, Command.DeclineCloakWithdrawal decline) {
        CloakWithdrawalCheck check =
                currentCloakWithdrawal(state, decline.order(), decline.player(), decline.skirmishIndex(), RuleId.KEY_BG_020);
        if (check instanceof CloakWithdrawalCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        CloakWithdrawalCheck.Ok ok = (CloakWithdrawalCheck.Ok) check;
        Frame.BattleFrame frame = ok.frame();

        List<Event> events = new ArrayList<>();
        events.add(new Event.UnitDestroyed(decline.player(), ok.unit(), SkirmishResolutionDecider.withdrawalCause(
                state, catalog, frame, decline.skirmishIndex(), ok.side(), ok.unit())));
        events.add(new Event.CloakWithdrawalResolved(decline.order(), decline.skirmishIndex(), ok.side()));
        return settleCloakWithdrawal(state, catalog, frame, decline.skirmishIndex(), events);
    }

    /**
     * {@code RuleId.KEY_BG_030}: {@code events} settle one withdrawal. If the other side still owes
     * his and the unit that just moved took his last area, his unit is destroyed right here; then
     * the skirmish resumes.
     */
    private static Decider.DecideOutcome settleCloakWithdrawal(
            GameState state, Catalog catalog, Frame.BattleFrame frame, int skirmishIndex, List<Event> events) {
        GameState after = Applier.applyAll(state, events);
        PMap<BattleSide, UnitId> owed = ((Frame.BattleFrame) after.flow().stack().get(0)).resolvingSkirmish()
                .map(PendingBattleDecision.SkirmishResolution::awaitingCloakWithdrawal)
                .orElse(HashTreePMap.empty());
        owed.forEach((side, unit) -> {
            PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
            if (!canWithdrawCloakedUnit(after, catalog, controller, unit, frame)) {
                events.add(new Event.CloakWithdrawalImpossible(frame.order(), skirmishIndex, side, unit));
                events.add(new Event.UnitDestroyed(controller, unit, SkirmishResolutionDecider.withdrawalCause(
                        state, catalog, frame, skirmishIndex, side, unit)));
                events.add(new Event.CloakWithdrawalResolved(frame.order(), skirmishIndex, side));
            }
        });
        return new Decider.DecideOutcome.Decided(SkirmishResolutionDecider.resumeAfterCloakWithdrawal(
                state, catalog, frame, frame.order(), skirmishIndex, events));
    }

    /**
     * {@code RuleId.INST_BW_050} (Step 9 close-out, BW9.15's Infest Command Center): {@code
     * events} already carries whatever this call's own leading events are — the automatic
     * conclusion arm ({@code BattleDecider.autoTransition}) passes a fresh list, {@link
     * #decideRetreat} passes its own already-appended {@code Event.UnitMoved}/{@code UnitDestroyed}
     * events. Before finalizing, checks whether either side's own {@code
     * Ability.OffersEndOfBattleInstallationSwap} grant is eligible this battle ({@link
     * #maybeOfferInstallationSwap}); if so, appends the pause event instead of finalizing — {@code
     * Command.UseInfestCommandCenterSwap}/{@code DeclineInfestCommandCenterSwap} resolves it and
     * calls {@link #finalizeBattle} directly, never re-entering this gate (at most one physical
     * copy of the granting card exists, so at most one side is ever eligible in a given battle).
     * Otherwise finalizes immediately, exactly as this method always did before BW9.15.
     */
    static List<Event> concludeBattle(GameState state, Catalog catalog, Frame.BattleFrame frame, List<Event> events) {
        Optional<Event> offer = maybeOfferInstallationSwap(state, catalog, frame);
        if (offer.isPresent()) {
            events.add(offer.get());
            return events;
        }
        return finalizeBattle(state, catalog, frame, events);
    }

    /**
     * {@code RuleId.BTL_BG_320}/{@code RuleId.BTL_BG_340}: every Zerg participant draws 1 Combat
     * card ({@code BTL-BG-340}'s Healing racial ability, attacker then defender — reusing {@link
     * BattleDecider#drawCombatCards} and {@link Event.CombatCardsDrawn} verbatim, the same generic
     * "player draws N cards" shape {@code BTL-BG-040}'s Step 3 draw already uses), then pops the
     * {@code Frame.BattleFrame} ({@link Event.BattleConcluded}) and appends a bare {@code
     * Event.OrderReturned} — {@code Decider.closeOrderTail} supplies the ordinary
     * turn-advance-or-phase-end tail, via the same auto-transition loop, once this returns. Reads
     * {@code state.players()} directly with no discard-pile bookkeeping of its own: by the time
     * this runs (whether straight from {@link #concludeBattle} or after an installation-swap
     * decision resolved), every event affecting a player's hand/discard pile is already folded, so
     * {@code state.players()}' discard piles are already accurate by the time {@link
     * #maybeHealingDraw} reads them.
     */
    private static List<Event> finalizeBattle(GameState state, Catalog catalog, Frame.BattleFrame frame, List<Event> events) {
        Rng rng = state.rng();
        rng = maybeHealingDraw(state, rng, frame.attacker(), events);
        rng = maybeHealingDraw(state, rng, frame.defender(), events);

        // RuleId.SCEN_BW_590: the Overmind nobody plays keeps no cards between battles.
        PSet<CardId> hand = state.players().get(frame.defender()).hand();
        if (ScenarioQuery.isUnplayedOvermind(state, frame.defender()) && !hand.isEmpty()) {
            events.add(new Event.CombatCardsDiscarded(frame.defender(), hand));
        }
        events.add(new Event.BattleConcluded(frame.order(), frame.planet(), frame.areaIndex(), frame.attacker(), frame.defender()));
        events.add(new Event.OrderReturned(frame.order(), frame.planet(),
                SpecialOrderQuery.returnsToSpecialOrderPool(state, catalog, frame.order(), frame.planet())));
        return events;
    }

    /**
     * {@code RuleId.INST_BW_050}: whichever side ({@code BTL-BG-220} order — attacker then
     * defender) holds an eligible {@code Ability.OffersEndOfBattleInstallationSwap} grant, as the
     * pause event that opens it, or empty if neither does.
     */
    private static Optional<Event> maybeOfferInstallationSwap(GameState state, Catalog catalog, Frame.BattleFrame frame) {
        for (BattleSide side : List.of(BattleSide.ATTACKER, BattleSide.DEFENDER)) {
            PlayerId holder = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
            Optional<Ability.OffersEndOfBattleInstallationSwap> offer =
                    BattleQuery.installationSwapOfferFor(state, catalog, holder);
            if (offer.isPresent() && eligibleForInstallationSwap(state, catalog, frame, holder, offer.get())) {
                return Optional.of(new Event.InstallationSwapOfferAwaited(frame.order(), side));
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.INST_BW_050}'s own four printed gates: {@code holder} controls a surviving
     * {@code offer.requiredUnit()} (Queen) in the contested area, an opposing base owned by a
     * {@code offer.targetBaseRace()} (Terran) faction sits there too, and {@code
     * offer.installation()}'s own printed component count ({@code UNIT-BG-050}, via {@code
     * ComponentLimitQuery}) isn't already exhausted. The area-restriction/one-base-or-installation
     * checks {@code Command.PlaceInstallation} needs at Setup are never repeated here: a base
     * already legally occupies this exact area, so the area is provably eligible for whichever one
     * token replaces it.
     */
    private static boolean eligibleForInstallationSwap(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId holder,
            Ability.OffersEndOfBattleInstallationSwap offer) {
        boolean requiredUnitPresent = BattleQuery.unitsInContestedArea(state, frame, holder).stream()
                .anyMatch(unit -> unit.type().equals(offer.requiredUnit()));
        if (!requiredUnitPresent) {
            return false;
        }
        Optional<Base> targetBase = ConstructionQuery.enemyBaseInArea(state, holder, frame.planet(), frame.areaIndex());
        if (targetBase.isEmpty()
                || state.players().get(targetBase.get().id().owner()).faction().race() != offer.targetBaseRace()) {
            return false;
        }
        int limit = ComponentLimitQuery.installationComponentLimit(catalog, offer.installation());
        return ComponentLimitQuery.installationsInPlay(state, holder, offer.installation()) < limit;
    }

    /**
     * {@code RuleId.INST_BW_050}: {@code use.player()} — named by the open {@code
     * Frame.BattleFrame.pendingInstallationSwapOffer}'s own {@code holder} — accepts the offer.
     * {@code use.target()} must be {@link ConstructionQuery#enemyBaseInArea}'s own recomputed
     * candidate for the contested area. Destroys it ({@link Event.BaseDestroyed}), places a fresh
     * installation of the granting ability's own printed type ({@link Event.InstallationSwapUsed}),
     * clears the pause ({@link Event.InstallationSwapOfferResolved}), then finalizes the battle
     * exactly as it would have closed without the offer.
     */
    static Decider.DecideOutcome decideUseInfestCommandCenterSwap(
            GameState state, Catalog catalog, Command.UseInfestCommandCenterSwap use) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, use.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.pendingInstallationSwapOffer().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoInstallationSwapOfferPending(RuleId.INST_BW_050));
        }
        BattleSide holderSide = frame.pendingInstallationSwapOffer().get().holder();
        PlayerId expected = holderSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!use.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, use.player(), RuleId.INST_BW_050));
        }
        Optional<Base> targetBase = ConstructionQuery.enemyBaseInArea(state, expected, frame.planet(), frame.areaIndex());
        if (targetBase.isEmpty() || !targetBase.get().id().equals(use.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.BaseNotAnEligibleInstallationSwapTarget(use.target(), RuleId.INST_BW_050));
        }
        Ability.OffersEndOfBattleInstallationSwap offer =
                BattleQuery.installationSwapOfferFor(state, catalog, expected).orElseThrow();
        InstallationId installation = new InstallationId(
                expected, offer.installation(), nextInstallationIndex(state, expected, offer.installation()));

        List<Event> events = new ArrayList<>();
        events.add(new Event.BaseDestroyed(targetBase.get().id().owner(), targetBase.get().id()));
        events.add(new Event.InstallationSwapUsed(expected, installation, frame.planet(), frame.areaIndex()));
        events.add(new Event.InstallationSwapOfferResolved(use.order(), holderSide));
        return new Decider.DecideOutcome.Decided(finalizeBattle(state, catalog, frame, events));
    }

    /**
     * {@code RuleId.INST_BW_050}: {@code decline.player()} — named by the open {@code
     * Frame.BattleFrame.pendingInstallationSwapOffer}'s own {@code holder} — declines the offer;
     * neither the opposing base nor his own installation count changes. Mirrors {@link
     * #decideUseInfestCommandCenterSwap}'s own turn/pending checks.
     */
    static Decider.DecideOutcome decideDeclineInfestCommandCenterSwap(
            GameState state, Catalog catalog, Command.DeclineInfestCommandCenterSwap decline) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, decline.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.pendingInstallationSwapOffer().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoInstallationSwapOfferPending(RuleId.INST_BW_050));
        }
        BattleSide holderSide = frame.pendingInstallationSwapOffer().get().holder();
        PlayerId expected = holderSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!decline.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, decline.player(), RuleId.INST_BW_050));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.InstallationSwapOfferResolved(decline.order(), holderSide));
        return new Decider.DecideOutcome.Decided(finalizeBattle(state, catalog, frame, events));
    }

    /** Next unused index for {@code owner}'s installations of type {@code type} — mirrors {@code SetupDecider.nextInstallationIndex}. */
    private static int nextInstallationIndex(GameState state, PlayerId owner, InstallationDefId type) {
        int index = 0;
        while (state.installations().containsKey(new InstallationId(owner, type, index))) {
            index++;
        }
        return index;
    }

    /**
     * {@code RuleId.BTL_BG_340}: {@code playerId} draws 1 Combat card if he's a {@link Race#ZERG}
     * faction, else a no-op.
     */
    private static Rng maybeHealingDraw(GameState state, Rng rng, PlayerId playerId, List<Event> events) {
        Player player = state.players().get(playerId);
        // RuleId.SCEN_BW_590: the Overmind nobody plays would have to discard the card at once.
        if (player.faction().race() != Race.ZERG || ScenarioQuery.isUnplayedOvermind(state, playerId)) {
            return rng;
        }
        BattleDecider.DrawResult draw = BattleDecider.drawCombatCards(rng, player, 1);
        events.add(new Event.CombatCardsDrawn(playerId, draw.hand(), draw.drawPile(), draw.discardPile(), draw.rng()));
        return draw.rng();
    }
}
