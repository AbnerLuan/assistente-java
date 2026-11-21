"""Paridade Python x Java das conversas, custos e admins (spec 06): as 17 rotas de /api/conversas, GET /api/custos e /api/admins.

Uso: paridade_conversas.py <db> comparar [--so-python] [--jar caminho.jar] [--detalhes] [--perfil PESSOAL|ATENDIMENTO]

<db> é um caminho de arquivo numa pasta FORA dos dois repos (ex.: C:\\Temp\\paridade\\conversas.db): o script deriva dele um
banco novo por perfil e lado, migrado pelo Python. Nunca aponte para memoria.db. Portas reservadas: 18500 a 18599 (Python
18510, Java 18520, Evolution falsa 18550, só para a subida dos dois lados: nenhuma rota do recorte chama a Evolution, a
Anthropic nem a Central). Tudo sintético e no loopback.

Para cada perfil roda a MESMA sequência no Python e no Java, cada um no seu banco (mesmo conteúdo inicial semeado pelo SQLite),
e compara status, corpo JSON e estado final do banco (conversa, fato, perfil, admin, mensagem, painel_auditoria). Nas respostas
com números reais (custos e limite) compara também o TEXTO CRU do corpo (o repr de float do Python, D7).

Normalizações (só o que é legitimamente diferente): horários gerados na hora (criada_em, criado_em, atualizado_em,
resumo_atualizado_em, quando começam pela data de hoje) viram "<ts>"; a ordem das chaves do JSON é ignorada na comparação do
corpo (e conferida no texto cru dos passos que o comparam). O relógio não é compartilhado entre os processos: os dias de custo
usam a data de hoje dos dois lados.
"""
import argparse, atexit, http.client, json, os, re, socket, sqlite3, subprocess, sys, tempfile, time
from datetime import date, timedelta
from pathlib import Path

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
PORTA_PYTHON, PORTA_JAVA, PORTA_ANTHROPIC, PORTA_EVOLUTION = 18510, 18520, 18530, 18550
PORTAS_RESERVADAS = range(18500, 18600)
SEGREDO_JWT = "smoke-jwt-secret-0123456789abcdef0123456789abcdef"
SENHA_DONO = "senha-sintetica"
PROCESSOS: list[subprocess.Popen] = []
DONO = object()
DETALHES = False
HOJE = date.today()
TS = re.compile(r'"(criada_em|criado_em|atualizado_em|resumo_atualizado_em)":"' + HOJE.isoformat() + r'[^"]*"')
CHAVES_TS = ("criada_em", "criado_em", "atualizado_em", "resumo_atualizado_em")

MEU_NUMERO = "5500000000001"
MEU_JID = MEU_NUMERO + "@s.whatsapp.net"
JID_A, JID_B, JID_C, JID_D = (f"551190000000{i}@s.whatsapp.net" for i in range(1, 5))
GRUPO_A = "120363000000000001@g.us"
CARIMBO = "[segunda-feira, 02/10/2026 10:00]"
B = "\\"
BLOCOS_IMAGEM = '[{"type": "image", "source": {"type": "base64"}}, {"type": "text", "text": "foto"}]'
INT_MAX = 2**63 - 1


# --- processos ---

