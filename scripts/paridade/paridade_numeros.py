"""Paridade Python x Java das 7 rotas de /api/numeros (spec 02), num SQLite sintético e com a Evolution falsa.

Uso: paridade_numeros.py <db> comparar [--so-python] [--jar caminho.jar]

<db> é um caminho de arquivo (ex.: C:\\Temp\\paridade\\numeros.db) numa pasta FORA dos dois repos: o script deriva dele
um banco novo por perfil e lado (numeros-pessoal-python.db, ...), migrado pelo Python. Nunca aponte para memoria.db.

Para cada perfil (PESSOAL e ATENDIMENTO) e cada lado (Python na 18110; Java na 18120), o script: cria o banco com o
Python (que migra e cria o principal), semeia agentes/serviços sintéticos, sobe o servidor com um ambiente limpo e
sintético (nada do ambiente real, nada de .env), zera a Evolution falsa (18101) e roda a MESMA sequência. Depois
compara status, corpo, pedidos recebidos pela Evolution falsa e o estado final do banco (números, config do
atendimento, auditoria). Imprime TOTAL DIFERENÇAS: N.

--so-python: os dois lados sobem o Python (valida a sequência e a comparação consigo mesma).

Normalizações (só o que é legitimamente diferente):
  - status_em: gerado pelo relógio de cada lado. Vira "<novo>" (valor diferente do último visto para aquele número
    nesta execução, ou o primeiro) ou "<igual>" (mesmo valor), e null continua null. Assim a regra "só muda ao cruzar
    conectado/não conectado" continua conferida. Nos dumps do banco vira "<ts>" ou null.
  - Ordem das chaves do JSON: ignorada (comparação de objetos, não de texto).
  - Nos pedidos da Evolution falsa: o valor da apikey nunca é gravado, só se estava certo (apikey_ok).
  - Nada mais: ids, textos de erro, listas de erro do pydantic e o token do webhook são comparados como vêm.
"""
import argparse, atexit, http.client, json, os, re, sqlite3, subprocess, sys, tempfile, time, urllib.error, urllib.request
from pathlib import Path

import jwt

sys.path.insert(0, str(Path(__file__).resolve().parent))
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
REPO_PYTHON = Path(os.environ.get("ASSISTENTE_PY_RAIZ", r"C:\Git\pessoal\assistente-py"))
PORTA_FALSA, PORTA_PYTHON, PORTA_JAVA = 18101, 18110, 18120
SEGREDO_JWT = "smoke-jwt-secret-0123456789abcdef0123456789abcdef"
WEBHOOK_SECRET = "webhook-secret-sintetico-0123456789abcdef0123456789"
CHAVE_EVOLUTION = "chave-evolution-falsa"
BOT_URL = "http://bot.invalid"
JID = "5500000000001@s.whatsapp.net"
PROCESSOS: list[subprocess.Popen] = []
SO_DO_ENV_REAL = ("AUTHENTICATION_API_KEY", "POSTGRES_PASSWORD", "PAINEL_MASTER_SECRET", "PAINEL_OUTRO_URL")
# O script que sobe o Python; as paridades que precisam de outro (spec 10: transcrição pelo transcritor falso) trocam isto
SCRIPT_PYTHON = "subir_python.py"


# --- processos ---

def ambiente(perfil: str, db: Path) -> dict:
    """Ambiente limpo: só o que o SO exige e valores sintéticos. Nada do ambiente real do usuário."""
    base = {k: os.environ[k] for k in ("PATH", "SYSTEMROOT", "TEMP", "TMP", "COMSPEC", "PATHEXT", "JAVA_HOME")
            if k in os.environ}
    # Casa sintética: o SDK da Anthropic procura a configuração no HOME ao ser importado; assim não toca no do usuário
    casa = str(db.parent / "casa-sintetica")
    Path(casa).mkdir(exist_ok=True)
    base.update({"USERPROFILE": casa, "HOME": casa, "APPDATA": casa, "LOCALAPPDATA": casa})
    # O ambiente é montado do zero: as chaves que só existem no .env real (nomes, nunca valores) nunca entram nele, e os
    # subir_python*.py impedem a carga do .env e conferem que elas não chegaram ao processo
    assert not set(SO_DO_ENV_REAL) & set(base), "o ambiente da paridade herdou chave do .env real"
    return {**base, "ASSISTENTE_PY_RAIZ": RAIZ_PYTHON, "PERFIL": perfil, "MEMORIA_DB": str(db), "JWT_SECRET": SEGREDO_JWT, "ADMIN_PASSWORD": "senha-sintetica",
            "MEU_NUMERO": "5500000000001", "EVOLUTION_URL": f"http://127.0.0.1:{PORTA_FALSA}",
            "EVOLUTION_KEY": CHAVE_EVOLUTION, "EVOLUTION_INSTANCE": "teste" if perfil == "PESSOAL" else "atend-teste",
            "WEBHOOK_SECRET": WEBHOOK_SECRET, "BOT_URL_INTERNA": BOT_URL, "PYTHONIOENCODING": "utf-8",
            "JAVA_TOOL_OPTIONS": "-Duser.timezone=America/Sao_Paulo"}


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


