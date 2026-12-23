"""vault run | watch | search <words> | stats"""
from __future__ import annotations

import argparse
import json
import logging
import sys

from . import config, db, organizer


def setup_logging(to_stderr: bool = True) -> None:
    config.DATA.mkdir(parents=True, exist_ok=True)
    handlers: list[logging.Handler] = [logging.FileHandler(config.LOG_PATH)]
    if to_stderr:
        handlers.append(logging.StreamHandler(sys.stderr))
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s", handlers=handlers)


def main() -> None:
    ap = argparse.ArgumentParser(prog="vault")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("run", help="one pass: intake, index, Claude naming, phone export")
    sub.add_parser("watch", help="keep running passes (used by the background service)")
    s = sub.add_parser("search", help="full-text search")
    s.add_argument("words", nargs="+")
    sub.add_parser("stats")
    a = ap.parse_args()
    setup_logging()

    if a.cmd == "run":
        print(json.dumps(organizer.run_once(), indent=2))
    elif a.cmd == "watch":
        organizer.watch()
    elif a.cmd == "search":
        con = db.connect()
        for r in db.search(con, " ".join(a.words)):
            print(f"[{r['category']}] {r['path']}\n    {r['snip']}\n")
    elif a.cmd == "stats":
        con = db.connect()
        for r in con.execute("SELECT category, COUNT(*) n FROM docs GROUP BY category ORDER BY n DESC"):
            print(f"{r['n']:5}  {r['category']}")


if __name__ == "__main__":
    main()
