package engine.catalog;

import engine.state.BattleSide;
import engine.state.CombatCardSlot;
import java.io.Serializable;
import java.util.Optional;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * A card's printed special ability, expressed as typed data rather than code: {@code cardText}
 * (see {@link CardDef}) stays the human-authored ground truth, and each card's {@code Ability}
 * list is hand-transcribed against it. A sealed hierarchy rather than a {@code
 * CustomAbility(cardId)} escape hatch, because {@link CatalogExporter} exports the catalog to
 * clients and a Java handler object can never be exported, whereas typed data can — and because
 * it keeps every dispatcher that consumes abilities exhaustively {@code switch}-able, so a new
 * variant fails the build until every consumer handles it.
 */
public sealed interface Ability extends Serializable {

    /**
     * Marker for the subset of {@code Ability} variants that can be attached directly to a {@code
     * UnitDef} as a printed, owner-neutral, unconditional trait — the same "component data next to
     * a unit's combat stats" category as {@code UnitDef.assist} — rather than only ever granted by
     * a card or module (see {@code UnitDef.abilities}). Deliberately narrower than {@code Ability}
     * itself: most variants (e.g. {@link Splash}, {@link RecallsOneUnit}) only make sense as a
     * conditional card/module grant and must never be attachable to a unit type directly.
     */
    sealed interface Innate extends Ability permits GrantsDetector, GrantsCloaking, Sacrifice {
    }

    /**
     * {@code RuleId.KEY_BG_110} **Gain**: a flat bonus to a side's final attack and/or health,
     * applying only if every one of {@code conditions} holds (empty = unconditional). {@code
     * RuleId.KEY_BG_070} **vs.** is one such condition ({@link GainCondition.OpposingFrontLineType}),
     * not a separate {@code Ability} variant — see {@link GainCondition}'s own Javadoc for why.
     * Contributes to {@code BTL-BG-160} term (2)/(3): the standard card's own special-ability
     * bonus, or a reinforcement card's bonus.
     */
    record Gain(int attackBonus, int healthBonus, PVector<GainCondition> conditions) implements Ability {

        /** Unconditional Gain — no conditions. */
        public Gain(int attackBonus, int healthBonus) {
            this(attackBonus, healthBonus, TreePVector.empty());
        }
    }

    /**
     * {@code RuleId.KEY_BG_050}/{@code RuleId.KEY_BG_060} **Cancel** (Hallucination/EMP
     * Shockwave): sends the opponent's own card in {@code target} to his discard pile and its
     * effects are ignored — {@code CombatCardSlot.STANDARD} (Hallucination: the opponent must
     * play a new one) or {@code CombatCardSlot.REINFORCEMENT} (EMP Shockwave: simply omitted,
     * being optional). {@code target} reuses {@code engine.state.CombatCardSlot} rather than a
     * duplicate catalog-local enum. {@code KEY-BG-060}: whichever side's own card carries this
     * resolves first, attacker before defender.
     */
    record Cancel(CombatCardSlot target) implements Ability {
    }

    /**
     * {@code BTL-BG-210}'s own timing card, Zerg's three Scourge standard cards: "End of the
     * Destroy Units Step: if your front-line unit was not destroyed, destroy it; if that happens
     * and your opponent's front-line unit is flying, it is also destroyed." No fields — every
     * printed copy is identical, and the unit-type/self-destruct shape is fixed rather than
     * parameterized. The printed "this does not trigger any Splash Damage abilities" clause
     * needs no code of its own — nothing here triggers Splash.
     */
    record Scourge() implements Ability {
    }

