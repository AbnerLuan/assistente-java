"""Infra dos testes da spec 18d (trocar, monitorar, backup, restaurar, contar): estende a da 18c (falsos.py).

Falsos no PATH: docker (roteirizado por FAKE_*), curl, crontab, ss, sleep, flock e, quando a maquina nao tem,
sqlite3 (um shim de python). Nenhum acesso a rede, ssh ou .env real. O docker falso identifica os containers por
"cid:<pasta-do-projeto>/<servico>" (ex.: cid:assistente-java/redis, cid:assistente/assistente).

Variaveis de roteiro (todas opcionais):
  FAKE_UNHEALTHY   lista "proj/servico,..." que fica unhealthy       FAKE_PARADO   idem, sem container (ps -q vazio)
  FAKE_UP_FALHA    basename do projeto cujo `up` falha               FAKE_SCHEMA_BANCO (padrao 17)
  FAKE_EM_USO      volumes "em uso" ate o `down` do Java (FAKE_EM_USO_SEMPRE: mesmo depois)             FAKE_PORTA_OCUPADA  porta ocupada ate o `down`
  FAKE_CONEXAO     estado da Evolution (padrao open)                 FAKE_WEBHOOK_URL / FAKE_PAINEL_CODIGO / FAKE_RAIZ
  FAKE_REINICIOS   "proj/servico=N,..." RestartCount do container   FAKE_STARTING/FAKE_INICIO_ANTIGO  saude starting / StartedAt de 2 h atras   FAKE_440         linhas "statusCode: 440" nos logs da Evolution    FAKE_RESTART_FALHA / FAKE_DUMP_FALHA / FAKE_BACKUP_FALHA
"""
import shutil
import sys
from pathlib import Path

from falsos import Ambiente, TesteComBash, _escrever, posix  # noqa: F401

SEGREDO_JWT = "jwt-sintetico-" + "j" * 30
SEGREDO_WEBHOOK = "webhook-sintetico-" + "w" * 30
SENHA_ADMIN = "senha-admin-sintetica-123"
CHAVE_EVOLUTION = "chave-evolution-sintetica-456"
TOKEN_WEBHOOK = "TOKEN-DO-WEBHOOK-SINTETICO-789"
HC_MONITOR = "https://hc.example/ping/monitor"
HC_BACKUP = "https://hc.example/ping/backup"
VOLUMES = ["assistente_dados", "assistente_evolution_data", "assistente_evolution_store", "assistente_postgres_data",
           "assistente_redis_data", "assistente_modelos", "assistente_caddy_data", "assistente_caddy_config"]

