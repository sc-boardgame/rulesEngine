package engine.catalog;

import engine.state.EventCardId;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.pcollections.HashTreePMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The full 70-card real base-game Event deck ({@code docs/data/event_cards.ods}) plus the seven
 * Brood War designs ({@code docs/data/bw_event_cards.ods}, {@code SET-BW-009}), transcribed
 * from the user's own source material rather than researched from memory — 25 Stage I, 25 Stage
 * II, 20 Stage III, matching {@code SET-BG-060}'s "up to 20 removed per stage" table exactly.
 * Pulled out of
 * {@link CatalogFixtures} so the Event deck's own {@link Stage} groups live together instead of
 * interleaved with Combat/Technology card data and the galaxy.
 */
final class EventCardFixtures {

    private EventCardFixtures() {
    }

    /**
     * One printed Event card. {@code count} is the number of physical copies (a named card with
     * multiple copies appears once here, expanded to {@code count} distinct {@link EventCardId}s
     * in {@link #eventCards()}, mirroring {@code TechCardFixtures.TechCardSpec}'s per-copy shape).
     * {@code keepInPlayArea} is derived from the printed text's own "Place in your play area"
     * instruction ({@code RuleId.REGR_BG_150}) — cards whose text describes some other
     * post-resolution fate not yet mechanically modeled (Stalling Tactic's "shuffle this card back
     * into the Event card deck") default to {@code false} (discarded). {@code strategy}/{@code
     * effects} are {@link EventCardDef}'s own fields, transcribed here identically.
     */
    private record EventCardSpec(
            String name, int count, boolean keepInPlayArea, EventCardKind kind, String cardText,
            PVector<Ability> abilities, boolean strategy, PVector<EventCardEffect> effects,
            ComponentAvailability availability) {

        /** A base-game design: shuffled into the Event deck under either ruleset ({@code SET-BW-009}). */
        EventCardSpec(
                String name, int count, boolean keepInPlayArea, EventCardKind kind, String cardText,
                PVector<Ability> abilities, boolean strategy, PVector<EventCardEffect> effects) {
            this(name, count, keepInPlayArea, kind, cardText, abilities, strategy, effects, ComponentAvailability.BOTH);
        }

        /** {@code this}, marked as one of the seven Brood War designs ({@code SET-BW-009}). */
        EventCardSpec broodWarOnly() {
            return new EventCardSpec(name, count, keepInPlayArea, kind, cardText, abilities, strategy, effects,
                    ComponentAvailability.BROOD_WAR_ONLY);
        }
    }

    private static EventCardSpec event(String name, int count, boolean keepInPlayArea, String cardText, Ability... abilities) {
        return new EventCardSpec(name, count, keepInPlayArea, EventCardKind.NORMAL, cardText,
                TreePVector.from(List.of(abilities)), false, TreePVector.empty());
    }

    /**
     * An ordinary (non-Strategy) design whose printed effect is a one-shot command-shaped action
     * carrying real {@link EventCardEffect} data — the unit/transport-gift designs. A
     * distinct name from {@link #event(String, int, boolean, String, Ability...)} rather than an
     * overload: a zero-length {@code Ability...}/{@code EventCardEffect...} call is ambiguous
     * between the two, and most of this file's own {@code event(...)} call sites pass no varargs
     * at all.
     */
    private static EventCardSpec eventWithEffects(
            String name, int count, boolean keepInPlayArea, String cardText, EventCardEffect... effects) {
        return new EventCardSpec(name, count, keepInPlayArea, EventCardKind.NORMAL, cardText,
                TreePVector.empty(), false, TreePVector.from(List.of(effects)));
    }

    /** One printed unit-gift OR-branch bundling a single unit type/count. */
    private static UnitGiftOption unitOption(UnitDefId unit, int count) {
        return new UnitGiftOption(unit, count);
    }

    /** One printed unit-gift OR-branch bundling two unit types/counts (Reinforcements/Flagship). */
    private static UnitGiftOption unitOption(UnitDefId firstUnit, int firstCount, UnitDefId secondUnit, int secondCount) {
        return new UnitGiftOption(TreePVector.from(List.of(
                new UnitGift(firstUnit, firstCount), new UnitGift(secondUnit, secondCount))));
    }

