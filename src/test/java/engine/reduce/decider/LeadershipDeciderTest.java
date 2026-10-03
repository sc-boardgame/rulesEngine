package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipCardOfferingQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.SetupStep;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * {@code RuleId.LEAD_BW_020} (BW3, docs/brood-war-plan.md §3 Decision D3): the simultaneous
 * secret Leadership-card choice — stored-and-redacted commit, reveal once the roster empties,
 * shared verbatim between {@code Frame.SetupFrame} and {@code Frame.RegroupingFrame}.
 */
class LeadershipDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");

    /** Kerrigan's own Special-Victory Stage I card ("A New Power Rising") — offered from BW3.3 on, no effect needed. */
    private static final LeadershipCardId KERRIGAN_SV = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 2);
    /** Raynor's own Special-Victory Stage I card ("Raynor's Raiders"). */
    private static final LeadershipCardId RAYNOR_SV = new LeadershipCardId(Faction.RAYNOR, Stage.I, 2);

    private static GameState withSetupFrameChoiceOpen(PSet<PlayerId> awaiting) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .stack(new Frame.SetupFrame(
                        SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, Optional.empty(),
                        org.pcollections.TreePVector.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.I, awaiting))))
                .build();
    }

    /**
     * A {@code Frame.PlanningFrame} genuinely has no {@code PendingLeadershipChoice} concept at
     * all — unlike a bare {@code Frame.SetupFrame} at {@code CHOOSE_STAGE_I_LEADERSHIP_CARDS}
     * under Brood War, which {@code SetupDecider}'s own pre-dispatch auto-cascade (BW3.4) would
     * open a fresh roster for before this command's own {@code decide} ever ran.
     */
    @Test
    void refusedWhenNoPendingChoiceOpen() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .stack(new Frame.PlanningFrame(org.pcollections.TreePVector.empty()))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(KERRIGAN, KERRIGAN_SV));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoLeadershipChoicePending(RuleId.LEAD_BW_020), refused.rejection());
    }

    @Test
    void refusedWhenPlayerNotInAwaitingRoster() {
        GameState state = withSetupFrameChoiceOpen(HashTreePSet.singleton(RAYNOR));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(KERRIGAN, KERRIGAN_SV));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotAwaitingLeadershipChoice(KERRIGAN, RuleId.LEAD_BW_020), refused.rejection());
    }

    @Test
    void refusedWhenCardBelongsToAnotherFaction() {
        GameState state = withSetupFrameChoiceOpen(HashTreePSet.singleton(KERRIGAN));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(KERRIGAN, RAYNOR_SV));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongLeadershipCardFactionOrStage(KERRIGAN, RAYNOR_SV, RuleId.LEAD_BW_020),
                refused.rejection());
    }

    @Test
    void refusedWhenCardStageDoesNotMatchTheOpenRoster() {
        GameState state = withSetupFrameChoiceOpen(HashTreePSet.singleton(KERRIGAN));
        LeadershipCardId stageTwo = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(KERRIGAN, stageTwo));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongLeadershipCardFactionOrStage(KERRIGAN, stageTwo, RuleId.LEAD_BW_020),
                refused.rejection());
    }

    /**
     * A card whose mechanic isn't authored yet is refused. Picks whichever card is still
     * unauthored rather than naming one, since BW10/BW11 author them in parallel; skipped once
     * every card is offered (BW10.14/BW11's own completeness gates take over then).
     */
    @Test
    void refusedWhenCardIsDeferredToALaterMilestone() {
        Optional<LeadershipCardId> deferred = CATALOG.leadershipCards().entrySet().stream()
                .filter(e -> e.getKey().stage() != Stage.I)
                .filter(e -> !LeadershipCardOfferingQuery.isOffered(e.getValue()))
                .map(java.util.Map.Entry::getKey)
                .findFirst();
        Assumptions.assumeTrue(deferred.isPresent(), "every Leadership card is authored");
        LeadershipCardId card = deferred.get();
        PlayerId player = new PlayerId("player");
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player)
                .turnOrder(player)
                .player(PlaytestFixtures.minimalPlayer(player, card.faction()))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(card.stage(), HashTreePSet.singleton(player)))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(player, card));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.LeadershipCardEffectNotYetAvailable(card, RuleId.LEAD_BW_020),
                refused.rejection());
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D13, BW5.3) The Sons Of Korhal — the last Stage I card —
     * is now genuinely choosable: {@code LeadershipCardEffect.GrantsStarOrderToken} is a marker
     * only, so choosing it needs no {@code resolution} and folds straight into {@code
     * leadershipCardsInPlayArea} via the ordinary {@code keepInPlayArea = true} machinery, exactly
     * like every other Stage I card.
     */
    @Test
    void sonsOfKorhalIsNowChoosableAndKeptInPlayArea() {
        PlayerId mengsk = new PlayerId("mengsk");
        LeadershipCardId sonsOfKorhal = new LeadershipCardId(Faction.MENGSK, Stage.I, 2);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(mengsk)
                .turnOrder(mengsk)
                .player(PlaytestFixtures.minimalPlayer(mengsk, Faction.MENGSK))
                .stack(new Frame.SetupFrame(
                        SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, Optional.empty(), org.pcollections.TreePVector.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.I, HashTreePSet.singleton(mengsk)))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(mengsk, sonsOfKorhal));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(HashTreePSet.singleton(sonsOfKorhal), next.players().get(mengsk).chosenLeadershipCards());
        assertEquals(HashTreePSet.singleton(sonsOfKorhal), next.players().get(mengsk).leadershipCardsInPlayArea());
    }

    @Test
    void oneOfTwoCommittingOnlyEmitsCommittedAndLeavesTheRosterOpen() {
        GameState state = withSetupFrameChoiceOpen(HashTreePSet.from(List.of(KERRIGAN, RAYNOR)));

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(KERRIGAN, KERRIGAN_SV));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.LeadershipCardCommitted(KERRIGAN, KERRIGAN_SV, Optional.empty())),
                decided.events());

        GameState next = Applier.applyAll(state, decided.events());
        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        PendingLeadershipChoice choice = frame.pendingLeadershipChoice().orElseThrow();
        assertEquals(HashTreePSet.singleton(RAYNOR), choice.awaiting());
        assertEquals(pmapOf(KERRIGAN, KERRIGAN_SV), choice.committed());
        assertTrue(next.players().get(KERRIGAN).chosenLeadershipCards().isEmpty(), "not revealed yet");
    }

    /**
     * The last committer's own command closes the roster: reveals both choices, folds {@code
     * chosenLeadershipCards}/{@code leadershipCardsInPlayArea} for both players (both cards here
     * carry {@code keepInPlayArea = true} — the SV trait forces it), and clears the pending choice
     * off the frame. Only the leading two events are asserted verbatim (a {@code
     * SetupDecider} auto-cascade, BW3.4, continues straight on into {@code DRAW_PLANETS} once the
     * roster resolves — real, desirable behavior, but {@code SetupDecider}'s own tests are the
     * right place to pin its exact shape).
     */
    @Test
    void lastCommitterRevealsAndResolvesTheWholeRoster() {
        GameState state = withSetupFrameChoiceOpen(HashTreePSet.from(List.of(KERRIGAN, RAYNOR)));
        GameState afterKerrigan = Applier.applyAll(state,
                decidedEvents(state, new Command.ChooseLeadershipCard(KERRIGAN, KERRIGAN_SV)));

        DecideOutcome outcome =
                Decider.decide(afterKerrigan, CATALOG, new Command.ChooseLeadershipCard(RAYNOR, RAYNOR_SV));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.LeadershipCardCommitted(RAYNOR, RAYNOR_SV, Optional.empty()),
                        new Event.LeadershipCardsRevealed(
                                Stage.I, pmapOf(KERRIGAN, KERRIGAN_SV, RAYNOR, RAYNOR_SV),
                                HashTreePSet.from(List.of(KERRIGAN, RAYNOR)))),
                decided.events().subList(0, 2));

        GameState next = Applier.applyAll(afterKerrigan, decided.events());
        Frame.SetupFrame frame = assertInstanceOf(Frame.SetupFrame.class, next.flow().stack().get(0));
        assertTrue(frame.pendingLeadershipChoice().isEmpty());
        assertEquals(HashTreePSet.singleton(KERRIGAN_SV), next.players().get(KERRIGAN).chosenLeadershipCards());
        assertEquals(HashTreePSet.singleton(KERRIGAN_SV), next.players().get(KERRIGAN).leadershipCardsInPlayArea());
        assertEquals(HashTreePSet.singleton(RAYNOR_SV), next.players().get(RAYNOR).chosenLeadershipCards());
        assertEquals(HashTreePSet.singleton(RAYNOR_SV), next.players().get(RAYNOR).leadershipCardsInPlayArea());
    }

    /**
     * The same mechanism, opened on a {@code Frame.RegroupingFrame} instead ({@code REGR-BW-107})
     * — shares the one implementation. {@code Decider.decide}'s own trailing cascade (BW3.5)
     * continues straight on past this single-player fixture's now-empty roster all the way through
     * the rest of Regrouping (nothing else pending in a minimal one-player fixture) into a fresh
     * round's {@code Frame.PlanningFrame} — real, desirable behavior, but {@code
     * RegroupingDeciderTest} is where that exact cascade shape is pinned down; this test only
     * checks the Leadership-specific fold survived it.
     */
    @Test
    void worksIdenticallyOnARegroupingFrame() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.I, HashTreePSet.singleton(KERRIGAN)))))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(KERRIGAN, KERRIGAN_SV));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(HashTreePSet.singleton(KERRIGAN_SV), next.players().get(KERRIGAN).chosenLeadershipCards());
    }

    /**
     * BW3.7: every faction's own Special-Victory-trait Stage I card is offered and fully
     * resolvable end to end — no {@code LeadershipCardEffect} at all is needed for any of them
     * (F10), so this exercises the whole choose/reveal/resolve mechanism for all six factions at
     * once, the milestone's own capstone proof that the six SV-trait cards are already complete.
     */
    @Test
    void everyFactionsSpecialVictoryCardIsOfferedAndResolvesToChosenAndInPlayArea() {
        java.util.Map<PlayerId, LeadershipCardId> svCardByPlayer = new java.util.LinkedHashMap<>();
        java.util.Map<PlayerId, Faction> factionByPlayer = new java.util.LinkedHashMap<>();
        for (Faction faction : Faction.values()) {
            PlayerId player = new PlayerId(faction.name().toLowerCase(java.util.Locale.ROOT));
            factionByPlayer.put(player, faction);
            LeadershipCardId svCard = CATALOG.leadershipCards().entrySet().stream()
                    .filter(e -> e.getKey().faction() == faction && e.getKey().stage() == Stage.I
                            && e.getValue().specialVictoryTrait())
                    .map(java.util.Map.Entry::getKey)
                    .findFirst()
                    .orElseThrow();
            svCardByPlayer.put(player, svCard);
        }
        GameStateBuilder builder = new GameStateBuilder().broodWar(true).firstPlayer(factionByPlayer.keySet().iterator().next());
        builder.turnOrder(factionByPlayer.keySet().toArray(PlayerId[]::new));
        for (var entry : factionByPlayer.entrySet()) {
            builder.player(PlaytestFixtures.minimalPlayer(entry.getKey(), entry.getValue()));
        }
        GameState state = builder
                .stack(new Frame.SetupFrame(
                        SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, Optional.empty(), org.pcollections.TreePVector.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.I, HashTreePSet.from(factionByPlayer.keySet())))))
                .build();

        for (LeadershipCardId card : svCardByPlayer.values()) {
            assertTrue(engine.query.LeadershipCardOfferingQuery.isOffered(CATALOG.leadershipCards().get(card)),
                    card + " should be offered");
        }

        List<PlayerId> players = new java.util.ArrayList<>(factionByPlayer.keySet());
        for (int i = 0; i < players.size(); i++) {
            PlayerId player = players.get(i);
            DecideOutcome outcome =
                    Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(player, svCardByPlayer.get(player)));
            DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
            state = Applier.applyAll(state, decided.events());
        }

        for (var entry : svCardByPlayer.entrySet()) {
            assertEquals(HashTreePSet.singleton(entry.getValue()), state.players().get(entry.getKey()).chosenLeadershipCards());
            assertEquals(
                    HashTreePSet.singleton(entry.getValue()), state.players().get(entry.getKey()).leadershipCardsInPlayArea());
        }
    }

    /**
     * BW3.8: Orbital Platform ("add 2 mineral to your permanent resources") resolves with no
     * trailing event at all — {@code chosenLeadershipCards} alone is enough for {@code
     * engine.query.LeadershipChoiceQuery#grantedPermanentResources} to derive the grant.
     */
    @Test
    void orbitalPlatformResolvesAndGrantsAPermanentResourceDerivedFromTheChosenCard() {
        LeadershipCardId orbitalPlatform = new LeadershipCardId(Faction.TASSADAR, Stage.I, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(new PlayerId("tassadar"))
                .turnOrder(new PlayerId("tassadar"))
                .player(PlaytestFixtures.minimalPlayer(new PlayerId("tassadar"), Faction.TASSADAR))
                .stack(new Frame.SetupFrame(
                        SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, Optional.empty(), org.pcollections.TreePVector.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.I, HashTreePSet.singleton(new PlayerId("tassadar"))))))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(new PlayerId("tassadar"), orbitalPlatform));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(
                HashTreePSet.singleton(orbitalPlatform), next.players().get(new PlayerId("tassadar")).chosenLeadershipCards());
        var granted = engine.query.LeadershipChoiceQuery.grantedPermanentResources(next, CATALOG, new PlayerId("tassadar"));
        assertEquals(1, granted.size());
        assertEquals(engine.catalog.ResourceType.MINERAL, granted.get(0).type());
        assertEquals(2, granted.get(0).capacity());
    }

    @Test
    void openChoiceEnrollsEveryNonEliminatedSeatedPlayerWhoCanAnswerTheStage() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .build();

        List<Event> events = LeadershipDecider.openChoice(state, CATALOG, Stage.I);

        assertEquals(
                List.of(new Event.LeadershipChoiceOpened(Stage.I, HashTreePSet.from(List.of(KERRIGAN, RAYNOR)))),
                events);
    }

    private static List<Event> decidedEvents(GameState state, Command command) {
        DecideOutcome outcome = Decider.decide(state, CATALOG, command);
        return assertInstanceOf(DecideOutcome.Decided.class, outcome).events();
    }

    private static org.pcollections.PMap<PlayerId, LeadershipCardId> pmapOf(
            PlayerId p1, LeadershipCardId c1) {
        return HashTreePMap.<PlayerId, LeadershipCardId>empty().plus(p1, c1);
    }

    private static org.pcollections.PMap<PlayerId, LeadershipCardId> pmapOf(
            PlayerId p1, LeadershipCardId c1, PlayerId p2, LeadershipCardId c2) {
        return HashTreePMap.<PlayerId, LeadershipCardId>empty().plus(p1, c1).plus(p2, c2);
    }
}
