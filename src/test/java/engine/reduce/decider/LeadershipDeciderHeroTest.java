package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipCardOfferingQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;

/**
 * BW10.1 ({@code RuleId.HERO_BW_010}/{@code RuleId.HERO_BW_020}/{@code RuleId.HERO_BW_040}/
 * {@code RuleId.HERO_BW_050}, {@code RuleId.LEAD_BW_080}): the shared hero-gain procedure every
 * Hero-trait Stage II card instantiates —
 * {@code LeadershipCardEffect.GrantsHero}, {@code Frame.RegroupingFrame.pendingHeroPlacements},
 * and {@code Command.PlaceHero} — proved against Torrasque (Overmind, an Ultralisk, printed
 * component count 3) as the representative card. Mirrors {@code
 * LeadershipDeciderInstallationTest}'s own house style for BW4.4's structurally identical
 * post-reveal placement decision.
 */
class LeadershipDeciderHeroTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId OVERMIND_PLAYER = new PlayerId("overmind");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final LeadershipCardId TORRASQUE = new LeadershipCardId(Faction.OVERMIND, Stage.II, 1);

    // Abaddon: areaCount 2, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    // -- LeadershipCardOfferingQuery: all seven Hero-trait cards are offered as of BW10.1 --

    @Test
    void everyHeroTraitStageIICardIsOffered() {
        for (var entry : CATALOG.leadershipCards().entrySet()) {
            if (entry.getKey().stage() == Stage.II && entry.getValue().heroTrait()) {
                assertTrue(LeadershipCardOfferingQuery.isOffered(entry.getValue()),
                        entry.getValue().printedName() + " should be offered by BW10.1");
            }
        }
    }

    // -- Command.ChooseLeadershipCard's reveal-time resolution (LeadershipDecider#resolveGrantsHero) --

    /**
     * {@code RuleId.HERO_BW_040}, Decision D2: Torrasque's own reveal, with a legal friendly area
     * available, opens {@code Frame.RegroupingFrame.pendingHeroPlacements} rather than refusing or
     * silently doing nothing.
     */
    @Test
    void revealingAHeroTraitCardWithALegalAreaOpensAPendingHeroPlacement() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.II, HashTreePSet.singleton(OVERMIND_PLAYER)))))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(OVERMIND_PLAYER, TORRASQUE));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.HeroPlacementPending(OVERMIND_PLAYER, TORRASQUE)));
        GameState next = Applier.applyAll(state, decided.events());
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) next.flow().stack().get(0);
        assertTrue(frame.pendingHeroPlacements().contains(OVERMIND_PLAYER));
    }

    /**
     * {@code RuleId.HERO_BW_040}, Decision D2: Torrasque's own reveal, with no friendly area at
     * all, gains {@code player} no hero — {@code Event.HeroPlacementImpossible}, no roster entry —
     * rather than refusing the commit.
     */
    @Test
    void revealingAHeroTraitCardWithNoLegalAreaEmitsHeroPlacementImpossible() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.II, HashTreePSet.singleton(OVERMIND_PLAYER)))))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(OVERMIND_PLAYER, TORRASQUE));

        // Nothing else is pending in this single-player fixture either, so the round's own cascade
        // seam (Decider.runAutoTransitions) continues straight through Step 10 and into the next
        // Planning Phase in this same call — matching LeadershipDeciderInstallationTest's own
        // "contains", not exact-list, assertion style for that reason.
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.HeroPlacementImpossible(OVERMIND_PLAYER, TORRASQUE)));
    }

    // -- Command.PlaceHero --

    private static GameState pendingHeroPlacement() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(OVERMIND_PLAYER)))
                .build();
    }

    @Test
    void placingInAFriendlyAreaWithAnUnbuiltFigureIsAccepted() {
        GameState state = pendingHeroPlacement();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(OVERMIND_PLAYER, TORRASQUE, ABADDON, 0, Optional.empty()));

        // The roster empties the instant this command resolves, so decide's own cascade seam
        // (RegroupingDecider.resolveStepConclusions) continues straight through Step 10 in this
        // same call — matching LeadershipDeciderInstallationTest's own "contains", not exact-list,
        // assertion style for that reason.
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        UnitId heroId = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0);
        assertTrue(decided.events().contains(new Event.HeroPlaced(
                OVERMIND_PLAYER, heroId, TORRASQUE, ABADDON, 0, Optional.empty())));

        GameState next = Applier.applyAll(state, decided.events());
        Unit hero = next.units().get(heroId);
        assertEquals(Optional.of(TORRASQUE), hero.heroFrom());
        assertEquals(ABADDON, hero.inArea().get().planet());
        assertEquals(0, hero.inArea().get().areaIndex());
    }

    @Test
    void placingWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(OVERMIND_PLAYER, TORRASQUE, ABADDON, 0, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoHeroPlacementPending(OVERMIND_PLAYER, RuleId.HERO_BW_020), refused.rejection());
    }

    @Test
    void placingWithTheWrongCardIsRefused() {
        GameState state = pendingHeroPlacement();
        LeadershipCardId wrongCard = new LeadershipCardId(Faction.OVERMIND, Stage.II, 0);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(OVERMIND_PLAYER, wrongCard, ABADDON, 0, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongLeadershipCardFactionOrStage(OVERMIND_PLAYER, wrongCard, RuleId.HERO_BW_020),
                refused.rejection());
    }

    @Test
    void placingInAnUncontrolledAreaIsRefused() {
        GameState state = pendingHeroPlacement();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(OVERMIND_PLAYER, TORRASQUE, ABADDON, 1, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaNotFriendly(ABADDON, 1, RuleId.HERO_BW_020), refused.rejection());
    }

    @Test
    void placingOutOfRangeIsRefused() {
        GameState state = pendingHeroPlacement();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(OVERMIND_PLAYER, TORRASQUE, ABADDON, 5, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaIndexOutOfRange(ABADDON, 5, RuleId.HERO_BW_020), refused.rejection());
    }

    /** {@code RuleId.UNIT_BW_015}: Avernus Station's own area 1 is {@code FLYING_ONLY}; Torrasque's Ultralisk is GROUND. */
    @Test
    void placingInAGroundRestrictedAreaIsRefused() {
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(avernus, 3)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_MUTALISK, 0), avernus, 1)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(OVERMIND_PLAYER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(OVERMIND_PLAYER, TORRASQUE, avernus, 1, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.AreaRestrictsUnitType(avernus, 1, RuleId.UNIT_BW_015), refused.rejection());
    }

    @Test
    void placingBeyondTheAreaUnitLimitIsRefused() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                // Abaddon's own area 0 unit limit is 3 — already at capacity.
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 1), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 2), ABADDON, 0)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(OVERMIND_PLAYER)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(OVERMIND_PLAYER, TORRASQUE, ABADDON, 0, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.AreaUnitLimitExceeded(ABADDON, 0, 3, RuleId.MOB_BG_030), refused.rejection());
    }

    // -- HERO-BW-050: the destroy-a-friendly-figure fallback --

    /**
     * Three own Ultralisks in play (the printed component count, CatalogFixtures) split 2/1 across
     * the two areas so area 0 — this fixture's own target placement area — has room for one more
     * unit under {@code UNIT-BG-010}'s limit regardless of which of the three gets destroyed.
     */
    private static GameState pendingHeroPlacementAtComponentLimit() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 1), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 2), ABADDON, 1)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(OVERMIND_PLAYER)))
                .build();
    }

    @Test
    void placingWithNoUnbuiltFigureAndNoDestroyTargetIsRefused() {
        GameState state = pendingHeroPlacementAtComponentLimit();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceHero(OVERMIND_PLAYER, TORRASQUE, ABADDON, 1, Optional.empty()));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitComponentLimitExceeded(CatalogFixtures.ZERG_ULTRALISK, 3, RuleId.HERO_BW_050),
                refused.rejection());
    }

    @Test
    void placingWithAnUnbuiltFigureStillAvailableButADestroyTargetGivenAnywayIsRefused() {
        GameState state = pendingHeroPlacement();
        UnitId phantom = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceHero(
                OVERMIND_PLAYER, TORRASQUE, ABADDON, 0, Optional.of(phantom)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(TORRASQUE, RuleId.HERO_BW_050), refused.rejection());
    }

    @Test
    void placingWithADestroyTargetNotOwnedByThePlayerIsRefused() {
        UnitId foreign = new UnitId(OTHER, CatalogFixtures.ZERG_ULTRALISK, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0), ABADDON, 1)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 1), ABADDON, 1)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 2), ABADDON, 1)
                .unit(foreign, ABADDON, 1)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(OVERMIND_PLAYER)))
                .build();

        // Target area 0 (friendly via the base alone, no units yet) so the area-unit-limit check
        // never enters into it — this test is only about the destroy target's own ownership.
        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceHero(
                OVERMIND_PLAYER, TORRASQUE, ABADDON, 0, Optional.of(foreign)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(TORRASQUE, RuleId.HERO_BW_050), refused.rejection());
    }

    /**
     * {@code RuleId.HERO_BW_050}: destroying an already-in-play Ultralisk frees the figure for the
     * hero — the destroyed unit is removed and the new hero is minted with a fresh index (3, since
     * indices 0-2 are already taken).
     */
    @Test
    void placingWithAValidDestroyTargetIsAcceptedAndRemovesTheDestroyedUnit() {
        GameState state = pendingHeroPlacementAtComponentLimit();
        UnitId toDestroy = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 1);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceHero(
                OVERMIND_PLAYER, TORRASQUE, ABADDON, 0, Optional.of(toDestroy)));

        // See placingInAFriendlyAreaWithAnUnbuiltFigureIsAccepted's own note on why this asserts
        // "contains" rather than the exact event list.
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        UnitId heroId = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 3);
        assertTrue(decided.events().contains(new Event.HeroPlaced(
                OVERMIND_PLAYER, heroId, TORRASQUE, ABADDON, 0, Optional.of(toDestroy))));

        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.units().get(toDestroy) == null);
        Unit hero = next.units().get(heroId);
        assertEquals(Optional.of(TORRASQUE), hero.heroFrom());
    }

    // -- A full area: only a unit of the hero's own type there may make way --

    private static GameStateBuilder openPlacement() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(OVERMIND_PLAYER)));
    }

    /** Abaddon area 0 (limit 3) full with the player's own zerglings, an unbuilt Ultralisk left. */
    private static GameState pendingHeroPlacementIntoAFullArea() {
        return openPlacement()
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 1), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 2), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 3), ABADDON, 1)
                .build();
    }

    /** {@code RuleId.HERO_BW_050}: only a unit of the hero's own type may be destroyed for it, never another to make room. */
    @Test
    void makingRoomByDestroyingAUnitOfAnotherTypeIsRefused() {
        DecideOutcome outcome = Decider.decide(pendingHeroPlacementIntoAFullArea(), CATALOG, new Command.PlaceHero(
                OVERMIND_PLAYER, TORRASQUE, ABADDON, 0,
                Optional.of(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 1))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(TORRASQUE, RuleId.HERO_BW_050), refused.rejection());
    }

    /** {@code RuleId.HERO_BW_050}: in a full area the hero may take the place of a unit of its own type there. */
    @Test
    void replacingAUnitOfTheHerosTypeInAFullAreaIsAccepted() {
        UnitId ultralisk = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 0);
        GameState state = openPlacement()
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .unit(new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 1), ABADDON, 0)
                .unit(ultralisk, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceHero(
                OVERMIND_PLAYER, TORRASQUE, ABADDON, 0, Optional.of(ultralisk)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        UnitId heroId = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ULTRALISK, 1);
        assertTrue(decided.events().contains(new Event.HeroPlaced(
                OVERMIND_PLAYER, heroId, TORRASQUE, ABADDON, 0, Optional.of(ultralisk))));
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.units().get(ultralisk) == null);
        assertEquals(Optional.of(TORRASQUE), next.units().get(heroId).heroFrom());
    }

    /** {@code RuleId.HERO_BW_020}: only a unit in the full area itself makes room there. */
    @Test
    void destroyingAnOwnUnitOutsideTheFullAreaIsRefused() {
        GameState state = pendingHeroPlacementIntoAFullArea();
        UnitId elsewhere = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 3);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceHero(
                OVERMIND_PLAYER, TORRASQUE, ABADDON, 0, Optional.of(elsewhere)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(TORRASQUE, RuleId.HERO_BW_050), refused.rejection());
    }

    /** {@code RuleId.HERO_BW_020}: with room already there, nothing may be destroyed for it. */
    @Test
    void destroyingAnOwnUnitWhereThereIsRoomAlreadyIsRefused() {
        GameState state = pendingHeroPlacementIntoAFullArea();
        UnitId zergling = new UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 3);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PlaceHero(
                OVERMIND_PLAYER, TORRASQUE, ABADDON, 1, Optional.of(zergling)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(TORRASQUE, RuleId.HERO_BW_050), refused.rejection());
    }

    /**
     * {@code RuleId.HERO_BW_040}: an open placement that other Regrouping choices left with no
     * friendly area at all lapses, rather than holding Step 10 open with nothing to answer it.
     */
    @Test
    void anOpenPlacementLeftWithNoFriendlyAreaLapses() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), TORRASQUE))
                .planet(ABADDON, 2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(OVERMIND_PLAYER)))
                .build();

        var events = RegroupingDecider.resolveStepConclusions(state, CATALOG);

        assertTrue(events.contains(new Event.HeroPlacementImpossible(OVERMIND_PLAYER, TORRASQUE)), events::toString);
        GameState lapsed = Applier.apply(state, new Event.HeroPlacementImpossible(OVERMIND_PLAYER, TORRASQUE));
        assertTrue(((Frame.RegroupingFrame) lapsed.flow().stack().get(0)).pendingHeroPlacements().isEmpty());
    }

    /**
     * {@code RuleId.HERO_BW_020}: Torrasque's respawn (Step 9) never offers a hero that still
     * awaits its first placement — respawning it would put the hero on the board before its own
     * placement, which then has nowhere left to go.
     */
    @Test
    void aHeroStillAwaitingItsFirstPlacementIsNotOfferedARespawn() {
        GameState state = pendingHeroPlacement();

        assertTrue(engine.query.LeadershipChoiceQuery.pendingHeroRespawnRoster(state, CATALOG).isEmpty());
    }

    private static Player withChosenCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }
}