def ambiente(perfil: str, db: Path) -> dict:
    base = {k: os.environ[k] for k in ("PATH", "SYSTEMROOT", "TEMP", "TMP", "COMSPEC", "PATHEXT", "JAVA_HOME") if k in os.environ}
    casa = str(db.parent / "casa-sintetica")
    Path(casa).mkdir(exist_ok=True)
    base.update({"USERPROFILE": casa, "HOME": casa, "APPDATA": casa, "LOCALAPPDATA": casa})
    return {**base, "ASSISTENTE_PY_RAIZ": RAIZ_PYTHON, "PERFIL": perfil, "MEMORIA_DB": str(db), "JWT_SECRET": SEGREDO_JWT, "ADMIN_PASSWORD": SENHA_DONO,
            "MEU_NUMERO": MEU_NUMERO, "EVOLUTION_URL": f"http://127.0.0.1:{PORTA_EVOLUTION}",
            "EVOLUTION_KEY": evolution_falsa.CHAVE, "EVOLUTION_INSTANCE": "teste" if perfil == "PESSOAL" else "atend-teste",
            "WEBHOOK_SECRET": "webhook-secret-sintetico-0123456789abcdef0123456789", "BOT_URL_INTERNA": "http://bot.invalid",
            "ANTHROPIC_API_KEY": "chave-anthropic-falsa-0123456789", "ANTHROPIC_BASE_URL": f"http://127.0.0.1:{PORTA_ANTHROPIC}",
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


def subir(lado: str, perfil: str, db: Path, jar: Path | None, log: Path):
    java = lado == "java"
    porta = PORTA_JAVA if java or lado == "python2" else PORTA_PYTHON
    env = ambiente(perfil, db)
    if java:
        cmd = ["java", "-jar", str(jar), f"--server.port={porta}", f"--assistente.anthropic.url=http://127.0.0.1:{PORTA_ANTHROPIC}"]
    else:
        cmd = [sys.executable, str(AQUI / "subir_python.py")]
        env["PARIDADE_PORTA"] = str(porta)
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


def dia(atras: int) -> str:
    return (HOJE - timedelta(days=atras)).isoformat()


def criar_banco(perfil: str, db: Path):
    """O Python migra o banco (e cria o principal); derruba e libera o arquivo. Depois entra o conteúdo inicial sintético."""
    apagar_banco(db)
    p, _ = subir("python", perfil, db, None, db.with_suffix(".migracao.log"))
    parar(p)
    time.sleep(2)
    con = None
    for _ in range(10):
        try:
            con = sqlite3.connect(db, timeout=15)
            break
        except sqlite3.OperationalError:
            time.sleep(1)
    pessoal = perfil == "PESSOAL"
    try:
        con.execute("PRAGMA foreign_keys = ON")
        # Usuários do painel (a sessão é um token assinado com o segredo sintético)
        grades = {1: ("leitor", {"conversas": "ver"}), 2: ("editor", {"conversas": "editar", "custos": "ver", "admins_whatsapp": "editar"}),
                  3: ("nada", {})}
        for uid, (login, grade) in grades.items():
            con.execute("INSERT INTO painel_usuario (id, login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, "
                        "atualizado_em) VALUES (?, ?, ?, 'x', 1, 1, 0, '2026-10-01T00:00:00', '2026-10-01T00:00:00')", (uid, login, login))
            for funcao, nivel in grade.items():
                if not pessoal and funcao in ("custos", "admins_whatsapp"):
                    continue
                con.execute("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?, ?, ?)", (uid, funcao, nivel))
        pref = "" if pessoal else "atend-"
        con.execute("INSERT INTO numero (instancia, apelido, status, ativo, criado_em) VALUES (?, 'Segundo', 'conectado', 1, "
                    "'2026-10-01T00:00:00')", (pref + "segundo",))
        semear(con, pessoal)
        con.commit()
    finally:
        con.close()


def semear(con, pessoal: bool):
    """Agentes e serviços (ativos e inativos), conversas (pendente, autorizada, grupo, outro número), mensagens, uso, fatos, perfil."""
    agora = "2026-10-01T00:00:00"
    for id_, nome, ativo in ((101, "Agente Ativo", 1), (102, "Agente Inativo", 0)):
        con.execute("INSERT INTO agente (id, nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) "
                    "VALUES (?, ?, 'p', 'claude-sonnet-5', '[]', ?, ?, ?)", (id_, nome, ativo, agora, agora))
    for id_, nome, ativo in ((201, "Servico Ativo", 1), (202, "Servico Inativo", 0)):
        con.execute("INSERT INTO servico (id, nome, webhook_url, headers_json, ativo, criado_em) VALUES (?, ?, "
                    "'https://servico.exemplo.test/x', '{}', ?, ?)", (id_, nome, ativo, agora))
    destino = ("AGENTE", 101, None) if pessoal else ("MODULO", None, "atendimento")

    def conversa(id_, numero, jid, aut, ultima, apelido=None, dest=destino, **extra):
        tipo = "grupo" if jid.endswith("@g.us") else "individual"
        con.execute("INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, "
                    "responder_sempre, criada_em, ultima_mensagem_em, limite_diario_usd, resumo, resumo_atualizado_em, resumo_versao) "
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '2026-10-01T00:00:00', ?, ?, ?, ?, ?)",
                    (id_, numero, jid, apelido, tipo, *dest, aut, extra.get("rs", 0), ultima, extra.get("limite"),
                     extra.get("resumo"), extra.get("resumo_em"), extra.get("versao", 0)))

    conversa(101, 1, JID_A, 1, "2026-10-12T09:00:00", "Ana", rs=1, limite=2.5, resumo="resumo secreto de A",
             resumo_em="2026-10-01T08:00:00", versao=3)
    conversa(102, 1, JID_B, 0, None, "Zé", dest=(None, None, None))
    conversa(103, 1, GRUPO_A, 1, "2026-10-12T10:00:00", "Grupo A")
    conversa(104, 1, JID_C, 1, None, dest=("SERVICO", 201, None) if pessoal else destino)
    conversa(105, 2, JID_A, 1, "2026-10-11T10:00:00", "Ana no segundo")
    conversa(106, 1, JID_D, 1, "2026-10-12T08:00:00", "Descartável")
    conversa(108, 1, "5511900000008@s.whatsapp.net", 0, None, "Pendente", dest=(None, None, None))
    if pessoal:
        meu = 1  # o bootstrap do Python já criou a conversa de MEU_NUMERO no principal
    else:
        meu = 107
        conversa(meu, 1, MEU_JID, 1, None, "Dono")
    # mensagens: carimbo, marcadores, escape, histórico migrado, grupo
    msgs = [
        (101, "user", CARIMBO + " oi", "2026-10-02T10:00:00"), (101, "assistant", "Resposta simples", "2026-10-02T10:00:05"),
        (101, "user", CARIMBO + " [imagem] um gato", "2026-10-02T10:01:00"), (101, "user", CARIMBO + " [áudio] me lembra", "2026-10-02T10:02:00"),
        (101, "user", CARIMBO + " [mídia]", None), (101, "user", CARIMBO + " " + B + "[áudio] x", "2026-10-02T10:03:00"),
        (101, "user", CARIMBO + " " + B + "oi", "2026-10-02T10:04:00"), (101, "user", "[x 02/10/2026 10:00]oi", "2026-10-02T10:05:00"),
        (101, "user", "[sexta-feira, ٠٢/١٠/٢٠٢٦ ١٠:٠٠] oi", "2026-10-02T10:06:00"), (101, "user", BLOCOS_IMAGEM, "2026-10-02T10:07:00"),
        (101, "assistant", BLOCOS_IMAGEM, "2026-10-02T10:08:00"), (101, "atendente", "[imagem] x", "2026-10-02T10:09:00"),
        (101, "atendente", B + "[imagem] x", "2026-10-02T10:10:00"), (101, "user", CARIMBO + " (…1234) Ana: oi", "2026-10-02T10:11:00"),
        (101, "assistant", "", "2026-10-02T10:12:00"), (101, "user", CARIMBO + " oi\n" + B + "[áudio] x\n" + B + "oi", "2026-10-02T10:13:00"),
        (103, "user", CARIMBO + " (…1234) Ana: oi\n  segunda\n  terceira", "2026-10-02T11:00:00"),
        (103, "user", CARIMBO + " (…????) Participante: [áudio] a\n  b", "2026-10-02T11:01:00"),
        (103, "assistant", "  Resposta.\n  Outra linha.", "2026-10-02T11:02:00"),
        (103, "user", CARIMBO + " (…1234) Bel: [imagem]", "2026-10-02T11:03:00"),
        (105, "user", "mensagem do mesmo jid em outro número", "2026-10-02T12:00:00"),
        (106, "user", CARIMBO + " da conversa descartável", "2026-10-02T13:00:00"),
    ]
    for conv, papel, conteudo, criado in msgs:
        con.execute("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?, ?)",
                    (conv, conv, papel, conteudo, criado))
    # histórico migrado: a conversa de MEU_NUMERO (no PESSOAL) lê blocos até o último id migrado
    migradas = [(meu, "assistant", BLOCOS_IMAGEM, None), (meu, "assistant", '[{"type":"text","text":"compacto"}]', None),
                (meu, "user", CARIMBO + " oi do histórico", None), (meu, "assistant", '[{"type": "text", "text": "ação"}]', "2026-08-30T09:00:00")]
    ultimo = 0
    for conv, papel, conteudo, criado in migradas:
        cur = con.execute("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, ?, ?, ?, ?)", (conv, MEU_JID, papel, conteudo, criado))
        ultimo = cur.lastrowid
    con.execute("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, ?, 'assistant', ?, '2026-09-02T09:00:00')",
                (meu, MEU_JID, BLOCOS_IMAGEM))
    con.execute("INSERT OR REPLACE INTO meta (chave, valor) VALUES ('migracao_v1', '2026-09-01T10:00:00')")
    con.execute("INSERT OR REPLACE INTO meta (chave, valor) VALUES ('migracao_v1_ultimo_id', ?)", (str(ultimo),))
    con.execute("CREATE TABLE IF NOT EXISTS historico_migrado (remetente TEXT PRIMARY KEY, mensagens TEXT NOT NULL, novas INTEGER NOT NULL DEFAULT 0)")
    con.execute("INSERT OR REPLACE INTO historico_migrado (remetente, mensagens, novas) VALUES (?, ?, 0)",
                (MEU_NUMERO, '[{"role": "assistant", "content": "a"}, {"role": "user", "content": "b"}, {"role": "assistant", "content": "c"}]'))
    # fatos, perfil
    for conv, texto, origem in ((101, "fato de A", "manual"), (101, "segundo fato de A", "auto"), (103, "fato do grupo", "manual"),
                                (105, "fato de A em outro número", "manual"), (106, "fato descartável", "manual")):
        con.execute("INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, ?, "
                    "'2026-10-01T08:00:00')", (conv, conv, texto, origem))
    for conv, texto in ((101, "# Perfil de A\nlinha"), (106, "perfil descartável")):
        con.execute("INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, "
                    "'2026-10-01T08:00:00')", (conv, conv, texto))
    # uso: hoje, 6 e 7 dias atrás, mês passado, conversa apagada (999), sem agente, valores com repr de float diferente
    primeiro_do_mes = HOJE.replace(day=1)
    mes_passado = (primeiro_do_mes - timedelta(days=1)).replace(day=15).isoformat()
    usos = [("jid", 101, 101, "claude-sonnet-5", 0.0005, dia(0) + "T09:00:00", (10, 5, 3, 2, 1)),
            (JID_A, 101, 101, "claude-sonnet-5", 0.00001, dia(0) + "T10:00:00", (1, 1, 1, 1, 0)),
            (JID_A, 101, 101, "claude-opus-5", 2.0, dia(1) + "T10:00:00", (100, 50, 0, 0, 2)),
            (JID_A, 101, None, "claude-haiku-4-5", 0.1, dia(6) + "T09:00:00", (7, 7, 0, 0, 0)),
            (JID_A, 101, 102, "claude-haiku-4-5", 0.2, dia(6) + "T09:30:00", (7, 7, 0, 0, 0)),
            (JID_A, 101, 101, "claude-sonnet-5", 1e-9, dia(7) + "T09:00:00", (1, 0, 0, 0, 0)),
            (GRUPO_A, 103, 101, "claude-sonnet-5", 0.1, dia(2) + "T09:00:00", (3, 3, 0, 0, 0)),
            (GRUPO_A, 103, 101, "claude-sonnet-5", 0.2, dia(2) + "T09:30:00", (3, 3, 0, 0, 0)),
            (JID_A, 105, 101, "claude-sonnet-5", 100.0, dia(0) + "T11:00:00", (9, 9, 0, 0, 0)),
            (JID_D, 106, 101, "claude-sonnet-5", 0.3, dia(0) + "T12:00:00", (4, 4, 0, 0, 0)),
            (JID_B, 999, None, "claude-haiku-4-5", 3.0, dia(0) + "T13:00:00", (2, 2, 0, 0, 0)),
            (JID_B, None, None, "claude-haiku-4-5", 0.5, dia(3) + "T13:00:00", (2, 2, 0, 0, 0)),
            (JID_A, 101, 101, "claude-sonnet-5", 4.0, mes_passado + "T09:00:00", (5, 5, 0, 0, 0)),
            (JID_C, 104, 101, "claude-sonnet-5", 7.5, dia(40) + "T09:00:00", (5, 5, 0, 0, 0))]
    for jid, conv, ag, modelo, custo, criado, (e, s, cl, cg, b) in usos:
        con.execute("INSERT INTO uso (jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, tokens_saida, "
                    "buscas_web, custo_usd, criado_em, conversa_id) VALUES (?, ?, ?, 'resposta', ?, ?, ?, ?, ?, ?, ?, ?)",
                    (JID_A if jid == "jid" else jid, ag, modelo, e, cl, cg, s, b, custo, criado, conv))
    con.execute("INSERT OR IGNORE INTO admin (jid, criado_em) VALUES (?, '2026-10-01T09:00:00')", ("5511900000010@s.whatsapp.net",))
    con.execute("INSERT OR IGNORE INTO admin (jid, criado_em) VALUES (?, '2026-10-02T09:00:00')", ("5511900000011@s.whatsapp.net",))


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
        status = r.status
    finally:
        con.close()
    cru = texto.decode("utf-8", errors="replace")
    try:
        return status, json.loads(texto), cru
    except ValueError:
        return status, cru, cru


