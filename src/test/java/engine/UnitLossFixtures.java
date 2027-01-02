package engine;

import engine.state.BattleSide;
import engine.state.CardId;
import engine.state.PlayerId;
import engine.state.Skirmish;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/** Short forms of {@link UnitLossCause}, and of a skirmish whose values are already revealed. */
public final class UnitLossFixtures {

    private UnitLossFixtures() {
    }

    /** Lost in skirmish 0 to {@code by}'s {@code attack}. */
    public static UnitLossCause hit(UnitId by, int attack, int health) {
        return new UnitLossCause.SkirmishHit(0, by, attack, health, Optional.empty());
    }

    /** Lost in skirmish 0 in place of {@code frontLine}, which {@code by} couldn't attack. */
    public static UnitLossCause hitInsteadOf(UnitId frontLine, UnitId by, int attack, int health) {
        return new UnitLossCause.SkirmishHit(0, by, attack, health, Optional.of(frontLine));
    }

    public static UnitLossCause splash(PlayerId by, int card) {
        return new UnitLossCause.SplashDamage(by, Optional.of(new CardId(card)));
    }

    public static UnitLossCause cardEffect(PlayerId by, int card) {
        return new UnitLossCause.CardEffect(by, Optional.of(new CardId(card)), Optional.empty());
    }

    public static UnitLossCause unitEffect(PlayerId by, UnitId unit) {
        return new UnitLossCause.CardEffect(by, Optional.empty(), Optional.of(unit));
    }

    /** Another card in play than a Combat or Technology card. */
    public static UnitLossCause otherEffect(PlayerId by) {
        return new UnitLossCause.CardEffect(by, Optional.empty(), Optional.empty());
    }

    public static UnitLossCause couldNotLeave(UnitLossCause.Obstacle obstacle) {
        return new UnitLossCause.CouldNotLeave(obstacle);
    }

    public static UnitLossCause overUnitLimit() {
        return new UnitLossCause.OverUnitLimit();
    }

    public static UnitLossCause givenUp(boolean forNewUnits) {
        return new UnitLossCause.GivenUp(forNewUnits);
    }

    /** Every placed reinforcement card counts as eligible. */
    public static Skirmish withRevealedValues(
            Skirmish skirmish, int attackerAttack, int attackerHealth, int defenderAttack, int defenderHealth) {
        PSet<BattleSide> eligible = HashTreePSet.empty();
        for (BattleSide side : BattleSide.values()) {
            if (skirmish.cardsOf(side).reinforcement().isPresent()) {
                eligible = eligible.plus(side);
            }
        }
        return skirmish.withRevealedValues(
                HashTreePMap.<BattleSide, Integer>empty()
                        .plus(BattleSide.ATTACKER, attackerHealth).plus(BattleSide.DEFENDER, defenderHealth),
                HashTreePMap.<BattleSide, Integer>empty()
                        .plus(BattleSide.ATTACKER, attackerAttack).plus(BattleSide.DEFENDER, defenderAttack),
                eligible);
    }
}
