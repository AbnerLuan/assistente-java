"""Paridade Python x Java do receptor do webhook (spec 03), num SQLite sintético e com a Evolution falsa.

Uso: paridade_webhook.py <db> comparar [--so-python] [--jar caminho.jar] [--detalhes]

<db> é um arquivo novo numa pasta FORA dos dois repos (nunca memoria.db); o script deriva dele um banco por perfil e
lado, migrado pelo Python. Portas 18200 a 18299: Evolution falsa 18201, Python 18210, Java 18220.

Para cada perfil (PESSOAL e ATENDIMENTO) e cada lado, sobe o servidor sobre o banco semeado e manda os MESMOS webhooks.
Depois de cada envio espera o processamento (que é em segundo plano nos dois) e tira uma foto do estado: tabelas
webhook_evento, conversa e numero (status, telefone, bot_lid, ativo) e o `GET /api/numeros` (status, telefone,
motivo). Compara por caso: status, corpo da resposta e a foto. Imprime TOTAL DIFERENÇAS: N.

Segurança: só entram casos que o Python descarta ANTES do tratamento real (agente, serviço, módulo): conversa nova só
vira pendente, conversa cadastrada fica não autorizada, e no ATENDIMENTO só grupo, jid inválido, eco, outro número do
bot e dedupe. Nenhuma mensagem chega a um agente, a um serviço ou ao Claude.

Fora: o eco de envio em curso de outro número (D9, sai da spec 03) e o ATENDIMENTO com conversa individual.
"""
import argparse, atexit, base64, hashlib, hmac, json, socket, sqlite3, sys, time
from pathlib import Path
from urllib.parse import quote

import jwt

sys.path.insert(0, str(Path(__file__).resolve().parent))
import evolution_falsa
import paridade_numeros as pn

pn.PORTA_FALSA, pn.PORTA_PYTHON, pn.PORTA_JAVA = 18201, 18210, 18220

DETALHES = False
ESPERA_MINIMA = 1.0
PRAZO_MUDANCA = 10.0
JID_NOVO, JID_NOVO2, JID_NOVO3 = ("55000000001%02d@s.whatsapp.net" % i for i in (11, 12, 13))
JID_CONVERSA = "5500000000021@s.whatsapp.net"
JID_NOVO_B = "5500000000022@s.whatsapp.net"
GRUPO = "120363000000000031@g.us"


