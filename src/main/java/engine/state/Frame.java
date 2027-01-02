package engine.state;

import engine.catalog.Ability;
import engine.catalog.InstallationDefId;
import engine.catalog.ScenarioForce;
import java.io.Serializable;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The flow machine's continuation (docs/architecture.md §5): {@code Flow.stack()}'s head is the
 * frame currently being resolved.
 */
public sealed interface Frame extends Serializable {

    /**
     * {@code SET-BG-*}/{@code GAL-BG-*}'s monotonic ten-step cursor: {@code step} starts at
     * {@link SetupStep#DETERMINE_FIRST_PLAYER} and only ever advances forward ({@code
     * Event.SetupStepAdvanced}), never back. The first frame any game's flow stack holds, pushed
     * directly by {@code GameState.newGame}'s bootstrap factory rather than a {@code decide}-side
     * phase-transition event. No {@code player} field: several steps are nobody's individual
     * turn, and the steps that are a turn cycle derive whose turn it is from {@code
     * Flow.turnOrder}/{@code Flow.firstPlayer} plus who has already acted, never a stored cursor
     * here.
     *
     * <p>{@code pendingBaseDecision} ({@code GAL-BG-030}/{@code 040}/{@code 080}): present only
     * while {@link SetupStep#PLACE_PLANETS_ROUND_1}/{@link SetupStep#PLACE_PLANETS_ROUND_2} are
     * mid-turn — the instant a player's {@code Command.PlacePlanet} resolves and he has no base
     * yet, this names him and the planet he just placed, blocking every other player's own {@code
     * Command.PlacePlanet} until he resolves it via {@code Command.PlaceBase}/{@code
     * Command.DeclineBasePlacement}. Stored (not just the planet) because a placed {@code Planet}
     * carries no owner once {@code Event.PlanetPlaced} clears {@code inPlayerHand} — only {@code
     * Base} ownership persists. Empty at every other step.
     *
     * <p>{@code pendingZAxisRoutePlacement} ({@code GAL-BG-090}…{@code 120}): a genuine stored
     * queue, unlike the rest of this frame's "always derived" cursors — {@code GAL-BG-120}'s
     * forced bounce ("not enough slots for both ends → the route returns to the box, neither end
     * placed") leaves no footprint to derive "already attempted" from otherwise. Populated with
     * {@code engine.query.RoundQuery#seatingOrder} when {@link SetupStep#PLACE_Z_AXIS_ROUTES}
     * begins ({@code Event.ZAxisRoutePlacementBegan}), with the head removed after each player's
     * own attempt, successful or bounced alike. Empty at every other step.
     *
     * <p>{@code choosingFactionLast} ({@code VAR-BG-160}): who chooses his faction after everybody
     * else. The engine doesn't know which players are AIs; whoever hosts the game says so.
     */
    record SetupFrame(
            SetupStep step, Optional<PendingBaseDecision> pendingBaseDecision,
            PVector<PlayerId> pendingZAxisRoutePlacement,
            Optional<PendingLeadershipChoice> pendingLeadershipChoice,
            Optional<PendingInstallationDecision> pendingInstallationDecision,
            PVector<PendingStartingForce> pendingStartingForces,
            PSet<PlayerId> choosingFactionLast) implements Frame {

        /** {@code choosingFactionLast} starts empty, and stays so without {@code Variant.AI_FACTIONS_LAST}. */
        public SetupFrame(SetupStep step, Optional<PendingBaseDecision> pendingBaseDecision,
                PVector<PlayerId> pendingZAxisRoutePlacement,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                Optional<PendingInstallationDecision> pendingInstallationDecision,
                PVector<PendingStartingForce> pendingStartingForces) {
            this(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice,
                    pendingInstallationDecision, pendingStartingForces, HashTreePSet.empty());
        }

        /** {@code pendingStartingForces} starts empty, and stays so outside scenarios. */
        public SetupFrame(SetupStep step, Optional<PendingBaseDecision> pendingBaseDecision,
                PVector<PlayerId> pendingZAxisRoutePlacement,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                Optional<PendingInstallationDecision> pendingInstallationDecision) {
            this(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice,
                    pendingInstallationDecision, TreePVector.empty());
        }

        public SetupFrame(SetupStep step) {
            this(step, Optional.empty(), TreePVector.empty(), Optional.empty(), Optional.empty());
        }

        public SetupFrame(SetupStep step, Optional<PendingBaseDecision> pendingBaseDecision) {
            this(step, pendingBaseDecision, TreePVector.empty(), Optional.empty(), Optional.empty());
        }

        public SetupFrame(SetupStep step, Optional<PendingBaseDecision> pendingBaseDecision,
                PVector<PlayerId> pendingZAxisRoutePlacement) {
            this(step, pendingBaseDecision, pendingZAxisRoutePlacement, Optional.empty(), Optional.empty());
        }

        public SetupFrame(SetupStep step, Optional<PendingBaseDecision> pendingBaseDecision,
                PVector<PlayerId> pendingZAxisRoutePlacement, Optional<PendingLeadershipChoice> pendingLeadershipChoice) {
            this(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice, Optional.empty());
        }

        /** {@code this} with {@code pendingLeadershipChoice} replaced — every other field carried over verbatim. */
        public SetupFrame withPendingLeadershipChoice(Optional<PendingLeadershipChoice> pendingLeadershipChoice) {
            return new SetupFrame(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice,
                    pendingInstallationDecision, pendingStartingForces, choosingFactionLast);
        }

        /**
         * {@code this} with {@code pendingInstallationDecision} replaced (The Overmind, Warp Gate,
         * BW4.4) — every other field carried over verbatim.
         */
        public SetupFrame withPendingInstallationDecision(
                Optional<PendingInstallationDecision> pendingInstallationDecision) {
            return new SetupFrame(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice,
                    pendingInstallationDecision, pendingStartingForces, choosingFactionLast);
        }

        /** {@code this} at {@code step} — every other field carried over verbatim. */
        public SetupFrame withStep(SetupStep step) {
            return new SetupFrame(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice,
                    pendingInstallationDecision, pendingStartingForces, choosingFactionLast);
        }

        /** {@code this} with {@code pendingBaseDecision} replaced — every other field carried over verbatim. */
        public SetupFrame withPendingBaseDecision(Optional<PendingBaseDecision> pendingBaseDecision) {
            return new SetupFrame(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice,
                    pendingInstallationDecision, pendingStartingForces, choosingFactionLast);
        }

        /** {@code this} with {@code pendingZAxisRoutePlacement} replaced — every other field carried over verbatim. */
        public SetupFrame withPendingZAxisRoutePlacement(PVector<PlayerId> pendingZAxisRoutePlacement) {
            return new SetupFrame(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice,
                    pendingInstallationDecision, pendingStartingForces, choosingFactionLast);
        }

        /** {@code this} with {@code pendingStartingForces} replaced — every other field carried over verbatim. */
        public SetupFrame withPendingStartingForces(PVector<PendingStartingForce> pendingStartingForces) {
            return new SetupFrame(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice,
                    pendingInstallationDecision, pendingStartingForces, choosingFactionLast);
        }

        /** {@code this} with {@code choosingFactionLast} replaced — every other field carried over verbatim. */
        public SetupFrame withChoosingFactionLast(PSet<PlayerId> choosingFactionLast) {
            return new SetupFrame(step, pendingBaseDecision, pendingZAxisRoutePlacement, pendingLeadershipChoice,
                    pendingInstallationDecision, pendingStartingForces, choosingFactionLast);
        }

        private Object writeReplace() {
            return new SerialProxy(
                    step, pendingBaseDecision.orElse(null), pendingZAxisRoutePlacement,
                    pendingLeadershipChoice.orElse(null), pendingInstallationDecision.orElse(null),
                    pendingStartingForces, choosingFactionLast);
        }

        private record SerialProxy(
                SetupStep step, PendingBaseDecision pendingBaseDecision, PVector<PlayerId> pendingZAxisRoutePlacement,
                PendingLeadershipChoice pendingLeadershipChoice, PendingInstallationDecision pendingInstallationDecision,
                PVector<PendingStartingForce> pendingStartingForces, PSet<PlayerId> choosingFactionLast) implements Serializable {
            private Object readResolve() {
                return new SetupFrame(step, Optional.ofNullable(pendingBaseDecision), pendingZAxisRoutePlacement,
                        Optional.ofNullable(pendingLeadershipChoice), Optional.ofNullable(pendingInstallationDecision),
                        pendingStartingForces, choosingFactionLast);
            }
        }
    }

    /**
     * {@code SCEN-BW-100}: pieces {@code player} still has to place, the first of {@code
     * SetupFrame.pendingStartingForces} now. {@code workers} join his pool with them.
     */
    record PendingStartingForce(PlayerId player, ScenarioForce force, int workers) implements Serializable {
    }

    /**
     * {@code GAL-BG-030}/{@code 040}/{@code 080}: {@code player} placed {@code planet} and has
     * not yet resolved whether to found his (optional in round 1; mandatory by round 2 if he
     * still has none) base there — see {@code SetupFrame.pendingBaseDecision}.
     */
    record PendingBaseDecision(PlayerId player, PlanetId planet) implements Serializable {
    }

    /**
     * {@code INST-BW-010}…{@code 050} (BW4.4): {@code player} just finished placing his starting
     * forces and must place his {@code installation} token (The Overmind, Warp Gate) in any
     * friendly area before Setup can proceed to the next player's own starting-forces turn — the
     * installation analogue of {@link PendingBaseDecision}, minus any optional/decline branch,
     * since neither printed card's own placement text carries a "may."
     */
    record PendingInstallationDecision(PlayerId player, InstallationDefId installation) implements Serializable {
    }

