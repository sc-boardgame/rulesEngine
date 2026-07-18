package engine.state;

import java.io.Serializable;

/**
 * {@code CBT-BG-040}: one attacking unit paired against one defending unit — a battle's
 * atomic engagement. Held as a plain record inside {@code Frame.BattleFrame.skirmishes},
 * addressed by index rather than given its own id: a skirmish is created and destroyed within one
 * battle and has no printed physical component, so it could not earn an id without violating
 * docs/architecture.md §4 principle 2 ("no monotonic counter mints a new id at runtime").
 *
 * <p>Empty throughout M8.2 — nothing produces a {@code Skirmish} until M8.3's {@code
 * Command.PairSkirmish} — and deliberately minimal: supporting-unit assignment (M8.3) and
 * Combat-card placement (M8.4) are expected to extend this record with new fields once those
 * sub-milestones give them a real home, the same incremental growth {@code Frame.BuildFrame}'s
 * own per-sub-step tallies got across M4.4/M4.5.
 */
public record Skirmish(UnitId attackerUnit, UnitId defenderUnit) implements Serializable {
}
