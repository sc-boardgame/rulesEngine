package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.AreaDef;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.Cost;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardEffect;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDef;
import engine.catalog.UnitDefId;
import engine.catalog.UnitIconSet;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.Rejection;
import engine.effect.HookPoint;
import engine.effect.HookRegistry;
import engine.effect.ValuePipeline;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.BattleQuery;
import engine.query.CombatCardQuery;
import engine.query.ConstructionQuery;
import engine.query.EventCardTurnQuery;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.SpecialOrderQuery;
import engine.query.UnitDefQuery;
import engine.query.UnitLocationQuery;
import engine.reduce.applier.Applier;
import engine.rng.Prng;
import engine.rules.CombatValueRules;
import engine.rules.RuleId;
import engine.state.AdaptiveStrategyDraw;
import engine.state.BattleOutcome;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GuardToken;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.Rng;
import engine.state.RouteId;
import engine.state.Skirmish;
import engine.state.TriggeredSplash;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Rule evaluation for {@code BTL-BG-010}'s nine-step battle sequence: order-token placement,
 * start-of-battle abilities, the Combat-card draw, skirmish formation ({@code CBT-BG-040}/
 * {@code 050}) and support assignment ({@code CBT-BG-080}…{@code 100}), card placement and
 * resolution, splash damage, retreats, and battle close. {@link #battleInitEvents} is called from
 * {@code MobilizeDecider.decidePassMobilizeStep} when Move Units leaves a player coexisting with
 * an enemy.
 */
final class BattleDecider {

    private BattleDecider() {
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code RuleId.MOB_BG_060}/{@code RuleId.CBT_BG_010} (whether a
     * battle happens at all, and against whom — {@code CBT-BG-010}'s own attacker/defender
     * definition): the bracketed battle-init event sequence for {@code attacker}'s Mobilize
     * {@code order} on {@code planet}, or an empty list if Move Units never left him coexisting
     * with another player anywhere on it. When a battle does begin: {@link
     * Event#OrderTokenPlacedInBattle} (Step 1, {@code BTL-BG-020}) and an {@link
     * Event#BattleStepAdvanced} into Step 2, left open there awaiting the attacker ({@code
     * Event.BattleSideAwaited}) for {@code Command.UseStartOfBattleAbility}/{@code UseConsume}/
     * {@code PassStartOfBattleAbilities}. Step 2 closing (either side's own turn there) is what
     * pushes Step 3's Combat-card draw and Step 4's opening ({@link #closeStartOfBattleTurn}).
     * Unlike every other order-resolving command's own tail, {@code
     * MobilizeDecider.decidePassMobilizeStep} does not emit a bare {@code Event.OrderReturned} when
     * this list is non-empty: the order stays in progress until the battle itself concludes
     * ({@link #autoTransition}'s own tail).
     */
    static List<Event> battleInitEvents(GameState state, OrderId order, PlayerId attacker, PlanetId planet) {
        Optional<Integer> engaged = ConstructionQuery.enemyEngagementArea(state, attacker, planet);
        if (engaged.isEmpty()) {
            return List.of();
        }
        int areaIndex = engaged.get();
        PlayerId defender = ConstructionQuery.otherControllerInArea(state, attacker, planet, areaIndex).orElseThrow();

        List<Event> events = new ArrayList<>();
        events.add(new Event.OrderTokenPlacedInBattle(order, planet, areaIndex, attacker, defender));
        events.add(new Event.BattleStepAdvanced(BattleStep.START_OF_BATTLE_ABILITIES));
        events.add(new Event.BattleSideAwaited(order, BattleSide.ATTACKER));
        return events;
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2): {@code use.player()} — named by the open {@code
     * Frame.BattleFrame.awaiting} — uses the start-of-battle ability on {@code use.ability()}, one
     * of his own owned {@code Player.playAreaTechnologies} (Observers/Scanner Sweep). {@code
     * use.payment()} is validated via {@code BuildDecider.classifyPayment} against {@code
     * Ability.GrantsBattleWideDetectorForCost}'s own printed cost (Observers); a card whose own
     * ability is instead {@code Ability.GrantsBattleWideDetectorForCardReturn} (Scanner Sweep) must
     * submit an empty payment, its own cost being {@code Event.PlayAreaTechnologyReturnedToDeck}
     * instead. Either way, the whole-battle Detector grant ({@code Event.
     * BattleWideDetectorGranted}) is followed by {@link #closeStartOfBattleTurn}.
     */
    static Decider.DecideOutcome decideUseStartOfBattleAbility(
            GameState state, Catalog catalog, Command.UseStartOfBattleAbility use) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        Player player = state.players().get(use.player());
        if (!player.playAreaTechnologies().contains(use.ability())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.PlayAreaTechnologyNotOwned(use.ability(), RuleId.BTL_BG_030));
        }
        Optional<Ability> ability = startOfBattleAbilityOf(catalog, use.ability());

        List<Event> events = new ArrayList<>();
        if (ability.isPresent() && ability.get() instanceof Ability.GrantsBattleWideDetectorForCost cost) {
            BuildDecider.PaymentResult paymentResult =
                    BuildDecider.classifyPayment(state, catalog, use.player(), use.payment(), cost.cost());
            if (paymentResult instanceof BuildDecider.PaymentResult.Failed failed) {
                return new Decider.DecideOutcome.Refused(failed.rejection());
            }
            BuildDecider.PaymentResult.Ok ok = (BuildDecider.PaymentResult.Ok) paymentResult;
            events.add(new Event.BattleWideDetectorGranted(use.order(), side, ok.payments(), ok.tokensSpent()));
        } else if (ability.isPresent() && ability.get() instanceof Ability.GrantsBattleWideDetectorForCardReturn) {
            if (!use.payment().workers().isEmpty() || !use.payment().tokens().isEmpty()) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.IncorrectResourcePayment(new Cost(0, 0), RuleId.BTL_BG_030));
            }
            events.add(new Event.PlayAreaTechnologyReturnedToDeck(use.player(), use.ability()));
            events.add(new Event.BattleWideDetectorGranted(use.order(), side, Map.of(), Map.of()));
        } else {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAStartOfBattleAbility(use.ability(), RuleId.BTL_BG_030));
        }

        events.addAll(closeStartOfBattleTurn(state, catalog, state.rng(), frame, side));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2, Consume): {@code use.player()} — named by the open
     * {@code Frame.BattleFrame.awaiting} — uses Consume, usable only with a unit matching {@code
     * Ability.DestroyForCombatCards.requiredUnitPresent} (a Defiler) anywhere in the contested area
     * ({@code BattleQuery.unitsInContestedArea}). Destroys {@code use.unitToDestroy()} if present —
     * one of his own units there — or, if empty, a worker from his Worker Pool, to draw the
     * ability's own {@code cardsDrawn} Combat cards ({@code Event.CombatCardsDrawn}, reusing the
     * ordinary Step-3 draw's own shape/reshuffle). Threads the advanced {@link Rng} into {@link
     * #closeStartOfBattleTurn} so a defender's own Consume draw is never double-spent against the
     * ordinary Step-3 draw that might follow in the very same call.
     */
    static Decider.DecideOutcome decideUseConsume(GameState state, Catalog catalog, Command.UseConsume use) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        Player player = state.players().get(use.player());
        if (!player.playAreaTechnologies().contains(use.ability())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.PlayAreaTechnologyNotOwned(use.ability(), RuleId.BTL_BG_030));
        }
        Optional<Ability> ability = startOfBattleAbilityOf(catalog, use.ability());
        if (ability.isEmpty() || !(ability.get() instanceof Ability.DestroyForCombatCards consume)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAStartOfBattleAbility(use.ability(), RuleId.BTL_BG_030));
        }
        boolean requiredUnitPresent = BattleQuery.unitsInContestedArea(state, frame, use.player()).stream()
                .anyMatch(unit -> consume.requiredUnitPresent().matches(unit.type()));
        if (!requiredUnitPresent) {
            return new Decider.DecideOutcome.Refused(new Rejection.ConsumeRequiresUnitPresent(RuleId.BTL_BG_030));
        }

        List<Event> events = new ArrayList<>();
        if (use.unitToDestroy().isPresent()) {
            UnitId unit = use.unitToDestroy().get();
            Unit entity = state.units().get(unit);
            if (entity == null || !entity.id().owner().equals(use.player())
                    || !UnitLocationQuery.isInArea(entity, frame.planet(), frame.areaIndex())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.UnitNotInContestedArea(unit, frame.planet(), frame.areaIndex(), RuleId.BTL_BG_030));
            }
            events.add(new Event.UnitDestroyed(use.player(), unit));
        } else {
            if (player.workerPool().available() <= 0) {
                return new Decider.DecideOutcome.Refused(new Rejection.NoWorkersAvailable(RuleId.BTL_BG_030));
            }
            events.add(new Event.WorkerDestroyed(use.player()));
        }

        DrawResult draw = drawCombatCards(state.rng(), player, consume.cardsDrawn());
        events.add(new Event.CombatCardsDrawn(use.player(), draw.hand(), draw.drawPile(), draw.discardPile(), draw.rng()));

        // RuleId.BTL_BG_040: if this call also closes Step 2, Step 3's draw must read
        // use.player()'s post-Consume hand/pile, not state's stale pre-draw one — folded locally
        // first.
        GameState afterConsumeDraw = Applier.applyAll(state, events);
        events.addAll(closeStartOfBattleTurn(afterConsumeDraw, catalog, draw.rng(), frame, side));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2): {@code pass.player()} — named by the open {@code
     * Frame.BattleFrame.awaiting} — declines every start-of-battle ability available to him this
     * battle. Mirrors {@code Command.UseStartOfBattleAbility}/{@code UseConsume}'s own tail.
     */
    static Decider.DecideOutcome decidePassStartOfBattleAbilities(
            GameState state, Catalog catalog, Command.PassStartOfBattleAbilities pass) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, pass.order(), pass.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();
        return new Decider.DecideOutcome.Decided(closeStartOfBattleTurn(state, catalog, state.rng(), frame, side));
    }

    /**
     * (Step 2, Advanced Reconnaissance/Flawless Defense Plan/Flawless Attack Plan): {@code
     * use.player()} — named by the open {@code Frame.BattleFrame.awaiting} — discards {@code
     * use.card()}, one of his own currently {@code EventCardLocation.InPlayArea} Event cards, to
     * use its printed start-of-battle ability. A {@code Ability.GrantsBattleWideBonus} grants a
     * whole-battle attack/health bonus ({@link Event.BattleWideBonusGranted}); a {@code
     * Ability.ForcesOpponentCardsFirstFaceUp} imposes Step 6's own card-play constraint on the
     * user's opponent ({@link Event.CardPlayConstraintImposed}). Either way, discarding the card
     * ({@link Event.EventCardDiscardedFromPlayArea}) counts as this player's own one start-of-battle
     * action for the battle ({@code BTL-BG-030}'s cap), so this closes Step 2's turn cycle exactly
     * like {@code Command.UseStartOfBattleAbility}'s own tail.
     */
    static Decider.DecideOutcome decideUseEventCardStartOfBattleAbility(
            GameState state, Catalog catalog, Command.UseEventCardStartOfBattleAbility use) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        EventCardAbilityCheck abilityCheck = ownedInPlayAreaAbility(state, catalog, use.player(), use.card());
        if (abilityCheck instanceof EventCardAbilityCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Ability ability = ((EventCardAbilityCheck.Ok) abilityCheck).ability();
        if (!(ability instanceof Ability.GrantsBattleWideBonus) && !(ability instanceof Ability.ForcesOpponentCardsFirstFaceUp)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAStartOfBattleEventCardAbility(use.card(), RuleId.BTL_BG_030));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.EventCardDiscardedFromPlayArea(use.player(), use.card()));
        if (ability instanceof Ability.GrantsBattleWideBonus bonus) {
            events.add(new Event.BattleWideBonusGranted(use.order(), side, use.card(), bonus));
        } else {
            BattleSide constrained = side == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
            events.add(new Event.CardPlayConstraintImposed(use.order(), constrained, use.card()));
        }
        events.addAll(closeStartOfBattleTurn(state, catalog, state.rng(), frame, side));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.BTL_BW_035}/{@code RuleId.DEF_BW_060} (BW6, Step 2): {@code use.player()} — always the
     * defender ({@code DEF-BW-060}'s own printed "the defender may discard") — discards {@code
     * use.token()}, one of his own {@code GuardToken}s currently sitting in the contested area, for
     * a whole-battle {@code +2} health bonus. Mirrors {@code decideUseEventCardStartOfBattleAbility}
     * 's own shape exactly, minus a catalog-card lookup: the bonus is always {@code new
     * Ability.GrantsBattleWideBonus(0, 2)}, a fixed printed value, not read from any card. {@code
     * DEF-BW-060}'s own "may not be combined with any other health-bonus ability" needs no explicit
     * check here — {@code BTL-BG-030}'s single Step-2 action per side already makes it impossible
     * for the same side to install a second {@code Frame.BattleFrame.battleWideBonus} entry this
     * battle (F9).
     */
    static Decider.DecideOutcome decideUseGuardToken(GameState state, Catalog catalog, Command.UseGuardToken use) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BW_035);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();
        if (side != BattleSide.DEFENDER) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.GuardTokenNotInContestedArea(use.token(), RuleId.BTL_BW_035));
        }

        GuardToken token = state.guardTokens().get(use.token());
        if (token == null || !use.token().owner().equals(use.player())
                || !token.planet().equals(frame.planet()) || token.areaIndex() != frame.areaIndex()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.GuardTokenNotInContestedArea(use.token(), RuleId.BTL_BW_035));
        }

        Ability.GrantsBattleWideBonus bonus = new Ability.GrantsBattleWideBonus(0, 2);
        List<Event> events = new ArrayList<>();
        events.add(new Event.GuardTokenDiscardedForHealthBonus(use.player(), side, use.token(), bonus));
        events.addAll(closeStartOfBattleTurn(state, catalog, state.rng(), frame, side));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (Step 2, Retreat): {@code use.player()} — named by the open {@code
     * Frame.BattleFrame.awaiting} — discards {@code use.card()}, one of his own currently {@code
     * EventCardLocation.InPlayArea} Retreat cards, canceling the battle before Step 3's Combat-card
     * draw. Every one of his own units in the contested area ({@code
     * BattleQuery.unitsInContestedArea}) moves to {@code use.destAreaIndex()} of the same planet —
     * rejected if that's the contested area itself (not a retreat), out of range, or occupied by an
     * enemy — with any beyond the destination's own unit limit destroyed instead, the same
     * capacity-vs-destroy shape {@code Command.Retreat}'s own Step 9 forced retreat already uses.
     * Unlike every other Step 2 action, this doesn't call {@link #closeStartOfBattleTurn} at all: the
     * battle is over, so it closes via {@link #concludeBattle} directly instead, mirroring {@code
     * decideRetreat}'s own tail.
     */
    static Decider.DecideOutcome decideUseRetreatEventCard(
            GameState state, Catalog catalog, Command.UseRetreatEventCard use) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();

        EventCardAbilityCheck abilityCheck = ownedInPlayAreaAbility(state, catalog, use.player(), use.card());
        if (abilityCheck instanceof EventCardAbilityCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Ability ability = ((EventCardAbilityCheck.Ok) abilityCheck).ability();
        if (!(ability instanceof Ability.CancelsBattleBeforeCombatCardsDrawn)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAStartOfBattleEventCardAbility(use.card(), RuleId.BTL_BG_030));
        }

        if (use.destAreaIndex() == frame.areaIndex()) {
            return new Decider.DecideOutcome.Refused(new Rejection.RetreatDestinationSameArea(RuleId.BTL_BG_030));
        }
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        if (use.destAreaIndex() < 0 || use.destAreaIndex() >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(frame.planet(), use.destAreaIndex(), RuleId.BTL_BG_030));
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, use.player(), frame.planet(), use.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(frame.planet(), use.destAreaIndex(), RuleId.BTL_BG_030));
        }

        List<UnitId> units = BattleQuery.unitsInContestedArea(state, frame, use.player());
        int limit = planetDef.unitLimitPerArea().get(use.destAreaIndex());
        int occupied = ConstructionQuery.effectiveUnitCountInArea(state, catalog, use.player(), frame.planet(), use.destAreaIndex());
        int capacity = Math.max(0, limit - occupied);

        List<Event> events = new ArrayList<>();
        events.add(new Event.EventCardDiscardedFromPlayArea(use.player(), use.card()));
        for (int i = 0; i < units.size(); i++) {
            UnitId unit = units.get(i);
            if (i < capacity) {
                events.add(new Event.UnitMoved(unit, frame.planet(), use.destAreaIndex()));
            } else {
                events.add(new Event.UnitDestroyed(use.player(), unit));
            }
        }
        return new Decider.DecideOutcome.Decided(concludeBattle(state, catalog, frame, events));
    }

    /** Rule evaluation's result for locating {@code Command.UseEventCardStartOfBattleAbility}/{@code UseRetreatEventCard}'s own named card: its printed {@link Ability}, or why it's refused. */
    private sealed interface EventCardAbilityCheck {
        record Ok(Ability ability) implements EventCardAbilityCheck {
        }

        record Refused(Rejection rejection) implements EventCardAbilityCheck {
        }
    }

    /**
     * {@code card} must currently be {@code EventCardLocation.InPlayArea} for {@code player}
     * ({@code Rejection.EventCardNotInPlayArea}), and its own {@code EventCardDef.abilities} must
     * carry at least one entry ({@code Rejection.NotAStartOfBattleEventCardAbility} otherwise —
     * every design here carries exactly one).
     */
    private static EventCardAbilityCheck ownedInPlayAreaAbility(
            GameState state, Catalog catalog, PlayerId player, EventCardId card) {
        EventCard held = state.eventCards().get(card);
        if (held == null || !(held.location() instanceof EventCardLocation.InPlayArea inPlayArea)
                || !inPlayArea.player().equals(player)) {
            return new EventCardAbilityCheck.Refused(new Rejection.EventCardNotInPlayArea(card, RuleId.BTL_BG_030));
        }
        EventCardDef def = catalog.eventCards().get(card);
        if (def.abilities().isEmpty()) {
            return new EventCardAbilityCheck.Refused(
                    new Rejection.NotAStartOfBattleEventCardAbility(card, RuleId.BTL_BG_030));
        }
        return new EventCardAbilityCheck.Ok(def.abilities().get(0));
    }

    /**
     * {@code RuleId.BTL_BG_030}: once {@code side} has used or declined its own one Step-2
     * opportunity, hands {@code Frame.BattleFrame.awaiting} to the other side (the attacker just
     * acted) or closes Step 2 into Step 3's Combat-card draw (the defender just acted) — mirrors
     * {@code decideConfirmSupport}'s own Step-5 tail shape exactly. {@code rng} is whatever this
     * call's own caller already advanced past its own draw (Consume), or the untouched {@code
     * state.rng()} otherwise — never re-read from {@code state} directly, so a Consume draw earlier
     * in the same call is never double-spent.
     */
    private static List<Event> closeStartOfBattleTurn(
            GameState state, Catalog catalog, Rng rng, Frame.BattleFrame frame, BattleSide side) {
        if (side == BattleSide.ATTACKER) {
            List<Event> events = new ArrayList<>();
            events.add(new Event.BattleSideAwaited(frame.order(), BattleSide.DEFENDER));
            return events;
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.BattleStepAdvanced(BattleStep.DRAW_COMBAT_CARDS));
        events.addAll(drawCombatCardsForBattle(
                state, catalog, rng, frame.attacker(), frame.defender(),
                SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet())));
        return events;
    }

    /**
     * {@code true} once {@code side} must play its Combat cards face-up in {@code skirmish} — the
     * fact {@link Event.StandardCardPlaced}/{@link Event.ReinforcementCardPlaced}/{@link
     * Event.CombatCardPlacedFromDeck}'s own {@code faceUp} field carries so {@code EventRedactor}
     * never has to look at {@code Frame} state itself. Two independent sources, either sufficient:
     * (Advanced Reconnaissance) {@code side} is the open {@code
     * Frame.BattleFrame.mustPlayCardsFirstFaceUp}, a whole-battle grant; or (Parasite) {@code
     * side}'s opponent currently holds an {@code Ability.ForcesOpponentCardsFaceUpIfUnitPresent}
     * in his own play area, is this battle's defender, and has a matching unit (a Queen)
     * front-line or supporting in this one {@code skirmish} — read directly off {@code
     * playAreaAbilitiesFor} rather than a stored frame flag, since which skirmish(es) qualify can
     * change from one card placement to the next, unlike a whole-battle grant.
     */
    private static boolean mustPlayFaceUp(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        if (frame.mustPlayCardsFirstFaceUp().filter(s -> s == side).isPresent()) {
            return true;
        }
        BattleSide opposingSide = side == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        if (opposingSide != BattleSide.DEFENDER) {
            return false;
        }
        Set<UnitId> defenderSupport = ownSupportingUnits(state, skirmish, frame.defender());
        PVector<Ability> opposingPlayArea = playAreaAbilitiesFor(state, catalog, frame, opposingSide);
        for (Ability ability : HookRegistry.at(HookPoint.CARD_PLAY_CONSTRAINTS, opposingPlayArea)) {
            if (ability instanceof Ability.ForcesOpponentCardsFaceUpIfUnitPresent forces
                    && (forces.requiredUnit().matches(skirmish.defenderUnit().type())
                            || anyUnitMatches(defenderSupport, forces.requiredUnit()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RuleId.BTL_BG_330} (Step 3): the attacker's and defender's
     * own Combat-card draw plus the {@code Event.BattleStepAdvanced} into Step 4 — shared by {@link
     * #battleInitEvents}'s auto-skip call site and {@link #closeStartOfBattleTurn}'s interactive
     * one. {@code startingRng} is threaded rather than re-read from {@code state.rng()}, so a
     * caller that already consumed randomness earlier in the same {@code decide} call (Consume's
     * own draw) never has it double-spent. {@code attackerOrderSpecial} ({@code RuleId.SPO_BG_070})
     * draws the attacker five Combat cards instead of three — the triggering Mobilize order's own
     * {@code OrderId.special()}, read directly off {@code Frame.BattleFrame.order()} at every call
     * site rather than a new frame field, since the order id already carries the fact for as long
     * as the battle stays open.
     */
    static List<Event> drawCombatCardsForBattle(
            GameState state, Catalog catalog, Rng startingRng, PlayerId attacker, PlayerId defender,
            boolean attackerOrderSpecial) {
        List<Event> events = new ArrayList<>();
        Player attackerPlayer = state.players().get(attacker);
        int attackerBonus = EventCardTurnQuery.bonusCombatCardDraw(state, catalog, attacker, true);
        DrawResult attackerDraw =
                drawCombatCards(startingRng, attackerPlayer, (attackerOrderSpecial ? 5 : 3) + attackerBonus);
        events.add(new Event.CombatCardsDrawn(
                attacker, attackerDraw.hand(), attackerDraw.drawPile(), attackerDraw.discardPile(), attackerDraw.rng()));

        Player defenderPlayer = state.players().get(defender);
        int defenderDrawCount = defenderPlayer.faction().race() == Race.PROTOSS ? 3 : 1;
        int defenderBonus = EventCardTurnQuery.bonusCombatCardDraw(state, catalog, defender, false);
        DrawResult defenderDraw = drawCombatCards(attackerDraw.rng(), defenderPlayer, defenderDrawCount + defenderBonus);
        events.add(new Event.CombatCardsDrawn(
                defender, defenderDraw.hand(), defenderDraw.drawPile(), defenderDraw.discardPile(), defenderDraw.rng()));

        events.add(new Event.BattleStepAdvanced(BattleStep.ESTABLISH_SKIRMISHES));
        return events;
    }

    /**
     * {@code use.ability()}'s own {@code HookPoint#START_OF_BATTLE}-classified ability, if {@code
     * card} is currently a {@code CardDef.TechnologyCard} with a {@code TechnologyOutcome.
     * PermanentPlayAreaEffect} outcome carrying one (Observers/Scanner Sweep/Consume each carry
     * exactly one in the shipped data).
     */
    private static Optional<Ability> startOfBattleAbilityOf(Catalog catalog, CardId card) {
        if (catalog.cards().get(card) instanceof CardDef.TechnologyCard tech
                && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect) {
            for (Ability ability : effect.abilities()) {
                if (HookRegistry.pointOf(ability) == HookPoint.START_OF_BATTLE) {
                    return Optional.of(ability);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * {@code Decider}'s auto-transition loop's own {@code Frame.BattleFrame} arm: a pure router
     * dispatch over three mutually exclusive, non-ambiguous guards (distinct {@code BattleStep}
     * values, so at most one matches per call). {@code RESOLVE_SKIRMISHES} with every skirmish
     * resolved ({@code BattleQuery.unresolvedSkirmishIndices} vacuously empty when {@code
     * frame.skirmishes()} itself is empty too, covering an undefended contested area with no
     * special case) advances into {@code RESOLVE_SPLASH_DAMAGE} ({@code BTL-BG-240}); that step
     * itself hands off to {@link #autoTransitionSplash}. {@code RESOLVE_RETREATS} with {@code
     * pendingRetreat} empty — true both when {@link #concludeBattleOutcome} never set it (no
     * retreat owed, or one forced by destruction instead) and once {@link #decideRetreat} has just
     * cleared the obligation it raised — hands off to {@link #concludeBattle}.
     */
    static List<Event> autoTransition(GameState state, Catalog catalog, Frame.BattleFrame frame) {
        if (frame.step() == BattleStep.RESOLVE_SKIRMISHES && BattleQuery.unresolvedSkirmishIndices(frame).isEmpty()) {
            return List.of(new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE));
        }
        if (frame.step() == BattleStep.RESOLVE_SPLASH_DAMAGE) {
            return autoTransitionSplash(state, catalog, frame);
        }
        if (frame.step() == BattleStep.RESOLVE_RETREATS && frame.pendingRetreat().isEmpty()) {
            return concludeBattle(state, catalog, frame, new ArrayList<>());
        }
        return List.of();
    }

    /**
     * {@code RuleId.BTL_BG_240} (Step 8): {@code BattleQuery.nextSplashEntry} names the next
     * triggered-splash entry due, in {@code KEY-BG-190}/{@code KEY-BG-200} priority order. Once
     * none remain, hands off to {@link #concludeBattleOutcome} — it does not advance the step into
     * {@code RESOLVE_SPLASH_DAMAGE} itself, {@link #autoTransition}'s own first arm already did.
     * Otherwise, if the affected player has no eligible surviving unit to destroy, resolves the
     * entry automatically with no destruction ({@code KEY-BG-200}'s own "as many as possible" —
     * nothing left for this one); if he does, returns no events at all — a real decision is owed,
     * {@code Command.ChooseSplashCasualty}.
     */
    private static List<Event> autoTransitionSplash(GameState state, Catalog catalog, Frame.BattleFrame frame) {
        Optional<TriggeredSplash> next = BattleQuery.nextSplashEntry(catalog, frame);
        if (next.isEmpty()) {
            return concludeBattleOutcome(state, catalog, frame);
        }
        PSet<UnitId> candidates = BattleQuery.splashCasualtyCandidates(state, catalog, frame, next.get());
        if (!candidates.isEmpty()) {
            return List.of();
        }
        return resolveSplashEntry(catalog, frame, next.get(), Optional.empty());
    }

    /**
     * {@code RuleId.KEY_BG_190}/{@code RuleId.KEY_BG_210} (Step 8): the event(s) resolving
     * {@code entry} — a preceding {@link Event.UnitDestroyed} when {@code target} is present,
     * always followed by {@link Event.SplashCasualtyResolved} (removing {@code entry} from the open
     * {@code Frame.BattleFrame.triggeredSplash} and, for a {@code TriggeredSplash.CardTriggered}
     * entry, routing its own card to discard or the Technology deck per {@code KEY-BG-210}/{@code
     * KEY-BG-120}).
     */
    private static List<Event> resolveSplashEntry(
            Catalog catalog, Frame.BattleFrame frame, TriggeredSplash entry, Optional<UnitId> target) {
        List<Event> events = new ArrayList<>();
        target.ifPresent(unit -> events.add(new Event.UnitDestroyed(BattleQuery.affectedPlayer(frame, entry), unit)));
        boolean returnsToTechDeck = entry instanceof TriggeredSplash.CardTriggered cardTriggered
                && BattleQuery.hasReturnsToTechnologyDeck(catalog, cardTriggered.card());
        events.add(new Event.SplashCasualtyResolved(frame.order(), entry, returnsToTechDeck));
        return events;
    }

    /**
     * {@code RuleId.KEY_BG_190} (Step 8): {@code choose.player()} must be {@link
     * BattleQuery#affectedPlayer} for the current head of the open {@code
     * Frame.BattleFrame.triggeredSplash} ({@code BattleQuery.nextSplashEntry}); {@code
     * choose.target()} must be one of {@code BattleQuery.splashCasualtyCandidates}'s own recomputed
     * pool for it.
     */
    static Decider.DecideOutcome decideChooseSplashCasualty(
            GameState state, Catalog catalog, Command.ChooseSplashCasualty choose) {
        BattleFrameCheck check = currentBattleFrame(state, choose.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.RESOLVE_SPLASH_DAMAGE) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.KEY_BG_190));
        }
        Optional<TriggeredSplash> next = BattleQuery.nextSplashEntry(catalog, frame);
        if (next.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoSplashCasualtyPending(RuleId.KEY_BG_190));
        }
        PlayerId affected = BattleQuery.affectedPlayer(frame, next.get());
        if (!choose.player().equals(affected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(affected, choose.player(), RuleId.KEY_BG_190));
        }
        PSet<UnitId> candidates = BattleQuery.splashCasualtyCandidates(state, catalog, frame, next.get());
        if (!candidates.contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAValidTarget(choose.target(), RuleId.KEY_BG_190));
        }
        return new Decider.DecideOutcome.Decided(
                resolveSplashEntry(catalog, frame, next.get(), Optional.of(choose.target())));
    }

    /**
     * {@code RuleId.CBT_BG_040}/{@code RuleId.KEY_BG_080} (Step 4): {@code
     * pair.player()} must be the open {@code Frame.BattleFrame}'s {@code attacker} — the only side
     * who arranges front-line pairings — and both named units must currently be unpaired,
     * front-line-eligible members of their own controller's presence in the contested area ({@code
     * BattleQuery.unpairedUnits}, which excludes Assist units per {@code KEY-BG-080} unless {@code
     * KEY-BG-100}'s all-Assist exception applies).
     */
    static Decider.DecideOutcome decidePairSkirmish(GameState state, Catalog catalog, Command.PairSkirmish pair) {
        BattleFrameCheck check = currentBattleFrame(state, pair.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.ESTABLISH_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.BTL_BG_050));
        }
        if (!pair.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), pair.player(), RuleId.CBT_BG_040));
        }

        Set<UnitId> frontLine = BattleQuery.frontLineUnits(frame);
        Optional<Decider.DecideOutcome.Refused> attackerCheck =
                checkUnpaired(state, catalog, frame, frame.attacker(), pair.attackerUnit(), frontLine);
        if (attackerCheck.isPresent()) {
            return attackerCheck.get();
        }
        Optional<Decider.DecideOutcome.Refused> defenderCheck =
                checkUnpaired(state, catalog, frame, frame.defender(), pair.defenderUnit(), frontLine);
        if (defenderCheck.isPresent()) {
            return defenderCheck.get();
        }

        return new Decider.DecideOutcome.Decided(
                List.of(new Event.SkirmishPaired(pair.order(), pair.attackerUnit(), pair.defenderUnit())));
    }

    /**
     * Shared {@code CBT-BG-040}/{@code KEY-BG-080} legality {@link #decidePairSkirmish} needs for
     * each side of a proposed pairing: present, owned, and located in the contested area; not
     * already a front-line unit; and currently front-line-eligible ({@code
     * BattleQuery.unpairedUnits}'s own pool, which already folds in both checks above — this method
     * still checks {@code frontLine} directly first so an already-paired unit gets the more specific
     * {@code UnitAlreadyFrontLine} rejection rather than the generic Assist one).
     */
    private static Optional<Decider.DecideOutcome.Refused> checkUnpaired(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId controller, UnitId unit,
            Set<UnitId> frontLine) {
        Unit entity = state.units().get(unit);
        if (entity == null || !entity.id().owner().equals(controller)
                || !UnitLocationQuery.isInArea(entity, frame.planet(), frame.areaIndex())) {
            return Optional.of(new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotInContestedArea(unit, frame.planet(), frame.areaIndex(), RuleId.CBT_BG_040)));
        }
        if (frontLine.contains(unit)) {
            return Optional.of(
                    new Decider.DecideOutcome.Refused(new Rejection.UnitAlreadyFrontLine(unit, RuleId.CBT_BG_040)));
        }
        if (!BattleQuery.unpairedUnits(state, catalog, frame, controller).contains(unit)) {
            return Optional.of(
                    new Decider.DecideOutcome.Refused(new Rejection.UnitHasAssist(unit, RuleId.KEY_BG_080)));
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.CBT_BG_040} (Step 4): {@code unpair.player()} must be the open {@code
     * Frame.BattleFrame}'s {@code attacker}; {@code unpair.skirmishIndex()} must be a valid index
     * into {@code frame.skirmishes()}.
     */
    static Decider.DecideOutcome decideUnpairSkirmish(GameState state, Command.UnpairSkirmish unpair) {
        BattleFrameCheck check = currentBattleFrame(state, unpair.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.ESTABLISH_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.BTL_BG_050));
        }
        if (!unpair.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), unpair.player(), RuleId.CBT_BG_040));
        }
        if (unpair.skirmishIndex() < 0 || unpair.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(unpair.skirmishIndex(), RuleId.CBT_BG_040));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.SkirmishUnpaired(unpair.order(), unpair.skirmishIndex())));
    }

    /**
     * {@code RuleId.CBT_BG_050} (Step 4): {@code confirm.player()} must be the
     * open {@code Frame.BattleFrame}'s {@code attacker}; the current pairing must already be maximal
     * ({@code BattleQuery.arrangementComplete}, {@code KEY-BG-100}'s all-Assist exception folded in).
     * Opens Step 5 with the attacker awaited first ({@code RuleId.BTL_BG_060}).
     */
    static Decider.DecideOutcome decideConfirmArrangement(
            GameState state, Catalog catalog, Command.ConfirmArrangement confirm) {
        BattleFrameCheck check = currentBattleFrame(state, confirm.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.ESTABLISH_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.CBT_BG_050));
        }
        if (!confirm.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), confirm.player(), RuleId.CBT_BG_050));
        }
        if (!BattleQuery.arrangementComplete(state, catalog, frame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.ArrangementIncomplete(RuleId.CBT_BG_050));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.BattleStepAdvanced(BattleStep.ASSIGN_SUPPORT),
                new Event.BattleSideAwaited(confirm.order(), BattleSide.ATTACKER)));
    }

    /**
     * {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090} (Step 5): {@code assign.player()}
     * must be whichever side {@code frame.awaiting()} currently names; {@code
     * assign.supportingUnit()} must be an unpaired member of his own presence in the contested area
     * ({@code BattleQuery.unassignedSupportCandidates}); {@code assign.skirmishIndex()} must be
     * valid — {@code CBT-BG-090} places no further restriction on which skirmish.
     */
    static Decider.DecideOutcome decideAssignSupport(GameState state, Command.AssignSupport assign) {
        AwaitedStepCheck check =
                currentAwaitedStep(state, assign.order(), assign.player(), BattleStep.ASSIGN_SUPPORT, RuleId.CBT_BG_090);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();

        Unit entity = state.units().get(assign.supportingUnit());
        if (entity == null || !entity.id().owner().equals(assign.player())
                || !UnitLocationQuery.isInArea(entity, frame.planet(), frame.areaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitNotInContestedArea(
                    assign.supportingUnit(), frame.planet(), frame.areaIndex(), RuleId.CBT_BG_090));
        }
        if (BattleQuery.frontLineUnits(frame).contains(assign.supportingUnit())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitAlreadyFrontLine(assign.supportingUnit(), RuleId.CBT_BG_090));
        }
        if (BattleQuery.supportingUnits(frame).contains(assign.supportingUnit())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitAlreadyAssignedAsSupport(assign.supportingUnit(), RuleId.CBT_BG_090));
        }
        if (assign.skirmishIndex() < 0 || assign.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(assign.skirmishIndex(), RuleId.CBT_BG_090));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.SupportAssigned(assign.order(), assign.supportingUnit(), assign.skirmishIndex())));
    }

    /**
     * {@code RuleId.CBT_BG_090} (Step 5): {@code unassign.player()} must be whichever side
     * {@code frame.awaiting()} currently names; {@code unassign.supportingUnit()} must currently be
     * assigned to some skirmish — {@code BattleQuery.skirmishIndexOfSupportingUnit} locates it.
     */
    static Decider.DecideOutcome decideUnassignSupport(GameState state, Command.UnassignSupport unassign) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, unassign.order(), unassign.player(), BattleStep.ASSIGN_SUPPORT, RuleId.CBT_BG_090);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();

        Optional<Integer> skirmishIndex = BattleQuery.skirmishIndexOfSupportingUnit(frame, unassign.supportingUnit());
        if (skirmishIndex.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SupportNotAssigned(unassign.supportingUnit(), RuleId.CBT_BG_090));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.SupportUnassigned(unassign.order(), unassign.supportingUnit(), skirmishIndex.get())));
    }

    /**
     * {@code RuleId.BTL_BG_060}/{@code RuleId.CBT_BG_070} (Step 5): {@code confirm.player()} must
     * be whichever side {@code frame.awaiting()} currently names, and his own support assignment
     * must be complete ({@code BattleQuery.supportAssignmentComplete}). The attacker's confirmation
     * hands {@code awaiting} to the defender; the defender's confirmation closes Step 5 and opens
     * Step 6 ({@code PLACE_COMBAT_CARDS}), awaiting whichever side {@code
     * frame.mustPlayCardsFirstFaceUp} names (Advanced Reconnaissance) or the attacker by default.
     */
    static Decider.DecideOutcome decideConfirmSupport(GameState state, Command.ConfirmSupport confirm) {
        AwaitedStepCheck check =
                currentAwaitedStep(state, confirm.order(), confirm.player(), BattleStep.ASSIGN_SUPPORT, RuleId.BTL_BG_060);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (!BattleQuery.supportAssignmentComplete(state, frame, confirm.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.SupportAssignmentIncomplete(RuleId.CBT_BG_070));
        }

        if (side == BattleSide.ATTACKER) {
            return new Decider.DecideOutcome.Decided(
                    List.of(new Event.BattleSideAwaited(confirm.order(), BattleSide.DEFENDER)));
        }

        // RuleId.BTL_BG_070, overridden by Ability.ForcesOpponentCardsFirstFaceUp (Advanced
        // Reconnaissance): Step 6 ordinarily opens awaiting the attacker, but a player who used
        // Advanced Reconnaissance during Step 2 forces his own opponent to place first instead.
        BattleSide opensStep6Awaiting = frame.mustPlayCardsFirstFaceUp().orElse(BattleSide.ATTACKER);
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.BattleStepAdvanced(BattleStep.PLACE_COMBAT_CARDS),
                new Event.BattleSideAwaited(confirm.order(), opensStep6Awaiting)));
    }

    /**
     * {@code RuleId.MOD_BW_120}/{@code RuleId.BTL_BW_065} (Step 5, Brood War): {@code use.player()}
     * must currently be the awaited side <em>and</em> the battle's own defender (the module only
     * ever triggers "when defending"), must have built a Defensive module and not already spent
     * this battle's own one use, and {@code use.unitA()}/{@code unitB()} must each be his own
     * non-Assist unit currently front-line or supporting in a different skirmish ({@code
     * BattleQuery#positionOf}). A unit swapped into a skirmish's front-line must be targetable by
     * that skirmish's own opposing front-line unit ({@code CombatValueRules#canTarget}). Doesn't
     * touch {@code frame.awaiting()}/{@code step()} — see {@code Command.UseDefensiveModule}'s own
     * Javadoc.
     */
    static Decider.DecideOutcome decideUseDefensiveModule(GameState state, Catalog catalog, Command.UseDefensiveModule use) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.ASSIGN_SUPPORT, RuleId.MOD_BW_120);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();
        if (side != BattleSide.DEFENDER) {
            return new Decider.DecideOutcome.Refused(new Rejection.DefensiveModuleDefenderOnly(RuleId.MOD_BW_120));
        }

        Player player = state.players().get(use.player());
        Integer owned = player.moduleCounts().get(ModuleType.DEFENSIVE);
        if (owned == null || owned <= 0) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.ModuleNotOwned(ModuleType.DEFENSIVE, RuleId.MOD_BW_120));
        }
        if (frame.defensiveModuleUsed()) {
            return new Decider.DecideOutcome.Refused(new Rejection.DefensiveModuleAlreadyUsed(RuleId.MOD_BW_120));
        }

        Rejection unitAIssue = ineligibleDefensiveModuleUnit(state, catalog, frame, use.player(), use.unitA());
        if (unitAIssue != null) {
            return new Decider.DecideOutcome.Refused(unitAIssue);
        }
        Rejection unitBIssue = ineligibleDefensiveModuleUnit(state, catalog, frame, use.player(), use.unitB());
        if (unitBIssue != null) {
            return new Decider.DecideOutcome.Refused(unitBIssue);
        }

        BattleQuery.UnitPosition posA = BattleQuery.positionOf(frame, use.unitA()).orElseThrow();
        BattleQuery.UnitPosition posB = BattleQuery.positionOf(frame, use.unitB()).orElseThrow();
        if (posA.skirmishIndex() == posB.skirmishIndex()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.DefensiveModuleUnitsMustDifferSkirmishes(RuleId.MOD_BW_120));
        }

        if (posB.frontLine()) {
            UnitDef attackerDef = catalog.units().get(frame.skirmishes().get(posB.skirmishIndex()).attackerUnit().type());
            UnitDef movedDef = catalog.units().get(use.unitA().type());
            if (!CombatValueRules.canTarget(attackerDef, movedDef.type())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.DefensiveModuleTargetIneligible(use.unitA(), RuleId.BTL_BW_065));
            }
        }
        if (posA.frontLine()) {
            UnitDef attackerDef = catalog.units().get(frame.skirmishes().get(posA.skirmishIndex()).attackerUnit().type());
            UnitDef movedDef = catalog.units().get(use.unitB().type());
            if (!CombatValueRules.canTarget(attackerDef, movedDef.type())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.DefensiveModuleTargetIneligible(use.unitB(), RuleId.BTL_BW_065));
            }
        }

        return new Decider.DecideOutcome.Decided(List.of(new Event.DefensiveModuleUnitsSwapped(
                use.order(), use.player(), use.unitA(), posA.skirmishIndex(), posA.frontLine(), use.unitB(),
                posB.skirmishIndex(), posB.frontLine())));
    }

    /**
     * {@code null} if {@code unit} is a legal {@code Command.UseDefensiveModule} candidate for
     * {@code controller}, else the {@code Rejection} explaining why not — mirrors {@code
     * decideAssignSupport}'s own owner/location check, plus {@code MOD-BW-120}'s Assist exclusion
     * and its "must be front-line or support already" requirement.
     */
    private static Rejection ineligibleDefensiveModuleUnit(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId controller, UnitId unit) {
        Unit entity = state.units().get(unit);
        if (entity == null || !entity.id().owner().equals(controller)
                || !UnitLocationQuery.isInArea(entity, frame.planet(), frame.areaIndex())) {
            return new Rejection.UnitNotInContestedArea(unit, frame.planet(), frame.areaIndex(), RuleId.MOD_BW_120);
        }
        if (BattleQuery.hasAssist(catalog, unit)) {
            return new Rejection.UnitHasAssist(unit, RuleId.MOD_BW_120);
        }
        if (BattleQuery.positionOf(frame, unit).isEmpty()) {
            return new Rejection.UnitNotFrontLineOrSupport(unit, RuleId.MOD_BW_120);
        }
        return null;
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070} (Step 6) or {@code
     * RuleId.KEY_BG_050} (a Cancel replacement — {@code place.player()} named by the open
     * {@code Frame.BattleFrame.pending}'s own {@code awaitingCancelReplacement} instead):
     * {@code place.card()} must be a {@code CardDef.CombatCard.Standard} currently in his own hand;
     * the skirmish at {@code place.skirmishIndex()} must not already hold a standard card of his own
     * ({@code BattleQuery.hasStandardCard} — always true of a just-canceled slot). In the
     * replacement case, once every side owing one has replaced, Step 7 resolution of that skirmish
     * continues in this same call ({@link #fulfillCancelReplacement}).
     */
    static Decider.DecideOutcome decidePlaceStandardCard(GameState state, Catalog catalog, Command.PlaceStandardCard place) {
        PlacementContext check = currentCardPlacementContext(
                state, place.order(), place.player(), place.skirmishIndex(), RuleId.BTL_BG_070);
        if (check instanceof PlacementContext.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        PlacementContext.Ok ok = (PlacementContext.Ok) check;
        Frame.BattleFrame frame = ok.frame();
        BattleSide side = ok.side();

        if (place.skirmishIndex() < 0 || place.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(place.skirmishIndex(), RuleId.CBT_BG_120));
        }
        Player player = state.players().get(place.player());
        if (!player.hand().contains(place.card())) {
            return new Decider.DecideOutcome.Refused(new Rejection.CardNotInHand(place.card(), RuleId.BTL_BG_070));
        }
        if (CombatCardQuery.asStandard(catalog, place.card()).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CardNotStandardCard(place.card(), RuleId.CBT_BG_120));
        }
        if (BattleQuery.hasStandardCard(frame, side, place.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasStandardCard(place.skirmishIndex(), RuleId.CBT_BG_120));
        }
        Skirmish targetSkirmish = frame.skirmishes().get(place.skirmishIndex());
        Event.StandardCardPlaced placed = new Event.StandardCardPlaced(
                place.order(), place.player(), side, place.skirmishIndex(), place.card(),
                mustPlayFaceUp(state, catalog, frame, targetSkirmish, side));
        if (!ok.replacement()) {
            return new Decider.DecideOutcome.Decided(List.of(placed));
        }
        Skirmish effective = withStandardCard(targetSkirmish, side, place.card(), false, placed.faceUp());
        return new Decider.DecideOutcome.Decided(fulfillCancelReplacement(
                state, catalog, frame, place.order(), place.skirmishIndex(), side, placed, effective));
    }

    /**
     * {@code RuleId.CBT_BG_130} (Step 6): {@code place.player()} must be whichever side
     * {@code frame.awaiting()} currently names; {@code place.card()} must be a {@code
     * CardDef.CombatCard.Reinforcement} currently in his own hand; the skirmish at {@code
     * place.skirmishIndex()} must already hold a hand-placed standard card of his own (not one from
     * the deck, {@code RuleId.BTL_BG_080}) and no reinforcement yet.
     */
    static Decider.DecideOutcome decidePlaceReinforcementCard(
            GameState state, Catalog catalog, Command.PlaceReinforcementCard place) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, place.order(), place.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (place.skirmishIndex() < 0 || place.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(place.skirmishIndex(), RuleId.CBT_BG_130));
        }
        Player player = state.players().get(place.player());
        if (!player.hand().contains(place.card())) {
            return new Decider.DecideOutcome.Refused(new Rejection.CardNotInHand(place.card(), RuleId.BTL_BG_070));
        }
        if (CombatCardQuery.asReinforcement(catalog, place.card()).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CardNotReinforcementCard(place.card(), RuleId.CBT_BG_130));
        }
        Skirmish.CardPlacement existing = frame.skirmishes().get(place.skirmishIndex()).cardsOf(side);
        if (existing.standard().isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishStandardCardMissing(place.skirmishIndex(), RuleId.CBT_BG_130));
        }
        if (existing.standardFromDeck()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishStandardCardFromDeck(place.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (existing.reinforcement().isPresent()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasReinforcementCard(place.skirmishIndex(), RuleId.CBT_BG_130));
        }
        Skirmish targetSkirmish = frame.skirmishes().get(place.skirmishIndex());
        return new Decider.DecideOutcome.Decided(List.of(new Event.ReinforcementCardPlaced(
                place.order(), place.player(), side, place.skirmishIndex(), place.card(),
                mustPlayFaceUp(state, catalog, frame, targetSkirmish, side))));
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120} (Step 6) or {@code
     * RuleId.KEY_BG_050} (a Cancel replacement — see {@link #decidePlaceStandardCard}'s own
     * dual-context Javadoc): the skirmish at {@code place.skirmishIndex()} must not already hold a
     * standard card of his own. Draws the top card of his own Combat deck, discarding and redrawing
     * every reinforcement in a row ({@code BTL-BG-120}'s singleton cascade) until a standard card
     * appears, reshuffling from his discard pile ({@code RCH-BG-080}) whenever the draw pile itself
     * runs out mid-cascade. {@code RCH-BG-080} gap-fix: refused up front via {@code
     * Rejection.NoStandardCombatCardRemaining} if no standard card exists anywhere in his combined
     * draw/discard pool, rather than reshuffling forever looking for one that isn't there.
     */
    static Decider.DecideOutcome decidePlaceCombatCardFromDeck(
            GameState state, Catalog catalog, Command.PlaceCombatCardFromDeck place) {
        PlacementContext check = currentCardPlacementContext(
                state, place.order(), place.player(), place.skirmishIndex(), RuleId.BTL_BG_080);
        if (check instanceof PlacementContext.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        PlacementContext.Ok ok = (PlacementContext.Ok) check;
        Frame.BattleFrame frame = ok.frame();
        BattleSide side = ok.side();

        if (place.skirmishIndex() < 0 || place.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(place.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (BattleQuery.hasStandardCard(frame, side, place.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasStandardCard(place.skirmishIndex(), RuleId.BTL_BG_080));
        }

        Player player = state.players().get(place.player());
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> discardPile = new ArrayList<>(player.discardPile());
        if (!anyStandardCardReachable(catalog, drawPile, discardPile)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoStandardCombatCardRemaining(RuleId.RCH_BG_080));
        }
        Rng rng = state.rng();
        CardId standard = null;
        while (standard == null) {
            if (drawPile.isEmpty()) {
                Shuffled<CardId> reshuffled = shuffle(rng, discardPile);
                drawPile = new ArrayList<>(reshuffled.items());
                discardPile = new ArrayList<>();
                rng = reshuffled.next();
            }
            CardId drawn = drawPile.remove(0);
            if (CombatCardQuery.asStandard(catalog, drawn).isPresent()) {
                standard = drawn;
            } else {
                discardPile.add(drawn);
            }
        }
        Skirmish targetSkirmish = frame.skirmishes().get(place.skirmishIndex());
        Event.CombatCardPlacedFromDeck placed = new Event.CombatCardPlacedFromDeck(
                place.order(), place.player(), side, place.skirmishIndex(), standard,
                TreePVector.from(drawPile), HashTreePSet.from(discardPile), rng,
                mustPlayFaceUp(state, catalog, frame, targetSkirmish, side));
        if (!ok.replacement()) {
            return new Decider.DecideOutcome.Decided(List.of(placed));
        }
        Skirmish effective = withStandardCard(targetSkirmish, side, standard, true, placed.faceUp());
        return new Decider.DecideOutcome.Decided(fulfillCancelReplacement(
                state, catalog, frame, place.order(), place.skirmishIndex(), side, placed, effective));
    }

    /**
     * (Adaptive Strategy) {@code EventCardEffect.OffersDrawTwoChooseOneFromDeck}'s own
     * "draw 2, look at them" half — legal only where an ordinary {@link
     * #decidePlaceCombatCardFromDeck} would be (the Cancel-replacement path, {@code
     * RuleId.KEY_BG_050}, is out of scope: Adaptive Strategy's own printed text is "when playing a
     * Combat card directly from your deck," the ordinary Step 6 action, not a Hallucination
     * replacement). Draws two standard cards via the same singleton reinforcement-skip cascade
     * {@link #decidePlaceCombatCardFromDeck} uses, run twice in a row, into {@code
     * Frame.BattleFrame.pendingAdaptiveDraw} — neither is placed yet. {@code RuleId.RCH_BG_080}
     * gap-fix: each of the two draws is refused via {@code Rejection.NoStandardCombatCardRemaining}
     * if no standard card is reachable in the then-current draw/discard pool at the moment that
     * draw starts — checked per draw, not once upfront, since finding the first candidate removes a
     * real standard card from the pool the second draw searches next.
     */
    static Decider.DecideOutcome decideUseAdaptiveStrategy(GameState state, Catalog catalog, Command.UseAdaptiveStrategy use) {
        PlacementContext check = currentCardPlacementContext(
                state, use.order(), use.player(), use.skirmishIndex(), RuleId.BTL_BG_080);
        if (check instanceof PlacementContext.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        PlacementContext.Ok ok = (PlacementContext.Ok) check;
        if (ok.replacement()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.EventCardNotHeld(use.card(), RuleId.BTL_BG_080));
        }
        Frame.BattleFrame frame = ok.frame();
        BattleSide side = ok.side();

        if (use.skirmishIndex() < 0 || use.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(use.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (BattleQuery.hasStandardCard(frame, side, use.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyHasStandardCard(use.skirmishIndex(), RuleId.BTL_BG_080));
        }
        if (frame.pendingAdaptiveDraw().isPresent()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoAdaptiveStrategyChoicePending(RuleId.BTL_BG_080));
        }
        Optional<EventCardId> active = EventCardTurnQuery.activeStrategyCard(state, catalog, use.player());
        boolean grantsAdaptive = active.isPresent() && active.get().equals(use.card())
                && catalog.eventCards().get(use.card()).effects().stream()
                        .anyMatch(effect -> effect instanceof EventCardEffect.OffersDrawTwoChooseOneFromDeck);
        if (!grantsAdaptive) {
            return new Decider.DecideOutcome.Refused(new Rejection.EventCardNotHeld(use.card(), RuleId.BTL_BG_080));
        }

        Player player = state.players().get(use.player());
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> discardPile = new ArrayList<>(player.discardPile());
        Rng rng = state.rng();
        CardId[] candidates = new CardId[2];
        for (int i = 0; i < 2; i++) {
            if (!anyStandardCardReachable(catalog, drawPile, discardPile)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.NoStandardCombatCardRemaining(RuleId.RCH_BG_080));
            }
            CardId standard = null;
            while (standard == null) {
                if (drawPile.isEmpty()) {
                    Shuffled<CardId> reshuffled = shuffle(rng, discardPile);
                    drawPile = new ArrayList<>(reshuffled.items());
                    discardPile = new ArrayList<>();
                    rng = reshuffled.next();
                }
                CardId drawnCard = drawPile.remove(0);
                if (CombatCardQuery.asStandard(catalog, drawnCard).isPresent()) {
                    standard = drawnCard;
                } else {
                    discardPile.add(drawnCard);
                }
            }
            candidates[i] = standard;
        }

        Event.AdaptiveStrategyCardsDrawn drawn = new Event.AdaptiveStrategyCardsDrawn(
                use.order(), use.player(), side, use.skirmishIndex(), use.card(), candidates[0], candidates[1],
                TreePVector.from(drawPile), HashTreePSet.from(discardPile), rng);
        return new Decider.DecideOutcome.Decided(List.of(drawn));
    }

    /**
     * (Adaptive Strategy) {@code EventCardEffect.OffersDrawTwoChooseOneFromDeck}'s own
     * "choose 1 to play and 1 to discard" half: {@code choose.chosen()} must be one of {@code
     * Frame.BattleFrame.pendingAdaptiveDraw}'s own two candidates, open for {@code choose.player()}
     * 's own side at exactly {@code choose.skirmishIndex()}.
     */
    static Decider.DecideOutcome decideChooseAdaptiveStrategyCard(
            GameState state, Catalog catalog, Command.ChooseAdaptiveStrategyCard choose) {
        BattleFrameCheck battleCheck = currentBattleFrame(state, choose.order());
        if (battleCheck instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) battleCheck).frame();
        Optional<BattleSide> side = sideOf(frame, choose.player());
        if (side.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotABattleParticipant(choose.player(), RuleId.BTL_BG_080));
        }
        Optional<AdaptiveStrategyDraw> pending = frame.pendingAdaptiveDraw();
        if (pending.isEmpty() || pending.get().side() != side.get()
                || pending.get().skirmishIndex() != choose.skirmishIndex()
                || !pending.get().isCandidate(choose.chosen())) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoAdaptiveStrategyChoicePending(RuleId.BTL_BG_080));
        }

        CardId discarded = pending.get().other(choose.chosen());
        Skirmish targetSkirmish = frame.skirmishes().get(choose.skirmishIndex());
        Event.AdaptiveStrategyCardChosen chosen = new Event.AdaptiveStrategyCardChosen(
                choose.order(), choose.player(), side.get(), choose.skirmishIndex(), choose.chosen(), discarded,
                mustPlayFaceUp(state, catalog, frame, targetSkirmish, side.get()));
        return new Decider.DecideOutcome.Decided(List.of(chosen));
    }

    /**
     * {@code RuleId.BTL_BG_070} (Step 6): {@code unplace.player()} must be whichever side
     * {@code frame.awaiting()} currently names; {@code unplace.slot()} of the skirmish at {@code
     * unplace.skirmishIndex()} must currently hold one of his own hand-placed cards — rejected
     * against a {@code CombatCardSlot.STANDARD} slot filled by {@code
     * Command.PlaceCombatCardFromDeck} (Decision 11: committed the moment it's drawn).
     */
    static Decider.DecideOutcome decideUnplaceCombatCard(GameState state, Command.UnplaceCombatCard unplace) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, unplace.order(), unplace.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (unplace.skirmishIndex() < 0 || unplace.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(unplace.skirmishIndex(), RuleId.BTL_BG_070));
        }
        Skirmish.CardPlacement placement = frame.skirmishes().get(unplace.skirmishIndex()).cardsOf(side);
        Optional<CardId> card = unplace.slot() == CombatCardSlot.STANDARD
                ? placement.standard() : placement.reinforcement();
        if (card.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.CombatCardSlotEmpty(
                    unplace.skirmishIndex(), unplace.slot(), RuleId.BTL_BG_070));
        }
        if (unplace.slot() == CombatCardSlot.STANDARD && placement.standardFromDeck()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.CannotUnplaceCardPlayedFromDeck(unplace.skirmishIndex(), RuleId.BTL_BG_080));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.CombatCardUnplaced(
                unplace.order(), unplace.player(), side, unplace.skirmishIndex(), unplace.slot(), card.get())));
    }

    /**
     * {@code RuleId.BTL_BG_070}/{@code RuleId.CBT_BG_120} (Step 6): {@code confirm.player()}
     * must be whichever side {@code frame.awaiting()} currently names; every one of his own
     * skirmishes must already hold a standard card ({@code BattleQuery.cardPlacementComplete}). The
     * attacker's confirmation hands {@code awaiting} to the defender; the defender's confirmation
     * closes Step 6 and opens {@code BattleStep.RESOLVE_SKIRMISHES}, with {@code
     * Command.ResolveSkirmish} next and no order-return tail. {@code frame.skirmishes()} can
     * genuinely be empty here (the defender had zero units in the contested area to begin with —
     * an undefended area entered under {@code MOB-BG-060}): {@code Decider}'s own auto-transition
     * loop's {@code BattleDecider.autoTransition} arm treats an empty skirmish list as vacuously
     * fully-resolved and concludes the battle on its very next iteration, the same as it would
     * after any genuinely last skirmish resolves.
     */
    static Decider.DecideOutcome decideConfirmCardPlacement(GameState state, Catalog catalog, Command.ConfirmCardPlacement confirm) {
        AwaitedStepCheck check = currentAwaitedStep(
                state, confirm.order(), confirm.player(), BattleStep.PLACE_COMBAT_CARDS, RuleId.BTL_BG_070);
        if (check instanceof AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((AwaitedStepCheck.Ok) check).side();

        if (!BattleQuery.cardPlacementComplete(frame, side)) {
            return new Decider.DecideOutcome.Refused(new Rejection.CardPlacementIncomplete(RuleId.CBT_BG_120));
        }

        // RuleId.BTL_BG_070, overridden by Ability.ForcesOpponentCardsFirstFaceUp: whichever
        // side placed first this Step 6 (ordinarily the attacker; the reconnaissance-user's own
        // opponent if Advanced Reconnaissance is active) confirming hands off to the other side;
        // the other side confirming closes Step 6.
        BattleSide firstSide = frame.mustPlayCardsFirstFaceUp().orElse(BattleSide.ATTACKER);
        if (side == firstSide) {
            BattleSide otherSide = firstSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
            return new Decider.DecideOutcome.Decided(
                    List.of(new Event.BattleSideAwaited(confirm.order(), otherSide)));
        }

        return new Decider.DecideOutcome.Decided(
                List.of(new Event.BattleStepAdvanced(BattleStep.RESOLVE_SKIRMISHES)));
    }

    /**
     * {@code RuleId.BTL_BG_130} (Step 7): {@code resolve.player()} must be the open {@code
     * Frame.BattleFrame}'s {@code attacker}; no other skirmish may already be mid-resolution
     * ({@code frame.resolvingSkirmish()} empty — its four facets are concurrent, not alternative,
     * so one check covers all of them); {@code resolve.skirmishIndex()} must name a
     * not-yet-resolved skirmish ({@code BattleQuery.isSkirmishResolved}). {@code RuleId.KEY_BG_050}/
     * {@code RuleId.KEY_BG_060} Cancel resolves first (sub-step (a), before any other ability
     * — {@link #resolveCancels}): if it empties a side's own standard slot, that side owes a
     * replacement card and this skirmish pauses right there ({@link
     * Event.CancelReplacementAwaited}), before any values are ever computed. Otherwise reveals both
     * sides' cards and final values ({@link #revealEvent}) against the post-cancel card set, then
     * resolves destruction for whichever side(s) need no {@code GVF-BG-040} target choice — see
     * {@link #continueSkirmishResolution}.
     */
    static Decider.DecideOutcome decideResolveSkirmish(GameState state, Catalog catalog, Command.ResolveSkirmish resolve) {
        BattleFrameCheck check = currentBattleFrame(state, resolve.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.RESOLVE_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.BTL_BG_130));
        }
        if (!resolve.player().equals(frame.attacker())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(frame.attacker(), resolve.player(), RuleId.BTL_BG_130));
        }
        if (frame.resolvingSkirmish().isPresent()) {
            return new Decider.DecideOutcome.Refused(new Rejection.SkirmishResolutionPending(
                    frame.resolvingSkirmish().get().skirmishIndex(), RuleId.BTL_BG_130));
        }
        if (resolve.skirmishIndex() < 0 || resolve.skirmishIndex() >= frame.skirmishes().size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishIndexOutOfRange(resolve.skirmishIndex(), RuleId.BTL_BG_130));
        }
        if (BattleQuery.isSkirmishResolved(frame, resolve.skirmishIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SkirmishAlreadyResolved(resolve.skirmishIndex(), RuleId.BTL_BG_130));
        }
        Skirmish skirmish = frame.skirmishes().get(resolve.skirmishIndex());

        CancelResolution cancels = resolveCancels(state, catalog, frame, resolve.skirmishIndex(), skirmish);
        List<Event> events = new ArrayList<>(cancels.events());
        if (!cancels.standardCanceledSides().isEmpty()) {
            events.add(new Event.CancelReplacementAwaited(
                    resolve.order(), resolve.skirmishIndex(), cancels.standardCanceledSides()));
            return new Decider.DecideOutcome.Decided(events);
        }

        Skirmish effective = withCanceledSlotsCleared(skirmish, cancels);
        events.addAll(continueSkirmishResolution(
                state, catalog, frame, resolve.order(), resolve.skirmishIndex(), effective));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.BTL_BG_150}…{@code RuleId.GVF_BG_050}: the shared Step 7 tail once
     * {@code skirmish}'s card set is settled (no pending Cancel replacement) — reveals both sides'
     * cards and final values ({@link #revealEvent}), resolves destruction for whichever side(s) need
     * no {@code GVF-BG-040} target choice, and, if neither does, continues straight into {@code
     * BTL-BG-210}'s end-of-Destroy-Units-step abilities ({@link
     * #resolveEndOfDestroyUnitsThenFinalize}) rather than finalizing immediately. Shared by {@link
     * #decideResolveSkirmish}'s own straight-through path and its Cancel-replacement-fulfilled
     * continuation.
     */
    private static List<Event> continueSkirmishResolution(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish) {
        List<Event> events = new ArrayList<>();
        Event.SkirmishCardsRevealed revealed = revealEvent(state, catalog, frame, order, skirmishIndex, skirmish);
        events.add(revealed);

        PSet<BattleSide> awaiting =
                resolveDestruction(state, catalog, frame, skirmish, revealed, order, skirmishIndex, events);
        if (!awaiting.isEmpty()) {
            events.add(new Event.SkirmishTargetChoiceAwaited(order, skirmishIndex, awaiting));
            return events;
        }
        return continueOrFinalize(state, catalog, frame, order, skirmishIndex, skirmish, events, Optional.empty());
    }

    /**
     * {@code RuleId.GVF_BG_040} (Step 7 sub-step c): {@code choose.player()} must control the
     * side named by the pending skirmish's own {@code awaitingTargetChoice}; {@code choose.target()} must
     * be one of the candidates {@code CombatValueRules.targetOutcome} recomputes for that side (pure
     * given nothing else touches a skirmish's cards or supporting units between {@code
     * Command.ResolveSkirmish} and this command). Destroys {@code choose.target()} for its own
     * controller; once every awaited side has chosen, the skirmish finalizes ({@link
     * #finalizeSkirmish}), otherwise the remaining side is left awaiting.
     */
    static Decider.DecideOutcome decideChooseSkirmishTarget(
            GameState state, Catalog catalog, Command.ChooseSkirmishTarget choose) {
        BattleFrameCheck check = currentBattleFrame(state, choose.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.RESOLVE_SKIRMISHES) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.GVF_BG_040));
        }
        if (frame.resolvingSkirmish().isEmpty()
                || frame.resolvingSkirmish().get().skirmishIndex() != choose.skirmishIndex()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoSkirmishTargetChoicePending(RuleId.GVF_BG_040));
        }
        PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().get();
        Optional<BattleSide> side = sideOf(frame, choose.player());
        if (side.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotABattleParticipant(choose.player(), RuleId.GVF_BG_040));
        }
        if (!pending.awaitingTargetChoice().contains(side.get())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAwaitingTargetChoice(choose.player(), RuleId.GVF_BG_040));
        }

        Skirmish skirmish = frame.skirmishes().get(choose.skirmishIndex());
        BattleSide pendingSide = side.get();
        BattleSide attackingSide = pendingSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        UnitId attackingFrontLine = attackingSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        UnitId pendingFrontLine = pendingSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        PlayerId pendingController = pendingSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        Set<UnitId> pendingSupport = ownSupportingUnits(state, skirmish, pendingController);

        CombatValueRules.CapabilityOverrides overrides = capabilityOverridesFor(state, catalog, frame, skirmish);
        CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(
                catalog, attackingFrontLine, pendingFrontLine, pendingSupport, overrides);
        if (!(outcome instanceof CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits choice)
                || !choice.candidates().contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAValidTarget(choose.target(), RuleId.GVF_BG_040));
        }

        List<Event> events = new ArrayList<>();
        destroyOrCloak(
                state, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, pendingSide,
                choose.target(), events);
        PSet<BattleSide> remaining = pending.awaitingTargetChoice().minus(pendingSide);
        if (remaining.isEmpty()) {
            events = continueOrFinalize(
                    state, catalog, frame, frame.order(), choose.skirmishIndex(), skirmish, events, Optional.empty());
            return new Decider.DecideOutcome.Decided(events);
        }
        events.add(new Event.SkirmishTargetChoiceAwaited(choose.order(), choose.skirmishIndex(), remaining));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.BTL_BG_150}/{@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code
     * RuleId.BTL_BG_180} (sub-steps a/b): both sides' revealed cards and frozen final values
     * for the skirmish at {@code skirmishIndex}.
     */
    private static Event.SkirmishCardsRevealed revealEvent(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish) {
        PVector<Ability> attackerActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.ATTACKER);
        PVector<Ability> defenderActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.DEFENDER);
        CombatValueRules.CapabilityOverrides overrides = ValuePipeline.capabilityOverrides(
                skirmish.attackerUnit(), ownSupportingUnits(state, skirmish, frame.attacker()), attackerActive,
                skirmish.defenderUnit(), ownSupportingUnits(state, skirmish, frame.defender()), defenderActive);

        Event.SkirmishCardsRevealed.SideResult attackerResult = sideResult(
                state, catalog, frame, skirmish, BattleSide.ATTACKER, frame.attacker(), skirmish.attackerUnit(),
                skirmish.defenderUnit(), defenderActive, overrides);
        Event.SkirmishCardsRevealed.SideResult defenderResult = sideResult(
                state, catalog, frame, skirmish, BattleSide.DEFENDER, frame.defender(), skirmish.defenderUnit(),
                skirmish.attackerUnit(), attackerActive, overrides);
        return new Event.SkirmishCardsRevealed(order, skirmishIndex, attackerResult, defenderResult);
    }

    /**
     * One side's own {@link Event.SkirmishCardsRevealed.SideResult}, per {@link
     * ValuePipeline#compute}/{@link CombatValueRules#reinforcementEligible}. {@code
     * reinforcementEligible} is computed first: only an eligible reinforcement's {@code
     * abilities} contribute {@code BTL-BG-160} term (3) — the standard card's own term (2) gate
     * ({@code RuleId.BTL_BG_180}) lives inside {@link ValuePipeline#compute} itself, since it needs
     * {@code majorUsed}, which isn't known until the pipeline runs. {@code opposingActiveAbilities}/
     * {@code overrides} are the opposing side's own already-gated active list and the
     * skirmish-wide capability overrides {@link #revealEvent} computed once for both sides.
     */
    private static Event.SkirmishCardsRevealed.SideResult sideResult(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side,
            PlayerId controller, UnitId frontLine, UnitId opposingFrontLine, PVector<Ability> opposingActiveAbilities,
            CombatValueRules.CapabilityOverrides overrides) {
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        CardDef.CombatCard.Standard standard =
                CombatCardQuery.asStandard(catalog, placement.standard().orElseThrow()).orElseThrow();
        Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);
        UnitType opposingType = catalog.units().get(opposingFrontLine.type()).type();

        boolean reinforcementEligible = false;
        PVector<Ability> reinforcementAbilities = TreePVector.empty();
        if (placement.reinforcement().isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement =
                    CombatCardQuery.asReinforcement(catalog, placement.reinforcement().get()).orElseThrow();
            reinforcementEligible = CombatValueRules.reinforcementEligible(reinforcement, frontLine, ownSupport);
            if (reinforcementEligible) {
                reinforcementAbilities = reinforcement.abilities();
            }
        }
        boolean ownBaseInBattleArea =
                ConstructionQuery.hasFriendlyBaseInArea(state, controller, frame.planet(), frame.areaIndex());
        CombatValueRules.SideValues values = ValuePipeline.compute(
                catalog, standard, frontLine, ownSupport, opposingType, opposingFrontLine.type(), standard.abilities(),
                reinforcementAbilities, playAreaAbilitiesFor(state, catalog, frame, side), opposingActiveAbilities,
                overrides, ownBaseInBattleArea, side == BattleSide.ATTACKER);
        // RuleId.SPO_BG_080: a special Mobilize order adds one to the attacker's own final attack
        // value in every skirmish of the battle it starts — a flat, order-level fact rather than a
        // card/technology Ability, so it's applied here directly instead of through ValuePipeline.
        // SpecialOrderQuery.executesAsSpecial (D6/SPO-BW-037): a strategic-area-promoted ordinary
        // Mobilize order gets this bonus too, not just a genuinely gold one.
        int finalAttack = values.finalAttack()
                + (side == BattleSide.ATTACKER && SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet()) ? 1 : 0);

        return new Event.SkirmishCardsRevealed.SideResult(
                placement.standard().orElseThrow(), placement.reinforcement(), reinforcementEligible,
                values.majorUsed(), finalAttack, values.finalHealth());
    }

    /**
     * {@code side}'s own currently-active abilities for {@code skirmish}: the standard
     * card's own {@code RuleId.BTL_BG_180}-gated list, plus the reinforcement's if {@code
     * CombatValueRules.reinforcementEligible} holds, plus each present unit's own printed {@link
     * #innateAbilitiesFor} — the same {@link ValuePipeline#activeAbilities} gate {@link
     * #sideResult} itself feeds into {@link ValuePipeline#compute}, exposed standalone so callers
     * that need a side's active list without a full value computation (capability overrides,
     * end-of-Destroy-Units abilities, cloak/detector checks) don't have to derive it from a
     * {@code SideResult} indirectly.
     */
    private static PVector<Ability> activeAbilitiesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        CardDef.CombatCard.Standard standard =
                CombatCardQuery.asStandard(catalog, placement.standard().orElseThrow()).orElseThrow();
        Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);

        PVector<Ability> reinforcementAbilities = TreePVector.empty();
        if (placement.reinforcement().isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement =
                    CombatCardQuery.asReinforcement(catalog, placement.reinforcement().get()).orElseThrow();
            if (CombatValueRules.reinforcementEligible(reinforcement, frontLine, ownSupport)) {
                reinforcementAbilities = reinforcement.abilities();
            }
        }
        return ValuePipeline.activeAbilities(
                standard, frontLine, standard.abilities(), reinforcementAbilities,
                playAreaAbilitiesFor(state, catalog, frame, side))
                .plusAll(innateAbilitiesFor(state, catalog, frontLine, ownSupport));
    }

    /**
     * {@code RuleId.KEY_BG_040} (Science Vessel's own printed Detector trait): {@code frontLine}'s
     * and each of {@code support}'s own catalog-printed {@code UnitDef.abilities} — unconditional
     * and ungated the same way {@link #playAreaAbilitiesFor}'s abilities are, since a unit's own
     * printed trait needs no {@code BTL-BG-180} icon match or reinforcement-eligibility check the
     * way a Combat card's own {@code abilities()} do. {@code RuleId.KEY_BW_250} (BW8.1, Lurker/Dark
     * Templar's own printed Cloaking): this is the same pool, so a printed {@code
     * Ability.GrantsCloaking} entry reaches {@link #isCloakedAndUndetected} with no card in play at
     * all needed to grant it — no separate branch exists or is needed for the Brood War case.
     * {@code RuleId.KEY_BW_280} (BW8.2, Zerg Scourge's own Sacrifice overlay): {@link UnitDefQuery
     * #of} rather than a plain {@code catalog.units().get(...)} read, since Scourge's Sacrifice
     * trait lives on its {@code broodWarUnitOverlays()} entry, not its base one — the one call site
     * this milestone wires the overlay accessor into (see that class's own Javadoc).
     */
    private static PVector<Ability> innateAbilitiesFor(
            GameState state, Catalog catalog, UnitId frontLine, Set<UnitId> support) {
        boolean broodWar = state.ruleset().broodWar();
        PVector<Ability> result =
                TreePVector.<Ability>from(UnitDefQuery.of(catalog, broodWar, frontLine.type()).abilities());
        for (UnitId unit : support) {
            result = result.plusAll(TreePVector.<Ability>from(UnitDefQuery.of(catalog, broodWar, unit.type()).abilities()));
        }
        return result;
    }

    /**
     * {@code KEY-BG-130}: {@code side}'s own controller's currently-owned {@code
     * TechnologyOutcome.PermanentPlayAreaEffect} abilities (Defense Matrix, Cloaking Field,
     * Metabolic Boost, Parasite) — unlike a Combat card's, these apply for as long as the
     * technology stays in {@code Player.playAreaTechnologies}, not just one skirmish, so they carry
     * no {@code BTL-BG-180} icon gate of their own ({@link ValuePipeline#activeAbilities} appends
     * them ungated). {@code frame.battleWideBonus()} (Flawless Defense/Attack Plan) is folded
     * in the same ungated way — a whole-battle Event-card grant is no less permanent, for the
     * purposes of this one battle, than an owned Technology card.
     */
    private static PVector<Ability> playAreaAbilitiesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, BattleSide side) {
        PlayerId player = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        PVector<Ability> abilities = BattleQuery.playAreaAbilitiesFor(state, catalog, player);
        Ability.GrantsBattleWideBonus bonus = frame.battleWideBonus().get(side);
        return bonus == null ? abilities : abilities.plus(bonus);
    }

    /**
     * {@code RuleId.GVF_BG_020}: the skirmish-wide capability overrides Lockdown/Dark Swarm
     * currently impose, recomputed fresh from {@code state}/{@code skirmish} — the same
     * "recompute, don't persist" treatment {@link #endOfDestroyUnitsAbilities} already gives a
     * side's active abilities.
     */
    private static CombatValueRules.CapabilityOverrides capabilityOverridesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish) {
        PVector<Ability> attackerActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.ATTACKER);
        PVector<Ability> defenderActive = activeAbilitiesFor(state, catalog, frame, skirmish, BattleSide.DEFENDER);
        return ValuePipeline.capabilityOverrides(
                skirmish.attackerUnit(), ownSupportingUnits(state, skirmish, frame.attacker()), attackerActive,
                skirmish.defenderUnit(), ownSupportingUnits(state, skirmish, frame.defender()), defenderActive);
    }

    /**
     * {@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050} (sub-step c): resolves both directions of the
     * skirmish at once — attacker's front-line targeting the defender's side, and vice versa —
     * appending an {@link Event.UnitDestroyed} immediately for whichever side(s) need no choice
     * ({@code RuleId.GVF_BG_030}/{@code RuleId.GVF_BG_050}), and returning the {@link BattleSide}s (named by whichever
     * controller owns the endangered units) still owing a {@code Command.ChooseSkirmishTarget}.
     */
    private static PSet<BattleSide> resolveDestruction(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish,
            Event.SkirmishCardsRevealed revealed, OrderId order, int skirmishIndex, List<Event> events) {
        PSet<BattleSide> awaiting = HashTreePSet.empty();
        CombatValueRules.CapabilityOverrides overrides = capabilityOverridesFor(state, catalog, frame, skirmish);

        if (revealed.attacker().finalAttack() >= revealed.defender().finalHealth()) {
            Set<UnitId> defenderSupport = ownSupportingUnits(state, skirmish, frame.defender());
            CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(
                    catalog, skirmish.attackerUnit(), skirmish.defenderUnit(), defenderSupport, overrides);
            if (outcome instanceof CombatValueRules.TargetOutcome.DestroyFrontLine) {
                destroyOrCloak(
                        state, catalog, frame, order, skirmishIndex, skirmish, BattleSide.DEFENDER,
                        skirmish.defenderUnit(), events);
            } else if (outcome instanceof CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits) {
                awaiting = awaiting.plus(BattleSide.DEFENDER);
            }
        }
        if (revealed.defender().finalAttack() >= revealed.attacker().finalHealth()) {
            Set<UnitId> attackerSupport = ownSupportingUnits(state, skirmish, frame.attacker());
            CombatValueRules.TargetOutcome outcome = CombatValueRules.targetOutcome(
                    catalog, skirmish.defenderUnit(), skirmish.attackerUnit(), attackerSupport, overrides);
            if (outcome instanceof CombatValueRules.TargetOutcome.DestroyFrontLine) {
                destroyOrCloak(
                        state, catalog, frame, order, skirmishIndex, skirmish, BattleSide.ATTACKER,
                        skirmish.attackerUnit(), events);
            } else if (outcome instanceof CombatValueRules.TargetOutcome.ChooseAmongSupportingUnits) {
                awaiting = awaiting.plus(BattleSide.ATTACKER);
            }
        }
        return awaiting;
    }

    /**
     * {@code RuleId.KEY_BG_020}/{@code RuleId.KEY_BG_030}: {@code victim}, controlled by
     * {@code victimSide}, would be destroyed — appends an ordinary {@link Event.UnitDestroyed}
     * unless {@code victim} is cloaked and undetected ({@link #isCloakedAndUndetected}) and its
     * controller has at least one legal withdrawal destination ({@link
     * #hasFriendlyOrEmptyAreaOtherThan}, the same existence check {@link #hasAnyRetreatDestination}
     * uses for {@code BTL-BG-300}), in which case it appends {@link Event.CloakWithdrawalAwaited}
     * instead — his own {@code Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal} decides
     * what actually happens to it. {@code RuleId.KEY_BG_030}: with no eligible destination anywhere,
     * cloaking has nothing left to offer, so this destroys {@code victim} after all rather than
     * opening a decision with no legal answer. {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220}:
     * either way, also credits the opposing side ({@code destroyingSide}) with {@link
     * Event.SplashTriggerCredited} — a cloak withdrawal still triggers splash, per {@code
     * KEY-BG-220}.
     */
    private static void destroyOrCloak(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish, BattleSide victimSide, UnitId victim, List<Event> events) {
        PlayerId controller = victimSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        BattleSide destroyingSide = victimSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        if (isCloakedAndUndetected(state, catalog, frame, skirmish, victimSide, victim)
                && hasFriendlyOrEmptyAreaOtherThan(state, catalog, controller, frame.planet(), frame.areaIndex())) {
            events.add(new Event.CloakWithdrawalAwaited(order, skirmishIndex, victimSide, victim));
            events.add(new Event.SplashTriggerCredited(order, skirmishIndex, destroyingSide));
            return;
        }
        events.add(new Event.UnitDestroyed(controller, victim));
        events.add(new Event.SplashTriggerCredited(order, skirmishIndex, destroyingSide));
    }

    /**
     * {@code RuleId.KEY_BG_020}/{@code RuleId.KEY_BG_040}: whether {@code
     * victim} currently has cloaking active — one of {@code victimSide}'s own active {@code
     * Ability.GrantsCloaking} abilities names a matching unit type, or {@code
     * Ability.GrantsCloakingIfSupportingUnitPresent} (Cloaking Field — Protoss) does and its own
     * required supporting unit (an Arbiter) is present — and is not detected: the opposing side has
     * no active {@code Ability.GrantsDetector} (one such ability anywhere on that side cancels every
     * one of {@code victimSide}'s own cloaked units in this skirmish, {@code KEY-BG-040}'s own "one
     * front-line or supporting unit with detector suffices"), no active {@code
     * Ability.GrantsDetectorIfUnitPresent} (Parasite) whose own required unit (a Queen) is present,
     * and hasn't triggered a whole-battle Detector grant ({@code Frame.BattleFrame.
     * battleWideDetector}, Observers/Scanner Sweep).
     */
    private static boolean isCloakedAndUndetected(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide victimSide,
            UnitId victim) {
        PlayerId ownController = victimSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, ownController);
        PVector<Ability> own = activeAbilitiesFor(state, catalog, frame, skirmish, victimSide);
        boolean cloaked = false;
        for (Ability ability : HookRegistry.at(HookPoint.GRANT_KEYWORD, own)) {
            if (ability instanceof Ability.GrantsCloaking grants && grants.targets().matches(victim.type())) {
                cloaked = true;
            } else if (ability instanceof Ability.GrantsCloakingIfSupportingUnitPresent grants
                    && grants.targets().matches(victim.type())
                    && hasUnitOfType(ownSupport, grants.requiredSupportingUnit())) {
                cloaked = true;
            }
        }
        if (!cloaked) {
            return false;
        }
        BattleSide opposingSide = victimSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        return !hasActiveDetector(state, catalog, frame, skirmish, opposingSide);
    }

    /**
     * {@code RuleId.KEY_BG_040}: whether {@code side} currently has Detector active in {@code
     * skirmish} — a whole-battle grant ({@code Frame.BattleFrame.battleWideDetector}, {@code
     * BTL-BG-030}'s Observers/Scanner Sweep) or one of {@code side}'s own currently-active {@code
     * Ability.GrantsDetector}/{@code GrantsDetectorIfUnitPresent} (Parasite, gated on its own
     * required unit's presence)/{@code GrantsDetectorIfOwnBaseInArea} ({@code RuleId.MOD_BG_040},
     * Air Support's Cloaking Detector — gated on a base in the battle's own area, the only
     * one of the three whose condition isn't itself part of {@code active}'s already-gated list).
     * Shared by {@link #isCloakedAndUndetected}'s own opposing-side check and Spider Mines'
     * own {@code Ability.Splash.requiresOpposingLacksDetector} gate.
     */
    private static boolean hasActiveDetector(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        if (frame.battleWideDetector().contains(side)) {
            return true;
        }
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        Set<UnitId> support = ownSupportingUnits(state, skirmish, controller);
        PVector<Ability> active = activeAbilitiesFor(state, catalog, frame, skirmish, side);
        for (Ability ability : HookRegistry.at(HookPoint.GRANT_KEYWORD, active)) {
            if (ability instanceof Ability.GrantsDetector) {
                return true;
            }
            if (ability instanceof Ability.GrantsDetectorIfUnitPresent grants
                    && (grants.requiredUnit().matches(frontLine.type()) || anyUnitMatches(support, grants.requiredUnit()))) {
                return true;
            }
            if (ability instanceof Ability.GrantsDetectorIfOwnBaseInArea
                    && ConstructionQuery.hasFriendlyBaseInArea(state, controller, frame.planet(), frame.areaIndex())) {
                return true;
            }
        }
        return false;
    }

    /** Whether any unit in {@code units} is exactly {@code type} — Cloaking Field's own presence gate. */
    private static boolean hasUnitOfType(Set<UnitId> units, UnitDefId type) {
        return units.stream().anyMatch(unit -> unit.type().equals(type));
    }

    /** Whether any unit in {@code units} matches {@code icons} — Parasite's own presence gate. */
    private static boolean anyUnitMatches(Set<UnitId> units, UnitIconSet icons) {
        return units.stream().anyMatch(unit -> icons.matches(unit.type()));
    }

    /**
     * {@code RuleId.BTL_BG_210}: once a skirmish's own destruction/target-choice/cloak-
     * withdrawal decisions are all settled, continues into {@link
     * #resolveEndOfDestroyUnitsThenFinalize}; otherwise returns {@code events} unchanged, still
     * waiting. "Settled" means: no {@link Event.CloakWithdrawalAwaited} was just appended to {@code
     * events} this call, and {@code frame}'s own (pre-this-call) {@code pending}'s
     * {@code awaitingCloakWithdrawal} — minus {@code justResolvedCloakSide}, if this call is itself
     * resolving one side's decision — is empty. Shared by {@link #continueSkirmishResolution}'s own
     * tail, {@link #decideChooseSkirmishTarget}'s own {@code remaining.isEmpty()} tail, and {@code
     * Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal}'s own tail — the one seam where
     * every path that can possibly finish a skirmish's Step 7 resolution converges.
     */
    private static List<Event> continueOrFinalize(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish, List<Event> events, Optional<BattleSide> justResolvedCloakSide) {
        for (Event event : events) {
            if (event instanceof Event.CloakWithdrawalAwaited) {
                return events;
            }
        }
        PMap<BattleSide, UnitId> stillPendingCloak = frame.resolvingSkirmish()
                .map(PendingBattleDecision.SkirmishResolution::awaitingCloakWithdrawal).orElse(HashTreePMap.empty());
        if (justResolvedCloakSide.isPresent()) {
            stillPendingCloak = stillPendingCloak.minus(justResolvedCloakSide.get());
        }
        if (!stillPendingCloak.isEmpty()) {
            return events;
        }
        Set<UnitId> destroyed = destroyedUnitsSoFar(events);
        return resolveEndOfDestroyUnitsThenFinalize(
                state, catalog, frame, order, skirmishIndex, skirmish, destroyed, BattleSide.ATTACKER, events);
    }

    /** {@code controller}'s own units among {@code skirmish.supportingUnits()} — both sides share the one unsplit set. */
    private static Set<UnitId> ownSupportingUnits(GameState state, Skirmish skirmish, PlayerId controller) {
        Set<UnitId> result = new HashSet<>();
        for (UnitId unit : skirmish.supportingUnits()) {
            Unit entity = state.units().get(unit);
            if (entity != null && entity.id().owner().equals(controller)) {
                result.add(unit);
            }
        }
        return result;
    }

    /**
     * {@code RuleId.BTL_BG_130}/{@code RuleId.BTL_BG_230} (sub-step c close-out): appends
     * {@link Event.SkirmishResolved} to {@code events} and returns — does not itself check whether
     * this was the battle's last unresolved skirmish. {@code Decider}'s own auto-transition loop's
     * {@code BattleDecider.autoTransition} arm picks that up uniformly on its next iteration,
     * re-reading {@code BattleQuery.unresolvedSkirmishIndices} against the now-applied state.
     * {@code RuleId.BTL_BG_140}'s three sub-steps ((a) reveal, (b) compare values, (c) destroy units
     * and discard cards) span {@link #decideResolveSkirmish}/{@link #decideChooseSkirmishTarget} as
     * a whole: (a)/(b) are {@link #revealEvent}'s {@code Event.SkirmishCardsRevealed}, (c) is
     * {@link #resolveDestruction}'s destruction plus this method's own {@code Event.SkirmishResolved}
     * discard.
     *
     * <p>{@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_160}: {@code skirmish} is the
     * caller's own already-correct effective view (not re-derived from {@code state}, which a
     * Cancel replacement's own local {@code effective} skirmish never gets folded back into before
     * this runs) — the same "local view, not a fresh state read" treatment every other Step 7 helper
     * in this class already gives it. Splash-trigger crediting reads {@code
     * skirmish.splashTriggeredBy()} (accurate for a cross-call resume, e.g. Spawn Broodling's own
     * pause) unioned with {@link #splashCreditedThisCall}'s own scan of {@code events} (accurate for
     * same-call credits — a Cancel replacement's own local {@code effective} skirmish, like {@code
     * state}, never gets one folded back in either).
     */
    private static List<Event> finalizeSkirmish(
            Catalog catalog, GameState state, Frame.BattleFrame frame, Skirmish skirmish, OrderId order,
            int skirmishIndex, List<Event> events) {
        PSet<BattleSide> splashTriggeredBy =
                skirmish.splashTriggeredBy().plusAll(splashCreditedThisCall(events, skirmishIndex));
        PVector<TriggeredSplash> triggered =
                evaluateSplashTriggers(state, catalog, frame, skirmish, splashTriggeredBy);
        events.add(new Event.SkirmishResolved(
                order, skirmishIndex, cardsReturningToTechnologyDeck(catalog, skirmish), triggered));
        return events;
    }

    /** {@code Event.SplashTriggerCredited} entries in {@code events} naming {@code skirmishIndex} — this call's own same-skirmish splash credits. */
    private static PSet<BattleSide> splashCreditedThisCall(List<Event> events, int skirmishIndex) {
        PSet<BattleSide> sides = HashTreePSet.empty();
        for (Event event : events) {
            if (event instanceof Event.SplashTriggerCredited credited && credited.skirmishIndex() == skirmishIndex) {
                sides = sides.plus(credited.side());
            }
        }
        return sides;
    }

    /**
     * {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_160}/{@code RuleId.BTL_BG_180}: every
     * {@code engine.state.TriggeredSplash.CardTriggered} entry {@code skirmish} triggers this call,
     * both sides in turn.
     */
    private static PVector<TriggeredSplash> evaluateSplashTriggers(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish,
            PSet<BattleSide> splashTriggeredBy) {
        List<TriggeredSplash> triggered = new ArrayList<>();
        triggered.addAll(splashTriggersFor(state, catalog, frame, skirmish, BattleSide.ATTACKER, splashTriggeredBy));
        triggered.addAll(splashTriggersFor(state, catalog, frame, skirmish, BattleSide.DEFENDER, splashTriggeredBy));
        return TreePVector.from(triggered);
    }

    /**
     * {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220}: {@code side}'s own {@link
     * #splashCandidatesFor} that actually trigger — {@code splash.triggersWithoutDestruction()}
     * (Plague's own override) or {@code splashTriggeredBy.contains(side)} ({@code KEY-BG-150},
     * crediting a cloak withdrawal per {@code KEY-BG-220} — see {@code
     * engine.state.Skirmish.splashTriggeredBy}'s own Javadoc), every one of {@code splash}'s own
     * {@code engine.catalog.GainCondition}s holds ({@code engine.effect.ValuePipeline#conditionsHold},
     * the identical evaluator {@link Ability.Gain} uses), and — if {@code splash.
     * requiresOpposingLacksDetector()} (Spider Mines) — the opposing side currently has no
     * active Detector ({@link #hasActiveDetector}).
     */
    private static List<TriggeredSplash> splashTriggersFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side,
            PSet<BattleSide> splashTriggeredBy) {
        boolean destroyedOpposingUnit = splashTriggeredBy.contains(side);
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        UnitId opposingFrontLine = side == BattleSide.ATTACKER ? skirmish.defenderUnit() : skirmish.attackerUnit();
        Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);
        UnitType opposingFrontLineType = catalog.units().get(opposingFrontLine.type()).type();
        boolean ownBaseInBattleArea =
                ConstructionQuery.hasFriendlyBaseInArea(state, controller, frame.planet(), frame.areaIndex());
        boolean isAttacker = side == BattleSide.ATTACKER;
        BattleSide opposingSide = side == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;

        List<TriggeredSplash> triggered = new ArrayList<>();
        for (SplashCandidate candidate : splashCandidatesFor(state, catalog, frame, skirmish, side)) {
            Ability.Splash splash = candidate.ability();
            if (!splash.triggersWithoutDestruction() && !destroyedOpposingUnit) {
                continue;
            }
            if (!ValuePipeline.conditionsHold(catalog, splash.conditions(), frontLine, ownSupport,
                    opposingFrontLineType, opposingFrontLine.type(), ownBaseInBattleArea, isAttacker)) {
                continue;
            }
            if (splash.requiresOpposingLacksDetector() && hasActiveDetector(state, catalog, frame, skirmish, opposingSide)) {
                continue;
            }
            triggered.add(new TriggeredSplash.CardTriggered(side, candidate.card()));
        }
        return triggered;
    }

    /** One of {@code side}'s own placed cards and its own {@code Ability.Splash} — see {@link #splashCandidatesFor}. */
    private record SplashCandidate(CardId card, Ability.Splash ability) {
    }

    /**
     * {@code RuleId.BTL_BG_180}: {@code side}'s own currently-active {@code Ability.Splash}
     * abilities this skirmish, paired with the card each came from — the standard card's own (gated
     * by the icon match every other standard ability already needs) and the reinforcement's (gated
     * by {@code CombatValueRules.reinforcementEligible}), mirroring {@link #activeAbilitiesFor}'s own
     * gating exactly but keeping each ability's own {@code CardId} rather than merging into one flat
     * list — {@code KEY-BG-210}'s own "goes to its owner's discard pile" needs the specific card.
     * Play-area technologies are deliberately not scanned: no shipped one carries {@code
     * Ability.Splash}, and {@code KEY-BG-210} presumes a card to discard, which a play-area ability
     * (permanent, not placed into any one skirmish) does not have.
     */
    private static List<SplashCandidate> splashCandidatesFor(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        PlayerId controller = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        UnitId frontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);

        List<SplashCandidate> candidates = new ArrayList<>();
        CardDef.CombatCard.Standard standard =
                CombatCardQuery.asStandard(catalog, placement.standard().orElseThrow()).orElseThrow();
        if (standard.matchingUnits().matches(frontLine.type())) {
            addSplashCandidates(standard.abilities(), placement.standard().get(), candidates);
        }
        if (placement.reinforcement().isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement =
                    CombatCardQuery.asReinforcement(catalog, placement.reinforcement().get()).orElseThrow();
            Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);
            if (CombatValueRules.reinforcementEligible(reinforcement, frontLine, ownSupport)) {
                addSplashCandidates(reinforcement.abilities(), placement.reinforcement().get(), candidates);
            }
        }
        return candidates;
    }

    /** Every {@code Ability.Splash} among {@code abilities}, paired with {@code card} — see {@link #splashCandidatesFor}. */
    private static void addSplashCandidates(PVector<Ability> abilities, CardId card, List<SplashCandidate> candidates) {
        for (Ability ability : abilities) {
            if (ability instanceof Ability.Splash splash) {
                candidates.add(new SplashCandidate(card, splash));
            }
        }
    }

    /**
     * {@code RuleId.KEY_BG_120}: among {@code skirmish}'s own placed standard/reinforcement
     * cards (both sides), those carrying {@code Ability.ReturnsToTechnologyDeck} (Increased
     * Carrier/Reaver Capacity, Nuke) — {@code Applier}'s own {@code Event.SkirmishResolved} fold
     * files these into their owner's Technology deck instead of his discard pile. Checked directly
     * against the card's own full ability list, not {@link ValuePipeline#activeAbilities}'s {@code
     * BTL-BG-180} gate: the keyword fires whenever the card was genuinely used, regardless of
     * whether its own major/minor ability applied that particular time.
     */
    private static PSet<CardId> cardsReturningToTechnologyDeck(Catalog catalog, Skirmish skirmish) {
        Set<CardId> result = new HashSet<>();
        addIfReturnsToTechnologyDeck(catalog, skirmish.attackerCards(), result);
        addIfReturnsToTechnologyDeck(catalog, skirmish.defenderCards(), result);
        return HashTreePSet.from(result);
    }

    private static void addIfReturnsToTechnologyDeck(Catalog catalog, Skirmish.CardPlacement placement, Set<CardId> result) {
        placement.standard().ifPresent(id -> addIfReturnsToTechnologyDeck(catalog, id, result));
        placement.reinforcement().ifPresent(id -> addIfReturnsToTechnologyDeck(catalog, id, result));
    }

    private static void addIfReturnsToTechnologyDeck(Catalog catalog, CardId id, Set<CardId> result) {
        PVector<Ability> abilities = CombatCardQuery.abilitiesOf(catalog, id);
        if (abilities.stream().anyMatch(a -> a instanceof Ability.ReturnsToTechnologyDeck)) {
            result.add(id);
        }
    }

    /**
     * {@code RuleId.KEY_BG_050}/{@code RuleId.KEY_BG_060} (sub-step (a)): every card the
     * skirmish's own attacker- or defender-placed cards cancel — {@code {@code Ability.Cancel}}
     * abilities resolve before every other ability, attacker's before defender's ({@code
     * KEY-BG-060}), evaluated strictly in that order against {@code skirmish}'s own placement as it
     * stood when {@code Command.ResolveSkirmish} was submitted (before this call's own results are
     * folded): a Cancel-bearing card the attacker's own Cancel just canceled never itself resolves,
     * the natural consequence of evaluating the attacker's ability first and only then checking
     * whether the defender's own Cancel-bearing slot survived. {@link #standardCanceledSides} names
     * every side owing a replacement.
     */
    private record CancelResolution(PSet<BattleSide> standardCanceledSides, List<Event.CombatCardCanceled> events) {
    }

    /** Which {@code CombatCardSlot} carries a side's own eligible Cancel ability, and what it targets — see {@link #resolveCancels}. */
    private record CancelSource(CombatCardSlot sourceSlot, CombatCardSlot target) {
    }

    private static CancelResolution resolveCancels(
            GameState state, Catalog catalog, Frame.BattleFrame frame, int skirmishIndex, Skirmish skirmish) {
        List<Event.CombatCardCanceled> events = new ArrayList<>();
        PSet<BattleSide> standardCanceled = HashTreePSet.empty();
        Set<CombatCardSlot> victimSlotsCanceledByAttacker = new HashSet<>();

        Optional<CancelSource> attackerSource = eligibleCancelSource(
                state, catalog, skirmish, BattleSide.ATTACKER, skirmish.attackerUnit(), frame.attacker());
        if (attackerSource.isPresent()) {
            CombatCardSlot target = attackerSource.get().target();
            Optional<CardId> victim = cardIn(skirmish.cardsOf(BattleSide.DEFENDER), target);
            if (victim.isPresent()) {
                events.add(new Event.CombatCardCanceled(
                        frame.order(), skirmishIndex, BattleSide.DEFENDER, target, victim.get()));
                victimSlotsCanceledByAttacker.add(target);
                if (target == CombatCardSlot.STANDARD) {
                    standardCanceled = standardCanceled.plus(BattleSide.DEFENDER);
                }
            }
        }

        Optional<CancelSource> defenderSource = eligibleCancelSource(
                state, catalog, skirmish, BattleSide.DEFENDER, skirmish.defenderUnit(), frame.defender());
        if (defenderSource.isPresent() && !victimSlotsCanceledByAttacker.contains(defenderSource.get().sourceSlot())) {
            CombatCardSlot target = defenderSource.get().target();
            Optional<CardId> victim = cardIn(skirmish.cardsOf(BattleSide.ATTACKER), target);
            if (victim.isPresent()) {
                events.add(new Event.CombatCardCanceled(
                        frame.order(), skirmishIndex, BattleSide.ATTACKER, target, victim.get()));
                if (target == CombatCardSlot.STANDARD) {
                    standardCanceled = standardCanceled.plus(BattleSide.ATTACKER);
                }
            }
        }
        return new CancelResolution(standardCanceled, events);
    }

    /**
     * {@code side}'s own eligible {@code Ability.Cancel} source, if any: the standard card's own
     * ability, gated by {@code RuleId.BTL_BG_180}'s icon match (no shipped card carries Cancel this
     * way, but the gate is general); otherwise the reinforcement card's own ability, gated by {@code
     * RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}'s ordinary eligibility (Hallucination/EMP
     * Shockwave both carry Cancel exactly this way) — an ineligible reinforcement's Cancel never
     * fires, the same "discarded without further effect" treatment every other reinforcement
     * ability already gets.
     */
    private static Optional<CancelSource> eligibleCancelSource(
            GameState state, Catalog catalog, Skirmish skirmish, BattleSide side, UnitId ownFrontLine,
            PlayerId controller) {
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        Optional<CardDef.CombatCard.Standard> standardOpt = placement.standard().isPresent()
                ? CombatCardQuery.asStandard(catalog, placement.standard().get()) : Optional.empty();
        if (standardOpt.isPresent()) {
            CardDef.CombatCard.Standard standard = standardOpt.get();
            Optional<CombatCardSlot> target = cancelTargetOf(standard.abilities());
            if (target.isPresent() && standard.matchingUnits().matches(ownFrontLine.type())) {
                return Optional.of(new CancelSource(CombatCardSlot.STANDARD, target.get()));
            }
        }
        Optional<CardDef.CombatCard.Reinforcement> reinforcementOpt = placement.reinforcement().isPresent()
                ? CombatCardQuery.asReinforcement(catalog, placement.reinforcement().get()) : Optional.empty();
        if (reinforcementOpt.isPresent()) {
            CardDef.CombatCard.Reinforcement reinforcement = reinforcementOpt.get();
            Optional<CombatCardSlot> target = cancelTargetOf(reinforcement.abilities());
            if (target.isPresent()) {
                Set<UnitId> ownSupport = ownSupportingUnits(state, skirmish, controller);
                if (CombatValueRules.reinforcementEligible(reinforcement, ownFrontLine, ownSupport)) {
                    return Optional.of(new CancelSource(CombatCardSlot.REINFORCEMENT, target.get()));
                }
            }
        }
        return Optional.empty();
    }

    /** The {@code Ability.Cancel} target among {@code abilities}, if any. */
    private static Optional<CombatCardSlot> cancelTargetOf(PVector<Ability> abilities) {
        for (Ability ability : abilities) {
            if (ability instanceof Ability.Cancel cancel) {
                return Optional.of(cancel.target());
            }
        }
        return Optional.empty();
    }

    /** {@code placement}'s own card in {@code slot}, if any. */
    private static Optional<CardId> cardIn(Skirmish.CardPlacement placement, CombatCardSlot slot) {
        return slot == CombatCardSlot.STANDARD ? placement.standard() : placement.reinforcement();
    }

    /** {@code skirmish} with every {@code cancels}-named slot cleared back to empty — the local view {@link #continueSkirmishResolution} reveals against. */
    private static Skirmish withCanceledSlotsCleared(Skirmish skirmish, CancelResolution cancels) {
        Skirmish result = skirmish;
        for (Event.CombatCardCanceled event : cancels.events()) {
            result = clearSlot(result, event.side(), event.slot());
        }
        return result;
    }

    /** {@code skirmish} with {@code side}'s own {@code slot} cleared back to empty — mirrors {@code BattleApplier}'s own equivalent fold. */
    private static Skirmish clearSlot(Skirmish skirmish, BattleSide side, CombatCardSlot slot) {
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        Skirmish.CardPlacement updated = slot == CombatCardSlot.STANDARD
                ? new Skirmish.CardPlacement(Optional.empty(), placement.reinforcement(), false, placement.faceUp())
                : new Skirmish.CardPlacement(
                        placement.standard(), Optional.empty(), placement.standardFromDeck(), placement.faceUp());
        return withCardsOf(skirmish, side, updated);
    }

    /** {@code skirmish} with {@code side}'s own standard slot set to {@code card} — the local view a Cancel replacement's own continuation reveals against. */
    private static Skirmish withStandardCard(Skirmish skirmish, BattleSide side, CardId card, boolean fromDeck, boolean faceUp) {
        Skirmish.CardPlacement placement = skirmish.cardsOf(side);
        Skirmish.CardPlacement updated =
                new Skirmish.CardPlacement(Optional.of(card), placement.reinforcement(), fromDeck, faceUp);
        return withCardsOf(skirmish, side, updated);
    }

    private static Skirmish withCardsOf(Skirmish skirmish, BattleSide side, Skirmish.CardPlacement updated) {
        return side == BattleSide.ATTACKER
                ? new Skirmish(
                        skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(), updated,
                        skirmish.defenderCards())
                : new Skirmish(
                        skirmish.attackerUnit(), skirmish.defenderUnit(), skirmish.supportingUnits(),
                        skirmish.attackerCards(), updated);
    }

    /**
     * {@code RuleId.KEY_BG_050}: {@code side}'s own Cancel replacement standard card ({@code
     * placementEvent}) is in — appends it plus {@link Event.CancelReplacementFulfilled}, and, once
     * {@code frame}'s own {@code pending} names nobody else still owing one via {@code
     * awaitingCancelReplacement}, continues this skirmish's Step 7 resolution in this same call
     * against {@code effectiveSkirmish} (the local view reflecting {@code side}'s brand-new card).
     */
    private static List<Event> fulfillCancelReplacement(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            BattleSide side, Event placementEvent, Skirmish effectiveSkirmish) {
        List<Event> events = new ArrayList<>();
        events.add(placementEvent);
        events.add(new Event.CancelReplacementFulfilled(order, skirmishIndex, side));
        PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().orElseThrow();
        PSet<BattleSide> remaining = pending.awaitingCancelReplacement().minus(side);
        if (remaining.isEmpty()) {
            events.addAll(continueSkirmishResolution(state, catalog, frame, order, skirmishIndex, effectiveSkirmish));
        }
        return events;
    }

    /** Every {@link Event.UnitDestroyed}'s own {@code unit} already appended to {@code events} this call. */
    private static Set<UnitId> destroyedUnitsSoFar(List<Event> events) {
        Set<UnitId> destroyed = new HashSet<>();
        for (Event event : events) {
            if (event instanceof Event.UnitDestroyed destroyedEvent) {
                destroyed.add(destroyedEvent.unit());
            }
        }
        return destroyed;
    }

    /**
     * {@code RuleId.BTL_BG_210} ({@code endOfDestroyUnits} timing): resolves {@code skirmish}'s
     * own end-of-Destroy-Units-step abilities (Scourge, Spawn Broodling, Nuke, {@code
     * RuleId.KEY_BW_280} Sacrifice) in
     * {@code startSide}-then-other order ({@code RuleId.BTL_BG_220}: attacker's abilities resolve
     * before defender's — no more specific rule governs this pair, unlike {@code RuleId.KEY_BG_060}'s
     * own Cancel-specific instance of the same principle), then finalizes —
     * unless a Spawn Broodling trigger pauses this skirmish awaiting {@code
     * Command.ChooseEndOfDestroyUnitsCasualty}, in which case this returns immediately with that
     * pause as its own last event, to be resumed by that command with {@code startSide ==
     * DEFENDER} once {@code startSide == ATTACKER}'s own trigger is the one that just paused (a
     * defender's own trigger, resolved second, always has nothing left to hand off to). {@code
     * destroyed} accumulates every unit removed so far this call (not yet reflected in {@code
     * state}), fed by the caller's own already-built destruction events and grown here by Scourge's
     * or Sacrifice's own self-destruct — {@code Ability.Sacrifice} mirrors {@code Ability.Scourge}'s
     * own destroy call but is gated by {@code CombatValueRules#canTarget} (the printed "unless it is
     * unable to attack the opposing front-line unit" carve-out) and carries no opposing-flying-
     * destroy/splash-credit secondary clause. {@code Ability.NukeExtraCasualties}: if the card-playing side's own
     * front-line unit survived, immediately emits {@link Event.ExtraCasualtiesScheduled} rather than
     * destroying anything itself — this event, not a local accumulator, is what survives a possible
     * Spawn Broodling pause on a later side in the very same call (an early {@code return} still
     * carries every event appended so far). {@code events} is the caller's own accumulated
     * list from the very start of this {@code decide} call — not a fresh one — appended to and
     * returned in place: {@link #finalizeSkirmish}'s own {@link #splashCreditedThisCall} scan needs
     * every {@code Event.SplashTriggerCredited} since {@code state} (card placements, the reveal,
     * every destruction), not just whatever this one method call happens to add.
     */
    private static List<Event> resolveEndOfDestroyUnitsThenFinalize(
            GameState state, Catalog catalog, Frame.BattleFrame frame, OrderId order, int skirmishIndex,
            Skirmish skirmish, Set<UnitId> destroyed, BattleSide startSide, List<Event> events) {
        List<BattleSide> sidesToProcess = startSide == BattleSide.ATTACKER
                ? List.of(BattleSide.ATTACKER, BattleSide.DEFENDER) : List.of(BattleSide.DEFENDER);

        for (BattleSide side : sidesToProcess) {
            UnitId ownFrontLine = side == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
            UnitId opposingFrontLine = side == BattleSide.ATTACKER ? skirmish.defenderUnit() : skirmish.attackerUnit();
            PlayerId ownController = side == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
            PlayerId opposingController = side == BattleSide.ATTACKER ? frame.defender() : frame.attacker();

            PVector<Ability> endAbilities = endOfDestroyUnitsAbilities(state, catalog, frame, skirmish, side);
            for (Ability ability : endAbilities) {
                if (ability instanceof Ability.Scourge) {
                    if (!isDestroyed(state, destroyed, ownFrontLine)) {
                        events.add(new Event.UnitDestroyed(ownController, ownFrontLine));
                        destroyed.add(ownFrontLine);
                        UnitType opposingType = catalog.units().get(opposingFrontLine.type()).type();
                        if (opposingType == UnitType.FLYING && !isDestroyed(state, destroyed, opposingFrontLine)) {
                            events.add(new Event.UnitDestroyed(opposingController, opposingFrontLine));
                            destroyed.add(opposingFrontLine);
                            events.add(new Event.SplashTriggerCredited(order, skirmishIndex, side));
                        }
                    }
                } else if (ability instanceof Ability.NukeExtraCasualties) {
                    if (!isDestroyed(state, destroyed, ownFrontLine)) {
                        events.add(new Event.ExtraCasualtiesScheduled(order, side, 2));
                    }
                } else if (ability instanceof Ability.SpawnBroodling spawnBroodling) {
                    PSet<UnitId> candidates = spawnBroodlingCandidates(
                            state, catalog, frame, skirmish, side, spawnBroodling, destroyed);
                    if (!candidates.isEmpty()) {
                        events.add(new Event.EndOfDestroyUnitsCasualtyAwaited(order, skirmishIndex, side));
                        return events;
                    }
                } else if (ability instanceof Ability.MovesWorkerToUnavailablePool) {
                    if (state.players().get(ownController).workerPool().available() > 0) {
                        events.add(new Event.WorkerMovedToUnavailablePool(ownController, order, skirmishIndex));
                    }
                } else if (ability instanceof Ability.Sacrifice) {
                    UnitDef ownDef = catalog.units().get(ownFrontLine.type());
                    UnitType opposingType = catalog.units().get(opposingFrontLine.type()).type();
                    if (!isDestroyed(state, destroyed, ownFrontLine) && CombatValueRules.canTarget(ownDef, opposingType)) {
                        events.add(new Event.UnitDestroyed(ownController, ownFrontLine));
                        destroyed.add(ownFrontLine);
                    }
                }
            }
        }
        return finalizeSkirmish(catalog, state, frame, skirmish, order, skirmishIndex, events);
    }

    /** Whether {@code unit} is already gone — this call's own {@code destroyed} accumulator, or already removed from {@code state}. */
    private static boolean isDestroyed(GameState state, Set<UnitId> destroyed, UnitId unit) {
        return destroyed.contains(unit) || !state.units().containsKey(unit);
    }

    /**
     * {@code side}'s own {@code HookPoint#END_OF_DESTROY_UNITS} abilities, recomputed fresh from
     * {@code state} via {@link #activeAbilitiesFor} (mirrors {@code decideChooseSkirmishTarget}'s
     * own "pure given nothing else touches a skirmish's cards or supporting units" recomputation,
     * rather than threading {@code Event.SkirmishCardsRevealed} across a possible {@code
     * Command.ChooseEndOfDestroyUnitsCasualty} pause boundary).
     */
    private static PVector<Ability> endOfDestroyUnitsAbilities(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide side) {
        return HookRegistry.at(HookPoint.END_OF_DESTROY_UNITS, activeAbilitiesFor(state, catalog, frame, skirmish, side));
    }

    /**
     * {@code ability}'s own eligible casualty pool: {@code abilityOwnerSide}'s opponent's front-line
     * and supporting units present in {@code skirmish}, restricted to {@code UnitType.GROUND} and
     * {@code ability.eligibleTargets()}'s own printed list, excluding anything already destroyed.
     */
    private static PSet<UnitId> spawnBroodlingCandidates(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide abilityOwnerSide,
            Ability.SpawnBroodling ability, Set<UnitId> destroyed) {
        BattleSide opponentSide = abilityOwnerSide == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        UnitId opponentFrontLine = opponentSide == BattleSide.ATTACKER ? skirmish.attackerUnit() : skirmish.defenderUnit();
        PlayerId opponentController = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();

        Set<UnitId> pool = new HashSet<>();
        pool.add(opponentFrontLine);
        pool.addAll(ownSupportingUnits(state, skirmish, opponentController));

        PSet<UnitId> candidates = HashTreePSet.empty();
        for (UnitId unit : pool) {
            if (isDestroyed(state, destroyed, unit)) {
                continue;
            }
            UnitDef def = catalog.units().get(unit.type());
            if (def.type() != UnitType.GROUND || !ability.eligibleTargets().matches(unit.type())) {
                continue;
            }
            candidates = candidates.plus(unit);
        }
        return candidates;
    }

    /**
     * {@code BTL-BG-210} (Spawn Broodling): {@code choose.player()} must control the side
     * opposing the open {@code Frame.BattleFrame.pending}'s own {@code
     * awaitingEndOfDestroyChoice}; {@code choose.target()} must be one of {@link #spawnBroodlingCandidates}'s own
     * recomputed candidates (pure given nothing else touches the skirmish between the trigger and
     * this command). Destroys {@code choose.target()}, then continues resolving any remaining
     * end-of-Destroy-Units abilities ({@code abilityOwner == ATTACKER} hands off to the defender's
     * own; {@code abilityOwner == DEFENDER} finalizes directly, nothing left to process).
     */
    static Decider.DecideOutcome decideChooseEndOfDestroyUnitsCasualty(
            GameState state, Catalog catalog, Command.ChooseEndOfDestroyUnitsCasualty choose) {
        BattleFrameCheck check = currentBattleFrame(state, choose.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.resolvingSkirmish().isEmpty()
                || frame.resolvingSkirmish().get().skirmishIndex() != choose.skirmishIndex()
                || frame.resolvingSkirmish().get().awaitingEndOfDestroyChoice().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoEndOfDestroyUnitsChoicePending(RuleId.BTL_BG_210));
        }
        BattleSide abilityOwner = frame.resolvingSkirmish().get().awaitingEndOfDestroyChoice().get();
        BattleSide opponentSide = abilityOwner == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId expected = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!choose.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, choose.player(), RuleId.BTL_BG_210));
        }

        Skirmish skirmish = frame.skirmishes().get(choose.skirmishIndex());
        Ability.SpawnBroodling ability = spawnBroodlingAbility(state, catalog, frame, skirmish, abilityOwner);
        Set<UnitId> destroyedSoFar = new HashSet<>();
        PSet<UnitId> candidates = spawnBroodlingCandidates(
                state, catalog, frame, skirmish, abilityOwner, ability, destroyedSoFar);
        if (!candidates.contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAnEligibleCasualty(choose.target(), RuleId.BTL_BG_210));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.UnitDestroyed(expected, choose.target()));
        events.add(new Event.SplashTriggerCredited(choose.order(), choose.skirmishIndex(), abilityOwner));
        if (abilityOwner == BattleSide.ATTACKER) {
            Set<UnitId> destroyed = destroyedUnitsSoFar(events);
            resolveEndOfDestroyUnitsThenFinalize(
                    state, catalog, frame, choose.order(), choose.skirmishIndex(), skirmish, destroyed,
                    BattleSide.DEFENDER, events);
        } else {
            finalizeSkirmish(catalog, state, frame, skirmish, choose.order(), choose.skirmishIndex(), events);
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /** The single {@code Ability.SpawnBroodling} among {@code abilityOwnerSide}'s own currently-active end-of-Destroy-Units abilities. */
    private static Ability.SpawnBroodling spawnBroodlingAbility(
            GameState state, Catalog catalog, Frame.BattleFrame frame, Skirmish skirmish, BattleSide abilityOwnerSide) {
        for (Ability ability : endOfDestroyUnitsAbilities(state, catalog, frame, skirmish, abilityOwnerSide)) {
            if (ability instanceof Ability.SpawnBroodling spawnBroodling) {
                return spawnBroodling;
            }
        }
        throw new IllegalStateException("awaitingEndOfDestroyChoice with no matching Ability.SpawnBroodling");
    }

    /**
     * {@code RuleId.BTL_BG_250} (Steps 8–9): {@code Decider}'s own auto-transition loop's
     * router arm ({@code BattleDecider.autoTransitionSplash}) reaches this once every triggered
     * splash-damage casualty is resolved ({@code BTL-BG-240},
     * {@code frame.triggeredSplash()} vacuously empty when nothing ever triggered), opens Step 9,
     * classifies the outcome from both sides' surviving units in the contested area ({@link
     * Event.BattleOutcomeDetermined} — {@code decide} judges, the event just carries the verdict;
     * see {@link #classify}), then either leaves nothing further owed (no retreat owed, {@code
     * RuleId.BTL_BG_270}/{@code RuleId.BTL_BG_280} — {@code autoTransition}'s own third arm
     * concludes the battle on the very next loop iteration, once {@code pendingRetreat} is seen
     * still empty) or hands off to whichever retreat the outcome requires ({@code
     * RuleId.BTL_BG_260}'s excess-only retreat, {@code RuleId.BTL_BG_290}'s full mandatory one —
     * owed by the defender instead of the attacker under {@code KEY-BG-100}'s Assist exception, see
     * {@link #retreatingSide}) — see {@link #requiredRetreatCount}. This never looks back at its
     * own not-yet-applied events: it only ever runs *after* the prior loop iteration's own {@code
     * Applier.applyAll} has already folded {@code Event.UnitDestroyed}/{@code
     * Event.SkirmishResolved}/{@code Event.SplashCasualtyResolved} (which already move every
     * placed/triggered card to its owner's discard pile or Technology deck — see {@code
     * BattleApplier.applySkirmishResolved}/{@code applySplashCasualtyResolved}), so {@code
     * state.units()}/{@code state.players()} are already accurate.
     */
    private static List<Event> concludeBattleOutcome(GameState state, Catalog catalog, Frame.BattleFrame frame) {
        List<Event> events = new ArrayList<>();
        events.add(new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS));

        List<UnitId> attackerSurvivors = survivors(state, frame, frame.attacker());
        List<UnitId> defenderSurvivors = survivors(state, frame, frame.defender());

        BattleOutcome outcome = classify(catalog, attackerSurvivors, defenderSurvivors);
        events.add(new Event.BattleOutcomeDetermined(frame.order(), outcome));

        BattleSide retreatingSide = retreatingSide(outcome);
        if (retreatingSide == null) {
            return events;
        }
        PlayerId retreatingPlayer = retreatingSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        List<UnitId> retreatingSurvivors = retreatingSide == BattleSide.ATTACKER ? attackerSurvivors : defenderSurvivors;

        int requiredRetreatCount =
                requiredRetreatCount(state, catalog, frame, outcome, retreatingPlayer, retreatingSurvivors.size());
        if (requiredRetreatCount == 0) {
            return events;
        }
        if (!hasAnyRetreatDestination(state, catalog, retreatingPlayer, frame.planet(), frame.areaIndex())) {
            for (UnitId unit : retreatingSurvivors.subList(0, requiredRetreatCount)) {
                events.add(new Event.UnitDestroyed(retreatingPlayer, unit));
            }
            return events;
        }
        events.add(new Event.RetreatPending(frame.order(), retreatingSide, requiredRetreatCount));
        return events;
    }

    /**
     * {@code controller}'s own units in {@code frame}'s contested area. Reads {@code state}
     * directly with no "destroyed so far this call" bookkeeping: {@link #concludeBattleOutcome}
     * only ever runs after the prior auto-transition loop iteration's own destruction/resolution
     * events are already folded, so {@code state.units()} is already accurate — see that method's
     * own Javadoc.
     */
    private static List<UnitId> survivors(GameState state, Frame.BattleFrame frame, PlayerId controller) {
        return BattleQuery.unitsInContestedArea(state, frame, controller);
    }

    /**
     * {@code RuleId.CBT_BG_030}'s own end-of-battle definition ("a battle ends once all its
     * skirmishes are resolved: if no defending units remain the attacker is victorious; if any
     * remain the defender is victorious and the attacker must retreat"), refined to the five
     * concrete outcomes both survivor lists imply: {@code RuleId.BTL_BG_290} (both sides have
     * survivors — or, {@code RuleId.KEY_BG_100}'s exception, both sides have survivors but every one
     * of the defender's own has Assist), {@code RuleId.BTL_BG_260} (only the attacker does), {@code
     * RuleId.BTL_BG_270} (only the defender does), or {@code RuleId.BTL_BG_280} (neither does — the
     * area is empty).
     */
    private static BattleOutcome classify(
            Catalog catalog, List<UnitId> attackerSurvivors, List<UnitId> defenderSurvivors) {
        boolean attackerAlive = !attackerSurvivors.isEmpty();
        boolean defenderAlive = !defenderSurvivors.isEmpty();
        if (attackerAlive && defenderAlive) {
            boolean allDefenderSurvivorsHaveAssist = defenderSurvivors.stream()
                    .allMatch(unit -> BattleQuery.hasAssist(catalog, unit));
            return allDefenderSurvivorsHaveAssist
                    ? BattleOutcome.ATTACKER_WINS_BY_DEFENDER_ASSIST : BattleOutcome.BOTH_SURVIVE;
        }
        if (attackerAlive) {
            return BattleOutcome.ATTACKER_WINS;
        }
        if (defenderAlive) {
            return BattleOutcome.DEFENDER_WINS_BY_SURVIVAL;
        }
        return BattleOutcome.MUTUAL_DESTRUCTION;
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290}/{@code RuleId.KEY_BG_100}: which side
     * owes a retreat for {@code outcome} — the attacker for the ordinary {@code BOTH_SURVIVE}/{@code
     * ATTACKER_WINS} cases (the latter often owing none at all, see {@link #requiredRetreatCount}),
     * the defender for {@code BTL-BG-290}'s Assist exception, or {@code null} when neither owes one
     * ({@code DEFENDER_WINS_BY_SURVIVAL}/{@code MUTUAL_DESTRUCTION} — no attacking survivors either
     * way).
     */
    private static BattleSide retreatingSide(BattleOutcome outcome) {
        return switch (outcome) {
            case BOTH_SURVIVE, ATTACKER_WINS -> BattleSide.ATTACKER;
            case ATTACKER_WINS_BY_DEFENDER_ASSIST -> BattleSide.DEFENDER;
            case DEFENDER_WINS_BY_SURVIVAL, MUTUAL_DESTRUCTION -> null;
        };
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290}: how many of the retreating side's own
     * {@code retreatingSurvivorCount} units in the contested area must retreat — every one of them
     * ({@code BOTH_SURVIVE}, or {@code KEY-BG-100}'s exception, {@code
     * ATTACKER_WINS_BY_DEFENDER_ASSIST} — {@code retreatingSurvivorCount} is already the defender's
     * own count there, per {@link #retreatingSide}), just the amount over the area's own printed
     * unit limit ({@code ATTACKER_WINS}, never negative — only the attacker ever retreats for this
     * one), or none at all ({@code DEFENDER_WINS_BY_SURVIVAL}/{@code MUTUAL_DESTRUCTION} — {@link
     * #retreatingSide} already returns {@code null} for both, so {@link #concludeBattleOutcome}
     * never actually reaches this method for them; the switch still names them for exhaustiveness).
     * {@code RuleId.MOD_BW_130} (BW7.2): the {@code ATTACKER_WINS} branch discounts {@code
     * retreatingSurvivorCount} itself via {@code ConstructionQuery.assistModuleDiscount} (a
     * discount on the count, not a bump on the limit — the same shape every other area-occupancy
     * check in this file uses), so one of {@code retreatingPlayer}'s own Assist units surviving in
     * the contested area doesn't count against the excess either.
     */
    private static int requiredRetreatCount(
            GameState state, Catalog catalog, Frame.BattleFrame frame, BattleOutcome outcome,
            PlayerId retreatingPlayer, int retreatingSurvivorCount) {
        return switch (outcome) {
            case BOTH_SURVIVE, ATTACKER_WINS_BY_DEFENDER_ASSIST -> retreatingSurvivorCount;
            case ATTACKER_WINS -> {
                PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
                int limit = planetDef.unitLimitPerArea().get(frame.areaIndex());
                int discount = ConstructionQuery.assistModuleDiscount(state, catalog, retreatingPlayer, frame.planet(), frame.areaIndex());
                yield Math.max(0, (retreatingSurvivorCount - discount) - limit);
            }
            case DEFENDER_WINS_BY_SURVIVAL, MUTUAL_DESTRUCTION -> 0;
        };
    }

    /**
     * {@code RuleId.BTL_BG_300}: whether {@code player} has at least one legal retreat
     * destination anywhere — a friendly-or-empty area of {@code planet} other than {@code
     * excludeAreaIndex}, or a friendly-or-empty area of any planet reachable via a route
     * connecting to {@code planet} that {@code player} has his own transport on ({@code
     * ConstructionQuery.otherEndOfRoute}, mirroring {@code Command.TransportUnit}'s own
     * eligibility check). Existence only — {@code Command.Retreat} itself validates the specific
     * destination {@code player} actually names.
     */
    private static boolean hasAnyRetreatDestination(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int excludeAreaIndex) {
        if (hasFriendlyOrEmptyAreaOtherThan(state, catalog, player, planet, excludeAreaIndex)) {
            return true;
        }
        for (RouteId route : state.routes().keySet()) {
            if (!ConstructionQuery.hasOwnTransportOnRoute(state, player, route)) {
                continue;
            }
            Optional<PlanetId> other = ConstructionQuery.otherEndOfRoute(state, route, planet);
            if (other.isPresent() && hasFriendlyOrEmptyAreaOtherThan(state, catalog, player, other.get(), -1)) {
                return true;
            }
        }
        return false;
    }

    /** Every area of {@code planet} except {@code excludeAreaIndex}, tried against {@code ConstructionQuery.isFriendlyOrEmptyArea}. */
    private static boolean hasFriendlyOrEmptyAreaOtherThan(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int excludeAreaIndex) {
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
        for (int area = 0; area < planetDef.areaCount(); area++) {
            if (area != excludeAreaIndex && ConstructionQuery.isFriendlyOrEmptyArea(state, player, planet, area)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.BTL_BG_300}/{@code RuleId.BTL_BG_310} (Step 9): {@code retreat.player()}
     * must be whichever side the open {@code Frame.BattleFrame.pendingRetreat} currently names;
     * {@code retreat.units()} must be exactly that many of his own units currently in the
     * contested area, no duplicates. The destination is {@code retreat.destAreaIndex()} of the
     * active planet (rejected if it's the same area — not a retreat at all) when {@code
     * retreat.route()} is empty, or of whichever planet sits on that route's far end otherwise —
     * reusing {@code ConstructionQuery.routeConnectsToPlanet}/{@code hasOwnTransportOnRoute}/{@code
     * otherEndOfRoute} exactly as {@code Command.TransportUnit} does — and must be
     * friendly-or-empty. As many of {@code retreat.units()}, in the order given, as fit within the
     * destination's own remaining capacity actually retreat ({@code Event.UnitMoved}); any beyond
     * that capacity are destroyed instead ({@code BTL-BG-310}). Closes the battle once resolved.
     */
    static Decider.DecideOutcome decideRetreat(GameState state, Catalog catalog, Command.Retreat retreat) {
        BattleFrameCheck check = currentBattleFrame(state, retreat.order());
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != BattleStep.RESOLVE_RETREATS) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongBattleStep(frame.step(), RuleId.BTL_BG_300));
        }
        if (frame.pendingRetreat().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoRetreatPending(RuleId.BTL_BG_300));
        }
        PendingBattleDecision.Retreat pending = frame.pendingRetreat().get();
        PlayerId expected = pending.side() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!retreat.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, retreat.player(), RuleId.BTL_BG_300));
        }

        List<UnitId> units = retreat.units();
        if (units.size() != pending.requiredCount() || new HashSet<>(units).size() != units.size()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.RetreatUnitCountMismatch(pending.requiredCount(), units.size(), RuleId.BTL_BG_300));
        }
        Set<UnitId> ownUnitsInArea = new HashSet<>(BattleQuery.unitsInContestedArea(state, frame, retreat.player()));
        for (UnitId unit : units) {
            if (!ownUnitsInArea.contains(unit)) {
                return new Decider.DecideOutcome.Refused(new Rejection.UnitNotInContestedArea(
                        unit, frame.planet(), frame.areaIndex(), RuleId.BTL_BG_300));
            }
        }

        PlanetId destinationPlanet;
        if (retreat.route().isPresent()) {
            RouteId route = retreat.route().get();
            if (!ConstructionQuery.routeConnectsToPlanet(state, route, frame.planet())) {
                return new Decider.DecideOutcome.Refused(new Rejection.RouteNotConnected(route, RuleId.BTL_BG_300));
            }
            if (!ConstructionQuery.hasOwnTransportOnRoute(state, retreat.player(), route)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.NoFriendlyTransportOnRoute(route, RuleId.BTL_BG_300));
            }
            Optional<PlanetId> other = ConstructionQuery.otherEndOfRoute(state, route, frame.planet());
            if (other.isEmpty()) {
                return new Decider.DecideOutcome.Refused(new Rejection.RouteNotConnected(route, RuleId.BTL_BG_300));
            }
            destinationPlanet = other.get();
        } else {
            if (retreat.destAreaIndex() == frame.areaIndex()) {
                return new Decider.DecideOutcome.Refused(new Rejection.RetreatDestinationSameArea(RuleId.BTL_BG_300));
            }
            destinationPlanet = frame.planet();
        }

        PlanetDef destPlanetDef = catalog.planets().get(new PlanetDefId(destinationPlanet.name()));
        if (retreat.destAreaIndex() < 0 || retreat.destAreaIndex() >= destPlanetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(destinationPlanet, retreat.destAreaIndex(), RuleId.BTL_BG_300));
        }
        AreaDef destArea = destPlanetDef.areas().get(retreat.destAreaIndex());
        for (UnitId unit : units) {
            UnitType type = catalog.units().get(unit.type()).type();
            if (!AreaRestrictionQuery.permitsUnit(destArea, type)) {
                return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsUnitType(
                        destinationPlanet, retreat.destAreaIndex(), RuleId.UNIT_BW_015));
            }
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, retreat.player(), destinationPlanet, retreat.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(destinationPlanet, retreat.destAreaIndex(), RuleId.BTL_BG_300));
        }

        int limit = destPlanetDef.unitLimitPerArea().get(retreat.destAreaIndex());
        int occupied = ConstructionQuery.effectiveUnitCountInArea(
                state, catalog, retreat.player(), destinationPlanet, retreat.destAreaIndex());
        int capacity = Math.max(0, limit - occupied);

        List<Event> events = new ArrayList<>();
        for (int i = 0; i < units.size(); i++) {
            UnitId unit = units.get(i);
            if (i < capacity) {
                events.add(new Event.UnitMoved(unit, destinationPlanet, retreat.destAreaIndex()));
            } else {
                events.add(new Event.UnitDestroyed(retreat.player(), unit));
            }
        }
        return new Decider.DecideOutcome.Decided(concludeBattle(state, catalog, frame, events));
    }

    /** Rule evaluation's result for a {@code Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal}: the frame, acting side, and the pending unit, or why it's refused. */
    private sealed interface CloakWithdrawalCheck {
        record Ok(Frame.BattleFrame frame, BattleSide side, UnitId unit) implements CloakWithdrawalCheck {
        }

        record Refused(Rejection rejection) implements CloakWithdrawalCheck {
        }
    }

    /**
     * {@code RuleId.KEY_BG_020}: the shared legality {@code Command.WithdrawCloakedUnit}/
     * {@code DeclineCloakWithdrawal} both need: an open {@code Frame.BattleFrame} for exactly {@code
     * order}, {@code player} is one of its two combatants, and {@code frame.resolvingSkirmish()}'s
     * own {@code awaitingCloakWithdrawal} names {@code skirmishIndex} and {@code player}'s own side.
     */
    private static CloakWithdrawalCheck currentCloakWithdrawal(
            GameState state, OrderId order, PlayerId player, int skirmishIndex, RuleId rule) {
        BattleFrameCheck check = currentBattleFrame(state, order);
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new CloakWithdrawalCheck.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        Optional<BattleSide> side = sideOf(frame, player);
        if (side.isEmpty()) {
            return new CloakWithdrawalCheck.Refused(new Rejection.NotABattleParticipant(player, rule));
        }
        if (frame.resolvingSkirmish().isEmpty()
                || frame.resolvingSkirmish().get().skirmishIndex() != skirmishIndex
                || !frame.resolvingSkirmish().get().awaitingCloakWithdrawal().containsKey(side.get())) {
            return new CloakWithdrawalCheck.Refused(new Rejection.NoCloakWithdrawalPending(rule));
        }
        UnitId unit = frame.resolvingSkirmish().get().awaitingCloakWithdrawal().get(side.get());
        return new CloakWithdrawalCheck.Ok(frame, side.get(), unit);
    }

    /**
     * {@code RuleId.KEY_BG_020}: {@code withdraw.player()} — named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} for his side —
     * moves his own pending unit to {@code withdraw.destAreaIndex()} of the active planet, which
     * must be a different, friendly-or-empty area within its own printed unit limit ({@code
     * RuleId.KEY_BG_030}, mirroring {@code Command.Retreat}'s own destination legality). Once every
     * side named in {@code awaitingWithdrawal} has resolved, this skirmish's resolution continues
     * ({@link #continueOrFinalize}).
     */
    static Decider.DecideOutcome decideWithdrawCloakedUnit(
            GameState state, Catalog catalog, Command.WithdrawCloakedUnit withdraw) {
        CloakWithdrawalCheck check =
                currentCloakWithdrawal(state, withdraw.order(), withdraw.player(), withdraw.skirmishIndex(), RuleId.KEY_BG_020);
        if (check instanceof CloakWithdrawalCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        CloakWithdrawalCheck.Ok ok = (CloakWithdrawalCheck.Ok) check;
        Frame.BattleFrame frame = ok.frame();

        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(frame.planet().name()));
        if (withdraw.destAreaIndex() < 0 || withdraw.destAreaIndex() >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(frame.planet(), withdraw.destAreaIndex(), RuleId.KEY_BG_020));
        }
        if (withdraw.destAreaIndex() == frame.areaIndex()) {
            return new Decider.DecideOutcome.Refused(new Rejection.RetreatDestinationSameArea(RuleId.KEY_BG_020));
        }
        UnitType withdrawnUnitType = catalog.units().get(ok.unit().type()).type();
        if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(withdraw.destAreaIndex()), withdrawnUnitType)) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsUnitType(
                    frame.planet(), withdraw.destAreaIndex(), RuleId.UNIT_BW_015));
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, withdraw.player(), frame.planet(), withdraw.destAreaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(frame.planet(), withdraw.destAreaIndex(), RuleId.KEY_BG_020));
        }
        int limit = planetDef.unitLimitPerArea().get(withdraw.destAreaIndex());
        int occupied = ConstructionQuery.effectiveUnitCountInArea(
                state, catalog, withdraw.player(), frame.planet(), withdraw.destAreaIndex());
        if (occupied + 1 > limit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaUnitLimitExceeded(frame.planet(), withdraw.destAreaIndex(), limit, RuleId.KEY_BG_030));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.UnitMoved(ok.unit(), frame.planet(), withdraw.destAreaIndex()));
        events.add(new Event.CloakWithdrawalResolved(withdraw.order(), withdraw.skirmishIndex(), ok.side()));
        Skirmish skirmish = frame.skirmishes().get(withdraw.skirmishIndex());
        events = continueOrFinalize(
                state, catalog, frame, withdraw.order(), withdraw.skirmishIndex(), skirmish, events,
                Optional.of(ok.side()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.KEY_BG_020}: {@code decline.player()} — named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} for his side —
     * declines to withdraw his own pending unit; it simply is never destroyed. Mirrors {@link
     * #decideWithdrawCloakedUnit}'s own tail exactly, minus the move.
     */
    static Decider.DecideOutcome decideDeclineCloakWithdrawal(
            GameState state, Catalog catalog, Command.DeclineCloakWithdrawal decline) {
        CloakWithdrawalCheck check =
                currentCloakWithdrawal(state, decline.order(), decline.player(), decline.skirmishIndex(), RuleId.KEY_BG_020);
        if (check instanceof CloakWithdrawalCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        CloakWithdrawalCheck.Ok ok = (CloakWithdrawalCheck.Ok) check;
        Frame.BattleFrame frame = ok.frame();

        List<Event> events = new ArrayList<>();
        events.add(new Event.CloakWithdrawalResolved(decline.order(), decline.skirmishIndex(), ok.side()));
        Skirmish skirmish = frame.skirmishes().get(decline.skirmishIndex());
        events = continueOrFinalize(
                state, catalog, frame, decline.order(), decline.skirmishIndex(), skirmish, events,
                Optional.of(ok.side()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.BTL_BG_320}/{@code RuleId.BTL_BG_340} (Step 9 close-out): every Zerg
     * participant draws 1 Combat card ({@code BTL-BG-340}'s Healing racial ability, attacker then
     * defender — reusing {@link #drawCombatCards} and {@link Event.CombatCardsDrawn} verbatim, the
     * same generic "player draws N cards" shape {@code BTL-BG-040}'s Step 3 draw already uses),
     * then pops the {@code Frame.BattleFrame} ({@link Event.BattleConcluded}) and appends a bare
     * {@code Event.OrderReturned} — {@code Decider.closeOrderTail} supplies the ordinary
     * turn-advance-or-phase-end tail, via the same auto-transition loop, once this returns.
     * {@code events} already carries whatever this call's own leading events are — the automatic
     * conclusion arm ({@code BattleDecider.autoTransition}) passes a fresh list, {@link
     * #decideRetreat} passes its own already-appended {@code Event.UnitMoved}/{@code UnitDestroyed}
     * events. Reads {@code state.players()} directly with no discard-pile bookkeeping of its own:
     * this only ever runs after the skirmish that placed those cards was already resolved and
     * folded in an earlier loop iteration or an earlier line of this same command's own event
     * list, so {@code state.players()}' discard piles are already accurate by the time {@link
     * #maybeHealingDraw} reads them.
     */
    private static List<Event> concludeBattle(GameState state, Catalog catalog, Frame.BattleFrame frame, List<Event> events) {
        Rng rng = state.rng();
        rng = maybeHealingDraw(state, rng, frame.attacker(), events);
        rng = maybeHealingDraw(state, rng, frame.defender(), events);

        events.add(new Event.BattleConcluded(frame.order(), frame.planet(), frame.areaIndex(), frame.attacker(), frame.defender()));
        events.add(new Event.OrderReturned(frame.order(), frame.planet(),
                SpecialOrderQuery.returnsToSpecialOrderPool(state, catalog, frame.order(), frame.planet())));
        return events;
    }

    /**
     * {@code RuleId.BTL_BG_340}: {@code playerId} draws 1 Combat card if he's a {@link Race#ZERG}
     * faction, else a no-op.
     */
    private static Rng maybeHealingDraw(GameState state, Rng rng, PlayerId playerId, List<Event> events) {
        Player player = state.players().get(playerId);
        if (player.faction().race() != Race.ZERG) {
            return rng;
        }
        DrawResult draw = drawCombatCards(rng, player, 1);
        events.add(new Event.CombatCardsDrawn(playerId, draw.hand(), draw.drawPile(), draw.discardPile(), draw.rng()));
        return draw.rng();
    }

    /** Rule evaluation's result for locating the open battle frame: the frame itself, or why there isn't one. */
    private sealed interface BattleFrameCheck {
        record Ok(Frame.BattleFrame frame) implements BattleFrameCheck {
        }

        record Refused(Rejection rejection) implements BattleFrameCheck {
        }
    }

    /**
     * The shared frame lookup every battle-step command needs: a {@code Frame.BattleFrame} for
     * exactly {@code order} sits on top of the stack (else {@code Rejection.NoBattleInProgress},
     * {@code RuleId.BTL_BG_010}) — mirrors {@code MobilizeDecider#currentMobilizeFrame} exactly,
     * except a battle command's legality never turns on {@code Frame.ExecutionFrame.current()}: the
     * defender, not just the attacker, must be able to act during Step 5.
     */
    private static BattleFrameCheck currentBattleFrame(GameState state, OrderId order) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BattleFrame battleFrame)
                || !battleFrame.order().equals(order)) {
            return new BattleFrameCheck.Refused(new Rejection.NoBattleInProgress(order, RuleId.BTL_BG_010));
        }
        return new BattleFrameCheck.Ok(battleFrame);
    }

    /** Rule evaluation's result for a Step-5/Step-6 command: the frame and the acting side, or why it's refused. */
    private sealed interface AwaitedStepCheck {
        record Ok(Frame.BattleFrame frame, BattleSide side) implements AwaitedStepCheck {
        }

        record Refused(Rejection rejection) implements AwaitedStepCheck {
        }
    }

    /**
     * The shared legality every Step-5 (support assignment) and Step-6 (card placement)
     * command needs: an open {@code Frame.BattleFrame} at {@code step} for exactly {@code
     * order}, {@code player} is one of its two combatants ({@code
     * Rejection.NotABattleParticipant}), and {@code player}'s side is exactly the one {@code
     * frame.awaiting()} currently names ({@code Rejection.NotYourTurn}, citing {@code rule}).
     */
    private static AwaitedStepCheck currentAwaitedStep(
            GameState state, OrderId order, PlayerId player, BattleStep step, RuleId rule) {
        BattleFrameCheck check = currentBattleFrame(state, order);
        if (check instanceof BattleFrameCheck.Refused refused) {
            return new AwaitedStepCheck.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) check).frame();
        if (frame.step() != step) {
            return new AwaitedStepCheck.Refused(new Rejection.WrongBattleStep(frame.step(), rule));
        }
        Optional<BattleSide> side = sideOf(frame, player);
        if (side.isEmpty()) {
            return new AwaitedStepCheck.Refused(new Rejection.NotABattleParticipant(player, rule));
        }
        if (frame.awaiting().isEmpty() || frame.awaiting().get() != side.get()) {
            return new AwaitedStepCheck.Refused(new Rejection.NotYourTurn(awaitedPlayer(frame), player, rule));
        }
        return new AwaitedStepCheck.Ok(frame, side.get());
    }

    /** Rule evaluation's result for {@code Command.PlaceStandardCard}/{@code PlaceCombatCardFromDeck}: the frame, acting side, and whether this is a Cancel replacement, or why it's refused. */
    private sealed interface PlacementContext {
        record Ok(Frame.BattleFrame frame, BattleSide side, boolean replacement) implements PlacementContext {
        }

        record Refused(Rejection rejection) implements PlacementContext {
        }
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070} (Step 6) or {@code
     * RuleId.KEY_BG_050} (a Cancel replacement): either an open {@code Frame.BattleFrame} at
     * {@link BattleStep#PLACE_COMBAT_CARDS} with {@code player}'s own side currently awaited — the
     * ordinary path, {@link #currentAwaitedStep}'s own shape — or one at {@link
     * BattleStep#RESOLVE_SKIRMISHES} whose {@code pending}'s own {@code awaitingCancelReplacement}
     * both names {@code skirmishIndex} and still awaits {@code player}'s own side. Tried in that
     * order: the ordinary path first, since the two steps never overlap.
     */
    private static PlacementContext currentCardPlacementContext(
            GameState state, OrderId order, PlayerId player, int skirmishIndex, RuleId rule) {
        BattleFrameCheck battleCheck = currentBattleFrame(state, order);
        if (battleCheck instanceof BattleFrameCheck.Refused refused) {
            return new PlacementContext.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleFrameCheck.Ok) battleCheck).frame();

        if (frame.step() == BattleStep.PLACE_COMBAT_CARDS) {
            Optional<BattleSide> side = sideOf(frame, player);
            if (side.isEmpty()) {
                return new PlacementContext.Refused(new Rejection.NotABattleParticipant(player, rule));
            }
            if (frame.awaiting().isEmpty() || frame.awaiting().get() != side.get()) {
                return new PlacementContext.Refused(new Rejection.NotYourTurn(awaitedPlayer(frame), player, rule));
            }
            return new PlacementContext.Ok(frame, side.get(), false);
        }

        if (frame.step() == BattleStep.RESOLVE_SKIRMISHES && frame.resolvingSkirmish().isPresent()
                && frame.resolvingSkirmish().get().skirmishIndex() == skirmishIndex) {
            PendingBattleDecision.SkirmishResolution pending = frame.resolvingSkirmish().get();
            Optional<BattleSide> side = sideOf(frame, player);
            if (side.isEmpty()) {
                return new PlacementContext.Refused(new Rejection.NotABattleParticipant(player, rule));
            }
            if (!pending.awaitingCancelReplacement().contains(side.get())) {
                return new PlacementContext.Refused(new Rejection.NotAwaitingCancelReplacement(player, rule));
            }
            return new PlacementContext.Ok(frame, side.get(), true);
        }

        if (frame.step() == BattleStep.RESOLVE_SKIRMISHES) {
            return new PlacementContext.Refused(new Rejection.NoCancelReplacementPending(rule));
        }
        return new PlacementContext.Refused(new Rejection.WrongBattleStep(frame.step(), rule));
    }

    /** Which side of {@code frame} {@code player} is, if either. */
    private static Optional<BattleSide> sideOf(Frame.BattleFrame frame, PlayerId player) {
        if (player.equals(frame.attacker())) {
            return Optional.of(BattleSide.ATTACKER);
        }
        if (player.equals(frame.defender())) {
            return Optional.of(BattleSide.DEFENDER);
        }
        return Optional.empty();
    }

    /** {@code frame.awaiting()}'s side, resolved to the {@link PlayerId} who controls it. Only called once {@code awaiting} is known present. */
    private static PlayerId awaitedPlayer(Frame.BattleFrame frame) {
        return frame.awaiting().orElseThrow() == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
    }

    /**
     * One player's Combat-card draw outcome: his post-draw hand, draw pile, discard pile, and the
     * advanced {@link Rng}. Package-private: {@code ResearchDecider} reuses {@link
     * #drawCombatCards} verbatim for {@code RCH-BG-040}'s own Step 2 draw.
     */
    record DrawResult(PSet<CardId> hand, PVector<CardId> drawPile, PSet<CardId> discardPile, Rng rng) {
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RuleId.RCH_BG_080}: draws {@code count} cards off the top
     * of {@code player.combatCardDrawPile()} into his hand. {@code BTL-BG-040} draws from an
     * already-shuffled pile (last shuffled at {@code SET-BG-100}, or by an earlier reshuffle), so
     * this never shuffles the draw pile itself — only {@code RCH-BG-080}'s reshuffle-on-exhaustion
     * consumes {@code rng}, the instant the pile runs out mid-draw; {@code rng} comes back
     * unchanged whenever a reshuffle was never needed. Package-private: {@code
     * ResearchDecider.decideDrawResearchCombatCards} reuses this verbatim for {@code RCH-BG-040}.
     * {@code RCH-BG-080} gap-fix: since hand-limit discard is deferred to Regrouping Step 9
     * ({@code REGR-BG-180}), a single round's own draws can exhaust both piles at once — this is a
     * mandatory, automatic entitlement rather than a refusable command, so the draw is simply
     * capped short of {@code count} (possibly zero) once both piles are empty, instead of throwing.
     */
    static DrawResult drawCombatCards(Rng rng, Player player, int count) {
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> discardPile = new ArrayList<>(player.discardPile());
        List<CardId> hand = new ArrayList<>(player.hand());
        Rng current = rng;
        for (int i = 0; i < count; i++) {
            if (drawPile.isEmpty()) {
                if (discardPile.isEmpty()) {
                    break;
                }
                Shuffled<CardId> reshuffled = shuffle(current, discardPile);
                drawPile = new ArrayList<>(reshuffled.items());
                discardPile = new ArrayList<>();
                current = reshuffled.next();
            }
            hand.add(drawPile.remove(0));
        }
        return new DrawResult(HashTreePSet.from(hand), TreePVector.from(drawPile), HashTreePSet.from(discardPile), current);
    }

    /**
     * {@code RuleId.RCH_BG_080} gap-fix: whether a standard Combat card exists anywhere in the
     * combined {@code drawPile}/{@code discardPile} pool. {@code decidePlaceCombatCardFromDeck}/
     * {@code decideUseAdaptiveStrategy}'s own reinforcement-skip cascades never shrink this pool on
     * a non-standard draw (a discarded reinforcement stays reachable via the next reshuffle), so
     * without this upfront check a pool containing no standard card at all would reshuffle forever
     * rather than terminate — checked as a plain membership test rather than an iteration-count
     * bound, since only membership is correct regardless of shuffle order.
     */
    private static boolean anyStandardCardReachable(
            Catalog catalog, List<CardId> drawPile, List<CardId> discardPile) {
        return Stream.concat(drawPile.stream(), discardPile.stream())
                .anyMatch(id -> CombatCardQuery.asStandard(catalog, id).isPresent());
    }

    /**
     * A shuffled copy of {@code items} plus the {@link Rng} advanced past every draw the shuffle
     * consumed. Package-private: {@code ResearchDecider} reuses {@link #shuffle} verbatim
     * for {@code RCH-BG-070}'s own whole-Combat-deck reshuffle.
     */
    record Shuffled<T>(List<T> items, Rng next) {
    }

    /**
     * An in-place Fisher–Yates shuffle over a fresh copy of {@code items}, deterministic given
     * {@code rng}. Package-private: reused verbatim by {@code ResearchDecider} — see
     * {@link Shuffled}'s own Javadoc.
     */
    static <T> Shuffled<T> shuffle(Rng rng, List<T> items) {
        List<T> mutable = new ArrayList<>(items);
        Rng current = rng;
        for (int i = mutable.size() - 1; i > 0; i--) {
            Prng.IntDraw draw = Prng.nextInt(current, i + 1);
            current = draw.next();
            Collections.swap(mutable, i, draw.value());
        }
        return new Shuffled<>(mutable, current);
    }
}
