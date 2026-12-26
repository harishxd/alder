"""Pull text out of documents (with OCR for scans) and build HTML previews for the phone app."""
from __future__ import annotations

import csv
import html
import io
import logging
import os
from pathlib import Path

log = logging.getLogger("vault")

OCR_MAX_PAGES = 40
_ocr_engine = None


def _ocr():
    global _ocr_engine
    if _ocr_engine is None:
        from rapidocr_onnxruntime import RapidOCR
        from . import config
        # A few threads per worker: several workers share the CPU instead of fighting over it.
        _ocr_engine = RapidOCR(intra_op_num_threads=config.OCR_THREADS, inter_op_num_threads=1)
    return _ocr_engine


def ocr_image_bytes(data: bytes) -> str:
    try:
        result, _ = _ocr()(data)
    except Exception as e:  # noqa: BLE001
        log.warning("OCR failed: %s", e)
        return ""
    if not result:
        return ""
    # result: [[box, text, score], ...] in reading order (top to bottom)
    return "\n".join(r[1] for r in result if r and len(r) > 1)


# ---------------------------------------------------------------- text

def extract_text(path: Path) -> str:
    ext = path.suffix.lower()
    try:
        if ext == ".pdf":
            return _pdf_text(path)
        if ext == ".docx":
            return _docx_text(path)
        if ext in (".xlsx", ".xlsm"):
            return _rows_to_text(_xlsx_sheets(path))
        if ext == ".xls":
            return _rows_to_text(_xls_sheets(path))
        if ext == ".pptx":
            return "\n\n".join(f"[Slide {i}]\n{t}" for i, t in enumerate(_pptx_slides(path), 1))
        if ext == ".csv":
            return path.read_text(errors="replace")
        if ext == ".txt":
            return path.read_text(errors="replace")
        if ext in (".png", ".jpg", ".jpeg", ".webp"):
            return ocr_image_bytes(path.read_bytes())
        if ext in (".odt", ".ods", ".odp"):
            return _odf_text(path)
    except ImportError:
        raise  # a broken install, not a broken file: never name documents without reading them
    except Exception as e:  # noqa: BLE001
        log.warning("Could not read %s: %s", path.name, e)
    return ""  # .doc / .ppt / .rtf and broken files: indexed by name only


def _pdf_text(path: Path) -> str:
    import pymupdf as fitz

    out = []
    with fitz.open(path) as doc:
        for i, page in enumerate(doc):
            text = page.get_text().strip()
            if len(text) < 40 and i < OCR_MAX_PAGES:
                # Scanned page: render and OCR it.
                pix = page.get_pixmap(dpi=200)
                ocr = ocr_image_bytes(pix.tobytes("png"))
                if len(ocr) > len(text):
                    text = ocr
            out.append(f"[Page {i + 1}]\n{text}")
    return "\n\n".join(out)


def _docx_text(path: Path) -> str:
    import docx

    d = docx.Document(str(path))
    parts = [p.text for p in d.paragraphs if p.text.strip()]
    for table in d.tables:
        for row in table.rows:
            parts.append(" | ".join(c.text.strip() for c in row.cells))
    return "\n".join(parts)


def _xlsx_sheets(path: Path, max_rows: int = 5000):
    import openpyxl

    wb = openpyxl.load_workbook(path, read_only=True, data_only=True)
    sheets = []
    for ws in wb.worksheets:
        rows = []
        for i, row in enumerate(ws.iter_rows(values_only=True)):
            if i >= max_rows:
                break
            if any(v is not None and str(v).strip() for v in row):
                rows.append(["" if v is None else str(v) for v in row])
        sheets.append((ws.title, _trim_cols(rows)))
    wb.close()
    return sheets


def _xls_sheets(path: Path, max_rows: int = 5000):
    import xlrd

    book = xlrd.open_workbook(str(path))
    sheets = []
    for sh in book.sheets():
        rows = []
        for r in range(min(sh.nrows, max_rows)):
            vals = [str(v) if v not in ("", None) else "" for v in sh.row_values(r)]
            if any(v.strip() for v in vals):
                rows.append(vals)
        sheets.append((sh.name, _trim_cols(rows)))
    return sheets


def _trim_cols(rows):
    """Drop trailing empty columns."""
    width = 0
    for r in rows:
        for j in range(len(r) - 1, -1, -1):
            if r[j].strip():
                width = max(width, j + 1)
                break
    return [r[:width] for r in rows]


