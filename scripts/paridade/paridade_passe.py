"""Paridade Python x Java do passe entre painéis (spec 09): POST /api/auth/passe e POST /api/auth/passe/trocar.

Uso: paridade_passe.py <db> comparar [--so-python] [--jar caminho.jar] [--detalhes]

<db> é um caminho de arquivo (ex.: C:\\Temp\\paridade\\passe.db) numa pasta FORA dos dois repos: o script deriva dele um banco
novo por perfil, fase e lado, migrado pelo Python. Nunca aponte para memoria.db. Portas reservadas: 18900 a 18999 (Python
PESSOAL 18910, Python ATENDIMENTO 18911, Java PESSOAL 18920, Java ATENDIMENTO 18921, subidas com configuração inválida e
migração 18930/18931). Sem Evolution (EVOLUTION_URL aponta para uma porta que ninguém escuta). Tudo sintético: o ambiente é o
do paridade_sessao.py (importado), sem .env, mais PAINEL_MASTER_SECRET, PAINEL_OUTRO_URL e um JWT_SECRET por perfil.

Fases:
  A. a mesma sequência no par Python (PESSOAL+ATENDIMENTO) e no par Java, cada processo no seu banco; compara status, corpo,
     cabeçalhos do contrato e o estado de painel_passe_usado e painel_auditoria;
  B. cruzado: Python PESSOAL -> Java ATENDIMENTO, Java PESSOAL -> Python ATENDIMENTO e os dois do ATENDIMENTO para o PESSOAL;
  C. anti-replay compartilhado: Python ATENDIMENTO e Java ATENDIMENTO no MESMO SQLite;
  D. bloqueio, com servidores novos e o mesmo IP;
  E. configuração: desligado e as configurações inválidas (os dois processos saem sem subir, citando a variável, nunca o valor).

O bloqueio é em memória e o limite global é de 20 falhas por minuto: o servidor de destino é reiniciado a cada 14 falhas
(o banco continua o mesmo). O passe nunca é gravado em arquivo nem impresso (--detalhes imprime só os fatos do passe, e o
texto mascarado como #passe=[passe]).
"""
import argparse, atexit, base64, hashlib, hmac, json, os, re, select, socket, sqlite3, subprocess, sys, tempfile, time
from pathlib import Path

import jwt

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import paridade_sessao as ps  # noqa: E402  (ambiente sintético, comparar, normalização de cabeçalhos)

REPO_JAVA = ps.REPO_JAVA
REPO_PYTHON = ps.REPO_PYTHON
PORTAS = {("python", "PESSOAL"): 18910, ("python", "ATENDIMENTO"): 18911,
          ("java", "PESSOAL"): 18920, ("java", "ATENDIMENTO"): 18921}
PORTA_INVALIDA = {"python": 18930, "java": 18931}
PORTAS_RESERVADAS = range(18900, 18999 + 1)
MESTRE = "segredo-mestre-sintetico-da-paridade-0123456789abcdef"
JWT = {"PESSOAL": "smoke-jwt-secret-0123456789abcdef0123456789abcdef",
       "ATENDIMENTO": "smoke-jwt-secret-atendimento-0123456789abcdef0123"}
URL = {"PESSOAL": "https://pessoal.paridade.invalid", "ATENDIMENTO": "https://atendimento.paridade.invalid"}
OUTRO = {"PESSOAL": "ATENDIMENTO", "ATENDIMENTO": "PESSOAL"}
SENHA_DONO = ps.SENHA_DONO
LIMITE_DE_FALHAS_POR_SERVIDOR = 14
PASSE_INVALIDO = "Passe inválido ou expirado"
BS = chr(92)


# --- processos ---

def ambiente(perfil: str, db: Path, master: str | None = MESTRE, url: str | None = None, jwt_secret: str | None = None) -> dict:
    env = ps.ambiente(perfil, db)
    env["JWT_SECRET"] = jwt_secret if jwt_secret is not None else JWT[perfil]
    env["PAINEL_MASTER_SECRET"] = master if master is not None else ""
    env["PAINEL_OUTRO_URL"] = url if url is not None else URL[OUTRO[perfil]]
    return env


