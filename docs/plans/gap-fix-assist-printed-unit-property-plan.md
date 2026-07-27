# Gap-fix plan: Assist is a printed unit property, not a granted ability

Not a numbered milestone from `docs/implementation-plan.md` — this doc records a **modelling
error** in M9.6's Assist implementation, reported by the user against the shipped code. Belongs in
the same pre-M12 gap-fix bucket as the other post-M11.6 fixes listed in `CLAUDE.md`'s "Current
status". Base game only; Brood War (M12) is untouched here beyond one note in "Out of scope".

## The gap

`docs/rules.md` **`KEY-BG-080`**: "**Assist:** a unit with assist is always a supporting unit,
never a front-line unit, and is left out of the attacker's initial skirmish match-ups."

Assist is a **printed property of a unit type**, shown on the Faction Sheet next to that unit's
combat stats — exactly the same kind of component data as `UnitType`, the ground/flying target
capabilities, and the support value. It is not, and never was, something a card grants. The five
base-game assist units are the five that cannot attack anything:

| Unit | Race |
|------|------|
| Queen | Zerg |
| Defiler | Zerg |
| Science Vessel | Terran |
| High Templar | Protoss |
| Arbiter | Protoss |

The engine models it as an **ability granted by a play-area Technology card**
(`Ability.GrantsAssist(UnitIconSet targets)`), classified at `HookPoint.GRANT_KEYWORD`, read off
`Player.playAreaTechnologies` via `BattleQuery.playAreaAbilitiesFor`. No shipped card carries it,
so in real play **no unit in the game has ever had Assist** — `KEY-BG-080`/`090`/`100` and
`BTL-BG-290`'s exception are dead code in production, alive only against synthetic test doubles.

### How it got there

Traceable, and worth recording rather than blaming: `docs/plans/m9-combat-cards-keywords-plan.md`'s
M9.6 "As implemented" note documents the exact reasoning. M9's Finding 4 had assumed Assist
"arrives via card abilities". Before writing code, M9.6 checked the real data and found *zero*
instances of the word "assist" in `docs/data/*_combat_cards.ods` / `*_tech_cards.ods` **or**
`docs/data/units.csv` — correctly falsifying Finding 4's card-ability premise, but then drawing the
wrong conclusion from the second half of that same search. The reasoning ran: `KEY-BG-080` must be
known before `BattleStep.ESTABLISH_SKIRMISHES` (Step 4) opens, well before any Combat card is
placed (Step 6) or revealed (Step 7); therefore only a permanent play-area technology could grant
it in time; therefore author it as one.

The step that was missed: **a printed unit property is also known before Step 4** — trivially so,
and it is the source the rules actually describe. The search came up empty in `units.csv` only
because that file, the transcription source for every other combat stat, had no `assist` column at
all. Absence of a column was read as absence of the property.

The consequences follow from that one wrong source choice, not from bad rule logic — the formation
math (`unpairedUnits`, `frontLineEligibleCount`, `arrangementComplete`) and the outcome inversion
(`ATTACKER_WINS_BY_DEFENDER_ASSIST`) are **correct and stay**. Only *where the fact comes from*
changes.

## What changes, in one sentence

`UnitDef` gains a printed `boolean assist`; `Ability.GrantsAssist` and its hook plumbing are
deleted; `BattleQuery.hasAssist` reads the catalog instead of a player's play area; every consumer
of that read is unchanged in behavior.

---

## Decisions

### Decision 1 — `UnitDef.assist` is a plain `boolean`, and the catalog is the *only* source

A new component on `UnitDef`, transcribed from `docs/data/units.csv`'s new `assist` column
alongside `type`/`canTargetGround`/`canTargetFlying`/`supportValue`. No `UnitIconSet`, no
per-player state, no ability: the property is owner-neutral, permanent, and identical for every
copy of that unit type in the game, which is precisely `docs/architecture.md §4` principle 1's
definition of catalog data.

Rejected alternative: deriving it (`!canTargetGround && !canTargetFlying`). It happens to hold for
all 25 base-game units, but it is a coincidence of the base game's roster, not a rule — the two
facts are printed independently on the Faction Sheet, Brood War adds units that must be checked
against real data rather than a formula, and a derived predicate would silently invent an assist
unit the moment a card strips a unit's targeting capability (`HookPoint.MODIFY_CAPABILITIES`, e.g.
Lockdown) mid-battle. Store the printed fact.

