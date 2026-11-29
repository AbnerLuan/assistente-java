#!/usr/bin/env bash
# O ATENDIMENTO do Java na VPS (spec 19a, D8). Só o dono roda (ou quem ele autorizar na hora), como o usuário deploy:
#   atendimento.sh ligar [--confirmo-modos]   sobe o assistente-java-atendimento SEM tráfego público (o Caddy segue no 503)
#   atendimento.sh conferir                   só leitura: saúde, GET /, Evolution, contagens, ERROR do log, estado do Caddy
#   atendimento.sh abrir                      exige `ligado` e um conferir verde; troca o Caddy para o proxy (validate + reload)
#   atendimento.sh reaplicar-caddy             (do deploy) regrava a cópia antiga do aberto com a nova
#   atendimento.sh desligar                   fecha o Caddy (503) e para e remove SÓ o serviço do atendimento; o volume fica
# O estado é o arquivo /opt/assistente-java/.atendimento (`<ligado|aberto> <data> <sha>`): só este script o cria, troca e remove. O estado do Caddy é o deploy/vps/caddy/estado/atendimento.caddy, cópia de atendimento-fechado.caddy ou -aberto.caddy.
# O banco que ele lê (spec F1d): com a imagem do PostgreSQL (label br.com.confirmia.banco=pg1) o do assistente_atendimento no container postgres
# (psql, só leitura, sem senha); com a imagem do SQLite, o memoria.db do volume, como na spec 19a. Veja decidir_modo.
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
BANCO_PG=assistente_atendimento
MIGRACOES=$PASTA/src/main/resources/db/migration
PG_SUPER=${PG_SUPERUSUARIO:-evolution}
MODO_BANCO=sqlite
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

# Spec F1d, D1: pg quando a imagem é a do PostgreSQL (é o banco que a aplicação vai abrir); senão sqlite
decidir_modo() {
    if [[ $(rotulo_do_banco "$IMAGEM") == "$BANCO_ESPERADO" ]]; then MODO_BANCO=pg; else MODO_BANCO=sqlite; fi
}

# Lê o banco do atendimento no PostgreSQL (F1d, D3): o container postgres da pilha, banco do atendimento, transação somente leitura. O
# superusuário pelo socket local não pede senha: nenhuma senha em argumento, ambiente ou saída
consulta_pg() {
    compose_atend exec -T -e PGOPTIONS="-c default_transaction_read_only=on" postgres \
        psql -q -U "$PG_SUPER" -d "$BANCO_PG" -v ON_ERROR_STOP=1 -tA -c "$1" </dev/null | tr -d '\r'
}

# Lê o SQLite do atendimento parado: container descartável, sem rede, volume só leitura, sem tocar no WAL (immutable)
consulta_sqlite_fria() {
    docker run --rm --network none -v "$VOLUME:/dados:ro" --entrypoint sqlite3 "$IMAGEM" \
        "file:/dados/memoria.db?immutable=1" "$1" | tr -d '\r'
}

# Lê o banco do atendimento parado (PostgreSQL ou SQLite, conforme o modo)
consulta_fria() {
    if [[ $MODO_BANCO == pg ]]; then consulta_pg "$1"; else consulta_sqlite_fria "$1"; fi
}

# Lê o banco do atendimento no ar, só leitura
consulta_viva() {
    if [[ $MODO_BANCO == pg ]]; then
        consulta_pg "$1"
    else
        compose_atend exec -T "$SERVICO" sqlite3 -readonly /dados/memoria.db "$1" | tr -d '\r'
    fi
}

# `ativo` é inteiro no SQLite e boolean no PostgreSQL
sql_ativo() { if [[ $MODO_BANCO == pg ]]; then echo "ativo"; else echo "ativo = 1"; fi; }
sql_instancias() { echo "SELECT instancia FROM numero WHERE instancia LIKE 'atend-%' AND $(sql_ativo) ORDER BY id"; }
sql_modos() {
    echo "SELECT coalesce(c.modo, 'desligado'), count(*) FROM numero n LEFT JOIN atendimento_config c ON c.numero_id = n.id WHERE n.instancia LIKE 'atend-%' AND n.$(sql_ativo) GROUP BY 1 ORDER BY 1"
}

