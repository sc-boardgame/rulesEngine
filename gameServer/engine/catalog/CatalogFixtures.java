package engine.catalog;

import engine.state.CardId;
import engine.state.OrderType;
import java.util.Map;

/**
 * The M1 stub catalog (implementation-plan.md M1): a small, illustrative set of printed facts —
 * just enough for the state-model fixture builder to hand out pre-existing, catalog-bound ids,
 * and for {@link CatalogExporter} to have real content to export and golden-test against. Real
 * per-faction/card/planet data arrives incrementally at M6/M9/M10/M12; this is not it.
 */
public final class CatalogFixtures {

    public static final UnitDefId TERRAN_MARINE = new UnitDefId("terran_marine");
    public static final UnitDefId ZERG_ZERGLING = new UnitDefId("zerg_zergling");

    public static final PlanetDefId CHAR = new PlanetDefId("char");
    public static final PlanetDefId TARSONIS = new PlanetDefId("tarsonis");

    public static final CardId COMBAT_CARD_1 = new CardId(1);
    public static final CardId TECH_CARD_1 = new CardId(2);

    private CatalogFixtures() {
    }

    /** A small catalog covering one card of each {@link CardDef} kind, two unit types, two planets. */
    public static Catalog m1Stub() {
        return new Catalog(
                Map.of(
                        COMBAT_CARD_1, new CardDef.CombatCard(COMBAT_CARD_1, "Assault"),
                        TECH_CARD_1, new CardDef.TechnologyCard(
                                TECH_CARD_1, "Battlecruiser", "Battlecruiser", 4,
                                new TechnologyOutcome.JoinsCombatDeck())
                ),
                Map.of(
                        TERRAN_MARINE, new UnitDef(TERRAN_MARINE, "Marine"),
                        ZERG_ZERGLING, new UnitDef(ZERG_ZERGLING, "Zergling")
                ),
                Map.of(
                        CHAR, new PlanetDef(CHAR, "Char", 3),
                        TARSONIS, new PlanetDef(TARSONIS, "Tarsonis", 4)
                ),
                Map.of(
                        OrderType.BUILD, 2,
                        OrderType.MOBILIZE, 2,
                        OrderType.RESEARCH, 2
                ),
                Map.of(
                        OrderType.BUILD, 1,
                        OrderType.MOBILIZE, 1,
                        OrderType.RESEARCH, 1
                )
        );
    }
}
