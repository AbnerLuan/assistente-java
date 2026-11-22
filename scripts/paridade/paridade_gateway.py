"""Paridade Python x Java do transporte da empresa (spec 13a): o endpoint síncrono v1, o gateway v2 e o callback /gateway/retorno.

Uso: paridade_gateway.py --parte a|b [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes] [--raiz-python pasta]

TRAVA ABSOLUTA (nunca uma empresa, a Anthropic nem a Evolution reais): só falsas em 127.0.0.1, na faixa 19300-19399: Evolution falsa 19301,
empresa falsa v1 (HTTP) 19302, gateway falso (HTTPS) 19303, Python 19310 e Java 19320. O script recusa rodar, ANTES de subir qualquer lado,
se EVOLUTION_URL, ATENDIMENTO_LLM_URL ou ATENDIMENTO_GATEWAY_URL do ambiente de quem o chama não forem exatamente os endereços abaixo
(ausente também recusa; o valor nunca é impresso), se houver ANTHROPIC_* no ambiente, um .env no diretório de trabalho (o script nunca o
lê) ou um banco memoria.db* ou dentro dos repos.

Mesma empresa falsa nos dois lados: empresa_falsa.py (um processo: v1 e gateway), que guarda os pedidos, decifra os envelopes com a
chave sintética e chama http://127.0.0.1:<porta do lado>/gateway/retorno com o token sintético. O par TLS é gerado na hora (D7):
SSL_CERT_FILE para o Python e -Djavax.net.ssl.trustStore para o Java.

Um lado por vez, cada um sobre um banco novo do mesmo seed (esperas, token e descartes são em memória e o callback vai para o lado que
está de pé). Cada lado sobe DUAS vezes: no síncrono (credencial na URL e ATENDIMENTO_LLM_AUTH_VALOR sentinela) e no gateway.
Roteiro por marcador #caso-N no texto do cliente, igual nos dois lados. Compara o que a empresa falsa recebeu (método, caminho,
Idempotency-Key, Authorization, x-client-id e x-client-secret, e o corpo ou o envelope decifrado, sem pedido_id/idPedido e horários),
as tabelas atendimento_pedido, mensagem, mensagem_enviada, atendimento_conversa e atendimento_evento, os envios da Evolution falsa, as
linhas de log "Endpoint da empresa" e "Gateway da empresa" (ids e ms normalizados), as chamadas diretas ao callback (status e corpo cru)
e a varredura da sentinela (log, banco e pedidos da Evolution: zero ocorrências). Imprime TOTAL DIFERENÇAS: N.

Parte b (spec 13b): as rotas de integração do painel (GET /api/atendimento/integracao e POST .../testar) e os comandos do colaborador
(webhook ao número de comandos), nas portas e com as recusas da parte a, mais o Anthropic "falso" na 19309 (nada escuta nela: a nuvem
não recebe nenhum webhook de cliente). Um lado por vez, três configurações (nuvem, síncrono, gateway), cada uma sobre um banco novo do
mesmo seed (25 pedidos com erro, número de comandos, corporativos, autorizados e dois comandos abertos para a recuperação da subida).
Compara status e TEXTO CRU de cada resposta (só duracao_ms, horários e ids gerados normalizados), o que a empresa falsa recebeu, a tabela
atendimento_comando, mensagem_enviada, os envios da Evolution falsa, a auditoria, as linhas de log de comando/empresa e a varredura da
sentinela (respostas, log, banco fora do seed e Evolution).
"""
import os
import sys
from pathlib import Path

PORTA_EVOLUTION, PORTA_V1, PORTA_GATEWAY, PORTA_PYTHON, PORTA_JAVA = 19301, 19302, 19303, 19310, 19320
PORTA_ANTHROPIC = 19309    # parte b: nada escuta aqui
FAIXA = (19300, 19399)
ENDERECOS = {"EVOLUTION_URL": "http://127.0.0.1:19301", "ATENDIMENTO_LLM_URL": "http://127.0.0.1:19302/base",
             "ATENDIMENTO_GATEWAY_URL": "https://127.0.0.1:19303/api"}


def _recusas(argv) -> list:
    """Tudo o que impede a corrida, conferido antes de importar ou subir qualquer coisa. Nunca imprime o valor de uma variável."""
    motivos = []
    for variavel, esperado in ENDERECOS.items():
        if os.environ.get(variavel) != esperado:
            motivos.append(f"{variavel} precisa ser exatamente {esperado} (a falsa desta paridade); "
                           + ("a variável está ausente" if variavel not in os.environ else "o valor do ambiente é outro"))
    for variavel in sorted(os.environ):
        if variavel.upper().startswith("ANTHROPIC_"):
            motivos.append(f"{variavel} está no ambiente: a empresa não usa a Anthropic e a paridade não roda com a variável")
    if (Path.cwd() / ".env").exists():
        motivos.append("há um .env no diretório de trabalho: o script nunca o lê, mas recusa rodar ao lado dele")
    bancos = [os.environ.get("MEMORIA_DB", "")]
    if "--db" in argv and argv.index("--db") + 1 < len(argv):
        bancos.append(argv[argv.index("--db") + 1])
    aqui = Path(__file__).resolve().parent
    repos = [aqui.parent.parent.resolve(), Path(os.environ.get("ASSISTENTE_PY_RAIZ", r"C:\Git\pessoal\assistente-py")).resolve()]
    for banco in bancos:
        if not banco:
            continue
        if Path(banco).name.lower().startswith("memoria.db"):
            motivos.append("o banco não pode ser memoria.db (use um arquivo novo fora dos dois repos)")
        elif any(r in Path(banco).resolve().parents for r in repos):
            motivos.append("o banco não pode ficar dentro de um dos repos")
    return motivos


if "--parte" not in sys.argv or sys.argv[sys.argv.index("--parte") + 1:][:1] not in (["a"], ["b"]):
    sys.exit("Uso: paridade_gateway.py --parte a|b [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes] [--raiz-python pasta]")
_motivos = _recusas(sys.argv)
if _motivos:
    print("Recusado: " + "; ".join(_motivos) + ". Nenhum lado foi subido e nada saiu para a rede.")
    sys.exit(2)

import argparse, atexit, base64, hashlib, hmac, http.client, json, re, socket, sqlite3, time
from datetime import datetime, timedelta
from urllib.parse import quote

import jwt

sys.path.insert(0, str(Path(__file__).resolve().parent))
import empresa_falsa
import evolution_falsa
import paridade_numeros as pn

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

