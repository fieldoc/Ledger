#!/usr/bin/env python3
"""Ledger nightly job: the PC side.

This script does the plain Google Tasks work (sign in, read everything, apply a plan, write a
log). Claude does the judging in between. See README.md and PROMPT.md in this folder.

Standard library only. Commands: auth, snapshot, apply, status.

Exit codes: 0 fine, 1 error (HTTP or other), 2 refused or set up wrong, 3 Google sign-in needs
to be done again (run `auth`), 4 network problem.
"""
from __future__ import annotations

import argparse
import base64
import dataclasses
import hashlib
import http.server
import json
import os
import re
import secrets
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

SCOPE = "https://www.googleapis.com/auth/tasks"
AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
TOKEN_URL = "https://oauth2.googleapis.com/token"
API_BASE = "https://tasks.googleapis.com/tasks/v1"

PURCHASES_TITLE = "Purchases"
LOG_TITLE = "Ledger log"
UNDO_MARKER = "--- undo ---"
LOG_LIMIT = 8000
PURCHASE_KEYS = ("FOR", "CAT", "KIND", "STATE", "QTY", "PROCESSED", "MANUAL")

EXIT_OK, EXIT_FAIL, EXIT_REFUSED, EXIT_AUTH, EXIT_NETWORK = 0, 1, 2, 3, 4


# ---------------------------------------------------------------------------------------------
# Errors
# ---------------------------------------------------------------------------------------------

class LedgerError(Exception):
    exit_code = EXIT_FAIL


class UsageError(LedgerError):
    """Set up wrong, or the script refuses to go on."""
    exit_code = EXIT_REFUSED


class AuthExpired(LedgerError):
    exit_code = EXIT_AUTH


class NetworkError(LedgerError):
    exit_code = EXIT_NETWORK


class ApiError(LedgerError):
    def __init__(self, status: int, message: str):
        super().__init__(f"Google answered HTTP {status}: {message}")
        self.status = status
        self.message = message


class ActionError(Exception):
    """One plan action cannot run. It is reported and skipped; the rest still run."""


# ---------------------------------------------------------------------------------------------
# Files on this PC
# ---------------------------------------------------------------------------------------------

class Paths:
    def __init__(self, home: str | os.PathLike | None = None):
        if home is None:
            env = os.environ.get("LEDGER_NIGHTLY_HOME")
            if env:
                home = env
            else:
                base = os.environ.get("USERPROFILE") or str(Path.home())
                home = Path(base) / ".ledger-nightly"
        self.dir = Path(home)
        self.client = self.dir / "client_secret.json"
        self.token = self.dir / "token.json"
        self.state = self.dir / "state.json"
        self.log = self.dir / "log.txt"
        self.last_snapshot = self.dir / "last_snapshot.json"


def read_json(path: Path):
    # utf-8-sig so a file saved by PowerShell with a byte order mark still reads
    return json.loads(Path(path).read_text(encoding="utf-8-sig"))


def write_json_atomic(path: Path, data) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf-8")
    os.replace(tmp, path)


# ---------------------------------------------------------------------------------------------
# Notes tags: the same ||KEY:value|| scheme as TaskMetadata.kt
# ---------------------------------------------------------------------------------------------

TAG_RE = re.compile(r"\|\|([A-Z]+:[^|]*)\|\|")


@dataclass(frozen=True)
class Link:
    type: str  # "list" or "task"
    list_id: str
    task_id: str | None
    title: str

    def key(self):
        return (self.type, self.list_id, self.task_id or "")

    def to_json(self, with_title: bool = True) -> dict:
        d = {"type": self.type, "listId": self.list_id}
        if self.type == "task":
            d["taskId"] = self.task_id
        if with_title:
            d["title"] = self.title
        return d


@dataclass
class Meta:
    recur: tuple | None = None  # (frequency lower case, interval, anchor or None)
    priority: str = "normal"  # normal, medium, high
    preferred: str | None = None
    link: Link | None = None
    category: str | None = None
    kind: str = "need"  # need or wish
    ordered: bool = False
    quantity: int | None = None
    processed: bool = False
    manual: bool = False
    notes: str | None = None  # free notes, with every known tag taken out


def _int_or_none(text: str) -> int | None:
    return int(text) if re.fullmatch(r"[+-]?\d+", text) else None


def tag_text(text: str) -> str:
    """Free text made safe inside a tag: a pipe would end the tag, so it becomes a space."""
    return text.replace("|", " ")


def decode_notes(raw: str | None) -> Meta:
    meta = Meta()
    if not raw:
        return meta

    def apply(match: re.Match) -> str:
        parts = match.group(1).split(":")
        key = parts[0]
        if key == "RECUR":
            if len(parts) >= 4:
                freq = parts[1].upper()
                interval = _int_or_none(parts[2])
                if freq in ("DAILY", "WEEKLY", "MONTHLY") and interval is not None:
                    meta.recur = (freq.lower(), interval, parts[3] or None)
            return ""
        if key == "PRIORITY":
            value = (parts[1] if len(parts) > 1 else "").upper()
            meta.priority = value.lower() if value in ("HIGH", "MEDIUM", "NORMAL") else "normal"
            return ""
        if key == "PREFERRED":
            meta.preferred = parts[1].lower() if len(parts) > 1 else None
            return ""
        if key in PURCHASE_KEYS:
            value = parts[1].strip().lower() if len(parts) > 1 else None
            if key == "FOR":
                if value == "list" and len(parts) >= 3 and parts[2].strip():
                    meta.link = Link("list", parts[2], None, ":".join(parts[3:]))
                elif value == "task" and len(parts) >= 4 and parts[2].strip() and parts[3].strip():
                    meta.link = Link("task", parts[2], parts[3], ":".join(parts[4:]))
            elif key == "CAT":
                category = ":".join(parts[1:]).strip()
                if category:
                    meta.category = category
            elif key == "KIND":
                if value in ("wish", "need"):
                    meta.kind = value
            elif key == "STATE":
                if value == "ordered":
                    meta.ordered = True
            elif key == "QTY":
                qty = _int_or_none(value) if value is not None else None
                if qty is not None and qty >= 1:
                    meta.quantity = qty
            elif key == "PROCESSED":
                if value == "1":
                    meta.processed = True
            elif key == "MANUAL":
                if value == "1":
                    meta.manual = True
            return ""  # a malformed purchase tag is dropped, as in the app
        return match.group(0)  # unknown tag: stays in the free notes

    clean = TAG_RE.sub(apply, raw).lstrip()
    meta.notes = clean or None
    return meta


