"""Paridade Python x Java dos indicadores, do CSV, das sugestões do modo sombra e da avaliação do ATENDIMENTO (spec 15), no mesmo SQLite
sintético e com as falsas no loopback.

Rotas: GET /indicadores (período, filtro por número, so_saude, erros 422/404), /indicadores/sem-resposta, /indicadores.csv, /sugestoes,
/sugestoes/resumo, POST /sugestoes/{id}/avaliacao e GET /numeros/{id}/custos. Compara status, Content-Type (sem espaço e em minúsculas: o
Tomcat pode reescrever "text/csv; charset=utf-8", D8), Content-Disposition do CSV e o TEXTO CRU de cada corpo (o CSV com o BOM, byte a byte),
mais as tabelas atendimento_pedido e painel_auditoria no fim. Só os horários gerados (AAAA-MM-DDTHH:MM:SS) são normalizados no texto.

Uso: paridade_indicadores.py [--config empresa|nuvem|ambas] [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes]
     Sem --db o banco-base é C:/Temp/par15/par.db (fora dos repos); sem --jar, o jar é C:/Temp/par15/app.jar ou o de target/.

TRAVA ABSOLUTA (nunca a Evolution, a Anthropic nem a empresa reais): só falsas em 127.0.0.1 nas portas abaixo; recusa rodar se
EVOLUTION_URL ou ANTHROPIC_BASE_URL do ambiente não forem exatamente os endereços abaixo, se houver ATENDIMENTO_LLM_* no ambiente, um .env no
diretório de trabalho ou um banco memoria.db. Nenhuma rota da 15 chama rede; o script termina com erro se a Anthropic falsa receber um POST.
Recusa também o fuso da máquina fora de America/Sao_Paulo e espera passar a janela 23:50-00:10 (o relógio do Python e o do Java não são
compartilhados). RETENCAO_*=3650 e nenhum pedido em aberto nem responder_em vencido em número que responde: as tarefas de fundo do Python
não se desligam por variável.

Portes (faixa 19600-19699): Evolution falsa 19601, Anthropic falsa 19602, Python 19610 e Java 19620. Imprime TOTAL DIFERENÇAS: N.
"""
import os
import sys
from pathlib import Path

PORTA_EVOLUTION, PORTA_ANTHROPIC, PORTA_PYTHON, PORTA_JAVA = 19601, 19602, 19610, 19620
FAIXA = (19600, 19699)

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
CHAVE_ANTHROPIC = "sk-sintetica-paridade-15"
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
                "ASSISTENTE_ATENDIMENTO_TAREFAS_DE_FUNDO": "true", "RETENCAO_MENSAGENS_DIAS": "3650", "RETENCAO_PEDIDOS_DIAS": "3650",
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

# --- seed ---

def iso(momento) -> str:
    return momento.strftime("%Y-%m-%dT%H:%M:%S")


