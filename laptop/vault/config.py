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

# School subjects come first; everything that belongs to one (question banks, notes, lab work, syllabus) goes there.
SUBJECTS = {
    "Mathematics": "maths, applied mathematics, linear algebra, calculus, MATLAB lab",
    "Chemistry": "applied chemistry, materials, batteries, corrosion, sensors, green chemistry",
    "EC": "electronics: diodes, rectifiers, op-amps, digital electronics, embedded systems, Multisim",
    "AI": "artificial intelligence, machine learning, search algorithms, computer vision, NLP",
    "C Programming": "programming in C (POP / PIC), pointers, arrays, structures, stack and queue in C",
    "Kannada": "Samskrutika Kannada, Balake Kannada",
    "Design Thinking": "design thinking and tinkering lab, Tinkercad",
    "Other Subjects": "any other subject: biology, physics, DSA, C++, web development, English...",
}
# What a document inside a subject is. The phone app shows these as filters.
TYPES = ["Question Banks", "Notes", "Lab & Assignments", "Syllabus"]

OTHER_CATEGORIES = {
    "Timetables": "class timetables, exam and test schedules, calendar of events, bus timings",
    "Exams & Results": "seating arrangements, room allotments, marks cards, results",
    "Courses & Certificates": "Coursera and other online courses, any certificate",
    "Circulars & Notices": "official college circulars, notices, regulations, holidays",
    "Projects & Hackathons": "the student's project reports and slides, ideathons, hackathons, problem statements",
    "Events & Clubs": "clubs, workshops, posters, event schedules",
    "Student Lists": "mentor-mentee lists, section and batch lists, team and contact lists",
    "Admissions": "CET, COMEDK, KEA, PUC: applications, rank cards, options, cutoffs",
    "Fees & Payments": "fees, invoices, receipts, scholarships",
    "Forms & Applications": "forms, templates and applications to fill in",
    "Placements & Internships": "resumes, internships, jobs",
    "Personal": "identity documents, complaints, private papers",
    "Other": "nothing else fits",
}
CATEGORIES = [*SUBJECTS, *OTHER_CATEGORIES]

# Folders made by hand keep their place on disk; the app shows them under the subject's name.
FOLDER_ALIASES = {
    "maths": "Mathematics", "math": "Mathematics", "mathematics": "Mathematics",
    "chemistry": "Chemistry", "ec": "EC", "electronics": "EC", "ai": "AI",
    "c programming": "C Programming", "kannada": "Kannada",
}


# Folders of the first version, before documents were sorted by subject. A file saved into one again (an editor
# that still had it open) is sorted by its contents.
OLD_SORTED = {"Notes & Study Material", "Assignments & Lab", "Question Papers", "Syllabus", "Certificates"}


def _mixed_folders() -> set[str]:
    """Hand-made folders with a bit of everything: each file in them is sorted by what it is, without moving it.
    One name per line in DATA/mixed-folders.txt."""
    try:
        return {x.strip().lower() for x in (DATA / "mixed-folders.txt").read_text(encoding="utf-8").splitlines() if x.strip()}
    except OSError:
        return set()


MIXED_FOLDERS = _mixed_folders()

CLAUDE_BIN = os.environ.get("VAULT_CLAUDE", str(HOME / ".local/bin/claude"))
CLAUDE_MODEL = os.environ.get("VAULT_CLAUDE_MODEL", "haiku")
NAMING_BATCH = 6            # files named per Claude call
NAMING_CHARS = 3500         # text per file sent to Claude for naming

KEYWORD_CHARS = 60_000      # text per study document Claude reads to write its hidden search keywords (nearly always all of it)
KEYWORD_CHARS_OTHER = 8000  # the same for lists, circulars and so on, where the start says it all
KEYWORD_BATCH_CHARS = 90_000
KEYWORD_CALLS = 2           # Claude calls per pass, so new files never wait behind a long queue
PHONE_TEXT_CHARS = 60_000   # text per file stored in the phone's search index
POLL_SECONDS = 20
