"""Infra dos testes de script da spec 18c: bash real + docker/git/flock/curl/jq/sleep FALSOS num PATH temporario.

Nada de rede, de ssh nem de .env real. Os falsos registram cada chamada em $FAKE_LOG ("cwd=<pasta> <comando> <args>")
e sao roteirizados por variaveis de ambiente (FAKE_*). O estado das imagens do docker falso fica em $FAKE_DIR/imagens/:
um arquivo por tag, cujo conteudo e a "identidade" da imagem (a tag de origem do pull ou o conteudo da tag copiada).
"""
import hashlib
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]
VPS = RAIZ / "deploy" / "vps"
WORKFLOW = RAIZ / ".github" / "workflows" / "deploy.yml"

SHA = "0123456789abcdef0123456789abcdef01234567"
IMG_JAVA = "ghcr.io/abnerluan/assistente-java"
IMG_TRANSCRITOR = "ghcr.io/abnerluan/assistente-java-transcritor"


def achar_bash():
    """O bash do Git Bash (no Windows o do PATH pode ser o do WSL). None se nao houver."""
    if sys.platform == "win32":
        for candidato in (r"C:\Program Files\Git\bin\bash.exe", r"C:\Program Files (x86)\Git\bin\bash.exe"):
            if os.path.exists(candidato):
                return candidato
        return None
    return shutil.which("bash")


BASH = achar_bash()


def posix(p) -> str:
    p = str(p)
    if sys.platform == "win32" and re.match(r"^[A-Za-z]:[\\/]", p):
        return "/" + p[0].lower() + p[2:].replace("\\", "/")
    return p


def sha256(p) -> str:
    return hashlib.sha256(Path(p).read_bytes()).hexdigest()


def ler(p) -> str:
    return Path(p).read_text(encoding="utf-8")


def sem_comentarios(texto: str) -> str:
    return "\n".join(l for l in texto.splitlines() if not l.lstrip().startswith("#"))


def jobs_do_workflow(texto: str) -> dict:
    """Parte o workflow em {nome_do_job: bloco}, sem biblioteca de YAML (so stdlib)."""
    achou = re.search(r"^jobs:\s*$", texto, re.M)
    if not achou:
        return {}
    corpo = texto[achou.end():]
    partes = re.split(r"^  ([A-Za-z0-9_-]+):[ \t]*$", corpo, flags=re.M)
    return {partes[i]: partes[i + 1] for i in range(1, len(partes) - 1, 2)}