def semear(db: Path):
    pn.semear(db)
    agora = datetime.now().replace(microsecond=0)
    hoje = agora.date()
    dia = lambda n, hm="09:00:00": f"{(hoje - timedelta(days=n)).isoformat()}T{hm}"
    c = sqlite3.connect(db, timeout=15)
    try:
        c.execute("PRAGMA foreign_keys = ON")
        comercial = json.dumps({d: [["08:00", "12:00"]] for d in DIAS[:5]})
        numeros = [("atend-a", "Vendas", "conectado", 1, "5500000000021", "ia_primeiro", comercial),
                   ("atend-b", "Suporte", "conectado", 1, "5500000000022", "sombra", "{}"),
                   ("atend-inativo", "=Inativo; \"x\"", "conectado", 0, "5500000000023", "desligado", "{}"),
                   ("atend-desc", "Zé 😀", "desconectado", 1, "5500000000024", "desligado", "{quebrado")]
        for instancia, apelido, status, ativo, telefone, modo, horario in numeros:
            c.execute("INSERT INTO numero (instancia, apelido, status, ativo, telefone, criado_em) VALUES (?,?,?,?,?,?)",
                      (instancia, apelido, status, ativo, telefone, iso(agora)))
        ids = {r[0]: r[1] for r in c.execute("SELECT instancia, id FROM numero")}
        for instancia, apelido, status, ativo, telefone, modo, horario in numeros:
            c.execute("INSERT INTO atendimento_config (numero_id, modo, agrupamento_s, carencia_s, retorno_ia_min, horario_json, fuso, "
                      "alerta_sem_resposta_min, mensagem_transferencia, atualizado_em) VALUES (?,?,3600,7200,30,?,'America/Sao_Paulo',10,"
                      "'Vou verificar.',?)", (ids[instancia], modo, horario, iso(agora)))
        a, b = ids["atend-a"], ids["atend-b"]

        def conversa(numero, jid, apelido, estado, criada, **linha):
            c.execute("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, "
                      "limite_diario_usd, criada_em) VALUES (?,?,?,'individual','MODULO',NULL,'atendimento',1,1.0,?)",
                      (numero, jid, apelido, criada))
            cid = c.execute("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?", (numero, jid)).fetchone()[0]
            cols = ["conversa_id", "estado", "atualizado_em", *linha]
            c.execute(f"INSERT INTO atendimento_conversa ({', '.join(cols)}) VALUES ({', '.join('?' * len(cols))})",
                      [cid, estado, criada, *linha.values()])
            return cid

        def msg(cid, jid, papel, texto, quando):
            c.execute("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, conteudo, criado_em) VALUES (?,?,?,?,?,?)",
                      (cid, jid, papel, jid if papel == "user" else None, texto, quando))
            return c.execute("SELECT max(id) FROM mensagem").fetchone()[0]

        seq = [0]

        def pedido(cid, quando, modo="real", ultima=None, acao="responder", erro=None, duracao=None, descartada=None, aberto=False,
                   avaliacao=None, mensagens=None, motivo=None, provedor="empresa", novas=None, nota=None):
            seq[0] += 1
            c.execute("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, "
                      "concluido_em, duracao_ms, acao, mensagens_json, motivo, erro, descartada_motivo, avaliacao, avaliacao_nota, provedor) "
                      "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                      (f"par15-{seq[0]}", cid, modo, ultima, novas, quando, None if aberto else quando, duracao, acao, mensagens, motivo, erro,
                       descartada, avaliacao, nota, provedor))

        def evento(cid, quando, origem, dados="{}", para="humano", de="ia", tipo="estado_alterado"):
            c.execute("INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (?,?,?,?,?,?,?)",
                      (cid, tipo, de, para, origem, dados, quando))

        cli = lambda n: f"5542999990{n:03d}@s.whatsapp.net"
        # A: três dias de conversa com IA, colaborador, transferência e realerta
        c1 = conversa(a, cli(1), "Zé Ñandu", "ia", dia(5, "08:00:00"))
        m1 = msg(c1, cli(1), "user", "[imagem] foto da nota", dia(3, "09:00:00"))
        m2 = msg(c1, cli(1), "user", "quero comprar", dia(3, "09:00:30"))
        msg(c1, cli(1), "assistant", "Claro!", dia(3, "09:01:00"))
        pedido(c1, dia(3, "09:00:40"), ultima=m2, duracao=1000)
        m3 = msg(c1, cli(1), "user", "e o preço?", dia(2, "13:00:00"))
        pedido(c1, dia(2, "13:00:10"), ultima=m3, duracao=2500, descartada="cliente_escreveu")
        msg(c1, cli(1), "assistant", "R$ 10", dia(2, "13:00:20"))
        pedido(c1, dia(2, "13:30:00"), modo="sombra", ultima=m3, avaliacao="boa", mensagens='["Claro!", "Qual modelo?"]', novas=m1, nota="ok")
        pedido(c1, dia(2, "13:31:00"), modo="sombra", ultima=m3, avaliacao="ruim", acao="transferir", motivo="cancelamento")
        c2 = conversa(a, cli(2), "Ana", "humano", dia(5, "08:00:00"), aguardando_humano_desde=dia(1, "11:00:15"), alertas_enviados=2)
        n1 = msg(c2, cli(2), "user", "preciso de um humano", dia(1, "11:00:00"))
        pedido(c2, dia(1, "11:00:05"), acao="transferir", ultima=n1, duracao=2000, descartada="enviando")
        msg(c2, cli(2), "assistant", "Vou chamar", dia(1, "11:00:10"))
        evento(c2, dia(1, "11:00:15"), "ia", '{"motivo": "quer falar com gente"}')
        evento(c2, dia(1, "11:10:15"), "sistema", "{}", para=None, de=None, tipo="aviso_equipe")
        msg(c2, cli(2), "atendente", "Oi, sou o João", dia(1, "11:20:15"))
        c3 = conversa(a, cli(3), "Bia", "ia", dia(1, "08:00:00"))
        k1 = msg(c3, cli(3), "user", "oi", dia(1, "15:00:00"))
        pedido(c3, dia(1, "15:00:10"), acao=None, ultima=k1, erro="timeout", duracao=5000)
        c4 = conversa(a, cli(4), "Caio", "ia", dia(1, "08:00:00"))
        j1 = msg(c4, cli(4), "user", "ok, obrigado", dia(1, "16:00:00"))
        pedido(c4, dia(1, "16:00:10"), acao="nao_responder", ultima=j1, duracao=500)
        c5 = conversa(a, cli(5), "Dani", "humano", dia(6, "08:00:00"))
        evento(c5, dia(1, "10:00:00"), "sistema", '{"motivo": "limite_hora"}')
        evento(c5, dia(1, "10:05:00"), "sistema", '{"motivo": "sem_telefone"}')
        evento(c5, dia(1, "10:30:00"), "atendente_mensagem")
        evento(c5, dia(1, "10:40:00"), "painel")
        msg(c5, cli(5), "user", "oi", dia(1, "10:00:00"))
        msg(c5, cli(5), "atendente", "olá", dia(1, "12:00:00"))
        # sem resposta agora: cliente escreveu há horas; transferida há horas; recente; com mídia e texto longo
        base = min(agora - timedelta(hours=2), datetime.combine(hoje, datetime.min.time()) + timedelta(hours=23))
        c6 = conversa(a, cli(6), "Eva", "ia", dia(2, "08:00:00"))
        msg(c6, cli(6), "user", "[16/10/2026 13:00] [imagem] olha " + "x" * 200, iso(base))
        c7 = conversa(a, cli(7), "Fábio", "humano", dia(2, "08:00:00"), aguardando_humano_desde=iso(base - timedelta(hours=1)))
        msg(c7, cli(7), "assistant", "vou chamar", iso(base - timedelta(hours=1)))
        c8 = conversa(a, cli(8), "Gil", "ia", dia(2, "08:00:00"))
        msg(c8, cli(8), "user", "recente", iso(agora))
        # B: sombra, pedidos com erro e sem avaliação, motivo de sistema fora da lista
        b1 = conversa(b, cli(1), "Beltrana", "ia", dia(4, "08:00:00"))
        bm = msg(b1, cli(1), "user", "oi", dia(1, "14:00:00"))
        pedido(b1, dia(1, "14:00:05"), modo="sombra", ultima=bm, acao=None, erro="http_5xx", duracao=3000, provedor="nuvem")
        pedido(b1, dia(1, "14:10:00"), modo="sombra", ultima=bm, acao="nao_responder", motivo="saudação", duracao=2501)
        pedido(b1, dia(1, "14:20:00"), modo="sombra", aberto=True)
        evento(b1, dia(1, "14:30:00"), "sistema", '{"motivo": "qualquer coisa"}')
        evento(b1, dia(1, "14:31:00"), "sistema", '{"motivo": 7}')
        # dados malformados no banco: ignorados sem 500
        c9 = conversa(b, cli(9), "Lixo", "ia", "lixo")
        msg(c9, cli(9), "user", "x", "lixo")
        # uso: hoje e 29 dias atrás
        for dias, custo in ((0, 0.1), (0, 0.2), (29, 1.5), (30, 9.0)):
            c.execute("INSERT INTO uso (conversa_id, jid, modelo, tipo, criado_em, custo_usd) VALUES (?,?,'modelo-falso','atendimento_resposta',?,?)",
                      (c1, cli(1), dia(dias), custo))
        c.execute("INSERT INTO meta (chave, valor) VALUES ('atendimento_vivo_em', ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor", (iso(agora),))
        grades = {1: ("ind", 0, {"atendimento_indicadores": "ver"}),
                  2: ("sombra-ver", 0, {"atendimento_sombra": "ver"}),
                  3: ("sombra-editar", 0, {"atendimento_sombra": "editar", "atendimento_config": "ver"})}
        for uid, (login, trocar, grade) in grades.items():
            c.execute("INSERT INTO painel_usuario (id, login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, atualizado_em) "
                      "VALUES (?,?,?,'x',1,1,?,'2026-10-01T00:00:00','2026-10-01T00:00:00')", (uid, login, login, trocar))
            for funcao, nivel in grade.items():
                c.execute("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?,?,?)", (uid, funcao, nivel))
        c.commit()
        pedidos = [r[0] for r in c.execute("SELECT id FROM atendimento_pedido WHERE modo = 'sombra' AND concluido_em IS NOT NULL ORDER BY id")]
        return {"a": a, "b": b, "inativo": ids["atend-inativo"], "pedidos": pedidos, "hoje": hoje, "dia": dia,
                "aberto": c.execute("SELECT id FROM atendimento_pedido WHERE concluido_em IS NULL").fetchone()[0],
                "real": c.execute("SELECT id FROM atendimento_pedido WHERE modo = 'real' ORDER BY id").fetchone()[0]}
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
        self.dono, self.ind, self.ver, self.editar = token_dono(), token_usuario(1), token_usuario(2), token_usuario(3)

    def req(self, rotulo, metodo, caminho, corpo=None, quem="dono"):
        token = {"dono": self.dono, "ind": self.ind, "ver": self.ver, "editar": self.editar, None: None}[quem]
        status, cab, dados = pedir(self.porta, metodo, "/api/atendimento" + caminho, corpo, token)
        # o Tomcat pode reescrever "text/csv; charset=utf-8" sem o espaço (D8); o Java soma cabeçalhos de segurança do Spring (herdado)
        cab = {k: v.replace(" ", "").lower() if k == "content-type" else v for k, v in cab.items() if k in ("content-type", "content-disposition")}
        texto = normal(dados.decode("utf-8", errors="replace"))
        self.passos.append((rotulo, status, cab, texto))
        return status, texto

    def sequencia(self):
        i = self.ids
        a, b, r = i["a"], i["b"], self.req
        d = i["dia"]
        de, ate = d(5)[:10], d(0)[:10]
        r("ind:padrao", "GET", "/indicadores")
        r("ind:periodo", "GET", f"/indicadores?desde={de}&ate={ate}")
        r("ind:a", "GET", f"/indicadores?desde={de}&ate={ate}&numero_id={a}")
        r("ind:b", "GET", f"/indicadores?desde={de}&ate={ate}&numero_id={b}")
        r("ind:inativo", "GET", f"/indicadores?desde={de}&ate={ate}&numero_id={i['inativo']}")
        r("ind:3dias", "GET", f"/indicadores?desde={d(3)[:10]}&ate={d(1)[:10]}")
        r("ind:1dia", "GET", f"/indicadores?desde={d(1)[:10]}&ate={d(1)[:10]}&numero_id={a}")
        r("ind:90dias", "GET", f"/indicadores?desde={d(89)[:10]}&ate={ate}")
        r("ind:so-saude", "GET", f"/indicadores?desde={de}&ate={ate}&so_saude=true")
        r("ind:so-saude-a", "GET", f"/indicadores?desde={de}&ate={ate}&so_saude=1&numero_id={a}")
        r("ind:so-ate", "GET", f"/indicadores?ate={d(1)[:10]}")
        r("ind:so-desde", "GET", f"/indicadores?desde={d(2)[:10]}")
        r("ind:futuro", "GET", f"/indicadores?desde={(i['hoje'] + timedelta(days=3)).isoformat()}")
        r("ind:basico", "GET", f"/indicadores?desde={d(1)[:10].replace('-', '')}&ate=2099-W01-1")
        for rotulo, q in (("desde-ruim", "desde=ontem"), ("ate-ruim", "ate=amanha"), ("invertido", f"desde={ate}&ate={de}"),
                          ("91dias", f"desde={d(90)[:10]}&ate={ate}"), ("hora", f"desde={de}T00:00:00"), ("longo", "desde=" + "9" * 41),
                          ("longo40", "desde=" + "9" * 40), ("num0", "numero_id=0"), ("numabc", "numero_id=abc"), ("num-inexistente", "numero_id=99999"),
                          ("solo-ruim", "so_saude=talvez"), ("vazios", "desde=&ate=%20"), ("anoum", "desde=0001-01-01&ate=0001-01-01"),
                          ("ano9999", "desde=9999-12-01&ate=9999-12-01"), ("ano9999b", "desde=9999-11-30&ate=9999-11-30"),
                          ("so-saude-9999", "desde=9999-12-01&ate=9999-12-30&so_saude=true"), ("ate-0001", "ate=0001-01-03"),
                          ("semana", "desde=2026-W42-1&ate=2026-W42-3"), ("arabe", "desde=%D9%A2%D9%A0%D9%A2%D9%A6-%D9%A1%D9%A0-%D9%A1%D9%A2")):
            r("ind:" + rotulo, "GET", "/indicadores?" + q)
        r("ind:sem-token", "GET", "/indicadores", quem=None)
        r("ind:perm-ok", "GET", "/indicadores", quem="ind")
        r("ind:perm-negada", "GET", "/indicadores", quem="ver")
        # sem resposta agora
        r("sr", "GET", "/indicadores/sem-resposta")
        r("sr:a", "GET", f"/indicadores/sem-resposta?numero_id={a}&limite=1")
        r("sr:b", "GET", f"/indicadores/sem-resposta?numero_id={b}")
        for q in ("limite=0", "limite=201", "limite=abc", "numero_id=99999", "numero_id=0"):
            r("sr:" + q, "GET", "/indicadores/sem-resposta?" + q)
        r("sr:perm", "GET", "/indicadores/sem-resposta", quem="ver")
        # CSV
        r("csv", "GET", f"/indicadores.csv?desde={de}&ate={ate}")
        r("csv:a", "GET", f"/indicadores.csv?desde={de}&ate={ate}&numero_id={a}")
        r("csv:padrao", "GET", "/indicadores.csv")
        r("csv:90", "GET", f"/indicadores.csv?desde={d(89)[:10]}&ate={ate}")
        for q in ("desde=ontem", "desde=" + "9" * 41, "numero_id=99999", "numero_id=0", f"desde={ate}&ate={de}", "desde=9999-12-01&ate=9999-12-01"):
            r("csv:" + q, "GET", "/indicadores.csv?" + q)
        r("csv:perm", "GET", "/indicadores.csv", quem="ver")
        # sugestões
        r("sug", "GET", "/sugestoes")
        for rotulo, q in (("a", f"numero_id={a}"), ("b", f"numero_id={b}"), ("transferir", "acao=transferir"), ("responder", "acao=responder"),
                          ("nao", "acao=nao_responder"), ("boa", "avaliacao=boa"), ("ruim", "avaliacao=ruim"), ("sem-aval", "sem_avaliacao=true"),
                          ("erro", "com_erro=true"), ("limite1", "limite=1"), ("antes", f"antes_de={i['pedidos'][-1]}&limite=2"),
                          ("desde", f"desde={d(1)[:10]}"), ("desde-hora", f"desde={d(2, '13:30:30')}"), ("desde-z", f"desde={d(2, '16:30:00')}Z"),
                          ("desde-fuso", f"desde={d(2, '16:30:00')}%2B00:00"), ("desde-futuro", "desde=2099-01-01"), ("desde-vazio", "desde=%20"),
                          ("desde-ruim", "desde=ontem"), ("desde-longo", "desde=" + "x" * 41), ("desde-extremo", "desde=0001-01-01T00:00:00%2B14:00"),
                          ("acao-ruim", "acao=RESPONDER"), ("aval-ruim", "avaliacao=otima"), ("limite0", "limite=0"), ("limite201", "limite=201"),
                          ("antes0", "antes_de=0"), ("sem-aval-ruim", "sem_avaliacao=talvez"), ("combinado", f"numero_id={a}&sem_avaliacao=true&com_erro=false")):
            r("sug:" + rotulo, "GET", "/sugestoes?" + q)
        r("sug:perm", "GET", "/sugestoes", quem="ind")
        r("resumo", "GET", "/sugestoes/resumo")
        r("resumo:a", "GET", f"/sugestoes/resumo?numero_id={a}")
        r("resumo:b", "GET", f"/sugestoes/resumo?numero_id={b}&desde={d(1)[:10]}")
        r("resumo:futuro", "GET", "/sugestoes/resumo?desde=2099-01-01")
        r("resumo:ruim", "GET", "/sugestoes/resumo?desde=lixo")
        r("resumo:perm", "GET", "/sugestoes/resumo", quem="ind")
        # avaliação (grava duas colunas e audita)
        p1, p2 = i["pedidos"][0], i["pedidos"][1]
        r("aval:ok", "POST", f"/sugestoes/{p1}/avaliacao", {"avaliacao": "aceitavel", "nota": "  faltou o CEP \U0001F4EE  "}, quem="editar")
        r("aval:nota-vazia", "POST", f"/sugestoes/{p2}/avaliacao", {"avaliacao": "ruim", "nota": " "})
        r("aval:sem-nota", "POST", f"/sugestoes/{p2}/avaliacao", {"avaliacao": "boa"})
        r("aval:nota-nula", "POST", f"/sugestoes/{p2}/avaliacao", {"avaliacao": "boa", "nota": None})
        r("aval:nel", "POST", f"/sugestoes/{p2}/avaliacao", {"avaliacao": "boa", "nota": "\u0085x\u0085"})
        r("aval:x1c", "POST", f"/sugestoes/{p2}/avaliacao", {"avaliacao": "boa", "nota": "\u001cx\u001c"})
        r("aval:1000", "POST", f"/sugestoes/{p2}/avaliacao", {"avaliacao": "boa", "nota": "x" * 1000})
        r("aval:1001", "POST", f"/sugestoes/{p2}/avaliacao", {"avaliacao": "boa", "nota": "x" * 1001})
        r("aval:404", "POST", "/sugestoes/99999/avaliacao", {"avaliacao": "boa"})
        r("aval:aberto", "POST", f"/sugestoes/{i['aberto']}/avaliacao", {"avaliacao": "boa"})
        r("aval:real", "POST", f"/sugestoes/{i['real']}/avaliacao", {"avaliacao": "boa"})
        for rotulo, corpo in (("literal", {"avaliacao": "otima"}), ("vazio", {}), ("extra", {"avaliacao": "boa", "x": 1}), ("nota-num", {"avaliacao": "boa", "nota": 7}),
                              ("nulo", {"avaliacao": None}), ("lista", [])):
            r("aval:" + rotulo, "POST", f"/sugestoes/{p1}/avaliacao", corpo)
        r("aval:json-ruim", "POST", f"/sugestoes/{p1}/avaliacao", "nao json")
        for pid in ("0", "abc", "9223372036854775808"):
            r("aval:id-" + pid, "POST", f"/sugestoes/{pid}/avaliacao", {"avaliacao": "boa"})
        r("aval:sem-token", "POST", f"/sugestoes/{p1}/avaliacao", {"avaliacao": "boa"}, quem=None)
        r("aval:perm-ver", "POST", f"/sugestoes/{p1}/avaliacao", {"avaliacao": "boa"}, quem="ver")
        r("sug:depois", "GET", "/sugestoes")
        r("resumo:depois", "GET", "/sugestoes/resumo")
        r("ind:depois", "GET", f"/indicadores?desde={de}&ate={ate}&so_saude=true")
        # custos
        r("custos:a", "GET", f"/numeros/{a}/custos")
        r("custos:b", "GET", f"/numeros/{b}/custos", quem="editar")
        r("custos:404", "GET", "/numeros/99999/custos")
        r("custos:perm", "GET", f"/numeros/{a}/custos", quem="ver")

    def dump(self):
        time.sleep(1.0)  # a auditoria é gravada depois da resposta
        c = sqlite3.connect(self.db, timeout=15)
        try:
            return {t: [[normal(v) if isinstance(v, str) else v for v in linha] for linha in c.execute(f"SELECT * FROM {t} ORDER BY 1, 2")]
                    for t in ("atendimento_pedido", "painel_auditoria")}
        finally:
            c.close()


