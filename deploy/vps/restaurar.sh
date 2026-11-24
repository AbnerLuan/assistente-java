#!/usr/bin/env bash
# Restaura um backup do PESSOAL ou do ATENDIMENTO (atendimento-*.tar.gz.age, spec 19a) no Assistente em Java (spec 18d, D15) e, opcionalmente, o da Evolution:
#   [AGE_IDENTIDADE=/caminho/chave-age.txt] ./restaurar.sh /var/backups/assistente/assistente-AAAAMMDD-HHMMSS.tar.gz [evolution-AAAAMMDD-HHMMSS.sql.gz[.age]]
# O .age é decifrado com a chave privada de AGE_IDENTIDADE (que não mora na VPS), num diretório temporário só do dono.
# O que estava em /dados vai para /dados/anterior-<data>/: nada é apagado. Com a pilha do Java de pé (depois da troca).
# Instalação já no PostgreSQL (spec F1c, marcador .banco-pg): o banco volta de um dump, pelo superusuário do container postgres:
#   ./restaurar.sh /var/backups/assistente/assistente-pg-AAAAMMDD-HHMMSS.sql.gz[.age]      (PESSOAL)
#   ./restaurar.sh /var/backups/assistente/atendimento-pg-AAAAMMDD-HHMMSS.sql.gz.age       (ATENDIMENTO)
# O dump tem --clean --if-exists: recria os objetos dentro do banco existente (a aplicação fica parada durante). O tar dessas instalações só tem
# memoria/ e restaura só ela (o SQLite parado no volume, da troca, nunca é mexido).
set -euo pipefail

source "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/comum.sh"
ARQUIVO=$(realpath "${1:?uso: restaurar.sh <assistente-....tar.gz | atendimento-....tar.gz.age> [evolution-....sql.gz[.age]]}")
EVOLUTION=${2:+$(realpath "$2")}
cd "$PASTA"

# O nome escolhe o serviço (o do atendimento é sempre cifrado: atendimento-*.tar.gz.age, também o atendimento-pre-ligar-*)
NOME=$(basename "$ARQUIVO")
SERVICO=assistente-java
VOLUME=assistente_dados
ATENDIMENTO=0
if [[ $NOME == atendimento-*.tar.gz.age ]]; then
    ATENDIMENTO=1
    SERVICO=assistente-java-atendimento
    VOLUME=assistente_dados_atendimento
fi

# Decifrados num diretório só do dono, apagado na saída
TEMPORARIO=$(umask 077 && mktemp -d)
trap 'rm -rf "$TEMPORARIO"' EXIT
decifrado() {
    if [[ $1 != *.age ]]; then
        echo "$1"
        return
    fi
    [[ -n ${AGE_IDENTIDADE:-} && -f $AGE_IDENTIDADE ]] || { echo "$1 é cifrado: passe AGE_IDENTIDADE=<chave privada do age>" >&2; exit 1; }
    local saida
    saida="$TEMPORARIO/$(basename "${1%.age}")"
    age -d -i "$AGE_IDENTIDADE" -o "$saida" "$1"
    echo "$saida"
}
ARQUIVO=$(decifrado "$ARQUIVO")
if [[ -n $EVOLUTION ]]; then
    EVOLUTION=$(decifrado "$EVOLUTION")
fi

# O dump do PostgreSQL (spec F1c, D10)
if [[ $NOME == *-pg-*.sql.gz || $NOME == *-pg-*.sql.gz.age ]]; then
    INSTALACAO=pessoal
    [[ $NOME == atendimento-pg-* ]] && { INSTALACAO=atendimento; SERVICO=assistente-java-atendimento; }
    [[ -z $EVOLUTION ]] || { echo "RECUSADO: o dump do PostgreSQL do assistente não restaura a Evolution junto; rode de novo com o dump dela"; exit 1; }
    banco_pg_tem "$INSTALACAO" || { echo "RECUSADO: $INSTALACAO não está no PostgreSQL (sem a linha em $ARQUIVO_DO_BANCO_PG); use o backup tar"; exit 1; }
    gzip -t "$ARQUIVO" || { echo "$ARQUIVO não é um gzip válido"; exit 1; }
    echo "==> parando o $SERVICO"
    compose --profile atendimento-java stop "$SERVICO"
    echo "==> restaurando $ARQUIVO em assistente_$INSTALACAO"
    gunzip -c "$ARQUIVO" | compose exec -T postgres psql -q -U "${PG_SUPERUSUARIO:-evolution}" -d "assistente_$INSTALACAO" -v ON_ERROR_STOP=1 -f - >/dev/null
    echo "==> subindo"
    compose --profile atendimento-java up -d --no-deps "$SERVICO"
    sleep 3
    echo "Contagem no banco restaurado:"
    "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/contar.sh" "$SERVICO"
    exit 0
