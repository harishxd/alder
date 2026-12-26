"""SQLite index with full-text search (FTS5) over every document's text."""
from __future__ import annotations

import re
import sqlite3
import time
from pathlib import Path

from . import config

SCHEMA = """
CREATE TABLE IF NOT EXISTS docs (
    id            INTEGER PRIMARY KEY,
    sha           TEXT UNIQUE NOT NULL,
    path          TEXT NOT NULL,          -- relative to LIBRARY
    ext           TEXT NOT NULL,
    size          INTEGER NOT NULL,
    mtime         REAL NOT NULL,
    source        TEXT NOT NULL,          -- WhatsApp | Downloads | Library
    original_name TEXT NOT NULL,
    title         TEXT NOT NULL,
    category      TEXT NOT NULL,
    summary       TEXT NOT NULL DEFAULT '',
    named         INTEGER NOT NULL DEFAULT 0,  -- 1 once Claude has named it
    added         REAL NOT NULL,
    text          TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS docs_path ON docs(path);
-- Inbox/Downloads files already handled (by path+size+mtime), so we never re-hash them.
-- What was known about a deleted file, so restoring it from the phone's bin brings its name and folder back.
CREATE TABLE IF NOT EXISTS gone (
    sha TEXT PRIMARY KEY, title TEXT, category TEXT, doctype TEXT, summary TEXT, source TEXT,
    original_name TEXT, added REAL, text TEXT, at REAL
);
CREATE TABLE IF NOT EXISTS seen (
    key   TEXT PRIMARY KEY,
    sha   TEXT NOT NULL,
    at    REAL NOT NULL
);
"""

FTS = """
CREATE VIRTUAL TABLE IF NOT EXISTS docs_fts USING fts5(
    title, summary, original_name, path, text, keywords,
    content='docs', content_rowid='id', tokenize='porter unicode61'
);
CREATE TRIGGER IF NOT EXISTS docs_ai AFTER INSERT ON docs BEGIN
  INSERT INTO docs_fts(rowid, title, summary, original_name, path, text, keywords)
  VALUES (new.id, new.title, new.summary, new.original_name, new.path, new.text, new.keywords);
END;
CREATE TRIGGER IF NOT EXISTS docs_ad AFTER DELETE ON docs BEGIN
  INSERT INTO docs_fts(docs_fts, rowid, title, summary, original_name, path, text, keywords)
  VALUES ('delete', old.id, old.title, old.summary, old.original_name, old.path, old.text, old.keywords);
END;
CREATE TRIGGER IF NOT EXISTS docs_au AFTER UPDATE ON docs BEGIN
  INSERT INTO docs_fts(docs_fts, rowid, title, summary, original_name, path, text, keywords)
  VALUES ('delete', old.id, old.title, old.summary, old.original_name, old.path, old.text, old.keywords);
  INSERT INTO docs_fts(rowid, title, summary, original_name, path, text, keywords)
  VALUES (new.id, new.title, new.summary, new.original_name, new.path, new.text, new.keywords);
END;
"""


def connect(path: Path | None = None) -> sqlite3.Connection:
    path = path or config.DB_PATH
    path.parent.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(path, timeout=30)
    con.row_factory = sqlite3.Row
    con.execute("PRAGMA journal_mode=WAL")
    con.executescript(SCHEMA)
    if "doctype" not in {r[1] for r in con.execute("PRAGMA table_info(docs)")}:
        # What a document of a subject is: Question Banks, Notes, Lab & Assignments or Syllabus.
        con.execute("ALTER TABLE docs ADD COLUMN doctype TEXT NOT NULL DEFAULT ''")
    for table in ("docs", "gone"):
        if "keywords" not in {r[1] for r in con.execute(f"PRAGMA table_info({table})")}:
            # Search words Claude wrote after reading the document; never shown in lists.
            con.execute(f"ALTER TABLE {table} ADD COLUMN keywords TEXT NOT NULL DEFAULT ''")
    if "keywords_asked" not in {r[1] for r in con.execute("PRAGMA table_info(docs)")}:
        con.execute("ALTER TABLE docs ADD COLUMN keywords_asked INTEGER NOT NULL DEFAULT 0")
    if "keywords" not in {r[1] for r in con.execute("PRAGMA table_info(docs_fts)")}:
        con.executescript(
            "BEGIN IMMEDIATE; DROP TRIGGER IF EXISTS docs_ai; DROP TRIGGER IF EXISTS docs_ad; DROP TRIGGER IF EXISTS docs_au;"
            "DROP TABLE IF EXISTS docs_fts;" + FTS + "INSERT INTO docs_fts(docs_fts) VALUES ('rebuild'); COMMIT;"
        )
    return con


def now() -> float:
    return time.time()


# ---------------------------------------------------------------- search

_WORD = re.compile(r"[\w]+", re.UNICODE)


def fts_queries(q: str) -> list[str]:
    """All-words query first, then any-word, both with prefix matching."""
    words = [w for w in _WORD.findall(q.lower()) if len(w) > 1 or w.isdigit()]
    if not words:
        return []
    terms = [f'"{w}"*' for w in words]
    qs = [" AND ".join(terms)]
    if len(terms) > 1:
        qs.append(" OR ".join(terms))
    return qs


def search(con, query: str, category: str | None = None, limit: int = 10):
    for fq in fts_queries(query):
        sql = (
            "SELECT d.id, d.path, d.title, d.category, d.summary, d.source, d.added, d.original_name,"
            " snippet(docs_fts, 4, '[', ']', ' … ', 24) AS snip,"
            " bm25(docs_fts, 10.0, 6.0, 4.0, 3.0, 1.0, 6.0) AS score"
            " FROM docs_fts JOIN docs d ON d.id = docs_fts.rowid"
            " WHERE docs_fts MATCH ?"
        )
        args: list = [fq]
        if category:
            sql += " AND d.category = ?"
            args.append(category)
        sql += " ORDER BY score LIMIT ?"
        args.append(limit)
        rows = con.execute(sql, args).fetchall()
        if rows:
            return rows
    return []
