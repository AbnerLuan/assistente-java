#!/usr/bin/env bash
# Restaura um backup do PESSOAL ou do ATENDIMENTO (atendimento-*.tar.gz.age, spec 19a) no Assistente em Java (spec 18d, D15) e, opcionalmente, o da Evolution:
#   [AGE_IDENTIDADE=/caminho/chave-age.txt] ./restaurar.sh /var/backups/assistente/assistente-AAAAMMDD-HHMMSS.tar.gz [evolution-AAAAMMDD-HHMMSS.sql.gz[.age]]
# O .age é decifrado com a chave privada de AGE_IDENTIDADE (que não mora na VPS), num diretório temporário só do dono.
# O que estava em /dados vai para /dados/anterior-<data>/: nada é apagado. Com a pilha do Java de pé (depois da troca).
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

# Sem pipe: com pipefail, o grep -q sai cedo e o SIGPIPE no tar faria a checagem falhar
grep -qx './memoria.db' <(tar -tzf "$ARQUIVO") || { echo "$ARQUIVO não tem ./memoria.db"; exit 1; }

# Só com a pilha do Java dona dos volumes: com o Python de pé, o Java não pode ser o alvo (e vice-versa)
while IFS= read -r projeto; do
    if [[ $projeto != assistente-java ]]; then
        echo "RECUSADO: o volume $VOLUME está em uso por container rodando do projeto '${projeto:-sem projeto}', não do assistente-java."
        echo "Se a pilha ativa é a do Python (a volta falhou), restaure por ela: /opt/assistente/deploy/restaurar.sh. Veja o README.md."
        exit 1
    fi
done < <(docker ps -q --filter volume="$VOLUME" --format '{{.Label "com.docker.compose.project"}}')

# O profile do atendimento vale sempre que o alvo é ele (o serviço fica removido depois do `desligar`)
compose_alvo() {
    if ((ATENDIMENTO)); then compose --profile atendimento-java "$@"; else compose "$@"; fi
}

echo "==> parando o $SERVICO"
compose_alvo stop "$SERVICO"

echo "==> restaurando $ARQUIVO"
compose_alvo run --rm --no-deps -T -v "$ARQUIVO:/restaurar.tar.gz:ro" --entrypoint sh "$SERVICO" -euc '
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

CONTAR=$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/contar.sh
if ((ATENDIMENTO)); then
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
