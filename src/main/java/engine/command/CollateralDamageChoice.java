package engine.command;

import java.io.Serializable;

/**
 * {@code RuleId.KEY_BW_240} (Collateral Damage): the three-way choice {@code
 * Command.ChooseCollateralDamageTarget} carries once a card-granted {@code
 * Ability.GrantsCollateralDamage} triggers. No fields on any variant: an area holds at most one
 * enemy base and one enemy installation ({@code RuleId.INST_BW_010}'s one-per-area cap) and names
 * exactly one Resource card, so which entity is destroyed is fully determined by which variant is
 * named — {@code engine.reduce.decider.SkirmishResolutionDecider} resolves the concrete target
 * from board state, not from a field here.
 */
public sealed interface CollateralDamageChoice extends Serializable {

    /** Destroy the one enemy base in the battle's own area. */
    record DestroyBase() implements CollateralDamageChoice {
    }

    /** Destroy the one enemy installation in the battle's own area. */
    record DestroyInstallation() implements CollateralDamageChoice {
    }

    /** Destroy every enemy worker on the battle's own area's Resource card. */
    record DestroyAllWorkers() implements CollateralDamageChoice {
    }
}
