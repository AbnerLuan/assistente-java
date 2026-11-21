"""Paridade Python x Java do ATENDIMENTO, no mesmo SQLite sintético e com as falsas no loopback.

Parte a (spec 12a): o núcleo, sem pedido ao provedor: webhook, estado da conversa, comandos no próprio chat, aviso à equipe e realertas.
Parte b (spec 12b): o pedido ao provedor (IA na nuvem), o agendador, o envio ao cliente, as transferências automáticas e a recuperação
da subida; ver a seção "Parte b" mais abaixo.

Uso: paridade_atendimento.py --parte a [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes]
     paridade_atendimento.py --parte b [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes]
     Sem --db o banco-base é C:/Temp/par12a/par.db (parte a) ou C:/Temp/par12b/par.db (parte b), fora dos repos; sem --jar, o jar é
     C:/Temp/par12a/app.jar (a) ou C:/Temp/par12b/app.jar (b), ou o de target/.

TRAVA ABSOLUTA (nunca a Evolution, a Anthropic nem o endpoint da empresa reais): este script só conversa com falsas em 127.0.0.1
nas portas abaixo e recusa rodar, ANTES de subir qualquer lado, se EVOLUTION_URL ou ANTHROPIC_BASE_URL do ambiente de quem o chama
não forem exatamente os endereços abaixo (variável ausente também recusa), se houver ATENDIMENTO_LLM_* no ambiente (a 12a nunca lê o
endpoint da empresa; o valor nunca é impresso), se houver um .env no diretório de trabalho (o script nunca o lê, nem o dos lados) ou
se o banco for um memoria.db. Nenhum segredo real, nenhum JID real: telefones 55000000000NN e 5542999990NNN.

Portas (faixa 19200-19299 da spec 12a): Evolution falsa 19201, Anthropic falsa 19202 (SENTINELA: nenhum pedido pode chegar a ela),
Python 19210 e Java 19220. Um lado por vez, cada um num banco novo do mesmo seed; no fim nada fica escutando nelas.

Ambiente dos lados: PERFIL=ATENDIMENTO, fuso America/Sao_Paulo, segredos sintéticos, ATENDIMENTO_PROVEDOR=nuvem com
ANTHROPIC_API_KEY sintética (para o responder_em ser gravado) e agrupamento_s=3600/carencia_s=7200 em todos os números (nada vence
durante a corrida: o agendador do Python, que é da 12b, fica ocioso). O fuso vem da máquina (America/Sao_Paulo, conferido antes de
subir): a variável TZ=America/Sao_Paulo NÃO é passada porque o runtime do Windows a lê como UTC e o Python ficaria 3 h adiante do Java
(que usa -Duser.timezone).

Seed (depois da migração do Python, com o servidor parado): um número por modo (ia_primeiro, humano_primeiro, so_fora_do_horario
dentro e fora do horário, sombra e desligado), todos com telefone gravado; grupo interno e alerta de 10 min no número principal da
corrida; bloqueios; uma conversa em humano há 31 min (volta à IA por tempo), uma aguardando há 9 min e 30 s (o realerta sai na
segunda passada do laço, 60 s depois da subida, nos dois lados) e uma conversa antiga com destino AGENTE; e meta.atendimento_vivo_em
com a hora da subida, para o Python não aplicar a retomada da queda (que é da 12b).

Parte b: ATENDIMENTO_PROVEDOR=nuvem, ANTHROPIC_API_KEY sintética, ANTHROPIC_BASE_URL na Anthropic falsa (19202) e sem ATENDIMENTO_LLM_URL (não
há empresa); no Java, assistente.atendimento.tarefas-de-fundo=true; agrupamento_s=1 e carencia_s=3. A Anthropic falsa responde por roteiro,
escolhido por um marcador #caso-N no texto do cliente, igual nos dois lados: responder com 1 e com 3 mensagens, transferir com e sem
mensagem_cliente, nao_responder, fora do contrato (duas vezes dá erro_ia), 500 com x-should-retry: false e max_tokens. Seed: um número por
modo (sombra, ia_primeiro, humano_primeiro, so_fora_do_horario fora do horário), um com max_respostas_hora=1, um com limite_diario_usd já
gasto, uma conversa com 12 respostas da IA seguidas e uma conversa @lid sem telefone; para a recuperação, com meta.atendimento_vivo_em de 1
min atrás: um pedido real aberto há 5 min, um aberto há 20 min, um enviando, uma resposta sem envio há 3 min e uma conversa com a marca
enviando:muitos_turnos (um pedido interrompido, refeito ou não, depende da idade). Sequência: a subida (recuperação e aviso), os webhooks dos
casos, a espera até as falsas ficarem 15 s sem pedido e o desligamento. Compara: os pedidos à Anthropic falsa (corpo JSON inteiro, com
enviado_em e enviada_em sem hora), a sequência de sendPresence e sendText por instância e jid, as tabelas atendimento_pedido (pedido_id,
horários e duracao_ms normalizados), mensagem, atendimento_conversa, atendimento_evento, mensagem_enviada e uso (custo_usd como vem) e os
WARNING e ERROR do módulo, por texto, sem horário.

Compara (parte a): por caso, o status e o corpo da resposta do webhook e as tabelas conversa, mensagem, atendimento_conversa,
atendimento_evento, atendimento_config, bloqueio_contato e mensagem_enviada (horários só como presentes ou ausentes; o responder_em
vira a diferença em segundos para o ultimo_cliente_em, em múltiplos de 10 s; o carimbo de hora do texto e o "há N min" do realerta são normalizados);
no fim, os sendText à Evolution falsa (jid e texto, em ordem por jid) e os logs relevantes (INFO, WARNING e ERROR com o prefixo do
módulo), e que a Anthropic falsa não recebeu nenhum pedido. Imprime TOTAL DIFERENÇAS: N.
"""
import os
import sys
from pathlib import Path

PARTES_VALIDAS = ("a", "b")
PORTA_EVOLUTION, PORTA_ANTHROPIC, PORTA_PYTHON, PORTA_JAVA = 19201, 19202, 19210, 19220
FAIXA = (19200, 19299)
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
            motivos.append(f"{variavel} está no ambiente: não há empresa nesta paridade (a 12a e a 12b nunca leem o endpoint dela) e ela não roda com a variável")
    if (Path.cwd() / ".env").exists():
        motivos.append("há um .env no diretório de trabalho: o script nunca o lê, mas recusa rodar ao lado dele")
    bancos = [os.environ.get("MEMORIA_DB", "")]
    if "--db" in argv and argv.index("--db") + 1 < len(argv):
        bancos.append(argv[argv.index("--db") + 1])
    for banco in bancos:
        if banco and Path(banco).name.lower().startswith("memoria.db"):
            motivos.append("o banco não pode ser memoria.db (use um arquivo novo fora dos dois repos)")
    return motivos


if "--parte" not in sys.argv or sys.argv[sys.argv.index("--parte") + 1:][:1] not in [[p] for p in PARTES_VALIDAS]:
    sys.exit("Uso: paridade_atendimento.py --parte a|b [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes]")
PARTE = sys.argv[sys.argv.index("--parte") + 1]
_motivos = _recusas(sys.argv)
if _motivos:
    print("Recusado: " + "; ".join(_motivos) + ". Nenhum lado foi subido e nada saiu para a rede.")
    sys.exit(2)

import argparse, atexit, base64, hashlib, hmac, json, re, socket, sqlite3, subprocess, time
from datetime import datetime, timedelta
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

pn.PORTA_FALSA, pn.PORTA_PYTHON, pn.PORTA_JAVA = PORTA_EVOLUTION, PORTA_PYTHON, PORTA_JAVA
CHAVE_ANTHROPIC = "sk-sintetica-paridade-12a"
DETALHES = False
ESPERA_DO_CASO = 0.9

