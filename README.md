# Alder

An Android app that finds, reads and searches all your documents: PDF, Word, Excel and PowerPoint, shown exactly as they look on a computer. It works on its own, or together with a laptop program that uses Claude to give every file a proper name and folder.

**Install:** download `Alder.apk` from the [Releases](../../releases) page and open it on your phone (Android 11 or newer). For older 32-bit phones use `Alder-old-32bit-phones.apk`.

## What it does

- **Folders by subject** (Mathematics, Chemistry, EC, AI, C Programming...), then Timetables, Courses & Certificates, Exams & Results and so on. Question banks sit with their subject.
- **Search inside every file.** Claude also reads each file and writes hidden search keywords, so "module 5 question bank" finds the right one even if the file never says it. They only show under ⋮ → Details.
- **Reader:** find in the document, select and copy text, highlights in four colours, bookmarks, page overview, night and warm pages, a scroll bar, printing, and it remembers your page.
- **Files:** rename, move, select many, favorites, a 30-day bin, and Clean up, which finds copies with the same text.
- **Scan** paper to PDF. **Read aloud** if the phone has a voice app switched on.
- **9 themes**, each light and dark, and two home styles.

Limits: it does not edit, fill in or sign PDFs. Highlights are kept in the app, not written into the file. Find and text selection need Android 15 or newer.

## What is in here

- `android/`: the app (Kotlin, Jetpack Compose)
- `laptop/`: the laptop program that reads, names and sorts files (Python)
- `engine/`: script that unpacks the LibreOffice engine used to show Office files

The app was first called Vault, so the code and the notes below still use that name.

## Not in this repository

- **The signing key** (`android/keystore/vault.jks`). Release builds need it, plus `android/keystore/signing.properties` with `storePassword`, `keyAlias` and `keyPassword`.
- **The LibreOffice engine**, because it is too big for GitHub. Download the F-Droid APK named in `engine/prepare.sh` into `engine/dl/`, then run the script before building.

---

## How the whole system works: WhatsApp & Downloads → Claude-named library → phone app + Claude Desktop

```
WhatsApp (auto-download Documents)          ~/Downloads (browser downloads)
   │ Syncthing folder "vault-whatsapp" (phone: Send Only → laptop: Receive Only)
   ▼                                              │
~/Harish/.vault-inbox  ───────────────┬───────────┘
                                      ▼
                    laptop service "college-vault" (copies, never deletes originals)
                    • text extraction + OCR for scanned PDFs
                    • Claude Code (headless, Pro plan) picks name + folder + search keywords
                    • ~/Harish/College stuff/Sorted/<Folder>/<date> <Title>.pdf
                    • search index for Claude Desktop + .vault-index.json for the phone
                                      │
       Syncthing folder "vault-college-stuff" (two-way, laptop keeps a trash can)
                                      ▼
                         Phone: Vault app (browse, read, search inside files)
```

## Phone setup (once)

1. **WhatsApp** → Settings → Storage and data → Media auto-download →
   *When using mobile data* → tick **Documents**; *When connected on Wi-Fi* → tick **Documents**.
2. **Syncthing-Fork** (already installed): give it **All files access**, and in Android Settings → Apps →
   Syncthing → Battery → **Unrestricted**. Also Settings → Battery → Background usage limits →
   **Never sleeping apps** → add Syncthing.
3. In Syncthing on the phone you will see two folder invitations from `cachyos`. Accept both:
   - **Vault - WhatsApp Documents** → folder path
     `/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents`,
     folder type **Send Only**.
   - **Vault - College stuff** → folder path `/storage/emulated/0/College stuff`, type **Send & Receive**.
4. Install `Alder.apk` (allow "install unknown apps" for your file manager once), open it,
   tap **Allow access**, and it finds the folder on its own.

## Laptop (already done)

- Service: `systemctl --user status college-vault` (starts at login, runs every 20 s).
- Log: `~/Harish/.vault-data/vault.log`
- Manual pass: `"$HOME/Harish/alder file reader/laptop/.venv/bin/vault" run`
- Search from the terminal: `"$HOME/Harish/alder file reader/laptop/.venv/bin/vault" search fee last date`
- Claude Desktop connector **college-docs** is in `~/.config/Claude/claude_desktop_config.json`
  (backup: `claude_desktop_config.json.bak-before-college-docs`). Restart Claude Desktop once to load it.
- In each of your 2 Claude Projects, add this to the project instructions:
  > For anything about college (exams, timetables, circulars, notes, syllabus, fees, certificates,
  > deadlines), always search my documents with the college-docs tools first and cite the file.

## Rules it follows

- Files from WhatsApp and Downloads are **copied**; originals are never moved or deleted.
- Only new files (WhatsApp/Downloads, or anything you drop into `Sorted/_Waiting for Claude`) get
  renamed. Your existing `College stuff` files keep their names and are indexed for search.
- Duplicates (same file forwarded to several groups) are kept once.
- If Claude is unavailable (offline / usage limit), files wait in `Sorted/_Waiting for Claude` and
  are named on a later pass.
- Rename or move a file on the phone, and the laptop follows it, keeping it searchable.

## Rebuild the app

```
cd android && JAVA_HOME=~/.local/opt/jdk17 ANDROID_HOME=~/Android/Sdk ./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```
