"""Paridade Python x Java do ciclo de sessão (spec 04): login, bloqueio, renovar, troca de senha, /api/eu, usuários e auditoria.

Uso: paridade_sessao.py <db> comparar [--so-python] [--jar caminho.jar] [--detalhes]

<db> é um caminho de arquivo (ex.: C:\\Temp\\paridade\\sessao.db) numa pasta FORA dos dois repos: o script deriva dele um
banco novo por perfil, fase e lado, migrado pelo Python. Nunca aponte para memoria.db. Portas reservadas: 18300 a 18399
(Python 18310, Java 18320). Nenhuma Evolution é necessária: as rotas desta spec nunca a chamam (EVOLUTION_URL aponta para
uma porta que ninguém escuta). Tudo sintético (JWT_SECRET, ADMIN_PASSWORD, logins e senhas do script).

Para cada perfil (PESSOAL e ATENDIMENTO) o script roda três fases:
  A. o fluxo completo (login do dono e de usuário, eu, renovar, troca de senha, CRUD de usuários, auditoria), a MESMA
     sequência no Python e no Java, cada um no seu banco; compara status, corpo, cabeçalhos do contrato e o estado final
     do banco (usuários, permissões e auditoria);
  B. o bloqueio de força bruta (por IP, por login, na troca de senha e o limite global), com servidores novos (o estado do
     bloqueio é em memória);
  C. o hash entre as duas implementações: usuário criado e com senha trocada pelo Python entra no Java e vice-versa, no
     mesmo banco (Python, depois Java, depois Python), com o status esperado de cada passo.

Cada passo usa um IP de origem próprio (127.x.y.z, o loopback inteiro responde no Windows): o bloqueio é por IP e a
sequência tem mais falhas do que o limite de um IP.

Normalizações (só o que é legitimamente diferente):
  - token: vira as claims que importam (sub, v, a duração exp-iat e login-iat, arredondadas a 10 s) depois de conferida a
    assinatura; expira_em vira "ok" se coincide com o exp do token;
  - horários (criado_em, atualizado_em, ultimo_login_em, a data da auditoria): "<ts>" ou null; senha provisória: "<provisoria>"
    se tem o formato certo (16 caracteres de [A-Za-z0-9_-]); hash gravado: o prefixo scrypt$16384$8$1$ e o tamanho;
  - Retry-After: "<1..61>" se está no intervalo (a espera depende de quando cada lado errou);
  - cabeçalhos: só Retry-After, WWW-Authenticate, Allow, Content-Type e Cache-Control quando é exatamente "no-store" (o Spring
    Security acrescenta os dele às outras respostas, o que não é contrato da API);
  - ordem das chaves do JSON: ignorada.
"""
import argparse, atexit, http.client, json, os, re, socket, sqlite3, subprocess, sys, tempfile, time
from datetime import datetime, timedelta
from pathlib import Path

import jwt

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
PORTA_PYTHON, PORTA_JAVA = 18310, 18320
PORTAS_RESERVADAS = range(18300, 18400)
SEGREDO_JWT = "smoke-jwt-secret-0123456789abcdef0123456789abcdef"
SENHA_DONO = "senha-sintetica"
PROCESSOS: list[subprocess.Popen] = []
DONO = object()  # marca: usar o token do dono


def ip(n: int, m: int = 1) -> str:
    return f"127.0.{m}.{n}"


IP_PADRAO = "127.0.0.2"


# --- processos ---

def ambiente(perfil: str, db: Path) -> dict:
    """Ambiente limpo: só o que o SO exige e valores sintéticos. Nada do ambiente real do usuário."""
    base = {k: os.environ[k] for k in ("PATH", "SYSTEMROOT", "TEMP", "TMP", "COMSPEC", "PATHEXT", "JAVA_HOME")
            if k in os.environ}
    casa = str(db.parent / "casa-sintetica")
    Path(casa).mkdir(exist_ok=True)
    base.update({"USERPROFILE": casa, "HOME": casa, "APPDATA": casa, "LOCALAPPDATA": casa})
    return {**base, "ASSISTENTE_PY_RAIZ": RAIZ_PYTHON, "PERFIL": perfil, "MEMORIA_DB": str(db), "JWT_SECRET": SEGREDO_JWT, "ADMIN_PASSWORD": SENHA_DONO,
            "MEU_NUMERO": "5500000000001", "EVOLUTION_URL": "http://127.0.0.1:9", "EVOLUTION_KEY": "chave-evolution-falsa",
            "EVOLUTION_INSTANCE": "teste" if perfil == "PESSOAL" else "atend-teste",
            "WEBHOOK_SECRET": "webhook-secret-sintetico-0123456789abcdef0123456789", "BOT_URL_INTERNA": "http://bot.invalid",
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


def subir(lado: str, perfil: str, db: Path, jar: Path | None, log: Path) -> tuple[subprocess.Popen, int]:
    """Sobe o servidor do lado sobre o banco e espera /api/eu responder com o token do dono."""
    java = lado == "java"
    porta = PORTA_JAVA if java or lado == "python2" else PORTA_PYTHON
    if java:
        cmd = ["java", "-jar", str(jar), f"--server.port={porta}"]
    else:
        cmd = [sys.executable, str(AQUI / "subir_python.py")]
    env = ambiente(perfil, db)
    if not java:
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


def criar_banco(perfil: str, db: Path, jar: Path | None):
    """O Python migra o banco (e cria o principal); derruba e libera o arquivo."""
    apagar_banco(db)
    p, _ = subir("python", perfil, db, jar, db.with_suffix(".migracao.log"))
    parar(p)
    time.sleep(2)


# --- HTTP ---

def pedir(porta: int, metodo: str, caminho: str, corpo=None, token: str | None = None, bruto: bytes | None = None,
          tipo: str | None = "application/json", origem: str = IP_PADRAO):
    """(status, corpo JSON ou texto, cabeçalhos). tipo None = sem Content-Type. origem: o IP de onde o pedido sai."""
    dados = bruto if bruto is not None else (json.dumps(corpo).encode() if corpo is not None else None)
    cab = {}
    if dados is not None and tipo:
        cab["Content-Type"] = tipo
    if token:
        cab["Authorization"] = f"Bearer {token}"
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=60, source_address=(origem, 0))
    try:
        con.request(metodo, caminho, body=dados, headers=cab)
        r = con.getresponse()
        texto = r.read()
        status, cabecalhos = r.status, {k.lower(): v for k, v in r.getheaders()}
    finally:
        con.close()
    try:
        return status, json.loads(texto), cabecalhos
    except ValueError:
        return status, texto.decode(errors="replace"), cabecalhos


