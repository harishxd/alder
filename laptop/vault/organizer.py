"""The organizer: pull new documents in, index everything, have Claude name them, export for the phone.

Nothing is ever deleted from WhatsApp's folder or from ~/Downloads: files are copied into the Library.
"""
from __future__ import annotations

import contextlib
import fcntl
import hashlib
import json
import logging
import os
import re
import shutil
import time
from datetime import datetime
from pathlib import Path

from . import config, db, extract, namer

log = logging.getLogger("vault")

_claude_backoff_until = 0.0
# Library files that are exact copies of an indexed one (found by scan_library).
_copies: set[str] = set()
_hashes: dict[tuple, str] = {}


# ---------------------------------------------------------------- helpers

def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def is_partial(p: Path) -> bool:
    n = p.name
    return (
        n.startswith((".", "~$"))
        or n.lower().endswith(config.PARTIAL_MARKERS)
        # Syncthing's own marker file, not a real document
        or (n.startswith("syncthing-folder-") and n.endswith(".txt"))
    )


def is_stable(st: os.stat_result) -> bool:
    return time.time() - st.st_mtime >= config.STABLE_SECONDS and st.st_size > 0


def unique_path(p: Path) -> Path:
    if not p.exists():
        return p
    for i in range(2, 1000):
        q = p.with_name(f"{p.stem} ({i}){p.suffix}")
        if not q.exists():
            return q
    raise RuntimeError(f"too many copies of {p}")


def rel(p: Path) -> str:
    return p.relative_to(config.LIBRARY).as_posix()


def category_from_path(relpath: str) -> str:
    """The folder a file belongs to by where it lies, or "" when only its contents can tell."""
    parts = relpath.split("/")
    if parts[0] == config.SORTED.name:
        if len(parts) < 3 or parts[1] in config.OLD_SORTED:
            return ""
        return "New" if parts[1].startswith("_") else parts[1]
    if len(parts) < 2 or parts[0].lower() in config.MIXED_FOLDERS:
        return ""
    return config.FOLDER_ALIASES.get(parts[0].lower(), parts[0])


_TYPE_WORDS = [
    ("Question Banks", r"question|\bqb\d*\b|\bpyq|previous year|important q"),
    ("Syllabus", r"syllabus|course content"),
    ("Lab & Assignments", r"\blab\b|manual|assignment|experiment|\baba\b|activity based|worksheet|programs\b|report"),
]


def guess_type(category: str, name: str) -> str:
    if category not in config.SUBJECTS:
        return ""
    name = name.replace("_", " ")
    return next((t for t, rx in _TYPE_WORDS if re.search(rx, name, re.I)), "Notes")


def title_from_stem(stem: str) -> str:
    return re.sub(r"^\d{4}-\d{2}-\d{2} ", "", stem)


@contextlib.contextmanager
def organizer_lock(blocking: bool = True):
    config.DATA.mkdir(parents=True, exist_ok=True)
    with open(config.LOCK_PATH, "w") as f:
        try:
            fcntl.flock(f, fcntl.LOCK_EX | (0 if blocking else fcntl.LOCK_NB))
        except BlockingIOError:
            yield False
            return
        try:
            yield True
        finally:
            fcntl.flock(f, fcntl.LOCK_UN)


# ---------------------------------------------------------------- step 1: intake

