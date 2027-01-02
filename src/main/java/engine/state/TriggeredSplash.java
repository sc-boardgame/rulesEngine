package engine.state;

import java.io.Serializable;

/**
 * {@code RuleId.KEY_BG_140}/{@code RuleId.KEY_BG_170}: one splash-damage casualty obligation, held
 * in {@code Frame.BattleFrame.triggeredSplash} from the moment it triggers (some skirmish, Step 7)
 * until it resolves (Step 8, {@code BTL-BG-240}). {@code side} is always the side whose own
 * ability is responsible; {@code KEY-BG-190}'s own "the affected opponent" is derived from it (the
 * <em>opposing</em> side), never stored redundantly. Deliberately carries no printed
 * restriction/icon data of its own: {@link CardTriggered}'s {@code card} is looked up fresh against
 * the catalog wherever resolution needs it, since its own printed type/icon restriction is fixed
 * data, not skirmish-dependent. No {@code engine.catalog} value type is held here (only {@link
 * CardId}, an id): {@code state} may reference catalog ids but not catalog logic types, per
 * docs/architecture.md §10's dependency direction.
 */
public sealed interface TriggeredSplash extends Serializable {

    BattleSide side();

    /**
     * An ordinary triggered {@code Ability.Splash} card — {@code card} is looked up in the catalog
     * at resolution time both for its own restriction/icon data and for {@code KEY-BG-210}'s own
     * "goes to its owner's discard pile" (or, if it also carries {@code Ability.
     * ReturnsToTechnologyDeck}, his Technology deck instead). {@code owner} is who it goes back to,
     * not {@code side}'s player for a card a mind-controlled unit used ({@code RuleId.KEY_BW_260}).
     * {@code skirmishIndex} is the skirmish it was played in.
     */
    record CardTriggered(BattleSide side, CardId card, PlayerId owner, int skirmishIndex) implements TriggeredSplash {
    }

    /**
     * {@code engine.catalog.Ability.NukeExtraCasualties}'s own unrestricted, cardless casualty
     * obligation (Nuke) — two of these are scheduled per trigger, one entry each, since {@code
     * TriggeredSplash} entries are resolved one casualty at a time regardless of variant.
     */
    record ExtraCasualty(BattleSide side) implements TriggeredSplash {
    }
}
