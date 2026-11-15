"""Roda as suítes pesadas uma de cada vez na máquina (mutex compartilhado por todos os projetos do padrão).

    python scripts/suite.py [ALVO|tudo] [-- argumentos extras para a última etapa do alvo]

As etapas vêm de .claude/fluxo.json → "suite", por exemplo:
    "suite": {
      "backend":  [{"nome": "testes", "comando": ["backend/mvnw", "-q", "test"], "cwd": "backend"}],
      "frontend": [{"nome": "testes", "comando": ["npm", "test", "--", "--watch=false"], "cwd": "frontend"},
                   {"nome": "build", "comando": ["npm", "run", "build"], "cwd": "frontend"}]
    }
"tudo" roda todos os alvos na ordem do arquivo. Um caminho terminado em "mvnw"/"gradlew" vira .cmd/.bat
no Windows; ".venv/python" vira o Python do .venv do repo; o resto é procurado no PATH.

A trava fica em <TEMP>/claude-suite.lock e é a mesma em todos os repos e no hook Stop do plugin abner:
se outra suíte estiver rodando, esta espera. Sai com o código da primeira etapa que falhar.
"""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
WINDOWS = os.name == "nt"
ARQ_TRAVA = Path(tempfile.gettempdir()) / "claude-suite.lock"
ARQ_DONO = Path(tempfile.gettempdir()) / "claude-suite.dono"


def carregar_alvos() -> dict[str, list[dict]]:
    fluxo = RAIZ / ".claude" / "fluxo.json"
    alvos = json.loads(fluxo.read_text(encoding="utf-8")).get("suite") if fluxo.exists() else None
    if not alvos:
        sys.exit("Sem .claude/fluxo.json → \"suite\": rode /abner:adotar ou declare as etapas.")
    return alvos


def resolver(comando: list[str]) -> list[str]:
    primeiro = comando[0]
    if primeiro.endswith(("mvnw", "gradlew")):
        primeiro = str(RAIZ / (primeiro + ((".cmd" if primeiro.endswith("mvnw") else ".bat") if WINDOWS else "")))
    elif primeiro == ".venv/python":
        primeiro = str(RAIZ / ".venv" / ("Scripts/python.exe" if WINDOWS else "bin/python"))
    else:
        primeiro = shutil.which(primeiro) or primeiro
    return [primeiro, *comando[1:]]


def tentar_travar(arq) -> bool:
    try:
        if WINDOWS:
            import msvcrt

            arq.seek(0)
            msvcrt.locking(arq.fileno(), msvcrt.LK_NBLCK, 1)
        else:
            import fcntl

            fcntl.flock(arq.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        return True
    except OSError:
        return False


def travar(descricao: str):
    arq = open(ARQ_TRAVA, "a+")  # noqa: SIM115 - fica aberto até o fim do processo
    avisou = False
    while not tentar_travar(arq):
        if not avisou:
            dono = ARQ_DONO.read_text(encoding="utf-8").strip() if ARQ_DONO.exists() else "outra suíte"
            print(f"[suite] aguardando {dono} terminar…", flush=True)
            avisou = True
        time.sleep(5)
    ARQ_DONO.write_text(f"suíte de {descricao} (pid {os.getpid()})", encoding="utf-8")
    return arq


def main(argv: list[str]) -> int:
    # Console do Windows em cp1252 quebraria nos acentos/setas das mensagens
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    extras = argv[argv.index("--") + 1 :] if "--" in argv else []
    args = argv[: argv.index("--")] if "--" in argv else argv
    alvos = carregar_alvos()
    alvo = args[0] if args else "tudo"
    if alvo != "tudo" and alvo not in alvos:
        print(f"Alvos: {', '.join(alvos)} ou tudo.\n\n{__doc__}")
        return 2
    etapas = [(a, e) for a in alvos for e in alvos[a]] if alvo == "tudo" else [(alvo, e) for e in alvos[alvo]]
    trava = travar(f"{RAIZ.name} {alvo}")
    try:
        for i, (nome_alvo, etapa) in enumerate(etapas):
            ultima_do_alvo = i + 1 == len(etapas) or etapas[i + 1][0] != nome_alvo
            comando = resolver(etapa["comando"]) + (extras if ultima_do_alvo and alvo != "tudo" else [])
            rotulo = f"{nome_alvo}: {etapa['nome']}"
            print(f"[suite] {rotulo}: {' '.join([Path(comando[0]).name, *comando[1:]])}", flush=True)
            inicio = time.monotonic()
            codigo = subprocess.run(comando, cwd=RAIZ / etapa.get("cwd", "."), check=False).returncode
            print(f"[suite] {rotulo}: {'ok' if codigo == 0 else f'FALHOU ({codigo})'} em {time.monotonic() - inicio:.0f}s",
                  flush=True)
            if codigo != 0:
                return codigo
        return 0
    finally:
        ARQ_DONO.unlink(missing_ok=True)
        trava.close()


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
