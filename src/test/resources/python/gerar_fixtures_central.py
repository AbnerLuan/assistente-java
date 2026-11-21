r"""Gera os valores fixados dos testes das specs 11a e 11c (Central) a partir do Python 3.13 (funcoes puras, sem rede, sem banco).

A RAIZ do Python NAO e o working tree do repo Python: e uma extracao do commit 2615734 (D2 da spec 11c), fora dos dois repos:
  git -C C:\Git\pessoal\assistente-py archive 2615734 | tar -x -C C:\Temp\par11c\python
Ela vem de `--raiz-python <pasta>` (em qualquer posicao) ou da variavel ASSISTENTE_PY_RAIZ; sem uma das duas o script recusa rodar.
Antes de qualquer coisa ele confere o SHA-256 do central.py e do docs/contrato/integracao-openapi.json da raiz.

Uso (na raiz do repo Java), com o .venv do repo Python:
  PY=C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe ; RAIZ=C:\Temp\par11c\python
  $PY -I src/test/resources/python/gerar_fixtures_central.py ferramentas --raiz-python $RAIZ > src/test/resources/central/ferramentas-python-11c.json
  $PY -I src/test/resources/python/gerar_fixtures_central.py urls --raiz-python $RAIZ > src/test/resources/central/urls-python.json
  $PY -I src/test/resources/python/gerar_fixtures_central.py horas --raiz-python $RAIZ > src/test/resources/central/horas-python.json
  $PY -I src/test/resources/python/gerar_fixtures_central.py casos --raiz-python $RAIZ > src/test/resources/central/casos-python.json
  $PY -I src/test/resources/python/gerar_fixtures_central.py sha256 --raiz-python $RAIZ

`canal`, `db` e `locks` entram como stubs: o central.py so os usa dentro de funcoes que estes casos nao chamam. O `relogio` e um stub
com um "agora" FIXO COM FUSO (datetime(2026, 10, 12, 15, 0, tzinfo=UTC): meio-dia em Brasilia), porque o Turno() chama
relogio.agora_no_fuso. Nenhum dado real: todas as entradas sao inventadas aqui.
"""
import hashlib, importlib.util, json, os, sys, types
from datetime import UTC, date, datetime
from urllib.parse import quote, urlencode
from zoneinfo import ZoneInfo

SHA_CENTRAL = "9613464a977655a5458c83e9489d08397e9dcdc5c69cf8b8aab9db6676286924"
SHA_OPENAPI = "456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f"
AGORA = {"agora": datetime(2026, 10, 12, 15, 0, tzinfo=UTC)}


def _raiz():
    argv = sys.argv
    raiz = None
    if "--raiz-python" in argv:
        i = argv.index("--raiz-python")
        raiz = argv[i + 1] if i + 1 < len(argv) else None
        del argv[i:i + 2]
    raiz = raiz or os.environ.get("ASSISTENTE_PY_RAIZ")
    if not raiz:
        sys.exit("Recuso rodar sem --raiz-python ou ASSISTENTE_PY_RAIZ (a extracao do commit 2615734, nao o working tree do repo Python).")
    for rel, esperado in (("central.py", SHA_CENTRAL), ("docs/contrato/integracao-openapi.json", SHA_OPENAPI)):
        sha = hashlib.sha256(open(os.path.join(raiz, rel), "rb").read()).hexdigest()
        if sha != esperado:
            sys.exit(f"Recuso rodar: o SHA-256 de {rel} na raiz e {sha[:16]}..., e nao {esperado[:16]}...")
    return raiz


RAIZ = _raiz()


def _relogio_fixo():
    m = types.ModuleType("relogio")
    m.agora_utc = lambda: AGORA["agora"]
    m.agora_no_fuso = lambda fuso: AGORA["agora"].astimezone(ZoneInfo(fuso))
    m.agora = lambda: AGORA["agora"].astimezone(ZoneInfo("America/Sao_Paulo")).replace(tzinfo=None)
    m.hoje = lambda: m.agora().date()
    m.monotonico = lambda: 0.0
    return m


