"""Infra dos testes da spec F1c (troca do SQLite para o PostgreSQL pelo atualizar-java.sh e a volta): docker, git e flock FALSOS.

O docker falso aqui TEM ESTADO (em $FAKE_DIR), o bastante para ensaiar a troca e a volta de ponta a ponta sem nenhum servico real:
- imagens/<tag>   : a "identidade" de cada tag (o pull grava a referencia; as tags locais copiam). O label br.com.confirmia.banco=pg1 so existe
                    nas imagens puxadas (identidade "ghcr...") e so se FAKE_BANCO=pg1; o schema=17 (do SQLite), so nas puxadas sem FAKE_BANCO.
- rodando/<servico>: a identidade da imagem com que o servico subiu (`compose up`); `stop` apaga. A saude de um servico que roda uma imagem
                    puxada e FAKE_SAUDE_NOVA (padrao healthy); a de uma imagem antiga, FAKE_SAUDE_ANTIGA (padrao healthy).
- volumes/<servico>/memoria.db : o "SQLite sintetico" do volume (o teste o cria; o docker falso so copia, nunca escreve nele) e a copia
                    pre-pg-*.db que o `run ... sqlite3 .backup` faz.
- pg_roles, pg_dbs, pg_ext_<banco>, pg_dados/<banco> : o PostgreSQL falso (usuarios, bancos, extensoes e "banco com dados"). O migrador falso
                    recusa destino com dados, como o de verdade; o `ALTER DATABASE ... RENAME` move os dados junto.
Variaveis de roteiro (todas opcionais): FAKE_BANCO, FAKE_PULL_FALHA, FAKE_SAUDE_NOVA, FAKE_SAUDE_ANTIGA, FAKE_UP_FALHA_NOVA, FAKE_STOP_FALHA,
FAKE_SEM_SQLITE (servico sem memoria.db: o `run` sai 3), FAKE_BACKUP_FALHA (servicos separados por virgula), FAKE_MIGRADOR (servico=modo,...; modos:
ok, falha, diverge, diverge0, semlinha, vaza, semsenha), FAKE_PG_FORA, FAKE_RENAME_FALHA, FAKE_COMPOSE_CONFIG_FALHA, FAKE_VOLUME_SEM_SQLITE, FAKE_IDENT_NOVA (so essa identidade conta como imagem nova),
FAKE_PG_MEMORIA (limite do container postgres, em bytes; padrao 1g; o `up postgres` o leva a 1g), FAKE_PG_SAUDE.
Nada de rede, de ssh nem de .env real; as senhas dos testes sao sinteticas.
"""
import hashlib
import re
from pathlib import Path

from falsos import SHA, Ambiente, TesteComBash, _escrever, posix  # noqa: F401

SENHAS = {
    "PG_PESSOAL_DONO_SENHA": "sinteticapessoaldonoaaaa1111",
    "PG_PESSOAL_APP_SENHA": "sinteticapessoalappbbbb2222",
    "PG_ATENDIMENTO_DONO_SENHA": "sinteticaatenddonocccc3333",
    "PG_ATENDIMENTO_APP_SENHA": "sinteticaatendappdddd4444",
}
SEGREDO_ENV = "segredo-sintetico-do-env-0123456789"

