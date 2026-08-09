package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Printed, owner-neutral facts about one installation type ({@code INST-BW-010}…{@code 050}): a
 * base-like token that controls an area but yields no resources ({@code INST-BW-020}). {@code
 * INST-BW-040} names four installations — Infested Command Center, Cerebrate, Overmind, Warp Gate —
 * but only the Infested Command Center prints a real physical component count independent of any
 * card (owner-confirmed: 2 per Zerg faction); the other three are one-per-card by construction
 * (minted only once their granting Stage I Leadership card resolves, BW3/BW4), so this catalog gets
 * exactly one real entry in this milestone. {@code componentCount} mirrors {@code
 * UnitDef#componentCount}'s own {@code UNIT-BG-050} meaning.
 *
 * <p>{@code unlocksUnits} (BW9.15, {@code INST-BW-050}): the unit types this installation type
 * unlocks for its owner to build, wherever it stands — mirrors {@code BuildingDef.unlocksUnits}'
 * own shape exactly (a {@code PVector} rather than {@code Optional}, since a bare {@code Optional}
 * field can't round-trip through this record's own {@code Serializable} — no proxy, unlike the
 * state-package records that need one). Infested Command Center's own "must have an Infested
 * Command Center on a planet to build Infested Terran units there, but he does not need a base on
 * that planet" clause is both the unlock condition itself (unlike every other unit, Infested Terran
 * has no {@code BuildingDef}-level or {@code TechRequiredUnitUnlock} unlock at all) and the reason
 * {@code RuleId.BLD_BG_040}'s ordinary friendly-base requirement is waived. Empty for every
 * installation type with no such clause (Overmind, Warp Gate — their own rules live on their
 * granting Stage I Leadership card or scenario text, not here).
 */
public record InstallationDef(
        InstallationDefId id, Race race, String printedName, int componentCount, PVector<UnitDefId> unlocksUnits)
        implements Serializable {

    /** Convenience overload for the common case: no unlocked unit (Overmind, Warp Gate). */
    public InstallationDef(InstallationDefId id, Race race, String printedName, int componentCount) {
        this(id, race, printedName, componentCount, TreePVector.empty());
    }
}