def normalizar(o):
    if isinstance(o, list):
        return [normalizar(x) for x in o]
    if isinstance(o, dict):
        return {k: ("<ts>" if k in CHAVES_TS and isinstance(v, str) and v.startswith(HOJE.isoformat()) else normalizar(v)) for k, v in o.items()}
    return o


# --- a sequência ---

class Lado:
    def __init__(self, nome: str, perfil: str, porta: int, db: Path):
        self.nome, self.perfil, self.porta, self.db = nome, perfil, porta, db
        self.passos: list[dict] = []
        self.dono = token_do_dono()
        self.pessoal = perfil == "PESSOAL"
        self.meu = 1 if self.pessoal else 107

    def p(self, nome, metodo, caminho, corpo=None, token=DONO, bruto=None, tipo="application/json", esperado=None, cru=False):
        tk = self.dono if token is DONO else token
        status, resp, texto = pedir(self.porta, metodo, caminho, corpo, tk, bruto, tipo)
        passo = {"nome": nome, "status": status, "corpo": normalizar(resp), "esperado": esperado}
        if cru:
            passo["cru"] = TS.sub(lambda m: f'"{m.group(1)}":"<ts>"', texto)
        self.passos.append(passo)
        return resp

    def sql(self, texto, params=()):
        c = sqlite3.connect(self.db, timeout=15)
        try:
            c.execute(texto, params)
            c.commit()
        finally:
            c.close()

    def destino(self, tipo_pessoal="AGENTE", id_pessoal=101) -> dict:
        """O corpo do destino válido do perfil (POST /api/conversas: destino_*)."""
        return ({"destino_tipo": tipo_pessoal, "destino_id": id_pessoal} if self.pessoal
                else {"destino_tipo": "MODULO", "destino_modulo": "atendimento"})

    def fluxo(self):
        leitor, editor, nada = token_de_usuario(1), token_de_usuario(2), token_de_usuario(3)
        self.lista()
        self.detalhe()
        self.cadastro()
        self.edicao()
        self.mudar_destino()
        self.limpar()
        self.mensagens()
        self.fatos()
        self.perfil_e_resumo()
        self.custos()
        self.admins()
        self.apagar()
        self.acesso(leitor, editor, nada)

    # --- lista e detalhe ---
    def lista(self):
        p = self.p
        p("lista", "GET", "/api/conversas", esperado=200, cru=True)
        p("lista autorizada=true", "GET", "/api/conversas?autorizada=true", esperado=200)
        p("lista autorizada=false", "GET", "/api/conversas?autorizada=false", esperado=200)
        p("lista numero_id=1", "GET", "/api/conversas?numero_id=1", esperado=200)
        p("lista numero_id=2", "GET", "/api/conversas?numero_id=2", esperado=200)
        p("lista numero_id=1&autorizada=true", "GET", "/api/conversas?numero_id=1&autorizada=true", esperado=200)
        p("lista numero_id inexistente", "GET", "/api/conversas?numero_id=987654", esperado=200)
        for v in ("TRUE", "yes", "on", "t", "y", "1", "FALSE", "no", "off", "f", "n", "0"):
            p(f"lista autorizada={v}", "GET", f"/api/conversas?autorizada={v}", esperado=200)
        for q in ("numero_id=0", "numero_id=1.5", "numero_id=1e2", "numero_id=", "numero_id=abc", f"numero_id={2**63}", "autorizada=talvez",
                  "autorizada=talvez&numero_id=0", "numero_id=-1"):
            p(f"lista 422 {q}", "GET", f"/api/conversas?{q}", esperado=422)

    def detalhe(self):
        p = self.p
        for c in (101, 102, 103, 104, 105, 106, 108, self.meu):
            p(f"detalhe {c}", "GET", f"/api/conversas/{c}", esperado=200, cru=True)
        p("detalhe 404", "GET", "/api/conversas/987654", esperado=404)
        p("detalhe com os dígitos do telefone (404)", "GET", "/api/conversas/5500000000001", esperado=404)
        p("detalhe maior id", "GET", f"/api/conversas/{INT_MAX}", esperado=404)
        for id_ in ("0", "-1", str(2**63), "abc", "1.5", "1e2", "status%40broadcast"):
            p(f"detalhe 422 id {id_}", "GET", f"/api/conversas/{id_}", esperado=422)

    # --- cadastro ---
    def cadastro(self):
        p = self.p
        d = self.destino()
        r = p("cadastro novo", "POST", "/api/conversas", {"jid": "5511900000020", **d}, esperado=201)
        p("cadastro existente (200)", "POST", "/api/conversas", {"jid": "5511900000020@s.whatsapp.net", **d, "responder_sempre": True}, esperado=200)
        p("cadastro com espaços e NBSP", "POST", "/api/conversas", {"jid": " 5511900000021\u3000", **d}, esperado=201)
        p("cadastro grupo", "POST", "/api/conversas", {"jid": "120363000000000020@g.us", **d}, esperado=201)
        p("cadastro grupo antigo", "POST", "/api/conversas", {"jid": "5511-123456@g.us", **d}, esperado=201)
        p("cadastro no número 2", "POST", "/api/conversas", {"jid": "5511900000020", "numero_id": 2, **d}, esperado=201)
        p("cadastro pendente vira autorizada", "POST", "/api/conversas", {"jid": JID_B, **d}, esperado=200)
        p("cadastro mantém apelido antigo", "POST", "/api/conversas", {"jid": JID_B, **d, "apelido": None}, esperado=200)
        p("cadastro troca apelido", "POST", "/api/conversas", {"jid": JID_B, **d, "apelido": "  Zé\nNovo [x]: y "}, esperado=200)
        p("cadastro grava autorizada=false", "POST", "/api/conversas", {"jid": JID_B, **d, "autorizada": False}, esperado=200)
        p("cadastro booleanos lax", "POST", "/api/conversas", {"jid": "5511900000022", **d, "autorizada": "yes", "responder_sempre": 1}, esperado=201)
        p("cadastro extras ignorados", "POST", "/api/conversas", {"jid": "5511900000023", **d, "extra": 5, "id": 999}, esperado=201)
        apelidos = (("fullwidth", "Ａｎａ"), ("80 chars", "a" * 80), ("controle", "ab"), ("só lixo", "[]():"), ("vazio", ""),
                    ("emoji", "😀" * 61), ("invisível", "​"))
        for i, (rotulo, apelido) in enumerate(apelidos):
            p(f"cadastro apelido {rotulo}", "POST", "/api/conversas", {"jid": f"55119000003{i}", **d, "apelido": apelido}, esperado=201)
        for jid in ("", "   ", "abc", "@s.whatsapp.net", "status@broadcast", "123@lid", "５５２１", "+5511900000001", "5511 900000001", "5511-123@G.US"):
            p(f"cadastro 422 jid [{jid}]", "POST", "/api/conversas", {"jid": jid, **d}, esperado=422)
        p("cadastro numero_id inexistente", "POST", "/api/conversas", {"jid": "5511900000040", "numero_id": 987654, **d}, esperado=422)
        p("cadastro ordem jid>número>destino", "POST", "/api/conversas", {"jid": "lixo", "numero_id": 987654, "destino_tipo": "XPTO"}, esperado=422)
        p("cadastro número>destino", "POST", "/api/conversas", {"jid": JID_A, "numero_id": 987654, "destino_tipo": "XPTO"}, esperado=422)
        self.sql("UPDATE numero SET principal = 0")
        p("cadastro sem principal (409)", "POST", "/api/conversas", {"jid": "5511900000041", **d}, esperado=409)
        p("cadastro sem principal e destino ruim (409)", "POST", "/api/conversas", {"jid": "5511900000041", "destino_tipo": "XPTO"}, esperado=409)
        p("cadastro com numero_id sem principal", "POST", "/api/conversas", {"jid": "5511900000041", "numero_id": 2, **d}, esperado=201)
        self.sql("UPDATE numero SET principal = 1 WHERE id = 1")
        # destino
        for rotulo, corpo in (("tipo desconhecido", {"destino_tipo": "XPTO", "destino_id": 1}), ("tipo minúsculo", {"destino_tipo": "agente", "destino_id": 1}),
                              ("tipo vazio", {"destino_tipo": ""}), ("MODULO", {"destino_tipo": "MODULO", "destino_modulo": "atendimento"}),
                              ("MODULO com id", {"destino_tipo": "MODULO", "destino_id": 1, "destino_modulo": "atendimento"}),
                              ("MODULO desconhecido", {"destino_tipo": "MODULO", "destino_modulo": "xpto"}),
                              ("MODULO sem módulo", {"destino_tipo": "MODULO"}),
                              ("AGENTE com módulo", {"destino_tipo": "AGENTE", "destino_id": 101, "destino_modulo": "atendimento"}),
                              ("AGENTE sem id", {"destino_tipo": "AGENTE"}), ("SERVICO sem id", {"destino_tipo": "SERVICO", "destino_id": None}),
                              ("AGENTE inexistente", {"destino_tipo": "AGENTE", "destino_id": 9999}),
                              ("SERVICO inexistente", {"destino_tipo": "SERVICO", "destino_id": 9999}),
                              ("AGENTE inativo", {"destino_tipo": "AGENTE", "destino_id": 102}),
                              ("SERVICO inativo", {"destino_tipo": "SERVICO", "destino_id": 202}),
                              ("SERVICO com id de agente inativo", {"destino_tipo": "SERVICO", "destino_id": 102})):
            p(f"cadastro destino {rotulo}", "POST", "/api/conversas", {"jid": "5511900000050", **corpo})
        p("cadastro pendente com destino inativo", "POST", "/api/conversas", {"jid": JID_B, "destino_tipo": "AGENTE", "destino_id": 102, "apelido": "Outro"})
        # corpo
        for rotulo, corpo in (("vazio", {}), ("tipos errados", {"jid": 5, "destino_tipo": 7, "destino_id": 0, "numero_id": 0}),
                              ("autorizada null", {"jid": JID_A, **d, "autorizada": None}), ("autorizada talvez", {"jid": JID_A, **d, "autorizada": "talvez"}),
                              ("apelido número", {"jid": JID_A, **d, "apelido": 5}), ("destino_id texto", {"jid": JID_A, "destino_tipo": "AGENTE", "destino_id": "x"}),
                              ("destino_id 1.5", {"jid": JID_A, "destino_tipo": "AGENTE", "destino_id": 1.5}),
                              ("destino_id enorme", {"jid": JID_A, "destino_tipo": "AGENTE", "destino_id": 2**63}), ("lista", [1])):
            p(f"cadastro 422 corpo {rotulo}", "POST", "/api/conversas", corpo, esperado=422)
        p("cadastro JSON inválido", "POST", "/api/conversas", bruto=b"{", esperado=422)
        p("cadastro UTF-8 inválido", "POST", "/api/conversas", bruto=b'{"jid": "a\xffb"}', esperado=400)
        p("cadastro text/plain", "POST", "/api/conversas", bruto=json.dumps({"jid": JID_A, **d}).encode(), tipo="text/plain", esperado=422)
        p("cadastro sem token", "POST", "/api/conversas", {"jid": JID_A, **d}, token=None, esperado=401)
        p("lista depois do cadastro", "GET", "/api/conversas", esperado=200)

    # --- edição ---
    def edicao(self):
        p = self.p
        c = "/api/conversas/101"
        p("edição {}", "PUT", c, {}, esperado=200)
        p("edição apelido", "PUT", c, {"apelido": "  [Ana]: Maria\n "}, esperado=200)
        p("edição apelido null", "PUT", c, {"apelido": None}, esperado=200)
        p("edição apelido vazio", "PUT", c, {"apelido": ""}, esperado=200)
        p("edição apelido lixo", "PUT", c, {"apelido": "[]():"}, esperado=200)
        p("edição apelido 90", "PUT", c, {"apelido": "x" * 90}, esperado=200)
        p("edição autorizada/responder", "PUT", c, {"autorizada": False, "responder_sempre": False}, esperado=200)
        p("edição lax", "PUT", c, {"autorizada": "yes", "responder_sempre": 1}, esperado=200)
        p("edição extras", "PUT", c, {"jid": "x", "destino_tipo": "SERVICO", "numero_id": 99, "outro": 1}, esperado=200)
        for campo in ("autorizada", "responder_sempre"):
            p(f"edição {campo} null", "PUT", c, {campo: None}, esperado=422)
        p("edição bool texto errado + lista", "PUT", c, {"autorizada": "talvez", "responder_sempre": []}, esperado=422)
        p("edição autorizar sem destino (409)", "PUT", "/api/conversas/108", {"autorizada": True, "apelido": "Outro"}, esperado=409)
        p("edição desautorizar sem destino", "PUT", "/api/conversas/108", {"autorizada": False, "apelido": "Ana2"}, esperado=200)
        # limite: valores aceitos (texto cru do repr) e recusados
        self.sql("UPDATE conversa SET limite_avisado_em = '2026-10-01' WHERE id = 101")
        for v in ("0", "0.0", "0.5", "2", "1e-9", "1e300", "2.5", "0.00001", "0.0005", "100", "123456789012345678901234567890", "-0.0", "0.1", "1e16",
                  "1234567890123456.0", "5e-324", "1.7976931348623157e308"):
            p(f"limite {v}", "PUT", c, bruto=f'{{"limite_diario_usd": {v}}}'.encode(), esperado=200, cru=True)
        p("limite lista", "GET", "/api/conversas", esperado=200, cru=True)
        p("limite null", "PUT", c, {"limite_diario_usd": None}, esperado=200, cru=True)
        self.sql("UPDATE conversa SET limite_diario_usd = 3, limite_avisado_em = '2026-10-01' WHERE id = 101")
        for v in ("-1", "-0.0001", '"1.5"', '"abc"', "true", "false", "[]", "{}", "[1]", "NaN", "Infinity", "-Infinity", "1e400", "-1e400", "null1"):
            p(f"limite recusado {v}", "PUT", c, bruto=f'{{"limite_diario_usd": {v}}}'.encode(), esperado=422)
        # avisado_em: o mesmo valor não zera, outro valor zera
        self.sql("UPDATE conversa SET limite_diario_usd = 2.0, limite_avisado_em = '2026-10-01' WHERE id = 101")
        p("limite mesmo valor (2 contra 2.0)", "PUT", c, {"limite_diario_usd": 2}, esperado=200)
        p("limite outro valor", "PUT", c, {"limite_diario_usd": 3}, esperado=200)
        self.sql("UPDATE conversa SET limite_diario_usd = NULL, limite_avisado_em = '2026-10-01' WHERE id = 101")
        p("limite null para null", "PUT", c, {"limite_diario_usd": None}, esperado=200)
        p("limite de ilimitado para zero", "PUT", c, {"limite_diario_usd": 0}, esperado=200)
        for rotulo, bruto in (("não é json", b"nao \xc3\xa9 json"), ("lista", b"[1]"), ("null", b"null"), ("número", b"1"), ("texto", b'"x"'), ("true", b"true")):
            p(f"edição corpo {rotulo}", "PUT", c, bruto=bruto, esperado=422)
        p("edição 404", "PUT", "/api/conversas/987654", {"limite_diario_usd": 1}, esperado=404)
        p("edição 404 corpo {}", "PUT", "/api/conversas/987654", {}, esperado=404)
        p("edição 404 antes do 409", "PUT", "/api/conversas/987654", {"autorizada": True}, esperado=404)
        p("edição 422 do corpo antes do 404", "PUT", "/api/conversas/987654", {"autorizada": None}, esperado=422)
        p("edição id 0 e corpo ruim", "PUT", "/api/conversas/0", {"autorizada": None}, esperado=422)
        p("edição id enorme", "PUT", f"/api/conversas/{2**63}", {}, esperado=422)
        p("edição sem token", "PUT", c, {"apelido": "x"}, token=None, esperado=401)
        p("edição detalhe final", "GET", c, esperado=200, cru=True)

    # --- destino ---
    def mudar_destino(self):
        p = self.p
        for rotulo, corpo in (("novo", {"tipo": "SERVICO", "id": 201} if self.pessoal else {"tipo": "MODULO", "modulo": "atendimento"}),
                              ("pendente", None), ("tipo desconhecido", {"tipo": "XPTO", "id": 1}), ("MODULO", {"tipo": "MODULO", "modulo": "atendimento"}),
                              ("MODULO com id", {"tipo": "MODULO", "id": 3, "modulo": "atendimento"}), ("MODULO xpto", {"tipo": "MODULO", "modulo": "xpto"}),
                              ("AGENTE com módulo", {"tipo": "AGENTE", "id": 101, "modulo": "x"}), ("AGENTE sem id", {"tipo": "AGENTE"}),
                              ("SERVICO inexistente", {"tipo": "SERVICO", "id": 999}), ("AGENTE inativo", {"tipo": "AGENTE", "id": 102}),
                              ("SERVICO inativo", {"tipo": "SERVICO", "id": 202}), ("id texto numérico", {"tipo": "AGENTE", "id": "101"}),
                              ("id 1.5", {"tipo": "AGENTE", "id": 1.5}), ("id enorme", {"tipo": "AGENTE", "id": 2**63})):
            if corpo is None:
                corpo = {"tipo": "AGENTE", "id": 101} if self.pessoal else {"tipo": "MODULO", "modulo": "atendimento"}
                p("destino de pendente", "PUT", "/api/conversas/108/destino", corpo)
                continue
            p(f"destino {rotulo}", "PUT", "/api/conversas/101/destino", corpo)
        p("destino 404 antes da validação", "PUT", "/api/conversas/987654/destino", {"tipo": "XPTO"}, esperado=404)
        p("destino 404 com inativo", "PUT", "/api/conversas/987654/destino", {"tipo": "AGENTE", "id": 102}, esperado=404)
        p("destino corpo ruim antes do 404", "PUT", "/api/conversas/987654/destino", {"tipo": "AGENTE", "id": 0}, esperado=422)
        p("destino corpo vazio", "PUT", "/api/conversas/101/destino", {}, esperado=422)
        p("destino tipo null", "PUT", "/api/conversas/101/destino", {"tipo": None}, esperado=422)
        p("destino sem token", "PUT", "/api/conversas/101/destino", {"tipo": "AGENTE", "id": 101}, token=None, esperado=401)

    # --- limpar ---
    def limpar(self):
        p = self.p
        p("limpar", "POST", "/api/conversas/101/limpar", esperado=200)
        p("limpar de novo", "POST", "/api/conversas/101/limpar", esperado=200)
        p("limpar sem mensagens", "POST", "/api/conversas/104/limpar", esperado=200)
        p("limpar 404", "POST", "/api/conversas/987654/limpar", esperado=404)
        p("limpar id 0", "POST", "/api/conversas/0/limpar", esperado=422)
        p("limpar sem token", "POST", "/api/conversas/101/limpar", token=None, esperado=401)

    # --- mensagens ---
    def mensagens(self):
        p = self.p
        for c in (101, 103, 105, self.meu):
            p(f"mensagens {c}", "GET", f"/api/conversas/{c}/mensagens", esperado=200)
        for c, limite in ((101, 4), (103, 2), (self.meu, 2)):
            antes, n = None, 0
            while n < 20:
                n += 1
                q = f"limite={limite}" + (f"&antes_de={antes}" if antes else "")
                r = p(f"mensagens {c} página {n}", "GET", f"/api/conversas/{c}/mensagens?{q}", esperado=200)
                antes = r.get("proximo") if isinstance(r, dict) else None
                if not antes:
                    break
        for q in ("limite=0", "limite=201", "limite=-1", "limite=x", "antes_de=0", "antes_de=-5", "antes_de=x", f"antes_de={2**63}",
                  "limite=0&antes_de=0", "limite=1.5"):
            p(f"mensagens 422 {q}", "GET", f"/api/conversas/101/mensagens?{q}", esperado=422)
        p("mensagens limite 200", "GET", "/api/conversas/101/mensagens?limite=200", esperado=200)
        p("mensagens antes_de máximo", "GET", f"/api/conversas/101/mensagens?antes_de={INT_MAX}", esperado=200)
        p("mensagens 404", "GET", "/api/conversas/987654/mensagens", esperado=404)
        p("mensagens 404 depois do 422", "GET", "/api/conversas/987654/mensagens?limite=0", esperado=422)
        # histórico migrado: sem o último id registrado (fallback pela contagem), hora no futuro, hora ilegível
        self.sql("DELETE FROM meta WHERE chave = 'migracao_v1_ultimo_id'")
        p("mensagens migradas pelo fallback", "GET", f"/api/conversas/{self.meu}/mensagens", esperado=200)
        self.sql("UPDATE meta SET valor = '2999-01-01T00:00:00' WHERE chave = 'migracao_v1'")
        p("mensagens com a migração no futuro", "GET", f"/api/conversas/{self.meu}/mensagens", esperado=200)
        self.sql("UPDATE meta SET valor = '2026-09-01T10:00:00+00:00' WHERE chave = 'migracao_v1'")
        p("mensagens com a migração com fuso", "GET", f"/api/conversas/{self.meu}/mensagens", esperado=200)
        self.sql("UPDATE meta SET valor = '2026-09-01' WHERE chave = 'migracao_v1'")
        p("mensagens com a migração só com a data", "GET", f"/api/conversas/{self.meu}/mensagens", esperado=200)
        self.sql("DROP TABLE historico_migrado")
        p("mensagens sem historico_migrado", "GET", f"/api/conversas/{self.meu}/mensagens", esperado=200)
        p("mensagens sem token", "GET", "/api/conversas/101/mensagens", token=None, esperado=401)

    # --- fatos ---
    def fatos(self):
        p = self.p
        p("fatos listar", "GET", "/api/conversas/101/fatos", esperado=200)
        r = p("fato criar com espaços", "POST", "/api/conversas/101/fatos", {"texto": "  x  "}, esperado=201)
        fid = r["id"] if isinstance(r, dict) else 0
        p("fato unicode", "POST", "/api/conversas/101/fatos", {"texto": "שלום مرحبا 🎉 \u0000 fim "}, esperado=201)
        p("fato NBSP e ideográfico", "POST", "/api/conversas/101/fatos", {"texto": "\u00a0\u3000y\u2003"}, esperado=201)
        p("fato separador de arquivo", "POST", "/api/conversas/101/fatos", {"texto": "\u001fz\u001f"}, esperado=201)
        for rotulo, corpo in (("vazio", {"texto": ""}), ("espaços", {"texto": "   "}), ("sem campo", {}), ("null", {"texto": None}), ("número", {"texto": 5})):
            p(f"fato 422 {rotulo}", "POST", "/api/conversas/101/fatos", corpo, esperado=422)
        p("fato surrogate solto", "POST", "/api/conversas/101/fatos", bruto=b'{"texto": "\\ud800"}', esperado=422)
        p("fato par de surrogates", "POST", "/api/conversas/101/fatos", bruto=b'{"texto": "\\ud83c\\udf89"}', esperado=201)
        p("fato 404 conversa", "POST", "/api/conversas/987654/fatos", {"texto": "x"}, esperado=404)
        p("fato 422 antes do 404", "POST", "/api/conversas/987654/fatos", {"texto": ""}, esperado=422)
        p("fatos listar depois", "GET", "/api/conversas/101/fatos", esperado=200)
        p("fatos de 105", "GET", "/api/conversas/105/fatos", esperado=200)
        p("fato apagar", "DELETE", f"/api/conversas/101/fatos/{fid}", esperado=204)
        p("fato apagar de novo (404)", "DELETE", f"/api/conversas/101/fatos/{fid}", esperado=404)
        outro = sqlite3.connect(self.db, timeout=15).execute("SELECT id FROM fato WHERE conversa_id = 105").fetchone()[0]
        p("fato de outra conversa (404)", "DELETE", f"/api/conversas/101/fatos/{outro}", esperado=404)
        p("fato 404 id grande", "DELETE", f"/api/conversas/101/fatos/{INT_MAX}", esperado=404)
        for id_ in ("0", "abc", str(2**63), "1.5"):
            p(f"fato 422 id {id_}", "DELETE", f"/api/conversas/101/fatos/{id_}", esperado=422)
        p("fato 422 dois ids", "DELETE", "/api/conversas/0/fatos/0", esperado=422)
        p("fato apagar conversa 404", "DELETE", "/api/conversas/987654/fatos/1", esperado=404)
        p("fato sem token", "POST", "/api/conversas/101/fatos", {"texto": "x"}, token=None, esperado=401)

    # --- perfil e resumo ---
    def perfil_e_resumo(self):
        p = self.p
        p("perfil sem linha", "GET", "/api/conversas/103/perfil", esperado=200)
        p("perfil com linha", "GET", "/api/conversas/101/perfil", esperado=200)
        p("perfil gravar", "PUT", "/api/conversas/103/perfil", {"conteudo_md": "# Eu\nمرحبا 🎉"}, esperado=200)
        p("perfil gravar vazio", "PUT", "/api/conversas/103/perfil", {"conteudo_md": ""}, esperado=200)
        p("perfil sem strip", "PUT", "/api/conversas/103/perfil", {"conteudo_md": "  com espaços  \n"}, esperado=200)
        for rotulo, corpo in (("sem campo", {}), ("null", {"conteudo_md": None}), ("número", {"conteudo_md": 5})):
            p(f"perfil 422 {rotulo}", "PUT", "/api/conversas/103/perfil", corpo, esperado=422)
        p("perfil surrogate solto", "PUT", "/api/conversas/103/perfil", bruto=b'{"conteudo_md": "\\ud800"}', esperado=422)
        p("perfil 404", "GET", "/api/conversas/987654/perfil", esperado=404)
        p("perfil 404 gravar", "PUT", "/api/conversas/987654/perfil", {"conteudo_md": "x"}, esperado=404)
        p("perfil 422 antes do 404", "PUT", "/api/conversas/987654/perfil", {}, esperado=422)
        p("resumo get com resumo", "GET", "/api/conversas/101/resumo", esperado=200)
        p("resumo get sem resumo", "GET", "/api/conversas/103/resumo", esperado=200)
        p("resumo gravar", "PUT", "/api/conversas/103/resumo", {"resumo": "  Falou do pedido  "}, esperado=200)
        for rotulo, resumo in (("vazio", ""), ("espaços", "   "), ("ideográfico", "\u3000"), ("8001", "a" * 8001), ("8001 emojis", "🎉" * 8001)):
            p(f"resumo 422 {rotulo}", "PUT", "/api/conversas/103/resumo", {"resumo": resumo}, esperado=422)
        p("resumo 8000 emojis", "PUT", "/api/conversas/103/resumo", {"resumo": "🎉" * 8000}, esperado=200)
        p("resumo 8000 depois do strip", "PUT", "/api/conversas/103/resumo", {"resumo": "  " + "a" * 8000 + "  "}, esperado=200)
        for rotulo, corpo in (("sem campo", {}), ("null", {"resumo": None}), ("número", {"resumo": 5})):
            p(f"resumo 422 {rotulo}", "PUT", "/api/conversas/103/resumo", corpo, esperado=422)
        p("resumo surrogate solto", "PUT", "/api/conversas/103/resumo", bruto=b'{"resumo": "\\ud800"}', esperado=422)
        p("resumo apagar", "DELETE", "/api/conversas/103/resumo", esperado=204)
        p("resumo apagar sem resumo", "DELETE", "/api/conversas/103/resumo", esperado=204)
        p("resumo depois de apagar", "GET", "/api/conversas/103/resumo", esperado=200)
        p("resumo 404", "GET", "/api/conversas/987654/resumo", esperado=404)
        p("resumo 404 gravar", "PUT", "/api/conversas/987654/resumo", {"resumo": "x"}, esperado=404)
        p("resumo 404 apagar", "DELETE", "/api/conversas/987654/resumo", esperado=404)
        p("lista sem o texto do resumo", "GET", "/api/conversas", esperado=200)
        p("resumo sem token", "GET", "/api/conversas/101/resumo", token=None, esperado=401)

    # --- custos ---
    def custos(self):
        p = self.p
        p("custos da conversa 101", "GET", "/api/conversas/101/custos", esperado=200, cru=True)
        p("custos da conversa 105 (mesmo jid, outro número)", "GET", "/api/conversas/105/custos", esperado=200, cru=True)
        p("custos da conversa 103", "GET", "/api/conversas/103/custos", esperado=200, cru=True)
        p("custos da conversa sem uso", "GET", "/api/conversas/102/custos", esperado=200, cru=True)
        p("custos da conversa 404", "GET", "/api/conversas/987654/custos", esperado=404)
        for id_ in ("0", "abc", "1.5", str(2**63), "status%40broadcast"):
            p(f"custos da conversa 422 id {id_}", "GET", f"/api/conversas/{id_}/custos", esperado=422)
        for dias in (None, 1, 7, 30, 366):
            p(f"custos dias={dias}", "GET", "/api/custos" + ("" if dias is None else f"?dias={dias}"), esperado=200, cru=True)
        for dias in ("0", "-1", "367", "abc", "1.5", "", "1e2"):
            p(f"custos 422 dias={dias}", "GET", f"/api/custos?dias={dias}", esperado=422)
        p("detalhe com custos", "GET", "/api/conversas/101", esperado=200, cru=True)
        p("custos sem token", "GET", "/api/custos", token=None, esperado=401)

    # --- admins ---
    def admins(self):
        p = self.p
        p("admins listar", "GET", "/api/admins", esperado=200)
        p("admin criar só dígitos", "POST", "/api/admins", {"jid": "5521977770000"}, esperado=201)
        p("admin repetir", "POST", "/api/admins", {"jid": "5521977770000@s.whatsapp.net"}, esperado=201)
        p("admin com espaços e NBSP", "POST", "/api/admins", {"jid": "\u00a05521977771111\u3000"}, esperado=201)
        p("admin grupo", "POST", "/api/admins", {"jid": GRUPO_A}, esperado=422)
        p("admin grupo antigo", "POST", "/api/admins", {"jid": "5511-123456@g.us"}, esperado=422)
        for jid in ("lixo", "", "   ", "abc@s.whatsapp.net", "status@broadcast", "123@lid", "５５２１", "5511 9"):
            p(f"admin 422 jid [{jid}]", "POST", "/api/admins", {"jid": jid}, esperado=422)
        for rotulo, corpo in (("sem campo", {}), ("número", {"jid": 5}), ("null", {"jid": None}), ("lista", [1])):
            p(f"admin 422 corpo {rotulo}", "POST", "/api/admins", corpo, esperado=422)
        p("admin JSON inválido", "POST", "/api/admins", bruto=b"nao e json", esperado=422)
        p("admins listar depois", "GET", "/api/admins", esperado=200)
        p("admin apagar dígitos", "DELETE", "/api/admins/5521977770000", esperado=204)
        p("admin apagar jid completo", "DELETE", "/api/admins/5521977771111@s.whatsapp.net", esperado=204)
        p("admin apagar de novo", "DELETE", "/api/admins/5521977770000", esperado=404)
        p("admin apagar grupo (404)", "DELETE", f"/api/admins/{GRUPO_A}", esperado=404)
        for jid in ("lixo", "status@broadcast", "abc@s.whatsapp.net"):
            p(f"admin apagar 422 {jid}", "DELETE", f"/api/admins/{jid.replace('@', '%40')}", esperado=422)
        p("admins listar no fim", "GET", "/api/admins", esperado=200)
        p("admins sem token", "GET", "/api/admins", token=None, esperado=401)
        p("admin criar sem token", "POST", "/api/admins", {"jid": "5521977770000"}, token=None, esperado=401)
        p("admin apagar sem token", "DELETE", "/api/admins/5521977770000", token=None, esperado=401)

    # --- apagar conversa ---
    def apagar(self):
        p = self.p
        p("custos antes de apagar", "GET", "/api/custos", esperado=200, cru=True)
        self.sql("INSERT INTO lembrete (conversa_id, jid, texto, disparar_em) VALUES (106, ?, 'l', '2999-01-01T00:00:00')", (JID_D,))
        p("apagar conversa", "DELETE", "/api/conversas/106", esperado=204)
        p("apagar de novo (404)", "DELETE", "/api/conversas/106", esperado=404)
        p("apagar 404", "DELETE", "/api/conversas/987654", esperado=404)
        p("apagar id 0", "DELETE", "/api/conversas/0", esperado=422)
        p("custos depois de apagar", "GET", "/api/custos", esperado=200, cru=True)
        p("mensagens da apagada", "GET", "/api/conversas/106/mensagens", esperado=404)
        p("apagar sem token", "DELETE", "/api/conversas/101", token=None, esperado=401)
        p("lista no fim", "GET", "/api/conversas", esperado=200)

    # --- acesso ---
    def acesso(self, leitor, editor, nada):
        p = self.p
        d = self.destino()
        for rota in ("/api/conversas", "/api/conversas/101", "/api/conversas/101/mensagens", "/api/conversas/101/fatos", "/api/conversas/101/perfil",
                     "/api/conversas/101/resumo", "/api/conversas/101/custos", "/api/custos", "/api/admins"):
            p(f"sem token GET {rota}", "GET", rota, token=None, esperado=401)
            p(f"token ruim GET {rota}", "GET", rota, token="lixo", esperado=401)
            p(f"usuário sem permissão GET {rota}", "GET", rota, token=nada, esperado=403)
        for metodo, rota, corpo in (("PUT", "/api/conversas/101", {"apelido": "x"}), ("DELETE", "/api/conversas/101", None),
                                    ("POST", "/api/conversas/101/limpar", None), ("POST", "/api/conversas/101/fatos", {"texto": "x"}),
                                    ("PUT", "/api/conversas/101/perfil", {"conteudo_md": "x"}), ("PUT", "/api/conversas/101/resumo", {"resumo": "x"}),
                                    ("DELETE", "/api/conversas/101/resumo", None), ("POST", "/api/admins", {"jid": "5521977770000"}),
                                    ("DELETE", "/api/admins/5521977770000", None)):
            p(f"leitor {metodo} {rota}", metodo, rota, corpo, token=leitor, esperado=403)
        p("leitor lê conversas", "GET", "/api/conversas", token=leitor, esperado=200)
        p("leitor lê custos da conversa", "GET", "/api/conversas/101/custos", token=leitor, esperado=200)
        p("leitor sem custos gerais", "GET", "/api/custos", token=leitor, esperado=403)
        p("leitor sem admins", "GET", "/api/admins", token=leitor, esperado=403)
        p("editor cadastra", "POST", "/api/conversas", {"jid": "5511900000090", **d}, token=editor, esperado=201 if self.pessoal else 403)
        p("editor troca destino", "PUT", "/api/conversas/101/destino", {"tipo": "AGENTE", "id": 101} if self.pessoal else {"tipo": "MODULO", "modulo": "atendimento"},
          token=editor, esperado=200 if self.pessoal else 403)
        p("editor edita", "PUT", "/api/conversas/101", {"apelido": "do editor"}, token=editor, esperado=200)
        p("editor custos gerais", "GET", "/api/custos", token=editor, esperado=200 if self.pessoal else 403)
        p("editor admins", "GET", "/api/admins", token=editor, esperado=200 if self.pessoal else 403)
        p("editor cria admin", "POST", "/api/admins", {"jid": "5521977770055"}, token=editor, esperado=201 if self.pessoal else 403)
        p("editor apaga conversa", "DELETE", "/api/conversas/104", token=editor, esperado=204)

    def dump(self) -> dict:
        time.sleep(0.8)  # a auditoria é gravada depois da resposta
        c = sqlite3.connect(self.db, timeout=15)
        hoje = HOJE.isoformat()

        def ts(v):
            return "<ts>" if isinstance(v, str) and v.startswith(hoje) else v

        try:
            def tabela(sql):
                return [[ts(v) for v in linha] for linha in c.execute(sql)]
            return {"conversa": tabela("SELECT * FROM conversa ORDER BY id"), "fato": tabela("SELECT * FROM fato ORDER BY id"),
                    "perfil": tabela("SELECT * FROM perfil ORDER BY conversa_id"), "admin": tabela("SELECT * FROM admin ORDER BY jid"),
                    "mensagem": tabela("SELECT * FROM mensagem ORDER BY id"),
                    "painel_auditoria": tabela("SELECT id, usuario_id, login, metodo, rota, alvo, status, criado_em FROM painel_auditoria ORDER BY id")}
        finally:
            c.close()


