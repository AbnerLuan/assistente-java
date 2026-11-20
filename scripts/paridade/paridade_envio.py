"""Paridade Python x Java do envio no WhatsApp (spec 08): trava de envio, tratador do PESSOAL sem LLM e lembretes.

Uso: paridade_envio.py <db> comparar [--so-python] [--jar caminho.jar] [--detalhes]

TRAVA ABSOLUTA (nunca enviar WhatsApp de verdade): este script só conversa com a Evolution FALSA em http://127.0.0.1:18701 e
recusa rodar, antes de subir qualquer lado, se a variável EVOLUTION_URL do ambiente de quem o chama não for exatamente esse
endereço. Não lê .env nenhum.

<db> é um arquivo novo numa pasta FORA dos dois repos (nunca memoria.db). Portas 18700 a 18799: Evolution falsa 18701,
Anthropic sentinela 18702 e serviço sentinela 18703 (registram qualquer pedido; o script exige ZERO), Python 18710, Java 18720.

Para cada perfil e lado, o script semeia o banco sintético (números teste e beta, agentes ativo e inativo, conversas
autorizada, não autorizada, grupo sem e com responder_sempre, destino nulo, agente inativo e limite estourado, um admin, fatos e
lembretes), sobe o servidor com o laço de lembretes LIGADO e manda os MESMOS webhooks. Compara, por caso: o status e o corpo do
webhook, os pedidos recebidos pela Evolution falsa (método, caminho, corpo e apikey_ok, em ordem) e as tabelas mensagem_enviada,
fato, conversa, lembrete, numero, webhook_evento e a contagem de mensagem. Só normaliza horários e, na subida (onde os lembretes
saem em paralelo), o contador BOT<n>. Imprime TOTAL DIFERENÇAS: N.

Fora da paridade (D11): o que chegaria ao Claude, ao serviço ou ao Whisper; as sentinelas provam que nada chegou lá.
No ATENDIMENTO, só a prova de que nada sai pelo tratador do PESSOAL nem pelo laço de lembretes.
"""
import os
import sys

ENDERECO_DA_FALSA = "http://127.0.0.1:18701"
if os.environ.get("EVOLUTION_URL") != ENDERECO_DA_FALSA:
    sys.exit(f"Recusado: EVOLUTION_URL precisa ser exatamente {ENDERECO_DA_FALSA} (a Evolution falsa); "
             f"veio {os.environ.get('EVOLUTION_URL')!r}. Nenhum lado foi subido e nenhuma mensagem foi enviada.")

import argparse, atexit, base64, hashlib, hmac, json, re, socket, sqlite3, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import quote

import jwt

sys.path.insert(0, str(Path(__file__).resolve().parent))
import evolution_falsa
import paridade_numeros as pn

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

pn.PORTA_FALSA, pn.PORTA_PYTHON, pn.PORTA_JAVA = 18701, 18710, 18720
PORTA_ANTHROPIC, PORTA_SERVICO = 18702, 18703
DETALHES = False

CLIENTE = "5500000000010@s.whatsapp.net"
NAO_AUTORIZADA = "5500000000011@s.whatsapp.net"
SEM_DESTINO = "5500000000012@s.whatsapp.net"
AGENTE_INATIVO = "5500000000013@s.whatsapp.net"
NO_LIMITE = "5500000000014@s.whatsapp.net"
DESCONHECIDO = "5500000000019@s.whatsapp.net"
ADMIN = "5500000000050@s.whatsapp.net"
MEMBRO = "5500000000051@s.whatsapp.net"
GRUPO = "120363000000000001@g.us"
GRUPO_SEMPRE = "120363000000000002@g.us"
TEL_TESTE, TEL_BETA = "5500000000001", "5500000000002"
HOJE = time.strftime("%Y-%m-%d")


