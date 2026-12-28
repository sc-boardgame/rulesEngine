# BW5 — Special orders reworked: the pool, strategic areas & the Star order

> **Correction:** this plan counted controlled strategic areas toward the pool's capacity, as the
> rulebook prints it. The official FAQ withdraws that: only R&D modules count (`SPO-BW-035`).

Working plan for `docs/brood-war-plan.md`'s BW5 (§6). This doc tracks the sub-milestone
breakdown chosen to make the milestone tractable in solo mode, mirroring how BW3/BW4/M6/M11
split into numbered sub-milestones. Each sub-milestone lands as its own commit, with `./gradlew
verify` green at every commit.

## Scope recap (see brood-war-plan.md for full rule text)

- `SPO-BW-025` _(supersedes SPO-BG-020/SPO-BG-030/PLAN-BG-070)_: any number of gold (special)
  order tokens may be **placed** during the Planning Phase regardless of R&D module count —
  **already correctly implemented** (`PlanningDecider.placementLegality` line 121 already reads
  `special && !state.ruleset().broodWar() && …` before applying the R&D-module gate, so the gate
  is already a complete no-op under Brood War). BW5 needs no placement-legality change for this
  rule; it only needs to build the **execution-time** gate `SPO-BW-025` hands off to.
- `SPO-BW-035` _(supersedes SPO-BG-030; the Special Order Pool)_: when a revealed special order
  is resolved, the active player must either (a) execute it and place the token in his Special
  Order Pool, or (b) take the Event-card option. He may execute only if his pool currently holds
  **fewer** tokens than `(R&D modules built) + (strategic areas he controls)` (`SPO-BW-037`).
  Pool tokens return to unused at Regrouping Step 4 (`REGR-BW-105`).
- `SPO-BW-037`: while a player controls a **strategic area** (`AreaDef.strategic`, printed data
  since BW1), **every** order he executes on that same planet is treated as special — via D6's
  `SpecialOrderQuery.executesAsSpecial` — and any special order executed on that planet is
  exempt from `SPO-BW-035`'s pool bookkeeping entirely (returns directly to unused).
- `EXEC-BW-055`: the Execution-Phase rule that ties the above together — a revealed special
  order must be executed-if-poolable or Event-carded; this is the actual gate enforced inside
  `ExecutionDecider.decideExecuteOrder`.
- **D13's Star order** (Mengsk-only, granted solely by the Stage I Leadership card **The Sons Of
  Korhal**): `OrderType.STAR` already exists as an inert enum value (added ahead of schedule at
  BW1/BW4); this milestone gives it real behavior — an execution-time choice of effective type
  (Build/Mobilize/Research) and an independent execution-time choice of whether to treat it as
  special, per D6's third `executesAsSpecial` disjunct.
- **Stage I completeness gate**: The Sons Of Korhal is the *last* of the 18 Stage I cards without
  a real `LeadershipCardEffect` (confirmed by BW4's own closing note — every other Stage I card
  is authored). Landing it here closes the Stage I set for all six factions.

**Rules:** `SPO-BW-025`, `SPO-BW-035`, `SPO-BW-037`, `EXEC-BW-055`, `REGR-BW-105`. All five
`RuleId` constants already exist in the generated registry (`SPO_BW_025`, `SPO_BW_035`,
`SPO_BW_037`, `EXEC_BW_055`, `REGR_BW_105`) — no `RuleId`/`docs/rules.md` regeneration needed.

**Exit** (from `docs/brood-war-plan.md`): a Brood War round in which a player places three gold
orders in round 1, executes none (empty pool, no modules, no strategic area), and takes the
Event-card option for each; a later round in which a strategic area upgrades an ordinary Build
order into a special one without consuming the pool; a Mengsk player executes a Star order as a
special Research order; and an assertion that the Stage I Leadership pool is complete for all
six factions.

## What already exists, not re-derived here

- **`Ruleset` gate on the R&D-module placement check** — `PlanningDecider.placementLegality`
  already skips `SPO-BG-020`'s module-count gate entirely under `state.ruleset().broodWar()`
  (line 121). `SPO-BW-025`'s "any number of gold tokens may be placed" is thus already true;
  nothing to change at placement time.
- **`AreaDef.strategic`** (BW1, D9) — printed per-area data already on every `PlanetDef.areas()`
  entry (`bw_planets.csv`: 3 of the 6 Brood War planets carry a strategic area). No catalog
  change needed.
- **`RegroupingQuery.controlsArea(state, owner, planet, areaIndex)`** — `CORE-BG-030`'s "controls"
  predicate (friendly presence, no enemy sharing the area), already exactly the primitive
  `SPO-BW-037`'s "controls a strategic area" needs; a strategic-area query is a thin filter over
  a planet's `AreaDef`s plus this existing call, not a new control-semantics implementation.
- **`OrderType.STAR`** (added ahead of schedule at BW1/BW4, per its own Javadoc) — already a real
  enum constant, so `legalPlaceOrders`' `for (OrderType type : OrderType.values())` loop and
  `PlanningDecider`'s per-type token bookkeeping (`placedCount`, `nextOrderId`) already handle it
  structurally. `CatalogFixtures.normalOrderTokenCounts(int starToken)` already threads a
  `starToken` parameter through every Faction Sheet, called with `1` for Mengsk's own Brood War
  sheet and `0` everywhere else (`CatalogFixtures.java:717`) — see Finding G1 below for why this
  alone is not sufficient and what BW5 must add.
- **`Command.ExecuteOrder`'s own Javadoc** already documents `order.special()` as the thing every
  phase-specific decider reads for `SPO-BG-040`'s "special order provides standard capabilities
  plus more" — D6 replaces the read, not the shape of that sentence.
- **`Frame.BuildFrame`/`MobilizeFrame`/`ResearchFrame`/`BattleFrame`** each already carry their
  own `order: OrderId` field, and `decideExecuteOrder`'s existing `BUILD`/`MOBILIZE`/`RESEARCH`
  branches already push the right frame and emit the right leading event
  (`BuildingStarted`/`MobilizationStarted`/`ResearchStarted`) for each type — see BW5.3 below for
  how the Star order's effective-type choice reuses these branches directly rather than adding a
  fourth parallel code path.
