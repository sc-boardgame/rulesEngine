# Gap-fix: Science Vessel's printed Detector trait, via a new innate-ability slot on `UnitDef`

Not a numbered milestone from `docs/implementation-plan.md` — this doc records a gap found and
closed post-M11.6, pre-Brood-War, in the same bucket as the other standalone fixes listed in
`CLAUDE.md`'s "Current status". Base game only in its own scope; it also revises Brood War's
`docs/brood-war-plan.md` Decision D4, since D4 anticipated this exact category of gap and picked
a different shape than the one adopted here.

## The gap

`docs/rules.md` **`KEY-BG-040`**: "**Detector:** cancels the cloaking ability of enemy units in
the same skirmish; if a player has any front-line or supporting unit with detector, opposing
units' cloaking has no effect in that skirmish."

`KEY-BG-040` was fully implemented, but only as something a card or module *grants*
(`Ability.GrantsDetector`, `GrantsDetectorIfUnitPresent` (Parasite), `GrantsDetectorIfOwnBaseInArea`
(Air Support's Cloaking Detector module)). In the physical game, Terran's **Science Vessel** is a
Detector unit by printed Faction Sheet trait, with no card involved at all. Nothing in the engine
granted it: `UnitDef` had no such field, `BattleDecider.hasActiveDetector` had no such branch, and
`docs/rules.md` didn't even record a rule for it — confirmed via a full sweep of `Ability`,
`HookRegistry`, `BattleDecider`, `UnitDef`, and `docs/rules.md` before this fix.

## What changed, in one sentence

`UnitDef` gains a printed `PVector<Ability.Innate> abilities` (a new marker sub-interface of
`Ability` narrowing which variants may be attached directly to a unit type); Science Vessel's own
catalog entry carries `[Ability.GrantsDetector()]`; `BattleDecider.activeAbilitiesFor` folds a
present unit's own printed abilities into the same pooled, `HookPoint`-classified list a
card/module grant already contributes to, so every existing Detector consumer
(`hasActiveDetector`, `isCloakedAndUndetected`, Spider Mines' `requiresOpposingLacksDetector` gate)
needed **zero changes**.

## Why this shape, not a plain boolean

`docs/brood-war-plan.md`'s Decision D4 had already anticipated this category of gap (Brood War's
own Cloaking/Sacrifice/Collateral Damage unit traits) and picked plain `boolean` fields on
`UnitDef`, explicitly *not* `Ability` variants routed through `HookRegistry` — citing
`docs/plans/gap-fix-assist-printed-unit-property-plan.md` as the reason. The user was shown this
conflict directly before implementation and chose the other direction: a genuine
`Ability`-based innate-ability slot, narrowed by a new marker sub-interface so it can't hold
nonsensical (card-only) variants like `Splash` or `RecallsOneUnit`.

The reason this shape works here, unlike Assist's original mistake, is mechanical rather than
philosophical: Assist's bug was that it was modelled as a card-granted ability when **no card ever
granted it** — the machinery was dead code, exercised only by synthetic test doubles. Detector's
existing consumer (`BattleDecider.hasActiveDetector`) already reads from one pooled
`PVector<Ability>` of abilities active for a side in a skirmish
(`BattleDecider.activeAbilitiesFor`), built by combining several real, already-exercised sources
(standard card, reinforcement card, play-area technology) and filtered by `HookPoint` downstream.
Adding "each present unit's own printed abilities" as one more source to that same pool is not a
parallel, unreachable mechanism the way `Ability.GrantsAssist` was — it flows through the exact
pipeline every card-granted Detector already uses. This is also why it generalizes cleanly to a
future Brood War unit-intrinsic `GrantsCloaking`: once that lands, it's a catalog-data change plus
a one-line `Ability.Innate` `permits` extension, no new decider plumbing.

## Design

### `Ability.Innate` marker sub-interface

`src/main/java/engine/catalog/Ability.java`:

```java
sealed interface Innate extends Ability permits GrantsDetector {
}
```

`GrantsDetector`'s declaration changed from `implements Ability` to `implements Innate` (still a
transitive `Ability` — no consumer that pattern-matches on the concrete record needed to change).
Only `GrantsDetector` implements it today; a future BW unit-intrinsic Cloaking variant is expected
to extend the `permits` list, not replace the mechanism.

### `UnitDef.abilities`

`src/main/java/engine/catalog/UnitDef.java` gains a trailing `PVector<Ability.Innate> abilities`
field, plus a 10-arg convenience overload constructor defaulting it to empty — mirroring the
`Ability.Gain`/`faceUp` precedent of keeping the old shape as a default-parameter overload, so only
Science Vessel's own `CatalogFixtures.units()` entry needed editing; all other ~24 unit
constructions kept compiling unchanged.

### Consumption

`BattleDecider.activeAbilitiesFor` now also `.plusAll(innateAbilitiesFor(catalog, frontLine,
ownSupport))` on its return value — a new private helper folding the front-line unit's and each
supporting unit's own `UnitDef.abilities` into the pool, ungated (a unit's own printed trait needs
no `BTL-BG-180` icon match or reinforcement-eligibility check, unlike a Combat card's `abilities()`).
No other method changed.

## Catalog schema / data

- `CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 35 → 36 (reflection-based export needed no other
  change).
- `src/test/java/engine/catalog/catalog.golden.json` regenerated via `./gradlew catalogExport`.
- `docs/data/units.csv` gained a `detector` column, `TRUE` only for `terran_science_vessel`.

## Tests

- `UnitDefCombatStatsTest`: `Expected` gained a `detector` field; a new
  `exactlyOnePrintedDetectorUnitCarriesAnInnateGrantsDetector` test (mirroring the Assist fix's
  "exactly N, here it is" shape); two new serialization round-trip tests
  (`unitDefWithInnateAbilityRoundTripsThroughSerialization`/`...Without...`).
- `BattleDeciderTest`: new `innateDetectorFromAPrintedUnitTraitCancelsOpposingCloakingWithNoCardInvolved`
  — a skirmish where the *only* source of Detector is a supporting Science Vessel (no card/module
  grant at all), proving `hasActiveDetector`/`isCloakedAndUndetected` pick it up; the existing
  `resolveSkirmishDivertsACloakedUndetectedFrontLineDestructionIntoAWithdrawalPause` test (no
  Detector source present at all) already serves as the negative control and needed no change.
- `./gradlew verify` clean.

## Docs

- `docs/rules.md` — a component-data note under `KEY-BG-040`, in the same style as `KEY-BG-080`'s
  Assist note, recording that Science Vessel's Detector is a printed unconditional unit trait (not
  previously stated anywhere in `rules.md`) and naming the modelling vehicle.
- `docs/api-reference.md` — `UnitDef`'s record shape and the `Ability`/`Ability.Innate` narrative in
  §9's "Combat abilities" subsection; `CATALOG_SCHEMA_VERSION`'s stated value corrected to 36 (and
  the two prior, previously-unnarrated 33→34→35 jumps noted rather than left silently wrong).
- `docs/brood-war-plan.md` Decision D4 — rewritten (see "Why this shape" above): Cloaking gets the
  same `Ability.Innate` vehicle when BW7 lands it; Sacrifice/Collateral Damage's own vehicle (new
  `Ability.Innate` variant vs. plain boolean) is left an open call for BW7, since neither fires at
  a timing any existing `Ability`/`HookPoint` shape covers today.

## Out of scope

- Brood War's own Cloaking/Sacrifice/Collateral Damage implementation (BW7) — this fix only revises
  the *decision* those milestones will build against.

> **Later correction (post-data Brood War plan revision).** The BW milestone numbers above predate
> the plan's re-derivation against the real `docs/data/bw_*` component data: the keyword milestone is
> now **BW8**, not BW7. More substantively, `bw_units.csv` shows that **no unit prints Collateral
> Damage** — its only carriers are cards (Siege Mode, Improved Flyer Attack, the Heroic Strategy
> Event card, Mengsk's Scorched Earth Policy), so it never touches `UnitDef` at all. Cloaking (Lurker,
> Dark Templar) and Sacrifice (Infested Terran, Scourge) are the only printed traits, and only
> Sacrifice's vehicle remains an open call. The `Ability.Innate` mechanism this fix introduced is
> unaffected and is still D4's chosen vehicle for Cloaking. Nothing in this document's own
> implementation record changed.
- Revisiting whether any other keyword is mis-sourced — Cloaking/Splash/Cancel are genuinely
  card-granted per their own printed text and are not in question here.

## Exit criteria

1. `docs/data/units.csv` carries `detector`; `UnitDef.abilities` exists; `Ability.Innate` exists,
   permitting only `GrantsDetector`.
2. Science Vessel's own `CatalogFixtures` entry is the only `UnitDef` construction using the new
   11-arg constructor.
3. `BattleDecider.hasActiveDetector`/`isCloakedAndUndetected` are byte-for-byte unchanged.
4. New tests pass against real catalog data (no synthetic test-double ability needed for the
   positive case).
5. `catalog.golden.json` regenerated at schema version 36.
6. `docs/rules.md` note, `docs/api-reference.md`, `docs/brood-war-plan.md` D4, and `CLAUDE.md` all
   updated.
7. `./gradlew verify` clean, with `KEY-BG-040` still `yes | yes` on the coverage dashboard.
