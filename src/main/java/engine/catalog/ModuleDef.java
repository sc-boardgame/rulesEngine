package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;

/**
 * Printed, per-race module facts: purchase cost ({@code RES-BG-010}), the total number of
 * physical module tokens a faction of that race has ({@code componentCount} — unrelated to
 * {@code MOD-BG-010}'s own Faction-Sheet space cap, see {@code Catalog.moduleSpaceLimit}), and
 * (M10.3) this module's own printed effect(s) as {@code Ability} data. Air Support is the only
 * base-game module type that carries any ({@code MOD-BG-040}/{@code 050}) — Supply's effect
 * ({@code MOD-BG-020}) is a build-limit formula read directly off {@code Player.moduleCounts}
 * ({@code engine.query.ConstructionQuery#unitBuildLimit}), and R&D's ({@code MOD-BG-030}) is a
 * special-order placement-count gate, neither of which is an {@code engine.effect} hook — so
 * every Supply/R&D {@code ModuleDef} carries an empty {@code abilities} list.
 */
public record ModuleDef(ModuleDefId id, Cost cost, int componentCount, PVector<Ability> abilities)
        implements Serializable {
}
