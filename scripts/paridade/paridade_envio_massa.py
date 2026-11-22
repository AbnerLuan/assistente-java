"""Paridade Python x Java do ENVIO EM MASSA do ATENDIMENTO (spec 16), no mesmo SQLite sintético e com as falsas no loopback.

Rotas: as 7 de /api/atendimento/envios (lista, prévia, criação, detalhe, pausar, retomar e cancelar) e o trabalhador que envia os itens
(o ciclo de 5 s de cada lado, com verificação do WhatsApp, pulos, falhas, pausa, teto do dia, janela e reinício no meio).
Compara status e o TEXTO CRU de cada corpo, os pedidos que a Evolution falsa recebeu (sendText e whatsappNumbers: caminho, corpo, apikey, em
ordem) e, no fim, as tabelas atendimento_envio_lote, atendimento_envio_item, conversa, mensagem, mensagem_enviada, atendimento_conversa,
atendimento_evento e painel_auditoria. Só os horários gerados (AAAA-MM-DDTHH:MM:SS no texto) são normalizados; o que o sorteio decide
(proximo_envio_em) só é comparado até o minuto quando a regra fixa o minuto (abertura da janela e teto do dia).

Uso: paridade_envio_massa.py [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes]
     Sem --db o banco-base é C:/Temp/par16/par.db (fora dos repos); sem --jar, o jar é C:/Temp/par16/app.jar ou o de target/.

TRAVA ABSOLUTA (NUNCA WhatsApp de verdade): só a Evolution FALSA em 127.0.0.1, nas portas abaixo; recusa rodar, ANTES de subir qualquer lado, se
EVOLUTION_URL não for exatamente http://127.0.0.1:19601, se ANTHROPIC_BASE_URL não for http://127.0.0.1:19602, se ATENDIMENTO_LLM_URL não
for http://127.0.0.1:19603 (ou faltar) ou houver ATENDIMENTO_LLM_AUTH_VALOR no ambiente, se houver um .env no diretório de trabalho, se o banco for
um memoria.db, se a porta da Evolution falsa já estiver ocupada ou não responder a assinatura da evolution_falsa.py (GET /_controle/ping),
se algum telefone do seed não for sintético ou se a hora local estiver fora de 06:20-21:40 (a janela mais larga é 06:00-22:00). No fim, falha
se a falsa recebeu sendText para telefone fora do seed, se a Anthropic falsa recebeu POST /v1/messages ou se a empresa falsa recebeu qualquer pedido.

Portas (faixa 19600-19699): Evolution falsa 19601, Anthropic falsa 19602, empresa falsa 19603, Python 19610 e Java 19620. A variável
PARIDADE_PORTA_BASE (padrão 19600) desloca a faixa inteira (por exemplo 19700, quando outra frente usa a 196xx): os endereços exigidos acima
acompanham. Um lado por vez, cada um num banco novo do mesmo seed (o trabalhador grava e a falsa registra os pedidos).
O script não controla o relógio dos processos: ele PUXA o lote pelo banco (proximo_envio_em = agora - 1 s) e espera o ciclo de 5 s do servidor.
Imprime TOTAL DIFERENÇAS: N.
"""
import os
import sys
from pathlib import Path

BASE = int(os.environ.get("PARIDADE_PORTA_BASE", "19600"))
PORTA_EVOLUTION, PORTA_ANTHROPIC, PORTA_EMPRESA, PORTA_PYTHON, PORTA_JAVA = BASE + 1, BASE + 2, BASE + 3, BASE + 10, BASE + 20
FAIXA = (BASE, BASE + 99)
ENDERECOS = {"EVOLUTION_URL": f"http://127.0.0.1:{PORTA_EVOLUTION}", "ANTHROPIC_BASE_URL": f"http://127.0.0.1:{PORTA_ANTHROPIC}",
             "ATENDIMENTO_LLM_URL": f"http://127.0.0.1:{PORTA_EMPRESA}"}
FALSA_EVOLUTION = "evolution_falsa.py"


def _recusas(argv) -> list:
    """Tudo o que impede a corrida, conferido antes de importar ou subir qualquer coisa. Nunca imprime o valor de uma variável."""
    motivos = []
    # EVOLUTION_URL e ANTHROPIC_BASE_URL são obrigatórias; ATENDIMENTO_LLM_URL pode faltar, mas se vier tem de ser a sentinela
    if os.environ.get("EVOLUTION_URL") != ENDERECOS["EVOLUTION_URL"]:
        motivos.append(f"EVOLUTION_URL precisa ser exatamente {ENDERECOS['EVOLUTION_URL']} (a Evolution falsa desta paridade); "
                       + ("a variável está ausente" if "EVOLUTION_URL" not in os.environ else "o valor do ambiente é outro"))
    if os.environ.get("ANTHROPIC_BASE_URL") != ENDERECOS["ANTHROPIC_BASE_URL"]:
        motivos.append(f"ANTHROPIC_BASE_URL precisa ser exatamente {ENDERECOS['ANTHROPIC_BASE_URL']}; "
                       + ("a variável está ausente" if "ANTHROPIC_BASE_URL" not in os.environ else "o valor do ambiente é outro"))
    if os.environ.get("ATENDIMENTO_LLM_URL", ENDERECOS["ATENDIMENTO_LLM_URL"]) != ENDERECOS["ATENDIMENTO_LLM_URL"]:
        motivos.append(f"ATENDIMENTO_LLM_URL, se definida, precisa ser exatamente {ENDERECOS['ATENDIMENTO_LLM_URL']}")
    if "ATENDIMENTO_LLM_AUTH_VALOR" in os.environ:
        motivos.append("ATENDIMENTO_LLM_AUTH_VALOR está no ambiente: a paridade nunca leva a credencial da empresa")
    if (Path.cwd() / ".env").exists():
        motivos.append("há um .env no diretório de trabalho: o script nunca o lê, mas recusa rodar ao lado dele")
    bancos = [os.environ.get("MEMORIA_DB", "")]
    if "--db" in argv and argv.index("--db") + 1 < len(argv):
        bancos.append(argv[argv.index("--db") + 1])
    for banco in bancos:
        if banco and Path(banco).name.lower().startswith("memoria.db"):
            motivos.append("o banco não pode ser memoria.db (use um arquivo novo fora dos dois repos)")
    return motivos


