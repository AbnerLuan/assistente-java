"""Paridade Python x Java das rotas do painel do ATENDIMENTO (spec 14), no mesmo SQLite sintético e com as falsas no loopback.

Rotas: conversas (lista, detalhe, mensagens, estado), envio pela conversa, imagem, config do número, comandos, modos, resumo, custos,
grupos, aguardando, bloqueios e exclusão por titular. Compara status, Content-Type, os cabeçalhos e o TEXTO CRU de cada corpo (os bytes
da imagem por SHA-256), os pedidos que a Evolution falsa recebeu (caminho, query, corpo JSON, apikey) e, no fim, as tabelas
atendimento_config, atendimento_conversa, atendimento_evento, bloqueio_contato, conversa, mensagem, mensagem_enviada,
atendimento_envio_painel, uso e painel_auditoria. Só os horários gerados (AAAA-MM-DDTHH:MM:SS no texto) são normalizados.

Uso: paridade_painel_atendimento.py [--config empresa|nuvem|ambas] [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes]
     Sem --db o banco-base é C:/Temp/par14/par.db (fora dos repos); sem --jar, o jar é C:/Temp/par14/app.jar ou o de target/.

TRAVA ABSOLUTA (nunca a Evolution, a Anthropic nem o endpoint da empresa reais): só falsas em 127.0.0.1 nas portas abaixo; recusa rodar,
ANTES de subir qualquer lado, se EVOLUTION_URL ou ANTHROPIC_BASE_URL do ambiente não forem exatamente os endereços abaixo, se houver
ATENDIMENTO_LLM_URL, ATENDIMENTO_LLM_AUTH_VALOR ou ATENDIMENTO_LLM_MODO (ou qualquer ATENDIMENTO_LLM_*) no ambiente, se houver um .env no
diretório de trabalho ou se o banco for um memoria.db. Termina com erro se a Anthropic falsa receber qualquer POST /v1/messages.
Nenhum segredo real, nenhum JID real: telefones 55429... e 5500000000NNN, grupos 1203630000000000NN@g.us.

Portas (faixa 19400-19499): Evolution falsa 19401, Anthropic falsa 19402 (só GET /v1/models), Python 19410 e Java 19420. Um lado por vez,
cada um num banco novo do mesmo seed (o envio grava e a falsa registra os pedidos).

Duas configurações: empresa (sem URL, só a lista de reserva dos modelos) e nuvem (ATENDIMENTO_PROVEDOR=nuvem e ANTHROPIC_API_KEY sintética,
que só serve ao GET /v1/models). Seed sem nada para o agendador, a retomada nem os realertas rodarem: meta.atendimento_vivo_em com a hora da
subida, nenhum responder_em, nenhum pedido em aberto e as conversas aguardando com alertas_enviados=2. O script não roda entre 23:45 e 00:01.
Imprime TOTAL DIFERENÇAS: N por configuração.
"""
import os
import sys
from pathlib import Path

PORTA_EVOLUTION, PORTA_ANTHROPIC, PORTA_PYTHON, PORTA_JAVA = 19401, 19402, 19410, 19420
FAIXA = (19400, 19499)
ENDERECOS = {"EVOLUTION_URL": f"http://127.0.0.1:{PORTA_EVOLUTION}", "ANTHROPIC_BASE_URL": f"http://127.0.0.1:{PORTA_ANTHROPIC}"}


def _recusas(argv) -> list:
    """Tudo o que impede a corrida, conferido antes de importar ou subir qualquer coisa. Nunca imprime o valor de uma variável."""
    motivos = []
    for variavel, esperado in ENDERECOS.items():
        if os.environ.get(variavel) != esperado:
            motivos.append(f"{variavel} precisa ser exatamente {esperado} (a falsa desta paridade); "
                           + ("a variável está ausente" if variavel not in os.environ else "o valor do ambiente é outro"))
    for variavel in sorted(os.environ):
        if variavel.upper().startswith("ATENDIMENTO_LLM_"):
            motivos.append(f"{variavel} está no ambiente: não há empresa nesta paridade e ela não roda com a variável")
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
    print("Recusado: " + "; ".join(_motivos) + ". Nenhum lado foi subido e nada saiu para a rede.")
    sys.exit(2)

import argparse, atexit, hashlib, http.client, json, re, socket, sqlite3, threading, time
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
CHAVE_ANTHROPIC = "sk-sintetica-paridade-14"
DETALHES = False
DIAS = ("seg", "ter", "qua", "qui", "sex", "sab", "dom")
TODOS = json.dumps({d: [["00:00", "23:59"]] for d in DIAS})
GRUPO_1, GRUPO_2 = "120363000000000011@g.us", "120363000000000012@g.us"
CH = "%08d-1111-4111-8111-111111111111"
CABECALHOS = ("content-type", "cache-control", "x-content-type-options", "content-disposition")
JPEG = b"\xff\xd8\xff\xe0" + b"0" * 36
PNG = b"\x89PNG\r\n\x1a\n" + b"0" * 32
GIF = b"GIF89a" + b"0" * 34
WEBP = b"RIFF\0\0\0\0WEBP" + b"0" * 28
PROCESSOS = pn.PROCESSOS


# --- ambiente dos lados ---

_ambiente_base = pn.ambiente
CONFIG_ATUAL = {"nome": "empresa"}


def ambiente(perfil: str, db: Path) -> dict:
    env = _ambiente_base(perfil, db)
    assert env["EVOLUTION_URL"] == ENDERECOS["EVOLUTION_URL"], "a paridade só fala com a Evolution falsa"
    env.update({"ANTHROPIC_BASE_URL": ENDERECOS["ANTHROPIC_BASE_URL"],
                "ASSISTENTE_ATENDIMENTO_TAREFAS_DE_FUNDO": "true",   # a propriedade assistente.atendimento.tarefas-de-fundo do Java
                "JAVA_TOOL_OPTIONS": "-Duser.timezone=America/Sao_Paulo -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8"})
    if CONFIG_ATUAL["nome"] == "nuvem":
        env.update({"ATENDIMENTO_PROVEDOR": "nuvem", "ANTHROPIC_API_KEY": CHAVE_ANTHROPIC})
    assert not any(k.upper().startswith("ATENDIMENTO_LLM_") for k in env)
    return env


