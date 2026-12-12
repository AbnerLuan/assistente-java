#!/usr/bin/env python3
"""Imprime a maior versao do Flyway em src/main/resources/db/migration (o valor do build-arg FLYWAY_ROTULO da imagem).

O Dockerfile grava esse numero no label br.com.confirmia.flyway, que o atualizar-java.sh confere no deploy e no rollback.
Uso: python scripts/ci_rotulo_flyway.py   (sai com 1 se nao achar nenhuma migracao). So stdlib.
"""
import re
import sys
from pathlib import Path

PASTA = Path(__file__).resolve().parent.parent / "src/main/resources/db/migration"


def maior_versao(pasta=PASTA):
    versoes = [int(m.group(1)) for f in pasta.glob("V*__*.sql") if (m := re.match(r"V(\d+)__", f.name))]
    return max(versoes) if versoes else None


if __name__ == "__main__":
    v = maior_versao()
    if v is None:
        print("nenhuma migracao em db/migration", file=sys.stderr)
        sys.exit(1)
    print(v)