_motivos = _recusas(sys.argv)
if _motivos:
    print("Recusado: " + "; ".join(_motivos) + ". Nenhum lado foi subido e nenhuma mensagem foi enviada.")
    sys.exit(2)

import argparse, atexit, http.client, json, re, socket, sqlite3, threading, time
from datetime import date, datetime, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import jwt

sys.path.insert(0, str(Path(__file__).resolve().parent))
import evolution_falsa
import paridade_numeros as pn

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

pn.PORTA_FALSA, pn.PORTA_PYTHON, pn.PORTA_JAVA = PORTA_EVOLUTION, PORTA_PYTHON, PORTA_JAVA
DETALHES = False
CH = "%08d-1111-4111-8111-111111111111"
TEXTO = "Olá! Promoção MARCA26TEXTO só hoje."
# Telefones sintéticos (CA16.1): 55119000000NN nas listas; os dos números do bot são os dois de 5542...; DDD 31 só no nono dígito
SINTETICO = re.compile(r"55119000000\d\d|55119\d{8}|5542911110000|5542922220000|5531\d{8,9}")
TEL_BOT_A, TEL_BOT_B = "5542911110000", "5542922220000"
PROCESSOS = pn.PROCESSOS


def tel(n: int) -> str:
    return "55119000000%02d" % n


def lista(de: int, ate: int) -> list:
    return [tel(n) for n in range(de, ate + 1)]


# --- ambiente dos lados ---

_ambiente_base = pn.ambiente


def ambiente(perfil: str, db: Path) -> dict:
    env = _ambiente_base(perfil, db)
    assert env["EVOLUTION_URL"] == ENDERECOS["EVOLUTION_URL"], "a paridade só fala com a Evolution falsa"
    env.update({"ANTHROPIC_BASE_URL": ENDERECOS["ANTHROPIC_BASE_URL"], "ATENDIMENTO_LLM_URL": ENDERECOS["ATENDIMENTO_LLM_URL"],
                "RETENCAO_MENSAGENS_DIAS": "3650", "RETENCAO_PEDIDOS_DIAS": "3650",
                "ASSISTENTE_ATENDIMENTO_TAREFAS_DE_FUNDO": "true",  # a propriedade assistente.atendimento.tarefas-de-fundo do Java
                "JAVA_TOOL_OPTIONS": "-Duser.timezone=America/Sao_Paulo -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8"})
    assert "ATENDIMENTO_LLM_AUTH_VALOR" not in env
    return env


pn.ambiente = ambiente


# --- sentinelas: Anthropic e empresa nunca recebem nada ---

