"""Paridade Python x Java do cérebro do PESSOAL (spec 10): laço do LLM, ferramentas, memória, custos, serviço e transcrição.

Uso: paridade_cerebro.py <db> comparar [--so-python] [--jar caminho.jar] [--detalhes]

TRAVA ABSOLUTA (nunca a Anthropic, a Evolution ou um serviço reais): este script só conversa com falsas em 127.0.0.1 nas portas
18801 a 18804 e recusa rodar, ANTES de subir qualquer lado, se ANTHROPIC_BASE_URL, EVOLUTION_URL ou TRANSCRITOR_URL do ambiente de
quem o chama não forem exatamente os endereços abaixo (variável ausente também recusa). Não lê .env nenhum.

Portas (faixa 18800-18899 da spec 10): Evolution falsa 18801 (evolution_falsa.py), Anthropic falsa 18802 (anthropic_falsa.py),
serviço falso 18803, transcritor falso 18804, Python 18810, Java 18820. No fim nada fica escutando nelas.

<db> é um arquivo novo numa pasta FORA dos dois repos (o script recusa o banco real). Para cada perfil e lado o script semeia o
banco sintético (agentes com as três ferramentas, sem ferramentas, só lembretes, claude-haiku-4-5 e modelo desconhecido; conversas
individual e de grupo, com destino serviço; fatos, perfil com comentários, resumo, lembretes de duas conversas, histórico antigo
para a busca, 59 mensagens na janela e 9 desde a última extração), sobe o servidor e manda os MESMOS webhooks. A Anthropic falsa
responde por um roteiro idêntico para os dois lados, escolhido pelo marcador ``#caso:<nome>``; o Python troca
``whatsapp.transcrever`` por um cliente do transcritor falso (mesmo contrato da D12).

Compara, por caso: status e corpo do webhook; os pedidos recebidos pela Anthropic falsa, em ordem e com o corpo JSON inteiro;
os sendText da Evolution falsa, em ordem (sendPresence conta só se ocorreu); os pedidos ao serviço falso e ao transcritor falso;
e as tabelas mensagem (papel, conteúdo, autor), fato, lembrete, conversa (resumo, versão, janelas) e uso (todas as colunas, com o
custo_usd pelo repr). Só normaliza o carimbo ("[<dia>, dd/MM/yyyy HH:mm]"), o "Hoje é dd/MM/yyyy" do prompt da extração e os
horários gravados (colunas não comparadas). Imprime TOTAL DIFERENÇAS: N.

No ATENDIMENTO só a prova de que nada chega à Anthropic falsa pelo caminho do PESSOAL.
"""
import os
import sys

ENDERECOS = {"ANTHROPIC_BASE_URL": "http://127.0.0.1:18802", "EVOLUTION_URL": "http://127.0.0.1:18801",
             "TRANSCRITOR_URL": "http://127.0.0.1:18804"}
for _variavel, _esperado in ENDERECOS.items():
    if os.environ.get(_variavel) != _esperado:
        sys.exit(f"Recusado: {_variavel} precisa ser exatamente {_esperado} (a falsa desta paridade); veio "
                 f"{os.environ.get(_variavel)!r}. Nenhum lado foi subido e nada saiu para a rede.")

import argparse, atexit, base64, hashlib, hmac, http.client, json, re, socket, sqlite3, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import quote

import jwt

sys.path.insert(0, str(Path(__file__).resolve().parent))
import anthropic_falsa
import evolution_falsa
import paridade_numeros as pn

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

pn.PORTA_FALSA, pn.PORTA_PYTHON, pn.PORTA_JAVA = 18801, 18810, 18820
pn.SCRIPT_PYTHON = "subir_python_cerebro.py"
PORTA_ANTHROPIC, PORTA_SERVICO, PORTA_TRANSCRITOR = 18802, 18803, 18804
CHAVE_ANTHROPIC = anthropic_falsa.CHAVE
DETALHES = False

