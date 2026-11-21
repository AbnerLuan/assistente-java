r"""Exporta os schemas das ferramentas central_* do Python para o recurso do Java (spec 11a, D11).

Uso, com o Python do repo Assistente (importa o central.py de lá; nenhuma rede, nenhum banco):
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I scripts/paridade/exportar_ferramentas_central.py escrever
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I scripts/paridade/exportar_ferramentas_central.py conferir

``escrever`` grava src/main/resources/central/ferramentas.json (lista na ordem do Python, ``json.dumps(..., ensure_ascii=False,
indent=2)``): as 16 primeiras, de central_lancar a central_compras. A 11b regrava com as 21 (``--todas``).
``conferir`` não grava: sai com erro se o recurso do Java não for igual ao que o Python exportaria agora (a paridade o roda antes de
subir qualquer lado). Os módulos que o central.py importa do app (canal, db, locks, relogio) são trocados por módulos vazios: o
import só lê os schemas e não executa nada deles.
"""
import importlib.util
import json
import sys
import types
from pathlib import Path

RAIZ_PYTHON = Path(r"C:\Git\pessoal\assistente-py")
RAIZ_JAVA = Path(__file__).resolve().parent.parent.parent
DESTINO = RAIZ_JAVA / "src" / "main" / "resources" / "central" / "ferramentas.json"

PRIMEIRAS = [
    "central_lancar", "central_peso", "central_refeicao", "central_treino", "central_estudo", "central_desfazer",
    "central_resumo", "central_catalogo", "central_carteira", "central_fluxo_mes", "central_lancamentos",
    "central_metas", "central_saude", "central_estudos", "central_proventos", "central_compras",
]


def carregar_central():
    for nome in ("canal", "db", "locks", "relogio"):
        sys.modules[nome] = types.ModuleType(nome)
    spec = importlib.util.spec_from_file_location("central", RAIZ_PYTHON / "central.py")
    modulo = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(modulo)
    return modulo


def exportar(todas: bool) -> str:
    central = carregar_central()
    por_nome = {f["name"]: f for f in central.FERRAMENTAS_CENTRAL}
    lista = list(central.FERRAMENTAS_CENTRAL) if todas else [por_nome[n] for n in PRIMEIRAS]
    return json.dumps(lista, ensure_ascii=False, indent=2) + "\n"


def main() -> int:
    argumentos = sys.argv[1:]
    todas = "--todas" in argumentos
    modo = next((a for a in argumentos if not a.startswith("--")), "conferir")
    texto = exportar(todas)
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
