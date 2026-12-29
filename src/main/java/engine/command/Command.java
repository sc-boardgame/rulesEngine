package engine.command;

import engine.catalog.BuildingDefId;
import engine.catalog.Faction;
import engine.catalog.ModuleDefId;
import engine.catalog.ResourceType;
import engine.catalog.UnitDefId;
import engine.state.BaseId;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.EventCardId;
import engine.state.GuardTokenId;
import engine.state.HeroRetaliationTarget;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.catalog.Side;
import engine.state.SpecialResearchCapability;
import engine.state.TransportId;
import engine.state.ScenarioItem;
import engine.state.UnitId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Player intent submitted to {@link engine.Engine#reduce} (docs/architecture.md §3). {@code
 * PlaceOrder} is the Planning Phase's one real command ({@code PLAN-BG-*}): {@code player}
 * places a face-down order of {@code type} on {@code planet}. The engine — not the player —
 * assigns the resulting {@code OrderId}'s index and the order's stack position; those are
 * derived facts, never player-chosen.
 */
public sealed interface Command {

    /** Whose move it is. */
    PlayerId player();

    /**
     * {@code SET-BG-020}: {@code player}, whose turn it currently is (clockwise from {@code
     * Flow.firstPlayer}, {@code engine.query.SetupQuery.currentFactionChooser} — whoever, in
     * seating order, has no {@code Player} entry yet), claims {@code faction} — refused if another
     * player has already claimed it this game. Also installs {@code BLG-BG-060}'s starting
     * level-1 building, a Faction Sheet fact riding on the same {@code Event.FactionChosen} rather
     * than waiting for a separate step. This is the one command that <em>creates</em> {@code
     * player}'s {@code Player} entity for the first time (every seat is absent from {@code
     * GameState.players()} until he chooses), not update a partial one.
     */
    record ChooseFaction(PlayerId player, Faction faction) implements Command {
    }

    /**
     * {@code LEAD-BW-020} (BW3, Decision D3): {@code player} secretly commits {@code card} — one
     * of his own faction's Leadership cards matching the stage this "Choose Leadership Cards" step
     * is currently resolving (Stage I at Setup, {@code SET-BW-075}; any later stage at Regrouping,
     * {@code REGR-BW-107}) — while a {@code PendingLeadershipChoice} is open on the stack's current
     * frame and {@code player} still sits in its {@code awaiting} roster. Hidden from every other
     * player until the whole roster has committed, then revealed and resolved together in {@code
     * LEAD-BW-040}'s clockwise-from-first-player order. {@code resolution} carries the extra
     * choice a card whose effect needs one requires (Emperor Arcturus I, F15; BW11's The Swarm
     * Flies/Teeming Spawn/Subtle Influence targets, {@code RuleId.LEAD_BW_050}) —
     * validated eagerly at commit time (the effect isn't offered at all otherwise, {@code
     * LeadershipCardOfferingQuery.isOffered}) and stashed on the open {@code
     * PendingLeadershipChoice} for the later reveal-and-resolve step to read, since the command
     * whose own reveal actually resolves it may belong to a different (the last-to-commit) player
     * entirely.
     */
    record ChooseLeadershipCard(PlayerId player, LeadershipCardId card, Optional<LeadershipCardResolution> resolution)
            implements Command {

        /** {@code card} needs no extra resolution — every card but Emperor Arcturus I. */
        public ChooseLeadershipCard(PlayerId player, LeadershipCardId card) {
            this(player, card, Optional.empty());
        }
    }

    /**
     * (Subtle Planning, BW11) {@code player} — still in the {@code awaiting} roster of a {@code
     * PendingLeadershipChoice} open on a {@code Frame.RegroupingFrame} ({@code REGR-BW-107}; never
     * Setup's {@code SET-BW-075} roster) — discards {@code card}, his own currently {@code
     * EventCardLocation.InPlayArea} Subtle Planning card, to choose his Leadership card only after
     * every other player in the roster has revealed theirs. He moves from {@code awaiting} to
     * {@code deferred}; once {@code awaiting} empties, the others' cards are revealed and resolved
     * ({@code LEAD-BW-040}) and a second roster opens for the deferred players alone, answered
     * with ordinary {@link ChooseLeadershipCard}s.
     */
    record UseSubtlePlanning(PlayerId player, EventCardId card) implements Command {
    }

    /**
     * {@code special} ({@code SPO-BW-025}): a special (gold) order token of {@code type},
     * physically distinct from an ordinary one ({@code OrderId#special}'s own reasoning) — gated
     * at placement by {@code RuleId.SPO_BG_020}'s "no more than his R&D module count" cap (base
     * game; {@code SPO-BW-*}'s own Special Order Pool replaces this check under Brood War) on top
     * of the ordinary {@code PLAN-BG-040}/{@code PLAN-BG-015} checks every order placement needs.
     */
    record PlaceOrder(PlayerId player, OrderType type, PlanetId planet, boolean special) implements Command {
    }

    /**
     * {@code player}'s mandatory first act on his Execution-Phase turn ({@code
     * EXEC-BG-010/020/030}): reveals the top-of-stack order at {@code planet}, making its type
     * public to every viewer, without yet resolving it — the engine, not the caller, resolves
     * {@code planet} to the exact {@code OrderId} on top (mirroring {@code PlaceOrder}'s own
     * Javadoc: the id's index is a derived, engine-assigned fact, never player-chosen, so naming
     * one directly isn't a command a real caller could construct). Refused via {@code
     * Rejection.OrderNotRevealable} if {@code planet}'s stack is empty or its top order isn't
     * {@code player}'s own — by construction there is no way to name a buried order at all.
     * Legal only when nothing is already revealed for {@code player} — {@code ExecuteOrder}/
     * {@code TakeEventCardOption} are the two follow-ups once this succeeds, and neither performs
     * the reveal itself. Kept a separate command so the player retains a genuine choice, once the
     * type is public, between actually executing it and taking the Event-card option instead
     * ({@code EXEC-BG-050}) — bundling reveal with resolution would collapse that choice into the
     * same command.
     */
    record RevealOrder(PlayerId player, PlanetId planet) implements Command {
    }

    /**
     * {@code player} commits to executing the order already revealed for him this turn ({@code
     * EXEC-BG-030}). Legal only when {@code order} is exactly the one currently revealed for
     * {@code player}. For a Build order with at least one reachable sub-step ({@code
     * BLD-BG-020}), this is what pushes {@code Frame.BuildFrame} — the token does *not* return
     * yet, since the order's sub-steps (driven by {@code PassBuildStep} and real construction
     * commands) still need to resolve first. A Mobilize order ({@code MOB-BG-010}/{@code 020}) is
     * the same shape: this pushes {@code Frame.MobilizeFrame}, unconditionally (Move Units is
     * always reachable, unlike Build's {@code BLD-BG-070} guard). There is deliberately no
     * Pass/skip variant during the Execution Phase: {@code RuleId.EXEC_BG_040} ("passing is not
     * allowed") holds by construction, since {@code legalCommands} can never offer a command shape
     * this sealed interface doesn't have. {@code order.special()} ({@code RuleId.SPO_BG_040}): a
     * special order commits and executes through this exact same command — its own extra
     * capability is layered on top by the phase-specific decider ({@code BuildDecider}/{@code
     * BattleDecider}/{@code ResearchDecider}) reading {@code engine.query.SpecialOrderQuery
     * #executesAsSpecial} (D6, BW5: {@code order.special()} itself, or an ordinary order promoted
     * by {@code SPO-BW-037}'s strategic-area rule), never a distinct command shape. Under Brood
     * War, {@code order.special()} alone also gates {@code EXEC-BW-055}'s own Special Order Pool
     * check ({@code Rejection.SpecialOrderPoolExhausted}) ahead of every branch above.
     *
     * <p>{@code starEffectiveType}/{@code starTreatAsSpecial} (docs/brood-war-plan.md §3 Decision
     * D13, BW5.3): meaningful only when {@code order.type() == OrderType.STAR} (Mengsk's own Star
     * order, granted solely by the Stage I Leadership card <em>The Sons Of Korhal</em>) — refused as
     * unexpected/no-op for every other order type, the same "no-op field on every other type"
     * precedent {@link PlaceOrder#special} already established. {@code starEffectiveType} is the
     * player's execution-time choice of which ordinary type ({@code BUILD}/{@code MOBILIZE}/{@code
     * RESEARCH}, never {@code STAR} itself) this Star order resolves as — mandatory for a Star
     * order, refused via {@code Rejection.StarOrderTypeChoiceRequired} if absent; once chosen, the
     * matching {@code BuildingStarted}/{@code MobilizationStarted}/{@code ResearchStarted} branch
     * dispatches exactly as it would for an ordinary order of that type. {@code starTreatAsSpecial}
     * is the player's independent execution-time choice of whether to additionally treat it as
     * special ({@code SpecialOrderQuery#executesAsSpecial}'s own third disjunct) — orthogonal to
     * {@code order.special()} itself, which is always {@code false} for a Star order (no physical
     * gold Star token exists, {@code FactionSheetDef.specialOrderTokenCounts}'s own {@code STAR}
     * entry is always {@code 0}) and never touches {@code EXEC-BW-055}'s Special Order Pool
     * bookkeeping at all. A convenience two-arg constructor defaults both — {@code
     * Optional.empty()}/{@code false} — for every non-Star call site, the overwhelming majority.
     *
     * <p>BW11 (Deathblow, {@code RuleId.LEAD_BW_050}) is the one non-Star use of both fields: while
     * {@code player} holds an armed {@code MayExecuteRevealedOrdersAsSpecialNextActionPhase} grant,
     * any revealed order of his may set {@code starEffectiveType} to the grant's type with {@code
     * starTreatAsSpecial = true}; any other non-Star use is refused with {@code
     * Rejection.OrderTypeOverrideNotGranted}.
     */
    record ExecuteOrder(
            PlayerId player, OrderId order, Optional<OrderType> starEffectiveType, boolean starTreatAsSpecial)
            implements Command {
        public ExecuteOrder(PlayerId player, OrderId order) {
            this(player, order, Optional.empty(), false);
        }
    }

