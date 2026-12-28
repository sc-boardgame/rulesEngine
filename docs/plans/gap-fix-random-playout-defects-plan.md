# Gap-fix plan: what the random playouts found

Not a numbered milestone. This records the engine defects that a new property test,
`engine.playout.RandomPlayoutTest`, found the first time it ran, and how each is fixed. The test
plays whole games on fixed seeds by picking uniformly among the commands `legalCommands` offers
(skipping undo and self-destruction commands unless nothing else is offered), the way a player
clicking anything the UI shows would. It fails on an offered command that is refused or throws, on a
position where no seat has a legal command while the game is not over, and on a game that does not
end within 20,000 commands.

On `main` before these fixes, 161 of 600 games (100 seeds each of 2, 3 and 4 players, base game and
Brood War) hit a defect; the ai repo's arena found the same positions with its random bot. Every one
is reachable by a human player, since a human may pick any offered command.

## 1. A draw from an empty Event deck threw (`SET-BG-070`)

**The position.** Six decide paths read `state.eventDeck().get(0)` unguarded: the Research order's
draw (`RCH-BG-030`), the Event-card option (`EXEC-BG-050`), an obstructed order's draw,
Progressive Strategy, and the Special Research capability (`SPO-BG-100`). `legalCommands` evaluates
`decide` on its candidates, so once the deck was empty the whole call threw
`IndexOutOfBoundsException` for the seat on the clock. The code assumed the deck never empties; it
does, in long games and in games where players take the Event-card option often.

**As implemented.** `SET-BG-070` says the deck is never reshuffled, and Hasten The End (BW10.10)
already reads a short deck as "yields only what it holds". Every draw now reads it the same way: a
draw from an empty deck draws nothing and the rest of the action still happens (the order still
returns, Research still opens, the turn still advances). Accelerated Progress, which refused with
`EventDeckExhausted`, now draws nothing and has no effect, because the refusal left a chained
Accelerated Progress drawn for immediate execution with no legal resolution. `EventDeckExhausted`
stays in the hierarchy, no longer produced, so the wire contract does not move.

**Owner's call.** This is a reading of an unprinted case. The alternative, refusing the drawing
command, would deadlock wherever that command is the only one offered (an unexecutable order's
Event-card option).

## 2. Three "The End Draws Near" cards could not be played (`REGR-BG-160`)

**The position.** `RegroupingFrame[step=PLAY_EVENT_CARDS]`, the player on the clock holding all three
"The End Draws Near" cards. `decide` requires exactly the mandatory set in one `PlayEventCard`, but
`legalPlayEventCards` only enumerated single cards and pairs, so nothing was offered.

**As implemented.** When the mandatory set has three or more cards, `legalCommands` offers it as one
command. The full cross product of every card's resolutions is too large to enumerate (each card can
execute another, nested card), so it offers a canonical subset, as the construction commands do for
payments: every card takes the conquest point, or exactly one executes another card while the rest
take the point. Other combinations can still be composed and submitted.

## 3. Informant or Saboteur with nothing to target (`REGR-BG-140`)

**The position.** Accelerated Progress draws Informant for immediate execution while no opponent
has a card in his play area. Informant's only resolution names such a card, so no
`ResolveDrawnEventCard` was legal and Step 8 never closed.

**As implemented.** When no card sits in any other player's play area, Informant and Saboteur take
no resolution and execute without effect: their text ("take one Event card that is in an opponent's
play area") has nothing to act on. With a target present they still require one.

## 4. Cerebrate Doggath's installation decision was never offered (`INST-BW-010`)

**The position.** `RegroupingFrame` with `pendingInstallationDecision` set, at whatever step it
blocks. `decidePlaceInstallation` accepts the decision on a Regrouping frame (BW10.9), but
`legalPlaceInstallations` only looked at a `SetupFrame`, so `PlaceInstallation` was never offered
mid-game. Separately, the reveal opened the decision even when no legal area existed, which Setup's
own placement already guards against.

**As implemented.** `legalPlaceInstallations` reads the pending decision from either frame, and the
reveal opens it only when `LeadershipChoiceQuery.hasLegalInstallationArea` finds an area.

## 5. An orderless first player kept the Execution Phase's first turn (`EXEC-BG-010`, `EXEC-BG-080`)

**The position.** `ExecutionFrame[current=<first player>, revealed=empty]` where the first player
has no orders at all (eliminated earlier, or he placed none). `ExecutionPhaseBegan` always named
`flow.firstPlayer`; `ExecutionTurnQuery.nextTurn` skips an orderless player on every later turn,
but nothing skipped him on the first, so he held a turn he could never take. This was most of the
three- and four-player Brood War deadlocks.

**As implemented.** `ExecutionTurnQuery.firstTurn` returns the first player if he has an order,
else the next player clockwise who does, exactly as `nextTurn` would. Both places Planning hands
over to Execution use it.

## Hero placement and the empty battle (follow-up)

The two Brood War deadlocks left open by the first pass, both fixed:

- **A hero placed twice.** Torrasque's hero placement opens at its Step 5 reveal and only has to
  drain before Step 10, so Step 9 opened while it was still open, and Step 9's respawn roster saw
  the hero "absent" and offered to respawn it. The respawn put the hero on the board and filled
  the only friendly area, leaving the original placement with nowhere to go. A hero still
  awaiting its first placement is now kept off the respawn roster
  (`LeadershipChoiceQuery.pendingHeroRespawnRoster`).
- **Room by destruction (Timo's ruling, 2026-10-03).** "You should always be able to destroy your
  own unit in order to place the hero." `PlaceHero`/`RespawnHero`'s `destroyedForFigure` now also
  covers a full area: any of the player's own units there may be destroyed to make room, as a unit
  of the hero's type anywhere could already be destroyed to free a figure (`HERO-BW-050`). One
  shared check, `LeadershipChoiceQuery.heroGainFit`, decides both and refuses a destruction
  neither needs. The wire shape is unchanged; only the field's meaning widened.
- **A placement that lapses.** Other Regrouping choices (Warp Gate relocation, Event cards) can
  still leave an open placement with no friendly area at all. `RegroupingDecider` now emits
  `HeroPlacementImpossible` for it (`HERO-BW-040`: he cannot gain the hero), which drains the
  roster instead of holding Step 10 forever.
- **A battle with no skirmish.** A start-of-battle ability (a Dark Templar hero's forced destroy)
  removed the attacker's only unit, so the attacker confirmed an arrangement with no skirmishes,
  and then the defender could not confirm support: his units had no skirmish to support, yet
  `CBT-BG-070` still counted them as owed. With no skirmish, nothing is owed
  (`BattleQuery.supportAssignmentComplete`), and the battle runs on to its outcome: the defender
  wins and his units stay put.

Three-player Brood War joins `RandomPlayoutTest`'s gated configurations.

## Adaptive Strategy's choice left open (follow-up, 2026-12-28)

**The position.** A player drew his two Adaptive Strategy cards, put a card from his hand into the
same skirmish and confirmed. Nothing kept the slot for the two cards, so the battle went on and the
choice stayed open. Choosing after the skirmish was resolved put a card into it again, on one side
only, and the next `legalCommands` threw `NoSuchElementException`.

**As implemented.** The two drawn cards take the skirmish's standard slot
(`BattleQuery.hasStandardCard`): no other standard card goes there, and the player cannot confirm
until he has chosen (`CBT-BG-120`). No command, event or rejection was added.
