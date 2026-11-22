"""A empresa falsa da paridade da spec 13a (D7): UM processo com o endpoint v1 (HTTP, porta 19302) e o gateway v2 (HTTPS com certificado
sintético, porta 19303), no loopback. Guarda cada pedido recebido (método, caminho, cabeçalhos escolhidos e o corpo, ou o envelope
decifrado com a chave sintética) e responde por roteiro, escolhido pelo marcador #caso-N no texto do cliente, igual nos dois lados.
O gateway chama de volta http://127.0.0.1:<porta do lado>/gateway/retorno com o token de retorno sintético.

Tudo sintético: nenhuma credencial, URL ou telefone real. Só 127.0.0.1."""
import base64
import http.client
import ipaddress
import json
import os
import re
import ssl
import threading
import time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

PORTA_V1, PORTA_GATEWAY = 19302, 19303
CHAVE = bytes(range(32))
CLIENT_ID = "cliente-sintetico-13a"
CLIENT_SECRET = "segredo-do-cliente-sintetico-13a-Z9"
RETORNO_TOKEN = "retorno-sintetico-13a-0123456789abcdef0123456789abcdef"
USUARIO = "usuario-sintetico-13a"
SENHA = "senha-SENTINELA-13a-q7"
AUTH_VALOR = "auth-valor-SENTINELA-13a-7f3a9c"
PREFIXO_BEARER = "bearer-sintetico-13a-"
SENHA_P12 = "sintetica"
ECO_MOTIVO = f"eco {AUTH_VALOR} e {SENHA} e {USUARIO}:{SENHA} fim"
ECO_MENSAGEM = f"Oi {AUTH_VALOR} tchau"
MARCADOR = re.compile(r"#caso-(\d+)")
MENSAGEM_V1 = {1: ["Olá! Sou a resposta do caso 1."], 2: ["Primeira.", "Segunda.", "Terceira."]}


def caso_de(textos) -> int | None:
    achados = [int(n) for t in textos if isinstance(t, str) for n in MARCADOR.findall(t)]
    return achados[-1] if achados else None