# --- JIDs sintéticos ---
OWN = "5500000000011@s.whatsapp.net"            # o próprio chat do número atend-ia
GRUPO_INTERNO = "120363000000000071@g.us"
GRUPO_DE_CLIENTES = "120363000000000072@g.us"
J_NOVO, J_IMAGEM, J_MIDIAS, J_AUDIO, J_DO_ATENDENTE, J_VAZIO = (f"5542999990{n:03d}@s.whatsapp.net" for n in (120, 121, 122, 123, 124, 125))
J_TIMEOUT = "5542999990110@s.whatsapp.net"      # humano há 31 min
J_CMD = "5542999990111@s.whatsapp.net"          # humano, alvo de #ia e #silenciar
J_NONO = "554299990112@s.whatsapp.net"          # humano, jid sem o nono dígito
J_BLOQUEADO = "5542999990113@s.whatsapp.net"    # silenciada com bloqueio
J_AGUARDANDO = "5542999990114@s.whatsapp.net"   # aguardando um atendente há 9 min e 30 s
J_AGENTE = "5542999990115@s.whatsapp.net"       # conversa antiga com destino AGENTE
J_NAO_AUTORIZADA = "5542999990116@s.whatsapp.net"
J_BLOQUEIO_NOVO = "5542999990117@s.whatsapp.net"  # bloqueado antes de existir conversa
J_MODOS = "5542999990130@s.whatsapp.net"
J_IA = "5542999990131@s.whatsapp.net"
J_SEM_CONVERSA_TEL = "5542000000000"
TELEFONE_DO_OUTRO_NUMERO = "5500000000012"

NUMEROS = [  # instância, apelido, telefone, modo, horário
    ("atend-ia", "Vendas", "5500000000011", "ia_primeiro", None),
    ("atend-hum", "Suporte", "5500000000012", "humano_primeiro", None),
    ("atend-fora", "Plantão dentro", "5500000000013", "so_fora_do_horario", "dentro"),
    ("atend-fora2", "Plantão fora", "5500000000014", "so_fora_do_horario", "{}"),
    ("atend-sombra", "Sombra", "5500000000015", "sombra", None),
    ("atend-desl", "Desligado", "5500000000016", "desligado", None),
]
DIAS = ("seg", "ter", "qua", "qui", "sex", "sab", "dom")