pn.PORTA_FALSA, pn.PORTA_PYTHON, pn.PORTA_JAVA = PORTA_EVOLUTION, PORTA_PYTHON, PORTA_JAVA
DETALHES = False
GRUPO_INTERNO = "120363000000000081@g.us"
CASOS_V1 = list(range(1, 14))
CASOS_GW = list(range(1, 12))
TS_ISO = re.compile(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:[+-]\d\d:\d\d)?")
UUID = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
CARIMBO = re.compile(r"\[(?:segunda|terça|quarta|quinta|sexta)-feira, \d\d/\d\d/\d{4} \d\d:\d\d\]|\[(?:sábado|domingo), \d\d/\d\d/\d{4} \d\d:\d\d\]")
SENTINELAS = [empresa_falsa.SENHA, empresa_falsa.AUTH_VALOR, empresa_falsa.CLIENT_SECRET, empresa_falsa.RETORNO_TOKEN,
              base64.b64encode(empresa_falsa.CHAVE).decode(), empresa_falsa.PREFIXO_BEARER]
ESTADO = {"modo": "sincrono", "tls": None, "porta_do_lado": None}


def token_de(instancia: str) -> str:
    d = hmac.new(pn.WEBHOOK_SECRET.encode(), instancia.encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(d).rstrip(b"=").decode()


def iso(momento: datetime) -> str:
    return momento.strftime("%Y-%m-%dT%H:%M:%S")


def ts(valor):
    return None if valor is None else "<ts>"


# --- ambiente dos lados ---

_ambiente_base = pn.ambiente


def ambiente(perfil: str, db: Path) -> dict:
    env = _ambiente_base(perfil, db)
    assert env["EVOLUTION_URL"] == ENDERECOS["EVOLUTION_URL"], "a paridade só fala com a Evolution falsa"
    tls = ESTADO["tls"]
    opcoes = ("-Duser.timezone=America/Sao_Paulo -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 "
              f"-Djavax.net.ssl.trustStore={tls['p12']} -Djavax.net.ssl.trustStorePassword={empresa_falsa.SENHA_P12} "
              "-Djavax.net.ssl.trustStoreType=PKCS12")
    env.update({"ASSISTENTE_ATENDIMENTO_TAREFAS_DE_FUNDO": "true", "JAVA_TOOL_OPTIONS": opcoes,
                "SSL_CERT_FILE": str(tls["cert"])})   # o httpx do Python confia só no certificado sintético
    if ESTADO["modo"] == "nuvem":     # parte b: o provedor na nuvem, com a Anthropic apontada para onde nada escuta
        env.update({"ATENDIMENTO_PROVEDOR": "nuvem", "ANTHROPIC_API_KEY": "chave-anthropic-sintetica-13b",
                    "ANTHROPIC_BASE_URL": f"http://127.0.0.1:{PORTA_ANTHROPIC}",
                    "ASSISTENTE_ANTHROPIC_URL": f"http://127.0.0.1:{PORTA_ANTHROPIC}"})
    elif ESTADO["modo"] == "sincrono":
        env.update({"ATENDIMENTO_LLM_URL": f"http://{empresa_falsa.USUARIO}:{empresa_falsa.SENHA}@127.0.0.1:{PORTA_V1}/base",
                    "ATENDIMENTO_LLM_AUTH_VALOR": empresa_falsa.AUTH_VALOR})
    else:
        env.update({"ATENDIMENTO_LLM_MODO": "gateway", "ATENDIMENTO_GATEWAY_URL": f"https://127.0.0.1:{PORTA_GATEWAY}/api",
                    "ATENDIMENTO_GATEWAY_CLIENT_ID": empresa_falsa.CLIENT_ID, "ATENDIMENTO_GATEWAY_CLIENT_SECRET": empresa_falsa.CLIENT_SECRET,
                    "ATENDIMENTO_GATEWAY_CHAVE": base64.b64encode(empresa_falsa.CHAVE).decode(),
                    "ATENDIMENTO_GATEWAY_RETORNO_TOKEN": empresa_falsa.RETORNO_TOKEN,
                    "ATENDIMENTO_URL_PUBLICA": "https://bot.paridade.invalid"})
    assert all(ESTADO["modo"] == "nuvem" and k in ("ANTHROPIC_API_KEY", "ANTHROPIC_BASE_URL") for k in env if k.upper().startswith("ANTHROPIC_")),         "a empresa não usa a Anthropic"
    return env


pn.ambiente = ambiente


# --- seed ---

def semear(db: Path):
    pn.semear(db)
    agora = datetime.now().replace(microsecond=0)
    c = sqlite3.connect(db, timeout=15)
    try:
        c.execute("INSERT INTO numero (instancia, apelido, ativo, telefone, criado_em) VALUES ('atend-emp','Empresa',1,'5500000000041',?)", (iso(agora),))
        nid = c.execute("SELECT id FROM numero WHERE instancia = 'atend-emp'").fetchone()[0]
        c.execute("INSERT INTO atendimento_config (numero_id, modo, agrupamento_s, carencia_s, retorno_ia_min, horario_json, fuso, grupo_interno_jid, "
                  "alerta_sem_resposta_min, mensagem_transferencia, atualizado_em) VALUES (?,'ia_primeiro',1,3,30,'{}','America/Sao_Paulo',?,60,"
                  "'Vou verificar os detalhes com atenção e já te retorno.',?)", (nid, GRUPO_INTERNO, iso(agora)))
        c.execute("INSERT INTO meta (chave, valor) VALUES ('atendimento_vivo_em', ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor", (iso(agora),))
        c.commit()
    finally:
        c.close()


def jid_do_caso(modo: str, caso: int) -> str:
    return f"5542999992{(0 if modo == 'sincrono' else 1) * 100 + caso:03d}@s.whatsapp.net"


def mensagem(instancia, jid, id_, texto):
    return {"event": "messages.upsert", "instance": instancia,
            "data": {"key": {"remoteJid": jid, "fromMe": False, "id": id_}, "pushName": "Cliente Sintético",
                     "message": {"conversation": texto}, "messageType": "conversation", "messageTimestamp": 1700000000}}


class Lado:
    def __init__(self, nome: str, porta: int, db: Path, falsa):
        self.nome, self.porta, self.db, self.falsa = nome, porta, db, falsa
        self.seq = 0
        self.diretas: list = []

    def hook(self, jid: str, texto: str):
        self.seq += 1
        corpo = mensagem("atend-emp", jid, f"PAR13A{self.seq:03d}", texto)
        caminho = f"/webhook/evolution/{quote('atend-emp', safe='')}/{quote(token_de('atend-emp'), safe='')}"
        st, resp = pn.pedir(self.porta, "POST", caminho, corpo)
        assert st == 200 and resp == {"ok": True}, f"webhook recusado ({st}): {resp}"

    def contar(self, sql: str) -> int:
        c = sqlite3.connect(self.db, timeout=15)
        try:
            return c.execute(sql).fetchone()[0]
        finally:
            c.close()

    def estado_da_falsa(self) -> tuple:
        evo = len([p for p in pn.controle("GET", "pedidos") if p.get("rota") in ("sendtext", "presence")])
        return len(self.falsa.registros), evo

    def esperar_quieto(self, quieto: float = 4.0, limite: float = 120.0):
        """Até as falsas ficarem `quieto` segundos sem pedido novo e nenhum pedido em aberto no banco."""
        ultimo, desde, inicio = None, time.time(), time.time()
        while time.time() - inicio < limite:
            atual = self.estado_da_falsa()
            if atual != ultimo:
                ultimo, desde = atual, time.time()
            elif time.time() - desde >= quieto and self.contar("SELECT count(*) FROM atendimento_pedido WHERE concluido_em IS NULL") == 0:
                return
            time.sleep(0.5)
        raise SystemExit(f"{self.nome}: o sistema não ficou quieto em {limite:.0f} s")

    def caso(self, modo: str, n: int, quieto: float = 4.0):
        self.hook(jid_do_caso(modo, n), f"preciso de ajuda #caso-{n}")
        time.sleep(1.5)
        self.esperar_quieto(quieto)

    def sequencia(self, modo: str):
        # a subida já recuperou o que havia (nada); um webhook por caso, esperando o pedido fechar
        if modo == "sincrono":
            for n in CASOS_V1:
                self.caso(modo, n)
            # porta fechada: a conexão é recusada, espera 5 s e tenta de novo uma vez (conexao)
            self.falsa.fechar_v1()
            self.caso(modo, 14, quieto=3.0)
            self.falsa.abrir_v1()
        else:
            for n in CASOS_GW:
                self.caso(modo, n)
            self.falsa.auth_recusa = True       # o /auth recusa: o caso 12 revoga o token e o novo login dá auth_4xx (bloqueio de 10 s)
            self.caso(modo, 12, quieto=3.0)
            self.falsa.auth_recusa = False
            self.chamadas_diretas()

    # --- o callback chamado direto ---

    def direto(self, rotulo, **kw):
        try:
            st, corpo = empresa_falsa.chamar_retorno(self.porta, **kw)
        except Exception as e:      # a conexão que o servidor derruba: o tipo da exceção é o resultado
            st, corpo = "erro", type(e).__name__
        self.diretas.append([rotulo, st, corpo])

    def chamadas_diretas(self):
        tok = empresa_falsa.RETORNO_TOKEN
        bom = [("Authorization", f"Bearer {tok}"), ("Content-Type", "application/json")]
        vazio = json.dumps({"payload": empresa_falsa.cifrar({"idPedido": "pedido-que-nao-existe", "status": "CONCLUIDO"})}).encode()
        self.direto("sem token", corpo=vazio, cabecalhos=[("Content-Type", "application/json")])
        self.direto("token errado", corpo=vazio, cabecalhos=[("Authorization", "Bearer errado")])
        self.direto("dois Authorization", corpo=vazio, cabecalhos=[bom[0], bom[0], bom[1]])
        self.direto("bearer minúsculo", corpo=vazio, cabecalhos=[("Authorization", f"bearer {tok}")])
        self.direto("outro esquema", corpo=vazio, cabecalhos=[("Authorization", f"Basic {tok}")])
        self.direto("barra final", corpo=vazio, caminho="/gateway/retorno/")
        self.direto("GET", corpo=b"", metodo="GET")
        self.direto("token no caminho", corpo=vazio, caminho=f"/gateway/retorno/{tok}")
        self.direto("%00", corpo=vazio, caminho="/gateway/retorno%00")
        self.direto("%2F", corpo=vazio, caminho="/gateway/retorno%2F")
        self.direto("não-ASCII codificado", corpo=vazio, caminho="/gateway/retorno%C3%A1")
        self.direto("corpo de 256 KiB + 1", corpo=b" " * (256 * 1024 + 1))
        self.direto("não JSON", corpo=b"isto nao e json")
        self.direto("payload que não é texto", corpo=b'{"payload": 123}')
        self.direto("cifra inválida", corpo=json.dumps({"payload": "AAAA"}).encode())
        self.direto("sem idPedido", corpo=json.dumps({"payload": empresa_falsa.cifrar({"status": "CONCLUIDO"})}).encode())
        self.direto("pedido desconhecido", corpo=vazio)


# --- o que cada lado deixou ---

def _sem_hora(o):
    return json.loads(TS_ISO.sub("<ts>", json.dumps(o, ensure_ascii=False)))


def banco(db: Path) -> dict:
    c = sqlite3.connect(db, timeout=15)
    try:
        posicao, contagem = {}, {}
        for mid, cid in c.execute("SELECT id, conversa_id FROM mensagem ORDER BY id"):
            contagem[cid] = contagem.get(cid, 0) + 1
            posicao[mid] = contagem[cid]
        pedidos = []
        for r in c.execute("SELECT conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, concluido_em, duracao_ms, http_status, "
                           "acao, mensagens_json, motivo, mensagem_cliente, erro, enviadas, descartada_motivo, provedor, transporte, "
                           "gateway_mensagem_id, gateway_status, aceito_em, retorno_em FROM atendimento_pedido ORDER BY conversa_id, id"):
            pedidos.append([r[0], r[1], posicao.get(r[2]), posicao.get(r[3]), ts(r[4]), ts(r[5]), None if r[6] is None else "<ms>", *r[7:19],
                            ts(r[19]), ts(r[20])])
        mensagens = [[r[0], r[1], r[2], r[3], r[4], CARIMBO.sub("[<carimbo>]", r[5] or ""), ts(r[6])] for r in c.execute(
            "SELECT conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em FROM mensagem ORDER BY conversa_id, id")]
        estado = [[r[0], r[1], ts(r[2]), ts(r[3]), ts(r[4]), ts(r[5]), ts(r[6]), ts(r[7]), r[8], r[9], ts(r[10])] for r in c.execute(
            "SELECT conversa_id, estado, ultimo_cliente_em, ultimo_humano_em, ultima_ia_em, responder_em, geracao_iniciada_em, "
            "aguardando_humano_desde, alertas_enviados, motivo_transferencia, atualizado_em FROM atendimento_conversa ORDER BY conversa_id")]
        eventos = [[r[0], r[1], r[2], r[3], r[4], _sem_hora(r[5]), ts(r[6])] for r in c.execute(
            "SELECT conversa_id, tipo, de, para, origem, dados_json, criado_em FROM atendimento_evento ORDER BY conversa_id, id")]
        enviadas = [list(r) for r in c.execute("SELECT numero_id, conversa_id FROM mensagem_enviada ORDER BY numero_id, conversa_id, wa_msg_id")]
        return {"atendimento_pedido": pedidos, "mensagem": mensagens, "atendimento_conversa": estado, "atendimento_evento": eventos,
                "mensagem_enviada": enviadas}
    finally:
        c.close()


def tudo_do_banco(db: Path) -> str:
    c = sqlite3.connect(db, timeout=15)
    try:
        partes = []
        for (t,) in c.execute("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'").fetchall():
            partes.append(repr(c.execute(f'SELECT * FROM "{t}"').fetchall()))
        return "\n".join(partes)
    finally:
        c.close()


def normalizar_pedido(corpo):
    """O corpo v1 ou o envelope decifrado, sem o id do pedido (UUID novo a cada corrida) nem os horários."""
    return json.loads(UUID.sub("<id>", TS_ISO.sub("<ts>", json.dumps(corpo, ensure_ascii=False))))


def recebido_pela_empresa(falsa) -> list:
    saida = []
    for r in falsa.registros:
        cab = dict(r["cabecalhos"])
        if "idempotency-key" in cab:
            pid = (r["corpo"] or {}).get("pedido_id")
            cab["idempotency-key"] = "<igual ao pedido_id>" if cab["idempotency-key"] == pid else "<DIFERENTE do pedido_id>"
        saida.append([r["via"], r["metodo"], r["caminho"], r["caso"], cab, normalizar_pedido(r["corpo"])])
    # a ordem entre casos é a do roteiro (um por vez); dentro do caso, a de chegada
    return saida


def evolucao_da_falsa() -> dict:
    textos = {}
    for p in pn.controle("GET", "pedidos"):
        if p.get("rota") == "sendtext":
            corpo = p.get("corpo") or {}
            textos.setdefault(f"{(p.get('caminho') or '').rsplit('/', 1)[-1]}|{corpo.get('number')}", []).append(corpo.get("text") or "")
    for chave in textos:
        if chave.endswith("@g.us"):
            textos[chave] = sorted(re.sub(r"há \d+ min", "há N min", t) for t in textos[chave])
    return textos


def texto_do_evolution() -> str:
    return json.dumps(pn.controle("GET", "pedidos"), ensure_ascii=False)


ACCESS_LOG = re.compile(r'^INFO:\s+127\.0\.0\.1:\d+ - "')
LINHA_DO_PYTHON = re.compile(r"^(INFO|WARNING|ERROR):[^:]+:(.*)$")
LINHA_DO_JAVA = re.compile(r"^\S+\s+(INFO|WARN|ERROR)\s+\d+ --- \[.*?\]\s+\S+\s*: (.*)$")


def logs_da_empresa(log: Path) -> list:
    achados = []
    for linha in log.read_bytes().decode("utf-8", errors="replace").splitlines():
        m = LINHA_DO_PYTHON.match(linha) or LINHA_DO_JAVA.match(linha)
        if m and m.group(2).startswith(("Endpoint da empresa", "Gateway da empresa")):
            msg = UUID.sub("<id>", m.group(2))
            msg = re.sub(r"\d+ ms", "N ms", msg)
            # o retorno repetido: depois de resolvido o pedido pode ou não já ter saído do registro (corrida entre threads e laço)
            msg = re.sub(r"retorno descartado \((repetido|pedido_desconhecido)\)", "retorno descartado (repetido ou desconhecido)", msg)
            achados.append([{"WARN": "WARNING"}.get(m.group(1), m.group(1)), msg])
    return sorted(achados)


def rodar_lado(lado: str, modo: str, base: Path, jar, token: str, falsa):
    db = base.with_name(f"{base.stem}-{modo}-{lado}.db")
    pn.apagar_banco(db)
    ESTADO["modo"] = modo
    p, _ = pn.subir("python", "ATENDIMENTO", db, jar, db.with_suffix(".migracao.log"), token)
    pn.parar(p)
    for tentativa in range(10):
        time.sleep(1)
        try:
            semear(db)
            break
        except sqlite3.OperationalError:
            if tentativa == 9:
                raise
    pn.controle("POST", "reset")
    falsa.zerar()
    falsa.porta_do_lado = PORTA_PYTHON if lado == "python" else PORTA_JAVA
    log = db.with_suffix(".log")
    p, porta = pn.subir(lado, "ATENDIMENTO", db, jar, log, token)
    try:
        l = Lado(lado, porta, db, falsa)
        l.sequencia(modo)
        time.sleep(1)
        final = {"banco": banco(db), "empresa": recebido_pela_empresa(falsa), "evolution": evolucao_da_falsa(), "diretas": l.diretas}
        tudo = {"log": log.read_bytes().decode("utf-8", errors="replace"), "banco": tudo_do_banco(db), "evolution": texto_do_evolution()}
    finally:
        pn.parar(p)
    final["logs"] = logs_da_empresa(log)
    # O access log do uvicorn (só do Python) mostra o caminho que a chamada direta "token no caminho" pediu: é o servidor dele, não o módulo
    tudo["log"] = chr(10).join(l for l in tudo["log"].splitlines() if not ACCESS_LOG.match(l))
    if modo == "sincrono":
        # O v1 do Python NÃO mascara o que a empresa escreve no pedido (endpoint.sem_segredo só vai ao painel e à assistente técnica, spec 17):
        # o eco do caso 13 fica no banco e vai ao cliente nos dois lados, igual; o resto da sentinela continua valendo
        for eco in (empresa_falsa.ECO_MOTIVO, empresa_falsa.ECO_MENSAGEM):
            for onde in ("banco", "evolution"):
                tudo[onde] = tudo[onde].replace(eco, "<eco do caso 13>").replace(json.dumps(eco, ensure_ascii=False)[1:-1], "<eco do caso 13>")
    final["sentinela"] = {onde: [s for s in SENTINELAS if s in texto] for onde, texto in tudo.items()}
    return l, final


def mostrar(rotulo, a, fa, b, fb) -> int:
    igual = fa == fb
    print(f"  {'ok' if igual else 'DIFERENTE':<10} {rotulo}")
    if igual:
        return 0
    if isinstance(fa, list):
        print(f"      só no {a}: {json.dumps([r for r in fa if r not in fb], ensure_ascii=False)[:2500]}")
        print(f"      só no {b}: {json.dumps([r for r in fb if r not in fa], ensure_ascii=False)[:2500]}")
    else:
        print(f"      {a}: {json.dumps(fa, ensure_ascii=False)[:2500]}")
        print(f"      {b}: {json.dumps(fb, ensure_ascii=False)[:2500]}")
    return 1


def comparar(modo: str, a: Lado, fa: dict, b: Lado, fb: dict) -> int:
    dif = 0
    print(f"=== {modo} ===")
    for t in fa["banco"]:
        dif += mostrar(f"{t} ({len(fa['banco'][t])}/{len(fb['banco'][t])} linhas)", a.nome, fa["banco"][t], b.nome, fb["banco"][t])
    dif += mostrar(f"o que a empresa falsa recebeu ({len(fa['empresa'])}/{len(fb['empresa'])} pedidos)", a.nome, fa["empresa"], b.nome, fb["empresa"])
    dif += mostrar("sendText à Evolution falsa", a.nome, fa["evolution"], b.nome, fb["evolution"])
    dif += mostrar(f"linhas de log Endpoint/Gateway da empresa ({len(fa['logs'])}/{len(fb['logs'])})", a.nome, fa["logs"], b.nome, fb["logs"])
    if modo == "gateway":
        dif += mostrar(f"chamadas diretas ao callback ({len(fa['diretas'])}/{len(fb['diretas'])})", a.nome, fa["diretas"], b.nome, fb["diretas"])
    for lado, f in ((a, fa), (b, fb)):
        achou = {onde: v for onde, v in f["sentinela"].items() if v}
        print(f"  {'ok' if not achou else 'DIFERENTE':<10} sentinela fora de log, banco e Evolution em {lado.nome}: {len(achou)} lugares com ocorrência")
        dif += 1 if achou else 0
    if DETALHES:
        print(f"      {a.nome} completo: {json.dumps(fa, ensure_ascii=False)}")
        print(f"      {b.nome} completo: {json.dumps(fb, ensure_ascii=False)}")
    return dif


def portas_escutando() -> list:
    abertas = []
    for porta in range(FAIXA[0], FAIXA[1] + 1):
        s = socket.socket()
        s.settimeout(0.05)
        if s.connect_ex(("127.0.0.1", porta)) == 0:
            abertas.append(porta)
        s.close()
    return abertas


def exigir_o_fuso_da_maquina():
    if time.timezone != 10800:
        sys.exit("Recusado: o fuso da máquina precisa ser America/Sao_Paulo (UTC-3) para o Python e o Java terem a mesma hora local.")


# ===================================================================================================================
# Parte b (spec 13b): rotas de integração do painel e comandos do colaborador
# ===================================================================================================================

PORTA_NUVEM_FALSA = PORTA_ANTHROPIC
COMANDOS_JID_CORP1 = "5500000000041@s.whatsapp.net"      # corporativo (atend-emp)
COMANDOS_JID_CORP2 = "5500000000042@s.whatsapp.net"      # corporativo (atend-corp2): o das 31 mensagens seguidas
COMANDOS_JID_DESATIVADO = "5500000000043@s.whatsapp.net"
COMANDOS_JID_AUT1 = "5542999990001@s.whatsapp.net"       # autorizado
COMANDOS_JID_AUT2_SEM9 = "554299990002@s.whatsapp.net"   # autorizado cadastrado com o nono dígito, o jid vem sem ele
COMANDOS_JID_DESCONHECIDO = "5511999990009@s.whatsapp.net"
INST_CMD = "atend-cmd"
NORMA_DURACAO = re.compile(r'("duracao_ms":\s*)\d+')
FUNCOES = {1: ("ver", {"atendimento_integracao": "ver"}), 2: ("editar", {"atendimento_integracao": "editar"}),
           3: ("nada", {}), 4: ("outra", {"atendimento_conversas": "ver"})}


def token_de_usuario_b(uid: int) -> str:
    agora = int(time.time())
    return jwt.encode({"sub": f"u:{uid}", "v": 1, "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")


def semear_b(db: Path):
    semear(db)
    agora = datetime.now().replace(microsecond=0)
    c = sqlite3.connect(db, timeout=15)
    try:
        for uid, (login, grade) in FUNCOES.items():
            c.execute("INSERT INTO painel_usuario (id, login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, atualizado_em) "
                      "VALUES (?, ?, ?, 'x', 1, 1, 0, '2026-10-01T00:00:00', '2026-10-01T00:00:00')", (uid, login, login))
            for funcao, nivel in grade.items():
                c.execute("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (?, ?, ?)", (uid, funcao, nivel))
        for instancia, apelido, ativo, telefone in (("atend-corp2", "Corporativo 2", 1, "5500000000042"),
                                                    ("atend-corp3", "Corporativo desativado", 0, "5500000000043"),
                                                    (INST_CMD, "Comandos", 1, "5500000000051")):
            c.execute("INSERT INTO numero (instancia, apelido, ativo, telefone, criado_em) VALUES (?,?,?,?,?)",
                      (instancia, apelido, ativo, telefone, iso(agora)))
        nid = c.execute("SELECT id FROM numero WHERE instancia = ?", (INST_CMD,)).fetchone()[0]
        c.execute("INSERT INTO atendimento_config (numero_id, modo, agrupamento_s, carencia_s, retorno_ia_min, horario_json, fuso, "
                  "alerta_sem_resposta_min, mensagem_transferencia, atualizado_em, papel, comandos_autorizados_json) "
                  "VALUES (?,'ia_primeiro',1,3,30,'{}','America/Sao_Paulo',60,'x',?,'comandos',?)",
                  (nid, iso(agora), json.dumps(["5542999990001", "5542999990002"])))
        emp = c.execute("SELECT id FROM numero WHERE instancia = 'atend-emp'").fetchone()[0]
        c.execute("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, "
                  "limite_diario_usd, criada_em) VALUES (?,?,?,'individual','MODULO',NULL,'atendimento',1,1.0,?)",
                  (emp, "5542999990900@s.whatsapp.net", "Cliente do seed", iso(agora - timedelta(days=2))))
        cid = c.execute("SELECT id FROM conversa WHERE numero_id = ?", (emp,)).fetchone()[0]
        # 25 pedidos com erro: provedor e transporte misturados, a credencial (inteira e cortada no 300), 2.000 caracteres e unicode.
        # empresa + gateway = 21 (passa do limite de 20 no gateway); empresa = 23 (idem no síncrono); nuvem e síncrono ficam de fora do gateway
        credenciais = [empresa_falsa.AUTH_VALOR, empresa_falsa.SENHA, f"{empresa_falsa.USUARIO}:{empresa_falsa.SENHA}", empresa_falsa.CLIENT_SECRET,
                       empresa_falsa.RETORNO_TOKEN, base64.b64encode(empresa_falsa.CHAVE).decode(), f"{empresa_falsa.PREFIXO_BEARER}7",
                       empresa_falsa.CLIENT_ID]
        for i in range(1, 26):
            provedor = "nuvem" if i in (7, 14, 21) else "empresa"
            transporte = "sincrono" if i in (5, 10) else "gateway"
            cred = credenciais[i % len(credenciais)]
            if i % 6 == 0:
                erro = "x" * (295 - len(cred) // 2) + cred + "y" * 1700          # a credencial cruza o corte de 300
            elif i % 6 == 1:
                erro = f"falha {i}: ação não concluída — ✓ 日本語 \U0001F600 {cred} fim"
            elif i % 6 == 2:
                erro = f"o endpoint respondeu {cred}"
            else:
                erro = f"erro {i} sem segredo"
            ts_i = iso(agora - timedelta(hours=30 - i))
            c.execute("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, duracao_ms, http_status, erro, "
                      "enviadas, provedor, transporte, gateway_status) VALUES (?,?,?,?,?,?,?,?,0,?,?,?)",
                      (f"seed-{i:02d}", cid, "real" if i % 2 else "sombra", ts_i, ts_i, 100 + i, 500 if i % 3 else None,
                       erro, provedor, transporte, "FALHA_IA" if transporte == "gateway" and i % 4 == 1 else None))
        for i in (26, 27):       # sem erro: nunca entram na lista
            ts_i = iso(agora - timedelta(hours=3))
            c.execute("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, duracao_ms, http_status, erro, "
                      "enviadas, provedor, transporte) VALUES (?,?,'real',?,?,10,200,?,0,'empresa','gateway')",
                      (f"seed-{i:02d}", cid, ts_i, ts_i, None if i == 26 else ""))
        # os comandos abertos que a recuperação da subida conclui: um de 10 min (recebe FALHA) e um de 2 h (fica sem resposta)
        for rotulo, minutos in (("SEED-10MIN", 10), ("SEED-2H", 120)):
            c.execute("INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, id_pedido, criado_em) "
                      "VALUES (?,?,?,?,'corporativo','texto',?,?)",
                      (nid, rotulo, COMANDOS_JID_CORP1, "5500000000041", f"00000000-0000-4000-8000-0000000000{minutos:02d}"[:36],
                       iso(agora - timedelta(minutes=minutos))))
        c.commit()
    finally:
        c.close()


def pedir_cru(porta: int, metodo: str, caminho: str, token: str | None = None) -> tuple:
    cab = {"Authorization": f"Bearer {token}"} if token else {}
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=60)
    try:
        con.request(metodo, caminho, headers=cab)
        r = con.getresponse()
        return r.status, r.read().decode("utf-8", errors="replace")
    finally:
        con.close()


def normalizar_texto(texto: str) -> str:
    return NORMA_DURACAO.sub(r'\1"<ms>"', UUID.sub("<id>", TS_ISO.sub("<ts>", texto)))


def mensagem_b(jid: str, id_: str, texto: str | None = None, de_mim: bool = False, tipo="conversation", extra=None):
    corpo = {"conversation": texto} if tipo == "conversation" else extra
    return {"event": "messages.upsert", "instance": INST_CMD,
            "data": {"key": {"remoteJid": jid, "fromMe": de_mim, "id": id_}, "pushName": "Colaborador Sintético",
                     "message": corpo, "messageType": tipo, "messageTimestamp": 1700000000}}


class LadoB(Lado):
    def __init__(self, *a):
        super().__init__(*a)
        self.respostas: list = []

    def pegar(self, rotulo: str, metodo: str, caminho: str, token: str | None):
        st, texto = pedir_cru(self.porta, metodo, caminho, token)
        self.respostas.append([rotulo, st, normalizar_texto(texto)])
        if DETALHES:
            print(f"      {self.nome} {rotulo}: {st} {normalizar_texto(texto)[:300]}")
        return st

    def contar_abertos(self) -> int:
        return self.contar("SELECT count(*) FROM atendimento_pedido WHERE concluido_em IS NULL") \
            + self.contar("SELECT count(*) FROM atendimento_comando WHERE concluido_em IS NULL")

    def esperar_quieto(self, quieto: float = 4.0, limite: float = 120.0):
        ultimo, desde, inicio = None, time.time(), time.time()
        while time.time() - inicio < limite:
            atual = self.estado_da_falsa()
            if atual != ultimo:
                ultimo, desde = atual, time.time()
            elif time.time() - desde >= quieto and self.contar_abertos() == 0:
                return
            time.sleep(0.5)
        raise SystemExit(f"{self.nome}: o sistema não ficou quieto em {limite:.0f} s")

    def comando(self, jid, texto=None, de_mim=False, tipo="conversation", extra=None, id_=None, esperar=True):
        self.seq += 1
        corpo = mensagem_b(jid, id_ or f"PAR13B{self.seq:03d}", texto, de_mim, tipo, extra)
        caminho = f"/webhook/evolution/{quote(INST_CMD, safe='')}/{quote(token_de(INST_CMD), safe='')}"
        st, resp = pn.pedir(self.porta, "POST", caminho, corpo)
        assert st == 200 and resp == {"ok": True}, f"webhook recusado ({st}): {resp}"
        if esperar:
            time.sleep(1.5)
            self.esperar_quieto()

    def testar(self, rotulo: str, token: str, espera: float = 11.0, depois_429: bool = False):
        self.pegar(rotulo, "POST", "/api/atendimento/integracao/testar", token)
        if depois_429:
            self.pegar(rotulo + " (segundo, imediato)", "POST", "/api/atendimento/integracao/testar", token_mestre(self))
        time.sleep(espera)

    def rotas_de_leitura(self, modo: str):
        for rotulo, token in (("GET master", self.token), ("GET usuário ver", token_de_usuario_b(1)), ("GET usuário editar", token_de_usuario_b(2)),
                              ("GET usuário sem função", token_de_usuario_b(3)), ("GET usuário de outra função", token_de_usuario_b(4)),
                              ("GET sem token", None), ("GET token ruim", "token-ruim")):
            self.pegar(f"{modo}: {rotulo}", "GET", "/api/atendimento/integracao", token)
        for rotulo, token in (("POST sem token", None), ("POST token ruim", "token-ruim"), ("POST usuário ver", token_de_usuario_b(1)),
                              ("POST usuário sem função", token_de_usuario_b(3))):
            self.pegar(f"{modo}: {rotulo}", "POST", "/api/atendimento/integracao/testar", token)

    def sequencia_b(self, modo: str):
        self.esperar_quieto()          # a recuperação da subida (o comando de 10 min recebe FALHA) termina antes de tudo
        self.rotas_de_leitura(modo)
        f = self.falsa
        if modo == "nuvem":
            self.pegar("nuvem: POST testar master", "POST", "/api/atendimento/integracao/testar", self.token)
            self.pegar("nuvem: POST testar usuário editar", "POST", "/api/atendimento/integracao/testar", token_de_usuario_b(2))
            return
        if modo == "sincrono":
            f.forcar_v1 = 1
            self.testar("síncrono: responder", token_de_usuario_b(2), depois_429=True)
            for rotulo, caso in (("401", 9), ("503", 10), ("JSON inválido", 6), ("eco da credencial", 13), ("resposta grande", 12), ("redirecionamento", 11)):
                f.forcar_v1 = caso
                self.testar(f"síncrono: {rotulo}", self.token)
            f.forcar_v1 = 1
            f.fechar_v1()                        # a porta fechada: tenta de novo uma vez com o mesmo pedido_id
            self.testar("síncrono: porta fechada", self.token)
            f.abrir_v1()
            self.pegar("síncrono: GET depois dos testes", "GET", "/api/atendimento/integracao", self.token)
            self.comando(COMANDOS_JID_CORP1, "#caso-1 adiciona na lista: teste 01")        # sem o gateway ligado: indisponivel
            return
        # gateway
        self.testar("gateway: ENVIADA_IA com retorno", token_de_usuario_b(2), depois_429=True)
        self.pegar("gateway: GET depois do primeiro teste", "GET", "/api/atendimento/integracao", self.token)
        f.forcar_gw = "nao_associado"
        self.testar("gateway: NAO_ASSOCIADO", self.token)
        f.forcar_gw = None
        f.auth_recusa = True
        self.testar("gateway: login 401", self.token)
        f.auth_recusa = False
        f.forcar_gw = "envio401"
        self.testar("gateway: envio 401", self.token)
        f.forcar_gw = "sem_retorno"
        self.testar("gateway: sem retorno no prazo", self.token, espera=11.0)
        f.forcar_gw = None
        # os comandos do colaborador
        self.comando(COMANDOS_JID_CORP1, "#caso-1 adiciona na lista: teste 01")
        self.comando(COMANDOS_JID_AUT1, "#caso-2 adiciona na lista: teste 02")
        self.comando(COMANDOS_JID_AUT2_SEM9, "#caso-7 adiciona na lista: teste 03 ação ✓")
        self.comando(COMANDOS_JID_DESCONHECIDO, "#caso-1 adiciona na lista: teste 04")
        self.comando(COMANDOS_JID_CORP1, "#caso-1 adiciona na lista: teste 05", de_mim=True)
        self.comando(COMANDOS_JID_DESATIVADO, "#caso-1 adiciona na lista: teste 06")
        self.comando(COMANDOS_JID_CORP1, tipo="imageMessage", extra={"imageMessage": {"mimetype": "image/jpeg", "caption": "foto"}})
        self.comando(COMANDOS_JID_CORP1, "#caso-1 " + "x" * (4001 - len("#caso-1 ")))
        self.comando(COMANDOS_JID_AUT1, "#caso-21 adiciona na lista: teste 07 transferir")
        self.comando(COMANDOS_JID_AUT1, "#caso-23 adiciona na lista: teste 08 nao_responder")
        self.comando(COMANDOS_JID_AUT1, "#caso-3 adiciona na lista: teste 09 NAO_ASSOCIADO")
        self.comando(COMANDOS_JID_AUT1, "#caso-4 adiciona na lista: teste 10 FALHA_IA")
        self.comando(COMANDOS_JID_AUT1, "#caso-5 adiciona na lista: teste 11 FALHA_IA depois do recibo")
        self.comando(COMANDOS_JID_AUT1, "#caso-6 adiciona na lista: teste 12 status desconhecido")
        self.comando(COMANDOS_JID_CORP1, "#caso-1 adiciona na lista: teste 13", id_="PAR13B-REPETIDA")
        self.comando(COMANDOS_JID_CORP1, "#caso-1 adiciona na lista: teste 13", id_="PAR13B-REPETIDA")
        for n in range(1, 32):      # 30 passam; o 31º responde LIMITE e nenhum chega ao gateway
            self.comando(COMANDOS_JID_CORP2, f"#caso-1 adiciona na lista: lote {n:02d}", esperar=False)
            time.sleep(0.05)
        time.sleep(1.5)
        self.esperar_quieto(quieto=6.0)
        self.pegar("gateway: GET no fim", "GET", "/api/atendimento/integracao", self.token)


def token_mestre(lado) -> str:
    return lado.token


def banco_b(db: Path) -> dict:
    c = sqlite3.connect(db, timeout=15)
    try:
        comandos = []
        for r in c.execute("SELECT wa_msg_id, jid, remetente, origem, tipo, id_pedido, desfecho, erro, http_status, gateway_mensagem_id, "
                           "gateway_status, resposta, aceito_em, retorno_em, concluido_em, criado_em FROM atendimento_comando ORDER BY wa_msg_id"):
            comandos.append([r[0], r[1], r[2], r[3], r[4], "<id>" if r[5] else None, *r[6:12], ts(r[12]), ts(r[13]), ts(r[14]), ts(r[15])])
        pedidos = [[r[0], r[1], r[2], r[3], ts(r[4]), ts(r[5]), r[6], r[7], r[8], r[9], r[10], r[11], r[12]] for r in c.execute(
            "SELECT pedido_id, modo, provedor, transporte, iniciado_em, concluido_em, duracao_ms, http_status, erro, enviadas, gateway_status, "
            "gateway_mensagem_id, descartada_motivo FROM atendimento_pedido ORDER BY id")]
        enviadas = [list(r) for r in c.execute("SELECT numero_id, conversa_id FROM mensagem_enviada ORDER BY numero_id, conversa_id, wa_msg_id")]
        auditoria = [list(r) for r in c.execute("SELECT usuario_id, login, metodo, rota, alvo, status FROM painel_auditoria ORDER BY id")]
        contagens = {t: c.execute(f"SELECT count(*) FROM {t}").fetchone()[0] for t in
                     ("conversa", "mensagem", "atendimento_conversa", "atendimento_evento", "webhook_evento")}
        return {"atendimento_comando": comandos, "mensagem_enviada": enviadas, "painel_auditoria": auditoria,
                "atendimento_pedido (nada gravado pelo testar)": pedidos, "contagens": contagens}
    finally:
        c.close()


def tudo_do_banco_b(db: Path) -> str:
    """O banco inteiro, menos os pedidos do seed (eles trazem a credencial de propósito, para a máscara da rota)."""
    c = sqlite3.connect(db, timeout=15)
    try:
        partes = []
        for (t,) in c.execute("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'").fetchall():
            filtro = " WHERE pedido_id NOT LIKE 'seed-%'" if t == "atendimento_pedido" else ""
            partes.append(repr(c.execute(f'SELECT * FROM "{t}"{filtro}').fetchall()))
        return "\n".join(partes)
    finally:
        c.close()


PREFIXOS_DE_LOG_B = ("Endpoint da empresa", "Gateway da empresa", "Atendimento: comando", "Atendimento: falha", "Atendimento: a resposta do comando",
                     "Comando ignorado", "Mensagem sem key.id no número de comandos", "Número de comandos")


def logs_b(log: Path) -> list:
    achados = []
    for linha in log.read_bytes().decode("utf-8", errors="replace").splitlines():
        m = LINHA_DO_PYTHON.match(linha) or LINHA_DO_JAVA.match(linha)
        if m and m.group(2).startswith(PREFIXOS_DE_LOG_B):
            msg = UUID.sub("<id>", m.group(2))
            msg = re.sub(r"\d+ ms", "N ms", msg)
            msg = re.sub(r"comando \d+", "comando N", msg)       # o id de cada comando depende da ordem das threads
            msg = re.sub(r"retorno descartado \((repetido|pedido_desconhecido)\)", "retorno descartado (repetido ou desconhecido)", msg)
            achados.append([{"WARN": "WARNING"}.get(m.group(1), m.group(1)), msg])
    return sorted(achados)


def empresa_b(falsa) -> list:
    return sorted(recebido_pela_empresa(falsa), key=lambda r: json.dumps(r, ensure_ascii=False, sort_keys=True))


def evolucao_b() -> dict:
    textos = {}
    for p in pn.controle("GET", "pedidos"):
        if p.get("rota") == "sendtext":
            corpo = p.get("corpo") or {}
            textos.setdefault(f"{(p.get('caminho') or '').rsplit('/', 1)[-1]}|{corpo.get('number')}", []).append(corpo.get("text") or "")
    return {k: sorted(v) for k, v in textos.items()}


def sentinelas_do_modo(modo: str) -> list:
    if modo == "sincrono":
        return [empresa_falsa.SENHA, empresa_falsa.AUTH_VALOR]
    if modo == "gateway":
        return [empresa_falsa.CLIENT_SECRET, empresa_falsa.RETORNO_TOKEN, base64.b64encode(empresa_falsa.CHAVE).decode(),
                empresa_falsa.PREFIXO_BEARER, empresa_falsa.CLIENT_ID]
    return []


def rodar_lado_b(lado: str, modo: str, base: Path, jar, token: str, falsa):
    db = base.with_name(f"{base.stem}-{modo}-{lado}.db")
    pn.apagar_banco(db)
    ESTADO["modo"] = modo
    p, _ = pn.subir("python", "ATENDIMENTO", db, jar, db.with_suffix(".migracao.log"), token)
    pn.parar(p)
    for tentativa in range(10):
        time.sleep(1)
        try:
            semear_b(db)
            break
        except sqlite3.OperationalError:
            if tentativa == 9:
                raise
    pn.controle("POST", "reset")
    falsa.zerar()
    falsa.porta_do_lado = PORTA_PYTHON if lado == "python" else PORTA_JAVA
    log = db.with_suffix(".log")
    p, porta = pn.subir(lado, "ATENDIMENTO", db, jar, log, token)
    try:
        l = LadoB(lado, porta, db, falsa)
        l.token = token
        l.sequencia_b(modo)
        time.sleep(1)
        final = {"respostas": l.respostas, "banco": banco_b(db), "empresa": empresa_b(falsa), "evolution": evolucao_b()}
        tudo = {"log": log.read_bytes().decode("utf-8", errors="replace"), "banco": tudo_do_banco_b(db),
                "evolution": texto_do_evolution(), "respostas": json.dumps(l.respostas, ensure_ascii=False)}
    finally:
        pn.parar(p)
    final["logs"] = logs_b(log)
    tudo["log"] = chr(10).join(x for x in tudo["log"].splitlines() if not ACCESS_LOG.match(x))
    final["sentinela"] = {onde: [s for s in sentinelas_do_modo(modo) if s in texto] for onde, texto in tudo.items()}
    return l, final


def comparar_b(modo: str, a: LadoB, fa: dict, b: LadoB, fb: dict) -> int:
    dif = 0
    print(f"=== {modo} ===")
    ra, rb = fa["respostas"], fb["respostas"]
    for x, y in zip(ra, rb):
        dif += mostrar(f"{x[0]} (status {x[1]}/{y[1]})", a.nome, x, b.nome, y)
    if len(ra) != len(rb):
        print(f"  DIFERENTE  número de respostas {len(ra)}/{len(rb)}")
        dif += 1
    for t in fa["banco"]:
        tam = f" ({len(fa['banco'][t])}/{len(fb['banco'][t])} linhas)" if isinstance(fa["banco"][t], list) else ""
        dif += mostrar(f"{t}{tam}", a.nome, fa["banco"][t], b.nome, fb["banco"][t])
    dif += mostrar(f"o que a empresa falsa recebeu ({len(fa['empresa'])}/{len(fb['empresa'])} pedidos)", a.nome, fa["empresa"], b.nome, fb["empresa"])
    dif += mostrar("sendText à Evolution falsa", a.nome, fa["evolution"], b.nome, fb["evolution"])
    dif += mostrar(f"linhas de log de comando/empresa ({len(fa['logs'])}/{len(fb['logs'])})", a.nome, fa["logs"], b.nome, fb["logs"])
    for lado, f in ((a, fa), (b, fb)):
        achou = {onde: v for onde, v in f["sentinela"].items() if v}
        print(f"  {'ok' if not achou else 'DIFERENTE':<10} sentinela fora de respostas, log, banco e Evolution em {lado.nome}: {len(achou)} lugares com ocorrência")
        dif += 1 if achou else 0
        if f["banco"]["atendimento_pedido (nada gravado pelo testar)"].__len__() != 27:
            print(f"  DIFERENTE  {lado.nome}: atendimento_pedido não tem as 27 linhas do seed")
            dif += 1
    if DETALHES:
        print(f"      {a.nome} completo: {json.dumps(fa, ensure_ascii=False)}")
        print(f"      {b.nome} completo: {json.dumps(fb, ensure_ascii=False)}")
    return dif


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--parte", choices=["a", "b"], required=True)
    ap.add_argument("--db")
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true")
    args = ap.parse_args()
    global DETALHES
    DETALHES = args.detalhes
    base = Path(args.db or r"C:\Temp\par13\gw\par.db")
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        padrao = Path(r"C:\Temp\par13\app.jar")
        jar = Path(args.jar) if args.jar else (padrao if padrao.exists() else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None))
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests e copie para C:\\Temp\\par13\\app.jar, ou passe --jar.")
    exigir_o_fuso_da_maquina()
    agora = int(time.time())
    token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")
    ESTADO["tls"] = empresa_falsa.gerar_tls(base.parent / "tls")
    evolution = evolution_falsa.iniciar(PORTA_EVOLUTION)
    falsa = empresa_falsa.EmpresaFalsa(ESTADO["tls"])
    falsa.iniciar()
    atexit.register(evolution.server_close)
    total = 0
    parte_b = args.parte == "b"
    for modo in (("nuvem", "sincrono", "gateway") if parte_b else ("sincrono", "gateway")):
        print(f"=== ATENDIMENTO: {modo} (empresa_falsa.py nas portas {PORTA_V1} e {PORTA_GATEWAY}) ===")
        rodar = rodar_lado_b if parte_b else rodar_lado
        a, fa = rodar("python", modo, base, jar, token, falsa)
        b, fb = rodar("python" if args.so_python else "java", modo, base.with_name(base.stem + "-b.db"), jar, token, falsa)
        b.nome = "python2" if args.so_python else "java"
        total += (comparar_b if parte_b else comparar)(modo, a, fa, b, fb)
    falsa.parar()
    evolution.shutdown()
    evolution.server_close()
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print(f"Portas {FAIXA[0]}-{FAIXA[1]} ainda escutando:", portas_escutando() or "nenhuma")


if __name__ == "__main__":
    main()
