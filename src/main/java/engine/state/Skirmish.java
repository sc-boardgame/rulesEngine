package engine.state;

import java.io.Serializable;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * {@code CBT-BG-040}: one attacking unit paired against one defending unit — a battle's
 * atomic engagement. Held as a plain record inside {@code Frame.BattleFrame.skirmishes},
 * addressed by index rather than given its own id: a skirmish is created and destroyed within one
 * battle and has no printed physical component, so it could not earn an id without violating
 * docs/architecture.md §4 principle 2 ("no monotonic counter mints a new id at runtime").
 *
 * <p>{@code supportingUnits} (M8.3, {@code CBT-BG-080}…{@code 100}): the supporting units —
 * either side's, both controllers included in one flat set rather than split by side, since the
 * only rule that ever cares which side a supporting unit belongs to is {@code CBT-BG-080}'s "the
 * <em>friendly</em> front-line unit", answerable at read time by comparing a supporting unit's
 * own controller to {@link #attackerUnit}/{@link #defenderUnit}'s — and the only exception to
 * "normally only one side has any" is Assist (M9's {@code KEY-BG-*}), which needs exactly this
 * unsplit shape to represent both sides supporting the same skirmish at once. Empty by default
 * (the shape every {@code Command.PairSkirmish}-produced {@code Skirmish} starts in).
 *
 * <p>Combat-card placement (M8.4) is expected to extend this record with new fields once that
 * sub-milestone gives it a real home, the same incremental growth {@code Frame.BuildFrame}'s own
 * per-sub-step tallies got across M4.4/M4.5.
 */
public record Skirmish(UnitId attackerUnit, UnitId defenderUnit, PSet<UnitId> supportingUnits) implements Serializable {

    /** {@code supportingUnits} empty — the shape every freshly-paired skirmish starts in. */
    public Skirmish(UnitId attackerUnit, UnitId defenderUnit) {
        this(attackerUnit, defenderUnit, HashTreePSet.empty());
    }
}
