"""Tests for ledger_tasks.py. No network: Google is replaced by FakeClient.

Run from the repo root:  python -m unittest discover -s tools/nightly -v
"""
import json
import os
import shutil
import sys
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import ledger_tasks as lt  # noqa: E402

NOW = datetime(2026, 12, 16, 2, 0, 0, tzinfo=timezone.utc)
quiet = lambda s: None  # noqa: E731


# ---------------------------------------------------------------------------------------------
# An in-memory Google Tasks
# ---------------------------------------------------------------------------------------------

class FakeClient:
    def __init__(self):
        self.lists = {}   # id -> {"id", "title"}
        self.tasks = {}   # list id -> {task id -> task dict}
        self.writes = []  # every write call, in order
        self._n = 0
        self._clock = 0
        self.fail_patch_for = set()

    def _id(self, prefix):
        self._n += 1
        return f"{prefix}{self._n}"

    def _stamp(self):
        self._clock += 1
        return f"2026-12-15T10:{self._clock // 60:02d}:{self._clock % 60:02d}.000Z"

    # setup helpers (not counted as writes)
    def add_list(self, title):
        lid = self._id("L")
        self.lists[lid] = {"id": lid, "title": title}
        self.tasks[lid] = {}
        return lid

    def add_task(self, list_id, title, notes=None, parent=None, status="needsAction"):
        tid = self._id("T")
        t = {"id": tid, "title": title, "status": status, "updated": self._stamp()}
        if notes is not None:
            t["notes"] = notes
        if parent:
            t["parent"] = parent
        self.tasks[list_id][tid] = t
        return tid

    def find(self, title):
        for lid, ts in self.tasks.items():
            for t in ts.values():
                if t["title"] == title:
                    return lid, t
        return None, None

    # the client interface
    def list_task_lists(self):
        return [dict(l) for l in self.lists.values()]

    def list_tasks(self, list_id):
        return [dict(t) for t in self.tasks[list_id].values() if t["status"] != "completed"]

    def patch_task(self, list_id, task_id, body):
        if task_id in self.fail_patch_for:
            raise lt.ApiError(500, "boom")
        self.writes.append(("patch", list_id, task_id, dict(body)))
        t = self.tasks[list_id][task_id]
        for k, v in body.items():
            if v is None:
                t.pop(k, None)
            else:
                t[k] = v
        t["updated"] = self._stamp()
        return dict(t)

    def move_task(self, list_id, task_id, dest_list_id):
        self.writes.append(("move", list_id, task_id, dest_list_id))
        t = self.tasks[list_id].pop(task_id)
        new = dict(t, id=self._id("T"), updated=self._stamp())
        self.tasks[dest_list_id][new["id"]] = new
        return dict(new)

    def delete_task(self, list_id, task_id):
        self.writes.append(("delete", list_id, task_id))
        del self.tasks[list_id][task_id]

    def insert_task(self, list_id, body):
        self.writes.append(("insert_task", list_id, dict(body)))
        tid = self._id("T")
        self.tasks[list_id][tid] = dict(body, id=tid, updated=self._stamp())
        return dict(self.tasks[list_id][tid])

    def insert_list(self, title):
        self.writes.append(("insert_list", title))
        return {"id": self.add_list(title), "title": title}


