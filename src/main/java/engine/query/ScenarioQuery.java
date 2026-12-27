package engine.query;

import engine.catalog.AreaDef;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.DesperateAlliance;
import engine.catalog.EventCardDef;
import engine.catalog.Faction;
import engine.catalog.InstallationDefId;
import engine.catalog.PlanetDefId;
import engine.catalog.ResourceCardDef;
import engine.catalog.ScenarioDef;
import engine.catalog.ScenarioForce;
import engine.catalog.Stage;
import engine.catalog.UnitDefId;
import engine.state.CardId;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.InstallationId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ScenarioItem;
import engine.state.ScenarioItemPlace;
import engine.state.SetupStep;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import engine.state.Variant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** What a game's scenario, if it has one, says ({@code SCEN-BW-*}); the scenarios themselves are {@code engine.catalog.Scenarios}. */
public final class ScenarioQuery {

    private static final Set<PlanetId> CRYSTAL_HOMES =
            Set.of(new PlanetId("antiga_prime"), new PlanetId("tarsonis"));

    private static final InstallationDefId OVERMIND_TOKEN = new InstallationDefId("overmind_token");

    private ScenarioQuery() {
    }

    public static Optional<ScenarioDef> scenario(GameState state) {
        return state.ruleset().scenario();
    }

    public static boolean isScenario(GameState state) {
        return scenario(state).isPresent();
    }

    /** {@code RuleId.SCEN_BW_020}: whether this game has {@code faction} in it. Every faction is in a game without a scenario. */
    public static boolean isFactionInGame(GameState state, Faction faction) {
        return scenario(state)
                .map(def -> def.factions(state.flow().turnOrder().size()).contains(faction)).orElse(true);
    }

    public static Optional<PlayerId> playerOf(GameState state, Faction faction) {
        return state.players().values().stream()
                .filter(player -> player.faction() == faction)
                .map(Player::id)
                .findFirst();
    }

    /** {@code RuleId.SCEN_BW_060}: {@code player} and his teammates, in seat order. */
    static List<PlayerId> teamOf(GameState state, ScenarioDef def, PlayerId player) {
        Player self = state.players().get(player);
        if (self == null || isUnplayedOvermind(state, player)) {
            return List.of(player);
        }
        Set<Faction> team = def.teams().stream()
                .filter(factions -> factions.contains(self.faction()))
                .findFirst()
                .orElse(Set.of(self.faction()));
        return state.flow().turnOrder().stream()
                .filter(id -> state.players().containsKey(id) && team.contains(state.players().get(id).faction()))
                .toList();
    }

    /**
     * {@code RuleId.SCEN_BW_100}: everything the players place at the start, in play order, with what
     * belongs to the unused faction of his race for whoever has it ({@code RuleId.SCEN_BW_340}).
     */
    public static List<Frame.PendingStartingForce> startingForces(GameState state, ScenarioDef def) {
        List<Frame.PendingStartingForce> pending = new ArrayList<>();
        for (PlayerId player : withUnplayedOvermind(state, state.flow().turnOrder())) {
            List<Faction> factions = new ArrayList<>(unusedFactionsOf(state, player));
            factions.add(0, state.players().get(player).faction());
            for (Faction faction : factions) {
                int workers = def.workers().get(faction);
                for (ScenarioForce force : def.forces().get(faction)) {
                    pending.add(new Frame.PendingStartingForce(player, force, workers));
                    workers = 0;
                }
            }
        }
        return pending;
    }

    /** {@code RuleId.SCEN_BW_100}: the force somebody has to place now, if any. */
    public static Optional<Frame.PendingStartingForce> currentStartingForce(GameState state) {
        return !state.flow().stack().isEmpty()
                && state.flow().stack().get(0) instanceof Frame.SetupFrame frame
                && !frame.pendingStartingForces().isEmpty()
                ? Optional.of(frame.pendingStartingForces().get(0)) : Optional.empty();
    }

