package engine.reduce.decider;

import static engine.UnitLossFixtures.cardEffect;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.Ability;
import engine.catalog.AbilityTiming;
import engine.catalog.CandidateScope;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.UnitDefId;
import engine.catalog.UnitIconSet;
import engine.catalog.UnitPredicate;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingBattleDecision.AbilityPause;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.Skirmish;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.KEY_BG_020}/{@code RuleId.KEY_BG_030}/{@code RuleId.KEY_BG_150} as {@code
 * docs/reference/Ambiguous_rules_HQ_revised.pdf} and the official FAQ settle them: a cloaked unit
 * withdraws from an ability used during its skirmish just as from an attack, such an ability never
 * triggers splash damage, and the defender withdraws first. Also {@code RuleId.KEY_BW_280}, whose
 * FAQ wording depends on cloaking too.
 */
class CardEffectWithdrawalTest {

    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    /** Three areas. */
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
    private static final PlanetId HOME = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

    private static final UnitId ZERGLING = new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId QUEEN = new UnitId(ATTACKER, CatalogFixtures.ZERG_QUEEN, 0);
    private static final UnitId SCOURGE = new UnitId(ATTACKER, CatalogFixtures.ZERG_SCOURGE, 0);
    private static final UnitId MARINE = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId MARINE_2 = new UnitId(DEFENDER, CatalogFixtures.TERRAN_MARINE, 1);
    private static final UnitId WRAITH = new UnitId(DEFENDER, CatalogFixtures.TERRAN_WRAITH, 0);

    private static final CardId BROODLING = new CardId(9501);
    private static final CardId FEEDBACK = new CardId(9502);
    private static final CardId CLOAK = new CardId(9503);
    private static final CardId WEAK = new CardId(9504);
    private static final CardId STRONG = new CardId(9505);
    private static final CardId SCOURGE_CARD = new CardId(9506);

    private static final Catalog CATALOG = catalog(
            reinforcement(BROODLING, UnitIconSet.of(CatalogFixtures.ZERG_QUEEN),
                    new Ability.SpawnBroodling(UnitIconSet.of(CatalogFixtures.TERRAN_MARINE))),
            reinforcement(FEEDBACK, UnitIconSet.any(), new Ability.ForcesOpponentToDestroyMatchingUnit(
                    new UnitPredicate.OfType(UnitType.GROUND), AbilityTiming.ON_CARDS_REVEALED,
                    CandidateScope.SKIRMISH)),
            reinforcement(CLOAK, UnitIconSet.any(), new Ability.GrantsCloaking(
                    UnitIconSet.of(CatalogFixtures.TERRAN_MARINE, CatalogFixtures.TERRAN_WRAITH))),
            standard(WEAK, 0), standard(STRONG, 9), standard(SCOURGE_CARD, 0, new Ability.Scourge()));
    private static final Engine ENGINE = new EngineImpl(CATALOG);

    private static CardDef reinforcement(CardId id, UnitIconSet icons, Ability ability) {
        return new CardDef.CombatCard.Reinforcement(
                id, "Test " + id, icons, true, "", TreePVector.singleton(ability));
    }

    /** Always {@code attack}/5. */
    private static CardDef standard(CardId id, int attack, Ability... abilities) {
        return new CardDef.CombatCard.Standard(
                id, "Test " + id, attack, 5, attack, 5, UnitIconSet.any(), "",
                TreePVector.from(List.of(abilities)));
    }

    private static Catalog catalog(CardDef... extra) {
        Catalog base = CatalogFixtures.m1Stub();
        Map<CardId, CardDef> cards = new HashMap<>(base.cards());
        for (CardDef card : extra) {
            cards.put(card.id(), card);
        }
        return new Catalog(
                cards, base.units(), base.planets(), base.buildings(), base.workers(), base.transports(),
                base.bases(), base.modules(), base.resourceCards(), base.permanentResources(), base.eventCards(),
                base.ordersPerRound(), base.factionCardPool(), base.eventDeckRemovalCounts(),
                base.specialVictoryObjectives(), base.factionSheets(), base.broodWarFactionSheets(),
                base.broodWarUnitOverlays(), base.installations(), base.leadershipCards(),
                base.guardTokenComponentLimit());
    }

    private static Skirmish.CardPlacement cards(CardId standard, CardId... reinforcement) {
        return new Skirmish.CardPlacement(
                Optional.of(standard), List.of(reinforcement).stream().findFirst(), false);
    }

