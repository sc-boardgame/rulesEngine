package engine.reduce.decider;

import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.Cost;
import engine.catalog.ResourceType;
import engine.catalog.TechnologyOutcome;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.SpecialOrderQuery;
import engine.rules.RuleId;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResearchStep;
import engine.state.ResourceCardId;
import engine.state.SpecialResearchCapability;
import engine.state.TechnologyDestination;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Research-order content ({@code RCH-BG-*}): the two remaining sub-steps a {@code
 * Frame.ResearchFrame} can genuinely sit at once {@code ExecutionDecider.decideExecuteOrder} has
 * already committed to the order and folded in Step 1's mandatory Event-card draw. Step 2's
 * Combat-card draw ({@code Command.DrawResearchCombatCards}) and Step 3's technology purchase
 * ({@code Command.PurchaseTechnology}) are each a single, all-or-nothing action — unlike {@code
 * BuildStep}, resolving either one (by acting, or by {@code Command.PassResearchStep} declining)
 * advances the frame or closes the order outright in the same {@code decide} call, so this class
 * needs no per-order tally field the way {@code BuildFrame}'s own repeatable steps do. Closing a
 * Research order emits a bare {@code Event.OrderReturned}, exactly like every other terminal leaf —
 * {@code Decider.closeOrderTail} supplies the turn-advance-or-phase-end tail.
 */
final class ResearchDecider {

    private ResearchDecider() {
    }

