"""Prepara a homologacao (spec 18e, D17), no PC, antes de subir a vps-falsa: confere, constroi as imagens (fora do
dockerd interno, que nao tem rede), e deixa tudo em deploy/homologacao/estado/ (fora do git): imagens-*.tar, python.tar
(o commit 2615734 do Python, extraido) e java.tar (git archive do HEAD deste repo). Uso: preparar.py [--raiz-python PASTA].
Nada aqui toca nos volumes, redes ou imagens do PC alem das tags homolog/*."""
import os
import shutil
import subprocess
import sys
import tarfile
import tempfile
from pathlib import Path

import conferir

AQUI = Path(__file__).resolve().parent
RAIZ_JAVA = AQUI.parents[1]
ESTADO = AQUI / "estado"
BASES = ["postgres:16-alpine", "redis:7-alpine", "caddy:2-alpine", "python:3.13-slim"]


def rodar(*cmd, **kw):
    print("+", " ".join(str(c) for c in cmd), flush=True)
    subprocess.run([str(c) for c in cmd], check=True, **kw)


def main(argv):
    raiz_py = Path(os.environ.get("ASSISTENTE_PY_RAIZ", r"C:\Temp\par11c\python"))
    if "--raiz-python" in argv:
        raiz_py = Path(argv[argv.index("--raiz-python") + 1])
    if conferir.main(["--raiz-python", str(raiz_py)]) != 0:
        return 1
    ESTADO.mkdir(exist_ok=True)
    rodar("docker", "build", "-q", "-t", "homolog/assistente-py:2615734", raiz_py)
    rodar("docker", "build", "-q", "-t", "homolog/assistente-java:local", "--build-arg", "REVISION=homolog",
          "--build-context", f"painel={raiz_py / 'frontend'}", "--build-context", f"guias={raiz_py / 'docs'}", RAIZ_JAVA)
    rodar("docker", "build", "-q", "-t", "homolog-falsos:latest", AQUI / "falsos")
    with tempfile.TemporaryDirectory() as tmp:
        ctx = Path(tmp)
        shutil.copy(RAIZ_JAVA / "transcritor" / "servidor.py", ctx / "servidor.py")
        shutil.copytree(AQUI / "transcritor-falso" / "faster_whisper", ctx / "faster_whisper")
        shutil.copy(AQUI / "transcritor-falso" / "Dockerfile", ctx / "Dockerfile")
        rodar("docker", "build", "-q", "-t", "homolog/assistente-transcritor:local", ctx)
    rodar("docker", "save", "-o", ESTADO / "imagens-1-base.tar", *BASES)
    rodar("docker", "save", "-o", ESTADO / "imagens-2-app.tar", "homolog/assistente-py:2615734", "homolog/assistente-java:local",
          "homolog/assistente-transcritor:local", "homolog-falsos:latest")
    rodar("git", "-C", RAIZ_JAVA, "archive", "--format=tar", "-o", ESTADO / "java.tar", "HEAD")
    with tarfile.open(ESTADO / "python.tar", "w") as t:
        for item in sorted(raiz_py.iterdir()):
            if item.name in {"__pycache__", ".venv", "node_modules", "frontend"} or item.name.startswith("memoria.db"):
                continue
            t.add(item, arcname=item.name)
    print("preparar.py: ok ->", ESTADO)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
