package engine.reduce.applier;

import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.state.Depletion;
import engine.state.GameState;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.WorkerPool;
import java.util.Map;
import org.pcollections.PMap;
import org.pcollections.PVector;

/**
 * The resource-payment fold ({@code RuleId.RES_BG_010}: constructing anything requires paying a
 * resource cost): a pure, event-free {@code state -> state'} primitive, deliberately not a method
 * on {@link Applier} itself — {@code Applier}'s own contract is one public method per
 * {@code Event} case, and this primitive folds no event of its own (M4.1 adds none per
 * {@code docs/plans/m4-build-order-plan.md}'s scope boundary). It exists to be called from inside a future
 * real construction command's event fold (M4.5), the same way {@link ExecutionApplier#applyOrderReturned}
 * already does its own mechanical order-removal bookkeeping.
 *
 * <p>Takes each card's payment as an already-decided {@link CardPayment} — a future
 * {@code Decider.decide} classifies every card via {@code ResourcePaymentQuery.classify} first,
 * refusing the whole command with no events if any card is illegal, and only ever hands this fold
 * the per-card outcome once every card is legal (docs/architecture.md §3.1: rule evaluation is
 * {@code decide}'s job, never {@code apply}'s). This primitive itself never calls {@code classify}
 * and never sees an illegal outcome — {@link ResourcePaymentQuery.LegalPaymentOutcome} has no
 * member for it — so it has no {@code Catalog} dependency either.
 */
public final class ResourcePaymentApplier {

    private ResourcePaymentApplier() {
    }

    /**
     * Applies one player's worker-to-Resource-card payment: for each card, moves
     * {@code CardPayment.additionalWorkers()} out of {@link WorkerPool#available()} and, per its
     * {@link LegalPaymentOutcome}, either into {@link WorkerPool#working()} (normal payment or a
     * single force mine, {@code RuleId.RES_BG_020}/{@code RuleId.RES_BG_070}/
     * {@code RuleId.RES_BG_080}) or — together with whatever was already {@code working} there —
     * into {@link WorkerPool#unavailable()} while removing the card entirely and marking its area
     * fully depleted ({@code RuleId.RES_BG_090}/{@code RuleId.RES_BG_100},
     * {@code RuleId.CORE_BG_130}). A single force mine also flips the area's {@link Depletion}
     * from {@code NONE} to {@code PARTIALLY_DEPLETED} ({@code RuleId.CORE_BG_140}).
     */
    public static GameState applyResourcePayment(
            GameState state, PlayerId playerId, Map<ResourceCardId, CardPayment> payments) {
        Player player = state.players().get(playerId);
        WorkerPool pool = player.workerPool();
        int available = pool.available();
        int unavailable = pool.unavailable();
        PMap<ResourceCardId, Integer> working = pool.working();
        PMap<PlanetId, Planet> planets = state.planets();
        PMap<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards = state.resourceCards();

        for (Map.Entry<ResourceCardId, CardPayment> entry : payments.entrySet()) {
            ResourceCardId card = entry.getKey();
            int additionalWorkers = entry.getValue().additionalWorkers();

            switch (entry.getValue().outcome()) {
                case NORMAL -> {
                    available -= additionalWorkers;
                    working = working.plus(card, workingOn(working, card) + additionalWorkers);
                }
                case SINGLE_FORCE_MINE -> {
                    available -= additionalWorkers;
                    working = working.plus(card, workingOn(working, card) + additionalWorkers);
                    planets = withDepletion(planets, (ResourceCardId.AreaResourceCardId) card, Depletion.PARTIALLY_DEPLETED);
                }
                case DOUBLE_FORCE_MINE_FULL_DEPLETE -> {
                    int movedToUnavailable = workingOn(working, card) + additionalWorkers;
                    available -= additionalWorkers;
                    unavailable += movedToUnavailable;
                    working = working.minus(card);
                    ResourceCardId.AreaResourceCardId area = (ResourceCardId.AreaResourceCardId) card;
                    planets = withDepletion(planets, area, Depletion.FULLY_DEPLETED);
                    resourceCards = resourceCards.minus(area);
                }
            }
        }

        Player newPlayer = new Player(
                player.id(),
                player.faction(),
                player.conquestPoints(),
                new WorkerPool(available, unavailable, working),
                player.buildingLevels(),
                player.moduleCounts(),
                player.combatCardDrawPile(),
                player.hand(),
                player.discardPile(),
                player.technologyDeck(),
                player.playAreaTechnologies(),
                player.eliminated());

        return new GameState(
                state.flow(),
                state.rng(),
                state.ruleset(),
                state.players().plus(playerId, newPlayer),
                planets,
                state.routes(),
                state.units(),
                state.orders(),
                state.orderStacks(),
                state.bases(),
                state.transports(),
                resourceCards,
                state.eventCards(),
                state.eventDeck());
    }

    private static int workingOn(PMap<ResourceCardId, Integer> working, ResourceCardId card) {
        Integer count = working.get(card);
        return count == null ? 0 : count;
    }

    private static PMap<PlanetId, Planet> withDepletion(
            PMap<PlanetId, Planet> planets, ResourceCardId.AreaResourceCardId area, Depletion depletion) {
        Planet planet = planets.get(area.planet());
        PVector<Depletion> updated = planet.depletion().with(area.areaIndex(), depletion);
        return planets.plus(area.planet(), new Planet(planet.id(), planet.inPlayerHand(), updated, planet.orientation()));
    }
}
