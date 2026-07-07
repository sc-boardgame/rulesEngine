package engine.catalog;

import java.io.Serializable;

/**
 * A printed resource cost ({@code RES-BG-010}): a fixed mineral amount and/or gas amount. Paying
 * it (worker-to-Resource-card assignment, force-mining) is a {@code rules}/{@code query} concern,
 * not modeled here — this is only the printed number.
 */
public record Cost(int mineral, int gas) implements Serializable {
}
