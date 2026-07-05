package engine.command;

import engine.state.PlayerId;

/**
 * Player intent submitted to {@link engine.Engine#reduce} (architecture.md §3). Skeletal at M2:
 * {@code Pass} is the "simplest possible order" (implementation-plan.md M2) driving the flow
 * stack end to end before any real order type (Planning's real placements arrive in M3).
 */
public sealed interface Command {

    /**
     * {@code player} passes their current turn in whatever frame is awaiting them. Not a real
     * game rule by itself — a placeholder order proving the {@code Decider}/{@code Applier}
     * split and the flow stack's push/pop mechanics (architecture.md §3.1, §5) before M3 spends
     * that machinery on {@code PLAN-BG-*}'s real order placement.
     */
    record Pass(PlayerId player) implements Command {
    }
}
