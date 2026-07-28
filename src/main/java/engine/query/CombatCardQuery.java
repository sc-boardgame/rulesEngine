package engine.query;

import engine.catalog.Ability;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.TechnologyOutcome;
import engine.state.CardId;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * A {@code CardId}'s effective Combat-card face, once a {@code CardDef.TechnologyCard} whose
 * {@code TechnologyOutcome} is {@code JoinsCombatDeckAsStandard}/{@code JoinsCombatDeckAsReinforcement}
 * ({@code RuleId.RCH_BG_060}/{@code RCH_BG_070}) has been shuffled into a player's Combat deck: per
 * {@code TechnologyOutcome}'s own doc, "a card that joins the Combat deck <i>is</i> a Combat card
 * once there" — but {@code catalog.cards().get(id)} keeps returning the printed {@code
 * CardDef.TechnologyCard} forever, since a card's catalog entry never changes kind. Every site that
 * needs to place/draw/value such a card as a standard or reinforcement Combat card resolves it
 * through here instead of matching {@code catalog.cards().get(id)} directly, so a Technology-card
 * -origin Combat card behaves identically to a printed one.
 */
public final class CombatCardQuery {

    private CombatCardQuery() {
    }

    /** {@code id}'s standard-card face, native or synthesized from a {@code JoinsCombatDeckAsStandard} outcome. */
    public static Optional<CardDef.CombatCard.Standard> asStandard(Catalog catalog, CardId id) {
        CardDef def = catalog.cards().get(id);
        if (def instanceof CardDef.CombatCard.Standard standard) {
            return Optional.of(standard);
        }
        if (def instanceof CardDef.TechnologyCard tech
                && tech.outcome() instanceof TechnologyOutcome.JoinsCombatDeckAsStandard outcome) {
            return Optional.of(new CardDef.CombatCard.Standard(
                    tech.id(), tech.printedName(), outcome.majorAttack(), outcome.majorHealth(),
                    outcome.minorAttack(), outcome.minorHealth(), outcome.matchingUnits(), tech.cardText(),
                    outcome.abilities()));
        }
        return Optional.empty();
    }

    /** {@code id}'s reinforcement-card face, native or synthesized from a {@code JoinsCombatDeckAsReinforcement} outcome. */
    public static Optional<CardDef.CombatCard.Reinforcement> asReinforcement(Catalog catalog, CardId id) {
        CardDef def = catalog.cards().get(id);
        if (def instanceof CardDef.CombatCard.Reinforcement reinforcement) {
            return Optional.of(reinforcement);
        }
        if (def instanceof CardDef.TechnologyCard tech
                && tech.outcome() instanceof TechnologyOutcome.JoinsCombatDeckAsReinforcement outcome) {
            return Optional.of(new CardDef.CombatCard.Reinforcement(
                    tech.id(), tech.printedName(), outcome.matchingUnits(), outcome.matchesSupportUnits(),
                    tech.cardText(), outcome.abilities()));
        }
        return Optional.empty();
    }

    /** {@code id}'s printed {@code Ability} list, standard or reinforcement face alike. */
    public static PVector<Ability> abilitiesOf(Catalog catalog, CardId id) {
        Optional<CardDef.CombatCard.Standard> standard = asStandard(catalog, id);
        if (standard.isPresent()) {
            return standard.get().abilities();
        }
        Optional<CardDef.CombatCard.Reinforcement> reinforcement = asReinforcement(catalog, id);
        if (reinforcement.isPresent()) {
            return reinforcement.get().abilities();
        }
        throw new IllegalStateException("Not a Combat card: " + id);
    }
}
