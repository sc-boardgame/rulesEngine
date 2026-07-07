package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one physical base token, permanently owned by {@code owner}, disambiguated from
 * that owner's other base tokens by {@code index} (docs/architecture.md §4 "Id & ownership
 * conventions").
 */
public record BaseId(PlayerId owner, int index) implements Serializable {
}