def token_de(instancia: str) -> str:
    d = hmac.new(pn.WEBHOOK_SECRET.encode(), instancia.encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(d).rstrip(b"=").decode()


# --- ambiente dos lados: o dos scripts anteriores + o ATENDIMENTO com provedor nuvem (sem nenhum ATENDIMENTO_LLM_*) ---

_ambiente_base = pn.ambiente


def ambiente(perfil: str, db: Path) -> dict:
    env = _ambiente_base(perfil, db)
    assert env["EVOLUTION_URL"] == ENDERECOS["EVOLUTION_URL"], "a paridade só fala com a Evolution falsa"
    env.update({"ANTHROPIC_BASE_URL": ENDERECOS["ANTHROPIC_BASE_URL"], "ANTHROPIC_API_KEY": CHAVE_ANTHROPIC,
                "ATENDIMENTO_PROVEDOR": "nuvem",
                "JAVA_TOOL_OPTIONS": "-Duser.timezone=America/Sao_Paulo -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 "
                                     "-Dstderr.encoding=UTF-8"})
    assert not any(k.upper().startswith("ATENDIMENTO_LLM_") for k in env)
    return env


pn.ambiente = ambiente


# --- seed ---

def iso(momento: datetime) -> str:
    return momento.strftime("%Y-%m-%dT%H:%M:%S")


def semear(db: Path):
    """Números, config, conversas, bloqueios e o batimento, com o servidor parado."""
    pn.semear(db)  # os agentes 101 e 102 (o destino da conversa antiga)
    agora = datetime.now().replace(microsecond=0)
    horario_dentro = json.dumps({d: [["00:00", "23:59"]] for d in DIAS})
    c = sqlite3.connect(db, timeout=15)
    try:
        for instancia, apelido, telefone, modo, horario in NUMEROS:
            c.execute("INSERT INTO numero (instancia, apelido, ativo, telefone, criado_em) VALUES (?,?,1,?,?)",
                      (instancia, apelido, telefone, iso(agora)))
        ids = {r[0]: r[1] for r in c.execute("SELECT instancia, id FROM numero")}
        for instancia, apelido, telefone, modo, horario in NUMEROS:
            horario_json = horario_dentro if horario == "dentro" else (horario or "{}")
            c.execute("INSERT INTO atendimento_config (numero_id, modo, agrupamento_s, carencia_s, retorno_ia_min, horario_json, fuso, "
                      "grupo_interno_jid, alerta_sem_resposta_min, mensagem_transferencia, atualizado_em) "
                      "VALUES (?,?,3600,7200,30,?,'America/Sao_Paulo',?,10,'Vou verificar os detalhes com atenção e já te retorno.',?)",
                      (ids[instancia], modo, horario_json, GRUPO_INTERNO if instancia == "atend-ia" else None, iso(agora)))
        ia = ids["atend-ia"]

        def conversa(jid, apelido, estado, destino=("MODULO", None, "atendimento"), autorizada=1, **linha):
            c.execute("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, "
                      "limite_diario_usd, criada_em) VALUES (?,?,?,'individual',?,?,?,?,1.0,?)",
                      (ia, jid, apelido, *destino, autorizada, iso(agora - timedelta(hours=3))))
            cid = c.execute("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?", (ia, jid)).fetchone()[0]
            if destino[0] == "MODULO":
                colunas = ["conversa_id", "estado", "atualizado_em", *linha]
                valores = [cid, estado, iso(agora), *linha.values()]
                c.execute(f"INSERT INTO atendimento_conversa ({', '.join(colunas)}) VALUES ({', '.join('?' * len(colunas))})", valores)
            return cid

        conversa(J_TIMEOUT, "Humano há 31 min", "humano", ultimo_humano_em=iso(agora - timedelta(minutes=31)))
        conversa(J_CMD, "Cliente Comando", "humano", ultimo_humano_em=iso(agora - timedelta(minutes=2)))
        conversa(J_NONO, "Joana", "humano", ultimo_humano_em=iso(agora - timedelta(minutes=2)))
        cb = conversa(J_BLOQUEADO, "Bloqueada", "silenciada")
        c.execute("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?,?,?,?)", (ia, J_BLOQUEADO, "pediu", iso(agora)))
        c.execute("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?,?,NULL,?)", (ia, J_BLOQUEIO_NOVO, iso(agora)))
        desde = iso(agora - timedelta(minutes=9, seconds=30))
        ca = conversa(J_AGUARDANDO, "Aguardando", "humano", aguardando_humano_desde=desde, motivo_transferencia="cliente quer cancelar",
                      alertas_enviados=0, ultimo_cliente_em=desde)
        c.execute("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em) VALUES (?,?,'user',?,?,?,?)",
                  (ca, J_AGUARDANDO, J_AGUARDANDO, "Aguardando", "[segunda-feira, 12/10/2026 10:00] quero cancelar meu pedido", desde))
        c.execute("INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) "
                  "VALUES (?,'estado_alterado','ia','humano','ia','{\"motivo\": \"cliente quer cancelar\"}',?)", (ca, desde))
        conversa(J_AGENTE, "Antiga do agente", None, destino=("AGENTE", 101, None))
        conversa(J_NAO_AUTORIZADA, "Pendente antiga", "ia", autorizada=0)
        # o eco registrado: o key.id que o bot enviou ao cliente J_NOVO (conversa ainda sem existir: conversa_id nulo)
        c.execute("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?,?,NULL,?)",
                  (ia, "ECO-SEED-1", iso(agora)))
        c.execute("INSERT INTO meta (chave, valor) VALUES ('atendimento_vivo_em', ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor",
                  (iso(agora),))
        c.commit()
    finally:
        c.close()


# --- webhooks ---

def mensagem(instancia, jid, id_, de_mim=False, texto="oi", tipo="conversation", push="Cliente Sintético", message=None, participant=None):
    key = {"remoteJid": jid, "fromMe": de_mim}
    if id_ is not None:
        key["id"] = id_
    if participant:
        key["participant"] = participant
    corpo = message if message is not None else {"conversation": texto}
    return {"event": "messages.upsert", "instance": instancia,
            "data": {"key": key, "pushName": push, "message": corpo, "messageType": tipo, "messageTimestamp": 1700000000}}


def estendida(instancia, jid, id_, texto, **kw):
    return mensagem(instancia, jid, id_, message={"extendedTextMessage": {"text": texto}}, tipo="extendedTextMessage", **kw)


def midia(instancia, jid, id_, tipo, corpo, **kw):
    return mensagem(instancia, jid, id_, message={tipo: corpo}, tipo=tipo, **kw)


CARIMBO = re.compile(r"\[(?:segunda|terça|quarta|quinta|sexta)-feira, \d\d/\d\d/\d{4} \d\d:\d\d\]|\[(?:sábado|domingo), \d\d/\d\d/\d{4} \d\d:\d\d\]")
HA_MIN = re.compile(r"há \d+ min")
ESPERA_MIN = re.compile(r'"espera_min": \d+')


def ts(valor):
    return None if valor is None else "<ts>"


class Lado:
    def __init__(self, nome: str, porta: int, db: Path):
        self.nome, self.porta, self.db = nome, porta, db
        self.casos: list[dict] = []
        self.seq = 0

    def id(self) -> str:
        self.seq += 1
        return f"PAR{self.seq:03d}"

    def banco(self) -> dict:
        """As tabelas, sem horário e sem o que o realerta (assíncrono) muda no meio da sequência."""
        c = sqlite3.connect(self.db, timeout=15)
        try:
            q = lambda sql, *p: [list(r) for r in c.execute(sql, p)]
            por_jid = "(SELECT jid FROM conversa WHERE id = {})"
            conversa = [[r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8], r[9], r[10], ts(r[11]), ts(r[12])] for r in c.execute(
                "SELECT id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, responder_sempre, "
                "limite_diario_usd, criada_em, ultima_mensagem_em FROM conversa ORDER BY id")]
            mensagens = [[r[0], r[1], r[2], r[3], r[4], CARIMBO.sub("[<carimbo>]", r[5] or ""), ts(r[6]), r[7]] for r in c.execute(
                "SELECT conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em, wa_msg_id FROM mensagem ORDER BY id")]
            estado = []
            for r in c.execute("SELECT conversa_id, estado, ultimo_cliente_em, ultimo_humano_em, ultima_ia_em, responder_em, "
                               "geracao_iniciada_em, aguardando_humano_desde, alertas_enviados, motivo_transferencia, atualizado_em "
                               "FROM atendimento_conversa ORDER BY conversa_id"):
                if r[5] is not None and r[2] is not None:
                    # em múltiplos de 10 s: entre gravar a mensagem e agendar, ou entre duas mensagens seguidas (a carência do
                    # humano_primeiro não é renovada), o relógio de cada lado pode virar o segundo em pontos diferentes
                    responder = round((datetime.fromisoformat(r[5]) - datetime.fromisoformat(r[2])).total_seconds() / 10) * 10
                else:
                    responder = ts(r[5])
                estado.append([r[0], r[1], ts(r[2]), ts(r[3]), ts(r[4]), responder, ts(r[6]), ts(r[7]), r[8], r[9], ts(r[10])])
            eventos = [[r[0], r[1], r[2], r[3], r[4], ESPERA_MIN.sub('"espera_min": N', r[5] or ""), ts(r[6])] for r in c.execute(
                "SELECT conversa_id, tipo, de, para, origem, dados_json, criado_em FROM atendimento_evento ORDER BY id")]
            config = [[r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8], r[9], r[10], r[11], r[12], r[13], ts(r[14]), r[15], r[16],
                       r[17], r[18], r[19]] for r in c.execute("SELECT * FROM atendimento_config ORDER BY numero_id")]
            bloqueios = q("SELECT numero_id, jid, motivo FROM bloqueio_contato ORDER BY numero_id, jid")
            enviadas = q("SELECT numero_id, conversa_id, substr(wa_msg_id, 1, 3) FROM mensagem_enviada WHERE wa_msg_id <> 'ECO-SEED-1' "
                         "ORDER BY numero_id, conversa_id, wa_msg_id")
            return {"conversa": conversa, "mensagem": mensagens, "atendimento_conversa": estado, "atendimento_evento": eventos,
                    "atendimento_config": config, "bloqueio_contato": bloqueios, "mensagem_enviada": enviadas}
        finally:
            c.close()

    def snapshot_do_caso(self) -> dict:
        """O banco sem a conversa que aguarda o realerta (muda sozinha, 60 s depois da subida) e sem os envios (assíncronos)."""
        b = self.banco()
        ag = {r[0] for r in b["conversa"] if r[2] == J_AGUARDANDO}
        saida = dict(b)
        saida["atendimento_conversa"] = [r for r in b["atendimento_conversa"] if r[0] not in ag]
        saida["atendimento_evento"] = [r for r in b["atendimento_evento"] if r[0] not in ag]
        saida["conversa"] = [r for r in b["conversa"] if r[0] not in ag]
        saida["mensagem"] = [r for r in b["mensagem"] if r[0] not in ag]
        saida.pop("mensagem_enviada")
        return saida

    def hook(self, nome: str, corpo: dict, espera: float = ESPERA_DO_CASO, instancia: str | None = None):
        inst = instancia or corpo["instance"]
        caminho = f"/webhook/evolution/{quote(inst, safe='')}/{quote(token_de(inst), safe='')}"
        st, resp = pn.pedir(self.porta, "POST", caminho, corpo)
        time.sleep(espera)
        self.casos.append({"nome": nome, "status": st, "corpo": resp, "banco": self.snapshot_do_caso()})

    def sequencia(self):
        ia, hum, fora, fora2, sombra, desl = (f"atend-{n}" for n in ("ia", "hum", "fora", "fora2", "sombra", "desl"))
        i, h = self.id, self.hook
        # cliente novo
        h("cliente novo: texto", mensagem(ia, J_NOVO, i(), texto="Olá, quero um orçamento", push="Maria Cliente"))
        h("mesmo cliente: extendedTextMessage", estendida(ia, J_NOVO, i(), "segunda mensagem", push="Maria Cliente"))
        h("imagem com legenda", midia(ia, J_IMAGEM, i(), "imageMessage", {"mimetype": "image/png", "caption": "foto do produto"}))
        h("imagem sem legenda", midia(ia, J_IMAGEM, i(), "imageMessage", {}))
        h("vídeo com legenda", midia(ia, J_MIDIAS, i(), "videoMessage", {"caption": "vídeo 🎬"}))
        h("documento com legenda", midia(ia, J_MIDIAS, i(), "documentWithCaptionMessage",
                                         {"message": {"documentMessage": {"caption": "segue o PDF"}}}))
        h("figurinha", midia(ia, J_MIDIAS, i(), "stickerMessage", {}))
        h("localização", midia(ia, J_MIDIAS, i(), "locationMessage", {}))
        h("contato", midia(ia, J_MIDIAS, i(), "contactMessage", {}))
        h("áudio de 300 s (sem transcrição)", midia(ia, J_AUDIO, i(), "audioMessage", {"seconds": 300}))
        h("áudio sem duração (sem transcrição)", midia(ia, J_AUDIO, i(), "audioMessage", {}))
        h("texto digitado que imita marcador", mensagem(ia, J_AUDIO, i(), texto="[imagem] x"))
        h("texto vazio não cria conversa", mensagem(ia, J_VAZIO, i(), texto="   "))
        # atendente
        h("atendente inicia o contato", mensagem(ia, J_DO_ATENDENTE, i(), de_mim=True, texto="Olá, aqui é da loja", push="Zé"))
        h("cliente responde ao atendente (apelido preenchido)", mensagem(ia, J_DO_ATENDENTE, i(), texto="oi!", push="Ana"))
        h("atendente escreve (ia vira humano)", mensagem(ia, J_NOVO, i(), de_mim=True, texto="  Bom dia! Como posso ajudar?  "))
        h("segunda do atendente (sem outro evento)", mensagem(ia, J_NOVO, i(), de_mim=True, texto="posso sim"))
        h("atendente com mídia", midia(ia, J_NOVO, i(), "videoMessage", {"caption": "veja"}, de_mim=True))
        h("eco registrado em mensagem_enviada", mensagem(ia, J_NOVO, "ECO-SEED-1", de_mim=True, texto="resposta do bot"))
        h("fromMe sem key.id", mensagem(ia, J_NOVO, None, de_mim=True, texto="sem id"))
        h("mensagem repetida (dedupe)", mensagem(ia, J_NOVO, "REPETIDA", texto="uma vez só"))
        h("mensagem repetida de novo", mensagem(ia, J_NOVO, "REPETIDA", texto="uma vez só"))
        h("grupo de clientes", mensagem(ia, GRUPO_DE_CLIENTES, i(), texto="oi grupo", participant=J_NOVO))
        h("grupo fromMe", mensagem(ia, GRUPO_INTERNO, i(), de_mim=True, texto="atendente no grupo"))
        h("reactionMessage", midia(ia, J_NOVO, i(), "reactionMessage", {"text": "👍"}))
        h("protocolMessage do atendente", midia(ia, J_NOVO, i(), "protocolMessage", {}, de_mim=True))
        h("tipo ausente", {"event": "messages.upsert", "instance": ia,
                           "data": {"key": {"remoteJid": J_NOVO, "fromMe": False, "id": i()}, "message": {"conversation": "oi"}}})
        h("outro número do bot (telefone dele)", mensagem(ia, TELEFONE_DO_OUTRO_NUMERO + "@s.whatsapp.net", i(), texto="oi do outro"))
        # comandos no próprio chat
        h("#ia <telefone>", mensagem(ia, OWN, i(), de_mim=True, texto="#ia 5542999990111"))
        h("#silenciar <telefone>", mensagem(ia, OWN, i(), de_mim=True, texto="#silenciar +55 (42) 99999-0111"))
        h("#ia de novo (silenciada para ia)", mensagem(ia, OWN, i(), de_mim=True, texto="#IA 55 42 9 9999 0111"))
        h("#xyz (ajuda)", mensagem(ia, OWN, i(), de_mim=True, texto="#xyz"))
        h("#ia 123 (telefone inválido)", mensagem(ia, OWN, i(), de_mim=True, texto="#ia 123"))
        h("#ia sem telefone", mensagem(ia, OWN, i(), de_mim=True, texto="#ia"))
        h("#ia de telefone sem conversa", mensagem(ia, OWN, i(), de_mim=True, texto=f"#ia {J_SEM_CONVERSA_TEL}"))
        h("#ia de contato bloqueado", mensagem(ia, OWN, i(), de_mim=True, texto="#ia 5542999990113"))
        h("#silenciar de contato bloqueado", mensagem(ia, OWN, i(), de_mim=True, texto="#silenciar 5542999990113"))
        h("#ia com o nono dígito (jid sem o nono)", mensagem(ia, OWN, i(), de_mim=True, texto="#ia (42) 99999-0112"))
        h("comando por extendedTextMessage", estendida(ia, OWN, i(), "#silenciar 5542999990112", de_mim=True))
        h("nota sem #", mensagem(ia, OWN, i(), de_mim=True, texto="nota pra mim"))
        h("comando repetido (dedupe)", mensagem(ia, OWN, "CMD-REP", de_mim=True, texto="#ia 5542999990111"))
        h("comando repetido de novo", mensagem(ia, OWN, "CMD-REP", de_mim=True, texto="#ia 5542999990111"))
        h("mensagem do cliente no próprio chat (não é comando)", mensagem(ia, OWN, i(), texto="#ia 5542999990111"))
        # volta à IA por tempo e bloqueios
        h("humano há 31 min: o cliente escreve e volta à IA", mensagem(ia, J_TIMEOUT, i(), texto="oi, alguém aí?"))
        h("cliente bloqueado sem conversa nasce silenciada", mensagem(ia, J_BLOQUEIO_NOVO, i(), texto="oi sou eu", push="Colega"))
        h("atendente fala com o bloqueado (continua silenciada)", mensagem(ia, J_BLOQUEIO_NOVO, i(), de_mim=True, texto="fala!"))
        h("conversa bloqueada: o cliente escreve", mensagem(ia, J_BLOQUEADO, i(), texto="oi"))
        # conversas que não são do módulo
        h("conversa antiga com destino AGENTE", mensagem(ia, J_AGENTE, i(), texto="oi agente"))
        h("conversa antiga com destino AGENTE (atendente)", mensagem(ia, J_AGENTE, i(), de_mim=True, texto="eu"))
        h("conversa não autorizada", mensagem(ia, J_NAO_AUTORIZADA, i(), texto="oi pendente"))
        # quando pedir, por modo (responder_em)
        h("ia_primeiro: agrupamento", mensagem(ia, J_IA, i(), texto="primeira"))
        h("ia_primeiro: a segunda empurra", mensagem(ia, J_IA, i(), texto="segunda"))
        h("humano_primeiro: carência", mensagem(hum, J_MODOS, i(), texto="primeira"))
        h("humano_primeiro: a segunda dá o max", mensagem(hum, J_MODOS, i(), texto="segunda"))
        h("so_fora_do_horario dentro: nada", mensagem(fora, J_MODOS, i(), texto="dentro"))
        h("so_fora_do_horario fora: agrupamento", mensagem(fora2, J_MODOS, i(), texto="fora"))
        h("sombra: agrupamento", mensagem(sombra, J_MODOS, i(), texto="sombra"))
        h("desligado: nada", mensagem(desl, J_MODOS, i(), texto="desligado"))
        h("sombra: atendente escreve (sem pedido)", mensagem(sombra, J_MODOS, i(), de_mim=True, texto="resposta humana"))
        h("o mesmo jid em outro número é outra conversa", mensagem(desl, J_NOVO, i(), texto="oi no desligado"))

    def esperar_o_realerta(self, subiu_em: float, limite: float = 150.0):
        """O realerta sai na segunda passada do laço (60 s depois da subida) e a terceira (120 s) não pode repetir: espera 70 s da
        subida e, se ainda não saiu, até o limite; depois deixa o sistema quieto por 5 s."""
        while time.time() - subiu_em < 70:
            time.sleep(1)
        fim = time.time() + (limite - (time.time() - subiu_em))
        while time.time() < fim and not self.realertou():
            time.sleep(1)
        time.sleep(5)

    def realertou(self) -> bool:
        c = sqlite3.connect(self.db, timeout=15)
        try:
            return c.execute("SELECT count(*) FROM atendimento_evento WHERE tipo = 'aviso_equipe'").fetchone()[0] > 0
        finally:
            c.close()


