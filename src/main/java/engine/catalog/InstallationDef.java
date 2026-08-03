package engine.catalog;

import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one installation type ({@code INST-BW-010}…{@code 050}): a
 * base-like token that controls an area but yields no resources ({@code INST-BW-020}). {@code
 * INST-BW-040} names four installations — Infested Command Center, Cerebrate, Overmind, Warp Gate —
 * but only the Infested Command Center prints a real physical component count independent of any
 * card (owner-confirmed: 2 per Zerg faction); the other three are one-per-card by construction
 * (minted only once their granting Stage I Leadership card resolves, BW3/BW4), so this catalog gets
 * exactly one real entry in this milestone. {@code componentCount} mirrors {@code
 * UnitDef#componentCount}'s own {@code UNIT-BG-050} meaning.
 */
public record InstallationDef(InstallationDefId id, Race race, String printedName, int componentCount)
        implements Serializable {
}
