"""Gera o Caddyfile de homologacao (spec 18e, D17): o mesmo da VPS, sem o bloco `tls` (nao ha Let's Encrypt aqui; os
enderecos da homolog.env sao http://). Copia tambem a pasta site/. Uso: gerar-caddyfile.py <pasta-origem> <pasta-destino>."""
import shutil
import sys
from pathlib import Path


def sem_tls(texto: str) -> str:
    saida, i, n = [], 0, len(texto)
    linhas = texto.splitlines(keepends=True)
    while i < len(linhas):
        if linhas[i].strip() == "tls {":
            profundidade = 0
            while i < len(linhas):
                profundidade += linhas[i].count("{") - linhas[i].count("}")
                i += 1
                if profundidade == 0:
                    break
            continue
        saida.append(linhas[i])
        i += 1
    return "".join(saida)


def gerar(origem: Path, destino: Path) -> None:
    destino.mkdir(parents=True, exist_ok=True)
    (destino / "Caddyfile").write_text(sem_tls((origem / "Caddyfile").read_text(encoding="utf-8")), encoding="utf-8", newline="\n")
    # O ponto de montagem do estado do atendimento (spec 19b): o override monta caddy/estado/ da VPS aqui dentro, e um bind aninhado
    # numa pasta :ro so funciona com a pasta ja existindo
    (destino / "estado").mkdir(exist_ok=True)
    site = origem / "site"
    if site.is_dir():
        shutil.copytree(site, destino / "site", dirs_exist_ok=True)


if __name__ == "__main__":
    gerar(Path(sys.argv[1]), Path(sys.argv[2]))
