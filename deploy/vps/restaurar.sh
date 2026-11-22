#!/usr/bin/env bash
# Restaura um backup do PESSOAL no Assistente em Java (spec 18d, D15) e, opcionalmente, o da Evolution:
#   ./restaurar.sh /var/backups/assistente/assistente-AAAAMMDD-HHMMSS.tar.gz [evolution-AAAAMMDD-HHMMSS.sql.gz]
# O que estava em /dados vai para /dados/anterior-<data>/: nada é apagado. Com a pilha do Java de pé (depois da troca).
set -euo pipefail

source "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/comum.sh"
ARQUIVO=$(realpath "${1:?uso: restaurar.sh <assistente-....tar.gz> [evolution-....sql.gz]}")
EVOLUTION=${2:+$(realpath "$2")}
cd "$PASTA"

# Sem pipe: com pipefail, o grep -q sai cedo e o SIGPIPE no tar faria a checagem falhar
grep -qx './memoria.db' <(tar -tzf "$ARQUIVO") || { echo "$ARQUIVO não tem ./memoria.db"; exit 1; }

echo "==> parando o assistente-java"
compose stop assistente-java

echo "==> restaurando $ARQUIVO"
compose run --rm --no-deps -T -v "$ARQUIVO:/restaurar.tar.gz:ro" --entrypoint sh assistente-java -euc '
    cd /dados
    anterior="anterior-$(date +%Y%m%d-%H%M%S)"
    mkdir "$anterior"
    for item in memoria.db memoria.db-wal memoria.db-shm memoria; do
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

echo "==> subindo"
compose up -d assistente-java
sleep 3
echo "Contagem no banco restaurado:"
compose exec -T assistente-java sh -s -- /dados/memoria.db < "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/contar.sh"
