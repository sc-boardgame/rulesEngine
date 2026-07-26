package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.state.CardId;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.TreePVector;

/**
 * Verifies the generic, reflection-based {@code Catalog} → JSON export (docs/architecture.md §11):
 * the id-unwrap rule, sealed-union {@code "kind"} tagging, deterministic {@code Map} ordering,
 * and the golden-file drift check against a checked-in sample that fails the build the moment
 * the exported *shape* changes ({@code RuleIdRegistryTest} plays the same role for
 * {@code RuleId}/{@code docs/rules.md}, §9).
 */
class CatalogExporterTest {

    private static final Path GOLDEN_PATH =
            Path.of("src", "test", "java", "engine", "catalog", "catalog.golden.json");

    @Test
    void m1StubCatalogMatchesTheGoldenFile() {
        String actual = CatalogExporter.toJson(CatalogFixtures.m1Stub());
        String expected = readGolden();

        assertEquals(expected.strip(), actual.strip(),
                "CatalogExporter's output shape changed — if intentional, bump "
                        + "CatalogExporter.CATALOG_SCHEMA_VERSION and update the golden file.");
    }

    @Test
    void idUnwrapRuleSerializesASingleComponentRecordAsABareScalar() {
        CardId id = new CardId(47);
        Catalog catalog = new Catalog(
                Map.of(id, new CardDef.CombatCard.Standard(id, "Assault", 1, 1, 1, 1, UnitIconSet.any(), "")),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of(), TreePVector.empty(), Map.of(), Map.of(), 0,
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());

        String json = CatalogExporter.toJson(catalog);

        assertTrue(json.contains("\"id\": 47"), json);
        assertTrue(!json.contains("\"index\""), "CardId's own component name must not leak: " + json);
    }

    @Test
    void sealedInterfaceRecordsAreTaggedWithKind() {
        CardId id = new CardId(1);
        Catalog catalog = new Catalog(
                Map.of(id, new CardDef.CombatCard.Standard(id, "Assault", 1, 1, 1, 1, UnitIconSet.any(), "")),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of(), TreePVector.empty(), Map.of(), Map.of(), 0,
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());

        String json = CatalogExporter.toJson(catalog);

        assertTrue(json.contains("\"kind\": \"Standard\""), json);
    }

    @Test
    void mapEntriesAreSortedDeterministicallyById() {
        UnitDefId a = new UnitDefId("a_unit");
        UnitDefId z = new UnitDefId("z_unit");
        Catalog catalog = new Catalog(
                Map.of(),
                Map.of(
                        z, new UnitDef(z, Race.TERRAN, "Z", new Cost(1, 0), 1,
                                UnitType.GROUND, true, false, Optional.empty()),
                        a, new UnitDef(a, Race.TERRAN, "A", new Cost(1, 0), 1,
                                UnitType.GROUND, true, false, Optional.empty())),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                TreePVector.empty(),
                Map.of(),
                Map.of(),
                0,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of());

        String json = CatalogExporter.toJson(catalog);

        assertTrue(json.indexOf("\"a_unit\"") < json.indexOf("\"z_unit\""), json);
    }

    private static String readGolden() {
        try {
            return Files.readString(GOLDEN_PATH);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read " + GOLDEN_PATH, e);
        }
    }
}
