"""Paridade Python x Java do painel (spec 05): status, opções, docs, agentes, serviços, teste de serviço e rede segura.

Uso: paridade_painel.py <db> comparar [--so-python] [--jar caminho.jar] [--detalhes] [--perfil PESSOAL|ATENDIMENTO]

<db> é um caminho de arquivo numa pasta FORA dos dois repos (ex.: C:\\Temp\\paridade\\painel.db): o script deriva dele um
banco novo por perfil e lado, migrado pelo Python. Nunca aponte para memoria.db. Portas reservadas: 18400 a 18499 (Python
18410, Java 18420, Anthropic falsa 18430, serviço falso 18440, Evolution falsa 18450). Tudo sintético e no loopback: nada
de Evolution nem de Anthropic reais, e os .md de docs são sintéticos num diretório temporário chamado "docs".

Para cada perfil roda a MESMA sequência no Python e no Java, cada um no seu banco (mesmo conteúdo inicial), e compara status,
corpo, o que a Anthropic falsa e o serviço falso receberam e o estado final do banco (agente, servico, painel_auditoria).

Normalizações (só o que é legitimamente diferente):
  - tempo_ms: "<ms>"; horários (criado_em, atualizado_em, data da auditoria): "<ts>"; timestamp do ping: "<ts>";
  - ordem das chaves do JSON: ignorada;
  - da Anthropic falsa só entram caminho, after_id, chave certa e anthropic-version (o SDK do Python tenta de novo em 5xx e
    manda outros cabeçalhos; isso não é contrato). Dos pedidos ao serviço falso: método, caminho, cabeçalhos enviados pelo
    serviço e o corpo do ping (com o timestamp normalizado).
"""
import argparse, atexit, http.client, json, os, socket, sqlite3, subprocess, sys, tempfile, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

import jwt

import evolution_falsa
import raiz_python

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

AQUI = Path(__file__).resolve().parent
REPO_JAVA = AQUI.parent.parent
# A raiz do Python vai para o processo filho (os subir_python*.py recusam sem ela): --raiz-python, ASSISTENTE_PY_RAIZ ou o padrão
RAIZ_PYTHON = raiz_python.raiz_das_paridades_antigas()
REPO_PYTHON = Path(r"C:\Git\pessoal\assistente-py")
PORTA_PYTHON, PORTA_JAVA, PORTA_ANTHROPIC, PORTA_SERVICO, PORTA_EVOLUTION = 18410, 18420, 18430, 18440, 18450
PORTAS_RESERVADAS = range(18400, 18500)
SEGREDO_JWT = "smoke-jwt-secret-0123456789abcdef0123456789abcdef"
SENHA_DONO = "senha-sintetica"
CHAVE_ANTHROPIC = "chave-anthropic-falsa-0123456789"
PROCESSOS: list[subprocess.Popen] = []
DONO = object()
DOCS = Path(tempfile.mkdtemp(prefix="paridade-painel-")) / "docs"
DOCS.mkdir()
DETALHES = False


# --- Anthropic falsa (GET /v1/models) ---

class AnthropicFalsa:
    def __init__(self):
        self.modo = "ok"          # ok | 500 | atraso
        self.modelos = [("m1", "Modelo Um"), ("m2", None), ("m3", "Modelo Tres")]
        self.por_pagina = 100
        self.pedidos: list[dict] = []
        self.trava = threading.Lock()

    def zerar(self):
        with self.trava:
            self.pedidos = []

    def resposta(self, consulta: dict):
        depois = consulta.get("after_id", [None])[0]
        ids = [m[0] for m in self.modelos]
        inicio = ids.index(depois) + 1 if depois in ids else 0
        pagina = self.modelos[inicio:inicio + self.por_pagina]
        dados = [{"type": "model", "id": i, "display_name": nome or "", "created_at": "2026-01-01T00:00:00Z"} for i, nome in pagina]
        return {"data": dados, "has_more": inicio + self.por_pagina < len(self.modelos),
                "first_id": dados[0]["id"] if dados else None, "last_id": dados[-1]["id"] if dados else None}


ANTHROPIC = AnthropicFalsa()


class ManipuladorAnthropic(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def do_GET(self):
        url = urlparse(self.path)
        consulta = parse_qs(url.query)
        with ANTHROPIC.trava:
            ANTHROPIC.pedidos.append({"caminho": url.path, "after_id": consulta.get("after_id", [None])[0],
                                      "chave_certa": self.headers.get("x-api-key") == CHAVE_ANTHROPIC,
                                      "versao": self.headers.get("anthropic-version")})
        if ANTHROPIC.modo == "atraso":
            time.sleep(15)
        if ANTHROPIC.modo == "500" or url.path != "/v1/models":
            corpo = b'{"type":"error","error":{"type":"api_error","message":"falha sintetica"}}'
            self.send_response(500)
        else:
            corpo = json.dumps(ANTHROPIC.resposta(consulta)).encode()
            self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(corpo)))
        self.end_headers()
        try:
            self.wfile.write(corpo)
        except OSError:
            pass


# --- serviço falso (o webhook do cliente) ---

class ServicoFalso:
    def __init__(self):
        self.pedidos: list[dict] = []
        self.trava = threading.Lock()

    def zerar(self):
        with self.trava:
            self.pedidos = []


SERVICO = ServicoFalso()


