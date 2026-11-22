#!/bin/sh
# Conta o que importa no banco, para comparar antes e depois da troca/restauração (spec 18d, D15).
# Mesma saída JSON do contar.py do Python. Uso: contar.sh <memoria.db>
# Na VPS (o script vai pelo stdin, a imagem tem sqlite3):
#     docker compose exec -T assistente-java sh -s -- /dados/memoria.db < deploy/vps/contar.sh
set -eu
export LC_ALL=C
banco=${1:?uso: contar.sh <memoria.db>}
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