FAKE_DOCKER = r'''#!/usr/bin/env bash
echo "cwd=$PWD docker $*" >> "$FAKE_LOG"
imagens="$FAKE_DIR/imagens"; mkdir -p "$imagens"
chave() { printf '%s' "$1" | tr '/:' '__'; }
em_uso() { [[ ! -f "$FAKE_DIR/java-down" ]]; }
lista_tem() { [[ ",$1," == *",$2,"* ]]; }
# roda o script de dentro do "container" no host, com /dados e /tmp/backup trocados por pastas do teste
executar() {
  local s="$1"; s="${s//\/tmp\/backup/$FAKE_DIR/tmpbackup}"; s="${s//\/dados/$FAKE_DADOS}"
  [[ -z "${2:-}" ]] || s="${s//\/restaurar.tar.gz/$2}"
  sh -euc "$s"
}
case "$1" in
  pull) exit 0 ;;
  volume) lista_tem "${FAKE_VOLUME_AUSENTE:-}" "$3" && exit 1; exit 0 ;;
  network) [[ -z "${FAKE_REDE_AUSENTE:-}" ]] || exit 1; exit 0 ;;
  ps)
    if [[ "$*" == *--format* ]]; then
      # um projeto por container que usa o volume: -a inclui os parados (a pilha do Python e, se roteirizado, outro)
      vol=""; for a in "$@"; do [[ $a == volume=* ]] && vol="${a#volume=}"; done
      if [[ "$*" == *" -a "* ]]; then
        echo assistente
        for par in ${FAKE_OUTRO_USO:-}; do [[ ${par%%:*} == "$vol" ]] && echo "${par#*:}"; done
      else
        for proj in ${FAKE_RODANDO_PROJ:-assistente-java}; do echo "$proj"; done
      fi
      exit 0
    fi
    for a in "$@"; do
      if [[ $a == volume=* ]] && em_uso && lista_tem "${FAKE_EM_USO:-}" "${a#volume=}"; then echo "cid:uso/${a#volume=}"; fi
      if [[ $a == volume=* ]] && lista_tem "${FAKE_EM_USO_SEMPRE:-}" "${a#volume=}"; then echo "cid:uso/${a#volume=}"; fi
    done; exit 0 ;;
  image)
    case "$2" in
      inspect) alvo="${@: -1}"; [[ -f "$imagens/$(chave "$alvo")" ]] || exit 1; exit 0 ;;
    esac; exit 0 ;;
  inspect)
    id="${@: -1}"; id="${id#cid:}"; [[ -n $id ]] || exit 1
    if [[ "$*" == *Health* ]]; then
      n=$(cat "$FAKE_DIR/saude-n" 2>/dev/null || echo 0); echo $((n + 1)) > "$FAKE_DIR/saude-n"
      if (( n < ${FAKE_SAUDE_LENTA:-0} )); then echo unhealthy
      elif lista_tem "${FAKE_UNHEALTHY:-}" "$id"; then echo unhealthy
      elif lista_tem "${FAKE_STARTING:-}" "$id"; then echo starting
      elif [[ $id == *-run1 ]]; then echo starting; else echo healthy; fi
    elif [[ "$*" == *Running* ]]; then echo true
    elif [[ "$*" == *oneoff* ]]; then
      if [[ $id == *-run1 ]]; then echo True; else echo False; fi
    elif [[ "$*" == *StartedAt* ]]; then
      # FAKE_INICIO_ANTIGO="proj/servico,...": iniciado ha 2 h; os demais, agora
      if lista_tem "${FAKE_INICIO_ANTIGO:-}" "$id"; then date -u -d '2 hours ago' +%Y-%m-%dT%H:%M:%S.000000000Z; else date -u +%Y-%m-%dT%H:%M:%S.000000000Z; fi
    elif [[ "$*" == *RestartCount* ]]; then
      # FAKE_REINICIOS="proj/servico=N,...": o RestartCount do container (padrao 0)
      n=0; for par in ${FAKE_REINICIOS//,/ }; do [[ ${par%%=*} == "$id" ]] && n="${par#*=}"; done; echo "$n"
    fi; exit 0 ;;
  compose)
    shift; proj=""
    while [[ $# -gt 0 ]]; do
      case "$1" in
        --project-directory) proj="$2"; shift 2 ;;
        -f|--file|-p|--project-name|--env-file|--profile) shift 2 ;;
        --*) shift ;;
        *) break ;;
      esac
    done
    base=$(basename "$proj"); cmd="$1"; shift
    case "$cmd" in
      config) [[ "$base" != assistente-java || -z "${FAKE_COMPOSE_CONFIG_FALHA:-}" ]] || exit 1; exit 0 ;;
      down) [[ "$base" != assistente-java ]] || : > "$FAKE_DIR/java-down"; exit 0 ;;
      up) [[ "${FAKE_UP_FALHA:-}" != "$base" ]] || exit 1; exit 0 ;;
      ps)
        svc="${@: -1}"
        if lista_tem "${FAKE_PARADO:-}" "$base/$svc"; then exit 0; fi
        # FAKE_RUN_EXTRA="proj/servico": o `ps` lista tambem o conteiner de `run` (oneoff) do servico, ANTES do de verdade
        if lista_tem "${FAKE_RUN_EXTRA:-}" "$base/$svc"; then echo "cid:$base/$svc-run1"; fi
        echo "cid:$base/$svc"; exit 0 ;;
      logs) for ((i=0; i<${FAKE_440:-0}; i++)); do echo "evolution | error statusCode: 440"; done; exit 0 ;;
      restart) [[ -z "${FAKE_RESTART_FALHA:-}" ]] || exit 1; exit 0 ;;
      exec)
        args="$*"
        if [[ "$args" == *schema_migracao* ]]; then echo "${FAKE_SCHEMA_BANCO-17}"
        elif [[ "$args" == *wget* ]]; then raiz="${FAKE_RAIZ:-}"; [[ -n $raiz ]] || raiz='{"status":"ok"}'; echo "$raiz"
        elif [[ "$args" == *pg_dump* ]]; then [[ -z "${FAKE_DUMP_FALHA:-}" ]] || exit 1; echo "-- dump sintetico"
        elif [[ "$args" == *"sh -euc"* ]]; then
          [[ -z "${FAKE_BACKUP_FALHA:-}" ]] || exit 1; executar "${@: -1}"; exit $?
        fi
        exit 0 ;;
      run)
        arq=""; prev=""
        for a in "$@"; do [[ $prev == -v ]] && arq="${a%%:/restaurar*}"; prev="$a"; done
        executar "${@: -1}" "$arq"; exit $? ;;
      *) exit 0 ;;
    esac ;;
  *) exit 0 ;;
esac
'''

