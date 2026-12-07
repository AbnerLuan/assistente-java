#!/usr/bin/env bash
# Confere se o Assistente em Java está de pé e avisa o healthchecks.io (cron do deploy, a cada minuto, spec vistoria X4):
#   * * * * * /opt/assistente-java/deploy/vps/monitorar.sh >> /var/backups/assistente/monitor.log 2>&1
# Derivado do monitorar.sh do Python (spec 18d, D15): mesmos WhatsApp, webhook, laço 440 e painel. O atendimento só entra com o
# marcador /opt/assistente-java/.atendimento (spec 19a, D9): ligado ou aberto confere o serviço; aberto também confere o domínio.
# Com tudo ok, pinga HC_MONITOR_URL; com problema, pinga HC_MONITOR_URL/fail com o motivo.
# Se a VPS cair, os pings param e o healthchecks.io avisa do mesmo jeito (por silêncio): o check dele fica com período de 1 min e tolerância de 1 min
# (ajuste do dono na conta; deploy/vps/README.md), para o aviso chegar em até 2 min.
# Contêiner do app em laço de reinício (spec vistoria X3, DX3.3): com app não saudável, LIMITE_REINICIOS ou mais reinícios e início recente (10 min), o monitor o para e avisa.
# Sem HC_MONITOR_URL no .env, só registra no log quando algo falha.
set -uo pipefail
source "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/comum.sh"
cd "$PASTA" || exit 1

valor() { { grep -E "^$1=" .env | tail -1 | cut -d= -f2- | tr -d '"'"'"; } 2>/dev/null || true; }
URL=$(valor HC_MONITOR_URL)
CHAVE=$(valor AUTHENTICATION_API_KEY)
INSTANCIA=$(valor EVOLUTION_INSTANCE)
IP=$(valor IP_PUBLICO)
problemas=()

servicos=(assistente-java transcritor evolution postgres redis)
atendimento=$(atendimento_estado)
[[ $atendimento == desligado ]] || servicos+=(assistente-java-atendimento)
for servico in "${servicos[@]}"; do
    estado=$(saude "$servico")
    [[ ${estado:-} == healthy ]] || problemas+=("$servico: ${estado:-parado}")
done

# Laço de reinício (spec vistoria X3, DX3.3): o app que cai e volta sozinho (restart: unless-stopped) sem nunca ficar de pé. RestartCount vale desde a última
# criação do contêiner e acumula por dias (um OOM de semanas atrás não é laço): só se para o serviço com as TRÊS condições juntas, app que não está healthy,
# RestartCount >= LIMITE_REINICIOS e StartedAt há menos de JANELA_DO_LACO segundos (o laço em curso). Parado por compose stop, ele NÃO volta sozinho (nem
# reiniciando a VPS): sobe à mão com `compose up -d <serviço>` (deploy/vps/README.md)
LIMITE_REINICIOS=${LIMITE_REINICIOS:-5}
JANELA_DO_LACO=${JANELA_DO_LACO:-600}
for servico in assistente-java assistente-java-atendimento; do
    [[ $servico == assistente-java || $atendimento != desligado ]] || continue
    cid=$(cid_do_servico "$servico")
    [[ -n $cid ]] || continue
    reinicios=$(docker inspect -f '{{.RestartCount}}' "$cid" 2>/dev/null || true)
    [[ $reinicios =~ ^[0-9]+$ ]] || continue
    ((reinicios >= LIMITE_REINICIOS)) || continue
    [[ $(saude "$servico") != healthy ]] || continue
    inicio=$(date -d "$(docker inspect -f '{{.State.StartedAt}}' "$cid" 2>/dev/null)" +%s 2>/dev/null || true)
    [[ $inicio =~ ^[0-9]+$ ]] && (($(date +%s) - inicio < JANELA_DO_LACO)) || continue
    if compose stop "$servico" >/dev/null 2>&1; then
        problemas+=("$servico: parado depois de $reinicios reinícios (laço de reinício; veja os logs e suba à mão: compose up -d $servico)")
    else
        problemas+=("$servico: $reinicios reinícios e não consegui parar o serviço")
    fi
done

# A sessão do WhatsApp cai sem derrubar container nenhum: é o caso mais traiçoeiro
conexao=$(curl -s -m 10 "http://127.0.0.1:8080/instance/connectionState/${INSTANCIA:-assistente}" -H "apikey: $CHAVE" \
    | grep -oE '"state":"[^"]*"' | cut -d'"' -f4)
[[ $conexao == open ]] || problemas+=("whatsapp: ${conexao:-sem resposta} (reler o QR no Manager)")

# Webhook ainda na rota antiga (que agora responde 410): a sincronização da subida falhou e as
# mensagens se perdem. Só a URL é comparada; o token dela não vai para o log
webhook=$(curl -s -m 10 "http://127.0.0.1:8080/webhook/find/${INSTANCIA:-assistente}" -H "apikey: $CHAVE" \
    | grep -oE '"url":"[^"]*"' | head -1 | cut -d'"' -f4)
