#!/usr/bin/env bash
# Backup diário do Assistente em Java (cron do usuário deploy: 30 3 * * * /opt/assistente-java/deploy/vps/backup.sh).
# Derivado do backup.sh do Python (spec 18d, D15), só do PESSOAL:
#   assistente-AAAAMMDD-HHMMSS.tar.gz  : memoria.db (cópia consistente, via sqlite3 .backup) + memoria/
#   evolution-AAAAMMDD-HHMMSS.sql.gz.age : pg_dump da Evolution (sem ele, perder o banco = reler o QR), cifrado com a
#                                          chave pública BACKUP_AGE_RECIPIENT do .env (a privada fica fora da VPS).
#                                          Ele guarda mensagens dos clientes das instâncias atend-*, então o claro
#                                          nunca chega ao disco: o pg_dump vai por pipe direto para o age.
#   Sem BACKUP_AGE_RECIPIENT, como o Python sem o perfil atendimento: sai aberto (.sql.gz) e o log avisa (WARNING).
#   Com a variável mas sem o age instalado, falha e pinga /fail em vez de gravar aberto.
# Com o marcador .atendimento (spec 19a, o atendimento ligado ou aberto) há mais um, sempre cifrado como no Python:
#   atendimento-AAAAMMDD-HHMMSS.tar.gz.age : memoria.db do assistente-java-atendimento (sqlite3 .backup dentro dele)
#   e a Evolution passa a ser obrigatoriamente cifrada: sem BACKUP_AGE_RECIPIENT ou sem o age, falha e pinga /fail em vez de
#   gravar qualquer um dos dois abertos. Sem o marcador, o banco do atendimento fica parado no volume dele, intocado.
# Depois da troca para o PostgreSQL (spec F1c, D10; marcador .banco-pg, uma linha por instalação) o banco de cada instalação sai por pg_dump,
# no mesmo padrão de cifra da Evolution (e sempre cifrado com o atendimento ligado):
#   assistente-pg-AAAAMMDD-HHMMSS.sql.gz[.age]  : pg_dump do assistente_pessoal (superusuário do postgres, --clean --if-exists)
#   atendimento-pg-AAAAMMDD-HHMMSS.sql.gz.age   : pg_dump do assistente_atendimento (só com o atendimento ligado)
#   e o assistente-*.tar.gz / atendimento-*.tar.gz.age passam a levar só memoria/ (o SQLite parado no volume não é backup: ficou da troca).
# Mesmo destino, mesmo formato de nome e mesmos 14 dias do Python: o deploy/baixar-backup.ps1 segue servindo.
# -E: o trap de ERR vale também dentro das funções
set -Eeuo pipefail

source "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/comum.sh"
DESTINO=${BACKUP_DESTINO:-/var/backups/assistente}
DIAS=${BACKUP_DIAS:-14}
QUANDO=$(date +%Y%m%d-%H%M%S)
cd "$PASTA"
# O backup tem dados pessoais: só o usuário deploy lê (os arquivos saem 600 e a pasta 700)
umask 077
mkdir -p "$DESTINO"
chmod 700 "$DESTINO"

valor() { grep -E "^$1=" .env | tail -1 | cut -d= -f2- | tr -d '"'"'" || true; }