- **The Sons Of Korhal's catalog entry** (BW3, `LeadershipCardFixtures.java:175`) — full printed
  text, `keepInPlayArea = true`, but no `LeadershipCardEffect` yet, so
  `LeadershipCardOfferingQuery.isOffered` currently refuses choosing it at all
  (`Rejection.LeadershipCardEffectNotYetAvailable`). BW5 is the milestone that owns its mechanic
  per the "each Stage I card lands in the milestone that owns its mechanic" scheduling BW3
  established.

## Finding G1 — the Star order is already placeable today, and shouldn't be (a real gap, not new scope)

Read as part of this milestone's own research, not asserted from the design doc alone:
`CatalogFixtures.normalOrderTokenCounts(1)` is wired unconditionally into **every** Mengsk Brood
War `FactionSheetDef`, regardless of which Stage I Leadership card that Mengsk player actually
chose. Nothing downstream currently reads `Player.leadershipCardsInPlayArea` before permitting a
`Command.PlaceOrder(type = STAR, …)` — `PlanningDecider.placementLegality`'s per-type supply
check only compares against `sheet.normalOrderTokenCounts().get(STAR)`, which is already `1` for
*any* Mengsk player under the current code. So as of BW4, a Mengsk player who chose a *different*
Stage I card (e.g. Terran Dominion) can already legally place a Star order token — and once
placed and revealed, `decideExecuteOrder`'s `BUILD`/`MOBILIZE`/`RESEARCH`/(fallthrough) branches
have no `STAR` case, so executing it silently falls through to the bare
`Event.OrderReturned(id, order.planet())` at the bottom of the method — a real no-op execution
with no rejection at all.

This is a genuine, currently-reachable gap (not a hypothetical BW5 will "also happen to fix") —
`FactionSheetDef`'s printed `1` is the **physical component count** ("this token exists in the
box for Mengsk"), not "this player currently has access to it." Closing it is in scope for BW5.3
below: placement legality for `OrderType.STAR` additionally requires
`player.leadershipCardsInPlayArea().contains(SONS_OF_KORHAL_ID)`, refused otherwise with a new
`Rejection` (see BW5.3). This mirrors the exact "printed count vs. resolved-card access" split
D13's own scope note already draws ("the count and the card's own component gate are the same
fact by construction") — the count says how many *exist*; the card's presence in play area says
whether *this player* may place one right now.

## Sub-milestones (commit boundaries)