def rodar_lado(lado: str, perfil: str, base: Path, jar: Path | None):
    db = base.with_name(f"{base.stem}-{perfil.lower()}-{lado}.db")
    criar_banco(perfil, db)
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
        partes = [k for k in ("status", "corpo", "cru") if x.get(k) != y.get(k)]
        desvio = [l.nome for l, pas in ((a, x), (b, y)) if pas["esperado"] is not None and pas["status"] != pas["esperado"]]
        marca = "ok" if not partes else "DIFERENTE(" + ",".join(partes) + ")"
        if partes or desvio or DETALHES:
            print(f"  {marca:<10} {x['status']:>3} {x['nome']}" + ("" if not desvio else f"   !! ESPERADO {x['esperado']} ({'/'.join(desvio)})"))
        if DETALHES:
            print(f"      corpo={json.dumps(x['corpo'], ensure_ascii=False)[:300]}")
        if partes:
            dif += len(partes)
            for k in partes:
                print(f"      {a.nome}.{k}: {json.dumps(x.get(k), ensure_ascii=False)[:900]}")
                print(f"      {b.nome}.{k}: {json.dumps(y.get(k), ensure_ascii=False)[:900]}")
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
    evolution = evolution_falsa.iniciar(PORTA_EVOLUTION)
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
    evolution.shutdown()
    evolution.server_close()
    time.sleep(1)
    sobrando = portas_escutando()
    print("Portas 18500-18599 ainda escutando:", sobrando or "nenhuma")
    print("TOTAL DIFERENÇAS:", total + len(sobrando))


if __name__ == "__main__":
    main()
