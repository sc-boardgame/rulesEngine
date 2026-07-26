package engine.state;

import java.io.Serializable;

/**
 * (M11.2, Adaptive Strategy) {@code Frame.BattleFrame.pendingAdaptiveDraw}: the two Combat-card
 * candidates {@code Command.UseAdaptiveStrategy} drew, awaiting {@code
 * Command.ChooseAdaptiveStrategyCard} to name which is actually played in the skirmish at {@code
 * skirmishIndex} and which is discarded. The draw pile/discard pile/{@code Rng} state {@code
 * Event.AdaptiveStrategyCardsDrawn} already advanced are not repeated here — {@code
 * Command.ChooseAdaptiveStrategyCard} needs no further deck access, only to place one candidate
 * and move the other straight into the discard pile already reflected in state.
 */
public record AdaptiveStrategyDraw(
        BattleSide side, int skirmishIndex, CardId candidateA, CardId candidateB) implements Serializable {

    /** Whether {@code card} is one of the two candidates {@code Command.ChooseAdaptiveStrategyCard} may name. */
    public boolean isCandidate(CardId card) {
        return candidateA.equals(card) || candidateB.equals(card);
    }

    /** The candidate other than {@code chosen} — the one that gets discarded. */
    public CardId other(CardId chosen) {
        return candidateA.equals(chosen) ? candidateB : candidateA;
    }
}