    /** One skirmish left to resolve, both players with a base elsewhere. */
    private static GameStateBuilder battle(Skirmish skirmish) {
        GameStateBuilder builder = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(PlaytestFixtures.minimalPlayer(ATTACKER, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(DEFENDER, Faction.RAYNOR))
                .planet(PLANET, 3)
                .planet(HOME, 2)
                .base(new BaseId(ATTACKER, 0), HOME, 0)
                .base(new BaseId(DEFENDER, 0), HOME, 1)
                .unit(skirmish.attackerUnit(), PLANET, 0)
                .unit(skirmish.defenderUnit(), PLANET, 0)
                .order(ORDER, PLANET)
                .order(new OrderId(DEFENDER, OrderType.BUILD, false, 0), HOME)
                .stack(
                        new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, ORDER, PLANET, 0, ATTACKER, DEFENDER)
                                .withSkirmishes(TreePVector.singleton(skirmish)),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
        skirmish.supportingUnits().forEach(unit -> builder.unit(unit, PLANET, 0));
        return builder;
    }

    private static List<Event> decide(GameState state, Command command) {
        DecideOutcome outcome = Decider.decide(state, CATALOG, command);
        return assertInstanceOf(DecideOutcome.Decided.class, outcome, outcome::toString).events();
    }

    private static GameState play(GameState state, Command command) {
        return Applier.applyAll(state, decide(state, command));
    }

    private static Skirmish broodlingAgainstACloakedSupporter() {
        return new Skirmish(
                QUEEN, WRAITH, HashTreePSet.singleton(MARINE), cards(WEAK, BROODLING), cards(WEAK, CLOAK));
    }

    @Test
    void aCloakedUnitHitBySpawnBroodlingWithdrawsWithoutSplashDamage() {
        GameState asked = play(battle(broodlingAgainstACloakedSupporter()).build(), new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        List<Event> hit = decide(asked, new Command.ChooseEndOfDestroyUnitsCasualty(DEFENDER, ORDER, 0, MARINE));
        assertEquals(List.of(new Event.CloakWithdrawalAwaited(ORDER, 0, BattleSide.DEFENDER, MARINE,
                Optional.of(new AbilityPause(AbilityPause.Kind.SPAWN_BROODLING, BattleSide.ATTACKER, 0)))), hit);

        GameState owed = Applier.applyAll(asked, hit);
        List<Command> offered = ENGINE.legalCommands(owed, DEFENDER);
        assertTrue(offered.contains(new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 2)), offered::toString);
        assertTrue(offered.stream().noneMatch(Command.ChooseEndOfDestroyUnitsCasualty.class::isInstance), offered::toString);

        List<Event> withdrawn = decide(owed, new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 2));
        assertEquals(new Event.UnitMoved(MARINE, PLANET, 2), withdrawn.get(0));
        assertTrue(withdrawn.contains(new Event.SkirmishResolved(ORDER, 0)), withdrawn::toString);
        assertTrue(withdrawn.stream().noneMatch(Event.EndOfDestroyUnitsCasualtyAwaited.class::isInstance),
                "asked once only: " + withdrawn);
        assertTrue(withdrawn.stream().noneMatch(Event.SplashTriggerCredited.class::isInstance), withdrawn::toString);
        assertTrue(Applier.applyAll(owed, withdrawn).units().containsKey(MARINE));
    }

    @Test
    void decliningToWithdrawFromSpawnBroodlingLosesTheUnitToTheCard() {
        GameState asked = play(battle(broodlingAgainstACloakedSupporter()).build(), new Command.ResolveSkirmish(ATTACKER, ORDER, 0));
        GameState owed = play(asked, new Command.ChooseEndOfDestroyUnitsCasualty(DEFENDER, ORDER, 0, MARINE));

        List<Event> declined = decide(owed, new Command.DeclineCloakWithdrawal(DEFENDER, ORDER, 0));

        assertEquals(new Event.UnitDestroyed(DEFENDER, MARINE, cardEffect(ATTACKER, 9501)), declined.get(0));
        assertTrue(declined.stream().noneMatch(Event.SplashTriggerCredited.class::isInstance), declined::toString);
    }

    @Test
    void aCloakedUnitWithNowhereToGoDiesToSpawnBroodling() {
        GameState asked = play(
                battle(broodlingAgainstACloakedSupporter())
                        .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_MUTALISK, 0), PLANET, 1)
                        .unit(new UnitId(ATTACKER, CatalogFixtures.ZERG_ZERGLING, 5), PLANET, 2)
                        .build(),
                new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        List<Event> hit = decide(asked, new Command.ChooseEndOfDestroyUnitsCasualty(DEFENDER, ORDER, 0, MARINE));

