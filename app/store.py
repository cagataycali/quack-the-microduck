import json
import math
import sqlite3
import time
from pathlib import Path

from .conversation import Frames
from .recall import Index

# What the agents share of the activity table. See Store.shared.
WORDS = """(kind IN ('user','reply') OR kind='thought' AND EXISTS (
    SELECT 1 FROM chat_parts WHERE chat_parts.id=activity.id))"""
TOOLS = "kind='tool' AND actor IN ('agent','thinker')"
# What people did with a duck's controls. A combo and a trip log each of their walks as the operator's too.
DEEDS = """actor NOT IN ('agent','thinker','system') AND text NOT IN ('Released drive','Walking in a combo')
    AND kind NOT IN ('user','reply','tool','thought','settings','access','warning')"""
# Whether a row on Telegram is from before its person asked for a fresh start. See Store.cleared.
CLEARED = """id<=COALESCE((SELECT CAST(value AS INTEGER) FROM settings JOIN telegram_talk
    ON key='since.telegram:' || person WHERE telegram_talk.id=activity.id), 0)"""
# What can be looked up later: all of that. What the memory tools said about notes would only repeat old ones.
FOUND = f"""({WORDS} OR {TOOLS} AND text NOT GLOB 'remember ·*' AND text NOT GLOB 'recall ·*'
    AND text NOT GLOB 'forget ·*' OR {DEEDS})"""