FAKE_DOCKER_F1C = r'''#!/usr/bin/env bash
echo "cwd=$PWD docker $*" >> "$FAKE_LOG"
imagens="$FAKE_DIR/imagens"; rodando="$FAKE_DIR/rodando"; volumes="$FAKE_DIR/volumes"
mkdir -p "$imagens" "$rodando" "$volumes" "$FAKE_DIR/pg_dados"
touch "$FAKE_DIR/pg_roles" "$FAKE_DIR/pg_dbs"
chave() { printf '%s' "$1" | tr '/:' '__'; }
lista_tem() { [[ ",$1," == *",$2,"* ]]; }
# FAKE_X="servico=valor,servico=valor": o valor do servico (ou vazio)
por_servico() { local par; for par in ${1//,/ }; do [[ ${par%%=*} == "$2" ]] && { echo "${par#*=}"; return 0; }; done; return 0; }
eh_nova() { if [[ -n "${FAKE_IDENT_NOVA:-}" ]]; then [[ $1 == "$FAKE_IDENT_NOVA" ]]; else [[ $1 == ghcr* ]]; fi; }
saude_de() {
  local s="$1" ident
  [[ $s == postgres ]] && { echo "${FAKE_PG_SAUDE:-healthy}"; return 0; }
  [[ -f "$rodando/$s" ]] || return 0
  ident=$(cat "$rodando/$s")
  if [[ $s == transcritor ]]; then echo healthy
  elif eh_nova "$ident"; then echo "${FAKE_SAUDE_NOVA:-healthy}"
  else echo "${FAKE_SAUDE_ANTIGA:-healthy}"; fi
}
imagem_do_servico() { case "$1" in transcritor) echo assistente-transcritor_atual ;; *) echo assistente-java_atual ;; esac; }

psql_falso() {
  local consulta="" arquivo="" prev="" banco=postgres a
  for a in "$@"; do
    [[ $prev == -c ]] && consulta="$a"
    [[ $prev == -f ]] && arquivo="$a"
    [[ $prev == -d ]] && banco="$a"
    prev="$a"
  done
  [[ -z "${FAKE_PG_FORA:-}" ]] || { echo "Error response from daemon: container postgres is not running" >&2; return 1; }
  if [[ -n $consulta ]]; then
    if [[ $consulta == "SELECT 1" ]]; then echo 1
    elif [[ $consulta == *pg_auth_members* && $consulta =~ r\.rolname\ =\ \'([a-z_]+)\'\ AND\ u\.rolname\ =\ \'([a-z_]+)\' ]]; then grep -qx "${BASH_REMATCH[1]}:${BASH_REMATCH[2]}" "$FAKE_DIR/pg_membros" 2>/dev/null && echo 1
  elif [[ $consulta =~ rolname\ =\ \'([a-z_]+)\' ]]; then grep -qx "${BASH_REMATCH[1]}" "$FAKE_DIR/pg_roles" && echo 1
    elif [[ $consulta =~ extname\ =\ \'([a-z_]+)\' ]]; then grep -qx "${BASH_REMATCH[1]}" "$FAKE_DIR/pg_ext_$banco" 2>/dev/null && echo 1
    elif [[ $consulta == *datcollate* && $consulta =~ datname\ =\ \'([a-z_]+)\' ]]; then cat "$FAKE_DIR/pg_collate_${BASH_REMATCH[1]}" 2>/dev/null || echo C
    elif [[ $consulta =~ datname\ =\ \'([a-z_]+)\' ]]; then grep -qx "${BASH_REMATCH[1]}" "$FAKE_DIR/pg_dbs" && echo 1
    elif [[ $consulta =~ ^ALTER\ DATABASE\ ([a-z_0-9]+)\ RENAME\ TO\ ([a-z_0-9]+)$ ]]; then
      [[ -z "${FAKE_RENAME_FALHA:-}" ]] || { echo "ERROR: database is being accessed by other users" >&2; return 1; }
      de="${BASH_REMATCH[1]}"; para="${BASH_REMATCH[2]}"
      sed -i "s/^$de\$/$para/" "$FAKE_DIR/pg_dbs"
      [[ -f "$FAKE_DIR/pg_dados/$de" ]] && mv "$FAKE_DIR/pg_dados/$de" "$FAKE_DIR/pg_dados/$para"
      [[ -f "$FAKE_DIR/pg_ext_$de" ]] && mv "$FAKE_DIR/pg_ext_$de" "$FAKE_DIR/pg_ext_$para"
      echo "RENAME $de $para" >> "$FAKE_DIR/pg_eventos"
    elif [[ $consulta == *flyway_schema_history* ]]; then
      [[ -z "${FAKE_FLYWAY_LEITURA_FALHA:-}" ]] || { echo "ERROR: relation flyway_schema_history does not exist" >&2; return 1; }
      cat "$FAKE_DIR/flyway_$banco" 2>/dev/null || echo "${FAKE_FLYWAY_APLICADA:-3}"
    elif [[ $consulta == *query_to_xml* ]]; then printf 'conversa 3\nmensagem 12\nlog_servidor 40\n'
    fi
    return 0
  fi
  if [[ $arquivo == - ]]; then
    sql=$(cat)
    printf '%s\n---\n' "$sql" >> "$FAKE_DIR/sql.log"
    if [[ $sql == *"A volta da F2a"* ]]; then
      [[ -z "${FAKE_VOLTA_FALHA:-}" ]] || { echo "ERROR: falha sintetica na volta" >&2; return 1; }
      echo "VOLTA_F2A $banco" >> "$FAKE_DIR/eventos"
    fi
    if [[ $banco != postgres ]]; then echo "SQL em $banco" >> "$FAKE_DIR/sql.log"; fi
    while IFS= read -r linha; do
      if [[ $linha =~ ^CREATE\ ROLE\ ([a-z_]+)\  ]]; then echo "${BASH_REMATCH[1]}" >> "$FAKE_DIR/pg_roles"; fi
      if [[ $linha =~ ^CREATE\ DATABASE\ ([a-z_]+)\  ]]; then
        nome="${BASH_REMATCH[1]}"; echo "$nome" >> "$FAKE_DIR/pg_dbs"
        if [[ $linha =~ LC_COLLATE\ \'([A-Za-z_.0-9-]+)\' ]]; then echo "${BASH_REMATCH[1]}" > "$FAKE_DIR/pg_collate_$nome"; else echo en_US.utf8 > "$FAKE_DIR/pg_collate_$nome"; fi
      fi
  if [[ $linha =~ ^GRANT\ ([a-z_]+)\ TO\ ([a-z_]+)\; ]]; then echo "${BASH_REMATCH[1]}:${BASH_REMATCH[2]}" >> "$FAKE_DIR/pg_membros"; fi
    if [[ $linha =~ ^CREATE\ EXTENSION\ IF\ NOT\ EXISTS\ ([a-z_]+) ]]; then echo "${BASH_REMATCH[1]}" >> "$FAKE_DIR/pg_ext_$banco"; fi
    done <<< "$sql"
  fi
  return 0
}

# O que o `compose run --rm --no-deps -T [-e VAR] [-v ...] --entrypoint X <servico> <args...>` faz
run_falso() {
  local ep="" servico="" amb="" a
  while [[ $# -gt 0 ]]; do
    case "$1" in
      -e) amb="$amb $2"; shift 2 ;;
      -v|--entrypoint) [[ $1 == --entrypoint ]] && ep="$2"; shift 2 ;;
      -*) shift ;;
      *) servico="$1"; shift; break ;;
    esac
  done
  case "$ep" in
    sh)
      # a copia do SQLite: `sh -euc <script> sh <nome da copia>`
      if lista_tem "${FAKE_BACKUP_FALHA:-}" "$servico"; then echo "sqlite3: disk I/O error" >&2; return 1; fi
      if lista_tem "${FAKE_SEM_SQLITE:-}" "$servico" || [[ ! -f "$volumes/$servico/memoria.db" ]]; then return 3; fi
      # `-euc <script> sh <copia> [copia a manter...]`: depois da copia, as pre-pg-*.db de tentativas anteriores (que nao sao a de agora nem
      # uma das guardadas) saem do volume
      local copia="$4" f n k guardar
      cp "$volumes/$servico/memoria.db" "$volumes/$servico/$copia"
      echo "COPIA $servico $copia" >> "$FAKE_DIR/eventos"
      for f in "$volumes/$servico"/pre-pg-*.db; do
        [[ -e $f ]] || continue
        n=${f##*/}; guardar=0
        for k in "${@:4}"; do [[ $k == "$n" ]] && guardar=1; done
        if ((guardar == 0)); then rm -f "$f"; echo "APAGOU $servico $n" >> "$FAKE_DIR/eventos"; fi
      done
      return 0 ;;
    test)
      # `--entrypoint test <servico> -f /dados/memoria.db`: o SQLite esta no volume do servico?
      [[ -z "${FAKE_VOLUME_SEM_SQLITE:-}" && -f "$volumes/$servico/memoria.db" ]]; return $? ;;
    java)
      # Spec X3: o pre-voo (PreVooCli) pela imagem nova, com o env do servico; FAKE_PREVOO_FALHA lista os servicos que reprovam
      if [[ "$*" == *PreVooCli* ]]; then
        echo "PREVOO $servico tag=${ASSISTENTE_JAVA_TAG:-}" >> "$FAKE_DIR/eventos"
        if lista_tem "${FAKE_PREVOO_FALHA:-}" "$servico"; then
          echo "pré-voo reprovado: O isolamento por cliente está desligado no banco: tabela(s) sem RLS ligada e forçada: zz_backup_sintetica" >&2; return 1
        fi
        echo "pré-voo aprovado"; return 0
      fi
      local url="" sqlite="" modo
      modo=$(por_servico "${FAKE_MIGRADOR:-}" "$servico"); modo=${modo:-ok}
      while [[ $# -gt 0 ]]; do
        [[ $1 == --url ]] && url="$2"
        [[ $1 == --sqlite ]] && sqlite="$2"
        shift
      done
      # a senha do dono tem de estar no AMBIENTE do processo (o -e sem valor), nunca no argumento
      if [[ $amb == *PG_MIGRADOR_SENHA* && -n "${PG_MIGRADOR_SENHA:-}" ]]; then echo "MIGRADOR_SENHA_NO_AMBIENTE=sim" >> "$FAKE_DIR/eventos"
      else echo "Falta a senha do dono do schema na variável PG_MIGRADOR_SENHA" >&2; return 2; fi
      [[ $modo != semsenha ]] || return 2
      local banco="${url##*/}" copia="${sqlite#/dados/}"
      [[ -f "$volumes/$servico/$copia" ]] || { echo "Migração recusada: O arquivo do SQLite de origem não existe" >&2; return 1; }
      if [[ -f "$FAKE_DIR/pg_dados/$banco" ]]; then echo "Migração recusada: o destino já tem dados" >&2; return 1; fi
      case "$modo" in
        falha) echo "Falha inesperada: org.postgresql.util.PSQLException" >&2; return 1 ;;
        vaza) echo "Falha: senha=$PG_MIGRADOR_SENHA" >&2; return 1 ;;
        diverge) echo "mensagem                       origem=12 destino=11 hash_origem=aaaaaaaaaaaaaaaa hash_destino=bbbbbbbbbbbbbbbb DIVERGE"
                 echo "Migração recusada: a conferência divergiu" >&2; return 1 ;;
        diverge0) echo "mensagem                       origem=12 destino=11 hash_origem=aaaaaaaaaaaaaaaa hash_destino=bbbbbbbbbbbbbbbb DIVERGE"
                  echo "Migrado e conferido: 30 tabelas, 8522 linhas"; echo dados > "$FAKE_DIR/pg_dados/$banco"; return 0 ;;
        semlinha) echo "Schema: 2 migração(ões) do Flyway aplicada(s)"; return 0 ;;
        ok|vaza2)
          echo "Schema: 2 migração(ões) do Flyway aplicada(s)"
          echo "conversa                       origem=20 destino=20 hash_origem=d7080c324536394b hash_destino=d7080c324536394b OK"
          echo "mensagem                       origem=280 destino=280 hash_origem=977dee805e77a376 hash_destino=977dee805e77a376 OK"
          echo "Migrado e conferido: 30 tabelas, 8522 linhas"
          echo dados > "$FAKE_DIR/pg_dados/$banco"
          echo "MIGROU $servico $banco" >> "$FAKE_DIR/eventos"
          return 0 ;;
      esac ;;
  esac
  return 0
}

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
        ident=$(cat "$imagens/$(chave "$alvo")")
        if [[ "$*" == *br.com.confirmia.banco* ]]; then
          [[ $ident == ghcr* ]] && echo "${FAKE_BANCO-}"
        elif [[ "$*" == *br.com.confirmia.flyway* ]]; then
          # o label do Flyway so existe nas imagens puxadas cuja identidade termina em -fwN (a F1c nao tem o label)
          # FAKE_FLYWAY_ROTULO (QA): devolve este texto cru como label (lixo, vazio, injecao), qualquer que seja a imagem
          if [[ -n "${FAKE_FLYWAY_ROTULO+x}" ]]; then printf '%s
' "$FAKE_FLYWAY_ROTULO"
          # FAKE_FLYWAY_ROTULO_NOVA (F4a): o label so da imagem que o deploy puxa (a "nova"; FAKE_IDENT_NOVA); as outras seguem o -fwN da identidade
          elif [[ -n "${FAKE_FLYWAY_ROTULO_NOVA:-}" ]] && eh_nova "$ident"; then echo "$FAKE_FLYWAY_ROTULO_NOVA"
          else [[ $ident =~ -fw([0-9]+)$ ]] && echo "${BASH_REMATCH[1]}"; fi
        elif [[ "$*" == *br.com.confirmia.schema* ]]; then
          if [[ $ident == ghcr* && -z "${FAKE_BANCO-}" ]]; then echo "${FAKE_SCHEMA-17}"; fi
        fi
        exit 0 ;;
      prune) exit 0 ;;
    esac; exit 0 ;;
  inspect)
    if [[ "$*" == *HostConfig.Memory* ]]; then cat "$FAKE_DIR/pg_memoria" 2>/dev/null || echo "${FAKE_PG_MEMORIA:-1073741824}"; exit 0; fi
    if [[ "$*" == *Health* ]]; then saude_de "$(echo "${@: -1}" | sed 's/^cid-//')"; fi
    exit 0 ;;
  compose)
    shift
    while [[ $# -gt 0 ]]; do
      case "$1" in
        -f|--file|-p|--project-name|--project-directory|--env-file|--profile) shift 2 ;;
        --*) shift ;;
        *) break ;;
      esac
    done
    sub="$1"; shift
    case "$sub" in
      config) [[ -z "${FAKE_COMPOSE_CONFIG_FALHA:-}" ]] || exit 1; exit 0 ;;
      up)
        servicos=(); for a in "$@"; do [[ $a == -* ]] || servicos+=("$a"); done
        ident=$(cat "$imagens/assistente-java_atual" 2>/dev/null)
        if [[ -n "${FAKE_UP_FALHA_NOVA:-}" ]] && eh_nova "$ident"; then exit 1; fi
        for s in "${servicos[@]}"; do
          if [[ $s == postgres ]]; then echo 1073741824 > "$FAKE_DIR/pg_memoria"; echo "UP postgres" >> "$FAKE_DIR/eventos"; continue; fi
          cat "$imagens/$(imagem_do_servico "$s")" > "$rodando/$s"
          echo "UP $s $(cat "$rodando/$s")" >> "$FAKE_DIR/eventos"
        done
        exit 0 ;;
      stop)
        [[ -z "${FAKE_STOP_FALHA:-}" ]] || exit 1
        for a in "$@"; do [[ $a == -* ]] || { rm -f "$rodando/$a"; echo "STOP $a" >> "$FAKE_DIR/eventos"; }; done
        exit 0 ;;
      ps) echo "cid-${@: -1}"; exit 0 ;;
      logs) echo "log sintetico"; exit 0 ;;
      run) run_falso "$@"; exit $? ;;
      exec)
        # `exec -T postgres psql ...`, `exec -T postgres pg_dump ...` ou `exec -T <servico> sh -c ...`
        args=("$@"); alvo=""
        for a in "${args[@]}"; do [[ $a == -* ]] || { alvo="$a"; break; }; done
        if [[ $alvo == postgres ]]; then
          if [[ "$*" == *" psql "* ]]; then psql_falso "$@"; exit $?; fi
          if [[ "$*" == *pg_dump* ]]; then echo "-- dump sintetico"; exit 0; fi
          exit 0
        fi
        echo 2; exit 0 ;;
      *) exit 0 ;;
    esac ;;
  *) exit 0 ;;
esac
'''