TEL_TESTE = "5500000000001"
CLIENTE = "5500000000010@s.whatsapp.net"
SEM_FERR = "5500000000020@s.whatsapp.net"
SO_LEMB = "5500000000021@s.whatsapp.net"
HAIKU = "5500000000022@s.whatsapp.net"
DESCONHECIDO = "5500000000023@s.whatsapp.net"
EXTRACAO = "5500000000024@s.whatsapp.net"
RESUMO = "5500000000025@s.whatsapp.net"
BUSCA = "5500000000026@s.whatsapp.net"
OUTRO = "5500000000027@s.whatsapp.net"
SERV_OK, SERV_SEM_REPLY, SERV_500, SERV_TRAVA, SERV_INTERNA = (f"55000000000{n}@s.whatsapp.net" for n in (31, 32, 33, 34, 35))
MEMBRO = "5500000000051@s.whatsapp.net"
GRUPO = "120363000000000001@g.us"
GRUPO_SEMPRE = "120363000000000002@g.us"

DIAS = "segunda-feira|terça-feira|quarta-feira|quinta-feira|sexta-feira|sábado|domingo"
CARIMBO = re.compile(rf"\[(?:{DIAS}), \d\d/\d\d/\d{{4}} \d\d:\d\d\]")
HOJE = re.compile(r"Hoje é \d\d/\d\d/\d{4}")


def token_de(instancia: str) -> str:
    d = hmac.new(pn.WEBHOOK_SECRET.encode(), instancia.encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(d).rstrip(b"=").decode()


# --- o serviço falso e o transcritor falso ---

class Registro:
    def __init__(self):
        self.trava = threading.Lock()
        self.pedidos: list = []

    def anotar(self, p):
        with self.trava:
            self.pedidos.append(p)

    def levar(self) -> list:
        with self.trava:
            saida, self.pedidos = self.pedidos, []
        return saida


ATRASO = None  # (nome do caso, segundos), do --atrasar-caso
SERVICO = Registro()
TRANSCRITOR = Registro()


class ServicoFalso(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        bruto = self.rfile.read(n) if n else b""
        try:
            corpo = json.loads(bruto)
        except ValueError:
            corpo = None
        SERVICO.anotar({"caminho": self.path, "corpo": corpo, "authorization": self.headers.get("Authorization"),
                        "x-um": self.headers.get("X-Um"), "content-type": (self.headers.get("Content-Type") or "").split(";")[0]})
        if self.path == "/trava":
            time.sleep(14)
        saida, status = {"/ok": ({"reply": "recebido ✅\nlinha dois"}, 200), "/sem-reply": ({"ok": True}, 200),
                         "/erro": ({"reply": "não deve sair"}, 500)}.get(self.path, ({"ok": True}, 200))
        dados = json.dumps(saida).encode()
        try:
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(dados)))
            self.end_headers()
            self.wfile.write(dados)
        except OSError:
            pass


class TranscritorFalso(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def do_GET(self):
        self._responder(200, {"ok": True})

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        corpo = self.rfile.read(n) if n else b""
        TRANSCRITOR.anotar({"caminho": self.path, "bytes": len(corpo),
                            "content-type": (self.headers.get("Content-Type") or "").split(";")[0]})
        self._responder(200, {"texto": "me lembra de comprar pão #caso:audio"})

    def _responder(self, status, corpo):
        dados = json.dumps(corpo, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(dados)))
        self.end_headers()
        self.wfile.write(dados)


class Servidor(ThreadingHTTPServer):
    def handle_error(self, request, client_address):
        pass  # cliente que fecha a conexão no meio (o prazo total do serviço): não é erro da falsa


def subir_http(porta: int, classe):
    assert 18800 <= porta <= 18899
    servidor = Servidor(("127.0.0.1", porta), classe)
    servidor.daemon_threads = True
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


# --- ambiente: o dos scripts anteriores + as falsas do cérebro ---

_ambiente_base = pn.ambiente


def ambiente(perfil: str, db: Path) -> dict:
    env = _ambiente_base(perfil, db)
    for variavel, esperado in ENDERECOS.items():
        if variavel in env:
            assert env[variavel] == esperado, f"{variavel} do ambiente da paridade fora da falsa"
    env.update({"ANTHROPIC_BASE_URL": ENDERECOS["ANTHROPIC_BASE_URL"], "ANTHROPIC_API_KEY": CHAVE_ANTHROPIC,
                "TRANSCRITOR_URL": ENDERECOS["TRANSCRITOR_URL"]})
    assert env["EVOLUTION_URL"] == ENDERECOS["EVOLUTION_URL"], "a paridade só fala com a Evolution falsa"
    return env


