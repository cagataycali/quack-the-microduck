"""Finding things in what the ducks remember: their notes and everything that was said and done.

`recall.db` beside memory.db holds a full-text index (SQLite's FTS5). Everything in it can be made again from memory.db,
so it is filled at start, thrown away when it is damaged, and never backed up for its own sake. The index offers
candidates by the beginnings of words. `Query` then compares whole words, so "kapıda" finds "kapının" and "watering"
finds "waters". People write in English and in Turkish, on keyboards that lack letters, so ı and i, ş and s are the
same here. Without FTS5 every row is compared, which is slower and finds the same."""

import contextlib
import logging
import re
import sqlite3
import time
import unicodedata
from functools import lru_cache
from itertools import product

log = logging.getLogger(__name__)

# Change it whenever `fold` or what is indexed changes: the index is then made anew.
VERSION = 1
# Rows the index offers for closer comparison, best first.
CANDIDATES = 300
# Different words of a request that count. A pasted page is no better a question than its first lines.
WORDS = 60
# Whose private talk a row is when nobody can tell. No reader is called this.
NOBODY = "?"

WORD = re.compile(r"[^\W_]+")
# Words that say nothing about what is looked for. "su" stays out of it: without the ş it is water.
EMPTY = frozenset(
    """a an the is are was were be been am do does did has have had i you he she it we they me him them my your his its
    our their this that these those what which who whom whose where when why how of in on at to for from with and or
    but if then so as by about can could will would should shall there here not no yes please tell know remember say
    bir bu o ve ile de da ki mi mu ne nerede nerde neresi kim kimin kimi hangi zaman nasil neden niye var yok ben sen
    biz siz onlar bana sana benim senin onun bizim icin gibi cok ama evet hayir""".split()
)


def endings():
    """What Turkish and English put behind a word: plural, whose it is and case, alone or together."""
    plural = ("", "lar", "ler")
    whose = "|im|in|i|um|un|u|m|n|si|su|imiz|iniz|umuz|unuz|miz|niz|muz|nuz|leri|lari".split("|")
    case = (
        "|i|u|yi|yu|a|e|ya|ye|da|de|ta|te|dan|den|tan|ten|in|un|nin|nun|na|ne|ni|nu|nda|nde|ndan|nden|la|le|yla|yle"
        "|daki|deki|taki|teki|ndaki|ndeki"
    ).split("|")
    turkish = {"".join(parts) for parts in product(plural, whose, case)}
    verbs = "di du ti tu mis mus iyor uyor yor acak ecek lik luk li lu siz suz".split()
    return frozenset(turkish.union(verbs, ("s", "es", "d", "ed", "ing", "ings", "ly"))) - {""}


ENDINGS = endings()
LONGEST = max(map(len, ENDINGS))
CASES = "i u a e in un im um si su ya ye yu yi da de ta te dan den tan ten nin nun ne na s".split()


def fold(text):
    """Text as it is compared: small letters without accents."""
    if text.isascii():
        return text.lower()
    text = unicodedata.normalize("NFKD", text.casefold().replace("ı", "i"))
    return "".join(c for c in text if not unicodedata.combining(c))


def words(text):
    return WORD.findall(fold(text))


@lru_cache(maxsize=1 << 16)
def roots(word):
    """The word and what is left of it without an ending: every form of a word shares one of these."""
    found = {word}
    for size in range(1, min(LONGEST, len(word) - 2) + 1):
        ending = word[-size:]
        if ending not in ENDINGS:
            continue
        root = word[:-size]
        found.add(root)
        if ending[0] in "aeiu" and len(root) > 2:
            # kitap, kitabı and çocuk, çocuğu. Also run, running and story, stories.
            if hard := {"b": "p", "d": "t", "g": "k"}.get(root[-1]):
                found.add(root[:-1] + hard)
            if root[-1] == root[-2]:
                found.add(root[:-1])
    if word.endswith("ies") and len(word) > 4:
        found.add(word[:-3] + "y")
    return frozenset(found)


