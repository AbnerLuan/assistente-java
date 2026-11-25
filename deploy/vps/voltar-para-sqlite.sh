#!/usr/bin/env bash
# A volta da troca para o PostgreSQL (spec F1c, D9). MANUAL, com o ok do dono; nunca roda no deploy nem no cron.
#   ./voltar-para-sqlite.sh --confirmo
# Sobe a imagem anterior à troca (assistente-java:pre-pg, guardada pelo atualizar-java.sh) sobre o SQLite que ficou no volume no momento da
# troca (/dados/memoria.db nunca foi aberto para escrita depois do backup), espera a saúde e só então tira o marcador /opt/assistente-java/.banco-pg.
# O que foi escrito no PostgreSQL depois da troca NÃO volta para o SQLite: fica no PostgreSQL, num banco renomeado (assistente_<instalação>_voltou_<data>),
# que o script nunca apaga. Assim a próxima troca (um novo deploy pg1) recomeça num banco vazio a partir do SQLite de agora, que passa a ser o verdadeiro.
# Saída: 0 voltou e respondeu saudável; 1 recusou ou falhou (a mensagem diz o estado); 2 uso incorreto.
set -euo pipefail
export LC_ALL=C

source "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/comum.sh"

if [[ ${1:-} != --confirmo ]]; then
    echo "uso: voltar-para-sqlite.sh --confirmo"
    echo "Volta o PESSOAL (e o ATENDIMENTO, se ligado) para a imagem anterior à troca, no SQLite do momento da troca."
    echo "O que foi escrito no PostgreSQL depois dela fica no PostgreSQL (banco renomeado, nunca apagado) e não volta."
    exit 2
fi

principal() {
    local instalacoes servicos inst novo
    cd "$PASTA"
    pegar_trava || return 1

    [[ -s $ARQUIVO_DO_BANCO_PG ]] || { echo "ERRO: não há instalação no PostgreSQL ($ARQUIVO_DO_BANCO_PG): nada a voltar"; return 1; }
    read -ra instalacoes <<<"$(cut -d' ' -f1 "$ARQUIVO_DO_BANCO_PG" | sort -u | tr '\n' ' ')"
    docker image inspect "$IMG_JAVA_LOCAL:pre-pg" >/dev/null 2>&1 \
        || { echo "ERRO: não há a imagem $IMG_JAVA_LOCAL:pre-pg (a do SQLite); sem ela não há volta: veja o runbook (deploy/vps/README.md)"; return 1; }

    # O SQLite precisa estar no volume (o que o serviço monta em /dados) antes de qualquer coisa ser parada
    local servico
    for inst in "${instalacoes[@]}"; do
        servico=$(servico_da_instalacao "$inst") || { echo "ERRO: instalação desconhecida no marcador: $inst"; return 1; }
        compose run --rm --no-deps -T --entrypoint test "$servico" -f /dados/memoria.db </dev/null \
            || { echo "ERRO: não há /dados/memoria.db no volume de $inst: nada foi parado"; return 1; }
    done

    echo "==> parando as aplicações (a janela da volta começa aqui)"
    read -ra servicos <<<"$(servicos_java)"
    compose stop "${servicos[@]}" || { echo "ERRO: não consegui parar; nada mais foi feito"; return 1; }

    echo "==> a imagem anterior à troca volta a ser a atual"
    docker image tag "$IMG_JAVA_LOCAL:atual" "$IMG_JAVA_LOCAL:anterior"
    docker image tag "$IMG_JAVA_LOCAL:pre-pg" "$IMG_JAVA_LOCAL:atual"

    echo "==> up (SQLite)"
    if ! { compose up -d --no-deps --force-recreate "${servicos[@]}" && esperar_saude "${servicos[@]}"; }; then
        echo "A imagem anterior não ficou saudável: o marcador $ARQUIVO_DO_BANCO_PG foi mantido e nenhum banco foi mexido."
        echo "Últimos logs:"
        compose logs --tail 60 "${servicos[@]}" || true
        # O PostgreSQL segue com os dados e o marcador: as tags voltam (a pg1 estava em :anterior) e a imagem do PostgreSQL sobe de novo
        echo "==> devolvendo as tags e subindo a imagem do PostgreSQL de novo"
        docker image tag "$IMG_JAVA_LOCAL:anterior" "$IMG_JAVA_LOCAL:atual"
        if compose up -d --no-deps --force-recreate "${servicos[@]}" && esperar_saude "${servicos[@]}"; then
            echo "A imagem do PostgreSQL voltou e está saudável; nada mudou (o marcador e os bancos seguem como estavam). A volta falhou: veja os logs acima."
        else
            echo "A imagem do PostgreSQL também não ficou saudável: siga o runbook (deploy/vps/README.md)."
            compose logs --tail 40 "${servicos[@]}" || true
        fi
        return 1
    fi
    rm -f "$ARQUIVO_DO_BANCO_PG"
    echo "ESTADO=voltou"

    # Só depois de saudável: o PostgreSQL com o que foi escrito depois da troca sai do caminho (renomeado, nunca apagado)
    for inst in "${instalacoes[@]}"; do
        novo=assistente_${inst}_voltou_$(date +%Y%m%d%H%M%S)
        if compose exec -T postgres psql -q -U "${PG_SUPERUSUARIO:-evolution}" -d postgres -v ON_ERROR_STOP=1 \
            -c "ALTER DATABASE assistente_$inst RENAME TO $novo" </dev/null; then
            echo "banco de $inst guardado como $novo (nada foi apagado)"
        else
            echo "AVISO: não consegui renomear assistente_$inst; antes de uma nova troca, renomeie-o à mão (o migrador recusa banco com dados)"
        fi
    done
    echo "Voltou: ${instalacoes[*]} no SQLite. O que foi escrito no PostgreSQL depois da troca ficou nele e não voltou."
}

principal; exit