fi

# Instalação no PostgreSQL: o tar só leva memoria/ (e o restaurar não mexe no SQLite parado do volume)
MODO=sqlite
if [[ $ATENDIMENTO == 1 ]]; then banco_pg_tem atendimento && MODO=pg; else banco_pg_tem pessoal && MODO=pg; fi

# Sem pipe: com pipefail, o grep -q sai cedo e o SIGPIPE no tar faria a checagem falhar
if [[ $MODO == sqlite ]]; then
    grep -qx './memoria.db' <(tar -tzf "$ARQUIVO") || { echo "$ARQUIVO não tem ./memoria.db"; exit 1; }
else
    tar -tzf "$ARQUIVO" >/dev/null || { echo "$ARQUIVO não é um tar.gz válido"; exit 1; }
fi

# Só com a pilha do Java dona dos volumes
while IFS= read -r projeto; do
    if [[ $projeto != assistente-java ]]; then
        echo "RECUSADO: o volume $VOLUME está em uso por container rodando do projeto '${projeto:-sem projeto}', não do assistente-java."
        exit 1
    fi
done < <(docker ps --filter volume="$VOLUME" --format '{{.Label "com.docker.compose.project"}}')

# O profile do atendimento vale sempre que o alvo é ele (o serviço fica removido depois do `desligar`)
compose_alvo() {
    if ((ATENDIMENTO)); then compose --profile atendimento-java "$@"; else compose "$@"; fi
}

echo "==> parando o $SERVICO"
compose_alvo stop "$SERVICO"

echo "==> restaurando $ARQUIVO"
compose_alvo run --rm --no-deps -T -v "$ARQUIVO:/restaurar.tar.gz:ro" --entrypoint sh "$SERVICO" -euc "modo=$MODO
"'
    cd /dados
    anterior="anterior-$(date +%Y%m%d-%H%M%S)"
    mkdir "$anterior"
    itens="memoria.db memoria.db-wal memoria.db-shm memoria"
    if [ "$modo" = pg ]; then itens=memoria; fi
    for item in $itens; do
        if [ -e "$item" ]; then mv "$item" "$anterior/"; fi
    done
    tar --no-same-owner -xzf /restaurar.tar.gz
    echo "anterior guardado em /dados/$anterior"
'

if [[ -n $EVOLUTION ]]; then
    echo "==> restaurando a Evolution de $EVOLUTION"
    compose stop evolution
    gunzip -c "$EVOLUTION" | compose exec -T postgres psql -q -U evolution -d evolution
    compose start evolution
fi

CONTAR=$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/contar.sh
if [[ $MODO == pg ]]; then
    # Só a memoria/ voltou: sobe como estava e conta pelo PostgreSQL
    if ((ATENDIMENTO)) && [[ ! -f $PASTA/.atendimento ]]; then
        echo "o atendimento segue desligado: rode atendimento.sh ligar quando quiser"
    else
        echo "==> subindo"
        compose_alvo up -d --no-deps "$SERVICO"
        sleep 3
    fi
    echo "Contagem no banco:"
    "$CONTAR" "$SERVICO"
elif ((ATENDIMENTO)); then
    # Só sobe de volta se estava ligado (marcador): depois do `desligar`, quem o religa é o `atendimento.sh ligar`
    if [[ -f $PASTA/.atendimento ]]; then
        echo "==> subindo"
        compose_alvo up -d --no-deps "$SERVICO"
        sleep 3
    else
        echo "o atendimento segue desligado: rode atendimento.sh ligar quando quiser"
    fi
    echo "Contagem no banco restaurado:"
    compose_alvo run --rm --no-deps -T --entrypoint sh "$SERVICO" -s -- /dados/memoria.db < "$CONTAR"
else
    echo "==> subindo"
    compose up -d assistente-java
    sleep 3
    echo "Contagem no banco restaurado:"
    compose exec -T assistente-java sh -s -- /dados/memoria.db < "$CONTAR"
fi