class ManipuladorServico(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def do_POST(self):
        tamanho = int(self.headers.get("Content-Length") or 0)
        corpo = self.rfile.read(tamanho)
        caminho = urlparse(self.path).path
        try:
            ping = json.loads(corpo)
        except ValueError:
            ping = corpo.decode(errors="replace")
        with SERVICO.trava:
            SERVICO.pedidos.append({"metodo": "POST", "caminho": caminho, "ping": ping,
                                    "content_type": (self.headers.get("Content-Type") or "").split(";")[0],
                                    "authorization": self.headers.get("Authorization"),
                                    "x_api_key": self.headers.get("X-Api-Key")})
        try:
            if caminho.startswith("/status/"):
                self.enviar(int(caminho[8:]), "falhou")
            elif caminho.startswith("/redirect/"):
                self.enviar(int(caminho[10:]), "movido", {"Location": "/destino"})
            elif caminho == "/grande":
                self.enviar(200, "é" * 3_000_000)
            elif caminho == "/emoji":
                self.enviar(200, "🎉" * 5000)
            elif caminho == "/binario":
                self.enviar(200, b"\xff\xfe\x00lixo", tipo="application/octet-stream")
            elif caminho == "/vazio":
                self.send_response(204)
                self.send_header("Content-Length", "0")
                self.end_headers()
            elif caminho == "/silencio":
                time.sleep(15)
            elif caminho == "/derrubar":
                self.close_connection = True
                self.connection.close()
            else:
                self.enviar(200, '{"reply":"pong"}', tipo="application/json")
        except OSError:
            pass

    def enviar(self, status, corpo, extra=None, tipo="text/plain; charset=utf-8"):
        dados = corpo if isinstance(corpo, bytes) else corpo.encode()
        self.send_response(status)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(len(dados)))
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(dados)


def iniciar_servidor(porta: int, manipulador) -> ThreadingHTTPServer:
    servidor = ThreadingHTTPServer(("127.0.0.1", porta), manipulador)
    servidor.daemon_threads = True
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


# --- processos ---

def ambiente(perfil: str, db: Path) -> dict:
    base = {k: os.environ[k] for k in ("PATH", "SYSTEMROOT", "TEMP", "TMP", "COMSPEC", "PATHEXT", "JAVA_HOME") if k in os.environ}
    casa = str(db.parent / "casa-sintetica")
    Path(casa).mkdir(exist_ok=True)
    base.update({"USERPROFILE": casa, "HOME": casa, "APPDATA": casa, "LOCALAPPDATA": casa})
    return {**base, "ASSISTENTE_PY_RAIZ": RAIZ_PYTHON, "PERFIL": perfil, "MEMORIA_DB": str(db), "JWT_SECRET": SEGREDO_JWT, "ADMIN_PASSWORD": SENHA_DONO,
            "MEU_NUMERO": "5500000000001", "EVOLUTION_URL": f"http://127.0.0.1:{PORTA_EVOLUTION}",
            "EVOLUTION_KEY": evolution_falsa.CHAVE, "EVOLUTION_INSTANCE": "teste" if perfil == "PESSOAL" else "atend-teste",
            "WEBHOOK_SECRET": "webhook-secret-sintetico-0123456789abcdef0123456789", "BOT_URL_INTERNA": "http://bot.invalid",
            "ANTHROPIC_API_KEY": CHAVE_ANTHROPIC, "ANTHROPIC_BASE_URL": f"http://127.0.0.1:{PORTA_ANTHROPIC}",
            "PYTHONIOENCODING": "utf-8", "JAVA_TOOL_OPTIONS": "-Duser.timezone=America/Sao_Paulo"}


def parar(p: subprocess.Popen):
    if p.poll() is None:
        subprocess.run(["taskkill", "/PID", str(p.pid), "/T", "/F"], capture_output=True)
        try:
            p.wait(10)
        except Exception:
            pass
    if p in PROCESSOS:
        PROCESSOS.remove(p)


atexit.register(lambda: [parar(p) for p in list(PROCESSOS)])


def token_do_dono() -> str:
    agora = int(time.time())
    return jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, SEGREDO_JWT, algorithm="HS256")


def token_de_usuario(uid: int) -> str:
    agora = int(time.time())
    return jwt.encode({"sub": f"u:{uid}", "v": 1, "iat": agora, "exp": agora + 7200, "login": agora}, SEGREDO_JWT, algorithm="HS256")


def subir(lado: str, perfil: str, db: Path, jar: Path | None, log: Path, python_painel: bool = True):
    java = lado == "java"
    porta = PORTA_JAVA if java or lado == "python2" else PORTA_PYTHON
    env = ambiente(perfil, db)
    if java:
        cmd = ["java", "-jar", str(jar), f"--server.port={porta}", f"--assistente.anthropic.url=http://127.0.0.1:{PORTA_ANTHROPIC}",
               f"--assistente.docs.dir={DOCS}"]
    else:
        cmd = [sys.executable, str(AQUI / ("subir_python_painel.py" if python_painel else "subir_python.py"))]
        env["PARIDADE_PORTA"] = str(porta)
        env["PARIDADE_DOCS"] = str(DOCS)
    saida = open(log, "wb")
    p = subprocess.Popen(cmd, env=env, cwd=tempfile.gettempdir(), stdout=saida, stderr=subprocess.STDOUT)
    PROCESSOS.append(p)
    limite = time.time() + 120
    while time.time() < limite:
        if p.poll() is not None:
            saida.close()
            sys.exit(f"{lado} ({perfil}) saiu na subida com código {p.returncode}:\n{log.read_text(errors='replace')[-1500:]}")
        try:
            if pedir(porta, "GET", "/api/eu", token=token_do_dono())[0] == 200:
                return p, porta
        except OSError:
            pass
        time.sleep(0.5)
    parar(p)
    sys.exit(f"{lado} ({perfil}) não respondeu em 120 s; log em {log}")


def apagar_banco(db: Path):
    for sufixo in ("", "-wal", "-shm"):
        Path(str(db) + sufixo).unlink(missing_ok=True)


