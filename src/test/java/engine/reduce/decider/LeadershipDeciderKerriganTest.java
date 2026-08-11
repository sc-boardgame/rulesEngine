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
import engine.state.TechnologyDestination;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): "You may then research the 'Psionic Storm and
 * Cloaking' Technology cards for free" — {@code Frame.RegroupingFrame.pendingFreeHeroResearch},
 * {@code Command.ResearchFreeHeroTechnology}/{@code DeclineFreeHeroTechnology}, and {@code
 * Event.TechnologyGrantedByHeroGain} — proved against the real Kerrigan card. Mirrors {@code
 * LeadershipDeciderHeroTest}'s own house style for BW10.1's structurally identical post-reveal
 * placement decision, one level further (a gain-time choice that follows placement).
 */
class LeadershipDeciderKerriganTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN_PLAYER = new PlayerId("kerrigan");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final LeadershipCardId SARAH_KERRIGAN = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);
    private static final LeadershipCardId TORRASQUE = new LeadershipCardId(Faction.OVERMIND, Stage.II, 1);

    // Abaddon: areaCount 2, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    private static List<CardId> techCardsNamed(Faction faction, String techName) {
        return CATALOG.factionCardPool().get(faction).stream()
                .filter(id -> CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals(techName))
                .sorted(Comparator.comparingInt(CardId::index))
                .toList();
    }

    private static final List<CardId> PSIONIC_STORM_AND_CLOAKING_CARDS =
            techCardsNamed(Faction.KERRIGAN, "Psionic Storm and Cloaking");

    private static Player kerriganPlayer(LeadershipCardId chosenCard, PSet<CardId> technologyDeck) {
        Player base = PlaytestFixtures.minimalPlayer(KERRIGAN_PLAYER, Faction.KERRIGAN);
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), base.combatCardDrawPile(), base.hand(), base.discardPile(), technologyDeck,
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(),
                HashTreePSet.singleton(chosenCard), HashTreePSet.singleton(chosenCard), base.specialOrderPool());
    }

    // -- Command.PlaceHero's own trailing free-research offer --

    @Test
    void placingKerriganWithACopyStillInDeckOpensAFreeResearchPending() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN_PLAYER)
                .turnOrder(KERRIGAN_PLAYER, OTHER)
                .player(kerriganPlayer(SARAH_KERRIGAN, HashTreePSet.from(PSIONIC_STORM_AND_CLOAKING_CARDS)))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(KERRIGAN_PLAYER, 0), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(KERRIGAN_PLAYER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(KERRIGAN_PLAYER, SARAH_KERRIGAN, ABADDON, 0, java.util.Optional.empty()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().anyMatch(e -> e instanceof Event.HeroPlaced));
        assertTrue(decided.events().contains(new Event.FreeHeroResearchPending(KERRIGAN_PLAYER, SARAH_KERRIGAN)));

        GameState next = Applier.applyAll(state, decided.events());
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) next.flow().stack().get(0);
        assertTrue(frame.pendingFreeHeroResearch().contains(KERRIGAN_PLAYER));
    }

    @Test
    void placingKerriganWithNoCopyLeftInDeckOffersNoFreeResearch() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN_PLAYER)
                .turnOrder(KERRIGAN_PLAYER, OTHER)
                .player(kerriganPlayer(SARAH_KERRIGAN, HashTreePSet.empty()))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(KERRIGAN_PLAYER, 0), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(KERRIGAN_PLAYER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(KERRIGAN_PLAYER, SARAH_KERRIGAN, ABADDON, 0, java.util.Optional.empty()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().stream().anyMatch(e -> e instanceof Event.HeroPlaced));
        assertFalse(decided.events().stream().anyMatch(e -> e instanceof Event.FreeHeroResearchPending),
                "no copy remained in the deck, so the offer is vacuous — nothing opens (D2's own reasoning)");
    }

    // -- Command.ResearchFreeHeroTechnology / DeclineFreeHeroTechnology --

    private static GameState pendingFreeResearch(PSet<CardId> technologyDeck) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN_PLAYER)
                .turnOrder(KERRIGAN_PLAYER, OTHER)
                .player(kerriganPlayer(SARAH_KERRIGAN, technologyDeck))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty())
                        .withPendingFreeHeroResearch(HashTreePSet.singleton(KERRIGAN_PLAYER)))
                .build();
    }

    @Test
    void researchingGrantsBothCopiesForFreeAndReshufflesTheCombatDeck() {
        GameState state = pendingFreeResearch(HashTreePSet.from(PSIONIC_STORM_AND_CLOAKING_CARDS));

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ResearchFreeHeroTechnology(KERRIGAN_PLAYER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.TechnologyGrantedByHeroGain granted =
                (Event.TechnologyGrantedByHeroGain) decided.events().stream()
                        .filter(e -> e instanceof Event.TechnologyGrantedByHeroGain)
                        .findFirst().orElseThrow();
        assertEquals(KERRIGAN_PLAYER, granted.player());
        assertEquals(SARAH_KERRIGAN, granted.card());
        assertEquals("Psionic Storm and Cloaking", granted.techName());
        assertEquals(HashTreePSet.from(PSIONIC_STORM_AND_CLOAKING_CARDS), granted.cardsGained());
        assertEquals(TechnologyDestination.COMBAT_DECK, granted.destination(),
                "Psionic Storm and Cloaking is a Reinforcement design, so it joins the Combat deck");
        assertTrue(granted.technologyDeck().isEmpty(), "both copies left the Technology deck");
        assertTrue(granted.discardPile().isEmpty(), "every card was folded into the fresh draw pile");

        GameState next = Applier.applyAll(state, decided.events());
        Player player = next.players().get(KERRIGAN_PLAYER);
        assertTrue(player.technologyDeck().isEmpty());
        assertEquals(2, player.combatCardDrawPile().size());
    }

    @Test
    void decliningEmitsFreeHeroResearchDeclined() {
        GameState state = pendingFreeResearch(HashTreePSet.from(PSIONIC_STORM_AND_CLOAKING_CARDS));

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.DeclineFreeHeroTechnology(KERRIGAN_PLAYER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.FreeHeroResearchDeclined(KERRIGAN_PLAYER)));
    }

    @Test
    void researchingWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN_PLAYER)
                .turnOrder(KERRIGAN_PLAYER)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ResearchFreeHeroTechnology(KERRIGAN_PLAYER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoFreeHeroResearchPending(KERRIGAN_PLAYER, RuleId.HERO_BW_030), refused.rejection());
    }

    /** A hero whose own card grants no free research (Torrasque) can never legally reach this roster, but the guard is defensive. */
    @Test
    void researchingWhenTheHeroGrantsNoFreeResearchIsRefused() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN_PLAYER)
                .turnOrder(KERRIGAN_PLAYER)
                .player(kerriganPlayer(TORRASQUE, HashTreePSet.empty()))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty())
                        .withPendingFreeHeroResearch(HashTreePSet.singleton(KERRIGAN_PLAYER)))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ResearchFreeHeroTechnology(KERRIGAN_PLAYER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoFreeHeroResearchPending(KERRIGAN_PLAYER, RuleId.HERO_BW_030), refused.rejection());
    }

    @Test
    void researchingWhenNoCopyRemainsInTheDeckIsRefused() {
        GameState state = pendingFreeResearch(HashTreePSet.empty());

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ResearchFreeHeroTechnology(KERRIGAN_PLAYER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.TechnologyNotInDeck("Psionic Storm and Cloaking", RuleId.RCH_BG_050),
                refused.rejection());
    }
}