def _escrever(caminho: Path, conteudo: str):
    caminho.write_text(conteudo, encoding="utf-8", newline="\n")
    caminho.chmod(caminho.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


FAKE_DOCKER = r'''#!/usr/bin/env bash
echo "cwd=$PWD docker $*" >> "$FAKE_LOG"
imagens="$FAKE_DIR/imagens"; mkdir -p "$imagens"
chave() { printf '%s' "$1" | tr '/:' '__'; }
case "$1" in
  pull)
    if [[ -n "${FAKE_PULL_FALHA:-}" && "$2" == *"$FAKE_PULL_FALHA"* ]]; then echo "erro: pull falhou" >&2; exit 1; fi
    printf '%s' "$2" > "$imagens/$(chave "$2")"; exit 0 ;;
  tag) a="$imagens/$(chave "$2")"; [[ -f $a ]] || { echo "No such image: $2" >&2; exit 1; }
       cp "$a" "$imagens/$(chave "$3")"; exit 0 ;;
  image)
    case "$2" in
      tag) a="$imagens/$(chave "$3")"; [[ -f $a ]] || exit 1; cp "$a" "$imagens/$(chave "$4")"; exit 0 ;;
      inspect)
        alvo="${@: -1}"
        [[ -f "$imagens/$(chave "$alvo")" ]] || { echo "Error: No such image: $alvo" >&2; exit 1; }
        if [[ "$*" == *br.com.confirmia.schema* ]]; then echo "${FAKE_SCHEMA-17}"; fi
        exit 0 ;;
      prune) exit 0 ;;
    esac; exit 0 ;;
  inspect)
    if [[ "$*" == *Health* ]]; then
      if [[ -n "${FAKE_SAUDE_ANTES_DO_RECREATE:-}" && ! -f "$FAKE_DIR/recreate" ]]; then echo "$FAKE_SAUDE_ANTES_DO_RECREATE"
      else echo "${FAKE_SAUDE:-healthy}"; fi
    elif [[ "$*" == *Running* ]]; then echo true
    fi; exit 0 ;;
  compose)
    shift
    while [[ $# -gt 0 ]]; do
      case "$1" in
        -f|--file|-p|--project-name|--project-directory|--env-file|--profile) shift 2 ;;
        --*=*) shift ;;
        --*) shift ;;
        *) break ;;
      esac
    done
    case "$1" in
      config) [[ -z "${FAKE_COMPOSE_CONFIG_FALHA:-}" ]] || exit 1; exit 0 ;;
      up) [[ -z "${FAKE_UP_FALHA:-}" ]] || exit 1
          [[ "$*" == *--force-recreate* ]] && : > "$FAKE_DIR/recreate"; exit 0 ;;
      ps) echo "cid-${@: -1}"; exit 0 ;;
      *) exit 0 ;;
    esac ;;
  *) exit 0 ;;
esac
'''

FAKE_GIT = r'''#!/usr/bin/env bash
echo "cwd=$PWD git $*" >> "$FAKE_LOG"
case "$1" in
  fetch) exit 0 ;;
  merge-base) exit "${FAKE_GIT_ANCESTRAL:-0}" ;;
  reset)
    if [[ -n "${FAKE_GIT_RESET_TROCA_SCRIPT:-}" ]]; then
      printf '\necho INJETADO-PELO-RESET\nexit 9\n' >> "$FAKE_GIT_RESET_TROCA_SCRIPT"
    fi
    # Spec F1e: o reset troca o conteudo do arquivo (a cada reset): quem le o comum.sh depois imprime a linha, com o PID e a marca de re-execucao
    if [[ -n "${FAKE_GIT_RESET_MUDA_SCRIPT:-}" ]]; then
      printf '\necho "VERSAO-NOVA pid=$$ marca=${ATUALIZAR_JAVA_REEXEC-}"\n' >> "$FAKE_GIT_RESET_MUDA_SCRIPT"
    fi
    # Idem, com uma linha de bash qualquer (uma regra nova do comum.sh)
    if [[ -n "${FAKE_GIT_RESET_MUDA_SCRIPT:-}" && -n "${FAKE_GIT_RESET_APENDA:-}" ]]; then
      printf '
%s
' "$FAKE_GIT_RESET_APENDA" >> "$FAKE_GIT_RESET_MUDA_SCRIPT"
    fi
    exit 0 ;;
  rev-parse) echo "${FAKE_GIT_HEAD:-0123456789abcdef0123456789abcdef01234567}"; exit 0 ;;
  *) exit 0 ;;
esac
'''

FAKE_FLOCK = r'''#!/usr/bin/env bash
echo "cwd=$PWD flock $*" >> "$FAKE_LOG"
[[ -z "${FAKE_FLOCK_OCUPADO:-}" ]] || exit 1
exit 0
'''

FAKE_CURL = r'''#!/usr/bin/env bash
echo "curl $*" >> "$FAKE_LOG"
saida=""; escrever_codigo=0; url=""
args=("$@")
for ((i=0; i<${#args[@]}; i++)); do
  case "${args[i]}" in
    -o) saida="${args[i+1]}" ;;
    -w) escrever_codigo=1 ;;
    http*) url="${args[i]}" ;;
  esac
done
case "$url" in
  */api/auth/login)
    [[ -z "${FAKE_LOGIN_FALHA:-}" ]] || { echo '{"detail":"nao"}'; exit 22; }
    echo '{"token":"tok-falso-123"}' ;;
  */api/eu)
    if [[ $escrever_codigo == 1 ]]; then printf '%s' "${FAKE_EU_CODIGO:-200}"
    else echo "${FAKE_EU_CORPO:-corpo-do-eu}"; fi
;;
  *)
    if [[ -n "${FAKE_HEALTH_FALHA:-}" ]]; then exit 22; fi
    [[ "$saida" == /dev/null ]] || echo '{"status":"ok"}' ;;
esac
exit 0
'''

FAKE_JQ = r'''#!/usr/bin/env bash
echo "jq $*" >> "$FAKE_LOG"
if [[ "$*" == *-r* ]]; then
  entrada=$(cat)
  if [[ -n "${FAKE_TOKEN+x}" ]]; then echo "$FAKE_TOKEN"
  elif [[ "$entrada" == *'"token"'* ]]; then echo "tok-falso-123"
  else echo null; fi
else echo '{"usuario":"u","senha":"s"}'; fi
'''

FAKE_SLEEP = r'''#!/usr/bin/env bash
echo "sleep $*" >> "$FAKE_LOG"
exit 0
'''


class Ambiente:
    """Pasta temporaria com bin/ de falsos, a pasta do projeto (papel de /opt/assistente-java) e o registro."""

    def __init__(self, falsos=("docker", "git", "flock")):
        self.tmp = Path(tempfile.mkdtemp(prefix="t18c-"))
        self.bin = self.tmp / "bin"
        self.bin.mkdir()
        self.dir = self.tmp / "estado"
        self.dir.mkdir()
        self.log = self.dir / "log.txt"
        self.log.write_text("", encoding="utf-8")
        self.pasta = self.tmp / "opt" / "assistente-java"
        self.pasta.mkdir(parents=True)
        self.decoy_python = self.tmp / "opt" / "assistente"
        self.decoy_python.mkdir()
        corpos = {"docker": FAKE_DOCKER, "git": FAKE_GIT, "flock": FAKE_FLOCK, "curl": FAKE_CURL, "jq": FAKE_JQ,
                  "sleep": FAKE_SLEEP}
        for nome in falsos:
            _escrever(self.bin / nome, corpos[nome])

    def limpar(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def instalar_scripts(self):
        """Copia deploy/vps/ do repo (so os scripts e o compose) para <pasta>/deploy/vps."""
        destino = self.pasta / "deploy" / "vps"
        destino.mkdir(parents=True, exist_ok=True)
        for f in [*VPS.glob("*.sh"), *VPS.glob("*.sql")]:
            shutil.copy(f, destino / f.name)
        # Os estados do Caddy do atendimento (spec 19a) vem no checkout: o garantir_estado_do_caddy copia o fechado
        caddy = destino / "caddy"
        caddy.mkdir(exist_ok=True)
        for f in (VPS / "caddy").glob("atendimento-*.caddy"):
            shutil.copy(f, caddy / f.name)
        return destino

    def imagem(self, nome: str, identidade: str):
        d = self.dir / "imagens"
        d.mkdir(exist_ok=True)
        (d / re.sub(r"[/:]", "_", nome)).write_text(identidade, encoding="utf-8")

    def identidade(self, nome: str):
        f = self.dir / "imagens" / re.sub(r"[/:]", "_", nome)
        return f.read_text(encoding="utf-8") if f.exists() else None

    def chamadas(self, comando=None):
        linhas = self.log.read_text(encoding="utf-8").splitlines()
        if comando is None:
            return linhas
        return [l for l in linhas if re.match(rf"^(cwd=.* )?{comando} ", l)]

    def rodar(self, script, *args, env=None, stdin=None, timeout=60):
        e = dict(os.environ)
        e.update({"FAKE_LOG": posix(self.log), "FAKE_DIR": posix(self.dir), "DEPLOY_TENTATIVAS": "2",
                  "DEPLOY_INTERVALO": "0", "ASSISTENTE_JAVA_PASTA": posix(self.pasta),
                  "ASSISTENTE_PASTA": posix(self.decoy_python)})
        e.pop("SSH_ORIGINAL_COMMAND", None)
        e.update({k: str(v) for k, v in (env or {}).items()})
        cmd = [BASH, "--noprofile", "--norc", "-c", 'export PATH="$1:$PATH"; shift; exec "$@"', "_", posix(self.bin),
               "bash", posix(script), *args]
        return subprocess.run(cmd, capture_output=True, text=True, env=e, timeout=timeout, input=stdin,
                              encoding="utf-8", errors="replace")


class TesteComBash(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if BASH is None:
            raise unittest.SkipTest("sem bash (Git Bash) no PATH")

    def ambiente(self, **kw) -> Ambiente:
        a = Ambiente(**kw)
        self.addCleanup(a.limpar)
        return a
