#!/usr/bin/env bash
# O ATENDIMENTO do Java na VPS (spec 19a, D8). Só o dono roda (ou quem ele autorizar na hora), como o usuário deploy:
#   atendimento.sh ligar [--confirmo-modos]   sobe o assistente-java-atendimento SEM tráfego público (o Caddy segue no 503)
#   atendimento.sh conferir                   só leitura: saúde, GET /, Evolution, contagens, ERROR do log, estado do Caddy
#   atendimento.sh abrir                      exige `ligado` e um conferir verde; troca o Caddy para o proxy (validate + reload)
#   atendimento.sh desligar                   fecha o Caddy (503) e para e remove SÓ o serviço do atendimento; o volume fica
# O estado é o arquivo /opt/assistente-java/.atendimento (`<ligado|aberto> <data> <sha>`): só este script o cria, troca e remove. O estado do Caddy é o deploy/vps/caddy/estado/atendimento.caddy, cópia de atendimento-fechado.caddy ou -aberto.caddy.
# Nunca faz: parar ou recriar a pilha inteira, apagar volume, tocar nos outros serviços ou em arquivos de acesso, nem
# imprimir valor de .env. Mesma trava do deploy (/tmp/assistente-deploy.lock).
# Saída: 0 ok; 1 recusa ou desfeito; 2 o `desligar` não conseguiu parar o container.
set -uo pipefail
export LC_ALL=C

# Lido inteiro agora: o git reset troca os arquivos da pasta no meio da execução
AQUI=$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")
source "$AQUI/comum.sh"

SERVICO=assistente-java-atendimento
VOLUME=assistente_dados_atendimento
IMAGEM=assistente-java:atual
ENV_ATEND=$PASTA/.env.atendimento
DESTINO=${BACKUP_DESTINO:-/var/backups/assistente}
MEMORIA_MIN_MB=${ATENDIMENTO_MEMORIA_MIN_MB:-768}
MEMINFO=${ATENDIMENTO_MEMINFO:-/proc/meminfo}
URL_DO_WEBHOOK=http://atendimento:8000/webhook/evolution/
CADDY_CONFIG=(--config /etc/caddy/deploy/Caddyfile --adapter caddyfile)
PROBLEMAS=()
INSTANCIAS=()
MODOS=()

# O compose com o profile do atendimento, tenha ou não o marcador (o compose() só o acrescenta com ele)
compose_atend() {
    if [[ -f $PASTA/.atendimento ]]; then compose "$@"; else compose --profile atendimento-java "$@"; fi
}

# A saúde do serviço: o profile vale aqui também (antes do marcador, o serviço está num profile desligado)
saude() {
    docker inspect -f '{{.State.Health.Status}}' "$(compose_atend ps -q "$1" 2>/dev/null)" 2>/dev/null || true
}

# Valor de uma variável de um arquivo .env, sem CR e sem aspas. Só para comparar e medir: nunca vai para a saída
valor_de() {
    { grep -E "^$2=" "$1" | tail -1 | cut -d= -f2- | tr -d "\r\"'"; } 2>/dev/null || true
}
valor_env() { valor_de "$PASTA/.env" "$1"; }
valor_atend() { valor_de "$ENV_ATEND" "$1"; }

