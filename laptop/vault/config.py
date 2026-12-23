"""Paths and settings for CollegeVault. Override any path with an environment variable."""
import os
from pathlib import Path

HOME = Path.home()
HARISH = Path(os.environ.get("VAULT_HARISH", HOME / "Harish"))

# Two-way synced with the phone. Everything the app shows lives here.
LIBRARY = Path(os.environ.get("VAULT_LIBRARY", HARISH / "College stuff"))
# Where Claude-named files are placed: LIBRARY/Sorted/<Category>/<date> <title>.ext
SORTED = LIBRARY / "Sorted"
UNSORTED = SORTED / "_Waiting for Claude"
# HTML previews of Word/Excel/PowerPoint files, synced so the phone app can show them.
PREVIEWS = LIBRARY / ".previews"
# Search index the phone app reads (synced).
PHONE_INDEX = LIBRARY / ".vault-index.json"
# The phone app drops small request files here (e.g. "Reconstruct this file"); synced to the laptop.
REQUESTS = LIBRARY / ".vault-requests"

# New files taken in per pass, and how many are read (text/OCR) at the same time.
INTAKE_BATCH = int(os.environ.get("VAULT_INTAKE_BATCH", 12))
EXTRACT_WORKERS = int(os.environ.get("VAULT_EXTRACT_WORKERS", 4))
OCR_THREADS = int(os.environ.get("VAULT_OCR_THREADS", max(1, (os.cpu_count() or 4) // 4)))

# OnlyOffice's converter makes exact PDF copies of Word/Excel/PowerPoint files,
# so the phone shows them as they really look (images, slides, layout).
X2T = Path(os.environ.get("VAULT_X2T", "/opt/onlyoffice/desktopeditors/converter/x2t"))
X2T_FONTS = Path(os.environ.get("VAULT_X2T_FONTS", HOME / ".local/share/onlyoffice/desktopeditors/data/fonts"))

# Receive-only Syncthing mirror of the phone's "WhatsApp Documents" folder.
INBOX = Path(os.environ.get("VAULT_INBOX", HARISH / ".vault-inbox"))
DOWNLOADS = Path(os.environ.get("VAULT_DOWNLOADS", HOME / "Downloads"))

# Laptop-only state: SQLite index, logs, lock.
DATA = Path(os.environ.get("VAULT_DATA", HARISH / ".vault-data"))
DB_PATH = DATA / "index.db"
LOCK_PATH = DATA / "organizer.lock"
LOG_PATH = DATA / "vault.log"

# Documents pulled in from WhatsApp and Downloads (no images: keeps memes out).
DOC_EXTS = {
    ".pdf", ".docx", ".doc", ".xlsx", ".xlsm", ".xls", ".pptx", ".ppt",
    ".csv", ".txt", ".odt", ".ods", ".odp", ".rtf",
}
# Files already inside the Library may also be images (indexed with OCR, never renamed).
IMAGE_EXTS = {".png", ".jpg", ".jpeg", ".webp"}
LIBRARY_EXTS = DOC_EXTS | IMAGE_EXTS

# Files still being written by a browser or by Syncthing.
PARTIAL_MARKERS = (".crdownload", ".part", ".partial", ".tmp", ".download")
STABLE_SECONDS = 8          # a file must be unchanged this long before we touch it

CATEGORIES = [
    "Exams & Results",
    "Timetables",
    "Circulars & Notices",
    "Question Papers",
    "Notes & Study Material",
    "Assignments & Lab",
    "Syllabus",
    "Certificates",
    "Fees & Payments",
    "Forms & Applications",
    "Placements & Internships",
    "Events & Clubs",
    "Personal",
    "Other",
]

CLAUDE_BIN = os.environ.get("VAULT_CLAUDE", str(HOME / ".local/bin/claude"))
CLAUDE_MODEL = os.environ.get("VAULT_CLAUDE_MODEL", "haiku")
NAMING_BATCH = 6            # files named per Claude call
NAMING_CHARS = 3500         # text per file sent to Claude for naming

PHONE_TEXT_CHARS = 60_000   # text per file stored in the phone's search index
POLL_SECONDS = 20