pn.ambiente = ambiente


# --- Anthropic falsa: só GET /v1/models; qualquer POST /v1/messages é contado e recusado (a trava) ---

class AnthropicFalsa(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    pedidos: list = []

    def log_message(self, *args):
        pass

    def _responder(self, status, corpo):
        dados = json.dumps(corpo).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(dados)))
        self.end_headers()
        self.wfile.write(dados)

    def do_GET(self):
        if self.path == "/_controle/reset":
            AnthropicFalsa.pedidos.clear()
            return self._responder(200, {"ok": True})
        AnthropicFalsa.pedidos.append(("GET", self.path.split("?")[0]))
        if self.path.startswith("/v1/models"):
            modelo = {"type": "model", "id": "claude-modelo-sintetico", "display_name": "Modelo Sintético",
                      "created_at": "2026-01-01T00:00:00Z"}
            return self._responder(200, {"data": [modelo], "has_more": False, "first_id": modelo["id"], "last_id": modelo["id"]})
        self._responder(404, {"erro": "fora do recorte"})

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        self.rfile.read(n)
        if self.path == "/_controle/reset":
            AnthropicFalsa.pedidos.clear()
            return self._responder(200, {"ok": True})
        AnthropicFalsa.pedidos.append(("POST", self.path.split("?")[0]))
        self._responder(500, {"erro": "a paridade do painel nunca chama o provedor"})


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
        # (instância, apelido, status, ativo, telefone, modo, horário)
        numeros = [("atend-a", "Vendas", "conectado", 1, "5500000000021", "desligado", TODOS),
                   ("atend-b", "Suporte", "conectado", 1, "5500000000022", "desligado", "{}"),
                   ("atend-inativo", "Inativo", "conectado", 0, "5500000000023", "desligado", "{}"),
                   ("atend-desc", "Desconectado", "desconectado", 1, "5500000000024", "desligado", "{}"),
                   ("principal-outro", "Do outro perfil", "conectado", 1, "5500000000025", "desligado", "{}"),
                   ("atend-lim", "Limite", "conectado", 1, "5500000000026", "desligado", "{}"),
                   ("atend-fer", "Feriados", "conectado", 1, "5500000000027", "desligado", '{"feriados": ["2026-12-25"]}'),
                   ("atend-fer-hoje", "Feriado de hoje", "conectado", 1, "5500000000028", "desligado",
                    json.dumps({d: [["00:00", "23:59"]] for d in DIAS} | {"feriados": [hoje.isoformat()]}))]
        for instancia, apelido, status, ativo, telefone, modo, horario in numeros:
            c.execute("INSERT INTO numero (instancia, apelido, status, ativo, telefone, criado_em) VALUES (?,?,?,?,?,?)",
                      (instancia, apelido, status, ativo, telefone, iso(agora)))
        ids = {r[0]: r[1] for r in c.execute("SELECT instancia, id FROM numero")}
        for instancia, apelido, status, ativo, telefone, modo, horario in numeros:
            c.execute("INSERT INTO atendimento_config (numero_id, modo, agrupamento_s, carencia_s, retorno_ia_min, horario_json, fuso, "
                      "alerta_sem_resposta_min, mensagem_transferencia, atualizado_em) VALUES (?,?,3600,7200,30,?,'America/Sao_Paulo',10,"
                      "'Vou verificar os detalhes com atenção e já te retorno.',?)", (ids[instancia], modo, horario, iso(agora)))
        a, b, lim = ids["atend-a"], ids["atend-b"], ids["atend-lim"]

        def conversa(numero, jid, apelido, estado, destino=("MODULO", None, "atendimento"), tipo="individual", criada="2026-10-01T09:00:00",
                     ultima=None, **linha):
            c.execute("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, "
                      "limite_diario_usd, criada_em, ultima_mensagem_em) VALUES (?,?,?,?,?,?,?,1,1.0,?,?)",
                      (numero, jid, apelido, tipo, *destino, criada, ultima))
            cid = c.execute("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?", (numero, jid)).fetchone()[0]
            if destino[0] == "MODULO" and estado:
                cols = ["conversa_id", "estado", "atualizado_em", *linha]
                c.execute(f"INSERT INTO atendimento_conversa ({', '.join(cols)}) VALUES ({', '.join('?' * len(cols))})",
                          [cid, estado, "2026-10-01T09:00:00", *linha.values()])
            return cid

        def msg(cid, jid, papel, texto, quando, wa=None, autor=None):
            c.execute("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em, wa_msg_id) "
                      "VALUES (?,?,?,?,?,?,?,?)", (cid, jid, papel, jid if papel == "user" else None, autor, texto, quando, wa))

        cli = lambda n: f"5542999990{n:03d}@s.whatsapp.net"
        ia = conversa(a, cli(1), "Zé Ñandu", "ia", ultima="2026-10-05T10:00:00", ultimo_cliente_em="2026-10-05T10:00:00")
        hum = conversa(a, cli(2), "Ana", "humano", ultima="2026-10-05T10:00:00")  # mesmo horário: empate
        sil = conversa(a, cli(3), "Bia", "silenciada", ultima="2026-10-06T10:00:00")
        aguarda = conversa(a, cli(4), "Caio", "humano", ultima="2026-10-07T10:00:00", aguardando_humano_desde="2026-10-07T09:00:00",
                           motivo_transferencia="cliente quer cancelar", alertas_enviados=2, ultimo_cliente_em="2026-10-07T09:00:00")
        aguarda2 = conversa(b, cli(4), "Caio B", "humano", ultima="2026-10-07T10:30:00", aguardando_humano_desde="2026-10-07T09:30:00",
                            motivo_transferencia="enviando:muitos_turnos", alertas_enviados=2)
        conversa(b, cli(1), "Zé Ñandu B", "ia", ultima="2026-10-08T10:00:00")
        bloq = conversa(a, cli(5), "Dani", "silenciada", ultima="2026-10-02T10:00:00")
        conversa(a, cli(6), "Do agente", None, destino=("AGENTE", 101, None), ultima="2026-10-09T10:00:00")
        conversa(a, "120363000000000099@g.us", "Grupo", "ia", tipo="grupo", ultima="2026-10-09T11:00:00")
        c.execute("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?,?,?,?)", (a, cli(5), "pediu", "2026-10-02T10:00:00"))
        # mensagens: carimbo, marcador, escape, 130 caracteres, imagem com wa_msg_id
        msg(ia, cli(1), "user", "[segunda-feira, 05/10/2026 09:00] oi tudo bem", "2026-10-05T09:00:00", "W1")
        msg(ia, cli(1), "assistant", "Olá, em que posso ajudar?", "2026-10-05T09:01:00", None)
        msg(ia, cli(1), "user", "[imagem] foto da nota", "2026-10-05T09:02:00", "WIMG1")
        msg(ia, cli(1), "user", "\\[imagem] digitado", "2026-10-05T09:03:00", "W2")
        msg(ia, cli(1), "atendente", "[imagem] do celular", "2026-10-05T09:04:00", "WIMG2")
        msg(ia, cli(1), "user", "[áudio] ouvi", "2026-10-05T09:05:00", "WAUD")
        msg(ia, cli(1), "user", "x" * 130, "2026-10-05T10:00:00", "W3")
        for i in range(105):
            msg(hum, cli(2), "user" if i % 2 == 0 else "atendente", f"mensagem {i:03d}", f"2026-10-05T{9 + i // 60:02d}:{i % 60:02d}:00", f"WH{i}")
        msg(aguarda, cli(4), "user", "[segunda-feira, 07/10/2026 09:00] quero cancelar meu pedido", "2026-10-07T09:00:00", "WA1")
        msg(aguarda2, cli(4), "user", "outra mensagem da B", "2026-10-07T09:30:00", "WB1")
        msg(bloq, cli(5), "user", "oi", "2026-10-02T10:00:00", "WBL")
        c.execute("INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) "
                  "VALUES (?,'estado_alterado','ia','humano','painel','{\"wa_msg_id\": \"W1\", \"x\": 1.5}','2026-10-05T10:00:00')", (hum,))
        c.execute("INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) "
                  "VALUES (?,'nota',NULL,NULL,'sistema','{}','2026-10-05T10:01:00')", (hum,))
        # pedidos reais e de sombra (um sem avaliação); o horário e o json ficam como o Python grava
        c.execute("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, acao, mensagens_json, motivo, provedor) "
                  "VALUES ('pedido-real-1',?,'real','2026-10-05T09:10:00','2026-10-05T09:10:02','responder',?,'ok','empresa')",
                  (hum, '[{"texto": "olá", "n": 1.5e-07}]'))
        c.execute("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, acao, provedor) "
                  "VALUES ('pedido-sombra-1',?,'sombra','2026-10-05T09:20:00','2026-10-05T09:20:02','responder','empresa')", (hum,))
        # uso: hoje, 29 e 30 dias atrás (a de 30 fica fora da janela de custos)
        for dias, custo in ((0, 0.25), (29, 1.5), (30, 9.0)):
            c.execute("INSERT INTO uso (conversa_id, jid, modelo, tipo, criado_em, custo_usd) VALUES (?,?,'modelo-falso','atendimento_resposta',?,?)",
                      (ia, cli(1), f"{(hoje - timedelta(days=dias)).isoformat()}T09:00:00", custo))
        c.execute("INSERT INTO uso (conversa_id, jid, modelo, tipo, criado_em, custo_usd) VALUES (?,?,'modelo-falso','atendimento_resposta',?,?)",
                  (aguarda2, cli(4), f"{hoje.isoformat()}T09:00:00", 7.0))
        c.execute("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?,?,NULL,?)", (a, "ECO-SEED", iso(agora)))
        c.execute("INSERT INTO meta (chave, valor) VALUES ('atendimento_vivo_em', ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor", (iso(agora),))
        # usuários do painel
        grades = {1: ("leitor", 0, {"atendimento_config": "ver", "atendimento_conversas": "ver"}),
                  2: ("sem-envio", 0, {"atendimento_conversas": "editar", "atendimento_bloqueios": "editar"}),
                  3: ("trocar", 1, {"atendimento_conversas": "editar"})}
        for uid, (login, trocar, grade) in grades.items():
            c.execute("INSERT INTO painel_usuario (id, login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, atualizado_em) "
                      "VALUES (?,?,?,'x',1,1,?,'2026-10-01T00:00:00','2026-10-01T00:00:00')", (uid, login, login, trocar))
            for funcao, nivel in grade.items():
                c.execute("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?,?,?)", (uid, funcao, nivel))
        c.commit()
        return {"a": a, "b": b, "lim": lim, "ia": ia, "hum": hum, "sil": sil, "aguarda": aguarda, "aguarda2": aguarda2, "bloq": bloq,
                "inativo": ids["atend-inativo"], "desc": ids["atend-desc"], "outro": ids["principal-outro"], "fer": ids["atend-fer"],
                "ferhoje": ids["atend-fer-hoje"], "msg_img": c.execute("SELECT id FROM mensagem WHERE wa_msg_id='WIMG1'").fetchone()[0],
                "msg_img2": c.execute("SELECT id FROM mensagem WHERE wa_msg_id='WIMG2'").fetchone()[0],
                "msg_aud": c.execute("SELECT id FROM mensagem WHERE wa_msg_id='WAUD'").fetchone()[0],
                "msg_txt": c.execute("SELECT id FROM mensagem WHERE wa_msg_id='W2'").fetchone()[0],
                "msg_b": c.execute("SELECT id FROM mensagem WHERE wa_msg_id='WB1'").fetchone()[0],
                "agente": c.execute("SELECT id FROM conversa WHERE destino_tipo='AGENTE'").fetchone()[0],
                "grupo": c.execute("SELECT id FROM conversa WHERE tipo_jid='grupo'").fetchone()[0], "cli": cli}
    finally:
        c.close()


