#!/usr/bin/env bash
# Recuperação do dono e da equipe (spec F4, F4a, D8): redefine a senha, reativa ou cria um membro da camada da equipe, SEM subir a aplicação. Roda por ssh na VPS
# (só o dono tem a chave). Por dentro: o EquipeCli da jar da imagem atual, conectado como o DONO do schema (ASSISTENTE_DB_DONO_*, do ambiente do serviço no
# compose), na camada da equipe.
#
# Uso (a senha vem SEMPRE pela entrada padrão, uma linha: nunca por argumento, variável, arquivo nem log):
#   printf '%s\n' "$SENHA_NOVA" | ./equipe.sh <pessoal|atendimento> redefinir-senha <login>
#   ./equipe.sh <pessoal|atendimento> reativar <login>
#   printf '%s\n' "$SENHA_PROVISORIA" | ./equipe.sh <pessoal|atendimento> criar-membro <login> [--nome <nome>]
# Ou, sem deixar a senha no histórico do shell: ./equipe.sh pessoal redefinir-senha dono   (e digita a senha quando pedir; sem eco)
#
# A saída é só "senha redefinida para <login>" (ou o equivalente); a versão da sessão sobe e as sessões abertas do membro caem. Nunca lê nem imprime o .env.
set -euo pipefail
export LC_ALL=C

SCRIPT=$(readlink -f "${BASH_SOURCE[0]}")
source "$(dirname "$SCRIPT")/comum.sh"

CLASSE=br.com.confirmia.assistente.base.equipe.EquipeCli

uso() {
    cat >&2 <<'TXT'
Uso: equipe.sh <pessoal|atendimento> redefinir-senha <login>
     equipe.sh <pessoal|atendimento> reativar <login>
     equipe.sh <pessoal|atendimento> criar-membro <login> [--nome <nome>]
A senha (redefinir-senha e criar-membro) vem pela entrada padrão, uma linha.
TXT
    return 2
}

principal() {
    local inst=${1-} comando=${2-} login=${3-} servico
    [[ $inst == pessoal || $inst == atendimento ]] || { uso; return 2; }
    case $comando in
        redefinir-senha | reativar) (($# == 3)) || { uso; return 2; } ;;
        criar-membro) [[ $# -eq 3 || ( $# -eq 5 && ${4-} == --nome ) ]] || { uso; return 2; } ;;
        *) uso; return 2 ;;
    esac
    [[ $login =~ ^[A-Za-z0-9._@-]{3,60}$ ]] || { echo "ERRO: login inválido (de 3 a 60 caracteres: letras sem acento, dígitos e . _ @ -)" >&2; return 2; }
    servico=$(servico_da_instalacao "$inst")
    cd "$PASTA"
    docker image inspect "$IMG_JAVA_LOCAL:atual" >/dev/null 2>&1 || { echo "ERRO: imagem $IMG_JAVA_LOCAL:atual ausente (rode o deploy)" >&2; return 1; }
    [[ $(rotulo_do_flyway "$IMG_JAVA_LOCAL:atual") -ge $FLYWAY_DA_EQUIPE ]] \
        || { echo "ERRO: a imagem atual é anterior à camada da equipe (Flyway abaixo de $FLYWAY_DA_EQUIPE): o dono é a ADMIN_PASSWORD do .env" >&2; return 1; }

    # Senha sem eco quando há terminal; sem terminal (ssh com pipe) a entrada padrão segue direto para o container
    if [[ $comando != reativar && -t 0 ]]; then
        local senha
        IFS= read -r -s -p "Senha nova de $login: " senha
        echo >&2
        printf '%s\n' "$senha" | executar "$servico" "$@"
        return $?
    fi
    executar "$servico" "$@"
}

# O profile do ATENDIMENTO vale aqui mesmo sem o marcador (o serviço está num profile desligado); o PESSOAL não precisa dele
executar() {
    local servico=$1 perfil=()
    [[ $servico == assistente-java-atendimento ]] && perfil=(--profile atendimento-java)
    # Argumentos: <servico> <inst> <comando> <login> [--nome <nome>]: o EquipeCli não recebe a instalação (o ambiente do serviço já aponta o banco dela)
    shift 2
    docker compose --project-directory "$PASTA" --file "$PASTA/deploy/vps/docker-compose.yml" ${perfil[@]+"${perfil[@]}"} \
        run --rm --no-deps -T --entrypoint java "$servico" \
        -cp /app/assistente.jar "-Dloader.main=$CLASSE" org.springframework.boot.loader.launch.PropertiesLauncher "$@"
}

# "exit" na mesma linha: o git reset do deploy pode trocar este arquivo no meio da execução
principal "$@"; exit
