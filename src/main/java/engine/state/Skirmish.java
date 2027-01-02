package engine.state;

import java.io.Serializable;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;

/**
 * {@code CBT-BG-040}: one attacking unit paired against one defending unit — a battle's
 * atomic engagement. Held as a plain record inside {@code Frame.BattleFrame.skirmishes},
 * addressed by index rather than given its own id: a skirmish is created and destroyed within one
 * battle and has no printed physical component, so it could not earn an id without violating
 * docs/architecture.md §4 principle 2 ("no monotonic counter mints a new id at runtime").
 *
 * <p>{@code supportingUnits} ({@code CBT-BG-080}…{@code 100}): the supporting units — either
 * side's, both controllers included in one flat set rather than split by side, since the only
 * rule that ever cares which side a supporting unit belongs to is {@code CBT-BG-080}'s "the
 * <em>friendly</em> front-line unit", answerable at read time by comparing a supporting unit's
 * own controller to {@link #attackerUnit}/{@link #defenderUnit}'s — and the only exception to
 * "normally only one side has any" is Assist ({@code KEY-BG-*}), which needs exactly this unsplit
 * shape to represent both sides supporting the same skirmish at once. Empty by default (the shape
 * every {@code Command.PairSkirmish}-produced {@code Skirmish} starts in).
 *
 * <p>{@code attackerCards}/{@code defenderCards} ({@code BTL-BG-070}…{@code 120}): Step 6's
 * face-down card state, split by side — unlike {@code supportingUnits}, {@code CBT-BG-120}'s
 * "exactly one standard card" and {@code CBT-BG-130}'s "at most one reinforcement" are each side's
 * own independent obligation (every skirmish has both an attacker and a defender front-line unit,
 * so both sides always owe their own card set to the very same skirmish), so there is no shared
 * pool to answer "which side" the way {@code supportingUnits} can. See {@link CardPlacement}.
 *
 * <p>{@code splashTriggeredBy} ({@code KEY-BG-150}/{@code KEY-BG-220}): which sides have
 * destroyed — or, per {@code KEY-BG-220}, attempted to destroy via a cloaked unit's own
 * withdraw-or-stay decision — at least one opposing unit during this skirmish's own Destroy Units
 * step. A genuine stored fact, not a derived one: a cloak-withdrawn victim leaves no
 * other footprint in {@code GameState} distinguishing "was targeted for destruction" from "was
 * never targeted at all". Read once, at the skirmish's own end-of-Destroy-Units-step evaluation
 * ({@code engine.reduce.decider.BattleDecider}), to decide whether each side's own {@code
 * Ability.Splash} cards trigger; stale afterward (never read again once the skirmish resolves).
 *
 * <p>{@code cardsRevealed} ({@code RuleId.BTL_BG_150}, D5): whether this skirmish's placed cards
 * have flipped face-up yet, folded {@code true} by {@code Event.SkirmishCardsRevealed}/{@code
 * Event.CombatCardsFlipped} and never cleared once set. A genuine stored fact, not a derived one:
 * once cards are public, no other field says so, and the pipeline can go on to park on any of
 * several different Step-7 barriers after the flip (a target choice, a cloak withdrawal, an
 * ability pause) &mdash; "some barrier is open" and "cards are already public" are independent
 * facts. {@code engine.view.PlayerView.withoutHiddenBattleCards} reads this directly rather than
 * inferring publicity from which barrier happens to be open.
 *
 * <p>{@code revealedFinalHealth} ({@code RuleId.BTL_BG_180}; BW11, Heroic Strategy): each side's
 * front-line final health value as frozen at reveal, folded verbatim from {@code
 * Event.SkirmishCardsRevealed} — empty until then. A genuine stored fact for the same reason as
 * {@code cardsRevealed}: the pipeline can park on a post-reveal barrier and resume in a later
 * command, by which point a destroyed front line is gone from {@code GameState.units} and its
 * value can no longer be recomputed. Read by {@code GainCondition.ExceedsOpposingHealthBy} at the
 * end-of-Destroy-Units Collateral Damage check. Final health is public once cards are revealed,
 * so {@code engine.view.PlayerView} carries it untouched. {@code revealedFinalAttack} ({@code
 * RuleId.BTL_BG_160}) is its counterpart, kept so that a unit destroyed in a later command still
 * names the values that decided it ({@link UnitLossCause.SkirmishHit}).
 *
 * <p>{@code eligibleReinforcements} ({@code RuleId.BTL_BG_110}/{@code RuleId.BTL_BG_190}): the
 * sides whose reinforcement card passed its eligibility check at the reveal. Its ability stays in
 * effect from then on, even once the unit that matched it is gone. Empty until then.
 */