def carregar_central():
    for nome in ("canal", "db", "locks"):
        sys.modules[nome] = types.ModuleType(nome)
    sys.modules["relogio"] = _relogio_fixo()
    spec = importlib.util.spec_from_file_location("central", os.path.join(RAIZ, "central.py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


PRIMEIRAS = [
    "central_lancar", "central_peso", "central_refeicao", "central_treino", "central_estudo", "central_desfazer",
    "central_resumo", "central_catalogo", "central_carteira", "central_fluxo_mes", "central_lancamentos",
    "central_metas", "central_saude", "central_estudos", "central_proventos", "central_compras",
]

TEXTOS = [
    "", "a", "abc", "Mercado", "café & ç+/ x*~", "x*~", "a b", "a+b", "a/b", "a.b", "..", ".", "%2F", "%2e%2e", "K:1",
    "K:1?x=1#y", "../catalogo", "açaí", "😀", "שלום", "é", "~-_.!'()*", "a%b", "100%", "a\u00a0b", "\u2028", "tab\tq",
    "a=b&c=d", "x ", " x　", "x", "﻿x", "x​", "ÿ", "\U0001F600\U0001F4A9", "Saúde & Bem-estar/2", "[]{}|^`\\", "@#$;,", "a" * 40,
]

HORAS = [
    "2036-05-25T11:00:00Z", "2036-05-25T11:00:00+00:00", "2026-10-12T09:30:00", "2026-10-12T09:30", "2026-10-12 09:30",
    "2026-10-12", "2026-10-12T09:30:00-03:00", "2026-10-12T09:30:00+05:30", "2026-10-12T23:59:59.999999Z",
    "2026-10-12T23:59:59.1Z", "2026-10-12T23:59:59.12Z", "2026-10-12T23:59:59.1234567Z", "20261012T093000",
    "20261012", "2026-W41-1", "2026W411", "2026-W53-1", "2026-W01-7T10:00", "2021-W53-1", "2026-13-01", "2026-02-30",
    "2024-02-29T12:00:00Z", "2026-10-12T24:00:00", "2026-10-12T09:30:60", "ontem", "  2026-10-12T09:30:00Z  ", "",
    "2026-10-12T09:30:00+0300", "2026-10-12T09:30:00+03", "2026-10-12T09:30:00+03:00:30", "2026-10-12T09:30:00z",
    "2026-10-12T09", "2026-10-12T0930", "2026-10-12T09:3", "2026-10-12T", "0001-01-01T00:00:00Z",
    "9999-12-31T23:59:59Z", "2026-10-12T09:30:00,5Z", "2026-10-12t09:30", "2026-10-12T09:30:00.Z", "٢٠٢٦-١٠-١٢",
    "2026-1-1", "26-10-12", "2026-10-12T09:30:00+24:00", "2026-10-12T09:30:00-23:59", "2026-11-01T02:30:00",
    "2026-10-12T00:00:00-03:00", "2026-03-29T01:30:00Z", "2026-01-01T00:00:00Z", "2026-12-31T23:30:00-03:00",
]


def t(v):
    """Valor tipado (o JSON do modelo nao distingue int de float de str de forma portavel entre as duas linguagens)."""
    if v is None:
        return {"t": "null"}
    if isinstance(v, bool):
        return {"t": "bool", "v": v}
    if isinstance(v, int):
        return {"t": "int", "v": str(v)}
    if isinstance(v, float):
        if v != v:
            return {"t": "float", "v": "nan"}
        if v in (float("inf"), float("-inf")):
            return {"t": "float", "v": "inf" if v > 0 else "-inf"}
        return {"t": "float", "v": repr(v)}
    if isinstance(v, str):
        return {"t": "str", "v": v}
    return {"t": "json", "v": v}


def casos(c):
    import asyncio
    capturado = []
    corpo_atual = {}

    # O _chamar REAL roda inteiro (leitura do corpo, recusa de lista sem aceita_lista, 200 ilegivel); so o transporte HTTP e
    # trocado por um MockTransport que devolve 200 com o corpo da vez. Nada de rede.
    import httpx
    chamar_real = c._chamar

    def _atender(request):
        # json.dumps (aceita NaN/Infinity, como o json do servidor) e nao o json= do httpx, que os recusa
        return httpx.Response(200, content=json.dumps(corpo_atual["corpo"]).encode("utf-8"), headers={"content-type": "application/json"})

    class _ClienteFalso(httpx.AsyncClient):
        def __init__(self, *a, **k):
            k["transport"] = httpx.MockTransport(_atender)
            super().__init__(*a, **k)

    c.httpx.AsyncClient = _ClienteFalso
    c.CENTRAL_URL = "http://central.test"

    async def falso_chamar(metodo, caminho, rotulo, *, json_corpo=None, params=None, chave=None, acao=None, aceita_lista=False):
        capturado.append({"metodo": metodo, "caminho": caminho, "params": params, "corpo": json_corpo})
        return await chamar_real(metodo, caminho, rotulo, json_corpo=json_corpo, params=params, chave=chave, acao=acao, aceita_lista=aceita_lista)

    async def falso_gravar(caminho, rotulo, corpo, metodo="POST"):
        capturado.append({"metodo": metodo, "caminho": caminho, "params": None, "corpo": corpo})
        return c.Gravado("d", "k", False, False, None)

    c._chamar = falso_chamar
    c._gravar = falso_gravar
    c._conferir = lambda conversa: None

    def rodar(nome, args, corpo=None):
        capturado.clear()
        corpo_atual["corpo"] = {} if corpo is None else corpo
        try:
            saida = asyncio.run(c.EXECUTORES_CENTRAL[nome]({"jid": "x", "id": 1}, **args))
            return {"saida": saida, "erro": None}
        except Exception as e:  # noqa: BLE001
            return {"saida": None, "erro": str(e)}

    out = {}

    # --- valores: _canonico(_decimal(v)) pelo central_lancar ---
    valores = [
        "45,90", " 45,90 ", "R$ 45,90", "R$45,90", "1.234,56", "1.234.567,89", "45.90", "45", 45, 45.9, 45.0, 0.1 + 0.2,
        "1,234.56", "45,90\u00a0", "0.500", "0,500", "1.500,00", "1,500.00", "1.500.000,00", "1 500,00", "45,9", 1e-07,
        1e20, 1.5, "1.234.567", "1.500", "1,500", "10.500", "1,500,000", "-1.500", float("inf"), float("-inf"), float("nan"),
        "inf", "Infinity", "-inf", "nan", "NaN", "abc", "R$", "--5", "0x1F", "\u0661\u0662\u0663", "1.2.3,4,5", "-45,90", "-45.90",
        -45.9, -45, "-0,50", "1e3", "1,5e3", "1.5e3", 1e3, "1E-2", "0,00", "0.00", "0", 0, 0.0, "R$ 0,00", "-0,00", "0,001",
        "  45,90  ", "\t45,90\n", " R$ 45,90 ", "45.", "45,", ".5", ",50", True, False, "0.10", "100", "100.00", "1000",
        "45.90", "0.0000001", "1" + "0" * 40, "123456789012345678901234567890.12", "0." + "0" * 40 + "1",
        "99999999999999999999999999999.99", 10**30 + 1, 10**40, "0.0010", "000", "0.000001", "00.50", "10.0",
        "0100.0100", "1" + "0" * 60, "0." + "0" * 60 + "1", "0,0010", 0.000001, "045,90", 100, 100.0, "R$ 1.000,10",
        "1.000,00", "1000.0", 1000, 1000.0, "1e3", "-1e3", "1e", "e3", "+45", "+-5", " ", "", "R$ R$ 5", "5R$", "1.234,567",
        "1,234,567.89", "1.2.3", "1,2,3", "007", "9" * 40, 1e15, 1e16, 1e22, 1.5e300, 1e-300, 5e-324, 123456789.123456789,
        2.675, 0.1, 1e-5, 123456789012345678, "\uff14\uff15", "1_000", "1 000,5", ["1"], {"a": 1}, "0.1e1", "٣", "1,5 ", "R$ -5",
        "1.", "1,", "1.,5", "1,.5", "0.5.", "5,5,5", "5.5.5", "5.55.5", "1.000.000", "1,000.000", "1.000,000", "1.234.5",
        "12.345", "0.345", "0,345", "00.345", "+1.234", "-0.345", "-12.345",
    ]
    out["valores"] = []
    for v in valores:
        try:
            r = c._canonico(c._decimal(v))
            out["valores"].append({"entrada": t(v), "saida": r, "erro": None})
        except Exception as e:  # noqa: BLE001
            out["valores"].append({"entrada": t(v), "saida": None, "erro": str(e)})

    # --- escritas: o corpo que vai a Central ---
    big = "Aca\u00ed \U0001F600 \u05e9\u05dc\u05d5\u05dd \x00 " + "x" * 300
    escritas = [
        ("central_lancar", {"tipo": "DESPESA", "valor": "R$ 1.234,56", "descricao": "  ", "obs": None}),
        ("central_lancar", {"tipo": "DESPESA", "valor": "45,90", "categoria": "Mercado", "descricao": "P\u00e3o \u2615"}),
        ("central_lancar", {"valor": "10", "tipo": "RECEITA", "data": "2026-10-18", "conta": "Salario", "formaPagamento": "PIX",
                            "banco": "Banco X", "obs": "x"}),
        ("central_lancar", {"tipo": "DESPESA", "valor": 10**30 + 1}),
        ("central_lancar", {"tipo": "DESPESA", "valor": 1e-07}),
        ("central_lancar", {"tipo": "DESPESA", "valor": "10", "descricao": big}),
        ("central_lancar", {"tipo": "DESPESA", "valor": "10", "descricao": 'a"b\\c\nd\te\r\x08\x0c\x1f\x7f\u2028\U0001F600'}),
        ("central_lancar", {"tipo": "DESPESA", "valor": "10", "descricao": 123}),
        ("central_lancar", {"tipo": "DESPESA", "valor": "10", "categoria": ["a", {"b": 1}]}),
        ("central_lancar", {"tipo": "DESPESA", "valor": "10", "obs": False}),
        ("central_lancar", {"tipo": "DESPESA", "valor": "10", "id": 99, "usuario": "x"}),
        ("central_lancar", {"zeta": 1, "alfa": 2, "Beta": 3}),
        ("central_lancar", {"valor": "abc"}),
        ("central_lancar", {"valor": ""}),
        ("central_lancar", {"valor": None, "tipo": "DESPESA"}),
        ("central_lancar", {}),
        ("central_peso", {"pesoKg": "82,4", "cinturaCm": "92,5"}),
        ("central_peso", {"pesoKg": 82.4, "data": "2026-10-18", "obs": "manh\u00e3"}),
        ("central_peso", {"pesoKg": 0}),
        ("central_peso", {"cinturaCm": "-3"}),
        ("central_peso", {"pesoKg": "82,4", "kcal": 1}),
        ("central_refeicao", {"kcal": 500}),
        ("central_refeicao", {"kcal": "500"}),
        ("central_refeicao", {"kcal": 500.0}),
        ("central_refeicao", {"kcal": 1e16}),
        ("central_refeicao", {"kcal": 1e-07}),
        ("central_refeicao", {"kcal": 10**30 + 1}),
        ("central_refeicao", {"kcal": 500, "descricao": "arroz \U0001F35A", "seguiuDieta": True, "data": "2026-10-18"}),
        ("central_refeicao", {"data": "2026-10-18", "seguiuDieta": False, "descricao": "x", "kcal": 1}),
        ("central_refeicao", {"kcal": -0.0}),
        ("central_refeicao", {"kcal": 0.1 + 0.2}),
        ("central_refeicao", {"kcal": 100000000000000000000.0}),
        ("central_treino", {"modalidade": "Corrida", "distanciaKm": "5,2", "duracaoMin": 28}),
        ("central_treino", {"modalidade": "Muscula\u00e7\u00e3o", "grupoMuscular": "peito", "kcalGastas": 300.5, "data": "2026-10-18", "obs": "ok"}),
        ("central_treino", {"distanciaKm": 5.0}),
        ("central_treino", {"distanciaKm": "1.500"}),
        ("central_estudo", {"assunto": "ingl\u00eas", "minutos": 30}),
        ("central_estudo", {"assunto": "x", "minutos": 5.0}),
        ("central_estudo", {"assunto": "x", "minutos": "5"}),
        ("central_estudo", {"assunto": "x", "minutos": True}),
        ("central_estudo", {"assunto": "  x  ", "minutos": 5, "obs": "\n"}),
        ("central_estudo", {"assunto": None, "minutos": None}),
    ]
    out["escritas"] = []
    for nome, args in escritas:
        r = rodar(nome, args)
        corpo = capturado[0]["corpo"] if capturado else None
        caso = {"ferramenta": nome, "args": {k: t(v) for k, v in args.items()}, "erro": r["erro"]}
        caso["caminho"] = capturado[0]["caminho"] if capturado else None
        caso["corpo_json"] = (json.dumps(corpo, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
                              if capturado else None)
        out["escritas"].append(caso)

    # --- consultas e parametros (RN-97), resumo e carteira: caminho + query, ou o erro, sem rede ---
    cons = [
        ("central_fluxo_mes", {"competencia": "2026-10"}), ("central_fluxo_mes", {"competencia": " 2026-03 "}),
        ("central_fluxo_mes", {"competencia": "2026-12"}), ("central_fluxo_mes", {"competencia": "2026-01"}), ("central_fluxo_mes", {}),
        ("central_lancamentos", {"busca": "mercado", "ano": 2026, "tipo": "DESPESA", "limite": 5}),
        ("central_lancamentos", {"limite": 50, "tipo": "despesa", "busca": "uber", "categoria": "Transporte", "ano": "2026",
                                 "competencia": "2026-09"}),
        ("central_lancamentos", {"busca": "   ", "categoria": "", "competencia": None, "ano": None, "tipo": "", "limite": None}),
        ("central_lancamentos", {"categoria": "Sa\u00fade"}), ("central_lancamentos", {"ano": " 2026 "}),
        ("central_lancamentos", {"limite": "10"}), ("central_lancamentos", {"tipo": " Receita "}), ("central_lancamentos", {"ano": 2000}),
        ("central_lancamentos", {"ano": 2100}), ("central_lancamentos", {"limite": 1}),
        ("central_lancamentos", {"busca": "x" * 100}), ("central_lancamentos", {"busca": "\U0001F600" * 100}),
        ("central_lancamentos", {"busca": "a\u00e7a\u00ed \U0001F600 \u05e2\u05d1\u05e8\u05d9\u05ea"}),
        ("central_lancamentos", {"categoria": "Sa\u00fade & Bem-estar/2"}), ("central_lancamentos", {"limite": 5.0}),
        ("central_lancamentos", {"ano": 2026.0}), ("central_lancamentos", {"busca": " a\u00a0 "}),
        ("central_metas", {"ano": 2026}), ("central_metas", {"ano": "2026"}), ("central_metas", {}),
        ("central_estudos", {"ano": 2026}), ("central_saude", {"data": "2026-10-18"}), ("central_saude", {"data": "2024-02-29"}),
        ("central_saude", {}), ("central_proventos", {"ano": 2026, "mes": 3}), ("central_proventos", {"mes": "3"}),
        ("central_proventos", {"mes": 1}), ("central_proventos", {"mes": 12}), ("central_proventos", {"ano": "2025", "mes": "12"}),
        ("central_compras", {}),
        # inválidos (CA16.3)
        ("central_fluxo_mes", {"competencia": "2026-13"}), ("central_fluxo_mes", {"competencia": "2026-00"}),
        ("central_fluxo_mes", {"competencia": "2026-1"}), ("central_fluxo_mes", {"competencia": "26-10"}),
        ("central_fluxo_mes", {"competencia": "2026/10"}), ("central_fluxo_mes", {"competencia": "2026-10-01"}),
        ("central_fluxo_mes", {"competencia": "outubro"}), ("central_fluxo_mes", {"competencia": 202610}),
        ("central_fluxo_mes", {"competencia": ["2026-10"]}), ("central_fluxo_mes", {"competencia": "\uff12\uff10\uff12\uff16-10"}),
        ("central_lancamentos", {"competencia": "2026-13"}),
        ("central_metas", {"ano": 1999}), ("central_metas", {"ano": 2101}), ("central_metas", {"ano": "1999"}),
        ("central_metas", {"ano": "dois mil"}), ("central_metas", {"ano": "-2026"}), ("central_metas", {"ano": "\uff12\uff10\uff12\uff16"}),
        ("central_metas", {"ano": True}), ("central_metas", {"ano": 2026.5}), ("central_metas", {"ano": float("nan")}),
        ("central_metas", {"ano": float("inf")}), ("central_metas", {"ano": [2026]}), ("central_metas", {"ano": {"v": 2026}}),
        ("central_metas", {"ano": 10**30}), ("central_metas", {"ano": "\u0662\u0660\u0662\u0666"}), ("central_metas", {"ano": "²⁰²⁶"}),
        ("central_estudos", {"ano": 1999}), ("central_proventos", {"ano": 1999}), ("central_lancamentos", {"ano": 1999}),
        ("central_proventos", {"mes": 0}), ("central_proventos", {"mes": 13}), ("central_proventos", {"mes": -1}),
        ("central_proventos", {"mes": "0"}), ("central_proventos", {"mes": "mar\u00e7o"}), ("central_proventos", {"mes": False}),
        ("central_saude", {"data": "2026-02-30"}), ("central_saude", {"data": "2026-02-29"}), ("central_saude", {"data": "2026-13-01"}),
        ("central_saude", {"data": "2026-10-32"}), ("central_saude", {"data": "18/10/2026"}), ("central_saude", {"data": "2026-1-5"}),
        ("central_saude", {"data": "20261018"}), ("central_saude", {"data": "2026-10-18T10:00"}), ("central_saude", {"data": "hoje"}),
        ("central_saude", {"data": 20261018}), ("central_saude", {"data": "0000-01-01"}), ("central_saude", {"data": "9999-12-31"}),
        ("central_lancamentos", {"tipo": "outro"}), ("central_lancamentos", {"tipo": "despesas"}), ("central_lancamentos", {"tipo": 1}),
        ("central_lancamentos", {"tipo": ["DESPESA"]}), ("central_lancamentos", {"limite": 51}), ("central_lancamentos", {"limite": 0}),
        ("central_lancamentos", {"limite": -1}), ("central_lancamentos", {"limite": "51"}), ("central_lancamentos", {"limite": 1.5}),
        ("central_lancamentos", {"limite": "dez"}), ("central_lancamentos", {"limite": True}),
        ("central_lancamentos", {"busca": "mer\ncado"}), ("central_lancamentos", {"busca": "mer\rcado"}),
        ("central_lancamentos", {"busca": "mer\u2028cado"}), ("central_lancamentos", {"busca": "mer\x85cado"}),
        ("central_lancamentos", {"busca": "mer\x1ccado"}), ("central_lancamentos", {"busca": "mer\x1dcado"}),
        ("central_lancamentos", {"busca": "mer\x1ecado"}), ("central_lancamentos", {"busca": "mer\x0bcado"}),
        ("central_lancamentos", {"busca": "mer\x0ccado"}), ("central_lancamentos", {"busca": "mer\u2029cado"}),
        ("central_lancamentos", {"busca": "mer\r\ncado"}), ("central_lancamentos", {"busca": "\nmercado"}),
        ("central_lancamentos", {"busca": "x" * 101}), ("central_lancamentos", {"busca": "\U0001F600" * 101}),
        ("central_lancamentos", {"busca": "x" * 100000}), ("central_lancamentos", {"busca": 123}),
        ("central_lancamentos", {"busca": ["mercado"]}), ("central_lancamentos", {"categoria": "Sa\u00fade\nX"}),
        ("central_lancamentos", {"categoria": "c" * 101}), ("central_lancamentos", {"categoria": {"nome": "Sa\u00fade"}}),
        ("central_lancamentos", {"busca": "mercado", "ano": 2026, "limite": 51}), ("central_proventos", {"ano": 2026, "mes": 13}),
        ("central_lancamentos", {"busca": "mercado\n", "limite": 0}), ("central_lancamentos", {"limite": 51, "ano": 1999}),
        # argumento a mais ou conversa repetida (TypeError do Python)
        ("central_metas", {"url": "/registros", "ano": 2026}), ("central_compras", {"hack": "1"}), ("central_metas", {"conversa": "x"}),
        ("central_saude", {"jid": "x"}), ("central_fluxo_mes", {"competencia": "2026-10", "hack": 1}),
        ("central_desfazer", {"hack": "1"}), ("central_resumo", {"jid": "x"}), ("central_catalogo", {"x": 1}),
        ("central_carteira", {"x": 1}), ("central_lancamentos", {"Busca": "a"}),
        # resumo
        ("central_resumo", {}), ("central_resumo", {"escopo": "financas", "data": "2026-10-12"}), ("central_resumo", {"escopo": "saude"}),
        ("central_resumo", {"escopo": "x"}), ("central_resumo", {"escopo": ""}), ("central_resumo", {"escopo": None}),
        ("central_resumo", {"escopo": "TUDO"}), ("central_resumo", {"escopo": ["tudo"]}), ("central_resumo", {"escopo": 1}),
        ("central_resumo", {"data": 123}), ("central_resumo", {"data": ["a"]}), ("central_resumo", {"data": {"x": 1}}),
        ("central_resumo", {"data": True}), ("central_resumo", {"data": 0}), ("central_resumo", {"data": ""}),
        ("central_resumo", {"data": " x "}), ("central_resumo", {"data": 1.5}), ("central_resumo", {"data": None}),
        # carteira
        ("central_carteira", {}), ("central_carteira", {"atualizar": True}), ("central_carteira", {"atualizar": False}),
        ("central_carteira", {"atualizar": "false"}), ("central_carteira", {"atualizar": "False"}),
        ("central_carteira", {"atualizar": " FALSE "}), ("central_carteira", {"atualizar": "true"}),
        ("central_carteira", {"atualizar": None}), ("central_carteira", {"atualizar": 0}), ("central_carteira", {"atualizar": 0.0}),
        ("central_carteira", {"atualizar": []}), ("central_carteira", {"atualizar": "falsee"}), ("central_carteira", {"atualizar": "\u00a0false"}),
        ("central_carteira", {"atualizar": ["false"]}),
        # desfazer por chave (o ultimo e coberto a parte)
        ("central_desfazer", {"chave": ".."}), ("central_desfazer", {"chave": "."}), ("central_desfazer", {"chave": "../catalogo"}),
        ("central_desfazer", {"chave": "a/b"}), ("central_desfazer", {"chave": "K:1?x=1#y"}), ("central_desfazer", {"chave": "%2e%2e"}),
        ("central_desfazer", {"chave": "%2F"}), ("central_desfazer", {"chave": "\u00e7\u00e3\u00f5"}), ("central_desfazer", {"chave": "\U0001F600"}),
        ("central_desfazer", {"chave": " K:1 "}), ("central_desfazer", {"chave": "a b"}), ("central_desfazer", {"chave": "a.b.c"}),
        ("central_desfazer", {"chave": "~-_.*"}), ("central_desfazer", {"chave": "x" * 300}), ("central_desfazer", {"chave": "\x00"}),
        ("central_desfazer", {"chave": 123}), ("central_desfazer", {"chave": ["a"]}), ("central_desfazer", {"chave": True}),
        ("central_desfazer", {"chave": 0}), ("central_desfazer", {"chave": {}}), ("central_desfazer", {"chave": 1.5}),
    ]
    out["consultas"] = []
    for nome, args in cons:
        r = rodar(nome, args)
        ultimo = capturado[0] if capturado else None
        out["consultas"].append({
            "ferramenta": nome, "args": {k: t(v) for k, v in args.items()}, "erro": r["erro"],
            "metodo": ultimo["metodo"] if ultimo else None, "caminho": ultimo["caminho"] if ultimo else None,
            "params": ultimo["params"] if ultimo else None,
            "query": (urlencode(ultimo["params"]) if ultimo and ultimo["params"] else ""),
        })

    # --- respostas: o texto que a ferramenta devolve ao modelo para cada corpo da Central (200) ---
    J = lambda o: json.dumps(o)  # noqa: E731  (ensure_ascii e allow_nan padrao: NaN e Infinity saem como o Python os le)
    itens50 = [{"id": i, "texto": f"Tarefa {i}"} for i in range(1, 53)]
    respostas = [
        ("central_resumo", {}, J({"texto": "Resumo: saldo R$ 10,00"})),
        ("central_resumo", {}, J({"texto": "  Resumo com espacos  "})),
        ("central_resumo", {}, J({"texto": ""})),
        ("central_resumo", {}, J({"texto": None, "x": 1})),
        ("central_resumo", {}, J({})),
        ("central_resumo", {}, J({"a": 1, "b": [1, 2.5, "\u00e7"], "c": {"d": None, "e": True}})),
        ("central_resumo", {}, '{"x":1e16,"y":1E2,"z":-0.0,"w":123456789012345678901234567890,"v":1.0,"u":0.1,"t":1e-7}'),
        ("central_resumo", {}, '{"a":1,"a":2,"b":NaN,"c":Infinity,"d":-Infinity}'),
        ("central_resumo", {}, '{"s":"\\u00e9\\ud83d\\ude00 \\u0000 \\" \\\\ \\/ \\n"}'),
        ("central_resumo", {}, J({"texto": 123})), ("central_resumo", {}, J({"texto": ["a"]})),
        ("central_resumo", {}, J({"texto": {"x": 1}})), ("central_resumo", {}, J({"texto": True})),
        ("central_resumo", {}, J({"texto": "Resumo.", "pendencias": [{"descricao": "do painel"}]})),
        ("central_resumo", {}, J({"texto": "Saldo R$ 10,00. Tarefas: 2 atrasadas, 1 para hoje.", "pendencias": [{"descricao": "do painel"}],
              "tarefas": {"atrasadas": 2, "hoje": 1, "itens": [
                  {"id": 5, "texto": "Pagar IPVA (atrasada, alta)", "lembrarEm": "2036-05-25T11:00:00Z"},
                  {"id": 9, "texto": "Ligar pro dentista (hoje)"}]}})),
        ("central_resumo", {}, J({"texto": "R", "tarefas": {"itens": [
            {"id": 1, "titulo": "So titulo"}, {"id": True, "texto": "id bool"}, {"id": "7", "texto": "id texto"},
            {"texto": "sem id"}, {"id": 2}, {"id": 3, "texto": "feita", "status": "FEITO"},
            {"id": 4, "texto": "obs", "observacao": "  uma obs  "}, {"id": 5, "texto": "t", "observacao": "   "},
            {"id": 6, "texto": "t", "lembrarEm": "2026-10-12T09:30:00"}, {"id": 7, "texto": "t", "lembrarEm": "ontem"},
            {"id": 8, "texto": "t", "lembrarEm": "  "}, {"id": 9, "texto": "t", "lembrarEm": 5},
            {"id": 10, "texto": "\u00e7\u00e3o \U0001F600", "status": "FEITO", "observacao": "x", "lembrarEm": "2026-10-12T09:30:00-03:00"},
            1, None, "x", [1]]}})),
        ("central_resumo", {}, J({"texto": "R", "tarefas": {"itens": itens50}})),
        ("central_resumo", {}, J({"texto": "R", "tarefas": {"itens": itens50[:50]}})),
        ("central_resumo", {}, J({"texto": "R", "tarefas": {"itens": itens50[:51]}})),
    ]
    for tarefas in [None, [], "x", {}, {"itens": None}, {"itens": "x"}, {"itens": [1, None]},
                    {"atrasadas": 0, "hoje": 0, "itens": []}, {"itens": {"a": 1}}, 5, True]:
        respostas.append(("central_resumo", {}, J({"texto": "Resumo.", "tarefas": tarefas})))
    for corpo in [
        {}, {"categorias": None, "contas": None},
        {"categorias": [1, "x", None, {"nome": None}], "contas": [{}], "modalidades": [None, {"a": 1}, "Corrida"]},
        {"categorias": "abc", "modalidades": "Corrida"}, {"categorias": 5},
        {"categorias": [{"nome": "Mercado", "tipo": "DESPESA", "grupo": "Alimenta\u00e7\u00e3o"}, {"nome": "Sal\u00e1rio", "tipo": "RECEITA"},
                        {"nome": "Outra", "tipo": "OUTRO"}, {"nome": "  Espaco  ", "tipo": "DESPESA", "grupo": "  "},
                        {"nome": "G", "tipo": "despesa", "grupo": "x"}, {"nome": "Z", "grupo": "x"}],
         "contas": [{"nome": "Cart\u00e3o", "categoria": "Mercado", "tipo": "DESPESA"}, {"nome": "Sem", "categoria": None},
                    {"nome": "T", "categoria": "C", "tipo": 5}, {"nome": "U", "categoria": "C", "tipo": " Receita "}],
         "modalidades": ["Corrida", "  Nata\u00e7\u00e3o  ", "", None, 5], "tiposEstudo": ["Curso", "Leitura"],
         "formasPagamento": ["PIX", "D\u00e9bito"]},
        {"contas": [{"nome": "So conta", "categoria": "C", "tipo": "RECEITA"}]},
        {"formasPagamento": "PIX", "tiposEstudo": {"a": 1}},
    ]:
        respostas.append(("central_catalogo", {}, J(corpo)))
    carteiras = [
        {}, {"patrimonio": "mil", "resultadoPct": True, "classes": [None, 1, {}], "ativos": [{}, {"codigo": None}]},
        {"ativos": [{"codigo": "BTC", "preco": 1.5, "dataPreco": "2026-10-12", "cotacaoDesatualizada": True}],
         "atualizacao": {"falhas": ["PETR4"], "semTokenBrapi": True}},
        {"atualizacao": "x", "desatualizados": None}, {"classes": 5}, {"patrimonio": 1e308 * 10},
        {"patrimonio": 1234.5, "ativos": [{"codigo": "BTC", "classe": "Cripto", "valor": 10.0, "cotacaoDesatualizada": True}],
         "atualizacao": {"falhas": ["PETR4"], "semTokenBrapi": True}},
        {"texto": "Carteira ok", "patrimonio": 1000.0},
        {"texto": "  ", "patrimonio": 1234.565, "custo": 2.675, "resultado": 0.125, "resultadoPct": 0.25, "data": "2026-10-12"},
        {"patrimonio": 0.5, "custo": 1.5, "resultado": 2.5, "resultadoPct": 0.0005}, {"patrimonio": -0.0, "resultadoPct": -0.0},
        {"patrimonio": -0.001, "resultadoPct": -0.0004}, {"patrimonio": 1e300, "resultadoPct": 1e300}, {"patrimonio": 1e15},
        {"patrimonio": 123456789.987654321, "resultadoPct": 0.123456}, {"patrimonio": 999999.995, "resultadoPct": 0.99995},
        {"patrimonio": 1000, "resultadoPct": 1, "custo": 0}, {"patrimonio": 5e-324, "resultadoPct": 5e-324},
        {"patrimonio": 0.045, "resultadoPct": 0.0449999}, {"patrimonio": 1.005, "resultadoPct": 0.00155},
        {"patrimonio": 100.0, "desdeUltimoSnapshot": 12.5, "dataUltimoSnapshot": "2026-09-30"},
        {"patrimonio": 100.0, "desdeUltimoSnapshot": -3, "dataUltimoSnapshot": None}, {"patrimonio": 100.0, "desdeUltimoSnapshot": "x"},
        {"patrimonio": 100.0, "desdeUltimoSnapshot": 0}, {"data": "  ", "patrimonio": 1},
        {"classes": [{"classe": "Acoes", "valor": 1000.5, "percentual": 0.6, "meta": 0.5, "desvio": 0.1},
                     {"classe": None, "valor": "x"}, {"classe": "FIIs", "valor": 5, "percentual": 0.04, "meta": 0.05, "desvio": -0.01}]},
        {"ativos": [{"codigo": "PETR4", "nome": "Petrobras", "classe": "Acoes", "valor": 100.0, "resultado": 5.0, "resultadoPct": 0.05,
                     "preco": 38.5, "dataPreco": "2026-10-12"},
                    {"codigo": "VALE3", "nome": "VALE3", "classe": "Acoes", "valor": 50.0, "resultado": -2.0, "resultadoPct": -0.04,
                     "preco": 60, "dataPreco": "  "},
                    {"nome": "Sem codigo", "preco": "x"}, {"codigo": "XPTO", "cotacaoDesatualizada": True},
                    {"codigo": "ABEV3", "cotacaoDesatualizada": "sim"}],
         "desatualizados": ["ABEV3", "  ", 5, " ITUB4 "], "atualizacao": {"falhas": ["B", "A", None, " C "], "semTokenBrapi": False}},
        {"atualizacao": {"semTokenBrapi": True}}, {"atualizacao": {"semTokenBrapi": 1}}, {"atualizacao": {"falhas": "x"}},
        {"desatualizados": ["Z", "A", "M"]}, {"patrimonio": True, "custo": False},
    ]
    for corpo in carteiras:
        respostas.append(("central_carteira", {}, J(corpo)))
    respostas.append(("central_carteira", {}, '{"patrimonio": 1' + "0" * 400 + '}'))
    respostas.append(("central_carteira", {}, '{"patrimonio": 1.5, "resultadoPct": 2' + "0" * 400 + '}'))
    for corpo in [
        {"texto": "Ol\u00e1", "a": 1}, {"total": 10, "itens": []}, {"texto": None, "total": 1}, {"texto": "", "total": 1},
        {"texto": "   ", "total": 1}, {"texto": 123, "total": 1}, {"texto": ["a"], "total": 1}, {"texto": {"x": 1}, "total": 1},
        {"texto": True, "total": 1}, {}, {"texto": None}, {"texto": ""}, {"texto": "  "}, {"texto": "Nada pendente."},
        {"texto": "T", "x": "a" * (6000 - 8)}, {"texto": "T", "x": "a" * (6000 - 7)}, {"texto": "T", "x": "a" * 6000},
        {"x": "\U0001F600" * 12000}, {"x": "\U0001F600" * 2996 + "ab"}, {"x": "\u00e7" * 6000},
        {"texto": "Compras \U0001F6D2: S\u00e3o Jo\u00e3o", "pendentes": [{"nome": "Geladeira \u2744\ufe0f Brastemp", "lista": "Casa \U0001F3E0"},
                                                                     {"nome": "\u05e1\u05e4\u05e8 \u05e2\u05d1\u05e8\u05d9\u05ea"}], "nulo": "a\x00b"},
        {"texto": "Lan\u00e7amentos do ano", "itens": [{"data": "2026-10-01", "descricao": f"Item {i}", "valor": i * 1.5} for i in range(5000)]},
        {"texto": ("Linha do texto da Central com acento \u00e9 \u00e7 \U0001F600. " * 1000).strip(), "itens": ["x" * 50] * 1000},
        {"a": 1e16, "b": 1.5, "c": 100.0, "d": 1e-07, "e": 10**30, "f": [True, False, None], "g": {"z": 1, "a": 2}},
        {"texto": "T", "k\u00e9y": "v\u00e1l", "k2": "\"quote\" \\ back / slash \n nl \t tab \x01 ctl \x7f del \u2028 ls"},
    ]:
        respostas.append(("central_compras", {}, J(corpo)))
    respostas.append(("central_compras", {}, '{"texto":"T","a":1e400,"b":-1e400,"c":NaN}'))
    respostas.append(("central_compras", {}, '{"d":1.0E+2,"e":0e0,"f":-0,"g":0.0000001,"h":123456789012345678901234567890.5}'))
    out["respostas"] = []
    for nome, args, raw in respostas:
        corpo = json.loads(raw)
        r = rodar(nome, args, corpo)
        ultimo = capturado[0] if capturado else None
        out["respostas"].append({"ferramenta": nome, "args": {k: t(v) for k, v in args.items()}, "corpo_raw": raw,
                                 "saida": r["saida"], "erro": r["erro"],
                                 "caminho": ultimo["caminho"] if ultimo else None})
    out.update(casos_11c(c, rodar, capturado, corpo_atual))
    return out


def canon(r):
    """A saida de um validador como texto, igual nas duas linguagens (None, true/false, inteiro, texto ou lista JSON compacta)."""
    if r is None:
        return None
    if isinstance(r, bool):
        return "true" if r else "false"
    if isinstance(r, (list, dict)):
        return json.dumps(r, ensure_ascii=False, separators=(",", ":"))
    return str(r)


NAN, INF = float("nan"), float("inf")


def casos_11c(c, rodar, capturado, corpo_atual):
    """As tabelas da spec 11c: validadores (D8), resultado das escritas (D7), executores novos (D12), hoje do turno (D5) e as
    respostas que passam pelo corte por item inteiro (D10), pelo resumo e pelo catalogo (D11)."""
    out = {}

    # --- validadores ---
    vals = []

    def v(fn, chamar, *args):
        try:
            r = chamar()
            vals.append({"fn": fn, "args": [t(a) for a in args], "saida": canon(r), "erro": None})
        except Exception as e:  # noqa: BLE001
            vals.append({"fn": fn, "args": [t(a) for a in args], "saida": None, "erro": str(e)})

    textos = [None, "", "  ", "luz", "  Luz  ", "luz\nx", "a\r\nb", "a\tb", "a\x00b", "a\x07b", "\ud800", "a\udc00", "\U0001F600" * 50,
              "\U0001F600" * 51, "x" * 100, "x" * 101, "ç" * 101, "\U0001F4B3 Cartão", 5, True, 1.5, ["luz"], {"n": "luz"},
              "luz x", "a\x85b", "a\x0bb", "a\x0cb", "a\x1cb", "a‎b", " x ", "\x85x\x85", "x" * 1000, "x" * 1001,
              "日本語の家賃", "﻿x", " x", "a\x1fb"]
    for x in textos:
        v("conta", lambda x=x: c._conta(x), x)
    for x in textos + ["a" * 10, "a" * 11, "\U0001F600" * 5, "\U0001F600" * 6, "\n", " \n ", "a\n", "\ta\t"]:
        for varias in (False, True):
            v("textoLivre", lambda x=x, varias=varias: c._texto_livre("Descrição", x, 10, varias_linhas=varias), "Descrição", x, 10, varias)
    for x in ["MES", "mes", " Mes ", "DAQUI_EM_DIANTE", "daqui_em_diante", "", None, "MÊS", "TODOS", 1, True, ["MES"], "MES,DAQUI_EM_DIANTE",
              "ＭＥＳ", "maçã", "ı", "mes\n"]:
        v("escopo", lambda x=x: c._escopo(x), x)

    valores = ["2.300", "1.234.567", "0.300", "0,300", "280,50", "R$ 1.234,56", "12.34.56", "1,234", "0", "0,00", -5, "-5", "R$ -10", 0, -1, 2300, 280.5,
               "  280  ", "280", "R$2.300", "2300,00", 10**12, 1e22, 0.1 + 0.2, "1.234,567", "1.2.3", "1,2,3", "abc", "", " ", None, True, False,
               "1e3", "1E+3", "2.5e2", "NaN", "Infinity", NAN, INF, [280], {"v": 1}, "1,234,567", "٣٠٠", "10.000", "1.000", "100.000.000",
               "1000.000", "0.500", "0.250", "9" * 40, "123456789012345678901234567890.12", "0,001", "0.0000001", "2.30", "007", "00045,90",
               "1 000", "R$ 3 000", "3.000,50", "-0.01", "+5", "1_000", "１２", "5R$", "R$ R$ 5", "1.", ".5", ",5"]
    for x in valores:
        v("valorDaConta", lambda x=x: c._valor_da_conta(x), x, "da conta")
        v("valorDaConta", lambda x=x: c._valor_da_conta(x, "do lançamento"), x, "do lançamento")
    ids = [12, "12", " 12 ", 12.0, 12.5, 0, -1, "0", "-5", True, False, None, "", " ", "abc", "1/../2", "12?x=1", "12 13", "1e3", "0x10", 2**63, 2**63 - 1,
           str(2**63), str(2**63 - 1), 2**64, "١٢", "１２", NAN, INF, [], {}, [12], "0031", "+12", "12.0", "1_2", 1.0, "12\n"]
    for x in ids:
        v("idDoItem", lambda x=x: c._id_do_item(x, "do lançamento", "central_lancamentos"), x, "do lançamento", "central_lancamentos")
    for x in [True, False, None, "sim", "true", "false", 1, 0, "", [], {}, 1.0, "True", " "]:
        v("booleano", lambda x=x: c._booleano("Recorrente", x), "Recorrente", x)
    for campos, aceitos in [({"a": 1}, ["a", "b"]), ({"a": 1, "z": 2}, ["a"]), ({"z": 1, "b": 2, "a": 3}, ["x"]), ({}, ["x"]),
                            ({"limpar": None}, ["limpar"]), ({"B": 1, "a": 2, "á": 3, "Z": 4}, ["a"])]:
        v("camposAceitos", lambda campos=campos, aceitos=aceitos: c._campos_aceitos(campos, set(aceitos)), campos, aceitos)
    lanc = ["obs", "formaPagamento"]
    limpares = [None, "obs", " obs ", ["obs"], ["obs", "obs"], [" obs ", "obs", "", "  "], ["formaPagamento", "obs"], ["valor"], ["OBS"], [1], [None],
                5, True, {"obs": 1}, [["obs"]], [], "", " ", ["", " "], ["__proto__"], ["limpar"], "formaPagamento"]
    conflitos = [{}, {"obs": "x"}, {"obs": " "}, {"obs": None}, {"obs": 0}, {"obs": False}, {"formaPagamento": "Pix"}, {"valor": "1"}]
    for x in limpares:
        for campos in conflitos:
            v("limpar", lambda x=x, campos=campos: c._limpar(x, tuple(lanc), campos), x, lanc, campos)
    pend = ["observacao", "prazo", "lembrarEm"]
    for x in [["prazo", "lembrarEm", "observacao"], "prazo", ["titulo"], ["prazo", "prazo"]]:
        for campos in [{}, {"prazo": "2026-11-28"}, {"lembrarEm": "  "}]:
            v("limpar", lambda x=x, campos=campos: c._limpar(x, tuple(pend), campos), x, pend, campos)
    ativos = ["bbas3", " Bbas3 ", "BBAS3", "banco do brasil", "PETR-4", "abcdefghijkl", "abcdefghijklm", "Itaú", "CDB Inter", "x" * 120, "x" * 121,
              "\U0001F600" * 60, "\U0001F600" * 61, "", None, "  ", 5, "a\nb", "a b", "\ud800", "bitcoin", "BTC", "a1b2c3d4e5f6", "a1b2c3d4e5f67",
              "ação", "ÀB", "٣٤", "ＡＢＣ", " abc ", "​abc", "\x1cabc\x1c", "\x85abc", "a b", "A_B",
              "日本株", "a‎b", "\U0001F600", "a\x00", "i̇", "ı", "ß", "abc\n", "AbC1", "bbas3\t"]
    for x in ativos:
        v("ativo", lambda x=x: c._ativo(x), x)
    sinais = ["0", "0,00", "0.00", "000", "-0", "-5", "R$ -5", "R$ 0", "  0  ", "0,0", "0.000", 0, 0.0, -0.0, -1, -2.5, 5, 2.5, True, False, None, "abc", "",
              "-", "−5", "(5)", "1", "0x0", "0e0", "+0", "00,00", "0,", "-0,0", " - 5", "- 5", NAN, INF, -INF if False else float("-inf"), [0],
              {"a": 1}, "-2.300", "R$ -1.000", "R$0", "0 0", "٠"]
    for x in sinais:
        v("sinal", lambda x=x: c._sinal(x), x)
    grandes = ["1.000", "2.300", "1,000", "0,12345678", "0,123456789", "27,123456", "27,1234567", "0,12", "0,123", "10,0051", "10,50", 10.005, "0,00083333",
               1e-08, 1e-09, "1.000,5", "0.5", 3, "007", "1e3", "1E-3", "-1", "-0,5", -3, "-0", "0", "0,0", 0, 0.0, "0.00000000", "abc", "1,2,3", "dez",
               "NaN", "Infinity", INF, NAN, "٣", "１２", "R$ 500", "R$ 2.300", "R$ -5", "12.34.56", "2,300", "0,001", "2.30", True, [1],
               {"a": 1}, None, "", " ", "-2.300", "10.000", "0.000000001", 27.5, 2.5, 100, "100", "R$ 0", "-1.000"]
    for nome in ("quantidade", "precoUnitario", "taxas"):
        for x in grandes:
            v("grandeza", lambda nome=nome, x=x: c._grandeza(nome, x), nome, x, False)
    for x in grandes:
        v("grandeza", lambda x=x: c._grandeza("valor", x, reais=True), "valor", x, True)
        v("grandeza", lambda x=x: c._grandeza("valor", x), "valor", x, False)
    datas = ["2026-10-12", "2026-10-13", "2026-10-11", "2026-02-30", "ontem", " 2026-10-12 ", "2026-10-12T10:00", "12/10/2026", 20261012, None, "",
             "9999-12-31", "0000-01-01", "1999-12-31", "２０２６-10-12", "2026-1-5", True, ["2026-10-12"], "2026-10-12\n", "2026-13-01",
             "2024-02-29", "2026-02-29", "2026-10-12 ", "   ", "2026-10-1"]
    for x in datas:
        v("dataNaoFutura", lambda x=x: c._data_nao_futura(x), x)
        v("dataOuHoje", lambda x=x: c._data_ou_hoje(x), x)
    for x in ["DIVIDENDO", "jcp", " rendimento_fii ", "JUROS_CUPOM", "reembolso", "ALUGUEL_ACOES", "BONUS", "x", 5, None, "", "   ", "a\x00b", "\ud800",
              "DIVIDENDO" * 10, "dividendo\n", "div", "JCP ", "ıcp", "dİv"]:
        v("subtipo", lambda x=x: c._subtipo(x), x)
    for x in [None, "", "  ", 0, 0.0, False, True, "x", " x ", [], {}, [0], "\n", " ", "0", "​", "\x85", NAN]:
        v("informado", lambda x=x: c._informado(x), x)
    out["validadores"] = vals

    # --- resultado das escritas (D7) ---
    res = []
    descricoes = ["", "Luz ajustada", "Nada mudou: igual.", "nada mudou", "  NADA MUDOU.", "...Nada mudou", "- Nada mudou", "⚠ Nada mudou: igual",
                  "Valor: nada mudou", "Preço alterado; nada mudou no resto", "_nada mudou", "É nada mudou", "NADA MUDOU", "nada mudouu",
                  "— Nada mudou", "  — Nada mudou", "nadamudou", "\U0001F600 nada mudou", "١ nada mudou", "ª nada mudou",
                  "Feito antes", "İ nada mudou", "nada mudou", "\t\nnada mudou", "123 nada mudou", "___", "ınada mudou"]
    for d in descricoes:
        for replay in (False, True):
            for reutilizada in (False, True):
                for vazio in ("conta fixa atualizada", "snapshot gravado"):
                    g = c.Gravado(d, "K:1", replay, reutilizada, None)
                    res.append({"descricao": d, "replay": replay, "reutilizada": reutilizada, "vazio": vazio,
                                "saida": c._resultado_de_escrita(g, vazio)})
    out["resultado"] = res

    # --- o "hoje" congelado do turno (D5) ---
    hojes = []
    for iso in ["2026-12-01T02:00:00+00:00", "2026-11-01T02:59:59+00:00", "2026-11-01T03:00:00+00:00", "2026-11-01T03:00:01+00:00", "2026-10-12T15:00:00+00:00",
                "2026-10-13T02:59:59+00:00", "2026-10-13T03:00:00+00:00", "2026-12-31T23:59:59+00:00", "2027-01-01T02:59:59+00:00",
                "2027-01-01T03:00:00+00:00", "2024-02-29T12:00:00+00:00", "2024-03-01T02:59:59+00:00", "2026-03-01T02:59:59+00:00", "2026-01-01T00:00:00+00:00"]:
        AGORA["agora"] = datetime.fromisoformat(iso)
        hojes.append({"instante": iso, "hoje": c.Turno("b", False).hoje.isoformat(), "mes": c.Turno("b", False).hoje.strftime("%Y-%m")})
    AGORA["agora"] = datetime(2026, 10, 12, 15, 0, tzinfo=UTC)
    out["hoje"] = hojes

    # --- executores novos: o que cada um manda ou a mensagem do erro ---
    N = []

    def add(nome, *lista):
        for a in lista:
            N.append((nome, a))

    cts = [None, "2026-11", "2026-13", 202611, "2026-1", "", " 2026-11 ", "novembro", "2026-11-01", True, ["2026-11"]]
    add("central_contas", *[{"competencia": x} for x in cts], {})
    contas = ["luz", "  luz  ", None, "", "x" * 100, "x" * 101, "\U0001F600" * 50, "\U0001F600" * 51, "a\nb", "luz\x00", "\ud800luz", "Água & Luz", 5]
    vals_c = ["280", "280,50", 280.5, "2.300", 0, "0", "-5", "1,234", "12.34.56", "R$ 1.234,56", True, None, "", "abc", NAN]
    for conta in contas:
        add("central_conta_ajustar", {"conta": conta, "valor": "280"})
        add("central_conta_encerrar", {"conta": conta, "aPartirDe": "2026-12"})
    for x in vals_c:
        add("central_conta_ajustar", {"conta": "luz", "valor": x})
    dias = [None, 0, 1, 31, 32, "10", " 7 ", 10.0, 10.5, "dez", True, "", NAN, 2**40, -1]
    escopos = [None, "MES", "mes", " daqui_em_diante ", "SEMPRE", "", "  ", 1]
    for d in dias:
        add("central_conta_ajustar", {"conta": "luz", "diaVencimento": d})
        add("central_conta_ajustar", {"conta": "luz", "valor": "1", "diaVencimento": d})
    for e in escopos:
        add("central_conta_ajustar", {"conta": "luz", "valor": "1", "escopo": e}, {"conta": "luz", "diaVencimento": 10, "escopo": e})
    for m in [None, "2026-12", "2026-13", "", " ", "dezembro", 202612, "2026-12-01"]:
        add("central_conta_ajustar", {"conta": "luz", "valor": "1", "aPartirDe": m})
        add("central_conta_encerrar", {"conta": "luz", "aPartirDe": m})
    add("central_conta_ajustar", {}, {"valor": "1"}, {"conta": "luz"}, {"conta": "luz", "valor": "1", "x": 1}, {"conta": "luz", "valor": "1", "Valor": 2},
        {"conta": "luz", "valor": "1", "aPartirDe": "2026-12", "escopo": "MES", "diaVencimento": 5})
    add("central_conta_encerrar", {}, {"conta": "luz"}, {"conta": "luz", "aPartirDe": "2026-12", "valor": "1"})

    # edicoes (spec 47)
    ids_n = [12, "12", " 12 ", 0, -1, None, "abc", True, 1.5, 12.0, 2**63, 2**63 - 1, "12/../x", [12], ""]
    for i in ids_n:
        add("central_lancamento_excluir", {"id": i})
        add("central_lancamento_editar", {"id": i, "valor": "1"})
        add("central_pendencia_editar", {"id": i, "prazo": "2026-11-28"})
        add("central_compra_comprar", {"id": i, "valorPago": "1"})
        add("central_movimentacao_excluir", {"id": i})
        add("central_movimentacao_editar", {"id": i, "valor": "1"})
    add("central_lancamento_excluir", {}, {"id": 12, "x": 1}, {"id": 12, "valor": "1"})
    add("central_movimentacao_excluir", {}, {"id": 31, "tipo": "COMPRA"}, {"id": 31, "inventado": 1})
    lanc_campos = [
        {"valor": "152,30"}, {"valor": " 1.234,56 ", "data": "2026-10-09", "competencia": "2026-10", "conta": " Mercado ", "descricao": " Feira ",
                              "obs": "linha 1\nlinha 2", "formaPagamento": "Pix"},
        {"categoria": "Lazer", "conta": "Mercado"}, {"categoria": "Lazer", "conta": "  "}, {"limpar": ["obs", "formaPagamento", "obs"]},
        {"descricao": "Feira", "limpar": [], "obs": ""}, {"limpar": "obs"}, {"limpar": ["descricao"]}, {"obs": "x", "limpar": ["obs"]}, {}, {"valor": " "},
        {"descricao": "x" * 201}, {"descricao": "\U0001F600" * 100}, {"descricao": "\U0001F600" * 101}, {"obs": "x" * 1001}, {"obs": "a\nb\tc"},
        {"descricao": "a\nb"}, {"descricao": "a\x00b"}, {"descricao": 123}, {"data": "2026-02-30"}, {"competencia": "2026-13"}, {"valor": "0"},
        {"valor": 2300}, {"valor": "12.34.56"}, {"inventado": 1}, {"formaPagamento": "x" * 101}, {"categoria": "\ud800"}, {"limpar": None, "valor": "1"},
    ]
    add("central_lancamento_editar", *[{"id": 12, **a} for a in lanc_campos])
    pend_campos = [
        {"titulo": " Pagar IPVA ", "observacao": "cota única", "prazo": "2026-11-28", "prioridade": "alta", "lembrarEm": "2026-10-22T08:00"},
        {"limpar": ["prazo", "lembrarEm", "observacao"]}, {"limpar": "prazo"}, {}, {"titulo": "x" * 201}, {"titulo": "a\nb"}, {"prioridade": "URGENTE"},
        {"prazo": "28/11"}, {"lembrarEm": "ontem"}, {"lembrarEm": "2026-10-11T09:00"}, {"lembrarEm": "2026-10-12T12:00:30"}, {"lembrarEm": "2026-10-12T12:01:00"},
        {"lembrarEm": "2026-10-12T12:00:59"}, {"lembrarEm": "2026-10-12T15:00:00Z"}, {"lembrarEm": "2026-10-12T15:00:59Z"}, {"lembrarEm": "2026-10-12T15:01:00Z"},
        {"lembrarEm": "2026-12-01 08:00:00+09:00"}, {"lembrarEm": "2026-12-01T08:00:00Z"}, {"lembrarEm": "2026-12-01"}, {"lembrarEm": 20261201},
        {"prazo": "2026-11-28", "limpar": ["prazo"]}, {"limpar": ["titulo"]}, {"observacao": "x" * 1001}, {"observacao": "a\nb"}, {"observacao": "a\x00b"},
        {"lembrar_em": "2026-10-22T08:00"}, {"prioridade": " alta "}, {"observacao": "  "}, {"titulo": "   "}, {"limpar": ["prazo"], "prazo": "  "},
    ]
    add("central_pendencia_editar", *[{"id": 7, **a} for a in pend_campos])
    criar = [
        {"nome": " Internet ", "valor": "119,90", "categoria": "Moradia"},
        {"nome": "Curso", "valor": "2.300", "categoria": "Educação", "diaVencimento": "15", "aPartirDe": "2026-12", "ateMes": "2027-05", "recorrente": False},
        {"nome": "I", "valor": "1", "categoria": "C", "aPartirDe": "2026-12", "ateMes": "2026-12", "recorrente": False, "diaVencimento": "31"},
        {"nome": "I", "valor": "1", "categoria": "C", "aPartirDe": "2026-12", "ateMes": "2026-11"}, {"nome": "I", "valor": "1", "categoria": "C", "ateMes": "2026-09"},
        {"nome": "I", "valor": "1", "categoria": "C", "ateMes": "2026-10"}, {"valor": "1", "categoria": "M"}, {"nome": "I", "categoria": "M"}, {"nome": "I", "valor": "1"},
        {"nome": " ", "valor": " ", "categoria": ""}, {"nome": "I", "valor": "0", "categoria": "M"}, {"nome": "x" * 101, "valor": "1", "categoria": "M"},
        {"nome": "I", "valor": "1", "categoria": "x" * 81}, {"nome": "I", "valor": "1", "categoria": "M", "recorrente": "sim"},
        {"nome": "I", "valor": "1", "categoria": "M", "recorrente": None}, {"nome": "I", "valor": "1", "categoria": "M", "recorrente": 1},
        {"nome": "I", "valor": "1", "categoria": "M", "diaVencimento": 0}, {"nome": "I", "valor": "1", "categoria": "M", "aPartirDe": "dezembro"},
        {"nome": "I", "valor": "1", "categoria": "M", "inventado": 1}, {"nome": "I", "valor": "1", "categoria": "M", "limpar": ["obs"]},
        {"nome": "\U0001F600" * 50, "valor": "1", "categoria": "M"}, {"nome": "\U0001F600" * 51, "valor": "1", "categoria": "M"},
        {"nome": "I\nJ", "valor": "1", "categoria": "M"}, {"nome": "I", "valor": "1", "categoria": "M\x00"},
    ]
    add("central_conta_criar", *criar)
    comprar = [
        {"valorPago": "3.200", "loja": " Loja X ", "obs": "parcelado"}, {"valorPago": 152.3, "dataCompra": "2026-10-09", "geraLancamento": False},
        {"valorPago": "1", "geraLancamento": True}, {"valorPago": "1", "geraLancamento": None}, {"valorPago": "1", "geraLancamento": "sim"},
        {"valorPago": "1", "geraLancamento": 0}, {}, {"valorPago": "0"}, {"valorPago": "-1"}, {"valorPago": "1", "dataCompra": "ontem"},
        {"valorPago": "1", "dataCompra": "2026-02-30"}, {"valorPago": "1", "loja": "x" * 81}, {"valorPago": "1", "loja": "\U0001F600" * 41},
        {"valorPago": "1", "obs": "x" * 1001}, {"valorPago": "1", "inventado": 1}, {"valorPago": "1", "limpar": ["obs"]}, {"valorPago": "1", "valor": "1"},
        {"valorPago": "123456789012345678901234567890.12"}, {"valorPago": "1", "dataCompra": "2099-01-15"},
    ]
    add("central_compra_comprar", *[{"id": 3, **a} for a in comprar])

    # investimentos (spec 48)
    lancar = [
        {"tipo": "COMPRA", "ativo": "BBAS3", "quantidade": "10", "precoUnitario": "27,50"},
        {"tipo": "venda", "ativo": " bitcoin ", "data": "2026-10-09", "quantidade": "0,0045", "valor": "R$ 500"},
        {"tipo": "VENDA", "ativo": "X", "precoUnitario": 27.5, "valor": "2.300"},
        {"tipo": "COMPRA", "ativo": "X", "quantidade": 10, "precoUnitario": "27,50", "valor": "275,00", "taxas": "0,50"},
        {"tipo": "PROVENTO", "ativo": "BBAS3", "valor": "32,10", "subtipo": "dividendo", "obs": "a\nb"},
        {"tipo": "APLICACAO", "ativo": "CDB Inter", "valor": "1.000"}, {"tipo": "RESGATE", "ativo": "CDB Inter", "valor": "500"},
        {}, {"tipo": "APORTE", "ativo": "X", "valor": "1"}, {"tipo": "EVENTO", "ativo": "X", "valor": "1"}, {"tipo": "COMPRA", "valor": "1", "quantidade": "1"},
        {"tipo": "COMPRA", "ativo": " ", "valor": "1", "quantidade": "1"}, {"tipo": "COMPRA", "ativo": "X" * 121, "valor": "1", "quantidade": "1"},
        {"tipo": "COMPRA", "ativo": "X"}, {"tipo": "COMPRA", "ativo": "X", "quantidade": "10"}, {"tipo": "VENDA", "ativo": "X", "valor": "100"},
        {"tipo": "VENDA", "ativo": "X", "quantidade": " ", "precoUnitario": None, "valor": ""}, {"tipo": "PROVENTO", "ativo": "X"},
        {"tipo": "APLICACAO", "ativo": "X", "quantidade": "1", "valor": "1"}, {"tipo": "PROVENTO", "ativo": "X", "valor": "1", "precoUnitario": "1"},
        {"tipo": "RESGATE", "ativo": "X"}, {"tipo": "COMPRA", "ativo": "X", "quantidade": "1", "valor": "1", "subtipo": "JCP"},
        {"tipo": "COMPRA", "ativo": "X", "quantidade": "1", "valor": "1", "data": "2026-10-13"}, {"tipo": "COMPRA", "ativo": "X", "quantidade": "1", "valor": "1", "data": "2099-01-15"},
        {"tipo": "COMPRA", "ativo": "X", "quantidade": "1", "valor": "1", "data": "ontem"}, {"tipo": "COMPRA", "ativo": "X", "quantidade": "1", "valor": "1", "inventado": 1},
        {"tipo": "COMPRA", "ativo": "X", "quantidade": "1", "valor": "1", "obs": "x" * 1001},
        {"tipo": "COMPRA", "ativo": "bitcoin", "valor": "R$ 500"}, {"tipo": "PROVENTO", "ativo": "X", "valor": "10,0051"}, {"tipo": "PROVENTO", "ativo": "X", "valor": 10.005},
        {"tipo": "COMPRA", "ativo": "BTC", "quantidade": "1", "valor": "R$ 2.300"}, {"tipo": "COMPRA", "ativo": "BTC", "quantidade": "1", "valor": "12.34.56"},
        {"tipo": "COMPRA", "ativo": "Itaú \U0001F600", "valor": "1", "quantidade": "1", "obs": "ação\n2ª linha"},
        {"tipo": "PROVENTO", "ativo": "X", "valor": "1", "subtipo": "BONUS"}, {"tipo": "PROVENTO", "ativo": "X", "valor": "1", "subtipo": 5},
        {"tipo": None, "ativo": "X", "valor": "1"}, {"tipo": 5, "ativo": "X", "valor": "1"}, {"tipo": "PROVENTO", "ativo": "x", "valor": "1", "subtipo": " jcp "},
    ]
    for campo in ("quantidade", "precoUnitario", "taxas"):
        for x in ["1.000", "2.300", "1,000", "0,123456789", "0,12345678", "27,1234567", "0,123", "0,12", "0", "-5", "-2.300", 0, -1.5, "abc", "1e3", True, [1], "NaN"]:
            base = {"tipo": "COMPRA", "ativo": "BTC", "valor": "100"}
            base["precoUnitario" if campo == "quantidade" else "quantidade"] = "1"
            base[campo] = x
            lancar.append(base)
    for x in ["0", "0,00", 0, "-5", -1.5, "-2.300", "R$ -1.000", "1,234", "10,0051", "abc", True]:
        lancar.append({"tipo": "COMPRA", "ativo": "X", "quantidade": "1", "valor": x})
    add("central_movimentacao_lancar", *lancar)
    movs = [
        {"ativo": " BBAS3 ", "desde": "2026-01-01", "ate": "2026-10-12", "tipo": "compra", "limite": "20"}, {"ativo": " ", "desde": None, "limite": ""}, {},
        {"desde": "01/01/2026"}, {"ate": "2026-02-30"}, {"tipo": "DESPESA"}, {"tipo": "x"}, {"tipo": ""}, {"tipo": "APORTE"}, {"tipo": "RETIRADA"},
        {"tipo": "EVENTO"}, {"tipo": "RESGATE"}, {"limite": 0}, {"limite": 1}, {"limite": 50}, {"limite": 51}, {"limite": 201}, {"limite": "dez"}, {"limite": True},
        {"limite": " 7 "}, {"limite": 50.0}, {"limite": 50.5}, {"limite": "+5"}, {"ativo": "a\nb"}, {"ativo": "x" * 121}, {"ativo": "Itaú & Cia = \U0001F600 ?x=1"},
        {"desde": "2026-10-02", "ate": "2026-10-01"}, {"desde": "2026-10-01", "ate": "2026-10-01"}, {"ate": "2026-12-31"}, {"ativo": "\ud800"},
        {"ativo": "a\x00b"}, {"ativo": 5}, {"tipo": 3}, {"limite": 2**31}, {"desde": 20261012}, {"ativo": "BBAS3", "limite": 5, "tipo": "COMPRA", "ate": "2026-12-31", "desde": "2026-01-01"},
    ]
    add("central_movimentacoes", *movs)
    editar = [
        {"precoUnitario": "27,80"},
        {"ativo": " ITSA4 ", "data": "2026-10-08", "quantidade": "12", "precoUnitario": "27,80", "valor": "R$ 1.234,56", "taxas": "1,5", "subtipo": "jcp",
         "obs": "linha 1\nlinha 2"},
        {"limpar": ["obs", "taxas", "obs"]}, {"limpar": "taxas", "valor": "100"}, {"limpar": ["obs", " taxas "]}, {"limpar": "obs"}, {}, {"limpar": []},
        {"valor": " "}, {"tipo": "VENDA"}, {"tipo": "COMPRA", "valor": "1"}, {"tipo": None, "valor": "1"}, {"tipo": ""}, {"limpar": ["valor"]},
        {"limpar": ["subtipo"]}, {"limpar": [1]}, {"limpar": ["tipo"]}, {"obs": "x", "limpar": ["obs"]}, {"taxas": "1", "limpar": ["taxas"]},
        {"taxas": "0", "limpar": ["taxas"]}, {"quantidade": "1.000"}, {"precoUnitario": "0"}, {"taxas": "-1"}, {"quantidade": "0,123456789"},
        {"data": "2026-10-13"}, {"data": "2099-01-15"}, {"data": "x"}, {"ativo": "x" * 121}, {"valor": "1", "inventado": 1}, {"obs": None, "taxas": None, "valor": "9"},
        {"subtipo": "\x00"}, {"ativo": "\ud800"}, {"obs": "a\x07"}, {"ativo": ""}, {"subtipo": "BONUS"}, {"ativo": "bbas3"}, {"obs": "\U0001F600" * 500},
        {"obs": "\U0001F600" * 501}, {"data": "2026-10-12"}, {"valor": "5"},
    ]
    add("central_movimentacao_editar", *[{"id": 31, **a} for a in editar])
    saldos = [
        {"ativo": "CDB Inter", "valor": "32.450"}, {"ativo": "CDB", "valor": "0", "data": "2026-10-01"}, {"ativo": "CDB", "valor": 0}, {"ativo": "CDB", "valor": 0.0},
        {"ativo": "CDB", "valor": "0,00"}, {"ativo": "CDB", "valor": "R$ 0"}, {"ativo": "CDB", "valor": "000"}, {"ativo": "CDB", "valor": "-0"}, {"valor": "1"},
        {"ativo": "CDB"}, {"ativo": "CDB", "valor": " "}, {"ativo": "CDB", "valor": None}, {"ativo": "CDB", "valor": "-1"}, {"ativo": "CDB", "valor": -0.5},
        {"ativo": "CDB", "valor": "1,234"}, {"ativo": "CDB", "valor": "10,0051"}, {"ativo": "CDB", "valor": "abc"}, {"ativo": "CDB", "valor": True},
        {"ativo": "CDB", "valor": "1", "data": "2026-10-13"}, {"ativo": "CDB", "valor": "1", "data": "x"}, {"ativo": "x" * 121, "valor": "1"},
        {"ativo": "CDB", "valor": "1", "inventado": 1}, {"ativo": "", "valor": "0"}, {"ativo": "CDB", "valor": "R$ 1.234,56"}, {"ativo": "CDB", "valor": "0,01"},
        {"ativo": "CDB", "valor": "−5"}, {"ativo": "CDB", "valor": "(5)"}, {"ativo": "CDB", "valor": "-1.000"}, {"ativo": "cdb inter", "valor": "1"},
        {"ativo": "\U0001F600" * 60, "valor": "1"}, {"ativo": "\U0001F600" * 61, "valor": "1"}, {"ativo": "CDB", "valor": "1", "data": "2099-01-15"},
    ]
    add("central_saldo_manual", *saldos)
    snaps = [{}, {"data": "2026-09-30", "atualizarCotacoes": False}, {"data": "2026-10-13"}, {"data": "mês"}, {"atualizarCotacoes": "não"},
             {"atualizarCotacoes": 0}, {"inventado": 1}, {"atualizarCotacoes": None}, {"atualizarCotacoes": True}, {"atualizarCotacoes": "true"},
             {"atualizarCotacoes": 1}, {"atualizarCotacoes": ""}, {"atualizarCotacoes": []}, {"data": "2099-01-15"}, {"data": " 2026-10-12 "}]
    add("central_snapshot", *snaps)
    add("central_simular_aporte", *[{"valor": x} for x in ["3.000", "10000", "1.234,56", 3000, "R$ 3 000", None, " ", "0", "-5", "1,234", "abc", True, "3 mil",
                                                          "1e3", [3000], "3.0.0.0", "1.000.000", "0,01", 3000.5, "", "R$"]], {})
    add("central_independencia", {})

    cas = []
    for nome, args in N:
        capturado.clear()
        corpo_atual["corpo"] = {}
        try:
            saida = __import__("asyncio").run(c.EXECUTORES_CENTRAL[nome]({"jid": "x", "id": 1}, **args))
            erro = None
        except Exception as e:  # noqa: BLE001
            saida, erro = None, str(e)
        ultimo = capturado[0] if capturado else None
        leitura = ultimo is not None and ultimo["metodo"] == "GET"
        cas.append({
            "ferramenta": nome, "args": {k: t(x) for k, x in args.items()}, "erro": erro, "saida": saida if leitura else None,
            "metodo": ultimo["metodo"] if ultimo else None, "caminho": ultimo["caminho"] if ultimo else None,
            "query": urlencode(ultimo["params"]) if ultimo and ultimo["params"] else "",
            "corpo_json": (json.dumps(ultimo["corpo"], ensure_ascii=False, separators=(",", ":"), allow_nan=False)
                           if ultimo and ultimo["corpo"] is not None else None),
        })
    out["novas"] = cas

    # --- respostas das consultas: corte por item inteiro, resumo, catalogo ---
    J = json.dumps
    itens = lambda n, tam=10, base=1000: [{"id": base + i, "data": "2026-10-01", "descricao": f"Item {i}" + "x" * tam, "valor": i * 1.5} for i in range(n)]  # noqa: E731
    resp = []
    corpos = [
        ("central_contas", {"texto": "Contas fixas", "contas": itens(5000)}),
        ("central_contas", {"texto": "Contas fixas", "contas": itens(3)}),
        ("central_contas", {"competencia": "2026-11", "contas": []}),
        ("central_contas", {"texto": "T", "contas": itens(100), "outras": itens(100, 10, 5000), "total": 200}),
        ("central_contas", {"texto": "T", "itens": itens(5), "texto_longo": "z" * 5000}),
        ("central_contas", {"texto": "T", "itens": itens(500), "grande": "z" * 6000}),
        ("central_contas", {"texto": "T", "itens": [1, 2, 3] * 3000}),
        ("central_contas", {"texto": "T", "itens": itens(3000) + ["x", 1]}),
        ("central_contas", {"texto": "T", "itens": [{"id": 1, "x": "y" * 7000}]}),
        ("central_contas", {"texto": "T", "itens": [{"id": 1}, {"id": 2, "x": "y" * 7000}, {"id": 3}]}),
        ("central_contas", {"texto": "T", "itens": [{"id": i, "t": "\U0001F600" * 40} for i in range(100)]}),
        ("central_contas", {"texto": "T", "itens": [{"id": i, "t": "ç" * 50} for i in range(200)]}),
        ("central_contas", {"itens": itens(5000)}),
        ("central_contas", {"itens": itens(2), "total": 2}),
        ("central_contas", {"a": [{"id": 1}], "b": [{"id": 2}], "c": [], "d": [1], "e": "x"}),
        ("central_movimentacoes", {"texto": "Movimentacoes", "itens": itens(5000)}),
        ("central_movimentacoes", {"texto": "M", "itens": [{"id": 10**9 + i, "tipo": "COMPRA", "texto": "t" * 200, "editavel": True} for i in range(300)], "total": 300}),
        ("central_movimentacoes", {"texto": "M", "itens": [{"id": 10**9 + i, "texto": "t" * 5900} for i in range(50)], "total": 50}),
        ("central_movimentacoes", {"texto": "M", "itens": [{"id": 10**9 + i, "texto": "t" * 7000} for i in range(5)], "total": 5}),
        ("central_movimentacoes", {"texto": "M", "itens": [{"id": 7, "editavel": False, "motivo": "mes_fechado", "texto": "x"}], "total": 1}),
        ("central_movimentacoes", {"texto": "Nenhuma movimentacao nos ultimos 30 dias."}),
        ("central_movimentacoes", {}),
        ("central_movimentacoes", [{"id": 1}]),
        ("central_lancamentos", {"texto": "L", "itens": itens(2000)}),
        ("central_lancamentos", {"texto": "L", "itens": itens(2000), "pendentes": itens(2000, 10, 9000), "total": 4000}),
        ("central_simular_aporte", {"texto": "Coloque R$ 1.500 em acoes", "valor": 3000.0, "linhas": [{"classe": "ACOES", "aporte": 1500.0}]}),
        ("central_independencia", {"texto": "L" * 20000, "avisos": ["a"] * 10}),
        ("central_independencia", {"texto": "Faltam R$ 800.000", "custoVidaMensal": 6000.0, "avisos": []}),
        ("central_compras", {"texto": "Compras", "itens": itens(5000)}),
        ("central_compras", {"texto": "Compras", "pendentes": [{"id": i, "nome": "Geladeira " * 5, "lista": "Casa"} for i in range(400)]}),
    ]
    for nome, corpo_ in corpos:
        capturado.clear()
        corpo_atual["corpo"] = corpo_
        try:
            saida = __import__("asyncio").run(c.EXECUTORES_CENTRAL[nome]({"jid": "x", "id": 1}, **({"valor": "3000"} if nome == "central_simular_aporte" else {})))
            erro = None
        except Exception as e:  # noqa: BLE001
            saida, erro = None, str(e)
        resp.append({"ferramenta": nome, "args": {"valor": t("3000")} if nome == "central_simular_aporte" else {}, "corpo_raw": J(corpo_), "saida": saida, "erro": erro})
    for tarefas in [{"itens": [{"id": 5, "texto": "Pagar IPVA (atrasada, alta)", "lembrarEm": "2036-05-25T11:00:00Z"}, {"id": 9, "texto": "Ligar (hoje)"}]},
                    {"itens": []}, {"itens": [{"id": 7, "texto": "IPVA"}]}, {"atrasadas": 2, "hoje": 1, "itens": [{"id": 1, "titulo": "So titulo"}]}]:
        capturado.clear()
        corpo_atual["corpo"] = {"texto": "Saldo R$ 10,00.", "tarefas": tarefas}
        saida = __import__("asyncio").run(c.EXECUTORES_CENTRAL["central_resumo"]({"jid": "x", "id": 1}))
        resp.append({"ferramenta": "central_resumo", "args": {}, "corpo_raw": J(corpo_atual["corpo"]), "saida": saida, "erro": None})
    for corpo_ in [
        {"categorias": [], "ativos": [{"codigo": "BBAS3", "nome": "Banco do Brasil", "classe": "ACOES", "precificacao": "COTACAO"},
                                      {"codigo": "CDB-INTER", "classe": "CDB", "precificacao": "MANUAL"}, {"nome": "sem codigo"}, "lixo"]},
        {"ativos": [{"codigo": "BBAS3"}]}, {"ativos": [{"codigo": "  "}]}, {"ativos": []}, {"ativos": "x"}, {"ativos": [{"codigo": "X", "nome": "  ", "classe": None}]},
        {"categorias": [{"nome": "Mercado", "tipo": "DESPESA"}], "ativos": [{"codigo": "A", "nome": "Ativo A", "classe": "RF", "precificacao": "MANUAL"}]},
        {"ativos": [{"codigo": 5}, {"codigo": "Z", "nome": "Z", "classe": 3, "precificacao": ["x"]}]}, {"ativos": [{"codigo": "A"}, {"codigo": "B", "nome": "B"}]},
        {"contas": [{"nome": "So conta", "categoria": "C", "tipo": "RECEITA"}], "ativos": [{"codigo": "A"}]},
    ]:
        capturado.clear()
        corpo_atual["corpo"] = corpo_
        saida = __import__("asyncio").run(c.EXECUTORES_CENTRAL["central_catalogo"]({"jid": "x", "id": 1}))
        resp.append({"ferramenta": "central_catalogo", "args": {}, "corpo_raw": J(corpo_), "saida": saida, "erro": None})
    out["respostas_11c"] = resp
    return out


def main():
    c = carregar_central()
    sys.stdout.reconfigure(encoding="utf-8", newline="\n")
    modo = sys.argv[1]
    if modo == "ferramentas":
        por_nome = {f["name"]: f for f in c.FERRAMENTAS_CENTRAL}
        todas = [f["name"] for f in c.FERRAMENTAS_CENTRAL]
        print(json.dumps([por_nome[n] for n in todas], ensure_ascii=False, indent=2))
    elif modo == "urls":
        saida = []
        for t in TEXTOS:
            segmento = quote(t, safe="").replace(".", "%2E") if t.strip() else None
            saida.append({
                "entrada": t,
                "quote_plus_busca": urlencode({"busca": t.strip()}) if t.strip() and len(t.strip().splitlines()) <= 1 else None,
                "segmento": quote(t.strip(), safe="").replace(".", "%2E") if t.strip() else None,
            })
        print(json.dumps(saida, ensure_ascii=False, indent=1))
    elif modo == "horas":
        saida = []
        for h in HORAS:
            try:
                saida.append({"entrada": h, "saida": c._hora_local(h), "erro": None})
            except Exception as e:
                saida.append({"entrada": h, "saida": None, "erro": str(e)})
        print(json.dumps(saida, ensure_ascii=False, indent=1))
    elif modo == "casos":
        # ensure_ascii=True: as tabelas da 11c levam surrogate solto, que nao se escreve em UTF-8
        print(json.dumps(casos(c), ensure_ascii=True, indent=1))
    elif modo == "sha256":
        p = os.path.join(RAIZ, "docs", "contrato", "integracao-openapi.json")
        print(hashlib.sha256(open(p, "rb").read()).hexdigest())
    else:
        sys.exit("modo desconhecido")


main()