if [[ -n $webhook && $webhook != */webhook/evolution/* ]]; then
    problemas+=("webhook do principal fora da URL nova (POST /api/numeros/{id}/sincronizar-webhook)")
fi

# Laço de conflito (spec 35): duas conexões da mesma sessão se derrubando, com statusCode 440 nos logs da
# Evolution. Só o restart do container da Evolution mata o socket órfão (as sessões ficam no Postgres dela).
# Com 50 ou mais nos últimos 5 min, reinicia, no máximo uma vez a cada 30 min (marca em arquivo).
LIMITE_440=${LIMITE_440:-50}
INTERVALO_RESTART_SEGUNDOS=${INTERVALO_RESTART_SEGUNDOS:-1800}
MARCA_RESTART=${MARCA_RESTART:-/var/backups/assistente/evolution-restart.marca}
# Roda a cada minuto (spec vistoria X4): logo depois de um restart os 440 de antes dele ainda estão na janela de 5 min. A janela passa a começar na marca do
# restart quando ela é mais recente que 5 min: o mesmo conflito não é contado de novo (nem reiniciaria outra vez: o intervalo de 30 min também vale)
agora=$(date +%s)
ultimo=$(cat "$MARCA_RESTART" 2>/dev/null)
# Marca no futuro (relógio da VPS voltou) não vale: senão o restart ficaria travado até ela chegar
[[ $ultimo =~ ^[0-9]+$ ]] && ((ultimo <= agora)) || ultimo=0
janela=5m
if ((ultimo > 0 && agora - ultimo < 300)); then
    janela=$(date -u -d "@$ultimo" +%Y-%m-%dT%H:%M:%SZ)
fi
conflitos=$(compose logs --since "$janela" evolution 2>/dev/null | grep -c 'statusCode: 440')
conflitos=${conflitos:-0}
if ((conflitos >= LIMITE_440)); then
    if ((agora - ultimo >= INTERVALO_RESTART_SEGUNDOS)); then
        if compose restart evolution >/dev/null 2>&1; then
            mkdir -p "$(dirname "$MARCA_RESTART")" && echo "$agora" > "$MARCA_RESTART"
            problemas+=("conflito de sessão: $conflitos erros 440 em 5 min, Evolution reiniciada")
        else
            problemas+=("conflito de sessão: $conflitos erros 440 em 5 min, o restart da Evolution falhou")
        fi
    else
        problemas+=("conflito de sessão: $conflitos erros 440 em 5 min (Evolution reiniciada há $(((agora - ultimo) / 60)) min: sem novo restart antes de 30 min)")
    fi
fi

# Spec U3, D10: o ATENDIMENTO responde a saúde em /saude e a raiz redireciona; o PESSOAL e as imagens antigas só têm o ping em /.
# Vale o /saude 200 ou, na falta dele, o código da raiz: o script novo com a imagem antiga (e o contrário, na volta) passa nos dois sentidos.
codigo_da_saude() {
    local base=$1 codigo
    codigo=$(curl -s -m 10 -o /dev/null -w '%{http_code}' "${base}saude")
    if [[ $codigo != 200 ]]; then
        codigo=$(curl -s -m 10 -o /dev/null -w '%{http_code}' "$base")
        # o ATENDIMENTO novo redireciona a raiz para /admin/ (302): é de pé
        [[ $codigo != 302 ]] || codigo=200
    fi
    printf '%s' "$codigo"
}

# O caminho de fora: Caddy + certificado + assistente-java
if [[ -n $IP ]]; then
    codigo=$(codigo_da_saude "https://$IP/")
    [[ $codigo == 200 ]] || problemas+=("painel https://$IP/: HTTP $codigo")
fi

# O atendimento (D9): marcador inválido, ligado há mais de 24 h sem abrir e, aberto, o domínio de cada endereço
if [[ $atendimento != desligado ]]; then
    read -r palavra data _ < "$PASTA/.atendimento" || true
    if [[ ${palavra:-} != ligado && ${palavra:-} != aberto ]]; then
        problemas+=("atendimento: marcador .atendimento com conteúdo inválido (tratado como ligado)")
    fi
    if [[ $atendimento == ligado ]]; then
        desde=$(date -d "${data:-}" +%s 2>/dev/null || true)
        if [[ ! $desde =~ ^[0-9]+$ ]] || (($(date +%s) - desde > 86400)); then
            problemas+=("atendimento: ligado há mais de 24 h sem abrir (atendimento.sh abrir ou desligar)")
        fi
    else
        enderecos=$(valor ATENDIMENTO_ENDERECO)
        IFS=, read -ra lista <<<"$enderecos"
        for endereco in "${lista[@]}"; do
            endereco=${endereco//[[:space:]]/}
            [[ -n $endereco ]] || continue
            url=$endereco/
            [[ $endereco == http*://* ]] || url=https://$endereco/
            codigo=$(codigo_da_saude "$url")
            [[ $codigo == 200 ]] || problemas+=("atendimento $url: HTTP $codigo")
        done
    fi
fi

if ((${#problemas[@]})); then
    motivo=$(printf '%s\n' "${problemas[@]}")
    echo "$(date '+%F %T') PROBLEMA: ${motivo//$'\n'/; }"
    [[ -n $URL ]] && curl -fsS -m 10 --retry 3 --data-raw "$motivo" "$URL/fail" >/dev/null
    exit 1
fi
[[ -n $URL ]] && curl -fsS -m 10 --retry 3 "$URL" >/dev/null
exit 0