def intake(con) -> int:
    """Copy new documents from the WhatsApp inbox and ~/Downloads into the Library."""
    sources = []
    if config.INBOX.is_dir():
        sources += [(p, "WhatsApp") for p in config.INBOX.rglob("*")
                    if not any(x.startswith(".") for x in p.relative_to(config.INBOX).parts[:-1])]
    if config.DOWNLOADS.is_dir():
        sources += [(p, "Downloads") for p in config.DOWNLOADS.iterdir()]

    # Copy up to INTAKE_BATCH new files per pass, so a big first sync flows through
    # (named, sorted, on the phone) in small batches instead of all at the end.
    batch = []
    for p, source in sources:
        if len(batch) >= config.INTAKE_BATCH:
            break
        if not p.is_file() or is_partial(p) or p.suffix.lower() not in config.DOC_EXTS:
            continue
        st = p.stat()
        if not is_stable(st):
            continue
        key = f"{p}|{st.st_size}|{int(st.st_mtime)}"
        if con.execute("SELECT 1 FROM seen WHERE key=?", (key,)).fetchone():
            continue
        digest = sha256(p)
        if con.execute("SELECT 1 FROM docs WHERE sha=?", (digest,)).fetchone() or digest in {d for *_, d, _k in batch}:
            con.execute("INSERT OR REPLACE INTO seen (key, sha, at) VALUES (?,?,?)", (key, digest, db.now()))
            con.commit()
            continue
        config.UNSORTED.mkdir(parents=True, exist_ok=True)
        dest = config.UNSORTED / p.name
        # Left over from an interrupted pass? Reuse that copy instead of making a second one.
        if not (dest.is_file() and dest.stat().st_size == st.st_size and sha256(dest) == digest):
            dest = unique_path(dest)
            shutil.copy2(p, dest)
        batch.append((p, source, st, dest, digest, key))

    if not batch:
        return 0
    # Read text (OCR for scans) of several files at once.
    texts = _extract_many([dest for _, _, _, dest, _, _ in batch])
    for (p, source, st, dest, digest, key), text in zip(batch, texts):
        dst = dest.stat()
        con.execute(
            "INSERT INTO docs (sha,path,ext,size,mtime,source,original_name,title,category,"
            "summary,named,added,text) VALUES (?,?,?,?,?,?,?,?,?,?,0,?,?)",
            (digest, rel(dest), dest.suffix.lower(), dst.st_size, dst.st_mtime, source,
             p.name, p.stem, "New", "", st.st_mtime, text),
        )
        con.execute("INSERT OR REPLACE INTO seen (key, sha, at) VALUES (?,?,?)", (key, digest, db.now()))
        log.info("New from %s: %s", source, p.name)
    con.commit()
    return len(batch)


def _extract_many(paths: list[Path]) -> list[str]:
    if len(paths) == 1 or config.EXTRACT_WORKERS <= 1:
        return [extract.extract_text(p) for p in paths]
    import multiprocessing
    from concurrent.futures import ProcessPoolExecutor

    try:
        with ProcessPoolExecutor(min(config.EXTRACT_WORKERS, len(paths)),
                                 mp_context=multiprocessing.get_context("spawn")) as pool:
            return list(pool.map(extract.extract_text, paths))
    except Exception as e:  # noqa: BLE001
        log.warning("Parallel text reading failed (%s), reading one by one", e)
        return [extract.extract_text(p) for p in paths]


# ---------------------------------------------------------------- step 2: library scan

