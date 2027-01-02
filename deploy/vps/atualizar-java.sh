#!/usr/bin/env bash
# Deploy do Assistente em Java (spec 18c, D10): baixa do GHCR exatamente a imagem testada pelo CI, sobe o Java com
# conferência de saúde e rollback para :anterior. Com o atendimento ligado (/opt/assistente-java/.atendimento, spec 19a)
# sobe, espera e reverte também o assistente-java-atendimento, junto.
# Spec F1c, D8: a imagem com o label br.com.confirmia.banco=pg1 fala com o PostgreSQL. Quando uma instalação (PESSOAL e, se ligado, ATENDIMENTO)
# ainda está no SQLite (sem a linha dela em /opt/assistente-java/.banco-pg), o deploy a migra ANTES de subir a imagem nova: cria os bancos,
# para a aplicação, copia o SQLite, roda o migrador da imagem nova (Flyway + cópia + conferência) e só com a conferência igual sobe a imagem
# nova e marca. Falha em qualquer passo: volta a imagem anterior no SQLite (que nunca é tocado) e reprova. Já no PostgreSQL, não migra de novo.
# O CI chama por SSH (a chave dele só pode rodar isto): ssh ... "deploy <sha>", que chega em SSH_ORIGINAL_COMMAND.
# À mão: ./atualizar-java.sh <sha>. Nunca toca em evolution (só cria os bancos dentro do postgres dela), redis ou caddy.
set -euo pipefail
export LC_ALL=C

# Lido inteiro agora: o git reset troca os arquivos da pasta no meio da execução
SCRIPT=$(readlink -f "${BASH_SOURCE[0]}")
source "$(dirname "$SCRIPT")/comum.sh"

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

# Impressão digital dos dois arquivos que o bash tem na memória (este e o comum.sh). Vazia = não deu para calcular
hash_dos_scripts() {
    local pasta
    pasta=$(dirname "$SCRIPT")
    cat "$pasta/atualizar-java.sh" "$pasta/comum.sh" | sha256sum | cut -d' ' -f1
}

