# Purchase list

Decisions from the design conversation on 16 Dec 2026. Items marked "assumed" were my recommendation and were not explicitly confirmed.

**What is built (16 Dec 2026).** Everything in the app: the item model, voice capture, the wall folder, the phone page, the store trip with offline ticks, the day planner, editing an item by hand (which sets the "manually set" flag), and the nightly log page in phone settings. The nightly job's PC script and its instructions for Claude are in `tools/nightly/`. Each section below has a "Built" note. **Not built:** parts suggestions. **Set up on 17 Dec 2026:** the job's Google sign-in and its nightly scheduled task (about 2 am), with two good runs (see `tools/nightly/README.md`). The list once called "Ledger purchases" was renamed "Purchases" that day. Nothing has been tried on the real wall tablet or phone, or against real Google, yet; only unit tests, lint and a release build have run.

## What it is for

One place for everything that has to be bought, so a single store trip covers every project. It removes the "did I forget something for the brake job" worry. It is mainly a phone feature, used on the go.

## How a purchase differs from a task

- It is only actionable at a store or online. It has no due date of its own; its urgency comes from the task it holds up. The one exception is a day said aloud with it ("buy a base layer on Saturday"), which becomes its due date (17 Dec 2026).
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

Built: the fields are tags of the form `||KEY:value||`, the same scheme as priority and repeat rules (`TaskMetadata`, `data/model/Purchase.kt`): `||FOR:list:<listId>:<title>||` or `||FOR:task:<listId>:<taskId>:<title>||`, `||CAT:Hardware||`, `||KIND:wish||` (nothing for a need), `||STATE:ordered||`, `||QTY:2||`, `||PROCESSED:1||` and `||MANUAL:1||`. Bought is Google's own completed state, not a tag. The ids are what the app trusts; the title in a link is only for reading in Google's app. Every place that rewrites a task's notes carries these tags through. The Purchases list is the list titled "Purchases" (any case); the first voice purchase makes it if it is missing.

## Needs and wishes

One list. Each item is marked need or wish. Wishes fold at the bottom and stay out of store trips unless opened.

## Categories

Broad categories only, such as "Hardware" or "Groceries/Health", not individual stores. The category is set by the nightly job (below), and can be changed by hand.

Built: every item on the Purchases page, open or bought, has "Edit" in its ⋮ menu on the phone. It opens a bottom sheet titled with the item's name, with need or wish, quantity (1 and up; 1 writes no quantity tag), category and project. The category is one chip per category already used anywhere on the list (as first spelled, sorted) plus None, and a box for a new one; typing a name that matches an existing one ignoring case and spaces takes the existing spelling. The project is None or one of the lists (never Purchases itself), then optionally one open top-level task in it, and the current choice reads "For Car repair" or "For Replace front pads (Car repair)". Save is the one filled button; Cancel or closing the sheet changes nothing. A save rewrites the item's notes tags only (`updatePurchaseDetails`), shows at once, and goes back with a message if Google refuses. Ordered and processed stay as they were.

The "manually set" flag is set on a save when the category differs (ignoring case and spaces) or the link differs (by list id and task id, so a renamed project does not count). Changing only need or wish or the quantity does not set it, and the app never clears it. Nothing on screen shows the flag. Moving a task to another list in the app, from the "Move to list" item in the phone menu or by voice, also sets the flag, for any task and not only purchases, because the job may file ordinary tasks too. The flag is written to the moved task's notes after the move, and it is skipped when already set. If that write fails the move still stands, and the failure is only logged. A change made in Google's own Tasks app is still the job's to catch, from its log.

Scope (assumed): one-off items only. Groceries can go on the list under their category, but there are no repeating staples.

## The store trip (phone)

- Pick a category and see only its items, across all projects.
- Grouped by project within the category, identical items merged with quantities added up (assumed).
- Items not yet sorted by the nightly job show under "unsorted" at the top of every trip, so nothing is missed.
- It must work with no signal. Ticks are saved on the phone and sent later. Today a completion reverts when the API call fails, so this is new plumbing and the largest single piece of the feature.

Built: a tonal "Store trip" button at the top of the Purchases page (not a second coral main action) opens a category choice, with Back returning to the Purchases page and no new tab. The choice has one row per category that has open needs, with a count, plus Everything. Categories are the free-text values, compared ignoring case and spaces and shown as first spelled. A trip shows "Unsorted" at the top (every open need with no category or not yet processed, so it is in every trip), then the chosen category's needs grouped by project under the link's current name ("For Car repair"), with "No project" last. Identical items in a group (same title ignoring case, spaces and punctuation, same category) become one row with the quantities added, a missing quantity counting as 1. The row also lists the items' specs, since merging can hide a different size. Ticking a merged row ticks every item in it, and it shows bought only when all of them are. Ordered items are not in the trip. Wishes are in a folded "Wishes" section at the bottom, grouped the same way. Items ticked during the trip stay in place, struck through, until the trip is left.

Ticks work with no signal. Every purchase tick, on the Purchases page or in the trip, flips the row at once and is saved on the phone in a queue (`PurchaseTickQueue`, one entry per item, the latest tick wins). The queue is sent (`PurchaseTickFlusher`, one pass at a time) right after each tick, when the phone comes back online, when the app comes to the front, and alongside each refresh (the refresh does not wait for it). A refresh keeps showing a queued tick instead of what Google returned, until the tick is sent. With no connection or a sign-in problem the tick stays queued and the pass stops. If the task was deleted elsewhere (404 or 410) the tick is dropped and one snackbar message says so. Any other error is counted, the tick is not retried for 30 seconds, and after 5 failed passes it is dropped with a snackbar message. A tick made while an earlier one on the same item is being sent is kept and sent next. A quiet line at the top of the Purchases page and the trip says "3 ticks waiting to send".