def _rows_to_text(sheets) -> str:
    out = []
    for name, rows in sheets:
        out.append(f"[Sheet {name}]")
        out.extend(" | ".join(r) for r in rows)
    return "\n".join(out)


def _pptx_slides(path: Path) -> list[str]:
    from pptx import Presentation

    slides = []
    for slide in Presentation(str(path)).slides:
        texts = []
        for shape in slide.shapes:
            if shape.has_text_frame:
                t = shape.text_frame.text.strip()
                if t:
                    texts.append(t)
            if getattr(shape, "has_table", False) and shape.has_table:
                for row in shape.table.rows:
                    texts.append(" | ".join(c.text.strip() for c in row.cells))
        slides.append("\n".join(texts))
    return slides


def _odf_text(path: Path) -> str:
    import re
    import zipfile

    with zipfile.ZipFile(path) as z:
        xml = z.read("content.xml").decode("utf-8", "replace")
    xml = re.sub(r"</text:(p|h)>", "\n", xml)
    return html.unescape(re.sub(r"<[^>]+>", "", xml))


# ---------------------------------------------------------------- previews

PREVIEW_EXTS = {".docx", ".xlsx", ".xlsm", ".xls", ".pptx", ".csv", ".txt", ".odt", ".ods", ".odp"}

_CSS = """
body{font-family:sans-serif;margin:12px;color:#1b1b1f;background:#fff;line-height:1.45}
@media (prefers-color-scheme:dark){body{background:#121216;color:#e6e6ea}
 table td,table th{border-color:#444}.slide{border-color:#444}}
h2{font-size:1.05em;margin:18px 0 6px}
table{border-collapse:collapse;font-size:13px;margin-bottom:16px}
td,th{border:1px solid #ccc;padding:4px 6px;vertical-align:top;white-space:nowrap}
.wrap{overflow-x:auto}
.slide{border:1px solid #ccc;border-radius:8px;padding:10px 12px;margin:10px 0;white-space:pre-wrap}
pre{white-space:pre-wrap;word-wrap:break-word;font-size:14px}
img{max-width:100%}
"""


# Office files that get an exact PDF copy for the phone.
EXACT_EXTS = {".docx", ".doc", ".odt", ".rtf", ".xlsx", ".xlsm", ".xls", ".ods", ".pptx", ".ppt", ".odp"}


_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
# Children of <worksheet> that must come after <pageSetup> (OOXML order).
_AFTER_PAGESETUP = ["headerFooter", "rowBreaks", "colBreaks", "customProperties", "cellWatches",
                    "ignoredErrors", "smartTags", "drawing", "legacyDrawing", "legacyDrawingHF",
                    "drawingHF", "picture", "oleObjects", "controls", "webPublishItems", "tableParts", "extLst"]


def _col_count(ref: str) -> int:
    import re
    cols = re.findall(r"([A-Z]+)\d*", ref.upper())
    def n(c):
        v = 0
        for ch in c:
            v = v * 26 + ord(ch) - 64
        return v
    return (n(cols[-1]) - n(cols[0]) + 1) if cols else 1


def _fit_sheet_xml(data: bytes) -> bytes:
    """Make one worksheet print all its columns on one page width (rows can run onto more pages)."""
    from lxml import etree

    root = etree.fromstring(data)
    q = lambda t: f"{{{_NS}}}{t}"  # noqa: E731
    pr = root.find(q("sheetPr"))
    if pr is None:
        pr = etree.Element(q("sheetPr"))
        root.insert(0, pr)
    fit = pr.find(q("pageSetUpPr"))
    if fit is None:
        fit = etree.SubElement(pr, q("pageSetUpPr"))
    fit.set("fitToPage", "1")

    dim = root.find(q("dimension"))
    wide = dim is not None and _col_count(dim.get("ref", "A1")) > 7
    ps = root.find(q("pageSetup"))
    if ps is None:
        ps = etree.Element(q("pageSetup"))
        anchor = next((root.find(q(t)) for t in _AFTER_PAGESETUP if root.find(q(t)) is not None), None)
        if anchor is not None:
            anchor.addprevious(ps)
        else:
            root.append(ps)
    ps.set("fitToWidth", "1")
    ps.set("fitToHeight", "0")
    if wide:
        ps.set("orientation", "landscape")
    ps.attrib.pop("scale", None)
    # Mark the sheet as selected: the converter prints all selected sheets, so every sheet is included.
    views = root.find(q("sheetViews"))
    if views is None:
        views = etree.Element(q("sheetViews"))
        (dim if dim is not None else pr).addnext(views)
    view = views.find(q("sheetView"))
    if view is None:
        view = etree.SubElement(views, q("sheetView"), workbookViewId="0")
    view.set("tabSelected", "1")
    return etree.tostring(root, xml_declaration=True, encoding="UTF-8", standalone=True)


