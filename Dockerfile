FROM python:3.12-slim

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg \
    libreoffice-writer libreoffice-calc libreoffice-impress \
    qpdf ghostscript poppler-utils \
    imagemagick libvips-tools \
    tesseract-ocr tesseract-ocr-tur tesseract-ocr-eng \
    fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY media-engine/requirements.txt ./requirements.txt
RUN pip install --no-cache-dir -r requirements.txt
COPY media-engine/app.py ./app.py
RUN mkdir -p /tmp/vt-ai-media && chmod 700 /tmp/vt-ai-media

# Render supplies PORT at runtime (default 10000). Bind to it instead of a fixed port.
EXPOSE 10000
CMD ["sh", "-c", "uvicorn app:app --host 0.0.0.0 --port ${PORT:-10000}"]
