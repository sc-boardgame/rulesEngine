package engine.state;

import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.ComponentAvailability;
import engine.catalog.EventCardDef;
import engine.catalog.Faction;
import engine.catalog.ModuleDef;
import engine.catalog.ModuleDefId;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDef;
import engine.catalog.UnitDefId;
import engine.query.CombatCardQuery;
import engine.query.FactionSheetQuery;
import engine.query.RoundQuery;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * Composable {@link Player} enrichers for hand-building playtest states that push far past what a
 * real game would ever legally reach — every combat card in hand, every building maxed, every
 * module slot filled, every technology researched, every worker in play — without walking the
 * Build/Research order flow to earn them, and without ever needing a {@link Catalog} other than
 * the caller's own. Each method takes a {@link Player} and returns a new one with one more area
 * enriched, so a playtest session picks only the enrichments it needs and composes them freely,
 * e.g.:
 *
 * <pre>{@code
 * Player kerrigan = withFullWorkerPool(
 *         withAllTechnologies(withFullModules(withMaxedBuildings(
 *                 withAllCombatCards(minimalPlayer(KERRIGAN, Faction.KERRIGAN), catalog)), catalog), catalog),
 *         catalog);
 * GameState state = new GameStateBuilder()
 *         .firstPlayer(KERRIGAN)
 *         .turnOrder(KERRIGAN, RAYNOR)
 *         .player(kerrigan)
 *         // ...planets/bases/units, same as any other GameStateBuilder-built state
 *         .build();
 * }</pre>
 *
 * <p>None of these states are reachable through {@code Decider.decide} — they exist to exercise
 * downstream mechanics (combat, further construction, event cards, ...) directly, so nothing here
 * worries about hand limits, resource cost, or purchase order the way a real game would.
 */
public final class PlaytestFixtures {

    private PlaytestFixtures() {
    }

    /** A bare-minimum {@link Player} of the given {@code faction}, ready for enrichment. */
    public static Player minimalPlayer(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0,
                new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Every card in {@code player}'s own faction pool ({@code Catalog.factionCardPool}) that's
     * effectively a Combat card — a native {@link CardDef.CombatCard}, or a {@link
     * CardDef.TechnologyCard} whose {@code TechnologyOutcome} sends it to the Combat deck instead of
     * the play area ({@code RCH-BG-060}: it <em>is</em> a Combat card once purchased) — resolved via
     * {@link CombatCardQuery} exactly the way {@code BattleDecider} itself resolves a card's
     * effective face, so this stays in sync automatically as more cards gain that outcome. Every
     * one moves straight into {@code hand}, emptying {@code combatCardDrawPile} of every real card
     * the faction owns — a state a real game can never reach (a player can never hold literally
     * every physical copy of his own deck in hand at once), but a later battle/Research draw
     * finding nothing left in the draw pile or discard pile is expected to simply draw nothing
     * rather than fail, so no filler or duplicate cards are needed here.
     */
    public static Player withAllCombatCards(Player player, Catalog catalog) {
        PSet<CardId> combatCards = HashTreePSet.empty();
        for (CardId id : catalog.factionCardPool().get(player.faction())) {
            if (CombatCardQuery.asStandard(catalog, id).isPresent()
                    || CombatCardQuery.asReinforcement(catalog, id).isPresent()) {
                combatCards = combatCards.plus(id);
            }
        }
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), TreePVector.empty(),
                player.hand().plusAll(combatCards), player.discardPile(), player.technologyDeck(),
                player.playAreaTechnologies(), player.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** Every {@link BuildingType} track at level 3, the top of every race's progression ({@code BLG-BG-020}). */
    public static Player withMaxedBuildings(Player player) {
        PMap<BuildingType, Integer> levels = HashTreePMap.empty();
        for (BuildingType type : BuildingType.values()) {
            levels = levels.plus(type, 3);
        }
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                levels, player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(),
                player.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * At least one of every {@link ModuleType} {@code player}'s race can build at all ({@code
     * MOD-BG-010}; Zerg has no Supply module, {@code UNIT-BG-080}), then as many more as {@code
     * Catalog.moduleSpaceLimit} and each module's own physical {@code ModuleDef.componentCount}
     * allow — which module type absorbs the remaining space is arbitrary (module-declaration
     * order) but deterministic.
     */
    public static Player withFullModules(Player player, Catalog catalog) {
        Race race = player.faction().race();
        int limit = FactionSheetQuery.of(catalog, player.faction(), false).moduleSpaceLimit();
        Map<ModuleType, Integer> counts = new EnumMap<>(ModuleType.class);
        int used = 0;
        for (ModuleType type : ModuleType.values()) {
            if (used >= limit) {
                break;
            }
            ModuleDef def = catalog.modules().get(new ModuleDefId(race, type));
            if (def == null) {
                continue;
            }
            counts.put(type, 1);
            used++;
        }
        for (ModuleType type : ModuleType.values()) {
            ModuleDef def = catalog.modules().get(new ModuleDefId(race, type));
            if (def == null) {
                continue;
            }
            int current = counts.getOrDefault(type, 0);
            while (used < limit && current < def.componentCount()) {
                current++;
                used++;
            }
            counts.put(type, current);
        }
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), HashTreePMap.from(counts), player.combatCardDrawPile(),
                player.hand(), player.discardPile(), player.technologyDeck(),
                player.playAreaTechnologies(), player.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * {@code player} with exactly one built module of {@code type} added to {@code moduleCounts} —
     * a narrower, single-type sibling of {@link #withFullModules} for a test that only cares about
     * one specific module (e.g. BW7's Defensive/Assist/Offensive).
     */
    public static Player withModule(Player player, ModuleType type) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts().plus(type, 1), player.combatCardDrawPile(),
                player.hand(), player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(),
                player.eliminated(), player.resourceTokens(), player.chosenLeadershipCards(),
                player.leadershipCardsInPlayArea(), player.specialOrderPool());
    }