# --- normalização ---

def q10(x) -> int:
    return int(round(x / 10.0)) * 10


def claims_do_token(tok: str) -> dict:
    try:
        c = jwt.decode(tok, SEGREDO_JWT, algorithms=["HS256"], options={"verify_exp": False, "verify_iat": False})
    except Exception as e:
        return {"token_invalido": type(e).__name__}
    return {"sub": c.get("sub"), "v": c.get("v"), "dur": q10(c["exp"] - c["iat"]), "login_antes": q10(c["iat"] - c["login"]),
            "chaves": sorted(c.keys())}


def cabecalhos_do_contrato(cab: dict) -> dict:
    saida = {}
    for k in ("retry-after", "www-authenticate", "allow", "content-type"):
        if k in cab:
            v = cab[k]
            if k == "retry-after":
                v = "<1..61>" if v.isdigit() and 1 <= int(v) <= 61 else v
            saida[k] = v
    if cab.get("cache-control") == "no-store":
        saida["cache-control"] = "no-store"
    return saida


def normalizar(o):
    if isinstance(o, list):
        return [normalizar(x) for x in o]
    if isinstance(o, dict):
        saida = {}
        for k, v in o.items():
            if k == "token" and isinstance(v, str):
                saida[k] = claims_do_token(v)
            elif k == "expira_em" and isinstance(v, str):
                tok = o.get("token")
                try:
                    exp = jwt.decode(tok, SEGREDO_JWT, algorithms=["HS256"], options={"verify_exp": False, "verify_iat": False})["exp"]
                    ok = v.endswith("Z") and datetime.fromisoformat(v.replace("Z", "+00:00")).timestamp() == exp
                except Exception:
                    ok = False
                saida[k] = "ok" if ok else f"DIFERE: {v}"
            elif k == "senha_provisoria" and isinstance(v, str):
                saida[k] = "<provisoria>" if re.fullmatch(r"[A-Za-z0-9_-]{16}", v) else v
            elif k in ("criado_em", "atualizado_em", "ultimo_login_em"):
                saida[k] = None if v is None else "<ts>"
            else:
                saida[k] = normalizar(v)
        return saida
    return o


# --- a sequência ---

