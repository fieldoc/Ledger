# Purchase list (design, not built)

Decisions from the design conversation on 16 Dec 2026. Nothing here is implemented yet. Items marked "assumed" were my recommendation and were not explicitly confirmed.

## What it is for

One place for everything that has to be bought, so a single store trip covers every project. It removes the "did I forget something for the brake job" worry. It is mainly a phone feature, used on the go.

## How a purchase differs from a task

- It is only actionable at a store or online. It has no due date of its own; its urgency comes from the task it holds up.
- It carries a quantity, a free-text spec ("M8 x 1.25, 30 mm long"), a broad category, and a need or wish mark. It has no time or duration.
- It is ticked off in bursts, in an aisle, on the phone. A tick toggles back in place; there is no undo snackbar per item.
- It has three states: not bought, ordered and waiting, bought.
- It can hold up a task. "Replace front pads" is not doable until the pads are bought.

## Where items live

Google Tasks keeps a task in one list, has no tags, and allows subtasks one level deep. So:

- Every purchase lives in one Google Tasks list called Purchases.
- The link to a project is a small "for:" line in the item's notes, which the app reads and writes. It can point at a whole list (Car repair) or at one task (Replace front pads). The line is visible in Google's own Tasks app; that is accepted.
- The category, the need or wish mark, the state and the "processed" and "manually set" flags ride in the notes the same way, so wall and phone both see them with no new backend.
- The project side looks the links up and shows "3 things to buy" on the linked task.

## Needs and wishes

One list. Each item is marked need or wish. Wishes fold at the bottom and stay out of store trips unless opened.

## Categories

Broad categories only, such as "Hardware" or "Groceries/Health", not individual stores. The category is set by the nightly job (below), and can be changed by hand.

Scope (assumed): one-off items only. Groceries can go on the list under their category, but there are no repeating staples.

## The store trip (phone)

- Pick a category and see only its items, across all projects.
- Grouped by project within the category, identical items merged with quantities added up (assumed).
- Items not yet sorted by the nightly job show under "unsorted" at the top of every trip, so nothing is missed.
- It must work with no signal. Ticks are saved on the phone and sent later. Today a completion reverts when the API call fails, so this is new plumbing and the largest single piece of the feature.

Built: a tonal "Store trip" button at the top of the Purchases page (not a second coral main action) opens a category choice, with Back returning to the Purchases page and no new tab. The choice has one row per category that has open needs, with a count, plus Everything. Categories are the free-text values, compared ignoring case and spaces and shown as first spelled. A trip shows "Unsorted" at the top (every open need with no category or not yet processed, so it is in every trip), then the chosen category's needs grouped by project under the link's current name ("For Car repair"), with "No project" last. Identical items in a group (same title ignoring case, spaces and punctuation, same category) become one row with the quantities added, a missing quantity counting as 1. The row also lists the items' specs, since merging can hide a different size. Ticking a merged row ticks every item in it, and it shows bought only when all of them are. Ordered items are not in the trip. Wishes are in a folded "Wishes" section at the bottom, grouped the same way. Items ticked during the trip stay in place, struck through, until the trip is left.

Ticks work with no signal. Every purchase tick, on the Purchases page or in the trip, flips the row at once and is saved on the phone in a queue (`PurchaseTickQueue`, one entry per item, the latest tick wins). The queue is sent (`PurchaseTickFlusher`, one pass at a time) right after each tick, when the phone comes back online, when the app comes to the front, and at the start of each refresh before it fetches. A refresh keeps showing a queued tick instead of what Google returned, until the tick is sent. With no connection or a sign-in problem the tick stays queued and the pass stops. If the task was deleted elsewhere (404 or 410) the tick is dropped and one snackbar message says so. Any other error is counted, the tick is not retried for 30 seconds, and after 5 failed passes it is dropped with a snackbar message. A tick made while an earlier one on the same item is being sent is kept and sent next. A quiet line at the top of the Purchases page and the trip says "3 ticks waiting to send".

The Purchases list is saved after every good load (`PurchasesCache`, raw notes, so the purchase fields are read back the same way). When the phone opens with nothing loading, that saved list is shown with the queued ticks applied, so the trip works, with a quiet line such as "Offline. Showing the list from 14:05." The other lists are not saved, so Today says the lists could not be read.