def criar_banco(perfil: str, db: Path):
    """O Python migra o banco (e cria o principal); derruba e libera o arquivo. Depois entra o conteúdo inicial."""
    apagar_banco(db)
    p, _ = subir("python", perfil, db, None, db.with_suffix(".migracao.log"), python_painel=False)
    parar(p)
    time.sleep(2)
    con = None
    for _ in range(10):
        try:
            con = sqlite3.connect(db, timeout=15)
            break
        except sqlite3.OperationalError:
            time.sleep(1)
    try:
        # Três usuários do painel (a sessão é um token assinado com o segredo sintético) e dois números a mais
        for uid, login, grade in ((1, "leitor", {"servicos": "ver", "agentes": "ver", "conversas": "ver"}),
                                  (2, "editor", {"servicos": "editar", "agentes": "editar", "conversas": "editar",
                                                 "atendimento_integracao": "ver"}),
                                  (3, "nada", {})):
            con.execute("INSERT INTO painel_usuario (id, login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, "
                        "atualizado_em) VALUES (?, ?, ?, 'x', 1, 1, 0, '2026-10-01T00:00:00', '2026-10-01T00:00:00')", (uid, login, login))
            for funcao, nivel in grade.items():
                if perfil == "ATENDIMENTO" and funcao in ("agentes", "servicos"):
                    continue
                if perfil == "PESSOAL" and funcao.startswith("atendimento"):
                    continue
                con.execute("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?, ?, ?)", (uid, funcao, nivel))
        pref = "atend-" if perfil == "ATENDIMENTO" else ""
        con.execute("INSERT INTO numero (instancia, apelido, status, ativo, criado_em) VALUES (?, 'Segundo', 'conectado', 1, "
                    "'2026-10-01T00:00:00')", (pref + "segundo",))
        con.execute("INSERT INTO numero (instancia, apelido, status, ativo, criado_em) VALUES (?, 'Terceiro', 'desconectado', 1, "
                    "'2026-10-01T00:00:00')", (pref + "terceiro",))
        con.execute("INSERT INTO numero (instancia, apelido, status, ativo, criado_em) VALUES (?, 'Inativo', 'conectado', 0, "
                    "'2026-10-01T00:00:00')", (pref + "inativo",))
        con.commit()
    finally:
        con.close()


# --- HTTP ---

def pedir(porta: int, metodo: str, caminho: str, corpo=None, token: str | None = None, bruto: bytes | None = None,
          tipo: str | None = "application/json", timeout: int = 90):
    dados = bruto if bruto is not None else (json.dumps(corpo).encode() if corpo is not None else None)
    cab = {}
    if dados is not None and tipo:
        cab["Content-Type"] = tipo
    if token:
        cab["Authorization"] = f"Bearer {token}"
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=timeout)
    try:
        con.request(metodo, caminho, body=dados, headers=cab)
        r = con.getresponse()
        texto = r.read()
        status, cabecalhos = r.status, {k.lower(): v for k, v in r.getheaders()}
    finally:
        con.close()
    if "text/markdown" in cabecalhos.get("content-type", ""):
        return status, {"markdown": texto.decode("utf-8", errors="replace"), "tipo": cabecalhos["content-type"].lower().replace(" ", "")}, cabecalhos
    try:
        return status, json.loads(texto), cabecalhos
    except ValueError:
        return status, texto.decode(errors="replace"), cabecalhos


def normalizar(o):
    if isinstance(o, list):
        return [normalizar(x) for x in o]
    if isinstance(o, dict):
        saida = {}
        for k, v in o.items():
            if k == "tempo_ms" and isinstance(v, int):
                saida[k] = "<ms>"
            elif k in ("criado_em", "atualizado_em") and isinstance(v, str):
                saida[k] = "<ts>"
            else:
                saida[k] = normalizar(v)
        return saida
    return o


def ping_normalizado(pedido: dict) -> dict:
    ping = pedido["ping"]
    if isinstance(ping, dict) and "timestamp" in ping:
        ping = {**ping, "timestamp": "<ts>" if isinstance(ping["timestamp"], int) else ping["timestamp"]}
    return {**pedido, "ping": ping}


# --- a sequência ---

