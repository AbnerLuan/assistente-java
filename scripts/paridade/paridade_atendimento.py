"""Paridade Python x Java do núcleo do ATENDIMENTO (spec 12a): webhook, estado da conversa, comandos no próprio chat, aviso à equipe e
realertas, no mesmo SQLite sintético e com a Evolution falsa.

Uso: paridade_atendimento.py --parte a [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes]
     Sem --db o banco-base é C:\\Temp\\par12a\\par.db (fora dos repos) e, sem --jar, o jar é C:\\Temp\\par12a\\app.jar ou o de target/.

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

Compara: por caso, o status e o corpo da resposta do webhook e as tabelas conversa, mensagem, atendimento_conversa,
atendimento_evento, atendimento_config, bloqueio_contato e mensagem_enviada (horários só como presentes ou ausentes; o responder_em
vira a diferença em segundos para o ultimo_cliente_em, em múltiplos de 10 s; o carimbo de hora do texto e o "há N min" do realerta são normalizados);
no fim, os sendText à Evolution falsa (jid e texto, em ordem por jid) e os logs relevantes (INFO, WARNING e ERROR com o prefixo do
módulo), e que a Anthropic falsa não recebeu nenhum pedido. Imprime TOTAL DIFERENÇAS: N.
"""
import os
import sys
from pathlib import Path

PARTE_VALIDA = "a"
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
            motivos.append(f"{variavel} está no ambiente: a 12a nunca lê o endpoint da empresa e a paridade não roda com ele")
    if (Path.cwd() / ".env").exists():
        motivos.append("há um .env no diretório de trabalho: o script nunca o lê, mas recusa rodar ao lado dele")
    bancos = [os.environ.get("MEMORIA_DB", "")]
    if "--db" in argv and argv.index("--db") + 1 < len(argv):
        bancos.append(argv[argv.index("--db") + 1])
    for banco in bancos:
        if banco and Path(banco).name.lower().startswith("memoria.db"):
            motivos.append("o banco não pode ser memoria.db (use um arquivo novo fora dos dois repos)")
    return motivos


if "--parte" not in sys.argv or sys.argv[sys.argv.index("--parte") + 1:][:1] != [PARTE_VALIDA]:
    sys.exit("Uso: paridade_atendimento.py --parte a [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes]")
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
    ap.add_argument("--parte", choices=["a"], required=True)
    ap.add_argument("--db", help="banco-base (arquivo novo fora dos repos)")
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true")
    args = ap.parse_args()
    global DETALHES
    DETALHES = args.detalhes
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
