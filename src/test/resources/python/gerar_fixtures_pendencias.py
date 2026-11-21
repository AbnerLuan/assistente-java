r"""Gera os valores fixados dos testes da spec 11b (pendencias, revisao do mes e chaves das rotinas) a partir do Python 3.13
(funcoes puras e executores com _chamar/_gravar trocados por captura, sem rede, sem banco). O Python manda: os textos de erro, os
corpos que iriam a Central e as chaves das reservas saem daqui.

Uso (na raiz do repo Java), com o Python do repo Assistente:
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I src/test/resources/python/gerar_fixtures_pendencias.py --raiz-python C:\Temp\par11c\python > src/test/resources/central/pendencias-python-11b.json

`canal`, `db` e `locks` entram como stubs; `relogio` e um stub com o instante fixo 2026-10-22T10:00-03:00 (13:00Z), o mesmo do
RelogioDeTeste da spec 11b. Nenhum dado real: todas as entradas sao inventadas aqui.
"""
import asyncio
import hashlib
import importlib.util
import json
import os
import sys
import types
from datetime import UTC, date, datetime
from zoneinfo import ZoneInfo



def _raiz():
    """A raiz do Python (spec 11c, D2): a extracao do commit 2615734, de --raiz-python <pasta> ou de ASSISTENTE_PY_RAIZ."""
    raiz = None
    if "--raiz-python" in sys.argv:
        i = sys.argv.index("--raiz-python")
        raiz = sys.argv[i + 1] if i + 1 < len(sys.argv) else None
        del sys.argv[i:i + 2]
    raiz = raiz or os.environ.get("ASSISTENTE_PY_RAIZ")
    if not raiz:
        sys.exit("Recuso rodar sem --raiz-python ou ASSISTENTE_PY_RAIZ (a extracao do commit 2615734, nao o working tree do repo Python).")
    return raiz


RAIZ = _raiz()
SP = ZoneInfo("America/Sao_Paulo")
AGORA_UTC = datetime(2026, 10, 22, 13, 0, 0, tzinfo=UTC)


