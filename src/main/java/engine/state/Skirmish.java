package engine.state;

import java.io.Serializable;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * {@code CBT-BG-040}: one attacking unit paired against one defending unit — a battle's
 * atomic engagement. Held as a plain record inside {@code Frame.BattleFrame.skirmishes},
 * addressed by index rather than given its own id: a skirmish is created and destroyed within one
 * battle and has no printed physical component, so it could not earn an id without violating
 * docs/architecture.md §4 principle 2 ("no monotonic counter mints a new id at runtime").
 *
 * <p>{@code supportingUnits} (M8.3, {@code CBT-BG-080}…{@code 100}): the supporting units —
 * either side's, both controllers included in one flat set rather than split by side, since the
 * only rule that ever cares which side a supporting unit belongs to is {@code CBT-BG-080}'s "the
 * <em>friendly</em> front-line unit", answerable at read time by comparing a supporting unit's
 * own controller to {@link #attackerUnit}/{@link #defenderUnit}'s — and the only exception to
 * "normally only one side has any" is Assist (M9's {@code KEY-BG-*}), which needs exactly this
 * unsplit shape to represent both sides supporting the same skirmish at once. Empty by default
 * (the shape every {@code Command.PairSkirmish}-produced {@code Skirmish} starts in).
 *
 * <p>{@code attackerCards}/{@code defenderCards} (M8.4, {@code BTL-BG-070}…{@code 120}): Step 6's
 * face-down card state, split by side — unlike {@code supportingUnits}, {@code CBT-BG-120}'s
 * "exactly one standard card" and {@code CBT-BG-130}'s "at most one reinforcement" are each side's
 * own independent obligation (every skirmish has both an attacker and a defender front-line unit,
 * so both sides always owe their own card set to the very same skirmish), so there is no shared
 * pool to answer "which side" the way {@code supportingUnits} can. See {@link CardPlacement}.
 *
 * <p>{@code splashTriggeredBy} (M9.7, {@code KEY-BG-150}/{@code KEY-BG-220}): which sides have
 * destroyed — or, per {@code KEY-BG-220}, attempted to destroy via a cloaked unit's own
 * withdraw-or-stay decision — at least one opposing unit during this skirmish's own Destroy Units
 * step. A genuine stored fact, not a derived one: a cloak-withdrawn (or declined) victim leaves no
 * other footprint in {@code GameState} distinguishing "was targeted for destruction" from "was
 * never targeted at all", the same class of gap {@code PendingBattleDecision.SkirmishResolution.
 * awaitingCloakWithdrawal}'s own Javadoc argues for. Read once, at the skirmish's own
 * end-of-Destroy-Units-step evaluation
 * ({@code engine.reduce.decider.BattleDecider}), to decide whether each side's own {@code
 * Ability.Splash} cards trigger; stale afterward (never read again once the skirmish resolves).
 */
