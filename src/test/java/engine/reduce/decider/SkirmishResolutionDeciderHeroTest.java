package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.UnitId;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.PVector;

/**
 * {@code HERO-BW-030} (BW10.4, F3/F4): {@code SkirmishResolutionDecider#innateAbilitiesFor} pools
 * a present hero's own trailing-clause abilities the same ungated way it already pools a unit's
 * printed {@code UnitDef.abilities} — proved directly against the seam rather than through a full
 * skirmish, mirroring {@code BattleQueryHeroTest}'s own "prove it at the one shared reading" style
 * for BW10.2's immunity sweep. The exclusion tests below are the real regression coverage: a
 * hero's own whole-battle start-of-battle clause (Jim Raynor's {@code Ability.GrantsBattleWideBonus},
 * Zeratul's {@code Ability.ForcesOpponentToDestroyMatchingUnit}) must never be pooled here too:
 * Raynor's own grant installs automatically onto {@code Frame.BattleFrame.heroBattleWideBonus}
 * once for the whole battle (gap-fix, {@code BattleDecider#battleInitEvents} — see {@code
 * docs/plans/gap-fix-raynor-automatic-bonus-plan.md}), and Zeratul's forced-destroy clause still
 * goes through {@code Command.UseHeroStartOfBattleAbility} — pooling either a second time from the
 * hero's own presence would double it every skirmish he's in.
 */
class SkirmishResolutionDeciderHeroTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId PLAYER = new PlayerId("player");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final LeadershipCardId JIM_RAYNOR = new LeadershipCardId(Faction.RAYNOR, Stage.II, 0);
    private static final LeadershipCardId ZERATUL = new LeadershipCardId(Faction.TASSADAR, Stage.II, 0);
    private static final LeadershipCardId GANTRITHOR = new LeadershipCardId(Faction.TASSADAR, Stage.II, 1);
    private static final LeadershipCardId SARAH_KERRIGAN = new LeadershipCardId(Faction.KERRIGAN, Stage.II, 0);

    private static GameState oneHero(UnitId hero, LeadershipCardId card) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(PLAYER)
                .turnOrder(PLAYER)
                .planet(PLANET, 1)
                .heroUnit(hero, PLANET, 0, card)
                .build();
    }

    @Test
    void poolsAPresentFrontLineHerosOwnGain() {
        UnitId gantrithor = new UnitId(PLAYER, CatalogFixtures.PROTOSS_CARRIER, 0);
        GameState state = oneHero(gantrithor, GANTRITHOR);

        PVector<Ability> abilities = SkirmishResolutionDecider.innateAbilitiesFor(state, CATALOG, gantrithor, Set.of());

        assertTrue(abilities.stream().anyMatch(a -> a instanceof Ability.Gain gain && gain.healthBonus() == 1));
    }

    @Test
    void poolsAPresentSupportingHerosOwnGainToo() {
        UnitId gantrithor = new UnitId(PLAYER, CatalogFixtures.PROTOSS_CARRIER, 0);
        UnitId frontLine = new UnitId(PLAYER, CatalogFixtures.PROTOSS_ZEALOT, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(PLAYER).turnOrder(PLAYER).planet(PLANET, 1)
                .unit(frontLine, PLANET, 0)
                .heroUnit(gantrithor, PLANET, 0, GANTRITHOR)
                .build();

        PVector<Ability> abilities =
                SkirmishResolutionDecider.innateAbilitiesFor(state, CATALOG, frontLine, Set.of(gantrithor));

        assertTrue(abilities.stream().anyMatch(a -> a instanceof Ability.Gain gain && gain.healthBonus() == 1),
                "a supporting hero's own Gain still pools — its own OwnFrontLineIs(Hero(...)) condition is what "
                        + "correctly keeps it silent unless he's actually the front line (see ValuePipelineTest)");
    }

    @Test
    void excludesJimRaynorsOwnStartOfBattleBattleWideGrant() {
        UnitId raynor = new UnitId(PLAYER, CatalogFixtures.TERRAN_VULTURE, 0);
        GameState state = oneHero(raynor, JIM_RAYNOR);

        PVector<Ability> abilities = SkirmishResolutionDecider.innateAbilitiesFor(state, CATALOG, raynor, Set.of());

        assertTrue(abilities.stream().anyMatch(a -> a instanceof Ability.Gain));
        assertTrue(abilities.stream().noneMatch(a -> a instanceof Ability.GrantsBattleWideBonus));
    }

    @Test
    void excludesZeratulsOwnStartOfBattleForcedDestroyClause() {
        UnitId zeratul = new UnitId(PLAYER, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);
        GameState state = oneHero(zeratul, ZERATUL);

        PVector<Ability> abilities = SkirmishResolutionDecider.innateAbilitiesFor(state, CATALOG, zeratul, Set.of());

        assertTrue(abilities.stream().anyMatch(a -> a instanceof Ability.Gain));
        assertTrue(abilities.stream().noneMatch(a -> a instanceof Ability.ForcesOpponentToDestroyMatchingUnit));
    }

    /**
     * {@code HERO-BW-030} (BW10.6, Sarah Kerrigan, {@code docs/plans/bw10-heroes-stage-two-leadership-plan.md}
     * §2.3): her own Infested Terran figure's printed {@code Ability.Sacrifice} ({@code
     * ZERG_INFESTED_TERRAN}'s own {@code UnitDef.abilities}) is filtered out for her instance
     * specifically ({@code CombatValueRules#heroSuppressedTraits}) — proved directly at this same
     * seam, mirroring the class javadoc's own house style for the immunity sweep.
     */
    @Test
    void kerrigansOwnInfestedTerranLacksSacrifice() {
        UnitId kerrigan = new UnitId(PLAYER, CatalogFixtures.ZERG_INFESTED_TERRAN, 0);
        GameState state = oneHero(kerrigan, SARAH_KERRIGAN);

        PVector<Ability> abilities = SkirmishResolutionDecider.innateAbilitiesFor(state, CATALOG, kerrigan, Set.of());

        assertTrue(abilities.stream().noneMatch(a -> a instanceof Ability.Sacrifice),
                "HERO-BW-030: Kerrigan's own granting card lists Sacrifice as a trait she lacks");
        assertTrue(abilities.stream().anyMatch(a -> a instanceof Ability.UsesMajorCombatCardValues),
                "her own granted UsesMajorCombatCardValues still pools ungated, same as any other hero clause");
    }

    /** An ordinary (non-hero) Infested Terran keeps its own printed Sacrifice — the suppression is instance-specific. */
    @Test
    void anOrdinaryInfestedTerranStillHasSacrifice() {
        UnitId ordinary = new UnitId(PLAYER, CatalogFixtures.ZERG_INFESTED_TERRAN, 1);
        GameState state = new GameStateBuilder()
                .broodWar(true).firstPlayer(PLAYER).turnOrder(PLAYER).planet(PLANET, 1)
                .unit(ordinary, PLANET, 0)
                .build();

        PVector<Ability> abilities = SkirmishResolutionDecider.innateAbilitiesFor(state, CATALOG, ordinary, Set.of());

        assertTrue(abilities.stream().anyMatch(a -> a instanceof Ability.Sacrifice));
    }
}
