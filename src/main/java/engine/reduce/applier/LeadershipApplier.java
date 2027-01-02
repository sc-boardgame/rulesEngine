package engine.reduce.applier;

import engine.catalog.ResourceType;
import engine.event.Event;
import engine.query.LeadershipChoiceQuery;
import engine.state.ConquestPointToken;
import engine.state.EventCard;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import java.util.Map;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * Folds for the "Choose Leadership Cards" mechanism ({@code LEAD-BW-020}, BW3, Decision D3) —
 * shared verbatim between {@code Frame.SetupFrame} ({@code SET-BW-075}) and {@code
 * Frame.RegroupingFrame} ({@code REGR-BW-107}) via {@link #withPendingLeadershipChoice}.
 */
final class LeadershipApplier {

    private LeadershipApplier() {
    }

    static GameState applyLeadershipChoiceOpened(GameState state, Event.LeadershipChoiceOpened event) {
        return withPendingLeadershipChoice(
                state, Optional.of(new PendingLeadershipChoice(event.stage(), event.awaiting())));
    }

    static GameState applyLeadershipCardCommitted(GameState state, Event.LeadershipCardCommitted event) {
        PendingLeadershipChoice choice = LeadershipChoiceQuery.pendingChoice(state).orElseThrow();
        PendingLeadershipChoice updated = new PendingLeadershipChoice(
                choice.stage(),
                choice.committed().plus(event.player(), event.card()),
                choice.awaiting().minus(event.player()),
                choice.deferred(),
                event.resolution().map(r -> choice.resolutions().plus(event.player(), r)).orElse(choice.resolutions()));
        return withPendingLeadershipChoice(state, Optional.of(updated));
    }

    /**
     * {@code LEAD-BW-020}/{@code LEAD-BW-050}: folds {@code chosenLeadershipCards} for every named
     * player and {@code leadershipCardsInPlayArea} for those in {@code event.keptInPlayArea()},
     * then clears the pending choice off the current frame — the roster is closed.
     */
    static GameState applyLeadershipCardsRevealed(GameState state, Event.LeadershipCardsRevealed event) {
        GameState working = state;
        for (Map.Entry<PlayerId, LeadershipCardId> entry : event.chosen().entrySet()) {
            PlayerId playerId = entry.getKey();
            LeadershipCardId card = entry.getValue();
            Player player = working.players().get(playerId);
            boolean keepInPlayArea = event.keptInPlayArea().contains(playerId);
            Player updated = withChosenCard(player, card, keepInPlayArea);
            working = Applier.withPlayers(working, working.players().plus(playerId, updated));
        }
        // BW11: anchors "this Regrouping Phase"/"the next Planning Phase" for Stage III cards
        // (Frame.RegroupingFrame.leadershipCardsRevealedThisPhase); a no-op on Setup's own frame.
        working = StageThreeLeadershipApplier.recordRevealedThisPhase(
                working, org.pcollections.HashTreePSet.from(event.chosen().values()));
        return withPendingLeadershipChoice(working, Optional.empty());
    }

    /**
     * (Subtle Planning, BW11) discards {@code event.card()} and moves {@code event.player()} from
     * the open roster's {@code awaiting} to its {@code deferred}.
     */
    static GameState applySubtlePlanningUsed(GameState state, Event.SubtlePlanningUsed event) {
        GameState afterDiscard = Applier.withEventCards(state, state.eventCards().plus(
                event.card(), new EventCard(event.card(), new EventCardLocation.Discarded())));
        PendingLeadershipChoice choice = LeadershipChoiceQuery.pendingChoice(afterDiscard).orElseThrow();
        PendingLeadershipChoice updated = new PendingLeadershipChoice(
                choice.stage(),
                choice.committed(),
                choice.awaiting().minus(event.player()),
                choice.deferred().plus(event.player()),
                choice.resolutions());
        return withPendingLeadershipChoice(afterDiscard, Optional.of(updated));
    }

    private static Player withChosenCard(Player player, LeadershipCardId card, boolean keepInPlayArea) {
        PSet<LeadershipCardId> chosen = player.chosenLeadershipCards().plus(card);
        PSet<LeadershipCardId> playArea =
                keepInPlayArea ? player.leadershipCardsInPlayArea().plus(card) : player.leadershipCardsInPlayArea();
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(), player.buildingLevels(),
                player.moduleCounts(), player.combatCardDrawPile(), player.hand(), player.discardPile(),
                player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(), player.resourceTokens(),
                chosen, playArea, player.specialOrderPool(), player.armedLeadershipCards(), player.lostComponents());
    }

    /**
     * (Inspiring Leadership, BW11) adds {@code event.card()} to {@code event.player()}'s chosen
     * cards, and to his play area when {@code event.keptInPlayArea()} — the same fold {@link
     * #applyLeadershipCardsRevealed} gives each chosen card.
     */
    static GameState applyUnusedLeadershipCardExecuted(GameState state, Event.UnusedLeadershipCardExecuted event) {
        Player updated = withChosenCard(state.players().get(event.player()), event.card(), event.keptInPlayArea());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * ({@code LEAD-BW-050}, BW11) records {@code event.effect()} under {@code event.card()} on
     * {@code event.player()}'s {@code Player.armedLeadershipCards}.
     */
    static GameState applyLeadershipCardArmed(GameState state, Event.LeadershipCardArmed event) {
        Player player = state.players().get(event.player());
        Player updated = player.withArmedLeadershipCards(
                player.armedLeadershipCards().plus(event.card(), event.effect()));
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /** ({@code LEAD-BW-050}, BW11) removes every listed card from its player's {@code Player.armedLeadershipCards}. */
    static GameState applyArmedLeadershipCardsExpired(GameState state, Event.ArmedLeadershipCardsExpired event) {
        PMap<PlayerId, Player> players = state.players();
        for (Map.Entry<PlayerId, PSet<LeadershipCardId>> entry : event.expired().entrySet()) {
            Player player = players.get(entry.getKey());
            players = players.plus(entry.getKey(),
                    player.withArmedLeadershipCards(player.armedLeadershipCards().minusAll(entry.getValue())));
        }
        return Applier.withPlayers(state, players);
    }

    /**
     * {@code RuleId.RES_BW_105} (Storage Facilities): adds {@code event.tokens()} onto {@code
     * event.player()}'s {@code Player.resourceTokens}, then — only if a {@code
     * Frame.RegroupingFrame} genuinely has him on its own {@code pendingResourceTokenChoices}
     * roster — drains him from it too.
     */
    static GameState applyResourceTokensGranted(GameState state, Event.ResourceTokensGranted event) {
        Player player = state.players().get(event.player());
        PMap<ResourceType, Integer> tokens = player.resourceTokens();
        for (Map.Entry<ResourceType, Integer> entry : event.tokens().entrySet()) {
            int current = tokens.get(entry.getKey()) == null ? 0 : tokens.get(entry.getKey());
            tokens = tokens.plus(entry.getKey(), current + entry.getValue());
        }
        Player updated = withResourceTokens(player, tokens);
        GameState withPlayer = Applier.withPlayers(state, state.players().plus(event.player(), updated));

        PVector<Frame> stack = withPlayer.flow().stack();
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.RegroupingFrame frame
                && frame.pendingResourceTokenChoices().contains(event.player())) {
            return withRegroupingFrame(
                    withPlayer, frame.withPendingResourceTokenChoices(frame.pendingResourceTokenChoices().minus(event.player())));
        }
        return withPlayer;
    }

    /**
     * (Riches Of Aiur, {@code RuleId.REGR_BG_190}) opens {@code
     * Frame.RegroupingFrame.pendingUndepleteChoices} — the current top frame is always a {@code
     * Frame.RegroupingFrame} at this point (folded immediately after Step 9's own {@code
     * Event.RegroupingStepAdvanced}).
     */
    static GameState applyUndepleteChoiceOpened(GameState state, Event.UndepleteChoiceOpened event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        return withRegroupingFrame(state, frame.withPendingUndepleteChoices(event.pending()));
    }

    /**
     * (Warp Gate) opens {@code Frame.RegroupingFrame.pendingWarpGateRelocationChoices} — folded
     * alongside {@link #applyUndepleteChoiceOpened} at the same juncture.
     */
    static GameState applyWarpGateRelocationChoiceOpened(GameState state, Event.WarpGateRelocationChoiceOpened event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        return withRegroupingFrame(state, frame.withPendingWarpGateRelocationChoices(event.pending()));
    }

    /**
     * (BW10.7, Torrasque) opens {@code Frame.RegroupingFrame.pendingHeroRespawn} — folded alongside
     * {@link #applyUndepleteChoiceOpened}/{@link #applyWarpGateRelocationChoiceOpened} at the same
     * juncture.
     */
    static GameState applyHeroRespawnChoiceOpened(GameState state, Event.HeroRespawnChoiceOpened event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        return withRegroupingFrame(state, frame.withPendingHeroRespawn(event.pending()));
    }

    /**
     * (Warp Gate) rewrites each of {@code event.units()} onto {@code InArea(event.planet(),
     * event.areaIndex())} — an ordinary on-board relocation, unlike {@link
     * #applyUnitsMovedFromLeadershipCard}'s own off-board card holding — then drains {@code
     * event.player()} from {@code Frame.RegroupingFrame.pendingWarpGateRelocationChoices}.
     */
    static GameState applyUnitsRelocatedByWarpGate(GameState state, Event.UnitsRelocatedByWarpGate event) {
        var units = state.units();
        for (UnitId id : event.units()) {
            units = units.plus(id, units.get(id).withLocation(
                    new UnitLocation.InArea(event.planet(), event.areaIndex())));
        }
        GameState withUnits = Applier.withUnits(state, units);
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) withUnits.flow().stack().get(0);
        return withRegroupingFrame(withUnits, frame.withPendingWarpGateRelocationChoices(
                frame.pendingWarpGateRelocationChoices().minus(event.player())));
    }

    /** (Warp Gate) drains {@code event.player()} from {@code pendingWarpGateRelocationChoices} — no board change. */
    static GameState applyWarpGateRelocationDeclined(GameState state, Event.WarpGateRelocationDeclined event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        return withRegroupingFrame(state, frame.withPendingWarpGateRelocationChoices(
                frame.pendingWarpGateRelocationChoices().minus(event.player())));
    }

    /** (Covert Operations, D11) mints every one of {@code event.units()}, held on {@code event.card()}. */
    static GameState applyUnitsMintedOnLeadershipCard(GameState state, Event.UnitsMintedOnLeadershipCard event) {
        var units = state.units();
        for (UnitId id : event.units()) {
            units = units.plus(id, new Unit(id, new UnitLocation.HeldOnLeadershipCard(event.card())));
        }
        return Applier.withUnits(state, units);
    }

    /**
     * (Covert Operations, Conclave Fleet — D11/D12) rewrites each of {@code event.units()} onto
     * {@code InArea(event.planet(), event.areaIndex())}, then — depending on which frame is
     * currently open — either folds {@code Frame.MobilizeFrame.movedThisOrder} (Covert Operations'
     * own Mobilize-time move, mirroring {@code MobilizeApplier.applyUnitMoved}) or drains {@code
     * event.player()} from {@code Frame.ExecutionFrame.pendingOrderRevealReactions} (Conclave
     * Fleet's own D12 reaction) — mutually exclusive, since each command that emits this event only
     * ever runs under one of the two frame shapes.
     */
    static GameState applyUnitsMovedFromLeadershipCard(GameState state, Event.UnitsMovedFromLeadershipCard event) {
        var units = state.units();
        for (UnitId id : event.units()) {
            units = units.plus(id, units.get(id).withLocation(
                    new UnitLocation.InArea(event.planet(), event.areaIndex())));
        }
        GameState withUnits = Applier.withUnits(state, units);

        PVector<Frame> stack = withUnits.flow().stack();
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.MobilizeFrame mobilizeFrame) {
            Frame.MobilizeFrame updated =
                    mobilizeFrame.withMovedThisOrder(mobilizeFrame.movedThisOrder().plusAll(event.units()));
            Flow flow = withUnits.flow();
            return Applier.withFlow(
                    withUnits, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.with(0, updated)));
        }
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.ExecutionFrame executionFrame
                && executionFrame.pendingOrderRevealReactions().contains(event.player())) {
            Frame.ExecutionFrame updated = executionFrame.withPendingOrderRevealReactions(
                    executionFrame.pendingOrderRevealReactions().minus(event.player()));
            Flow flow = withUnits.flow();
            return Applier.withFlow(
                    withUnits, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.with(0, updated)));
        }
        return withUnits;
    }

    /**
     * (Covert Operations, Conclave Fleet — D11) mints {@code event.unit()} held on {@code
     * event.card()}, folds {@code event.payments()}/{@code event.tokensSpent()}, and installs
     * {@code event.unitsBuiltThisOrder()} onto the open {@code Frame.BuildFrame.unitsBuilt} —
     * mirrors {@code BuildApplier.applyUnitBuilt} exactly, minus the area/planet fields a card-held
     * unit doesn't have.
     */
    static GameState applyUnitBuiltOntoLeadershipCard(GameState state, Event.UnitBuiltOntoLeadershipCard event) {
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(
                state, event.order().owner(), event.payments(), event.tokensSpent());
        Unit unit = new Unit(event.unit(), new UnitLocation.HeldOnLeadershipCard(event.card()));
        GameState afterUnit = Applier.withUnits(afterPayment, afterPayment.units().plus(event.unit(), unit));

        PVector<Frame> stack = afterUnit.flow().stack();
        Frame.BuildFrame frame = (Frame.BuildFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(),
                event.unitsBuiltThisOrder(), frame.baseBuilt(), frame.buildingPurchased(), frame.modulePurchased(),
                frame.specialDiscountUsed() || event.discountUsed(), frame.builtThisOrder().plus(event.unit()),
                frame.freeBuildUsed(), frame.workersAndTransportsBuilt()));
        Flow flow = afterUnit.flow();
        return Applier.withFlow(afterUnit, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /** (BW10.1) opens {@code Frame.RegroupingFrame.pendingHeroPlacements} for {@code event.player()}. */
    static GameState applyHeroPlacementPending(GameState state, Event.HeroPlacementPending event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        return withRegroupingFrame(
                state, frame.withPendingHeroPlacements(frame.pendingHeroPlacements().plus(event.player())));
    }

    /**
     * (BW10.1, Decision D2) at reveal, purely informational — no roster entry was ever opened.
     * When {@code RegroupingDecider} finds an open placement has become impossible ({@code
     * HERO-BW-040}), drains {@code event.player()} from {@code pendingHeroPlacements}.
     */
    static GameState applyHeroPlacementImpossible(GameState state, Event.HeroPlacementImpossible event) {
        if (state.flow().stack().isEmpty() || !(state.flow().stack().get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingHeroPlacements().contains(event.player())) {
            return state;
        }
        return withRegroupingFrame(state, frame.withPendingHeroPlacements(
                frame.pendingHeroPlacements().minus(event.player())));
    }

    /**
     * (BW10.1) removes {@code event.destroyedForFigure()} (if present, {@code HERO-BW-050}'s
     * fallback), mints {@code event.unit()} at {@code InArea(event.planet(), event.areaIndex())}
     * with {@code heroFrom} set to {@code event.card()}, then drains {@code event.player()} from
     * {@code Frame.RegroupingFrame.pendingHeroPlacements}.
     */
    static GameState applyHeroPlaced(GameState state, Event.HeroPlaced event) {
        var units = state.units();
        if (event.destroyedForFigure().isPresent()) {
            units = units.minus(event.destroyedForFigure().get());
        }
        Unit hero = new Unit(event.unit(), new UnitLocation.InArea(event.planet(), event.areaIndex()),
                Optional.empty(), Optional.of(event.card()));
        units = units.plus(event.unit(), hero);
        GameState withUnits = Applier.withUnits(state, units);

        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) withUnits.flow().stack().get(0);
        return withRegroupingFrame(withUnits, frame.withPendingHeroPlacements(
                frame.pendingHeroPlacements().minus(event.player())));
    }

    /**
     * (BW10.7, Torrasque) the same fold {@link #applyHeroPlaced} performs — mint the figure
     * (removing {@code event.destroyedForFigure()} first, if present), set {@code heroFrom} —
     * except draining {@code event.player()} from {@code Frame.RegroupingFrame.pendingHeroRespawn}
     * instead of {@code pendingHeroPlacements}.
     */
    static GameState applyHeroRespawned(GameState state, Event.HeroRespawned event) {
        var units = state.units();
        if (event.destroyedForFigure().isPresent()) {
            units = units.minus(event.destroyedForFigure().get());
        }
        Unit hero = new Unit(event.unit(), new UnitLocation.InArea(event.planet(), event.areaIndex()),
                Optional.empty(), Optional.of(event.card()));
        units = units.plus(event.unit(), hero);
        GameState withUnits = Applier.withUnits(state, units);

        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) withUnits.flow().stack().get(0);
        return withRegroupingFrame(withUnits, frame.withPendingHeroRespawn(
                frame.pendingHeroRespawn().minus(event.player())));
    }

    /** (BW10.7, Torrasque) drains {@code event.player()} from {@code pendingHeroRespawn} — no other state change. */
    static GameState applyHeroRespawnDeclined(GameState state, Event.HeroRespawnDeclined event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        return withRegroupingFrame(state, frame.withPendingHeroRespawn(
                frame.pendingHeroRespawn().minus(event.player())));
    }

    /** {@code HERO-BW-030} (BW10.6, Sarah Kerrigan) opens {@code pendingFreeHeroResearch} for {@code event.player()}. */
    static GameState applyFreeHeroResearchPending(GameState state, Event.FreeHeroResearchPending event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        return withRegroupingFrame(
                state, frame.withPendingFreeHeroResearch(frame.pendingFreeHeroResearch().plus(event.player())));
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): installs {@code event}'s own {@code
     * RCH-BG-060}-routed technology grant onto {@code event.player()} — no payment to fold, unlike
     * {@code ResearchApplier#applyTechnologyPurchased}/{@code
     * RegroupingApplier#applyTechnologyGrantedByEventCard} — then drains him from {@code
     * pendingFreeHeroResearch}.
     */
    static GameState applyTechnologyGrantedByHeroGain(GameState state, Event.TechnologyGrantedByHeroGain event) {
        Player player = state.players().get(event.player());
        Player updated = switch (event.destination()) {
            case COMBAT_DECK -> Applier.withTechnologyDeckCombatCardDrawPileAndDiscardPile(
                    player, event.technologyDeck(), event.combatCardDrawPile(), event.discardPile());
            case PLAY_AREA -> Applier.withPlayAreaTechnologiesAndTechnologyDeck(
                    player, event.playAreaTechnologies(), event.technologyDeck());
        };
        GameState withPlayer = Applier.withPlayers(state, state.players().plus(event.player(), updated));
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) withPlayer.flow().stack().get(0);
        return withRegroupingFrame(withPlayer, frame.withPendingFreeHeroResearch(
                frame.pendingFreeHeroResearch().minus(event.player())));
    }

    /** {@code HERO-BW-030} (BW10.6, Sarah Kerrigan) drains {@code event.player()} from {@code pendingFreeHeroResearch} — no other state change. */
    static GameState applyFreeHeroResearchDeclined(GameState state, Event.FreeHeroResearchDeclined event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        return withRegroupingFrame(state, frame.withPendingFreeHeroResearch(
                frame.pendingFreeHeroResearch().minus(event.player())));
    }

    /** {@code HERO-BW-030} (BW10.8, The Norad II) opens {@code pendingCombatDeckSearch} for {@code event.player()}. */
    static GameState applyCombatDeckSearchPending(GameState state, Event.CombatDeckSearchPending event) {
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) state.flow().stack().get(0);
        return withRegroupingFrame(
                state, frame.withPendingCombatDeckSearch(frame.pendingCombatDeckSearch().plus(event.player())));
    }

    /**
     * {@code HERO-BW-030} (BW10.8, The Norad II): installs {@code event}'s own post-search hand/
     * draw-pile, then drains {@code event.player()} from {@code pendingCombatDeckSearch}.
     */
    static GameState applyCombatCardSearchedByHero(GameState state, Event.CombatCardSearchedByHero event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withHandAndCombatCardDrawPile(player, event.hand(), event.combatCardDrawPile());
        GameState withPlayer = Applier.withPlayers(state, state.players().plus(event.player(), updated));
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) withPlayer.flow().stack().get(0);
        return withRegroupingFrame(withPlayer, frame.withPendingCombatDeckSearch(
                frame.pendingCombatDeckSearch().minus(event.player())));
    }

    /**
     * (Tactical Mastery, BW10.12) purely informational — the placement debt is derived from the
     * card and the tokens already placed ({@code LeadershipChoiceQuery#conquestPointTokensOwed}),
     * so there is nothing to fold.
     */
    static GameState applyConquestPointTokenPlacementPending(
            GameState state, Event.ConquestPointTokenPlacementPending event) {
        return state;
    }

    /** (Tactical Mastery, BW10.12) adds the placed token to {@code GameState.conquestPointTokens}. */
    static GameState applyConquestPointTokenPlaced(GameState state, Event.ConquestPointTokenPlaced event) {
        return Applier.withConquestPointTokens(state, state.conquestPointTokens().plus(
                event.token(), new ConquestPointToken(event.token(), event.planet(), event.areaIndex())));
    }

    private static GameState withRegroupingFrame(GameState state, Frame.RegroupingFrame frame) {
        Flow flow = state.flow();
        PVector<Frame> newStack = flow.stack().with(0, frame);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    private static GameState withPendingLeadershipChoice(GameState state, Optional<PendingLeadershipChoice> choice) {
        PVector<Frame> stack = state.flow().stack();
        Frame top = stack.get(0);
        Frame updated = switch (top) {
            case Frame.SetupFrame f -> f.withPendingLeadershipChoice(choice);
            case Frame.RegroupingFrame f -> f.withPendingLeadershipChoice(choice);
            default -> throw new IllegalStateException(
                    "Leadership choice event folded with no Setup/RegroupingFrame open: " + top);
        };
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.with(0, updated)));
    }

    /** {@code player} with {@code resourceTokens} replaced — every other field carried over verbatim. */
    static Player withResourceTokens(Player player, Map<ResourceType, Integer> tokens) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(), player.buildingLevels(),
                player.moduleCounts(), player.combatCardDrawPile(), player.hand(), player.discardPile(),
                player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(), HashTreePMap.from(tokens),
                player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(),
                player.armedLeadershipCards(), player.lostComponents());
    }
}