class Sentinela(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    pedidos: list = []

    def log_message(self, *args):
        pass

    def _qualquer(self):
        n = int(self.headers.get("Content-Length") or 0)
        if n:
            self.rfile.read(n)
        type(self).pedidos.append((self.command, self.path.split("?")[0]))
        self.send_response(503)
        self.send_header("Content-Length", "0")
        self.end_headers()

    do_GET = do_POST = do_PUT = do_DELETE = _qualquer


class AnthropicSentinela(Sentinela):
    pedidos: list = []


class EmpresaSentinela(Sentinela):
    pedidos: list = []


# --- seed ---

def iso(momento) -> str:
    return momento.strftime("%Y-%m-%dT%H:%M:%S")


def semear(db: Path):
    pn.semear(db)
    agora = datetime.now().replace(microsecond=0)
    hoje = agora.date()
    c = sqlite3.connect(db, timeout=15)
    try:
        c.execute("PRAGMA foreign_keys = ON")
        # (instância, apelido, status, ativo, telefone do bot)
        numeros = [("atend-a", "Vendas", "conectado", 1, TEL_BOT_A), ("atend-b", "Suporte", "conectado", 1, TEL_BOT_B),
                   ("atend-c", "Desconectado", "desconectado", 1, None), ("atend-d", "Inativo", "conectado", 0, None),
                   ("atend-t", "Teto", "conectado", 1, None), ("atend-r", "Recuperacao", "conectado", 1, None)]
        for instancia, apelido, status, ativo, telefone in numeros:
            c.execute("INSERT INTO numero (instancia, apelido, status, ativo, telefone, criado_em) VALUES (?,?,?,?,?,?)",
                      (instancia, apelido, status, ativo, telefone, iso(agora)))
        ids = {r[0]: r[1] for r in c.execute("SELECT instancia, id FROM numero")}
        for instancia, *_ in numeros:
            c.execute("INSERT INTO atendimento_config (numero_id, modo, agrupamento_s, carencia_s, retorno_ia_min, horario_json, fuso, "
                      "alerta_sem_resposta_min, mensagem_transferencia, atualizado_em) VALUES (?,'desligado',3600,7200,30,'{}',"
                      "'America/Sao_Paulo',10,'Vou verificar.',?)", (ids[instancia], iso(agora)))
        a, b, t, r = ids["atend-a"], ids["atend-b"], ids["atend-t"], ids["atend-r"]
        # uma conversa silenciada e um bloqueio, em atend-a, para telefones das listas (e uma conversa existente em atend-b)
        for jid_tel, estado in ((tel(13), "silenciada"),):
            c.execute("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) "
                      "VALUES (?,?,NULL,'individual','MODULO','atendimento',1,'2026-10-01T09:00:00')", (a, jid_tel + "@s.whatsapp.net"))
            cid = c.execute("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?", (a, jid_tel + "@s.whatsapp.net")).fetchone()[0]
            c.execute("INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (?,?,'2026-10-01T09:00:00')", (cid, estado))
        c.execute("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?,?,?,?)",
                  (a, tel(12) + "@s.whatsapp.net", "pediu", "2026-10-02T10:00:00"))
        c.execute("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) "
                  "VALUES (?,?,NULL,'individual','MODULO','atendimento',1,'2026-10-01T09:00:00')", (b, tel(71) + "@s.whatsapp.net"))
        cid = c.execute("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?", (b, tel(71) + "@s.whatsapp.net")).fetchone()[0]
        c.execute("INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (?,'humano','2026-10-01T09:00:00')", (cid,))

        def lote(chave, numero, estado, itens, encerrado=None, proximo=None, texto=TEXTO):
            c.execute("INSERT INTO atendimento_envio_lote (chave, numero_id, nome, texto, intervalo_min_s, intervalo_max_s, janela_inicio, "
                      "janela_fim, estado, proximo_envio_em, login, aceite_em, criado_em, atualizado_em, encerrado_em) VALUES "
                      "(?,?,NULL,?,30,200,'06:00','22:00',?,?,'master',?,?,?,?)",
                      (chave, numero, texto, estado, proximo, iso(agora), iso(agora), iso(agora), encerrado))
            lote_id = c.execute("SELECT id FROM atendimento_envio_lote WHERE chave = ?", (chave,)).fetchone()[0]
            for ordem, (telefone, est, reservado) in enumerate(itens):
                c.execute("INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, estado, reservado_em, enviado_em, atualizado_em) "
                          "VALUES (?,?,?,?,?,?,?)", (lote_id, ordem, telefone, est, reservado, reservado if est == "enviado" else None, iso(agora)))
            return lote_id

        antigo = iso(agora - timedelta(days=100))
        concluido = lote(CH % 9001, b, "concluido", [(tel(91), "enviado", antigo), (tel(92), "pulado", None)], encerrado=antigo)
        cancelado = lote(CH % 9002, b, "cancelado", [(tel(93), "cancelado", None)], encerrado=antigo)
        # o teto do dia: 499 enviados hoje em atend-t (a recuperação não conta: outro número)
        hoje_cedo = f"{hoje.isoformat()}T00:00:01"
        lote(CH % 9003, t, "concluido", [("55119%08d" % n, "enviado", hoje_cedo) for n in range(499)], encerrado=hoje_cedo)
        # a recuperação na subida: um item 'enviando' há 10 min num lote em andamento (estacionado: nada mais sai sozinho)
        dez_min = iso(agora - timedelta(minutes=10))
        recuperacao = lote(CH % 9004, r, "em_andamento", [(tel(95), "enviando", dez_min), (tel(96), "pendente", None)],
                           proximo=iso(agora + timedelta(hours=1)))
        c.execute("INSERT INTO meta (chave, valor) VALUES ('atendimento_vivo_em', ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor",
                  (iso(agora),))
        grades = {1: ("leitor", {"atendimento_envio_massa": "ver"}), 2: ("sem-funcao", {"atendimento_envio": "editar", "atendimento_fila": "editar"})}
        for uid, (login, grade) in grades.items():
            c.execute("INSERT INTO painel_usuario (id, login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, atualizado_em) "
                      "VALUES (?,?,?,'x',1,1,0,'2026-10-01T00:00:00','2026-10-01T00:00:00')", (uid, login, login))
            for funcao, nivel in grade.items():
                c.execute("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?,?,?)", (uid, funcao, nivel))
        # CA16.1: todo telefone que o script usa como destinatário é sintético
        for (telefone,) in c.execute("SELECT telefone FROM atendimento_envio_item"):
            assert SINTETICO.fullmatch(telefone), "telefone do seed fora do padrão sintético"
        c.commit()
        return {"a": a, "b": b, "c": ids["atend-c"], "d": ids["atend-d"], "t": t, "r": r, "concluido": concluido, "cancelado": cancelado,
                "recuperacao": recuperacao}
    finally:
        c.close()


# --- HTTP cru ---

def pedir(porta, metodo, caminho, corpo=None, token=None):
    if isinstance(corpo, bytes):
        dados = corpo
    elif isinstance(corpo, str):
        dados = corpo.encode()
    else:
        dados = json.dumps(corpo).encode() if corpo is not None else None
    cab = {"Content-Type": "application/json"} if dados is not None else {}
    if token:
        cab["Authorization"] = f"Bearer {token}"
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=60)
    try:
        con.request(metodo, caminho, body=dados, headers=cab)
        r = con.getresponse()
        return r.status, r.read()
    finally:
        con.close()


def token_dono():
    t = int(time.time())
    return jwt.encode({"sub": "admin", "iat": t, "exp": t + 7200, "login": t}, pn.SEGREDO_JWT, algorithm="HS256")


def token_usuario(uid):
    t = int(time.time())
    return jwt.encode({"sub": f"u:{uid}", "v": 1, "iat": t, "exp": t + 7200, "login": t}, pn.SEGREDO_JWT, algorithm="HS256")


