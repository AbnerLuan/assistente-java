#!/usr/bin/env bash
# Troca do PESSOAL entre o Python e o Java (spec 18d, D13 e D14). Só o dono roda, na VPS, como o usuário deploy:
#   trocar.sh ida     desliga a pilha do Python e sobe a do Java nos mesmos volumes (e volta sozinho se falhar)
#   trocar.sh volta   desliga a do Java e religa a do Python
# Uma pilha por vez nos volumes: dois Postgres no mesmo volume corromperiam o banco da Evolution. Nunca usa
# `down -v`, `volume rm` nem `volume prune`, e nunca imprime o .env.
# Com o atendimento do Java ligado (marcador .atendimento, spec 19a) a volta leva os dois perfis e a ida recusa.
# Saída: 0 ok; 1 recusa ou falha (a ida desfeita diz "troca desfeita"); 2 o Python não subiu na volta.
set -uo pipefail
export LC_ALL=C

source "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/comum.sh"

PY=${ASSISTENTE_PASTA:-/opt/assistente}
AK=${AUTHORIZED_KEYS:-$HOME/.ssh/authorized_keys}
DESTINO=${BACKUP_DESTINO:-/var/backups/assistente}
# 60 x 4 s = 4 min para a pilha do Java ficar de pé
TENTATIVAS=${DEPLOY_TENTATIVAS:-60}
MARCA='# trocar.sh'
VOLUMES=(assistente_dados assistente_evolution_data assistente_evolution_store assistente_postgres_data
    assistente_redis_data assistente_modelos assistente_caddy_data assistente_caddy_config)

compose_py() {
    (cd "$PY" && docker compose --project-directory "$PY" "$@")
}

valor() {
    { grep -E "^$1=" "$PASTA/.env" | tail -1 | cut -d= -f2- | tr -d "\"'"; } 2>/dev/null || true
}