# Tudo dentro de uma função: o git reset troca este arquivo no meio da execução, e o bash lê scripts aos pedaços
principal() {
    local sha antes depois
    sha=$(sha_pedido "$@") || return 1
    cd "$PASTA"
    # Re-execução (spec F1e): a marca é o PID, que o exec preserva. Quem foi re-executado herdou o fd 9 com a trava, que nunca foi solta
    # (pegar de novo abriria outro arquivo aberto e deixaria uma brecha entre soltar e pegar). Uma marca que não é o PID (a mão, ambiente
    # sujo) não herda nada: pega a trava como sempre, e nunca re-executa
    if [[ ${ATUALIZAR_JAVA_REEXEC-} != "$$" ]]; then
        pegar_trava || return 1
    fi
    antes=$(hash_dos_scripts)
    [[ -n $antes ]] || { recusar "não consegui calcular o hash dos scripts do deploy"; return 1; }

    echo "==> git ($sha)"
    git fetch --quiet origin main
    git merge-base --is-ancestor "$sha" origin/main || { recusar "o commit $sha não está na origin/main"; return 1; }
    git reset --hard "$sha"

    # O reset pode ter trocado este script e o comum.sh, e o bash segue com a versão ANTIGA na memória (incidente de 2026-11-25: a lógica antiga
    # recusou a imagem nova). Mudou: passa o comando para a versão nova, uma vez só (qualquer marca já presente impede o laço), com a trava herdada
    depois=$(hash_dos_scripts)
    if [[ -z ${ATUALIZAR_JAVA_REEXEC-} && $depois != "$antes" ]]; then
        echo "==> os scripts do deploy mudaram no reset: continuando com a versão nova"
        export ATUALIZAR_JAVA_REEXEC=$$
        exec bash "$SCRIPT" "$sha"
    fi

    echo "==> imagens"
    # Um pull que falha não muda nenhuma tag: as duas são baixadas antes de qualquer retag
    docker pull "$IMG_JAVA_GHCR:$sha" || { recusar "pull de $IMG_JAVA_GHCR:$sha falhou"; return 1; }
    docker pull "$IMG_TRANSCRITOR_GHCR:$sha" || { recusar "pull de $IMG_TRANSCRITOR_GHCR:$sha falhou"; return 1; }

    # A imagem é do PostgreSQL (label banco=pg1, spec F1c) ou, até a troca, do SQLite (label schema=17). Com alguma instalação já no PostgreSQL,
    # uma imagem do SQLite nunca sobe: ela abriria um banco parado
    local schema banco pg1=0
    schema=$(docker image inspect -f '{{index .Config.Labels "br.com.confirmia.schema"}}' "$IMG_JAVA_GHCR:$sha") || schema=
    banco=$(rotulo_do_banco "$IMG_JAVA_GHCR:$sha")
    if [[ $banco == "$BANCO_ESPERADO" ]]; then
        pg1=1
    elif [[ $schema == "$SCHEMA_ESPERADO" ]]; then
        [[ ! -s $ARQUIVO_DO_BANCO_PG ]] \
            || { recusar "a imagem é do SQLite (schema $schema) e há instalação no PostgreSQL ($ARQUIVO_DO_BANCO_PG): nada foi trocado"; return 1; }
    else
        recusar "a imagem tem schema '${schema:-ausente}' e banco '${banco:-ausente}', esperado schema $SCHEMA_ESPERADO ou banco $BANCO_ESPERADO: nada foi trocado"
        return 1
    fi

    compose config -q || { recusar "o docker compose config do Java falhou"; return 1; }

    # F4a (D8): a imagem anterior à camada da equipe (rótulo do Flyway abaixo de 10) sobre um banco na V10 confere a senha do dono pela ADMIN_PASSWORD do .env
    # do perfil. Sem ela o dono ficaria fora: falha alto ANTES de trocar qualquer tag
    if ((pg1)); then
        local rotulo_novo inst_volta aplicada_volta
        rotulo_novo=$(rotulo_do_flyway "$IMG_JAVA_GHCR:$sha")
        for inst_volta in pessoal atendimento; do
            banco_pg_tem "$inst_volta" || continue
            [[ $inst_volta == pessoal || $(atendimento_estado) != desligado ]] || continue
            aplicada_volta=$(versao_flyway_do_banco "$inst_volta") || aplicada_volta=
            recusar_volta_sem_admin_password "$inst_volta" "$rotulo_novo" "$aplicada_volta" || { echo "Nada foi trocado"; return 1; }
        done
    fi

    # Quem ainda está no SQLite (PESSOAL sempre; ATENDIMENTO só ligado). Só com imagem pg1
    A_MIGRAR=()
    MIGRADAS=()
    PARADAS=0
    JA_NO_PG=0
    SUBIU=0
    if ((pg1)); then
        [[ ! -s $ARQUIVO_DO_BANCO_PG ]] || JA_NO_PG=1
        banco_pg_tem pessoal || A_MIGRAR+=(pessoal)
        [[ $(atendimento_estado) == desligado ]] || banco_pg_tem atendimento || A_MIGRAR+=(atendimento)
    fi

    # Imagem com a V6 (F2b): as funções de resolução do cliente passam a posse ao papel assistente_resolvedor, que o postgres-assistente.sh cria (como
    # superusuário; o dono do schema não cria papel). Sem a troca do banco (que já o chama), roda aqui, ANTES de trocar qualquer tag: falhou, nada mudou
    if ((pg1 && JA_NO_PG && ${#A_MIGRAR[@]} == 0)) && (($(rotulo_do_flyway "$IMG_JAVA_GHCR:$sha") >= 6)); then
        echo "==> papel assistente_resolvedor (a imagem traz a V6 do schema)"
        bash "$PASTA/deploy/vps/postgres-assistente.sh" || { recusar "postgres-assistente.sh falhou (papel assistente_resolvedor): nada foi trocado"; return 1; }
    fi

    # Spec vistoria X3: o pré-voo (migrações e conferência do isolamento contra o banco de produção, pela imagem nova) vem ANTES de qualquer tag e de parar
    # qualquer coisa. Reprovou: a versão no ar não é tocada e o deploy reprova. Só as instalações que já estão no PostgreSQL (a que vai migrar do SQLite
    # ainda não tem banco: a troca do banco roda o Flyway e a conferência dela). Ele aplica as migrações com a versão antiga ainda no ar: por isso só roda
    # onde a cadeia versao_compativel_com fecha (só migrações aditivas); nas outras o deploy segue o fluxo antigo (migra no up, com a antiga parada)
    if ((pg1)); then
        pre_voo "$sha" || return 1
    fi

    # A imagem do SQLite é guardada fora do :anterior (que o próximo deploy troca): é a da volta (voltar-para-sqlite.sh, D9)
    if ((${#A_MIGRAR[@]} > 0)) && [[ $(rotulo_do_banco "$IMG_JAVA_LOCAL:atual") != "$BANCO_ESPERADO" ]]; then
        docker image tag "$IMG_JAVA_LOCAL:atual" "$IMG_JAVA_LOCAL:pre-pg" 2>/dev/null || true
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

    echo "==> up"
    # Com o atendimento ligado (marcador .atendimento) ele sobe, espera e volta junto: a imagem é uma só (spec 19a, D9)
    local servicos inst
    read -ra servicos <<<"$(servicos_java)"
    garantir_estado_do_caddy || { recusar "não consegui garantir o estado do Caddy (deploy/vps/caddy/estado/)"; return 1; }

    if ((${#A_MIGRAR[@]} > 0)); then
        trocar_banco || { reverter_troca; return 1; }
    fi
    SUBIU=1
    if compose up -d --no-deps "${servicos[@]}" && esperar_saude "${servicos[@]}"; then
        for inst in ${A_MIGRAR[@]+"${A_MIGRAR[@]}"}; do
            banco_pg_marcar "$inst" "$sha" "$COPIA"
        done
        docker image prune -f >/dev/null
        # Spec U3: com o atendimento aberto numa cópia antiga do Caddy, regrava a nova (as rotas /saude, /cadastro, /login e /termos); não é motivo de reverter a troca
        # (só chama o atendimento.sh quando há o que regravar: ele é outro processo e carrega o comum.sh de novo)
        if [[ $(atendimento_estado) == aberto ]] && cmp -s "$PASTA/deploy/vps/caddy/estado/atendimento.caddy" "$PASTA/deploy/vps/caddy/atendimento-aberto-anterior.caddy"; then
            bash "$PASTA/deploy/vps/atendimento.sh" reaplicar-caddy || echo "AVISO: não consegui regravar o Caddy aberto; rode atendimento.sh reaplicar-caddy"
        fi
        echo "ESTADO=trocado"
        return 0
    fi

    echo "Últimos logs:"
    compose logs --tail 80 "${servicos[@]}" || true
    if ((${#A_MIGRAR[@]} > 0)); then
        reverter_troca
        return 1
    fi
    rollback_para_anterior 1 || true
    return 1
}

# --- O pré-voo (spec vistoria X3, DX3.1) -------------------------------------------------------------------------------------------
PREVOO_CLASSE=br.com.confirmia.assistente.base.cliente.PreVooCli

# A imagem nova, num contêiner de uso único com o ambiente do serviço da instalação (mesmo env_file e mesmas senhas, pelo compose), roda o PreVooCli:
# aplica as migrações como o dono e confere o isolamento como a aplicação, sem servidor web e sem tarefas de fundo (nada de lembrete nem envio). A imagem
# vai por uma tag auxiliar (:pre-voo), que o compose lê por ASSISTENTE_JAVA_TAG: o :atual e o :anterior ficam como estão. `compose run` não usa os
# aliases do serviço (o Caddy nunca resolve "assistente" para este contêiner) e não toca no que está rodando
pre_voo() {
    local sha=$1 inst servico saida rc aplicada rotulo_novo
    rotulo_novo=$(rotulo_do_flyway "$IMG_JAVA_GHCR:$sha")
    docker image tag "$IMG_JAVA_GHCR:$sha" "$IMG_JAVA_LOCAL:pre-voo" || { recusar "não consegui preparar a imagem do pré-voo"; return 1; }
    for inst in pessoal atendimento; do
        banco_pg_tem "$inst" || continue
        [[ $inst == pessoal || $(atendimento_estado) != desligado ]] || continue
        servico=$(servico_da_instalacao "$inst")
        aplicada=$(versao_flyway_do_banco "$inst") || aplicada=
        if ! cadeia_fecha "$rotulo_novo" "$aplicada"; then
            echo "AVISO: pré-voo pulado: migração não compatível com a versão no ar ($inst: banco na V${aplicada:-?}, imagem nova na V$rotulo_novo; a migração roda no up, com a versão antiga parada, como antes)"
            continue
        fi
        echo "==> pré-voo de $inst (imagem nova, banco de produção, sem subir o app)"
        rc=0
        saida=$(
            export ASSISTENTE_JAVA_TAG=pre-voo
            compose run --rm --no-deps -T --entrypoint java "$servico" -Xmx192m \
                -cp /app/assistente.jar "-Dloader.main=$PREVOO_CLASSE" \
                org.springframework.boot.loader.launch.PropertiesLauncher 2>&1 </dev/null
        ) || rc=$?
        printf '%s\n' "$saida"
        if ((rc != 0)); then
            docker image rm "$IMG_JAVA_LOCAL:pre-voo" >/dev/null 2>&1 || true
            echo "ERRO: o pré-voo de $inst reprovou (saída $rc): a versão no ar não foi tocada e nenhuma tag foi trocada. Siga o runbook (deploy/vps/README.md, \"Pré-voo recusado\")"
            echo "ESTADO=recusado-no-pre-voo"
            return 1
        fi
    done
    docker image rm "$IMG_JAVA_LOCAL:pre-voo" >/dev/null 2>&1 || true
}

# A versão no ar (o banco em $2, a versão que ela entende) aguenta o schema que a imagem nova ($1) vai aplicar? Sim se a cadeia versao_compativel_com desce do
# rótulo da imagem nova até a versão do banco (só migrações aditivas) e nenhuma versão do caminho está em MIGRACOES_NAO_COMPATIVEIS. Banco ilegível: não
MIGRACOES_NAO_COMPATIVEIS=()
cadeia_fecha() {
    local atual=$1 aplicada=$2 proximo n
    [[ $atual =~ ^[0-9]+$ && $aplicada =~ ^[0-9]+$ ]] || return 1
    atual=$((10#$atual))
    aplicada=$((10#$aplicada))
    while ((atual > aplicada)); do
        for n in ${MIGRACOES_NAO_COMPATIVEIS[@]+"${MIGRACOES_NAO_COMPATIVEIS[@]}"}; do
            ((atual == n)) && return 1
        done
        proximo=$(versao_compativel_com "$atual")
        [[ -n $proximo ]] || return 1
        atual=$proximo
    done
    return 0
}

# As funções da troca do banco vêm depois da principal (que só roda na última linha): quem lê o script de cima para baixo vê primeiro o fluxo do deploy
# --- A troca do banco (spec F1c, D8) ----------------------------------------------------------------------------------------------
# Estado da rodada (globais, lidos pelas funções abaixo): as instalações a migrar, as que já tiveram os dados copiados (as que o reverter
# põe de lado), se a aplicação chegou a ser parada e se alguma instalação já estava no PostgreSQL antes desta rodada
A_MIGRAR=()
MIGRADAS=()
PARADAS=0
JA_NO_PG=0
SUBIU=0
COPIA=
LIMITE_POSTGRES=1073741824
MIGRADOR_CLASSE=br.com.confirmia.assistente.base.banco.migracao.MigradorCli

fuso_da_instalacao() {
    case $1 in
        pessoal) echo UTC ;;
        *) echo America/Sao_Paulo ;;
    esac
}

# Cópia consistente do SQLite, feita com a aplicação parada, dentro do volume da instalação (é ela que o migrador lê: o memoria.db original
# nunca é aberto para escrita). Saída 3: a instalação não tem SQLite (instalação nova: só o schema)
# Depois da cópia nova, as pre-pg-*.db de tentativas anteriores que falharam saem do volume: ficam só a desta tentativa e as já guardadas no
# marcador (a 4ª coluna: a da troca que deu certo). Nunca antes de a nova existir
copiar_sqlite() {
    local servico=$1 copia=$2 rc=0 guardadas=()
    [[ ! -f $ARQUIVO_DO_BANCO_PG ]] || read -ra guardadas <<<"$(cut -d' ' -f4 "$ARQUIVO_DO_BANCO_PG" | grep -E '^pre-pg-[A-Za-z0-9._-]+\.db$' | tr '\n' ' ')"
    compose run --rm --no-deps -T --entrypoint sh "$servico" -euc '
        [ -f /dados/memoria.db ] || exit 3
        rm -f "/dados/$1"
        sqlite3 /dados/memoria.db ".backup /dados/$1"
        [ -s "/dados/$1" ]
        for f in /dados/pre-pg-*.db; do
            [ -e "$f" ] || continue
            nome=${f##*/}
            manter=0
            for k in "$@"; do [ "$k" = "$nome" ] && manter=1; done
            [ "$manter" = 1 ] || rm -f "$f"
        done
    ' sh "$copia" ${guardadas[@]+"${guardadas[@]}"} </dev/null || rc=$?
    return "$rc"
}

# O postgres é o mesmo container da Evolution e agora leva os dois bancos do Assistente: o limite tem de ser o de 1g do compose. Se o container ainda
# está com outro (era 512m), só ele é recriado (up --no-deps) e esperado saudável ANTES de migrar; a Evolution perde a conexão com o banco por alguns segundos
garantir_limite_do_postgres() {
    local limite
    limite=$(docker inspect -f '{{.HostConfig.Memory}}' "$(compose ps -q postgres 2>/dev/null)" 2>/dev/null || true)
    [[ $limite == "$LIMITE_POSTGRES" ]] && return 0
    echo "--> o postgres está com limite '${limite:-desconhecido}' (esperado $LIMITE_POSTGRES, 1g): recriando só o postgres; a Evolution fica sem banco por alguns segundos"
    compose up -d --no-deps postgres || { echo "ERRO: não consegui recriar o postgres"; return 1; }
    esperar_saude postgres || { echo "ERRO: o postgres recriado não ficou saudável"; return 1; }
    limite=$(docker inspect -f '{{.HostConfig.Memory}}' "$(compose ps -q postgres 2>/dev/null)" 2>/dev/null || true)
    [[ $limite == "$LIMITE_POSTGRES" ]] || { echo "ERRO: o postgres segue com limite '${limite:-desconhecido}' depois de recriado"; return 1; }
}

# O migrador pela imagem nova, sem subir a aplicação. A senha do DONO vai só pelo ambiente (-e sem valor: o docker lê do ambiente do processo),
# nunca por argumento; a saída (contagens e hashes) é mostrada com a senha mascarada por garantia. Exige saída 0, a linha final e nenhuma
# tabela divergente
migrar_instalacao() {
    local inst=$1 servico=$2 copia=$3 senha saida rc=0
    senha=$(valor_do_env "PG_${inst^^}_DONO_SENHA")
    [[ -n $senha ]] || { echo "ERRO: PG_${inst^^}_DONO_SENHA vazia no .env"; return 1; }
    saida=$(
        export PG_MIGRADOR_SENHA=$senha
        compose run --rm --no-deps -T -e PG_MIGRADOR_SENHA --entrypoint java "$servico" \
            -cp /app/assistente.jar "-Dloader.main=$MIGRADOR_CLASSE" \
            org.springframework.boot.loader.launch.PropertiesLauncher \
            --sqlite "/dados/$copia" --url "jdbc:postgresql://postgres:5432/assistente_$inst" \
            --usuario "assistente_${inst}_dono" --fuso "$(fuso_da_instalacao "$inst")" \
            --aplicar-schema --usuario-app "assistente_${inst}_app" 2>&1 </dev/null
    ) || rc=$?
    printf '%s\n' "${saida//"$senha"/***}"
    if ((rc != 0)); then
        echo "ERRO: o migrador de $inst saiu com $rc"
        return 1
    fi
    grep -q '^Migrado e conferido: ' <<<"$saida" || { echo "ERRO: o migrador de $inst não confirmou a conferência"; return 1; }
    if grep -q 'DIVERGE' <<<"$saida"; then
        echo "ERRO: a conferência de $inst tem tabela diferente entre o SQLite e o PostgreSQL"
        return 1
    fi
}

# O banco migrado é posto de lado (renomeado, nunca apagado) para a próxima tentativa recomeçar num banco vazio: o migrador recusa destino com dados
por_de_lado() {
    local inst=$1 novo
    novo=assistente_${inst}_descartado_$(date +%Y%m%d%H%M%S)
    compose exec -T postgres psql -q -U "${PG_SUPERUSUARIO:-evolution}" -d postgres -v ON_ERROR_STOP=1 \
        -c "ALTER DATABASE assistente_$inst RENAME TO $novo" </dev/null \
        && echo "banco de $inst posto de lado como $novo (nada foi apagado)"
}

# Tudo o que vem antes de subir a imagem nova. Falha em qualquer passo: devolve 1 e quem chamou reverte
trocar_banco() {
    local inst servico rc
    COPIA=pre-pg-$(date +%Y%m%d-%H%M%S).db
    echo "==> troca do banco: SQLite -> PostgreSQL (${A_MIGRAR[*]})"
    garantir_limite_do_postgres || return 1
    echo "--> bancos, usuários e extensão no PostgreSQL"
    bash "$PASTA/deploy/vps/postgres-assistente.sh" || { echo "ERRO: postgres-assistente.sh falhou"; return 1; }

    echo "--> parando ${A_MIGRAR[*]} (a janela da troca começa aqui)"
    PARADAS=1
    for inst in "${A_MIGRAR[@]}"; do
        compose stop "$(servico_da_instalacao "$inst")" || { echo "ERRO: não consegui parar $inst"; return 1; }
    done

    for inst in "${A_MIGRAR[@]}"; do
        servico=$(servico_da_instalacao "$inst")
        echo "--> $inst: backup do SQLite ($COPIA, no volume)"
        rc=0
        copiar_sqlite "$servico" "$COPIA" || rc=$?
        if ((rc == 3)); then
            echo "$inst não tem SQLite (instalação nova): só o schema, quando a aplicação subir"
            continue
        elif ((rc != 0)); then
            echo "ERRO: o backup do SQLite de $inst falhou ($rc)"
            return 1
        fi
        echo "--> $inst: migração e conferência"
        # Tentada: se falhar (ou a conferência divergir), o reverter põe o banco de lado, tenha ou não dados
        MIGRADAS+=("$inst")
        migrar_instalacao "$inst" "$servico" "$COPIA" || return 1
    done
}

# A troca falhou (antes ou depois de subir a imagem nova): nenhuma aplicação fica ligada a um banco meio migrado; os bancos com dados desta
# rodada são postos de lado; a imagem anterior volta no SQLite, que nunca foi tocado
reverter_troca() {
    local inst
    echo "==> a troca do banco falhou: voltando para a imagem anterior no SQLite (intacto)"
    # Só o que a troca parou ou subiu: antes disso a aplicação antiga segue rodando e não se mexe nela
    if ((PARADAS)); then
        for inst in "${A_MIGRAR[@]}"; do
            compose stop "$(servico_da_instalacao "$inst")" || true
        done
    fi
    for inst in ${MIGRADAS[@]+"${MIGRADAS[@]}"}; do
        por_de_lado "$inst" || echo "AVISO: não consegui pôr o banco de $inst de lado; antes de tentar de novo, renomeie assistente_$inst à mão"
    done
    if ((JA_NO_PG && SUBIU)); then
        # A imagem anterior também é a do PostgreSQL (a instalação já estava nele): volta nas tags e recria só o que já estava no PostgreSQL;
        # a que ia migrar fica parada no SQLite intacto (rollback_para_anterior)
        echo "Já havia instalação no PostgreSQL: a imagem anterior volta nela; ${A_MIGRAR[*]} ficou parado no SQLite intacto"
        rollback_para_anterior 1
        return 0
    fi
    if ((JA_NO_PG)); then
        # A troca falhou antes de subir a imagem nova: a que roda segue rodando. A anterior (do SQLite ou não) não é recolocada
        echo "Já havia instalação no PostgreSQL: a imagem nova segue nela; ${A_MIGRAR[*]} ficou parado no SQLite intacto. Siga o runbook (deploy/vps/README.md)"
        return 0
    fi
    rollback_para_anterior "$PARADAS"
}

# O rollback de sempre (spec 18c): a :anterior vira a :atual e sobe de novo. Com $1 = 0 nada foi parado: só as tags voltam
rollback_para_anterior() {
    local recriar=${1:-1} servicos todos inst s
    read -ra todos <<<"$(servicos_java)"
    servicos=()
    for s in "${todos[@]}"; do
        # Quem ia migrar e ficou parado no SQLite não sobe (nem a anterior fala com o banco dele): só o que já estava no PostgreSQL
        if ((JA_NO_PG)); then
            for inst in ${A_MIGRAR[@]+"${A_MIGRAR[@]}"}; do [[ $s == "$(servico_da_instalacao "$inst")" ]] && continue 2; done
        fi
        servicos+=("$s")
    done
    if ! docker image inspect "$IMG_JAVA_LOCAL:anterior" >/dev/null 2>&1 \
        || ! docker image inspect "$IMG_TRANSCRITOR_LOCAL:anterior" >/dev/null 2>&1; then
        echo "Sem :anterior para voltar (primeiro deploy?): corrija e rode de novo; veja o runbook (deploy/vps/README.md)"
        return 1
    fi
    # Antes de qualquer tag ou up: a :anterior só sobe sobre um schema que ela entende (spec F2a)
    if ((recriar != 0)); then
        volta_do_schema "${servicos[@]}" || return 1
    fi
    echo "==> rollback para :anterior"
    docker image tag "$IMG_JAVA_LOCAL:anterior" "$IMG_JAVA_LOCAL:atual"
    docker image tag "$IMG_TRANSCRITOR_LOCAL:anterior" "$IMG_TRANSCRITOR_LOCAL:atual"
    if ((recriar == 0)); then
        echo "Rollback ok: nada foi parado, a versão anterior segue no ar. O deploy falhou."
        return 0
    fi
    if compose up -d --no-deps --force-recreate "${servicos[@]}" && esperar_saude "${servicos[@]}"; then
        echo "Rollback ok: a versão anterior está no ar. O deploy falhou."
    else
        echo "A versão anterior também não subiu: siga o runbook (deploy/vps/README.md)"
        compose logs --tail 40 "${servicos[@]}" || true
    fi
}

# O schema do banco pode estar à frente da :anterior (a imagem nova aplicou a V4, a V5, a V6, a V7, a V8, a V9, a V10, a V11 ou a V12 e não ficou saudável). Para cada instalação no PostgreSQL que
# vai subir de novo: banco na versão da :anterior ou abaixo, nada a fazer; banco na 12 a 6 conta como o anterior compatível (versao_compativel_com: 12 como 11, 11 como 10, 10 como 9, 9 como 8, 8 como 7, 7 como 6, 6 como 5); banco na 5 e :anterior abaixo de 5, a volta conhecida (voltar-f2a.sql, numa
# transação, ANTES de subir a :anterior); qualquer outra diferença não tem script: falha alto e a :anterior NÃO sobe sobre um schema que não entende
# (sem isto o healthcheck estático dava "Rollback ok" com a aplicação lendo vazio e perdendo mensagem). $@ = os serviços que vão subir.
# A versão do schema com que a imagem da versão $1 é compatível (a migração $1 só acrescenta): vazio se a $1 não é compatível com nenhuma anterior
versao_compativel_com() {
    case $1 in
        59) echo 58 ;;
        58) echo 57 ;;
        57) echo 56 ;;
        56) echo 55 ;;
        55) echo 54 ;;
        54) echo 53 ;;
        53) echo 52 ;;
        52) echo 51 ;;
        51) echo 50 ;;
        50) echo 49 ;;
        49) echo 48 ;;
        48) echo 47 ;;
        47) echo 46 ;;
        46) echo 45 ;;
        45) echo 44 ;;
        44) echo 43 ;;
        43) echo 42 ;;
        42) echo 41 ;;
        41) echo 40 ;;
        40) echo 39 ;;
        39) echo 38 ;;
        38) echo 37 ;;
        37) echo 36 ;;
        36) echo 35 ;;
        35) echo 34 ;;
        34) echo 33 ;;
        33) echo 32 ;;
        32) echo 31 ;;
        31) echo 30 ;;
        30) echo 29 ;;
        29) echo 28 ;;
        28) echo 27 ;;
        27) echo 26 ;;
        26) echo 25 ;;
        25) echo 24 ;;
        24) echo 23 ;;
        23) echo 22 ;;
        22) echo 21 ;;
        21) echo 20 ;;
        20) echo 19 ;;
        19) echo 18 ;;
        18) echo 17 ;;
        17) echo 16 ;;
        16) echo 15 ;;
        15) echo 14 ;;
        14) echo 13 ;;
        13) echo 12 ;;
        12) echo 11 ;;
        11) echo 10 ;;
        10) echo 9 ;;
        9) echo 8 ;;
        8) echo 7 ;;
        7) echo 6 ;;
        6) echo 5 ;;
    esac
}