HORA = re.compile(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d")


def normal(texto: str) -> str:
    return HORA.sub("<T>", texto)


def falsa(caminho, corpo=None, metodo="PUT"):
    return pedir(PORTA_EVOLUTION, metodo, "/_controle/" + caminho, corpo)


# --- a sequência (igual nos dois lados) ---

class Lado:
    def __init__(self, nome, lado, db, ids, jar):
        self.nome, self.lado, self.db, self.ids, self.jar = nome, lado, db, ids, jar
        self.proc = None
        self.porta = None
        self.passos: list = []
        self.minutos: list = []
        self.dono, self.leitor, self.sem_funcao = token_dono(), token_usuario(1), token_usuario(2)

    # --- processo ---
    def subir(self):
        self.proc, self.porta = pn.subir(self.lado, "ATENDIMENTO", self.db, self.jar, self.db.with_suffix(".log"), self.dono)

    def matar(self):
        pn.parar(self.proc)
        time.sleep(1.5)

    # --- HTTP ---
    def req(self, rotulo, metodo, caminho, corpo=None, quem="dono"):
        token = {"dono": self.dono, "leitor": self.leitor, "sem_funcao": self.sem_funcao, None: None}[quem]
        status, dados = pedir(self.porta, metodo, "/api/atendimento" + caminho, corpo, token)
        texto = normal(dados.decode("utf-8", errors="replace"))
        self.passos.append((rotulo, status, texto))
        return status, texto

    def criar(self, rotulo, _quem="dono", **kv):
        corpo = {"chave": CH % self.ids["_seq"], "numero_id": self.ids["a"], "nome": None, "texto": TEXTO, "numeros": [tel(1), tel(2), tel(3)],
                 "intervalo_min_s": 30, "intervalo_max_s": 40, "janela_inicio": "06:00", "janela_fim": "22:00", "aceite": True}
        self.ids["_seq"] += 1
        corpo.update(kv)
        status, texto = self.req(rotulo, "POST", "/envios", corpo, _quem)
        lote_id = None
        if status in (200, 201):
            lote_id = json.loads(texto)["id"]
            self.estacionar(lote_id)
        return status, texto, lote_id

    # --- banco (o script puxa e estaciona o lote: ele não controla o relógio dos processos) ---
    def sql(self, comando, params=()):
        for tentativa in range(20):
            c = sqlite3.connect(self.db, timeout=15)
            try:
                c.execute("PRAGMA busy_timeout = 15000")
                linhas = c.execute(comando, params).fetchall()
                c.commit()
                return linhas
            except sqlite3.OperationalError:
                # logo depois de matar o processo o Windows ainda solta o -shm/-wal
                if tentativa == 19:
                    raise
                time.sleep(0.5)
            finally:
                c.close()

    def estacionar(self, lote_id):
        """Tira o lote do alcance do ciclo (daqui a 1 h) até o script puxá-lo: o sorteio do criar o tornaria devido por conta própria."""
        self.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ? WHERE id = ? AND estado = 'em_andamento'",
                 (iso(datetime.now() + timedelta(hours=1)), lote_id))

    def lote(self, lote_id):
        c = sqlite3.connect(self.db, timeout=15)
        c.row_factory = sqlite3.Row
        try:
            return dict(c.execute("SELECT * FROM atendimento_envio_lote WHERE id = ?", (lote_id,)).fetchone())
        finally:
            c.close()

    def esperar(self, condicao, limite=25):
        fim = time.time() + limite
        while time.time() < fim:
            if condicao():
                return True
            time.sleep(0.3)
        raise AssertionError(f"{self.nome}: a condição não veio em {limite} s")

    def assentou(self, lote_id, adiado=False):
        """O ciclo terminou o lote: nenhum item 'enviando' e o proximo_envio_em é de um agendamento (não o 'tomado' de 120 s nem o puxado)."""
        l = self.lote(lote_id)
        if self.sql("SELECT 1 FROM atendimento_envio_item WHERE lote_id = ? AND estado = 'enviando'", (lote_id,)):
            return False
        if l["estado"] != "em_andamento" or l["proximo_envio_em"] is None:
            return True
        proximo = datetime.fromisoformat(l["proximo_envio_em"])
        agora = datetime.now()
        return proximo > agora + timedelta(minutes=30) if adiado else agora - timedelta(seconds=30) < proximo < agora + timedelta(seconds=110)

    def puxar(self, lote_id, adiado=False):
        """Faz o lote devido agora e espera o ciclo de 5 s do servidor tratá-lo (um item por puxada)."""
        puxado = iso(datetime.now() - timedelta(seconds=1))
        self.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ? WHERE id = ? AND estado = 'em_andamento'", (puxado, lote_id))
        self.esperar(lambda: self.lote(lote_id)["proximo_envio_em"] != puxado or self.lote(lote_id)["estado"] != "em_andamento")
        self.esperar(lambda: self.assentou(lote_id, adiado))
        time.sleep(0.3)

    def puxar_sem_efeito(self, lote_id):
        """Lote pausado ou cancelado: nada sai, mesmo depois de mais de um ciclo do servidor."""
        self.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ? WHERE id = ? AND estado = 'em_andamento'",
                 (iso(datetime.now() - timedelta(seconds=1)), lote_id))
        time.sleep(7)

    def registrar_minuto(self, rotulo, lote_id):
        proximo = self.lote(lote_id)["proximo_envio_em"]
        self.minutos.append((rotulo, proximo[:16] if proximo else None))

    def sequencia(self):
        i, r = self.ids, self.req
        a, b = i["a"], i["b"]
        i["_seq"] = 1
        # 1. a subida recolheu o item 'enviando' antigo (sem sendText)
        self.esperar(lambda: self.sql("SELECT estado FROM atendimento_envio_item WHERE lote_id = ? AND ordem = 0", (i["recuperacao"],))[0][0] != "enviando")
        r("subida-recuperacao", "GET", f"/envios/{i['recuperacao']}")
        # 2. leituras
        r("lista", "GET", "/envios")
        for rotulo, q in (("num-b", f"numero_id={b}"), ("num-r", f"numero_id={i['r']}"), ("concluido", "estado=concluido"), ("cancelado", "estado=cancelado"),
                          ("em-andamento", "estado=em_andamento"), ("pausado", "estado=pausado"), ("combinado", f"numero_id={b}&estado=concluido"),
                          ("limite1", "limite=1"), ("limite0", "limite=0"), ("limite201", "limite=201"), ("estado-ruim", "estado=qualquer"),
                          ("num-abc", "numero_id=abc"), ("num-0", "numero_id=0"), ("vazio", "numero_id=99999")):
            r("lista:" + rotulo, "GET", "/envios?" + q)
        for rotulo, caminho in (("detalhe", f"/envios/{i['concluido']}"), ("detalhe-l1", f"/envios/{i['concluido']}?limite=1"),
                                ("detalhe-depois", f"/envios/{i['concluido']}?depois_de=0"), ("detalhe-depois-1", f"/envios/{i['concluido']}?depois_de=-1"),
                                ("detalhe-depois-2", f"/envios/{i['concluido']}?depois_de=-2"), ("detalhe-l0", f"/envios/{i['concluido']}?limite=0"),
                                ("detalhe-l201", f"/envios/{i['concluido']}?limite=201"), ("detalhe-cancelado", f"/envios/{i['cancelado']}"),
                                ("previa-get", "/envios/previa"), ("detalhe-404", "/envios/99999"), ("detalhe-0", "/envios/0"),
                                ("detalhe-grande", "/envios/9223372036854775808"), ("detalhe-abc", "/envios/abc")):
            r(rotulo, "GET", caminho)
        proxima = -1
        for pagina in range(5):
            _, texto = r(f"pagina{pagina}", "GET", f"/envios/{i['recuperacao']}?limite=1&depois_de={proxima}")
            proxima = json.loads(texto).get("proxima_pagina")
            if proxima is None:
                break
        # 3. prévia
        longa = ["9" * 41]
        for rotulo, corpo in (
                ("motivos", {"numero_id": a, "numeros": ["", "abc", "123", "(01) 98765-4321", "441234567890", "(11) 8765-4321", "(11) 98765-4321",
                                                         "11987654321", "(11) 3456-7890", "٣٣", "   ", "+1 415 555 2671"]}),
                ("duplicados", {"numero_id": a, "numeros": [tel(1), tel(1), "(11) 90000-0001", tel(2)]}),
                ("do-bot", {"numero_id": a, "numeros": [TEL_BOT_A, "(42) 91111-0000", tel(1)]}),
                ("do-bot-sem-nono", {"numero_id": a, "numeros": [TEL_BOT_B[:4] + TEL_BOT_B[5:], TEL_BOT_B, tel(1)]}),
                ("do-bot-do-outro-numero", {"numero_id": b, "numeros": [TEL_BOT_A]}),
                ("arredondamento-35", {"numero_id": a, "numeros": [tel(1)], "intervalo_min_s": 30, "intervalo_max_s": 41}),
                ("arredondamento-36", {"numero_id": a, "numeros": [tel(1)], "intervalo_min_s": 30, "intervalo_max_s": 43}),
                ("padrao", {"numero_id": a, "numeros": lista(1, 3)}), ("vazia", {"numero_id": a, "numeros": []}),
                ("emoji", {"numero_id": a, "numeros": ["\U0001F600" * 40]}), ("intervalo-ruim", {"numero_id": 99999, "numeros": [tel(1)], "intervalo_min_s": 29}),
                ("numero-404", {"numero_id": 99999, "numeros": [tel(1)]}), ("numero-inativo", {"numero_id": i["d"], "numeros": [tel(1)]}),
                ("numero-desconectado", {"numero_id": i["c"], "numeros": [tel(1)]}), ("valor-41", {"numero_id": a, "numeros": longa}),
                ("2001", {"numero_id": a, "numeros": [tel(1)] * 2001}), ("2000", {"numero_id": a, "numeros": ["1" * 40] * 2000}),
                ("extra", {"numero_id": a, "numeros": [], "xyz": 1}), ("sem-numeros", {"numero_id": a}), ("sem-numero-id", {"numeros": []}),
                ("int-str", {"numero_id": a, "numeros": [], "intervalo_min_s": "30"}), ("int-float", {"numero_id": a, "numeros": [], "intervalo_max_s": 200.0}),
                ("int-bool", {"numero_id": a, "numeros": [], "intervalo_min_s": True}), ("id-0", {"numero_id": 0, "numeros": []}),
                ("id-grande", {"numero_id": 9223372036854775808, "numeros": []}), ("lista-nao-lista", {"numero_id": a, "numeros": "x"})):
            r("previa-" + rotulo, "POST", "/envios/previa", corpo)
        r("previa-nao-json", "POST", "/envios/previa", "{numero_id")
        r("previa-surrogate", "POST", "/envios/previa", '{"numero_id": 1, "numeros": ["a\\ud83db"]}')
        # 4. criação: sucesso, idempotência, conflitos e cada 422/409
        _, _, primeiro = self.criar("cria-201", chave=CH % 100, numero_id=b, nome="  Zé Ñandu  ", numeros=[tel(41), tel(41), "abc", "(11) 90000-0042"])
        self.criar("cria-200-mesma-chave", chave=CH % 100, numero_id=b, nome="outro", numeros=[tel(1)])
        self.criar("cria-chave-reutilizada-texto", chave=CH % 100, numero_id=b, texto="outro texto")
        self.criar("cria-chave-reutilizada-numero", chave=CH % 100, numero_id=a)
        self.criar("cria-lote-ativo", numero_id=b)
        self.criar("cria-maiuscula", chave=(CH % 100).upper(), numero_id=b)
        r("pausar-1", "POST", f"/envios/{primeiro}/pausar")
        self.criar("cria-lote-ativo-pausado", numero_id=b)
        r("cancelar-1", "POST", f"/envios/{primeiro}/cancelar")
        self.criar("cria-200-depois-de-cancelado", chave=CH % 100, numero_id=b)
        for rotulo, kv in (("chave", {"chave": "abc"}), ("chave-v1", {"chave": "11111111-1111-1111-8111-111111111111"}),
                           ("texto-vazio", {"texto": "   "}), ("texto-longo", {"texto": "a" * 10001}), ("texto-controle", {"texto": "a\u0001b"}),
                           ("chave-e-texto", {"chave": "x", "texto": ""}), ("texto-16385", {"texto": "a" * 16385}), ("texto-num", {"texto": 5}),
                           ("aceite-false", {"aceite": False}), ("aceite-str", {"aceite": "true"}), ("aceite-1", {"aceite": 1}), ("aceite-null", {"aceite": None}),
                           ("intervalo-29", {"intervalo_min_s": 29}), ("intervalo-3601", {"intervalo_max_s": 3601}),
                           ("intervalo-folga", {"intervalo_min_s": 100, "intervalo_max_s": 109}), ("intervalo-folga-ok", {"intervalo_min_s": 100, "intervalo_max_s": 110}),
                           ("intervalo-str", {"intervalo_min_s": "30"}), ("intervalo-float", {"intervalo_min_s": 30.0}), ("intervalo-bool", {"intervalo_max_s": True}),
                           ("janela-05-59", {"janela_inicio": "05:59"}), ("janela-22-01", {"janela_fim": "22:01"}), ("janela-curta", {"janela_inicio": "08:00", "janela_fim": "08:59"}),
                           ("janela-24", {"janela_fim": "24:00"}), ("janela-8h", {"janela_inicio": "8:00"}), ("janela-longa", {"janela_inicio": "006:00"}),
                           ("janela-texto", {"janela_inicio": "abcde"}), ("nome-201", {"nome": "n" * 201}), ("nome-branco", {"nome": "   "}),
                           ("nome-101", {"nome": "n" * 101}), ("sem-destinatarios", {"numeros": ["abc", "   "]}), ("so-do-bot", {"numeros": [TEL_BOT_A]}),
                           ("501", {"numeros": ["55119%08d" % n for n in range(501)]}), ("500", {"numeros": ["55119%08d" % n for n in range(500)]}),
                           ("numero-404", {"numero_id": 99999}), ("numero-inativo", {"numero_id": i["d"]}), ("numero-desconectado", {"numero_id": i["c"]}),
                           ("extra", {"xyz": 1}), ("valor-41", {"numeros": longa}), ("id-0", {"numero_id": 0}), ("id-grande", {"numero_id": 9223372036854775808})):
            _, _, criado = self.criar("cria-422-" + rotulo, **kv)
            if criado:
                r("cancela-" + rotulo, "POST", f"/envios/{criado}/cancelar")
        r("cria-nao-json", "POST", "/envios", "{chave")
        r("cria-sem-campos", "POST", "/envios", {})
        r("cria-lista", "POST", "/envios", [])
        r("cria-surrogate", "POST", "/envios", '{"chave": "a\\ud83db"}')
        # 5. um lote de 4 em atend-a: sem WhatsApp, bloqueado, silenciada e um normal; depois um de 5 com a falsa roteirizada
        falsa("reset", metodo="POST")
        falsa("numeros", {"sem_whatsapp": [tel(11)]})
        _, _, lote = self.criar("lote-4", numeros=lista(11, 14))
        for n in range(4):
            self.puxar(lote)
        r("lote-4-fim", "GET", f"/envios/{lote}")
        falsa("destinos", {tel(22): "500", tel(23): "400", tel(24): "recusada", tel(25): "sem_key_id"})
        _, _, lote = self.criar("lote-5", numeros=lista(21, 25))
        for n in range(5):
            self.puxar(lote)
        r("lote-5-fim", "GET", f"/envios/{lote}")
        falsa("destinos", {})
        # 6. pausar no meio, puxar (nada sai), retomar, puxar (sai), cancelar com pendentes
        _, _, lote = self.criar("lote-pausa", numeros=lista(31, 34))
        self.puxar(lote)
        r("pausa-pausar", "POST", f"/envios/{lote}/pausar")
        r("pausa-pausar-de-novo", "POST", f"/envios/{lote}/pausar")
        self.puxar_sem_efeito(lote)
        r("pausa-detalhe", "GET", f"/envios/{lote}")
        r("pausa-retomar", "POST", f"/envios/{lote}/retomar")
        r("pausa-retomar-de-novo", "POST", f"/envios/{lote}/retomar")
        self.estacionar(lote)
        self.puxar(lote)
        r("pausa-cancelar", "POST", f"/envios/{lote}/cancelar")
        r("pausa-cancelar-de-novo", "POST", f"/envios/{lote}/cancelar")
        r("pausa-retomar-cancelado", "POST", f"/envios/{lote}/retomar")
        r("pausa-404", "POST", "/envios/99999/pausar")
        r("pausa-0", "POST", "/envios/0/cancelar")
        r("pausa-abc", "POST", "/envios/abc/retomar")
        # 7. cinco recusas seguidas pausam com falhas_seguidas; retomar zera
        falsa("destinos", {tel(n): "400" for n in range(41, 46)})
        _, _, lote = self.criar("lote-falhas", numero_id=b, numeros=lista(41, 47))
        for n in range(5):
            self.puxar(lote)
        r("falhas-pausado", "GET", f"/envios/{lote}")
        self.puxar_sem_efeito(lote)
        falsa("destinos", {})
        r("falhas-retomar", "POST", f"/envios/{lote}/retomar")
        self.estacionar(lote)
        self.puxar(lote)
        r("falhas-depois", "GET", f"/envios/{lote}?limite=10")
        r("falhas-cancelar", "POST", f"/envios/{lote}/cancelar")
        # 8. o número cai no meio: pausa com numero_desconectado; retomar dá 409
        _, _, lote = self.criar("lote-cai", numero_id=b, numeros=lista(51, 53))
        self.puxar(lote)
        self.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?", (b,))
        self.esperar(lambda: self.lote(lote)["estado"] == "pausado")
        r("cai-pausado", "GET", f"/envios/{lote}")
        r("cai-retomar", "POST", f"/envios/{lote}/retomar")
        self.sql("UPDATE numero SET status = 'conectado' WHERE id = ?", (b,))
        r("cai-cancelar", "POST", f"/envios/{lote}/cancelar")
        # 9. o teto: o 500º sai, o 501º espera a abertura de amanhã
        _, _, lote = self.criar("lote-teto", numero_id=i["t"], numeros=lista(61, 62))
        self.puxar(lote)
        self.puxar(lote, adiado=True)
        r("teto-detalhe", "GET", f"/envios/{lote}")
        self.registrar_minuto("teto-proximo", lote)
        r("teto-cancelar", "POST", f"/envios/{lote}/cancelar")
        # 10. fora da janela: o lote fica pendente com o proximo_envio_em na próxima abertura
        h = datetime.now().hour
        inicio, fim = (f"{h + 2:02d}:00", f"{h + 3:02d}:00") if h <= 18 else ("06:00", "07:00")
        _, _, lote = self.criar("lote-janela", numeros=lista(65, 66), janela_inicio=inicio, janela_fim=fim)
        self.puxar(lote, adiado=True)
        r("janela-detalhe", "GET", f"/envios/{lote}")
        self.registrar_minuto("janela-proximo", lote)
        r("janela-cancelar", "POST", f"/envios/{lote}/cancelar")
        # 11. reinício no meio: a falsa segura o sendText do 1º item de um lote de 2; o processo morre; o item volta 301 s no tempo e o
        # mesmo lado sobe de novo; o 1º fica incerto (um sendText só para ele) e o 2º sai uma vez
        _, _, lote = self.criar("lote-reinicio", numero_id=b, numeros=lista(71, 72))
        falsa("segurar", {"sendtext": True})
        puxado = iso(datetime.now() - timedelta(seconds=1))
        self.sql("UPDATE atendimento_envio_lote SET proximo_envio_em = ? WHERE id = ?", (puxado, lote))
        self.esperar(lambda: any(p["rota"] == "sendtext" for p in json.loads(falsa("pedidos", metodo="GET")[1])))
        self.esperar(lambda: self.sql("SELECT estado FROM atendimento_envio_item WHERE lote_id = ? AND ordem = 0", (lote,))[0][0] == "enviando")
        self.matar()
        self.sql("UPDATE atendimento_envio_item SET reservado_em = ? WHERE lote_id = ? AND estado = 'enviando'",
                 (iso(datetime.now() - timedelta(seconds=301)), lote))
        falsa("soltar", metodo="POST")
        self.subir()
        self.esperar(lambda: self.sql("SELECT estado FROM atendimento_envio_item WHERE lote_id = ? AND ordem = 0", (lote,))[0][0] == "incerto")
        self.estacionar(lote)
        self.puxar(lote)
        r("reinicio-detalhe", "GET", f"/envios/{lote}")
        # 12. dois lotes ao mesmo tempo, um em cada número (isolamento)
        _, _, la = self.criar("iso-a", numero_id=a, numeros=lista(81, 82), texto="texto do A")
        _, _, lb = self.criar("iso-b", numero_id=b, numeros=lista(81, 82), texto="texto do B")
        self.puxar(la)
        self.puxar(lb)
        r("iso-lista", "GET", "/envios?limite=3")
        r("iso-cancelar-a", "POST", f"/envios/{la}/cancelar")
        r("iso-cancelar-b", "POST", f"/envios/{lb}/cancelar")
        # 13. permissões
        for rotulo, metodo, caminho, corpo, quem in (
                ("sem-token", "GET", "/envios", None, None), ("sem-token-post", "POST", "/envios", {}, None), ("leitor-lista", "GET", "/envios", None, "leitor"),
                ("leitor-detalhe", "GET", f"/envios/{i['concluido']}", None, "leitor"),
                ("leitor-previa", "POST", "/envios/previa", {"numero_id": a, "numeros": []}, "leitor"),
                ("leitor-cria", "POST", "/envios", {}, "leitor"), ("leitor-pausar", "POST", f"/envios/{i['concluido']}/pausar", None, "leitor"),
                ("sem-funcao-lista", "GET", "/envios", None, "sem_funcao"), ("sem-funcao-cria", "POST", "/envios", {}, "sem_funcao"),
                ("sem-funcao-cancelar", "POST", f"/envios/{i['concluido']}/cancelar", None, "sem_funcao")):
            r("perm-" + rotulo, metodo, caminho, corpo, quem)
        # o lote de um usuário com a função: login e usuario_id dele
        self.sql("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (1, 'atendimento_envio_massa', 'editar') "
                 "ON CONFLICT(usuario_id, funcao) DO UPDATE SET nivel = 'editar'")
        status, texto, lote = self.criar("perm-leitor-editar", _quem="leitor", numero_id=a)
        if lote:
            r("perm-cancelar", "POST", f"/envios/{lote}/cancelar", None, "leitor")

    def dump(self):
        time.sleep(1.0)  # a auditoria é gravada depois da resposta
        c = sqlite3.connect(self.db, timeout=15)
        try:
            def tabela(sql):
                return [[normal(v) if isinstance(v, str) else v for v in linha] for linha in c.execute(sql)]
            return {t: tabela(f"SELECT * FROM {t} ORDER BY 1, 2") for t in (
                "atendimento_envio_lote", "atendimento_envio_item", "conversa", "mensagem", "mensagem_enviada", "atendimento_conversa",
                "atendimento_evento", "painel_auditoria")}
        finally:
            c.close()