class Lado:
    def __init__(self, nome: str, perfil: str, porta: int, db: Path):
        self.nome, self.perfil, self.porta, self.db = nome, perfil, porta, db
        self.passos: list[dict] = []
        self.dono = token_do_dono()
        self.pessoal = perfil == "PESSOAL"

    def p(self, nome, metodo, caminho, corpo=None, token=DONO, bruto=None, tipo="application/json", esperado=None, extra=None):
        tk = self.dono if token is DONO else token
        ANTHROPIC.zerar()
        SERVICO.zerar()
        status, resp, _cab = pedir(self.porta, metodo, caminho, corpo, tk, bruto, tipo)
        passo = {"nome": nome, "status": status, "corpo": normalizar(resp), "esperado": esperado}
        if extra == "anthropic":
            passo["anthropic"] = sorted((json.dumps(x, sort_keys=True) for x in ANTHROPIC.pedidos))
        if extra == "servico":
            passo["servico"] = [ping_normalizado(x) for x in SERVICO.pedidos]
        self.passos.append(passo)
        return resp

    def sql(self, texto, params=()):
        c = sqlite3.connect(self.db, timeout=15)
        try:
            c.execute(texto, params)
            c.commit()
        finally:
            c.close()

    def evolution(self, estado, instancia=None):
        instancia = instancia or ("teste" if self.pessoal else "atend-teste")
        pedir(PORTA_EVOLUTION, "POST", "/_controle/reset")
        pedir(PORTA_EVOLUTION, "PUT", "/_controle/instancias", {instancia: {"state": estado}})

    def evolution_falha(self, modo):
        pedir(PORTA_EVOLUTION, "PUT", "/_controle/falhas", {"state": modo})

    def fluxo(self):
        pe = self.pessoal
        leitor, editor, nada = token_de_usuario(1), token_de_usuario(2), token_de_usuario(3)
        self.status_e_opcoes()
        self.docs(editor, nada)
        self.agentes(leitor, editor, nada)
        if pe:
            self.servicos(leitor, editor, nada)
        else:
            self.servicos_no_atendimento(editor)

    # --- status e opções ---
    def status_e_opcoes(self):
        p = self.p
        p("status sem token", "GET", "/api/status", token=None, esperado=401)
        p("status banco sem conversas", "GET", "/api/status", esperado=200)
        n1 = 1
        self.sql("INSERT INTO agente (nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) VALUES "
                 "('Base', 'p', 'm', '[]', 1, '2026-10-01T00:00:00', '2026-10-01T00:00:00')")
        for i, (aut, ult) in enumerate(((1, "2026-10-12T09:00:00"), (1, "2026-10-12T09:30:00"), (0, "2026-10-12T08:00:00"), (0, None))):
            self.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, criada_em, ultima_mensagem_em)"
                     " VALUES (?, ?, 'individual', 'AGENTE', 1, ?, '2026-10-01T00:00:00', ?)", (n1, f"55000000010{i + 1}@s.whatsapp.net", aut, ult))
        if self.pessoal:
            for estado in ("open", "connecting", "close", "banana", "OPEN"):
                self.evolution(estado)
                self.p(f"status estado {estado}", "GET", "/api/status", esperado=200)
            self.evolution("open")
            self.evolution_falha("500")
            self.p("status Evolution 500", "GET", "/api/status", esperado=200)
            self.evolution_falha("nao_json")
            self.p("status Evolution não JSON", "GET", "/api/status", esperado=200)
            self.evolution_falha("404")
            self.p("status Evolution 404", "GET", "/api/status", esperado=200)
            self.evolution_falha("recusada")
            self.p("status Evolution derrubada", "GET", "/api/status", esperado=200)
            self.evolution_falha("timeout")
            self.p("status Evolution lenta (5 s)", "GET", "/api/status", esperado=200)
            pedir(PORTA_EVOLUTION, "POST", "/_controle/reset")
            self.sql("UPDATE numero SET instancia = 'atend-teste' WHERE principal = 1")
            self.p("status principal do outro perfil", "GET", "/api/status", esperado=200)
            self.sql("UPDATE numero SET instancia = 'teste' WHERE principal = 1")
            self.sql("UPDATE numero SET principal = 0")
            self.p("status sem principal", "GET", "/api/status", esperado=200)
            self.sql("UPDATE numero SET principal = 1 WHERE id = 1")
        else:
            self.p("status ATENDIMENTO (estado null)", "GET", "/api/status", esperado=200)
        p("status de usuário sem permissões", "GET", "/api/status", token=token_de_usuario(3), esperado=200)
        p("status POST", "POST", "/api/status", esperado=405)

        p("opções sem token", "GET", "/api/opcoes", token=None, esperado=401)
        ANTHROPIC.modo = "500"
        p("opções com a Anthropic em 500 (reserva)", "GET", "/api/opcoes", esperado=200)
        ANTHROPIC.modo = "atraso"
        p("opções com a Anthropic lenta (10 s, reserva)", "GET", "/api/opcoes", esperado=200)
        ANTHROPIC.modo = "ok"
        ANTHROPIC.por_pagina = 2
        ANTHROPIC.modelos = [("m1", "Modelo Um"), ("m2", None), ("m3", "Modelo Tres"), ("m4", "")]
        p("opções paginadas", "GET", "/api/opcoes", esperado=200, extra="anthropic")
        ANTHROPIC.modelos = [("outro", "Outro")]
        p("opções de novo (cache de 1 h)", "GET", "/api/opcoes", esperado=200, extra="anthropic")
        p("opções de usuário sem permissões", "GET", "/api/opcoes", token=token_de_usuario(3), esperado=200)

    # --- docs ---
    def docs(self, editor, nada):
        p = self.p
        guia = "guia.md" if self.pessoal else "guia-atendimento.md"
        for f in DOCS.iterdir():
            f.unlink() if f.is_file() else f.rmdir()
        p("docs sem arquivo", "GET", "/api/docs", esperado=404)
        (DOCS / guia).write_bytes(b"\xef\xbb\xbf# Guia\r\n\r\nTexto com a\xc3\xa7\xc3\xa3o\rfim\n")
        p("docs com BOM e CRLF", "GET", "/api/docs", esperado=200)
        p("docs de usuário sem permissões", "GET", "/api/docs", token=nada, esperado=200)
        p("docs sem token", "GET", "/api/docs", token=None, esperado=401)
        (DOCS / guia).write_bytes("# Guia\n\nAção em latin1\n".encode("latin-1"))
        p("docs em latin-1", "GET", "/api/docs", esperado=422)
        (DOCS / guia).unlink()
        (DOCS / guia).mkdir()
        p("docs como diretório", "GET", "/api/docs", esperado=409)
        (DOCS / guia).rmdir()
        (DOCS / guia).write_bytes(b"")
        p("docs vazio", "GET", "/api/docs", esperado=200)
        p("docs integracao sem arquivo", "GET", "/api/docs/integracao", esperado=404)
        (DOCS / "contrato-gateway-empresa.md").write_bytes("# Contrato\r\nlinha\r\n".encode())
        p("docs integracao", "GET", "/api/docs/integracao", esperado=200 if not self.pessoal else 404)
        p("docs integracao sem token", "GET", "/api/docs/integracao", token=None, esperado=401 if not self.pessoal else 404)
        p("docs integracao de usuário sem a função", "GET", "/api/docs/integracao", token=nada, esperado=403 if not self.pessoal else 404)
        p("docs integracao de usuário com a função", "GET", "/api/docs/integracao", token=editor, esperado=200 if not self.pessoal else 404)
        (DOCS / "contrato-gateway-empresa.md").write_bytes(b"\xff\xfe")
        p("docs integracao em UTF-16 (422)", "GET", "/api/docs/integracao", esperado=422 if not self.pessoal else 404)

    # --- agentes ---
    def agentes(self, leitor, editor, nada):
        p = self.p
        base = {"nome": "Agente Teste", "system_prompt": "  Você ajuda.  "}
        p("agentes listar (um semeado)", "GET", "/api/agentes", esperado=200)
        r = p("agente criar mínimo", "POST", "/api/agentes", base, esperado=201)
        ida = r["id"] if isinstance(r, dict) else 0
        p("agente criar completo", "POST", "/api/agentes", {"nome": "  Vendas  ", "system_prompt": "p", "modelo": "claude-opus-5",
                                                           "ferramentas": ["historico", "web_search", "historico"], "ativo": False}, esperado=201)
        p("agente nome repetido", "POST", "/api/agentes", base, esperado=409)
        p("agente ferramenta desconhecida", "POST", "/api/agentes", {**base, "nome": "X", "ferramentas": ["rm_rf", "it's", "a\\b", "ção"]}, esperado=422)
        p("agente ferramenta do outro perfil", "POST", "/api/agentes", {**base, "nome": "Y", "ferramentas": ["lembretes", "central"]})
        for rotulo, corpo in (("sem campos", {}), ("nome vazio", {"nome": "  ", "system_prompt": "p"}), ("nome 101", {"nome": "n" * 101, "system_prompt": "p"}),
                              ("prompt vazio", {"nome": "Z", "system_prompt": ""}), ("nome número", {"nome": 5, "system_prompt": "p"}),
                              ("modelo null", {"nome": "Z", "system_prompt": "p", "modelo": None}),
                              ("ferramentas texto", {"nome": "Z", "system_prompt": "p", "ferramentas": "x"}),
                              ("ferramentas [1]", {"nome": "Z", "system_prompt": "p", "ferramentas": [1]}),
                              ("ativo talvez", {"nome": "Z", "system_prompt": "p", "ativo": "talvez"}),
                              ("lista", [1])):
            p(f"agente 422 {rotulo}", "POST", "/api/agentes", corpo, esperado=422)
        p("agente surrogate solto", "POST", "/api/agentes", bruto=b'{"nome": "\\ud800", "system_prompt": "p"}', esperado=422)
        p("agente UTF-8 inválido", "POST", "/api/agentes", bruto=b'{"nome": "a\xffb"}', esperado=400)
        p("agente JSON inválido", "POST", "/api/agentes", bruto=b"{", esperado=422)
        p("agente text/plain", "POST", "/api/agentes", bruto=json.dumps(base).encode(), tipo="text/plain", esperado=422)
        p("agente sem token", "POST", "/api/agentes", base, token=None, esperado=401)
        p("agente listar", "GET", "/api/agentes", esperado=200)
        p("agente ver", "GET", f"/api/agentes/{ida}", esperado=200)
        p("agente ver 404", "GET", "/api/agentes/9999", esperado=404)
        for id_ in ("0", "-1", str(2**63), "abc", "1.5"):
            p(f"agente ver 422 id {id_}", "GET", f"/api/agentes/{id_}", esperado=422)
        p("agente ver maior id", "GET", f"/api/agentes/{2**63 - 1}", esperado=404)
        p("agente editar", "PUT", f"/api/agentes/{ida}", {"nome": "Agente Teste", "system_prompt": "novo", "ferramentas": ["web_search"]}, esperado=200)
        p("agente editar 404 antes das ferramentas", "PUT", "/api/agentes/9999", {**base, "ferramentas": ["rm_rf"]}, esperado=404)
        p("agente editar nome de outro (409)", "PUT", f"/api/agentes/{ida}", {"nome": "Vendas", "system_prompt": "p"}, esperado=409)
        for i in range(3):
            p(f"agente duplicar {i + 1}", "POST", f"/api/agentes/{ida}/duplicar", esperado=201)
        p("agente duplicar 404", "POST", "/api/agentes/9999/duplicar", esperado=404)
        r = p("agente criar de 100 caracteres", "POST", "/api/agentes", {"nome": "🎉" * 100, "system_prompt": "p"}, esperado=201)
        idl = r["id"] if isinstance(r, dict) else 0
        p("agente duplicar nome de 100 emojis", "POST", f"/api/agentes/{idl}/duplicar", esperado=201)
        p("agente duplicar de novo", "POST", f"/api/agentes/{idl}/duplicar", esperado=201)
        # destino: conversas apontam para o agente
        self.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, criada_em, ultima_mensagem_em) "
                 "VALUES (1, '5500000000090@s.whatsapp.net', 'individual', 'AGENTE', ?, 1, '2026-10-01T00:00:00', '2026-10-13T10:00:00')", (ida,))
        self.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, criada_em) "
                 "VALUES (1, '120363000000000091@g.us', 'grupo', 'AGENTE', ?, 0, '2026-10-01T00:00:00')", (ida,))
        self.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, criada_em) "
                 "VALUES (1, \"5500000000092@s.whatsapp.net\", 'individual', 'SERVICO', ?, 1, '2026-10-01T00:00:00')", (ida,)) if self.pessoal else None
        p("agente desativar em uso (409)", "PUT", f"/api/agentes/{ida}", {"nome": "Renomeado", "system_prompt": "p", "ativo": False}, esperado=409)
        p("agente excluir em uso (409)", "DELETE", f"/api/agentes/{ida}", esperado=409)
        p("agente editar em uso sem desativar", "PUT", f"/api/agentes/{ida}", {"nome": "Agente Teste", "system_prompt": "p2"}, esperado=200)
        p("agente conversas", "GET", f"/api/agentes/{ida}/conversas", esperado=200)
        p("agente conversas 404", "GET", "/api/agentes/9999/conversas", esperado=404)
        p("agente conversas 422", "GET", "/api/agentes/0/conversas", esperado=422)
        p("agente conversas do leitor (conversas ver)", "GET", f"/api/agentes/{ida}/conversas", token=leitor, esperado=200)
        p("agente conversas sem a função", "GET", f"/api/agentes/{ida}/conversas", token=nada, esperado=403)
        self.sql("UPDATE conversa SET destino_tipo = NULL, destino_id = NULL WHERE destino_id = ?", (ida,))
        p("agente desativar depois de mudar o destino", "PUT", f"/api/agentes/{ida}", {"nome": "Agente Teste", "system_prompt": "p", "ativo": False}, esperado=200)
        p("agente excluir depois", "DELETE", f"/api/agentes/{ida}", esperado=204)
        p("agente excluir de novo (404)", "DELETE", f"/api/agentes/{ida}", esperado=404)
        # permissões
        for rotulo, tk in (("leitor", leitor), ("editor", editor), ("nada", nada)):
            p(f"agente listar como {rotulo}", "GET", "/api/agentes", token=tk)
            p(f"agente criar como {rotulo}", "POST", "/api/agentes", {"nome": f"Do {rotulo}", "system_prompt": "p"}, token=tk)
            p(f"agente excluir como {rotulo}", "DELETE", "/api/agentes/9999", token=tk)
        p("agente PATCH", "PATCH", "/api/agentes/1", {"nome": "x"}, esperado=405)

    # --- serviços (PESSOAL) ---
    def servicos(self, leitor, editor, nada):
        p = self.p
        url = f"http://127.0.0.1:{PORTA_SERVICO}"
        H = {"Authorization": "Bearer segredo-do-servico-XYZ", "X-Api-Key": "chave-servico-123"}
        p("servicos listar vazio", "GET", "/api/servicos", esperado=200)
        r = p("servico criar do dono liberado", "POST", "/api/servicos", {"nome": "  Loja  ", "webhook_url": url + "/ok", "headers": {**H, "X-Esp": "  a b  "},
                                                                          "permite_rede_interna": True}, esperado=201)
        ids = r["id"] if isinstance(r, dict) else 0
        r = p("servico criar do usuário (campo ignorado)", "POST", "/api/servicos", {"nome": "Do editor", "webhook_url": "https://servico.exemplo.test/hook",
                                                                                      "permite_rede_interna": True}, token=editor, esperado=201)
        ide = r["id"] if isinstance(r, dict) else 0
        p("servico nome repetido", "POST", "/api/servicos", {"nome": "Loja", "webhook_url": "http://x"}, esperado=409)
        for rotulo, corpo in (("sem campos", {}), ("url ftp", {"nome": "Z", "webhook_url": "ftp://x"}), ("url maiúscula", {"nome": "Z", "webhook_url": "HTTP://x"}),
                              ("url com espaço antes", {"nome": "Z", "webhook_url": " http://x"}), ("nome 101", {"nome": "n" * 101, "webhook_url": "http://x"}),
                              ("headers texto", {"nome": "Z", "webhook_url": "http://x", "headers": "a: b"}),
                              ("headers valor número", {"nome": "Z", "webhook_url": "http://x", "headers": {"a": 1}}),
                              ("header nome inválido", {"nome": "Z", "webhook_url": "http://x", "headers": {"bad name": "v"}}),
                              ("header Host", {"nome": "Z", "webhook_url": "http://x", "headers": {"Host": "x"}}),
                              ("header duplicado", {"nome": "Z", "webhook_url": "http://x", "headers": {"X-A": "1", "x-a": "2"}}),
                              ("header só espaços", {"nome": "Z", "webhook_url": "http://x", "headers": {"X-A": "   "}}),
                              ("header acento", {"nome": "Z", "webhook_url": "http://x", "headers": {"X-A": "João"}}),
                              ("header controle", {"nome": "Z", "webhook_url": "http://x", "headers": {"X-A": "a\r\nb"}}),
                              ("permite talvez", {"nome": "Z", "webhook_url": "http://x", "permite_rede_interna": "talvez"}),
                              ("permite lista", {"nome": "Z", "webhook_url": "http://x", "permite_rede_interna": [1]}),
                              ("ativo talvez", {"nome": "Z", "webhook_url": "http://x", "ativo": "talvez"})):
            p(f"servico 422 {rotulo}", "POST", "/api/servicos", corpo, esperado=422)
        p("servico header com apóstrofo (tchar válido, 201)", "POST", "/api/servicos", {"nome": "Apostrofo", "webhook_url": "http://x", "headers": {"it's": "v"}}, esperado=201)
        p("servico surrogate solto", "POST", "/api/servicos", bruto=b'{"nome": "\\ud800", "webhook_url": "http://x"}', esperado=422)
        p("servico listar (dono)", "GET", "/api/servicos", esperado=200)
        p("servico listar (leitor, mascarado)", "GET", "/api/servicos", token=leitor, esperado=200)
        p("servico ver (leitor, mascarado)", "GET", f"/api/servicos/{ids}", token=leitor, esperado=200)
        p("servico ver (editor, valores)", "GET", f"/api/servicos/{ids}", token=editor, esperado=200)
        p("servico ver 404", "GET", "/api/servicos/9999", esperado=404)
        p("servico ver 422", "GET", "/api/servicos/0", esperado=422)
        p("servico ver como nada", "GET", f"/api/servicos/{ids}", token=nada, esperado=403)
        # permite_rede_interna
        p("servico editor edita sem mexer na URL (mantém)", "PUT", f"/api/servicos/{ids}", {"nome": "Loja", "webhook_url": url + "/ok", "headers": H}, token=editor, esperado=200)
        p("servico dono sem o campo, mesma URL (mantém)", "PUT", f"/api/servicos/{ids}", {"nome": "Loja", "webhook_url": url + "/ok", "headers": H}, esperado=200)
        p("servico dono troca a URL sem o campo (zera)", "PUT", f"/api/servicos/{ids}", {"nome": "Loja", "webhook_url": url + "/ok2", "headers": H}, esperado=200)
        p("servico dono liga", "PUT", f"/api/servicos/{ids}", {"nome": "Loja", "webhook_url": url + "/ok", "headers": H, "permite_rede_interna": True}, esperado=200)
        p("servico editor troca a URL (zera)", "PUT", f"/api/servicos/{ids}", {"nome": "Loja", "webhook_url": url + "/outra", "headers": H, "permite_rede_interna": True},
          token=editor, esperado=200)
        p("servico dono liga de novo", "PUT", f"/api/servicos/{ids}", {"nome": "Loja", "webhook_url": url + "/ok", "headers": H, "permite_rede_interna": True}, esperado=200)
        p("servico editar nome de outro (409)", "PUT", f"/api/servicos/{ids}", {"nome": "Do editor", "webhook_url": url + "/ok"}, esperado=409)
        p("servico editar 404", "PUT", "/api/servicos/9999", {"nome": "x", "webhook_url": "http://x"}, esperado=404)
        # teste de serviço
        for caminho in ("/ok", "/status/500", "/status/404", "/redirect/302", "/redirect/308", "/vazio", "/binario", "/emoji", "/grande", "/derrubar"):
            p(f"testar com id {caminho}", "POST", f"/api/servicos/{self.criar_servico(f'T{caminho}', url + caminho, H)}/testar", esperado=200, extra="servico")
        for caminho in ("/ok", "/status/503", "/redirect/301"):
            p(f"testar sem salvar {caminho}", "POST", "/api/servicos/testar", {"nome": "", "webhook_url": url + caminho, "headers": H,
                                                                              "permite_rede_interna": True}, esperado=200, extra="servico")
        p("testar sem salvar, sem a liberação (recusa)", "POST", "/api/servicos/testar", {"nome": "T", "webhook_url": url + "/ok"}, esperado=200, extra="servico")
        p("testar sem salvar, usuário não libera", "POST", "/api/servicos/testar", {"nome": "T", "webhook_url": url + "/ok", "permite_rede_interna": True},
          token=editor, esperado=200, extra="servico")
        p("testar com id do usuário (sem liberação)", "POST", f"/api/servicos/{ide}/testar", token=editor, esperado=200, extra="servico")
        for rotulo, alvo in (("loopback", "http://127.0.0.1:1/x"), ("loopback v6", "http://[::1]/x"), ("privado", "http://10.0.0.5/x"), ("link-local", "http://169.254.169.254/x"),
                             ("CGNAT", "http://100.64.0.1/x"), ("mapeado", "http://[::ffff:10.0.0.1]/x"), ("NAT64", "http://[64:ff9b::a00:1]/x"),
                             ("6to4", "http://[2002:7f00:1::]/x"), ("site-local", "http://[fec0::1]/x"), ("hexa", "http://0x7f000001/x"), ("documentação", "http://203.0.113.9/x"),
                             ("userinfo", "http://u:p@127.0.0.1/x"), ("porta inválida", "http://127.0.0.1:99999/x"), ("colchete aberto", "http://[::1/x"),
                             ("sem host", "http:///x"), ("só porta", "http://:80/x"), ("não resolve", "http://nao-existe.invalid/x")):
            p(f"testar sem salvar, {rotulo}", "POST", "/api/servicos/testar", {"nome": "T", "webhook_url": alvo}, esperado=200, extra="servico")
        porta_fechada = self.porta_fechada()
        p("testar conexão recusada", "POST", "/api/servicos/testar", {"nome": "T", "webhook_url": f"http://127.0.0.1:{porta_fechada}/x",
                                                                      "permite_rede_interna": True}, esperado=200)
        p("testar nome de 120 caracteres", "POST", "/api/servicos/testar", {"nome": "n" * 120, "webhook_url": url + "/ok", "permite_rede_interna": True}, esperado=200)
        p("testar nome de 121 caracteres", "POST", "/api/servicos/testar", {"nome": "n" * 121, "webhook_url": url + "/ok"}, esperado=422)
        p("testar 404", "POST", "/api/servicos/9999/testar", esperado=404)
        p("testar 422", "POST", "/api/servicos/0/testar", esperado=422)
        p("testar servidor que trava (10 s)", "POST", "/api/servicos/testar", {"nome": "T", "webhook_url": url + "/silencio", "permite_rede_interna": True}, esperado=200)
        # servico em uso
        self.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, criada_em) "
                 "VALUES (1, '5500000000093@s.whatsapp.net', 'individual', 'SERVICO', ?, 1, '2026-10-01T00:00:00')", (ids,))
        p("servico desativar em uso (409)", "PUT", f"/api/servicos/{ids}", {"nome": "Loja", "webhook_url": url + "/ok", "ativo": False}, esperado=409)
        p("servico excluir em uso (409)", "DELETE", f"/api/servicos/{ids}", esperado=409)
        self.sql("UPDATE conversa SET destino_tipo = NULL, destino_id = NULL WHERE destino_tipo = 'SERVICO'")
        p("servico desativar depois", "PUT", f"/api/servicos/{ids}", {"nome": "Loja", "webhook_url": url + "/ok", "ativo": False}, esperado=200)
        p("servico testar inativo", "POST", f"/api/servicos/{ids}/testar", esperado=200, extra="servico")
        p("servico excluir", "DELETE", f"/api/servicos/{ids}", esperado=204)
        p("servico excluir de novo", "DELETE", f"/api/servicos/{ids}", esperado=404)
        for rotulo, tk in (("leitor", leitor), ("editor", editor), ("nada", nada)):
            p(f"servico criar como {rotulo}", "POST", "/api/servicos", {"nome": f"S {rotulo}", "webhook_url": "http://x"}, token=tk)
            p(f"servico testar como {rotulo}", "POST", "/api/servicos/testar", {"nome": "T", "webhook_url": "http://x"}, token=tk)
            p(f"servico excluir como {rotulo}", "DELETE", "/api/servicos/9999", token=tk)

    def servicos_no_atendimento(self, editor):
        p = self.p
        url = f"http://127.0.0.1:{PORTA_SERVICO}"
        p("atendimento: servicos do usuário (403)", "GET", "/api/servicos", token=editor, esperado=403)
        r = p("atendimento: dono cria serviço", "POST", "/api/servicos", {"nome": "Loja", "webhook_url": url + "/ok", "permite_rede_interna": True}, esperado=201)
        ids = r["id"] if isinstance(r, dict) else 0
        p("atendimento: dono testa com id", "POST", f"/api/servicos/{ids}/testar", esperado=200, extra="servico")
        p("atendimento: dono testa sem salvar", "POST", "/api/servicos/testar", {"nome": "", "webhook_url": url + "/ok", "permite_rede_interna": True},
          esperado=200, extra="servico")
        p("atendimento: dono excluir", "DELETE", f"/api/servicos/{ids}", esperado=204)

    def criar_servico(self, nome, url, headers) -> int:
        resp = pedir(self.porta, "POST", "/api/servicos", {"nome": nome, "webhook_url": url, "headers": headers, "permite_rede_interna": True},
                     self.dono)
        self.passos.append({"nome": f"criar {nome}", "status": resp[0], "corpo": normalizar(resp[1]), "esperado": 201})
        return resp[1]["id"]

    @staticmethod
    def porta_fechada() -> int:
        s = socket.socket()
        s.bind(("127.0.0.1", 0))
        porta = s.getsockname()[1]
        s.close()
        return porta

    def dump(self) -> dict:
        time.sleep(0.8)  # a auditoria é gravada depois da resposta
        c = sqlite3.connect(self.db, timeout=15)
        try:
            ts = lambda v: None if v is None else "<ts>"
            agentes = [[r[0], r[1], r[2], r[3], r[4], r[5], ts(r[6]), ts(r[7])] for r in c.execute(
                "SELECT id, nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em FROM agente ORDER BY id")]
            servicos = [[r[0], r[1], r[2], r[3], r[4], ts(r[5]), r[6]] for r in c.execute(
                "SELECT id, nome, webhook_url, headers_json, ativo, criado_em, permite_rede_interna FROM servico ORDER BY id")]
            auditoria = [list(r[:7]) + [ts(r[7])] for r in c.execute(
                "SELECT id, usuario_id, login, metodo, rota, alvo, status, criado_em FROM painel_auditoria ORDER BY id")]
        finally:
            c.close()
        return {"agente": agentes, "servico": servicos, "painel_auditoria": auditoria}