def scan_library(con) -> int:
    """Index every file in the Library; follow renames/moves; drop deleted files."""
    config.LIBRARY.mkdir(parents=True, exist_ok=True)
    present: set[str] = set()
    _copies.clear()
    changed = 0
    for root, dirs, files in os.walk(config.LIBRARY):
        dirs[:] = [d for d in dirs if not d.startswith(".")]
        for name in files:
            p = Path(root) / name
            if is_partial(p) or p.suffix.lower() not in config.LIBRARY_EXTS:
                continue
            r = rel(p)
            st = p.stat()
            row = con.execute("SELECT id, size, mtime FROM docs WHERE path=?", (r,)).fetchone()
            if row and row["size"] == st.st_size and abs(row["mtime"] - st.st_mtime) < 2:
                present.add(r)
                continue
            if not is_stable(st):
                if row:
                    present.add(r)
                continue
            # Remembered while the program runs: exact copies come by here on every pass.
            stamp = (r, st.st_size, st.st_mtime)
            digest = _hashes.get(stamp) or _hashes.setdefault(stamp, sha256(p))
            same = con.execute("SELECT id, path, named, title, category, doctype FROM docs WHERE sha=?", (digest,)).fetchone()
            if same:
                if same["path"] != r and (config.LIBRARY / same["path"]).exists():
                    _copies.add(r)
                    continue  # duplicate copy of a file already indexed elsewhere: skip it
                # Moved or renamed (on the phone or laptop): follow it, and take over the new name.
                old, title, cat = Path(same["path"]), same["title"], same["category"]
                if p.stem != old.stem:
                    title = title_from_stem(p.stem)
                if Path(r).parent != old.parent:
                    cat = category_from_path(r) or cat
                kind = same["doctype"] if cat == same["category"] else guess_type(cat, title)
                con.execute(
                    "UPDATE docs SET path=?, size=?, mtime=?, title=?, category=?, doctype=? WHERE id=?",
                    (r, st.st_size, st.st_mtime, title, cat, kind, same["id"]),
                )
                present.add(r)
                changed += 1
                continue
            if row:  # same path, new content
                con.execute("DELETE FROM docs WHERE id=?", (row["id"],))
            waiting = p.parent == config.UNSORTED
            # Back from the phone's bin: it keeps the name and folder it had.
            was = con.execute("SELECT * FROM gone WHERE sha=?", (digest,)).fetchone()
            cat = "New" if waiting else category_from_path(r)
            if was:
                waiting = False
                con.execute("DELETE FROM gone WHERE sha=?", (digest,))
                cat = cat if cat not in ("", "New") else was["category"]
            title = was["title"] if was else p.stem
            con.execute(
                "INSERT INTO docs (sha,path,ext,size,mtime,source,original_name,title,category,doctype,"
                "summary,named,added,text,keywords) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                (digest, r, p.suffix.lower(), st.st_size, st.st_mtime, was["source"] if was else "Library",
                 was["original_name"] if was else p.name, title, cat,
                 was["doctype"] if was and was["category"] == cat else guess_type(cat, title),
                 was["summary"] if was else "", 0 if waiting else 1,
                 was["added"] if was else st.st_mtime, was["text"] if was else extract.extract_text(p),
                 was["keywords"] if was else ""),
            )
            con.commit()
            present.add(r)
            changed += 1
            log.info("Indexed %s", r)

    for row in con.execute("SELECT id, path FROM docs").fetchall():
        if row["path"] not in present and not (config.LIBRARY / row["path"]).exists():
            con.execute(
                "INSERT OR REPLACE INTO gone (sha, title, category, doctype, summary, source, original_name, added, text, at,"
                " keywords) SELECT sha, title, category, doctype, summary, source, original_name,"
                " added, text, ?, keywords FROM docs WHERE id=? AND named=1", (db.now(), row["id"]))
            con.execute("DELETE FROM docs WHERE id=?", (row["id"],))
            changed += 1
            log.info("Removed (deleted) %s", row["path"])
    con.commit()
    return changed


# ---------------------------------------------------------------- step 3: Claude naming

def name_pending(con) -> int:
    global _claude_backoff_until
    if time.time() < _claude_backoff_until:
        return 0
    rows = con.execute(
        "SELECT id, path, original_name, text, added FROM docs WHERE named=0 ORDER BY added"
    ).fetchall()
    done = 0
    for i in range(0, len(rows), config.NAMING_BATCH):
        batch = rows[i : i + config.NAMING_BATCH]
        try:
            names = namer.name_batch([(str(r["id"]), r["original_name"], r["text"]) for r in batch])
        except namer.ClaudeUnavailable as e:
            log.warning("Claude naming unavailable, will retry in 10 min: %s", e)
            _claude_backoff_until = time.time() + 600
            break
        for r in batch:
            n = names.get(str(r["id"]))
            src = config.LIBRARY / r["path"]
            if not n or not src.exists():
                continue
            date = datetime.fromtimestamp(r["added"]).strftime("%Y-%m-%d")
            folder = config.SORTED / n.category
            folder.mkdir(parents=True, exist_ok=True)
            dest = unique_path(folder / f"{date} {n.title}{src.suffix.lower()}")
            shutil.move(src, dest)
            st = dest.stat()
            con.execute(
                "UPDATE docs SET path=?, title=?, category=?, doctype=?, summary=?, named=1, size=?, mtime=? WHERE id=?",
                (rel(dest), n.title, n.category, n.doctype, n.summary, st.st_size, st.st_mtime, r["id"]),
            )
            con.commit()
            done += 1
            log.info("Claude named: %s -> %s", r["original_name"], rel(dest))
    with contextlib.suppress(OSError):
        if config.UNSORTED.exists() and not any(config.UNSORTED.iterdir()):
            config.UNSORTED.rmdir()
    return done


