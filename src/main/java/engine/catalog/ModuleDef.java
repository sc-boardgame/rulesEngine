package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;

/**
 * Printed, per-race module facts: purchase cost ({@code RES-BG-010}), the total number of
 * physical module tokens ({@code componentCount}; unrelated to {@code MOD-BG-010}'s Faction-Sheet
 * space cap, see {@code Catalog.moduleSpaceLimit}), and this module's printed effect(s) as {@code
 * Ability} data. Only Air Support carries any ({@code MOD-BG-040}/{@code 050}) — Supply ({@code
 * MOD-BG-020}) and R&D ({@code MOD-BG-030}) are enforced elsewhere, so their {@code ModuleDef}s
 * carry an empty {@code abilities} list. Brood War's three new module types (Defensive, Assist,
 * Offensive — {@code MOD-BW-110}…{@code 140}) carry an empty {@code abilities} list too: their
 * effects are command-gated ({@code Command.UseDefensiveModule}) or read directly off {@code
 * Player.moduleCounts()} at each governed rule's own call site, not folded into the pooled
 * {@code Ability} list {@code BattleQuery.playAreaAbilitiesFor} builds.
 *
 * <p>{@code availability} is {@code SET-BW-007}'s per-component availability marker ({@link
 * ComponentAvailability}) — {@code BOTH} for every base-game module, {@code BROOD_WAR_ONLY} for
 * Defensive/Assist/Offensive.
 */
public record ModuleDef(
        ModuleDefId id, Cost cost, int componentCount, PVector<Ability> abilities, ComponentAvailability availability)
        implements Serializable, HasAvailability {

    /** Convenience overload for the common base-game case: available in both rulesets. */
    public ModuleDef(ModuleDefId id, Cost cost, int componentCount, PVector<Ability> abilities) {
        this(id, cost, componentCount, abilities, ComponentAvailability.BOTH);
    }
}