def pronto(porta: int, token: str) -> bool:
    try:
        return pedir(porta, "GET", "/api/numeros", token=token)[0] == 200
    except OSError:
        return False


def subir(lado: str, perfil: str, db: Path, jar: Path | None, log: Path, token: str) -> tuple[subprocess.Popen, int]:
    """Sobe o servidor do lado sobre o banco e espera responder /api/numeros."""
    if lado == "java":
        porta, cmd, cwd = PORTA_JAVA, ["java", "-jar", str(jar), f"--server.port={PORTA_JAVA}"], tempfile.gettempdir()
    else:
        porta = PORTA_PYTHON if lado == "python" else PORTA_JAVA
        cmd = [sys.executable, str(AQUI / SCRIPT_PYTHON)]
        cwd = tempfile.gettempdir()
    env = ambiente(perfil, db)
    if lado != "java":
        env["PARIDADE_PORTA"] = str(porta)
    saida = open(log, "wb")
    p = subprocess.Popen(cmd, env=env, cwd=cwd, stdout=saida, stderr=subprocess.STDOUT)
    PROCESSOS.append(p)
    limite = time.time() + 120
    while time.time() < limite:
        if p.poll() is not None:
            saida.close()
            cauda = log.read_text(errors="replace")[-1500:]
            sys.exit(f"{lado} ({perfil}) saiu na subida com código {p.returncode}:\n{cauda}")
        if pronto(porta, token):
            return p, porta
        time.sleep(0.5)
    parar(p)
    sys.exit(f"{lado} ({perfil}) não respondeu em 120 s; log em {log}")


def semear(db: Path):
    """Agentes e serviços sintéticos para os destinos (ids altos: não colidem com os do bootstrap)."""
    c = sqlite3.connect(db)
    agora = "2026-01-01T00:00:00"
    for i, ativo in ((101, 1), (102, 0)):
        c.execute("INSERT INTO agente (id, nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) "
                  "VALUES (?,?,?,?,?,?,?,?)", (i, f"agente-sintetico-{i}", "prompt sintético", "modelo-falso", "[]", ativo, agora, agora))
        c.execute("INSERT INTO servico (id, nome, webhook_url, ativo, criado_em) VALUES (?,?,?,?,?)",
                  (i, f"servico-sintetico-{i}", "http://servico.invalid/x", ativo, agora))
    c.commit()
    c.close()


def apagar_banco(db: Path):
    for sufixo in ("", "-wal", "-shm"):
        Path(str(db) + sufixo).unlink(missing_ok=True)


# --- HTTP ---

def pedir(porta: int, metodo: str, caminho: str, corpo=None, token: str | None = None, bruto: bytes | None = None,
          tipo: str | None = "application/json"):
    """tipo: o Content-Type do corpo; "" = nenhum Content-Type (por http.client, que não inventa um)."""
    dados = bruto if bruto is not None else (json.dumps(corpo).encode() if corpo is not None else None)
    cab = {}
    if dados is not None and tipo:
        cab["Content-Type"] = tipo
    if token:
        cab["Authorization"] = f"Bearer {token}"
    if dados is not None and tipo is None:
        # o urllib usado antes punha este Content-Type sozinho; mantido para os pedidos não mudarem
        cab["Content-Type"] = "application/x-www-form-urlencoded"
    # http.client sem `Connection: close`: com o urllib (Connection: close e cabeçalho e corpo em dois send), uma rota que
    # responde sem ler o corpo (401/410 do webhook) fecha com RST no Windows e o cliente perde a resposta (WinError 10053)
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=30)
    try:
        con.request(metodo, caminho, body=dados, headers=cab)
        r = con.getresponse()
        status, texto = r.status, r.read()
    finally:
        con.close()
    try:
        return status, json.loads(texto)
    except ValueError:
        return status, texto.decode(errors="replace")


def controle(metodo: str, caminho: str, corpo=None):
    return pedir(PORTA_FALSA, metodo, "/_controle/" + caminho, corpo)[1]


# --- a sequência ---