    private static EventCardSpec endDrawsNear(String name, int count, String cardText, EventCardEffect... effects) {
        return new EventCardSpec(name, count, false, EventCardKind.END_DRAWS_NEAR, cardText,
                TreePVector.empty(), false, TreePVector.from(List.of(effects)));
    }

    /**
     * A Strategy design: always kept in the play area once executed, always {@code strategy =
     * true} (driving {@code RuleId.REGR_BG_145}), carrying its own {@link
     * EventCardEffect} data instead of {@link Ability}.
     */
    private static EventCardSpec strategy(String name, int count, String cardText, EventCardEffect... effects) {
        return new EventCardSpec(name, count, true, EventCardKind.NORMAL, cardText,
                TreePVector.empty(), true, TreePVector.from(List.of(effects)));
    }

    /** {@code SET-BG-050}'s Stage I group — real printed composition, 25 total physical cards. */
    private static final List<EventCardSpec> STAGE_I_EVENT_CARDS = List.of(
            event("Advanced Reconnaissance", 2, true,
                    "Place in your play area. Discard at the start of a battle: Your opponent must play his Combat cards first in the battle, and he must place them all faceup.",
                    new Ability.ForcesOpponentCardsFirstFaceUp()),
            strategy("Aggressive Strategy", 2,
                    "Strategy Place in your play area. Your Combat card hand limit is increased by 1. In addition, you may draw 1 additional Combat card each time you start a battle. You must discard this card if you execute another Strategy Event card.",
                    new EventCardEffect.IncreasesCombatCardHandLimit(1),
                    new EventCardEffect.GrantsBonusCombatCardDrawWhenStartingBattle(1)),
            eventWithEffects("Base Construction", 2, false,
                    "Immediately purchase one building or module at a discount of 1 resource.",
                    new EventCardEffect.GrantsBuildingOrModule(false)),
            strategy("Defensive Strategy", 2,
                    "Strategy Place in your play area. Whenever an opponent starts a battle against you, you may draw 2 additional Combat cards. You must discard this card if you execute another Strategy Event card.",
                    new EventCardEffect.GrantsBonusCombatCardDrawWhenBattledAgainst(2)),
            eventWithEffects("Emergency Rerouting", 2, false,
                    "Move up to 2 of your transports to any other navigation routes OR Gain 1 free transport on any navigation route.",
                    new EventCardEffect.RelocatesOrGrantsTransports(2, 1)),
            event("Flawless Defense Plan", 2, true,
                    "Place in your play area. Discard at the start of a battle: In this battle, you gain +2 health in each skirmish.",
                    new Ability.GrantsBattleWideBonus(0, 2)),
            eventWithEffects("Navigation Error", 2, false,
                    "Choose either end of any z-axis navigation route. Switch its location with either end of any other z-axis navigation route. Transports on these routes move as well. Both ends of a z-axis navigation route may never connect to the same planet.",
                    new EventCardEffect.SwapsZAxisRouteEndpoints()),
            eventWithEffects("Preemptive Action", 1, true,
                    "Place in your play area. Discard at the start of the Planning Phase: Place one of your orders on any planet (according to normal placement rules). You will still place 4 more orders during this planning phase.",
                    new EventCardEffect.GrantsBonusOrderAtPlanningPhaseOpen()),
            eventWithEffects("Refinery Bombardement", 2, false,
                    "Choose one resource-providing area. If the resource is partially depleted, deplete it. If the resource is undepleted, partially deplete it.",
                    new EventCardEffect.DepleteAreas(1, false)),
            event("Retreat", 2, true,
                    "Place in your play area. Discard at the start of a battle: The battle is canceled and no cards are drawn. Move all of your units from the area into one friendly or empty area on the same planet. Units in excess of the unit limit are destroyed.",
                    new Ability.CancelsBattleBeforeCombatCardsDrawn()),
            eventWithEffects("Scouting Party", 2, false,
                    "Immediately gain the following units in one friendly or empty area. 2 free Marines OR 2 free Zerglings OR 1 free Zealot.",
                    new EventCardEffect.GainUnits(TreePVector.from(List.of(
                            unitOption(CatalogFixtures.TERRAN_MARINE, 2),
                            unitOption(CatalogFixtures.ZERG_ZERGLING, 2),
                            unitOption(CatalogFixtures.PROTOSS_ZEALOT, 1))))),
            eventWithEffects("Technological Advance", 2, false,
                    "Immediately purchase the technology of your choice at a discount of 1 resource. You may choose to add one of the purchased cards directly to your hand. Then shuffle your discard pile into your Combat deck.",
                    new EventCardEffect.GrantsTechnology(false)),
            strategy("Versatile Strategy", 2,
                    "Strategy Place in your play area. You may execute 2 Event cards during each future Regrouping Phase (instead of 1). You must discard this card if you execute another Strategy event card.",
                    new EventCardEffect.IncreasesEventCardsExecutedPerRegroupingPhase(1))
    );