def alike(wanted, word):
    """How well a word of a text fits a wanted one, from 0 to 1."""
    if wanted == word:
        return 1.0
    shared = roots(wanted) & roots(word)
    if not shared:
        return 0.0
    # Two short words can share a beginning by chance, as Ada and adın do.
    return 0.8 if wanted in shared or word in shared or max(map(len, shared)) > 3 else 0.4


class Query:
    """What someone looks for."""

    def __init__(self, text):
        said = list(dict.fromkeys(words(text)))
        self.words = ([w for w in said if w not in EMPTY] or said)[:WORDS]

    def __bool__(self):
        return bool(self.words)

    def match(self):
        """The words as an FTS5 expression: each whole, and by the beginnings of its other forms."""
        terms = {}
        for word in self.words:
            terms[f'"{word}"'] = None
            for root in roots(word):
                if len(root) > 2:
                    soft = {"p": "b", "t": "d", "k": "g"}.get(root[-1])
                    for start in (root, root[:-1] + soft) if soft else (root,):
                        terms[f'"{start}"*'] = None
                elif not root.isdigit():
                    # Two letters begin too many words, so their forms are named.
                    terms.update(dict.fromkeys(f'"{root}{case}"' for case in ("", *CASES)))
                    terms.update(dict.fromkeys(f'"{root}{many}"*' for many in ("ler", "lar")))
        return " OR ".join(terms)

    def fit(self, text):
        """The share of the wanted words that a text has."""
        said = set(words(text))
        total = 0.0
        for wanted in self.words:
            total += 1.0 if wanted in said else max((alike(wanted, word) for word in said), default=0.0)
        return total / len(self.words)


def fresh(ts, half):
    """1 for something new, half of that after `half` days, and so on."""
    return 0.5 ** (max(0.0, time.time() - ts) / 86400 / half)