class Lado:
    """Uma execução da sequência contra um servidor. Guarda cada passo para a comparação."""

    def __init__(self, nome: str, perfil: str, porta: int, db: Path, token: str):
        self.nome, self.perfil, self.porta, self.db, self.token = nome, perfil, porta, db, token
        self.passos: list[dict] = []
        self.ultimo_ts: dict = {}
        self.pessoal = perfil == "PESSOAL"

    def inst(self, nome: str) -> str:
        return nome if self.pessoal else f"atend-{nome}"

    def outra(self, nome: str) -> str:
        return f"atend-{nome}" if self.pessoal else nome

    def norm(self, o, numero_id=None):
        if isinstance(o, list):
            return [self.norm(x, numero_id) for x in o]
        if isinstance(o, dict):
            saida = {}
            for k, v in o.items():
                if k == "status_em" and (v is None or isinstance(v, str)):
                    chave = o.get("id", numero_id)
                    saida[k] = None if v is None else ("<igual>" if self.ultimo_ts.get(chave) == v else "<novo>")
                    self.ultimo_ts[chave] = v
                else:
                    saida[k] = self.norm(v, numero_id)
            return saida
        return o

    def passo(self, nome, metodo, caminho, corpo=None, esperado=None, token=True, bruto=None, numero=None, dorme=False, tipo="application/json"):
        controle("GET", "pedidos?limpar=1")
        if dorme:
            time.sleep(1.1)  # status_em tem resolução de segundo: separa as mudanças
        tk = self.token if token is True else token
        status, resp = pedir(self.porta, metodo, caminho, corpo, tk, bruto, tipo)
        pedidos = controle("GET", "pedidos?limpar=1")
        time.sleep(0.05)
        self.passos.append({"nome": nome, "status": status, "corpo": self.norm(resp, numero), "pedidos": pedidos,
                            "esperado": esperado})
        return resp

    def sql(self, texto, params=()):
        c = sqlite3.connect(self.db, timeout=15)
        try:
            c.execute(texto, params)
            c.commit()
        finally:
            c.close()

    def evolution(self, instancias: dict | None = None, falhas: dict | None = None):
        controle("PUT", "instancias", instancias if instancias is not None else {})
        controle("PUT", "falhas", falhas or {})

    def falhas(self, falhas: dict):
        controle("PUT", "falhas", falhas)

    def destinos(self):
        """(destino válido, [(descrição, destino, status esperado)]) do perfil."""
        if self.pessoal:
            return {"tipo": "AGENTE", "id": 101}, [
                ("tipo desconhecido", {"tipo": "XYZ"}, 422), ("AGENTE sem id", {"tipo": "AGENTE"}, 422),
                ("AGENTE com módulo", {"tipo": "AGENTE", "id": 101, "modulo": "m"}, 422),
                ("AGENTE inexistente", {"tipo": "AGENTE", "id": 99999}, 422),
                ("SERVICO inexistente", {"tipo": "SERVICO", "id": 99999}, 422),
                ("AGENTE inativo", {"tipo": "AGENTE", "id": 102}, 409), ("SERVICO inativo", {"tipo": "SERVICO", "id": 102}, 409),
                ("MODULO no pessoal", {"tipo": "MODULO", "modulo": "atendimento"}, 422),
                ("SERVICO ok", {"tipo": "SERVICO", "id": 101}, None)]
        return {"tipo": "MODULO", "modulo": "atendimento"}, [
            ("tipo desconhecido", {"tipo": "XYZ"}, 422), ("AGENTE no atendimento", {"tipo": "AGENTE", "id": 101}, 422),
            ("MODULO sem módulo", {"tipo": "MODULO"}, 422), ("MODULO com id", {"tipo": "MODULO", "id": 1, "modulo": "atendimento"}, 422),
            ("MODULO desconhecido", {"tipo": "MODULO", "modulo": "xyz"}, 422)]

    def sequencia(self):
        P, passo, inst = self.perfil, self.passo, self.inst
        principal = inst("teste")
        valido, invalidos = self.destinos()
        owner = "5500000000001@s.whatsapp.net"
        self.evolution({principal: {"state": "open", "ownerJid": owner, "token": "tk"}})

        passo("listar (só o principal)", "GET", "/api/numeros", esperado=200)
        passo("cadastrar sem token", "POST", "/api/numeros", {"instancia": inst("alfa"), "apelido": "A"}, 401, token=None)
        passo("cadastrar token lixo", "POST", "/api/numeros", {"instancia": inst("alfa"), "apelido": "A"}, 401, token="lixo")
        a = passo("cadastrar ok (apelido com espaços)", "POST", "/api/numeros", {"instancia": inst("alfa"), "apelido": "  Alfa  "}, 201)
        ida = a["id"] if isinstance(a, dict) else 0
        passo("cadastrar duplicado", "POST", "/api/numeros", {"instancia": inst("alfa"), "apelido": "A"}, 409)
        passo("cadastrar duplicado do principal", "POST", "/api/numeros", {"instancia": principal, "apelido": "A"}, 409)
        b = passo("cadastrar com principal/ativo/extra ignorados", "POST", "/api/numeros",
                  {"instancia": inst("beta"), "apelido": "Beta", "principal": True, "ativo": False, "extra": 1}, 201)
        idb = b["id"] if isinstance(b, dict) else 0
        self.falhas({"webhook": "recusada"})
        passo("cadastrar com a Evolution fora (conexão cortada)", "POST", "/api/numeros", {"instancia": inst("gama"), "apelido": "Gama"}, 201)
        self.falhas({"webhook": "500"})
        passo("cadastrar com webhook/set 500", "POST", "/api/numeros", {"instancia": inst("delta"), "apelido": "Delta"}, 201)
        self.falhas({})
        d = passo("cadastrar com destino válido", "POST", "/api/numeros", {"instancia": inst("epsilon"), "apelido": "Eps", "destino_padrao": valido}, 201)
        ide = d["id"] if isinstance(d, dict) else 0
        passo("cadastrar emoji e 100 pontos de código", "POST", "/api/numeros", {"instancia": inst("zeta"), "apelido": "🚀" * 100}, 201)
        passo("cadastrar apelido 101 pontos de código", "POST", "/api/numeros", {"instancia": inst("eta"), "apelido": "🚀" * 101}, 422)
        for desc, instancia in (("maiúscula", inst("Teta")), ("espaço", inst("t t")), ("41 caracteres", inst("x" * 41)),
                                ("vazia", ""), ("acento", inst("é")), ("não é texto", 5), ("nula", None)):
            passo(f"cadastrar 422 instância {desc}", "POST", "/api/numeros", {"instancia": instancia, "apelido": "x"}, 422)
        passo("cadastrar instância de 40 caracteres", "POST", "/api/numeros", {"instancia": inst("y" * (40 - (0 if self.pessoal else 6))), "apelido": "x"}, 201)
        for desc, apelido in (("vazio", ""), ("só espaços", "   "), ("101 caracteres", "a" * 101), ("nulo", None), ("número", 3)):
            passo(f"cadastrar 422 apelido {desc}", "POST", "/api/numeros", {"instancia": inst("iota"), "apelido": apelido}, 422)
        passo("cadastrar 422 sem campos", "POST", "/api/numeros", {}, 422)
        passo("cadastrar 422 corpo não é objeto", "POST", "/api/numeros", [1], 422)
        passo("cadastrar 422 JSON inválido", "POST", "/api/numeros", bruto=b"{nao json", esperado=422)
        passo("cadastrar 422 destino_padrao sem tipo", "POST", "/api/numeros", {"instancia": inst("kappa"), "apelido": "k", "destino_padrao": {}}, 422)
        passo("cadastrar perfil errado", "POST", "/api/numeros", {"instancia": self.outra("lambda"), "apelido": "L"}, 422)
        for desc, destino, st in invalidos:
            r = passo(f"cadastrar destino {desc}", "POST", "/api/numeros", {"instancia": inst("mu"), "apelido": "M", "destino_padrao": destino}, st or 201)
        passo("listar (depois dos cadastros)", "GET", "/api/numeros", esperado=200)
        passo("listar sem token", "GET", "/api/numeros", esperado=401, token=None)

        # PATCH
        base = f"/api/numeros/{ida}"
        passo("PATCH apelido", "PATCH", base, {"apelido": "  Alfa 2 "}, 200)
        passo("PATCH ativo false", "PATCH", base, {"ativo": False}, 200)
        passo("PATCH bot_lid só dígitos", "PATCH", base, {"bot_lid": " 123456 "}, 200)
        passo("PATCH bot_lid com @lid", "PATCH", base, {"bot_lid": "654321@lid"}, 200)
        passo("PATCH bot_lid null", "PATCH", base, {"bot_lid": None}, 200)
        passo("PATCH 422 bot_lid inválido", "PATCH", base, {"bot_lid": "abc"}, 422)
        passo("PATCH 422 bot_lid 31 dígitos", "PATCH", base, {"bot_lid": "1" * 31}, 422)
        passo("PATCH 422 campo extra", "PATCH", base, {"instancia": "novo"}, 422)
        passo("PATCH 422 principal", "PATCH", base, {"principal": True}, 422)
        passo("PATCH 422 apelido null", "PATCH", base, {"apelido": None}, 422)
        passo("PATCH 422 apelido vazio", "PATCH", base, {"apelido": "  "}, 422)
        passo("PATCH 422 ativo null", "PATCH", base, {"ativo": None}, 422)
        passo("PATCH 422 ativo texto", "PATCH", base, {"ativo": "talvez"}, 422)
        passo("PATCH 422 JSON inválido", "PATCH", base, bruto=b"[", esperado=422)
        passo("PATCH corpo vazio", "PATCH", base, {}, 200)
        passo("PATCH ativo true", "PATCH", base, {"ativo": True}, 200)
        passo("PATCH 404", "PATCH", "/api/numeros/99999", {"apelido": "x"}, 404)
        passo("PATCH 404 (maior id)", "PATCH", f"/api/numeros/{2**63 - 1}", {"apelido": "x"}, 404)
        passo("PATCH 422 id 0", "PATCH", "/api/numeros/0", {"apelido": "x"}, 422)
        passo("PATCH 422 id 2^63", "PATCH", f"/api/numeros/{2**63}", {"apelido": "x"}, 422)
        passo("PATCH 422 id não numérico", "PATCH", "/api/numeros/abc", {"apelido": "x"}, 422)
        passo("PATCH destino válido", "PATCH", base, {"destino_padrao": valido}, 200)
        passo("PATCH destino null limpa", "PATCH", base, {"destino_padrao": None}, 200)
        for desc, destino, st in invalidos:
            passo(f"PATCH destino {desc}", "PATCH", base, {"destino_padrao": destino}, st or 200)
        passo("PATCH apelido sem tocar o destino", "PATCH", f"/api/numeros/{ide}", {"apelido": "Eps 2"}, 200)
        self.sql("INSERT INTO numero (instancia, apelido, criado_em) VALUES (?,?,?)", (self.outra("outro"), "Outro", "2026-01-01T00:00:00"))
        c = sqlite3.connect(self.db)
        idx = c.execute("SELECT id FROM numero WHERE instancia = ?", (self.outra("outro"),)).fetchone()[0]
        c.close()
        passo("PATCH número do outro perfil (achado)", "PATCH", f"/api/numeros/{idx}", {"apelido": "Outro 2"}, 200)

        # sincronizar-webhook
        sinc = f"/api/numeros/{ida}/sincronizar-webhook"
        passo("sincronizar ok", "POST", sinc, esperado=200)
        passo("sincronizar de novo (idempotente)", "POST", sinc, esperado=200)
        self.falhas({"webhook": "500"})
        passo("sincronizar Evolution 500", "POST", sinc, esperado=502)
        self.falhas({"webhook": "recusada"})
        passo("sincronizar Evolution fora", "POST", sinc, esperado=502)
        self.falhas({"webhook": "licenca"})
        passo("sincronizar LICENSE_REQUIRED", "POST", sinc, esperado=502)
        self.falhas({})
        passo("sincronizar 404", "POST", "/api/numeros/99999/sincronizar-webhook", esperado=404)
        passo("sincronizar 422 id 0", "POST", "/api/numeros/0/sincronizar-webhook", esperado=422)
        passo("sincronizar do outro perfil", "POST", f"/api/numeros/{idx}/sincronizar-webhook", esperado=409)
        passo("sincronizar sem token", "POST", sinc, esperado=401, token=None)

        # status
        stt = f"/api/numeros/{ida}/status"
        al = inst("alfa")
        self.evolution({principal: {"state": "open", "ownerJid": owner, "token": "tk"},
                        al: {"state": "open", "ownerJid": "5500000000002@s.whatsapp.net", "token": "tk"},
                        inst("beta"): {"state": "open", "ownerJid": "99887766@lid", "token": "tk"}})
        passo("status open (preenche o telefone)", "GET", stt, esperado=200, numero=ida, dorme=True)
        passo("status open de novo (status_em igual)", "GET", stt, esperado=200, numero=ida, dorme=True)
        self.evolution({principal: {"state": "open", "ownerJid": owner}, al: {"state": "close", "ownerJid": "5500000000002@s.whatsapp.net"},
                        inst("beta"): {"state": "open", "ownerJid": "99887766@lid"}})
        passo("status close (status_em novo)", "GET", stt, esperado=200, numero=ida, dorme=True)
        self.evolution({principal: {"state": "open", "ownerJid": owner}, al: {"state": "connecting", "ownerJid": None},
                        inst("beta"): {"state": "open", "ownerJid": "99887766@lid"}})
        passo("status connecting (continua fora, status_em igual)", "GET", stt, esperado=200, numero=ida, dorme=True)
        self.evolution({principal: {"state": "open", "ownerJid": owner}, al: {"state": "refused", "ownerJid": None}})
        passo("status fora do mapa (não grava)", "GET", stt, esperado=200, numero=ida, dorme=True)
        passo("status do principal (open)", "GET", "/api/numeros/1/status", esperado=200, numero=1, dorme=True)
        passo("status instância ausente na Evolution (404)", "GET", f"/api/numeros/{idb}/status", esperado=502, numero=idb)
        self.evolution({principal: {"state": "open", "ownerJid": owner}, al: {"state": "open", "ownerJid": "5500000000002@s.whatsapp.net"},
                        inst("beta"): {"state": "open", "ownerJid": "99887766@lid"}})
        passo("status open com ownerJid @lid (beta)", "GET", f"/api/numeros/{idb}/status", esperado=200, numero=idb, dorme=True)
        self.falhas({"fetch": "500"})
        passo("status open com fetchInstances 500 (sem telefone: segue conectado)", "GET", f"/api/numeros/{idb}/status", esperado=200, numero=idb, dorme=True)
        self.falhas({"state": "404"})
        passo("status 404 da Evolution", "GET", stt, esperado=502, numero=ida)
        self.falhas({"state": "licenca"})
        passo("status LICENSE_REQUIRED", "GET", stt, esperado=502, numero=ida)
        self.falhas({"state": "500"})
        passo("status Evolution 500", "GET", stt, esperado=502, numero=ida)
        self.falhas({"state": "nao_json"})
        passo("status corpo não JSON", "GET", stt, esperado=502, numero=ida)
        self.falhas({"state": "vazio"})
        passo("status 200 com corpo vazio", "GET", stt, esperado=502, numero=ida)
        self.falhas({"state": "recusada"})
        passo("status Evolution fora", "GET", stt, esperado=502, numero=ida)
        self.falhas({})
        passo("status 404", "GET", "/api/numeros/99999/status", esperado=404)
        passo("status do outro perfil", "GET", f"/api/numeros/{idx}/status", esperado=409)
        passo("status sem token", "GET", stt, esperado=401, token=None)

        # desconectar
        des = f"/api/numeros/{ida}/desconectar"
        self.evolution({principal: {"state": "open", "ownerJid": owner}, al: {"state": "open", "ownerJid": "5500000000002@s.whatsapp.net"},
                        inst("beta"): {"state": "close", "ownerJid": None}})
        passo("lista antes de desconectar", "GET", "/api/numeros", esperado=200)
        passo("desconectar ok (sessao_encerrada)", "POST", des, esperado=200, numero=ida)
        passo("lista depois (motivo)", "GET", "/api/numeros", esperado=200)
        passo("desconectar de novo (not connected conta)", "POST", des, esperado=200, numero=ida)
        self.falhas({"logout": "not_connected"})
        passo("desconectar com not connected forçado", "POST", f"/api/numeros/{idb}/desconectar", esperado=200, numero=idb)
        self.falhas({"logout": "500"})
        passo("desconectar Evolution 500 (nada grava)", "POST", f"/api/numeros/{ide}/desconectar", esperado=502, numero=ide)
        self.falhas({"logout": "licenca"})
        passo("desconectar LICENSE_REQUIRED", "POST", des, esperado=502, numero=ida)
        self.falhas({"logout": "recusada"})
        passo("desconectar Evolution fora", "POST", des, esperado=502, numero=ida)
        self.falhas({"logout": "404"})
        passo("desconectar 404 da Evolution", "POST", des, esperado=502, numero=ida)
        self.falhas({})
        passo("desconectar instância ausente na Evolution", "POST", f"/api/numeros/{ide}/desconectar", esperado=502, numero=ide)
        passo("desconectar 404", "POST", "/api/numeros/99999/desconectar", esperado=404)
        passo("desconectar do outro perfil", "POST", f"/api/numeros/{idx}/desconectar", esperado=409)
        self.evolution({principal: {"state": "open", "ownerJid": owner}, al: {"state": "open", "ownerJid": "5500000000002@s.whatsapp.net"}})
        passo("status open limpa o motivo", "GET", stt, esperado=200, numero=ida, dorme=True)
        passo("lista (motivo limpo)", "GET", "/api/numeros", esperado=200)
        passo("desconectar sem token", "POST", des, esperado=401, token=None)

        # excluir
        passo("excluir principal", "DELETE", "/api/numeros/1", esperado=409)
        self.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, autorizada, criada_em) VALUES (?,?,?,0,?)",
                 (idb, "5500000000009@s.whatsapp.net", "individual", "2026-01-01T00:00:00"))
        passo("excluir com conversa (inativa)", "DELETE", f"/api/numeros/{idb}", esperado=409)
        passo("excluir do outro perfil", "DELETE", f"/api/numeros/{idx}", esperado=409)
        passo("excluir 404", "DELETE", "/api/numeros/99999", esperado=404)
        passo("excluir 422 id 0", "DELETE", "/api/numeros/0", esperado=422)
        self.falhas({"delete": "500"})
        passo("excluir Evolution 500 (o número fica)", "DELETE", f"/api/numeros/{ide}", esperado=502)
        self.falhas({"delete": "licenca"})
        passo("excluir LICENSE_REQUIRED", "DELETE", f"/api/numeros/{ide}", esperado=502)
        self.falhas({"delete": "recusada"})
        passo("excluir Evolution fora", "DELETE", f"/api/numeros/{ide}", esperado=502)
        self.falhas({})
        passo("excluir ausente na Evolution (404 conta como sucesso)", "DELETE", f"/api/numeros/{ide}", esperado=200)
        passo("excluir de novo (já excluído)", "DELETE", f"/api/numeros/{ide}", esperado=404)
        passo("excluir com a instância na Evolution", "DELETE", f"/api/numeros/{ida}", esperado=200)
        passo("excluir sem token", "DELETE", f"/api/numeros/{idb}", esperado=401, token=None)
        passo("listar (final)", "GET", "/api/numeros", esperado=200)

        # CA02.17: o corpo é lido antes do token (json_invalid antes do 401/403); só application/json e +json valem
        # como JSON (senão model_attributes_type, depois do token); campo inválido sem token dá 401.
        # O teto de 1 MiB (413) é desvio consciente do Java (o Python não limita) e não entra aqui.
        ok_corpo = {"instancia": inst("ca17"), "apelido": "C"}
        sinal = "/api/numeros/" + str(idb)
        for rotulo, tk in (("sem token", None), ("token lixo", "lixo"), ("com o dono", True)):
            passo(f"CA02.17 POST JSON inválido {rotulo}", "POST", "/api/numeros", bruto=b"{nao json", esperado=422, token=tk)
            passo(f"CA02.17 PATCH JSON inválido {rotulo}", "PATCH", sinal, bruto=b"{", esperado=422, token=tk)
        for rotulo, tipo in (("text/plain", "text/plain"), ("sem Content-Type", ""), ("application/vnd.api+json", "application/vnd.api+json")):
            for quem, tk, esp in (("com o dono", True, 422 if rotulo != "application/vnd.api+json" else None), ("sem token", None, 401)):
                passo(f"CA02.17 POST corpo válido {rotulo} {quem}", "POST", "/api/numeros", bruto=json.dumps(ok_corpo).encode(),
                      esperado=esp, token=tk, tipo=tipo)
                passo(f"CA02.17 PATCH corpo válido {rotulo} {quem}", "PATCH", sinal, bruto=b'{"apelido":"Z"}',
                      esperado=esp, token=tk, tipo=tipo)
        # FormContentFilter do Spring: PATCH form-urlencoded com o dono deve dar 422 model_attributes_type (o corpo vira bytes)
        passo("CA02.17 PATCH form-urlencoded com JSON com o dono", "PATCH", sinal, bruto=b'{"apelido":"Z"}', esperado=422,
              tipo="application/x-www-form-urlencoded")
        passo("CA02.17 PATCH form-urlencoded apelido=Z com o dono", "PATCH", sinal, bruto=b"apelido=Z", esperado=422,
              tipo="application/x-www-form-urlencoded")
        passo("CA02.17 POST campo inválido sem token", "POST", "/api/numeros", {"instancia": "Maiuscula", "apelido": "x"}, 401, token=None)
        passo("CA02.17 PATCH campo inválido sem token", "PATCH", sinal, {"apelido": 123}, 401, token=None)
        passo("CA02.17 POST campo inválido com o dono", "POST", "/api/numeros", {"instancia": "Maiuscula", "apelido": "x"}, 422)
        passo("listar (depois do CA02.17)", "GET", "/api/numeros", esperado=200)

    def dump(self) -> dict:
        """Estado final do banco, sem o que o relógio gera."""
        time.sleep(0.8)  # a auditoria é gravada depois da resposta
        c = sqlite3.connect(self.db, timeout=15)
        try:
            ts = lambda v: None if v is None else "<ts>"
            numeros = [list(r[:6]) + [ts(r[6])] + list(r[7:]) for r in c.execute(
                "SELECT id, instancia, apelido, telefone, bot_lid, status, status_em, principal, destino_padrao_tipo, "
                "destino_padrao_id, destino_padrao_modulo, ativo FROM numero ORDER BY id")]
            config = [list(r) for r in c.execute(
                "SELECT numero_id, modo, agente_id, limite_diario_usd, agrupamento_s, papel FROM atendimento_config ORDER BY numero_id")]
            conversas = [list(r) for r in c.execute("SELECT numero_id, jid FROM conversa ORDER BY id")]
            auditoria = [list(r) for r in c.execute(
                "SELECT usuario_id, login, metodo, rota, alvo, status FROM painel_auditoria ORDER BY id")]
        finally:
            c.close()
        return {"numero": numeros, "atendimento_config": config, "conversa": conversas, "painel_auditoria": auditoria}


