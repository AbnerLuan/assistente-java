#!/usr/bin/env bash
# Funções comuns dos scripts da VPS do Java (spec 18c, D10): trava, estado, saúde e tags. Só é lido (source) por
# quem o chama; nunca lê nem imprime o .env.

# Arquivo de trava do deploy: dois deploys nunca se cruzam
ARQUIVO_DA_TRAVA=/tmp/assistente-deploy.lock

IMG_JAVA_GHCR=ghcr.io/abnerluan/assistente-java
IMG_TRANSCRITOR_GHCR=ghcr.io/abnerluan/assistente-java-transcritor
IMG_JAVA_LOCAL=assistente-java
IMG_TRANSCRITOR_LOCAL=assistente-transcritor
# Só das imagens anteriores à F1c (SQLite, label br.com.confirmia.schema); a imagem nova leva br.com.confirmia.banco=pg1 (spec F1c, D8)
SCHEMA_ESPERADO=17
BANCO_ESPERADO=pg1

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

# O estado do atendimento (spec 19a): desligado (sem o marcador), ligado ou aberto. O marcador é `<estado> <data> <sha>`, criado,
# trocado e removido só pelo atendimento.sh. Conteúdo inválido vale ligado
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

# Pega a trava ou sai: outro deploy está em andamento
pegar_trava() {
    exec 9>/tmp/assistente-deploy.lock
    flock -w 600 9 || { echo "outro deploy em andamento"; return 1; }
}

# O ID do contêiner do serviço. Enquanto um `compose run` está de pé (o pré-voo do deploy), o `compose ps -q` pode listar também o contêiner de run (rótulo
# com.docker.compose.oneoff=True): o do serviço de verdade é o primeiro que não é de run. Com um ID só (o normal), devolve ele mesmo, sem consulta a mais
cid_do_servico() {
    local ids id
    ids=$(compose ps -q "$1" 2>/dev/null || true)
    if [[ $ids != *$'\n'* ]]; then
        printf '%s' "$ids"
        return 0
    fi
    while read -r id; do
        [[ -n $id ]] || continue
        [[ $(docker inspect -f '{{index .Config.Labels "com.docker.compose.oneoff"}}' "$id" 2>/dev/null) == True ]] && continue
        printf '%s' "$id"
        return 0
    done <<<"$ids"
}

saude() {
    docker inspect -f '{{.State.Health.Status}}' "$(cid_do_servico "$1")" 2>/dev/null || true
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

# --- O banco das instalações (spec F1c, D8 e D9) ---------------------------------------------------------------------------------
# O marcador /opt/assistente-java/.banco-pg tem uma linha por instalação já no PostgreSQL: `<instalação> <data> <sha> <cópia do SQLite>`.
# Sem a linha, a instalação ainda é do SQLite (que o atualizar-java.sh migra na primeira imagem pg1). Só o atualizar-java.sh e o
# voltar-para-sqlite.sh o mexem.
ARQUIVO_DO_BANCO_PG=$PASTA/.banco-pg

banco_pg_tem() {
    [[ -f $ARQUIVO_DO_BANCO_PG ]] && grep -q "^$1 " "$ARQUIVO_DO_BANCO_PG"
}

banco_pg_marcar() {
    printf '%s %s %s %s\n' "$1" "$(date +%Y-%m-%dT%H:%M:%S)" "$2" "$3" >> "$ARQUIVO_DO_BANCO_PG"
}

# O serviço do compose de cada instalação
servico_da_instalacao() {
    case $1 in
        pessoal) echo assistente-java ;;
        atendimento) echo assistente-java-atendimento ;;
        *) return 1 ;;
    esac
}

