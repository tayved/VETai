import json
import os
import shutil
import subprocess
import tempfile
from html.parser import HTMLParser
from pathlib import Path
from typing import Optional

from fastapi import FastAPI, File, Form, Header, HTTPException, UploadFile
from fastapi.responses import FileResponse, JSONResponse
from starlette.background import BackgroundTask
from PIL import Image, ImageOps
from pypdf import PdfReader, PdfWriter
from docx import Document
from openpyxl import load_workbook
from pptx import Presentation

app = FastAPI(title="VT AI Media Engine", version="0.2.0")
TOKEN = os.getenv("MEDIA_API_TOKEN", "")
MAX_BYTES = int(os.getenv("MAX_UPLOAD_BYTES", str(50 * 1024 * 1024)))
BASE_TMP = Path("/tmp/vt-ai-media")
BASE_TMP.mkdir(parents=True, exist_ok=True)

TOOLS = {
    "ffmpeg": shutil.which("ffmpeg"), "ffprobe": shutil.which("ffprobe"),
    "libreoffice": shutil.which("libreoffice"), "qpdf": shutil.which("qpdf"),
    "gs": shutil.which("gs"), "pdftotext": shutil.which("pdftotext"),
    "tesseract": shutil.which("tesseract"),
    "magick": shutil.which("magick") or shutil.which("convert"),
    "vips": shutil.which("vips"),
}

def check_auth(authorization: Optional[str]):
    if not TOKEN:
        raise HTTPException(503, "MEDIA_API_TOKEN sunucu ortam değişkeninde tanımlı değil.")
    if authorization != f"Bearer {TOKEN}":
        raise HTTPException(401, "Yetkisiz istek.")

def run_command(cmd, timeout=240):
    try:
        result = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        raise HTTPException(408, "İşlem zaman aşımına uğradı.")
    if result.returncode:
        raise HTTPException(422, (result.stderr or "İşlem başarısız.")[-3000:])
    return result

def replace_docx(path: Path, old: str, new: str):
    doc = Document(path)
    replacements = 0

    def update(paragraphs):
        nonlocal replacements
        for paragraph in paragraphs:
            if not paragraph.runs:
                continue
            combined = "".join(run.text for run in paragraph.runs)
            count = combined.count(old)
            if count:
                replacements += count
                # Word may split a visible phrase across several formatting runs.
                # Rebuild the paragraph text in the first run so cross-run matches work.
                paragraph.runs[0].text = combined.replace(old, new)
                for run in paragraph.runs[1:]:
                    run.text = ""

    update(doc.paragraphs)
    for table in doc.tables:
        for row in table.rows:
            for cell in row.cells:
                update(cell.paragraphs)
    for section in doc.sections:
        update(section.header.paragraphs)
        update(section.footer.paragraphs)
    if replacements == 0:
        raise HTTPException(400, "Aranan metin Word belgesinde bulunamadı. Metni önizlemeden kopyalayıp tekrar deneyin.")
    doc.save(path)

def replace_xlsx(path: Path, old: str, new: str):
    wb = load_workbook(path)
    for ws in wb.worksheets:
        for row in ws.iter_rows():
            for cell in row:
                if isinstance(cell.value, str) and old in cell.value:
                    cell.value = cell.value.replace(old, new)
    wb.save(path)

def replace_pptx(path: Path, old: str, new: str):
    prs = Presentation(path)
    for slide in prs.slides:
        for shape in slide.shapes:
            if shape.has_text_frame:
                for p in shape.text_frame.paragraphs:
                    for run in p.runs:
                        if old in run.text:
                            run.text = run.text.replace(old, new)
            if shape.has_table:
                for row in shape.table.rows:
                    for cell in row.cells:
                        for p in cell.text_frame.paragraphs:
                            for run in p.runs:
                                if old in run.text:
                                    run.text = run.text.replace(old, new)
    prs.save(path)

@app.get("/")
def root():
    return {"service": "VT AI Media Engine", "status": "ok", "health": "/health"}

@app.get("/health")
def health():
    return {"status": "ok", "version": "0.2.0"}

