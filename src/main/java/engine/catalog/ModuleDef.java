package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;

/**
 * Printed, per-race module facts: purchase cost ({@code RES-BG-010}), the total number of
 * physical module tokens ({@code componentCount}; unrelated to {@code MOD-BG-010}'s Faction-Sheet
 * space cap, see {@code Catalog.moduleSpaceLimit}), and this module's printed effect(s) as {@code
 * Ability} data. Only Air Support carries any ({@code MOD-BG-040}/{@code 050}) — Supply ({@code
 * MOD-BG-020}) and R&D ({@code MOD-BG-030}) are enforced elsewhere, so their {@code ModuleDef}s
 * carry an empty {@code abilities} list.
 */
public record ModuleDef(ModuleDefId id, Cost cost, int componentCount, PVector<Ability> abilities)
        implements Serializable {
}
