package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one of Tactical Mastery's two special conquest-point tokens
 * (docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.12, Finding F7) — mirrors {@link
 * GuardTokenId}'s shape exactly: {@code owner} is the player whose card placed it, {@code index}
 * disambiguates his two tokens. The owner is bookkeeping only; once placed, a token is
 * owner-neutral (Decision D8) — whoever controls its area gains the point.
 */
public record ConquestPointTokenId(PlayerId owner, int index) implements Serializable {
}
