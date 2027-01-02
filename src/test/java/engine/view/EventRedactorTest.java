package engine.view;

import static engine.UnitLossFixtures.givenUp;
import static org.junit.jupiter.api.Assertions.assertEquals;

import engine.catalog.Ability;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.PlanetDefId;
import engine.catalog.UnitDefId;
import engine.event.Event;
import engine.state.BaseId;
import engine.state.BattleOutcome;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildStep;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.GameStateFixtures;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.Rng;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.catalog.Side;
import engine.state.TransportId;
import engine.state.UnitId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.PLAN_BG_060}: a face-down ({@code RuleId.PLAN_BG_030}) order's type is redacted
 * uniformly for every viewer, including its own owner (docs/architecture.md §6) — {@code
 * EventRedactor} never branches on {@code viewer} for {@code OrderPlaced}.
 */
class EventRedactorTest {

    private static final Event.OrderPlaced ORDER_PLACED = new Event.OrderPlaced(
            new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER);

    @Test
    void aNonOwnerSeesOnlyTheOwnerAndStackPosition() {
        RedactedEvent redacted = EventRedactor.redact(ORDER_PLACED, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.OrderPlaced(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER),
                redacted);
    }

    @Test
    void theOwnerAlsoSeesOnlyTheOwnerAndStackPositionNeverTheType() {
        RedactedEvent redacted = EventRedactor.redact(ORDER_PLACED, GameStateFixtures.KERRIGAN);

        assertEquals(
                new RedactedEvent.OrderPlaced(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER),
                redacted);
    }

    /**
     * {@code RuleId.EXEC_BG_030}: unlike a face-down {@code OrderPlaced}, revealing an order
     * exposes it — every viewer, owner included, sees the real type. Public even if the order goes
     * on to be discarded via the voluntary Event-card option rather than genuinely executed
     * ({@code EXEC-BG-050}'s "instead of executing a <em>revealed</em> order's ability").
     */
    @Test
    void revealingAnOrderExposesItsTypeToEveryViewer() {
        Event.OrderRevealed revealed = new Event.OrderRevealed(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER);

        RedactedEvent forNonOwner = EventRedactor.redact(revealed, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(revealed, GameStateFixtures.KERRIGAN);

        RedactedEvent.OrderRevealed expected = new RedactedEvent.OrderRevealed(
                GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, false);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.SPO_BG_040} (M10.4): a special (gold) order's own {@code special} flag becomes
     * public on reveal too — every viewer, the same treatment {@code type} already gets.
     */
    @Test
    void revealingASpecialOrderExposesItsSpecialFlagToEveryViewer() {
        Event.OrderRevealed revealed = new Event.OrderRevealed(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, true, 0), GameStateFixtures.PRIDEWATER);

        RedactedEvent forNonOwner = EventRedactor.redact(revealed, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(revealed, GameStateFixtures.KERRIGAN);

        RedactedEvent.OrderRevealed expected = new RedactedEvent.OrderRevealed(
                GameStateFixtures.KERRIGAN, OrderType.BUILD, GameStateFixtures.PRIDEWATER, true);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.EXEC_BG_030}: an order's token returning to the play area is public for every
     * viewer — the type itself was already made public by the preceding
     * {@code RedactedEvent.OrderRevealed}, so this doesn't restate it.
     */
    @Test
    void orderReturnedExposesOwnerAndPlanetToEveryViewer() {
        Event.OrderReturned returned = new Event.OrderReturned(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER);

        RedactedEvent forNonOwner = EventRedactor.redact(returned, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(returned, GameStateFixtures.KERRIGAN);

        RedactedEvent.OrderReturned expected =
                new RedactedEvent.OrderReturned(GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER, false);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.EXEC_BG_010}: whose turn it is to execute first is always public. */
    @Test
    void executionPhaseBeganIsFullyVisibleToEveryViewer() {
        Event.ExecutionPhaseBegan began = new Event.ExecutionPhaseBegan(GameStateFixtures.KERRIGAN);

        RedactedEvent forNonFirstPlayer = EventRedactor.redact(began, GameStateFixtures.RAYNOR);
        RedactedEvent forFirstPlayer = EventRedactor.redact(began, GameStateFixtures.KERRIGAN);

        RedactedEvent.ExecutionPhaseBegan expected =
                new RedactedEvent.ExecutionPhaseBegan(GameStateFixtures.KERRIGAN);
        assertEquals(expected, forNonFirstPlayer);
        assertEquals(expected, forFirstPlayer);
    }

    /** {@code RuleId.EXEC_BG_010}/{@code RuleId.EXEC_BG_080}: whose turn is next is always public. */
    @Test
    void executionTurnAdvancedIsFullyVisibleToEveryViewer() {
        Event.ExecutionTurnAdvanced advanced = new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR);

        RedactedEvent forNonNextPlayer = EventRedactor.redact(advanced, GameStateFixtures.KERRIGAN);
        RedactedEvent forNextPlayer = EventRedactor.redact(advanced, GameStateFixtures.RAYNOR);

        RedactedEvent.ExecutionTurnAdvanced expected =
                new RedactedEvent.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR);
        assertEquals(expected, forNonNextPlayer);
        assertEquals(expected, forNextPlayer);
    }

    /**
     * {@code RuleId.EXEC_BG_060}: a drawn Event card's identity is opaque to every viewer,
     * including the drawer. Whether an order was forfeited to draw it is a separate,
     * already-public fact carried by {@code RedactedEvent.OrderRevealed}/{@code OrderReturned}
     * when present, not this event's concern.
     */
    @Test
    void eventCardDrawnIsOpaqueToEveryViewerIncludingTheDrawer() {
        Event.EventCardDrawn drawn = new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(0));