public record Skirmish(
        UnitId attackerUnit,
        UnitId defenderUnit,
        PSet<UnitId> supportingUnits,
        CardPlacement attackerCards,
        CardPlacement defenderCards,
        PSet<BattleSide> splashTriggeredBy,
        boolean cardsRevealed,
        PMap<BattleSide, Integer> revealedFinalHealth,
        PMap<BattleSide, Integer> revealedFinalAttack,
        PSet<BattleSide> eligibleReinforcements
) implements Serializable {

    /** Both revealed values empty — every shape built before {@code Event.SkirmishCardsRevealed} folds. */
    public Skirmish(
            UnitId attackerUnit, UnitId defenderUnit, PSet<UnitId> supportingUnits, CardPlacement attackerCards,
            CardPlacement defenderCards, PSet<BattleSide> splashTriggeredBy, boolean cardsRevealed) {
        this(attackerUnit, defenderUnit, supportingUnits, attackerCards, defenderCards, splashTriggeredBy,
                cardsRevealed, HashTreePMap.empty(), HashTreePMap.empty(), HashTreePSet.empty());
    }

    /** {@code supportingUnits} empty, both sides' card placement empty, {@code splashTriggeredBy} empty — the shape every freshly-paired {@code Skirmish} starts in. */
    public Skirmish(UnitId attackerUnit, UnitId defenderUnit) {
        this(attackerUnit, defenderUnit, HashTreePSet.empty(), CardPlacement.empty(), CardPlacement.empty(),
                HashTreePSet.empty(), false);
    }

    /** Both sides' card placement empty, {@code splashTriggeredBy} empty — the shape every {@code Command.AssignSupport}/{@code UnassignSupport} fold uses, before Step 6 opens. */
    public Skirmish(UnitId attackerUnit, UnitId defenderUnit, PSet<UnitId> supportingUnits) {
        this(attackerUnit, defenderUnit, supportingUnits, CardPlacement.empty(), CardPlacement.empty(),
                HashTreePSet.empty(), false);
    }

    /**
     * {@code splashTriggeredBy} starts empty — Step 6/7's own card-placement folds, before any
     * Destroy Units step has run for this skirmish.
     */
    public Skirmish(
            UnitId attackerUnit, UnitId defenderUnit, PSet<UnitId> supportingUnits, CardPlacement attackerCards,
            CardPlacement defenderCards) {
        this(attackerUnit, defenderUnit, supportingUnits, attackerCards, defenderCards, HashTreePSet.empty(), false);
    }

    /**
     * {@code cardsRevealed} defaults {@code false}: every caller of this arity builds or updates a
     * skirmish strictly before {@code SkirmishPipeline.Stage#REVEAL} runs (Step 5/6 arrangement, a
     * Cancel replacement's own local view at {@code Stage#AWAIT_CANCEL_REPLACEMENTS}, or a
     * redaction rebuild of a still-hidden skirmish), so the cards genuinely aren't public yet.
     */
    public Skirmish(
            UnitId attackerUnit, UnitId defenderUnit, PSet<UnitId> supportingUnits, CardPlacement attackerCards,
            CardPlacement defenderCards, PSet<BattleSide> splashTriggeredBy) {
        this(attackerUnit, defenderUnit, supportingUnits, attackerCards, defenderCards, splashTriggeredBy, false);
    }

    /** {@code side == BattleSide.ATTACKER ? attackerCards : defenderCards} — the one card-placement read every Step 6 rule needs. */
    public CardPlacement cardsOf(BattleSide side) {
        return side == BattleSide.ATTACKER ? attackerCards : defenderCards;
    }

    /**
     * Whom the card in {@code slot} of {@code side} belongs to. {@code controller} plays for {@code
     * side}; a card from the deck is the front-line unit's owner's, which differs while the unit is
     * mind-controlled ({@code RuleId.KEY_BW_260}).
     */
    public PlayerId cardOwner(BattleSide side, CombatCardSlot slot, PlayerId controller) {
        boolean fromDeck = slot == CombatCardSlot.STANDARD && cardsOf(side).standardFromDeck();
        return fromDeck ? (side == BattleSide.ATTACKER ? attackerUnit : defenderUnit).owner() : controller;
    }

    /** {@code this} with {@code cardsRevealed} replaced — every other field carried over verbatim. */
    public Skirmish withCardsRevealed(boolean cardsRevealed) {
        return new Skirmish(
                attackerUnit, defenderUnit, supportingUnits, attackerCards, defenderCards, splashTriggeredBy,
                cardsRevealed, revealedFinalHealth, revealedFinalAttack, eligibleReinforcements);
    }

    /** {@code this} with everything fixed at the reveal replaced — every other field carried over verbatim. */
    public Skirmish withRevealedValues(
            PMap<BattleSide, Integer> revealedFinalHealth, PMap<BattleSide, Integer> revealedFinalAttack,
            PSet<BattleSide> eligibleReinforcements) {
        return new Skirmish(
                attackerUnit, defenderUnit, supportingUnits, attackerCards, defenderCards, splashTriggeredBy,
                cardsRevealed, revealedFinalHealth, revealedFinalAttack, eligibleReinforcements);
    }

    /**
     * One side's own Step 6 face-down card state. {@code standard} is {@code CBT-BG-120}'s
     * mandatory base card, present once placed from hand ({@code Command.PlaceStandardCard}) or
     * drawn from the deck ({@code Command.PlaceCombatCardFromDeck}, {@code BTL-BG-080}). {@code
     * reinforcement} is {@code CBT-BG-130}'s optional second card, always placed from hand ({@code
     * Command.PlaceReinforcementCard}) — {@code BTL-BG-080} never lets a deck-played card serve as
     * a reinforcement, only as the mandatory standard. {@code standardFromDeck} records whether
     * {@code standard} came from the deck rather than hand — the one fact {@code
     * Command.PlaceReinforcementCard} (rejecting a reinforcement alongside a deck-played standard)
     * and {@code Command.UnplaceCombatCard} (returning a deck-played standard to the deck instead
     * of the hand) both need, since an installed {@code
     * standard} is otherwise indistinguishable from a hand-played one. {@code faceUp}: whether
     * this side must place its Combat cards face-up in this skirmish — Advanced Reconnaissance's
     * whole-battle grant or Parasite's own per-skirmish one (see {@code
     * engine.reduce.decider.SkirmishArrangementDecider.mustPlayFaceUp}). A genuine persisted fact, not a
     * derived one: unlike {@code standardFromDeck}, it can't be recomputed from state alone once a
     * battle has moved on (Advanced Reconnaissance's own play-area card may already be discarded,
     * and Parasite's own Queen unit may have since died), so it must be installed by {@code apply}
     * the moment each placement event carries it. Carried through {@code
     * engine.view.EventRedactor}/{@code PlayerView} untouched — face-up-ness is itself never a
     * hidden fact, only the card identity is.
     */
    public record CardPlacement(
            Optional<CardId> standard, Optional<CardId> reinforcement, boolean standardFromDeck, boolean faceUp)
            implements Serializable {

        /** Convenience overload: ordinary, not forced face-up. */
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
