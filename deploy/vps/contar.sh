#!/bin/sh
# Conta o que importa no banco, para comparar antes e depois da troca/restauração (spec 18d, D15).
# Mesma saída JSON do contar.py do Python. Uso: contar.sh <memoria.db> | contar.sh [serviço]
# Com um caminho (tem "/" ou termina em .db), conta esse banco, onde o script roda. Com um nome de serviço (padrão
# assistente-java; assistente-java-atendimento para o atendimento, spec 19a), roda dentro dele pelo compose da VPS:
#     docker compose exec -T assistente-java sh -s -- /dados/memoria.db < deploy/vps/contar.sh
# Instalação já no PostgreSQL (spec F1c, linha dela em /opt/assistente-java/.banco-pg): o nome do serviço conta TODAS as tabelas do schema public (e, desde a F4a, as do schema equipe, com o prefixo `equipe.`)
# do assistente_<instalação> (pelo superusuário do container postgres) e os arquivos de memoria/ do volume. Com um caminho do SQLite, segue como antes.
set -eu
export LC_ALL=C
case ${1:-assistente-java} in
    */* | *.db) banco=$1 ;;
    *)
        pasta=${ASSISTENTE_JAVA_PASTA:-/opt/assistente-java}
        # O profile só vale para o serviço do atendimento (sem o .env.atendimento o compose do resto não pode depender dele)
        servico=${1:-assistente-java}
        inst=pessoal
        [ "$servico" = assistente-java-atendimento ] && inst=atendimento
        perfil=
        [ "$servico" = assistente-java-atendimento ] && perfil=--profile
        if grep -q "^$inst " "$pasta/.banco-pg" 2>/dev/null; then
            comp() {
                docker compose --project-directory "$pasta" --file "$pasta/deploy/vps/docker-compose.yml" ${perfil:+$perfil atendimento-java} "$@"
            }
            # query_to_xml conta cada tabela sem listar nome nenhum aqui: tabela nova entra sozinha
            consulta_pg="SELECT CASE table_schema WHEN 'public' THEN table_name ELSE table_schema || '.' || table_name END, (xpath('/row/c/text()', query_to_xml(format('SELECT count(*) AS c FROM %I.%I', table_schema, table_name), false, true, '')))[1]::text FROM information_schema.tables WHERE table_schema IN ('public', 'equipe') AND table_type = 'BASE TABLE' ORDER BY 1"
            linhas=$(comp exec -T postgres psql -U "${PG_SUPERUSUARIO:-evolution}" -d "assistente_$inst" -v ON_ERROR_STOP=1 -tA -F ' ' -c "$consulta_pg" </dev/null)
            arquivos=$(comp exec -T "$servico" sh -c 'if [ -d /dados/memoria ]; then find /dados/memoria -type f | wc -l; else echo 0; fi' </dev/null | tr -d ' ')
            printf '%s\narquivos_em_memoria/ %s\n' "$linhas" "$arquivos" | sort \
                | awk 'BEGIN { printf "{" } NF == 2 { printf "%s\"%s\": %s", (n++ ? ", " : ""), $1, $2 } END { print "}" }'
            exit 0
        fi
        exec docker compose --project-directory "$pasta" --file "$pasta/deploy/vps/docker-compose.yml" \
            ${perfil:+$perfil atendimento-java} exec -T "$servico" sh -s -- /dados/memoria.db < "$0"
        ;;
esac
consulta() { sqlite3 -readonly "$banco" "$1"; }

existentes=$(consulta "SELECT name FROM sqlite_master WHERE type = 'table'")
linhas=""
for tabela in conversa mensagem fato perfil lembrete agente servico admin \
    atendimento_conversa atendimento_evento atendimento_pedido bloqueio_contato; do
    # As do atendimento só existem depois das migrações dele
    case $tabela in
        atendimento_* | bloqueio_*) printf '%s\n' "$existentes" | grep -qx "$tabela" || continue ;;
    esac
    linhas="$linhas$tabela $(consulta "SELECT count(*) FROM $tabela")
"
done
pasta="$(dirname "$banco")/memoria"
arquivos=0
if [ -d "$pasta" ]; then arquivos=$(find "$pasta" -type f | wc -l | tr -d ' '); fi
linhas="${linhas}arquivos_em_memoria/ $arquivos
"
printf '%s' "$linhas" | sort | awk 'BEGIN { printf "{" } { printf "%s\"%s\": %s", (NR > 1 ? ", " : ""), $1, $2 } END { print "}" }'