def encode_notes(meta: Meta) -> str:
    """Same order as TaskMetadata.encode: RECUR, PRIORITY, PREFERRED, FOR, CAT, KIND, STATE,
    QTY, PROCESSED, MANUAL, then the free notes."""
    out = []
    if meta.recur is not None:
        freq, interval, anchor = meta.recur
        out.append(f"||RECUR:{freq}:{interval}:{anchor or ''}||")
    if meta.priority == "high":
        out.append("||PRIORITY:high||")
    elif meta.priority == "medium":
        out.append("||PRIORITY:medium||")
    if meta.preferred:
        out.append(f"||PREFERRED:{meta.preferred.lower()}||")
    link = meta.link
    if link is not None:
        if link.type == "list":
            out.append(f"||FOR:list:{link.list_id}:{tag_text(link.title)}||")
        else:
            out.append(f"||FOR:task:{link.list_id}:{link.task_id}:{tag_text(link.title)}||")
    category = tag_text(meta.category).strip() if meta.category else ""
    if category:
        out.append(f"||CAT:{category}||")
    if meta.kind == "wish":
        out.append("||KIND:wish||")
    if meta.ordered:
        out.append("||STATE:ordered||")
    if meta.quantity is not None and meta.quantity >= 1:
        out.append(f"||QTY:{meta.quantity}||")
    if meta.processed:
        out.append("||PROCESSED:1||")
    if meta.manual:
        out.append("||MANUAL:1||")
    if meta.notes:
        out.append(meta.notes)
    return "".join(out)


def purchase_tags_only(meta: Meta) -> str:
    """Just the purchase tags of [meta], for the log line when a move strips them."""
    return encode_notes(dataclasses.replace(
        meta, recur=None, priority="normal", preferred=None, notes=None, manual=False))


def strip_purchase_fields(meta: Meta) -> Meta:
    """Removes FOR, CAT, KIND, STATE, QTY and PROCESSED and keeps everything else."""
    return dataclasses.replace(
        meta, link=None, category=None, kind="need", ordered=False, quantity=None, processed=False)


def norm(text: str | None) -> str:
    """Compare ignoring case and spaces, as the app does for categories."""
    return re.sub(r"\s+", "", text or "").lower()


def tags_json(meta: Meta) -> dict:
    return {
        "category": meta.category,
        "link": meta.link.to_json() if meta.link else None,
        "kind": meta.kind,
        "ordered": meta.ordered,
        "quantity": meta.quantity,
        "processed": meta.processed,
        "manual": meta.manual,
        "priority": meta.priority,
    }


# ---------------------------------------------------------------------------------------------
# Talking to Google
# ---------------------------------------------------------------------------------------------

def _error_message(raw: bytes) -> str:
    text = raw.decode("utf-8", "replace").strip()
    try:
        data = json.loads(text)
    except ValueError:
        return text[:300] or "(no message)"
    err = data.get("error") if isinstance(data, dict) else None
    if isinstance(err, dict):
        return str(err.get("message") or err)[:300]
    if isinstance(err, str):
        desc = data.get("error_description")
        return f"{err}: {desc}" if desc else err
    return text[:300]


def http_request(method: str, url: str, *, headers: dict | None = None, form: dict | None = None,
                 body: dict | None = None, sleep=time.sleep, timeout: int = 30):
    """One HTTP call with one retry on 429 or a 5xx. Returns parsed JSON, or None for no body."""
    data = None
    hdrs = dict(headers or {})
    if form is not None:
        data = urllib.parse.urlencode(form).encode("ascii")
        hdrs["Content-Type"] = "application/x-www-form-urlencoded"
    elif body is not None:
        data = json.dumps(body).encode("utf-8")
        hdrs["Content-Type"] = "application/json"
    elif method in ("POST", "PATCH", "PUT"):
        data = b""
        hdrs["Content-Length"] = "0"
    for attempt in (1, 2):
        req = urllib.request.Request(url, data=data, headers=hdrs, method=method)
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                raw = resp.read()
            return json.loads(raw) if raw.strip() else None
        except urllib.error.HTTPError as e:
            raw = e.read()
            if attempt == 1 and (e.code == 429 or e.code >= 500):
                sleep(3)
                continue
            raise ApiError(e.code, _error_message(raw)) from None
        except (urllib.error.URLError, TimeoutError, ConnectionError, OSError) as e:
            if attempt == 1:
                sleep(3)
                continue
            reason = getattr(e, "reason", e)
            raise NetworkError(f"Could not reach Google ({reason}). Check the internet "
                               f"connection and try again.") from None
    raise NetworkError("Could not reach Google.")  # not reached


