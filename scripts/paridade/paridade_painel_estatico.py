"""Paridade Python x Java do painel estático (spec 18b, D14): GET /, GET /admin e GET /admin/** (o build do Angular).

Uso: paridade_painel_estatico.py <db> comparar [--so-python] [--jar caminho.jar] [--detalhes] [--raiz-python <extração>]

<db> é um caminho de arquivo (ex.: C:\\Temp\\par18b\\painel.db) numa pasta FORA dos dois repos: o script deriva dele um banco novo por
lado, migrado pelo Python (o Java exige o schema na versão 17), e uma pasta static/ sintética ao lado dele. Portas reservadas: 19800 a
19899 (Python 19810, Java 19820). A raiz do Python é a extração do commit 2615734 (--raiz-python ou ASSISTENTE_PY_RAIZ), nunca o working
tree do repo Python. Tudo sintético, sem .env e sem Evolution (EVOLUTION_URL aponta para uma porta que ninguém escuta).

Os dois lados sobem com a MESMA pasta static/ (index.html e arquivos .js, .css, .svg, .woff2, .ico, .map, .json, .webmanifest e um
sem extensão), mais um segredo.txt e uma pasta staticx/ ao lado dela, que nunca podem vazar. O Python lê a pasta pelo
subir_python_painel_estatico.py (troca main.PASTA_PAINEL); o Java, por PAINEL_DIR.

Compara GET, HEAD, POST, PUT e DELETE de /, /admin, /admin/, de cada arquivo, dos deep links e das TRAVESSIAS do
tests/painel/test_painel_api.py da extração (lidas de lá, não copiadas). Em cada resposta: status, Location, Content-Type,
Cache-Control, Content-Length e os bytes do corpo (no Content-Type, o espaço depois do ";" não conta: o Tomcat o tira). A única diferença aceita é o 400 do firewall estrito do Spring Security contra o
200/405 do Python nos caminhos que o firewall recusa antes do controller (D3): %2F, ";", %00, "%5C", "\\", "%2e", "//", ".." e o que
está fora do ASCII (inclusive %80 a %ff). Cada uma é contada e impressa. O corpo nunca pode conter o conteúdo de segredo.txt, win.ini ou /etc/passwd.
"""
import argparse, ast, http.client, os, re, shutil, socket, subprocess, sys, tempfile, time
from pathlib import Path
from urllib.parse import quote

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

AQUI = Path(__file__).resolve().parent
sys.path.insert(0, str(AQUI))
import paridade_sessao as ps  # noqa: E402  (ambiente sintético, apagar_banco, criar_banco, parar, PROCESSOS)

PORTAS = {"python": 19810, "python2": 19820, "java": 19820}
PORTAS_RESERVADAS = range(19800, 19900)
METODOS = ("GET", "HEAD", "POST", "PUT", "DELETE")
CABECALHOS = ("location", "content-type", "cache-control", "content-length")
INDICE = "<!doctype html><html><head><title>painel sintético</title></head><body>INDICE</body></html>"
BARRA_INVERTIDA = chr(92)
DEEP_LINKS = ["", "agentes", "agentes/3", "conversas/5500000000010@s.whatsapp.net", "conversas/120363000000000001-1600000000@g.us",
              "login?x=1", "nao/existe.js", "index.html", "conversas/%40", "ação/🎉", "entrar", "entrar%23passe=x"]
ARQUIVOS = {
    "index.html": INDICE.encode(),
    "main-abc.js": b"console.log('js');\n",
    "sub/a.css": b"body{color:#123}\n",
    "icone.svg": b'<svg xmlns="http://www.w3.org/2000/svg"/>',
    "fonte.woff2": bytes(range(256)),
    "favicon.ico": bytes(range(255, -1, -1)),
    "main.js.map": b'{"version":3,"sources":[]}',
    "dados.json": b'{"a":1}',
    "manifest.webmanifest": b'{"name":"painel"}',
    "sem-extensao": b"sem extensao",
}
SEGREDOS = (b"SEGREDO", b"[fonts]", b"root:")
DETALHES = False


def travessias(raiz: str) -> list[str]:
    """A lista TRAVESSIAS do teste do Python da extração (ast: o módulo de teste não é importado)."""
    arvore = ast.parse((Path(raiz) / "tests" / "painel" / "test_painel_api.py").read_text(encoding="utf-8"))
    for no in arvore.body:
        if isinstance(no, ast.Assign) and any(isinstance(a, ast.Name) and a.id == "TRAVESSIAS" for a in no.targets):
            return list(ast.literal_eval(no.value))
    sys.exit("TRAVESSIAS não encontrada no test_painel_api.py da extração.")


