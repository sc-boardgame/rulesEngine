package engine.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.state.Phase;
import org.junit.jupiter.api.Test;

/**
 * Tests the fixed phase resolution order, RND-BG-020 (architecture.md §10): each round resolves
 * Planning → Execution → Regrouping → (next round's) Planning, and only leaving Regrouping
 * begins a new round.
 */
class RoundStructureTest {

    @Test
    void nextPhaseCyclesPlanningExecutionRegroupingPlanning() {
        assertEquals(Phase.EXECUTION, RoundStructure.nextPhase(Phase.PLANNING));
        assertEquals(Phase.REGROUPING, RoundStructure.nextPhase(Phase.EXECUTION));
        assertEquals(Phase.PLANNING, RoundStructure.nextPhase(Phase.REGROUPING));
    }

    @Test
    void beginsNewRoundOnlyForRegrouping() {
        assertFalse(RoundStructure.beginsNewRound(Phase.PLANNING));
        assertFalse(RoundStructure.beginsNewRound(Phase.EXECUTION));
        assertTrue(RoundStructure.beginsNewRound(Phase.REGROUPING));
    }

    @Test
    void phaseOrderConstantIsRndBg020() {
        assertEquals(RuleId.RND_BG_020, RoundStructure.PHASE_ORDER);
    }
}
