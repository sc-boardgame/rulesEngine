package engine;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * M0 exit criterion (implementation-plan.md): a trivial passing test proving the package
 * skeleton compiles and runs under JUnit 5. {@link Engine} is a placeholder until M2 fleshes it
 * out with {@code reduce}/{@code viewFor}/{@code legalCommands} (architecture.md §3).
 */
class EngineTest {

    @Test
    void engineFacadeTypeExists() {
        assertTrue(Engine.class.isInterface());
    }
}