    /** Whether {@code pending} still needs its base before anything else can be placed. */
    public static boolean owesBase(GameState state, Frame.PendingStartingForce pending) {
        return pending.force().base() && state.bases().values().stream().noneMatch(base ->
                base.id().owner().equals(pending.player()) && base.planet().equals(pending.force().planet()));
    }

    /**
     * {@code RuleId.SCEN_BW_340}: the factions this game goes without whose pieces {@code player} has,
     * because they are of his race. Never more than one.
     */
    public static List<Faction> unusedFactionsOf(GameState state, PlayerId player) {
        Optional<ScenarioDef> def = scenario(state);
        Player self = state.players().get(player);
        if (def.isEmpty() || self == null) {
            return List.of();
        }
        List<Faction> played = def.get().factions(state.flow().turnOrder().size());
        return def.get().playOrder().stream()
                .filter(faction -> !played.contains(faction) && faction.race() == self.faction().race())
                .toList();
    }

    /**
     * {@code RuleId.SCEN_BW_430}/{@code RuleId.SCEN_BW_340}: how many times the printed number of
     * figures {@code player} has.
     */
    static int figureSets(GameState state, PlayerId player) {
        return isDesperateAlliance(state) ? 2 : pieceSets(state, player);
    }

    /** {@code RuleId.SCEN_BW_340}: how many times the printed number of figures, transports, workers and orders {@code player} has. */
    public static int pieceSets(GameState state, PlayerId player) {
        return 1 + unusedFactionsOf(state, player).size();
    }

    /** {@code RuleId.SCEN_BW_340}: the players who place two orders whenever they would place one. */
    public static List<PlayerId> doubleOrderPlacers(GameState state) {
        return state.flow().turnOrder().stream().filter(player -> pieceSets(state, player) > 1).toList();
    }

    /** {@code RuleId.SCEN_BW_330}: whether {@code player} may use the resources printed on his Faction Sheet. */
    public static boolean hasStartingResources(GameState state, PlayerId player) {
        Player self = state.players().get(player);
        return self == null || scenario(state)
                .map(def -> !def.withoutStartingResources().contains(self.faction())).orElse(true);
    }

    /** {@code RuleId.SCEN_BW_350}: the resources printed on the Faction Sheet of an unused faction {@code player} may use too. */
    static List<ResourceCardDef> unusedFactionResources(GameState state, Catalog catalog, PlayerId player) {
        return unusedFactionsOf(state, player).isEmpty() || !hasStartingResources(state, player)
                ? List.of() : catalog.permanentResources();
    }

    /** {@code RuleId.SCEN_BW_100}: the planet a scenario puts {@code installation} on, for whichever faction it belongs to. */
    public static Optional<PlanetId> startingPlanetOf(GameState state, InstallationDefId installation) {
        return scenario(state).stream()
                .flatMap(def -> def.forces().values().stream())
                .flatMap(List::stream)
                .filter(force -> force.installation().equals(Optional.of(installation)))
                .map(ScenarioForce::planet)
                .findFirst();
    }

    /** {@code RuleId.SCEN_BW_320}: the area of the Overmind installation, while it stands. */
    public static Optional<UnitLocation.InArea> overmindArea(GameState state) {
        return state.installations().values().stream()
                .filter(installation -> installation.id().type().equals(OVERMIND_TOKEN))
                .map(installation -> new UnitLocation.InArea(installation.planet(), installation.areaIndex()))
                .findFirst();
    }

    /** {@code RuleId.SCEN_BW_320}: "Collateral Damage cannot destroy" the installation a scenario is about. */
    public static boolean isIndestructible(GameState state, InstallationId installation) {
        return state.ruleset().variants().contains(Variant.EYE_OF_THE_STORM)
                && installation.type().equals(OVERMIND_TOKEN);
    }

