package engine.reduce.decider;

import engine.catalog.BuildingDef;
import engine.catalog.BuildingDefId;
import engine.catalog.Catalog;
import engine.catalog.Cost;
import engine.catalog.Faction;
import engine.catalog.ModuleDef;
import engine.catalog.ModuleDefId;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.ResourceType;
import engine.catalog.TechRequiredUnitUnlock;
import engine.catalog.UnitDefId;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.Payment;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.BuildOrderQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.CatalogAvailabilityQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.FactionSheetQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.OrderPlacementQuery;
import engine.query.OrderUseQuery;
import engine.query.ResourcePaymentQuery;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.query.ResourcePaymentQuery.PaymentOutcome;
import engine.query.ScenarioQuery;
import engine.query.SpecialOrderQuery;
import engine.query.UnitDefQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.query.VariantQuery;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.pcollections.PVector;

/**
 * Build-order construction/purchase content ({@code BLD-BG-*}, {@code UNIT-BG-030}, {@code
 * MOD-BG-020}): the five commands available while a {@code Frame.BuildFrame} is open, plus the
 * step-advance/close-out command that walks the frame through its fixed step order. Closing out
 * a Build order emits a bare {@code Event.OrderReturned}, exactly like ordinary order resolution
 * does — {@code Decider.closeOrderTail} supplies the turn-advance-or-phase-end tail.
 */
final class BuildDecider {

    private BuildDecider() {
    }

    /**
     * {@code RuleId.BLD_BG_020} phase guard: legal only when a {@code Frame.BuildFrame} is open on
     * top of the stack (else {@code Rejection.NoBuildInProgress}), belonging to the acting player
     * (else {@code Rejection.NotYourTurn}, reading "current" off the {@code ExecutionFrame} the
     * build frame always sits directly above) and naming exactly the order it's open for (else
     * {@code Rejection.NoBuildInProgress}). {@code RuleId.BLD_BG_030}: if another sub-step is
     * still reachable after the frame's current one, emits {@code Event.BuildStepAdvanced}; if
     * none is, this was the order's last reachable sub-step, so it closes out exactly like a
     * non-Build {@code Command.ExecuteOrder} would: a bare {@code Event.OrderReturned}, with
     * {@code Decider.closeOrderTail} supplying the turn-advance-or-phase-end tail once this
     * returns. An order that built nothing ends with the Event-card option ({@code RuleId.EXEC_BG_055}).
     */
    static Decider.DecideOutcome decidePassBuildStep(GameState state, Catalog catalog, Command.PassBuildStep pass) {
        BuildFrameCheck check = currentBuildFrame(state, pass.player(), pass.order());
        if (check instanceof BuildFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BuildFrame buildFrame = ((BuildFrameCheck.Ok) check).frame();
        Optional<BuildStep> next = BuildOrderQuery.nextReachableStep(
                state, catalog, pass.player(), buildFrame.planet(), buildFrame.step());
        if (next.isPresent()) {
            return new Decider.DecideOutcome.Decided(List.of(new Event.BuildStepAdvanced(pass.order(), next.get())));
        }
        if (LeadershipChoiceQuery.isLeadershipBuildOrder(pass.order())) {
            // BW11 (Teeming Spawn): no token to return; "then, take all of your workers from
            // resource cards and permanent resources and place them into your Worker Pool".
            return new Decider.DecideOutcome.Decided(List.of(
                    new Event.LeadershipBuildOrderFinished(pass.order()),
                    new Event.WorkersRetrieved(pass.player())));
        }
        if (OrderUseQuery.endingDrawsEventCard(state, pass.player())) {
            return new Decider.DecideOutcome.Decided(
                    ExecutionDecider.closeUnusedOrder(state, pass.order(), buildFrame.planet()));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.OrderReturned(pass.order(), buildFrame.planet(),
                SpecialOrderQuery.returnsToSpecialOrderPool(state, catalog, pass.order(), buildFrame.planet()))));
    }