The Purchases list is saved after every good load (`PurchasesCache`, raw notes, so the purchase fields are read back the same way). When the phone opens with nothing loading, that saved list is shown with the queued ticks applied, so the trip works, with a quiet line such as "Offline. Showing the list from 14:05." The other lists are not saved, so Today says the lists could not be read.

## The wall

- The full purchase list is on the wall, fully usable with rotate and click, but it is the very last thing in the list order. You have to scroll down to it on purpose.
- A task waiting on unbought parts carries a small quiet mark (assumed).

Built: the Purchases folder is always the last folder on the wall, ordered needs first (not ordered before ordered), then wishes, then bought. A click ticks an item bought through the normal completion path, and a double-click menu on an open item has one extra row, "Mark ordered" or "Not ordered yet". A task or folder with open purchases linked to it shows a quiet mark such as "2 things to buy" in muted text, hidden while the wall is dimmed.

## The phone

Built: the Purchases list is always the last row in the Lists overview. Its page shows open needs as grouped rows (not ordered first, then ordered ones with a quiet "Ordered" line), then a folded "Wishes" section, then a folded "Bought" section. A row shows the title with " × 2" when the quantity is above 1, and its category as quiet text when set. The ⋮ menu on an open item has "Mark ordered" or "Not ordered yet". A task with open purchases linked to it shows a quiet "2 things to buy" line on Today and on its list page, and a list with purchases linked to it shows the same on its row in the Lists overview. Ticking an item goes through the offline tick queue (see the store trip below), so a tick flips the row at once and has no Undo snackbar; ticking again puts it back.

## Capture: plain code, no Claude

Hearing "buy", "purchase", "pick up" or "order" files the item on the Purchases list straight away, with no category and no project link, marked unsorted. The draft shows where it is going so it can be changed. This works offline. It will sometimes misfile something like "buy Mom a gift"; that is accepted.

Built (`capture/PurchaseCapture.kt`): the words count as a purchase when, after optional filler such as "I need to" or "please", they start with "buy", "purchase", "pick up" or "order". The draft is made at once with no Claude call and no API key needed, titled with the item ("Buy 2 brake pads" becomes "Brake pads", quantity 2; a number word up to twelve works too). A day said on the end ("on Saturday", "by tomorrow") becomes the due date and is taken off the title. One item per capture: "and" is not split on. On the wall the draft card has a row "Goes to Purchases" that a click switches to "Goes to Home as a task", which saves the whole sentence as an ordinary task. On the phone, picking another list on the sheet does the same. Making the draft works offline, but saving it still needs a connection, like any voice save. A known quirk: "buy 5 gallon pail" reads as 5 of "Gallon pail".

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

**How the job reaches Google Tasks (chosen 16 Dec 2026: a script on the PC).** There is no Google Tasks connector for Claude, so a Claude desktop scheduled task runs a small script on the PC that does the plain Tasks calls, and Claude does the judgement. Rejected: a cloud scheduled task (the long-lived Google sign-in would sit in the cloud environment's settings) and a custom connector (needs public hosting). The script has its own Google sign-in: a "Desktop app" OAuth client made with Google's personal mode, in a separate project ("personal-mode-app"), scope `https://www.googleapis.com/auth/tasks`. Personal mode needs no verification and its sign-in does not expire after 7 days. Publishing the app's own project instead was tried and blocked: Google wants a public home page and privacy policy first. (The app's logo was removed from its consent screen on 17 Dec 2026 while trying; it can go back while the project stays in Testing.) Desktop scheduled tasks run only while the Claude app is open and the PC is awake; a run missed while the PC slept is made up once when it wakes.

Built (`tools/nightly/`, standard-library Python): `ledger_tasks.py` with `auth`, `snapshot`, `apply` and `status`; `PROMPT.md`, the nightly instructions for Claude; `README.md`, the setup steps. The script keeps its sign-in, a state file and a plain-text log in `%USERPROFILE%\.ledger-nightly`. Purchases get `||PROCESSED:1||` once handled; ordinary tasks are remembered as seen in the state file instead of being tagged. The first run must be `snapshot --baseline`, which marks every existing ordinary task as seen and changes nothing. `apply` refuses any task that is MANUAL, completed, or changed since the snapshot, never moves subtasks or tasks with subtasks, and a merge deletes the duplicate after adding its quantity (and notes) to the one kept, with the dropped item written out in the log. The hands-off check compares each task the job set with what the state file says it set, and marks a difference MANUAL; a task moved in Google's own app gets a new id, so a lone open task with the same title in another list is taken to be it.

The log lives in a Google Tasks list titled "Ledger log": one completed task per night, titled like "Nightly 2026-12-17: filed 6, linked 4, moved 1, merged 0", its notes the human lines, then a line `--- undo ---`, then one JSON line per move. The app never shows that list anywhere and refuses to create it. Phone settings has a "Nightly sorting" page (under Purchases) listing the last 30 nights, newest open, with "Put back" on each move; putting back is a move made by hand, so it also sets the manually-set flag. Checked against real Google on 17 Dec 2026: the sign-in, reading every list, creating the Ledger log list with a completed entry, filing a purchase and moving a task between lists. Not yet seen for real: a merge, a link, and a deleted task answering 404 on Put back.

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
