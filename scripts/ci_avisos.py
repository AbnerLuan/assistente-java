#!/usr/bin/env python3
"""Compara os avisos da compilacao com Error Prone + NullAway com a linha de base versionada (spec 22b, D4).

Uso:
  ./mvnw -B compile -Pavisos | tee avisos.log
  python scripts/ci_avisos.py avisos.log               # confere (exit 1 se houver aviso novo)
  python scripts/ci_avisos.py avisos.log --atualizar   # regrava a linha de base (so para encolher)

A linha de base (config/linha-de-base/error-prone.txt) tem uma linha por aviso, ordenada, no formato
`arquivo | verificacao | mensagem`, sem numero de linha nem coluna: mover codigo nao conta como aviso novo. O mesmo aviso
repetido no mesmo arquivo aparece repetido (a contagem importa).
Aviso a mais que a base: reprova e cita o aviso. Aviso a menos: passa e pede para atualizar o arquivo (encolher a base e
sempre permitido). So stdlib.
"""
import argparse
import re
import sys
from collections import Counter
from pathlib import Path

BASE_PADRAO = Path(__file__).resolve().parent.parent / "config" / "linha-de-base" / "error-prone.txt"
# [WARNING] /caminho/src/main/java/br/.../Arquivo.java:[62,70] [Verificacao] mensagem   (javac puro nao tem [Verificacao])
AVISO = re.compile(r"^\[WARNING\]\s+(?P<arquivo>.+?\.java):\[\d+,\d+\]\s+(?:\[(?P<verificacao>[A-Za-z0-9_]+)\]\s+)?(?P<mensagem>.*\S)\s*$")
RAIZ = "src/main/java/br/com/confirmia/assistente/"
RAIZ_JAVA = "src/main/java/"
MAX_MENSAGEM = 200


def _arquivo_curto(caminho):
    caminho = caminho.replace("\\", "/")
    for raiz in (RAIZ, RAIZ_JAVA):
        if raiz in caminho:
            return caminho.split(raiz, 1)[1]
    return caminho.rsplit("/", 1)[-1]


def extrair(texto):
    """Linhas da base (com repeticao) para os avisos do log do Maven."""
    linhas = []
    for linha in texto.splitlines():
        m = AVISO.match(linha.rstrip("\r"))
        if not m:
            continue
        mensagem = " ".join(m["mensagem"].split())[:MAX_MENSAGEM]
        linhas.append(f"{_arquivo_curto(m['arquivo'])} | {m['verificacao'] or 'javac'} | {mensagem}")
    return sorted(linhas)


def ler_base(caminho):
    if not Path(caminho).is_file():
        return []
    return [l for l in Path(caminho).read_text(encoding="utf-8").splitlines() if l.strip() and not l.startswith("#")]


def comparar(atual, base):
    """(novos, sumiram) como listas de linhas, respeitando a contagem de repeticoes."""
    a, b = Counter(atual), Counter(base)
    return sorted((a - b).elements()), sorted((b - a).elements())


def gravar_base(caminho, linhas):
    Path(caminho).parent.mkdir(parents=True, exist_ok=True)
    Path(caminho).write_text("".join(l + "\n" for l in linhas), encoding="utf-8", newline="\n")


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("log", help="saida do `mvnw compile -Pavisos` (sem -q)")
    p.add_argument("--base", default=str(BASE_PADRAO))
    p.add_argument("--atualizar", action="store_true", help="regrava a linha de base com os avisos atuais")
    args = p.parse_args(argv)

    texto = Path(args.log).read_text(encoding="utf-8", errors="replace")
    if "BUILD SUCCESS" not in texto:
        print("::error::a compilacao nao terminou com BUILD SUCCESS: sem avisos para comparar")
        return 1
    atual = extrair(texto)
    base = ler_base(args.base)
    if args.atualizar:
        gravar_base(args.base, atual)
        print(f"linha de base gravada: {len(atual)} avisos em {args.base}")
        return 0

    # Error Prone desligado em silencio faria todos os avisos "sumirem": a base com avisos de verificacao e o log sem nenhum reprova
    if any(" | javac | " not in l for l in base) and not any(" | javac | " not in l for l in atual):
        print("::error::o log nao tem nenhum aviso do Error Prone/NullAway, mas a linha de base tem: o -Pavisos rodou?")
        return 1

    novos, sumiram = comparar(atual, base)
    print(f"avisos: {len(atual)} (linha de base: {len(base)}), novos: {len(novos)}, a menos: {len(sumiram)}")
    for linha in novos:
        print(f"::error::aviso novo (nao esta na linha de base): {linha}")
    if sumiram:
        print(f"::warning::{len(sumiram)} aviso(s) da linha de base deixaram de existir: encolha a base com "
              f"`python scripts/ci_avisos.py {args.log} --atualizar` e inclua o arquivo no commit")
        for linha in sumiram[:20]:
            print(f"  a menos: {linha}")
    return 1 if novos else 0


if __name__ == "__main__":
    sys.exit(main())
