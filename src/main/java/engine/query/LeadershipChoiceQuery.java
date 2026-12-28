package engine.query;

import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
import engine.catalog.Faction;
import engine.catalog.InstallationDefId;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.ResourceCardDef;
import engine.catalog.Stage;
import engine.catalog.UnitDefId;
import engine.catalog.UnitType;
import engine.state.ArmedLeadershipEffect;
import engine.state.Depletion;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Installation;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Planet;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * Locates the {@link PendingLeadershipChoice} on whichever frame currently carries one — {@code
 * Frame.SetupFrame} ({@code SET-BW-075}) or {@code Frame.RegroupingFrame} ({@code REGR-BW-107}),
 * per docs/brood-war-plan.md §3 Decision D3's "one implementation" note. Like {@link RoundQuery},
 * this is structural navigation ("which frame, if either, holds one"), not a rule judgment, so —
 * following that class's own precedent — it is safe to call from both {@code Decider} and {@code
 * Applier}.
 */
public final class LeadershipChoiceQuery {

    private LeadershipChoiceQuery() {
    }

    /** The open {@link PendingLeadershipChoice} on the stack's top frame, if any. */
    public static Optional<PendingLeadershipChoice> pendingChoice(GameState state) {
        if (state.flow().stack().isEmpty()) {
            return Optional.empty();
        }
        return switch (state.flow().stack().get(0)) {
            case Frame.SetupFrame f -> f.pendingLeadershipChoice();
            case Frame.RegroupingFrame f -> f.pendingLeadershipChoice();
            default -> Optional.empty();
        };
    }