    /**
     * {@code RuleId.RCH_BG_040}: draws three Combat cards ({@code BattleDecider.drawCombatCards},
     * reused verbatim — {@code RuleId.RCH_BG_080}'s reshuffle-on-exhaustion applies the same way it
     * does for Battle's own Step 3 draw) while {@code Frame.ResearchFrame} sits at {@link
     * ResearchStep#COMBAT_CARDS}. A single, all-or-nothing action: always followed, in the same
     * {@code Decided} list, by {@code Event.ResearchStepAdvanced} to {@link
     * ResearchStep#TECHNOLOGY} — {@code RCH-BG-020}'s fixed sequence has nothing else left to do at
     * Step 2 once this resolves.
     */
    static Decider.DecideOutcome decideDrawResearchCombatCards(GameState state, Command.DrawResearchCombatCards draw) {
        ResearchFrameCheck check = currentResearchFrame(state, draw.player(), draw.order());
        if (check instanceof ResearchFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ResearchFrame frame = ((ResearchFrameCheck.Ok) check).frame();
        if (frame.step() != ResearchStep.COMBAT_CARDS) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongResearchStep(frame.step(), RuleId.RCH_BG_020));
        }
        Player player = state.players().get(draw.player());
        BattleDecider.DrawResult result = BattleDecider.drawCombatCards(state.rng(), player, 3);
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.CombatCardsDrawn(draw.player(), result.hand(), result.drawPile(), result.discardPile(), result.rng()),
                new Event.ResearchStepAdvanced(draw.order(), ResearchStep.TECHNOLOGY)));
    }

    /**
     * {@code RuleId.RCH_BG_020}: {@code pass.player()} declines whichever sub-step the open {@code
     * Frame.ResearchFrame} currently sits at. Declining {@link ResearchStep#COMBAT_CARDS} advances
     * to {@link ResearchStep#TECHNOLOGY}; declining {@code TECHNOLOGY} — the order's own last
     * sub-step — closes it, mirroring {@code BuildDecider.decidePassBuildStep}'s own last-step shape.
     */
    static Decider.DecideOutcome decidePassResearchStep(GameState state, Catalog catalog, Command.PassResearchStep pass) {
        ResearchFrameCheck check = currentResearchFrame(state, pass.player(), pass.order());
        if (check instanceof ResearchFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ResearchFrame frame = ((ResearchFrameCheck.Ok) check).frame();
        return switch (frame.step()) {
            case COMBAT_CARDS -> new Decider.DecideOutcome.Decided(
                    List.of(new Event.ResearchStepAdvanced(pass.order(), ResearchStep.TECHNOLOGY)));
            case TECHNOLOGY -> new Decider.DecideOutcome.Decided(List.of(
                    SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet())
                    ? new Event.ResearchStepAdvanced(pass.order(), ResearchStep.SPECIAL_CAPABILITY)
                    : new Event.OrderReturned(pass.order(), frame.planet(),
                            SpecialOrderQuery.returnsToSpecialOrderPool(state, catalog, frame.order(), frame.planet()))));
            case SPECIAL_CAPABILITY -> new Decider.DecideOutcome.Refused(
                    new Rejection.WrongResearchStep(frame.step(), RuleId.SPO_BG_090));
        };
    }

    /**
     * {@code RuleId.RCH_BG_050}: every {@code Player.technologyDeck} card whose {@code
     * CardDef.TechnologyCard.techName} matches {@code purchase.techName()} must be non-empty (else
     * {@code Rejection.TechnologyNotInDeck}); its shared {@code Cost} (any one matching card's,
     * {@code RCH-BG-050}'s "paying the cost only once") is classified via {@code
     * BuildDecider.classifyPayment} — reused verbatim, a technology purchase pays through the same
     * worker-to-Resource-card mechanism every other purchase in the engine does. On success, routes
     * the gained cards per {@code RuleId.RCH_BG_060} ({@link #buildPurchaseEvent}). For an ordinary
     * order, {@code TECHNOLOGY} is the order's own last sub-step, so this closes the order in the
     * same {@code Decided} list; a special order instead advances to {@code
     * ResearchStep.SPECIAL_CAPABILITY}, {@code SPO-BG-090}'s own mandatory either/or choice.
     */
    static Decider.DecideOutcome decidePurchaseTechnology(
            GameState state, Catalog catalog, Command.PurchaseTechnology purchase) {
        ResearchFrameCheck check = currentResearchFrame(state, purchase.player(), purchase.order());
        if (check instanceof ResearchFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ResearchFrame frame = ((ResearchFrameCheck.Ok) check).frame();
        if (frame.step() != ResearchStep.TECHNOLOGY) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongResearchStep(frame.step(), RuleId.RCH_BG_020));
        }
        Player player = state.players().get(purchase.player());
        TechnologyPurchaseLegality legality = classifyTechnologyPurchase(catalog, player, purchase.techName());
        if (legality instanceof TechnologyPurchaseLegality.Failed failed) {
            return new Decider.DecideOutcome.Refused(failed.rejection());
        }
        TechnologyPurchaseLegality.Ok legalityOk = (TechnologyPurchaseLegality.Ok) legality;
        return switch (BuildDecider.classifyPayment(
                state, catalog, purchase.player(), purchase.payment(), legalityOk.cost())) {
            case BuildDecider.PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
            case BuildDecider.PaymentResult.Ok ok -> {
                PSet<CardId> gained = HashTreePSet.from(legalityOk.matching());
                PSet<CardId> newTechnologyDeck = player.technologyDeck().minusAll(legalityOk.matching());
                Event.TechnologyPurchased purchased = buildPurchaseEvent(
                        state, player, purchase, gained, newTechnologyDeck, legalityOk.outcome(), ok.payments(),
                        ok.tokensSpent());
                List<Event> events = new ArrayList<>();
                events.add(purchased);
                events.add(SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet())
                        ? new Event.ResearchStepAdvanced(purchase.order(), ResearchStep.SPECIAL_CAPABILITY)
                        : new Event.OrderReturned(purchase.order(), frame.planet(),
                                SpecialOrderQuery.returnsToSpecialOrderPool(state, catalog, frame.order(), frame.planet())));
                yield new Decider.DecideOutcome.Decided(events);
            }
        };
    }

    /**
     * {@code RuleId.SPO_BG_090}: {@code choose.player()} resolves a special order's own
     * mandatory either/or choice while {@code Frame.ResearchFrame} sits at {@link
     * ResearchStep#SPECIAL_CAPABILITY}. {@code SpecialResearchCapability#DRAW_EVENT_CARD} (option
     * A, {@code RuleId.SPO_BG_100}) draws one Event card the same deterministic-pop way {@code
     * ExecutionDecider}'s own Step 1 draw does — always legal, and takes no {@code choose.card()}
     * (refused with {@code Rejection.InvalidTechCardChoice} if one is named anyway). {@code
     * TECH_CARD_TO_HAND} (option B, {@code RuleId.SPO_BG_110}) is refused ({@code
     * Rejection.NoTechnologyPurchasedThisOrder}) unless {@code frame.purchasedCombatDeckCards()}
     * names a card this order actually gained, and refused ({@code Rejection.InvalidTechCardChoice})
     * unless {@code choose.card()} names one of those — a purchased design's several physical copies
     * are not fungible (e.g. Yamato Gun's two copies carry different attack values), so which one
     * moves from {@code Player.combatCardDrawPile} to {@code Player.hand} is the player's own choice,
     * not one the engine may make on his behalf. Either branch closes the order in the same {@code
     * Decided} list: {@code SPECIAL_CAPABILITY} is always a special order's own true last sub-step.
     */
    static Decider.DecideOutcome decideChooseSpecialResearchCapability(
            GameState state, Catalog catalog, Command.ChooseSpecialResearchCapability choose) {
        ResearchFrameCheck check = currentResearchFrame(state, choose.player(), choose.order());
        if (check instanceof ResearchFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ResearchFrame frame = ((ResearchFrameCheck.Ok) check).frame();
        if (frame.step() != ResearchStep.SPECIAL_CAPABILITY) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongResearchStep(frame.step(), RuleId.SPO_BG_090));
        }
        boolean toSpecialOrderPool =
                SpecialOrderQuery.returnsToSpecialOrderPool(state, catalog, frame.order(), frame.planet());
        return switch (choose.choice()) {
            case DRAW_EVENT_CARD -> {
                if (choose.card().isPresent()) {
                    yield new Decider.DecideOutcome.Refused(new Rejection.InvalidTechCardChoice(RuleId.SPO_BG_110));
                }
                // RuleId.SPO_BG_100: draw one additional Event card.
                List<Event> drawn = new ArrayList<>();
                // RuleId.SET_BG_070: the Event deck is never reshuffled, so a draw from an empty deck draws
                // nothing and the rest of the action still happens (as Hasten The End already reads it).
                if (!state.eventDeck().isEmpty()) {
                    drawn.add(new Event.EventCardDrawn(choose.player(), state.eventDeck().get(0)));
                }
                drawn.add(new Event.OrderReturned(choose.order(), frame.planet(), toSpecialOrderPool));
                yield new Decider.DecideOutcome.Decided(drawn);
            }
            case TECH_CARD_TO_HAND -> {
                if (frame.purchasedCombatDeckCards().isEmpty()) {
                    yield new Decider.DecideOutcome.Refused(
                            new Rejection.NoTechnologyPurchasedThisOrder(RuleId.SPO_BG_110));
                }
                if (choose.card().isEmpty() || !frame.purchasedCombatDeckCards().contains(choose.card().get())) {
                    yield new Decider.DecideOutcome.Refused(new Rejection.InvalidTechCardChoice(RuleId.SPO_BG_110));
                }
                CardId chosen = choose.card().get();
                Player player = state.players().get(choose.player());
                PVector<CardId> newDrawPile = player.combatCardDrawPile().minus(chosen);
                PSet<CardId> newHand = player.hand().plus(chosen);
                yield new Decider.DecideOutcome.Decided(List.of(
                        new Event.TechnologyCardMovedToHand(
                                choose.order(), choose.player(), chosen, newDrawPile, newHand),
                        new Event.OrderReturned(choose.order(), frame.planet(), toSpecialOrderPool)));
            }
        };
    }

    /**
     * Rule evaluation's result for a proposed technology purchase: every matching design copy
     * ({@code RCH-BG-050}'s "paying the cost only once" for however many physical copies of that
     * design {@code player} owns), its shared cost, and its {@code TechnologyOutcome} — or why it's
     * illegal. Package-private: {@code EventCardDecider} reuses this verbatim for
     * Technological Advance/Technological Breakthrough, since a card-funded technology purchase
     * obeys the same {@code RuleId.RCH_BG_050} "must be in your Technology deck" legality an
     * ordinary Research-order purchase does.
     */
    sealed interface TechnologyPurchaseLegality {
        record Ok(List<CardId> matching, Cost cost, TechnologyOutcome outcome) implements TechnologyPurchaseLegality {
        }

        record Failed(Rejection rejection) implements TechnologyPurchaseLegality {
        }
    }

    /** See {@link TechnologyPurchaseLegality}. */
    static TechnologyPurchaseLegality classifyTechnologyPurchase(Catalog catalog, Player player, String techName) {
        List<CardId> matching = player.technologyDeck().stream()
                .filter(id -> catalog.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals(techName))
                .sorted(Comparator.comparingInt(CardId::index))
                .toList();
        if (matching.isEmpty()) {
            return new TechnologyPurchaseLegality.Failed(new Rejection.TechnologyNotInDeck(techName, RuleId.RCH_BG_050));
        }
        CardDef.TechnologyCard sample = (CardDef.TechnologyCard) catalog.cards().get(matching.get(0));
        return new TechnologyPurchaseLegality.Ok(matching, sample.cost(), sample.outcome());
    }

    /**
     * {@code RuleId.RCH_BG_060}: routes {@code gained} per {@code outcome}'s own shape — {@code
     * TechnologyOutcome.PermanentPlayAreaEffect} joins {@code Player.playAreaTechnologies}
     * untouched, everything else ({@code JoinsCombatDeckAsStandard}/{@code AsReinforcement}) joins
     * the Combat deck and triggers {@code RuleId.RCH_BG_070}'s own whole-deck reshuffle ({@code
     * BattleDecider.shuffle}, reused verbatim) — {@code player}'s current draw pile, discard pile,
     * and the newly gained cards combined, freshly shuffled. The play-area branch carries {@code
     * player}'s existing draw/discard piles and {@code state.rng()} unchanged — a harmless
     * pass-through, the same convention {@code Event.CombatCardsDrawn} already follows when no
     * reshuffle was needed.
     */
    private static Event.TechnologyPurchased buildPurchaseEvent(
            GameState state, Player player, Command.PurchaseTechnology purchase, PSet<CardId> gained,
            PSet<CardId> newTechnologyDeck, TechnologyOutcome outcome, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent) {
        if (outcome instanceof TechnologyOutcome.PermanentPlayAreaEffect) {
            PSet<CardId> newPlayArea = player.playAreaTechnologies().plusAll(gained);
            return new Event.TechnologyPurchased(
                    purchase.order(), purchase.player(), purchase.techName(), gained,
                    TechnologyDestination.PLAY_AREA, newTechnologyDeck, player.combatCardDrawPile(),
                    player.discardPile(), newPlayArea, payments, tokensSpent, state.rng());
        }
        List<CardId> combined = new ArrayList<>(player.combatCardDrawPile());
        combined.addAll(player.discardPile());
        combined.addAll(gained);
        BattleDecider.Shuffled<CardId> shuffled = BattleDecider.shuffle(state.rng(), combined);
        return new Event.TechnologyPurchased(
                purchase.order(), purchase.player(), purchase.techName(), gained,
                TechnologyDestination.COMBAT_DECK, newTechnologyDeck, TreePVector.from(shuffled.items()),
                HashTreePSet.empty(), player.playAreaTechnologies(), payments, tokensSpent, shuffled.next());
    }

    /** Rule evaluation's result for locating the open research frame: the frame itself, or why there isn't one. */
    private sealed interface ResearchFrameCheck {
        record Ok(Frame.ResearchFrame frame) implements ResearchFrameCheck {
        }

        record Refused(Rejection rejection) implements ResearchFrameCheck {
        }
    }

    /**
     * The shared frame-lookup every Research command needs: a {@code Frame.ResearchFrame} for
     * exactly {@code order} is open on top of the stack (else {@code
     * Rejection.NoResearchInProgress}, {@code RuleId.RCH_BG_020}), belonging to {@code player}
     * (else {@code Rejection.NotYourTurn}, {@code RuleId.EXEC_BG_010}, reading "current" off the
     * {@code ExecutionFrame} the research frame always sits directly above) — mirrors {@code
     * BuildDecider#currentBuildFrame}/{@code MobilizeDecider#currentMobilizeFrame} exactly.
     */
    private static ResearchFrameCheck currentResearchFrame(GameState state, PlayerId player, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ResearchFrame researchFrame)
                || !researchFrame.order().equals(order)) {
            return new ResearchFrameCheck.Refused(new Rejection.NoResearchInProgress(order, RuleId.RCH_BG_020));
        }
        Frame.ExecutionFrame executionFrame = (Frame.ExecutionFrame) stack.get(1);
        if (!executionFrame.current().equals(player)) {
            return new ResearchFrameCheck.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), player, RuleId.EXEC_BG_010));
        }
        return new ResearchFrameCheck.Ok(researchFrame);
    }
}