class Store:
    # How many notes the dashboard's status carries. The rest are found by page. See `notes_for`.
    listed = 300
    log_window = 5000
    prune_every = 128
    # A line about what a duck sees means nothing a minute later, so it is dropped unsaid.
    line_seconds = 60
    # A suggestion belongs to its moment. After half an hour without a change the screens show their own again.
    chip_seconds = 1800

    def __init__(self, folder: Path):
        folder.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.frames = Frames()
        # What the Thinkers saw. They look all the time, and would push the pictures of the chat out.
        self.glimpses = Frames()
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
            CREATE TABLE IF NOT EXISTS sessions (digest TEXT PRIMARY KEY, expires REAL NOT NULL);
            CREATE TABLE IF NOT EXISTS phones (
                id TEXT PRIMARY KEY, name TEXT NOT NULL, digest TEXT NOT NULL UNIQUE,
                created REAL NOT NULL, seen REAL NOT NULL
            );
            CREATE TABLE IF NOT EXISTS api_keys (
                id TEXT PRIMARY KEY, name TEXT NOT NULL, digest TEXT NOT NULL UNIQUE,
                access TEXT NOT NULL, created REAL NOT NULL, seen REAL NOT NULL
            );
            CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
            CREATE TABLE IF NOT EXISTS notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL NOT NULL, text TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS telegram_talk (
                id INTEGER PRIMARY KEY REFERENCES activity(id) ON DELETE CASCADE, person TEXT NOT NULL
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
            CREATE TABLE IF NOT EXISTS voice_bridge (
                id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL NOT NULL, duck TEXT NOT NULL,
                text TEXT NOT NULL, urgent INTEGER NOT NULL DEFAULT 0
            );
            CREATE TABLE IF NOT EXISTS chips (
                duck TEXT PRIMARY KEY, ts REAL NOT NULL, items TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS guests (
                id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, ducks TEXT NOT NULL,
                control INTEGER NOT NULL, supervised INTEGER NOT NULL, hours INTEGER NOT NULL,
                code TEXT NOT NULL, session TEXT NOT NULL, created REAL NOT NULL,
                expires REAL NOT NULL, seen REAL NOT NULL
            );
        """)
        old = not self.columns("notes", confirmed="REAL NOT NULL DEFAULT 0")
        self.columns("activity", channel="TEXT NOT NULL DEFAULT 'chat'", duck="TEXT NOT NULL DEFAULT ''")
        # What a note is about, where and by which duck it was learned, whether it is always in mind, and the
        # Telegram person who alone gets it back.
        self.columns(
            "notes",
            about="TEXT NOT NULL DEFAULT ''",
            channel="TEXT NOT NULL DEFAULT ''",
            duck="TEXT NOT NULL DEFAULT ''",
            important="INTEGER NOT NULL DEFAULT 0",
            person="TEXT NOT NULL DEFAULT ''",
        )
        self.columns("guests", features="TEXT NOT NULL DEFAULT ''")
        # Whether it lay on the floor in its rehearsal. Nothing means that nobody looked yet, see Moves.prepare.
        self.columns("moves", tipped="INTEGER")
        if old:
            self.name_telegram_talk()
        self.db.execute("CREATE INDEX IF NOT EXISTS by_channel ON activity(channel,id)")
        self.db.execute("CREATE INDEX IF NOT EXISTS by_duck_channel ON activity(channel,duck,id)")
        row = self.db.execute("""
            SELECT MAX(id) FROM activity WHERE kind IN ('user','reply') OR id IN (SELECT id FROM chat_parts)
        """).fetchone()
        self.last_chat = row[0] or 0
        # Changes whenever the log that agents share does.
        self.last_shared = self.last_chat
        self.index = Index(folder, self.db, FOUND)

    def columns(self, table, **wanted):
        """Add the columns that a table of an older version lacks. Returns whether it had them all."""
        there = {row["name"] for row in self.db.execute(f"PRAGMA table_info({table})")}
        for name in (missing := [name for name in wanted if name not in there]):
            self.db.execute(f"ALTER TABLE {table} ADD COLUMN {name} {wanted[name]}")
        return not missing

    def name_telegram_talk(self):
        """Older versions did not write down with whom the duck spoke on Telegram. It is certain only when a single
        person ever did. All other talk stays with nobody."""
        people = self.telegram_people()
        spoke = [
            row[0]
            for row in self.db.execute(
                "SELECT DISTINCT actor FROM activity WHERE channel='telegram' AND kind='user'"
            )
        ]
        if len(people) == 1 and spoke == [people[0]["name"]]:
            self.db.execute(
                "INSERT OR IGNORE INTO telegram_talk SELECT id, ? FROM activity WHERE channel='telegram'",
                (str(people[0]["id"]),),
            )

    def telegram_people(self):
        """Who may write to the duck on Telegram, in the order in which they joined."""
        return json.loads(self.get("telegram.people") or "[]")

    def telegram_owner(self):
        """The Telegram ID of the owner: whoever connected first. It stays theirs when they are removed, so that no
        friend moves up in their place. See Telegram.join."""
        people = self.telegram_people()
        # "" is nobody. Only older versions, which wrote nothing down, mean the first in the list.
        return self.get("telegram.owner", str(people[0]["id"]) if people else "")

    def cleared(self, person):
        """The last row that a person on Telegram left behind with /clear. Older versions did that for everybody."""
        return max(int(self.get(key, "0")) for key in ("since.telegram", f"since.telegram:{person}"))

    def last_row(self):
        return self.db.execute("SELECT MAX(id) FROM activity").fetchone()[0] or 0

    def last_word(self, person, since):
        """The newest thing said after a row, at home or with a person on Telegram, when a person said something."""
        where = (
            "channel='telegram' AND id IN (SELECT id FROM telegram_talk WHERE person=?)"
            if person
            else "channel IN ('chat','voice') AND ?=''"
        )
        rows = f"FROM activity WHERE id>? AND {where} AND kind"
        if not self.db.execute(f"SELECT 1 {rows}='user' LIMIT 1", (since, person)).fetchone():
            return None
        return self.db.execute(
            f"SELECT id, ts {rows} IN ('user','reply') ORDER BY id DESC LIMIT 1", (since, person)
        ).fetchone()

    def talks_with(self, key, person):
        """Whether a row is from the private talk with this person."""
        row = self.db.execute("SELECT person FROM telegram_talk WHERE id=?", (key,)).fetchone()
        return bool(row and row[0] == person)

    def add(
        self,
        actor: str,
        kind: str,
        text: str,
        channel: str = "chat",
        duck: str = "",
        *,
        parts=None,
        person: str = "",
    ):
        """Write a row of the log and return its ID. `person` is the Telegram ID of whoever a private talk is with."""
        cursor = self.db.execute(
            "INSERT INTO activity(ts, actor, kind, text, channel, duck) VALUES (?, ?, ?, ?, ?, ?)",
            (time.time(), actor, kind, text, channel, duck),
        )
        if kind in ("user", "reply", "thought", "tool") or actor not in ("agent", "thinker", "system"):
            self.last_shared = cursor.lastrowid
        if kind in ("user", "reply") or parts:
            self.last_chat = cursor.lastrowid
            if parts and (kind != "reply" or any(p["type"] != "text" for p in parts)):
                self.db.execute(
                    "INSERT INTO chat_parts VALUES (?,?)",
                    (cursor.lastrowid, json.dumps(parts, ensure_ascii=False)),
                )
        if person:
            self.db.execute("INSERT INTO telegram_talk VALUES (?, ?)", (cursor.lastrowid, person))
        self.index.add(cursor.lastrowid)
        if cursor.lastrowid % self.prune_every == 0:
            end = cursor.lastrowid - self.log_window
            gone = self.db.execute(
                """
                DELETE FROM activity WHERE id BETWEEN ? AND ?
                AND kind NOT IN ('user','reply')
                AND NOT EXISTS (SELECT 1 FROM chat_parts WHERE chat_parts.id=activity.id)
                RETURNING id
            """,
                (end - self.prune_every + 1, end),
            )
            self.index.drop([row[0] for row in gone.fetchall()])
        return cursor.lastrowid

    def shared(self, limit=12, *, person=None):
        """The activity log every agent gets: the last words on each channel, what the agents did with their
        tools, and what people did to a duck by hand. Each has room of its own, so a busy Thinker's tools
        push nobody's words out, and one duck's talk not another's. An agent that answers on Telegram gets of that
        channel only the talk with its `person`. For all others it is None, which leaves nobody out."""
        rows = {}
        ducks = [None, "", *(row[0] for row in self.db.execute("SELECT name FROM ducks"))]
        for channel in ("chat", "telegram", "voice", "thinker", "mcp"):
            since = int(self.get("since." + channel, "0"))
            whose, who = f"AND NOT {CLEARED}" if channel == "telegram" else "", ()
            if channel == "telegram" and person is not None:
                whose, who = f"{whose} AND id IN (SELECT id FROM telegram_talk WHERE person=?)", (person,)
            for duck in ducks if channel in ("voice", "thinker") else [None]:
                for kinds, room in ((WORDS, limit), (TOOLS, limit // 2)):
                    for row in self.db.execute(
                        f"""
                        SELECT * FROM activity
                        WHERE channel=? AND id>? {whose} {"" if duck is None else "AND duck=?"} AND {kinds}
                        ORDER BY id DESC LIMIT ?
                        """,
                        (channel, since, *who, *([] if duck is None else [duck]), room),
                    ):
                        rows[row["id"]] = dict(row)
            for row in self.db.execute(
                f"""
                SELECT *, MAX(id) FROM activity WHERE channel=? AND id>? {whose} AND {DEEDS}
                GROUP BY duck, kind, text ORDER BY MAX(id) DESC LIMIT ?
                """,
                (channel, since, *who, limit // 2),
            ):
                rows[row["id"]] = {key: row[key] for key in row.keys() if key != "MAX(id)"}
        return [rows[key] for key in sorted(rows)]

    def leave_line(self, duck, text, urgent=False):
        """Leave words for the voice call that speaks for a duck. See voice_bridge.py."""
        now = time.time()
        self.db.execute("DELETE FROM voice_bridge WHERE ts<?", (now - self.line_seconds,))
        self.db.execute(
            "INSERT INTO voice_bridge(ts, duck, text, urgent) VALUES (?, ?, ?, ?)",
            (now, duck, text, urgent),
        )

    def take_lines(self, ducks, *, urgent=False):
        """The lines waiting for these ducks, urgent ones first. Each is handed out once."""
        rows = self.db.execute(
            f"DELETE FROM voice_bridge WHERE duck IN ({','.join('?' * len(ducks))}) AND urgent>=? RETURNING *",
            (*ducks, urgent),
        ).fetchall()
        oldest = time.time() - self.line_seconds
        return [dict(r) for r in sorted(rows, key=lambda r: (-r["urgent"], r["id"])) if r["ts"] >= oldest]

    def chips(self):
        """The suggestions that still count, by duck. "" has those for the whole flock. See suggest.py."""
        rows = self.db.execute("SELECT * FROM chips WHERE ts>?", (time.time() - self.chip_seconds,))
        return {row["duck"]: {"ts": row["ts"], "items": json.loads(row["items"])} for row in rows}

    def put_chips(self, duck, items, ts=None):
        self.db.execute("DELETE FROM chips WHERE duck=?", (duck,))
        if items:
            self.db.execute(
                "INSERT INTO chips VALUES (?, ?, ?)",
                (duck, ts or time.time(), json.dumps(items, ensure_ascii=False)),
            )

    def use_chip(self, words):
        """A suggestion that somebody took has had its moment, on every screen."""
        for duck, row in self.chips().items():
            left = [chip for chip in row["items"] if chip["say"] != words]
            if len(left) < len(row["items"]):
                self.put_chips(duck, left, row["ts"])

    def conversation(self, before=0, after=0, *, private=True):
        """A page of the chat. Without `private` it leaves out what people wrote to the duck on Telegram."""
        hidden = "" if private else "AND a.channel<>'telegram'"
        rows = self.db.execute(
            f"""
            SELECT a.*, c.parts FROM activity a LEFT JOIN chat_parts c ON a.id = c.id
            WHERE a.id>? AND a.id<? {hidden} AND (a.kind IN ('user', 'reply') OR c.id IS NOT NULL)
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

    def acts(self, duck, names, limit=10):
        """What a duck's Thinker did lately with these tools, and how it went, newest first."""
        rows = self.db.execute(
            f"""SELECT ts, text FROM activity WHERE channel='thinker' AND kind='tool' AND duck=?
            AND substr(text, 1, instr(text, ' · ') - 1) IN ({",".join("?" * len(names))})
            ORDER BY id DESC LIMIT ?""",
            (duck, *names, limit),
        )
        return [dict(row) for row in rows]

    def stopped(self, duck):
        """When someone last stopped a duck or ended its game, or None."""
        row = self.db.execute(
            """SELECT ts FROM activity WHERE duck=? AND lower(actor) NOT IN ('thinker','system')
            AND (kind='stop' OR kind='play' AND text='Ended the game') ORDER BY id DESC LIMIT 1""",
            (duck,),
        ).fetchone()
        return row and row[0]

    def last_said(self, duck):
        """When a duck last spoke out loud, or None."""
        row = self.db.execute(
            """SELECT ts FROM activity WHERE duck=? AND (channel='voice' AND kind='reply'
            OR channel='thinker' AND kind='tool' AND text GLOB 'voice_say ·*') ORDER BY id DESC LIMIT 1""",
            (duck,),
        ).fetchone()
        return row and row[0]

    def notes(self, limit=listed):
        """The newest notes, oldest first."""
        rows = self.db.execute("SELECT * FROM notes ORDER BY id DESC LIMIT ?", (limit,)).fetchall()
        return [dict(row) for row in reversed(rows)]

    def count_notes(self, person=None):
        """How many notes there are and how long they are together. See `notes_for`."""
        whose, args = self.readable(person)
        return tuple(
            self.db.execute(
                f"SELECT COUNT(*), COALESCE(SUM(LENGTH(text)), 0) FROM notes WHERE {whose}", args
            ).fetchone()
        )

    @staticmethod
    def readable(person):
        """Which notes someone may read: with None all of them, which is for the owner's page alone. An agent reads
        what everyone may know and, on Telegram, what the person it talks to told it in private."""
        return ("1", ()) if person is None else ("person IN ('', ?)", (person,))

    def notes_for(self, person=None, *, keys=None, order="id DESC", limit=-1, offset=0):
        """Notes that someone may read, all or those with these IDs."""
        whose, args = self.readable(person)
        if keys is not None:
            keys = [key for key in keys if isinstance(key, int) and 0 < key < 1 << 63]
            whose, args = f"{whose} AND id IN ({','.join('?' * len(keys))})", (*args, *keys)
        rows = self.db.execute(
            f"SELECT * FROM notes WHERE {whose} ORDER BY {order} LIMIT ? OFFSET ?", (*args, limit, offset)
        )
        return [dict(row) for row in rows]

    def add_note(self, text, *, about="", channel="", duck="", important=False, person=""):
        now = time.time()
        key = self.db.execute(
            """INSERT INTO notes(ts, text, confirmed, about, channel, duck, important, person)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
            (now, text, now, about, channel, duck, int(important), person),
        ).lastrowid
        self.index.note(key, f"{about} {text}")
        return key

    def change_note(self, key, **new):
        """Change what a note says or how it is kept."""
        names = [
            n
            for n in new
            if n in ("ts", "text", "confirmed", "about", "channel", "duck", "important", "person")
        ]
        if names:
            self.db.execute(
                f"UPDATE notes SET {', '.join(n + '=?' for n in names)} WHERE id=?",
                (*(new[n] for n in names), key),
            )
        row = self.db.execute("SELECT * FROM notes WHERE id=?", (key,)).fetchone()
        if row and {"text", "about"} & set(names):
            self.index.note(key, f"{row['about']} {row['text']}")
        return dict(row) if row else None

    def remove_note(self, key):
        gone = self.db.execute("DELETE FROM notes WHERE id=?", (key,)).rowcount > 0
        if gone:
            self.index.note(key, None)
        return gone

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

    def labels(self, duck):
        """Every kind of thing a duck has seen."""
        return [
            row[0] for row in self.db.execute("SELECT DISTINCT label FROM sightings WHERE duck=?", (duck,))
        ]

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

    def meet(self, duck, x, y, near=0.5):
        """Something blocked a duck's way where its map shows nothing. It is kept beside what the camera saw, so that
        the duck learns by itself where it cannot pass."""
        row = {
            "label": "obstacle",
            "x": x,
            "y": y,
            "from_x": None,
            "from_y": None,
            "bearing": None,
            "score": 1,
        }
        for old in self.sightings(duck, label="obstacle", limit=1000):
            if math.dist((old["x"], old["y"]), (x, y)) <= near:
                return self.see_again(old["id"], row, time.time())
        return self.add_sighting(duck, row, time.time())

    def newest_sightings(self, most):
        """The ids of the sightings that keep their picture, as in the names of the files."""
        rows = self.db.execute("SELECT id FROM sightings ORDER BY last DESC LIMIT ?", (most,))
        return {str(row[0]) for row in rows}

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

    def session(self, digest):
        """Whether a browser is still signed in."""
        row = self.db.execute("SELECT 1 FROM sessions WHERE digest=? AND expires>?", (digest, time.time()))
        return row.fetchone() is not None

    def add_session(self, digest, expires, most=64):
        """The oldest make room when too many browsers are signed in."""
        self.db.execute("DELETE FROM sessions WHERE expires<=?", (time.time(),))
        self.db.execute(
            "DELETE FROM sessions WHERE rowid NOT IN (SELECT rowid FROM sessions ORDER BY rowid DESC LIMIT ?)",
            (most - 1,),
        )
        self.db.execute("INSERT INTO sessions VALUES (?,?)", (digest, expires))

    def end_sessions(self, digest=""):
        """One of them, or without a name all."""
        self.db.execute(
            "DELETE FROM sessions" + (" WHERE digest=?" if digest else ""), (digest,) if digest else ()
        )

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

    def api_keys(self):
        return self.db.execute(
            "SELECT id, name, access, created, seen FROM api_keys ORDER BY created"
        ).fetchall()

    def add_api_key(self, key, name, digest, access):
        self.db.execute(
            "INSERT INTO api_keys VALUES (?, ?, ?, ?, ?, 0)", (key, name, digest, access, time.time())
        )

    def api_key_for(self, digest):
        return self.db.execute(
            "SELECT id, name, access, seen FROM api_keys WHERE digest=?", (digest,)
        ).fetchone()

    def api_key_seen(self, key, when):
        self.db.execute("UPDATE api_keys SET seen=? WHERE id=?", (when, key))

    def remove_api_key(self, key):
        """Remove the key of an AI app. Returns its name, or None when there is no such key."""
        row = self.db.execute("DELETE FROM api_keys WHERE id=? RETURNING name", (key,)).fetchall()
        return row[0]["name"] if row else None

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
        self.put_chips(slug, [])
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

    def forget_robot(self, key):
        """Drop what is kept for the robot behind a duck. See Fleet.forget."""
        self.reset_agents(key)
        self.db.execute("DELETE FROM moves WHERE duck=?", (key,))
        self.forget_places(key)
        self.db.execute(
            "DELETE FROM settings WHERE key IN (?, ?, ?, ?, ?, ?, ?)",
            (
                *(
                    f"{name}:{key}"
                    for name in ("starter", "games", "tuned", "motion", "keep_controls", "look", "idle")
                ),
            ),
        )

    def moves(self, duck):
        return [
            dict(row) for row in self.db.execute("SELECT * FROM moves WHERE duck=? ORDER BY rowid", (duck,))
        ]

    def save_move(self, row):
        self.db.execute(
            """
            INSERT INTO moves
                (duck, name, source, about, seconds, seated, trusted, travel, height, run, tipped)
            VALUES (:duck, :name, :source, :about, :seconds, :seated, :trusted, :travel, :height, :run, :tipped)
            ON CONFLICT(duck, name) DO UPDATE SET source=:source, about=:about, seconds=:seconds,
                seated=:seated, trusted=:trusted, travel=:travel, height=:height, run=:run,
                tipped=:tipped""",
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
        self.index.close()
        self.db.close()
