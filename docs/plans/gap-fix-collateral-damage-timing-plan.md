# Gap-fix plan: Collateral Damage is checked after all skirmishes

Not a numbered milestone — a timing gap in the BW8.3 Collateral Damage implementation
(`KEY-BW-240`, `BTL-BW-205`), raised by the user against the shipped code. Known since the BW11
event-card work, which added Heroic Strategy as a further Collateral Damage source on the same path.

## The gap

Timo's rules reference, `docs/reference/Ambiguous_rules_HQ_revised.pdf` ("Collateral Damage Timing
(Brood War)"), rules:

> Collateral damage is checked for and triggered after ALL skirmishes are resolved (rather than
> after each individual skirmish).

The engine checked it inside each skirmish's own end-of-Destroy-Units stage
(`SkirmishPipeline`), parked that skirmish on a `PendingBattleDecision.AbilityPause` of kind
`COLLATERAL_DAMAGE`, and had the owner choose before the next skirmish could open. That applied to
every source: the printed Combat/Technology cards (Siege Mode, Increased Reaver Capacity, Improved
Flyer attack) and Heroic Strategy's conditional grant alike, since all of them are the same
`Ability.GrantsCollateralDamage`.

## What changes, in one sentence

A skirmish now only records the trigger (`Event.CollateralDamageTriggered`, appended to a new
`Frame.BattleFrame.triggeredCollateralDamage` queue) and never pauses; once every skirmish has
resolved, `BattleDecider.autoTransition` settles the queue before Step 8 opens, the attacker's
entries before the defender's (`BTL-BG-220`), each one either awaiting
`Command.ChooseCollateralDamageTarget` or fizzling (`Event.CollateralDamageResolved` alone).

## Decisions

- **What is checked when.** The grant's own conditions (Improved Flyer attack's Guardian gate,
  Heroic Strategy's health lead or hero) are evaluated when the skirmish resolves, because they
  depend on that skirmish's cards and frozen final values (`BTL-BG-190`), which are discarded with
  it. Whether the front line was "not destroyed during the Resolve Skirmishes step", and whether
  any target is left, are checked when the choice falls due — after all skirmishes. So a front
  line that survives its own skirmish but dies in a later one (e.g. to a battle-wide forced
  destroy) no longer triggers, and a second trigger whose only target an earlier one took fizzles.
- **Order.** All entries fall due at the same moment, so `BTL-BG-220` puts the attacker's first.
  Within one side, entries keep the order their skirmishes resolved in; they are interchangeable
  (every entry re-checks the same live candidates), so the printed "player chooses their order"
  has nothing to choose between.
- **Before splash damage.** The PDF places the check at the end of the Resolve Skirmishes step,
  which still precedes Step 8 (`BTL-BG-240`); the frame stays at `RESOLVE_SKIRMISHES` until the
  queue is empty.
- **Two grants on one front line** record two equal entries, as they paused twice before.

## Files touched

- `engine.state.TriggeredCollateralDamage` (new), `Frame.BattleFrame.triggeredCollateralDamage`
  (trailing field; a 17-argument constructor keeps old call sites compiling), serialization proxy.
- `Event.CollateralDamageChoiceAwaited` → `CollateralDamageTriggered` + `CollateralDamageResolved`;
  matching `RedactedEvent`s (flattened to `skirmishIndex`, `side`), `EventRedactor`, `Applier`.
- `PendingBattleDecision.AbilityPause.Kind.COLLATERAL_DAMAGE` removed.
- `SkirmishPipeline` (record, don't pause), `BattleQuery.collateralDamageDue`/
  `nextCollateralDamageEntry`, `BattleDecider.autoTransition`,
  `SkirmishResolutionDecider.collateralDamageStillDue`/`decideChooseCollateralDamageTarget`,
  `LegalCommandGenerator.legalChooseCollateralDamageTargets`.
- `docs/rules.md` (`KEY-BW-240` clarification), `docs/api-reference.md`,
  `docs/data/wire-manifest.json`.

## Wire contract

`Command.ChooseCollateralDamageTarget` is unchanged. The redacted event
`CollateralDamageChoiceAwaited` is gone; `CollateralDamageTriggered(skirmishIndex, side)` and
`CollateralDamageResolved(skirmishIndex, side)` are new. `BattleFrame` gains
`triggeredCollateralDamage`, and `AbilityPause.Kind` loses `COLLATERAL_DAMAGE`. Clients that offered
the choice from `legalCommands` keep working; ones that keyed off the old event or pause kind need
updating. No catalog change.

## Tests

`BattleDeciderTest` (Collateral Damage section): waits for the last skirmish; refused while a
skirmish is unresolved; fizzles when the front line dies in a later skirmish; attacker's before
defender's; a later trigger fizzles when an earlier one took the last target; no candidate fizzles
before Step 8; plus the real-card carriers. The D3 two-pauses-on-one-side tests now pair a synthetic
forced destroy with Spawn Broodling, since Collateral Damage no longer pauses.
`BattleDeciderHeroicStrategyTest`, `BattleApplierTest` (append/remove fold),
`GameStateSerializationTest` (queue round-trip).
