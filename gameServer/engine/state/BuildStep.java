package engine.state;

/**
 * The three things a Build order may do ({@code RuleId.BLD_BG_010}), visited in this fixed,
 * declared order and never reordered or revisited ({@code RuleId.BLD_BG_020}/{@code
 * RuleId.BLD_BG_030}). {@code Frame.BuildFrame.step} names whichever of these is currently open;
 * {@code engine.query.BuildOrderQuery} decides which steps are reachable at all for a given
 * player/planet.
 */
public enum BuildStep {
    /** Build workers/transports/units ({@code RuleId.BLD_BG_040}: requires a friendly base). */
    UNITS,
    /** Purchase a building and/or a module ({@code RuleId.BLD_BG_050}: friendly base or unit). */
    UPGRADES,
    /** Build one base ({@code RuleId.BLD_BG_060}: a friendly unit, and no base already present). */
    BASE
}