def montar_pasta(base: Path) -> Path:
    raiz = base.with_name(base.stem + "-pasta")
    if raiz.exists():
        shutil.rmtree(raiz)
    static = raiz / "static"
    for nome, conteudo in ARQUIVOS.items():
        (static / nome).parent.mkdir(parents=True, exist_ok=True)
        (static / nome).write_bytes(conteudo)
    (raiz / "segredo.txt").write_bytes(b"SEGREDO-FORA")
    (raiz / "staticx").mkdir()
    (raiz / "staticx" / "vizinho.txt").write_bytes(b"SEGREDO-VIZINHO")
    return static


def pedir_raiz(porta: int, metodo: str, alvo: str) -> dict:
    """O alvo exatamente como é (sem normalizar), já percent-encoded no que um cliente HTTP não consegue mandar cru."""
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=30)
    try:
        con.putrequest(metodo, alvo, skip_accept_encoding=True)
        con.putheader("Connection", "close")
        if metodo in ("POST", "PUT", "DELETE"):
            con.putheader("Content-Length", "0")
        con.endheaders()
        r = con.getresponse()
        corpo = r.read()
        cab = {k.lower(): v for k, v in r.getheaders()}
        return {"status": r.status, **{c: cab.get(c) for c in CABECALHOS}, "corpo": corpo}
    finally:
        con.close()


class Servidor:
    def __init__(self, lado: str, db: Path, static: Path, jar: Path | None):
        self.lado, self.db, self.static, self.jar = lado, db, static, jar
        self.porta = PORTAS[lado]
        self.proc = None

    def iniciar(self):
        env = ps.ambiente("PESSOAL", self.db)
        env["PAINEL_DIR"] = str(self.static)
        env["PARIDADE_PAINEL_DIR"] = str(self.static)
        if self.lado == "java":
            cmd = ["java", "-jar", str(self.jar), f"--server.port={self.porta}"]
        else:
            cmd = [sys.executable, str(AQUI / "subir_python_painel_estatico.py")]
            env["PARIDADE_PORTA"] = str(self.porta)
        log = self.db.with_suffix(f".{self.lado}.log")
        self.proc = subprocess.Popen(cmd, env=env, cwd=tempfile.gettempdir(), stdout=open(log, "wb"), stderr=subprocess.STDOUT)
        ps.PROCESSOS.append(self.proc)
        limite = time.time() + 120
        while time.time() < limite:
            if self.proc.poll() is not None:
                sys.exit(f"{self.lado} saiu na subida com código {self.proc.returncode}:\n{log.read_text(errors='replace')[-1500:]}")
            try:
                if pedir_raiz(self.porta, "GET", "/")["status"] == 200:
                    return self
            except OSError:
                pass
            time.sleep(0.5)
        ps.parar(self.proc)
        sys.exit(f"{self.lado} não respondeu em 120 s; log em {log}")

    def parar(self):
        if self.proc is not None:
            ps.parar(self.proc)


def alvos(raiz_python: str) -> list[tuple[str, str]]:
    """(rótulo, caminho cru). "/" e "/admin" valem como estão; o resto fica sob /admin/."""
    lista = [("/", "/"), ("/admin", "/admin"), ("/admin/", "/admin/")]
    lista += [(f"arquivo {a}", "/admin/" + a) for a in ARQUIVOS]
    lista += [(f"deep link {d!r}", "/admin/" + d) for d in DEEP_LINKS]
    lista += [(f"travessia {t!r}", "/admin/" + t) for t in travessias(raiz_python)]
    return lista


def recusado_pelo_firewall(caminho: str) -> bool:
    """Os caminhos que o firewall estrito do Spring Security barra com 400 antes do controller (D3)."""
    minusculo = caminho.lower()
    # "//" não é normalizado, e %80 a %ff são bytes fora do ASCII (o "%c0%ae" do UTF-8 inválido)
    return (any(x in minusculo for x in ("%2f", "%00", "%5c", "%2e", ";", "//", BARRA_INVERTIDA, "\x00"))
            or re.search("%[89a-f][0-9a-f]", minusculo) is not None or any(ord(c) > 127 for c in caminho)
            or ".." in caminho.split("?")[0].split("/") or "." in caminho.split("?")[0].split("/")[2:])


def valor(chave: str, v):
    """O Tomcat escreve "tipo;charset=utf-8" e o Starlette "tipo; charset=utf-8": o espaço depois do ";" não é do contrato (RFC 9110)."""
    return v.replace("; ", ";") if chave == "content-type" and isinstance(v, str) else v


