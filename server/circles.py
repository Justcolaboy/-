"""Opt-in local SQLite learning circles. No default storage location."""
import base64
import hashlib
import json
import os
import secrets
import sqlite3
import time
from urllib.parse import parse_qs
from contextlib import closing

SCHEMA = """
CREATE TABLE IF NOT EXISTS users(id TEXT PRIMARY KEY, token TEXT UNIQUE, name TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS circles(id TEXT PRIMARY KEY, name TEXT NOT NULL, invite TEXT UNIQUE NOT NULL, owner TEXT REFERENCES users(id));
CREATE TABLE IF NOT EXISTS members(circle TEXT REFERENCES circles(id) ON DELETE CASCADE, user TEXT REFERENCES users(id), PRIMARY KEY(circle,user));
CREATE TABLE IF NOT EXISTS posts(id TEXT PRIMARY KEY, circle TEXT REFERENCES circles(id) ON DELETE CASCADE, user TEXT REFERENCES users(id), body TEXT, summary TEXT,
 points TEXT, image BLOB, created INTEGER);
CREATE TABLE IF NOT EXISTS comments(id TEXT PRIMARY KEY, post TEXT REFERENCES posts(id) ON DELETE CASCADE, user TEXT REFERENCES users(id), text TEXT, created INTEGER);
CREATE TABLE IF NOT EXISTS registration_window(id INTEGER PRIMARY KEY, created INTEGER NOT NULL);
"""


def digest(token):
    return hashlib.sha256(token.encode()).hexdigest()


