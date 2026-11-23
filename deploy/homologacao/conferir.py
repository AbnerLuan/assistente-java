"""Recusa subir a homologacao em situacoes inseguras (spec 18e, D17). Uso: conferir.py [--raiz-python PASTA].
Sai com 0 se tudo certo; com 1 listando cada recusa. Nao fala com a rede; so le arquivos (e pergunta ao docker local pelos volumes)."""
import os
import re
import subprocess
import sys
from pathlib import Path
from urllib.parse import urlparse

AQUI = Path(__file__).resolve().parent
RAIZ_JAVA = AQUI.parents[1]
# Nomes que so existem dentro das redes internas da homologacao (ou o loopback)
HOSTS_PERMITIDOS = {"localhost", "127.0.0.1", "falsos", "evolution", "postgres", "redis", "caddy", "assistente",
                    "assistente-java", "transcritor", "atendimento", "proxy"}
SUFIXOS_PERMITIDOS = (".homolog", ".localhost")
URL = re.compile(r"https?://[^\s'\"<>,)]+")
# O que nao e URL de servico: documentacao e esquemas de XML no texto dos arquivos nao entram (so valores de variavel)
ARQUIVOS_COM_URL = ("homolog.env", "override-python.yml", "override-java.yml", "atendimento.env", "atendimento-gateway.env")


def urls_fora_da_rede(pasta: Path) -> list[str]:
    falhas = []
    for nome in ARQUIVOS_COM_URL:
        arq = pasta / nome
        if not arq.exists():
            continue
        for numero, linha in enumerate(arq.read_text(encoding="utf-8").splitlines(), 1):
            if linha.lstrip().startswith("#"):
                continue
            for url in URL.findall(linha):
                host = (urlparse(url).hostname or "").lower()
                if host not in HOSTS_PERMITIDOS and not host.endswith(SUFIXOS_PERMITIDOS):
                    falhas.append(f"{nome}:{numero}: URL fora da rede da homologacao (host '{host}')")
    return falhas


def bancos_de_verdade(raizes: list[Path]) -> list[str]:
    achados = []
    for raiz in raizes:
        if not raiz.is_dir():
            continue
        for raiz_dir, dirs, arquivos in os.walk(raiz):
            dirs[:] = [d for d in dirs if d not in {".git", "node_modules", "target", ".venv"}]
            achados += [f"memoria.db* em {Path(raiz_dir) / a}" for a in arquivos if a.startswith("memoria.db")]
    return achados


def envs_reais(raizes: list[Path]) -> list[str]:
    achados = []
    for raiz in raizes:
        for nome in (".env", ".env.atendimento"):
            if (raiz / nome).is_file():
                achados.append(f".env real em {raiz / nome}")
    return achados


def volumes_do_pc_em_risco(pasta: Path, volumes_do_pc: list[str]) -> list[str]:
    """Com o socket do Docker Desktop montado na vps-falsa, os volumes assistente_* do PC seriam usados (e parados) por
    engano. Com o dockerd interno (o desenho atual) eles nao sao vistos: so e recusa se o socket for montado."""
    compose = (pasta / "vps-falsa.yml").read_text(encoding="utf-8") if (pasta / "vps-falsa.yml").exists() else ""
    usa_socket = any("docker.sock" in x for x in compose.splitlines() if not x.lstrip().startswith("#"))
    if usa_socket and volumes_do_pc:
        return [f"volumes assistente_* ja existem no Docker do PC ({len(volumes_do_pc)}) e a vps-falsa usa o socket dele"]
    return []


def volumes_locais() -> list[str]:
    try:
        saida = subprocess.run(["docker", "volume", "ls", "-q", "--filter", "name=assistente_"], capture_output=True,
                               text=True, timeout=30).stdout
    except (OSError, subprocess.SubprocessError):
        return []
    return [v for v in saida.split() if v.startswith("assistente_")]


def conferir(pasta: Path, raizes: list[Path], volumes_do_pc: list[str]) -> list[str]:
    return urls_fora_da_rede(pasta) + bancos_de_verdade(raizes) + envs_reais(raizes + [pasta]) \
        + volumes_do_pc_em_risco(pasta, volumes_do_pc)


def main(argv: list[str]) -> int:
    raiz_py = os.environ.get("ASSISTENTE_PY_RAIZ", r"C:\Temp\par11c\python")
    if "--raiz-python" in argv:
        raiz_py = argv[argv.index("--raiz-python") + 1]
    falhas = conferir(AQUI, [RAIZ_JAVA, Path(raiz_py)], volumes_locais())
    for f in falhas:
        print("RECUSADO:", f)
    if not falhas:
        print("conferir.py: ok")
    return 1 if falhas else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