def comparar(python: dict, outro: dict, nome_outro: str, so_python: bool) -> tuple[int, int]:
    diferencas = excecoes = 0
    for (rotulo, caminho, metodo), a in python.items():
        b = outro[(rotulo, caminho, metodo)]
        for lado, r in (("python", a), (nome_outro, b)):
            if any(x in r["corpo"] for x in SEGREDOS):
                diferencas += 1
                print(f"  VAZOU {lado} {metodo} {rotulo}: o corpo traz conteúdo de fora da pasta")
        partes = [k for k in ("status", *CABECALHOS, "corpo") if valor(k, a[k]) != valor(k, b[k])]
        if b["status"] == 400 and a["status"] != 400 and not so_python and recusado_pelo_firewall(caminho):
            excecoes += 1
            if DETALHES:
                print(f"  aceita (400 do firewall) {metodo} {rotulo}: python={a['status']}")
            continue
        if partes and os.name == "nt" and metodo == "GET" and caminho.endswith(" ") and a["status"] == 200 and b["status"] == 200                 and b["corpo"] == ARQUIVOS["index.html"]:
            # Só no Windows: o Python apara o espaço final ao resolver o caminho e serve o arquivo; o Java cai no index (nunca vaza). No
            # Linux de produção o arquivo "main-abc.js " não existe, e os dois dão o index
            excecoes += 1
            continue
        if partes:
            diferencas += 1
            print(f"  DIFERENTE({','.join(partes)}) {metodo} {rotulo}")
            for k in partes:
                va, vb = a[k], b[k]
                if k == "corpo":
                    va, vb = va[:200], vb[:200]
                print(f"      python.{k}: {va!r}")
                print(f"      {nome_outro}.{k}: {vb!r}")
        elif DETALHES:
            print(f"  ok {metodo} {rotulo} {a['status']}")
    return diferencas, excecoes


def coletar(porta: int, lista) -> dict:
    return {(rotulo, caminho, metodo): pedir_raiz(porta, metodo, quote(caminho, safe="/%:;$@&=+,!*'()~?.-_"))
            for rotulo, caminho in lista for metodo in METODOS}


def portas_escutando() -> list[int]:
    abertas = []
    for porta in PORTAS_RESERVADAS:
        s = socket.socket()
        s.settimeout(0.05)
        try:
            if s.connect_ex(("127.0.0.1", porta)) == 0:
                abertas.append(porta)
        finally:
            s.close()
    return abertas


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("db")
    ap.add_argument("acao", choices=["comparar"])
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true")
    args = ap.parse_args()  # --raiz-python já saiu do argv (paridade_sessao -> raiz_python)
    global DETALHES
    DETALHES = args.detalhes
    base = Path(args.db)
    ps.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        jar = Path(args.jar) if args.jar else next(
            (j for j in sorted((ps.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None)
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests ou passe --jar.")
    if portas_escutando():
        sys.exit(f"Há alguém escutando nas portas reservadas: {portas_escutando()}")
    static = montar_pasta(base)
    lista = alvos(ps.RAIZ_PYTHON)
    nome_outro = "python2" if args.so_python else "java"
    resultados = {}
    for lado in ("python", nome_outro):
        db = base.with_name(f"{base.stem}-{lado}.db")
        ps.criar_banco("PESSOAL", db, None)  # o Python migra (o Java confere a versão 17 do schema e nunca migra)
        s = Servidor(lado, db, static, jar).iniciar()
        try:
            resultados[lado] = coletar(s.porta, lista)
        finally:
            s.parar()
            time.sleep(1)
    print("=== painel estático ===")
    diferencas, excecoes = comparar(resultados["python"], resultados[nome_outro], nome_outro, args.so_python)
    tipos = sorted({(rotulo.split(" ", 1)[1], r["content-type"]) for (rotulo, caminho, metodo), r in resultados["python"].items()
                    if metodo == "GET" and rotulo.startswith("arquivo ")})
    print("Content-Type do Python por arquivo (informativo):", ", ".join(f"{n}={t}" for n, t in tipos))
    print(f"  {len(resultados['python'])} pedidos por lado; exceções aceitas (400 do firewall estrito): {excecoes}")
    sobrando = portas_escutando()
    print("Portas 19800-19899 ainda escutando:", sobrando or "nenhuma")
    print("TOTAL DIFERENÇAS:", diferencas + len(sobrando))


if __name__ == "__main__":
    main()
