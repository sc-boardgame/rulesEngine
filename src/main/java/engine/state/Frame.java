package engine.state;

import java.io.Serializable;
import java.util.Optional;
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

    /** {@code PLAN-BG-020}'s flat, repeating cycle of whose turn is next. */
    record PlanningFrame(PVector<PlayerId> pending) implements Frame {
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
     */
    record BuildFrame(
            BuildStep step,
            OrderId order,
            PlanetId planet,
            int unitsBuilt,
            boolean baseBuilt,
            boolean buildingPurchased,
            boolean modulePurchased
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
    record RegroupingFrame(RegroupingStep step, PSet<PlayerId> owesDiscard) implements Frame {

        public RegroupingFrame(RegroupingStep step) {
            this(step, HashTreePSet.empty());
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
     */
    record MobilizeFrame(OrderId order, PlanetId planet, boolean recallUsed) implements Frame {

        /** {@code recallUsed} false — the shape every pre-M9.5 call site used. */
        public MobilizeFrame(OrderId order, PlanetId planet) {
            this(order, planet, false);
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
     * <p>{@code pendingResolution} (M8.5, {@code RuleId.BTL_BG_130}/{@code RuleId.BTL_BG_200}): present only
     * while the skirmish at {@link PendingSkirmishResolution#skirmishIndex} is mid Step-7
     * resolution and at least one side still owes {@code GVF-BG-040}'s "the controller of those
     * supporting units chooses which" target choice — a genuine stored cursor, the same exception
     * {@code SetupFrame.pendingZAxisRoutePlacement}'s own Javadoc argues for: once {@code
     * Command.ResolveSkirmish} reveals cards and computes both sides' final values, nothing else
     * in state records which side(s) still owe a choice or which skirmish is admitting one at all
     * — {@code engine.query.BattleQuery.isSkirmishResolved} derives "already fully resolved" from
     * the skirmish's own now-emptied {@code Skirmish.CardPlacement} instead of a second stored
     * flag, but the mid-resolution "awaiting a choice" moment has no such footprint to derive from.
     * Empty at every other step, and empty again the instant the pending skirmish's last choice
     * closes it out ({@code Event.SkirmishResolved}).
     *
     * <p>{@code pendingCancelReplacement} (M9.3, {@code RuleId.KEY_BG_050}): present only while the
     * skirmish at {@link PendingCancelReplacement#skirmishIndex} has had its {@code
     * CombatCardSlot.STANDARD} card canceled ({@code KEY-BG-050} **Cancel**, e.g. Hallucination) and
     * the affected side(s) still owe a replacement standard card — Hallucination's own "he must play
     * a new one, from his choice of his hand or the top of his deck" is exactly {@code
     * Command.PlaceStandardCard}/{@code PlaceCombatCardFromDeck} reused outside their ordinary {@link
     * BattleStep#PLACE_COMBAT_CARDS} context. The same genuine-stored-cursor reasoning {@code
     * pendingResolution} already gives: once a card is canceled, nothing else in state records who
     * still owes a replacement. Mutually exclusive with {@code pendingResolution}/{@code
     * pendingEndOfDestroyUnitsChoice} in practice — {@code Command.ResolveSkirmish} refuses to open a
     * second skirmish while any of the three are outstanding — so the short, field-defaulting
     * constructors below never observably clobber one for another.
     *
     * <p>{@code pendingEndOfDestroyUnitsChoice} (M9.3, {@code BTL-BG-210}): present only while the
     * skirmish at {@link PendingEndOfDestroyUnitsChoice#skirmishIndex} is mid its own end-of-
     * Destroy-Units-step abilities (Spawn Broodling) and the side opposing {@code abilityOwner}
     * still owes {@code Command.ChooseEndOfDestroyUnitsCasualty}. Empty at every other time, cleared
     * once that choice resolves, the same shape {@code pendingResolution} already establishes for
     * {@code GVF-BG-040}'s own mid-skirmish choice.
     *
     * <p>{@code pendingCloakWithdrawal} (M9.4, {@code RuleId.KEY_BG_020}): present only while the
     * skirmish at {@link PendingCloakWithdrawal#skirmishIndex} has a unit that would have been
     * destroyed but is cloaked and undetected — {@code awaitingWithdrawal} names, per {@link
     * BattleSide} still owing a decision, exactly which of that side's own units is up for {@code
     * Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal}. A genuine stored cursor for the
     * same reason {@code pendingResolution}/{@code pendingEndOfDestroyUnitsChoice} are: once a
     * destruction is diverted into a withdrawal decision instead of an {@code Event.UnitDestroyed},
     * nothing else in state records which unit that was or who still owes the choice. Unlike those
     * two (each scoped to a single side at a time), both sides can genuinely owe an independent
     * cloak decision for the very same skirmish simultaneously (each side's own front line
     * destroying the other's, both cloaked) — hence a map rather than a single {@code BattleSide}/
     * {@code UnitId} pair.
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
     * One field serves both roles (battle-wide accumulator through Steps 4–7, then a resolution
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
            Optional<PendingSkirmishResolution> pendingResolution,
            Optional<PendingRetreat> pendingRetreat,
            Optional<PendingCancelReplacement> pendingCancelReplacement,
            Optional<PendingEndOfDestroyUnitsChoice> pendingEndOfDestroyUnitsChoice,
            Optional<PendingCloakWithdrawal> pendingCloakWithdrawal,
            PSet<BattleSide> battleWideDetector,
            PVector<TriggeredSplash> triggeredSplash
    ) implements Frame {

        /**
         * {@code awaiting} empty, {@code skirmishes} empty, every pending field empty, {@code
         * battleWideDetector} empty — the shape a battle's own {@code Event.OrderTokenPlacedInBattle}
         * pushes fresh at Step 1, before anything else about it is known. Every other field
         * combination is reached from here via the {@code withX} methods below, not via a second
         * constructor: a record this wide grew a telescoping constructor per milestone that added a
         * new pending cursor (M8.5 through M9.5) until updating just one field meant re-listing all
         * fourteen positionally — the exact shape that let a short-cut constructor "silently drop" a
         * newly-added field, as more than one caller below is careful to avoid. A {@code withX}
         * always copies every other field from {@code this}, so that failure mode can't recur.
         */
        public BattleFrame(
                BattleStep step, OrderId order, PlanetId planet, int areaIndex, PlayerId attacker, PlayerId defender) {
            this(step, Optional.empty(), order, planet, areaIndex, attacker, defender, TreePVector.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    HashTreePSet.empty(), TreePVector.empty());
        }

        /** {@code this} with {@code step} replaced — every other field carried over verbatim. */
        public BattleFrame withStep(BattleStep step) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        /** {@code this} with {@code awaiting} replaced — every other field carried over verbatim. */
        public BattleFrame withAwaiting(Optional<BattleSide> awaiting) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        /** {@code this} with {@code skirmishes} replaced — every other field carried over verbatim. */
        public BattleFrame withSkirmishes(PVector<Skirmish> skirmishes) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        /** {@code this} with {@code pendingResolution} replaced — every other field carried over verbatim. */
        public BattleFrame withPendingResolution(Optional<PendingSkirmishResolution> pendingResolution) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        /** {@code this} with {@code pendingRetreat} replaced — every other field carried over verbatim. */
        public BattleFrame withPendingRetreat(Optional<PendingRetreat> pendingRetreat) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        /** {@code this} with {@code pendingCancelReplacement} replaced — every other field carried over verbatim. */
        public BattleFrame withPendingCancelReplacement(Optional<PendingCancelReplacement> pendingCancelReplacement) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        /** {@code this} with {@code pendingEndOfDestroyUnitsChoice} replaced — every other field carried over verbatim. */
        public BattleFrame withPendingEndOfDestroyUnitsChoice(
                Optional<PendingEndOfDestroyUnitsChoice> pendingEndOfDestroyUnitsChoice) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        /** {@code this} with {@code pendingCloakWithdrawal} replaced — every other field carried over verbatim. */
        public BattleFrame withPendingCloakWithdrawal(Optional<PendingCloakWithdrawal> pendingCloakWithdrawal) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        /** {@code this} with {@code battleWideDetector} replaced — every other field carried over verbatim. */
        public BattleFrame withBattleWideDetector(PSet<BattleSide> battleWideDetector) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        /** {@code this} with {@code triggeredSplash} replaced — every other field carried over verbatim. */
        public BattleFrame withTriggeredSplash(PVector<TriggeredSplash> triggeredSplash) {
            return new BattleFrame(
                    step, awaiting, order, planet, areaIndex, attacker, defender, skirmishes, pendingResolution,
                    pendingRetreat, pendingCancelReplacement, pendingEndOfDestroyUnitsChoice, pendingCloakWithdrawal,
                    battleWideDetector, triggeredSplash);
        }

        private Object writeReplace() {
            return new SerialProxy(
                    step, awaiting.orElse(null), order, planet, areaIndex, attacker, defender, skirmishes,
                    pendingResolution.orElse(null), pendingRetreat.orElse(null),
                    pendingCancelReplacement.orElse(null), pendingEndOfDestroyUnitsChoice.orElse(null),
                    pendingCloakWithdrawal.orElse(null), battleWideDetector, triggeredSplash);
        }

        private record SerialProxy(
                BattleStep step, BattleSide awaiting, OrderId order, PlanetId planet, int areaIndex,
                PlayerId attacker, PlayerId defender, PVector<Skirmish> skirmishes,
                PendingSkirmishResolution pendingResolution, PendingRetreat pendingRetreat,
                PendingCancelReplacement pendingCancelReplacement,
                PendingEndOfDestroyUnitsChoice pendingEndOfDestroyUnitsChoice,
                PendingCloakWithdrawal pendingCloakWithdrawal,
                PSet<BattleSide> battleWideDetector, PVector<TriggeredSplash> triggeredSplash) implements Serializable {
            private Object readResolve() {
                return new BattleFrame(
                        step, Optional.ofNullable(awaiting), order, planet, areaIndex, attacker, defender,
                        skirmishes, Optional.ofNullable(pendingResolution), Optional.ofNullable(pendingRetreat),
                        Optional.ofNullable(pendingCancelReplacement),
                        Optional.ofNullable(pendingEndOfDestroyUnitsChoice),
                        Optional.ofNullable(pendingCloakWithdrawal), battleWideDetector, triggeredSplash);
            }
        }
    }

    /**
     * {@code RuleId.GVF_BG_040} (M8.5): the skirmish at {@code skirmishIndex} has revealed its
     * cards and computed both sides' final values, but {@code awaitingChoice} still names one or
     * both {@link BattleSide}s whose controller owns a supporting unit {@code
     * Command.ChooseSkirmishTarget} must name before the skirmish's destruction/discard can be
     * finalized ({@code Event.SkirmishResolved}). See {@code Frame.BattleFrame.pendingResolution}.
     */
    record PendingSkirmishResolution(int skirmishIndex, PSet<BattleSide> awaitingChoice) implements Serializable {
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_290} (M8.6, Step 9): {@code side} owes a
     * retreat of exactly {@code requiredCount} of his own units currently in the contested area —
     * either {@code BTL-BG-290}'s full mandatory retreat (every surviving attacking unit, when the
     * defender also has survivors) or {@code BTL-BG-260}'s narrower excess-only retreat (just
     * enough attacking units to bring the area back within its printed unit limit, the attacker's
     * own choice of which). A genuine stored cursor for the same reason {@code
     * pendingResolution} is: once {@code Event.BattleOutcomeDetermined} classifies the outcome,
     * nothing else in state records who still owes a retreat or how many units it covers — {@code
     * Command.Retreat} reads this back to validate itself, and it is never populated when the
     * battle closes with no retreat owed at all ({@code BTL-BG-270}/{@code 280}).
     */
    record PendingRetreat(BattleSide side, int requiredCount) implements Serializable {
    }

    /**
     * {@code RuleId.KEY_BG_050} (M9.3): the skirmish at {@code skirmishIndex} has had its {@code
     * CombatCardSlot.STANDARD} card canceled for every side named in {@code awaitingReplacement} —
     * each must place a new standard card ({@code Command.PlaceStandardCard}/{@code
     * PlaceCombatCardFromDeck}) before Step 7 resolution of that skirmish can continue. See {@code
     * Frame.BattleFrame.pendingCancelReplacement}.
     */
    record PendingCancelReplacement(int skirmishIndex, PSet<BattleSide> awaitingReplacement) implements Serializable {
    }

    /**
     * {@code BTL-BG-210} (M9.3): the skirmish at {@code skirmishIndex}'s end-of-Destroy-Units-step
     * abilities have triggered a Spawn Broodling-style forced casualty owned by {@code
     * abilityOwner}'s own placed card — the side opposing {@code abilityOwner} must choose and
     * destroy one of {@code Command.ChooseEndOfDestroyUnitsCasualty}'s own recomputed candidates.
     * See {@code Frame.BattleFrame.pendingEndOfDestroyUnitsChoice}.
     */
    record PendingEndOfDestroyUnitsChoice(int skirmishIndex, BattleSide abilityOwner) implements Serializable {
    }

    /**
     * {@code RuleId.KEY_BG_020} (M9.4): the skirmish at {@code skirmishIndex} has, for every {@link
     * BattleSide} key in {@code awaitingWithdrawal}, a cloaked-and-undetected unit ({@code
     * UnitId} value) that would otherwise have been destroyed — that side's controller owes {@code
     * Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal} before this skirmish's own
     * end-of-Destroy-Units abilities and finalization can proceed. See {@code
     * Frame.BattleFrame.pendingCloakWithdrawal}.
     */
    record PendingCloakWithdrawal(int skirmishIndex, PMap<BattleSide, UnitId> awaitingWithdrawal) implements Serializable {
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
