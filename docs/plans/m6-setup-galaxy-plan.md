# M6 build-order plan — detailed record

This document is the M6 analogue of `docs/plans/m4-build-order-plan.md` and
`docs/plans/m5-regrouping-plan.md`: full rule text, a codebase gap analysis, the design
decisions locked in with the user before any code was written, and the sub-milestone
breakdown. Read this before implementing any M6.x sub-milestone.

---

## Why M6 was split

`docs/implementation-plan.md`'s M6 section reads as one milestone ("replace the M1 fixture
builder with real interactive setup"), but it is, rule-surface-wise, at least as large as M4
and M5 combined: `SET-BG-*` (10 rules) and `GAL-BG-*` (15 rules) is 25 rule IDs — comparable to
M5's `REGR-BG-*` + `WIN-BG-*` (28) — but far heavier per rule, because Galaxy setup is a
multi-round, spatially-constrained, highly interactive placement subsystem (two placement
rounds, forced-route detection, z-axis placement, starting-force placement under real unit
limits) where M5's Regrouping steps were mostly formulaic cascades. It also carries a
foundational fix M4/M5 both deferred to it by name (`Player` gaining a real `faction` field,
retiring `Catalog.leaders()`'s stand-in role) and the one true "nothing exists yet" problem
none of M1–M5 had to solve: **there is currently no way to create a brand-new game at all** —
`Engine.reduce` only ever operates on an already-legal `GameState`.

Same reasoning as M4/M5: split along rule-ID and dependency seams, catalog/schema work first,
content last, cross-cutting/dispatch-shape changes sequenced deliberately.

---

## Confirmed scope boundary (base game only; Brood War ignored throughout)

Every `SET-BW-*` and `GAL-BW-*` rule (`SET-BW-005/006/007/008/009/065/075`, `GAL-BW-145`) is
**out of scope for M6**, deferred to M12 exactly like every other `-BW-` rule family so far
(`docs/implementation-plan.md`'s M12 section: "merge all `-BW-` rules as data + ruleset flags"). This
includes `SET-BW-075`'s Leadership-card-choice step and `GAL-BW-145`'s Leadership-driven
starting units, both of which only exist because Brood War replaces the Faction Sheet as the
source of starting units — base-game play keeps using `GAL-BG-140`'s Faction-Sheet-driven
starting units untouched. `Ruleset.broodWar` is read nowhere new by M6; every SET/GAL handler
this milestone writes runs unconditionally, the same way M1–M5's handlers did before any `-BW-`
rule needed the flag for real.

`VAR-*` variant flags (Team Play, Galactic Conquest) are M13 scope and untouched.

---

## Full base-game rule inventory (verbatim, BG only)

### Setup (`SET` prefix)

- **[SET-BG-010]** Randomly determine the first player, who takes the first player token.
- **[SET-BG-020]** Starting with the first player and proceeding clockwise, each player chooses
  (or randomly determines) a faction and takes all of that faction's components.
- **[SET-BG-030]** Place the conquest track beside the play area and each faction's conquest
  marker on the "0" space.
- **[SET-BG-040]** Place the depletion tokens in a pile within reach of all players.
- **[SET-BG-050]** Separate the Event cards into Stage I, Stage II, and Stage III groups and
  shuffle each group separately.
- **[SET-BG-060]** In games of fewer than six players, remove cards from the Stage I and Stage
  II groups before assembling the deck: 5 players → remove 5 from each; 4 players → 10 from
  each; 3 players → 15 from each; 2 players → 20 from each. Removed cards are returned to the
  box unseen.
- **[SET-BG-070]** Assemble the **Event deck** by stacking the groups so Stage I is on top,
  Stage II in the middle, and Stage III on the bottom. The Event deck is never shuffled again
  during the game.
- **[SET-BG-080]** Set up the galaxy (see `GAL-BG-*`).
- **[SET-BG-090]** Each player separates their faction's Technology cards (bearing the
  technology symbol) from their Combat cards to form a separate **Technology deck**; the
  remainder forms the **Combat deck**.
- **[SET-BG-100]** Each player shuffles their Combat deck and draws a starting hand of six
  Combat cards. (A player controlling a Terran faction draws eight instead of six.)

### Setting up the galaxy & placing starting forces (`GAL` prefix)

- **[GAL-BG-010]** Randomize the planet tokens face-down. Starting with the first player and
  proceeding clockwise, each player draws two planet tokens, reveals them, and takes the two
  cardboard planets that correspond to those tokens.
- **[GAL-BG-020]** Return all drawn planet tokens to the box. In games of fewer than six
  players, also return any unused planets (and their tokens) and the components of any faction
  not in play.
- **[GAL-BG-030]** First round of planet placement: the first player places one of his two
  planets in the center of the table, and may then optionally place a base on any area of it.
- **[GAL-BG-040]** Continuing clockwise, each remaining player places one of his two planets
  adjacent to a planet already on the table, connecting them with a normal navigation route, and
  may then optionally place a base on any area of the planet just placed.
- **[GAL-BG-050]** A planet may be placed in any position/orientation as long as it connects via
  a normal navigation route to at least one planet already on the table.
- **[GAL-BG-060]** If a newly placed planet's position allows it to connect to more than one
  already-placed planet via normal navigation routes, all such possible routes **must** be
  placed (forced navigation route placement).
- **[GAL-BG-070]** Second round of planet placement: proceeds like the first but (a) in reverse
  order — the last player to place now places first, then continues counter-clockwise — and (b)
  each player places his remaining (second) planet.
- **[GAL-BG-080]** If a player did not place his base during the first round, he **must** place
  it on his second planet. Each player ends setup having placed exactly one base on one planet.
- **[GAL-BG-090]** Each player takes one z-axis navigation route (a matching pair of cardboard
  pieces sharing a color and number).
- **[GAL-BG-100]** Beginning with the first player and proceeding clockwise, each player places
  both ends of one z-axis navigation route: the major end into any available navigation-route
  slot on any planet, and the minor end into any available slot on any **other** planet.
- **[GAL-BG-110]** The two ends of the same z-axis navigation route may never connect to the
  same planet.
- **[GAL-BG-120]** If there are not enough available slots to legally place both ends of a
  player's z-axis route, neither end is placed and the route is returned to the box.
- **[GAL-BG-130]** Each player claims all Resource cards corresponding to the planet on which he
  placed his base, placing them non-depleted (normal) side up.
- **[GAL-BG-140]** Beginning with the first player and clockwise, each player places his
  starting units (listed on the back of his Faction Sheet) on any areas of the planet containing
  his base, and places his single starting transport on any one navigation route connected to
  that planet.
- **[GAL-BG-150]** Each player receives the listed number of worker tokens into his Worker Pool.
- **[GAL-BG-160]** When placing starting units, a player may not exceed any area's unit limit
  (see `UNIT-BG-010`).

### Reclaimed from M4.5's deferral (`UNIT` prefix)

M4.5 stubbed these four because the data they need didn't exist before real Setup/Galaxy —
`docs/plans/m4-build-order-plan.md`'s own exit note calls this out by rule ID. M6 is where that data
finally exists, so these come back for real:

- **[UNIT-BG-010]** Each area has a unit limit (shown by yellow unit-limit icons); the number of
  units in an area may never exceed its limit, except when the active player is starting a
  battle (see `MOB-BG-090`).
- **[UNIT-BG-020]** Unit limits restrict only units; bases are not units and do not count toward
  an area's unit limit.
- **[UNIT-BG-040]** A player may only build unit types allowed by the buildings he has
  constructed; each building shows the unit types it enables. Every faction begins with one
  building pre-printed on its Faction Sheet.
- **[UNIT-BG-080]** Zerg factions have no Supply modules; instead a Zerg player's unit build
  limit equals twice the number of distinct building **types** on his Faction Sheet (multiple
  levels of the same type do not count). Zerg start with one building → build limit 2; with all
  three building types built → build limit 6.

`UNIT-BG-030` (the unit build limit itself) is already implemented (M4.1); `UNIT-BG-050`/`060`
(physical component-count limits) stay deferred — no reason for M6 to touch them, no milestone
has claimed them yet.

### One rule outside both prefixes, reclaimed here as a side effect

- **[BLG-BG-060]** Each faction begins the game with one first-level building pre-printed on its
  Faction Sheet. Not a `SET`/`GAL` rule, but it fires at the same moment `SET-BG-020`'s faction
  choice does (a starting building is a Faction Sheet fact, not a galaxy fact), so M6 folds it in
  alongside faction choice rather than waiting for M10's real `BLG-BG-*` milestone.

---

## Codebase findings that drove the split

### Finding 1 — there is no way to create a new game at all

Every milestone through M5 either operated on a state `GameStateBuilder` (test-only) built
directly, or on a state a prior `reduce` call produced. `Engine`'s only three methods
(`reduce`/`viewFor`/`legalCommands`) all take an existing `GameState` as input — nothing
produces the *first* one. M6 needs a genuine bootstrap: a minimal pre-game `GameState` (players
present with empty/default fields, nothing placed, a seeded `Rng`, the chosen `Ruleset`) that a
real client can hand to `Engine.reduce` to drive Setup through ordinary commands from there.
This bootstrap evaluates no rule at all — it is the production analogue of `GameStateBuilder`,
not a `decide`/`apply` concern — so it lives as a pure factory outside the reducer, the same
category of code `GameStateBuilder` already occupies for tests (confirmed with the user).

### Finding 2 — `Player.faction` doesn't exist; `Catalog.leaders()` was always a stand-in

`Catalog.leaders(): Map<PlayerId, Faction>` has carried the per-faction cost-lookup weight since
the standalone Faction/Race fix (between M5.4 and M5.5), and CLAUDE.md's own M4.5 entry names
the gap directly: *"per-faction costs need a `Faction` per player, but `Player` has none
(deferred to M6)."* `SET-BG-020` is a real, per-game **player choice** ("each player chooses...
a faction"), not a printed fact — so it cannot stay catalog data once Setup is real. M6 adds
`Player.faction: Faction`, threaded through every `Applier` copy-helper and direct `new
Player(...)` call site (mechanical, the same shape M5.7 gave `Player.eliminated`), and every
`Catalog.leaders()` call site (`BuildDecider`, `ConstructionQuery`'s callers, `LegalCommandGenerator`)
switches to reading `player.faction()` directly. `Catalog.leaders()` itself is retired once
nothing depends on it — this is a real, load-bearing removal, not a rename.

`GameStateBuilder`/`CatalogFixtures`/`GameStateFixtures` are explicitly **not** required to
migrate (confirmed with the user — GameStateBuilder stays a test-only fixture, additive Setup
doesn't touch it). `GameStateBuilder` gains a `.faction(playerId, faction)` step so its own
`Player` records satisfy the new field explicitly, rather than relying on the (about-to-be-
retired) `Catalog.leaders()` lookup implicitly.

### Finding 3 — the galaxy has no position data, and shouldn't get any

`GAL-BG-060`'s forced-route rule ("if a newly placed planet's position allows it to connect to
more than one already-placed planet... all such routes must be placed") sounds like it needs
real 2D geometry. It doesn't. `docs/architecture.md §4`'s state-model principle 4 ("no redundant
state... if a fact is fully derivable, it isn't stored separately") already killed
`Planet.connectorSides` for exactly this reason, and the same argument kills a stored
`Planet.position`: every already-placed planet's relative grid position is fully recoverable by
walking `GameState.routes()`'s `NormalRoute` edges alone. `Planet.Side` is a fixed 4-direction
abstraction (confirmed with the user: real planets always have this shape, just a subset of the
four possible connectors) — pick a fixed direction vector per `Side` (`NORTH = +y`, `EAST =
+x`, `SOUTH = -y`, `WEST = -x`) and a BFS/DFS over `NormalRoute` edges from any anchor planet
(the center planet placed by `GAL-BG-030`, pinned at the origin by convention) derives every
other placed planet's position on demand. `ZAxisRoute` edges are excluded from this walk
entirely — a z-axis connection is not a 2D-adjacency fact (`GAL-BG-090`'s own wording never
mentions "position," unlike `GAL-BG-050`/`060`).

This derivation is the one new piece of non-trivial logic M6 needs beyond straightforward
rule-translation: a new `engine.query.GalaxyPlacementQuery` (mirroring `ConstructionQuery`'s
house style) with `derivePositions(GameState): Map<PlanetId, GridCoordinate>` (a private-ish
BFS helper) and `legalPlacements(GameState, PlayerId, PlanetId): ...` (candidate attachment
points, forced-route detection). `GridCoordinate(int x, int y)` is a plain value type, not
`GameState` data — it is computed fresh from `routes()` every time it's needed, never stored,
never carried on an event.

**Placement command shape this implies:** a placing player names exactly *one* anchor attachment
— `(existingPlanet, existingSide, newPlanetSide)` — which alone pins the new planet's derived
position (`existingPlanet`'s position + the direction vector of `existingSide`). `decide` then
computes that position, scans every other already-placed planet for grid-adjacency with a
compatible open connector on both sides, and folds one `Event.NavigationRouteCreated` per
qualifying pair automatically — the player never enumerates the forced extras themselves, since
`GAL-BG-060` gives them no choice about it. The very first placement of the game (`GAL-BG-030`'s
center planet) is the one placement with *zero* attachments — its position is the derivation's
origin by definition. Legality (`GAL-BG-050`) requires at least one attachment for every
placement after the first, and rejects a target position if the new planet doesn't have enough
open connector slots left to cover every route (intentional + forced) it would create there.

> **Correction (post-M6.5, standalone fix — see `CLAUDE.md`'s "planet connector sides" entry).**
> This Finding's own wording above — "a compatible open connector on **both** sides" — already
> implied per-side checking, but what actually got built (and what Decision 6, below, locked in)
> checked only an aggregate `connectorSlotCount`, never which *specific* sides a planet has.
> `GAL-BG-050`'s "any position/**orientation**" turned out to be load-bearing text, not flavor: a
> planet's printed connectors are a fixed pattern, and the placing player's choice of which one
> anchors the route is a real rotation with real consequences for `GAL-BG-060`'s forced
> connections — not a fungible slot count. Revisited explicitly with the user (not a silent
> reversal of Decision 6): `PlanetDef` now stores `connectorSides: Set<Side>` (the real printed
> layout, sourced from `docs/data/planets.csv`'s per-side columns) instead of a bare count.
> `Command.PlacePlanet.Attachment` gained `newPlanetPrintedSide` to make the rotation choice
> explicit. A first pass at this fix also gave `Planet` a new stored `orientation: Optional<Side>`
> field, reasoning that a placed planet's rotation — unlike its position — can't be recovered from
> `routes()` once an unused printed connector leaves no route behind to read it from.
>
> **Corrected a second time**, caught in review: that reasoning was wrong. `RouteEndpoint#side`
> only needed reinterpreting — as the *printed* (planet-local) connector side a route uses, not a
> compass/galaxy-frame direction — for a route to directly and unambiguously pin the relative
> rotation between the two planets it connects. Under that reading, orientation turns out to be
> exactly as derivable as position, via the same BFS walk (`GalaxyPlacementQuery.Placement`/
> `#derivePlacements`, replacing the old position-only `#derivePositions`). Nothing about a placed
> planet's rotation is stored on `Planet` after all — see `CLAUDE.md` for the full two-pass
> account.

### Finding 4 — the catalog has almost none of the content M6 needs, by design (M1's own stub)

Today: 2 illustrative planets (no connector data at all), 1 combat card total, 1 technology
card total, 3 event cards total (one per kind, not sized to any stage's real count), no
per-faction starting-unit list, no starting-worker-count fact, no per-area unit limit. This
isn't a bug — `PlanetDef`'s own Javadoc says connector layout "arrives with M6 (real
Setup/Galaxy)," and `CatalogFixtures`' class Javadoc calls planet/card data "illustrative stub
content pending M6/M9." M6 is that milestone. Per the user's decision (below), this data needs
to reach **full physical fidelity** — real planet count/names/connector counts/conquest
values/resource types, real per-faction Combat/Technology deck composition (names + counts),
real Event-deck per-stage composition (names + counts), real per-faction starting units/workers
— sourced from the physical game, supplied by the user later rather than researched or recalled
by the agent.

### Finding 5 — "full fidelity" does not mean redesigning M8/M9's card-effect model

`CardDef.CombatCard` today is just `(id, printedName)`; `TechnologyOutcome` is already a
two-variant sealed type (`JoinsCombatDeck` / `PermanentPlayAreaEffect`) with no per-technology
unique behavior. Combat values (`CBT-BG-110`–`130`) and Event-card effect text are explicitly
M8/M9 scope — `CardDef`'s own Javadoc says so. Confirmed with the user: M6's "full fidelity"
means real printed **names** and real **deck composition** (which faction owns how many of what,
Event-deck per-stage sizes) stored as data now; combat values, keywords, and event effects stay
exactly the stub shape they are today, unmodeled until M8/M9. This keeps M6 from guessing M8/M9's
own data model ahead of the milestone that's supposed to design it (CLAUDE.md's standing
"don't build speculatively" rule). `EventCardDef` does gain a `printedName` field (trivially, the
same shape `CardDef.printedName()` already has) — real names is exactly the fidelity asked for,
and today's record has nowhere to put one.

### Finding 6 — mechanism and content are separable, and should ship separately

The user has not yet decided how to supply the real source material. Blocking every M6
sub-milestone on that would stall the whole thing. Every mechanism sub-milestone below (M6.2
onward) is written to work against a **schema-complete, content-still-placeholder** catalog —
`CatalogFixtures` grows the new record shapes and enough hand-picked planets/cards to exercise
every rule branch (multi-connector planets, a planet with only one open slot, enough Event/Combat
cards to make `SET-BG-060`'s removal math and `SET-BG-100`'s hand draw meaningful), clearly
labeled as interim. The **real** data slots in last (M6.10), as a pure content substitution
against the same schema — no `decide`/`apply` logic changes if the schema was designed right the
first time. This mirrors the M1→M4.1/M5.1 precedent (catalog stub now, real numbers later) applied
deliberately, not by default.

---

## Decisions locked in

Confirmed with the user before any code was written; do not re-litigate without asking again.

1. **Full physical fidelity for catalog content** — real planet count/connector-counts/conquest
   values/resource types, real per-faction Combat/Technology deck composition, real Event-deck
   per-stage composition, real starting units/workers — but per Finding 5, scoped to names and
   counts, not combat values/effect text (M8/M9's job).
2. **The user supplies the source material** (rulebook/component-list/scan/spreadsheet) when
   ready — the agent does not research or reconstruct it from memory. Content ingestion is its
   own sub-milestone (M6.10), sequenced last, gated on that material arriving.
3. **`GameStateBuilder` is untouched.** It remains the test-only fixture for M3–M5(+)'s tests
   that want to jump straight to a mid-game state. Real interactive Setup is a wholly additive
   production capability with its own dedicated test suite.
4. **A new pure bootstrap factory** (outside `decide`/`apply`, since it evaluates no rule)
   produces the minimal pre-game `GameState` — the production analogue of `GameStateBuilder`.
   Every subsequent fact flows from there through ordinary `Command`s via the existing
   `Engine.reduce`.
5. **General mechanism for 2–6 players; spot-check test coverage.** Every table/formula
   (`SET-BG-060`'s removal counts, deck/hand sizing, etc.) is parameterized by player count for
   the full range, but M6's own test suite exercises a couple of representative counts (e.g. 2
   and 5) end-to-end rather than all five exhaustively.
6. **No stored galaxy position.** Planet positions are derived on demand from
   `GameState.routes()`'s `NormalRoute` edges (BFS from the anchor planet), never stored on
   `Planet` or carried on an event. `Planet.Side`'s existing 4-direction abstraction is confirmed
   correct as-is — real planets always have this shape (a subset of the 4 possible connectors).
   **Revisited post-M6.5** (see the correction note after Finding 3, above): position itself
   stays unstored exactly as decided here, but "a subset of the 4 possible connectors" turned
   out to still need storing *which* subset (`PlanetDef.connectorSides`, catalog data). A first
   pass also added a stored `Planet.orientation`, reasoning a placed planet's rotation couldn't be
   recovered the way position could — **corrected again**, in review: once `RouteEndpoint#side` is
   read as each planet's own *printed* connector side rather than a compass direction, orientation
   turns out to be exactly as derivable as position, via the same BFS walk. So "no stored galaxy
   position" now reads more generally as "no stored galaxy placement" — neither position nor
   orientation is ever stored on `Planet`, both recovered together by
   `GalaxyPlacementQuery#derivePlacements`.
7. **Faction choice is explicit-only.** `SET-BG-020`'s "or randomly determines" fallback is not
   modeled as a distinct command — a client wanting a random assignment rolls it client-side and
   sends the same explicit `Command.ChooseFaction`, the same way `legalCommands` already
   enumerates every legal choice rather than special-casing "let the engine pick."

---

## The ten sub-milestones

### M6.1 — Catalog & state schema: `Player.faction`, real data shapes, interim content

**Goal:** every new record/field shape M6 needs, in one place, before any Setup logic is
written — mirroring M4.1/M5.1's own "catalog first" opening move. No new `Frame`/`Command`/`Event`.

- **`Player.faction: Faction`** (Finding 2): threaded through every `Applier` copy-helper and
  direct `new Player(...)` call site, main and test sources (mechanical, ~similar count to
  M5.7's `eliminated` thread-through). `Catalog.leaders()` is removed once every call site
  (`BuildDecider`, `ConstructionQuery`'s callers, `LegalCommandGenerator`) reads
  `player.faction()` instead. `GameStateBuilder` gains an explicit `.faction(playerId, faction)`
  builder step.
- **`PlanetDef` grows:**
  - `connectorSlotCount: int` — total open route-connector slots (0–4), shared budget between
    normal and z-axis routes (Finding 3's "available slot" reading of `GAL-BG-100`/`120`).
  - `unitLimitPerArea: List<Integer>` — index-aligned with `areaIndex`, mirroring
    `conquestPointValues`'s existing shape (`UNIT-BG-010` reclaim).
- **`Catalog` grows:**
  - `factionCardPool: Map<Faction, PVector<CardId>>` — each faction's full Combat+Technology
    card pool (`SET-BG-090` partitions this by `CardDef`'s sealed type at split time).
  - `startingUnits: Map<Faction, PVector<UnitDefId>>` (`GAL-BG-140`).
  - `startingWorkers: Map<Race, Integer>` (`GAL-BG-150`; kept Race-scoped like `WorkerDef`
    unless M6.10's real data shows a genuine per-Faction difference — flagged, not assumed).
  - `eventDeckRemovalCounts: Map<Integer, Integer>` (player count → cards removed per stage,
    `SET-BG-060`'s table).
- **`EventCardDef` grows `printedName: String`** (Finding 5).
- **`GridCoordinate(int x, int y)`** — a plain value type in `engine.query` (or `engine.state` if
  a query-only type feels wrong there; final home decided during implementation), not
  `GameState` data (Finding 3).
- `CatalogFixtures` grows enough interim content to exercise every rule branch the later
  sub-milestones need (a handful of planets with varied `connectorSlotCount`, enough Event/Combat
  cards per faction that `SET-BG-060` removal and `SET-BG-100` hand draw are meaningful) —
  explicitly labeled as pending M6.10's real substitution.

**Exit:** every new record/field compiles, round-trips through serialization, and
`CatalogExporter`'s golden file is regenerated; `Player.faction` is set on every existing
`GameStateBuilder`-built fixture; no `Catalog.leaders()` reference remains anywhere in main
sources.

**As implemented:** completed a partial commit that had already landed the real 12-planet galaxy
data. `Player.faction: Faction` retired `Catalog.leaders()`'s M4.5–M6 stand-in role for good:
threaded through every `Applier` copy-helper and every `new Player(...)` call site (~30 call
sites, the same mechanical shape M5.7 gave `Player.eliminated`), with every former
`catalog.leaders()` reader switched to `player.faction()`/`state.players().get(id).faction()`. Per
Decision 3 (locked in before any code was written), `GameStateBuilder` itself stayed untouched —
test fixtures thread the correct `Faction` straight into each `new Player(...)` call instead, via
a new `GameStateFixtures.factionOf(PlayerId)` helper. `Catalog` gained four new Setup-facing
fields: `factionCardPool`/`startingUnits`/`startingWorkers` (interim placeholder content, pending
M6.10's real per-faction Faction Sheet data) and `eventDeckRemovalCounts` (populated with the real
`SET-BG-060` numbers, since that table is already fully specified rules text, not external
component data). `engine.query.GridCoordinate(int x, int y)` landed as a bare, unserialized value
type — no logic yet, `GalaxyPlacementQuery.derivePositions` was M6.5's job.
`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 10→11.

### M6.2 — `SetupFrame` skeleton & the bootstrap factory

**Goal:** the flow-stack shape and the "how does a game begin" answer, content-free — mirroring
`BuildFrame` (M4.4) / `RegroupingFrame` (M5.2)'s own "skeleton before content" split.

- New `Frame.SetupFrame(SetupStep step, ...)` — a step-cursor sealed into `Frame`, its `SetupStep`
  enum covering the full sequence in rulebook order: `DETERMINE_FIRST_PLAYER`, `CHOOSE_FACTIONS`,
  `ASSEMBLE_EVENT_DECK`, `DRAW_PLANETS`, `PLACE_PLANETS_ROUND_1`, `PLACE_PLANETS_ROUND_2`,
  `PLACE_Z_AXIS_ROUTES`, `PLACE_STARTING_FORCES`, `SPLIT_DECKS`, `DRAW_STARTING_HANDS` (10 steps
  — `SET-BG-030`/`040`/`GAL-BG-130` fold automatically inside adjacent steps rather than getting
  their own cursor value; see their respective sub-milestones below for exactly where). Content-
  free stub advance only at this stage, the same shape `BuildStep`/`RegroupingStep` had the
  instant their own skeleton milestone landed.
- New pure bootstrap factory (Finding 1, Decision 4) — package/name decided during
  implementation (candidates: a static `GameState.newGame(...)`, or a small new
  `engine.setup.NewGame` helper if a factory method feels wrong sitting directly on the state
  record) — taking `(PVector<PlayerId> players, Ruleset ruleset, Catalog catalog, long seed)` and
  producing the minimal pre-game `GameState`: every player present with empty/default fields (no
  `faction` yet — `Optional`? or a sentinel? **open question for implementation**: `Player.faction`
  was just added as a plain (non-`Optional`) field in M6.1 for every *post-Setup* state; the
  bootstrap's own pre-choice players need this resolved — likely `Player.faction` becomes
  `Optional<Faction>` after all, following the exact `Planet.inPlayerHand`/`ExecutionFrame.revealed`
  precedent for "genuinely absent until a specific milestone-scoped moment," with M6.1's version
  of this decision revisited here once the bootstrap's real shape is known), no planets/units/
  bases/routes/resourceCards/eventCards, `Rng.seeded(seed)`, `Flow{round=1, firstPlayer=<first of
  players, corrected once M6.3 determines the real one>, turnOrder=players, stack=[SetupFrame(
  DETERMINE_FIRST_PLAYER)]}`.

**Exit:** a fresh pre-game `GameState` can be constructed for 2–6 players, round-trips through
serialization, and `Engine.legalCommands` for it returns something sane (even if empty/stubbed)
against the still content-free `SetupFrame`.

**As implemented:** `GameState.newGame(PVector<PlayerId> players, Ruleset ruleset, long seed)`
landed as a pure static factory directly on `GameState` (mirroring `Rng.seeded`'s own precedent),
not inside `Decider`/`Applier` since it evaluates no rule, and deliberately *not* threading a
`Catalog` parameter — adding an unused one would have made `GameState` depend on `engine.catalog`,
breaking "entities never depend on anything." The bootstrap's open question ("no faction yet:
`Optional`? or a sentinel?") resolved a third way: `Player.faction` stays the plain, always-present
field M6.1 shipped, and a seat with no chosen faction simply has no `Player` entry in
`GameState.players()` at all yet — `Command.ChooseFaction` (M6.3) *creates* each player's `Player`
entity for the first time, not updates a partial one. Every other collection starts empty,
`round=1`, `firstPlayer=players.get(0)` (a placeholder M6.3 corrects for real), `turnOrder=players`,
stack opens on `SetupFrame(DETERMINE_FIRST_PLAYER)`.

### M6.3 — Pre-galaxy `SET-BG` steps: first player, faction choice, starting building, Event deck

**Goal:** everything `SET-BG-*` covers *before* `SET-BG-080`'s galaxy handoff, in rulebook order.

- **`DETERMINE_FIRST_PLAYER` (`SET-BG-010`):** zero player agency — an auto-cascade the instant
  `SetupFrame` opens at this step, the same "no command needed" shape M5.3's Steps 1–4
  established. `decide` draws one `Prng.nextInt(playerCount)` index into `turnOrder`, folds
  `Event.FirstPlayerDetermined(player)` (carrying `rngAfter`), `Applier` installs it onto
  `Flow.firstPlayer` and advances `SetupFrame.step` to `CHOOSE_FACTIONS`.
- **`CHOOSE_FACTIONS` (`SET-BG-020`, `BLG-BG-060`):** genuinely interactive — a `PlayerId` turn
  cycle starting at `Flow.firstPlayer` and proceeding clockwise (mirrors `PlanningFrame.pending`'s
  shape). New `Command.ChooseFaction(player, faction)`; `legalCommands` offers one command per
  still-unclaimed `Faction` (bounded — no "canonical subset" narrowing needed, unlike M4.5's
  payment problem, since there are at most 6 factions total). `decide` rejects a `faction` already
  claimed by an earlier player this game. The same fold also installs `BLG-BG-060`'s starting
  building (`Player.buildingLevels.put(FIRST, 1)`) immediately — a Faction Sheet fact, not a
  galaxy fact, so it rides on `Event.FactionChosen` rather than waiting for a later step. Once
  every player has chosen, `SetupFrame.step` advances to `ASSEMBLE_EVENT_DECK`.
- **`ASSEMBLE_EVENT_DECK` (`SET-BG-050`/`060`/`070`):** auto-cascade, no player agency. `decide`
  partitions `Catalog.eventCards()` by `Stage`, shuffles each group (RNG, `rngAfter` on the
  event), removes `Catalog.eventDeckRemovalCounts.get(playerCount)` random cards from the Stage
  I and Stage II groups each (a second RNG draw per removal, or one shuffle-then-slice per group —
  implementation detail, not a rule), then stacks Stage I on top, II middle, III bottom into
  `GameState.eventDeck`. One `Event.EventDeckAssembled(deckOrder, rngAfter)` covers the whole
  step (bundled: every sub-fact here is produced by exactly this one rule, the same "no known
  second producer" reasoning `CLAUDE.md`'s event-granularity guidance already gives
  `OrderPlaced`). Advances `SetupFrame.step` to `DRAW_PLANETS`.

**Exit:** first player is randomly determined once per game; every player has chosen a distinct
faction (with a starting Level-1 building) in the correct turn order; the Event deck is assembled
with the correct per-player-count removal math and correct stage ordering, deterministically
replayable from the seed.

**As implemented:** the one genuinely new architectural shape this sub-milestone needed:
`SetupDecider.resolveAutoSteps` is folded into `Decider.decide`'s dispatch seam **both before and
after** the command-specific branch runs, not only after it the way `resolveObstruction`/
`resolveRegroupingCascade` always have — forced, not stylistic, since `Frame.SetupFrame` at
`DETERMINE_FIRST_PLAYER` is the very first frame any game's flow stack ever holds, pushed by
`GameState.newGame` directly with no prior command to have produced it. The pre-dispatch call
advances a fresh bootstrap past `DETERMINE_FIRST_PLAYER` so the very first `ChooseFaction` command
is decided against a state where `Flow.firstPlayer` already holds the real answer; the trailing
post-dispatch call lets the last chooser's own `decide` call cascade straight through Event-deck
assembly to `SetupStep.DRAW_PLANETS` in the same beat. Event-deck assembly
(`SetupDecider.assembleEventDeck`) shuffles each `Stage` group independently via a Fisher–Yates
helper, truncates Stage I/II by `Catalog.eventDeckRemovalCounts`, then stacks Stage I/II/III. A
second gap closed here, flagged since M3: `PlayerView` used to expose `state.rng()` and
`state.eventDeck()` verbatim, which would let a viewer replay the deterministic `Prng` forward and
predict every future shuffle/draw. Fixed by blanking both in `PlayerView.of`, with a new
`eventDeckSize` field carrying the one public fact (how many cards remain).

### M6.4 — Planet draw (`GAL-BG-010`/`020`)

**Goal:** hand each player their two (random) candidate planets.

- Auto-cascade, no player agency (same reasoning as `SET-BG-010`): `decide` shuffles the full
  planet-token pool (every `PlanetDefId` in `Catalog.planets()`), then assigns two consecutive
  planets per player in seating order starting at `Flow.firstPlayer` (`GAL-BG-010`'s "starting
  with the first player and proceeding clockwise" governs assignment order, not literal
  interactivity — there is no choice to make). One `Event.PlanetsDrawn(Map<PlayerId,
  PVector<PlanetDefId>>, rngAfter)` covers the whole step. `Applier` creates a `Planet` entity per
  drawn `PlanetDefId` with `inPlayerHand = Optional.of(player)` and default (`NONE`) depletion per
  area. Undrawn planets (`GAL-BG-020`'s "return unused planets") simply never get a `Planet`
  entity at all — nothing to model, the same "never minted" id discipline every prior milestone
  followed. Advances to `PLACE_PLANETS_ROUND_1`.

**Exit:** every player holds exactly two `Planet` entities with `inPlayerHand` set to themselves;
undrawn planets have no footprint in `GameState` at all; deterministic replay from the seed.

**As implemented:** a third zero-player-agency auto-cascade folded into
`SetupDecider.resolveAutoSteps` right alongside `DETERMINE_FIRST_PLAYER`/`ASSEMBLE_EVENT_DECK`.
One `Event.PlanetsDrawn(hands, areaCounts, rng)` covers the whole step — `areaCounts` rides on the
event because `Applier` has no `Catalog` of its own (a real architectural bar) yet must size each
new `Planet.depletion` vector to `PlanetDef.areaCount()` so a later Resource-card claim's
`PVector.with(areaIndex, ...)` never indexes past a too-short vector. `RuleId.GAL_BG_020`'s "return
undrawn planets to the box" needed no event or fold of its own — a planet never dealt into a hand
simply never gets a `Planet` entity, the same "never minted until real" discipline every prior
milestone's undrawn/unbuilt entities already follow. The view projector redacts this to
`RedactedEvent.PlanetsDrawn(hands)` for every viewer — `hands` itself is fully public, while
`areaCounts`/`rng` never reach a client.

### M6.5 — Two-round planet + base placement, forced routes, resource claiming

**Goal:** the milestone's centerpiece — `GAL-BG-030`–`080` and `GAL-BG-130`, the actual galaxy
graph.

- New `engine.query.GalaxyPlacementQuery` (Finding 3): `derivePositions(GameState) ->
  Map<PlanetId, GridCoordinate>` (BFS over `NormalRoute` edges from the round-1 center planet),
  `openConnectorSlots(GameState, PlanetId) -> int`, `forcedConnections(GameState,
  candidatePosition, newPlanetOpenSides) -> List<...>` (every already-placed planet
  grid-adjacent to `candidatePosition` with a compatible open side on both ends).
- New `Command.PlacePlanet(player, planetId, Optional<Attachment> anchor)` where `Attachment
  (existingPlanet, existingSide, newPlanetSide)` — `Optional.empty()` legal only for the very
  first placement of the game (`GAL-BG-030`'s center planet), mandatory otherwise (`GAL-BG-050`).
  `decide` (a) rejects if `planetId` isn't one of `player`'s two still-in-hand planets, (b)
  computes the derived target position from the anchor, (c) rejects if the new planet doesn't
  have enough `connectorSlotCount` left to cover every route (the anchor plus every forced
  extra) the target position would create, (d) folds one `Event.PlanetPlaced(player, planet,
  position-implying-attachment)` plus one `Event.NavigationRouteCreated` per resulting route
  (anchor + forced) — bundled per placement, not one event per route, since they're all one
  rule's output for one placement (same reasoning `SET-BG-050`–`070` got bundled above).
- New `Command.PlaceBase(player, planet, areaIndex)` / `Command.DeclineBasePlacement` — legal
  immediately after that player's own `PlacePlanet` in round 1 (optional, `GAL-BG-030`/`040`);
  `DeclineBasePlacement` is not offered in round 2 once mandatory (`GAL-BG-080`) — `legalCommands`
  simply never returns it in that state, no separate `Rejection` needed for the "must place"
  case, matching M5.7's own reasoning for why a structural absence beats a redundant refusal.
  `Event.BasePlaced` immediately, automatically, folds `GAL-BG-130`'s Resource-card claim too
  (`ResourceCard.owner = Optional.of(player)` for every `AreaResourceCardId` on that planet) —
  no separate `SetupStep` for resource claiming at all (Finding-driven simplification: it's a
  pure side effect of base placement, not its own interactive moment, regardless of which round
  the base lands in).
- Turn order: round 1 is `Flow.firstPlayer` then clockwise (`GAL-BG-030`/`040`); round 2 reverses
  — last-to-place-in-round-1 goes first, then counter-clockwise (`GAL-BG-070`) — `RoundQuery`
  gains a `reverseSeatingOrder` sibling to its existing `seatingOrder` for this one case (the
  first genuinely non-clockwise turn cycle in the codebase).
- `SetupFrame.step` advances `PLACE_PLANETS_ROUND_1` → `PLACE_PLANETS_ROUND_2` once every player
  has placed one planet (and resolved their optional base decision); → `PLACE_Z_AXIS_ROUTES` once
  every player has placed their second planet and (per `GAL-BG-080`) a base if they hadn't
  already.

**Exit:** a full galaxy graph forms across both rounds for 2–6 players, forced multi-connections
fire automatically and correctly (a planet placed adjacent to two or three already-placed
neighbors gets all qualifying routes, not just the player's named anchor), a placement that would
require more connector slots than the planet has is rejected, every player ends the two rounds
with exactly one base and the matching Resource cards claimed, deterministic replay from the seed
(for the parts still using the RNG — this sub-milestone consumes none directly, all its
randomness already happened in M6.3/M6.4, but the derived-position math must still reproduce
identically given the same command log).

**As implemented:** `GalaxyPlacementQuery.derivePositions` BFS-walks `GameState.routes()`'s
`NormalRoute` edges from an arbitrary already-placed anchor using a fixed galaxy-wide direction
vector per `Side`; `usedSides`/`openConnectorSlots` cover `GAL-BG-100`/`120`'s shared
normal-and-z-axis connector budget too, ahead of M6.6's own need for them. `Command.PlacePlanet
.Attachment` ended up carrying only one side, not two — under the fixed-direction-vector
convention the new planet's own reciprocal side is always the geometric opposite of
`existingSide`. `Frame.SetupFrame` grew `pendingBaseDecision: Optional<PendingBaseDecision(player,
planet)>` — mirroring `Frame.ExecutionFrame.revealed`'s "same player must resolve their own
sub-turn before anyone else acts" shape — a genuine new fact needing real storage (a *declined*
base leaves nothing else in state to recover "already resolved" from). `Event.BasePlaced` bundles
`GAL-BG-130`'s automatic Resource-card claim onto the same event `decide` already computes, rather
than a separate step. Round completion folds automatically via two more `resolveAutoSteps` switch
cases (`PLACE_PLANETS_ROUND_1`/`_ROUND_2`) rather than a further command. **Note:** this
sub-milestone's own `PlanetDef.connectorSlotCount: int` (a summed budget, not per-side data) was
corrected twice immediately afterward — see "Standalone fixes" below; the model actually shipped
is `connectorSides: Set<Side>` plus derived (not stored) orientation.

### M6.6 — Z-axis route placement (`GAL-BG-090`–`120`)

**Goal:** the one placement type that genuinely needs no position derivation at all — it only
needs "is this planet-side still open."

- `Command.PlaceZAxisRoute(player, majorEnd: (planet, side), minorEnd: (planet, side))` —
  `GAL-BG-110`'s same-planet exclusion and open-slot legality (`ConstructionQuery`-style reads
  over `GameState.routes()`, reusing `GalaxyPlacementQuery.openConnectorSlots`, no position
  derivation involved) checked directly, no `GalaxyPlacementQuery.derivePositions` call needed.
  `GAL-BG-120`'s "not enough slots for both ends → route returns to the box, neither end placed"
  is folded as `Event.ZAxisRouteUnplaceable(player)` (a real, expressive event — a client needs
  to know the route never landed) rather than a `Rejection`, since it's not the player's choice
  going wrong, it's a forced outcome of board state — the same "no dedicated Rejection where a
  structural guarantee already covers it" reasoning M5.7 used for elimination's forced discards,
  inverted: here there's no illegal command at all, just an unlucky board.
  Turn order: `Flow.firstPlayer` then clockwise (`GAL-BG-100`), one route per player, `RoundQuery
  .seatingOrder` reused directly (this one is clockwise, unlike M6.5's round 2).
- `SetupFrame.step` advances to `PLACE_STARTING_FORCES` once every player has attempted their one
  z-axis route (successfully placed or bounced per `GAL-BG-120`).

**Exit:** every player places (or, per `GAL-BG-120`, fails to place) exactly one z-axis route;
`GAL-BG-110`'s same-planet exclusion is enforced; deterministic across a full command-log replay
(no RNG consumed here at all — purely legality checks over already-placed state).

**As implemented:** `Command.PlaceZAxisRoute(player, majorEnd: RouteEndpoint, minorEnd: RouteEndpoint)`
reuses `RouteEndpoint(planet, side)` verbatim for both ends, with `side` always the planet's own
*printed* frame — no compass conversion, no `GalaxyPlacementQuery.derivePlacements` call anywhere
in this milestone, confirming the Goal's own framing. Legality is exactly the four checks the plan
called for: `GAL-BG-110`'s same-planet exclusion, both endpoints already on the table
(`GalaxyPlacementQuery.placedPlanets`), each side actually printed (`PlanetDef.connectorSides`,
`Rejection.ConnectorSideNotPrinted`, reused verbatim from M6.5 rather than a new type), and each
side not already occupied (`GalaxyPlacementQuery.usedSides`, `Rejection.ConnectorSideOccupied`,
also reused). `GalaxyPlacementQuery` gained one new predicate, `anyZAxisPlacementPossible` — true
iff at least two distinct placed planets each still have an open side — used both to gate
`GAL-BG-120`'s automatic bounce and, via `LegalCommandGenerator`, to decide whether
`Command.PlaceZAxisRoute` is offered at all.

**Turn tracking needed a genuine design decision, not just an implementation detail** — flagged to
and resolved with the user before writing any code, per the standing "ask when a real fork comes
up, especially around connectors/routes" guidance from M6.5's own back-and-forth. Every earlier
Setup turn cycle derives "who's still pending" from a persistent state fact (no `Player` entry
yet; a planet still `inPlayerHand`) — `Frame.SetupFrame`'s own M6.5 Javadoc explicitly framed this
as a standing invariant ("never a stored cursor here"). `GAL-BG-120`'s forced bounce breaks that:
it leaves *zero* footprint in state, so there is nothing to derive "already attempted" from
afterward. Two options were weighed: attributing an `owner` to `NavigationRoute.ZAxisRoute` (which
doesn't even solve the bounce case, and contradicts `RouteId`'s existing "neutral, owned by no
player" contract plus `MOB-BG-120`'s "any player may use a z-axis route regardless of who placed
it"), versus a genuine stored pending queue mirroring `Frame.PlanningFrame.pending`/
`Frame.RegroupingFrame.owesDiscard`'s own precedent for exactly this shape of problem. The user
picked the stored-queue option. `Frame.SetupFrame` gained a third field,
`pendingZAxisRoutePlacement: PVector<PlayerId>`, populated with `RoundQuery.seatingOrder` the
instant the step begins (`Event.ZAxisRoutePlacementBegan`, bundled alongside the trailing
`Event.SetupStepAdvanced` the moment round 2 concludes — content event leading, generic
step-advance trailing, the same ordering `determineFirstPlayer`/`drawPlanets` already established),
with the head popped after each player's own attempt, successful (`Event.ZAxisRouteCreated`) or
bounced (`Event.ZAxisRouteUnplaceable`) alike. This is the one Setup turn cursor that's genuinely
stored rather than derived — `Frame.SetupFrame`'s Javadoc now documents the exception explicitly
rather than leaving the earlier "never a stored cursor" claim silently wrong.

A subtler correction fell out of this: `SetupApplier.applySetupStepAdvanced` previously reset the
whole `Frame.SetupFrame` via `new Frame.SetupFrame(event.step())` on every step transition,
discarding `pendingBaseDecision` unconditionally (harmless before M6.6, since `decide` never lets
that event fire while a base decision is still pending). But `Event.ZAxisRoutePlacementBegan` and
the trailing `Event.SetupStepAdvanced` now fold in the same command's own event list, in that
order — so a blind reset on the second event would immediately wipe the pending queue the first
one had just installed. Fixed by having `applySetupStepAdvanced` preserve whatever
`pendingBaseDecision`/`pendingZAxisRoutePlacement` the closing frame already carried, rather than
discarding them; a dedicated `ApplierTest` case
(`setupStepAdvancedPreservesAnAlreadyInstalledPendingZAxisQueue`) pins this down directly, since it
is exactly the kind of ordering bug a fold-order-independent test wouldn't have caught.

`SetupDecider.resolveAutoSteps` gained one more `switch` arm, `resolveZAxisRouteStep`: `null`
(awaiting a command) while `anyZAxisPlacementPossible` is still true for the player at the head of
the queue; otherwise folds `Event.ZAxisRouteUnplaceable` for him and loops again (the same
`while` re-entry every other auto-cascade in this method already uses) — so a fully exhausted board
bounces every remaining player in one cascade, then advances the step cursor to
`PLACE_STARTING_FORCES` the moment the queue empties, all in the same `decide` call. Proven
end-to-end via `EngineTest.twoPlayerGalaxyPlacementRunsEndToEndThroughZAxisRoutesToPlaceStartingForces`
(renamed and extended from M6.5's own version, which stopped at `PLACE_Z_AXIS_ROUTES`) — driving
purely through `Engine.legalCommands`/`Engine.reduce` from a fresh bootstrap all the way to
`PLACE_STARTING_FORCES`, with every route a real `NormalRoute` or `ZAxisRoute` and the pending
queue empty at the end.

### M6.7 — Starting units, transport, and worker pool (`GAL-BG-140`/`150`/`160`)

**Goal:** the last interactive galaxy step, and the one that finally lets `UNIT-BG-010`/`020`
come back for real.

- `Command.PlaceStartingUnits(player, Map<UnitDefId, Integer> perAreaAllocation)` (exact shape
  decided during implementation — likely one command placing the player's whole
  `Catalog.startingUnits.get(player.faction())` list across areas of the player's base planet in
  one shot, since `GAL-BG-140` describes it as one placement act, not a sequence like Build
  order's sub-steps) + `Command.PlaceStartingTransport(player, route)` (`route` must connect to
  the base planet). `decide` enforces `GAL-BG-160`/`UNIT-BG-010`/`020` for real via
  `ConstructionQuery`-style reads against `PlanetDef.unitLimitPerArea` (M6.1) — the first real
  consumer of that field anywhere in the engine (`ConstructionQuery`'s own ongoing Build-order use
  of it is M6.9's job, not this one).
- **`GAL-BG-150`** (starting workers): auto-fold immediately once a player's starting units are
  placed — `Catalog.startingWorkers.get(player.faction().race())` (or `.get(faction)` if M6.10's
  real data proves it's faction- not race-scoped — see M6.1's flagged open item) goes straight
  into `WorkerPool.available`. Bundled onto the same event as the unit placement (one rule's
  worth of consequences, same bundling reasoning as everywhere else in this plan) rather than a
  separate step.
  Turn order: `Flow.firstPlayer` then clockwise (`GAL-BG-140`'s own wording).
- `SetupFrame.step` advances to `SPLIT_DECKS` once every player has placed starting units,
  transport, and received their starting workers.

**Exit:** every player's starting units/transport/workers land correctly for 2–6 players;
`UNIT-BG-010`/`020` are enforced with real per-area data for the first time anywhere in the
engine (a placement command exceeding an area's real unit limit is rejected); `UNIT-BG-040`
(faction-gated unit types) is *not* yet enforced here — starting units are catalog-guaranteed
legal by construction (a faction's own Faction Sheet units are always buildable per its own
starting building), so this step doesn't need the general rule; that comes in M6.9.

**As implemented:** one bundled command, not two — `Command.PlaceStartingForces(player,
List<Integer> unitAreaIndexes, RouteId transportRoute)`, index-aligned with
`Catalog.startingUnits().get(player.faction())`'s own fixed roster order. A separate
`PlaceStartingTransport` would have bought nothing: `GAL-BG-140`'s own text already describes one
player turn placing units *and* the transport together, and unlike Build order's sub-steps there's
no partial-progress state worth tracking mid-turn (no player ever "commits" to units without also
naming a route in the same act at the table). `GAL-BG-150`'s worker grant rides the same
`Event.StartingForcesPlaced` as planned. Legality, in order: phase/step guard, turn ownership
(`SetupQuery.currentStartingForcesPlacer` — derived, like `currentFactionChooser`, from "does this
player already own a transport," since `GAL-BG-140` grants exactly one and nothing earlier can ever
create one — no stored cursor needed), roster-length match (`Rejection.StartingUnitCountMismatch`),
per-entry area-index range, `GAL-BG-160`'s per-area running total against
`PlanetDef.unitLimitPerArea` (new `ConstructionQuery.unitCountInArea`, `Rejection
.AreaUnitLimitExceeded` — `RuleId.UNIT_BG_010`/`020` cited for the first time anywhere, exactly as
planned; `BLD-BG-110`'s ordinary Build-order use remains deferred, not this milestone's job), then
route connectivity (`ConstructionQuery.routeConnectsToPlanet`, reused as-is). `decide` mints every
`UnitId` (looping the roster, bumping a per-type counter for repeated types within the same
command) and the one `TransportId`, mirroring `Event.UnitBuilt`/`Event.TransportBuilt`'s own
"decide mints, apply installs" split. `SetupDecider.resolveAutoSteps` gained one more case,
advancing to `SPLIT_DECKS` the instant `currentStartingForcesPlacer` is empty.
`LegalCommandGenerator` tries every base-connected route crossed with every roster-length area-index
combination (a full cross product, same "small enumerable space" reasoning as
`legalPlacePlanets`/`legalPlaceZAxisRoutes` — today's two-unit stub roster keeps it tiny regardless
of area count).

### M6.8 — Post-galaxy `SET-BG` steps: deck split, starting hands, → `PlanningFrame`

**Goal:** close `SetupFrame` out and hand off to the game's first real Planning Phase — **this is
M6's own exit criterion**, the same role M5.6 played for M5.

- **`SPLIT_DECKS` (`SET-BG-090`):** auto-fold per player, no RNG — partition
  `Catalog.factionCardPool.get(player.faction())` by `CardDef`'s sealed type
  (`CombatCard`/`TechnologyCard`) into `Player.combatCardDrawPile`/`technologyDeck`.
- **`DRAW_STARTING_HANDS` (`SET-BG-100`):** auto-fold per player, RNG — shuffle
  `combatCardDrawPile`, deal 6 (8 for `Race.TERRAN`) into `Player.hand`. Both steps' events are
  emitted per player in seating order (turn order doesn't matter rule-wise here, but a stable
  deterministic order matters for replay) — one `Event.DecksSplitAndHandDrawn(player,
  combatDeckSize, techDeckSize, hand, rngAfter)` per player, bundled per the same reasoning used
  throughout this plan.
- Once every player's hand is drawn, `SetupFrame` is popped and replaced by the game's first-ever
  `Frame.PlanningFrame(pending)`, built from `RoundQuery.fullPlacementSchedule(RoundQuery
  .seatingOrder(turnOrder, firstPlayer), catalog.ordersPerRound())` — reusing M5.6's exact fact
  (`Catalog.ordersPerRound`) and helper, closing the parallel gap `docs/implementation-plan.md`'s M6
  section names directly: *"the very first `PlanningFrame` of the game should be pushed by an
  explicit event from Setup completing, not inferred from an empty stack."* `Event
  .PlanningPhaseBegan(firstPlayer, pending)` — the same event M5.6 already established for every
  subsequent round, now also covering round 1.

**Exit:** a full base-game Setup runs end to end from the M6.2 bootstrap factory through this
step, for 2 and 5 players (Decision 5's spot-check), landing in a `GameState` the existing
M3–M5 loop accepts without modification — a real game, driven entirely by commands, no fixture
anywhere in the path.

**As implemented:** two events per player, not the one bundled `Event.DecksSplitAndHandDrawn`
sketched above — `Event.FactionDecksSplit(player, technologyDeck, combatCardDrawPile)` for
`SET-BG-090` and `Event.StartingHandDrawn(player, hand, combatCardDrawPile, rng)` for `SET-BG-100`,
both full card identity, not a bare size. Two reasons the sketch didn't survive contact with the
existing architecture: (1) `SetupStep` (M6.2) already commits `SPLIT_DECKS`/`DRAW_STARTING_HANDS`
to two distinct, ordered cursor steps — real evidence (per this project's own event-granularity
convention) that the split fact and the draw fact are independently needed, the same reasoning that
already keeps every other Setup step's own transition as its own event; and (2) `Applier` has no
`Catalog` and evaluates no rule, so it can only ever install a card set/deck it's actually handed —
a bare `combatDeckSize`/`techDeckSize` count would leave it nothing to install `Player
.technologyDeck`/`combatCardDrawPile` (both real `PSet<CardId>`/`PVector<CardId>` fields, not
counts) from at all. Redaction to "identity for the owner, count or nothing for everyone else" is
the view layer's job (`EventRedactor`/`PlayerView`), never the domain event's own — exactly the
precedent `Event.EventCardsRevealedToOwner` already set, extended here rather than reinvented.
`SplitFactionDecks`/`drawStartingHands` are per-player loops over `RoundQuery.seatingOrder`, one
`Event` per seat plus a trailing `Event.SetupStepAdvanced`/`Event.PlanningPhaseBegan`; `resolveAutoSteps`
cascades straight through both steps in one call since neither has an interactive step behind it,
so the loop's own termination condition ("stack's top frame is no longer a `Frame.SetupFrame`")
is what actually closes M6's exit criterion, not a stop mid-cascade. `Event.PlanningPhaseBegan` is
reused verbatim from M5.6 — same fact, `Flow.firstPlayer` simply unchanged (no preceding
`FirstPlayerPassed`, since `SET-BG-010` already set it once for the whole game).

A companion fix, not scoped by the sketch above but required by it: `PlayerView`'s M4.3-era comment
("every other field of state (hands) is exposed verbatim") was harmless as long as `Player.hand`
was always empty — nothing populated it before `SET-BG-100`. The instant a real starting hand
exists, that verbatim exposure becomes a genuine breach of `docs/architecture.md §6`'s "your own
hand in full; opponents' hands as counts," so `PlayerView.of` now redacts every non-viewer player's
`hand`/`combatCardDrawPile`/`technologyDeck` to empty (exposing `handSizes` as the opaque
replacement, mirroring `drawnEventCardCounts`'s own shape) while leaving `discardPile`/
`playAreaTechnologies` verbatim, both being face-up and physically public. No size counterpart was
added for `combatCardDrawPile`/`technologyDeck` — nothing in `docs/rules.md` yet makes an
opponent's remaining deck size a fact a player needs, so this stays minimal rather than speculative.

`CatalogFixtures.factionDecks()` grew from 3 illustrative Combat cards per faction to
`COMBAT_CARDS_PER_FACTION = 10` — the previous stub was too small to exercise `SET-BG-100`'s real
eight-card Terran hand at all, let alone leave any card behind in the draw pile afterward. The
catalog export golden file (`catalog.golden.json`) was regenerated to match — a pure data-content
change, not a schema change, so `CatalogExporter.CATALOG_SCHEMA_VERSION` was not bumped.

### M6.9 — Reclaim `UNIT-BG-040`/`080` in ongoing Build-order legality

**Goal:** the two `UNIT-BG-*` rules that aren't about Setup placement at all, but about every
*subsequent* Build order for the rest of the game — deliberately last among the "real rule"
sub-milestones, mirroring M4.7/M5.7's own "cross-cutting change sequenced last" pattern, though
this one only touches existing `ConstructionQuery`/`BuildDecider` code, not `decide`'s dispatch
shape.

- **`UNIT-BG-040`:** `ConstructionQuery` (or a new sibling read) checks the unit being built is
  among the types unlocked by a building the player has actually constructed
  (`BuildingDef.unlocks`, already real catalog data since M4.1) — replacing M4.5's stubbed
  always-allow.
- **`UNIT-BG-080`:** `ConstructionQuery.unitBuildLimit` branches on `player.faction().race() ==
  Race.ZERG`: twice the count of *distinct* `BuildingType` values with `buildingLevels.get(type)
  != null` (not summing levels — "multiple levels of the same type do not count," per the rule
  text verbatim) instead of the uniform Terran/Protoss Supply-module formula.
- This is the first real consumer of `player.faction()` inside `BuildDecider`'s own package,
  proving M6.1's field addition all the way through to the code path M4.5 originally stubbed
  because the field didn't exist yet.

**Exit:** `RuleId.UNIT_BG_040`/`UNIT_BG_080` cited for real (not "explicitly deferred" prose) in
`ConstructionQuery`; a Zerg fixture with all three building types built has build limit 6, one
building has build limit 2 (the rule's own worked example, turned into a test); a build attempt
naming a unit type no constructed building unlocks is rejected.

**As implemented:** the sketch above assumed `BuildingDef.unlocksUnit` already had a catalog entry
for every level of every race's three building types, "already real catalog data since M4.1" — it
didn't. `CatalogFixtures.buildings()` only ever carried levels **2** and **3** for each race's
`BuildingType.FIRST` track (Spawning Pool/Barracks/Gateway); the level-1 version — the one every
player already owns from game start (`BLG-BG-060`) — had no `BuildingDefId` at all, because
nothing had ever needed to look it up before. Fixed by adding
`ZERG_SPAWNING_POOL_1`/`TERRAN_BARRACKS_1`/`PROTOSS_GATEWAY_1` (level 1, track `FIRST`, cost
`(0, 0)` since it's pre-printed and never actually purchased), unlocking each race's starting
unit (Zergling/Marine/Zealot) — real rules text straight out of `docs/rules.md`'s own "Building
reference" table, not new stub content. `ConstructionQuery.unitTypeUnlocked(state, catalog,
player, unit)` walks `catalog.buildings()` for a same-race entry whose `unlocksUnit` matches and
whose `track` is built to at least that entry's `level` in `player.buildingLevels()` — the `>=`
comparison is `BLG-BG-050` itself (a higher-level token sits *on top of* the lower one rather than
replacing it, so the lower level's unit stays buildable), cited for the first time here and added
to the rule-coverage whitelist alongside `UNIT-BG-040`/`080`. `BuildDecider.decideBuildUnit` calls
it right after the shared Build-frame precondition, before the build-limit/area checks, refusing
with a new `Rejection.UnitTypeNotUnlocked`. `ConstructionQuery.unitBuildLimit` gates on
`player.faction().race() == Race.ZERG` exactly as sketched — `2 * player.buildingLevels().size()`
(no Supply-module read for Zerg, who have none, `UNIT-BG-080`) vs. the existing Terran/Protoss
base-plus-Supply-modules formula.

One test-suite consequence followed directly: `DeciderTest`'s shared `kerrigan(...)` Player
fixture had `buildingLevels` empty since M4.5 — harmless while nothing read the field, but once
`unitTypeUnlocked`/`unitBuildLimit` both do, an empty map means *zero* build limit and *no* unit
ever unlocked for a Zerg player. Fixed by giving `kerrigan(...)` the same `FIRST: 1` every real
`Player` gets from `SetupApplier.applyFactionChosen` (`BLG-BG-060`), which happens to reproduce the
old stub's build-limit-of-2 for every test that didn't care about this milestone either way. One
existing test, `buildUnitWithASupplyModuleRaisesTheBuildLimit`, had been exercising a Supply module
on Kerrigan (Zerg) — a scenario `UNIT-BG-080` now makes impossible for real (Zerg have no Supply
modules) — so it was switched to a new `raynorWithSupplyModule` Terran fixture instead of dropped,
keeping `MOD-BG-020` coverage intact. Five new tests cover the unlock refusal, the unlock success
via a second building type, `BLG-BG-050`'s "still unlocked after a higher level is built" case, and
the Zerg build-limit-of-6 worked example both at and past its edge. `CatalogExporter`'s golden file
was regenerated (content-only addition, no schema-version bump — same treatment M6.8's Combat-deck
size increase already got).

### M6.10 — Real catalog content ingestion

**Goal:** swap every M6.1 interim placeholder for the real, full-fidelity physical data — pure
content substitution against an already-proven schema, gated on the user supplying source
material (Decision 2).

- Real planet count, names, `connectorSlotCount`, `unitLimitPerArea`, `conquestPointValues`,
  per-area resource types/capacities.
- Real per-faction `factionCardPool` (Combat + Technology card names, correctly typed and
  costed), real per-faction `startingUnits`, real `startingWorkers`.
- Real Event-deck composition: every card's `printedName`/`kind`/`stage`/`keepInPlayArea`, and a
  real `eventDeckRemovalCounts` table if the physical numbers differ from `SET-BG-060`'s printed
  2–5-player table (they shouldn't — that table is already rules text, not component data — but
  worth a sanity check against the real total per-stage counts once known).
- `CatalogExporter`'s golden file regenerated; every `CatalogFixtures`-dependent test that
  asserted against interim placeholder values (planet names, specific card IDs) updated to match.
- **No `decide`/`apply` logic changes** — if M6.1's schema was right, this is data-only. Any
  logic change this step turns out to need is a signal the schema was wrong, not that this step
  is doing its job; fix the schema (retroactively, in whichever earlier sub-milestone owns the
  affected shape) rather than special-casing the real data around a schema gap.

**Exit:** the full base-game galaxy and every faction's full deck exist in the catalog, matching
the physical game; M6.2–M6.9's entire test suite still passes unmodified in its assertions about
*behavior* (only its literal fixture values change); `CatalogExporter`'s output is real, exportable
game content for the first time.

**As implemented:** landed in three passes as the user's own source material (`docs/data/*`)
arrived, rather than one — each a pure data substitution against M6.1's already-proven schema,
exactly as this sub-milestone anticipated.

The galaxy itself (real planet count/names, `connectorSlotCount` → later `connectorSides`,
`unitLimitPerArea`, `conquestPointValues`, per-area resource types/capacities, from
`docs/data/planets.csv`) actually landed first, bundled into the commit originally tagged "M6.1
(partial)" — all 12 real base-game tiles, replacing the 2-planet CHAR/TARSONIS stub (`CatalogFixtures
.TARSONIS` became real Tarsonis data; the old CHAR fixture's role moved to a new
`GameStateFixtures.PRIDEWATER`, chosen to keep the same area-0 MINERAL/capacity-3 shape so most
dependent test assertions needed only a symbol rename).

The Combat/Technology/Event card content followed (`docs/data/*_combat_cards.ods`/
`*_tech_cards.ods`/`event_cards.ods`): all six factions' real 18-card Combat decks and named
Technology decks (real names, mineral/gas costs, printed card text — combat *values* deliberately
still out per Decision 1, pending M8/M9's effect/hook system), and the real 70-card Event deck (25
Stage I, 25 Stage II, 20 Stage III). `CardDef.TechnologyCard.cost` widened from a bare `int` to
`Cost(mineral, gas)`; both `CardDef` and `EventCardDef` gained a `cardText` field. The real
event-card list surfaced a genuine schema bug, not just missing data: the two-kind
`EventCardKind` model (`END_IS_NEAR`/`END_DRAWS_NEAR`) had assumed two distinct printed cards, but
the physical component list has only one — "The End Draws Near" — needing both `REGR-BG-160`'s
"must be played" and `REGR-BG-170`'s "goes to the common play area" behavior at once. Merged into
a single `END_DRAWS_NEAR` kind, which also caught a latent bug in
`RegroupingDecider.decidePlayEventCard`: the `WIN-BG-070` end-game check was gated on
`mandatory.isEmpty()`, so it would never have fired when a mandatory card was executed — a case
the old two-kind stub had never made reachable. `docs/rules.md`'s `REGR-BG-160` wording corrected
to match the real printed card name.

Per-faction starting rosters closed the set (`docs/data/factions.ods`): real `startingUnits` per
faction (replacing the illustrative two-unit rosters) and real `startingWorkers` — which surfaced
the one genuine per-Faction (not just per-Race) split `Catalog`'s own M6.1 Javadoc had flagged as
a possibility but not assumed: Aldaris 7 vs Tassadar 8 (both Protoss), Overmind 8 vs Kerrigan 7
(both Zerg). `Catalog.startingWorkers` widened `Map<Race, Integer>` → `Map<Faction, Integer>`
accordingly. Also added `Catalog.startingTransports: Map<Faction, Integer>`
(`GAL-BG-140`/`GAL-BW-145`'s "single starting transport") as real per-faction data even though
every faction prints the same value and `Command.PlaceStartingForces`'s single `transportRoute`
field already enforces "exactly one" structurally — the same "record the real printed number
rather than leave it an unrecorded assumption" call already made for `eventDeckRemovalCounts`.
`eventDeckRemovalCounts` itself needed no change: `SET-BG-060`'s printed table was already rules
text, not external component data, so M6.1 had populated it with real numbers from day one.

No `decide`/`apply` logic changed anywhere in this sub-milestone beyond the two bugs above, both
of which were genuine latent defects the real data exposed (a schema gap and a guard-condition
bug), not special-casing — consistent with this section's own "fix the schema, don't special-case
around it" rule. `CatalogExporter.CATALOG_SCHEMA_VERSION` moved 11→15 across the three passes;
its golden-file test (`CatalogExporterTest`) asserts only against the small `CatalogFixtures
.m1Stub()` shape, so it needed no changes — the real-data growth is exercised by
`StartingForcesDeciderTest` and the rest of the M6.2–M6.9 suite instead, which passed with only
literal fixture-value updates, per this sub-milestone's own exit criterion. One stale doc comment
(`CatalogFixtures.cards()` calling `factionDecks()` "illustrative") was corrected in the same
close-out pass; no other stale placeholder wording remained anywhere in `main`.

---

## Standalone fixes

### Planet connector sides (between M6.5 and M6.6)

`docs/data/planets.csv` (the user's own source material) records each planet's navigation-route
connectors as four independent per-side booleans (`north`/`east`/`south`/`west`), but M6.1's
ingestion collapsed them into a single summed `PlanetDef.connectorSlotCount: int` — a documented
simplification at the time, reasoned as harmless since only a budget seemed to matter. It wasn't
harmless: `GAL-BG-050`'s own rule text — "a planet may be placed in any position/**orientation**" —
means a planet's open connectors are a fixed physical pattern that only *rotates* rigidly, not a
fungible count. `GalaxyPlacementQuery.forcedConnections` tried all four compass sides around a new
planet's target unconditionally, forcing a route to every grid-adjacent occupied neighbor without
checking whether the new planet's printed layout actually had a connector facing that neighbor —
a real legality bug, not just a data-fidelity gap. Revisited explicitly with the user.

`PlanetDef.connectorSlotCount: int` → `connectorSides: Set<Side>` — the real printed layout
(`EnumSet`, not `Set.of`, so `CatalogExporter`'s JSON export stays deterministic). `Side` itself
moved from `engine.state` to `engine.catalog` in the same change, since `PlanetDef` needed it and
`engine.catalog` depends on nothing. New rotation math in `GalaxyPlacementQuery`: `compassSide`/
`orientationFor` (exact inverses) and `effectiveConnectorSides` (a `PlanetDef`'s printed layout
rotated into compass terms). `Rejection.InsufficientConnectorSlots` was retired outright, replaced
by `Rejection.ConnectorSideNotPrinted(PlanetId, Side, RuleId)` covering both directions (existing
planet's named side isn't printed there; new planet's chosen anchor side isn't one of its own).
`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 11→12.

This first pass also gave `engine.state.Planet` a new stored `orientation: Optional<Side>` field,
reasoned at the time as the one placement fact that couldn't be derived from `routes()` the way
position can. **This was wrong** — corrected for good in the very next standalone fix. Do not
resurrect it.

### Derive planet orientation from routes instead of storing it (immediately after the above)

The previous fix's stored `Planet.orientation` violated the "no redundant state" architecture
principle, which the codebase otherwise upholds rigorously (`Planet` never stored *position*
either). Caught by the user in review: orientation is **just as derivable as position**, via the
same BFS walk, once `RouteEndpoint.side` is reinterpreted to mean each planet's own **printed**
connector side (in that tile's own reference frame) instead of a **compass** side in a global
frame. Under that reinterpretation, a route directly and unambiguously pins the relative rotation
between the two planets it connects — nothing is lost.

`engine.state.Planet` reverted to its pre-first-fix 3-field shape (`id`, `inPlayerHand`,
`depletion` — no `orientation`). `Event.PlanetPlaced` reverted to its 2-arg shape (`player`,
`planet`). `GalaxyPlacementQuery.derivePositions(GameState): Map<PlanetId, GridCoordinate>` was
replaced by `derivePlacements(GameState): Map<PlanetId, Placement>`, where `Placement(position,
orientation)` — both facts determined by the same BFS walk. The anchor (lowest `PlanetId` among
placed planets) gets `Side.NORTH` as an arbitrary, harmless gauge orientation. A new inverse
helper, `GalaxyPlacementQuery.printedSideFor(compassSide, orientation)`, converts a compass-frame
fact back into a specific planet's printed frame at the one seam that needs it. No `RuleId`
citations changed by either fix — both were correctness fixes to already-implemented rules, not
new rule coverage.

---

## Suggested execution order

M6.1 → M6.2 → M6.3 → M6.4 → M6.5 → M6.6 → M6.7 → M6.8 → M6.9 → M6.10, each run as its own
solo-mode milestone, for the same reasons M4/M5's sub-milestones were sequenced this way.

M6.9 has no hard dependency on M6.4–M6.8 (only on M6.1's `Player.faction`) and could in principle
run earlier — kept last anyway to mirror the established "cross-cutting/reclaimed-rule work
sequenced deliberately late" pattern and because there's no benefit to interrupting the Setup
mechanism's own straight-line build with an unrelated `BuildDecider` detour.

M6.10 is the one sub-milestone with an external dependency (the user's source material) rather
than a code dependency — it can slot in whenever that material arrives, including after M7+ has
already started, without blocking anything downstream (every consumer of catalog data already
reads it generically, never hardcoding M6.1's interim values by name outside `CatalogFixtures`
itself).

---

## Verification (applies to every sub-milestone when implemented)

Same layered-test bar as every prior milestone (`CLAUDE.md`'s "Conventions" section):

- **Unit tests per rule ID** against `Decider.decide` (and, for M6.2's bootstrap, direct tests of
  the factory itself, since it sits outside `decide`).
- **Property tests via `legalCommands`** — every offered command accepted, every accepted command
  offered — for every genuinely interactive step (`ChooseFaction`, `PlacePlanet`, `PlaceBase`,
  `PlaceZAxisRoute`, `PlaceStartingUnits`); auto-cascade steps (`DETERMINE_FIRST_PLAYER`,
  `ASSEMBLE_EVENT_DECK`, `DRAW_PLANETS`, `SPLIT_DECKS`, `DRAW_STARTING_HANDS`) don't need this —
  there's no command to offer, only a cascade to assert fired correctly.
- **Golden replay tests** — a full 2-player and a full 5-player Setup command log (Decision 5),
  each folding deterministically to a known post-Setup `GameState` from a fixed seed.
- **Apply-fold tests** for every new event, independent of whether `decide` would legally produce
  it.
- **Serialization round-trip** for every new/changed record (`Player.faction`, `Frame.SetupFrame`,
  `PlanetDef`'s new fields, `Catalog`'s new maps, `GridCoordinate` if it ends up serialized
  anywhere — it shouldn't, being query-derived only).
- **`./gradlew verify` clean** before every sub-milestone's commit, per the standing gate.

`GalaxyPlacementQuery.derivePositions` specifically needs a **direct** unit test suite beyond
whatever `PlacePlanet` exercises incidentally — it's the one piece of genuinely non-obvious logic
in this whole milestone (a graph BFS standing in for stored geometry), and a bug there would be
silent (wrong forced-route detection looks like "fewer routes than expected," easy to miss in an
end-to-end fixture that doesn't specifically probe multi-neighbor placements).
