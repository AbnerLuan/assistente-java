"""Evolution falsa para a paridade dos Números: http.server em 127.0.0.1, só biblioteca padrão.

Espelha a EvolutionFalsa de C:\\Git\\Assistente\\tests\\painel\\test_spec03_numeros.py para as rotas do recorte da
spec 02: fetchInstances, connectionState, logout, delete e webhook/set; a spec 07 soma create e connect. Confere o header apikey, registra todo pedido
(inclusive os fora do recorte, com rota null) e injeta falhas. Nada sai do loopback.

Uso: python evolution_falsa.py [porta]   (padrão 18101)

Controle (JSON; só para quem roda a paridade):
  POST /_controle/reset                      zera instâncias, falhas e pedidos
  GET  /_controle/pedidos[?limpar=1]         lista os pedidos recebidos (e esvazia, com limpar=1)
  PUT  /_controle/instancias                 {"nome": {"state": "open", "ownerJid": "...", "token": "..."}}
  PUT  /_controle/falhas                     {"fetch|state|logout|delete|webhook|create|connect": "<modo>"}
  PUT  /_controle/instancia/<nome>           {"state": ..., "ownerJid": ..., "token": ...} (null apaga só essa instância)
Modos de falha: 500 (corpo que ecoa QR e hash), 404, licenca (LICENSE_REQUIRED com 403), not_connected (400),
nao_json (200 com HTML), vazio (200 sem corpo), recusada (fecha a conexão sem responder), timeout (dorme 20 s).
Modos só do create (spec 07): criar_e_500 (cria guardando o token recebido e responde 500), criar_e_500_token_trocado (o mesmo,
mas a instância fica com o token de outra instalação) e criar_aberta (cria já open). Só do fetch: lista_vazia (200 com []).
O create devolve o QR de sequência (qr(n), como a EvolutionFalsa do Java), e o connect também; o connect deixa a instância em
connecting.

Spec 08 (envio no WhatsApp): sendText, sendPresence e getBase64FromMediaMessage, sempre no loopback e SEM enviar nada de verdade:
cada pedido fica registrado (rotas sendtext, presence, midia). O sendText devolve {"key": {"id": "BOT<n>"}} (n por processo, zerado
no reset). Modos de falha do sendtext: 500, 404, 400, 302, recusada, timeout, nao_json, sem_key_id. Controle novo:
  PUT /_controle/midia   {"tamanho": N} (N bytes "x") ou {"base64": "..."}: o que o getBase64FromMediaMessage devolve

Spec 14 (painel do atendimento): GET /group/fetchAllGroups/<instância>?getParticipants=false (rota "grupos", falhas como as outras:
500, 404, licenca, nao_json, vazio, recusada, timeout). O corpo é o do controle
  PUT /_controle/grupos  {"json": <qualquer JSON>}  ou  {"texto": "<corpo cru>"}   (padrão: [])

Spec 16 (envio em massa): POST /chat/whatsappNumbers/<instância> (rota "numeros", falhas como as outras e mais "objeto" = 200 que
não é lista) e o roteiro do envio, sempre no loopback e SEM enviar nada de verdade:
  GET /_controle/ping                         assinatura desta falsa (a paridade do envio em massa a confere antes de subir qualquer lado)
  PUT /_controle/numeros   {"sem_whatsapp": ["telefone", ...]}   telefones sem WhatsApp (os demais têm, jid = telefone@s.whatsapp.net)
  PUT /_controle/destinos  {"telefone": "<modo>"}                modo do sendText por destino (ok, 400, 500, recusada, sem_key_id)
  PUT /_controle/segurar   {"sendtext": true|false}              segura cada sendText até o POST /_controle/soltar (o item fica enviando)
  POST /_controle/soltar                                         solta os sendText segurados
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
ROTAS = ("fetch", "state", "logout", "delete", "webhook", "create", "connect", "sendtext", "presence", "midia", "grupos", "numeros")
MODOS_PROPRIOS = ("criar_e_500", "criar_e_500_token_trocado", "criar_aberta", "lista_vazia")


def rota_de(metodo: str, caminho: str):
    """(rota, nome da instância) do pedido, ou (None, None) se está fora do recorte."""
    if metodo == "GET" and caminho == "/instance/fetchInstances":
        return "fetch", None
    if metodo == "POST" and caminho == "/instance/create":
        return "create", None
    # Spec 08: sendText (/message/sendText/<instância>), sendPresence e getBase64FromMediaMessage; nada sai de verdade
    if metodo == "POST" and caminho.startswith("/chat/whatsappNumbers/"):
        return "numeros", caminho[len("/chat/whatsappNumbers/"):]
    if metodo == "GET" and caminho.startswith("/group/fetchAllGroups/"):
        return "grupos", caminho[len("/group/fetchAllGroups/"):]
    for prefixo, rota in (("/message/sendText/", "sendtext"), ("/chat/sendPresence/", "presence"),
                          ("/chat/getBase64FromMediaMessage/", "midia")):
        if metodo == "POST" and caminho.startswith(prefixo):
            return rota, caminho[len(prefixo):]
    for prefixo, rota, esperado in (("/instance/connectionState/", "state", "GET"),
                                    ("/instance/connect/", "connect", "GET"),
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
        # Spec 11b: o resultado de cada sendText, em ordem ("ok", "400", "500", "timeout"...); acabada a fila, vale ``falhas``
        self.envios: list[str] = []
        self.pedidos: list[dict] = []
        self.webhooks: dict[str, dict] = {}
        self.qrs = 0
        self.bot = 0
        self.midia: dict | None = None
        self.grupos: dict = {"json": []}
        self.sem_whatsapp: set[str] = set()
        self.destinos: dict[str, str] = {}
        self.segurar = False
        self.liberar = threading.Event()

    def novo_qr(self) -> str:
        """Só caracteres de base64, sequencial: o QR n é o mesmo nos dois lados da paridade."""
        self.qrs += 1
        return "iVBORw0KGgoQRSEGREDO%06dAAAA" % self.qrs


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
            elif metodo == "PUT" and acao.startswith("instancia/"):
                nome = acao[len("instancia/"):]
                valor = json.loads(corpo or b"null")
                if valor is None:
                    ESTADO.instancias.pop(nome, None)
                else:
                    ESTADO.instancias[nome] = valor
                self._responder(200, {"ok": True})
            elif metodo == "PUT" and acao == "midia":
                ESTADO.midia = json.loads(corpo or b"null")
                self._responder(200, {"ok": True})
            elif metodo == "PUT" and acao == "grupos":
                ESTADO.grupos = json.loads(corpo or b"{}")
                self._responder(200, {"ok": True})
            elif metodo == "GET" and acao == "ping":
                self._responder(200, {"falsa": "evolution_falsa.py", "numeros": True, "loopback": True})
            elif metodo == "PUT" and acao == "numeros":
                ESTADO.sem_whatsapp = set(json.loads(corpo or b"{}").get("sem_whatsapp", []))
                self._responder(200, {"ok": True})
            elif metodo == "PUT" and acao == "destinos":
                ESTADO.destinos = dict(json.loads(corpo or b"{}"))
                self._responder(200, {"ok": True})
            elif metodo == "PUT" and acao == "segurar":
                ESTADO.segurar = bool(json.loads(corpo or b"{}").get("sendtext"))
                if not ESTADO.segurar:
                    ESTADO.liberar.set()
                else:
                    ESTADO.liberar.clear()
                self._responder(200, {"ok": True})
            elif metodo == "POST" and acao == "soltar":
                ESTADO.segurar = False
                ESTADO.liberar.set()
                self._responder(200, {"ok": True})
            elif metodo == "PUT" and acao == "envios":
                ESTADO.envios = list(json.loads(corpo or b"[]"))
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
            if rota == "sendtext" and ESTADO.envios:
                proximo = ESTADO.envios.pop(0)
                falha = None if proximo == "ok" else proximo
            elif rota == "sendtext" and isinstance(analisado, dict):
                modo_do_destino = ESTADO.destinos.get(str(analisado.get("number", "")).split("@")[0])
                if modo_do_destino:
                    falha = None if modo_do_destino == "ok" else modo_do_destino
            segurar = rota == "sendtext" and ESTADO.segurar
        if segurar:
            # o sendText chegou (está registrado) e fica preso até o /_controle/soltar: fora da trava, para o resto da falsa responder
            ESTADO.liberar.wait(60)
        if rota is None:
            return self._responder(404, {"erro": "rota desconhecida"})
        if not registro["apikey_ok"]:
            return self._responder(401, {"erro": "unauthorized"})
        if falha and falha not in MODOS_PROPRIOS and falha != "sem_key_id" and self._falhar(falha):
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
        elif modo == "400":
            self._responder(400, {"response": {"message": ["Bad Request"]}})
        elif modo == "302":
            self.send_response(302)
            self.send_header("Location", "http://127.0.0.1:1/outro")
            self.send_header("Content-Length", "0")
            self.end_headers()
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
        if rota == "create":
            return self._criar(corpo)
        if rota == "fetch":
            if ESTADO.falhas.get("fetch") == "lista_vazia":
                return self._responder(200, [])
            alvo = parse_qs(url.query).get("instanceName", [None])[0]
            itens = [{"name": n, "ownerJid": i.get("ownerJid"), "connectionStatus": i.get("state"),
                      "token": i.get("token")}
                     for n, i in ESTADO.instancias.items() if alvo is None or n == alvo]
            return self._responder(200, itens)
        if rota == "sendtext":
            ESTADO.bot += 1
            destino = str((corpo or {}).get("number", "")).split("@")[0] if isinstance(corpo, dict) else ""
            if ESTADO.falhas.get("sendtext") == "sem_key_id" or ESTADO.destinos.get(destino) == "sem_key_id":
                return self._responder(201, {"status": "PENDING"})
            return self._responder(201, {"key": {"id": "BOT%d" % ESTADO.bot, "fromMe": True}, "status": "PENDING"})
        if rota == "numeros":
            if ESTADO.falhas.get("numeros") == "objeto":
                return self._responder(200, {"erro": "nao e lista"})
            numeros = corpo.get("numbers", []) if isinstance(corpo, dict) else []
            return self._responder(200, [{"exists": n not in ESTADO.sem_whatsapp, "jid": n + "@s.whatsapp.net", "number": n}
                                         for n in numeros])
        if rota == "presence":
            return self._responder(201, {})
        if rota == "grupos":
            if "texto" in ESTADO.grupos:
                return self._responder(200, texto=ESTADO.grupos["texto"])
            return self._responder(200, ESTADO.grupos.get("json", []))
        if rota == "midia":
            import base64
            m = ESTADO.midia or {}
            dados = m.get("base64") or base64.b64encode(b"x" * m["tamanho"] if "tamanho" in m else b"audio-sintetico").decode()
            return self._responder(200, {"base64": dados})
        if rota == "webhook":
            ESTADO.webhooks[nome] = corpo
            return self._responder(201, {"webhook": {"enabled": True}})
        if nome not in ESTADO.instancias:
            return self._responder(404, {"response": {"message": [f'The "{nome}" instance does not exist']}})
        inst = ESTADO.instancias[nome]
        if rota == "connect":
            if inst["state"] == "open":
                return self._responder(200, {"instance": {"instanceName": nome, "state": "open"}})
            inst["state"] = "connecting"
            return self._responder(200, {"pairingCode": None, "code": "2@xyz", "count": 1,
                                         "base64": "data:image/png;base64," + ESTADO.novo_qr()})
        if rota == "state":
            return self._responder(200, {"instance": {"instanceName": nome, "state": inst["state"]}})
        if rota == "logout":
            if inst["state"] != "open":
                return self._responder(400, {"response": {"message": [f'The "{nome}" instance is not connected']}})
            inst["state"] = "close"
            return self._responder(200, {"status": "SUCCESS"})
        del ESTADO.instancias[nome]
        return self._responder(200, {"status": "SUCCESS"})

    def _criar(self, corpo):
        nome = corpo["instanceName"]
        modo = ESTADO.falhas.get("create")
        if nome in ESTADO.instancias:
            return self._responder(403, {"status": 403, "response": {"message": [f'This name "{nome}" is already in use.']}})
        token = "token-de-outra-instalacao" if modo == "criar_e_500_token_trocado" else corpo.get("token")
        ESTADO.instancias[nome] = {"state": "open" if modo == "criar_aberta" else "connecting", "ownerJid": None, "token": token}
        if modo in ("criar_e_500", "criar_e_500_token_trocado"):
            return self._responder(500, {"erro": "interno", "base64": QR, "hash": HASH})
        return self._responder(201, {"instance": {"instanceName": nome, "status": "connecting"}, "hash": HASH,
                                     "qrcode": {"pairingCode": None, "code": "2@abc",
                                                "base64": "data:image/png;base64," + ESTADO.novo_qr()}})

    def do_GET(self):
        self._tratar("GET")

    def do_POST(self):
        self._tratar("POST")

    def do_PUT(self):
        self._tratar("PUT")

    def do_DELETE(self):
        self._tratar("DELETE")


class Servidor(ThreadingHTTPServer):
    def handle_error(self, request, client_address):
        # O cliente (o Java fecha a conexão a cada pedido) pode derrubar o socket: não é erro da falsa e só polui a saída
        if isinstance(sys.exc_info()[1], (ConnectionResetError, ConnectionAbortedError, BrokenPipeError)):
            return
        super().handle_error(request, client_address)


def iniciar(porta: int) -> ThreadingHTTPServer:
    """Sobe em 127.0.0.1 numa thread e devolve o servidor (shutdown() + server_close() para parar)."""
    servidor = Servidor(("127.0.0.1", porta), Manipulador)
    servidor.daemon_threads = True
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


if __name__ == "__main__":
    porta = int(sys.argv[1]) if len(sys.argv) > 1 else 18101
    print(f"Evolution falsa em http://127.0.0.1:{porta}", flush=True)
    Servidor(("127.0.0.1", porta), Manipulador).serve_forever()