    /**
     * Every Technology card in {@code player}'s own faction pool ({@code Catalog.factionCardPool})
     * whose {@code TechnologyOutcome} is {@code PermanentPlayAreaEffect} joins {@code
     * playAreaTechnologies} ({@code RCH-BG-060}). A {@code JoinsCombatDeckAsStandard}/{@code
     * AsReinforcement} card is deliberately <em>not</em> touched here — it {@code
     * is} a Combat card once purchased, never a play-area technology, so it's {@link
     * #withAllCombatCards}'s concern (which resolves it via the same {@link CombatCardQuery} the
     * engine itself uses) rather than being placed here too and risking the same physical card
     * ending up in both {@code playAreaTechnologies} and {@code hand}/{@code combatCardDrawPile} at
     * once. Both categories are still removed from {@code technologyDeck}, so a later Research
     * order correctly reads every one of them as already owned rather than still purchasable.
     */
    public static Player withAllTechnologies(Player player, Catalog catalog) {
        PSet<CardId> playArea = player.playAreaTechnologies();
        List<CardId> allTechnologyIds = new ArrayList<>();
        for (CardId id : catalog.factionCardPool().get(player.faction())) {
            if (!(catalog.cards().get(id) instanceof CardDef.TechnologyCard tech)) {
                continue;
            }
            allTechnologyIds.add(id);
            if (tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect) {
                playArea = playArea.plus(id);
            }
        }
        PSet<CardId> newTechnologyDeck = player.technologyDeck().minusAll(allTechnologyIds);
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), newTechnologyDeck, playArea, player.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * {@code player}'s full physical Worker Pool ({@code Catalog.workers}' per-race {@code
     * WorkerDef.componentCount}, {@code UNIT-BG-050}), all available and none assigned to a
     * Resource card yet.
     */
    public static Player withFullWorkerPool(Player player, Catalog catalog) {
        int total = catalog.workers().get(player.faction().race()).componentCount();
        WorkerPool pool = new WorkerPool(total, 0, HashTreePMap.empty());
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), pool,
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(),
                player.hand(), player.discardPile(), player.technologyDeck(),
                player.playAreaTechnologies(), player.eliminated(), HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * A small, deliberately over-connected galaxy for playtesting movement/combat across several
     * planets at once, rather than the usual single home-planet-per-player fixture: two of the
     * galaxy's biggest tiles, Dylar IV and Helios (4 areas each, {@code GalaxyFixtures}), connected
     * to each other by an ordinary route; each paired with one smaller neighbor of its own by a
     * second ordinary route (Dylar IV–Abaddon, Helios–Braken); and two z-axis routes closing
     * the loop diagonally (Dylar IV–Braken, Abaddon–Helios) — so all four planets are
     * mutually reachable in at most one hop. {@code player1} holds a base on Dylar IV and Abaddon;
     * {@code player2} holds one on Helios and Braken. A transport for <em>both</em> players sits on
     * every one of the five routes — far more than a real game ever grants a single player ({@code
     * GAL-BG-140}'s "single starting transport"), deliberately, so transporting can be exercised in
     * either direction on any connection without first earning more via Build orders. No units are
     * placed anywhere; callers add whichever {@code .unit(...)} placements their own scenario needs.
     *
     * <p>Returns a {@link GameStateBuilder} with {@code firstPlayer}/{@code turnOrder} already set
     * to {@code (player1, player2)} and both players seeded via {@link #minimalPlayer}; override
     * either with a further-enriched {@link Player} (e.g. {@link #withAllCombatCards}) by calling
     * {@code .player(...)} again before {@code .build()} — {@code .stack(...)} still needs setting
     * too, the same as any other {@link GameStateBuilder} use.
     */
    public static GameStateBuilder smallConnectedGalaxy(
            PlayerId player1, Faction faction1, PlayerId player2, Faction faction2) {
        PlanetId dylarIv = new PlanetId(CatalogFixtures.DYLAR_IV.name());
        PlanetId helios = new PlanetId(CatalogFixtures.HELIOS.name());
        PlanetId abaddon = new PlanetId(CatalogFixtures.ABADDON.name());
        PlanetId braken = new PlanetId(CatalogFixtures.BRAKEN.name());

        RouteId dylarIvToHelios = new RouteId(0);
        RouteId dylarIvToAbaddon = new RouteId(1);
        RouteId heliosToBraken = new RouteId(2);
        RouteId dylarIvToBraken = new RouteId(3);
        RouteId abaddonToHelios = new RouteId(4);
        List<RouteId> everyRoute = List.of(dylarIvToHelios, dylarIvToAbaddon, heliosToBraken, dylarIvToBraken, abaddonToHelios);

        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .player(minimalPlayer(player1, faction1))
                .player(minimalPlayer(player2, faction2))
                .planet(dylarIv, 4)
                .planet(helios, 4)
                .planet(abaddon, 2)
                .planet(braken, 3)
                .route(dylarIvToHelios, new RouteEndpoint(dylarIv, Side.EAST), new RouteEndpoint(helios, Side.WEST))
                .route(dylarIvToAbaddon, new RouteEndpoint(dylarIv, Side.WEST), new RouteEndpoint(abaddon, Side.EAST))
                .route(heliosToBraken, new RouteEndpoint(helios, Side.SOUTH), new RouteEndpoint(braken, Side.EAST))
                .zAxisRoute(dylarIvToBraken, new RouteEndpoint(dylarIv, Side.NORTH), new RouteEndpoint(braken, Side.NORTH))
                .zAxisRoute(abaddonToHelios, new RouteEndpoint(abaddon, Side.WEST), new RouteEndpoint(helios, Side.EAST))
                .base(new BaseId(player1, 0), dylarIv, 0)
                .base(new BaseId(player1, 1), abaddon, 0)
                .base(new BaseId(player2, 0), helios, 0)
                .base(new BaseId(player2, 1), braken, 0);

        for (int i = 0; i < everyRoute.size(); i++) {
            builder.transport(new TransportId(player1, i), everyRoute.get(i));
            builder.transport(new TransportId(player2, i), everyRoute.get(i));
        }
        return builder;
    }

    /**
     * Places one unit of every unit design {@code player}'s race can field ({@code catalog.units()}
     * filtered to that race, in {@code UnitDefId} order for determinism) into a single area of
     * {@code planet} — whichever area (in index order) has
     * enough room for the whole roster ({@code PlanetDef.unitLimitPerArea}), or, if none does, the
     * area with the most room, placing only as many of the roster (in that same order) as actually
     * fit rather than refusing outright. Each placed unit gets index 0 ({@code UnitId}'s own
     * per-owner-and-type disambiguator) — this assumes {@code planet}'s areas don't already hold any
     * of {@code player}'s units of these types from an earlier call or a hand-added {@code
     * .unit(...)}, since it only reads capacity off the catalog, never off {@code builder}'s own
     * already-placed units. Bases don't count against the area limit ({@code
     * ConstructionQuery.unitCountInArea} counts only units), so a base already placed there (e.g.
     * via {@link #smallConnectedGalaxy}) doesn't reduce the room available.
     */
    public static GameStateBuilder withOneOfEachUnitType(
            GameStateBuilder builder, Player player, PlanetId planet, Catalog catalog) {
        Race race = player.faction().race();
        List<UnitDefId> roster = catalog.units().values().stream()
                .filter(def -> def.race() == race)
                .filter(def -> def.availability() != ComponentAvailability.BROOD_WAR_ONLY)
                .map(UnitDef::id)
                .sorted(Comparator.comparing(UnitDefId::key))
                .toList();

        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
        List<Integer> limits = planetDef.unitLimitPerArea();
        int chosenArea = 0;
        int chosenLimit = -1;
        for (int i = 0; i < limits.size(); i++) {
            int limit = limits.get(i);
            if (limit >= roster.size()) {
                chosenArea = i;
                chosenLimit = limit;
                break;
            }
            if (limit > chosenLimit) {
                chosenArea = i;
                chosenLimit = limit;
            }
        }

        int placeCount = Math.min(roster.size(), Math.max(chosenLimit, 0));
        for (int i = 0; i < placeCount; i++) {
            builder.unit(new UnitId(player.id(), roster.get(i), 0), planet, chosenArea);
        }
        return builder;
    }

    /**
     * One complete, maximally-loaded two-player scenario sitting at the very start of round 1's
     * Planning Phase — a Zerg player (Kerrigan) and a Protoss player (Tassadar) on {@link
     * #smallConnectedGalaxy}'s own galaxy, each holding every enrichment this class offers, all
     * against the caller's own {@code catalog} (unmodified — nothing here needs a private copy):
     *
     * <ul>
     *     <li>{@link #withMaxedBuildings}: all three building tracks at level 3.
     *     <li>{@link #withFullModules}: every module slot filled as far as {@code
     *     Catalog.moduleSpaceLimit} allows.
     *     <li>{@link #withAllTechnologies}: every play-area technology owned.
     *     <li>{@link #withAllCombatCards}: every Combat card the faction owns — including any
     *     Technology card that joins the Combat deck instead of the play area — in hand.
     *     <li>{@link #withOneOfEachUnitType}: one of every unit design on the player's own big
     *     planet — Kerrigan's on Dylar IV, Tassadar's on Helios.
     * </ul>
     *
     * <p>The Event deck is assembled the same shape a real 2-player Setup would ({@code
     * RuleId.SET_BG_050}/{@code SET_BG_060}/{@code SET_BG_070}): Stage I and Stage II each lose
     * {@code Catalog.eventDeckRemovalCounts.get(2)} cards, Stage III is untouched, and the kept
     * cards stack Stage I on top, Stage II in the middle, Stage III on the bottom — but
     * deterministically, by {@code EventCardId} order, rather than through {@code
     * SetupDecider}'s own {@code Rng}-driven shuffle (package-private, unreachable from here, and
     * unnecessary: a playtest fixture gains nothing from non-reproducible randomness). No card has
     * been drawn — {@code GameState.eventCards()} stays empty — matching what a real Setup leaves
     * behind the instant the deck is assembled but before Execution's first {@code
     * RuleId.EXEC_BG_060} draw.
     */
    public static GameState fullyLoadedTwoPlayerPlanningPhase(Catalog catalog) {
        PlayerId zerg = new PlayerId("kerrigan");
        PlayerId protoss = new PlayerId("tassadar");
        Faction zergFaction = Faction.KERRIGAN;
        Faction protossFaction = Faction.TASSADAR;

        Player zergPlayer = withAllCombatCards(withAllTechnologies(
                withFullModules(withMaxedBuildings(minimalPlayer(zerg, zergFaction)), catalog), catalog), catalog);
        Player protossPlayer = withAllCombatCards(withAllTechnologies(
                withFullModules(withMaxedBuildings(minimalPlayer(protoss, protossFaction)), catalog), catalog), catalog);

        PlanetId dylarIv = new PlanetId(CatalogFixtures.DYLAR_IV.name());
        PlanetId helios = new PlanetId(CatalogFixtures.HELIOS.name());

        GameStateBuilder builder = smallConnectedGalaxy(zerg, zergFaction, protoss, protossFaction)
                .player(zergPlayer)
                .player(protossPlayer);
        withOneOfEachUnitType(builder, zergPlayer, dylarIv, catalog);
        withOneOfEachUnitType(builder, protossPlayer, helios, catalog);

        List<EventCardId> eventDeck = assembleTwoPlayerEventDeck(catalog);
        return builder
                .stack(new Frame.PlanningFrame(RoundQuery.fullPlacementSchedule(
                        TreePVector.from(List.of(zerg, protoss)), catalog.ordersPerRound())))
                .eventDeck(eventDeck.toArray(new EventCardId[0]))
                .build();
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code SET_BG_060}/{@code SET_BG_070}'s own deck shape for a
     * 2-player game, built deterministically (by {@code EventCardId} order) rather than through a
     * real shuffle — see {@link #fullyLoadedTwoPlayerPlanningPhase}'s own Javadoc for why: Stage I
     * and Stage II each keep every card except the last {@code
     * Catalog.eventDeckRemovalCounts.get(2)} of them (by id order), Stage III keeps all of them,
     * stacked Stage I, then Stage II, then Stage III.
     */
    private static List<EventCardId> assembleTwoPlayerEventDeck(Catalog catalog) {
        int removalCount = catalog.eventDeckRemovalCounts().getOrDefault(2, 0);
        List<EventCardId> stageI = cardsOfStage(catalog, Stage.I);
        List<EventCardId> stageII = cardsOfStage(catalog, Stage.II);
        List<EventCardId> stageIII = cardsOfStage(catalog, Stage.III);

        List<EventCardId> deck = new ArrayList<>();
        deck.addAll(stageI.subList(0, stageI.size() - removalCount));
        deck.addAll(stageII.subList(0, stageII.size() - removalCount));
        deck.addAll(stageIII);
        return deck;
    }

    /** Every {@code EventCardId} of {@code stage} in {@code catalog}, in deterministic id order. */
    private static List<EventCardId> cardsOfStage(Catalog catalog, Stage stage) {
        List<EventCardId> ids = new ArrayList<>();
        for (Map.Entry<EventCardId, EventCardDef> entry : catalog.eventCards().entrySet()) {
            if (entry.getValue().stage() == stage) {
                ids.add(entry.getKey());
            }
        }
        ids.sort(Comparator.comparingInt(EventCardId::index));
        return ids;
    }
}