    /**
     * {@code RuleId.SCEN_BW_120}: whether the only units in an area with something of {@code owner}'s
     * that are not his own are his teammates', which in a scenario do it no harm. The rule leaves it
     * to the players; nobody has a reason to choose otherwise.
     */
    public static boolean isSpared(GameState state, PlayerId owner, PlanetId planet, int areaIndex) {
        List<PlayerId> team = VariantQuery.teamOf(state, owner);
        return isScenario(state) && state.units().values().stream()
                .filter(unit -> UnitLocationQuery.isInArea(unit, planet, areaIndex))
                .allMatch(unit -> team.contains(UnitQuery.controllerOf(unit)));
    }

    /** The area {@code item} is in, wherever it lies or whoever carries it. Empty if it is not in this game. */
    public static Optional<UnitLocation.InArea> areaOf(GameState state, ScenarioItem item) {
        return switch (state.scenarioItems().get(item)) {
            case null -> Optional.empty();
            case ScenarioItemPlace.InArea area ->
                    Optional.of(new UnitLocation.InArea(area.planet(), area.areaIndex()));
            case ScenarioItemPlace.CarriedBy carried ->
                    Optional.ofNullable(state.units().get(carried.unit())).flatMap(Unit::inArea);
        };
    }

    /** {@code RuleId.SCEN_BW_080}: "each unit may carry only one item at a time". */
    public static boolean carriesItem(GameState state, UnitId unit) {
        return state.scenarioItems().containsValue(new ScenarioItemPlace.CarriedBy(unit));
    }

    /**
     * {@code RuleId.SCEN_BW_220}: whether {@code item} is in an area of Antiga Prime or Tarsonis with
     * a base of {@code player}'s team.
     */
    public static boolean isHome(GameState state, PlayerId player, ScenarioItem item) {
        List<PlayerId> team = VariantQuery.teamOf(state, player);
        return areaOf(state, item)
                .filter(area -> CRYSTAL_HOMES.contains(area.planet()))
                .filter(area -> state.bases().values().stream().anyMatch(base -> team.contains(base.id().owner())
                        && base.planet().equals(area.planet()) && base.areaIndex() == area.areaIndex()))
                .isPresent();
    }

    // -- Desperate Alliance ({@link DesperateAlliance}) --

    public static final PlanetId DYLAR_IV = new PlanetId("dylar_iv");

    public static boolean isDesperateAlliance(GameState state) {
        return state.ruleset().variants().contains(Variant.DESPERATE_ALLIANCE);
    }

    /**
     * {@code RuleId.SCEN_BW_410}: the Event cards {@code player} chooses among, one copy of
     * each: "Scouting Party" is on both lists, so the Overmind has its last copy and Jim Raynor its
     * first. Empty in every other game.
     */
    public static List<EventCardId> eventCardChoices(GameState state, Catalog catalog, PlayerId player) {
        if (!isDesperateAlliance(state)) {
            return List.of();
        }
        Map<EventCardId, EventCardDef> cards = CatalogAvailabilityQuery.reachable(state, catalog.eventCards());
        Faction faction = state.players().get(player).faction();
        Comparator<EventCardId> copy = Comparator.comparingInt(EventCardId::index);
        return DesperateAlliance.EVENT_CARDS.get(faction).stream()
                .map(choice -> cards.entrySet().stream()
                        .filter(entry -> entry.getValue().printedName().equals(choice.printedName())
                                && entry.getValue().stage() == choice.stage())
                        .map(Map.Entry::getKey)
                        .min(faction == Faction.RAYNOR ? copy : copy.reversed())
                        .orElseThrow())
                .toList();
    }

    /** {@code RuleId.SCEN_BW_410}: whether {@code player} still has to choose his Event cards. */
    public static boolean owesEventCardChoice(GameState state, PlayerId player) {
        return !state.flow().stack().isEmpty()
                && state.flow().stack().get(0) instanceof Frame.SetupFrame frame
                && frame.step() == SetupStep.CHOOSE_SCENARIO_EVENT_CARDS
                && state.players().containsKey(player) && setAside(state, player).isEmpty();
    }

