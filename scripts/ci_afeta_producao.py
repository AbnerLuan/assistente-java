#!/usr/bin/env python3
"""Diz se um push na main muda algo que vai para a producao (spec 18f, CA18.75).

false so quando TODOS os arquivos de `git diff --name-only HEAD^1 HEAD` estao em docs/**, .claude/**, deploy/tests/**,
scripts/tests/** ou sao *.md (CLAUDE.md inclusive: nao entra na imagem), exceto frontend/**,
docs/guias/** (spec 20b) e src/main/resources/novidades.md (spec H: vai na imagem), que entram na imagem. Diff vazio ou qualquer erro: true
(falha segura). Escreve `afeta_producao=<true|false>` em $GITHUB_OUTPUT, se definido. So stdlib.
"""
import os
import subprocess
import sys

# docs/guias/ e frontend/ entram na imagem (spec 20b) e o src/main/resources/novidades.md tambem (spec H: tela Atualizacoes): afetam a producao, mesmo os *.md
COM_EFEITO = ("docs/guias/", "frontend/", "src/main/resources/novidades.md")
SEM_EFEITO = ("docs/", ".claude/", "deploy/tests/", "scripts/tests/")


def afeta(arquivos):
    arquivos = [a.strip() for a in arquivos if a.strip()]
    if not arquivos:
        return True
    return not all(not a.startswith(COM_EFEITO) and (a.startswith(SEM_EFEITO) or a.endswith(".md")) for a in arquivos)


def main():
    try:
        saida = subprocess.run(["git", "diff", "--name-only", "HEAD^1", "HEAD"], capture_output=True, text=True, check=True).stdout
        valor = afeta(saida.splitlines())
    except Exception as erro:  # falha segura
        print(f"::warning::nao deu para comparar com HEAD^1 ({type(erro).__name__}): assumindo que afeta a producao")
        valor = True
    if not valor:
        print("::notice::push so de docs/testes: publicar e deploy pulados (nada que va para a imagem mudou)")
    linha = f"afeta_producao={'true' if valor else 'false'}"
    print(linha)
    if os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as f:
            f.write(linha + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