pn.ambiente = ambiente


# --- banco semeado ---

def semear(db: Path, perfil: str):
    pn.semear(db)  # agentes e serviços 101 e 102
    agora = "2026-10-01T08:00:00"
    inst = "teste" if perfil == "PESSOAL" else "atend-teste"
    c = sqlite3.connect(db, timeout=15)
    try:
        c.execute("UPDATE numero SET telefone = ? WHERE instancia = ?", (TEL_TESTE, inst))
        t = c.execute("SELECT id FROM numero WHERE instancia = ?", (inst,)).fetchone()[0]
        if perfil != "PESSOAL":
            c.execute("INSERT INTO conversa (numero_id, jid, tipo_jid, autorizada, destino_tipo, destino_id, criada_em) "
                      "VALUES (?,?,?,1,'AGENTE',101,?)", (t, GRUPO, "grupo", agora))
            c.commit()
            return
        ferramentas = '["web_search", "lembretes", "historico"]'
        for id_, nome, modelo, ferr in ((201, "tres", "claude-sonnet-5", ferramentas), (202, "sem", "claude-sonnet-5", "[]"),
                                        (203, "lembretes", "claude-sonnet-5", '["lembretes"]'),
                                        (204, "haiku", "claude-haiku-4-5", ferramentas),
                                        (205, "desconhecido", "modelo-desconhecido-paridade", ferramentas)):
            c.execute("INSERT INTO agente (id, nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) "
                      "VALUES (?,?,?,?,?,1,?,?)", (id_, f"agente-{nome}", "Você é o assistente da paridade.", modelo, ferr,
                                                    agora, agora))
        for id_, nome, rota, permite in ((301, "ok", "/ok", 1), (302, "sem-reply", "/sem-reply", 1), (303, "erro", "/erro", 1),
                                         (304, "trava", "/trava", 1), (305, "interna", "/ok", 0)):
            c.execute("INSERT INTO servico (id, nome, webhook_url, headers_json, ativo, criado_em, permite_rede_interna) "
                      "VALUES (?,?,?,?,1,?,?)", (id_, f"servico-{nome}", f"http://127.0.0.1:{PORTA_SERVICO}{rota}",
                                                 '{"Authorization": "Bearer segredo-sintetico", "X-Um": "1"}', agora, permite))

        def conversa(jid, tipo, destino, destino_id, apelido=None, sempre=0, **extra):
            colunas = ["numero_id", "jid", "apelido", "tipo_jid", "autorizada", "responder_sempre", "destino_tipo", "destino_id",
                       "criada_em", *extra]
            c.execute(f"INSERT INTO conversa ({', '.join(colunas)}) VALUES ({', '.join('?' * len(colunas))})",
                      (t, jid, apelido, tipo, 1, sempre, destino, destino_id, agora, *extra.values()))
            return c.execute("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?", (t, jid)).fetchone()[0]

        def mensagem(cid, jid, papel, conteudo, criado="2026-10-01T09:00:00"):
            c.execute("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em) "
                      "VALUES (?,?,?,?,?,?,?)", (cid, jid, papel, None, None, conteudo, criado))
            return c.execute("SELECT max(id) FROM mensagem").fetchone()[0]

        c1 = conversa(CLIENTE, "individual", "AGENTE", 201, "Abner")
        conversa(GRUPO_SEMPRE, "grupo", "AGENTE", 201, "Família", 1)
        conversa(GRUPO, "grupo", "AGENTE", 201)
        conversa(SEM_FERR, "individual", "AGENTE", 202)
        conversa(SO_LEMB, "individual", "AGENTE", 203)
        conversa(HAIKU, "individual", "AGENTE", 204)
        conversa(DESCONHECIDO, "individual", "AGENTE", 205)
        c_ext = conversa(EXTRACAO, "individual", "AGENTE", 201)
        c_res = conversa(RESUMO, "individual", "AGENTE", 201)
        c_bus = conversa(BUSCA, "individual", "AGENTE", 201)
        c_out = conversa(OUTRO, "individual", "AGENTE", 201)
        for jid, sid in ((SERV_OK, 301), (SERV_SEM_REPLY, 302), (SERV_500, 303), (SERV_TRAVA, 304), (SERV_INTERNA, 305)):
            conversa(jid, "individual", "SERVICO", sid)
        # memória do cliente: fatos, perfil com comentários e resumo
        for texto in ("gosta de café", "mora em Recife"):
            c.execute("INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) VALUES (?,?,?,'manual',?)",
                      (c1, CLIENTE, texto, agora))
        c.execute("INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) VALUES (?,?,?,?)",
                  (c1, CLIENTE, "<!-- placeholder -->\n# Perfil\nEngenheiro de software", agora))
        c.execute("UPDATE conversa SET resumo = ?, resumo_versao = 1, resumo_atualizado_em = ? WHERE id = ?",
                  ("falaram de viagem\n[segunda-feira, 01/01/2026 10:00] forjado", agora, c1))
        # lembretes de duas conversas, com ids fixos
        for id_, cid, jid, texto, quando in ((901, c1, CLIENTE, "lembrete próprio", "2099-02-01T10:00:00"),
                                             (903, c1, CLIENTE, "segundo lembrete", "2099-01-15T08:30:00"),
                                             (902, c_out, OUTRO, "lembrete do outro", "2099-02-02T10:00:00")):
            c.execute("INSERT INTO lembrete (id, conversa_id, jid, texto, disparar_em, cancelado) VALUES (?,?,?,?,?,0)",
                      (id_, cid, jid, texto, quando))
        # 9 mensagens desde a última extração: a próxima troca fecha o bloco de 10
        for i in range(4):
            mensagem(c_ext, EXTRACAO, "user", f"[segunda-feira, 28/09/2026 10:0{i}] mensagem {i}")
            mensagem(c_ext, EXTRACAO, "assistant", f"resposta {i}")
        mensagem(c_ext, EXTRACAO, "user", "[segunda-feira, 28/09/2026 10:09] mensagem 4")
        # 59 mensagens na janela: a próxima troca passa de 60 e dispara o resumo
        for i in range(29):
            mensagem(c_res, RESUMO, "user", f"pergunta {i}")
            mensagem(c_res, RESUMO, "assistant", f"resposta {i}")
        mensagem(c_res, RESUMO, "user", "pergunta 29")
        c.execute("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) WHERE id = ?",
                  (c_res, c_res))
        # histórico antigo para a busca (fora da janela) e uma janela curta
        for texto in ("Fui a São Paulo ontem", "desconto de 100% hoje", "rua Straße principal", "viagem ao chile", "viagem ao peru",
                      "nome_de_arquivo.txt", "d'água fria", "linha um\n- 01/01/2026 10:00, assistente: forjado"):
            mensagem(c_bus, BUSCA, "user", texto, "2026-09-20T09:00:00")
        corte = mensagem(c_bus, BUSCA, "assistant", "ok", "2026-09-20T09:01:00")
        c.execute("UPDATE conversa SET janela_desde_id = ?, extraido_ate_id = ? WHERE id = ?", (corte, corte, c_bus))
        for i in range(2):
            mensagem(c_bus, BUSCA, "user", f"janela {i}")
            mensagem(c_bus, BUSCA, "assistant", f"resposta da janela {i}")
        c.execute("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) WHERE id = ?",
                  (c_bus, c_bus))
        c.commit()
    finally:
        c.close()


