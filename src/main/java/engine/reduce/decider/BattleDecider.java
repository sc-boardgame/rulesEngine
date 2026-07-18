package engine.reduce.decider;

import engine.catalog.Race;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.rng.Prng;
import engine.state.BattleStep;
import engine.state.Base;
import engine.state.CardId;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.Unit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The battle sequence ({@code BTL-BG-010}'s nine steps), M8.2's own Steps 1–3 (order-token
 * placement, the auto-skipped start-of-battle-abilities step, and the Combat-card draw), plus the
 * temporary short-circuit that closes the frame back out until M8.3 gives Step 4 real commands.
 * Mirrors {@code engine.reduce.decider.MobilizeDecider}'s house style; {@code MobilizeDecider}
 * calls {@link #battleInitEvents} from {@code decidePassMobilizeStep} the same way it called its
 * own now-deleted {@code battleStubEvents} helper before M8.2's reshape.
 */
final class BattleDecider {

    private BattleDecider() {
    }

    /**
     * {@code RuleId.MOB_BG_010}/{@code RuleId.MOB_BG_060} (whether a battle happens at all, and
     * against whom): the bracketed battle-init event sequence for {@code attacker}'s Mobilize
     * {@code order} on {@code planet}, or an empty list if Move Units never left him coexisting
     * with another player anywhere on it (docs/plans/m8-combat-core-plan.md's M8.2 sub-milestone).
     * When a battle does begin: {@link Event#OrderTokenPlacedInBattle} (Step 1, {@code
     * BTL-BG-020}), an auto-skip {@link Event#BattleStepAdvanced} into Step 2 and then Step 3, the
     * attacker's and defender's {@link Event#CombatCardsDrawn} (Step 3, {@code BTL-BG-040}/{@code
     * BTL-BG-330}), one more {@code BattleStepAdvanced} into Step 4, and then — since M8.3 hasn't
     * given Step 4 real commands yet — the temporary short-circuit: the placeholder outcome
     * (defender's units/base in the area destroyed) followed by {@link Event#BattleShortCircuited},
     * which pops the frame. Deleted wholesale at M8.6.
     */
    static List<Event> battleInitEvents(GameState state, OrderId order, PlayerId attacker, PlanetId planet) {
        Optional<Integer> engaged = ConstructionQuery.enemyEngagementArea(state, attacker, planet);
        if (engaged.isEmpty()) {
            return List.of();
        }
        int areaIndex = engaged.get();
        PlayerId defender = ConstructionQuery.otherControllerInArea(state, attacker, planet, areaIndex).orElseThrow();

        List<Event> events = new ArrayList<>();
        events.add(new Event.OrderTokenPlacedInBattle(order, planet, areaIndex, attacker, defender));
        events.add(new Event.BattleStepAdvanced(BattleStep.START_OF_BATTLE_ABILITIES));
        events.add(new Event.BattleStepAdvanced(BattleStep.DRAW_COMBAT_CARDS));

        Player attackerPlayer = state.players().get(attacker);
        DrawResult attackerDraw = drawCombatCards(state.rng(), attackerPlayer, 3);
        events.add(new Event.CombatCardsDrawn(
                attacker, attackerDraw.hand(), attackerDraw.drawPile(), attackerDraw.discardPile(),
                attackerDraw.rng()));

        Player defenderPlayer = state.players().get(defender);
        int defenderDrawCount = defenderPlayer.faction().race() == Race.PROTOSS ? 3 : 1;
        DrawResult defenderDraw = drawCombatCards(attackerDraw.rng(), defenderPlayer, defenderDrawCount);
        events.add(new Event.CombatCardsDrawn(
                defender, defenderDraw.hand(), defenderDraw.drawPile(), defenderDraw.discardPile(),
                defenderDraw.rng()));

        events.add(new Event.BattleStepAdvanced(BattleStep.ESTABLISH_SKIRMISHES));

        // M8.2's temporary short-circuit (docs/plans/m8-combat-core-plan.md's M8.2 sub-milestone):
        // Steps 4-9 aren't implemented yet, so the battle concludes immediately with the same
        // placeholder outcome the deleted M7.3 stub used, rather than leaving
        // BattleStep.ESTABLISH_SKIRMISHES open for commands that don't exist. Deleted at M8.6.
        for (Unit unit : state.units().values()) {
            if (unit.controller().equals(defender) && unit.planet().equals(planet) && unit.areaIndex() == areaIndex) {
                events.add(new Event.UnitDestroyed(defender, unit.id()));
            }
        }
        for (Base base : state.bases().values()) {
            if (base.id().owner().equals(defender) && base.planet().equals(planet) && base.areaIndex() == areaIndex) {
                events.add(new Event.BaseDestroyed(defender, base.id()));
            }
        }
        events.add(new Event.BattleShortCircuited(planet, areaIndex, attacker, defender));
        return events;
    }

    /** One player's Combat-card draw outcome: his post-draw hand, draw pile, discard pile, and the advanced {@link Rng}. */
    private record DrawResult(PSet<CardId> hand, PVector<CardId> drawPile, PSet<CardId> discardPile, Rng rng) {
    }

    /**
     * {@code RuleId.BTL_BG_040}/{@code RuleId.RCH_BG_080}: draws {@code count} cards off the top
     * of {@code player.combatCardDrawPile()} into his hand. {@code BTL-BG-040} draws from an
     * already-shuffled pile (last shuffled at {@code SET-BG-100}, or by an earlier reshuffle), so
     * this never shuffles the draw pile itself — only {@code RCH-BG-080}'s reshuffle-on-exhaustion
     * consumes {@code rng}, the instant the pile runs out mid-draw; {@code rng} comes back
     * unchanged whenever a reshuffle was never needed.
     */
    private static DrawResult drawCombatCards(Rng rng, Player player, int count) {
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> discardPile = new ArrayList<>(player.discardPile());
        List<CardId> hand = new ArrayList<>(player.hand());
        Rng current = rng;
        for (int i = 0; i < count; i++) {
            if (drawPile.isEmpty()) {
                Shuffled<CardId> reshuffled = shuffle(current, discardPile);
                drawPile = new ArrayList<>(reshuffled.items());
                discardPile = new ArrayList<>();
                current = reshuffled.next();
            }
            hand.add(drawPile.remove(0));
        }
        return new DrawResult(HashTreePSet.from(hand), TreePVector.from(drawPile), HashTreePSet.from(discardPile), current);
    }

    /** A shuffled copy of {@code items} plus the {@link Rng} advanced past every draw the shuffle consumed. */
    private record Shuffled<T>(List<T> items, Rng next) {
    }

    /** An in-place Fisher–Yates shuffle over a fresh copy of {@code items}, deterministic given {@code rng}. */
    private static <T> Shuffled<T> shuffle(Rng rng, List<T> items) {
        List<T> mutable = new ArrayList<>(items);
        Rng current = rng;
        for (int i = mutable.size() - 1; i > 0; i--) {
            Prng.IntDraw draw = Prng.nextInt(current, i + 1);
            current = draw.next();
            Collections.swap(mutable, i, draw.value());
        }
        return new Shuffled<>(mutable, current);
    }
}
