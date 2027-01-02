package engine.event;

import engine.catalog.Ability;
import engine.catalog.BuildingDefId;
import engine.catalog.Faction;
import engine.catalog.InstallationDefId;
import engine.catalog.ModuleDefId;
import engine.catalog.PlanetDefId;
import engine.catalog.ResourceType;
import engine.catalog.Stage;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.state.ArmedLeadershipEffect;
import engine.state.BaseId;
import engine.state.BattleOutcome;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.ConquestPointTokenId;
import engine.state.Depletion;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.GuardTokenId;
import engine.state.HeroRetaliationTarget;
import engine.state.Frame;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PendingBattleDecision;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResearchStep;
import engine.state.ResourceCardId;
import engine.state.Rng;
import engine.state.TechnologyDestination;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.SetupStep;
import engine.state.TransportId;
import engine.state.TriggeredCollateralDamage;
import engine.state.TriggeredSplash;
import engine.state.ScenarioItem;
import engine.state.ScenarioItemPlace;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import engine.state.VictoryResolution;
import java.util.Map;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import engine.catalog.UnitDefId;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Typed deltas describing what happened (docs/architecture.md §3.1) — emitted by {@code Decider},
 * folded through {@code Applier}, and redacted per-player by the view projector (§6) before
 * reaching a client.
 *
 * <p>Every event exposes {@link #rngAfter()}, overridden only by events whose {@code decide}
 * actually consumed randomness.
 */
public sealed interface Event {

    default Optional<Rng> rngAfter() {
        return Optional.empty();
    }

    /**
     * {@code id}'s owner placed a face-down order on {@code planet} ({@code
     * PLAN-BG-010/020/030/050/080}). {@code Applier} appends {@code id} to {@code planet}'s stack
     * in {@code GameState.orderStacks} (and records the {@code Order} itself in {@code
     * GameState.orders}) and advances/pops the {@code PlanningFrame}'s pending schedule. When this
     * is the round's last placement, {@code decide} also emits {@link ExecutionPhaseBegan}
     * alongside this event, rather than {@code Applier} inferring the phase change from an empty
     * pending schedule (docs/architecture.md §3.1). The view projector redacts this to {@code
     * RedactedOrder(owner)} for every viewer, including {@code id}'s own owner ({@code
     * PLAN-BG-060} — docs/architecture.md §6); position is implicit in the stack's list order, not
     * carried as a field.
     */
    record OrderPlaced(OrderId id, PlanetId planet) implements Event {
    }

    /**
     * The Planning Phase has ended and the Execution Phase begins, with {@code firstPlayer}
     * (always {@code Flow.turnOrder()}'s first player, {@code EXEC-BG-010}) as the first to act.
     * Emitted by {@code decide} alongside the round's last {@link OrderPlaced} — the phase
     * transition is a genuine, self-sufficient domain fact in its own right, not something a
     * client should have to infer from the absence of further placements (docs/architecture.md §3.1).
     * {@code Applier} replaces the top of the flow stack with a fresh {@code Frame.ExecutionFrame}.
     * Fully visible to every viewer: whose turn it is is always public.
     */
    record ExecutionPhaseBegan(PlayerId firstPlayer) implements Event {
    }

    /**
     * {@code order}'s owner revealed it on {@code planet} — the first of {@code EXEC-BG-030}'s
     * three distinct facts (reveal, execute, return-and-advance), split apart since a Build
     * order's sub-steps ({@code Frame.BuildFrame}) span multiple commands, so the order cannot
     * both stay revealed-and-in-progress and already have handed the turn to the next player.
     * Emitted only
     * by {@code Command.RevealOrder}, the player's mandatory first act each turn — {@code
     * Command.ExecuteOrder}/{@code TakeEventCardOption} no longer emit this themselves, they only
     * ever resolve an order this event already revealed. {@code Applier} installs {@code order}
     * as {@code Frame.ExecutionFrame.revealed} (the gate that makes those two follow-ups legal
     * for exactly this order); it does not remove {@code order} from {@code GameState.orders}/
     * {@code orderStacks}, and does not touch {@code current} — the token stays face-up, still
     * top-of-stack, blocking anything beneath it ({@code EXEC-BG-020}), until a later
     * {@link OrderReturned}. Never itself pushes {@code Frame.BuildFrame} — that only happens once
     * {@code Command.ExecuteOrder} actually commits to executing (see {@link BuildingStarted}),
     * since {@code EXEC-BG-050}'s Event-card option must still be a real, reachable alternative
     * after the type is public. Emitted whenever an order is named, whether it goes on to be
     * genuinely executed ({@link OrderReturned} follows, possibly via a {@link BuildingStarted}
     * detour) or discarded via the voluntary Event-card option ({@link EventCardDrawn} follows
     * first) — {@code EXEC-BG-050}'s "instead of executing a <em>revealed</em> order's ability"
     * wording means the type becomes public either way. The view projector redacts this to
     * {@code RedactedEvent.OrderRevealed(owner, type, planet)} for every viewer, publicly visible
     * in full, unlike the face-down {@code OrderPlaced}.
     */
    record OrderRevealed(OrderId order, PlanetId planet) implements Event {
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D12, BW3.6) Fired alongside {@link OrderRevealed}
     * whenever the reveal enrolls at least one other player with a live reaction (Maelstrom,
     * Conclave Fleet) — {@code Command.ExecuteOrder}/{@code TakeEventCardOption} are refused until
     * {@code pending} drains, mirroring {@link PlanningPhaseBegan}'s own {@code
     * pendingPreemptiveActionChoices} field exactly (F14). Never fired for an ordinary reveal with
     * no such card in play.
     */
    record OrderRevealReactionsOpened(PSet<PlayerId> pending) implements Event {
    }

    /**
     * {@code player} — enrolled on the open roster — declines his own live reaction, leaving the
     * revealed order otherwise untouched.
     */
    record OrderRevealReactionDeclined(PlayerId player) implements Event {
    }

    /**
     * (docs/brood-war-plan.md §3 Decisions D8/D12, BW9.14 Maelstrom) {@code player} — enrolled on
     * the open roster — uses his own live reaction instead of declining: removed from {@code
     * Frame.ExecutionFrame.pendingOrderRevealReactions} exactly like {@link
     * OrderRevealReactionDeclined}, and also added to {@code Frame.ExecutionFrame.maelstromBlockers}
     * for the rest of the revealed order's own Move Units step. The {@code KEY-BG-120} cost itself
     * (the card returning to {@code player}'s Technology deck) is {@link
     * PlayAreaTechnologyReturnedToDeck}, reused verbatim rather than duplicated here.
     */
    record MaelstromUsed(PlayerId player) implements Event {
    }

    /**
     * {@code order}'s owner committed to executing it via {@code Command.ExecuteOrder}, and it has
     * at least one reachable {@link BuildStep} ({@code BLD-BG-020}/{@code BLD-BG-040}/{@code
     * BLD-BG-050}/{@code BLD-BG-060}) — {@code decide} computes {@code step} (the first reachable
     * one, per {@code engine.query.BuildOrderQuery}) since "which step is reachable" is a rule
     * evaluation, never {@code Applier}'s job (docs/architecture.md §3.1). {@code Applier} pushes
     * {@code Frame.BuildFrame(step, order, planet)} above the enclosing {@code
     * Frame.ExecutionFrame}, leaving {@code orders}/{@code orderStacks} and {@code
     * ExecutionFrame.current} untouched — the order stays revealed and in progress until a much
     * later {@link OrderReturned}, once every reachable sub-step has been passed ({@code
     * Command.PassBuildStep}). Not emitted at all when neither a friendly base nor a friendly unit
     * is present on the active planet at all ({@code BLD-BG-070}: the order has no effect, so
     * {@code decideExecuteOrder} falls through to the ordinary no-op {@link OrderReturned}/
     * {@link ExecutionTurnAdvanced} pair instead). The view projector redacts this to {@code
     * RedactedEvent.BuildingStarted(owner, planet, step)} for every viewer — the order's type was
     * already made public by the preceding {@code OrderRevealed}, and committing to build is
     * itself a public act.
     */
    record BuildingStarted(OrderId order, PlanetId planet, BuildStep step) implements Event {
    }

    /**
     * The open {@code Frame.BuildFrame} for {@code order} advances to {@code step}, the next
     * reachable sub-step after the frame's current one ({@code BLD-BG-030}: fixed order, no
     * revisiting) — {@code decide} (via {@code engine.query.BuildOrderQuery.nextReachableStep})
     * computes which step that is; {@code Applier} only ever installs it. Emitted by {@code
     * Command.PassBuildStep} exactly when a next reachable step still exists; when none does,
     * {@code PassBuildStep} instead emits {@link OrderReturned}/{@link ExecutionTurnAdvanced} to
     * close the order out, popping the frame. The view projector redacts this to {@code
     * RedactedEvent.BuildStepAdvanced(owner, step)} for every viewer — always public, the same
     * treatment {@link BuildingStarted} gets.
     */
    record BuildStepAdvanced(OrderId order, BuildStep step) implements Event {
    }

    /**
     * {@code order}'s token returns to its owner's play area from {@code planet}'s stack
     * ({@code EXEC-BG-030}/{@code EXEC-BG-050}: the second half of "returns to the play area,
     * revealing the next order below, if any") — {@code Applier} removes it from
     * {@code GameState.orders} and pops it off {@code orderStacks}. Always preceded by an
     * {@link OrderRevealed} for the same {@code order} (possibly with an {@link EventCardDrawn} in
     * between, for the voluntary-forfeiture case); never carries {@code next} itself — that's a
     * separate fact, {@link ExecutionTurnAdvanced}, since the two don't always coincide once a
     * type-specific frame can defer the return well past the reveal. The view projector
     * redacts this to {@code RedactedEvent.OrderReturned(owner, planet, toSpecialOrderPool)} for
     * every viewer — the type was already made public by the preceding {@code OrderRevealed}, so
     * this event doesn't need to restate it.
     *
     * <p>{@code toSpecialOrderPool} ({@code RuleId.SPO_BW_035}/{@code SPO_BW_037}, Brood War):
     * {@code true} when this return installs the token into {@code Player.specialOrderPool}
     * instead of the ordinary unused supply — {@code decide} judges this via {@code
     * SpecialOrderQuery.returnsToSpecialOrderPool} (a genuinely gold order, executed off a planet
     * where its owner doesn't control a strategic area); {@code Applier} only ever installs the
     * already-computed fact. A convenience two-arg overload defaults this {@code false} for every
     * call site that can never route to the pool (the Event-card option, obstruction/elimination's
     * forced return), mirroring the {@code faceUp}/{@code Ability.Gain} unconditional-constructor
     * precedent.
     */
    record OrderReturned(OrderId order, PlanetId planet, boolean toSpecialOrderPool) implements Event {
        public OrderReturned(OrderId order, PlanetId planet) {
            this(order, planet, false);
        }
    }

    /**
     * The Execution Phase's turn cursor moves to {@code next} ({@code EXEC-BG-010}/{@code
     * EXEC-BG-080}) — {@code Applier} installs it on {@code Frame.ExecutionFrame.current},
     * clearing {@code revealed} back to empty. {@code decide}, not {@code Applier}, computes
     * {@code next} via {@code ExecutionTurnQuery.nextTurn} against the pre-fold state, per
     * docs/architecture.md §3.1: "who's next" is a rule evaluation, not a mechanical fold. Shared by
     * every way an order's turn concludes — real execution and voluntary Event-card forfeiture
     * alike, rather than each carrying its own redundant copy of {@code next}. Involuntary
     * obstruction ({@code EXEC-BG-070}) is resolved automatically by {@code
     * Decider.resolveObstruction} and does not fold this event. The view projector redacts this to {@code
     * RedactedEvent.ExecutionTurnAdvanced(next)} for every viewer — whose turn is next is always
     * public.
     */
    record ExecutionTurnAdvanced(PlayerId next) implements Event {
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D13, BW5.3) {@code order}'s owner chose, via {@code
     * Command.ExecuteOrder.starTreatAsSpecial()}, to treat his Mengsk-only Star order as special
     * for the whole duration of this execution — {@code decide} emits this once, ahead of the
     * {@link BuildingStarted}/{@link MobilizationStarted}/{@link ResearchStarted} its own effective-
     * type choice dispatches into, since it's only ever the {@code STAR} branch of {@code
     * decideExecuteOrder} that fires it. {@code Applier} folds it onto the currently-open {@code
     * Frame.ExecutionFrame} (still on top of the stack at this instant — the type-specific frame
     * push happens immediately after, in the very same {@code Decider.DecideOutcome}) via {@code
     * Frame.ExecutionFrame#withStarTreatedAsSpecial(true)}; {@code
     * engine.query.SpecialOrderQuery#executesAsSpecial}'s own third disjunct reads it back by
     * scanning the stack for that frame, at whatever depth it now sits beneath the pushed frame(s).
     * Never emitted for a non-{@code STAR} order, and never emitted twice for the same execution.
     * The view projector redacts this to {@code RedactedEvent.StarOrderTreatedAsSpecial(order)} for
     * every viewer — an execution-time capability choice is a public act, exactly like {@code
     * OrderId#special} itself already is once an order is revealed.
     */
    record StarOrderTreatedAsSpecial(OrderId order) implements Event {
    }

    /**
     * {@code player} drew {@code card} from the top of {@code GameState.eventDeck} — a
     * deterministic pop, not an {@code Rng} draw, since the deck is shuffled once, during Setup,
     * not redrawn from randomness on each draw. {@code Applier} files {@code card} into {@code
     * GameState.eventCards} at {@code EventCardLocation.DrawnUnread(player)} ({@code
     * EXEC-BG-060}: secret from everyone, including {@code player} himself). The bare draw fact,
     * with no order or turn-advance baggage — reused wherever a bare card-draw fact is needed with
     * neither an order nor a turn-advance attached (e.g. {@code EXEC-BG-050}'s voluntary
     * Event-card option, always preceded by an {@link OrderRevealed} and followed by an {@link
     * OrderReturned} for the forfeited order; a Research order's {@code RCH-BG-030} step). The
     * view projector redacts this to
     * {@code RedactedEvent.EventCardDrawn(player)} for every viewer — {@code player} is public,
     * but which card was drawn is opaque even to {@code player} himself, the second structurally
     * distinct kind of hidden information after the face-down {@code OrderPlaced}.
     */
    record EventCardDrawn(PlayerId player, EventCardId card) implements Event {
    }

    /**
     * {@code order}'s owner built {@code count} workers ({@code RuleId.BLD_BG_080}: any number
     * may be built) while {@code Frame.BuildFrame} sits at {@link BuildStep#UNITS}, paying via
     * {@code payments} — {@code decide} already classified every card via {@code
     * engine.query.ResourcePaymentQuery#classify}, so {@code
     * Applier} only ever installs the outcome, never re-classifying. New workers arrive directly
     * in {@code WorkerPool.unavailable} (already spent this round), not {@code available}. {@code
     * discountUsed} ({@code SPO-BG-060}) is whether this purchase claimed the special
     * order's one-resource discount, already validated by {@code decide} — {@code Applier} marks
     * {@code Frame.BuildFrame.specialDiscountUsed} from it, never re-validating. {@code
     * tokensSpent} ({@code RuleId.RES_BW_105}): how many resource tokens of each type {@code
     * decide} already validated and folded into this payment — empty for every base-game purchase.
     * The view projector redacts this to {@code RedactedEvent.WorkersBuilt(owner, count)} for every
     * viewer — building is a public act.
     */
    record WorkersBuilt(
            OrderId order, int count, Map<ResourceCardId, CardPayment> payments, boolean discountUsed,
            Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * (Make Do With Little, BW10.11, {@code RuleId.LEAD_BW_050}) {@code order}'s owner claimed this
     * Build order's one free worker or transport — always immediately followed, in the same
     * decision, by the {@link WorkersBuilt} (count 1) or {@link TransportBuilt} it pays for, with
     * empty {@code payments}/{@code tokensSpent}. {@code Applier} marks {@code
     * Frame.BuildFrame.freeBuildUsed}. The view projector redacts this to {@code
     * RedactedEvent.FreeBuildClaimed(owner)} for every viewer.
     */
    record FreeBuildClaimed(OrderId order) implements Event {
    }

    /**
     * {@code order}'s owner built {@code transport} on {@code route} ({@code RuleId.BLD_BG_090}/
     * {@code BLD_BG_100}) while {@code Frame.BuildFrame} sits at {@link BuildStep#UNITS}, paying
     * via {@code payments}. {@code decide} mints {@code transport}'s id (the next unused index
     * for this owner, docs/architecture.md §4 principle 2) since that's a derived fact, never
     * player-chosen. {@code discountUsed} ({@code SPO-BG-060}): see {@link WorkersBuilt}. {@code
     * tokensSpent} ({@code RuleId.RES_BW_105}): see {@link WorkersBuilt}.
     * The view projector redacts this to {@code RedactedEvent.TransportBuilt(owner,
     * transport, route)} for every viewer.
     */
    record TransportBuilt(
            OrderId order, TransportId transport, RouteId route, Map<ResourceCardId, CardPayment> payments,
            boolean discountUsed, Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * {@code order}'s owner built {@code unit} in {@code areaIndex} of {@code planet} ({@code
     * RuleId.BLD_BG_110}) while {@code Frame.BuildFrame} sits at {@link BuildStep#UNITS}, paying
     * via {@code payments}. {@code decide} mints {@code unit}'s id and computes {@code
     * unitsBuiltThisOrder} — the Build order's running tally after this construction, bounding
     * {@code RuleId.UNIT_BG_030}'s build limit — since both are rule evaluation, never {@code
     * Applier}'s job (docs/architecture.md §3.1). {@code Applier} installs {@code unitsBuiltThisOrder}
     * onto {@code Frame.BuildFrame.unitsBuilt} directly. {@code discountUsed} ({@code
     * SPO-BG-060}): see {@link WorkersBuilt}. {@code tokensSpent} ({@code RuleId.RES_BW_105}): see
     * {@link WorkersBuilt}. The view projector redacts this to
     * {@code RedactedEvent.UnitBuilt(owner, unit, planet, areaIndex)} for every viewer.
     */
    record UnitBuilt(
            OrderId order, UnitId unit, PlanetId planet, int areaIndex, int unitsBuiltThisOrder,
            Map<ResourceCardId, CardPayment> payments, boolean discountUsed, Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * (Covert Operations, Conclave Fleet — D11) {@code order}'s owner built {@code unit}, routed
     * onto {@code card} instead of an area of the active planet — {@code Command
     * .BuildUnitOntoLeadershipCard}'s own event, mirroring {@link UnitBuilt}'s shape minus {@code
     * planet}/{@code areaIndex} (replaced by {@code card}) since an off-board unit occupies neither.
     * {@code Applier} mints {@code Unit(unit, UnitLocation.HeldOnLeadershipCard(card))} and installs
     * {@code unitsBuiltThisOrder} onto {@code Frame.BuildFrame.unitsBuilt} exactly like {@link
     * UnitBuilt} does. Fully public — a unit taking the field, even off-board, is always visible.
     */
    record UnitBuiltOntoLeadershipCard(
            OrderId order, UnitId unit, LeadershipCardId card, int unitsBuiltThisOrder,
            Map<ResourceCardId, CardPayment> payments, boolean discountUsed, Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * (Covert Operations, D3.2 catalog data) {@code player}'s own Leadership card {@code card}
     * mints {@code units} directly onto it (D11) — Covert Operations' mandatory "place 3 Ghosts on
     * this card" (BW3.11), folded eagerly as part of {@code LeadershipDecider}'s own reveal-and-
     * resolve step, no player choice involved. Fully public.
     */
    record UnitsMintedOnLeadershipCard(PlayerId player, LeadershipCardId card, PSet<UnitId> units)
            implements Event {
    }

    /**
     * (Covert Operations, Conclave Fleet — D11/D12) {@code player} moves {@code units}, held on his
     * own {@code card}, into {@code areaIndex} of {@code planet} — shared by {@code Command
     * .MoveUnitsFromLeadershipCard} (Covert Operations, his own Mobilize order) and {@code Command
     * .UseConclaveFleetReaction} (Conclave Fleet, any player's Mobilize-order reveal); {@code decide}
     * has already validated the area unit limit either way. {@code Applier} rewrites each unit's
     * {@code UnitLocation} to {@code InArea(planet, areaIndex)} — the same "as if they were on the
     * planet" fact both cards' printed text describes. Fully public.
     */
    record UnitsMovedFromLeadershipCard(
            PlayerId player, LeadershipCardId card, PSet<UnitId> units, PlanetId planet, int areaIndex)
            implements Event {
    }

    /**
     * {@code order}'s owner built {@code base} in {@code areaIndex} of {@code planet} ({@code
     * RuleId.BLD_BG_120}) while {@code Frame.BuildFrame} sits at {@link BuildStep#BASE}, paying
     * via {@code payments} — legal only once per order ({@code Frame.BuildFrame.baseBuilt}) and
     * once per planet, ever ({@code RuleId.BLD_BG_130}). {@code decide} mints {@code base}'s id.
     * {@code Applier} installs the new {@code Base} and sets {@code
     * Frame.BuildFrame.baseBuilt = true}. {@code discountUsed} ({@code SPO-BG-060}): see
     * {@link WorkersBuilt}. {@code tokensSpent} ({@code RuleId.RES_BW_105}): see {@link
     * WorkersBuilt}. The view projector redacts this to {@code
     * RedactedEvent.BaseBuilt(owner, base, planet, areaIndex)} for every viewer.
     */
    record BaseBuilt(
            OrderId order, BaseId base, PlanetId planet, int areaIndex, Map<ResourceCardId, CardPayment> payments,
            boolean discountUsed, Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * {@code order}'s owner purchased {@code building} ({@code RuleId.BLD_BG_150}: at most one
     * building per order, tracked via {@code Frame.BuildFrame.buildingPurchased}) while {@code
     * Frame.BuildFrame} sits at {@link BuildStep#UPGRADES}, paying via {@code payments}. {@code
     * decide} looks up {@code building}'s {@code track}/{@code level} from the catalog and stamps
     * both here so {@code Applier} can install {@code Player.buildingLevels.put(track, level)}
     * without a {@code Catalog} dependency of its own (docs/architecture.md §3.1) — {@code
     * RuleId.BLD_BG_160}: the upgrade applies to all of the owner's bases, present and future, so
     * this is folded onto {@code Player} directly, never per-{@code Base}. {@code discountUsed}
     * ({@code SPO-BG-060}): see {@link WorkersBuilt}. {@code tokensSpent} ({@code
     * RuleId.RES_BW_105}): see {@link WorkersBuilt}. The view projector
     * redacts this to {@code RedactedEvent.BuildingPurchased(owner, building, track, level)} for
     * every viewer.
     */
    record BuildingPurchased(
            OrderId order, BuildingDefId building, BuildingType track, int level,
            Map<ResourceCardId, CardPayment> payments, boolean discountUsed, Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * {@code order}'s owner purchased {@code module} ({@code RuleId.BLD_BG_150}: at most one
     * module per order, tracked via {@code Frame.BuildFrame.modulePurchased}) while {@code
     * Frame.BuildFrame} sits at {@link BuildStep#UPGRADES}, paying via {@code payments}. {@code
     * Applier} increments {@code Player.moduleCounts.get(module.type())} by one — {@code
     * RuleId.MOD_BG_020}'s Supply-module build-limit bump is a derived read
     * ({@code engine.query.ConstructionQuery#unitBuildLimit}) over this count, not a separately
     * stored fact. {@code discountUsed} ({@code SPO-BG-060}): see {@link WorkersBuilt}. The
     * view projector redacts this to {@code RedactedEvent.ModulePurchased(owner,
     * module)} for every viewer. {@code tokensSpent} ({@code RuleId.RES_BW_105}): see {@link
     * WorkersBuilt}.
     */
    record ModulePurchased(
            OrderId order, ModuleDefId module, Map<ResourceCardId, CardPayment> payments, boolean discountUsed,
            Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * {@code RuleId.RCH_BG_010}/{@code RCH_BG_020}: {@code order}'s owner committed to
     * executing a Research order via {@code Command.ExecuteOrder} — always reachable, unconditionally
     * (unlike a Build order's own reachable-sub-step guard): {@code RCH-BG-010}'s only precondition
     * (a friendly base on the active planet) already gated placement, not execution. {@code
     * Applier} pushes {@code Frame.ResearchFrame(order, planet)} — mirrors
     * {@code Event.MobilizationStarted} exactly, minus a sub-step cursor's starting value (Step 1's
     * mandatory draw is a separate {@link EventCardDrawn}, folded into the same {@code Decided} list
     * by {@code ExecutionDecider.decideExecuteOrder} rather than carried on this event itself, since
     * {@code EventCardDrawn} is already the shared, order-independent shape every other Event-card
     * draw in the engine uses).
     */
    record ResearchStarted(OrderId order, PlanetId planet) implements Event {
    }

    /**
     * {@code RuleId.RCH_BG_020}: the open {@code Frame.ResearchFrame} for {@code order} advances to
     * {@code step} — mirrors {@code Event.BuildStepAdvanced} exactly, fired either by {@code
     * Command.DrawResearchCombatCards} resolving Step 2 or by {@code Command.PassResearchStep}
     * declining it; {@code decide} computes {@code step} (there being only one next step, unlike
     * {@code BuildStep}'s own reachability search), {@code Applier} only ever installs it.
     */
    record ResearchStepAdvanced(OrderId order, ResearchStep step) implements Event {
    }

    /**
     * {@code RuleId.RCH_BG_050}/{@code RCH_BG_060}/{@code RCH_BG_070}: {@code player}
     * purchased every Technology card named {@code techName} ({@code cardsGained}) from his own
     * {@code Player.technologyDeck}, paying {@code payments} once for all of them, while the open
     * {@code Frame.ResearchFrame} for {@code order} sat at {@link ResearchStep#TECHNOLOGY} —
     * {@code decide} already classified {@code destination} from the purchased technology's own
     * {@code engine.catalog.TechnologyOutcome} ({@code RCH-BG-060}: unless the technology instructs
     * otherwise, gained cards join the Combat deck), so {@code Applier} only ever installs it, never
     * re-deriving it. {@code technologyDeck} is the full post-purchase remainder either way.
     * {@code combatCardDrawPile}/{@code discardPile} carry the {@code RCH-BG-070} reshuffle's own
     * result (the whole Combat deck, including prior discards and the newly gained cards, freshly
     * shuffled — {@code rng} the advanced generator that consumed) when {@code destination} is
     * {@link TechnologyDestination#COMBAT_DECK}, or {@code player}'s existing piles/rng unchanged
     * (a harmless pass-through, the same convention {@code Event.CombatCardsDrawn} already follows
     * when no reshuffle was needed) when it is instead {@link TechnologyDestination#PLAY_AREA} —
     * {@code playAreaTechnologies} is the full post-purchase set either way, gaining nothing on the
     * {@code COMBAT_DECK} branch. {@code decide} already classified every card in {@code payment}
     * via {@code engine.query.ResourcePaymentQuery#classify} (mirroring every construction
     * event), so {@code Applier} folds {@code payments} the same mechanical way {@code
     * ResourcePaymentApplier} always does. For an ordinary order, {@code TECHNOLOGY} is its own
     * last sub-step, so this is always immediately followed, in the same {@code Decided} list, by
     * a bare {@link OrderReturned}; a special order ({@code order.special()}) is instead
     * followed by {@link ResearchStepAdvanced} into {@code ResearchStep.SPECIAL_CAPABILITY} —
     * {@code SPO-BG-090}'s own mandatory choice, still ahead of the order's actual close. When that
     * happens and {@code destination} is {@link TechnologyDestination#COMBAT_DECK}, {@code Applier}
     * also stores {@code cardsGained} onto {@code Frame.ResearchFrame.purchasedCombatDeckCards} —
     * derived from fields this event already carries, never a new one of its own. {@code
     * tokensSpent} ({@code RuleId.RES_BW_105}): see {@link WorkersBuilt}.
     */
    record TechnologyPurchased(
            OrderId order,
            PlayerId player,
            String techName,
            PSet<CardId> cardsGained,
            TechnologyDestination destination,
            PSet<CardId> technologyDeck,
            PVector<CardId> combatCardDrawPile,
            PSet<CardId> discardPile,
            PSet<CardId> playAreaTechnologies,
            Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent,
            Rng rng)
            implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * {@code RuleId.SPO_BG_110}: {@code player} — resolving a special order's own {@code
     * ResearchStep.SPECIAL_CAPABILITY} choice via {@code TECH_CARD_TO_HAND} — moves {@code card}
     * (one of this order's own {@code Frame.ResearchFrame.purchasedCombatDeckCards}, {@code
     * decide}'s own deterministic pick) from {@code combatCardDrawPile} directly into {@code hand}
     * — both the full post-move remainder, so {@code Applier} only ever installs them. This is a
     * special order's own last sub-step, so it is always immediately followed, in the same {@code
     * Decided} list, by a bare {@link OrderReturned}.
     */
    record TechnologyCardMovedToHand(
            OrderId order, PlayerId player, CardId card, PVector<CardId> combatCardDrawPile, PSet<CardId> hand)
            implements Event {
    }

    /**
     * {@code unit}, controlled by {@code player}, was destroyed because of {@code cause}
     * ({@link UnitLossCause}). {@code Applier} removes {@code unit} from {@code GameState.units()}
     * and, during a battle, files {@code cause} in {@code Frame.BattleFrame.losses}. Public for every
     * viewer: a physical token leaves the board, and what destroyed it is face-up by then.
     */
    record UnitDestroyed(PlayerId player, UnitId unit, UnitLossCause cause) implements Event {
    }

    /**
     * {@code player} voluntarily destroyed his own {@code base} ({@code RuleId.UNIT_BG_070}) —
     * see {@link UnitDestroyed}. {@code Applier} removes {@code base} from {@code
     * GameState.bases()}.
     */
    record BaseDestroyed(PlayerId player, BaseId base) implements Event {
    }

    /**
     * {@code player}'s {@code installation} was destroyed ({@code RuleId.REGR_BW_025}, an
     * installation's own parallel to {@link BaseDestroyed} — no base-game/voluntary-destruction
     * producer exists for this one, only Regrouping Step 1's automatic cascade). {@code Applier}
     * removes {@code installation} from {@code GameState.installations()}.
     */
    record InstallationDestroyed(PlayerId player, InstallationId installation) implements Event {
    }

    /**
     * {@code player} voluntarily destroyed his own {@code transport} ({@code RuleId.UNIT_BG_070})
     * — see {@link UnitDestroyed}. {@code Applier} removes {@code transport} from {@code
     * GameState.transports()}.
     */
    record TransportDestroyed(PlayerId player, TransportId transport) implements Event {
    }

    /**
     * The Execution Phase's last order has returned and the Regrouping Phase begins ({@code
     * RND-BG-020}) — emitted by {@code decide} alongside whichever event closes out that final
     * order ({@link OrderReturned}, possibly preceded by {@link EventCardDrawn} for the
     * Event-card-option case), mirroring {@link ExecutionPhaseBegan}'s existing precedent exactly:
     * the phase transition is its own self-sufficient domain fact, not something a client should
     * infer from the absence of a following {@link ExecutionTurnAdvanced}. {@code Applier} replaces
     * the top of the flow stack with a fresh {@code Frame.RegroupingFrame} at its first step
     * ({@code RuleId.REGR_BG_010}). Fully visible to every viewer — a phase change is always public.
     *
     * <p>{@code pendingStrategyChoices}: {@code decide} computes, in the same instant, the
     * seating-order roster of players holding an Industrial/Progressive/Specialized Strategy card
     * — installed onto the fresh {@code Frame.RegroupingFrame} directly, so {@code Decider}'s own
     * cascade can tell "nobody to ask" (steps 1–7 run immediately) apart from "still awaiting a
     * response" without a second event. Empty for every game with no such card in play, the
     * overwhelmingly common case.
     *
     * <p>{@code pendingResourceTokenChoices}: the identical shape for Storage Facilities' own
     * recurring per-Regrouping-Phase token grant (BW3.10) — at most one entry ever, since the card
     * is faction-locked to Raynor, and only when {@code Player.workerPool.available} is nonzero
     * (nothing to choose the type of otherwise). Gates the same Steps 1–7 cascade alongside {@code
     * pendingStrategyChoices}, which is also what lets {@code Command
     * .ChooseRegroupingResourceTokens}'s own live worker-count read double as "the count as of the
     * start of the Regrouping Phase" — Step 4's retrieval can't have run yet while this is still open.
     */
    record RegroupingPhaseBegan(
            PVector<PlayerId> pendingStrategyChoices, PVector<PlayerId> pendingResourceTokenChoices)
            implements Event {

        /** {@code pendingStrategyChoices}/{@code pendingResourceTokenChoices} both empty. */
        public RegroupingPhaseBegan() {
            this(TreePVector.empty(), TreePVector.empty());
        }

        /** {@code pendingResourceTokenChoices} empty. */
        public RegroupingPhaseBegan(PVector<PlayerId> pendingStrategyChoices) {
            this(pendingStrategyChoices, TreePVector.empty());
        }
    }

    /**
     * The open {@code Frame.RegroupingFrame} advances to {@code step}, the next of {@code
     * RuleId.REGR_BG_010}'s ten fixed steps ({@code decide} computes which; {@code Applier} only
     * ever installs it) — mirrors {@link BuildStepAdvanced}'s shape, minus an owning order, since no
     * step of the Regrouping Phase belongs to any one order. Emitted between every pair of steps in
     * the automatic Steps 1–7 cascade, and by Step 8's own turn cycle closing into Step 9. The view
     * projector redacts this to {@code RedactedEvent.RegroupingStepAdvanced(step)}
     * for every viewer — always public, the same treatment {@link BuildStepAdvanced} gets.
     */
    record RegroupingStepAdvanced(RegroupingStep step) implements Event {
    }

    /**
     * Step 2 ({@code RuleId.REGR_BG_040}/{@code RuleId.REGR_BG_050}): {@code player} loses {@code
     * card} because he no longer has a base on its planet, or an enemy now shares its area — folded
     * automatically inside {@code RegroupingDecider}'s Steps 1–4 cascade, never by a player command.
     * {@code Applier} sets {@code GameState.resourceCards().get(card).owner()} back to empty (the
     * card stays "on the table", per {@code RuleId.CORE_BG_100}'s one-card-per-area printed fact —
     * only a separate {@code RuleId.CORE_BG_130} full depletion ever removes the entry outright) and
     * discards any workers {@code player} had working it ({@code RuleId.REGR_BG_060}: destroyed, not
     * returned to his pool). The view projector redacts this to {@code
     * RedactedEvent.ResourceCardLost(player, card)} for every viewer — a Resource card changing
     * hands is always public.
     */
    record ResourceCardLost(PlayerId player, ResourceCardId.AreaResourceCardId card) implements Event {
    }

    /**
     * Step 3 ({@code RuleId.REGR_BG_070}/{@code RuleId.REGR_BG_080}): {@code player} gains {@code
     * card} — either a friendly area's own card, or (if {@code player} is the planet's sole base
     * holder) an empty area's card — folded automatically inside the same cascade as {@link
     * ResourceCardLost}. {@code Applier} sets {@code card}'s owner to {@code player}, creating the
     * entry if none existed yet. {@code RuleId.REGR_BG_090}'s partially-depleted-side fact needs no
     * separate field here: it's already carried by {@code Planet.depletion}, read directly wherever
     * a card's yield matters, not duplicated onto the card itself. The view projector redacts this
     * to {@code RedactedEvent.ResourceCardGained(player, card)} for every viewer.
     */
    record ResourceCardGained(PlayerId player, ResourceCardId.AreaResourceCardId card) implements Event {
    }

    /**
     * Step 4 ({@code RuleId.REGR_BG_100}): {@code player}'s unavailable workers and every worker
     * still working a Resource card (including permanent resources) return to his Worker Pool —
     * folded automatically inside the same cascade, only for a player who actually has something to
     * retrieve. {@code Applier} moves {@code WorkerPool.unavailable()} plus every {@code
     * WorkerPool.working()} count into {@code WorkerPool.available()}, clearing both — a purely
     * mechanical, unconditional move, so unlike {@link ResourceCardLost}/{@link ResourceCardGained}
     * this event carries no extra fact for {@code Applier} to install. The view projector redacts
     * this to {@code RedactedEvent.WorkersRetrieved(player)} for every viewer.
     */
    record WorkersRetrieved(PlayerId player) implements Event {
    }

    /**
     * {@code RuleId.REGR_BW_105} (Brood War, Step 4's sibling fold): {@code player}'s Special Order
     * Pool tokens return to his unused supply — folded automatically inside the same cascade, only
     * for a player whose {@code Player.specialOrderPool} is actually non-empty. Carries no
     * magnitude of its own, mirroring {@link WorkersRetrieved}'s own shape; {@code Applier} clears
     * {@code Player.specialOrderPool} to empty. The view projector redacts this to {@code
     * RedactedEvent.SpecialOrdersRetrievedFromPool(player)} for every viewer. Structurally
     * unreachable under the base game, since a base-game player's {@code specialOrderPool} is
     * always empty.
     */
    record SpecialOrdersRetrievedFromPool(PlayerId player) implements Event {
    }

    /**
     * Step 5 ({@code RuleId.REGR_BG_110}): {@code player} gains {@code amount} conquest points —
     * the sum of catalog conquest-point values ({@code PlanetDef.conquestPointValues}) over every
     * area he controls ({@code RuleId.CORE_BG_030}), folded automatically inside the same Steps
     * 1–7 cascade {@code RegroupingDecider} runs. {@code decide} computes {@code amount} (a rule
     * evaluation, never {@code Applier}'s job); {@code Applier} simply adds it onto {@code
     * Player.conquestPoints} — a running total across rounds, not a per-round snapshot, since
     * {@code RuleId.WIN_BG_020}/{@code RuleId.REGR_BG_120} check the accumulated total against a
     * threshold. Never emitted for a player whose contribution this round is zero, the same
     * skip-the-no-op treatment {@link WorkersRetrieved} already gets. The view projector redacts
     * this to {@code RedactedEvent.ConquestPointsGained(player, amount)} for every viewer —
     * conquest points are always public.
     */
    record ConquestPointsGained(PlayerId player, int amount) implements Event {
    }

    /**
     * The game has ended ({@code RuleId.WIN_BG_010}): {@code resolution} names which of the four
     * ways fired <em>and why</em> — one {@link VictoryResolution} variant per way, each carrying
     * the facts its own rule produced (threshold-crossers and their thresholds, Special Victory
     * qualifiers, the "The End Draws Near" count and {@code RuleId.WIN_BG_120}'s Aldaris override,
     * the lone survivor), plus {@code RuleId.WIN_BG_030}'s {@code Tiebreak} wherever a chain
     * actually ran. {@code winners} is the player(s) who won — a {@code PSet}, not a single {@code
     * PlayerId}, since that chain can end in a shared victory.
     *
     * <p>{@code decide} computes all of it ({@code engine.query.WinQuery}, a rule evaluation);
     * {@code Applier} installs {@code Frame.GameOverFrame(resolution, winners)} as the flow
     * stack's sole remaining frame, replacing whatever was open when the game ended — so a client
     * reconnecting after the fact reads the same explanation off {@code engine.view.PlayerView}
     * that a live client read off this event. From that point on, {@code Decider}'s
     * top-of-dispatch guard refuses every further command with {@code Rejection.GameOver}.
     *
     * <p>The view projector redacts this to {@code RedactedEvent.GameEnded(resolution, winners)}
     * for every viewer, unchanged: how, who <em>and why</em> a game ends is always public — every
     * fact the resolution carries (conquest points, Resource-card ownership, area control, bases,
     * workers) is open information already.
     */
    record GameEnded(VictoryResolution resolution, PSet<PlayerId> winners) implements Event {
    }

    /**
     * Regrouping Step 8 opens ({@code RuleId.REGR_BG_140}'s "simultaneously and secretly read"):
     * {@code player} reads {@code cards}, every Event card he currently holds at {@code
     * EventCardLocation.DrawnUnread} — auto-cascaded once per player who holds at least one such
     * card, the instant the Regrouping cascade reaches Step 8 (no command needed, mirroring Steps
     * 1–7's own automatic folds). {@code Applier} moves each of {@code cards} from {@code
     * DrawnUnread(player)} to {@code EventCardLocation.Revealed(player)} — known to {@code player}
     * from this moment on, still secret from every other viewer. Never emitted for a player with
     * nothing drawn this round, the same no-op skip {@link WorkersRetrieved} already established.
     * The view projector redacts {@code cards} to empty for every non-owner viewer, full identities
     * for {@code player} himself — the third structurally distinct kind of hidden information,
     * after the face-down {@link engine.event.Event.OrderPlaced} (hidden from everyone uniformly)
     * and the opaque {@link EventCardDrawn} (hidden from its own owner too): this is the first
     * event whose redaction genuinely depends on who's asking.
     */
    record EventCardsRevealedToOwner(PlayerId player, PSet<EventCardId> cards) implements Event {
    }

    /**
     * Regrouping Step 8 ({@code RuleId.REGR_BG_140}, Accelerated Progress: "draw the top card of
     * the Event deck and immediately execute it"): {@code player} drew {@code card} off {@code
     * GameState.eventDeck}'s top mid-resolution of a recursive effect. Unlike the opaque {@link
     * EventCardDrawn} (hidden even from its own drawer until a later {@link
     * EventCardsRevealedToOwner}), {@code card}'s identity is known to {@code player} the instant
     * this fires — he's the one who drew it — so {@code Applier} files it directly into {@code
     * EventCardLocation.DrawnForImmediateExecution(player)} rather than {@code DrawnUnread}. That
     * location is deliberately distinct from an ordinary held {@code Revealed} card: the printed
     * text is "immediately execute it," not "you may," so {@code card} is never optional and never
     * force-discardable via {@code Command.DeclineEventCards} — the only legal continuation is
     * {@code Command.ResolveDrawnEventCard} naming this exact card, which finishes executing it
     * (possibly recursing further, e.g. if {@code card} is itself another Accelerated Progress or
     * an unresolved The End Draws Near). Splitting the draw from its resolution into two commands
     * — rather than resolving both atomically the way every other recursive design does — is what
     * keeps {@code state.eventDeck()}'s hidden order from ever needing to leak into a
     * {@code LegalCommandGenerator} candidate before {@code player} has actually drawn it: whoever
     * eventually calls {@code legalCommands} only learns {@code card}'s identity from this very
     * event, exactly like any other player-visible fact, never by peeking at not-yet-drawn state.
     * The view projector redacts this to {@code RedactedEvent.EventCardDrawnForImmediateExecution
     * (player, Optional)} — {@code card} present only for {@code player} himself, empty for every
     * other viewer, the same asymmetric shape {@link EventCardsRevealedToOwner} already uses (this
     * private half ends the moment the follow-up {@link EventCardExecuted} publicly reveals it).
     */
    record EventCardDrawnForImmediateExecution(PlayerId player, EventCardId card) implements Event {
    }

    /**
     * Regrouping Step 8 ({@code RuleId.REGR_BG_140}/{@code RuleId.REGR_BG_150}/{@code
     * RuleId.REGR_BG_160}/{@code RuleId.REGR_BG_170}): {@code player} executes {@code card} — one
     * of his own currently-{@code EventCardLocation.Revealed} cards, named by {@code
     * Command.PlayEventCard}. {@code decide} already classifies where {@code card} ends up
     * ({@code resultLocation}: {@code EventCardLocation.InCommonPlayArea} for a resolved "The End
     * Draws Near" card, per {@code RuleId.REGR_BG_170}; otherwise {@code InPlayArea(player)} or
     * {@code Discarded}, per whether {@code engine.catalog.EventCardDef.keepInPlayArea} — {@code
     * RuleId.REGR_BG_150}) — the same "decide computes, apply only installs" split {@code
     * BuildingPurchased} already established for a catalog-derived fact, so {@code Applier} never
     * needs a {@code Catalog} of its own to fold this event. Executing a card is itself the
     * physical act of revealing and playing it, so this is fully public — unlike the private
     * {@link EventCardsRevealedToOwner} that precedes it.
     */
    record EventCardExecuted(PlayerId player, EventCardId card, EventCardLocation resultLocation) implements Event {
    }

    /**
     * (Scouting Party/Air Support/Reinforcements/Flagship, Invasion Preparation's own unit branch)
     * {@code player} — executing {@code card} — gains {@code units} (already-minted, the next
     * unused index per type, docs/architecture.md §4 principle 2, since {@code Applier} has no
     * {@code Catalog} of its own to look their cost/type up) in {@code areaIndex} of {@code planet}.
     * Always immediately follows the {@link EventCardExecuted} that triggered it. Fully public — a
     * unit taking the field is always an open, physical act, the same treatment {@link UnitBuilt}
     * already gives an ordinary construction.
     */
    record UnitsGrantedByEventCard(PlayerId player, EventCardId card, PSet<UnitId> units, PlanetId planet, int areaIndex)
            implements Event {
    }

    /**
     * (Invasion Preparation's own transport branch) {@code player} — executing {@code card} —
     * gains one free transport on each route in {@code transportRoutes} (each freshly-minted {@code
     * TransportId} paired with the route it lands on, mirroring {@link StartingForcesPlaced
     * #unitAreas}'s own "decide mints, apply installs" pairing). Always
     * immediately follows the {@link EventCardExecuted} that triggered it. Fully public — a
     * transport taking the field is always an open, physical act.
     */
    record TransportsGrantedByEventCard(PlayerId player, EventCardId card, Map<TransportId, RouteId> transportRoutes)
            implements Event {
    }

    /**
     * {@code RuleId.REGR_BG_145}: {@code superseded} — a Strategy card already sitting in
     * {@code player}'s play area — is discarded the instant {@link EventCardExecuted} (in the same
     * command) places a <em>different</em> Strategy card there. Always immediately follows the
     * {@link EventCardExecuted} that triggered it. Fully public — a play-area card's own contents
     * and a discard are both open, physical facts, same treatment {@link EventCardsDiscardedUnexecuted}
     * already gets.
     */
    record StrategyCardSuperseded(PlayerId player, EventCardId superseded) implements Event {
    }

    /**
     * {@code RuleId.REGR_BG_140}: {@code player} stole a Versatile Strategy with Informant and may
     * execute one more Event card this Step 8 before his others are discarded ({@code available}
     * true), or that chance has just been used or passed up (false). Fully public.
     */
    record ExtraEventCardExecutionChanged(PlayerId player, boolean available) implements Event {
    }

    /**
     * (Refinery Bombardement/Sabotage/Materials Shortage) {@code player} — executing {@code
     * card} — steps up {@code depletions}' own already-decided per-area {@link Depletion}
     * ({@code RuleId.CORE_BG_120}/{@code 140}: {@code NONE -> PARTIALLY_DEPLETED}, {@code
     * PARTIALLY_DEPLETED -> FULLY_DEPLETED}). {@code Applier} installs each area's new depletion
     * level onto {@code Planet.depletion} and, for a {@code FULLY_DEPLETED} entry, also removes any
     * live {@code GameState.resourceCards} entry ({@code RuleId.CORE_BG_130}) — {@code decide}
     * already computed which of the two transitions applies per area, so this is a mechanical
     * install, never a re-derivation. Always immediately follows the {@link EventCardExecuted} that
     * triggered it. Fully public — a depletion token flipping is an open, physical act.
     */
    record AreasDepletedByEventCard(
            PlayerId player, EventCardId card, Map<ResourceCardId.AreaResourceCardId, Depletion> depletions)
            implements Event {
    }

    /**
     * (Rich Vein) {@code player} — executing {@code card} — gains {@code workers} free
     * workers directly into {@code WorkerPool#available} ({@code EventCardEffect
     * .GrantsWorkersAndOptionallyUndepletesArea}'s own javadoc: unlike an ordinary Build order's
     * {@code BLD_BG_080}, this card's printed text lands them ready to assign immediately). {@code
     * workers} is capped at the worker tokens the player has left ({@code RuleId.UNIT_BG_050});
     * not emitted at all when there are none. Otherwise
     * immediately follows the {@link EventCardExecuted} that triggered it. Fully public — workers
     * entering the pool are always an open, physical act, the same treatment {@link
     * UnitsGrantedByEventCard} already gives a unit gift.
     */
    record WorkersGrantedByEventCard(PlayerId player, EventCardId card, int workers) implements Event {
    }

    /**
     * (Rich Vein's own optional half) {@code player} — executing {@code card} — steps {@code
     * area} back down from {@code PARTIALLY_DEPLETED} to {@code NONE} ({@code RuleId.CORE_BG_120}).
     * Follows the {@link WorkersGrantedByEventCard} from the same command, or stands alone when the
     * player had no worker tokens left. Fully public.
     */
    record AreaUndepletedByEventCard(PlayerId player, EventCardId card, ResourceCardId.AreaResourceCardId area)
            implements Event {
    }

    /**
     * (Emergency Rerouting's own relocate branch) {@code player} — executing {@code card} —
     * reassigns each of his own transports named in {@code newRoutes} to the paired {@code RouteId}
     * ({@code decide} already validated every one against {@code RuleId.BLD_BG_100}'s "at most one
     * transport per route," including conflicts between two transports moved in the very same
     * command). Always immediately follows the {@link EventCardExecuted} that triggered it. Fully
     * public — a transport relocating is always an open, physical act.
     */
    record TransportsRelocatedByEventCard(PlayerId player, EventCardId card, Map<TransportId, RouteId> newRoutes)
            implements Event {
    }

    /**
     * (Navigation Error) {@code player} — executing {@code card} — swaps {@code routeA}'s
     * {@code routeAMajorEnd ? majorEnd : minorEnd} for {@code newRouteAEndpoint} and {@code
     * routeB}'s own corresponding end for {@code newRouteBEndpoint} — {@code decide} already
     * verified both {@code NavigationRoute.ZAxisRoute}s exist, are distinct, and that neither
     * route's two ends would connect the same planet post-swap ({@code RuleId.GAL_BG_110}).
     * {@code engine.query.GalaxyPlacementQuery} derives 2D placement from {@code NormalRoute} edges
     * only, so this mutation needs no cache invalidation elsewhere (Finding 5). Any transports on
     * either route are unaffected by this event — a {@code Transport} names only its {@code
     * RouteId}, so it "moves" for free the instant the route's own endpoints change. Fully public —
     * a navigation route's layout is shared, physical galaxy state.
     */
    record NavigationRouteEndpointsSwapped(
            PlayerId player, EventCardId card,
            RouteId routeA, boolean routeAMajorEnd, RouteEndpoint newRouteAEndpoint,
            RouteId routeB, boolean routeBMajorEnd, RouteEndpoint newRouteBEndpoint)
            implements Event {
    }

    /**
     * (Base Construction/Brilliant Engineering) {@code player} — executing {@code card} —
     * receives {@code building} ({@code RuleId.BLG_BG_010}/{@code BLG_BG_040} already checked by
     * {@code decide}), funded by {@code card}'s own printed discount/free-of-charge text rather
     * than an open {@code Frame.BuildFrame}'s ordinary purchase — unlike {@link BuildingPurchased}
     * this carries no {@code OrderId} and {@code Applier} never touches {@code
     * Frame.BuildFrame.buildingPurchased}. Folds identically otherwise: {@code payments} through
     * {@code ResourcePaymentApplier}, {@code level} onto {@code Player.buildingLevels.get(track)}
     * for every one of {@code player}'s bases, present and future ({@code RuleId.BLD_BG_160}).
     * Always immediately follows the {@link EventCardExecuted} that triggered it. Fully public,
     * the same treatment {@link BuildingPurchased} already gets.
     */
    record BuildingGrantedByEventCard(
            PlayerId player, EventCardId card, BuildingDefId building, BuildingType track, int level,
            Map<ResourceCardId, CardPayment> payments, Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * (Base Construction/Brilliant Engineering) {@code player} — executing {@code card} —
     * receives {@code module} ({@code RuleId.MOD_BG_010} already checked by {@code decide}), funded
     * the same card-text way {@link BuildingGrantedByEventCard} is — unlike {@link ModulePurchased}
     * this carries no {@code OrderId} and {@code Applier} never touches {@code
     * Frame.BuildFrame.modulePurchased}. Always immediately follows the {@link EventCardExecuted}
     * that triggered it. Fully public, the same treatment {@link ModulePurchased} already gets.
     */
    record ModuleGrantedByEventCard(
            PlayerId player, EventCardId card, ModuleDefId module, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * (Technological Advance/Technological Breakthrough) {@code player} — executing {@code
     * card} — receives every card in {@code cardsGained} ({@code RuleId.RCH_BG_050} already checked
     * by {@code decide}), funded by {@code card}'s own printed discount/free-of-charge text rather
     * than an open {@code Frame.ResearchFrame}'s ordinary purchase — unlike {@link
     * TechnologyPurchased} this carries no {@code OrderId} and {@code Applier} never touches any
     * {@code Frame.ResearchFrame} field. Routes {@code destination}/{@code technologyDeck}/{@code
     * combatCardDrawPile}/{@code discardPile}/{@code playAreaTechnologies}/{@code payments}/{@code
     * rng} exactly {@link TechnologyPurchased}'s own {@code RuleId.RCH_BG_060}/{@code 070} shape —
     * {@code decide} already classified/reshuffled everything, so {@code Applier} only ever
     * installs it. "You may add one purchased card directly to your hand" is a separate, optional
     * {@link TechnologyCardMovedToHandByEventCard} trailing this event in the same command, never
     * folded into this one. Always immediately follows the {@link EventCardExecuted} that triggered
     * it. Fully public, the same treatment {@link TechnologyPurchased} already gets.
     */
    record TechnologyGrantedByEventCard(
            PlayerId player,
            EventCardId card,
            String techName,
            PSet<CardId> cardsGained,
            TechnologyDestination destination,
            PSet<CardId> technologyDeck,
            PVector<CardId> combatCardDrawPile,
            PSet<CardId> discardPile,
            PSet<CardId> playAreaTechnologies,
            Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent,
            Rng rng)
            implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * (Technological Advance/Technological Breakthrough) {@code player} — executing {@code
     * card} — exercises the printed "add one purchased card directly to hand" option, moving {@code
     * movedCard} (one of the immediately-preceding {@link TechnologyGrantedByEventCard}'s own
     * {@code cardsGained}, {@code decide}'s own deterministic lowest-index pick — {@code
     * RuleId.SPO_BG_110}'s "no player choice among fungible copies" precedent, Decision 9) from
     * {@code combatCardDrawPile} directly into {@code hand} — both the full post-move remainder,
     * mirroring {@link TechnologyCardMovedToHand} exactly, minus its {@code OrderId}. Only ever
     * emitted immediately after a {@link TechnologyGrantedByEventCard} whose own {@code
     * destination} was {@link TechnologyDestination#COMBAT_DECK}, from the very same command.
     */
    record TechnologyCardMovedToHandByEventCard(
            PlayerId player, EventCardId card, CardId movedCard, PVector<CardId> combatCardDrawPile, PSet<CardId> hand)
            implements Event {
    }

    /**
     * Regrouping Step 8 ({@code RuleId.REGR_BG_140}'s second half): {@code player}'s Step 8 turn
     * concludes with {@code cards} — every {@code EventCardLocation.Revealed} card he still held
     * beyond whichever one(s) {@link EventCardExecuted} just resolved — revealed to everyone and
     * discarded without effect. Emitted by both {@code Command.PlayEventCard} (when {@code player}
     * has leftover cards after his execution(s)) and {@code Command.DeclineEventCards} (naming
     * every card he holds, since none were executed) — never emitted for a player with nothing left
     * over, the same no-op skip {@link WorkersRetrieved}/{@link EventCardsRevealedToOwner} already
     * establish. {@code Applier} moves each of {@code cards} to {@code EventCardLocation.Discarded}.
     * Fully public — revealing these cards is the whole point of this rule.
     */
    record EventCardsDiscardedUnexecuted(PlayerId player, PSet<EventCardId> cards) implements Event {
    }

    /**
     * Regrouping Step 9 opens ({@code RuleId.REGR_BG_180}): {@code player}'s Combat-card hand
     * exceeds his faction's hand limit ({@code Catalog.combatCardHandLimit}, keyed by {@code
     * Faction.race()}) — folded automatically, once per over-limit player (seating order), the
     * instant the cascade reaches {@code RegroupingStep.DISCARD_COMBAT_CARDS}, mirroring Steps
     * 1–8's own no-op-skip precedent ({@link WorkersRetrieved} et al.): never emitted for a player
     * already at or under his limit. {@code Applier} adds {@code player} to the open {@code
     * Frame.RegroupingFrame.owesDiscard} roster — {@code decide} already classified who belongs on
     * it, so this is a mechanical add, never a re-derivation.
     */
    record HandLimitExceeded(PlayerId player) implements Event {
    }

    /**
     * {@code RuleId.REGR_BG_180}: {@code player} discards {@code cards} from his Combat-card hand
     * to his discard pile, via {@code Command.DiscardCombatCards} — legal only while {@code player}
     * is still on the open {@code Frame.RegroupingFrame.owesDiscard} roster. Never emitted for an
     * empty {@code cards} (a player may submit a no-op command, but {@code decide} skips this event
     * when there is nothing to move, the same no-op-skip precedent every other Regrouping step
     * event follows). Fully public — a physical card moving to a discard pile is always visible,
     * the same treatment {@code UnitDestroyed}/{@code BaseDestroyed} already get.
     */
    record CombatCardsDiscarded(PlayerId player, PSet<CardId> cards) implements Event {
    }

    /**
     * {@code RuleId.REGR_BG_180}: {@code player}'s hand is now at or under his limit — {@code
     * decide} computes this fact immediately after folding {@link CombatCardsDiscarded} locally
     * (docs/architecture.md §3.1: whether a threshold was crossed is a rule evaluation, never
     * {@code Applier}'s job), so {@code Applier} only ever removes {@code player} from {@code
     * Frame.RegroupingFrame.owesDiscard} here, never re-checking his hand size itself. Not emitted
     * if {@code player} still exceeds his limit after this command (he remains on the roster,
     * owing a further {@code Command.DiscardCombatCards}).
     */
    record HandLimitSatisfied(PlayerId player) implements Event {
    }

    /**
     * (Industrial Strategy) {@code player} — still on the open {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} roster — pays {@code payment} via {@code
     * Command.UseIndustrialStrategy}, folded through {@code
     * engine.reduce.applier.ResourcePaymentApplier#applyResourcePayment} verbatim, the same shared
     * primitive every other worker-to-Resource-card payment already uses. Always immediately
     * followed by {@link ConquestPointsGained} for the printed conquest point. Fully public — a
     * resource payment is an open, physical act at the table. {@code tokensSpent} ({@code
     * RuleId.RES_BW_105}): see {@link WorkersBuilt}.
     */
    record IndustrialStrategyUsed(
            PlayerId player, EventCardId card, Map<ResourceCardId, CardPayment> payment,
            Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * (Specialized Strategy) {@code player} — still on the open {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} roster — recovers {@code cards} from his
     * discard pile and/or draw pile into his hand via {@code Command.UseSpecializedStrategy}. Fully
     * public which cards moved (a discard pile is face-up, {@code BTL-BG-230}), even though the
     * resulting hand membership itself stays private the same way any other hand-gaining event
     * does — mirrors {@code CombatCardsDiscarded}'s own "moving a known card" treatment, just in
     * the opposite direction.
     */
    record CombatCardsRecoveredByStrategy(PlayerId player, EventCardId card, PSet<CardId> cards) implements Event {
    }

    /**
     * {@code player} is removed from the open {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} roster — his own start-of-Regrouping-Phase
     * Strategy choice is resolved for this Regrouping Phase. Emitted alone by {@code
     * Command.DeclineStrategyChoice} (nothing else changes), or trailing whichever specific event
     * {@code Command.UseIndustrialStrategy}/{@code UseProgressiveStrategy}/{@code
     * UseSpecializedStrategy} already emitted — the same "one generic roster-closing fact, several
     * specific producers" shape {@link HandLimitSatisfied} gives Step 9's own roster.
     */
    record StrategyChoiceResolved(PlayerId player) implements Event {
    }

    /**
     * Step 10 ({@code RuleId.REGR_BG_190}): the first player token passes to {@code next} — whoever
     * follows the current {@code Flow.firstPlayer} in {@code Flow.turnOrder} — folded automatically
     * the instant Step 9's {@code owesDiscard} roster empties out (every player already at or under
     * his limit, or the last {@link HandLimitSatisfied} just cleared it). {@code Applier} installs
     * {@code next} onto {@code Flow.firstPlayer} directly. Always emitted alongside {@link
     * PlanningPhaseBegan} in the same batch — {@code RuleId.RND_BG_020}'s next round begins the
     * instant this round's last Regrouping step concludes. Fully public — passing the first player
     * token is always visible.
     */
    record FirstPlayerPassed(PlayerId next) implements Event {
    }

    /**
     * A fresh round's Planning Phase begins ({@code RuleId.PLAN_BG_010}/{@code RuleId.RND_BG_020}):
     * {@code firstPlayer} (usually {@link FirstPlayerPassed}'s own {@code next}, restated here so a
     * client can update its UI from this event alone, mirroring {@link ExecutionPhaseBegan}'s own
     * self-sufficient shape) starts the new round's clockwise placement cycle, and {@code pending}
     * is {@code decide}'s already-computed full schedule ({@code RoundQuery.seatingOrder} rotated to
     * {@code firstPlayer}, cycled {@code Catalog.ordersPerRound} times) — {@code Applier} installs
     * {@code Frame.PlanningFrame(pending)} verbatim, replacing whichever frame currently sits at the
     * bottom of the stack, with no {@code Catalog} dependency of its own. The next round's {@code
     * Frame.PlanningFrame} is always pushed by this explicit event, never inferred by {@code
     * Applier} from an empty flow stack. Reused verbatim for the game's first-ever {@code
     * Frame.PlanningFrame}, closing {@code SetupStep.DRAW_STARTING_HANDS}/{@code SET-BG-100} and
     * replacing the closing {@code Frame.SetupFrame} instead of a {@code Frame.RegroupingFrame} —
     * the same fact ("a fresh Planning Phase begins with this first player and this schedule")
     * regardless of which phase precedes it, so {@code firstPlayer} there is simply {@code
     * Flow.firstPlayer} unchanged (no {@link FirstPlayerPassed} precedes Setup's own use — {@code
     * SET-BG-010} already determined it once, for the whole game's first round). Fully public — a
     * phase transition is always public, the same treatment {@link ExecutionPhaseBegan}/
     * {@link RegroupingPhaseBegan} already get.
     *
     * <p>{@code round} is the number of the game round that begins ({@code RuleId.SCEN_BW_050}),
     * 1 for Setup's own use.
     *
     * <p>{@code pendingPreemptiveActionChoices}: {@code decide} computes, in the same
     * instant, the seating-order roster of players holding a Preemptive Action card — installed
     * onto the fresh {@code Frame.PlanningFrame} directly, mirroring {@link RegroupingPhaseBegan
     * #pendingStrategyChoices}'s own reasoning exactly. Empty for every game with no such card in
     * play, the overwhelmingly common case.
     */
    record PlanningPhaseBegan(
            int round, PlayerId firstPlayer, PVector<PlayerId> pending,
            PVector<PlayerId> pendingPreemptiveActionChoices) implements Event {

        /** {@code pendingPreemptiveActionChoices} empty. */
        public PlanningPhaseBegan(int round, PlayerId firstPlayer, PVector<PlayerId> pending) {
            this(round, firstPlayer, pending, TreePVector.empty());
        }
    }

    /**
     * (Unexpected Action) {@code Frame.PlanningFrame#pending} has just emptied (the round's
     * last ordinary placement) and at least one player holds an active Unexpected Action card:
     * {@code decide} pauses the Planning Phase on {@code pendingUnexpectedActionChoices} — the
     * seating-order roster of those holders — rather than opening {@link ExecutionPhaseBegan}
     * immediately. {@code Applier} installs the roster onto the still-open {@code
     * Frame.PlanningFrame}, changing no other field. Never emitted when the freshly-computed roster
     * is empty — {@code PlanningDecider.decidePlaceOrder} emits {@link ExecutionPhaseBegan} directly
     * in that (overwhelmingly common) case instead, the same no-op-skip precedent {@code
     * Event.RegroupingPhaseBegan#pendingStrategyChoices} already established. Fully public — whose
     * choice the phase is waiting on is always visible, the same treatment {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} gets.
     */
    record PlanningPhaseCloseChoicesOpened(PSet<PlayerId> pendingUnexpectedActionChoices) implements Event {
    }

    /**
     * (Preemptive Action) {@code player} — still on the open {@code
     * Frame.PlanningFrame.pendingPreemptiveActionChoices} roster, holding {@code card} as his active
     * Preemptive Action card — discards it to place a bonus {@code order} on {@code planet}, outside
     * {@code Frame.PlanningFrame#pending}'s own four-order schedule entirely. {@code Applier}
     * installs {@code order} into {@code GameState.orders}/{@code orderStacks} exactly like an
     * ordinary {@link OrderPlaced} (without touching {@code pending}), moves {@code card} to {@code
     * EventCardLocation.Discarded}, and removes {@code player} from the roster — three facts always
     * co-produced by this one printed effect, with no other producer (CLAUDE.md's event-granularity
     * convention), so bundled into one event rather than split. Fully public — a placed order is
     * always redacted to {@code RedactedOrder(owner)} for every viewer, the same treatment {@link
     * OrderPlaced} gets, and a discarded play-area card is always visible too.
     */
    record PreemptiveActionUsed(PlayerId player, EventCardId card, OrderId order, PlanetId planet) implements Event {
    }

    /**
     * {@code player} — still on the open {@code
     * Frame.PlanningFrame.pendingPreemptiveActionChoices} roster — declines his own active
     * Preemptive Action card's choice; {@code Applier} only ever removes him from the roster — the
     * card itself is untouched, remaining available for a later Planning Phase.
     */
    record PreemptiveActionDeclined(PlayerId player) implements Event {
    }

    /**
     * (Unexpected Action) Mirrors {@link PreemptiveActionUsed} exactly, for the
     * Planning-phase-<em>close</em> grant: {@code player} — still on the open {@code
     * Frame.PlanningFrame.pendingUnexpectedActionChoices} roster — discards {@code card} to place a
     * bonus {@code order} on {@code planet}. Whenever this empties the roster, {@code
     * Command.UseUnexpectedAction}'s own {@code decide} call also emits {@link ExecutionPhaseBegan}
     * in the same command.
     */
    record UnexpectedActionUsed(PlayerId player, EventCardId card, OrderId order, PlanetId planet) implements Event {
    }

    /**
     * Mirrors {@link PreemptiveActionDeclined} for the Planning-phase-close roster; may
     * likewise be followed by {@link ExecutionPhaseBegan} in the same command if this was the
     * roster's last entry.
     */
    record UnexpectedActionDeclined(PlayerId player) implements Event {
    }

    /**
     * (Khala Devotee, BW10.13) The Planning Phase's ordinary placements and any Unexpected Action
     * choices are all done, and at least one player keeps Khala Devotee in his play area: {@code
     * decide} pauses the Planning Phase on {@code pendingOrderStackRotationChoices} — the
     * seating-order roster of those holders — instead of opening {@link ExecutionPhaseBegan}.
     * {@code Applier} installs the roster onto the still-open {@code Frame.PlanningFrame}, changing
     * no other field. Never emitted with an empty roster. Fully public.
     */
    record OrderStackRotationChoicesOpened(PSet<PlayerId> pendingOrderStackRotationChoices) implements Event {
    }

    /**
     * (Khala Devotee, BW10.13, {@code PLAN-BG-080}) {@code player} moved the bottom order token of
     * {@code planet}'s order stack to its top. {@code Applier} removes {@code planet}'s first
     * {@code GameState.orderStacks} entry and appends it, then removes {@code player} from the
     * roster. Fully public — the backs of a stack's tokens, and so their order, are visible to
     * everyone ({@code PLAN-BG-060}); no token's face is revealed.
     */
    record OrderStackRotated(PlayerId player, PlanetId planet) implements Event {
    }

    /** {@code player} declined Khala Devotee's rotation this round; {@code Applier} only removes him from the roster. */
    record OrderStackRotationDeclined(PlayerId player) implements Event {
    }

    /**
     * (Double Time) {@code player} — {@code Frame.ExecutionFrame.current}, with {@code
     * order} currently revealed for him — discards {@code card} immediately before resolving {@code
     * order}: every worker on one of his Resource cards ({@code WorkerPool.working}) returns to his
     * pool's available count, and {@code card} moves to {@code EventCardLocation.Discarded}. {@code
     * Applier} recomputes the worker total mechanically from the current {@code WorkerPool}, the
     * same "no extra fact to carry" shape {@link WorkersRetrieved} already uses. Fully public — a
     * worker leaving a Resource card and a play-area card discarding are both open, physical acts.
     */
    record DoubleTimeUsed(PlayerId player, EventCardId card, OrderId order) implements Event {
    }

    /**
     * (Desperate Measures, BW11) {@code player} discards {@code card} to execute {@code order}, his
     * revealed gold order token, outside his Special Order Pool ({@code RuleId.SPO_BW_035}):
     * {@code card} moves to {@code EventCardLocation.Discarded} and {@code Applier} sets {@code
     * Frame.ExecutionFrame.starTreatedAsSpecial}, the same flag {@link
     * OrderExecutedAsSpecialByLeadershipCard} sets, so {@code SpecialOrderQuery
     * #returnsToSpecialOrderPool} sends the token back to unused however deep a frame the order's
     * execution opens. Always followed by the events {@code Command.ExecuteOrder} would have
     * emitted for {@code order}. Fully public — a play-area card discarding and a revealed order
     * executing are both open, physical acts.
     */
    record DesperateMeasuresUsed(PlayerId player, EventCardId card, OrderId order) implements Event {
    }

    /**
     * (Saboteur) {@code actor} — executing {@code card} — discards {@code target}, an Event
     * card currently sitting in {@code targetOwner}'s own {@code EventCardLocation.InPlayArea}.
     * Always immediately follows the {@link EventCardExecuted} that triggered it. Fully public — a
     * play-area card's own contents and its discard are both open, physical facts, the same
     * treatment {@link StrategyCardSuperseded} already gets.
     */
    record EventCardDiscardedBySaboteur(PlayerId actor, PlayerId targetOwner, EventCardId target) implements Event {
    }

    /**
     * (Stalling Tactic, Decision 7) {@code player} — executing {@code card} — shuffles it
     * back into {@code GameState.eventDeck} at a freshly {@code Rng}-drawn position: {@code
     * Applier} removes {@code card}'s own {@code GameState.eventCards} entry entirely (a card back
     * in the deck carries no such entry, docs/architecture.md §4 "Event Card") and installs {@code
     * eventDeck} verbatim — {@code decide} already computed the shuffled order the same way {@code
     * engine.reduce.decider.BattleDecider#shuffle} reshuffles a Combat deck. Always immediately
     * follows the {@link EventCardExecuted} that triggered it, alongside a {@link
     * ConquestPointsGained} for the printed conquest point. Fully public — a card physically
     * returning to the deck is an open act, even though its post-shuffle position is secret like
     * any other deck order.
     */
    record EventCardShuffledBackIntoDeck(PlayerId player, EventCardId card, PVector<EventCardId> eventDeck, Rng rng)
            implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * {@code player} has no bases and no units left anywhere on the board ({@code
     * RuleId.WIN_BG_090}) — folded by {@code Decider.resolveElimination}, the seam checked after
     * every command's own events fold, across every phase, not just Regrouping Step 1 (the
     * voluntary {@code UnitDestroyed}/{@code BaseDestroyed}/{@code TransportDestroyed} can already
     * zero a player out mid-Execution-Phase, and Regrouping's own Step 1 destruction can too).
     * {@code Applier} sets {@code Player.eliminated} true — {@code decide} already judged the fact
     * ({@code engine.query.WinQuery#isEliminated}), so this is a mechanical install, never a
     * re-check of {@code GameState.bases()}/{@code units()}. Never emitted a second time for a
     * player already eliminated ({@code eliminated} only ever moves false→true). {@code
     * RuleId.WIN_BG_100}'s consequences — no orders, no Event cards, no victory eligibility — all
     * follow from this one flag: every derived turn cursor ({@code
     * engine.query.ExecutionTurnQuery}, the Regrouping Step 8/9/10 cascades,
     * {@code engine.query.WinQuery}'s victory-candidate filtering) reads it directly rather than
     * re-deriving "is this player still alive" itself. The view projector redacts this to {@code
     * RedactedEvent.PlayerEliminated(player)} for every viewer — a player having no bases or units
     * left is always publicly observable.
     */
    record PlayerEliminated(PlayerId player) implements Event {
    }

    /**
     * The open {@code Frame.SetupFrame} advances to {@code step}, the next of {@code SET-BG-*}/
     * {@code GAL-BG-*}'s ten fixed Setup steps ({@code decide} computes which; {@code Applier}
     * only ever installs it) — mirrors {@link RegroupingStepAdvanced}'s shape exactly, minus an
     * owning player, for the same reason: no step of Setup belongs to any one player's cursor.
     * Emitted between every pair of steps in Setup's own auto-cascade. The view projector redacts this to {@code
     * RedactedEvent.SetupStepAdvanced(step)} for every viewer — always public, the same treatment
     * {@link RegroupingStepAdvanced} gets.
     */
    record SetupStepAdvanced(SetupStep step) implements Event {
    }

    /**
     * {@code RuleId.SET_BG_010}: {@code player} is randomly determined as the game's first player —
     * folded automatically the instant {@code Frame.SetupFrame} opens at {@code
     * SetupStep.DETERMINE_FIRST_PLAYER} (Setup's very first step, unconditionally on every fresh
     * {@code GameState.newGame} bootstrap), the same "no command needed" auto-cascade shape
     * Regrouping Steps 1–4 establish. {@code rng} is the advanced generator after this draw
     * ({@code Event#rngAfter}); the component is named {@code rng}, not {@code rngAfter}, since a
     * record component can't share a name with — and a different return type from — the interface
     * method it overrides. {@code Applier} installs {@code player} onto {@code Flow.firstPlayer}
     * directly. Always followed, in the same decide() call, by {@link SetupStepAdvanced} advancing
     * to {@code SetupStep.CHOOSE_FACTIONS} — a separate event, mirroring {@code
     * Event.RegroupingStepAdvanced}'s own "step cursor is its own event" precedent, not a field
     * bundled onto this one. The view projector redacts this to {@code
     * RedactedEvent.FirstPlayerDetermined(player)} for every viewer — who goes first is always
     * public, only the draw that produced it (i.e. {@code rng}) is not.
     */
    record FirstPlayerDetermined(PlayerId player, Rng rng) implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * (Emperor Arcturus I, F15) retroactively overwrites {@code Flow.firstPlayer} — already
     * determined once, for the whole game, by {@link FirstPlayerDetermined} — with {@code player},
     * some seated player Mengsk's own card holder chose. Emitted (at most once per game, and only
     * when the printed power was actually exercised) as part of resolving the Stage I "Choose
     * Leadership Cards" step's reveal, ahead of {@code GAL-BG-010}'s own planet draw and every
     * later "starting with the first player, clockwise" derivation downstream of it — including
     * {@code LEAD-BW-040}'s own resolution order for any later ("Choose Leadership Cards" at
     * Regrouping, {@code REGR-BW-107}) roster, but not the resolution order already snapshotted for
     * <em>this</em> roster before this event fires (docs/brood-war-plan.md §3 Decision F15). Fully
     * public — the first player token changing hands is always visible.
     */
    record FirstPlayerReassigned(PlayerId player) implements Event {
    }

    /**
     * {@code RuleId.SET_BG_020}/{@code RuleId.BLG_BG_060}: {@code player} claims {@code faction} —
     * the first act of {@code SetupStep.CHOOSE_FACTIONS}'s turn cycle (clockwise from {@code
     * Flow.firstPlayer}, {@code engine.query.SetupQuery#currentFactionChooser}), via {@code
     * Command.ChooseFaction}. {@code Applier} creates {@code player}'s {@code Player} entity for the
     * first time (every seat is absent from {@code GameState.players()} until this fires) with
     * {@code faction}, an otherwise-empty
     * everything else, and {@code RuleId.BLG_BG_060}'s starting building already installed
     * ({@code Player.buildingLevels.put(BuildingType.FIRST, 1)}) — a Faction Sheet fact bundled onto
     * this same event rather than a separate one, since it is produced by exactly this one rule with
     * no other producer. When {@code player} is the last of {@code Flow.turnOrder} to choose,
     * {@code decide} also emits {@link SetupStepAdvanced} to {@code SetupStep.ASSEMBLE_EVENT_DECK}
     * alongside this event in the same command — the phase-step transition is a genuine,
     * self-sufficient fact in its own right, the same reasoning {@code Event.ExecutionPhaseBegan}
     * riding alongside the round's last {@code Event.OrderPlaced} already established. Fully public
     * — choosing a faction and taking its components at the table is an open act.
     */
    record FactionChosen(PlayerId player, Faction faction) implements Event {
    }

    /**
     * {@code SET-BW-075}/{@code REGR-BW-107}: opens a fresh {@code PendingLeadershipChoice} for
     * {@code stage} on the current stack frame — {@code awaiting} is every seat eligible to choose
     * (derived by {@code decide}, since "who's still in the game" is a rule-evaluating read {@code
     * Applier} may not make). Fired alongside {@code Event.SetupStepAdvanced}/{@code
     * RegroupingStepAdvanced} into the relevant Choose-Leadership-Cards step, the same
     * "content event leads, the generic step-advance trails" convention {@code
     * Event.ZAxisRoutePlacementBegan} already established.
     */
    record LeadershipChoiceOpened(Stage stage, PSet<PlayerId> awaiting) implements Event {
    }

    /**
     * {@code LEAD-BW-020} (BW3, Decision D3): {@code player} commits {@code card} to the open
     * {@code PendingLeadershipChoice}, removing him from {@code awaiting}. {@code resolution}
     * carries the extra choice a card whose effect needs one requires (currently only Emperor
     * Arcturus I) — {@code engine.state.LeadershipCardResolution}'s own Javadoc explains why it's
     * carried here rather than resolved immediately. Hidden from every other player until {@link
     * LeadershipCardsRevealed} fires — {@code engine.view.EventRedactor}/{@code
     * engine.view.PlayerView} blank both {@code card} and {@code resolution} for a non-owner
     * viewer.
     */
    record LeadershipCardCommitted(
            PlayerId player, LeadershipCardId card, Optional<LeadershipCardResolution> resolution)
            implements Event {
    }

    /**
     * {@code LEAD-BW-020}/{@code LEAD-BW-040}: the whole roster has committed — every entry of
     * {@code chosen} is now public, and {@code keptInPlayArea} names the subset whose card stays
     * in play for the rest of the game ({@code LEAD-BW-050}, {@code
     * engine.catalog.LeadershipCardDef#keepInPlayArea} — a catalog fact {@code decide} resolves,
     * since {@code Applier} has no {@code Catalog} of its own). {@code Applier} folds {@code
     * chosenLeadershipCards}/{@code leadershipCardsInPlayArea} for every named player and clears
     * the pending choice off the current frame; resolving each card's own {@code
     * LeadershipCardEffect} (clockwise from {@code Flow.firstPlayer}, {@code LEAD-BW-040}) is
     * further trailing events in the same command.
     */
    record LeadershipCardsRevealed(
            Stage stage, PMap<PlayerId, LeadershipCardId> chosen, PSet<PlayerId> keptInPlayArea)
            implements Event {
    }

    /**
     * (Subtle Planning, BW11, {@code LEAD-BW-020}) {@code player} discards {@code card} from his
     * play area ({@code EventCardLocation.Discarded}) and moves from the open {@code
     * PendingLeadershipChoice}'s {@code awaiting} roster to its {@code deferred} one. If that
     * empties {@code awaiting}, the same command's trailing events reveal and resolve everyone
     * else's committed card ({@link LeadershipCardsRevealed}, omitted when nobody had committed)
     * and then re-open the roster for the deferred players alone ({@link LeadershipChoiceOpened}).
     * Fully public — discarding a play-area card is an open act, and it reveals nothing about any
     * committed choice.
     */
    record SubtlePlanningUsed(PlayerId player, EventCardId card) implements Event {
    }

    /**
     * {@code RuleId.RES_BW_105} (Storage Facilities): {@code player} gains {@code tokens} — one
     * shape backing two distinct timings: the mandatory one-time "at the start of the game" grant
     * ({@code LeadershipDecider.resolveEffect}, folded as part of the Stage I roster's own reveal,
     * no {@code Frame.RegroupingFrame} on the stack) and the recurring "at the start of each
     * Regrouping Phase" grant ({@code Command.ChooseRegroupingResourceTokens}). {@code Applier}
     * adds {@code tokens} onto {@code Player.resourceTokens} either way, and — only when a {@code
     * Frame.RegroupingFrame} genuinely has {@code player} on its own {@code
     * pendingResourceTokenChoices} roster — also drains him from it, a conditional fold reading
     * current frame shape the same way {@code ExecutionApplier.applyOrderRevealed} already does.
     * Fully public — resource tokens changing hands are always visible.
     */
    record ResourceTokensGranted(PlayerId player, Map<ResourceType, Integer> tokens) implements Event {
    }

    /**
     * (Riches Of Aiur, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code player}
     * steps each of {@code areas} back down from {@code Depletion.PARTIALLY_DEPLETED} to {@code
     * Depletion.NONE} — folded by {@code Command.UndepleteResourceCards}, draining {@code player}
     * from {@code Frame.RegroupingFrame.pendingUndepleteChoices} the same conditional way {@link
     * ResourceTokensGranted} drains its own roster. {@code areas} may be empty (the printed "you
     * may" declined) — still folds the roster drain. Fully public — a Resource card's depletion
     * state is always visible.
     */
    record ResourceCardsUndepletedByLeadershipCard(PlayerId player, PSet<ResourceCardId.AreaResourceCardId> areas)
            implements Event {
    }

    /**
     * (Riches Of Aiur, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) opens {@code
     * Frame.RegroupingFrame.pendingUndepleteChoices} — at most one entry, the card's own holder,
     * and only when {@code RegroupingDecider} finds him at least one eligible card ({@code
     * LeadershipChoiceQuery.pendingUndepleteChoiceRoster}). Folded the instant Step 9 (Discard
     * Combat Cards) opens, immediately after that step's own {@code Event.RegroupingStepAdvanced}
     * — mirrors {@link LeadershipChoiceOpened}'s own "dedicated event trailing the generic step
     * advance" shape. Gates {@code RegroupingDecider}'s own Step 10 (the round's close) until it
     * drains, the same way {@code owesDiscard} already gates it.
     */
    record UndepleteChoiceOpened(PSet<PlayerId> pending) implements Event {
    }

    /**
     * (Warp Gate, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) opens {@code
     * Frame.RegroupingFrame.pendingWarpGateRelocationChoices} — at most one entry, the card's own
     * holder, and only when {@code RegroupingDecider} finds his own Warp Gate installation still on
     * the board with at least one unit sharing its area ({@code
     * LeadershipChoiceQuery.pendingWarpGateRelocationChoiceRoster}). Folded alongside {@link
     * UndepleteChoiceOpened} at the same juncture. Gates Step 10 the same way {@code
     * pendingUndepleteChoices} already does.
     */
    record WarpGateRelocationChoiceOpened(PSet<PlayerId> pending) implements Event {
    }

    /**
     * ({@code HERO-BW-030}, BW10.7, Torrasque) opens {@code Frame.RegroupingFrame
     * .pendingHeroRespawn} — at most one entry, Torrasque's own owner, and only when {@code
     * RegroupingDecider} finds him a legal respawn area right now ({@code
     * LeadershipChoiceQuery.pendingHeroRespawnRoster}). Folded alongside {@link
     * UndepleteChoiceOpened}/{@link WarpGateRelocationChoiceOpened} at the same juncture (Decision
     * D6, Finding F5). Gates Step 10 the same way those two already do.
     */
    record HeroRespawnChoiceOpened(PSet<PlayerId> pending) implements Event {
    }

    /**
     * (Warp Gate, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code player} moved
     * {@code units} — all previously sharing his Warp Gate installation's own area — onto {@code
     * InArea(planet, areaIndex)}, an ordinary on-board relocation (unlike {@link
     * UnitsMovedFromLeadershipCard}, no unit is ever held on the card itself). {@code Applier}
     * rewrites each unit's {@code UnitLocation} and drains {@code player} from {@code
     * Frame.RegroupingFrame.pendingWarpGateRelocationChoices}. Fully public.
     */
    record UnitsRelocatedByWarpGate(PlayerId player, PSet<UnitId> units, PlanetId planet, int areaIndex)
            implements Event {
    }

    /**
     * (Warp Gate, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code player} declined
     * his own end-of-Regrouping-Phase relocation option this round (the printed "may" declined) —
     * folds only the roster drain. Fully public.
     */
    record WarpGateRelocationDeclined(PlayerId player) implements Event {
    }

    // ---- BW11: Terran Stage III Leadership cards ----

    /**
     * (BW11, To The Bitter End, {@code LEAD-BW-050}) {@code player} loses {@code amount} conquest
     * points — {@code decide} already capped it at his current total, so a total never goes
     * negative. Fully public, like {@link ConquestPointsGained}.
     */
    record ConquestPointsLost(PlayerId player, int amount) implements Event {
    }

    /**
     * (BW11, Terran Civilization, {@code LEAD-BW-050}) "Build a free level 3 Barracks, Factory and
     * Starport": installs {@code buildingLevels} as {@code player}'s whole {@code
     * Player.buildingLevels} map — {@code decide} raised each of the three tracks to its highest
     * printed level available under the ruleset, skipping {@code BLG-BG-040}'s one-level-at-a-time
     * progression and every cost. Fully public, like {@link BuildingPurchased}.
     */
    record BuildingsGrantedByLeadershipCard(PlayerId player, LeadershipCardId card, PMap<BuildingType, Integer> buildingLevels) implements Event {
    }

    /**
     * (BW11, Scorched Earth Policy) {@code player}'s {@code card} just resolved and he owes {@code
     * remaining} free unit placements: opens {@code Frame.RegroupingFrame.pendingFreeUnitPlacement},
     * drained by {@link FreeLeadershipUnitPlaced}/{@link FreeUnitPlacementEnded}. Only emitted
     * when at least one placement is legal right now. Fully public.
     */
    record FreeUnitPlacementPending(PlayerId player, LeadershipCardId card, int remaining) implements Event {
    }

    /**
     * (BW11, Scorched Earth Policy) {@code player} places the free {@code unit} — id minted by
     * {@code decide} — in {@code areaIndex} of {@code planet}, and owes one placement fewer. Fully
     * public.
     */
    record FreeLeadershipUnitPlaced(PlayerId player, LeadershipCardId card, UnitId unit, PlanetId planet, int areaIndex) implements Event {
    }

    /**
     * (BW11, Scorched Earth Policy) {@code player}'s free unit placement is over — every unit
     * placed ({@code unplaced == 0}), or no legal placement left for the remaining {@code unplaced}
     * (forfeited, the same "spent, not refused" treatment {@link HeroPlacementImpossible} gives).
     * Clears {@code Frame.RegroupingFrame.pendingFreeUnitPlacement}. Fully public.
     */
    record FreeUnitPlacementEnded(PlayerId player, LeadershipCardId card, int unplaced) implements Event {
    }

    /**
     * ({@code LEAD-BW-050}) {@code player} can't make the decision his {@code card} opened any more:
     * no unit left to pay for Ultimate Sacrifice, no area left for Cerebrate Doggath's token. The card
     * is spent. Takes him off {@code Frame.RegroupingFrame.pendingLeadershipCardResolutions} and
     * {@code pendingInstallationDecision}. Fully public.
     */
    record LeadershipCardDecisionLapsed(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * ({@code WIN-BG-100}) {@code player} was eliminated during the Regrouping Phase: takes him off
     * everything {@code Frame.RegroupingFrame} still waits for. Fully public.
     */
    record RegroupingDecisionsDropped(PlayerId player) implements Event {
    }

    /**
     * (BW11, Psi-Disruptor) {@code player}'s {@code card} just resolved and he controls at least one
     * unit somewhere: opens {@code Frame.RegroupingFrame.pendingPsiDisruptor} as {@code
     * Frame.PendingPsiDisruptor.ChoosingPlanet}. Fully public.
     */
    record PsiDisruptorPlanetChoicePending(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * (BW11, Psi-Disruptor) {@code player}'s {@code card} just resolved but he controls no unit
     * anywhere, so no planet qualifies — the card is spent with no effect. {@code Applier} folds
     * nothing. Fully public.
     */
    record PsiDisruptorImpossible(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * (BW11, Psi-Disruptor) {@code player} chose {@code planet}; {@code retreatQueue} is every
     * opponent controlling a unit there, seating order from the first player — {@code decide}
     * computed it. Moves {@code Frame.RegroupingFrame.pendingPsiDisruptor} to {@code
     * Frame.PendingPsiDisruptor.Retreating}. Fully public.
     */
    record PsiDisruptorPlanetChosen(PlayerId player, PlanetId planet, PVector<PlayerId> retreatQueue) implements Event {
    }

    /**
     * (BW11, Psi-Disruptor, {@code BTL-BG-300}/{@code 310}) {@code player}'s forced retreat is
     * done — the {@code UnitMoved}/{@code UnitDestroyed} events before this carried it out. Pops him
     * off the head of {@code Frame.PendingPsiDisruptor.Retreating#retreatQueue}. Fully public.
     */
    record PsiDisruptorRetreatResolved(PlayerId player) implements Event {
    }

    /**
     * (BW11, Psi-Disruptor) every opponent has retreated: clears {@code
     * Frame.RegroupingFrame.pendingPsiDisruptor}, letting the Regrouping Phase continue to Step 6.
     * Fully public.
     */
    record PsiDisruptorResolved(PlayerId player) implements Event {
    }

    /**
     * ({@code HERO-BW-020}/{@code 040}, docs/plans/bw10-heroes-stage-two-leadership-plan.md
     * Decision D1/D2) {@code player}'s own Hero-trait {@code card} just resolved, and {@code decide}
     * found him at least one legal area to place the granted figure in ({@code
     * engine.query.LeadershipChoiceQuery#hasLegalHeroPlacement}) — opens {@code
     * Frame.RegroupingFrame.pendingHeroPlacements} for him, drained by {@link HeroPlaced}. Folded
     * as part of {@code LeadershipDecider}'s own reveal-and-resolve cascade, alongside every other
     * card's trailing resolution events. Fully public — whose turn it is to place a hero is always
     * visible, the same treatment {@link InstallationDecisionPending} gets.
     */
    record HeroPlacementPending(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * ({@code HERO-BW-040}, Decision D2) {@code player}'s own Hero-trait {@code card} just
     * resolved, and {@code decide} found him no legal area to place the granted figure in — no
     * roster entry opens, and {@code player} gains no hero this game. Emitted so a client can
     * render "no hero gained" without recomputing the legality itself
     * (docs/architecture.md §3.1's event-expressiveness bar). Also emitted by {@code
     * RegroupingDecider} when an open placement loses its last legal area before it is made; then
     * {@code Applier} drains {@code player} from {@code Frame.RegroupingFrame.pendingHeroPlacements}.
     */
    record HeroPlacementImpossible(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * ({@code HERO-BW-020}/{@code 050}, Decision D1) {@code player} places a hero figure — {@code
     * unit}, of {@code card}'s own {@code LeadershipCardEffect.GrantsHero#figure} — in {@code
     * areaIndex} of {@code planet}. {@code decide} mints {@code unit}'s id ({@code
     * BuildDecider#nextUnitIndex}) and sets its {@code Unit#heroFrom} to {@code card}. {@code
     * destroyedForFigure}, when present, names the player's own unit destroyed to free the figure
     * ({@code HERO-BW-050}) —
     * {@code Applier} removes it (if present) before minting the hero, the same "one rule, two
     * co-produced facts" bundling {@link UnitBuilt}'s own payment fields already use, rather than a
     * separate {@link UnitDestroyed}: nothing else ever consumes the destruction independent of the
     * hero it frees. Drains {@code player} from {@code Frame.RegroupingFrame.pendingHeroPlacements}.
     * Fully public — a hero taking the field is always visible.
     */
    record HeroPlaced(
            PlayerId player, UnitId unit, LeadershipCardId card, PlanetId planet, int areaIndex,
            Optional<UnitId> destroyedForFigure) implements Event {
    }

    /**
     * ({@code HERO-BW-030}, BW10.7, Torrasque, Decision D6) {@code player} respawns his own hero
     * figure — {@code unit}, of {@code card}'s own {@code LeadershipCardEffect.GrantsHero#figure}
     * — in {@code areaIndex} of {@code planet}, an area containing 1 of his own bases or Overmind
     * installations. {@code decide} mints {@code unit}'s id ({@code BuildDecider#nextUnitIndex})
     * and sets its {@code Unit#heroFrom} to {@code card}, the same fold {@link HeroPlaced} performs
     * — a separate event rather than a reused {@link HeroPlaced}, since the roster it drains
     * differs ({@code pendingHeroRespawn}, not {@code pendingHeroPlacements}), the same reasoning
     * {@link HeroBattleWideBonusGranted}'s own split from {@link BattleWideBonusGranted} already
     * gives for a fold-behavior difference. {@code destroyedForFigure}, present only when {@code
     * HERO-BW-050}'s fallback applied, names the already-in-play unit destroyed to free the figure.
     * Fully public — a hero taking the field is always visible.
     */
    record HeroRespawned(
            PlayerId player, UnitId unit, LeadershipCardId card, PlanetId planet, int areaIndex,
            Optional<UnitId> destroyedForFigure) implements Event {
    }

    /**
     * ({@code HERO-BW-030}, BW10.7, Torrasque) {@code player} declines his own end-of-Regrouping-
     * Phase respawn option this round (the printed "may" declined) — folds only the roster drain,
     * the same treatment {@link WarpGateRelocationDeclined} gives its own declined "may" option.
     */
    record HeroRespawnDeclined(PlayerId player) implements Event {
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): {@code player}'s hero {@code card} was just
     * placed ({@link HeroPlaced}) and {@code decide} found at least one copy of its own {@code
     * LeadershipCardEffect.GrantsHero#freeResearchTechName} design still in {@code
     * Player.technologyDeck} — opens {@code Frame.RegroupingFrame.pendingFreeHeroResearch}, drained
     * by {@link TechnologyGrantedByHeroGain}/{@link FreeHeroResearchDeclined}. Never emitted when no
     * copy remains (the offer would be vacuous), mirroring {@link HeroPlacementImpossible}'s own
     * "nothing to offer, nothing opens" treatment. Fully public — a Leadership card's own resolution
     * always is.
     */
    record FreeHeroResearchPending(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * {@code RuleId.RCH_BG_060} routing ({@code HERO-BW-030}, BW10.6, Sarah Kerrigan): {@code
     * player} gains {@code cardsGained} — every remaining copy of {@code techName} in his {@code
     * Player.technologyDeck} — for free, routed by {@code outcome}'s own shape exactly like {@link
     * TechnologyPurchased}/{@link TechnologyGrantedByEventCard}: {@code
     * TechnologyDestination.COMBAT_DECK} triggers a whole-deck reshuffle ({@code RuleId.RCH_BG_070}),
     * {@code PLAY_AREA} joins {@code Player.playAreaTechnologies} untouched. No payment fields —
     * unlike either sibling event, this is never anything but free, so there is nothing to carry.
     * Drains {@code player} from {@code Frame.RegroupingFrame.pendingFreeHeroResearch}. Fully public
     * — a technology purchase always is (announcement rule).
     */
    record TechnologyGrantedByHeroGain(
            PlayerId player,
            LeadershipCardId card,
            String techName,
            PSet<CardId> cardsGained,
            TechnologyDestination destination,
            PSet<CardId> technologyDeck,
            PVector<CardId> combatCardDrawPile,
            PSet<CardId> discardPile,
            PSet<CardId> playAreaTechnologies,
            Rng rng)
            implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): {@code player} declines the free-research
     * offer. Drains {@code player} from {@code Frame.RegroupingFrame.pendingFreeHeroResearch} — no
     * other state change. Fully public, the same treatment {@link WarpGateRelocationDeclined} gives
     * its own declined "may" option.
     */
    record FreeHeroResearchDeclined(PlayerId player) implements Event {
    }

    /**
     * {@code HERO-BW-030} (BW10.8, The Norad II): {@code player}'s hero {@code card} was just
     * placed ({@link HeroPlaced}) and {@code decide} found at least one card in his own {@code
     * Player.combatCardDrawPile} to search — opens {@code Frame.RegroupingFrame
     * .pendingCombatDeckSearch}, drained by {@link CombatCardSearchedByHero}. Never emitted when
     * the draw pile is empty (the search would be vacuous), the same "nothing to offer, nothing
     * opens" treatment {@link FreeHeroResearchPending} already gives. Fully public — a Leadership
     * card's own resolution always is.
     */
    record CombatDeckSearchPending(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * (BW11: Return To Aiur, Ultimate Sacrifice) {@code player}'s just-revealed {@code card} owes
     * a post-reveal choice of its own — opens {@code Frame.RegroupingFrame
     * .pendingLeadershipCardResolutions}, which blocks Step 5 from advancing to Step 6 until the
     * card's own command drains it ({@link TransportsPlacedByLeadershipCard}, {@link
     * UltimateSacrificeResolved}). Fully public.
     */
    record LeadershipCardResolutionPending(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * (Return To Aiur, BW11) "Your transports cannot be destroyed (except voluntarily) during the
     * next round" — from this instant until the end of the {@code regroupingPhasesLeft}-th
     * Regrouping Phase, counting the current one as the first (always 2: this round's, then the
     * next round's). {@code Applier} records it on {@code GameState.transportImmunity}. Fully
     * public.
     */
    record TransportImmunityGranted(PlayerId player, LeadershipCardId card, int regroupingPhasesLeft)
            implements Event {
    }

    /**
     * (Return To Aiur, BW11) a Regrouping Phase ended ({@code REGR-BG-190}'s Step 10) while {@code
     * player}'s transports were protected: {@code regroupingPhasesLeft} is the protection's
     * remaining count after this one — {@code 0} means it just expired, and {@code Applier}
     * removes the entry from {@code GameState.transportImmunity}.
     */
    record TransportImmunityCountedDown(PlayerId player, int regroupingPhasesLeft) implements Event {
    }

    /**
     * (Return To Aiur, BW11) {@code player} placed one new, free transport per entry of {@code
     * transportRoutes} (possibly none — "up to 8"), after any voluntary {@link TransportDestroyed}
     * events his own command asked for. {@code Applier} installs the transports and drains {@code
     * player} from {@code Frame.RegroupingFrame.pendingLeadershipCardResolutions}.
     */
    record TransportsPlacedByLeadershipCard(
            PlayerId player, LeadershipCardId card, Map<TransportId, RouteId> transportRoutes) implements Event {
    }

    /**
     * (Ultimate Sacrifice, BW11) {@code player} sacrificed {@code sacrificed} to choose {@code
     * areaIndex} of {@code planet}; every unit there is destroyed by the {@link UnitDestroyed}
     * events that follow this one. {@code Applier} drains {@code player} from {@code
     * Frame.RegroupingFrame.pendingLeadershipCardResolutions}.
     */
    record UltimateSacrificeResolved(
            PlayerId player, LeadershipCardId card, UnitId sacrificed, PlanetId planet, int areaIndex)
            implements Event {
    }

    /**
     * (Destiny, BW11) {@code player}'s {@code card}, revealed this Regrouping Phase, skips both
     * this phase's Check for Normal Victory and Check for Special Victory steps ({@code
     * REGR-BW-015} Steps 7 and 8) — emitted where those checks would otherwise run, so a client can
     * tell "skipped" from "nobody won" without recomputing it. {@code Applier} folds nothing.
     */
    record VictoryChecksSkippedByLeadershipCard(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * (The Will Of The Conclave, BW11) {@code player} may place 2 orders each time he would
     * normally place 1 during the Planning Phase that just began — {@code
     * Event.PlanningPhaseBegan}'s own {@code pending} already carries his doubled entries; {@code
     * Applier} adds him to {@code Frame.PlanningFrame.doubleOrderPlacers}.
     */
    record DoubleOrderPlacementGranted(PlayerId player, LeadershipCardId card) implements Event {
    }

    /**
     * (The Will Of The Conclave, BW11) {@code player} skipped the optional second placement of
     * one of his doubled turns — {@code Applier} pops the head of {@code
     * Frame.PlanningFrame.pending}, exactly as {@link OrderPlaced} would have.
     */
    record BonusOrderPlacementDeclined(PlayerId player) implements Event {
    }

    /**
     * {@code HERO-BW-030} (BW10.8, The Norad II): {@code player} searches his own {@code
     * Player.combatCardDrawPile} for {@code found}, places it in his hand, then reshuffles the
     * remainder ({@code combatCardDrawPile} already carries the post-search, post-reshuffle order).
     * Unlike a technology grant reshuffled into the Combat deck ({@link TechnologyGrantedByHeroGain}),
     * this never merges the discard pile in — "your deck" names the draw pile alone. Drains {@code
     * player} from {@code Frame.RegroupingFrame.pendingCombatDeckSearch}. {@code found}'s own
     * identity is hidden from every other viewer, an ordinary Combat-card hand fact ({@code
     * RuleId.REGR_BG_140}) — {@code EventRedactor} blanks it the same way {@link CombatCardsDrawn}
     * blanks its own {@code hand}.
     */
    record CombatCardSearchedByHero(
            PlayerId player, LeadershipCardId card, CardId found, PSet<CardId> hand,
            PVector<CardId> combatCardDrawPile, Rng rng)
            implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): {@code hero}, owned by {@code
     * player}, was just destroyed on {@code planet}, and {@code decide} found at least one legal
     * enemy target there ({@code engine.query.HeroRetaliationQuery#candidates}) — pushes {@code
     * Frame.HeroRetaliationFrame}, drained by {@link HeroRetaliationTargetDestroyed}/{@link
     * HeroRetaliationDeclined}. Emitted by every genuine unit-destruction site in {@code decide}
     * that calls {@code engine.query.HeroRetaliationQuery#retaliationTriggerEvent} — combat destroy,
     * Scourge, Sacrifice, Consume, a Retreat/Event-card unit-limit overflow, a voluntary destroy, a
     * Build order's tech-required destroy cost — right after that site's own {@link UnitDestroyed}.
     * Fully public — a hero being destroyed is always visible.
     */
    record HeroRetaliationPending(PlayerId player, UnitId hero, PlanetId planet) implements Event {
    }

    /**
     * {@code RuleId.LEAD_BW_050} (Tactical Mastery, docs/plans/bw10-heroes-stage-two-leadership-plan.md
     * §5 BW10.12): {@code player}'s {@code card} just resolved, and he now owes placing {@code
     * tokens} special conquest-point tokens (the printed 2, capped by how many areas could still
     * take one) via {@code Command.PlaceConquestPointToken}. Emitted so a client can prompt for the
     * placement without recomputing it (docs/architecture.md §3.1); {@code Applier} folds nothing —
     * the debt is derived from the card and the tokens already placed ({@code
     * engine.query.LeadershipChoiceQuery#conquestPointTokensOwed}), so no roster needs storing.
     * Fully public.
     */
    record ConquestPointTokenPlacementPending(PlayerId player, LeadershipCardId card, int tokens) implements Event {
    }

    /**
     * (Tactical Mastery, BW10.12) {@code player} placed {@code token} in {@code areaIndex} of {@code
     * planet}. {@code Applier} adds it to {@code GameState.conquestPointTokens}; from then on that
     * area provides 1 extra conquest point to whoever controls it (Decision D8). Fully public.
     */
    record ConquestPointTokenPlaced(PlayerId player, ConquestPointTokenId token, PlanetId planet, int areaIndex)
            implements Event {
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): {@code hero}, owned by {@code
     * player}, was just destroyed on {@code planet}, but {@code decide} found no legal enemy unit,
     * base, or installation there — no frame opens, and the ability simply has nothing to destroy
     * this time. Emitted so a client can render "no retaliation possible" without recomputing the
     * legality itself (docs/architecture.md §3.1's event-expressiveness bar), the same treatment
     * {@link HeroPlacementImpossible} already gets. {@code Applier} folds nothing.
     */
    record HeroRetaliationImpossible(PlayerId player, UnitId hero, PlanetId planet) implements Event {
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor): {@code player} — {@code
     * Frame.HeroRetaliationFrame.player} — destroys {@code target}, one of {@code
     * engine.query.HeroRetaliationQuery#candidates}' own recomputed pool. {@code Applier} removes
     * the named unit/base/installation from its own {@code GameState} map and pops {@code
     * Frame.HeroRetaliationFrame} — the same "one rule, two co-produced facts" bundling {@link
     * HeroPlaced} already uses for its own destroy-and-drain fold, rather than a separate {@link
     * UnitDestroyed}/{@link BaseDestroyed}/{@link InstallationDestroyed}: nothing else ever consumes
     * this destruction independent of the retaliation choice that produced it. Fully public.
     */
    record HeroRetaliationTargetDestroyed(PlayerId player, HeroRetaliationTarget target) implements Event {
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor): {@code player} — {@code
     * Frame.HeroRetaliationFrame.player} — declines the retaliation, "may destroy" not exercised.
     * {@code Applier} pops {@code Frame.HeroRetaliationFrame}, nothing else. Fully public.
     */
    record HeroRetaliationDeclined(PlayerId player) implements Event {
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code RuleId.SET_BG_060}/{@code RuleId.SET_BG_070}: the Event deck
     * is assembled — folded automatically the instant {@code Frame.SetupFrame} reaches {@code
     * SetupStep.ASSEMBLE_EVENT_DECK} (no player agency). {@code decide} partitions {@code
     * Catalog.eventCards()} by {@code Stage}, shuffles each of the three groups independently
     * ({@code SET-BG-050}), removes {@code Catalog.eventDeckRemovalCounts.get(playerCount)} random
     * cards from the Stage I and Stage II groups each ({@code SET-BG-060} — a shuffle-then-truncate
     * per group covers both the shuffle and the random removal in one pass, an implementation detail
     * the rule itself doesn't dictate), then stacks Stage I on top, Stage II in the middle, Stage III
     * on the bottom ({@code SET-BG-070}) into {@code deckOrder}. Bundled into one event rather than
     * three, the same "one rule's worth of consequences" reasoning {@code Event.PlanetsDrawn}
     * also follows. Removed cards get no {@code
     * GameState.eventCards()} footprint at all — "returned to the box unseen" is the same
     * "never minted until real" discipline {@code GAL-BG-020}'s undrawn planets already follow, and
     * every card actually in {@code deckOrder} is likewise absent from {@code eventCards()} until
     * drawn ({@link EventCardDrawn}), per {@code EventCard}'s own contract ("not currently in {@code
     * GameState.eventDeck()}"). {@code rng} is the advanced generator after every shuffle this step
     * performs. {@code Applier} installs {@code deckOrder} verbatim onto {@code GameState.eventDeck}.
     * Always followed, in the same decide() call, by {@link SetupStepAdvanced} advancing to {@code
     * SetupStep.DRAW_PLANETS}. The view projector redacts this to {@code
     * RedactedEvent.EventDeckAssembled(deckSize)} for every viewer — {@code
     * docs/architecture.md §6}'s "randomness must be modeled explicitly so replay is deterministic"
     * cuts both ways: the exact {@code deckOrder} (and the {@code rng} that produced it) would, if
     * ever exposed to a client, let that client predict every future Event-card draw for the rest of
     * the game, so only the deck's total size is public — the same "opaque count, not identity"
     * treatment {@code EventCardDrawn}'s own redaction and {@code PlayerView.drawnEventCardCounts}
     * already give a face-down card.
     */
    record EventDeckAssembled(PVector<EventCardId> deckOrder, Rng rng) implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * {@code RuleId.GAL_BG_010}: the galaxy's planet-token pool is shuffled and dealt two
     * consecutive planets to each player, in seating order from {@code Flow.firstPlayer} — folded
     * automatically the instant {@code Frame.SetupFrame} reaches {@code SetupStep.DRAW_PLANETS}
     * (no player agency; "starting with the first player and proceeding clockwise" governs
     * assignment order only, there is no choice to make). {@code hands} maps every seated player to
     * his own two drawn {@code PlanetDefId}s; {@code areaCounts} carries {@code
     * PlanetDef.areaCount()} for exactly those drawn planets — {@code Applier} has no {@code
     * Catalog} of its own (docs/architecture.md §3.1's {@code apply(GameState, Event)} contract), so
     * {@code decide} hands it the one catalog fact it needs to size each new {@code Planet.depletion}
     * vector to {@code Depletion.NONE} per area. {@code rng} is the advanced generator after the
     * shuffle. Bundled into one event rather than one per player, the same "one rule's worth of
     * consequences" reasoning {@link EventDeckAssembled} already got. {@code RuleId.GAL_BG_020}'s
     * "return all drawn planet tokens/unused planets to the box" needs no event or fold of its own:
     * every planet not dealt into a hand here simply never gets a {@code Planet} entity at all, the
     * same "never minted until real" discipline every prior milestone's undrawn/unbuilt entities
     * already follow. {@code Applier} creates one {@code Planet} per drawn planet with {@code
     * inPlayerHand} set to its owner. Always followed, in the same {@code decide} call, by {@link
     * SetupStepAdvanced} advancing to {@code SetupStep.PLACE_PLANETS_ROUND_1}. The view projector
     * redacts this to {@code RedactedEvent.PlanetsDrawn(hands)} for every viewer — {@code
     * areaCounts} is catalog data a client already has, and {@code rng} is never exposed, the same
     * treatment {@link EventDeckAssembled} gives its own shuffle draw; {@code hands} itself is fully
     * public, since {@code GAL-BG-010} has each player reveal his draw at the table.
     */
    record PlanetsDrawn(Map<PlayerId, PVector<PlanetDefId>> hands, Map<PlanetDefId, Integer> areaCounts, Rng rng)
            implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_070}: {@code
     * player} placed {@code planet} on the table via {@code Command.PlacePlanet} — the very first
     * placement of the game (round 1's center planet) or a later one (either round). {@code
     * Applier} clears {@code planet}'s {@code Planet.inPlayerHand} back to empty — a placed planet
     * belongs to no one, the same "never minted/owned beyond what's real" discipline every other
     * Setup entity already follows. The planet's orientation is deliberately not carried here: like
     * position, it's fully derivable from the routes that connect it ({@code
     * engine.query.GalaxyPlacementQuery#derivePlacements}), so there is nothing for {@code decide}
     * to compute or {@code Applier} to install. Always the leading event of the command's own
     * result; zero or more {@link NavigationRouteCreated} follow in the same command (none only
     * for the game's very first placement, which has nothing yet to connect to). The view
     * projector treats this as fully public — physically placing a planet tile on the table is an
     * open act.
     */
    record PlanetPlaced(PlayerId player, PlanetId planet) implements Event {
    }

    /**
     * {@code RuleId.GAL_BG_050}/{@code RuleId.GAL_BG_060}: a normal navigation route,
     * {@code route}, now connects {@code a} and {@code b} — either the intentional anchor a {@code
     * Command.PlacePlanet} named, or one of {@code GAL-BG-060}'s automatically-forced extra
     * connections {@code decide} detected (both fold through this same event shape, since a client
     * doesn't need to distinguish the two once the route exists). {@code decide} mints {@code
     * route}'s id (the next unused index, docs/architecture.md §4 principle 2 as already extended
     * for build-time ids) and both endpoints' sides — each a *printed* (planet-local) connector
     * side ({@code RouteEndpoint#side}), computed via {@code
     * engine.query.GalaxyPlacementQuery#derivePlacements} plus the {@code compassSide}/{@code
     * orientationFor}/{@code printedSideFor} rotation helpers, never re-derived by {@code Applier},
     * which only installs them verbatim. {@code Applier} installs a fresh {@code
     * NavigationRoute.NormalRoute(route, a, b)}. Fully public — a navigation route appearing on
     * the table is always visible.
     */
    record NavigationRouteCreated(RouteId route, RouteEndpoint a, RouteEndpoint b) implements Event {
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_080}: {@code
     * player} placed {@code planet} and has not yet founded a base anywhere — folded immediately
     * alongside {@link PlanetPlaced} whenever {@code decide} finds the placer still baseless
     * ({@code state.bases()} has no entry he owns), never when he already has one (each player
     * ends Setup with exactly one base, {@code GAL-BG-080}). {@code Applier} installs {@code
     * Frame.PendingBaseDecision(player, planet)} onto the open {@code
     * Frame.SetupFrame.pendingBaseDecision}, blocking every other player's own {@code
     * Command.PlacePlanet} until {@link BasePlaced}/{@link BasePlacementDeclined} resolves it.
     * Fully public — whose turn it is to decide is always visible, the same treatment every other
     * turn-cursor event in this engine gets.
     */
    record BaseDecisionPending(PlayerId player, PlanetId planet) implements Event {
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_080}/{@code
     * RuleId.GAL_BG_130}: {@code player} founded {@code base} in {@code areaIndex} of
     * {@code planet}, via {@code Command.PlaceBase} — legal only while {@code
     * Frame.SetupFrame.pendingBaseDecision} names exactly this pair. {@code decide} also computes
     * {@code claimedResourceCards} — every Resource card printed on {@code planet} ({@code
     * engine.catalog.Catalog#resourceCards}, {@code GAL-BG-130}'s automatic claim) — since {@code
     * Applier} has no {@code Catalog} of its own to look that up itself (docs/architecture.md
     * §3.1, the same reason {@link engine.event.Event.PlanetsDrawn}'s {@code areaCounts} rides
     * along). {@code Applier} installs the new {@code Base}, sets each claimed card's owner to
     * {@code player} (creating the entry non-depleted if none existed yet, mirroring {@code
     * ResourceCardGained}'s own "creates the entry if none existed yet" fold), and clears {@code
     * Frame.SetupFrame.pendingBaseDecision} back to empty. Fully public — founding a base and
     * claiming its planet's Resource cards are both open, physical acts.
     */
    record BasePlaced(
            PlayerId player, BaseId base, PlanetId planet, int areaIndex,
            PSet<ResourceCardId.AreaResourceCardId> claimedResourceCards)
            implements Event {
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}: {@code player} declined to found
     * a base on {@code planet} via {@code Command.DeclineBasePlacement} — legal only in round 1
     * ({@code GAL-BG-080} makes the decision mandatory, not declinable, by round 2). {@code
     * Applier} clears {@code Frame.SetupFrame.pendingBaseDecision} back to empty; nothing else in
     * state changes — declining leaves no other footprint (round 2 later re-offers the decision as
     * mandatory on {@code player}'s second planet, per a fresh {@link BaseDecisionPending}). Fully
     * public — declining at the table is an open act.
     */
    record BasePlacementDeclined(PlayerId player, PlanetId planet) implements Event {
    }

    /**
     * {@code INST-BW-010}…{@code 050} (The Overmind, Warp Gate, BW4.4; Cerebrate Doggath, BW10.9):
     * {@code player} must now place his {@code installation} token — installs {@code
     * Frame.PendingInstallationDecision(player, installation)} onto whichever frame is currently at
     * the stack head's own {@code pendingInstallationDecision}: a {@code Frame.SetupFrame}, when
     * {@code player} just placed his starting forces (The Overmind, Warp Gate — blocking the next
     * player's own {@code Command.PlaceStartingForces} turn), or a {@code Frame.RegroupingFrame},
     * the instant the granting card itself resolves (Cerebrate Doggath — docs/plans/
     * bw10-heroes-stage-two-leadership-plan.md §5 BW10.9: unlike Setup-time placement, there is
     * nothing to wait for mid-game). Either way, resolved by {@link InstallationPlaced}. Fully
     * public — whose turn it is to decide is always visible, the same treatment {@link
     * BaseDecisionPending} gets.
     */
    record InstallationDecisionPending(PlayerId player, InstallationDefId installation) implements Event {
    }

    /**
     * {@code RuleId.INST_BW_010}…{@code 050}: {@code player} placed {@code installation} in {@code
     * areaIndex} of {@code planet}, via {@code Command.PlaceInstallation} — legal only while
     * whichever frame is at the stack head (see {@link InstallationDecisionPending}) names exactly
     * this {@code (player, installation)} pair on its own {@code pendingInstallationDecision}.
     * {@code Applier} installs the new {@code Installation} and clears the pending decision. Unlike
     * {@link BasePlaced}, no Resource-card claim rides along — {@code INST-BW-020}: an installation
     * yields no resources. Fully public.
     */
    record InstallationPlaced(PlayerId player, InstallationId installation, PlanetId planet, int areaIndex)
            implements Event {
    }

    /**
     * {@code RuleId.GAL_BG_090}/{@code RuleId.GAL_BG_100}: the z-axis route placement turn
     * cycle begins — folded alongside the trailing {@link SetupStepAdvanced} the moment {@code
     * SetupStep.PLACE_PLANETS_ROUND_2} concludes. {@code pending} is {@code decide}'s already-
     * computed seating order ({@code engine.query.RoundQuery#seatingOrder}, {@code GAL-BG-100}'s
     * "beginning with the first player and proceeding clockwise") — {@code Applier} installs it onto
     * {@code Frame.SetupFrame.pendingZAxisRoutePlacement} verbatim, mirroring {@link
     * PlanningPhaseBegan}'s own "decide computes the schedule, Applier installs it" shape. This
     * queue exists at all only because {@code GAL-BG-120}'s forced bounce leaves no other state to
     * derive "who's still pending" from afterward — see {@code Frame.SetupFrame
     * .pendingZAxisRoutePlacement}'s own Javadoc. Fully public — whose turn it is is always visible.
     */
    record ZAxisRoutePlacementBegan(PVector<PlayerId> pending) implements Event {
    }

    /**
     * {@code RuleId.GAL_BG_100}/{@code RuleId.GAL_BG_110}: {@code player}'s z-axis route,
     * {@code route}, now connects {@code majorEnd} and {@code minorEnd} — both a *printed*
     * (planet-local) connector side each, the same frame {@link RouteEndpoint#side()} always stores,
     * with no position/orientation derivation involved at all (unlike {@link
     * NavigationRouteCreated}'s normal routes) since a z-axis connection carries no 2D-adjacency
     * meaning ({@code GAL-BG-090}'s own wording never mentions position). {@code decide} mints
     * {@code route}'s id (the next unused index). {@code Applier} installs a fresh {@code
     * NavigationRoute.ZAxisRoute(route, majorEnd, minorEnd)} and removes {@code player} from the
     * head of {@code Frame.SetupFrame.pendingZAxisRoutePlacement} — {@code decide} already validated
     * he was there. Fully public — a route appearing on the table is always visible.
     */
    record ZAxisRouteCreated(RouteId route, RouteEndpoint majorEnd, RouteEndpoint minorEnd, PlayerId player)
            implements Event {
    }

    /**
     * {@code RuleId.GAL_BG_120}: {@code player}'s z-axis route could not be legally placed —
     * not enough open connector slots remain, across two distinct planets, for both ends at once —
     * so it returns to the box, neither end ever placed. Folded automatically by {@code
     * SetupDecider.resolveAutoSteps} the instant {@code player} reaches the head of {@code
     * Frame.SetupFrame.pendingZAxisRoutePlacement} with zero legal {@code Command.PlaceZAxisRoute}
     * pairs available anywhere on the table — a forced outcome of board state, not a rejected
     * player choice, the same "no dedicated {@code Rejection} where a structural guarantee already
     * covers it" reasoning elimination's own forced discards use, inverted: here there is no
     * illegal command at all, just an unlucky board. {@code Applier} removes {@code player} from the
     * head of the pending queue; nothing else in state changes — a bounce leaves no other footprint.
     * Fully public — an empty-handed turn is always visible at the table.
     */
    record ZAxisRouteUnplaceable(PlayerId player) implements Event {
    }

    /**
     * {@code RuleId.GAL_BG_140}/{@code RuleId.GAL_BG_150}/{@code RuleId.GAL_BG_160}: {@code
     * player} places his faction's starting units — {@code unitAreas} pairs each freshly-minted
     * {@code UnitId} (the next unused index per type, docs/architecture.md §4 principle 2, the same
     * "decide mints, apply installs" convention {@code Event.UnitBuilt} already established, since
     * {@code Applier} has no {@code Catalog} of its own to look the roster up) with the area it
     * lands in — plus {@code transports} (each freshly-minted {@code TransportId} paired with the
     * route it lands on, mirroring {@code Event.TransportsGrantedByEventCard}'s own shape), and
     * grants {@code workersGranted} workers into his Worker Pool ({@code GAL-BG-150}, {@code
     * Catalog.startingWorkers()}). {@code transports} holds exactly one entry for an ordinary
     * player ({@code GAL-BW-145}'s single starting transport); Glimpse Of The Future's own holder
     * gets one per navigation route already connected to his base planet instead (its own printed
     * text overriding the ordinary single-transport grant, never additive to it) — the one reason
     * this field is a map rather than a single pair. {@code planet}
     * is the planet holding {@code player}'s base, carried explicitly for the same reason. {@code
     * Applier} installs every {@code Unit}, every new {@code Transport}, and adds {@code
     * workersGranted} onto {@code Player.workerPool.available} — a mechanical fold, since {@code
     * decide} already resolved {@code GAL-BG-160}'s per-area unit limit and {@code UNIT-BW-015}'s
     * area restriction into the {@code unitAreas}/{@code unplaced} split. Fully public — starting
     * units and transports taking the field, and workers joining a pool, are all open, physical
     * acts at the table.
     *
     * <p>{@code unplaced} names the roster units that were NOT placed, by type and in roster order
     * (repeats where several of one type were dropped) — always empty in a base game and on an
     * unrestricted board. A Brood War starting roster does not always fit on the planet holding its
     * owner's base: every printed Stage I roster is all-ground, and Erebus Station has one
     * 4-capacity ground area (Hydrax and Paladino Belt have 5 ground-capable spaces against
     * Forward Planning's six units), so 7 of the 18 cards have a planet they cannot fully deploy
     * on. {@code GAL-BW-145} places the roster on that one planet with no alternative and {@code
     * GAL-BG-080} can force the base there, so the units that cannot be placed are simply not
     * placed — they never enter play. Carried on this event rather than left implicit so a client
     * can say so without re-deriving it against the card ({@code docs/architecture.md §3.1}'s
     * event-expressiveness bar); it is one fact with the placement, produced by the same rule, so
     * it is a field here rather than an event of its own.
     *
     * <p>{@code heroes} names the units a scenario starts as heroes, with the card each comes from
     * ({@code SCEN-BW-070}).
     */
    record StartingForcesPlaced(
            PlayerId player, PlanetId planet, Map<UnitId, Integer> unitAreas, Map<TransportId, RouteId> transports,
            int workersGranted, PVector<UnitDefId> unplaced, Map<UnitId, LeadershipCardId> heroes)
            implements Event {

        /** No heroes among the units, as in every game but a scenario's ({@code SCEN-BW-100}). */
        public StartingForcesPlaced(
                PlayerId player, PlanetId planet, Map<UnitId, Integer> unitAreas,
                Map<TransportId, RouteId> transports, int workersGranted, PVector<UnitDefId> unplaced) {
            this(player, planet, unitAreas, transports, workersGranted, unplaced, Map.of());
        }

        /** Every roster unit placed — the shape every base-game and unrestricted-board call has. */
        public StartingForcesPlaced(
                PlayerId player, PlanetId planet, Map<UnitId, Integer> unitAreas,
                Map<TransportId, RouteId> transports, int workersGranted) {
            this(player, planet, unitAreas, transports, workersGranted, TreePVector.empty());
        }
    }

    /**
     * {@code RuleId.SET_BG_090}: {@code player} separates his faction's full printed card
     * pool ({@code Catalog.factionCardPool}) into {@code technologyDeck} (every {@code
     * CardDef.TechnologyCard} in the pool) and {@code combatCardDrawPile} (every remaining {@code
     * CardDef.CombatCard}) — folded automatically, one event per seated player, the instant {@code
     * Frame.SetupFrame} reaches {@code SetupStep.SPLIT_DECKS}. One event per player rather than a
     * single {@code PlanetsDrawn}-style shared map: unlike the planet pool or Event deck, each
     * player's own card pool is independent catalog data with nothing shared to deal from, and a
     * per-player event is what lets {@code EventRedactor} hide one player's split from every other
     * viewer without redacting a shared map field-by-field. No RNG involved — the split is a
     * deterministic catalog partition, not a shuffle; the shuffle is {@link StartingHandDrawn}'s own
     * job. {@code Applier} installs both fields verbatim onto {@code player}'s {@code Player} entity,
     * which holds real (non-empty) deck content for the first time the instant this fires. Not
     * public — a player's still-unseparated deck contents are exactly the kind of information {@code
     * docs/architecture.md §6}'s "your own hand in full; opponents' hands as counts" is about:
     * redacted to {@code player}-only visibility, the same treatment {@link EventCardsRevealedToOwner}
     * already gives a private reveal.
     */
    record FactionDecksSplit(PlayerId player, PSet<CardId> technologyDeck, PVector<CardId> combatCardDrawPile)
            implements Event {
    }

    /**
     * {@code RuleId.SET_BG_100}: {@code player} shuffles his just-split {@code
     * combatCardDrawPile} and draws {@code Catalog.combatCardHandLimit}'s printed count (six, eight
     * for Terran) off its top into {@code hand} — {@code combatCardDrawPile} here is the shuffled
     * pile's remainder after the hand is dealt. Folded automatically, one event per seated player
     * (mirroring {@link FactionDecksSplit}'s own per-player shape and its redaction reasoning), the
     * instant every seat's split has landed and {@code Frame.SetupFrame} reaches {@code
     * SetupStep.DRAW_STARTING_HANDS}. {@code rng} is the generator advanced past this player's own
     * shuffle — {@code SetupDecider} threads one shared {@code Rng} from player to player in {@code
     * RoundQuery.seatingOrder} order, the same single-{@code Rng}-threaded-across-several-events
     * shape {@link EventDeckAssembled}'s own three-stage shuffle already established, just spread
     * across several per-player events instead of folded into one. For the seating order's last
     * player only, always followed in the same {@code decide} call by {@link PlanningPhaseBegan} —
     * {@code SET-BG-100} completing for every seat is the exact fact that pushes the game's
     * first-ever {@code Frame.PlanningFrame}. Not public, same
     * reasoning as {@link FactionDecksSplit}: {@code hand}/{@code combatCardDrawPile} are redacted to
     * {@code player}-only visibility.
     */
    record StartingHandDrawn(PlayerId player, PSet<CardId> hand, PVector<CardId> combatCardDrawPile, Rng rng)
            implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code RuleId.MOB_BG_020}: {@code order}'s owner commits to
     * executing a Mobilize order, pushing {@code Frame.MobilizeFrame(order, planet)} above his
     * {@code ExecutionFrame} — the exact structural counterpart {@link BuildingStarted} is for a
     * Build order, minus a first-reachable-step computation, since Move Units is always reachable
     * (a Mobilize order with nothing to move is a legal no-op, {@code MOB-BG-010}, closed out
     * immediately by {@code Command.PassMobilizeStep}). Emitted by {@code
     * ExecutionDecider.decideExecuteOrder}'s new Mobilize branch.
     */
    record MobilizationStarted(OrderId order, PlanetId planet) implements Event {
    }

    /**
     * {@code RuleId.CORE_BG_040}/{@code RuleId.MOB_BG_030}: {@code unit} is now at {@code
     * areaIndex} of {@code planet} — deliberately one shape for every way a unit arrives during
     * Move Units, intra-planet moves and cross-planet transports alike: {@code
     * Applier}'s fold is identical either way, and nothing downstream needs to distinguish how a
     * unit got there (CLAUDE.md's event-granularity convention — no second, differently-shaped
     * consumer is known to exist). {@code decide} already checked the destination's legality
     * ({@code CORE-BG-030} friendly-or-empty, {@code UNIT-BG-010}/{@code 020} area unit limit)
     * before emitting this; {@code Applier} only ever installs the new location.
     *
     * <p>{@code usedAssistModuleForAttack} ({@code RuleId.MOD_BW_130}'s attacking clause, BW7.2):
     * whether this exact arrival spent {@code MOB-BG-090}'s attacker allowance's own once-per-
     * order Assist exemption — {@code decide} already judged it; {@code Applier} only ever folds
     * it onto {@code Frame.MobilizeFrame.assistModuleUsedThisOrder}, mirroring {@code
     * Event.RecallUsed}'s own used-fact shape. {@code false} for every other producer (ordinary
     * movement, Recall, retreat, cloak withdrawal, Event-/Leadership-card grants).
     *
     * <p>{@code offensiveModuleTransportUsed} ({@code RuleId.MOD_BW_140}/{@code RuleId.MOB_BW_135}, BW7.3):
     * present only for {@code MobilizeDecider.decideTransportUnit}'s own Offensive-module override
     * branch, naming the specific transport whose destruction this arrival now mandates — {@code
     * decide} already resolved which fungible transport ({@code
     * engine.query.ConstructionQuery.ownTransportOnRoute}); {@code Applier} only ever folds it onto
     * {@code Frame.MobilizeFrame.offensiveModuleTransportsUsedThisOrder}, the same used-fact shape
     * {@code usedAssistModuleForAttack} already gives the sibling module. Empty for every other
     * producer.
     */
    record UnitMoved(
            UnitId unit, PlanetId planet, int areaIndex, boolean usedAssistModuleForAttack,
            Optional<TransportId> offensiveModuleTransportUsed) implements Event {

        /** {@code usedAssistModuleForAttack} false, {@code offensiveModuleTransportUsed} empty. */
        public UnitMoved(UnitId unit, PlanetId planet, int areaIndex) {
            this(unit, planet, areaIndex, false, Optional.empty());
        }

        /** {@code offensiveModuleTransportUsed} empty — every producer except {@code MobilizeDecider.decideTransportUnit}'s own Offensive-module branch. */
        public UnitMoved(UnitId unit, PlanetId planet, int areaIndex, boolean usedAssistModuleForAttack) {
            this(unit, planet, areaIndex, usedAssistModuleForAttack, Optional.empty());
        }
    }

    /**
     * {@code RuleId.MOB_BG_130} — the Terran racial ability Liftoff: {@code base} is now at {@code
     * areaIndex} of {@code planet}. {@code decide} already checked the destination's legality
     * ({@code CORE-BG-030} genuinely friendly, not merely friendly-or-empty); {@code Applier} only
     * ever installs the new location, mirroring {@link UnitMoved} exactly.
     */
    record BaseMoved(BaseId base, PlanetId planet, int areaIndex) implements Event {
    }

    /**
     * {@code KEY-BG-130} (Recall): the open {@code Frame.MobilizeFrame.recallUsed} becomes
     * {@code true} — {@code order}'s own Recall use is spent for the rest of this Mobilize order.
     * The unit's own relocation is a separate {@link UnitMoved}, reused verbatim from {@code
     * Command.MoveUnit}/{@code TransportUnit}'s own shape, since nothing about installing a new
     * location differs for a Recall-driven move.
     */
    record RecallUsed(OrderId order) implements Event {
    }

    /**
     * {@code DEF-BW-010}/{@code 020} (BW6, Decision D7): {@code player} resolves his Defend order
     * by choosing {@code areaIndex} of {@code planet}, a genuinely friendly area — pushes {@code
     * Frame.DefendFrame(player, planet, areaIndex)} directly above the open {@code
     * Frame.PlanningFrame}, the Defend order's own structural counterpart to {@link
     * MobilizationStarted}. Unlike that event, {@code Frame.PlanningFrame.pending} is left
     * untouched: {@code PLAN-BW-055}'s own adopted interpretation keeps {@code player} at the head
     * of the placement cycle for the whole Defend sequence, not just this initial choice. BW11's
     * Fortified Position emits the same event from Regrouping Step 8, right after its own {@link
     * EventCardExecuted}, pushing the frame above the {@code Frame.RegroupingFrame} instead.
     */
    record DefendOrderBegan(PlayerId player, PlanetId planet, int areaIndex) implements Event {
    }

    /**
     * {@code DEF-BW-040}/{@code PLAN-BW-055} (BW6): {@code player} closes out the open {@code
     * Frame.DefendFrame}'s Move Units sub-step — one bundled fact, since {@code
     * Command.PassDefendMoveUnits} always produces all three together with no independent
     * producer: mints {@code token} in the frame's own {@code planet}/{@code areaIndex}, pops
     * {@code Frame.DefendFrame} back to the enclosing {@code Frame.PlanningFrame}, marks
     * {@code player} on that frame's {@code usedDefendOrderThisPhase} roster ({@code DEF-BW-050}),
     * and consumes his turn at the head of its {@code pending} schedule, as {@link
     * engine.event.Event.OrderPlaced} does ({@code PLAN-BW-055}: a Defend order counts as one of his
     * four placements). A Fortified Position Defend order (BW11) pops back to the {@code
     * Frame.RegroupingFrame} instead, with no roster to mark or turn to consume; the Step 8 turn-close follows as separate events.
     * The Planning turn-advance tail (whether this closes the round) is a separate, later event in
     * the same {@code Decided} list — mirroring {@link engine.event.Event.OrderPlaced}'s own split
     * from {@link ExecutionPhaseBegan}/{@link PlanningPhaseCloseChoicesOpened} — since a Defend
     * order's own three facts here are genuinely one atomic act, but "was this the round's last
     * placement" is a wholly separate judgment {@code decide} makes about the surrounding schedule.
     */
    record GuardTokenPlaced(PlayerId player, GuardTokenId token, PlanetId planet, int areaIndex) implements Event {
    }

    /**
     * {@code BTL-BW-035}/{@code DEF-BW-060} (BW6, Step 2): {@code player} discards {@code token},
     * removing it from {@code GameState.guardTokens()}, and installs {@code bonus} (always {@code
     * new Ability.GrantsBattleWideBonus(0, 2)}) onto the open {@code Frame.BattleFrame
     * .battleWideBonus} for {@code side} — the Defend order's own start-of-battle analogue of
     * {@link BattleWideBonusGranted}, bundled the same "always produced together, no independent
     * producer" way that event's own discard-plus-grant pair already is. Deliberately a distinct
     * event rather than reusing {@code BattleWideBonusGranted} verbatim: that event's {@code
     * EventCardId card} field has no analogue here (a guard token is a board token, not a card).
     */
    record GuardTokenDiscardedForHealthBonus(
            PlayerId player, BattleSide side, GuardTokenId token, Ability.GrantsBattleWideBonus bonus)
            implements Event {
    }

    /**
     * {@code DEF-BW-070} (BW6, Regrouping Step 1): {@code owner} no longer controls {@code token}'s
     * own area (the same {@code RegroupingQuery.hasEnemyUnitInArea} reading Step 1 already uses to
     * judge an unguarded base/installation) once this round's battles have settled, so it is
     * discarded — removed from {@code GameState.guardTokens()}, no board effect otherwise.
     */
    record GuardTokenDiscarded(PlayerId owner, GuardTokenId token) implements Event {
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code RuleId.MOB_BG_060}/{@code RuleId.BTL_BG_020}: {@code
     * Command.PassMobilizeStep} found {@code attacker}'s units coexisting with {@code defender}'s
     * in {@code areaIndex} of {@code planet} at the close of Move Units — Step 1 of the nine-step
     * battle sequence, the attacker's order token coming off his stack and into the contested
     * area. Pushes {@code Frame.BattleFrame(BattleStep.PLACE_ORDER_TOKEN, order, planet,
     * areaIndex, attacker, defender)} above the open {@code Frame.MobilizeFrame} — the frame's
     * mere presence on the stack <em>is</em> the token's presence in the contested area; {@code
     * BTL-BG-320} removing it later is exactly this frame popping, so no separate field tracks the
     * token's location.
     */
    record OrderTokenPlacedInBattle(OrderId order, PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender)
            implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_010}: a battle step with no further content of its own opens —
     * mirrors {@code Event.BuildStepAdvanced}/{@code RegroupingStepAdvanced} exactly. Every step
     * transition within a battle folds through this one event, whether or not the newly-open step
     * carries content of its own beyond opening (e.g. {@link BattleStep#START_OF_BATTLE_ABILITIES}
     * is entirely optional and can auto-skip with nothing further).
     */
    record BattleStepAdvanced(BattleStep step) implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RuleId.BTL_BG_330}/{@code RuleId.RCH_BG_080} (Step
     * 3): {@code player} draws Combat cards off the top of his draw pile into {@code hand} — three
     * for the attacker, one for the defender, three instead for a Protoss defender ({@code
     * BTL-BG-330}'s Shields racial ability). {@code combatCardDrawPile}/{@code discardPile} carry
     * the post-draw remainder of both piles verbatim; a pile that runs out mid-draw is reshuffled
     * from {@code discardPile} first ({@code RCH-BG-080}), so both fields may differ from a naive
     * "removed N cards off the top" projection. {@code rng} is the generator advanced past
     * whatever shuffling a reshuffle needed — unchanged from the generator {@code decide} started
     * with when no reshuffle was needed, still installed via {@code Event#rngAfter} either way, the
     * same "always carries the current generator" shape {@code Event.StartingHandDrawn} already
     * established, just sometimes a no-op fold. {@code BattleDecider} threads one shared {@code
     * Rng} from the attacker's draw to the defender's, mirroring {@code StartingHandDrawn}'s own
     * player-to-player threading. Not public: {@code hand}/{@code combatCardDrawPile} are redacted
     * to {@code player}-only visibility, same as {@code StartingHandDrawn}; {@code discardPile}
     * stays verbatim for every viewer, being face-up and physically public ({@code BTL-BG-230}).
     */
    record CombatCardsDrawn(
            PlayerId player, PSet<CardId> hand, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, Rng rng)
            implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * {@code RuleId.BTL_BG_260}…{@code 290} (Step 9): {@code order}'s open {@code
     * Frame.BattleFrame} has classified {@code outcome} from both sides' surviving units in the
     * contested area, once Step 7's skirmishes (and Step 8's auto-skipped splash damage) are done.
     * A genuine no-op fold ({@code Applier} installs nothing — the classification rides on the
     * event purely for a client's benefit, docs/architecture.md §3.1's event-expressiveness bar);
     * {@code BattleDecider} itself acts on {@code outcome} in the very same {@code decide} call
     * that produced it, deciding whether a retreat is owed.
     */
    record BattleOutcomeDetermined(OrderId order, BattleOutcome outcome) implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290} (Step 9): {@code order}'s open
     * {@code Frame.BattleFrame} now awaits {@code side}'s own {@code Command.Retreat}, covering
     * exactly {@code requiredCount} of his own units currently in the contested area — {@code
     * BTL-BG-290}'s full mandatory retreat, or {@code BTL-BG-260}'s narrower excess-only one.
     * Fired only when at least one legal retreat destination exists for {@code side}; when none
     * does, {@code BattleDecider} destroys the required units directly instead ({@code
     * RuleId.BTL_BG_310}'s "no eligible area" clause) and this event never fires.
     */
    record RetreatPending(OrderId order, BattleSide side, int requiredCount) implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310} (Step 9): {@code side} has {@code
     * requiredCount} units too many in the contested area and cannot retreat them, so {@code
     * order}'s open {@code Frame.BattleFrame} now awaits his {@code Command.DestroyExcessUnits}.
     * Fired when the defender's Retreat Event card leaves the attacker over the area's unit limit,
     * or when an excess retreat has no eligible area. Never fired when his units there are all
     * alike: there is nothing to choose, so the excess is destroyed directly.
     */
    record ExcessUnitLossPending(OrderId order, BattleSide side, int requiredCount) implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_320} (Step 9 close-out): pops the {@code Frame.BattleFrame}
     * {@link OrderTokenPlacedInBattle} pushed — the order token leaves the contested area and the
     * battle is over. Fired either immediately after {@link BattleOutcomeDetermined} (no retreat
     * owed, or the "no eligible area" forced-destruction cascade already resolved it) or later,
     * once {@code Command.Retreat} resolves a genuine {@link RetreatPending} obligation.
     */
    record BattleConcluded(OrderId order, PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender)
            implements Event {
    }

    /**
     * {@code RuleId.INST_BW_050} (Step 9 close-out, BW9.15's Infest Command Center): {@code
     * order}'s open {@code Frame.BattleFrame} now awaits {@code holder}'s own {@code
     * Command.UseInfestCommandCenterSwap}/{@code DeclineInfestCommandCenterSwap} — his own {@code
     * Ability.OffersEndOfBattleInstallationSwap} grant fired because a surviving Queen, an
     * opposing Terran base, and an unspent component slot all held true in the contested area once
     * Step 9's own outcome/retreat (if any) settled. Fired instead of {@link BattleConcluded} —
     * the battle stays open until this resolves.
     */
    record InstallationSwapOfferAwaited(OrderId order, BattleSide holder) implements Event {
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): {@code holder}'s own {@link InstallationSwapOfferAwaited}
     * pause is settled — a bare event means declined (nothing else changes), the same "bare event
     * means declined" shape {@code RechargeChoiceResolved} already uses; an accepted offer additionally carries {@link BaseDestroyed} and {@link
     * InstallationSwapUsed} in the very same {@code decide} call. Unlike that sibling's own
     * "resolved" fold, this one must clear {@code Frame.BattleFrame.pending} itself — Step 9 close-out
     * has no later terminal event that would otherwise do it, the same reasoning {@code
     * Event.StartOfBattleForcedDestroyResolved}'s own Javadoc already gives for Step 2's identical
     * shape.
     */
    record InstallationSwapOfferResolved(OrderId order, BattleSide holder) implements Event {
    }

    /**
     * {@code RuleId.INST_BW_050}/{@code RuleId.UNIT_BG_050} (BW9.15): {@code player}'s new {@code
     * installation} token is placed in {@code areaIndex} of {@code planet} — fired alongside {@link
     * BaseDestroyed} and {@link InstallationSwapOfferResolved} only when {@code
     * Command.UseInfestCommandCenterSwap} is accepted. Deliberately its own event rather than a
     * reuse of {@code Event.InstallationPlaced}: that event's own fold is Setup-specific (it also
     * clears {@code Frame.SetupFrame.pendingInstallationDecision}, a shape this battle-time swap
     * doesn't have — {@link InstallationSwapOfferResolved} already owns clearing this decision's own
     * pending field), so a shared event would force one fold to guess which frame it's running
     * under.
     */
    record InstallationSwapUsed(PlayerId player, InstallationId installation, PlanetId planet, int areaIndex)
            implements Event {
    }

    /**
     * {@code RuleId.CBT_BG_040} (Step 4): {@code order}'s open {@code Frame.BattleFrame}
     * gains a new front-line pairing, {@code attackerUnit} against {@code defenderUnit} — {@code
     * Applier} appends a fresh {@code Skirmish(attackerUnit, defenderUnit)} to {@code
     * skirmishes}, the same mechanical "wherever the next slot is" append {@code Event.OrderPlaced}
     * already does for its own stack (docs/architecture.md §3.1: no rule judgment, just installing
     * what {@code decide} already validated).
     */
    record SkirmishPaired(OrderId order, UnitId attackerUnit, UnitId defenderUnit) implements Event {
    }

    /**
     * {@code RuleId.CBT_BG_040} (Step 4): {@code order}'s open {@code Frame.BattleFrame}
     * loses the pairing at {@code skirmishIndex} — {@code decide} already validated the index;
     * {@code Applier} only ever removes it (skirmishes are addressed positionally, so later
     * indices shift down).
     */
    record SkirmishUnpaired(OrderId order, int skirmishIndex) implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_060} (Step 5): {@code order}'s open {@code Frame.BattleFrame}
     * now awaits {@code side}'s support assignment — fired once when Step 5 opens ({@code side ==
     * ATTACKER}, from {@code Command.ConfirmArrangement}) and once more when the attacker confirms
     * his own assignment ({@code side == DEFENDER}, from {@code Command.ConfirmSupport}). Kept
     * separate from {@link BattleStepAdvanced} rather than folded into it: unlike every step
     * transition so far, this side flip has a second, genuinely independent producer — the
     * attacker's own {@code Command.ConfirmSupport} — that fires with no step change at all
     * (CLAUDE.md's event-granularity convention: split on real evidence of a second producer,
     * which this is).
     */
    record BattleSideAwaited(OrderId order, BattleSide side) implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2, Observers/Scanner Sweep): {@code side}'s controller
     * grants whole-battle Detector to all his own units, paying {@code payment} (empty for a free
     * ability like Scanner Sweep, whose own cost is {@link PlayAreaTechnologyReturnedToDeck}
     * instead) — {@code decide} already classified the legal per-card resource outcome, the same
     * shape every ordinary construction event ({@code Event.WorkersBuilt} et al.) already carries;
     * {@code Applier} folds {@code payment} via {@code ResourcePaymentApplier.applyResourcePayment}
     * and adds {@code side} to {@code Frame.BattleFrame.battleWideDetector}. {@code tokensSpent}
     * ({@code RuleId.RES_BW_105}): see {@link WorkersBuilt}.
     */
    record BattleWideDetectorGranted(
            OrderId order, BattleSide side, Map<ResourceCardId, CardPayment> payment,
            Map<ResourceType, Integer> tokensSpent)
            implements Event {
    }

    /**
     * {@code KEY-BG-130} (Scanner Sweep): {@code player}'s own owned play-area technology
     * {@code card} leaves his {@code Player.playAreaTechnologies} and returns to his Technology
     * deck — the cost Scanner Sweep's own printed ability names for triggering {@link
     * BattleWideDetectorGranted}, distinct from {@code RuleId.KEY_BG_120}'s Combat-card return,
     * which fires from {@code Event.SkirmishResolved}'s own discard flow instead.
     */
    record PlayAreaTechnologyReturnedToDeck(PlayerId player, CardId card) implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_030} (Consume): {@code player} destroys a worker from his Worker
     * Pool ({@code WorkerPool.available}) as part of Consume's own printed cost — the one way a
     * worker is destroyed outside ordinary resource payment.
     */
    record WorkerDestroyed(PlayerId player) implements Event {
    }

    /**
     * {@code RuleId.KEY_BG_290} (Terran Combat 17/18, reinforcement): {@code player} moves one
     * worker from his {@code WorkerPool.available} to {@code WorkerPool.unavailable}, resolved
     * once at the end of {@code order}'s skirmish {@code skirmishIndex}'s Destroy Units step
     * (alongside Scourge/Nuke Extra Casualties). Only ever emitted when {@code decide} already
     * confirmed a worker was actually available — the card's own "if able" clause is judged there,
     * not left implicit in {@code apply}.
     */
    record WorkerMovedToUnavailablePool(PlayerId player, OrderId order, int skirmishIndex) implements Event {
    }

    /**
     * (Step 2): {@code player}'s own {@code card} — currently {@code
     * EventCardLocation.InPlayArea} — moves to {@code EventCardLocation.Discarded} as the printed
     * cost of using its start-of-battle ability ({@code Command.UseEventCardStartOfBattleAbility}/
     * {@code UseRetreatEventCard}) — kept separate from the effect it pays for ({@link
     * BattleWideBonusGranted}/{@link CardPlayConstraintImposed}, or Retreat's own battle-cancellation
     * events), the same "cost event, then effect event" split {@link
     * PlayAreaTechnologyReturnedToDeck} already gives Scanner Sweep.
     */
    record EventCardDiscardedFromPlayArea(PlayerId player, EventCardId card) implements Event {
    }

    /**
     * (Step 2, Flawless Defense/Attack Plan): {@code side}'s controller gains {@code
     * card}'s own printed flat attack/health bonus in every skirmish for the rest of the battle —
     * {@code Applier} folds this onto {@code Frame.BattleFrame.battleWideBonus}, the same
     * whole-battle-grant shape {@link BattleWideDetectorGranted} already gives Observers, but keyed
     * by the actual bonus granted rather than a bare marker (two different Event cards grant two
     * different bonuses, unlike Detector's single always-the-same grant).
     */
    record BattleWideBonusGranted(OrderId order, BattleSide side, EventCardId card, Ability.GrantsBattleWideBonus bonus)
            implements Event {
    }

    /**
     * {@code HERO-BW-030} (Jim Raynor): {@code side}'s controller gains {@code bonus}'s own flat
     * attack/health, in every skirmish for the rest of the battle, from {@code hero}'s own printed
     * start-of-battle clause. Emitted automatically by {@code BattleDecider#battleInitEvents} the
     * instant the battle opens, not by a player command (gap-fix, see {@code
     * docs/plans/gap-fix-raynor-automatic-bonus-plan.md}) — Raynor's own printed text carries no
     * optionality, unlike Zeratul's. {@code Applier} folds this onto {@code Frame.BattleFrame
     * .heroBattleWideBonus}, kept deliberately disjoint from {@link BattleWideBonusGranted}'s own
     * {@code battleWideBonus} (and from {@link GuardTokenDiscardedForHealthBonus}'s own {@code
     * guardTokenHealthBonus}) so all three combine additively rather than overwriting one another. A
     * distinct event rather than reusing either of those verbatim, the same reason {@link
     * GuardTokenDiscardedForHealthBonus}'s own Javadoc already gives for its own split from {@link
     * BattleWideBonusGranted}: neither existing event's own identity field ({@code EventCardId}/
     * {@code GuardTokenId}) has an analogue here (a hero is a unit, not a card or a board token).
     */
    record HeroBattleWideBonusGranted(OrderId order, BattleSide side, UnitId hero, Ability.GrantsBattleWideBonus bonus)
            implements Event {
    }

    /**
     * (Step 2, Advanced Reconnaissance): {@code constrainedSide}'s controller — the card
     * user's own opponent — must place every one of his own Combat cards in Step 6 first, and
     * face-up, for the rest of the battle. {@code Applier} installs {@code constrainedSide} onto
     * {@code Frame.BattleFrame.mustPlayCardsFirstFaceUp}, read back when Step 6 opens ({@code
     * BattleDecider}'s own Step 5→6 transition) and by every Step 6 card-placement event's own
     * {@code faceUp} field.
     */
    record CardPlayConstraintImposed(OrderId order, BattleSide constrainedSide, EventCardId card) implements Event {
    }

    /**
     * {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090} (Step 5): {@code order}'s open
     * {@code Frame.BattleFrame} gains a new supporting-unit assignment — {@code supportingUnit}
     * joins the skirmish at {@code skirmishIndex}'s {@code Skirmish.supportingUnits}.
     */
    record SupportAssigned(OrderId order, UnitId supportingUnit, int skirmishIndex) implements Event {
    }

    /**
     * {@code RuleId.CBT_BG_090} (Step 5): {@code order}'s open {@code Frame.BattleFrame}
     * loses {@code supportingUnit}'s assignment from the skirmish at {@code skirmishIndex} —
     * {@code decide} already located which skirmish currently holds it (docs/architecture.md §3.1:
     * a fact {@code decide} computes, not one {@code Applier} searches for), the same "decide finds
     * it, the event names it, apply only ever installs it" shape every other command-driven removal
     * in this engine already follows.
     */
    record SupportUnassigned(OrderId order, UnitId supportingUnit, int skirmishIndex) implements Event {
    }

    /**
     * {@code RuleId.MOD_BW_120}/{@code RuleId.BTL_BW_065} (Step 5, Brood War): {@code order}'s open
     * {@code Frame.BattleFrame} swaps two of its defender's own units, between skirmishes or within one — {@code
     * unitA} (found by {@code decide} sitting at {@code skirmishIndexA}, front-line if {@code
     * frontLineA} else supporting) and {@code unitB} (symmetric, at {@code skirmishIndexB}/{@code
     * frontLineB}) trade positions: {@code unitB} takes over {@code unitA}'s old skirmish/role and
     * vice versa. Expressive enough for a client to redraw both skirmishes' rosters directly —
     * {@code Applier} only ever installs the two positions named here, doing no target-eligibility
     * or role lookup of its own (docs/architecture.md §3.1). Fully public: unlike a Combat card's
     * own placement, which side holds which unit front-line/support is never hidden information.
     */
    record DefensiveModuleUnitsSwapped(
            OrderId order, PlayerId player, UnitId unitA, int skirmishIndexA, boolean frontLineA, UnitId unitB,
            int skirmishIndexB, boolean frontLineB) implements Event {
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070} (Step 6): {@code player} — whose
     * hand loses {@code card} — places it as {@code side}'s own mandatory standard card in the
     * skirmish at {@code skirmishIndex}. {@code order}'s open {@code Frame.BattleFrame} is always
     * the attacker's own Mobilize order, regardless of which side acted (mirrors every other Step
     * 4–6 event); {@code player}/{@code side} are both carried because {@code Applier} needs
     * {@code side} to pick {@code Skirmish.attackerCards}/{@code defenderCards} and {@code
     * EventRedactor} needs {@code player} to judge visibility, and neither can be derived from the
     * other without re-deriving a fact {@code decide} already computed (docs/architecture.md §3.1).
     * Not public: opaque to every viewer but {@code player} himself until {@code BTL-BG-150}
     * reveals it — Step 6's first genuinely hidden battle fact. {@code faceUp} (Advanced
     * Reconnaissance) is {@code decide}'s own computed fact — {@code true} whenever {@code
     * side} is the open {@code Frame.BattleFrame.mustPlayCardsFirstFaceUp} — overriding the ordinary
     * hidden treatment below for every viewer, not just {@code player}.
     */
    record StandardCardPlaced(
            OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId card, boolean faceUp)
            implements Event {
    }

    /**
     * {@code RuleId.CBT_BG_130} (Step 6): {@code player} places {@code card}, a {@code
     * CardDef.CombatCard.Reinforcement}, alongside {@code side}'s own standard card in the skirmish
     * at {@code skirmishIndex} — always from hand ({@code BTL-BG-080} never lets a reinforcement
     * come from the deck). Same hidden treatment as {@link StandardCardPlaced}, including {@code
     * faceUp}.
     */
    record ReinforcementCardPlaced(
            OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId card, boolean faceUp)
            implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_070} (Step 6): {@code player} pulls {@code card} back out of
     * {@code slot} of the skirmish at {@code skirmishIndex}'s own {@code side} card placement, into
     * his hand — {@code decide} already located the card there (docs/architecture.md §3.1's "decide
     * computes the fact, the event carries it"). Same hidden treatment as {@link
     * StandardCardPlaced} while it was placed; returning to hand is simply a private zone regaining
     * a card that was never exposed to begin with.
     */
    record CombatCardUnplaced(
            OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CombatCardSlot slot, CardId card)
            implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_080} (Step 6): the standard {@code card} that {@code side} played from
     * the deck into the skirmish at {@code skirmishIndex} goes back on top of {@code player}'s
     * Combat deck. {@code player} is the deck owner, as in {@link CombatCardPlacedFromDeck}.
     * Nobody has seen {@code card}, so it is hidden from every viewer.
     */
    record CombatCardReturnedToDeck(
            OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId card)
            implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120} (Step 6): {@code player} plays
     * {@code standardCard} — the first standard card drawn off the top of his own Combat deck,
     * after {@code BTL-BG-120}'s singleton-reinforcement cascade discarded zero or more
     * reinforcement cards along the way — as {@code side}'s own mandatory standard card in the
     * skirmish at {@code skirmishIndex}. {@code combatCardDrawPile}/{@code discardPile} carry the
     * post-cascade remainder of both piles verbatim (any discarded reinforcements already folded
     * in), mirroring {@link CombatCardsDrawn}'s own "whole draw-plus-reshuffle outcome in one
     * event" shape rather than one event per cascade iteration — nothing else ever needs to observe
     * an intermediate cascade step (CLAUDE.md's event-granularity convention). {@code rng} is the
     * generator advanced past whatever {@code RCH-BG-080} reshuffling the cascade needed, unchanged
     * if none was needed. Unlike {@link StandardCardPlaced}, {@code standardCard} is hidden from
     * every viewer, including {@code player} himself, until {@code faceUp}/{@code BTL-BG-150}'s
     * reveal: {@code BTL-BG-080}'s deck-play is a blind draw ("face-down, unseen") the player never
     * saw, not a card he knowingly chose from his own hand. {@code discardPile} stays verbatim for
     * every viewer, being face-up and physically public ({@code BTL-BG-230}) — any cascaded
     * reinforcement lands there openly, exactly as {@code CombatCardsDrawn.discardPile} already
     * does. {@code faceUp} is {@link StandardCardPlaced}'s own computed fact, carried here
     * identically.
     *
     * <p>{@code player} is the deck's owner: for a mind-controlled front-line unit its original owner
     * ({@code RuleId.KEY_BW_260}). {@code fromHand}: neither of his piles had a standard card left, so
     * {@code standardCard} was picked at random from his hand.
     */
    record CombatCardPlacedFromDeck(
            OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId standardCard,
            PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, Rng rng, boolean faceUp, boolean fromHand)
            implements Event {

        /** From the deck itself. */
        public CombatCardPlacedFromDeck(
                OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId standardCard,
                PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, Rng rng, boolean faceUp) {
            this(order, player, side, skirmishIndex, standardCard, combatCardDrawPile, discardPile, rng, faceUp, false);
        }

        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * (Adaptive Strategy) {@code Command.UseAdaptiveStrategy}'s own "draw 2, look at them"
     * half: {@code player}, holding {@code card} as his active Adaptive Strategy card, draws
     * {@code candidateA}/{@code candidateB} — two standard Combat cards, each surfaced via the same
     * singleton reinforcement-skip cascade {@link CombatCardPlacedFromDeck} already uses, run twice
     * in a row — into {@code Frame.BattleFrame.pendingAdaptiveDraw}, awaiting {@link
     * AdaptiveStrategyCardChosen}. Neither candidate is placed in the skirmish yet. Unlike {@link
     * CombatCardPlacedFromDeck}'s own {@code standardCard} (hidden even from its own drawer — a
     * blind draw), both candidates here survive redaction for {@code player}: Adaptive Strategy's
     * own printed text is "you may draw 2, **look at them**, and choose 1" — an explicit,
     * card-specific exception to the blind-draw default, not the same rule. {@code discardPile}
     * (every reinforcement skipped along the way) stays verbatim for every viewer, being face-up
     * and physically public.
     */
    record AdaptiveStrategyCardsDrawn(
            OrderId order, PlayerId player, BattleSide side, int skirmishIndex, EventCardId card,
            CardId candidateA, CardId candidateB, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile, Rng rng)
            implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }

    /**
     * (Adaptive Strategy) {@code Command.ChooseAdaptiveStrategyCard}'s own "choose 1 to play
     * and 1 to discard" half: {@code player} places {@code chosen} — one of {@link
     * AdaptiveStrategyCardsDrawn}'s own two candidates — into the skirmish at {@code
     * skirmishIndex}, and the other candidate ({@code decide} computes which, so {@code Applier}
     * needs no re-derivation) moves to his discard pile, clearing {@code
     * Frame.BattleFrame.pendingAdaptiveDraw}. {@code chosen} gets {@link StandardCardPlaced}'s own
     * hidden/faceUp treatment, not {@link CombatCardPlacedFromDeck}'s blind-draw one — {@code
     * player} already saw both candidates via {@link AdaptiveStrategyCardsDrawn}, so this is a
     * knowing choice, same as a hand-played card.
     */
    record AdaptiveStrategyCardChosen(
            OrderId order, PlayerId player, BattleSide side, int skirmishIndex, CardId chosen, CardId discarded,
            boolean faceUp)
            implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_150} (Step 7 sub-step a, D4/F4/BW9.9 correction): {@code order}'s open
     * {@code Frame.BattleFrame} flips the skirmish at {@code skirmishIndex}'s own placed cards
     * face-up — sub-step (a) alone, split out from {@link SkirmishCardsRevealed}'s own
     * sub-step-(a)+(b) bundle. Emitted only when an {@code AbilityTiming#ON_CARDS_REVEALED}-timed
     * {@code Ability.ForcesOpponentToDestroyMatchingUnit} trigger (Feedback) is about to pause the
     * skirmish before sub-step (b) can compute final values ({@code
     * SkirmishPipeline.Stage#PRE_VALUE_FORCED_DESTROY}): per {@code
     * RuleId.BTL_BG_210}, a card with no printed (italicized) timing resolves during sub-step (b),
     * i.e. *after* cards are shown, not before — the plan's own original "before {@code
     * SkirmishCardsRevealed}" design retracted a not-yet-computed value rather than a published one,
     * but skipped showing the client what was actually played first. Every other skirmish still
     * gets sub-steps (a)/(b) bundled into one {@link SkirmishCardsRevealed}, since nothing
     * downstream needs the bare identity fact on its own. Not redacted, the same {@code
     * RuleId.BTL_BG_150} "both players simultaneously flip... face-up" reasoning {@link
     * SkirmishCardsRevealed} itself already carries — {@code standard} is never absent by Step 7
     * ({@code BTL-BG-070} mandates one); {@code reinforcement} is genuinely optional.
     */
    record CombatCardsFlipped(
            OrderId order, int skirmishIndex, CardId attackerStandard, Optional<CardId> attackerReinforcement,
            CardId defenderStandard, Optional<CardId> defenderReinforcement) implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_150}/{@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}/{@code
     * RuleId.BTL_BG_180} (Step 7 sub-steps a/b): {@code order}'s open {@code
     * Frame.BattleFrame} flips the skirmish at {@code skirmishIndex} face-up and freezes both
     * sides' final combat values in the same instant ({@code RuleId.BTL_BG_190}: this is the only
     * point icon-matching is checked). Unlike every card-placement event, this is not
     * redacted — {@code RuleId.BTL_BG_150}'s "both players simultaneously flip... face-up" makes
     * the skirmish's cards public to every viewer from this event forward, the mirror image of
     * {@code StandardCardPlaced}'s own hidden treatment. See {@link SideResult}. When {@link
     * CombatCardsFlipped} already fired for this skirmish (D4/F4, BW9.9), this event still carries
     * both sides' card identities again — a harmless, already-public repeat — since {@code
     * SideResult} itself is the one shape every consumer of "this skirmish's revealed cards" reads.
     */
    record SkirmishCardsRevealed(OrderId order, int skirmishIndex, SideResult attacker, SideResult defender)
            implements Event {

        /**
         * One side's own sub-steps (a)/(b) outcome. {@code reinforcement}/{@code
         * reinforcementEligible} are {@code RuleId.BTL_BG_090}/{@code RuleId.BTL_BG_100}: present
         * only if a reinforcement was placed, eligible per its own icon match against {@code
         * frontLine}/supporting units (folded into {@code Event.SkirmishResolved}'s own discard
         * either way; an ineligible reinforcement's abilities simply don't contribute). {@code
         * majorUsed} answers both {@code RuleId.BTL_BG_170}'s major/minor selector and {@code
         * RuleId.BTL_BG_180}'s ability applicability gate — the same icon match decides both.
         * {@code finalAttack}/{@code finalHealth} are {@code RuleId.BTL_BG_160}'s full sum: term
         * (1) (major or minor, per {@code majorUsed}), term (4) ({@code RuleId.GVF_BG_060}'s gated
         * support total), and terms (2)/(3) (every active {@code Ability.Gain}/capability/support
         * modifier {@link engine.effect.ValuePipeline#compute} applies).
         */
        public record SideResult(
                CardId standard, Optional<CardId> reinforcement, boolean reinforcementEligible, boolean majorUsed,
                int finalAttack, int finalHealth) {
        }
    }

    /**
     * {@code RuleId.GVF_BG_040} (Step 7 sub-step c): {@code order}'s open {@code
     * Frame.BattleFrame} still awaits a target choice for the skirmish at {@code skirmishIndex} —
     * fired once when {@code Command.ResolveSkirmish} finds one or both sides need {@code
     * Command.ChooseSkirmishTarget} (sufficient strength, but the front-line unit can't target the
     * opposing front-line unit, only one or more of its present supporting units), and again if a
     * side's own choice still leaves the other side pending — or, empty, once the last choice is in
     * but the skirmish parks on something else before resolving (a cloak withdrawal the chosen
     * target opened, rulesEngine#52), so the pending record stops offering the discharged choice.
     * Mirrors {@link BattleSideAwaited}'s
     * own "computed fact carried on the event" shape, scoped to one skirmish rather than the whole
     * step.
     */
    record SkirmishTargetChoiceAwaited(OrderId order, int skirmishIndex, PSet<BattleSide> awaiting)
            implements Event {
    }

    /**
     * {@code RuleId.BTL_BG_130}/{@code RuleId.BTL_BG_230} (Step 7 sub-step c): the skirmish
     * at {@code skirmishIndex} is fully resolved — every destruction {@code RuleId.GVF_BG_030}/
     * {@code RuleId.GVF_BG_040}/{@code RuleId.GVF_BG_050} produced has already been emitted as its own {@link
     * engine.event.Event.UnitDestroyed}; this event is only the discard-and-close tail: {@code
     * Applier} moves both sides' own placed cards (standard plus any reinforcement, eligible or
     * not) to their owner's discard pile — except {@code returnedToTechnologyDeck} ({@code
     * RuleId.KEY_BG_120}: Increased Carrier/Reaver Capacity, Nuke), which files into the owner's
     * Technology deck instead — and clears the skirmish's own {@code Skirmish.CardPlacement} back
     * to empty — the same "cards leave the skirmish once used" fact {@code
     * engine.query.BattleQuery.isSkirmishResolved} then reads back to know this skirmish is done,
     * rather than a second stored flag (see {@code Frame.BattleFrame.resolvingSkirmish}, which
     * {@code Applier} clears entirely — every facet at once — the instant this event folds). {@code
     * decide} already classified each placed card via its own printed abilities
     * ({@code engine.reduce.decider.SkirmishResolutionDecider.cardsReturningToTechnologyDeck}); {@code Applier}
     * only ever installs the split it's told.
     *
     * <p>{@code triggeredSplash} ({@code BTL-BG-230}'s own exception): standard/reinforcement
     * cards from <em>this</em> skirmish whose {@code Ability.Splash} just triggered ({@code
     * KEY-BG-150}/{@code KEY-BG-160}) — excluded from both the ordinary discard fold above and
     * {@code returnedToTechnologyDeck} (a triggered card's own eventual fate, discard pile or
     * Technology deck, is decided later, at {@code BTL-BG-240}'s own Step 8 resolution) and instead
     * appended to the open {@code Frame.BattleFrame.triggeredSplash} accumulator.
     *
     * <p>{@code RuleId.KEY_BW_270} Recharge (BW8.5) is deliberately <em>not</em> a field here: a
     * recharged card leaves its skirmish's own {@code Skirmish.CardPlacement} earlier, via {@code
     * Event.CardRecharged}'s own fold, before this event ever fires — so by the time {@code
     * Applier} folds this event, that card is no longer among the cards it discards at all. See
     * {@code Event.RechargeChoiceAwaited}/{@code RechargeChoiceResolved}/{@code CardRecharged}.
     */
    record SkirmishResolved(
            OrderId order, int skirmishIndex, PSet<CardId> returnedToTechnologyDeck,
            PVector<TriggeredSplash> triggeredSplash)
            implements Event {

        /** No splash triggered. */
        public SkirmishResolved(OrderId order, int skirmishIndex, PSet<CardId> returnedToTechnologyDeck) {
            this(order, skirmishIndex, returnedToTechnologyDeck, TreePVector.empty());
        }

        /** No card returns to the Technology deck, no splash triggered. */
        public SkirmishResolved(OrderId order, int skirmishIndex) {
            this(order, skirmishIndex, HashTreePSet.empty(), TreePVector.empty());
        }
    }

    /**
     * {@code RuleId.KEY_BW_270} (Recharge, BW8.5, Step 7): {@code side}'s own {@code card} (in
     * {@code slot}) would otherwise be discarded, and {@code grantingTechnology} — one of {@code
     * side}'s own controller's play-area Technologies — has an active, not-yet-depleted {@code
     * Ability.GrantsRecharge} matching {@code slot}; his controller now owes {@code
     * Command.UseRecharge}/{@code DeclineRecharge}. The printed rule's own "may" is a genuine
     * choice, not automatic: {@code GrantsRecharge} is usable only once per Action Phase, so
     * recharging <em>this</em> card forecloses recharging a possibly more valuable one discarded
     * later the same phase — declining costs nothing and simply lets this card discard normally.
     */
    record RechargeChoiceAwaited(
            OrderId order, int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card,
            CardId grantingTechnology)
            implements Event {
    }

    /**
     * {@code RuleId.KEY_BW_270}: {@code side}'s own Recharge choice ({@code Event
     * .RechargeChoiceAwaited}) is settled — a bare event means declined (the card simply discards
     * normally once {@code Event.SkirmishResolved} folds); an accepted choice also emits {@code
     * Event.CardRecharged}. Declining has no state effect of its own to carry.
     */
    record RechargeChoiceResolved(OrderId order, int skirmishIndex, BattleSide side) implements Event {
    }

    /**
     * {@code RuleId.KEY_BW_270}: {@code card} (in {@code slot}, {@code side}'s own placement)
     * returns to its owner's hand instead of his discard pile — {@code Applier} removes it from the
     * skirmish's own {@code Skirmish.CardPlacement} (so {@code Event.SkirmishResolved}'s later
     * discard fold never sees it), adds it to the owner's hand, and marks {@code
     * grantingTechnology}'s own depletion token on {@code Frame.ExecutionFrame
     * .rechargeDepletedThisPhase} for the rest of this Action Phase.
     */
    record CardRecharged(
            OrderId order, int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card,
            CardId grantingTechnology)
            implements Event {
    }

    /**
     * {@code RuleId.KEY_BG_050}/{@code RuleId.KEY_BG_060} **Cancel** (Step 7 sub-step a): the
     * open {@code Frame.BattleFrame}'s skirmish at {@code skirmishIndex} has {@code card}, {@code
     * side}'s own {@code slot}, canceled by the opposing side's own Cancel ability — sent directly
     * to {@code side}'s owner's discard pile and cleared back to empty, its effects ignored ({@code
     * KEY-BG-050}). Not redacted: {@code BTL-BG-150}'s "flip face-up" reveal is what makes a Cancel
     * ability's own target visible in the first place, so by the moment this fires every card in the
     * skirmish is already public, the same "public again past the reveal moment" treatment {@code
     * Event.SkirmishCardsRevealed} itself gets.
     */
    record CombatCardCanceled(OrderId order, int skirmishIndex, BattleSide side, CombatCardSlot slot, CardId card)
            implements Event {
    }

    /**
     * {@code RuleId.KEY_BG_050} (Step 7 sub-step a): the open {@code Frame.BattleFrame}'s
     * skirmish at {@code skirmishIndex} now awaits a replacement standard card from every side named
     * in {@code awaiting} — each must submit {@code Command.PlaceStandardCard}/{@code
     * PlaceCombatCardFromDeck} before this skirmish's Step 7 resolution can continue. Mirrors {@link
     * SkirmishTargetChoiceAwaited}'s own shape exactly, for a different mid-skirmish pause.
     */
    record CancelReplacementAwaited(OrderId order, int skirmishIndex, PSet<BattleSide> awaiting) implements Event {
    }

    /**
     * {@code RuleId.KEY_BG_050} (Step 7 sub-step a): {@code side}'s own replacement standard
     * card for the skirmish at {@code skirmishIndex} is in — {@code decide} already confirmed it
     * against the open {@code Frame.BattleFrame.pending}'s own {@code awaitingCancelReplacement}
     * before emitting {@link Event.StandardCardPlaced}/{@link Event.CombatCardPlacedFromDeck}
     * alongside this one; {@code Applier} only ever narrows {@code awaitingCancelReplacement} by
     * {@code side} (the skirmish's own other facets, if any, may still be outstanding — only {@link
     * SkirmishResolved} clears {@code pending} entirely), never re-derives whether the match holds
     * itself (docs/architecture.md §3.1).
     */
    record CancelReplacementFulfilled(OrderId order, int skirmishIndex, BattleSide side) implements Event {
    }

    /**
     * {@code BTL-BG-210} (Step 7's own end-of-Destroy-Units-step timing): the open {@code
     * Frame.BattleFrame}'s skirmish at {@code skirmishIndex} has triggered a forced-casualty ability
     * (Spawn Broodling) owned by {@code abilityOwner}'s own placed card — the opposing side owes
     * {@code Command.ChooseEndOfDestroyUnitsCasualty}. Mirrors {@link SkirmishTargetChoiceAwaited}'s
     * own shape, for a later, separate trigger than {@code GVF-BG-040}'s.
     *
     * <p>{@code abilityIndex} is the position of the triggering ability within {@code
     * abilityOwner}'s own currently-active end-of-Destroy-Units list, so resolution resumes at the
     * ability <em>after</em> it rather than skipping the rest of that side's — see {@code
     * engine.state.PendingBattleDecision.AbilityPause}.
     */
    record EndOfDestroyUnitsCasualtyAwaited(
            OrderId order, int skirmishIndex, BattleSide abilityOwner, int abilityIndex) implements Event {
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage, {@code BTL-BW-205}): {@code triggered.side()}'s
     * front-line unit in the skirmish at {@code triggered.skirmishIndex()} survived that skirmish's
     * Destroy Units step with an active Collateral Damage grant whose own conditions hold, so the
     * trigger is appended to the open {@code Frame.BattleFrame.triggeredCollateralDamage}. Nothing
     * is chosen yet: per {@code docs/reference/Ambiguous_rules_HQ_revised.pdf} ("Collateral Damage
     * Timing"), the owner's choice waits until every skirmish of the battle has resolved — see
     * {@link CollateralDamageResolved}. Emitted the moment the skirmish's own abilities run (like
     * {@link ExtraCasualtiesScheduled}) so it survives a later pause within that same skirmish.
     */
    record CollateralDamageTriggered(OrderId order, TriggeredCollateralDamage triggered)
            implements Event {
    }

    /**
     * {@code RuleId.KEY_BW_240} (end of the Resolve Skirmishes step): {@code resolved} — the open
     * {@code Frame.BattleFrame.triggeredCollateralDamage} entry {@code decide} determined comes next
     * ({@code engine.query.BattleQuery.nextCollateralDamageEntry}: the attacker's before the
     * defender's, {@code BTL-BG-220}) — is settled and removed from that queue. When its owner chose
     * via {@code Command.ChooseCollateralDamageTarget}, {@code decide} emitted the destruction
     * ({@link BaseDestroyed}, {@link InstallationDestroyed} or {@link WorkersDestroyedOnResourceCard})
     * just before it; a bare {@code CollateralDamageResolved} means the trigger fizzled — its front
     * line did not survive the whole step, or no enemy base, installation or worker was left in the
     * area to destroy.
     */
    record CollateralDamageResolved(OrderId order, TriggeredCollateralDamage resolved)
            implements Event {
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage's "destroy all enemy workers" branch): every
     * one of {@code player}'s own workers currently assigned to {@code card} is destroyed —
     * removed from {@code WorkerPool.working()} without moving anywhere, the same "not returned to
     * any pool" shape {@code RuleId.REGR_BG_060}'s {@link ResourceCardLost} already gives a lost
     * Resource card's own workers, but without touching {@code card}'s own ownership (unlike
     * {@link ResourceCardLost}, {@code card} stays with its current owner — only the workers on it
     * are gone).
     */
    record WorkersDestroyedOnResourceCard(PlayerId player, ResourceCardId.AreaResourceCardId card)
            implements Event {
    }

    /**
     * F13 (docs/brood-war-plan.md §6, BW8.6, {@code BTL-BG-210} timing): the open {@code
     * Frame.BattleFrame}'s skirmish at {@code skirmishIndex} has triggered {@code
     * abilityOwner}'s own {@code Ability.ForcesOpponentToDestroyMatchingUnit} grant — the opposing
     * side owes {@code Command.ChooseForcedDestroyTarget}. Mirrors {@link
     * EndOfDestroyUnitsCasualtyAwaited}'s own shape — including its {@code abilityIndex} — but its
     * own candidate set spans every one of the opposing side's own units in the contested area, not
     * just this skirmish.
     *
     * <p>This is the <em>end-of-Destroy-Units</em> timing only. The same keyword's {@code
     * AbilityTiming#ON_CARDS_REVEALED} trigger (Feedback) has its own {@link
     * PreValueForcedDestroyChoiceAwaited}, because the two park the pipeline at different stages and
     * resume differently — sharing one event forced the decider to re-derive which timing it was
     * looking at, and it got that wrong for a side holding one of each.
     */
    record ForcedDestroyChoiceAwaited(OrderId order, int skirmishIndex, BattleSide abilityOwner, int abilityIndex)
            implements Event {
    }

    /**
     * D4/F4 (BW9.9, {@code RuleId.BTL_BG_210} — Feedback): as {@link ForcedDestroyChoiceAwaited},
     * but for the {@code AbilityTiming#ON_CARDS_REVEALED} timing that resolves <em>before</em>
     * sub-step (b) computes final values, so resolution resumes into the still-unrevealed skirmish
     * rather than into the end-of-Destroy-Units step. Preceded by {@link CombatCardsFlipped} on the
     * first such pause in a skirmish, so the client sees what was played before being asked to
     * destroy a unit.
     */
    record PreValueForcedDestroyChoiceAwaited(
            OrderId order, int skirmishIndex, BattleSide abilityOwner, int abilityIndex) implements Event {
    }

    /**
     * D4 (BW9.9, {@code RuleId.BTL_BG_030} Step 2 — Charon Boosters/Leg Enhancements): the open
     * {@code Frame.BattleFrame}'s Step 2 has triggered {@code abilityOwner}'s own {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} grant — the opposing side owes {@code
     * Command.ChooseStartOfBattleForcedDestroyTarget}. Mirrors {@link ForcedDestroyChoiceAwaited}'s
     * own shape, minus {@code skirmishIndex}: Step 2 precedes any skirmish. {@code heroSource}
     * (BW10.4, D4/HERO-BW-030) names the granting hero when the trigger came from {@code
     * Command.UseHeroStartOfBattleAbility} (Zeratul) rather than an owned Technology card — empty
     * for the original tech-card path. Needed because a Tassadar player can legally own both
     * Zeratul and a matching Protoss Technology (Leg Enhancements) at once, so recomputing the
     * triggering ability from {@code abilityOwner} alone (as {@code
     * BattleAbilityDecider#startOfBattleForcedDestroyAbility} already does for the tech path) would
     * be ambiguous without this field to pick the right source.
     */
    record StartOfBattleForcedDestroyChoiceAwaited(OrderId order, BattleSide abilityOwner, Optional<UnitId> heroSource)
            implements Event {
    }

    /**
     * D4 (BW9.9, {@code RuleId.BTL_BG_030} Step 2): {@link StartOfBattleForcedDestroyChoiceAwaited}'s
     * own pause closes once {@code Command.ChooseStartOfBattleForcedDestroyTarget} resolves — a
     * dedicated event for the pending-clear alone, distinct from the destruction itself ({@link
     * UnitDestroyed}, still the generic event every other consumer of "a unit died" reads), mirroring
     * {@link CancelReplacementFulfilled}'s own split between "the pause is over" and "here is the
     * actual state change."
     */
    record StartOfBattleForcedDestroyResolved(OrderId order) implements Event {
    }

    /**
     * {@code RuleId.KEY_BW_260} (Mind Control, {@code BTL-BW-205}): {@code unit} — the opposing
     * front-line unit relative to the ability's own owner — is stolen by {@code newController}.
     * {@code Applier} sets {@code Unit.mindControlledBy} to {@code Optional.of(newController)};
     * every other fact about {@code unit} (its permanent {@code id.owner()}, its location) is
     * unchanged. Docs/brood-war-plan.md §3 Decision D5: {@code engine.query.UnitQuery#controllerOf}
     * is the one place every control-flavored rule reads this field back.
     */
    record UnitMindControlled(UnitId unit, PlayerId newController) implements Event {
    }

    /**
     * {@code RuleId.KEY_BG_020} (Cloaking): the open {@code Frame.BattleFrame}'s skirmish at
     * {@code skirmishIndex} would have destroyed {@code side}'s own {@code unit}, but {@code unit}
     * is cloaked and undetected — {@code side}'s controller now owes {@code Command.
     * WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal} before this skirmish's resolution can
     * continue. Mirrors {@link SkirmishTargetChoiceAwaited}'s own shape, for a later, independent
     * pause than {@code GVF-BG-040}'s.
     */
    record CloakWithdrawalAwaited(
            OrderId order, int skirmishIndex, BattleSide side, UnitId unit,
            Optional<PendingBattleDecision.AbilityPause> ability) implements Event {

        /** {@code unit} would be destroyed by the opposing front-line unit's own attack. */
        public CloakWithdrawalAwaited(OrderId order, int skirmishIndex, BattleSide side, UnitId unit) {
            this(order, skirmishIndex, side, unit, Optional.empty());
        }
    }

    /**
     * {@code RuleId.KEY_BG_020} (Cloaking): {@code side}'s own withdraw-or-stay decision for
     * the skirmish at {@code skirmishIndex} is resolved — {@code decide} already emitted {@code
     * Event.UnitMoved} alongside this one if he chose to withdraw, or {@code Event.UnitDestroyed}
     * if he declined. {@code Applier} only
     * ever narrows {@code Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} by
     * {@code side} — mirrors {@link CancelReplacementFulfilled}'s own shape exactly.
     */
    record CloakWithdrawalResolved(OrderId order, int skirmishIndex, BattleSide side) implements Event {
    }

    /**
     * {@code RuleId.KEY_BG_030} (Cloaking): {@code side}'s own cloaked, undetected {@code unit} has
     * no area to withdraw to, so it is destroyed instead — the {@link UnitDestroyed} that follows
     * carries the destruction, this one only says why no choice was offered. {@code Applier} folds
     * nothing.
     */
    record CloakWithdrawalImpossible(OrderId order, int skirmishIndex, BattleSide side, UnitId unit) implements Event {
    }

    /**
     * {@code RuleId.KEY_BG_150}/{@code RuleId.KEY_BG_220}: {@code side} destroyed — or, per
     * {@code KEY-BG-220}, attempted to destroy via a cloaked unit's own withdraw-or-stay decision —
     * at least one opposing unit in the skirmish at {@code skirmishIndex}'s own Destroy Units step.
     * Recorded independent of {@link UnitDestroyed}/{@link CloakWithdrawalAwaited} (which already
     * carry the physical consequence) purely so {@code engine.reduce.decider.BattleDecider}'s own
     * end-of-skirmish splash-trigger evaluation ({@code Ability.Splash}) can answer "did this side
     * destroy an opposing unit" correctly even when the mechanism was a cloak withdrawal
     * that leaves no other footprint in {@code GameState} — see {@code engine.state.Skirmish.
     * splashTriggeredBy}'s own Javadoc.
     */
    record SplashTriggerCredited(OrderId order, int skirmishIndex, BattleSide side) implements Event {
    }

    /**
     * {@code BTL-BG-210} (Nuke's own end-of-Destroy-Units timing): {@code side}'s own front
     * line survived this skirmish, so his opponent must destroy {@code count} additional units at
     * Step 8 — {@code count} unrestricted, cardless {@code engine.state.TriggeredSplash.
     * ExtraCasualty(side)} entries are appended to the open {@code Frame.BattleFrame.triggeredSplash}
     * immediately (rather than folded into {@link Event.SkirmishResolved}'s own batch, the ordinary
     * splash-trigger treatment): unlike an ordinary {@code Ability.Splash} card, Nuke's own trigger
     * is fully known the moment its own side's abilities are processed, and emitting it right away
     * — not a local accumulator — is what survives a possible {@code Command.
     * ChooseEndOfDestroyUnitsCasualty} pause on a later side within the very same skirmish (a
     * cross-command scenario real card data can produce: Nuke on one side, Spawn Broodling on the
     * other).
     */
    record ExtraCasualtiesScheduled(OrderId order, BattleSide side, int count) implements Event {
    }

    /**
     * {@code RuleId.KEY_BG_190}/{@code RuleId.KEY_BG_200}/{@code RuleId.KEY_BG_210}/{@code
     * RuleId.BTL_BG_240} (Step 8): {@code resolved} — the open {@code
     * Frame.BattleFrame.triggeredSplash} entry {@code decide} determined comes next ({@code
     * engine.query.BattleQuery.nextSplashEntry}'s own ordering) — is resolved and removed from that
     * accumulator. {@code decide} already emitted a preceding {@link UnitDestroyed} when the
     * affected player had at least one eligible surviving unit to destroy; a bare {@code
     * SplashCasualtyResolved} with no accompanying destruction means none remained ({@code
     * KEY-BG-200}'s own "as many as possible" — this entry is still consumed either way). {@code
     * returnedToTechnologyDeck} — {@code decide}'s own classification of {@link
     * engine.state.TriggeredSplash.CardTriggered}'s own card via its printed {@code Ability.
     * ReturnsToTechnologyDeck} (Increased Reaver Capacity) — tells {@code Applier} which pile the
     * card goes to ({@code KEY-BG-210}); meaningless (and always {@code false}) for {@code
     * engine.state.TriggeredSplash.ExtraCasualty}, which names no card at all.
     */
    record SplashCasualtyResolved(OrderId order, TriggeredSplash resolved, boolean returnedToTechnologyDeck)
            implements Event {
    }

    /**
     * ({@code LEAD-BW-050}, BW11: Subtle Influence, Deathblow) {@code player}'s just-resolved
     * one-time Stage III {@code card} waits for a later phase: {@code Applier} records {@code effect}
     * under {@code card} on {@code Player.armedLeadershipCards}. Fully public — the card itself was
     * just revealed to everyone, and so is the planet it chose.
     */
    record LeadershipCardArmed(PlayerId player, LeadershipCardId card, ArmedLeadershipEffect effect)
            implements Event {
    }

    /**
     * ({@code LEAD-BW-050}, BW11) the phase every listed armed card was waiting for has just ended
     * — emitted by {@code decide} right after the {@link ExecutionPhaseBegan} that closes a Planning
     * Phase ({@code NEXT_PLANNING_PHASE} entries) or the {@link RegroupingPhaseBegan} that closes an
     * Action Phase ({@code NEXT_ACTION_PHASE} entries). {@code Applier} removes each listed card from
     * its player's {@code Player.armedLeadershipCards}. Fully public.
     */
    record ArmedLeadershipCardsExpired(PMap<PlayerId, PSet<LeadershipCardId>> expired) implements Event {
    }

    /**
     * ({@code LEAD-BW-050}, BW11: Deathblow) the revealed {@code order}'s owner chose to execute it
     * "as if it were a special (gold) {@code asType} order" under his armed {@code card} —
     * emitted by {@code decide} ahead of the {@code asType} branch's own start event, exactly where
     * {@link StarOrderTreatedAsSpecial} sits for a Star order, and folded the same way: {@code
     * Applier} sets {@code Frame.ExecutionFrame.starTreatedAsSpecial}, which {@code
     * engine.query.SpecialOrderQuery#executesAsSpecial} reads for the rest of this execution and
     * which keeps the token out of the Special Order Pool when it returns ("then place it back in
     * your pile of unused order tokens"). Fully public, like every execution-time choice.
     */
    record OrderExecutedAsSpecialByLeadershipCard(OrderId order, LeadershipCardId card, OrderType asType)
            implements Event {
    }

    /**
     * ({@code LEAD-BW-050}, BW11: Teeming Spawn) the token-less Build order a Leadership card
     * opened above the {@code Frame.RegroupingFrame} passed its last reachable sub-step. {@code
     * Applier} pops the matching {@code Frame.BuildFrame}; no order token exists to return, so this
     * stands in for {@link OrderReturned}. {@code decide} follows it with {@link WorkersRetrieved}
     * for the card's own "then take all of your workers ... into your Worker Pool". Fully public.
     */
    record LeadershipBuildOrderFinished(OrderId order) implements Event {
    }

    /**
     * (Inspiring Leadership, BW11, {@code LEAD-BW-050}) {@code player} executed {@code eventCard}
     * to execute {@code card}, one of his own unused Stage II Leadership cards. {@code Applier} adds
     * {@code card} to {@code Player.chosenLeadershipCards} and, when {@code keptInPlayArea} ({@code
     * engine.catalog.LeadershipCardDef#keepInPlayArea}, a catalog fact {@code decide} resolves), to
     * {@code Player.leadershipCardsInPlayArea} — the same fold {@link LeadershipCardsRevealed}
     * applies to a chosen card, so the card's ongoing effects read it from the same place. The
     * card's own effect follows as further events in the same command. Fully public, like the
     * Event card that triggered it.
     */
    record UnusedLeadershipCardExecuted(
            PlayerId player, EventCardId eventCard, LeadershipCardId card, boolean keptInPlayArea)
            implements Event {
    }

    /**
     * {@code RuleId.VAR_BW_160}/{@code RuleId.VAR_BG_060}: {@code player} was dealt {@code faction}
     * at random instead of choosing it. {@code Applier} seats him exactly as {@link FactionChosen}
     * does and installs {@code rng}, stripped on the way out like every other event's. Fully public.
     */
    record FactionDealt(PlayerId player, Faction faction, Rng rng) implements Event {
    }

    /**
     * {@code RuleId.VAR_BW_180}: every player has placed his two planets, so {@code planets}, the
     * tiles still in hand, go back to the box. Fully public, as drawn planets always are.
     */
    record UnplacedPlanetsReturned(PSet<PlanetId> planets) implements Event {
    }

    /**
     * {@code RuleId.VAR_BW_170}: {@code order}'s owner executes it and gives its token up for the
     * rest of the game. Leads the events {@code Command.ExecuteOrder} would have produced. {@code
     * Applier} counts the token as lost and marks the open {@code Frame.ExecutionFrame} so that the
     * order's own {@link OrderReturned} keeps it out of the Special Order Pool. Fully public.
     */
    record SpecialOrderTokenRemoved(OrderId order) implements Event {
    }

    /**
     * {@code RuleId.VAR_BG_030}: the Event deck ran out, so the discarded Stage III cards, shuffled,
     * form {@code deck}. {@code Applier} takes them out of the discard pile. Clients see only how
     * many cards the new deck holds.
     */
    record EventDeckRebuilt(PVector<EventCardId> deck, Rng rng) implements Event {
    }

    /**
     * {@code RuleId.VAR_BW_200}: {@code player} would have gained {@code amount} conquest points and
     * is owed that many resource tokens of his choice instead ({@code Command.TakeOwedResourceTokens},
     * {@code Frame.RegroupingFrame.owedResourceTokens}). Fully public.
     */
    record ResourceTokensOwed(PlayerId player, int amount) implements Event {
    }

    /** {@code RuleId.VAR_BW_200}: {@code player} took everything {@link ResourceTokensOwed} owed him. Fully public. */
    record OwedResourceTokensTaken(PlayerId player, Map<ResourceType, Integer> tokens) implements Event {
    }

    /**
     * {@code RuleId.WIN_BG_100}: {@code player} is out of the game while pieces of his are still in it,
     * so they leave it. Either he gave up ({@link PlayerForfeited}), or he lost his last base in
     * Survival ({@code RuleId.VAR_BW_200}), or his last units are held on a Leadership card ({@code
     * RuleId.WIN_BG_090}); in the last two cases {@code bases} is empty. Fully public.
     */
    record EliminatedPlayerPiecesRemoved(
            PlayerId player, PSet<UnitId> units, PSet<InstallationId> installations, PSet<TransportId> transports,
            PSet<GuardTokenId> guardTokens, PSet<BaseId> bases) implements Event {
    }

    /** {@code player} gave up. He can't win any more ({@code RuleId.WIN_BG_100}). Fully public. */
    record PlayerForfeited(PlayerId player) implements Event {
    }

    /**
     * {@code RuleId.VAR_BG_150}: {@code player} may undo the move whose events follow. Always the first
     * event of its command, because it keeps the game as it is before them. Fully public.
     */
    record UndoPointSet(PlayerId player) implements Event {
    }

    /** {@code RuleId.VAR_BG_150}: with the move whose events follow, no earlier one can be undone. Fully public. */
    record UndoPointsCleared() implements Event {
    }

    /** {@code RuleId.VAR_BG_150}: {@code player} undid his last move: the game is as it was before it. Fully public. */
    record MoveUndone(PlayerId player) implements Event {
    }

    /**
     * {@code RuleId.VAR_BG_160}: {@code player} chooses his faction after everybody else ({@code last}),
     * or in seating order again. Fully public.
     */
    record FactionChoiceMoved(PlayerId player, boolean last) implements Event {
    }

    /**
     * {@code RuleId.WIN_BG_100}: {@code player}, eliminated in the middle of a Planning Phase, places
     * no more orders and makes no more choices in it. Fully public.
     */
    record PlanningTurnsDropped(PlayerId player) implements Event {
    }

    /**
     * {@code RuleId.SCEN_BW_040}: with every faction chosen, the players sit down in the scenario's
     * play order, and the first of them starts.
     */
    record PlayersSeated(PVector<PlayerId> turnOrder, PlayerId firstPlayer) implements Event {
    }

    /**
     * {@code RuleId.SCEN_BW_570}: the orders the Overmind nobody plays has to execute next, one to a
     * planet, take the place of any he has left. The first of them open his turn: an {@code
     * ExecutionFrame} of his own above the frame it comes before.
     */
    record OvermindOrdersPlaced(PlayerId overmind, PMap<PlanetId, OrderId> orders) implements Event {
    }

    /** {@code RuleId.SCEN_BW_570}: the Overmind has executed his orders, and the Planning Phase goes on. */
    record OvermindTurnEnded(PlayerId overmind) implements Event {
    }

    /** {@code RuleId.SCEN_BW_100}: what the players place at the start of the scenario, in this order. */
    record StartingForcesListed(PVector<Frame.PendingStartingForce> forces) implements Event {
    }

    /**
     * {@code RuleId.SCEN_BW_080}: {@code item} is now at {@code place} — set out by the scenario,
     * picked up by a unit, or left behind where its carrier was destroyed.
     */
    record ScenarioItemPlaced(ScenarioItem item, ScenarioItemPlace place) implements Event {
    }

    /** {@code RuleId.SCEN_BW_400}: what {@code player}'s Faction Sheet shows at the start, where a scenario changes it. */
    record StartingUpgradesGranted(
            PlayerId player, PMap<BuildingType, Integer> buildingLevels, PMap<ModuleType, Integer> moduleCounts)
            implements Event {
    }

    /**
     * {@code RuleId.SCEN_BW_410}: {@code cards} lie face down before {@code player} for a later Play
     * Event Cards step, chosen just now or shown to him this round and not played.
     */
    record EventCardsSetAside(PlayerId player, PSet<EventCardId> cards) implements Event {
    }

    /**
     * {@code RuleId.SCEN_BW_440}: {@code card} is in {@code player}'s hand for the gas in {@code
     * payments} and {@code tokensSpent}. {@code combatCardDrawPile} and {@code discardPile} are his
     * piles without it, the draw pile shuffled if it lay there.
     */
    record BunkerRepaired(
            OrderId order, PlayerId player, CardId card, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent, PVector<CardId> combatCardDrawPile, PSet<CardId> discardPile,
            Rng rng) implements Event {
        @Override
        public Optional<Rng> rngAfter() {
            return Optional.of(rng);
        }
    }
}