    /** {@code SET-BG-050}'s Stage II group — real printed composition, 25 total physical cards. */
    private static final List<EventCardSpec> STAGE_II_EVENT_CARDS = List.of(
            strategy("Adaptive Strategy", 1,
                    "Strategy Place in your play area. When playing a Combat card directly from your deck, you may draw 2, look at them, and choose 1 to play and 1 to discard. You must discard this card if you execute another Strategy Event card.",
                    new EventCardEffect.OffersDrawTwoChooseOneFromDeck()),
            eventWithEffects("Air Support", 2, false,
                    "Immediately gain the following units in one friendly or empty area. 1 free Wraith OR 1 free Mutalisk OR 1 free Scout",
                    new EventCardEffect.GainUnits(TreePVector.from(List.of(
                            unitOption(CatalogFixtures.TERRAN_WRAITH, 1),
                            unitOption(CatalogFixtures.ZERG_MUTALISK, 1),
                            unitOption(CatalogFixtures.PROTOSS_SCOUT, 1))))),
            eventWithEffects("Brilliant Engineering", 1, false, "Immediately receive one free building or module.",
                    new EventCardEffect.GrantsBuildingOrModule(true)),
            event("Flawless Attack Plan", 2, true,
                    "Place in your play area. Discard at the start of a battle: In this battle, you gain +2 attack in each skirmish.",
                    new Ability.GrantsBattleWideBonus(2, 0)),
            strategy("Industrial Strategy", 1,
                    "Strategy Place in your play area. At the start of each Regrouping Phase: You may spend 1 mineral and 1 gas to gain 1 conquest point. You must discard this card if you execute another Strategy Event card.",
                    new EventCardEffect.OffersConquestPointForResourceCostAtRegroupingOpen(new Cost(1, 1), 1)),
            eventWithEffects("Invasion Preparation", 2, false,
                    "Immediately gain 1 free transport in each of two different navigation routes OR Gain 1 free Wraith, Scout, or Mutalisk in one friendly area.",
                    new EventCardEffect.GainUnitsOrTransports(TreePVector.from(List.of(
                            unitOption(CatalogFixtures.TERRAN_WRAITH, 1),
                            unitOption(CatalogFixtures.PROTOSS_SCOUT, 1),
                            unitOption(CatalogFixtures.ZERG_MUTALISK, 1))), 2)),
            strategy("Progressive Strategy", 2,
                    "Strategy Place in your play area. At the start of each Regrouping Phase: You may draw the top card of the Event deck. You must discard this card if you execute another Strategy Event card.",
                    new EventCardEffect.OffersEventCardDrawAtRegroupingOpen()),
            eventWithEffects("Refinery Sabotage", 2, false,
                    "Choose up to two resource-providing areas. In each of the areas, if the resource is partially depleted, deplete it. If the resource is undepleted, partially deplete it.",
                    new EventCardEffect.DepleteAreas(2, true)),
            eventWithEffects("Reinforcements", 2, false,
                    "Immediately gain the following units in one friendly or empty area. 1 free Marine and 1 free Siege Tank OR 1 free Hydralisk and 1 free Ultralisk OR 1 free Zealot and 1 free Reaver",
                    new EventCardEffect.GainUnits(TreePVector.from(List.of(
                            unitOption(CatalogFixtures.TERRAN_MARINE, 1, CatalogFixtures.TERRAN_SIEGE_TANK, 1),
                            unitOption(CatalogFixtures.ZERG_HYDRALISK, 1, CatalogFixtures.ZERG_ULTRALISK, 1),
                            unitOption(CatalogFixtures.PROTOSS_ZEALOT, 1, CatalogFixtures.PROTOSS_REAVER, 1))))),
            event("Retreat", 2, true,
                    "Place in your play area. Discard at the start of a battle: The battle is canceled and no cards are drawn. Move all of your units from the area into one friendly or empty area on the same planet. Units in excess of the unit limit are destroyed.",
                    new Ability.CancelsBattleBeforeCombatCardsDrawn()),
            eventWithEffects("Rich Vein", 2, false,
                    "Immediately gain 2 free workers and place them in your Worker Pool area. You may then remove a partially depleted token from one resource of your choice. (If you do, also flip the corresponding Resource card faceup.)",
                    new EventCardEffect.GrantsWorkersAndOptionallyUndepletesArea(2)),
            eventWithEffects("Saboteur", 2, false,
                    "Choose one Event card in an opponent's play area and discard it from play.",
                    new EventCardEffect.DiscardsOpponentsEventCard()),
            strategy("Specialized Strategy", 1,
                    "Strategy Place in your play area. At the start of each Regrouping Phase: Choose up to 2 Combat cards from your discard pile or deck and add them to your hand. You must discard this card if you execute another Strategy event card.",
                    new EventCardEffect.OffersCombatCardRecoveryAtRegroupingOpen(2)),
            eventWithEffects("Stellar Maelstrom", 2, false,
                    "Immediately choose one navigation route. Any transports in the navigation route are destroyed.",
                    new EventCardEffect.DestroysTransportsOnChosenRoute()),
            eventWithEffects("Unexpected Action", 1, true,
                    "Place in your play area. Discard at the end of the Planning Phase: Place one of your orders on any planet (according to normal placement rules). This will be the fifth order you place this phase.",
                    new EventCardEffect.GrantsBonusOrderAtPlanningPhaseClose())
    );