def sort_in_place(con) -> int:
    """Files lying in a mixed folder (or loose in the library): find out what they are, leave them where they are."""
    global _claude_backoff_until
    if time.time() < _claude_backoff_until:
        return 0
    rows = con.execute("SELECT id, original_name, text FROM docs WHERE named=1 AND category='' ORDER BY id").fetchall()
    done = 0
    for i in range(0, len(rows), config.NAMING_BATCH):
        batch = rows[i : i + config.NAMING_BATCH]
        try:
            names = namer.name_batch([(str(r["id"]), r["original_name"], r["text"]) for r in batch])
        except namer.ClaudeUnavailable as e:
            log.warning("Claude sorting unavailable, will retry in 10 min: %s", e)
            _claude_backoff_until = time.time() + 600
            break
        for r in batch:
            n = names.get(str(r["id"]))
            # No answer for this one: file it under Other rather than asking again every 20 seconds.
            con.execute("UPDATE docs SET category=?, doctype=?, summary=? WHERE id=?",
                        (n.category, n.doctype, n.summary, r["id"]) if n else ("Other", "", "", r["id"]))
            con.commit()
            done += 1
    return done


def to_read(category: str, text: str) -> str:
    """What Claude reads for the keywords: the whole document, or parts from all over it when it is a very long one."""
    text = re.sub(r"[ \t]+", " ", re.sub(r"\s*\n\s*", "\n", text or "")).strip()
    limit = config.KEYWORD_CHARS if category in config.SUBJECTS else config.KEYWORD_CHARS_OTHER
    if len(text) <= limit:
        return text
    n = 12
    piece, step = limit // n, len(text) / n
    return "\n[...]\n".join(text[int(i * step) : int(i * step) + piece] for i in range(n))


def write_keywords(con, calls: int = config.KEYWORD_CALLS) -> int:
    """Hidden search words for every document that has none yet, newest first; the rest follow in the next passes."""
    global _claude_backoff_until
    done = 0
    for _ in range(calls):
        if time.time() < _claude_backoff_until:
            break
        rows = con.execute(
            "SELECT id, title, category, text, keywords_asked FROM docs WHERE keywords='' AND named=1 AND category<>''"
            " AND keywords_asked<3 ORDER BY keywords_asked, added DESC LIMIT 8"
        ).fetchall()
        batch, size = [], 0
        for r in rows:
            text = to_read(r["category"], r["text"])
            if batch and (size + len(text) > config.KEYWORD_BATCH_CHARS or r["keywords_asked"]):
                break
            batch.append((str(r["id"]), r["title"], r["category"], text))
            size += len(text)
            if r["keywords_asked"]:
                break  # went wrong before: on its own this time
        if not batch:
            break
        try:
            words = namer.keywords_batch(batch)
        except namer.BadAnswer as e:
            log.warning("Keywords: unusable answer (%s)", e)
            words = {}
        except namer.ClaudeUnavailable as e:
            log.warning("Claude keywords unavailable, will retry in 10 min: %s", e)
            _claude_backoff_until = time.time() + 600
            break
        for i, *_rest in batch:
            con.execute("UPDATE docs SET keywords=?, keywords_asked=keywords_asked+1 WHERE id=?", (words.get(i, ""), int(i)))
        con.commit()
        done += len(words)
    return done


# ---------------------------------------------------------------- step 4: previews + phone index