def handle(env, start, reply):
    backend = os.environ.get("BOARDNOTE_CIRCLES_BACKEND", "sqlite")
    if backend != "sqlite":
        return reply(start, "503 Service Unavailable", {"error": "circles_disabled"})
    path = env.get("PATH_INFO", "").strip("/").split("/")
    method = env.get("REQUEST_METHOD", "GET")

    db = None
    def respond(status, obj):
        if db is not None:
            db.commit()
        return reply(start, status, obj)

    location = os.environ.get("BOARDNOTE_CIRCLES_DB", "")
    if not location or not os.path.isabs(location) or not os.path.isdir(os.path.dirname(location)):
        return respond("503 Service Unavailable", {"error": "circles_disabled"})
    try:
        length = int(env.get("CONTENT_LENGTH") or 0)
        if length < 0 or length > 6 * 1024 * 1024:
            return respond("413 Payload Too Large", {"error": "too_large"})
        data = json.loads(env["wsgi.input"].read(length)) if length else {}
        if not isinstance(data, dict):
            raise ValueError()
        with closing(sqlite3.connect(location, timeout=10)) as db, db:
            db.row_factory = sqlite3.Row
            db.execute("PRAGMA foreign_keys=ON")
            db.executescript(SCHEMA)
            if method in ("POST", "DELETE"):
                db.execute("BEGIN IMMEDIATE")
            def token():
                return secrets.token_urlsafe(32)
            def string(value, limit):
                if not isinstance(value, str) or not value.strip() or len(value) > limit:
                    raise ValueError()
                return value.strip()
            if path == ["api", "circles", "session"] and method == "POST":
                now = int(time.time())
                db.execute("DELETE FROM registration_window WHERE created < ?", (now - 3600,))
                if db.execute("SELECT count(*) FROM registration_window").fetchone()[0] >= 100:
                    return respond("429 Too Many Requests", {"error": "limit"})
                if db.execute("SELECT count(*) FROM users").fetchone()[0] >= 10000:
                    return respond("429 Too Many Requests", {"error": "limit"})
                name = string(data.get("nickname"), 40)
                t = token()
                db.execute("INSERT INTO users VALUES(?,?,?)", (token(), digest(t), name))
                db.execute("INSERT INTO registration_window(created) VALUES(?)", (now,))
                return respond("200 OK", {"token": t})
            auth = env.get("HTTP_AUTHORIZATION", "")
            user = db.execute("SELECT id FROM users WHERE token=?", (digest(auth[7:]),)).fetchone() if auth.startswith("Bearer ") else None
            if not user:
                return respond("401 Unauthorized", {"error": "unauthorized"})
            uid = user["id"]
            if path == ["api", "circles"]:
                if method == "POST":
                    if db.execute("SELECT count(*) FROM circles").fetchone()[0] >= 1000:
                        return respond("429 Too Many Requests", {"error": "limit"})
                    if db.execute("SELECT count(*) FROM members WHERE user=?", (uid,)).fetchone()[0] >= 100:
                        return respond("429 Too Many Requests", {"error": "limit"})
                    name = string(data.get("name"), 80)
                    cid, invite = token(), token()
                    db.execute("INSERT INTO circles VALUES(?,?,?,?)", (cid, name, invite, uid))
                    db.execute("INSERT INTO members VALUES(?,?)", (cid, uid))
                    return respond("200 OK", {"id": cid, "name": name, "invite": invite})
                if method == "GET":
                    rows = db.execute("SELECT c.* FROM circles c JOIN members m ON m.circle=c.id WHERE m.user=?", (uid,))
                    return respond("200 OK", {"circles": [{"id": r["id"], "name": r["name"],
                        "invite": r["invite"] if r["owner"] == uid else None} for r in rows]})
            if path == ["api", "circles", "join"] and method == "POST":
                row = db.execute("SELECT * FROM circles WHERE invite=?", (string(data.get("invite"), 100),)).fetchone()
                if not row:
                    return respond("403 Forbidden", {"error": "forbidden"})
                db.execute("INSERT OR IGNORE INTO members VALUES(?,?)", (row["id"], uid))
                return respond("200 OK", {"id": row["id"], "name": row["name"]})
            if len(path) < 4 or path[:2] != ["api", "circles"] or path[3] != "posts":
                return respond("404 Not Found", {"error": "not_found"})
            cid = path[2]
            if not db.execute("SELECT 1 FROM members WHERE circle=? AND user=?", (cid, uid)).fetchone():
                return respond("403 Forbidden", {"error": "forbidden"})
            if len(path) == 4:
                if method == "POST":
                    if set(data) - {"body", "summary", "points", "image"}:
                        raise ValueError()
                    if db.execute("SELECT count(*) FROM posts WHERE circle=?", (cid,)).fetchone()[0] >= 1000:
                        return respond("429 Too Many Requests", {"error": "limit"})
                    body = string(data.get("body"), 100000)
                    summary = data.get("summary") or ""
                    points = data.get("points") or []
                    if not isinstance(summary, str) or len(summary) > 10000 or not isinstance(points, list) or len(points) > 100:
                        raise ValueError()
                    for p in points:
                        if not isinstance(p, dict) or set(p) - {"text", "polygon"}:
                            raise ValueError()
                        string(p.get("text"), 2000)
                        poly = p.get("polygon")
                        if poly is not None and (not isinstance(poly, list) or len(poly) != 4 or any(
                            not isinstance(q, list) or len(q) != 2 or any(type(v) not in (int, float) or not 0 <= v <= 1 for v in q) for q in poly)):
                            raise ValueError()
                    image = base64.b64decode(data["image"], validate=True) if data.get("image") else None
                    if image and (len(image) > 4 * 1024 * 1024 or not image.startswith(b"\xff\xd8\xff")):
                        raise ValueError()
                    pid = token()
                    db.execute("INSERT INTO posts VALUES(?,?,?,?,?,?,?,?)",
                               (pid, cid, uid, body, summary, json.dumps(points), image, int(time.time())))
                    return respond("200 OK", {"id": pid})
                if method == "GET":
                    offset = int(parse_qs(env.get("QUERY_STRING", "")).get("offset", ["0"])[0])
                    if not 0 <= offset <= 1000:
                        raise ValueError()
                    rows = list(db.execute("SELECT p.id,p.body,p.summary,p.points,p.created,p.user,p.image IS NOT NULL AS image,u.name FROM posts p JOIN users u ON u.id=p.user WHERE circle=? ORDER BY created DESC,p.rowid DESC LIMIT 10 OFFSET ?", (cid, offset)))
                    return respond("200 OK", {"next_offset": offset + len(rows) if len(rows) == 10 else None, "posts": [{"id": r["id"], "author": r["name"], "body": r["body"],
                        "summary": r["summary"], "points": json.loads(r["points"]), "has_image": bool(r["image"]),
                        "created": r["created"], "own": r["user"] == uid} for r in rows]})
            if len(path) < 5:
                return respond("404 Not Found", {"error": "not_found"})
            pid = path[4]
            post = db.execute("SELECT user FROM posts WHERE id=? AND circle=?", (pid, cid)).fetchone()
            if not post:
                return respond("404 Not Found", {"error": "not_found"})
            if len(path) == 5 and method == "DELETE":
                if post["user"] != uid:
                    return respond("403 Forbidden", {"error": "forbidden"})
                db.execute("DELETE FROM comments WHERE post=?", (pid,))
                db.execute("DELETE FROM posts WHERE id=?", (pid,))
                return respond("200 OK", {})
            if len(path) == 6 and path[5] == "image" and method == "GET":
                row = db.execute("SELECT image FROM posts WHERE id=? AND circle=?", (pid, cid)).fetchone()
                image = row[0] if row else None
                if not image:
                    return respond("404 Not Found", {"error": "not_found"})
                start("200 OK", [("Content-Type", "image/jpeg"), ("Content-Length", str(len(image))), ("Cache-Control", "no-store")])
                return [image]
            if len(path) == 6 and path[5] == "comments":
                if method == "POST":
                    if db.execute("SELECT count(*) FROM comments WHERE post=? AND user=?", (pid, uid)).fetchone()[0] >= 200:
                        return respond("429 Too Many Requests", {"error": "limit"})
                    ident = token()
                    db.execute("INSERT INTO comments VALUES(?,?,?,?,?)", (ident, pid, uid, string(data.get("text"), 2000), int(time.time())))
                    return respond("200 OK", {"id": ident})
                if method == "GET":
                    rows = db.execute("SELECT u.name AS author,c.text,c.created FROM comments c JOIN users u ON u.id=c.user WHERE post=? ORDER BY c.created,c.rowid LIMIT 200", (pid,))
                    return respond("200 OK", {"comments": [dict(r) for r in rows]})
            return respond("404 Not Found", {"error": "not_found"})
    except (ValueError, TypeError, KeyError, OverflowError):
        return reply(start, "400 Bad Request", {"error": "invalid"})
    except sqlite3.Error:
        return reply(start, "503 Service Unavailable", {"error": "storage_unavailable"})