    /** {@code SET-BG-050}'s Stage III group — real printed composition, 20 total physical cards. */
    private static final List<EventCardSpec> STAGE_III_EVENT_CARDS = List.of(
            eventWithEffects("Accelerated Progress", 2, false,
                    "Draw the top card of the Event deck and immediately execute it.",
                    new EventCardEffect.DrawsAndExecutesTopEventCard()),
            eventWithEffects("Double Time", 2, true,
                    "Place in your play area. Immediately before executing one of your orders: You may discard this card to remove all of your workers from your Resource cards and place them in your Worker Pool area.",
                    new EventCardEffect.AllowsWorkersRecalledBeforeOrderExecution()),
            eventWithEffects("Flagship", 2, false,
                    "Immediately gain the following units in one friendly or empty area. 1 free Battlecruiser OR 1 free Guardian and 1 free Scourge OR 1 free Carrier",
                    new EventCardEffect.GainUnits(TreePVector.from(List.of(
                            unitOption(CatalogFixtures.TERRAN_BATTLECRUISER, 1),
                            unitOption(CatalogFixtures.ZERG_GUARDIAN, 1, CatalogFixtures.ZERG_SCOURGE, 1),
                            unitOption(CatalogFixtures.PROTOSS_CARRIER, 1))))),
            eventWithEffects("Informant", 2, false,
                    "Immediately take one Event card that is in an opponent's play area and execute it (place it in your play area instead).",
                    new EventCardEffect.StealsAndExecutesOpponentsEventCard()),
            eventWithEffects("Materials Shortage", 1, false,
                    "Choose up to three resource-providing areas. In each of the areas, if the resource is paprtially depleted, deplete it. If the resource is undepleted, partially deplete it.",
                    new EventCardEffect.DepleteAreas(3, true)),
            eventWithEffects("Stalling Tactic", 3, false,
                    "Gain 1 conquest point and shuffle this card back into the Event card deck.",
                    new EventCardEffect.GrantsConquestPointAndReshufflesIntoDeck(1)),
            eventWithEffects("Surprise Assault", 2, false,
                    "Immediately choose one area. You may move up to two of your units from the chose area to one empty or friendy area on any planet. Units in excess of the unit limit are destroyed.",
                    new EventCardEffect.RelocatesUpToNUnitsToAnyPlanet(2)),
            eventWithEffects("Technological Breakthrough", 2, false,
                    "Immediately receive the technology of your choice for free. You may choose to add any of the newly gained Technology cards directly into your hand. Then shuffle your discard pile into your Combat deck.",
                    new EventCardEffect.GrantsTechnology(true)),
            endDrawsNear("The End Draws Near", 3,
                    "You must immediately execute this card and place it into the common play area. You may either gain 1 conquest point OR execute another Event card. If two or more The End Draws Near cards are in the common play area at the end of the Play Event Cards step, the game ends.",
                    new EventCardEffect.OffersConquestPointOrExecutesAnotherEventCard(1)),
            strategy("Unconventional Strategy", 1,
                    "Strategy Place in your play area. You may use each of your special orders each Planning Phase (no matter how many R&D modules you have). You must discard this card if you execute another Strategy Event card.",
                    new EventCardEffect.IgnoresResearchModuleCapForSpecialOrders())
    );

