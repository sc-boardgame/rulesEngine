# BW2 — Resource tokens & the payment refactor

Brood War plan reference: `docs/brood-war-plan.md` §6 "BW2 — Resource tokens & the payment
refactor" (see also Decision D8 and its "Data revision" note, and A7).

**Goal:** get the expansion's one wire-contract break out of the way before anything downstream
depends on it, and make `RES-BW-105` real.

## As implemented

Landed as designed against D8/A7, with two scope corrections the real command surface forced (see
"Corrections to the plan" below) and one deliberate deferral (see "Left open").

### `engine.command.Payment`

A new top-level record, `Payment(Map<ResourceCardId,Integer> workers, Map<ResourceType,Integer>
tokens)`, plus a single-arg `Payment(workers)` convenience constructor defaulting `tokens` to
empty — the base-game shape every existing payment used before this milestone. Placed in
`engine.command` (sibling to `Command`, not nested inside it) per D8's own naming.

### The wire-contract break

Every command whose payment was a bare `Map<ResourceCardId,Integer>` now carries a `Payment`
instead. D8 named **seven**: `BuildWorkers`, `BuildTransport`, `BuildUnit`, `BuildBase`,
`PurchaseBuildingOrModule`, `PurchaseTechnology`, `UseStartOfBattleAbility`. The real count is
**ten** — `Command.UseIndustrialStrategy` (added at M11.2, after D8 was drafted) and
`EventCardResolution.PurchaseBuildingOrModuleChoice`/`PurchaseTechnologyChoice` (M11.5) carry the
exact same shape and needed the exact same break; treating them differently would have left a
worker-only payment field standing right next to nine `Payment` ones, undiscoverable by a client
scanning the wire shapes for "does this pay with tokens." Migrated together with the other seven,
not split into a follow-up gap-fix.

`Player` gained a new trailing field, `PMap<ResourceType,Integer> resourceTokens` — empty for
every base-game player, since nothing in the base game grants one. **Deliberately placed last**
rather than grouped next to `workerPool`: `Player`'s existing ~180 call sites across `src/main` and
`src/test` construct it positionally with no shared factory, so a mechanical trailing-argument
append (script-verified against every occurrence) was the only tractable way to touch all of them
correctly. This is a readability trade against a purely mechanical safety win for a record this
widely constructed; a future milestone is free to reorder it if `Player`'s shape gets a reason to
change anyway.

