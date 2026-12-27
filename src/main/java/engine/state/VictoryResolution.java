package engine.state;

import java.io.Serializable;
import java.util.Optional;
import org.pcollections.PMap;
import org.pcollections.PSet;

/**
 * Which of {@code RuleId.WIN_BG_010}'s four ways a game ended, <em>and why</em> — one variant per
 * way, each carrying exactly the facts its own rule produced and nothing that variant has no
 * meaning for. Computed once by {@code engine.query.WinQuery}/{@code
 * engine.reduce.decider.Decider}, carried on {@code Event.GameEnded} and installed verbatim onto
 * {@code Frame.GameOverFrame} (so a client reconnecting through {@code engine.view.PlayerView}
 * after the final event sees the same explanation a live client saw).
 *
 * <p>A sealed hierarchy rather than extra fields alongside {@link VictoryKind}: the four endings
 * genuinely produce different facts — an Elimination Victory has no tiebreak chain at all ({@code
 * RuleId.WIN_BG_080}), an End-game Victory has no player-side trigger, and {@code
 * RuleId.WIN_BG_120}'s Aldaris override skips the chain outright — so a flat record would be a bag
 * of fields empty for at least one ending each. This is the same exhaustive-{@code switch}
 * treatment {@code Ability}, {@link PendingBattleDecision} and {@code
 * engine.catalog.SpecialVictoryObjective} already get.
 *
 * <p>Every fact carried here is public: conquest points, Resource-card ownership, area control,
 * bases and workers are all open information, so {@code engine.view.EventRedactor} maps {@code
 * Event.GameEnded} to its redacted form unchanged — "how and who a game ends is always public"
 * now extends to why.
 */
public sealed interface VictoryResolution extends Serializable {

    /**
     * Which of {@link VictoryKind}'s this resolution is. A pure projection, not a stored
     * component — it never reaches the wire manifest ({@code engine.WireManifest} reads record
     * components only), and it keeps the cheap enum tag available to {@code
     * engine.reduce.decider.Decider#victoryRuleId} and to clients that only need the tag.
     */
    VictoryKind kind();

    /**
     * {@code RuleId.WIN_BG_020}: at least one non-eliminated player reached his own conquest-point
     * threshold at the end of Regrouping's Normal Victory check.
     *
     * <p>{@code crossers} is who actually tripped it; {@code winners} on the carrying event need
     * not be a subset, because {@code WIN-BG-020}'s "the player with the most conquest points
     * wins" is resolved over <em>every</em> non-eliminated player, not just the crossers — a
     * player below his own threshold can still out-point one who crossed his, when {@code
     * RuleId.WIN_BG_110} sets the two different thresholds. {@code thresholds} carries each
     * candidate's own number (15, or 20 while Aldaris is in play) so a client never has to
     * re-derive that rule to explain the result.
     */
    record Normal(
            PMap<PlayerId, Integer> thresholds,
            PSet<PlayerId> crossers,
            Tiebreak tiebreak
    ) implements VictoryResolution {
        @Override
        public VictoryKind kind() {
            return VictoryKind.NORMAL;
        }
    }

    /**
     * {@code RuleId.WIN_BG_040}: at least one non-eliminated player achieved his faction's printed
     * {@code engine.catalog.SpecialVictoryObjective} while the Event deck's top card was Stage III
     * ({@code RuleId.WIN_BG_060}) and — under Brood War — while holding his faction's
     * Special-Victory Leadership card ({@code RuleId.WIN_BW_045}).
     *
     * <p>{@code qualifiers} is everyone who achieved his objective this same step; {@code
     * RuleId.WIN_BG_050}'s tiebreak among them is {@code tiebreak}. Which objective each qualifier
     * met is deliberately not repeated here — it is fixed catalog data, resolvable from the
     * player's own faction via {@code Catalog.specialVictoryObjectives}.
     */
    record Special(
            PSet<PlayerId> qualifiers,
            Tiebreak tiebreak
    ) implements VictoryResolution {
        @Override
        public VictoryKind kind() {
            return VictoryKind.SPECIAL;
        }
    }

    /**
     * {@code RuleId.WIN_BG_070}: {@code endDrawsNearCards} "The End Draws Near" cards (two or more)
     * sat in the common play area at the close of an Event-card turn.
     *
     * <p>{@code aldarisOverride} is {@code RuleId.WIN_BG_120}: while Aldaris is in play only he can
     * win this way, regardless of anyone's conquest points. {@code tiebreak} is empty exactly when
     * {@code aldarisOverride} is true — the override hands Aldaris the win outright, so no chain
     * ever runs; otherwise it is {@code RuleId.WIN_BG_030}'s ordinary chain over every
     * non-eliminated player, per {@code WIN-BG-070}'s "Normal Victory tiebreakers apply."
     */
    record EndGame(
            int endDrawsNearCards,
            boolean aldarisOverride,
            Optional<Tiebreak> tiebreak
    ) implements VictoryResolution {
        @Override
        public VictoryKind kind() {
            return VictoryKind.END_GAME;
        }

        // java.util.Optional is not Serializable — same proxy pattern as ResourceCard/Tiebreak.
        private Object writeReplace() {
            return new SerialProxy(endDrawsNearCards, aldarisOverride, tiebreak.orElse(null));
        }

        private record SerialProxy(int endDrawsNearCards, boolean aldarisOverride, Tiebreak tiebreak)
                implements Serializable {
            private Object readResolve() {
                return new EndGame(endDrawsNearCards, aldarisOverride, Optional.ofNullable(tiebreak));
            }
        }
    }

    /**
     * {@code RuleId.WIN_BG_080}: every player but {@code survivor} has been eliminated ({@code
     * RuleId.WIN_BG_090}), so he wins without waiting for Regrouping. No tiebreak exists for this
     * ending — the rule names a single player directly.
     *
     * <p>{@code survivor} restates the carrying event's own singleton {@code winners} on purpose:
     * each variant is meant to be readable on its own terms without cross-referencing a sibling
     * field, and the immediately preceding {@code Event.PlayerEliminated} run already tells the
     * client who fell.
     */
    record Elimination(PlayerId survivor) implements VictoryResolution {
        @Override
        public VictoryKind kind() {
            return VictoryKind.ELIMINATION;
        }
    }

    /** {@code RuleId.SCEN_BW_030}: the winners did what their scenario asked of them. No tiebreak exists for it. */
    record Scenario(ScenarioGoal goal) implements VictoryResolution {
        @Override
        public VictoryKind kind() {
            return VictoryKind.SCENARIO;
        }
    }
}
