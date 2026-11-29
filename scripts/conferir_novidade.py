#!/usr/bin/env python3
"""Spec H (CAH.4): confere que uma entrega que muda o produto acrescentou a entrada em src/main/resources/novidades.md.

Uso (o passo "escrever a novidade" do /abner:entrega, antes do PR): python scripts/conferir_novidade.py [--interna]
Compara a branch com origin/main (git diff origin/main...HEAD). Mudou src/main/** ou frontend/src/** (fora dos testes) e o
novidades.md nao mudou: sai com 1. --interna declara mudanca so interna (refatoracao, esteira) e dispensa a entrada.
Sem origin/main ou sem git: avisa e sai com 0 (nao da para comparar; a CI nao roda este script). So stdlib.
"""
import subprocess
import sys

NOVIDADES = "src/main/resources/novidades.md"
DO_PRODUTO = ("src/main/", "frontend/src/")


def muda_o_produto(arquivos):
    """True se algum arquivo e codigo ou recurso do produto (testes e specs nao contam)."""
    for a in (x.strip() for x in arquivos):
        if a == NOVIDADES or not a.startswith(DO_PRODUTO):
            continue
        if a.endswith(".spec.ts"):
            continue
        return True
    return False


def falta_novidade(arquivos):
    arquivos = [a.strip() for a in arquivos if a.strip()]
    return muda_o_produto(arquivos) and NOVIDADES not in arquivos


def main(argv):
    try:
        saida = subprocess.run(["git", "diff", "--name-only", "origin/main...HEAD"], capture_output=True, text=True, check=True).stdout
    except Exception as erro:
        print(f"aviso: nao deu para comparar com origin/main ({type(erro).__name__}); novidade nao conferida")
        return 0
    if falta_novidade(saida.splitlines()):
        if "--interna" in argv:
            print("mudanca so interna declarada: sem entrada em novidades.md")
            return 0
        print(f"falta a entrada em {NOVIDADES} (uma entrada no topo, em linguagem de quem usa; mudanca so interna: --interna)")
        return 1
    print("novidade ok")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