def token_de(instancia: str) -> str:
    d = hmac.new(pn.WEBHOOK_SECRET.encode(), instancia.encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(d).rstrip(b"=").decode()


# --- sentinelas: qualquer pedido é uma violação ---

class Sentinela(BaseHTTPRequestHandler):
    pedidos: list = []

    def _qualquer(self):
        n = int(self.headers.get("Content-Length") or 0)
        self.rfile.read(n) if n else b""
        type(self).pedidos.append(f"{self.command} {self.path}")
        self.send_response(503)
        self.send_header("Content-Length", "0")
        self.end_headers()

    do_GET = do_POST = do_PUT = do_DELETE = _qualquer

    def log_message(self, *a):
        pass


def sentinela(porta: int):
    classe = type(f"Sentinela{porta}", (Sentinela,), {"pedidos": []})
    servidor = ThreadingHTTPServer(("127.0.0.1", porta), classe)
    servidor.daemon_threads = True
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor, classe


# --- ambiente: o dos scripts anteriores + as sentinelas ---

_ambiente_base = pn.ambiente


def ambiente(perfil: str, db: Path) -> dict:
    env = _ambiente_base(perfil, db)
    assert env["EVOLUTION_URL"] == ENDERECO_DA_FALSA, "a paridade só fala com a Evolution falsa"
    env.update({"ANTHROPIC_BASE_URL": f"http://127.0.0.1:{PORTA_ANTHROPIC}", "ANTHROPIC_API_KEY": "chave-anthropic-sintetica",
                "SERVICO_BASE_URL": f"http://127.0.0.1:{PORTA_SERVICO}"})
    return env


pn.ambiente = ambiente


# --- banco semeado ---

def semear(db: Path, perfil: str):
    pn.semear(db)  # agentes e serviços 101 (ativo) e 102 (inativo)
    inst = (lambda n: n) if perfil == "PESSOAL" else (lambda n: f"atend-{n}")
    agora = time.strftime("%Y-%m-%dT%H:%M:%S")
    ontem = time.strftime("%Y-%m-%dT12:34:00", time.localtime(time.time() - 86400))
    ha_3_dias = time.strftime("%Y-%m-%dT10:00:00", time.localtime(time.time() - 3 * 86400))
    vencido = time.strftime("%Y-%m-%dT%H:%M:%S", time.localtime(time.time() - 60))
    futuro = time.strftime("%Y-%m-%dT%H:%M:%S", time.localtime(time.time() + 3600))
    c = sqlite3.connect(db, timeout=15)
    try:
        c.execute("UPDATE numero SET telefone = NULL WHERE instancia = ?", (inst("teste"),))
        c.execute("INSERT INTO numero (instancia, apelido, ativo, telefone, status, criado_em) VALUES (?,?,1,?,?,?)",
                  (inst("beta"), "Beta", TEL_BETA, "conectado", agora))
        c.execute("INSERT INTO numero (instancia, apelido, ativo, status, criado_em) VALUES (?,?,0,?,?)",
                  (inst("inativo"), "Inativo", "conectado", agora))
        ids = {r[1]: r[0] for r in c.execute("SELECT id, instancia FROM numero")}
        t, ina = ids[inst("teste")], ids[inst("inativo")]

        def conversa(numero, jid, tipo, autorizada, destino, destino_id, sempre=0, limite=None):
            c.execute("INSERT INTO conversa (numero_id, jid, tipo_jid, autorizada, responder_sempre, destino_tipo, destino_id, "
                      "limite_diario_usd, criada_em) VALUES (?,?,?,?,?,?,?,?,?)",
                      (numero, jid, tipo, autorizada, sempre, destino, destino_id, limite, agora))
            return c.execute("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?", (numero, jid)).fetchone()[0]

        c1 = conversa(t, CLIENTE, "individual", 1, "AGENTE", 101)
        c2 = conversa(t, NAO_AUTORIZADA, "individual", 0, "AGENTE", 101)
        conversa(t, GRUPO, "grupo", 1, "AGENTE", 101)
        conversa(t, GRUPO_SEMPRE, "grupo", 1, "AGENTE", 101, sempre=1)
        conversa(t, SEM_DESTINO, "individual", 1, None, None)
        conversa(t, AGENTE_INATIVO, "individual", 1, "AGENTE", 102)
        c7 = conversa(t, NO_LIMITE, "individual", 1, "AGENTE", 101, limite=0.5)
        ci = conversa(ina, CLIENTE, "individual", 1, "AGENTE", 101)
        c.execute("INSERT INTO uso (conversa_id, jid, modelo, tipo, custo_usd, criado_em) VALUES (?,?,?,?,?,?)",
                  (c7, NO_LIMITE, "modelo-falso", "resposta", 1.0, HOJE + "T09:00:00"))
        c.execute("INSERT INTO admin (jid, criado_em) VALUES (?,?)", (ADMIN, agora))
        for texto in ("gosta de café", "mora em Recife"):
            c.execute("INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) VALUES (?,?,?,'manual',?)",
                      (c1, CLIENTE, texto, agora))
        for cid, jid, texto, quando, cancelado in (
                (c1, CLIENTE, "vencido", vencido, 0), (c1, CLIENTE, "atrasado", ontem, 0), (c1, CLIENTE, "futuro", futuro, 0),
                (c1, CLIENTE, "cancelado", vencido, 1), (c2, NAO_AUTORIZADA, "desautorizado", vencido, 0),
                (ci, CLIENTE, "numero inativo velho", ha_3_dias, 0)):
            c.execute("INSERT INTO lembrete (conversa_id, jid, texto, disparar_em, cancelado) VALUES (?,?,?,?,?)",
                      (cid, jid, texto, quando, cancelado))
        c.commit()
    finally:
        c.close()


def instalar_na_falsa(perfil: str):
    inst = (lambda n: n) if perfil == "PESSOAL" else (lambda n: f"atend-{n}")
    pn.pedir(pn.PORTA_FALSA, "PUT", "/_controle/instancias", {
        inst("teste"): {"state": "open", "ownerJid": f"{TEL_TESTE}@s.whatsapp.net", "token": "t1"},
        inst("beta"): {"state": "open", "ownerJid": f"{TEL_BETA}@s.whatsapp.net", "token": "t2"},
        inst("inativo"): {"state": "close", "ownerJid": None, "token": "t3"}})


# --- fotos ---

ROTAS_DO_ENVIO = ("sendtext", "presence", "midia")


def pedidos_da_falsa() -> list:
    saida = []
    for p in pn.controle("GET", "pedidos?limpar=1"):
        if p.get("rota") in ROTAS_DO_ENVIO or (p.get("rota") == "fetch" and p.get("query", {}).get("instanceName")):
            saida.append({k: p[k] for k in ("metodo", "caminho", "query", "corpo", "apikey_ok")})
    return saida


def banco(db: Path) -> dict:
    c = sqlite3.connect(db, timeout=15)
    try:
        q = lambda sql: [list(r) for r in c.execute(sql)]
        return {
            "mensagem_enviada": q("SELECT numero_id, wa_msg_id, conversa_id FROM mensagem_enviada ORDER BY numero_id, wa_msg_id"),
            "fato": q("SELECT conversa_id, texto, origem FROM fato ORDER BY conversa_id, id"),
            "conversa": q("SELECT id, contexto_desde_id, janela_desde_id, resumo, limite_avisado_em FROM conversa ORDER BY id"),
            "lembrete": q("SELECT id, CASE WHEN disparado_em IS NULL THEN NULL ELSE '<marcado>' END, cancelado "
                          "FROM lembrete ORDER BY id"),
            "numero": q("SELECT id, telefone, bot_lid FROM numero ORDER BY id"),
            "webhook_evento": q("SELECT numero_id, wa_msg_id FROM webhook_evento ORDER BY numero_id, wa_msg_id"),
            "mensagem": q("SELECT conversa_id, count(*) FROM mensagem GROUP BY conversa_id ORDER BY conversa_id"),
        }
    finally:
        c.close()


# --- mensagens ---

def msg(instancia, jid, msg_id, texto="oi", tipo="conversation", message=None, de_mim=False, participant=None, push="Fulano",
        timestamp=1700000000):
    key = {"remoteJid": jid, "fromMe": de_mim, "id": msg_id}
    if participant:
        key["participant"] = participant
    data = {"key": key, "pushName": push, "messageTimestamp": timestamp,
            "message": message if message is not None else {"conversation": texto}, "messageType": tipo}
    return {"event": "messages.upsert", "instance": instancia, "data": data}


def mencao(instancia, jid, msg_id, texto, bot_jid, participant):
    m = msg(instancia, jid, msg_id, participant=participant, tipo="extendedTextMessage",
            message={"extendedTextMessage": {"text": texto, "contextInfo": {"mentionedJid": [bot_jid]}}})
    return m


def audio(instancia, jid, msg_id, segundos_cru):
    m = msg(instancia, jid, msg_id, tipo="audioMessage", message={"audioMessage": {"seconds": "@@RAW@@"}})
    return json.dumps(m).replace('"@@RAW@@"', segundos_cru).encode()


def imagem(instancia, jid, msg_id, mimetype, legenda=None):
    corpo = {"mimetype": mimetype}
    if legenda:
        corpo["caption"] = legenda
    return msg(instancia, jid, msg_id, tipo="imageMessage", message={"imageMessage": corpo})


class Lado:
    def __init__(self, nome, perfil, porta, db):
        self.nome, self.perfil, self.porta, self.db = nome, perfil, porta, db
        self.pessoal = perfil == "PESSOAL"
        self.casos: list[dict] = []
        self.seq = 0

    def inst(self, n):
        return n if self.pessoal else f"atend-{n}"

    def id(self):
        self.seq += 1
        return f"PARENV{self.seq:03d}"

    def esperar(self, minimo=0.6, quieto=0.6, limite=12.0):
        """Espera o processamento em segundo plano: pelo menos `minimo` e até o banco e a falsa ficarem quietos."""
        t0 = time.time()
        time.sleep(minimo)
        ultimo = None
        desde = time.time()
        while time.time() - t0 < limite:
            atual = (json.dumps(banco(self.db), sort_keys=True), len(pn.controle("GET", "pedidos")))
            if atual != ultimo:
                ultimo, desde = atual, time.time()
            elif time.time() - desde >= quieto:
                return
            time.sleep(0.15)

    def caso(self, nome, instancia, corpo=None, bruto=None, falhas=None, midia=None):
        pn.pedir(pn.PORTA_FALSA, "PUT", "/_controle/falhas", falhas or {})
        pn.pedir(pn.PORTA_FALSA, "PUT", "/_controle/midia", midia)
        url = f"/webhook/evolution/{quote(instancia, safe='')}/{quote(token_de(instancia), safe='')}"
        st, resp = pn.pedir(self.porta, "POST", url, corpo, None, bruto)
        self.esperar()
        self.casos.append({"nome": nome, "status": st, "corpo": resp, "pedidos": pedidos_da_falsa(), "banco": banco(self.db)})

    def sequencia(self):
        T, B = self.inst("teste"), self.inst("beta")
        i, caso = self.id, self.caso
        bot = f"{TEL_TESTE}@s.whatsapp.net"
        if not self.pessoal:
            # Só a prova de que nada sai pelo tratador do PESSOAL: grupo é descartado antes do módulo
            caso("grupo com ANOTAR (ignorado)", T, msg(T, GRUPO, i(), "ANOTAR x", participant=MEMBRO))
            caso("jid inválido", T, msg(T, "status@broadcast", i()))
            # O fromMe e o individual são do módulo do atendimento (spec 12): ficam fora desta paridade
            return
        # comandos
        caso("LIMPAR", T, msg(T, CLIENTE, i(), "LIMPAR"))
        caso("LIMPAR. (áudio)", T, msg(T, CLIENTE, i(), "Limpar."))
        caso("ANOTAR sem argumento", T, msg(T, CLIENTE, i(), "ANOTAR"))
        caso("ANOTAR com argumento", T, msg(T, CLIENTE, i(), "ANOTAR gosta de chá 🍵"))
        caso("ANOTAR multilinha", T, msg(T, CLIENTE, i(), "ANOTAR linha um\nlinha dois"))
        caso("MEMORIA", T, msg(T, CLIENTE, i(), "MEMORIA"))
        caso("MEMÓRIA", T, msg(T, CLIENTE, i(), "memória."))
        for arg in ("0", "1", "9", "١", "²", "1.5", "9" * 4301, ""):
            caso(f"ESQUECER {arg[:12]!r}", T, msg(T, CLIENTE, i(), "ESQUECER " + arg))
        # comandos em grupo: admin e não admin
        caso("grupo: admin com menção ANOTAR", T, mencao(T, GRUPO, i(), f"@{TEL_TESTE} ANOTAR churrasco\nsábado", bot, ADMIN))
        caso("grupo: admin ESQUECER no responder_sempre", T, msg(T, GRUPO_SEMPRE, i(), "ESQUECER 1", participant=ADMIN))
        # limite diário
        caso("limite: primeira mensagem avisa", T, msg(T, NO_LIMITE, i(), "oi"))
        caso("limite: segunda mensagem só ignora", T, msg(T, NO_LIMITE, i(), "oi de novo"))
        caso("limite: comando com limite estourado", T, msg(T, NO_LIMITE, i(), "ANOTAR com limite"))
        # áudio
        caso("áudio sem duração", T, bruto=audio(T, CLIENTE, i(), "null"))
        caso("áudio com NaN cru", T, bruto=audio(T, CLIENTE, i(), "NaN"))
        caso("áudio longo", T, bruto=audio(T, CLIENTE, i(), "121"))
        caso("áudio Infinity cru", T, bruto=audio(T, CLIENTE, i(), "Infinity"))
        # imagem
        caso("imagem bmp", T, imagem(T, CLIENTE, i(), "image/bmp"))
        caso("imagem png com download 500", T, imagem(T, CLIENTE, i(), "image/png"), falhas={"midia": "500"})
        caso("imagem png grande demais", T, imagem(T, CLIENTE, i(), "image/png"), midia={"tamanho": 5 * 1024 * 1024 + 1})
        # o que não responde
        caso("não autorizada com ANOTAR", T, msg(T, NAO_AUTORIZADA, i(), "ANOTAR segredo"))
        caso("destino nulo", T, msg(T, SEM_DESTINO, i(), "oi"))
        caso("agente inativo", T, msg(T, AGENTE_INATIVO, i(), "ANOTAR não roda"))
        caso("grupo sem menção", T, msg(T, GRUPO, i(), "conversa entre humanos", participant=MEMBRO))
        caso("figurinha", T, msg(T, CLIENTE, i(), tipo="stickerMessage", message={"stickerMessage": {}}))
        caso("jid desconhecido vira pendente", T, msg(T, DESCONHECIDO, i(), "oi"))
        # retry
        retry = msg(T, CLIENTE, "PARENV-RETRY", "ANOTAR retry")
        caso("retry: primeira entrega", T, retry)
        caso("retry: segunda entrega", T, retry)
        # o mesmo número, outro número do bot
        caso("beta: conversa desconhecida", B, msg(B, CLIENTE, i(), "ANOTAR no beta"))
        # falhas do envio: o fato fica, nada em mensagem_enviada
        caso("sendText 500: ANOTAR grava", T, msg(T, CLIENTE, i(), "ANOTAR com 500"), falhas={"sendtext": "500"})
        caso("sendText sem key.id: ANOTAR grava", T, msg(T, CLIENTE, i(), "ANOTAR sem key"), falhas={"sendtext": "sem_key_id"})
        caso("sendText recusado 400", T, msg(T, CLIENTE, i(), "ANOTAR com 400"), falhas={"sendtext": "400"})
        caso("memória final", T, msg(T, CLIENTE, i(), "MEMORIA"))


def normalizar_subida(pedidos: list) -> list:
    """Na subida os lembretes saem em paralelo: ordena e tira o contador BOT<n> (que depende da ordem de chegada)."""
    return sorted(json.dumps(p, sort_keys=True, ensure_ascii=False) for p in pedidos)


def rodar_lado(lado: str, perfil: str, base: Path, jar, token: str):
    db = base.with_name(f"{base.stem}-{perfil.lower()}-{lado}.db")
    pn.apagar_banco(db)
    p, _ = pn.subir("python", perfil, db, jar, db.with_suffix(".migracao.log"), token)
    pn.parar(p)
    for tentativa in range(10):
        time.sleep(1)
        try:
            semear(db, perfil)
            break
        except sqlite3.OperationalError:
            if tentativa == 9:
                raise
    pn.controle("POST", "reset")
    instalar_na_falsa(perfil)
    p, porta = pn.subir(lado, perfil, db, jar, db.with_suffix(".log"), token)
    try:
        # O laço de lembretes dispara na subida (PESSOAL: vencido e atrasado); no ATENDIMENTO nada sai
        esperado = 2 if perfil == "PESSOAL" else 0
        limite = time.time() + 60
        while time.time() < limite:
            enviados = [x for x in pn.controle("GET", "pedidos") if x.get("rota") == "sendtext"]
            if len(enviados) >= esperado and (esperado or time.time() > limite - 55):
                break
            time.sleep(0.3)
        time.sleep(2.0)
        subida = [x for x in pn.controle("GET", "pedidos?limpar=1") if x.get("rota") == "sendtext"]
        subida = [{k: x[k] for k in ("metodo", "caminho", "corpo", "apikey_ok")} for x in subida]
        l = Lado(lado, perfil, porta, db)
        l.casos.append({"nome": "subida: lembretes do laço", "status": 0, "corpo": None, "pedidos": subida,
                        "banco": banco(db)})
        l.sequencia()
        return l
    finally:
        pn.parar(p)


def comparar(a: Lado, b: Lado) -> int:
    dif = 0
    if [x["nome"] for x in a.casos] != [x["nome"] for x in b.casos]:
        print("DIFERENTE: as sequências não têm os mesmos casos")
        return 1
    for x, y in zip(a.casos, b.casos):
        px, py = x["pedidos"], y["pedidos"]
        if x["nome"].startswith("subida"):
            # nos lembretes da subida a ordem e o BOT<n> dependem da corrida; o resto do banco é comparado
            px, py = normalizar_subida(px), normalizar_subida(py)
            bx = {k: v for k, v in x["banco"].items() if k != "mensagem_enviada"}
            by = {k: v for k, v in y["banco"].items() if k != "mensagem_enviada"}
            ex = len(x["banco"]["mensagem_enviada"])
            ey = len(y["banco"]["mensagem_enviada"])
            bx["mensagem_enviada"], by["mensagem_enviada"] = ex, ey
        else:
            bx, by = x["banco"], y["banco"]
        partes = []
        if x["status"] != y["status"]:
            partes.append("status")
        if x["corpo"] != y["corpo"]:
            partes.append("corpo")
        if px != py:
            partes.append("pedidos")
        if bx != by:
            partes.append("banco")
        marca = "ok" if not partes else "DIFERENTE(" + ",".join(partes) + ")"
        print(f"  {marca:<22} {x['status']:>3} {x['nome']}")
        if DETALHES:
            print(f"      pedidos={json.dumps(x['pedidos'], ensure_ascii=False)[:500]}")
        for k in partes:
            dif += 1
            va, vb = {"status": (x["status"], y["status"]), "corpo": (x["corpo"], y["corpo"]), "pedidos": (px, py),
                      "banco": (bx, by)}[k]
            if k == "banco":
                va = {t: v for t, v in bx.items() if v != by[t]}
                vb = {t: by[t] for t in va}
            print(f"      {a.nome}.{k}: {json.dumps(va, ensure_ascii=False)[:700]}")
            print(f"      {b.nome}.{k}: {json.dumps(vb, ensure_ascii=False)[:700]}")
    return dif


def portas_escutando() -> list:
    abertas = []
    for porta in range(18700, 18800):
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
    token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")
    falsa = evolution_falsa.iniciar(pn.PORTA_FALSA)
    atexit.register(falsa.server_close)
    s_anthropic, anthropic = sentinela(PORTA_ANTHROPIC)
    s_servico, servico = sentinela(PORTA_SERVICO)
    total = 0
    for perfil in ("PESSOAL", "ATENDIMENTO"):
        print(f"=== {perfil} ===")
        a = rodar_lado("python", perfil, base, jar, token)
        b = rodar_lado("python" if args.so_python else "java", perfil, base.with_name(base.stem + "-b.db"), jar, token)
        b.nome = "python2" if args.so_python else "java"
        total += comparar(a, b)
    for nome, classe in (("Anthropic", anthropic), ("serviço", servico)):
        pedidos = classe.pedidos
        print(f"  sentinela {nome}: {len(pedidos)} pedidos (precisa ser zero)")
        if pedidos:
            total += len(pedidos)
            print("      ", pedidos[:5])
    falsa.shutdown()
    falsa.server_close()
    s_anthropic.shutdown()
    s_anthropic.server_close()
    s_servico.shutdown()
    s_servico.server_close()
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print("Portas 18700-18799 ainda escutando:", portas_escutando() or "nenhuma")


if __name__ == "__main__":
    main()
