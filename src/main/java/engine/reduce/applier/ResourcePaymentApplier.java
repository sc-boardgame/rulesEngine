package engine.reduce.applier;

import engine.catalog.ResourceType;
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
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PVector;

/**
 * The resource-payment fold ({@code RuleId.RES_BG_010}, {@code RuleId.RES_BW_105}):
 * applies worker movements, resource card depletions, and resource-token spending for a single
 * player's payment.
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
     * from {@code NONE} to {@code PARTIALLY_DEPLETED} ({@code RuleId.CORE_BG_140}). {@code
     * tokensSpent} ({@code RuleId.RES_BW_105}) is deducted from {@code Player.resourceTokens} the
     * same mechanical way — {@code decide} already validated {@code player} holds at least that
     * many of each type, so this only ever installs the outcome. Empty for every base-game payment.
     */
    public static GameState applyResourcePayment(
            GameState state, PlayerId playerId, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent) {
        Player player = state.players().get(playerId);
        WorkerPool pool = player.workerPool();
        int available = pool.available();
        int unavailable = pool.unavailable();
        PMap<ResourceCardId, Integer> working = pool.working();
        PMap<PlanetId, Planet> planets = state.planets();
        PMap<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards = state.resourceCards();
        PMap<ResourceType, Integer> resourceTokens = player.resourceTokens();
        for (Map.Entry<ResourceType, Integer> entry : tokensSpent.entrySet()) {
            int remaining = tokenCountOf(resourceTokens, entry.getKey()) - entry.getValue();
            resourceTokens = resourceTokens.plus(entry.getKey(), remaining);
        }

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
                player.eliminated(),
                resourceTokens, player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());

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
                state.installations(),
                state.transports(),
                resourceCards,
                state.eventCards(),
                state.eventDeck(),
                state.guardTokens(), state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(), state.undoPoints());
    }

    private static int workingOn(PMap<ResourceCardId, Integer> working, ResourceCardId card) {
        Integer count = working.get(card);
        return count == null ? 0 : count;
    }

    private static int tokenCountOf(PMap<ResourceType, Integer> tokens, ResourceType type) {
        Integer count = tokens.get(type);
        return count == null ? 0 : count;
    }

    private static PMap<PlanetId, Planet> withDepletion(
            PMap<PlanetId, Planet> planets, ResourceCardId.AreaResourceCardId area, Depletion depletion) {
        Planet planet = planets.get(area.planet());
        PVector<Depletion> updated = planet.depletion().with(area.areaIndex(), depletion);
        return planets.plus(area.planet(), new Planet(planet.id(), planet.inPlayerHand(), updated));
    }
}
