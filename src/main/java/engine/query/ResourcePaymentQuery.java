package engine.query;

import engine.catalog.Catalog;
import engine.catalog.ResourceCardDef;
import engine.catalog.ResourceType;
import engine.state.Depletion;
import engine.state.GameState;
import engine.state.Planet;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Resource-payment legality and force-mine classification ({@code RuleId.RES_BG_010}…
 * {@code RuleId.RES_BG_100}, {@code RuleId.CORE_BG_100}…{@code RuleId.CORE_BG_150}). Pure reads
 * over {@link GameState}/{@link Catalog}; refusal (the typed {@code Rejection}) stays {@code
 * Decider}'s job — this class only answers "is it legal" and "what would happen." {@link
 * #classify} assumes {@code card} genuinely belongs to {@code player} (a
 * permanent resource's owner or an area card's actual owner) — callers that can't guarantee that
 * should route through {@link #isLegalAssignment}, which checks ownership via
 * {@link #availableResourceCards} first.
 */
public final class ResourcePaymentQuery {

    private ResourcePaymentQuery() {
    }

    /**
     * Every Resource card {@code player} may assign workers to: any owned area card, regardless of
     * which planet is active ({@code RuleId.RES_BG_030}), plus both of his permanent resources
     * (always available, no {@code GameState} entry — {@code RuleId.CORE_BG_150}), plus — under
     * Brood War — any further permanent resource his own chosen Leadership cards have granted him
     * ({@code engine.query.LeadershipChoiceQuery#grantedPermanentResources}, Endless Hunger/Orbital
     * Platform).
     */
    public static Set<ResourceCardId> availableResourceCards(GameState state, PlayerId player) {
        Set<ResourceCardId> available = new HashSet<>();
        for (ResourceCard card : state.resourceCards().values()) {
            if (card.owner().equals(Optional.of(player))) {
                available.add(card.id());
            }
        }
        if (ScenarioQuery.hasStartingResources(state, player)) {
            available.add(new ResourceCardId.PermanentResourceId(player, 0));
            available.add(new ResourceCardId.PermanentResourceId(player, 1));
        }
        return available;
    }

    /**
     * Every Resource card {@code player} may assign workers to, given {@code catalog} to resolve
     * how many extra permanent resources his own chosen Leadership cards have granted him — the
     * one overload that can actually name a granted index beyond the base two; {@link
     * #availableResourceCards(GameState, PlayerId)} alone can't, since it has no {@link Catalog}
     * to derive the count from.
     */
    public static Set<ResourceCardId> availableResourceCards(GameState state, Catalog catalog, PlayerId player) {
        Set<ResourceCardId> available = availableResourceCards(state, player);
        List<ResourceCardDef> granted = LeadershipChoiceQuery.grantedPermanentResources(state, catalog, player);
        for (int i = 0; i < granted.size(); i++) {
            available.add(new ResourceCardId.PermanentResourceId(player, catalog.permanentResources().size() + i));
        }
        return available;
    }

    /** The printed capacity of {@code card} ({@code RuleId.CORE_BG_110}), or empty if unknown to the catalog. */
    public static Optional<Integer> capacityOf(GameState state, Catalog catalog, ResourceCardId card) {
        return defOf(state, catalog, card).map(ResourceCardDef::capacity);
    }

    /**
     * Which resource {@code card} produces ({@code RuleId.CORE_BG_100}) — {@code RuleId.RES_BG_020}:
     * "each worker placed pays one resource (mineral or gas, matching the card)", so a construction
     * command's total payment must be split by this type to check against a printed {@code Cost}.
     */
    public static Optional<ResourceType> typeOf(GameState state, Catalog catalog, ResourceCardId card) {
        return defOf(state, catalog, card).map(ResourceCardDef::type);
    }

    /**
     * {@code RuleId.RES_BW_105}: a {@link ResourceCardId.PermanentResourceId} beyond {@code
     * catalog.permanentResources()}'s own fixed two resolves against {@code permanent.owner()}'s
     * own granted resources instead — the id already names its owner, so no separate {@code
     * player} parameter is needed here.
     */
    private static Optional<ResourceCardDef> defOf(GameState state, Catalog catalog, ResourceCardId card) {
        return switch (card) {
            case ResourceCardId.AreaResourceCardId area ->
                    Optional.ofNullable(catalog.resourceCards().get(area));
            case ResourceCardId.PermanentResourceId permanent -> {
                int baseCount = catalog.permanentResources().size();
                if (permanent.index() < 0) {
                    yield Optional.empty();
                }
                if (permanent.index() < baseCount) {
                    yield Optional.of(catalog.permanentResources().get(permanent.index()));
                }
                List<ResourceCardDef> granted =
                        LeadershipChoiceQuery.grantedPermanentResources(state, catalog, permanent.owner());
                int grantedIndex = permanent.index() - baseCount;
                yield grantedIndex < granted.size() ? Optional.of(granted.get(grantedIndex)) : Optional.empty();
            }
        };
    }

    /**
     * How assigning {@code additionalWorkers} more workers to {@code card} — on top of however many
     * {@code player} already has {@code working} there ({@code RuleId.RES_BG_040}: a worker stays
     * assigned until Regrouping, so an earlier command this round may have already parked some) —
     * would classify, per {@code RuleId.RES_BG_050}/{@code RuleId.RES_BG_070}/
     * {@code RuleId.RES_BG_080}/{@code RuleId.RES_BG_090}/{@code RuleId.RES_BG_100} and
     * {@code RuleId.CORE_BG_130}.
     */
    public static PaymentOutcome classify(
            GameState state, Catalog catalog, PlayerId player, ResourceCardId card, int additionalWorkers) {
        Optional<ResourceCardDef> def = defOf(state, catalog, card);
        if (def.isEmpty()) {
            return PaymentOutcome.ILLEGAL;
        }
        if (card instanceof ResourceCardId.AreaResourceCardId area && !state.resourceCards().containsKey(area)) {
            // Already fully depleted and removed from the game (RuleId.CORE_BG_130).
            return PaymentOutcome.ILLEGAL;
        }

        int capacity = def.get().capacity();
        int existing = existingWorkers(state, player, card);
        int total = existing + additionalWorkers;

        if (card instanceof ResourceCardId.PermanentResourceId) {
            // RuleId.RES_BG_060: permanent resources can never be force mined.
            return total <= capacity ? PaymentOutcome.NORMAL : PaymentOutcome.ILLEGAL;
        }

        Depletion depletion = depletionOf(state, (ResourceCardId.AreaResourceCardId) card);
        return switch (depletion) {
            case NONE -> {
                if (total <= capacity) {
                    yield PaymentOutcome.NORMAL;
                } else if (total == capacity + 1) {
                    yield PaymentOutcome.SINGLE_FORCE_MINE;
                } else if (total == capacity + 2) {
                    yield PaymentOutcome.DOUBLE_FORCE_MINE_FULL_DEPLETE;
                } else {
                    yield PaymentOutcome.ILLEGAL;
                }
            }
            case PARTIALLY_DEPLETED -> {
                if (total <= capacity) {
                    yield PaymentOutcome.NORMAL;
                } else if (total == capacity + 1) {
                    // The second force mine (RuleId.RES_BG_090), whether it lands in this same
                    // command as the first (RuleId.RES_BG_100) or a later one — both fold identically.
                    yield PaymentOutcome.DOUBLE_FORCE_MINE_FULL_DEPLETE;
                } else {
                    yield PaymentOutcome.ILLEGAL;
                }
            }
            case FULLY_DEPLETED -> PaymentOutcome.ILLEGAL;
        };
    }

    /**
     * {@code assignment} is legal iff every card is one {@code player} may assign to, no per-card
     * classification is {@link PaymentOutcome#ILLEGAL}, and the total doesn't exceed his available
     * workers ({@code RuleId.RES_BG_020}/{@code RuleId.RES_BG_050}).
     */
    public static boolean isLegalAssignment(
            GameState state, Catalog catalog, PlayerId player, Map<ResourceCardId, Integer> assignment) {
        Set<ResourceCardId> available = availableResourceCards(state, catalog, player);
        int total = 0;
        for (Map.Entry<ResourceCardId, Integer> entry : assignment.entrySet()) {
            if (!available.contains(entry.getKey())) {
                return false;
            }
            if (classify(state, catalog, player, entry.getKey(), entry.getValue()) == PaymentOutcome.ILLEGAL) {
                return false;
            }
            total += entry.getValue();
        }
        Player p = state.players().get(player);
        return total <= p.workerPool().available();
    }

    private static int existingWorkers(GameState state, PlayerId player, ResourceCardId card) {
        Player p = state.players().get(player);
        Integer working = p.workerPool().working().get(card);
        return working == null ? 0 : working;
    }

    private static Depletion depletionOf(GameState state, ResourceCardId.AreaResourceCardId card) {
        Planet planet = state.planets().get(card.planet());
        return planet.depletion().get(card.areaIndex());
    }

    /** The result of proposing to assign more workers to one Resource card. */
    public enum PaymentOutcome {
        NORMAL, SINGLE_FORCE_MINE, DOUBLE_FORCE_MINE_FULL_DEPLETE, ILLEGAL
    }

    /**
     * The subset of {@link PaymentOutcome} {@link engine.reduce.applier.ResourcePaymentApplier} can
     * actually fold. {@link PaymentOutcome#ILLEGAL} has no member here by construction: a caller
     * (eventually {@code Decider.decide}) must classify and refuse an illegal assignment before
     * the applier is ever reached, so the applier's own fold has no illegal case to handle —
     * exhaustive over exactly the three outcomes that can occur, no defensive default needed.
     */
    public enum LegalPaymentOutcome {
        NORMAL, SINGLE_FORCE_MINE, DOUBLE_FORCE_MINE_FULL_DEPLETE
    }

    /**
     * One Resource card's already-decided payment: how many additional workers are assigned, and
     * how that assignment classifies. This is the shape a future {@code Event} carries per card
     * (docs/architecture.md §3.1: {@code decide} classifies and the event states the fact; {@code
     * apply} only ever installs what the event already carries) — {@link
     * engine.reduce.applier.ResourcePaymentApplier} takes a map of these rather than re-classifying.
     */
    public record CardPayment(int additionalWorkers, LegalPaymentOutcome outcome) {
    }
}
