"""MCP server for Claude Desktop: full-text search over every document in the Library."""
from __future__ import annotations

import logging
import threading
import time
from datetime import datetime

from mcp.server.mcpserver import MCPServer

from . import config, db, organizer
from .cli import setup_logging

INSTRUCTIONS = """\
College documents connector for Harish: every PDF, Word, Excel and PowerPoint file from his
WhatsApp college groups, his Downloads folder and his "College stuff" folder, with full text
(scanned PDFs are OCR'd). File names were chosen by Claude to describe the contents.

Whenever a question could be answered by a college document (exams, timetables, circulars,
notes, syllabus, fees, certificates, deadlines, marks, events, placements), call
search_documents FIRST, with several different phrasings if the first finds nothing, then
read_document on the best matches before answering. Never answer from memory when a
document might say otherwise. Cite the file name and its date in your answer."""

mcp = MCPServer("college-docs", instructions=INSTRUCTIONS)
log = logging.getLogger("vault")


def _con():
    return db.connect()


def _date(ts: float) -> str:
    return datetime.fromtimestamp(ts).strftime("%d %b %Y")


@mcp.tool()
def search_documents(query: str, category: str | None = None, limit: int = 10) -> str:
    """Full-text search across every college document's contents, title and summary.

    query: words to look for, e.g. "internal assessment timetable" or "fee last date".
    category: optional, one of the categories from browse_documents().
    Returns matching files (best first) with a snippet of the matching text.
    """
    con = _con()
    rows = db.search(con, query, category, max(1, min(limit, 30)))
    if not rows:
        total = con.execute("SELECT COUNT(*) FROM docs").fetchone()[0]
        return (f"No matches for {query!r} among {total} documents. Try other words, "
                "a subject name, or list_recent_documents().")
    out = []
    for r in rows:
        out.append(
            f"- path: {r['path']}\n  title: {r['title']} | category: {r['category']} | "
            f"from: {r['source']} | received: {_date(r['added'])}\n"
            + (f"  summary: {r['summary']}\n" if r["summary"] else "")
            + f"  match: {r['snip']}"
        )
    return "\n".join(out)


@mcp.tool()
def read_document(path: str, offset: int = 0, max_chars: int = 25000) -> str:
    """Read a document's full extracted text. path: the path given by search or list tools.

    Long documents are returned in parts: call again with the offset given at the end.
    """
    con = _con()
    r = con.execute("SELECT * FROM docs WHERE path=?", (path,)).fetchone()
    if not r:
        r = con.execute("SELECT * FROM docs WHERE path LIKE ? ORDER BY added DESC",
                        (f"%{path}%",)).fetchone()
    if not r:
        return f"No document at {path!r}. Use search_documents to find the path."
    text = r["text"] or "(no readable text: this file could only be indexed by its name)"
    part = text[offset : offset + max_chars]
    head = (f"{r['title']}\npath: {r['path']}\ncategory: {r['category']} | from: {r['source']} | "
            f"received: {_date(r['added'])} | original name: {r['original_name']}\n"
            + (f"summary: {r['summary']}\n" if r["summary"] else "") + "-" * 40 + "\n")
    end = offset + len(part)
    tail = (f"\n\n[... {len(text) - end} more characters: call read_document with offset={end}]"
            if end < len(text) else "")
    return head + part + tail


@mcp.tool()
def list_recent_documents(days: int = 14, limit: int = 40) -> str:
    """List documents received in the last N days, newest first."""
    con = _con()
    since = time.time() - days * 86400
    rows = con.execute(
        "SELECT path, title, category, source, added, summary FROM docs WHERE added >= ?"
        " ORDER BY added DESC LIMIT ?", (since, limit)).fetchall()
    if not rows:
        return f"No documents in the last {days} days."
    return "\n".join(f"- {_date(r['added'])} [{r['category']}] {r['path']}"
                     + (f" — {r['summary']}" if r["summary"] else "") for r in rows)


@mcp.tool()
def browse_documents(category: str | None = None) -> str:
    """Without a category: list categories with counts. With one: list its documents."""
    con = _con()
    if not category:
        rows = con.execute("SELECT category, COUNT(*) n FROM docs GROUP BY category ORDER BY n DESC").fetchall()
        return "\n".join(f"- {r['category']}: {r['n']}" for r in rows) or "No documents indexed yet."
    rows = con.execute("SELECT path, added FROM docs WHERE category=? ORDER BY added DESC",
                       (category,)).fetchall()
    return "\n".join(f"- {_date(r['added'])} {r['path']}" for r in rows) or f"Nothing in {category!r}."


@mcp.tool()
def refresh_documents() -> str:
    """Pick up files that arrived in the last few seconds (normally automatic)."""
    stats = organizer.run_once(blocking=False)
    if stats is None:
        return "The organizer is already running a pass; results will appear in a moment."
    return f"Index refreshed: {stats}"


def _background_refresh():
    try:
        organizer.run_once(blocking=False)
    except Exception:  # noqa: BLE001
        log.exception("startup refresh failed")


def main() -> None:
    setup_logging(to_stderr=False)  # stdout belongs to the MCP protocol
    threading.Thread(target=_background_refresh, daemon=True).start()
    mcp.run()


if __name__ == "__main__":
    main()
