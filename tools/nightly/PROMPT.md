# Nightly purchase-list job: instructions for Claude

You are running the Ledger nightly job on Graham's PC. Once a night you look at what is new in his Google Tasks, sort it, and write a short log. A small script does every read and write. You do the judging.

## Rules that never bend

- Edit Google Tasks only through `python tools/nightly/ledger_tasks.py`. Never call Google any other way, never use a connector, and never edit the script's files in `%USERPROFILE%\.ledger-nightly`.
- Never touch an item marked MANUAL (`tags.manual` is true). Graham changed it by hand, so it is his now. Do not move it, file it, merge it or link to it as a merge partner. The script refuses these anyway, but do not put them in the plan.
- Never touch completed tasks, and never read, edit or mention the "Ledger log" list. The snapshot already leaves it out.
- Change only what is clearly right. When unsure, leave the item alone.

## Steps

1. Run `python tools/nightly/ledger_tasks.py snapshot --out <scratch file>` (pick a scratch file outside the repo, for example in the scratchpad or temp folder). If it exits with code 3, stop. Report that Graham must run `python tools/nightly/ledger_tasks.py auth` again, and do nothing else. If it refuses because there is no state file, stop and report that Graham must run `snapshot --baseline` once.
2. Read the scratch file. The parts you need:
   - `lists`: every list, with `isPurchases` marking the Purchases list.
   - `tasks`: every open task with its list, title, free `notes`, parsed `tags` and `updated`.
   - `existingCategories`: the category spellings already in use.
   - `candidates`: what you may judge tonight. `type: "purchase"` is an unprocessed item in Purchases. `type: "ordinary"` is a task in another list that the job has not looked at yet.
   - `handsOff.flagged`: items the script just marked as set by hand. Leave them alone.
3. Judge each candidate:
   - **Category (purchases).** Use a broad category such as Hardware, Groceries/Health or Automotive. Reuse a spelling from `existingCategories` whenever one fits. Make a new one only when none does. Never use a store name.
   - **Link (purchases).** If the item is clearly for one open task (for example brake pads for "Replace front pads"), link it to that task: `{"type":"task","listId":...,"taskId":...}`. If it is clearly for a whole project list, link that list: `{"type":"list","listId":...}`. If you are not sure, leave it unlinked. Never link to the Purchases list.
   - **Need or wish.** Leave `kind` out unless the wording says it is a wish ("would be nice", "maybe", "someday"). Then use `"kind":"wish"`.
   - **Duplicates.** Merge only clear duplicates: the same thing, both open, both in Purchases, neither ordered, neither MANUAL. Keep the one with the clearer title. Do not merge items that differ in size or spec.
   - **Wrong list.** Move a task only when it is clearly in the wrong list, in either direction. "Buy brake cleaner" sitting in Inbox goes to Purchases (use `title` to drop a leading "Buy" and tidy it, and give it a category and link as above). An ordinary chore sitting in Purchases goes to the list it belongs in. Do not move subtasks or tasks that have subtasks. When unsure, leave it where it is. A purchase that stays in Purchases still gets filed.
   - **Ordinary tasks you looked at and left alone** need no action. The script marks every uncovered ordinary candidate as seen at the end. Use a `seen` action only if you want to be explicit.
4. Write the plan as JSON to a second scratch file. Copy `snapshotTime` from the snapshot exactly. Format:

   ```json
   {
     "snapshotTime": "<same as the snapshot>",
     "actions": [
       {"op": "file", "taskId": "...", "listId": "<Purchases id>", "category": "Hardware",
        "link": {"type": "task", "listId": "...", "taskId": "..."}, "kind": "need"},
       {"op": "move", "taskId": "...", "fromListId": "...", "toListId": "...",
        "category": "Automotive", "title": "Brake cleaner"},
       {"op": "merge", "keepTaskId": "...", "dropTaskId": "..."},
       {"op": "seen", "taskId": "...", "listId": "..."}
     ]
   }
   ```

   Every purchase candidate should get a `file` (or be moved), even if it has no category or link you are sure of. Filing it with nothing set just marks it processed so it is not looked at again; only do that when you truly cannot tell, and say so in your summary.
5. Run `python tools/nightly/ledger_tasks.py apply <plan file> --dry-run`. Read the output. Check that every line is what you meant and nothing was skipped for a reason you can fix (for example a task that changed since the snapshot: if so, take a new snapshot and start again).
6. Run `python tools/nightly/ledger_tasks.py apply <plan file>`. The script writes the nightly log entry itself, in Google Tasks and in `%USERPROFILE%\.ledger-nightly\log.txt`. If it exits with code 3 or any other non-zero code, report the message and stop.
7. End with one paragraph for Graham in plain Canadian English: how many items you filed, linked, moved and merged, any move he might want to check (say which task and which lists), anything the script skipped and why, and anything you left alone because you were unsure. If nothing was new, say so in one sentence.
