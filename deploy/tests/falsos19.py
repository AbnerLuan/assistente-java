"""Infra dos testes da spec 19a (atendimento.sh e os scripts com o marcador .atendimento): estende a da 18d (falsos18d.py).

Falsos no PATH: docker (FAKE_DOCKER19), curl, age, git, crontab, ss, sleep, flock, stat, chmod, sudo e, quando a maquina
nao tem, sqlite3 (o shim de python da 18d). Nenhuma rede, nenhum ssh, nenhum .env real. O banco do atendimento e um
SQLite sintetico em $FAKE_DADOS (o volume `assistente_dados_atendimento` do teste): o docker falso o le de verdade
(`run --entrypoint sqlite3`, `compose exec ... sqlite3`, `sh -s -- /dados/memoria.db < contar.sh`).

Variaveis de roteiro (todas opcionais), alem das da 18d:
  FAKE_IMAGEM_AUSENTE   a imagem assistente-java:atual nao existe     FAKE_VOLUME_EM_USO   um container usa o volume
  FAKE_ATEND_SAUDE      saude do serico (padrao healthy)              FAKE_UP_FALHA_ATEND  o `up` do servico falha
  FAKE_STOP_FALHA       o `stop` falha                                FAKE_NAO_PARA        o stop "passa" mas o container segue
  FAKE_VALIDATE_FALHA   `caddy validate` reprova                      FAKE_RELOAD_FALHA    "sempre" ou "primeiro"
  FAKE_CADDY_SEM_MONTAGEM  o caddy nao tem a montagem do estado      FAKE_COMPOSE_CONFIG_FALHA
  FAKE_CONEXAO_POR      "atend-a=close,atend-b=open"                  FAKE_WEBHOOK_POR     "atend-a=<url>"
  FAKE_ATEND_CODIGO     HTTP do dominio do atendimento (padrao 200)   FAKE_RETORNO_CODIGO  HTTP do /gateway/retorno (401)
  FAKE_AGE_FALHA        o age falha no meio                           FAKE_SEM_AGE         `age --version` falha
  FAKE_RAIZ             corpo do GET / pelo caddy (vazio = falha: use FAKE_RAIZ_VAZIA)
  FAKE_SEM_SAUDE        a imagem antiga: /saude dá 404       FAKE_RAIZ_302   a imagem nova do ATENDIMENTO: a raiz dá 302
"""
import os
import shutil
import sqlite3
import sys
from pathlib import Path

from falsos import RAIZ, _escrever, posix  # noqa: F401
from falsos18d import (CHAVE_EVOLUTION, ENV_JAVA, FAKE_CHMOD, FAKE_CRONTAB, FAKE_SS, FAKE_STAT, FAKE_SUDO, FAKE_SQLITE3,  # noqa: F401
                       HC_BACKUP, HC_MONITOR, SQLITE3_PY, Ambiente18d, TesteComBash)
from falsos import FAKE_GIT

WEBHOOK_ATEND = "WEBHOOK-ATEND-SINTETICO-" + "w" * 20
SEGREDO_WEBHOOK_ATEND = "webhook-atend-sintetico-" + "a" * 30
SEGREDO_JWT_ATEND = "jwt-atend-sintetico-" + "b" * 30
SENHA_ADMIN_ATEND = "senha-admin-atend-sintetica-456"
CHAVE_EVOLUTION_ATEND = "chave-evolution-atend-sintetica-789"
LLM_AUTH = "valor-llm-auth-sintetico-321"
GATEWAY_SEGREDO = "gateway-segredo-sintetico-654"
MASTER = "painel-master-sintetico-987"
RECIPIENTE = "age1sinteticoXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX"
ENDERECOS = "atend1.example.com, atend2.example.com"
SERVICO = "assistente-java-atendimento"
VOLUME = "assistente_dados_atendimento"
CABECALHO_AGE = "AGE-FALSO\n"

