package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Printed, owner-neutral facts about one unit type (docs/architecture.md §4 principle 1): its
 * race, build cost ({@code RES-BG-010}), and the total number of physical unit tokens a faction of
 * that race has ({@code UNIT-BG-050}, enforced by {@code engine.query.ComponentLimitQuery}).
 *
 * <p>Combat stats (sourced from {@code docs/data/units.csv}): {@code type} is {@code
 * RuleId.GVF_BG_010}'s ground/flying; {@code canTargetGround}/{@code canTargetFlying} are {@code
 * RuleId.GVF_BG_020}'s <em>target</em> capabilities — what the unit can shoot at, not its own
 * type, and both being {@code false} is legal and expected; {@code assist} is {@code
 * RuleId.KEY_BG_080}'s printed Faction Sheet keyword — a unit with assist is always a supporting
 * unit, never a front-line unit; {@code supportValue} is {@code RuleId.CBT_BG_080}'s Faction Sheet
 * support value, printed for every unit, {@code 0} for the five assist units (Queen, Defiler,
 * Science Vessel, High Templar, Arbiter) since {@code assist}, not an absent value, is the real
 * discriminator for those five; {@code abilities} is the unit's own printed, unconditional {@link
 * Ability.Innate} traits — empty for every unit except Terran's Science Vessel, whose {@code
 * RuleId.KEY_BG_040} Detector is printed on its Faction Sheet rather than granted by any card
 * ({@code [Ability.GrantsDetector()]}). {@link engine.reduce.decider.BattleDecider
 * #activeAbilitiesFor} folds a present unit's own {@code abilities} into the same pooled,
 * {@code HookPoint}-classified list a card/module grant contributes to, so a consumer like {@code
 * hasActiveDetector} needs no unit-specific branch of its own. Brood War's own printed Cloaking
 * trait ({@code KEY-BW-250}, Zerg Lurker/Protoss Dark Templar) and Sacrifice trait ({@code
 * KEY-BW-280}, Zerg Infested Terran) both ride the same vehicle — {@link Ability.GrantsCloaking}
 * and {@link Ability.Sacrifice} both {@link Ability.Innate} — per docs/brood-war-plan.md §3
 * Decision D4. Zerg Scourge's own Sacrifice trait is a Brood-War-only <em>overlay</em> on this
 * unit's base entry instead ({@code Catalog#broodWarUnitOverlays}, resolved by {@code
 * engine.query.UnitDefQuery#of}), since every other printed stat column is identical to its
 * base-game entry.
 *
 * <p>{@code availability} is {@code SET-BW-005}'s per-component availability marker ({@link
 * ComponentAvailability}) — {@code BOTH} for every base-game unit, {@code BROOD_WAR_ONLY} for a
 * Brood War addition; nothing filters by it yet in this milestone (BW1).
 */
public record UnitDef(
        UnitDefId id,
        Race race,
        String printedName,
        Cost cost,
        int componentCount,
        UnitType type,
        boolean canTargetGround,
        boolean canTargetFlying,
        boolean assist,
        int supportValue,
        PVector<Ability.Innate> abilities,
        ComponentAvailability availability
) implements Serializable, HasAvailability {

    /** Convenience overload for the common case of no innate abilities, available in both rulesets. */
    public UnitDef(
            UnitDefId id, Race race, String printedName, Cost cost, int componentCount, UnitType type,
            boolean canTargetGround, boolean canTargetFlying, boolean assist, int supportValue) {
        this(id, race, printedName, cost, componentCount, type, canTargetGround, canTargetFlying, assist,
                supportValue, TreePVector.empty(), ComponentAvailability.BOTH);
    }

    /** Convenience overload for the common case of a base-game unit (available in both rulesets). */
    public UnitDef(
            UnitDefId id, Race race, String printedName, Cost cost, int componentCount, UnitType type,
            boolean canTargetGround, boolean canTargetFlying, boolean assist, int supportValue,
            PVector<Ability.Innate> abilities) {
        this(id, race, printedName, cost, componentCount, type, canTargetGround, canTargetFlying, assist,
                supportValue, abilities, ComponentAvailability.BOTH);
    }
}