class Index:
    """The full-text index. `source` is the connection to memory.db, `found` the SQL condition for the rows of its
    activity table that can be looked up."""

    def __init__(self, folder, source, found):
        self.folder, self.source, self.found = folder.resolve(), source, found
        self.path = self.folder / "recall.db"
        self.db = self.open()
        if self.db:
            try:
                self.fill()
            except sqlite3.DatabaseError:
                log.warning("The search index was damaged. Making it anew.")
                self.discard()
                self.db = self.open()
                if self.db:
                    self.fill()

    def open(self):
        for _ in range(2):
            db = None
            try:
                db = sqlite3.connect(self.path, isolation_level=None)
                if db.execute("PRAGMA user_version").fetchone()[0] not in (0, VERSION):
                    raise sqlite3.DatabaseError("an index of another version")
                # `who` is whose private talk a row is, or empty for what every channel may know.
                db.executescript(f"""
                    PRAGMA journal_mode = WAL;
                    PRAGMA synchronous = NORMAL;
                    PRAGMA secure_delete = ON;
                    CREATE VIRTUAL TABLE IF NOT EXISTS said USING fts5(text, who UNINDEXED, tokenize='unicode61');
                    CREATE VIRTUAL TABLE IF NOT EXISTS known USING fts5(text, tokenize='unicode61');
                    PRAGMA user_version = {VERSION};
                """)
                return db
            except sqlite3.OperationalError as exc:
                if db:
                    db.close()
                log.warning("No search index (%s). Looking through every row instead.", exc)
                return None
            except sqlite3.DatabaseError:
                self.db = db
                self.discard()
        return None

    def close(self):
        if self.db:
            self.db.close()
            self.db = None

    def discard(self):
        self.close()
        for end in ("", "-wal", "-shm"):
            self.path.with_name(self.path.name + end).unlink(missing_ok=True)

    def fill(self):
        """Take in what was written without the index, by an older version or before a crash."""
        last = self.db.execute("SELECT MAX(rowid) FROM said").fetchone()[0] or 0
        known = self.source.execute(f"SELECT COUNT(*) FROM activity WHERE id<=? AND {self.found}", (last,))
        self.db.execute("BEGIN")
        if known.fetchone()[0] != self.db.execute("SELECT COUNT(*) FROM said").fetchone()[0]:
            self.db.execute("DELETE FROM said")
            last = 0
        rows = self.source.execute(f"{self.rows('activity.id>?')} ORDER BY activity.id", (last,))
        self.db.executemany(
            "INSERT INTO said(rowid, text, who) VALUES (?, ?, ?)", ((r[0], fold(r[1]), r[2]) for r in rows)
        )
        self.db.execute("DELETE FROM known")
        self.db.executemany(
            "INSERT INTO known(rowid, text) VALUES (?, ?)",
            ((r[0], fold(r[1])) for r in self.source.execute("SELECT id, about || ' ' || text FROM notes")),
        )
        self.db.execute("COMMIT")

    def rows(self, where):
        # What was said on Telegram is between the duck and one person.
        return f"""
            SELECT activity.id, activity.text,
                CASE WHEN channel<>'telegram' THEN '' ELSE COALESCE(person, '{NOBODY}') END AS who
            FROM activity LEFT JOIN telegram_talk ON telegram_talk.id=activity.id
            WHERE {where} AND {self.found}"""

    @contextlib.contextmanager
    def mending(self):
        """The index must never keep the duck from working. A damaged one is made anew at the next start."""
        try:
            yield
        except sqlite3.DatabaseError as exc:
            log.warning(
                "The search index failed (%s). Looking through every row until the next start.", exc
            )
            self.discard()

    def add(self, key):
        """Take in a row of the activity table, if it is one that can be looked up."""
        if self.db:
            with self.mending():
                for row in self.source.execute(self.rows("activity.id=?"), (key,)):
                    self.db.execute(
                        "INSERT INTO said(rowid, text, who) VALUES (?, ?, ?)",
                        (row[0], fold(row[1]), row[2]),
                    )

    def drop(self, keys):
        if self.db and keys:
            with self.mending():
                self.db.executemany("DELETE FROM said WHERE rowid=?", [(key,) for key in keys])

    def note(self, key, text):
        """Take in a note, or forget it without a text. Nothing of a forgotten one stays in the file."""
        if self.db:
            with self.mending():
                self.db.execute("DELETE FROM known WHERE rowid=?", (key,))
                if text is None:
                    self.db.execute("INSERT INTO known(known) VALUES ('optimize')")
                else:
                    self.db.execute("INSERT INTO known(rowid, text) VALUES (?, ?)", (key, fold(text)))

    def notes(self, query):
        """The IDs of the notes that may fit, with how well by the rarity of their words, or None without an index."""
        if self.db:
            with self.mending():
                return ranked(
                    self.db.execute(
                        "SELECT rowid, rank FROM known WHERE known MATCH ? ORDER BY rank LIMIT ?",
                        (query.match(), CANDIDATES),
                    )
                )
        return None

    @contextlib.contextmanager
    def reading(self):
        """A connection to memory.db for a thread. A large history must not hold up the duck's controls."""
        path = (self.folder / "memory.db").as_uri() + "?mode=ro"
        with contextlib.closing(sqlite3.connect(path, uri=True)) as db:
            db.row_factory = sqlite3.Row
            yield db

    def history(self, query, readers, since=None, until=None):
        """The rows of the log that fit, best first. For a thread."""
        with self.reading() as db:
            first, last = span(db, since, until)
            found = self.offered(query, readers, first, last)
            if found is None:
                found = {
                    row["id"]: 0.0
                    for row in db.execute(self.rows("activity.id BETWEEN ? AND ?"), (first, last))
                    if row["who"] in readers and query.fit(row["text"])
                }
            rows = []
            for key, rare in found.items():
                row = db.execute("SELECT * FROM activity WHERE id=?", (key,)).fetchone()
                if row and (fit := query.fit(row["text"])):
                    rows.append({**dict(row), "score": score(fit, rare, row["ts"], 30) * weight(row)})
            return sorted(rows, key=lambda row: (-row["score"], -row["id"]))

    def offered(self, query, readers, first, last):
        """The rows that may fit by the index, or None without one."""
        if not self.path.is_file():
            return None
        among = ",".join("?" * len(readers))
        try:
            with contextlib.closing(sqlite3.connect(self.path.as_uri() + "?mode=ro", uri=True)) as db:
                return ranked(
                    db.execute(
                        f"""SELECT rowid, rank FROM said WHERE said MATCH ? AND rowid BETWEEN ? AND ?
                        AND who IN ({among}) ORDER BY rank LIMIT ?""",
                        (query.match(), first, last, *readers, CANDIDATES),
                    )
                )
        except sqlite3.DatabaseError as exc:
            log.warning("The search index failed (%s). Looking through every row.", exc)
            return None

    def between(self, readers, since=None, until=None):
        """Everything said and done in a stretch of time, oldest first. For a thread."""
        with self.reading() as db:
            return self.everything(db, readers, *span(db, since, until))

    def stretch(self, reader, since, last):
        """The same for the rows after one and up to another. For a thread."""
        with self.reading() as db:
            return self.everything(db, [reader], since + 1, last)

    def everything(self, db, readers, first, last):
        rows = db.execute(
            f"SELECT * FROM activity JOIN ({self.rows('activity.id BETWEEN ? AND ?')}) USING (id) ORDER BY id",
            (first, last),
        )
        return [dict(row) for row in rows if row["who"] in readers]

    def with_answers(self, rows, readers):
        """What was found, each with what it answered or what came of it: "the blue one" means little alone."""
        shown, there = [], {row["id"] for row in rows}
        with self.reading() as db:
            for row in rows:
                pair = [row]
                if row["kind"] in ("user", "reply"):
                    after = row["kind"] == "user"
                    other = db.execute(
                        f"""SELECT * FROM activity JOIN ({self.rows("activity.id" + (">" if after else "<") + "?")}
                            AND kind=? AND channel=? AND duck=? AND ts BETWEEN ? AND ?
                            ORDER BY activity.id {"" if after else "DESC"} LIMIT 1) USING (id)""",
                        (
                            row["id"],
                            "reply" if after else "user",
                            row["channel"],
                            row["duck"],
                            row["ts"] - 600,
                            row["ts"] + 600,
                        ),
                    ).fetchone()
                    if other and other["who"] in readers and other["id"] not in there:
                        there.add(other["id"])
                        pair.insert(1 if after else 0, dict(other))
                shown += pair
        return shown


def span(db, since, until):
    """The first and the last row of a stretch of time. Rows are written in the order of their time."""
    first = last = None
    if since:
        first = db.execute("SELECT id FROM activity WHERE ts>=? ORDER BY id LIMIT 1", (since,)).fetchone()
        first = first[0] if first else 1 << 62
    if until:
        last = db.execute(
            "SELECT id FROM activity WHERE ts<? ORDER BY id DESC LIMIT 1", (until,)
        ).fetchone()
        last = last[0] if last else 0
    return first or 0, 1 << 62 if last is None else last


def ranked(rows):
    """FTS5's rank, best 1 and worst near 0, by row."""
    rows = rows.fetchall()
    best = min((rank for _, rank in rows), default=0.0) or -1.0
    return {key: rank / best for key, rank in rows}


def score(fit, rare, ts, half):
    """Mostly how many of the words are there, then how rare they are. Of two that fit alike the newer is first."""
    return (0.6 * fit + 0.4 * rare * fit) * (0.75 + 0.25 * fresh(ts, half))


def weight(row):
    """What a person said counts more than an answer to it, and that more than what a tool reported."""
    return {"user": 1.0, "reply": 0.9, "thought": 0.85, "tool": 0.75}.get(row["kind"], 0.7)
