"""Paridade Python x Java da Central (spec 11a): cliente, contrato, turno/Idempotency-Key, escritas, desfazer, resumo, catálogo,
carteira e as consultas da RN-97, dirigidos pelo laço do agente com a Anthropic falsa.

Uso: paridade_central.py --parte a [--db arquivo.db] [--so-python] [--jar caminho.jar] [--detalhes]
     (a forma antiga ``<db> comparar`` continua valendo). Sem --db o banco é C:\\Temp\\par11a\\par.db (fora dos repos) e, sem --jar,
     o jar é C:\\Temp\\par11a\\app.jar ou o de target/.

Cada pedido que a Central falsa registra passa também pelo validador do contrato (docs/contrato/integracao-openapi.json; POST, PUT, PATCH e DELETE): método e
caminho existem, a query só tem parâmetros declarados com o tipo certo, o corpo JSON obedece ao schema do requestBody (campos,
obrigatórios, tipos, enum, tamanhos) e os cabeçalhos exigidos (Authorization Bearer, Idempotency-Key nas escritas, Content-Type JSON)
estão lá. Cada violação conta como diferença.

TRAVA ABSOLUTA (nunca a Central, a Anthropic, a Evolution ou um serviço reais): este script só conversa com falsas em 127.0.0.1 nas
portas abaixo e recusa rodar, ANTES de subir qualquer lado, se CENTRAL_URL, ANTHROPIC_BASE_URL, EVOLUTION_URL ou TRANSCRITOR_URL do
ambiente de quem o chama não forem exatamente os endereços abaixo (variável ausente também recusa). Não lê .env nenhum. O token da
Central é sintético (tok-sintetico-paridade-central-0001) e nenhum JID real aparece.

Portas (faixa 19000-19099 da spec 11a): Central falsa 19001 (central_falsa.py), Anthropic falsa 19002 (anthropic_falsa.py, com os
casos central-*), Evolution falsa 19003 (evolution_falsa.py), Python 19010, Java 19020. No fim nada fica escutando nelas.

Parte b (spec 11b, ``--parte b``, faixa 19100-19199): as 5 ferramentas novas (pendências e revisão do mês) pelo mesmo laço, com as 21
no ``tools``, e as rotinas de fundo dos lembretes das pendências e das revisões do mês, dirigidas pela Central falsa (modo rotinas) e
pela Evolution falsa (resultado por envio). Portas: Central falsa 19101, Anthropic falsa 19102, Evolution falsa 19103, Python 19110 e
Java 19120; sem --db o banco é C:\\Temp\\par11b\\par.db e, sem --jar, o jar é C:\\Temp\\par11b\\app.jar. Cada lado sobe sozinho com o mesmo
seed (CENTRAL_NUMERO=5500000000001), espera duas voltas dos lembretes (~140 s) e uma consulta das revisões e é parado antes do outro. A
janela das revisões usa a hora real nos dois processos (o relógio do Python não é controlável de fora): a parte b só roda entre 08:00 e
21:59 de São Paulo e recusa rodar fora dela, sem "pular". Compara os pedidos à Central (método, alvo, cabeçalhos e corpo, cada um também
pelo validador do contrato), os sendText (número e texto, em ordem), as tabelas central_lembrete, central_revisao e mensagem_enviada
(horários só como presentes ou ausentes) e os WARNINGs das rotinas, por texto e sem horário.

Parte c (spec 11c, ``--parte c``, faixa 19150-19199): as 16 ferramentas novas (gastos fixos, edições do dia a dia e investimentos), com as 37
no ``tools``. Portas: Central falsa 19151, Anthropic falsa 19152, Evolution falsa 19153, transcritor 19154 (só para a recusa de endereço),
Python 19160 e Java 19170; sem --db o banco é C:\\Temp\\par11c\\par.db e, sem --jar, o jar é C:\\Temp\\par11c\\app.jar. Roda com
CENTRAL_NUMERO vazio (o dono vem do MEU_NUMERO=5500000000001), os casos usam datas fixas (passado 2020-01-15, futuro 2099-01-15, lembrete
2099-01-15T08:00) e a parte c recusa rodar entre 23:50 e 00:10 de São Paulo, para os dois lados verem o mesmo dia.

D2 (spec 11c): o Python NUNCA é o working tree do repo Python. A raiz vem de ``--raiz-python <pasta>`` ou de ASSISTENTE_PY_RAIZ (a extração
do commit 2615734: ``git -C C:\\Git\\pessoal\\assistente-py -c core.autocrlf=false -c core.eol=lf archive 2615734 | tar -x -C
C:\\Temp\\par11c\\python``); sem uma das duas o script recusa rodar, e recusa também se o SHA-256 do central.py ou do OpenAPI da raiz não
bater. Rode com o .venv do repo Python: ``<repo python>\\.venv\\Scripts\\python.exe -I scripts/paridade/paridade_central.py --parte c
--raiz-python C:\\Temp\\par11c\\python``.

Antes de subir qualquer lado: compara o SHA-256 de docs/contrato/integracao-openapi.json nos dois repos (o da D3) e roda o
exportar_ferramentas_central.py ``conferir`` (o recurso do Java é igual às 37 de FERRAMENTAS_CENTRAL do Python).

Cada caso (#caso:central-<nome>) é uma mensagem de webhook do dono com wa_msg_id fixo PAR-<caso>; a Anthropic falsa pede as
ferramentas central_* e termina em "pronto", e a Central falsa responde pelo roteiro do caso (zerado entre os lados). Compara, por
caso: o webhook (status e corpo); os pedidos à Anthropic (tool_result inclusive, com o ``tools`` inteiro); os pedidos
à Central (método, alvo cru, Authorization, Idempotency-Key, Content-Type, Content-Length e os bytes do corpo); os sendText da
Evolution falsa; e as tabelas mensagem, mensagem_enviada e uso. Roda com CENTRAL_NUMERO vazio (todos os casos) e com 5500000000001
(os casos de dono). Só normaliza o carimbo de hora do prompt. Imprime TOTAL DIFERENÇAS: N.
"""
import os
import sys

# A parte vem da linha de comando ANTES de qualquer coisa subir: cada parte tem a sua faixa de portas, e o ambiente de quem chama
# precisa ser exatamente o das falsas dela
SHA_CENTRAL = "9613464a977655a5458c83e9489d08397e9dcdc5c69cf8b8aab9db6676286924"
SHA_OPENAPI = "456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f"
PARTE = "a"
if "--parte" in sys.argv:
    _i = sys.argv.index("--parte")
    PARTE = sys.argv[_i + 1] if _i + 1 < len(sys.argv) and sys.argv[_i + 1] in ("a", "b", "c") else "a"
# a parte a fica em 19000-19099, a b em 19100-19149 e a c em 19150-19199 (o ATENDIMENTO segue em 19200-19299)
BASE_DAS_PORTAS = {"a": 19000, "b": 19100, "c": 19150}[PARTE]
FAIXA = (BASE_DAS_PORTAS, BASE_DAS_PORTAS + 99) if PARTE == "a" else (BASE_DAS_PORTAS, BASE_DAS_PORTAS + 49)
ENDERECOS = {"CENTRAL_URL": f"http://127.0.0.1:{BASE_DAS_PORTAS + 1}", "ANTHROPIC_BASE_URL": f"http://127.0.0.1:{BASE_DAS_PORTAS + 2}",
             "EVOLUTION_URL": f"http://127.0.0.1:{BASE_DAS_PORTAS + 3}", "TRANSCRITOR_URL": f"http://127.0.0.1:{BASE_DAS_PORTAS + 4}"}
for _variavel, _esperado in ENDERECOS.items():
    if os.environ.get(_variavel) != _esperado:
        sys.exit(f"Recusado: {_variavel} precisa ser exatamente {_esperado} (a falsa desta paridade); veio "
                 f"{os.environ.get(_variavel)!r}. Nenhum lado foi subido e nada saiu para a rede.")

import hashlib
from pathlib import Path


def _raiz_do_python() -> Path:
    """D2: a extração do commit 2615734 (nunca o working tree do repo Python), de --raiz-python ou de ASSISTENTE_PY_RAIZ, com os SHA-256."""
    raiz = None
    if "--raiz-python" in sys.argv:
        i = sys.argv.index("--raiz-python")
        raiz = sys.argv[i + 1] if i + 1 < len(sys.argv) else None
        del sys.argv[i:i + 2]
    raiz = raiz or os.environ.get("ASSISTENTE_PY_RAIZ")
    if not raiz:
        sys.exit("Recusado: falta --raiz-python (ou ASSISTENTE_PY_RAIZ): a extração do commit 2615734, não o working tree do repo Python. "
                 "Nenhum lado foi subido.")
    pasta = Path(raiz)
    for rel, esperado in (("central.py", SHA_CENTRAL), ("docs/contrato/integracao-openapi.json", SHA_OPENAPI)):
        arquivo = pasta / rel
        if not arquivo.is_file() or hashlib.sha256(arquivo.read_bytes()).hexdigest() != esperado:
            sys.exit(f"Recusado: o SHA-256 de {rel} em {pasta} não é o do commit 2615734 ({esperado[:8]}...). Nenhum lado foi subido.")
    return pasta


def _fora_da_hora_de_virada():
    """A parte c recusa rodar entre 23:50 e 00:10 de São Paulo: o "hoje" dos dois processos é o relógio real e precisa ser o mesmo dia."""
    from datetime import datetime
    from zoneinfo import ZoneInfo
    agora = datetime.now(ZoneInfo("America/Sao_Paulo"))
    minutos = agora.hour * 60 + agora.minute
    if minutos >= 23 * 60 + 50 or minutos <= 10:
        sys.exit(f"Recusado: agora são {agora:%H:%M} em São Paulo; a parte c não roda entre 23:50 e 00:10 (os dois lados precisam ver o mesmo "
                 "dia). Nenhum lado foi subido.")


RAIZ_PYTHON = _raiz_do_python()
os.environ["ASSISTENTE_PY_RAIZ"] = str(RAIZ_PYTHON)
if PARTE == "c":
    _fora_da_hora_de_virada()

import argparse, atexit, base64, hmac, http.client, json, re, socket, sqlite3, subprocess, threading, time
from datetime import datetime
from zoneinfo import ZoneInfo
from urllib.parse import parse_qsl, quote, unquote

import jwt

sys.path.insert(0, str(Path(__file__).resolve().parent))
import anthropic_falsa
import central_falsa
import evolution_falsa
import paridade_numeros as pn

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

PORTA_CENTRAL, PORTA_ANTHROPIC, PORTA_EVOLUTION = BASE_DAS_PORTAS + 1, BASE_DAS_PORTAS + 2, BASE_DAS_PORTAS + 3
pn.PORTA_FALSA, pn.PORTA_PYTHON, pn.PORTA_JAVA = PORTA_EVOLUTION, BASE_DAS_PORTAS + 10, BASE_DAS_PORTAS + 20
# O mesmo script do cérebro: sem .env, com o SSLContext compartilhado e a transcrição pelo transcritor (que aqui nunca é chamado)
pn.SCRIPT_PYTHON = "subir_python_cerebro.py"
CHAVE_ANTHROPIC = anthropic_falsa.CHAVE
TOKEN_CENTRAL = "tok-sintetico-paridade-central-0001"
DONO_NUMERO = "5500000000001"
DETALHES = False

TEL_BOT = "5500000000050"
DONO = "5500000000001@s.whatsapp.net"
OUTRO = "5500000000077@s.whatsapp.net"
GRUPO = "120363000000000077@g.us"
MEMBRO = "5500000000051@s.whatsapp.net"

DIAS = "segunda-feira|terça-feira|quarta-feira|quinta-feira|sexta-feira|sábado|domingo"
CARIMBO = re.compile(rf"\[(?:{DIAS}), \d\d/\d\d/\d{{4}} \d\d:\d\d\]")
HOJE = re.compile(r"Hoje é \d\d/\d\d/\d{4}")
NUMERO_DA_RODADA = ""


