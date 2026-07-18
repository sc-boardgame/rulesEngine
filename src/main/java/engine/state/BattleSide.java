package engine.state;

/**
 * Which side of a battle a fact belongs to — the attacker/defender axis {@code
 * Frame.BattleFrame.awaiting} needs from M8.3 onward, once a battle step genuinely requires one
 * side's input. Distinct from {@code engine.catalog.Side} (a planet's {@code NORTH}/{@code
 * EAST}/{@code SOUTH}/{@code WEST} printed connector sides) — a naming collision M8 planning
 * flagged and corrected in {@code docs/architecture.md §5} before this type was written.
 */
public enum BattleSide {
    ATTACKER, DEFENDER
}
