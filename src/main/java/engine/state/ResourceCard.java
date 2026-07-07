package engine.state;

import java.io.Serializable;
import java.util.Optional;

/**
 * A gas or mineral area's Resource card (docs/architecture.md §4 "Resource Card"; {@code CORE-BG-100}).
 * Only area-tied Resource cards get a {@code GameState} entry — permanent resources need none
 * (see {@link ResourceCardId.PermanentResourceId}).
 *
 * <p>{@code java.util.Optional} does not itself implement {@code Serializable}, so this record
 * substitutes a serializable proxy on the wire (the standard serialization-proxy pattern) rather
 * than weakening the public {@code Optional<PlayerId>} accessor type docs/architecture.md specifies.
 */
public record ResourceCard(
        ResourceCardId.AreaResourceCardId id,
        Optional<PlayerId> owner
) implements Serializable {

    private Object writeReplace() {
        return new SerialProxy(id, owner.orElse(null));
    }

    private record SerialProxy(ResourceCardId.AreaResourceCardId id, PlayerId owner) implements Serializable {
        private Object readResolve() {
            return new ResourceCard(id, Optional.ofNullable(owner));
        }
    }
}
