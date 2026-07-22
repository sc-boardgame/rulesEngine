package engine.query;

import engine.state.BattleSide;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Skirmish;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Pure reads over an open {@code Frame.BattleFrame}'s skirmish-formation state (M8.3, {@code
 * CBT-BG-040}…{@code 100}): who's still unpaired, who's still unassigned as support, and whether
 * each side has finished its half of the current step. Every method here is a plain fact lookup —
 * no rule judgment beyond "is this set empty" — the same role {@code BuildOrderQuery}/{@code
 * ConstructionQuery} play for their own phases.
 */
public final class BattleQuery {

    private BattleQuery() {
    }

    /**
     * {@code CBT-BG-040}'s pool: every unit {@code controller} owns currently sitting in {@code
     * frame}'s contested area, in deterministic {@code (type, index)} order.
     */
    public static List<UnitId> unitsInContestedArea(GameState state, Frame.BattleFrame frame, PlayerId controller) {
        return unitsInContestedArea(state, controller, frame.planet(), frame.areaIndex());
    }

    /** Same as {@link #unitsInContestedArea(GameState, Frame.BattleFrame, PlayerId)}, named by planet/area directly. */
    public static List<UnitId> unitsInContestedArea(
            GameState state, PlayerId controller, PlanetId planet, int areaIndex) {
        return state.units().values().stream()
                .filter(unit -> unit.controller().equals(controller) && unit.planet().equals(planet)
                        && unit.areaIndex() == areaIndex)
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();
    }

    /** Every unit currently paired as a front-line unit ({@code RuleId.CBT_BG_060}) in any of {@code frame}'s skirmishes. */
    public static Set<UnitId> frontLineUnits(Frame.BattleFrame frame) {
        Set<UnitId> units = new HashSet<>();
        for (Skirmish skirmish : frame.skirmishes()) {
            units.add(skirmish.attackerUnit());
            units.add(skirmish.defenderUnit());
        }
        return units;
    }

    /** Every unit currently assigned as a supporting unit ({@code CBT-BG-080}) in any of {@code frame}'s skirmishes. */
    public static Set<UnitId> supportingUnits(Frame.BattleFrame frame) {
        Set<UnitId> units = new HashSet<>();
        for (Skirmish skirmish : frame.skirmishes()) {
            units.addAll(skirmish.supportingUnits());
        }
        return units;
    }

    /**
     * {@code CBT-BG-040}: {@code controller}'s own units in the contested area not yet paired as a
     * front-line unit — the pool {@code Command.PairSkirmish} draws from.
     */
    public static List<UnitId> unpairedUnits(GameState state, Frame.BattleFrame frame, PlayerId controller) {
        Set<UnitId> frontLine = frontLineUnits(frame);
        return unitsInContestedArea(state, frame, controller).stream().filter(id -> !frontLine.contains(id)).toList();
    }

    /**
     * {@code CBT-BG-050}: the current pairing is maximal — as many skirmishes exist as the smaller
     * side has units in the contested area.
     */
    public static boolean arrangementComplete(GameState state, Frame.BattleFrame frame) {
        int attackerCount = unitsInContestedArea(state, frame, frame.attacker()).size();
        int defenderCount = unitsInContestedArea(state, frame, frame.defender()).size();
        return frame.skirmishes().size() == Math.min(attackerCount, defenderCount);
    }

    /**
     * {@code CBT-BG-070}/{@code 090}: {@code controller}'s own units in the contested area that are
     * neither a front-line unit nor already assigned as a supporting unit — the pool {@code
     * Command.AssignSupport} draws from, and what {@code Command.ConfirmSupport} requires to be
     * empty.
     */
    public static List<UnitId> unassignedSupportCandidates(GameState state, Frame.BattleFrame frame, PlayerId controller) {
        Set<UnitId> frontLine = frontLineUnits(frame);
        Set<UnitId> supporting = supportingUnits(frame);
        return unitsInContestedArea(state, frame, controller).stream()
                .filter(id -> !frontLine.contains(id) && !supporting.contains(id))
                .toList();
    }

    /** {@code CBT-BG-070}: every one of {@code controller}'s own units in the contested area participates somehow. */
    public static boolean supportAssignmentComplete(GameState state, Frame.BattleFrame frame, PlayerId controller) {
        return unassignedSupportCandidates(state, frame, controller).isEmpty();
    }

