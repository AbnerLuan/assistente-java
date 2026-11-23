"""Servicos falsos da homologacao (spec 18e, D17): Evolution, Anthropic, Central e o healthchecks.io, so stdlib.

    python falsos.py evolution   (porta 8080; estado em /evolution/instances, o volume evolution_data)
    python falsos.py anthropic   (9100)   python falsos.py central   (9101)   python falsos.py hc   (9102)

Nenhuma chamada sai do container. Os controles ficam em /_homolog/*. Nenhum segredo e impresso nem gravado.
"""
import base64
import json
import os
import sys
import threading
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PASTA = os.environ.get("ESTADO_DIR", "/evolution/instances")
ARQ_ESTADO = os.path.join(PASTA, "estado.json")
ARQ_ENVIOS = os.path.join(PASTA, "envios.jsonl")
ARQ_ATRASO = os.path.join(PASTA, "atraso.json")
ARQ_WEBHOOKS = os.path.join(PASTA, "webhooks.json")  # instancia -> url (spec 19b: o atendimento.sh confere o /webhook/find)
ARQ_SETS = os.path.join(PASTA, "webhook_sets.jsonl")  # cada /webhook/set: instancia e a URL SEM o token (CA19.23)
TRAVA = threading.Lock()
EM_CURSO = []  # sendText que chegou (para o teste saber que o disparo comecou)
CHAMADAS = []  # anthropic/central/hc: o que chegou (sem corpo)


def _json(valor) -> bytes:
    return json.dumps(valor, separators=(",", ":"), ensure_ascii=False).encode()


def _ler(arq, padrao):
    try:
        with open(arq, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return padrao


def _gravar(arq, valor):
    os.makedirs(os.path.dirname(arq), exist_ok=True)
    tmp = arq + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(valor, f)
    os.replace(tmp, arq)


class Base(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def responder(self, status, corpo):
        dados = _json(corpo)
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(dados)))
        self.end_headers()
        self.wfile.write(dados)

    def corpo(self):
        n = int(self.headers.get("Content-Length") or 0)
        bruto = self.rfile.read(n) if n else b""
        try:
            return json.loads(bruto) if bruto else {}
        except ValueError:
            return {}