## The wall

- The full purchase list is on the wall, fully usable with rotate and click, but it is the very last thing in the list order. You have to scroll down to it on purpose.
- A task waiting on unbought parts carries a small quiet mark (assumed).

Built: the Purchases folder is always the last folder on the wall, ordered needs first (not ordered before ordered), then wishes, then bought. A click ticks an item bought through the normal completion path, and a double-click menu on an open item has one extra row, "Mark ordered" or "Not ordered yet". A task or folder with open purchases linked to it shows a quiet mark such as "2 things to buy" in muted text, hidden while the wall is dimmed.

## The phone

Built: the Purchases list is always the last row in the Lists overview. Its page shows open needs as grouped rows (not ordered first, then ordered ones with a quiet "Ordered" line), then a folded "Wishes" section, then a folded "Bought" section. A row shows the title with " × 2" when the quantity is above 1, and its category as quiet text when set. The ⋮ menu on an open item has "Mark ordered" or "Not ordered yet". A task with open purchases linked to it shows a quiet "2 things to buy" line on Today and on its list page, and a list with purchases linked to it shows the same on its row in the Lists overview. Ticking an item goes through the offline tick queue (see the store trip below), so a tick flips the row at once and has no Undo snackbar; ticking again puts it back.

## Capture: plain code, no Claude

Hearing "buy", "pick up" or "order" files the item on the Purchases list straight away, with no category and no project link, marked unsorted. The draft shows where it is going so it can be changed. This works offline. It will sometimes misfile something like "buy Mom a gift"; that is accepted.

## The nightly job

A scheduled Claude task on Graham's Claude account, not the app's API key, does the harder thinking once a day. This keeps API cost down. It never talks to the wall: it edits Google Tasks, and the wall picks the changes up on its normal 5 minute sync.

Each night it reads the items added that day that are still unprocessed, across all lists, and:

- gives each purchase a broad category,
- links it to the right project list or task,
- merges duplicates,
- moves anything that landed in the wrong list (in either direction),
- marks each item processed so it is never redone.

It applies everything automatically, including moves between lists. There is no morning review step, because a review chore would not get done.

**Hands-off rule.** Once Graham changes an item's category, link or list himself, the job never changes that item again. A change made in the app sets a "manually set" flag. A change made in Google's own Tasks app is caught by comparing the item with what the job's log says it last set; a difference counts as a manual change and gets the same flag.

**Log.** One short entry per night ("filed 6, linked 4, moved 1: 'brake cleaner' from Inbox to Purchases"), reachable from phone settings, never shown on the wall. A wrong move should take one look to spot and one tap to put back.

**Open question, to settle before building anything.** The Claude account has connectors for Calendar, Gmail and Drive but none seen for Google Tasks. The scheduled task needs either a Tasks connector or a small script on the PC with its own Google sign-in. Which is possible has not been checked.

## Day planner

A task waiting on unbought or ordered parts is treated as held up. The planner offers a store run before it. The planner prompt gets the counts per category and the list of waiting tasks.

Built: the planner is never shown the Purchases list's items and never schedules one. A task with open needs linked to the task itself is marked on its line in the prompt, such as "[waiting on parts: 2 to buy, 1 ordered]". The system prompt gets a short block when there are open needs: the count to buy per category (compared ignoring case and spaces, "Unsorted" for no category), the count on order, and rules. A task with things to buy gets a "Store run" block before it on the same day, as an errand of 30 to 60 minutes. A task waiting only on ordered parts is not scheduled unless he asks for it by name, and then its note says the parts are on order. Asking for a store run plans one covering the categories with things to buy. The block is worked out when the plan starts, on the wall and the phone, and kept with the first system prompt, so it stays the same across the turns. The marker does not say which categories a task needs, so Claude picks them from the block. A purchase linked to a whole list does not mark that list's tasks (it is for the project, not a hold-up), though it still counts in the block. Not checked with a real Claude call.

## Parts suggestions (assumed)

"What do I need for this task?" is an action on request only, never automatic.

## Where Claude is and is not used

- Capture: plain code.
- Nightly sorting and linking: scheduled Claude task.
- Day planner: a few extra lines in the existing prompt.
- Ticking, grouping, merging in the trip view, showing links: plain code.
