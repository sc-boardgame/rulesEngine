package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.PMap;

/**
 * Conquest points per player, checked for normal victory (REGR-BG-120, WIN-BG-020).
 */
public record ConquestTrack(PMap<PlayerId, Integer> points) implements Serializable {

    public ConquestTrack {
        Objects.requireNonNull(points, "points");
    }
}