def carregar_central(hoje):
    for nome in ("canal", "db", "locks"):
        sys.modules[nome] = types.ModuleType(nome)
    rel = types.ModuleType("relogio")
    rel.agora_utc = lambda: AGORA_UTC
    rel.agora = lambda: AGORA_UTC.astimezone(SP).replace(tzinfo=None)
    rel.agora_no_fuso = lambda fuso: AGORA_UTC.astimezone(ZoneInfo(fuso))
    rel.hoje = lambda: hoje["valor"]
    rel.monotonico = lambda: 0.0
    sys.modules["relogio"] = rel
    spec = importlib.util.spec_from_file_location("central", os.path.join(RAIZ, "central.py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def t(v):
    if v is None:
        return {"t": "null"}
    if isinstance(v, bool):
        return {"t": "bool", "v": v}
    if isinstance(v, int):
        return {"t": "int", "v": str(v)}
    if isinstance(v, float):
        return {"t": "float", "v": repr(v)}
    if isinstance(v, str):
        return {"t": "str", "v": v}
    return {"t": "json", "v": v}


TITULOS = [
    "Pagar IPVA", "  Pagar IPVA  ", "", "   ", "\t\n ", None, 123, ["Pagar"], {"t": 1}, True, "a" * 200, "a" * 201, "😀" * 100,
    "😀" * 101, "a" * 199 + "😀", "a" * 198 + "😀", "ç" * 200, "e\u0301" * 100, "e\u0301" * 100 + "x", "  " + "a" * 200 + "  ",
    "\u00a0" + "a" * 200 + "\u00a0", "\u00a0\u2003", "\u2028", "Pagar\nIPVA", "Pagar\rIPVA", "Pagar\r\nIPVA", "Pagar\u2028IPVA",
    "Pagar\u2029IPVA", "Pagar\x85IPVA", "Pagar\x0bIPVA", "Pagar\x0cIPVA", "Pagar\x1cIPVA", "Pagar\x1dIPVA", "Pagar\x1eIPVA",
    "Pagar\x1fIPVA", "Pagar\x00IPVA", "Pagar\tIPVA", "Pagar\x07IPVA", "Pagar\x1bIPVA", "Pagar\x7fIPVA", "Pagar\x9fIPVA",
    "Pagar \ud800 IPVA", "Pagar \udfff IPVA", "\udc00", "Pagar \ud83d", "Pagar \u202eIPVA\u202c ação 😀 \u200fשלום",
    "مرحبا שלום " * 18, "a\n\x07\ud800" + "b" * 300, "a\x07\ud800" + "b" * 300, "a\ud800" + "b" * 300, "x\u200bx", "\ufeffx",
    "Pagar\x85", "\x85Pagar", "Pagar\u0085\u0085", "ＩＰＶＡ", "IPVA'x\"y", "1.5", 1.5,
]

OBSERVACOES = [
    None, "", "   ", "cota única", "  cota única  ", "x" * 1000, "x" * 1001, "😀" * 500, "😀" * 501, "linha 1\nlinha 2", 123, ["a"],
    True, {"a": 1}, 1.5, "  " + "x" * 1000 + "  ", "\u00a0" + "x" * 1000, "obs \udfff", "\ud800", "ok \ud83d", "\u00a0", "\x85",
    "a\x00b",
]

PRAZOS = [
    None, "", "   ", "2026-10-24", " 2026-10-24 ", "2028-02-29", "2027-02-29", "2026-02-30", "2026-13-01", "2026-00-10",
    "22/10/2026", "2026-1-5", "amanhã", "2026-10-22T08:00", 20261022, "２０２６-10-22", "2026-10-22x", ["2026-10-22"], True, 1.5,
    "2026-10-22\n", "0001-01-01", "9999-12-31", "0000-01-01", "2026-10-22\u00a0",
]

PRIORIDADES = [
    None, "", "   ", "alta", " Normal ", "ALTA", "normal", "urgente", "BAIXA", 1, ["ALTA"], "ALTA!", True, "ação", "it's", "a\nb",
    "\u00a0alta", "ALTA\u00a0", "Alta Normal", {"p": 1}, 1.5,
]

LEMBRAR = [
    None, "", "   ", "2026-10-22T11:00", "2026-10-22 11:00:00", "2036-01-15T08:00", "2036-12-31T23:59:59", "2026-10-22T11:00:00.5",
    "  2026-10-22T11:00  ", "2026-10-22 14:00:00Z", "2036-05-25T08:00:00-03:00", "2036-05-25T11:00:00.123456Z",
    "2036-05-25T11:00:00.5+00:00", "2036-05-25T08:00-03:00", "2036-05-25T20:00:00+09:00", " 2036-05-25 08:00:00-03:00 ",
    "2026-10-23T20:00:00+18:00", "2026-10-23T20:00:00+18:01", "2026-10-22T14:00:00+19:00", "2026-10-22T14:00:00-18:01",
    "2026-10-22T14:00:00-18:00", "2026-10-22T10:01:00", "2026-10-22T13:01:00Z", "2026-10-22T10:00:59", "2026-10-22T10:00:00",
    "2026-10-22T10:00:30", "2026-10-22T09:59:00", "2026-10-22T13:00:59Z", "2026-10-22T13:00:00Z", "2026-10-22T09:00:00-03:00",
    "2026-10-22T16:00:00+09:00", "2020-01-01T08:00", "2020-01-01T08:00:00Z", "2026-01-01T00:00:00-03:00", "+19:00",
    "2026-13-01T08:00", "amanhã 8h", "amanhã às 8h", "2036-05-25", "2036-05-25T8:00", "2036-05-25T08:00:00+0300",
    "2036-05-25T24:00", "2036-02-30T08:00", "2036-05-25t08:00", "2036-05-25T08:00:00-03:00[America/Sao_Paulo]",
    "2036-06-30T23:59:60Z", "2036-05-25T08:00:00.1234567Z", 20360525, ["2036-05-25T08:00"], True, "２０３６-05-25T08:00",
    "2036-05-25T08:00\n", "2036-05-25T08:00:00Z\x00", "2036-05-25T08:00 -03:00", "2036-05-25T08:00:00-03", "2037-01-01T01:30:00Z",
    "2036-12-31T22:30", "2036-05-25T08:00:00z", "2036-05-25T08:00:00+03:00:30", "2036-05-25T08:00:00,5Z", "9999-12-31T23:59:59Z",
    "9999-12-31T23:59:59-03:00", "0001-01-01T00:00:00Z", "0001-01-01T00:00:00+03:00", "2036-05-25T08:00:00+00:00\u00a0",
    "\u00a02036-05-25T08:00", 1.5,
]

STATUS = [
    None, "", "   ", "feito", "A_FAZER", "a fazer", "todas", "TODAS", " Feito ", "a_fazer", "feitos", "PENDENTE", "A FAZER!", 1,
    ["FEITO"], True, "a  fazer", "TODOS", "a\u00a0fazer", "Todas", 1.5,
]

ATES = [
    None, "", "   ", "2036-10-22", "2026-02-30", "ontem", "2026/10/22", 5, "2026-10-22T08:00", ["2026-10-22"], True, "２０２６-10-22",
    " 2036-10-22 ", "2028-02-29",
]

IDS = [
    7, "7", " 12 ", 7.0, 2**63 - 1, 1, 0, -1, "abc", "", "7.0", 1.5, True, False, 2**63, "٧", [7], {"id": 7}, "-1", "0", "+7", "7 8",
    "0x7", "1e3", 1e300, "९", None, "\u00a07\u00a0", " 007 ", "00", 2**70, "9223372036854775807", "9223372036854775808", float("nan"),
]

COMPETENCIAS = [
    None, "", "   ", "\n", "2026-09", " 2026-09 ", "2026-13", "2026-00", "2026-9", "26-09", "2026-09-01", "../etc", "..",
    "2026-09/../..", "2026/09", "2026-09/enviada", "2026-09?x=1", "setembro", "9", 202609, ["2026-09"], {"a": 1}, True,
    "２０２６-09", "2026-09\x00", "2026-09#", "%2e%2e", "2026-09\r\nX: y", 1.5, "٢٠٢٦-٠٩", "0000-01", "9999-12", "2026-09\n",
    "\t2026-09", "2026-09\u00a0",
]

HOJES = [date(2026, 10, 15), date(2026, 1, 15), date(2027, 1, 1), date(2027, 1, 31), date(2027, 2, 1), date(2026, 12, 31),
         date(2024, 3, 31), date(2000, 1, 15), date(2026, 3, 1), date(2028, 3, 1)]

ITENS_LEMBRETE = [
    {"id": 7, "texto": "Pagar IPVA", "lembrarEm": "2026-10-22T11:00:00Z"},
    {"id": 7, "lembrarEm": "2026-10-18T08:00:00-03:00"},
    {"id": 7, "lembrarEm": "  2026-10-18T11:00:00.000Z  "},
    {"id": 7, "lembrarEm": "2026-10-18T08:00:00"},
    {"id": 7, "lembrarEm": "amanhã"},
    {"id": 7, "lembrarEm": "2026-10-18 11:00:00+00:00"},
    {"id": 7, "lembrarEm": "2026-10-18T14:00:00+03:00"},
    {"id": 7, "lembrarEm": "2026-10-18"},
    {"id": 7, "lembrarEm": "2026-10-18T11:00:00z"},
    {"id": 7, "lembrarEm": "20261018T110000Z"},
    {"id": 7, "lembrarEm": "2026-10-18T11:00:00.1234567Z"},
    {"id": 7, "lembrarEm": "2026-W42-1T10:00"},
    {"id": 7, "lembrarEm": "0001-01-01T00:00:00Z"},
    {"id": 7, "lembrarEm": "0001-01-01T00:00:00+03:00"},
    {"id": 7, "lembrarEm": "9999-12-31T23:59:59Z"},
    {"id": 7, "lembrarEm": "9999-12-31T23:59:59-03:00"},
    {"id": 7, "lembrarEm": "2026-10-18T11:00:00+00:00\u00a0"},
    {"id": 7, "lembrarEm": "2026-10-18T11:00:00+24:00"},
    {"id": 7, "lembrarEm": "2026-10-18T11:00:00,5Z"},
    {"id": True, "lembrarEm": "x"}, {"id": 0, "lembrarEm": "x"}, {"id": -3, "lembrarEm": "x"}, {"id": 4}, {"id": 4, "lembrarEm": ""},
    {"id": 4, "lembrarEm": "   "}, {"id": "4", "lembrarEm": "x"}, {"id": 7.0, "lembrarEm": "x"}, {"id": 4, "lembrarEm": 5},
    {"id": 4, "lembrarEm": ["x"]}, {"id": None, "lembrarEm": "x"}, {"lembrarEm": "x"}, {"id": 2**63 - 1, "lembrarEm": "x"},
    {"id": 2**63, "lembrarEm": "x"}, {"id": 7, "lembrarEm": "\u00a0x\u00a0"}, {"id": 7, "lembrarEm": "x\ud800"},
]

TEXTOS_LEMBRETE = [
    {"texto": "Pagar IPVA", "titulo": "T"}, {"texto": "  A  ", "observacao": "  B  "}, {"titulo": "Ligar 😀 \u202edentista", "observacao": "ação\nlinha 2"},
    {}, {"texto": None, "titulo": None}, {"texto": 5, "titulo": 6}, {"texto": "", "titulo": "T"}, {"texto": "   ", "titulo": "   "},
    {"texto": "A", "observacao": None}, {"texto": "A", "observacao": ""}, {"texto": "A", "observacao": "   "}, {"texto": "A", "observacao": 5},
    {"texto": "A", "observacao": ["x"]}, {"texto": "A", "observacao": True}, {"texto": "\u00a0A\u00a0", "observacao": "\u00a0B\u00a0"},
    {"texto": "A\x85", "observacao": "\x85B"}, {"texto": "x" * 5000 + "😀"}, {"texto": "A", "observacao": "B\nC\n"},
    {"texto": {"a": 1}, "titulo": "T"},
]

ITENS_REVISAO = [
    {"competencia": "2026-09", "geradaEm": "2026-10-01T15:00:00Z", "texto": "T"},
    {"competencia": "2026-09", "geradaEm": " 2026-10-01T15:00:00Z ", "texto": "  T  "},
    {"competencia": "2026-09", "geradaEm": "2026-10-01T15:00:00Z"},
    {"competencia": "2026-09", "geradaEm": "2026-10-01T15:00:00Z", "texto": ""},
    {"competencia": "2026-09", "geradaEm": "2026-10-01T15:00:00Z", "texto": None},
    {"competencia": "2026-09", "geradaEm": "2026-10-01T15:00:00Z", "texto": 5},
    {"competencia": "2026-09", "geradaEm": "2026-10-01T15:00:00Z", "texto": ["a"]},
    {"competencia": "2026-09", "geradaEm": "2026-10-01T15:00:00Z", "texto": "\n\t \u00a0"},
    {"competencia": "2026-09", "geradaEm": "2026-10-01T15:00:00Z", "texto": "\u00a0T\u00a0"},
    {"competencia": "2026-09", "geradaEm": "2026-10-01T15:00:00Z", "texto": "T\x85"},
    {"competencia": "2026-09", "geradaEm": "\u00a02026-10-01T15:00:00Z\u00a0", "texto": "T"},
    {"competencia": "2026-09", "geradaEm": "", "texto": "T"}, {"competencia": "2026-09", "geradaEm": "   ", "texto": "T"},
    {"competencia": "2026-09", "geradaEm": 5, "texto": "T"}, {"competencia": "2026-09", "geradaEm": [], "texto": "T"},
    {"competencia": "2026-09", "geradaEm": {"a": 1}, "texto": "T"}, {"competencia": "2026-09", "geradaEm": True, "texto": "T"},
    {"competencia": "2026-09", "texto": "T"}, {"geradaEm": "2026-10-01T15:00:00Z", "texto": "T"},
    "x", 5, None, [], {"competencia": 5, "geradaEm": "G", "texto": "T"},
] + [
    {"competencia": c, "geradaEm": "2026-10-01T15:00:00Z", "texto": "T"}
    for c in ["2026-13", "2026-00", "2026-9", "26-09", "2026-09-01", "../etc", "..", "2026-09/../x", "2026/09", "2026-09/enviada",
              "2026-09\n", " 2026-09", "2026-09 ", "２０２６-09", "2026-09?x=1", "2026-09#", "%2e%2e", "", 202609, ["2026-09"],
              "setembro", "2026-09\x00", "٢٠٢٦-٠٩", "0000-01", "9999-12", "2026-12", "2026-01"]
]


def main():
    hoje = {"valor": date(2026, 10, 22)}
    c = carregar_central(hoje)
    capturado = {}
    corpo_atual = {"corpo": {}}

    async def falso_chamar(metodo, caminho, rotulo, *, json_corpo=None, params=None, chave=None, acao=None, aceita_lista=False):
        capturado.update({"metodo": metodo, "caminho": caminho, "params": params, "corpo": json_corpo, "chave": chave})
        return corpo_atual["corpo_status"], corpo_atual["corpo"], {}

    async def falso_gravar(caminho, rotulo, corpo):
        capturado.update({"metodo": "POST", "caminho": caminho, "params": None, "corpo": corpo})
        return c.Gravado("d", "k", False, False, None)

    c._chamar = falso_chamar
    c._gravar = falso_gravar
    c._conferir = lambda conversa: None

    def rodar(nome, args, status=200, corpo=None):
        capturado.clear()
        corpo_atual["corpo"] = {} if corpo is None else corpo
        corpo_atual["corpo_status"] = status
        try:
            saida = asyncio.run(c.EXECUTORES_CENTRAL[nome]({"jid": "x", "id": 1}, **args))
            return {"saida": saida, "erro": None, "pedido": dict(capturado)}
        except Exception as e:  # noqa: BLE001
            return {"saida": None, "erro": str(e), "pedido": dict(capturado)}

    def fecho(r):
        # o que o teste Java compara: erro, corpo (com a ordem das chaves), caminho e query
        p = r["pedido"]
        return {"erro": r["erro"], "caminho": p.get("caminho"), "params": p.get("params"), "corpo": p.get("corpo")}

    out = {}

    def sec(nome):
        out[nome] = []
        return out[nome]

    s = sec("titulo")
    for v in TITULOS:
        s.append({"entrada": t(v), **fecho(rodar("central_pendencia_criar", {"titulo": v}))})
    s = sec("observacao")
    for v in OBSERVACOES:
        s.append({"entrada": t(v), **fecho(rodar("central_pendencia_criar", {"titulo": "X", "observacao": v}))})
    s = sec("prazo")
    for v in PRAZOS:
        s.append({"entrada": t(v), **fecho(rodar("central_pendencia_criar", {"titulo": "X", "prazo": v}))})
    s = sec("prioridade")
    for v in PRIORIDADES:
        s.append({"entrada": t(v), **fecho(rodar("central_pendencia_criar", {"titulo": "X", "prioridade": v}))})
    s = sec("lembrar_em")
    for v in LEMBRAR:
        s.append({"entrada": t(v), **fecho(rodar("central_pendencia_criar", {"titulo": "X", "lembrar_em": v}))})
    s = sec("status")
    for v in STATUS:
        s.append({"entrada": t(v), **fecho(rodar("central_pendencias", {"status": v}, corpo={"texto": "T"}))})
    s = sec("ate")
    for v in ATES:
        s.append({"entrada": t(v), **fecho(rodar("central_pendencias", {"ate": v}, corpo={"texto": "T"}))})
    s = sec("id")
    for v in IDS:
        for nome in ("central_pendencia_concluir", "central_pendencia_reabrir"):
            r = fecho(rodar(nome, {"id": v}))
            s.append({"ferramenta": nome, "entrada": t(v), **r})
    s = sec("revisao")
    for h in HOJES:
        hoje["valor"] = h
        r = fecho(rodar("central_revisao", {}, corpo={"texto": "T"}))
        s.append({"hoje": h.isoformat(), "entrada": t(None), **r})
        r = fecho(rodar("central_revisao", {"competencia": "   "}, corpo={"texto": "T"}))
        s.append({"hoje": h.isoformat(), "entrada": t("   "), **r})
    hoje["valor"] = date(2026, 10, 22)
    for v in COMPETENCIAS:
        r = fecho(rodar("central_revisao", {"competencia": v}, corpo={"texto": "T"}))
        s.append({"hoje": "2026-10-22", "entrada": t(v), **r})
    s = sec("chave_lembrete")
    for i in ITENS_LEMBRETE:
        try:
            k = c._chave_do_lembrete(i)
            r = {"chave": None if k is None else [k[0], k[1]], "erro": None}
        except Exception as e:  # noqa: BLE001
            r = {"chave": None, "erro": type(e).__name__}
        s.append({"item": i, **r})
    s = sec("texto_lembrete")
    for i in TEXTOS_LEMBRETE:
        s.append({"item": i, "texto": c._texto_do_lembrete(i)})
    s = sec("chave_revisao")
    for i in ITENS_REVISAO:
        k = c._chave_da_revisao(i)
        s.append({"item": i, "chave": None if k is None else list(k)})
    print(json.dumps(out, ensure_ascii=True, indent=0))


if __name__ == "__main__":
    main()