        assertEquals(
                List.of(
                        new Event.CloakWithdrawalImpossible(ORDER, 0, BattleSide.DEFENDER, MARINE),
                        new Event.UnitDestroyed(DEFENDER, MARINE, cardEffect(ATTACKER, 9501))),
                hit.subList(0, 2));
    }

    /** A unit that withdrew from Feedback is out of the skirmish before the values are added up. */
    @Test
    void aCloakedSupporterWithdrawnFromFeedbackNoLongerAddsToTheAttack() {
        GameState asked = play(
                battle(new Skirmish(ZERGLING, WRAITH, HashTreePSet.singleton(MARINE), cards(WEAK, FEEDBACK), cards(WEAK, CLOAK)))
                        .build(),
                new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        List<Event> hit = decide(asked, new Command.ChooseForcedDestroyTarget(DEFENDER, ORDER, 0, MARINE));
        assertTrue(hit.stream().noneMatch(Event.SkirmishCardsRevealed.class::isInstance), hit::toString);

        List<Event> withdrawn = decide(
                Applier.applyAll(asked, hit), new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 2));
        Event.SkirmishCardsRevealed revealed = withdrawn.stream()
                .filter(Event.SkirmishCardsRevealed.class::isInstance).map(Event.SkirmishCardsRevealed.class::cast)
                .findFirst().orElseThrow();
        assertEquals(0, revealed.defender().finalAttack());
        assertTrue(withdrawn.contains(new Event.SkirmishResolved(ORDER, 0)), withdrawn::toString);
    }

    /** Official FAQ: "The cloaking unit withdraws following standard cloaking rules." */
    @Test
    void aCloakedFlyerWithdrawsFromTheScourgeCard() {
        GameState state = battle(new Skirmish(
                SCOURGE, WRAITH, HashTreePSet.empty(), cards(SCOURGE_CARD), cards(WEAK, CLOAK)))
                .broodWar(false)
                .build();

        List<Event> resolved = decide(state, new Command.ResolveSkirmish(ATTACKER, ORDER, 0));
        assertEquals(
                List.of(
                        new Event.UnitDestroyed(ATTACKER, SCOURGE, cardEffect(ATTACKER, 9506)),
                        new Event.CloakWithdrawalAwaited(ORDER, 0, BattleSide.DEFENDER, WRAITH,
                                Optional.of(new AbilityPause(AbilityPause.Kind.SCOURGE, BattleSide.ATTACKER, 0)))),
                resolved.subList(1, resolved.size()));

        List<Event> withdrawn = decide(
                Applier.applyAll(state, resolved), new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 1));
        assertTrue(withdrawn.contains(new Event.SkirmishResolved(ORDER, 0)), withdrawn::toString);
        assertTrue(withdrawn.stream().noneMatch(Event.UnitDestroyed.class::isInstance), withdrawn::toString);
    }

    /**
     * {@code RuleId.BTL_BG_110}/{@code RuleId.BTL_BG_190}: Spawn Broodling still works once the
     * supporting Queen it came from was destroyed in the same skirmish, and the answer to it is
     * accepted.
     */
    @Test
    void spawnBroodlingOutlivesTheQueenThatAllowedIt() {
        // A Valkyrie only attacks flyers, so it can hit the Queen but not the Zergling in front of it.
        UnitId valkyrie = new UnitId(DEFENDER, CatalogFixtures.TERRAN_VALKYRIE, 0);
        GameState state = battle(new Skirmish(
                ZERGLING, valkyrie, HashTreePSet.from(List.of(QUEEN, MARINE)), cards(WEAK, BROODLING), cards(STRONG)))
                .build();
        GameState queenGone = play(
                play(state, new Command.ResolveSkirmish(ATTACKER, ORDER, 0)),
                new Command.ChooseSkirmishTarget(ATTACKER, ORDER, 0, QUEEN));
        assertFalse(queenGone.units().containsKey(QUEEN));

        assertTrue(ENGINE.legalCommands(queenGone, DEFENDER)
                .contains(new Command.ChooseEndOfDestroyUnitsCasualty(DEFENDER, ORDER, 0, MARINE)));
        assertEquals(
                new Event.UnitDestroyed(DEFENDER, MARINE, cardEffect(ATTACKER, 9501)),
                decide(queenGone, new Command.ChooseEndOfDestroyUnitsCasualty(DEFENDER, ORDER, 0, MARINE)).get(0));
    }

    private static GameStateBuilder bothSidesMustWithdraw() {
        UnitId lurker = new UnitId(ATTACKER, CatalogFixtures.ZERG_LURKER, 0);
        return battle(new Skirmish(lurker, MARINE, HashTreePSet.empty(), cards(STRONG), cards(STRONG, CLOAK)));
    }

    @Test
    void theDefenderWithdrawsBeforeTheAttacker() {
        UnitId lurker = new UnitId(ATTACKER, CatalogFixtures.ZERG_LURKER, 0);
        GameState owed = play(bothSidesMustWithdraw().build(), new Command.ResolveSkirmish(ATTACKER, ORDER, 0));
        assertEquals(List.of(), ENGINE.legalCommands(owed, ATTACKER));
        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class,
                Decider.decide(owed, CATALOG, new Command.WithdrawCloakedUnit(ATTACKER, ORDER, 0, 2)));
        assertEquals(new Rejection.NotYourTurn(DEFENDER, ATTACKER, RuleId.KEY_BG_020), refused.rejection());

        GameState defenderStays = play(owed, new Command.DeclineCloakWithdrawal(DEFENDER, ORDER, 0));
        GameState settled = play(defenderStays, new Command.WithdrawCloakedUnit(ATTACKER, ORDER, 0, 2));

        assertEquals(new UnitLocation.InArea(PLANET, 2), settled.units().get(lurker).location());
        assertFalse(settled.units().containsKey(MARINE));
    }

    /** "If this leaves the attacker with no where to withdraw to, he is destroyed." Area 1 takes flyers only. */
    @Test
    void theAttackerIsDestroyedWhenTheDefenderTakesTheLastArea() {
        UnitId lurker = new UnitId(ATTACKER, CatalogFixtures.ZERG_LURKER, 0);
        GameState owed = play(bothSidesMustWithdraw().build(), new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        List<Event> withdrawn = decide(owed, new Command.WithdrawCloakedUnit(DEFENDER, ORDER, 0, 2));

        int reason = withdrawn.indexOf(new Event.CloakWithdrawalImpossible(ORDER, 0, BattleSide.ATTACKER, lurker));
        assertTrue(reason >= 0, withdrawn::toString);
        assertEquals(lurker, assertInstanceOf(Event.UnitDestroyed.class, withdrawn.get(reason + 1)).unit());
        assertTrue(withdrawn.contains(new Event.SkirmishResolved(ORDER, 0)), withdrawn::toString);
    }

    // -- RuleId.KEY_BW_280, official FAQ --

    private static boolean infestedTerranSacrificed(UnitId opposingFrontLine, PSet<UnitId> support, CardId... reinforcement) {
        UnitId infestedTerran = new UnitId(ATTACKER, CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        return decide(
                battle(new Skirmish(
                        infestedTerran, opposingFrontLine, support, cards(WEAK), cards(WEAK, reinforcement))).build(),
                new Command.ResolveSkirmish(ATTACKER, ORDER, 0)).stream()
                .anyMatch(event -> event instanceof Event.UnitDestroyed destroyed && destroyed.unit().equals(infestedTerran));
    }

    @Test
    void sacrificeCountsTheSupportingUnitsItCanAttack() {
        assertTrue(infestedTerranSacrificed(MARINE, HashTreePSet.empty()));
        assertFalse(infestedTerranSacrificed(WRAITH, HashTreePSet.empty()));
        assertTrue(infestedTerranSacrificed(WRAITH, HashTreePSet.singleton(MARINE)));
    }

    @Test
    void sacrificeIsIgnoredAgainstCloakedUnitsWithoutADetector() {
        assertFalse(infestedTerranSacrificed(MARINE, HashTreePSet.empty(), CLOAK));
        assertFalse(infestedTerranSacrificed(WRAITH, HashTreePSet.singleton(MARINE), CLOAK));
    }

    /** Only the front-line unit's own Sacrifice counts: a supporting Scourge doesn't take a Zergling with it. */
    @Test
    void aSupportingUnitsSacrificeDoesNotDestroyTheFrontLineUnit() {
        List<Event> resolved = decide(
                battle(new Skirmish(ZERGLING, MARINE, HashTreePSet.singleton(SCOURGE), cards(WEAK), cards(WEAK))).build(),
                new Command.ResolveSkirmish(ATTACKER, ORDER, 0));

        assertTrue(resolved.stream().noneMatch(Event.UnitDestroyed.class::isInstance), resolved::toString);
    }
}
