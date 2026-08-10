package engine.effect;

import engine.catalog.Ability;
import java.util.ArrayList;
import java.util.List;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Classifies which {@link HookPoint} an {@link Ability} fires at, and filters a context's active
 * abilities down to the ones a given point cares about. {@link Ability} is plain data, so {@code
 * engine.catalog} never depends on {@code engine.effect} — the dependency runs the other way.
 * The exhaustive {@code switch} means a new {@link Ability} variant fails the build here until
 * this registry says where it fires.
 *
 * <p>{@code RuleId.KEY_BG_010}: an ability's effect lasts only until the end of the current
 * skirmish. Nothing here stores an ability list across calls — every method is a pure function of
 * the {@code abilities} its caller supplies.
 */
public final class HookRegistry {

    private HookRegistry() {
    }

    /** Which {@link HookPoint} {@code ability} fires at. */
    public static HookPoint pointOf(Ability ability) {
        return switch (ability) {
            case Ability.Gain g -> HookPoint.COMPUTE_VALUES;
            case Ability.Cancel c -> HookPoint.ON_CARDS_REVEALED;
            case Ability.Scourge s -> HookPoint.END_OF_DESTROY_UNITS;
            case Ability.SpawnBroodling s -> HookPoint.END_OF_DESTROY_UNITS;
            case Ability.GrantsCloaking g -> HookPoint.GRANT_KEYWORD;
            case Ability.GrantsDetector g -> HookPoint.GRANT_KEYWORD;
            case Ability.StripsOpposingCapability s -> HookPoint.MODIFY_CAPABILITIES;
            case Ability.StripsGroundCapabilityExcept s -> HookPoint.MODIFY_CAPABILITIES;
            case Ability.NullifiesOpposingSupport s -> HookPoint.MODIFY_SUPPORT;
            case Ability.SetsBothAttackToZero s -> HookPoint.COMPUTE_VALUES;
            case Ability.SetsOpposingAttackToZeroIfUnsupported s -> HookPoint.COMPUTE_VALUES;
            case Ability.ReturnsToTechnologyDeck r -> HookPoint.ON_CARD_DISCARDED;
            case Ability.GrantsBattleWideDetectorForCost g -> HookPoint.START_OF_BATTLE;
            case Ability.GrantsBattleWideDetectorForCardReturn g -> HookPoint.START_OF_BATTLE;
            case Ability.DestroyForCombatCards d -> HookPoint.START_OF_BATTLE;
            case Ability.GrantsCloakingIfSupportingUnitPresent g -> HookPoint.GRANT_KEYWORD;
            case Ability.GrantsDetectorIfUnitPresent g -> HookPoint.GRANT_KEYWORD;
            case Ability.GrantsDetectorIfOwnBaseInArea g -> HookPoint.GRANT_KEYWORD;
            case Ability.RecallsOneUnit r -> HookPoint.AFTER_MOBILIZE_MOVE;
            case Ability.Splash s -> HookPoint.ON_UNIT_DESTROYED;
            case Ability.NukeExtraCasualties n -> HookPoint.END_OF_DESTROY_UNITS;
            case Ability.GrantsBattleWideBonus g -> HookPoint.COMPUTE_VALUES;
            case Ability.ForcesOpponentCardsFirstFaceUp f -> HookPoint.CARD_PLAY_CONSTRAINTS;
            case Ability.ForcesOpponentCardsFaceUpIfUnitPresent f -> HookPoint.CARD_PLAY_CONSTRAINTS;
            case Ability.CancelsBattleBeforeCombatCardsDrawn c -> HookPoint.START_OF_BATTLE;
            case Ability.MovesWorkerToUnavailablePool m -> HookPoint.END_OF_DESTROY_UNITS;
            case Ability.Sacrifice s -> HookPoint.END_OF_DESTROY_UNITS;
            case Ability.GrantsCollateralDamage g -> HookPoint.END_OF_DESTROY_UNITS;
            case Ability.MindControlsOpponentFrontLine m -> HookPoint.END_OF_DESTROY_UNITS;
            case Ability.GrantsRecharge g -> HookPoint.ON_CARD_DISCARDED;
            case Ability.IncreasesCombatCardHandLimit i -> HookPoint.MODIFIES_COMBAT_CARD_HAND_LIMIT;
            case Ability.ForcesOpponentToDestroyMatchingUnit f -> switch (f.timing()) {
                case START_OF_BATTLE -> HookPoint.START_OF_BATTLE;
                case ON_CARDS_REVEALED -> HookPoint.ON_CARDS_REVEALED;
                case END_OF_DESTROY_UNITS -> HookPoint.END_OF_DESTROY_UNITS;
            };
            case Ability.GrantsAntiAircraftDefensesIfOwnBaseInArea g -> HookPoint.COMPUTE_VALUES;
            case Ability.SuppressesOpposingAntiAircraftDefenses s -> HookPoint.COMPUTE_VALUES;
            case Ability.DrawsCombatCardsIfUnitPresent d -> HookPoint.START_OF_BATTLE;
            case Ability.IncreasesAttackerUnitLimitBonus i -> HookPoint.MODIFIES_ATTACKER_UNIT_LIMIT;
            case Ability.BlocksOpposingMobilizeIntoOwnUnitAreas b -> HookPoint.ORDER_REVEAL_REACTION;
            case Ability.OffersEndOfBattleInstallationSwap o -> HookPoint.INSTALLATION_SWAP_OFFER;
            case Ability.ExtendsCombatCardMatching e -> HookPoint.MODIFIES_COMBAT_CARD_MATCHING;
            case Ability.UsesMajorCombatCardValues u -> HookPoint.MODIFIES_COMBAT_CARD_MATCHING;
            case Ability.OnDestructionDestroyEnemyOnPlanet o -> HookPoint.HERO_ON_DESTRUCTION;
        };
    }

    /** The subsequence of {@code abilities} that fire at {@code point}, in their original order. */
    public static PVector<Ability> at(HookPoint point, PVector<Ability> abilities) {
        List<Ability> matched = new ArrayList<>();
        for (Ability ability : abilities) {
            if (pointOf(ability) == point) {
                matched.add(ability);
            }
        }
        return TreePVector.from(matched);
    }
}
