package engine.catalog;

import java.io.Serializable;

/**
 * A tech-required unit's Build-order unlock ({@code RuleId.BLG_BG_070}/{@code BLG_BG_080}/
 * {@code BLG_BG_090}) — the structured shape M9.8's {@code AbilityAuthoringAuditTest} deferred to
 * "M10's own Build-order-unlock design" for Summon Archon/Guardian Aspect. Once {@code
 * Player.playAreaTechnologies} carries the granting {@code CardDef.TechnologyCard}, {@code unit}
 * becomes buildable via {@code Command.BuildUnit} on any planet ({@code RuleId.BLG_BG_080}: even
 * one with no friendly base), at {@code cost}, plus the additional cost of destroying {@code
 * destroyCount} existing friendly {@code destroys} units on the active planet ({@code
 * RuleId.BLG_BG_090}) in the same area the new unit occupies.
 */
public record TechRequiredUnitUnlock(UnitDefId unit, Cost cost, UnitDefId destroys, int destroyCount)
        implements Serializable {
}