# --- o que cada lado deixou ---

def envios_da_falsa() -> list:
    saida = []
    for p in pn.controle("GET", "pedidos"):
        if p.get("rota") == "sendtext":
            corpo = p.get("corpo") or {}
            saida.append([p["caminho"].rsplit("/", 1)[-1], corpo.get("number"), HA_MIN.sub("há N min", corpo.get("text") or "")])
    # em ordem por instância e jid; dentro do mesmo jid, a ordem de chegada
    return sorted(saida, key=lambda x: (x[0], x[1]))


PREFIXOS_DO_LOG = ("Atendimento:", "fromMe ", "Ignorada:", "Conversa ", "Eco ", "Mensagem ", "Falha ao")
LINHA_DO_PYTHON = re.compile(r"^(INFO|WARNING|ERROR):[^:]+:(.*)$")
LINHA_DO_JAVA = re.compile(r"^\S+\s+(INFO|WARN|ERROR)\s+\d+ --- \[.*?\]\s+\S+\s*: (.*)$")


def logs_do_modulo(log: Path) -> list:
    """INFO, WARNING e ERROR com o prefixo do módulo (o log do Python é ``NIVEL:<logger>:<msg>``; o do Java, o do Spring). O que é só
    do ciclo de vida do processo (subida, batimento) fica de fora."""
    achados = []
    for linha in log.read_bytes().decode("utf-8", errors="replace").splitlines():
        m = LINHA_DO_PYTHON.match(linha) or LINHA_DO_JAVA.match(linha)
        if m and m.group(2).startswith(PREFIXOS_DO_LOG):
            nivel = {"WARN": "WARNING"}.get(m.group(1), m.group(1))
            achados.append([nivel, HA_MIN.sub("há N min", m.group(2))])
    return sorted(achados)


def rodar_lado(lado: str, base: Path, jar, token: str):
    db = base.with_name(f"{base.stem}-{lado}.db")
    pn.apagar_banco(db)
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
    pn.pedir(PORTA_ANTHROPIC, "POST", "/_controle/reset")
    log = db.with_suffix(".log")
    p, porta = pn.subir(lado, "ATENDIMENTO", db, jar, log, token)
    subiu_em = time.time()
    try:
        # o que a subida fez na Evolution (sincronização dos webhooks) não entra na comparação dos envios
        pn.controle("POST", "reset")
        l = Lado(lado, porta, db)
        l.sequencia()
        l.esperar_o_realerta(subiu_em)
        final = {"banco": l.banco(), "envios": envios_da_falsa(), "anthropic": len(pn.pedir(PORTA_ANTHROPIC, "GET", "/_controle/pedidos")[1])}
    finally:
        pn.parar(p)
    final["logs"] = logs_do_modulo(log)
    return l, final