class Evolution(Base):
    def do_GET(self):
        caminho = self.path.split("?")[0]
        if caminho == "/":
            return self.responder(200, {"status": 200, "message": "Welcome to the Evolution API (falsa)"})
        if caminho.startswith("/instance/connectionState/") or caminho == "/instance/connectionState":
            nome = caminho.rsplit("/", 1)[-1]
            return self.responder(200, {"instance": {"instanceName": nome, "state": _ler(ARQ_ESTADO, {}).get("state", "close")}})
        if caminho == "/instance/fetchInstances":
            est = _ler(ARQ_ESTADO, {})
            nome = os.environ.get("EVOLUTION_INSTANCE", "assistente")
            return self.responder(200, [{"name": nome, "connectionStatus": est.get("state", "close"),
                                         "ownerJid": "5500000000009@s.whatsapp.net", "token": "t" * 20}])
        if caminho.startswith("/webhook/find/"):
            url = _ler(ARQ_WEBHOOKS, {}).get(caminho.rsplit("/", 1)[-1])
            return self.responder(200, {"enabled": True, "url": url} if url else {})
        if caminho == "/_homolog/webhook_sets":
            try:
                with open(ARQ_SETS, encoding="utf-8") as f:
                    return self.responder(200, [json.loads(x) for x in f if x.strip()])
            except OSError:
                return self.responder(200, [])
        if caminho == "/_homolog/em_curso":
            return self.responder(200, {"n": len(EM_CURSO)})
        if caminho == "/_homolog/envios":
            try:
                with open(ARQ_ENVIOS, encoding="utf-8") as f:
                    linhas = [json.loads(x) for x in f if x.strip()]
            except OSError:
                linhas = []
            return self.responder(200, linhas)
        self.responder(404, {"erro": "rota desconhecida"})

    def do_POST(self):
        caminho = self.path.split("?")[0]
        corpo = self.corpo()
        if caminho.startswith("/message/sendText"):
            EM_CURSO.append(time.time())
            atraso = float(_ler(ARQ_ATRASO, {}).get("segundos", 0))
            if atraso:
                time.sleep(atraso)
            with TRAVA, open(ARQ_ENVIOS, "a", encoding="utf-8") as f:
                f.write(json.dumps({"numero": corpo.get("number"), "texto": corpo.get("text"), "t": time.time(),
                                    "instancia": caminho.rsplit("/", 1)[-1]}) + "\n")
            return self.responder(201, {"key": {"id": "FALSO" + str(int(time.time() * 1000))}, "status": "PENDING"})
        if caminho.startswith("/webhook/set/"):
            with TRAVA:
                urls = _ler(ARQ_WEBHOOKS, {})
                url = (corpo.get("webhook") or {}).get("url", "")
                urls[caminho.rsplit("/", 1)[-1]] = url
                _gravar(ARQ_WEBHOOKS, urls)
                with open(ARQ_SETS, "a", encoding="utf-8") as f:
                    f.write(json.dumps({"instancia": caminho.rsplit("/", 1)[-1], "base": url.rsplit("/", 1)[0], "t": time.time()}) + "\n")
            return self.responder(200, {})
        if caminho.startswith("/chat/getBase64FromMediaMessage/"):
            # o "audio" e o id da mensagem: o transcritor falso devolve "transcricao de <id>" (spec 19b, CA19.28)
            nome = ((corpo.get("message") or {}).get("key") or {}).get("id", "audio")
            return self.responder(200, {"base64": base64.b64encode(("NOME:%s\nxxxx" % nome).encode()).decode()})
        if caminho.startswith("/chat/sendPresence"):
            return self.responder(200, {})
        if caminho.startswith("/chat/whatsappNumbers"):
            return self.responder(200, [{"number": n, "exists": True, "jid": n + "@s.whatsapp.net"}
                                        for n in corpo.get("numbers", [])])
        if caminho == "/_homolog/estado":
            _gravar(ARQ_ESTADO, {"state": corpo.get("state", "open")})
            return self.responder(200, {"ok": True})
        if caminho == "/_homolog/atraso":
            _gravar(ARQ_ATRASO, {"segundos": corpo.get("segundos", 0)})
            return self.responder(200, {"ok": True})
        if caminho == "/_homolog/postar":
            req = urllib.request.Request(corpo["url"], data=_json(corpo["corpo"]), headers={"Content-Type": "application/json"})
            try:
                with urllib.request.urlopen(req, timeout=10) as r:
                    return self.responder(200, {"status": r.status, "corpo": r.read().decode()})
            except urllib.error.HTTPError as e:
                return self.responder(200, {"status": e.code, "corpo": e.read().decode()})
        self.responder(404, {"erro": "rota desconhecida"})


class Anthropic(Base):
    def do_POST(self):
        corpo = self.corpo()
        CHAMADAS.append(self.path)
        if any((t or {}).get("name") == "decidir" for t in corpo.get("tools") or []):
            # o atendimento na nuvem (spec 12): a ferramenta `decidir`, forcada; o pedido_id o proprio bot confere por conta dele
            return self.responder(200, {"id": "msg_falsa", "type": "message", "role": "assistant", "model": "falso",
                                        "content": [{"type": "tool_use", "id": "toolu_falsa", "name": "decidir",
                                                     "input": {"acao": "responder",
                                                               "mensagens": ["Resposta sintetica %d da homologacao." % len(CHAMADAS)]}}],
                                        "stop_reason": "tool_use", "usage": {"input_tokens": 1, "output_tokens": 1}})
        self.responder(200, {"id": "msg_falsa", "type": "message", "role": "assistant", "model": "falso",
                             "content": [{"type": "text", "text": "Resposta sintetica %d da homologacao." % len(CHAMADAS)}],
                             "stop_reason": "end_turn", "usage": {"input_tokens": 1, "output_tokens": 1}})


class Central(Base):
    def do_GET(self):
        CHAMADAS.append(self.path)
        self.responder(200, {"ok": True, "itens": []})

    do_POST = do_GET


class HC(Base):
    def do_GET(self):
        CHAMADAS.append(self.path)
        self.responder(200, {"ok": True})

    do_POST = do_GET


MODOS = {"evolution": (Evolution, 8080), "anthropic": (Anthropic, 9100), "central": (Central, 9101), "hc": (HC, 9102)}

if __name__ == "__main__":
    classe, porta = MODOS[sys.argv[1]]
    ThreadingHTTPServer(("0.0.0.0", porta), classe).serve_forever()