# --- orquestração ---

def rodar_lado(lado: str, perfil: str, base: Path, jar: Path | None, token: str) -> tuple[Lado, dict]:
    db = base.with_name(f"{base.stem}-{perfil.lower()}-{lado}.db")
    apagar_banco(db)
    # O Python migra e cria o principal; derruba e semeia com o servidor parado
    p, _ = subir("python", perfil, db, jar, db.with_suffix(".migracao.log"), token)
    parar(p)
    # O Windows demora a soltar o -shm do processo morto: tenta de novo em vez de falhar
    for tentativa in range(10):
        time.sleep(1)
        try:
            semear(db)
            break
        except sqlite3.OperationalError:
            if tentativa == 9:
                raise

    p, porta = subir(lado, perfil, db, jar, db.with_suffix(".log"), token)
    try:
        # O Python reenvia o webhook do principal na subida (sincronizar_todos); isso não é parte da sequência
        limite = time.time() + 5
        while lado != "java" and time.time() < limite:
            if any(x.get("rota") == "webhook" for x in controle("GET", "pedidos")):
                break
            time.sleep(0.2)
        controle("POST", "reset")
        l = Lado(lado, perfil, porta, db, token)
        l.sequencia()
        return l, l.dump()
    finally:
        parar(p)


DETALHES = False