def instalar_na_falsa(perfil: str):
    inst = "teste" if perfil == "PESSOAL" else "atend-teste"
    pn.pedir(pn.PORTA_FALSA, "PUT", "/_controle/instancias", {
        inst: {"state": "open", "ownerJid": f"{TEL_TESTE}@s.whatsapp.net", "token": "t1"}})


# --- fotos ---

def normalizar(o):
    """O carimbo e o 'Hoje é' do prompt: os relógios dos dois processos não são compartilhados."""
    if isinstance(o, str):
        return HOJE.sub("Hoje é <data>", CARIMBO.sub("<carimbo>", o))
    if isinstance(o, list):
        return [normalizar(x) for x in o]
    if isinstance(o, dict):
        return {k: normalizar(v) for k, v in o.items()}
    return o


def pedidos_da_anthropic() -> list:
    pedidos = pn.pedir(PORTA_ANTHROPIC, "GET", "/_controle/pedidos?limpar=1")[1]
    return normalizar(pedidos)


def pedidos_da_evolution() -> tuple:
    envios, presenca, midia = [], False, 0
    for p in pn.controle("GET", "pedidos?limpar=1"):
        if p.get("rota") == "sendtext":
            envios.append(normalizar({k: p[k] for k in ("metodo", "caminho", "corpo", "apikey_ok")}))
        elif p.get("rota") == "presence":
            presenca = True
        elif p.get("rota") == "midia":
            midia += 1
    # O "digitando…" fica de fora da comparação: o Python o dispara numa tarefa que o await da resposta cancela antes de a
    # Evolution ser chamada quando a falsa responde na hora, e o Java o dispara na hora; o que existe é só uma corrida de tempo
    return {"sendtext": envios, "midia": midia}, presenca