def pedidos_da_falsa():
    pedidos = falsa("pedidos?limpar=1", metodo="GET")[2]
    saida = []
    for p in json.loads(pedidos):
        if p["rota"] in ("sendtext", "midia", "grupos"):  # nenhuma rota da 15 fala com a Evolution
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
        falsa("instancias", {n: {"state": "open", "ownerJid": None, "token": "t"} for n in ("atend-a", "atend-b")})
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
    base = Path(args.db or r"C:\Temp\par15\par.db")
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        padrao = Path(r"C:\Temp\par15\app.jar")
        jar = Path(args.jar) if args.jar else (padrao if padrao.exists() else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None))
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests e copie para C:\\Temp\\par15\\app.jar, ou passe --jar.")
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
        print(f"=== ATENDIMENTO, indicadores (configuração {config}) ===")
        a, fa = rodar_lado("python", base.with_name(f"{base.stem}-{config}.db"), jar)
        b, fb = rodar_lado("python" if args.so_python else "java", base.with_name(f"{base.stem}-{config}-b.db"), jar)
        b.nome = "python2" if args.so_python else "java"
        if args.salvar:
            Path(args.salvar).write_text(json.dumps(a.passos, ensure_ascii=False, indent=1), encoding="utf-8")
        total_config = comparar(a, fa, b, fb)
        posts = [p for p in AnthropicFalsa.pedidos if p[0] == "POST"]
        if posts:
            print(f"  ERRO: a Anthropic falsa recebeu {len(posts)} POST (a trava da spec 15: zero)")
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