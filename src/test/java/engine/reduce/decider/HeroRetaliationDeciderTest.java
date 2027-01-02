package engine.reduce.decider;

import static engine.UnitLossFixtures.unitEffect;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BattleStep;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.HeroRetaliationTarget;
import engine.state.InstallationId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.UnitId;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): {@code
 * Command.ChooseHeroRetaliationTarget}/{@code DeclineHeroRetaliation} resolving the open {@code
 * Frame.HeroRetaliationFrame} — the "may destroy 1 enemy unit, base, or installation on the same
 * planet" half of the milestone. See {@code BattleDeciderTest}'s own {@code
 * useConsumeDestroyingGantrithorTriggersHisOwnRetaliation}/{@code
 * useConsumeDestroyingGantrithorWithNoEnemyOnThePlanetEmitsImpossibleInstead} for the trigger's
 * own opening half, and {@code engine.query.HeroRetaliationQueryTest} for the shared query both
 * halves read.
 */
class HeroRetaliationDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId OWNER = new PlayerId("owner");
    private static final PlayerId ENEMY = new PlayerId("enemy");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final UnitId HERO = new UnitId(OWNER, CatalogFixtures.PROTOSS_CARRIER, 0);

    private static GameStateBuilder pendingRetaliation() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OWNER)
                .turnOrder(OWNER, ENEMY)
                .planet(PLANET, 2)
                .stack(new Frame.HeroRetaliationFrame(OWNER, HERO, PLANET));
    }

    // -- Command.ChooseHeroRetaliationTarget --

    @Test
    void choosingAnEnemyUnitDestroysItAndPopsTheFrame() {
        UnitId target = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = pendingRetaliation().unit(target, PLANET, 1).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseHeroRetaliationTarget(
                OWNER, new HeroRetaliationTarget.DestroyUnit(target)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.HeroRetaliationTargetDestroyed(
                        OWNER, new HeroRetaliationTarget.DestroyUnit(target))),
                decided.events());

        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.flow().stack().isEmpty());
        assertTrue(next.units().get(target) == null);
    }

    /** A dying hero's revenge can hit a unit of the battle it fell in, which then knows why it is gone. */
    @Test
    void aUnitDestroyedDuringABattleIsFiledWithThatBattle() {
        UnitId target = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        OrderId order = new OrderId(OWNER, OrderType.MOBILIZE, false, 0);
        GameState state = pendingRetaliation()
                .stack(
                        new Frame.HeroRetaliationFrame(OWNER, HERO, PLANET),
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, PLANET, 1, OWNER, ENEMY))
                .unit(target, PLANET, 1).build();

        GameState next = Applier.apply(state, new Event.HeroRetaliationTargetDestroyed(
                OWNER, new HeroRetaliationTarget.DestroyUnit(target)));

        Frame.BattleFrame battle = assertInstanceOf(Frame.BattleFrame.class, next.flow().stack().get(0));
        assertEquals(unitEffect(OWNER, HERO), battle.losses().get(target));
    }

    @Test
    void choosingAnEnemyBaseDestroysItAndPopsTheFrame() {
        BaseId target = new BaseId(ENEMY, 0);
        GameState state = pendingRetaliation().base(target, PLANET, 1).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseHeroRetaliationTarget(
                OWNER, new HeroRetaliationTarget.DestroyBase(target)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.flow().stack().isEmpty());
        assertTrue(next.bases().get(target) == null);
    }

    @Test
    void choosingAnEnemyInstallationDestroysItAndPopsTheFrame() {
        InstallationId target = new InstallationId(ENEMY, CatalogFixtures.OVERMIND_TOKEN, 0);
        GameState state = pendingRetaliation().installation(target, PLANET, 1).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseHeroRetaliationTarget(
                OWNER, new HeroRetaliationTarget.DestroyInstallation(target)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.flow().stack().isEmpty());
        assertTrue(next.installations().get(target) == null);
    }

    @Test
    void choosingAnOwnUnitIsRefused() {
        UnitId ownUnit = new UnitId(OWNER, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = pendingRetaliation().unit(ownUnit, PLANET, 1).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseHeroRetaliationTarget(
                OWNER, new HeroRetaliationTarget.DestroyUnit(ownUnit)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.HeroRetaliationTargetNotEligible(
                        new HeroRetaliationTarget.DestroyUnit(ownUnit), RuleId.HERO_BW_030),
                refused.rejection());
    }

    @Test
    void choosingAnEnemyUnitOnAnotherPlanetIsRefused() {
        PlanetId otherPlanet = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        UnitId target = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = pendingRetaliation().planet(otherPlanet, 1).unit(target, otherPlanet, 0).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseHeroRetaliationTarget(
                OWNER, new HeroRetaliationTarget.DestroyUnit(target)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.HeroRetaliationTargetNotEligible(
                        new HeroRetaliationTarget.DestroyUnit(target), RuleId.HERO_BW_030),
                refused.rejection());
    }

    @Test
    void choosingWithNoFramePendingIsRefused() {
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER).planet(PLANET, 1)
                .build();
        UnitId target = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseHeroRetaliationTarget(
                OWNER, new HeroRetaliationTarget.DestroyUnit(target)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoHeroRetaliationPending(OWNER, RuleId.HERO_BW_030), refused.rejection());
    }

    @Test
    void aDifferentPlayerActingIsRefused() {
        UnitId target = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = pendingRetaliation().unit(target, PLANET, 1).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseHeroRetaliationTarget(
                ENEMY, new HeroRetaliationTarget.DestroyUnit(target)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoHeroRetaliationPending(ENEMY, RuleId.HERO_BW_030), refused.rejection());
    }

    // -- Command.DeclineHeroRetaliation --

    @Test
    void decliningPopsTheFrameWithNoDestruction() {
        UnitId target = new UnitId(ENEMY, CatalogFixtures.TERRAN_MARINE, 0);
        GameState state = pendingRetaliation().unit(target, PLANET, 1).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DeclineHeroRetaliation(OWNER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.HeroRetaliationDeclined(OWNER)), decided.events());

        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(next.flow().stack().isEmpty());
        assertEquals(target, next.units().get(target).id(), "declining destroys nothing");
    }

    @Test
    void decliningWithNoFramePendingIsRefused() {
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(OWNER).turnOrder(OWNER).planet(PLANET, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.DeclineHeroRetaliation(OWNER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoHeroRetaliationPending(OWNER, RuleId.HERO_BW_030), refused.rejection());
    }

    // -- Frame.HeroRetaliationFrame pushed above an arbitrary frame, not just the empty stack --

    /**
     * Proves the {@code Applier} fold pops back to whatever was below the frame — here a {@code
     * Frame.RegroupingFrame} — rather than always leaving the stack empty, the way {@link
     * #decliningPopsTheFrameWithNoDestruction}'s own bare-stack fixture alone might otherwise
     * suggest. Applies {@link Event.HeroRetaliationDeclined} directly (not through {@link
     * Decider#decide}, whose own trailing cascade would legitimately carry Step 9 onward from here)
     * — an apply-fold test in isolation, per {@code docs/architecture.md §3.1}.
     */
    @Test
    void resolvingPopsBackToWhateverFrameWasBelow() {
        RegroupingStep step = RegroupingStep.DISCARD_COMBAT_CARDS;
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OWNER)
                .turnOrder(OWNER, ENEMY)
                .planet(PLANET, 1)
                .stack(
                        new Frame.HeroRetaliationFrame(OWNER, HERO, PLANET),
                        new Frame.RegroupingFrame(step))
                .build();

        GameState next = Applier.apply(state, new Event.HeroRetaliationDeclined(OWNER));

        Frame.RegroupingFrame regroupingFrame = assertInstanceOf(Frame.RegroupingFrame.class, next.flow().stack().get(0));
        assertEquals(step, regroupingFrame.step());
    }
}
