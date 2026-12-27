package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.ScenarioDef;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.UnitQuery;
import engine.query.VariantQuery;
import engine.rules.RuleId;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GuardTokenId;
import engine.state.InstallationId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.TransportId;
import engine.state.UnitId;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/** The rules Galactic Conquest and Survival add to a game ({@code VAR-BG-010}…{@code 030}, {@code VAR-BW-200}). */
final class VariantDecider {

    private VariantDecider() {
    }

    /**
     * What {@code player} gets where a rule gives him {@code amount} conquest points: the points;
     * nothing in Galactic Conquest ({@code RuleId.VAR_BG_010}); in Survival as many resource tokens
     * of his choice ({@code RuleId.VAR_BW_200}); in a scenario whichever of the three it says
     * ({@code RuleId.SCEN_BW_110}, {@code RuleId.SCEN_BW_220}). Every rule that gives conquest points asks here.
     */
    static List<Event> conquestPoints(GameState state, PlayerId player, int amount) {
        Optional<ScenarioDef> scenario = state.ruleset().scenario();
        if (scenario.isPresent()
                && scenario.get().gainConquestPoints().contains(state.players().get(player).faction())) {
            return List.of(new Event.ConquestPointsGained(player, amount));
        }
        if (scenario.isPresent() && !scenario.get().tokensForConquestPoints()) {
            return List.of();
        }
        if (scenario.isPresent() || VariantQuery.survival(state)) {
            return state.players().get(player).eliminated()
                    ? List.of() : List.of(new Event.ResourceTokensOwed(player, amount));
        }
        return VariantQuery.galacticConquest(state)
                ? List.of() : List.of(new Event.ConquestPointsGained(player, amount));
    }

    /** {@code RuleId.VAR_BW_200}: {@code command.player()} takes all the resource tokens he is owed, split as he likes. */
    static Decider.DecideOutcome decideTakeOwedResourceTokens(GameState state, Command.TakeOwedResourceTokens command) {
        int owed = !state.flow().stack().isEmpty()
                && state.flow().stack().get(0) instanceof Frame.RegroupingFrame frame
                ? frame.owedResourceTokens().getOrDefault(command.player(), 0) : 0;
        if (owed == 0) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoResourceTokenChoicePending(command.player(), RuleId.VAR_BW_200));
        }
        int total = 0;
        for (int amount : command.tokens().values()) {
            if (amount < 0) {
                return new Decider.DecideOutcome.Refused(new Rejection.InvalidResourceTokenChoice(RuleId.VAR_BW_200));
            }
            total += amount;
        }
        if (total != owed) {
            return new Decider.DecideOutcome.Refused(new Rejection.InvalidResourceTokenChoice(RuleId.VAR_BW_200));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.OwedResourceTokensTaken(command.player(), command.tokens())));
    }

    /** {@code RuleId.VAR_BW_200}: whether anybody still in the game has tokens to take before the round can end. */
    static boolean owesResourceTokens(GameState state, Frame.RegroupingFrame frame) {
        return frame.owedResourceTokens().keySet().stream()
                .anyMatch(player -> !state.players().get(player).eliminated());
    }

    /**
     * {@code RuleId.VAR_BG_030}: once the Event deck is empty, the discarded Stage III cards are
     * shuffled into a new one. With none discarded yet, the deck stays empty until one is.
     */
    static List<Event> rebuildEventDeck(GameState state, Catalog catalog) {
        boolean rebuilds = VariantQuery.galacticConquest(state)
                || state.ruleset().scenario().map(ScenarioDef::rebuildsEventDeck).orElse(false);
        if (!rebuilds || !state.eventDeck().isEmpty()) {
            return List.of();
        }
        List<EventCardId> discarded = state.eventCards().values().stream()
                .filter(card -> card.location() instanceof EventCardLocation.Discarded)
                .map(EventCard::id)
                .filter(id -> catalog.eventCards().get(id).stage() == Stage.III)
                .sorted(Comparator.comparingInt(EventCardId::index))
                .toList();
        if (discarded.isEmpty()) {
            return List.of();
        }
        BattleDecider.Shuffled<EventCardId> shuffled = BattleDecider.shuffle(state.rng(), discarded);
        return List.of(new Event.EventDeckRebuilt(TreePVector.from(shuffled.items()), shuffled.next()));
    }

    /**
     * {@code RuleId.VAR_BW_200}/{@code RuleId.WIN_BG_100}: a player eliminated for having no base
     * can still have units on the board, and may not affect the game any more, so his pieces leave
     * it. An open battle is finished first: its skirmishes name the units.
     */
    static List<Event> removeEliminatedPlayersPieces(GameState state) {
        if (!VariantQuery.survival(state)
                || state.flow().stack().stream().anyMatch(Frame.BattleFrame.class::isInstance)) {
            return List.of();
        }
        for (Player player : state.players().values()) {
            if (!player.eliminated()) {
                continue;
            }
            PlayerId id = player.id();
            PSet<UnitId> units = state.units().values().stream()
                    .filter(unit -> UnitQuery.controllerOf(unit).equals(id))
                    .map(unit -> unit.id())
                    .collect(Collectors.collectingAndThen(Collectors.toSet(), HashTreePSet::from));
            PSet<InstallationId> installations = ownedBy(state.installations().keySet(), id, InstallationId::owner);
            PSet<TransportId> transports = ownedBy(state.transports().keySet(), id, TransportId::owner);
            PSet<GuardTokenId> guardTokens = ownedBy(state.guardTokens().keySet(), id, GuardTokenId::owner);
            if (!(units.isEmpty() && installations.isEmpty() && transports.isEmpty() && guardTokens.isEmpty())) {
                return List.of(new Event.EliminatedPlayerPiecesRemoved(
                        id, units, installations, transports, guardTokens));
            }
        }
        return List.of();
    }

    private static <T> PSet<T> ownedBy(
            Set<T> ids, PlayerId player, Function<T, PlayerId> owner) {
        PSet<T> owned = HashTreePSet.empty();
        for (T id : ids) {
            if (owner.apply(id).equals(player)) {
                owned = owned.plus(id);
            }
        }
        return owned;
    }
}
