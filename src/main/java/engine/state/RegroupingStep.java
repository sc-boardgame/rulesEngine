package engine.state;

/**
 * {@code RuleId.REGR_BG_010}'s ten fixed Regrouping-Phase steps, visited in this order and never
 * reordered or revisited (mirrors {@link BuildStep}'s own fixed-order cursor role). {@code
 * Frame.RegroupingFrame.step} names whichever of these is currently open.
 */
public enum RegroupingStep {
    /** Step 1: destroy bases (and, after them, transports left unsupported) — {@code REGR-BG-020}/{@code 030}. */
    DESTROY_BASES_AND_TRANSPORTS,
    /** Step 2: lose Resource cards for planets no longer controlled — {@code REGR-BG-040}/{@code 050}/{@code 060}. */
    LOSE_RESOURCE_CARDS,
    /** Step 3: gain Resource cards for planets controlled — {@code REGR-BG-070}/{@code 080}/{@code 090}. */
    GAIN_RESOURCE_CARDS,
    /** Step 4: retrieve workers to the Worker Pool — {@code REGR-BG-100}. */
    RETRIEVE_WORKERS,
    /**
     * Brood War only ({@code REGR-BW-107}): if a new game stage has been reached and players
     * haven't yet chosen a Leadership card for it, each secretly chooses one and all are revealed
     * and resolved together ({@code LEAD-BW-020}); skipped if already chosen this stage ({@code
     * LEAD-BW-030}).
     */
    CHOOSE_LEADERSHIP_CARDS,
    /** Step 5: gain conquest points — {@code REGR-BG-110}. */
    GAIN_CONQUEST_POINTS,
    /** Step 6: check for Normal Victory — {@code REGR-BG-120}, {@code WIN-BG-020}. */
    CHECK_NORMAL_VICTORY,
    /** Step 7: check for Special Victory — {@code REGR-BG-130}, {@code WIN-BG-040}. */
    CHECK_SPECIAL_VICTORY,
    /** Step 8: play Event cards — {@code REGR-BG-140}…{@code 170}, {@code WIN-BG-070}. */
    PLAY_EVENT_CARDS,
    /** Step 9: discard Combat cards down to the hand limit — {@code REGR-BG-180}. */
    DISCARD_COMBAT_CARDS,
    /** Step 10: pass the first player token — {@code REGR-BG-190}. */
    PASS_FIRST_PLAYER_TOKEN
}
