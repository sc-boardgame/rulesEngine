package engine.command;

import engine.state.PlayerId;

/**
 * Typed reasons a {@link Command} may be refused (architecture.md §3) — never a bare boolean, so
 * a client (and its logs) can always point at *why*. Skeletal at M2: {@code NotYourTurn} is the
 * only case {@code Pass} can hit; later milestones add rule-ID-carrying rejections (e.g. a
 * {@code NoFriendlyPresence} case citing {@code PLAN-BG-040}) as the rules they govern land.
 */
public sealed interface Rejection {

    /** {@code actual} tried to act while the flow stack is still awaiting {@code expected}. */
    record NotYourTurn(PlayerId expected, PlayerId actual) implements Rejection {
    }
}