    /**
     * (BW11, Scorched Earth Policy, {@code LEAD-BW-050}) {@code player}'s own {@code card} just
     * resolved and still owes {@code remaining} free unit placements — each drained one at a time by
     * {@code Command.PlaceFreeLeadershipUnit}, and cleared outright once {@code remaining} hits zero
     * or no legal placement is left ({@code Event.FreeUnitPlacementEnded}).
     */
    record PendingFreeUnitPlacement(PlayerId player, LeadershipCardId card, int remaining) implements Serializable {
    }

    /**
     * (BW11, Psi-Disruptor) the card's two-stage resolution, held on {@code
     * RegroupingFrame.pendingPsiDisruptor}: first its holder chooses the planet ({@link
     * ChoosingPlanet}), then each opponent with units there retreats in turn ({@link Retreating},
     * {@code retreatQueue}'s head is the player who must act now, seating order from the first
     * player).
     */
    sealed interface PendingPsiDisruptor extends Serializable {

        PlayerId player();

        LeadershipCardId card();

        /** Awaiting {@code Command.ChoosePsiDisruptorPlanet} from the card's own holder. */
        record ChoosingPlanet(PlayerId player, LeadershipCardId card) implements PendingPsiDisruptor {
        }

        /** Awaiting {@code Command.RetreatFromPsiDisruptor} from {@code retreatQueue.get(0)}. */
        record Retreating(PlayerId player, LeadershipCardId card, PlanetId planet, PVector<PlayerId> retreatQueue)
                implements PendingPsiDisruptor {
        }
    }

    /**
     * {@code PLAN-BG-020}'s flat, repeating cycle of whose turn is next.
     *
     * <p>{@code pendingPreemptiveActionChoices} (Preemptive Action): the seating-order roster of
     * players holding an active Preemptive Action card the instant this round's Planning Phase
     * opened. Ordinary {@code Command.PlaceOrder} placement is gated behind this roster being
     * empty ({@code PlanningDecider.decidePlaceOrder}), so a holder's own {@code
     * Command.UsePreemptiveAction}/{@code DeclinePreemptiveAction} must resolve first. Empty for
     * every game with no such card in play.
     *
     * <p>{@code pendingUnexpectedActionChoices} (Unexpected Action): the mirror-image roster,
     * populated instead the instant {@code pending} empties out (the round's last ordinary
     * placement) rather than at phase-open. {@code PlanningDecider.decidePlaceOrder} opens {@code
     * Event.ExecutionPhaseBegan} immediately if it's empty, or pauses on {@code
     * Event.PlanningPhaseCloseChoicesOpened} otherwise; {@code Command.UseUnexpectedAction}/{@code
     * DeclineUnexpectedAction} each open {@code Event.ExecutionPhaseBegan} once removing their own
     * player leaves the roster empty.
     *
     * <p>{@code usedDefendOrderThisPhase} ({@code DEF-BW-050}, BW6): the players who have already
     * resolved their one Defend order this Planning Phase — a genuine per-phase tally with no other
     * home, since a Defend order never becomes a {@code state.orders()} entry the way {@code
     * PLAN-BG-015}'s ordinary per-type counts are derived (Decision D7: it never sits in an order
     * stack). Always empty for a base-game game. Cleared implicitly every round: {@code
     * RegroupingDecider}'s Step 10 always constructs a fresh {@code PlanningFrame} via the shorter
     * constructors below.
     *
     * <p>{@code pendingOrderStackRotationChoices} (Khala Devotee, BW10.13): the seating-order
     * roster of players keeping Khala Devotee in their play area, opened by {@code
     * Event.OrderStackRotationChoicesOpened} at the very end of the Planning Phase, after every
     * ordinary placement <em>and</em> after {@code pendingUnexpectedActionChoices} has drained, so
     * the rotation sees the round's final stacks. {@code Command.RotateOrderStack}/{@code
     * DeclineOrderStackRotation} each open {@code Event.ExecutionPhaseBegan} once removing their own
     * player leaves the roster empty. Always empty for a base-game game.
     *
     * <p>{@code doubleOrderPlacers} (The Will Of The Conclave, BW11): the players who "may place 2
     * orders each time [they] would normally place 1 order" this Planning Phase. {@code
     * RegroupingDecider}'s Step 10 already doubled each of their own entries in {@code pending}
     * (each pair adjacent), so this set only tells {@code
     * StageThreeLeadershipDecider.decideDeclineBonusOrderPlacement} which players may skip the
     * second, optional entry of a pair. Always empty outside the one Planning Phase that follows
     * that card's reveal.
     */
    record PlanningFrame(
            PVector<PlayerId> pending,
            PSet<PlayerId> pendingPreemptiveActionChoices,
            PSet<PlayerId> pendingUnexpectedActionChoices,
            PSet<PlayerId> usedDefendOrderThisPhase,
            PSet<PlayerId> pendingOrderStackRotationChoices,
            PSet<PlayerId> doubleOrderPlacers) implements Frame {

        /** Every roster starts empty. */
        public PlanningFrame(PVector<PlayerId> pending) {
            this(pending, HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty());
        }

        /** {@code pendingUnexpectedActionChoices}/{@code usedDefendOrderThisPhase} start empty. */
        public PlanningFrame(PVector<PlayerId> pending, PSet<PlayerId> pendingPreemptiveActionChoices) {
            this(pending, pendingPreemptiveActionChoices, HashTreePSet.empty(), HashTreePSet.empty());
        }

        /** {@code pendingOrderStackRotationChoices} starts empty (BW10.13's pre-existing four-field shape). */
        public PlanningFrame(
                PVector<PlayerId> pending,
                PSet<PlayerId> pendingPreemptiveActionChoices,
                PSet<PlayerId> pendingUnexpectedActionChoices,
                PSet<PlayerId> usedDefendOrderThisPhase) {
            this(pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices, usedDefendOrderThisPhase,
                    HashTreePSet.empty());
        }

        /** {@code doubleOrderPlacers} starts empty (the pre-BW11 five-field shape). */
        public PlanningFrame(
                PVector<PlayerId> pending,
                PSet<PlayerId> pendingPreemptiveActionChoices,
                PSet<PlayerId> pendingUnexpectedActionChoices,
                PSet<PlayerId> usedDefendOrderThisPhase,
                PSet<PlayerId> pendingOrderStackRotationChoices) {
            this(pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices, usedDefendOrderThisPhase,
                    pendingOrderStackRotationChoices, HashTreePSet.empty());
        }

        /** {@code this} with {@code pending} replaced — every other field carried over verbatim. */
        public PlanningFrame withPending(PVector<PlayerId> pending) {
            return new PlanningFrame(
                    pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices, usedDefendOrderThisPhase,
                    pendingOrderStackRotationChoices, doubleOrderPlacers);
        }

        /** {@code this} with {@code pendingPreemptiveActionChoices} replaced — every other field carried over verbatim. */
        public PlanningFrame withPendingPreemptiveActionChoices(PSet<PlayerId> pendingPreemptiveActionChoices) {
            return new PlanningFrame(
                    pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices, usedDefendOrderThisPhase,
                    pendingOrderStackRotationChoices, doubleOrderPlacers);
        }

        /** {@code this} with {@code pendingUnexpectedActionChoices} replaced — every other field carried over verbatim. */
        public PlanningFrame withPendingUnexpectedActionChoices(PSet<PlayerId> pendingUnexpectedActionChoices) {
            return new PlanningFrame(
                    pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices, usedDefendOrderThisPhase,
                    pendingOrderStackRotationChoices, doubleOrderPlacers);
        }

        /** {@code this} with {@code pendingOrderStackRotationChoices} replaced — every other field carried over verbatim. */
        public PlanningFrame withPendingOrderStackRotationChoices(PSet<PlayerId> pendingOrderStackRotationChoices) {
            return new PlanningFrame(
                    pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices, usedDefendOrderThisPhase,
                    pendingOrderStackRotationChoices, doubleOrderPlacers);
        }

        /** {@code this} with {@code usedDefendOrderThisPhase} replaced — every other field carried over verbatim. */
        public PlanningFrame withUsedDefendOrderThisPhase(PSet<PlayerId> usedDefendOrderThisPhase) {
            return new PlanningFrame(
                    pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices, usedDefendOrderThisPhase,
                    pendingOrderStackRotationChoices, doubleOrderPlacers);
        }

        /** {@code this} with {@code doubleOrderPlacers} replaced (The Will Of The Conclave, BW11) — every other field carried over verbatim. */
        public PlanningFrame withDoubleOrderPlacers(PSet<PlayerId> doubleOrderPlacers) {
            return new PlanningFrame(
                    pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices, usedDefendOrderThisPhase,
                    pendingOrderStackRotationChoices, doubleOrderPlacers);
        }
    }

