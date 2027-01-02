package engine.state;

import java.io.Serializable;
import java.util.Optional;

/**
 * Why a unit was destroyed, decided where the destruction is ({@code Event.UnitDestroyed.cause})
 * and kept for the rest of the battle in {@code Frame.BattleFrame.losses}, so a client can name the
 * reason without re-deriving any rule. Lives in {@code engine.state} because both {@code Event} and
 * the frame carry it.
 */
public sealed interface UnitLossCause extends Serializable {

    /**
     * {@code RuleId.BTL_BG_200}/{@code RuleId.GVF_BG_030}: {@code by}, the opposing front-line unit
     * of the skirmish at {@code skirmishIndex}, had at least as much final {@code attack} as the
     * victim's side had final {@code health}. {@code insteadOf} is {@code RuleId.GVF_BG_040}'s
     * case: the front-line unit {@code by} couldn't attack, for which this supporting unit died.
     */
    record SkirmishHit(int skirmishIndex, UnitId by, int attack, int health, Optional<UnitId> insteadOf)
            implements UnitLossCause {

        private Object writeReplace() {
            return new SerialProxy(skirmishIndex, by, attack, health, insteadOf.orElse(null));
        }

        private record SerialProxy(int skirmishIndex, UnitId by, int attack, int health, UnitId insteadOf)
                implements Serializable {
            private Object readResolve() {
                return new SkirmishHit(skirmishIndex, by, attack, health, Optional.ofNullable(insteadOf));
            }
        }
    }

    /**
     * {@code RuleId.KEY_BG_140}: splash damage of {@code by}. {@code card} is empty for the extra
     * casualties of Nuke, which {@link TriggeredSplash.ExtraCasualty} doesn't tie to a card.
     */
    record SplashDamage(PlayerId by, Optional<CardId> card) implements UnitLossCause {

        private Object writeReplace() {
            return new SerialProxy(by, card.orElse(null));
        }

        private record SerialProxy(PlayerId by, CardId card) implements Serializable {
            private Object readResolve() {
                return new SplashDamage(by, Optional.ofNullable(card));
            }
        }
    }

    /**
     * The text of something of {@code by}'s: the Combat or Technology card {@code card}, else what
     * is printed for the hero or unit {@code unit}, else (both empty) another card or a scenario rule
     * in play. {@code by} is the victim's own controller when it cost him the unit (Scourge,
     * Sacrifice, Consume).
     */
    record CardEffect(PlayerId by, Optional<CardId> card, Optional<UnitId> unit) implements UnitLossCause {

        private Object writeReplace() {
            return new SerialProxy(by, card.orElse(null), unit.orElse(null));
        }

        private record SerialProxy(PlayerId by, CardId card, UnitId unit) implements Serializable {
            private Object readResolve() {
                return new CardEffect(by, Optional.ofNullable(card), Optional.ofNullable(unit));
            }
        }
    }

    /** {@code RuleId.BTL_BG_310}: the unit had to leave its area and couldn't, for {@code obstacle}. */
    record CouldNotLeave(Obstacle obstacle) implements UnitLossCause {
    }

    /** What kept a unit from leaving, see {@link CouldNotLeave}. */
    enum Obstacle {
        /** No area to go to at all. */
        NO_AREA,
        /** The destination is at its unit limit ({@code RuleId.UNIT_BG_010}). */
        AREA_FULL,
        /** The destination admits only ground or only flying units ({@code RuleId.UNIT_BW_015}). */
        AREA_RESTRICTED
    }

    /** {@code RuleId.BTL_BG_260}: one unit too many for the area's unit limit once the battle was won. */
    record OverUnitLimit() implements UnitLossCause {
    }

    /** {@code RuleId.UNIT_BG_070}/{@code RuleId.UNIT_BG_090}: its owner's own choice, or given up for units he gains. */
    record GivenUp(boolean forNewUnits) implements UnitLossCause {
    }
}
