package engine.catalog;

import static engine.catalog.AbilityFixtures.abilities;
import static engine.catalog.AbilityFixtures.extendsCombatCardMatching;
import static engine.catalog.AbilityFixtures.forcesOpponentToDestroyMatchingUnit;
import static engine.catalog.AbilityFixtures.gain;
import static engine.catalog.AbilityFixtures.grantsCollateralDamage;
import static engine.catalog.AbilityFixtures.grantsBattleWideBonus;
import static engine.catalog.AbilityFixtures.matchingType;
import static engine.catalog.AbilityFixtures.onDestructionDestroyEnemyOnPlanet;
import static engine.catalog.AbilityFixtures.ownFrontLineIs;
import static engine.catalog.AbilityFixtures.ownFrontLineIsHero;
import static engine.catalog.AbilityFixtures.sacrifice;
import static engine.catalog.AbilityFixtures.usesMajorCombatCardValues;

import engine.state.LeadershipCardId;
import engine.state.OrderType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pcollections.TreePVector;

/**
 * The full 42-card real Leadership card library ({@code docs/data/bw_leadership_cards.ods}: 6
 * factions × (3 Stage I + 2 Stage II + 2 Stage III)), transcribed from the user's own source
 * material rather than researched from memory — mirrors {@link EventCardFixtures}'s own house
 * style. Pulled out of {@link CatalogFixtures} for the same reason that file is.
 *
 * <p>Every card's printed data (name, stage, starting roster, traits, text) is transcribed here
 * regardless of whether its mechanic has been authored yet; {@link LeadershipCardDef#effects} is
 * the one field left empty for a card whose owning milestone hasn't landed (docs/brood-war-plan.md
 * §6's own scheduling table) — see {@link #stageI} below for exactly which of the 18 Stage I cards
 * are BW3-scoped.
 */
final class LeadershipCardFixtures {

    private LeadershipCardFixtures() {
    }

    private static final UnitDefId ZERGLING = new UnitDefId("zerg_zergling");
    private static final UnitDefId HYDRALISK = new UnitDefId("zerg_hydralisk");
    private static final UnitDefId INFESTED_TERRAN = new UnitDefId("zerg_infested_terran");
    private static final UnitDefId MARINE = new UnitDefId("terran_marine");
    private static final UnitDefId FIREBAT = new UnitDefId("terran_firebat");
    private static final UnitDefId VULTURE = new UnitDefId("terran_vulture");
    private static final UnitDefId GHOST = new UnitDefId("terran_ghost");
    private static final UnitDefId MEDIC = new UnitDefId("terran_medic");
    private static final UnitDefId GOLIATH = new UnitDefId("terran_goliath");
    private static final UnitDefId ZEALOT = new UnitDefId("protoss_zealot");
    private static final UnitDefId DRAGOON = new UnitDefId("protoss_dragoon");
    private static final UnitDefId DARK_TEMPLAR = new UnitDefId("protoss_dark_templar");
    private static final UnitDefId ULTRALISK = new UnitDefId("zerg_ultralisk");
    private static final UnitDefId BATTLECRUISER = new UnitDefId("terran_battlecruiser");
    private static final UnitDefId SIEGE_TANK = new UnitDefId("terran_siege_tank");
    private static final UnitDefId CARRIER = new UnitDefId("protoss_carrier");
    private static final UnitDefId HIGH_TEMPLAR = new UnitDefId("protoss_high_templar");

    /** {@code INST-BW-040} (BW4.4/BW10.9) — must match {@code CatalogFixtures}'s own keys exactly. */
    private static final InstallationDefId OVERMIND_TOKEN = new InstallationDefId("overmind_token");
    private static final InstallationDefId WARP_GATE_TOKEN = new InstallationDefId("warp_gate_token");
    private static final InstallationDefId CEREBRATE_TOKEN = new InstallationDefId("cerebrate_token");