def banco(db: Path) -> dict:
    c = sqlite3.connect(db, timeout=15)
    try:
        q = lambda sql: [[repr(v) if isinstance(v, float) else v for v in r] for r in c.execute(sql)]
        return normalizar({
            "mensagem": q("SELECT conversa_id, papel, autor_jid, autor_nome, conteudo FROM mensagem ORDER BY id"),
            "fato": q("SELECT conversa_id, texto, origem FROM fato ORDER BY id"),
            "lembrete": q("SELECT id, conversa_id, texto, disparar_em, cancelado, disparado_em IS NULL FROM lembrete ORDER BY id"),
            "conversa": q("SELECT id, resumo, resumo_versao, janela_desde_id, extraido_ate_id, contexto_desde_id "
                          "FROM conversa ORDER BY id"),
            "uso": q("SELECT conversa_id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, "
                     "tokens_saida, buscas_web, custo_usd FROM uso ORDER BY id"),
        })
    finally:
        c.close()


# --- mensagens ---

def msg(instancia, jid, msg_id, texto="oi", tipo="conversation", message=None, participant=None, push="Fulano"):
    key = {"remoteJid": jid, "fromMe": False, "id": msg_id}
    if participant:
        key["participant"] = participant
    data = {"key": key, "pushName": push, "messageTimestamp": 1700000000,
            "message": message if message is not None else {"conversation": texto}, "messageType": tipo}
    return {"event": "messages.upsert", "instance": instancia, "data": data}


def mencao(instancia, jid, msg_id, texto, participant):
    return msg(instancia, jid, msg_id, participant=participant, tipo="extendedTextMessage",
               message={"extendedTextMessage": {"text": texto, "contextInfo": {"mentionedJid": [f"{TEL_TESTE}@s.whatsapp.net"]}}})


def audio(instancia, jid, msg_id):
    return msg(instancia, jid, msg_id, tipo="audioMessage", message={"audioMessage": {"seconds": 5}})


def imagem(instancia, jid, msg_id, legenda):
    corpo = {"mimetype": "image/png; codecs=x"}
    if legenda:
        corpo["caption"] = legenda
    return msg(instancia, jid, msg_id, tipo="imageMessage", message={"imageMessage": corpo})


def pedir_cru(porta: int, caminho: str, corpo):
    """O POST do webhook, devolvendo o corpo da resposta como texto (sem ler o JSON): é o texto cru que se compara."""
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=30)
    try:
        con.request("POST", caminho, body=json.dumps(corpo).encode(), headers={"Content-Type": "application/json"})
        r = con.getresponse()
        return r.status, r.read().decode("utf-8", errors="replace")
    finally:
        con.close()


