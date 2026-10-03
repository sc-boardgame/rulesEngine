package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.ComponentAvailability;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardEffect;
import engine.catalog.Faction;
import engine.catalog.GainCondition;
import engine.catalog.Stage;
import engine.command.CollateralDamageChoice;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.Skirmish;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * BW11 (Heroic Strategy): the Brood War Strategy Event card that grants {@code RuleId.KEY_BW_240}
 * Collateral Damage "in skirmishes where you exceed your opponent's health by 3 or more, or you
 * have a front-line hero unit". Real catalog data throughout: the card itself, real Combat cards,
 * and (for the resume case) the real Improved Flyer attack card as a second Collateral Damage
 * source. Card/unit pairings were chosen for their revealed values against the Marine's own
 * Terran card: an Ultralisk on the eleventh Zerg card is 7/8, on the seventh 8/8; a Marine on the
 * first Terran card is 6/4, the third 6/5, the fourth 6/6; a Guardian on Improved Flyer attack is
 * 9/8.
 */
class BattleDeciderHeroicStrategyTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

    private static final UnitId ULTRALISK = new UnitId(ATTACKER, CatalogFixtures.ZERG_ULTRALISK, 0);
    private static final UnitId GUARDIAN = new UnitId(ATTACKER, CatalogFixtures.ZERG_GUARDIAN, 0);
    private static final UnitId ZERGLING = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId MARINE = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId MARINE_2 = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 1);

    /** Ultralisk on it: 8 attack / 8 health. */
    private static final CardId ZERG_8_8 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(6);
    /** Ultralisk on it: 7 attack / 8 health. */
    private static final CardId ZERG_7_8 = CATALOG.factionCardPool().get(Faction.OVERMIND).get(7);
    private static final CardId ZERG_FILLER = CATALOG.factionCardPool().get(Faction.OVERMIND).get(0);
    /** Marine on it: 6 attack / 4 health. */
    private static final CardId TERRAN_6_4 = CATALOG.factionCardPool().get(Faction.RAYNOR).get(0);
    /** Marine on it: 6 attack / 5 health. */
    private static final CardId TERRAN_6_5 = CATALOG.factionCardPool().get(Faction.RAYNOR).get(2);
    /** Marine on it: 6 attack / 6 health. */
    private static final CardId TERRAN_6_6 = CATALOG.factionCardPool().get(Faction.RAYNOR).get(3);

    /**
     * Not a real Leadership card, so it grants no hero abilities and leaves the hero's combat
     * values identical to an ordinary unit's — only {@code Unit.heroFrom} differs.
     */
    private static final LeadershipCardId SOME_HERO_CARD = new LeadershipCardId(Faction.OVERMIND, Stage.II, 99);

    private static final EventCardId HEROIC_STRATEGY = eventCardNamed("Heroic Strategy");
    private static final EventCardId AGGRESSIVE_STRATEGY = eventCardNamed("Aggressive Strategy");

    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CATALOG.eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("no such Event card in the catalog: " + printedName);
    }

    private static CardId improvedFlyerAttack() {
        for (CardId id : CATALOG.factionCardPool().get(Faction.OVERMIND)) {
            if (CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                    && tech.techName().equals("Improved Flyer attack")
                    && tech.availability() == ComponentAvailability.BROOD_WAR_ONLY) {
                return id;
            }
        }
        throw new IllegalStateException("no Improved Flyer attack card");
    }

    private static Player player(PlayerId id, Faction faction, WorkerPool workerPool) {
        return new Player(
                id, faction, 0, workerPool,
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static Skirmish skirmish(UnitId attacker, CardId attackerCard, UnitId defender, CardId defenderCard) {
        return new Skirmish(
                attacker, defender, HashTreePSet.empty(),
                new Skirmish.CardPlacement(Optional.of(attackerCard), Optional.empty(), false),
                new Skirmish.CardPlacement(Optional.of(defenderCard), Optional.empty(), false));
    }

    /**
     * Skirmish 0 is the one under test; skirmish 1 (Zergling vs a second Marine) stays open so
     * that a skirmish resolving straight through does not cascade into the battle's conclusion.
     * The defender owns a base in the battle's area, so Collateral Damage always has a candidate.
     */
    private static GameStateBuilder battle(Skirmish underTest, WorkerPool defenderWorkers) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, new WorkerPool(0, 0, HashTreePMap.empty())))
                .player(player(DEFENDER, Faction.RAYNOR, defenderWorkers))
                .planet(PLANET, 2)
                .unit(underTest.attackerUnit(), PLANET, 0)
                .unit(ZERGLING, PLANET, 0)
                .unit(MARINE_2, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(
                                        underTest, skirmish(ZERGLING, ZERG_FILLER, MARINE_2, TERRAN_6_4)))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    private static GameStateBuilder battle(Skirmish underTest) {
        return battle(underTest, new WorkerPool(0, 0, HashTreePMap.empty())).unit(MARINE, PLANET, 0);
    }

    private static DecideOutcome.Decided resolve(GameState state) {
        return assertInstanceOf(
                DecideOutcome.Decided.class, Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)));
    }

    private static boolean collateralDamageAwaited(List<Event> events, BattleSide side) {
        return events.stream().anyMatch(event ->
                event instanceof Event.CollateralDamageChoiceAwaited awaited && awaited.side() == side);
    }

    // -- the catalog entry --

    /**
     * {@code RuleId.REGR_BG_145}/{@code RuleId.REGR_BG_150}: Heroic Strategy is a Strategy card kept
     * in its holder's play area, and its typed effect is exactly one standing {@code
     * Ability.GrantsCollateralDamage} behind "health lead of 3+ OR a front-line hero".
     */
    @Test
    void heroicStrategyIsAStrategyCardGrantingConditionalCollateralDamage() {
        EventCardDef def = CATALOG.eventCards().get(HEROIC_STRATEGY);
        assertTrue(def.strategy(), "Strategy card: " + RuleId.REGR_BG_145);
        assertTrue(def.keepInPlayArea(), "kept in the play area: " + RuleId.REGR_BG_150);
        assertTrue(def.abilities().isEmpty(), "not a discard-at-start-of-battle card");
        PVector<GainCondition> eitherOr = TreePVector.<GainCondition>singleton(new GainCondition.AnyOf(
                TreePVector.from(List.of(
                        new GainCondition.ExceedsOpposingHealthBy(3), new GainCondition.OwnFrontLineIsAnyHero()))));
        assertEquals(
                List.of(new EventCardEffect.GrantsBattleAbilities(
                        TreePVector.<Ability>singleton(new Ability.GrantsCollateralDamage(eitherOr)))),
                def.effects(), "conditional grant of " + RuleId.KEY_BW_240);
    }

    // -- the health-lead branch --

    /**
     * {@code RuleId.KEY_BW_240}: an 8-health Ultralisk against a 5-health Marine leads by exactly
     * 3, survives (6 attack < 8), and its holder's Heroic Strategy pauses for a Collateral Damage
     * choice against the defender's base.
     */
    @Test
    void aHealthLeadOfExactlyThreeGrantsCollateralDamage() {
        GameState state = battle(skirmish(ULTRALISK, ZERG_7_8, MARINE, TERRAN_6_5))
                .eventCard(HEROIC_STRATEGY, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        DecideOutcome.Decided decided = resolve(state);

        Event.SkirmishCardsRevealed revealed = assertInstanceOf(Event.SkirmishCardsRevealed.class, decided.events().get(0));
        assertEquals(8, revealed.attacker().finalHealth());
        assertEquals(5, revealed.defender().finalHealth());
        assertTrue(decided.events().contains(new Event.UnitDestroyed(DEFENDER, MARINE)), decided.events().toString());
        assertEquals(new Event.CollateralDamageChoiceAwaited(ORDER, 0, BattleSide.ATTACKER, 0),
                decided.events().get(decided.events().size() - 1), "RuleId.KEY_BW_240: " + RuleId.KEY_BW_240);
    }

    /** A lead of only 2 (8 vs 6) with an ordinary front line grants nothing; the skirmish resolves straight through. */
    @Test
    void aHealthLeadOfTwoGrantsNothing() {
        GameState state = battle(skirmish(ULTRALISK, ZERG_8_8, MARINE, TERRAN_6_6))
                .eventCard(HEROIC_STRATEGY, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        DecideOutcome.Decided decided = resolve(state);

        assertTrue(!collateralDamageAwaited(decided.events(), BattleSide.ATTACKER), decided.events().toString());
        assertTrue(decided.events().stream().anyMatch(Event.SkirmishResolved.class::isInstance), decided.events().toString());
    }

    /** The same lead-of-4 skirmish without the card in play grants nothing: the card is the only source. */
    @Test
    void withoutHeroicStrategyInPlayNothingIsGranted() {
        GameState state = battle(skirmish(ULTRALISK, ZERG_8_8, MARINE, TERRAN_6_4)).build();

        DecideOutcome.Decided decided = resolve(state);

        assertTrue(!collateralDamageAwaited(decided.events(), BattleSide.ATTACKER), decided.events().toString());
    }

    /** The opponent's Heroic Strategy grants nothing to this side, even with a lead of 4. */
    @Test
    void anOpponentsHeroicStrategyGrantsNothing() {
        GameState state = battle(skirmish(ULTRALISK, ZERG_8_8, MARINE, TERRAN_6_4))
                .eventCard(HEROIC_STRATEGY, new EventCardLocation.InPlayArea(DEFENDER))
                .build();

        DecideOutcome.Decided decided = resolve(state);

        assertTrue(!collateralDamageAwaited(decided.events(), BattleSide.ATTACKER), decided.events().toString());
    }

    // -- the hero branch --

    /**
     * {@code HERO-BW-030}: a hero front line triggers the grant with no health lead at all (8 vs
     * 6, the same skirmish {@link #aHealthLeadOfTwoGrantsNothing} resolves straight through).
     */
    @Test
    void aFrontLineHeroGrantsCollateralDamageWithoutAHealthLead() {
        Skirmish skirmish = skirmish(ULTRALISK, ZERG_8_8, MARINE, TERRAN_6_6);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, new WorkerPool(0, 0, HashTreePMap.empty())))
                .player(player(DEFENDER, Faction.RAYNOR, new WorkerPool(0, 0, HashTreePMap.empty())))
                .planet(PLANET, 2)
                .heroUnit(ULTRALISK, PLANET, 0, SOME_HERO_CARD)
                .unit(MARINE, PLANET, 0)
                .unit(ZERGLING, PLANET, 0)
                .unit(MARINE_2, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 0)
                .order(ORDER, PLANET)
                .eventCard(HEROIC_STRATEGY, new EventCardLocation.InPlayArea(ATTACKER))
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.from(List.of(
                                        skirmish, skirmish(ZERGLING, ZERG_FILLER, MARINE_2, TERRAN_6_4)))),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)))
                .build();

        DecideOutcome.Decided decided = resolve(state);

        assertEquals(new Event.CollateralDamageChoiceAwaited(ORDER, 0, BattleSide.ATTACKER, 0),
                decided.events().get(decided.events().size() - 1), decided.events().toString());
    }

    // -- resuming after an earlier pause --

    /**
     * Collateral Damage from Improved Flyer attack pauses first (ability 0); after the base is
     * destroyed the pipeline resumes in a new command, where this call never ran the reveal and
     * the Marine is already gone. Heroic Strategy (ability 1) must read the stored revealed health
     * (Guardian 8 vs Marine 4, a lead of 4) and pause again for the defender's workers.
     */
    @Test
    void theHealthLeadIsReadFromStateWhenResumingAfterAnEarlierPause() {
        List<Event> afterBaseChosen = resolveImprovedFlyerAttackThenChooseBase(TERRAN_6_4);

        assertEquals(new Event.CollateralDamageChoiceAwaited(ORDER, 0, BattleSide.ATTACKER, 1),
                afterBaseChosen.get(afterBaseChosen.size() - 1), afterBaseChosen.toString());
    }

    /** The same resume against a 6-health Marine (lead of 2): Heroic Strategy's grant stays silent. */
    @Test
    void aResumedCheckWithoutTheLeadGrantsNothing() {
        List<Event> afterBaseChosen = resolveImprovedFlyerAttackThenChooseBase(TERRAN_6_6);

        assertTrue(!collateralDamageAwaited(afterBaseChosen, BattleSide.ATTACKER), afterBaseChosen.toString());
    }

    private static List<Event> resolveImprovedFlyerAttackThenChooseBase(CardId defenderCard) {
        ResourceCardId.AreaResourceCardId areaCard = new ResourceCardId.AreaResourceCardId(PLANET, 0);
        GameState state = battle(
                        skirmish(GUARDIAN, improvedFlyerAttack(), MARINE, defenderCard),
                        new WorkerPool(0, 0, HashTreePMap.<ResourceCardId, Integer>empty().plus(areaCard, 1)))
                .unit(MARINE, PLANET, 0)
                .eventCard(HEROIC_STRATEGY, new EventCardLocation.InPlayArea(ATTACKER))
                .build();
        DecideOutcome.Decided first = resolve(state);
        assertEquals(new Event.CollateralDamageChoiceAwaited(ORDER, 0, BattleSide.ATTACKER, 0),
                first.events().get(first.events().size() - 1), first.events().toString());
        GameState paused = Applier.applyAll(state, first.events());

        return assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(paused, CATALOG,
                        new Command.ChooseCollateralDamageTarget(ATTACKER, ORDER, 0, new CollateralDamageChoice.DestroyBase())))
                .events();
    }

    // -- REGR-BG-145 --

    /**
     * {@code RuleId.REGR_BG_145}: executing Heroic Strategy while Aggressive Strategy sits in the
     * same play area discards Aggressive Strategy — the shared Strategy mutual exclusion, with no
     * card-specific code.
     */
    @Test
    void executingHeroicStrategySupersedesAnotherStrategyCard() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, new WorkerPool(0, 0, HashTreePMap.empty())))
                .player(player(DEFENDER, Faction.RAYNOR, new WorkerPool(0, 0, HashTreePMap.empty())))
                .eventCard(AGGRESSIVE_STRATEGY, new EventCardLocation.InPlayArea(ATTACKER))
                .build();

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                EventCardDecider.resolveCard(state, CATALOG, ATTACKER, HEROIC_STRATEGY, java.util.Map.of()));

        assertEquals(
                List.of(new Event.EventCardExecuted(ATTACKER, HEROIC_STRATEGY, new EventCardLocation.InPlayArea(ATTACKER)),
                        new Event.StrategyCardSuperseded(ATTACKER, AGGRESSIVE_STRATEGY)),
                decided.events(), "RuleId.REGR_BG_145: " + RuleId.REGR_BG_145);
    }
}
