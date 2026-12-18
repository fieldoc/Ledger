# Nightly purchase-list job (PC side)

Once a night, a scheduled task in the Claude desktop app looks at what is new in your Google Tasks and tidies it. A small Python script (`ledger_tasks.py`) does all the reading and writing in Google Tasks. Claude does the judging, following `PROMPT.md`.

Each night it:

- gives every new purchase a broad category and, when it is clear, links it to the project list or task it is for,
- merges clear duplicates in Purchases,
- moves a task that is plainly in the wrong list (in either direction, for example "buy brake cleaner" from Inbox to Purchases),
- marks purchases as processed so they are not done twice, and notes ordinary tasks as seen,
- writes one short entry to a Google Tasks list called "Ledger log" (the app's phone settings shows it).

**Hands-off rule.** If you change an item's category, link or list yourself, the job never touches it again. Changes in the Ledger app set a "manually set" flag. Changes in Google's own Tasks app are caught by comparing the item with what the job last set; a difference gets the same flag.

It needs Python 3 (no extra packages), the Claude desktop app open, and the PC awake. A run missed while the PC slept is made up once it wakes.

## One-time setup

Done on 17 Dec 2026. To redo it on another PC or after the sign-in is lost:

1. In Google Cloud Console, open Google Auth Platform's personal mode setup (console.cloud.google.com/auth/overview/personal). Let it create a new project, pick "Desktop app", leave "Use this client for an AI-powered agent" unticked, agree to the data policy and continue. Personal mode works only for your own account: no verification, no "unverified app" warning, and the sign-in does not expire after 7 days. (The app's own ToDoWall project stays in Testing; publishing it would need a public home page and privacy policy.) The project made on 17 Dec 2026 is "personal-mode-app" (id `round-pen-518102-b1`), with a client named "Ledger nightly job".
2. In the dialog that shows the new client, click Download JSON before closing it, and save the file as `%USERPROFILE%\.ledger-nightly\client_secret.json`. Google shows the secret only once; if it is lost, add a new secret to the client.
3. In that project, turn on the Google Tasks API (APIs and Services, Library, Google Tasks API, Enable).
4. Sign in once: `python tools/nightly/ledger_tasks.py auth`. Your browser opens; pick your account and allow Tasks access. The script then saves a refresh token in `%USERPROFILE%\.ledger-nightly\token.json`.
5. Take the first snapshot with `python tools/nightly/ledger_tasks.py snapshot --baseline`. This notes every task you have now as already seen, so the first night does not file years of old tasks. It changes nothing in Google. Open purchases that are not processed yet still show up as candidates.
6. Check with `python tools/nightly/ledger_tasks.py status`.
7. Make the scheduled task in the Claude desktop app, run from this repo's folder, with the instructions in `PROMPT.md`. The one made on 17 Dec 2026 is "ledger-nightly-sorting", daily at 2 am (the app adds a few minutes), in Auto mode.

If Google ever refuses the saved sign-in, the script exits with code 3 and says to run `auth` again.

## The commands

- `auth`: the one-time sign-in above.
- `snapshot [--out FILE] [--baseline]`: reads every list and open task and writes one JSON document for Claude (lists, open tasks with parsed tags, and a `candidates` list). It first runs the hands-off check. The "Ledger log" list is never read. Without a state file it refuses unless you give `--baseline`.
- `apply PLAN.json [--dry-run] [--snapshot FILE]`: applies Claude's plan, then writes the log. `--dry-run` shows what it would do and writes nothing (not to Google, not to the state file, not to the log).
- `status`: shows whether the client file, token and state exist, and when the last run was.

Exit codes: 0 fine, 1 error, 2 refused or not set up, 3 sign-in needed again, 4 no network.

## The plan format

```json
{
  "snapshotTime": "2026-12-16T02:00:03-08:00",
  "actions": [
    {"op": "file", "taskId": "abc", "listId": "PURCHASES_ID", "category": "Hardware",
     "link": {"type": "task", "listId": "CAR_ID", "taskId": "xyz"}, "kind": "need"},
    {"op": "file", "taskId": "def", "listId": "PURCHASES_ID", "category": "Groceries/Health"},
    {"op": "move", "taskId": "ghi", "fromListId": "INBOX_ID", "toListId": "PURCHASES_ID",
     "category": "Automotive", "link": {"type": "list", "listId": "CAR_ID"}, "title": "Brake cleaner"},
    {"op": "move", "taskId": "jkl", "fromListId": "PURCHASES_ID", "toListId": "HOME_ID"},
    {"op": "merge", "keepTaskId": "mno", "dropTaskId": "pqr"},
    {"op": "seen", "taskId": "stu", "listId": "INBOX_ID"}
  ]
}
```

`snapshotTime` must match the snapshot the plan was made from, or the whole plan is refused.

- **file**: for a purchase in Purchases that is not processed yet. Sets category, link and need or wish, and marks it processed. The link's title is looked up from the current list or task name, not taken from the plan. A category that matches an existing one (ignoring case and spaces) takes the existing spelling.
- **move**: moves a task to another list, and it gets a new id. Into Purchases it then writes the category and link and marks it processed; `title` can drop a leading "Buy". Out of Purchases it removes the purchase tags (FOR, CAT, KIND, STATE, QTY, PROCESSED) and keeps everything else. The log records the removed tags. Subtasks, and tasks with subtasks, are not moved.
- **merge**: both must be open, not ordered, not set by hand, and in Purchases. The keeper's quantity becomes the two added together (a missing quantity counts as 1), the dropped item's notes are added to the keeper's if different, and the dropped item is deleted. The log keeps the dropped item's title, quantity and notes so you can recreate it.
- **seen**: an ordinary task Claude looked at and left alone. Every ordinary candidate that no action mentions is marked seen at the end too.

Before any write, every task named must exist now, be open, not be set by hand, not be in the Ledger log, and have the same `updated` time as in the snapshot. Otherwise that action is skipped and reported (it changed since the snapshot), and the rest still run. Completed tasks are never touched. Edits send only the notes or title, nothing else.

## Files it keeps

All in `%USERPROFILE%\.ledger-nightly\` (set `LEDGER_NIGHTLY_HOME` to use another folder):

- `client_secret.json`: the Google client you downloaded. You put it there.
- `token.json`: the saved sign-in. Keep it private.
- `state.json`: the ordinary tasks already seen, and for each task the job filed or moved, what it last set (list, category, link). This is how a change made in Google's Tasks app is noticed.
- `last_snapshot.json`: the latest snapshot, which `apply` checks the plan against.
- `log.txt`: every nightly log entry, newest at the bottom.

Nothing secret is kept in this repo folder.

## Undoing things

- **A wrong move**: use the put-back in the app's phone settings log, or move the task back by hand. Either way it counts as your own change, so the job leaves it alone from then on. If it had purchase tags, the log line for the move lists them.
- **A wrong category or link**: change it in the app (Edit on the item). That sets the manual flag.
- **A wrong merge**: recreate the dropped item from the log line (title, quantity, notes) and lower the keeper's quantity.
- **Make the job forget a task**: edit `state.json`. Remove its id from `remembered`.
- **Stop the job**: pause the scheduled task in the Claude desktop app. To remove its access, delete `token.json` and remove the app at myaccount.google.com/permissions.

## Tests

From the repo root: `python -m unittest discover -s tools/nightly -v`. They use an in-memory stand-in for Google and make no network calls.