def pedidos_da_falsa():
    pedidos = json.loads(falsa("pedidos?limpar=1", metodo="GET")[1])
    return [[p["metodo"], p["caminho"], p["corpo"], p["apikey_ok"]] for p in pedidos if p["rota"] in ("sendtext", "numeros")]


def rodar_lado(lado, base, jar):
    db = base.with_name(f"{base.stem}-{lado}.db")
    pn.apagar_banco(db)
    p, _ = pn.subir("python", "ATENDIMENTO", db, jar, db.with_suffix(".migracao.log"), token_dono())
    pn.parar(p)
    ids = None
    for tentativa in range(10):
        time.sleep(1)
        try:
            ids = semear(db)
            break
        except sqlite3.OperationalError:
            if tentativa == 9:
                raise
    falsa("reset", metodo="POST")
    l = Lado(lado, lado, db, ids, jar)
    l.subir()
    try:
        falsa("reset", metodo="POST")  # o que a subida fez na Evolution não entra na comparação
        falsa("instancias", {n: {"state": "open", "ownerJid": None, "token": "t"} for n in ("atend-a", "atend-b", "atend-t", "atend-r")})
        l.sequencia()
        final = {"banco": l.dump(), "falsa": pedidos_da_falsa()}
    finally:
        l.matar()
    return l, final


