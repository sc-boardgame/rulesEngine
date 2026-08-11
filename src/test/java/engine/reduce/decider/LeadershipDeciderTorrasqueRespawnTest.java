package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;

/**
 * {@code HERO-BW-030} (BW10.7, Torrasque, docs/plans/bw10-heroes-stage-two-leadership-plan.md
 * Decision D6, Finding F5): "At the end of each Regrouping Phase, if Torrasque is not in play,
 * you may place him in an area containing 1 of your bases or Overmind tokens" —
 * {@code LeadershipCardEffect.GrantsHero#respawnsAtEndOfRegrouping},
 * {@code Frame.RegroupingFrame.pendingHeroRespawn}, and {@code Command.RespawnHero}/{@code
 * DeclineHeroRespawn} — proved against the real Torrasque card. Mirrors {@code
 * LeadershipDeciderHeroTest}'s own house style for BW10.1's structurally identical gain
 * procedure, and {@code LeadershipDeciderInstallationTest}'s Warp Gate tests for the
 * end-of-Regrouping roster shape this rides.
 */
class LeadershipDeciderTorrasqueRespawnTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId OVERMIND_PLAYER = new PlayerId("overmind");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final LeadershipCardId THE_OVERMIND = new LeadershipCardId(Faction.OVERMIND, Stage.I, 0);
    private static final LeadershipCardId TORRASQUE = new LeadershipCardId(Faction.OVERMIND, Stage.II, 1);
    private static final LeadershipCardId CEREBRATE_DOGGATH = new LeadershipCardId(Faction.OVERMIND, Stage.II, 0);

    // Abaddon: areaCount 2, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    // -- LeadershipChoiceQuery.isBaseOrOvermindInstallationArea / hasLegalHeroRespawnArea --

    @Test
    void isBaseOrOvermindInstallationAreaAcceptsABaseOrTheOvermindsInstallationButNothingElse() {
        GameState withBase = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCards(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .build();
        GameState withInstallation = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCards(
                        PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), THE_OVERMIND, TORRASQUE))
                .planet(ABADDON, 2)
                .installation(new InstallationId(OVERMIND_PLAYER, CatalogFixtures.OVERMIND_TOKEN, 0), ABADDON, 1)
                .build();
        GameState withNeither = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCards(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .build();

        assertTrue(LeadershipChoiceQuery.isBaseOrOvermindInstallationArea(withBase, CATALOG, OVERMIND_PLAYER, ABADDON, 0));
        assertTrue(LeadershipChoiceQuery.isBaseOrOvermindInstallationArea(
                withInstallation, CATALOG, OVERMIND_PLAYER, ABADDON, 1));
        assertFalse(LeadershipChoiceQuery.isBaseOrOvermindInstallationArea(
                withInstallation, CATALOG, OVERMIND_PLAYER, ABADDON, 0),
                "the installation sits in area 1, not area 0 — the narrower area set names its own area exactly");
        assertFalse(
                LeadershipChoiceQuery.isBaseOrOvermindInstallationArea(withNeither, CATALOG, OVERMIND_PLAYER, ABADDON, 0));
    }

    // -- LeadershipChoiceQuery.pendingHeroRespawnRoster --

    @Test
    void pendingHeroRespawnRosterIncludesTheOwnerOnlyWhenTorrasqueIsAbsentAndALegalAreaExists() {
        GameState eligible = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCards(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .build();
        GameState torrasqueAlreadyInPlay = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCards(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .heroUnit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0), ABADDON, 0, TORRASQUE)
                .build();
        GameState noLegalArea = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCards(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .build();
        GameState cardGrantsNoRespawn = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCards(
                        PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), CEREBRATE_DOGGATH))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .build();

        assertEquals(List.of(OVERMIND_PLAYER), LeadershipChoiceQuery.pendingHeroRespawnRoster(eligible, CATALOG));
        assertTrue(LeadershipChoiceQuery.pendingHeroRespawnRoster(torrasqueAlreadyInPlay, CATALOG).isEmpty());
        assertTrue(LeadershipChoiceQuery.pendingHeroRespawnRoster(noLegalArea, CATALOG).isEmpty());
        assertTrue(LeadershipChoiceQuery.pendingHeroRespawnRoster(cardGrantsNoRespawn, CATALOG).isEmpty());
    }

    // -- Command.RespawnHero --

    private static GameState pendingHeroRespawn() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .player(withChosenCards(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty())
                        .withPendingHeroRespawn(HashTreePSet.singleton(OVERMIND_PLAYER)))
                .build();
    }

    @Test
    void respawningInABaseAreaWithAnUnbuiltFigureIsAccepted() {
        GameState state = pendingHeroRespawn();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.RespawnHero(OVERMIND_PLAYER, ABADDON, 0, Optional.empty()));

        // The roster empties the instant this command resolves, so decide's own cascade seam
        // (RegroupingDecider.resolveStepConclusions) continues straight through Step 10 in this
        // same call — matching LeadershipDeciderHeroTest's own "contains", not exact-list,
        // assertion style for that reason.
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        UnitId heroId = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0);
        assertTrue(decided.events().contains(new Event.HeroRespawned(
                OVERMIND_PLAYER, heroId, TORRASQUE, ABADDON, 0, Optional.empty())));

        GameState next = Applier.applyAll(state, decided.events());
        Unit hero = next.units().get(heroId);
        assertEquals(Optional.of(TORRASQUE), hero.heroFrom());
        assertEquals(ABADDON, hero.inArea().get().planet());
        assertEquals(0, hero.inArea().get().areaIndex());
    }

    @Test
    void respawningInAnAreaWithNeitherABaseNorTheOvermindsInstallationIsRefused() {
        GameState state = pendingHeroRespawn();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.RespawnHero(OVERMIND_PLAYER, ABADDON, 1, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.AreaLacksBaseOrOvermindInstallation(ABADDON, 1, RuleId.HERO_BW_020),
                refused.rejection());
    }

    @Test
    void respawningWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.RespawnHero(OVERMIND_PLAYER, ABADDON, 0, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoHeroRespawnPending(OVERMIND_PLAYER, RuleId.HERO_BW_020), refused.rejection());
    }

    // -- HERO-BW-050: the destroy-a-friendly-figure fallback, reused verbatim for a respawn --

    /**
     * Three own Ultralisks in play (the printed component count, {@code CatalogFixtures}) split
     * 2/1 across the two areas so area 0 — this fixture's own target respawn area — has room for
     * one more unit under {@code UNIT-BG-010}'s limit regardless of which of the three gets
     * destroyed.
     */
    private static GameState pendingHeroRespawnAtComponentLimit() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCards(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 1), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 2), ABADDON, 1)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty())
                        .withPendingHeroRespawn(HashTreePSet.singleton(OVERMIND_PLAYER)))
                .build();
    }

    @Test
    void respawningWithNoUnbuiltFigureAndNoDestroyTargetIsRefused() {
        GameState state = pendingHeroRespawnAtComponentLimit();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.RespawnHero(OVERMIND_PLAYER, ABADDON, 0, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitComponentLimitExceeded(CatalogFixtures.ZERG_ULTRALISK, 3, RuleId.HERO_BW_050),
                refused.rejection());
    }

    /**
     * {@code RuleId.HERO_BW_050}: destroying an already-in-play Ultralisk frees the figure for the
     * respawning hero — the destroyed unit is removed and the new hero is minted with a fresh
     * index (3, since indices 0-2 are already taken).
     */
    @Test
    void respawningWithAValidDestroyTargetIsAcceptedAndRemovesTheDestroyedUnit() {
        GameState state = pendingHeroRespawnAtComponentLimit();
        UnitId toDestroy = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 1);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.RespawnHero(
                OVERMIND_PLAYER, ABADDON, 0, Optional.of(toDestroy)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        UnitId heroId = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 3);
        assertTrue(decided.events().contains(new Event.HeroRespawned(
                OVERMIND_PLAYER, heroId, TORRASQUE, ABADDON, 0, Optional.of(toDestroy))));

        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.units().get(toDestroy) == null);
        Unit hero = next.units().get(heroId);
        assertEquals(Optional.of(TORRASQUE), hero.heroFrom());
    }

    // -- Command.DeclineHeroRespawn --

    @Test
    void decliningIsAcceptedAndEmitsHeroRespawnDeclined() {
        GameState state = pendingHeroRespawn();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DeclineHeroRespawn(OVERMIND_PLAYER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.HeroRespawnDeclined(OVERMIND_PLAYER)));
    }

    @Test
    void decliningWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DeclineHeroRespawn(OVERMIND_PLAYER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoHeroRespawnPending(OVERMIND_PLAYER, RuleId.HERO_BW_020), refused.rejection());
    }

    private static Player withChosenCards(Player player, LeadershipCardId... cards) {
        var set = HashTreePSet.<LeadershipCardId>empty().plusAll(java.util.Arrays.asList(cards));
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), set, set, HashTreePMap.empty());
    }
}