    /**
     * {@code DEF-BW-020}…{@code 040} (BW6, Decision D7): the Defend order's own Move Units
     * sub-step, pushed by {@code Event.DefendOrderBegan} directly above whichever frame resolved
     * the Defend order and popped back to it by {@code Event.GuardTokenPlaced} once {@code player}
     * declares he's done moving ({@code Command.PassDefendMoveUnits}). Two frames can sit beneath
     * it: the open {@code Frame.PlanningFrame} (an ordinary Defend order, {@code PLAN-BW-055}) or
     * the open {@code Frame.RegroupingFrame} at {@code RegroupingStep.PLAY_EVENT_CARDS} (BW11, the
     * Fortified Position Event card's "immediately execute a Defend order").
     *
     * <p>{@code player} names who is resolving the Defend order. BW6 originally read it off the
     * enclosing {@code Frame.PlanningFrame.pending().get(0)} instead, mirroring {@code
     * Frame.MobilizeFrame}; Fortified Position broke that, since its own card leaves the player's
     * hand the instant it executes, so nothing left on a {@code Frame.RegroupingFrame} would still
     * name him. The Planning path still keeps {@code player} at the head of {@code pending} for
     * the whole sequence ({@code PLAN-BW-055}'s adopted interpretation), so both reads agree there.
     *
     * <p>Movement here is a narrower sibling of an ordinary Mobilize order's own Move Units step
     * (F6): {@code DEF-BW-030} restricts every move/transport to landing in exactly {@code
     * areaIndex} (the area the Defend order was placed in), never any other area of {@code
     * planet}, and — because that area is friendly by construction ({@code DEF-BW-020}) — no
     * battle can ever result, so unlike {@code MobilizeFrame} there is no Resolve Battle sub-step
     * to hand off to. {@code movedThisOrder} mirrors {@code MobilizeFrame}'s own field-for-field:
     * each unit may be relocated at most once per Defend order.
     */
    record DefendFrame(PlayerId player, PlanetId planet, int areaIndex, PSet<UnitId> movedThisOrder)
            implements Frame {

        /** {@code movedThisOrder} starts empty. */
        public DefendFrame(PlayerId player, PlanetId planet, int areaIndex) {
            this(player, planet, areaIndex, HashTreePSet.empty());
        }

        /** {@code this} with {@code movedThisOrder} replaced — every other field carried over verbatim. */
        public DefendFrame withMovedThisOrder(PSet<UnitId> movedThisOrder) {
            return new DefendFrame(player, planet, areaIndex, movedThisOrder);
        }
    }

    /**
     * {@code EXEC-BG-*}'s cursor: {@code current} is whose turn it is during the Execution
     * Phase — "who still has orders" is a query over {@code GameState.orders} ({@code
     * engine.query.ExecutionTurnQuery}), not a stored roster. {@code revealed}, when present, is
     * the order {@code current} has revealed this turn and is still awaiting resolution
     * ({@code Command.ExecuteOrder}/{@code TakeEventCardOption}); empty means {@code current}'s
     * only legal act is {@code Command.RevealOrder}.
     *
     * <p>{@code java.util.Optional} does not itself implement {@code Serializable}, so this
     * record substitutes a serializable proxy on the wire (the same pattern {@link Planet}/
     * {@link ResourceCard} already use) rather than weakening the public {@code
     * Optional<OrderId>} accessor type.
     *
     * <p>{@code pendingOrderRevealReactions} (docs/brood-war-plan.md §3 Decision D12, BW3.6): the
     * roster of players who may still react to the order just named by {@code revealed} before
     * {@code Command.ExecuteOrder}/{@code TakeEventCardOption} may proceed — structurally identical
     * to {@code Frame.PlanningFrame.pendingPreemptiveActionChoices}' own "roster gates an ordinary
     * command until it drains" shape (F14). Only players with a live reaction available are ever
     * enrolled, so an ordinary reveal with no such card in play leaves this empty and every
     * base-game replay byte-identical.
     *
     * <p>{@code starTreatedAsSpecial} (docs/brood-war-plan.md §3 Decision D13, BW5.3): whether the
     * Mengsk-only Star order currently mid-execution (its own effective type already dispatched
     * into the matching {@code Frame.BuildFrame}/{@code MobilizeFrame}/{@code ResearchFrame} — and,
     * transitively, whatever {@code Frame.BattleFrame} a Star-as-Mobilize order might trigger —
     * pushed above this one) was executed with {@code Command.ExecuteOrder.starTreatAsSpecial()}
     * true. {@code SpecialOrderQuery.executesAsSpecial}'s own third disjunct reads this by scanning
     * the stack for the {@code ExecutionFrame} at whatever depth it sits, rather than threading a
     * copy of the fact onto every frame type pushed above it — at most one order is ever
     * mid-execution at a time, so this one flag is the single source of truth for its whole
     * duration. Always {@code false} on a freshly constructed frame (every existing producer uses
     * the 2-arg convenience constructor below); the only producer that ever sets it {@code true} is
     * {@code Event.StarOrderTreatedAsSpecial}'s own fold, and it is never read once {@code
     * Event.OrderReturned} pops this frame's own order back out — a fresh {@code ExecutionFrame} is
     * constructed for the next reveal either way.
     *
     * <p>{@code rechargeDepletedThisPhase} ({@code RuleId.KEY_BW_270}, BW8.5): the play-area
     * Technology {@code CardId}s whose {@code Ability.GrantsRecharge} has already returned a
     * matching discarded card to its owner's hand once this Action (Execution) Phase — unlike
     * {@code pendingOrderRevealReactions}/{@code starTreatedAsSpecial}, this fact spans the whole
     * phase, not just the order currently mid-execution, so — unlike those two — it is deliberately
     * <em>not</em> reset by either producer below that reconstructs this frame for a narrower
     * reason (a fresh order reveal, a turn advancing to the next player): both thread the prior
     * frame's own {@code rechargeDepletedThisPhase} through unchanged via {@link
     * #withRechargeDepletedThisPhase}, the same "must preserve" discipline {@code Unit
     * #mindControlledBy} needed across its own relocation call sites. It only ever actually starts
     * empty when {@code Event.ExecutionPhaseBegan} mints a brand-new {@code ExecutionFrame} for the
     * next round's Execution Phase — which is what makes "remove the depletion token at the end of
     * the Action Phase" hold by construction.
     *
     * <p>{@code maelstromBlockers} (docs/brood-war-plan.md §3 Decision D8, BW9.14): the
     * {@code PlayerId}s who have played Protoss Maelstrom against the order currently named by
     * {@code revealed} — {@code engine.reduce.decider.MobilizeDecider} refuses that order's own
     * movement into any area currently holding one of a listed player's Dark Archons, recomputed
     * live at each move rather than snapshotting concrete areas (D8: a snapshot would go stale the
     * instant a Dark Archon moves or is destroyed mid-order). Scoped to one order's resolution
     * exactly like {@code pendingOrderRevealReactions} — always empty on a freshly constructed
     * frame (every pre-BW9.14 call site uses one of the shorter convenience constructors below);
     * the only producer that ever adds to it is {@code Event.MaelstromUsed}'s own fold.
     */
    record ExecutionFrame(
            PlayerId current, Optional<OrderId> revealed, PSet<PlayerId> pendingOrderRevealReactions,
            boolean starTreatedAsSpecial, PSet<CardId> rechargeDepletedThisPhase, PSet<PlayerId> maelstromBlockers)
            implements Frame {

        /** {@code pendingOrderRevealReactions} starts empty, {@code starTreatedAsSpecial} starts {@code false}, {@code rechargeDepletedThisPhase}/{@code maelstromBlockers} start empty. */
        public ExecutionFrame(PlayerId current, Optional<OrderId> revealed) {
            this(current, revealed, HashTreePSet.empty(), false, HashTreePSet.empty(), HashTreePSet.empty());
        }

        /** {@code starTreatedAsSpecial} starts {@code false}, {@code rechargeDepletedThisPhase}/{@code maelstromBlockers} start empty. */
        public ExecutionFrame(PlayerId current, Optional<OrderId> revealed, PSet<PlayerId> pendingOrderRevealReactions) {
            this(current, revealed, pendingOrderRevealReactions, false, HashTreePSet.empty(), HashTreePSet.empty());
        }

        /** {@code rechargeDepletedThisPhase}/{@code maelstromBlockers} start empty — the pre-BW8.5 4-arg shape. */
        public ExecutionFrame(
                PlayerId current, Optional<OrderId> revealed, PSet<PlayerId> pendingOrderRevealReactions,
                boolean starTreatedAsSpecial) {
            this(current, revealed, pendingOrderRevealReactions, starTreatedAsSpecial, HashTreePSet.empty(), HashTreePSet.empty());
        }

        /** {@code maelstromBlockers} starts empty — the pre-BW9.14 5-arg shape. */
        public ExecutionFrame(
                PlayerId current, Optional<OrderId> revealed, PSet<PlayerId> pendingOrderRevealReactions,
                boolean starTreatedAsSpecial, PSet<CardId> rechargeDepletedThisPhase) {
            this(current, revealed, pendingOrderRevealReactions, starTreatedAsSpecial, rechargeDepletedThisPhase,
                    HashTreePSet.empty());
        }

        /** {@code this} with {@code pendingOrderRevealReactions} replaced — every other field carried over verbatim. */
        public ExecutionFrame withPendingOrderRevealReactions(PSet<PlayerId> pendingOrderRevealReactions) {
            return new ExecutionFrame(current, revealed, pendingOrderRevealReactions, starTreatedAsSpecial,
                    rechargeDepletedThisPhase, maelstromBlockers);
        }

        /** {@code this} with {@code starTreatedAsSpecial} replaced — every other field carried over verbatim. */
        public ExecutionFrame withStarTreatedAsSpecial(boolean starTreatedAsSpecial) {
            return new ExecutionFrame(current, revealed, pendingOrderRevealReactions, starTreatedAsSpecial,
                    rechargeDepletedThisPhase, maelstromBlockers);
        }

        /** {@code this} with {@code rechargeDepletedThisPhase} replaced — every other field carried over verbatim. */
        public ExecutionFrame withRechargeDepletedThisPhase(PSet<CardId> rechargeDepletedThisPhase) {
            return new ExecutionFrame(current, revealed, pendingOrderRevealReactions, starTreatedAsSpecial,
                    rechargeDepletedThisPhase, maelstromBlockers);
        }

        /** {@code this} with {@code maelstromBlockers} replaced — every other field carried over verbatim. */
        public ExecutionFrame withMaelstromBlockers(PSet<PlayerId> maelstromBlockers) {
            return new ExecutionFrame(current, revealed, pendingOrderRevealReactions, starTreatedAsSpecial,
                    rechargeDepletedThisPhase, maelstromBlockers);
        }

        private Object writeReplace() {
            return new SerialProxy(
                    current, revealed.orElse(null), pendingOrderRevealReactions, starTreatedAsSpecial,
                    rechargeDepletedThisPhase, maelstromBlockers);
        }

        private record SerialProxy(
                PlayerId current, OrderId revealed, PSet<PlayerId> pendingOrderRevealReactions,
                boolean starTreatedAsSpecial, PSet<CardId> rechargeDepletedThisPhase, PSet<PlayerId> maelstromBlockers)
                implements Serializable {
            private Object readResolve() {
                return new ExecutionFrame(current, Optional.ofNullable(revealed), pendingOrderRevealReactions,
                        starTreatedAsSpecial, rechargeDepletedThisPhase, maelstromBlockers);
            }
        }
    }

