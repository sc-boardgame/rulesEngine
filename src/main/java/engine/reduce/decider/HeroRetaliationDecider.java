package engine.reduce.decider;

import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.HeroRetaliationQuery;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.HeroRetaliationTarget;
import engine.state.PlayerId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.pcollections.PVector;

/**
 * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): resolves the {@code
 * Frame.HeroRetaliationFrame} {@code Event.HeroRetaliationPending} opened — the two commands
 * covering "may destroy 1 enemy unit, base, or installation on the same planet."
 */
final class HeroRetaliationDecider {

    private HeroRetaliationDecider() {
    }

    /**
     * {@code choose.player()} must be {@code Frame.HeroRetaliationFrame.player} for the frame
     * currently on top of the flow stack; {@code choose.target()} must be one of {@link
     * HeroRetaliationQuery#candidates}' own recomputed pool — nothing else can act while this frame
     * is open, so the pool computed here is identical to the one {@code Event.HeroRetaliationPending}
     * itself judged non-empty against.
     */
    static Decider.DecideOutcome decideChooseHeroRetaliationTarget(
            GameState state, Command.ChooseHeroRetaliationTarget choose) {
        Optional<Frame.HeroRetaliationFrame> frameOpt = openFrame(state, choose.player());
        if (frameOpt.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoHeroRetaliationPending(choose.player(), RuleId.HERO_BW_030));
        }
        Frame.HeroRetaliationFrame frame = frameOpt.get();
        Set<HeroRetaliationTarget> candidates = HeroRetaliationQuery.candidates(state, frame.player(), frame.planet());
        if (!candidates.contains(choose.target())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.HeroRetaliationTargetNotEligible(choose.target(), RuleId.HERO_BW_030));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.HeroRetaliationTargetDestroyed(choose.player(), choose.target())));
    }

    /** {@code decline.player()} must be {@code Frame.HeroRetaliationFrame.player} for the open frame; see {@link #decideChooseHeroRetaliationTarget}. */
    static Decider.DecideOutcome decideDeclineHeroRetaliation(GameState state, Command.DeclineHeroRetaliation decline) {
        Optional<Frame.HeroRetaliationFrame> frameOpt = openFrame(state, decline.player());
        if (frameOpt.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoHeroRetaliationPending(decline.player(), RuleId.HERO_BW_030));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.HeroRetaliationDeclined(decline.player())));
    }

    /** {@code Frame.HeroRetaliationFrame} on top of the flow stack, if any, naming {@code player}. */
    private static Optional<Frame.HeroRetaliationFrame> openFrame(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.HeroRetaliationFrame frame)
                || !frame.player().equals(player)) {
            return Optional.empty();
        }
        return Optional.of(frame);
    }
}
