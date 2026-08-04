package engine.state;

import engine.catalog.Stage;
import java.io.Serializable;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;

/**
 * {@code LEAD-BW-020}'s "Choose Leadership Cards" step, in progress — the shared shape {@code
 * SET-BW-075} (a field on {@code Frame.SetupFrame}) and {@code REGR-BW-107} (a field on {@code
 * Frame.RegroupingFrame}) both use, per docs/brood-war-plan.md §3 Decision D3's "one
 * implementation" note. {@code committed} is stored-and-redacted, not committed-and-revealed: a
 * player's chosen {@link LeadershipCardId} lands here the instant he submits it, and {@code
 * engine.view.EventRedactor}/{@code engine.view.PlayerView} hide every entry but the viewer's own
 * until {@code awaiting} empties and a reveal event exposes them all at once — the engine is
 * already the authority, so a stored-but-redacted choice needs no cryptographic commitment.
 *
 * <p>{@code deferred} is Subtle Planning's (BW11 Event card) own seam, built now, empty until
 * then: "you may discard this card to choose your Leadership card after all other players have
 * revealed theirs" needs one player's choice to be able to wait out the rest of the roster rather
 * than committing alongside it — mirrors {@code Frame.BattleFrame.pendingAdaptiveDraw}'s own
 * "seam built early, consumer later" precedent.
 *
 * <p>{@code resolutions} carries the extra choice a card whose {@code
 * engine.catalog.LeadershipCardEffect} needs one requires (currently only Emperor Arcturus I) —
 * stashed here rather than read-and-discarded within the committing player's own command, since
 * the reveal-and-resolve step that actually consumes it runs inside whichever command happens to
 * be the roster's last commit, not necessarily this entry's own owner's command.
 */
public record PendingLeadershipChoice(
        Stage stage, PMap<PlayerId, LeadershipCardId> committed, PSet<PlayerId> awaiting, PSet<PlayerId> deferred,
        PMap<PlayerId, LeadershipCardResolution> resolutions
) implements Serializable {

    /** A freshly opened roster: nobody has committed or deferred yet. */
    public PendingLeadershipChoice(Stage stage, PSet<PlayerId> awaiting) {
        this(stage, HashTreePMap.empty(), awaiting, HashTreePSet.empty(), HashTreePMap.empty());
    }
}
