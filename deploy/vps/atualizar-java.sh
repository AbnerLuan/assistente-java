#!/usr/bin/env bash
# Deploy do Assistente em Java (spec 18c, D10): baixa do GHCR exatamente a imagem testada pelo CI e, depois da troca,
# sobe o Java com conferência de saúde e rollback. Antes da troca (sem /opt/assistente-java/.trocado) só baixa e
# retagueia: o PESSOAL segue no Python. Com o atendimento ligado (/opt/assistente-java/.atendimento, spec 19a) sobe, espera e
# reverte também o assistente-java-atendimento, junto.
# O CI chama por SSH (a chave dele só pode rodar isto): ssh ... "deploy <sha>", que chega em SSH_ORIGINAL_COMMAND.
# À mão: ./atualizar-java.sh <sha>. Nunca toca em /opt/assistente, nem em evolution, postgres, redis ou caddy.
set -euo pipefail
export LC_ALL=C

# Lido inteiro agora: o git reset troca os arquivos da pasta no meio da execução
source "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/comum.sh"

recusar() {
    echo "ERRO: $*"
    return 1
}

# O SHA vem do SSH_ORIGINAL_COMMAND (que manda sobre o argumento) ou, a mão, do $1
sha_pedido() {
    local sha
    if [[ -n ${SSH_ORIGINAL_COMMAND+x} ]]; then
        [[ ${#SSH_ORIGINAL_COMMAND} -eq 47 && $SSH_ORIGINAL_COMMAND =~ ^deploy\ ([0-9a-f]{40})$ ]] \
            || { echo "ERRO: comando inválido; use: deploy <sha de 40 hexadecimais>" >&2; return 1; }
        printf '%s' "${BASH_REMATCH[1]}"
        return 0
    fi
    sha=${1-}
    [[ ${#sha} -eq 40 && $sha =~ ^[0-9a-f]{40}$ ]] \
        || { echo "ERRO: uso: atualizar-java.sh <sha de 40 hexadecimais>" >&2; return 1; }
    printf '%s' "$sha"
}

# Tudo dentro de uma função: o git reset troca este arquivo no meio da execução, e o bash lê scripts aos pedaços
principal() {
    local sha
    sha=$(sha_pedido "$@") || return 1
    cd "$PASTA"
    pegar_trava || return 1

    echo "==> git ($sha)"
    git fetch --quiet origin main
    git merge-base --is-ancestor "$sha" origin/main || { recusar "o commit $sha não está na origin/main"; return 1; }
    git reset --hard "$sha"

    echo "==> imagens"
    # Um pull que falha não muda nenhuma tag: as duas são baixadas antes de qualquer retag
    docker pull "$IMG_JAVA_GHCR:$sha" || { recusar "pull de $IMG_JAVA_GHCR:$sha falhou"; return 1; }
    docker pull "$IMG_TRANSCRITOR_GHCR:$sha" || { recusar "pull de $IMG_TRANSCRITOR_GHCR:$sha falhou"; return 1; }

    local schema
    schema=$(docker image inspect -f '{{index .Config.Labels "br.com.confirmia.schema"}}' "$IMG_JAVA_GHCR:$sha") || schema=
    [[ $schema == "$SCHEMA_ESPERADO" ]] \
        || { recusar "a imagem tem schema '${schema:-ausente}', esperado $SCHEMA_ESPERADO: nada foi trocado"; return 1; }

    if ! compose config -q; then
        if trocado; then
            recusar "o docker compose config do Java falhou"
            return 1
        fi
        echo "AVISO: o docker compose config falhou (o .env do Java ainda não existe?): confira antes da troca"
    fi

    # A imagem de agora vira a de rollback; só então o <sha> vira a atual
    local nome
    for nome in "$IMG_JAVA_LOCAL" "$IMG_TRANSCRITOR_LOCAL"; do
        if docker image inspect "$nome:atual" >/dev/null 2>&1; then
            docker image tag "$nome:atual" "$nome:anterior"
        fi
    done
    docker image tag "$IMG_JAVA_GHCR:$sha" "$IMG_JAVA_LOCAL:atual"
    docker image tag "$IMG_TRANSCRITOR_GHCR:$sha" "$IMG_TRANSCRITOR_LOCAL:atual"

    if ! trocado; then
        echo "ESTADO=preparado"
        echo "imagens prontas; o PESSOAL segue no Python"
        return 0
    fi

    echo "==> up"
    # Com o atendimento ligado (marcador .atendimento) ele sobe, espera e volta junto: a imagem é uma só (spec 19a, D9)
    local servicos
    read -ra servicos <<<"$(servicos_java)"
    garantir_estado_do_caddy || { recusar "não consegui garantir o estado do Caddy (deploy/vps/caddy/estado/)"; return 1; }
    if compose up -d --no-deps "${servicos[@]}" && esperar_saude "${servicos[@]}"; then
        docker image prune -f >/dev/null
        echo "ESTADO=trocado"
        return 0
    fi

    echo "Últimos logs:"
    compose logs --tail 80 "${servicos[@]}" || true
    if ! docker image inspect "$IMG_JAVA_LOCAL:anterior" >/dev/null 2>&1 \
        || ! docker image inspect "$IMG_TRANSCRITOR_LOCAL:anterior" >/dev/null 2>&1; then
        echo "Sem :anterior para voltar (primeiro deploy?): corrija e rode de novo; veja o runbook (deploy/vps/README.md)"
        return 1
    fi
    echo "==> rollback para :anterior"
    docker image tag "$IMG_JAVA_LOCAL:anterior" "$IMG_JAVA_LOCAL:atual"
    docker image tag "$IMG_TRANSCRITOR_LOCAL:anterior" "$IMG_TRANSCRITOR_LOCAL:atual"
    if compose up -d --no-deps --force-recreate "${servicos[@]}" && esperar_saude "${servicos[@]}"; then
        echo "Rollback ok: a versão anterior está no ar. O deploy falhou."
    else
        echo "A versão anterior também não subiu: siga o runbook (deploy/vps/README.md)"
        compose logs --tail 40 "${servicos[@]}" || true
    fi
    return 1
}

# "exit" na mesma linha: depois da função o bash não volta a ler o arquivo, que o git reset trocou
principal "$@"; exit
