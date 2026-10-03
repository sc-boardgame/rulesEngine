package engine.catalog;

import java.io.Serializable;

/**
 * A faction's printed Special Victory objective ({@code WIN-BG-040}), expressed as typed data
 * rather than code — the same reasoning {@link Ability}'s own Javadoc gives (hand-transcribed
 * against {@code docs/data/special_victory_conditions.json}'s printed Faction Sheet text,
 * {@code CatalogExporter}-exportable, exhaustively {@code switch}-able). One variant per distinct
 * *mechanism*, not one per faction — {@link AreasControlledAtLeast} alone covers both Raynor's
 * (mineral/gas areas) and Kerrigan's (conquest-point areas) objectives, since both reduce to the
 * same "count of controlled areas matching a filter, at least N" shape.
 *
 * <p>Aldaris deliberately has no entry in {@code Catalog.specialVictoryObjectives} at all: his own
 * Faction Sheet text ({@code docs/data/special_victory_conditions.json}'s {@code "aldaris"} key)
 * is entirely {@code WIN-BG-110}'s Normal Victory threshold raise (already enforced,
 * {@code engine.query.WinQuery#normalVictoryThreshold}) plus {@code WIN-BG-120}'s End-game
 * Victory override (already enforced, {@code WinQuery#resolveEndGameVictory}) — not a
 * Regrouping Step 7 ({@code REGR-BG-130}) objective of its own, per {@code WIN-BG-130}'s "the
 * Aldaris special objective does not affect other factions' special victory objectives" and
 * {@code docs/rules.md}'s own note distinguishing Aldaris's two rules (which "change the victory
 * conditions for all players") from an ordinary faction's own objective ("only affect their own
 * player").
 */
public sealed interface SpecialVictoryObjective extends Serializable {

    /**
     * Raynor ("control at least 6 areas containing minerals and/or gas") and Kerrigan ("control
     * at least 3 areas that provide conquest points"): the player controls ({@code
     * engine.query.RegroupingQuery#controlsArea}) at least {@code count} areas matching {@code
     * kind}, over the whole galaxy.
     */
    record AreasControlledAtLeast(int count, AreaKind areaKind) implements SpecialVictoryObjective {
    }

    /** {@link AreasControlledAtLeast}'s area filter — which printed catalog fact an area must carry to count. */
    enum AreaKind {
        /** Raynor: the area has a catalog {@code ResourceCardDef} (mineral or gas, either counts). */
        RESOURCE,
        /**
         * Kerrigan: the area provides conquest points — its printed {@code
         * PlanetDef.conquestPointValues} entry, plus any Tactical Mastery token there ({@code
         * engine.query.RegroupingQuery#conquestPointValue}), is greater than zero.
         */
        CONQUEST_POINT
    }

    /**
     * Overmind ("have a base on at least 3 different planets"): the count of distinct planets on
     * which the player owns at least one base is at least {@code count}.
     */
    record BasesOnDistinctPlanetsAtLeast(int count) implements SpecialVictoryObjective {
    }

    /**
     * Mengsk ("control every area on two different planets"): the count of distinct planets on
     * which the player controls every one of that planet's areas is at least {@code count}.
     */
    record FullyControlsDistinctPlanetsAtLeast(int count) implements SpecialVictoryObjective {
    }

    /**
     * Tassadar ("control more areas than each other opponent"): the player's own {@code
     * engine.query.RegroupingQuery#controlledAreaCount} is strictly greater than every other
     * non-eliminated player's own count. No fields: the comparison is against whoever else is
     * still in the game, not a fixed threshold.
     */
    record ControlsMoreAreasThanEveryOpponent() implements SpecialVictoryObjective {
    }
}