    /** The Event cards {@code player} chose and has not played yet. */
    public static List<EventCardId> setAside(GameState state, PlayerId player) {
        return state.eventCards().values().stream()
                .filter(card -> card.location().equals(new EventCardLocation.SetAside(player)))
                .map(EventCard::id)
                .sorted(Comparator.comparingInt(EventCardId::index))
                .toList();
    }

    /** {@code RuleId.SCEN_BW_410}: those of them he may play now, "no Stage II card before all his Stage I cards". */
    public static List<EventCardId> playableSetAside(GameState state, Catalog catalog, PlayerId player) {
        List<EventCardId> held = setAside(state, player);
        Optional<Stage> lowest = held.stream()
                .map(id -> catalog.eventCards().get(id).stage()).min(Comparator.naturalOrder());
        return held.stream()
                .filter(id -> catalog.eventCards().get(id).stage() == lowest.orElseThrow()).toList();
    }

    /** {@code RuleId.SCEN_BW_430}: whether {@code player}'s scenario lets him build {@code unit} at all. */
    public static boolean mayBuild(GameState state, PlayerId player, UnitDefId unit) {
        return !isDesperateAlliance(state) || DesperateAlliance.BUILDABLE_UNITS
                .getOrDefault(state.players().get(player).faction(), Set.of(unit)).contains(unit);
    }

    /** {@code RuleId.SCEN_BW_400}: whether {@code card} is one of the Bunkers {@code player} starts with in his hand. */
    public static boolean startsInHand(GameState state, Catalog catalog, PlayerId player, CardId card) {
        return isDesperateAlliance(state) && state.players().get(player).faction() == Faction.RAYNOR
                && isBunker(catalog, card);
    }

    /** {@code RuleId.SCEN_BW_440}: the Bunkers in {@code player}'s Combat deck and discard pile. */
    public static List<CardId> repairableBunkers(GameState state, Catalog catalog, PlayerId player) {
        Player self = state.players().get(player);
        if (!isDesperateAlliance(state) || self == null || self.faction() != Faction.RAYNOR) {
            return List.of();
        }
        return Stream.concat(self.combatCardDrawPile().stream(), self.discardPile().stream())
                .filter(id -> isBunker(catalog, id))
                .sorted(Comparator.comparingInt(CardId::index))
                .toList();
    }

    public static boolean isBunker(Catalog catalog, CardId card) {
        return catalog.cards().get(card) instanceof CardDef.TechnologyCard technology
                && technology.techName().equals(DesperateAlliance.BUNKER);
    }

    /** {@code RuleId.SCEN_BW_450}: whether {@code defender}'s guard token in this area is as good as a base for his Bunkers. */
    public static boolean isEntrenched(GameState state, PlayerId defender, PlanetId planet, int areaIndex) {
        return isDesperateAlliance(state) && state.players().get(defender).faction() == Faction.RAYNOR
                && state.guardTokens().values().stream().anyMatch(token -> token.id().owner().equals(defender)
                        && token.planet().equals(planet) && token.areaIndex() == areaIndex);
    }

    /**
     * {@code RuleId.SCEN_BW_460}: whether {@code player} cannot get to this area from another planet,
     * which on this map is always Antiga Prime, because he does not hold the bridge.
     */
    public static boolean isBridgeClosed(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int areaIndex) {
        if (!isDesperateAlliance(state) || !planet.equals(DYLAR_IV)) {
            return false;
        }
        int bridge = bridgeArea(catalog);
        return areaIndex != bridge && !RegroupingQuery.controlsArea(state, player, DYLAR_IV, bridge);
    }

