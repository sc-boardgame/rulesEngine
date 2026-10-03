package engine.query;

import engine.catalog.Catalog;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.Stage;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Unit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Read-only facts the BW11 Stage III Leadership cards need (the four Protoss cards so far:
 * Destiny, The Will Of The Conclave, Return To Aiur, Ultimate Sacrifice). Pure, like every {@code
 * engine.query} class — safe to call from both {@code Decider} and {@code Applier}.
 */
public final class StageThreeLeadershipQuery {

    private StageThreeLeadershipQuery() {
    }

    /** A player and the Leadership card of his that carries a particular effect. */
    public record Holder(PlayerId player, LeadershipCardId card) {
    }

    /**
     * Every player whose card revealed during the open Regrouping Phase's own Step 5 ({@code
     * Frame.RegroupingFrame.leadershipCardsRevealedThisPhase}) carries an {@code effectType}
     * effect, in seating order ({@code LEAD-BW-040}). Empty outside a {@code Frame.RegroupingFrame}.
     */
    public static List<Holder> revealedThisPhaseWith(
            GameState state, Catalog catalog, Class<? extends LeadershipCardEffect> effectType) {
        if (state.flow().stack().isEmpty() || !(state.flow().stack().get(0) instanceof Frame.RegroupingFrame frame)) {
            return List.of();
        }
        List<Holder> holders = new ArrayList<>();
        for (LeadershipCardId card : frame.leadershipCardsRevealedThisPhase()) {
            LeadershipCardDef def = catalog.leadershipCards().get(card);
            if (def == null || def.effects().isEmpty() || !effectType.isInstance(def.effects().get(0))) {
                continue;
            }
            for (Player player : state.players().values()) {
                if (player.chosenLeadershipCards().contains(card)) {
                    holders.add(new Holder(player.id(), card));
                }
            }
        }
        List<PlayerId> seating = RoundQuery.seatingOrder(state);
        holders.sort(Comparator.comparingInt(holder -> seating.indexOf(holder.player())));
        return holders;
    }

    /** {@code player}'s chosen Stage III card and its effect, if he has chosen one. */
    public static Optional<Holder> stageThreeCard(GameState state, PlayerId player) {
        Player p = state.players().get(player);
        if (p == null) {
            return Optional.empty();
        }
        return p.chosenLeadershipCards().stream()
                .filter(card -> card.stage() == Stage.III)
                .findFirst()
                .map(card -> new Holder(player, card));
    }

    /** The effect of {@code player}'s chosen Stage III card, if it is an {@code effectType}. */
    public static <T extends LeadershipCardEffect> Optional<T> stageThreeEffect(
            GameState state, Catalog catalog, PlayerId player, Class<T> effectType) {
        return stageThreeCard(state, player)
                .map(holder -> catalog.leadershipCards().get(holder.card()))
                .filter(def -> def != null && !def.effects().isEmpty() && effectType.isInstance(def.effects().get(0)))
                .map(def -> effectType.cast(def.effects().get(0)));
    }

    /**
     * (Return To Aiur) whether {@code owner}'s transports currently "cannot be destroyed (except
     * voluntarily)" — every involuntary transport-destruction site must skip them while this holds.
     */
    public static boolean hasTransportImmunity(GameState state, PlayerId owner) {
        Integer left = state.transportImmunity().get(owner);
        return left != null && left > 0;
    }

    /** (Ultimate Sacrifice) whether {@code player} controls at least one unit on the board to pay with. */
    public static boolean hasFriendlyUnitOnBoard(GameState state, PlayerId player) {
        for (Unit unit : state.units().values()) {
            if (unit.inArea().isPresent() && UnitQuery.controllerOf(unit).equals(player)) {
                return true;
            }
        }
        return false;
    }
}