ENV_ATEND = f"""WEBHOOK_SECRET={SEGREDO_WEBHOOK_ATEND}
JWT_SECRET={SEGREDO_JWT_ATEND}
ADMIN_PASSWORD={SENHA_ADMIN_ATEND}
EVOLUTION_KEY={CHAVE_EVOLUTION_ATEND}
ATENDIMENTO_PROVEDOR=empresa
ATENDIMENTO_LLM_AUTH_VALOR={LLM_AUTH}
ATENDIMENTO_GATEWAY_CLIENT_SECRET={GATEWAY_SEGREDO}
PAINEL_MASTER_SECRET={MASTER}
"""
SEGREDOS_ATEND = [SEGREDO_WEBHOOK_ATEND, SEGREDO_JWT_ATEND, SENHA_ADMIN_ATEND, CHAVE_EVOLUTION_ATEND, LLM_AUTH,
                  GATEWAY_SEGREDO, MASTER, WEBHOOK_ATEND]

ENV_PESSOAL_19 = ENV_JAVA + f"BACKUP_AGE_RECIPIENT={RECIPIENTE}\nATENDIMENTO_ENDERECO={ENDERECOS}\n"

FAKE_DOCKER19 = r'''#!/usr/bin/env bash
echo "cwd=$PWD docker $*" >> "$FAKE_LOG"
imagens="$FAKE_DIR/imagens"; mkdir -p "$imagens"
chave() { printf '%s' "$1" | tr '/:' '__'; }
lista_tem() { [[ ",$1," == *",$2,"* ]]; }
# le uma copia: abrir o banco de teste com um -wal sintetico do lado o apagaria
sql() { cp "$FAKE_DADOS/memoria.db" "$FAKE_DIR/leitura.db"; sqlite3 "$FAKE_DIR/leitura.db" "$1"; }
substituir() {
  local s="$1"
  # placeholders: o caminho do banco de teste tambem contem "/dados"
  s="${s//\/tmp\/backup/$FAKE_DIR/tmpbackup}"
  s="${s//file:\/dados\/memoria.db?immutable=1/@@BANCO@@}"; s="${s//\/dados/$FAKE_DADOS}"; s="${s//@@BANCO@@/$FAKE_DADOS/memoria.db}"
  printf '%s' "$s"
}
case "$1" in
  pull) exit 0 ;;
  volume) [[ "${FAKE_VOLUME_AUSENTE:-}" != *"$3"* ]] || exit 1; exit 0 ;;
  network) exit 0 ;;
  ps)
    for a in "$@"; do
      if [[ $a == volume=assistente_dados_atendimento && -n "${FAKE_VOLUME_EM_USO:-}" ]]; then echo "cid-orfao"; fi
    done; exit 0 ;;
  image)
    case "$2" in
      inspect) alvo="${@: -1}"
        [[ -z "${FAKE_IMAGEM_AUSENTE:-}" ]] || exit 1
        [[ "$alvo" == assistente-java:atual || -f "$imagens/$(chave "$alvo")" ]] || exit 1
        # FAKE_BANCO=pg1: a imagem e a da F1c (label br.com.confirmia.banco); sem ele, o label nao existe (imagem do SQLite)
        if [[ "$*" == *br.com.confirmia.banco* ]]; then echo "${FAKE_BANCO-}"; fi
        exit 0 ;;
    esac; exit 0 ;;
  inspect)
    id="${@: -1}"; id="${id#cid:}"; [[ -n $id ]] || exit 1
    if [[ "$*" == *Health* ]]; then
      if [[ $id == */assistente-java-atendimento ]]; then echo "${FAKE_ATEND_SAUDE:-healthy}"
      elif lista_tem "${FAKE_UNHEALTHY:-}" "$id"; then echo unhealthy; else echo healthy; fi
    elif [[ "$*" == *Running* ]]; then
      if [[ $id == */assistente-java-atendimento ]]; then [[ -f "$FAKE_DIR/atend-rodando" ]] && echo true || echo false; else echo true; fi
    elif [[ "$*" == *StartedAt* ]]; then echo "2026-11-22T12:00:00.000000000Z"
    elif [[ "$*" == *Mounts* ]]; then
      if [[ -z "${FAKE_CADDY_SEM_MONTAGEM:-}" ]]; then echo "/etc/caddy/deploy /etc/caddy/sites /etc/caddy/estado /data /config"
      else echo "/etc/caddy/deploy /etc/caddy/sites /data /config"; fi
    fi; exit 0 ;;
  run)
    if [[ "$*" == *--entrypoint\ sqlite3* ]]; then
      [[ "$*" == *"--network none"* ]] || { echo "falta --network none" >&2; exit 9; }
      sql "${@: -1}"; exit $?
    fi
    if [[ "$*" == *"sh -euc"* || "$*" == *"-euc"* ]]; then
      [[ "$*" == *"--network none"* ]] || { echo "falta --network none" >&2; exit 9; }
      s=$(substituir "${@: -1}")
      sh -euc "$s"; exit $?
    fi
    exit 0 ;;
  compose)
    shift; proj=""; perfil=""
    while [[ $# -gt 0 ]]; do
      case "$1" in
        --project-directory) proj="$2"; shift 2 ;;
        --profile) perfil="$2"; shift 2 ;;
        -f|--file|-p|--project-name|--env-file) shift 2 ;;
        --*) shift ;;
        *) break ;;
      esac
    done
    cmd="$1"; shift
    atend=0; for a in "$@"; do [[ $a == assistente-java-atendimento ]] && atend=1; done
    case "$cmd" in
      config) [[ -z "${FAKE_COMPOSE_CONFIG_FALHA:-}" ]] || exit 1; exit 0 ;;
      up) if ((atend)); then
            [[ -z "${FAKE_UP_FALHA_ATEND:-}" ]] || exit 1
            : > "$FAKE_DIR/atend-existe"; : > "$FAKE_DIR/atend-rodando"
          fi; exit 0 ;;
      stop) if ((atend)); then
              [[ -z "${FAKE_STOP_FALHA:-}" ]] || exit 1
              [[ -n "${FAKE_NAO_PARA:-}" ]] || rm -f "$FAKE_DIR/atend-rodando"
            fi; exit 0 ;;
      rm) ((atend)) && rm -f "$FAKE_DIR/atend-existe" "$FAKE_DIR/atend-rodando"; exit 0 ;;
      ps)
        svc="${@: -1}"
        if [[ $svc == assistente-java-atendimento && ! -f "$FAKE_DIR/atend-existe" ]]; then exit 0; fi
        if lista_tem "${FAKE_PARADO:-}" "assistente-java/$svc"; then exit 0; fi
        echo "cid:assistente-java/$svc"; exit 0 ;;
      logs) echo "linha-de-log-sintetica"; exit 0 ;;
      restart) exit 0 ;;
      exec)
        args="$*"
        if [[ "$args" == *" caddy wget"* || "$args" == caddy\ wget* || "$args" == *"-T caddy wget"* ]]; then
          [[ -z "${FAKE_RAIZ_VAZIA:-}" ]] || exit 1
          [[ -z "${FAKE_SEM_SAUDE:-}" || "$args" != */saude* ]] || exit 1
          echo "${FAKE_RAIZ:-{\"status\":\"ok\"}}"; exit 0
        elif [[ "$args" == *"caddy validate"* ]]; then
          [[ -z "${FAKE_VALIDATE_FALHA:-}" ]] || exit 1; exit 0
        elif [[ "$args" == *"caddy reload"* ]]; then
          if [[ "${FAKE_RELOAD_FALHA:-}" == sempre ]]; then exit 1; fi
          if [[ "${FAKE_RELOAD_FALHA:-}" == primeiro && ! -f "$FAKE_DIR/reload-feito" ]]; then : > "$FAKE_DIR/reload-feito"; exit 1; fi
          exit 0
        elif [[ "$args" == *"assistente-java-atendimento sqlite3"* ]]; then sql "${@: -1}"; exit $?
        elif [[ "$args" == *"sh -s --"* ]]; then
          banco="${@: -1}"; sh -s -- "${banco/\/dados/$FAKE_DADOS}"; exit $?
        fi
        exit 0 ;;
      run)
        # restaurar: o tar vem pelo stdin ou pelo -v <arquivo>:/restaurar.tar.gz
        arq=""; prev=""
        for a in "$@"; do [[ $prev == -v ]] && arq="${a%%:/restaurar*}"; prev="$a"; done
        if [[ "$*" == *" -s -- "* ]]; then banco="${@: -1}"; sh -s -- "${banco/\/dados/$FAKE_DADOS}"; exit $?; fi
        s=$(substituir "${@: -1}"); [[ -z "$arq" ]] || s="${s//\/restaurar.tar.gz/$arq}"
        sh -euc "$s"; exit $? ;;
      *) exit 0 ;;
    esac ;;
  *) exit 0 ;;
esac
'''

