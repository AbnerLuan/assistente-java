#!/usr/bin/env bash
# Os bancos e os usuários do PostgreSQL do Assistente (spec F1a, D2 e D6). Idempotente: o que já existe fica como está.
#   postgres-assistente.sh
# Cria, no container `postgres` (o mesmo da Evolution), um banco por instalação e dois usuários por banco:
#   assistente_pessoal / assistente_pessoal_dono, assistente_pessoal_app  e  assistente_atendimento / ..._dono, ..._app
# O DONO é quem tem o schema (só o Flyway e o migrador usam); a APLICAÇÃO não é dona, não cria nem altera tabela e não passa por cima de
# RLS (as permissões dela vêm da V2 do Flyway). As senhas vêm do .env da VPS (nunca do repo, nunca de argumento, nunca da saída):
#   PG_PESSOAL_DONO_SENHA, PG_PESSOAL_APP_SENHA, PG_ATENDIMENTO_DONO_SENHA, PG_ATENDIMENTO_APP_SENHA
# Sem uma delas (ausente, vazia, com menos de 16 caracteres ou com algo além de letras e dígitos), para com erro ANTES de criar qualquer coisa.
# Os bancos nascem em LC_COLLATE 'C'; um que já existe com outro collate é recusado, sem criar nada.
# Cria também o papel assistente_resolvedor (spec F2b, D9): NOLOGIN BYPASSRLS, sem senha, dono das três funções que descobrem o cliente do login, do usuário
# e da instância (V6 do Flyway). É um papel do cluster, um só para os dois bancos; cada dono do schema entra nele (GRANT) para a V6 poder lhe passar a posse
# das funções. A aplicação NÃO entra: ela só executa as funções. Um papel de mesmo nome com LOGIN, superusuário ou sem BYPASSRLS é recusado.
# Em cada banco cria também a extensão `unaccent` (a busca sem acento da F1c, D7), como superusuário: o dono do schema não precisa disso.
# Quem chama é o atualizar-java.sh, na troca do SQLite para o PostgreSQL (spec F1c, D8); à mão serve igual. Não está no cron. Só toca nos bancos
# assistente_*; a Evolution fica como está.
# Saída: 0 ok (criou o que faltava ou nada); 1 recusa ou falha.
set -uo pipefail
export LC_ALL=C

AQUI=$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")
source "$AQUI/comum.sh"

ARQUIVO_ENV=$PASTA/.env
SUPERUSUARIO=${PG_SUPERUSUARIO:-evolution}
SENHA_MINIMA=16
INSTALACOES=(pessoal atendimento)

