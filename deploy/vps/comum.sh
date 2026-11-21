#!/usr/bin/env bash
# Funções comuns dos scripts da VPS do Java (spec 18c, D10): trava, estado, saúde e tags. Só é lido (source) por
# quem o chama; nunca lê nem imprime o .env.

# Mesmo arquivo de trava do deploy do Python: dois deploys nunca se cruzam, antes ou depois da troca
ARQUIVO_DA_TRAVA=/tmp/assistente-deploy.lock

IMG_JAVA_GHCR=ghcr.io/abnerluan/assistente-java
IMG_TRANSCRITOR_GHCR=ghcr.io/abnerluan/assistente-java-transcritor
IMG_JAVA_LOCAL=assistente-java
IMG_TRANSCRITOR_LOCAL=assistente-transcritor
SCHEMA_ESPERADO=17

PASTA=${ASSISTENTE_JAVA_PASTA:-/opt/assistente-java}
# 45 x 4 s = 3 min para cada serviço ficar healthy
TENTATIVAS=${DEPLOY_TENTATIVAS:-45}
INTERVALO=${DEPLOY_INTERVALO:-4}

# O compose da pilha do Java, sempre com a raiz do projeto (o .env e os caminhos relativos resolvem nela).
# Os globais vão depois do subcomando e com --file por extenso: no "logs", o -f é o --follow
compose() {
    local subcomando=$1
    shift
    docker compose "$subcomando" "$@" --project-directory "$PASTA" --file "$PASTA/deploy/vps/docker-compose.yml"
}

# O marcador só é criado pelo trocar.sh ida
trocado() {
    [[ -f $PASTA/.trocado ]]
}

# Pega a trava ou sai: outro deploy (do Java ou do Python) está em andamento
pegar_trava() {
    exec 9>/tmp/assistente-deploy.lock
    flock -w 600 9 || { echo "outro deploy em andamento"; return 1; }
}

saude() {
    docker inspect -f '{{.State.Health.Status}}' "$(compose ps -q "$1" 2>/dev/null)" 2>/dev/null || true
}

# Espera todos os serviços pedidos ficarem healthy, dentro do mesmo prazo
esperar_saude() {
    local servico estado faltam
    for _ in $(seq 1 "$TENTATIVAS"); do
        faltam=()
        for servico in "$@"; do
            estado=$(saude "$servico")
            [[ $estado == healthy ]] || faltam+=("$servico: ${estado:-parado}")
        done
        ((${#faltam[@]} == 0)) && return 0
        sleep "$INTERVALO"
    done
    printf 'não ficou saudável a tempo: %s\n' "${faltam[@]}"
    return 1
}

# Retagueia origem -> destino das duas imagens locais (nomes sem o registro)
retaguear() {
    docker tag "$1" "$2"
}