def comparar(a: Lado, fa: dict, b: Lado, fb: dict) -> int:
    dif = 0
    if [x["nome"] for x in a.casos] != [x["nome"] for x in b.casos]:
        print("DIFERENTE: as sequências não têm os mesmos casos")
        return 1
    for x, y in zip(a.casos, b.casos):
        partes = [k for k in ("status", "corpo", "banco") if x[k] != y[k]]
        print(f"  {'ok' if not partes else 'DIFERENTE(' + ','.join(partes) + ')':<22} {x['status']:>3} {x['nome']}")
        for k in partes:
            dif += 1
            if k == "banco":
                for t in x["banco"]:
                    if x["banco"][t] != y["banco"][t]:
                        so_a = [r for r in x["banco"][t] if r not in y["banco"][t]]
                        so_b = [r for r in y["banco"][t] if r not in x["banco"][t]]
                        print(f"      {t}: só no {a.nome}: {json.dumps(so_a, ensure_ascii=False)[:700]}")
                        print(f"      {t}: só no {b.nome}: {json.dumps(so_b, ensure_ascii=False)[:700]}")
            else:
                print(f"      {a.nome}.{k}: {json.dumps(x[k], ensure_ascii=False)[:300]}")
                print(f"      {b.nome}.{k}: {json.dumps(y[k], ensure_ascii=False)[:300]}")
    print("=== no fim da corrida ===")
    for t in fa["banco"]:
        igual = fa["banco"][t] == fb["banco"][t]
        print(f"  {'ok' if igual else 'DIFERENTE':<10} final.{t} ({len(fa['banco'][t])}/{len(fb['banco'][t])} linhas)")
        if not igual:
            dif += 1
            print(f"      só no {a.nome}: {json.dumps([r for r in fa['banco'][t] if r not in fb['banco'][t]], ensure_ascii=False)[:1200]}")
            print(f"      só no {b.nome}: {json.dumps([r for r in fb['banco'][t] if r not in fa['banco'][t]], ensure_ascii=False)[:1200]}")
    for k in ("envios", "logs"):
        igual = fa[k] == fb[k]
        print(f"  {'ok' if igual else 'DIFERENTE':<10} final.{k} ({len(fa[k])}/{len(fb[k])})")
        if not igual:
            dif += 1
            print(f"      só no {a.nome}: {json.dumps([r for r in fa[k] if r not in fb[k]], ensure_ascii=False)[:1500]}")
            print(f"      só no {b.nome}: {json.dumps([r for r in fb[k] if r not in fa[k]], ensure_ascii=False)[:1500]}")
            if DETALHES:
                print(f"      {a.nome} completo: {json.dumps(fa[k], ensure_ascii=False)}")
                print(f"      {b.nome} completo: {json.dumps(fb[k], ensure_ascii=False)}")
    for lado, f in ((a, fa), (b, fb)):
        if f["anthropic"]:
            dif += 1
            print(f"  DIFERENTE: a Anthropic falsa recebeu {f['anthropic']} pedido(s) do lado {lado.nome} (a 12a nunca pede nada a ela)")
        else:
            print(f"  ok         {lado.nome}: zero pedidos à Anthropic falsa")
    return dif


# =====================================================================================================================
# PARTE B (spec 12b): o pedido ao provedor, a IA na nuvem e o agendador. ATENDIMENTO_PROVEDOR=nuvem, a Anthropic falsa responde por
# roteiro (marcador #caso-N no texto do cliente) e os dois lados fazem a recuperação da subida, o ciclo do agendador e o envio.
# =====================================================================================================================

import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

CHAVE_ANTHROPIC_B = "sk-sintetica-paridade-12b"
TAREFAS_DE_FUNDO = "assistente.atendimento.tarefas-de-fundo"   # no Java, ligada por ASSISTENTE_ATENDIMENTO_TAREFAS_DE_FUNDO=true
MARCADOR_B = re.compile(r"#caso-(\d+)")
USO_B = {"input_tokens": 1000, "cache_read_input_tokens": 0, "cache_creation_input_tokens": 0, "output_tokens": 100}
QUIETO_S = 15          # a falsa fica este tempo sem pedido: nada mais vai acontecer
NOMES_B = ("som", "ia", "hum", "fora", "lim", "custo")
NUMEROS_B = [  # instância, apelido, telefone, modo, extras de atendimento_config
    ("atend-som", "Sombra", "5500000000031", "sombra", {}),
    ("atend-ia", "Vendas", "5500000000032", "ia_primeiro", {}),
    ("atend-hum", "Suporte", "5500000000033", "humano_primeiro", {}),
    ("atend-fora", "Plantão", "5500000000034", "so_fora_do_horario", {}),
    ("atend-lim", "Limite", "5500000000035", "ia_primeiro", {"max_respostas_hora": 1}),
    ("atend-custo", "Custo", "5500000000036", "ia_primeiro", {}),
]
INSTRUCOES_B = "Seja cordial e objetivo (instruções sintéticas da paridade)."
BASE_B = "Abrimos de segunda a sexta, das 8h às 18h. O prazo de entrega é de 3 dias úteis (base sintética da paridade)."
JID_LID = "123456789012345@lid"
FALSA_B = {"estado": None}


def _jid_b(n: int) -> str:
    return f"5542999991{n:03d}@s.whatsapp.net"


# um JID por conversa do roteiro
J = {nome: _jid_b(i) for i, nome in enumerate((
    "som1", "som5", "som7", "som8", "ia1", "ia2", "ia3", "ia4", "ia5", "ia6", "ia7", "ia8", "hum1", "fora1",
    "lim1", "lim2", "lim3", "custo1", "turnos", "r1", "r2", "r3", "r4", "r5"), start=1)}


def _resposta_b(caso: str, vez: int):
    """O roteiro: (status, corpo da API, cabeçalhos extras). Mesmo nos dois lados, por marcador no texto do cliente."""
    def decidir(entrada, stop="tool_use"):
        return 200, {"stop_reason": stop, "content": [{"type": "tool_use", "id": "toolu_12b", "name": "decidir", "input": entrada}]}, {}
    if caso == "1":
        return decidir({"acao": "responder", "mensagens": ["Olá! Abrimos de segunda a sexta, das 8h às 18h."]})
    if caso == "2":
        return decidir({"acao": "responder", "mensagens": ["Primeira mensagem.", "Segunda mensagem, com *negrito*.", "Terceira: até logo!"]})
    if caso == "3":
        return decidir({"acao": "transferir", "motivo": "o cliente pediu um humano", "mensagem_cliente": "Vou verificar com a equipe e já te retorno."})
    if caso == "4":
        return decidir({"acao": "transferir", "motivo": "dado de pedido: fora da base"})
    if caso == "5":
        return decidir({"acao": "nao_responder", "motivo": "só um agradecimento"})
    if caso == "6":  # fora do contrato: texto no lugar da ferramenta
        return 200, {"stop_reason": "end_turn", "content": [{"type": "text", "text": "resposta fora do contrato"}]}, {}
    if caso == "7":  # 500 sem retentativa
        return 500, {"type": "error", "error": {"type": "api_error", "message": "erro sintético da falsa"}}, {"x-should-retry": "false"}
    if caso == "8":  # cortada em max_tokens
        return decidir({"acao": "responder", "mensagens": ["cortada"]}, stop="max_tokens")
    return 200, {"stop_reason": "end_turn", "content": [{"type": "text", "text": "padrão"}]}, {}