### Decision 2 — `supportValue` becomes a plain `int` (user's instruction, and it costs nothing)

`UnitDef.supportValue` is currently `Optional<Integer>`, absent for exactly those five units,
distinguishing "nothing printed" from the Scourge's printed `0`. That distinction only ever existed
*because* the five had no other way to mark themselves as special. Now that `assist` carries that
fact directly, the `Optional` is redundant: the five become printed `0`, and `assist` is the real
discriminator.

This is **behavior-preserving by construction** — the single consumer,
`CombatValueRules` (`src/main/java/engine/rules/CombatValueRules.java:92`), already reads
`def.supportValue().orElse(0)`. Every other trace of the optional is documentation and tests.

Bonus: `UnitDef`'s `writeReplace`/`SerialProxy` pair exists *solely* because `Optional` is not
`Serializable`. With a plain `int` the whole proxy is deleted and `UnitDef` becomes an ordinary
serializable record.

### Decision 3 — `Ability.GrantsAssist` is deleted outright

Not deprecated, not kept "in case a Brood War card grants Assist". `Ability` is a `sealed
interface` with no explicit `permits` clause, so deleting the record removes it from every
exhaustive switch with no other declaration to update. If M12 ever turns up a real card that grants
Assist to a unit that doesn't print it, that card gets its own ability then, authored against real
evidence — the standing "split only on evidence, not speculation" convention.

### Decision 4 — `BattleQuery.hasAssist` narrows to `(Catalog, UnitId)`

It no longer needs `GameState` or the controlling `PlayerId`: a `UnitId` carries its own
`UnitDefId type()`, and the answer is a catalog lookup. Keeping the helper (rather than inlining
`catalog.units().get(unit.type()).assist()` at three call sites) keeps the `RuleId.KEY_BG_080`
citation in exactly one place, which is what the traceability convention is for.

`unpairedUnits` / `frontLineEligibleCount` / `arrangementComplete` keep their existing signatures
(they already take `Catalog`), so **no caller outside `BattleQuery` changes shape** —
`LegalCommandGenerator:1139-1140`, `BattleDecider:663`, `BattleDecider:716` are untouched.

### Decision 5 — `BattleQuery.playAreaAbilitiesFor` stays where it is

M9.6 moved it from a private `BattleDecider` copy into `BattleQuery` *because* `hasAssist` needed
it. `hasAssist` no longer does — but `BattleDecider` still calls it (`:1424`, feeding the Parasite /
Air Support / Cloaking Field / Defense Matrix reads), and moving it back to `reduce` would
re-create the private copy M9.6 deleted for a good architectural reason (`docs/architecture.md §9`:
pure reads belong in `query`). It stays; only its Javadoc's Assist rationale is rewritten.

### Decision 6 — `Rejection.UnitHasAssist` and `BattleOutcome.ATTACKER_WINS_BY_DEFENDER_ASSIST` survive unchanged

Both name a rule outcome, not a source. Their shapes, names, wire forms
(`docs/data/wire-manifest.json:296`), and `RuleId` citations are all still exactly right. **No wire
manifest change, no `Rejection`/`Event`/`Command` shape change anywhere in this fix.**

---

## Step 1 — catalog data (`docs/data/units.csv` → `UnitDef` → `CatalogFixtures`)

**`docs/data/units.csv`** — *already done as part of writing this plan*, at the user's direction:
gained an `assist` column (`TRUE` for the five above, `FALSE` for the other twenty), and the
`support` column's five empty cells became `0`.

**`src/main/java/engine/catalog/UnitDef.java`:**

```java
public record UnitDef(
        UnitDefId id, Race race, String printedName, Cost cost, int componentCount,
        UnitType type, boolean canTargetGround, boolean canTargetFlying,
        boolean assist, int supportValue
) implements Serializable { }
```

- `assist` sits with the other printed combat facts, before `supportValue`.
- `supportValue` becomes `int` (Decision 2).
- **Delete** `writeReplace()`, the `SerialProxy` record, and the `java.util.Optional` import
  (Decision 2) — the record now serializes natively.
