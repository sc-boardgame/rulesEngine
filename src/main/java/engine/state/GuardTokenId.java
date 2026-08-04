package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one physical guard token ({@code DEF-BW-040}), permanently owned by {@code owner},
 * disambiguated from that owner's other guard tokens by {@code index} (docs/architecture.md §4 "Id
 * & ownership conventions") — mirrors {@link BaseId}'s shape exactly, since there is only the one
 * kind of guard token (unlike {@link InstallationId}'s extra {@code type} dimension). The printed
 * physical supply is a single shared pool of 12 across every player ({@code Catalog
 * .guardTokenComponentLimit}), not a per-owner count, but each token in play still belongs to
 * exactly one owner while it sits on the board.
 */
public record GuardTokenId(PlayerId owner, int index) implements Serializable {
}