FAKE_CURL = r'''#!/usr/bin/env bash
echo "curl $*" >> "$FAKE_LOG"
url=""; codigo=0
for a in "$@"; do
  case "$a" in
    http*) url="$a" ;;
    %\{http_code\}) codigo=1 ;;
  esac
done
# Spec U3, D10: FAKE_SEM_SAUDE = a imagem antiga (sem /saude, 404); FAKE_RAIZ_302 = a imagem nova do ATENDIMENTO (a raiz redireciona)
if [[ "$url" == */saude && -n "${FAKE_SEM_SAUDE:-}" ]]; then printf '404'; exit 0; fi
# O Caddyfile do PESSOAL so repassa `/ /admin /admin/* /api/*`: o /saude do dominio dele e 404 (a saude do PESSOAL e o ping em /)
if [[ "$url" == https://203.0.113.*/saude ]]; then printf '404'; exit 0; fi
if [[ "$url" == */ && -n "${FAKE_RAIZ_302:-}" ]]; then printf '302'; exit 0; fi
case "$url" in
  */instance/connectionState/*)
    [[ -z "${FAKE_CONEXAO_MUDA:-}" ]] || exit 7
    echo "{\"instance\":{\"instanceName\":\"principal\",\"state\":\"${FAKE_CONEXAO:-open}\"}}" ;;
  */webhook/find/*)
    echo "[{\"url\":\"${FAKE_WEBHOOK_URL:-http://assistente:8000/webhook/evolution/TOKEN-DO-WEBHOOK-SINTETICO-789}\"}]" ;;
  https://203.0.113.*) printf '%s' "${FAKE_PAINEL_CODIGO:-200}" ;;
  *) exit 0 ;;
esac
exit 0
'''

FAKE_CRONTAB = r'''#!/usr/bin/env bash
echo "crontab $*" >> "$FAKE_LOG"
if [[ "$1" == -l ]]; then [[ -z "${FAKE_CRONTAB_ERRO:-}" ]] || { echo "crontab: erro de leitura" >&2; exit 1; }; [[ -f "$FAKE_CRONTAB" ]] || { echo "no crontab for deploy" >&2; exit 1; }; cat "$FAKE_CRONTAB"; exit 0; fi
if [[ "$1" == - ]]; then cat > "$FAKE_CRONTAB"; else cp "$1" "$FAKE_CRONTAB"; fi
exit 0
'''

