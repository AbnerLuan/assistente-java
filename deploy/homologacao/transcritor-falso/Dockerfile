# Transcritor da homologacao (spec 18e): o MESMO servidor.py da imagem real, com um faster_whisper falso por cima (sem
# pip, sem modelo, sem rede). Contexto de build montado pelo preparar.py (servidor.py copiado ao lado).
FROM python:3.13-slim
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 HF_HOME=/modelos
RUN useradd --uid 1000 --create-home app && mkdir -p /modelos && chown app:app /modelos
WORKDIR /app
COPY servidor.py ./
COPY faster_whisper/ faster_whisper/
LABEL br.com.confirmia.homologacao="transcritor-falso"
USER app
EXPOSE 9000
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:9000/saude', timeout=4)"]
CMD ["python", "servidor.py"]