class ManipuladorB(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def _enviar(self, status, corpo: bytes, cabecalhos=None):
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(corpo)))
        for k, v in (cabecalhos or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(corpo)

    def do_GET(self):
        est = FALSA_B["estado"]
        if self.path.startswith("/_controle/pedidos"):
            with est["trava"]:
                saida = list(est["pedidos"])
                if "limpar=1" in self.path:
                    est["pedidos"].clear()
            return self._enviar(200, json.dumps(saida).encode())
        self._enviar(404, b"{}")

    def do_POST(self):
        est = FALSA_B["estado"]
        n = int(self.headers.get("Content-Length") or 0)
        bruto = self.rfile.read(n) if n else b""
        if self.path == "/_controle/reset":
            with est["trava"]:
                est["pedidos"].clear()
                est["contagem"].clear()
            return self._enviar(200, b"{}")
        if self.path != "/v1/messages":
            return self._enviar(404, b"{}")
        try:
            corpo = json.loads(bruto)
        except ValueError:
            corpo = {}
        achados = []
        for m in corpo.get("messages") or []:
            if m.get("role") == "user":
                for b in m.get("content") if isinstance(m.get("content"), list) else [{"type": "text", "text": m.get("content") or ""}]:
                    achados += MARCADOR_B.findall(b.get("text") or "")
        caso = achados[-1] if achados else "padrao"
        with est["trava"]:
            vez = est["contagem"].get(caso, 0)
            est["contagem"][caso] = vez + 1
            est["pedidos"].append({"caso": caso, "apikey_ok": self.headers.get("x-api-key") == CHAVE_ANTHROPIC_B,
                                   "versao": self.headers.get("anthropic-version"), "corpo": corpo})
        status, resp, cabecalhos = _resposta_b(caso, vez)
        if status != 200:
            return self._enviar(status, json.dumps(resp).encode(), cabecalhos)
        mensagem = {"id": "msg_paridade_12b", "type": "message", "role": "assistant", "model": corpo.get("model"),
                    "content": resp["content"], "stop_reason": resp["stop_reason"], "stop_sequence": None, "usage": USO_B}
        self._enviar(200, json.dumps(mensagem).encode(), cabecalhos)


class ServidorB(ThreadingHTTPServer):
    daemon_threads = True

    def handle_error(self, request, client_address):
        pass


def iniciar_anthropic_b() -> ThreadingHTTPServer:
    FALSA_B["estado"] = {"trava": threading.Lock(), "pedidos": [], "contagem": {}}
    servidor = ServidorB(("127.0.0.1", PORTA_ANTHROPIC), ManipuladorB)
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


def ambiente_b(perfil: str, db: Path) -> dict:
    env = _ambiente_base(perfil, db)
    assert env["EVOLUTION_URL"] == ENDERECOS["EVOLUTION_URL"], "a paridade só fala com a Evolution falsa"
    env.update({"ANTHROPIC_BASE_URL": ENDERECOS["ANTHROPIC_BASE_URL"], "ANTHROPIC_API_KEY": CHAVE_ANTHROPIC_B,
                "ATENDIMENTO_PROVEDOR": "nuvem",
                "ASSISTENTE_ATENDIMENTO_TAREFAS_DE_FUNDO": "true",   # a propriedade assistente.atendimento.tarefas-de-fundo do Java
                "JAVA_TOOL_OPTIONS": "-Duser.timezone=America/Sao_Paulo -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 "
                                     "-Dstderr.encoding=UTF-8"})
    assert not any(k.upper().startswith("ATENDIMENTO_LLM_") for k in env), "não há empresa na paridade"
    assert TAREFAS_DE_FUNDO.replace(".", "_").replace("-", "_").upper() in env
    return env


def semear_b(db: Path):
    """Números, conversas, recuperação e batimento, com o servidor parado (depois da migração do Python)."""
    pn.semear(db)
    agora = datetime.now().replace(microsecond=0)
    c = sqlite3.connect(db, timeout=15)
    try:
        for instancia, apelido, telefone, modo, extras in NUMEROS_B:
            c.execute("INSERT INTO numero (instancia, apelido, ativo, telefone, criado_em) VALUES (?,?,1,?,?)",
                      (instancia, apelido, telefone, iso(agora)))
        ids = {r[0]: r[1] for r in c.execute("SELECT instancia, id FROM numero")}
        for instancia, apelido, telefone, modo, extras in NUMEROS_B:
            colunas = {"numero_id": ids[instancia], "modo": modo, "agrupamento_s": 1, "carencia_s": 3, "retorno_ia_min": 30,
                       "horario_json": "{}", "fuso": "America/Sao_Paulo", "grupo_interno_jid": GRUPO_INTERNO,
                       "alerta_sem_resposta_min": 60, "mensagem_transferencia": "Vou verificar os detalhes com atenção e já te retorno.",
                       "ia_instrucoes": INSTRUCOES_B, "ia_base": BASE_B, "atualizado_em": iso(agora), **extras}
            c.execute(f"INSERT INTO atendimento_config ({', '.join(colunas)}) VALUES ({', '.join('?' * len(colunas))})", list(colunas.values()))
        ia, custo = ids["atend-ia"], ids["atend-custo"]

        def conversa(numero, jid, apelido, limite=None, estado="ia", **linha):
            c.execute("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, "
                      "limite_diario_usd, criada_em) VALUES (?,?,?,'individual','MODULO',NULL,'atendimento',1,?,?)",
                      (numero, jid, apelido, limite, iso(agora - timedelta(hours=4))))
            cid = c.execute("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?", (numero, jid)).fetchone()[0]
            colunas = ["conversa_id", "estado", "atualizado_em", *linha]
            c.execute(f"INSERT INTO atendimento_conversa ({', '.join(colunas)}) VALUES ({', '.join('?' * len(colunas))})",
                      [cid, estado, iso(agora), *linha.values()])
            return cid

        def msg(cid, jid, papel, texto, quando, autor_nome=None):
            c.execute("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em) VALUES (?,?,?,?,?,?,?)",
                      (cid, jid, papel, jid if papel == "user" else None, autor_nome, texto, iso(quando)))
            return c.execute("SELECT max(id) FROM mensagem").fetchone()[0]

        # limite de custo já gasto hoje
        cc = conversa(custo, J["custo1"], "Gastou", limite=0.01)
        c.execute("INSERT INTO uso (conversa_id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, "
                  "tokens_saida, buscas_web, custo_usd, criado_em) VALUES (?,?,NULL,'claude-sonnet-5','atendimento_resposta',1,0,0,1,0,0.05,?)",
                  (cc, J["custo1"], iso(agora - timedelta(minutes=5))))
        # 12 respostas da IA seguidas, sem atendente (todas de mais de 1 h atrás: o limite por hora não as conta)
        ct = conversa(ia, J["turnos"], "Muitos turnos")
        for i in range(12):
            msg(ct, J["turnos"], "user" if i == 0 else "assistant", "pergunta antiga" if i == 0 else f"resposta automática {i}",
                agora - timedelta(hours=3, minutes=30 - i))
        # a conversa @lid, sem telefone no jid
        conversa(ia, JID_LID, "Sem telefone")
        # a recuperação da subida (o batimento é de 1 min atrás: queda curta)
        def real(jid, apelido, **kw):
            cid = conversa(ia, jid, apelido)
            u = msg(cid, jid, "user", f"[segunda-feira, 12/10/2026 10:00] preciso de ajuda #caso-1 ({apelido})", agora - timedelta(minutes=30),
                    autor_nome=apelido)
            return cid, u
        pedido = ("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, "
                  "concluido_em, acao, mensagens_json, enviadas, descartada_motivo, provedor, transporte) "
                  "VALUES (?,?,'real',?,?,?,?,?,?,?,?,'nuvem','sincrono')")
        cid, u = real(J["r1"], "Aberto há 5 min")
        c.execute(pedido, ("seed-r1", cid, u, u, iso(agora - timedelta(minutes=5)), None, None, None, 0, None))
        cid, u = real(J["r2"], "Aberto há 20 min")
        c.execute(pedido, ("seed-r2", cid, u, u, iso(agora - timedelta(minutes=20)), None, None, None, 0, None))
        cid, u = real(J["r3"], "Enviando")
        c.execute(pedido, ("seed-r3", cid, u, u, iso(agora - timedelta(minutes=4)), iso(agora - timedelta(minutes=4)), "responder",
                           '["primeira", "segunda"]', 0, "enviando"))
        cid, u = real(J["r4"], "Respondido sem envio")
        c.execute(pedido, ("seed-r4", cid, u, u, iso(agora - timedelta(minutes=3)), iso(agora - timedelta(minutes=3)), "responder",
                           '["resposta que nunca saiu"]', 0, None))
        cid, u = real(J["r5"], "Marca enviando")
        c.execute("UPDATE atendimento_conversa SET motivo_transferencia = 'enviando:muitos_turnos' WHERE conversa_id = ?", (cid,))
        c.execute("INSERT INTO meta (chave, valor) VALUES ('atendimento_vivo_em', ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor",
                  (iso(agora - timedelta(minutes=1)),))
        c.commit()
    finally:
        c.close()


class LadoB:
    """Uma execução da parte b contra um servidor: o banco, os envios e os pedidos à Anthropic falsa no fim."""

    def __init__(self, nome: str, porta: int, db: Path):
        self.nome, self.porta, self.db = nome, porta, db
        self.seq = 0

    def hook(self, instancia: str, jid: str, texto: str, espera: float = 0.4):
        self.seq += 1
        corpo = mensagem(instancia, jid, f"PARB{self.seq:03d}", texto=texto, push="Cliente Sintético")
        caminho = f"/webhook/evolution/{quote(instancia, safe='')}/{quote(token_de(instancia), safe='')}"
        st, resp = pn.pedir(self.porta, "POST", caminho, corpo)
        assert st == 200 and resp == {"ok": True}, f"webhook recusado ({st}): {resp}"
        time.sleep(espera)

    def estado_da_falsa(self) -> tuple:
        anth = len(pn.pedir(PORTA_ANTHROPIC, "GET", "/_controle/pedidos")[1])
        evo = len([p for p in pn.controle("GET", "pedidos") if p.get("rota") in ("sendtext", "presence")])
        return anth, evo

    def esperar_quieto(self, quieto: float = QUIETO_S, limite: float = 240.0):
        """Até as falsas ficarem `quieto` segundos sem pedido novo e nenhum pedido em aberto no banco."""
        ultimo, desde, inicio = None, time.time(), time.time()
        while time.time() - inicio < limite:
            atual = self.estado_da_falsa()
            if atual != ultimo:
                ultimo, desde = atual, time.time()
            elif time.time() - desde >= quieto and self.abertos() == 0:
                return
            time.sleep(1)
        raise SystemExit(f"{self.nome}: o sistema não ficou quieto em {limite:.0f} s")

    def abertos(self) -> int:
        c = sqlite3.connect(self.db, timeout=15)
        try:
            return c.execute("SELECT count(*) FROM atendimento_pedido WHERE concluido_em IS NULL").fetchone()[0]
        finally:
            c.close()

    def sequencia(self):
        som, ia, hum, fora, lim, custo = (f"atend-{n}" for n in NOMES_B)
        h = self.hook
        # a subida já recuperou o que a queda deixou; os webhooks dos casos, um por conversa
        h(som, J["som1"], "oi, vocês abrem amanhã? #caso-1")
        h(som, J["som5"], "obrigado! #caso-5")
        h(som, J["som7"], "alô #caso-7")
        h(som, J["som8"], "preciso de um orçamento #caso-8")
        h(ia, J["ia1"], "qual o horário de vocês? #caso-1")
        h(ia, J["ia2"], "me explica como funciona? #caso-2")
        h(ia, J["ia3"], "quero falar com uma pessoa #caso-3")
        h(ia, J["ia4"], "onde está meu pedido? #caso-4")
        h(ia, J["ia5"], "ok, obrigado #caso-5")
        h(ia, J["ia6"], "primeira tentativa #caso-6")
        h(ia, J["ia7"], "tem alguém aí? #caso-7")
        h(ia, J["ia8"], "me manda o catálogo #caso-8")
        h(hum, J["hum1"], "bom dia #caso-1")
        h(fora, J["fora1"], "estão abertos? #caso-1")
        h(lim, J["lim1"], "me explica tudo #caso-2")                    # 3 mensagens: passa do limite de 1 por hora (limite_hora)
        h(custo, J["custo1"], "e o prazo? #caso-1")                      # o gasto do dia já passou o limite (limite_custo)
        h(ia, J["turnos"], "mais uma pergunta #caso-1")                  # 12 respostas da IA seguidas (muitos_turnos)
        h(ia, JID_LID, "oi, sou eu #caso-1")                             # @lid, sem telefone (sem_telefone)
        self.esperar_quieto(8)
        # a segunda do #caso-6 (duas falhas seguidas do provedor: erro_ia) e o limite por hora com uma mensagem só
        h(ia, J["ia6"], "segunda tentativa #caso-6")
        h(lim, J["lim2"], "e o horário? #caso-1")                        # 1 mensagem cabe no limite de 1 por hora
        self.esperar_quieto(8)
        h(lim, J["lim3"], "mais uma #caso-1")                            # já há 1 resposta na última hora (limite_hora no passo 1)
        self.esperar_quieto()


# --- o que cada lado deixou ---

TS_ISO = re.compile(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:[+-]\d\d:\d\d)?")


def _sem_hora(o):
    return json.loads(TS_ISO.sub("<ts>", json.dumps(o, ensure_ascii=False)))


def banco_b(db: Path) -> dict:
    c = sqlite3.connect(db, timeout=15)
    try:
        # os ids de mensagem dependem da ordem em que conversas diferentes foram gravadas (threads x laço único): valem pela posição na conversa
        posicao, contagem = {}, {}
        for mid, cid in c.execute("SELECT id, conversa_id FROM mensagem ORDER BY id"):
            contagem[cid] = contagem.get(cid, 0) + 1
            posicao[mid] = contagem[cid]
        pedido_na_conversa = {}
        pedidos = []
        for r in c.execute("SELECT id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, concluido_em, duracao_ms, "
                           "http_status, acao, mensagens_json, motivo, mensagem_cliente, erro, enviadas, descartada_motivo, "
                           "resposta_atendente, provedor, transporte, gateway_mensagem_id, gateway_status FROM atendimento_pedido "
                           "ORDER BY conversa_id, id"):
            pedido_na_conversa[r[0]] = len([x for x in pedidos if x[0] == r[1]]) + 1
            pedidos.append([r[1], r[2], posicao.get(r[3]), posicao.get(r[4]), ts(r[5]), ts(r[6]), None if r[7] is None else "<ms>", *r[8:]])
        mensagens = [[r[0], r[1], r[2], r[3], r[4], CARIMBO.sub("[<carimbo>]", r[5] or ""), ts(r[6]), None if r[7] is None else "<id>",
                      None if r[8] is None else f"pedido {pedido_na_conversa.get(r[8])}"]
                     for r in c.execute("SELECT conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em, wa_msg_id, pedido_id "
                                        "FROM mensagem ORDER BY conversa_id, id")]
        estado = [[r[0], r[1], ts(r[2]), ts(r[3]), ts(r[4]), ts(r[5]), ts(r[6]), ts(r[7]), r[8], r[9], ts(r[10])] for r in c.execute(
            "SELECT conversa_id, estado, ultimo_cliente_em, ultimo_humano_em, ultima_ia_em, responder_em, geracao_iniciada_em, "
            "aguardando_humano_desde, alertas_enviados, motivo_transferencia, atualizado_em FROM atendimento_conversa ORDER BY conversa_id")]
        eventos = [[r[0], r[1], r[2], r[3], r[4], r[5], ts(r[6])] for r in c.execute(
            "SELECT conversa_id, tipo, de, para, origem, dados_json, criado_em FROM atendimento_evento ORDER BY conversa_id, id")]
        enviadas = [list(r) for r in c.execute("SELECT numero_id, conversa_id FROM mensagem_enviada ORDER BY numero_id, conversa_id, wa_msg_id")]
        uso = [[r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8], r[9], r[10], ts(r[11])] for r in c.execute(
            "SELECT conversa_id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, tokens_saida, "
            "buscas_web, custo_usd, criado_em FROM uso ORDER BY conversa_id, id")]
        vivo = c.execute("SELECT valor FROM meta WHERE chave = 'atendimento_vivo_em'").fetchone()
        return {"atendimento_pedido": pedidos, "mensagem": mensagens, "atendimento_conversa": estado, "atendimento_evento": eventos,
                "mensagem_enviada": enviadas, "uso": uso, "meta.atendimento_vivo_em": [[ts(vivo[0]) if vivo else None]]}
    finally:
        c.close()