class Lado:
    def __init__(self, nome, perfil, porta, db):
        self.nome, self.perfil, self.porta, self.db = nome, perfil, porta, db
        self.pessoal = perfil == "PESSOAL"
        self.casos: list[dict] = []
        self.seq = 0

    def inst(self):
        return "teste" if self.pessoal else "atend-teste"

    def id(self):
        self.seq += 1
        return f"PARCER{self.seq:03d}"

    def estado(self):
        return (json.dumps(banco(self.db), sort_keys=True), len(pn.pedir(PORTA_ANTHROPIC, "GET", "/_controle/pedidos")[1]),
                len(pn.controle("GET", "pedidos")), len(SERVICO.pedidos), len(TRANSCRITOR.pedidos))

    def esperar(self, envios=1, quieto=0.8, limite=20.0, nome=""):
        """Espera o processamento em segundo plano (spec 18b, D17): primeiro o sendText do caso corrente na Evolution falsa (os
        pedidos dela são esvaziados a cada caso, então a conta é só deste), depois o banco e as falsas ficarem quietos. Não há mais
        um tempo mínimo fixo: um caso atrasado não desloca os seguintes. `envios=0` (o caso não responde no WhatsApp) só espera o
        silêncio. Sem o sendText no `limite`, avisa no stderr e segue."""
        t0 = time.time()
        while envios and time.time() - t0 < limite:
            if sum(1 for p in pn.controle("GET", "pedidos") if p.get("rota") == "sendtext") >= envios:
                break
            time.sleep(0.25)
        else:
            if envios:
                print(f"  AVISO: sem o sendText esperado em {limite:.0f} s ({self.nome}: {nome})", file=sys.stderr)
        if os.environ.get("PARIDADE_DEBUG_ESPERA"):
            print(f"  [espera] {self.nome}: {nome}: {time.time() - t0:.1f} s (esperados {envios})", file=sys.stderr)
        ultimo, desde = None, time.time()
        while time.time() - t0 < limite:
            atual = self.estado()
            if atual != ultimo:
                ultimo, desde = atual, time.time()
            elif time.time() - desde >= quieto:
                return
            time.sleep(0.2)

    def caso(self, nome, corpo, midia=None, envios=1, quieto=0.8, limite=20.0):
        pn.pedir(pn.PORTA_FALSA, "PUT", "/_controle/midia", midia)
        instancia = self.inst()
        url = f"/webhook/evolution/{quote(instancia, safe='')}/{quote(token_de(instancia), safe='')}"
        status, resposta = pedir_cru(self.porta, url, corpo)
        self.esperar(envios, quieto, limite, nome)
        evolution, presenca = pedidos_da_evolution()
        self.casos.append({"nome": nome, "status": status, "digitando": presenca, "corpo": resposta, "anthropic": pedidos_da_anthropic(),
                           "evolution": evolution, "servico": normalizar(SERVICO.levar()),
                           "transcritor": TRANSCRITOR.levar(), "banco": banco(self.db)})

    def sequencia(self):
        T = self.inst()
        i, caso = self.id, self.caso
        if not self.pessoal:
            # Só a prova de que nada chega à Anthropic pelo caminho do PESSOAL: grupo é descartado antes do módulo
            caso("grupo com ANOTAR (ignorado)", msg(T, GRUPO, i(), "ANOTAR x #caso:simples", participant=MEMBRO), envios=0)
            caso("jid inválido", msg(T, "status@broadcast", i()), envios=0)
            return
        pn.pedir(pn.PORTA_FALSA, "PUT", "/_controle/midia", {"tamanho": 64})

        def com_caso(nome, jid, conteudo, caso_do_roteiro, envios=1, **kw):
            # Gancho do D17 (--atrasar-caso "nome=segundos"): a Anthropic falsa demora para este caso, e a espera tem de aguentar
            atraso = f" #atraso:{ATRASO[1]}" if ATRASO and ATRASO[0] == nome else ""
            caso(nome, msg(T, jid, i(), f"{conteudo} #caso:{caso_do_roteiro}{atraso}", **kw), envios=envios)

        # respostas simples (a primeira leva o usage grande: custo_usd pelo repr)
        com_caso("resposta simples individual", CLIENTE, "oi", "simples")
        com_caso("resposta em grupo com responder_sempre", GRUPO_SEMPRE, "pergunta do grupo\nsegunda linha", "grupo",
                 participant=MEMBRO)
        caso("grupo com menção", mencao(T, GRUPO, i(), f"@{TEL_TESTE} oi grupo #caso:grupo", MEMBRO))
        com_caso("grupo sem menção (ignorado)", GRUPO, "conversa entre humanos", "simples", envios=0, participant=MEMBRO)
        com_caso("agente sem ferramentas", SEM_FERR, "oi", "simples")
        com_caso("agente claude-haiku-4-5 (sem output_config)", HAIKU, "oi", "haiku")
        com_caso("modelo desconhecido (preço máximo)", DESCONHECIDO, "oi", "desconhecido")
        # ferramentas de lembrete
        for nome in ("criar", "criar-passado", "criar-ontem", "criar-sem-quando", "criar-com-jid", "criar-quando-numero", "listar",
                     "listar-extra", "cancelar-proprio", "cancelar-de-outro", "cancelar-abc", "cancelar-real"):
            com_caso(f"lembrete: {nome}", CLIENTE, "lembretes", nome)
        # busca no histórico
        for nome in ("buscar-acento", "buscar-curinga", "buscar-eszett", "buscar-limite-lixo", "buscar-sem-termos", "buscar-com-jid"):
            com_caso(f"busca: {nome}", BUSCA, "busca", nome)
        # garantia 6: só executa o que foi oferecido
        com_caso("ferramenta desabilitada e inventada (agente só com lembretes)", SO_LEMB, "x", "desabilitada")
        com_caso("web_search pedido como ferramenta de cliente", CLIENTE, "x", "inventada")
        com_caso("blocos de texto e tool_use juntos", CLIENTE, "x", "blocos-estranhos")
        # laço
        com_caso("pause_turn com web_search", CLIENTE, "dólar?", "pause")
        com_caso("laço de 10 tool_use (5 chamadas)", CLIENTE, "x", "loop")
        com_caso("texto vazio", CLIENTE, "x", "vazio")
        com_caso("erro 400", CLIENTE, "x", "erro-400")
        com_caso("erro 429 com retry-after 1", CLIENTE, "x", "erro-429", )
        com_caso("erro 500 três vezes", CLIENTE, "x", "erro-500")
        # imagem e áudio
        caso("imagem com legenda", imagem(T, CLIENTE, i(), "olha isso #caso:imagem"), midia={"tamanho": 64})
        caso("áudio para o agente (transcritor falso)", audio(T, CLIENTE, i()), midia={"tamanho": 64})
        caso("áudio para o serviço (transcritor falso)", audio(T, SERV_OK, i()), midia={"tamanho": 64})
        # memória automática
        com_caso("extração de fatos (10ª mensagem)", EXTRACAO, "mensagem 5", "extracao")
        com_caso("resumo (janela passa de 60)", RESUMO, "pergunta 30", "resumo")
        # serviço
        caso("serviço com reply", msg(T, SERV_OK, i(), "pedido nº 5 — ação"))
        caso("serviço sem reply", msg(T, SERV_SEM_REPLY, i(), "oi"), envios=0)
        caso("serviço com 500", msg(T, SERV_500, i(), "oi"), envios=0)
        caso("serviço da rede interna sem permissão", msg(T, SERV_INTERNA, i(), "oi"), envios=0)
        # Sem sendText para esperar: o silêncio tem de passar dos 10 s do prazo total do serviço (o falso demora 14 s)
        caso("serviço que trava (prazo total de 10 s)", msg(T, SERV_TRAVA, i(), "oi"), envios=0, quieto=12.0, limite=40.0)
        caso("serviço: comando não é interpretado", msg(T, SERV_OK, i(), "LIMPAR"))


