"""Paridade Python x Java da conexão dos Números (spec 07): conectar-novo, /qr, /reconectar, qrcode.updated e
connection.update, num SQLite sintético, com a Evolution falsa e um healthchecks falso.

Uso: paridade_numeros_conexao.py <db> comparar [--so-python] [--jar caminho.jar] [--detalhes]

<db> é um caminho de arquivo numa pasta FORA dos dois repos (ex.: C:\\Temp\\paridade\\conexao.db): o script deriva dele um banco
novo por perfil e lado, migrado pelo Python. Nunca aponte para memoria.db. Portas reservadas: 18600 a 18699 (Evolution falsa
18601, healthchecks falso 18602, Python 18610, Java 18620). Tudo sintético e no loopback; nenhuma Evolution nem healthchecks
reais (a URL do healthchecks aponta para o falso, e a verificação de 5 min não roda na paridade: no fim o script confere que
ele não recebeu ping nenhum). No fim, confere que nada ficou escutando nas portas reservadas.

Para cada perfil roda a MESMA sequência no Python e no Java, cada um no seu banco, e compara: status e TEXTO CRU do corpo (não o
JSON já lido: a ordem das chaves e o formato dos números contam), os pedidos recebidos pela Evolution falsa (método, caminho,
query, corpo) e as tabelas numero, atendimento_config e painel_auditoria. As janelas de 30 s e 60 s e o prazo de 5 min dependem
do monotônico de cada processo, que o script não controla (D15): cada `connect` esperado usa um número diferente, e a sequência
de cada lado precisa terminar em menos de 30 s (o script confere).

Normalizações (só estas):
  - status_em: vira "<novo>" (valor diferente do último visto para aquele número nesta execução, ou o primeiro) ou "<igual>";
    null continua null. Nos dumps do banco vira "<ts>".
  - expira_em do QR: o script confere o formato (sem fuso, em segundos) e que está entre agora e agora + 60 s, e então vira "<ts>".
  - token do corpo do create: o script confere o formato (43 caracteres base64url) e vira "<43 base64url>"; também confere que
    o desfazer da criação só exclui quando a falsa devolve o mesmo token.
  - O QR é comparado como vem: a falsa o gera por número de sequência (qr(n)), igual nos dois lados.
"""
import argparse, atexit, hashlib, hmac, base64, http.client, json, re, socket, sqlite3, sys, threading, time
from datetime import datetime, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import jwt

sys.path.insert(0, str(Path(__file__).resolve().parent))
import evolution_falsa
import paridade_numeros as pn

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

AQUI = Path(__file__).resolve().parent
REPO_JAVA, REPO_PYTHON = pn.REPO_JAVA, pn.REPO_PYTHON
PORTA_FALSA, PORTA_HC, PORTA_PYTHON, PORTA_JAVA = 18601, 18602, 18610, 18620
PORTAS_RESERVADAS = range(18600, 18700)
HC_URL = f"http://127.0.0.1:{PORTA_HC}/hc-segredo-paridade-7f3a"
LIMITE_DA_SEQUENCIA = 30.0
OWNER = "5500000000001@s.whatsapp.net"
OWNER2 = "5500000000002@s.whatsapp.net"
QR_WEBHOOK = "iVBORw0KGgoQRSEGREDOwebhook01AAAA"
TOKEN_RE = re.compile(r"[A-Za-z0-9_-]{43}")
EXPIRA_RE = re.compile(r'"expira_em":"([^"]*)"')
FORMATO_EXPIRA = re.compile(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}")
STR = r'"(?:[^"\\]|\\.)*"'
NUMERO_RE = re.compile(r'\{"id":(\d+),"instancia":' + STR + r',"apelido":' + STR + r',"telefone":(?:null|' + STR +
                       r'),"status":' + STR + r',"status_em":(null|' + STR + r')')
DETALHES = False