class GoogleTasksClient:
    """The only place that talks to the Google Tasks API. Tests swap in an in-memory fake."""

    def __init__(self, access_token: str):
        self._headers = {"Authorization": f"Bearer {access_token}", "Accept": "application/json"}

    def _call(self, method: str, path: str, params: dict | None = None, body: dict | None = None):
        url = API_BASE + path
        if params:
            url += "?" + urllib.parse.urlencode(params)
        return http_request(method, url, headers=self._headers, body=body)

    @staticmethod
    def _q(value: str) -> str:
        return urllib.parse.quote(value, safe="")

    def list_task_lists(self) -> list[dict]:
        out, token = [], None
        while True:
            params = {"maxResults": 100}
            if token:
                params["pageToken"] = token
            page = self._call("GET", "/users/@me/lists", params) or {}
            out.extend(page.get("items", []))
            token = page.get("nextPageToken")
            if not token:
                return out

    def list_tasks(self, list_id: str) -> list[dict]:
        out, token = [], None
        while True:
            params = {"maxResults": 100, "showCompleted": "false", "showHidden": "false"}
            if token:
                params["pageToken"] = token
            page = self._call("GET", f"/lists/{self._q(list_id)}/tasks", params) or {}
            out.extend(page.get("items", []))
            token = page.get("nextPageToken")
            if not token:
                return out

    def patch_task(self, list_id: str, task_id: str, body: dict) -> dict:
        return self._call("PATCH", f"/lists/{self._q(list_id)}/tasks/{self._q(task_id)}", body=body)

    def move_task(self, list_id: str, task_id: str, dest_list_id: str) -> dict:
        return self._call("POST", f"/lists/{self._q(list_id)}/tasks/{self._q(task_id)}/move",
                          {"destinationTasklist": dest_list_id})

    def delete_task(self, list_id: str, task_id: str) -> None:
        self._call("DELETE", f"/lists/{self._q(list_id)}/tasks/{self._q(task_id)}")

    def insert_task(self, list_id: str, body: dict) -> dict:
        return self._call("POST", f"/lists/{self._q(list_id)}/tasks", body=body)

    def insert_list(self, title: str) -> dict:
        return self._call("POST", "/users/@me/lists", body={"title": title})


# ---------------------------------------------------------------------------------------------
# Google sign-in
# ---------------------------------------------------------------------------------------------

def load_client_config(paths: Paths) -> dict:
    if not paths.client.exists():
        raise UsageError(
            "The Google sign-in client file is missing.\n"
            f"Put the JSON file you downloaded from Google Cloud Console (a \"Desktop app\" "
            f"OAuth client) at:\n  {paths.client}\n"
            "Steps are in tools/nightly/README.md.")
    try:
        cfg = read_json(paths.client)
        installed = cfg["installed"]
        installed["client_id"], installed["client_secret"]
    except (ValueError, KeyError, TypeError):
        raise UsageError(
            f"{paths.client} is not the JSON Google gives for a \"Desktop app\" client "
            "(it should have an \"installed\" section with client_id and client_secret). "
            "Download it again from Google Cloud Console.") from None
    return installed


def _pkce_pair() -> tuple[str, str]:
    verifier = secrets.token_urlsafe(64)
    digest = hashlib.sha256(verifier.encode("ascii")).digest()
    return verifier, base64.urlsafe_b64encode(digest).rstrip(b"=").decode("ascii")


def run_auth(paths: Paths, say=print, open_browser=webbrowser.open, timeout_s: int = 300) -> None:
    cfg = load_client_config(paths)
    verifier, challenge = _pkce_pair()
    state = secrets.token_urlsafe(16)
    result: dict = {}

    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            q = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            if "code" in q or "error" in q:
                if q.get("state", [None])[0] != state:
                    result["error"] = "The sign-in answer did not match this request."
                elif "error" in q:
                    result["error"] = q["error"][0]
                else:
                    result["code"] = q["code"][0]
                text = "Signed in. You can close this tab and go back to the terminal."
                if "error" in result:
                    text = "Sign-in did not finish. Go back to the terminal."
                self.send_response(200)
                self.send_header("Content-Type", "text/plain; charset=utf-8")
                self.end_headers()
                self.wfile.write(text.encode("utf-8"))
            else:
                self.send_response(404)
                self.end_headers()

        def log_message(self, *args):
            pass

    server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
    server.timeout = 2
    port = server.server_address[1]
    redirect = f"http://127.0.0.1:{port}"
    url = AUTH_URL + "?" + urllib.parse.urlencode({
        "client_id": cfg["client_id"],
        "redirect_uri": redirect,
        "response_type": "code",
        "scope": SCOPE,
        "code_challenge": challenge,
        "code_challenge_method": "S256",
        "access_type": "offline",
        "prompt": "consent",
        "state": state,
    })
    say("Opening your browser to sign in to Google. If it does not open, paste this address "
        "into a browser:\n" + url)
    try:
        open_browser(url)
    except Exception:
        pass
    deadline = time.time() + timeout_s
    try:
        while not result and time.time() < deadline:
            server.handle_request()
    finally:
        server.server_close()
    if "error" in result:
        raise UsageError(f"Google sign-in failed: {result['error']}")
    if "code" not in result:
        raise UsageError("Gave up waiting for the Google sign-in. Run auth again.")

    tok = http_request("POST", cfg.get("token_uri") or TOKEN_URL, form={
        "code": result["code"],
        "client_id": cfg["client_id"],
        "client_secret": cfg["client_secret"],
        "redirect_uri": redirect,
        "grant_type": "authorization_code",
        "code_verifier": verifier,
    })
    if not tok or not tok.get("refresh_token"):
        raise UsageError("Google did not hand back a refresh token. Remove the app's access at "
                         "myaccount.google.com/permissions and run auth again.")
    write_json_atomic(paths.token, {
        "refresh_token": tok["refresh_token"],
        "scope": tok.get("scope", SCOPE),
        "saved": datetime.now(timezone.utc).isoformat(timespec="seconds"),
    })
    say(f"Signed in. The refresh token is saved at {paths.token}")


def refresh_access_token(paths: Paths) -> str:
    cfg = load_client_config(paths)
    if not paths.token.exists():
        raise AuthExpired("There is no saved Google sign-in. Run: python tools/nightly/"
                          "ledger_tasks.py auth")
    try:
        refresh = read_json(paths.token)["refresh_token"]
    except (ValueError, KeyError, TypeError):
        raise AuthExpired(f"{paths.token} is not readable. Run auth again.") from None
    try:
        tok = http_request("POST", TOKEN_URL, form={
            "client_id": cfg["client_id"],
            "client_secret": cfg["client_secret"],
            "refresh_token": refresh,
            "grant_type": "refresh_token",
        })
    except ApiError as e:
        if e.status in (400, 401) and "invalid_grant" in e.message:
            raise AuthExpired("Google no longer accepts the saved sign-in (invalid_grant). "
                              "Run auth again: python tools/nightly/ledger_tasks.py auth") from None
        raise
    return tok["access_token"]


