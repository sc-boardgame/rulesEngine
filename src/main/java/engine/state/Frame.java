package engine.state;

import engine.catalog.Ability;
import java.io.Serializable;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The flow machine's continuation (docs/architecture.md §5): {@code Flow.stack()}'s head is the frame
 * currently being resolved. {@code RegroupingFrame} arrived with M5; {@code BattleFrame} arrived
 * as a deliberately minimal M7.3 stub (docs/plans/m7-mobilize-plan.md's Finding 7) and was
 * reshaped into the real nine-step battle cursor at M8.2 (docs/plans/m8-combat-core-plan.md).
 */
public sealed interface Frame extends Serializable {

    /**
     * {@code SET-BG-*}/{@code GAL-BG-*}'s monotonic ten-step cursor (docs/plans/m6-setup-galaxy-plan.md's
     * M6.2) — mirrors {@code RegroupingFrame}'s own "current step" role exactly: {@code step}
     * starts at {@link SetupStep#DETERMINE_FIRST_PLAYER} and only ever advances forward
     * ({@code Event.SetupStepAdvanced}), never back. The very first frame any game's flow stack
     * ever holds — pushed directly by {@code GameState.newGame}'s bootstrap factory, not by any
     * {@code decide}-side phase-transition event, since a brand-new game has no prior phase to
     * transition from. No {@code player} field, the same reasoning {@code RegroupingFrame} gives:
     * several steps (1, 3, 4, ...) are nobody's individual turn at all, and the steps that
     * genuinely are a turn cycle (2, 5–8) derive whose turn it is from {@code Flow.turnOrder}/
     * {@code Flow.firstPlayer} plus who has already acted this step, never a stored cursor here.
     * Content-free at M6.2: nothing yet decides to emit {@code Event.SetupStepAdvanced} (every
     * step is currently a stub with no automatic advance), the same "skeleton before content"
     * shape {@code RegroupingFrame} had the instant M5.2 landed it — M6.3–M6.8 fill each step in.
     *
     * <p>{@code pendingBaseDecision} (M6.5, {@code GAL-BG-030}/{@code 040}/{@code 080}): present
     * only while {@link SetupStep#PLACE_PLANETS_ROUND_1}/{@link SetupStep#PLACE_PLANETS_ROUND_2}
     * are genuinely mid-turn — the instant a player's {@code Command.PlacePlanet} resolves and he
     * has no base yet, this names him and the planet he just placed, blocking every other
     * player's own {@code Command.PlacePlanet} (mirrors {@code Frame.ExecutionFrame.revealed}'s
     * own "same player must resolve his own sub-turn before anyone else acts" shape) until he
     * resolves it via {@code Command.PlaceBase}/{@code Command.DeclineBasePlacement}. Unlike
     * {@code ExecutionFrame.revealed}, the planet alone can't recover the player once placed —
     * {@code Planet} carries no owner after {@code Event.PlanetPlaced} clears {@code
     * inPlayerHand} (a placed planet belongs to no one; only {@code Base} ownership persists) —
     * so both facts are stored together, not just the planet. Always empty at every other step,
     * the same "meaningless outside its own step" treatment {@code RegroupingFrame.owesDiscard}
     * gets. {@code java.util.Optional} isn't itself {@code Serializable}, so this substitutes the
     * same serialization-proxy pattern {@code ExecutionFrame} already uses.
     *
     * <p>{@code pendingZAxisRoutePlacement} (M6.6, {@code GAL-BG-090}…{@code 120}): a genuine
     * exception to this frame's own "never a stored cursor, always derived" claim above — the one
     * this milestone's design discussion surfaced. Every earlier turn cycle (steps 2, 5, 6) derives
     * "who's still pending" from a persistent state fact (no {@code Player} entry yet; a planet
     * still {@code inPlayerHand}), but {@code GAL-BG-120}'s forced bounce ("not enough slots for
     * both ends → the route returns to the box, neither end placed") leaves *no* footprint at all
     * to derive "already attempted" from afterward. So this is a genuine stored queue, mirroring
     * {@link PlanningFrame#pending}/{@link RegroupingFrame#owesDiscard}'s own precedent for exactly
     * this shape of problem: populated with {@code engine.query.RoundQuery#seatingOrder} the instant
     * {@link SetupStep#PLACE_Z_AXIS_ROUTES} begins ({@code Event.ZAxisRoutePlacementBegan}), with
     * the head removed after each player's own attempt, successful or bounced alike. Empty at every
     * other step. A plain {@code PVector} needs no serialization-proxy treatment of its own (unlike
     * {@code pendingBaseDecision}'s {@code Optional}) — {@code PlanningFrame.pending} already proves
     * {@code PVector} round-trips directly.
     */
    record SetupFrame(
            SetupStep step, Optional<PendingBaseDecision> pendingBaseDecision,
            PVector<PlayerId> pendingZAxisRoutePlacement) implements Frame {

        public SetupFrame(SetupStep step) {
            this(step, Optional.empty(), TreePVector.empty());
        }

        public SetupFrame(SetupStep step, Optional<PendingBaseDecision> pendingBaseDecision) {
            this(step, pendingBaseDecision, TreePVector.empty());
        }

        private Object writeReplace() {
            return new SerialProxy(step, pendingBaseDecision.orElse(null), pendingZAxisRoutePlacement);
        }

        private record SerialProxy(
                SetupStep step, PendingBaseDecision pendingBaseDecision, PVector<PlayerId> pendingZAxisRoutePlacement)
                implements Serializable {
            private Object readResolve() {
                return new SetupFrame(step, Optional.ofNullable(pendingBaseDecision), pendingZAxisRoutePlacement);
            }
        }
    }

    /**
     * {@code GAL-BG-030}/{@code 040}/{@code 080} (M6.5): {@code player} placed {@code planet} and
     * has not yet resolved whether to found his (optional, in round 1; mandatory by round 2 if he
     * still has none) base there — see {@code SetupFrame.pendingBaseDecision}'s own Javadoc.
     */
    record PendingBaseDecision(PlayerId player, PlanetId planet) implements Serializable {
    }

    /**
     * {@code PLAN-BG-020}'s flat, repeating cycle of whose turn is next.
     *
     * <p>{@code pendingPreemptiveActionChoices} (M11.6, Preemptive Action): the seating-order
     * roster of players holding an active Preemptive Action card the instant this round's Planning
     * Phase opened — mirrors {@code Frame.RegroupingFrame.pendingStrategyChoices}'s own "genuine
     * stored cursor, populated once at phase-open" shape exactly. Ordinary {@code
     * Command.PlaceOrder} placement is gated behind this roster being empty ({@code
     * PlanningDecider.decidePlaceOrder}), so a holder's own {@code Command.UsePreemptiveAction}/
     * {@code DeclinePreemptiveAction} must resolve first. Empty for every game with no such card in
     * play, the overwhelmingly common case.
     *
     * <p>{@code pendingUnexpectedActionChoices} (M11.6, Unexpected Action): the mirror-image
     * roster, populated instead the instant {@code pending} empties out (the round's last ordinary
     * placement) rather than at phase-open — {@code PlanningDecider.decidePlaceOrder} computes it
     * inline when it recognizes the schedule is about to close, opening {@code
     * Event.ExecutionPhaseBegan} immediately if empty (the pre-M11.6 shape) or pausing on {@code
     * Event.PlanningPhaseCloseChoicesOpened} otherwise. {@code Command.UseUnexpectedAction}/{@code
     * DeclineUnexpectedAction} each check, once they remove their own player, whether the roster is
     * now empty — opening {@code Event.ExecutionPhaseBegan} in the same command if so.
     */
    record PlanningFrame(
            PVector<PlayerId> pending,
            PSet<PlayerId> pendingPreemptiveActionChoices,
            PSet<PlayerId> pendingUnexpectedActionChoices) implements Frame {

        /** Both rosters empty — the shape every pre-M11.6 call site used. */
        public PlanningFrame(PVector<PlayerId> pending) {
            this(pending, HashTreePSet.empty(), HashTreePSet.empty());
        }

        /** {@code pendingUnexpectedActionChoices} empty — the shape {@code Event.PlanningPhaseBegan} installs fresh. */
        public PlanningFrame(PVector<PlayerId> pending, PSet<PlayerId> pendingPreemptiveActionChoices) {
            this(pending, pendingPreemptiveActionChoices, HashTreePSet.empty());
        }

        /** {@code this} with {@code pending} replaced — every other field carried over verbatim. */
        public PlanningFrame withPending(PVector<PlayerId> pending) {
            return new PlanningFrame(pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices);
        }

        /** {@code this} with {@code pendingPreemptiveActionChoices} replaced — every other field carried over verbatim. */
        public PlanningFrame withPendingPreemptiveActionChoices(PSet<PlayerId> pendingPreemptiveActionChoices) {
            return new PlanningFrame(pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices);
        }

        /** {@code this} with {@code pendingUnexpectedActionChoices} replaced — every other field carried over verbatim. */
        public PlanningFrame withPendingUnexpectedActionChoices(PSet<PlayerId> pendingUnexpectedActionChoices) {
            return new PlanningFrame(pending, pendingPreemptiveActionChoices, pendingUnexpectedActionChoices);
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
     */
    record ExecutionFrame(PlayerId current, Optional<OrderId> revealed) implements Frame {

        private Object writeReplace() {
            return new SerialProxy(current, revealed.orElse(null));
        }

        private record SerialProxy(PlayerId current, OrderId revealed) implements Serializable {
            private Object readResolve() {
                return new ExecutionFrame(current, Optional.ofNullable(revealed));
            }
        }
    }

    /**
     * A Build order's monotonic sub-step cursor ({@code BLD-BG-020}/{@code BLD-BG-030}), pushed
     * above the {@code ExecutionFrame} it belongs to by {@code Event.BuildingStarted} (once
     * {@code Command.ExecuteOrder} commits to executing a Build order whose sub-steps are opened)
     * and popped by {@code Event.OrderReturned}, whenever this order's turn concludes. {@code step}
     * only ever advances forward ({@code Event.BuildStepAdvanced}), never back.
     *
     * <p>No {@code player} field: this frame's entire lifetime is bounded within one player's
     * turn — the enclosing {@code ExecutionFrame.current} never changes while it's open, since
     * {@code current} only advances via {@code Event.ExecutionTurnAdvanced}, which fires exactly
     * alongside the same {@code Event.OrderReturned} that pops this frame. Storing {@code player}
     * again here would duplicate {@code ExecutionFrame.current} with nothing enforcing the two
     * stay in sync — the same "cursor, not stored roster" property {@code ExecutionFrame} itself
     * is already designed around. Anything folding/deciding against this frame reads "which
     * player" off the enclosing {@code ExecutionFrame} on the stack instead.
     *
     * <p>{@code unitsBuilt}/{@code baseBuilt}/{@code buildingPurchased}/{@code modulePurchased}
     * (M4.5) are this order's running per-sub-step tallies — facts with no other home, since
     * none of {@code Unit}/{@code Base}/{@code Player.buildingLevels}/{@code Player.moduleCounts}
     * record *which order* built them. {@code unitsBuilt} bounds {@code RuleId.UNIT_BG_030}'s
     * unit build limit across however many {@code Command.BuildUnit}s this order issues while
     * {@code step} is {@code BuildStep.UNITS}; {@code baseBuilt}/{@code buildingPurchased}/
     * {@code modulePurchased} enforce {@code RuleId.BLD_BG_120}/{@code BLD_BG_150}'s "at most one
     * base, one building, and one module per order" independently of each other. All four start
     * at their zero value when {@code Event.BuildingStarted} pushes this frame and only ever move
     * forward, mirroring {@code step} itself; {@code Event.BuildStepAdvanced} carries them over
     * unchanged.
     *
     * <p>{@code specialDiscountUsed} (M10.4, {@code SPO-BG-060}): whether this order's one-resource
     * purchase discount has already been claimed — legal at most once per order, the same "genuine
     * stored cursor, nothing else derives it" reasoning {@code Frame.BattleFrame.battleWideDetector}
     * gives its own once-per-battle grant. Always {@code false} for an ordinary (non-special)
     * order, which never offers the discount at all.
     */
    record BuildFrame(
            BuildStep step,
            OrderId order,
            PlanetId planet,
            int unitsBuilt,
            boolean baseBuilt,
            boolean buildingPurchased,
            boolean modulePurchased,
            boolean specialDiscountUsed
    ) implements Frame {
    }

    /**
     * {@code RND-BG-020}'s third phase, replacing the {@code ExecutionFrame} once the Execution
     * Phase's last order returns ({@code Event.RegroupingPhaseBegan}) — {@code RuleId.REGR_BG_010}'s
     * monotonic ten-step cursor, mirroring {@code BuildFrame}'s "current step" role. {@code step}
     * starts at {@link RegroupingStep#DESTROY_BASES_AND_TRANSPORTS} and only ever advances forward
     * ({@code Event.RegroupingStepAdvanced}), same as {@code BuildFrame.step}. No {@code player}
     * field: unlike {@code ExecutionFrame}/{@code PlanningFrame}, Regrouping's automatic steps
     * (1–7) are not any one player's turn at all (docs/plans/m5-regrouping-plan.md Finding 6).
     * Step 8's turn cycle (M5.5, {@code RuleId.REGR_BG_140}) doesn't add a stored cursor field
     * here either, despite being genuinely interactive: whose turn it is is always exactly
     * whoever, in seating order, still holds an {@code EventCardLocation.Revealed} card
     * ({@code engine.query.EventCardTurnQuery#currentPlayer}) — fully derivable from {@code
     * GameState.eventCards()} alone, the same "derive, don't materialize" reasoning that already
     * keeps {@code ExecutionFrame} from storing a full turn-order vector. Step 9's hand-limit
     * discard roster ({@code owesDiscard}, M5.6) is the one exception: unlike Step 8's turn
     * cursor, "who still owes a discard" is not recoverable from any other state once a player's
     * hand already sits at or under his limit — {@code RegroupingDecider} computes the roster once
     * (per {@code Catalog.combatCardHandLimit}) the instant Step 9 opens, and it can only ever
     * shrink from there ({@code Command.DiscardCombatCards}/{@code Event.HandLimitSatisfied}).
     * Meaningless (always empty) at every other step; the single-argument constructor below is the
     * convenience every caller outside Step 9 itself uses.
     */
    record RegroupingFrame(RegroupingStep step, PSet<PlayerId> owesDiscard, PSet<PlayerId> pendingStrategyChoices)
            implements Frame {

        /** {@code owesDiscard}/{@code pendingStrategyChoices} both empty — the shape every pre-M11.2 call site used. */
        public RegroupingFrame(RegroupingStep step) {
            this(step, HashTreePSet.empty(), HashTreePSet.empty());
        }

        /** {@code pendingStrategyChoices} empty — the shape every pre-M11.2 call site used. */
        public RegroupingFrame(RegroupingStep step, PSet<PlayerId> owesDiscard) {
            this(step, owesDiscard, HashTreePSet.empty());
        }

        /**
         * {@code this} with {@code owesDiscard} replaced — every other field carried over
         * verbatim.
         */
        public RegroupingFrame withOwesDiscard(PSet<PlayerId> owesDiscard) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices);
        }

        /**
         * {@code this} with {@code pendingStrategyChoices} replaced — every other field carried
         * over verbatim (M11.2, Finding 3's Regrouping-phase-open cascade step).
         */
        public RegroupingFrame withPendingStrategyChoices(PSet<PlayerId> pendingStrategyChoices) {
            return new RegroupingFrame(step, owesDiscard, pendingStrategyChoices);
        }
    }

    /**
     * A Mobilize order's Move Units step ({@code MOB-BG-010}/{@code 020}), pushed above the
     * {@code ExecutionFrame} it belongs to by {@code Event.MobilizationStarted} (once {@code
     * Command.ExecuteOrder} commits to executing a Mobilize order) and popped by {@code
     * Event.OrderReturned}, mirroring {@code Frame.BuildFrame}'s own push/pop lifecycle exactly
     * (docs/plans/m7-mobilize-plan.md's M7.1). No {@code step} field, unlike {@code BuildFrame}:
     * Move Units is a Mobilize order's only interactive sub-step — {@code MOB-BG-020}'s second
     * step, Resolve Battle, has no player-facing sub-step of its own, and is resolved
     * automatically by {@code Command.PassMobilizeStep} (M7.3) rather than via its own cursor
     * value here. No {@code player} field either, the same reasoning {@code BuildFrame} gives:
     * this frame's entire lifetime is bounded within one player's turn, so the enclosing {@code
     * ExecutionFrame.current} is always read off the stack rather than duplicated here.
     *
     * <p>{@code recallUsed} (M9.5, {@code KEY-BG-130}): whether {@code Command.UseRecall} has
     * already fired this Mobilize order — Recall's own printed ability is usable at most once per
     * order, the same "genuine stored cursor, nothing else derives it" reasoning {@code
     * Frame.BattleFrame.battleWideDetector} gives its own once-per-battle grant.
     *
     * <p>{@code movedThisOrder} (gap-fix, {@code MOB-BG-030}/{@code 040}/{@code KEY-BG-130}): the
     * units already relocated (by {@code Command.MoveUnit}, {@code TransportUnit}, or {@code
     * UseRecall}) during this order's Move Units step. A unit may be relocated at most once per
     * order — closing a transport-then-move chain that would otherwise bypass Air Support's
     * Limited Orbital Defense ({@code MOD-BG-060}) by transporting into an undefended area and
     * then walking into the protected one — since neither intra-planet movement nor transporting
     * has any adjacency constraint (any area reachable in one command), a second hop for the same
     * unit could never reach a final position a single command couldn't already reach directly.
     */
    record MobilizeFrame(OrderId order, PlanetId planet, boolean recallUsed, PSet<UnitId> movedThisOrder)
            implements Frame {

        /** {@code recallUsed} false, {@code movedThisOrder} empty — the shape every pre-M9.5 call site used. */
        public MobilizeFrame(OrderId order, PlanetId planet) {
            this(order, planet, false, HashTreePSet.empty());
        }

        /** {@code movedThisOrder} empty — the shape every pre-gap-fix call site used. */
        public MobilizeFrame(OrderId order, PlanetId planet, boolean recallUsed) {
            this(order, planet, recallUsed, HashTreePSet.empty());
        }

        public MobilizeFrame withMovedThisOrder(PSet<UnitId> movedThisOrder) {
            return new MobilizeFrame(order, planet, recallUsed, movedThisOrder);
        }
    }

    /**
     * A Research order's cursor (M10.2, {@code RCH-BG-020}'s remaining two sub-steps), pushed
     * above the {@code Frame.ExecutionFrame} it belongs to by {@code Event.ResearchStarted} (
     * {@code Command.ExecuteOrder} commits unconditionally, mirroring {@code Frame.MobilizeFrame}
     * — {@code RCH-BG-010}'s only precondition already gated placement, not execution, docs/plans/m10-research-modules-buildings-plan.md's
     * Decision 7) and popped by {@code Event.OrderReturned}, mirroring {@code Frame.BuildFrame}'s
     * own push/pop lifecycle. No {@code player} field, the same reasoning {@code BuildFrame}/
     * {@code MobilizeFrame} give: this frame's entire lifetime is bounded within one player's turn.
     *
     * <p>{@code step} names which of Step 2 (Combat-card draw, {@code RCH-BG-040}) or Step 3
     * (technology purchase, {@code RCH-BG-050}) is currently open — Step 1's mandatory Event-card
     * draw never gets a cursor value of its own, having already happened by the time this frame
     * exists. Unlike {@code BuildStep}, neither sub-step allows repeated action: each is a single,
     * all-or-nothing move ("may draw three Combat cards"/"may purchase one technology"), so
     * resolving either one — by acting or by {@code Command.PassResearchStep} declining — advances
     * {@code step} (or, at {@code ResearchStep.TECHNOLOGY}, closes a non-special order outright) in
     * the same {@code decide} call; no further per-order tally field is needed the way {@code
     * BuildFrame.unitsBuilt}/{@code buildingPurchased} track repeatable/once-only Build actions.
     *
     * <p>{@code purchasedCombatDeckCards} (M10.4, {@code SPO-BG-110}): the {@code CardId}s a
     * technology purchase this order routed to the Combat deck ({@code TechnologyDestination.
     * COMBAT_DECK}) — a fact with no other home, since nothing else records *which order* gained a
     * given card (mirrors {@code BuildFrame.unitsBuilt}'s own reasoning). Only ever populated for a
     * special order ({@code order.special()}); empty for an ordinary order, or for a special order
     * whose purchase (if any) routed to the play area instead, or that purchased nothing at all —
     * every case where {@link engine.command.Command.ChooseSpecialResearchCapability}'s own {@code
     * TECH_CARD_TO_HAND} option has nothing to name.
     */
    record ResearchFrame(
            OrderId order, PlanetId planet, ResearchStep step, PSet<CardId> purchasedCombatDeckCards)
            implements Frame {

        /**
         * {@code step} starts at {@link ResearchStep#COMBAT_CARDS}, {@code purchasedCombatDeckCards}
         * empty — the shape {@code Event.ResearchStarted} always pushes.
         */
        public ResearchFrame(OrderId order, PlanetId planet) {
            this(order, planet, ResearchStep.COMBAT_CARDS, HashTreePSet.empty());
        }
    }

    /**
     * {@code BTL-BG-010}'s nine-step battle cursor (M8.2, docs/plans/m8-combat-core-plan.md's
     * Decision 3/6): pushed above the open {@code Frame.MobilizeFrame} by {@code
     * Event.OrderTokenPlacedInBattle} the instant {@code Command.PassMobilizeStep} finds {@code
     * attacker}'s units coexisting with {@code defender}'s in {@code areaIndex} of {@code planet}
     * (Move Units having just closed out, {@code MOB-BG-010}/{@code 060}), and popped again once
     * the battle concludes ({@code BTL-BG-320}). {@code step} only ever advances forward ({@code
     * Event.BattleStepAdvanced}), mirroring {@code BuildFrame.step}/{@code RegroupingFrame.step}
     * exactly; {@link BattleStep#START_OF_BATTLE_ABILITIES}/{@link BattleStep#RESOLVE_SPLASH_DAMAGE}
     * (steps 2, 8) were content-free through M8, real as of M9.5/M9.7 respectively. {@code
     * awaiting}, present only once a step genuinely
     * needs one side's input (M8.3 onward — every M8.2 step is fully automatic), names whose turn
     * it is without a separate "request" type, the same "read off the frame, don't restate"
     * reasoning {@code ExecutionFrame.revealed} already follows (docs/architecture.md §5). {@code
     * skirmishes} is {@code RuleId.CBT_BG_020}'s own "a battle consists of one or more skirmishes,
     * each an individual engagement resolved by the play of Combat cards" — empty throughout M8.2;
     * M8.3's {@code Command.PairSkirmish}/{@code UnpairSkirmish}/{@code ConfirmArrangement} are
     * its first producers.
     *
     * <p>Replaces the M7.3 stub wholesale (docs/plans/m7-mobilize-plan.md's Decision 6): that
     * shape carried no step cursor and was pushed/popped within a single {@code decide} call by
     * the now-deleted {@code Event.BattleStarted}/{@code BattleStubResolved} pair. M8.2 keeps the
     * same "never left genuinely open across commands" shape for now — the frame still closes out
     * within {@code Command.PassMobilizeStep}'s own {@code decide} call via a temporary
     * short-circuit (docs/plans/m8-combat-core-plan.md's M8.2 sub-milestone) — but the real
     * step-by-step battle M8.3 onward opens for real is exactly this reshaped frame, not a new one.
     *
     * <p>{@code java.util.Optional} isn't itself {@code Serializable}, so {@code awaiting}
     * substitutes the same serialization-proxy pattern {@code ExecutionFrame}/{@code SetupFrame}
     * already use.
     *
     * <p>{@code pending} ({@code Optional<PendingBattleDecision>}): the one player decision this
     * battle is genuinely paused on, if any — see {@link PendingBattleDecision} for the two
     * variants (a skirmish's own Step-7 resolution, or a Step-9 retreat) and why they don't split
     * into more. Consolidates what M8.5 through M9.4 each shipped as their own dedicated {@code
     * Optional<...>} field directly on this record ({@code pendingResolution}/{@code
     * pendingCancelReplacement}/{@code pendingEndOfDestroyUnitsChoice}/{@code
     * pendingCloakWithdrawal}/{@code pendingRetreat}) — see {@code
     * docs/plans/m9-combat-cards-keywords-plan.md}'s "Standalone fixes" for the consolidation's own
     * history and rationale. Empty outside Steps 7/9; {@code Command.ResolveSkirmish} refuses to
     * open a second skirmish while a {@link PendingBattleDecision.SkirmishResolution} is present
     * ({@code RuleId.BTL_BG_130}), so at most one is ever open at a time.
     *
     * <p>{@code battleWideDetector} (M9.5, {@code BTL-BG-030}): the {@link BattleSide}s that have
     * triggered a whole-battle Detector grant (Observers/Scanner Sweep) — unlike a Combat card's
     * own {@code Ability.GrantsDetector}, which only ever covers the one skirmish it was played
     * into, these two Technology cards' own printed text grants Detector to every one of the
     * triggering side's units for the <em>rest of the battle</em>, so it has to persist across
     * skirmishes rather than being recomputed per skirmish the way every other Step-7 ability list
     * already is. Empty until Step 2's {@code Command.UseStartOfBattleAbility} sets it; never
     * cleared again once set (the battle is the whole scope of the grant).
     *
     * <p>{@code triggeredSplash} (M9.7, {@code KEY-BG-140}/{@code KEY-BG-170}): every splash-damage
     * casualty obligation accumulated so far this battle — see {@code engine.state.TriggeredSplash}
     * — held face-up "near the battle" ({@code BTL-BG-230}'s own exception to the ordinary Step 6/7
     * discard) from the skirmish that triggered it until {@code BTL-BG-240} resolves it at Step 8.
     * One field serves both roles (battle-wide accumulator through Steps 4—7, then a resolution
     * queue at Step 8) rather than a separate pair: it only ever grows while {@code step} is before
     * {@code RESOLVE_SPLASH_DAMAGE} and only ever shrinks once {@code step} reaches it, two phases
     * of this same battle that never overlap.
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
            Optional<BattleSide> mustPlayCardsFirstFaceUp,
            Optional<AdaptiveStrategyDraw> pendingAdaptiveDraw
    ) implements Frame {

        /**
         * {@code awaiting} empty, {@code skirmishes} empty, {@code pending} empty, {@code
         * battleWideDetector} empty — the shape a battle's own {@code Event.OrderTokenPlacedInBattle}
         * pushes fresh at Step 1, before anything else about it is known. Every other field
         * combination is reached from here via the {@code withX} methods below, not via a second
         * constructor: a record this wide once grew a telescoping constructor per milestone that
         * added a new pending cursor (M8.5 through M9.5) until updating just one field meant
         * re-listing all fourteen positionally — the exact shape that let a short-cut constructor
         * "silently drop" a newly-added field, the failure {@link PendingBattleDecision}'s own
         * consolidation closes off structurally. A {@code withX} always copies every other field
         * from {@code this}, so that failure mode can't recur. {@code battleWideBonus}/{@code
         * mustPlayCardsFirstFaceUp} (M11.1) start empty the same way — nothing sets either until a
         * player uses Flawless Defense/Attack Plan or Advanced Reconnaissance during Step 2. {@code
         * pendingAdaptiveDraw} (M11.2) starts empty the same way — nothing sets it until a player
         * uses Adaptive Strategy during Step 6.
         */
        public BattleFrame(
                BattleStep step, OrderId order, PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender) {
            this(step, Optional.empty(), order, planet, areaIndex, attacker, defender, TreePVector.empty(),
                    Optional.empty(), HashTreePSet.empty(), TreePVector.empty(), HashTreePMap.empty(),
                    Optional.empty(), Optional.empty());
        }

        /** {@code this} with {@code step} replaced — every other field carried over verbatim. */
        public BattleFrame withStep(BattleStep step) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw);
        }

        /** {@code this} with {@code awaiting} replaced — every other field carried over verbatim. */
        public BattleFrame withAwaiting(Optional<BattleSide> awaiting) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw);
        }

        /** {@code this} with {@code skirmishes} replaced — every other field carried over verbatim. */
        public BattleFrame withSkirmishes(PVector<Skirmish> skirmishes) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw);
        }

        /** {@code this} with {@code pending} replaced — every other field carried over verbatim. */
        public BattleFrame withPending(Optional<PendingBattleDecision> pending) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw);
        }

        /** {@code this} with {@code battleWideDetector} replaced — every other field carried over verbatim. */
        public BattleFrame withBattleWideDetector(PSet<BattleSide> battleWideDetector) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw);
        }

        /** {@code this} with {@code triggeredSplash} replaced — every other field carried over verbatim. */
        public BattleFrame withTriggeredSplash(PVector<TriggeredSplash> triggeredSplash) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw);
        }

        /**
         * {@code this} with {@code battleWideBonus} replaced — every other field carried over
         * verbatim (M11.1, Flawless Defense/Attack Plan).
         */
        public BattleFrame withBattleWideBonus(PMap<BattleSide, Ability.GrantsBattleWideBonus> battleWideBonus) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw);
        }

        /**
         * {@code this} with {@code mustPlayCardsFirstFaceUp} replaced — every other field carried
         * over verbatim (M11.1, Advanced Reconnaissance).
         */
        public BattleFrame withMustPlayCardsFirstFaceUp(Optional<BattleSide> mustPlayCardsFirstFaceUp) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw);
        }

        /**
         * {@code this} with {@code pendingAdaptiveDraw} replaced — every other field carried over
         * verbatim (M11.2, Adaptive Strategy).
         */
        public BattleFrame withPendingAdaptiveDraw(Optional<AdaptiveStrategyDraw> pendingAdaptiveDraw) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pending,
                    battleWideDetector, triggeredSplash, battleWideBonus, mustPlayCardsFirstFaceUp, pendingAdaptiveDraw);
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

        private Object writeReplace() {
            return new SerialProxy(
                    step, awaiting.orElse(null), order, planet, areaIndex, attacker, defender, skirmishes,
                    pending.orElse(null), battleWideDetector, triggeredSplash, battleWideBonus,
                    mustPlayCardsFirstFaceUp.orElse(null), pendingAdaptiveDraw.orElse(null));
        }

        private record SerialProxy(
                BattleStep step, BattleSide awaiting, OrderId order, PlanetId planet, int areaIndex,
                PlayerId attacker, PlayerId defender, PVector<Skirmish> skirmishes,
                PendingBattleDecision pending,
                PSet<BattleSide> battleWideDetector, PVector<TriggeredSplash> triggeredSplash,
                PMap<BattleSide, Ability.GrantsBattleWideBonus> battleWideBonus,
                BattleSide mustPlayCardsFirstFaceUp, AdaptiveStrategyDraw pendingAdaptiveDraw) implements Serializable {
            private Object readResolve() {
                return new BattleFrame(
                        step, Optional.ofNullable(awaiting), order, planet, areaIndex, attacker, defender,
                        skirmishes, Optional.ofNullable(pending), battleWideDetector, triggeredSplash,
                        battleWideBonus, Optional.ofNullable(mustPlayCardsFirstFaceUp),
                        Optional.ofNullable(pendingAdaptiveDraw));
            }
        }
    }

    /**
     * The terminal frame ({@code WIN-BG-010}): pushed the instant any victory condition fires,
     * replacing whatever was on top of the stack. {@code winners} is a {@code PSet}, not a single
     * {@code PlayerId}, so it covers both {@code WIN-BG-030}'s "tied players share the victory" and
     * {@code WIN-BG-080}'s single-survivor Elimination Victory with the same shape
     * (docs/plans/m5-regrouping-plan.md's "Decisions locked in" #1). Once this is the stack's top frame, {@code
     * Decider.decide} refuses every command with {@code Rejection.GameOver}, checked once at the top
     * of the public dispatcher — the same seam {@code resolveObstruction} (M4.7) already occupies —
     * before any command-specific branch runs. Introduced at M5.2 even though nothing pushed it for
     * real until M5.4's Normal Victory check (Steps 5–7 fold {@code Event.GameEnded} directly into
     * this frame once a player crosses the conquest-point threshold) — every later sub-milestone
     * (End-game Victory, Elimination Victory) can rely on the guard already being live, the same
     * reasoning M4.2 introduced {@code ExecutionFrame} before M4.3–M4.7 filled in its real behavior.
     */
    record GameOverFrame(VictoryKind kind, PSet<PlayerId> winners) implements Frame {
    }
}