# --- HTTP cru ---

def pedir(porta, metodo, caminho, corpo=None, token=None):
    dados = corpo.encode() if isinstance(corpo, str) else (json.dumps(corpo).encode() if corpo is not None else None)
    cab = {"Content-Type": "application/json"} if dados is not None else {}
    if token:
        cab["Authorization"] = f"Bearer {token}"
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=60)
    try:
        con.request(metodo, caminho, body=dados, headers=cab)
        r = con.getresponse()
        return r.status, {k.lower(): v for k, v in r.getheaders() if k.lower() in CABECALHOS}, r.read()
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
    def __init__(self, nome, porta, db, ids):
        self.nome, self.porta, self.db, self.ids = nome, porta, db, ids
        self.passos: list = []
        self.dono, self.leitor, self.sem_envio, self.trocar = token_dono(), token_usuario(1), token_usuario(2), token_usuario(3)

    def req(self, rotulo, metodo, caminho, corpo=None, quem="dono"):
        token = {"dono": self.dono, "leitor": self.leitor, "sem_envio": self.sem_envio, "trocar": self.trocar, None: None}[quem]
        status, cab, dados = pedir(self.porta, metodo, "/api/atendimento" + caminho, corpo, token)
        tipo = cab.get("content-type", "")
        if not tipo.startswith("image/"):
            # o Java soma cabeçalhos de segurança do Spring em toda resposta (desvio herdado das specs 02-06): só a imagem compara os quatro
            cab = {"content-type": tipo}
        if tipo.startswith("image/"):
            texto = "sha256:" + hashlib.sha256(dados).hexdigest()
        else:
            texto = normal(dados.decode("utf-8", errors="replace"))
        self.passos.append((rotulo, status, cab, texto))
        return status, texto

    def sequencia(self):
        i = self.ids
        a, b, ia, hum, cli = i["a"], i["b"], i["ia"], i["hum"], i["cli"]
        r = self.req
        # --- lista, detalhe e mensagens ---
        r("lista", "GET", "/conversas")
        for rotulo, q in (("num", f"numero_id={a}"), ("ia", "estado=ia"), ("hum", "estado=humano"), ("sil", "estado=silenciada"),
                          ("aguardando", "estado=aguardando"), ("aguardando+num", f"estado=aguardando&numero_id={b}"),
                          ("busca-ze", "busca=ze"), ("busca-jid", "busca=99990"), ("busca-pct", "busca=%25"), ("busca-us", "busca=_"),
                          ("busca-barra", "busca=%5C"), ("busca-longa", "busca=" + "x" * 101), ("busca-espacos", "busca=%20%20"),
                          ("limite0", "limite=0"), ("limite201", "limite=201"), ("estado-ruim", "estado=talvez"), ("num-abc", "numero_id=abc"),
                          ("antes0", "antes_de=0"), ("antes-inexistente", "antes_de=99999"), ("limite2", "limite=2")):
            r("lista:" + rotulo, "GET", "/conversas?" + q)
        # a paginação completa de 2 em 2
        antes = None
        for pagina in range(8):
            _, texto = r(f"pagina{pagina}", "GET", f"/conversas?limite=2" + (f"&antes_de={antes}" if antes else ""))
            try:
                itens = json.loads(texto)
            except ValueError:
                break
            if len(itens) < 2:
                break
            antes = itens[-1]["conversa_id"]
        for rotulo, caminho in (("detalhe", f"/conversas/{ia}"), ("detalhe-l1", f"/conversas/{hum}?limite=1"),
                                ("detalhe-l500", f"/conversas/{hum}?limite=500"), ("detalhe-l501", f"/conversas/{ia}?limite=501"),
                                ("detalhe-100", f"/conversas/{hum}?limite=100"), ("detalhe-aguarda", f"/conversas/{i['aguarda2']}"),
                                ("detalhe-agente", f"/conversas/{i['agente']}"), ("detalhe-0", "/conversas/0"), ("detalhe-abc", "/conversas/abc"),
                                ("detalhe-grande", "/conversas/99999999999999999999"), ("detalhe-inexistente", "/conversas/99999")):
            r(rotulo, "GET", caminho)
        proximo = None
        for pagina in range(6):
            _, texto = r(f"mensagens{pagina}", "GET", f"/conversas/{hum}/mensagens?limite=50" + (f"&antes_de={proximo}" if proximo else ""))
            try:
                proximo = json.loads(texto).get("proximo")
            except ValueError:
                break
            if not proximo:
                break
        r("mensagens-l201", "GET", f"/conversas/{hum}/mensagens?limite=201")
        r("mensagens-404", "GET", "/conversas/99999/mensagens")
        # --- estado ---
        for rotulo, conv, corpo in (("estado-humano", ia, {"estado": "humano"}), ("estado-humano2", ia, {"estado": "humano"}),
                                    ("estado-ia", ia, {"estado": "ia"}), ("estado-silenciada", ia, {"estado": "silenciada"}),
                                    ("estado-ia-aguarda", i["aguarda"], {"estado": "ia"}), ("estado-bloqueado-ia", i["bloq"], {"estado": "ia"}),
                                    ("estado-bloqueado-hum", i["bloq"], {"estado": "humano"}), ("estado-bloqueado-sil", i["bloq"], {"estado": "silenciada"}),
                                    ("estado-ruim", ia, {"estado": "x"}), ("estado-vazio", ia, {}), ("estado-404", 99999, {"estado": "ia"}),
                                    ("estado-agente", i["agente"], {"estado": "ia"}), ("estado-lista", ia, [])):
            r(rotulo, "POST", f"/conversas/{conv}/estado", corpo)
        r("estado-nao-json", "POST", f"/conversas/{ia}/estado", "{estado")
        # --- envio pela conversa ---
        falsa("reset", metodo="POST")
        falsa("falhas", {})
        c1 = CH % 1
        r("env-201", "POST", f"/conversas/{hum}/mensagens", {"chave": c1, "texto": "  Olá, tudo bem?  "})
        r("env-200", "POST", f"/conversas/{hum}/mensagens", {"chave": c1, "texto": "Olá, tudo bem?"})
        r("env-outra-chave", "POST", f"/conversas/{hum}/mensagens", {"chave": CH % 2, "texto": "Olá, tudo bem?"})
        r("env-maiuscula", "POST", f"/conversas/{hum}/mensagens", {"chave": (CH % 3).upper(), "texto": "maiuscula"})
        r("env-chave-reutilizada", "POST", f"/conversas/{hum}/mensagens", {"chave": c1, "texto": "outro texto"})
        r("env-outra-conversa", "POST", f"/conversas/{ia}/mensagens", {"chave": c1, "texto": "Olá, tudo bem?"})
        r("env-em-b", "POST", f"/conversas/{i['aguarda2']}/mensagens", {"chave": CH % 4, "texto": "pela b"})
        falsa("falhas", {"sendtext": "400"})
        r("env-400", "POST", f"/conversas/{hum}/mensagens", {"chave": CH % 5, "texto": "falha certa"})
        falsa("falhas", {"sendtext": "500"})
        r("env-500", "POST", f"/conversas/{hum}/mensagens", {"chave": CH % 6, "texto": "falha incerta"})
        r("env-500-de-novo", "POST", f"/conversas/{hum}/mensagens", {"chave": CH % 6, "texto": "falha incerta"})
        falsa("falhas", {"sendtext": "sem_key_id"})
        r("env-sem-key-id", "POST", f"/conversas/{hum}/mensagens", {"chave": CH % 7, "texto": "sem key id"})
        falsa("falhas", {})
        r("env-numero-inativo", "POST", f"/conversas/{self.conversa_de(i['inativo'])}/mensagens", {"chave": CH % 8, "texto": "x"})
        r("env-numero-desconectado", "POST", f"/conversas/{self.conversa_de(i['desc'])}/mensagens", {"chave": CH % 9, "texto": "x"})
        r("env-grupo", "POST", f"/conversas/{i['grupo']}/mensagens", {"chave": CH % 10, "texto": "x"})
        r("env-agente", "POST", f"/conversas/{i['agente']}/mensagens", {"chave": CH % 11, "texto": "x"})
        r("env-404", "POST", "/conversas/99999/mensagens", {"chave": CH % 12, "texto": "x"})
        for rotulo, corpo in (("vazio", {"chave": CH % 13, "texto": "   "}), ("longo", {"chave": CH % 13, "texto": "a" * 10001}),
                              ("controle", {"chave": CH % 13, "texto": "a\u0001b"}), ("chave", {"chave": "abc", "texto": "oi"}),
                              ("v1", {"chave": "11111111-1111-1111-8111-111111111111", "texto": "oi"}), ("sem-texto", {"chave": CH % 13}),
                              ("texto-num", {"chave": CH % 13, "texto": 5}), ("gigante", {"chave": CH % 13, "texto": "a" * 40001}),
                              ("chave-grande", {"chave": "a" * 129, "texto": "oi"}), ("emoji", {"chave": CH % 13, "texto": "\U0001F600" * 10000})):
            r("env-422-" + rotulo, "POST", f"/conversas/{hum}/mensagens", corpo)
        # o 21º no minuto, num número próprio
        lim = self.conversa_de(i["lim"])
        for n in range(21):
            r(f"env-lim-{n}", "POST", f"/conversas/{lim}/mensagens", {"chave": "%08d-2222-4222-8222-222222222222" % n, "texto": f"msg {n}"})
        # --- imagem ---
        for rotulo, dados in (("jpeg", JPEG), ("png", PNG), ("gif", GIF), ("webp", WEBP), ("desconhecido", b"%PDF-1.4" + b"0" * 30)):
            falsa("midia", {"base64": __import__("base64").b64encode(dados).decode()})
            r("img-" + rotulo, "GET", f"/conversas/{ia}/mensagens/{i['msg_img']}/imagem")
        falsa("midia", {"base64": __import__("base64").b64encode(JPEG).decode()})
        r("img-celular", "GET", f"/conversas/{ia}/mensagens/{i['msg_img2']}/imagem")
        falsa("midia", {"tamanho": 5 * 1024 * 1024})
        r("img-5mib", "GET", f"/conversas/{ia}/mensagens/{i['msg_img']}/imagem")
        falsa("midia", {"tamanho": 5 * 1024 * 1024 + 1})
        r("img-5mib+1", "GET", f"/conversas/{ia}/mensagens/{i['msg_img']}/imagem")
        falsa("midia", {"base64": ""})
        r("img-vazia", "GET", f"/conversas/{ia}/mensagens/{i['msg_img']}/imagem")
        for modo in ("500", "nao_json", "404"):
            falsa("falhas", {"midia": modo})
            r("img-falha-" + modo, "GET", f"/conversas/{ia}/mensagens/{i['msg_img']}/imagem")
        falsa("falhas", {})
        falsa("midia", {"base64": __import__("base64").b64encode(JPEG).decode()})
        for rotulo, conv, m in (("audio", ia, i["msg_aud"]), ("texto-digitado", ia, i["msg_txt"]), ("outra-conversa", hum, i["msg_img"]),
                                ("de-b", ia, i["msg_b"]), ("inexistente", ia, 99999), ("agente", i["agente"], i["msg_img"])):
            r("img-404-" + rotulo, "GET", f"/conversas/{conv}/mensagens/{m}/imagem")
        # --- config ---
        self.config(a, b, i)
        # --- comandos, modos, resumo, custos, grupos, aguardando ---
        r("comandos", "GET", "/comandos")
        r("modos", "GET", "/modos")
        r("resumo", "GET", "/numeros/resumo")
        for rotulo, n in (("a", a), ("b", b), ("inexistente", 99999), ("zero", 0)):
            r("custos-" + rotulo, "GET", f"/numeros/{n}/custos")
        for rotulo, corpo in (("lista", [{"id": GRUPO_2, "subject": "Zeta"}, {"id": GRUPO_1, "subject": "alfa"}]),
                              ("groups", {"groups": [{"id": GRUPO_1, "subject": "A"}]}), ("data", {"data": [{"remoteJid": f" {GRUPO_1} ", "name": "  A   b "}]}),
                              ("ignorados", [1, "x", {"id": "5542999990001@s.whatsapp.net", "subject": "c"}, {"id": GRUPO_1}]),
                              ("inesperado", {"x": 1})):
            falsa("grupos", {"json": corpo})
            r("grupos-" + rotulo, "GET", f"/numeros/{a}/grupos")
        for modo in ("500", "404", "licenca", "vazio", "recusada"):
            falsa("falhas", {"grupos": modo})
            r("grupos-falha-" + modo, "GET", f"/numeros/{a}/grupos")
        falsa("falhas", {})
        falsa("grupos", {"texto": "<html>x</html>"})
        r("grupos-nao-json", "GET", f"/numeros/{a}/grupos")
        falsa("grupos", {"json": []})
        r("grupos-outro-perfil", "GET", f"/numeros/{i['outro']}/grupos")
        r("grupos-404", "GET", "/numeros/99999/grupos")
        r("aguardando", "GET", "/aguardando")
        r("aguardando-num", "GET", f"/aguardando?numero_id={a}")
        r("aguardando-inexistente", "GET", "/aguardando?numero_id=99999")
        r("aguardando-zero", "GET", "/aguardando?numero_id=0")
        # --- bloqueios e exclusão ---
        self.bloqueios(a, b, i)
        # --- permissões ---
        for rotulo, metodo, caminho, corpo, quem in (
                ("sem-token", "GET", "/conversas", None, None), ("leitor-lista", "GET", "/conversas", None, "leitor"),
                ("leitor-config", "GET", f"/numeros/{a}/config", None, "leitor"), ("leitor-put", "PUT", f"/numeros/{a}/config", {}, "leitor"),
                ("leitor-estado", "POST", f"/conversas/{ia}/estado", {"estado": "ia"}, "leitor"),
                ("leitor-modos", "GET", "/modos", None, "leitor"), ("leitor-fila", "GET", "/aguardando", None, "leitor"),
                ("leitor-envio", "POST", f"/conversas/{ia}/mensagens", {"chave": CH % 20, "texto": "x"}, "leitor"),
                ("sem-envio-envio", "POST", f"/conversas/{ia}/mensagens", {"chave": CH % 21, "texto": "x"}, "sem_envio"),
                ("sem-envio-exclusao", "DELETE", f"/contatos/{a}/{cli(9)}", None, "sem_envio"),
                ("sem-envio-bloqueio", "POST", f"/numeros/{a}/bloqueios", {"jid": cli(9)}, "sem_envio"),
                ("trocar-lista", "GET", "/conversas", None, "trocar"), ("trocar-estado", "POST", f"/conversas/{ia}/estado", {"estado": "ia"}, "trocar")):
            r("perm-" + rotulo, metodo, caminho, corpo, quem)

    def conversa_de(self, numero):
        c = sqlite3.connect(self.db, timeout=15)
        try:
            achada = c.execute("SELECT c.id FROM conversa c JOIN atendimento_conversa a ON a.conversa_id = c.id WHERE c.numero_id = ?", (numero,)).fetchone()
            if achada:
                return achada[0]
            # o número sem conversa ganha uma (gravada igual nos dois lados, antes de qualquer pedido que a use)
            c.execute("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) "
                      "VALUES (?, '5542999990050@s.whatsapp.net', 'Cliente', 'individual', 'MODULO', 'atendimento', 1, '2026-10-01T09:00:00')", (numero,))
            cid = c.execute("SELECT id FROM conversa WHERE numero_id = ?", (numero,)).fetchone()[0]
            c.execute("INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (?, 'ia', '2026-10-01T09:00:00')", (cid,))
            c.commit()
            return cid
        finally:
            c.close()

    def config(self, a, b, i):
        r = self.req
        base = f"/numeros/{a}/config"
        r("cfg-get", "GET", base)
        r("cfg-get-b", "GET", f"/numeros/{b}/config")
        r("cfg-404", "GET", "/numeros/99999/config")
        for rotulo, n in (("zero", "0"), ("neg", "-1"), ("abc", "abc"), ("decimal", "1.5"), ("grande", "99999999999999999999999")):
            r("cfg-id-" + rotulo, "GET", f"/numeros/{n}/config")
        for rotulo, corpo in (("extra", {"xyz": 1}), ("modo", {"modo": "x"}), ("papel", {"papel": "x"}), ("agrup-str", {"agrupamento_s": "8"}),
                              ("agrup-float", {"agrupamento_s": 1.0}), ("agrup-bool", {"agrupamento_s": True}), ("agrup-1", {"agrupamento_s": 1}),
                              ("agrup-121", {"agrupamento_s": 121}), ("carencia-neg", {"carencia_s": -1}), ("carencia-1801", {"carencia_s": 1801}),
                              ("retorno-0", {"retorno_ia_min": 0}), ("max-501", {"max_respostas_hora": 501}), ("turnos-1", {"max_turnos_ia": 1}),
                              ("alerta-241", {"alerta_sem_resposta_min": 241}), ("horario-lista", {"horario_json": [1]}),
                              ("fuso-longo", {"fuso": "x" * 65}), ("msg-vazia", {"mensagem_transferencia": "  "}),
                              ("msg-501", {"mensagem_transferencia": "m" * 501}), ("grupo-padrao", {"grupo_interno_jid": "123@s.whatsapp.net"}),
                              ("grupo-longo", {"grupo_interno_jid": "1" * 100 + "@g.us"}), ("instrucoes-4001", {"ia_instrucoes": "a" * 4001}),
                              ("base-30001", {"ia_base": "a" * 30001}), ("modelo-vazio", {"ia_modelo": "  "}), ("modelo-longo", {"ia_modelo": "m" * 101}),
                              ("surrogate", '{"ia_instrucoes": "a\\ud83db"}'), ("aut-201", {"comandos_autorizados": ["5542999990001"] * 201}),
                              ("aut-item-longo", {"comandos_autorizados": ["1" * 41]}), ("aut-nao-lista", {"comandos_autorizados": "a"}),
                              ("limite-nan", "{\"limite_diario_usd\": NaN}"), ("limite-neg", {"limite_diario_usd": -1}),
                              ("limite-str", {"limite_diario_usd": "1"}), ("lista", []), ("texto", "\"x\""), ("nulo", "null"),
                              ("ordem", {"xyz": 1, "comandos_autorizados": "a", "papel": "z", "grupo_interno_jid": "x", "carencia_s": -1,
                                         "fuso": "x" * 65, "horario_json": 5, "agrupamento_s": "8", "modo": "q"})):
            r("cfg-422-" + rotulo, "PUT", base, corpo)
        r("cfg-404-422", "PUT", "/numeros/99999/config", {"agrupamento_s": 1})
        r("cfg-404-put", "PUT", "/numeros/99999/config", {"agrupamento_s": 9})
        # as regras do handler
        for rotulo, corpo in (("ok", {"agrupamento_s": 9, "carencia_s": 5, "mensagem_transferencia": "  oi  ", "limite_diario_usd": 3.5}),
                              ("limite-nulo", {"limite_diario_usd": None}), ("instrucoes", {"ia_instrucoes": "  oi  ", "ia_base": "base"}),
                              ("vazios", {"ia_instrucoes": "   ", "ia_base": ""}), ("modelo-desconhecido", {"ia_modelo": "nao-existe"}),
                              ("modelo-reserva", {"ia_modelo": "claude-sonnet-5"}), ("modelo-sintetico", {"ia_modelo": "claude-modelo-sintetico"}),
                              ("modelo-nulo", {"ia_modelo": None}), ("fuso-marte", {"fuso": "Marte/X"}),
                              ("horario", {"horario_json": {"seg": [["08:00", "12:00"]], "feriados": ["2026-12-25"]}}),
                              ("horario-invertido", {"horario_json": {"seg": [["12:00", "08:00"]]}}), ("horario-xyz", {"horario_json": {"xyz": []}}),
                              ("fuso", {"fuso": "  America/Sao_Paulo  "}),
                              ("modo-sombra", {"modo": "sombra", "agrupamento_s": 50}), ("modo-desligado", {"modo": "desligado"}),
                              ("aut", {"comandos_autorizados": [" 5542999990001 ", "5542999990002", "5542999990001"]}),
                              ("aut-invalido", {"comandos_autorizados": ["5542999990001", "abc"]}),
                              ("aut-101", {"comandos_autorizados": [f"55429999{n:05d}" for n in range(101)]})):
            r("cfg-" + rotulo, "PUT", base, corpo)
        # grupo interno
        falsa("grupos", {"json": [{"id": GRUPO_1, "subject": "Equipe"}]})
        r("cfg-grupo-ok", "PUT", base, {"grupo_interno_jid": GRUPO_1})
        r("cfg-grupo-fora", "PUT", base, {"grupo_interno_jid": GRUPO_2})
        r("cfg-grupo-igual", "PUT", base, {"grupo_interno_jid": GRUPO_1, "agrupamento_s": 7})
        r("cfg-grupo-nulo", "PUT", base, {"grupo_interno_jid": None})
        falsa("falhas", {"grupos": "500"})
        r("cfg-grupo-evolution-500", "PUT", base, {"grupo_interno_jid": GRUPO_1})
        falsa("falhas", {})
        r("cfg-grupo-outro-perfil", "PUT", f"/numeros/{i['outro']}/config", {"grupo_interno_jid": GRUPO_1})
        # o número de comandos
        r("cfg-papel-sombra", "PUT", f"/numeros/{b}/config", {"papel": "comandos", "modo": "sombra"})
        r("cfg-papel-aguardando", "PUT", f"/numeros/{b}/config", {"papel": "comandos"})
        r("cfg-papel-comandos", "PUT", f"/numeros/{i['fer']}/config", {"papel": "comandos"})
        r("cfg-papel-outro", "PUT", f"/numeros/{i['ferhoje']}/config", {"papel": "comandos"})
        r("cfg-papel-modo", "PUT", f"/numeros/{i['fer']}/config", {"modo": "sombra"})
        r("cfg-papel-volta", "PUT", f"/numeros/{i['fer']}/config", {"papel": "atendimento"})
        r("cfg-final", "GET", base)

    def bloqueios(self, a, b, i):
        r, cli = self.req, i["cli"]
        r("blq-lista", "GET", f"/numeros/{a}/bloqueios")
        r("blq-404", "GET", "/numeros/99999/bloqueios")
        r("blq-novo", "POST", f"/numeros/{a}/bloqueios", {"jid": "5542999990001", "motivo": "  spam  "})
        r("blq-estado-ia", "GET", f"/conversas/{i['ia']}")
        r("blq-de-novo", "POST", f"/numeros/{a}/bloqueios", {"jid": cli(1), "motivo": "outro"})
        r("blq-motivo-vazio", "POST", f"/numeros/{a}/bloqueios", {"jid": cli(2), "motivo": "   "})
        r("blq-antes-da-conversa", "POST", f"/numeros/{b}/bloqueios", {"jid": cli(77)})
        for rotulo, jid in (("grupo", GRUPO_1), ("grupo-antigo", "1203630000000001-1600000000@g.us"), ("lid", "100000000000001@lid"),
                            ("broadcast", "status@broadcast"), ("abc", "abc"), ("espaco", " "), ("ponto", "@s.whatsapp.net")):
            r("blq-422-" + rotulo, "POST", f"/numeros/{a}/bloqueios", {"jid": jid})
        r("blq-motivo-longo", "POST", f"/numeros/{a}/bloqueios", {"jid": cli(8), "motivo": "m" * 201})
        r("blq-sem-jid", "POST", f"/numeros/{a}/bloqueios", {})
        r("blq-404-post", "POST", "/numeros/99999/bloqueios", {"jid": cli(8)})
        r("blq-desbloqueia", "DELETE", f"/numeros/{a}/bloqueios/5542999990001")
        r("blq-estado-humano", "GET", f"/conversas/{i['ia']}")
        r("blq-desbloqueia-de-novo", "DELETE", f"/numeros/{a}/bloqueios/{cli(1)}")
        r("blq-desbloqueia-grupo", "DELETE", f"/numeros/{a}/bloqueios/{GRUPO_1}")
        r("blq-desbloqueia-abc", "DELETE", f"/numeros/{a}/bloqueios/abc")
        r("blq-desbloqueia-404", "DELETE", f"/numeros/99999/bloqueios/{cli(1)}")
        r("blq-lista-final", "GET", f"/numeros/{a}/bloqueios")
        # exclusão por titular: com conversa, sem conversa, de grupo
        r("lgpd-com-conversa", "DELETE", f"/contatos/{a}/{cli(2)}")
        r("lgpd-de-novo", "DELETE", f"/contatos/{a}/{cli(2)}")
        r("lgpd-com-bloqueio", "DELETE", f"/contatos/{a}/{cli(5)}")
        r("lgpd-sem-conversa", "DELETE", f"/contatos/{a}/5542999990099")
        r("lgpd-grupo", "DELETE", f"/contatos/{a}/{GRUPO_1}")
        r("lgpd-abc", "DELETE", f"/contatos/{a}/abc")
        r("lgpd-404", "DELETE", f"/contatos/99999/{cli(1)}")
        r("lgpd-get", "GET", f"/contatos/{a}/{cli(1)}")
        r("lgpd-b-fica", "GET", f"/conversas?numero_id={b}")

    def dump(self):
        time.sleep(1.0)  # a auditoria é gravada depois da resposta
        c = sqlite3.connect(self.db, timeout=15)
        try:
            def tabela(sql):
                return [[normal(v) if isinstance(v, str) else v for v in linha] for linha in c.execute(sql)]
            return {t: tabela(f"SELECT * FROM {t} ORDER BY 1, 2") for t in (
                "atendimento_config", "atendimento_conversa", "atendimento_evento", "bloqueio_contato", "conversa", "mensagem",
                "mensagem_enviada", "atendimento_envio_painel", "uso", "painel_auditoria")}
        finally:
            c.close()