    /**
     * The skirmish index currently holding {@code unit} as a supporting unit, if any — what {@code
     * Command.UnassignSupport}'s own {@code decide} branch resolves before authoring {@code
     * Event.SupportUnassigned} (docs/architecture.md §3.1: {@code decide} computes the fact, the
     * event carries it, {@code Applier} only ever installs it).
     */
    public static Optional<Integer> skirmishIndexOfSupportingUnit(Frame.BattleFrame frame, UnitId unit) {
        List<Skirmish> skirmishes = new ArrayList<>(frame.skirmishes());
        for (int i = 0; i < skirmishes.size(); i++) {
            if (skirmishes.get(i).supportingUnits().contains(unit)) {
                return Optional.of(i);
            }
        }
        return Optional.empty();
    }

    /**
     * {@code CBT-BG-120} (M8.4, Step 6): whether {@code side}'s own card placement in the skirmish
     * at {@code skirmishIndex} already holds its mandatory standard card.
     */
    public static boolean hasStandardCard(Frame.BattleFrame frame, BattleSide side, int skirmishIndex) {
        return frame.skirmishes().get(skirmishIndex).cardsOf(side).standard().isPresent();
    }

    /**
     * {@code CBT-BG-120} (M8.4, Step 6): {@code side} has placed a standard card into every one of
     * {@code frame}'s skirmishes — the gate {@code Command.ConfirmCardPlacement} enforces.
     */
    public static boolean cardPlacementComplete(Frame.BattleFrame frame, BattleSide side) {
        for (Skirmish skirmish : frame.skirmishes()) {
            if (skirmish.cardsOf(side).standard().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code BTL-BG-130}/{@code RuleId.BTL_BG_230} (M8.5, Step 7): whether the skirmish at {@code
     * skirmishIndex} has already been fully resolved — primarily derived from its own now-emptied
     * {@code Skirmish.CardPlacement.standard} (both sides, M9.3: {@code Event.SkirmishResolved}
     * always clears both together) rather than a second stored flag. Every skirmish still open in
     * Step 7 is guaranteed to hold a standard card on both sides when it first opens ({@code
     * BattleStep.PLACE_COMBAT_CARDS} never closes into Step 7 otherwise, {@code CBT-BG-120}), so an
     * empty standard slot unambiguously means "already resolved" — <em>except</em> for the one
     * genuine mid-resolution gap {@code RuleId.KEY_BG_050} Cancel opens: a canceled standard card
     * empties its slot before a replacement is placed, and if a same-skirmish Hallucination-style
     * exchange cancels <em>both</em> sides' standard cards at once, "both slots empty" alone would
     * misread that still-paused skirmish as resolved. {@code frame}'s own {@code
     * pendingCancelReplacement}/{@code pendingEndOfDestroyUnitsChoice}, when either still targets
     * {@code skirmishIndex}, are checked first and take priority — the same "ask the genuine stored
     * cursor, not a derived proxy, whenever one exists" reasoning those fields' own Javadoc gives.
     */
    public static boolean isSkirmishResolved(Frame.BattleFrame frame, int skirmishIndex) {
        if (frame.pendingCancelReplacement().isPresent()
                && frame.pendingCancelReplacement().get().skirmishIndex() == skirmishIndex) {
            return false;
        }
        if (frame.pendingEndOfDestroyUnitsChoice().isPresent()
                && frame.pendingEndOfDestroyUnitsChoice().get().skirmishIndex() == skirmishIndex) {
            return false;
        }
        Skirmish skirmish = frame.skirmishes().get(skirmishIndex);
        return skirmish.attackerCards().standard().isEmpty() && skirmish.defenderCards().standard().isEmpty();
    }

    /**
     * {@code BTL-BG-130} (M8.5, Step 7): the pool {@code Command.ResolveSkirmish} draws from — every
     * index of {@code frame.skirmishes()} not yet resolved, in ascending order.
     */
    public static List<Integer> unresolvedSkirmishIndices(Frame.BattleFrame frame) {
        List<Integer> unresolved = new ArrayList<>();
        for (int i = 0; i < frame.skirmishes().size(); i++) {
            if (!isSkirmishResolved(frame, i)) {
                unresolved.add(i);
            }
        }
        return unresolved;
    }
}
