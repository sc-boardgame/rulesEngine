package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one navigation-route token — neutral, owned by no player (docs/architecture.md §4
 * "Planet & the galaxy"), drawn from the finite physical supply of route tiles placed during
 * Setup/Galaxy (M6).
 */
public record RouteId(int index) implements Serializable {
}
