# Gap-fix plan: a tech-required unit's destroy-cost must predate the Build order

Not a numbered milestone — a modelling gap in the M10.1 tech-required-unit implementation
(`BLG-BG-070`/`080`/`090`), reported by the user against the shipped code. Governs both rulesets:
base game's Guardian Aspect / Summon Archon, and Brood War's Guardian And Devourer Aspect / Lurker
Aspect / Summon Archon and Dark Archon.

## The gap

`docs/rules.md` **`BLG-BG-090`**:

> Building a tech-required unit requires destroying specific existing friendly unit(s) on the
> active planet as an additional cost. **"Existing" means a unit that was on the active planet
> before the Build order was executed**; the new unit is placed in the area where a destroyed
> unit stood.

`BuildDecider.validateDestroyCost` only checked that the named `UnitId`s currently exist in
`state.units()`, are owned by the builder, and sit in the target area/type — it never distinguished
a unit that predated the order from one built by an *earlier* `Command.BuildUnit` within the same
order. `EngineImpl.reduce` folds each command's events into state immediately, so nothing stopped
building a Mutalisk and then, in a second `BuildUnit` in the same order, destroying that very
Mutalisk to build a Guardian or Devourer. `Frame.BuildFrame` tracked only a running *count*
(`unitsBuilt`), never *which* units were built, so there was no state to check the destroy-cost
against.

## What changes, in one sentence

`Frame.BuildFrame` gains `PSet<UnitId> builtThisOrder`, accumulated by `BuildApplier` every time a
unit is built; `BuildDecider.validateDestroyCost` and `LegalCommandGenerator.legalTechRequiredBuildUnit`
both refuse/exclude a destroy-cost candidate that's a member of it.

## Files touched

- `src/main/java/engine/state/Frame.java` — `BuildFrame` record gains `PSet<UnitId> builtThisOrder`.
- `src/main/java/engine/reduce/applier/BuildApplier.java` — `applyBuildingStarted` seeds it empty;
  `applyUnitBuilt` folds in `event.unit()`; every other method reconstructing `BuildFrame`
  (`applyBuildStepAdvanced`, `applyBaseBuilt`, `applyBuildingPurchased`, `applyModulePurchased`,
  `markDiscountUsed`) threads it through unchanged.
- `src/main/java/engine/reduce/applier/LeadershipApplier.java` — `applyUnitBuiltOntoLeadershipCard`
  mirrors `applyUnitBuilt`'s fold, for the same reason its Javadoc already gives ("mirrors
  `BuildApplier.applyUnitBuilt` exactly").
- `src/main/java/engine/reduce/decider/BuildDecider.java` — `validateDestroyCost` rejects (reusing
  `Rejection.InvalidTechRequiredUnitDestroyCost`/`RuleId.BLG_BG_090` — no new `Rejection` type) any
  `destroyId` present in `frame.builtThisOrder()`.
- `src/main/java/engine/LegalCommandGenerator.java` — `legalTechRequiredBuildUnit`'s candidate
  filter excludes `frame.builtThisOrder()` members, so `legalCommands` never offers a command
  `decide` would refuse.
- Mechanical fallout: `BuildFrame` is a record, so every direct `new Frame.BuildFrame(...)` call
  site needed a trailing `HashTreePSet.empty()` argument — ~68 sites, almost all test fixtures
  (`DeciderTest.java`, `GameStateFixtures.java`'s two shared helpers, `EngineTest.java`, and a
  handful of single-use fixtures elsewhere). No behavioral content in that pass; every one keeps an
  empty set except the new tests below, which populate it deliberately.

## Tests

- `ApplierTest` — extended `unitBuiltAddsTheUnitAndUpdatesTheFramesTally` to assert
  `builtThisOrder` gains the unit; added a companion test proving a second `UnitBuilt` accumulates
  rather than replaces.
- `EngineTest` — new regression test chaining two real `engine.reduce` calls (build a Mutalisk,
  then attempt to destroy it for a Guardian in the same order): asserts
  `Refused(InvalidTechRequiredUnitDestroyCost)`. This is the scenario `DeciderTest` alone can't
  cover, since it never applies between two `decide` calls.
- `DeciderTest` — companion non-regression test: a Mutalisk placed in the fixture (i.e. genuinely
  pre-existing, not built by the command under test) still pays the cost correctly.
- `LegalCommandGeneratorTest` (or wherever `legalTechRequiredBuildUnit` is covered) — a case where
  the only unit of the required type present was built this order offers no destroy-cost candidate
  for it.
- `GameStateSerializationTest` — round-trips a `BuildFrame` with a non-empty `builtThisOrder`.

## Docs updated in the same commit

- `docs/api-reference.md` — `BuildFrame` row's shape and description; gap-fix notes on the
  `BuildUnit` command row and the `InvalidTechRequiredUnitDestroyCost` rejection row.
- `docs/rules.md` — unchanged; `BLG-BG-090`'s text already said this, the code just didn't enforce
  it.

## Non-negotiable properties

None touched. The new fact (`builtThisOrder`) is folded into `apply` mechanically from data
`decide` already put on `Event.UnitBuilt` — no rule evaluation moves into `apply`. No event shape
change, no randomness, no I/O, no new `GameState` top-level shape (only a `Frame` variant's own
field).

## Exit criteria

1. `BuildDecider`/`LegalCommandGenerator` agree: a unit built earlier in the same order can never
   pay a tech-required unit's destroy-cost.
2. `./gradlew verify` clean, `RuleId.BLG_BG_090` still `yes | yes` on the coverage dashboard.
