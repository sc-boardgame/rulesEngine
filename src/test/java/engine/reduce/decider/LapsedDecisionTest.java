package engine.reduce.decider;

import static engine.UnitLossFixtures.givenUp;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.event.Event;
import engine.query.EventCardTurnQuery;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildStep;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * {@link LapsedDecisionDecider}: the game never waits for an eliminated player ({@code
 * RuleId.WIN_BG_100}), nor for a Leadership card decision nobody can make any more ({@code
 * RuleId.LEAD_BW_050}).
 */
class LapsedDecisionTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final Engine ENGINE = new EngineImpl(CATALOG);

    private static final PlayerId TASSADAR = new PlayerId("tassadar");
    private static final PlayerId MENGSK = new PlayerId("mengsk");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId OVERMIND = new PlayerId("overmind");

    private static final LeadershipCardId ULTIMATE_SACRIFICE = new LeadershipCardId(Faction.TASSADAR, Stage.III, 1);
    private static final LeadershipCardId SCORCHED_EARTH = new LeadershipCardId(Faction.MENGSK, Stage.III, 0);
    private static final LeadershipCardId PSI_DISRUPTOR = new LeadershipCardId(Faction.RAYNOR, Stage.III, 0);
    private static final LeadershipCardId TO_THE_BITTER_END = new LeadershipCardId(Faction.RAYNOR, Stage.III, 1);
    private static final LeadershipCardId STORAGE_FACILITIES = new LeadershipCardId(Faction.RAYNOR, Stage.I, 1);
    private static final LeadershipCardId CEREBRATE_DOGGATH = new LeadershipCardId(Faction.OVERMIND, Stage.II, 0);
    private static final LeadershipCardId TORRASQUE = new LeadershipCardId(Faction.OVERMIND, Stage.II, 1);

    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");

    private static final UnitId ZEALOT = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_ZEALOT, 0);
    private static final UnitId MENGSK_MARINE = new UnitId(MENGSK, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId RAYNOR_MARINE = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);

    // -- Eliminated during Step 5 --

    /** {@code RuleId.WIN_BG_100}: the hang of the nightly soak, Mengsk wiped out with Scorched Earth Policy still open. */
    @Test
    void aFreePlacementOfAnEliminatedPlayerNoLongerHoldsTheGame() {
        GameState state = mengskAboutToFall(frame -> frame.withPendingFreeUnitPlacement(
                Optional.of(new Frame.PendingFreeUnitPlacement(MENGSK, SCORCHED_EARTH, 2))));

        List<Event> events = decided(state, new Command.UseUltimateSacrifice(TASSADAR, ZEALOT, 1));

        assertTrue(events.contains(new Event.PlayerEliminated(MENGSK)), events::toString);
        assertTrue(events.contains(new Event.RegroupingDecisionsDropped(MENGSK)), events::toString);
        GameState after = Applier.applyAll(state, events);
        Frame.PlanningFrame planning = assertInstanceOf(Frame.PlanningFrame.class, after.flow().stack().get(0));
        assertTrue(ENGINE.legalCommands(after, MENGSK).isEmpty());
        assertFalse(planning.pending().contains(MENGSK));
        assertFalse(ENGINE.legalCommands(after, planning.pending().get(0)).isEmpty());
    }

    /** {@code RuleId.LEAD_BW_020}: the others had only waited for his Leadership card, so theirs are revealed. */
    @Test
    void theOthersRevealTheirLeadershipCardsWithoutAnEliminatedPlayer() {
        GameState state = mengskAboutToFall(frame -> frame.withPendingLeadershipChoice(
                Optional.of(new PendingLeadershipChoice(Stage.III, HashTreePMap.singleton(RAYNOR, TO_THE_BITTER_END),
                        HashTreePSet.singleton(MENGSK), HashTreePSet.empty(), HashTreePMap.empty()))));

        List<Event> events = decided(state, new Command.UseUltimateSacrifice(TASSADAR, ZEALOT, 1));

        assertTrue(events.contains(new Event.LeadershipCardsRevealed(
                Stage.III, HashTreePMap.singleton(RAYNOR, TO_THE_BITTER_END), HashTreePSet.empty())), events::toString);
        assertInstanceOf(Frame.PlanningFrame.class, Applier.applyAll(state, events).flow().stack().get(0));
    }

    /** {@code RuleId.LEAD_BW_020}: with nobody else in it, the choice he alone still owed closes. */
    @Test
    void aLeadershipChoiceOnlyAnEliminatedPlayerOwedCloses() {
        GameState state = mengskAboutToFall(frame -> frame.withPendingLeadershipChoice(
                Optional.of(new PendingLeadershipChoice(Stage.III, HashTreePSet.singleton(MENGSK)))));

        List<Event> events = decided(state, new Command.UseUltimateSacrifice(TASSADAR, ZEALOT, 1));

        assertInstanceOf(Frame.PlanningFrame.class, Applier.applyAll(state, events).flow().stack().get(0));
    }

    /** Apply-fold: {@code RegroupingDecisionsDropped} empties every roster of the player's and leaves the others'. */
    @Test
    void droppingTakesThePlayerOffEveryRoster() {
        PSet<PlayerId> both = HashTreePSet.<PlayerId>empty().plus(MENGSK).plus(RAYNOR);
        PSet<PlayerId> raynor = HashTreePSet.singleton(RAYNOR);
        Frame.RegroupingFrame open = rosters(both)
                .withPendingInstallationDecision(Optional.of(
                        new Frame.PendingInstallationDecision(MENGSK, CatalogFixtures.OVERMIND_TOKEN)))
                .withPendingFreeUnitPlacement(Optional.of(new Frame.PendingFreeUnitPlacement(MENGSK, SCORCHED_EARTH, 1)))
                .withPendingPsiDisruptor(Optional.of(
                        new Frame.PendingPsiDisruptor.ChoosingPlanet(MENGSK, PSI_DISRUPTOR)))
                .withOwedResourceTokens(HashTreePMap.singleton(MENGSK, 2).plus(RAYNOR, 1));
        GameState state = players().stack(open).build();

        GameState next = Applier.apply(state, new Event.RegroupingDecisionsDropped(MENGSK));

        assertEquals(rosters(raynor).withOwedResourceTokens(HashTreePMap.singleton(RAYNOR, 1)),
                next.flow().stack().get(0));
    }

    private static Frame.RegroupingFrame rosters(PSet<PlayerId> players) {
        return new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS, players)
                .withPendingStrategyChoices(players)
                .withPendingLeadershipChoice(Optional.of(new PendingLeadershipChoice(Stage.III, players)))
                .withPendingResourceTokenChoices(players)
                .withPendingUndepleteChoices(players)
                .withPendingWarpGateRelocationChoices(players)
                .withPendingHeroPlacements(players)
                .withPendingFreeHeroResearch(players)
                .withPendingHeroRespawn(players)
                .withPendingCombatDeckSearch(players)
                .withPendingLeadershipCardResolutions(players);
    }

    // -- Later steps --

    /** {@code RuleId.WIN_BG_100}: "may not play Event cards" — what he had already read is discarded. */
    @Test
    void theEventCardsOfAnEliminatedPlayerAreDiscarded() {
        EventCardId card = CATALOG.eventCards().keySet().iterator().next();
        GameState state = eliminated(players()
                .eventCard(card, new EventCardLocation.Revealed(MENGSK))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build(), MENGSK);
        assertEquals(Optional.of(MENGSK), EventCardTurnQuery.currentPlayer(state));

        List<Event> events = LapsedDecisionDecider.closeRegroupingDecisions(
                state, CATALOG, (Frame.RegroupingFrame) state.flow().stack().get(0));

        assertEquals(List.of(new Event.EventCardsDiscardedUnexecuted(MENGSK, HashTreePSet.singleton(card))), events);
        assertTrue(EventCardTurnQuery.currentPlayer(Applier.applyAll(state, events)).isEmpty());
    }

    /** {@code RuleId.WIN_BG_100}: Storage Facilities asked an eliminated Raynor in every round that followed. */
    @Test
    void anEliminatedPlayerIsNotAskedForStorageFacilitiesTokens() {
        Player raynor = withCard(PlaytestFixtures.withFullWorkerPool(
                PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), CATALOG), STORAGE_FACILITIES);
        GameState state = players().player(raynor).build();

        assertEquals(List.of(RAYNOR), LeadershipChoiceQuery.pendingResourceTokenChoiceRoster(state, CATALOG));
        assertTrue(LeadershipChoiceQuery.pendingResourceTokenChoiceRoster(eliminated(state, RAYNOR), CATALOG).isEmpty());
    }

    /** {@code RuleId.WIN_BG_100}: Torrasque's return doesn't bring an eliminated player back. */
    @Test
    void anEliminatedPlayerIsNotAskedForTorrasquesReturn() {
        GameState state = new GameStateBuilder().broodWar(true).firstPlayer(OVERMIND).turnOrder(OVERMIND)
                .player(withCard(PlaytestFixtures.minimalPlayer(OVERMIND, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND, 0), ABADDON, 0)
                .build();

        assertEquals(List.of(OVERMIND), LeadershipChoiceQuery.pendingHeroRespawnRoster(state, CATALOG));
        assertTrue(LeadershipChoiceQuery.pendingHeroRespawnRoster(eliminated(state, OVERMIND), CATALOG).isEmpty());
    }

    // -- Open orders and hero abilities --

    /** {@code RuleId.WIN_BG_100}: whoever destroys his last unit during his own order is not asked to finish it. */
    @Test
    void theOpenOrderOfAnEliminatedPlayerEnds() {
        OrderId build = new OrderId(MENGSK, OrderType.BUILD, false, 0);
        OrderId mobilize = new OrderId(MENGSK, OrderType.MOBILIZE, false, 0);
        OrderId research = new OrderId(MENGSK, OrderType.RESEARCH, false, 0);
        assertOrderEnds(build, new Frame.BuildFrame(
                BuildStep.UNITS, build, ABADDON, 0, false, false, false, false, HashTreePSet.empty()));
        assertOrderEnds(mobilize, new Frame.MobilizeFrame(mobilize, ABADDON));
        assertOrderEnds(research, new Frame.ResearchFrame(research, ABADDON));
    }

    /** {@code RuleId.WIN_BG_100}: a battle whose defender is out by now passes for him and reaches its end. */
    @Test
    void anOpenBattleDoesNotWaitForAnEliminatedPlayer() {
        OrderId mobilize = new OrderId(MENGSK, OrderType.MOBILIZE, false, 0);
        for (BattleSide awaited : BattleSide.values()) {
            Frame.BattleFrame battle = new Frame.BattleFrame(
                    BattleStep.START_OF_BATTLE_ABILITIES, mobilize, ABADDON, 0, MENGSK, TASSADAR)
                    .withAwaiting(Optional.of(awaited));
            GameState state = eliminated(players()
                    .unit(MENGSK_MARINE, ABADDON, 0)
                    .base(new BaseId(MENGSK, 0), ABADDON, 1)
                    .stack(battle, new Frame.MobilizeFrame(mobilize, ABADDON),
                            new Frame.ExecutionFrame(MENGSK, Optional.of(mobilize)))
                    .build(), TASSADAR);

            List<Event> events = LapsedDecisionDecider.closeEliminatedPlayersFrame(state, CATALOG);

            assertEquals(awaited == BattleSide.DEFENDER, !events.isEmpty(), awaited::toString);
        }
    }

    private static void assertOrderEnds(OrderId order, Frame open) {
        OrderId next = new OrderId(TASSADAR, OrderType.BUILD, false, 0);
        GameState state = players()
                .unit(MENGSK_MARINE, ABADDON, 1)
                .base(new BaseId(TASSADAR, 0), ABADDON, 0)
                .base(new BaseId(RAYNOR, 0), ANTIGA_PRIME, 0)
                .order(order, ABADDON)
                .order(next, ANTIGA_PRIME)
                .stack(open, new Frame.ExecutionFrame(MENGSK, Optional.of(order)))
                .build();

        List<Event> events = decided(state, new Command.DestroyUnit(MENGSK, MENGSK_MARINE));

        assertEquals(List.of(
                new Event.UnitDestroyed(MENGSK, MENGSK_MARINE, givenUp(false)),
                new Event.PlayerEliminated(MENGSK),
                new Event.OrderReturned(order, ABADDON),
                new Event.ExecutionTurnAdvanced(TASSADAR)), events);
    }

    /** {@code RuleId.WIN_BG_100}: "may not otherwise affect the game", so a dying Gantrithor takes nobody along. */
    @Test
    void theHeroRetaliationOfAnEliminatedPlayerIsSkipped() {
        GameState state = eliminated(players()
                .stack(new Frame.HeroRetaliationFrame(MENGSK, MENGSK_MARINE, ABADDON),
                        new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS))
                .build(), MENGSK);

        assertEquals(List.of(new Event.HeroRetaliationDeclined(MENGSK)),
                LapsedDecisionDecider.closeEliminatedPlayersFrame(state, CATALOG));
    }

    // -- Still in the game, but no way left to decide --

    /** {@code RuleId.LEAD_BW_050}: Tassadar loses his last unit to a Psi-Disruptor before he can sacrifice it. */
    @Test
    void ultimateSacrificeLapsesOnceItsOwnerHasNoUnitLeft() {
        GameState state = players()
                .player(withCard(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR), ULTIMATE_SACRIFICE))
                .base(new BaseId(TASSADAR, 0), ANTIGA_PRIME, 0)
                .base(new BaseId(MENGSK, 0), ANTIGA_PRIME, 1)
                .unit(ZEALOT, ABADDON, 0)
                .unit(RAYNOR_MARINE, ABADDON, 1)
                .stack(resolving(TASSADAR).withPendingPsiDisruptor(Optional.of(
                        new Frame.PendingPsiDisruptor.ChoosingPlanet(RAYNOR, PSI_DISRUPTOR))))
                .build();

        List<Event> events = decided(state, new Command.ChoosePsiDisruptorPlanet(RAYNOR, ABADDON));

        assertTrue(events.contains(new Event.LeadershipCardDecisionLapsed(TASSADAR, ULTIMATE_SACRIFICE)), events::toString);
        assertInstanceOf(Frame.PlanningFrame.class, Applier.applyAll(state, events).flow().stack().get(0));
    }

    /** {@code RuleId.LEAD_BW_050}: and the other way round, the Psi-Disruptor without a unit of its owner's. */
    @Test
    void psiDisruptorLapsesOnceItsOwnerHasNoUnitLeft() {
        GameState state = players()
                .player(withCard(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR), ULTIMATE_SACRIFICE))
                .base(new BaseId(TASSADAR, 0), ANTIGA_PRIME, 0)
                .base(new BaseId(MENGSK, 0), ANTIGA_PRIME, 1)
                .base(new BaseId(RAYNOR, 0), ANTIGA_PRIME, 2)
                .unit(ZEALOT, ABADDON, 0)
                .unit(RAYNOR_MARINE, ABADDON, 1)
                .stack(resolving(TASSADAR).withPendingPsiDisruptor(Optional.of(
                        new Frame.PendingPsiDisruptor.ChoosingPlanet(RAYNOR, PSI_DISRUPTOR))))
                .build();

        List<Event> events = decided(state, new Command.UseUltimateSacrifice(TASSADAR, ZEALOT, 1));

        assertTrue(events.contains(new Event.PsiDisruptorResolved(RAYNOR)), events::toString);
        assertInstanceOf(Frame.PlanningFrame.class, Applier.applyAll(state, events).flow().stack().get(0));
    }

    /** {@code RuleId.LEAD_BW_050}: Cerebrate Doggath's token with no friendly area left that may hold it. */
    @Test
    void cerebrateDoggathLapsesWithoutAnAreaForItsToken() {
        Frame.RegroupingFrame open = new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS)
                .withPendingInstallationDecision(Optional.of(
                        new Frame.PendingInstallationDecision(OVERMIND, CatalogFixtures.CEREBRATE_TOKEN)));
        GameState state = new GameStateBuilder().broodWar(true).firstPlayer(OVERMIND).turnOrder(OVERMIND)
                .player(withCard(PlaytestFixtures.minimalPlayer(OVERMIND, Faction.OVERMIND), CEREBRATE_DOGGATH))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND, 0), ABADDON, 0)
                .stack(open)
                .build();

        List<Event> events = LapsedDecisionDecider.closeRegroupingDecisions(state, CATALOG, open);

        assertEquals(List.of(new Event.LeadershipCardDecisionLapsed(OVERMIND, CEREBRATE_DOGGATH)), events);
        assertEquals(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS),
                Applier.applyAll(state, events).flow().stack().get(0));
    }

    // -- fixtures --

    private static GameStateBuilder players() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, MENGSK, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR))
                .player(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3);
    }

    /** Tassadar still has Ultimate Sacrifice to resolve, and Mengsk's last unit stands on Abaddon's area 1. */
    private static GameState mengskAboutToFall(UnaryOperator<Frame.RegroupingFrame> open) {
        return players()
                .player(withCard(PlaytestFixtures.minimalPlayer(TASSADAR, Faction.TASSADAR), ULTIMATE_SACRIFICE))
                .base(new BaseId(TASSADAR, 0), ANTIGA_PRIME, 0)
                .base(new BaseId(RAYNOR, 0), ANTIGA_PRIME, 1)
                .unit(ZEALOT, ABADDON, 0)
                .unit(MENGSK_MARINE, ABADDON, 1)
                .stack(open.apply(resolving(TASSADAR)))
                .build();
    }

    private static Frame.RegroupingFrame resolving(PlayerId player) {
        return new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS)
                .withPendingLeadershipCardResolutions(HashTreePSet.singleton(player));
    }

    private static GameState eliminated(GameState state, PlayerId player) {
        return Applier.apply(state, new Event.PlayerEliminated(player));
    }

    private static List<Event> decided(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command)).events();
    }

    private static Player withCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.empty(), HashTreePMap.empty());
    }
}