# O ambiente dos scripts anteriores, com as portas desta paridade e o healthchecks no falso
pn.PORTA_FALSA, pn.PORTA_PYTHON, pn.PORTA_JAVA = PORTA_FALSA, PORTA_PYTHON, PORTA_JAVA
_ambiente_base = pn.ambiente


def _ambiente(perfil: str, db: Path) -> dict:
    return {**_ambiente_base(perfil, db), "HC_NUMEROS_URL": HC_URL}


pn.ambiente = _ambiente


# --- healthchecks falso: só registra; a verificação de 5 min não roda na paridade ---

PINGS: list[dict] = []


class HcManipulador(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def _tratar(self):
        n = int(self.headers.get("Content-Length") or 0)
        corpo = self.rfile.read(n).decode(errors="replace") if n else ""
        PINGS.append({"metodo": self.command, "caminho": self.path, "corpo": corpo})
        self.send_response(200)
        self.send_header("Content-Length", "2")
        self.end_headers()
        self.wfile.write(b"OK")

    do_GET = do_POST = _tratar


def iniciar_hc() -> ThreadingHTTPServer:
    servidor = ThreadingHTTPServer(("127.0.0.1", PORTA_HC), HcManipulador)
    servidor.daemon_threads = True
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


# --- HTTP ---

def pedir(porta: int, metodo: str, caminho: str, corpo=None, token: str | None = None, bruto: bytes | None = None,
          tipo: str | None = "application/json") -> tuple[int, str]:
    """(status, texto cru do corpo)."""
    dados = bruto if bruto is not None else (json.dumps(corpo).encode() if corpo is not None else None)
    cab = {}
    if dados is not None and tipo:
        cab["Content-Type"] = tipo
    if token:
        cab["Authorization"] = f"Bearer {token}"
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=60)
    try:
        con.request(metodo, caminho, body=dados, headers=cab)
        r = con.getresponse()
        return r.status, r.read().decode("utf-8", errors="replace")
    finally:
        con.close()