def token_de(instancia: str) -> str:
    d = hmac.new(pn.WEBHOOK_SECRET.encode(), instancia.encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(d).rstrip(b"=").decode()


def mensagem(instancia, jid, msg_id, de_mim=False, texto="oi", tipo="conversation", **extra):
    key = {"remoteJid": jid, "fromMe": de_mim}
    if msg_id is not None:
        key["id"] = msg_id
    corpo = {"event": "messages.upsert", "instance": instancia,
             "data": {"key": key, "pushName": "Fulano", "message": {"conversation": texto}, "messageType": tipo}}
    corpo.update(extra)
    return corpo


class Lado:
    def __init__(self, nome, perfil, porta, db, jwt_token):
        self.nome, self.perfil, self.porta, self.db, self.jwt = nome, perfil, porta, db, jwt_token
        self.casos: list[dict] = []
        self.pessoal = perfil == "PESSOAL"
        self.seq = 0

    def inst(self, n):
        return n if self.pessoal else f"atend-{n}"

    def outra(self, n):
        return f"atend-{n}" if self.pessoal else n

    def id(self):
        self.seq += 1
        return f"PAR{self.seq:03d}"

    def banco(self) -> dict:
        c = sqlite3.connect(self.db, timeout=15)
        try:
            return {
                "webhook_evento": [list(r) for r in c.execute(
                    "SELECT numero_id, wa_msg_id FROM webhook_evento ORDER BY numero_id, wa_msg_id")],
                "conversa": [list(r) for r in c.execute(
                    "SELECT numero_id, jid, tipo_jid, apelido, autorizada, destino_tipo, destino_id, destino_modulo "
                    "FROM conversa ORDER BY numero_id, jid")],
                "numero": [list(r) for r in c.execute(
                    "SELECT id, instancia, status, telefone, bot_lid, ativo FROM numero ORDER BY id")],
            }
        finally:
            c.close()

    def lista(self):
        st, corpo = pn.pedir(self.porta, "GET", "/api/numeros", token=self.jwt)
        if st != 200 or not isinstance(corpo, list):
            return {"status": st, "corpo": corpo}
        return [[n.get("id"), n.get("instancia"), n.get("status"), n.get("telefone"), n.get("motivo")]
                for n in sorted(corpo, key=lambda n: n.get("id", 0))]

    def caso(self, nome, caminho, corpo=None, bruto=None, muda=False, esperado=200, tipo="application/json"):
        antes = self.banco()
        st, resp = pn.pedir(self.porta, "POST", caminho, corpo, None, bruto, tipo)
        limite = time.time() + (PRAZO_MUDANCA if muda else 0)
        t0 = time.time()
        while True:
            time.sleep(0.1)
            if time.time() - t0 >= ESPERA_MINIMA and (not muda or self.banco() != antes or time.time() > limite):
                break
        time.sleep(0.2)
        self.casos.append({"nome": nome, "status": st, "corpo": resp, "banco": self.banco(), "numeros": self.lista(),
                           "esperado": esperado})

    def hook(self, nome, instancia, corpo=None, bruto=None, token=None, **kw):
        tk = token_de(instancia) if token is None else token
        self.caso(nome, f"/webhook/evolution/{quote(instancia, safe='')}/{quote(tk, safe='')}", corpo, bruto, **kw)

    def sequencia(self):
        P, B, I, O, U = (self.inst("teste"), self.inst("beta"), self.inst("inativo"), self.outra("fora"),
                         self.inst("desconhecida"))
        ip, hook, caso = self.id, self.hook, self.caso

        # No ATENDIMENTO o grupo é descartado pelo Python antes do módulo; individual novo chegaria ao tratamento real
        J1, J2, J3 = (JID_NOVO, JID_NOVO2, JID_NOVO3) if self.pessoal else (GRUPO, GRUPO, GRUPO)
        # autenticação e rotas
        caso("POST /webhook (antiga) responde 410", "/webhook", {"event": "messages.upsert"}, esperado=410)
        caso("POST /webhook sem corpo", "/webhook", bruto=b"", esperado=410)
        hook("token errado", P, mensagem(P, J1, ip()), token="errado", esperado=401)
        hook("token de outra instância", P, mensagem(P, J1, ip()), token=token_de(B), esperado=401)
        hook("token com unicode", P, mensagem(P, J1, ip()), token="á\U0001F680", esperado=401)
        hook("token errado com corpo inválido", P, bruto=b"{lixo", token="errado", esperado=401)
        hook("instância desconhecida com token válido", U, mensagem(U, J1, ip()), esperado=401)
        hook("instância do outro perfil (200, não grava)", O, mensagem(O, J1, ip()))
        hook("instância do outro perfil com connection.update", O,
             {"event": "connection.update", "data": {"state": "open", "wuid": "5500000000077@s.whatsapp.net"}})
        hook("número inativo (200, não grava)", I, mensagem(I, J1, ip()))
        hook("número inativo com connection.update", I,
             {"event": "connection.update", "data": {"state": "open", "wuid": "5500000000088@s.whatsapp.net"}})

        # Content-Type multipart (o Python lê o corpo cru) e ';' no caminho (o token vira "<token>;x")
        M = mensagem(P, J1, ip())
        MB = json.dumps(M).encode()
        raiz = f"/webhook/evolution/{quote(P, safe='')}/"
        caso("multipart sem boundary, token certo", raiz + quote(token_de(P), safe=""), bruto=MB, muda=True,
             tipo="multipart/form-data")
        caso("multipart com boundary, token certo", raiz + quote(token_de(P), safe=""),
             bruto=json.dumps(mensagem(P, J2, ip())).encode(), muda=True,
             tipo="multipart/form-data; boundary=----abc123")
        caso("multipart sem boundary, token errado", raiz + "errado", bruto=MB, tipo="multipart/form-data", esperado=401)
        caso("multipart com boundary, token errado", raiz + "errado", bruto=MB,
             tipo="multipart/form-data; boundary=----abc123", esperado=401)
        caso("token certo seguido de ;x", raiz + quote(token_de(P), safe="") + ";x", bruto=MB, esperado=401)
        caso("token certo seguido de ;jsessionid=abc", raiz + quote(token_de(P), safe="") + ";jsessionid=abc", bruto=MB,
             esperado=401)
        caso("instância seguida de ;x, token certo", f"/webhook/evolution/{quote(P, safe='')};x/"
             + quote(token_de(P), safe=""), bruto=MB, esperado=401)
        caso("; antes da instância, token certo", f"/webhook/evolution/;x{quote(P, safe='')}/"
             + quote(token_de(P), safe=""), bruto=MB, esperado=401)

        # corpo
        hook("corpo não JSON", P, bruto=b"{nao json")
        hook("corpo vazio", P, bruto=b"")
        hook("corpo JSON array", P, bruto=b"[1,2]")
        hook("corpo JSON null", P, bruto=b"null")
        hook("corpo JSON número", P, bruto=b"123")
        hook("corpo JSON texto", P, bruto=b'"oi"')
        hook("corpo com UTF-8 inválido", P, bruto=b'{"event":"x","instance":"\xff\xfe"}')
        hook("corpo objeto vazio (vale mensagem sem data)", P, {})
        hook("corpo com Content-Type de formulário", P, bruto=json.dumps(mensagem(P, J1, ip())).encode(),
             tipo="application/x-www-form-urlencoded", muda=self.pessoal)

        # instance do corpo
        hook("instance diferente (ignora)", P, mensagem(B, J2, ip()))
        hook("instance com maiúsculas (ignora)", P, mensagem(P.upper(), J2, ip()))
        hook("instance número (ignora)", P, mensagem(123, J2, ip()))
        hook("instance lista (ignora)", P, mensagem([P], J2, ip()))
        hook("instance vazia (ignora)", P, mensagem("", J2, ip()))
        hook("instance null (vale ausente)", P, mensagem(None, J3, ip()), muda=self.pessoal)
        sem = mensagem(P, J2, ip())
        del sem["instance"]
        hook("instance ausente (vale a da URL)", P, sem, muda=self.pessoal)

        # connection.update
        def cu(**d):
            return {"event": "connection.update", "instance": P, "data": d}
        wuid = "5500000000001@s.whatsapp.net"
        hook("connection.update open com wuid", P, cu(state="open", wuid=wuid), muda=True)
        hook("connection.update open de novo", P, cu(state="open", wuid=wuid))
        hook("connection.update close 401", P, cu(state="close", statusReason=401), muda=True)
        hook("connection.update open limpa a marca", P, cu(state="open", wuid=wuid), muda=True)
        hook("connection.update close 408", P, cu(state="close", statusReason=408), muda=True)
        hook("connection.update close loggedOut", P, cu(state="close", statusReason="loggedOut"))
        hook("connection.update close 408 mantém a marca", P, cu(state="close", statusReason=408))
        hook("connection.update connecting mantém a marca", P, cu(state="connecting"), muda=True)
        hook("connection.update open limpa de novo", P, cu(state="open", wuid=wuid), muda=True)
        hook("connection.update close sem motivo", P, cu(state="close"), muda=True)
        hook("connection.update 401 sem close", P, cu(state="connecting", statusReason=401))
        hook("connection.update estado fora do mapa", P, cu(state="xyz"), muda=True)
        hook("connection.update sem state", P, cu(wuid=wuid))
        hook("connection.update state não é texto", P, cu(state=5))
        hook("connection.update data não é objeto", P, {"event": "connection.update", "data": "x"})
        hook("connection.update sem data", P, {"event": "connection.update"})
        hook("connection.update wuid com @lid", P, cu(state="open", wuid="123456789012345@lid"), muda=True)
        hook("connection.update wuid com telefone novo", P, cu(state="open", wuid="5500000000044@s.whatsapp.net"), muda=True)
        hook("connection.update wuid inválido", P, cu(state="open", wuid="lixo"))
        hook("CONNECTION_UPDATE maiúsculo", P, {"event": "CONNECTION_UPDATE", "data": {"state": "close", "statusReason": 401}},
             muda=True)
        hook("connection.update sem event de mensagem no outro número", B,
             {"event": "connection.update", "instance": B, "data": {"state": "open", "wuid": "5500000000055@s.whatsapp.net"}},
             muda=True)

        # eventos
        hook("event desconhecido", P, {"event": "presence.update", "data": {}})
        hook("event vazio", P, {"event": "", "data": {}})
        hook("event só espaços", P, {"event": "   ", "data": {}})
        hook("event não é texto", P, {"event": 123, "data": {}})
        hook("qrcode.updated sem QR", P, {"event": "qrcode.updated", "data": {}})
        hook("messages.update (ignorado)", P, {"event": "messages.update", "data": {"key": {"id": "X", "remoteJid": JID_NOVO}}})

        # mensagens
        if self.pessoal:
            hook("jid novo vira pendente", P, mensagem(P, JID_NOVO, ip()), muda=True)
            hook("mesma mensagem de novo (dedupe)", P, mensagem(P, JID_NOVO, "REPETIDA"), muda=True)
            hook("mesma mensagem repetida", P, mensagem(P, JID_NOVO, "REPETIDA"))
            hook("mesma id em outro número do bot (dedupe é por número)", B, mensagem(B, JID_NOVO, "REPETIDA"), muda=True)
            hook("jid novo sem key.id (sem dedupe) vira pendente", P, mensagem(P, JID_NOVO2, None), muda=True)
            hook("key.id vazio vira pendente sem dedupe", P, mensagem(P, JID_NOVO3, ""), muda=True)
            hook("jid de grupo novo vira pendente", P, mensagem(P, GRUPO, ip()), muda=True)
            longo = mensagem(P, "5500000000023@s.whatsapp.net", ip())
            longo["data"]["pushName"] = "  Fu" + chr(7) + "lano" + chr(10) + "x" * 300
            hook("pendente com pushName longo e com controle", P, longo, muda=True)
            hook("fromMe sem conversa não vira pendente", P, mensagem(P, "5500000000024@s.whatsapp.net", ip(), de_mim=True))
            hook("fromMe com conversa (celular escrevendo)", P, mensagem(P, JID_CONVERSA, ip(), de_mim=True))
            hook("eco: key.id em mensagem_enviada", P, mensagem(P, JID_CONVERSA, "ENVIADA-P", de_mim=True), muda=True)
            hook("eco repetido", P, mensagem(P, JID_CONVERSA, "ENVIADA-P", de_mim=True))
            hook("outro número do bot (key.id enviado por B) não vira pendente", P,
                 mensagem(P, "5500000000025@s.whatsapp.net", "ENVIADA-B"), muda=True)
            hook("outro número do bot em conversa nova de B", B, mensagem(B, "5500000000026@s.whatsapp.net", "ENVIADA-P"), muda=True)
            hook("jid inválido (status@broadcast)", P, mensagem(P, "status@broadcast", ip()), muda=True)
            hook("jid inválido (lixo)", P, mensagem(P, "lixo", ip()), muda=True)
            hook("jid vazio", P, mensagem(P, "", ip()), muda=True)
            hook("jid não é texto", P, mensagem(P, 5, ip()), muda=True)
            hook("jid @lid sem remoteJidAlt", P, mensagem(P, "123456789012345@lid", ip()), muda=True)
            lid = mensagem(P, "123456789012345@lid", ip())
            lid["data"]["key"]["remoteJidAlt"] = "5500000000027@s.whatsapp.net"
            hook("jid @lid com remoteJidAlt vira pendente do telefone", P, lid, muda=True)
            hook("mesma conversa (já existe) em P: não autorizada", P, mensagem(P, JID_CONVERSA, ip()))
            hook("mesma conversa nova em B vira pendente só de B", B, mensagem(B, JID_CONVERSA, ip()), muda=True)
            hook("mesma conversa em B de novo", B, mensagem(B, JID_CONVERSA, ip()))
            hook("jid de B novo e depois em P", B, mensagem(B, JID_NOVO_B, ip()), muda=True)
            hook("o mesmo jid em P vira pendente de P", P, mensagem(P, JID_NOVO_B, ip()), muda=True)
            hook("mensagem sem data", P, {"event": "messages.upsert"})
            hook("mensagem com data não objeto", P, {"event": "messages.upsert", "data": [1]})
            hook("mensagem com key não objeto", P, {"event": "messages.upsert", "data": {"key": "x"}})
            hook("messages.upsert maiúsculo", P, {**mensagem(P, "5500000000028@s.whatsapp.net", ip()), "event": "MESSAGES_UPSERT"},
                 muda=True)
            hook("mensagem sem event (vale mensagem)", P, {k: v for k, v in mensagem(P, "5500000000029@s.whatsapp.net", ip()).items()
                                                        if k != "event"}, muda=True)
            hook("key.id não é texto (sem dedupe)", P, {**mensagem(P, "5500000000030@s.whatsapp.net", None),
                 "data": {"key": {"remoteJid": "5500000000030@s.whatsapp.net", "fromMe": False, "id": 99}}}, muda=True)
            hook("pushName unicode", P, {**mensagem(P, "5500000000031@s.whatsapp.net", ip()),
                 "data": {"key": {"remoteJid": "5500000000031@s.whatsapp.net", "fromMe": False, "id": ip()},
                          "pushName": "\U0001F680 José"}}, muda=True)
        else:
            g = GRUPO
            hook("grupo ignorado (nem pendente)", P, mensagem(P, g, ip()), muda=True)
            hook("grupo repetido (dedupe antes do grupo)", P, mensagem(P, g, "REPETIDA"), muda=True)
            hook("grupo repetido de novo", P, mensagem(P, g, "REPETIDA"))
            hook("mesma id em outro número do bot", B, mensagem(B, g, "REPETIDA"), muda=True)
            hook("jid inválido", P, mensagem(P, "status@broadcast", ip()), muda=True)
            hook("jid lixo", P, mensagem(P, "lixo", ip()), muda=True)
            hook("tipo não suportado vira ignorado", P, mensagem(P, "5500000000023@s.whatsapp.net", ip(), tipo="reactionMessage"),
                 muda=True)
            hook("eco: key.id em mensagem_enviada", P, mensagem(P, JID_CONVERSA, "ENVIADA-P", de_mim=True), muda=True)
            hook("eco repetido", P, mensagem(P, JID_CONVERSA, "ENVIADA-P", de_mim=True))
            hook("outro número do bot (key.id enviado por B)", P, mensagem(P, "5500000000025@s.whatsapp.net", "ENVIADA-B"),
                 muda=True)
            hook("outro número do bot em B", B, mensagem(B, "5500000000026@s.whatsapp.net", "ENVIADA-P"), muda=True)
            hook("fromMe sem key.id", P, mensagem(P, "5500000000027@s.whatsapp.net", None, de_mim=True))
            hook("mensagem sem data", P, {"event": "messages.upsert"}, muda=False)
        hook("estado final: lista de números", P, {"event": "presence.update"})

    def fim(self):
        return {"banco": self.banco(), "numeros": self.lista()}


def semear(db: Path, perfil: str):
    """Números e conversas sintéticos, com o servidor parado (ids iguais nos dois lados: banco novo)."""
    inst = (lambda n: n) if perfil == "PESSOAL" else (lambda n: f"atend-{n}")
    outra = (lambda n: f"atend-{n}") if perfil == "PESSOAL" else (lambda n: n)
    # recente: o Python expurga mensagem_enviada antiga na subida
    agora = time.strftime("%Y-%m-%dT%H:%M:%S")
    c = sqlite3.connect(db, timeout=15)
    try:
        for nome, ativo in ((inst("beta"), 1), (inst("inativo"), 0), (outra("fora"), 1)):
            c.execute("INSERT INTO numero (instancia, apelido, ativo, criado_em) VALUES (?,?,?,?)", (nome, nome, ativo, agora))
        ids = {r[0]: r[1] for r in c.execute("SELECT instancia, id FROM numero")}
        p, b = ids[inst("teste")], ids[inst("beta")]
        c.execute("INSERT INTO conversa (numero_id, jid, tipo_jid, autorizada, criada_em) VALUES (?,?,?,0,?)",
                  (p, JID_CONVERSA, "individual", agora))
        cid = c.execute("SELECT id FROM conversa").fetchone()[0]
        c.execute("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?,?,?,?)",
                  (p, "ENVIADA-P", cid, agora))
        c.execute("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?,?,NULL,?)",
                  (b, "ENVIADA-B", agora))
        c.commit()
    finally:
        c.close()


def rodar_lado(lado, perfil, base: Path, jar, jwt_token):
    db = base.with_name(f"{base.stem}-{perfil.lower()}-{lado}.db")
    pn.apagar_banco(db)
    p, _ = pn.subir("python", perfil, db, jar, db.with_suffix(".migracao.log"), jwt_token)
    pn.parar(p)
    for tentativa in range(10):
        time.sleep(1)
        try:
            semear(db, perfil)
            break
        except sqlite3.OperationalError:
            if tentativa == 9:
                raise
    p, porta = pn.subir(lado, perfil, db, jar, db.with_suffix(".log"), jwt_token)
    try:
        limite = time.time() + 5
        while lado != "java" and time.time() < limite:
            if any(x.get("rota") == "webhook" for x in pn.controle("GET", "pedidos")):
                break
            time.sleep(0.2)
        pn.controle("POST", "reset")
        l = Lado(lado, perfil, porta, db, jwt_token)
        l.sequencia()
        pedidos = [x for x in pn.controle("GET", "pedidos") if x.get("rota") is not None or True]
        return l, l.fim(), pedidos
    finally:
        pn.parar(p)


def comparar(a: Lado, fa, b: Lado, fb) -> int:
    dif = 0
    if [x["nome"] for x in a.casos] != [x["nome"] for x in b.casos]:
        print("DIFERENTE: as sequências não têm os mesmos casos")
        return 1
    anterior_a = anterior_b = None
    for x, y in zip(a.casos, b.casos):
        partes = [k for k in ("status", "corpo", "banco", "numeros") if x[k] != y[k]]
        desvio = [l.nome for l, c in ((a, x), (b, y)) if c["esperado"] is not None and c["status"] != c["esperado"]]
        marca = "ok" if not partes else "DIFERENTE(" + ",".join(partes) + ")"
        print(f"  {marca:<24} {x['status']:>3} {x['nome']}" + ("" if not desvio else f"   !! ESPERADO {x['esperado']} ({'/'.join(desvio)})"))
        if DETALHES:
            print(f"      corpo={json.dumps(x['corpo'], ensure_ascii=False)[:200]}")
        for k in partes:
            dif += 1
            if k in ("banco", "numeros") and anterior_a is not None:
                # mostra só o que mudou em relação ao caso anterior de cada lado
                def delta(atual, ant):
                    if isinstance(atual, dict):
                        return {t: [r for r in atual[t] if r not in ant[t]] for t in atual if atual[t] != ant[t]}
                    return atual
                print(f"      {a.nome}.{k} (mudou): {json.dumps(delta(x[k], anterior_a[k]), ensure_ascii=False)[:500]}")
                print(f"      {b.nome}.{k} (mudou): {json.dumps(delta(y[k], anterior_b[k]), ensure_ascii=False)[:500]}")
            else:
                print(f"      {a.nome}.{k}: {json.dumps(x[k], ensure_ascii=False)[:500]}")
                print(f"      {b.nome}.{k}: {json.dumps(y[k], ensure_ascii=False)[:500]}")
        anterior_a, anterior_b = x, y
    for k in fa:
        if fa[k] != fb[k]:
            dif += 1
            print(f"  DIFERENTE final.{k}\n      {a.nome}: {fa[k]}\n      {b.nome}: {fb[k]}")
        else:
            print(f"  ok         final.{k}")
    return dif


def portas_livres() -> list[int]:
    abertas = []
    for porta in range(18200, 18300):
        s = socket.socket()
        s.settimeout(0.05)
        if s.connect_ex(("127.0.0.1", porta)) == 0:
            abertas.append(porta)
        s.close()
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
        jar = Path(args.jar) if args.jar else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None)
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests ou passe --jar.")
    agora = int(time.time())
    jwt_token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")
    falsa = evolution_falsa.iniciar(pn.PORTA_FALSA)
    atexit.register(falsa.server_close)
    total = 0
    for perfil in ("PESSOAL", "ATENDIMENTO"):
        print(f"=== {perfil} ===")
        a, fa, pa = rodar_lado("python", perfil, base, jar, jwt_token)
        b, fb, pb = rodar_lado("python" if args.so_python else "java", perfil,
                               base.with_name(base.stem + "-b.db"), jar, jwt_token)
        b.nome = "python2" if args.so_python else "java"
        total += comparar(a, fa, b, fb)
    falsa.shutdown()
    falsa.server_close()
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print("Portas 18200-18299 ainda escutando:", portas_livres() or "nenhuma")


if __name__ == "__main__":
    main()