    /**
     * {@code player} declines to execute the order already revealed for him this turn and instead
     * draws an Event card ({@code EXEC-BG-050}, the Event-card option). {@code order} must name
     * that exact revealed order — its token returns to the play area exactly like
     * {@code ExecuteOrder} does, but its ability is never used. Only available before {@code
     * ExecuteOrder} has committed to the order (a Build order whose {@code Frame.BuildFrame} is
     * already open can no longer take this option — {@code PassBuildStep} is the only way
     * forward). Obstruction ({@code EXEC-BG-070}) is not modeled by this command at all; it is
     * resolved automatically by {@code Decider.resolveObstruction}.
     */
    record TakeEventCardOption(PlayerId player, OrderId order) implements Command {
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D12, BW3.6) {@code player} — enrolled on the open {@code
     * Frame.ExecutionFrame.pendingOrderRevealReactions} roster by the order reveal just before this
     * — declines his own live reaction (Maelstrom, Conclave Fleet), leaving the just-revealed order
     * otherwise untouched. The generic "I don't want to use it" half of the mechanism; each card's
     * own specific reaction is its own separate command (Conclave Fleet's, BW3.11).
     */
    record DeclineOrderRevealReaction(PlayerId player) implements Command {
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D12, BW9.14 Maelstrom) {@code player} — still on the open
     * {@code Frame.ExecutionFrame.pendingOrderRevealReactions} roster for the just-revealed Mobilize
     * order — uses his own live reaction: {@code card}, one of his own owned {@code
     * Player.playAreaTechnologies} whose ability is {@code Ability.
     * BlocksOpposingMobilizeIntoOwnUnitAreas}, returns to his Technology deck ({@code KEY-BG-120})
     * and {@code player} is recorded on {@code Frame.ExecutionFrame.maelstromBlockers} (Decision D8)
     * for the rest of that order's own Move Units step. Draining the roster this way is the "use"
     * counterpart to {@code Command.DeclineOrderRevealReaction}, the same shape {@code
     * Command.UseConclaveFleetReaction} already established for Conclave Fleet.
     */
    record UseMaelstromReaction(PlayerId player, CardId card) implements Command {
    }

    /**
     * {@code player} advances the open {@code Frame.BuildFrame} for his revealed Build {@code
     * order} past its current sub-step ({@code BLD-BG-030}: fixed order, no revisiting) — the
     * explicit act of moving on, whether or not anything was actually built at the current step.
     * Legal only when a {@code
     * Frame.BuildFrame} for exactly this {@code order} is open for {@code player}. If another
     * sub-step is still reachable ({@code engine.query.BuildOrderQuery}), the frame's {@code step}
     * moves to it; otherwise this is the order's last sub-step, and the token returns to {@code
     * player}'s play area exactly like {@code ExecuteOrder}'s non-Build no-op path, popping the
     * frame and advancing the Execution Phase's turn cursor.
     */
    record PassBuildStep(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code RuleId.MOB_BG_030}/{@code RuleId.CORE_BG_040}: {@code player} moves his own
     * {@code unit}, currently somewhere on the open {@code Frame.MobilizeFrame}'s active planet, to
     * {@code destAreaIndex} of that same planet — legal only while a {@code Frame.MobilizeFrame} for
     * exactly this {@code order} is open for {@code player}, into a friendly-or-empty area within
     * {@code RuleId.UNIT_BG_010}'s per-area unit limit, or into the one enemy area this order has
     * entered so far ({@code RuleId.MOB_BG_060}/{@code MOB_BG_090}), up to that area's limit
     * plus two. ({@code TransportUnit} is the other way a unit may join Move Units, from an
     * adjacent planet.) One unit per command, mirroring {@code Command.BuildUnit}'s
     * one-at-a-time granularity — moving several means issuing this command several times while
     * {@code Frame.MobilizeFrame} stays open. Every numeric legality check is evaluated immediately
     * against the live board, not deferred to {@code PassMobilizeStep}: a player who wants to
     * net-swap units between two full areas must sequence the "move out" command before the
     * "move in" one.
     */
    record MoveUnit(PlayerId player, OrderId order, UnitId unit, int destAreaIndex) implements Command {
    }

    /**
     * (Covert Operations, D11) {@code player} — resolving his own {@code order}, a {@code
     * Frame.MobilizeFrame} genuinely open for it — moves {@code units}, currently held on his own
     * Covert-Operations-style Leadership card, onto {@code areaIndex} of that frame's active
     * planet, obeying the ordinary area unit limit. Counts toward {@code Frame.MobilizeFrame
     * .movedThisOrder} exactly like {@code MoveUnit}, closing the same same-order double-move
     * loophole that gap-fix closed.
     */
    record MoveUnitsFromLeadershipCard(PlayerId player, OrderId order, PSet<UnitId> units, int areaIndex)
            implements Command {
    }

    /**
     * (Conclave Fleet, Decision D12) {@code player} — still on the open {@code Frame.ExecutionFrame
     * .pendingOrderRevealReactions} roster for the just-revealed Mobilize order — uses his own live
     * reaction: moves {@code units}, currently held on his own Conclave Fleet card, onto {@code
     * areaIndex} of {@code planet}, which must hold one of his own bases. Draining the roster this
     * way is the "use" counterpart to {@code Command.DeclineOrderRevealReaction}.
     */
    record UseConclaveFleetReaction(PlayerId player, PSet<UnitId> units, PlanetId planet, int areaIndex)
            implements Command {
    }

    /**
     * {@code INST-BW-010}…{@code 050} (The Overmind, Warp Gate, BW4.4): {@code player} — named by
     * the open {@code Frame.SetupFrame.pendingInstallationDecision} this same player's own {@code
     * Command.PlaceStartingForces} just opened — places that installation's token in {@code
     * areaIndex} of {@code planet}, any friendly area. Mandatory; no decline command exists.
     */
    record PlaceInstallation(PlayerId player, PlanetId planet, int areaIndex) implements Command {
    }

    /**
     * (Warp Gate, {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code player} — the card's
     * own holder, still on the open {@code Frame.RegroupingFrame.pendingWarpGateRelocationChoices}
     * roster — moves {@code units}, all currently sharing his Warp Gate installation's own area,
     * onto {@code areaIndex} of {@code planet}, any friendly or empty area, obeying the ordinary
     * area unit limit. The "use" counterpart to {@code Command.DeclineWarpGateRelocation}.
     */
    record UseWarpGateRelocation(PlayerId player, PSet<UnitId> units, PlanetId planet, int areaIndex)
            implements Command {
    }

    /**
     * (Warp Gate, {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code player} declines his
     * own end-of-Regrouping-Phase "you may move any units" option this round. Unlike {@code
     * Command.UndepleteResourceCards}'s own empty-collection decline convention, a genuine
     * relocation always needs a real destination, so declining is its own command rather than an
     * empty-collection variant of {@link UseWarpGateRelocation}.
     */
    record DeclineWarpGateRelocation(PlayerId player) implements Command {
    }

    /**
     * ({@code HERO-BW-020}/{@code 040}/{@code 050}, docs/plans/bw10-heroes-stage-two-leadership-plan.md
     * Decision D1) {@code player} — named by the open {@code Frame.RegroupingFrame
     * .pendingHeroPlacements} roster his own Hero-trait {@code card}'s reveal just opened — places
     * a figure of {@code card}'s own {@code LeadershipCardEffect.GrantsHero#figure} in {@code
     * areaIndex} of {@code planet}, any friendly area, obeying {@code UNIT-BW-015}'s ground/flying
     * restriction and the ordinary area unit limit. {@code destroyedForFigure} names one of his
     * own units to destroy so the hero can be placed: one of that type, anywhere, when he has no
     * unbuilt figure of it left ({@code HERO-BW-050}), or one in that area when it is full, to make
     * room (Timo's ruling of 2026-10-03; {@code LeadershipChoiceQuery#heroGainFit}).
     */
    record PlaceHero(
            PlayerId player, LeadershipCardId card, PlanetId planet, int areaIndex,
            Optional<UnitId> destroyedForFigure) implements Command {
    }

    /**
     * (BW11, Scorched Earth Policy, {@code LEAD-BW-050}) {@code player} — named by the open {@code
     * Frame.RegroupingFrame.pendingFreeUnitPlacement} his own card's reveal opened — places one free
     * {@code unit} (one of the card's own {@code
     * LeadershipCardEffect.PlacesFreeUnitsAndGrantsPlayAreaAbilities#eligibleUnits}) in {@code
     * areaIndex} of {@code planet}, any friendly area, obeying {@code UNIT-BW-015}'s ground/flying
     * restriction, the area unit limit and the component limit. One command per unit; the decision
     * closes once every placement is made or none is legal any more.
     */
    record PlaceFreeLeadershipUnit(PlayerId player, UnitDefId unit, PlanetId planet, int areaIndex)
            implements Command {
    }

    /**
     * (BW11, Psi-Disruptor) {@code player} — the card's own holder, named by the open {@code
     * Frame.RegroupingFrame.pendingPsiDisruptor} — chooses {@code planet}, which must hold at least
     * one unit he controls. Every opponent with units there then retreats in turn, starting with the
     * first player ({@code Command.RetreatFromPsiDisruptor}).
     */
    record ChoosePsiDisruptorPlanet(PlayerId player, PlanetId planet) implements Command {
    }

    /**
     * (BW11, Psi-Disruptor, {@code BTL-BG-300}/{@code 310}) {@code player} — the head of the open
     * {@code Frame.PendingPsiDisruptor.Retreating#retreatQueue} — retreats every unit he controls on
     * the chosen planet to {@code destAreaIndex} of the planet across {@code route}, a navigation
     * route touching the chosen planet that carries one of his own transports; the destination must
     * be friendly or empty. {@code units} must list exactly those units, in the order he wants them
     * admitted: as many as the destination admits (ground/flying restriction, area unit limit)
     * retreat, the rest are destroyed. A player with no such destination never acts — his units are
     * destroyed automatically.
     */
    record RetreatFromPsiDisruptor(PlayerId player, List<UnitId> units, RouteId route, int destAreaIndex)
            implements Command {
    }

    /**
     * ({@code HERO-BW-030}, BW10.7, Torrasque, docs/plans/bw10-heroes-stage-two-leadership-plan.md
     * Decision D6) {@code player} — named by the open {@code Frame.RegroupingFrame
     * .pendingHeroRespawn} roster {@code RegroupingDecider} opens the instant Step 9 begins — places
     * a figure of his own hero's {@code LeadershipCardEffect.GrantsHero#figure} in {@code
     * areaIndex} of {@code planet}, an area containing 1 of his own bases or Overmind installations
     * (D6's own narrower area set, in place of {@code Command.PlaceHero}'s "any friendly area").
     * {@code destroyedForFigure}, present only when {@code player} has no unbuilt figure of that
     * type left ({@code HERO-BW-050}), names one of his own already-in-play units of that type to
     * destroy to free the figure for the hero. The "use" counterpart to {@code
     * Command.DeclineHeroRespawn}. Unlike {@link PlaceHero}, carries no {@code card} field — a
     * player is dealt exactly one Stage II card, so it's derived from {@code
     * Player.chosenLeadershipCards} the same way {@code Command.ResearchFreeHeroTechnology} already
     * does.
     */
    record RespawnHero(PlayerId player, PlanetId planet, int areaIndex, Optional<UnitId> destroyedForFigure)
            implements Command {
    }

    /**
     * ({@code HERO-BW-030}, BW10.7, Torrasque) {@code player} declines his own end-of-Regrouping-
     * Phase respawn option this round (the printed "may" declined) — the same "a genuine placement
     * always needs a real destination, so declining is its own command" reasoning {@code
     * Command.DeclineWarpGateRelocation} already gives.
     */
    record DeclineHeroRespawn(PlayerId player) implements Command {
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor): {@code player} — {@code
     * Frame.HeroRetaliationFrame.player} — destroys {@code target}, one of {@code
     * engine.query.HeroRetaliationQuery#candidates}' own recomputed pool. The "use" counterpart to
     * {@code Command.DeclineHeroRetaliation}.
     */
    record ChooseHeroRetaliationTarget(PlayerId player, HeroRetaliationTarget target) implements Command {
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor): {@code player} — {@code
     * Frame.HeroRetaliationFrame.player} — declines the retaliation. The "may" not exercised
     * counterpart to {@link ChooseHeroRetaliationTarget}.
     */
    record DeclineHeroRetaliation(PlayerId player) implements Command {
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): {@code player} — still on the open {@code
     * Frame.RegroupingFrame.pendingFreeHeroResearch} roster {@code Event.HeroPlaced} opened for him
     * — researches his own hero's {@code LeadershipCardEffect.GrantsHero#freeResearchTechName}
     * design for free, gaining every copy still in {@code Player.technologyDeck}
     * ({@code RuleId.RCH_BG_060} routing, no payment). The "use" counterpart to {@code
     * Command.DeclineFreeHeroTechnology}.
     */
    record ResearchFreeHeroTechnology(PlayerId player) implements Command {
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan): {@code player} — still on the open roster —
     * declines the free-research offer. The "may" not exercised counterpart to {@link
     * ResearchFreeHeroTechnology}.
     */
    record DeclineFreeHeroTechnology(PlayerId player) implements Command {
    }

    /**
     * {@code HERO-BW-030} (BW10.8, The Norad II): {@code player} — still on the open {@code
     * Frame.RegroupingFrame.pendingCombatDeckSearch} roster {@code Event.HeroPlaced} opened for him
     * — searches his own Combat-card draw pile for {@code card}, places it in his hand, then
     * reshuffles the remainder. Mandatory (the printed text carries no "may"), unlike {@link
     * ResearchFreeHeroTechnology}, so there is no decline counterpart.
     */
    record SearchCombatDeck(PlayerId player, CardId card) implements Command {
    }

    /**
     * (Tactical Mastery, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.12) {@code
     * player} — still owing tokens since his card resolved ({@code
     * engine.query.LeadershipChoiceQuery#conquestPointTokensOwed}) — places one special
     * conquest-point token in {@code areaIndex} of {@code planet}: any area on the board whose
     * printed conquest-point value is {@code 0} and that holds no such token yet, controlled or not
     * (Decision D8). One command per token; mandatory, so no decline counterpart.
     */
    record PlaceConquestPointToken(PlayerId player, PlanetId planet, int areaIndex) implements Command {
    }

    /**
     * (Return To Aiur, BW11) {@code player} — still on the open {@code Frame.RegroupingFrame
     * .pendingLeadershipCardResolutions} roster his own just-revealed Return To Aiur card opened —
     * first voluntarily destroys {@code destroyedFirst} (his own transports; non-empty only when he
     * cannot place all of the card's transports otherwise), then places one new transport on each
     * of {@code routes} for free ("up to 8": empty is a legal, complete resolution). Each route
     * must exist and hold none of his own transports afterwards ({@code BLD-BG-100}), and the
     * total may not exceed his transport component limit ({@code UNIT-BG-050}).
     */
    record UseReturnToAiur(PlayerId player, Set<TransportId> destroyedFirst, Set<RouteId> routes)
            implements Command {
    }

    /**
     * (Ultimate Sacrifice, BW11) {@code player} — still on the open {@code Frame.RegroupingFrame
     * .pendingLeadershipCardResolutions} roster his own just-revealed Ultimate Sacrifice card
     * opened — destroys {@code sacrificed}, a unit he controls on the board, then destroys every
     * unit in {@code areaIndex} of that unit's own planet. Mandatory (no "may"), so there is no
     * decline counterpart; the roster only ever opens when he has a unit to pay with.
     */
    record UseUltimateSacrifice(PlayerId player, UnitId sacrificed, int areaIndex) implements Command {
    }

    /**
     * (The Will Of The Conclave, BW11) {@code player} — at the head of {@code
     * Frame.PlanningFrame.pending}, listed in its {@code doubleOrderPlacers}, on the second
     * (optional) entry of one of his doubled placement turns — skips that bonus placement.
     */
    record DeclineBonusOrderPlacement(PlayerId player) implements Command {
    }

    /**
     * {@code RuleId.MOB_BG_040}/{@code RuleId.MOB_BG_070}/{@code RuleId.MOB_BG_080}: {@code
     * player} transports his own {@code unit}, currently on some planet other than the open {@code
     * Frame.MobilizeFrame}'s active planet, directly onto {@code destAreaIndex} of that active
     * planet, across {@code route} — legal only while a {@code Frame.MobilizeFrame} for exactly
     * this {@code order} is open for {@code player}; {@code route} must connect both the unit's
     * current planet and the active planet ({@code RuleId.CORE_BG_050}/{@code RuleId.CORE_BG_070}:
     * a transport bridges the two planets a route already connects, regardless of adjacency, and
     * is never itself a combatant — {@code RuleId.CORE_BG_080} — since {@code engine.state.Transport}
     * is never a member of {@code GameState.units()} and so can never be named as a mover here);
     * {@code player} must have a friendly transport already on {@code route} ({@code
     * RuleId.MOB_BG_070}: one transport carries any number of units); and {@code destAreaIndex}
     * is subject to the same destination legality {@code Command.MoveUnit} checks: friendly-or-empty
     * within {@code RuleId.UNIT_BG_010}'s limit, or the order's one enemy area up to its limit plus
     * two ({@code RuleId.MOB_BG_060}/{@code MOB_BG_090}). {@code RuleId.MOB_BG_050} ("units may never
     * leave the active planet") and {@code RuleId.MOB_BG_100}/{@code RuleId.MOB_BG_110}/{@code
     * RuleId.MOB_BG_120} (a z-axis route is adjacency-equivalent to a normal one, regardless of
     * which end a transport sits on or what its arrow color is) hold by construction — there is no
     * field to name a destination other than the active planet, and {@code
     * engine.query.ConstructionQuery.routeConnectsToPlanet}/{@code hasOwnTransportOnRoute} already
     * treat both route kinds identically, with no field anywhere naming a major/minor end or an
     * arrow color. Emits the same {@code Event.UnitMoved} {@code MoveUnit} does — nothing
     * downstream distinguishes how a unit joined Move Units.
     *
     * <p>{@code useOffensiveModule} ({@code RuleId.MOD_BW_140}/{@code RuleId.MOB_BW_135}, BW7.3): claims
     * the Offensive module's override — legal only when {@code player} owns one ({@code
     * Rejection.ModuleNotOwned}) — which, whenever {@code destAreaIndex} contains an enemy base,
     * unconditionally lets this transport ignore an opponent's Limited Orbital Defense ({@code
     * RuleId.MOD_BG_060}) for this move, at the mandatory cost of destroying the transport actually
     * used ({@code Frame.MobilizeFrame} accumulates it; {@code Command.PassMobilizeStep} emits the
     * batch {@code Event.TransportDestroyed} before closing the order). A destination with no enemy
     * base never engages the flag at all, since nothing there could be blocking the move in the
     * first place — no dedicated "used but nothing was blocked" rejection exists.
     */
    record TransportUnit(
            PlayerId player, OrderId order, UnitId unit, RouteId route, int destAreaIndex,
            boolean useOffensiveModule)
            implements Command {

        /** {@code useOffensiveModule} false — every caller except the Offensive module's own use. */
        public TransportUnit(PlayerId player, OrderId order, UnitId unit, RouteId route, int destAreaIndex) {
            this(player, order, unit, route, destAreaIndex, false);
        }
    }

    /**
     * {@code RuleId.MOB_BG_130} — the Terran racial ability **Liftoff**: {@code player} relocates
     * his own {@code base}, currently on the open {@code Frame.MobilizeFrame}'s active planet, to
     * {@code destAreaIndex} of that same planet. Legal only for a {@link engine.catalog.Race#TERRAN}
     * faction, only while a {@code Frame.MobilizeFrame} for exactly this {@code order} is open for
     * {@code player}, and only into a genuinely friendly destination ({@code RuleId.CORE_BG_030}:
     * contains one of {@code player}'s own units or bases and no enemy presence) — unlike {@code
     * Command.MoveUnit}'s friendly-<em>or-empty</em> destination, an empty area is not eligible
     * here, matching the printed ability text ("any friendly area"). {@code RuleId.BLD_BG_130}
     * still caps a player to one base per planet, so at most one base can ever be named on a given
     * active planet.
     */
    record LiftBase(PlayerId player, OrderId order, BaseId base, int destAreaIndex) implements Command {
    }

    /**
     * {@code RuleId.MOB_BG_020}: {@code player} closes out the Move Units step of his open
     * {@code Frame.MobilizeFrame} for {@code order} — the explicit act of moving on, whether or not
     * any {@code Command.MoveUnit} was ever issued this order ({@code MOB-BG-010}'s move being
     * optional, mirroring {@code Command.PassBuildStep}'s own do-nothing case). Move Units is a
     * Mobilize order's only interactive sub-step (unlike Build's fixed three), so this always
     * closes the order out: if Move Units left this player's units coexisting with an enemy's in
     * some area of the planet, this pushes {@code Frame.BattleFrame} and drives it through the
     * battle sequence's own Steps 1–3 ({@code RuleId.MOB_BG_010}/{@code MOB_BG_060}); otherwise it
     * falls straight into the ordinary {@code Event.OrderReturned}/turn-advance tail every other
     * order-resolving command shares.
     */
    record PassMobilizeStep(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code DEF-BW-010}/{@code 020} (BW6, Decision D7): {@code player} — whose turn it currently
     * is in the open {@code Frame.PlanningFrame}'s placement cycle ({@code PLAN-BG-020}), exactly
     * as for an ordinary {@code Command.PlaceOrder} — resolves his one-per-Planning-Phase Defend
     * order token immediately by choosing {@code areaIndex} of {@code planet}, which must already
     * be a genuinely friendly area ({@code ConstructionQuery.isFriendlyArea}; unlike {@code
     * Command.MoveUnit}'s friendly-<em>or-empty</em> destination, an empty area doesn't qualify,
     * matching the printed "in one friendly area"). Refused if {@code player} has already used his
     * one Defend order this Planning Phase ({@code DEF-BW-050}) or if the shared 12-token guard
     * supply ({@code Catalog.guardTokenComponentLimit}) is already exhausted — checked here, before
     * any unit is moved, rather than at the guard token's actual placement, so a doomed Defend
     * order never wastes {@code Command.MoveUnitForDefend}/{@code TransportUnitForDefend} commands.
     * Pushes {@code Frame.DefendFrame}, {@code DEF-BW-030}'s own Move Units sub-step — unlike
     * {@code Command.PlaceOrder}, this does <em>not</em> yet advance {@code Frame.PlanningFrame
     * .pending}: {@code PLAN-BW-055}'s own adopted interpretation keeps {@code player} at the head
     * of the placement cycle for the whole Defend sequence, consuming his turn only once {@code
     * Command.PassDefendMoveUnits} actually closes it out. {@code DEF-BW-050}'s own "never used for
     * the Event-card option" clause holds by construction: nothing here ever creates a real {@code
     * Order}/{@code OrderId} for {@code Command.RevealOrder}/{@code TakeEventCardOption} to name.
     */
    record UseDefendOrder(PlayerId player, PlanetId planet, int areaIndex) implements Command {
    }

    /**
     * {@code DEF-BW-030} (BW6): the Defend order's own narrower sibling of {@code Command.MoveUnit}
     * — {@code player} relocates his own {@code unit}, already on the open {@code Frame.DefendFrame
     * }'s planet, into that frame's own {@code areaIndex} (the area the Defend order was placed
     * in). Unlike an ordinary Mobilize order's Move Units step, there is no destination parameter:
     * {@code DEF-BW-030}'s printed text restricts every move to landing in exactly the chosen area,
     * never any other area of the planet. Subject to the same once-per-order relocation rule
     * {@code MOB-BG-030}'s own gap-fix established ({@code Frame.DefendFrame.movedThisOrder}).
     */
    record MoveUnitForDefend(PlayerId player, UnitId unit) implements Command {
    }

    /**
     * {@code DEF-BW-030} (BW6): the Defend order's own narrower sibling of {@code
     * Command.TransportUnit} — {@code player} transports his own {@code unit}, currently on some
     * other planet, across {@code route} directly into the open {@code Frame.DefendFrame}'s own
     * {@code areaIndex}, exactly as {@code TransportUnit} does for an ordinary Mobilize order
     * (route-connection, friendly-transport-on-route, and Limited Orbital Defense checks all apply
     * verbatim — the last one structurally never fires here, since the destination is friendly by
     * construction, but is left in place for the same code-reuse reason {@code MOB-BG-060}'s own
     * enemy-area clause is harmlessly unreachable from a Defend order too).
     */
    record TransportUnitForDefend(PlayerId player, UnitId unit, RouteId route) implements Command {
    }

    /**
     * {@code DEF-BW-040} (BW6): {@code player} closes out the open {@code Frame.DefendFrame}'s Move
     * Units sub-step — mirrors {@code Command.PassMobilizeStep}'s own "explicit act of moving on,
     * whether or not any move was issued this order." (BW11: when the frame sits above Regrouping
     * Step 8 — Fortified Position's Defend order — the tail below is instead that player's Step 8
     * turn-close, and no Planning roster is marked.) Places a new {@code GuardToken} in the
     * frame's own area and returns the Defend order token to {@code player}'s unused pile ({@code
     * Frame.PlanningFrame.usedDefendOrderThisPhase} gains {@code player}), then — because {@code
     * DEF-BW-030}'s chosen area is friendly by construction — always falls straight into the same
     * turn-advance-or-phase-end tail {@code PlanningDecider.decidePlaceOrder} uses for an ordinary
     * order's last-placement-this-round case, never a battle hand-off.
     */
    record PassDefendMoveUnits(PlayerId player) implements Command {
    }

    /**
     * {@code player} builds {@code count} workers on his revealed Build {@code order}'s active
     * planet ({@code BLD-BG-080}: any number may be built), paying via {@code payment} — a raw
     * worker-to-Resource-card assignment ({@code engine.query.ResourcePaymentQuery}'s input
     * shape), atomic with the construction itself: no partially-paid intermediate state can exist.
     * Legal only while a {@code Frame.BuildFrame} for exactly this {@code order} is open at
     * {@link engine.state.BuildStep#UNITS}. New workers arrive in {@code WorkerPool.unavailable},
     * not {@code available} — they're already spent this round.
     *
     * <p>{@code useSpecialDiscount} ({@code SPO-BG-060}): claims the special Build order's
     * one-resource (one gas or one mineral, the acting player's own choice of which — expressed
     * implicitly by {@code payment}'s own totals, never a separate field) discount off this
     * purchase — legal only once per order, only on an order whose capability resolution counts as
     * special ({@code engine.query.SpecialOrderQuery#executesAsSpecial}, D6/BW5), and only when the
     * discounted total is what {@code payment} actually pays.
     */
    record BuildWorkers(
            PlayerId player, OrderId order, int count, Payment payment, boolean useSpecialDiscount)
            implements Command {
    }

    /**
     * {@code player} builds one transport on {@code route} ({@code BLD-BG-090}: {@code route}
     * must connect to the order's active planet; {@code BLD-BG-100}: at most one of the player's
     * own transports per route), paying via {@code payment}. Legal only while a {@code
     * Frame.BuildFrame} for exactly this {@code order} is open at {@link
     * engine.state.BuildStep#UNITS}.
     *
     * <p>{@code useSpecialDiscount} ({@code SPO-BG-060}): see {@link BuildWorkers}.
     */
    record BuildTransport(
            PlayerId player, OrderId order, RouteId route, Payment payment,
            boolean useSpecialDiscount)
            implements Command {
    }

    /**
     * (Make Do With Little, BW10.11, {@code RuleId.LEAD_BW_050}) {@code player} claims his Build
     * {@code order}'s one free worker — "Each time you execute a Build order, you may build 1 free
     * worker or transport." Same {@code Frame.BuildFrame}/{@link engine.state.BuildStep#UNITS}/
     * friendly-base ({@code BLD-BG-040}) and worker component-limit preconditions as {@link
     * BuildWorkers}, at no cost; legal only while the card is in {@code player}'s play area and
     * this order's free build ({@code Frame.BuildFrame.freeBuildUsed}) is still unclaimed.
     */
    record BuildFreeWorker(PlayerId player, OrderId order) implements Command {
    }

    /**
     * (Make Do With Little, BW10.11, {@code RuleId.LEAD_BW_050}) {@code player} claims his Build
     * {@code order}'s one free transport on {@code route} — the transport half of {@link
     * BuildFreeWorker}'s "1 free worker or transport". Same route ({@code BLD-BG-090}/{@code
     * BLD-BG-100}), friendly-base and transport component-limit preconditions as {@link
     * BuildTransport}, at no cost.
     */
    record BuildFreeTransport(PlayerId player, OrderId order, RouteId route) implements Command {
    }

    /**
     * {@code player} builds one {@code unit} in {@code areaIndex} of the order's active planet
     * ({@code BLD-BG-110}: up to {@code RuleId.UNIT_BG_030}'s unit build limit across however many
     * {@code BuildUnit} commands this order issues, into a friendly-or-empty area), paying via
     * {@code payment}. One unit per command, mirroring {@code PlaceOrder}'s one-order-at-a-time
     * granularity — building several means issuing this command several times while {@code
     * Frame.BuildFrame} stays open at {@link engine.state.BuildStep#UNITS}.
     *
     * <p>{@code destroys} is empty for an ordinary unit; for a tech-required unit ({@code
     * RuleId.BLG_BG_070}) it must name exactly the {@code TechRequiredUnitUnlock.destroyCount()}
     * existing friendly units of {@code TechRequiredUnitUnlock.destroys()}'s type, present in
     * {@code areaIndex}, that {@code RuleId.BLG_BG_090} destroys as this build's additional cost —
     * atomic with the construction itself, mirroring {@code BuildWorkers}/{@code BuildTransport}'s
     * own no-partially-paid-intermediate-state shape.
     *
     * <p>{@code useSpecialDiscount} ({@code SPO-BG-060}): see {@link BuildWorkers}.
     */
    record BuildUnit(
            PlayerId player, OrderId order, UnitDefId unit, int areaIndex, Payment payment,
            Set<UnitId> destroys, boolean useSpecialDiscount)
            implements Command {
    }

    /**
     * (Covert Operations, Conclave Fleet — D11) {@code player} builds {@code unit} — same {@code
     * Frame.BuildFrame}/{@code BuildStep.UNITS}/payment/discount rules as {@code Command.BuildUnit}
     * — but routes it onto {@code card} (one of his own, in his play area, whose printed grant
     * covers {@code unit}'s own type) instead of an area of the order's active planet. Deliberately
     * narrower than {@code BuildUnit}: no tech-required-unit destroy-cost path — "when you build a
     * unit" reads most naturally as ordinary Build-order construction, and no printed card
     * describes redirecting a tech-required unit's own destroy-cost construction this way.
     */
    record BuildUnitOntoLeadershipCard(
            PlayerId player, OrderId order, UnitDefId unit, LeadershipCardId card, Payment payment,
            boolean useSpecialDiscount)
            implements Command {
    }

    /**
     * {@code player} builds one base in {@code areaIndex} of the order's active planet ({@code
     * BLD-BG-120}: the area must already hold a friendly unit; {@code BLD-BG-130}: at most one
     * base per planet, ever; {@code BLD-BG-140}: no enemy base already in {@code areaIndex}),
     * paying via {@code payment}. Legal only while a {@code Frame.BuildFrame} for exactly this
     * {@code order} is open at {@link engine.state.BuildStep#BASE}, and only once per order
     * ({@code BLD-BG-120}).
     *
     * <p>{@code useSpecialDiscount} ({@code SPO-BG-060}): see {@link BuildWorkers}.
     */
    record BuildBase(
            PlayerId player, OrderId order, int areaIndex, Payment payment,
            boolean useSpecialDiscount)
            implements Command {
    }

    /**
     * {@code player} purchases one base upgrade — either a building level ({@code upgrade} names
     * a {@link BuildingDefId}) or a module ({@code upgrade} names a {@link ModuleDefId}), never
     * both in the same command — paying via {@code payment} ({@code BLD-BG-150}: at most one
     * building <em>and</em> one module per order, tracked independently, so this command may be
     * issued up to twice per order — once naming a building, once a module). Legal only while a
     * {@code Frame.BuildFrame} for exactly this {@code order} is open at {@link
     * engine.state.BuildStep#UPGRADES}. {@code BLD-BG-160}: the upgrade applies to all of {@code
     * player}'s bases, present and future — {@code Applier} folds it onto {@code Player}
     * directly, not per-base.
     *
     * <p>{@code useSpecialDiscount} ({@code SPO-BG-060}): see {@link BuildWorkers}.
     */
    record PurchaseBuildingOrModule(
            PlayerId player, OrderId order, Upgrade upgrade, Payment payment,
            boolean useSpecialDiscount)
            implements Command {

        /** Which of the two purchasable upgrade kinds {@code PurchaseBuildingOrModule} names. */
        public sealed interface Upgrade {
            record Building(BuildingDefId id) implements Upgrade {
            }

            record Module(ModuleDefId id) implements Upgrade {
            }
        }
    }

    /**
     * {@code RuleId.RCH_BG_040}: {@code player} draws three Combat cards into hand from his
     * own Combat deck ({@code RuleId.RCH_BG_080}'s reshuffle-on-exhaustion applies verbatim, the
     * same shared helper Battle's own Step 3 draw uses), while the open {@code
     * Frame.ResearchFrame} for {@code order} sits at {@link engine.state.ResearchStep#COMBAT_CARDS}
     * — a single, all-or-nothing action: the frame advances to {@link
     * engine.state.ResearchStep#TECHNOLOGY} the moment this resolves, whether {@code player} draws
     * or instead declines via {@link Command.PassResearchStep}.
     */
    record DrawResearchCombatCards(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code RuleId.RCH_BG_020}: {@code player} declines whichever of the open {@code
     * Frame.ResearchFrame}'s two remaining sub-steps it currently sits at — mirrors {@code
     * Command.PassBuildStep}'s role exactly. Declining {@link engine.state.ResearchStep#COMBAT_CARDS}
     * advances to {@link engine.state.ResearchStep#TECHNOLOGY}; declining {@code TECHNOLOGY} (the
     * order's own last sub-step) closes the order, the same shape {@code PassBuildStep} takes at its
     * own last reachable step.
     */
    record PassResearchStep(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code RuleId.RCH_BG_050}/{@code RCH_BG_060}/{@code RCH_BG_070}: {@code player}
     * purchases every Technology card named {@code techName} from his own {@code
     * Player.technologyDeck}, paying {@code payment} once for all of them, while the open {@code
     * Frame.ResearchFrame} for {@code order} sits at {@link engine.state.ResearchStep#TECHNOLOGY} —
     * {@code RCH-BG-020}'s own last sub-step, so a successful purchase closes the order immediately,
     * the same single-action shape {@link Command.DrawResearchCombatCards} takes at its own step.
     */
    record PurchaseTechnology(PlayerId player, OrderId order, String techName, Payment payment)
            implements Command {
    }

    /**
     * {@code player} voluntarily destroys his own {@code unit} ({@code RuleId.UNIT_BG_070}) —
     * legal any time {@code player} is {@code Frame.ExecutionFrame.current}, independent of
     * whether a {@code Frame.BuildFrame} also happens to be open for him (e.g. to make room under
     * an area's unit limit before a later {@code Command.BuildUnit} in the same Build order — see
     * the {@code UNIT-BG-070} example in {@code docs/rules.md}) — refused outright, though, while
     * any {@code Frame.BattleFrame} sits on the stack at all ({@code UNIT-BG-070}'s own "except
     * during a battle" clause).
     */
    record DestroyUnit(PlayerId player, UnitId unit) implements Command {
    }

    /** {@code player} voluntarily destroys his own {@code base} ({@code RuleId.UNIT_BG_070}); see {@link DestroyUnit}. */
    record DestroyBase(PlayerId player, BaseId base) implements Command {
    }

    /** {@code player} voluntarily destroys his own {@code transport} ({@code RuleId.UNIT_BG_070}); see {@link DestroyUnit}. */
    record DestroyTransport(PlayerId player, TransportId transport) implements Command {
    }

    /**
     * Regrouping Step 8 ({@code RuleId.REGR_BG_140}): {@code player}, whose turn it currently is
     * (clockwise from {@code Flow.firstPlayer}, {@code engine.query.EventCardTurnQuery.currentPlayer}),
     * executes {@code cards} — one or more of his own currently-{@code EventCardLocation.Revealed}
     * cards, resolved together in this same command (deterministic order: as listed). If {@code
     * player} holds one or more "The End Draws Near" cards ({@code RuleId.REGR_BG_160}), {@code
     * cards} must name exactly that mandatory set (he has no real choice about any of them, so
     * there is nothing to gain by spreading their resolution across several commands — see {@code
     * RegroupingDecider}). Otherwise (no mandatory card held), {@code cards} must be non-empty and
     * no larger than {@code engine.query.EventCardTurnQuery#eventCardExecutionLimit} (Versatile
     * Strategy: 2 instead of {@code REGR-BG-140}'s printed 1) — {@code REGR-BG-140}'s
     * "may execute" case. Every other card {@code player} still holds once this command's
     * execution(s) conclude is force-discarded unexecuted ({@code
     * Event.EventCardsDiscardedUnexecuted}), and his Step 8 turn ends.
     *
     * <p>{@code resolutions}: the extra choice a card whose {@code
     * engine.catalog.EventCardEffect} needs beyond "which card" — keyed by the {@code EventCardId}
     * it resolves, present only for a card whose effect actually needs one (a unit/transport gift's
     * own destination). Empty for every card whose effect is read-only (the Strategy family) or
     * needs no data at all.
     */
    record PlayEventCard(PlayerId player, PVector<EventCardId> cards, Map<EventCardId, EventCardResolution> resolutions)
            implements Command {

        /** {@code cards} a single card with no resolution. */
        public PlayEventCard(PlayerId player, EventCardId card) {
            this(player, TreePVector.singleton(card), Map.of());
        }

        /** {@code cards} several cards with no resolution — the shape Versatile Strategy call sites use. */
        public PlayEventCard(PlayerId player, PVector<EventCardId> cards) {
            this(player, cards, Map.of());
        }

        /** A single card whose effect needs {@code resolution} — the shape unit-gift call sites use. */
        public PlayEventCard(PlayerId player, EventCardId card, EventCardResolution resolution) {
            this(player, TreePVector.singleton(card), Map.of(card, resolution));
        }
    }

    /**
     * Regrouping Step 8 ({@code RuleId.REGR_BG_140}): {@code player}, whose turn it currently is,
     * declines to execute any of his currently-held Event cards — all of them are force-discarded
     * unexecuted ({@code Event.EventCardsDiscardedUnexecuted}) and his turn ends. Refused outright
     * ({@code RuleId.REGR_BG_160}) if {@code player} holds one or more "The End Draws Near" cards —
     * those must be played, never declined.
     */
    record DeclineEventCards(PlayerId player) implements Command {
    }

    /**
     * Regrouping Step 8 continuation (Accelerated Progress, {@code RuleId.REGR_BG_140}): {@code
     * player} finishes executing {@code card} — the one card currently sitting at {@code
     * EventCardLocation.DrawnForImmediateExecution(player)}, drawn by an earlier {@code
     * PlayEventCard}'s own recursive effect ({@code Event.EventCardDrawnForImmediateExecution}) but
     * not yet resolved. Split into its own command, rather than folded into the same atomic {@code
     * PlayEventCard} that drew it, specifically because {@code card}'s identity is genuinely
     * unknowable to any caller before the draw already happened — unlike every other recursive
     * design ({@code PlayEventCard}'s own Javadoc), whose nested target is always something the
     * resolving player can already see (an opponent's public {@code InPlayArea} card, or one of his
     * own other held cards). Refused ({@code Rejection.NoRecursiveEventCardResolutionPending}) if
     * {@code player} owes no such resolution, or {@code card} doesn't name the one he does; refused
     * ({@code Rejection.RecursiveEventCardResolutionMustBeResolvedFirst}) is instead what an
     * ordinary {@code PlayEventCard}/{@code DeclineEventCards} gets while this is pending — Step 8
     * stays paused on {@code player} until it resolves. {@code resolutions} is the same shape
     * {@code PlayEventCard#resolutions} uses, keyed by {@code card} itself (if its own effect needs
     * one) or whichever further card its own recursion reaches into.
     */
    record ResolveDrawnEventCard(PlayerId player, EventCardId card, Map<EventCardId, EventCardResolution> resolutions)
            implements Command {

        /** {@code card} needs no resolution of its own. */
        public ResolveDrawnEventCard(PlayerId player, EventCardId card) {
            this(player, card, Map.of());
        }
    }

    /**
     * (Industrial Strategy) The start-of-Regrouping-Phase choice {@code
     * EventCardEffect.OffersConquestPointForResourceCostAtRegroupingOpen} offers: {@code player} —
     * still on the open {@code Frame.RegroupingFrame.pendingStrategyChoices} roster and holding
     * {@code card} as his active Strategy card — pays {@code payment} (the printed 1 mineral + 1
     * gas, via the same worker-to-Resource-card mechanism every other purchase uses) to gain 1
     * conquest point.
     */
    record UseIndustrialStrategy(PlayerId player, EventCardId card, Payment payment)
            implements Command {
    }

    /**
     * (Progressive Strategy) The start-of-Regrouping-Phase choice {@code
     * EventCardEffect.OffersEventCardDrawAtRegroupingOpen} offers: {@code player} draws the top
     * card of the Event deck ({@code Event.EventCardDrawn}, the same shape every other Event-card
     * draw already uses).
     */
    record UseProgressiveStrategy(PlayerId player, EventCardId card) implements Command {
    }

    /**
     * (Specialized Strategy) The start-of-Regrouping-Phase choice {@code
     * EventCardEffect.OffersCombatCardRecoveryAtRegroupingOpen} offers: {@code player} chooses up
     * to the printed maximum of his own Combat cards, from either his discard pile or his draw
     * pile, and adds them to his hand.
     */
    record UseSpecializedStrategy(PlayerId player, EventCardId card, PSet<CardId> cards) implements Command {
    }

    /**
     * {@code player} — still on the open {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} roster — declines his own active Strategy
     * card's start-of-Regrouping-Phase choice (Industrial/Progressive/Specialized Strategy),
     * leaving state unchanged beyond removing him from the roster.
     */
    record DeclineStrategyChoice(PlayerId player, EventCardId card) implements Command {
    }

    /**
     * (Adaptive Strategy) {@code EventCardEffect.OffersDrawTwoChooseOneFromDeck}'s own
     * "draw 2, look at them" half: in place of an ordinary {@code Command.PlaceCombatCardFromDeck},
     * {@code player} — whichever side {@code Frame.BattleFrame.awaiting} currently names, holding
     * {@code card} as his active (persistent, not consumed by this use) Adaptive Strategy card —
     * draws two standard Combat cards (via the same singleton reinforcement-skip cascade {@code
     * PlaceCombatCardFromDeck} already uses, run twice) into {@code
     * Frame.BattleFrame.pendingAdaptiveDraw}, awaiting {@code Command.ChooseAdaptiveStrategyCard}
     * to name which of the two is actually played.
     */
    record UseAdaptiveStrategy(PlayerId player, OrderId order, int skirmishIndex, EventCardId card)
            implements Command {
    }

    /**
     * (Adaptive Strategy) {@code EventCardEffect.OffersDrawTwoChooseOneFromDeck}'s own
     * "choose 1 to play and 1 to discard" half: {@code player} names {@code chosen} — one of the
     * two candidates {@code Command.UseAdaptiveStrategy} drew into {@code
     * Frame.BattleFrame.pendingAdaptiveDraw} — to place in the skirmish; the other is discarded.
     */
    record ChooseAdaptiveStrategyCard(PlayerId player, OrderId order, int skirmishIndex, CardId chosen)
            implements Command {
    }

    /**
     * Regrouping Step 9 ({@code RuleId.REGR_BG_180}): {@code player} discards {@code cards} — his
     * own choice, from his current Combat-card hand — to his discard pile. Legal only while {@code
     * player} is still on the open {@code Frame.RegroupingFrame.owesDiscard} roster (someone
     * already at or under his hand limit has nothing to discard and isn't on it at all). May take
     * more than one command to bring an especially large hand down to the limit — a player remains
     * on the roster, and may submit this again, until his hand is at or under it; a single
     * correctly-sized submission is the common case. {@code cards} may be empty (a legal no-op).
     */
    record DiscardCombatCards(PlayerId player, Set<CardId> cards) implements Command {
    }

    /**
     * (Storage Facilities, {@code RuleId.RES_BW_105}) {@code player} — the card's own holder, still
     * on the open {@code Frame.RegroupingFrame.pendingResourceTokenChoices} roster — claims this
     * Regrouping Phase's own token grant, choosing the type distribution himself: {@code
     * tokens.values()} must sum to no more than {@code min(Player.workerPool.available,
     * LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase
     * #maxPerRegroupingPhase)}. Gates {@code RegroupingDecider}'s own Steps 1–7 cascade until
     * resolved, the same "computed once, at the moment the phase begins" shape {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} already establishes — since the worker-retrieval
     * step (Step 4) that would otherwise change the cap hasn't run yet by the time this is legal,
     * reading {@code Player.workerPool.available} live at decide time already reflects the correct
     * "at the start of the Regrouping Phase" count with no separate snapshot needed.
     */
    record ChooseRegroupingResourceTokens(PlayerId player, Map<ResourceType, Integer> tokens) implements Command {
    }

    /**
     * (Riches Of Aiur, cites {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code player} —
     * the card's own holder, still on the open {@code Frame.RegroupingFrame.pendingUndepleteChoices}
     * roster — "undepletes" up to {@code LeadershipCardEffect
     * .UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion#maxCardsPerRegroupingPhase}
     * of his own currently-{@code PARTIALLY_DEPLETED} Resource cards, stepping each back down to
     * {@code Depletion.NONE}; {@code cards} may be empty (a legal decline — the printed text is
     * "you may"). Gates {@code RegroupingDecider}'s own Step 10 (the round's close) until resolved.
     */
    record UndepleteResourceCards(PlayerId player, PSet<ResourceCardId.AreaResourceCardId> cards)
            implements Command {
    }

    /**
     * {@code GAL-BG-030}/{@code 040}/{@code 050}/{@code 060}/{@code 070}: {@code player}, whose
     * turn it currently is ({@code
     * engine.query.SetupQuery.currentPlanetPlacer} — seating order in round 1, reverse seating
     * order in round 2, {@code RoundQuery.reverseSeatingOrder}), places one of his two still-in-
     * hand planets, {@code planet}. {@code attachment} is {@code Optional.empty()} only for the
     * very first placement of the game ({@code GAL-BG-030}'s center planet, pinned at the
     * derived-position origin with a fixed gauge orientation, {@code Side.NORTH}, since nothing
     * yet constrains it and nothing needs to store the choice either way); every later placement
     * must name one ({@code GAL-BG-050}), anchoring the new planet immediately in the direction of
     * {@code existingPlanetPrintedSide} — one of {@code existingPlanet}'s own printed connectors,
     * pre-rotation, exactly like {@code newPlanetPrintedSide} — after {@code decide} rotates it
     * into the galaxy's compass frame using {@code existingPlanet}'s own already-derived
     * orientation ({@code engine.query.GalaxyPlacementQuery#derivePlacements}/{@code #compassSide}).
     * The new planet's own reciprocal compass side is always the geometric opposite of that
     * derived compass direction under the engine's fixed galaxy-wide direction-vector convention,
     * so it is derived, never a second field — but *which of the new planet's own printed
     * connectors* ends up facing that direction is a genuine player choice ({@code
     * newPlanetPrintedSide}, {@code GAL-BG-050}'s "any position/**orientation**"), since a
     * planet's printed layout is a fixed pattern, not a fungible slot count: the rest of that
     * layout rotates rigidly along with this choice, determining which of {@code GAL-BG-060}'s
     * forced extra routes actually result. {@code decide} auto-detects and folds those forced
     * routes to any other already-placed planet the resulting position happens to be grid-adjacent
     * to (and whose own printed layout has a matching open connector) — the player never names
     * those.
     */
    record PlacePlanet(PlayerId player, PlanetId planet, Optional<Attachment> attachment) implements Command {

        /**
         * Anchors {@code PlacePlanet}'s new planet to {@code existingPlanetPrintedSide} of {@code
         * existingPlanet}, using {@code newPlanetPrintedSide} for the new planet's side of the
         * join — both are printed connectors (an {@code engine.catalog.PlanetDef#connectorSides}
         * member) in their own tile's reference frame, before rotation; neither is ever a compass
         * side. {@code decide} is the only place either gets rotated into the galaxy's shared
         * compass frame — for {@code existingPlanetPrintedSide}, using {@code existingPlanet}'s own
         * already-derived orientation; for {@code newPlanetPrintedSide}, deriving the new planet's
         * orientation from this same choice.
         */
        public record Attachment(PlanetId existingPlanet, Side existingPlanetPrintedSide, Side newPlanetPrintedSide) {
        }
    }

    /**
     * {@code GAL-BG-030}/{@code 040}/{@code 080}: {@code player} founds his base in {@code
     * areaIndex} of {@code planet} — legal only while {@code Frame.SetupFrame.pendingBaseDecision}
     * currently names exactly this {@code (player, planet)} pair (his own most recent {@code
     * PlacePlanet}, unresolved). Automatically claims every Resource card printed on {@code
     * planet} ({@code GAL-BG-130}) as part of the same event, non-depleted side up — no separate
     * command or step for the claim, a pure side effect of founding the base.
     */
    record PlaceBase(PlayerId player, PlanetId planet, int areaIndex) implements Command {
    }

    /**
     * {@code GAL-BG-030}/{@code 040}: {@code player} declines to found a base on the
     * planet he just placed — legal only in round 1 ({@code Frame.SetupFrame.pendingBaseDecision}
     * naming {@code player}, {@code SetupStep.PLACE_PLANETS_ROUND_1}); refused in round 2, where
     * {@code GAL-BG-080} makes the decision mandatory for anyone who still has no base.
     */
    record DeclineBasePlacement(PlayerId player) implements Command {
    }

    /**
     * {@code GAL-BG-090}/{@code 100}/{@code 110}: {@code player}, whose turn it currently is
     * ({@code engine.query.SetupQuery.currentZAxisRoutePlacer} — seating order from {@code
     * Flow.firstPlayer}, {@code GAL-BG-100}), places his one z-axis route's {@code majorEnd} on any
     * currently open connector slot of one planet and its {@code minorEnd} on any currently open
     * slot of a different planet ({@code GAL-BG-110}). Unlike {@link PlacePlanet}, a z-axis
     * connection carries no 2D-adjacency meaning at all ({@code GAL-BG-090}'s own wording never
     * mentions position) — both endpoints' {@code side} are given directly in each planet's own
     * *printed* frame (the same frame {@code RouteEndpoint#side} always stores), with no compass
     * rotation/{@code engine.query.GalaxyPlacementQuery#derivePlacements} call involved at all. Only
     * ever legal while at least one legal (majorEnd, minorEnd) pair exists for {@code player}
     * somewhere on the table — {@code GAL-BG-120}'s "not enough slots for both ends" case is not
     * something this command can express failing: when no legal pair exists at all, {@code
     * SetupDecider.resolveAutoSteps} folds {@code Event.ZAxisRouteUnplaceable} automatically instead
     * of waiting on a command, the same "forced outcome of board state, not a player's illegal
     * choice" reasoning elimination's own forced discards use.
     */
    record PlaceZAxisRoute(PlayerId player, RouteEndpoint majorEnd, RouteEndpoint minorEnd) implements Command {
    }

    /**
     * {@code GAL-BG-140}/{@code GAL-BG-160}: {@code player} — currently {@code
     * engine.query.SetupQuery.currentStartingForcesPlacer} — places every unit in his faction's
     * starting roster ({@code FactionSheetQuery.of(catalog, player.faction(), ...).startingUnits()})
     * onto areas of the planet holding his base, one entry per {@code unitAreaIndexes}, index-aligned
     * with the roster's own fixed order (never player-named per unit, unlike {@code
     * Command.BuildUnit} — the roster's composition is catalog data, not a choice), plus his single
     * starting transport on {@code transportRoute}, a navigation route already connected to that
     * planet. {@code GAL-BG-150}'s worker-pool grant is not a player choice at all, so it carries no
     * field here — {@code decide} computes it from {@code FactionSheetDef.startingWorkers()} and
     * folds it onto the same
     * event as an automatic side effect, the same "no separate command for an automatic grant"
     * shape {@code Command.PlaceBase}'s Resource-card claim already established.
     */
    record PlaceStartingForces(PlayerId player, List<Integer> unitAreaIndexes, Optional<RouteId> transportRoute)
            implements Command {

        public PlaceStartingForces(PlayerId player, List<Integer> unitAreaIndexes, RouteId transportRoute) {
            this(player, unitAreaIndexes, Optional.of(transportRoute));
        }
    }

    /**
     * {@code RuleId.CBT_BG_040}/{@code RuleId.KEY_BG_080} (Step 4): {@code
     * player} — who must be the open {@code Frame.BattleFrame}'s {@code attacker}, the only side who
     * arranges front-line pairings — pairs his own {@code attackerUnit} against the {@code
     * defender}'s own {@code defenderUnit}, both currently sitting unpaired and front-line-eligible
     * in the contested area ({@code engine.query.BattleQuery.unpairedUnits} — {@code KEY-BG-080}
     * excludes Assist units from this pool entirely, unless {@code KEY-BG-100}'s all-Assist
     * exception applies to that unit's own side). May be issued any number of times while {@code
     * BattleStep.ESTABLISH_SKIRMISHES} is open, freely interleaved with {@code
     * Command.UnpairSkirmish} — nothing is committed until {@code Command.ConfirmArrangement}
     * closes the step. One pairing per command, the same one-at-a-time granularity {@code
     * Command.MoveUnit}/{@code BuildUnit} already establish, deliberately avoiding a single
     * bundled command over the factorial arrangement space.
     */
    record PairSkirmish(PlayerId player, OrderId order, UnitId attackerUnit, UnitId defenderUnit)
            implements Command {
    }

    /**
     * {@code RuleId.CBT_BG_040} (Step 4): {@code player} — the open {@code
     * Frame.BattleFrame}'s {@code attacker} — undoes the pairing currently sitting at {@code
     * skirmishIndex} of {@code Frame.BattleFrame.skirmishes}, freeing both of its units to be
     * re-paired by a later {@code Command.PairSkirmish} or left as supporting units once {@code
     * Command.ConfirmArrangement} closes the step. Skirmishes are addressed positionally, so
     * removing one shifts every later index down by one.
     */
    record UnpairSkirmish(PlayerId player, OrderId order, int skirmishIndex) implements Command {
    }

    /**
     * {@code RuleId.CBT_BG_050} (Step 4): {@code player} — the open {@code
     * Frame.BattleFrame}'s {@code attacker} — closes {@code BattleStep.ESTABLISH_SKIRMISHES},
     * refused unless the current pairing is already maximal ({@code
     * engine.query.BattleQuery#arrangementComplete}: as many skirmishes exist as the smaller
     * side's own front-line-eligible unit count, {@code KEY-BG-080}/{@code KEY-BG-100} folded in).
     * Opens {@code BattleStep.ASSIGN_SUPPORT} with the attacker awaited first ({@code
     * RuleId.BTL_BG_060}).
     */
    record ConfirmArrangement(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code RuleId.CBT_BG_080}/{@code RuleId.CBT_BG_090} (Step 5): {@code player} — whichever
     * side the open {@code Frame.BattleFrame.awaiting} currently names — assigns his own {@code
     * supportingUnit}, currently sitting unpaired (not a front-line unit) in the contested area, to
     * the skirmish at {@code skirmishIndex}. {@code CBT-BG-090}: any skirmish may be named,
     * regardless of which side's front-line unit sits there. Freely revisable like {@code
     * Command.PairSkirmish} — interleave with {@code Command.UnassignSupport} until {@code
     * Command.ConfirmSupport} closes this side's half of the step.
     */
    record AssignSupport(PlayerId player, OrderId order, UnitId supportingUnit, int skirmishIndex)
            implements Command {
    }

    /**
     * {@code RuleId.CBT_BG_090} (Step 5): {@code player} — whichever side {@code
     * Frame.BattleFrame.awaiting} currently names — undoes a prior {@code Command.AssignSupport}
     * for his own {@code supportingUnit}, freeing it to be reassigned to a different skirmish or
     * left unassigned. See {@link AssignSupport}.
     */
    record UnassignSupport(PlayerId player, OrderId order, UnitId supportingUnit) implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_060}/{@code RuleId.CBT_BG_070} (Step 5): {@code player} —
     * whichever side {@code Frame.BattleFrame.awaiting} currently names — declares his own support
     * assignment complete, refused unless every one of his own units in the contested area that
     * isn't already a front-line unit has been assigned to some skirmish ({@code
     * engine.query.BattleQuery#supportAssignmentComplete}). The attacker's confirmation hands
     * {@code awaiting} to the defender, who must confirm in turn (even with nothing of his own to
     * assign — {@code RuleId.CBT_BG_100}'s "normally only one side has supporting units" is only an
     * observation, never a constraint this command enforces: nothing here ever refuses a side for
     * having supporting units when the other side does too, and {@code KEY-BG-090} Assist can
     * genuinely leave both sides with leftover units simultaneously, so both sides always confirm
     * explicitly regardless); the defender's confirmation closes {@code BattleStep.ASSIGN_SUPPORT}
     * and opens {@code BattleStep.PLACE_COMBAT_CARDS}, awaiting whichever side goes first there
     * ({@code RuleId.BTL_BG_070}, normally the attacker).
     */
    record ConfirmSupport(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code RuleId.MOD_BW_120}/{@code RuleId.BTL_BW_065} (Step 5, Brood War): {@code player} —
     * the open {@code Frame.BattleFrame}'s own defender, and only while genuinely defending, never
     * as attacker — switches {@code unitA} and {@code unitB}, two of his own non-Assist units
     * ({@code Rejection.UnitHasAssist}) each currently front-line or supporting in a *different*
     * skirmish, into each other's position (front-line for front-line, support for support, or one
     * of each). Switching a unit into a skirmish's front-line is refused unless that skirmish's own
     * opposing front-line unit has the printed capability to target it ({@code
     * engine.rules.CombatValueRules#canTarget}, {@code BTL-BW-065}'s own restriction). Refused
     * unless {@code player} has built a Defensive module ({@code Rejection.ModuleNotOwned}) and
     * hasn't already spent this battle's own one use ({@code ModuleDef.componentCount} == 1: one
     * physical module, one switch). Doesn't advance {@code frame.awaiting()} or {@code
     * frame.step()} — freely usable, once, alongside {@code Command.AssignSupport}/{@code
     * UnassignSupport} for as long as Step 5 still awaits the defender, per {@code
     * docs/brood-war-plan.md}'s BW7.1 research (any time from Step 4's own close onward).
     */
    record UseDefensiveModule(PlayerId player, OrderId order, UnitId unitA, UnitId unitB) implements Command {
    }

    /**
     * {@code RuleId.CBT_BG_120}/{@code RuleId.BTL_BG_070} (Step 6): {@code player} —
     * whichever side the open {@code Frame.BattleFrame.awaiting} currently names — places {@code
     * card}, a {@code CardDef.CombatCard.Standard} currently in his own hand, face-down as the
     * mandatory base card of the skirmish at {@code skirmishIndex}. Rejected if that skirmish
     * already holds a standard card of his own ({@code CBT-BG-120}: exactly one). Freely revisable
     * via {@code Command.UnplaceCombatCard} until {@code Command.ConfirmCardPlacement} closes this
     * side's half of the step, the same incremental shape arrangement and support already
     * establish.
     */
    record PlaceStandardCard(PlayerId player, OrderId order, int skirmishIndex, CardId card) implements Command {
    }

    /**
     * {@code RuleId.CBT_BG_130} (Step 6): {@code player} places {@code card}, a {@code
     * CardDef.CombatCard.Reinforcement} currently in his own hand, alongside the skirmish at
     * {@code skirmishIndex}'s own standard card — rejected unless that standard card is already
     * placed, came from hand rather than the deck ({@code RuleId.BTL_BG_080}'s "may not add a
     * reinforcement card from hand to a card played from the deck"), and no reinforcement is
     * already there ({@code CBT-BG-130}'s "at most one").
     */
    record PlaceReinforcementCard(PlayerId player, OrderId order, int skirmishIndex, CardId card)
            implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_080}/{@code RuleId.BTL_BG_120} (Step 6): {@code player} plays the
     * top card of his own Combat deck face-down as the skirmish at {@code skirmishIndex}'s standard
     * card — rejected if that skirmish already holds a standard card of his. A card revealed as a
     * reinforcement is discarded and another drawn in its place automatically ({@code
     * BTL-BG-120}'s singleton cascade), with no further player input, until a standard card is
     * drawn; at most one card is ever played this way per skirmish.
     */
    record PlaceCombatCardFromDeck(PlayerId player, OrderId order, int skirmishIndex) implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_070} (Step 6): {@code player} pulls his own previously placed
     * {@code slot} card back out of the skirmish at {@code skirmishIndex}, freeing it to be
     * replaced or left off entirely before {@code Command.ConfirmCardPlacement} closes this side's
     * half of the step. A hand-placed card returns to his hand; one from {@code
     * Command.PlaceCombatCardFromDeck} returns unseen to the top of its deck ({@code
     * RuleId.BTL_BG_080}), unless a player has already seen it.
     */
    record UnplaceCombatCard(PlayerId player, OrderId order, int skirmishIndex, CombatCardSlot slot)
            implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_070}/{@code RuleId.CBT_BG_120} (Step 6): {@code player} —
     * whichever side {@code Frame.BattleFrame.awaiting} currently names — declares his own Step 6
     * card placement complete, rejected unless every one of his own skirmishes holds a standard
     * card ({@code engine.query.BattleQuery#cardPlacementComplete}). Whichever side placed first
     * this Step 6 confirming hands off to the other side (normally the attacker, or the
     * Advanced-Reconnaissance-user's own opponent if that ability is active); the other side
     * confirming closes {@code BattleStep.PLACE_COMBAT_CARDS} and opens {@code
     * BattleStep.RESOLVE_SKIRMISHES}.
     */
    record ConfirmCardPlacement(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_130} (Step 7): {@code player} — the open {@code
     * Frame.BattleFrame}'s {@code attacker}, the only side who chooses resolution order — resolves
     * the not-yet-resolved skirmish at {@code skirmishIndex} next. Rejected while a different
     * skirmish's own resolution is still mid-way through any Step 7 facet ({@code
     * Frame.BattleFrame.pending} present) — {@code BTL-BG-140}'s three sub-steps finish
     * one skirmish before another may begin. Reveals both sides' cards ({@code BTL-BG-150}),
     * computes final values ({@code BTL-BG-160}…{@code 190}), and destroys/discards immediately
     * when neither side needs a supporting-unit target choice — the common case, the same
     * "single correctly-sized submission is the common case" shape {@code Command.
     * DiscardCombatCards} already establishes.
     */
    record ResolveSkirmish(PlayerId player, OrderId order, int skirmishIndex) implements Command {
    }

    /**
     * {@code RuleId.GVF_BG_040} (Step 7 sub-step c): {@code player} — the controller of the
     * supporting units being targeted, named by {@code Frame.BattleFrame.pending}'s own
     * {@code awaitingTargetChoice} — destroys his own {@code target}, one of the candidates {@code
     * Command.ResolveSkirmish} already found (his front-line unit couldn't be targeted, but {@code
     * target} and possibly others of his own supporting units in the skirmish at {@code
     * skirmishIndex} could be). Once every side named in {@code awaitingTargetChoice} has chosen, the
     * skirmish's destruction and discard finalize together ({@code Event.SkirmishResolved}).
     */
    record ChooseSkirmishTarget(PlayerId player, OrderId order, int skirmishIndex, UnitId target)
            implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_300}/{@code RuleId.BTL_BG_310} (Step 9): {@code player} — named
     * by the open {@code Frame.BattleFrame.pendingRetreat}'s own {@code side} — moves {@code
     * units}, exactly as many of his own units currently in the contested area as {@code
     * pendingRetreat.requiredCount()} names ({@code BTL-BG-290}'s mandatory full retreat, or
     * {@code BTL-BG-260}'s narrower excess-only one, his own choice of which), together to a
     * single destination: {@code destAreaIndex} of the active planet if {@code route} is empty, or
     * {@code destAreaIndex} of whichever planet sits on {@code route}'s far end from the active
     * planet otherwise — reusing {@code engine.query.ConstructionQuery.routeConnectsToPlanet}/
     * {@code hasOwnTransportOnRoute}/{@code otherEndOfRoute} exactly as {@code Command.
     * TransportUnit} does for its own cross-planet move. The destination must be friendly-or-empty
     * ({@code engine.query.ConstructionQuery.isFriendlyOrEmptyArea}); {@code units} are listed in
     * the order {@code player} wants them prioritized — as many as fit within the destination's
     * own printed unit limit retreat there ({@code Event.UnitMoved}), and any beyond that capacity
     * are destroyed instead ({@code BTL-BG-310}, {@code Event.UnitDestroyed}). Once resolved, the
     * battle closes ({@code Event.BattleConcluded}) and the order returns as usual. Never offered
     * at all when no legal destination exists anywhere for {@code side} — {@code BattleDecider}
     * destroys the required units directly instead the instant Step 9 opens.
     */
    record Retreat(PlayerId player, OrderId order, List<UnitId> units, Optional<RouteId> route, int destAreaIndex)
            implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_260}/{@code RuleId.BTL_BG_310} (Step 9): {@code player} — named by the
     * open {@code Frame.BattleFrame.pendingExcessUnitLoss}'s own {@code side} — destroys {@code
     * units}, exactly as many of his own units in the contested area as {@code requiredCount}
     * names, his own choice of which. What stays must fit the area's unit limit. The battle then
     * closes as it does after {@link Retreat}.
     */
    record DestroyExcessUnits(PlayerId player, OrderId order, List<UnitId> units) implements Command {
    }

    /**
     * {@code RuleId.INST_BW_050} (Step 9 close-out, BW9.15's Infest Command Center): {@code
     * player} — named by the open {@code Frame.BattleFrame.pendingInstallationSwapOffer}'s own
     * {@code holder} — accepts the offer: {@code target}, the one opposing base {@code
     * engine.query.ConstructionQuery.enemyBaseInArea} names in the contested area, is destroyed
     * ({@code Event.BaseDestroyed}) and replaced with one of {@code player}'s own Infested Command
     * Center installations ({@code Event.InstallationSwapUsed}). The battle then closes exactly as
     * it would have without the offer ({@code Event.BattleConcluded}, the order returns as usual).
     */
    record UseInfestCommandCenterSwap(PlayerId player, OrderId order, BaseId target) implements Command {
    }

    /**
     * {@code RuleId.INST_BW_050} (Step 9 close-out, BW9.15's Infest Command Center): {@code
     * player} declines the open {@code Frame.BattleFrame.pendingInstallationSwapOffer}; neither the
     * opposing base nor {@code player}'s own installation count changes, and the battle closes as
     * usual. Mirrors {@code Command.DeclineRecharge}'s own accept/decline shape.
     */
    record DeclineInfestCommandCenterSwap(PlayerId player, OrderId order) implements Command {
    }

    /**
     * {@code BTL-BG-210} (Spawn Broodling's own end-of-Destroy-Units-step ability): {@code
     * player} — the side opposing whichever side the open {@code Frame.BattleFrame.pending}'s own
     * {@code awaitingEndOfDestroyChoice} names — destroys his own {@code
     * target}, one of the printed-type-restricted ground units {@code
     * engine.reduce.decider.BattleDecider} recomputes as eligible (front-line or supporting, present
     * in the skirmish, not already destroyed). Mirrors {@code Command.ChooseSkirmishTarget}'s own
     * shape exactly, scoped to this later, separate trigger rather than {@code GVF-BG-040}'s.
     */
    record ChooseEndOfDestroyUnitsCasualty(PlayerId player, OrderId order, int skirmishIndex, UnitId target)
            implements Command {
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage): {@code player} — named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCollateralDamageChoice} for his side, the
     * ability's own owner (unlike {@code Command.ChooseEndOfDestroyUnitsCasualty}'s opponent-chooses
     * shape) — resolves {@code choice}, one of {@code engine.command.CollateralDamageChoice}'s three
     * variants, against {@code engine.reduce.decider.SkirmishResolutionDecider}'s freshly recomputed
     * candidate set (an enemy base/installation present in the area, or the opposing side currently
     * having a worker assigned to the area's own Resource card).
     */
    record ChooseCollateralDamageTarget(PlayerId player, OrderId order, int skirmishIndex, CollateralDamageChoice choice)
            implements Command {
    }

    /**
     * F13 (docs/brood-war-plan.md §6, BW8.6): {@code player} — the side opposing whichever side the
     * open {@code Frame.BattleFrame.pending}'s own {@code awaitingForcedDestroyChoice} names —
     * destroys his own {@code target}, one of {@code
     * engine.reduce.decider.SkirmishResolutionDecider}'s freshly recomputed candidates: every one of
     * his own units currently in the contested area ({@code engine.query.BattleQuery
     * .unitsInContestedArea}) matching the triggering {@code Ability
     * .ForcesOpponentToDestroyMatchingUnit}'s own {@code UnitPredicate}, not already destroyed.
     * Mirrors {@code Command.ChooseEndOfDestroyUnitsCasualty}'s own opponent-chooses shape, scoped
     * to the whole battle rather than one skirmish.
     */
    record ChooseForcedDestroyTarget(PlayerId player, OrderId order, int skirmishIndex, UnitId target)
            implements Command {
    }

    /**
     * {@code RuleId.KEY_BG_020} (Cloaking): {@code player} — named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} for his side —
     * withdraws his own cloaked-and-undetected unit from the battle, moving it to {@code
     * destAreaIndex} of the active planet. The destination must be friendly-or-empty and other than
     * the contested area itself ({@code engine.query.ConstructionQuery.isFriendlyOrEmptyArea}), and
     * stay within its own printed unit limit. Once every side named in {@code awaitingWithdrawal}
     * has resolved (this or {@code Command.DeclineCloakWithdrawal}), this skirmish's resolution
     * continues.
     */
    record WithdrawCloakedUnit(PlayerId player, OrderId order, int skirmishIndex, int destAreaIndex)
            implements Command {
    }

    /**
     * {@code RuleId.KEY_BG_020} (Cloaking): {@code player} — named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingCloakWithdrawal} for his side —
     * declines to withdraw his own cloaked-and-undetected unit, which is destroyed. Mirrors {@code Command.
     * WithdrawCloakedUnit}'s own resolution-continuation shape.
     */
    record DeclineCloakWithdrawal(PlayerId player, OrderId order, int skirmishIndex) implements Command {
    }

    /**
     * {@code RuleId.KEY_BW_270} (Recharge, BW8.5): {@code player} — named by the open {@code
     * Frame.BattleFrame.pending}'s own {@code awaitingRechargeChoice} for his side, the grant's own
     * owner — accepts the recharge {@code engine.event.Event.RechargeChoiceAwaited} named: the
     * about-to-be-discarded card returns to his hand instead, and the granting play-area
     * Technology's depletion token is spent for the rest of this Action Phase. Mirrors {@code
     * Command.WithdrawCloakedUnit}'s own accept/decline resolution-continuation shape.
     */
    record UseRecharge(PlayerId player, OrderId order, int skirmishIndex) implements Command {
    }

    /**
     * {@code RuleId.KEY_BW_270} (Recharge, BW8.5): {@code player} declines the recharge {@code
     * engine.event.Event.RechargeChoiceAwaited} named; the card simply discards normally once
     * {@code Event.SkirmishResolved} folds, and the granting Technology's depletion token is left
     * unspent — free to trigger again later the same Action Phase. Mirrors {@code
     * Command.DeclineCloakWithdrawal}'s own shape.
     */
    record DeclineRecharge(PlayerId player, OrderId order, int skirmishIndex) implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2, Observers/Scanner Sweep): {@code player} — whichever
     * side the open {@code Frame.BattleFrame.awaiting} currently names — uses the start-of-battle
     * ability on {@code ability}, one of his own owned {@code Player.playAreaTechnologies}. {@code
     * payment} is his worker-to-Resource-card assignment for a resource-costed ability (Observers'
     * {@code Ability.GrantsBattleWideDetectorForCost}: 1 gas); empty for a free one (Scanner Sweep's
     * {@code Ability.GrantsBattleWideDetectorForCardReturn}, whose own cost is returning {@code
     * ability} to the Technology deck instead). Legal at most once per player per battle ({@code
     * BTL-BG-030}'s own cap) — using or {@code Command.PassStartOfBattleAbilities} hands {@code
     * awaiting} to the other side, or advances Step 2 into Step 3 if the defender was the one who
     * just acted.
     */
    record UseStartOfBattleAbility(PlayerId player, OrderId order, CardId ability, Payment payment)
            implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2, D4/BW9.9 — Charon Boosters/Leg Enhancements): {@code
     * player} — the side named by {@code Frame.BattleFrame.pending}'s own {@code
     * PendingBattleDecision.StartOfBattleForcedDestroy.abilityOwner}'s opponent — destroys {@code
     * target}, one of his own units the triggering {@code Ability.ForcesOpponentToDestroyMatchingUnit}
     * matches. Mirrors {@code Command.ChooseForcedDestroyTarget}'s own opponent-chooses shape, but
     * needs no {@code skirmishIndex}: Step 2 precedes Step 5's skirmish arrangement, so the pause is
     * scoped to the whole battle by construction rather than by an explicit {@code
     * CandidateScope.BATTLE} read. Resolving this hands {@code awaiting} onward exactly as {@code
     * Command.UseStartOfBattleAbility}'s own tail does.
     */
    record ChooseStartOfBattleForcedDestroyTarget(PlayerId player, OrderId order, UnitId target)
            implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2, Consume): {@code player} — whichever side {@code
     * Frame.BattleFrame.awaiting} currently names — uses the start-of-battle ability on {@code
     * ability} (Zerg's Consume, only usable with a Defiler present in the contested area),
     * destroying {@code unitToDestroy} — one of his own units currently there — or, if empty, a
     * worker from his Worker Pool, to draw three Combat cards ({@code Ability.
     * DestroyForCombatCards}). Mirrors {@code Command.UseStartOfBattleAbility}'s own turn-handoff.
     */
    record UseConsume(PlayerId player, OrderId order, CardId ability, Optional<UnitId> unitToDestroy)
            implements Command {
    }

    /**
     * {@code RuleId.BTL_BG_030} (Step 2): {@code player} — whichever side {@code
     * Frame.BattleFrame.awaiting} currently names — declines every start-of-battle ability
     * available to him this battle (Step 2 is entirely optional, per its own printed "may"). Hands
     * {@code awaiting} to the other side, or advances Step 2 into Step 3 (Draw Combat Cards) if the
     * defender was the one who just passed.
     */
    record PassStartOfBattleAbilities(PlayerId player, OrderId order) implements Command {
    }

    /**
     * (Step 2, Advanced Reconnaissance/Flawless Defense Plan/Flawless Attack Plan): {@code
     * player} — whichever side {@code Frame.BattleFrame.awaiting} currently names — discards
     * {@code card}, one of his own currently {@code EventCardLocation.InPlayArea} Event cards, to
     * use its printed start-of-battle ability. Mirrors {@code Command.UseStartOfBattleAbility}'s
     * own turn-handoff and {@code BTL-BG-030}'s "one such ability per player per battle" cap — using
     * this or {@code Command.UseRetreatEventCard} counts the same as using a Technology-card
     * ability. A single command shape covers all three designs (unlike {@code UseConsume}'s own
     * split from {@code UseStartOfBattleAbility}) since none of the three needs any further
     * player-chosen data beyond which card to discard.
     */
    record UseEventCardStartOfBattleAbility(PlayerId player, OrderId order, EventCardId card) implements Command {
    }

    /**
     * {@code BTL-BW-035}/{@code DEF-BW-060} (BW6, Step 2; gap-fix, see {@code
     * docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md}): {@code player} — the open
     * {@code Frame.BattleFrame}'s own defender — discards {@code token}, one of his own {@code
     * GuardToken}s sitting in the contested area, to gain +2 health in each skirmish of the battle.
     * Unlike {@code Command.UseEventCardStartOfBattleAbility}/{@code UseStartOfBattleAbility}/{@code
     * UseHeroStartOfBattleAbility}, this is <em>not</em> one of {@code BTL-BG-030}'s shared-slot
     * "start of battle" abilities: it doesn't consume the one-ability-per-player cap, doesn't
     * require {@code Frame.BattleFrame.awaiting} to name this player's side, and doesn't advance
     * the turn cursor — legal for the defender at any point while Step 2 is still open, in addition
     * to their own ordinary shared-slot action. {@code DEF-BW-060}'s own "may not be combined with
     * any other health-bonus ability" (a second guard token, or Flawless Defense Plan) is enforced
     * by an explicit check ({@code Rejection.HealthBonusAlreadyGranted}), symmetric regardless of
     * which source is used first — see {@code
     * engine.reduce.decider.BattleAbilityDecider#hasActiveHealthBonus}. Because the guard-token
     * window closes with Step 2 itself, a defender who wants both must discard the token before
     * using/passing their own normal slot.
     */
    record UseGuardToken(PlayerId player, OrderId order, GuardTokenId token) implements Command {
    }

    /**
     * {@code HERO-BW-030} (Step 2): {@code player} — whichever side {@code
     * Frame.BattleFrame.awaiting} currently names — uses {@code hero}'s own printed start-of-battle
     * clause, one of his own units currently in the contested area carrying a hero token from a
     * Leadership card granting such a clause. Names a {@code UnitId} instead of a {@code CardId} the
     * way {@code Command.UseGuardToken} names a {@code GuardTokenId}, and — unlike {@code
     * UseGuardToken} since its own gap-fix — genuinely does share {@code BTL-BG-030}'s "one such
     * ability per player per battle" cap and turn-handoff: Zeratul's own {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} prints "At the start of a battle:", the same
     * phrasing a Technology card's own {@code BTL-BG-030} ability uses, so it consumes the slot
     * exactly like one. Always free, since it prints no cost.
     *
     * <p>Jim Raynor's own {@code Ability.GrantsBattleWideBonus} clause is <em>not</em> reachable
     * through this command at all (gap-fix, see {@code
     * docs/plans/gap-fix-raynor-automatic-bonus-plan.md}): unlike Zeratul, his printed text ("when
     * it is present at the start of a battle, receive +1 attack in each skirmish") carries no
     * optionality — no "At the start of a battle:" imperative, no "may" — so it isn't one of {@code
     * BTL-BG-030}'s Step-2 abilities at all. It's granted automatically instead, the instant the
     * battle opens ({@code BattleDecider#battleInitEvents}), with no player decision and no cost.
     * Naming Raynor here is refused with {@code Rejection.NotAHeroStartOfBattleAbility}, the same
     * rejection a hero with no Step-2 clause at all gets (Fenix, The Norad II, Gantrithor).
     */
    record UseHeroStartOfBattleAbility(PlayerId player, OrderId order, UnitId hero) implements Command {
    }

    /**
     * (Step 2, Retreat): {@code player} — whichever side {@code Frame.BattleFrame.awaiting}
     * currently names — discards {@code card}, one of his own currently {@code
     * EventCardLocation.InPlayArea} Retreat cards, canceling the battle before Step 3's Combat-card
     * draw ever happens. Every one of his own units in the contested area moves to {@code
     * destAreaIndex} of the same planet (the card's own "on the same planet" text, unlike {@code
     * Command.Retreat}'s own Step 9 route option) — friendly-or-empty, with any beyond its own unit
     * limit destroyed instead.
     *
     * <p>{@code units} is {@code player}'s own priority order for which units survive when the
     * destination can't take them all (ui-browser#97): either empty (the engine's default, {@code
     * BattleQuery.unitsInContestedArea}'s own order) or every one of his units in the contested
     * area exactly once, in the order he wants them kept — the same priority-list shape {@code
     * Command.Retreat.units} already uses. A unit the destination's own area restriction excludes
     * ({@code RuleId.UNIT_BW_015}: a ground unit never enters a flying-only area, or vice versa)
     * cannot retreat and is destroyed ({@code BTL-BG-310}), taking up none of the capacity; a
     * destination that admits none of his units is refused outright ({@code
     * Rejection.AreaRestrictsUnitType}). A {@code null} {@code units} (an older client's JSON that
     * omits the field) reads as empty.
     */
    record UseRetreatEventCard(
            PlayerId player, OrderId order, EventCardId card, int destAreaIndex, List<UnitId> units)
            implements Command {
        public UseRetreatEventCard {
            units = units == null ? List.of() : List.copyOf(units);
        }

        /** The engine's default survivor order — every pre-ui-browser#97 call site's shape. */
        public UseRetreatEventCard(PlayerId player, OrderId order, EventCardId card, int destAreaIndex) {
            this(player, order, card, destAreaIndex, List.of());
        }
    }

    /**
     * {@code KEY-BG-130} (Recall): after Move Units closes on the open {@code
     * Frame.MobilizeFrame}, {@code player} moves {@code unit} — one of his own units on any planet,
     * not just the active one — to {@code destAreaIndex} of the active planet, an area that must
     * contain one of his own Arbiters (the card's own printed destination condition, checked
     * directly rather than via {@code ConstructionQuery.isFriendlyOrEmptyArea}, since an owned
     * Arbiter there already implies a friendly area). Legal at most once per Mobilize order ({@code
     * Frame.MobilizeFrame.recallUsed}), and only for a player who owns Recall in his {@code
     * Player.playAreaTechnologies}.
     */
    record UseRecall(PlayerId player, OrderId order, UnitId unit, int destAreaIndex) implements Command {
    }

    /**
     * {@code RuleId.KEY_BG_190} (Step 8): {@code player} — {@code
     * engine.query.BattleQuery#affectedPlayer} for the open {@code
     * Frame.BattleFrame.triggeredSplash}'s own current head ({@code
     * engine.query.BattleQuery#nextSplashEntry}'s {@code KEY-BG-190}/{@code KEY-BG-200} priority
     * order) — destroys his own {@code target}, one of {@code
     * engine.query.BattleQuery#splashCasualtyCandidates}'s own recomputed pool for it (his own
     * surviving units in the contested area matching the entry's own type/icon restriction). Never
     * offered for an entry with no eligible candidate at all — {@code BattleDecider} resolves that
     * one automatically instead ({@code KEY-BG-200}'s own "as many as possible").
     */
    record ChooseSplashCasualty(PlayerId player, OrderId order, UnitId target) implements Command {
    }

    /**
     * {@code RuleId.SPO_BG_090}/{@code SPO_BG_100}/{@code SPO_BG_110}: {@code player}
     * resolves a special Research order's own either/or micro-step, open only while {@code
     * Frame.ResearchFrame} sits at {@link engine.state.ResearchStep#SPECIAL_CAPABILITY} — reached
     * only once an order whose capability resolution counts as special ({@code
     * engine.query.SpecialOrderQuery#executesAsSpecial}, D6/BW5) has already resolved its ordinary
     * Step 3 (by purchase or by {@code Command.PassResearchStep} decline), and before {@code
     * RCH-BG-070}'s reshuffle-eligible
     * cards are considered settled. {@code SpecialResearchCapability#DRAW_EVENT_CARD} (option A) is
     * always legal and takes no {@code card} ({@code Optional.empty()}); {@code TECH_CARD_TO_HAND}
     * (option B) requires naming one member of {@code Frame.ResearchFrame.purchasedCombatDeckCards}
     * — refused ({@code Rejection.NoTechnologyPurchasedThisOrder}) if that set is empty, or ({@code
     * Rejection.InvalidTechCardChoice}) if {@code card} doesn't name one of its members. A purchased
     * design's several physical copies are not fungible (e.g. Yamato Gun's two copies carry
     * different attack values), so which one moves to hand is a genuine player choice, not one the
     * engine can make on the player's behalf.
     */
    record ChooseSpecialResearchCapability(
            PlayerId player, OrderId order, SpecialResearchCapability choice, Optional<CardId> card)
            implements Command {
    }

    /**
     * (Preemptive Action) The Planning-phase-open choice {@code
     * engine.catalog.EventCardEffect.GrantsBonusOrderAtPlanningPhaseOpen} offers: {@code player} —
     * still on the open {@code Frame.PlanningFrame.pendingPreemptiveActionChoices} roster and
     * holding {@code card} as his active Preemptive Action card — discards it to place one bonus
     * order of {@code type} on {@code planet} (a fifth order this round, per the card's own printed
     * text), subject to every ordinary placement rule ({@code RuleId.PLAN_BG_040}/{@code
     * PLAN_BG_015}/{@code RCH_BG_010}/{@code SPO_BG_020}) but outside {@code Frame
     * .PlanningFrame#pending}'s own four-order schedule entirely.
     */
    record UsePreemptiveAction(PlayerId player, EventCardId card, OrderType type, boolean special, PlanetId planet)
            implements Command {
    }

    /**
     * {@code player} — still on the open {@code
     * Frame.PlanningFrame.pendingPreemptiveActionChoices} roster — declines his own active
     * Preemptive Action card's start-of-Planning-Phase choice, leaving state unchanged beyond
     * removing him from the roster (the card itself is not discarded — it remains available to use
     * in a later Planning Phase).
     */
    record DeclinePreemptiveAction(PlayerId player) implements Command {
    }

    /**
     * (Unexpected Action) The Planning-phase-close choice {@code
     * engine.catalog.EventCardEffect.GrantsBonusOrderAtPlanningPhaseClose} offers: {@code player} —
     * still on the open {@code Frame.PlanningFrame.pendingUnexpectedActionChoices} roster and
     * holding {@code card} as his active Unexpected Action card — discards it to place one bonus
     * order of {@code type} on {@code planet} (the fifth order this round, per the card's own
     * printed text), subject to the same ordinary placement rules {@code
     * Command.UsePreemptiveAction} checks. Opens {@code Event.ExecutionPhaseBegan} in the same
     * command if this was the last player left on the roster.
     */
    record UseUnexpectedAction(PlayerId player, EventCardId card, OrderType type, boolean special, PlanetId planet)
            implements Command {
    }

    /**
     * {@code player} — still on the open {@code
     * Frame.PlanningFrame.pendingUnexpectedActionChoices} roster — declines his own active
     * Unexpected Action card's end-of-Planning-Phase choice; mirrors {@code
     * Command.DeclinePreemptiveAction} (the card is not discarded), and likewise opens {@code
     * Event.ExecutionPhaseBegan} in the same command if this was the roster's last entry.
     */
    record DeclineUnexpectedAction(PlayerId player) implements Command {
    }

    /**
     * (Khala Devotee, BW10.13) {@code player} — still on the open {@code
     * Frame.PlanningFrame.pendingOrderStackRotationChoices} roster — takes the bottom order token of
     * {@code planet}'s order stack and places it on top ({@code PLAN-BG-080}). Any non-empty stack
     * qualifies, whoever's tokens it holds; a one-token stack is a legal no-op (Decision D10).
     * Opens {@code Event.ExecutionPhaseBegan} in the same command if this was the roster's last
     * entry.
     */
    record RotateOrderStack(PlayerId player, PlanetId planet) implements Command {
    }

    /**
     * {@code player} — still on the open {@code Frame.PlanningFrame.pendingOrderStackRotationChoices}
     * roster — declines Khala Devotee's optional end-of-Planning rotation this round; likewise opens
     * {@code Event.ExecutionPhaseBegan} if this was the roster's last entry.
     */
    record DeclineOrderStackRotation(PlayerId player) implements Command {
    }

    /**
     * (Double Time) {@code player} — {@code Frame.ExecutionFrame.current}, with {@code
     * order} currently revealed for him ({@code RuleId.EXEC_BG_030}) — discards {@code card}, his
     * own currently {@code EventCardLocation.InPlayArea} Double Time card, immediately before
     * resolving {@code order}: every worker currently on one of his Resource cards moves back to
     * his Worker Pool's available count. Legal any time between {@code Command.RevealOrder} and
     * whichever of {@code Command.ExecuteOrder}/{@code TakeEventCardOption} the player picks next —
     * neither of those two commands is otherwise affected by this one.
     */
    record UseDoubleTime(PlayerId player, OrderId order, EventCardId card) implements Command {
    }

    /**
     * (Desperate Measures, BW11) {@code player} — {@code Frame.ExecutionFrame.current}, with
     * {@code order}, one of his gold (special) order tokens, currently revealed for him ({@code
     * RuleId.EXEC_BW_055}) — discards {@code card}, his own currently {@code
     * EventCardLocation.InPlayArea} Desperate Measures card, to execute {@code order} exactly as
     * {@code Command.ExecuteOrder} would, except that {@code RuleId.SPO_BW_035}'s Special Order
     * Pool gate is skipped and the token returns to his unused orders instead of the pool. A
     * stand-in for {@code ExecuteOrder}, not a prelude to it: everything after the leading {@code
     * Event.DesperateMeasuresUsed} is what {@code ExecuteOrder} itself would have emitted.
     */
    record UseDesperateMeasures(PlayerId player, OrderId order, EventCardId card) implements Command {
    }

    /**
     * (Disposable Special Orders, {@code RuleId.VAR_BW_170}) {@code player} — {@code
     * Frame.ExecutionFrame.current}, with {@code order}, one of his gold order tokens, currently
     * revealed — executes it exactly as {@code Command.ExecuteOrder} would, whether or not his
     * Special Order Pool has room, and loses the token for the rest of the game.
     */
    record ExecuteOrderRemovingToken(PlayerId player, OrderId order) implements Command {
    }

    /**
     * (Survival, {@code RuleId.VAR_BW_200}) {@code player} takes the resource tokens {@code
     * Frame.RegroupingFrame.owedResourceTokens} owes him in place of conquest points. {@code tokens}
     * must add up to the whole amount owed; how it splits between minerals and gas is his choice.
     * Legal at any time in the Regrouping Phase, which cannot end before he has taken them.
     */
    record TakeOwedResourceTokens(PlayerId player, Map<ResourceType, Integer> tokens) implements Command {
    }

    /**
     * {@code RuleId.SCEN_BW_080}: {@code player}, executing Mobilize {@code order}, has {@code unit}
     * pick up {@code item} lying in the area the unit is in.
     */
    record PickUpScenarioItem(PlayerId player, OrderId order, ScenarioItem item, UnitId unit) implements Command {
    }

    /**
     * {@code player} gives up, at any time before the game is over, whoever's turn it is. The side
     * left alone wins at once ({@code RuleId.WIN_BG_080}). Otherwise he is eliminated ({@code
     * RuleId.WIN_BG_100}) and his pieces leave the board, as soon as no order, battle or Regrouping
     * Phase is open; until then he still owes the decisions it asks of him. Not among the {@code
     * legalCommands}, so that nobody who picks from them gives up by chance.
     */
    record Forfeit(PlayerId player) implements Command {
    }

    /**
     * {@code RuleId.VAR_BG_150}: undoes {@code player}'s last move, if {@code GameState.undoPoints}
     * still holds one of his. Not among the {@code legalCommands}, so that nobody who picks from them
     * goes back and forth.
     */
    record Undo(PlayerId player) implements Command {
    }

    /**
     * {@code RuleId.VAR_BG_160}: {@code player}, an AI, chooses his faction after everybody else; with
     * {@code last} false he is back in seating order, because a person has taken the seat. Legal until he
     * has chosen, whoever's turn it is. For whoever hosts the game and for the AI itself, and not among
     * the {@code legalCommands}.
     */
    record MoveFactionChoice(PlayerId player, boolean last) implements Command {
    }

    /** {@code RuleId.SCEN_BW_410}: the Event cards {@code player} takes into Desperate Alliance. */
    record ChooseScenarioEventCards(PlayerId player, Set<EventCardId> cards) implements Command {
    }

    /**
     * {@code RuleId.SCEN_BW_440}: {@code player}, executing special Research {@code order}, pays 1 gas
     * to take the Bunker {@code card} from his Combat deck or discard pile into his hand.
     */
    record RepairBunker(PlayerId player, OrderId order, CardId card, Payment payment) implements Command {
    }
}