def gerar_tls(pasta: Path) -> dict:
    """O par sintético (válido por 1 dia, só para 127.0.0.1): PEM para o Python (SSL_CERT_FILE) e PKCS12 para o Java (trustStore)."""
    pasta.mkdir(parents=True, exist_ok=True)
    chave = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    nome = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "127.0.0.1")])
    agora = datetime.now(timezone.utc)
    cert = (x509.CertificateBuilder().subject_name(nome).issuer_name(nome).public_key(chave.public_key())
            .serial_number(x509.random_serial_number()).not_valid_before(agora - timedelta(hours=1)).not_valid_after(agora + timedelta(days=1))
            .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ipaddress.ip_address("127.0.0.1"))]), critical=False)
            .add_extension(x509.BasicConstraints(ca=True, path_length=None), critical=True)
            .sign(chave, hashes.SHA256()))
    caminhos = {"cert": pasta / "empresa-falsa.pem", "chave": pasta / "empresa-falsa-chave.pem", "p12": pasta / "empresa-falsa.p12"}
    caminhos["cert"].write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    caminhos["chave"].write_bytes(chave.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
    caminhos["p12"].write_bytes(pkcs12.serialize_key_and_certificates(
        b"empresa", chave, cert, None, serialization.BestAvailableEncryption(SENHA_P12.encode())))
    return caminhos


def cifrar(dados: dict) -> str:
    iv = os.urandom(12)
    claro = json.dumps(dados, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    return base64.b64encode(iv + AESGCM(CHAVE).encrypt(iv, claro, None)).decode("ascii")


def decifrar(payload: str) -> dict:
    bruto = base64.b64decode(payload.encode("ascii"), validate=True)
    return json.loads(AESGCM(CHAVE).decrypt(bruto[:12], bruto[12:], None).decode("utf-8"))


def chamar_retorno(porta: int, corpo: bytes, cabecalhos: list | None = None, caminho="/gateway/retorno", metodo="POST") -> tuple:
    """O callback do gateway ao lado (HTTP, no loopback). `cabecalhos`: lista de pares (permite repetir o Authorization)."""
    if cabecalhos is None:
        cabecalhos = [("Authorization", f"Bearer {RETORNO_TOKEN}"), ("Content-Type", "application/json")]
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=30)
    try:
        con.putrequest(metodo, caminho, skip_accept_encoding=True)
        for k, v in cabecalhos:
            con.putheader(k, v)
        con.putheader("Content-Length", str(len(corpo)))
        con.endheaders(corpo)
        r = con.getresponse()
        return r.status, r.read().decode("utf-8", errors="replace")
    finally:
        con.close()


class Servidor(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def handle_error(self, request, client_address):
        pass


class EmpresaFalsa:
    def __init__(self, tls: dict):
        self.tls = tls
        self.trava = threading.Lock()
        self.porta_do_lado = None
        self.v1 = None
        self.gw = None
        self.zerar()

    def zerar(self):
        with self.trava:
            self.registros: list = []
            self.logins = 0
            self.revogados: set = set()
            self.token_atual = None
            self.auth_recusa = False
            self.gasto_401 = False
            self.forcar_v1 = None       # parte b: o caso do v1 para o pedido sem marcador (o Testar integração)
            self.forcar_gw = None       # parte b: None, 'nao_associado' etc. para o envelope sem marcador

    # --- ciclo de vida ---

    def iniciar(self):
        self.abrir_v1()
        self.gw = Servidor(("127.0.0.1", PORTA_GATEWAY), self._manipulador("gw"))
        contexto = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        contexto.load_cert_chain(str(self.tls["cert"]), str(self.tls["chave"]))
        self.gw.socket = contexto.wrap_socket(self.gw.socket, server_side=True)
        threading.Thread(target=self.gw.serve_forever, daemon=True).start()

    def abrir_v1(self):
        self.v1 = Servidor(("127.0.0.1", PORTA_V1), self._manipulador("v1"))
        threading.Thread(target=self.v1.serve_forever, daemon=True).start()

    def fechar_v1(self):
        """Porta fechada: a conexão é recusada até abrir_v1()."""
        if self.v1 is not None:
            self.v1.shutdown()
            self.v1.server_close()
            self.v1 = None

    def parar(self):
        self.fechar_v1()
        if self.gw is not None:
            self.gw.shutdown()
            self.gw.server_close()
            self.gw = None

    # --- registro ---

    def registrar(self, via, metodo, caminho, cab, caso, corpo):
        escolhidos = {k: cab.get(k) for k in ("idempotency-key", "authorization", "content-type", "x-client-id", "x-client-secret") if cab.get(k) is not None}
        with self.trava:
            self.registros.append({"via": via, "metodo": metodo, "caminho": caminho, "caso": caso, "cabecalhos": escolhidos, "corpo": corpo})

    def _manipulador(self, via):
        falsa = self

        class M(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, *a):
                pass

            def _corpo(self) -> bytes:
                return self.rfile.read(int(self.headers.get("Content-Length") or 0))

            def _responder(self, status, corpo=b"", tipo="application/json", extra=None):
                self.send_response(status)
                self.send_header("Content-Type", tipo)
                self.send_header("Content-Length", str(len(corpo)))
                for k, v in (extra or {}).items():
                    self.send_header(k, v)
                self.end_headers()
                self.wfile.write(corpo)

            def do_POST(self):
                cab = {k.lower(): v for k, v in self.headers.items()}
                corpo = self._corpo()
                if via == "v1":
                    falsa.tratar_v1(self, cab, corpo)
                else:
                    falsa.tratar_gw(self, cab, corpo)

            def do_GET(self):
                self._responder(404, b"{}")

        return M

    # --- v1 ---

    def tratar_v1(self, h, cab, corpo):
        if h.path == "/outro":
            self.registrar("v1", "POST", h.path, cab, None, None)
            return h._responder(200, b"{}")
        try:
            pedido = json.loads(corpo)
        except ValueError:
            pedido = {}
        caso = caso_de([m.get("texto") for m in pedido.get("mensagens", []) if isinstance(m, dict)])
        self.registrar("v1", "POST", h.path, cab, caso, pedido)
        if caso is None and self.forcar_v1 is not None:
            caso = self.forcar_v1
        pid = pedido.get("pedido_id")
        corpo_ok = lambda d: json.dumps({"pedido_id": pid, **d}, ensure_ascii=False).encode("utf-8")
        if caso in MENSAGEM_V1:
            return h._responder(200, corpo_ok({"acao": "responder", "mensagens": MENSAGEM_V1[caso]}))
        if caso == 3:
            return h._responder(200, corpo_ok({"acao": "transferir", "motivo": "cliente quer um humano", "mensagem_cliente": "Vou chamar um colega."}))
        if caso == 4:
            return h._responder(200, corpo_ok({"acao": "transferir", "motivo": "sem mensagem"}))
        if caso == 5:
            return h._responder(200, corpo_ok({"acao": "nao_responder", "motivo": "agradecimento"}))
        if caso == 6:
            return h._responder(200, "isto não é json".encode("utf-8"))
        if caso == 7:
            return h._responder(200, json.dumps({"pedido_id": "outro-pedido", "acao": "nao_responder"}).encode())
        if caso == 8:
            return h._responder(200, corpo_ok({"acao": "voar"}))
        if caso == 9:
            return h._responder(401, b'{"erro": "credencial"}')
        if caso == 10:
            return h._responder(503, b'{"erro": "indisponivel"}')
        if caso == 11:
            return h._responder(302, b"", extra={"Location": f"http://127.0.0.1:{PORTA_V1}/outro"})
        if caso == 12:
            return h._responder(200, b" " * (300 * 1024))
        if caso == 13:
            return h._responder(200, corpo_ok({"acao": "transferir", "motivo": ECO_MOTIVO, "mensagem_cliente": ECO_MENSAGEM}))
        return h._responder(200, corpo_ok({"acao": "nao_responder", "motivo": "caso sem roteiro"}))

    # --- gateway ---

    def retornar(self, dados: dict, repeticoes=1):
        for _ in range(repeticoes):
            chamar_retorno(self.porta_do_lado, json.dumps({"payload": cifrar(dados)}).encode())

    def tratar_gw(self, h, cab, corpo):
        caminho = h.path
        if caminho.endswith("/auth"):
            ok = cab.get("x-client-id") == CLIENT_ID and cab.get("x-client-secret") == CLIENT_SECRET
            self.registrar("gw", "POST", caminho, cab, None, None)
            if not ok or self.auth_recusa:
                return h._responder(401, b'{"erro": "login"}')
            with self.trava:
                self.logins += 1
                self.token_atual = f"{PREFIXO_BEARER}{self.logins}"
                n = self.token_atual
            return h._responder(200, json.dumps({"token": n, "segundosParaExpiracao": 3600}).encode())
        envelope, caso = None, None
        try:
            envelope = decifrar(json.loads(corpo)["payload"])
            caso = caso_de([envelope.get("mensagem")])
        except Exception:
            pass
        token = (cab.get("authorization") or "").removeprefix("Bearer ")
        self.registrar("gw", "POST", caminho, cab, caso, envelope)
        if token in self.revogados or (caso in (10, 12) and token == self.token_atual and not self.gasto_401):
            with self.trava:
                self.revogados.add(token)
                self.gasto_401 = caso == 10
            return h._responder(401, b'{"erro": "token"}')
        if caso is None and self.forcar_gw == "envio401":
            return h._responder(401, b'{"erro": "token"}')
        pid = (envelope or {}).get("idPedido")
        mid = f"msg-caso-{caso}"
        recibo = {"idPedido": pid, "mensagemId": mid, "status": "ENVIADA_IA"}
        retorno = {"versao": 2, "idPedido": pid, "mensagemId": mid, "status": "CONCLUIDO", "acao": "responder",
                   "mensagens": ["Olá! Sou a resposta do gateway."]}
        depois = []
        if caso == 2:
            self.retornar(retorno)
        elif caso == 3:
            recibo["status"] = "NAO_ASSOCIADO"
        elif caso == 4:
            recibo.update({"status": "FALHA_IA", "motivo": f"falhou no caso 4 {CLIENT_SECRET}"})
        elif caso == 5:
            depois = [{**retorno, "status": "FALHA_IA", "motivo": "a IA falhou depois do recibo"}]
        elif caso == 6:
            depois = [{**retorno, "status": "XPTO"}]
        elif caso == 7:
            depois = [retorno, retorno, retorno]
        elif caso == 8:
            depois = [{**retorno, "numeroRemetente": "5599999999999"}, retorno]
        elif caso == 9:
            depois = [{**retorno, "mensagemId": "outro-id"}, retorno]
        elif caso == 11:
            depois = [{**retorno, "mensagens": [f"eco {CLIENT_ID} e {CLIENT_SECRET} e {token}"], "motivo": "x"}]
        elif caso == 21:        # parte b: o comando transferido, só a mensagem ao colaborador
            depois = [{**retorno, "acao": "transferir", "motivo": "precisa de um humano", "mensagemCliente": "Vou chamar um colega."}]
            retorno.pop("mensagens", None)
        elif caso == 23:
            depois = [{k: v for k, v in {**retorno, "acao": "nao_responder", "motivo": "agradecimento"}.items() if k != "mensagens"}]
        elif caso is None and self.forcar_gw == "nao_associado":
            recibo["status"] = "NAO_ASSOCIADO"
        elif caso is None and self.forcar_gw == "sem_retorno":
            depois = []
        elif caso == 12:
            recibo["mensagemId"] = "msg-caso-12"
            depois = [retorno]
        else:
            depois = [retorno]
        h._responder(200, json.dumps({"payload": cifrar(recibo)}).encode())
        if caso != 2 and recibo["status"] == "ENVIADA_IA":
            def enviar():
                time.sleep(0.7)
                for d in depois:
                    self.retornar(d)
                    time.sleep(0.05)
            threading.Thread(target=enviar, daemon=True).start()


if __name__ == "__main__":
    pasta = Path(os.environ.get("TEMP", ".")) / "empresa-falsa-13a"
    falsa = EmpresaFalsa(gerar_tls(pasta))
    falsa.iniciar()
    print(f"empresa falsa: v1 em 127.0.0.1:{PORTA_V1}, gateway em 127.0.0.1:{PORTA_GATEWAY}")
    threading.Event().wait()
