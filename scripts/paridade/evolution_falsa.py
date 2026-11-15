"""Evolution falsa para a paridade dos Números: http.server em 127.0.0.1, só biblioteca padrão.

Espelha a EvolutionFalsa de C:\\Git\\Assistente\\tests\\painel\\test_spec03_numeros.py para as rotas do recorte da
spec 02: fetchInstances, connectionState, logout, delete e webhook/set. Confere o header apikey, registra todo pedido
(inclusive os fora do recorte, com rota null) e injeta falhas. Nada sai do loopback.

Uso: python evolution_falsa.py [porta]   (padrão 18101)

Controle (JSON; só para quem roda a paridade):
  POST /_controle/reset                      zera instâncias, falhas e pedidos
  GET  /_controle/pedidos[?limpar=1]         lista os pedidos recebidos (e esvazia, com limpar=1)
  PUT  /_controle/instancias                 {"nome": {"state": "open", "ownerJid": "...", "token": "..."}}
  PUT  /_controle/falhas                     {"fetch|state|logout|delete|webhook": "<modo>"}
Modos de falha: 500 (corpo que ecoa QR e hash), 404, licenca (LICENSE_REQUIRED com 403), not_connected (400),
nao_json (200 com HTML), vazio (200 sem corpo), recusada (fecha a conexão sem responder), timeout (dorme 20 s).
"""
import json
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

CHAVE = "chave-evolution-falsa"
HASH = "HASHSEGREDOdaINSTANCIA0123456789"
QR = "iVBORw0KGgoQRSEGREDO999999AAAA"
ROTAS = ("fetch", "state", "logout", "delete", "webhook")


def rota_de(metodo: str, caminho: str):
    """(rota, nome da instância) do pedido, ou (None, None) se está fora do recorte."""
    if metodo == "GET" and caminho == "/instance/fetchInstances":
        return "fetch", None
    for prefixo, rota, esperado in (("/instance/connectionState/", "state", "GET"),
                                    ("/instance/logout/", "logout", "DELETE"),
                                    ("/instance/delete/", "delete", "DELETE"),
                                    ("/webhook/set/", "webhook", "POST")):
        if caminho.startswith(prefixo) and metodo == esperado:
            return rota, caminho[len(prefixo):]
    return None, None


class Estado:
    def __init__(self):
        self.trava = threading.Lock()
        self.zerar()

    def zerar(self):
        self.instancias: dict[str, dict] = {}
        self.falhas: dict[str, str] = {}
        self.pedidos: list[dict] = []
        self.webhooks: dict[str, dict] = {}


ESTADO = Estado()


