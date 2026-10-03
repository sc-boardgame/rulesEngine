package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardEffect;
import engine.catalog.Faction;
import engine.catalog.Side;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.EventCardTurnQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GuardTokenId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * Fortified Position (BW11, {@code SET-BW-009}): "Immediately execute a Defend order, then place it
 * back in your pile of unused order tokens" — {@code RuleId.DEF_BW_020}…{@code 040} run from
 * Regrouping Step 8 ({@code RuleId.REGR_BG_140}) instead of the Planning Phase, through the same
 * {@code Frame.DefendFrame} and Move Units commands an ordinary Defend order uses.
 */
class FortifiedPositionTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final PlanetId TARSONIS = new PlanetId(CatalogFixtures.TARSONIS.name());
    private static final RouteId ROUTE = new RouteId(0);
    private static final TransportId KERRIGAN_TRANSPORT = new TransportId(KERRIGAN, 0);
    private static final UnitId ZERGLING_0 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId ZERGLING_1 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);
    private static final UnitId ZERGLING_2 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2);

    private static final EventCardId FORTIFIED_POSITION = eventCardNamed("Fortified Position");

    private static EventCardId eventCardNamed(String printedName) {
        return CATALOG.eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().printedName().equals(printedName))
                .map(Map.Entry::getKey)
                .min(java.util.Comparator.comparingInt(EventCardId::index))
                .orElseThrow();
    }

    private static GameStateBuilder stepEight() {
        return stepEightWithoutTheCard().eventCard(FORTIFIED_POSITION, new EventCardLocation.Revealed(KERRIGAN));
    }

    private static GameStateBuilder stepEightWithoutTheCard() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .unit(ZERGLING_0, PRIDEWATER, 0)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS));
    }

    private static Command.PlayEventCard play(PlanetId planet, int areaIndex) {
        return new Command.PlayEventCard(
                KERRIGAN, FORTIFIED_POSITION, new EventCardResolution.DefendOrderChoice(planet, areaIndex));
    }

    @Test
    void theCatalogCardCarriesTheDefendOrderEffect() {
        assertEquals(
                TreePVector.singleton(new EventCardEffect.ExecutesDefendOrder()),
                CATALOG.eventCards().get(FORTIFIED_POSITION).effects());
    }

    @Test
    void executingItOpensADefendOrderAboveStepEight() {
        GameState state = stepEight().build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, play(PRIDEWATER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, FORTIFIED_POSITION, new EventCardLocation.Discarded()),
                        new Event.DefendOrderBegan(KERRIGAN, PRIDEWATER, 0)),
                decided.events());
        GameState folded = Applier.applyAll(state, decided.events());
        assertEquals(new Frame.DefendFrame(KERRIGAN, PRIDEWATER, 0), folded.flow().stack().get(0));
        Frame.RegroupingFrame regrouping = assertInstanceOf(Frame.RegroupingFrame.class, folded.flow().stack().get(1));
        assertEquals(RegroupingStep.PLAY_EVENT_CARDS, regrouping.step());
    }

    @Test
    void anAreaThatIsNotFriendlyIsRefused() {
        GameState state = stepEight().build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, play(PRIDEWATER, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaNotFriendly(PRIDEWATER, 1, RuleId.DEF_BW_020), refused.rejection());
    }

    @Test
    void aMissingChoiceIsRefusedWhileAFriendlyAreaExists() {
        GameState state = stepEight().build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlayEventCard(KERRIGAN, FORTIFIED_POSITION));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalEventCardResolution(FORTIFIED_POSITION, RuleId.DEF_BW_020), refused.rejection());
    }

    @Test
    void itResolvesWithNoEffectWhenTheGuardTokenSupplyIsExhausted() {
        GameStateBuilder builder = stepEight();
        for (int i = 0; i < 12; i++) {
            builder.guardToken(new GuardTokenId(RAYNOR, i), TARSONIS, 0);
        }
        GameState state = builder.build();

        DecideOutcome refusedOutcome = Decider.decide(state, CATALOG, play(PRIDEWATER, 0));
        assertEquals(
                new Rejection.GuardTokenComponentLimitExceeded(12, RuleId.DEF_BW_040),
                assertInstanceOf(DecideOutcome.Refused.class, refusedOutcome).rejection());

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlayEventCard(KERRIGAN, FORTIFIED_POSITION));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                new Event.EventCardExecuted(KERRIGAN, FORTIFIED_POSITION, new EventCardLocation.Discarded()),
                decided.events().get(0));
        assertTrue(decided.events().stream().noneMatch(Event.DefendOrderBegan.class::isInstance));
        assertTrue(decided.events().contains(new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS)),
                "with no Defend order to open, the Step 8 turn closes in the same command");
    }

    @Test
    void movingInAndPassingPlacesTheGuardTokenAndClosesTheStepEightTurn() {
        GameState state = stepEight()
                .unit(ZERGLING_1, PRIDEWATER, 1)
                .route(ROUTE, new RouteEndpoint(PRIDEWATER, Side.WEST), new RouteEndpoint(TARSONIS, Side.NORTH))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_2, TARSONIS, 0)
                .build();

        state = fold(state, Decider.decide(state, CATALOG, play(PRIDEWATER, 0)));
        DecideOutcome move = Decider.decide(state, CATALOG, new Command.MoveUnitForDefend(KERRIGAN, ZERGLING_1));
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_1, PRIDEWATER, 0)),
                assertInstanceOf(DecideOutcome.Decided.class, move).events());
        state = fold(state, move);
        DecideOutcome transport = Decider.decide(
                state, CATALOG, new Command.TransportUnitForDefend(KERRIGAN, ZERGLING_2, ROUTE));
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_2, PRIDEWATER, 0)),
                assertInstanceOf(DecideOutcome.Decided.class, transport).events());
        state = fold(state, transport);

        DecideOutcome pass = Decider.decide(state, CATALOG, new Command.PassDefendMoveUnits(KERRIGAN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, pass);
        GuardTokenId token = new GuardTokenId(KERRIGAN, 0);
        assertEquals(new Event.GuardTokenPlaced(KERRIGAN, token, PRIDEWATER, 0), decided.events().get(0));
        assertEquals(new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS), decided.events().get(1));
        GameState folded = Applier.applyAll(state, decided.events());
        assertEquals(PRIDEWATER, folded.guardTokens().get(token).planet());
        assertEquals(0, folded.guardTokens().get(token).areaIndex());
    }

    @Test
    void passingHandsStepEightToTheNextPlayerWhoStillHoldsACard() {
        EventCardId raynorsCard = eventCardNamed("Advanced Reconnaissance");
        GameState state = stepEight()
                .eventCard(raynorsCard, new EventCardLocation.Revealed(RAYNOR))
                .build();
        state = fold(state, Decider.decide(state, CATALOG, play(PRIDEWATER, 0)));

        // Raynor can't act on his own Step 8 turn while Kerrigan's Defend order is still open.
        DecideOutcome early = Decider.decide(state, CATALOG, new Command.PlayEventCard(RAYNOR, raynorsCard));
        assertEquals(new Rejection.WrongPhase(RuleId.RND_BG_050),
                assertInstanceOf(DecideOutcome.Refused.class, early).rejection());
        DecideOutcome raynorPass = Decider.decide(state, CATALOG, new Command.PassDefendMoveUnits(RAYNOR));
        assertEquals(new Rejection.NoDefendOrderInProgress(RuleId.DEF_BW_030),
                assertInstanceOf(DecideOutcome.Refused.class, raynorPass).rejection());

        DecideOutcome pass = Decider.decide(state, CATALOG, new Command.PassDefendMoveUnits(KERRIGAN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, pass);
        assertEquals(
                List.of(new Event.GuardTokenPlaced(KERRIGAN, new GuardTokenId(KERRIGAN, 0), PRIDEWATER, 0)),
                decided.events());
        GameState folded = Applier.applyAll(state, decided.events());
        assertEquals(Optional.of(RAYNOR), EventCardTurnQuery.currentPlayer(folded));
        assertEquals(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS), folded.flow().stack().get(0));
    }

    /**
     * Versatile Strategy lets a holder execute two cards in one command. Fortified Position must
     * be the last of them: its Defend order stays open after the command, and a card named after it
     * would be force-discarded when the Step 8 turn closes.
     */
    @Test
    void withTwoCardsItMustBeNamedLast() {
        EventCardId versatile = eventCardNamed("Versatile Strategy");
        EventCardId other = eventCardNamed("Advanced Reconnaissance");
        GameState state = stepEight()
                .eventCard(versatile, new EventCardLocation.InPlayArea(KERRIGAN))
                .eventCard(other, new EventCardLocation.Revealed(KERRIGAN))
                .build();
        Map<EventCardId, EventCardResolution> resolutions =
                Map.of(FORTIFIED_POSITION, new EventCardResolution.DefendOrderChoice(PRIDEWATER, 0));

        DecideOutcome first = Decider.decide(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, TreePVector.from(List.of(FORTIFIED_POSITION, other)), resolutions));
        assertEquals(new Rejection.IllegalEventCardSelection(RuleId.REGR_BG_140),
                assertInstanceOf(DecideOutcome.Refused.class, first).rejection());

        DecideOutcome last = Decider.decide(state, CATALOG,
                new Command.PlayEventCard(KERRIGAN, TreePVector.from(List.of(other, FORTIFIED_POSITION)), resolutions));
        GameState folded = Applier.applyAll(state, assertInstanceOf(DecideOutcome.Decided.class, last).events());
        assertInstanceOf(Frame.DefendFrame.class, folded.flow().stack().get(0));
        assertInstanceOf(EventCardLocation.InPlayArea.class, folded.eventCards().get(other).location());
    }

    /**
     * Accelerated Progress must execute the card it draws; a drawn Fortified Position opens its
     * Defend order through {@code Command.ResolveDrawnEventCard} the same way.
     */
    @Test
    void acceleratedProgressCanDrawAndExecuteIt() {
        EventCardId accelerated = eventCardNamed("Accelerated Progress");
        GameState state = stepEightWithoutTheCard()
                .eventCard(accelerated, new EventCardLocation.Revealed(KERRIGAN))
                .eventDeck(FORTIFIED_POSITION)
                .build();
        state = fold(state, Decider.decide(state, CATALOG, new Command.PlayEventCard(KERRIGAN, accelerated)));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ResolveDrawnEventCard(
                KERRIGAN, FORTIFIED_POSITION,
                Map.of(FORTIFIED_POSITION, new EventCardResolution.DefendOrderChoice(PRIDEWATER, 0))));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardExecuted(KERRIGAN, FORTIFIED_POSITION, new EventCardLocation.Discarded()),
                        new Event.DefendOrderBegan(KERRIGAN, PRIDEWATER, 0)),
                decided.events());
        GameState folded = Applier.applyAll(state, decided.events());
        assertEquals(new Frame.DefendFrame(KERRIGAN, PRIDEWATER, 0), folded.flow().stack().get(0));
    }

    private static GameState fold(GameState state, DecideOutcome outcome) {
        return Applier.applyAll(state, assertInstanceOf(DecideOutcome.Decided.class, outcome).events());
    }
}