- Rewrite the class Javadoc: `assist` is `RuleId.KEY_BG_080`'s printed Faction Sheet keyword; drop
  the "absent value means nothing printed, genuinely distinct from a printed 0" paragraph and
  replace it with the assist/`0` reading this fix adopts.

**`src/main/java/engine/catalog/CatalogFixtures.java` (`units()`, ~`:202-256`):**

- Delete the `support(int)` helper and the `NO_SUPPORT` constant (`:196-200`); pass bare ints.
- Add the `assist` argument to all 25 entries: `true` for `ZERG_QUEEN`, `ZERG_DEFILER`,
  `TERRAN_SCIENCE_VESSEL`, `PROTOSS_HIGH_TEMPLAR`, `PROTOSS_ARBITER`; `false` for the rest.
- The five gain `supportValue` `0`.
- Update the `units()` Javadoc (`:188-195`) to cite `RuleId.KEY_BG_080` for the new column and drop
  the `NO_SUPPORT` sentence. This citation is what keeps `KEY-BG-080` implemented-coverage honest
  once the ability that used to carry it is gone.

**`src/main/java/engine/catalog/CatalogExporter.java`:** bump `CATALOG_SCHEMA_VERSION` 34 → 35. The
exporter is reflection-based, so the new `assist` key and the `supportValue: null` → `0` change
appear automatically; only the version constant and the golden file are hand-maintained.

## Step 2 — delete the ability plumbing

| File | Change |
|------|--------|
| `src/main/java/engine/catalog/Ability.java:208-223` | Delete the `GrantsAssist` record and its Javadoc. |
| `src/main/java/engine/effect/HookRegistry.java:38` | Delete the `case Ability.GrantsAssist g -> HookPoint.GRANT_KEYWORD;` arm. |
| `src/main/java/engine/effect/HookPoint.java:28-35` | Rewrite `GRANT_KEYWORD`'s Javadoc: drop the whole "`KEY-BG-080` Assist is classified here too but consumed on a different timeline" paragraph. The hook keeps its four real consumers (`GrantsCloaking`, `GrantsDetector`, `GrantsCloakingIfSupportingUnitPresent`, `GrantsDetectorIfUnitPresent`, `GrantsDetectorIfOwnBaseInArea`). |

`HookRegistry.pointOf` is a pattern switch over the sealed `Ability`; with no `permits` clause,
removing the record makes the arm dead and the compiler enforces the rest. Nothing else in `main`
pattern-matches `GrantsAssist` (verified: the only three references are the three rows above).

## Step 3 — rewire the read side (`BattleQuery`)

`src/main/java/engine/query/BattleQuery.java`:

```java
/**
 * {@code RuleId.KEY_BG_080}: whether {@code unit}'s own printed unit type carries the Assist
 * keyword on its Faction Sheet ({@code UnitDef.assist}) — an owner-neutral, permanent catalog
 * fact, never granted, modified, or removed by a card. ...
 */
public static boolean hasAssist(Catalog catalog, UnitId unit) {
    return catalog.units().get(unit.type()).assist();
}
```

Call sites, all mechanical:

- `:104` (`unpairedUnits`) — `!hasAssist(state, catalog, controller, id)` → `!hasAssist(catalog, id)`.
- `:124` (`frontLineEligibleCount`) — same.
- `src/main/java/engine/reduce/decider/BattleDecider.java:2255` (`classify`, `BTL-BG-290`'s
  exception) — `BattleQuery.hasAssist(state, catalog, defender, unit)` →
  `BattleQuery.hasAssist(catalog, unit)`. Check whether `classify`'s `state`/`defender` parameters
  become unused and drop them if so.

Javadoc rewrites in the same file (this is where the old model is most heavily documented, so it
must not be skipped):

- Class Javadoc `:41-45` — the "one seam this class reaches outside a bare `Frame.BattleFrame` into
  `Catalog`/`Player.playAreaTechnologies`, since Assist must be known before formation even starts"
  sentence. Assist is now a plain catalog read; `playAreaAbilitiesFor` is the remaining
  play-area seam, kept for `BattleDecider`'s sake (Decision 5).