def token_de(instancia: str) -> str:
    d = hmac.new(pn.WEBHOOK_SECRET.encode(), instancia.encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(d).rstrip(b"=").decode()


# --- ambiente: o dos scripts anteriores + as falsas ---

_ambiente_base = pn.ambiente


def ambiente(perfil: str, db: Path) -> dict:
    env = _ambiente_base(perfil, db)
    assert env["EVOLUTION_URL"] == ENDERECOS["EVOLUTION_URL"], "a paridade só fala com a Evolution falsa"
    env.update({"ANTHROPIC_BASE_URL": ENDERECOS["ANTHROPIC_BASE_URL"], "ANTHROPIC_API_KEY": CHAVE_ANTHROPIC,
                "TRANSCRITOR_URL": ENDERECOS["TRANSCRITOR_URL"], "CENTRAL_URL": ENDERECOS["CENTRAL_URL"],
                "CENTRAL_TOKEN": TOKEN_CENTRAL, "CENTRAL_NUMERO": NUMERO_DA_RODADA, "TZ": "America/Sao_Paulo"})
    return env


pn.ambiente = ambiente


# --- validador do contrato (docs/contrato/integracao-openapi.json), em Python ---

CONTRATO = None
VALIDADOS = 0


def carregar_contrato():
    global CONTRATO
    CONTRATO = json.loads((pn.REPO_JAVA / "docs" / "contrato" / "integracao-openapi.json").read_text(encoding="utf-8"))


def _esquema(sch):
    while isinstance(sch, dict) and "$ref" in sch:
        sch = CONTRATO["components"]["schemas"][sch["$ref"].rsplit("/", 1)[-1]]
    return sch


def _operacao(metodo: str, caminho: str):
    for modelo, ops in CONTRATO["paths"].items():
        if re.fullmatch(re.sub(r"\{[^/]+\}", "[^/]+", re.escape(modelo).replace("\\{", "{").replace("\\}", "}")), caminho):
            return ops.get(metodo.lower())
    return None


# Os campos que um PATCH limpa com null explícito (D8 da 11c); o schema do contrato não os marca como anuláveis
NULOS_ACEITOS = {"editarLancamento": {"obs", "formaPagamento"}, "editarPendencia": {"observacao", "prazo", "lembrarEm"},
                 "editarMovimentacao": {"obs", "taxas"}}


def _tipo_ok(valor, sch, onde: str, nulos=frozenset()) -> list:
    """O valor (já JSON) contra o schema simples do contrato: tipo, enum, tamanhos e formato date. ``nulos``: campos do objeto que
    aceitam null (só no corpo dos PATCH)."""
    sch = _esquema(sch)
    erros = []
    t = sch.get("type")
    if t == "string":
        if not isinstance(valor, str):
            return [f"{onde}: esperava string, veio {type(valor).__name__}"]
        if len(valor) < sch.get("minLength", 0):
            erros.append(f"{onde}: menor que minLength {sch['minLength']}")
        if "maxLength" in sch and len(valor) > sch["maxLength"]:
            erros.append(f"{onde}: maior que maxLength {sch['maxLength']}")
        if sch.get("format") == "date" and not re.fullmatch(r"\d{4}-\d\d-\d\d", valor):
            erros.append(f"{onde}: não é date yyyy-MM-dd")
    elif t == "integer":
        if isinstance(valor, bool) or not isinstance(valor, int):
            return [f"{onde}: esperava integer, veio {valor!r}"]
    elif t == "number":
        if isinstance(valor, bool) or not isinstance(valor, (int, float)):
            return [f"{onde}: esperava number, veio {valor!r}"]
    elif t == "boolean":
        if not isinstance(valor, bool):
            return [f"{onde}: esperava boolean, veio {valor!r}"]
    elif t == "array":
        if not isinstance(valor, list):
            return [f"{onde}: esperava array"]
        for i, x in enumerate(valor):
            erros += _tipo_ok(x, sch.get("items", {}), f"{onde}[{i}]")
    elif t == "object" or "properties" in sch:
        if not isinstance(valor, dict):
            return [f"{onde}: esperava objeto"]
        props = sch.get("properties", {})
        for c in valor:
            if c not in props:
                erros.append(f"{onde}: campo '{c}' não existe no contrato")
            elif valor[c] is None and c in nulos:
                continue
            else:
                erros += _tipo_ok(valor[c], props[c], f"{onde}.{c}")
        for c in sch.get("required", []):
            if c not in valor:
                erros.append(f"{onde}: falta o campo obrigatório '{c}'")
    if "enum" in sch and valor not in sch["enum"]:
        erros.append(f"{onde}: {valor!r} fora do enum {sch['enum']}")
    return erros


def violacoes_do_contrato(p: dict) -> list:
    """As violações de um pedido registrado pela Central falsa (lista vazia = conforme)."""
    metodo, alvo = p["metodo"], p["alvo"]
    caminho, _, query = alvo.partition("?")
    rotulo = f"{metodo} {caminho}"
    op = _operacao(metodo, caminho)
    if op is None:
        return [f"{rotulo}: método e caminho não existem no contrato"]
    erros = []
    params = op.get("parameters", [])
    de_query = {x["name"]: x for x in params if x["in"] == "query"}
    de_cabecalho = {x["name"].lower(): x for x in params if x["in"] == "header"}
    for nome, valor in parse_qsl(query, keep_blank_values=True):
        if nome not in de_query:
            erros.append(f"{rotulo}: query '{nome}' não está declarada")
            continue
        sch = de_query[nome]["schema"]
        t = sch.get("type")
        if t == "integer" and not re.fullmatch(r"[+-]?\d+", valor):
            erros.append(f"{rotulo}: query '{nome}'={valor!r} não é integer")
        elif t == "boolean" and valor not in ("true", "false"):
            erros.append(f"{rotulo}: query '{nome}'={valor!r} não é boolean")
        elif "enum" in sch and valor not in sch["enum"]:
            erros.append(f"{rotulo}: query '{nome}'={valor!r} fora do enum {sch['enum']}")
    for x in params:
        if x["in"] == "query" and x.get("required") and x["name"] not in dict(parse_qsl(query, keep_blank_values=True)):
            erros.append(f"{rotulo}: falta a query obrigatória '{x['name']}'")
    if not (p.get("authorization") or "").startswith("Bearer "):
        erros.append(f"{rotulo}: falta Authorization Bearer (security token)")
    chave = p.get("idempotency_key")
    if chave is not None and "idempotency-key" not in de_cabecalho:
        erros.append(f"{rotulo}: manda Idempotency-Key, mas o contrato não declara")
    if metodo in ("POST", "PUT", "PATCH", "DELETE") and "idempotency-key" in de_cabecalho and not chave:
        erros.append(f"{rotulo}: escrita sem Idempotency-Key")
    if metodo == "DELETE":
        # D4: o DELETE sai sem corpo, sem Content-Type e sem Content-Length
        if p.get("content_type") or p.get("content_length") or base64.b64decode(p["corpo_b64"]):
            erros.append(f"{rotulo}: o DELETE manda corpo, Content-Type ou Content-Length")
    if "requestBody" in op:
        if not (p.get("content_type") or "").lower().startswith("application/json"):
            erros.append(f"{rotulo}: Content-Type {p.get('content_type')!r} em vez de application/json")
        bruto = base64.b64decode(p["corpo_b64"])
        try:
            corpo = json.loads(bruto.decode("utf-8")) if bruto else {}
        except ValueError:
            erros.append(f"{rotulo}: corpo não é JSON válido")
        else:
            sch = op["requestBody"]["content"]["application/json"]["schema"]
            erros += _tipo_ok(corpo, sch, f"{rotulo} corpo", NULOS_ACEITOS.get(op.get("operationId"), frozenset()))
    elif base64.b64decode(p["corpo_b64"]):
        erros.append(f"{rotulo}: manda corpo, mas o contrato não declara requestBody")
    return erros


def validar_pedidos(pedidos: list) -> list:
    global VALIDADOS
    VALIDADOS += len(pedidos)
    return [v for p in pedidos for v in violacoes_do_contrato(p)]


# --- os casos ---

FERRAMENTAS = ["central_lancar", "central_peso", "central_refeicao", "central_treino", "central_estudo", "central_desfazer",
               "central_resumo", "central_catalogo", "central_carteira", "central_fluxo_mes", "central_lancamentos",
               "central_metas", "central_saude", "central_estudos", "central_proventos", "central_compras"]


def entrada_padrao(nome: str) -> dict:
    return {"central_lancar": {"tipo": "DESPESA", "valor": "45,90", "categoria": "Mercado", "descricao": "Pão ☕"},
            "central_peso": {"pesoKg": "82,4", "cinturaCm": 92.5}, "central_refeicao": {"kcal": 500, "descricao": "almoço"},
            "central_treino": {"modalidade": "Corrida", "distanciaKm": "5,2", "duracaoMin": 28},
            "central_estudo": {"assunto": "inglês", "minutos": 30}, "central_fluxo_mes": {"competencia": "2026-10"},
            "central_lancamentos": {"busca": "café & ç+/ x*~", "ano": 2026, "tipo": "despesa", "limite": 5},
            "central_metas": {"ano": 2026}, "central_saude": {"data": "2026-10-18"}, "central_estudos": {"ano": "2026"},
            "central_proventos": {"ano": 2026, "mes": 3}}.get(nome, {})


def resp(status=200, **kw):
    return {"status": status, **kw}


CASOS: list[dict] = []
LANCAR = ("central_lancar", entrada_padrao("central_lancar"))


def caso(nome, chamadas, central=None, jid=DONO, esperar=None, em_ambas_as_rodadas=False, repetir=1, juntas=False, texto="gastei"):
    """chamadas: [(ferramenta, entrada)]; central: o roteiro da Central falsa (vazio = respostas padrão)."""
    CASOS.append({"nome": nome, "chamadas": chamadas, "central": central or [], "jid": jid, "esperar": esperar or {},
                  "ambas": em_ambas_as_rodadas, "repetir": repetir, "juntas": juntas, "texto": texto})


def montar_anthropic():
    for c in CASOS:
        itens = [(f"toolu_{c['nome']}_{i}", f, e) for i, (f, e) in enumerate(c["chamadas"])]
        if c["juntas"]:
            roteiro = [anthropic_falsa.varias(*itens)]
        else:
            roteiro = [anthropic_falsa.ferramenta(i, f, e) for i, f, e in itens]
        anthropic_falsa.CASOS[f"central-{c['nome']}"] = [*roteiro, anthropic_falsa.texto("pronto")]


def definir_casos():
    # 1. sucesso das 16 ferramentas (as de dono valem também na rodada com CENTRAL_NUMERO)
    for n in FERRAMENTAS:
        caso(f"sucesso-{n}", [(n, entrada_padrao(n))], em_ambas_as_rodadas=n in ("central_lancar", "central_desfazer", "central_resumo"))
    caso("carteira-sem-atualizar", [("central_carteira", {"atualizar": "False"})])
    # 2. duas escritas numa resposta, e escrita-leitura-escrita
    caso("duas-escritas-na-mesma-resposta", [LANCAR, ("central_peso", entrada_padrao("central_peso"))], juntas=True)
    caso("escrita-leitura-escrita", [LANCAR, ("central_resumo", {}), ("central_refeicao", entrada_padrao("central_refeicao"))])
    # 3. campo fora da lista e valores
    caso("campo-fora-da-lista", [("central_lancar", {"tipo": "DESPESA", "valor": 1, "usuario": "x", "id": 9}), ("central_peso", {"pesoKg": 80, "x": 1})])
    for rotulo, valor in (("milhar", "1.234,56"), ("virgula", "1,5"), ("so-milhar", "1.234.567"), ("ambiguo-ponto", "1.500"),
                          ("ambiguo-virgula", "1,500"), ("cientifica", "1e3"), ("booleano", True), ("negativo", "-5"),
                          ("zero", "0,00"), ("lixo", "abc"), ("ponto-final", "45."), ("float-soma", 0.30000000000000004),
                          ("float-minusculo", 1e-07), ("inteiro-enorme", 10 ** 39), ("real", 45.9), ("com-rs", "R$ 1.234,56"),
                          ("lista", [1, 2])):
        caso(f"valor-{rotulo}", [("central_lancar", {"tipo": "DESPESA", "valor": valor, "categoria": "Mercado"})])
    caso("campos-nulos-e-vazios", [("central_lancar", {"tipo": "DESPESA", "valor": "10", "obs": None, "descricao": "  ", "banco": "Nubank"})])
    # 4. 409, replay, 422
    original = {"descricao": "Despesa R$ 10,00 em Mercado", "chave": "PAR-x:1", "id": 7}
    caso("409-original-bom", [LANCAR], [resp(409, json={"erro": "chave_reutilizada", "mensagem": "x", "original": original})])
    caso("409-original-malformado", [LANCAR], [resp(409, json={"erro": "chave_reutilizada", "original": "texto"})])
    caso("409-outro-erro", [LANCAR], [resp(409, json={"erro": "conflito", "mensagem": "Conflito."})])
    caso("replay", [LANCAR], [resp(200, headers={"Idempotent-Replay": "TRUE"}, json={"descricao": "Despesa antiga", "chave": "OUTRA:1"})])
    for erro in ("categoria_desconhecida", "conta_desconhecida", "modalidade_desconhecida", "forma_pagamento_desconhecida"):
        caso(f"422-{erro}", [LANCAR], [resp(422, json={"erro": erro, "mensagem": "Nome não encontrado.",
                                                      "sugestoes": ["Alimentação", "Mercado ✓", 7, None, "  ", " Saúde "]})])
    caso("422-sem-sugestoes", [LANCAR], [resp(422, json={"erro": "categoria_desconhecida", "mensagem": "Sem categoria.", "sugestoes": "x"})])
    caso("422-dados-invalidos", [LANCAR], [resp(422, json={"erro": "dados_invalidos", "mensagem": "Valor inválido.", "campo": "valor"})])
    caso("422-regra-negocio", [LANCAR], [resp(422, json={"erro": "regra_negocio", "mensagem": "Mês fechado.", "codigo": "MES_FECHADO"})])
    # 5. 401, 403, 404
    caso("401-com-corpo", [LANCAR], [resp(401, json={"erro": "token_invalido", "mensagem": "Token inválido"})])
    caso("401-vazio", [("central_resumo", {})], [resp(401)])
    caso("403-html", [LANCAR], [resp(403, texto="<html>Forbidden</html>")])
    caso("404-escrita", [("central_peso", entrada_padrao("central_peso"))], [resp(404, texto="Not Found")])
    caso("404-carteira", [("central_carteira", {})], [resp(404, texto="Not Found")])
    caso("404-consulta", [("central_compras", {})], [resp(404, json={"erro": "x", "mensagem": "y"})])
    caso("404-catalogo", [("central_catalogo", {})], [resp(404)])
    # 6. 429 e as retentativas com a mesma chave
    caso("429-e-retentativa-mesma-chave", [LANCAR, LANCAR], [resp(429, json={"erro": "limite_excedido", "mensagem": "Calma."})])
    caso("500-e-retentativa-mesma-chave", [LANCAR, LANCAR], [resp(500, json={"erro": "interno", "mensagem": "Erro interno"})])
    caso("4xx-libera-a-chave", [LANCAR, LANCAR], [resp(422, json={"erro": "x", "mensagem": "Não."})])
    caso("45.90-e-45.9-mesma-assinatura", [("central_lancar", {"tipo": "DESPESA", "valor": "45.90"}),
                                           ("central_lancar", {"tipo": "DESPESA", "valor": 45.9})], [resp(500, json={})])
    # 7. 5xx, 3xx, ilegíveis
    caso("500-html", [LANCAR], [resp(500, texto="<html>Whitelabel</html>")])
    caso("500-json", [LANCAR], [resp(500, json={"erro": "interno", "mensagem": "Erro interno"})])
    caso("502-texto", [("central_peso", entrada_padrao("central_peso"))], [resp(502, texto="Bad Gateway")])
    caso("503-lista", [("central_estudo", entrada_padrao("central_estudo"))], [resp(503, json=[1, 2, 3])])
    caso("500-mensagem-objeto", [LANCAR], [resp(500, json={"mensagem": {"a": 1}})])
    caso("500-em-leitura", [("central_resumo", {})], [resp(500, json={"erro": "interno", "mensagem": "Erro interno"})])
    for status in (301, 302, 307):
        caso(f"{status}-escrita", [LANCAR], [resp(status, headers={"Location": "/x"})])
    caso("302-leitura", [("central_catalogo", {})], [resp(302, headers={"Location": "https://central.invalid/"})])
    caso("200-html-escrita", [LANCAR], [resp(200, texto="<html>ok</html>")])
    caso("200-vazio-escrita", [("central_peso", entrada_padrao("central_peso"))], [resp(200)])
    caso("200-lista-escrita", [("central_refeicao", entrada_padrao("central_refeicao"))], [resp(200, json=[])])
    caso("200-html-leitura", [("central_resumo", {})], [resp(200, texto="<html>x</html>")])
    caso("200-lista-leitura", [("central_catalogo", {})], [resp(200, json=[])])
    caso("200-com-bom-utf8", [LANCAR], [resp(200, bytes_b64=base64.b64encode(
        b"\xef\xbb\xbf" + json.dumps({"descricao": "Pão ç", "chave": "k"}).encode()).decode())])
    caso("200-byte-invalido", [LANCAR], [resp(200, bytes_b64=base64.b64encode(b'{"descricao":"\xff"}').decode())])
    # 8. timeout e queda, em escrita e em leitura
    caso("timeout-escrita", [LANCAR], [{"dormir": 11, "status": 200, "json": {}}], esperar={"minimo": 12.0, "limite": 40.0})
    caso("timeout-leitura", [("central_resumo", {})], [{"dormir": 11, "status": 200, "json": {}}], esperar={"minimo": 12.0, "limite": 40.0})
    caso("queda-escrita", [LANCAR], [{"modo": "fechar"}])
    caso("queda-leitura", [("central_catalogo", {})], [{"modo": "fechar"}])
    caso("protocolo-invalido", [("central_peso", entrada_padrao("central_peso"))], [{"modo": "lixo"}])
    caso("corpo-cortado", [("central_resumo", {})], [{"modo": "cortar", "status": 200, "json": {"texto": "x" * 50}}])
    # 9. eco do token
    caso("eco-token-erro", [LANCAR], [resp(500, json={"erro": "x", "mensagem": "Falha ao validar {{AUTH}}"})])
    caso("eco-token-sucesso", [LANCAR], [resp(200, json={"descricao": "ok {{AUTH}}", "chave": "K:1"})])
    caso("eco-token-pedaco", [("central_resumo", {})], [resp(200, json={"texto": "x tok-sintetico-paridade-XYZ y e tok-sint y"})])
    caso("eco-token-aninhado", [("central_resumo", {})], [resp(200, json={"a": {"b": ["{{TOKEN}}"]}})])
    caso("eco-token-texto-json", [("central_resumo", {})], [resp(200, json={"texto": "{\"auth\":\"{{TOKEN}}\"}"})])
    caso("eco-token-consultas", [("central_compras", {})], [resp(200, json={"texto": "eco {{AUTH}}", "itens": [{"descricao": "{{TOKEN}}"}]})])
    # 10. desfazer
    for rotulo, chave in (("pai", "../x"), ("barra", "a/b"), ("ponto", "."), ("pontos", ".."), ("pct", "%2F"), ("unicode", "açaí 😀"),
                          ("espaco", " K:1 ")):
        caso(f"desfazer-chave-{rotulo}", [("central_desfazer", {"chave": chave})])
    caso("desfazer-chave-numerica", [("central_desfazer", {"chave": 5})])
    caso("desfazer-ja-desfeito", [("central_desfazer", {"chave": "K:1"})], [resp(200, json={"descricao": "Despesa X", "jaDesfeito": True})])
    caso("desfazer-ultimo-duas-vezes", [("central_desfazer", {}), ("central_desfazer", {})])
    caso("desfazer-ultimo-incerto-bloqueia", [("central_desfazer", {}), ("central_desfazer", {})], [{"modo": "fechar"}])
    caso("desfazer-ultimo-4xx-nao-bloqueia", [("central_desfazer", {}), ("central_desfazer", {})], [resp(404, json={"mensagem": "Nada a desfazer."})])
    caso("reentrega-do-webhook", [LANCAR, ("central_desfazer", {})], repetir=2)
    # 11. conversas que não são do dono
    caso("outro-contato", [LANCAR], jid=OUTRO, em_ambas_as_rodadas=True)
    caso("grupo", [("central_resumo", {})], jid=GRUPO)
    # 12. carteira, catálogo, resumo, consultas
    caso("carteira-arredondamento", [("central_carteira", {})], [resp(200, json={
        "patrimonio": 1e22, "custo": 0.125, "resultado": -0.0, "resultadoPct": 0.00049999, "desdeUltimoSnapshot": 2.675,
        "dataUltimoSnapshot": "2026-09-30",
        "classes": [{"classe": "RF", "valor": 1234567.891, "percentual": 0.5, "meta": 0.4, "desvio": -0.0004}, None, 1],
        "ativos": [{"codigo": "A", "nome": "A", "classe": "Ações", "valor": 0.005, "resultado": -0.005, "resultadoPct": 0.0005,
                    "preco": 10, "dataPreco": "2026-10-19"}, {}], "desatualizados": ["A", "B"],
        "atualizacao": {"falhas": ["C"], "semTokenBrapi": True}})])
    caso("carteira-int-enorme", [("central_carteira", {})], [{"status": 200, "bytes_b64": base64.b64encode(
        ('{"patrimonio": 1' + "0" * 400 + "}").encode()).decode()}])
    caso("carteira-malformada", [("central_carteira", {})], [resp(200, json={
        "patrimonio": "mil", "resultadoPct": True, "classes": [None, 1, {}], "ativos": [{}, {"codigo": None}]})])
    caso("catalogo-malformado", [("central_catalogo", {})], [resp(200, json={
        "categorias": [1, "x", None, {"nome": None}], "contas": [{}], "modalidades": [None, {"a": 1}, "Corrida"]})])
    caso("catalogo-vazio", [("central_catalogo", {})], [resp(200, json={})])
    caso("resumo-com-tarefas", [("central_resumo", {"escopo": "financas", "data": "2026-10-12"})], [resp(200, json={
        "texto": "Saldo R$ 10,00.", "tarefas": {"atrasadas": 2, "hoje": 1, "itens": [
            {"id": 5, "texto": "Pagar IPVA", "lembrarEm": "2036-05-25T11:00:00Z"},
            {"id": 6, "titulo": "Ligar", "status": "FEITO", "observacao": "urgente"},
            {"id": 7, "texto": "Sem fuso", "lembrarEm": "2026-10-12T09:30:00"},
            {"id": 8, "texto": "Com fuso", "lembrarEm": "2026-10-12T09:30:00+05:30"},
            {"id": 9, "texto": "Ruim", "lembrarEm": "ontem"}, {"id": True, "texto": 5}, "x",
            {"id": 10, "lembrarEm": "20261012T093000"}]}})])
    caso("resumo-sem-texto", [("central_resumo", {})], [resp(200, json={"a": 1, "b": [1, 2.5, "ç"], "c": {"d": None, "e": True}})])
    caso("resumo-escopo-invalido", [("central_resumo", {"escopo": "x"})])
    caso("resumo-lembrar-fora-do-intervalo", [("central_resumo", {})], [resp(200, json={
        "texto": "R", "tarefas": {"itens": [{"id": 1, "texto": "t", "lembrarEm": "0001-01-01T00:00:00Z"}]}})])
    caso("consulta-invalida", [("central_lancamentos", {"ano": 1999}), ("central_lancamentos", {"competencia": "2026-13"}),
                               ("central_saude", {"data": "2026-02-30"}), ("central_lancamentos", {"tipo": "x"}),
                               ("central_lancamentos", {"busca": "a\nb"}), ("central_proventos", {"mes": 13}),
                               ("central_metas", {"x": 1}), ("central_metas", {"Ano": 1})])
    caso("consulta-com-todos-os-parametros", [("central_lancamentos", {"limite": 50, "tipo": "despesa", "categoria": "Transporte",
                                                                       "ano": "2026", "busca": "uber", "competencia": "2026-09"})])
    caso("dados-acima-de-6000", [("central_compras", {})], [resp(200, json={"texto": "T", "itens": ["😀" * 50] * 120})])
    caso("dados-so-texto", [("central_compras", {})], [resp(200, json={"texto": "Só o texto"})])
    caso("dados-sem-nada", [("central_compras", {})], [resp(200, json={})])
    caso("consulta-erro-400", [("central_proventos", {"mes": 3})], [resp(400, json={"erro": "dados_invalidos", "mensagem": "mes inválido"})])
    caso("argumento-conversa", [("central_resumo", {"conversa": "x"}), ("central_lancar", {"conversa": "x", "tipo": "DESPESA"})])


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


ULTIMAS_VIOLACOES: list = []


def pedidos_da_central() -> list:
    saida = pn.pedir(PORTA_CENTRAL, "GET", "/_controle/pedidos?limpar=1")[1]
    chaves = ("metodo", "alvo", "authorization", "idempotency_key", "content_type", "content_length", "corpo_b64")
    pedidos = [{k: p[k] for k in chaves} for p in saida["pedidos"]]
    ULTIMAS_VIOLACOES[:] = validar_pedidos(pedidos)
    return pedidos


def pedidos_da_evolution() -> dict:
    envios = []
    for p in pn.controle("GET", "pedidos?limpar=1"):
        if p.get("rota") == "sendtext":
            envios.append(normalizar({k: p[k] for k in ("metodo", "caminho", "corpo", "apikey_ok")}))
    return {"sendtext": envios}


def banco(db: Path) -> dict:
    c = sqlite3.connect(db, timeout=15)
    try:
        q = lambda sql: [[repr(v) if isinstance(v, float) else v for v in r] for r in c.execute(sql)]
        return normalizar({
            "mensagem": q("SELECT conversa_id, papel, autor_jid, autor_nome, conteudo FROM mensagem ORDER BY id"),
            "mensagem_enviada": q("SELECT numero_id, wa_msg_id, conversa_id FROM mensagem_enviada ORDER BY wa_msg_id"),
            "uso": q("SELECT conversa_id, jid, agente_id, modelo, tipo, tokens_entrada, tokens_cache_lido, tokens_cache_gravado, "
                     "tokens_saida, buscas_web, custo_usd FROM uso ORDER BY id"),
        })
    finally:
        c.close()


def msg(instancia, jid, msg_id, texto, participant=None, push="Fulano"):
    key = {"remoteJid": jid, "fromMe": False, "id": msg_id}
    if participant:
        key["participant"] = participant
    data = {"key": key, "pushName": push, "messageTimestamp": 1700000000, "message": {"conversation": texto},
            "messageType": "conversation"}
    return {"event": "messages.upsert", "instance": instancia, "data": data}


def pedir_cru(porta: int, caminho: str, corpo):
    """O POST do webhook, devolvendo o corpo da resposta como texto (sem ler o JSON): é o texto cru que se compara."""
    con = http.client.HTTPConnection("127.0.0.1", porta, timeout=30)
    try:
        con.request("POST", caminho, body=json.dumps(corpo).encode(), headers={"Content-Type": "application/json"})
        r = con.getresponse()
        return r.status, r.read().decode("utf-8", errors="replace")
    finally:
        con.close()


# --- banco semeado ---

def semear(db: Path):
    pn.semear(db)  # agentes e serviços 101 e 102
    agora = "2026-10-01T08:00:00"
    c = sqlite3.connect(db, timeout=15)
    try:
        c.execute("UPDATE numero SET telefone = ? WHERE instancia = ?", (TEL_BOT, "teste"))
        t = c.execute("SELECT id FROM numero WHERE instancia = ?", ("teste",)).fetchone()[0]
        c.execute("INSERT INTO agente (id, nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) "
                  "VALUES (201,'central',?,?,?,1,?,?)", ("Você é o assistente da paridade.", "claude-sonnet-5", '["central"]', agora, agora))
        existe = c.execute("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?", (t, DONO)).fetchone()
        if existe:
            c.execute("UPDATE conversa SET destino_tipo = 'AGENTE', destino_id = 201 WHERE id = ?", (existe[0],))
        else:
            c.execute("INSERT INTO conversa (numero_id, jid, tipo_jid, autorizada, responder_sempre, destino_tipo, destino_id, criada_em) "
                      "VALUES (?,?,?,1,0,'AGENTE',201,?)", (t, DONO, "individual", agora))
        for jid, tipo, sempre in ((OUTRO, "individual", 0), (GRUPO, "grupo", 1)):
            c.execute("INSERT INTO conversa (numero_id, jid, tipo_jid, autorizada, responder_sempre, destino_tipo, destino_id, criada_em) "
                      "VALUES (?,?,?,1,?,'AGENTE',201,?)", (t, jid, tipo, sempre, agora))
        c.commit()
    finally:
        c.close()


def instalar_na_falsa():
    pn.pedir(pn.PORTA_FALSA, "PUT", "/_controle/instancias", {
        "teste": {"state": "open", "ownerJid": f"{TEL_BOT}@s.whatsapp.net", "token": "t1"}})


class Lado:
    def __init__(self, nome, porta, db):
        self.nome, self.porta, self.db = nome, porta, db
        self.casos: list[dict] = []

    def estado(self):
        return (json.dumps(banco(self.db), sort_keys=True), len(pn.pedir(PORTA_ANTHROPIC, "GET", "/_controle/pedidos")[1]),
                len(pn.controle("GET", "pedidos")), len(pn.pedir(PORTA_CENTRAL, "GET", "/_controle/pedidos")[1]["pedidos"]))

    def esperar(self, minimo=1.0, quieto=1.0, limite=25.0):
        """Espera o processamento em segundo plano: pelo menos `minimo` e até o banco e as falsas ficarem quietos."""
        t0 = time.time()
        time.sleep(minimo)
        ultimo, desde = None, time.time()
        while time.time() - t0 < limite:
            atual = self.estado()
            if atual != ultimo:
                ultimo, desde = atual, time.time()
            elif time.time() - desde >= quieto:
                return
            time.sleep(0.2)

    def rodar(self, c: dict):
        pn.pedir(PORTA_CENTRAL, "PUT", "/_controle/roteiro", c["central"])
        corpo = msg("teste", c["jid"], f"PAR-{c['nome']}", f"{c['texto']} #caso:central-{c['nome']}",
                    participant=MEMBRO if c["jid"] == GRUPO else None)
        url = f"/webhook/evolution/teste/{quote(token_de('teste'), safe='')}"
        respostas = [pedir_cru(self.porta, url, corpo) for _ in range(c["repetir"])]
        self.esperar(**c["esperar"])
        self.casos.append({"nome": c["nome"], "webhook": respostas, "anthropic": pedidos_da_anthropic(), "central": pedidos_da_central(),
                           "evolution": pedidos_da_evolution(), "banco": banco(self.db),
                           "violacoes": list(ULTIMAS_VIOLACOES)})


def canonico(o) -> str:
    return json.dumps(o, sort_keys=True, ensure_ascii=False)


def resumir_anthropic(va: list, vb: list):
    """Só o que difere, por pedido: o tools e o system são enormes."""
    pares = [(p, q) for p, q in zip(va, vb) if canonico(p) != canonico(q)]
    def so_o_que_difere(p, q):
        saida = {c: p["corpo"].get(c) for c in sorted(p["corpo"]) if canonico(p["corpo"].get(c)) != canonico(q["corpo"].get(c))}
        return {c: (v if c == "messages" else "...") for c, v in saida.items()}
    return [so_o_que_difere(p, q) for p, q in pares], [so_o_que_difere(q, p) for p, q in pares]


def comparar(a: Lado, b: Lado) -> int:
    dif = 0
    if [x["nome"] for x in a.casos] != [x["nome"] for x in b.casos]:
        print("DIFERENTE: as sequências não têm os mesmos casos")
        return 1
    for x, y in zip(a.casos, b.casos):
        partes = [k for k in ("webhook", "anthropic", "central", "evolution", "banco") if canonico(x[k]) != canonico(y[k])]
        marca = "ok" if not partes and not x["violacoes"] and not y["violacoes"] else "DIFERENTE(" + ",".join(partes + (["contrato"] if x["violacoes"] or y["violacoes"] else [])) + ")"
        print(f"  {marca:<28} {x['nome']}  [central={len(x['central'])}/{len(y['central'])} anthropic={len(x['anthropic'])}/{len(y['anthropic'])}]")
        for lado in (a, b):
            for v in (x if lado is a else y)["violacoes"]:
                dif += 1
                print(f"      CONTRATO {lado.nome}: {v}")
        for k in partes:
            dif += 1
            va, vb = x[k], y[k]
            if k == "banco":
                va = {t: v for t, v in x[k].items() if canonico(v) != canonico(y[k][t])}
                vb = {t: y[k][t] for t in va}
                va = {t: v[-6:] for t, v in va.items()}
                vb = {t: v[-6:] for t, v in vb.items()}
            elif k == "anthropic" and not DETALHES:
                va, vb = resumir_anthropic(va, vb)
            print(f"      {a.nome}.{k}: {json.dumps(va, ensure_ascii=False)[:1600]}")
            print(f"      {b.nome}.{k}: {json.dumps(vb, ensure_ascii=False)[:1600]}")
    return dif


def rodar_lado(lado: str, rodada: str, base: Path, jar, token: str, todos: bool):
    db = base.with_name(f"{base.stem}-{rodada or 'vazio'}-{lado}.db")
    pn.apagar_banco(db)
    p, _ = pn.subir("python", "PESSOAL", db, jar, db.with_suffix(".migracao.log"), token)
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
    pn.pedir(PORTA_CENTRAL, "POST", "/_controle/reset")
    instalar_na_falsa()
    p, porta = pn.subir(lado, "PESSOAL", db, jar, db.with_suffix(".log"), token)
    try:
        time.sleep(2.0)
        pn.controle("GET", "pedidos?limpar=1")
        pedidos_da_anthropic()
        pedidos_da_central()
        l = Lado(lado, porta, db)
        for c in CASOS:
            if todos or c["ambas"]:
                l.rodar(c)
        return l
    finally:
        pn.parar(p)


def antes_de_subir():
    """O contrato e os schemas: o mesmo nos dois repos, e o da D3."""
    def sha(p):
        return hashlib.sha256(Path(p).read_bytes()).hexdigest()
    do_java = pn.REPO_JAVA / "docs" / "contrato" / "integracao-openapi.json"
    do_python = RAIZ_PYTHON / "docs" / "contrato" / "integracao-openapi.json"
    if sha(do_java) != sha(do_python) or sha(do_java) != SHA_OPENAPI:
        sys.exit("Recusado: docs/contrato/integracao-openapi.json difere entre os repos ou não é o da D3 (SHA-256). Nenhum lado foi subido.")
    print("contrato: SHA-256 igual nos dois repos", sha(do_java)[:16])
    # O recurso do Java tem as 37 desde a 11c: todas as partes conferem as 37
    r = subprocess.run([sys.executable, "-I", str(Path(__file__).resolve().parent / "exportar_ferramentas_central.py"), "conferir",
                        "--raiz-python", str(RAIZ_PYTHON)],
                       capture_output=True, text=True, encoding="utf-8")
    print("ferramentas:", (r.stdout or r.stderr).strip())
    if r.returncode != 0:
        sys.exit("Recusado: o recurso central/ferramentas.json do Java não é o que o Python exporta. Nenhum lado foi subido.")


def portas_escutando() -> list:
    abertas = []
    for porta in range(FAIXA[0], FAIXA[1] + 1):
        s = socket.socket()
        s.settimeout(0.05)
        if s.connect_ex(("127.0.0.1", porta)) == 0:
            abertas.append(porta)
        s.close()
    return abertas



# --- parte b (spec 11b): as ferramentas de pendência e de revisão, e as rotinas de fundo ---

def exigir_a_janela_das_revisoes():
    """D13: a janela das revisões usa a hora real nos dois processos; fora dela (e sem folga para a rodada), recusa em vez de pular."""
    from datetime import datetime, timedelta
    from zoneinfo import ZoneInfo
    agora = datetime.now(ZoneInfo("America/Sao_Paulo"))
    fim = agora.replace(hour=22, minute=0, second=0, microsecond=0)
    if not (8 <= agora.hour < 22) or fim - agora < timedelta(minutes=20):
        sys.exit(f"Recusado: agora são {agora:%H:%M} em São Paulo. A parte b só roda entre 08:00 e 21:39 (a janela das revisões é das "
                 "08:00 às 21:59 e a rodada leva ~12 min nos dois lados); rode de novo dentro dela. Nenhum lado foi subido.")


def definir_casos_b():
    CASOS.clear()
    criar = lambda **kw: ("central_pendencia_criar", kw)
    caso("b-criar-minimo", [criar(titulo="Pagar IPVA")])
    caso("b-criar-completo", [criar(titulo=" Pagar IPVA ", observacao=" cota única ", prazo="2036-05-25", prioridade=" alta ",
                                    lembrar_em="2036-05-25T08:00")])
    for rotulo, valor in (("sem-fuso", "2036-05-25T08:00"), ("com-fuso", "2036-05-25T08:00:00-03:00"), ("utc-espaco", "2036-05-25 11:00:00Z"),
                          ("fracao", "2036-05-25T08:00:00.5+05:30"), ("espacos", " 2036-05-25T08:00:00-03:00 "),
                          ("segundos", "2036-05-25T08:00:30")):
        caso(f"b-criar-lembrar-{rotulo}", [criar(titulo="Ligar", lembrar_em=valor)])
    caso("b-criar-erros-locais", [
        criar(), criar(titulo=""), criar(titulo="   "), criar(titulo=5), criar(titulo="a\nb"), criar(titulo="a\u2028b"),
        criar(titulo="a\x07b"), criar(titulo="x" * 201), criar(titulo="😀" * 101), criar(titulo="X", observacao="y" * 1001),
        criar(titulo="X", observacao=5), criar(titulo="X", prioridade="urgente"), criar(titulo="X", prioridade=7),
        criar(titulo="X", prazo="2026-02-30"), criar(titulo="X", prazo="amanhã"), criar(titulo="X", lembrar_em="2020-01-01T08:00"),
        criar(titulo="X", lembrar_em="2026-10-22T08:00:00+19:00"), criar(titulo="X", lembrar_em="amanhã 8h"),
        criar(titulo="X", lembrar_em="2036-13-01T08:00"), criar(titulo="X", lembrar_em=20360525), criar(titulo="X", extra=1)])
    caso("b-criar-no-limite", [criar(titulo="😀" * 100, observacao="o" * 1000)])
    caso("b-criar-409", [criar(titulo="Pagar IPVA")], [resp(409, json={"erro": "chave_reutilizada", "mensagem": "x", "original": {
        "descricao": "Pagar IPVA", "chave": "PAR-b-criar-409:1", "id": 7}})])
    caso("b-criar-replay", [criar(titulo="Pagar IPVA")], [resp(200, headers={"Idempotent-Replay": "true"},
                                                                 json={"descricao": "Pagar IPVA", "chave": "OUTRA:1", "id": 7})])
    caso("b-criar-422-rn101", [criar(titulo="Pagar IPVA")], [resp(422, json={"erro": "regra_negocio", "mensagem": "Título obrigatório.",
                                                                                  "codigo": "RN-101"})])
    caso("b-criar-500-e-retentativa", [criar(titulo="Pagar IPVA"), criar(titulo="Pagar IPVA")], [resp(500, json={"erro": "interno"})])
    caso("b-criar-sem-id", [criar(titulo="Pagar IPVA")], [resp(200, json={"descricao": "Pagar IPVA", "chave": "K:1", "id": "7"})])
    caso("b-listar", [("central_pendencias", {}), ("central_pendencias", {"status": " a fazer "}), ("central_pendencias", {"status": "FEITO"}),
                      ("central_pendencias", {"status": "todas", "ate": "2026-12-31"}), ("central_pendencias", {"status": "pendente"}),
                      ("central_pendencias", {"ate": "2026-02-30"}), ("central_pendencias", {"status": ""})])
    itens = [{"id": i, "titulo": f"Tarefa {i}", "texto": f"Tarefa {i}" if i % 2 else "", "status": "FEITO" if i % 7 == 0 else "A_FAZER",
              "observacao": "obs" if i % 3 == 0 else None, "lembrarEm": "2036-05-25T11:00:00Z" if i % 5 == 0 else None}
             for i in range(1, 52)]
    caso("b-listar-51-itens", [("central_pendencias", {})], [resp(200, json={"texto": "Pendências", "itens": itens})])
    caso("b-listar-sem-texto", [("central_pendencias", {})], [resp(200, json={"itens": [{"id": 1, "lembrarEm": "ontem"}, "x", {"id": True}]})])
    caso("b-concluir-reabrir", [("central_pendencia_concluir", {"id": 7}), ("central_pendencia_reabrir", {"id": "7"}),
                                ("central_pendencia_concluir", {"id": 7.0}), ("central_pendencia_reabrir", {"id": 7})])
    caso("b-id-invalido", [("central_pendencia_concluir", {"id": v}) for v in (0, -1, 1.5, "abc", True, 2 ** 63, None)]
         + [("central_pendencia_reabrir", {})])
    caso("b-concluir-409", [("central_pendencia_concluir", {"id": 7})], [resp(409, json={"erro": "chave_reutilizada", "original": {
        "descricao": "Feita", "chave": "K:1"}})])
    caso("b-reabrir-replay", [("central_pendencia_reabrir", {"id": 7})], [resp(200, headers={"Idempotent-Replay": "true"},
                                                                              json={"descricao": "Reaberta", "chave": "K:2"})])
    caso("b-concluir-404", [("central_pendencia_concluir", {"id": 99})], [resp(404, json={"erro": "nao_encontrada", "mensagem": "Sem pendência."})])
    caso("b-concluir-operacao-nova", [("central_pendencia_concluir", {"id": 7})], [resp(200, json={"descricao": "Feita", "chave": "K:3",
                                                                                                 "operacao": "NOVA", "id": 7})])
    caso("b-concluir-500-e-retentativa", [("central_pendencia_concluir", {"id": 7}), ("central_pendencia_concluir", {"id": 7})],
         [resp(500, json={"erro": "interno"})])
    texto_longo = ("Revisão de setembro: " + "😀 receitas e despesas. " * 60)[:1500]
    caso("b-revisao-padrao", [("central_revisao", {})])
    caso("b-revisao-mes", [("central_revisao", {"competencia": "2026-09"})], [resp(200, json={"competencia": "2026-09", "texto": texto_longo})])
    caso("b-revisao-espaco", [("central_revisao", {"competencia": " 2026-09 "}), ("central_revisao", {"competencia": "   "})])
    caso("b-revisao-inexistente", [("central_revisao", {"competencia": "2026-09"})],
         [resp(404, json={"erro": "revisao_inexistente", "mensagem": "Mês não fechado."})])
    caso("b-revisao-404-outro", [("central_revisao", {"competencia": "2026-09"})], [resp(404, json={"erro": "x"})])
    caso("b-revisao-erro-500", [("central_revisao", {"competencia": "2026-09"})], [resp(500, json={"erro": "interno", "mensagem": "Falhou"})])
    caso("b-revisao-sem-texto", [("central_revisao", {"competencia": "2026-09"})], [resp(200, json={"competencia": "2026-09"})])
    caso("b-revisao-invalida", [("central_revisao", {"competencia": c}) for c in ("2026-13", "2026-9", "../x", 202609, True)])
    caso("b-eco-do-token", [criar(titulo="Pagar IPVA")], [resp(500, json={"erro": "x", "mensagem": "Falha ao validar {{AUTH}}"})])
    caso("b-fora-do-dono", [criar(titulo="Pagar IPVA"), ("central_pendencias", {}), ("central_revisao", {})], jid=OUTRO)


def lembrete(id_, texto, quando, **extra):
    return {"id": id_, "titulo": f"Pendência {id_}", "texto": texto, "lembrarEm": quando, "status": "A_FAZER", "prioridade": "ALTA",
            "atrasada": False, **extra}


def revisao(competencia, gerada, texto, **extra):
    return {"competencia": competencia, "atualizada": False, "texto": texto, "dados": {"saldo": 1800}, "geradaEm": gerada,
            "enviadaEm": None, **extra}


def cenario_das_rotinas() -> dict:
    """D13: 13 lembretes (dois iguais em formatos diferentes, um sem id, um ilegível, um que a Evolution recusa, um que fica em
    silêncio, as marcações com 404 e 500 e um além do limite de 10 por hora) e 7 revisões fora de ordem (uma sem texto e uma com
    competência inválida; só 3 saem por consulta)."""
    g = "2026-10-01T15:00:00Z"
    lembretes = [
        lembrete(1, "Pagar IPVA", "2026-10-18T11:00:00Z", observacao="cota única"),
        lembrete(2, "Renovar CNH", "2026-10-18T08:00:00-03:00"),
        lembrete(2, "Renovar CNH", "2026-10-18T11:00:00Z"),
        {"titulo": "Sem id", "lembrarEm": "2026-10-18T11:00:00Z", "status": "A_FAZER"},
        lembrete(4, "Ligar para o dentista", "amanhã cedo"),
        lembrete(5, "Recusado pela Evolution", "2026-10-18T11:00:00Z"),
        lembrete(6, "Silêncio da Evolution", "2026-10-18T11:00:00Z"),
        lembrete(7, "Marcação com 404", "2026-10-18T11:05:00"),
        lembrete(8, "Marcação com 500", "2026-10-18T11:10:00Z"),
        lembrete(9, "Comprar presente 😀", "2026-10-18T11:15:00Z", observacao="linha 1\nlinha 2"),
        lembrete(10, "Pagar o aluguel", "2026-10-18T11:20:00Z"),
        lembrete(11, "Ligar para o contador", "2026-10-18T11:25:00Z"),
        lembrete(12, "Além do limite da hora", "2026-10-18T11:30:00Z"),
    ]
    revisoes = [
        revisao("2026-09", g, "Revisão de setembro: saldo R$ 1.800,00."),
        revisao("2026-07", "2026-08-01T15:00:00Z", "Revisão de julho: saldo R$ 900,00."),
        revisao("2026-08", "2026-09-01T15:00:00Z", "   "),
        revisao("2026-06", "2026-07-01T15:00:00Z", "Revisão de junho: saldo R$ 700,00."),
        revisao("2026-10", "2026-10-02T15:00:00Z", "Revisão de outubro: saldo R$ 2.000,00."),
        revisao("2026-05", "2026-06-01T15:00:00Z", "Revisão de maio: saldo R$ 500,00."),
        {"competencia": "2026-9", "geradaEm": g, "texto": "Competência inválida"},
    ]
    return {"central": {"lembretes": lembretes, "revisoes": revisoes, "marcar404": [7], "marcar500": [8], "enviada404": ["2026-06"]},
            # o resultado de cada sendText, em ordem: o 4º (id 5) é recusado e o 5º (id 6) fica em silêncio
            "envios": ["ok", "ok", "ok", "400", "timeout"]}


def banco_das_rotinas(db: Path) -> dict:
    c = sqlite3.connect(db, timeout=15)
    try:
        q = lambda sql: [list(r) for r in c.execute(sql)]
        return {
            "central_lembrete": q("SELECT pendencia_id, lembrar_em, conversa_id, reservado_em IS NOT NULL, enviado_em IS NOT NULL, "
                                  "marcado_em IS NOT NULL FROM central_lembrete ORDER BY pendencia_id, lembrar_em"),
            "central_revisao": q("SELECT competencia, gerada_em, conversa_id, reservado_em IS NOT NULL, enviado_em IS NOT NULL, "
                                 "marcado_em IS NOT NULL FROM central_revisao ORDER BY competencia, gerada_em"),
            "mensagem_enviada": q("SELECT numero_id, wa_msg_id, conversa_id FROM mensagem_enviada ORDER BY wa_msg_id"),
        }
    finally:
        c.close()


PREFIXOS_DAS_ROTINAS = ("Lembrete", "Revisão", "Revisões")
LINHA_DO_PYTHON = re.compile(r"^WARNING:[^:]+:(.*)$")
LINHA_DO_JAVA = re.compile(r"^\S+\s+WARN\s+\d+ --- \[.*?\]\s+\S+\s*: (.*)$")


def avisos_das_rotinas(log: Path) -> list:
    """Os WARNINGs das rotinas, por texto e sem horário (o log do Python é ``WARNING:<logger>:<msg>``; o do Java, o do Spring)."""
    avisos = []
    for linha in log.read_bytes().decode("utf-8", errors="replace").splitlines():
        achou = LINHA_DO_PYTHON.match(linha) or LINHA_DO_JAVA.match(linha)
        if achou and achou.group(1).startswith(PREFIXOS_DAS_ROTINAS):
            avisos.append(achou.group(1))
    return avisos


def contagem_na_central(caminho_final: str) -> int:
    pedidos = pn.pedir(PORTA_CENTRAL, "GET", "/_controle/pedidos")[1]["pedidos"]
    return sum(1 for p in pedidos if p["metodo"] == "GET" and p["alvo"].split("?")[0].endswith(caminho_final))


def esperar_as_voltas(limite: float = 330.0):
    """Duas voltas dos lembretes (~140 s: o laço espera 60 s ANTES de cada volta, e a primeira leva ~17 s no silêncio da Evolution) e,
    depois da segunda, o sistema quieto por 10 s."""
    inicio = time.time()
    while time.time() - inicio < limite and contagem_na_central("/pendencias/lembretes") < 2:
        time.sleep(2)
    else:
        if contagem_na_central("/pendencias/lembretes") < 2:
            sys.exit("A segunda volta dos lembretes não veio no prazo: a paridade não passa assim.")
    ultimo, desde = None, time.time()
    while time.time() - desde < 10:
        atual = (len(pn.pedir(PORTA_CENTRAL, "GET", "/_controle/pedidos")[1]["pedidos"]), len(pn.controle("GET", "pedidos")))
        if atual != ultimo:
            ultimo, desde = atual, time.time()
        time.sleep(0.5)


def rodar_lado_rotinas(lado: str, base: Path, jar, token: str) -> dict:
    db = base.with_name(f"{base.stem}-rotinas-{lado}.db")
    pn.apagar_banco(db)
    p, _ = pn.subir("python", "PESSOAL", db, jar, db.with_suffix(".migracao.log"), token)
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
    pn.pedir(PORTA_CENTRAL, "POST", "/_controle/reset")
    instalar_na_falsa()
    cenario = cenario_das_rotinas()
    pn.pedir(PORTA_CENTRAL, "PUT", "/_controle/rotinas", cenario["central"])
    pn.controle("PUT", "envios", cenario["envios"])
    log = db.with_suffix(".log")
    p, _ = pn.subir(lado, "PESSOAL", db, jar, log, token)
    try:
        esperar_as_voltas()
    finally:
        pn.parar(p)
    central = pedidos_da_central()
    violacoes = list(ULTIMAS_VIOLACOES)
    return {"nome": lado, "central": central, "violacoes": violacoes, "evolution": pedidos_da_evolution(),
            "banco": banco_das_rotinas(db), "avisos": avisos_das_rotinas(log)}


def comparar_rotinas(a: dict, b: dict) -> int:
    dif = 0
    for k in ("central", "evolution", "banco", "avisos"):
        igual = canonico(a[k]) == canonico(b[k])
        print(f"  {'ok' if igual else 'DIFERENTE':<10} rotinas.{k}", end="")
        if k == "central":
            print(f"  [pedidos à Central: {len(a[k])}/{len(b[k])}]", end="")
        elif k == "evolution":
            print(f"  [sendText: {len(a[k]['sendtext'])}/{len(b[k]['sendtext'])}]", end="")
        elif k == "avisos":
            print(f"  [WARNINGs: {len(a[k])}/{len(b[k])}]", end="")
        print()
        if not igual:
            dif += 1
            if isinstance(a[k], dict):
                for t in a[k]:
                    if canonico(a[k][t]) != canonico(b[k][t]):
                        print(f"      {a['nome']}.{t}: {json.dumps(a[k][t], ensure_ascii=False)[:1800]}")
                        print(f"      {b['nome']}.{t}: {json.dumps(b[k][t], ensure_ascii=False)[:1800]}")
            else:
                print(f"      {a['nome']}: {json.dumps(a[k], ensure_ascii=False)[:2400]}")
                print(f"      {b['nome']}: {json.dumps(b[k], ensure_ascii=False)[:2400]}")
    for lado in (a, b):
        for v in lado["violacoes"]:
            dif += 1
            print(f"      CONTRATO {lado['nome']}: {v}")
    return dif


def main_b(args):
    exigir_a_janela_das_revisoes()
    global NUMERO_DA_RODADA, DETALHES
    DETALHES = args.detalhes
    base = Path(args.db or r"C:\Temp\par11b\par.db")
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        padrao = Path(r"C:\Temp\par11b\app.jar")
        jar = Path(args.jar) if args.jar else (padrao if padrao.exists() else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None))
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests e copie para C:\\Temp\\par11b\\app.jar, ou passe --jar.")
    antes_de_subir()
    carregar_contrato()
    definir_casos_b()
    montar_anthropic()
    agora = int(time.time())
    token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")
    evolution = evolution_falsa.iniciar(pn.PORTA_FALSA)
    anthropic = anthropic_falsa.Servidor(("127.0.0.1", PORTA_ANTHROPIC), anthropic_falsa.Manipulador)
    anthropic.daemon_threads = True
    threading.Thread(target=anthropic.serve_forever, daemon=True).start()
    central = central_falsa.iniciar(PORTA_CENTRAL)
    atexit.register(evolution.server_close)
    total = 0
    NUMERO_DA_RODADA = DONO_NUMERO
    print(f"=== ferramentas pelo laço (CENTRAL_NUMERO={DONO_NUMERO!r}) ===")
    a = rodar_lado("python", "b", base, jar, token, True)
    b = rodar_lado("python" if args.so_python else "java", "b", base.with_name(base.stem + "-b.db"), jar, token, True)
    b.nome = "python2" if args.so_python else "java"
    total += comparar(a, b)
    for lado in (a, b):
        print(f"  pedidos à Central falsa, {lado.nome}: {sum(len(x['central']) for x in lado.casos)}")
    print("=== rotinas dos lembretes e das revisões (cada lado sobe sozinho; ~3 min por lado) ===")
    ra = rodar_lado_rotinas("python", base, jar, token)
    rb = rodar_lado_rotinas("python" if args.so_python else "java", base.with_name(base.stem + "-b.db"), jar, token)
    rb["nome"] = "python2" if args.so_python else "java"
    total += comparar_rotinas(ra, rb)
    for lado in (ra, rb):
        print(f"  pedidos à Central falsa, {lado['nome']}: {len(lado['central'])}; sendText: {len(lado['evolution']['sendtext'])}; "
              f"WARNINGs das rotinas: {len(lado['avisos'])}")
    for s in (evolution, anthropic, central):
        s.shutdown()
        s.server_close()
    print(f"Pedidos à Central falsa validados contra o contrato (os dois lados, ferramentas e rotinas): {VALIDADOS}")
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print(f"Portas {FAIXA[0]}-{FAIXA[1]} ainda escutando:", portas_escutando() or "nenhuma")