def token_de_usuario(uid: int) -> str:
    agora = int(time.time())
    return jwt.encode({"sub": f"u:{uid}", "v": 1, "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")


def token_do_webhook(instancia: str) -> str:
    digest = hmac.new(pn.WEBHOOK_SECRET.encode(), instancia.encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(digest).rstrip(b"=").decode()


# --- a sequência ---

class Lado:
    def __init__(self, nome: str, perfil: str, porta: int, db: Path, token: str):
        self.nome, self.perfil, self.porta, self.db, self.token = nome, perfil, porta, db, token
        self.passos: list[dict] = []
        self.ultimo_ts: dict = {}
        self.pessoal = perfil == "PESSOAL"
        self.problemas: list[str] = []
        self.duracao = 0.0
        self.leitor = token_de_usuario(1)

    def inst(self, nome: str) -> str:
        return nome if self.pessoal else f"atend-{nome}"

    def outra(self, nome: str) -> str:
        return f"atend-{nome}" if self.pessoal else nome

    # normalizações
    def norm_texto(self, texto: str, nome_do_passo: str) -> str:
        def numero(m):
            id_, valor = m.group(1), m.group(2)
            novo = "null" if valor == "null" else ('"<igual>"' if self.ultimo_ts.get(id_) == valor else '"<novo>"')
            self.ultimo_ts[id_] = valor
            return m.group(0)[: m.start(2) - m.start(0)] + novo

        def expira(m):
            valor = m.group(1)
            ok = FORMATO_EXPIRA.fullmatch(valor) is not None
            if ok:
                dif = datetime.fromisoformat(valor) - datetime.now()
                ok = timedelta(seconds=-5) <= dif <= timedelta(seconds=60)
            if not ok:
                self.problemas.append(f"{self.nome}: expira_em fora do formato/da janela em '{nome_do_passo}': {valor}")
            return '"expira_em":"<ts>"'

        return EXPIRA_RE.sub(expira, NUMERO_RE.sub(numero, texto))

    def norm_pedidos(self, pedidos: list[dict], nome_do_passo: str) -> list[dict]:
        saida = []
        for p in pedidos:
            p = dict(p)
            corpo = p.get("corpo")
            if p.get("rota") == "create" and isinstance(corpo, dict) and "token" in corpo:
                corpo = dict(corpo)
                if TOKEN_RE.fullmatch(str(corpo["token"])):
                    corpo["token"] = "<43 base64url>"
                else:
                    self.problemas.append(f"{self.nome}: token do create fora do formato em '{nome_do_passo}'")
                p["corpo"] = corpo
            saida.append(p)
        return saida

    def passo(self, nome, metodo, caminho, corpo=None, esperado=None, token=True, bruto=None, verifica=None, espera=0.0,
              tipo="application/json"):
        pn.controle("GET", "pedidos?limpar=1")
        tk = self.token if token is True else token
        status, texto = pedir(self.porta, metodo, caminho, corpo, tk, bruto, tipo)
        if espera:
            time.sleep(espera)
        pedidos = self.norm_pedidos(pn.controle("GET", "pedidos?limpar=1"), nome)
        time.sleep(0.02)
        if verifica is not None and not verifica(pedidos):
            self.problemas.append(f"{self.nome}: verificação dos pedidos falhou em '{nome}'")
        self.passos.append({"nome": nome, "status": status, "corpo": self.norm_texto(texto, nome), "pedidos": pedidos,
                            "esperado": esperado})
        try:
            return json.loads(texto)
        except ValueError:
            return texto

    def webhook(self, instancia: str, evento: str, data, esperado=200, token_certo=True, nome=None, espera=0.3):
        tk = token_do_webhook(instancia) if token_certo else "token-errado-sintetico"
        return self.passo(nome or f"webhook {evento} de {instancia}", "POST", f"/webhook/evolution/{instancia}/{tk}",
                          {"event": evento, "instance": instancia, "data": data}, esperado, token=None, espera=espera)

    def sql(self, texto, params=()):
        c = sqlite3.connect(self.db, timeout=15)
        try:
            c.execute(texto, params)
            c.commit()
        finally:
            c.close()

    def instancia(self, nome: str, estado: str | None, dono=None, token="tk"):
        pn.controle("PUT", "instancia/" + nome, None if estado is None else {"state": estado, "ownerJid": dono, "token": token})

    def falhas(self, falhas: dict):
        pn.controle("PUT", "falhas", falhas)

    def cadastrar(self, nome: str, estado: str | None = "close", dono=None) -> int:
        instancia = self.inst(nome)
        self.instancia(instancia, estado, dono)
        r = self.passo(f"cadastrar {nome} (Evolution {estado})", "POST", "/api/numeros", {"instancia": instancia, "apelido": nome.upper()}, 201)
        return r["id"] if isinstance(r, dict) else 0

    def deletou(self, instancia: str):
        return lambda pedidos: any(p["metodo"] == "DELETE" and p["caminho"] == f"/instance/delete/{instancia}" for p in pedidos)

    def nao_deletou(self):
        return lambda pedidos: not any(p["metodo"] == "DELETE" for p in pedidos)

    def sem_create(self):
        return lambda pedidos: not any(p["metodo"] == "POST" and p["caminho"] == "/instance/create" for p in pedidos)

    def destinos(self):
        if self.pessoal:
            return {"tipo": "AGENTE", "id": 101}, [("tipo desconhecido", {"tipo": "XYZ"}, 422), ("AGENTE inexistente", {"tipo": "AGENTE", "id": 99999}, 422),
                                                  ("AGENTE inativo", {"tipo": "AGENTE", "id": 102}, 409), ("MODULO no pessoal", {"tipo": "MODULO", "modulo": "atendimento"}, 422)]
        return {"tipo": "MODULO", "modulo": "atendimento"}, [("tipo desconhecido", {"tipo": "XYZ"}, 422), ("AGENTE no atendimento", {"tipo": "AGENTE", "id": 101}, 422),
                                                            ("MODULO desconhecido", {"tipo": "MODULO", "modulo": "xyz"}, 422)]

    def sequencia(self):
        passo, inst = self.passo, self.inst
        principal = inst("teste")
        valido, invalidos = self.destinos()
        self.instancia(principal, "open", OWNER)
        CN = "/api/numeros/conectar-novo"

        # --- conectar novo ---
        passo("conectar-novo ok com destino e apelido com emoji", "POST", CN, {"instancia": inst("cn-ok"), "apelido": "Um 😀 João", "destino_padrao": valido}, 201)
        passo("conectar-novo já no bot", "POST", CN, {"instancia": inst("cn-ok"), "apelido": "Um"}, 409, verifica=self.sem_create())
        self.instancia(inst("cn-fora"), "open", OWNER2)
        passo("conectar-novo já na Evolution (listada)", "POST", CN, {"instancia": inst("cn-fora"), "apelido": "F"}, 409, verifica=self.sem_create())
        self.instancia(inst("cn-uso"), "open", OWNER2)
        self.falhas({"fetch": "lista_vazia"})
        passo("conectar-novo already in use (o fetch não lista)", "POST", CN, {"instancia": inst("cn-uso"), "apelido": "U"}, 409, verifica=self.nao_deletou())
        self.falhas({})
        for desc, instancia, apelido in (("instância fora do regex", "X Y", "A"), ("instância com 41 caracteres", inst("x" * (41 - (0 if self.pessoal else 6))), "A"),
                                         ("apelido vazio", inst("cn-422"), ""), ("apelido só espaços", inst("cn-422"), "   "),
                                         ("instância nula", None, "A")):
            passo(f"conectar-novo 422 {desc}", "POST", CN, {"instancia": instancia, "apelido": apelido}, 422, verifica=lambda p: p == [])
        passo("conectar-novo 422 corpo não é objeto", "POST", CN, [1], 422)
        passo("conectar-novo 422 JSON inválido", "POST", CN, bruto=b"{nao json", esperado=422)
        passo("conectar-novo perfil errado", "POST", CN, {"instancia": self.outra("cn-outro"), "apelido": "O"}, 422, verifica=lambda p: p == [])
        for desc, destino, st in invalidos:
            passo(f"conectar-novo destino {desc}", "POST", CN, {"instancia": inst("cn-dest"), "apelido": "D", "destino_padrao": destino}, st, verifica=lambda p: p == [])
        passo("conectar-novo sem token", "POST", CN, {"instancia": inst("cn-sem"), "apelido": "S"}, 401, token=None)
        passo("conectar-novo usuário só com ver", "POST", CN, {"instancia": inst("cn-sem"), "apelido": "S"}, 403, token=self.leitor)
        self.falhas({"create": "licenca"})
        passo("conectar-novo create com licença", "POST", CN, {"instancia": inst("cn-lic"), "apelido": "L"}, 502, verifica=self.nao_deletou())
        self.falhas({"create": "500"})
        passo("conectar-novo create 500 sem ter criado", "POST", CN, {"instancia": inst("cn-500"), "apelido": "5"}, 502, verifica=self.nao_deletou())
        self.falhas({"create": "criar_e_500"})
        passo("conectar-novo create 500 depois de criar (desfaz pelo token)", "POST", CN, {"instancia": inst("cn-cai"), "apelido": "C"}, 502,
              verifica=self.deletou(inst("cn-cai")))
        self.falhas({"create": "criar_e_500_token_trocado"})
        passo("conectar-novo create 500 com token de outra instalação (não exclui)", "POST", CN, {"instancia": inst("cn-troca"), "apelido": "T"}, 502,
              verifica=self.nao_deletou())
        self.instancia(inst("cn-troca"), None)
        self.falhas({"webhook": "500"})
        passo("conectar-novo webhook/set 500 (apaga o número e desfaz)", "POST", CN, {"instancia": inst("cn-hook"), "apelido": "H"}, 502,
              verifica=self.deletou(inst("cn-hook")))
        self.falhas({"state": "500"})
        passo("conectar-novo connectionState 500 (201 com o QR da criação)", "POST", CN, {"instancia": inst("cn-state"), "apelido": "S"}, 201)
        self.falhas({"create": "criar_aberta"})
        passo("conectar-novo já open na criação", "POST", CN, {"instancia": inst("cn-aberta"), "apelido": "A"}, 201)
        self.falhas({"fetch": "500"})
        passo("conectar-novo com o fetch fora", "POST", CN, {"instancia": inst("cn-fetch"), "apelido": "F"}, 502, verifica=self.sem_create())
        self.falhas({})
        passo("conectar-novo repete depois das falhas (cn-cai)", "POST", CN, {"instancia": inst("cn-cai"), "apelido": "C"}, 201)
        passo("listar (depois do conectar-novo)", "GET", "/api/numeros", esperado=200)

        # --- /qr: um número diferente para cada connect esperado ---
        a = self.cadastrar("qr-a")
        passo("/qr: um connect", "GET", f"/api/numeros/{a}/qr", esperado=200)
        passo("/qr de novo (sem connect, o mesmo QR)", "GET", f"/api/numeros/{a}/qr", esperado=200)
        b = self.cadastrar("qr-b")
        passo("/qr antes do webhook", "GET", f"/api/numeros/{b}/qr", esperado=200)
        self.webhook(inst("qr-b"), "qrcode.updated", {"qrcode": {"base64": QR_WEBHOOK}})
        passo("/qr devolve o QR do webhook", "GET", f"/api/numeros/{b}/qr", esperado=200)
        c = self.cadastrar("qr-c")
        passo("/qr antes do open", "GET", f"/api/numeros/{c}/qr", esperado=200)
        self.instancia(inst("qr-c"), "open", OWNER2)
        self.webhook(inst("qr-c"), "connection.update", {"state": "open"})
        passo("/qr depois do open (conectado)", "GET", f"/api/numeros/{c}/qr", esperado=200)
        passo("listar (depois do /qr)", "GET", "/api/numeros", esperado=200)

        # --- /reconectar ---
        r1 = self.cadastrar("rec-a")
        passo("reconectar: um connect", "POST", f"/api/numeros/{r1}/reconectar", esperado=200)
        passo("reconectar de novo (sem connect)", "POST", f"/api/numeros/{r1}/reconectar", esperado=200)
        r2 = self.cadastrar("rec-b", "open", OWNER2)
        passo("desconectar (sessao_encerrada)", "POST", f"/api/numeros/{r2}/desconectar", esperado=200)
        passo("listar (motivo sessao_encerrada)", "GET", "/api/numeros", esperado=200)
        passo("reconectar depois de desconectar (limpa a marca)", "POST", f"/api/numeros/{r2}/reconectar", esperado=200)
        passo("listar (motivo limpo)", "GET", "/api/numeros", esperado=200)
        r3 = self.cadastrar("rec-c", "open", OWNER2)
        passo("reconectar com a Evolution já open", "POST", f"/api/numeros/{r3}/reconectar", esperado=200)

        # --- webhook e estado ---
        w1 = self.cadastrar("wh-a")
        self.webhook(inst("wh-a"), "qrcode.updated", {"qrcode": {"base64": QR_WEBHOOK}}, nome="qrcode.updated sem pareamento")
        passo("listar (sessao_encerrada pelo QR sem pareamento)", "GET", "/api/numeros", esperado=200)
        passo("/qr depois da sessão perdida (o QR não foi guardado)", "GET", f"/api/numeros/{w1}/qr", esperado=200)
        w2 = self.cadastrar("wh-b")
        self.webhook(inst("wh-b"), "connection.update", {"state": "close", "statusReason": 408}, espera=0.4)
        passo("listar (close 408: motivo null)", "GET", "/api/numeros", esperado=200)
        for i in range(10):
            self.webhook(inst("wh-b"), "connection.update", {"state": "close", "statusReason": 440}, nome=f"connection.update 440 #{i + 1}", espera=0.1)
        time.sleep(0.3)
        passo("listar (dez 440: conflito)", "GET", "/api/numeros", esperado=200)
        w3 = self.cadastrar("wh-c")
        self.webhook(inst("wh-c"), "connection.update", {"state": "close", "statusReason": "loggedOut"}, espera=0.4)
        passo("listar (loggedOut: sessao_encerrada)", "GET", "/api/numeros", esperado=200)
        time.sleep(1.1)  # status_em tem resolução de segundo: separa o close do open (a única mudança de status_em vista duas vezes)
        self.webhook(inst("wh-c"), "connection.update", {"state": "open"}, espera=0.4)
        passo("listar (open limpa o motivo)", "GET", "/api/numeros", esperado=200)
        w4 = self.cadastrar("wh-d")
        passo("/qr antes do payload inválido", "GET", f"/api/numeros/{w4}/qr", esperado=200)
        for desc, data in (("base64 malicioso", {"qrcode": {"base64": "javascript:alert(1)"}}), ("data:text/html", {"base64": "data:text/html;base64,PGh0bWw+"}),
                           ("qrcode de tipo errado", {"qrcode": 7}), ("data vazio", {}), ("data nulo", None)):
            self.webhook(inst("wh-d"), "qrcode.updated", data, nome=f"qrcode.updated inválido ({desc})", espera=0.2)
        self.webhook(inst("wh-d"), "qrcode.updated", {"base64": QR_WEBHOOK}, esperado=401, token_certo=False, nome="qrcode.updated com token errado")
        passo("/qr depois dos payloads inválidos (o QR do connect segue)", "GET", f"/api/numeros/{w4}/qr", esperado=200)
        passo("listar (depois do webhook)", "GET", "/api/numeros", esperado=200)

        # --- erros ---
        self.sql("INSERT INTO numero (instancia, apelido, criado_em) VALUES (?,?,?)", (self.outra("outro"), "Outro", "2026-01-01T00:00:00"))
        c_ = sqlite3.connect(self.db)
        idx = c_.execute("SELECT id FROM numero WHERE instancia = ?", (self.outra("outro"),)).fetchone()[0]
        c_.close()
        for rota, metodo in (("qr", "GET"), ("reconectar", "POST")):
            passo(f"{rota} 404", metodo, f"/api/numeros/99999/{rota}", esperado=404, verifica=lambda p: p == [])
            passo(f"{rota} do outro perfil", metodo, f"/api/numeros/{idx}/{rota}", esperado=409, verifica=lambda p: p == [])
            passo(f"{rota} 422 id 0", metodo, f"/api/numeros/0/{rota}", esperado=422)
            passo(f"{rota} 422 id não numérico", metodo, f"/api/numeros/abc/{rota}", esperado=422)
            passo(f"{rota} sem token", metodo, f"/api/numeros/{a}/{rota}", esperado=401, token=None, verifica=lambda p: p == [])
            passo(f"{rota} usuário só com ver", metodo, f"/api/numeros/{a}/{rota}", esperado=403, token=self.leitor, verifica=lambda p: p == [])
        passo("cadastrar repetido (POST /api/numeros)", "POST", "/api/numeros", {"instancia": inst("qr-a"), "apelido": "A"}, 409)
        passo("cadastrar repetido do conectar-novo", "POST", "/api/numeros", {"instancia": inst("cn-ok"), "apelido": "A"}, 409)
        s = self.cadastrar("sumida", None)
        passo("/qr com a instância sumida da Evolution", "GET", f"/api/numeros/{s}/qr", esperado=502)
        passo("reconectar com a instância sumida", "POST", f"/api/numeros/{s}/reconectar", esperado=502)
        f = self.cadastrar("fora")
        self.falhas({"state": "500"})
        passo("/qr com o estado em 500", "GET", f"/api/numeros/{f}/qr", esperado=502)
        self.falhas({"state": "licenca"})
        passo("/qr com licença", "GET", f"/api/numeros/{f}/qr", esperado=502)
        self.falhas({"connect": "500"})
        passo("reconectar com o connect em 500", "POST", f"/api/numeros/{f}/reconectar", esperado=502)
        f2 = self.cadastrar("fora2")  # o connect que falhou também conta: outro número, outro connect
        self.falhas({"connect": "nao_json"})
        passo("reconectar com o connect não JSON", "POST", f"/api/numeros/{f2}/reconectar", esperado=502)
        self.falhas({})
        passo("listar (final)", "GET", "/api/numeros", esperado=200)

    def dump(self) -> dict:
        time.sleep(0.8)  # a auditoria é gravada depois da resposta
        c = sqlite3.connect(self.db, timeout=15)
        try:
            ts = lambda v: None if v is None else "<ts>"
            numeros = [[r[0], r[1], r[2], r[3], r[4], r[5], ts(r[6]), ts(r[7]), r[8], r[9], r[10], r[11], r[12]] for r in c.execute(
                "SELECT id, instancia, apelido, telefone, bot_lid, status, status_em, criado_em, principal, destino_padrao_tipo, "
                "destino_padrao_id, destino_padrao_modulo, ativo FROM numero ORDER BY id")]
            config = [list(r) for r in c.execute("SELECT numero_id, modo, agente_id, limite_diario_usd, agrupamento_s, papel FROM atendimento_config ORDER BY numero_id")]
            auditoria = [list(r) for r in c.execute("SELECT usuario_id, login, metodo, rota, alvo, status FROM painel_auditoria ORDER BY id")]
        finally:
            c.close()
        return {"numero": numeros, "atendimento_config": config, "painel_auditoria": auditoria}


# --- orquestração ---

def semear(db: Path):
    """Agentes e serviços (como a spec 02) e o usuário 1, só com `ver` em Números (o 403 do /qr)."""
    pn.semear(db)
    c = sqlite3.connect(db)
    try:
        c.execute("INSERT INTO painel_usuario (id, login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, atualizado_em) "
                  "VALUES (1, 'leitor', 'leitor', 'x', 1, 1, 0, '2026-10-01T00:00:00', '2026-10-01T00:00:00')")
        c.execute("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (1, 'numeros', 'ver')")
        c.commit()
    finally:
        c.close()


def rodar_lado(lado: str, perfil: str, base: Path, jar: Path | None, token: str) -> tuple[Lado, dict]:
    db = base.with_name(f"{base.stem}-{perfil.lower()}-{lado}.db")
    pn.apagar_banco(db)
    p, _ = pn.subir("python", perfil, db, jar, db.with_suffix(".migracao.log"), token)
    pn.parar(p)
    for tentativa in range(10):
        time.sleep(1)
        try:
            semear(db)
            break
        except sqlite3.OperationalError:
            if tentativa == 9:
                raise
    p, porta = pn.subir(lado, perfil, db, jar, db.with_suffix(".log"), token)
    try:
        # Os dois lados sincronizam o webhook do principal na subida (D9): espera chegar e zera a falsa
        limite = time.time() + 8
        while time.time() < limite:
            if any(x.get("rota") == "webhook" for x in pn.controle("GET", "pedidos")):
                break
            time.sleep(0.2)
        time.sleep(0.5)
        pn.controle("POST", "reset")
        PINGS.clear()
        l = Lado(lado, perfil, porta, db, token)
        inicio = time.monotonic()
        l.sequencia()
        l.duracao = time.monotonic() - inicio
        return l, l.dump()
    finally:
        pn.parar(p)


def comparar(a: Lado, da: dict, b: Lado, db_: dict) -> int:
    dif = 0
    for l in (a, b):
        print(f"  {l.nome}: {len(l.passos)} passos em {l.duracao:.1f} s (limite {LIMITE_DA_SEQUENCIA:.0f} s: as janelas de 30 s e 60 s ficam de fora)")
        if l.duracao >= LIMITE_DA_SEQUENCIA:
            dif += 1
            print(f"  DIFERENTE: a sequência de {l.nome} demorou demais")
        for texto in l.problemas:
            dif += 1
            print(f"  DIFERENTE: {texto}")
    if [x["nome"] for x in a.passos] != [x["nome"] for x in b.passos]:
        print("DIFERENTE: as sequências não têm os mesmos passos")
        return dif + 1
    for x, y in zip(a.passos, b.passos):
        partes = [k for k in ("status", "corpo", "pedidos") if x[k] != y[k]]
        desvio = [l.nome for l, p in ((a, x), (b, y)) if p["esperado"] is not None and p["status"] != p["esperado"]]
        marca = "ok" if not partes else "DIFERENTE(" + ",".join(partes) + ")"
        print(f"  {marca:<10} {x['status']:>3} {x['nome']}" + ("" if not desvio else f"   !! ESPERADO {x['esperado']} ({'/'.join(desvio)})"))
        dif += len(desvio)
        if DETALHES:
            print(f"      corpo={x['corpo'][:300]}")
            if x["pedidos"]:
                print(f"      pedidos={json.dumps(x['pedidos'], ensure_ascii=False)[:500]}")
        for k in partes:
            dif += 1
            print(f"      {a.nome}.{k}: {json.dumps(x[k], ensure_ascii=False)[:700]}")
            print(f"      {b.nome}.{k}: {json.dumps(y[k], ensure_ascii=False)[:700]}")
    for k in da:
        if da[k] != db_[k]:
            dif += 1
            print(f"  DIFERENTE banco.{k}\n      {a.nome}: {da[k]}\n      {b.nome}: {db_[k]}")
        else:
            print(f"  ok         banco.{k} ({len(da[k])} linhas)")
    return dif


def escutando() -> list[int]:
    abertas = []
    for porta in PORTAS_RESERVADAS:
        with socket.socket() as s:
            s.settimeout(0.2)
            if s.connect_ex(("127.0.0.1", porta)) == 0:
                abertas.append(porta)
    return abertas


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("db")
    ap.add_argument("acao", choices=["comparar"])
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true")
    args = ap.parse_args()
    global DETALHES
    DETALHES = args.detalhes
    base = Path(args.db)
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        jar = Path(args.jar) if args.jar else next((j for j in sorted((REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None)
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests ou passe --jar.")
    ocupadas = escutando()
    if ocupadas:
        sys.exit(f"Portas reservadas já ocupadas: {ocupadas}")
    agora = int(time.time())
    token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")
    falsa = evolution_falsa.iniciar(PORTA_FALSA)
    hc = iniciar_hc()
    total = 0
    try:
        for perfil in ("PESSOAL", "ATENDIMENTO"):
            print(f"=== {perfil} ===")
            a, da = rodar_lado("python", perfil, base, jar, token)
            b, db_ = rodar_lado("python" if args.so_python else "java", perfil, base.with_name(base.stem + "-b.db"), jar, token)
            b.nome = "python2" if args.so_python else "java"
            dif = comparar(a, da, b, db_)
            if PINGS:
                dif += 1
                print(f"  DIFERENTE: o healthchecks falso recebeu {len(PINGS)} ping(s); a verificação de 5 min não deveria rodar")
            print(f"  diferenças em {perfil}: {dif}")
            total += dif
    finally:
        falsa.shutdown()
        falsa.server_close()
        hc.shutdown()
        hc.server_close()
    abertas = escutando()
    if abertas:
        total += 1
        print(f"DIFERENTE: ficou algo escutando nas portas reservadas: {abertas}")
    else:
        print("ok         nada escutando nas portas 18600-18699")
    print("TOTAL DIFERENÇAS:", total)


if __name__ == "__main__":
    main()
