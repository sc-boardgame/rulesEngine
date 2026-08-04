package engine.query;

import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.ResourceCardDef;
import engine.catalog.Stage;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Locates the {@link PendingLeadershipChoice} on whichever frame currently carries one — {@code
 * Frame.SetupFrame} ({@code SET-BW-075}) or {@code Frame.RegroupingFrame} ({@code REGR-BW-107}),
 * per docs/brood-war-plan.md §3 Decision D3's "one implementation" note. Like {@link RoundQuery},
 * this is structural navigation ("which frame, if either, holds one"), not a rule judgment, so —
 * following that class's own precedent — it is safe to call from both {@code Decider} and {@code
 * Applier}.
 */
public final class LeadershipChoiceQuery {

    private LeadershipChoiceQuery() {
    }

    /** The open {@link PendingLeadershipChoice} on the stack's top frame, if any. */
    public static Optional<PendingLeadershipChoice> pendingChoice(GameState state) {
        if (state.flow().stack().isEmpty()) {
            return Optional.empty();
        }
        return switch (state.flow().stack().get(0)) {
            case Frame.SetupFrame f -> f.pendingLeadershipChoice();
            case Frame.RegroupingFrame f -> f.pendingLeadershipChoice();
            default -> Optional.empty();
        };
    }

    /**
     * {@code RuleId.LEAD_BW_030}: whether every non-eliminated seated player already holds a chosen
     * Leadership card for {@code stage} — the "already chosen for this stage" fact both {@code
     * SET-BW-075} (has the roster for this game's one-and-only Stage I choose finished?) and
     * {@code REGR-BW-107} (should this Regrouping Phase's own Choose-Leadership-Cards step be
     * skipped entirely?) read, derived from {@code Player.chosenLeadershipCards} rather than
     * stored, since nothing else ever removes an entry from that set once added.
     */
    public static boolean alreadyChosenForStage(GameState state, Stage stage) {
        for (Player player : state.players().values()) {
            if (player.eliminated()) {
                continue;
            }
            boolean chosen = false;
            for (LeadershipCardId card : player.chosenLeadershipCards()) {
                if (card.stage() == stage) {
                    chosen = true;
                    break;
                }
            }
            if (!chosen) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code REGR-BW-107}: the {@link Stage} whose Event cards are currently on top of the deck —
     * "a new game stage has been reached" reads this the same way {@code
     * WinQuery#isTopEventCardStageIII} already does for {@code WIN-BG-060}. Empty only if the
     * Event deck itself is empty, a state no base-game mechanic reshuffles into and Brood War
     * doesn't either — a defensive absence, not a reachable game state.
     */
    public static Optional<Stage> currentStage(GameState state, Catalog catalog) {
        if (state.eventDeck().isEmpty()) {
            return Optional.empty();
        }
        EventCardId top = state.eventDeck().get(0);
        EventCardDef def = catalog.eventCards().get(top);
        return def == null ? Optional.empty() : Optional.of(def.stage());
    }

    /**
     * {@code LEAD-BW-030}: whether {@code REGR-BW-107}'s own "Choose Leadership Cards" step needs
     * to genuinely open a roster right now — Brood War only, and only once for each stage reached
     * (never for the base game, and never a second time for a stage already resolved, including
     * {@code SET-BW-075}'s own Stage I choice at Setup — {@link #alreadyChosenForStage} reads the
     * same {@code Player.chosenLeadershipCards} fact regardless of which step originally set it).
     */
    public static boolean needsChoiceThisRegroupingPhase(GameState state, Catalog catalog) {
        if (!state.ruleset().broodWar()) {
            return false;
        }
        Optional<Stage> stage = currentStage(state, catalog);
        return stage.isPresent() && !alreadyChosenForStage(state, stage.get());
    }

    /**
     * (Endless Hunger, Orbital Platform) every additional permanent Resource card {@code player}'s
     * own chosen Leadership cards have granted him — derived from {@code
     * Player.chosenLeadershipCards} rather than stored, since choosing a card is already the one
     * fact that determines whether its grant applies, forever, for the rest of the game (no base-
     * game or Brood War mechanic ever revokes a chosen card's own effect). Empty for every
     * base-game player, and for a Brood War player who chose no {@code LeadershipCardEffect
     * .GrantsPermanentResources} card. Order is deterministic (catalog map iteration, itself
     * insertion-ordered from {@code LeadershipCardFixtures}), giving {@code
     * ResourceCardId.PermanentResourceId#index} a stable meaning across repeated calls.
     */
    public static List<ResourceCardDef> grantedPermanentResources(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        if (p == null) {
            return List.of();
        }
        List<ResourceCardDef> granted = new ArrayList<>();
        for (LeadershipCardId cardId : p.chosenLeadershipCards()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def == null || def.effects().isEmpty()) {
                continue;
            }
            if (def.effects().get(0) instanceof LeadershipCardEffect.GrantsPermanentResources grant) {
                granted.addAll(grant.resources());
            }
        }
        return granted;
    }

    /**
     * (Forward Planning) whether {@code player}'s chosen Leadership cards include one granting
     * {@code LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet} — "you receive 2 bases...
     * place 1 of them on each planet that you place (instead of 1 base on a single planet)",
     * overriding {@code GAL-BG-080}'s ordinary single mandatory base for the rest of Setup's
     * galaxy-placement steps.
     */
    public static boolean grantsSecondBasePerPlanet(GameState state, Catalog catalog, PlayerId player) {
        return hasEffect(state, catalog, player, LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet.class);
    }

    /**
     * (Glimpse Of The Future) the one seated player, if any, whose chosen Leadership card grants
     * {@code LeadershipCardEffect.ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute}
     * — overrides {@code GAL-BG-100}'s ordinary "each player places his own z-axis route" for the
     * whole game, letting this player submit {@code Command.PlaceZAxisRoute} in place of whoever's
     * own turn it nominally is (the route's own ownership stays with the nominal placer regardless
     * of who submitted the command). At most one player can ever hold this — the card is Kerrigan's
     * own, and a faction is claimed by at most one seat per game.
     */
    public static Optional<PlayerId> zAxisRouteController(GameState state, Catalog catalog) {
        for (Player player : state.players().values()) {
            if (hasEffect(state, catalog, player.id(),
                    LeadershipCardEffect.ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute.class)) {
                return Optional.of(player.id());
            }
        }
        return Optional.empty();
    }

    private static boolean hasEffect(
            GameState state, Catalog catalog, PlayerId player, Class<? extends LeadershipCardEffect> effectType) {
        Player p = state.players().get(player);
        if (p == null) {
            return false;
        }
        for (LeadershipCardId cardId : p.chosenLeadershipCards()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def != null && !def.effects().isEmpty() && effectType.isInstance(def.effects().get(0))) {
                return true;
            }
        }
        return false;
    }
}