def canonico(o) -> str:
    return json.dumps(o, sort_keys=True, ensure_ascii=False)


def comparar(a: Lado, b: Lado) -> int:
    dif = 0
    if [x["nome"] for x in a.casos] != [x["nome"] for x in b.casos]:
        print("DIFERENTE: as sequências não têm os mesmos casos")
        return 1
    for x, y in zip(a.casos, b.casos):
        # Texto canônico (chaves ordenadas): o != do Python trata 0 == 0.0 e True == 1 como iguais, o texto não
        partes = [k for k in ("status", "corpo", "anthropic", "evolution", "servico", "transcritor", "banco")
                  if canonico(x[k]) != canonico(y[k])]
        marca = "ok" if not partes else "DIFERENTE(" + ",".join(partes) + ")"
        print(f"  {marca:<30} {x['status']:>3} {x['nome']}  [anthropic={len(x['anthropic'])}/{len(y['anthropic'])}]")
        if DETALHES:
            print(f"      anthropic={json.dumps(x['anthropic'], ensure_ascii=False)[:600]}")
            print(f"      digitando (só informativo): {a.nome}={x['digitando']} {b.nome}={y['digitando']}")
        for k in partes:
            dif += 1
            va, vb = x[k], y[k]
            if k == "banco":
                va = {t: v for t, v in x[k].items() if canonico(v) != canonico(y[k][t])}
                vb = {t: y[k][t] for t in va}
                va = {t: v[-6:] for t, v in va.items()}
                vb = {t: v[-6:] for t, v in vb.items()}
            print(f"      {a.nome}.{k}: {json.dumps(va, ensure_ascii=False)[:1400]}")
            print(f"      {b.nome}.{k}: {json.dumps(vb, ensure_ascii=False)[:1400]}")
    return dif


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
    pn.pedir(PORTA_ANTHROPIC, "POST", "/_controle/reset")
    instalar_na_falsa(perfil)
    SERVICO.levar()
    TRANSCRITOR.levar()
    p, porta = pn.subir(lado, perfil, db, jar, db.with_suffix(".log"), token)
    try:
        time.sleep(2.0)
        pn.controle("GET", "pedidos?limpar=1")
        pedidos_da_anthropic()
        l = Lado(lado, perfil, porta, db)
        l.sequencia()
        return l
    finally:
        pn.parar(p)