def jar_do_java(args) -> Path | None:
    if args.so_python:
        return None
    jar = Path(args.jar) if args.jar else next(
        (j for j in sorted((REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None)
    if jar is None or not jar.exists():
        sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests ou passe --jar.")
    return jar


class Servidor:
    """Um processo (Python ou Java) de um perfil sobre um banco, numa porta. Reinicia sem mudar o banco."""

    JAR: Path | None = None

    def __init__(self, lado: str, perfil: str, db: Path, porta: int, env: dict | None = None):
        self.lado, self.perfil, self.db, self.porta = lado, perfil, db, porta
        self.env = env or ambiente(perfil, db)
        self.proc: subprocess.Popen | None = None
        self.falhas = 0
        self.log = db.with_suffix(f".{porta}.log")

    @property
    def java(self) -> bool:
        return self.lado == "java"

    def comando(self, porta: int) -> list[str]:
        if self.java:
            return ["java", "-jar", str(Servidor.JAR), f"--server.port={porta}"]
        return [sys.executable, str(AQUI / "subir_python_passe.py")]

    def iniciar(self, esperar: bool = True) -> "Servidor":
        env = dict(self.env)
        if not self.java:
            env["PARIDADE_PORTA"] = str(self.porta)
        saida = open(self.log, "wb")
        self.proc = subprocess.Popen(self.comando(self.porta), env=env, cwd=tempfile.gettempdir(), stdout=saida,
                                     stderr=subprocess.STDOUT)
        ps.PROCESSOS.append(self.proc)
        self.falhas = 0
        if not esperar:
            return self
        limite = time.time() + 120
        while time.time() < limite:
            if self.proc.poll() is not None:
                sys.exit(f"{self.lado} ({self.perfil}) saiu na subida com código {self.proc.returncode}:\n"
                         f"{self.log.read_text(errors='replace')[-1500:]}")
            try:
                if http(self.porta, "GET", "/api/eu", token=dono(self.perfil))[0] == 200:
                    return self
            except OSError:
                pass
            time.sleep(0.5)
        self.parar()
        sys.exit(f"{self.lado} ({self.perfil}) não respondeu em 120 s; log em {self.log}")

    def parar(self):
        if self.proc is not None:
            ps.parar(self.proc)
            self.proc = None

    def reiniciar(self):
        self.parar()
        time.sleep(1)
        self.iniciar()


def apagar_banco(db: Path):
    ps.apagar_banco(db)


def criar_banco(perfil: str, db: Path):
    """O Python migra o banco (e cria o principal); derruba e libera o arquivo."""
    apagar_banco(db)
    s = Servidor("python", perfil, db, PORTA_INVALIDA["python"], ambiente(perfil, db, master="", url="")).iniciar()
    s.parar()
    time.sleep(2)


# --- HTTP cru (sockets): cabeçalhos exatos, corpo em pedaços, Content-Length à vontade ---

def dono(perfil: str, segredo: str | None = None) -> str:
    agora = int(time.time())
    return jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora},
                      segredo or JWT[perfil], algorithm="HS256")


def http(porta: int, metodo: str, caminho: str, corpo: bytes | None = None, token: str | None = None,
         tipo: str | None = "application/json", origem: str = "127.0.0.2", cabecalhos: list[bytes] | None = None,
         pedacos=None, content_length: bytes | None | bool = True, authorization: str | None = None):
    """(status, corpo JSON ou texto, cabeçalhos em minúsculas). `pedacos`: iterável de bytes enviado em chunked.
    `content_length`: True = o certo; None = nenhum; bytes = o valor cru do cabeçalho. Responde antes do fim do envio: para."""
    linhas = [f"{metodo} {caminho} HTTP/1.1".encode(), b"Host: 127.0.0.1", b"Connection: close"]
    if tipo and (corpo is not None or pedacos is not None):
        linhas.append(b"Content-Type: " + tipo.encode())
    if token:
        linhas.append(f"Authorization: Bearer {token}".encode())
    elif authorization is not None:
        linhas.append(b"Authorization: " + authorization.encode("utf-8"))
    if pedacos is not None:
        linhas.append(b"Transfer-Encoding: chunked")
    elif corpo is not None or metodo == "POST":
        if content_length is True:
            linhas.append(b"Content-Length: " + str(len(corpo or b"")).encode())
        elif content_length is not None and content_length is not False:
            linhas.append(b"Content-Length: " + content_length)
    linhas += cabecalhos or []
    cabeca = b"\r\n".join(linhas) + b"\r\n\r\n"
    s = socket.socket()
    s.settimeout(60)
    s.bind((origem, 0))
    s.connect(("127.0.0.1", porta))
    bruto = b""
    try:
        try:
            s.sendall(cabeca)
            if pedacos is not None:
                for p in pedacos:
                    # lê o que já chegou entre um pedaço e outro: um servidor que responde e fecha com o corpo por ler
                    # pode reiniciar a conexão e levar a resposta junto
                    if select.select([s], [], [], 0.002)[0]:
                        bruto += s.recv(65536)
                        break
                    s.sendall(f"{len(p):x}".encode() + b"\r\n" + p + b"\r\n")
                else:
                    s.sendall(b"0\r\n\r\n")
            elif corpo:
                s.sendall(corpo)
        except OSError:
            pass  # o servidor já respondeu e fechou: vale o que chegou
        try:
            while True:
                dados = s.recv(65536)
                if not dados:
                    break
                bruto += dados
        except OSError:
            if not bruto:
                raise
    finally:
        s.close()
    cab, _, resto = bruto.partition(b"\r\n\r\n")
    primeira, *outras = cab.decode("latin-1").split("\r\n")
    status = int(primeira.split(" ", 2)[1])
    heads = {}
    for l in outras:
        k, _, v = l.partition(":")
        heads[k.strip().lower()] = v.strip()
    if heads.get("transfer-encoding", "").lower() == "chunked":
        resto = _sem_chunked(resto)
    try:
        return status, json.loads(resto), heads
    except ValueError:
        return status, resto.decode(errors="replace"), heads


def _sem_chunked(b: bytes) -> bytes:
    saida, i = b"", 0
    while i < len(b):
        j = b.find(b"\r\n", i)
        if j < 0:
            break
        n = int(b[i:j].split(b";")[0].strip() or b"0", 16)
        if n == 0:
            break
        saida += b[j + 2:j + 2 + n]
        i = j + 2 + n + 2
    return saida


# --- passes ---

def b64(b: bytes) -> str:
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


def cru(cabecalho: str, payload: str, segredo: str | None, algoritmo=hashlib.sha256, assinatura: bytes | None = None) -> str:
    """JWT montado à mão: cabeçalho e payload em JSON cru; segredo None = assinatura vazia."""
    base = b64(cabecalho.encode()) + "." + b64(payload.encode())
    if assinatura is None:
        assinatura = b"" if segredo is None else hmac.new(segredo.encode(), base.encode(), algoritmo).digest()
    return base + "." + b64(assinatura)


def dumps(o) -> str:
    return json.dumps(o, separators=(",", ":"))


CAB = '{"alg":"HS256","typ":"JWT"}'


class Fabrica:
    """Gera passes assinados com o segredo mestre e o relógio do momento; cada um com um jti próprio."""

    def __init__(self, origem: str, destino: str):
        self.origem, self.destino, self.n = origem, destino, 0

    def jti(self) -> str:
        self.n += 1
        return f"jtiParidade{self.n:08d}abc"

    def claims(self, **mud) -> dict:
        agora = int(time.time())
        c = {"sub": "admin", "iss": self.origem, "aud": self.destino, "iat": agora, "exp": agora + 60, "jti": self.jti()}
        for k, v in mud.items():
            if v is ...:
                c.pop(k, None)
            else:
                c[k] = v
        return c

    def passe(self, **mud) -> str:
        return cru(CAB, dumps(self.claims(**mud)), MESTRE)

    def cru_claims(self, texto_das_claims: str) -> str:
        return cru(CAB, texto_das_claims, MESTRE)


def forjados(f: Fabrica) -> list[tuple[str, str]]:
    """Os passes que têm de dar 401 genérico. Assinados com o segredo mestre e o relógio do momento."""
    agora = int(time.time())
    out: list[tuple[str, str]] = []

    def add(nome, passe):
        out.append((nome, passe))

    base = lambda **m: dumps(f.claims(**m))
    # alg
    add("alg none", cru('{"alg":"none","typ":"JWT"}', base(), None))
    add("alg None", cru('{"alg":"None","typ":"JWT"}', base(), MESTRE))
    add("alg hs256 minúsculo", cru('{"alg":"hs256","typ":"JWT"}', base(), MESTRE))
    add("alg HS384", cru('{"alg":"HS384","typ":"JWT"}', base(), MESTRE, hashlib.sha384))
    add("alg HS512", cru('{"alg":"HS512","typ":"JWT"}', base(), MESTRE, hashlib.sha512))
    add("alg RS256 com HMAC", cru('{"alg":"RS256","typ":"JWT"}', base(), MESTRE))
    add("alg RS256 com lixo", cru('{"alg":"RS256","typ":"JWT"}', base(), None, assinatura=b"lixo" * 20))
    add("alg ES256", cru('{"alg":"ES256","typ":"JWT"}', base(), None, assinatura=b"x" * 64))
    add("sem alg", cru('{"typ":"JWT"}', base(), MESTRE))
    for rotulo, cab in (("lista", "[]"), ("texto", '"HS256"'), ("null", "null"), ("número", "1")):
        add(f"cabeçalho {rotulo}", cru(cab, base(), MESTRE))
    # segredos
    add("assinado com o JWT do PESSOAL", cru(CAB, base(), JWT["PESSOAL"]))
    add("assinado com o JWT do ATENDIMENTO", cru(CAB, base(), JWT["ATENDIMENTO"]))
    add("segredo vazio", cru(CAB, base(), "", hashlib.sha256))
    add("mestre com espaço", cru(CAB, base(), MESTRE + " "))
    add("mestre truncado", cru(CAB, base(), MESTRE[:-1]))
    add("mestre em maiúsculas", cru(CAB, base(), MESTRE.upper()))
    # estrutura
    ok = f.passe()
    add("sem assinatura (2 segmentos)", ok.rsplit(".", 1)[0])
    add("4 segmentos", ok + ".x")
    cab_, _, ass_ = ok.split(".")
    add("payload trocado", cab_ + "." + b64(base().encode()) + "." + ass_)
    # claims ausentes
    for c in ("sub", "iss", "aud", "iat", "exp", "jti"):
        add(f"sem {c}", f.passe(**{c: ...}))
    # tipos
    add("aud em lista", f.passe(aud=[f.destino]))
    add("iss em lista", f.passe(iss=[f.origem]))
    for rotulo, v in (("texto", '"60"'), ("real", "60.0"), ("booleano", "true"), ("null", "null"), ("10**30", str(10 ** 30)),
                      ("1e400", "1e400")):
        add(f"exp {rotulo}", f.cru_claims(base().replace(f'"exp":{agora + 60}', f'"exp":{v}')))
        add(f"iat {rotulo}", f.cru_claims(base().replace(f'"iat":{agora}', f'"iat":{v}')))
    for rotulo, v in (("número", 123), ("null", None), ("lista", ["admin"])):
        add(f"sub {rotulo}", f.passe(sub=v))
        add(f"jti {rotulo}", f.passe(jti=v))
    # variações
    for v in ("Admin", "admin ", "root", ""):
        add(f"sub {v!r}", f.passe(sub=v))
    for v in ("pessoal", "", f.destino + " ", "OUTRO"):
        add(f"aud {v!r}", f.passe(aud=v))
        add(f"iss {v!r}", f.passe(iss=v))
    for rotulo, v in (("vazio", ""), ("15", "a" * 15), ("65", "a" * 65), ("2000", "a" * 2000), ("barra", "a" * 16 + "/b"),
                      ("mais", "a" * 16 + "+b"), ("igual", "a" * 16 + "=="), ("quebra", "a" * 16 + "\n"), ("nulo", "a" * 16 + "\u0000"),
                      ("unicode", "ááááááááááááááááá"), ("emoji", "😀" * 16), ("sql", "a'); DROP TABLE painel_passe_usado; --"),
                      ("espaços", " " * 20)):
        add(f"jti {rotulo}", f.passe(jti=v))
    # tempo
    add("um ano de validade", f.passe(exp=agora + 365 * 86400))
    add("exp == iat", f.passe(iat=agora + 5, exp=agora + 5))
    add("exp < iat", f.passe(iat=agora + 5, exp=agora + 3))
    add("61 s de validade", f.passe(iat=agora, exp=agora + 61))
    add("iat 1 h no futuro", f.passe(iat=agora + 3600, exp=agora + 3660))
    add("zero", f.passe(iat=0, exp=0))
    add("negativo", f.passe(iat=-5, exp=-1))
    # payload que não é objeto
    add("payload lista", cru(CAB, "[1,2]", MESTRE))
    add("payload texto", cru(CAB, '"admin"', MESTRE))
    # formatos
    add("só pontos", "...")
    add("texto qualquer", "isto nao e um passe")
    add("espaços", "   ")
    add("prefixo Bearer", "Bearer " + ok)
    add("espaço em volta", " " + f.passe() + " ")
    add("base64 inválido", "@@@.@@@.@@@")
    add("unicode", "ç.ç.ç")
    return out


# --- a sequência ---

def fatos_do_passe(passe: str, origem: str) -> dict:
    """O passe emitido, decodificado: tudo que é contrato e nada do que é sorteio ou relógio."""
    try:
        h, p, s = passe.split(".")
        pad = lambda x: x + "=" * (-len(x) % 4)
        cab = base64.urlsafe_b64decode(pad(h))
        claims = json.loads(base64.urlsafe_b64decode(pad(p)), object_pairs_hook=lambda kv: kv)
        d = dict(claims)
        sig = hmac.new(MESTRE.encode(), f"{h}.{p}".encode(), hashlib.sha256).digest()
        jti = d.get("jti", "")
        return {"cabecalho": cab.decode(), "ordem": [k for k, _ in claims], "sub": d.get("sub"), "iss": d.get("iss"),
                "aud": d.get("aud"), "dur": d["exp"] - d["iat"], "iat_agora": abs(d["iat"] - time.time()) <= 5,
                "jti_22": bool(re.fullmatch(r"[A-Za-z0-9_-]{22}", jti)), "jti_16_bytes": len(base64.urlsafe_b64decode(pad(jti))) == 16,
                "assinatura_ok": hmac.compare_digest(sig, base64.urlsafe_b64decode(pad(s))), "origem_esperada": d.get("iss") == origem}
    except Exception as e:  # noqa: BLE001
        return {"passe_ilegivel": type(e).__name__}


def claims_do_token(tok: str, segredo: str) -> dict:
    try:
        c = jwt.decode(tok, segredo, algorithms=["HS256"], options={"verify_exp": False, "verify_iat": False})
    except Exception as e:  # noqa: BLE001
        return {"token_invalido": type(e).__name__}
    return {"sub": c.get("sub"), "dur": ps.q10(c["exp"] - c["iat"]), "chaves": sorted(c.keys())}


class Lado:
    """Uma execução da sequência da fase A contra um par PESSOAL+ATENDIMENTO."""

    def __init__(self, nome: str, P: Servidor, A: Servidor):
        self.nome, self.P, self.A = nome, P, A
        self.srv = {"PESSOAL": P, "ATENDIMENTO": A}
        self.passos: list[dict] = []
        self.n_ip = 0
        self.fab = {"PESSOAL": Fabrica("PESSOAL", "ATENDIMENTO"), "ATENDIMENTO": Fabrica("ATENDIMENTO", "PESSOAL")}

    def ip(self) -> str:
        self.n_ip += 1
        return f"127.9.{self.n_ip // 250}.{self.n_ip % 250 + 2}"

    def _norm(self, srv: Servidor, corpo):
        if isinstance(corpo, dict) and "token" in corpo:
            tok = corpo["token"]
            exp = None
            try:
                exp = jwt.decode(tok, JWT[srv.perfil], algorithms=["HS256"], options={"verify_exp": False, "verify_iat": False})["exp"]
            except Exception:  # noqa: BLE001
                pass
            from datetime import datetime
            ok = exp is not None and corpo.get("expira_em", "").endswith("Z") and \
                datetime.fromisoformat(corpo["expira_em"].replace("Z", "+00:00")).timestamp() == exp
            return {"token": claims_do_token(tok, JWT[srv.perfil]), "expira_em": "ok" if ok else f"DIFERE: {corpo.get('expira_em')}",
                    "chaves": sorted(corpo.keys())}
        if isinstance(corpo, dict) and "url" in corpo:
            url = corpo["url"]
            base = URL[OUTRO[srv.perfil]] + "/admin/entrar#passe="
            passe = url[len(base):] if url.startswith(base) else ""
            return {"chaves": sorted(corpo.keys()), "prefixo_ok": url.startswith(base), "sem_query": "?" not in url.split("#")[0],
                    "passe": fatos_do_passe(passe, srv.perfil)}
        return corpo

    def chamar(self, nome, srv: Servidor, metodo, caminho, *, esperado=None, so_status=False, **kw):
        kw.setdefault("origem", self.ip())
        status, corpo, cab = http(srv.porta, metodo, caminho, **kw)
        if status == 401 and caminho.endswith("/trocar"):
            srv.falhas += 1
        self.passos.append({"nome": nome, "status": status, "corpo": None if so_status else self._norm(srv, corpo),
                            "cab": {} if so_status else ps.cabecalhos_do_contrato(cab), "esperado": esperado})
        return status, corpo

    def reservar(self, srv: Servidor, n: int = 1):
        """O limite global do bloqueio é de 20 falhas por minuto: reinicia o destino antes de estourar."""
        if srv.falhas + n > LIMITE_DE_FALHAS_POR_SERVIDOR:
            srv.reiniciar()

    # emitir/trocar

    def emitir(self, nome, perfil, esperado=200, **kw):
        s = self.srv[perfil]
        status, corpo = self.chamar(nome, s, "POST", "/api/auth/passe", token=kw.pop("token", dono(perfil)), esperado=esperado, **kw)
        if status == 200 and isinstance(corpo, dict):
            return corpo["url"].split("#passe=", 1)[1]
        return None

    def trocar(self, nome, perfil, passe, esperado=None, bruto=None, tipo="application/json", **kw):
        s = self.srv[perfil]
        self.reservar(s)
        if bruto is None:
            bruto = json.dumps({"passe": passe}).encode()
        return self.chamar(nome, s, "POST", "/api/auth/passe/trocar", corpo=bruto, tipo=tipo, esperado=esperado, **kw)

    # ---- fase A
    def fluxo(self):
        P, A = "PESSOAL", "ATENDIMENTO"
        em = self.emitir
        # emitir num lado e trocar no outro, e o contrário
        p = em("emitir no PESSOAL", P)
        _, sess = self.trocar("trocar no ATENDIMENTO", A, p, esperado=200)
        self.chamar("status do ATENDIMENTO com a sessão nova", self.A, "GET", "/api/status", token=sess["token"], esperado=200)
        self.chamar("sessão do ATENDIMENTO não vale no PESSOAL", self.P, "GET", "/api/status", token=sess["token"], esperado=401)
        self.trocar("replay (401)", A, p, esperado=401)
        self.trocar("replay de novo (401)", A, p, esperado=401)
        p2 = em("emitir no ATENDIMENTO", A)
        _, sess2 = self.trocar("trocar no PESSOAL", P, p2, esperado=200)
        self.chamar("status do PESSOAL com a sessão nova", self.P, "GET", "/api/status", token=sess2["token"], esperado=200)
        p3 = em("emitir no PESSOAL (para o próprio)", P)
        self.trocar("o próprio perfil recusa", P, p3, esperado=401)
        self.trocar("o passe recusado no próprio perfil ainda vale no outro", A, p3, esperado=200)
        # sessão como passe, passe como Bearer
        self.trocar("token do dono do ATENDIMENTO como passe", A, dono(A), esperado=401)
        self.trocar("token do dono do PESSOAL como passe", A, dono(P), esperado=401)
        self.trocar("token do próprio trocar como passe", A, sess["token"], esperado=401)
        self.trocar("passe com claims certas assinado com o JWT_SECRET", A, cru(CAB, dumps(self.fab[P].claims()), JWT[A]), esperado=401)
        pb = self.fab[P].passe()
        for rota, metodo, srv in (("/api/status", "GET", self.A), ("/api/agentes", "GET", self.A), ("/api/conversas", "GET", self.A),
                                  ("/api/auth/passe", "POST", self.P)):
            self.chamar(f"passe como Bearer em {metodo} {rota}", srv, metodo, rota, token=pb, esperado=401)
        self.trocar("o passe usado como Bearer não foi gasto (200)", A, pb, esperado=200)
        pl = self.fab[P].passe()
        self.trocar("Bearer lixo junto não atrapalha", A, pl, esperado=200, authorization="Bearer lixo")
        # emitir recusado
        agora = int(time.time())
        cabs = [("sem cabeçalho", None), ("vazio", ""), ("Bearer sem token", "Bearer"), ("Bearer com espaço", "Bearer "),
                ("Basic", "Basic YWRtaW46eA=="),
                ("vencido", "Bearer " + jwt.encode({"sub": "admin", "iat": agora - 100, "exp": agora - 5}, JWT[P], algorithm="HS256")),
                ("segredo errado", "Bearer " + jwt.encode({"sub": "admin", "exp": agora + 600}, "x" * 40, algorithm="HS256")),
                ("assinado com o segredo mestre", "Bearer " + jwt.encode({"sub": "admin", "exp": agora + 600}, MESTRE, algorithm="HS256")),
                ("sub estranho", "Bearer " + jwt.encode({"sub": "root", "exp": agora + 600}, JWT[P], algorithm="HS256")),
                ("sem sub", "Bearer " + jwt.encode({"exp": agora + 600}, JWT[P], algorithm="HS256")),
                ("sem exp", "Bearer " + jwt.encode({"sub": "admin"}, JWT[P], algorithm="HS256")),
                ("HS512", "Bearer " + jwt.encode({"sub": "admin", "exp": agora + 600}, JWT[P] * 2, algorithm="HS512")),
                ("lixo", "Bearer lixo"), ("a.b.c", "Bearer a.b.c"),
                ("alg none", "Bearer " + cru('{"alg":"none","typ":"JWT"}', dumps({"sub": "admin", "exp": agora + 600}), None)),
                ("sessão do ATENDIMENTO no PESSOAL", "Bearer " + dono(A))]
        for rotulo, h in cabs:
            self.chamar(f"emitir 401: {rotulo}", self.P, "POST", "/api/auth/passe", authorization=h, esperado=401)
        em("emitir com corpo lixo (200)", P, corpo=b"lixo nao e json")
        em("emitir com JSON inválido (200)", P, corpo=b'{"x":')
        self.chamar("emitir GET (405)", self.P, "GET", "/api/auth/passe", token=dono(P), esperado=405)
        # usuário do painel: 403
        self._usuario()
        # trocar: sem tipo, text/plain, campo extra, formulário
        for nome, tipo, corpo_fn in (("campo extra", "application/json", lambda x: json.dumps({"passe": x, "senha": "x", "admin": True})),
                                     ("text/plain", "text/plain", lambda x: json.dumps({"passe": x})),
                                     ("sem Content-Type", None, lambda x: json.dumps({"passe": x})),
                                     ("formulário", "application/x-www-form-urlencoded", lambda x: json.dumps({"passe": x}))):
            px = self.fab[P].passe()
            self.trocar(f"trocar {nome} (200)", A, px, esperado=200, bruto=corpo_fn(px).encode(), tipo=tipo)
        # relógio (margens contra a virada do segundo: o servidor lê o relógio depois de nós)
        agora = int(time.time())
        f = self.fab[P]
        for nome, mud, esp in (("idade 0", dict(iat=agora, exp=agora + 60), 200), ("idade 58", dict(iat=agora - 58, exp=agora + 2), 200),
                               ("idade 60 (vencido)", dict(iat=agora - 60, exp=agora), 401),
                               ("idade 61", dict(iat=agora - 61, exp=agora - 1), 401), ("idade 3600", dict(iat=agora - 3600, exp=agora - 3540), 401),
                               ("iat adiantado 1", dict(iat=agora + 1, exp=agora + 61), 200), ("iat adiantado 29", dict(iat=agora + 29, exp=agora + 89), 200),
                               ("iat adiantado 30", dict(iat=agora + 30, exp=agora + 90), 200), ("iat adiantado 32", dict(iat=agora + 32, exp=agora + 92), 401),
                               ("iat adiantado 90", dict(iat=agora + 90, exp=agora + 150), 401),
                               ("validade 1", dict(iat=agora, exp=agora + 1 + 1), 200), ("validade 60", dict(iat=agora, exp=agora + 60), 200),
                               ("validade 61", dict(iat=agora, exp=agora + 61), 401), ("validade 0", dict(iat=agora + 5, exp=agora + 5), 401),
                               ("validade -1", dict(iat=agora + 5, exp=agora + 4), 401)):
            self.trocar(f"relógio: {nome}", A, f.passe(**mud), esperado=esp)
        # os forjados e o controle
        for nome, passe in forjados(self.fab[P]):
            self.trocar(f"forjado: {nome}", A, passe, esperado=401)
        self.trocar("controle dos forjados (200)", A, self.fab[P].passe(), esperado=200)
        # corpos
        self._corpos()

    def _usuario(self):
        P = "PESSOAL"
        s = self.P
        ip = self.ip()
        st, c, _ = http(s.porta, "POST", "/api/usuarios", json.dumps({"login": "usuario.passe", "nome": "U", "permissoes": {"logs": "ver"}}).encode(),
                        token=dono(P), origem=ip)
        prov = c.get("senha_provisoria") if isinstance(c, dict) else None
        st, c, _ = http(s.porta, "POST", "/api/auth/login", json.dumps({"usuario": "usuario.passe", "senha": prov}).encode(), origem=ip)
        tok = c.get("token") if isinstance(c, dict) else None
        self.chamar("usuário com troca de senha pendente: emitir (403)", s, "POST", "/api/auth/passe", token=tok, esperado=403)
        st, c, _ = http(s.porta, "POST", "/api/auth/senha", json.dumps({"senha_atual": prov, "senha_nova": "Senha-Do-Usuario-1"}).encode(), token=tok, origem=ip)
        tok2 = c.get("token") if isinstance(c, dict) else None
        self.chamar("usuário: emitir (403 master)", s, "POST", "/api/auth/passe", token=tok2, esperado=403)

    def _corpos(self):
        A = "ATENDIMENTO"
        casos = json.loads((REPO_JAVA / "src/test/resources/passe/jiter-casos.json").read_text(encoding="utf-8"))
        for c in casos:
            bruto = base64.b64decode(c["corpo"])
            if len(bruto) > 4096 and c["status"] != 422:
                pass
            self.trocar(f"jiter: {c['nome']}", A, None, bruto=bruto, esperado=c["status"])
        self.trocar("corpo de 4096 bytes", A, "a" * 4000)
        self.trocar("corpo de 4097 bytes", A, None, bruto=b'{"passe":"' + b"a" * 4087 + b'"}', esperado=422)
        self.trocar("corpo de 64 KB", A, None, bruto=b"a" * 65536, esperado=422)
        s = self.A
        self.chamar("10 MB chunked (422)", s, "POST", "/api/auth/passe/trocar",
                    pedacos=(b'{"passe":"' if i == 0 else b"a" * 16384 for i in range(640)), esperado=422)
        for rotulo, valor in (("²", "²".encode("latin-1", "replace")), ("¹²³", "¹²³".encode("latin-1", "replace")), ("5000 dígitos", b"9" * 5000),
                              ("-1", b"-1"), ("1e3", b"1e3"), ("espaço 10", b" 10"), ("0x10", b"0x10"), ("vazio", b"")):
            self.chamar(f"Content-Length {rotulo} (só o status)", s, "POST", "/api/auth/passe/trocar", corpo=b'{"passe":"x"}',
                        content_length=valor, so_status=True)


def dump(L_P: Servidor, L_A: Servidor) -> dict:
    """painel_passe_usado e painel_auditoria dos dois bancos, sem o que o sorteio e o relógio geram."""
    time.sleep(1.2)  # a auditoria é gravada depois da resposta
    saida = {}
    for rotulo, srv in (("PESSOAL", L_P), ("ATENDIMENTO", L_A)):
        c = sqlite3.connect(srv.db, timeout=15)
        try:
            saida[f"{rotulo}.painel_passe_usado"] = sorted(
                ["<jti ok>" if re.fullmatch(r"[A-Za-z0-9_-]{16,64}", r[0]) else r[0], "<ts>" if r[1] else None]
                for r in c.execute("SELECT jti, usado_em FROM painel_passe_usado"))
            saida[f"{rotulo}.colunas_painel_passe_usado"] = [r[1] for r in c.execute("PRAGMA table_info(painel_passe_usado)")]
            saida[f"{rotulo}.painel_auditoria"] = [list(r[:7]) + ["<ts>"] for r in c.execute(
                "SELECT id, usuario_id, login, metodo, rota, alvo, status, criado_em FROM painel_auditoria ORDER BY id")]
        finally:
            c.close()
    return saida


def par(lado: str, base: Path, jar) -> tuple[Servidor, Servidor]:
    dbs = {}
    for perfil in ("PESSOAL", "ATENDIMENTO"):
        db = base.with_name(f"{base.stem}-A-{lado}-{perfil.lower()}.db")
        criar_banco(perfil, db)
        dbs[perfil] = db
    P = Servidor(lado, "PESSOAL", dbs["PESSOAL"], PORTAS[(lado, "PESSOAL")]).iniciar()
    A = Servidor(lado, "ATENDIMENTO", dbs["ATENDIMENTO"], PORTAS[(lado, "ATENDIMENTO")]).iniciar()
    return P, A


def fase_a(base: Path, jar, so_python: bool) -> int:
    print("=== A. a mesma sequência no par Python e no par Java ===")
    lados = []
    for lado, nome in (("python", "python"), ("python" if so_python else "java", "python2" if so_python else "java")):
        P, A = par(lado, base, jar)
        try:
            L = Lado(nome, P, A)
            L.fluxo()
            d = dump(P, A)
        finally:
            P.parar()
            A.parar()
        lados.append((L, d))
        total = len(L.passos)
        print(f"  {nome}: {total} passos")
    (a, da), (b, db_) = lados
    return ps.comparar(a, da, b, db_)


# --- B. cruzado ---

def fase_b(base: Path, jar) -> int:
    print("=== B. cruzado: o passe de um lado vale no outro ===")
    srv = {}
    for lado in ("python", "java"):
        for perfil in ("PESSOAL", "ATENDIMENTO"):
            db = base.with_name(f"{base.stem}-B-{lado}-{perfil.lower()}.db")
            criar_banco(perfil, db)
            srv[(lado, perfil)] = Servidor(lado, perfil, db, PORTAS[(lado, perfil)]).iniciar()
    falhas = 0
    try:
        for i, (lo, po, ld, pd) in enumerate((("python", "PESSOAL", "java", "ATENDIMENTO"), ("java", "PESSOAL", "python", "ATENDIMENTO"),
                                              ("python", "ATENDIMENTO", "java", "PESSOAL"), ("java", "ATENDIMENTO", "python", "PESSOAL"))):
            o, d = srv[(lo, po)], srv[(ld, pd)]
            ip = f"127.9.200.{i + 2}"
            st, c, _ = http(o.porta, "POST", "/api/auth/passe", token=dono(po), origem=ip)
            passe = c["url"].split("#passe=", 1)[1] if st == 200 and isinstance(c, dict) else ""
            st2, c2, _ = http(d.porta, "POST", "/api/auth/passe/trocar", json.dumps({"passe": passe}).encode(), origem=ip)
            st3 = 0
            if st2 == 200 and isinstance(c2, dict):
                st3, c3, _ = http(d.porta, "GET", "/api/status", token=c2["token"], origem=ip)
                perfil_ok = isinstance(c3, dict) and c3.get("perfil") == pd
            else:
                perfil_ok = False
            ok = st == 200 and st2 == 200 and st3 == 200 and perfil_ok
            falhas += not ok
            print(f"  {'ok' if ok else 'DIFERENTE':<10} {lo} {po} -> {ld} {pd}: emitir {st}, trocar {st2}, status da sessão {st3}"
                  + ("" if ok else "   !! ESPERADO 200/200/200"))
    finally:
        for s in srv.values():
            s.parar()
    return falhas


# --- C. anti-replay compartilhado ---

def fase_c(base: Path, jar) -> int:
    print("=== C. anti-replay compartilhado: Python e Java ATENDIMENTO no mesmo SQLite ===")
    dbp = base.with_name(f"{base.stem}-C-pessoal.db")
    dba = base.with_name(f"{base.stem}-C-atendimento.db")
    criar_banco("PESSOAL", dbp)
    criar_banco("ATENDIMENTO", dba)
    P = Servidor("python", "PESSOAL", dbp, PORTAS[("python", "PESSOAL")]).iniciar()
    Apy = Servidor("python", "ATENDIMENTO", dba, PORTAS[("python", "ATENDIMENTO")]).iniciar()
    Aj = Servidor("java", "ATENDIMENTO", dba, PORTAS[("java", "ATENDIMENTO")]).iniciar()
    falhas = 0
    try:
        for i, (primeiro, segundo) in enumerate(((Apy, Aj), (Aj, Apy))):
            ip = f"127.9.201.{i + 2}"
            st, c, _ = http(P.porta, "POST", "/api/auth/passe", token=dono("PESSOAL"), origem=ip)
            passe = c["url"].split("#passe=", 1)[1]
            corpo = json.dumps({"passe": passe}).encode()
            s1 = http(primeiro.porta, "POST", "/api/auth/passe/trocar", corpo, origem=ip)[0]
            s2 = http(segundo.porta, "POST", "/api/auth/passe/trocar", corpo, origem=ip)[0]
            ok = (s1, s2) == (200, 401)
            falhas += not ok
            print(f"  {'ok' if ok else 'DIFERENTE':<10} trocado no {primeiro.lado} ({s1}) e depois no {segundo.lado} ({s2})"
                  + ("" if ok else "   !! ESPERADO 200 e 401"))
        time.sleep(1)
        c = sqlite3.connect(dba, timeout=15)
        n = c.execute("SELECT count(*) FROM painel_passe_usado").fetchone()[0]
        c.close()
        ok = n == 2
        falhas += not ok
        print(f"  {'ok' if ok else 'DIFERENTE':<10} {n} linhas em painel_passe_usado (esperado 2, uma por passe)")
    finally:
        for s in (P, Apy, Aj):
            s.parar()
    return falhas


# --- D. bloqueio ---

class LadoD:
    def __init__(self, nome):
        self.nome, self.passos = nome, []

    def reg(self, nome, r, esperado=None):
        st, corpo, cab = r
        if isinstance(corpo, dict) and "token" in corpo:
            # a sessão em si é conferida na fase A; aqui só importa que saiu
            corpo = {"token": "<token>", "chaves": sorted(corpo.keys())}
        self.passos.append({"nome": nome, "status": st, "corpo": corpo, "cab": ps.cabecalhos_do_contrato(cab), "esperado": esperado})


def fase_d(base: Path, jar, so_python: bool) -> int:
    print("=== D. bloqueio, com servidores novos e o mesmo IP ===")
    lados = []
    for lado, nome in (("python", "python"), ("python" if so_python else "java", "python2" if so_python else "java")):
        dbp = base.with_name(f"{base.stem}-D-{nome}-pessoal.db")
        dba = base.with_name(f"{base.stem}-D-{nome}-atendimento.db")
        criar_banco("PESSOAL", dbp)
        criar_banco("ATENDIMENTO", dba)
        P = Servidor(lado, "PESSOAL", dbp, PORTAS[(lado, "PESSOAL")]).iniciar()
        A = Servidor(lado, "ATENDIMENTO", dba, PORTAS[(lado, "ATENDIMENTO")]).iniciar()
        L = LadoD(nome)
        fab = Fabrica("PESSOAL", "ATENDIMENTO")
        try:
            def passe():
                st, c, _ = http(P.porta, "POST", "/api/auth/passe", token=dono("PESSOAL"), origem="127.9.210.1")
                return c["url"].split("#passe=", 1)[1]

            def trocar(porta, texto, ip, bruto=None):
                return http(porta, "POST", "/api/auth/passe/trocar", bruto if bruto is not None else json.dumps({"passe": texto}).encode(), origem=ip)

            ip = "127.9.211.2"
            for i in range(5):
                L.reg(f"recusa {i + 1}", trocar(A.porta, "lixo", ip), 401)
            L.reg("sexta recusa (429)", trocar(A.porta, "lixo", ip), 429)
            L.reg("passe válido bloqueado (429)", trocar(A.porta, passe(), ip), 429)
            L.reg("login do dono com a senha certa (429)", http(A.porta, "POST", "/api/auth/login", json.dumps({"senha": SENHA_DONO}).encode(), origem=ip), 429)
            L.reg("10 MB bloqueado (429)", http(A.porta, "POST", "/api/auth/passe/trocar", pedacos=(b"a" * 16384 for _ in range(640)), origem=ip), 429)
            L.reg("outro IP ainda passa (200)", trocar(A.porta, passe(), "127.9.211.3"), 200)
            A.reiniciar()
            for i in range(20):
                L.reg(f"IP {i + 1} falha", trocar(A.porta, "lixo", f"127.9.212.{i + 2}"), 401)
            L.reg("21º IP bloqueado (429)", trocar(A.porta, passe(), "127.9.212.50"), 429)
            # 3 senhas erradas + 2 passes ruins bloqueiam (login e passe somam)
            A.reiniciar()
            ip = "127.9.213.2"
            for i in range(3):
                L.reg(f"senha errada {i + 1}", http(A.porta, "POST", "/api/auth/login", json.dumps({"senha": "errada"}).encode(), origem=ip), 401)
            for i in range(2):
                L.reg(f"passe ruim {i + 1}", trocar(A.porta, "lixo", ip), 401)
            L.reg("depois de 3+2 (429)", trocar(A.porta, passe(), ip), 429)
        finally:
            P.parar()
            A.parar()
        lados.append((L, {}))
        print(f"  {nome}: {len(L.passos)} passos")
    (a, da), (b, db_) = lados
    return ps.comparar(a, da, b, db_)


# --- E. configuração ---

INVALIDAS = [  # (segredo, url, variável citada)
    (MESTRE, "", "PAINEL_MASTER_SECRET"), (MESTRE, "   ", "PAINEL_MASTER_SECRET"),
    ("", "https://atendimento.exemplo.invalid", "PAINEL_OUTRO_URL"), ("   ", "https://atendimento.exemplo.invalid", "PAINEL_OUTRO_URL"),
    ("s" * 31, "https://atendimento.exemplo.invalid", "PAINEL_MASTER_SECRET"),
    ("  " + "s" * 31 + "  ", "https://atendimento.exemplo.invalid", "PAINEL_MASTER_SECRET"),
    (JWT["PESSOAL"], "https://atendimento.exemplo.invalid", "PAINEL_MASTER_SECRET"),
    (" " + JWT["PESSOAL"] + "\n", "https://atendimento.exemplo.invalid", "PAINEL_MASTER_SECRET"),
    (MESTRE, "ftp://painel.exemplo.invalid", "PAINEL_OUTRO_URL"), (MESTRE, "javascript:alert(1)//", "PAINEL_OUTRO_URL"),
    (MESTRE, "atendimento.exemplo.invalid", "PAINEL_OUTRO_URL"), (MESTRE, "//atendimento.exemplo.invalid", "PAINEL_OUTRO_URL"),
    (MESTRE, "https://", "PAINEL_OUTRO_URL"), (MESTRE, "http:/atendimento.exemplo.invalid", "PAINEL_OUTRO_URL"),
    (MESTRE, "https://atendimento.exemplo.invalid/?x=1", "PAINEL_OUTRO_URL"), (MESTRE, "https://atendimento.exemplo.invalid#frag", "PAINEL_OUTRO_URL"),
    (MESTRE, "https://atendimento exemplo.invalid", "PAINEL_OUTRO_URL"), (MESTRE, "https://[::1", "PAINEL_OUTRO_URL"),
    (MESTRE, "data:text/html,<script>", "PAINEL_OUTRO_URL"), ("ç" * 15 + "x", "https://atendimento.exemplo.invalid", "PAINEL_MASTER_SECRET"),
]


def fase_e(base: Path, jar, so_python: bool) -> int:
    print("=== E. configuração: desligado e inválida ===")
    falhas = 0
    # desligado: 404 nas duas rotas, outro_painel false, 10 trocas que não bloqueiam o login
    lados = []
    for lado, nome in (("python", "python"), ("python" if so_python else "java", "python2" if so_python else "java")):
        L = LadoD(nome)
        dbp = base.with_name(f"{base.stem}-E-{nome}-pessoal.db")
        criar_banco("PESSOAL", dbp)
        P = Servidor(lado, "PESSOAL", dbp, PORTAS[(lado, "PESSOAL")], ambiente("PESSOAL", dbp, master="", url="")).iniciar()
        try:
            ip = "127.9.220.2"
            L.reg("status: outro_painel false", http(P.porta, "GET", "/api/status", token=dono("PESSOAL"), origem=ip), 200)
            L.reg("emitir (404)", http(P.porta, "POST", "/api/auth/passe", token=dono("PESSOAL"), origem=ip), 404)
            valido = Fabrica("ATENDIMENTO", "PESSOAL").passe()
            for i in range(10):
                L.reg(f"trocar {i + 1} desligado (404)", http(P.porta, "POST", "/api/auth/passe/trocar", json.dumps({"passe": valido}).encode(), origem=ip), 404)
            L.reg("10 MB desligado (404)", http(P.porta, "POST", "/api/auth/passe/trocar", pedacos=(b"a" * 16384 for _ in range(640)), origem=ip), 404)
            L.reg("login do dono continua 200", http(P.porta, "POST", "/api/auth/login", json.dumps({"senha": SENHA_DONO}).encode(), origem=ip), 200)
            for p in L.passos:
                if isinstance(p["corpo"], dict) and "token" in p["corpo"]:
                    p["corpo"] = {"token": "<token>"}
                if isinstance(p["corpo"], dict) and "evolution" in p["corpo"]:
                    p["corpo"] = {"outro_painel": p["corpo"].get("outro_painel"), "perfil": p["corpo"].get("perfil"),
                                  "sem_url_nem_painel": "PAINEL" not in json.dumps(p["corpo"]) and "invalid" not in json.dumps(p["corpo"])}
        finally:
            P.parar()
        lados.append((L, {}))
    (a, da), (b, db_) = lados
    falhas += ps.comparar(a, da, b, db_)
    # inválidas: os dois processos saem sem subir
    for segredo, url, variavel in INVALIDAS:
        for lado in ("python",) if so_python else ("python", "java"):
            db = base.with_name(f"{base.stem}-E-invalida-{lado}.db")
            criar_banco("PESSOAL", db) if not db.exists() else None
            s = Servidor(lado, "PESSOAL", db, PORTA_INVALIDA[lado], ambiente("PESSOAL", db, master=segredo, url=url)).iniciar(esperar=False)
            try:
                s.proc.wait(90)
                saiu = s.proc.returncode != 0
            except subprocess.TimeoutExpired:
                saiu = False
            saida = s.log.read_text(encoding="utf-8", errors="replace")
            s.parar()
            cita = variavel in saida
            vazou = [v for v in (segredo.strip(), url.strip(), JWT["PESSOAL"]) if len(v) >= 8 and v not in ("https://", "http://") and v in saida]
            ok = saiu and cita and not vazou
            falhas += not ok
            if not ok:
                print(f"  DIFERENTE  {lado} segredo={len(segredo)} chars url={url[:12]!r}: saiu={saiu} cita {variavel}={cita} vazou={len(vazou)} valor(es)")
    print(f"  {len(INVALIDAS)} configurações inválidas x {1 if so_python else 2} processos conferidos, {falhas} falhas (incluindo o desligado)")
    return falhas


# --- orquestração ---

def checar_banco(db: Path):
    r = str(db.resolve()).lower()
    if db.name.lower().startswith("memoria.db") or any(r.startswith(str(x).lower()) for x in (REPO_JAVA.resolve(), REPO_PYTHON)):
        sys.exit("O banco precisa ser um arquivo novo FORA dos dois repos (nunca memoria.db).")


def ocupadas() -> list[int]:
    saida = []
    for porta in PORTAS_RESERVADAS:
        s = socket.socket()
        s.settimeout(0.2)
        try:
            if s.connect_ex(("127.0.0.1", porta)) == 0:
                saida.append(porta)
        finally:
            s.close()
    return saida


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("db")
    ap.add_argument("acao", choices=["comparar"])
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true", help="imprime status, corpo e cabeçalhos de cada passo")
    ap.add_argument("--fases", default="ABCDE", help="só algumas fases (ex.: AB)")
    args = ap.parse_args()
    ps.DETALHES = args.detalhes
    base = Path(args.db)
    checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = jar_do_java(args)
    Servidor.JAR = jar
    if ocupadas():
        sys.exit(f"Há alguém escutando nas portas reservadas: {ocupadas()}")
    total = 0
    if "A" in args.fases:
        total += fase_a(base, jar, args.so_python)
    if "B" in args.fases and not args.so_python:
        total += fase_b(base, jar)
    if "C" in args.fases and not args.so_python:
        total += fase_c(base, jar)
    if "D" in args.fases:
        total += fase_d(base, jar, args.so_python)
    if "E" in args.fases:
        total += fase_e(base, jar, args.so_python)
    sobrando = ocupadas()
    print("Portas 18900-18999 ainda escutando:", sobrando or "nenhuma")
    print("TOTAL DIFERENÇAS:", total + len(sobrando))


if __name__ == "__main__":
    main()