    /**
     * {@code RuleId.BLD_BG_080}: pay {@code count} workers' worth of cost and build them, while
     * {@code Frame.BuildFrame} sits at {@link BuildStep#UNITS}. Any number may be built, so the
     * only refusal paths are the shared Build-frame precondition and an illegal/incorrect payment
     * — {@code decide} classifies the whole proposed assignment before deciding anything else,
     * refusing with no events on the first illegal card.
     */
    static Decider.DecideOutcome decideBuildWorkers(GameState state, Catalog catalog, Command.BuildWorkers build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.UNITS);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        Optional<Rejection> discountPrecondition = discountPrecondition(state, catalog, frame, build.useSpecialDiscount());
        if (discountPrecondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(discountPrecondition.get());
        }
        if (!OrderPlacementQuery.hasFriendlyBase(state, build.player(), frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyBase(frame.planet(), RuleId.BLD_BG_040));
        }
        Player workerPlayer = state.players().get(build.player());
        Faction faction = workerPlayer.faction();
        Cost perWorker = catalog.workers().get(faction.race()).cost();
        Cost totalCost = new Cost(perWorker.mineral() * build.count(), perWorker.gas() * build.count());
        int workerLimit = ComponentLimitQuery.workerComponentLimit(state, catalog, workerPlayer);
        if (ComponentLimitQuery.workersInPlay(workerPlayer) + build.count() > workerLimit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WorkerComponentLimitExceeded(workerLimit, RuleId.UNIT_BG_050));
        }
        return switch (classifyPayment(
                state, catalog, build.player(), build.payment(), totalCost, build.useSpecialDiscount())) {
            case PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
            case PaymentResult.Ok ok -> new Decider.DecideOutcome.Decided(List.of(new Event.WorkersBuilt(
                    build.order(), build.count(), ok.payments(), build.useSpecialDiscount(), ok.tokensSpent())));
        };
    }

    /**
     * {@code RuleId.BLD_BG_090}/{@code BLD_BG_100}: {@code route} must connect to the order's
     * active planet, and {@code player} must not already have one of his own transports there,
     * while {@code Frame.BuildFrame} sits at {@link BuildStep#UNITS}.
     */
    static Decider.DecideOutcome decideBuildTransport(GameState state, Catalog catalog, Command.BuildTransport build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.UNITS);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        Optional<Rejection> discountPrecondition = discountPrecondition(state, catalog, frame, build.useSpecialDiscount());
        if (discountPrecondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(discountPrecondition.get());
        }
        if (!ConstructionQuery.mayBuildTransports(state, catalog, build.player(), frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyBase(frame.planet(), RuleId.BLD_BG_040));
        }
        if (ScenarioQuery.isUnplayedOvermind(state, build.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_560));
        }
        if (!ConstructionQuery.routeConnectsToPlanet(state, build.route(), frame.planet())) {
            return new Decider.DecideOutcome.Refused(new Rejection.RouteNotConnected(build.route(), RuleId.BLD_BG_090));
        }
        if (ConstructionQuery.hasOwnTransportOnRoute(state, build.player(), build.route())) {
            return new Decider.DecideOutcome.Refused(new Rejection.TransportAlreadyOnRoute(build.route(), RuleId.BLD_BG_100));
        }
        Player transportPlayer = state.players().get(build.player());
        Faction faction = transportPlayer.faction();
        Cost cost = catalog.transports().get(faction.race()).cost();
        int transportLimit = ComponentLimitQuery.transportComponentLimit(state, catalog, transportPlayer);
        if (ComponentLimitQuery.transportsInPlay(state, build.player()) + 1 > transportLimit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.TransportComponentLimitExceeded(transportLimit, RuleId.UNIT_BG_050));
        }
        TransportId id = new TransportId(build.player(), nextTransportIndex(state, build.player()));
        return switch (classifyPayment(state, catalog, build.player(), build.payment(), cost, build.useSpecialDiscount())) {
            case PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
            case PaymentResult.Ok ok -> new Decider.DecideOutcome.Decided(List.of(new Event.TransportBuilt(
                    build.order(), id, build.route(), ok.payments(), build.useSpecialDiscount(), ok.tokensSpent())));
        };
    }

    /**
     * (Make Do With Little, BW10.11, {@code RuleId.LEAD_BW_050}) one free worker: {@link
     * #decideBuildWorkers}' own Build-frame, friendly-base ({@code RuleId.BLD_BG_040}) and worker
     * component-limit ({@code RuleId.UNIT_BG_050}) checks for a count of one, gated by {@link
     * #freeBuildPrecondition} instead of a payment. Emits {@code Event.FreeBuildClaimed} then an
     * unpaid {@code Event.WorkersBuilt}.
     */
    static Decider.DecideOutcome decideBuildFreeWorker(GameState state, Catalog catalog, Command.BuildFreeWorker build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.UNITS);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        Optional<Rejection> freePrecondition = freeBuildPrecondition(state, catalog, build.player(), frame);
        if (freePrecondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(freePrecondition.get());
        }
        if (!OrderPlacementQuery.hasFriendlyBase(state, build.player(), frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyBase(frame.planet(), RuleId.BLD_BG_040));
        }
        Player workerPlayer = state.players().get(build.player());
        int workerLimit = ComponentLimitQuery.workerComponentLimit(state, catalog, workerPlayer);
        if (ComponentLimitQuery.workersInPlay(workerPlayer) + 1 > workerLimit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WorkerComponentLimitExceeded(workerLimit, RuleId.UNIT_BG_050));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.FreeBuildClaimed(build.order()),
                new Event.WorkersBuilt(build.order(), 1, Map.of(), false, Map.of())));
    }

    /**
     * (Make Do With Little, BW10.11, {@code RuleId.LEAD_BW_050}) one free transport on {@code
     * route}: {@link #decideBuildTransport}'s own Build-frame, friendly-base, route ({@code
     * RuleId.BLD_BG_090}/{@code BLD_BG_100}) and transport component-limit checks, gated by {@link
     * #freeBuildPrecondition} instead of a payment. Emits {@code Event.FreeBuildClaimed} then an
     * unpaid {@code Event.TransportBuilt}.
     */
    static Decider.DecideOutcome decideBuildFreeTransport(
            GameState state, Catalog catalog, Command.BuildFreeTransport build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.UNITS);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        Optional<Rejection> freePrecondition = freeBuildPrecondition(state, catalog, build.player(), frame);
        if (freePrecondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(freePrecondition.get());
        }
        if (!ConstructionQuery.mayBuildTransports(state, catalog, build.player(), frame.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyBase(frame.planet(), RuleId.BLD_BG_040));
        }
        if (ScenarioQuery.isUnplayedOvermind(state, build.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_560));
        }
        if (!ConstructionQuery.routeConnectsToPlanet(state, build.route(), frame.planet())) {
            return new Decider.DecideOutcome.Refused(new Rejection.RouteNotConnected(build.route(), RuleId.BLD_BG_090));
        }
        if (ConstructionQuery.hasOwnTransportOnRoute(state, build.player(), build.route())) {
            return new Decider.DecideOutcome.Refused(new Rejection.TransportAlreadyOnRoute(build.route(), RuleId.BLD_BG_100));
        }
        Player transportPlayer = state.players().get(build.player());
        int transportLimit = ComponentLimitQuery.transportComponentLimit(state, catalog, transportPlayer);
        if (ComponentLimitQuery.transportsInPlay(state, build.player()) + 1 > transportLimit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.TransportComponentLimitExceeded(transportLimit, RuleId.UNIT_BG_050));
        }
        TransportId id = new TransportId(build.player(), nextTransportIndex(state, build.player()));
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.FreeBuildClaimed(build.order()),
                new Event.TransportBuilt(build.order(), id, build.route(), Map.of(), false, Map.of())));
    }

    /**
     * (Make Do With Little, BW10.11, {@code RuleId.LEAD_BW_050}) {@code player} must have the card
     * in his play area ({@code LeadershipChoiceQuery.hasMakeDoWithLittle}, else {@code
     * Rejection.NoFreeBuildGranted}) and this Build order's one free build must still be unclaimed
     * ({@code frame.freeBuildUsed()}, else {@code Rejection.FreeBuildAlreadyUsed}).
     */
    private static Optional<Rejection> freeBuildPrecondition(
            GameState state, Catalog catalog, PlayerId player, Frame.BuildFrame frame) {
        if (!LeadershipChoiceQuery.hasMakeDoWithLittle(state, catalog, player)) {
            return Optional.of(new Rejection.NoFreeBuildGranted(RuleId.LEAD_BW_050));
        }
        if (frame.freeBuildUsed()) {
            return Optional.of(new Rejection.FreeBuildAlreadyUsed(RuleId.LEAD_BW_050));
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.UNIT_BG_040}: {@code build.unit()} must be unlocked by a building {@code
     * build.player()} has constructed, or by a {@code TechRequiredUnitUnlock} he owns
     * ({@code RuleId.BLG_BG_070}); {@code RuleId.BLD_BG_110}: the target area must be
     * friendly-or-empty; {@code RuleId.UNIT_BG_030}/{@code RuleId.UNIT_BG_080}: this Build order's
     * running tally (plus this unit) must not exceed the player's unit build limit — all while
     * {@code Frame.BuildFrame} sits at {@link BuildStep#UNITS}. For a tech-required unit, {@code
     * RuleId.BLG_BG_090} additionally requires {@code build.destroys()} to name exactly the
     * unlock's printed destroy-cost, present in {@code build.areaIndex()} — validated by {@link
     * #validateDestroyCost} — and its cost comes from the unlock's own printed {@code Cost}
     * rather than {@code UnitDef.cost()}. The destroy-cost folds into the same {@code Decided}
     * list as {@code Event.UnitBuilt} (reusing {@code Event.UnitDestroyed} verbatim, {@code
     * RuleId.UNIT_BG_070}), atomic with the construction. {@code
     * RuleId.BLD_BG_110}'s other clause: the target area's occupancy (plus this unit) must not
     * exceed {@code PlanetDef.unitLimitPerArea}, read <em>net of</em> any same-area destroy-cost
     * folded into this same command — a tech-required unit's destroy-cost frees the area before
     * the new unit occupies it, the same "post-cascade occupancy" reading {@code BattleDecider}'s
     * own retreat/withdrawal checks already use. {@code RuleId.MOD_BW_130} (BW7.2): read via {@code
     * ConstructionQuery.effectiveUnitCountInArea}, so one already-present Assist unit doesn't count
     * toward that occupancy either.
     */
    static Decider.DecideOutcome decideBuildUnit(GameState state, Catalog catalog, Command.BuildUnit build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.UNITS);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        Optional<Rejection> discountPrecondition = discountPrecondition(state, catalog, frame, build.useSpecialDiscount());
        if (discountPrecondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(discountPrecondition.get());
        }
        boolean installationUnlock = ConstructionQuery.hasFriendlyInstallationUnlocking(
                state, catalog, build.player(), frame.planet(), build.unit());
        if (!installationUnlock && !ConstructionQuery.unitTypeUnlocked(state, catalog, build.player(), build.unit())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitTypeNotUnlocked(build.unit(), RuleId.UNIT_BG_040));
        }
        if (!ScenarioQuery.mayBuild(state, build.player(), build.unit())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitTypeNotUnlocked(build.unit(), RuleId.SCEN_BW_430));
        }
        Player player = state.players().get(build.player());
        int limit = ConstructionQuery.unitBuildLimit(state, catalog, player, SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet()));
        if (frame.unitsBuilt() + 1 > limit) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitBuildLimitExceeded(limit, RuleId.UNIT_BG_030));
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, build.player(), frame.planet(), build.areaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(frame.planet(), build.areaIndex(), RuleId.BLD_BG_110));
        }

        Optional<TechRequiredUnitUnlock> unlock =
                ConstructionQuery.technologyUnlockFor(state, catalog, build.player(), build.unit());
        Cost cost;
        List<Event> destructionEvents;
        int freedInArea;
        if (unlock.isPresent()) {
            Optional<Rejection> destroyRejection = validateDestroyCost(state, build, frame, unlock.get());
            if (destroyRejection.isPresent()) {
                return new Decider.DecideOutcome.Refused(destroyRejection.get());
            }
            cost = unlock.get().cost();
            destructionEvents = build.destroys().stream()
                    .<Event>map(destroyed -> new Event.UnitDestroyed(
                            build.player(), destroyed, new UnitLossCause.GivenUp(true)))
                    .toList();
            freedInArea = build.destroys().size();
        } else if (!build.destroys().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitTypeNotUnlocked(build.unit(), RuleId.UNIT_BG_040));
        } else {
            if (!installationUnlock && !OrderPlacementQuery.hasFriendlyBase(state, build.player(), frame.planet())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.NoFriendlyBase(frame.planet(), RuleId.BLD_BG_040));
            }
            cost = UnitDefQuery.of(catalog, state.ruleset().broodWar(), build.unit()).cost();
            destructionEvents = List.of();
            freedInArea = 0;
        }

        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        // UnitType never differs between a unit's base and broodWarUnitOverlays() entry (SET-BW-008,
        // docs/plans/bw9-combat-technology-cards-plan.md D2b) — the base read is correct here.
        UnitType builtUnitType = catalog.units().get(build.unit()).type();
        if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(build.areaIndex()), builtUnitType)) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsUnitType(
                    frame.planet(), build.areaIndex(), RuleId.UNIT_BW_015));
        }
        int areaLimit = planetDef.unitLimitPerArea().get(build.areaIndex());
        int projected = ConstructionQuery.effectiveUnitCountInArea(state, catalog, build.player(), frame.planet(), build.areaIndex())
                - freedInArea + 1;
        if (projected > areaLimit) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaUnitLimitExceeded(
                    frame.planet(), build.areaIndex(), areaLimit, RuleId.BLD_BG_110));
        }
        int unitComponentLimit = ComponentLimitQuery.unitComponentLimit(state, catalog, build.player(), build.unit());
        if (ComponentLimitQuery.unitsInPlay(state, build.player(), build.unit()) + 1 > unitComponentLimit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitComponentLimitExceeded(build.unit(), unitComponentLimit, RuleId.UNIT_BG_050));
        }

        UnitId id = new UnitId(build.player(), build.unit(), nextUnitIndex(state, build.player(), build.unit()));
        int unitsBuiltThisOrder = frame.unitsBuilt() + 1;
        return switch (classifyPayment(
                state, catalog, build.player(), build.payment(), cost, build.useSpecialDiscount())) {
            case PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
            case PaymentResult.Ok ok -> {
                List<Event> events = new ArrayList<>(destructionEvents);
                events.add(new Event.UnitBuilt(
                        build.order(), id, frame.planet(), build.areaIndex(), unitsBuiltThisOrder, ok.payments(),
                        build.useSpecialDiscount(), ok.tokensSpent()));
                yield new Decider.DecideOutcome.Decided(events);
            }
        };
    }

    /**
     * {@code RuleId.BLG_BG_090}: {@code build.destroys()} must name exactly {@code
     * unlock.destroyCount()} of {@code player}'s own existing units of type {@code
     * unlock.destroys()}, present in {@code build.areaIndex()} of {@code frame.planet()} — the
     * area the new tech-required unit occupies ("the new unit is placed in the area where a
     * destroyed unit stood"). "Existing" is the rule's own word for it: a unit must have been on
     * the planet <em>before</em> this Build order was executed, so a candidate that {@code
     * frame.builtThisOrder()} already contains — built by an earlier {@code Command.BuildUnit}
     * within this same order — fails this check even though it's currently present in {@code
     * state.units()}.
     */
    private static Optional<Rejection> validateDestroyCost(
            GameState state, Command.BuildUnit build, Frame.BuildFrame frame, TechRequiredUnitUnlock unlock) {
        if (build.destroys().size() != unlock.destroyCount()) {
            return Optional.of(new Rejection.InvalidTechRequiredUnitDestroyCost(
                    unlock.destroys(), unlock.destroyCount(), RuleId.BLG_BG_090));
        }
        for (UnitId destroyId : build.destroys()) {
            Unit unit = state.units().get(destroyId);
            if (unit == null
                    || !UnitQuery.controllerOf(unit).equals(build.player())
                    || !UnitLocationQuery.isInArea(unit, frame.planet(), build.areaIndex())
                    || !destroyId.type().equals(unlock.destroys())
                    || frame.builtThisOrder().contains(destroyId)) {
                return Optional.of(new Rejection.InvalidTechRequiredUnitDestroyCost(
                        unlock.destroys(), unlock.destroyCount(), RuleId.BLG_BG_090));
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.BLD_BG_120}: at most one base per order, in an area with a friendly unit;
     * {@code RuleId.BLD_BG_130}: at most one base per planet, ever; {@code RuleId.BLD_BG_140}: no
     * enemy base already in the target area — while {@code Frame.BuildFrame} sits at
     * {@link BuildStep#BASE}.
     */
    static Decider.DecideOutcome decideBuildBase(GameState state, Catalog catalog, Command.BuildBase build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.BASE);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        Optional<Rejection> discountPrecondition = discountPrecondition(state, catalog, frame, build.useSpecialDiscount());
        if (discountPrecondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(discountPrecondition.get());
        }
        if (frame.baseBuilt()) {
            return new Decider.DecideOutcome.Refused(new Rejection.BaseAlreadyBuiltThisOrder(RuleId.BLD_BG_120));
        }
        if (OrderPlacementQuery.hasFriendlyBase(state, build.player(), frame.planet())) {
            return new Decider.DecideOutcome.Refused(new Rejection.BaseAlreadyOnPlanet(frame.planet(), RuleId.BLD_BG_130));
        }
        if (!ConstructionQuery.hasFriendlyUnitInArea(state, build.player(), frame.planet(), build.areaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyUnitInArea(frame.planet(), build.areaIndex(), RuleId.BLD_BG_120));
        }
        if (ConstructionQuery.hasEnemyBaseInArea(state, build.player(), frame.planet(), build.areaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(frame.planet(), build.areaIndex(), RuleId.BLD_BG_140));
        }
        PlanetDef basePlanetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        if (VariantQuery.teamWouldHoldEveryArea(state, build.player(), frame.planet(), basePlanetDef.areaCount())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.TeamWouldHoldEveryArea(frame.planet(), RuleId.VAR_BG_095));
        }
        if (!AreaRestrictionQuery.permitsBaseOrInstallation(basePlanetDef.areas().get(build.areaIndex()))) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsBaseOrInstallation(
                    frame.planet(), build.areaIndex(), RuleId.UNIT_BW_017));
        }
        if (ScenarioQuery.isBaseForbidden(state, catalog, frame.planet(), build.areaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsBaseOrInstallation(
                    frame.planet(), build.areaIndex(), RuleId.SCEN_BW_460));
        }
        Player basePlayer = state.players().get(build.player());
        Faction faction = basePlayer.faction();
        Cost cost = catalog.bases().get(faction.race()).cost();
        int baseLimit = ComponentLimitQuery.baseComponentLimit(state, catalog, basePlayer);
        if (ComponentLimitQuery.basesInPlay(state, build.player()) + 1 > baseLimit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.BaseComponentLimitExceeded(baseLimit, RuleId.UNIT_BG_050));
        }
        BaseId id = new BaseId(build.player(), nextBaseIndex(state, build.player()));
        return switch (classifyPayment(state, catalog, build.player(), build.payment(), cost, build.useSpecialDiscount())) {
            case PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
            case PaymentResult.Ok ok -> new Decider.DecideOutcome.Decided(List.of(new Event.BaseBuilt(
                    build.order(), id, frame.planet(), build.areaIndex(), ok.payments(), build.useSpecialDiscount(),
                    ok.tokensSpent())));
        };
    }

    /**
     * {@code RuleId.BLD_BG_150}: at most one building purchase and one module purchase per order,
     * tracked independently via {@code Frame.BuildFrame.buildingPurchased}/{@code
     * modulePurchased}, while the frame sits at {@link BuildStep#UPGRADES}. Both branches also
     * need {@code RuleId.BLG_BG_010}/{@code RuleId.MOD_BG_010}: the named building/module must
     * belong to {@code player}'s own race — each race's buildings/modules occupy that race's own
     * Faction Sheet, so there is no cross-race purchase — else {@code Rejection.
     * WrongRaceUpgrade}. For a module the catalog lookup happens before, not after, this check
     * (unlike the building branch, whose {@code BuildingDefId} always resolves to a def bearing
     * its own race): {@code ModuleDefId} bakes race into the key itself, so a same-race key with
     * no catalog entry at all — {@code MOD-BG-020}'s "Zerg factions have no Supply modules,"
     * encoded as a simply-absent {@code (ZERG, SUPPLY)} key — is refused the same way rather than
     * falling through to a null {@code ModuleDef} dereference. A building purchase additionally
     * needs {@code RuleId.BLG_BG_030}/{@code
     * RuleId.BLG_BG_040}: {@code def.level()} must be exactly one above {@code player}'s current
     * level on {@code def.track()} (0 when the track has no entry yet, covering {@code
     * BLG-BG-030}'s "first must be first-level" as that same formula's {@code currentLevel == 0}
     * case) — else {@code Rejection.BuildingLevelSkipped}. Looks up {@code upgrade}'s track/level
     * from the catalog so the resulting event carries it — {@code Applier} never re-derives it. A
     * module purchase additionally needs {@code RuleId.MOD_BG_010}: {@code player}'s combined
     * module count (every type summed, plus this one) must not exceed his race's own {@code
     * Catalog.moduleSpaceLimit} — else {@code Rejection.ModuleSpaceExhausted}.
     */
    static Decider.DecideOutcome decidePurchaseBuildingOrModule(
            GameState state, Catalog catalog, Command.PurchaseBuildingOrModule purchase) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, purchase.player(), purchase.order(), BuildStep.UPGRADES);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        Optional<Rejection> discountPrecondition = discountPrecondition(state, catalog, frame, purchase.useSpecialDiscount());
        if (discountPrecondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(discountPrecondition.get());
        }
        return switch (purchase.upgrade()) {
            case Command.PurchaseBuildingOrModule.Upgrade.Building building -> {
                if (frame.buildingPurchased()) {
                    yield new Decider.DecideOutcome.Refused(
                            new Rejection.BuildingAlreadyPurchasedThisOrder(RuleId.BLD_BG_150));
                }
                Player player = state.players().get(purchase.player());
                BuildingPurchaseLegality legality = classifyBuildingPurchase(state, catalog, player, building.id());
                if (legality instanceof BuildingPurchaseLegality.Failed failed) {
                    yield new Decider.DecideOutcome.Refused(failed.rejection());
                }
                BuildingDef def = ((BuildingPurchaseLegality.Ok) legality).def();
                yield switch (classifyPayment(
                        state, catalog, purchase.player(), purchase.payment(), def.cost(), purchase.useSpecialDiscount())) {
                    case PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
                    case PaymentResult.Ok ok -> new Decider.DecideOutcome.Decided(List.of(new Event.BuildingPurchased(
                            purchase.order(), building.id(), def.track(), def.level(), ok.payments(),
                            purchase.useSpecialDiscount(), ok.tokensSpent())));
                };
            }
            case Command.PurchaseBuildingOrModule.Upgrade.Module module -> {
                if (frame.modulePurchased()) {
                    yield new Decider.DecideOutcome.Refused(
                            new Rejection.ModuleAlreadyPurchasedThisOrder(RuleId.BLD_BG_150));
                }
                Player modulePlayer = state.players().get(purchase.player());
                ModulePurchaseLegality legality = classifyModulePurchase(state, catalog, modulePlayer, module.id());
                if (legality instanceof ModulePurchaseLegality.Failed failed) {
                    yield new Decider.DecideOutcome.Refused(failed.rejection());
                }
                ModuleDef def = ((ModulePurchaseLegality.Ok) legality).def();
                yield switch (classifyPayment(
                        state, catalog, purchase.player(), purchase.payment(), def.cost(), purchase.useSpecialDiscount())) {
                    case PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
                    case PaymentResult.Ok ok -> new Decider.DecideOutcome.Decided(List.of(new Event.ModulePurchased(
                            purchase.order(), module.id(), ok.payments(), purchase.useSpecialDiscount(),
                            ok.tokensSpent())));
                };
            }
        };
    }

    /**
     * Rule evaluation's result for a proposed building purchase: the def to buy, or why it's
     * illegal. Package-private: {@code EventCardDecider} reuses this verbatim for Base
     * Construction/Brilliant Engineering, since a card-funded building purchase obeys the same
     * {@code RuleId.BLG_BG_010}/{@code BLG_BG_040} legality an ordinary Build-order purchase does —
     * there is no second legality check to reimplement.
     */
    sealed interface BuildingPurchaseLegality {
        record Ok(BuildingDef def) implements BuildingPurchaseLegality {
        }

        record Failed(Rejection rejection) implements BuildingPurchaseLegality {
        }
    }

    /** See {@link BuildingPurchaseLegality}. */
    static BuildingPurchaseLegality classifyBuildingPurchase(
            GameState state, Catalog catalog, Player player, BuildingDefId id) {
        BuildingDef def = catalog.buildings().get(id);
        if (def.race() != player.faction().race()) {
            return new BuildingPurchaseLegality.Failed(
                    new Rejection.WrongRaceUpgrade(def.race(), player.faction().race(), RuleId.BLG_BG_010));
        }
        if (!CatalogAvailabilityQuery.isReachable(state, def)) {
            return new BuildingPurchaseLegality.Failed(
                    new Rejection.ComponentNotAvailableUnderRuleset(RuleId.SET_BW_007));
        }
        int currentLevel = player.buildingLevels().getOrDefault(def.track(), 0);
        if (def.level() != currentLevel + 1) {
            return new BuildingPurchaseLegality.Failed(
                    new Rejection.BuildingLevelSkipped(def.track(), currentLevel, def.level(), RuleId.BLG_BG_040));
        }
        return new BuildingPurchaseLegality.Ok(def);
    }

    /**
     * Rule evaluation's result for a proposed module purchase: the def to buy, or why it's illegal.
     * Package-private: {@code EventCardDecider} reuses this verbatim for Base Construction/
     * Brilliant Engineering, mirroring {@link BuildingPurchaseLegality}'s own reasoning.
     */
    sealed interface ModulePurchaseLegality {
        record Ok(ModuleDef def) implements ModulePurchaseLegality {
        }

        record Failed(Rejection rejection) implements ModulePurchaseLegality {
        }
    }

    /** See {@link ModulePurchaseLegality}. */
    static ModulePurchaseLegality classifyModulePurchase(
            GameState state, Catalog catalog, Player player, ModuleDefId id) {
        ModuleDef def = catalog.modules().get(id);
        if (def == null || id.race() != player.faction().race()) {
            return new ModulePurchaseLegality.Failed(
                    new Rejection.WrongRaceUpgrade(id.race(), player.faction().race(), RuleId.MOD_BG_010));
        }
        if (!CatalogAvailabilityQuery.isReachable(state, def)) {
            return new ModulePurchaseLegality.Failed(
                    new Rejection.ComponentNotAvailableUnderRuleset(RuleId.SET_BW_007));
        }
        // RuleId.MOD_BW_110: under Brood War the three new module types occupy module spaces like
        // any other (MOD-BG-010), and the Brood War Faction Sheets' own larger moduleSpaceLimit is
        // the cap every module type shares — so a Brood War refusal cites MOD-BW-110.
        int limit = FactionSheetQuery.of(catalog, player.faction(), state.ruleset().broodWar()).moduleSpaceLimit();
        int builtModules = player.moduleCounts().values().stream().mapToInt(Integer::intValue).sum();
        if (builtModules + 1 > limit) {
            RuleId spaceRule = state.ruleset().broodWar() ? RuleId.MOD_BW_110 : RuleId.MOD_BG_010;
            return new ModulePurchaseLegality.Failed(new Rejection.ModuleSpaceExhausted(limit, spaceRule));
        }
        int componentLimit = ComponentLimitQuery.moduleComponentLimit(catalog, id);
        if (ComponentLimitQuery.modulesInPlay(player, id.type()) + 1 > componentLimit) {
            return new ModulePurchaseLegality.Failed(
                    new Rejection.ModuleComponentLimitExceeded(id, componentLimit, RuleId.UNIT_BG_050));
        }
        return new ModulePurchaseLegality.Ok(def);
    }

    /**
     * The shared precondition every construction command needs: a {@code Frame.BuildFrame} for
     * exactly {@code order} is open (else {@code Rejection.NoBuildInProgress}, {@code
     * RuleId.BLD_BG_020}), belonging to the acting player (else {@code Rejection.NotYourTurn},
     * {@code RuleId.EXEC_BG_010}), currently at {@code expectedStep} (else {@code
     * Rejection.WrongBuildStep}, {@code RuleId.BLD_BG_030}: fixed order, e.g. a unit-construction
     * command while the frame has already moved on to {@code UPGRADES}/{@code BASE}).
     */
    static Optional<Rejection> buildFramePrecondition(
            GameState state, PlayerId player, OrderId order, BuildStep expectedStep) {
        BuildFrameCheck check = currentBuildFrame(state, player, order);
        if (check instanceof BuildFrameCheck.Refused refused) {
            return Optional.of(refused.rejection());
        }
        Frame.BuildFrame buildFrame = ((BuildFrameCheck.Ok) check).frame();
        if (buildFrame.step() != expectedStep) {
            return Optional.of(new Rejection.WrongBuildStep(buildFrame.step(), RuleId.BLD_BG_030));
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.SPO_BG_060}: {@code useSpecialDiscount = true} is legal only on an order whose
     * capability resolution counts as special ({@code SpecialOrderQuery.executesAsSpecial} — D6,
     * BW5: a genuinely gold order, or an ordinary order promoted by {@code SPO-BW-037}'s
     * strategic-area rule; else {@code Rejection.NotASpecialOrder}) that hasn't already claimed
     * its one discount this order ({@code frame.specialDiscountUsed()}, else {@code
     * Rejection.SpecialDiscountAlreadyUsed}). A no-op check when {@code useSpecialDiscount} is
     * {@code false} — the ordinary case every ordinary order's own construction commands use.
     */
    static Optional<Rejection> discountPrecondition(
            GameState state, Catalog catalog, Frame.BuildFrame frame, boolean useSpecialDiscount) {
        if (!useSpecialDiscount) {
            return Optional.empty();
        }
        if (!SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet())) {
            return Optional.of(new Rejection.NotASpecialOrder(RuleId.SPO_BG_060));
        }
        if (frame.specialDiscountUsed()) {
            return Optional.of(new Rejection.SpecialDiscountAlreadyUsed(RuleId.SPO_BG_060));
        }
        return Optional.empty();
    }

    /** Rule evaluation's result for locating the open build frame: the frame itself, or why there isn't one. */
    private sealed interface BuildFrameCheck {
        record Ok(Frame.BuildFrame frame) implements BuildFrameCheck {
        }

        record Refused(Rejection rejection) implements BuildFrameCheck {
        }
    }

    /**
     * The shared frame-lookup every Build-Phase command needs, independent of which step it
     * expects: a {@code Frame.BuildFrame} for exactly {@code order} is open on top of the stack
     * (else {@code Rejection.NoBuildInProgress}, {@code RuleId.BLD_BG_020}), belonging to {@code
     * player} (else {@code Rejection.NotYourTurn}, {@code RuleId.EXEC_BG_010}, reading "current"
     * off the {@code ExecutionFrame} the build frame always sits directly above). Callers that
     * need a specific step layer that check on top themselves — see {@link
     * #buildFramePrecondition} and {@link #decidePassBuildStep}, which don't know the expected
     * step until after this check passes.
     */
    private static BuildFrameCheck currentBuildFrame(GameState state, PlayerId player, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BuildFrame buildFrame)
                || !buildFrame.order().equals(order)) {
            return new BuildFrameCheck.Refused(new Rejection.NoBuildInProgress(order, RuleId.BLD_BG_020));
        }
        // BW11 (Teeming Spawn): a Leadership card's token-less Build order runs above the
        // RegroupingFrame instead, where there is no turn — only its own owner may act on it.
        PlayerId acting = stack.get(1) instanceof Frame.ExecutionFrame executionFrame
                ? executionFrame.current()
                : buildFrame.order().owner();
        if (!acting.equals(player)) {
            return new BuildFrameCheck.Refused(new Rejection.NotYourTurn(acting, player, RuleId.EXEC_BG_010));
        }
        return new BuildFrameCheck.Ok(buildFrame);
    }

    /**
     * Rule evaluation's result for a proposed resource payment: the per-card outcome map and the
     * resource-token spend, or why it was refused. Package-private: {@code BattleDecider} reuses
     * {@link #classifyPayment} verbatim for {@code BTL-BG-030}'s Observers, since a card ability's
     * resource cost is paid by the same worker-to-Resource-card mechanism {@code RES-BG-020} gives
     * construction — there is no second payment mechanism anywhere in the rules to reimplement.
     */
    sealed interface PaymentResult {
        record Ok(Map<ResourceCardId, CardPayment> payments, Map<ResourceType, Integer> tokensSpent)
                implements PaymentResult {
        }

        record Failed(Rejection rejection) implements PaymentResult {
        }
    }

    /**
     * {@code RuleId.RES_BG_010}…{@code 100}: classifies every card in {@code payment.workers()} via
     * {@code ResourcePaymentQuery.classify} before deciding anything else — refuses with no events
     * on the first card that isn't {@code player}'s to assign to,
     * or that classifies {@code ILLEGAL}, or if the total spends more workers than {@code
     * player} has available ({@code RuleId.RES_BG_020}), or if the resulting mineral/gas totals
     * (split by each card's {@code ResourceType}, plus any {@code payment.tokens()} — {@code
     * RuleId.RES_BW_105}) don't exactly match {@code cost} ({@code RuleId.RES_BG_020}: "each
     * worker placed pays one resource, matching the card"). Only once every check passes does it
     * return the per-card outcome map a construction event carries. Delegates to the discount-aware
     * overload below with {@code useSpecialDiscount = false}.
     */
    static PaymentResult classifyPayment(GameState state, Catalog catalog, PlayerId player, Payment payment, Cost cost) {
        return classifyPayment(state, catalog, player, payment, cost, false);
    }

    /**
     * {@code useSpecialDiscount} ({@code SPO-BG-060}): the assignment must pay exactly {@code cost}
     * unchanged, or — only when claimed — exactly one resource (mineral or gas, the player's own
     * implicit choice, never a separate field) one less than printed, via {@link #paysCost}.
     * Callers validate via {@link #discountPrecondition} first that claiming it is even legal on
     * this order; this method only ever checks the arithmetic. {@code payment.tokens()} ({@code
     * RuleId.RES_BW_105}) is validated against {@code Player.resourceTokens} first — refused via
     * {@code Rejection.InsufficientResourceTokens} if it claims more of a type than {@code player}
     * currently holds — then folded into the same mineral/gas totals {@code payment.workers()}
     * contributes, so a discount and a token spend combine freely against the one shared total.
     */
    static PaymentResult classifyPayment(
            GameState state, Catalog catalog, PlayerId player, Payment payment, Cost cost, boolean useSpecialDiscount) {
        Player p = state.players().get(player);
        int tokensMineral = tokensOf(payment, ResourceType.MINERAL);
        int tokensGas = tokensOf(payment, ResourceType.GAS);
        if (tokensMineral > tokenCountOf(p, ResourceType.MINERAL)) {
            return new PaymentResult.Failed(
                    new Rejection.InsufficientResourceTokens(ResourceType.MINERAL, RuleId.RES_BW_105));
        }
        if (tokensGas > tokenCountOf(p, ResourceType.GAS)) {
            return new PaymentResult.Failed(
                    new Rejection.InsufficientResourceTokens(ResourceType.GAS, RuleId.RES_BW_105));
        }

        Set<ResourceCardId> available = ResourcePaymentQuery.availableResourceCards(state, catalog, player);
        Map<ResourceCardId, CardPayment> payments = new HashMap<>();
        int totalWorkers = 0;
        int mineralsPaid = tokensMineral;
        int gasPaid = tokensGas;
        for (Map.Entry<ResourceCardId, Integer> entry : payment.workers().entrySet()) {
            ResourceCardId card = entry.getKey();
            int additionalWorkers = entry.getValue();
            if (!available.contains(card)) {
                return new PaymentResult.Failed(new Rejection.IllegalResourcePayment(card, RuleId.RES_BG_030));
            }
            PaymentOutcome outcome = ResourcePaymentQuery.classify(state, catalog, player, card, additionalWorkers);
            if (outcome == PaymentOutcome.ILLEGAL) {
                return new PaymentResult.Failed(new Rejection.IllegalResourcePayment(card, RuleId.RES_BG_050));
            }
            payments.put(card, new CardPayment(additionalWorkers, toLegalOutcome(outcome)));
            totalWorkers += additionalWorkers;
            switch (ResourcePaymentQuery.typeOf(state, catalog, card).orElseThrow()) {
                case MINERAL -> mineralsPaid += additionalWorkers;
                case GAS -> gasPaid += additionalWorkers;
            }
        }
        if (totalWorkers > p.workerPool().available()) {
            return new PaymentResult.Failed(new Rejection.InsufficientWorkers(RuleId.RES_BG_020));
        }
        if (!paysCost(mineralsPaid, gasPaid, cost, useSpecialDiscount)) {
            return new PaymentResult.Failed(new Rejection.IncorrectResourcePayment(cost, RuleId.RES_BG_020));
        }
        Map<ResourceType, Integer> tokensSpent = new HashMap<>();
        if (tokensMineral > 0) {
            tokensSpent.put(ResourceType.MINERAL, tokensMineral);
        }
        if (tokensGas > 0) {
            tokensSpent.put(ResourceType.GAS, tokensGas);
        }
        return new PaymentResult.Ok(payments, tokensSpent);
    }

    private static int tokensOf(Payment payment, ResourceType type) {
        Integer count = payment.tokens().get(type);
        return count == null ? 0 : count;
    }

    private static int tokenCountOf(Player player, ResourceType type) {
        Integer count = player.resourceTokens().get(type);
        return count == null ? 0 : count;
    }

    /**
     * {@code RuleId.RES_BG_020}'s exact-match, or — only under {@code discount} — exactly one
     * resource one short of its printed amount, the other paid in full ({@code SPO-BG-060}: "one
     * gas or one mineral"). A resource whose printed cost is already zero has nothing to discount,
     * so that branch is simply never satisfiable by any real payment (never a separate rejection).
     */
    private static boolean paysCost(int mineralsPaid, int gasPaid, Cost cost, boolean discount) {
        if (mineralsPaid == cost.mineral() && gasPaid == cost.gas()) {
            return true;
        }
        if (!discount) {
            return false;
        }
        boolean mineralDiscounted = mineralsPaid == cost.mineral() - 1 && gasPaid == cost.gas();
        boolean gasDiscounted = gasPaid == cost.gas() - 1 && mineralsPaid == cost.mineral();
        return mineralDiscounted || gasDiscounted;
    }

    private static LegalPaymentOutcome toLegalOutcome(PaymentOutcome outcome) {
        return switch (outcome) {
            case NORMAL -> LegalPaymentOutcome.NORMAL;
            case SINGLE_FORCE_MINE -> LegalPaymentOutcome.SINGLE_FORCE_MINE;
            case DOUBLE_FORCE_MINE_FULL_DEPLETE -> LegalPaymentOutcome.DOUBLE_FORCE_MINE_FULL_DEPLETE;
            case ILLEGAL -> throw new IllegalStateException("ILLEGAL must be filtered out before this call");
        };
    }

    /**
     * The next unused per-owner-and-type index for a newly built unit (docs/architecture.md §4
     * principle 2). Monotonic (max-live + 1), not a live count: a destroyed unit's index is never
     * reused, so a later build can't collide with a surviving unit that kept a higher index.
     */
    static int nextUnitIndex(GameState state, PlayerId owner, UnitDefId type) {
        return state.units().keySet().stream()
                .filter(id -> id.owner().equals(owner) && id.type().equals(type))
                .mapToInt(UnitId::index)
                .max().orElse(-1) + 1;
    }

    /** The next unused per-owner index for a newly built base. See {@link #nextUnitIndex} for why
     * this is max-live + 1 rather than a live count. */
    private static int nextBaseIndex(GameState state, PlayerId owner) {
        return state.bases().keySet().stream()
                .filter(id -> id.owner().equals(owner))
                .mapToInt(BaseId::index)
                .max().orElse(-1) + 1;
    }

    /** The next unused per-owner index for a newly built transport. See {@link #nextUnitIndex} for
     * why this is max-live + 1 rather than a live count. */
    private static int nextTransportIndex(GameState state, PlayerId owner) {
        return state.transports().keySet().stream()
                .filter(id -> id.owner().equals(owner))
                .mapToInt(TransportId::index)
                .max().orElse(-1) + 1;
    }
}