def comparar(a: Lado, da: dict, b: Lado, db_: dict) -> int:
    dif = 0
    if [x["nome"] for x in a.passos] != [x["nome"] for x in b.passos]:
        print("DIFERENTE: as sequências não têm os mesmos passos")
        return 1
    for x, y in zip(a.passos, b.passos):
        partes = [k for k in ("status", "corpo", "pedidos") if x[k] != y[k]]
        desvio = [l.nome for l, p in ((a, x), (b, y)) if p["esperado"] is not None and p["status"] != p["esperado"]]
        marca = "ok" if not partes else "DIFERENTE(" + ",".join(partes) + ")"
        print(f"  {marca:<10} {x['status']:>3} {x['nome']}" + ("" if not desvio else f"   !! ESPERADO {x['esperado']} ({'/'.join(desvio)})"))
        if DETALHES:
            print(f"      status={x['status']} corpo={json.dumps(x['corpo'], ensure_ascii=False)[:400]}")
            if x["pedidos"]:
                print(f"      pedidos={json.dumps(x['pedidos'], ensure_ascii=False)[:600]}")
        if partes:
            dif += len(partes)
            for k in partes:
                print(f"      {a.nome}.{k}: {json.dumps(x[k], ensure_ascii=False)[:600]}")
                print(f"      {b.nome}.{k}: {json.dumps(y[k], ensure_ascii=False)[:600]}")
    for k in da:
        if da[k] != db_[k]:
            dif += 1
            print(f"  DIFERENTE banco.{k}\n      {a.nome}: {da[k]}\n      {b.nome}: {db_[k]}")
        else:
            print(f"  ok         banco.{k} ({len(da[k])} linhas)")
    return dif


def checar_banco(db: Path):
    r = str(db.resolve()).lower()
    if db.name.lower().startswith("memoria.db") or any(r.startswith(str(x).lower()) for x in (REPO_JAVA.resolve(), REPO_PYTHON)):
        sys.exit("O banco precisa ser um arquivo novo FORA dos dois repos (nunca memoria.db).")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("db")
    ap.add_argument("acao", choices=["comparar"])
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true", help="imprime status, corpo e pedidos de cada passo")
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
    agora = int(time.time())
    token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, SEGREDO_JWT, algorithm="HS256")
    falsa = evolution_falsa.iniciar(PORTA_FALSA)
    atexit.register(falsa.server_close)
    total = 0
    for perfil in ("PESSOAL", "ATENDIMENTO"):
        print(f"=== {perfil} ===")
        a, da = rodar_lado("python", perfil, base, jar, token)
        b, db_ = rodar_lado("python" if args.so_python else "java", perfil, base.with_name(base.stem + "-b.db"), jar, token)
        b.nome = "python2" if args.so_python else "java"
        total += comparar(a, da, b, db_)
    falsa.shutdown()
    print("TOTAL DIFERENÇAS:", total)


if __name__ == "__main__":
    main()
