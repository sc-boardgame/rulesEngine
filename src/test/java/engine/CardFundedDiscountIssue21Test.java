package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Payment;
import engine.event.Event;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * sc-boardgame/ui-browser#21: <i>"For the technology I just bought the suggested payments in the
 * console were 1 gas even though I had 1 discount"</i> — the technology was bought by executing
 * <b>Technological Advance</b>, whose printed text funds it at a one-resource discount
 * ({@code EventCardEffect.GrantsTechnology(free = false)}).
 *
 * <p>The rules and the {@code decide} path were both already right: {@code
 * EventCardDecider#resolveGrantsTechnology} passes {@code !effect.free()} to {@code
 * BuildDecider#classifyPayment}, so a one-resource-short payment IS accepted — which is why
 * hand-editing the payment down worked in the reported game. What was wrong is the payment the
 * engine <b>suggests</b>: {@code LegalCommandGenerator#canonicalDiscountedPayment} tried the FULL
 * price first and only fell back to the discounted one if the full price was unaffordable, so a
 * player who could afford full price was always offered it.
 *
 * <p>That full-price-first ordering is correct for {@code SPO-BG-060}'s special-Build-order
 * discount, where claiming it burns {@code Frame.BuildFrame.specialDiscountUsed} — one per order,
 * worth saving for a pricier item. A card-funded grant has no such scarcity: the card is spent when
 * it is executed whether or not the discount is used, so there is nothing to save it for and the
 * full price is strictly worse for the player.
 */
class CardFundedDiscountIssue21Test {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final ResourceCardId KERRIGAN_GAS = new ResourceCardId.PermanentResourceId(KERRIGAN, 1);

    private final Engine engine = new EngineImpl(CATALOG);

    private static EventCardId eventCardNamed(String printedName) {
        return CATALOG.eventCards().entrySet().stream()
                .filter(e -> e.getValue().printedName().equals(printedName))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
    }

    private static List<CardId> techCardsNamed(String techName) {
        return CATALOG.factionCardPool().get(Faction.KERRIGAN).stream()
                .filter(id -> CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals(techName))
                .sorted((a, b) -> Integer.compare(a.index(), b.index()))
                .toList();
    }

    private static Player kerrigan(PSet<CardId> technologyDeck) {
        // Four available workers — comfortably enough to pay the FULL price, which is the whole
        // point: the bug only shows when the player CAN afford full price.
        return new Player(
                KERRIGAN, GameStateFixtures.factionOf(KERRIGAN), 0, new WorkerPool(4, 0, HashTreePMap.empty()),
                HashTreePMap.singleton(BuildingType.FIRST, 1), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), technologyDeck, HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static Player raynor() {
        return new Player(
                RAYNOR, GameStateFixtures.factionOf(RAYNOR), 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * "Consume" — Zerg, 0 mineral / 1 gas, the same shape as the reported Cloaking Field (Protoss,
     * 0 mineral / 1 gas). One resource off a 1-gas technology is FREE, so the discounted suggestion
     * is an empty payment map — a legal payment, not a missing one.
     */
    private static GameState stateHoldingTechnologicalAdvance(String cardName) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(kerrigan(HashTreePSet.from(techCardsNamed(cardName))))
                .player(raynor())
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(eventCardNamed("Technological Advance"), new EventCardLocation.Revealed(KERRIGAN))
                .build();
    }

    private List<EventCardResolution.PurchaseTechnologyChoice> offeredChoicesFor(GameState state, String techName) {
        return engine.legalCommands(state, KERRIGAN).stream()
                .filter(c -> c instanceof Command.PlayEventCard)
                .map(c -> (Command.PlayEventCard) c)
                .flatMap(c -> c.resolutions().values().stream())
                .filter(r -> r instanceof EventCardResolution.PurchaseTechnologyChoice)
                .map(r -> (EventCardResolution.PurchaseTechnologyChoice) r)
                .filter(r -> r.techName().equals(techName))
                .toList();
    }

    @Test
    void technologicalAdvanceSuggestsTheDISCOUNTEDPriceNotTheFullOne() {
        GameState state = stateHoldingTechnologicalAdvance("Consume");

        List<EventCardResolution.PurchaseTechnologyChoice> offered = offeredChoicesFor(state, "Consume");

        assertFalse(offered.isEmpty(), "no Technological Advance purchase was offered at all");
        for (EventCardResolution.PurchaseTechnologyChoice choice : offered) {
            // 1 gas minus the card's own one-resource discount = nothing to pay.
            assertEquals(
                    new Payment(Map.of()),
                    choice.payment(),
                    "suggested the FULL price instead of the card's own discounted one (#21)");
        }
    }

    @Test
    void theSuggestedPaymentIsNeverTheUndiscountedOne() {
        GameState state = stateHoldingTechnologicalAdvance("Consume");

        for (EventCardResolution.PurchaseTechnologyChoice choice : offeredChoicesFor(state, "Consume")) {
            assertFalse(
                    choice.payment().equals(new Payment(Map.of(KERRIGAN_GAS, 1))),
                    "offered the full 1-gas price the reported console showed");
        }
    }

    /**
     * The standing offered⇒accepted property: whatever the generator suggests must survive {@code
     * decide}. This is what guarantees the cheaper suggestion isn't merely cheaper but legal.
     */
    @Test
    void everyOfferedCardFundedPurchaseIsAcceptedByDecide() {
        GameState state = stateHoldingTechnologicalAdvance("Consume");

        List<Command> offered = engine.legalCommands(state, KERRIGAN).stream()
                .filter(c -> c instanceof Command.PlayEventCard pec
                        && pec.resolutions().values().stream()
                                .anyMatch(r -> r instanceof EventCardResolution.PurchaseTechnologyChoice))
                .toList();

        assertFalse(offered.isEmpty(), "no card-funded purchase offered");
        for (Command c : offered) {
            ReduceResult result = engine.reduce(state, c);
            ReduceResult.Reduced reduced =
                    assertInstanceOf(ReduceResult.Reduced.class, result, "offered but refused: " + c);
            assertTrue(
                    reduced.events().stream().anyMatch(e -> e instanceof Event.TechnologyGrantedByEventCard),
                    "no purchase event for: " + c);
        }
    }
}