FAKE_AGE = r'''#!/usr/bin/env bash
echo "age $*" >> "$FAKE_LOG"
if [[ "$1" == --version ]]; then [[ -z "${FAKE_SEM_AGE:-}" ]] || exit 127; echo "v1.2.0"; exit 0; fi
if [[ "$1" == -d ]]; then
  ident=""; arq=""; saida=""
  shift
  while [[ $# -gt 0 ]]; do case "$1" in -i) ident="$2"; shift 2 ;; -o) saida="$2"; shift 2 ;; *) arq="$1"; shift ;; esac; done
  [[ -f "$ident" ]] || { echo "age: identidade ausente" >&2; exit 1; }
  if [[ -n $saida ]]; then tail -n +2 "$arq" > "$saida"; else tail -n +2 "$arq"; fi
  exit 0
fi
# cifrar: age -r <recipiente> (conteudo pelo stdin, cifrado no stdout)
printf 'AGE-FALSO\n'
if [[ -n "${FAKE_AGE_FALHA:-}" ]]; then head -c 10 >/dev/null; exit 1; fi
cat
'''

FAKE_CURL19 = r'''#!/usr/bin/env bash
echo "curl $*" >> "$FAKE_LOG"
url=""; codigo=0
args=("$@")
for a in "$@"; do
  case "$a" in
    http*) url="$a" ;;
    %\{http_code\}) codigo=1 ;;
  esac
done
por() { # por "a=b,c=d" chave padrao
  local par; for par in ${1//,/ }; do [[ ${par%%=*} == "$2" ]] && { echo "${par#*=}"; return; }; done; echo "$3"
}
# Spec U3, D10: FAKE_SEM_SAUDE = a imagem antiga (sem /saude, 404); FAKE_RAIZ_302 = a imagem nova do ATENDIMENTO (a raiz redireciona)
if [[ "$url" == */saude && -n "${FAKE_SEM_SAUDE:-}" ]]; then printf '404'; exit 0; fi
if [[ "$url" == */ && -n "${FAKE_RAIZ_302:-}" ]]; then printf '302'; exit 0; fi
# O Caddy do dominio do atendimento: so repassa o que o `@painel path ...` (e o /gateway/retorno) do estado em uso lista; o resto e 404
if [[ "$url" == https://atend* || "$url" == http://127.0.0.1/* ]] && [[ -n "${FAKE_ESTADO_CADDY:-}" && -f "$FAKE_ESTADO_CADDY" ]]; then
  resto="${url#*://}"; caminho="/${resto#*/}"; [[ "$resto" == */* ]] || caminho="/"
  linha=$(grep -m1 '@painel path' "$FAKE_ESTADO_CADDY" || true)
  if [[ -n $linha && $caminho != /gateway/retorno ]]; then
    serve=0; for padrao in ${linha#*path}; do case "$caminho" in $padrao) serve=1 ;; esac; done
    ((serve)) || { printf '404'; exit 0; }
  fi
fi
case "$url" in
  */instance/connectionState/*)
    inst="${url##*/}"
    estado=$(por "${FAKE_CONEXAO_POR:-}" "$inst" "${FAKE_CONEXAO:-open}")
    echo "{\"instance\":{\"instanceName\":\"$inst\",\"state\":\"$estado\"}}" ;;
  */webhook/find/*)
    inst="${url##*/}"
    padrao="http://atendimento:8000/webhook/evolution/WEBHOOK-ATEND-SINTETICO-wwwwwwwwwwwwwwwwwwww"
    [[ $inst != principal ]] || padrao="http://assistente:8000/webhook/evolution/TOKEN-DO-WEBHOOK-SINTETICO-789"
    u=$(por "${FAKE_WEBHOOK_POR:-}" "$inst" "$padrao")
    echo "[{\"url\":\"$u\"}]" ;;
  */gateway/retorno) printf '%s' "${FAKE_RETORNO_CODIGO:-401}" ;;
  https://atend*|http://127.0.0.1/*) printf '%s' "${FAKE_ATEND_CODIGO:-200}" ;;
  https://203.0.113.*) printf '%s' "${FAKE_PAINEL_CODIGO:-200}" ;;
  *) exit 0 ;;
esac
exit 0
'''