    /**
     * {@code SET-BW-009}'s seven Brood War designs ({@code docs/data/bw_event_cards.ods}: 3 Stage I,
     * 3 Stage II, 1 Stage III), shuffled into the matching Stage groups under a Brood War ruleset
     * only. Their printed text is transcribed now (BW11's shared seam); each design's own {@link
     * EventCardEffect} lands with its own BW11 sub-milestone, and until then executing it resolves
     * with no immediate effect — {@code EventCardDecider#resolveEffect}'s own no-effect fallthrough,
     * the same one every battle-modifier design already takes. {@code keepInPlayArea} follows the
     * printed "Place in your play area" ({@code RuleId.REGR_BG_150}); Heroic Strategy is the one
     * Strategy design ({@code RuleId.REGR_BG_145}). Xel'Naga Artifact is spelled with a plain
     * apostrophe, as every other printed name in this file is.
     */
    private static final List<EventCardSpec> BROOD_WAR_STAGE_I_EVENT_CARDS = List.of(
            eventWithEffects("Desperate Measures", 1, true,
                    "Place in your play area. After revealing a special order during the Action Phase, you may discard this card to execute it and place it back in your pile of unused order tokens (instead of in your special order pool).",
                    new EventCardEffect.ExecutesRevealedSpecialOrderOutsidePool())
                    .broodWarOnly(),
            eventWithEffects("Encrypted Data Chip", 1, false,
                    "Receive 1 mineral or 1 gas resource token. You may then immediately purchase one of the following technologies for free: \u201cParasite\u201d, \u201cCloaking Field\u201d, or \u201cRestoration\u201d.",
                    new EventCardEffect.GrantsResourceTokensThenOffersFreeRaceTechnology(
                            HashTreePMap.empty(), 1, HashTreePMap.from(Map.of(
                                    Race.ZERG, "Parasite", Race.PROTOSS, "Cloaking Field", Race.TERRAN, "Restoration"))))
                    .broodWarOnly(),
            eventWithEffects("Subtle Planning", 1, true,
                    "Place in your play area. During the \u201cChoose Leadership cards\u201d step of the Regrouping Phase, you may discard this card to choose your Leadership card after all other players have revealed theirs.",
                    new EventCardEffect.DefersOwnLeadershipChoiceUntilOthersReveal())
                    .broodWarOnly()
    );

