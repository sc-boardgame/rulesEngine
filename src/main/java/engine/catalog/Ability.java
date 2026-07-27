package engine.catalog;

import engine.state.CombatCardSlot;
import java.io.Serializable;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * A card's printed special ability, expressed as typed data rather than code
 * (docs/plans/m9-combat-cards-keywords-plan.md's Decision 1): {@code cardText} (see {@link
 * CardDef}) stays the human-authored ground truth, and each card's {@code Ability} list is
 * hand-transcribed against it. A sealed hierarchy rather than a {@code CustomAbility(cardId)}
 * escape hatch, because {@link CatalogExporter} exports the catalog to clients and a Java handler
 * object can never be exported, whereas typed data can — and because it keeps every dispatcher
 * that consumes abilities exhaustively {@code switch}-able, so a new variant fails the build until
 * every consumer handles it.
 *
 * <p>M9.1 introduced only the one variant needed to stand up {@code engine.effect}'s value
 * pipeline with zero behavior change. M9.2 gives {@link Gain} its full {@code KEY-BG-110}/
 * {@code KEY-BG-070} shape ({@link GainCondition}, an AND-list of primitive gates) and wires
 * {@code CardDef}/{@code TechnologyOutcome} to actually carry ability data.
 */
public sealed interface Ability extends Serializable {

    /**
     * {@code RuleId.KEY_BG_110} **Gain**: a flat bonus to a side's final attack and/or health,
     * applying only if every one of {@code conditions} holds (empty = unconditional). {@code
     * RuleId.KEY_BG_070} **vs.** is one such condition ({@link GainCondition.OpposingFrontLineType}),
     * not a separate {@code Ability} variant — see {@link GainCondition}'s own Javadoc for why.
     * Contributes to {@code BTL-BG-160} term (2)/(3): the standard card's own special-ability
     * bonus, or a reinforcement card's bonus.
     */
    record Gain(int attackBonus, int healthBonus, PVector<GainCondition> conditions) implements Ability {

        /** Unconditional — the shape every M9.1 call site used before {@link GainCondition} existed. */
        public Gain(int attackBonus, int healthBonus) {
            this(attackBonus, healthBonus, TreePVector.empty());
        }
    }

    /**
     * {@code RuleId.KEY_BG_050}/{@code RuleId.KEY_BG_060} **Cancel** (M9.3, Hallucination/EMP
     * Shockwave): sends the opponent's own card in {@code target} to his discard pile and its
     * effects are ignored — {@code CombatCardSlot.STANDARD} (Hallucination: the opponent must play
     * a new one) or {@code CombatCardSlot.REINFORCEMENT} (EMP Shockwave: simply omitted, being
     * optional). {@code target} reuses {@code engine.state.CombatCardSlot} rather than a duplicate
     * catalog-local enum — a plain two-value vocabulary type, the same kind of {@code engine.state}
     * reference {@link CardDef}'s own {@code CardId} key already makes, not a dependency on any
     * state record or logic. {@code KEY-BG-060}: whichever side's own card carries this resolves
     * before the other's, attacker first — {@code engine.effect} dispatch order, not a field here.
     */
    record Cancel(CombatCardSlot target) implements Ability {
    }

    /**
     * {@code BTL-BG-210}'s own timing card, Zerg's three Scourge standard cards (M9.3): "End of the
     * Destroy Units Step: if your front-line unit was not destroyed, destroy it; if that happens and
     * your opponent's front-line unit is flying, it is also destroyed." No fields — every printed
     * copy is identical, and the unit-type/self-destruct shape is fixed rather than parameterized,
     * per Decision 1's "every genuine one-off gets its own record variant" (this is that decision's
     * own named example). The printed "this does not trigger any Splash Damage abilities" clause
     * needs no code yet — nothing splash-related exists until M9.7.
     */
    record Scourge() implements Ability {
    }

