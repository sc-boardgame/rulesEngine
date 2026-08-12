package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code HERO-BW-030} (BW10.8, The Norad II): "Then search your deck for any one Combat card and
 * place it in your hand. Then reshuffle your deck." — {@code Frame.RegroupingFrame
 * .pendingCombatDeckSearch} and {@code Command.SearchCombatDeck}/{@code Event
 * .CombatCardSearchedByHero} — proved against the real Norad II card. Mirrors {@code
 * LeadershipDeciderKerriganTest}'s own house style for BW10.6's structurally identical gain-time
 * follow-up choice.
 */
class LeadershipDeciderNoradIITest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId NORAD_PLAYER = new PlayerId("mengsk");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final LeadershipCardId THE_NORAD_II = new LeadershipCardId(Faction.MENGSK, Stage.II, 0);
    private static final LeadershipCardId TORRASQUE = new LeadershipCardId(Faction.OVERMIND, Stage.II, 1);

    // Abaddon: areaCount 2, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    private static List<CardId> combatCardsFor(Faction faction) {
        return CATALOG.factionCardPool().get(faction).stream()
                .filter(id -> CATALOG.cards().get(id) instanceof CardDef.CombatCard)
                .sorted(Comparator.comparingInt(CardId::index))
                .toList();
    }

    private static final List<CardId> MENGSK_COMBAT_CARDS = combatCardsFor(Faction.MENGSK);

    private static Player noradPlayer(LeadershipCardId chosenCard, PVector<CardId> combatCardDrawPile) {
        Player base = PlaytestFixtures.minimalPlayer(NORAD_PLAYER, Faction.MENGSK);
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), combatCardDrawPile, base.hand(), base.discardPile(), base.technologyDeck(),
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(),
                HashTreePSet.singleton(chosenCard), HashTreePSet.singleton(chosenCard), base.specialOrderPool());
    }

    // -- Command.PlaceHero's own trailing search offer --

    @Test
    void placingNoradIIWithCardsInTheDrawPileOpensACombatDeckSearchPending() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(NORAD_PLAYER)
                .turnOrder(NORAD_PLAYER, OTHER)
                .player(noradPlayer(THE_NORAD_II, TreePVector.from(MENGSK_COMBAT_CARDS)))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(NORAD_PLAYER, 0), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(NORAD_PLAYER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(NORAD_PLAYER, THE_NORAD_II, ABADDON, 0, Optional.empty()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().anyMatch(e -> e instanceof Event.HeroPlaced));
        assertTrue(decided.events().contains(new Event.CombatDeckSearchPending(NORAD_PLAYER, THE_NORAD_II)));

        GameState next = Applier.applyAll(state, decided.events());
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) next.flow().stack().get(0);
        assertTrue(frame.pendingCombatDeckSearch().contains(NORAD_PLAYER));
    }

    @Test
    void placingNoradIIWithAnEmptyDrawPileOffersNoSearch() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(NORAD_PLAYER)
                .turnOrder(NORAD_PLAYER, OTHER)
                .player(noradPlayer(THE_NORAD_II, TreePVector.empty()))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(NORAD_PLAYER, 0), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(NORAD_PLAYER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(NORAD_PLAYER, THE_NORAD_II, ABADDON, 0, Optional.empty()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().anyMatch(e -> e instanceof Event.HeroPlaced));
        assertFalse(decided.events().stream().anyMatch(e -> e instanceof Event.CombatDeckSearchPending),
                "the draw pile was empty, so the search would be vacuous — nothing opens (D2's own reasoning)");
    }

    // -- Command.SearchCombatDeck --

    private static GameState pendingCombatDeckSearch(PVector<CardId> combatCardDrawPile) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(NORAD_PLAYER)
                .turnOrder(NORAD_PLAYER, OTHER)
                .player(noradPlayer(THE_NORAD_II, combatCardDrawPile))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty())
                        .withPendingCombatDeckSearch(HashTreePSet.singleton(NORAD_PLAYER)))
                .build();
    }

    @Test
    void searchingMovesTheNamedCardToHandAndReshufflesTheRemainder() {
        GameState state = pendingCombatDeckSearch(TreePVector.from(MENGSK_COMBAT_CARDS));
        CardId chosen = MENGSK_COMBAT_CARDS.get(2);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.SearchCombatDeck(NORAD_PLAYER, chosen));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardSearchedByHero searched = (Event.CombatCardSearchedByHero) decided.events().stream()
                .filter(e -> e instanceof Event.CombatCardSearchedByHero)
                .findFirst().orElseThrow();
        assertEquals(NORAD_PLAYER, searched.player());
        assertEquals(THE_NORAD_II, searched.card());
        assertEquals(chosen, searched.found());
        assertEquals(HashTreePSet.singleton(chosen), searched.hand());
        assertEquals(MENGSK_COMBAT_CARDS.size() - 1, searched.combatCardDrawPile().size());
        assertFalse(searched.combatCardDrawPile().contains(chosen));

        // The roster empties the instant this command resolves, so decide's own cascade seam
        // (RegroupingDecider.resolveStepConclusions) continues straight through Step 10 in this
        // same call — matching LeadershipDeciderHeroTest's own note on why the frame itself isn't
        // asserted here, only the player-record fold.
        GameState next = Applier.applyAll(state, decided.events());
        Player player = next.players().get(NORAD_PLAYER);
        assertTrue(player.hand().contains(chosen));
        assertEquals(MENGSK_COMBAT_CARDS.size() - 1, player.combatCardDrawPile().size());
    }

    @Test
    void searchingWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(NORAD_PLAYER)
                .turnOrder(NORAD_PLAYER)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.SearchCombatDeck(NORAD_PLAYER, MENGSK_COMBAT_CARDS.get(0)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoCombatDeckSearchPending(NORAD_PLAYER, RuleId.HERO_BW_030), refused.rejection());
    }

    @Test
    void searchingACardNotInTheDrawPileIsRefused() {
        GameState state = pendingCombatDeckSearch(TreePVector.from(MENGSK_COMBAT_CARDS.subList(0, 2)));
        CardId notInPile = MENGSK_COMBAT_CARDS.get(2);

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.SearchCombatDeck(NORAD_PLAYER, notInPile));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.CardNotInCombatDeckDrawPile(notInPile, RuleId.HERO_BW_030), refused.rejection());
    }

    /**
     * Unlike {@code decideResearchFreeHeroTechnology}, {@code decideSearchCombatDeck} never
     * consults {@code LeadershipChoiceQuery.heroGrantEffect} at all — the open roster alone governs
     * legality (the same shape {@code decideDeclineHeroRespawn} already uses). Proved here against
     * a player whose only Stage II card (Torrasque) grants no search clause, confirming the roster
     * is authoritative — not a reachable game state, since Torrasque's own reveal never opens this
     * roster.
     */
    @Test
    void searchingReadsOnlyTheRosterNotTheGrantingCardsOwnClause() {
        Player base = PlaytestFixtures.minimalPlayer(NORAD_PLAYER, Faction.OVERMIND);
        Player torrasqueHolder = new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), TreePVector.from(combatCardsFor(Faction.OVERMIND)), base.hand(),
                base.discardPile(), base.technologyDeck(), base.playAreaTechnologies(), base.eliminated(),
                base.resourceTokens(), HashTreePSet.singleton(TORRASQUE), HashTreePSet.singleton(TORRASQUE),
                base.specialOrderPool());
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(NORAD_PLAYER)
                .turnOrder(NORAD_PLAYER)
                .player(torrasqueHolder)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty())
                        .withPendingCombatDeckSearch(HashTreePSet.singleton(NORAD_PLAYER)))
                .build();
        CardId chosen = combatCardsFor(Faction.OVERMIND).get(0);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.SearchCombatDeck(NORAD_PLAYER, chosen));

        assertInstanceOf(DecideOutcome.Decided.class, outcome);
    }
}
