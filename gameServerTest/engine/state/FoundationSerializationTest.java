package engine.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * De-risks the M1 serialization approach on the foundation types before the full state model is
 * built on top of it: proves Java object serialization round-trips (a) the seeded {@link Rng},
 * (b) a {@link Ruleset} carrying a PCollections {@link PSet}, and (c) PCollections {@link PMap}
 * and {@link PVector} of typed ID records — and that value-based {@code equals} holds across the
 * round trip. This is the mechanism every state-shape round-trip test in M1 relies on.
 */
class FoundationSerializationTest {

    @Test
    void rngRoundTrips() {
        Rng rng = Rng.seeded(0xDEADBEEFL);
        Rng copy = Serialization.roundTrip(rng);
        assertEquals(rng, copy);
        assertNotSame(rng, copy);
    }

    @Test
    void rulesetWithVariantSetRoundTrips() {
        PSet<Variant> variants = HashTreePSet.<Variant>empty()
                .plus(Variant.TEAM_PLAY)
                .plus(Variant.LARGER_GALAXY);
        Ruleset ruleset = new Ruleset(true, variants);
        assertEquals(ruleset, Serialization.roundTrip(ruleset));
        assertEquals(Ruleset.baseGame(), Serialization.roundTrip(Ruleset.baseGame()));
    }

    @Test
    void persistentCollectionsOfIdRecordsRoundTrip() {
        PMap<PlayerId, PlanetId> homeworlds = HashTreePMap.<PlayerId, PlanetId>empty()
                .plus(new PlayerId("p1"), new PlanetId("char"))
                .plus(new PlayerId("p2"), new PlanetId("aiur"));
        assertEquals(homeworlds, Serialization.roundTrip(homeworlds));

        PVector<OrderId> stack = TreePVector.<OrderId>empty()
                .plus(new OrderId("o1"))
                .plus(new OrderId("o2"));
        assertEquals(stack, Serialization.roundTrip(stack));
    }

    @Test
    void visibilityPlaceholderRoundTrips() {
        assertEquals(Visibility.empty(), Serialization.roundTrip(Visibility.empty()));
    }
}
