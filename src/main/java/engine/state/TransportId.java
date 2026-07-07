package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one physical transport token, permanently owned by {@code owner}, disambiguated
 * from that owner's other transport tokens by {@code index} (docs/architecture.md §4 "Id & ownership
 * conventions").
 */
public record TransportId(PlayerId owner, int index) implements Serializable {
}
