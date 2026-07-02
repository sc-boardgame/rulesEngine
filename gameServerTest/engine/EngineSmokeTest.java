package engine;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Trivial M0 smoke test: proves the toolchain (JDK 21 + JUnit 5 + the gameServer/gameServerTest
 * source sets) is wired correctly and green. Replaced by real reducer tests from M2 onward.
 */
class EngineSmokeTest {

    @Test
    void engineFacadeTypeIsOnTheClasspath() {
        assertTrue(Engine.class.isInterface(), "Engine facade should be an interface (architecture.md §3)");
    }
}
