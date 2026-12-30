"""Anonymous access for a bounded public test of the BoardNote gateway."""
import hashlib
import os
import re
import secrets
import sqlite3
import time
from contextlib import closing
from dataclasses import dataclass

SESSION_TTL = 24 * 60 * 60
INSTALL_ID = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
TOKEN = re.compile(r"[A-Za-z0-9_-]{43}")
INVITE = re.compile(r"[A-Z2-9]{16}")


class TrialDenied(Exception):
    def __init__(self, error):
        super().__init__(error)
        self.error = error


@dataclass(frozen=True)
class PublicTrial:
    until: int
    max_calls: int
    state_path: str
    per_install: int = 6
    invite_hash: str = ""

    @classmethod
    def from_environment(cls):
        until = os.environ.get("NOTE_AI_TRIAL_UNTIL")
        invite_hash = os.environ.get("NOTE_AI_TRIAL_INVITE_SHA256")
        if os.environ.get("NOTE_AI_MODE") == "competition" and (not until or not invite_hash):
            raise ValueError("competition requires an expiry and invite digest")
        if until is None:
            return None
        calls = int(os.environ["NOTE_AI_TRIAL_MAX_CALLS"])
        per_install = int(os.environ.get("NOTE_AI_TRIAL_MAX_PER_INSTALL", "6"))
        if not 1 <= calls <= 1000 or not 1 <= per_install <= 1000 or int(until) <= 0:
            raise ValueError("invalid trial configuration")
        if invite_hash is not None and not re.fullmatch(r"[0-9a-f]{64}", invite_hash):
            raise ValueError("invalid invite digest")
        return cls(int(until), calls, os.environ.get("NOTE_AI_TRIAL_DB", "/tmp/boardnote-trial.sqlite3"),
                   per_install, invite_hash or "")

    def active(self):
        return time.time() < self.until

    def connection(self):
        db = sqlite3.connect(self.state_path, timeout=3)
        try:
            db.execute("""CREATE TABLE IF NOT EXISTS sessions (
                window INTEGER NOT NULL,
                install TEXT NOT NULL,
                token_hash TEXT NOT NULL,
                expires INTEGER NOT NULL,
                PRIMARY KEY (window, install),
                UNIQUE (window, token_hash)
            )""")
            db.execute("""CREATE TABLE IF NOT EXISTS usage (
                window INTEGER NOT NULL,
                scope TEXT NOT NULL,
                used INTEGER NOT NULL,
                PRIMARY KEY (window, scope)
            )""")
            return db
        except Exception:
            db.close()
            raise

    def spend(self, db, scope, limit):
        db.execute("INSERT OR IGNORE INTO usage VALUES (?, ?, 0)", (self.until, scope))
        changed = db.execute("UPDATE usage SET used=used+1 WHERE window=? AND scope=? AND used<?",
                             (self.until, scope, limit)).rowcount
        if changed == 0:
            raise TrialDenied("trial_quota")

    def issue(self, payload):
        if not isinstance(payload, dict) or not {"installId"} <= set(payload) <= {"installId", "inviteCode"}:
            raise ValueError("invalid enrollment")
        install_id = payload["installId"]
        if not isinstance(install_id, str) or not INSTALL_ID.fullmatch(install_id):
            raise ValueError("invalid installation identifier")
        now = int(time.time())
        expires = min(self.until, now + SESSION_TTL)
        if expires <= now:
            raise TrialDenied("trial_closed")
        if self.invite_hash:
            supplied = payload.get("inviteCode")
            code = supplied.strip().replace("-", "").upper() if isinstance(supplied, str) else ""
            if not INVITE.fullmatch(code) or not secrets.compare_digest(digest(code), self.invite_hash):
                raise TrialDenied("invite")
        token = secrets.token_urlsafe(32)
        with closing(self.connection()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            self.spend(db, "session", max(24, self.max_calls * 2))
            db.execute("""INSERT INTO sessions VALUES (?, ?, ?, ?)
                ON CONFLICT(window, install) DO UPDATE SET token_hash=excluded.token_hash, expires=excluded.expires""",
                       (self.until, install_id, digest(self.invite_hash + token), expires))
        return {"token": token, "expiresIn": expires - now}

    def reserve_call(self, authorization):
        if not self.active():
            raise TrialDenied("trial_closed")
        token = authorization.removeprefix("Bearer ") if authorization.startswith("Bearer ") else ""
        if not TOKEN.fullmatch(token):
            raise TrialDenied("token")
        with closing(self.connection()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            if not self.active():
                raise TrialDenied("trial_closed")
            row = db.execute("SELECT install FROM sessions WHERE window=? AND token_hash=? AND expires>?",
                             (self.until, digest(self.invite_hash + token), int(time.time()))).fetchone()
            if row is None:
                raise TrialDenied("token")
            self.spend(db, row[0], self.per_install)
            self.spend(db, "global", self.max_calls)


def digest(token):
    return hashlib.sha256(token.encode("ascii")).hexdigest()
