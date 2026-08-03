package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipChoiceQuery;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.RoundQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * The "Choose Leadership Cards" mechanism ({@code LEAD-BW-020}, BW3, docs/brood-war-plan.md §3
 * Decision D3) — shared verbatim between {@code SET-BW-075} (Setup) and {@code REGR-BW-107}
 * (Regrouping), each of which only ever needs to fold {@link #openChoice}'s events alongside its
 * own step-advance event; every other command routes through {@link #decideChooseLeadershipCard}
 * directly, agnostic of which frame the pending choice sits on.
 */
final class LeadershipDecider {

    private LeadershipDecider() {
    }

    /**
     * {@code SET-BW-075}/{@code REGR-BW-107}: opens a fresh roster for {@code stage} — every
     * non-eliminated seated player.
     */
    static List<Event> openChoice(GameState state, Stage stage) {
        PSet<PlayerId> awaiting = HashTreePSet.from(
                state.players().values().stream().filter(p -> !p.eliminated()).map(Player::id).toList());
        return List.of(new Event.LeadershipChoiceOpened(stage, awaiting));
    }

    /**
     * {@code LEAD-BW-020}: {@code command.player()} commits {@code command.card()} — legal only
     * while a {@code PendingLeadershipChoice} is open and names him in its {@code awaiting}
     * roster, naming one of his own faction's Leadership cards matching the roster's stage whose
     * own effect is already offered ({@code LeadershipCardOfferingQuery.isOffered}). Once the last
     * awaiting player commits, also reveals the whole roster and resolves every chosen card in
     * {@code LEAD-BW-040}'s clockwise-from-first-player order in the same command.
     */
    static Decider.DecideOutcome decideChooseLeadershipCard(
            GameState state, Catalog catalog, Command.ChooseLeadershipCard command) {
        var pending = LeadershipChoiceQuery.pendingChoice(state);
        if (pending.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoLeadershipChoicePending(RuleId.LEAD_BW_020));
        }
        PendingLeadershipChoice choice = pending.get();
        if (!choice.awaiting().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAwaitingLeadershipChoice(command.player(), RuleId.LEAD_BW_020));
        }
        LeadershipCardDef def = catalog.leadershipCards().get(command.card());
        Player player = state.players().get(command.player());
        if (def == null || def.faction() != player.faction() || command.card().stage() != choice.stage()) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongLeadershipCardFactionOrStage(
                    command.player(), command.card(), RuleId.LEAD_BW_020));
        }
        if (!LeadershipCardOfferingQuery.isOffered(def)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.LeadershipCardEffectNotYetAvailable(command.card(), RuleId.LEAD_BW_020));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.LeadershipCardCommitted(command.player(), command.card()));
        PSet<PlayerId> stillAwaiting = choice.awaiting().minus(command.player());
        if (!stillAwaiting.isEmpty()) {
            return new Decider.DecideOutcome.Decided(events);
        }

        PMap<PlayerId, LeadershipCardId> allChosen = choice.committed().plus(command.player(), command.card());
        PSet<PlayerId> keptInPlayArea = HashTreePSet.empty();
        for (Map.Entry<PlayerId, LeadershipCardId> entry : allChosen.entrySet()) {
            LeadershipCardDef chosenDef = catalog.leadershipCards().get(entry.getValue());
            if (chosenDef.keepInPlayArea()) {
                keptInPlayArea = keptInPlayArea.plus(entry.getKey());
            }
        }
        events.add(new Event.LeadershipCardsRevealed(choice.stage(), allChosen, keptInPlayArea));

        GameState working = Applier.applyAll(state, events);
        for (PlayerId seated : RoundQuery.seatingOrder(working)) {
            LeadershipCardId cardId = allChosen.get(seated);
            if (cardId == null) {
                continue;
            }
            LeadershipCardDef chosenDef = catalog.leadershipCards().get(cardId);
            List<Event> resolution = resolveEffect(working, catalog, seated, chosenDef);
            events.addAll(resolution);
            working = Applier.applyAll(working, resolution);
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code LEAD-BW-050}: a card with no {@link LeadershipCardEffect} (every Special-Victory-trait
     * card, plus any not-yet-authored card — structurally unreachable here, since {@link
     * LeadershipCardOfferingQuery#isOffered} already refused it at commit time) needs no further
     * resolution beyond {@link Event.LeadershipCardsRevealed}'s own bookkeeping fold. The switch's
     * {@code default} is exhaustive-in-practice, not exhaustive-in-syntax: extended with one real
     * case per sub-milestone as each {@link LeadershipCardEffect} variant is authored, always
     * staying in lockstep with {@link LeadershipCardOfferingQuery}'s own offering gate.
     */
    private static List<Event> resolveEffect(GameState state, Catalog catalog, PlayerId player, LeadershipCardDef def) {
        if (def.effects().isEmpty()) {
            return List.of();
        }
        LeadershipCardEffect effect = def.effects().get(0);
        return switch (effect) {
            // BW3.8 (Endless Hunger, Orbital Platform): no trailing event at all — choosing the
            // card already recorded it in Player.chosenLeadershipCards (this same command's own
            // Event.LeadershipCardsRevealed fold, above), and every reader of a player's granted
            // permanent resources (ResourcePaymentQuery, WinQuery) derives them from that fact
            // directly via engine.query.LeadershipChoiceQuery#grantedPermanentResources.
            case LeadershipCardEffect.GrantsPermanentResources ignored -> List.of();
            default -> throw new IllegalStateException(
                    "LeadershipCardEffect resolution not yet authored (unreachable via LeadershipCardOfferingQuery): "
                            + effect);
        };
    }
}