def pedidos_a_anthropic() -> list:
    """O corpo JSON inteiro de cada pedido (enviado_em e enviada_em sem hora), em ordem estável."""
    saida = []
    for p in pn.pedir(PORTA_ANTHROPIC, "GET", "/_controle/pedidos")[1]:
        saida.append(_sem_hora({"caso": p["caso"], "apikey_ok": p["apikey_ok"], "versao": p["versao"], "corpo": p["corpo"]}))
    return sorted(saida, key=lambda p: json.dumps(p, sort_keys=True, ensure_ascii=False))


def evolucao_da_falsa() -> dict:
    """sendPresence e sendText à Evolution falsa: por instância e jid, na ordem de chegada."""
    presencas, textos = {}, {}
    for p in pn.controle("GET", "pedidos"):
        instancia = (p.get("caminho") or "").rsplit("/", 1)[-1]
        corpo = p.get("corpo") or {}
        if p.get("rota") == "presence":
            presencas.setdefault(f"{instancia}|{corpo.get('number')}", []).append([corpo.get("presence"), corpo.get("delay")])
        elif p.get("rota") == "sendtext":
            textos.setdefault(f"{instancia}|{corpo.get('number')}", []).append(HA_MIN.sub("há N min", corpo.get("text") or ""))
    # no grupo interno os avisos de conversas diferentes chegam na ordem em que cada tarefa terminou: só o conjunto conta
    for chave in textos:
        if chave.endswith("@g.us"):
            textos[chave] = sorted(textos[chave])
    return {"sendPresence": presencas, "sendText": textos}


