"""Ask Claude Code (headless, on the user's Pro plan) to name and categorise documents."""
from __future__ import annotations

import json
import logging
import re
import subprocess
from dataclasses import dataclass

from . import config

log = logging.getLogger("vault")

SYSTEM = (
    "You organise a college student's documents. You reply with a JSON array only, "
    "no prose, no code fences."
)

PROMPT = """Name and categorise each document below.

For each one return an object with:
- "id": the id given
- "title": a clear, specific file name a student would search for, 3-10 words, Title Case,
  no date, no file extension, no slashes or quotes. Include subject, semester, unit, exam
  name or event when the text shows them. Example: "Internal Assessment 2 Timetable - Sem 5 CSE".
- "category": exactly one of: {categories}
- "summary": one sentence (max 25 words) saying what it is and any key date or deadline.

If the text is empty or unreadable, base the title on the original file name.

Documents:
{docs}

Reply with the JSON array only."""


@dataclass
class Naming:
    title: str
    category: str
    summary: str


class ClaudeUnavailable(Exception):
    pass


def name_batch(items: list[tuple[str, str, str]]) -> dict[str, Naming]:
    """items: (id, original_name, text). Returns id -> Naming. Raises ClaudeUnavailable."""
    docs = "\n\n".join(
        f'<doc id="{i}" original_name="{name}">\n{(text or "").strip()[: config.NAMING_CHARS]}\n</doc>'
        for i, name, text in items
    )
    prompt = PROMPT.format(categories=", ".join(config.CATEGORIES), docs=docs)
    cmd = [
        config.CLAUDE_BIN, "-p",
        "--model", config.CLAUDE_MODEL,
        "--output-format", "json",
        "--system-prompt", SYSTEM,
        "--tools", "",
        "--no-session-persistence",
    ]
    try:
        proc = subprocess.run(cmd, input=prompt, capture_output=True, text=True, timeout=240)
    except (OSError, subprocess.TimeoutExpired) as e:
        raise ClaudeUnavailable(str(e)) from e
    try:
        envelope = json.loads(proc.stdout)
    except json.JSONDecodeError as e:
        raise ClaudeUnavailable(f"bad output: {proc.stdout[:300]} {proc.stderr[:300]}") from e
    if envelope.get("is_error"):
        raise ClaudeUnavailable(str(envelope.get("result"))[:300])

    raw = str(envelope.get("result", ""))
    m = re.search(r"\[.*\]", raw, re.S)
    if not m:
        raise ClaudeUnavailable(f"no JSON array in reply: {raw[:300]}")
    out: dict[str, Naming] = {}
    for obj in json.loads(m.group(0)):
        try:
            cat = obj.get("category", "Other")
            if cat not in config.CATEGORIES:
                cat = "Other"
            title = clean_title(obj["title"])
            if title:
                out[str(obj["id"])] = Naming(title, cat, str(obj.get("summary", ""))[:300])
        except (KeyError, TypeError, AttributeError):
            continue
    return out


def clean_title(t: str) -> str:
    t = re.sub(r'[\\/:*?"<>|\x00-\x1f]', " ", str(t))
    t = re.sub(r"\s+", " ", t).strip(" .-")
    return t[:110]
