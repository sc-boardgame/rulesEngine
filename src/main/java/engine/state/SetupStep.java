package engine.state;

/**
 * {@code SET-BG-*}/{@code GAL-BG-*}'s ten fixed Setup steps, visited in this order and never
 * reordered or revisited (mirrors {@link BuildStep}/{@link RegroupingStep}'s own fixed-order
 * cursor role). {@code Frame.SetupFrame.step} names whichever of these is currently open. {@code
 * SET-BG-030} (placing the conquest track), {@code SET-BG-040} (the depletion-token pile), and
 * {@code GAL-BG-130} (claiming Resource cards) have no step of their own — none is a player
 * choice, so each folds automatically inside whichever adjacent step actually needs the fact,
 * rather than getting a cursor value with nothing to decide.
 */
public enum SetupStep {
    /** Step 1: randomly determine the first player, who takes the first player token — {@code SET-BG-010}. */
    DETERMINE_FIRST_PLAYER,
    /** Step 2: starting with the first player and clockwise, each player chooses a faction and its starting building — {@code SET-BG-020}, {@code BLG-BG-060}. */
    CHOOSE_FACTIONS,
    /** Step 3: separate the Event cards by stage, shuffle, trim for player count, and stack the Event deck — {@code SET-BG-050}/{@code SET-BG-060}/{@code SET-BG-070}. */
    ASSEMBLE_EVENT_DECK,
    /**
     * Brood War only, before galaxy setup ({@code SET-BW-075}): each player secretly chooses one
     * Stage I Leadership card; all are revealed and resolved together ({@code LEAD-BW-020}). His
     * chosen card determines his starting units ({@code LEAD-BW-060}, {@code GAL-BW-145}).
     */
    CHOOSE_STAGE_I_LEADERSHIP_CARDS,
    /** Step 4: starting with the first player and clockwise, each player draws two planet tokens — {@code GAL-BG-010}/{@code GAL-BG-020}. */
    DRAW_PLANETS,
    /** Step 5: first round of planet placement (clockwise from the first player) with optional base placement — {@code GAL-BG-030}/{@code GAL-BG-040}/{@code GAL-BG-050}/{@code GAL-BG-060}. */
    PLACE_PLANETS_ROUND_1,
    /** Step 6: second round of planet placement, reversed order, with mandatory base placement if not already placed — {@code GAL-BG-070}/{@code GAL-BG-080}. */
    PLACE_PLANETS_ROUND_2,
    /** Larger Galaxy only ({@code VAR-BW-185}): third round of planet placement, clockwise from the first player again; the base becomes mandatory here rather than in round 2. */
    PLACE_PLANETS_ROUND_3,
    /** Step 7: starting with the first player and clockwise, each player places one z-axis navigation route — {@code GAL-BG-090}/{@code GAL-BG-100}/{@code GAL-BG-110}/{@code GAL-BG-120}. */
    PLACE_Z_AXIS_ROUTES,
    /** Step 8: starting with the first player and clockwise, each player places his starting units, transport, and receives his starting workers — {@code GAL-BG-140}/{@code GAL-BG-150}/{@code GAL-BG-160}. */
    PLACE_STARTING_FORCES,
    /** Step 9: each player separates his faction's cards into a Combat deck and a Technology deck — {@code SET-BG-090}. */
    SPLIT_DECKS,
    /** Step 10: each player shuffles his Combat deck and draws a starting hand — {@code SET-BG-100}. */
    DRAW_STARTING_HANDS,
    /** Only the scenario Desperate Alliance has it ({@code SCEN-BW-410}). */
    CHOOSE_SCENARIO_EVENT_CARDS
}