class Manipulador(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    # --- utilidades ---
    def _corpo(self) -> bytes:
        n = int(self.headers.get("Content-Length") or 0)
        return self.rfile.read(n) if n else b""

    def _responder(self, status: int, corpo=None, texto: str | None = None):
        dados = (texto if texto is not None else json.dumps(corpo)).encode() if (corpo is not None or texto is not None) else b""
        self.send_response(status)
        self.send_header("Content-Type", "text/html" if texto is not None else "application/json")
        self.send_header("Content-Length", str(len(dados)))
        self.end_headers()
        self.wfile.write(dados)

    # --- controle ---
    def _controle(self, metodo: str, url, corpo: bytes) -> bool:
        if not url.path.startswith("/_controle/"):
            return False
        acao = url.path[len("/_controle/"):]
        with ESTADO.trava:
            if metodo == "POST" and acao == "reset":
                ESTADO.zerar()
                self._responder(200, {"ok": True})
            elif metodo == "GET" and acao == "pedidos":
                saida = list(ESTADO.pedidos)
                if parse_qs(url.query).get("limpar") == ["1"]:
                    ESTADO.pedidos.clear()
                self._responder(200, saida)
            elif metodo == "PUT" and acao == "instancias":
                ESTADO.instancias = json.loads(corpo or b"{}")
                self._responder(200, {"ok": True})
            elif metodo == "PUT" and acao == "falhas":
                ESTADO.falhas = json.loads(corpo or b"{}")
                self._responder(200, {"ok": True})
            else:
                self._responder(404, {"erro": "controle desconhecido"})
        return True

    # --- Evolution ---
    def _tratar(self, metodo: str):
        url = urlparse(self.path)
        corpo = self._corpo()
        if self._controle(metodo, url, corpo):
            return
        rota, nome = rota_de(metodo, url.path)
        try:
            analisado = json.loads(corpo) if corpo else None
        except ValueError:
            analisado = corpo.decode(errors="replace")
        registro = {"metodo": metodo, "caminho": url.path, "query": {k: v[0] for k, v in parse_qs(url.query).items()},
                    "corpo": analisado, "apikey_ok": self.headers.get("apikey") == CHAVE, "rota": rota}
        with ESTADO.trava:
            ESTADO.pedidos.append(registro)
            falha = ESTADO.falhas.get(rota) if rota else None
        if rota is None:
            return self._responder(404, {"erro": "rota desconhecida"})
        if not registro["apikey_ok"]:
            return self._responder(401, {"erro": "unauthorized"})
        if falha and self._falhar(falha):
            return
        with ESTADO.trava:
            self._atender(rota, nome, url, analisado)

    def _falhar(self, modo: str) -> bool:
        if modo == "timeout":
            time.sleep(20)
            return False
        if modo == "recusada":
            self.close_connection = True
            self.connection.shutdown(2)
            return True
        if modo == "500":
            self._responder(500, {"erro": "interno", "base64": QR, "hash": HASH})
        elif modo == "404":
            self._responder(404, {"response": {"message": ["The instance does not exist"]}})
        elif modo == "licenca":
            self._responder(403, {"status": 403, "response": {"message": ["LICENSE_REQUIRED"]}})
        elif modo == "not_connected":
            self._responder(400, {"response": {"message": ["The instance is not connected"]}})
        elif modo == "nao_json":
            self._responder(200, texto="<html>bad gateway</html>")
        elif modo == "vazio":
            self._responder(200)
        else:
            raise AssertionError(modo)
        return True

    def _atender(self, rota: str, nome: str | None, url, corpo):
        if rota == "fetch":
            alvo = parse_qs(url.query).get("instanceName", [None])[0]
            itens = [{"name": n, "ownerJid": i.get("ownerJid"), "connectionStatus": i.get("state"),
                      "token": i.get("token")}
                     for n, i in ESTADO.instancias.items() if alvo is None or n == alvo]
            return self._responder(200, itens)
        if rota == "webhook":
            ESTADO.webhooks[nome] = corpo
            return self._responder(201, {"webhook": {"enabled": True}})
        if nome not in ESTADO.instancias:
            return self._responder(404, {"response": {"message": [f'The "{nome}" instance does not exist']}})
        inst = ESTADO.instancias[nome]
        if rota == "state":
            return self._responder(200, {"instance": {"instanceName": nome, "state": inst["state"]}})
        if rota == "logout":
            if inst["state"] != "open":
                return self._responder(400, {"response": {"message": [f'The "{nome}" instance is not connected']}})
            inst["state"] = "close"
            return self._responder(200, {"status": "SUCCESS"})
        del ESTADO.instancias[nome]
        return self._responder(200, {"status": "SUCCESS"})

    def do_GET(self):
        self._tratar("GET")

    def do_POST(self):
        self._tratar("POST")

    def do_PUT(self):
        self._tratar("PUT")

    def do_DELETE(self):
        self._tratar("DELETE")


def iniciar(porta: int) -> ThreadingHTTPServer:
    """Sobe em 127.0.0.1 numa thread e devolve o servidor (shutdown() + server_close() para parar)."""
    servidor = ThreadingHTTPServer(("127.0.0.1", porta), Manipulador)
    servidor.daemon_threads = True
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


if __name__ == "__main__":
    porta = int(sys.argv[1]) if len(sys.argv) > 1 else 18101
    print(f"Evolution falsa em http://127.0.0.1:{porta}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", porta), Manipulador).serve_forever()