def make_client(paths: Paths) -> GoogleTasksClient:
    return GoogleTasksClient(refresh_access_token(paths))


# ---------------------------------------------------------------------------------------------
# Local state
# ---------------------------------------------------------------------------------------------

class State:
    """seen: ids of ordinary tasks already looked at. remembered: for each task the job changed
    or filed, what it last set (listId, category, link, title)."""

    def __init__(self, path: Path):
        self.path = path
        self.exists = False
        self.seen: set[str] = set()
        self.remembered: dict[str, dict] = {}
        self.last_run: str | None = None
        self.last_summary: str | None = None
        self.baseline_at: str | None = None

    @classmethod
    def load(cls, path: Path) -> "State":
        s = cls(path)
        if path.exists():
            try:
                data = read_json(path)
            except (OSError, ValueError) as e:
                raise UsageError(f"Could not read the state file {path}: {e}") from None
            s.exists = True
            s.seen = set(data.get("seen", []))
            s.remembered = dict(data.get("remembered", {}))
            s.last_run = data.get("lastRun")
            s.last_summary = data.get("lastSummary")
            s.baseline_at = data.get("baselineAt")
        return s

    def save(self) -> None:
        write_json_atomic(self.path, {
            "version": 1,
            "seen": sorted(self.seen),
            "remembered": self.remembered,
            "lastRun": self.last_run,
            "lastSummary": self.last_summary,
            "baselineAt": self.baseline_at,
        })
        self.exists = True


def make_record(task: "Task", now: datetime) -> dict:
    m = task.meta
    return {
        "listId": task.list_id,
        "category": m.category,
        "link": m.link.to_json(with_title=False) if m.link else None,
        "title": task.title,
        "at": now.isoformat(timespec="seconds"),
    }


# ---------------------------------------------------------------------------------------------
# What is in Google Tasks right now
# ---------------------------------------------------------------------------------------------

@dataclass
class Task:
    list_id: str
    id: str
    title: str
    parent: str | None
    raw_notes: str
    updated: str
    meta: Meta


class World:
    def __init__(self, lists: list[dict]):
        self.lists = lists
        self.tasks: list[Task] = []
        self.by_id: dict[str, Task] = {}
        self.log_id = next((l["id"] for l in lists if _title_is(l, LOG_TITLE)), None)
        self.purchases_id = next((l["id"] for l in lists if _title_is(l, PURCHASES_TITLE)), None)

    def visible_lists(self) -> list[dict]:
        return [l for l in self.lists if l["id"] != self.log_id]

    def list_by_id(self, list_id) -> dict | None:
        return next((l for l in self.lists if l["id"] == list_id), None)

    def list_title(self, list_id) -> str:
        lst = self.list_by_id(list_id)
        return lst["title"] if lst else "(unknown list)"

    def add(self, task: Task) -> None:
        self.tasks.append(task)
        self.by_id[task.id] = task

    def remove(self, task: Task) -> None:
        self.tasks = [t for t in self.tasks if t is not task]
        self.by_id.pop(task.id, None)

    def children_of(self, task_id: str) -> list[Task]:
        return [t for t in self.tasks if t.parent == task_id]

    def categories(self) -> list[str]:
        """Category spellings in use on open purchases, as first spelled."""
        seen: dict[str, str] = {}
        for t in self.tasks:
            if t.list_id == self.purchases_id and t.meta.category:
                seen.setdefault(norm(t.meta.category), t.meta.category)
        return list(seen.values())


def _title_is(lst: dict, title: str) -> bool:
    return (lst.get("title") or "").strip().lower() == title.lower()


def task_from_api(list_id: str, raw: dict) -> Task:
    notes = raw.get("notes") or ""
    return Task(list_id=list_id, id=raw["id"], title=raw.get("title") or "",
                parent=raw.get("parent"), raw_notes=notes, updated=raw.get("updated") or "",
                meta=decode_notes(notes))


def load_world(client) -> World:
    world = World(client.list_task_lists())
    for lst in world.visible_lists():  # the Ledger log list is never read
        for raw in client.list_tasks(lst["id"]):
            if raw.get("status") == "completed" or raw.get("deleted") or raw.get("hidden"):
                continue
            world.add(task_from_api(lst["id"], raw))
    return world


def task_json(world: World, t: Task) -> dict:
    return {
        "listId": t.list_id,
        "listTitle": world.list_title(t.list_id),
        "id": t.id,
        "title": t.title,
        "parent": t.parent,
        "notes": t.meta.notes or "",
        "tags": tags_json(t.meta),
        "updated": t.updated,
    }


# ---------------------------------------------------------------------------------------------
# Writes to one task, shared by the hands-off check and the plan actions
# ---------------------------------------------------------------------------------------------

def write_task(client, world: World, task: Task, *, meta: Meta | None = None,
               title: str | None = None, dry_run: bool = False) -> None:
    """Patches only notes and/or title, then updates [task] in memory."""
    body: dict = {}
    new_meta = meta if meta is not None else task.meta
    if meta is not None:
        notes = encode_notes(meta)
        body["notes"] = notes if notes else None  # null clears the field in Google's patch
    if title is not None:
        body["title"] = title
    if not body:
        return
    updated = task.updated
    if not dry_run:
        resp = client.patch_task(task.list_id, task.id, body)
        updated = resp.get("updated") or updated
    if "notes" in body:
        task.raw_notes = body["notes"] or ""
        task.meta = decode_notes(task.raw_notes)
    else:
        task.meta = new_meta
    if title is not None:
        task.title = title
    task.updated = updated