def comparar(a, fa, b, fb) -> int:
    dif = 0
    for pa, pb in zip(a.passos, b.passos):
        if pa != pb:
            dif += 1
            print(f"  DIFERENÇA no passo {pa[0]}: status {pa[1]} x {pb[1]}")
            if DETALHES or pa[1] == pb[1]:
                print(f"    {a.nome}: {pa[2][:700]!r}\n    {b.nome}: {pb[2][:700]!r}")
    if len(a.passos) != len(b.passos):
        dif += 1
        print(f"  DIFERENÇA: {len(a.passos)} passos x {len(b.passos)}")
    if a.minutos != b.minutos:
        dif += 1
        print(f"  DIFERENÇA nos horários fixados pela regra: {a.minutos} x {b.minutos}")
    for tabela in fa["banco"]:
        if fa["banco"][tabela] != fb["banco"][tabela]:
            dif += 1
            print(f"  DIFERENÇA na tabela {tabela}")
            if DETALHES:
                for x, y in zip(fa["banco"][tabela], fb["banco"][tabela]):
                    if x != y:
                        print(f"    {x}\n    {y}")
    if fa["falsa"] != fb["falsa"]:
        dif += 1
        print(f"  DIFERENÇA nos pedidos à Evolution falsa ({len(fa['falsa'])} x {len(fb['falsa'])})")
        for x, y in zip(fa["falsa"], fb["falsa"]):
            if x != y:
                print(f"    {x}\n    {y}")
                break
    print(f"  {len(a.passos)} passos comparados; tabelas: {', '.join(fa['banco'])}; sendText do lado {a.nome}: "
          f"{sum(1 for p in fa['falsa'] if 'sendText' in p[1])}, do lado {b.nome}: {sum(1 for p in fb['falsa'] if 'sendText' in p[1])}")
    return dif