# healthchecks.io (opcional): avisa se o backup falhar ou deixar de rodar
HC=$(valor HC_BACKUP_URL)
falhou() {
    # Num subshell (o -E leva o trap para os $(...)), só sai: quem avisa é o script, uma vez
    [[ $BASHPID == "$$" ]] || exit 1
    trap - ERR
    # Arquivo pela metade (disco cheio, container fora) nunca fica parecendo um backup
    rm -f "$DESTINO"/*-"$QUANDO".*.parcial
    echo "$(date '+%F %T') backup FALHOU: $1" >&2
    if [[ -n $HC ]]; then curl -fsS -m 10 --retry 3 --data-raw "$1" "$HC/fail" >/dev/null || true; fi
    exit 1
}
ETAPA="backup do assistente-java (o container está rodando?)"
trap 'falhou "$ETAPA"' ERR

# Grava a saída do comando em <nome>.parcial e só renomeia no fim: um "ls" nunca pega um pela metade
gravar() {
    local nome=$1
    shift
    "$@" > "$DESTINO/$nome.parcial"
    mv "$DESTINO/$nome.parcial" "$DESTINO/$nome"
}

# O mesmo, cifrado no caminho: o conteúdo aberto nunca chega ao disco
gravar_cifrado() {
    local nome=$1
    shift
    "$@" | age -r "$RECIPIENTE" > "$DESTINO/$nome.parcial"
    mv "$DESTINO/$nome.parcial" "$DESTINO/$nome"
}

# O backup online do sqlite3 é seguro com o Java rodando (respeita o WAL e as escritas em andamento). Com a instalação já no PostgreSQL
# (marcador .banco-pg) o banco sai pelo pg_dump e aqui só vai a pasta memoria/
copia_do_banco() {
    local servico=${1:-assistente-java} inst=pessoal modo=sqlite
    [[ $servico == assistente-java-atendimento ]] && inst=atendimento
    if banco_pg_tem "$inst"; then modo=pg; fi
    # O modo entra no texto do script (e não como argumento): o script segue sendo o último argumento do comando
    compose exec -T "$servico" sh -euc "modo=$modo
"'
        # A cópia aberta do banco nunca fica na camada gravável do container, nem quando o tar falha
        trap "rm -rf /tmp/backup" EXIT
        rm -rf /tmp/backup && mkdir -p /tmp/backup
        if [ "$modo" = sqlite ]; then sqlite3 /dados/memoria.db ".backup /tmp/backup/memoria.db"; fi
        if [ -d /dados/memoria ]; then cp -a /dados/memoria /tmp/backup/; fi
        tar -C /tmp/backup -czf - .
    '
}

# O banco de uma instalação no PostgreSQL: superusuário do container (o mesmo da Evolution), sem senha em argumento
dump_assistente() {
    compose exec -T postgres pg_dump -U evolution --clean --if-exists "assistente_$1" | gzip
}

# Mesmo padrão da Evolution: cifrado se há chave; sem ela, aberto com aviso (o atendimento ligado já exigiu a chave acima)
gravar_dump_assistente() {
    local base=$1 inst=$2
    if [[ -n $RECIPIENTE ]]; then
        gravar_cifrado "$base-$QUANDO.sql.gz.age" dump_assistente "$inst"
    else
        echo "$(date '+%F %T') WARNING: BACKUP_AGE_RECIPIENT vazio no .env: o dump de $inst foi gravado ABERTO" >&2
        gravar "$base-$QUANDO.sql.gz" dump_assistente "$inst"
    fi
}

dump_evolution() {
    compose exec -T postgres pg_dump -U evolution --clean --if-exists evolution | gzip
}

gravar "assistente-$QUANDO.tar.gz" copia_do_banco

ETAPA="dump da Evolution"
RECIPIENTE=$(valor BACKUP_AGE_RECIPIENT)
ATENDIMENTO=0
[[ $(atendimento_estado) == desligado ]] || ATENDIMENTO=1
if ((ATENDIMENTO)); then
    [[ -n $RECIPIENTE ]] || falhou "BACKUP_AGE_RECIPIENT vazio no .env: backup do atendimento e da Evolution não feito"
    command -v age >/dev/null || falhou "age não instalado (apt-get install age): backup do atendimento e da Evolution não feito"
    gravar_cifrado "evolution-$QUANDO.sql.gz.age" dump_evolution
    ETAPA="backup do atendimento (o container está rodando?)"
    gravar_cifrado "atendimento-$QUANDO.tar.gz.age" copia_do_banco assistente-java-atendimento
elif [[ -n $RECIPIENTE ]]; then
    if ! command -v age >/dev/null; then
        falhou "age não instalado (apt-get install age): dump da Evolution não feito"
    fi
    gravar_cifrado "evolution-$QUANDO.sql.gz.age" dump_evolution
else
    echo "$(date '+%F %T') WARNING: BACKUP_AGE_RECIPIENT vazio no .env: o dump da Evolution (mensagens dos clientes) foi gravado ABERTO" >&2
    gravar "evolution-$QUANDO.sql.gz" dump_evolution
fi

if banco_pg_tem pessoal; then
    ETAPA="dump do PESSOAL (PostgreSQL)"
    gravar_dump_assistente assistente-pg pessoal
fi
if ((ATENDIMENTO)) && banco_pg_tem atendimento; then
    ETAPA="dump do ATENDIMENTO (PostgreSQL)"
    gravar_dump_assistente atendimento-pg atendimento
fi

ETAPA="limpeza dos backups antigos"
find "$DESTINO" -maxdepth 1 -type f \( -name 'assistente-*' -o -name 'evolution-*' -o -name 'atendimento-*' \) -mtime +"$((DIAS - 1))" -delete
tamanho="assistente $(du -h "$DESTINO/assistente-$QUANDO.tar.gz" | cut -f1)"
if ((ATENDIMENTO)); then tamanho+=", atendimento $(du -h "$DESTINO/atendimento-$QUANDO.tar.gz.age" | cut -f1)"; fi
echo "$(date '+%F %T') backup ok: $tamanho"
if [[ -n $HC ]]; then curl -fsS -m 10 --retry 3 "$HC" >/dev/null || true; fi
