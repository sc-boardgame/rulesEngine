package engine.query;

import engine.catalog.Ability;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.ModuleDef;
import engine.catalog.ModuleDefId;
import engine.catalog.SplashRestriction;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDef;
import engine.catalog.UnitIconSet;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.ModuleType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Skirmish;
import engine.state.TriggeredCollateralDamage;
import engine.state.TriggeredSplash;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Pure reads over an open {@code Frame.BattleFrame}'s skirmish-formation state ({@code
 * CBT-BG-040}…{@code 100}): who's still unpaired, who's still unassigned as support, and whether
 * each side has finished its half of the current step. Every method here is a plain fact lookup —
 * no rule judgment beyond "is this set empty." {@link #hasAssist} is a plain {@code UnitDef.assist}
 * catalog read; {@link #playAreaAbilitiesFor} is the one seam this class reaches outside a bare
 * {@code Frame.BattleFrame} into {@code Catalog}/{@code Player.playAreaTechnologies}, for {@code
 * BattleDecider}'s sake.
 */
public final class BattleQuery {

    private BattleQuery() {
    }

    /**
     * {@code CBT-BG-040}'s pool: every unit {@code controller} owns currently sitting in {@code
     * frame}'s contested area, in deterministic {@code (type, index)} order.
     */
    public static List<UnitId> unitsInContestedArea(GameState state, Frame.BattleFrame frame, PlayerId controller) {
        return unitsInContestedArea(state, controller, frame.planet(), frame.areaIndex());
    }

    /** Same as {@link #unitsInContestedArea(GameState, Frame.BattleFrame, PlayerId)}, named by planet/area directly. */
    public static List<UnitId> unitsInContestedArea(
            GameState state, PlayerId controller, PlanetId planet, int areaIndex) {
        return state.units().values().stream()
                .filter(unit -> UnitQuery.controllerOf(unit).equals(controller) && UnitLocationQuery.isInArea(unit, planet, areaIndex))
                .map(Unit::id)
                .sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .toList();
    }

    /** Every unit currently paired as a front-line unit ({@code RuleId.CBT_BG_060}) in any of {@code frame}'s skirmishes. */
    public static Set<UnitId> frontLineUnits(Frame.BattleFrame frame) {
        Set<UnitId> units = new HashSet<>();
        for (Skirmish skirmish : frame.skirmishes()) {
            units.add(skirmish.attackerUnit());
            units.add(skirmish.defenderUnit());
        }
        return units;
    }

    /** Every unit currently assigned as a supporting unit ({@code CBT-BG-080}) in any of {@code frame}'s skirmishes. */
    public static Set<UnitId> supportingUnits(Frame.BattleFrame frame) {
        Set<UnitId> units = new HashSet<>();
        for (Skirmish skirmish : frame.skirmishes()) {
            units.addAll(skirmish.supportingUnits());
        }
        return units;
    }

    /**
     * {@code CBT-BG-040}/{@code RuleId.KEY_BG_080}/{@code RuleId.KEY_BG_100}: {@code controller}'s
     * own units in the contested area currently eligible to be named as a <em>new</em> front-line
     * pairing — the pool {@code Command.PairSkirmish} draws from. Normally every not-yet-paired unit
     * lacking Assist ({@code KEY-BG-080}: an Assist unit is left out of the attacker's match-ups
     * entirely). If {@code controller} has no non-Assist unit at all, one of his own units may still
     * become his battle's own sole front-line unit ({@code KEY-BG-100}'s exception) — every one of
     * them is offered until he has fielded it (at which point {@code frontLineUnits(frame)} already
     * contains one of his own, so the pool empties back out).
     */
    public static List<UnitId> unpairedUnits(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId controller) {
        Set<UnitId> frontLine = frontLineUnits(frame);
        List<UnitId> all = unitsInContestedArea(state, frame, controller);
        List<UnitId> nonAssist = all.stream().filter(id -> !hasAssist(catalog, id)).toList();
        if (!nonAssist.isEmpty()) {
            return nonAssist.stream().filter(id -> !frontLine.contains(id)).toList();
        }
        if (all.stream().anyMatch(frontLine::contains)) {
            return List.of();
        }
        return all;
    }

    /**
     * {@code RuleId.KEY_BG_080}/{@code RuleId.KEY_BG_100}: how many of {@code controller}'s own
     * units in the contested area may ever become front-line units this battle — every non-Assist
     * one, or, if all of them have Assist, exactly one ({@code KEY-BG-100}'s exception; zero if
     * {@code controller} has no units there at all). Unlike {@link #unpairedUnits}, this doesn't
     * shrink as pairings are made — it's the fixed target {@link #arrangementComplete} compares
     * {@code frame.skirmishes().size()} against.
     */
    private static int frontLineEligibleCount(GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId controller) {
        List<UnitId> all = unitsInContestedArea(state, frame, controller);
        long nonAssistCount = all.stream().filter(id -> !hasAssist(catalog, id)).count();
        if (nonAssistCount > 0) {
            return (int) nonAssistCount;
        }
        return all.isEmpty() ? 0 : 1;
    }

    /**
     * {@code CBT-BG-050}/{@code RuleId.KEY_BG_100}: the current pairing is maximal — as many
     * skirmishes exist as {@link #frontLineEligibleCount} allows the smaller side. {@code
     * KEY-BG-100}'s all-Assist exception falls out of this formula automatically: capping either
     * side's own eligible count to 1 caps the {@code min(...)} — and so the whole battle's skirmish
     * count — to 1 as well, without a separate "only one skirmish" special case.
     */
    public static boolean arrangementComplete(GameState state, Catalog catalog, Frame.BattleFrame frame) {
        int attackerCount = frontLineEligibleCount(state, catalog, frame, frame.attacker());
        int defenderCount = frontLineEligibleCount(state, catalog, frame, frame.defender());
        return frame.skirmishes().size() == Math.min(attackerCount, defenderCount);
    }

    /**
     * Which card gives {@code player} {@code ability}: one of {@code placed}, his cards in the
     * skirmish at hand, else one of his play-area Technologies. Empty when no card does, such as for
     * a trait printed on a unit. Names the source for {@code UnitLossCause.CardEffect}; no rule reads it.
     */
    public static Optional<CardId> cardGranting(
            GameState state, Catalog catalog, PlayerId player, List<CardId> placed, Ability ability) {
        for (CardId card : placed) {
            if (abilitiesOf(catalog, card).contains(ability)) {
                return Optional.of(card);
            }
        }
        for (CardId card : state.players().get(player).playAreaTechnologies()) {
            if (catalog.cards().get(card) instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect
                    && effect.abilities().contains(ability)) {
                return Optional.of(card);
            }
        }
        return Optional.empty();
    }

    /**
     * {@code KEY-BG-130}: {@code player}'s own currently-owned {@code
     * TechnologyOutcome.PermanentPlayAreaEffect} abilities (Defense Matrix, Cloaking Field,
     * Metabolic Boost, Parasite) — unlike a Combat card's, these apply for as long as the technology
     * stays in {@code Player.playAreaTechnologies}, not just one skirmish or even one battle's own
     * Step 6/7.
     *
     * <p>{@code RuleId.MOD_BG_040}/{@code RuleId.MOD_BG_050}: {@code player}'s own built modules'
     * abilities (Air Support's own two, the only base-game module type carrying any — see {@code
     * ModuleDef}'s own Javadoc) merge in the same ungated way, one {@code ModuleDefId} per distinct
     * {@code Player.moduleCounts()} entry with a nonzero count (a built module's ability applies
     * once its type is built at all — no shipped module ability stacks with repeat copies).
     */
    public static PVector<Ability> playAreaAbilitiesFor(GameState state, Catalog catalog, PlayerId player) {
        Player controller = state.players().get(player);
        List<Ability> abilities = new ArrayList<>();
        for (CardId card : controller.playAreaTechnologies()) {
            if (catalog.cards().get(card) instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect) {
                abilities.addAll(effect.abilities());
            }
        }
        for (Map.Entry<ModuleType, Integer> entry : controller.moduleCounts().entrySet()) {
            if (entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            ModuleDef def = catalog.modules().get(new ModuleDefId(controller.faction().race(), entry.getKey()));
            if (def != null) {
                abilities.addAll(def.abilities());
            }
        }
        // BW11 (Scorched Earth Policy): a play-area Leadership card's own standing abilities merge in
        // exactly like a play-area Technology card's.
        for (LeadershipCardId card : controller.leadershipCardsInPlayArea()) {
            LeadershipCardDef def = catalog.leadershipCards().get(card);
            if (def != null && !def.effects().isEmpty()
                    && def.effects().get(0) instanceof LeadershipCardEffect.PlacesFreeUnitsAndGrantsPlayAreaAbilities grant) {
                abilities.addAll(grant.playAreaAbilities());
            }
        }
        return TreePVector.from(abilities);
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15): {@code holder}'s own {@code
     * Ability.OffersEndOfBattleInstallationSwap} grant, if any of his play-area technologies carry
     * one — at most one, since the shipped catalog prints exactly one copy of Infest Command
     * Center.
     */
    public static Optional<Ability.OffersEndOfBattleInstallationSwap> installationSwapOfferFor(
            GameState state, Catalog catalog, PlayerId holder) {
        for (Ability ability : playAreaAbilitiesFor(state, catalog, holder)) {
            if (ability instanceof Ability.OffersEndOfBattleInstallationSwap offer) {
                return Optional.of(offer);
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.KEY_BW_270}: {@code owner}'s own currently-active, not-yet-depleted {@code
     * Ability.GrantsRecharge} whose {@code cardType} matches {@code slot} — the play-area
     * Technology card carrying it, if any (deterministic {@code Player.playAreaTechnologies}
     * index order breaks a tie, though no shipped data grants one player two Recharge cards of the
     * same slot at once). {@code alreadyDepleted} names the granting cards already credited with a
     * use this Action Phase ({@code Frame.ExecutionFrame#rechargeDepletedThisPhase}, read via
     * {@code engine.query.ExecutionTurnQuery#currentExecutionFrame}) — a card in that set reads as
     * no active grant at all, exactly like a second matching discard in the same phase.
     */
    public static Optional<CardId> activeRechargeGrant(
            GameState state, Catalog catalog, PlayerId owner, CombatCardSlot slot, PSet<CardId> alreadyDepleted) {
        Player controller = state.players().get(owner);
        for (CardId card : controller.playAreaTechnologies()) {
            if (alreadyDepleted.contains(card)) {
                continue;
            }
            if (catalog.cards().get(card) instanceof CardDef.TechnologyCard tech
                    && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect) {
                for (Ability ability : effect.abilities()) {
                    if (ability instanceof Ability.GrantsRecharge grant && grant.cardType() == slot) {
                        return Optional.of(card);
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.KEY_BG_080}: whether {@code unit}'s own printed unit type carries the Assist
     * keyword on its Faction Sheet ({@code UnitDef.assist}) — an owner-neutral, permanent catalog
     * fact, never granted, modified, or removed by a card, and known before {@code
     * BattleStep.ESTABLISH_SKIRMISHES} even opens since it needs no in-battle state at all.
     * {@code assist} never differs between a unit's base and {@code broodWarUnitOverlays()} entry
     * ({@code SET-BW-008}) — the base read is correct here.
     */
    public static boolean hasAssist(Catalog catalog, UnitId unit) {
        return catalog.units().get(unit.type()).assist();
    }

    /**
     * {@code CBT-BG-070}/{@code 090}: {@code controller}'s own units in the contested area that are
     * neither a front-line unit nor already assigned as a supporting unit — the pool {@code
     * Command.AssignSupport} draws from, and what {@code Command.ConfirmSupport} requires to be
     * empty. Needs no Assist-specific logic of its own: {@code RuleId.KEY_BG_090} ("when units with
     * Assist are present on both sides, both players assign supporting units") is a pure consequence
     * of {@link #unpairedUnits}'/{@link #arrangementComplete}'s own {@code KEY-BG-080} exclusion —
     * once that shrinks a side's own front-line-eligible count, this method already offers every one
     * of its remaining units as an unassigned support candidate, symmetrically for both sides, with
     * no code path here caring which side (or neither) has Assist at all.
     */
    public static List<UnitId> unassignedSupportCandidates(GameState state, Frame.BattleFrame frame, PlayerId controller) {
        Set<UnitId> frontLine = frontLineUnits(frame);
        Set<UnitId> supporting = supportingUnits(frame);
        return unitsInContestedArea(state, frame, controller).stream()
                .filter(id -> !frontLine.contains(id) && !supporting.contains(id))
                .toList();
    }

    /**
     * {@code CBT-BG-070}: every one of {@code controller}'s own units in the contested area
     * participates somehow. With no skirmish at all there is nothing to support, so nothing is
     * owed: a start-of-battle ability can destroy one side's last unit (a hero's forced destroy,
     * say) before skirmishes are established, and the battle then runs through its steps with no
     * skirmish to its outcome ({@code CBT-BG-030}), the other side's units left where they stand.
     */
    public static boolean supportAssignmentComplete(GameState state, Frame.BattleFrame frame, PlayerId controller) {
        return frame.skirmishes().isEmpty() || unassignedSupportCandidates(state, frame, controller).isEmpty();
    }

    /**
     * The skirmish index currently holding {@code unit} as a supporting unit, if any — what {@code
     * Command.UnassignSupport}'s own {@code decide} branch resolves before authoring {@code
     * Event.SupportUnassigned}.
     */
    public static Optional<Integer> skirmishIndexOfSupportingUnit(Frame.BattleFrame frame, UnitId unit) {
        List<Skirmish> skirmishes = new ArrayList<>(frame.skirmishes());
        for (int i = 0; i < skirmishes.size(); i++) {
            if (skirmishes.get(i).supportingUnits().contains(unit)) {
                return Optional.of(i);
            }
        }
        return Optional.empty();
    }

    /**
     * Where {@code unit} currently sits within one of {@code frame}'s skirmishes: which index, and
     * whether as the front-line unit ({@code frontLine() == true}) or a supporting one. {@code
     * MOD-BW-120}'s own "front-line or support units" pool ({@code
     * Command.UseDefensiveModule}) is built from this.
     */
    public record UnitPosition(int skirmishIndex, boolean frontLine) {
    }

    /**
     * {@code MOD-BW-120}: {@link #positionOf} for {@code unit}, or {@code Optional.empty()} if it
     * isn't currently paired as a front-line unit or assigned as a supporting one in any of {@code
     * frame}'s skirmishes (e.g. still unpaired/unassigned). Safe to call with a unit belonging to
     * either combatant — the caller is expected to have already confirmed {@code unit}'s own
     * controller (mirroring {@code decideAssignSupport}'s own owner check), since {@code
     * Skirmish.attackerUnit}/{@code defenderUnit} are always their own side's own unit by
     * construction ({@code UnitId} carries its owner).
     */
    public static Optional<UnitPosition> positionOf(Frame.BattleFrame frame, UnitId unit) {
        List<Skirmish> skirmishes = frame.skirmishes();
        for (int i = 0; i < skirmishes.size(); i++) {
            Skirmish skirmish = skirmishes.get(i);
            if (skirmish.attackerUnit().equals(unit) || skirmish.defenderUnit().equals(unit)) {
                return Optional.of(new UnitPosition(i, true));
            }
            if (skirmish.supportingUnits().contains(unit)) {
                return Optional.of(new UnitPosition(i, false));
            }
        }
        return Optional.empty();
    }

    /**
     * {@code CBT-BG-120}: whether {@code side}'s own card placement in the skirmish at {@code
     * skirmishIndex} already holds its mandatory standard card. (Adaptive Strategy) Two drawn
     * candidates count as that card too: one of them must be played there, so nothing else may.
     */
    public static boolean hasStandardCard(Frame.BattleFrame frame, BattleSide side, int skirmishIndex) {
        return frame.skirmishes().get(skirmishIndex).cardsOf(side).standard().isPresent()
                || frame.pendingAdaptiveDraw()
                        .filter(draw -> draw.side() == side && draw.skirmishIndex() == skirmishIndex).isPresent();
    }

    /**
     * {@code CBT-BG-120}: {@code side} has placed a standard card into every one of {@code
     * frame}'s skirmishes — the gate {@code Command.ConfirmCardPlacement} enforces.
     */
    public static boolean cardPlacementComplete(Frame.BattleFrame frame, BattleSide side) {
        for (Skirmish skirmish : frame.skirmishes()) {
            if (skirmish.cardsOf(side).standard().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code BTL-BG-130}/{@code RuleId.BTL_BG_230}: whether the skirmish at {@code skirmishIndex}
     * has already been fully resolved — primarily derived from its own now-emptied {@code
     * Skirmish.CardPlacement.standard} (both sides; {@code Event.SkirmishResolved} always clears
     * both together) rather than a second stored flag. Every skirmish still open in Step 7 is
     * guaranteed to hold a standard card on both sides when it first opens ({@code
     * BattleStep.PLACE_COMBAT_CARDS} never closes into Step 7 otherwise, {@code CBT-BG-120}), so an
     * empty standard slot unambiguously means "already resolved" — <em>except</em> for the one
     * genuine mid-resolution gap {@code RuleId.KEY_BG_050} Cancel opens: a canceled standard card
     * empties its slot before a replacement is placed, and if a same-skirmish Hallucination-style
     * exchange cancels <em>both</em> sides' standard cards at once, "both slots empty" alone would
     * misread that still-paused skirmish as resolved. {@code frame}'s own {@code resolvingSkirmish},
     * when it still targets {@code skirmishIndex}, is checked first and takes priority — the same
     * "ask the genuine stored cursor, not a derived proxy, whenever one exists" reasoning {@link
     * engine.state.PendingBattleDecision} itself gives.
     */
    public static boolean isSkirmishResolved(Frame.BattleFrame frame, int skirmishIndex) {
        if (frame.resolvingSkirmish().isPresent() && frame.resolvingSkirmish().get().skirmishIndex() == skirmishIndex) {
            return false;
        }
        Skirmish skirmish = frame.skirmishes().get(skirmishIndex);
        return skirmish.attackerCards().standard().isEmpty() && skirmish.defenderCards().standard().isEmpty();
    }

    /**
     * {@code BTL-BG-130}: the pool {@code Command.ResolveSkirmish} draws from — every index of
     * {@code frame.skirmishes()} not yet resolved, in ascending order.
     */
    public static List<Integer> unresolvedSkirmishIndices(Frame.BattleFrame frame) {
        List<Integer> unresolved = new ArrayList<>();
        for (int i = 0; i < frame.skirmishes().size(); i++) {
            if (!isSkirmishResolved(frame, i)) {
                unresolved.add(i);
            }
        }
        return unresolved;
    }

    /**
     * {@code RuleId.KEY_BW_240}: whether the Resolve Skirmishes step has reached the point where
     * triggered Collateral Damage is settled — every skirmish resolved and no skirmish resolution
     * still open. Per {@code docs/reference/Ambiguous_rules_HQ_revised.pdf}, Collateral Damage is
     * checked for and triggered only after <em>all</em> skirmishes are resolved.
     */
    public static boolean collateralDamageDue(Frame.BattleFrame frame) {
        return frame.step() == BattleStep.RESOLVE_SKIRMISHES && frame.pending().isEmpty()
                && unresolvedSkirmishIndices(frame).isEmpty();
    }

    /**
     * {@code RuleId.KEY_BW_240}/{@code RuleId.BTL_BG_220}: the {@code
     * Frame.BattleFrame.triggeredCollateralDamage} entry to settle next, or empty once none remain
     * or while {@link #collateralDamageDue} does not yet hold. All of these resolve "at the same
     * time during combat", so the attacker's entries come before the defender's; within one side,
     * accumulation order (the order the skirmishes resolved in).
     */
    public static Optional<TriggeredCollateralDamage> nextCollateralDamageEntry(Frame.BattleFrame frame) {
        if (!collateralDamageDue(frame)) {
            return Optional.empty();
        }
        for (BattleSide side : List.of(BattleSide.ATTACKER, BattleSide.DEFENDER)) {
            for (TriggeredCollateralDamage entry : frame.triggeredCollateralDamage()) {
                if (entry.side() == side) {
                    return Optional.of(entry);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.KEY_BG_190}/{@code RuleId.KEY_BG_200}: the {@code
     * Frame.BattleFrame.triggeredSplash} entry {@code Command.ChooseSplashCasualty}/the engine's own
     * auto-skip should resolve next, or empty once none remain — attacker-triggered entries before
     * defender-triggered ({@code KEY-BG-190}'s "the attacker resolves his first, then the
     * defender"), and, within either group, a ground-only or flying-only restriction before an
     * unrestricted ground/flying one ({@code KEY-BG-200}'s own literal ordering — narrower pools are
     * exhausted first so a later, less picky entry never wastes a casualty a more restricted one
     * needed). Ties keep {@code triggeredSplash}'s own accumulation order (a stable sort).
     */
    public static Optional<TriggeredSplash> nextSplashEntry(Catalog catalog, Frame.BattleFrame frame) {
        List<TriggeredSplash> remaining = new ArrayList<>(frame.triggeredSplash());
        if (remaining.isEmpty()) {
            return Optional.empty();
        }
        remaining.sort(Comparator
                .comparingInt((TriggeredSplash entry) -> entry.side() == BattleSide.ATTACKER ? 0 : 1)
                .thenComparingInt(entry -> restrictionRank(catalog, entry)));
        return Optional.of(remaining.get(0));
    }

    /** 0 for a type-restricted entry (ground-only/flying-only), 1 for an unrestricted (ground/flying) one — {@link #nextSplashEntry}'s own sort key. */
    private static int restrictionRank(Catalog catalog, TriggeredSplash entry) {
        if (entry instanceof TriggeredSplash.CardTriggered cardTriggered) {
            SplashRestriction restriction = splashAbilityOf(catalog, cardTriggered.card()).restriction();
            return restriction == SplashRestriction.GROUND_OR_FLYING ? 1 : 0;
        }
        return 1;
    }

    /**
     * {@code RuleId.KEY_BG_190}: the player who must choose and destroy one of his own surviving
     * units for {@code entry} — the side <em>opposing</em> {@code entry.side()} (the side whose own
     * ability triggered it).
     */
    public static PlayerId affectedPlayer(Frame.BattleFrame frame, TriggeredSplash entry) {
        return entry.side() == BattleSide.ATTACKER ? frame.defender() : frame.attacker();
    }

    /**
     * {@code RuleId.KEY_BG_190}: {@link #affectedPlayer}'s own units currently surviving in the
     * contested area that match {@code entry}'s own type restriction and eligible-target icon set
     * (unrestricted for {@link TriggeredSplash.ExtraCasualty} — Nuke's own printed text names
     * neither).
     */
    public static PSet<UnitId> splashCasualtyCandidates(
            GameState state, Catalog catalog, Frame.BattleFrame frame, TriggeredSplash entry) {
        SplashRestriction restriction = SplashRestriction.GROUND_OR_FLYING;
        UnitIconSet eligibleTargets = UnitIconSet.any();
        if (entry instanceof TriggeredSplash.CardTriggered cardTriggered) {
            Ability.Splash splash = splashAbilityOf(catalog, cardTriggered.card());
            restriction = splash.restriction();
            eligibleTargets = splash.eligibleTargets();
        }
        PSet<UnitId> result = HashTreePSet.empty();
        // type/matches never differ under broodWarUnitOverlays() (SET-BW-008).
        for (UnitId unit : unitsInContestedArea(state, affectedPlayer(frame, entry), frame.planet(), frame.areaIndex())) {
            // RuleId.HERO_BW_060: a hero is never chosen for splash — BattleDecider.autoTransitionSplash's
            // own empty-pool auto-skip already resolves the entry with no destruction once every
            // candidate is filtered out this way (HERO-BW-060's own "may not choose a hero unless
            // no other unit is present" second clause).
            if (UnitQuery.isHero(state.units().get(unit))) {
                continue;
            }
            UnitDef def = catalog.units().get(unit.type());
            // The live instance is never consulted (null): heroes are already excluded above (HERO-BW-060).
            if (restriction.matches(def.type()) && eligibleTargets.matches(def, null)) {
                result = result.plus(unit);
            }
        }
        return result;
    }

    /** {@code card}'s own single {@code Ability.Splash} — every splash-bearing card in the shipped data carries exactly one. */
    private static Ability.Splash splashAbilityOf(Catalog catalog, CardId card) {
        for (Ability ability : abilitiesOf(catalog, card)) {
            if (ability instanceof Ability.Splash splash) {
                return splash;
            }
        }
        throw new IllegalStateException("TriggeredSplash.CardTriggered names a card with no Ability.Splash: " + card);
    }

    /**
     * {@code RuleId.KEY_BG_120}/{@code RuleId.KEY_BG_210}: whether {@code card}
     * carries {@code Ability.ReturnsToTechnologyDeck} — a triggered splash card's own eventual fate
     * (Technology deck instead of discard pile) once resolved.
     */
    public static boolean hasReturnsToTechnologyDeck(Catalog catalog, CardId card) {
        for (Ability ability : abilitiesOf(catalog, card)) {
            if (ability instanceof Ability.ReturnsToTechnologyDeck) {
                return true;
            }
        }
        return false;
    }

    /** {@code card}'s own printed {@code Ability} list, standard or reinforcement alike. */
    private static PVector<Ability> abilitiesOf(Catalog catalog, CardId card) {
        return CombatCardQuery.abilitiesOf(catalog, card);
    }
}