FAKE_SLEEP = "#!/usr/bin/env bash\necho \"sleep $*\" >> \"$FAKE_LOG\"\nexit 0\n"


def marcar(pasta, estado="ligado", data=None, sha="abc"):
    """Escreve o .atendimento como o atendimento.sh: `<estado> <data ISO> <sha>`."""
    import datetime
    data = data or datetime.datetime.now().astimezone().isoformat(timespec="seconds")
    (Path(pasta) / ".atendimento").write_text(f"{estado} {data} {sha}\n", encoding="utf-8", newline="\n")


def hash_arquivos(*caminhos):
    import hashlib
    return {Path(c).name: hashlib.sha256(Path(c).read_bytes()).hexdigest() for c in caminhos if Path(c).exists()}


class Ambiente19(Ambiente18d):
    """O ambiente da 18d com o docker/curl/age do atendimento, o volume do atendimento e o .env.atendimento."""

    def __init__(self):
        super().__init__()
        for nome, corpo in (("docker", FAKE_DOCKER19), ("curl", FAKE_CURL19), ("age", FAKE_AGE), ("git", FAKE_GIT)):
            _escrever(self.bin / nome, corpo)
        self.meminfo = self.tmp / "meminfo"
        self.escrever_meminfo(2_048_000)
        self.dados = self.tmp / "dados-atendimento"
        self.dados.mkdir()
        self.criar_banco()
        self.estado_caddy = self.pasta / "deploy" / "vps" / "caddy" / "estado" / "atendimento.caddy"

    # ---- arquivos -----------------------------------------------------------------------------------------
    def preparar(self, env_atend=ENV_ATEND, modo_atend=0o600):
        """O estado de hoje (depois da 18c/18d): .env do Java com a chave do age, .env.atendimento 600."""
        self.preparar_troca()
        self.escrever_env(ENV_PESSOAL_19)
        if env_atend is not None:
            arq = self.pasta / ".env.atendimento"
            arq.write_text(env_atend, encoding="utf-8", newline="\n")
            self.definir_modo(arq, modo_atend)
        # os arquivos versionados do Caddy ficam em deploy/vps/caddy (copia do repo, como na VPS)
        destino = self.pasta / "deploy" / "vps" / "caddy"
        if not destino.exists():
            shutil.copytree(RAIZ / "deploy" / "vps" / "caddy", destino)
        self.imagem("assistente-java:atual", "J")

    def escrever_meminfo(self, kb):
        self.meminfo.write_text(f"MemTotal:        8000000 kB\nMemFree:          100000 kB\nMemAvailable:   {kb} kB\n",
                                encoding="utf-8", newline="\n")

    def criar_banco(self, numeros=(("atend-a", "sombra"), ("atend-b", "desligado")), schema=17, erros=0, principal=True):
        arq = self.dados / "memoria.db"
        if arq.exists():
            arq.unlink()
        c = sqlite3.connect(arq)
        c.execute("CREATE TABLE schema_migracao (versao INTEGER PRIMARY KEY)")
        c.executemany("INSERT INTO schema_migracao VALUES (?)", [(i,) for i in range(1, schema + 1)])
        c.execute("CREATE TABLE numero (id INTEGER PRIMARY KEY, instancia TEXT NOT NULL UNIQUE, ativo INTEGER DEFAULT 1)")
        c.execute("CREATE TABLE atendimento_config (numero_id INTEGER PRIMARY KEY, modo TEXT NOT NULL DEFAULT 'desligado')")
        c.execute("CREATE TABLE log_servidor (id INTEGER PRIMARY KEY, criado_em TEXT, nivel TEXT, origem TEXT, mensagem TEXT)")
        for t in ("conversa", "mensagem", "fato", "perfil", "lembrete", "agente", "servico", "admin", "atendimento_pedido"):
            c.execute(f"CREATE TABLE {t} (id INTEGER PRIMARY KEY)")
        if principal:
            c.execute("INSERT INTO numero(instancia) VALUES ('principal')")
        for inst, modo in numeros:
            cur = c.execute("INSERT INTO numero(instancia) VALUES (?)", (inst,))
            c.execute("INSERT INTO atendimento_config VALUES (?, ?)", (cur.lastrowid, modo))
        for i in range(erros):
            c.execute("INSERT INTO log_servidor(criado_em, nivel, origem, mensagem) VALUES ('2026-11-22T13:00:00.000', 'ERROR', 'x', 'y')")
        c.execute("INSERT INTO conversa DEFAULT VALUES")
        c.commit()
        c.close()

    def marcador(self, estado="ligado", data=None, sha="abc"):
        marcar(self.pasta, estado, data, sha)
        # o servico existe e roda (o docker falso guarda isso em arquivos)
        (self.dir / "atend-existe").write_text("", encoding="utf-8")
        (self.dir / "atend-rodando").write_text("", encoding="utf-8")
        # e o Caddy esta no estado de antes do abrir (o ligar garantiu o fechado)
        if not self.estado_caddy.exists():
            self.estado_caddy.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(RAIZ / "deploy" / "vps" / "caddy" / "atendimento-fechado.caddy", self.estado_caddy)

    def estado_do_marcador(self):
        arq = self.pasta / ".atendimento"
        return arq.read_text(encoding="utf-8").split()[0] if arq.exists() else None

    def abrir_caddy(self):
        self.estado_caddy.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy(RAIZ / "deploy" / "vps" / "caddy" / "atendimento-aberto.caddy", self.estado_caddy)

    def abrir_caddy_anterior(self):
        """O aberto de antes da U3 (sem /saude, /cadastro, /login e /termos): a cópia que já está em uso na VPS."""
        self.estado_caddy.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy(RAIZ / "deploy" / "vps" / "caddy" / "atendimento-aberto-anterior.caddy", self.estado_caddy)

    def caddy_atual(self):
        """fechado, aberto ou None (sem o arquivo)."""
        if not self.estado_caddy.exists():
            return None
        v = self.estado_caddy.read_bytes()
        caddy = RAIZ / "deploy" / "vps" / "caddy"
        for nome in ("fechado", "aberto"):
            if v == (caddy / f"atendimento-{nome}.caddy").read_bytes():
                return nome
        if v == (caddy / "atendimento-aberto-anterior.caddy").read_bytes():
            return "aberto-anterior"
        return "outro"

    # ---- execucao -----------------------------------------------------------------------------------------
    def rodar(self, script, *args, env=None, **kw):
        e = {"FAKE_DADOS": posix(self.dados), "ATENDIMENTO_MEMINFO": posix(self.meminfo), "FAKE_ESTADO_CADDY": posix(self.estado_caddy)}
        e.update(env or {})
        return super().rodar(script, *args, env=e, **kw)

    def atend(self, *args, env=None, **kw):
        return self.rodar(self.vps("atendimento.sh"), *args, env=env, **kw)

    def snapshot_envs(self):
        return hash_arquivos(self.pasta / ".env", self.pasta / ".env.atendimento")

    def comandos_docker(self):
        """Lista [(subcomando, linha)] do docker: o 1o argumento, ou o subcomando do compose (depois das globais)."""
        saida = []
        for l in self.chamadas("docker"):
            args = l.split(" docker ", 1)[1].split()
            if args[0] == "compose":
                i = 1
                while args[i].startswith("-"):
                    i += 1 if "=" in args[i] else 2
                saida.append(("compose " + args[i], l))
            elif args[0] in ("image", "volume", "network"):
                saida.append((" ".join(args[:2]), l))
            else:
                saida.append((args[0], l))
        return saida

    def subcomandos(self):
        return [c for c, _ in self.comandos_docker()]

    def gravados_em(self, pasta):
        return sorted(p.name for p in Path(pasta).glob("*")) if Path(pasta).exists() else []


class TesteAtendimento(TesteComBash):
    def preparar(self, **kw) -> Ambiente19:
        a = Ambiente19()
        self.addCleanup(a.limpar)
        a.preparar(**kw)
        return a

    def saida(self, r):
        return r.stdout + r.stderr

    def sem_segredos(self, r, *extras):
        s = self.saida(r)
        for segredo in SEGREDOS_ATEND + list(extras):
            self.assertNotIn(segredo, s)