class Lado:
    """Uma execução da sequência contra um servidor. Guarda cada passo para a comparação."""

    def __init__(self, nome: str, perfil: str, porta: int, db: Path):
        self.nome, self.perfil, self.porta, self.db = nome, perfil, porta, db
        self.passos: list[dict] = []
        self.dono = token_do_dono()
        self.pessoal = perfil == "PESSOAL"

    def p(self, nome, metodo, caminho, corpo=None, token=DONO, bruto=None, tipo="application/json", origem=IP_PADRAO,
          esperado=None):
        tk = self.dono if token is DONO else token
        status, resp, cab = pedir(self.porta, metodo, caminho, corpo, tk, bruto, tipo, origem)
        self.passos.append({"nome": nome, "status": status, "corpo": normalizar(resp), "cab": cabecalhos_do_contrato(cab),
                            "esperado": esperado})
        return resp

    def login(self, nome, usuario, senha, origem=IP_PADRAO, esperado=None):
        corpo = {"senha": senha}
        if usuario is not None:
            corpo["usuario"] = usuario
        return self.p(nome, "POST", "/api/auth/login", corpo, token=None, origem=origem, esperado=esperado)

    def sql(self, texto, params=()):
        c = sqlite3.connect(self.db, timeout=15)
        try:
            c.execute(texto, params)
            c.commit()
        finally:
            c.close()

    def assinar(self, claims: dict) -> str:
        return jwt.encode(claims, SEGREDO_JWT, algorithm="HS256")

    # ---------------------------------------------------------------- fase A
    def fluxo(self):
        p, login = self.p, self.login
        agora = int(time.time())

        # --- login do dono
        login("login dono ok", None, SENHA_DONO, esperado=200)
        login("login dono, usuario em branco", "  ", SENHA_DONO, esperado=200)
        p("login dono, usuario null", "POST", "/api/auth/login", {"usuario": None, "senha": SENHA_DONO}, token=None, esperado=200)
        login("login dono senha errada", None, "errada", ip(1), 401)
        login("login dono senha vazia", None, "", ip(1), 401)
        p("login dono surrogate solto", "POST", "/api/auth/login", bruto=b'{"senha": "\\ud800"}', token=None, origem=ip(1), esperado=401)
        p("login dono bytes de surrogate (ED A0 80)", "POST", "/api/auth/login", bruto=b'{"senha": "a\xed\xa0\x80b"}',
          token=None, origem=ip(1), esperado=401)
        p("login UTF-8 inválido (FF)", "POST", "/api/auth/login", bruto=b'{"senha": "a\xffb"}', token=None, esperado=400)
        p("login UTF-8 inválido (C3 solto)", "POST", "/api/auth/login", bruto=b'{"senha": "a\xc3b"}', token=None, esperado=400)
        p("login UTF-8 inválido (C0 80)", "POST", "/api/auth/login", bruto=b'{"senha": "a\xc0\x80b"}', token=None, esperado=400)
        for rotulo, bruto in (("vazio", b""), ("não é JSON", b"nao e json"), ("lista", b"[]"), ("null", b"null"), ("número", b"123"),
                              ("texto", b'"senha"'), ("objeto vazio", b"{}"), ("senha null", b'{"senha": null}'),
                              ("senha número", b'{"senha": 123}'), ("senha lista", b'{"senha": ["x"]}'),
                              ("usuario número", b'{"usuario": 123, "senha": "x"}'), ("só usuario", b'{"usuario": "fulano"}'),
                              ("JSON cortado", b'{"senha": "abc"'), ("chave errada", b'{"senh": "x"}')):
            p(f"login 422 corpo {rotulo}", "POST", "/api/auth/login", bruto=bruto, token=None, esperado=422)
        p("login form-urlencoded", "POST", "/api/auth/login", bruto=f"senha={SENHA_DONO}".encode(), token=None,
          tipo="application/x-www-form-urlencoded", esperado=422)
        p("login text/plain", "POST", "/api/auth/login", bruto=json.dumps({"senha": SENHA_DONO}).encode(), token=None,
          tipo="text/plain", esperado=422)
        p("login sem Content-Type", "POST", "/api/auth/login", bruto=json.dumps({"senha": SENHA_DONO}).encode(), token=None,
          tipo=None, esperado=422)
        p("login application/vnd.api+json", "POST", "/api/auth/login", bruto=json.dumps({"senha": SENHA_DONO}).encode(), token=None,
          tipo="application/vnd.api+json", esperado=200)
        p("login GET", "GET", "/api/auth/login", token=None, esperado=405)
        p("login PUT", "PUT", "/api/auth/login", {"senha": "x"}, token=None, esperado=405)

        # --- /api/eu do dono e tokens ruins
        p("eu do dono", "GET", "/api/eu", esperado=200)
        p("eu sem token", "GET", "/api/eu", token=None, esperado=401)
        p("eu token lixo", "GET", "/api/eu", token="lixo", esperado=401)
        p("eu POST", "POST", "/api/eu", {"tipo": "master"}, esperado=405)
        p("eu assinatura errada", "GET", "/api/eu",
          token=jwt.encode({"sub": "admin", "exp": agora + 600}, "outro-segredo-qualquer-com-mais-de-32-caracteres", algorithm="HS256"),
          esperado=401)
        p("eu expirado", "GET", "/api/eu", token=self.assinar({"sub": "admin", "iat": agora - 100, "exp": agora - 5}), esperado=401)
        p("eu sem exp", "GET", "/api/eu", token=self.assinar({"sub": "admin", "iat": agora}), esperado=401)
        p("eu sub estranho", "GET", "/api/eu", token=self.assinar({"sub": "root", "exp": agora + 600}), esperado=401)

        # --- criar usuários
        grade = {"numeros": "ver", "logs": "ver"}
        a = p("criar ana (login normalizado)", "POST", "/api/usuarios",
              {"login": "  Ana.Teste ", "nome": "  Ana  ", "permissoes": grade}, esperado=201)
        ida = a["id"] if isinstance(a, dict) else 0
        senha_a = a.get("senha_provisoria", "") if isinstance(a, dict) else ""
        b = p("criar fulano.longo", "POST", "/api/usuarios", {"login": "fulano.longo", "nome": "Fulano", "permissoes": {"numeros": "editar"}}, esperado=201)
        idb = b["id"] if isinstance(b, dict) else 0
        p("criar inativo e nenhum", "POST", "/api/usuarios",
          {"login": "inativo.x", "nome": "I", "ativo": False, "permissoes": {"numeros": "nenhum", "logs": "ver"}}, esperado=201)
        p("criar nome com 100 emojis", "POST", "/api/usuarios", {"login": "emoji.x", "nome": "😀" * 100}, esperado=201)
        p("criar login com 60 caracteres", "POST", "/api/usuarios", {"login": "a" * 60, "nome": "X"}, esperado=201)
        p("criar duplicado em outra caixa", "POST", "/api/usuarios", {"login": "ANA.TESTE", "nome": "X"}, esperado=409)
        for rotulo, corpo in (("login curto", {"login": "ab", "nome": "X"}), ("login master", {"login": "master", "nome": "X"}),
                              ("login MASTER", {"login": "MASTER", "nome": "X"}), ("login com acento", {"login": "fulânõ", "nome": "X"}),
                              ("login Kelvin", {"login": "\u212aelvin", "nome": "X"}), ("login com espaço", {"login": "com espaço", "nome": "X"}),
                              ("login 61", {"login": "a" * 61, "nome": "X"}), ("login vazio", {"login": "", "nome": "X"}),
                              ("login número", {"login": 5, "nome": "X"}), ("sem nome", {"login": "sem.nome"}),
                              ("sem login", {"nome": "X"}), ("nome vazio", {"login": "nome.vazio", "nome": "   "}),
                              ("nome null", {"login": "nome.nulo", "nome": None}), ("nome 101", {"login": "nome.longo", "nome": "x" * 101}),
                              ("ativo texto", {"login": "ativo.x", "nome": "X", "ativo": "talvez"}),
                              ("ativo null", {"login": "ativo.n", "nome": "X", "ativo": None}),
                              ("permissoes null", {"login": "perm.n", "nome": "X", "permissoes": None}),
                              ("permissoes lista", {"login": "perm.l", "nome": "X", "permissoes": []}),
                              ("nível desconhecido", {"login": "niv.x", "nome": "X", "permissoes": {"numeros": "tudo"}}),
                              ("nível null", {"login": "niv.n", "nome": "X", "permissoes": {"numeros": None}}),
                              ("nível número", {"login": "niv.1", "nome": "X", "permissoes": {"numeros": 1}}),
                              ("função inventada", {"login": "fun.x", "nome": "X", "permissoes": {"funcao_inventada": "ver"}}),
                              ("função vazia", {"login": "fun.v", "nome": "X", "permissoes": {"": "ver"}}),
                              ("custos editar", {"login": "cus.x", "nome": "X", "permissoes": {"custos": "editar"}}),
                              ("custos ver", {"login": "cus.v", "nome": "X", "permissoes": {"custos": "ver"}}),
                              ("agentes editar", {"login": "age.x", "nome": "X", "permissoes": {"agentes": "editar"}}),
                              ("atendimento_fila ver", {"login": "ate.x", "nome": "X", "permissoes": {"atendimento_fila": "ver"}}),
                              ("atendimento_exclusao ver", {"login": "ate.e", "nome": "X", "permissoes": {"atendimento_exclusao": "ver"}}),
                              ("atendimento_exclusao editar", {"login": "ate.d", "nome": "X", "permissoes": {"atendimento_exclusao": "editar"}}),
                              ("função repetida em 6 inventadas", {"login": "fun.6", "nome": "X", "permissoes": {f"f{i}": "ver" for i in range(7)}}),
                              ("função com aspas", {"login": "fun.q", "nome": "X", "permissoes": {"it's": "ver", 'a"b': "ver"}}),
                              ("extra senha", {"login": "ext.s", "nome": "X", "senha": "xxxxxxxxxxxx"}),
                              ("extra id", {"login": "ext.i", "nome": "X", "id": 5}),
                              ("extra trocar_senha", {"login": "ext.t", "nome": "X", "trocar_senha": False}),
                              ("lista", [1])):
            p(f"criar 422 {rotulo}", "POST", "/api/usuarios", corpo)
        p("criar JSON inválido", "POST", "/api/usuarios", bruto=b"{", esperado=422)
        p("criar UTF-8 inválido", "POST", "/api/usuarios", bruto=b'{"login": "a\xffb"}', esperado=400)
        p("criar sem corpo", "POST", "/api/usuarios", esperado=422)
        p("criar sem token", "POST", "/api/usuarios", {"login": "sem.token", "nome": "X"}, token=None, esperado=401)
        p("criar corpo JSON inválido sem token", "POST", "/api/usuarios", bruto=b"{", token=None, esperado=422)
        p("criar campo inválido sem token", "POST", "/api/usuarios", {"login": "ab"}, token=None, esperado=401)
        p("listar usuários", "GET", "/api/usuarios", esperado=200)
        p("ver ana", "GET", f"/api/usuarios/{ida}", esperado=200)
        p("ver 404", "GET", "/api/usuarios/99999", esperado=404)
        p("ver maior id", "GET", f"/api/usuarios/{2**63 - 1}", esperado=404)
        for rotulo, id_ in (("0", "0"), ("-1", "-1"), ("2^63", str(2**63)), ("abc", "abc"), ("1.5", "1.5"), ("+1", "+1"), (" 1", "%201")):
            p(f"ver 422 id {rotulo}", "GET", f"/api/usuarios/{id_}")

        # --- login de usuário
        login("login ana (provisória, normalizado)", " ANA.TESTE ", senha_a, esperado=200)
        ta = self.token_de("ana.teste", senha_a)
        p("eu de ana (trocar_senha)", "GET", "/api/eu", token=ta, esperado=200)
        for rotulo, metodo, rota in (("numeros", "GET", "/api/numeros"), ("usuarios", "GET", "/api/usuarios"),
                                     ("auditoria", "GET", "/api/auditoria"), ("renovar", "POST", "/api/auth/renovar")):
            p(f"trocar_senha 403 em {rotulo}", metodo, rota, token=ta, esperado=403)
        p("trocar_senha 403 em PUT com corpo", "PUT", f"/api/usuarios/{ida}", {"nome": "x"}, token=ta, esperado=403)
        login("login usuário inexistente", "naoexiste", "senha-qualquer-1", ip(2), 401)
        login("login usuário senha errada", "fulano.longo", "errada-errada", ip(2), 401)
        login("login usuário inativo", "inativo.x", "senha-qualquer-1", ip(2), 401)
        login("login usuário senha > 128", "emoji.x", "x" * 129, ip(3), 401)
        login("login usuário com acento", "fulânõ", "senha-qualquer-1", ip(3), 401)
        p("login usuário surrogate", "POST", "/api/auth/login", bruto=b'{"usuario": "' + b"a" * 60 + b'", "senha": "\\ud800"}', token=None,
          origem=ip(3), esperado=401)
        login("login do dono com usuario informado", "fulano.longo", SENHA_DONO, ip(4), 401)
        login("login usuário espaços Unicode nas pontas", "\u00a0ana.teste\u2003", senha_a, ip(4), 200)
        login("login usuário \\x1f nas pontas", "\x1fana.teste", senha_a, ip(4), 200)

        # --- troca da própria senha
        troca = lambda nome, tk, atual, nova, esperado=None, origem=IP_PADRAO: self.p(
            nome, "POST", "/api/auth/senha", {"senha_atual": atual, "senha_nova": nova}, token=tk, esperado=esperado, origem=origem)
        troca("troca do dono (409)", DONO, SENHA_DONO, "Senha-Nova-Boa-2026", 409)
        p("troca sem token", "POST", "/api/auth/senha", {"senha_atual": "x", "senha_nova": "y"}, token=None, esperado=401)
        p("troca corpo vazio", "POST", "/api/auth/senha", {}, token=ta, esperado=422)
        p("troca senha_atual de 1025", "POST", "/api/auth/senha", {"senha_atual": "x" * 1025, "senha_nova": "Senha-Nova-Boa-2026"}, token=ta, esperado=422)
        p("troca senha_nova de 1025", "POST", "/api/auth/senha", {"senha_atual": "x", "senha_nova": "y" * 1025}, token=ta, esperado=422)
        p("troca senha_atual número", "POST", "/api/auth/senha", {"senha_atual": 1, "senha_nova": "y"}, token=ta, esperado=422)
        troca("troca senha nova curta", ta, senha_a, "curta", 422)
        troca("troca senha nova de 129", ta, senha_a, "x" * 129, 422)
        troca("troca senha nova com 5 emojis", ta, senha_a, "😀" * 5, 422)
        troca("troca senha nova igual ao login (em branco nas pontas)", ta, senha_a, "  ANA.TESTE  ", 422)
        troca("troca senha atual errada", ta, "errada-errada", "Senha-Nova-Boa-2026", 422, ip(5))
        troca("troca senha atual de 1024 (errada)", ta, "x" * 1024, "Senha-Nova-Boa-2026", 422, ip(5))
        troca("troca nova igual à atual", ta, senha_a, senha_a, 422)
        nova_a = "Senha-Nova-Boa-2026"
        r = troca("troca ok", ta, senha_a, nova_a, 200)
        ta2 = r.get("token") if isinstance(r, dict) else None
        p("token antigo depois da troca", "GET", "/api/eu", token=ta, esperado=401)
        p("token novo depois da troca", "GET", "/api/eu", token=ta2, esperado=200)
        p("token novo alcança numeros", "GET", "/api/numeros", token=ta2, esperado=200)
        p("token novo não alcança logs de outra função", "GET", "/api/usuarios", token=ta2, esperado=403)
        login("login com a provisória antiga", "ana.teste", senha_a, ip(6), 401)
        login("login com a senha nova", "ana.teste", nova_a, esperado=200)
        r = troca("troca com emoji e unicode", ta2, nova_a, "Çãõ-😀-‮abc-senha", 200)
        ta3 = r.get("token") if isinstance(r, dict) else None
        login("login com a senha unicode", "ana.teste", "Çãõ-😀-‮abc-senha", esperado=200)
        r = troca("troca para 128 caracteres (127 + emoji)", ta3, "Çãõ-😀-‮abc-senha", "x" * 127 + "😀", 200)
        ta4 = r.get("token") if isinstance(r, dict) else None
        login("login com 128 pontos de código", "ana.teste", "x" * 127 + "😀", esperado=200)
        senha_a = "x" * 127 + "😀"
        ta = ta4

        # --- renovar
        def tok(sub, **extras):
            c = {"sub": sub, "iat": int(time.time()), "exp": int(time.time()) + 3600}
            c.update(extras)
            return self.assinar({k: v for k, v in c.items() if v is not None or k in extras})
        p("renovar dono", "POST", "/api/auth/renovar", esperado=200)
        p("renovar usuário", "POST", "/api/auth/renovar", token=ta, esperado=200)
        p("renovar sem token", "POST", "/api/auth/renovar", token=None, esperado=401)
        p("renovar token lixo", "POST", "/api/auth/renovar", token="lixo", esperado=401)
        p("renovar GET", "GET", "/api/auth/renovar", esperado=405)
        sete = 7 * 86400
        p("renovar login há 8 dias", "POST", "/api/auth/renovar", token=tok("admin", login=int(time.time()) - sete - 86400), esperado=401)
        p("renovar login há 6,9 dias (exp limitado ao teto)", "POST", "/api/auth/renovar",
          token=tok("admin", login=int(time.time()) - (sete - 3600)), esperado=200)
        p("renovar login 6 min no futuro", "POST", "/api/auth/renovar", token=tok("admin", login=int(time.time()) + 360), esperado=401)
        p("renovar login 4 min no futuro", "POST", "/api/auth/renovar", token=tok("admin", login=int(time.time()) + 240), esperado=200)
        p("renovar sem login (usa o iat)", "POST", "/api/auth/renovar", token=tok("admin", iat=int(time.time()) - 3 * 86400), esperado=200)
        p("renovar sem login e iat velho", "POST", "/api/auth/renovar", token=tok("admin", iat=int(time.time()) - sete - 3600), esperado=401)
        p("renovar sem login e sem iat", "POST", "/api/auth/renovar", token=self.assinar({"sub": "admin", "exp": int(time.time()) + 3600}), esperado=401)
        for rotulo, valor in (("texto", "ontem"), ("booleano", True), ("lista", [1]), ("objeto", {"a": 1})):
            p(f"renovar login {rotulo} cai no iat", "POST", "/api/auth/renovar", token=tok("admin", login=valor), esperado=200)
        p("renovar login 1e300", "POST", "/api/auth/renovar", token=tok("admin", login=1e300), esperado=401)
        p("renovar login 10^20", "POST", "/api/auth/renovar", token=tok("admin", login=10 ** 20), esperado=401)
        p("renovar login fracionário", "POST", "/api/auth/renovar", token=tok("admin", login=time.time() - 100.5), esperado=200)
        p("renovar admin com v inteiro", "POST", "/api/auth/renovar", token=tok("admin", v=3), esperado=200)
        p("renovar expirado", "POST", "/api/auth/renovar", token=self.assinar({"sub": "admin", "iat": agora - 99, "exp": agora - 5}), esperado=401)
        p("renovar usuário com v errado", "POST", "/api/auth/renovar", token=tok(f"u:{ida}", v=99), esperado=401)
        p("renovar usuário inexistente", "POST", "/api/auth/renovar", token=tok("u:99999", v=1), esperado=401)
        p("renovar usuário v texto", "POST", "/api/auth/renovar", token=tok(f"u:{ida}", v="1"), esperado=401)

        # --- editar usuários
        p("PUT parcial só nome", "PUT", f"/api/usuarios/{ida}", {"nome": "Ana Maria"}, esperado=200)
        p("PUT vazio", "PUT", f"/api/usuarios/{ida}", {}, esperado=200)
        p("PUT login em outra caixa (o próprio)", "PUT", f"/api/usuarios/{ida}", {"login": "ANA.TESTE"}, esperado=200)
        p("PUT login de outro (409)", "PUT", f"/api/usuarios/{ida}", {"login": "fulano.longo"}, esperado=409)
        p("PUT permissões nenhum", "PUT", f"/api/usuarios/{idb}", {"permissoes": {"numeros": "nenhum", "logs": "ver"}}, esperado=200)
        p("PUT permissões vazias", "PUT", f"/api/usuarios/{idb}", {"permissoes": {}}, esperado=200)
        p("PUT permissões novas", "PUT", f"/api/usuarios/{idb}", {"permissoes": {"numeros": "editar", "logs": "ver"}}, esperado=200)
        for rotulo, corpo in (("login null", {"login": None}), ("nome null", {"nome": None}), ("ativo null", {"ativo": None}),
                              ("permissoes null", {"permissoes": None}), ("nome vazio", {"nome": ""}),
                              ("login master", {"login": "master"}), ("custos editar", {"permissoes": {"custos": "editar"}}),
                              ("função de outro perfil", {"permissoes": {"atendimento_config": "ver"}}),
                              ("campo extra senha", {"senha": "xxxxxxxxxxxx"}), ("campo extra versao_sessao", {"versao_sessao": 9}),
                              ("login inválido", {"login": "a b"}), ("lista", [])):
            p(f"PUT 422 {rotulo}", "PUT", f"/api/usuarios/{idb}", corpo)
        p("PUT 404", "PUT", "/api/usuarios/99999", {"nome": "x"}, esperado=404)
        p("PUT 404 antes da grade inválida", "PUT", "/api/usuarios/99999", {"permissoes": {"custos": "editar"}}, esperado=404)
        p("PUT 422 do corpo antes do 404", "PUT", "/api/usuarios/99999", {"nome": ""}, esperado=422)
        p("PUT 422 id 0", "PUT", "/api/usuarios/0", {"nome": "x"}, esperado=422)
        p("PUT JSON inválido", "PUT", f"/api/usuarios/{idb}", bruto=b"[", esperado=422)
        p("PUT UTF-8 inválido", "PUT", f"/api/usuarios/{idb}", bruto=b'{"nome": "\xff"}', esperado=400)
        p("PUT desativar ana (derruba)", "PUT", f"/api/usuarios/{ida}", {"ativo": False}, esperado=200)
        p("token de ana depois de desativada", "GET", "/api/eu", token=ta, esperado=401)
        login("login de ana desativada", "ana.teste", senha_a, ip(7), 401)
        p("PUT desativar de novo (não incrementa)", "PUT", f"/api/usuarios/{ida}", {"ativo": False}, esperado=200)
        p("PUT reativar ana", "PUT", f"/api/usuarios/{ida}", {"ativo": True}, esperado=200)
        p("token antigo de ana segue morto", "GET", "/api/eu", token=ta, esperado=401)
        login("login de ana reativada", "ana.teste", senha_a, esperado=200)
        ta = self.token_de("ana.teste", senha_a)

        # --- só o dono
        p("usuário na lista de usuários", "GET", "/api/usuarios", token=ta, esperado=403)
        p("usuário cria usuário", "POST", "/api/usuarios", {"login": "comparsa", "nome": "C"}, token=ta, esperado=403)
        p("usuário cria com corpo inválido (403 antes da grade)", "POST", "/api/usuarios", {}, token=ta, esperado=403)
        p("usuário cria com JSON inválido (422)", "POST", "/api/usuarios", bruto=b"{", token=ta, esperado=422)
        p("usuário cria com UTF-8 inválido (400)", "POST", "/api/usuarios", bruto=b'{"x": "\xff"}', token=ta, esperado=400)
        p("usuário vê usuário", "GET", f"/api/usuarios/{ida}", token=ta, esperado=403)
        p("usuário edita a si", "PUT", f"/api/usuarios/{ida}", {"permissoes": {"numeros": "editar"}}, token=ta, esperado=403)
        p("usuário exclui", "DELETE", f"/api/usuarios/{idb}", token=ta, esperado=403)
        p("usuário redefine senha", "POST", f"/api/usuarios/{idb}/senha", token=ta, esperado=403)
        p("usuário lê a auditoria", "GET", "/api/auditoria", token=ta, esperado=403)
        p("usuário lê a auditoria com limite inválido", "GET", "/api/auditoria?limite=0", token=ta, esperado=403)
        p("usuário sem a função em numeros editar", "POST", "/api/numeros", {"instancia": "x", "apelido": "x"}, token=ta, esperado=403)
        p("usuário com numeros ver lista", "GET", "/api/numeros", token=ta, esperado=200)

        # --- redefinir senha e excluir
        r = p("redefinir senha de fulano", "POST", f"/api/usuarios/{idb}/senha", esperado=200)
        senha_b = r.get("senha_provisoria", "") if isinstance(r, dict) else ""
        p("redefinir senha 404", "POST", "/api/usuarios/99999/senha", esperado=404)
        p("redefinir senha 422 id 0", "POST", "/api/usuarios/0/senha", esperado=422)
        login("login com a provisória redefinida", "fulano.longo", senha_b, esperado=200)
        tb = self.token_de("fulano.longo", senha_b)
        p("eu de fulano (trocar_senha de novo)", "GET", "/api/eu", token=tb, esperado=200)
        troca("troca de fulano: senha igual ao login", tb, senha_b, "FULANO.LONGO", 422)
        p("excluir fulano", "DELETE", f"/api/usuarios/{idb}", esperado=204)
        p("excluir de novo (404)", "DELETE", f"/api/usuarios/{idb}", esperado=404)
        p("excluir 422 id 0", "DELETE", "/api/usuarios/0", esperado=422)
        p("token de fulano excluído", "GET", "/api/eu", token=tb, esperado=401)
        login("login de fulano excluído", "fulano.longo", senha_b, ip(8), 401)
        r = p("recriar fulano.longo (id novo)", "POST", "/api/usuarios", {"login": "fulano.longo", "nome": "Fulano 2"}, esperado=201)
        p("listar usuários (final)", "GET", "/api/usuarios", esperado=200)

        # --- auditoria
        hoje = datetime.now().date()
        compacto = hoje.strftime("%Y%m%d")
        iso = hoje.isocalendar()
        semana = f"{iso[0]}-W{iso[1]:02d}-{iso[2]}"
        p("auditoria padrão", "GET", "/api/auditoria", esperado=200)
        pag1 = p("auditoria limite 5", "GET", "/api/auditoria?limite=5", esperado=200)
        prox = pag1.get("proximo") if isinstance(pag1, dict) else None
        pag2 = p("auditoria página 2", "GET", f"/api/auditoria?limite=5&antes_de={prox}", esperado=200)
        prox2 = pag2.get("proximo") if isinstance(pag2, dict) else None
        p("auditoria página 3", "GET", f"/api/auditoria?limite=5&antes_de={prox2}", esperado=200)
        p("auditoria usuario=master", "GET", "/api/auditoria?usuario=master&limite=200", esperado=200)
        p("auditoria usuario=ana", "GET", f"/api/auditoria?usuario={ida}&limite=200", esperado=200)
        p("auditoria usuario inexistente", "GET", "/api/auditoria?usuario=999", esperado=200)
        p("auditoria desde hoje", "GET", f"/api/auditoria?desde={hoje}&limite=200", esperado=200)
        p("auditoria desde e ate hoje", "GET", f"/api/auditoria?desde={hoje}&ate={hoje}&limite=200", esperado=200)
        p("auditoria ate ontem", "GET", f"/api/auditoria?ate={hoje - timedelta(days=1)}", esperado=200)
        p("auditoria desde amanhã", "GET", f"/api/auditoria?desde={hoje + timedelta(days=1)}", esperado=200)
        p("auditoria desde formato básico", "GET", f"/api/auditoria?desde={compacto}&limite=200", esperado=200)
        p("auditoria desde semana ISO", "GET", f"/api/auditoria?desde={semana}&limite=200", esperado=200)
        p("auditoria ate 9999-12-31", "GET", "/api/auditoria?ate=9999-12-31&limite=200", esperado=200)
        p("auditoria desde e ate em branco", "GET", "/api/auditoria?desde=&ate=", esperado=200)
        p("auditoria desde com espaços", "GET", "/api/auditoria?desde=%20%20", esperado=200)
        p("auditoria parâmetro repetido", "GET", "/api/auditoria?limite=1&limite=2", esperado=200)
        for rotulo, consulta in (("desde ontem", "desde=ontem"), ("ate 2026-13-01", "ate=2026-13-01"), ("usuario abc", "usuario=abc"),
                                 ("usuario 0", "usuario=0"), ("usuario -1", "usuario=-1"), ("usuario 19 dígitos", "usuario=1234567890123456789"),
                                 ("usuario injeção", "usuario=1%20OR%201=1"), ("limite 0", "limite=0"), ("limite 201", "limite=201"),
                                 ("limite abc", "limite=abc"), ("limite vazio", "limite="), ("antes_de 0", "antes_de=0"),
                                 ("antes_de abc", "antes_de=abc"), ("antes_de 2^63", f"antes_de={2**63}"),
                                 ("antes_de maior", f"antes_de={2**63 - 1}"), ("desde com hora", "desde=2026-10-01T00:00"),
                                 ("desde de 11 caracteres", "desde=2026-10-011"), ("desde ano 0", "desde=0000-01-01"),
                                 ("desde semana 53 inexistente", "desde=2026-W53-1"), ("desde 31 de fevereiro", "desde=2026-02-31"),
                                 ("múltiplos inválidos", "limite=0&usuario=x&antes_de=0")):
            p(f"auditoria 422 {rotulo}", "GET", f"/api/auditoria?{consulta}")
        p("auditoria sem token", "GET", "/api/auditoria", token=None, esperado=401)

    def token_de(self, usuario: str, senha: str):
        """Faz um login de verdade (de um IP só dele) e devolve o token; não entra na comparação."""
        status, corpo, _ = pedir(self.porta, "POST", "/api/auth/login", {"usuario": usuario, "senha": senha}, origem="127.0.9.9")
        return corpo.get("token") if status == 200 and isinstance(corpo, dict) else None

    # ---------------------------------------------------------------- fase B
    def bloqueio(self):
        p, login = self.p, self.login
        c = p("criar alvo", "POST", "/api/usuarios", {"login": "alvo.x", "nome": "Alvo", "permissoes": {"numeros": "ver"}}, esperado=201)
        senha_alvo = c.get("senha_provisoria", "") if isinstance(c, dict) else ""
        c = p("criar trocador", "POST", "/api/usuarios", {"login": "trocador.x", "nome": "T"}, esperado=201)
        senha_t = c.get("senha_provisoria", "") if isinstance(c, dict) else ""
        # troca de senha: 5 senhas atuais erradas bloqueiam o IP e a sexta (a certa) dá 429
        r = self.p("login do trocador (provisória)", "POST", "/api/auth/login", {"usuario": "trocador.x", "senha": senha_t},
                   token=None, origem=ip(60), esperado=200)
        tt = r.get("token") if isinstance(r, dict) else None
        for i in range(5):
            p(f"troca atual errada {i + 1}", "POST", "/api/auth/senha", {"senha_atual": "errada-errada", "senha_nova": "Senha-Nova-Boa-2026"},
              token=tt, origem=ip(60), esperado=422)
        p("troca com a certa (429)", "POST", "/api/auth/senha", {"senha_atual": senha_t, "senha_nova": "Senha-Nova-Boa-2026"},
          token=tt, origem=ip(60), esperado=429)
        p("eu ainda vale (a sessão não caiu)", "GET", "/api/eu", token=tt, origem=ip(60), esperado=200)
        login("login do trocador de outro IP (o login está bloqueado)", "trocador.x", senha_t, ip(61), 429)
        # IP: 5 falhas do dono e a sexta bloqueia, até a senha certa
        for i in range(5):
            login(f"dono errado {i + 1}", None, f"errada-{i}", ip(1, 2), 401)
        login("dono errado, sexta (429)", None, "errada-5", ip(1, 2), 429)
        login("dono certo, bloqueado (429)", None, SENHA_DONO, ip(1, 2), 429)
        login("dono certo, outro IP", None, SENHA_DONO, ip(2, 2), 200)
        login("usuário no IP bloqueado (429)", "alvo.x", senha_alvo, ip(1, 2), 429)
        # login: 5 falhas de IPs diferentes bloqueiam só o login
        for i in range(5):
            login(f"alvo errado {i + 1}", "alvo.x", "senha-errada-xx", ip(10 + i, 2), 401)
        login("alvo com a certa de IP limpo (429, por login)", "alvo.x", senha_alvo, ip(20, 2), 429)
        login("alvo em outra caixa e com espaços (429)", " ALVO.X ", senha_alvo, ip(21, 2), 429)
        login("dono de IP limpo", None, SENHA_DONO, ip(20, 2), 200)
        login("dono de um IP que errou o alvo uma vez", None, SENHA_DONO, ip(10, 2), 200)
        login("outro usuário no IP limpo", "trocador.x", senha_t, ip(22, 2), 429)
        # global: 20 falhas somando os IPs (já são 5 + 5 + 5 = 15; mais 5 de IPs novos)
        for i in range(5):
            login(f"global {i + 1}", None, f"errada-g{i}", ip(30 + i, 2), 401)
        login("depois do global: dono certo de IP novo (429)", None, SENHA_DONO, ip(50, 2), 429)
        login("depois do global: usuário de IP novo (429)", "alvo.x", senha_alvo, ip(51, 2), 429)
        login("depois do global: corpo inválido ainda dá 422", None, None, ip(52, 2))
        p("depois do global: eu ainda funciona", "GET", "/api/eu", origem=ip(52, 2), esperado=200)

    # ---------------------------------------------------------------- dump
    def dump(self) -> dict:
        """Estado final do banco, sem o que o relógio e o sal geram."""
        time.sleep(0.8)  # a auditoria é gravada depois da resposta
        c = sqlite3.connect(self.db, timeout=15)
        try:
            ts = lambda v: None if v is None else "<ts>"

            def hash_(h):
                partes = h.split("$")
                return f"{'$'.join(partes[:4])}$<sal:{len(partes[4])}>$<hash:{len(partes[5])}>" if len(partes) == 6 else h

            usuarios = [[r[0], r[1], r[2], hash_(r[3]), r[4], r[5], r[6], ts(r[7]), ts(r[8]), ts(r[9])] for r in c.execute(
                "SELECT id, login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, atualizado_em, ultimo_login_em "
                "FROM painel_usuario ORDER BY id")]
            permissoes = [list(r) for r in c.execute("SELECT usuario_id, funcao, nivel FROM painel_permissao ORDER BY usuario_id, funcao")]
            auditoria = [list(r[:7]) + [ts(r[7])] for r in c.execute(
                "SELECT id, usuario_id, login, metodo, rota, alvo, status, criado_em FROM painel_auditoria ORDER BY id")]
        finally:
            c.close()
        return {"painel_usuario": usuarios, "painel_permissao": permissoes, "painel_auditoria": auditoria}


