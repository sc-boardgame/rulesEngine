package engine.command;

import engine.catalog.ResourceType;
import engine.state.ResourceCardId;
import java.io.Serializable;
import java.util.Map;

/**
 * A resource payment offered by a command or {@link EventCardResolution}: {@code workers} is the
 * ordinary worker-to-Resource-card assignment ({@code RuleId.RES_BG_020}); {@code tokens} is how
 * many mineral/gas resource tokens to discard alongside it, each shaving one resource of the
 * matching type off the cost before the remainder is paid by {@code workers}
 * ({@code RuleId.RES_BW_105}). {@code engine.query.ResourcePaymentQuery}/{@code
 * engine.reduce.applier.ResourcePaymentApplier} are the only readers/appliers of either half.
 */
public record Payment(Map<ResourceCardId, Integer> workers, Map<ResourceType, Integer> tokens)
        implements Serializable {

    /** {@code tokens} empty — the base-game shape every payment used before {@code RuleId.RES_BW_105}. */
    public Payment(Map<ResourceCardId, Integer> workers) {
        this(workers, Map.of());
    }
}
