r"""Gera os valores fixados dos testes da spec 11a (Central) a partir do Python 3.13 (funcoes puras, sem rede, sem banco).

Uso (na raiz do repo Java), com o Python do repo Assistente:
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I src/test/resources/python/gerar_fixtures_central.py ferramentas > src/test/resources/central/ferramentas-python-11a.json
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I src/test/resources/python/gerar_fixtures_central.py urls > src/test/resources/central/urls-python.json
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I src/test/resources/python/gerar_fixtures_central.py horas > src/test/resources/central/horas-python.json
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I src/test/resources/python/gerar_fixtures_central.py sha256

`canal`, `db`, `locks` e `relogio` entram como stubs: o central.py so os usa dentro de funcoes que estes casos nao chamam.
Nenhum dado real: todas as entradas sao inventadas aqui.
"""
import hashlib, importlib.util, json, sys, types
from urllib.parse import quote, urlencode

RAIZ = r"C:\Git\pessoal\assistente-py"


def carregar_central():
    for nome in ("canal", "db", "locks", "relogio"):
        sys.modules[nome] = types.ModuleType(nome)
    spec = importlib.util.spec_from_file_location("central", RAIZ + r"\central.py")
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

    async def falso_chamar(metodo, caminho, rotulo, *, json_corpo=None, params=None, chave=None, acao=None, aceita_lista=False):
        capturado.append({"metodo": metodo, "caminho": caminho, "params": params, "corpo": json_corpo})
        return 200, corpo_atual["corpo"], {}

    async def falso_gravar(caminho, rotulo, corpo):
        capturado.append({"metodo": "POST", "caminho": caminho, "params": None, "corpo": corpo})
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
    return out


def main():
    c = carregar_central()
    sys.stdout.reconfigure(encoding="utf-8", newline="\n")
    modo = sys.argv[1]
    if modo == "ferramentas":
        por_nome = {f["name"]: f for f in c.FERRAMENTAS_CENTRAL}
        print(json.dumps([por_nome[n] for n in PRIMEIRAS], ensure_ascii=False, indent=2))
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
        print(json.dumps(casos(c), ensure_ascii=False, indent=1))
    elif modo == "sha256":
        p = RAIZ + r"\docs\contrato\integracao-openapi.json"
        print(hashlib.sha256(open(p, "rb").read()).hexdigest())
    else:
        sys.exit("modo desconhecido")


main()