    /**
     * {@code RuleId.LEAD_BW_030}: whether every non-eliminated seated player already holds a chosen
     * Leadership card for {@code stage} — the "already chosen for this stage" fact both {@code
     * SET-BW-075} (has the roster for this game's one-and-only Stage I choose finished?) and
     * {@code REGR-BW-107} (should this Regrouping Phase's own Choose-Leadership-Cards step be
     * skipped entirely?) read, derived from {@code Player.chosenLeadershipCards} rather than
     * stored, since nothing else ever removes an entry from that set once added.
     */
    public static boolean alreadyChosenForStage(GameState state, Stage stage) {
        for (Player player : state.players().values()) {
            if (!player.eliminated() && !hasChosenForStage(player, stage)) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code REGR-BW-107}: the {@link Stage} whose Event cards are currently on top of the deck —
     * "a new game stage has been reached" reads this the same way {@code
     * WinQuery#isTopEventCardStageIII} already does for {@code WIN-BG-060}. Empty only if the
     * Event deck itself is empty, a state no base-game mechanic reshuffles into and Brood War
     * doesn't either — a defensive absence, not a reachable game state.
     */
    public static Optional<Stage> currentStage(GameState state, Catalog catalog) {
        if (state.eventDeck().isEmpty()) {
            return Optional.empty();
        }
        EventCardId top = state.eventDeck().get(0);
        EventCardDef def = catalog.eventCards().get(top);
        return def == null ? Optional.empty() : Optional.of(def.stage());
    }

    /**
     * Every seat that would be put on a {@code stage} roster opened right now: not eliminated, not
     * already holding a card for {@code stage}, and — the part that keeps the game finishable —
     * able to answer, meaning its faction has at least one {@code stage} card the engine will
     * actually offer ({@link LeadershipCardOfferingQuery#isOffered}).
     *
     * <p><b>Offerability is not the same as existence.</b> The catalog carries all 42 printed
     * Leadership cards, but {@code LeadershipCardOfferingQuery} only offers a card whose own
     * effect variant {@code LeadershipDecider#resolveEffect} can already resolve — the deliberate
     * "authored so far" gate that lets the catalog run ahead of the milestones. Every Stage III
     * card is currently outside it (BW11), so a Stage III roster opened over every seated player
     * awaited answers that {@code legalCommands} could never offer: nobody could act, on any seat,
     * and the game could not progress at all (rulesEngine#27 deadlock 1, reported live as
     * ui-browser#68). Filtering the roster down to the seats that can genuinely answer is what
     * turns "this stage is not authored yet" back into a step that is skipped rather than a game
     * that ends.
     *
     * <p>Excluding a seat that has ALREADY chosen for the stage matters for the same reason, one
     * step later: a roster that opened for a subset must not re-open for that subset next round
     * and ask them to choose a second card of the same stage.
     */
    public static PSet<PlayerId> awaitingChoiceFor(GameState state, Catalog catalog, Stage stage) {
        PSet<PlayerId> awaiting = HashTreePSet.empty();
        for (Player player : state.players().values()) {
            if (player.eliminated() || hasChosenForStage(player, stage)) {
                continue;
            }
            if (canAnswerStage(state, catalog, player.faction(), stage)) {
                awaiting = awaiting.plus(player.id());
            }
        }
        return awaiting;
    }

    /** Whether {@code faction} has any {@code stage} card the engine currently offers. */
    private static boolean canAnswerStage(GameState state, Catalog catalog, Faction faction, Stage stage) {
        for (Map.Entry<LeadershipCardId, LeadershipCardDef> entry : catalog.leadershipCards().entrySet()) {
            if (entry.getKey().faction() == faction && entry.getKey().stage() == stage
                    && LeadershipCardOfferingQuery.isOffered(state, entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code player} already holds a chosen card for {@code stage}. */
    private static boolean hasChosenForStage(Player player, Stage stage) {
        for (LeadershipCardId card : player.chosenLeadershipCards()) {
            if (card.stage() == stage) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code LEAD-BW-030}: whether {@code REGR-BW-107}'s own "Choose Leadership Cards" step needs
     * to genuinely open a roster right now — Brood War only, only once for each stage reached
     * (never for the base game, and never a second time for a stage already resolved, including
     * {@code SET-BW-075}'s own Stage I choice at Setup), and only when at least one seat could
     * actually answer it ({@link #awaitingChoiceFor}). The last clause is what skips the step for a
     * stage whose cards no faction can be offered yet, instead of opening a roster that deadlocks
     * the game. Never when nobody chooses Leadership cards at all ({@code RuleId.VAR_BW_190},
     * {@code RuleId.SCEN_BW_070}).
     */
    public static boolean needsChoiceThisRegroupingPhase(GameState state, Catalog catalog) {
        if (!state.ruleset().broodWar() || VariantQuery.withoutLeadershipCards(state)
                || ScenarioQuery.isScenario(state)) {
            return false;
        }
        Optional<Stage> stage = currentStage(state, catalog);
        return stage.isPresent() && !awaitingChoiceFor(state, catalog, stage.get()).isEmpty();
    }

    /**
     * (Endless Hunger, Orbital Platform) every additional permanent Resource card {@code player}'s
     * own chosen Leadership cards have granted him — derived from {@code
     * Player.chosenLeadershipCards} rather than stored, since choosing a card is already the one
     * fact that determines whether its grant applies, forever, for the rest of the game (no base-
     * game or Brood War mechanic ever revokes a chosen card's own effect). Empty for every
     * base-game player, and for a Brood War player who chose no {@code LeadershipCardEffect
     * .GrantsPermanentResources} card. Order is deterministic (catalog map iteration, itself
     * insertion-ordered from {@code LeadershipCardFixtures}), giving {@code
     * ResourceCardId.PermanentResourceId#index} a stable meaning across repeated calls.
     *
     * <p>A scenario's unused Faction Sheet comes after them ({@code RuleId.SCEN_BW_350}).
     */
    public static List<ResourceCardDef> grantedPermanentResources(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        if (p == null) {
            return List.of();
        }
        List<ResourceCardDef> granted = new ArrayList<>();
        for (LeadershipCardId cardId : p.chosenLeadershipCards()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def == null || def.effects().isEmpty()) {
                continue;
            }
            if (def.effects().get(0) instanceof LeadershipCardEffect.GrantsPermanentResources grant) {
                granted.addAll(grant.resources());
            }
        }
        granted.addAll(ScenarioQuery.unusedFactionResources(state, catalog, player));
        return granted;
    }

    /**
     * (Forward Planning) whether {@code player}'s chosen Leadership cards include one granting
     * {@code LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet} — "you receive 2 bases...
     * place 1 of them on each planet that you place (instead of 1 base on a single planet)",
     * overriding {@code GAL-BG-080}'s ordinary single mandatory base for the rest of Setup's
     * galaxy-placement steps.
     */
    public static boolean grantsSecondBasePerPlanet(GameState state, Catalog catalog, PlayerId player) {
        return hasEffect(state, catalog, player, LeadershipCardEffect.GrantsSecondStartingBaseOnePerPlanet.class);
    }

    /**
     * (Glimpse Of The Future) the one seated player, if any, whose chosen Leadership card grants
     * {@code LeadershipCardEffect.ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute}
     * — overrides {@code GAL-BG-100}'s ordinary "each player places his own z-axis route" for the
     * whole game, letting this player submit {@code Command.PlaceZAxisRoute} in place of whoever's
     * own turn it nominally is (the route's own ownership stays with the nominal placer regardless
     * of who submitted the command). At most one player can ever hold this — the card is Kerrigan's
     * own, and a faction is claimed by at most one seat per game.
     */
    public static Optional<PlayerId> zAxisRouteController(GameState state, Catalog catalog) {
        for (Player player : state.players().values()) {
            if (hasEffect(state, catalog, player.id(),
                    LeadershipCardEffect.ControlsZAxisRoutePlacementForAllPlayersAndGrantsTransportPerRoute.class)) {
                return Optional.of(player.id());
            }
        }
        return Optional.empty();
    }

    /** The first of {@code player}'s chosen Leadership cards that carries an {@code effectType} effect, if any. */
    public static Optional<LeadershipCardId> cardWithEffect(
            GameState state, Catalog catalog, PlayerId player, Class<? extends LeadershipCardEffect> effectType) {
        return state.players().get(player).chosenLeadershipCards().stream()
                .filter(card -> catalog.leadershipCards().get(card).effects().stream().anyMatch(effectType::isInstance))
                .min(Comparator.comparing(LeadershipCardId::stage).thenComparingInt(LeadershipCardId::index));
    }

    private static boolean hasEffect(
            GameState state, Catalog catalog, PlayerId player, Class<? extends LeadershipCardEffect> effectType) {
        return findEffect(state, catalog, player, effectType).isPresent();
    }

    private static <T extends LeadershipCardEffect> Optional<T> findEffect(
            GameState state, Catalog catalog, PlayerId player, Class<T> effectType) {
        Player p = state.players().get(player);
        if (p == null) {
            return Optional.empty();
        }
        for (LeadershipCardId cardId : p.chosenLeadershipCards()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def != null && !def.effects().isEmpty() && effectType.isInstance(def.effects().get(0))) {
                return Optional.of(effectType.cast(def.effects().get(0)));
            }
        }
        return Optional.empty();
    }

    /**
     * (Storage Facilities) the one seated player, if any, whose chosen Leadership card grants
     * {@code LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase} — at most
     * one, the card is Raynor's own.
     */
    public static Optional<PlayerId> resourceTokenGrantHolder(GameState state, Catalog catalog) {
        for (Player player : state.players().values()) {
            if (hasEffect(state, catalog, player.id(),
                    LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase.class)) {
                return Optional.of(player.id());
            }
        }
        return Optional.empty();
    }

    /** The Storage Facilities effect object {@code player} chose, if any. */
    public static Optional<LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase>
            resourceTokenGrantEffect(GameState state, Catalog catalog, PlayerId player) {
        return findEffect(
                state, catalog, player, LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase.class);
    }

    /**
     * (Storage Facilities) the roster {@code Event.RegroupingPhaseBegan.pendingResourceTokenChoices}
     * installs: the card's own holder, but only while he'd actually be granted at least one token
     * this Regrouping Phase — {@code min(Player.workerPool.available, maxPerRegroupingPhase) > 0} —
     * so a holder with an empty Worker Pool is never asked a meaningless choice, and never one who is
     * eliminated ({@code RuleId.WIN_BG_100}).
     */
    public static List<PlayerId> pendingResourceTokenChoiceRoster(GameState state, Catalog catalog) {
        Optional<PlayerId> holder = resourceTokenGrantHolder(state, catalog);
        if (holder.isEmpty() || state.players().get(holder.get()).eliminated()) {
            return List.of();
        }
        var grant = resourceTokenGrantEffect(state, catalog, holder.get()).orElseThrow();
        Player player = state.players().get(holder.get());
        int amount = Math.min(player.workerPool().available(), grant.maxPerRegroupingPhase());
        return amount > 0 ? List.of(holder.get()) : List.of();
    }

    /**
     * (Riches Of Aiur) the one seated player, if any, whose chosen Leadership card grants {@code
     * LeadershipCardEffect.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion} —
     * at most one, the card is Aldaris's own.
     */
    public static Optional<PlayerId> undepleteHolder(GameState state, Catalog catalog) {
        for (Player player : state.players().values()) {
            if (hasEffect(state, catalog, player.id(),
                    LeadershipCardEffect.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion.class)) {
                return Optional.of(player.id());
            }
        }
        return Optional.empty();
    }

    /** The Riches Of Aiur effect object {@code player} chose, if any. */
    public static Optional<LeadershipCardEffect.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion>
            undepleteEffect(GameState state, Catalog catalog, PlayerId player) {
        return findEffect(state, catalog, player,
                LeadershipCardEffect.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion.class);
    }

    /**
     * (Riches Of Aiur) whether {@code player} currently owns at least one {@code
     * Depletion.PARTIALLY_DEPLETED} Resource card — the precondition for opening {@code
     * Frame.RegroupingFrame.pendingUndepleteChoices} for him at all; a holder with nothing eligible
     * is never asked a meaningless choice.
     */
    public static boolean hasAnyUndepletableResourceCard(GameState state, PlayerId player) {
        for (Map.Entry<ResourceCardId.AreaResourceCardId, ResourceCard> entry : state.resourceCards().entrySet()) {
            ResourceCardId.AreaResourceCardId area = entry.getKey();
            if (!entry.getValue().owner().equals(Optional.of(player))) {
                continue;
            }
            Planet planet = state.planets().get(area.planet());
            if (planet != null && planet.depletion().get(area.areaIndex()) == Depletion.PARTIALLY_DEPLETED) {
                return true;
            }
        }
        return false;
    }

    /**
     * (Riches Of Aiur) the roster {@code RegroupingDecider} installs onto {@code
     * Frame.RegroupingFrame.pendingUndepleteChoices} the moment Step 9 opens: the card's own
     * holder, but only if {@link #hasAnyUndepletableResourceCard} for him.
     */
    public static List<PlayerId> pendingUndepleteChoiceRoster(GameState state, Catalog catalog) {
        Optional<PlayerId> holder = undepleteHolder(state, catalog);
        if (holder.isEmpty() || state.players().get(holder.get()).eliminated()
                || !hasAnyUndepletableResourceCard(state, holder.get())) {
            return List.of();
        }
        return List.of(holder.get());
    }

    /**
     * (Riches Of Aiur) whether {@code owner}'s own resource cards are immune to an opponent's
     * Event-card depletion — read at {@code EventCardEffect.DepleteAreas}'s own resolution site
     * ({@code EventCardDecider.resolveDepleteAreas}), which refuses naming any area {@code owner}
     * currently controls when {@code owner} isn't the one playing the depleting card.
     */
    public static boolean hasResourceDepletionImmunity(GameState state, Catalog catalog, PlayerId owner) {
        return hasEffect(state, catalog, owner,
                LeadershipCardEffect.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion.class);
    }

    /**
     * (The Overmind, Warp Gate, BW4.4) whether {@code player}'s chosen Leadership card grants
     * either "after you place starting units, place your token in any friendly area" effect, and
     * the {@link InstallationDefId} to place if so — read by {@code SetupDecider
     * .decidePlaceStartingForces} the instant that player's own starting forces land, opening
     * {@code Event.InstallationDecisionPending}.
     */
    public static Optional<InstallationDefId> installationToPlaceAfterStartingForces(
            GameState state, Catalog catalog, PlayerId player) {
        Optional<LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay> overmind =
                findEffect(state, catalog, player,
                        LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay.class);
        if (overmind.isPresent()) {
            return Optional.of(overmind.get().installation());
        }
        Optional<LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd> warpGate =
                findEffect(state, catalog, player,
                        LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd.class);
        return warpGate.map(LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd::installation);
    }

    /**
     * Whether {@code player} has anywhere legal to put an installation of type {@code type} right
     * now — the same four conditions {@code SetupDecider#decidePlaceInstallation} rules with, in
     * the same order: {@code UNIT-BW-017}'s flying-area exclusion, {@code INST-BW-010}'s
     * one-base-or-one-installation-per-area cap, "any friendly area", and {@code UNIT-BG-050}'s
     * printed component limit.
     *
     * <p>Read BEFORE opening a {@code Frame.PendingInstallationDecision}, exactly as {@link
     * #hasLegalHeroRespawnArea} is read before opening {@code pendingHeroRespawn}: a decision
     * nobody can answer is never opened. That is not a nicety — a Zerg player whose base sits on
     * Erebus Station has one flying area (no installation allowed) and one ground area (his own
     * base already in it), so The Overmind's token had nowhere to go, and the pending decision sat
     * on the frame with no legal command for any seat (rulesEngine#27, the deadlock behind the
     * PLACE_STARTING_FORCES one). {@code HERO-BW-040} states the same shape for a hero in so many
     * words; the installation cards print no equivalent, so this follows the engine's own
     * established reading of that class of position.
     */
    public static boolean hasLegalInstallationArea(
            GameState state, Catalog catalog, PlayerId player, InstallationDefId type) {
        if (ComponentLimitQuery.installationsInPlay(state, player, type) + 1
                > ComponentLimitQuery.installationComponentLimit(catalog, type)) {
            return false;
        }
        for (PlanetId planet : GalaxyPlacementQuery.placedPlanets(state)) {
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < def.areaCount(); area++) {
                if (AreaRestrictionQuery.permitsBaseOrInstallation(def.areas().get(area))
                        && !ConstructionQuery.hasBaseOrInstallationInArea(state, planet, area)
                        && isInstallationAreaAllowed(state, player, type, planet, area)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether {@code player} may put a new {@code type} here as far as control goes: in any friendly
     * area ({@code RuleId.INST_BW_010}), or during a scenario's setup anywhere on the planet the
     * scenario names ({@code RuleId.SCEN_BW_100}).
     */
    public static boolean isInstallationAreaAllowed(
            GameState state, PlayerId player, InstallationDefId type, PlanetId planet, int area) {
        Optional<PlanetId> named = state.flow().stack().get(0) instanceof Frame.SetupFrame
                ? ScenarioQuery.startingPlanetOf(state, type) : Optional.empty();
        return named.map(planet::equals)
                .orElseGet(() -> ConstructionQuery.isFriendlyArea(state, player, planet, area));
    }

    /** {@code owner}'s own installation of type {@code type}, if it's still on the board. */
    public static Optional<Installation> installationOf(GameState state, PlayerId owner, InstallationDefId type) {
        return state.installations().values().stream()
                .filter(i -> i.id().owner().equals(owner) && i.id().type().equals(type))
                .findFirst();
    }

    /**
     * (The Overmind) the one seated player, if any, whose chosen Leadership card grants {@code
     * LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay}
     * <em>and</em> whose own installation token is still on the board right now — read at the
     * instant each Regrouping Phase opens (before Step 1's own destruction can remove the token),
     * mirroring {@link #pendingResourceTokenChoiceRoster}'s own pre-Step-4 worker-count snapshot.
     * At most one player can ever hold this — the card is the Overmind's own.
     */
    public static Optional<PlayerId> overmindConquestPointGrantHolder(GameState state, Catalog catalog) {
        for (Player player : state.players().values()) {
            Optional<LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay> effect =
                    findEffect(state, catalog, player.id(),
                            LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay.class);
            if (effect.isPresent() && installationOf(state, player.id(), effect.get().installation()).isPresent()) {
                return Optional.of(player.id());
            }
        }
        return Optional.empty();
    }

    /**
     * (Warp Gate) the one seated player, if any, whose chosen Leadership card grants {@code
     * LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd}
     * — at most one, the card is Warp Gate's own.
     */
    public static Optional<PlayerId> warpGateRelocationHolder(GameState state, Catalog catalog) {
        for (Player player : state.players().values()) {
            if (hasEffect(state, catalog, player.id(),
                    LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd.class)) {
                return Optional.of(player.id());
            }
        }
        return Optional.empty();
    }

    /** The Warp Gate effect object {@code player} chose, if any. */
    public static Optional<LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd>
            warpGateRelocationEffect(GameState state, Catalog catalog, PlayerId player) {
        return findEffect(state, catalog, player,
                LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndMayRelocateUnitsAtRegroupingEnd.class);
    }

    /**
     * (Cerebrate Doggath, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.9, Decision
     * D7) the one seated player, if any, whose chosen Leadership card grants {@code
     * LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay} <em>and</em>
     * whose own Cerebrate token is still on the board right now — "while the token is in play" needs
     * no separate flag, mirroring {@link #overmindConquestPointGrantHolder}'s own read. At most one
     * player can ever hold this — the card is the Overmind faction's own. Read by {@code
     * RegroupingDecider}'s Step 10, the instant the next round's placement schedule is built.
     */
    public static Optional<PlayerId> cerebrateFreeOrderGrantHolder(GameState state, Catalog catalog) {
        for (Player player : state.players().values()) {
            Optional<LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay> effect =
                    findEffect(state, catalog, player.id(),
                            LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay.class);
            if (effect.isPresent() && installationOf(state, player.id(), effect.get().installation()).isPresent()) {
                return Optional.of(player.id());
            }
        }
        return Optional.empty();
    }

    /**
     * (Khala Devotee, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.13) the
     * seating-order roster of non-eliminated players keeping a Leadership card granting {@code
     * LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd} in their play area ({@code
     * RuleId.LEAD_BW_050}'s "stays in play for the rest of the game") — read by {@code
     * PlanningDecider}/{@code EventCardDecider} the instant the Planning Phase's last other
     * end-of-phase choice resolves. Reads {@code leadershipCardsInPlayArea}, like {@link
     * #hasStarOrderTokenGranted}, since this is an ongoing capability of a card kept in play.
     * Always empty for a base-game game.
     */
    public static List<PlayerId> orderStackRotationRoster(GameState state, Catalog catalog) {
        List<PlayerId> roster = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            Player p = state.players().get(playerId);
            if (p == null || p.eliminated()) {
                continue;
            }
            for (LeadershipCardId cardId : p.leadershipCardsInPlayArea()) {
                LeadershipCardDef def = catalog.leadershipCards().get(cardId);
                if (def != null && !def.effects().isEmpty()
                        && def.effects().get(0) instanceof LeadershipCardEffect.MayRotateOrderStackAtPlanningPhaseEnd) {
                    roster.add(playerId);
                    break;
                }
            }
        }
        return roster;
    }

    /**
     * (Tactical Mastery, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.12) how many
     * special conquest-point tokens {@code player} still owes placing right now: his chosen card's
     * printed count, less the tokens he has already placed, capped by how many areas could still
     * legally take one ({@link #isEligibleConquestPointTokenArea}) — an unplaceable token is spent,
     * not refused, the same reading Decision D2 gives an unplaceable hero. Zero for a player whose
     * card grants no such tokens. Derived rather than stored: the tokens are permanent, so once
     * both are on the board this reads zero forever after with no roster to drain.
     */
    public static int conquestPointTokensOwed(GameState state, Catalog catalog, PlayerId player) {
        Optional<LeadershipCardEffect.PlacesConquestPointTokensAtResolution> effect =
                findEffect(state, catalog, player, LeadershipCardEffect.PlacesConquestPointTokensAtResolution.class);
        if (effect.isEmpty() || state.players().get(player).eliminated()) {
            return 0;
        }
        long placed = state.conquestPointTokens().keySet().stream().filter(id -> id.owner().equals(player)).count();
        int remaining = effect.get().tokens() - (int) placed;
        if (remaining <= 0) {
            return 0;
        }
        return Math.min(remaining, eligibleConquestPointTokenAreaCount(state, catalog));
    }

    /**
     * Every seated player who still owes Tactical Mastery tokens ({@link #conquestPointTokensOwed}),
     * in seating order. {@code RegroupingDecider} holds the cascade at Step 5 until this is empty,
     * so the tokens already count toward Step 6's own conquest-point gain ({@code REGR-BG-110}).
     */
    public static List<PlayerId> pendingConquestPointTokenRoster(GameState state, Catalog catalog) {
        List<PlayerId> roster = new ArrayList<>();
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            if (conquestPointTokensOwed(state, catalog, player) > 0) {
                roster.add(player);
            }
        }
        return roster;
    }

    /**
     * (Tactical Mastery, Decision D8) "any 2 areas not already containing conquest points": {@code
     * planet} is on the board, {@code areaIndex} is one of its areas, that area's printed conquest
     * point value is {@code 0}, and no special conquest-point token already sits there. Who
     * controls the area is irrelevant.
     */
    public static boolean isEligibleConquestPointTokenArea(
            GameState state, Catalog catalog, PlanetId planet, int areaIndex) {
        if (!GalaxyPlacementQuery.placedPlanets(state).contains(planet)) {
            return false;
        }
        PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
        if (def == null || areaIndex < 0 || areaIndex >= def.areaCount()) {
            return false;
        }
        return RegroupingQuery.conquestPointValue(state, def, planet, areaIndex) == 0;
    }

    private static int eligibleConquestPointTokenAreaCount(GameState state, Catalog catalog) {
        int count = 0;
        for (PlanetId planet : GalaxyPlacementQuery.placedPlanets(state)) {
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            if (def == null) {
                continue;
            }
            for (int areaIndex = 0; areaIndex < def.areaCount(); areaIndex++) {
                if (isEligibleConquestPointTokenArea(state, catalog, planet, areaIndex)) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * (The Sons Of Korhal, docs/brood-war-plan.md §3 Decision D13, BW5.3) whether {@code player}'s
     * Leadership cards kept in his play area include one granting {@code
     * LeadershipCardEffect.GrantsStarOrderToken} — Finding G1's own "printed component count vs.
     * resolved-card access" split: {@code FactionSheetDef.specialOrderTokenCounts}'s {@code STAR}
     * entry is a physical-component fact ("this token exists in the box for Mengsk"), this is "this
     * player currently has access to it right now." Reads {@code leadershipCardsInPlayArea} rather
     * than {@code chosenLeadershipCards} — mirroring {@code ExecutionDecider
     * .orderRevealReactionRoster}'s own Conclave Fleet scan — since the Star order's own access is
     * an ongoing capability granted by a card physically kept in play, not a one-time resolved
     * choice.
     */
    public static boolean hasStarOrderTokenGranted(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        if (p == null) {
            return false;
        }
        for (LeadershipCardId cardId : p.leadershipCardsInPlayArea()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def != null && !def.effects().isEmpty()
                    && def.effects().get(0) instanceof LeadershipCardEffect.GrantsStarOrderToken) {
                return true;
            }
        }
        return false;
    }

    /**
     * (Make Do With Little, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.11) whether
     * {@code player}'s Leadership cards kept in his play area include one granting {@code
     * LeadershipCardEffect.GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules} —
     * {@code RuleId.LEAD_BW_050}'s "a card reading 'Place in your play area' stays in play for the
     * rest of the game", so the grant is read live off {@code leadershipCardsInPlayArea} membership,
     * mirroring {@link #hasStarOrderTokenGranted}. Read by {@code BuildDecider}'s free worker/transport
     * commands and {@code ModuleQuery#effectiveModuleCount}.
     */
    public static boolean hasMakeDoWithLittle(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        if (p == null) {
            return false;
        }
        for (LeadershipCardId cardId : p.leadershipCardsInPlayArea()) {
            LeadershipCardDef def = catalog.leadershipCards().get(cardId);
            if (def != null && !def.effects().isEmpty() && def.effects().get(0)
                    instanceof LeadershipCardEffect.GrantsFreeWorkerOrTransportPerBuildAndDoublesResearchAndSupplyModules) {
                return true;
            }
        }
        return false;
    }

    /**
     * (Warp Gate, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) the roster {@code
     * RegroupingDecider} installs onto {@code Frame.RegroupingFrame
     * .pendingWarpGateRelocationChoices} the instant Step 9 opens: the card's own holder, but only
     * if his own installation token is still on the board and at least one of his units currently
     * shares its area — a holder with nothing eligible is never asked a meaningless choice.
     */
    public static List<PlayerId> pendingWarpGateRelocationChoiceRoster(GameState state, Catalog catalog) {
        Optional<PlayerId> holder = warpGateRelocationHolder(state, catalog);
        if (holder.isEmpty()) {
            return List.of();
        }
        var effect = warpGateRelocationEffect(state, catalog, holder.get()).orElseThrow();
        Optional<Installation> installation = installationOf(state, holder.get(), effect.installation());
        if (installation.isEmpty()) {
            return List.of();
        }
        boolean anyUnitThere = state.units().values().stream().anyMatch(unit ->
                UnitQuery.controllerOf(unit).equals(holder.get())
                        && UnitLocationQuery.isInArea(unit, installation.get().planet(), installation.get().areaIndex()));
        return anyUnitThere ? List.of(holder.get()) : List.of();
    }

    /**
     * (BW10.1, {@code LEAD-BW-080}) the first of {@code player}'s chosen Hero-trait cards, in id
     * order, whose {@link LeadershipCardEffect.GrantsHero} satisfies {@code which}. A player
     * usually holds at most one, but Inspiring Leadership (BW11) can execute his unused Stage II
     * card too — a Tassadar player can then hold both of his heroes' cards — so every caller names
     * the hero clause it is asking about rather than taking "the" hero card.
     */
    public static Optional<LeadershipCardId> heroCardWhere(
            GameState state, Catalog catalog, PlayerId player, Predicate<LeadershipCardEffect.GrantsHero> which) {
        Player p = state.players().get(player);
        if (p == null) {
            return Optional.empty();
        }
        return p.chosenLeadershipCards().stream()
                .sorted(Comparator.comparing(LeadershipCardId::stage).thenComparingInt(LeadershipCardId::index))
                .filter(cardId -> heroGrant(catalog, cardId).filter(which).isPresent())
                .findFirst();
    }

    /** {@code card}'s own {@link LeadershipCardEffect.GrantsHero}, if it is a Hero-trait card. */
    public static Optional<LeadershipCardEffect.GrantsHero> heroGrant(Catalog catalog, LeadershipCardId card) {
        LeadershipCardDef def = catalog.leadershipCards().get(card);
        if (def != null && !def.effects().isEmpty() && def.effects().get(0) instanceof LeadershipCardEffect.GrantsHero grant) {
            return Optional.of(grant);
        }
        return Optional.empty();
    }

    /**
     * ({@code RuleId.HERO_BW_040}, docs/plans/bw10-heroes-stage-two-leadership-plan.md Decision D2)
     * whether {@code player} has at least one legal area to place a figure of {@code figure} in
     * right now: a friendly area ({@code CORE-BG-030}) obeying {@code UNIT-BW-015}'s ground/flying
     * restriction where {@link #heroGainFit} finds the figure fits: room under {@code UNIT-BG-010}'s
     * area unit limit, made if need be by destroying one of his own units there, and a figure to
     * place, unbuilt or {@code HERO-BW-050}'s destroy-a-friendly fallback. Judged live, at the
     * instant the granting card resolves ({@code LeadershipDecider#resolveEffect}), and again by
     * {@code RegroupingDecider} while the placement stays open, since other Regrouping choices can
     * move units in the meantime — {@code decide}'s own job, never re-derived by {@code Applier}.
     */
    public static boolean hasLegalHeroPlacement(GameState state, Catalog catalog, PlayerId player, UnitDefId figure) {
        return hasLegalHeroArea(state, catalog, player, figure,
                (planet, area) -> ConstructionQuery.isFriendlyArea(state, player, planet, area));
    }

    /**
     * (BW10.7, Torrasque, docs/plans/bw10-heroes-stage-two-leadership-plan.md Decision D6) whether
     * {@code planet}/{@code areaIndex} contains one of {@code player}'s own bases, or his own
     * Overmind installation ({@code
     * LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay}) —
     * the narrower area set Torrasque's own respawn clause names, in place of {@code
     * HERO-BW-020}'s ordinary "any friendly area."
     */
    public static boolean isBaseOrOvermindInstallationArea(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int areaIndex) {
        boolean hasBase = state.bases().values().stream().anyMatch(base ->
                base.id().owner().equals(player) && base.planet().equals(planet) && base.areaIndex() == areaIndex);
        if (hasBase) {
            return true;
        }
        Optional<LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay>
                overmindEffect = findEffect(state, catalog, player,
                        LeadershipCardEffect.PlacesInstallationAfterStartingUnitsAndGrantsConquestPointWhileInPlay.class);
        if (overmindEffect.isEmpty()) {
            return false;
        }
        return installationOf(state, player, overmindEffect.get().installation())
                .filter(installation -> installation.planet().equals(planet) && installation.areaIndex() == areaIndex)
                .isPresent();
    }

    /**
     * (BW10.7, Torrasque, Decision D6) whether {@code player} has at least one legal area to
     * respawn a figure of {@code figure} in right now: {@link #isBaseOrOvermindInstallationArea}
     * obeying {@code UNIT-BW-015}'s ground/flying restriction where {@link #heroGainFit} finds the
     * figure fits — the same shape {@link #hasLegalHeroPlacement} uses for the original gain, with a
     * narrower area predicate.
     */
    public static boolean hasLegalHeroRespawnArea(GameState state, Catalog catalog, PlayerId player, UnitDefId figure) {
        return hasLegalHeroArea(state, catalog, player, figure,
                (planet, area) -> isBaseOrOvermindInstallationArea(state, catalog, player, planet, area));
    }

    /** Where a hero may go: {@link #hasLegalHeroPlacement}'s friendly areas, or Torrasque's base areas. */
    @FunctionalInterface
    public interface HeroAreaPredicate {
        boolean test(PlanetId planet, int areaIndex);
    }

    private static boolean hasLegalHeroArea(
            GameState state, Catalog catalog, PlayerId player, UnitDefId figure, HeroAreaPredicate eligible) {
        UnitType type = catalog.units().get(figure).type();
        for (PlanetId planet : GalaxyPlacementQuery.placedPlanets(state)) {
            PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
            for (int area = 0; area < def.areaCount(); area++) {
                if (!eligible.test(planet, area) || !AreaRestrictionQuery.permitsUnit(def.areas().get(area), type)) {
                    continue;
                }
                for (Optional<UnitId> destroyed : heroDestroyCandidates(state, player, figure, planet, area)) {
                    if (heroGainFit(state, catalog, player, figure, planet, area, destroyed) == HeroGainFit.FITS) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Why a hero's figure does or does not fit into {@code planet}/{@code areaIndex} once {@code
     * destroyed} (if present) is gone — the supply and room half of gaining a hero, shared by
     * {@code Command.PlaceHero}, {@code Command.RespawnHero} and the queries that decide whether
     * either is still possible. The area's own eligibility (friendly, or holding a base) and its
     * ground/flying restriction are the caller's.
     */
    public enum HeroGainFit {
        FITS,
        /** {@code UNIT-BG-010}: the area has no room, even after {@code destroyed} goes. */
        AREA_FULL,
        /** {@code HERO-BW-050}: no unbuilt figure is left, and no figure of the type was named to destroy. */
        NO_UNBUILT_FIGURE,
        /** The unit named to destroy is not one this gain may destroy. */
        ILLEGAL_DESTROY
    }

    /**
     * ({@code HERO-BW-020}/{@code 050}, and Timo's ruling of 2026-10-03) a hero always takes one
     * figure and one place in its area, and the player may destroy one of his own units to supply
     * either: with no unbuilt figure left, a unit of the figure's own type anywhere ({@code
     * HERO-BW-050}); with the area full, any of his own units in that area, to make room. One unit
     * can do both when it is of the figure's type and in the area. Destroying a unit neither need
     * calls for is refused, so a gain never destroys more than it must.
     */
    public static HeroGainFit heroGainFit(GameState state, Catalog catalog, PlayerId player, UnitDefId figure,
                                         PlanetId planet, int areaIndex, Optional<UnitId> destroyed) {
        boolean hasUnbuilt = ComponentLimitQuery.unitsInPlay(state, player, figure)
                < ComponentLimitQuery.unitComponentLimit(state, catalog, player, figure);
        int limit = catalog.planets().get(new PlanetDefId(planet.name())).unitLimitPerArea().get(areaIndex);
        boolean roomAlready =
                ConstructionQuery.effectiveUnitCountInArea(state, catalog, player, planet, areaIndex) + 1 <= limit;
        if (destroyed.isEmpty()) {
            if (!hasUnbuilt) {
                return HeroGainFit.NO_UNBUILT_FIGURE;
            }
            return roomAlready ? HeroGainFit.FITS : HeroGainFit.AREA_FULL;
        }
        Unit unit = state.units().get(destroyed.get());
        if (unit == null || !unit.id().owner().equals(player) || unit.inArea().isEmpty()) {
            return HeroGainFit.ILLEGAL_DESTROY;
        }
        boolean inTarget = UnitLocationQuery.isInArea(unit, planet, areaIndex);
        if (!hasUnbuilt && !unit.id().type().equals(figure)) {
            return HeroGainFit.ILLEGAL_DESTROY;
        }
        if (hasUnbuilt && (roomAlready || !inTarget)) {
            return HeroGainFit.ILLEGAL_DESTROY;
        }
        int afterDestroy = Math.max(0, ConstructionQuery.unitCountInArea(state, planet, areaIndex) - (inTarget ? 1 : 0)
                - ConstructionQuery.assistModuleDiscount(state, catalog, player, planet, areaIndex));
        return afterDestroy + 1 <= limit ? HeroGainFit.FITS : HeroGainFit.AREA_FULL;
    }

    /**
     * Every unit {@link #heroGainFit} could accept as {@code destroyed} for this area, plus "none":
     * with an unbuilt figure left, his own units in the area (room); without one, his own figures
     * of the type anywhere (supply). One canonical list, so {@code legalCommands} offers each real
     * choice once.
     */
    public static List<Optional<UnitId>> heroDestroyCandidates(
            GameState state, PlayerId player, UnitDefId figure, PlanetId planet, int areaIndex) {
        List<Optional<UnitId>> candidates = new ArrayList<>();
        candidates.add(Optional.empty());
        state.units().values().stream()
                .filter(unit -> unit.id().owner().equals(player) && unit.inArea().isPresent())
                .filter(unit -> unit.id().type().equals(figure) || UnitLocationQuery.isInArea(unit, planet, areaIndex))
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .forEach(id -> candidates.add(Optional.of(id)));
        return candidates;
    }

    /**
     * (BW10.7, Torrasque, Decisions D6, Finding F5) the roster {@code RegroupingDecider} installs
     * onto {@code Frame.RegroupingFrame.pendingHeroRespawn} the instant Step 9 opens, alongside
     * {@code pendingWarpGateRelocationChoices}: every seated player whose chosen Stage II card
     * grants a respawning hero ({@code LeadershipCardEffect.GrantsHero#respawnsAtEndOfRegrouping}),
     * that hero currently absent from {@code state.units()} ({@code Unit#heroFrom} names his own
     * card), and {@link #hasLegalHeroRespawnArea} finds a legal area right now — a holder whose
     * hero is still alive, whose hero still awaits its first placement, or with nothing eligible,
     * is never asked a meaningless choice.
     */
    public static List<PlayerId> pendingHeroRespawnRoster(GameState state, Catalog catalog) {
        List<PlayerId> roster = new ArrayList<>();
        PSet<PlayerId> stillPlacing = !state.flow().stack().isEmpty()
                && state.flow().stack().get(0) instanceof Frame.RegroupingFrame frame
                ? frame.pendingHeroPlacements() : HashTreePSet.empty();
        for (Player player : state.players().values()) {
            // A hero still owed its first placement was never gained, so there is nothing to
            // respawn: respawning it here would place it twice (HERO-BW-020).
            // RuleId.WIN_BG_100: nor does a hero bring an eliminated player back.
            if (stillPlacing.contains(player.id()) || player.eliminated()) {
                continue;
            }
            Optional<LeadershipCardId> respawning = heroCardWhere(
                    state, catalog, player.id(), LeadershipCardEffect.GrantsHero::respawnsAtEndOfRegrouping);
            if (respawning.isEmpty()) {
                continue;
            }
            LeadershipCardId card = respawning.get();
            Optional<LeadershipCardEffect.GrantsHero> grant = heroGrant(catalog, card);
            boolean inPlay = state.units().values().stream()
                    .anyMatch(unit -> unit.heroFrom().isPresent() && unit.heroFrom().get().equals(card));
            if (inPlay) {
                continue;
            }
            if (hasLegalHeroRespawnArea(state, catalog, player.id(), grant.get().figure())) {
                roster.add(player.id());
            }
        }
        return roster;
    }

    /**
     * (Teeming Spawn, BW11) the {@code OrderId.index} reserved for a Leadership card's own token-less
     * Build order — never minted by {@code PlanningDecider.nextOrderId}, which counts up from 0, so it
     * can never collide with a real token in {@code GameState.orders()}.
     */
    public static final int LEADERSHIP_BUILD_ORDER_INDEX = -1;

    /** (Teeming Spawn, BW11) the token-less Build order {@code player}'s Leadership card executes. */
    public static OrderId leadershipBuildOrder(PlayerId player) {
        return new OrderId(player, OrderType.BUILD, false, LEADERSHIP_BUILD_ORDER_INDEX);
    }

    /** (Teeming Spawn, BW11) whether {@code order} is a Leadership card's token-less Build order rather than a real token. */
    public static boolean isLeadershipBuildOrder(OrderId order) {
        return order.index() == LEADERSHIP_BUILD_ORDER_INDEX;
    }

    /**
     * (Subtle Influence, BW11) "a planet on which you have more units than each individual player"
     * — {@code player} controls ({@code UnitQuery#controllerOf}) strictly more of the units in
     * {@code planet}'s areas than every other single player does. Off-board units (D11) never count.
     */
    public static boolean hasMoreUnitsThanEachOtherPlayer(GameState state, PlayerId player, PlanetId planet) {
        Map<PlayerId, Integer> counts = new java.util.HashMap<>();
        for (Unit unit : state.units().values()) {
            if (UnitLocationQuery.isOnPlanet(unit, planet)) {
                counts.merge(UnitQuery.controllerOf(unit), 1, Integer::sum);
            }
        }
        int own = counts.getOrDefault(player, 0);
        if (own == 0) {
            return false;
        }
        for (Map.Entry<PlayerId, Integer> entry : counts.entrySet()) {
            if (!entry.getKey().equals(player) && entry.getValue() >= own) {
                return false;
            }
        }
        return true;
    }

    /**
     * (Subtle Influence, BW11) the tightest order cap an opponent's armed card currently places on
     * {@code placer}'s orders on {@code planet}: only while a {@code Frame.PlanningFrame} is open
     * (the armed window is "the next Planning Phase", and the card resolves during the Regrouping
     * Phase before it), and never against the card's own holder. Empty when nothing caps him.
     */
    public static Optional<Integer> opponentOrderCap(GameState state, Catalog catalog, PlayerId placer, PlanetId planet) {
        if (!planningPhaseOpen(state)) {
            return Optional.empty();
        }
        Optional<Integer> cap = Optional.empty();
        for (Player holder : state.players().values()) {
            if (holder.id().equals(placer)) {
                continue;
            }
            for (Map.Entry<LeadershipCardId, ArmedLeadershipEffect> entry : holder.armedLeadershipCards().entrySet()) {
                if (entry.getValue().window() != ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE
                        || !entry.getValue().planets().contains(planet)) {
                    continue;
                }
                LeadershipCardDef def = catalog.leadershipCards().get(entry.getKey());
                if (def != null && !def.effects().isEmpty() && def.effects().get(0)
                        instanceof LeadershipCardEffect.CapsOpponentOrdersOnChosenPlanetNextPlanningPhase capEffect) {
                    int max = capEffect.maxOpponentOrders();
                    cap = Optional.of(cap.map(existing -> Math.min(existing, max)).orElse(max));
                }
            }
        }
        return cap;
    }

    /** {@code placer}'s own order tokens currently sitting on {@code planet}'s stack — this round's placements. */
    public static int ordersOnPlanet(GameState state, PlayerId placer, PlanetId planet) {
        PVector<OrderId> stack = state.orderStacks().get(planet);
        if (stack == null) {
            return 0;
        }
        int count = 0;
        for (OrderId id : stack) {
            if (id.owner().equals(placer)) {
                count++;
            }
        }
        return count;
    }

    /**
     * (Deathblow, BW11; the same shape serves Terran Civilization's order clause) the armed card
     * letting {@code player} execute each revealed order "as if it were a special (gold) {@code
     * asType} order", and that type — present only while the Action Phase it was armed for is
     * underway (an {@code Frame.ExecutionFrame} anywhere on the stack).
     */
    public static Optional<Map.Entry<LeadershipCardId, OrderType>> revealedOrderOverride(
            GameState state, Catalog catalog, PlayerId player) {
        if (!executionPhaseOpen(state)) {
            return Optional.empty();
        }
        Player p = state.players().get(player);
        if (p == null) {
            return Optional.empty();
        }
        for (Map.Entry<LeadershipCardId, ArmedLeadershipEffect> entry : p.armedLeadershipCards().entrySet()) {
            if (entry.getValue().window() != ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE) {
                continue;
            }
            LeadershipCardDef def = catalog.leadershipCards().get(entry.getKey());
            if (def != null && !def.effects().isEmpty() && def.effects().get(0)
                    instanceof LeadershipCardEffect.MayExecuteRevealedOrdersAsSpecialNextActionPhase grant) {
                return Optional.of(Map.entry(entry.getKey(), grant.asType()));
            }
        }
        return Optional.empty();
    }

    /**
     * ({@code LEAD-BW-050}, BW11) every armed card, per holder, waiting for {@code window} — what
     * {@code Event.ArmedLeadershipCardsExpired} removes when that window's phase ends. Empty map
     * when nothing waits for it.
     */
    public static PMap<PlayerId, PSet<LeadershipCardId>> armedFor(GameState state, ArmedLeadershipEffect.Window window) {
        PMap<PlayerId, PSet<LeadershipCardId>> result = HashTreePMap.empty();
        for (Player player : state.players().values()) {
            PSet<LeadershipCardId> cards = HashTreePSet.empty();
            for (Map.Entry<LeadershipCardId, ArmedLeadershipEffect> entry : player.armedLeadershipCards().entrySet()) {
                if (entry.getValue().window() == window) {
                    cards = cards.plus(entry.getKey());
                }
            }
            if (!cards.isEmpty()) {
                result = result.plus(player.id(), cards);
            }
        }
        return result;
    }

    private static boolean planningPhaseOpen(GameState state) {
        for (Frame frame : state.flow().stack()) {
            if (frame instanceof Frame.PlanningFrame) {
                return true;
            }
        }
        return false;
    }

    private static boolean executionPhaseOpen(GameState state) {
        for (Frame frame : state.flow().stack()) {
            if (frame instanceof Frame.ExecutionFrame) {
                return true;
            }
        }
        return false;
    }
}