    /**
     * {@code BTL-BG-210}'s own timing card, Zerg's Spawn Broodling reinforcement (M9.3): "End of the
     * Destroy Units step: your opponent must choose and destroy one of his [listed] ground units in
     * this skirmish." {@code eligibleTargets} is the printed enumerated unit list (never {@code
     * UnitIconSet.any()} in the shipped data) — restricted to {@code UnitType.GROUND} at resolution
     * time, not encoded here, since the restriction is a fixed part of this ability's own printed
     * text rather than a second field.
     */
    record SpawnBroodling(UnitIconSet eligibleTargets) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_020} **Cloaking** (M9.4, Burrow/Cloaking Field): every one of the
     * card-playing side's own units in this skirmish (front-line or supporting) whose type matches
     * {@code targets} gains cloaking — see {@link engine.reduce.decider.BattleDecider}'s own
     * destroy-or-withdraw handling for how a cloaked unit's would-be destruction resolves
     * ({@code RuleId.KEY_BG_030}).
     */
    record GrantsCloaking(UnitIconSet targets) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_040} **Detector** (M9.4, Ensnare/Psionic Storm/Plague): the card-playing
     * side has a detector-capable unit present in this skirmish, canceling every one of the
     * opposing side's own {@link GrantsCloaking} abilities for this skirmish. No fields: every
     * shipped card grants Detector to its whole side rather than to a specifically-listed unit set,
     * unlike {@link GrantsCloaking}'s own printed icon list.
     */
    record GrantsDetector() implements Ability {
    }

    /**
     * {@code RuleId.GVF_BG_020} capability stripping (M9.4, Lockdown): every one of the
     * <em>opposing</em> side's own units in this skirmish (front-line or supporting) whose type
     * matches {@code targets} loses the named capabilities for the rest of the skirmish — distinct
     * from {@link StripsGroundCapabilityExcept} (Dark Swarm), which is exemption- rather than
     * inclusion-listed and applies to both sides at once.
     */
    record StripsOpposingCapability(UnitIconSet targets, boolean ground, boolean air) implements Ability {
    }

    /**
     * {@code RuleId.GVF_BG_020} capability stripping (M9.4, Dark Swarm): every unit in this
     * skirmish, either side, whose type does <em>not</em> match {@code exempt} loses its ground
     * attack capability for the rest of the skirmish (air capability, if any, is untouched).
     */
    record StripsGroundCapabilityExcept(UnitIconSet exempt) implements Ability {
    }

    /**
     * {@code RuleId.GVF_BG_060} support nullification (M9.4, Ensnare): every one of the
     * <em>opposing</em> side's own supporting units in this skirmish contributes nothing to his
     * final attack/health total, regardless of the unit's own printed support value or capability.
     */
    record NullifiesOpposingSupport() implements Ability {
    }

    /**
     * {@code RuleId.BTL_BG_160} absolute override (M9.4, Stasis Field): both sides' final attack
     * value in this skirmish becomes 0 — health is untouched. Symmetric by design: whichever side's
     * card carries this, it applies to both sides identically, so no field distinguishes "mine" from
     * "theirs".
     */
    record SetsBothAttackToZero() implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_120} (M9.5): after this card is used and would otherwise go to its
     * owner's discard pile ({@code BTL-BG-230}), it returns to his Technology deck instead —
     * Increased Carrier/Reaver Capacity, Nuke. No fields: every printed copy behaves identically.
     */
    record ReturnsToTechnologyDeck() implements Ability {
    }

    /**
     * {@code BTL-BG-030} (M9.5, Observers): a start-of-battle ability paid for with {@code cost}
     * (Observers: 1 gas) rather than free — grants Detector to every one of the player's own units
     * for the rest of the battle (every skirmish, not just one — {@code
     * engine.reduce.decider.BattleDecider}'s own {@code Frame.BattleFrame.battleWideDetector},
     * distinct from a per-skirmish card's {@link GrantsDetector}).
     */
    record GrantsBattleWideDetectorForCost(Cost cost) implements Ability {
    }

    /**
     * {@code BTL-BG-030} (M9.5, Scanner Sweep): a start-of-battle ability paid for by returning
     * this very card to the owner's Technology deck (not a printed {@code KEY-BG-120} keyword —
     * the card's own ability text names the cost directly) — the same whole-battle Detector grant
     * as {@link GrantsBattleWideDetectorForCost}.
     */
    record GrantsBattleWideDetectorForCardReturn() implements Ability {
    }

    /**
     * {@code BTL-BG-030} (M9.5, Consume): usable only if the player has a unit matching {@code
     * requiredUnitPresent} (a Defiler) anywhere in the contested area; destroys one of the
     * player's own units there, or a worker from his Worker Pool (the command's own choice of
     * target — see {@code Command.UseConsume}), to draw {@code cardsDrawn} Combat cards.
     */
    record DestroyForCombatCards(UnitIconSet requiredUnitPresent, int cardsDrawn) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_020}/{@code KEY_BG_130} (M9.5, Cloaking Field — Protoss): unlike {@link
     * GrantsCloaking}'s unconditional per-card grant, this play-area technology's own printed
     * condition applies only in a skirmish where one of the player's own <em>supporting</em> units
     * is {@code requiredSupportingUnit} (an Arbiter) — every one of his own units matching {@code
     * targets} (every non-Arbiter unit) then gains cloaking for that skirmish.
     */
    record GrantsCloakingIfSupportingUnitPresent(UnitDefId requiredSupportingUnit, UnitIconSet targets)
            implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_040}/{@code KEY_BG_130} (M9.5, Parasite): unlike {@link
     * GrantsDetector}'s unconditional per-card grant, this play-area technology's own printed
     * condition ("Your Queen units gain Detector") applies only in a skirmish where one of the
     * player's own units (front-line or supporting) matches {@code requiredUnit} (a Queen) —
     * {@code KEY-BG-040}'s "one such unit suffices" then grants the whole side Detector.
     */
    record GrantsDetectorIfUnitPresent(UnitIconSet requiredUnit) implements Ability {
    }

    /**
     * (Parasite): unlike {@link ForcesOpponentCardsFirstFaceUp}'s whole-battle, whole-side grant,
     * this play-area technology's own printed condition ("when you are the defender... your
     * opponent must play his Combat cards faceup in skirmishes containing your Queen unit(s)")
     * applies only in a skirmish where one of this ability's owner's own units (front-line or
     * supporting) matches {@code requiredUnit} (a Queen), and only while the owner is currently
     * the battle's defender — forcing the opposing side to place every Combat card face-up in
     * that one skirmish specifically, rather than the whole battle. Classified at {@code
     * engine.effect.HookPoint#CARD_PLAY_CONSTRAINTS}, the same hook {@link
     * ForcesOpponentCardsFirstFaceUp} uses, but read directly off the owner's own {@code
     * Player.playAreaTechnologies} at each card-placement site rather than a stored {@code
     * Frame.BattleFrame} flag, since "which skirmish" can't be known in advance the way a
     * whole-battle grant can.
     */
    record ForcesOpponentCardsFaceUpIfUnitPresent(UnitIconSet requiredUnit) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_080} **Assist** (M9.6): every one of the card-owning player's own units
     * matching {@code targets} is always a supporting unit and never a front-line one ({@code
     * engine.query.BattleQuery#hasAssist}), for as long as this play-area technology stays in
     * {@code Player.playAreaTechnologies}. Unlike a per-skirmish card's own {@link GrantsCloaking}/
     * {@link GrantsDetector}, this must be known before {@code BattleStep.ESTABLISH_SKIRMISHES}
     * (Step 4) even opens — well before any Combat card is placed or revealed (Steps 6–7) — so a
     * permanent play-area technology, already owned when the battle begins, is the only source
     * shape this ability's own timing allows; a per-skirmish card could never grant it in time to
     * affect formation. No shipped base-game card carries this ability
     * (docs/plans/m9-combat-cards-keywords-plan.md's M9.6 "As implemented" note records the search);
     * {@code KEY-BG-080}/{@code 090}/{@code 100} and {@code BTL-BG-290}'s exception are implemented
     * and tested against a synthetic fixture regardless, the same as every other rule ID this
     * project holds to 100% coverage independent of whether real card data currently exercises it.
     */
    record GrantsAssist(UnitIconSet targets) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_140}…{@code KEY_BG_220} **Splash damage** (M9.7): accumulates across the
     * battle rather than resolving within its own skirmish ({@code KEY-BG-140}) — classified at
     * {@code engine.effect.HookPoint#ON_UNIT_DESTROYED}, evaluated by {@code
     * engine.reduce.decider.BattleDecider} once a skirmish's Destroy Units step concludes. Triggers
     * ({@code KEY-BG-150}) when the card-playing side has destroyed at least one opposing unit in
     * that skirmish's own Destroy Units step (tracked via {@code engine.state.Skirmish.
     * splashTriggeredBy}, which — per {@code KEY-BG-220} — also credits a cloaked unit's own
     * withdraw-or-stay decision, since cloaking only lets the unit escape the physical destruction,
     * not the trigger) — unless {@code triggersWithoutDestruction} (Plague's own override) makes it
     * unconditional. {@code restriction}/{@code eligibleTargets} are {@code KEY-BG-180}'s own printed
     * type gate and the real data's per-card narrower icon list (defaulting to {@code
     * UnitIconSet.any()} when the card prints no further restriction). {@code conditions} reuses
     * {@link GainCondition}'s own AND-list vocabulary (e.g. {@code OwnFrontLineIs} for "if your
     * front-line unit is an Archon, gain..."), evaluated by {@code engine.effect.ValuePipeline.
     * conditionsHold} the same way a {@link Gain}'s own conditions are — gating whether the ability
     * is even active in a given skirmish, independent of whether it goes on to trigger. {@code
     * requiresOpposingLacksDetector} (M9.8, Spider Mines) is a distinct, narrower gate from {@code
     * conditions}: "if none of your opponent's units in this skirmish have the Detector ability"
     * reads the <em>opposing</em> side's own active Detector grants (including a whole-battle one,
     * {@code BTL-BG-030}'s Observers/Scanner Sweep) rather than anything {@link GainCondition}'s
     * own vocabulary already expresses (which reads only the card-playing side's own facts) — kept
     * as its own boolean rather than a new {@code GainCondition} variant so {@code
     * engine.effect.ValuePipeline#conditionsHold} never needs a skirmish's full battle context
     * (whole-battle Detector state) just for this one card's own gate.
     */
    record Splash(
            SplashRestriction restriction, UnitIconSet eligibleTargets, boolean triggersWithoutDestruction,
            PVector<GainCondition> conditions, boolean requiresOpposingLacksDetector)
            implements Ability {

        /** Unconditional, ordinary trigger, no further icon restriction — the shape most splash-bearing cards use. */
        public Splash(SplashRestriction restriction) {
            this(restriction, UnitIconSet.any(), false, TreePVector.empty(), false);
        }

        /** Unconditional, ordinary trigger, restricted to {@code eligibleTargets} — Terran/Zerg's "can only destroy a..." cards. */
        public Splash(SplashRestriction restriction, UnitIconSet eligibleTargets) {
            this(restriction, eligibleTargets, false, TreePVector.empty(), false);
        }
    }

    /**
     * {@code BTL-BG-210}'s own timing card (M9.7, Nuke): "End of the Destroy Units Step: If your
     * front-line unit was not destroyed, then your opponent must destroy two additional units at the
     * end of the Splash Damage step." Mirrors {@link Scourge}'s own trigger condition exactly (the
     * card-playing side's own front-line unit survived this skirmish) but its consequence reaches
     * into Step 8 instead of resolving immediately — {@code engine.state.TriggeredSplash.
     * ExtraCasualty}, an unrestricted, cardless casualty obligation (unlike {@link Splash}, no
     * printed type/icon restriction and no card to discard once resolved — Nuke's own card is
     * already accounted for by its own {@link ReturnsToTechnologyDeck}), is what {@code
     * BattleDecider} schedules twice rather than destroying anything itself.
     */
    record NukeExtraCasualties() implements Ability {
    }

    /**
     * {@code RuleId.MOD_BG_040} (M10.3, Air Support module — Cloaking Detector): unlike {@link
     * GrantsDetector}'s unconditional per-card grant, this module's own printed condition ("all of
     * the player's units in the same area as one of his bases gain the detector ability") applies
     * only in a skirmish fought in an area where the module's owner controls a base — the same
     * {@code ConstructionQuery.hasFriendlyBaseInArea} gate {@code GainCondition.
     * OwnBaseInBattleArea} already reads for Bunker/Shield Battery/Sunken Colony's own {@link Gain},
     * consulted directly by {@code engine.reduce.decider.BattleDecider#hasActiveDetector} since
     * this ability carries no {@link GainCondition} list of its own (it isn't a {@link Gain}). No
     * fields: every faction's Air Support module grants the same thing.
     */
    record GrantsDetectorIfOwnBaseInArea() implements Ability {
    }

    /**
     * (M11.1, Flawless Defense/Attack Plan): a start-of-battle Event card ability, discarded to
     * grant {@code attackBonus}/{@code healthBonus} flat, unconditional, to every one of the
     * player's own skirmishes for the rest of the battle — the same {@code BTL-BG-160} term (2)/(3)
     * additive-bonus shape {@link Gain} already gives a per-skirmish card, but sourced from a
     * battle-scoped grant ({@code Frame.BattleFrame.battleWideBonus}) rather than a card placed in
     * any one skirmish, mirroring {@link GrantsBattleWideDetectorForCost}'s own whole-battle-grant
     * shape exactly. Flawless Defense Plan: {@code (0, 2)}; Flawless Attack Plan: {@code (2, 0)}.
     */
    record GrantsBattleWideBonus(int attackBonus, int healthBonus) implements Ability {
    }

    /**
     * (M11.1, Advanced Reconnaissance): a start-of-battle Event card ability — once discarded, the
     * card user's opponent must place every one of his own Combat cards in Step 6
     * ({@code BattleStep.PLACE_COMBAT_CARDS}) first, and face-up (publicly visible immediately
     * rather than hidden until {@code BTL-BG-150}'s reveal), for the rest of the battle. Tracked via
     * {@code Frame.BattleFrame.mustPlayCardsFirstFaceUp} once used, the same "a stored per-battle
     * flag, not re-scanned abilities" treatment {@code battleWideDetector} already gives a
     * whole-battle grant.
     */
    record ForcesOpponentCardsFirstFaceUp() implements Ability {
    }

    /**
     * (M11.1, Retreat): a start-of-battle Event card ability — discarded to cancel the battle
     * outright before Step 3's Combat-card draw ever happens. The player's own units in the
     * contested area then move to one friendly-or-empty area of his choice on the same planet
     * ({@code Command.UseRetreatEventCard}), any beyond the destination's own unit limit destroyed
     * instead — the same capacity-vs-destroy shape {@code Command.Retreat}'s own Step 9 forced
     * retreat already uses, reused verbatim rather than re-derived.
     */
    record CancelsBattleBeforeCombatCardsDrawn() implements Ability {
    }

    /**
     * {@code KEY-BG-130} (M9.5, Recall): fires at {@code engine.effect.HookPoint#AFTER_MOBILIZE_MOVE}
     * — after a Mobilize order's Move Units step closes, the player may move one of his own units
     * from any planet to any area of the active planet containing one of his own units matching
     * {@code destinationRequiresUnit} (an Arbiter) — {@code Command.UseRecall}. A field rather than
     * a hardcoded catalog reference, the same reasoning every other conditional {@code Ability}
     * variant already follows: {@code engine.reduce.decider} operates generically off ability data,
     * never off a specific unit's own catalog id.
     */
    record RecallsOneUnit(UnitDefId destinationRequiresUnit) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_290} (Terran Combat 17/18, reinforcement): "if able, move one worker
     * from your Worker Pool to your Unavailable Pool." Classified at {@code
     * engine.effect.HookPoint#END_OF_DESTROY_UNITS}, resolved alongside {@link Scourge}/{@link
     * NukeExtraCasualties} — once per skirmish, independent of whether either front-line unit was
     * destroyed. No fields: a no-op if the owning player has no worker currently {@code
     * engine.state.WorkerPool#available}, "if able" judged by {@code
     * engine.reduce.decider.BattleDecider} at {@code decide} time, not left implicit in {@code
     * apply}.
     */
    record MovesWorkerToUnavailablePool() implements Ability {
    }
}
