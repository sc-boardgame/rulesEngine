package engine.query;

import engine.catalog.Ability;
import engine.catalog.BuildingDef;
import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.InstallationDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.TechRequiredUnitUnlock;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDefId;
import engine.state.Base;
import engine.state.CardId;
import engine.state.GameState;
import engine.state.Installation;
import engine.state.ModuleType;
import engine.state.NavigationRoute;
import engine.state.Player;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.Set;
import org.pcollections.PSet;

/**
 * Pure reads over {@link GameState} for {@code BLD-BG-080}…{@code 150}'s construction legality —
 * mirroring {@link OrderPlacementQuery}/{@link BuildOrderQuery}'s house style. Refusal (the typed
 * {@code Rejection}) stays {@code Decider}'s job, not this class's.
 *
 * <p>Area-level "friendly or enemy" ({@code RuleId.CORE_BG_030}) is fully derivable from
 * {@code GameState.units()}/{@code bases()} alone — no catalog data needed. {@link
 * #unitCountInArea} is compared against {@code PlanetDef.unitLimitPerArea} by {@code
 * SetupDecider}'s {@code Command.PlaceStartingForces} ({@code GAL-BG-160}) and {@code
 * BuildDecider.decideBuildUnit} ({@code BLD-BG-110}), alongside {@code MobilizeDecider}/{@code
 * BattleDecider}'s own unit-placement uses.
 */
public final class ConstructionQuery {

    /** More units than one Build order can ever pay for. */
    private static final int UNLIMITED_UNIT_BUILDS = 99;

    /** {@code RuleId.UNIT_BG_030}'s Terran/Protoss formula ({@code RuleId.UNIT_BG_080}'s
     * Zerg alternative is {@link #unitBuildLimit}'s other branch). */
    private static final int BASE_UNIT_BUILD_LIMIT = 2;

    private ConstructionQuery() {
    }