# --- parte c (spec 11c): gastos fixos, edições do dia a dia e investimentos ---

NOVAS = ["central_contas", "central_conta_ajustar", "central_conta_encerrar", "central_lancamento_editar", "central_lancamento_excluir",
         "central_pendencia_editar", "central_conta_criar", "central_compra_comprar", "central_movimentacao_lancar",
         "central_movimentacoes", "central_movimentacao_editar", "central_movimentacao_excluir", "central_saldo_manual",
         "central_snapshot", "central_simular_aporte", "central_independencia"]
# Os exemplos do test_qa_central.py (ARGS) para as 16 novas
ARGS_C = {
    "central_contas": {"competencia": "2026-11"}, "central_conta_ajustar": {"conta": "luz", "valor": "280,50"},
    "central_conta_encerrar": {"conta": "academia", "aPartirDe": "2026-12"}, "central_lancamento_editar": {"id": 12, "valor": "152,30"},
    "central_lancamento_excluir": {"id": 12}, "central_pendencia_editar": {"id": 7, "prazo": "2026-11-28"},
    "central_conta_criar": {"nome": "Internet", "valor": "119,90", "categoria": "Moradia"},
    "central_compra_comprar": {"id": 3, "valorPago": "3.200"},
    "central_movimentacao_lancar": {"tipo": "COMPRA", "ativo": "BBAS3", "quantidade": "10", "precoUnitario": "27,50"},
    "central_movimentacoes": {"ativo": "BBAS3", "desde": "2026-01-01", "tipo": "COMPRA", "limite": 20},
    "central_movimentacao_editar": {"id": 31, "precoUnitario": "27,80"}, "central_movimentacao_excluir": {"id": 31},
    "central_saldo_manual": {"ativo": "CDB Inter", "valor": "32.450"}, "central_snapshot": {},
    "central_simular_aporte": {"valor": "3.000"}, "central_independencia": {},
}
PASSADO, FUTURO, LEMBRETE_FUTURO = "2020-01-15", "2099-01-15", "2099-01-15T08:00"
HOJE_SP = datetime.now(ZoneInfo("America/Sao_Paulo")).date()