public record Skirmish(
        UnitId attackerUnit,
        UnitId defenderUnit,
        PSet<UnitId> supportingUnits,
        CardPlacement attackerCards,
        CardPlacement defenderCards,
        PSet<BattleSide> splashTriggeredBy
) implements Serializable {

    /** {@code supportingUnits} empty, both sides' card placement empty, {@code splashTriggeredBy} empty — the shape every freshly-paired {@code Skirmish} starts in. */
    public Skirmish(UnitId attackerUnit, UnitId defenderUnit) {
        this(attackerUnit, defenderUnit, HashTreePSet.empty(), CardPlacement.empty(), CardPlacement.empty(),
                HashTreePSet.empty());
    }

    /** Both sides' card placement empty, {@code splashTriggeredBy} empty — the shape every {@code Command.AssignSupport}/{@code UnassignSupport} fold uses (M8.3, before Step 6 opens). */
    public Skirmish(UnitId attackerUnit, UnitId defenderUnit, PSet<UnitId> supportingUnits) {
        this(attackerUnit, defenderUnit, supportingUnits, CardPlacement.empty(), CardPlacement.empty(),
                HashTreePSet.empty());
    }

    /**
     * {@code splashTriggeredBy} empty — the shape every pre-M9.7 5-arg call site used (Step 6/7's
     * own card-placement folds, before any Destroy Units step has run for this skirmish).
     */
    public Skirmish(
            UnitId attackerUnit, UnitId defenderUnit, PSet<UnitId> supportingUnits, CardPlacement attackerCards,
            CardPlacement defenderCards) {
        this(attackerUnit, defenderUnit, supportingUnits, attackerCards, defenderCards, HashTreePSet.empty());
    }

    /** {@code side == BattleSide.ATTACKER ? attackerCards : defenderCards} — the one card-placement read every Step 6 rule needs. */
    public CardPlacement cardsOf(BattleSide side) {
        return side == BattleSide.ATTACKER ? attackerCards : defenderCards;
    }

    /**
     * One side's own Step 6 face-down card state (M8.4). {@code standard} is {@code
     * CBT-BG-120}'s mandatory base card, present once placed from hand ({@code
     * Command.PlaceStandardCard}) or drawn from the deck ({@code Command.PlaceCombatCardFromDeck},
     * {@code BTL-BG-080}). {@code reinforcement} is {@code CBT-BG-130}'s optional second card,
     * always placed from hand ({@code Command.PlaceReinforcementCard}) — {@code BTL-BG-080} never
     * lets a deck-played card serve as a reinforcement, only as the mandatory standard. {@code
     * standardFromDeck} records whether {@code standard} came from the deck rather than hand — the
     * one fact {@code Command.PlaceReinforcementCard} (rejecting a reinforcement alongside a
     * deck-played standard) and {@code Command.UnplaceCombatCard} (rejecting an attempt to pull a
     * deck-played standard back out, Decision 11's "committed the moment it's drawn") both need,
     * since an installed {@code standard} is otherwise indistinguishable from a hand-played one.
     * {@code faceUp} (post-M11.6 gap-fix): whether this side must place its Combat cards face-up in
     * this skirmish — Advanced Reconnaissance's whole-battle grant or Parasite's own per-skirmish
     * one (see {@code engine.reduce.decider.BattleDecider.mustPlayFaceUp}). A genuine persisted
     * fact, not a derived one: unlike {@code standardFromDeck}, it can't be recomputed from state
     * alone once a battle has moved on (Advanced Reconnaissance's own play-area card may already be
     * discarded, and Parasite's own Queen unit may have since died), so it must be installed by
     * {@code apply} the moment each placement event carries it, the same "apply installs what the
     * event already carries" treatment every other event-sourced fact gets. Carried through
     * {@code engine.view.EventRedactor}/{@code PlayerView} untouched — face-up-ness is itself never
     * a hidden fact, only the card identity is.
     */
    public record CardPlacement(
            Optional<CardId> standard, Optional<CardId> reinforcement, boolean standardFromDeck, boolean faceUp)
            implements Serializable {

        /** Ordinary, not forced face-up — the shape every pre-M11.6-gap-fix call site used. */
        public CardPlacement(Optional<CardId> standard, Optional<CardId> reinforcement, boolean standardFromDeck) {
            this(standard, reinforcement, standardFromDeck, false);
        }

        /** Empty {@code standard}/{@code reinforcement}, {@code standardFromDeck}/{@code faceUp} false — the shape every skirmish's own card placement starts in. */
        public static CardPlacement empty() {
            return new CardPlacement(Optional.empty(), Optional.empty(), false, false);
        }

        private Object writeReplace() {
            return new SerialProxy(standard.orElse(null), reinforcement.orElse(null), standardFromDeck, faceUp);
        }

        private record SerialProxy(CardId standard, CardId reinforcement, boolean standardFromDeck, boolean faceUp)
                implements Serializable {
            private Object readResolve() {
                return new CardPlacement(
                        Optional.ofNullable(standard), Optional.ofNullable(reinforcement), standardFromDeck, faceUp);
            }
        }
    }
}