WARNINGS_B = re.compile(r"^(WARNING|ERROR)$")


def avisos_do_log(log: Path) -> list:
    return [x for x in logs_do_modulo(log) if WARNINGS_B.match(x[0]) and x[1].startswith(("Atendimento:", "IA na nuvem:", "Endpoint da empresa:"))]


def rodar_lado_b(lado: str, base: Path, jar, token: str):
    db = base.with_name(f"{base.stem}-{lado}.db")
    pn.apagar_banco(db)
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
    pn.pedir(PORTA_ANTHROPIC, "POST", "/_controle/reset")
    log = db.with_suffix(".log")
    p, porta = pn.subir(lado, "ATENDIMENTO", db, jar, log, token)
    try:
        l = LadoB(lado, porta, db)
        l.sequencia()
        final = {"banco": banco_b(db), "anthropic": pedidos_a_anthropic(), "evolution": evolucao_da_falsa()}
    finally:
        pn.parar(p)
    final["avisos"] = sorted(avisos_do_log(log))
    return l, final


def comparar_b(a: LadoB, fa: dict, b: LadoB, fb: dict) -> int:
    dif = 0
    print("=== no fim da corrida ===")
    for t in fa["banco"]:
        igual = fa["banco"][t] == fb["banco"][t]
        print(f"  {'ok' if igual else 'DIFERENTE':<10} {t} ({len(fa['banco'][t])}/{len(fb['banco'][t])} linhas)")
        if not igual:
            dif += 1
            print(f"      só no {a.nome}: {json.dumps([r for r in fa['banco'][t] if r not in fb['banco'][t]], ensure_ascii=False)[:1800]}")
            print(f"      só no {b.nome}: {json.dumps([r for r in fb['banco'][t] if r not in fa['banco'][t]], ensure_ascii=False)[:1800]}")
    igual = fa["anthropic"] == fb["anthropic"]
    print(f"  {'ok' if igual else 'DIFERENTE':<10} pedidos à Anthropic falsa ({len(fa['anthropic'])}/{len(fb['anthropic'])})")
    if not igual:
        dif += 1
        print(f"      só no {a.nome}: {json.dumps([r for r in fa['anthropic'] if r not in fb['anthropic']], ensure_ascii=False)[:2500]}")
        print(f"      só no {b.nome}: {json.dumps([r for r in fb['anthropic'] if r not in fa['anthropic']], ensure_ascii=False)[:2500]}")
    for lado, f in ((a, fa), (b, fb)):
        if not all(p["apikey_ok"] for p in f["anthropic"]):
            dif += 1
            print(f"  DIFERENTE: {lado.nome} mandou a Anthropic falsa um x-api-key diferente da chave sintética")
    for tipo in ("sendPresence", "sendText"):
        igual = fa["evolution"][tipo] == fb["evolution"][tipo]
        print(f"  {'ok' if igual else 'DIFERENTE':<10} {tipo} à Evolution falsa ({len(fa['evolution'][tipo])}/{len(fb['evolution'][tipo])} destinos)")
        if not igual:
            dif += 1
            chaves = sorted(set(fa["evolution"][tipo]) | set(fb["evolution"][tipo]))
            for k in chaves:
                if fa["evolution"][tipo].get(k) != fb["evolution"][tipo].get(k):
                    print(f"      {k}: {a.nome}={json.dumps(fa['evolution'][tipo].get(k), ensure_ascii=False)[:500]}")
                    print(f"      {k}: {b.nome}={json.dumps(fb['evolution'][tipo].get(k), ensure_ascii=False)[:500]}")
    igual = fa["avisos"] == fb["avisos"]
    print(f"  {'ok' if igual else 'DIFERENTE':<10} WARNING e ERROR do módulo ({len(fa['avisos'])}/{len(fb['avisos'])})")
    if not igual:
        dif += 1
        print(f"      só no {a.nome}: {json.dumps([r for r in fa['avisos'] if r not in fb['avisos']], ensure_ascii=False)[:1800]}")
        print(f"      só no {b.nome}: {json.dumps([r for r in fb['avisos'] if r not in fa['avisos']], ensure_ascii=False)[:1800]}")
    if DETALHES:
        print(f"      {a.nome} completo: {json.dumps(fa, ensure_ascii=False)}")
        print(f"      {b.nome} completo: {json.dumps(fb, ensure_ascii=False)}")
    return dif


def main_b(args):
    base = Path(args.db or r"C:\Temp\par12b\par.db")
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        padrao = Path(r"C:\Temp\par12b\app.jar")
        jar = Path(args.jar) if args.jar else (padrao if padrao.exists() else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None))
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests e copie para C:\\Temp\\par12b\\app.jar, ou passe --jar.")
    exigir_o_fuso_da_maquina()
    esperar_fora_da_virada_do_dia()
    pn.ambiente = ambiente_b
    agora = int(time.time())
    token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")
    evolution = evolution_falsa.iniciar(PORTA_EVOLUTION)
    anthropic = iniciar_anthropic_b()
    atexit.register(evolution.server_close)
    print("=== ATENDIMENTO (parte b: pedido, IA na nuvem e agendador) ===")
    a, fa = rodar_lado_b("python", base, jar, token)
    b, fb = rodar_lado_b("python" if args.so_python else "java", base.with_name(base.stem + "-b.db"), jar, token)
    b.nome = "python2" if args.so_python else "java"
    total = comparar_b(a, fa, b, fb)
    for s in (evolution, anthropic):
        s.shutdown()
        s.server_close()
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print(f"Portas {FAIXA[0]}-{FAIXA[1]} ainda escutando:", portas_escutando() or "nenhuma")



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
    """O Python lê o fuso do sistema (time.timezone) e o Java recebe -Duser.timezone: os dois só concordam se a máquina está em São Paulo."""
    if time.timezone != 10800:
        sys.exit("Recusado: o fuso da máquina precisa ser America/Sao_Paulo (UTC-3) para o Python e o Java terem a mesma hora local.")


def esperar_fora_da_virada_do_dia():
    """O horário do so_fora_do_horario 'dentro' cobre 00:00 a 23:59: uma corrida que cruzasse a meia-noite mudaria o dia e o minuto
    23:59 seria 'fora'. Perto da virada, espera passar."""
    agora = datetime.now()
    if agora.hour == 23 and agora.minute >= 45:
        espera = (datetime.combine(agora.date() + timedelta(days=1), datetime.min.time()) + timedelta(minutes=1) - agora).total_seconds()
        print(f"Perto da meia-noite: esperando {int(espera)} s para a corrida não cruzar a virada do dia.")
        time.sleep(espera)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--parte", choices=list(PARTES_VALIDAS), required=True)
    ap.add_argument("--db", help="banco-base (arquivo novo fora dos repos)")
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true")
    args = ap.parse_args()
    global DETALHES
    DETALHES = args.detalhes
    if args.parte == "b":
        return main_b(args)
    base = Path(args.db or r"C:\Temp\par12a\par.db")
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        padrao = Path(r"C:\Temp\par12a\app.jar")
        jar = Path(args.jar) if args.jar else (padrao if padrao.exists() else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None))
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests e copie para C:\\Temp\\par12a\\app.jar, ou passe --jar.")
    exigir_o_fuso_da_maquina()
    esperar_fora_da_virada_do_dia()
    agora = int(time.time())
    token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")
    evolution = evolution_falsa.iniciar(PORTA_EVOLUTION)
    anthropic = anthropic_falsa.Servidor(("127.0.0.1", PORTA_ANTHROPIC), anthropic_falsa.Manipulador)
    anthropic.daemon_threads = True
    import threading
    threading.Thread(target=anthropic.serve_forever, daemon=True).start()
    atexit.register(evolution.server_close)
    print("=== ATENDIMENTO (parte a) ===")
    a, fa = rodar_lado("python", base, jar, token)
    b, fb = rodar_lado("python" if args.so_python else "java", base.with_name(base.stem + "-b.db"), jar, token)
    b.nome = "python2" if args.so_python else "java"
    total = comparar(a, fa, b, fb)
    for s in (evolution, anthropic):
        s.shutdown()
        s.server_close()
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print(f"Portas {FAIXA[0]}-{FAIXA[1]} ainda escutando:", portas_escutando() or "nenhuma")


if __name__ == "__main__":
    main()
