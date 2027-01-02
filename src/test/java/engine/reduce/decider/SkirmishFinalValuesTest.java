package engine.reduce.decider;

import static engine.UnitLossFixtures.hit;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.catalog.UnitDefId;
import engine.command.Command;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Skirmish;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@link RuleId#BTL_BG_160}: every bonus reaches a skirmish's final values, resolved through {@code
 * Decider.decide}. Includes the battles of bug reports 8 (Sarah Kerrigan against The Norad II) and
 * 10 (Jim Raynor against a Zergling).
 */
class SkirmishFinalValuesTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
    private static final OrderId SPECIAL_ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, true, 0);

    private static final LeadershipCardId NORAD_II = new LeadershipCardId(Faction.MENGSK, Stage.II, 0);
    private static final LeadershipCardId SARAH_KERRIGAN = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);

    private static CardId standard(Faction faction, String printedName) {
        for (CardId id : CATALOG.factionCardPool().get(faction)) {
            if (CATALOG.cards().get(id) instanceof CardDef.CombatCard.Standard card
                    && card.printedName().equals(printedName)) {
                return id;
            }
        }
        throw new IllegalStateException("no such card: " + printedName);
    }

    private static CardId anyStandard(Faction faction) {
        for (CardId id : CATALOG.factionCardPool().get(faction)) {
            if (CATALOG.cards().get(id) instanceof CardDef.CombatCard.Standard card && card.abilities().isEmpty()) {
                return id;
            }
        }
        throw new IllegalStateException("no plain card for " + faction);
    }

    private static CardId technology(Faction faction, String techName) {
        for (CardId id : CATALOG.factionCardPool().get(faction)) {
            if (CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech && tech.techName().equals(techName)) {
                return id;
            }
        }
        throw new IllegalStateException("no such technology: " + techName);
    }

    /** One side of the skirmish: a hero when {@code heroFrom} is given. */
    private record Fighter(
            Faction faction, UnitDefId type, Optional<LeadershipCardId> heroFrom, CardId standard,
            Optional<CardId> reinforcement) {

        Skirmish.CardPlacement cards() {
            return new Skirmish.CardPlacement(Optional.of(standard), reinforcement, false);
        }
    }

    private static Fighter ordinary(Fighter hero) {
        return new Fighter(hero.faction(), hero.type(), Optional.empty(), hero.standard(), hero.reinforcement());
    }

    /** What the attacker or the battle brings along besides the two fighters. */
    private record Extras(
            OrderId order, boolean guardToken, Optional<CardId> attackerTechnology,
            Optional<Ability.GrantsBattleWideBonus> eventCard, Optional<Ability.GrantsBattleWideBonus> attackerHero) {

        static final Extras NONE = new Extras(ORDER, false, Optional.empty(), Optional.empty(), Optional.empty());
        static final Extras GUARD_TOKEN = new Extras(ORDER, true, Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static GameState skirmish(Fighter attacker, Fighter defender, Extras extras) {
        UnitId attackerUnit = new UnitId(ATTACKER, attacker.type(), 0);
        UnitId defenderUnit = new UnitId(DEFENDER, defender.type(), 0);
        OrderId order = extras.order();
        Frame.BattleFrame frame =
                new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, PLANET, 0, ATTACKER, DEFENDER)
                        .withSkirmishes(TreePVector.singleton(new Skirmish(
                                attackerUnit, defenderUnit, HashTreePSet.empty(), attacker.cards(), defender.cards())))
                        // Detector, so that a cloaked Kerrigan dies like in the reported battle.
                        .withBattleWideDetector(HashTreePSet.singleton(BattleSide.ATTACKER));
        if (extras.guardToken()) {
            frame = frame.withGuardTokenHealthBonus(HashTreePSet.singleton(BattleSide.DEFENDER));
        }
        if (extras.eventCard().isPresent()) {
            frame = frame.withBattleWideBonus(HashTreePMap.singleton(BattleSide.ATTACKER, extras.eventCard().get()));
        }
        if (extras.attackerHero().isPresent()) {
            frame = frame.withHeroBattleWideBonus(
                    HashTreePMap.singleton(BattleSide.ATTACKER, extras.attackerHero().get()));
        }
        GameStateBuilder builder = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, attacker.faction(), extras.attackerTechnology()))
                .player(player(DEFENDER, defender.faction(), Optional.empty()))
                .planet(PLANET, 2)
                .order(order, PLANET)
                .stack(frame, new Frame.ExecutionFrame(ATTACKER, Optional.of(order)));
        place(builder, attackerUnit, attacker);
        place(builder, defenderUnit, defender);
        return builder.build();
    }

    private static Player player(PlayerId id, Faction faction, Optional<CardId> technology) {
        return new Player(
                id, faction, 0, new WorkerPool(1, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.from(technology.stream().toList()), false, HashTreePMap.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static void place(GameStateBuilder builder, UnitId unit, Fighter fighter) {
        fighter.heroFrom().ifPresentOrElse(
                card -> builder.heroUnit(unit, PLANET, 0, card), () -> builder.unit(unit, PLANET, 0));
    }

    private static List<Event> resolve(GameState state) {
        return assertInstanceOf(
                        DecideOutcome.Decided.class,
                        Decider.decide(state, CATALOG, new Command.ResolveSkirmish(ATTACKER, orderOf(state), 0)))
                .events();
    }

    private static OrderId orderOf(GameState state) {
        return state.orders().keySet().iterator().next();
    }

    private static Event.SkirmishCardsRevealed revealed(List<Event> events) {
        return assertInstanceOf(Event.SkirmishCardsRevealed.class, events.get(0));
    }

    private static final Fighter NORAD = new Fighter(
            Faction.MENGSK, CatalogFixtures.TERRAN_BATTLECRUISER, Optional.of(NORAD_II),
            standard(Faction.MENGSK, "Terran Combat 14"), Optional.empty());

    private static final Fighter KERRIGAN = new Fighter(
            Faction.KERRIGAN, CatalogFixtures.ZERG_INFESTED_TERRAN, Optional.of(SARAH_KERRIGAN),
            standard(Faction.KERRIGAN, "Zerg Combat 20"), Optional.of(technology(Faction.KERRIGAN, "Psionic Storm and Cloaking")));

    /**
     * Bug report 8. The Norad II: 8/8 on the card, +1 attack from its text, +1 health of its own.
     * Kerrigan: 7/7, +2 attack from her reinforcement, +2 health from the guard token. Both reach
     * the other's health, but an Infested Terran can't target a flying unit ({@code GVF-BG-050}).
     */
    @Test
    void kerriganDiesAndTheNoradIISurvivesBecauseSheCannotTargetFlyingUnits() {
        List<Event> events = resolve(skirmish(NORAD, KERRIGAN, Extras.GUARD_TOKEN));

        assertEquals(9, revealed(events).attacker().finalAttack());
        assertEquals(9, revealed(events).attacker().finalHealth(), RuleId.HERO_BW_030.toString());
        assertEquals(9, revealed(events).defender().finalAttack());
        assertEquals(9, revealed(events).defender().finalHealth());
        assertTrue(events.contains(new Event.UnitDestroyed(
                DEFENDER, new UnitId(DEFENDER, CatalogFixtures.ZERG_INFESTED_TERRAN, 0), hit(new UnitId(ATTACKER, CatalogFixtures.TERRAN_BATTLECRUISER, 0), 9, 9))), events.toString());
        assertFalse(events.stream().anyMatch(
                        event -> event instanceof Event.UnitDestroyed lost
                                && lost.unit().equals(new UnitId(ATTACKER, CatalogFixtures.TERRAN_BATTLECRUISER, 0))),
                RuleId.GVF_BG_050 + ": " + events);
    }

    private static Stream<Arguments> heroesWithABonusOfTheirOwn() {
        return Stream.of(
                Arguments.of("The Norad II", Faction.MENGSK, 0, CatalogFixtures.TERRAN_BATTLECRUISER, 0, 1),
                Arguments.of("Jim Raynor", Faction.RAYNOR, 0, CatalogFixtures.TERRAN_VULTURE, 0, 2),
                Arguments.of("Fenix", Faction.ALDARIS, 1, CatalogFixtures.PROTOSS_DRAGOON, 0, 2),
                Arguments.of("Zeratul", Faction.TASSADAR, 0, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 1, 1),
                Arguments.of("Gantrithor", Faction.TASSADAR, 1, CatalogFixtures.PROTOSS_CARRIER, 0, 1));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("heroesWithABonusOfTheirOwn")
    void aFrontLineHeroAddsItsOwnBonusOnEitherSide(
            String name, Faction faction, int index, UnitDefId type, int attack, int health) {
        LeadershipCardId card = new LeadershipCardId(faction, Stage.II, index);
        assertEquals(name, CATALOG.leadershipCards().get(card).printedName());
        Fighter hero = new Fighter(faction, type, Optional.of(card), anyStandard(faction), Optional.empty());

        Event.SkirmishCardsRevealed asHeroes = revealed(resolve(skirmish(hero, hero, Extras.NONE)));
        Event.SkirmishCardsRevealed asOrdinary = revealed(resolve(skirmish(ordinary(hero), ordinary(hero), Extras.NONE)));

        assertEquals(asOrdinary.attacker().finalAttack() + attack, asHeroes.attacker().finalAttack());
        assertEquals(asOrdinary.attacker().finalHealth() + health, asHeroes.attacker().finalHealth());
        assertEquals(asOrdinary.defender().finalAttack() + attack, asHeroes.defender().finalAttack());
        assertEquals(asOrdinary.defender().finalHealth() + health, asHeroes.defender().finalHealth());
    }

    /** {@link RuleId#DEF_BW_060}: the guard token's +2 and the hero's +1 health don't add up. */
    @Test
    void aGuardTokenDoesNotAddToAHerosHealthBonus() {
        assertEquals(9, revealed(resolve(skirmish(KERRIGAN, NORAD, Extras.NONE))).defender().finalHealth());
        assertEquals(10, revealed(resolve(skirmish(KERRIGAN, NORAD, Extras.GUARD_TOKEN))).defender().finalHealth());
        assertEquals(10, revealed(resolve(skirmish(KERRIGAN, ordinary(NORAD), Extras.GUARD_TOKEN))).defender().finalHealth());
    }

    /** {@link RuleId#DEF_BW_060}: nor to a Combat card's; Zerg Combat 20 gives a Devourer +2 health of its own. */
    @Test
    void aGuardTokenDoesNotAddToACombatCardsHealthBonus() {
        Fighter devourer = new Fighter(
                Faction.KERRIGAN, CatalogFixtures.ZERG_DEVOURER, Optional.empty(),
                standard(Faction.KERRIGAN, "Zerg Combat 20"), Optional.empty());

        assertEquals(9, revealed(resolve(skirmish(NORAD, devourer, Extras.NONE))).defender().finalHealth());
        assertEquals(9, revealed(resolve(skirmish(NORAD, devourer, Extras.GUARD_TOKEN))).defender().finalHealth());
    }

    /**
     * Bug report 10: 6/6 on the card, +1 attack from his start of battle ability, +2 health of his
     * own. The Zergling's 6 attack doesn't reach his 8 health.
     */
    @Test
    void jimRaynorSurvivesTheZergling() {
        Fighter raynor = new Fighter(
                Faction.RAYNOR, CatalogFixtures.TERRAN_VULTURE, Optional.of(new LeadershipCardId(Faction.RAYNOR, Stage.II, 0)),
                standard(Faction.RAYNOR, "Terran Combat 7"), Optional.empty());
        Fighter zergling = zergling(standard(Faction.KERRIGAN, "Zerg Combat 3"));

        List<Event> events = resolve(skirmish(raynor, zergling, new Extras(
                ORDER, false, Optional.empty(), Optional.empty(), Optional.of(new Ability.GrantsBattleWideBonus(1, 0)))));

        assertEquals(7, revealed(events).attacker().finalAttack());
        assertEquals(8, revealed(events).attacker().finalHealth(), RuleId.HERO_BW_030.toString());
        assertEquals(6, revealed(events).defender().finalAttack());
        assertTrue(events.contains(new Event.UnitDestroyed(
                DEFENDER, new UnitId(DEFENDER, CatalogFixtures.ZERG_ZERGLING, 0), hit(new UnitId(ATTACKER, CatalogFixtures.TERRAN_VULTURE, 0), 7, 3))), events.toString());
        assertFalse(events.stream().anyMatch(
                        event -> event instanceof Event.UnitDestroyed lost
                                && lost.unit().equals(new UnitId(ATTACKER, CatalogFixtures.TERRAN_VULTURE, 0))), events.toString());
    }

    private static Fighter zergling(CardId standard) {
        return new Fighter(
                Faction.KERRIGAN, CatalogFixtures.ZERG_ZERGLING, Optional.empty(), standard, Optional.empty());
    }

    /**
     * {@link RuleId#BTL_BG_200}: Metabolic Boost asks whether the Zergling's attack is sufficient,
     * with every bonus counted: Flawless Attack Plan's +2 or a special order's +1 ({@link
     * RuleId#SPO_BG_080}).
     */
    @Test
    void metabolicBoostCountsEveryAttackBonus() {
        Fighter attacker = zergling(standard(Faction.KERRIGAN, "Zerg Combat 1")); // 4 attack, 5 health
        Fighter defender = new Fighter(
                Faction.RAYNOR, CatalogFixtures.TERRAN_MARINE, Optional.empty(), marineCardWithHealth(5), Optional.empty());
        Optional<CardId> boost = Optional.of(technology(Faction.KERRIGAN, "Metabolic Boost"));

        assertEquals(5, attackerHealth(attacker, defender,
                new Extras(ORDER, false, boost, Optional.empty(), Optional.empty())));
        assertEquals(7, attackerHealth(attacker, defender, new Extras(
                ORDER, false, boost, Optional.of(new Ability.GrantsBattleWideBonus(2, 0)), Optional.empty())));
        assertEquals(7, attackerHealth(attacker, defender,
                new Extras(SPECIAL_ORDER, false, boost, Optional.empty(), Optional.empty())));
    }

    private static int attackerHealth(Fighter attacker, Fighter defender, Extras extras) {
        return revealed(resolve(skirmish(attacker, defender, extras))).attacker().finalHealth();
    }

    private static CardId marineCardWithHealth(int health) {
        for (CardId id : CATALOG.factionCardPool().get(Faction.RAYNOR)) {
            if (CATALOG.cards().get(id) instanceof CardDef.CombatCard.Standard card && card.majorHealth() == health
                    && card.matchingUnits().matches(CATALOG.units().get(CatalogFixtures.TERRAN_MARINE), null)) {
                return id;
            }
        }
        throw new IllegalStateException("no such Marine card");
    }

    /** Optic Flare reduces the "final attack value to 0", the special order's +1 ({@link RuleId#SPO_BG_080}) included. */
    @Test
    void aSpecialOrdersBonusDoesNotSurviveOpticFlare() {
        Fighter medic = new Fighter(
                Faction.RAYNOR, CatalogFixtures.TERRAN_MEDIC, Optional.empty(), anyStandard(Faction.RAYNOR),
                Optional.of(technology(Faction.RAYNOR, "Optic Flare")));
        Fighter attacker = zergling(standard(Faction.KERRIGAN, "Zerg Combat 1"));

        assertEquals(0, revealed(resolve(skirmish(attacker, medic, new Extras(
                SPECIAL_ORDER, false, Optional.empty(), Optional.empty(), Optional.empty())))).attacker().finalAttack());
    }
}
