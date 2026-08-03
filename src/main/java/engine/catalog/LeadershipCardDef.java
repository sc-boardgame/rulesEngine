package engine.catalog;

import engine.state.LeadershipCardId;
import java.io.Serializable;
import org.pcollections.PVector;

/**
 * Printed facts about one Leadership card ({@code LEAD-BW-010}), keyed by {@link
 * LeadershipCardId} in {@link Catalog#leadershipCards} — hand-transcribed from {@code
 * docs/data/bw_leadership_cards.ods} (42 cards: 6 factions × (3 Stage I + 2 Stage II + 2 Stage
 * III)).
 *
 * <p>{@code startingUnits}/{@code startingWorkers}/{@code startingTransports} are populated only
 * for Stage I cards ({@code LEAD-BW-060}, {@code GAL-BW-145}) — empty/zero for every Stage
 * II/III card, which prints no starting roster at all.
 *
 * <p>{@code specialVictoryTrait} ({@code LEAD-BW-070}) and {@code heroTrait} ({@code
 * LEAD-BW-080}) are printed traits, not effects — they need no {@link LeadershipCardEffect} of
 * their own: the Special Victory trait is consumed directly by {@code WIN-BW-045}'s gate (F10:
 * the objective itself already lives in {@code Catalog.specialVictoryObjectives}, keyed by {@code
 * Faction}, not duplicated here), and the Hero trait is consumed by BW10's own hero-granting
 * machinery once it exists. {@code keepInPlayArea} mirrors {@code EventCardDef}'s own field of
 * the same name ({@code LEAD-BW-050}): true for a card whose text says "Place in your play area"
 * (or the equivalent "place this card underneath your Faction Sheet" phrasing Endless
 * Hunger/Orbital Platform use for the same lasting effect) or that carries the Special Victory or
 * Hero trait — false for a genuinely one-time effect removed from the game once resolved.
 *
 * <p>{@code effects} mirrors {@link EventCardDef#effects} exactly: hand-transcribed {@link
 * LeadershipCardEffect} data for a card whose own mechanic has been authored, empty for one that
 * hasn't yet (withheld from {@code legalCommands} until it is — see {@code
 * docs/brood-war-plan.md} §6's "authored in the milestone that owns its mechanic" scheduling) or
 * whose only printed effect is the {@code specialVictoryTrait} flag alone.
 */
public record LeadershipCardDef(
        Faction faction,
        Stage stage,
        String printedName,
        PVector<UnitDefId> startingUnits,
        int startingWorkers,
        int startingTransports,
        String cardText,
        boolean specialVictoryTrait,
        boolean heroTrait,
        boolean keepInPlayArea,
        PVector<LeadershipCardEffect> effects
) implements Serializable {
}
