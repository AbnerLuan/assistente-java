r"""Exporta os schemas das ferramentas central_* do Python para o recurso do Java (specs 11a, 11b e 11c, D11/D12/D16).

Uso, com o .venv do repo Python e a EXTRAÇÃO do commit 2615734 (spec 11c, D2: nunca o working tree do repo Python; importa o central.py
de lá; nenhuma rede, nenhum banco). A raiz vem de ``--raiz-python <pasta>`` ou da variável ASSISTENTE_PY_RAIZ; sem uma das duas o
script recusa rodar, e recusa também se o SHA-256 do central.py ou do OpenAPI da raiz não bater:
  git -C C:\Git\pessoal\assistente-py -c core.autocrlf=false -c core.eol=lf archive 2615734 | tar -x -C C:\Temp\par11c\python
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I scripts/paridade/exportar_ferramentas_central.py escrever --todas --raiz-python C:\Temp\par11c\python
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I scripts/paridade/exportar_ferramentas_central.py conferir --raiz-python C:\Temp\par11c\python

``escrever`` grava src/main/resources/central/ferramentas.json (lista na ordem do Python, ``json.dumps(..., ensure_ascii=False,
indent=2)``): sem ``--todas``, as 16 primeiras (de central_lancar a central_compras, a 11a); com ``--todas``, as 37 de
FERRAMENTAS_CENTRAL (a 11c). ``conferir`` não grava: compara o recurso com as 37 e sai com erro se não forem iguais (a paridade o roda
antes de subir qualquer lado). Os módulos que o central.py importa do app (canal, db, locks, relogio) são trocados por módulos vazios:
o import só lê os schemas e não executa nada deles.
"""
import hashlib
import importlib.util
import json
import os
import sys
import types
from pathlib import Path

SHA_CENTRAL = "9613464a977655a5458c83e9489d08397e9dcdc5c69cf8b8aab9db6676286924"
SHA_OPENAPI = "456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f"

RAIZ_JAVA = Path(__file__).resolve().parent.parent.parent
DESTINO = RAIZ_JAVA / "src" / "main" / "resources" / "central" / "ferramentas.json"

PRIMEIRAS = [
    "central_lancar", "central_peso", "central_refeicao", "central_treino", "central_estudo", "central_desfazer",
    "central_resumo", "central_catalogo", "central_carteira", "central_fluxo_mes", "central_lancamentos",
    "central_metas", "central_saude", "central_estudos", "central_proventos", "central_compras",
]


def raiz_do_python() -> Path:
    argv = sys.argv
    raiz = None
    if "--raiz-python" in argv:
        i = argv.index("--raiz-python")
        raiz = argv[i + 1] if i + 1 < len(argv) else None
        del argv[i:i + 2]
    raiz = raiz or os.environ.get("ASSISTENTE_PY_RAIZ")
    if not raiz:
        sys.exit("Recuso rodar sem --raiz-python ou ASSISTENTE_PY_RAIZ (a extração do commit 2615734, não o working tree do repo Python).")
    pasta = Path(raiz)
    for rel, esperado in (("central.py", SHA_CENTRAL), ("docs/contrato/integracao-openapi.json", SHA_OPENAPI)):
        arquivo = pasta / rel
        if not arquivo.is_file() or hashlib.sha256(arquivo.read_bytes()).hexdigest() != esperado:
            sys.exit(f"Recuso rodar: o SHA-256 de {rel} em {pasta} não é o do commit 2615734 ({esperado[:8]}...).")
    return pasta


def carregar_central(raiz: Path):
    for nome in ("canal", "db", "locks", "relogio"):
        sys.modules[nome] = types.ModuleType(nome)
    spec = importlib.util.spec_from_file_location("central", raiz / "central.py")
    modulo = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(modulo)
    return modulo


def exportar(raiz: Path, todas: bool) -> str:
    central = carregar_central(raiz)
    por_nome = {f["name"]: f for f in central.FERRAMENTAS_CENTRAL}
    lista = list(central.FERRAMENTAS_CENTRAL) if todas else [por_nome[n] for n in PRIMEIRAS]
    return json.dumps(lista, ensure_ascii=False, indent=2) + "\n"


def main() -> int:
    raiz = raiz_do_python()
    argumentos = sys.argv[1:]
    modo = next((a for a in argumentos if not a.startswith("--")), "conferir")
    # O conferir compara sempre as 37; o escrever sem --todas grava só as 16 da 11a
    texto = exportar(raiz, "--todas" in argumentos or modo != "escrever")
    if modo == "escrever":
        DESTINO.parent.mkdir(parents=True, exist_ok=True)
        DESTINO.write_bytes(texto.encode("utf-8"))
        print(f"gravado {DESTINO} ({len(json.loads(texto))} ferramentas)")
        return 0
    if modo == "conferir":
        atual = DESTINO.read_bytes().decode("utf-8") if DESTINO.exists() else ""
        if atual != texto:
            print("DIFERENTE: o recurso central/ferramentas.json não é o que o Python exporta agora", file=sys.stderr)
            return 1
        print(f"igual ao Python ({len(json.loads(texto))} ferramentas)")
        return 0
    print("modo desconhecido: use escrever ou conferir", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