volta_do_schema() {
    local inst servico s sobe alvo aplicada anterior_compativel
    # Nenhuma instalação no PostgreSQL (sem .banco-pg): não há schema do Flyway a desfazer, e nada é consultado
    banco_pg_tem pessoal || banco_pg_tem atendimento || return 0
    # A :anterior do SQLite (antes da F1c) não fala com este banco: é o caso do reverter_troca, que não passa por aqui
    [[ $(rotulo_do_banco "$IMG_JAVA_LOCAL:anterior") == "$BANCO_ESPERADO" ]] || return 0
    alvo=$(rotulo_do_flyway "$IMG_JAVA_LOCAL:anterior")
    for inst in pessoal atendimento; do
        banco_pg_tem "$inst" || continue
        servico=$(servico_da_instalacao "$inst")
        sobe=0
        for s in "$@"; do [[ $s == "$servico" ]] && sobe=1; done
        ((sobe)) || continue
        aplicada=$(versao_flyway_do_banco "$inst") || aplicada=
        if [[ ! $aplicada =~ ^[0-9]+$ ]]; then
            echo "ERRO: não consegui ler a versão do schema de $inst (assistente_$inst): a imagem anterior NÃO foi subida. Veja o runbook (deploy/vps/README.md)"
            return 1
        fi
        aplicada=$((10#$aplicada))
        # A volta para uma imagem anterior à camada da equipe (V10) confere a senha do dono pela ADMIN_PASSWORD do .env: sem ela a anterior não sobe (F4a, D8)
        recusar_volta_sem_admin_password "$inst" "$alvo" "$aplicada" || { echo "A imagem anterior NÃO foi subida"; return 1; }
        # Tabela de compatibilidade (spec F3, D18; F4, D8): a V6 (F2b), a V7 (F3a), a V9 (F3c), a V10 (F4a), a V11 e a V12 (F4b), a V13 (VR, retomada), a V14 (C1), a V15 (VE, modelo do nicho), a V16 (VP, próximo passo), a V17 (C2, cadastro por e-mail), a V18 (S1, resumo do cliente) e a V19 (S2, atendimento de suporte) e a V20 (P2, painel do cliente), a V21 (R1, relatório emitido) a V22 (C3, formulário de ativação) a V23 (P3, logo e nome do cliente) a V24 (P4, usuários por cliente) a V25 (S4, alerta da equipe) a V26 (R3, valor médio da conta) e a V27 (J, avisos jurídicos e registro de acesso) e a V28 (auditoria só inclusão) e a V29 (A, cobrança no Asaas) e a V30 (T, tema do painel do cliente) e a V31 (E, convite da equipe por e-mail) e a V32 (Q1, nome da clínica na aprovação) e a V37 (M, memória do contato: só tabelas novas) e a V38 (I2c, permissão de publicar a IA: só tabela nova) e a V39 (O5, funções do cliente: só tabela nova) e a V40 (O6, cliente de cada registro do log: só coluna nula e índice) e a V41 (O7, preço do número adicional do plano: só coluna anulável) e a V43 (U5 lote 6, marca de não lida por pessoa: só tabela nova com tenant_id e política) e a V44 (AG1, agenda: só a extensão btree_gist e onze tabelas novas com tenant_id e política) e a V45 (AG2, agenda: só uma coluna nula e um CHECK relaxado) e a V46 (AG3, agenda: só linhas em painel_permissao, função que a imagem anterior ignora) e a V47 (AG4, agenda: só colunas anuláveis ou com padrão, um CHECK que ganha valores e uma tabela nova de regras da agenda no schema equipe) e a V48 (AG5, agenda: só duas tabelas novas com tenant_id e política, colunas anuláveis ou com padrão e uma linha nova de regras da agenda) e a V49 (AG6, agenda: só uma tabela nova com tenant_id e política, colunas anuláveis ou com padrão, um índice e uma linha nova de regras da agenda) e a V50 (AG7, agenda: só duas tabelas novas com tenant_id e política, colunas anuláveis ou com padrão e um CHECK que ganha um valor) e a V34 (I1, camadas da IA; o elo 34 -> 33 só fecha a cadeia quando a V33 da spec D, dados cadastrais, entrar antes dela) só acrescentam (funções e permissões ao papel assistente_resolvedor, o schema equipe), a V8 (F3b) só tabelas novas com tenant_id e
        # política, e o Flyway da imagem anterior ignora a migração futura ("future"): o banco na 54 vale como na 53 (a V54 é da conta de teste, X lote 6), o banco na 53 vale como na 52 (a V53 é do anual no cartão do plano, X lote 4), o banco na 52 vale como na 51 (a V52 é do término do acompanhado, X lote 3), o banco na 51 vale como na 50 (a V51 é da ativação feita pela equipe, X lote 2), o banco na 50 vale como na 49, o banco na 49 vale como na 48, o banco na 48 vale como na 47, o banco na 47 vale como na 46, o banco na 46 vale como na 45, na 45 como na 44, na 44 como na 43, na 43 como na 42 (a V42 é do lote 4 da U5), na 41 como na 40, na 40 como na 39, na 39 como na 38, na 38 como na 37, na 37 como na 36, na 36 como na 35, na 35 como na 34, na 34 como na 33, na 32 como na 31, na 31 como na 30, na 30 como na 29, na 29 como na 28, na 28 como na 27, na 27 como na 26, na 26 como na 25, na 25 como na 24, na 24 como na 23, na 23 como na 22, na 22 como na 21, na 21 como na 20, na 20 como na 19, na 19 como na 18, na 18 como na 17, na 17 como na 16, na 16 como na 15, na 15 como na 14, na 14 como na 13, na 13 como na 12, na 12 como na 11, na 11 como na 10, na 10 como na 9, na 9 como na 8, na 8 como na 7, na 7 como na 6 e na 6, como na 5 (a F2a). Quem cria migração aditiva nova
        # acrescenta a linha em versao_compativel_com (o test_flyway_no_rollback.py confere a tabela contra db/migration)
        # Migração que a versão anterior NÃO entende (não aditiva) vai em MIGRACOES_NAO_COMPATIVEIS (acima): o pré-voo é pulado e a migração roda no up (test_subida_segura.py obriga a decidir)
        while ((aplicada > alvo)) && [[ -n $(versao_compativel_com "$aplicada") ]]; do
            anterior_compativel=$(versao_compativel_com "$aplicada")
            echo "Schema de $inst na versão $aplicada (só acrescenta, compatível com a $anterior_compativel): conta como $anterior_compativel para a volta"
            aplicada=$anterior_compativel
        done
        if ((aplicada <= alvo)); then
            echo "Schema de $inst na versão $aplicada, a imagem anterior traz $alvo: nada a desfazer"
        elif ((aplicada == 5 && alvo < 5)); then
            echo "==> schema de $inst na versão $aplicada e a imagem anterior traz $alvo: voltar-f2a.sql (desliga o RLS, tenant_id volta a ter DEFAULT 1) antes de subi-la"
            if ! compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U "${PG_SUPERUSUARIO:-evolution}" -d "assistente_$inst" -f -                 < "$PASTA/deploy/vps/voltar-f2a.sql"; then
                echo "ERRO: o voltar-f2a.sql falhou em $inst (a transação desfez tudo): a imagem anterior NÃO foi subida. Restaure o backup anterior à V4 (deploy/vps/restaurar.sh)"
                return 1
            fi
            echo "voltar-f2a.sql aplicado em $inst. Enquanto a volta durar, a imagem anterior devolve tenant_id nos SELECT * (o contrato muda até a F2a voltar); reaplicar a F2a exige restaurar o backup anterior à V4"
        else
            echo "ERRO: o banco de $inst está na versão $aplicada do schema e a imagem anterior traz $alvo; não há script de volta para isso. A imagem anterior NÃO foi subida (ela leria o banco vazio ou perderia mensagem). Restaure o backup anterior à migração (deploy/vps/restaurar.sh; runbook em deploy/vps/README.md)"
            return 1
        fi
    done
}

# "exit" na mesma linha: depois da função o bash não volta a ler o arquivo, que o git reset trocou
principal "$@"; exit
