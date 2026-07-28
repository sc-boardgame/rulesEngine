package engine.state;

/**
 * Which side of a battle a fact belongs to — the attacker/defender axis {@code
 * Frame.BattleFrame.awaiting} needs once a battle step requires one side's input. Distinct from
 * {@code engine.catalog.Side} (a planet's {@code NORTH}/{@code EAST}/{@code SOUTH}/{@code WEST}
 * printed connector sides).
 */
public enum BattleSide {
    ATTACKER, DEFENDER
}
