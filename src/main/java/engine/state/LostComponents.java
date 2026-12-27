package engine.state;

import java.io.Serializable;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;

/**
 * A player's own pieces that left the game for good. {@code specialOrders} counts gold order tokens
 * given up under Disposable Special Orders ({@code RuleId.VAR_BW_170}). {@code bases} counts his
 * bases destroyed so far: a plain tally kept in every game, which only Survival ({@code
 * RuleId.VAR_BW_200}, "a destroyed base is removed from the game") ever reads.
 */
public record LostComponents(PMap<OrderType, Integer> specialOrders, int bases) implements Serializable {

    public static final LostComponents NONE = new LostComponents(HashTreePMap.empty(), 0);

    /** One more gold token of {@code type} gone. */
    public LostComponents withSpecialOrderLost(OrderType type) {
        return new LostComponents(specialOrders.plus(type, specialOrders.getOrDefault(type, 0) + 1), bases);
    }

    /** One more base gone. */
    public LostComponents withBaseLost() {
        return new LostComponents(specialOrders, bases + 1);
    }
}
