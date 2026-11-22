#!/usr/bin/env bash
# Restaura um backup do PESSOAL ou do ATENDIMENTO no Assistente em Java (specs 18d, D15, e 19a, D9) e, opcionalmente, o da Evolution:
#   ./restaurar.sh /var/backups/assistente/assistente-AAAAMMDD-HHMMSS.tar.gz [evolution-AAAAMMDD-HHMMSS.sql.gz]
#   AGE_IDENTIDADE=<chave privada do age> ./restaurar.sh /var/backups/assistente/atendimento-AAAAMMDD-HHMMSS.tar.gz.age \
#       [evolution-AAAAMMDD-HHMMSS.sql.gz.age]
# O nome do arquivo escolhe o serviço: assistente-*.tar.gz é o PESSOAL (assistente-java) e atendimento-*.tar.gz.age (também o
# atendimento-pre-ligar-*) é o ATENDIMENTO (assistente-java-atendimento, volume assistente_dados_atendimento). Os .age exigem a
# identidade (a chave privada vem para a VPS só durante a restauração e sai com `shred -u`): nada aberto vai para o disco.
# O que estava em /dados vai para /dados/anterior-<data>/: nada é apagado. Com a pilha do Java de pé (depois da troca).
set -euo pipefail

source "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/comum.sh"
ARQUIVO=$(realpath "${1:?uso: restaurar.sh <assistente-....tar.gz | atendimento-....tar.gz.age> [evolution-....sql.gz[.age]]}")
EVOLUTION=${2:+$(realpath "$2")}
cd "$PASTA"

NOME=$(basename "$ARQUIVO")
SERVICO=assistente-java
VOLUME=assistente_dados
ATENDIMENTO=0
if [[ $NOME == atendimento-*.tar.gz.age ]]; then
    ATENDIMENTO=1
    SERVICO=assistente-java-atendimento
    VOLUME=assistente_dados_atendimento
elif [[ $NOME == *.age ]]; then
    echo "RECUSADO: $NOME: só aceito atendimento-*.tar.gz.age cifrado (o do PESSOAL é assistente-*.tar.gz)."
    exit 1
fi

cifrado() { [[ $1 == *.age ]]; }
if cifrado "$ARQUIVO" || { [[ -n $EVOLUTION ]] && cifrado "$EVOLUTION"; }; then
    if [[ -z ${AGE_IDENTIDADE:-} || ! -f ${AGE_IDENTIDADE:-} ]]; then
        echo "RECUSADO: o backup está cifrado: informe AGE_IDENTIDADE com o arquivo da chave privada do age (nada foi tocado)."
        exit 1
    fi
    age --version >/dev/null 2>&1 || { echo "RECUSADO: o age não está instalado (nada foi tocado)."; exit 1; }
fi

# Sem pipe: com pipefail, o grep -q sai cedo e o SIGPIPE no tar faria a checagem falhar
if cifrado "$ARQUIVO"; then
    grep -qx './memoria.db' <(age -d -i "$AGE_IDENTIDADE" "$ARQUIVO" | tar -tz) || { echo "$ARQUIVO não tem ./memoria.db"; exit 1; }
else
    grep -qx './memoria.db' <(tar -tzf "$ARQUIVO") || { echo "$ARQUIVO não tem ./memoria.db"; exit 1; }
fi

# Só com a pilha do Java dona dos volumes: com o Python de pé, o Java não pode ser o alvo (e vice-versa)
while IFS= read -r projeto; do
    if [[ $projeto != assistente-java ]]; then
        echo "RECUSADO: o volume $VOLUME está em uso por container rodando do projeto '${projeto:-sem projeto}', não do assistente-java."
        echo "Se a pilha ativa é a do Python (a volta falhou), restaure por ela: /opt/assistente/deploy/restaurar.sh. Veja o README.md."
        exit 1
    fi
done < <(docker ps -q --filter volume="$VOLUME" --format '{{.Label "com.docker.compose.project"}}')

# O profile do atendimento vale sempre que o alvo é ele (o serviço fica parado e removido depois do `desligar`)
compose_alvo() {
    if ((ATENDIMENTO)); then compose --profile atendimento-java "$@"; else compose "$@"; fi
}

echo "==> parando o $SERVICO"
compose_alvo stop "$SERVICO"

echo "==> restaurando $ARQUIVO"
SCRIPT_RESTAURAR='
    cd /dados
    anterior="anterior-$(date +%Y%m%d-%H%M%S)"
    mkdir "$anterior"
    for item in memoria.db memoria.db-wal memoria.db-shm memoria; do
        if [ -e "$item" ]; then mv "$item" "$anterior/"; fi
    done
    tar --no-same-owner -xzf /restaurar.tar.gz
    echo "anterior guardado em /dados/$anterior"
'
if cifrado "$ARQUIVO"; then
    # O tar vem pelo stdin: o conteúdo aberto nunca toca o disco da VPS
    age -d -i "$AGE_IDENTIDADE" "$ARQUIVO" \
        | compose_alvo run --rm --no-deps -T --entrypoint sh "$SERVICO" -euc "${SCRIPT_RESTAURAR//\/restaurar.tar.gz/-}"
else
    compose_alvo run --rm --no-deps -T -v "$ARQUIVO:/restaurar.tar.gz:ro" --entrypoint sh "$SERVICO" -euc "$SCRIPT_RESTAURAR"
fi

if [[ -n $EVOLUTION ]]; then
    echo "==> restaurando a Evolution de $EVOLUTION"
    compose stop evolution
    if cifrado "$EVOLUTION"; then
        age -d -i "$AGE_IDENTIDADE" "$EVOLUTION" | gunzip | compose exec -T postgres psql -q -U evolution -d evolution
    else
        gunzip -c "$EVOLUTION" | compose exec -T postgres psql -q -U evolution -d evolution
    fi
    compose start evolution
fi

CONTAR=$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/contar.sh
if ((ATENDIMENTO)); then
    # Só sobe de volta se o atendimento estava ligado (marcador): depois do `desligar`, quem o religa é o `atendimento.sh ligar`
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