ANTIGA = "JAVA-ANTIGA-SQLITE"
TR_ANTIGA = "TR-ANTIGA"
JAVA_SHA = f"ghcr.io/abnerluan/assistente-java:{SHA}"
TR_SHA = f"ghcr.io/abnerluan/assistente-java-transcritor:{SHA}"


def sha256(p):
    return hashlib.sha256(Path(p).read_bytes()).hexdigest()


class Troca(TesteComBash):
    """Um 'servidor' com o Java antigo no SQLite, pronto para receber um deploy de imagem pg1."""

    def preparar(self, atendimento=False, banco="pg1", senhas=None, recipiente=False, sqlite=True, **env):
        a = Ambiente(falsos=("git", "flock"))
        self.addCleanup(a.limpar)
        _escrever(a.bin / "docker", FAKE_DOCKER_F1C)
        a.instalar_scripts()
        senhas = SENHAS if senhas is None else senhas
        env_txt = f"JWT_SECRET={SEGREDO_ENV}\nWEBHOOK_SECRET={SEGREDO_ENV}\nPOSTGRES_PASSWORD=outra-senha-sintetica-0000\n"
        env_txt += "".join(f"{k}={v}\n" for k, v in senhas.items())
        (a.pasta / ".env").write_text(env_txt, encoding="utf-8", newline="\n")
        a.imagem("assistente-java:atual", ANTIGA)
        a.imagem("assistente-transcritor:atual", TR_ANTIGA)
        a.imagem("assistente-java:anterior", "JAVA-ANTERIOR-ANTIGA")
        a.imagem("assistente-transcritor:anterior", "TR-ANTERIOR-ANTIGA")
        rodando = a.dir / "rodando"
        rodando.mkdir(exist_ok=True)
        (rodando / "assistente-java").write_text(ANTIGA, encoding="utf-8")
        (rodando / "transcritor").write_text(TR_ANTIGA, encoding="utf-8")
        servicos = ["assistente-java"]
        if atendimento:
            (a.pasta / ".atendimento").write_text("ligado 2026-11-20T10:00:00-03:00 abc\n", encoding="utf-8", newline="\n")
            (rodando / "assistente-java-atendimento").write_text(ANTIGA, encoding="utf-8")
            servicos.append("assistente-java-atendimento")
        self.sqlites = {}
        if sqlite:
            for s in servicos:
                d = a.dir / "volumes" / s
                d.mkdir(parents=True, exist_ok=True)
                (d / "memoria.db").write_bytes(b"SQLITE-SINTETICO-" + s.encode() + b"\n" + bytes(range(64)))
                self.sqlites[s] = sha256(d / "memoria.db")
        self.env = {"FAKE_BANCO": banco, **env}
        return a

    def deploy(self, a, **env):
        e = dict(self.env)
        e.update(env)
        e["SSH_ORIGINAL_COMMAND"] = f"deploy {SHA}"
        return a.rodar(a.pasta / "deploy" / "vps" / "atualizar-java.sh", env=e)

    def voltar(self, a, *args, **env):
        e = dict(self.env)
        e.update(env)
        return a.rodar(a.pasta / "deploy" / "vps" / "voltar-para-sqlite.sh", *args, env=e)

    # --- o que o falso guardou ---
    def eventos(self, a):
        f = a.dir / "eventos"
        return f.read_text(encoding="utf-8").splitlines() if f.exists() else []

    def rodando(self, a, servico="assistente-java"):
        f = a.dir / "rodando" / servico
        return f.read_text(encoding="utf-8") if f.exists() else None

    def bancos(self, a):
        f = a.dir / "pg_dbs"
        return f.read_text(encoding="utf-8").split() if f.exists() else []

    def com_dados(self, a):
        d = a.dir / "pg_dados"
        return sorted(p.name for p in d.iterdir()) if d.exists() else []

    def sql(self, a):
        f = a.dir / "sql.log"
        return f.read_text(encoding="utf-8") if f.exists() else ""

    def marcador(self, a):
        f = a.pasta / ".banco-pg"
        return f.read_text(encoding="utf-8").splitlines() if f.exists() else []

    def tudo(self, a, r):
        """O que um argumento de comando ou a saida do script mostram (o SQL por stdin do psql, com os CREATE ROLE, nao conta)."""
        return a.log.read_text(encoding="utf-8") + "\n" + r.stdout + "\n" + r.stderr

    def sem_senha(self, a, r, senhas=SENHAS):
        texto = self.tudo(a, r)
        for nome, valor in senhas.items():
            self.assertNotIn(valor, texto, f"a senha de {nome} apareceu")
        self.assertNotIn(SEGREDO_ENV, texto)

    def sqlite_intacto(self, a):
        for s, h in self.sqlites.items():
            self.assertEqual(sha256(a.dir / "volumes" / s / "memoria.db"), h, f"o SQLite de {s} mudou")
        texto = a.log.read_text(encoding="utf-8")
        self.assertNotRegex(texto, r"(?i)\bDROP\b")
        self.assertNotRegex(texto, r"rm -f? ?/dados/memoria\.db")
        self.assertNotRegex(self.sql(a), r"(?i)\bDROP\b")