    /**
     * {@code BTL-BG-210}'s own timing card, Zerg's Spawn Broodling reinforcement: "End of the
     * Destroy Units step: your opponent must choose and destroy one of his [listed] ground units
     * in this skirmish." {@code eligibleTargets} is the printed enumerated unit list (never
     * {@code UnitIconSet.any()} in the shipped data) — restricted to {@code UnitType.GROUND} at
     * resolution time, not encoded here, since the restriction is a fixed part of this ability's
     * own printed text rather than a second field.
     */
    record SpawnBroodling(UnitIconSet eligibleTargets) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_020} **Cloaking** (Burrow/Cloaking Field): every one of the
     * card-playing side's own units in this skirmish (front-line or supporting) whose type
     * matches {@code targets} gains cloaking — see {@link engine.reduce.decider.BattleDecider}'s
     * own destroy-or-withdraw handling for how a cloaked unit's would-be destruction resolves
     * ({@code RuleId.KEY_BG_030}). Also the vehicle for {@code KEY-BW-250}'s Brood War
     * printed-unit Cloaking trait (Zerg Lurker, Protoss Dark Templar, docs/brood-war-plan.md §3
     * Decision D4) via {@link Innate} — {@code targets} then names just the one printed unit
     * carrying the trait, the same self-referential shape a per-card grant would use for a
     * single-unit icon list, so {@code engine.reduce.decider.SkirmishResolutionDecider#activeAbilitiesFor}'s
     * existing pooling needs no unit-vs-card branch to apply it.
     */
    record GrantsCloaking(UnitIconSet targets) implements Innate {
    }

    /**
     * {@code RuleId.KEY_BG_040} **Detector** (Ensnare/Psionic Storm/Plague; also Terran's Science
     * Vessel, printed directly on {@code UnitDef.abilities} rather than granted by any card — see
     * {@link Innate}): the card-playing/unit-owning side has a detector-capable unit present in
     * this skirmish, canceling every one of the opposing side's own {@link GrantsCloaking}
     * abilities for this skirmish. No fields: every shipped source grants Detector to its whole
     * side rather than to a specifically-listed unit set, unlike {@link GrantsCloaking}'s own
     * printed icon list.
     */
    record GrantsDetector() implements Innate {
    }

    /**
     * {@code RuleId.GVF_BG_020} capability stripping (Lockdown): every one of the
     * <em>opposing</em> side's own units in this skirmish (front-line or supporting) whose type
     * matches {@code targets} loses the named capabilities for the rest of the skirmish —
     * distinct from {@link StripsGroundCapabilityExcept} (Dark Swarm), which is exemption-
     * rather than inclusion-listed and applies to both sides at once.
     */
    record StripsOpposingCapability(UnitIconSet targets, boolean ground, boolean air) implements Ability {
    }

    /**
     * {@code RuleId.GVF_BG_020} capability stripping (Dark Swarm): every unit in this skirmish,
     * either side, whose type does <em>not</em> match {@code exempt} loses its ground attack
     * capability for the rest of the skirmish (air capability, if any, is untouched).
     */
    record StripsGroundCapabilityExcept(UnitIconSet exempt) implements Ability {
    }

    /**
     * {@code RuleId.GVF_BG_060} support nullification (Ensnare): every one of the
     * <em>opposing</em> side's own supporting units in this skirmish contributes nothing to his
     * final attack/health total, regardless of the unit's own printed support value or
     * capability.
     */
    record NullifiesOpposingSupport() implements Ability {
    }

    /**
     * {@code RuleId.BTL_BG_160} absolute override (Stasis Field): both sides' final attack value
     * in this skirmish becomes 0 — health is untouched. Symmetric by design: whichever side's
     * card carries this, it applies to both sides identically, so no field distinguishes "mine"
     * from "theirs".
     */
    record SetsBothAttackToZero() implements Ability {
    }

    /**
     * {@code RuleId.BTL_BG_160} absolute override (Optic Flare, Brood War): unlike {@link
     * SetsBothAttackToZero}'s symmetric grant, this ability's own printed text reaches into the
     * <em>opposing</em> side only ("if your opponent does not have a supporting unit in this
     * skirmish, reduce his final attack value to 0") and never touches the card-playing side's own
     * value. The gate reads the opposing side's own facts, which {@link GainCondition}'s vocabulary
     * deliberately never does (it reads only the ability owner's own facts) — the same reasoning
     * {@link Splash#requiresOpposingLacksDetector} already carries for its own cross-side gate, so
     * this is a dedicated, fieldless variant with the printed condition baked into its own identity
     * rather than a new {@code GainCondition}. No fields: every printed carrier behaves identically.
     */
    record SetsOpposingAttackToZeroIfUnsupported() implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_120}: after this card is used and would otherwise go to its owner's
     * discard pile ({@code BTL-BG-230}), it returns to his Technology deck instead — Increased
     * Carrier/Reaver Capacity, Nuke. No fields: every printed copy behaves identically.
     */
    record ReturnsToTechnologyDeck() implements Ability {
    }

    /**
     * {@code BTL-BG-030} (Observers): a start-of-battle ability paid for with {@code cost}
     * (Observers: 1 gas) rather than free — grants Detector to every one of the player's own
     * units for the rest of the battle (every skirmish, not just one — {@code
     * engine.reduce.decider.BattleDecider}'s own {@code Frame.BattleFrame.battleWideDetector},
     * distinct from a per-skirmish card's {@link GrantsDetector}).
     */
    record GrantsBattleWideDetectorForCost(Cost cost) implements Ability {
    }

    /**
     * {@code BTL-BG-030} (Scanner Sweep): a start-of-battle ability paid for by returning this
     * very card to the owner's Technology deck (not a printed {@code KEY-BG-120} keyword — the
     * card's own ability text names the cost directly) — the same whole-battle Detector grant as
     * {@link GrantsBattleWideDetectorForCost}.
     */
    record GrantsBattleWideDetectorForCardReturn() implements Ability {
    }

    /**
     * {@code BTL-BG-030} (Consume): usable only if the player has a unit matching {@code
     * requiredUnitPresent} (a Defiler) anywhere in the contested area; destroys one of the
     * player's own units there, or a worker from his Worker Pool (the command's own choice of
     * target — see {@code Command.UseConsume}), to draw {@code cardsDrawn} Combat cards.
     */
    record DestroyForCombatCards(UnitIconSet requiredUnitPresent, int cardsDrawn) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_020}/{@code KEY_BG_130} (Cloaking Field — Protoss): unlike {@link
     * GrantsCloaking}'s unconditional per-card grant, this play-area technology's own printed
     * condition applies only in a skirmish where one of the player's own <em>supporting</em>
     * units is {@code requiredSupportingUnit} (an Arbiter) — every one of his own units matching
     * {@code targets} (every non-Arbiter unit) then gains cloaking for that skirmish.
     */
    record GrantsCloakingIfSupportingUnitPresent(UnitDefId requiredSupportingUnit, UnitIconSet targets)
            implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_040}/{@code KEY_BG_130} (Parasite): unlike {@link GrantsDetector}'s
     * unconditional per-card grant, this play-area technology's own printed condition ("Your
     * Queen units gain Detector") applies only in a skirmish where one of the player's own units
     * (front-line or supporting) matches {@code requiredUnit} (a Queen) — {@code KEY-BG-040}'s
     * "one such unit suffices" then grants the whole side Detector.
     */
    record GrantsDetectorIfUnitPresent(UnitIconSet requiredUnit) implements Ability {
    }

    /**
     * (Parasite): unlike {@link ForcesOpponentCardsFirstFaceUp}'s whole-battle, whole-side grant,
     * this play-area technology's own printed condition ("when you are the defender... your
     * opponent must play his Combat cards faceup in skirmishes containing your Queen unit(s)")
     * applies only in a skirmish where one of this ability's owner's own units (front-line or
     * supporting) matches {@code requiredUnit} (a Queen), and only while the owner is currently
     * the battle's defender. Classified at {@code engine.effect.HookPoint#CARD_PLAY_CONSTRAINTS},
     * the same hook {@link ForcesOpponentCardsFirstFaceUp} uses, but read directly off the
     * owner's own {@code Player.playAreaTechnologies} at each card-placement site rather than a
     * stored {@code Frame.BattleFrame} flag, since "which skirmish" can't be known in advance the
     * way a whole-battle grant can.
     */
    record ForcesOpponentCardsFaceUpIfUnitPresent(UnitIconSet requiredUnit) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_140}…{@code KEY_BG_220} **Splash damage**: accumulates across the
     * battle rather than resolving within its own skirmish ({@code KEY-BG-140}) — classified at
     * {@code engine.effect.HookPoint#ON_UNIT_DESTROYED}, evaluated by {@code
     * engine.reduce.decider.BattleDecider} once a skirmish's Destroy Units step concludes.
     * Triggers ({@code KEY-BG-150}) when the card-playing side has destroyed at least one
     * opposing unit in that skirmish's own Destroy Units step (tracked via {@code
     * engine.state.Skirmish.splashTriggeredBy}, which — per {@code KEY-BG-220} — also credits a
     * cloaked unit's own withdraw-or-stay decision, since cloaking only lets the unit escape the
     * physical destruction, not the trigger) — unless {@code triggersWithoutDestruction}
     * (Plague's own override) makes it unconditional. {@code restriction}/{@code eligibleTargets}
     * are {@code KEY-BG-180}'s own printed type gate and the real data's per-card narrower icon
     * list (defaulting to {@code UnitIconSet.any()} when the card prints no further restriction).
     * {@code conditions} reuses {@link GainCondition}'s own AND-list vocabulary (e.g. {@code
     * OwnFrontLineIs} for "if your front-line unit is an Archon, gain..."), evaluated the same way
     * a {@link Gain}'s own conditions are — gating whether the ability is even active in a given
     * skirmish, independent of whether it goes on to trigger. {@code requiresOpposingLacksDetector}
     * (Spider Mines) is a distinct, narrower gate from {@code conditions}: "if none of your
     * opponent's units in this skirmish have the Detector ability" reads the <em>opposing</em>
     * side's own active Detector grants (including a whole-battle one, {@code BTL-BG-030}'s
     * Observers/Scanner Sweep) rather than anything {@link GainCondition}'s own vocabulary already
     * expresses (which reads only the card-playing side's own facts) — kept as its own boolean
     * rather than a new {@code GainCondition} variant so {@code
     * engine.effect.ValuePipeline#conditionsHold} never needs a skirmish's full battle context
     * just for this one card's own gate.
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
     * {@code BTL-BG-210}'s own timing card (Nuke): "End of the Destroy Units Step: If your
     * front-line unit was not destroyed, then your opponent must destroy two additional units at
     * the end of the Splash Damage step." Mirrors {@link Scourge}'s own trigger condition exactly
     * (the card-playing side's own front-line unit survived this skirmish) but its consequence
     * reaches into Step 8 instead of resolving immediately — {@code
     * engine.state.TriggeredSplash.ExtraCasualty}, an unrestricted, cardless casualty obligation
     * (unlike {@link Splash}, no printed type/icon restriction and no card to discard once
     * resolved — Nuke's own card is already accounted for by its own {@link
     * ReturnsToTechnologyDeck}), is what {@code BattleDecider} schedules twice rather than
     * destroying anything itself.
     */
    record NukeExtraCasualties() implements Ability {
    }

    /**
     * {@code RuleId.MOD_BG_040} (Air Support module — Cloaking Detector): unlike {@link
     * GrantsDetector}'s unconditional per-card grant, this module's own printed condition ("all of
     * the player's units in the same area as one of his bases gain the detector ability") applies
     * only in a skirmish fought in an area where the module's owner controls a base — the same
     * {@code ConstructionQuery.hasFriendlyBaseInArea} gate {@code
     * GainCondition.OwnBaseInBattleArea} already reads for Bunker/Shield Battery/Sunken Colony's
     * own {@link Gain}, consulted directly by {@code
     * engine.reduce.decider.SkirmishResolutionDecider#hasActiveDetector} since this ability carries no {@link
     * GainCondition} list of its own (it isn't a {@link Gain}). No fields: every faction's Air
     * Support module grants the same thing.
     */
    record GrantsDetectorIfOwnBaseInArea() implements Ability {
    }

    /**
     * {@code RuleId.MOD_BG_050} (Air Support module — Anti-aircraft Defenses): the module owner
     * gains +1 attack in each skirmish fought in an area where he controls a base, against a flying
     * opposing front line — the same {@code GainCondition.OwnBaseInBattleArea}/{@code
     * OpposingFrontLineType(FLYING)} pair a printed {@link Gain} would carry, but read directly by
     * {@code engine.effect.ValuePipeline#applyAdditiveBonuses} instead (it isn't a {@link Gain}),
     * the same "dedicated variant, condition baked into its own identity" treatment {@link
     * GrantsDetectorIfOwnBaseInArea} already gets for this module's own sibling ability — needed
     * here (BW9.8, F5) so {@link SuppressesOpposingAntiAircraftDefenses} has a single, unambiguous
     * ability to suppress rather than an indistinguishable generic {@link Gain}. No fields: every
     * faction's Air Support module grants the same thing.
     */
    record GrantsAntiAircraftDefensesIfOwnBaseInArea() implements Ability {
    }

    /**
     * {@code RuleId.GVF_BG_020}/{@code RuleId.MOD_BG_050} (BW9.8, Disruptive Web): "your opponent's
     * Air Support modules lose the 'Anti-Aircraft Defense' ability in this skirmish" — suppresses
     * every one of the <em>opposing</em> side's own currently-active {@link
     * GrantsAntiAircraftDefensesIfOwnBaseInArea} grants for this skirmish only, read at {@code
     * engine.effect.ValuePipeline#applyAdditiveBonuses} (the module-bonus site) alongside the
     * ability it suppresses, rather than as a {@code CombatValueRules.CapabilityOverrides} entry —
     * it strips a specific granted ability, not one of a unit's own printed capabilities the way
     * {@link StripsOpposingCapability}/{@link StripsGroundCapabilityExcept} do. No fields: every
     * printed carrier suppresses the same ability.
     */
    record SuppressesOpposingAntiAircraftDefenses() implements Ability {
    }

    /**
     * (Flawless Defense/Attack Plan): a start-of-battle Event card ability, discarded to grant
     * {@code attackBonus}/{@code healthBonus} flat, unconditional, to every one of the player's
     * own skirmishes for the rest of the battle — the same {@code BTL-BG-160} term (2)/(3)
     * additive-bonus shape {@link Gain} already gives a per-skirmish card, but sourced from a
     * battle-scoped grant ({@code Frame.BattleFrame.battleWideBonus}) rather than a card placed in
     * any one skirmish. Flawless Defense Plan: {@code (0, 2)}; Flawless Attack Plan: {@code (2, 0)}.
     */
    record GrantsBattleWideBonus(int attackBonus, int healthBonus) implements Ability {
    }

    /**
     * (Advanced Reconnaissance): a start-of-battle Event card ability — once discarded, the card
     * user's opponent must place every one of his own Combat cards in Step 6 ({@code
     * BattleStep.PLACE_COMBAT_CARDS}) first, and face-up (publicly visible immediately rather than
     * hidden until {@code BTL-BG-150}'s reveal), for the rest of the battle. Tracked via {@code
     * Frame.BattleFrame.mustPlayCardsFirstFaceUp} once used.
     */
    record ForcesOpponentCardsFirstFaceUp() implements Ability {
    }

    /**
     * (Retreat): a start-of-battle Event card ability — discarded to cancel the battle outright
     * before Step 3's Combat-card draw ever happens. The player's own units in the contested area
     * then move to one friendly-or-empty area of his choice on the same planet ({@code
     * Command.UseRetreatEventCard}), any beyond the destination's own unit limit destroyed instead
     * — the same capacity-vs-destroy shape {@code Command.Retreat}'s own Step 9 forced retreat
     * already uses, reused verbatim rather than re-derived.
     */
    record CancelsBattleBeforeCombatCardsDrawn() implements Ability {
    }

    /**
     * {@code KEY-BG-130} (Recall): fires at {@code engine.effect.HookPoint#AFTER_MOBILIZE_MOVE} —
     * after a Mobilize order's Move Units step closes, the player may move one of his own units
     * from any planet to any area of the active planet containing one of his own units matching
     * {@code destinationRequiresUnit} (an Arbiter) — {@code Command.UseRecall}. A field rather than
     * a hardcoded catalog reference, the same reasoning every other conditional {@code Ability}
     * variant already follows: {@code engine.reduce.decider} operates generically off ability
     * data, never off a specific unit's own catalog id.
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

    /**
     * {@code RuleId.KEY_BW_280} (Zerg Infested Terran, Scourge): a front-line unit with this trait
     * self-destructs at the end of the Destroy Units step regardless of whether the opponent had
     * sufficient strength, unless it is unable to attack the opposing front-line unit ({@code
     * CombatValueRules#canTarget}). Doesn't share {@link Scourge}'s own secondary "opposing flying
     * unit also destroyed" clause — that's the printed Scourge <em>card</em>'s own text, distinct
     * from this printed <em>unit</em> trait despite the shared name. An {@link Innate} rather than a
     * card grant (Decision D4) so {@code HERO-BW-070}'s future per-instance override (Sarah
     * Kerrigan's hero Infested Terran lacks it, F17) has {@link
     * engine.reduce.decider.SkirmishResolutionDecider#activeAbilitiesFor}'s existing pooling seam to hook into.
     * No fields — every printed carrier behaves identically.
     */
    record Sacrifice() implements Ability, Innate {
    }

    /**
     * {@code RuleId.KEY_BW_240} (Collateral Damage): if the card-playing side's own front-line
     * unit is not destroyed during the Resolve Skirmishes step, its owner immediately chooses one
     * of: destroy an enemy base in the area, destroy an enemy installation in the area, or destroy
     * every enemy worker in the area's own Resource card ({@code engine.command.
     * CollateralDamageChoice}, {@code Command.ChooseCollateralDamageTarget}). Triggers even if the
     * unit is later forced to retreat or withdraw — a fact about {@code
     * engine.reduce.decider.SkirmishResolutionDecider}'s own step ordering (this ability resolves
     * before Step 9's retreat is ever computed), not something this ability needs to encode. A
     * card grant only (Decision D4) — unlike {@link Sacrifice}, no printed unit carries this as a
     * trait. {@code conditions} (F6, BW9.4): most printed carriers (Siege Mode, Increased Reaver
     * Capacity) grant the same three-way choice unconditionally, but Brood War's <em>Improved
     * Flyer attack</em> grants it only "if your front-line unit is a Guardian" — gated by the same
     * {@code engine.effect.ValuePipeline#conditionsHold} evaluator {@link Splash}'s own {@code
     * conditions} already use, evaluated at the moment this ability would otherwise fire (end of
     * the Destroy Units step) rather than at value-computation time, since the choice itself is
     * not a value. The compact constructor keeps every existing fieldless call site unchanged.
     */
    record GrantsCollateralDamage(PVector<GainCondition> conditions) implements Ability {

        /** Unconditional grant — Siege Mode, Increased Reaver Capacity. */
        public GrantsCollateralDamage() {
            this(TreePVector.empty());
        }
    }

    /**
     * {@code RuleId.KEY_BW_260} (Mind Control): at end-of-Destroy-Units, the opposing front-line
     * unit is stolen — its {@code engine.state.Unit#mindControlledBy} is set to this ability's
     * owner ({@code Event.UnitMindControlled}), treating it as that player's own for every
     * control-flavored rule ({@code engine.query.UnitQuery#controllerOf}, docs/brood-war-plan.md §3
     * Decision D5) except the two the printed rules themselves carve out: {@code
     * engine.query.ComponentLimitQuery#unitsInPlay}'s physical-component count, and this ability's
     * own "draws from its original owner's Combat deck" clause. Unlike {@link
     * GrantsCollateralDamage}'s own "if the card-playing side's own front-line unit is not
     * destroyed" gate, the printed text names no such condition on the caster's own survival — only
     * that the opposing front-line unit must still exist to be stolen (fizzles silently if it was
     * already destroyed this same call, e.g. by a same-side ability resolving first). Also does not
     * trigger at all if the owner already controls {@code
     * engine.query.ComponentLimitQuery#MIND_CONTROL_TOKEN_LIMIT} mind-controlled units ({@code A9}/
     * {@code A15}: the card's own printed two-token cap) — silently, with no event, the same
     * "printed condition with no legal effect fizzles" shape {@link GrantsCollateralDamage} uses
     * for an empty candidate set — or if the opposing front-line unit is a hero (HERO-BW-070,
     * asserted here and satisfied once {@code Unit} gains a hero marker in BW10). A card grant only,
     * like {@link GrantsCollateralDamage} — no printed unit carries this as a trait. No fields:
     * every printed carrier grants the same steal.
     */
    record MindControlsOpponentFrontLine() implements Ability {
    }

    /**
     * {@code RuleId.KEY_BW_270} (Recharge — Zerg Gamete Meiosis, Terran Improved Reactors, Protoss
     * Khaydarin Core): while this play-area Technology is active, whenever its owner would discard
     * a Combat card occupying a {@code cardType} slot, the card returns to his hand instead of his
     * discard pile — at most once per Action (Execution) Phase, tracked by a depletion token on
     * this card's own {@code CardId} ({@code Frame.ExecutionFrame#rechargeDepletedThisPhase}).
     * {@code cardType} reuses {@code engine.state.CombatCardSlot} rather than a duplicate
     * catalog-local enum, the same choice {@link Cancel} already made for its own per-slot target.
     * A play-area grant only, like {@link GrantsCollateralDamage}/{@link
     * MindControlsOpponentFrontLine} — no printed unit carries this trait.
     */
    record GrantsRecharge(CombatCardSlot cardType) implements Ability {
    }

    /**
     * F12 (Zerg Gamete Meiosis, Terran Improved Reactors, Protoss Khaydarin Core — the same three
     * cards {@link GrantsRecharge} names): while this play-area Technology is active, its owner's
     * printed {@code RuleId.REGR_BG_180} Combat-card hand limit ({@code
     * engine.query.EventCardTurnQuery#combatCardHandLimit}) is raised by {@code amount}, summed the
     * same way an active Strategy card's own {@code EventCardEffect.IncreasesCombatCardHandLimit}
     * bonus already is. A play-area grant only, like {@link GrantsCollateralDamage}/{@link
     * MindControlsOpponentFrontLine}/{@link GrantsRecharge} — no printed unit carries this trait.
     */
    record IncreasesCombatCardHandLimit(int amount) implements Ability {
    }

    /**
     * F13 (Protoss Leg Enhancements/Feedback, Terran Charon Boosters, Tassadar's Zeratul hero): at
     * {@code timing}, this ability owner's opponent must choose and destroy one of his own units
     * matching {@code predicate}, drawn from {@code scope} — {@code engine.command.
     * Command.ChooseForcedDestroyTarget} (Step 7) or {@code
     * engine.command.Command.ChooseStartOfBattleForcedDestroyTarget} (Step 2), resolved by {@code
     * engine.reduce.decider.SkirmishResolutionDecider}/{@code
     * engine.reduce.decider.BattleAbilityDecider}'s own choose-and-destroy pauses, the same shape
     * {@link SpawnBroodling}/{@link GrantsCollateralDamage} already use (D4,
     * docs/plans/bw9-combat-technology-cards-plan.md BW9.9). {@code timing}/{@code scope} are data
     * rather than a fixed classification because the same ability shape backs three printed cards
     * at three different printed timings/pools: Charon Boosters/Leg Enhancements ({@code
     * AbilityTiming#START_OF_BATTLE}, {@code CandidateScope#BATTLE}), Feedback ({@code
     * AbilityTiming#ON_CARDS_REVEALED}, {@code CandidateScope#SKIRMISH}) — {@code
     * engine.effect.HookRegistry#pointOf} reads {@code timing} rather than returning a constant for
     * this one variant — Zeratul (BW10.4) turned out to be {@code AbilityTiming#START_OF_BATTLE}
     * too, not {@code END_OF_DESTROY_UNITS} as originally reserved for him (BW8.6); see that
     * constant's own Javadoc. {@code predicate: UnitPredicate} (D2, BW9.10) is
     * resolved against a real unit by {@code engine.query.UnitPredicateQuery} — see that class's
     * and {@code UnitPredicate}'s own Javadoc for the three variants BW9.11's cards need.
     *
     * <p>{@code requiredSide}/{@code requiredOwnUnitPresent} (BW9.11) gate whether the ability's
     * own owner may use it at all — distinct from {@code predicate}'s own gate on which of the
     * opponent's units are legal targets. Charon Boosters ("If you are the defender and have a
     * Goliath in the battle...") needs both: {@code requiredSide} names {@code
     * BattleSide#DEFENDER}, {@code requiredOwnUnitPresent} a Goliath icon set. Leg Enhancements
     * ("If you are the attacker...") needs only {@code requiredSide} ({@code
     * BattleSide#ATTACKER}) — its own "less than the number of your Zealots" clause already
     * fizzles with zero live Zealots via {@code UnitPredicate.CostBelowUnitCount}, needing no
     * separate presence gate. Feedback prints neither restriction, so both default to "always
     * satisfied" via the two-argument-fewer compact constructor below ({@code
     * Optional.empty()}/{@code UnitIconSet.any()} — the ability owner always has at least one unit
     * in the contested area simply by being a battle participant, so an unconditional {@code
     * UnitIconSet.any()} is a true no-op gate, not merely a stand-in). Consulted only by {@code
     * engine.reduce.decider.BattleAbilityDecider#decideUseStartOfBattleAbility} ({@code
     * AbilityTiming#START_OF_BATTLE}) — {@code engine.reduce.decider.SkirmishResolutionDecider}'s
     * own {@code AbilityTiming#ON_CARDS_REVEALED}/{@code END_OF_DESTROY_UNITS} paths have no
     * comparable "use" command to gate, so no printed card at those timings needs either field yet.
     */
    record ForcesOpponentToDestroyMatchingUnit(
            UnitPredicate predicate, AbilityTiming timing, CandidateScope scope,
            Optional<BattleSide> requiredSide, UnitIconSet requiredOwnUnitPresent)
            implements Ability {

        /** No usability gate beyond {@code timing}/{@code scope} themselves — Feedback. */
        public ForcesOpponentToDestroyMatchingUnit(UnitPredicate predicate, AbilityTiming timing, CandidateScope scope) {
            this(predicate, timing, scope, Optional.empty(), UnitIconSet.any());
        }
    }

    /**
     * {@code BTL-BG-030} (BW9.12, Terran Restoration): a start-of-battle ability usable only with a
     * unit matching {@code requiredUnitPresent} (a Medic) anywhere in the contested area — the same
     * presence gate {@link DestroyForCombatCards} (Consume) already uses — that draws {@code
     * cardsDrawn} Combat cards with no cost and no destruction. D1 (`docs/plans/
     * bw9-combat-technology-cards-plan.md`): the card's own "you may draw" wording is read as
     * ordinary {@code Command.UseStartOfBattleAbility} optionality (declining is always
     * {@code Command.PassStartOfBattleAbilities}), not a second, narrower choice layered on top —
     * using the ability at all already consumes {@code BTL-BG-030}'s one-per-battle slot, exactly
     * like Consume's own mandatory-once-used draw.
     */
    record DrawsCombatCardsIfUnitPresent(UnitIconSet requiredUnitPresent, int cardsDrawn) implements Ability {
    }

    /**
     * {@code MOB-BG-090} (BW9.13, Zerg Pneumatic Carapace): while this play-area Technology is
     * active, its owner's attacker allowance for exceeding an area's printed unit limit reads as
     * {@code amount} instead of the printed +2 — {@code engine.query.ConstructionQuery
     * #attackerUnitLimitBonus}, consulted by {@code engine.reduce.decider.MobilizeDecider
     * #decideDestination}'s own limit check. Not additive with the printed +2 the way {@link
     * IncreasesCombatCardHandLimit} sums with its own baseline: the card's own text reads "instead
     * of 2", so the query takes {@code Math.max} of the printed allowance and every held grant's
     * {@code amount} rather than summing them (moot in practice — only one printed copy exists). A
     * play-area grant only, like {@link GrantsCollateralDamage}/{@link
     * MindControlsOpponentFrontLine}/{@link GrantsRecharge}/{@link IncreasesCombatCardHandLimit} —
     * no printed unit carries this trait, and unlike every other play-area grant in this file, it is
     * consumed at Mobilize time rather than battle time.
     */
    record IncreasesAttackerUnitLimitBonus(int amount) implements Ability {
    }

    /**
     * {@code RuleId.KEY_BG_120} (BW9.14, Protoss Maelstrom, docs/brood-war-plan.md §3 Decision D12):
     * "You may return this card to your Technology deck when an opponent reveals a Mobilize order
     * to prevent him from moving units into area(s) containing your Dark Archon unit(s)." Classified
     * at {@code HookPoint#ORDER_REVEAL_REACTION} — {@code
     * engine.reduce.decider.ExecutionDecider#orderRevealReactionRoster} reads it (via {@code
     * engine.query.BattleQuery#playAreaAbilitiesFor}) to enroll this card's owner on D12's roster
     * whenever an opponent reveals a Mobilize order, and {@code
     * engine.reduce.decider.MobilizeDecider#decideDestination} refuses that order's own movement
     * into any area currently holding a unit of the enrolled owner's own {@code requiredUnit} — read
     * from the catalog directly rather than the (by then emptied, {@code KEY-BG-120}) owner's own
     * {@code Player.playAreaTechnologies}, since D8's own "recomputed live" choice only ever
     * snapshots the blocking <em>player</em> on {@code Frame.ExecutionFrame.maelstromBlockers}, not
     * the concrete areas — a snapshot of those would be wrong the moment a Dark Archon moves or is
     * destroyed mid-order, the same reasoning {@link RecallsOneUnit#destinationRequiresUnit} already
     * established for not hardcoding a specific unit reference in the decider itself. A play-area
     * grant only, like {@link GrantsCollateralDamage}/{@link MindControlsOpponentFrontLine} — no
     * printed unit carries this trait.
     */
    record BlocksOpposingMobilizeIntoOwnUnitAreas(UnitDefId requiredUnit) implements Ability {
    }

    /**
     * {@code RuleId.INST_BW_050} (BW9.15, Zerg *Infest Command Center*): "At the end of a battle,
     * if you have a Queen present, you may destroy 1 Terran base in the area and replace it with 1
     * of your Infested Command Centers." Classified at {@code HookPoint#INSTALLATION_SWAP_OFFER} —
     * {@code engine.reduce.decider.BattleOutcomeDecider} reads it (via {@code
     * engine.query.BattleQuery#installationSwapOfferFor}) once Step 9's own outcome/retreat has
     * settled, offering the holder {@code Command.UseInfestCommandCenterSwap}/{@code
     * DeclineInfestCommandCenterSwap} whenever {@code requiredUnit} (Queen) survives in the
     * contested area, an opposing base owned by a {@code targetBaseRace} (Terran) faction sits
     * there too, and {@code installation}'s own printed component count ({@code UNIT-BG-050}) isn't
     * already exhausted. Every field is data rather than hardcoded — {@code requiredUnit} mirrors
     * {@link BlocksOpposingMobilizeIntoOwnUnitAreas}'s own precedent, {@code targetBaseRace}/{@code
     * installation} the same "printed condition, not code" reasoning. A play-area grant only, like
     * {@link BlocksOpposingMobilizeIntoOwnUnitAreas} — no printed unit carries this trait.
     */
    record OffersEndOfBattleInstallationSwap(UnitDefId requiredUnit, Race targetBaseRace, InstallationDefId installation)
            implements Ability {
    }

    /**
     * {@code HERO-BW-030} (BW10.3/BW10.4, Fenix): this hero is additionally able to use Combat cards
     * printed for {@code extra} — Fenix, a printed Dragoon, already matches Dragoon cards by type
     * (needing no ability of his own for those); this grants High Templar cards on top, an
     * <em>extension</em> of {@code BTL-BG-180}'s own icon match rather than a replacement of it
     * (docs/plans/bw10-heroes-stage-two-leadership-plan.md §2.3 item 2). Consumed at {@code
     * engine.rules.CombatValueRules#reinforcementEligible} (BW10.4) — the only shipped {@code
     * matchingUnits()} read that ever needs it, since both printed carriers of a High Templar-only
     * icon set (Hallucination, Psionic Storm) are Reinforcement cards, not Standard ones; {@link
     * UsesMajorCombatCardValues}, this record's own sibling, is still data-now-wiring-later for
     * Kerrigan (BW10.6).
     */
    record ExtendsCombatCardMatching(UnitIconSet extra) implements Ability {
    }

    /**
     * {@code HERO-BW-030} (BW10.3/BW10.6, Sarah Kerrigan): this hero always uses a standard Combat
     * card's <em>major</em> attack/health, regardless of {@code BTL-BG-170}'s own icon match —
     * standard cards only (D4): reinforcement cards print no major/minor split, so this clause
     * cannot apply to one, and Kerrigan's eligibility for her own reinforcement (<em>Psionic Storm
     * and Cloaking</em>) already comes from {@link UnitIconSet.Hero} matching, not from this
     * ability. No fields: the one printed carrier applies it unconditionally whenever she is the
     * front line. Consumed at {@code engine.rules.CombatValueRules#finalValues}/{@code
     * engine.effect.ValuePipeline#activeAbilities}'s own {@code majorUsed} computation (BW10.6) —
     * unused before then.
     */
    record UsesMajorCombatCardValues() implements Ability {
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor): "When this hero is destroyed, you may destroy 1
     * enemy unit, base, or installation on the same planet." No fields: the one printed carrier's
     * own hero unit and destination planet are read off the destruction event itself (docs/plans/
     * bw10-heroes-stage-two-leadership-plan.md §5 BW10.5, Decision D12) rather than stored here —
     * classified at {@code engine.effect.HookPoint#HERO_ON_DESTRUCTION}, "classified for
     * exhaustiveness, queried directly" exactly like {@link ExtendsCombatCardMatching}/{@link
     * UsesMajorCombatCardValues}: {@code engine.query.HeroRetaliationQuery} reads it directly from
     * every genuine unit-destruction site in {@code decide}, not dispatched through {@code
     * engine.effect.HookRegistry#at} — the trigger fires wherever a unit dies, in and out of battle
     * alike, which no existing battle-scoped hook point covers.
     */
    record OnDestructionDestroyEnemyOnPlanet() implements Ability {
    }
}