# Valor de uma variável do .env, sem CR e sem as aspas que cercam o valor inteiro. Nunca vai para a saída nem para um argumento
valor_do_env() {
    local v
    v=$({ grep -E "^$1=" "$PASTA/.env" | tail -1 | cut -d= -f2- | tr -d '\r'; } 2>/dev/null || true)
    if [[ ${#v} -ge 2 && ( ( $v == \"*\" ) || ( $v == \'*\' ) ) ]]; then v=${v:1:${#v}-2}; fi
    printf '%s' "$v"
}

# A maior versão do Flyway que a imagem traz (label br.com.confirmia.flyway, spec F2a); sem o label (imagens da F1c), 3
FLYWAY_SEM_ROTULO=3
rotulo_do_flyway() {
    local v
    v=$(docker image inspect -f '{{index .Config.Labels "br.com.confirmia.flyway"}}' "$1" 2>/dev/null) || v=
    if [[ -z $v ]]; then
        echo "$FLYWAY_SEM_ROTULO"
    elif [[ $v =~ ^[0-9]+$ ]]; then
        echo $((10#$v))
    else
        # Nunca entra em aritmética do bash: um label ilegível vale como "sem label" e fica no log
        echo "AVISO: o label br.com.confirmia.flyway de $1 não é um número; tratado como $FLYWAY_SEM_ROTULO (sem label)" >&2
        echo "$FLYWAY_SEM_ROTULO"
    fi
}

# A versão do schema aplicada no banco da instalação (max(version) com sucesso em flyway_schema_history), lida como superusuário; vazio se falhar
versao_flyway_do_banco() {
    compose exec -T postgres psql -q -At -v ON_ERROR_STOP=1 -U "${PG_SUPERUSUARIO:-evolution}" -d "assistente_$1"         -c "SELECT coalesce(max(version::int), 0) FROM flyway_schema_history WHERE success" 2>/dev/null | tr -d '[:space:]'
}

# O rótulo br.com.confirmia.banco de uma imagem ("" se não tem)
rotulo_do_banco() {
    docker image inspect -f '{{index .Config.Labels "br.com.confirmia.banco"}}' "$1" 2>/dev/null || true
}

# --- A camada da equipe e a ADMIN_PASSWORD (spec F4, F4a, D8; spec X) ---------------------------------------------------------------------
# A migração V10 cria o dono da equipe no banco a partir da ADMIN_PASSWORD; a imagem anterior (rótulo do Flyway abaixo de 10) ainda confere a senha
# do .env e não sobe sem ela. Voltar para ela com o banco já na V10 sem a ADMIN_PASSWORD no .env do perfil deixaria o dono trancado fora.
# Spec X (decisão do dono, 2026-11-28): a imagem atual não lê mais a ADMIN_PASSWORD e ela sai do .env; a recusa abaixo continua de pé, e o rollback para antes da V10 só
# é possível repondo a variável (aceito)
FLYWAY_DA_EQUIPE=10

# O .env do perfil: o do PESSOAL é o .env; o do ATENDIMENTO, o .env.atendimento
env_da_instalacao() {
    case $1 in
        pessoal) echo "$PASTA/.env" ;;
        atendimento) echo "$PASTA/.env.atendimento" ;;
        *) return 1 ;;
    esac
}

# A instalação tem ADMIN_PASSWORD definida e não vazia no .env do perfil? Nunca imprime o valor
tem_admin_password() {
    local arquivo v
    arquivo=$(env_da_instalacao "$1") || return 1
    [[ -f $arquivo ]] || return 1
    v=$({ grep -E '^ADMIN_PASSWORD=' "$arquivo" | tail -1 | cut -d= -f2- | tr -d '\r'; } 2>/dev/null || true)
    # como o docker compose le o env_file: aspas no comeco levam o valor ate a aspa que fecha (o comentario depois dela e ignorado); sem aspas, o valor vai ate " #"
    local bruto=$v
    v=${v#"${v%%[![:space:]]*}"}
    [[ $bruto != [[:space:]]* || $v != "#"* ]] || v=
    if [[ $v == \"* ]]; then v=${v#\"}; v=${v%%\"*}
    elif [[ $v == \'* ]]; then v=${v#\'}; v=${v%%\'*}
    else v=${v%%[[:space:]]#*}; fi
    [[ -n ${v//[[:space:]]/} ]]
}

# $1 = instalação, $2 = rótulo do Flyway da imagem que vai subir, $3 = versão do Flyway aplicada no banco dela. Falha (1) alto se a imagem é anterior à
# camada da equipe, o banco já a tem e o .env do perfil não tem ADMIN_PASSWORD
recusar_volta_sem_admin_password() {
    local inst=$1 rotulo=$2 aplicada=$3
    [[ $rotulo =~ ^[0-9]+$ && $aplicada =~ ^[0-9]+$ ]] || return 0
    ((10#$aplicada >= FLYWAY_DA_EQUIPE && 10#$rotulo < FLYWAY_DA_EQUIPE)) || return 0
    tem_admin_password "$inst" && return 0
    echo "ERRO: a imagem que vai subir é anterior à camada da equipe (Flyway $rotulo) e o banco de $inst já está na versão $aplicada: ela confere a senha do dono pela ADMIN_PASSWORD do $(env_da_instalacao "$inst"), que não está lá. Sem ela a anterior não sobe e o dono ficaria fora. Ponha a ADMIN_PASSWORD de volta no .env (a senha do dono de antes da F4; se ele já a trocou pelo painel, a antiga volta a valer) e rode de novo. Desde a spec X a imagem atual não lê mais a variável e ela sai do .env: voltar abaixo da V10 só é possível se alguém a repuser (runbook: deploy/vps/README.md, \"A camada da equipe\")"
    return 1
}
