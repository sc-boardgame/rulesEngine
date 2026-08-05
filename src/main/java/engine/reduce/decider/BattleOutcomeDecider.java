package engine.reduce.decider;

import engine.catalog.AreaDef;
import engine.catalog.Catalog;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.BattleQuery;
import engine.query.ConstructionQuery;
import engine.query.SpecialOrderQuery;
import engine.rules.RuleId;
import engine.state.BattleOutcome;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.RouteId;
import engine.state.Skirmish;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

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
            for (UnitId unit : retreatingSurvivors.subList(0, requiredRetreatCount)) {
                events.add(new Event.UnitDestroyed(retreatingPlayer, unit));
            }
            return events;
        }
        events.add(new Event.RetreatPending(frame.order(), retreatingSide, requiredRetreatCount));
        return events;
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
        if (hasFriendlyOrEmptyAreaOtherThan(state, catalog, player, planet, excludeAreaIndex)) {
            return true;
        }
        for (RouteId route : state.routes().keySet()) {
            if (!ConstructionQuery.hasOwnTransportOnRoute(state, player, route)) {
                continue;
            }
            Optional<PlanetId> other = ConstructionQuery.otherEndOfRoute(state, route, planet);
            if (other.isPresent() && hasFriendlyOrEmptyAreaOtherThan(state, catalog, player, other.get(), -1)) {
                return true;
            }
        }
        return false;
    }

    /** Every area of {@code planet} except {@code excludeAreaIndex}, tried against {@code ConstructionQuery.isFriendlyOrEmptyArea}. */
    static boolean hasFriendlyOrEmptyAreaOtherThan(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int excludeAreaIndex) {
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
        BattleDecider.BattleFrameCheck check = BattleDecider.currentBattleFrame(state, retreat.order());
        if (check instanceof BattleDecider.BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleDecider.BattleFrameCheck.Ok) check).frame();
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
        for (UnitId unit : units) {
            UnitType type = catalog.units().get(unit.type()).type();
            if (!AreaRestrictionQuery.permitsUnit(destArea, type)) {
                return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsUnitType(
                        destinationPlanet, retreat.destAreaIndex(), RuleId.UNIT_BW_015));
            }
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, retreat.player(), destinationPlanet, retreat.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(destinationPlanet, retreat.destAreaIndex(), RuleId.BTL_BG_300));
        }

        int limit = destPlanetDef.unitLimitPerArea().get(retreat.destAreaIndex());
        int occupied = ConstructionQuery.effectiveUnitCountInArea(
                state, catalog, retreat.player(), destinationPlanet, retreat.destAreaIndex());
        int capacity = Math.max(0, limit - occupied);

        List<Event> events = new ArrayList<>();
        for (int i = 0; i < units.size(); i++) {
            UnitId unit = units.get(i);
            if (i < capacity) {
                events.add(new Event.UnitMoved(unit, destinationPlanet, retreat.destAreaIndex()));
            } else {
                events.add(new Event.UnitDestroyed(retreat.player(), unit));
            }
        }
        return new Decider.DecideOutcome.Decided(concludeBattle(state, catalog, frame, events));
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
     * ({@link SkirmishResolutionDecider#continueOrFinalize}).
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

        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        if (withdraw.destAreaIndex() < 0 || withdraw.destAreaIndex() >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(frame.planet(), withdraw.destAreaIndex(), RuleId.KEY_BG_020));
        }
        if (withdraw.destAreaIndex() == frame.areaIndex()) {
            return new Decider.DecideOutcome.Refused(new Rejection.RetreatDestinationSameArea(RuleId.KEY_BG_020));
        }
        UnitType withdrawnUnitType = catalog.units().get(ok.unit().type()).type();
        if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(withdraw.destAreaIndex()), withdrawnUnitType)) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsUnitType(
                    frame.planet(), withdraw.destAreaIndex(), RuleId.UNIT_BW_015));
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, withdraw.player(), frame.planet(), withdraw.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(frame.planet(), withdraw.destAreaIndex(), RuleId.KEY_BG_020));
        }
        int limit = planetDef.unitLimitPerArea().get(withdraw.destAreaIndex());
        int occupied = ConstructionQuery.effectiveUnitCountInArea(
                state, catalog, withdraw.player(), frame.planet(), withdraw.destAreaIndex());
        if (occupied + 1 > limit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaUnitLimitExceeded(frame.planet(), withdraw.destAreaIndex(), limit, RuleId.KEY_BG_030));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.UnitMoved(ok.unit(), frame.planet(), withdraw.destAreaIndex()));
        events.add(new Event.CloakWithdrawalResolved(withdraw.order(), withdraw.skirmishIndex(), ok.side()));
        Skirmish skirmish = frame.skirmishes().get(withdraw.skirmishIndex());
        events = SkirmishResolutionDecider.continueOrFinalize(
                state, catalog, frame, withdraw.order(), withdraw.skirmishIndex(), skirmish, events,
                Optional.of(ok.side()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.KEY_BG_020}: {@code decline.player()} — named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} for his side —
     * declines to withdraw his own pending unit; it simply is never destroyed. Mirrors {@link
     * #decideWithdrawCloakedUnit}'s own tail exactly, minus the move.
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
        events.add(new Event.CloakWithdrawalResolved(decline.order(), decline.skirmishIndex(), ok.side()));
        Skirmish skirmish = frame.skirmishes().get(decline.skirmishIndex());
        events = SkirmishResolutionDecider.continueOrFinalize(
                state, catalog, frame, decline.order(), decline.skirmishIndex(), skirmish, events,
                Optional.of(ok.side()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.BTL_BG_320}/{@code RuleId.BTL_BG_340} (Step 9 close-out): every Zerg
     * participant draws 1 Combat card ({@code BTL-BG-340}'s Healing racial ability, attacker then
     * defender — reusing {@link BattleDecider#drawCombatCards} and {@link Event.CombatCardsDrawn} verbatim, the
     * same generic "player draws N cards" shape {@code BTL-BG-040}'s Step 3 draw already uses),
     * then pops the {@code Frame.BattleFrame} ({@link Event.BattleConcluded}) and appends a bare
     * {@code Event.OrderReturned} — {@code Decider.closeOrderTail} supplies the ordinary
     * turn-advance-or-phase-end tail, via the same auto-transition loop, once this returns.
     * {@code events} already carries whatever this call's own leading events are — the automatic
     * conclusion arm ({@code BattleDecider.autoTransition}) passes a fresh list, {@link
     * #decideRetreat} passes its own already-appended {@code Event.UnitMoved}/{@code UnitDestroyed}
     * events. Reads {@code state.players()} directly with no discard-pile bookkeeping of its own:
     * this only ever runs after the skirmish that placed those cards was already resolved and
     * folded in an earlier loop iteration or an earlier line of this same command's own event
     * list, so {@code state.players()}' discard piles are already accurate by the time {@link
     * #maybeHealingDraw} reads them.
     */
    static List<Event> concludeBattle(GameState state, Catalog catalog, Frame.BattleFrame frame, List<Event> events) {
        Rng rng = state.rng();
        rng = maybeHealingDraw(state, rng, frame.attacker(), events);
        rng = maybeHealingDraw(state, rng, frame.defender(), events);

        events.add(new Event.BattleConcluded(frame.order(), frame.planet(), frame.areaIndex(), frame.attacker(), frame.defender()));
        events.add(new Event.OrderReturned(frame.order(), frame.planet(),
                SpecialOrderQuery.returnsToSpecialOrderPool(state, catalog, frame.order(), frame.planet())));
        return events;
    }

    /**
     * {@code RuleId.BTL_BG_340}: {@code playerId} draws 1 Combat card if he's a {@link Race#ZERG}
     * faction, else a no-op.
     */
    private static Rng maybeHealingDraw(GameState state, Rng rng, PlayerId playerId, List<Event> events) {
        Player player = state.players().get(playerId);
        if (player.faction().race() != Race.ZERG) {
            return rng;
        }
        BattleDecider.DrawResult draw = BattleDecider.drawCombatCards(rng, player, 1);
        events.add(new Event.CombatCardsDrawn(playerId, draw.hand(), draw.drawPile(), draw.discardPile(), draw.rng()));
        return draw.rng();
    }
}
