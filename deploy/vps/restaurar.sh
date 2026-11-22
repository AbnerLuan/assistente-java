#!/usr/bin/env bash
# Restaura um backup do PESSOAL no Assistente em Java (spec 18d, D15) e, opcionalmente, o da Evolution:
#   [AGE_IDENTIDADE=/caminho/chave-age.txt] ./restaurar.sh /var/backups/assistente/assistente-AAAAMMDD-HHMMSS.tar.gz [evolution-AAAAMMDD-HHMMSS.sql.gz[.age]]
# O .age é decifrado com a chave privada de AGE_IDENTIDADE (que não mora na VPS), num diretório temporário só do dono.
# O que estava em /dados vai para /dados/anterior-<data>/: nada é apagado. Com a pilha do Java de pé (depois da troca).
set -euo pipefail

source "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/comum.sh"
ARQUIVO=$(realpath "${1:?uso: restaurar.sh <assistente-....tar.gz> [evolution-....sql.gz[.age]]}")
EVOLUTION=${2:+$(realpath "$2")}
cd "$PASTA"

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

# Sem pipe: com pipefail, o grep -q sai cedo e o SIGPIPE no tar faria a checagem falhar
grep -qx './memoria.db' <(tar -tzf "$ARQUIVO") || { echo "$ARQUIVO não tem ./memoria.db"; exit 1; }

# Só com a pilha do Java dona dos volumes: com o Python de pé, o Java não pode ser o alvo (e vice-versa)
while IFS= read -r projeto; do
    if [[ $projeto != assistente-java ]]; then
        echo "RECUSADO: o volume assistente_dados está em uso por container rodando do projeto '${projeto:-sem projeto}', não do assistente-java."
        echo "Se a pilha ativa é a do Python (a volta falhou), restaure por ela: /opt/assistente/deploy/restaurar.sh. Veja o README.md."
        exit 1
    fi
done < <(docker ps -q --filter volume=assistente_dados --format '{{.Label "com.docker.compose.project"}}')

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