def rodar_lado(lado: str, perfil: str, base: Path, jar: Path | None):
    db = base.with_name(f"{base.stem}-{perfil.lower()}-{lado}.db")
    criar_banco(perfil, db)
    ANTHROPIC.modo, ANTHROPIC.por_pagina = "ok", 100
    ANTHROPIC.modelos = [("m1", "Modelo Um"), ("m2", None)]
    p, porta = subir(lado, perfil, db, jar, db.with_suffix(".log"))
    try:
        l = Lado(lado, perfil, porta, db)
        l.fluxo()
        return l, l.dump()
    finally:
        parar(p)


def comparar(a: Lado, da: dict, b: Lado, db_: dict) -> int:
    dif = 0
    if [x["nome"] for x in a.passos] != [x["nome"] for x in b.passos]:
        print("DIFERENTE: as sequências não têm os mesmos passos")
        return 1
    for x, y in zip(a.passos, b.passos):
        partes = [k for k in ("status", "corpo", "anthropic", "servico") if x.get(k) != y.get(k)]
        desvio = [l.nome for l, pas in ((a, x), (b, y)) if pas["esperado"] is not None and pas["status"] != pas["esperado"]]
        marca = "ok" if not partes else "DIFERENTE(" + ",".join(partes) + ")"
        if partes or desvio or DETALHES:
            print(f"  {marca:<10} {x['status']:>3} {x['nome']}" + ("" if not desvio else f"   !! ESPERADO {x['esperado']} ({'/'.join(desvio)})"))
        if DETALHES:
            print(f"      corpo={json.dumps(x['corpo'], ensure_ascii=False)[:300]}")
        if partes:
            dif += len(partes)
            for k in partes:
                print(f"      {a.nome}.{k}: {json.dumps(x.get(k), ensure_ascii=False)[:700]}")
                print(f"      {b.nome}.{k}: {json.dumps(y.get(k), ensure_ascii=False)[:700]}")
    print(f"  {len(a.passos)} passos comparados, {dif} diferenças")
    for k in da:
        if da[k] != db_[k]:
            dif += 1
            print(f"  DIFERENTE banco.{k}")
            for i, (u, v) in enumerate(zip(da[k], db_[k])):
                if u != v:
                    print(f"      linha {i}: {a.nome}: {u}\n               {b.nome}: {v}")
                    break
            if len(da[k]) != len(db_[k]):
                print(f"      linhas: {a.nome}={len(da[k])} {b.nome}={len(db_[k])}")
        else:
            print(f"  ok         banco.{k} ({len(da[k])} linhas)")
    return dif