# Valor de uma variável do .env, sem CR e sem as aspas que cercam o valor inteiro. Nunca vai para a saída
valor_env() {
    local v
    v=$({ grep -E "^$1=" "$ARQUIVO_ENV" | tail -1 | cut -d= -f2- | tr -d '\r'; } 2>/dev/null || true)
    if [[ ${#v} -ge 2 && ( ( $v == \"*\" ) || ( $v == \'*\' ) ) ]]; then v=${v:1:${#v}-2}; fi
    printf '%s' "$v"
}

# O que o psql do container devolve para uma consulta (sem cabeçalho); falha se o container ou o psql falham
consultar() {
    compose exec -T postgres psql -U "$SUPERUSUARIO" -d "${2:-postgres}" -v ON_ERROR_STOP=1 -tA -c "$1"
}

# Roda o SQL de stdin. A senha só passa por aqui (stdin), nunca por argumento. A saída do psql NÃO é mostrada: um erro de sintaxe cita o
# comando, e o comando tem a senha
executar() {
    local saida
    saida=$(compose exec -T postgres psql -q -U "$SUPERUSUARIO" -d "${2:-postgres}" -v ON_ERROR_STOP=1 -f - 2>&1) || {
        echo "ERRO: o psql falhou ao $1 (a saída dele não é mostrada: pode citar a senha)"
        return 1
    }
}

# Literal SQL: aspas simples dobradas (standard_conforming_strings é on no PostgreSQL 16, então a barra invertida não escapa nada)
literal() {
    local aspa="'"
    printf "'%s'" "${1//$aspa/$aspa$aspa}"
}

existe_usuario() { [[ $(consultar "SELECT 1 FROM pg_roles WHERE rolname = '$1'") == 1 ]]; }
existe_extensao() { [[ $(consultar "SELECT 1 FROM pg_extension WHERE extname = '$2'" "$1") == 1 ]]; }
existe_banco() { [[ $(consultar "SELECT 1 FROM pg_database WHERE datname = '$1'") == 1 ]]; }
collate_do_banco() { consultar "SELECT datcollate FROM pg_database WHERE datname = '$1'"; }

criar_usuario() {
    local nome=$1 senha=$2
    # log_statement=none e log_min_error_statement=panic: o servidor não grava o comando (com a senha) no log dele,
    # nem com log_statement=ddl/all configurado nem quando o CREATE falha
    printf "SET log_statement = 'none';\nSET log_min_error_statement = 'panic';\nCREATE ROLE %s LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD %s;\n" \
        "$nome" "$(literal "$senha")" | executar "criar o usuário $nome" || return 1
    echo "criado: usuário $nome"
}

# O papel dono das funções de resolução do cliente (F2b): sem login, sem senha. Só o BYPASSRLS o deixa atravessar o RLS forçado
RESOLVEDOR=assistente_resolvedor
existe_resolvedor_conforme() {
    [[ $(consultar "SELECT 1 FROM pg_roles WHERE rolname = '$RESOLVEDOR' AND NOT rolcanlogin AND rolbypassrls AND NOT rolsuper") == 1 ]]
}

dono_no_resolvedor() {
    [[ $(consultar "SELECT 1 FROM pg_auth_members m JOIN pg_roles r ON r.oid = m.roleid JOIN pg_roles u ON u.oid = m.member WHERE r.rolname = '$RESOLVEDOR' AND u.rolname = '$1'") == 1 ]]
}

criar_resolvedor() {
    printf "CREATE ROLE %s NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE BYPASSRLS;\n" "$RESOLVEDOR" | executar "criar o papel $RESOLVEDOR" || return 1
    echo "criado: papel $RESOLVEDOR (sem login)"
}

# A extensão da busca sem acento (D7): precisa de superusuário, por isso é aqui e não no Flyway
criar_extensao() {
    local banco=$1
    printf 'CREATE EXTENSION IF NOT EXISTS unaccent;\n' | executar "criar a extensão unaccent em $banco" "$banco" || return 1
    echo "criada: extensão unaccent em $banco"
}

criar_banco() {
    local banco=$1 dono=$2 app=$3
    # UTF8 e LC_COLLATE 'C' explícitos (template0): a ordenação de texto igual à do SQLite, que o código Java assume (LC_CTYPE fica o padrão);
    # só o dono e a aplicação conectam
    printf "CREATE DATABASE %s OWNER %s ENCODING 'UTF8' LC_COLLATE 'C' TEMPLATE template0;\nREVOKE ALL ON DATABASE %s FROM PUBLIC;\nGRANT CONNECT ON DATABASE %s TO %s, %s;\n" \
        "$banco" "$dono" "$banco" "$banco" "$dono" "$app" | executar "criar o banco $banco" || return 1
    echo "criado: banco $banco (dono $dono, conexão do $app)"
}

[[ -f $ARQUIVO_ENV ]] || { echo "ERRO: falta o $ARQUIVO_ENV"; exit 1; }

# 1. Todas as senhas, antes de criar qualquer coisa
problemas=()
declare -A senhas=()
for inst in "${INSTALACOES[@]}"; do
    for papel in dono app; do
        variavel=$(printf 'PG_%s_%s_SENHA' "${inst^^}" "${papel^^}")
        valor=$(valor_env "$variavel")
        if [[ -z $valor ]]; then
            problemas+=("$variavel: ausente ou vazia")
        elif ((${#valor} < SENHA_MINIMA)); then
            problemas+=("$variavel: curta (mínimo $SENHA_MINIMA caracteres)")
        elif [[ ! $valor =~ ^[A-Za-z0-9]+$ ]]; then
            # a mesma senha vai para o SQL, para o .env e para a URL do JDBC: só letras e dígitos, sem nada para escapar
            problemas+=("$variavel: só letras e dígitos (A-Z, a-z, 0-9)")
        else
            senhas[$inst.$papel]=$valor
        fi
    done
done
if ((${#problemas[@]} > 0)); then
    echo "ERRO: nada foi criado; corrija no .env:"
    printf '  %s\n' "${problemas[@]}"
    exit 1
fi

# 2. O PostgreSQL responde (a pilha está de pé)
[[ $(consultar "SELECT 1" 2>/dev/null) == 1 ]] || { echo "ERRO: o container postgres não respondeu; nada foi criado"; exit 1; }

# 2b. Banco que já existe com outra ordenação (collate) é recusado antes de criar o que falta: o Flyway e a cópia assumem 'C'
for inst in "${INSTALACOES[@]}"; do
    banco=assistente_$inst
    if existe_banco "$banco"; then
        collate=$(collate_do_banco "$banco") || { echo "ERRO: não consegui ler o collate de $banco; nada foi criado"; exit 1; }
        if [[ $collate != C ]]; then
            echo "ERRO: o banco $banco existe com LC_COLLATE '$collate', esperado 'C'; nada foi criado. Renomeie-o (ALTER DATABASE ... RENAME) e rode de novo"
            exit 1
        fi
    fi
done

# 2c. O papel resolvedor que já existe com atributos errados é recusado antes de criar o que falta
if existe_usuario "$RESOLVEDOR" && ! existe_resolvedor_conforme; then
    echo "ERRO: o papel $RESOLVEDOR existe, mas com LOGIN, superusuário ou sem BYPASSRLS; nada foi criado. Corrija-o (ALTER ROLE $RESOLVEDOR NOLOGIN NOSUPERUSER BYPASSRLS) e rode de novo"
    exit 1
fi

# 3. Usuários e bancos: só o que falta
for inst in "${INSTALACOES[@]}"; do
    banco=assistente_$inst
    dono=${banco}_dono
    app=${banco}_app
    for usuario in "$dono:dono" "$app:app"; do
        if existe_usuario "${usuario%%:*}"; then
            echo "já existe: usuário ${usuario%%:*}"
        else
            criar_usuario "${usuario%%:*}" "${senhas[$inst.${usuario##*:}]}" || exit 1
        fi
    done
    if existe_banco "$banco"; then
        echo "já existe: banco $banco"
    else
        criar_banco "$banco" "$dono" "$app" || exit 1
    fi
    if existe_extensao "$banco" unaccent; then
        echo "já existe: extensão unaccent em $banco"
    else
        criar_extensao "$banco" || exit 1
    fi
done

# 4. O papel dono das funções de resolução do cliente (F2b) e a entrada de cada dono do schema nele: a V6 passa a posse das funções ao papel, e só quem
# pode virar o papel consegue (a aplicação não entra). Depois dos usuários e bancos: quem falhar antes não deixa papel solto
if existe_usuario "$RESOLVEDOR"; then
    echo "já existe: papel $RESOLVEDOR"
else
    criar_resolvedor || exit 1
fi
for inst in "${INSTALACOES[@]}"; do
    dono=assistente_${inst}_dono
    if dono_no_resolvedor "$dono"; then
        echo "já existe: $dono no papel $RESOLVEDOR"
    else
        printf 'GRANT %s TO %s;\n' "$RESOLVEDOR" "$dono" | executar "dar o papel $RESOLVEDOR ao $dono" || exit 1
        echo "concedido: papel $RESOLVEDOR ao $dono"
    fi
done
echo "ok"