# --- orquestração ---

def rodar_lado(fase: str, lado: str, perfil: str, base: Path, jar: Path | None) -> tuple[Lado, dict]:
    db = base.with_name(f"{base.stem}-{perfil.lower()}-{fase}-{lado}.db")
    criar_banco(perfil, db, jar)
    p, porta = subir(lado, perfil, db, jar, db.with_suffix(".log"))
    try:
        l = Lado(lado, perfil, porta, db)
        l.fluxo() if fase == "fluxo" else l.bloqueio()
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
        partes = [k for k in ("status", "corpo", "cab") if x[k] != y[k]]
        desvio = [l.nome for l, pas in ((a, x), (b, y)) if pas["esperado"] is not None and pas["status"] != pas["esperado"]]
        marca = "ok" if not partes else "DIFERENTE(" + ",".join(partes) + ")"
        if partes or desvio or DETALHES:
            print(f"  {marca:<10} {x['status']:>3} {x['nome']}" + ("" if not desvio else f"   !! ESPERADO {x['esperado']} ({'/'.join(desvio)})"))
        if DETALHES:
            print(f"      status={x['status']} corpo={json.dumps(x['corpo'], ensure_ascii=False)[:400]} cab={x['cab']}")
        if partes:
            dif += len(partes)
            for k in partes:
                print(f"      {a.nome}.{k}: {json.dumps(x[k], ensure_ascii=False)[:700]}")
                print(f"      {b.nome}.{k}: {json.dumps(y[k], ensure_ascii=False)[:700]}")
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