    /**
     * A Build order's monotonic sub-step cursor ({@code BLD-BG-020}/{@code BLD-BG-030}), pushed
     * above the {@code ExecutionFrame} it belongs to by {@code Event.BuildingStarted} and popped
     * by {@code Event.OrderReturned} when this order's turn concludes. {@code step} only ever
     * advances forward ({@code Event.BuildStepAdvanced}), never back.
     *
     * <p>No {@code player} field: this frame's lifetime is bounded within one player's turn, so
     * anything folding/deciding against it reads "which player" off the enclosing {@code
     * ExecutionFrame.current} instead of duplicating it here.
     *
     * <p>{@code unitsBuilt}/{@code baseBuilt}/{@code buildingPurchased}/{@code modulePurchased}
     * are this order's running per-sub-step tallies — facts with no other home, since none of
     * {@code Unit}/{@code Base}/{@code Player.buildingLevels}/{@code Player.moduleCounts} record
     * *which order* built them. {@code unitsBuilt} bounds {@code RuleId.UNIT_BG_030}'s unit build
     * limit across however many {@code Command.BuildUnit}s this order issues while {@code step}
     * is {@code BuildStep.UNITS}; {@code baseBuilt}/{@code buildingPurchased}/{@code
     * modulePurchased} enforce {@code RuleId.BLD_BG_120}/{@code BLD_BG_150}'s "at most one base,
     * one building, and one module per order" independently of each other.
     *
     * <p>{@code specialDiscountUsed} ({@code SPO-BG-060}): whether this order's one-resource
     * purchase discount has already been claimed — legal at most once per order. Always {@code
     * false} for an ordinary (non-special) order, which never offers the discount.
     *
     * <p>{@code builtThisOrder} ({@code BLG-BG-090}): the {@code UnitId}s of every unit {@code
     * Event.UnitBuilt} has installed so far this order. A tech-required unit's destroy-cost may
     * only name a unit that was "on the active planet before the Build order was executed" — this
     * set is what tells {@code BuildDecider} a candidate fails that test, since {@code
     * state.units()} alone can't distinguish a unit built earlier in this same order from one that
     * predates it. Always empty for an ordinary (non-tech-required) build.
     *
     * <p>{@code freeBuildUsed} (Make Do With Little, BW10.11, {@code RuleId.LEAD_BW_050}): whether
     * this order's one free worker or transport has already been claimed ({@code
     * Event.FreeBuildClaimed}) — legal at most once per Build order. Always {@code false} for a
     * player without the card in his play area.
     *
     * <p>{@code workersAndTransportsBuilt} ({@code EXEC-BG-055}): how many workers and transports this
     * order built, which no other tally here records.
     */
    record BuildFrame(
            BuildStep step,
            OrderId order,
            PlanetId planet,
            int unitsBuilt,
            boolean baseBuilt,
            boolean buildingPurchased,
            boolean modulePurchased,
            boolean specialDiscountUsed,
            PSet<UnitId> builtThisOrder,
            boolean freeBuildUsed,
            int workersAndTransportsBuilt
    ) implements Frame {

        /** {@code workersAndTransportsBuilt} starts at 0. */
        public BuildFrame(
                BuildStep step, OrderId order, PlanetId planet, int unitsBuilt, boolean baseBuilt,
                boolean buildingPurchased, boolean modulePurchased, boolean specialDiscountUsed,
                PSet<UnitId> builtThisOrder, boolean freeBuildUsed) {
            this(step, order, planet, unitsBuilt, baseBuilt, buildingPurchased, modulePurchased,
                    specialDiscountUsed, builtThisOrder, freeBuildUsed, 0);
        }

        /** {@code freeBuildUsed} starts {@code false} — legacy constructor from before BW10.11. */
        public BuildFrame(
                BuildStep step, OrderId order, PlanetId planet, int unitsBuilt, boolean baseBuilt,
                boolean buildingPurchased, boolean modulePurchased, boolean specialDiscountUsed,
                PSet<UnitId> builtThisOrder) {
            this(step, order, planet, unitsBuilt, baseBuilt, buildingPurchased, modulePurchased,
                    specialDiscountUsed, builtThisOrder, false);
        }

        /** {@code RuleId.EXEC_BG_055}: whether this order has built at least one thing. */
        public boolean builtAnything() {
            return unitsBuilt > 0 || workersAndTransportsBuilt > 0 || baseBuilt || buildingPurchased || modulePurchased;
        }
    }