# Preenche INSTANCIAS e MODOS (uma linha `modo|n` cada) com o leitor dado (consulta_fria ou consulta_viva)
ler_numeros() {
    local leitor=$1 linha
    INSTANCIAS=()
    MODOS=()
    while IFS= read -r linha; do [[ -n $linha ]] && INSTANCIAS+=("$linha"); done < <("$leitor" "$(sql_instancias)" 2>/dev/null)
    while IFS= read -r linha; do [[ -n $linha ]] && MODOS+=("$linha"); done < <("$leitor" "$(sql_modos)" 2>/dev/null)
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
    elif cmp -s "$arq" "$PASTA/deploy/vps/caddy/atendimento-aberto.caddy" || cmp -s "$arq" "$PASTA/deploy/vps/caddy/atendimento-aberto-anterior.caddy"; then echo aberto
    else echo desconhecido
    fi
}

# Spec U3: a cópia em uso é a versão anterior do aberto (sem /saude, /cadastro, /login e /termos)? O deploy a regrava com a nova depois da imagem saudável
caddy_e_o_aberto_anterior() {
    cmp -s "$PASTA/deploy/vps/caddy/estado/atendimento.caddy" "$PASTA/deploy/vps/caddy/atendimento-aberto-anterior.caddy"
}

# Chamado pelo atualizar-java.sh (que já tem a trava) depois de a imagem nova ficar saudável: com o domínio aberto numa cópia antiga do aberto, põe a nova
# (validate + reload, como o abrir). Fora disso não faz nada
reaplicar_caddy() {
    [[ $(atendimento_estado) == aberto ]] || return 0
    caddy_e_o_aberto_anterior || return 0
    echo "==> Caddy: regravando o estado aberto com as rotas novas (/saude, /cadastro, /login, /termos)"
    trocar_caddy aberto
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

# Confere pelo Caddy, com o Host de cada endereço de ATENDIMENTO_ENDERECO, que /saude dá 200 (na imagem antiga, que ainda não tem /saude, vale o / dando 200)
# e o /gateway/retorno não dá 502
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
        codigo=$(curl -sk -m 10 -o /dev/null -w '%{http_code}' "${opcoes[@]}" "$base/saude")
        # Reserva (imagem sem /saude): a raiz dá 200 (ping da imagem antiga) ou 302 para /admin/ (ATENDIMENTO novo)
        if [[ $codigo != 200 ]]; then
            codigo=$(curl -sk -m 10 -o /dev/null -w '%{http_code}' "${opcoes[@]}" "$base/")
            [[ $codigo != 302 ]] || codigo=200
        fi
        retorno=$(curl -sk -m 10 -o /dev/null -w '%{http_code}' "${opcoes[@]}" "$base/gateway/retorno")
        if [[ $codigo != 200 ]]; then echo "ERRO: $endereco: GET /saude (e GET /) deu HTTP ${codigo:-sem resposta} (esperado 200)"; ok=1; fi
        if [[ -z $retorno || $retorno == 502 ]]; then echo "ERRO: $endereco: /gateway/retorno deu HTTP ${retorno:-sem resposta}"; ok=1; fi
    done
    return $ok
}

# ---- ligar -----------------------------------------------------------------------------------------------------------

