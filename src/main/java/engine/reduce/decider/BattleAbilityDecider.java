package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.Cost;
import engine.catalog.EventCardDef;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.TechnologyOutcome;
import engine.command.Command;
import engine.command.Rejection;
import engine.effect.HookPoint;
import engine.effect.HookRegistry;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.ConstructionQuery;
import engine.query.SpecialOrderQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GuardToken;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@code BTL-BG-010}'s Step 2, start-of-battle abilities: {@link BattleDecider#battleInitEvents}
 * opens Step 2 awaiting the attacker ({@code Event.BattleSideAwaited}); each side either uses one
 * ability ({@code Command.UseStartOfBattleAbility}/{@code UseConsume}/{@code
 * UseEventCardStartOfBattleAbility}/{@code UseGuardToken}/{@code UseRetreatEventCard}) or declines
 * ({@code Command.PassStartOfBattleAbilities}), and {@link #closeStartOfBattleTurn} hands {@code
 * Frame.BattleFrame.awaiting} to the other side or, once the defender has acted, pushes Step 3's
 * Combat-card draw ({@link BattleDecider#drawCombatCardsForBattle}).
 */
final class BattleAbilityDecider {

    private BattleAbilityDecider() {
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
        BattleDecider.AwaitedStepCheck check = BattleDecider.currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof BattleDecider.AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleDecider.AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((BattleDecider.AwaitedStepCheck.Ok) check).side();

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
        BattleDecider.AwaitedStepCheck check = BattleDecider.currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof BattleDecider.AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleDecider.AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((BattleDecider.AwaitedStepCheck.Ok) check).side();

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
            if (entity == null || !UnitQuery.controllerOf(entity).equals(use.player())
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

        BattleDecider.DrawResult draw = BattleDecider.drawCombatCards(state.rng(), player, consume.cardsDrawn());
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
        BattleDecider.AwaitedStepCheck check = BattleDecider.currentAwaitedStep(
                state, pass.order(), pass.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof BattleDecider.AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleDecider.AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((BattleDecider.AwaitedStepCheck.Ok) check).side();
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
        BattleDecider.AwaitedStepCheck check = BattleDecider.currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof BattleDecider.AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleDecider.AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((BattleDecider.AwaitedStepCheck.Ok) check).side();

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
        BattleDecider.AwaitedStepCheck check = BattleDecider.currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BW_035);
        if (check instanceof BattleDecider.AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleDecider.AwaitedStepCheck.Ok) check).frame();
        BattleSide side = ((BattleDecider.AwaitedStepCheck.Ok) check).side();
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
     * battle is over, so it closes via {@link BattleOutcomeDecider#concludeBattle} directly instead,
     * mirroring {@code decideRetreat}'s own tail.
     */
    static Decider.DecideOutcome decideUseRetreatEventCard(
            GameState state, Catalog catalog, Command.UseRetreatEventCard use) {
        BattleDecider.AwaitedStepCheck check = BattleDecider.currentAwaitedStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (check instanceof BattleDecider.AwaitedStepCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.BattleFrame frame = ((BattleDecider.AwaitedStepCheck.Ok) check).frame();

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
        return new Decider.DecideOutcome.Decided(BattleOutcomeDecider.concludeBattle(state, catalog, frame, events));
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
     * {@code SkirmishArrangementDecider.decideConfirmSupport}'s own Step-5 tail shape exactly.
     * {@code rng} is whatever this call's own caller already advanced past its own draw (Consume),
     * or the untouched {@code state.rng()} otherwise — never re-read from {@code state} directly,
     * so a Consume draw earlier in the same call is never double-spent.
     */
    static List<Event> closeStartOfBattleTurn(
            GameState state, Catalog catalog, Rng rng, Frame.BattleFrame frame, BattleSide side) {
        if (side == BattleSide.ATTACKER) {
            List<Event> events = new ArrayList<>();
            events.add(new Event.BattleSideAwaited(frame.order(), BattleSide.DEFENDER));
            return events;
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.BattleStepAdvanced(BattleStep.DRAW_COMBAT_CARDS));
        events.addAll(BattleDecider.drawCombatCardsForBattle(
                state, catalog, rng, frame.attacker(), frame.defender(),
                SpecialOrderQuery.executesAsSpecial(state, catalog, frame.order(), frame.planet())));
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
}