# ---------------------------------------------------------------------------------------------
# Hands-off check
# ---------------------------------------------------------------------------------------------

def _difference(task: Task, rec: dict) -> str | None:
    if task.list_id != rec.get("listId"):
        return "it is in a different list than the job left it"
    if norm(task.meta.category) != norm(rec.get("category")):
        return (f"its category changed from {rec.get('category') or 'none'} to "
                f"{task.meta.category or 'none'}")
    now_key = task.meta.link.key() if task.meta.link else None
    rec_link = rec.get("link")
    old_key = (rec_link["type"], rec_link["listId"], rec_link.get("taskId") or "") if rec_link else None
    if now_key != old_key:
        return "its link changed"
    return None


def hands_off_check(client, world: World, state: State, now: datetime, dry_run: bool = False,
                    say=print) -> dict:
    """Marks MANUAL on remembered tasks that someone changed in Google's own Tasks app, and
    forgets remembered tasks that are gone or completed. Returns what it did."""
    flagged: list[dict] = []
    forgotten: list[str] = []

    def flag(task: Task, reason: str) -> None:
        meta = dataclasses.replace(task.meta, manual=True)
        write_task(client, world, task, meta=meta, dry_run=dry_run)
        flagged.append({"taskId": task.id, "title": task.title, "reason": reason})
        say(f"Hands off: \"{task.title}\" ({reason}); marked as set by hand.")

    for tid, rec in list(state.remembered.items()):
        task = world.by_id.get(tid)
        if task is not None:
            reason = _difference(task, rec)
            if reason:
                if not task.meta.manual:
                    flag(task, reason)
                del state.remembered[tid]
            continue
        # Gone or completed: forget it. But a move made in Google's own Tasks app gives the
        # task a new id, so look for a never-seen task with the same title in another list.
        del state.remembered[tid]
        forgotten.append(tid)
        wanted = norm(rec.get("title"))
        twins = [t for t in world.tasks
                 if wanted and norm(t.title) == wanted and t.id not in state.seen
                 and t.id not in state.remembered and t.list_id != rec.get("listId")
                 and not t.meta.manual]
        if len(twins) == 1:
            flag(twins[0], "it looks like it was moved in Google's Tasks app")
            state.seen.add(twins[0].id)
    return {"flagged": flagged, "forgotten": forgotten}


# ---------------------------------------------------------------------------------------------
# snapshot
# ---------------------------------------------------------------------------------------------

def build_candidates(world: World, state: State) -> list[dict]:
    out = []
    for t in world.tasks:
        if t.meta.manual:
            continue
        if t.list_id == world.purchases_id:
            if t.meta.processed:
                continue
            kind = "purchase"
        else:
            if t.id in state.seen:
                continue
            kind = "ordinary"
        out.append({
            "taskId": t.id, "listId": t.list_id, "listTitle": world.list_title(t.list_id),
            "type": kind, "title": t.title, "notes": t.meta.notes or "",
            "tags": tags_json(t.meta),
        })
    return out


def run_snapshot(client, paths: Paths, *, baseline: bool = False, now: datetime | None = None,
                 say=lambda s: print(s, file=sys.stderr)) -> dict:
    now = now or datetime.now().astimezone()
    state = State.load(paths.state)
    if not state.exists and not baseline:
        raise UsageError(
            "There is no state file yet, so the job does not know which tasks are old.\n"
            "Run once with --baseline: it notes every task that exists now as already seen "
            "(so the first night does not file years of old tasks) and changes nothing in "
            "Google.\n  python tools/nightly/ledger_tasks.py snapshot --baseline")
    world = load_world(client)
    ho = hands_off_check(client, world, state, now, say=say)
    if baseline:
        for t in world.tasks:
            if t.list_id != world.purchases_id:
                state.seen.add(t.id)
        state.baseline_at = now.isoformat(timespec="seconds")
    candidates = build_candidates(world, state)
    doc = {
        "snapshotTime": now.isoformat(timespec="seconds"),
        "purchasesListId": world.purchases_id,
        "lists": [{"id": l["id"], "title": l["title"], "isPurchases": l["id"] == world.purchases_id}
                  for l in world.visible_lists()],
        "existingCategories": world.categories(),
        "handsOff": {"flagged": ho["flagged"], "forgotten": len(ho["forgotten"])},
        "tasks": [task_json(world, t) for t in world.tasks],
        "candidates": candidates,
    }
    state.save()
    write_json_atomic(paths.last_snapshot, doc)
    return doc


# ---------------------------------------------------------------------------------------------
# Log entry
# ---------------------------------------------------------------------------------------------

def log_title(date_text: str, counts: dict) -> str:
    if not any(counts.values()):
        return f"Nightly {date_text}: nothing to file"
    return (f"Nightly {date_text}: filed {counts['filed']}, linked {counts['linked']}, "
            f"moved {counts['moved']}, merged {counts['merged']}")


def assemble_notes(human: list[str], undo: list[str], limit: int = LOG_LIMIT) -> str:
    """Human lines, then the undo marker, then one JSON line per move. Under [limit] characters:
    human lines are cut first, from the end, with a final "... and N more" line."""
    def build(h: list[str], more: int, u: list[str]) -> str:
        lines = list(h)
        if more:
            lines.append(f"... and {more} more")
        lines.append(UNDO_MARKER)
        lines.extend(u)
        return "\n".join(lines)

    full = build(human, 0, undo)
    if len(full) < limit:
        return full
    for keep in range(len(human) - 1, -1, -1):
        cand = build(human[:keep], len(human) - keep, undo)
        if len(cand) < limit:
            return cand
    for n in range(len(undo) - 1, -1, -1):  # last resort: only now are undo lines cut
        cand = build([], len(human), undo[:n])
        if len(cand) < limit:
            return cand
    return build([], len(human), [])


# ---------------------------------------------------------------------------------------------
# apply
# ---------------------------------------------------------------------------------------------

@dataclass
class ApplyResult:
    title: str
    notes: str
    counts: dict
    skipped: list[str]
    dry_run: bool