def cruzado(perfil: str, base: Path, jar: Path | None) -> int:
    """Fase C: o hash feito por um lado vale no outro (mesmo banco: Python, Java, Python). Conta os passos fora do esperado."""
    db = base.with_name(f"{base.stem}-{perfil.lower()}-cruzado.db")
    criar_banco(perfil, db, jar)
    falhas = 0

    def conferir(nome, status, esperado):
        nonlocal falhas
        marca = "ok" if status == esperado else "DIFERENTE"
        falhas += status != esperado
        print(f"  {marca:<10} {status:>3} {nome}" + ("" if status == esperado else f"   !! ESPERADO {esperado}"))

    def entrar(porta, usuario, senha, origem):
        return pedir(porta, "POST", "/api/auth/login", {"usuario": usuario, "senha": senha}, origem=origem)

    def criar(porta, login):
        s, c, _ = pedir(porta, "POST", "/api/usuarios", {"login": login, "nome": login}, token=token_do_dono(), origem=ip(1, 3))
        return s, c.get("senha_provisoria")

    def trocar(porta, tk, atual, nova, origem):
        return pedir(porta, "POST", "/api/auth/senha", {"senha_atual": atual, "senha_nova": nova}, token=tk, origem=origem)

    # 1. Python cria u1 e u2; u1 troca a própria senha (hash do Python)
    p, porta = subir("python", perfil, db, jar, db.with_suffix(".c1.log"))
    try:
        s, p1 = criar(porta, "cruz.um")
        conferir("python cria cruz.um", s, 201)
        s, p2 = criar(porta, "cruz.dois")
        conferir("python cria cruz.dois", s, 201)
        s, c, _ = entrar(porta, "cruz.um", p1, ip(1, 4))
        conferir("python: cruz.um entra com a provisória (hash do Python)", s, 200)
        s, c, _ = trocar(porta, c.get("token"), p1, "Senha-Do-Python-1", ip(1, 4))
        conferir("python: cruz.um troca a senha (hash do Python)", s, 200)
    finally:
        parar(p)
    # 2. Java confere os hashes do Python, troca uma senha e cria u3
    p, porta = subir("java", perfil, db, jar, db.with_suffix(".c2.log"))
    try:
        s, c, _ = entrar(porta, "cruz.um", "Senha-Do-Python-1", ip(2, 4))
        conferir("java: cruz.um entra com a senha trocada no Python", s, 200)
        s, c, _ = entrar(porta, "cruz.um", p1, ip(2, 4))
        conferir("java: cruz.um com a provisória antiga (401)", s, 401)
        s, c, _ = entrar(porta, "cruz.dois", p2, ip(2, 4))
        conferir("java: cruz.dois entra com a provisória do Python", s, 200)
        s, c, _ = trocar(porta, c.get("token"), p2, "Senha-Do-Java-2", ip(2, 4))
        conferir("java: cruz.dois troca a senha (hash do Java)", s, 200)
        s, p3 = criar(porta, "cruz.tres")
        conferir("java cria cruz.tres", s, 201)
    finally:
        parar(p)
    # 3. Python confere os hashes do Java
    p, porta = subir("python", perfil, db, jar, db.with_suffix(".c3.log"))
    try:
        s, c, _ = entrar(porta, "cruz.dois", "Senha-Do-Java-2", ip(3, 4))
        conferir("python: cruz.dois entra com a senha trocada no Java", s, 200)
        s, c, _ = entrar(porta, "cruz.dois", p2, ip(3, 4))
        conferir("python: cruz.dois com a provisória antiga (401)", s, 401)
        s, c, _ = entrar(porta, "cruz.tres", p3, ip(3, 4))
        conferir("python: cruz.tres entra com a provisória do Java", s, 200)
        s, c, _ = trocar(porta, c.get("token"), p3, "Senha-Do-Python-3", ip(3, 4))
        conferir("python: cruz.tres troca a senha (token emitido pelo Java segue valendo no Python)", s, 200)
    finally:
        parar(p)
    for tentativa in range(10):  # o Windows demora a soltar o -shm do processo morto
        time.sleep(1)
        try:
            c = sqlite3.connect(db, timeout=15)
            formatos = [r[0].split("$")[:4] for r in c.execute("SELECT senha_hash FROM painel_usuario")]
            c.close()
            break
        except sqlite3.OperationalError:
            if tentativa == 9:
                raise
    ok = all(f == ["scrypt", "16384", "8", "1"] for f in formatos)
    print(f"  {'ok' if ok else 'DIFERENTE':<10} formato scrypt$16384$8$1$ em {len(formatos)} hashes")
    return falhas + (0 if ok else 1)


