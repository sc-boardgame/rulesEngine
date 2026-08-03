package engine.catalog;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.PVector;

/**
 * M9.8's own "authoring audit": the mechanical guard against a silently unimplemented card
 * (docs/plans/m9-combat-cards-keywords-plan.md's M9.8 bullet) — every {@link CardDef} whose
 * printed {@code cardText} is non-empty must carry at least one typed {@link Ability}, so a card
 * nobody ever transcribed shows up as a failing test rather than as a quiet gap only a manual
 * cross-check against {@code docs/data/*_combat_cards.ods}/{@code *_tech_cards.ods} would catch.
 *
 * <p>{@link #DELIBERATELY_DEFERRED} is the one narrow, cited exception: Summon Archon/Guardian
 * Aspect's entire printed text ("you may now build [X] units by paying [cost] and destroying
 * [N] friendly [Y] units") is a Build-order unlock (BLG-BG-070/080/090) — {@code engine.effect}'s
 * {@code HookPoint}/{@code Ability} vocabulary exists to dispatch battle/Mobilize-time behavior
 * (docs/architecture.md §8), not to gate {@code Command.BuildUnit} legality, which belongs to
 * {@code engine.query.ConstructionQuery} and is M10 scope (docs/implementation-plan.md's M10
 * bullet: "BLG-BG-* buildings + the building→unit reference table"). Forcing this into an {@code
 * Ability} variant now — before M10's own Build-order-unlock design exists — would guess at a
 * shape rather than build the one M10 actually needs. M10 has since landed that design: both
 * cards carry a {@link TechRequiredUnitUnlock} (see {@link TechCardFixtures}) consumed by {@code
 * ConstructionQuery.unitTypeUnlocked}, so their printed text is fully implemented — just never as
 * an {@code Ability}, which is exactly the distinction this test exists to preserve.
 */
class AbilityAuthoringAuditTest {

    private static final Set<String> DELIBERATELY_DEFERRED = Set.of(
            "Summon Archon", "Guardian Aspect",
            // Brood War Finding F4's three replacement carriers (BW1) — the same Build-order-unlock
            // shape, now TechRequiredUnitUnlock's own pluralized (PVector) form.
            "Lurker Aspect", "Guardian And Devourer Aspect", "Summon Archon and Dark Archon");

    private static PVector<Ability> abilitiesOf(CardDef card) {
        return switch (card) {
            case CardDef.CombatCard.Standard s -> s.abilities();
            case CardDef.CombatCard.Reinforcement r -> r.abilities();
            case CardDef.TechnologyCard t -> switch (t.outcome()) {
                case TechnologyOutcome.JoinsCombatDeckAsStandard o -> o.abilities();
                case TechnologyOutcome.JoinsCombatDeckAsReinforcement o -> o.abilities();
                case TechnologyOutcome.PermanentPlayAreaEffect o -> o.abilities();
            };
        };
    }

    @Test
    void everyCardWithPrintedTextHasAtLeastOneTypedAbility() {
        for (CardDef card : CatalogFixtures.m1Stub().cards().values()) {
            if (card.cardText().isEmpty() || DELIBERATELY_DEFERRED.contains(card.printedName())) {
                continue;
            }
            assertFalse(abilitiesOf(card).isEmpty(),
                    card.printedName() + " has printed cardText but an empty ability list: \"" + card.cardText() + "\"");
        }
    }

    /** The deferred exception set itself stays genuinely unauthored — proves the carve-out isn't stale. */
    @Test
    void deliberatelyDeferredCardsAreStillUnauthored() {
        for (CardDef card : CatalogFixtures.m1Stub().cards().values()) {
            if (DELIBERATELY_DEFERRED.contains(card.printedName())) {
                assertTrue(abilitiesOf(card).isEmpty(),
                        card.printedName() + " now has abilities — narrow the DELIBERATELY_DEFERRED exception.");
            }
        }
    }
}