        RedactedEvent forNonDrawer = EventRedactor.redact(drawn, GameStateFixtures.RAYNOR);
        RedactedEvent forDrawer = EventRedactor.redact(drawn, GameStateFixtures.KERRIGAN);

        RedactedEvent.EventCardDrawn expected = new RedactedEvent.EventCardDrawn(GameStateFixtures.KERRIGAN);
        assertEquals(expected, forNonDrawer);
        assertEquals(expected, forDrawer);
    }

    /** {@code RuleId.BLD_BG_020}: committing to a Build order and starting it is always public. */
    @Test
    void buildingStartedIsFullyVisibleToEveryViewer() {
        Event.BuildingStarted started = new Event.BuildingStarted(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), GameStateFixtures.PRIDEWATER, BuildStep.UNITS);

        RedactedEvent forNonOwner = EventRedactor.redact(started, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(started, GameStateFixtures.KERRIGAN);

        RedactedEvent.BuildingStarted expected = new RedactedEvent.BuildingStarted(
                GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER, BuildStep.UNITS);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.BLD_BG_030}: the open Build order's sub-step cursor advancing is always public. */
    @Test
    void buildStepAdvancedIsFullyVisibleToEveryViewer() {
        Event.BuildStepAdvanced advanced = new Event.BuildStepAdvanced(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.BUILD, false, 0), BuildStep.UPGRADES);

        RedactedEvent forNonOwner = EventRedactor.redact(advanced, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(advanced, GameStateFixtures.KERRIGAN);

        RedactedEvent.BuildStepAdvanced expected =
                new RedactedEvent.BuildStepAdvanced(GameStateFixtures.KERRIGAN, BuildStep.UPGRADES);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.MOB_BG_010}/{@code MOB_BG_020} (M7.1): committing to a Mobilize order is always public. */
    @Test
    void mobilizationStartedIsFullyVisibleToEveryViewer() {
        Event.MobilizationStarted started = new Event.MobilizationStarted(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.PRIDEWATER);

        RedactedEvent forNonOwner = EventRedactor.redact(started, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(started, GameStateFixtures.KERRIGAN);

        RedactedEvent.MobilizationStarted expected = new RedactedEvent.MobilizationStarted(
                GameStateFixtures.KERRIGAN, GameStateFixtures.PRIDEWATER);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.CORE_BG_040}/{@code RuleId.MOB_BG_030} (M7.1): a unit's new location is always public. */
    @Test
    void unitMovedIsFullyVisibleToEveryViewer() {
        Event.UnitMoved moved = new Event.UnitMoved(new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 0), GameStateFixtures.PRIDEWATER, 1);

        RedactedEvent forNonOwner = EventRedactor.redact(moved, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(moved, GameStateFixtures.KERRIGAN);

        RedactedEvent.UnitMoved expected = new RedactedEvent.UnitMoved(
                new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 0), GameStateFixtures.PRIDEWATER, 1,
                false, java.util.Optional.empty());
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.MOD_BW_130} (BW7.2): {@code usedAssistModuleForAttack} is a public capability
     * use, passed through verbatim just like the rest of {@link Event.UnitMoved}.
     */
    @Test
    void unitMovedUsedAssistModuleForAttackIsPassedThroughVerbatim() {
        Event.UnitMoved moved = new Event.UnitMoved(
                new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_queen"), 0), GameStateFixtures.PRIDEWATER, 1, true);

        RedactedEvent forNonOwner = EventRedactor.redact(moved, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(moved, GameStateFixtures.KERRIGAN);

        RedactedEvent.UnitMoved expected = new RedactedEvent.UnitMoved(
                new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_queen"), 0), GameStateFixtures.PRIDEWATER, 1,
                true, java.util.Optional.empty());
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.MOD_BW_140} (BW7.3): {@code offensiveModuleTransportUsed} is a public capability
     * fact, passed through verbatim just like the rest of {@link Event.UnitMoved}.
     */
    @Test
    void unitMovedOffensiveModuleTransportUsedIsPassedThroughVerbatim() {
        engine.state.TransportId transport = new engine.state.TransportId(GameStateFixtures.KERRIGAN, 0);
        Event.UnitMoved moved = new Event.UnitMoved(
                new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 0), GameStateFixtures.PRIDEWATER, 1,
                false, java.util.Optional.of(transport));

        RedactedEvent forNonOwner = EventRedactor.redact(moved, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(moved, GameStateFixtures.KERRIGAN);

        RedactedEvent.UnitMoved expected = new RedactedEvent.UnitMoved(
                new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 0), GameStateFixtures.PRIDEWATER, 1,
                false, java.util.Optional.of(transport));
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.MOB_BG_010}/{@code MOB_BG_060}/{@code BTL_BG_020} (M8.2): a battle beginning is always public. */
    @Test
    void orderTokenPlacedInBattleIsFullyVisibleToEveryViewer() {
        Event.OrderTokenPlacedInBattle started = new Event.OrderTokenPlacedInBattle(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.PRIDEWATER,
                0, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR);

        RedactedEvent forNonOwner = EventRedactor.redact(started, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(started, GameStateFixtures.KERRIGAN);

        RedactedEvent.OrderTokenPlacedInBattle expected = new RedactedEvent.OrderTokenPlacedInBattle(
                GameStateFixtures.PRIDEWATER, 0, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.BTL_BG_010} (M8.2): which battle step is now open is always public. */
    @Test
    void battleStepAdvancedIsFullyVisibleToEveryViewer() {
        Event.BattleStepAdvanced advanced = new Event.BattleStepAdvanced(BattleStep.DRAW_COMBAT_CARDS);

        RedactedEvent forNonOwner = EventRedactor.redact(advanced, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(advanced, GameStateFixtures.KERRIGAN);

        RedactedEvent.BattleStepAdvanced expected = new RedactedEvent.BattleStepAdvanced(BattleStep.DRAW_COMBAT_CARDS);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RCH_BG_080} (M8.2): {@code hand} is visible only to the
     * drawing player himself; {@code combatCardDrawPileSize} is public to every viewer uniformly —
     * identity is never exposed for the pile, even to its own owner (post-M8.7 fix, see {@code
     * PlayerView}'s Javadoc) — and {@code discardPile} stays public for every viewer, being
     * face-up ({@code BTL-BG-230}).
     */
    @Test
    void combatCardsDrawnHidesHandAndDrawPileIdentityButExposesPileSizeToEveryone() {
        CardId inHand = new CardId(101);
        CardId inDrawPile = new CardId(102);
        CardId inDiscardPile = new CardId(103);
        Event.CombatCardsDrawn drawn = new Event.CombatCardsDrawn(
                GameStateFixtures.KERRIGAN,
                HashTreePSet.singleton(inHand),
                TreePVector.singleton(inDrawPile),
                HashTreePSet.singleton(inDiscardPile),
                Rng.seeded(0));

        RedactedEvent forOwner = EventRedactor.redact(drawn, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(drawn, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.CombatCardsDrawn(
                        GameStateFixtures.KERRIGAN, HashTreePSet.singleton(inHand), 1,
                        HashTreePSet.singleton(inDiscardPile)),
                forOwner);
        assertEquals(
                new RedactedEvent.CombatCardsDrawn(
                        GameStateFixtures.KERRIGAN, HashTreePSet.empty(), 1,
                        HashTreePSet.singleton(inDiscardPile)),
                forNonOwner);
    }

    /**
     * {@code RuleId.SPO_BG_110} (M10.4): {@code TechnologyCardMovedToHand}'s own {@code hand}
     * follows {@code CombatCardsDrawn}'s own treatment — full identity for {@code owner}, empty for
     * every other viewer — while {@code combatCardDrawPileSize} stays an opaque count for everyone.
     */
    @Test
    void technologyCardMovedToHandHidesHandIdentityButExposesDrawPileSizeToEveryone() {
        CardId moved = new CardId(900);
        CardId remaining = new CardId(901);
        Event.TechnologyCardMovedToHand event = new Event.TechnologyCardMovedToHand(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.RESEARCH, true, 0), GameStateFixtures.KERRIGAN,
                moved, TreePVector.singleton(remaining), HashTreePSet.singleton(moved));

        RedactedEvent forOwner = EventRedactor.redact(event, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(event, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.TechnologyCardMovedToHand(
                        GameStateFixtures.KERRIGAN, HashTreePSet.singleton(moved), 1),
                forOwner);
        assertEquals(
                new RedactedEvent.TechnologyCardMovedToHand(GameStateFixtures.KERRIGAN, HashTreePSet.empty(), 1),
                forNonOwner);
    }

    /** {@code RuleId.BTL_BG_260}…{@code 290} (M8.6): a battle's classified outcome is always public. */
    @Test
    void battleOutcomeDeterminedIsFullyVisibleToEveryViewer() {
        Event.BattleOutcomeDetermined determined = new Event.BattleOutcomeDetermined(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), BattleOutcome.ATTACKER_WINS);

        RedactedEvent forNonOwner = EventRedactor.redact(determined, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(determined, GameStateFixtures.KERRIGAN);

        RedactedEvent.BattleOutcomeDetermined expected =
                new RedactedEvent.BattleOutcomeDetermined(BattleOutcome.ATTACKER_WINS);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290} (M8.6): whose turn it is to retreat is always public. */
    @Test
    void retreatPendingIsFullyVisibleToEveryViewer() {
        Event.RetreatPending pending = new Event.RetreatPending(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), BattleSide.ATTACKER, 2);

        RedactedEvent forNonOwner = EventRedactor.redact(pending, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(pending, GameStateFixtures.KERRIGAN);

        RedactedEvent.RetreatPending expected = new RedactedEvent.RetreatPending(BattleSide.ATTACKER, 2);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310}: who must destroy excess units is always public. */
    @Test
    void excessUnitLossPendingIsFullyVisibleToEveryViewer() {
        Event.ExcessUnitLossPending pending = new Event.ExcessUnitLossPending(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), BattleSide.ATTACKER, 2);

        RedactedEvent forNonOwner = EventRedactor.redact(pending, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(pending, GameStateFixtures.KERRIGAN);

        RedactedEvent.ExcessUnitLossPending expected = new RedactedEvent.ExcessUnitLossPending(BattleSide.ATTACKER, 2);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.BTL_BG_320} (M8.6): a battle concluding is always public. */
    @Test
    void battleConcludedIsFullyVisibleToEveryViewer() {
        Event.BattleConcluded concluded = new Event.BattleConcluded(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0),
                GameStateFixtures.PRIDEWATER, 0, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR);

        RedactedEvent forNonOwner = EventRedactor.redact(concluded, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(concluded, GameStateFixtures.KERRIGAN);

        RedactedEvent.BattleConcluded expected = new RedactedEvent.BattleConcluded(
                GameStateFixtures.PRIDEWATER, 0, GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.CBT_BG_040} (M8.3): a front-line pairing is always public. */
    @Test
    void skirmishPairedIsFullyVisibleToEveryViewer() {
        UnitId attackerUnit = new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 0);
        UnitId defenderUnit = new UnitId(GameStateFixtures.RAYNOR, new UnitDefId("terran_marine"), 0);
        Event.SkirmishPaired paired = new Event.SkirmishPaired(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), attackerUnit, defenderUnit);

        RedactedEvent forNonOwner = EventRedactor.redact(paired, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(paired, GameStateFixtures.KERRIGAN);

        RedactedEvent.SkirmishPaired expected = new RedactedEvent.SkirmishPaired(attackerUnit, defenderUnit);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.CBT_BG_040} (M8.3): undoing a pairing is just as public as making one. */
    @Test
    void skirmishUnpairedIsFullyVisibleToEveryViewer() {
        Event.SkirmishUnpaired unpaired = new Event.SkirmishUnpaired(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), 0);

        RedactedEvent forNonOwner = EventRedactor.redact(unpaired, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(unpaired, GameStateFixtures.KERRIGAN);

        RedactedEvent.SkirmishUnpaired expected = new RedactedEvent.SkirmishUnpaired(0);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.BTL_BG_060} (M8.3): whose turn it is to assign support is always public. */
    @Test
    void battleSideAwaitedIsFullyVisibleToEveryViewer() {
        Event.BattleSideAwaited awaited = new Event.BattleSideAwaited(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), BattleSide.DEFENDER);

        RedactedEvent forNonOwner = EventRedactor.redact(awaited, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(awaited, GameStateFixtures.KERRIGAN);

        RedactedEvent.BattleSideAwaited expected = new RedactedEvent.BattleSideAwaited(BattleSide.DEFENDER);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** (M11.1): an Event card leaving a player's play area is always public. */
    @Test
    void eventCardDiscardedFromPlayAreaIsFullyVisibleToEveryViewer() {
        EventCardId card = new EventCardId(9610);
        Event.EventCardDiscardedFromPlayArea discarded =
                new Event.EventCardDiscardedFromPlayArea(GameStateFixtures.KERRIGAN, card);

        RedactedEvent forNonOwner = EventRedactor.redact(discarded, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(discarded, GameStateFixtures.KERRIGAN);

        RedactedEvent.EventCardDiscardedFromPlayArea expected =
                new RedactedEvent.EventCardDiscardedFromPlayArea(GameStateFixtures.KERRIGAN, card);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** (M11.1, Flawless Defense/Attack Plan): a whole-battle bonus grant is always public. */
    @Test
    void battleWideBonusGrantedIsFullyVisibleToEveryViewer() {
        EventCardId card = new EventCardId(9611);
        Event.BattleWideBonusGranted granted = new Event.BattleWideBonusGranted(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), BattleSide.ATTACKER, card,
                new Ability.GrantsBattleWideBonus(0, 2));

        RedactedEvent forNonOwner = EventRedactor.redact(granted, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(granted, GameStateFixtures.KERRIGAN);

        RedactedEvent.BattleWideBonusGranted expected = new RedactedEvent.BattleWideBonusGranted(
                BattleSide.ATTACKER, card, new Ability.GrantsBattleWideBonus(0, 2));
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** (M11.1, Advanced Reconnaissance): which side is now constrained is always public. */
    @Test
    void cardPlayConstraintImposedIsFullyVisibleToEveryViewer() {
        EventCardId card = new EventCardId(9612);
        Event.CardPlayConstraintImposed imposed = new Event.CardPlayConstraintImposed(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), BattleSide.DEFENDER, card);

        RedactedEvent forNonOwner = EventRedactor.redact(imposed, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(imposed, GameStateFixtures.KERRIGAN);

        RedactedEvent.CardPlayConstraintImposed expected =
                new RedactedEvent.CardPlayConstraintImposed(BattleSide.DEFENDER, card);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090} (M8.3): a support assignment is always public. */
    @Test
    void supportAssignedIsFullyVisibleToEveryViewer() {
        UnitId supportingUnit = new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 1);
        Event.SupportAssigned assigned = new Event.SupportAssigned(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), supportingUnit, 0);

        RedactedEvent forNonOwner = EventRedactor.redact(assigned, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(assigned, GameStateFixtures.KERRIGAN);

        RedactedEvent.SupportAssigned expected = new RedactedEvent.SupportAssigned(supportingUnit, 0);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.CBT_BG_090} (M8.3): undoing a support assignment is just as public as making one. */
    @Test
    void supportUnassignedIsFullyVisibleToEveryViewer() {
        UnitId supportingUnit = new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 1);
        Event.SupportUnassigned unassigned = new Event.SupportUnassigned(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), supportingUnit, 0);

        RedactedEvent forNonOwner = EventRedactor.redact(unassigned, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(unassigned, GameStateFixtures.KERRIGAN);

        RedactedEvent.SupportUnassigned expected = new RedactedEvent.SupportUnassigned(supportingUnit, 0);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070} (M8.4): a placed standard card's
     * identity survives redaction only for the viewer who is {@code player} himself — Step 6's
     * first genuinely hidden battle fact.
     */
    @Test
    void standardCardPlacedHidesTheCardFromEveryoneButItsOwner() {
        CardId card = new CardId(201);
        Event.StandardCardPlaced placed = new Event.StandardCardPlaced(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, card, false);

        RedactedEvent forOwner = EventRedactor.redact(placed, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(placed, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.StandardCardPlaced(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.of(card), false),
                forOwner);
        assertEquals(
                new RedactedEvent.StandardCardPlaced(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.empty(), false),
                forNonOwner);
    }

    /**
     * (M11.1, Advanced Reconnaissance): {@code faceUp = true} reveals the card to every viewer, not
     * just its own owner — the one exception to {@link
     * #standardCardPlacedHidesTheCardFromEveryoneButItsOwner}'s ordinary hidden treatment. The
     * redacted {@code faceUp} field itself (post-M11.6 gap-fix) is also {@code true} for both
     * viewers — including the owner, who otherwise has no way to tell "still secret" from "already
     * known to my opponent" purely from {@code card} being populated.
     */
    @Test
    void standardCardPlacedRevealsTheCardToEveryoneWhenFaceUp() {
        CardId card = new CardId(206);
        Event.StandardCardPlaced placed = new Event.StandardCardPlaced(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, card, true);

        RedactedEvent forOwner = EventRedactor.redact(placed, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(placed, GameStateFixtures.RAYNOR);

        RedactedEvent expected = new RedactedEvent.StandardCardPlaced(
                GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.of(card), true);
        assertEquals(expected, forOwner);
        assertEquals(expected, forNonOwner);
    }

    /** {@code RuleId.CBT_BG_130} (M8.4): same hidden treatment as {@code StandardCardPlaced}. */
    @Test
    void reinforcementCardPlacedHidesTheCardFromEveryoneButItsOwner() {
        CardId card = new CardId(202);
        Event.ReinforcementCardPlaced placed = new Event.ReinforcementCardPlaced(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, card, false);

        RedactedEvent forOwner = EventRedactor.redact(placed, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(placed, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.ReinforcementCardPlaced(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.of(card), false),
                forOwner);
        assertEquals(
                new RedactedEvent.ReinforcementCardPlaced(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.empty(), false),
                forNonOwner);
    }

    /** Mirrors {@link #standardCardPlacedRevealsTheCardToEveryoneWhenFaceUp} for {@code ReinforcementCardPlaced}. */
    @Test
    void reinforcementCardPlacedRevealsTheCardToEveryoneWhenFaceUp() {
        CardId card = new CardId(207);
        Event.ReinforcementCardPlaced placed = new Event.ReinforcementCardPlaced(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, card, true);

        RedactedEvent forOwner = EventRedactor.redact(placed, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(placed, GameStateFixtures.RAYNOR);

        RedactedEvent expected = new RedactedEvent.ReinforcementCardPlaced(
                GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.of(card), true);
        assertEquals(expected, forOwner);
        assertEquals(expected, forNonOwner);
    }

    /**
     * (M11.2, Adaptive Strategy): {@code chosen} gets {@code StandardCardPlaced}'s own owner-only
     * hidden treatment, not {@code CombatCardPlacedFromDeck}'s blind-draw one — mirrors {@link
     * #standardCardPlacedHidesTheCardFromEveryoneButItsOwner}.
     */
    @Test
    void adaptiveStrategyCardChosenHidesTheCardFromEveryoneButItsOwner() {
        CardId chosen = new CardId(208);
        CardId discarded = new CardId(209);
        Event.AdaptiveStrategyCardChosen event = new Event.AdaptiveStrategyCardChosen(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, chosen, discarded, false);

        RedactedEvent forOwner = EventRedactor.redact(event, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(event, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.AdaptiveStrategyCardChosen(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.of(chosen),
                        java.util.Optional.of(discarded), false),
                forOwner);
        assertEquals(
                new RedactedEvent.AdaptiveStrategyCardChosen(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.empty(),
                        java.util.Optional.of(discarded), false),
                forNonOwner);
    }

    /** Mirrors {@link #standardCardPlacedRevealsTheCardToEveryoneWhenFaceUp} for {@code AdaptiveStrategyCardChosen}. */
    @Test
    void adaptiveStrategyCardChosenRevealsTheCardToEveryoneWhenFaceUp() {
        CardId chosen = new CardId(210);
        CardId discarded = new CardId(211);
        Event.AdaptiveStrategyCardChosen event = new Event.AdaptiveStrategyCardChosen(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, chosen, discarded, true);

        RedactedEvent forOwner = EventRedactor.redact(event, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(event, GameStateFixtures.RAYNOR);

        RedactedEvent expected = new RedactedEvent.AdaptiveStrategyCardChosen(
                GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.of(chosen),
                java.util.Optional.of(discarded), true);
        assertEquals(expected, forOwner);
        assertEquals(expected, forNonOwner);
    }

    /** {@code RuleId.BTL_BG_070} (M8.4): a card returning to a private hand is just as hidden as it was while placed. */
    @Test
    void combatCardUnplacedHidesTheCardFromEveryoneButItsOwner() {
        CardId card = new CardId(203);
        Event.CombatCardUnplaced unplaced = new Event.CombatCardUnplaced(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, engine.state.CombatCardSlot.STANDARD, card);

        RedactedEvent forOwner = EventRedactor.redact(unplaced, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(unplaced, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.CombatCardUnplaced(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, engine.state.CombatCardSlot.STANDARD,
                        java.util.Optional.of(card)),
                forOwner);
        assertEquals(
                new RedactedEvent.CombatCardUnplaced(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, engine.state.CombatCardSlot.STANDARD,
                        java.util.Optional.empty()),
                forNonOwner);
    }

    /** {@code RuleId.BTL_BG_080}: nobody saw the card, so its return names it to nobody. */
    @Test
    void combatCardReturnedToDeckNeverNamesTheCard() {
        Event.CombatCardReturnedToDeck returned = new Event.CombatCardReturnedToDeck(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, new CardId(204));
        RedactedEvent expected =
                new RedactedEvent.CombatCardReturnedToDeck(GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0);

        assertEquals(expected, EventRedactor.redact(returned, GameStateFixtures.KERRIGAN));
        assertEquals(expected, EventRedactor.redact(returned, GameStateFixtures.RAYNOR));
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120} (M8.4): {@code standardCard} is hidden
     * from every viewer, including its own drawer — {@code BTL-BG-080}'s deck-play is a blind draw
     * he never saw, unlike a {@code StandardCardPlaced} card he chose himself; {@code
     * combatCardDrawPileSize} is public to every viewer uniformly (post-M8.7 fix); {@code
     * discardPile} stays verbatim for every viewer, being face-up ({@code BTL-BG-230}).
     */
    @Test
    void combatCardPlacedFromDeckHidesTheStandardCardEvenFromItsOwnDrawer() {
        CardId standardCard = new CardId(204);
        CardId discarded = new CardId(205);
        Event.CombatCardPlacedFromDeck placed = new Event.CombatCardPlacedFromDeck(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, standardCard, TreePVector.empty(), HashTreePSet.singleton(discarded),
                Rng.seeded(0), false);

        RedactedEvent forOwner = EventRedactor.redact(placed, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(placed, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.CombatCardPlacedFromDeck(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.empty(),
                        0, HashTreePSet.singleton(discarded)),
                forOwner);
        assertEquals(
                new RedactedEvent.CombatCardPlacedFromDeck(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.empty(),
                        0, HashTreePSet.singleton(discarded)),
                forNonOwner);
    }

    /**
     * {@code RuleId.BTL_BG_080}: when a battle-wide effect forces this side's cards face-up (e.g.
     * an Advanced Reconnaissance-style ability), {@code faceUp} overrides the blind-draw default
     * for every viewer, including the drawer.
     */
    @Test
    void combatCardPlacedFromDeckRevealsTheStandardCardToEveryViewerWhenForcedFaceUp() {
        CardId standardCard = new CardId(204);
        CardId discarded = new CardId(205);
        Event.CombatCardPlacedFromDeck placed = new Event.CombatCardPlacedFromDeck(
                new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 0), GameStateFixtures.KERRIGAN,
                BattleSide.ATTACKER, 0, standardCard, TreePVector.empty(), HashTreePSet.singleton(discarded),
                Rng.seeded(0), true);

        RedactedEvent forOwner = EventRedactor.redact(placed, GameStateFixtures.KERRIGAN);
        RedactedEvent forNonOwner = EventRedactor.redact(placed, GameStateFixtures.RAYNOR);

        assertEquals(
                new RedactedEvent.CombatCardPlacedFromDeck(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.of(standardCard),
                        0, HashTreePSet.singleton(discarded)),
                forOwner);
        assertEquals(
                new RedactedEvent.CombatCardPlacedFromDeck(
                        GameStateFixtures.KERRIGAN, BattleSide.ATTACKER, 0, java.util.Optional.of(standardCard),
                        0, HashTreePSet.singleton(discarded)),
                forNonOwner);
    }

    /** {@code RuleId.UNIT_BG_070}: voluntarily destroying a unit is a physical act, visible to every viewer. */
    @Test
    void unitDestroyedIsFullyVisibleToEveryViewer() {
        Event.UnitDestroyed destroyed =
                new Event.UnitDestroyed(GameStateFixtures.KERRIGAN, new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 0), givenUp(false));

        RedactedEvent forNonOwner = EventRedactor.redact(destroyed, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(destroyed, GameStateFixtures.KERRIGAN);

        RedactedEvent.UnitDestroyed expected = new RedactedEvent.UnitDestroyed(
                GameStateFixtures.KERRIGAN, new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 0), givenUp(false));
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.UNIT_BG_070}: voluntarily destroying a base is a physical act, visible to every viewer. */
    @Test
    void baseDestroyedIsFullyVisibleToEveryViewer() {
        Event.BaseDestroyed destroyed =
                new Event.BaseDestroyed(GameStateFixtures.KERRIGAN, new BaseId(GameStateFixtures.KERRIGAN, 0));

        RedactedEvent forNonOwner = EventRedactor.redact(destroyed, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(destroyed, GameStateFixtures.KERRIGAN);

        RedactedEvent.BaseDestroyed expected =
                new RedactedEvent.BaseDestroyed(GameStateFixtures.KERRIGAN, new BaseId(GameStateFixtures.KERRIGAN, 0));
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.UNIT_BG_070}: voluntarily destroying a transport is a physical act, visible to every viewer. */
    @Test
    void transportDestroyedIsFullyVisibleToEveryViewer() {
        Event.TransportDestroyed destroyed =
                new Event.TransportDestroyed(GameStateFixtures.KERRIGAN, new TransportId(GameStateFixtures.KERRIGAN, 0));

        RedactedEvent forNonOwner = EventRedactor.redact(destroyed, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(destroyed, GameStateFixtures.KERRIGAN);

        RedactedEvent.TransportDestroyed expected = new RedactedEvent.TransportDestroyed(
                GameStateFixtures.KERRIGAN, new TransportId(GameStateFixtures.KERRIGAN, 0));
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.REGR_BG_140}: the first event whose redaction genuinely depends on who's
     * asking — full card identities for the owner himself, empty for every other viewer.
     */
    @Test
    void eventCardsRevealedToOwnerIsFullOnlyForTheOwnerHimself() {
        Event.EventCardsRevealedToOwner revealed = new Event.EventCardsRevealedToOwner(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new EventCardId(2)));

        RedactedEvent forNonOwner = EventRedactor.redact(revealed, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(revealed, GameStateFixtures.KERRIGAN);

        assertEquals(
                new RedactedEvent.EventCardsRevealedToOwner(GameStateFixtures.KERRIGAN, HashTreePSet.empty()),
                forNonOwner);
        assertEquals(
                new RedactedEvent.EventCardsRevealedToOwner(
                        GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new EventCardId(2))),
                forOwner);
    }

    /**
     * {@code RuleId.REGR_BG_140}/{@code RuleId.REGR_BG_150}/{@code RuleId.REGR_BG_170}: executing
     * an Event card is itself the act of revealing and playing it, fully public for every viewer.
     */
    @Test
    void eventCardExecutedIsFullyVisibleToEveryViewer() {
        Event.EventCardExecuted executed = new Event.EventCardExecuted(
                GameStateFixtures.KERRIGAN, new EventCardId(2), new EventCardLocation.Discarded());

        RedactedEvent forNonOwner = EventRedactor.redact(executed, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(executed, GameStateFixtures.KERRIGAN);

        RedactedEvent.EventCardExecuted expected = new RedactedEvent.EventCardExecuted(
                GameStateFixtures.KERRIGAN, new EventCardId(2), new EventCardLocation.Discarded());
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.REGR_BG_140}: a player's leftover, unexecuted cards are revealed to everyone. */
    @Test
    void eventCardsDiscardedUnexecutedIsFullyVisibleToEveryViewer() {
        Event.EventCardsDiscardedUnexecuted discarded = new Event.EventCardsDiscardedUnexecuted(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new EventCardId(2)));

        RedactedEvent forNonOwner = EventRedactor.redact(discarded, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(discarded, GameStateFixtures.KERRIGAN);

        RedactedEvent.EventCardsDiscardedUnexecuted expected = new RedactedEvent.EventCardsDiscardedUnexecuted(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(new EventCardId(2)));
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.SET_BG_010}: who was randomly determined first player is public for every viewer. */
    @Test
    void firstPlayerDeterminedIsFullyVisibleToEveryViewer() {
        Event.FirstPlayerDetermined determined =
                new Event.FirstPlayerDetermined(GameStateFixtures.KERRIGAN, Rng.seeded(9L));

        RedactedEvent forNonOwner = EventRedactor.redact(determined, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(determined, GameStateFixtures.KERRIGAN);

        RedactedEvent.FirstPlayerDetermined expected =
                new RedactedEvent.FirstPlayerDetermined(GameStateFixtures.KERRIGAN);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /** {@code RuleId.SET_BG_020}/{@code RuleId.BLG_BG_060}: claiming a faction is public for every viewer. */
    @Test
    void factionChosenIsFullyVisibleToEveryViewer() {
        Event.FactionChosen chosen =
                new Event.FactionChosen(GameStateFixtures.KERRIGAN, Faction.KERRIGAN);

        RedactedEvent forNonOwner = EventRedactor.redact(chosen, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(chosen, GameStateFixtures.KERRIGAN);

        RedactedEvent.FactionChosen expected =
                new RedactedEvent.FactionChosen(GameStateFixtures.KERRIGAN, Faction.KERRIGAN);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code RuleId.SET_BG_060}/{@code RuleId.SET_BG_070}: the deck's
     * size is public, but its exact card-by-position {@code deckOrder} (and the {@code Rng} that
     * produced it) must never reach any viewer, owner or not — there is no "owner" of the Event
     * deck at all, so this is uniform, not asymmetric.
     */
    @Test
    void eventDeckAssembledExposesOnlyTheSizeToEveryViewer() {
        PVector<EventCardId> deckOrder =
                TreePVector.from(List.of(new EventCardId(4), new EventCardId(5), new EventCardId(6)));
        Event.EventDeckAssembled assembled = new Event.EventDeckAssembled(deckOrder, Rng.seeded(9L));

        RedactedEvent forNonOwner = EventRedactor.redact(assembled, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(assembled, GameStateFixtures.KERRIGAN);

        RedactedEvent.EventDeckAssembled expected = new RedactedEvent.EventDeckAssembled(3);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.GAL_BG_010}: both players' hands are public for every viewer ({@code
     * GAL-BG-010} has each player reveal his draw at the table) — {@code areaCounts} (catalog
     * data) and {@code rng} are dropped uniformly, the same treatment {@link
     * #eventDeckAssembledExposesOnlyTheSizeToEveryViewer} gives {@code EventDeckAssembled}.
     */
    @Test
    void planetsDrawnExposesEveryHandToEveryViewer() {
        PVector<PlanetDefId> kerriganHand = TreePVector.from(List.of(CatalogFixtures.PRIDEWATER, CatalogFixtures.TARSONIS));
        PVector<PlanetDefId> raynorHand = TreePVector.from(List.of(CatalogFixtures.HALCYON, CatalogFixtures.BRAKEN));
        Map<PlayerId, PVector<PlanetDefId>> hands =
                Map.of(GameStateFixtures.KERRIGAN, kerriganHand, GameStateFixtures.RAYNOR, raynorHand);
        Map<PlanetDefId, Integer> areaCounts = Map.of(
                CatalogFixtures.PRIDEWATER, 3, CatalogFixtures.TARSONIS, 3,
                CatalogFixtures.HALCYON, 3, CatalogFixtures.BRAKEN, 3);
        Event.PlanetsDrawn drawn = new Event.PlanetsDrawn(hands, areaCounts, Rng.seeded(9L));

        RedactedEvent forNonOwner = EventRedactor.redact(drawn, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(drawn, GameStateFixtures.KERRIGAN);

        RedactedEvent.PlanetsDrawn expected = new RedactedEvent.PlanetsDrawn(hands);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    // -- M6.5: galaxy graph placement events are all fully public --

    private static final PlanetId ABADDON = new PlanetId("abaddon");

    @Test
    void planetPlacedIsFullyPublic() {
        Event.PlanetPlaced placed = new Event.PlanetPlaced(GameStateFixtures.KERRIGAN, ABADDON);

        assertEquals(
                new RedactedEvent.PlanetPlaced(GameStateFixtures.KERRIGAN, ABADDON),
                EventRedactor.redact(placed, GameStateFixtures.RAYNOR));
    }

    @Test
    void navigationRouteCreatedIsFullyPublic() {
        RouteEndpoint a = new RouteEndpoint(ABADDON, Side.NORTH);
        RouteEndpoint b = new RouteEndpoint(GameStateFixtures.PRIDEWATER, Side.SOUTH);
        Event.NavigationRouteCreated created = new Event.NavigationRouteCreated(new RouteId(0), a, b);

        assertEquals(
                new RedactedEvent.NavigationRouteCreated(new RouteId(0), a, b),
                EventRedactor.redact(created, GameStateFixtures.RAYNOR));
    }

    @Test
    void baseDecisionPendingIsFullyPublic() {
        Event.BaseDecisionPending pending = new Event.BaseDecisionPending(GameStateFixtures.KERRIGAN, ABADDON);

        assertEquals(
                new RedactedEvent.BaseDecisionPending(GameStateFixtures.KERRIGAN, ABADDON),
                EventRedactor.redact(pending, GameStateFixtures.RAYNOR));
    }

    @Test
    void basePlacedIsFullyPublicIncludingClaimedResourceCards() {
        ResourceCardId.AreaResourceCardId card = new ResourceCardId.AreaResourceCardId(ABADDON, 0);
        Event.BasePlaced placed = new Event.BasePlaced(
                GameStateFixtures.KERRIGAN, new BaseId(GameStateFixtures.KERRIGAN, 0), ABADDON, 0,
                HashTreePSet.singleton(card));

        assertEquals(
                new RedactedEvent.BasePlaced(
                        GameStateFixtures.KERRIGAN, new BaseId(GameStateFixtures.KERRIGAN, 0), ABADDON, 0,
                        HashTreePSet.singleton(card)),
                EventRedactor.redact(placed, GameStateFixtures.RAYNOR));
    }

    @Test
    void basePlacementDeclinedIsFullyPublic() {
        Event.BasePlacementDeclined declined = new Event.BasePlacementDeclined(GameStateFixtures.KERRIGAN, ABADDON);

        assertEquals(
                new RedactedEvent.BasePlacementDeclined(GameStateFixtures.KERRIGAN, ABADDON),
                EventRedactor.redact(declined, GameStateFixtures.RAYNOR));
    }

    /**
     * {@code RuleId.SET_BG_090} (M6.8, post-BW un-redaction fix): a player's technology deck is
     * never secret — {@code technologyDeck} survives redaction verbatim for every viewer, including
     * non-owners, the same treatment {@code PlayerView} gives {@code Player.technologyDeck}. Only
     * {@code combatCardDrawPileSize} stays an opaque count, the "count, not identity" shape
     * {@code PlayerView.handSizes} gives a redacted hand.
     */
    @Test
    void factionDecksSplitExposesTechnologyDeckAndOnlyCombatSizeToEveryViewer() {
        CardId tech = new CardId(1);
        CardId combat = new CardId(2);
        Event.FactionDecksSplit split = new Event.FactionDecksSplit(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(tech), TreePVector.from(List.of(combat)));

        RedactedEvent forNonOwner = EventRedactor.redact(split, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(split, GameStateFixtures.KERRIGAN);

        RedactedEvent.FactionDecksSplit expected = new RedactedEvent.FactionDecksSplit(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(tech), 1);
        assertEquals(expected, forNonOwner);
        assertEquals(expected, forOwner);
    }

    /**
     * {@code RuleId.SET_BG_100} (M6.8): a freshly-drawn starting hand is private — full identities
     * only for the player himself; {@code combatCardDrawPileSize} is public to every viewer
     * uniformly, same treatment as {@link #factionDecksSplitExposesOnlySizesToEveryViewer}.
     */
    @Test
    void startingHandDrawnIsFullOnlyForTheOwnerHimselfButPileSizeIsPublic() {
        CardId handCard = new CardId(3);
        CardId remainderCard = new CardId(4);
        Event.StartingHandDrawn drawn = new Event.StartingHandDrawn(
                GameStateFixtures.KERRIGAN, HashTreePSet.singleton(handCard),
                TreePVector.from(List.of(remainderCard)), Rng.seeded(1L));

        RedactedEvent forNonOwner = EventRedactor.redact(drawn, GameStateFixtures.RAYNOR);
        RedactedEvent forOwner = EventRedactor.redact(drawn, GameStateFixtures.KERRIGAN);

        assertEquals(
                new RedactedEvent.StartingHandDrawn(GameStateFixtures.KERRIGAN, HashTreePSet.empty(), 1),
                forNonOwner);
        assertEquals(
                new RedactedEvent.StartingHandDrawn(GameStateFixtures.KERRIGAN, HashTreePSet.singleton(handCard), 1),
                forOwner);
    }
}