FAKE_SS = r'''#!/usr/bin/env bash
echo "ss $*" >> "$FAKE_LOG"
echo "State  Recv-Q Send-Q Local Address:Port Peer Address:Port"
if [[ ! -f "$FAKE_DIR/java-down" && -n "${FAKE_PORTA_OCUPADA:-}" ]]; then
  echo "LISTEN 0      4096         0.0.0.0:${FAKE_PORTA_OCUPADA}      0.0.0.0:*"
fi
echo "LISTEN 0      4096       127.0.0.1:8080      0.0.0.0:*"
exit 0
'''

# O NTFS nao guarda modo: stat e chmod falsos guardam em $FAKE_DIR/modos/<caminho> (no Linux real, o stat e o do sistema)
FAKE_STAT = r'''#!/usr/bin/env bash
if [[ "$1" == -c && "$2" == %a ]]; then
  f="$FAKE_DIR/modos/$(printf '%s' "$3" | tr '/:' '__')"
  if [[ -f $f ]]; then cat "$f"; exit 0; fi
fi
exec /usr/bin/stat "$@"
'''

FAKE_CHMOD = r'''#!/usr/bin/env bash
echo "chmod $*" >> "$FAKE_LOG"
if [[ "$1" =~ ^[0-7]{3}$ ]]; then
  mkdir -p "$FAKE_DIR/modos"; printf '%s\n' "$1" > "$FAKE_DIR/modos/$(printf '%s' "$2" | tr '/:' '__')"
fi
exec /usr/bin/chmod "$@"
'''

FAKE_SUDO = r'''#!/usr/bin/env bash
echo "sudo $*" >> "$FAKE_LOG"
if [[ "$1" == -n && "$2" == systemctl ]]; then
  echo "SNAP systemctl:$3 $4" >> "$FAKE_LOG"
  [[ "${FAKE_SYSTEMCTL_FALHA:-}" != "$3" ]] || exit 1
fi
exit 0
'''

FAKE_SQLITE3 = r'''#!/usr/bin/env bash
exec "$FAKE_PYTHON" -I "$FAKE_DIR/sqlite3_falso.py" "$@"
'''

SQLITE3_PY = '''import re, sqlite3, sys


def nativo(p):
    # o bash do Windows passa /c/Users/...; o python nativo quer C:/Users/...
    m = re.match("^/([a-zA-Z])/", p)
    return (m.group(1).upper() + ":/" + p[3:]) if m else p


args = [a for a in sys.argv[1:] if not a.startswith("-")]
banco, cmd = nativo(args[0]), args[1]
if cmd.startswith(".backup "):
    o = sqlite3.connect(banco)
    d = sqlite3.connect(nativo(cmd[len(".backup "):].strip().strip("\\"'")))
    o.backup(d)
    d.close()
else:
    c = sqlite3.connect(banco)
    for linha in c.execute(cmd):
        print("|".join(str(x) for x in linha))
'''

CHAVE_PY = 'command="{py}/deploy/atualizar.sh",no-port-forwarding,no-X11-forwarding,no-agent-forwarding,no-pty ssh-ed25519 AAAA-ci-python ci-py'
CHAVE_CENTRAL = 'command="/opt/central/deploy/atualizar.sh",no-port-forwarding,no-pty ssh-ed25519 AAAA-ci-central ci-central'
CHAVE_JAVA = 'command="{java}/deploy/vps/atualizar-java.sh",no-port-forwarding,no-X11-forwarding,no-agent-forwarding,no-pty ssh-ed25519 AAAA-ci-java ci-java'

ENV_JAVA = f"""ADMIN_PASSWORD={SENHA_ADMIN}
JWT_SECRET={SEGREDO_JWT}
EVOLUTION_KEY={CHAVE_EVOLUTION}
WEBHOOK_SECRET={SEGREDO_WEBHOOK}
AUTHENTICATION_API_KEY={CHAVE_EVOLUTION}
EVOLUTION_INSTANCE=principal
IP_PUBLICO=203.0.113.10
HC_MONITOR_URL={HC_MONITOR}
HC_BACKUP_URL={HC_BACKUP}
"""