def checar_banco(db: Path):
    r = str(db.resolve()).lower()
    if db.name.lower().startswith("memoria.db") or any(r.startswith(str(x).lower()) for x in (REPO_JAVA.resolve(), REPO_PYTHON)):
        sys.exit("O banco precisa ser um arquivo novo FORA dos dois repos (nunca memoria.db).")


def portas_escutando(ignorar=()) -> list[int]:
    ocupadas = []
    for porta in PORTAS_RESERVADAS:
        if porta in ignorar:
            continue
        s = socket.socket()
        s.settimeout(0.2)
        try:
            if s.connect_ex(("127.0.0.1", porta)) == 0:
                ocupadas.append(porta)
        finally:
            s.close()
    return ocupadas


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("db")
    ap.add_argument("acao", choices=["comparar"])
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true")
    ap.add_argument("--perfil", choices=["PESSOAL", "ATENDIMENTO"])
    args = ap.parse_args()
    global DETALHES
    DETALHES = args.detalhes
    base = Path(args.db)
    checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        jar = Path(args.jar) if args.jar else next((j for j in sorted((REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None)
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests ou passe --jar.")
    if portas_escutando():
        sys.exit(f"Há alguém escutando nas portas reservadas: {portas_escutando()}")
    falsos = [iniciar_servidor(PORTA_ANTHROPIC, ManipuladorAnthropic), iniciar_servidor(PORTA_SERVICO, ManipuladorServico),
              evolution_falsa.iniciar(PORTA_EVOLUTION)]
    outro = "python2" if args.so_python else "java"
    total = 0
    for perfil in ([args.perfil] if args.perfil else ["PESSOAL", "ATENDIMENTO"]):
        print(f"=== {perfil} ===")
        a, da = rodar_lado("python", perfil, base, jar)
        b, db_ = rodar_lado(outro, perfil, base, jar)
        b.nome = outro
        dif = comparar(a, da, b, db_)
        print(f"--- {perfil}: {dif} diferenças")
        total += dif
    for f in falsos:
        f.shutdown()
        f.server_close()
    time.sleep(1)
    sobrando = portas_escutando()
    print("Portas 18400-18499 ainda escutando:", sobrando or "nenhuma")
    print("TOTAL DIFERENÇAS:", total + len(sobrando))


if __name__ == "__main__":
    main()