def preview_file(sha: str, ext: str) -> Path | None:
    """The phone preview for a doc: the newest exact PDF copy (rebuilds are <key>-rN.pdf), else the HTML fallback."""
    key = sha[:20]
    pdfs = list(config.PREVIEWS.glob(f"{key}.pdf")) + list(config.PREVIEWS.glob(f"{key}-r*.pdf"))
    if pdfs:
        return max(pdfs, key=lambda f: f.stat().st_mtime)
    html_ = config.PREVIEWS / f"{key}.html"
    return html_ if html_.exists() else None


def handle_requests(con) -> int:
    """Requests from the phone app. "rebuild": make the document's preview again from scratch.
    Odd attempts use the exact converter (fixes one-off glitches), even attempts the simple
    fallback engine (always readable). The request file is deleted when done."""
    if not config.REQUESTS.is_dir():
        return 0
    done = 0
    for req in sorted(config.REQUESTS.glob("*.json")):
        if req.name.startswith(".") or ".sync-conflict" in req.name:
            continue
        try:
            data = json.loads(req.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            if time.time() - req.stat().st_mtime > 120:
                req.unlink(missing_ok=True)  # broken or half-synced for too long
            continue
        row = con.execute("SELECT sha, path, ext FROM docs WHERE path=?", (data.get("path", ""),)).fetchone()
        if data.get("action") == "rebuild" and row:
            key, src = row["sha"][:20], config.LIBRARY / row["path"]
            attempt = int(data.get("attempt", 1))
            tmp = config.DATA / f"rebuild-{key}.pdf"
            ok = False
            if attempt % 2 == 0:
                ok = extract.build_simple_pdf(src, tmp)
            if not ok and row["ext"] in extract.EXACT_EXTS:
                ok = extract.build_exact_pdf(src, tmp)
            if not ok and attempt % 2 == 1:
                ok = extract.build_simple_pdf(src, tmp)
            if ok:
                config.PREVIEWS.mkdir(parents=True, exist_ok=True)
                for old in list(config.PREVIEWS.glob(f"{key}.pdf")) + list(config.PREVIEWS.glob(f"{key}-r*.pdf")):
                    old.unlink(missing_ok=True)
                os.replace(tmp, config.PREVIEWS / f"{key}-r{attempt}.pdf")
                (config.DATA / "exact-failed" / key).unlink(missing_ok=True)
                log.info("Rebuilt (attempt %d, %s): %s", attempt,
                         "simple" if attempt % 2 == 0 else "exact", row["path"])
            else:
                log.warning("Could not rebuild %s", row["path"])
        req.unlink(missing_ok=True)
        done += 1
    return done


def build_previews(con) -> None:
    config.PREVIEWS.mkdir(parents=True, exist_ok=True)
    wanted = set()
    for r in con.execute("SELECT sha, path, ext FROM docs").fetchall():
        key, src = r["sha"][:20], config.LIBRARY / r["path"]
        if r["ext"] in extract.EXACT_EXTS:
            current = preview_file(r["sha"], r["ext"])
            if current is not None and current.suffix == ".pdf":
                wanted.add(current.name)  # exact copy (or a rebuild of it) is enough, no HTML needed
                continue
            pdf = config.PREVIEWS / f"{key}.pdf"
            failed = config.DATA / "exact-failed" / key
            if not failed.exists():
                tmp = config.DATA / f"exact-{key}.pdf"
                if extract.build_exact_pdf(src, tmp):
                    os.replace(tmp, pdf)
                    wanted.add(pdf.name)
                    log.info("Exact copy made: %s", r["path"])
                    continue
                failed.parent.mkdir(parents=True, exist_ok=True)
                failed.touch()  # don't retry a broken file every 20 s
        else:
            current = preview_file(r["sha"], r["ext"])
            if current is not None and current.suffix == ".pdf":
                wanted.add(current.name)  # a rebuild made from the Reconstruct button
                continue
        if r["ext"] not in extract.PREVIEW_EXTS:
            continue
        out = config.PREVIEWS / f"{key}.html"
        wanted.add(out.name)
        if out.exists():
            continue
        page = extract.build_preview(src)
        if page:
            out.write_text(page, encoding="utf-8")
    for f in list(config.PREVIEWS.glob("*.html")) + list(config.PREVIEWS.glob("*.pdf")):
        if f.name not in wanted:
            f.unlink()


def export_phone_index(con) -> bool:
    docs = []
    for r in con.execute(
        "SELECT id, sha, path, ext, size, source, original_name, title, category, doctype, summary, added, text, named, keywords"
        " FROM docs ORDER BY added DESC"
    ).fetchall():
        prev = preview_file(r["sha"], r["ext"])
        docs.append({
            "id": r["id"],
            "path": r["path"],
            "title": r["title"],
            "category": r["category"] or "Other",
            "type": r["doctype"],
            "summary": r["summary"],
            "keywords": r["keywords"],
            "source": r["source"],
            "original": r["original_name"],
            "added": int(r["added"] * 1000),
            "size": r["size"],
            "ext": r["ext"].lstrip("."),
            "preview": f".previews/{prev.name}" if prev else None,
            "claude": bool(r["named"] and r["summary"] and r["path"].startswith(config.SORTED.name + "/")),
            "text": (r["text"] or "")[: config.PHONE_TEXT_CHARS],
        })
    # Every WhatsApp/Downloads file already handled (also skipped duplicates), as "name|size",
    # so the phone app does not list them again as new.
    known = set()
    for (key,) in con.execute("SELECT key FROM seen"):
        path, _, rest = key.rpartition("|")
        path, _, size = path.rpartition("|")
        if path and size.isdigit():
            known.add(f"{Path(path).name.lower()}|{size}")
    # Byte-for-byte copies of a listed file: the phone leaves them out, so nothing shows twice.
    payload = json.dumps({"version": 1, "known": sorted(known), "copies": sorted(_copies), "docs": docs}, ensure_ascii=False, separators=(",", ":"))
    if config.PHONE_INDEX.exists() and config.PHONE_INDEX.read_text(encoding="utf-8") == payload:
        return False
    tmp = config.DATA / "phone-index.tmp"
    tmp.write_text(payload, encoding="utf-8")
    os.replace(tmp, config.PHONE_INDEX)
    return True


# ---------------------------------------------------------------- one full pass

def run_once(blocking: bool = True) -> dict | None:
    with organizer_lock(blocking) as got:
        if not got:
            return None
        con = db.connect()
        try:
            # New files are named first, so they never wait behind a slow OCR scan.
            stats = {"requests": handle_requests(con)}
            if stats["requests"]:
                export_phone_index(con)  # the phone sees a rebuilt file at once, not after the next batch
            stats["new"] = intake(con)
            stats["named"] = name_pending(con)
            if stats["named"] or stats["requests"]:
                build_previews(con)
                export_phone_index(con)
            stats["library_changes"] = scan_library(con)
            stats["named"] += name_pending(con)
            stats["named"] += sort_in_place(con)
            if stats["named"]:
                export_phone_index(con)
            stats["keywords"] = write_keywords(con)
            build_previews(con)
            stats["phone_index_updated"] = export_phone_index(con)
            stats["total_docs"] = con.execute("SELECT COUNT(*) FROM docs").fetchone()[0]
            stats["waiting_for_claude"] = con.execute("SELECT COUNT(*) FROM docs WHERE named=0").fetchone()[0]
            return stats
        finally:
            con.close()


def watch() -> None:
    import pymupdf  # noqa: F401  a broken install must stop here, not name files without reading them

    log.info("CollegeVault watching %s, %s -> %s", config.INBOX, config.DOWNLOADS, config.LIBRARY)
    while True:
        try:
            stats = run_once()
            if stats and (stats["new"] or stats["library_changes"] or stats["named"] or stats["requests"] or stats["keywords"]):
                log.info("Pass: %s", stats)
        except Exception:  # noqa: BLE001
            log.exception("Organizer pass failed")
        time.sleep(config.POLL_SECONDS)
