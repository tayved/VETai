import os
import shutil
import subprocess
import tempfile
from pathlib import Path
from typing import Optional

from fastapi import FastAPI, File, Form, Header, HTTPException, UploadFile
from fastapi.responses import FileResponse, JSONResponse

app = FastAPI(title="VT AI Media Engine", version="0.1.0")
TOKEN = os.getenv("MEDIA_API_TOKEN", "")
MAX_BYTES = int(os.getenv("MAX_UPLOAD_BYTES", str(50 * 1024 * 1024)))

TOOLS = {
    "ffmpeg": shutil.which("ffmpeg"),
    "ffprobe": shutil.which("ffprobe"),
    "libreoffice": shutil.which("libreoffice"),
    "qpdf": shutil.which("qpdf"),
    "gs": shutil.which("gs"),
    "pdftotext": shutil.which("pdftotext"),
    "tesseract": shutil.which("tesseract"),
    "magick": shutil.which("magick") or shutil.which("convert"),
    "vips": shutil.which("vips"),
}

def check_auth(authorization: Optional[str]):
    if not TOKEN:
        raise HTTPException(status_code=503, detail="MEDIA_API_TOKEN sunucu ortam değişkeninde tanımlı değil.")
    if authorization != f"Bearer {TOKEN}":
        raise HTTPException(status_code=401, detail="Yetkisiz istek.")

@app.get("/")
def root():
    return {"service": "VT AI Media Engine", "status": "ok", "health": "/health"}

@app.get("/health")
def health():
    return {"status": "ok", "version": "0.1.0"}

@app.get("/capabilities")
def capabilities():
    return {
        "service": "VT AI Media Engine",
        "installed_tools": {name: bool(path) for name, path in TOOLS.items()},
        "available_operations": [
            "audio_video_ffmpeg",
            "image_pillow_imagemagick",
            "office_libreoffice_conversion",
            "pdf_qpdf_ghostscript_poppler",
            "ocr_tesseract"
        ],
        "note": "Motorlar kurulu olduğunda ilgili işlem uçları ve doğrulanmış dosya düzenleme akışları etkinleştirilir."
    }

@app.post("/process")
async def process_file(
    file: UploadFile = File(...),
    operation: str = Form(...),
    authorization: Optional[str] = Header(default=None)
):
    check_auth(authorization)
    allowed = {
        "probe_media", "extract_audio", "convert_audio_video",
        "resize_image", "convert_image", "ocr_image",
        "convert_office_pdf", "extract_pdf_text"
    }
    if operation not in allowed:
        raise HTTPException(status_code=400, detail=f"Desteklenmeyen işlem: {operation}")

    suffix = Path(file.filename or "upload.bin").suffix[:16]
    workdir = Path(tempfile.mkdtemp(prefix="vtai-", dir="/tmp/vt-ai-media"))
    source = workdir / ("input" + suffix)
    output = workdir / "output"

    try:
        size = 0
        with source.open("wb") as target:
            while chunk := await file.read(1024 * 1024):
                size += len(chunk)
                if size > MAX_BYTES:
                    raise HTTPException(status_code=413, detail="Dosya izin verilen boyutu aşıyor.")
                target.write(chunk)

        if operation == "probe_media":
            cmd = ["ffprobe", "-v", "error", "-show_format", "-show_streams", "-of", "json", str(source)]
        elif operation == "extract_audio":
            if not TOOLS["ffmpeg"]:
                raise HTTPException(status_code=503, detail="FFmpeg kurulu değil.")
            output = workdir / "extracted-audio.mp3"
            cmd = ["ffmpeg", "-y", "-i", str(source), "-vn", "-codec:a", "libmp3lame", str(output)]
        elif operation == "convert_audio_video":
            if not TOOLS["ffmpeg"]:
                raise HTTPException(status_code=503, detail="FFmpeg kurulu değil.")
            output = workdir / ("converted" + (Path(file.filename or "file").suffix or ".mp4"))
            cmd = ["ffmpeg", "-y", "-i", str(source), str(output)]
        elif operation in ("resize_image", "convert_image"):
            raise HTTPException(status_code=400, detail="Bu işlem için hedef ölçü/format parametreleri henüz API sözleşmesine eklenmedi.")
        elif operation == "ocr_image":
            if not TOOLS["tesseract"]:
                raise HTTPException(status_code=503, detail="Tesseract kurulu değil.")
            cmd = ["tesseract", str(source), "stdout", "-l", "tur+eng"]
        elif operation == "convert_office_pdf":
            if not TOOLS["libreoffice"]:
                raise HTTPException(status_code=503, detail="LibreOffice kurulu değil.")
            cmd = ["libreoffice", "--headless", "--convert-to", "pdf", "--outdir", str(workdir), str(source)]
            output = workdir / (source.stem + ".pdf")
        elif operation == "extract_pdf_text":
            if not TOOLS["pdftotext"]:
                raise HTTPException(status_code=503, detail="Poppler pdftotext kurulu değil.")
            cmd = ["pdftotext", str(source), "-"]
        else:
            raise HTTPException(status_code=400, detail="İşlem uygulanamadı.")

        result = subprocess.run(cmd, capture_output=True, text=True, timeout=180)
        if result.returncode != 0:
            raise HTTPException(status_code=422, detail=(result.stderr or "Medya işlemi başarısız.")[-3000:])

        if operation in ("probe_media", "ocr_image", "extract_pdf_text"):
            return JSONResponse({"operation": operation, "result": result.stdout})

        if not output.exists():
            raise HTTPException(status_code=500, detail="İşlem çıktısı oluşturulamadı.")
        return FileResponse(
            output,
            media_type="application/octet-stream",
            filename=output.name,
            background=None
        )
    except subprocess.TimeoutExpired:
        raise HTTPException(status_code=408, detail="İşlem zaman aşımına uğradı.")
    finally:
        # Response dosyası gönderimi tamamlandıktan sonra temizleme ayrı bir yaşam döngüsü gerektirir.
        # Geçici dosyalar konteynerin /tmp alanında tutulur ve kalıcı arşiv oluşturulmaz.
        pass