- `playAreaAbilitiesFor` `:143-160` — drop "moved here at M9.6 ... so `hasAssist` can share it too"
  and the "(Defense Matrix, Cloaking Field, Metabolic Boost, Parasite, **Assist-granting
  technologies**)" list entry.
- `unpairedUnits` `:88-98`, `frontLineEligibleCount` `:114-121`, `arrangementComplete` `:127-136`,
  `unassignedSupportCandidates` `:194-207` — the rule logic and the `KEY-BG-080`/`090`/`100`
  citations all stay verbatim; only phrasing that implies a granted keyword is corrected.

Also correct the derived-doc phrasing at `BattleDecider:605-611` / `:643-649` and
`Command.java:602` / `Rejection.java:623-626` where they describe *why* a unit has Assist. The rule
behavior these describe is unchanged.

## Step 4 — tests

### Deleted

- `src/test/java/engine/catalog/AbilityTest.java:295-305` — `grantsAssistCarriesItsTargets`,
  `grantsAssistRoundTripsThroughSerialization`.
- `src/test/java/engine/effect/HookRegistryTest.java:85-91` — `grantsAssistFiresAtGrantKeyword`.
- `src/test/java/engine/reduce/decider/BattleDeciderTest.java:290-313` — the
  `grantsAssistTechnology` factory and the three `GRANTS_ASSIST_ANY`/`HYDRALISK`/`MARINE` card
  doubles.

### Rewritten — `BattleDeciderTest`'s six Assist tests (`:1147-1330`)

This is the substantive test work, and it makes the suite **stronger**, not weaker: six tests that
ran against a synthetic technology now run against real printed units. The mapping:

| Test | Old setup | New setup |
|------|-----------|-----------|
| `pairSkirmishRefusesAnAssistUnitWhileANonAssistUnitRemainsAvailable` | attacker owns `GRANTS_ASSIST_HYDRALISK`, pairs `HYDRALISK_UNIT` | attacker's units are a real assist unit (Queen/Defiler) + a Zergling; pairing the assist unit is refused |
| `pairSkirmishAcceptsTheNonAssistUnitLeavingTheAssistUnitExcluded` | same tech | same real pair, non-assist unit accepted |
| `pairSkirmishAllowsOneAssistUnitAsFrontLineWhenTheWholeSideHasAssist` | `GRANTS_ASSIST_ANY` | attacker owns **only** assist units (`KEY-BG-100`) |
| `pairSkirmishRefusesASecondAssistUnitOnceTheAllAssistSideHasFieldedItsOne` | `GRANTS_ASSIST_ANY` | same, with one already fielded |
| `confirmArrangementAcceptsOneSkirmishWhenTheAttackerIsWhollyAssist...` | `GRANTS_ASSIST_ANY` | all-assist attacker vs. mixed defender |
| `confirmArrangementRefusesBeforeTheAllAssistSideHasFieldedItsOneExceptionFrontLiner` | `GRANTS_ASSIST_ANY` | same |
| `resolvingTheLastSkirmishClassifiesAttackerWinsByDefenderAssistAndAwaitsTheDefendersRetreat` (`:1304`) | `GRANTS_ASSIST_MARINE` on the defender's Marine | defender's surviving units are real assist units |

These stop needing `battleStateWithPlayAreaTech` and can use the plain `battleState` builder. Do
**not** delete `battleStateWithPlayAreaTech` / `playerWithPlayAreaTech` — they still serve
`:1322`, `:4129` and the Parasite/Step-2 fixtures.

New unit constants will be needed (e.g. an attacker-owned Queen pair, a defender-owned Science
Vessel); `DEFENDER_QUEEN`/`ATTACKER_QUEEN` already exist at `:91-92`.

`Rejection.UnitHasAssist(unit, RuleId.KEY_BG_080)` remains the expected rejection throughout —
assertions on it are unchanged.

### Rewritten — `UnitDefCombatStatsTest`

- `Expected` gains `boolean assist`; `supportValue` becomes `int`; all 25 rows updated from the new
  CSV (the file is explicitly a 1:1 transcription of `docs/data/units.csv`, so it must track it).