def checar_banco(db: Path):
    r = str(db.resolve()).lower()
    if db.name.lower().startswith("memoria.db") or any(r.startswith(str(x).lower()) for x in (REPO_JAVA.resolve(), REPO_PYTHON)):
        sys.exit("O banco precisa ser um arquivo novo FORA dos dois repos (nunca memoria.db).")


def portas_livres() -> list[int]:
    """Portas de 18300 a 18399 que ainda têm alguém escutando (precisa ser nenhuma no fim)."""
    ocupadas = []
    for porta in PORTAS_RESERVADAS:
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
    ap.add_argument("--detalhes", action="store_true", help="imprime status, corpo e cabeçalhos de cada passo")
    ap.add_argument("--perfil", choices=["PESSOAL", "ATENDIMENTO"], help="só um perfil")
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
    if portas_livres():
        sys.exit(f"Há alguém escutando nas portas reservadas: {portas_livres()}")
    outro = "python2" if args.so_python else "java"
    total = 0
    for perfil in ([args.perfil] if args.perfil else ["PESSOAL", "ATENDIMENTO"]):
        for fase, titulo in (("fluxo", "A. fluxo completo"), ("bloqueio", "B. bloqueio de força bruta")):
            print(f"=== {perfil} — {titulo} ===")
            a, da = rodar_lado(fase, "python", perfil, base, jar)
            b, db_ = rodar_lado(fase, outro, perfil, base, jar)
            b.nome = outro
            total += comparar(a, da, b, db_)
        print(f"=== {perfil} — C. hash entre as duas implementações ===")
        total += cruzado(perfil, base, jar) if not args.so_python else 0
    sobrando = portas_livres()
    print("Portas 18300-18399 ainda escutando:", sobrando or "nenhuma")
    print("TOTAL DIFERENÇAS:", total + len(sobrando))


if __name__ == "__main__":
    main()
