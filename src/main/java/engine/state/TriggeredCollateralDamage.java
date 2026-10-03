package engine.state;

import java.io.Serializable;

/**
 * {@code RuleId.KEY_BW_240} (Collateral Damage): one triggered Collateral Damage grant, held in
 * {@code Frame.BattleFrame.triggeredCollateralDamage} from the skirmish whose end-of-Destroy-Units
 * check found it (Step 7) until it is resolved once <em>every</em> skirmish of the battle has
 * resolved. {@code docs/reference/Ambiguous_rules_HQ_revised.pdf} ("Collateral Damage Timing"):
 * "Collateral damage is checked for and triggered after ALL skirmishes are resolved (rather than
 * after each individual skirmish)" — so the trigger is recorded per skirmish, while that
 * skirmish's own cards and frozen values still decide whether the grant is active, but the owner's
 * choice is deferred to the end of the Resolve Skirmishes step.
 *
 * <p>{@code skirmishIndex} names the skirmish whose front-line unit carries the grant; {@code side}
 * is that front line's own side, whose controller chooses.
 */
public record TriggeredCollateralDamage(int skirmishIndex, BattleSide side) implements Serializable {
}