class Applier:
    def __init__(self, client, world: World, state: State, snapshot: dict, now: datetime,
                 dry_run: bool, say):
        self.client, self.world, self.state = client, world, state
        self.now, self.dry, self.say = now, dry_run, say
        self.expected = {t["id"]: t["updated"] for t in snapshot.get("tasks", [])}
        self.categories = world.categories()
        self.counts = {"filed": 0, "linked": 0, "moved": 0, "merged": 0}
        self.human: list[str] = []
        self.undo: list[str] = []
        self.skipped: list[str] = []
        self.covered: set[str] = set()
        self.aborted: str | None = None

    # -- helpers ---------------------------------------------------------------------------

    def note(self, line: str) -> None:
        self.human.append(line)
        self.say(("[dry-run] would: " if self.dry else "Done: ") + line)

    def check(self, task_id, list_id=None) -> Task:
        """The rules every touched task must pass before any write."""
        if not isinstance(task_id, str) or not task_id:
            raise ActionError("it has no task id")
        w = self.world
        if list_id is not None and list_id == w.log_id:
            raise ActionError("that task is in the Ledger log list, which the job never touches")
        task = w.by_id.get(task_id)
        if task is None or (list_id is not None and task.list_id != list_id):
            raise ActionError(f"task {task_id} is not an open task there (it may be completed, "
                              "moved or deleted)")
        if task.meta.manual:
            raise ActionError(f"\"{task.title}\" was set by hand (MANUAL), so the job leaves it alone")
        was = self.expected.get(task_id)
        if was is None:
            raise ActionError(f"\"{task.title}\" was not in the snapshot")
        if was != task.updated:
            raise ActionError(f"\"{task.title}\" changed since the snapshot")
        return task

    def canon_category(self, value) -> str | None:
        if value is None:
            return None
        if not isinstance(value, str):
            raise ActionError("category must be text")
        text = tag_text(value).strip()
        if not text:
            return None
        for known in self.categories:
            if norm(known) == norm(text):
                return known
        self.categories.append(text)
        return text

    def resolve_link(self, spec) -> Link:
        if not isinstance(spec, dict):
            raise ActionError("link must be an object")
        w = self.world
        list_id = spec.get("listId")
        lst = w.list_by_id(list_id)
        if lst is None or list_id == w.log_id:
            raise ActionError(f"link list {list_id} does not exist")
        if list_id == w.purchases_id:
            raise ActionError("a purchase cannot be linked to the Purchases list itself")
        if spec.get("type") == "list":
            return Link("list", list_id, None, lst["title"])
        if spec.get("type") == "task":
            target = w.by_id.get(spec.get("taskId"))
            if target is None or target.list_id != list_id:
                raise ActionError(f"link task {spec.get('taskId')} is not an open task in "
                                  f"{lst['title']}")
            return Link("task", list_id, target.id, target.title)
        raise ActionError("link type must be \"list\" or \"task\"")

    def link_label(self, link: Link) -> str:
        if link.type == "list":
            return link.title
        return f"{link.title} ({self.world.list_title(link.list_id)})"

    def stamp(self, task: Task) -> None:
        """Our own write is not "changed since the snapshot"."""
        self.expected[task.id] = task.updated

    def remember(self, task: Task) -> None:
        self.state.remembered[task.id] = make_record(task, self.now)

    # -- the four operations -----------------------------------------------------------------

    def op_file(self, a: dict) -> None:
        w = self.world
        self.covered.add(str(a.get("taskId")))
        task = self.check(a.get("taskId"), a.get("listId"))
        if task.list_id != w.purchases_id:
            raise ActionError(f"\"{task.title}\" is not in the Purchases list; use move")
        if task.meta.processed:
            raise ActionError(f"\"{task.title}\" is already processed")
        meta = dataclasses.replace(task.meta)
        category = self.canon_category(a.get("category"))
        link = self.resolve_link(a["link"]) if a.get("link") else None
        kind = a.get("kind")
        if kind not in (None, "need", "wish"):
            raise ActionError("kind must be \"need\" or \"wish\"")
        if category:
            meta.category = category
        if link:
            meta.link = link
        if kind:
            meta.kind = kind
        meta.processed = True
        write_task(self.client, w, task, meta=meta, dry_run=self.dry)
        self.stamp(task)
        self.remember(task)
        self.counts["filed"] += 1
        if link:
            self.counts["linked"] += 1
        line = f"Filed \"{task.title}\""
        if meta.category:
            line += f" under {meta.category}"
        if meta.link:
            line += f" for {self.link_label(meta.link)}"
        if meta.kind == "wish":
            line += " (wish)"
        self.note(line)

    def op_move(self, a: dict) -> None:
        w = self.world
        self.covered.add(str(a.get("taskId")))
        task = self.check(a.get("taskId"), a.get("fromListId"))
        to_id = a.get("toListId")
        to_list = w.list_by_id(to_id)
        if to_list is None or to_id == w.log_id:
            raise ActionError(f"destination list {to_id} does not exist")
        if to_id == task.list_id:
            raise ActionError("it is already in that list")
        if task.parent:
            raise ActionError(f"\"{task.title}\" is a subtask; the job does not move subtasks")
        if w.children_of(task.id):
            raise ActionError(f"\"{task.title}\" has subtasks; the job does not move those")
        new_title = a.get("title")
        if new_title is not None:
            if not isinstance(new_title, str) or not new_title.strip():
                raise ActionError("title must be text")
            new_title = new_title.strip()
        into_purchases = to_id == w.purchases_id
        from_purchases = task.list_id == w.purchases_id
        meta = dataclasses.replace(task.meta)
        removed = ""
        link = None
        if into_purchases:
            category = self.canon_category(a.get("category"))
            link = self.resolve_link(a["link"]) if a.get("link") else None
            if category:
                meta.category = category
            if link:
                meta.link = link
            meta.processed = True
        elif from_purchases:
            removed = purchase_tags_only(meta)
            meta = strip_purchase_fields(meta)
        from_id, from_title = task.list_id, w.list_title(task.list_id)
        old_title = task.title

        # The move itself. After it the task has a new id.
        if self.dry:
            moved_id, updated = task.id, task.updated
        else:
            resp = self.client.move_task(from_id, task.id, to_id)
            moved_id, updated = resp["id"], resp.get("updated") or task.updated
        w.remove(task)
        task.list_id, task.id, task.updated, task.parent = to_id, moved_id, updated, None
        w.add(task)
        self.stamp(task)
        self.counts["moved"] += 1
        if not into_purchases:
            self.state.seen.add(moved_id)
        title_after = new_title if (new_title and new_title != old_title) else old_title
        line = f"Moved \"{old_title}\" from {from_title} to {to_list['title']}"
        if title_after != old_title:
            line += f" (now \"{title_after}\")"
        if removed:
            line += f" (purchase tags removed: {removed})"
        self.undo.append(json.dumps({
            "op": "move", "taskId": moved_id, "title": title_after,
            "fromListId": from_id, "fromListTitle": from_title,
            "toListId": to_id, "toListTitle": to_list["title"],
        }, ensure_ascii=False, separators=(",", ":")))
        self.remember(task)  # remembered with the new id, in the new list
        self.note(line)
        if into_purchases:
            self.counts["filed"] += 1
            if link:
                self.counts["linked"] += 1
        # Then the notes and title. If this fails the move still stands and is logged.
        meta_changed = encode_notes(meta) != encode_notes(task.meta)
        try:
            write_task(self.client, w, task, meta=meta if meta_changed else None,
                       title=title_after if title_after != old_title else None, dry_run=self.dry)
        except (ApiError, NetworkError) as e:
            self.skipped.append(f"move of \"{old_title}\" went through, but updating its notes "
                                f"or title failed: {e}")
            return
        self.stamp(task)
        self.remember(task)

    def op_merge(self, a: dict) -> None:
        w = self.world
        keep_id, drop_id = a.get("keepTaskId"), a.get("dropTaskId")
        self.covered.update([str(keep_id), str(drop_id)])
        if keep_id == drop_id:
            raise ActionError("keepTaskId and dropTaskId are the same task")
        keep, drop = self.check(keep_id), self.check(drop_id)
        for t in (keep, drop):
            if t.list_id != w.purchases_id:
                raise ActionError(f"\"{t.title}\" is not in the Purchases list")
            if t.meta.ordered:
                raise ActionError(f"\"{t.title}\" is already ordered, so it is not merged")
        qty = (keep.meta.quantity or 1) + (drop.meta.quantity or 1)
        meta = dataclasses.replace(keep.meta, quantity=qty)
        keep_free, drop_free = (keep.meta.notes or "").strip(), (drop.meta.notes or "").strip()
        if drop_free and drop_free != keep_free:
            meta.notes = f"{keep_free}\n{drop_free}" if keep_free else drop_free
        write_task(self.client, w, keep, meta=meta, dry_run=self.dry)  # keeper first, so a
        self.stamp(keep)                                              # failure loses nothing
        if not self.dry:
            self.client.delete_task(drop.list_id, drop.id)
        w.remove(drop)
        self.state.remembered.pop(drop.id, None)
        self.state.seen.discard(drop.id)
        self.remember(keep)
        self.counts["merged"] += 1
        line = f"Merged \"{drop.title}\" into \"{keep.title}\" (quantity now {qty}). "
        line += f"Dropped item: \"{drop.title}\", quantity {drop.meta.quantity or 1}"
        if drop.meta.category:
            line += f", category {drop.meta.category}"
        if drop.meta.link:
            line += f", for {self.link_label(drop.meta.link)}"
        if drop_free:
            line += ", notes: " + drop_free.replace("\r", "").replace("\n", " / ")
        self.note(line)

    def op_seen(self, a: dict) -> None:
        self.covered.add(str(a.get("taskId")))
        task = self.check(a.get("taskId"), a.get("listId"))
        if task.list_id == self.world.purchases_id:
            raise ActionError(f"\"{task.title}\" is a purchase, not an ordinary task")
        self.state.seen.add(task.id)
        self.say(f"{'[dry-run] would mark' if self.dry else 'Marked'} \"{task.title}\" as seen.")

    # -- running the plan --------------------------------------------------------------------

    def run(self, actions: list) -> None:
        handlers = {"file": self.op_file, "move": self.op_move, "merge": self.op_merge,
                    "seen": self.op_seen}
        for i, a in enumerate(actions, 1):
            op = a.get("op") if isinstance(a, dict) else None
            label = f"action {i} ({op})"
            if self.aborted:
                self.skipped.append(f"{label}: not tried, {self.aborted}")
                continue
            if op not in handlers:
                self.skipped.append(f"{label}: rejected, unknown op")
                continue
            try:
                handlers[op](a)
            except ActionError as e:
                self.skipped.append(f"{label}: skipped, {e}")
            except ApiError as e:
                self.skipped.append(f"{label}: Google refused it ({e.status}: {e.message})")
            except (NetworkError, AuthExpired) as e:
                self.skipped.append(f"{label}: stopped, {e}")
                self.aborted = "the connection to Google failed earlier"
            except (KeyError, TypeError, AttributeError) as e:
                self.skipped.append(f"{label}: skipped, the action is malformed ({e!r})")
        for line in self.skipped:
            self.say("Skipped: " + line)


