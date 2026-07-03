package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * A Resource card. {@code capacity} is the max number of workers assignable (CORE-BG-110);
 * {@code depletion} tracks its depletion state (CORE-BG-120..140); {@code permanent} marks a
 * permanent resource (CORE-BG-150); {@code workersAssigned} is the count of workers currently
 * placed on the card (RES-BG-050).
 *
 * <p>{@code area} is the gas/mineral area this card corresponds to (CORE-BG-100) and is
 * <b>nullable</b>: null for permanent resources, which are not tied to any area (CORE-BG-150,
 * RES-BG-060).
 *
 * <p>{@code owner} is the player who has claimed this card and is <b>nullable</b>: null when
 * the card is unclaimed.
 *
 * <p><b>Known gap (tracked for M12, see {@code implementation-plan.md} M12):</b> a Leadership/
 * Event card effect that grants an extra permanent resource will need a nullable provenance
 * field here (e.g. {@code grantedBy}) so the view projector can tell the frontend which physical
 * card a permanent resource's workers should render against. That link must live in state, not
 * be inferred by the client from event history.
 */
public record ResourceCard(
        ResourceCardId id,
        ResourceKind kind,
        int capacity,
        DepletionState depletion,
        AreaId area,
        PlayerId owner,
        boolean permanent,
        int workersAssigned) implements Serializable {

    public ResourceCard {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(depletion, "depletion");
    }
}