def conferir_destinos(falsa_lado, nome) -> int:
    erros = 0
    for metodo, caminho, corpo, apikey in falsa_lado:
        if "sendText" in caminho:
            alvo = str((corpo or {}).get("number", "")).split("@")[0]
            if not SINTETICO.fullmatch(alvo) or not apikey:
                print(f"  ERRO: o lado {nome} mandou sendText para um telefone fora do seed")
                erros += 1
    return erros


def portas_escutando():
    abertas = []
    for porta in range(FAIXA[0], FAIXA[1] + 1):
        s = socket.socket()
        s.settimeout(0.05)
        if s.connect_ex(("127.0.0.1", porta)) == 0:
            abertas.append(porta)
        s.close()
    return abertas


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--db")
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true")
    args = ap.parse_args()
    global DETALHES
    DETALHES = args.detalhes
    base = Path(args.db or r"C:\Temp\par16\par.db")
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    agora = datetime.now()
    if not (6 * 60 + 20 <= agora.hour * 60 + agora.minute <= 21 * 60 + 40):
        sys.exit("Recusado: a hora local precisa estar entre 06:20 e 21:40 (a janela mais larga é 06:00-22:00 e a corrida leva minutos).")
    if time.timezone != 10800:
        sys.exit("Recusado: o fuso da máquina precisa ser America/Sao_Paulo (UTC-3) para o Python e o Java terem a mesma hora local.")
    jar = None
    if not args.so_python:
        padrao = Path(r"C:\Temp\par16\app.jar")
        jar = Path(args.jar) if args.jar else (padrao if padrao.exists() else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None))
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests e copie para C:\\Temp\\par16\\app.jar, ou passe --jar.")
    # a porta da falsa tem de estar livre (senão pode ser outra coisa) e, depois de subir a nossa, responder a assinatura
    ocupada = socket.socket()
    ocupada.settimeout(0.3)
    if ocupada.connect_ex(("127.0.0.1", PORTA_EVOLUTION)) == 0:
        sys.exit(f"Recusado: a porta {PORTA_EVOLUTION} já está em uso; nenhum lado foi subido.")
    ocupada.close()
    evolution = evolution_falsa.iniciar(PORTA_EVOLUTION)
    status, corpo = pedir(PORTA_EVOLUTION, "GET", "/_controle/ping")
    if status != 200 or FALSA_EVOLUTION not in corpo.decode():
        sys.exit("Recusado: a porta da Evolution não respondeu a assinatura da evolution_falsa.py; nenhum lado foi subido.")
    servidores = [evolution]
    for porta, manipulador in ((PORTA_ANTHROPIC, AnthropicSentinela), (PORTA_EMPRESA, EmpresaSentinela)):
        s = ThreadingHTTPServer(("127.0.0.1", porta), manipulador)
        s.daemon_threads = True
        threading.Thread(target=s.serve_forever, daemon=True).start()
        servidores.append(s)
    atexit.register(evolution.server_close)
    print("=== ATENDIMENTO, envio em massa ===")
    a, fa = rodar_lado("python", base.with_name(f"{base.stem}-a.db"), jar)
    b, fb = rodar_lado("python" if args.so_python else "java", base.with_name(f"{base.stem}-b.db"), jar)
    b.nome = "python2" if args.so_python else "java"
    total = comparar(a, fa, b, fb)
    total += conferir_destinos(fa["falsa"], a.nome) + conferir_destinos(fb["falsa"], b.nome)
    posts = [p for p in AnthropicSentinela.pedidos if p[0] == "POST"]
    if posts:
        print(f"  ERRO: a Anthropic falsa recebeu {len(posts)} POST (a trava da spec 16: zero)")
        total += 1
    if EmpresaSentinela.pedidos:
        print(f"  ERRO: a empresa falsa recebeu {len(EmpresaSentinela.pedidos)} pedido(s) (a trava da spec 16: zero)")
        total += 1
    for s in servidores:
        s.shutdown()
        s.server_close()
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print(f"Portas {FAIXA[0]}-{FAIXA[1]} ainda escutando:", portas_escutando() or "nenhuma")
    sys.exit(1 if total else 0)


if __name__ == "__main__":
    main()