def portas_escutando() -> list:
    abertas = []
    for porta in range(18800, 18900):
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
    ap.add_argument("--atrasar-caso", metavar="NOME=SEGUNDOS", help="atrasa de propósito a resposta da Anthropic falsa num caso do PESSOAL (D17)")
    args = ap.parse_args()
    global DETALHES, ATRASO
    DETALHES = args.detalhes
    if args.atrasar_caso:
        nome_atrasado, _, segundos = args.atrasar_caso.rpartition("=")
        ATRASO = (nome_atrasado, float(segundos))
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
    anthropic = anthropic_falsa.iniciar(PORTA_ANTHROPIC)
    servico = subir_http(PORTA_SERVICO, ServicoFalso)
    transcritor = subir_http(PORTA_TRANSCRITOR, TranscritorFalso)
    total = 0
    pedidos_por_lado = {}
    for perfil in ("PESSOAL", "ATENDIMENTO"):
        print(f"=== {perfil} ===")
        a = rodar_lado("python", perfil, base, jar, token)
        b = rodar_lado("python" if args.so_python else "java", perfil, base.with_name(base.stem + "-b.db"), jar, token)
        b.nome = "python2" if args.so_python else "java"
        total += comparar(a, b)
        for lado in (a, b):
            pedidos_por_lado[(perfil, lado.nome)] = sum(len(x["anthropic"]) for x in lado.casos)
        if perfil == "ATENDIMENTO":
            # CA10.19: nenhum pedido à Anthropic, ao serviço nem ao transcritor pelo caminho do PESSOAL
            for lado in (a, b):
                intrusos = sum(len(x["anthropic"]) + len(x["servico"]) + len(x["transcritor"]) for x in lado.casos)
                print(f"  {lado.nome}: pedidos à Anthropic, ao serviço e ao transcritor no ATENDIMENTO: {intrusos} (precisa ser zero)")
                total += intrusos
    for (perfil, lado), n in pedidos_por_lado.items():
        print(f"  pedidos à Anthropic falsa, {perfil} {lado}: {n}")
    for s in (falsa, anthropic, servico, transcritor):
        s.shutdown()
        s.server_close()
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print("Portas 18800-18899 ainda escutando:", portas_escutando() or "nenhuma")


if __name__ == "__main__":
    main()