def _sheet_copies(path: Path, tmp: Path) -> list[Path]:
    """One copy of an .xlsx/.xlsm per visible sheet, each opened on that sheet and set to
    'fit to page width'. The converter prints only the open sheet, so this gets every sheet.
    Images and charts are kept: only page settings change."""
    import re
    import zipfile

    try:
        with zipfile.ZipFile(path) as zin:
            items = [(it, zin.read(it.filename)) for it in zin.infolist()]
        book = next(d for it, d in items if it.filename == "xl/workbook.xml").decode("utf-8")
        sheets = re.findall(r"<(?:\w+:)?sheet\b[^>]*>", book)
        visible = [i for i, tag in enumerate(sheets) if not re.search(r'state="(hidden|veryHidden)"', tag)]
        fitted = {
            it.filename: _fit_sheet_xml(d) if re.fullmatch(r"xl/worksheets/sheet\d+\.xml", it.filename) else d
            for it, d in items
        }
        out = []
        for i in visible[:30]:
            wb = re.sub(r'\s(activeTab|firstSheet)="\d+"', "", book)
            wb = re.sub(r"<((?:\w+:)?workbookView)\b", rf'<\1 activeTab="{i}"', wb, count=1)
            if "workbookView" not in wb:
                continue
            dst = tmp / f"sheet{i}{path.suffix.lower()}"
            with zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
                for it, _ in items:
                    zout.writestr(it, wb.encode("utf-8") if it.filename == "xl/workbook.xml" else fitted[it.filename])
            out.append(dst)
        return out
    except Exception as e:  # noqa: BLE001
        log.warning("Could not split sheets of %s: %s", path.name, e)
        return []


