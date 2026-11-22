# Transcritor lateral (spec 10, D12; spec 18c, D8): o faster-whisper do Python num serviço HTTP mínimo.
# Contexto de build: a pasta transcritor/. O modelo NÃO entra na imagem: vem do volume em /modelos no primeiro áudio.
FROM python:3.13-slim
ENV PIP_NO_CACHE_DIR=1 PIP_DISABLE_PIP_VERSION_CHECK=1 \
    PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 \
    HF_HOME=/modelos
RUN useradd --uid 1000 --create-home app && mkdir -p /modelos && chown app:app /modelos
WORKDIR /app
COPY requirements.txt ./
RUN pip install -r requirements.txt
COPY servidor.py ./
USER app
EXPOSE 9000
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:9000/saude', timeout=4)"]
CMD ["python", "servidor.py"]
