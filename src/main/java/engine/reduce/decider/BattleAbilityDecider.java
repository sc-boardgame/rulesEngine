package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.AbilityTiming;
import engine.catalog.AreaDef;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.Cost;
import engine.catalog.EventCardDef;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.Rejection;
import engine.effect.HookPoint;
import engine.effect.HookRegistry;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.BattleQuery;
import engine.query.ConstructionQuery;
import engine.query.SpecialOrderQuery;
import engine.query.UnitDefQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitPredicateQuery;
import engine.query.UnitQuery;
import engine.reduce.applier.Applier;
import engine.rules.CombatValueRules;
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
import engine.state.OrderId;
import engine.state.PendingBattleDecision;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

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
     * of his own owned {@code Player.playAreaTechnologies} (Observers/Scanner Sweep/D4's Charon
     * Boosters/Leg Enhancements/BW9.12's Restoration). {@code use.payment()} is validated via
     * {@code BuildDecider.classifyPayment} against {@code Ability.GrantsBattleWideDetectorForCost}'s
     * own printed cost (Observers); a card whose own ability is instead {@code
     * Ability.GrantsBattleWideDetectorForCardReturn} (Scanner Sweep), {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} at {@code AbilityTiming#START_OF_BATTLE} (D4,
     * BW9.9), or {@code Ability.DrawsCombatCardsIfUnitPresent} (BW9.12, Restoration) must submit an
     * empty payment, being free (its own cost being {@code Event.PlayAreaTechnologyReturnedToDeck}
     * for Scanner Sweep, nothing at all for the forced-destroy pair or Restoration). The Detector
     * grant ({@code Event.BattleWideDetectorGranted}) is followed immediately by {@link
     * #closeStartOfBattleTurn}; the forced-destroy trigger instead pauses on {@link
     * Event.StartOfBattleForcedDestroyChoiceAwaited} when its opponent has a live candidate ({@code
     * Command.ChooseStartOfBattleForcedDestroyTarget} resumes the turn-close from there), or
     * fizzles straight into {@link #closeStartOfBattleTurn} with no destroy event when it doesn't —
     * either way the slot is consumed once used, per D1. Before any of that, a forced-destroy
     * ability is first checked against its own {@code Ability.ForcesOpponentToDestroyMatchingUnit
     * .requiredSide}/{@code requiredOwnUnitPresent} (BW9.11, Charon Boosters/Leg Enhancements) —
     * refused outright, consuming no slot, if {@code use.player()}'s own current {@code BattleSide}
     * or unit roster doesn't satisfy them. Restoration is checked the same way against its own
     * {@code requiredUnitPresent} (a Medic, {@code Rejection.RestorationRequiresUnitPresent}), then
     * draws {@code cardsDrawn} Combat cards ({@code Event.CombatCardsDrawn}, reusing {@code
     * BattleDecider.drawCombatCards}) folded locally before {@link #closeStartOfBattleTurn}, the
     * same "don't lose the bonus draw to a stale pre-draw pile" shape {@code Command.UseConsume}'s
     * own tail already established.
     */
    static Decider.DecideOutcome decideUseStartOfBattleAbility(
            GameState state, Catalog catalog, Command.UseStartOfBattleAbility use) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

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
        } else if (ability.isPresent() && ability.get() instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy
                && forcesDestroy.timing() == AbilityTiming.START_OF_BATTLE) {
            if (!use.payment().workers().isEmpty() || !use.payment().tokens().isEmpty()) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.IncorrectResourcePayment(new Cost(0, 0), RuleId.BTL_BG_030));
            }
            return forcedDestroyStartOfBattle(state, catalog, frame, side, use.player(), use.order(), forcesDestroy, Optional.empty());
        } else if (ability.isPresent() && ability.get() instanceof Ability.DrawsCombatCardsIfUnitPresent drawsCards) {
            if (!use.payment().workers().isEmpty() || !use.payment().tokens().isEmpty()) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.IncorrectResourcePayment(new Cost(0, 0), RuleId.BTL_BG_030));
            }
            boolean requiredUnitPresent = BattleQuery.unitsInContestedArea(state, frame, use.player()).stream()
                    .anyMatch(unit -> drawsCards.requiredUnitPresent()
                            .matches(UnitDefQuery.of(catalog, state.ruleset().broodWar(), unit.type()), state.units().get(unit)));
            if (!requiredUnitPresent) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.RestorationRequiresUnitPresent(RuleId.BTL_BG_030));
            }
            BattleDecider.DrawResult draw = BattleDecider.drawCombatCards(state.rng(), player, drawsCards.cardsDrawn());
            events.add(new Event.CombatCardsDrawn(use.player(), draw.hand(), draw.drawPile(), draw.discardPile(), draw.rng()));
            // RuleId.BTL_BG_040: same "fold locally before closing Step 2" reasoning UseConsume's
            // own tail already documents — a subsequent Step 3 draw for use.player() must read this
            // draw's post-draw hand/pile, not state's stale pre-draw one.
            GameState afterDraw = Applier.applyAll(state, events);
            events.addAll(closeStartOfBattleTurn(afterDraw, catalog, draw.rng(), frame, side));
            return new Decider.DecideOutcome.Decided(events);
        } else {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAStartOfBattleAbility(use.ability(), RuleId.BTL_BG_030));
        }

        events.addAll(closeStartOfBattleTurn(state, catalog, state.rng(), frame, side));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code HERO-BW-030} (Step 2): {@code use.player()} — named by the open {@code
     * Frame.BattleFrame.awaiting} — uses {@code use.hero()}'s own printed start-of-battle clause,
     * one of his own units currently in the contested area carrying a hero token. Zeratul's own
     * {@code Ability.ForcesOpponentToDestroyMatchingUnit} shares {@link #forcedDestroyStartOfBattle}
     * with the Technology-card path, naming {@code use.hero()} as the pending pause's own {@code
     * heroSource} (D4) so a later {@code Command.ChooseStartOfBattleForcedDestroyTarget} recomputes
     * the right ability even for a Tassadar player who also owns a matching Protoss Technology
     * card. Always a free action — no hero start-of-battle clause prints a cost. Jim Raynor's own
     * {@code Ability.GrantsBattleWideBonus} clause is <em>not</em> reachable through this command
     * (gap-fix, see {@code docs/plans/gap-fix-raynor-automatic-bonus-plan.md}): his printed text
     * ("when it is present at the start of a battle, receive +1 attack") carries no optionality and
     * is not one of {@code BTL-BG-030}'s Step-2 abilities, so it's granted automatically by {@link
     * BattleDecider#battleInitEvents} instead — naming him here refuses with {@code
     * NotAHeroStartOfBattleAbility}, the same rejection a hero with no Step-2 clause at all gets.
     */
    static Decider.DecideOutcome decideUseHeroStartOfBattleAbility(
            GameState state, Catalog catalog, Command.UseHeroStartOfBattleAbility use) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.HERO_BW_030);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

        Unit hero = state.units().get(use.hero());
        if (hero == null || !use.hero().owner().equals(use.player())
                || !UnitLocationQuery.isInArea(hero, frame.planet(), frame.areaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitNotInContestedArea(
                    use.hero(), frame.planet(), frame.areaIndex(), RuleId.HERO_BW_030));
        }
        Optional<Ability.ForcesOpponentToDestroyMatchingUnit> forcesDestroy = heroStartOfBattleAbilityOf(catalog, hero);
        if (forcesDestroy.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAHeroStartOfBattleAbility(use.hero(), RuleId.HERO_BW_030));
        }
        return forcedDestroyStartOfBattle(
                state, catalog, frame, side, use.player(), use.order(), forcesDestroy.get(), Optional.of(use.hero()));
    }

    /**
     * {@code RuleId.BTL_BG_030} Step 2's forced-destroy branch, shared by {@link
     * #decideUseStartOfBattleAbility} (a Technology card) and {@link
     * #decideUseHeroStartOfBattleAbility} (Zeratul): checks {@code forcesDestroy}'s own {@code
     * requiredSide}/{@code requiredOwnUnitPresent} gates (BW9.11), then either fizzles straight into
     * {@link #closeStartOfBattleTurn} (an empty candidate pool) or opens {@link
     * Event.StartOfBattleForcedDestroyChoiceAwaited} with {@code heroSource} recording which of the
     * two sources triggered it (D4).
     */
    private static Decider.DecideOutcome forcedDestroyStartOfBattle(
            GameState state, Catalog catalog, Frame.BattleFrame frame, BattleSide side, PlayerId player,
            OrderId order, Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy, Optional<UnitId> heroSource) {
        if (forcesDestroy.requiredSide().isPresent() && forcesDestroy.requiredSide().get() != side) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.ForcedDestroyAbilityWrongBattleSide(RuleId.BTL_BG_030));
        }
        boolean ownRequiredUnitPresent = BattleQuery.unitsInContestedArea(state, frame, player).stream()
                .anyMatch(unit -> forcesDestroy.requiredOwnUnitPresent()
                        .matches(UnitDefQuery.of(catalog, state.ruleset().broodWar(), unit.type()), state.units().get(unit)));
        if (!ownRequiredUnitPresent) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.ForcedDestroyAbilityRequiredUnitAbsent(RuleId.BTL_BG_030));
        }
        PlayerId opposingController = side == BattleSide.ATTACKER ? frame.defender() : frame.attacker();
        PSet<UnitId> candidates =
                startOfBattleForcedDestroyCandidates(state, catalog, frame, player, opposingController, forcesDestroy);
        List<Event> events = new ArrayList<>();
        if (candidates.isEmpty()) {
            events.addAll(closeStartOfBattleTurn(state, catalog, state.rng(), frame, side));
        } else {
            events.add(new Event.StartOfBattleForcedDestroyChoiceAwaited(order, side, heroSource));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code HERO-BW-030}: {@code hero}'s own {@code CombatValueRules#heroAbilities} entry that
     * classifies as a genuine {@code BTL-BG-030} Step-2 action — {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} at {@code AbilityTiming#START_OF_BATTLE}
     * (Zeratul) — mirroring {@link #startOfBattleAbilityOf}'s own tech-card lookup for a hero
     * source instead. Empty for a hero with no such clause (Fenix, The Norad II, Gantrithor) — and,
     * since the gap-fix in {@code docs/plans/gap-fix-raynor-automatic-bonus-plan.md}, also empty for
     * Jim Raynor: his own {@code Ability.GrantsBattleWideBonus} clause is no longer a player-chosen
     * Step-2 command target, so it's deliberately excluded here (granted automatically instead, see
     * {@link BattleDecider#battleInitEvents}).
     */
    private static Optional<Ability.ForcesOpponentToDestroyMatchingUnit> heroStartOfBattleAbilityOf(
            Catalog catalog, Unit hero) {
        for (Ability ability : CombatValueRules.heroAbilities(catalog, hero)) {
            if (ability instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy
                    && forcesDestroy.timing() == AbilityTiming.START_OF_BATTLE) {
                return Optional.of(forcesDestroy);
            }
        }
        return Optional.empty();
    }

    /**
     * D4 (BW9.9, {@code RuleId.BTL_BG_030} Step 2): {@code choose.player()} must be the side
     * opposing whichever side the open {@code Frame.BattleFrame.pending}'s own {@code
     * PendingBattleDecision.StartOfBattleForcedDestroy.abilityOwner} names — the same
     * opponent-chooses shape {@code SkirmishResolutionDecider#decideChooseForcedDestroyTarget} uses
     * for its own Step-7 instance. {@code choose.target()} must be one of the triggering ability's
     * own recomputed candidates. Destroys it ({@link Event.UnitDestroyed}), clears the pause
     * ({@link Event.StartOfBattleForcedDestroyResolved}), then continues Step 2's own turn cycle
     * exactly as {@link #decideUseStartOfBattleAbility}'s own tail does.
     */
    static Decider.DecideOutcome decideChooseStartOfBattleForcedDestroyTarget(
            GameState state, Catalog catalog, Command.ChooseStartOfBattleForcedDestroyTarget choose) {
        BattleDecider.FrameTurn turn = BattleDecider.battleFrameTurn(state, choose.order());
        if (!(turn instanceof BattleDecider.FrameTurn.Ready(Frame.BattleFrame frame))) {
            return ((BattleDecider.FrameTurn.Refused) turn).outcome();
        }
        if (frame.pendingStartOfBattleForcedDestroy().isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoStartOfBattleForcedDestroyChoicePending(RuleId.BTL_BG_030));
        }
        PendingBattleDecision.StartOfBattleForcedDestroy pending = frame.pendingStartOfBattleForcedDestroy().get();
        BattleSide abilityOwner = pending.abilityOwner();
        BattleSide opponentSide = abilityOwner == BattleSide.ATTACKER ? BattleSide.DEFENDER : BattleSide.ATTACKER;
        PlayerId ownerController = abilityOwner == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        PlayerId expected = opponentSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        if (!choose.player().equals(expected)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, choose.player(), RuleId.BTL_BG_030));
        }

        Ability.ForcesOpponentToDestroyMatchingUnit ability =
                startOfBattleForcedDestroyAbility(state, catalog, frame, abilityOwner, pending.heroSource());
        PSet<UnitId> candidates =
                startOfBattleForcedDestroyCandidates(state, catalog, frame, ownerController, expected, ability);
        if (!candidates.contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.UnitNotAnEligibleCasualty(choose.target(), RuleId.BTL_BG_030));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.UnitDestroyed(expected, choose.target(), new UnitLossCause.CardEffect(
                ownerController,
                pending.heroSource().isPresent()
                        ? Optional.empty()
                        : BattleQuery.cardGranting(state, catalog, ownerController, List.of(), ability),
                pending.heroSource())));
        events.add(new Event.StartOfBattleForcedDestroyResolved(choose.order()));
        events.addAll(closeStartOfBattleTurn(state, catalog, state.rng(), frame, abilityOwner));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code opposingController}'s own units currently in the contested area ({@code
     * BattleQuery#unitsInContestedArea}) matching {@code ability.predicate()} ({@code
     * engine.query.UnitPredicateQuery}, D2/BW9.10) — always {@code CandidateScope.BATTLE}'s own
     * pool: {@code CandidateScope.SKIRMISH} never pairs with {@code AbilityTiming#START_OF_BATTLE}
     * on any printed card, since Step 2 precedes Step 5's skirmish arrangement entirely, so there
     * is no skirmish yet to scope a candidate pool to.
     */
    private static PSet<UnitId> startOfBattleForcedDestroyCandidates(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId abilityOwnerController,
            PlayerId opposingController, Ability.ForcesOpponentToDestroyMatchingUnit ability) {
        PSet<UnitId> candidates = HashTreePSet.empty();
        for (UnitId unit : BattleQuery.unitsInContestedArea(state, frame, opposingController)) {
            if (UnitPredicateQuery.matches(state, catalog, frame, abilityOwnerController, unit, ability.predicate())) {
                candidates = candidates.plus(unit);
            }
        }
        return candidates;
    }

    /**
     * The single {@code Ability.ForcesOpponentToDestroyMatchingUnit} that triggered this pending
     * pause — recomputed rather than threaded through the pending facet directly, the same "pure
     * given nothing else changes it" recomputation {@code
     * SkirmishResolutionDecider#forcesOpponentToDestroyMatchingUnitAbility} already uses. {@code
     * heroSource} (D4, BW10.4) picks which of the two possible sources to recompute from: {@code
     * abilityOwnerSide}'s own {@link CombatValueRules#heroAbilities} when present (Zeratul), else
     * his {@code Player.playAreaTechnologies} as before (Charon Boosters/Leg Enhancements) — needed
     * because a Tassadar player can legally own both at once, so scanning both unconditionally could
     * find the wrong one.
     */
    private static Ability.ForcesOpponentToDestroyMatchingUnit startOfBattleForcedDestroyAbility(
            GameState state, Catalog catalog, Frame.BattleFrame frame, BattleSide abilityOwnerSide,
            Optional<UnitId> heroSource) {
        if (heroSource.isPresent()) {
            for (Ability ability : CombatValueRules.heroAbilities(catalog, state.units().get(heroSource.get()))) {
                if (ability instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy) {
                    return forcesDestroy;
                }
            }
            throw new IllegalStateException(
                    "StartOfBattleForcedDestroy pending with no matching hero Ability.ForcesOpponentToDestroyMatchingUnit");
        }
        PlayerId owner = abilityOwnerSide == BattleSide.ATTACKER ? frame.attacker() : frame.defender();
        for (CardId card : state.players().get(owner).playAreaTechnologies()) {
            Optional<Ability> ability = startOfBattleAbilityOf(catalog, card);
            if (ability.isPresent() && ability.get() instanceof Ability.ForcesOpponentToDestroyMatchingUnit forcesDestroy) {
                return forcesDestroy;
            }
        }
        throw new IllegalStateException(
                "StartOfBattleForcedDestroy pending with no matching Ability.ForcesOpponentToDestroyMatchingUnit");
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
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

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
        // UnitIconSet.matches reads id/type plus (BW10.3) the live instance's own heroFrom — the
        // def half never differs under broodWarUnitOverlays() (SET-BW-008).
        boolean requiredUnitPresent = BattleQuery.unitsInContestedArea(state, frame, use.player()).stream()
                .anyMatch(unit -> consume.requiredUnitPresent().matches(catalog.units().get(unit.type()), state.units().get(unit)));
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
            events.add(new Event.UnitDestroyed(use.player(), unit, new UnitLossCause.CardEffect(
                    use.player(), Optional.of(use.ability()), Optional.empty())));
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
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, pass.order(), pass.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }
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
     * like {@code Command.UseStartOfBattleAbility}'s own tail. A nonzero-health grant (Flawless
     * Defense Plan) is refused with {@code Rejection.HealthBonusAlreadyGranted} if {@code side}
     * already carries an active health bonus — a guard token discarded earlier this battle
     * ({@code DEF-BW-060}'s no-combine rule, gap-fix; see {@link #hasActiveHealthBonus}). Flawless
     * Attack Plan's own {@code (2, 0)} never trips this, since it carries no health component.
     */
    static Decider.DecideOutcome decideUseEventCardStartOfBattleAbility(
            GameState state, Catalog catalog, Command.UseEventCardStartOfBattleAbility use) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

        EventCardAbilityCheck abilityCheck = ownedInPlayAreaAbility(state, catalog, use.player(), use.card());
        if (abilityCheck instanceof EventCardAbilityCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Ability ability = ((EventCardAbilityCheck.Ok) abilityCheck).ability();
        if (!(ability instanceof Ability.GrantsBattleWideBonus) && !(ability instanceof Ability.ForcesOpponentCardsFirstFaceUp)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotAStartOfBattleEventCardAbility(use.card(), RuleId.BTL_BG_030));
        }
        if (ability instanceof Ability.GrantsBattleWideBonus candidate && candidate.healthBonus() > 0
                && hasActiveHealthBonus(frame, side)) {
            return new Decider.DecideOutcome.Refused(new Rejection.HealthBonusAlreadyGranted(RuleId.DEF_BW_060));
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
     * {@code BTL-BW-035}/{@code DEF-BW-060} (BW6, Step 2; gap-fix — see {@code
     * docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md}): a guard token is fixed at
     * {@code +2} health, unlike a Combat card. Shared by {@link #decideUseGuardToken} and {@link
     * #decideUseEventCardStartOfBattleAbility}.
     */
    static final Ability.GrantsBattleWideBonus GUARD_TOKEN_HEALTH_BONUS = new Ability.GrantsBattleWideBonus(0, 2);

    /**
     * {@code DEF-BW-060}: whether {@code side} already carries an active health-bonus grant this
     * battle — a guard token discarded earlier ({@code Frame.BattleFrame.guardTokenHealthBonus}),
     * or a nonzero-health {@code battleWideBonus} entry (today only Flawless Defense Plan; Flawless
     * Attack Plan and Raynor's hero ability are attack-only and never set this). Shared by {@link
     * #decideUseGuardToken} and {@link #decideUseEventCardStartOfBattleAbility}'s own
     * Flawless-Defense-Plan branch, so the refusal is symmetric regardless of which source acts
     * first. Not consulted by {@link #decideUseHeroStartOfBattleAbility}: no currently-printed hero
     * ability grants a nonzero health bonus, so the check would be dead code today — revisit if a
     * future hero prints one.
     */
    private static boolean hasActiveHealthBonus(Frame.BattleFrame frame, BattleSide side) {
        Ability.GrantsBattleWideBonus existing = frame.battleWideBonus().get(side);
        return frame.guardTokenHealthBonus().contains(side) || (existing != null && existing.healthBonus() > 0);
    }

    /**
     * {@code BTL-BW-035}/{@code DEF-BW-060} (BW6, Step 2; gap-fix): {@code use.player()} — always
     * the defender ({@code DEF-BW-060}'s own printed "the defender may discard") — discards {@code
     * use.token()}, one of his own {@code GuardToken}s currently sitting in the contested area, for
     * a whole-battle {@code +2} health bonus. Unlike {@code BTL-BG-030}'s shared-slot abilities, a
     * guard token is <em>not</em> one of that cap's "start of battle" abilities: it's legal at any
     * point while Step 2 is open — gated by {@link BattleDecider#openStep}, not {@code awaitedTurn}
     * — and never calls {@link #closeStartOfBattleTurn}, so it never consumes the shared slot or
     * advances the turn cursor. The defender must still separately use/pass their own ordinary
     * Step-2 action to close Step 2; discarding the guard token after doing so is too late, since
     * {@code openStep} refuses once {@code frame.step()} has moved on ({@code WrongBattleStep}).
     * {@code DEF-BW-060}'s own "may not be combined with any other health-bonus ability" is
     * enforced explicitly here via {@link #hasActiveHealthBonus} — no longer "free" from a shared
     * slot the guard token no longer participates in.
     */
    static Decider.DecideOutcome decideUseGuardToken(GameState state, Catalog catalog, Command.UseGuardToken use) {
        BattleDecider.OpenStepTurn turn = BattleDecider.openStep(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BW_035);
        if (!(turn instanceof BattleDecider.OpenStepTurn.Ready(Frame.BattleFrame frame, BattleSide side))) {
            return ((BattleDecider.OpenStepTurn.Refused) turn).outcome();
        }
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
        if (hasActiveHealthBonus(frame, side)) {
            return new Decider.DecideOutcome.Refused(new Rejection.HealthBonusAlreadyGranted(RuleId.DEF_BW_060));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.GuardTokenDiscardedForHealthBonus(
                use.player(), side, use.token(), GUARD_TOKEN_HEALTH_BONUS));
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
     * Survivors are taken in {@code use.units()}'s own priority order when it names one. A unit the
     * destination's area restriction excludes ({@code RuleId.UNIT_BW_015}) is destroyed too, and a
     * destination admitting none of his units is refused (ui-browser#97: a Hydralisk used to land
     * in Hydrax's flying-only area).
     * When the defender plays it, the attacker loses his own units beyond the contested area's unit
     * limit too ({@code BTL-BG-260}/{@code UNIT-BG-010}), his choice of which ({@code
     * Command.DestroyExcessUnits}).
     * Unlike every other Step 2 action, this doesn't call {@link #closeStartOfBattleTurn} at all: the
     * battle is over, so it closes via {@link BattleOutcomeDecider#concludeBattle} directly instead,
     * mirroring {@code decideRetreat}'s own tail.
     */
    static Decider.DecideOutcome decideUseRetreatEventCard(
            GameState state, Catalog catalog, Command.UseRetreatEventCard use) {
        BattleDecider.AwaitedTurn turn = BattleDecider.awaitedTurn(
                state, use.order(), use.player(), BattleStep.START_OF_BATTLE_ABILITIES, RuleId.BTL_BG_030);
        if (!(turn instanceof BattleDecider.AwaitedTurn.Ready(Frame.BattleFrame frame, BattleSide _))) {
            return ((BattleDecider.AwaitedTurn.Refused) turn).outcome();
        }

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

        List<UnitId> inArea = BattleQuery.unitsInContestedArea(state, frame, use.player());
        List<UnitId> units;
        if (use.units().isEmpty()) {
            units = inArea;
        } else {
            // The player's own priority order (ui-browser#97): every one of his units in the
            // contested area exactly once, the same shape Command.Retreat.units already checks.
            if (use.units().size() != inArea.size() || new HashSet<>(use.units()).size() != use.units().size()) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.RetreatUnitCountMismatch(inArea.size(), use.units().size(), RuleId.BTL_BG_030));
            }
            Set<UnitId> inAreaSet = new HashSet<>(inArea);
            for (UnitId unit : use.units()) {
                if (!inAreaSet.contains(unit)) {
                    return new Decider.DecideOutcome.Refused(new Rejection.UnitNotInContestedArea(
                            unit, frame.planet(), frame.areaIndex(), RuleId.BTL_BG_030));
                }
            }
            units = use.units();
        }

        // RuleId.UNIT_BW_015: a ground unit never enters a flying-only area (or vice versa). Such a
        // unit cannot retreat and is destroyed (BTL-BG-310), exactly as BattleOutcomeDecider
        // .decideRetreat's own Step 9 retreat treats it. Unlike Step 9's retreat, though, playing
        // this card is optional, so a destination that admits NONE of the player's units is not a
        // retreat at all and is refused rather than offered as a way to lose the whole stack.
        AreaDef destArea = planetDef.areas().get(use.destAreaIndex());
        boolean anyAdmitted = units.stream().anyMatch(
                unit -> AreaRestrictionQuery.permitsUnit(destArea, catalog.units().get(unit.type()).type()));
        if (!units.isEmpty() && !anyAdmitted) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaRestrictsUnitType(frame.planet(), use.destAreaIndex(), RuleId.UNIT_BW_015));
        }

        int limit = planetDef.unitLimitPerArea().get(use.destAreaIndex());
        int occupied = ConstructionQuery.effectiveUnitCountInArea(state, catalog, use.player(), frame.planet(), use.destAreaIndex());
        int capacity = Math.max(0, limit - occupied);

        List<Event> events = new ArrayList<>();
        events.add(new Event.EventCardDiscardedFromPlayArea(use.player(), use.card()));
        int placed = 0;
        for (UnitId unit : units) {
            // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
            UnitType type = catalog.units().get(unit.type()).type();
            if (AreaRestrictionQuery.permitsUnit(destArea, type) && placed < capacity) {
                placed++;
                events.add(new Event.UnitMoved(unit, frame.planet(), use.destAreaIndex()));
            } else {
                events.add(new Event.UnitDestroyed(
                        use.player(), unit, BattleOutcomeDecider.couldNotEnter(destArea, type)));
            }
        }
        // RuleId.BTL_BG_260/UNIT_BG_010: when the defender retreats this way, the attacker is left
        // alone in the area, and MOB-BG-090's limit-plus-two allowance ends with the canceled
        // battle. Per docs/reference/Ambiguous_rules_HQ_revised.pdf ("Retreat Event Card"), Steps
        // 2-9 are canceled for the attacker, Step 9's retreat included, so his excess units are
        // destroyed rather than retreated, and he decides which ones (bug-reports#7). Without this
        // an attack at limit-plus-two stayed over the limit for the rest of the game (ui-browser#98).
        GameState after = Applier.applyAll(state, events);
        if (use.player().equals(frame.defender())) {
            int excess = BattleOutcomeDecider.attackerExcess(after, catalog, frame);
            if (excess > 0) {
                int before = events.size();
                if (BattleOutcomeDecider.loseAttackerExcess(after, frame, excess, events)) {
                    events.add(before, new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS));
                    return new Decider.DecideOutcome.Decided(events);
                }
                after = Applier.applyAll(after, events.subList(before, events.size()));
            }
        }
        return new Decider.DecideOutcome.Decided(BattleOutcomeDecider.concludeBattle(after, catalog, frame, events));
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