# A maior versão das migrações do Flyway no checkout (o deploy o resetou para o SHA da imagem); vazio se não achou nenhuma
flyway_esperado() {
    local f n max=
    for f in "$MIGRACOES"/V*__*.sql; do
        [[ -e $f ]] || continue
        n=${f##*/V}
        n=${n%%__*}
        [[ $n =~ ^[0-9]+$ ]] || continue
        if [[ -z $max ]] || ((10#$n > 10#$max)); then max=$((10#$n)); fi
    done
    printf '%s' "$max"
}

# "sim", "nao" ou "ilegivel": o volume do atendimento tem um SQLite com dados (conversa, mensagem ou número atend-*)? Parado, sem rede, só leitura
sqlite_com_dados() {
    local n
    docker run --rm --network none -v "$VOLUME:/dados:ro" --entrypoint test "$IMAGEM" -f /dados/memoria.db >/dev/null 2>&1 || { echo nao; return 0; }
    n=$(consulta_sqlite_fria "SELECT (SELECT count(*) FROM conversa) + (SELECT count(*) FROM mensagem) + (SELECT count(*) FROM numero WHERE instancia LIKE 'atend-%')" 2>/dev/null || true)
    if [[ ! $n =~ ^[0-9]+$ ]]; then echo ilegivel
    elif ((n > 0)); then echo sim
    else echo nao
    fi
}

# 1 se o banco do atendimento já tem um dono ativo na camada da equipe (F4a, schema equipe; o superusuário passa pelo RLS), senão 0
dono_no_banco() {
    local n
    n=$(consulta_pg "SELECT CASE WHEN to_regclass('equipe.membro') IS NULL THEN 0 ELSE (SELECT count(*) FROM equipe.membro WHERE papel = 'dono' AND ativo) END" 2>/dev/null || true)
    [[ $n =~ ^[0-9]+$ && $n -ge 1 ]] && echo 1 || echo 0
}

# Pré-condições do banco no PostgreSQL (F1d, D4 e D5). Acrescenta a `falhas` do conferir_precondicoes (variável local dele, visível aqui);
# $1 = 1 se o volume está livre (só então o SQLite dele pode ser lido)
precondicoes_do_banco_pg() {
    local volume_ok=$1 esperado existe versao ruins sqlite
    esperado=$(flyway_esperado)
    [[ -n $esperado ]] || falhas+=("não achei as migrações do Flyway em $MIGRACOES: sem elas não há como conferir o schema")
    existe=$(consulta_pg "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = 'flyway_schema_history'" 2>/dev/null || true)
    if [[ ! $existe =~ ^[01]$ ]]; then
        falhas+=("não consegui ler o banco $BANCO_PG no PostgreSQL (o container postgres está de pé? os bancos foram criados na troca do deploy?)")
        return 0
    fi
    if [[ $existe == 1 ]]; then
        versao=$(consulta_pg "SELECT coalesce(max(version::int), 0) FROM flyway_schema_history WHERE success" 2>/dev/null || true)
        ruins=$(consulta_pg "SELECT count(*) FROM flyway_schema_history WHERE NOT success" 2>/dev/null || true)
        if [[ ! $versao =~ ^[0-9]+$ || ! $ruins =~ ^[0-9]+$ ]]; then
            falhas+=("não consegui ler a versão do Flyway de $BANCO_PG")
        elif ((ruins > 0)); then
            falhas+=("o Flyway de $BANCO_PG tem $ruins migração(ões) com falha (success = false)")
        elif [[ -n $esperado ]]; then
            if ((versao > esperado)); then
                falhas+=("schema do atendimento no PostgreSQL é a versão $versao do Flyway, mais nova que a esperada $esperado (a imagem é mais antiga que o banco)")
            else
                ((versao == esperado)) || echo "AVISO: schema do atendimento no PostgreSQL está na versão $versao do Flyway, esperada $esperado: o Flyway aplica o que falta ao subir"
                ler_numeros consulta_fria
            fi
        fi
    elif banco_pg_tem atendimento; then
        falhas+=("o ATENDIMENTO consta no $ARQUIVO_DO_BANCO_PG mas $BANCO_PG não tem o histórico do Flyway (banco vazio?)")
    fi
    # D5: sem a linha no .banco-pg o atendimento não foi migrado; um SQLite com dados ficaria de fora de um banco vazio
    if ! banco_pg_tem atendimento; then
        if ((volume_ok)); then
            sqlite=$(sqlite_com_dados)
            case $sqlite in
                sim) falhas+=("o SQLite do atendimento (volume $VOLUME) tem dados e o ATENDIMENTO ainda não foi migrado para o PostgreSQL (sem linha em $ARQUIVO_DO_BANCO_PG): migre primeiro; subir agora criaria um banco vazio e os dados ficariam de fora") ;;
                ilegivel) falhas+=("o SQLite do atendimento (volume $VOLUME) existe e não consegui ler: sem saber se tem dados a migrar, o ligar recusa") ;;
            esac
        fi
    fi
}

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
            # F4a (D5): com o dono da equipe já no banco a ADMIN_PASSWORD deixa de ser exigida (a subida só avisa); sem dono (banco novo) ela cria o dono
            if [[ $v == ADMIN_PASSWORD && $estado != presente && $MODO_BANCO == pg && $(dono_no_banco) == 1 ]]; then
                echo "AVISO: ADMIN_PASSWORD $estado no .env.atendimento, mas o banco $BANCO_PG já tem o dono da equipe: segue sem ela. Uma volta para a imagem anterior à F4a exige a ADMIN_PASSWORD no .env (runbook: deploy/vps/README.md, \"A camada da equipe\")"
                continue
            fi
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
    if [[ $MODO_BANCO == pg ]]; then
        # PostgreSQL (F1d): o banco não está no volume; o SQLite que sobrou nele só interessa se tiver dados não migrados
        docker image inspect "$IMAGEM" >/dev/null 2>&1 && precondicoes_do_banco_pg "$volume_ok"
    elif ((volume_ok)) && docker image inspect "$IMAGEM" >/dev/null 2>&1; then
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
# O mesmo, só com a pasta memoria/ (o PostgreSQL tem o banco; o memoria.db parado no volume é sobra da troca e não é backup)
SCRIPT_BACKUP_MEMORIA='
    trap "rm -rf /tmp/backup" EXIT
    rm -rf /tmp/backup && mkdir -p /tmp/backup
    if [ -d /dados/memoria ]; then cp -a /dados/memoria /tmp/backup/; fi
    tar -C /tmp/backup -czf - .
'
backup_frio() {
    local nome recipiente script=$SCRIPT_BACKUP quando dump=
    quando=$(date +%Y%m%d-%H%M%S)
    nome=atendimento-pre-ligar-$quando.tar.gz.age
    recipiente=$(valor_env BACKUP_AGE_RECIPIENT)
    umask 077
    mkdir -p "$DESTINO" || return 1
    if [[ $MODO_BANCO == pg ]]; then
        script=$SCRIPT_BACKUP_MEMORIA
        # O dump cifrado no caminho (o claro nunca chega ao disco), como o backup.sh
        dump=atendimento-pg-pre-ligar-$quando.sql.gz.age
        if ! compose_atend exec -T postgres pg_dump -U "$PG_SUPER" --clean --if-exists "$BANCO_PG" </dev/null | gzip \
            | age -r "$recipiente" > "$DESTINO/$dump.parcial"; then
            rm -f "$DESTINO/$dump.parcial"
            return 1
        fi
        mv "$DESTINO/$dump.parcial" "$DESTINO/$dump" || { rm -f "$DESTINO/$dump.parcial"; return 1; }
        echo "dump cifrado do PostgreSQL: $DESTINO/$dump"
    fi
    if ! docker run --rm --network none -v "$VOLUME:/dados:ro" --entrypoint sh "$IMAGEM" -euc "$script" \
        | age -r "$recipiente" > "$DESTINO/$nome.parcial"; then
        rm -f "$DESTINO/$nome.parcial"
        [[ -z $dump ]] || rm -f "$DESTINO/$dump"
        return 1
    fi
    mv "$DESTINO/$nome.parcial" "$DESTINO/$nome" || { rm -f "$DESTINO/$nome.parcial"; [[ -z $dump ]] || rm -f "$DESTINO/$dump"; return 1; }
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
    # F1d, D6: no PostgreSQL sem a linha (instalação nova ou banco migrado à mão) o backup.sh, o contar.sh e o restaurar.sh só reconhecem o banco com ela
    if [[ $MODO_BANCO == pg ]] && ! banco_pg_tem atendimento; then
        local sha
        sha=$(git -C "$PASTA" rev-parse HEAD 2>/dev/null || true)
        if ! banco_pg_marcar atendimento "${sha:-desconhecido}" -; then
            rm -f "$PASTA/.atendimento"
            desfazer_ligar "não consegui gravar a linha do atendimento em $ARQUIVO_DO_BANCO_PG"
            return 1
        fi
    fi
    echo "ESTADO=ligado"
    echo "atendimento ligado; o domínio segue em 503. Rode: atendimento.sh conferir e, com tudo verde, atendimento.sh abrir"
}

# ---- conferir --------------------------------------------------------------------------------------------------------

# A versão do Flyway do banco do atendimento no PostgreSQL, com a aplicação no ar, tem de ser a esperada (F1d, D4). Preenche PROBLEMAS
conferir_banco_pg() {
    local esperado versao ruins
    esperado=$(flyway_esperado)
    versao=$(consulta_pg "SELECT coalesce(max(version::int), 0) FROM flyway_schema_history WHERE success" 2>/dev/null || true)
    ruins=$(consulta_pg "SELECT count(*) FROM flyway_schema_history WHERE NOT success" 2>/dev/null || true)
    echo "schema do Flyway no PostgreSQL: ${versao:-ilegível} (esperado ${esperado:-?})"
    if [[ ! $versao =~ ^[0-9]+$ || ! $ruins =~ ^[0-9]+$ ]]; then PROBLEMAS+=("não consegui ler a versão do Flyway de $BANCO_PG")
    elif [[ -z $esperado ]]; then PROBLEMAS+=("não achei as migrações do Flyway em $MIGRACOES")
    elif ((versao != esperado)); then PROBLEMAS+=("schema do atendimento no PostgreSQL é a versão $versao do Flyway, esperada $esperado")
    fi
    if [[ $ruins =~ ^[0-9]+$ ]] && ((ruins > 0)); then PROBLEMAS+=("o Flyway de $BANCO_PG tem $ruins migração(ões) com falha"); fi
}

# Só leitura. Preenche PROBLEMAS; imprime o relatório (contagens e estados, nunca valores)
conferir_tudo() {
    local estado raiz cid inicio desde erros inst conexao marcador esperado_caddy atual_caddy
    PROBLEMAS=()
    estado=$(saude "$SERVICO")
    echo "serviço $SERVICO: ${estado:-parado}"
    [[ $estado == healthy ]] || PROBLEMAS+=("$SERVICO: ${estado:-parado}")

    # Spec U3, D10: /saude na imagem nova; a antiga só tem o ping em / (o contrário vale na volta do rollback)
    raiz=$(compose_atend exec -T caddy wget -qO- http://atendimento:8000/saude 2>/dev/null || true)
    [[ -n $raiz ]] || raiz=$(compose_atend exec -T caddy wget -qO- http://atendimento:8000/ 2>/dev/null || true)
    if [[ -n $raiz ]]; then echo "GET /saude pelo Caddy: ok"; else PROBLEMAS+=("GET /saude pelo Caddy (atendimento:8000) sem resposta"); fi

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
        inicio=$(docker inspect -f '{{.State.StartedAt}}' "$cid" 2>/dev/null || true)
        if [[ $MODO_BANCO == pg ]]; then
            conferir_banco_pg
            # O contar.sh lê o PostgreSQL pelo compose do host (só reconhece o banco com a linha do .banco-pg)
            if banco_pg_tem atendimento; then
                ASSISTENTE_JAVA_PASTA=$PASTA sh "$AQUI/contar.sh" "$SERVICO" || PROBLEMAS+=("contar.sh falhou")
            else
                PROBLEMAS+=("o atendimento está no ar no PostgreSQL mas sem a linha em $ARQUIVO_DO_BANCO_PG (o contar.sh, o backup.sh e o restaurar.sh não o reconhecem)")
            fi
            # A subida em UTC com fração: o PostgreSQL lê direto como timestamptz
            [[ $inicio =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]+Z$ ]] || inicio=1970-01-01T00:00:00Z
            erros=$(consulta_viva "SELECT count(*) FROM log_servidor WHERE nivel = 'ERROR' AND criado_em >= '$inicio'::timestamptz" 2>/dev/null || true)
        else
            compose_atend exec -T "$SERVICO" sh -s -- /dados/memoria.db < "$AQUI/contar.sh" || PROBLEMAS+=("contar.sh falhou")
            desde=$(TZ=America/Sao_Paulo date -d "${inicio:-1970-01-01}" +%Y-%m-%dT%H:%M:%S 2>/dev/null || echo 1970-01-01T00:00:00)
            erros=$(consulta_viva "SELECT count(*) FROM log_servidor WHERE nivel = 'ERROR' AND criado_em >= '$desde'" 2>/dev/null || true)
        fi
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

# Spec F1d, D2: o único estado impossível é a imagem do SQLite com o ATENDIMENTO já no PostgreSQL (.banco-pg): ela abriria um banco parado.
# Ligar, conferir e abrir recusam sem tocar em nada; desligar segue valendo (não lê o banco). Todo o resto lê o banco que a imagem abre (decidir_modo)
recusar_estado_impossivel() {
    if [[ $MODO_BANCO == sqlite ]] && banco_pg_tem atendimento; then
        echo "RECUSADO: o ATENDIMENTO está no PostgreSQL ($ARQUIVO_DO_BANCO_PG) mas a imagem $IMAGEM é a do SQLite (sem o label banco=$BANCO_ESPERADO): ela abriria um banco parado. Rode o deploy com a imagem do PostgreSQL ou o voltar-para-sqlite.sh (deploy/vps/README.md). O desligar segue valendo"
        return 1
    fi
}

# Tudo dentro de uma função: o git reset troca este arquivo no meio da execução, e o bash lê scripts aos pedaços
principal() {
    local sub=${1-}
    shift || true
    case $sub in
        ligar) pegar_trava || return 1; decidir_modo; recusar_estado_impossivel || return 1; ligar "$@" ;;
        conferir) decidir_modo; recusar_estado_impossivel || return 1; conferir ;;
        reaplicar-caddy) reaplicar_caddy ;;
        abrir) pegar_trava || return 1; decidir_modo; recusar_estado_impossivel || return 1; abrir ;;
        desligar) pegar_trava || return 1; desligar ;;
        *) echo "uso: atendimento.sh ligar [--confirmo-modos] | conferir | abrir | desligar" >&2; return 1 ;;
    esac
}

# "exit" na mesma linha: depois da função o bash não volta a ler o arquivo, que o git reset trocou
principal "$@"; exit
