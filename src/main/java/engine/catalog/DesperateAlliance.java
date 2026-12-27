package engine.catalog;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** What only the scenario Desperate Alliance has ({@code SCEN-BW-400}…{@code 470}); its map and forces are in {@link Scenarios}. */
public final class DesperateAlliance {

    /** An Event card by its printed name; "Retreat" is printed once for Stage I and once for Stage II. */
    public record EventCardChoice(String printedName, Stage stage) {
    }

    /** {@code SCEN-BW-410}: the cards each player takes {@link #EVENT_CARDS_TAKEN} of. */
    public static final Map<Faction, List<EventCardChoice>> EVENT_CARDS = Map.of(
            Faction.RAYNOR, List.of(
                    new EventCardChoice("Scouting Party", Stage.I),
                    new EventCardChoice("Defensive Strategy", Stage.I),
                    new EventCardChoice("Retreat", Stage.I),
                    new EventCardChoice("Flawless Defense Plan", Stage.I),
                    new EventCardChoice("Retreat", Stage.II),
                    new EventCardChoice("Unconventional Strategy", Stage.III)),
            Faction.OVERMIND, List.of(
                    new EventCardChoice("Preemptive Action", Stage.I),
                    new EventCardChoice("Scouting Party", Stage.I),
                    new EventCardChoice("Aggressive Strategy", Stage.I),
                    new EventCardChoice("Flawless Attack Plan", Stage.II),
                    new EventCardChoice("Double Time", Stage.III),
                    new EventCardChoice("Air Support", Stage.II)));

    public static final int EVENT_CARDS_TAKEN = 4;

    /** {@code SCEN-BW-430}: everything each player can build. */
    public static final Map<Faction, Set<UnitDefId>> BUILDABLE_UNITS = Map.of(
            Faction.OVERMIND, Set.of(
                    CatalogFixtures.ZERG_ZERGLING, CatalogFixtures.ZERG_HYDRALISK, CatalogFixtures.ZERG_MUTALISK),
            Faction.RAYNOR, Set.of(
                    CatalogFixtures.TERRAN_MARINE, CatalogFixtures.TERRAN_FIREBAT, CatalogFixtures.TERRAN_MEDIC,
                    CatalogFixtures.TERRAN_VULTURE));

    /** {@code SCEN-BW-400}: Jim Raynor's Combat cards at the start, besides both of his Bunkers. */
    public static final int RAYNOR_STARTING_HAND = 6;

    /** The printed name of the Technology his Bunkers are ({@code SCEN-BW-400}/{@code 440}/{@code 450}). */
    public static final String BUNKER = "Bunker";

    /** {@code SCEN-BW-440}: what getting one back costs. */
    public static final Cost BUNKER_REPAIR_COST = new Cost(0, 1);

    private DesperateAlliance() {
    }
}