def _x2t(src: Path, dst: Path, tmp: Path) -> bool:
    """Run OnlyOffice's converter once: src (any Office file) -> dst PDF."""
    import subprocess
    from xml.sax.saxutils import escape

    from . import config

    work = tmp / f"work-{dst.stem}"
    work.mkdir(exist_ok=True)
    params = tmp / f"p-{dst.stem}.xml"
    params.write_text(
        '<?xml version="1.0" encoding="utf-8"?><TaskQueueDataConvert>'
        f"<m_sFileFrom>{escape(str(src))}</m_sFileFrom>"
        f"<m_sFileTo>{escape(str(dst))}</m_sFileTo>"
        "<m_nFormatTo>513</m_nFormatTo>"
        f"<m_sAllFontsPath>{escape(str(config.X2T_FONTS / 'AllFonts.js'))}</m_sAllFontsPath>"
        f"<m_sFontDir>{escape(str(config.X2T_FONTS))}</m_sFontDir>"
        f"<m_sTempDir>{escape(str(work))}</m_sTempDir>"
        "<m_bIsNoBase64>true</m_bIsNoBase64></TaskQueueDataConvert>",
        encoding="utf-8",
    )
    try:
        subprocess.run([str(config.X2T), str(params)], cwd=tmp, timeout=300,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
    except subprocess.TimeoutExpired:
        log.warning("Exact copy timed out for %s", src.name)
        return False
    with open(dst, "rb") if dst.is_file() else open(os.devnull, "rb") as f:
        return f.read(5) == b"%PDF-"


def build_exact_pdf(path: Path, out: Path) -> bool:
    """Render an Office file to a PDF that looks exactly like the original (OnlyOffice x2t)."""
    import shutil
    import tempfile

    from . import config

    if not config.X2T.exists() or not (config.X2T_FONTS / "AllFonts.js").exists():
        return False
    with tempfile.TemporaryDirectory(prefix="vault-x2t-") as tmp:
        t = Path(tmp)
        part = t / "out.pdf"
        sheets = _sheet_copies(path, t) if path.suffix.lower() in (".xlsx", ".xlsm") else []
        if len(sheets) > 1:
            import pymupdf

            merged = pymupdf.open()
            for i, sh in enumerate(sheets):
                piece = t / f"piece{i}.pdf"
                if _x2t(sh, piece, t):
                    with pymupdf.open(piece) as d:
                        merged.insert_pdf(d)
            if merged.page_count:
                merged.save(part, garbage=3, deflate=True)
            merged.close()
            ok = part.is_file()
        else:
            ok = _x2t(sheets[0] if sheets else path, part, t)
        if not ok:
            log.warning("Exact copy failed for %s", path.name)
            return False
        shutil.move(str(part), out)
        return True


def build_simple_pdf(path: Path, out: Path) -> bool:
    """Second way to rebuild a document, used by the app's Reconstruct button when the exact copy
    looks wrong: read the content (text, tables, pictures) directly and lay it out fresh with PyMuPDF.
    Simpler-looking than the original, but always readable."""
    import tempfile

    import pymupdf

    ext = path.suffix.lower()
    with tempfile.TemporaryDirectory(prefix="vault-simple-") as tmp:
        t = Path(tmp)
        try:
            if ext == ".docx":
                import mammoth

                count = [0]

                def save_image(image):
                    count[0] += 1
                    name = f"img{count[0]}.{image.content_type.split('/')[-1]}"
                    with image.open() as f:
                        (t / name).write_bytes(f.read())
                    return {"src": name}

                with open(path, "rb") as f:
                    body = mammoth.convert_to_html(f, convert_image=mammoth.images.img_element(save_image)).value
            else:
                page = build_preview(path)
                if not page:
                    return False
                body = page[page.index("<body>") + 6 : page.rindex("</body>")]
            css = ("body{font-family:sans-serif;font-size:11pt;line-height:1.4} h1{font-size:20pt} "
                   "h2{font-size:14pt} table{border-collapse:collapse;font-size:9pt} "
                   "td,th{border:1px solid #999;padding:2px 4px} img{max-width:100%} "
                   ".slide{border:1px solid #999;padding:8px;margin:8px 0;white-space:pre-wrap}")
            story = pymupdf.Story(html=body, user_css=css, archive=pymupdf.Archive(str(t)))
            wide = ext in (".xlsx", ".xlsm", ".xls", ".ods", ".csv")
            rect = pymupdf.paper_rect("a4-l" if wide else "a4")
            where = rect + (40, 40, -40, -40)
            part = t / "out.pdf"
            writer = pymupdf.DocumentWriter(str(part))
            more, pages = True, 0
            while more and pages < 500:
                dev = writer.begin_page(rect)
                more, _ = story.place(where)
                story.draw(dev)
                writer.end_page()
                pages += 1
            writer.close()
            import shutil
            shutil.move(str(part), out)
            return True
        except Exception as e:  # noqa: BLE001
            log.warning("Simple rebuild failed for %s: %s", path.name, e)
            return False


def build_preview(path: Path) -> str | None:
    """Return a standalone HTML page showing the document, or None if not supported."""
    ext = path.suffix.lower()
    try:
        if ext == ".docx":
            import mammoth

            with open(path, "rb") as f:
                body = mammoth.convert_to_html(f).value
        elif ext in (".xlsx", ".xlsm", ".xls"):
            sheets = _xlsx_sheets(path, 3000) if ext != ".xls" else _xls_sheets(path, 3000)
            body = "".join(_sheet_html(name, rows) for name, rows in sheets)
        elif ext == ".csv":
            with open(path, newline="", errors="replace") as f:
                rows = [r for r in csv.reader(f)][:3000]
            body = _sheet_html(path.stem, rows)
        elif ext == ".pptx":
            body = "".join(
                f'<div class="slide"><b>Slide {i}</b>\n{html.escape(t)}</div>'
                for i, t in enumerate(_pptx_slides(path), 1)
            )
        elif ext in (".txt", ".odt", ".ods", ".odp"):
            text = path.read_text(errors="replace") if ext == ".txt" else _odf_text(path)
            body = f"<pre>{html.escape(text)}</pre>"
        else:
            return None
    except Exception as e:  # noqa: BLE001
        log.warning("Preview failed for %s: %s", path.name, e)
        return None
    title = html.escape(path.name)
    return (
        f'<!DOCTYPE html><html><head><meta charset="utf-8">'
        f'<meta name="viewport" content="width=device-width,initial-scale=1">'
        f"<title>{title}</title><style>{_CSS}</style></head><body>{body}</body></html>"
    )


def _sheet_html(name: str, rows) -> str:
    out = io.StringIO()
    out.write(f"<h2>{html.escape(str(name))}</h2><div class='wrap'><table>")
    for r in rows:
        out.write("<tr>" + "".join(f"<td>{html.escape(c)}</td>" for c in r) + "</tr>")
    out.write("</table></div>")
    return out.getvalue()
