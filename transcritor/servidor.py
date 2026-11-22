"""O transcritor lateral (spec 10, D12): o MESMO faster-whisper do Python, num serviço HTTP mínimo.

``POST /transcrever`` com o corpo ``application/octet-stream`` (os bytes do áudio) devolve ``{"texto": "..."}``; ``GET /saude``.
O que roda é exatamente o ``whatsapp.transcrever`` do repo Python (whatsapp.py:130-158): modelo ``WHISPER_MODELO`` (padrão
``large-v3-turbo``), ``WHISPER_DEVICE`` (``cpu``) e ``WHISPER_COMPUTE`` (``int8``), carregado uma vez, sob lock, no primeiro
pedido (o boot não paga o custo); ``language="pt"`` e ``vad_filter=True``; os segmentos com ``strip()``, juntados por espaço.
Cada pedido roda na própria thread, como o ``asyncio.to_thread`` do Python: a transcrição ocupa a CPU sem travar os outros.

Só escuta na rede interna do compose e não tem segredo próprio (a subida na VPS fica para a spec 18). O áudio nunca vai para o
log nem para fora deste processo.

Uso: ``python servidor.py`` (``TRANSCRITOR_HOST`` padrão 0.0.0.0 dentro do contêiner, ``TRANSCRITOR_PORTA`` padrão 9000).
"""
import io
import json
import logging
import gc
import os
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

log = logging.getLogger("transcritor")

WHISPER_MODELO = os.getenv("WHISPER_MODELO", "large-v3-turbo")
WHISPER_DEVICE = os.getenv("WHISPER_DEVICE", "cpu")
WHISPER_COMPUTE = os.getenv("WHISPER_COMPUTE", "int8")
# Segundos sem áudio até soltar o modelo da memória (spec 18c, D8); 0 desliga. Lido a cada uso
WHISPER_OCIOSO_S = int(os.getenv("WHISPER_OCIOSO_S", "600"))
# Relógio injetável (testes); lido a cada uso
relogio = time.monotonic
# Mais que isto não é áudio de WhatsApp (o Java já recusa mais de 2 minutos): protege a memória do processo
LIMITE_DO_CORPO = 64 * 1024 * 1024

_modelo = None
_trava_do_modelo = threading.Lock()
_ultima_atividade = 0.0


def carregar_modelo():
    """Carrega o modelo no primeiro pedido, uma vez só, mesmo com pedidos simultâneos."""
    global _modelo
    with _trava_do_modelo:
        if _modelo is None:
            from faster_whisper import WhisperModel

            _modelo = WhisperModel(WHISPER_MODELO, device=WHISPER_DEVICE, compute_type=WHISPER_COMPUTE)
        return _modelo


def _devolver_memoria():
    gc.collect()
    try:
        import ctypes

        ctypes.CDLL("libc.so.6").malloc_trim(0)
    except (OSError, AttributeError):
        pass  # fora do Linux/glibc não há o que devolver


def descarregar_se_ocioso() -> bool:
    """Solta o modelo se passou WHISPER_OCIOSO_S sem áudio. Sob o lock da carga: nunca corre junto com ela."""
    global _modelo
    limite = WHISPER_OCIOSO_S
    if limite <= 0:
        return False
    with _trava_do_modelo:
        if _modelo is None or relogio() - _ultima_atividade < limite:
            return False
        _modelo = None
        _devolver_memoria()
        return True


def _laco_de_descarga():
    while True:
        time.sleep(max(1, min(30, WHISPER_OCIOSO_S // 4 or 30)))
        try:
            descarregar_se_ocioso()
        except Exception:
            log.exception("Falha ao descarregar o modelo")


def transcrever(audio: bytes) -> str:
    """whatsapp.transcrever: sem áudio, sem texto (e sem carregar o modelo)."""
    if not audio:
        return ""
    global _ultima_atividade
    _ultima_atividade = relogio()
    modelo = carregar_modelo()
    segmentos, _ = modelo.transcribe(io.BytesIO(audio), language="pt", vad_filter=True)
    texto = " ".join(s.text.strip() for s in segmentos).strip()
    _ultima_atividade = relogio()  # a transcrição longa não conta como ociosidade
    return texto


class Manipulador(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def _responder(self, status: int, corpo: dict):
        dados = json.dumps(corpo, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(dados)))
        self.end_headers()
        self.wfile.write(dados)

    def do_GET(self):
        if self.path == "/saude":
            return self._responder(200, {"ok": True, "carregado": _modelo is not None})
        self._responder(404, {"erro": "rota desconhecida"})

    def do_POST(self):
        if self.path != "/transcrever":
            return self._responder(404, {"erro": "rota desconhecida"})
        try:
            n = int(self.headers.get("Content-Length") or 0)
        except ValueError:
            return self._responder(400, {"erro": "Content-Length inválido"})
        if n < 0:
            # rfile.read(-1) leria até o fim da conexão, sem teto (achado da revisão de segurança)
            return self._responder(400, {"erro": "Content-Length inválido"})
        if n > LIMITE_DO_CORPO:
            return self._responder(413, {"erro": "áudio grande demais"})
        audio = self.rfile.read(n) if n else b""
        try:
            self._responder(200, {"texto": transcrever(audio)})
        except Exception:
            # Sem o corpo nem o texto no log: só a pilha do erro
            log.exception("Falha ao transcrever o áudio")
            self._responder(500, {"erro": "falha ao transcrever"})


def criar_servidor(host: str, porta: int) -> ThreadingHTTPServer:
    servidor = ThreadingHTTPServer((host, porta), Manipulador)
    servidor.daemon_threads = True
    return servidor


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    threading.Thread(target=_laco_de_descarga, daemon=True).start()
    criar_servidor(os.getenv("TRANSCRITOR_HOST", "0.0.0.0"), int(os.getenv("TRANSCRITOR_PORTA", "9000"))).serve_forever()
