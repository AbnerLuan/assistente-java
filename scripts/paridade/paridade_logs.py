"""Paridade Python x Java da leitura dos logs, num SQLite sintético. Uso: paridade.py <db> preparar|comparar"""
import json, sqlite3, sys, time, urllib.parse, urllib.request, urllib.error
from datetime import datetime, timedelta, timezone
import jwt

DB, ACAO = sys.argv[1], sys.argv[2]
SEGREDO = "smoke-jwt-secret-0123456789abcdef0123456789abcdef"

if ACAO == "preparar":
    c = sqlite3.connect(DB)
    agora = datetime.now(timezone.utc).astimezone()
    niveis = ["INFO", "WARNING", "ERROR", "CRITICAL"]
    origens = ["numeros", "modulos.atendimento.envio", "modulos.atendimento", "canal", "x_y.z-1"]
    msgs = ["conexão caiu", "100% ok", "a_b literal", "emoji 🚀 e ação", "barra \\ invertida", "traceback aqui"]
    for i in range(700):
        quando = (agora - timedelta(hours=i * 0.4)).isoformat(timespec="milliseconds")
        c.execute("INSERT INTO log_servidor (criado_em, nivel, origem, mensagem, traceback) VALUES (?,?,?,?,?)",
                  (quando, niveis[i % 4], origens[i % 5], f"{msgs[i % 6]} #{i}", "Traceback: erro_X" if i % 7 == 0 else None))
    c.commit()
    print(c.execute("SELECT max(id) FROM log_servidor").fetchone()[0])
    sys.exit()

TETO = int(sys.argv[3])
tok = jwt.encode({"sub": "admin", "iat": int(time.time()), "exp": int(time.time()) + 3600, "login": int(time.time())}, SEGREDO, algorithm="HS256")

def pedir(porta, rota, params, token=tok):
    url = f"http://127.0.0.1:{porta}{rota}" + ("?" + urllib.parse.urlencode(params) if params else "")
    req = urllib.request.Request(url, headers={"Authorization": f"Bearer {token}"} if token else {})
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        corpo = e.read()
        try:
            return e.code, json.loads(corpo)
        except ValueError:
            return e.code, corpo.decode(errors="replace")

hoje = datetime.now().date()
casos = [
    {}, {"nivel": "WARNING"}, {"nivel": "ERROR"}, {"limite": 1}, {"limite": 500}, {"limite": 37, "nivel": "WARNING"},
    {"origem": "modulos.atendimento"}, {"origem": "modulos.atendimento."}, {"origem": "x_y"}, {"busca": "100%"},
    {"busca": "a_b"}, {"busca": "\\"}, {"busca": "🚀"}, {"busca": "ação"}, {"busca": "erro_X"}, {"busca": "CONEXÃO"},
    {"desde": str(hoje - timedelta(days=2))}, {"ate": str(hoje - timedelta(days=3))},
    {"desde": str(hoje - timedelta(days=5)), "ate": str(hoje - timedelta(days=4)), "nivel": "ERROR"},
    {"desde": f"{hoje - timedelta(days=1)}T10:00:00"}, {"ate": f"{hoje - timedelta(days=1)}T10:00:00-03:00"},
    {"desde": "2000-01-01", "ate": "2000-01-02"}, {"desde": "3000-01-01"},
    {"antes_de": 50}, {"antes_de": 1}, {"limite": 10, "antes_de": 300, "nivel": "WARNING", "origem": "numeros"},
    # inválidos
    {"nivel": "DEBUG"}, {"limite": 0}, {"limite": 501}, {"antes_de": 0}, {"origem": "a b"}, {"origem": "x" * 201},
    {"busca": "y" * 201}, {"desde": "ontem"}, {"ate": "2026-13-01"}, {"auto": "talvez"}, {"limite": "abc"},
]
dif = 0
for p in casos:
    q = dict(p)
    q.setdefault("antes_de", TETO + 1)
    a, b = pedir(8765, "/api/logs", q), pedir(8766, "/api/logs", q)
    iguais = a[0] == b[0] and (a[0] != 200 or a[1] == b[1])
    if not iguais:
        dif += 1
        print("DIFERENTE", q, "py", a[0], str(a[1])[:300], "| java", b[0], str(b[1])[:300])
    else:
        n = len(a[1]["itens"]) if a[0] == 200 else "-"
        print("ok", a[0], n, {k: (v if len(str(v)) < 30 else str(v)[:27] + "...") for k, v in q.items()})
for token, nome in ((None, "sem token"), ("lixo", "token lixo"),
                    (jwt.encode({"sub": "admin", "exp": int(time.time()) - 10}, SEGREDO, algorithm="HS256"), "vencido"),
                    (jwt.encode({"sub": "u:999", "v": 1, "exp": int(time.time()) + 60}, SEGREDO, algorithm="HS256"), "usuario inexistente")):
    a, b = pedir(8765, "/api/logs", {}, token), pedir(8766, "/api/logs", {}, token)
    iguais = a == b
    dif += not iguais
    print("ok" if iguais else "DIFERENTE", nome, a, "| java", b if not iguais else "")
a, b = pedir(8765, "/api/logs/origens", {}), pedir(8766, "/api/logs/origens", {})
print("origens", "ok" if a == b else "DIFERENTE", a[0], len(a[1]["itens"]), "" if a == b else (a, b))
dif += a != b
# Auditoria: as duas últimas leituras (uma de cada lado, mesmos filtros) devem gravar o mesmo alvo
pedir(8765, "/api/logs", {"nivel": "ERROR", "busca": "segredo", "origem": "canal", "desde": "2026-01-01", "antes_de": TETO + 1})
pedir(8766, "/api/logs", {"nivel": "ERROR", "busca": "segredo", "origem": "canal", "desde": "2026-01-01", "antes_de": TETO + 1})
c = sqlite3.connect(DB)
ult = c.execute("SELECT usuario_id, login, metodo, rota, alvo, status FROM painel_auditoria ORDER BY id DESC LIMIT 2").fetchall()
print("auditoria", "ok" if ult[0] == ult[1] else "DIFERENTE", ult)
dif += ult[0] != ult[1]
print("TOTAL DIFERENÇAS:", dif)