1. **BW5.1 — `Player.specialOrderPool` state shape + `SpecialOrderQuery` skeleton.**
   `Player` gains a trailing `PMap<OrderType, Integer> specialOrderPool` (empty for every
   base-game player and for a Brood War player who hasn't executed a special order yet) — a
   per-type count, not an id-keyed set, mirroring `moduleCounts`' own "physical pieces of the
   same type are fungible, only the count matters" convention (`SPO-BW-035`'s own text never
   distinguishes *which* special order is in the pool, only how many). Per-type rather than a
   bare `int` because a physical special-order token's own type-specific component count
   (`FactionSheetDef.specialOrderTokenCounts`) still gates how many of *that type* can be
   simultaneously placed-or-pooled — a token sitting in the pool is unavailable for re-placement
   the same way one still on the stack is, so `PlanningDecider.placementLegality`'s existing
   `placed >= max` check (line 132) needs to become `placed + pooled(type) >= max` under Brood
   War (base game: `pooled` is always `Map.of()`, so this generalizes with no base-game behavior
   change).

   New `engine.query.SpecialOrderQuery`, package-private-callable from `engine.reduce.decider`
   like every other `*Query`:
   - `controlsStrategicAreaOn(GameState, Catalog, PlayerId, PlanetId)` — `SPO-BW-037`: true if any
     of that planet's `AreaDef`s is `strategic()` and `RegroupingQuery.controlsArea` holds for it.
   - `poolCapacity(GameState, Catalog, PlayerId)` — `SPO-BW-035`/`037`: built R&D modules
     (`Player.moduleCounts().get(RESEARCH_AND_DEVELOPMENT)`) plus the count of planets where the
     player controls a strategic area (each such planet counts once, matching "strategic areas he
     controls," plural, as an area count not a planet count if a planet ever had two — `bw_planets
     .csv` confirms at most one strategic area per planet today, so this distinction is currently
     moot but should be written as an area count for forward-honesty).
   - `poolSize(GameState, PlayerId)` — `sum(player.specialOrderPool().values())`.
   - `executesAsSpecial(GameState, Catalog, OrderId)` — D6's query, landed here as a two-disjunct
     stub (`order.special() || controlsStrategicAreaOn(state, catalog, order owner, order's
     planet)`); the third disjunct (D13's Star order) is added in BW5.3 once the runtime fact it
     reads exists. Every `SPO-BG-050`…`110` capability call site (`BuildDecider` ×2,
     `BattleDecider` ×2, `ResearchDecider` ×2) switches from `order.special()`/`frame.order()
     .special()` to this query in this same sub-milestone, since the two-disjunct stub is already
     correct for every existing call site's needs (only the Star order's own capability behavior,
     landing in BW5.3, needs the third disjunct at all).

   No producer of `specialOrderPool` yet — this step is the data shape, the query, the swapped
   call sites, and a serialization round-trip test for the new field, the same "shape first, wire
   it up next" sequencing BW3.1/BW3.2 and BW4.1 both used.

2. **BW5.2 — `EXEC-BW-055`'s execution-time gate, the pool-vs-unused return split, and `REGR-BW-105`.**
   - `ExecutionDecider.decideExecuteOrder`: for a Brood War special order (`id.special() &&
     state.ruleset().broodWar()`) whose planet does **not** have the executing player controlling
     a strategic area there (`SPO-BW-037`'s exemption), refuse with a new
     `Rejection.SpecialOrderPoolExhausted(int poolSize, int capacity, RuleId.SPO_BW_035)` unless
     `SpecialOrderQuery.poolSize(...) < SpecialOrderQuery.poolCapacity(...)`. This is the actual
     `EXEC-BW-055` enforcement point — the player's only legal follow-up when refused is
     `Command.TakeEventCardOption`, already unconditionally legal (no change needed there).
   - **`Event.OrderReturned` gains a `boolean toSpecialOrderPool` trailing field** (default-`false`
     convenience overload kept for every existing call site that never routes to the pool,
     mirroring the `faceUp`/`Ability.Gain` unconditional-constructor precedent from the base
     game's own reconnect-faceup gap-fix). `true` only when **all** of: Brood War ruleset, the
     order genuinely executed (not the Event-card option, not obstruction), `id.special()` is the
     *effective* special-ness (`SpecialOrderQuery.executesAsSpecial`, so a strategic-area-promoted
     ordinary order also participates correctly), and the order's planet is **not** one where the
     player controls a strategic area (`SPO-BW-037`'s "returned directly to unused" exemption).
     `Applier` folds `true` into `Player.specialOrderPool`'s per-type count (`+1` for `id.type()`);
     `false` changes nothing beyond removing the `Order` entity, exactly as today.
   - **Producer audit** (mirrors BW4's F8 control-semantics audit in shape): every current emitter
     of `Event.OrderReturned` gets an explicit, individually-justified `toSpecialOrderPool` value —
     `BattleDecider.java:2597` (battle-triggering Mobilize order's own close — yes, if special and
     unexempted, since the order genuinely executed), `MobilizeDecider.java:376` (ordinary Mobilize
     close — same), `BuildDecider.java:88` (Build close — same),
     `ExecutionDecider.java:226` (the bare immediate-return `BLD-BG-070` no-op-build case — still
     "executed," per `SPO-BG-040`'s "provides standard capabilities" even when none apply, so
     still pool-eligible), `ExecutionDecider.java:258` (`decideTakeEventCardOption` — always
     `false`, the ability was never used), `Decider.java:408` (the `WIN-BG-100` elimination-forced
     return — **not** an execution at all; always `false`), `ResearchDecider.java` ×3 (the
     Research close paths — all "executed," pool-eligible like Build/Mobilize). Each site gets one
     line recording the decision and its rule citation, the same discipline BW4.3 used.
   - `Decider.resolveObstruction` (`EXEC-BG-070`) never reaches `Event.OrderReturned` at all today
     (it draws an Event card without returning the order per the existing obstruction cascade) —
     confirm this reading holds and needs no change, rather than assuming it from this doc alone.
   - **`REGR-BW-105`**: `RegroupingDecider.retrieveWorkers`'s existing Step 4 (`RETRIEVE_WORKERS`)
     gains a sibling fold under `state.ruleset().broodWar()`: for each seated player whose
     `specialOrderPool` is non-empty, emit a new `Event.SpecialOrdersRetrievedFromPool(PlayerId)`
     (no magnitude carried, mirroring `Event.WorkersRetrieved`'s own shape — `Applier` clears the
     map to empty). Base game: the map is always empty, so this is a no-op by construction, same
     "structurally unreachable" pattern D12/BW4 already lean on — no separate `Ruleset` branch is
     even strictly required, but write the explicit skip-if-empty check anyway since `Player
     .specialOrderPool` doesn't exist for a base-game player to be non-empty in the first place
     (an empty map either way makes this correct regardless).

3. **BW5.3 — D13's Star order & The Sons Of Korhal.**
   - **Close Finding G1 first**: `PlanningDecider.placementLegality` gains, ahead of the existing
     per-type supply check, a Star-specific branch — `type == OrderType.STAR` requires
     `player.leadershipCardsInPlayArea()` to contain The Sons Of Korhal's `LeadershipCardId`,
     refused otherwise with a new `Rejection.NoStarOrderTokenGranted(RuleId.SPO_BW_037)` (no
     dedicated rule ID names the Star order at all per D13's own note — reuse the nearest
     `SPO-BW-*` citation the way the project's other "no dedicated ID" gap-fixes already do;
     confirm the best citation at implementation time, `SPO-BW-035` is the other reasonable
     candidate since it's the section introducing the pool this order participates in).
   - **`Command.ExecuteOrder` gains two trailing fields**, both meaningful only when `order.type()
     == OrderType.STAR` and refused as unexpected/no-op otherwise (mirroring `Command
     .PlaceOrder.special`'s own "no-op field on every other type" precedent D13 explicitly calls
     out): `Optional<OrderType> starEffectiveType` (must be `BUILD`/`MOBILIZE`/`RESEARCH`, never
     `STAR` itself) and `boolean starTreatAsSpecial`. A convenience two-arg constructor
     `(player, order)` defaulting both keeps every non-Star call site (the overwhelming majority)
     unchanged.
   - **Effective-type resolution reuses the existing three branches directly** rather than adding
     a fourth: `decideExecuteOrder`'s `if (id.type() == OrderType.BUILD)` /
     `MOBILIZE` / `RESEARCH` conditions become `if (effectiveType(execute) == OrderType.BUILD)`
     etc., where `effectiveType` is `id.type() == STAR ? execute.starEffectiveType().orElseThrow
     (…refused via a new Rejection.StarOrderTypeChoiceRequired…) : id.type()`. Once dispatched,
     `Event.BuildingStarted`/`MobilizationStarted`/`ResearchStarted` and the frames they push are
     completely unchanged — a Star order executed as Build looks, from `BuildDecider` onward,
     identical to an ordinary Build order's own commit, with one exception: capability checks
     inside `BuildDecider`/`BattleDecider`/`ResearchDecider` read `id.special()` (always `false`
     for the physical Star token, which is neither `PlaceOrder`'s `special` flag nor a distinct
     gold variant) — this is exactly why BW5.1 moved those seven call sites onto
     `SpecialOrderQuery.executesAsSpecial` already, which BW5.3 now finishes by adding the third
     disjunct.
   - **The runtime "treat as special" fact** needs to persist for the *whole* duration of the
     Star order's execution (through `BuildFrame`/`MobilizeFrame`/`ResearchFrame`/the
     `BattleFrame` a Star-as-Mobilize order might trigger), not just the single instant `decide`
     resolves `Command.ExecuteOrder`. Since at most one order is ever "open" globally at a time
     (`Frame.ExecutionFrame.current`/`.revealed` are singular, not per-player-concurrent) and
     `Frame.ExecutionFrame` itself is proven to persist beneath whichever order-frame is pushed on
     top of it (`ExecutionDecider`'s own `Decider.destroyPrecondition` comment: "deliberately
     scans past an open `Frame.BuildFrame`" to find it), the simplest faithful shape is a new
     `Frame.ExecutionFrame.starTreatedAsSpecial: boolean` field, set `true` only by
     `decideExecuteOrder`'s `STAR` branch when `execute.starTreatAsSpecial()` is true, and read by
     `SpecialOrderQuery.executesAsSpecial`'s third disjunct via a stack scan for the
     `Frame.ExecutionFrame` (present at some depth beneath the top frame for as long as any order
     is mid-execution). Reset to `false` the moment the order returns (`Event.OrderReturned`
     already folds through `Applier`; no extra event needed if the field is simply recomputed
     `false` on every fresh `Frame.ExecutionFrame` construction and this one is the only producer
     that ever sets it `true`). **Flagged for confirmation at implementation time**: if scanning
     past the top frame turns out awkward from `BattleDecider`'s own call depth (a Star-as-Mobilize
     order can trigger a `BattleFrame` pushed even deeper), consider instead threading the flag
     onto `Frame.MobilizeFrame`/`BuildFrame`/`ResearchFrame` directly at push time (copied once
     from the `Frame.ExecutionFrame` fact, the same way `BattleFrame.order()` already copies the
     order id forward) rather than re-scanning from every capability call site — pick whichever
     keeps `executesAsSpecial`'s own signature the cleanest once the real call sites are in front
     of you.
   - **The Sons Of Korhal's `LeadershipCardEffect`**: a new marker variant (e.g.
     `LeadershipCardEffect.GrantsStarOrderToken()`) — its *only* job is participating in
     `LeadershipCardOfferingQuery.isOffered`'s "is this card's mechanic authored yet" gate (moving
     it off the deferred list); the actual grant is `Player.leadershipCardsInPlayArea` membership
     itself (already populated by the ordinary `keepInPlayArea = true` machinery BW3 built), read
     directly by Finding G1's new placement check above rather than through a `LeadershipQuery`
     re-derivation of the effect. Update the existing `LeadershipDeciderTest
     .refusedWhenCardIsDeferredToALaterMilestone` fixture off The Sons Of Korhal onto whichever
     Stage II/III card is now the last deferred one (there should be none among Stage I once this
     lands — confirm no Stage I card is left referencing this test).

4. **BW5.4 — `LegalCommandGenerator` wiring & the Stage I completeness assertion.**
   `legalExecuteOrders` needs widening for a revealed `OrderType.STAR` order: instead of the
   single two-arg candidate, try the cross product of `starEffectiveType ∈ {BUILD, MOBILIZE,
   RESEARCH}` × `starTreatAsSpecial ∈ {false, true}` (six candidates) through `Decider.decide`,
   same brute-force-and-filter house style every other enumerator in this file already uses —
   `legalTakeEventCardOptions` needs no change (its `TakeEventCardOption` shape gained no new
   field). `legalPlaceOrders` needs no change either (Finding G1's new placement-time rejection is
   already just another `Rejection` `Decider.decide` can return, which the existing brute-force
   loop already filters on).

   Full layered suite per touched rule ID: `Decider.decide` unit tests for
   `SpecialOrderQuery`/`ExecutionDecider`'s new branches (pool-exhausted refusal, strategic-area
   exemption, each `Rejection`), `legalCommands` property tests, golden replay tests (the four
   exit-criterion scenarios named in the scope recap above, each as its own golden replay),
   `Applier.apply` fold tests for `Event.OrderReturned`'s new field and
   `Event.SpecialOrdersRetrievedFromPool`, and a serialization round-trip for `Player
   .specialOrderPool` and `Frame.ExecutionFrame`'s new field (or wherever BW5.3 ultimately lands
   the runtime fact). Add the milestone's own completeness assertion: a test enumerating all six
   factions' Stage I Leadership rosters and asserting every card has a non-empty `effects()` list
   (or an explicitly-justified empty one, if any base-effect-free card exists) — the Stage I
   analogue of M9.8/BW9's own per-design completeness audits.

5. **BW5.5 — Verify, review, close-out.**
   Clean `./gradlew verify`. Self-review against the standing conventions (rule-ID citations,
   purity, BG/BW gating — confirm every new check is provably a no-op under `!ruleset.broodWar()`
   the way the scope recap above claims), `docs/api-reference.md` update for `Command.ExecuteOrder`'s
   two new fields, `Event.OrderReturned`'s new field, the new `Event.SpecialOrdersRetrievedFromPool`,
   every new `Rejection`, and `Player`/`Frame.ExecutionFrame`'s new state shape (plus
   `CatalogExporter.CATALOG_SCHEMA_VERSION` bump only if `LeadershipCardEffect`'s new variant
   requires one — confirm against how prior sealed-hierarchy additions were versioned). Plan-doc
   "As implemented" note appended here, `CLAUDE.md` status bullet, final report.

## Design notes carried from research (not repeated in brood-war-plan.md)

- **Why a per-type pool, not a bare `int`.** `SPO-BW-035`'s own capacity gate ("fewer tokens…
  than modules plus strategic areas") is a single combined number with no per-type distinction —
  but the physical-component check (`PLAN-BG-015`'s per-type token supply) still needs to know
  how many tokens of *each* type are currently unavailable for re-placement, and a token sitting
  in the pool is exactly as unavailable as one still on the stack. Collapsing to a bare `int`
  would make `placementLegality`'s existing per-type `placed >= max` check impossible to keep
  correct once tokens start living in the pool instead of returning straight to unused.
- **Why the Star order's effective-type resolution needs no new stored fact at all.** Once
  `execute.starEffectiveType()` picks `BUILD`/`MOBILIZE`/`RESEARCH`, pushing the matching existing
  frame *is* the encoding — nothing downstream of that point (`BuildDecider`, `MobilizeDecider`,
  `ResearchDecider`, the `BattleFrame` a Mobilize dispatch might trigger) needs to ask "was this
  originally a Star order" at all, only "is this order's effective special-ness true," which is
  D6/D13's `executesAsSpecial` query's job, not a per-frame type tag. This is the same "derive,
  don't store" principle `EventCardTurnQuery.currentPlayer`/`activeStrategyCard` already lean on.
- **Why `toSpecialOrderPool` belongs on `Event.OrderReturned` rather than a new sibling event.**
  Every existing consumer of `Event.OrderReturned` (turn advance, phase-end detection, view
  redaction) needs the exact same "this order is gone" fact regardless of destination; only
  `Applier`'s own fold differs (increment the pool count, or don't). `CLAUDE.md`'s own
  event-granularity convention calls for widening an existing event when the new fact is a
  same-producer, same-timing addition rather than a genuinely separate occurrence — this is
  exactly that case, not the "two rule IDs, two future consumers" bar that justifies a split.
- **`SpecialOrderQuery.poolCapacity` counts strategic *areas*, not strategic *planets*.** Today
  every Brood War planet with a strategic area has exactly one (`bw_planets.csv`, confirmed at
  BW1), so the distinction has no observable effect yet — but `SPO-BW-037`'s own printed text says
  "areas," and writing the query the honest way now avoids a silent under/over-count if a future
  scenario or variant ever printed a planet with two.
- **Finding G1 is a pre-existing gap, not new BW5 scope creep.** Flagging this distinction
  explicitly because `OrderType.STAR` predates this milestone (added at BW1/BW4 "ahead of
  schedule") — closing the placement-time overreach it left behind is exactly the kind of
  gap CLAUDE.md's own "Gap-fix" bullets describe, folded into BW5.3 rather than filed as a
  separate standalone fix, since BW5 is the milestone that gives the Star order its first real
  behavior anyway and the fix shares its own root cause and call site.

## As implemented — BW5.1 & BW5.2

Both sub-milestones landed together in one solo-mode pass (BW5.3–BW5.5, the Star order and
close-out, remain open). `./gradlew verify` green throughout.

**BW5.1** shipped as planned: `Player` gained a trailing `PMap<OrderType, Integer>
specialOrderPool` (fifteenth positional field — a genuinely mechanical append, matching the
project's own precedent for `resourceTokens`/`chosenLeadershipCards`/`leadershipCardsInPlayArea`).
This one touched **194** `new Player(...)` call sites across `src/main`/`src/test` (18 main, 176
test) — large enough that it was done with a small one-off Python script doing balanced-paren
parsing rather than regex, specifically to avoid a blind-regex risk this project's own
`CLAUDE.md` warns about: for every *copy*-shaped call site (`Applier`'s `with*` helpers,
`LeadershipApplier`, `ResourcePaymentApplier`, `PlayerView`, and the handful of test helpers that
copy an existing `Player` rather than building one from literals), the new field had to read
`player.specialOrderPool()` off the *source* object, never a literal empty — getting this backwards
would have silently dropped any future non-empty pool the instant an unrelated field changed. The
script's own dry-run flagged every non-conforming call site (a differently-named copy variable, or
a genuine fresh-literal construction) for individual inspection rather than guessing; one real bug
this caught: `LeadershipApplier.withChosenCard`'s own local `playArea` variable is *not* the
receiver `player` itself, so the naive "append the receiver's own accessor" rule would have been
wrong there specifically — confirmed by hand instead.

`SpecialOrderQuery` landed exactly as scoped, with one interface correction found by the BW5.1
capability-swap's own test run: `executesAsSpecial` was originally planned to resolve its own
`planet` via `state.orders().get(order).planet()` (mirroring D6's own note that "order must
currently be present in `state.orders()`"), but several `BattleDeciderTest` fixtures build a
`Frame.BattleFrame` directly with no matching `Order` entity in `state.orders()` at all — real
production state always has one there (confirmed by reading `ExecutionApplier`), but test fixtures
that predate this milestone had no reason to. Rather than touching dozens of pre-existing battle
fixtures, `executesAsSpecial` (and, by the same reasoning, every one of its seven capability call
sites) takes `planet` as a plain parameter instead — every call site already had it on hand via its
own open frame (`Frame.BuildFrame`/`MobilizeFrame`/`ResearchFrame`/`BattleFrame` all carry
`planet()` directly), so this is a strictly simpler, more robust signature than the one originally
sketched, not a workaround.

The capability-swap itself covered one more call site than the plan's own "BuildDecider ×2,
BattleDecider ×2, ResearchDecider ×2" tally: `LeadershipDecider.decideBuildUnitOntoLeadershipCard`
(Covert Operations/Conclave Fleet's own build redirect) duplicates `BuildDecider.decideBuildUnit`'s
own unit-build-limit read and calls the same (now-widened) `BuildDecider.discountPrecondition`, so
it needed the identical swap to stay consistent — found by grepping for every `.special()` call
site in `engine.reduce`/`engine.LegalCommandGenerator` rather than trusting the plan's own count.
That same grep caught two more, real (not hypothetical) correctness gaps the plan didn't anticipate:
`LegalCommandGenerator.pricings` was still gating the `useSpecialDiscount` candidate on literal
`frame.order().special()`, which would have made a strategic-area-promoted order's own now-legal
discount silently *unofferable* (breaking the `legalCommands` "every accepted command was offered"
property); and `ResearchApplier.applyTechnologyPurchased` tracked `purchasedCombatDeckCards`
(`SPO-BG-110`'s own bookkeeping) only for a literally-gold order, which would have made
`TECH_CARD_TO_HAND` wrongly refuse `NoTechnologyPurchasedThisOrder` for a real purchase made under a
promoted ordinary order. Both fixed in the same pass — the second one by simplifying the guard away
entirely (always track when `destination() == COMBAT_DECK`; the field is provably inert for any
order that never reaches `SPECIAL_CAPABILITY`) rather than re-deriving `executesAsSpecial` inside
`Applier`, which purity discipline forbids.

`RuleId.SPO_BW_025` itself — already behaviorally true before this milestone
(`PlanningDecider.placementLegality`'s own `!state.ruleset().broodWar()` guard) but never cited
anywhere, so the coverage dashboard read `SPO-BW-025: no/no` despite the rule being real — got a
one-line doc citation at its own existing call site plus one new test
(`placingAGoldOrderUnderBroodWarIsNotGatedByRAndDModuleCountAtAll`) proving the base-game-refused/
Brood-War-accepted contrast directly, closing it out alongside the other four.

**BW5.2** shipped as planned: `ExecutionDecider.decideExecuteOrder` gained the `EXEC-BW-055` gate
ahead of every type-specific branch (new `Rejection.SpecialOrderPoolExhausted(poolSize,
poolCapacity, rule)`); `Event.OrderReturned` gained a trailing `toSpecialOrderPool` (2-arg
convenience overload for every non-pooling site, exactly as sketched); the ten real emitter sites
each got the individually-justified value the plan called for (`BuildDecider`/`MobilizeDecider`/
`BattleDecider`'s own close, `ExecutionDecider`'s `BLD-BG-070` fallthrough, and all four
`ResearchDecider` sites — one more than the plan's own "×3" estimate, since
`decideChooseSpecialResearchCapability`'s own two branches are both genuine post-execution closes
and needed the same computed value the plan's ×3 already covered for the other two; always-`false`
for `decideTakeEventCardOption` and `Decider`'s own `WIN-BG-100` forced-return branch). `Player`
gained `Applier.withSpecialOrderPool`, the same `with*` house pattern every other field uses.
`RegroupingDecider`'s Step 4 gained the `REGR-BW-105` sibling fold exactly as scoped, landing
`Event.SpecialOrdersRetrievedFromPool` immediately after `Event.WorkersRetrieved` in the same pass.

**Tests**: a new `SpecialOrderQueryTest` (query-level: `controlsStrategicAreaOn`/`poolCapacity`/
`poolSize`/`executesAsSpecial`/`returnsToSpecialOrderPool`, using Gehenna Station's own printed
strategic area 0 from BW1's real galaxy data), a new `SpecialOrderPoolDeciderTest` (decider-level:
the pooled placement-supply refusal, `SPO-BW-025`'s own module-gate bypass, three `EXEC-BW-055`
gate scenarios — exhausted/full/exempted — the `SPO-BW-037` return-exemption, and a full
Steps-1-through-round-close cascade proving `REGR-BW-105`'s own retrieval fold lands in the right
position), a new `SpecialOrderPoolLegalCommandsTest` (the `legalCommands` exit-criterion proof: a
pool-exhausted gold order never offers `ExecuteOrder` but always still offers
`TakeEventCardOption`), two new `Applier.apply` fold tests (`OrderReturned`'s pool increment,
including onto an already non-empty count; `SpecialOrdersRetrievedFromPool`'s clear), and a
serialization round-trip for `Player.specialOrderPool`. `RuleCoverageReportTest`'s own hardcoded
`IMPLEMENTED_RULES` set gained `SPO-BW-025`/`SPO-BW-035`/`SPO-BW-037`/`EXEC-BW-055`/`REGR-BW-105`
(270/351 now implemented-and-tested, up from 265). `docs/data/wire-manifest.json` regenerated for
`OrderReturned`'s new field, the new `SpecialOrdersRetrievedFromPool` event, and the new
`SpecialOrderPoolExhausted` rejection. `docs/api-reference.md` updated throughout (§3.2/§3.3/§3.10,
§4, §5.2/§5.6, §8.3, plus the intro "Scope/status" blockquote and two stale "not yet implemented"
mentions elsewhere in the doc that predated this milestone).

**Next**: BW5.3 (D13's Star order & The Sons Of Korhal), BW5.4 (`LegalCommandGenerator` wiring for
the Star order's six-candidate cross product & the Stage I completeness assertion), BW5.5
(verify/review/close-out — including the `CLAUDE.md` "Current status" bullet, deferred until the
whole BW5 milestone closes, per this project's own sub-milestone convention).

## As implemented — BW5.3

Landed as scoped, in one solo-mode pass. `./gradlew verify` green throughout.

**Finding G1** closed first, as planned: `PlanningDecider.placementLegality` gains a Star-specific
branch ahead of every other check — `type == OrderType.STAR` now requires a new
`LeadershipChoiceQuery.hasStarOrderTokenGranted(state, catalog, player)` (scanning
`Player.leadershipCardsInPlayArea` for a card granting `LeadershipCardEffect.GrantsStarOrderToken`,
mirroring `ExecutionDecider.orderRevealReactionRoster`'s own Conclave Fleet scan rather than
hardcoding The Sons Of Korhal's own `LeadershipCardId`, so the check generalizes if a future variant
ever granted the same capability) — refused otherwise with the new `Rejection.NoStarOrderTokenGranted`.
Citing `RuleId.SPO_BW_035` throughout for both new rejections below, per the plan's own "no dedicated
rule ID names the Star order" note — confirmed at implementation time there genuinely isn't one.

**`Command.ExecuteOrder`** gained its two trailing fields exactly as scoped —
`Optional<OrderType> starEffectiveType`/`boolean starTreatAsSpecial`, with the 2-arg convenience
constructor defaulting both, so all 63 pre-existing call sites needed no change at all.
`decideExecuteOrder` now resolves an `effectiveType` local (Star orders redirect through
`execute.starEffectiveType()`, refused via the new `Rejection.StarOrderTypeChoiceRequired` if
absent) and dispatches the existing `BUILD`/`MOBILIZE`/`RESEARCH` branches against it instead of
`id.type()` directly — exactly the "reuse the three branches directly" shape the plan called for,
with a `List<Event> leading` accumulator replacing the four `List.of(...)` literals so a Star
order's own optional leading event can prepend cleanly ahead of whichever branch's own event(s).

**The runtime "treat as special" fact** landed on `Frame.ExecutionFrame` (the plan's first-choice
design, not the stack-scan-avoidance fallback it flagged for reconsideration) — a new trailing
`boolean starTreatedAsSpecial` field, `false` on both existing convenience constructors (a new 3-arg
overload was added alongside the 2-arg one so the five pre-existing test call sites building an
`ExecutionFrame` with an explicit `pendingOrderRevealReactions` needed no change either), set `true`
only by a new `Event.StarOrderTreatedAsSpecial(order)` — emitted by `decideExecuteOrder`'s own
`STAR` branch as a leading event, ahead of the dispatched branch's own — and folded by a new
`ExecutionApplier.applyStarOrderTreatedAsSpecial` onto whichever frame is on top of the stack at
that instant (always the `ExecutionFrame` itself, since the type-specific frame push happens via a
separate event immediately after in the same event list). `SpecialOrderQuery.executesAsSpecial`
gained its third disjunct via a new private `starOrderTreatedAsSpecial` helper: a plain scan of
`state.flow().stack()` for the first `Frame.ExecutionFrame`, checking both `starTreatedAsSpecial()`
and `revealed().equals(Optional.of(order))` (the latter a defensive match against the specific order,
not strictly required by the single-order-mid-execution invariant the plan's own design note relies
on, but cheap and makes the query self-contained against a hand-built test fixture that violates that
invariant). The stack-scan approach needed no reconsideration in practice — `SpecialOrderQuery`
already depended on `engine.state.Frame`/`GameState`, so no package-dependency-direction concern
existed, and no capability call site needed touching beyond what BW5.1 already did.

**The Sons Of Korhal's own `LeadershipCardEffect`** landed as a new zero-argument marker record,
`GrantsStarOrderToken()`, wired into `LeadershipCardOfferingQuery.isOffered` (a new `true`-returning
case) and `LeadershipDecider.resolveEffect` (a new `List.of()`-returning case, no resolution event
needed — the grant is `Player.leadershipCardsInPlayArea` membership itself, already recorded by the
same reveal's own `Event.LeadershipCardsRevealed` fold). The catalog fixture itself
(`LeadershipCardFixtures.java`) gained the effect as a trailing constructor argument on The Sons Of
Korhal's existing `stageICard(...)` call — no other change to its printed data.
`CatalogExporter.CATALOG_SCHEMA_VERSION` bumped 39→40 (the new sealed-hierarchy variant is
reflection-exported the same way every prior `LeadershipCardEffect`/`EventCardEffect` addition was),
confirmed against three earlier additions' own versioning precedent rather than assumed;
`catalog.golden.json` regenerated via `./gradlew catalogExport` and diffed by hand before copying
over — the diff was exactly the schema-version line and Sons Of Korhal's own now-populated
`effects` array, nothing else.

**Test-fixture fallout, found by the full suite rather than anticipated in the plan:** three
pre-existing tests broke as a direct, correct consequence of Sons Of Korhal no longer being
deferred — `LeadershipDeciderTest.refusedWhenCardIsDeferredToALaterMilestone` moved off its own
former Stage I fixture onto a genuinely-still-deferred Stage II one ("The Norad II", Mengsk's own
hero card, opened via a `Frame.RegroupingFrame` roster instead of the original `Frame.SetupFrame`
one, since a Stage II roster is never opened during Setup); `LeadershipCardCatalogTest`'s own
`seventeenOfEighteenStageICardsAreAuthoredAndOneIsDeferred` renamed and simplified to
`allEighteenStageICardsAreAuthored`, becoming the milestone's own Stage I completeness assertion the
BW5 exit criterion calls for (`docs/brood-war-plan.md`'s own wording: "an assertion that the Stage I
Leadership pool is complete for all six factions") — landed here rather than deferred to BW5.4 as
the sub-milestone breakdown above originally planned, since fixing the now-broken 17-of-18 test *is*
that assertion once Sons Of Korhal stops being the one deferred card; and the `catalog.golden.json`/
`wire-manifest.json` drift both fixture updates above.

**Tests**: a new `StarOrderDeciderTest` (decider-level: Finding G1's own refused/succeeds placement
pair, the mandatory-effective-type refusal, Mobilize/Research dispatch including the
Research-without-a-base refusal and the with-a-base success case, the `StarOrderTreatedAsSpecial`
leading-event ordering, and the Build-with-no-reachable-step fallthrough proving the leading event
still fires even when nothing else does), three new `SpecialOrderQueryTest` cases (the third
disjunct true/false, and a stack-scan-past-a-pushed-`MobilizeFrame` proof), a new
`ApplierTest.starOrderTreatedAsSpecialFoldsOntoTheOpenExecutionFrame` fold test, a new
`GameStateSerializationTest` round-trip for `starTreatedAsSpecial`, and a new
`LeadershipDeciderTest.sonsOfKorhalIsNowChoosableAndKeptInPlayArea` proving the card resolves into
both `chosenLeadershipCards`/`leadershipCardsInPlayArea` exactly like every other Stage I card.
Rule-ID coverage is unchanged at 270/351 — BW5.3 introduced no new `RuleId` citations of its own (D13
names no dedicated rule ID for either the placement gate or the execution-time choice, per the plan's
own note), only new behavior gated behind the five `SPO-BW-*`/`EXEC-BW-055`/`REGR-BW-105` IDs BW5.1/
5.2 already claimed. `docs/data/wire-manifest.json` regenerated for `ExecuteOrder`'s two new fields,
the new `StarOrderTreatedAsSpecial` event, and the two new `Rejection` variants.
`docs/api-reference.md` updated throughout (§3.2 `PlaceOrder`, §3.3 `ExecuteOrder`, §4
`Rejection` tables, §5.2 `Event` table, §8.3 `ExecutionFrame`, §9.2 `LeadershipCardEffect` listing
and completeness note, §9.4's schema-version history — which also picked up BW4.4's own
previously-unnarrated 38→39 bump while already touching that paragraph — plus the intro
"Scope/status" blockquote's own BW5.3 paragraph).

**Next**: BW5.4 (`LegalCommandGenerator` wiring for the Star order's six-candidate
`starEffectiveType`×`starTreatAsSpecial` cross product — the Stage I completeness assertion itself
landed early, folded into this sub-milestone's own test-fixture fallout above), BW5.5
(verify/review/close-out — including the `CLAUDE.md` "Current status" bullet, deferred until the
whole BW5 milestone closes).

## As implemented — BW5.4

Landed as scoped, in one solo-mode pass. `./gradlew verify` green throughout.

`LegalCommandGenerator.legalExecuteOrders` now special-cases `OrderId.type() == OrderType.STAR`:
instead of the single two-arg `Command.ExecuteOrder` every other order type enumerates, it tries
the full cross product of `starEffectiveType ∈ {BUILD, MOBILIZE, RESEARCH}` × `starTreatAsSpecial
∈ {false, true}` (six candidates) through `Decider.decide`, keeping only the ones actually
accepted — the same brute-force-and-filter house style every other enumerator in the file already
uses. `legalPlaceOrders`/`legalTakeEventCardOptions` needed no change, confirming the plan's own
prediction: Finding G1's placement-time rejection was already just another `Rejection` the existing
brute-force loop filters on, and `TakeEventCardOption`'s shape gained no Star-specific field at all.

**Tests**: a new `StarOrderLegalCommandsTest` (package `engine`, alongside
`SpecialOrderPoolLegalCommandsTest`'s own precedent) proves both directions — with a friendly base
present on the order's planet, `legalCommands` offers exactly the six-candidate cross product for
that `OrderId` (and never the bare two-arg convenience form, which is no longer itself a legal
candidate once a Star order carries a mandatory effective-type choice); without a friendly base,
every `RESEARCH`-effective-type candidate is refused (`RCH-BG-010`) while `MOBILIZE`/`BUILD` stay
legal, mirroring `StarOrderDeciderTest`'s own decider-level coverage of that exact refusal. No new
`Decider`/`Applier`/state-shape tests were needed — BW5.1–BW5.3 already fully covered
`Player.specialOrderPool`, `Frame.ExecutionFrame.starTreatedAsSpecial`, and
`Event.SpecialOrdersRetrievedFromPool`'s own serialization/fold tests, and the Stage I completeness
assertion (`LeadershipCardCatalogTest.allEighteenStageICardsAreAuthored`) landed early in BW5.3.
Rule-ID coverage unchanged at 270/351 — BW5.4 is a pure enumeration widening behind rule IDs BW5.1–
5.3 already claimed. `docs/api-reference.md`'s "Scope/status" blockquote gained its own BW5.4
paragraph; no `Command`/`Event`/`Rejection`/wire shape changed, so no other section needed an edit.

**Next**: BW5.5 (verify/review/close-out — the `CLAUDE.md` "Current status" bullet for the whole
BW5 milestone).

## As implemented — BW5.5 (milestone close-out)

Landed as scoped: `./gradlew clean verify` green (270/351 rule IDs implemented-and-tested,
unchanged from BW5.4 — this sub-milestone adds no new behavior). A self-review pass over the full
`f70233c..e29f5cb` diff (BW5.1 through BW5.4) checked every standing convention and found no
defects:

- **Rule-ID traceability**: every new branch cites a typed `RuleId` constant; the two
  no-dedicated-ID rejections (`NoStarOrderTokenGranted`, `StarOrderTypeChoiceRequired`) both cite
  `RuleId.SPO_BW_035` exactly as BW5.3's own note called for, confirmed by reading their call
  sites in `PlanningDecider.placementLegality`/`ExecutionDecider.decideExecuteOrder` directly.
- **Purity discipline**: `ExecutionApplier.applyOrderReturned`/`applyStarOrderTreatedAsSpecial`
  and `RegroupingApplier.applySpecialOrdersRetrievedFromPool` all install only facts already
  carried on their event (`event.toSpecialOrderPool()`, an unconditional `true`, a plain clear) —
  no rule-evaluating query call inside any touched `Applier` method.
- **BG/BW no-op proofs**: confirmed by reading the actual guards, not just trusting the plan's
  prose — `ExecutionDecider`'s `EXEC-BW-055` gate is wrapped in
  `state.ruleset().broodWar() && id.special()`, so `SpecialOrderQuery.poolSize`/`poolCapacity`
  are never even called for a base-game order; `RegroupingDecider`'s Step 4 sibling fold checks
  `!player.specialOrderPool().isEmpty()` (always empty without a producer); `PlanningDecider`'s
  `pooledCount` is gated `special && state.ruleset().broodWar()`, else hardcoded `0`; the
  `OrderType.STAR` placement branch fires only for `type == STAR`, a token no base-game Faction
  Sheet ever grants.
- **Layered tests**: `SpecialOrderQueryTest` (14 cases), `SpecialOrderPoolDeciderTest` (8),
  `SpecialOrderPoolLegalCommandsTest` (2), `StarOrderDeciderTest` (8), `StarOrderLegalCommandsTest`
  (2) all exist and are substantive; `ApplierTest`/`GameStateSerializationTest` carry the
  `Player.specialOrderPool`/`Frame.ExecutionFrame.starTreatedAsSpecial` fold and round-trip
  coverage the plan called for.
- **`docs/api-reference.md` currency**: every new/changed shape from BW5.1–BW5.4 — both
  `Command.ExecuteOrder` fields, `Command.PlaceOrder`'s Star-order interaction,
  `Event.OrderReturned.toSpecialOrderPool`, `Event.SpecialOrdersRetrievedFromPool`,
  `Event.StarOrderTreatedAsSpecial`, all three new `Rejection`s, `Player.specialOrderPool`,
  `Frame.ExecutionFrame.starTreatedAsSpecial`, `LeadershipCardEffect.GrantsStarOrderToken`, and
  the `CatalogExporter.CATALOG_SCHEMA_VERSION` 39→40 bump — is documented, accurate, and
  consistent with the doc's own schema-version history chain. No gaps found; no edit needed.
- **`docs/rules.md`**: no adopted-interpretation note was owed here, and none was added — D13's
  own text in `docs/brood-war-plan.md` §3 is explicit that the Star order "has no rulebook rule at
  all," so there is no `docs/rules.md` entry for it to annotate, unlike the project's other
  "adopted interpretation" gap-fixes which each narrowed a genuinely printed rule.

**BW5 is complete.** All five scoped rule IDs (`SPO-BW-025`/`035`/`037`, `EXEC-BW-055`,
`REGR-BW-105`) are implemented and tested; all four exit-criterion scenarios from the scope recap
above are covered by golden-shaped tests; the Stage I Leadership pool is complete for all six
factions (`LeadershipCardCatalogTest.allEighteenStageICardsAreAuthored`, landed early in BW5.3).
No further action needed before BW6.