    /**
     * {@code RND-BG-020}'s third phase, replacing the {@code ExecutionFrame} once the Execution
     * Phase's last order returns ({@code Event.RegroupingPhaseBegan}) — {@code
     * RuleId.REGR_BG_010}'s monotonic ten-step cursor. {@code step} starts at {@link
     * RegroupingStep#DESTROY_BASES_AND_TRANSPORTS} and only ever advances forward ({@code
     * Event.RegroupingStepAdvanced}). No {@code player} field: Regrouping's automatic steps (1–7)
     * aren't any one player's turn. Step 8's turn cycle ({@code RuleId.REGR_BG_140}) doesn't add a
     * stored cursor either — whose turn it is is always whoever, in seating order, still holds an
     * {@code EventCardLocation.Revealed} card ({@code
     * engine.query.EventCardTurnQuery#currentPlayer}), fully derivable from {@code
     * GameState.eventCards()}. Step 9's hand-limit discard roster ({@code owesDiscard}) is the one
     * exception: unlike Step 8's turn cursor, "who still owes a discard" isn't recoverable from
     * other state once a player's hand sits at or under his limit — {@code RegroupingDecider}
     * computes the roster once (per {@code Catalog.combatCardHandLimit}) the instant Step 9 opens,
     * and it can only shrink from there ({@code Command.DiscardCombatCards}/{@code
     * Event.HandLimitSatisfied}). Meaningless (always empty) at every other step.
     *
     * <p>{@code leadershipCardsRevealedThisPhase} (BW11): every Leadership card {@code
     * Event.LeadershipCardsRevealed} revealed during this Regrouping Phase's own Step 5 — the
     * "this Regrouping Phase"/"the next Planning Phase" anchor Stage III cards such as Destiny and
     * The Will Of The Conclave read, since {@code Player.chosenLeadershipCards} alone can't tell a
     * card revealed now from one revealed rounds ago. Empty in every Regrouping Phase whose Step 5
     * was skipped; discarded with the frame itself at Step 10.
     *
     * <p>{@code pendingLeadershipCardResolutions} (BW11): players whose just-revealed Leadership
     * card still owes a post-reveal choice of its own (Return To Aiur, Ultimate Sacrifice) — which
     * command drains the entry is derived from the player's own chosen card. Unlike {@code
     * pendingHeroPlacements}, this roster blocks Step 5 from advancing to Step 6: the cards it
     * serves resolve "immediately", before conquest points are scored and victory is checked.
     *
     * <p>{@code owedResourceTokens} ({@code RuleId.VAR_BW_200}, Survival): how many resource tokens of
     * his choice each player still has to take in place of conquest points gained this phase. It holds
     * Step 10 back, never an earlier step. Always empty outside Survival.
     *
     * <p>{@code extraEventCardExecution} ({@code RuleId.REGR_BG_140}): who stole a Versatile Strategy
     * with Informant during Step 8 and may still execute one more Event card before his others are
     * discarded.
     */
    record RegroupingFrame(
            RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
            Optional<PendingLeadershipChoice> pendingLeadershipChoice,
            PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices,
            PSet<PlayerId> pendingWarpGateRelocationChoices, PSet<PlayerId> pendingHeroPlacements,
            PSet<PlayerId> pendingFreeHeroResearch, PSet<PlayerId> pendingHeroRespawn,
            PSet<PlayerId> pendingCombatDeckSearch,
            Optional<PendingInstallationDecision> pendingInstallationDecision,
            Optional<PendingFreeUnitPlacement> pendingFreeUnitPlacement,
            Optional<PendingPsiDisruptor> pendingPsiDisruptor,
            PSet<LeadershipCardId> leadershipCardsRevealedThisPhase,
            PSet<PlayerId> pendingLeadershipCardResolutions,
            PMap<PlayerId, Integer> owedResourceTokens,
            Optional<PlayerId> extraEventCardExecution)
            implements Frame {

        /** {@code owedResourceTokens} (Survival) and {@code extraEventCardExecution} start empty. */
        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices,
                PSet<PlayerId> pendingWarpGateRelocationChoices, PSet<PlayerId> pendingHeroPlacements,
                PSet<PlayerId> pendingFreeHeroResearch, PSet<PlayerId> pendingHeroRespawn,
                PSet<PlayerId> pendingCombatDeckSearch,
                Optional<PendingInstallationDecision> pendingInstallationDecision,
                Optional<PendingFreeUnitPlacement> pendingFreeUnitPlacement,
                Optional<PendingPsiDisruptor> pendingPsiDisruptor,
                PSet<LeadershipCardId> leadershipCardsRevealedThisPhase,
                PSet<PlayerId> pendingLeadershipCardResolutions) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice, pendingResourceTokenChoices,
                    pendingUndepleteChoices, pendingWarpGateRelocationChoices, pendingHeroPlacements,
                    pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch, pendingInstallationDecision,
                    pendingFreeUnitPlacement, pendingPsiDisruptor, leadershipCardsRevealedThisPhase,
                    pendingLeadershipCardResolutions, HashTreePMap.empty(), Optional.empty());
        }

        /**
         * {@code pendingFreeUnitPlacement}/{@code pendingPsiDisruptor} (Terran) and {@code
         * leadershipCardsRevealedThisPhase}/{@code pendingLeadershipCardResolutions} (Protoss) all
         * start empty — the pre-BW11 12-arg shape.
         */
        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices,
                PSet<PlayerId> pendingWarpGateRelocationChoices, PSet<PlayerId> pendingHeroPlacements,
                PSet<PlayerId> pendingFreeHeroResearch, PSet<PlayerId> pendingHeroRespawn,
                PSet<PlayerId> pendingCombatDeckSearch,
                Optional<PendingInstallationDecision> pendingInstallationDecision) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice, pendingResourceTokenChoices,
                    pendingUndepleteChoices, pendingWarpGateRelocationChoices, pendingHeroPlacements,
                    pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch, pendingInstallationDecision,
                    Optional.empty(), Optional.empty());
        }

        /**
         * {@code leadershipCardsRevealedThisPhase}/{@code pendingLeadershipCardResolutions} start
         * empty — the 14-arg shape the Terran Stage III cards introduced.
         */
        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices,
                PSet<PlayerId> pendingWarpGateRelocationChoices, PSet<PlayerId> pendingHeroPlacements,
                PSet<PlayerId> pendingFreeHeroResearch, PSet<PlayerId> pendingHeroRespawn,
                PSet<PlayerId> pendingCombatDeckSearch,
                Optional<PendingInstallationDecision> pendingInstallationDecision,
                Optional<PendingFreeUnitPlacement> pendingFreeUnitPlacement,
                Optional<PendingPsiDisruptor> pendingPsiDisruptor) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice, pendingResourceTokenChoices,
                    pendingUndepleteChoices, pendingWarpGateRelocationChoices, pendingHeroPlacements,
                    pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch, pendingInstallationDecision,
                    pendingFreeUnitPlacement, pendingPsiDisruptor, HashTreePSet.empty(), HashTreePSet.empty());
        }

        /** {@code owesDiscard}/{@code pendingStrategyChoices} both start empty. */
        public RegroupingFrame(RegroupingStep step) {
            this(step, HashTreePSet.empty(), HashTreePSet.empty(), Optional.empty(),
                    HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                    HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty());
        }

        /** {@code pendingStrategyChoices} starts empty. */
        public RegroupingFrame(RegroupingStep step, PSet<PlayerId> owesDiscard) {
            this(step, owesDiscard, HashTreePSet.empty(), Optional.empty(), HashTreePSet.empty(),
                    HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                    HashTreePSet.empty(), HashTreePSet.empty());
        }

        public RegroupingFrame(RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices) {
            this(step, owesDiscard, pendingStrategyChoices, Optional.empty(), HashTreePSet.empty(),
                    HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                    HashTreePSet.empty(), HashTreePSet.empty());
        }

        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                    HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty());
        }

        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, HashTreePSet.empty(), HashTreePSet.empty(),
                    HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty());
        }

        /**
         * {@code pendingHeroPlacements} starts empty — legacy constructor from before BW10.1 added
         * the hero-placement roster.
         */
        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices,
                PSet<PlayerId> pendingWarpGateRelocationChoices) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty());
        }

        /**
         * {@code pendingFreeHeroResearch} starts empty — legacy constructor from before BW10.6
         * added the free-hero-research roster.
         */
        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices,
                PSet<PlayerId> pendingWarpGateRelocationChoices, PSet<PlayerId> pendingHeroPlacements) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty());
        }

        /**
         * {@code pendingHeroRespawn} starts empty — legacy constructor from before BW10.7 added
         * Torrasque's own end-of-Regrouping respawn roster.
         */
        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices,
                PSet<PlayerId> pendingWarpGateRelocationChoices, PSet<PlayerId> pendingHeroPlacements,
                PSet<PlayerId> pendingFreeHeroResearch) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, HashTreePSet.empty(), HashTreePSet.empty());
        }

        /**
         * {@code pendingCombatDeckSearch} starts empty — legacy constructor from before BW10.8
         * added The Norad II's own Combat-deck-search roster.
         */
        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices,
                PSet<PlayerId> pendingWarpGateRelocationChoices, PSet<PlayerId> pendingHeroPlacements,
                PSet<PlayerId> pendingFreeHeroResearch, PSet<PlayerId> pendingHeroRespawn) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, HashTreePSet.empty());
        }

        /**
         * {@code pendingInstallationDecision} starts empty — legacy constructor from before
         * BW10.9 added Cerebrate Doggath's own installation-placement decision.
         */
        public RegroupingFrame(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                Optional<PendingLeadershipChoice> pendingLeadershipChoice,
                PSet<PlayerId> pendingResourceTokenChoices, PSet<PlayerId> pendingUndepleteChoices,
                PSet<PlayerId> pendingWarpGateRelocationChoices, PSet<PlayerId> pendingHeroPlacements,
                PSet<PlayerId> pendingFreeHeroResearch, PSet<PlayerId> pendingHeroRespawn,
                PSet<PlayerId> pendingCombatDeckSearch) {
            this(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    Optional.empty());
        }

        /**
         * {@code this} with {@code owesDiscard} replaced — every other field carried over
         * verbatim.
         */
        public RegroupingFrame withOwesDiscard(PSet<PlayerId> owesDiscard) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingStrategyChoices} replaced — every other field carried
         * over verbatim.
         */
        public RegroupingFrame withPendingStrategyChoices(PSet<PlayerId> pendingStrategyChoices) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /** {@code this} with {@code pendingLeadershipChoice} replaced — every other field carried over verbatim. */
        public RegroupingFrame withPendingLeadershipChoice(Optional<PendingLeadershipChoice> pendingLeadershipChoice) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingResourceTokenChoices} replaced (Storage Facilities) —
         * every other field carried over verbatim.
         */
        public RegroupingFrame withPendingResourceTokenChoices(PSet<PlayerId> pendingResourceTokenChoices) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingUndepleteChoices} replaced (Riches Of Aiur) — every
         * other field carried over verbatim.
         */
        public RegroupingFrame withPendingUndepleteChoices(PSet<PlayerId> pendingUndepleteChoices) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingWarpGateRelocationChoices} replaced (Warp Gate, BW4.4) —
         * every other field carried over verbatim.
         */
        public RegroupingFrame withPendingWarpGateRelocationChoices(PSet<PlayerId> pendingWarpGateRelocationChoices) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingHeroPlacements} replaced (BW10.1, {@code
         * HERO-BW-020}/{@code 040}/{@code 050}) — every other field carried over verbatim.
         */
        public RegroupingFrame withPendingHeroPlacements(PSet<PlayerId> pendingHeroPlacements) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingFreeHeroResearch} replaced ({@code HERO-BW-030}, BW10.6,
         * Sarah Kerrigan) — every other field carried over verbatim.
         */
        public RegroupingFrame withPendingFreeHeroResearch(PSet<PlayerId> pendingFreeHeroResearch) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingHeroRespawn} replaced (BW10.7, Torrasque) — every other
         * field carried over verbatim.
         */
        public RegroupingFrame withPendingHeroRespawn(PSet<PlayerId> pendingHeroRespawn) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingCombatDeckSearch} replaced (BW10.8, The Norad II) —
         * every other field carried over verbatim.
         */
        public RegroupingFrame withPendingCombatDeckSearch(PSet<PlayerId> pendingCombatDeckSearch) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingInstallationDecision} replaced (Cerebrate Doggath,
         * BW10.9) — every other field carried over verbatim.
         */
        public RegroupingFrame withPendingInstallationDecision(
                Optional<PendingInstallationDecision> pendingInstallationDecision) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} at {@code step}, with {@code owesDiscard} reset to empty ({@code
         * RuleId.REGR_BG_180}: Step 9-only, repopulated from scratch there) — every other field
         * carried over verbatim ({@code RegroupingApplier#applyRegroupingStepAdvanced}).
         */
        public RegroupingFrame withStep(RegroupingStep step) {
            return new RegroupingFrame(step, HashTreePSet.empty(), pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code leadershipCardsRevealedThisPhase} replaced (BW11) — every other
         * field carried over verbatim.
         */
        public RegroupingFrame withLeadershipCardsRevealedThisPhase(
                PSet<LeadershipCardId> leadershipCardsRevealedThisPhase) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /**
         * {@code this} with {@code pendingLeadershipCardResolutions} replaced (BW11) — every other
         * field carried over verbatim.
         */
        public RegroupingFrame withPendingLeadershipCardResolutions(PSet<PlayerId> pendingLeadershipCardResolutions) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /** {@code this} with {@code pendingFreeUnitPlacement} replaced (BW11, Scorched Earth Policy) — every other field carried over verbatim. */
        public RegroupingFrame withPendingFreeUnitPlacement(Optional<PendingFreeUnitPlacement> pendingFreeUnitPlacement) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /** {@code this} with {@code pendingPsiDisruptor} replaced (BW11, Psi-Disruptor) — every other field carried over verbatim. */
        public RegroupingFrame withPendingPsiDisruptor(Optional<PendingPsiDisruptor> pendingPsiDisruptor) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /** {@code this} with {@code owedResourceTokens} replaced (Survival) — every other field carried over verbatim. */
        public RegroupingFrame withOwedResourceTokens(PMap<PlayerId, Integer> owedResourceTokens) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        /** {@code this} with {@code extraEventCardExecution} replaced — every other field carried over verbatim. */
        public RegroupingFrame withExtraEventCardExecution(Optional<PlayerId> extraEventCardExecution) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice,
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision, pendingFreeUnitPlacement, pendingPsiDisruptor,
                    leadershipCardsRevealedThisPhase, pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution);
        }

        private Object writeReplace() {
            return new SerialProxy(step, owesDiscard, pendingStrategyChoices, pendingLeadershipChoice.orElse(null),
                    pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                    pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                    pendingInstallationDecision.orElse(null), pendingFreeUnitPlacement.orElse(null),
                    pendingPsiDisruptor.orElse(null), leadershipCardsRevealedThisPhase,
                    pendingLeadershipCardResolutions, owedResourceTokens,
                    extraEventCardExecution.orElse(null));
        }

        private record SerialProxy(
                RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices,
                PendingLeadershipChoice pendingLeadershipChoice, PSet<PlayerId> pendingResourceTokenChoices,
                PSet<PlayerId> pendingUndepleteChoices, PSet<PlayerId> pendingWarpGateRelocationChoices,
                PSet<PlayerId> pendingHeroPlacements, PSet<PlayerId> pendingFreeHeroResearch,
                PSet<PlayerId> pendingHeroRespawn, PSet<PlayerId> pendingCombatDeckSearch,
                PendingInstallationDecision pendingInstallationDecision,
                PendingFreeUnitPlacement pendingFreeUnitPlacement, PendingPsiDisruptor pendingPsiDisruptor,
                PSet<LeadershipCardId> leadershipCardsRevealedThisPhase,
                PSet<PlayerId> pendingLeadershipCardResolutions,
                PMap<PlayerId, Integer> owedResourceTokens, PlayerId extraEventCardExecution)
                implements Serializable {
            private Object readResolve() {
                return new RegroupingFrame(
                        step, owesDiscard, pendingStrategyChoices, Optional.ofNullable(pendingLeadershipChoice),
                        pendingResourceTokenChoices, pendingUndepleteChoices, pendingWarpGateRelocationChoices,
                        pendingHeroPlacements, pendingFreeHeroResearch, pendingHeroRespawn, pendingCombatDeckSearch,
                        Optional.ofNullable(pendingInstallationDecision), Optional.ofNullable(pendingFreeUnitPlacement),
                        Optional.ofNullable(pendingPsiDisruptor), leadershipCardsRevealedThisPhase,
                        pendingLeadershipCardResolutions, owedResourceTokens,
                        Optional.ofNullable(extraEventCardExecution));
            }
        }
    }

    /**
     * A Mobilize order's Move Units step ({@code MOB-BG-010}/{@code 020}), pushed above the
     * {@code ExecutionFrame} it belongs to by {@code Event.MobilizationStarted} and popped by
     * {@code Event.OrderReturned}, mirroring {@code Frame.BuildFrame}'s own push/pop lifecycle. No
     * {@code step} field, unlike {@code BuildFrame}: Move Units is a Mobilize order's only
     * interactive sub-step — {@code MOB-BG-020}'s second step, Resolve Battle, has no
     * player-facing sub-step of its own, and is resolved automatically by {@code
     * Command.PassMobilizeStep} rather than via its own cursor value here. No {@code player}
     * field either, the same reasoning {@code BuildFrame} gives: this frame's lifetime is bounded
     * within one player's turn, so the enclosing {@code ExecutionFrame.current} is read off the
     * stack rather than duplicated here.
     *
     * <p>{@code recallUsed} ({@code KEY-BG-130}): whether {@code Command.UseRecall} has already
     * fired this Mobilize order — Recall's printed ability is usable at most once per order.
     *
     * <p>{@code movedThisOrder} ({@code MOB-BG-030}/{@code 040}/{@code KEY-BG-130}): the units
     * already relocated (by {@code Command.MoveUnit}, {@code TransportUnit}, or {@code
     * UseRecall}) during this order's Move Units step. A unit may be relocated at most once per
     * order — closing a transport-then-move chain that would otherwise bypass Air Support's
     * Limited Orbital Defense ({@code MOD-BG-060}) by transporting into an undefended area and
     * then walking into the protected one — since neither intra-planet movement nor transporting
     * has any adjacency constraint (any area reachable in one command), a second hop for the same
     * unit could never reach a final position a single command couldn't already reach directly.
     *
     * <p>{@code assistModuleUsedThisOrder} ({@code RuleId.MOD_BW_130}'s attacking clause, BW7.2):
     * whether {@code MOB-BG-090}'s attacker allowance has already exempted one arriving Assist
     * unit from the destination's unit limit this order — usable at most once per order, the same
     * shape {@code recallUsed} already gives Recall's own once-per-order cap.
     *
     * <p>{@code offensiveModuleTransportsUsedThisOrder} ({@code RuleId.MOD_BW_140}/{@code
     * RuleId.MOB_BW_135}, BW7.3): the transports the Offensive module's override has spent so far this
     * order — {@code Event.UnitMoved#offensiveModuleTransportUsed} folds each one in as it arrives
     * (a set, not a count, so reusing the same physical transport more than once this order still
     * destroys it only once); {@code Command.PassMobilizeStep} destroys every member of this set
     * before closing the order out.
     */
    record MobilizeFrame(
            OrderId order, PlanetId planet, boolean recallUsed, PSet<UnitId> movedThisOrder,
            boolean assistModuleUsedThisOrder, PSet<TransportId> offensiveModuleTransportsUsedThisOrder)
            implements Frame {

        /**
         * {@code recallUsed} false, {@code movedThisOrder} empty, {@code assistModuleUsedThisOrder}
         * false, {@code offensiveModuleTransportsUsedThisOrder} empty.
         */
        public MobilizeFrame(OrderId order, PlanetId planet) {
            this(order, planet, false, HashTreePSet.empty(), false, HashTreePSet.empty());
        }

        /**
         * {@code movedThisOrder} starts empty, {@code assistModuleUsedThisOrder} false, {@code
         * offensiveModuleTransportsUsedThisOrder} empty.
         */
        public MobilizeFrame(OrderId order, PlanetId planet, boolean recallUsed) {
            this(order, planet, recallUsed, HashTreePSet.empty(), false, HashTreePSet.empty());
        }

        public MobilizeFrame withMovedThisOrder(PSet<UnitId> movedThisOrder) {
            return new MobilizeFrame(order, planet, recallUsed, movedThisOrder, assistModuleUsedThisOrder,
                    offensiveModuleTransportsUsedThisOrder);
        }

        public MobilizeFrame withAssistModuleUsedThisOrder(boolean assistModuleUsedThisOrder) {
            return new MobilizeFrame(order, planet, recallUsed, movedThisOrder, assistModuleUsedThisOrder,
                    offensiveModuleTransportsUsedThisOrder);
        }

        public MobilizeFrame withOffensiveModuleTransportsUsedThisOrder(
                PSet<TransportId> offensiveModuleTransportsUsedThisOrder) {
            return new MobilizeFrame(order, planet, recallUsed, movedThisOrder, assistModuleUsedThisOrder,
                    offensiveModuleTransportsUsedThisOrder);
        }
    }

    /**
     * A Research order's cursor ({@code RCH-BG-020}'s remaining two sub-steps), pushed above the
     * {@code Frame.ExecutionFrame} it belongs to by {@code Event.ResearchStarted} ({@code
     * Command.ExecuteOrder} commits unconditionally — {@code RCH-BG-010}'s only precondition gates
     * placement, not execution) and popped by {@code Event.OrderReturned}, mirroring {@code
     * Frame.BuildFrame}'s own push/pop lifecycle. No {@code player} field, the same reasoning
     * {@code BuildFrame}/{@code MobilizeFrame} give: this frame's lifetime is bounded within one
     * player's turn.
     *
     * <p>{@code step} names which of Step 2 (Combat-card draw, {@code RCH-BG-040}) or Step 3
     * (technology purchase, {@code RCH-BG-050}) is currently open — Step 1's mandatory Event-card
     * draw never gets a cursor value of its own, having already happened by the time this frame
     * exists. Unlike {@code BuildStep}, neither sub-step allows repeated action: each is a single,
     * all-or-nothing move ("may draw three Combat cards"/"may purchase one technology"), so
     * resolving either one — by acting or by {@code Command.PassResearchStep} declining — advances
     * {@code step} (or, at {@code ResearchStep.TECHNOLOGY}, closes a non-special order outright)
     * in the same {@code decide} call.
     *
     * <p>{@code purchasedCombatDeckCards} ({@code SPO-BG-110}): the {@code CardId}s a technology
     * purchase this order routed to the Combat deck ({@code TechnologyDestination.COMBAT_DECK}) —
     * a fact with no other home, since nothing else records *which order* gained a given card.
     * Only ever read while an order whose capability resolution counts as special ({@code
     * SpecialOrderQuery.executesAsSpecial} — D6, BW5: a genuinely gold order, or an ordinary order
     * promoted by {@code SPO-BW-037}'s strategic-area rule) sits at {@code
     * ResearchStep.SPECIAL_CAPABILITY}; harmless when populated for any other order, since {@link
     * engine.command.Command.ChooseSpecialResearchCapability}'s own {@code TECH_CARD_TO_HAND}
     * option is never reachable for one. Empty whenever no purchase this order made routed to the
     * Combat deck at all.
     *
     * <p>{@code bunkerRepaired}: whether this order has already brought back a Bunker ({@code
     * SCEN-BW-440}).
     */
    record ResearchFrame(
            OrderId order, PlanetId planet, ResearchStep step, PSet<CardId> purchasedCombatDeckCards,
            boolean bunkerRepaired) implements Frame {

        /**
         * {@code step} starts at {@link ResearchStep#COMBAT_CARDS}, {@code purchasedCombatDeckCards}
         * starts empty — the shape {@code Event.ResearchStarted} always pushes.
         */
        public ResearchFrame(OrderId order, PlanetId planet) {
            this(order, planet, ResearchStep.COMBAT_CARDS, HashTreePSet.empty(), false);
        }

        /** {@code bunkerRepaired} false. */
        public ResearchFrame(
                OrderId order, PlanetId planet, ResearchStep step, PSet<CardId> purchasedCombatDeckCards) {
            this(order, planet, step, purchasedCombatDeckCards, false);
        }
    }

    /**
     * {@code BTL-BG-010}'s nine-step battle cursor: pushed above the open {@code
     * Frame.MobilizeFrame} by {@code Event.OrderTokenPlacedInBattle} the instant {@code
     * Command.PassMobilizeStep} finds {@code attacker}'s units coexisting with {@code defender}'s
     * in {@code areaIndex} of {@code planet} (Move Units having just closed out, {@code
     * MOB-BG-010}/{@code 060}), and popped again once the battle concludes ({@code BTL-BG-320}).
     * {@code step} only ever advances forward ({@code Event.BattleStepAdvanced}). {@code
     * awaiting}, present only once a step needs one side's input, names whose turn it is without a
     * separate "request" type. {@code skirmishes} is {@code RuleId.CBT_BG_020}'s own "a battle
     * consists of one or more skirmishes, each an individual engagement resolved by the play of
     * Combat cards".
     *
     * <p>{@code pending} ({@code Optional<PendingBattleDecision>}): the one player decision this
     * battle is genuinely paused on, if any — see {@link PendingBattleDecision} for the three
     * variants (a skirmish's own Step-7 resolution, a Step-9 retreat, or Step 2's own D4/BW9.9
     * forced-destroy pause). Empty outside Steps 2/7/9; {@code Command.ResolveSkirmish} refuses to
     * open a second skirmish while a {@link PendingBattleDecision.SkirmishResolution} is present
     * ({@code RuleId.BTL_BG_130}), so at most one is ever open at a time.
     *
     * <p>{@code battleWideDetector} ({@code BTL-BG-030}): the {@link BattleSide}s that have
     * triggered a whole-battle Detector grant (Observers/Scanner Sweep) — unlike a Combat card's
     * own {@code Ability.GrantsDetector}, which only covers the one skirmish it was played into,
     * these two Technology cards grant Detector to every one of the triggering side's units for
     * the rest of the battle, so it persists across skirmishes rather than being recomputed per
     * skirmish. Empty until Step 2's {@code Command.UseStartOfBattleAbility} sets it; never
     * cleared again.
     *
     * <p>{@code triggeredSplash} ({@code KEY-BG-140}/{@code KEY-BG-170}): every splash-damage
     * casualty obligation accumulated so far this battle — see {@link TriggeredSplash} — held
     * face-up "near the battle" ({@code BTL-BG-230}'s exception to the ordinary Step 6/7 discard)
     * from the skirmish that triggered it until {@code BTL-BG-240} resolves it at Step 8. One
     * field serves both roles (an accumulator through Steps 4–7, then a resolution queue at Step
     * 8) since it only grows before Step 8 and only shrinks from Step 8 on.
     *
     * <p>{@code guardTokenHealthBonus} ({@code BTL-BW-035}/{@code DEF-BW-060}, BW6): the {@link
     * BattleSide}s that have discarded a guard token for its +2 health grant — kept deliberately
     * disjoint from {@code battleWideBonus} rather than folded into it, even though both are
     * whole-battle health/attack grants: a guard token is not one of {@code BTL-BG-030}'s Step-2
     * abilities (gap-fix, see {@code docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md}),
     * so it must be able to coexist with whatever that shared slot separately grants (e.g. an
     * attack-only Raynor/Flawless Attack Plan bonus combines additively with a guard token's health
     * bonus), while {@code DEF-BW-060}'s own "may not be combined with any other health-bonus
     * ability" still needs a real check across both fields (a second guard token, or Flawless
     * Defense Plan via {@code battleWideBonus}) now that the shared-slot cap no longer makes a
     * second grant structurally unreachable on its own.
     *
     * <p>{@code heroBattleWideBonus} (`HERO-BW-030`, gap-fix — see {@code
     * docs/plans/gap-fix-raynor-automatic-bonus-plan.md}): a hero's own automatic whole-battle
     * attack/health grant (Jim Raynor's own printed "when it is present at the start of a battle,
     * receive +1 attack" — unlike Zeratul's own "At the start of a battle:" clause, Raynor's prints
     * no optionality at all, so it is neither a {@code BTL-BG-030} Step-2 ability nor a player
     * decision; it's computed once, automatically, the instant the battle opens — {@link
     * engine.reduce.decider.BattleDecider#battleInitEvents}). Kept disjoint from {@code
     * battleWideBonus} for the identical reason {@code guardTokenHealthBonus} is: so it combines
     * additively with whatever the shared {@code BTL-BG-030} slot separately grants the same side,
     * rather than being silently overwritten by it.
     *
     * <p>{@code defensiveModuleUsed} ({@code MOD-BW-120}/{@code BTL-BW-065}, BW7.1): whether the
     * defender has already spent this battle's one Defensive-module unit switch — the module has
     * only one physical copy ({@code ModuleDef.componentCount} == 1), so this is a plain boolean
     * rather than a count.
     *
     * <p>{@code triggeredCollateralDamage} ({@code KEY-BW-240}): every Collateral Damage grant
     * triggered so far this battle — see {@link TriggeredCollateralDamage}. Like {@code
     * triggeredSplash} it is an accumulator while skirmishes resolve and a resolution queue once
     * the last one has: per {@code docs/reference/Ambiguous_rules_HQ_revised.pdf}, Collateral
     * Damage is checked for and triggered after <em>all</em> skirmishes are resolved, so no owner
     * chooses a target while any skirmish of the battle is still unresolved.
     *
     * <p>{@code losses}: every unit destroyed so far this battle with the reason, as {@code
     * Event.UnitDestroyed.cause} gave it. {@code skirmishes} goes on naming a destroyed unit, and
     * this is what tells a client that joins later why it is gone. Public, and read by no rule.
     */
    record BattleFrame(
            BattleStep step,
            Optional<BattleSide> awaiting,
            OrderId order,
            PlanetId planet,
            int areaIndex,
            PlayerId attacker,
            PlayerId defender,
            PVector<Skirmish> skirmishes,
            Optional<PendingBattleDecision> pending,
            PSet<BattleSide> battleWideDetector,
            PVector<TriggeredSplash> triggeredSplash,
            PMap<BattleSide, Ability.GrantsBattleWideBonus> battleWideBonus,
            PSet<BattleSide> guardTokenHealthBonus,
            PMap<BattleSide, Ability.GrantsBattleWideBonus> heroBattleWideBonus,
            Optional<BattleSide> mustPlayCardsFirstFaceUp,
            Optional<AdaptiveStrategyDraw> pendingAdaptiveDraw,
            boolean defensiveModuleUsed,
            PVector<TriggeredCollateralDamage> triggeredCollateralDamage,
            PMap<UnitId, UnitLossCause> losses
    ) implements Frame {

        /**
         * {@code triggeredCollateralDamage} and {@code losses} empty — every field list predating the Collateral
         * Damage timing fix ({@code KEY-BW-240}), kept so existing fixtures need not spell it out.
         */
        public BattleFrame(
                BattleStep step, Optional<BattleSide> awaiting, OrderId order, PlanetId planet, int areaIndex,
                PlayerId attacker, PlayerId defender, PVector<Skirmish> skirmishes,
                Optional<PendingBattleDecision> pending, PSet<BattleSide> battleWideDetector,
                PVector<TriggeredSplash> triggeredSplash,
                PMap<BattleSide, Ability.GrantsBattleWideBonus> battleWideBonus,
                PSet<BattleSide> guardTokenHealthBonus,
                PMap<BattleSide, Ability.GrantsBattleWideBonus> heroBattleWideBonus,
                Optional<BattleSide> mustPlayCardsFirstFaceUp, Optional<AdaptiveStrategyDraw> pendingAdaptiveDraw,
                boolean defensiveModuleUsed) {
            this(step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    TreePVector.empty(), HashTreePMap.empty());
        }

        /**
         * Every optional/collection field starts empty, {@code defensiveModuleUsed} false — the
         * shape {@code Event.OrderTokenPlacedInBattle} pushes fresh at Step 1, before anything
         * else about the battle is known. Every other field combination is reached from here via
         * the {@code withX} methods below, not a second constructor: each {@code withX} copies
         * every other field from {@code this}, so a record this wide can't grow a telescoping
         * constructor that silently drops a field a future caller forgets to list.
         */
        public BattleFrame(
                BattleStep step, OrderId order, PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender) {
            this(step, Optional.empty(), order, planet, areaIndex, attacker, defender, TreePVector.empty(),
                    Optional.empty(), HashTreePSet.empty(), TreePVector.empty(), HashTreePMap.empty(),
                    HashTreePSet.empty(), HashTreePMap.empty(), Optional.empty(), Optional.empty(), false);
        }

        /** {@code this} with {@code step} replaced — every other field carried over verbatim. */
        public BattleFrame withStep(BattleStep step) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /** {@code this} with {@code awaiting} replaced — every other field carried over verbatim. */
        public BattleFrame withAwaiting(Optional<BattleSide> awaiting) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /** {@code this} with {@code skirmishes} replaced — every other field carried over verbatim. */
        public BattleFrame withSkirmishes(PVector<Skirmish> skirmishes) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /** {@code this} with {@code pending} replaced — every other field carried over verbatim. */
        public BattleFrame withPending(Optional<PendingBattleDecision> pending) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /** {@code this} with {@code battleWideDetector} replaced — every other field carried over verbatim. */
        public BattleFrame withBattleWideDetector(PSet<BattleSide> battleWideDetector) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /** {@code this} with {@code triggeredSplash} replaced — every other field carried over verbatim. */
        public BattleFrame withTriggeredSplash(PVector<TriggeredSplash> triggeredSplash) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /**
         * {@code this} with {@code battleWideBonus} replaced — every other field carried over
         * verbatim (Flawless Defense/Attack Plan).
         */
        public BattleFrame withBattleWideBonus(PMap<BattleSide, Ability.GrantsBattleWideBonus> battleWideBonus) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /**
         * {@code this} with {@code guardTokenHealthBonus} replaced — every other field carried over
         * verbatim ({@code BTL-BW-035}/{@code DEF-BW-060}, BW6).
         */
        public BattleFrame withGuardTokenHealthBonus(PSet<BattleSide> guardTokenHealthBonus) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /**
         * {@code this} with {@code heroBattleWideBonus} replaced — every other field carried over
         * verbatim ({@code HERO-BW-030}, gap-fix — Jim Raynor's own automatic bonus).
         */
        public BattleFrame withHeroBattleWideBonus(PMap<BattleSide, Ability.GrantsBattleWideBonus> heroBattleWideBonus) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /**
         * {@code this} with {@code mustPlayCardsFirstFaceUp} replaced — every other field carried
         * over verbatim (Advanced Reconnaissance).
         */
        public BattleFrame withMustPlayCardsFirstFaceUp(Optional<BattleSide> mustPlayCardsFirstFaceUp) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /**
         * {@code this} with {@code pendingAdaptiveDraw} replaced — every other field carried over
         * verbatim (Adaptive Strategy).
         */
        public BattleFrame withPendingAdaptiveDraw(Optional<AdaptiveStrategyDraw> pendingAdaptiveDraw) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /**
         * {@code this} with {@code defensiveModuleUsed} replaced — every other field carried over
         * verbatim ({@code MOD-BW-120}, BW7.1).
         */
        public BattleFrame withDefensiveModuleUsed(boolean defensiveModuleUsed) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /**
         * {@code this} with {@code triggeredCollateralDamage} replaced — every other field carried
         * over verbatim ({@code KEY-BW-240}).
         */
        public BattleFrame withTriggeredCollateralDamage(PVector<TriggeredCollateralDamage> triggeredCollateralDamage) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /** {@code this} with {@code losses} replaced — every other field carried over verbatim. */
        public BattleFrame withLosses(PMap<UnitId, UnitLossCause> losses) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, guardTokenHealthBonus,
                    heroBattleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw, defensiveModuleUsed,
                    triggeredCollateralDamage, losses);
        }

        /**
         * {@code pending} narrowed to {@link PendingBattleDecision.SkirmishResolution} — empty
         * unless a Step-7 skirmish resolution is genuinely open. The Step-7 read path's own
         * accessor; mirrors {@link #pendingRetreat}.
         */
        public Optional<PendingBattleDecision.SkirmishResolution> resolvingSkirmish() {
            return pending.filter(p -> p instanceof PendingBattleDecision.SkirmishResolution)
                    .map(p -> (PendingBattleDecision.SkirmishResolution) p);
        }

        /**
         * {@code pending} narrowed to {@link PendingBattleDecision.Retreat} — empty unless a
         * Step-9 retreat is genuinely owed. Mirrors {@link #resolvingSkirmish}.
         */
        public Optional<PendingBattleDecision.Retreat> pendingRetreat() {
            return pending.filter(p -> p instanceof PendingBattleDecision.Retreat)
                    .map(p -> (PendingBattleDecision.Retreat) p);
        }

        /**
         * {@code pending} narrowed to {@link PendingBattleDecision.ExcessUnitLoss} — empty unless
         * excess units are waiting to be destroyed. Mirrors {@link #pendingRetreat}.
         */
        public Optional<PendingBattleDecision.ExcessUnitLoss> pendingExcessUnitLoss() {
            return pending.filter(p -> p instanceof PendingBattleDecision.ExcessUnitLoss)
                    .map(p -> (PendingBattleDecision.ExcessUnitLoss) p);
        }

        /**
         * {@code pending} narrowed to {@link PendingBattleDecision.InstallationSwapOffer} — empty
         * unless a Step-9 close-out swap offer (BW9.15) is genuinely open. Mirrors {@link
         * #pendingRetreat}.
         */
        public Optional<PendingBattleDecision.InstallationSwapOffer> pendingInstallationSwapOffer() {
            return pending.filter(p -> p instanceof PendingBattleDecision.InstallationSwapOffer)
                    .map(p -> (PendingBattleDecision.InstallationSwapOffer) p);
        }

        /**
         * {@code pending} narrowed to {@link PendingBattleDecision.StartOfBattleForcedDestroy} —
         * empty unless a Step-2 forced-destroy choice (D4/BW9.9) is genuinely owed. Mirrors {@link
         * #resolvingSkirmish}/{@link #pendingRetreat}.
         */
        public Optional<PendingBattleDecision.StartOfBattleForcedDestroy> pendingStartOfBattleForcedDestroy() {
            return pending.filter(p -> p instanceof PendingBattleDecision.StartOfBattleForcedDestroy)
                    .map(p -> (PendingBattleDecision.StartOfBattleForcedDestroy) p);
        }

        private Object writeReplace() {
            return new SerialProxy(
                    step, awaiting.orElse(null), order, planet, areaIndex, attacker, defender, skirmishes,
                    pending.orElse(null), battleWideDetector, triggeredSplash, battleWideBonus,
                    guardTokenHealthBonus, heroBattleWideBonus, mustPlayCardsFirstFaceUp.orElse(null),
                    pendingAdaptiveDraw.orElse(null), defensiveModuleUsed, triggeredCollateralDamage, losses);
        }

        private record SerialProxy(
                BattleStep step, BattleSide awaiting, OrderId order, PlanetId planet, int areaIndex,
                PlayerId attacker, PlayerId defender, PVector<Skirmish> skirmishes,
                PendingBattleDecision pending,
                PSet<BattleSide> battleWideDetector, PVector<TriggeredSplash> triggeredSplash,
                PMap<BattleSide, Ability.GrantsBattleWideBonus> battleWideBonus,
                PSet<BattleSide> guardTokenHealthBonus,
                PMap<BattleSide, Ability.GrantsBattleWideBonus> heroBattleWideBonus,
                BattleSide mustPlayCardsFirstFaceUp, AdaptiveStrategyDraw pendingAdaptiveDraw,
                boolean defensiveModuleUsed, PVector<TriggeredCollateralDamage> triggeredCollateralDamage,
                PMap<UnitId, UnitLossCause> losses)
                implements Serializable {
            private Object readResolve() {
                return new BattleFrame(
                        step, Optional.ofNullable(awaiting), order, planet, areaIndex, attacker, defender,
                        skirmishes, Optional.ofNullable(pending), battleWideDetector, triggeredSplash,
                        battleWideBonus, guardTokenHealthBonus, heroBattleWideBonus,
                        Optional.ofNullable(mustPlayCardsFirstFaceUp), Optional.ofNullable(pendingAdaptiveDraw),
                        defensiveModuleUsed, triggeredCollateralDamage, losses);
            }
        }
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): {@code hero}, owned by {@code
     * player}, was just destroyed on {@code planet} and his {@code Ability
     * .OnDestructionDestroyEnemyOnPlanet} has at least one legal enemy target there ({@code
     * engine.query.HeroRetaliationQuery#candidates}) — pushed directly above whatever frame was on
     * top when the destruction happened ({@code Event.HeroRetaliationPending}, folded by whichever
     * decider's own {@code decide} call happened to be running), and popped back to it by {@code
     * Command.ChooseHeroRetaliationTarget}/{@code DeclineHeroRetaliation}. A frame rather than a
     * {@code PendingBattleDecision} facet — unlike every other pending player decision in this file,
     * this one's trigger is not scoped to any single frame type: a hero can die in battle, during
     * Regrouping's base-loss cascade, to a Build order's tech-required destroy cost, or to an Event
     * card, so "whatever's on top" is the only shape general enough to push above. {@code hero} is
     * carried rather than re-derived because the unit is already gone from {@code GameState.units()}
     * by the time this frame exists.
     */
    record HeroRetaliationFrame(PlayerId player, UnitId hero, PlanetId planet) implements Frame {
    }

    /**
     * The terminal frame ({@code WIN-BG-010}): pushed the instant any victory condition fires,
     * replacing whatever was on top of the stack. {@code winners} is a {@code PSet}, not a single
     * {@code PlayerId}, so it covers both {@code WIN-BG-030}'s "tied players share the victory"
     * and {@code WIN-BG-080}'s single-survivor Elimination Victory with the same shape. Once this
     * is the stack's top frame, {@code Decider.decide} refuses every command with {@code
     * Rejection.GameOver}, checked once at the top of the public dispatcher before any
     * command-specific branch runs — its {@code RuleId} comes from {@code resolution.kind()}.
     *
     * <p>Carries the whole {@link VictoryResolution}, not just its {@link VictoryKind} tag, so the
     * explanation {@code Event.GameEnded} delivered survives in state: a client reconnecting
     * through {@code engine.view.PlayerView} after the final event reads why the game ended, not
     * merely that it did. Nothing here is redacted — every fact the resolution carries is public.
     */
    record GameOverFrame(VictoryResolution resolution, PSet<PlayerId> winners) implements Frame {
    }
}
