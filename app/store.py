import json
import sqlite3
import time
from pathlib import Path

from .conversation import Frames


class Store:
    max_notes = 300
    log_window = 5000
    prune_every = 128

    def __init__(self, folder: Path):
        folder.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.frames = Frames()
        self.db = sqlite3.connect(folder / "memory.db", isolation_level=None)
        self.db.row_factory = sqlite3.Row
        self.db.executescript("""
            PRAGMA journal_mode = WAL;
            PRAGMA foreign_keys = ON;
            PRAGMA secure_delete = ON;
            CREATE TABLE IF NOT EXISTS activity (
                id INTEGER PRIMARY KEY, ts REAL NOT NULL, actor TEXT NOT NULL,
                kind TEXT NOT NULL, text TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS chat_parts (
                id INTEGER PRIMARY KEY REFERENCES activity(id) ON DELETE CASCADE, parts TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS credentials (
                id TEXT PRIMARY KEY, label TEXT NOT NULL, data BLOB NOT NULL,
                counter INTEGER NOT NULL, created REAL NOT NULL
            );
            CREATE TABLE IF NOT EXISTS phones (
                id TEXT PRIMARY KEY, name TEXT NOT NULL, digest TEXT NOT NULL UNIQUE,
                created REAL NOT NULL, seen REAL NOT NULL
            );
            CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
            CREATE TABLE IF NOT EXISTS notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL NOT NULL, text TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS ducks (
                id TEXT PRIMARY KEY, name TEXT NOT NULL, color TEXT NOT NULL, mode TEXT NOT NULL,
                host TEXT NOT NULL, robot_id TEXT NOT NULL, setup TEXT NOT NULL,
                allow_motion INTEGER NOT NULL, created REAL NOT NULL
            );
            CREATE TABLE IF NOT EXISTS moves (
                duck TEXT NOT NULL, name TEXT NOT NULL, source TEXT NOT NULL, about TEXT NOT NULL,
                seconds REAL NOT NULL, seated INTEGER NOT NULL, trusted INTEGER NOT NULL,
                travel REAL, height REAL, run TEXT NOT NULL, PRIMARY KEY (duck, name)
            );
            CREATE TABLE IF NOT EXISTS places (
                duck TEXT NOT NULL, name TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL,
                created REAL NOT NULL, PRIMARY KEY (duck, name)
            );
            CREATE TABLE IF NOT EXISTS sightings (
                id INTEGER PRIMARY KEY AUTOINCREMENT, duck TEXT NOT NULL, label TEXT NOT NULL,
                x REAL, y REAL, from_x REAL, from_y REAL, bearing REAL,
                first REAL NOT NULL, last REAL NOT NULL, seen INTEGER NOT NULL, score REAL NOT NULL
            );
            CREATE INDEX IF NOT EXISTS sightings_by_duck ON sightings(duck, last);
            CREATE TABLE IF NOT EXISTS guests (
                id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, ducks TEXT NOT NULL,
                control INTEGER NOT NULL, supervised INTEGER NOT NULL, hours INTEGER NOT NULL,
                code TEXT NOT NULL, session TEXT NOT NULL, created REAL NOT NULL,
                expires REAL NOT NULL, seen REAL NOT NULL
            );
        """)
        columns = {row["name"] for row in self.db.execute("PRAGMA table_info(activity)")}
        for name, start in (("channel", "chat"), ("duck", "")):
            if name not in columns:
                self.db.execute(f"ALTER TABLE activity ADD COLUMN {name} TEXT NOT NULL DEFAULT '{start}'")
        self.db.execute("CREATE INDEX IF NOT EXISTS by_channel ON activity(channel,id)")
        self.db.execute("CREATE INDEX IF NOT EXISTS by_duck_channel ON activity(channel,duck,id)")
        row = self.db.execute("""
            SELECT MAX(id) FROM activity WHERE kind IN ('user','reply') OR id IN (SELECT id FROM chat_parts)
        """).fetchone()
        self.last_chat = row[0] or 0

    def add(self, actor: str, kind: str, text: str, channel: str = "chat", duck: str = "", *, parts=None):
        cursor = self.db.execute(
            "INSERT INTO activity(ts, actor, kind, text, channel, duck) VALUES (?, ?, ?, ?, ?, ?)",
            (time.time(), actor, kind, text, channel, duck),
        )
        if kind in ("user", "reply") or parts:
            self.last_chat = cursor.lastrowid
            if parts and (kind != "reply" or any(p["type"] != "text" for p in parts)):
                self.db.execute(
                    "INSERT INTO chat_parts VALUES (?,?)",
                    (cursor.lastrowid, json.dumps(parts, ensure_ascii=False)),
                )
        if cursor.lastrowid % self.prune_every == 0:
            end = cursor.lastrowid - self.log_window
            self.db.execute(
                """
                DELETE FROM activity WHERE id BETWEEN ? AND ?
                AND kind NOT IN ('user','reply')
                AND NOT EXISTS (SELECT 1 FROM chat_parts WHERE chat_parts.id=activity.id)
            """,
                (end - self.prune_every + 1, end),
            )

    def shared(self, limit=12):
        rows = {}
        sources = ["", *(row[0] for row in self.db.execute("SELECT name FROM ducks"))]
        for channel in ("chat", "telegram", "voice", "thinker"):
            since = int(self.get("since." + channel, "0"))
            targets = [None, *sources] if channel in ("voice", "thinker") else [None]
            for duck in targets:
                scope = "" if duck is None else " AND duck=?"
                params = (channel, since) if duck is None else (channel, since, duck)
                for row in self.db.execute(
                    f"""
                    SELECT * FROM activity
                    WHERE channel=? AND id>? {scope} AND (
                        kind IN ('user','reply') OR (kind='tool' AND actor IN ('agent','thinker'))
                        OR (kind='thought' AND EXISTS (SELECT 1 FROM chat_parts WHERE chat_parts.id=activity.id))
                    )
                    ORDER BY id DESC LIMIT ?
                    """,
                    (*params, limit),
                ):
                    rows[row["id"]] = dict(row)
        return [rows[key] for key in sorted(rows)]

    def conversation(self, before=0, after=0):
        rows = self.db.execute(
            """
            SELECT a.*, c.parts FROM activity a LEFT JOIN chat_parts c ON a.id = c.id
            WHERE a.id>? AND a.id<? AND (a.kind IN ('user', 'reply') OR c.id IS NOT NULL)
            ORDER BY a.id DESC LIMIT 40
        """,
            (after, before or self.last_chat + 1),
        )
        history = []
        for item in rows:
            row = dict(item)
            if parts := row.pop("parts"):
                row["parts"] = json.loads(parts)
            history.append(row)
        return history[::-1]

    def recent(self, limit=80, *, chat=False, after=0):
        condition = "AND kind IN ('user','reply')" if chat else ""
        rows = self.db.execute(
            f"SELECT * FROM activity WHERE id > ? {condition} ORDER BY id DESC LIMIT ?",
            (after, limit),
        )
        return [dict(row) for row in reversed(rows.fetchall())]

    def thoughts(self, limit, duck=None):
        if duck is not None:
            return [
                dict(row)
                for row in self.db.execute(
                    "SELECT * FROM activity WHERE channel='thinker' AND kind='thought' AND duck=? ORDER BY id DESC LIMIT ?",
                    (duck, limit),
                )
            ]
        rows = self.db.execute(
            "SELECT * FROM activity WHERE kind='thought' ORDER BY id DESC LIMIT ?", (limit,)
        )
        return [dict(row) for row in reversed(rows.fetchall())]

    def notes(self, limit=max_notes):
        rows = self.db.execute("SELECT * FROM notes ORDER BY id DESC LIMIT ?", (limit,)).fetchall()
        return [dict(row) for row in reversed(rows)]

    def add_note(self, text):
        if self.db.execute("SELECT COUNT(*) FROM notes").fetchone()[0] >= self.max_notes:
            return None
        return self.db.execute("INSERT INTO notes(ts, text) VALUES (?, ?)", (time.time(), text)).lastrowid

    def remove_note(self, key):
        return self.db.execute("DELETE FROM notes WHERE id=?", (key,)).rowcount > 0

    def places(self, duck):
        """Named spots on a duck's map, in its coordinates."""
        rows = self.db.execute("SELECT name, x, y FROM places WHERE duck=? ORDER BY name", (duck,))
        return [dict(row) for row in rows]

    def put_place(self, duck, name, x, y):
        self.db.execute(
            "INSERT OR REPLACE INTO places VALUES (?, ?, ?, ?, ?)", (duck, name, x, y, time.time())
        )

    def remove_place(self, duck, name):
        return self.db.execute("DELETE FROM places WHERE duck=? AND name=?", (duck, name)).rowcount > 0

    def forget_places(self, duck):
        """A wiped map starts new coordinates, so the names on the old one mean nothing."""
        self.db.execute("DELETE FROM places WHERE duck=?", (duck,))

    def sightings(self, duck=None, *, after=0.0, label=None, limit=200):
        """What ducks have seen, newest first."""
        query, args = "SELECT * FROM sightings WHERE last >= ?", [after]
        if duck is not None:
            query, args = query + " AND duck=?", [*args, duck]
        if label is not None:
            query, args = query + " AND label=?", [*args, label]
        rows = self.db.execute(query + " ORDER BY last DESC LIMIT ?", (*args, limit))
        return [dict(row) for row in rows]

    def add_sighting(self, duck, row, now):
        return self.db.execute(
            """INSERT INTO sightings(duck, label, x, y, from_x, from_y, bearing, first, last, seen, score)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?)""",
            (
                duck,
                row["label"],
                row["x"],
                row["y"],
                row["from_x"],
                row["from_y"],
                row["bearing"],
                now,
                now,
                row["score"],
            ),
        ).lastrowid

    def see_again(self, key, row, now):
        self.db.execute(
            """UPDATE sightings SET x=?, y=?, from_x=?, from_y=?, bearing=?, last=?, seen=seen+1,
            score=MAX(score, ?) WHERE id=?""",
            (row["x"], row["y"], row["from_x"], row["from_y"], row["bearing"], now, row["score"], key),
        )
        return key

    def sightings_beyond(self, keep):
        """Sightings older than the newest `keep`, whose pictures can go."""
        rows = self.db.execute("SELECT id FROM sightings ORDER BY last DESC LIMIT -1 OFFSET ?", (keep,))
        return [row[0] for row in rows]

    def forget_sightings(self, duck):
        rows = [row[0] for row in self.db.execute("SELECT id FROM sightings WHERE duck=?", (duck,))]
        self.db.execute("DELETE FROM sightings WHERE duck=?", (duck,))
        return rows

    def get(self, key, default=""):
        row = self.db.execute("SELECT value FROM settings WHERE key=?", (key,)).fetchone()
        return row[0] if row else default

    def allows(self, key):
        """Agent gestures and moves are on until someone turns them off in Settings."""
        return self.get(key, "on") == "on"

    def put(self, key, value):
        self.db.execute("INSERT OR REPLACE INTO settings VALUES (?, ?)", (key, value))

    def keys(self):
        return self.db.execute("SELECT * FROM credentials ORDER BY created").fetchall()

    def add_key(self, key, label, data, count):
        self.db.execute(
            "INSERT INTO credentials VALUES (?, ?, ?, ?, ?)", (key, label, data, count, time.time())
        )

    def change_count(self, key, count):
        self.db.execute("UPDATE credentials SET counter=? WHERE id=?", (count, key))

    def remove_key(self, key):
        return self.db.execute("DELETE FROM credentials WHERE id=?", (key,)).rowcount > 0

    def phones(self):
        return self.db.execute("SELECT id, name, created, seen FROM phones ORDER BY created").fetchall()

    def add_phone(self, key, name, digest):
        now = time.time()
        self.db.execute("INSERT INTO phones VALUES (?, ?, ?, ?, ?)", (key, name, digest, now, now))

    def phone_for(self, digest):
        return self.db.execute("SELECT id, name, seen FROM phones WHERE digest=?", (digest,)).fetchone()

    def phone_seen(self, key, when):
        self.db.execute("UPDATE phones SET seen=? WHERE id=?", (when, key))

    def remove_phone(self, key):
        return self.db.execute("DELETE FROM phones WHERE id=?", (key,)).rowcount > 0

    def migrate_thinker(self, slug):
        if not self.db.execute("SELECT 1 FROM settings WHERE key GLOB 'thinker.*' LIMIT 1").fetchone():
            return
        with self.db:
            self.db.execute("BEGIN IMMEDIATE")
            self.db.execute(
                """INSERT OR IGNORE INTO settings(key,value)
                SELECT ? || substr(key,8), value FROM settings WHERE key GLOB 'thinker.*'""",
                ("thinker:" + slug,),
            )
            self.db.execute("UPDATE settings SET key='legacy.' || key WHERE key GLOB 'thinker.*'")

    def reset_agents(self, slug):
        self.put("audio." + slug, "")
        self.db.execute("DELETE FROM settings WHERE key GLOB ?", ("thinker:" + slug + ".*",))

    def ducks(self):
        return [dict(row) for row in self.db.execute("SELECT * FROM ducks ORDER BY created, rowid")]

    def save_duck(self, row):
        self.db.execute(
            """
            INSERT INTO ducks VALUES (:id, :name, :color, :mode, :host, :robot_id, :setup, :allow_motion, :created)
            ON CONFLICT(id) DO UPDATE SET name=:name, color=:color, mode=:mode, host=:host,
                robot_id=:robot_id, setup=:setup, allow_motion=:allow_motion""",
            {"created": time.time(), **row},
        )

    def remove_duck(self, key):
        self.db.execute("DELETE FROM ducks WHERE id=?", (key,))
        self.db.execute("DELETE FROM moves WHERE duck=?", (key,))
        self.forget_places(key)
        self.db.execute(
            "DELETE FROM settings WHERE key IN (?, ?, ?, ?)",
            (f"starter:{key}", f"games:{key}", f"tuned:{key}", f"keep_controls:{key}"),
        )

    def moves(self, duck):
        return [
            dict(row) for row in self.db.execute("SELECT * FROM moves WHERE duck=? ORDER BY rowid", (duck,))
        ]

    def save_move(self, row):
        self.db.execute(
            """
            INSERT INTO moves VALUES
                (:duck, :name, :source, :about, :seconds, :seated, :trusted, :travel, :height, :run)
            ON CONFLICT(duck, name) DO UPDATE SET source=:source, about=:about, seconds=:seconds,
                seated=:seated, trusted=:trusted, travel=:travel, height=:height, run=:run""",
            row,
        )

    def remove_move(self, duck, name):
        self.db.execute("DELETE FROM moves WHERE duck=? AND name=?", (duck, name))

    def guests(self):
        return [dict(row) for row in self.db.execute("SELECT * FROM guests ORDER BY id")]

    def save_guest(self, row):
        names = list(row)
        return self.db.execute(
            f"INSERT OR REPLACE INTO guests({', '.join(names)}) VALUES ({', '.join(':' + n for n in names)})",
            row,
        ).lastrowid

    def remove_guest(self, key):
        return self.db.execute("DELETE FROM guests WHERE id=?", (key,)).rowcount > 0

    def close(self):
        self.db.close()