@app.get("/capabilities")
def capabilities():
    return {
        "service": "VT AI Media Engine",
        "installed_tools": {name: bool(path) for name, path in TOOLS.items()},
        "available_operations": [
            "probe_media", "extract_audio", "convert_audio_video", "trim_media", "adjust_volume",
            "resize_image", "convert_image", "rotate_image", "ocr_image",
            "convert_office_pdf", "replace_office_text",
            "extract_pdf_text", "extract_office_text", "rotate_pdf", "remove_pdf_pages", "extract_pdf_pages"
        ],
        "max_upload_bytes": MAX_BYTES,
        "note": "İşlemler /process üzerinden multipart/form-data ile çağrılır. options alanı JSON biçimindedir."
    }

@app.post("/process")
async def process_file(
    file: UploadFile = File(...),
    operation: str = Form(...),
    options: str = Form("{}"),
    authorization: Optional[str] = Header(default=None)
):
    check_auth(authorization)
    allowed = {
        "probe_media", "extract_audio", "convert_audio_video", "trim_media", "adjust_volume",
        "resize_image", "convert_image", "rotate_image", "ocr_image",
        "convert_office_pdf", "replace_office_text",
        "extract_pdf_text", "extract_office_text", "rotate_pdf", "remove_pdf_pages", "extract_pdf_pages"
    }
    if operation not in allowed:
        raise HTTPException(400, f"Desteklenmeyen işlem: {operation}")
    try:
        opts = json.loads(options or "{}")
        if not isinstance(opts, dict):
            raise ValueError()
    except (ValueError, TypeError):
        raise HTTPException(400, "options geçerli bir JSON nesnesi olmalıdır.")

    original_name = Path(file.filename or "upload.bin").name
    suffix = Path(original_name).suffix.lower()[:12]
    workdir = Path(tempfile.mkdtemp(prefix="vtai-", dir=str(BASE_TMP)))
    source = workdir / ("input" + suffix)
    output = workdir / ("output" + suffix)
    response_started = False

    try:
        size = 0
        with source.open("wb") as target:
            while chunk := await file.read(1024 * 1024):
                size += len(chunk)
                if size > MAX_BYTES:
                    raise HTTPException(413, "Dosya izin verilen boyutu aşıyor.")
                target.write(chunk)

        if operation == "probe_media":
            result = run_command(["ffprobe", "-v", "error", "-show_format", "-show_streams", "-of", "json", str(source)])
            return JSONResponse({"operation": operation, "result": json.loads(result.stdout or "{}")})

        if operation == "ocr_image":
            result = run_command(["tesseract", str(source), "stdout", "-l", opts.get("language", "tur+eng")])
            return JSONResponse({"operation": operation, "result": result.stdout})

        if operation == "extract_pdf_text":
            result = run_command(["pdftotext", str(source), "-"])
            return JSONResponse({"operation": operation, "result": result.stdout})

        if operation == "extract_office_text":
            ext = suffix
            chunks = []
            if ext == ".docx":
                doc = Document(source)
                chunks.extend(p.text for p in doc.paragraphs if p.text.strip())
                for table in doc.tables:
                    for row in table.rows:
                        chunks.append(" | ".join(cell.text.replace("\n", " / ") for cell in row.cells))
            elif ext == ".xlsx":
                wb = load_workbook(source, read_only=True, data_only=True)
                for ws in wb.worksheets:
                    chunks.append(f"[Sayfa: {ws.title}]")
                    for row in ws.iter_rows(values_only=True):
                        values = ["" if value is None else str(value) for value in row]
                        if any(values):
                            chunks.append(" | ".join(values))
            elif ext == ".pptx":
                prs = Presentation(source)
                for index, slide in enumerate(prs.slides, 1):
                    chunks.append(f"[Slayt {index}]")
                    for shape in slide.shapes:
                        if getattr(shape, "has_text_frame", False) and shape.text.strip():
                            chunks.append(shape.text)
                        if getattr(shape, "has_table", False):
                            for row in shape.table.rows:
                                chunks.append(" | ".join(cell.text for cell in row.cells))
            elif ext in {".doc", ".xls"}:
                raw = source.read_text(encoding="utf-8", errors="replace")
                class TextExtractor(HTMLParser):
                    def __init__(self):
                        super().__init__()
                        self.parts = []
                    def handle_data(self, data):
                        value = data.strip()
                        if value:
                            self.parts.append(value)
                parser = TextExtractor()
                parser.feed(raw)
                chunks.extend(parser.parts if parser.parts else [raw])
            else:
                raise HTTPException(415, "İçerik önizleme DOCX, XLSX, PPTX ve VT AI tarafından oluşturulan DOC/XLS dosyalarında desteklenir.")
            preview = "\n".join(chunks).strip()
            if not preview:
                preview = "Dosyada görüntülenecek metin bulunamadı."
            return JSONResponse({"operation": operation, "result": preview[:50000]})

        if operation in {"resize_image", "convert_image", "rotate_image"}:
            with Image.open(source) as im:
                im = ImageOps.exif_transpose(im)
                if operation == "resize_image":
                    width, height = int(opts.get("width", 0)), int(opts.get("height", 0))
                    if width < 1 or height < 1 or width > 12000 or height > 12000:
                        raise HTTPException(400, "width ve height 1-12000 arasında olmalıdır.")
                    im.thumbnail((width, height), Image.Resampling.LANCZOS)
                elif operation == "rotate_image":
                    angle = float(opts.get("degrees", 0))
                    if abs(angle) > 3600:
                        raise HTTPException(400, "Geçersiz döndürme açısı.")
                    im = im.rotate(-angle, expand=True)
                fmt = str(opts.get("format", im.format or "PNG")).upper()
                if operation == "convert_image" or opts.get("format"):
                    allowed_formats = {"PNG": "PNG", "JPG": "JPEG", "JPEG": "JPEG", "WEBP": "WEBP", "BMP": "BMP", "TIFF": "TIFF"}
                    if fmt not in allowed_formats:
                        raise HTTPException(400, "Desteklenen görsel biçimleri: PNG, JPG, WEBP, BMP, TIFF.")
                    fmt = allowed_formats[fmt]
                else:
                    fmt = im.format or "PNG"
                ext = {"JPEG": ".jpg", "PNG": ".png", "WEBP": ".webp", "BMP": ".bmp", "TIFF": ".tiff"}.get(fmt, ".png")
                output = workdir / ("edited" + ext)
                if fmt == "JPEG" and im.mode not in ("RGB", "L"):
                    im = im.convert("RGB")
                im.save(output, format=fmt, quality=max(1, min(100, int(opts.get("quality", 90)))))

        elif operation in {"rotate_pdf", "remove_pdf_pages", "extract_pdf_pages"}:
            reader = PdfReader(str(source))
            writer = PdfWriter()
            total = len(reader.pages)
            if operation == "rotate_pdf":
                degrees = int(opts.get("degrees", 90))
                if degrees % 90 != 0:
                    raise HTTPException(400, "PDF döndürme açısı 90'ın katı olmalıdır.")
                pages = opts.get("pages", list(range(1, total + 1)))
                for idx, page in enumerate(reader.pages, 1):
                    if idx in pages:
                        page.rotate(degrees)
                    writer.add_page(page)
            else:
                raw = opts.get("pages", [])
                if not isinstance(raw, list) or not raw:
                    raise HTTPException(400, "pages alanına sayfa numaralarını liste olarak girin (1'den başlar).")
                selected = set()
                for n in raw:
                    n = int(n)
                    if n < 1 or n > total:
                        raise HTTPException(400, f"Geçersiz sayfa numarası: {n}. Belge {total} sayfa.")
                    selected.add(n)
                for idx, page in enumerate(reader.pages, 1):
                    if (operation == "remove_pdf_pages" and idx not in selected) or (operation == "extract_pdf_pages" and idx in selected):
                        writer.add_page(page)
            if not writer.pages:
                raise HTTPException(400, "İşlem sonucunda PDF boş kalamaz.")
            output = workdir / "edited.pdf"
            with output.open("wb") as f:
                writer.write(f)

        elif operation == "replace_office_text":
            old, new = opts.get("find"), opts.get("replace", "")
            if not isinstance(old, str) or not old:
                raise HTTPException(400, "options.find boş olmayan bir metin olmalıdır.")
            ext = suffix
            if ext == ".docx":
                replace_docx(source, old, str(new))
                output = workdir / "edited.docx"
                shutil.copy2(source, output)
            elif ext == ".doc":
                # Older VT AI files were HTML documents carrying a .doc extension.
                # Convert both those files and genuine legacy binary DOC files to DOCX
                # before editing; never decode a binary DOC file as UTF-8 text.
                if not TOOLS.get("libreoffice"):
                    raise HTTPException(503, "Eski DOC dosyalarını düzenlemek için sunucuda LibreOffice gerekli.")
                run_command([
                    "libreoffice",
                    "-env:UserInstallation=file://" + str(workdir / "lo-profile"),
                    "--headless", "--convert-to", "docx", "--outdir", str(workdir), str(source)
                ], timeout=240)
                converted = workdir / "input.docx"
                if not converted.exists() or converted.stat().st_size == 0:
                    raise HTTPException(422, "DOC dosyası DOCX biçimine dönüştürülemedi. Dosya bozuk veya desteklenmeyen biçimde olabilir.")
                replace_docx(converted, old, str(new))
                output = workdir / "edited.docx"
                shutil.copy2(converted, output)
            elif ext == ".xlsx":
                replace_xlsx(source, old, str(new))
                output = workdir / "edited.xlsx"
                shutil.copy2(source, output)
            elif ext == ".pptx":
                replace_pptx(source, old, str(new))
                output = workdir / "edited.pptx"
                shutil.copy2(source, output)
            elif ext == ".xls":
                raise HTTPException(415, "Eski XLS dosyaları henüz doğrudan düzenlenemiyor. Dosyayı XLSX olarak kaydedip tekrar deneyin.")
            else:
                raise HTTPException(415, "Metin değiştirme DOC, DOCX, XLS ve XLSX dosyalarında desteklenir.")

        elif operation == "convert_office_pdf":
            if suffix not in {".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".odt", ".ods", ".odp"}:
                raise HTTPException(415, "Desteklenmeyen Office dosyası.")
            run_command(["libreoffice", "-env:UserInstallation=file://" + str(workdir / "lo-profile"), "--headless", "--convert-to", "pdf", "--outdir", str(workdir), str(source)], timeout=240)
            output = workdir / (source.stem + ".pdf")

        elif operation == "adjust_volume":
            volume = float(opts.get("volume", 1.0))
            if not 0.0 <= volume <= 4.0:
                raise HTTPException(400, "Ses seviyesi 0 ile 4.0 (=%400) arasında olmalıdır.")
            output = workdir / ("volume-adjusted" + (suffix if suffix else ".mp3"))
            cmd = ["ffmpeg", "-y", "-i", str(source), "-filter:a", f"volume={volume}", "-c:v", "copy", str(output)]
            run_command(cmd, timeout=600)

        elif operation in {"extract_audio", "convert_audio_video", "trim_media"}:
            if operation == "extract_audio":
                output = workdir / "audio.mp3"
                cmd = ["ffmpeg", "-y", "-i", str(source), "-vn", "-codec:a", "libmp3lame", "-q:a", "2", str(output)]
            elif operation == "trim_media":
                start = float(opts.get("start", 0))
                duration = float(opts.get("duration", 0))
                if start < 0 or duration <= 0 or duration > 21600:
                    raise HTTPException(400, "start >= 0 ve duration 0-21600 saniye arasında olmalıdır.")
                ext = str(opts.get("format", suffix.lstrip(".") or "mp4")).lower()
                if not ext.isalnum() or len(ext) > 8:
                    raise HTTPException(400, "Geçersiz çıktı formatı.")
                output = workdir / ("trimmed." + ext)
                cmd = ["ffmpeg", "-y", "-ss", str(start), "-i", str(source), "-t", str(duration), "-c", "copy", str(output)]
            else:
                ext = str(opts.get("format", suffix.lstrip(".") or "mp4")).lower()
                if not ext.isalnum() or len(ext) > 8:
                    raise HTTPException(400, "Geçersiz çıktı formatı.")
                output = workdir / ("converted." + ext)
                cmd = ["ffmpeg", "-y", "-i", str(source), str(output)]
            run_command(cmd, timeout=600)
        else:
            raise HTTPException(400, "İşlem uygulanamadı.")

        if not output.exists() or output.stat().st_size == 0:
            raise HTTPException(500, "İşlem çıktısı oluşturulamadı.")
        response_started = True
        return FileResponse(
            output, media_type="application/octet-stream", filename=output.name,
            background=BackgroundTask(shutil.rmtree, str(workdir), ignore_errors=True)
        )
    finally:
        if not response_started:
            shutil.rmtree(workdir, ignore_errors=True)
