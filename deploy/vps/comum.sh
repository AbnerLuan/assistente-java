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
# Os globais vão ANTES do subcomando: o compose v5 recusa --project-directory depois dele
# Com o marcador .atendimento (spec 19a, D9) acrescenta o profile do atendimento; sem ele, o comando é o de sempre
compose() {
    local perfil=()
    [[ -f $PASTA/.atendimento ]] && perfil=(--profile atendimento-java)
    docker compose --project-directory "$PASTA" --file "$PASTA/deploy/vps/docker-compose.yml" ${perfil[@]+"${perfil[@]}"} "$@"
}

# O marcador só é criado pelo trocar.sh ida
trocado() {
    [[ -f $PASTA/.trocado ]]
}

# O estado do atendimento (spec 19a): desligado (sem o marcador), ligado ou aberto. O marcador é `<estado> <data> <sha>`, criado,
# trocado e removido só pelo atendimento.sh (e removido pela volta do trocar.sh). Conteúdo inválido vale ligado
atendimento_estado() {
    local palavra=""
    [[ -f $PASTA/.atendimento ]] || { echo desligado; return 0; }
    read -r palavra _ < "$PASTA/.atendimento" || true
    case $palavra in
        ligado | aberto) echo "$palavra" ;;
        *) echo ligado ;;
    esac
}

# Os serviços do Java que o deploy sobe, esperam e (se preciso) revertem juntos: a imagem é uma só
servicos_java() {
    if [[ $(atendimento_estado) == desligado ]]; then
        echo transcritor assistente-java
    else
        echo transcritor assistente-java assistente-java-atendimento
    fi
}

# O estado em uso do Caddy (D4), em deploy/vps/caddy/estado/ (a pasta que o caddy já monta; ignorada pelo git, que o reset não apaga).
# O Caddyfile o importa por glob, então a falta dele não derruba o Caddy; mesmo assim roda antes de qualquer up para o domínio
# ficar no 503 e não vazio. Cria o fechado (503); nunca mexe num arquivo que já existe
garantir_estado_do_caddy() {
    local pasta=$PASTA/deploy/vps/caddy/estado tmp
    [[ -f $pasta/atendimento.caddy ]] && return 0
    mkdir -p "$pasta" || return 1
    tmp=$(mktemp "$pasta/.atendimento.XXXXXX") || return 1
    install -m 644 "$PASTA/deploy/vps/caddy/atendimento-fechado.caddy" "$tmp" && mv "$tmp" "$pasta/atendimento.caddy" \
        || { rm -f "$tmp"; return 1; }
}

# A volta total para o Python: se o estado do Caddy existe e não é o fechado, repõe o fechado (cópia + mv, sem reload: a pilha do
# Java está parada). Sem isso a próxima ida exporia 502 no domínio do atendimento
fechar_estado_do_caddy() {
    local pasta=$PASTA/deploy/vps/caddy/estado fechado tmp
    fechado=$PASTA/deploy/vps/caddy/atendimento-fechado.caddy
    [[ -f $pasta/atendimento.caddy ]] || return 0
    cmp -s "$fechado" "$pasta/atendimento.caddy" && return 0
    tmp=$(mktemp "$pasta/.atendimento.XXXXXX") || return 1
    install -m 644 "$fechado" "$tmp" && mv "$tmp" "$pasta/atendimento.caddy" || { rm -f "$tmp"; return 1; }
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