def definir_casos_c():
    CASOS.clear()
    hoje, mes = HOJE_SP.isoformat(), HOJE_SP.strftime("%Y-%m")
    mov = ("central_movimentacao_lancar", ARGS_C["central_movimentacao_lancar"])
    # 1. sucesso das 16
    for n in NOVAS:
        caso(f"c-sucesso-{n}", [(n, ARGS_C[n])])
    # 2. padrões: omitidos e explícitos equivalentes (depois de um 500 o par reusa a chave; o que a falsa vê tem que ser igual)
    pend = [resp(500, json={"erro": "interno", "mensagem": "Erro interno"})]
    caso("c-padrao-ajustar", [("central_conta_ajustar", {"conta": "luz", "valor": "2.300"}),
                              ("central_conta_ajustar", {"conta": "luz", "valor": "2300", "aPartirDe": mes, "escopo": "daqui_em_diante"})], pend)
    caso("c-padrao-criar", [("central_conta_criar", {"nome": "Internet", "valor": "119,90", "categoria": "Moradia"}),
                            ("central_conta_criar", {"nome": "Internet", "valor": "119.9", "categoria": "Moradia", "aPartirDe": mes,
                                                     "recorrente": None})], pend)
    caso("c-padrao-comprar", [("central_compra_comprar", {"id": 3, "valorPago": "3.200"}),
                              ("central_compra_comprar", {"id": "3", "valorPago": 3200, "dataCompra": hoje})], pend)
    caso("c-padrao-movimentacao", [("central_movimentacao_lancar", {"tipo": "compra", "ativo": "bbas3", "quantidade": "10", "precoUnitario": "27,5"}),
                                   ("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "BBAS3", "quantidade": 10, "precoUnitario": 27.5,
                                                                    "data": hoje})], pend)
    caso("c-padrao-saldo-e-snapshot", [("central_saldo_manual", {"ativo": "CDB Inter", "valor": "1.000"}),
                                       ("central_saldo_manual", {"ativo": "CDB Inter", "valor": 1000, "data": hoje}),
                                       ("central_snapshot", {}), ("central_snapshot", {"data": hoje, "atualizarCotacoes": True}),
                                       ("central_snapshot", {"atualizarCotacoes": False})])
    # 3. várias escritas
    caso("c-duas-escritas-na-mesma-resposta", [("central_conta_ajustar", ARGS_C["central_conta_ajustar"]),
                                               ("central_lancamento_editar", ARGS_C["central_lancamento_editar"])], juntas=True)
    caso("c-patch-e-delete-no-mesmo-id", [("central_lancamento_editar", {"id": 12, "valor": "10"}), ("central_lancamento_excluir", {"id": 12}),
                                          ("central_movimentacao_editar", {"id": 12, "obs": "x"}), ("central_movimentacao_excluir", {"id": 12})])
    caso("c-saldo-zero-em-qualquer-grafia", [("central_saldo_manual", {"ativo": "CDB Inter", "valor": v}) for v in ("0", "0,00", "R$ 0", 0, 0.0)])
    caso("c-escrita-leitura-escrita", [("central_conta_ajustar", ARGS_C["central_conta_ajustar"]), ("central_contas", {}),
                                       ("central_snapshot", {})])
    # 4. limpar
    caso("c-limpar", [("central_lancamento_editar", {"id": 12, "limpar": ["obs", "formaPagamento"]}),
                      ("central_lancamento_editar", {"id": 12, "limpar": "obs", "valor": "5"}),
                      ("central_lancamento_editar", {"id": 12, "limpar": [" obs ", "", "obs"]}),
                      ("central_pendencia_editar", {"id": 7, "limpar": ["observacao", "prazo", "lembrarEm"], "titulo": "X"}),
                      ("central_movimentacao_editar", {"id": 31, "limpar": ["taxas", "obs"], "valor": "10"}),
                      ("central_lancamento_editar", {"id": 12, "limpar": ["   "]})])
    caso("c-limpar-em-conflito-e-invalido", [("central_lancamento_editar", {"id": 12, "obs": "x", "limpar": ["obs"]}),
                                             ("central_lancamento_editar", {"id": 12, "limpar": ["valor"]}),
                                             ("central_lancamento_editar", {"id": 12, "limpar": [1]}),
                                             ("central_lancamento_editar", {"id": 12, "limpar": {"a": 1}}),
                                             ("central_movimentacao_editar", {"id": 31, "limpar": ["prazo"]}),
                                             ("central_pendencia_editar", {"id": 7, "limpar": ["obs"]})])
    # 5. recusas locais, uma por regra
    caso("c-recusa-id", [("central_lancamento_excluir", {"id": v}) for v in (0, -1, True, 1.5, "1/../2", "abc", 2 ** 63, None)]
         + [("central_lancamento_excluir", {"id": v}) for v in (" 12 ", 12.0, 2 ** 63 - 1)]
         + [("central_movimentacao_excluir", {}), ("central_lancamento_excluir", {"id": 1, "x": 1})])
    caso("c-recusa-texto-utf16", [("central_conta_criar", {"nome": "😀" * 51, "valor": "1", "categoria": "A"}),
                                  ("central_conta_criar", {"nome": "😀" * 50, "valor": "1", "categoria": "A"}),
                                  ("central_conta_ajustar", {"conta": "a" * 101, "valor": "1"}),
                                  ("central_lancamento_editar", {"id": 1, "descricao": "d" * 201}),
                                  ("central_compra_comprar", {"id": 1, "valorPago": "1", "loja": "l" * 81}),
                                  ("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "a" * 121, "valor": "1", "quantidade": "1"}),
                                  ("central_lancamento_editar", {"id": 1, "obs": "o" * 1001}),
                                  ("central_conta_criar", {"nome": 5, "valor": "1", "categoria": "A"})])
    caso("c-recusa-surrogate-e-controle", [("central_conta_ajustar", {"conta": "lu\ud800z", "valor": "1"}),
                                           ("central_conta_ajustar", {"conta": "lu\nz", "valor": "1"}),
                                           ("central_lancamento_editar", {"id": 1, "descricao": "a\x07b"}),
                                           ("central_lancamento_editar", {"id": 1, "descricao": "a\nb"}),
                                           ("central_lancamento_editar", {"id": 1, "obs": "a\nb\tc"}),
                                           ("central_lancamento_editar", {"id": 1, "obs": "a\x07b"}),
                                           ("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "A\udc00", "valor": "1", "quantidade": "1"})])
    caso("c-recusa-milhar", [("central_conta_ajustar", {"conta": "luz", "valor": v})
                             for v in ("2.300", "1.234.567", "0.300", "280,50", "R$ 1.234,56", "12.34.56", "1,234", "0", "-5", 0.0)])
    caso("c-recusa-sinal-e-casas", [("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "BBAS3", "quantidade": q, "precoUnitario": "10"})
                                    for q in ("1.000", "-2.300", "0", "1,123456789", True)]
         + [("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "BBAS3", "quantidade": "1", "precoUnitario": "1,1234567"}),
            ("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "BBAS3", "quantidade": "1", "valor": "1,234"}),
            ("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "BBAS3", "quantidade": "1", "valor": "10", "taxas": 0}),
            ("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "BBAS3", "quantidade": "1", "valor": "10", "taxas": "1,555"})])
    caso("c-recusa-duas-de-tres", [("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "BBAS3", "valor": "100"}),
                                   ("central_movimentacao_lancar", {"tipo": "VENDA", "ativo": "BBAS3", "quantidade": "2"}),
                                   ("central_movimentacao_lancar", {"tipo": "PROVENTO", "ativo": "BBAS3"}),
                                   ("central_movimentacao_lancar", {"tipo": "PROVENTO", "ativo": "BBAS3", "valor": "5", "quantidade": "1"}),
                                   ("central_movimentacao_lancar", {"tipo": "APLICACAO", "ativo": "CDB", "valor": "5", "subtipo": "jcp"}),
                                   ("central_movimentacao_lancar", {"tipo": "provento", "ativo": "BBAS3", "valor": "5", "subtipo": "jcp"}),
                                   ("central_movimentacao_lancar", {"tipo": "provento", "ativo": "BBAS3", "valor": "5", "subtipo": "outro"}),
                                   ("central_movimentacao_lancar", {"tipo": "TROCA", "ativo": "BBAS3", "valor": "5"}),
                                   ("central_movimentacao_lancar", {"ativo": "BBAS3", "valor": "5"}), ("central_movimentacao_lancar", {})])
    caso("c-recusa-tipo-no-editar-antes-do-id", [("central_movimentacao_editar", {"id": "abc", "tipo": "VENDA"}),
                                                 ("central_movimentacao_editar", {"id": 31, "tipo": "COMPRA"}),
                                                 ("central_movimentacao_editar", {"id": 31, "tipo": None, "obs": "ok"}),
                                                 ("central_movimentacao_editar", {"id": 31})])
    base_mov = {"tipo": "COMPRA", "ativo": "BBAS3", "valor": "10", "quantidade": "1"}
    caso("c-recusa-periodo-e-datas", [("central_movimentacoes", {"desde": "2026-02-01", "ate": "2026-01-01"}),
                                      ("central_movimentacoes", {"desde": FUTURO}), ("central_movimentacoes", {"limite": 51}),
                                      ("central_movimentacoes", {"limite": 0}), ("central_movimentacoes", {"limite": "x"}),
                                      ("central_movimentacoes", {"tipo": "EVENTO"}), ("central_movimentacoes", {"tipo": "TROCA"}),
                                      ("central_movimentacoes", {"ativo": "Ação ç/ü ☕"}), ("central_movimentacoes", {"x": 1}),
                                      ("central_movimentacao_lancar", {**base_mov, "data": FUTURO}),
                                      ("central_movimentacao_editar", {"id": 31, "data": FUTURO}),
                                      ("central_saldo_manual", {"ativo": "CDB", "valor": "1", "data": FUTURO}),
                                      ("central_snapshot", {"data": FUTURO}), ("central_snapshot", {"atualizarCotacoes": "true"}),
                                      ("central_snapshot", {"atualizarCotacoes": 1}),
                                      ("central_movimentacao_lancar", {**base_mov, "data": PASSADO})])
    caso("c-recusa-contas", [("central_conta_ajustar", {}), ("central_conta_ajustar", {"conta": "luz"}),
                             ("central_conta_ajustar", {"conta": "luz", "diaVencimento": 0, "valor": "1"}),
                             ("central_conta_ajustar", {"conta": "luz", "diaVencimento": 32}),
                             ("central_conta_ajustar", {"conta": "luz", "diaVencimento": 10, "escopo": "MES"}),
                             ("central_conta_ajustar", {"conta": "luz", "valor": "1", "escopo": "sempre"}),
                             ("central_conta_ajustar", {"conta": "luz", "valor": "1", "aPartirDe": "2026-13"}),
                             ("central_conta_ajustar", {"conta": "luz", "valor": "1", "x": 1}),
                             ("central_conta_encerrar", {"conta": "academia"}), ("central_conta_encerrar", {"aPartirDe": "2026-12"}),
                             ("central_conta_criar", {"nome": "A", "valor": "1", "categoria": "B", "aPartirDe": "2026-05", "ateMes": "2026-04"}),
                             ("central_conta_criar", {"nome": "A", "valor": "1", "categoria": "B", "recorrente": "sim"}),
                             ("central_conta_criar", {"valor": "1", "categoria": "B"}), ("central_conta_criar", {"nome": "A", "categoria": "B"}),
                             ("central_conta_criar", {"nome": "A", "valor": "1"}),
                             ("central_lancamento_editar", {"id": 1, "categoria": "A", "conta": "B"}), ("central_lancamento_editar", {"id": 1}),
                             ("central_pendencia_editar", {"id": 7}), ("central_pendencia_editar", {"id": 7, "lembrarEm": "2020-01-01T08:00"}),
                             ("central_compra_comprar", {"id": 3}), ("central_compra_comprar", {"id": 3, "valorPago": "1", "geraLancamento": "nao"}),
                             ("central_saldo_manual", {"ativo": "", "valor": "0"}), ("central_saldo_manual", {"ativo": "CDB", "valor": "-0"}),
                             ("central_saldo_manual", {"ativo": "CDB", "valor": "-5"}), ("central_saldo_manual", {"ativo": "CDB"}),
                             ("central_simular_aporte", {}), ("central_simular_aporte", {"valor": "0"}), ("central_independencia", {"x": 1})])
    caso("c-sucesso-escritas-completas", [
        ("central_conta_ajustar", {"conta": "luz", "diaVencimento": 15, "aPartirDe": "2026-12", "escopo": "DAQUI_EM_DIANTE"}),
        ("central_conta_ajustar", {"conta": "luz", "valor": "280", "escopo": "mes"}),
        ("central_conta_criar", {"nome": "Internet", "valor": "119,90", "categoria": "Moradia", "diaVencimento": "10", "aPartirDe": "2026-12",
                                 "ateMes": "2026-12", "recorrente": False}),
        ("central_lancamento_editar", {"id": 12, "valor": "10", "data": "2026-10-01", "competencia": "2026-10", "conta": "luz",
                                       "descricao": "Luz ☕", "obs": "a\nb", "formaPagamento": "Pix"}),
        ("central_pendencia_editar", {"id": 7, "titulo": " Pagar ", "observacao": "a\nb", "prazo": "2026-11-28", "prioridade": " alta ",
                                      "lembrarEm": LEMBRETE_FUTURO}),
        ("central_pendencia_editar", {"id": 7, "lembrarEm": "2099-01-15T08:00:00-03:00"}),
        ("central_compra_comprar", {"id": 3, "valorPago": "3.200", "dataCompra": PASSADO, "loja": "Loja ç", "obs": "x\ny", "geraLancamento": False}),
        ("central_movimentacao_lancar", {"tipo": "provento", "ativo": "BBAS3", "valor": "R$ 1.234,56", "subtipo": "jcp", "data": PASSADO, "obs": "ç"}),
        ("central_movimentacao_lancar", {"tipo": "VENDA", "ativo": "banco do brasil", "quantidade": "1", "precoUnitario": "10", "valor": "10",
                                         "taxas": "1,5"}),
        ("central_movimentacao_lancar", {"tipo": "COMPRA", "ativo": "Ação ☕", "quantidade": "2", "valor": "20"}),
        ("central_movimentacao_editar", {"id": 31, "ativo": "petr4", "data": PASSADO, "quantidade": "3", "taxas": "2", "subtipo": "dividendo"}),
        ("central_saldo_manual", {"ativo": "CDB Inter", "valor": "R$ 32.450,10", "data": PASSADO}),
        ("central_snapshot", {"data": PASSADO, "atualizarCotacoes": False})])
    # 6. erros da Central
    erros = [("ativo_desconhecido-com-sugestoes", "ativo_desconhecido", {"sugestoes": ["BBAS3", " PETR4 ", 7, None]}),
             ("ativo_desconhecido-sem-sugestoes", "ativo_desconhecido", {"sugestoes": []}), ("ativo_desconhecido-sem-lista", "ativo_desconhecido", {}),
             ("conta_existente", "conta_existente", {}), ("lancamento_gerado", "lancamento_gerado", {}),
             ("tipo_incompativel", "tipo_incompativel", {}), ("tipo_invalido", "tipo_invalido", {}), ("importada_b3", "importada_b3", {}),
             ("valor_invalido", "valor_invalido", {}), ("ajuste_vazio", "ajuste_vazio", {}), ("competencia_invalida", "competencia_invalida", {}),
             ("lista_sem_categoria", "lista_sem_categoria", {})]
    for rotulo, erro, extra in erros:
        caso(f"c-422-{rotulo}", [mov, ("central_conta_criar", ARGS_C["central_conta_criar"])],
             [resp(422, json={"erro": erro, "mensagem": "A Central recusou.", **extra})] * 2)
    for rn in ("RN-45", "RN-48", "RN-52", "RN-59", "RN-117", "RN-118", "RN-119"):
        caso(f"c-422-{rn}", [("central_conta_ajustar", ARGS_C["central_conta_ajustar"])],
             [resp(422, json={"erro": "regra_negocio", "mensagem": "Regra da Central.", "codigo": rn})])
    caso("c-422-conta-existente-na-11a", [LANCAR], [resp(422, json={"erro": "conta_existente", "mensagem": "Já existe."})])
    caso("c-erros-401-404-429-sem-corpo-409", [("central_lancamento_editar", ARGS_C["central_lancamento_editar"]),
                                               ("central_lancamento_excluir", {"id": 99}), ("central_movimentacoes", {}),
                                               ("central_snapshot", {}), ("central_snapshot", {})],
         [resp(401, json={"erro": "token_invalido", "mensagem": "x"}), resp(404, json={"erro": "nao_encontrado", "mensagem": "Lançamento 99 não existe."}),
          resp(404, texto="Not Found"), resp(429, json={"erro": "limite_excedido", "mensagem": "Calma."}),
          resp(409, json={"erro": "conflito", "mensagem": "Conflito."})])
    caso("c-erro-4xx-sem-corpo", [("central_saldo_manual", ARGS_C["central_saldo_manual"])], [resp(400)])
    # 7. "Nada mudou", em 200 e em replay
    for rotulo, descricao in (("simples", "Nada mudou: o valor já era 280."), ("minusculo", "nada mudou"), ("travessao", "  — Nada mudou"),
                              ("no-meio", "Valor: nada mudou")):
        caso(f"c-nada-mudou-{rotulo}", [("central_conta_ajustar", ARGS_C["central_conta_ajustar"])],
             [resp(200, json={"descricao": descricao, "chave": "X:1"})])
    caso("c-nada-mudou-em-replay", [("central_conta_ajustar", ARGS_C["central_conta_ajustar"])],
         [resp(200, headers={"Idempotent-Replay": "true"}, json={"descricao": "Nada mudou: igual.", "chave": "X:1"})])
    # 8. idempotência
    original = {"descricao": "Movimentação COMPRA BBAS3", "chave": "PAR-c-409:1", "id": 31}
    for rotulo, corpo in (("original-bom", {"erro": "chave_reutilizada", "mensagem": "x", "original": original}),
                          ("sem-descricao", {"erro": "chave_reutilizada", "original": {"chave": "K:9"}}),
                          ("malformado", {"erro": "chave_reutilizada", "original": "texto"}),
                          ("nada-mudou", {"erro": "chave_reutilizada", "original": {"descricao": "Nada mudou", "chave": "K:1"}})):
        caso(f"c-409-{rotulo}", [("central_lancamento_editar", ARGS_C["central_lancamento_editar"])], [resp(409, json=corpo)])
    caso("c-replay", [("central_movimentacao_excluir", {"id": 31})],
         [resp(200, headers={"Idempotent-Replay": "TRUE"}, json={"descricao": "Movimentação excluída", "chave": "OUTRA:1"})])
    caso("c-200-sem-descricao", [("central_lancamento_excluir", {"id": 12}), ("central_snapshot", {})],
         [resp(200, json={}), resp(200, json={"chave": "K:5"})])
    # 9. retentativa com a mesma chave
    caso("c-retentativa-depois-de-429", [("central_lancamento_excluir", {"id": 12}), ("central_lancamento_excluir", {"id": 12})],
         [resp(429, json={"erro": "limite_excedido", "mensagem": "Calma."})])
    caso("c-retentativa-depois-de-500", [("central_lancamento_editar", ARGS_C["central_lancamento_editar"]),
                                         ("central_lancamento_editar", ARGS_C["central_lancamento_editar"])], [resp(500, json={"erro": "interno"})])
    caso("c-retentativa-depois-de-timeout", [("central_lancamento_excluir", {"id": 12}), ("central_lancamento_excluir", {"id": 12})],
         [{"dormir": 11, "status": 200, "json": {}}], esperar={"minimo": 12.0, "limite": 40.0})
    caso("c-retentativa-422-libera-a-chave", [("central_snapshot", {}), ("central_snapshot", {})], [resp(422, json={"erro": "x", "mensagem": "Não."})])
    caso("c-patch-e-delete-depois-de-timeout", [("central_lancamento_editar", {"id": 12, "valor": "1"}), ("central_lancamento_excluir", {"id": 12})],
         [{"dormir": 11, "status": 200, "json": {}}, resp(500, json={})], esperar={"minimo": 12.0, "limite": 40.0})
    caso("c-reentrega-do-webhook", [("central_snapshot", {}), ("central_lancamento_excluir", {"id": 12})], repetir=2)
    # 10. falhas, em escrita e em leitura
    for status in (500, 502):
        caso(f"c-{status}-escrita", [("central_lancamento_editar", ARGS_C["central_lancamento_editar"])],
             [resp(status, json={"erro": "interno", "mensagem": "Erro"})])
    caso("c-500-html-escrita", [("central_saldo_manual", ARGS_C["central_saldo_manual"])], [resp(500, texto="<html>Whitelabel</html>")])
    caso("c-500-leitura", [("central_movimentacoes", {})], [resp(500, json={"erro": "interno", "mensagem": "Erro"})])
    caso("c-queda-escrita", [("central_movimentacao_excluir", {"id": 31})], [{"modo": "fechar"}])
    caso("c-queda-leitura", [("central_independencia", {})], [{"modo": "fechar"}])
    caso("c-302-escrita", [("central_conta_encerrar", ARGS_C["central_conta_encerrar"])], [resp(302, headers={"Location": "/x"})])
    caso("c-302-leitura", [("central_contas", {})], [resp(302, headers={"Location": "/x"})])
    caso("c-200-html-escrita", [("central_conta_criar", ARGS_C["central_conta_criar"])], [resp(200, texto="<html>ok</html>")])
    caso("c-200-html-leitura", [("central_simular_aporte", {"valor": "3000"})], [resp(200, texto="<html>x</html>")])
    caso("c-200-lista-escrita", [("central_pendencia_editar", ARGS_C["central_pendencia_editar"])], [resp(200, json=[])])
    caso("c-404-leitura", [("central_movimentacoes", {}), ("central_independencia", {})], [resp(404), resp(404, json={"erro": "x"})])
    caso("c-timeout-escrita", [("central_saldo_manual", ARGS_C["central_saldo_manual"])], [{"dormir": 11, "status": 200, "json": {}}],
         esperar={"minimo": 12.0, "limite": 40.0})
    caso("c-timeout-leitura", [("central_contas", {})], [{"dormir": 11, "status": 200, "json": {}}], esperar={"minimo": 12.0, "limite": 40.0})
    # 11. corte dos Dados por item inteiro
    itens = [{"id": 1000 + i, "data": "2026-01-15", "tipo": "COMPRA", "ativo": "BBAS3", "valor": "27.50", "quantidade": "10"} for i in range(5000)]
    caso("c-corte-5000-movimentacoes", [("central_movimentacoes", {})], [resp(200, json={"texto": "5000 movimentações.", "itens": itens})])
    caso("c-corte-duas-listas", [("central_movimentacoes", {"limite": 50})], [resp(200, json={
        "texto": "T", "itens": [{"id": i, "ativo": "A" * 40} for i in range(100)], "outros": [{"id": 9000 + i, "x": "y" * 30} for i in range(100)]})])
    caso("c-corte-lista-curta", [("central_movimentacoes", {})], [resp(200, json={"texto": "T", "itens": [{"id": 1}], "total": 1})])
    caso("c-corte-escalar-grande", [("central_movimentacoes", {})], [resp(200, json={"texto": "T", "itens": [{"id": 12345}], "obs": "😀" * 7000})])
    caso("c-corte-compras-e-contas", [("central_compras", {}), ("central_contas", {})],
         [resp(200, json={"texto": "C", "itens": [{"id": i, "descricao": "d" * 60} for i in range(300)]})] * 2)
    caso("c-corte-lista-na-raiz-e-vazia", [("central_movimentacoes", {}), ("central_movimentacoes", {})],
         [resp(200, json=[1, 2]), resp(200, json={"itens": []})])
    # 12. catálogo com ativos, resumo com tarefas, pendências
    caso("c-catalogo-com-ativos", [("central_catalogo", {})], [resp(200, json={"categorias": [{"nome": "Moradia", "tipo": "DESPESA"}], "ativos": [
        {"codigo": "BBAS3", "nome": "Banco do Brasil", "classe": "Ações", "precificacao": "COTACAO"}, {"codigo": " CDB ", "classe": "RF"},
        {"codigo": "", "nome": "x"}, {"nome": "sem código"}, "x", None, {"codigo": "A", "nome": "  ", "classe": None, "precificacao": ""}]})])
    caso("c-catalogo-so-ativos", [("central_catalogo", {})], [resp(200, json={"ativos": [{"codigo": "BBAS3"}]})])
    caso("c-resumo-com-tarefas", [("central_resumo", {"escopo": "financas"})], [resp(200, json={"texto": "Saldo R$ 10,00.", "tarefas": {
        "itens": [{"id": 5, "texto": "Pagar IPVA", "lembrarEm": "2036-05-25T11:00:00Z"}, {"id": 6, "titulo": "Ligar", "status": "FEITO"}]}})])
    caso("c-pendencias-texto-dos-itens", [("central_pendencias", {})], [resp(200, json={"texto": "Pendências", "itens": [
        {"id": 5, "titulo": "Pagar IPVA", "observacao": "cota única"}, {"id": 6, "texto": "Ligar", "status": "FEITO"}]})])
    caso("c-lancamentos-com-id-e-gerado", [("central_lancamentos", {"limite": 5})], [resp(200, json={"texto": "L", "itens": [
        {"id": 12, "gerado": False, "valor": "10.00"}, {"id": 13, "gerado": True, "valor": "20.00"}]})])
    # 13. token
    caso("c-eco-do-token-erro", [("central_lancamento_editar", ARGS_C["central_lancamento_editar"])],
         [resp(500, json={"erro": "x", "mensagem": "Falha {{AUTH}}"})])
    caso("c-eco-do-token-sucesso", [("central_saldo_manual", ARGS_C["central_saldo_manual"])],
         [resp(200, json={"descricao": "ok {{TOKEN}}", "chave": "K:1"})])
    caso("c-eco-do-token-leitura", [("central_movimentacoes", {})],
         [resp(200, json={"texto": "eco {{AUTH}}", "itens": [{"id": 1, "x": "{{TOKEN}}"}]})])
    # 14. conversa que não é do dono
    caso("c-outro-contato", [(n, ARGS_C[n]) for n in NOVAS], jid=OUTRO)
    caso("c-grupo", [("central_movimentacoes", {}), ("central_snapshot", {}), ("central_lancamento_excluir", {"id": 12})], jid=GRUPO)
    caso("c-argumento-conversa", [("central_snapshot", {"conversa": "x"}), ("central_movimentacoes", {"conversa": "x"}),
                                  ("central_lancamento_excluir", {"conversa": "x", "id": 1})])


def main_c(args):
    global NUMERO_DA_RODADA, DETALHES
    DETALHES = args.detalhes
    base = Path(args.db or r"C:\Temp\par11c\par.db")
    if base.name.lower().startswith("memoria.db"):
        sys.exit("O banco precisa ser um arquivo novo FORA dos dois repos (nunca memoria.db).")
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        padrao = Path(r"C:\Temp\par11c\app.jar")
        jar = Path(args.jar) if args.jar else (padrao if padrao.exists() else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None))
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests e copie para C:\\Temp\\par11c\\app.jar, ou passe --jar.")
    antes_de_subir()
    carregar_contrato()
    definir_casos_c()
    montar_anthropic()
    agora = int(time.time())
    token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")
    evolution = evolution_falsa.iniciar(pn.PORTA_FALSA)
    anthropic = anthropic_falsa.Servidor(("127.0.0.1", PORTA_ANTHROPIC), anthropic_falsa.Manipulador)
    anthropic.daemon_threads = True
    threading.Thread(target=anthropic.serve_forever, daemon=True).start()
    central = central_falsa.iniciar(PORTA_CENTRAL)
    atexit.register(evolution.server_close)
    # CENTRAL_NUMERO vazio: o dono vem do MEU_NUMERO (5500000000001), e as rotinas de fundo não sobem (lembretes_configurados é falso)
    NUMERO_DA_RODADA = ""
    print(f"=== CENTRAL_NUMERO={NUMERO_DA_RODADA!r} (dono pelo MEU_NUMERO={DONO_NUMERO}) ===")
    a = rodar_lado("python", "", base, jar, token, True)
    b = rodar_lado("python" if args.so_python else "java", "", base.with_name(base.stem + "-b.db"), jar, token, True)
    b.nome = "python2" if args.so_python else "java"
    total = comparar(a, b)
    for lado in (a, b):
        print(f"  pedidos à Central falsa, {lado.nome}: {sum(len(x['central']) for x in lado.casos)}")
    for s in (evolution, anthropic, central):
        s.shutdown()
        s.server_close()
    print(f"Pedidos à Central falsa validados contra o contrato (os dois lados): {VALIDADOS}")
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print(f"Portas {FAIXA[0]}-{FAIXA[1]} ainda escutando:", portas_escutando() or "nenhuma")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("db_posicional", nargs="?", metavar="db")
    ap.add_argument("acao", nargs="?", choices=["comparar"])
    ap.add_argument("--parte", choices=["a", "b", "c"], help="a: spec 11a; b: spec 11b (pendências, revisão do mês e as rotinas de envio); "
                    "c: spec 11c (gastos fixos, edições e investimentos)")
    ap.add_argument("--raiz-python", help="a extração do commit 2615734 (ou ASSISTENTE_PY_RAIZ); já lida no início")
    ap.add_argument("--db", help="banco-base (arquivo novo fora dos repos)")
    ap.add_argument("--so-python", action="store_true")
    ap.add_argument("--jar")
    ap.add_argument("--detalhes", action="store_true")
    args = ap.parse_args()
    if args.parte == "b":
        return main_b(args)
    if args.parte == "c":
        return main_c(args)
    global DETALHES, NUMERO_DA_RODADA
    DETALHES = args.detalhes
    if args.parte is None and args.db_posicional is None:
        ap.error("use --parte a (ou a forma antiga: <db> comparar)")
    base = Path(args.db or args.db_posicional or r"C:\Temp\par11a\par.db")
    pn.checar_banco(base)
    base.parent.mkdir(parents=True, exist_ok=True)
    jar = None
    if not args.so_python:
        padrao = Path(r"C:\Temp\par11a\app.jar")
        jar = Path(args.jar) if args.jar else (padrao if padrao.exists() else next(
            (j for j in sorted((pn.REPO_JAVA / "target").glob("*.jar")) if not j.name.endswith(".original")), None))
        if jar is None or not jar.exists():
            sys.exit("Sem jar do Java: rode ./mvnw.cmd -q -B package -DskipTests e copie para C:\\Temp\\par11a\\app.jar, ou passe --jar.")
    antes_de_subir()
    carregar_contrato()
    definir_casos()
    montar_anthropic()
    agora = int(time.time())
    token = jwt.encode({"sub": "admin", "iat": agora, "exp": agora + 7200, "login": agora}, pn.SEGREDO_JWT, algorithm="HS256")
    evolution = evolution_falsa.iniciar(pn.PORTA_FALSA)
    anthropic = anthropic_falsa.Servidor(("127.0.0.1", PORTA_ANTHROPIC), anthropic_falsa.Manipulador)
    anthropic.daemon_threads = True
    threading.Thread(target=anthropic.serve_forever, daemon=True).start()
    central = central_falsa.iniciar(PORTA_CENTRAL)
    atexit.register(evolution.server_close)
    total = 0
    for rodada, todos in (("", True), ("5500000000001", False)):
        NUMERO_DA_RODADA = rodada
        print(f"=== CENTRAL_NUMERO={rodada!r} ===")
        a = rodar_lado("python", rodada, base, jar, token, todos)
        b = rodar_lado("python" if args.so_python else "java", rodada, base.with_name(base.stem + "-b.db"), jar, token, todos)
        b.nome = "python2" if args.so_python else "java"
        total += comparar(a, b)
        for lado in (a, b):
            print(f"  pedidos à Central falsa, {lado.nome}: {sum(len(x['central']) for x in lado.casos)}")
    for s in (evolution, anthropic, central):
        s.shutdown()
        s.server_close()
    print(f"Pedidos à Central falsa validados contra o contrato (os dois lados, as duas rodadas): {VALIDADOS}")
    print("TOTAL DIFERENÇAS:", total)
    time.sleep(1)
    print(f"Portas {FAIXA[0]}-{FAIXA[1]} ainda escutando:", portas_escutando() or "nenhuma")


if __name__ == "__main__":
    main()
