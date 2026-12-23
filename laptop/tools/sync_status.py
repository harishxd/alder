"""Status of the WhatsApp -> laptop -> Claude -> phone pipeline. Prints one JSON line."""
import json, re, sqlite3, sys, urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from vault import config  # noqa: E402
from vault.organizer import is_partial  # noqa: E402

cfg = next(p for p in [Path.home() / ".local/state/syncthing/config.xml", Path.home() / ".config/syncthing/config.xml"] if p.exists())
KEY = re.search(r"<apikey>([^<]+)</apikey>", cfg.read_text()).group(1)


def st(path):
    req = urllib.request.Request("http://127.0.0.1:8384/rest/" + path, headers={"X-API-Key": KEY})
    return json.load(urllib.request.urlopen(req, timeout=10))


phone = next(d["deviceID"] for d in st("config/devices") if d["name"] == "Harish A35")
wa = st("db/status?folder=vault-wa-docs")
lib_phone = st(f"db/completion?folder=vault-college-stuff&device={phone}")
connected = st("system/connections")["connections"].get(phone, {}).get("connected", False)

con = sqlite3.connect(config.DB_PATH)
seen = {r[0] for r in con.execute("SELECT key FROM seen")}
files = [p for p in config.INBOX.rglob("*") if p.is_file() and not is_partial(p)
         and not any(x.startswith(".") for x in p.relative_to(config.INBOX).parts[:-1])
         and p.suffix.lower() in config.DOC_EXTS]
pending = sum(1 for p in files if f"{p}|{p.stat().st_size}|{int(p.stat().st_mtime)}" not in seen)
named_wa = con.execute("SELECT COUNT(*) FROM docs WHERE source='WhatsApp' AND named=1").fetchone()[0]
waiting = con.execute("SELECT COUNT(*) FROM docs WHERE named=0").fetchone()[0]
total = con.execute("SELECT COUNT(*) FROM docs").fetchone()[0]

print(json.dumps({
    "phone_connected": connected,
    "wa_on_phone": wa["globalFiles"], "wa_on_laptop": wa["localFiles"], "wa_still_downloading": wa["needFiles"],
    "wa_docs_on_laptop": len(files), "not_yet_read": pending, "waiting_for_claude": waiting,
    "renamed_from_whatsapp": named_wa, "library_total": total,
    "phone_library_complete_pct": round(lib_phone["completion"], 1), "phone_library_items_to_send": lib_phone["needItems"],
}))