def pedidos_da_falsa():
    pedidos = falsa("pedidos?limpar=1", metodo="GET")[2]
    saida = []
    for p in json.loads(pedidos):
        if p["rota"] in ("sendtext", "midia", "grupos"):
            saida.append([p["metodo"], p["caminho"], p["query"], p["corpo"], p["apikey_ok"]])
    return saida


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
    pedir(PORTA_ANTHROPIC, "GET", "/_controle/reset")
    p, porta = pn.subir(lado, "ATENDIMENTO", db, jar, db.with_suffix(".log"), token_dono())
    try:
        falsa("reset", metodo="POST")  # o que a subida fez na Evolution não entra na comparação
        falsa("instancias", {n: {"state": "open", "ownerJid": None, "token": "t"} for n in ("atend-a", "atend-b", "atend-lim")})
        l = Lado(lado, porta, db, ids)
        l.sequencia()
        final = {"banco": l.dump(), "falsa": pedidos_da_falsa()}
    finally:
        pn.parar(p)
    return l, final


def comparar(a, fa, b, fb) -> int:
    dif = 0
    for pa, pb in zip(a.passos, b.passos):
        if pa != pb:
            dif += 1
            print(f"  DIFERENÇA no passo {pa[0]}: status {pa[1]} x {pb[1]}")
            if DETALHES or pa[1] == pb[1]:
                print(f"    {a.nome}: {pa[2]} {pa[3][:600]!r}\n    {b.nome}: {pb[2]} {pb[3][:600]!r}")
    if len(a.passos) != len(b.passos):
        dif += 1
        print(f"  DIFERENÇA: {len(a.passos)} passos x {len(b.passos)}")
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
        if DETALHES:
            for x, y in zip(fa["falsa"], fb["falsa"]):
                if x != y:
                    print(f"    {x}\n    {y}")
    print(f"  {len(a.passos)} passos comparados; tabelas: {', '.join(fa['banco'])}")
    return dif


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
    ap.add_argument("--config", choices=["empresa", "nuvem", "ambas"], default="ambas")
    ap.add_argument("--db")
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true")
    ap.add_argument("--salvar", help="grava os passos do primeiro lado (Python) neste arquivo JSON, para conferir à mão")
    args = ap.parse_args()
    global DETALHES
    DETALHES = args.detalhes
    base = Path(args.db or r"C:\Temp\par14\par.db")
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        padrao = Path(r"C:\Temp\par14\app.jar")
        jar = Path(args.jar) if args.jar else (padrao if padrao.exists() else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None))
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests e copie para C:\\Temp\\par14\\app.jar, ou passe --jar.")
    if time.timezone != 10800:
        sys.exit("Recusado: o fuso da máquina precisa ser America/Sao_Paulo (UTC-3) para o Python e o Java terem a mesma hora local.")
    agora = datetime.now()
    if agora.hour == 23 and agora.minute >= 45 or (agora.hour == 0 and agora.minute < 2):
        espera = (datetime.combine(agora.date() + timedelta(days=1 if agora.hour == 23 else 0), datetime.min.time()) + timedelta(minutes=2) - agora).total_seconds()
        print(f"Perto da meia-noite: esperando {int(espera)} s para a corrida não cruzar a virada do dia.")
        time.sleep(espera)
    evolution = evolution_falsa.iniciar(PORTA_EVOLUTION)
    anthropic = ThreadingHTTPServer(("127.0.0.1", PORTA_ANTHROPIC), AnthropicFalsa)
    anthropic.daemon_threads = True
    threading.Thread(target=anthropic.serve_forever, daemon=True).start()
    atexit.register(evolution.server_close)
    total = 0
    for config in (["empresa", "nuvem"] if args.config == "ambas" else [args.config]):
        CONFIG_ATUAL["nome"] = config
        print(f"=== ATENDIMENTO, painel (configuração {config}) ===")
        a, fa = rodar_lado("python", base.with_name(f"{base.stem}-{config}.db"), jar)
        b, fb = rodar_lado("python" if args.so_python else "java", base.with_name(f"{base.stem}-{config}-b.db"), jar)
        b.nome = "python2" if args.so_python else "java"
        if args.salvar:
            Path(args.salvar).write_text(json.dumps(a.passos, ensure_ascii=False, indent=1), encoding="utf-8")
        total_config = comparar(a, fa, b, fb)
        posts = [p for p in AnthropicFalsa.pedidos if p[0] == "POST"]
        if posts:
            print(f"  ERRO: a Anthropic falsa recebeu {len(posts)} POST (a trava da spec 14: zero)")
            total_config += 1
        print(f"TOTAL DIFERENÇAS ({config}): {total_config}")
        total += total_config
    for s in (evolution, anthropic):
        s.shutdown()
        s.server_close()
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print(f"Portas {FAIXA[0]}-{FAIXA[1]} ainda escutando:", portas_escutando() or "nenhuma")
    sys.exit(1 if total else 0)


if __name__ == "__main__":
    main()