class Ambiente18d(Ambiente):
    def __init__(self):
        super().__init__(falsos=("sleep", "flock"))
        for nome, corpo in (("docker", FAKE_DOCKER), ("curl", FAKE_CURL), ("crontab", FAKE_CRONTAB), ("ss", FAKE_SS), ("stat", FAKE_STAT),
                             ("chmod", FAKE_CHMOD), ("sudo", FAKE_SUDO)):
            _escrever(self.bin / nome, corpo)
        (self.dir / "sqlite3_falso.py").write_text(SQLITE3_PY, encoding="utf-8")
        if shutil.which("sqlite3") is None:
            _escrever(self.bin / "sqlite3", FAKE_SQLITE3)
        self.ak = self.tmp / "authorized_keys"
        self.cron = self.tmp / "crontab.txt"
        self.dados = self.tmp / "dados"
        self.dados.mkdir()
        self.destino = self.tmp / "backups"
        self.marca = self.tmp / "evolution-restart.marca"
        self.instalar_scripts()

    @property
    def py(self) -> str:
        return posix(self.decoy_python)

    @property
    def java(self) -> str:
        return posix(self.pasta)

    def escrever_env(self, texto=ENV_JAVA, modo=0o600):
        env = self.pasta / ".env"
        env.write_text(texto, encoding="utf-8", newline="\n")
        self.definir_modo(env, modo)

    def definir_modo(self, caminho, modo: int):
        d = self.dir / "modos"
        d.mkdir(exist_ok=True)
        (d / posix(caminho).replace("/", "_").replace(":", "_")).write_text(f"{modo:o}\n", encoding="utf-8")

    def preparar_troca(self):
        """O estado de hoje: Python no ar, imagens :atual, .env do Java, chaves e cron do Python."""
        self.escrever_env()
        self.imagem("assistente-java:atual", "J")
        self.imagem("assistente-transcritor:atual", "T")
        (self.decoy_python / "deploy").mkdir()
        _escrever(self.decoy_python / "deploy" / "backup.sh",
                  '#!/usr/bin/env bash\necho "backup-python rodou" >> "$FAKE_LOG"\n')
        self.ak.write_text(
            "ssh-ed25519 AAAA-pessoal pessoal\n" + CHAVE_PY.format(py=self.py) + "\n" + CHAVE_JAVA.format(java=self.java) + "\n"
            + CHAVE_CENTRAL + "\n",
            encoding="utf-8", newline="\n")
        self.definir_modo(self.ak, 0o600)
        self.cron.write_text(
            'MAILTO=""\n'
            f"*/5 * * * * {self.py}/deploy/monitorar.sh >> /var/backups/assistente/monitor.log 2>&1\n"
            f"30 3 * * * {self.py}/deploy/backup.sh >> /var/backups/assistente/backup.log 2>&1\n"
            "15 2 * * * /opt/central/deploy/backup.sh\n"
            "0 4 * * 0 /usr/local/bin/outra-coisa\n", encoding="utf-8", newline="\n")

    def rodar(self, script, *args, env=None, **kw):
        e = {"AUTHORIZED_KEYS": posix(self.ak), "FAKE_AK": posix(self.ak), "FAKE_CRONTAB": posix(self.cron),
             "FAKE_DADOS": posix(self.dados),
             "FAKE_PYTHON": posix(sys.executable), "BACKUP_DESTINO": posix(self.destino),
             "MARCA_RESTART": posix(self.marca)}
        e.update(env or {})
        return super().rodar(script, *args, env=e, **kw)

    def vps(self, nome):
        return self.pasta / "deploy" / "vps" / nome

    def snapshot(self):
        """Conteudo dos arquivos que a troca nao pode mexer nas recusas."""
        return {p.name: p.read_bytes() for p in (self.pasta / ".env", self.ak, self.cron) if p.exists()}

    def ativas(self, arquivo) -> list:
        return [l for l in Path(arquivo).read_text(encoding="utf-8").splitlines() if l.strip() and not l.lstrip().startswith("#")]