# "presente", "ausente" ou "curto" (menos de $2 bytes), sem nunca mostrar o valor
estado_do_segredo() {
    local v
    v=$(valor_atend "$1")
    if [[ -z $v ]]; then echo ausente
    elif ((${#v} < $2)); then echo curto
    else echo presente
    fi
}

# Lê o banco do atendimento parado: container descartável, sem rede, volume só leitura, sem tocar no WAL (immutable)
consulta_fria() {
    docker run --rm --network none -v "$VOLUME:/dados:ro" --entrypoint sqlite3 "$IMAGEM" \
        "file:/dados/memoria.db?immutable=1" "$1" | tr -d '\r'
}

# Lê o banco do atendimento no ar, só leitura
consulta_viva() {
    compose_atend exec -T "$SERVICO" sqlite3 -readonly /dados/memoria.db "$1" | tr -d '\r'
}

SQL_INSTANCIAS="SELECT instancia FROM numero WHERE instancia LIKE 'atend-%' AND ativo = 1 ORDER BY id"
SQL_MODOS="SELECT coalesce(c.modo, 'desligado'), count(*) FROM numero n LEFT JOIN atendimento_config c ON c.numero_id = n.id WHERE n.instancia LIKE 'atend-%' AND n.ativo = 1 GROUP BY 1 ORDER BY 1"

# Preenche INSTANCIAS e MODOS (uma linha `modo|n` cada) com o leitor dado (consulta_fria ou consulta_viva)
ler_numeros() {
    local leitor=$1 linha
    INSTANCIAS=()
    MODOS=()
    while IFS= read -r linha; do [[ -n $linha ]] && INSTANCIAS+=("$linha"); done < <("$leitor" "$SQL_INSTANCIAS" 2>/dev/null)
    while IFS= read -r linha; do [[ -n $linha ]] && MODOS+=("$linha"); done < <("$leitor" "$SQL_MODOS" 2>/dev/null)
    return 0
}

imprimir_modos() {
    local linha modo n
    echo "números atend-* por modo (só contagem):"
    if ((${#MODOS[@]} == 0)); then echo "  nenhum número atend-* ativo"; return 0; fi
    for linha in "${MODOS[@]}"; do
        IFS='|' read -r modo n <<<"$linha"
        printf '  %s: %s\n' "$modo" "$n"
    done
}

# Os modos com IA: tudo fora de desligado e sombra
modos_com_ia() {
    local linha modo n lista=()
    for linha in ${MODOS[@]+"${MODOS[@]}"}; do
        IFS='|' read -r modo n <<<"$linha"
        [[ $modo == desligado || $modo == sombra ]] || lista+=("$modo")
    done
    ((${#lista[@]} == 0)) || printf '%s ' "${lista[@]}"
}

memoria_livre_mb() {
    awk '/^MemAvailable:/ { print int($2 / 1024) }' "$MEMINFO" 2>/dev/null
}

# Escreve o marcador de forma atômica: `<estado> <data> <sha>`
gravar_marcador() {
    local tmp
    tmp=$(mktemp "$PASTA/.atendimento.XXXXXX") || return 1
    printf '%s %s %s\n' "$1" "$(date -Iseconds)" "$(git -C "$PASTA" rev-parse HEAD 2>/dev/null || echo desconhecido)" > "$tmp" \
        && chmod 644 "$tmp" && mv "$tmp" "$PASTA/.atendimento" || { rm -f "$tmp"; return 1; }
}

# fechado, aberto, desconhecido ou ausente: o estado em uso do Caddy, comparado com os arquivos versionados
estado_do_caddy() {
    local arq=$PASTA/deploy/vps/caddy/estado/atendimento.caddy
    [[ -f $arq ]] || { echo ausente; return 0; }
    if cmp -s "$arq" "$PASTA/deploy/vps/caddy/atendimento-fechado.caddy"; then echo fechado
    elif cmp -s "$arq" "$PASTA/deploy/vps/caddy/atendimento-aberto.caddy"; then echo aberto
    else echo desconhecido
    fi
}

validar_caddy() { compose_atend exec -T caddy caddy validate "${CADDY_CONFIG[@]}" >/dev/null 2>&1; }
recarregar_caddy() { compose_atend exec -T caddy caddy reload "${CADDY_CONFIG[@]}" >/dev/null 2>&1; }

# Troca o estado do Caddy (D4): cópia temporária + mv (atômico), validate e reload. Se o validate reprovar, o arquivo anterior
# volta e nada é recarregado; se o reload falhar, volta o arquivo e recarrega a config de antes. O container não reinicia
trocar_caddy() {
    local novo=$1 pasta=$PASTA/deploy/vps/caddy/estado tmp anterior
    local alvo=$pasta/atendimento.caddy
    garantir_estado_do_caddy || return 1
    tmp=$(mktemp "$pasta/.atendimento.XXXXXX") || return 1
    anterior=$(mktemp "$pasta/.anterior.XXXXXX") || { rm -f "$tmp"; return 1; }
    if ! { install -m 644 "$PASTA/deploy/vps/caddy/atendimento-$novo.caddy" "$tmp" && cp -p "$alvo" "$anterior"; }; then
        rm -f "$tmp" "$anterior"
        return 1
    fi
    mv "$tmp" "$alvo" || { rm -f "$tmp" "$anterior"; return 1; }
    if ! validar_caddy; then
        echo "ERRO: o caddy validate reprovou o estado '$novo': o arquivo anterior voltou e nada foi recarregado"
        mv "$anterior" "$alvo"
        return 1
    fi
    if ! recarregar_caddy; then
        echo "ERRO: o caddy reload falhou com o estado '$novo': voltando o arquivo e a configuração anteriores"
        mv "$anterior" "$alvo"
        recarregar_caddy || echo "AVISO: o reload da configuração anterior também falhou: confira o Caddy à mão"
        return 1
    fi
    rm -f "$anterior"
}

# Confere pelo Caddy, com o Host de cada endereço de ATENDIMENTO_ENDERECO, que / dá 200 e o /gateway/retorno não dá 502
verificar_dominio() {
    local lista endereco base opcoes codigo retorno ok=0
    IFS=, read -ra lista <<<"$(valor_env ATENDIMENTO_ENDERECO)"
    for endereco in ${lista[@]+"${lista[@]}"}; do
        endereco=${endereco//[[:space:]]/}
        [[ -n $endereco ]] || continue
        if [[ $endereco == http://* ]]; then
            base=http://127.0.0.1
            opcoes=(-H "Host: ${endereco#http://}")
        else
            base=https://$endereco
            opcoes=(--resolve "$endereco:443:127.0.0.1")
        fi
        codigo=$(curl -sk -m 10 -o /dev/null -w '%{http_code}' "${opcoes[@]}" "$base/")
        retorno=$(curl -sk -m 10 -o /dev/null -w '%{http_code}' "${opcoes[@]}" "$base/gateway/retorno")
        if [[ $codigo != 200 ]]; then echo "ERRO: $endereco: GET / deu HTTP ${codigo:-sem resposta} (esperado 200)"; ok=1; fi
        if [[ -z $retorno || $retorno == 502 ]]; then echo "ERRO: $endereco: /gateway/retorno deu HTTP ${retorno:-sem resposta}"; ok=1; fi
    done
    return $ok
}

# ---- ligar -----------------------------------------------------------------------------------------------------------

# Pré-condições: só lê. Cada falha diz o motivo (nunca o valor); nada é mudado
conferir_precondicoes() {
    local falhas=() v modo estado schema livre ids com_ia projeto
    [[ -f $PASTA/.atendimento ]] && falhas+=("o marcador $PASTA/.atendimento existe: o atendimento já está $(atendimento_estado) (use: atendimento.sh desligar para recomeçar)")
    docker image inspect "$IMAGEM" >/dev/null 2>&1 || falhas+=("imagem $IMAGEM ausente (rode o deploy)")

    if [[ ! -f $ENV_ATEND ]]; then
        falhas+=("$ENV_ATEND ausente (com install -m 600; veja o README)")
    else
        modo=$(stat -c %a "$ENV_ATEND" 2>/dev/null || echo ?)
        [[ $modo == 600 ]] || falhas+=(".env.atendimento com modo $modo, esperado 600")
        for v in WEBHOOK_SECRET JWT_SECRET; do
            estado=$(estado_do_segredo "$v" 32)
            [[ $estado == presente ]] || falhas+=("$v: $estado (mínimo 32 bytes)")
            if [[ $estado == presente && $(valor_atend "$v") == "$(valor_env "$v")" ]]; then
                falhas+=("$v: igual ao do PESSOAL (o atendimento tem o seu)")
            fi
        done
        for v in ADMIN_PASSWORD EVOLUTION_KEY; do
            estado=$(estado_do_segredo "$v" 1)
            [[ $estado == presente ]] || falhas+=("$v: $estado")
        done
        # Variáveis do PESSOAL no arquivo do atendimento: o Java do ATENDIMENTO recusaria subir (ou, pior, subiria misturado)
        while IFS= read -r v; do
            [[ -n $v ]] && falhas+=("$v presente no .env.atendimento: é variável do PESSOAL")
        done < <(tr -d '\r' < "$ENV_ATEND" | grep -oE '^(CENTRAL_[A-Z_]*|MEU_NUMERO|EVOLUTION_INSTANCE|BOT_LID)=' | cut -d= -f1)
    fi

    [[ -n $(valor_env BACKUP_AGE_RECIPIENT) ]] || falhas+=("BACKUP_AGE_RECIPIENT: ausente do .env (o backup cifrado precisa dele)")
    age --version >/dev/null 2>&1 || falhas+=("o age não está instalado")

    local volume_ok=0
    if ! docker volume inspect "$VOLUME" >/dev/null 2>&1; then
        falhas+=("volume $VOLUME ausente")
    else
        ids=$(docker ps -a -q --filter "volume=$VOLUME" 2>/dev/null)
        if [[ -n $ids ]]; then falhas+=("volume $VOLUME em uso por container(s): ${ids//$'\n'/ }"); else volume_ok=1; fi
    fi
    if ((volume_ok)) && docker image inspect "$IMAGEM" >/dev/null 2>&1; then
        schema=$(consulta_fria "SELECT max(versao) FROM schema_migracao" 2>/dev/null || true)
        if [[ $schema == "$SCHEMA_ESPERADO" ]]; then
            ler_numeros consulta_fria
        else
            falhas+=("schema do banco do atendimento é '${schema:-ilegível}', esperado $SCHEMA_ESPERADO")
        fi
    fi

    livre=$(memoria_livre_mb)
    if [[ ! $livre =~ ^[0-9]+$ ]] || ((livre < MEMORIA_MIN_MB)); then
        falhas+=("memória livre ${livre:-ilegível} MB, abaixo do mínimo de $MEMORIA_MIN_MB MB (ATENDIMENTO_MEMORIA_MIN_MB)")
    fi
    compose_atend config -q >/dev/null 2>&1 || falhas+=("docker compose --profile atendimento-java config inválido")

    # O ligar não abre o domínio: o estado do Caddy tem de ser o fechado (ou ainda não existir; o garantir o cria)
    estado=$(estado_do_caddy)
    [[ $estado == fechado || $estado == ausente ]] || falhas+=("o estado do Caddy é '$estado', esperado fechado (a volta total o repõe; ou rode atendimento.sh desligar)")

    com_ia=$(modos_com_ia)
    if [[ -n $com_ia && $CONFIRMO_MODOS != 1 ]]; then
        falhas+=("há número em modo com IA (${com_ia% }): o agendador já responde aos clientes; rode de novo com --confirmo-modos se a empresa espera a IA")
    fi

    if ((${#falhas[@]})); then
        printf 'RECUSADO: %s\n' "${falhas[@]}"
        return 1
    fi
    echo "pré-condições ok"
}

# Backup frio cifrado do volume (parado): copia o banco, o -wal e o -shm crus (o immutable ignoraria o -wal) e a pasta memoria/.
# O conteúdo aberto só passa por pipe, nunca toca o disco da VPS
SCRIPT_BACKUP='
    trap "rm -rf /tmp/backup" EXIT
    rm -rf /tmp/backup && mkdir -p /tmp/backup
    for f in memoria.db memoria.db-wal memoria.db-shm; do
        if [ -e "/dados/$f" ]; then cp -p "/dados/$f" /tmp/backup/; fi
    done
    if [ -d /dados/memoria ]; then cp -a /dados/memoria /tmp/backup/; fi
    tar -C /tmp/backup -czf - .
'
backup_frio() {
    local nome recipiente
    nome=atendimento-pre-ligar-$(date +%Y%m%d-%H%M%S).tar.gz.age
    recipiente=$(valor_env BACKUP_AGE_RECIPIENT)
    umask 077
    mkdir -p "$DESTINO" || return 1
    if ! docker run --rm --network none -v "$VOLUME:/dados:ro" --entrypoint sh "$IMAGEM" -euc "$SCRIPT_BACKUP" \
        | age -r "$recipiente" > "$DESTINO/$nome.parcial"; then
        rm -f "$DESTINO/$nome.parcial"
        return 1
    fi
    mv "$DESTINO/$nome.parcial" "$DESTINO/$nome" || { rm -f "$DESTINO/$nome.parcial"; return 1; }
    echo "backup frio cifrado: $DESTINO/$nome"
}

verificar_webhooks() {
    local chave inst url
    chave=$(valor_env AUTHENTICATION_API_KEY)
    for inst in ${INSTANCIAS[@]+"${INSTANCIAS[@]}"}; do
        # Só a URL é comparada: o token dela nunca vai para a saída
        url=$(curl -s -m 10 "http://127.0.0.1:8080/webhook/find/$inst" -H "apikey: $chave" \
            | grep -oE '"url":"[^"]*"' | head -1 | cut -d'"' -f4 || true)
        [[ $url == "$URL_DO_WEBHOOK"* ]] || PROBLEMAS+=("webhook de $inst fora da URL esperada (${URL_DO_WEBHOOK}...)")
    done
}

desfazer_ligar() {
    echo "ERRO: $1"
    echo "Últimos logs:"
    compose_atend logs --tail 80 "$SERVICO" || true
    compose_atend stop "$SERVICO" || true
    compose_atend rm -f "$SERVICO" || true
    echo "ligar desfeito: o atendimento não ficou de pé e não há marcador"
    return 1
}

ligar() {
    CONFIRMO_MODOS=0
    local arg
    for arg in "$@"; do
        case $arg in
            --confirmo-modos) CONFIRMO_MODOS=1 ;;
            *) echo "uso: atendimento.sh ligar [--confirmo-modos]" >&2; return 1 ;;
        esac
    done
    conferir_precondicoes || return 1

    echo "==> backup frio cifrado do volume"
    backup_frio || { echo "ERRO: o backup cifrado falhou: nada foi mudado"; return 1; }

    echo "==> modos dos números"
    imprimir_modos

    echo "==> subindo o assistente-java-atendimento (sem tráfego público)"
    garantir_estado_do_caddy || { echo "ERRO: não consegui garantir o estado do Caddy (deploy/vps/caddy/estado/): nada foi subido"; return 1; }
    compose_atend up -d --no-deps "$SERVICO" || { desfazer_ligar "o up falhou"; return 1; }
    esperar_saude "$SERVICO" || { desfazer_ligar "o serviço não ficou saudável"; return 1; }
    PROBLEMAS=()
    verificar_webhooks
    if ((${#PROBLEMAS[@]})); then
        desfazer_ligar "$(printf '%s; ' "${PROBLEMAS[@]}")"
        return 1
    fi

    gravar_marcador ligado || { desfazer_ligar "não consegui gravar o marcador"; return 1; }
    echo "ESTADO=ligado"
    echo "atendimento ligado; o domínio segue em 503. Rode: atendimento.sh conferir e, com tudo verde, atendimento.sh abrir"
}

# ---- conferir --------------------------------------------------------------------------------------------------------

# Só leitura. Preenche PROBLEMAS; imprime o relatório (contagens e estados, nunca valores)
conferir_tudo() {
    local estado raiz cid inicio desde erros inst conexao marcador esperado_caddy atual_caddy
    PROBLEMAS=()
    estado=$(saude "$SERVICO")
    echo "serviço $SERVICO: ${estado:-parado}"
    [[ $estado == healthy ]] || PROBLEMAS+=("$SERVICO: ${estado:-parado}")

    raiz=$(compose_atend exec -T caddy wget -qO- http://atendimento:8000/ 2>/dev/null || true)
    if [[ -n $raiz ]]; then echo "GET / pelo Caddy: ok"; else PROBLEMAS+=("GET / pelo Caddy (atendimento:8000) sem resposta"); fi

    cid=$(compose_atend ps -q "$SERVICO" 2>/dev/null || true)
    if [[ -n $cid ]]; then
        ler_numeros consulta_viva
        local chave
        chave=$(valor_env AUTHENTICATION_API_KEY)
        for inst in ${INSTANCIAS[@]+"${INSTANCIAS[@]}"}; do
            conexao=$(curl -s -m 10 "http://127.0.0.1:8080/instance/connectionState/$inst" -H "apikey: $chave" \
                | grep -oE '"state":"[^"]*"' | cut -d'"' -f4 || true)
            echo "$inst: ${conexao:-sem resposta}"
            [[ $conexao == open ]] || PROBLEMAS+=("$inst: ${conexao:-sem resposta}")
        done
        verificar_webhooks
        imprimir_modos
        echo "contagem do banco do atendimento:"
        compose_atend exec -T "$SERVICO" sh -s -- /dados/memoria.db < "$AQUI/contar.sh" || PROBLEMAS+=("contar.sh falhou")
        inicio=$(docker inspect -f '{{.State.StartedAt}}' "$cid" 2>/dev/null || true)
        desde=$(TZ=America/Sao_Paulo date -d "${inicio:-1970-01-01}" +%Y-%m-%dT%H:%M:%S 2>/dev/null || echo 1970-01-01T00:00:00)
        erros=$(consulta_viva "SELECT count(*) FROM log_servidor WHERE nivel = 'ERROR' AND criado_em >= '$desde'" 2>/dev/null || true)
        echo "linhas ERROR no log_servidor desde a subida: ${erros:-?}"
        [[ $erros == 0 ]] || PROBLEMAS+=("${erros:-?} linha(s) ERROR no log_servidor desde a subida")
    fi

    marcador=$(atendimento_estado)
    atual_caddy=$(estado_do_caddy)
    esperado_caddy=fechado
    [[ $marcador == aberto ]] && esperado_caddy=aberto
    echo "estado do Caddy: $atual_caddy (marcador: $marcador)"
    [[ $atual_caddy == "$esperado_caddy" ]] \
        || PROBLEMAS+=("estado do Caddy '$atual_caddy' diverge do marcador '$marcador' (esperado $esperado_caddy)")

    if ((${#PROBLEMAS[@]})); then
        printf 'PROBLEMA: %s\n' "${PROBLEMAS[@]}"
        return 1
    fi
    echo "conferir: tudo bem"
}

conferir() {
    conferir_tudo
}

# ---- abrir e desligar ------------------------------------------------------------------------------------------------

abrir() {
    local estado
    estado=$(atendimento_estado)
    if [[ $estado != ligado ]]; then
        echo "RECUSADO: o abrir exige o atendimento ligado (estado: $estado)"
        return 1
    fi
    conferir_tudo || { echo "ERRO: o conferir não está verde: nada foi aberto"; return 1; }
    trocar_caddy aberto || { echo "ERRO: o Caddy não abriu: o domínio segue em 503"; return 1; }
    if ! verificar_dominio; then
        echo "ERRO: a conferência pelo Caddy reprovou: voltando o domínio para o 503"
        trocar_caddy fechado || echo "AVISO: o Caddy não voltou ao fechado: confira à mão"
        return 1
    fi
    gravar_marcador aberto || { echo "ERRO: não consegui gravar o marcador"; return 1; }
    echo "ESTADO=aberto"
}

desligar() {
    trocar_caddy fechado || { echo "ERRO: o Caddy não fechou: o serviço NÃO foi parado (o domínio pode seguir no ar)"; return 1; }
    # Daqui em diante o domínio dá 503: o marcador deixa de dizer `aberto`
    if [[ -f $PASTA/.atendimento ]]; then gravar_marcador ligado || true; fi
    compose_atend stop -t 100 "$SERVICO" || { echo "ERRO: o stop do $SERVICO falhou"; return 2; }
    local rodando
    rodando=$(docker inspect -f '{{.State.Running}}' "$(compose_atend ps -q "$SERVICO" 2>/dev/null)" 2>/dev/null || true)
    [[ $rodando == true ]] && { echo "ERRO: o container do $SERVICO não parou"; return 2; }
    compose_atend rm -f "$SERVICO" || echo "AVISO: o rm do $SERVICO falhou"
    rm -f "$PASTA/.atendimento"
    echo "ESTADO=desligado"
    echo "atendimento desligado: o domínio dá 503 e o volume $VOLUME ficou intacto"
}

# Spec F1c: este script ainda lê o banco do atendimento pelo SQLite (sqlite3, schema_migracao). Com a imagem do PostgreSQL (label banco=pg1) ou o
# ATENDIMENTO já no PostgreSQL (.banco-pg), ligar, conferir e abrir recusam até serem adaptados; desligar segue valendo (não lê o banco)
recusar_enquanto_no_postgres() {
    local motivo=
    if [[ $(rotulo_do_banco "$IMAGEM") == "$BANCO_ESPERADO" ]]; then
        motivo="a imagem $IMAGEM é a do PostgreSQL (banco=$BANCO_ESPERADO)"
    elif banco_pg_tem atendimento; then
        motivo="o ATENDIMENTO já está no PostgreSQL ($ARQUIVO_DO_BANCO_PG)"
    else
        return 0
    fi
    echo "RECUSADO: $motivo e o atendimento.sh ainda lê o banco pelo SQLite: ligar, conferir e abrir ficam recusados até serem adaptados ao PostgreSQL (deploy/vps/README.md). O desligar segue valendo"
    return 1
}

# Tudo dentro de uma função: o git reset troca este arquivo no meio da execução, e o bash lê scripts aos pedaços
principal() {
    local sub=${1-}
    shift || true
    case $sub in
        ligar) pegar_trava || return 1; recusar_enquanto_no_postgres || return 1; ligar "$@" ;;
        conferir) recusar_enquanto_no_postgres || return 1; conferir ;;
        abrir) pegar_trava || return 1; recusar_enquanto_no_postgres || return 1; abrir ;;
        desligar) pegar_trava || return 1; desligar ;;
        *) echo "uso: atendimento.sh ligar [--confirmo-modos] | conferir | abrir | desligar" >&2; return 1 ;;
    esac
}

# "exit" na mesma linha: depois da função o bash não volta a ler o arquivo, que o git reset trocou
principal "$@"; exit