    /**
     * (BW10.4) each Stage II hero's own id — {@link #leadershipCards()}'s own {@code (faction,
     * stage, index)} keying, referenced here so a hero's own combat abilities can name "this hero"
     * via {@code UnitIconSet.hero} (D4). Only the five BW10.4-scoped heroes are named; Torrasque
     * and Sarah Kerrigan's own ids are BW10.6/BW10.7's job to add.
     */
    private static final LeadershipCardId JIM_RAYNOR = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);
    private static final LeadershipCardId THE_NORAD_II = new LeadershipCardId(Faction.MENGSK, Stage.II, 0);
    private static final LeadershipCardId FENIX = new LeadershipCardId(Faction.ALDARIS, Stage.II, 1);
    private static final LeadershipCardId ZERATUL = new LeadershipCardId(Faction.TASSADAR, Stage.II, 0);
    private static final LeadershipCardId GANTRITHOR = new LeadershipCardId(Faction.TASSADAR, Stage.II, 1);

    /** {@code count} copies of {@code type}, flattened into {@link #roster}'s own index-per-unit shape. */
    private static List<UnitDefId> n(UnitDefId type, int count) {
        return Collections.nCopies(count, type);
    }

    @SafeVarargs
    private static org.pcollections.PVector<UnitDefId> roster(List<UnitDefId>... groups) {
        List<UnitDefId> flat = new ArrayList<>();
        for (List<UnitDefId> group : groups) {
            flat.addAll(group);
        }
        return TreePVector.from(flat);
    }

    /** One printed Leadership card, Stage I shape (carries a starting roster). */
    private static LeadershipCardDef stageICard(
            Faction faction, String name, org.pcollections.PVector<UnitDefId> startingUnits,
            int startingWorkers, int startingTransports, String text,
            boolean specialVictoryTrait, boolean keepInPlayArea, LeadershipCardEffect... effects) {
        return new LeadershipCardDef(
                faction, Stage.I, name, startingUnits, startingWorkers, startingTransports, text,
                specialVictoryTrait, false, keepInPlayArea, TreePVector.from(List.of(effects)));
    }

    /** One printed Leadership card, Stage II/III shape (no starting roster; may carry the Hero trait). */
    private static LeadershipCardDef laterStageCard(
            Faction faction, Stage stage, String name, String text, boolean heroTrait, boolean keepInPlayArea,
            LeadershipCardEffect... effects) {
        return new LeadershipCardDef(
                faction, stage, name, TreePVector.empty(), 0, 0, text,
                false, heroTrait, keepInPlayArea, TreePVector.from(List.of(effects)));
    }

    static Map<LeadershipCardId, LeadershipCardDef> leadershipCards() {
        Map<LeadershipCardId, LeadershipCardDef> cards = new java.util.LinkedHashMap<>();
        for (Faction faction : Faction.values()) {
            List<LeadershipCardDef> stageI = stageI(faction);
            List<LeadershipCardDef> stageII = stageII(faction);
            List<LeadershipCardDef> stageIII = stageIII(faction);
            for (int i = 0; i < stageI.size(); i++) {
                cards.put(new LeadershipCardId(faction, Stage.I, i), stageI.get(i));
            }
            for (int i = 0; i < stageII.size(); i++) {
                cards.put(new LeadershipCardId(faction, Stage.II, i), stageII.get(i));
            }
            for (int i = 0; i < stageIII.size(); i++) {
                cards.put(new LeadershipCardId(faction, Stage.III, i), stageIII.get(i));
            }
        }
        return cards;
    }

    /**
     * Each faction's three Stage I cards, in {@code bw_leadership_cards.ods}'s own printed order.
     * 15 of these 18 are BW3-scoped (all six Special Victory cards, plus Endless Hunger/Forward
     * Planning/Glimpse Of The Future/Covert Operations/Storage Facilities/Emperor Arcturus
     * I/Conclave Fleet/Riches Of Aiur/Orbital Platform); The Overmind and Warp Gate (BW4,
     * installations), and The Sons Of Korhal (BW5.3, the Star order) are now authored too — every
     * Stage I card carries a non-empty {@code effects} (or the {@code specialVictoryTrait} flag).
     */
    private static List<LeadershipCardDef> stageI(Faction faction) {
        return switch (faction) {
            case OVERMIND -> List.of(
                    stageICard(faction, "The Overmind", roster(n(ZERGLING, 3), n(HYDRALISK, 2)), 7, 1,
                            "Place in your play area. After you place starting units, place your Overmind "
                                    + "token in any friendly area. While the token is in play, you receive 1 "
                                    + "conquest point at the start of each Regrouping Phase.",
                            false, true,
                            new LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay(
                                    OVERMIND_TOKEN)),
                    stageICard(faction, "Endless Hunger", roster(n(ZERGLING, 1), n(HYDRALISK, 2)), 9, 1,
                            "Place this card underneath your Faction Sheet and add the following to your "
                                    + "permanent resources. (1 mineral, 1 gas)",
                            false, true,
                            new LeadershipCardEffect.GrantsPermanentResources(TreePVector.from(List.of(
                                    new ResourceCardDef(ResourceType.MINERAL, 1),
                                    new ResourceCardDef(ResourceType.GAS, 1))))),
                    stageICard(faction, "The Swarm", roster(n(ZERGLING, 4), n(HYDRALISK, 1)), 8, 1,
                            "Special Victory: You immediately win the game during a Stage III Regrouping "
                                    + "Phase if the following occurs: You have a base on at least 3 different "
                                    + "planets.",
                            true, true));
            case KERRIGAN -> List.of(
                    stageICard(faction, "Forward Planning", roster(n(ZERGLING, 6)), 8, 2,
                            "When setting up the galaxy, you receive 2 bases. During setup, place 1 of "
                                    + "them on each planet that you place (instead of 1 base on a single "
                                    + "planet).",
                            false, false, new LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet()),
                    stageICard(faction, "Glimpse Of The Future", roster(n(INFESTED_TERRAN, 1), n(ZERGLING, 4)), 9, 1,
                            "During setup, you choose where each player must place his z-axis navigation "
                                    + "routes (obeying the normal rules of placement). When placing starting "
                                    + "units, place 1 transport on each navigation route of the planet with "
                                    + "your base.",
                            false, false,
                            new LeadershipCardEffect.ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute()),
                    stageICard(faction, "A New Power Rising", roster(n(ZERGLING, 3), n(HYDRALISK, 2)), 7, 1,
                            "Special Victory: You immediately win the game during a Stage III Regrouping "
                                    + "Phase if the following occurs: You control at least 3 areas that "
                                    + "provide conquest points.",
                            true, true));
            case RAYNOR -> List.of(
                    stageICard(faction, "Covert Operations", roster(n(MARINE, 3), n(FIREBAT, 2)), 7, 1,
                            "Place in your play area. Place 3 Ghosts on this card. When you resolve a "
                                    + "Mobilize order, you may move any Ghost(s) from this card to the active "
                                    + "planet (as if they were on the planet). When you build a Ghost, you may "
                                    + "place it on this card (instead of on the active planet).",
                            false, true,
                            new LeadershipCardEffect.HoldsUnitsOffBoardMovableDuringMobilizeAndBuildableToCard(GHOST, 3)),
                    stageICard(faction, "Storage Facilities", roster(n(MARINE, 3), n(VULTURE, 1)), 9, 1,
                            "Place in your play area. At the start of the game, receive 3 resource tokens "
                                    + "of your choice. At the start of each Regrouping Phase, gain 1 resource "
                                    + "token of your choice for each worker in your Worker Pool (maximum of 3 "
                                    + "per Regrouping Phase).",
                            false, true,
                            new LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase(3, 3)),
                    stageICard(faction, "Raynor's Raiders", roster(n(MARINE, 2), n(VULTURE, 1), n(FIREBAT, 1)), 8, 1,
                            "Special Victory: You immediately win the game during a Stage III Regrouping "
                                    + "Phase if the following occurs: You control at least 6 areas containing "
                                    + "minerals and/or gas.",
                            true, true));
            case MENGSK -> List.of(
                    stageICard(faction, "Emperor Arcturus I", roster(n(MARINE, 3), n(FIREBAT, 1)), 9, 1,
                            "Before players receive starting planet tokens, you may select which starting "
                                    + "planet tokens you receive (instead of drawing them randomly). You may "
                                    + "then choose to give the first player token to any player.",
                            false, false,
                            new LeadershipCardEffect.SelectsOwnStartingPlanetsAndMayReassignFirstPlayer()),
                    stageICard(faction, "Terran Dominion", roster(n(MARINE, 2), n(FIREBAT, 1), n(GHOST, 1)), 8, 1,
                            "Special Victory: You immediately win the game during a Stage III Regrouping "
                                    + "Phase if the following occurs: You control every area on 2 planets.",
                            true, true),
                    stageICard(faction, "The Sons Of Korhal", roster(n(MARINE, 3), n(MEDIC, 1), n(GOLIATH, 1)), 7, 1,
                            "Place in your play area. You may use the Star order token. When executing it, "
                                    + "you may choose to use it as a Mobilize, Research, or Build order. You "
                                    + "may choose to treat it as a special order (following all special order "
                                    + "rules and restrictions).",
                            false, true, new LeadershipCardEffect.GrantsStarOrderToken()));
            case ALDARIS -> List.of(
                    stageICard(faction, "Conclave Fleet", roster(n(DRAGOON, 2)), 8, 1,
                            "Place in your play area. Whenever you build a unit, you may place it on this "
                                    + "card rather than on a planet. When any player's Mobilize order is "
                                    + "revealed, you may move any units from this card to a friendly area "
                                    + "containing one of your bases (obeying unit limits).",
                            false, true,
                            new LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal()),
                    stageICard(faction, "Predestined", roster(n(ZEALOT, 2), n(DRAGOON, 1)), 7, 1,
                            "Special Victory: The number of conquest points needed for each opponent to "
                                    + "win is raised from 15 to 20. When two or more \"The End Draws Near\" "
                                    + "Event cards area played, you win the game.",
                            true, true),
                    stageICard(faction, "Riches Of Aiur", roster(n(ZEALOT, 1), n(DRAGOON, 1)), 9, 1,
                            "Place in your play area. At the end of each Regrouping Phase, you may "
                                    + "\"undeplete\" up to two partially depleted Resource cards. In addition, "
                                    + "your resources may not be depleted by opponents' Event cards.",
                            false, true,
                            new LeadershipCardEffect.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion(2)));
            case TASSADAR -> List.of(
                    stageICard(faction, "Orbital Platform", roster(n(DARK_TEMPLAR, 1), n(ZEALOT, 1)), 9, 1,
                            "Place this card underneath your Faction Sheet and add the following to your "
                                    + "permanent resources. (2 mineral)",
                            false, true,
                            new LeadershipCardEffect.GrantsPermanentResources(
                                    TreePVector.singleton(new ResourceCardDef(ResourceType.MINERAL, 2)))),
                    stageICard(faction, "Warp Gate", roster(n(ZEALOT, 2), n(DRAGOON, 1)), 7, 1,
                            "Place in your play area. After you place starting units, place your Warp Gate "
                                    + "token in any friendly area. At the end of each Regrouping Phase, you "
                                    + "may move any units from this area to any one friendly or empty area on "
                                    + "any planet.",
                            false, true,
                            new LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd(
                                    WARP_GATE_TOKEN)),
                    stageICard(faction, "Domination", roster(n(ZEALOT, 3)), 8, 1,
                            "Special Victory: You immediately win the game during a Stage III Regrouping "
                                    + "Phase if the following occurs: You control more areas than each "
                                    + "individual opponent.",
                            true, true));
        };
    }

    /**
     * Each faction's two Stage II cards. The seven Hero-trait cards (BW10.1) carry a {@link
     * LeadershipCardEffect.GrantsHero} authoring only the shared {@code HERO-BW-020}/{@code
     * 040}/{@code 050} placement procedure — each hero's own bespoke trailing clauses (front-line
     * combat bonuses, free research, deck search, respawn, alternate placement) are authored by the
     * later BW10 sub-milestone that owns them, not here. Of the five non-hero cards, Cerebrate
     * Doggath (BW10.9), Hasten The End (BW10.10), Make Do With Little (BW10.11), Tactical Mastery
     * (BW10.12) and Khala Devotee (BW10.13) are now authored; transcribed for their printed data alone.
     */
    private static List<LeadershipCardDef> stageII(Faction faction) {
        return switch (faction) {
            case OVERMIND -> List.of(
                    laterStageCard(faction, Stage.II, "Cerebrate Doggath",
                            "Place in your play area. Place your Cerebrate token in any friendly area. "
                                    + "While the token is in play, you may place 1 free order at the start of "
                                    + "each Planning Phase. This order does not count towards you limit of 4 "
                                    + "orders per Planning Phase.",
                            false, true,
                            new LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay(
                                    CEREBRATE_TOKEN)),
                    laterStageCard(faction, Stage.II, "Torrasque",
                            "Hero: Place an Ultralisk with a hero token underneath it in any friendly area. "
                                    + "At the end of each Regrouping Phase, if Torrasque is not in play, you "
                                    + "may place him in an area containing 1 of your bases or Overmind tokens.",
                            true, true,
                            new LeadershipCardEffect.GrantsHero(
                                    ULTRALISK, TreePVector.empty(), TreePVector.empty(), Optional.empty(), true,
                                    false)));
            case KERRIGAN -> List.of(
                    laterStageCard(faction, Stage.II, "Sarah Kerrigan",
                            "Hero: Place an Infested Terran with a hero token underneath it in any friendly "
                                    + "area. You may then research the “Psionic Storm and Cloaking” "
                                    + "Technology cards for free. During combat, this hero uses the major "
                                    + "values of all Combat cards and does not have the Sacrifice ability.",
                            true, true,
                            new LeadershipCardEffect.GrantsHero(
                                    INFESTED_TERRAN, abilities(usesMajorCombatCardValues()), abilities(sacrifice()),
                                    Optional.of("Psionic Storm and Cloaking"), false, false)),
                    laterStageCard(faction, Stage.II, "Hasten The End",
                            "Draw the top 4 cards from the Event deck.", false, false,
                            new LeadershipCardEffect.DrawsEventCards(4)));
            case RAYNOR -> List.of(
                    laterStageCard(faction, Stage.II, "Jim Raynor",
                            "Hero: Place a Vulture with a hero token underneath it in any friendly area. "
                                    + "When it is present at the start of a battle, receive +1 attack in each "
                                    + "skirmish. When this hero is a front-line unit, gain +2 health in the "
                                    + "skirmish.",
                            true, true,
                            new LeadershipCardEffect.GrantsHero(VULTURE, abilities(
                                    gain(0, 2, ownFrontLineIsHero(JIM_RAYNOR)),
                                    grantsBattleWideBonus(1, 0)), TreePVector.empty(), Optional.empty(), false,
                                    false)),
                    laterStageCard(faction, Stage.II, "Make Do With Little",
                            "Place in your play area. Each time you execute a Build order, you may build 1 "
                                    + "free worker or transport. Each of your “Research and "
                                    + "Development” and “Supply” modules are treated as 2 "
                                    + "modules of the same type.",
                            false, true,
                            new LeadershipCardEffect.GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules()));
            case MENGSK -> List.of(
                    laterStageCard(faction, Stage.II, "The Norad II",
                            "Hero: Place a Battlecruiser with a hero token underneath it in any friendly "
                                    + "area. Then search your deck for any one Combat card and place it in "
                                    + "your hand. Then reshuffle your deck. When this hero is a front-line "
                                    + "unit, gain +1 health in the skirmish.",
                            true, true,
                            new LeadershipCardEffect.GrantsHero(BATTLECRUISER, abilities(
                                    gain(0, 1, ownFrontLineIsHero(THE_NORAD_II))), TreePVector.empty(), Optional.empty(),
                                    false, true)),
                    laterStageCard(faction, Stage.II, "Tactical Mastery",
                            "Place in your play area. Take the 2 special conquest point tokens and place "
                                    + "them in any 2 areas not already containing conquest points. An area "
                                    + "containing 1 of these tokens is considered to provide 1 conquest point "
                                    + "in addition to any other resources or benefits.",
                            false, true, new LeadershipCardEffect.PlacesConquestPointTokensAtResolution(2)));
            case ALDARIS -> List.of(
                    laterStageCard(faction, Stage.II, "Khala Devotee",
                            "Place in your play area. At the end of each Planning Phase, you may choose an "
                                    + "order stack. Take the bottom order token from that stack and place it "
                                    + "on the top.",
                            false, true,
                            new LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd()),
                    laterStageCard(faction, Stage.II, "Fenix",
                            "Hero: Place a dragoon with a hero token underneath it in any friendly area or "
                                    + "on your “Conclave Fleet” Leadership card (if you selected it). "
                                    + "The unit is able to use High Templar and Dragoon combat cards. When "
                                    + "this unit is a front-line unit, gain +2 health in the skirmish.",
                            true, true,
                            new LeadershipCardEffect.GrantsHero(DRAGOON, abilities(
                                    gain(0, 2, ownFrontLineIsHero(FENIX)),
                                    extendsCombatCardMatching(HIGH_TEMPLAR)), TreePVector.empty(), Optional.empty(),
                                    false, false)));
            case TASSADAR -> List.of(
                    laterStageCard(faction, Stage.II, "Zeratul",
                            "Hero: Place a Dark Templar with a hero token underneath it in any friendly "
                                    + "area. When this hero is a front-line unit, gain +1 attack and +1 health "
                                    + "in the skirmish. At the start of a battle: If Zeratul is present, your "
                                    + "opponent must destroy one of his ground units.",
                            true, true,
                            new LeadershipCardEffect.GrantsHero(DARK_TEMPLAR, abilities(
                                    gain(1, 1, ownFrontLineIsHero(ZERATUL)),
                                    forcesOpponentToDestroyMatchingUnit(
                                            matchingType(UnitType.GROUND), AbilityTiming.START_OF_BATTLE,
                                            CandidateScope.BATTLE, ZERATUL)), TreePVector.empty(), Optional.empty(),
                                    false, false)),
                    laterStageCard(faction, Stage.II, "Gantrithor",
                            "Hero: Place a Carrier with a hero token underneath it in any friendly area. "
                                    + "When this hero is a front-line unit, gain +1 health in the skirmish. "
                                    + "When this hero is destroyed, you may destroy 1 enemy unit, base, or "
                                    + "installation on the same planet.",
                            true, true,
                            new LeadershipCardEffect.GrantsHero(CARRIER, abilities(
                                    gain(0, 1, ownFrontLineIsHero(GANTRITHOR)),
                                    onDestructionDestroyEnemyOnPlanet()), TreePVector.empty(), Optional.empty(),
                                    false, false)));
        };
    }

    /**
     * Each faction's two Stage III cards — printed data for all twelve; the Zerg factions' four
     * (Overmind, Kerrigan), the Terran factions' four (Raynor, Mengsk) and the Protoss factions'
     * four (Aldaris, Tassadar) carry their BW11 effects.
     */
    private static List<LeadershipCardDef> stageIII(Faction faction) {
        return switch (faction) {
            case OVERMIND -> List.of(
                    laterStageCard(faction, Stage.III, "The Swarm Flies",
                            "Destroy up to 1 enemy transport on each navigation route.", false, false,
                            new LeadershipCardEffect.DestroysUpToOneEnemyTransportPerRoute()),
                    laterStageCard(faction, Stage.III, "Teeming Spawn",
                            "Immediately execute a Build order on any planet. Then, take all of your workers "
                                    + "from resource cards and permanent resources and place them into your "
                                    + "Worker Pool.",
                            false, false, new LeadershipCardEffect.ExecutesBuildOrderOnAnyPlanetThenRetrievesWorkers()));
            case KERRIGAN -> List.of(
                    laterStageCard(faction, Stage.III, "Subtle Influence",
                            "Choose a planet on which you have more units than each individual player. "
                                    + "During the next Planning Phase, each opponent may not place more than 1 "
                                    + "order token on this planet.",
                            false, false, new LeadershipCardEffect.CapsOpponentOrdersOnChosenPlanetNextPlanningPhase(1)),
                    laterStageCard(faction, Stage.III, "Deathblow",
                            "Each time you reveal an order during the next Action Phase, you may execute it "
                                    + "as if it were a special (gold) Mobilize order. Then place it back in "
                                    + "your pile of unused order tokens.",
                            false, false,
                            new LeadershipCardEffect.MayExecuteRevealedOrdersAsSpecialNextActionPhase(
                                    OrderType.MOBILIZE)));
            case RAYNOR -> List.of(
                    laterStageCard(faction, Stage.III, "Psi-Disruptor",
                            "Choose a planet with at least 1 friendly unit on it. All opposing units on the "
                                    + "planet must immediately retreat (starting with the first player) to "
                                    + "adjacent planet(s). Any units that area unable to retreat are "
                                    + "destroyed.",
                            false, false,
                            new LeadershipCardEffect.ForcesOpponentsToRetreatFromChosenPlanet()),
                    laterStageCard(faction, Stage.III, "To The Bitter End",
                            "Each opponent loses 2 conquest points.", false, false,
                            new LeadershipCardEffect.OpponentsLoseConquestPoints(2)));
            case MENGSK -> List.of(
                    laterStageCard(faction, Stage.III, "Scorched Earth Policy",
                            "Place 2 free Battlecruisers or Siege Tanks in any friendly area(s). Place in "
                                    + "your play area. When you have a front-line Battlecruiser in a skirmish, "
                                    + "gain Collateral Damage.",
                            false, true,
                            new LeadershipCardEffect.PlacesFreeUnitsAndGrantsPlayAreaAbilities(
                                    TreePVector.from(List.of(BATTLECRUISER, SIEGE_TANK)), 2,
                                    abilities(grantsCollateralDamage(ownFrontLineIs(BATTLECRUISER))))),
                    laterStageCard(faction, Stage.III, "Terran Civilization",
                            "Build a free level 3 Barracks, Factory and Starport. Each time you reveal an "
                                    + "order during the next Action Phase, you may execute it as if it were a "
                                    + "special (gold) Build order. Then place it back in your pile of unused "
                                    + "order tokens.",
                            false, false,
                            new LeadershipCardEffect.MayExecuteRevealedOrdersAsSpecialNextActionPhase(OrderType.BUILD),
                            new LeadershipCardEffect.GrantsTopLevelBuildings()));
            case ALDARIS -> List.of(
                    laterStageCard(faction, Stage.III, "The Will Of The Conclave",
                            "During the next Planning Phase, you may place 2 orders each time you would "
                                    + "normally place 1 order (for a maximum of 8 total orders).",
                            false, false, new LeadershipCardEffect.DoublesOrderPlacementNextPlanningPhase()),
                    laterStageCard(faction, Stage.III, "Destiny",
                            "The “Check for Special Victory” and “Check for Normal "
                                    + "Victory” steps of this Regrouping Phase are skipped.",
                            false, false, new LeadershipCardEffect.SkipsThisRegroupingPhaseVictoryChecks()));
            case TASSADAR -> List.of(
                    laterStageCard(faction, Stage.III, "Return To Aiur",
                            "Immediately place up to 8 transports on any navigation route(s). If you cannot "
                                    + "place all 8 you may first voluntarily destroy any number of your "
                                    + "transports. Your transports cannot be destroyed (except voluntarily) "
                                    + "during the next round.",
                            false, false, new LeadershipCardEffect.PlacesTransportsAndGrantsTransportImmunityNextRound(8)),
                    laterStageCard(faction, Stage.III, "Ultimate Sacrifice",
                            "Destroy one friendly unit to choose any area on the same planet. Destroy all "
                                    + "units the chosen area.",
                            false, false, new LeadershipCardEffect.SacrificesUnitToDestroyAllUnitsInAreaOnSamePlanet()));
        };
    }
}