    /**
     * Whether {@code planet}'s area {@code areaIndex} contains any unit, base, or installation
     * belonging to a player other than {@code player} ({@code RuleId.CORE_BG_030}: an enemy area).
     * {@code RuleId.INST_BW_030} (F8, BW4.3): an installation-only area is controlled by its
     * owner exactly like a base-only one, so it must count here too — {@link #isFriendlyOrEmptyArea}/
     * {@link #isFriendlyArea} (both built directly on this method) and every one of their own
     * callers (e.g. {@code BLD-BG-110}'s unit-placement legality) inherit the fix automatically.
     */
    public static boolean isEnemyArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        for (Unit unit : state.units().values()) {
            if (UnitLocationQuery.isInArea(unit, planet, areaIndex) && !UnitQuery.controllerOf(unit).equals(player)) {
                return true;
            }
        }
        for (Base base : state.bases().values()) {
            if (base.planet().equals(planet) && base.areaIndex() == areaIndex && !base.id().owner().equals(player)) {
                return true;
            }
        }
        for (Installation installation : state.installations().values()) {
            if (installation.planet().equals(planet) && installation.areaIndex() == areaIndex
                    && !installation.id().owner().equals(player)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.UNIT_BG_010}/{@code RuleId.UNIT_BG_020}: the number of units — never bases,
     * {@code UNIT-BG-020} — any player currently controls in this exact area, the raw count
     * {@code GAL-BG-160} compares against {@code PlanetDef.unitLimitPerArea.get(areaIndex)}.
     */
    public static int unitCountInArea(GameState state, PlanetId planet, int areaIndex) {
        int count = 0;
        for (Unit unit : state.units().values()) {
            if (UnitLocationQuery.isInArea(unit, planet, areaIndex)) {
                count++;
            }
        }
        return count;
    }

    /**
     * {@code RuleId.CORE_BG_040}/{@code RuleId.UNIT_BG_010}/{@code RuleId.MOB_BG_090}: {@code
     * player}'s own unit count in this exact area, minus one if {@code excluding} is one of them —
     * what {@code MobilizeDecider}'s shared {@code decideDestination} checks a move's destination
     * against, so a unit moving to the area it already occupies (a legal, if pointless, {@code
     * CORE-BG-040} move) isn't double-counted against its own prior presence. Filtering by
     * controller is a no-op for a friendly-or-empty destination (never a mix of controllers,
     * {@code CORE-BG-030}) but is required for {@code MOB-BG-090}'s attacker-limit check, which
     * must exclude the defender's own units already present in an enemy area — one shared query
     * covers both cases.
     */
    public static int ownUnitCountInAreaExcluding(
            GameState state, PlayerId player, PlanetId planet, int areaIndex, UnitId excluding) {
        int count = 0;
        for (Unit unit : state.units().values()) {
            if (UnitQuery.controllerOf(unit).equals(player) && UnitLocationQuery.isInArea(unit, planet, areaIndex)
                    && !unit.id().equals(excluding)) {
                count++;
            }
        }
        return count;
    }

    /**
     * {@code RuleId.MOD_BW_130}'s flat prerequisite (Assist module, static and attacking clauses
     * alike): whether {@code player} has built one at all.
     */
    public static boolean assistModuleOwned(Player player) {
        Integer count = player.moduleCounts().get(ModuleType.ASSIST);
        return count != null && count > 0;
    }

    /**
     * {@code RuleId.MOD_BW_140}'s flat prerequisite: whether {@code player} has built an
     * Offensive module at all.
     */
    public static boolean offensiveModuleOwned(Player player) {
        Integer count = player.moduleCounts().get(ModuleType.OFFENSIVE);
        return count != null && count > 0;
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause: {@code 1} if {@code player} owns an Assist
     * module ({@link #assistModuleOwned}) and currently controls at least one Assist unit
     * ({@code BattleQuery.hasAssist}) already in this exact area, else {@code 0} — the amount by
     * which {@link #unitCountInArea}/{@link #ownUnitCountInAreaExcluding}'s raw reads over-count
     * against {@code PlanetDef.unitLimitPerArea} at every "how many of the player's own units
     * currently sit here" site (build, ordinary movement, Event-/Leadership-card unit placement,
     * battle retreat/cloak-withdrawal destinations). Deliberately does <em>not</em> cover {@code
     * RuleId.MOB_BG_090}'s attacker allowance for a unit still arriving this same command — that
     * clause is scoped to a single assist unit once per <em>order</em>, not "whichever assist
     * unit happens to already be resident," so {@code MobilizeDecider.decideDestination} tracks
     * it separately via {@code Frame.MobilizeFrame.assistModuleUsedThisOrder}.
     */
    public static int assistModuleDiscount(GameState state, Catalog catalog, PlayerId player, PlanetId planet, int areaIndex) {
        if (!assistModuleOwned(state.players().get(player))) {
            return 0;
        }
        boolean hasAssistUnit = state.units().values().stream().anyMatch(unit ->
                UnitQuery.controllerOf(unit).equals(player) && UnitLocationQuery.isInArea(unit, planet, areaIndex)
                        && BattleQuery.hasAssist(catalog, unit.id()));
        return hasAssistUnit ? 1 : 0;
    }

    /**
     * {@link #unitCountInArea}, less {@link #assistModuleDiscount} for {@code player} — the
     * effective count {@code MOD-BW-130}'s static clause compares against the area's printed
     * limit at a friendly-or-empty destination (where every unit present is necessarily {@code
     * player}'s own, so the raw, controller-blind {@link #unitCountInArea} and this method agree
     * except for the discount).
     */
    public static int effectiveUnitCountInArea(GameState state, Catalog catalog, PlayerId player, PlanetId planet, int areaIndex) {
        return effectiveUnitCountInAreaWithout(state, catalog, player, planet, areaIndex, Set.of());
    }

    /** {@link #effectiveUnitCountInArea} as it is once {@code gone} are destroyed. */
    public static int effectiveUnitCountInAreaWithout(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int areaIndex, Set<UnitId> gone) {
        List<Unit> left = state.units().values().stream()
                .filter(unit -> UnitLocationQuery.isInArea(unit, planet, areaIndex) && !gone.contains(unit.id())).toList();
        boolean discount = assistModuleOwned(state.players().get(player)) && left.stream().anyMatch(unit ->
                UnitQuery.controllerOf(unit).equals(player) && BattleQuery.hasAssist(catalog, unit.id()));
        return Math.max(0, left.size() - (discount ? 1 : 0));
    }

    /**
     * {@link #ownUnitCountInAreaExcluding}, less {@link #assistModuleDiscount} for {@code player}.
     */
    public static int effectiveOwnUnitCountInAreaExcluding(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, int areaIndex, UnitId excluding) {
        return Math.max(0, ownUnitCountInAreaExcluding(state, player, planet, areaIndex, excluding)
                - assistModuleDiscount(state, catalog, player, planet, areaIndex));
    }

    /**
     * {@code RuleId.MOB_BG_090}'s printed attacker allowance (+2), raised to {@code amount} instead
     * if {@code player} currently holds BW9.13's Zerg Pneumatic Carapace ({@code
     * Ability.IncreasesAttackerUnitLimitBonus}, read off {@link BattleQuery#playAreaAbilitiesFor}
     * the same way {@code EventCardTurnQuery.combatCardHandLimit} reads its own F12 grant). The
     * card's own text is "instead of 2", not additive, so this takes {@code Math.max} of the
     * printed allowance and every held grant's {@code amount} rather than summing — moot in
     * practice, since only one printed copy exists.
     */
    public static int attackerUnitLimitBonus(GameState state, Catalog catalog, PlayerId player) {
        int bonus = 2;
        for (Ability ability : BattleQuery.playAreaAbilitiesFor(state, catalog, player)) {
            if (ability instanceof Ability.IncreasesAttackerUnitLimitBonus grant) {
                bonus = Math.max(bonus, grant.amount());
            }
        }
        return bonus;
    }

    /**
     * {@code RuleId.MOB_BG_010}: whether {@code planet}'s area {@code areaIndex} contains a unit
     * belonging to a player other than {@code player} — deliberately narrower than {@link
     * #isEnemyArea}, since a battle is triggered by enemy <em>units</em> sharing the area, never by
     * an enemy base alone (an unguarded enemy base is destroyed later, in Regrouping's {@code
     * RuleId.REGR_BG_020}, not fought over here). {@code MOB-BG-060}'s "one enemy area" cap does
     * count a base: see {@link #isSecondEnemyArea}. Mirrors {@code
     * RegroupingQuery.hasEnemyUnitInArea}'s identical logic for that same distinction.
     *
     * <p>F8 audit (BW4.3): deliberately <em>not</em> widened to installations the way {@link
     * #isEnemyArea} was — an unguarded enemy installation is destroyed later in Regrouping
     * exactly like an unguarded base ({@code RuleId.REGR_BW_025}, mirroring {@code REGR-BG-020}),
     * never fought over here either, so this method's own units-only trigger already covers both.
     */
    public static boolean hasEnemyUnitInArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return state.units().values().stream().anyMatch(unit ->
                UnitLocationQuery.isInArea(unit, planet, areaIndex) && !UnitQuery.controllerOf(unit).equals(player));
    }

    /**
     * {@code RuleId.MOB_BG_010}: the area index on {@code planet} where {@code player}'s own units
     * currently coexist with some other player's units, if any — the battle this order starts,
     * derived, not stored. An enemy <em>base</em> alone does not count;
     * see {@link #hasEnemyUnitInArea}. Outside an in-progress Mobilize order an area never holds
     * two different controllers' units at once ({@code RuleId.CORE_BG_030}; a battle always resolves
     * before play continues), so this is exactly "has {@code player} already entered an
     * enemy-unit-occupied area this order." At most one such area can ever exist, since {@code
     * MOB-BG-060} refuses a second one on the way in — {@code MobilizeDecider} relies on that
     * invariant rather than re-deriving it.
     */
    public static Optional<Integer> enemyEngagementArea(GameState state, PlayerId player, PlanetId planet) {
        for (Unit unit : state.units().values()) {
            Optional<UnitLocation.InArea> location = unit.inArea();
            if (UnitQuery.controllerOf(unit).equals(player) && location.isPresent()
                    && location.get().planet().equals(planet)
                    && hasEnemyUnitInArea(state, player, planet, location.get().areaIndex())) {
                return Optional.of(location.get().areaIndex());
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.MOB_BG_060}: whether {@code areaIndex} is an enemy area ({@link #isEnemyArea} —
     * units, a base, or an installation, {@code RuleId.CORE_BG_030}/{@code RuleId.INST_BW_030}) while
     * {@code player} has already entered a different one this order. Entered means one of {@code
     * movedThisOrder} stands there, or a battle is waiting there ({@link #enemyEngagementArea}).
     * Units left beside an enemy base by an earlier order do not count: this order did not move them.
     */
    public static boolean isSecondEnemyArea(
            GameState state, PlayerId player, PlanetId planet, PSet<UnitId> movedThisOrder, int areaIndex) {
        if (!isEnemyArea(state, player, planet, areaIndex)) {
            return false;
        }
        Optional<Integer> engaged = enemyEngagementArea(state, player, planet);
        if (engaged.isPresent() && engaged.get() != areaIndex) {
            return true;
        }
        return movedThisOrder.stream()
                .map(state.units()::get)
                .filter(Objects::nonNull)
                .flatMap(unit -> unit.inArea().stream())
                .anyMatch(area -> area.planet().equals(planet) && area.areaIndex() != areaIndex
                        && isEnemyArea(state, player, planet, area.areaIndex()));
    }

    /**
     * {@code RuleId.CORE_BG_030}/{@code RuleId.MOB_BG_060}: the single other player controlling any
     * unit, base, or installation in this exact area, if one exists — an area never holds more than
     * two controllers at once, so this is well-defined whenever {@link #isEnemyArea} is true for
     * {@code player}. F8 (BW4.3): must recognize the same three entity kinds {@link #isEnemyArea}
     * does, or its own "well-defined whenever {@code isEnemyArea} is true" invariant would break for
     * an installation-only enemy area.
     */
    public static Optional<PlayerId> otherControllerInArea(
            GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        for (Unit unit : state.units().values()) {
            if (UnitLocationQuery.isInArea(unit, planet, areaIndex) && !UnitQuery.controllerOf(unit).equals(player)) {
                return Optional.of(UnitQuery.controllerOf(unit));
            }
        }
        for (Base base : state.bases().values()) {
            if (base.planet().equals(planet) && base.areaIndex() == areaIndex && !base.id().owner().equals(player)) {
                return Optional.of(base.id().owner());
            }
        }
        for (Installation installation : state.installations().values()) {
            if (installation.planet().equals(planet) && installation.areaIndex() == areaIndex
                    && !installation.id().owner().equals(player)) {
                return Optional.of(installation.id().owner());
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.CORE_BG_030}'s full "friendly area" definition — contains one of {@code
     * player}'s own units or bases, and no enemy unit or base. Deliberately narrower than {@link
     * #isFriendlyOrEmptyArea}: an empty area passes that check but not this one, exactly the
     * distinction {@code MOB-BG-060} itself draws ("empty or friendly areas"). {@code
     * RuleId.MOB_BG_130}'s Liftoff destination is the first consumer of this exact distinction —
     * unlike {@code Command.MoveUnit}'s friendly-or-empty one.
     */
    public static boolean isFriendlyArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        if (isEnemyArea(state, player, planet, areaIndex)) {
            return false;
        }
        if (hasFriendlyUnitInArea(state, player, planet, areaIndex)) {
            return true;
        }
        return state.bases().values().stream().anyMatch(base ->
                base.id().owner().equals(player) && base.planet().equals(planet) && base.areaIndex() == areaIndex);
    }

    /**
     * {@code RuleId.BLD_BG_110}: a unit may only be placed in an area that is friendly-or-empty,
     * i.e. not {@link #isEnemyArea} — {@code RuleId.CORE_BG_030}'s area-control definition (units
     * <em>or</em> bases) applies in full here.
     */
    public static boolean isFriendlyOrEmptyArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return !isEnemyArea(state, player, planet, areaIndex);
    }

    /** {@code RuleId.BLD_BG_120}: whether {@code player} controls at least one unit in this exact area. */
    public static boolean hasFriendlyUnitInArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return state.units().values().stream().anyMatch(unit ->
                UnitQuery.controllerOf(unit).equals(player) && UnitLocationQuery.isInArea(unit, planet, areaIndex));
    }

    /**
     * {@code RuleId.BLD_BG_140}: whether any other player's base sits in this exact area —
     * deliberately narrower than {@link #isEnemyArea}, since {@code BLD-BG-140}'s own wording
     * only prohibits an <em>enemy base</em> in the target area, not an enemy unit there.
     */
    public static boolean hasEnemyBaseInArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return state.bases().values().stream().anyMatch(base ->
                base.planet().equals(planet) && base.areaIndex() == areaIndex && !base.id().owner().equals(player));
    }

    /**
     * Bunker/Shield Battery/Sunken Colony's shared "if you have a base in the area of the battle"
     * condition ({@code GainCondition.OwnBaseInBattleArea}): whether {@code player} owns a
     * base in this exact area — the mirror image of {@link #hasEnemyBaseInArea}.
     */
    public static boolean hasFriendlyBaseInArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return state.bases().values().stream().anyMatch(base ->
                base.planet().equals(planet) && base.areaIndex() == areaIndex && base.id().owner().equals(player));
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage): the enemy base in this exact area, if one
     * exists — {@link #hasEnemyBaseInArea}'s own entity, since {@code RuleId.BLD_BG_140}'s
     * one-base-per-area cap plus {@code RuleId.CORE_BG_030}'s single-controller-per-area rule
     * together guarantee at most one.
     */
    public static Optional<Base> enemyBaseInArea(GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return state.bases().values().stream()
                .filter(base -> base.planet().equals(planet) && base.areaIndex() == areaIndex
                        && !base.id().owner().equals(player))
                .findFirst();
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage): the enemy installation in this exact area, if
     * one exists — mirrors {@link #enemyBaseInArea} exactly; {@code RuleId.INST_BW_010}'s
     * one-base-or-installation-per-area cap keeps this well-defined too.
     */
    public static Optional<Installation> enemyInstallationInArea(
            GameState state, PlayerId player, PlanetId planet, int areaIndex) {
        return state.installations().values().stream()
                .filter(installation -> installation.planet().equals(planet) && installation.areaIndex() == areaIndex
                        && !installation.id().owner().equals(player))
                .findFirst();
    }

    /**
     * {@code RuleId.INST_BW_010}: whether this exact area already holds a base or an installation —
     * any owner, since the printed cap ("no more than one base <em>or</em> one installation in each
     * area") is a per-area occupancy limit, not a per-player one. A base-game board already keeps
     * this true by construction for bases alone ({@code BLD-BG-130}'s one-per-planet cap plus
     * {@code BLD-BG-140}'s enemy-base exclusion), so this is the one new fact Brood War adds: an
     * installation now also claims that same one slot.
     */
    public static boolean hasBaseOrInstallationInArea(GameState state, PlanetId planet, int areaIndex) {
        boolean base = state.bases().values().stream()
                .anyMatch(b -> b.planet().equals(planet) && b.areaIndex() == areaIndex);
        boolean installation = state.installations().values().stream()
                .anyMatch(i -> i.planet().equals(planet) && i.areaIndex() == areaIndex);
        return base || installation;
    }

    /**
     * {@code RuleId.UNIT_BG_030}/{@code RuleId.UNIT_BG_080}: {@code player}'s unit build limit for
     * the currently-open Build order. Zerg factions have no Supply modules ({@code
     * CatalogFixtures.modules()} mints no {@code ModuleDefId(ZERG, SUPPLY)} at all); instead their
     * limit is twice the number of distinct building <em>types</em> built — {@code
     * player.buildingLevels().size()} already counts distinct {@code BuildingType} track keys, not
     * summed levels, since multiple levels of the same type share one track's map entry. Terran
     * and Protoss keep the base-{@value #BASE_UNIT_BUILD_LIMIT}-plus-Supply-modules formula.
     * {@code special} ({@code RuleId.SPO_BG_050}) adds one more on top of either formula, when the
     * open Build order is a special one. Supply modules are read through {@link
     * ModuleQuery#effectiveModuleCount} (BW10.11: Make Do With Little counts each as two).
     */
    public static int unitBuildLimit(GameState state, Catalog catalog, Player player, boolean special) {
        int base;
        // RuleId.SCEN_BW_570: "except for build limits (which he may exceed)".
        if (ScenarioQuery.isUnplayedOvermind(state, player.id())) {
            return UNLIMITED_UNIT_BUILDS;
        }
        if (player.faction().race() == Race.ZERG) {
            base = 2 * player.buildingLevels().size();
        } else {
            base = BASE_UNIT_BUILD_LIMIT
                    + ModuleQuery.effectiveModuleCount(state, catalog, player.id(), ModuleType.SUPPLY);
        }
        return base + (special ? 1 : 0);
    }

    /**
     * {@code RuleId.UNIT_BG_040}: whether {@code player} has constructed a building whose {@link
     * BuildingDef#unlocksUnits} names {@code unit} — i.e. some catalog {@code BuildingDef} of
     * {@code player}'s race, reachable under the game's own {@code Ruleset} ({@link
     * CatalogAvailabilityQuery#reachable(GameState, java.util.Map)} — a base game never matches a
     * Brood War replacement level sharing the same {@code (track, level)} as a real base-game one,
     * e.g. Terran Barracks III's Brood War replacement also unlocking Medic), unlocks it, and
     * {@code player.buildingLevels()} holds that building's {@code track} at a level at or above
     * its own (a higher-level building leaves the lower level's token in place underneath, {@code
     * RuleId.BLG_BG_050}, so its unit stays buildable too). Every race's pre-printed {@code
     * BuildingType.FIRST} level-one building ({@code RuleId.BLG_BG_060}) is itself an ordinary
     * catalog {@code BuildingDef}, so no separate bootstrap fact is needed here. {@code
     * RuleId.BLG_BG_070}/{@code 080}: a tech-required unit (Zerg Guardian, Protoss Archon) has no
     * unlocking building at all — it's unlocked purely by {@link #technologyUnlockFor}, tried as a
     * second, independent branch.
     */
    public static boolean unitTypeUnlocked(GameState state, Catalog catalog, PlayerId player, UnitDefId unit) {
        Player p = state.players().get(player);
        Race race = p.faction().race();
        for (BuildingDef def : CatalogAvailabilityQuery.reachable(state, catalog.buildings()).values()) {
            if (def.race() != race || !def.unlocksUnits().contains(unit)) {
                continue;
            }
            Integer level = p.buildingLevels().get(def.track());
            if (level != null && level >= def.level()) {
                return true;
            }
        }
        return technologyUnlockFor(state, catalog, player, unit).isPresent();
    }

    /**
     * {@code RuleId.BLG_BG_070}/{@code 090}: {@code player}'s own owned {@code
     * TechRequiredUnitUnlock} for {@code unit}, if any of his {@code Player.playAreaTechnologies}
     * carries one — the technology-sourced counterpart to {@link #unitTypeUnlocked}'s
     * building-sourced branch. Unlike Recall and similar abilities, this unlock lives on {@code
     * TechnologyOutcome.PermanentPlayAreaEffect} directly rather than in the {@code Ability} list —
     * it is not dispatched through {@code engine.effect} at all, see that field's own Javadoc.
     */
    public static Optional<TechRequiredUnitUnlock> technologyUnlockFor(
            GameState state, Catalog catalog, PlayerId player, UnitDefId unit) {
        Player p = state.players().get(player);
        for (CardId card : p.playAreaTechnologies()) {
            if (catalog.cards().get(card) instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect) {
                for (TechRequiredUnitUnlock unlock : effect.unlock()) {
                    if (unlock.unit().equals(unit)) {
                        return Optional.of(unlock);
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.INST_BW_050}: whether {@code player} owns an installation somewhere on {@code
     * planet} (any area — planet-wide, exactly like {@link OrderPlacementQuery#hasFriendlyBase}'s
     * own scope, not area-scoped) whose own {@code InstallationDef.unlocksUnits} names {@code unit}.
     * Infested Command Center's own clause is both {@code unit}'s sole unlock condition (it carries
     * no {@code BuildingDef}-level or {@link TechRequiredUnitUnlock} unlock at all) and the reason
     * {@code BuildDecider.decideBuildUnit} waives {@code RuleId.BLD_BG_040}'s ordinary friendly-base
     * requirement for it — both read off this one fact.
     */
    public static boolean hasFriendlyInstallationUnlocking(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, UnitDefId unit) {
        for (Installation installation : state.installations().values()) {
            if (!installation.id().owner().equals(player) || !installation.planet().equals(planet)) {
                continue;
            }
            InstallationDef def = catalog.installations().get(installation.id().type());
            if (def.unlocksUnits().contains(unit)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.BLG_BG_080}: whether {@code player} owns any {@code
     * TechRequiredUnitUnlock} at all, regardless of which unit it names — {@code
     * engine.query.BuildOrderQuery}'s own {@code BLD-BG-040} reachability check for {@link
     * engine.state.BuildStep#UNITS} uses this coarser test (a base is not the only way in), since
     * the specific unit/destroy-cost match is {@code BuildDecider.decideBuildUnit}'s own job to
     * verify once a candidate command is actually offered.
     */
    public static boolean hasAnyTechRequiredUnitUnlock(GameState state, Catalog catalog, PlayerId player) {
        Player p = state.players().get(player);
        for (CardId card : p.playAreaTechnologies()) {
            if (catalog.cards().get(card) instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect
                    && !effect.unlock().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RuleId.MOD_BG_060}/{@code RuleId.MOD_BG_070} (Air Support — Limited Orbital
     * Defense): whether {@code areaIndex} of {@code planet} contains a base owned by some player
     * other than {@code mover} who has built an Air Support module — the one, narrow case {@code
     * Command.TransportUnit} blocks outright. Consulted only from {@code MobilizeDecider.
     * decideTransportUnit}'s own cross-planet route, so {@code MOD-BG-070}'s two carve-outs hold by
     * construction: an ordinary same-planet {@code Command.MoveUnit} never calls this at all, and a
     * different area of the same planet simply never matches the base's own {@code areaIndex}.
     */
    public static boolean blockedByLimitedOrbitalDefense(GameState state, PlayerId mover, PlanetId planet, int areaIndex) {
        for (Base base : state.bases().values()) {
            if (!base.planet().equals(planet) || base.areaIndex() != areaIndex || base.id().owner().equals(mover)) {
                continue;
            }
            Player owner = state.players().get(base.id().owner());
            Integer airSupportModules = owner.moduleCounts().get(ModuleType.AIR_SUPPORT);
            if (airSupportModules != null && airSupportModules > 0) {
                return true;
            }
        }
        return false;
    }

    /** {@code RuleId.BLD_BG_090}: whether {@code route} has an endpoint on {@code planet}. */
    public static boolean routeConnectsToPlanet(GameState state, RouteId route, PlanetId planet) {
        NavigationRoute navigationRoute = state.routes().get(route);
        if (navigationRoute == null) {
            return false;
        }
        RouteEndpoint a;
        RouteEndpoint b;
        switch (navigationRoute) {
            case NavigationRoute.NormalRoute normal -> {
                a = normal.a();
                b = normal.b();
            }
            case NavigationRoute.ZAxisRoute zAxis -> {
                a = zAxis.majorEnd();
                b = zAxis.minorEnd();
            }
        }
        return a.planet().equals(planet) || b.planet().equals(planet);
    }

    /**
     * {@code RuleId.BLD_BG_100}: whether {@code player} already has one of his own transports on
     * {@code route} (an enemy transport there does not prevent building another).
     */
    public static boolean hasOwnTransportOnRoute(GameState state, PlayerId player, RouteId route) {
        return state.transports().values().stream().anyMatch(transport ->
                transport.id().owner().equals(player) && transport.route().equals(route));
    }

    /**
     * {@code RuleId.MOD_BW_140}: {@code player}'s own transport on {@code route} that the
     * Offensive module's mandatory destruction names, if {@link #hasOwnTransportOnRoute} holds —
     * the lowest-index one when {@code player} owns more than one transport on the same route, an
     * arbitrary-but-deterministic pick (never a player choice) since every transport is fungible:
     * {@link Transport} carries no field besides its own {@code id}/{@code route}, the same "no
     * player choice among fungible copies" precedent already applied to drawing Combat cards and
     * {@code RCH-BG-050}'s multi-copy purchase.
     */
    public static Optional<TransportId> ownTransportOnRoute(GameState state, PlayerId player, RouteId route) {
        return state.transports().values().stream()
                .filter(transport -> transport.id().owner().equals(player) && transport.route().equals(route))
                .map(Transport::id)
                .min(Comparator.comparingInt(TransportId::index));
    }

    /**
     * {@code RuleId.BTL_BG_300}: the planet on the far end of {@code route} from {@code
     * planet}, if {@code route} genuinely has {@code planet} on one end — empty otherwise. Unlike
     * {@link #routeConnectsToPlanet}'s plain membership test, a retreat destination names only the
     * route, not the far planet directly, so {@code Command.Retreat}'s own {@code decide} must
     * recover it.
     */
    public static Optional<PlanetId> otherEndOfRoute(GameState state, RouteId route, PlanetId planet) {
        NavigationRoute navigationRoute = state.routes().get(route);
        if (navigationRoute == null) {
            return Optional.empty();
        }
        RouteEndpoint a;
        RouteEndpoint b;
        switch (navigationRoute) {
            case NavigationRoute.NormalRoute normal -> {
                a = normal.a();
                b = normal.b();
            }
            case NavigationRoute.ZAxisRoute zAxis -> {
                a = zAxis.majorEnd();
                b = zAxis.minorEnd();
            }
        }
        if (a.planet().equals(planet)) {
            return Optional.of(b.planet());
        }
        if (b.planet().equals(planet)) {
            return Optional.of(a.planet());
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.BLD_BG_040}: building a transport needs a friendly base on {@code planet}; in
     * Survival ({@code RuleId.VAR_BW_200}, the official FAQ) a controlled area there is enough.
     */
    public static boolean mayBuildTransports(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet) {
        if (OrderPlacementQuery.hasFriendlyBase(state, player, planet)) {
            return true;
        }
        return VariantQuery.survival(state)
                && IntStream.range(0, catalog.planets().get(new PlanetDefId(planet.name())).areaCount())
                .anyMatch(area -> RegroupingQuery.controlsArea(state, player, planet, area));
    }
}
