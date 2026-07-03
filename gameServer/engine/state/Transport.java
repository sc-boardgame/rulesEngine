package engine.state;

import java.io.Serializable;
import java.util.Objects;

/**
 * A transport occupying a navigation route and bridging units across it (CORE-BG-070). Destroyed
 * if no friendly base remains on either connected planet (CORE-BG-090).
 */
public record Transport(TransportId id, PlayerId owner, RouteId route) implements Serializable {

    public Transport {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(route, "route");
    }
}