def apply_plan(client, paths: Paths, plan, *, dry_run: bool = False, snapshot: dict | None = None,
               now: datetime | None = None, say=print) -> ApplyResult:
    now = now or datetime.now().astimezone()
    state = State.load(paths.state)
    if not state.exists:
        raise UsageError("There is no state file yet. Run snapshot --baseline first.")
    if snapshot is None:
        if not paths.last_snapshot.exists():
            raise UsageError("There is no saved snapshot. Run snapshot first, then judge, then apply.")
        snapshot = read_json(paths.last_snapshot)
    if not isinstance(plan, dict) or not isinstance(plan.get("actions"), list):
        raise UsageError("The plan must be a JSON object with an \"actions\" list.")
    if plan.get("snapshotTime") != snapshot.get("snapshotTime"):
        raise UsageError(
            f"The plan is for the snapshot taken at {plan.get('snapshotTime')}, but the saved "
            f"snapshot is from {snapshot.get('snapshotTime')}. Nothing was changed. Take a new "
            "snapshot and make the plan from that one.")

    world = load_world(client)
    ho = hands_off_check(client, world, state, now, dry_run=dry_run, say=say)
    ap = Applier(client, world, state, snapshot, now, dry_run, say)
    ap.run(plan["actions"])

    # Ordinary candidates no action covered are marked seen, so nothing is redone.
    for c in snapshot.get("candidates", []):
        if c.get("type") == "ordinary" and c["taskId"] not in ap.covered:
            state.seen.add(c["taskId"])

    date_text = now.strftime("%Y-%m-%d")
    human = list(ap.human)
    for f in ho["flagged"]:
        human.append(f"Left alone from now on: \"{f['title']}\" ({f['reason']})")
    for s in ap.skipped:
        human.append("Skipped: " + s)
    title = log_title(date_text, ap.counts)
    notes = assemble_notes(human, ap.undo)
    result = ApplyResult(title, notes, ap.counts, ap.skipped, dry_run)

    if dry_run:
        say(f"[dry-run] Log entry would be:\n{title}\n{notes}\n[dry-run] Nothing was written.")
        return result

    state.last_run = now.isoformat(timespec="seconds")
    state.last_summary = title
    state.save()
    paths.dir.mkdir(parents=True, exist_ok=True)
    with open(paths.log, "a", encoding="utf-8") as f:
        f.write(f"=== {title}\n{notes}\n\n")
    log_id = world.log_id
    if log_id is None:
        log_id = client.insert_list(LOG_TITLE)["id"]
    completed = now.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")
    client.insert_task(log_id, {"title": title, "notes": notes, "status": "completed",
                                "completed": completed})
    say(f"Wrote the log entry: {title}")
    return result


