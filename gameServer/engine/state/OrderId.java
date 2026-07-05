package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one physical order token, permanently owned by {@code owner} (architecture.md §4
 * "Id & ownership conventions"), disambiguated from that owner's other order tokens by
 * {@code index}. Unlike {@link Unit}, {@link Order} has no mutable controller override.
 */
public record OrderId(PlayerId owner, int index) implements Serializable {
}