    /** See {@link #BROOD_WAR_STAGE_I_EVENT_CARDS}. */
    private static final List<EventCardSpec> BROOD_WAR_STAGE_II_EVENT_CARDS = List.of(
            eventWithEffects("Fortified Position", 1, false,
                    "Immediately execute a Defend order, then place it back in your pile of unused order tokens.",
                    new EventCardEffect.ExecutesDefendOrder())
                    .broodWarOnly(),
            strategy("Heroic Strategy", 1,
                    "Strategy: Place in your play area: Gain Collateral Damage in skirmishes where you exceed your opponent\u2019s health by 3 or more, or you have a front-line hero unit. You must discard this card if you execute another Strategy Event card.",
                    new EventCardEffect.GrantsBattleAbilities(TreePVector.singleton(
                            AbilityFixtures.grantsCollateralDamage(new GainCondition.AnyOf(TreePVector.from(List.of(
                                    new GainCondition.ExceedsOpposingHealthBy(3),
                                    new GainCondition.OwnFrontLineIsAnyHero())))))))
                    .broodWarOnly(),
            eventWithEffects("Xel'Naga Artifact", 1, false,
                    "Receive 2 mineral and 1 gas resource tokens. You may then immediately purchase one of the following technologies for free: \u201cConsume\u201d, \u201cDefensive Matrix\u201d, or \u201cMaelstrom\u201d.",
                    // "Defensive Matrix" is the card's own spelling of the Terran technology
                    // catalogued as "Defense Matrix".
                    new EventCardEffect.GrantsResourceTokensThenOffersFreeRaceTechnology(
                            HashTreePMap.from(Map.of(ResourceType.MINERAL, 2, ResourceType.GAS, 1)), 0,
                            HashTreePMap.from(Map.of(
                                    Race.ZERG, "Consume", Race.TERRAN, "Defense Matrix", Race.PROTOSS, "Maelstrom"))))
                    .broodWarOnly()
    );

    /** See {@link #BROOD_WAR_STAGE_I_EVENT_CARDS}. */
    private static final List<EventCardSpec> BROOD_WAR_STAGE_III_EVENT_CARDS = List.of(
            eventWithEffects("Inspiring Leadership", 1, false,
                    "Immediately select and execute one of your unused Stage II Leadership cards.",
                    new EventCardEffect.ExecutesUnusedStageIILeadershipCard())
                    .broodWarOnly()
    );

    /**
     * The full 77-card real Event deck pool (70 base-game, 7 Brood War), keyed by {@link
     * EventCardId} — the state id type, following the same "no duplicate-shape key" reasoning {@code Catalog.resourceCards} follows,
     * since an Event card's id already names one fixed, printed physical card.
     * {@code EventCardKind.END_DRAWS_NEAR} reflects this real data: only one printed card needs
     * both {@code REGR-BG-160}'s "must be played" and {@code
     * REGR-BG-170}'s "goes to the common play area" behavior, so the illustrative {@code
     * END_IS_NEAR} kind — never backed by any real component — is retired rather than ingested.
     */
    static Map<EventCardId, EventCardDef> eventCards() {
        Map<EventCardId, EventCardDef> cards = new LinkedHashMap<>();
        int nextId = 1;
        // Base-game designs first, then the Brood War designs: every base-game card keeps the id it
        // had before BW11 appended the seven new ones (ids 71..77), so recorded games and fixtures
        // naming a base-game card by id stay valid.
        for (boolean broodWar : List.of(false, true)) {
            for (Stage stage : List.of(Stage.I, Stage.II, Stage.III)) {
                List<EventCardSpec> specs = broodWar
                        ? switch (stage) {
                            case I -> BROOD_WAR_STAGE_I_EVENT_CARDS;
                            case II -> BROOD_WAR_STAGE_II_EVENT_CARDS;
                            case III -> BROOD_WAR_STAGE_III_EVENT_CARDS;
                        }
                        : switch (stage) {
                            case I -> STAGE_I_EVENT_CARDS;
                            case II -> STAGE_II_EVENT_CARDS;
                            case III -> STAGE_III_EVENT_CARDS;
                        };
                for (EventCardSpec spec : specs) {
                    for (int i = 0; i < spec.count(); i++) {
                        EventCardId id = new EventCardId(nextId++);
                        cards.put(id, new EventCardDef(
                                spec.name(), spec.kind(), stage, spec.keepInPlayArea(), spec.cardText(),
                                spec.abilities(), spec.strategy(), spec.effects(), spec.availability()));
                    }
                }
            }
        }
        return cards;
    }

    /**
     * A convenience handle onto one real, ordinary Stage I card and one real "The End Draws Near"
     * card — computed off {@link #eventCards()}'s real content rather than a hardcoded id,
     * so fixtures/tests needing "some normal card" or "the mandatory/end-game card" don't depend
     * on exactly where in the real 70-card deck either one happens to land.
     */
    static EventCardId firstEventCardOfKind(EventCardKind kind) {
        return eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().kind() == kind)
                .map(Map.Entry::getKey)
                .min(Comparator.comparingInt(EventCardId::index))
                .orElseThrow();
    }
}
