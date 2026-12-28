package engine.state;

import java.io.Serializable;

/** The game as it was {@code before} a move of {@code player} that he may still undo ({@code RuleId.VAR_BG_150}). */
public record UndoPoint(PlayerId player, GameState before) implements Serializable {
}