    /** {@code RuleId.SCEN_BW_460}: whether no base may be in this area. */
    public static boolean isBaseForbidden(GameState state, Catalog catalog, PlanetId planet, int areaIndex) {
        return isDesperateAlliance(state) && planet.equals(DYLAR_IV) && areaIndex == bridgeArea(catalog);
    }

    // -- Trump Card --

    /**
     * The Overmind of Trump Card, "a Zerg force outside of the players' control". He is one of {@code
     * GameState.players} without a seat in {@code Flow.turnOrder}, so he has his own pieces and takes
     * no part in anything that goes around the table.
     */
    public static final PlayerId UNPLAYED_OVERMIND = new PlayerId("unplayed_overmind");

    public static final PlanetId TORUS = new PlanetId("torus");

    public static boolean isTrumpCard(GameState state) {
        return state.ruleset().variants().contains(Variant.TRUMP_CARD);
    }

    public static boolean isUnplayedOvermind(GameState state, PlayerId player) {
        return isTrumpCard(state) && player.equals(UNPLAYED_OVERMIND);
    }

    /** {@code seats} and, in Trump Card, the Overmind nobody plays after them. */
    public static List<PlayerId> withUnplayedOvermind(GameState state, List<PlayerId> seats) {
        return !state.players().containsKey(UNPLAYED_OVERMIND) || !isTrumpCard(state)
                ? seats : Stream.concat(seats.stream(), Stream.of(UNPLAYED_OVERMIND)).toList();
    }

    /**
     * {@code RuleId.SCEN_BW_550}/{@code RuleId.SCEN_BW_590}: whose decisions {@code seat} makes right
     * now. Always his own, but for the Jim Raynor player while the Overmind nobody plays sets up his
     * forces, takes his turn or is attacked.
     */
    public static PlayerId actingAs(GameState state, PlayerId seat) {
        Player self = state.players().get(seat);
        boolean overmindsTurn = isTrumpCard(state) && self != null && self.faction() == Faction.RAYNOR
                && (currentStartingForce(state).filter(force -> force.player().equals(UNPLAYED_OVERMIND)).isPresent()
                        || state.flow().stack().stream().anyMatch(frame ->
                                frame instanceof Frame.ExecutionFrame turn && turn.current().equals(UNPLAYED_OVERMIND)
                                        || frame instanceof Frame.BattleFrame battle
                                                && battle.defender().equals(UNPLAYED_OVERMIND)));
        return overmindsTurn ? UNPLAYED_OVERMIND : seat;
    }

    /** {@code RuleId.SCEN_BW_540}: whether the Psi Emitter stands on Dylar IV. */
    public static boolean isPsiEmitterDeployed(GameState state) {
        return state.scenarioItems().get(ScenarioItem.PSI_EMITTER) instanceof ScenarioItemPlace.InArea area
                && area.planet().equals(DYLAR_IV);
    }

    /** {@code RuleId.SCEN_BW_530}: whether {@code player} may place no order on {@code planet}. */
    public static boolean isOrderForbidden(GameState state, PlayerId player, PlanetId planet) {
        return isTrumpCard(state) && planet.equals(DYLAR_IV)
                && state.players().get(player).faction() == Faction.ALDARIS;
    }

    /** {@code RuleId.SCEN_BW_550}: whether {@code player} is Jim Raynor and the Overmind has something in this area. */
    public static boolean isOvermindsArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return isTrumpCard(state) && state.players().get(player).faction() == Faction.RAYNOR
                && RegroupingQuery.hasFriendlyPresenceInArea(state, UNPLAYED_OVERMIND, planet, areaIndex);
    }

    private static int bridgeArea(Catalog catalog) {
        List<AreaDef> areas = catalog.planets().get(new PlanetDefId(DYLAR_IV.name())).areas();
        return IntStream.range(0, areas.size())
                .filter(area -> areas.get(area).conquestPoints() > 0).findFirst().orElseThrow();
    }
}