- `exactlyTheFiveUnitsWithNothingPrintedHaveAnAbsentSupportValue` (`:80-98`) is **replaced** by
  `exactlyTheFivePrintedAssistUnitsCarryAssist` — asserting `assist` is true for exactly Queen,
  Defiler, Science Vessel, High Templar, Arbiter and false for the other twenty. Keep the Scourge
  assertion, re-pointed: `supportValue == 0` **and** `assist == false`, which is now the interesting
  case (a printed-`0` non-assist unit next to five printed-`0` assist units — the pair that proves
  `assist`, not `supportValue`, is the discriminator).
- The two `Optional` serialization round-trip tests (`:105-133`) collapse into one plain round-trip
  (no proxy left to prove), which must still cover both `assist` values per CLAUDE.md's
  "serialization is proven continuously".

### Updated mechanically

- `src/test/java/engine/catalog/CatalogExporterTest.java:74-76` — two `new UnitDef(...)`
  constructions gain `assist` and drop `Optional`.
- `src/test/java/engine/catalog/catalog.golden.json` — regenerate. Every one of the 25 `units`
  entries gains `"assist"`, and five `"supportValue": null` become `0`; `"schemaVersion"` 34 → 35.
  The drift test at `CatalogExporterTest:29` fails until this is done — that is the intended gate,
  not an obstacle to work around.
- `src/test/java/engine/rules/CombatValueRulesTest.java:83` — the comment citing "Decision 1 ...
  absent `supportValue`" needs re-pointing at the new model.
- `src/main/java/engine/rules/CombatValueRules.java:76-92` — `def.supportValue().orElse(0)` →
  `def.supportValue()`, and its Javadoc's "a unit with an absent `supportValue` contributes
  nothing" sentence updated. Behavior identical (Decision 2).

### New — real-data coverage this fix makes possible

Two tests worth adding, because they are the first that could **never** have existed under the old
model, and they're what a user would actually hit in play:

1. `BattleQueryTest`-level (or `BattleDeciderTest`): a defender holding **only a Queen** in the
   contested area produces exactly one skirmish with the Queen as the `KEY-BG-100` front-liner —
   the real-play scenario the old model made unreachable.
2. `BTL-BG-290`'s exception end-to-end against real units: attacker survives, defender's only
   survivor is a Science Vessel → `ATTACKER_WINS_BY_DEFENDER_ASSIST`, defender retreats.

### Fixture honesty check (found while auditing, worth a look but not a behavior fix)

`BattleDeciderTest.parasiteOnlyForcesFaceUpInTheSkirmishContainingTheQueen` (`:4451-4477`) hand-
builds a two-skirmish frame in which the defender fields a **Queen as front-line alongside a
Zergling**. Under this fix that arrangement is no longer legally reachable (`KEY-BG-080` excludes
the Queen while the Zergling is available, so the battle has one skirmish, not two). The test still
passes — `decidePlaceStandardCard` does not re-validate formation — but the fixture now encodes an
impossible state. Restructure it (e.g. defender fields two Queens, or the Queen supports one of two
Zergling front-liners) so the fixture stays a state the engine could actually produce. The
neighbouring Parasite tests are already fine: their Queen-as-front-line states are all-assist sides,
legal under `KEY-BG-100`.

## Step 5 — docs

- **`docs/rules.md`** — no new rule ID (`RuleId.java` needs no regeneration; `RulesReferenceTest`'s
  351-ID count is unaffected). Add a component-data note under `KEY-BG-080`, in the same style as
  the "Building reference" note, recording that Assist is printed per unit type on the Faction Sheet
  and naming the five base-game assist units. This is the fact whose absence caused the original
  error; write it down where the rule lives.
- **`docs/api-reference.md`** — required in the same commit (standing convention):
  - `:1254-1259` — the `UnitDef` record shape: add `boolean assist`, change `supportValue` to `int`,
    delete the `// absent ≠ printed 0` comment.
  - `:1286` — remove `GrantsAssist` from the `Ability` variant list.
  - `:1229` — the `units` catalog-slot row's description ("incl. combat stats") can name Assist.
  - Catalog schema version 34 → 35 wherever the doc states it.
  - The `PairSkirmish` / `ConfirmArrangement` / `Retreat` / `UnitHasAssist` rows (`:347`, `:349`,
    `:366`, `:687`) keep their rule text — only wording implying a granted keyword is corrected.
  - `:18` and `:335` — the scope blurb's Assist mention.