# "presente", "ausente" ou "curto" (menos de 32 bytes), sem nunca mostrar o valor
estado_do_segredo() {
    local v minimo=$2
    v=$(valor "$1")
    if [[ -z $v ]]; then echo ausente
    elif ((${#v} < minimo)); then echo curto
    else echo presente
    fi
}

# Pré-condições: só lê. Cada falha diz o motivo; nada é mudado
conferir_precondicoes() {
    local falhas=() v modo estado schema
    trocado && falhas+=("o marcador $PASTA/.trocado existe: a troca já foi feita (use: trocar.sh volta)")
    [[ -f $PASTA/.atendimento ]] && falhas+=("o marcador $PASTA/.atendimento existe: o atendimento do Java está ligado (use: atendimento.sh desligar)")
    for v in assistente-java assistente-transcritor; do
        docker image inspect "$v:atual" >/dev/null 2>&1 || falhas+=("imagem $v:atual ausente (rode o deploy com ESTADO=preparado)")
    done
    if [[ ! -f $PASTA/.env ]]; then
        falhas+=("$PASTA/.env ausente (install -m 600 /opt/assistente/.env $PASTA/.env)")
    else
        modo=$(stat -c %a "$PASTA/.env" 2>/dev/null || echo ?)
        [[ $modo == 600 ]] || falhas+=(".env com modo $modo, esperado 600")
        for v in ADMIN_PASSWORD:1 JWT_SECRET:32 EVOLUTION_KEY:1 WEBHOOK_SECRET:32; do
            estado=$(estado_do_segredo "${v%%:*}" "${v##*:}")
            [[ $estado == presente ]] || falhas+=("${v%%:*}: $estado")
        done
    fi
    [[ -f $PY/deploy/backup.sh ]] || falhas+=("$PY/deploy/backup.sh ausente")
    sudo -n true >/dev/null 2>&1 || falhas+=("sudo -n sem senha indisponível (precisa para o systemctl disable/enable da unit assistente)")
    local projeto
    for v in "${VOLUMES[@]}"; do
        docker volume inspect "$v" >/dev/null 2>&1 || { falhas+=("volume $v ausente"); continue; }
        # Só a pilha do Python (projeto assistente) pode usar os volumes, nem que esteja parada
        while IFS= read -r projeto; do
            [[ $projeto == assistente ]] || falhas+=("volume $v usado por container do projeto '${projeto:-sem projeto}'")
        done < <(docker ps -a --filter "volume=$v" --format '{{.Label "com.docker.compose.project"}}' 2>/dev/null | sort -u)
    done
    if [[ ! -f $AK ]]; then
        falhas+=("authorized_keys ausente em $AK")
    elif ! awk -v alvo='command=\"'"$PY"'/deploy/atualizar.sh\"' 'index($0, alvo) == 1 { n++ } END { exit !n }' "$AK"; then
        falhas+=("authorized_keys: nenhuma linha ativa com o command do Python ($PY/deploy/atualizar.sh)")
    fi
    if ler_crontab; then
        for v in monitorar backup; do
            printf '%s
' "$CRON_ATUAL" | awk -v alvo="$PY/deploy/$v.sh" 'index($0, "#") != 1 && index($0, alvo) { n++ } END { exit !n }'                 || falhas+=("crontab: nenhuma linha ativa do $v.sh do Python ($PY/deploy/$v.sh)")
        done
    else
        falhas+=("crontab: não consegui ler o crontab do deploy (crontab -l deu erro)")
    fi
    docker network inspect proxy >/dev/null 2>&1 || falhas+=("rede proxy ausente (docker network create proxy)")
    compose config -q >/dev/null 2>&1 || falhas+=("docker compose config do Java inválido")
    schema=$(compose_py exec -T assistente python -c 'import sqlite3; c = sqlite3.connect("file:/dados/memoria.db?mode=ro", uri=True); print(c.execute("SELECT max(versao) FROM schema_migracao").fetchone()[0])' 2>/dev/null || true)
    [[ $schema == "$SCHEMA_ESPERADO" ]] || falhas+=("schema do banco do PESSOAL é '${schema:-ilegível}', esperado $SCHEMA_ESPERADO (o container do Python está de pé?)")
    if ((${#falhas[@]})); then
        printf 'RECUSADO: %s\n' "${falhas[@]}"
        return 1
    fi
    echo "pré-condições ok"
}

# Lê o crontab em CRON_ATUAL. "no crontab for" é crontab vazio; qualquer outro erro é falha (nada é instalado)
CRON_ATUAL=""
ler_crontab() {
    local saida
    if saida=$(crontab -l 2>&1); then
        CRON_ATUAL=$saida
    elif [[ $saida == "no crontab for"* ]]; then
        CRON_ATUAL=""
    else
        return 1
    fi
}

# A unit systemd do Python (up -d no boot) religaria a pilha antiga contra os mesmos volumes e portas
unit_do_python() {
    sudo -n systemctl "$1" assistente
}

# Troca o arquivo de forma atômica, no mesmo diretório e com o mesmo modo
substituir_arquivo() {
    local alvo=$1 novo=$2 modo
    modo=$(stat -c %a "$alvo")
    chmod "$modo" "$novo" && mv "$novo" "$alvo"
}

# D14: a chave do CI do Python deixa de poder religar a pilha antiga
chave_do_ci_do_python() {
    local acao=$1 tmp
    [[ -f $AK ]] || return 0
    tmp=$(mktemp "$(dirname "$AK")/.trocar.XXXXXX") || return 1
    if [[ $acao == desligar ]]; then
        ALVO="command=\"$PY/deploy/atualizar.sh\"" awk -v marca="$MARCA " \
            'index($0, ENVIRON["ALVO"]) == 1 { print marca $0; next } { print }' "$AK" > "$tmp"
        # Não pode sobrar linha ativa com esse command
        if awk -v alvo='command=\"'"$PY"'/deploy/atualizar.sh\"' 'index($0, alvo) == 1 { n++ } END { exit n > 0 }' "$tmp"; then :; else
            rm -f "$tmp"
            return 1
        fi
    else
        awk -v marca="$MARCA " 'index($0, marca) == 1 { print substr($0, length(marca) + 1); next } { print }' "$AK" > "$tmp"
    fi || { rm -f "$tmp"; return 1; }
    substituir_arquivo "$AK" "$tmp"
}

# D14/D15: o cron chama o monitorar e o backup do Java em vez dos do Python
cron_do_deploy() {
    local acao=$1 tmp rc
    ler_crontab || return 1
    tmp=$(mktemp) || return 1
    if [[ $acao == desligar ]]; then
        printf '%s
' "$CRON_ATUAL" | awk -v py="$PY" -v java="$PASTA" -v marca="$MARCA" '
            index($0, "#") != 1 && (index($0, py "/deploy/monitorar.sh") || index($0, py "/deploy/backup.sh")) { print marca " " $0; next }
            { print }
            END {
                print "*/5 * * * * " java "/deploy/vps/monitorar.sh >> /var/backups/assistente/monitor.log 2>&1 " marca
                print "30 3 * * * " java "/deploy/vps/backup.sh >> /var/backups/assistente/backup.log 2>&1 " marca
            }' > "$tmp"
        # Não pode sobrar linha ativa do Python
        if awk -v py="$PY" 'index($0, "#") != 1 && index($0, py "/deploy/") { n++ } END { exit !n }' "$tmp"; then
            rm -f "$tmp"
            return 1
        fi
    else
        [[ -n $CRON_ATUAL ]] || { rm -f "$tmp"; return 0; }
        printf '%s
' "$CRON_ATUAL" | awk -v marca="$MARCA" '
            index($0, marca " ") == 1 { print substr($0, length(marca) + 2); next }
            index($0, "#") != 1 && substr($0, length($0) - length(marca)) == " " marca { next }
            { print }' > "$tmp"
    fi
    crontab "$tmp"
    rc=$?
    rm -f "$tmp"
    return $rc
}

# Nenhum container usa os volumes e as portas 80 e 443 estão livres
conferir_livres() {
    local v ids falhou=0 volumes=("${VOLUMES[@]}")
    # Com o atendimento do Java ligado o volume dele também tem de estar livre (spec 19a, D9)
    [[ -f $PASTA/.atendimento ]] && volumes+=(assistente_dados_atendimento)
    for v in "${volumes[@]}"; do
        ids=$(docker ps -q --filter "volume=$v")
        if [[ -n $ids ]]; then
            echo "ERRO: o volume $v ainda é usado por container(s): ${ids//$'\n'/ }"
            falhou=1
        fi
    done
    if ss -ltn 2>/dev/null | grep -qE '[:.](80|443)[[:space:]]'; then
        echo "ERRO: as portas 80 ou 443 ainda estão ocupadas (443/80 em uso)"
        falhou=1
    fi
    return $falhou
}

caddy_rodando() {
    local _
    for _ in 1 2; do
        [[ $(docker inspect -f '{{.State.Running}}' "$(compose ps -q caddy 2>/dev/null)" 2>/dev/null) == true ]] || return 1
        sleep "$INTERVALO"
    done
}

raiz_pelo_caddy() {
    [[ $(compose exec -T caddy wget -qO- http://assistente:8000/ 2>/dev/null || true) == '{"status":"ok"}' ]]
}

whatsapp_aberto() {
    local estado chave instancia
    chave=$(valor AUTHENTICATION_API_KEY)
    instancia=$(valor EVOLUTION_INSTANCE)
    estado=$(curl -s -m 10 "http://127.0.0.1:8080/instance/connectionState/${instancia:-assistente}" -H "apikey: $chave"         | grep -oE '"state":"[^"]*"' | cut -d'"' -f4)
    FALTA="evolution: ${estado:-sem resposta}"
    [[ $estado == open ]]
}

# Prazo único da espera (D13, ~4 min): cada volta de qualquer laço gasta do mesmo orçamento
GASTAS=0
INICIO=$SECONDS
PRAZO_S=${DEPLOY_PRAZO_S:-240}
gastar_tentativa() {
    ((++GASTAS))
    ((GASTAS <= TENTATIVAS && SECONDS - INICIO <= PRAZO_S)) || return 1
    sleep "$INTERVALO"
}

# Todos os serviços do Java healthy
java_saudavel() {
    local servico estado
    for servico in assistente-java evolution postgres redis transcritor; do
        estado=$(saude "$servico")
        [[ ${estado:-} == healthy ]] || { FALTA="$servico: ${estado:-parado}"; return 1; }
    done
}

esperar_ate() {
    local rotulo=$1
    shift
    until "$@"; do
        gastar_tentativa || { echo "prazo esgotado esperando: $rotulo ${FALTA:+($FALTA)}"; return 1; }
    done
}

esperar_pilha_java() {
    INICIO=$SECONDS
    GASTAS=0
    FALTA=""
    esperar_ate "saúde dos serviços" java_saudavel || return 1
    FALTA=""
    esperar_ate "Caddy rodando" caddy_rodando || return 1
    esperar_ate "GET / pelo Caddy" raiz_pelo_caddy || return 1
    esperar_ate "Evolution open" whatsapp_aberto
}

esperar_pilha_python() {
    local servicos=(assistente evolution postgres redis) servico estado faltam _
    grep -qx atendimento <<<"$(compose_py config --services 2>/dev/null)" && servicos+=(atendimento)
    for _ in $(seq 1 "$TENTATIVAS"); do
        faltam=()
        for servico in "${servicos[@]}"; do
            estado=$(docker inspect -f '{{.State.Health.Status}}' "$(compose_py ps -q "$servico" 2>/dev/null)" 2>/dev/null || true)
            [[ $estado == healthy ]] || faltam+=("$servico: ${estado:-parado}")
        done
        ((${#faltam[@]} == 0)) && return 0
        sleep "$INTERVALO"
    done
    printf 'não ficou saudável a tempo: %s\n' "${faltam[@]}"
    return 1
}

volta() {
    echo "==> volta: desligando o Java"
    compose down || { echo "ERRO: o down do Java falhou"; return 1; }
    conferir_livres || { echo "ERRO: a pilha do Java não liberou os volumes e as portas: o Python NÃO foi religado"; return 1; }
    echo "==> desligando o que sobrou da pilha do Python (sem -v), para poder religar do zero"
    compose_py down || { echo "ERRO: o down do Python falhou"; return 1; }
    # O atendimento do Java já está parado (o down acima levou o profile); o Python sobe o dele, no mesmo volume
    rm -f "$PASTA/.atendimento"
    fechar_estado_do_caddy || echo "AVISO: não consegui repor o estado fechado do Caddy (deploy/vps/caddy/estado/): reponha antes da próxima ida"
    echo "==> religando o deploy, o cron e a unit do Python"
    unit_do_python enable || echo "AVISO: não consegui rodar 'sudo -n systemctl enable assistente': religue à mão, ou o Python não sobe no boot"
    chave_do_ci_do_python religar || echo "AVISO: não consegui religar a chave do CI do Python em $AK"
    cron_do_deploy religar || echo "AVISO: não consegui restaurar o crontab do deploy"
    echo "==> subindo o Python"
    if compose_py up -d && esperar_pilha_python; then
        rm -f "$PASTA/.trocado"
        echo "ESTADO=python"
        echo "volta concluída: o PESSOAL está de novo no Python. Recoloque o VPS_HOST no repo do Python e repita a DD8."
        return 0
    fi
    echo "ERRO: o Python não subiu. Veja os logs (docker compose logs) e o 'Rollback com o banco danificado' em deploy/vps/README.md"
    return 2
}

desfazer() {
    local rc
    echo "ERRO: $1"
    echo "==> desfazendo a troca"
    volta
    rc=$?
    ((rc == 0)) && { echo "troca desfeita: o PESSOAL segue no Python"; return 1; }
    echo "troca desfeita pela metade: a volta falhou (código $rc)"
    return "$rc"
}

ida() {
    conferir_precondicoes || return 1

    echo "==> backup do Python"
    ASSISTENTE_PASTA=$PY bash "$PY/deploy/backup.sh" || { echo "ERRO: o backup do Python falhou: nada foi mudado"; return 1; }
    local copia
    copia=$(ls -t "$DESTINO"/assistente-*.tar.gz 2>/dev/null | head -1 || true)
    echo "backup: ${copia:-sem arquivo em $DESTINO}"

    echo "==> desligando o que ainda acionaria o Python"
    unit_do_python disable || { echo "ERRO: 'sudo -n systemctl disable assistente' falhou: nada foi mudado"; return 1; }
    if ! chave_do_ci_do_python desligar || ! cron_do_deploy desligar; then
        chave_do_ci_do_python religar || true
        cron_do_deploy religar || true
        unit_do_python enable || true
        echo "ERRO: não consegui editar o authorized_keys ou o crontab: nada foi mudado"
        return 1
    fi

    echo "==> desligando o Python (sem -v)"
    compose_py down || { desfazer "o down do Python falhou"; return $?; }
    conferir_livres || { desfazer "volumes ou portas ainda ocupados: o Java não foi subido"; return $?; }

    echo "==> subindo o Java"
    garantir_estado_do_caddy || { desfazer "não consegui garantir o estado do Caddy (deploy/vps/caddy/estado/)"; return $?; }
    compose up -d || { desfazer "o up do Java falhou"; return $?; }
    esperar_pilha_java || { compose logs --tail 40 assistente-java 2>/dev/null; desfazer "o Java não ficou de pé"; return $?; }

    printf '%s %s\n' "$(date '+%F %T')" "$(basename "${copia:-sem-backup}")" > "$PASTA/.trocado"
    echo "ESTADO=trocado"
    compose ps
    echo "Troca concluída. Falta a verificação pós-troca e a DD8 (deploy/vps/README.md)."
}

principal() {
    case ${1-} in
        ida) pegar_trava || return 1; ida ;;
        volta) pegar_trava || return 1; volta ;;
        *) echo "uso: trocar.sh ida|volta" >&2; return 1 ;;
    esac
}

principal "$@"; exit