Every event that used to carry a payment's classified outcome (`Map<ResourceCardId,CardPayment>
payments`) gained a new `Map<ResourceType,Integer> tokensSpent` field alongside it — the
resource-token half of the same fact, computed by `decide` and only ever installed by `Applier`
(docs/architecture.md §3.1). Twelve `Event` shapes, and their `RedactedEvent` mirrors (all fully
public — a resource payment, tokens included, is an open physical act at the table, the same
treatment `payments` already had): `WorkersBuilt`, `TransportBuilt`, `UnitBuilt`, `BaseBuilt`,
`BuildingPurchased`, `ModulePurchased`, `TechnologyPurchased`, `IndustrialStrategyUsed`,
`BattleWideDetectorGranted`, `BuildingGrantedByEventCard`, `ModuleGrantedByEventCard`,
`TechnologyGrantedByEventCard`. Trailing in ten of the twelve; inserted immediately ahead of `rng`
in `TechnologyPurchased`/`TechnologyGrantedByEventCard` specifically, so the RNG-carrying field
convention those two already followed stayed intact.

### `RES-BW-105`: classification, application, and offering

`BuildDecider.classifyPayment` (both overloads) now takes a `Payment` instead of a raw map.
`payment.tokens()` is validated against `Player.resourceTokens` first — refused with the new
`Rejection.InsufficientResourceTokens(ResourceType type, RuleId rule)` if it claims more of a type
than the player currently holds — then folded straight into the same mineral/gas running totals
`payment.workers()` already contributed, so a token spend and `SPO-BG-060`'s one-resource discount
reduce the same shared total independently and combine freely on one candidate. No separate
`Ruleset.broodWar()` gate anywhere in this path: a base-game player's `resourceTokens` is
structurally always empty (no producer exists yet — Leadership/Event cards land in BW3/BW9/BW11),
so *any* claimed token there is already caught by the "more than held" check. This mirrors the
project's existing precedent for a structural rather than an explicit-branch invariant (Mind
Control's per-player cap, A15) — flagged here explicitly in case a future milestone's review
expects a `CatalogAvailabilityQuery`-style gate the way BW1's own components needed one; this fact
isn't catalog data, so that mechanism doesn't apply.

`ResourcePaymentApplier.applyResourcePayment` gained a `Map<ResourceType,Integer> tokensSpent`
parameter, decrementing `Player.resourceTokens` by the folded amount per type — mechanical, since
`decide` already validated the spend is legal.

`LegalCommandGenerator` now offers a token-assisted `Payment` alongside the worker-only one
wherever it already offered a payment at all:

- **`pricings()`** (the five construction commands' own full/discounted-price enumerator) gained
  two new candidates — a token-assisted full price and a token-assisted discounted price — each
  computed by `tokenAssistedPayment`: spend as many of the player's own tokens as the price can use
  (capped at its printed amount per type, since a token only ever shaves an existing charge), then
  cover the remainder the same canonical worker way `pricings()` already used. The candidate count
  still stays bounded — at most four `Payment`s per item now (full/discounted × worker-only/token-
  assisted) instead of two, all still driven by the same `Optional`-returning canonical helpers.
- **The three simple non-discount call sites** (`PurchaseTechnology`, `UseStartOfBattleAbility`,
  `UseIndustrialStrategy`) gained a shared `paymentOptions()` helper doing the same thing without
  the discount dimension.
- A new `TokenSpend(int mineral, int gas)` record and `tokenSpend()`/`tokenCountOf()` helpers back
  both call sites — the one place the "how many tokens can this cost actually use" arithmetic lives.

### Corrections to the plan

- **Ten payment-carrying shapes, not seven** — see "The wire-contract break" above.
- **`Player.resourceTokens` is a trailing field, not one grouped with `workerPool`** — a pragmatic
  concession to the ~180-call-site blast radius, recorded above rather than left to look like an
  oversight.

### Left open

- **`legalCommands` doesn't yet suggest a token-assisted `Payment` for the two card-funded-grant
  `EventCardResolution` choices** (`PurchaseBuildingOrModuleChoice`/`PurchaseTechnologyChoice` —
  Base Construction/Brilliant Engineering/Technological Advance/Technological Breakthrough).
  `decide` accepts a token-assisted payment there exactly the same way it does for an ordinary
  purchase (the wire-contract break covers both), so this is purely an enumeration gap, the same
  category of gap the base game's own force-mining/discount-offering fixes closed pre-Brood-War.
  Deliberately left for a later milestone because it is presently **unreachable in practice**: no
  producer of resource tokens exists until BW3's Storage Facilities (Stage I Leadership) or BW9/
  BW11's Encrypted Data Chip/Xel'Naga Artifact (Event cards), so no real game can reach a state
  where this gap matters before those milestones land anyway.

## Tests

- `ResourceTokensDeciderTest` (new, `engine.reduce.decider`): `classifyPayment`'s token half —
  token-only payment, token-assisted combined with a worker assignment, claiming more tokens than
  held (refused), claiming a token with none held at all (the base-game shape), and a token spend
  combined with `SPO-BG-060`'s special-order discount.
- `ResourcePaymentApplierTest`: one new apply-fold test proving `tokensSpent` decrements
  `Player.resourceTokens` by exactly the folded amount per type, independent of any card payment
  folded in the same call.
- `ResourceTokensLegalCommandsTest` (new, `engine`): the BW2 exit criterion directly —
  `legalCommands` offers a token-assisted `BuildWorkers` alongside the worker-only one when the
  player holds a useful token, and offers *only* the worker-only one when it doesn't (the base-game
  shape, unchanged).
- `GameStateSerializationTest`: one new round-trip test for a `Player` holding non-empty
  `resourceTokens`.
- `RuleCoverageReportTest`: `RES-BW-105` added to the milestone's own implemented-and-tested set.
- `WireManifestTest`: `docs/data/wire-manifest.json` regenerated (`InsufficientResourceTokens`, and
  every payment-carrying shape's `tokensSpent` field, now present).
- Every pre-existing base-game test that constructs one of the ten payment-carrying commands, one
  of the twelve payment-carrying events, or a `Player` at all, was mechanically re-encoded to the
  new shapes (`new Payment(...)` wrapping, a trailing `Map.of()` `tokensSpent`/`resourceTokens`
  argument) — proving the base game's own golden replays and property tests are byte-identical
  once re-encoded, exactly D8's own exit criterion. `./gradlew verify` is green with the full
  layered suite (1209 tests, +9 over the pre-BW2 baseline).

## Scope confirmed unchanged

No `Catalog`/`CatalogExporter` schema change — resource tokens are runtime `Player` state, not
catalog data, so `CATALOG_SCHEMA_VERSION` stays at 37. No `Frame`/`Flow` shape changed. No base-game
`Decider`/`Applier` branch reads `Ruleset.broodWar()` anywhere in this milestone's own code, for the
structural reason given above.