class Base(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.paths = lt.Paths(Path(self.tmp) / "home")
        self.g = FakeClient()
        self.inbox = self.g.add_list("Inbox")
        self.purch = self.g.add_list("Purchases")
        self.car = self.g.add_list("Car repair")
        self.log = self.g.add_list("Ledger log")

    def baseline(self):
        return lt.run_snapshot(self.g, self.paths, baseline=True, now=NOW, say=quiet)

    def snapshot(self, now=NOW):
        return lt.run_snapshot(self.g, self.paths, now=now, say=quiet)

    def apply(self, actions, snap, dry_run=False, now=NOW):
        plan = {"snapshotTime": snap["snapshotTime"], "actions": actions}
        return lt.apply_plan(self.g, self.paths, plan, dry_run=dry_run, now=now, say=quiet)

    def notes_of(self, title):
        lid, t = self.g.find(title)
        return t.get("notes")

    def skipped_text(self, result):
        return " | ".join(result.skipped)


# ---------------------------------------------------------------------------------------------
# Tags: cases written by hand from TaskMetadata.kt and TaskMetadataPurchaseTest.kt
# ---------------------------------------------------------------------------------------------

class TagTests(unittest.TestCase):
    def enc(self, **kw):
        notes = kw.pop("notes", None)
        return lt.encode_notes(lt.Meta(notes=notes, **kw))

    def test_each_tag_has_the_documented_form(self):
        L = lt.Link
        self.assertEqual("||FOR:list:L1:Car repair||", self.enc(link=L("list", "L1", None, "Car repair")))
        self.assertEqual("||FOR:task:L1:T9:Replace front pads||",
                         self.enc(link=L("task", "L1", "T9", "Replace front pads")))
        self.assertEqual("||CAT:Groceries/Health||", self.enc(category="Groceries/Health"))
        self.assertEqual("||KIND:wish||", self.enc(kind="wish"))
        self.assertEqual("||STATE:ordered||", self.enc(ordered=True))
        self.assertEqual("||QTY:1||", self.enc(quantity=1))
        self.assertEqual("||QTY:4||", self.enc(quantity=4))
        self.assertEqual("||PROCESSED:1||", self.enc(processed=True))
        self.assertEqual("||MANUAL:1||", self.enc(manual=True))

    def test_nothing_is_written_for_need_not_ordered_or_quantity_below_one(self):
        self.assertEqual("notes", self.enc(kind="need", ordered=False, quantity=0, notes="notes"))
        self.assertEqual("", self.enc())

    def test_old_tags_keep_their_exact_form(self):
        meta = lt.Meta(recur=("weekly", 1, "SUNDAY"), priority="high", preferred="morning", notes="my notes")
        self.assertEqual("||RECUR:weekly:1:SUNDAY||||PRIORITY:high||||PREFERRED:morning||my notes",
                         lt.encode_notes(meta))

    def test_purchase_tags_go_after_existing_tags_and_before_notes(self):
        meta = lt.Meta(recur=("daily", 1, None), priority="medium", preferred="evening",
                       category="Hardware", ordered=True, notes="my notes")
        self.assertEqual("||RECUR:daily:1:||||PRIORITY:medium||||PREFERRED:evening||"
                         "||CAT:Hardware||||STATE:ordered||my notes", lt.encode_notes(meta))

    def test_full_order(self):
        meta = lt.Meta(link=lt.Link("task", "L1", "T9", "Pads"), category="Hardware", kind="wish",
                       ordered=True, quantity=2, processed=True, manual=True, notes="n")
        self.assertEqual("||FOR:task:L1:T9:Pads||||CAT:Hardware||||KIND:wish||||STATE:ordered||"
                         "||QTY:2||||PROCESSED:1||||MANUAL:1||n", lt.encode_notes(meta))

    def test_a_pipe_becomes_one_space_each(self):
        meta = lt.Meta(link=lt.Link("list", "L1", None, "Car | truck"), category="A|B", notes="notes")
        back = lt.decode_notes(lt.encode_notes(meta))
        self.assertEqual(lt.Link("list", "L1", None, "Car   truck"), back.link)
        self.assertEqual("A B", back.category)
        self.assertEqual("notes", back.notes)

    def test_each_field_round_trips_alone(self):
        cases = [
            lt.Meta(link=lt.Link("list", "L1", None, "Car repair")),
            lt.Meta(link=lt.Link("task", "L1", "T9", "Replace front pads")),
            lt.Meta(category="Groceries/Health"), lt.Meta(kind="wish"), lt.Meta(ordered=True),
            lt.Meta(quantity=1), lt.Meta(quantity=12), lt.Meta(processed=True), lt.Meta(manual=True),
        ]
        for meta in cases:
            self.assertEqual(meta, lt.decode_notes(lt.encode_notes(meta)))

    def test_all_fields_round_trip_with_user_notes(self):
        meta = lt.Meta(recur=("monthly", 1, "15"), priority="high", preferred="morning",
                       link=lt.Link("task", "L1", "T9", "Replace front pads"), category="Hardware",
                       kind="wish", ordered=True, quantity=2, processed=True, manual=True,
                       notes="M8 x 1.25, 30 mm long")
        self.assertEqual(meta, lt.decode_notes(lt.encode_notes(meta)))

    def test_link_titles_with_colons_survive(self):
        for link in (lt.Link("list", "L1", None, "Car: front brakes: pads"),
                     lt.Link("task", "L1", "T9", "Fix: this: now")):
            self.assertEqual(link, lt.decode_notes(lt.encode_notes(lt.Meta(link=link))).link)

    def test_empty_link_title_still_decodes_and_the_second_for_wins(self):
        m = lt.decode_notes("||FOR:list:L1:||||FOR:task:L1:T2:||")
        self.assertEqual(lt.Link("task", "L1", "T2", ""), m.link)

    def test_tags_decode_in_any_order(self):
        m = lt.decode_notes("||QTY:2||||PRIORITY:high||||CAT:Hardware||||PREFERRED:evening||"
                            "||STATE:ordered||||RECUR:daily:1:||||KIND:wish||words")
        self.assertEqual(("daily", 1, None), m.recur)
        self.assertEqual("high", m.priority)
        self.assertEqual("evening", m.preferred)
        self.assertEqual((2, "Hardware", "wish", True), (m.quantity, m.category, m.kind, m.ordered))
        self.assertEqual("words", m.notes)

    def test_decode_is_case_insensitive_on_values(self):
        m = lt.decode_notes("||KIND:WISH||||STATE:Ordered||||FOR:LIST:L1:Car||||FOR:Task:L1:T2:Pads||")
        self.assertEqual("wish", m.kind)
        self.assertTrue(m.ordered)
        self.assertEqual(lt.Link("task", "L1", "T2", "Pads"), m.link)

    def test_malformed_purchase_tags_are_dropped_and_change_nothing(self):
        bad = ["||FOR:||", "||FOR:list||", "||FOR:list:||", "||FOR:task:L1||", "||FOR:task:L1:||",
               "||FOR:shelf:L1:x||", "||CAT:||", "||CAT:   ||", "||KIND:maybe||", "||KIND:||",
               "||STATE:||", "||STATE:lost||", "||QTY:||", "||QTY:abc||", "||QTY:0||", "||QTY:-3||",
               "||QTY:2.5||", "||PROCESSED:0||", "||PROCESSED:yes||", "||MANUAL:||"]
        for tag in bad:
            m = lt.decode_notes(tag + "keep me")
            self.assertEqual(lt.Meta(notes="keep me"), m, tag)

    def test_unknown_tags_stay_in_the_free_notes(self):
        m = lt.decode_notes("||CAT:Hardware||||COLOUR:red||||FUTURE:1||text")
        self.assertEqual("Hardware", m.category)
        self.assertEqual("||COLOUR:red||||FUTURE:1||text", m.notes)
        self.assertEqual("||CAT:Hardware||||COLOUR:red||||FUTURE:1||text", lt.encode_notes(m))

    def test_multiline_notes_and_empty_input(self):
        self.assertEqual("line one\nline two", lt.decode_notes("||CAT:Hardware||line one\nline two").notes)
        self.assertEqual(lt.Meta(), lt.decode_notes(None))
        self.assertEqual(lt.Meta(), lt.decode_notes(""))
        self.assertEqual("just notes", lt.decode_notes("just notes").notes)

    def test_malformed_recurrence_is_dropped_priority_unknown_is_normal(self):
        m = lt.decode_notes("||RECUR:yearly:1:||||RECUR:daily:x:||||PRIORITY:urgent||x")
        self.assertIsNone(m.recur)
        self.assertEqual("normal", m.priority)
        self.assertEqual("x", m.notes)


# ---------------------------------------------------------------------------------------------
# snapshot and baseline
# ---------------------------------------------------------------------------------------------

class SnapshotTests(Base):
    def test_refuses_without_state_unless_baseline(self):
        self.g.add_task(self.inbox, "Old chore")
        with self.assertRaises(lt.UsageError) as cm:
            self.snapshot()
        self.assertIn("--baseline", str(cm.exception))
        self.assertEqual(lt.EXIT_REFUSED, cm.exception.exit_code)
        self.assertFalse(self.paths.state.exists())
        self.assertEqual([], self.g.writes)

    def test_baseline_marks_ordinary_tasks_seen_but_unprocessed_purchases_stay_candidates(self):
        old = self.g.add_task(self.inbox, "Old chore")
        self.g.add_task(self.purch, "Brake pads")
        self.g.add_task(self.purch, "Done already", notes="||PROCESSED:1||")
        doc = self.baseline()
        self.assertEqual([], self.g.writes)
        self.assertIn(old, lt.State.load(self.paths.state).seen)
        self.assertEqual([("purchase", "Brake pads")], [(c["type"], c["title"]) for c in doc["candidates"]])
        # later snapshots work without --baseline, and a new ordinary task is a candidate
        self.g.add_task(self.inbox, "New chore")
        doc2 = self.snapshot()
        self.assertEqual({"Brake pads", "New chore"}, {c["title"] for c in doc2["candidates"]})

    def test_snapshot_skips_the_ledger_log_list_and_manual_tasks(self):
        self.g.add_task(self.log, "Nightly 2026-12-15: nothing to file", status="completed")
        self.g.add_task(self.log, "An open log task")
        self.g.add_task(self.purch, "Hand set", notes="||CAT:Tools||||MANUAL:1||")
        self.g.add_task(self.purch, "Brake pads", notes="||CAT:Hardware||spec")
        doc = self.baseline()
        self.assertNotIn("Ledger log", [l["title"] for l in doc["lists"]])
        titles = [t["title"] for t in doc["tasks"]]
        self.assertNotIn("An open log task", titles)
        self.assertIn("Hand set", titles)  # shown, but never a candidate
        self.assertEqual(["Brake pads"], [c["title"] for c in doc["candidates"]])
        pads = next(t for t in doc["tasks"] if t["title"] == "Brake pads")
        self.assertEqual("spec", pads["notes"])
        self.assertEqual("Hardware", pads["tags"]["category"])
        self.assertEqual(self.purch, doc["purchasesListId"])
        self.assertTrue(next(l for l in doc["lists"] if l["id"] == self.purch)["isPurchases"])

    def test_completed_tasks_are_not_read(self):
        self.g.add_task(self.purch, "Bought", status="completed")
        doc = self.baseline()
        self.assertEqual([], doc["tasks"])


# ---------------------------------------------------------------------------------------------
# apply: validation
# ---------------------------------------------------------------------------------------------

class ValidationTests(Base):
    def setUp(self):
        super().setUp()
        self.pads = self.g.add_task(self.purch, "Brake pads")
        self.snap = self.baseline()

    def file_action(self, task_id, list_id=None):
        return {"op": "file", "taskId": task_id, "listId": list_id or self.purch, "category": "Hardware"}

    def test_a_good_action_runs(self):
        r = self.apply([self.file_action(self.pads)], self.snap)
        self.assertEqual([], r.skipped)
        self.assertIn("||PROCESSED:1||", self.notes_of("Brake pads"))

    def test_rejects_a_manual_task(self):
        # Graham marks it by hand after the snapshot; the hands-off rule wins over the stale snapshot
        self.g.patch_task(self.purch, self.pads, {"notes": "||CAT:Tools||||MANUAL:1||"})
        r = self.apply([self.file_action(self.pads)], self.snap)
        self.assertIn("MANUAL", self.skipped_text(r))
        self.assertEqual("||CAT:Tools||||MANUAL:1||", self.notes_of("Brake pads"))

    def test_rejects_a_completed_task(self):
        self.g.tasks[self.purch][self.pads]["status"] = "completed"
        r = self.apply([self.file_action(self.pads)], self.snap)
        self.assertIn("not an open task", self.skipped_text(r))
        self.assertEqual([], [w for w in self.g.writes if w[0] == "patch"])
        self.assertIsNone(self.notes_of("Brake pads"))

    def test_rejects_a_task_changed_since_the_snapshot(self):
        self.g.patch_task(self.purch, self.pads, {"title": "Brake pads (front)"})
        r = self.apply([self.file_action(self.pads)], self.snap)
        self.assertIn("changed since the snapshot", self.skipped_text(r))
        self.assertIsNone(self.notes_of("Brake pads (front)"))

    def test_rejects_a_task_in_the_ledger_log_list(self):
        entry = self.g.add_task(self.log, "Nightly 2026-12-15: nothing to file")
        r = self.apply([{"op": "seen", "taskId": entry, "listId": self.log},
                        {"op": "move", "taskId": entry, "fromListId": self.log, "toListId": self.inbox}],
                       self.snap)
        self.assertEqual(2, len(r.skipped))
        self.assertTrue(all("Ledger log" in s for s in r.skipped))
        self.assertIn(entry, self.g.tasks[self.log])

    def test_rejects_a_move_into_the_ledger_log_list(self):
        t = self.g.add_task(self.inbox, "Chore")
        snap = self.snapshot()
        r = self.apply([{"op": "move", "taskId": t, "fromListId": self.inbox, "toListId": self.log}], snap)
        self.assertEqual(1, len(r.skipped))
        self.assertIn(t, self.g.tasks[self.inbox])

    def test_unknown_op_is_rejected_and_the_rest_still_run(self):
        r = self.apply([{"op": "explode", "taskId": self.pads}, self.file_action(self.pads)], self.snap)
        self.assertEqual(1, len(r.skipped))
        self.assertIn("unknown op", r.skipped[0])
        self.assertIn("||PROCESSED:1||", self.notes_of("Brake pads"))

    def test_a_missing_task_is_skipped_not_fatal(self):
        r = self.apply([self.file_action("nope"), self.file_action(self.pads)], self.snap)
        self.assertEqual(1, len(r.skipped))
        self.assertEqual(1, r.counts["filed"])

    def test_a_plan_for_a_different_snapshot_is_refused_whole(self):
        plan = {"snapshotTime": "1999-01-01T00:00:00+00:00", "actions": [self.file_action(self.pads)]}
        with self.assertRaises(lt.UsageError):
            lt.apply_plan(self.g, self.paths, plan, now=NOW, say=quiet)
        self.assertEqual([], self.g.writes)

    def test_apply_refuses_without_a_state_file(self):
        self.paths.state.unlink()
        with self.assertRaises(lt.UsageError):
            self.apply([], self.snap)

    def test_a_task_never_seen_by_the_snapshot_is_skipped(self):
        late = self.g.add_task(self.purch, "Added after snapshot")
        r = self.apply([self.file_action(late)], self.snap)
        self.assertIn("not in the snapshot", self.skipped_text(r))

    def test_patches_carry_only_notes_or_title(self):
        self.apply([self.file_action(self.pads)], self.snap)
        for w in self.g.writes:
            if w[0] == "patch":
                self.assertLessEqual(set(w[3]), {"notes", "title"})


# ---------------------------------------------------------------------------------------------
# apply: the operations
# ---------------------------------------------------------------------------------------------

class OperationTests(Base):
    def test_file_sets_tags_and_looks_the_link_title_up(self):
        pads = self.g.add_task(self.purch, "Brake pads", notes="front, ceramic")
        replace = self.g.add_task(self.car, "Replace front pads")
        snap = self.baseline()
        r = self.apply([{"op": "file", "taskId": pads, "listId": self.purch, "category": "Automotive",
                         "kind": "wish",
                         "link": {"type": "task", "listId": self.car, "taskId": replace,
                                  "title": "WRONG TITLE FROM THE PLAN"}}], snap)
        self.assertEqual([], r.skipped)
        self.assertEqual("||FOR:task:%s:%s:Replace front pads||||CAT:Automotive||||KIND:wish||"
                         "||PROCESSED:1||front, ceramic" % (self.car, replace), self.notes_of("Brake pads"))
        self.assertEqual({"filed": 1, "linked": 1, "moved": 0, "merged": 0}, r.counts)

    def test_file_with_a_list_link_and_an_existing_category_spelling(self):
        self.g.add_task(self.purch, "Old", notes="||CAT:Groceries/Health||||PROCESSED:1||")
        new = self.g.add_task(self.purch, "Aspirin")
        snap = self.baseline()
        self.apply([{"op": "file", "taskId": new, "listId": self.purch, "category": "groceries/ health",
                     "link": {"type": "list", "listId": self.car}}], snap)
        self.assertEqual("||FOR:list:%s:Car repair||||CAT:Groceries/Health||||PROCESSED:1||" % self.car,
                         self.notes_of("Aspirin"))

    def test_file_with_a_bad_link_skips_the_whole_action(self):
        t = self.g.add_task(self.purch, "Aspirin")
        snap = self.baseline()
        r = self.apply([{"op": "file", "taskId": t, "listId": self.purch,
                         "link": {"type": "task", "listId": self.car, "taskId": "ghost"}}], snap)
        self.assertEqual(1, len(r.skipped))
        self.assertIsNone(self.notes_of("Aspirin"))

    def test_file_refuses_a_task_outside_purchases_and_one_already_processed(self):
        chore = self.g.add_task(self.inbox, "Chore")
        done = self.g.add_task(self.purch, "Done", notes="||PROCESSED:1||")
        snap = self.baseline()
        r = self.apply([{"op": "file", "taskId": chore, "listId": self.inbox},
                        {"op": "file", "taskId": done, "listId": self.purch}], snap)
        self.assertEqual(2, len(r.skipped))

    def test_move_into_purchases_strips_buy_files_and_logs_an_undo_line(self):
        t = self.g.add_task(self.inbox, "Buy brake cleaner", notes="||PRIORITY:high||500 ml")
        snap = self.baseline()
        r = self.apply([{"op": "move", "taskId": t, "fromListId": self.inbox, "toListId": self.purch,
                         "category": "Automotive", "title": "Brake cleaner"}], snap)
        self.assertEqual([], r.skipped)
        lid, task = self.g.find("Brake cleaner")
        self.assertEqual(self.purch, lid)
        self.assertNotEqual(t, task["id"])
        self.assertEqual("||PRIORITY:high||||CAT:Automotive||||PROCESSED:1||500 ml", task["notes"])
        self.assertEqual({"filed": 1, "linked": 0, "moved": 1, "merged": 0}, r.counts)
        undo = r.notes.split(lt.UNDO_MARKER + "\n")[1].splitlines()
        self.assertEqual([{"op": "move", "taskId": task["id"], "title": "Brake cleaner",
                           "fromListId": self.inbox, "fromListTitle": "Inbox",
                           "toListId": self.purch, "toListTitle": "Purchases"}],
                         [json.loads(x) for x in undo])
        # the move call used the destination list id, and the old id is gone
        self.assertIn(("move", self.inbox, t, self.purch), self.g.writes)
        # what the job set is remembered under the new id
        rec = lt.State.load(self.paths.state).remembered[task["id"]]
        self.assertEqual((self.purch, "Automotive"), (rec["listId"], rec["category"]))

    def test_move_out_of_purchases_removes_only_the_purchase_tags(self):
        notes = ("||RECUR:weekly:1:MONDAY||||PRIORITY:medium||||FOR:list:%s:Car repair||||CAT:Hardware||"
                 "||KIND:wish||||STATE:ordered||||QTY:3||||PROCESSED:1||||FUTURE:1||sweep garage" % self.car)
        t = self.g.add_task(self.purch, "Sweep the garage", notes=notes)
        snap = self.baseline()
        r = self.apply([{"op": "move", "taskId": t, "fromListId": self.purch, "toListId": self.inbox}], snap)
        self.assertEqual([], r.skipped)
        lid, task = self.g.find("Sweep the garage")
        self.assertEqual(self.inbox, lid)
        self.assertEqual("||RECUR:weekly:1:MONDAY||||PRIORITY:medium||||FUTURE:1||sweep garage", task["notes"])
        self.assertIn("purchase tags removed", r.notes)
        self.assertIn("||CAT:Hardware||", r.notes)  # kept in the log so it can be put back by hand

    def test_move_out_of_purchases_with_nothing_else_clears_the_notes(self):
        t = self.g.add_task(self.purch, "Sweep", notes="||CAT:Hardware||||PROCESSED:1||")
        snap = self.baseline()
        self.apply([{"op": "move", "taskId": t, "fromListId": self.purch, "toListId": self.inbox}], snap)
        patches = [w for w in self.g.writes if w[0] == "patch"]
        self.assertEqual({"notes": None}, patches[-1][3])

    def test_move_between_ordinary_lists_and_the_new_id_is_marked_seen(self):
        t = self.g.add_task(self.inbox, "Fix the gate latch")
        snap = self.baseline()
        self.g.add_task(self.inbox, "Another")  # stays out of it
        r = self.apply([{"op": "move", "taskId": t, "fromListId": self.inbox, "toListId": self.car}], snap)
        lid, task = self.g.find("Fix the gate latch")
        self.assertEqual(self.car, lid)
        self.assertIn(task["id"], lt.State.load(self.paths.state).seen)
        self.assertEqual(1, r.counts["moved"])

    def test_move_refuses_a_task_with_subtasks_and_a_subtask(self):
        parent = self.g.add_task(self.inbox, "Parent")
        child = self.g.add_task(self.inbox, "Child", parent=parent)
        snap = self.baseline()
        r = self.apply([{"op": "move", "taskId": parent, "fromListId": self.inbox, "toListId": self.car},
                        {"op": "move", "taskId": child, "fromListId": self.inbox, "toListId": self.car}], snap)
        self.assertEqual(2, len(r.skipped))
        self.assertEqual([], [w for w in self.g.writes if w[0] == "move"])

    def test_merge_sums_quantities_appends_notes_and_deletes_the_dropped_item(self):
        a = self.g.add_task(self.purch, "Brake pads", notes="||CAT:Hardware||||QTY:2||front")
        b = self.g.add_task(self.purch, "Brake pad", notes="||QTY:3||rear, ceramic")
        c = self.g.add_task(self.purch, "Brake pads again")  # no quantity counts as 1
        snap = self.baseline()
        r = self.apply([{"op": "merge", "keepTaskId": a, "dropTaskId": b},
                        {"op": "merge", "keepTaskId": a, "dropTaskId": c}], snap)
        self.assertEqual([], r.skipped)
        self.assertEqual("||CAT:Hardware||||QTY:6||front\nrear, ceramic", self.g.tasks[self.purch][a]["notes"])
        self.assertNotIn(b, self.g.tasks[self.purch])
        self.assertNotIn(c, self.g.tasks[self.purch])
        self.assertEqual(2, r.counts["merged"])
        self.assertIn('Merged "Brake pad" into "Brake pads"', r.notes)
        self.assertIn("notes: rear, ceramic", r.notes)  # dropped item's title and notes are kept

    def test_merge_does_not_repeat_identical_notes(self):
        a = self.g.add_task(self.purch, "Screws", notes="M8 x 30")
        b = self.g.add_task(self.purch, "Screws 2", notes="M8 x 30")
        snap = self.baseline()
        self.apply([{"op": "merge", "keepTaskId": a, "dropTaskId": b}], snap)
        self.assertEqual("||QTY:2||M8 x 30", self.g.tasks[self.purch][a]["notes"])

    def test_merge_refuses_ordered_manual_other_list_or_the_same_task(self):
        a = self.g.add_task(self.purch, "A")
        ordered = self.g.add_task(self.purch, "B", notes="||STATE:ordered||")
        manual = self.g.add_task(self.purch, "C", notes="||MANUAL:1||")
        elsewhere = self.g.add_task(self.inbox, "D")
        snap = self.baseline()
        r = self.apply([{"op": "merge", "keepTaskId": a, "dropTaskId": ordered},
                        {"op": "merge", "keepTaskId": a, "dropTaskId": manual},
                        {"op": "merge", "keepTaskId": a, "dropTaskId": elsewhere},
                        {"op": "merge", "keepTaskId": a, "dropTaskId": a}], snap)
        self.assertEqual(4, len(r.skipped))
        self.assertEqual([], [w for w in self.g.writes if w[0] == "delete"])

    def test_seen_and_uncovered_ordinary_candidates_are_marked_seen(self):
        self.baseline()
        looked = self.g.add_task(self.inbox, "Looked at")
        ignored = self.g.add_task(self.inbox, "Not mentioned")
        failed = self.g.add_task(self.inbox, "Action will fail")
        snap = self.snapshot()
        self.g.patch_task(self.inbox, failed, {"title": "Action will fail (edited)"})
        r = self.apply([{"op": "seen", "taskId": looked, "listId": self.inbox},
                        {"op": "move", "taskId": failed, "fromListId": self.inbox, "toListId": self.car}], snap)
        seen = lt.State.load(self.paths.state).seen
        self.assertIn(looked, seen)
        self.assertIn(ignored, seen)
        self.assertNotIn(failed, seen)  # its action was skipped, so it comes back tomorrow
        self.assertEqual(1, len(r.skipped))

    def test_actions_on_the_same_task_do_not_trip_over_our_own_write(self):
        pads = self.g.add_task(self.purch, "Brake pads")
        other = self.g.add_task(self.purch, "Brake pads 2")
        snap = self.baseline()
        r = self.apply([{"op": "file", "taskId": pads, "listId": self.purch, "category": "Automotive"},
                        {"op": "merge", "keepTaskId": pads, "dropTaskId": other}], snap)
        self.assertEqual([], r.skipped)

    def test_a_failed_write_is_reported_and_the_rest_still_run(self):
        a = self.g.add_task(self.purch, "A")
        b = self.g.add_task(self.purch, "B")
        snap = self.baseline()
        self.g.fail_patch_for.add(a)
        r = self.apply([{"op": "file", "taskId": a, "listId": self.purch},
                        {"op": "file", "taskId": b, "listId": self.purch}], snap)
        self.assertEqual(1, len(r.skipped))
        self.assertIn("Google refused", r.skipped[0])
        self.assertEqual(1, r.counts["filed"])


# ---------------------------------------------------------------------------------------------
# apply: the hands-off check
# ---------------------------------------------------------------------------------------------

class HandsOffTests(Base):
    def filed_pads(self):
        """Job files "Brake pads" with a category and a link; returns its id."""
        pads = self.g.add_task(self.purch, "Brake pads")
        snap = self.baseline()
        self.apply([{"op": "file", "taskId": pads, "listId": self.purch, "category": "Hardware",
                     "link": {"type": "list", "listId": self.car}}], snap)
        return pads

    def next_night(self):
        snap = self.snapshot(now=datetime(2026, 12, 17, 2, 0, tzinfo=timezone.utc))
        return snap

    def test_untouched_items_are_not_flagged(self):
        pads = self.filed_pads()
        doc = self.next_night()
        self.assertEqual([], doc["handsOff"]["flagged"])
        self.assertIn(pads, lt.State.load(self.paths.state).remembered)

    def test_a_changed_category_is_flagged_and_forgotten(self):
        pads = self.filed_pads()
        notes = self.g.tasks[self.purch][pads]["notes"].replace("Hardware", "Tools")
        self.g.patch_task(self.purch, pads, {"notes": notes})
        doc = self.next_night()
        self.assertEqual(["Brake pads"], [f["title"] for f in doc["handsOff"]["flagged"]])
        self.assertIn("||MANUAL:1||", self.g.tasks[self.purch][pads]["notes"])
        self.assertIn("||CAT:Tools||", self.g.tasks[self.purch][pads]["notes"])  # everything else kept
        self.assertNotIn(pads, lt.State.load(self.paths.state).remembered)
        self.assertEqual([], doc["candidates"])  # and it is now off limits

    def test_a_changed_link_is_flagged(self):
        pads = self.filed_pads()
        other = self.g.add_task(self.inbox, "Different project")
        notes = self.g.tasks[self.purch][pads]["notes"].replace(
            "||FOR:list:%s:Car repair||" % self.car, "||FOR:list:%s:Inbox||" % self.inbox)
        self.g.patch_task(self.purch, pads, {"notes": notes})
        doc = self.next_night()
        self.assertEqual(1, len(doc["handsOff"]["flagged"]))
        self.assertIn("link", doc["handsOff"]["flagged"][0]["reason"])

    def test_a_renamed_link_title_is_not_a_change(self):
        pads = self.filed_pads()
        notes = self.g.tasks[self.purch][pads]["notes"].replace("Car repair", "Truck repair")
        self.g.patch_task(self.purch, pads, {"notes": notes})
        self.assertEqual([], self.next_night()["handsOff"]["flagged"])

    def test_a_category_respelled_only_by_case_is_not_a_change(self):
        pads = self.filed_pads()
        notes = self.g.tasks[self.purch][pads]["notes"].replace("Hardware", "hardware")
        self.g.patch_task(self.purch, pads, {"notes": notes})
        self.assertEqual([], self.next_night()["handsOff"]["flagged"])

    def test_a_different_list_is_flagged(self):
        pads = self.filed_pads()
        state = lt.State.load(self.paths.state)
        state.remembered[pads]["listId"] = self.inbox  # as if the job had left it somewhere else
        state.save()
        doc = self.next_night()
        self.assertEqual(1, len(doc["handsOff"]["flagged"]))
        self.assertIn("list", doc["handsOff"]["flagged"][0]["reason"])

    def test_a_deleted_or_completed_task_is_forgotten_without_a_flag(self):
        pads = self.filed_pads()
        del self.g.tasks[self.purch][pads]
        doc = self.next_night()
        self.assertEqual([], doc["handsOff"]["flagged"])
        self.assertEqual(1, doc["handsOff"]["forgotten"])
        self.assertNotIn(pads, lt.State.load(self.paths.state).remembered)

    def test_a_move_in_googles_own_app_is_caught_by_title(self):
        t = self.g.add_task(self.inbox, "Buy brake cleaner")
        snap = self.baseline()
        self.apply([{"op": "move", "taskId": t, "fromListId": self.inbox, "toListId": self.purch,
                     "title": "Brake cleaner"}], snap)
        lid, moved = self.g.find("Brake cleaner")
        # Graham moves it to Car repair in Google's app: new id, no tags carried over by the job
        back = self.g.add_task(self.car, "Brake cleaner")
        del self.g.tasks[self.purch][moved["id"]]
        doc = self.next_night()
        self.assertEqual(["Brake cleaner"], [f["title"] for f in doc["handsOff"]["flagged"]])
        self.assertIn("||MANUAL:1||", self.g.tasks[self.car][back]["notes"])
        self.assertEqual([], doc["candidates"])

    def test_apply_also_runs_the_check_and_then_skips_the_flagged_task(self):
        pads = self.filed_pads()
        snap = self.next_night()
        notes = self.g.tasks[self.purch][pads]["notes"].replace("Hardware", "Tools")
        self.g.patch_task(self.purch, pads, {"notes": notes})
        r = self.apply([{"op": "merge", "keepTaskId": pads, "dropTaskId": pads}], snap)
        self.assertIn("||MANUAL:1||", self.g.tasks[self.purch][pads]["notes"])
        self.assertTrue(any("Left alone" in line for line in r.notes.splitlines()))


# ---------------------------------------------------------------------------------------------
# apply: the log entry
# ---------------------------------------------------------------------------------------------

class LogTests(Base):
    def test_log_title_and_notes_follow_the_contract(self):
        t = self.g.add_task(self.inbox, "Buy brake cleaner")
        pads = self.g.add_task(self.purch, "Brake pads")
        snap = self.baseline()
        r = self.apply([{"op": "move", "taskId": t, "fromListId": self.inbox, "toListId": self.purch,
                         "title": "Brake cleaner", "category": "Automotive"},
                        {"op": "file", "taskId": pads, "listId": self.purch, "category": "Automotive",
                         "link": {"type": "list", "listId": self.car}}], snap)
        self.assertEqual("Nightly 2026-12-16: filed 2, linked 1, moved 1, merged 0", r.title)
        lid, entry = self.g.find(r.title)
        self.assertEqual(self.log, lid)
        self.assertEqual("completed", entry["status"])
        self.assertIn("completed", entry)
        lines = entry["notes"].splitlines()
        marker = lines.index("--- undo ---")
        self.assertEqual('Moved "Buy brake cleaner" from Inbox to Purchases (now "Brake cleaner")', lines[0])
        self.assertEqual(marker + 2, len(lines))  # exactly one undo line, for the one move
        undo = json.loads(lines[-1])
        self.assertEqual(["op", "taskId", "title", "fromListId", "fromListTitle", "toListId", "toListTitle"],
                         list(undo))
        # the same text is kept on the PC
        text = self.paths.log.read_text(encoding="utf-8")
        self.assertIn(r.title, text)
        self.assertIn(entry["notes"], text)
        # and the run is recorded in the state file
        self.assertEqual(r.title, lt.State.load(self.paths.state).last_summary)

    def test_a_run_with_no_changes_still_writes_nothing_to_file(self):
        snap = self.baseline()
        r = self.apply([], snap)
        self.assertEqual("Nightly 2026-12-16: nothing to file", r.title)
        self.assertIsNotNone(self.g.find(r.title)[1])

    def test_the_log_list_is_created_when_missing(self):
        del self.g.lists[self.log]
        del self.g.tasks[self.log]
        snap = self.baseline()
        r = self.apply([], snap)
        lid, entry = self.g.find(r.title)
        self.assertEqual("Ledger log", self.g.lists[lid]["title"])
        self.assertIn(("insert_list", "Ledger log"), self.g.writes)

    def test_long_notes_are_cut_to_under_8000_with_undo_lines_kept(self):
        human = [f"Moved \"Task number {i} with a longish title to pad the line out\" from Inbox to Garage"
                 for i in range(200)]
        undo = [json.dumps({"op": "move", "taskId": f"id{i}", "title": f"Task {i}"}) for i in range(40)]
        notes = lt.assemble_notes(human, undo)
        self.assertLess(len(notes), lt.LOG_LIMIT)
        lines = notes.splitlines()
        self.assertEqual(undo, lines[lines.index(lt.UNDO_MARKER) + 1:])  # every undo line is there
        before = lines[:lines.index(lt.UNDO_MARKER)]
        self.assertRegex(before[-1], r"^\.\.\. and \d+ more$")
        cut = int(before[-1].split()[2])
        self.assertEqual(len(human), len(before) - 1 + cut)
        self.assertEqual(human[:len(before) - 1], before[:-1])  # the first lines are the ones kept

    def test_notes_that_fit_are_not_touched(self):
        notes = lt.assemble_notes(["one", "two"], ['{"op":"move"}'])
        self.assertEqual('one\ntwo\n--- undo ---\n{"op":"move"}', notes)

    def test_undo_lines_are_cut_only_after_every_human_line_is_gone(self):
        undo = ["x" * 100 for _ in range(100)]  # 10 000 characters on their own
        notes = lt.assemble_notes(["human"] * 5, undo)
        self.assertLess(len(notes), lt.LOG_LIMIT)
        self.assertTrue(notes.startswith("... and 5 more\n--- undo ---"))
        self.assertGreater(len(notes.splitlines()), 50)


# ---------------------------------------------------------------------------------------------
# dry run
# ---------------------------------------------------------------------------------------------

class DryRunTests(Base):
    def test_dry_run_writes_nothing_anywhere(self):
        t = self.g.add_task(self.inbox, "Buy brake cleaner")
        pads = self.g.add_task(self.purch, "Brake pads")
        dup = self.g.add_task(self.purch, "Brake pads too")
        noted = self.g.add_task(self.inbox, "Left alone")
        snap = self.baseline()
        state_before = self.paths.state.read_text(encoding="utf-8")
        snapshot_before = self.paths.last_snapshot.read_text(encoding="utf-8")
        google_before = json.dumps(self.g.tasks, sort_keys=True)
        out = []
        r = lt.apply_plan(self.g, self.paths, {"snapshotTime": snap["snapshotTime"], "actions": [
            {"op": "move", "taskId": t, "fromListId": self.inbox, "toListId": self.purch, "title": "Brake cleaner"},
            {"op": "merge", "keepTaskId": pads, "dropTaskId": dup},
            {"op": "seen", "taskId": noted, "listId": self.inbox}]}, dry_run=True, now=NOW, say=out.append)
        self.assertEqual([], self.g.writes)
        self.assertEqual(google_before, json.dumps(self.g.tasks, sort_keys=True))
        self.assertEqual(state_before, self.paths.state.read_text(encoding="utf-8"))
        self.assertEqual(snapshot_before, self.paths.last_snapshot.read_text(encoding="utf-8"))
        self.assertFalse(self.paths.log.exists())
        self.assertEqual([], r.skipped)
        self.assertEqual(1, r.counts["moved"])
        self.assertTrue(any(line.startswith("[dry-run] would") for line in out))

    def test_dry_run_does_not_write_the_hands_off_flag(self):
        pads = self.g.add_task(self.purch, "Brake pads")
        snap = self.baseline()
        self.apply([{"op": "file", "taskId": pads, "listId": self.purch, "category": "Hardware"}], snap)
        snap2 = self.snapshot(now=datetime(2026, 12, 17, 2, 0, tzinfo=timezone.utc))
        notes = self.g.tasks[self.purch][pads]["notes"].replace("Hardware", "Tools")
        self.g.patch_task(self.purch, pads, {"notes": notes})
        self.g.writes.clear()
        lt.apply_plan(self.g, self.paths, {"snapshotTime": snap2["snapshotTime"], "actions": []},
                      dry_run=True, now=NOW, say=quiet)
        self.assertEqual([], self.g.writes)
        self.assertNotIn("MANUAL", self.g.tasks[self.purch][pads]["notes"])


# ---------------------------------------------------------------------------------------------
# small pieces: sign-in files, status, command line
# ---------------------------------------------------------------------------------------------

class SmallTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.paths = lt.Paths(Path(self.tmp) / "home")

    def test_missing_client_file_says_where_to_put_it(self):
        with self.assertRaises(lt.UsageError) as cm:
            lt.load_client_config(self.paths)
        self.assertIn(str(self.paths.client), str(cm.exception))
        self.assertIn("Desktop app", str(cm.exception))

    def test_a_wrong_client_file_is_explained(self):
        self.paths.dir.mkdir(parents=True)
        self.paths.client.write_text('{"web": {}}', encoding="utf-8")
        with self.assertRaises(lt.UsageError):
            lt.load_client_config(self.paths)

    def test_invalid_grant_means_run_auth_again_with_exit_code_3(self):
        self.paths.dir.mkdir(parents=True)
        self.paths.client.write_text(json.dumps(
            {"installed": {"client_id": "id", "client_secret": "secret"}}), encoding="utf-8")
        self.paths.token.write_text(json.dumps({"refresh_token": "r"}), encoding="utf-8")
        real = lt.http_request

        def refuse(*a, **k):
            raise lt.ApiError(400, "invalid_grant: Token has been expired or revoked.")
        lt.http_request = refuse
        try:
            with self.assertRaises(lt.AuthExpired) as cm:
                lt.refresh_access_token(self.paths)
        finally:
            lt.http_request = real
        self.assertEqual(3, cm.exception.exit_code)
        self.assertIn("auth", str(cm.exception))

    def test_pkce_pair_is_s256(self):
        import base64
        import hashlib
        verifier, challenge = lt._pkce_pair()
        self.assertTrue(43 <= len(verifier) <= 128)
        digest = hashlib.sha256(verifier.encode()).digest()
        self.assertEqual(base64.urlsafe_b64encode(digest).rstrip(b"=").decode(), challenge)

    def test_status_runs_with_nothing_set_up(self):
        out = []
        lt.run_status(self.paths, say=out.append)
        text = "\n".join(out)
        self.assertIn("MISSING", text)
        self.assertIn("snapshot --baseline", text)

    def test_status_shows_the_last_run(self):
        state = lt.State(self.paths.state)
        state.last_run = "2026-12-16T02:00:00+00:00"
        state.last_summary = "Nightly 2026-12-16: nothing to file"
        state.save()
        out = []
        lt.run_status(self.paths, say=out.append)
        self.assertIn("2026-12-16T02:00:00+00:00", "\n".join(out))

    def test_http_errors_print_the_status_and_googles_message(self):
        msg = lt._error_message(b'{"error": {"code": 404, "message": "Task not found"}}')
        self.assertEqual("Task not found", msg)
        self.assertEqual("invalid_grant: Bad", lt._error_message(
            b'{"error": "invalid_grant", "error_description": "Bad"}'))
        self.assertIn("404", str(lt.ApiError(404, "Task not found")))


if __name__ == "__main__":
    unittest.main()