# ---------------------------------------------------------------------------------------------
# status and command line
# ---------------------------------------------------------------------------------------------

def run_status(paths: Paths, say=print) -> None:
    say(f"Folder:        {paths.dir}")
    say(f"Client file:   {'found' if paths.client.exists() else 'MISSING'} ({paths.client.name})")
    say(f"Sign-in token: {'found' if paths.token.exists() else 'MISSING, run auth'} "
        f"({paths.token.name})")
    state = State.load(paths.state)
    if not state.exists:
        say("State file:   none yet. Run snapshot --baseline once.")
        return
    say(f"State file:    found, {len(state.seen)} tasks seen, {len(state.remembered)} remembered")
    say(f"Last baseline: {state.baseline_at or 'never'}")
    say(f"Last run:      {state.last_run or 'never'}")
    if state.last_summary:
        say(f"Last result:   {state.last_summary}")


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(
        prog="ledger_tasks.py",
        description="Ledger nightly job, PC side: reads and edits Google Tasks for the "
                    "purchase list. See tools/nightly/README.md.")
    sub = p.add_subparsers(dest="command", required=True)
    sub.add_parser("auth", help="one-time Google sign-in")
    s = sub.add_parser("snapshot", help="read everything and print one JSON document for Claude")
    s.add_argument("--out", metavar="FILE", help="write the JSON here instead of to the screen")
    s.add_argument("--baseline", action="store_true",
                   help="first night: note every current ordinary task as already seen")
    a = sub.add_parser("apply", help="apply a plan Claude wrote")
    a.add_argument("plan", metavar="PLAN.json")
    a.add_argument("--dry-run", action="store_true", help="show what would happen, write nothing")
    a.add_argument("--snapshot", metavar="FILE",
                   help="snapshot the plan was made from (default: the last one saved)")
    sub.add_parser("status", help="show whether set-up is done and when it last ran")
    return p


def main(argv=None) -> int:
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except (AttributeError, ValueError):
            pass
    args = build_parser().parse_args(argv)
    paths = Paths()
    try:
        if args.command == "status":
            run_status(paths)
        elif args.command == "auth":
            run_auth(paths)
        elif args.command == "snapshot":
            state = State.load(paths.state)
            if not state.exists and not args.baseline:  # refuse before any sign-in or network
                run_snapshot(None, paths, baseline=False)
            doc = run_snapshot(make_client(paths), paths, baseline=args.baseline)
            text = json.dumps(doc, indent=2, ensure_ascii=False)
            if args.out:
                Path(args.out).parent.mkdir(parents=True, exist_ok=True)
                Path(args.out).write_text(text, encoding="utf-8")
                kinds = [c["type"] for c in doc["candidates"]]
                print(f"Snapshot written to {args.out}: {len(doc['tasks'])} open tasks, "
                      f"{len(kinds)} candidates ({kinds.count('purchase')} purchases, "
                      f"{kinds.count('ordinary')} ordinary tasks), "
                      f"{len(doc['handsOff']['flagged'])} marked as set by hand.")
            else:
                print(text)
        elif args.command == "apply":
            try:
                plan = read_json(Path(args.plan))
            except (OSError, ValueError) as e:
                raise UsageError(f"Could not read the plan {args.plan}: {e}") from None
            snap = None
            if args.snapshot:
                try:
                    snap = read_json(Path(args.snapshot))
                except (OSError, ValueError) as e:
                    raise UsageError(f"Could not read the snapshot {args.snapshot}: {e}") from None
            apply_plan(make_client(paths), paths, plan, dry_run=args.dry_run, snapshot=snap)
        return EXIT_OK
    except LedgerError as e:
        print(f"Error: {e}", file=sys.stderr)
        return e.exit_code


if __name__ == "__main__":
    sys.exit(main())