- **`CLAUDE.md`** — one new gap-fix bullet in "Current status", in the established style: what was
  wrong, why it happened (the `units.csv` column that didn't exist), what the new shape is, and that
  no `Command`/`Event`/`Rejection`/wire shape changed.
- **`docs/plans/m9-combat-cards-keywords-plan.md`** — **do not rewrite** the M9.6 "As implemented"
  note. It is an accurate historical record of what was built and why. Append a short superseded-by
  pointer to this doc instead, the way the project treats every other corrected decision.

---

## Blast radius (checked, not assumed)

Verified by grep across `src/main` and `src/test`:

- **Every** reference to Assist in `main` is one of: the three `Ability`/`HookRegistry`/`HookPoint`
  plumbing sites (Step 2), `BattleQuery.hasAssist` + its two internal callers, `BattleDecider:665`
  (the rejection), `BattleDecider:2255` (the outcome classify), and Javadoc. There is no fourth
  consumer.
- `Ability.GrantsAssist` is pattern-matched in exactly one place (`HookRegistry:38`).
- **No starting roster contains an assist unit.** `CatalogFixtures.startingUnits()` (`:351-366`) is
  Zerglings/Hydralisks/Marines/Firebats/Vultures/Ghosts/Zealots/Dragoons only — so no golden replay
  or setup test changes behavior. Assist units can only reach a battle by being built first.
- `LegalCommandGenerator` needs **no change**: it calls `BattleQuery.unpairedUnits` /
  `unassignedSupportCandidates`, whose signatures and semantics are untouched. Its
  offered/accepted property tests should now genuinely exercise Assist paths for the first time
  whenever a generated game builds one of the five.
- `docs/data/wire-manifest.json` is unchanged (Decision 6).
- The view layer is unchanged: Assist is catalog data, which clients already receive in full via
  `CatalogExporter` — no redaction question arises.
- No `GameState` shape changes, so no new state serialization round-trip is owed (the `UnitDef`
  round-trip in Step 4 covers the catalog side).
- `CombatValueRules.targetOutcome` needs no assist-awareness: all five assist units have both
  target capabilities `false`, so `GVF-BG-060` already makes an assist front-liner (reachable only
  via `KEY-BG-100`) contribute nothing.

## Non-negotiable properties

None are touched. This fix *strengthens* determinism-adjacent honesty (a printed fact replaces a
per-player derived one) and moves logic **into** the catalog, not into `apply`. No `decide`/`apply`
split change, no event shape change, no randomness, no I/O.

## Out of scope

- **Brood War.** `MOD-BW-120` (Defensive module: "switch any two of his own units ... but not
  assist units") and `MOD-BW-130` (Assist module: an assist unit not counting toward unit limits)
  both consume `UnitDef.assist` and become straightforwardly implementable — but they are M12's
  work, not this fix's. BW's own assist units (Terran Medic, Protoss Dark Archon, …) arrive with
  M12's unit data.
- Revisiting whether any *other* keyword is mis-sourced. `Cloaking`/`Detector`/`Splash`/`Cancel` are
  genuinely card-granted per their own rule text and are not in question here.

## Exit criteria

1. `docs/data/units.csv` carries `assist`; `UnitDef.assist` exists; `supportValue` is an `int`; the
   `SerialProxy` is gone.
2. `Ability.GrantsAssist` does not exist anywhere in the repo.
3. `BattleQuery.hasAssist(Catalog, UnitId)` is the single read, cited at `RuleId.KEY_BG_080`.
4. All six Assist tests pass against **real** printed units, plus the two new real-data tests.
5. `catalog.golden.json` regenerated at schema version 35.
6. `docs/rules.md` note, `docs/api-reference.md`, `CLAUDE.md`, and the M9 plan pointer all updated.
7. `./gradlew verify` clean, with `KEY-BG-080`/`090`/`100` and `BTL-BG-290` still `yes | yes` on the
   coverage dashboard.
