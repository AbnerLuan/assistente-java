# 19 — Ligar o ATENDIMENTO no Java em produção

## Objetivo

Pôr o perfil ATENDIMENTO (specs 12a a 17) no ar na VPS, como um segundo serviço da pilha do Java, no lugar do
`atendimento` do Python que saiu na troca do PESSOAL (2026-11-22). O domínio do atendimento deixa de responder o `503`
de manutenção (DD13 da 18c) e volta a chegar ao painel e ao `/gateway/retorno`.

O caminho é: ligar sem tráfego público, conferir, abrir. A volta desliga só o atendimento e devolve o `503`. Esta spec
prepara os scripts e o plano. **Ligar e abrir em produção cabem só ao dono**, ou a quem ele autorizar na hora.

Caminhos sem prefixo são do repo Java. `py:` é a extração do Python em `C:\Temp\par11c\python` (commit `2615734`),
só lida. Na VPS: `/opt/assistente-java` (projeto compose `assistente-java`) e `/opt/assistente` (o Python, parado).

**Depende de:** 18c, 18d e 18e mergeadas; troca do PESSOAL feita. Para **ligar** em produção também é preciso ter
mergeadas as 13a, 13b, 14, 15, 16 e 17. Os scripts desta spec podem ser mergeados antes: sem o marcador do
atendimento, nada muda na produção (CA19.9).

**Trava:** nenhum agente roda ssh, toca um `.env` real nem manda WhatsApp. Os CAs são provados por testes de script com
falsos no `PATH` (o padrão do `deploy/tests/falsos.py`), por `docker compose config`, pelo `caddy validate` e pela
homologação na `vps-falsa`.

## O desenho em uma página

| | Hoje (depois da 18c) | Depois da 19 |
|---|---|---|
| Domínio do atendimento | `503` de manutenção | proxy para `atendimento:8000` (o bloco do `py:deploy/Caddyfile`) |
| Serviço | nenhum | `assistente-java-atendimento`: mesma imagem, `PERFIL=ATENDIMENTO`, alias `atendimento` |
| Banco | `assistente_dados_atendimento` parado e intacto | o mesmo volume, montado só nesse serviço |
| Webhook das instâncias `atend-*` | aponta para `http://atendimento:8000/...`, que não resolve | volta a resolver, sem mudar a URL nem o token |
| Transcrição | o `transcritor` do PESSOAL | o mesmo `transcritor`, compartilhado |
| Deploy, monitor e backup | só o PESSOAL | os dois, quando o marcador do atendimento existe |

**Estado do atendimento:** o arquivo `/opt/assistente-java/.atendimento`, com `ligado` ou `aberto`. Sem o arquivo, o
atendimento está desligado. Só o `atendimento.sh` cria, troca e remove o marcador. O `trocar.sh volta` também o
remove (D9).

## Decisões

Tomadas pela recomendação (regra de autonomia, 2026-11-22). O que só o dono decide fica em **DECISÕES DO DONO**.

- **D1. Divisão.** São ~1.300 linhas, em duas entregas abaixo de ~900:

  | Entrega | Branch | Conteúdo | CAs |
  |---|---|---|---|
  | **19a** | `spec-19a-atendimento-scripts` | compose, Caddy, `PrazosDoDesligamento`, `atendimento.sh`, ajustes em `comum.sh`, `atualizar-java.sh`, `trocar.sh`, `monitorar.sh`, `backup.sh`, `restaurar.sh` e `contar.sh`, runbook e testes | CA19.1 a CA19.14 |
  | **19b** | `spec-19b-atendimento-homologacao` | a homologação estendida | CA19.20 a CA19.29 |

  A branch desta spec (`spec-19-ligar-atendimento`) leva só o texto.
- **D2. O serviço `assistente-java-atendimento`** no `deploy/vps/docker-compose.yml`:
  - `image: assistente-java:atual`, `pull_policy: never`, a mesma imagem do PESSOAL. O deploy troca as duas juntas;
  - `profiles: [atendimento-java]`. O nome não é `atendimento` de propósito: o `.env` do Java é cópia do Python e
    traz `COMPOSE_PROFILES=vps,atendimento`. Um profile `atendimento` ligaria o serviço no primeiro `up`;
  - `env_file: .env.atendimento`, **nunca** o `.env` (garantia 8; `py:docker-compose.yml`, serviço `atendimento`);
  - `environment`: `PERFIL=ATENDIMENTO`, `EVOLUTION_URL=http://evolution:8080`,
    `BOT_URL_INTERNA=http://atendimento:8000`, `TRANSCRITOR_URL=http://transcritor:9000`,
    `TZ=America/Sao_Paulo` (como o Python: a hora local gravada depende do fuso do processo) e o `JAVA_TOOL_OPTIONS`
    do PESSOAL (18c, D9);
  - **alias de rede `atendimento`**: a URL dos webhooks das instâncias `atend-*` na Evolution e o Caddyfile do Python
    continuam valendo sem mudança;
  - volume `dados_atendimento:/dados`, external com o nome `assistente_dados_atendimento`. Não monta `dados` nem
    `modelos`. Não publica porta e não entra na rede `proxy`;
  - `stop_grace_period` da D5, `mem_limit: 512m`, `cpus: 1.0`, `restart: unless-stopped`, `logging` `json-file`
    `10m`×`5`;
  - `depends_on`: `evolution` e `transcritor`. O `caddy` **não** depende dele, como no Python: o PESSOAL sobe com o
    atendimento parado;
  - healthcheck: o `HEALTHCHECK` da imagem (`GET /` em `127.0.0.1:8000`), que vale para os dois perfis.
- **D3. `.env.atendimento` do Java.** É cópia do `/opt/assistente/.env.atendimento`, feita pelo dono com
  `install -m 600`. Os scripts nunca o criam nem o editam. As variáveis lidas pelo Java são as do
  `py:deploy/atendimento.env.example` (só nomes):
  - **obrigatórias:** `WEBHOOK_SECRET`, `EVOLUTION_KEY`, `ADMIN_PASSWORD` e `JWT_SECRET`;
  - **do provedor:** `ATENDIMENTO_PROVEDOR`, `ANTHROPIC_API_KEY` (só com `nuvem`), `ATENDIMENTO_LLM_URL`,
    `ATENDIMENTO_LLM_AUTH_CABECALHO`, `ATENDIMENTO_LLM_AUTH_VALOR` e `ATENDIMENTO_LLM_CONCORRENCIA`;
  - **do gateway:** `ATENDIMENTO_LLM_MODO`, `ATENDIMENTO_GATEWAY_URL`, `_CLIENT_ID`, `_CLIENT_SECRET`, `_CHAVE` e
    `_RETORNO_TOKEN`, e `ATENDIMENTO_URL_PUBLICA`;
  - **opcionais:** `PAINEL_MASTER_SECRET`, `PAINEL_OUTRO_URL`, `HC_NUMEROS_URL`, `RETENCAO_MENSAGENS_DIAS` e
    `RETENCAO_PEDIDOS_DIAS`;
  - **sem efeito no Java:** `WHISPER_MODELO` (o transcritor é o compartilhado, D6) e `BOT_URL_INTERNA` (o compose
    manda nele).

  O `WEBHOOK_SECRET` é o mesmo do Python. Por isso o token de cada webhook `atend-*` não muda, e a sincronização da
  subida (spec 07, D9) regrava a mesma URL. Ficam no `.env` do PESSOAL, como hoje: `ATENDIMENTO_ENDERECO` (o Caddy e o
  monitor) e `BACKUP_AGE_RECIPIENT` (o backup).
- **D4. Caddy.** O bloco `{$ATENDIMENTO_ENDERECO:http://atendimento.localhost}` do `deploy/vps/caddy/Caddyfile` passa
  a ter só `import /etc/caddy/estado/atendimento.caddy`. Há duas versões versionadas do miolo:
  - `deploy/vps/caddy/atendimento-fechado.caddy`: o `respond` `503` de hoje, byte a byte;
  - `deploy/vps/caddy/atendimento-aberto.caddy`: o miolo do bloco do `py:deploy/Caddyfile`, byte a byte (`encode`,
    cabeçalhos, `@painel` para `atendimento:8000`, `@retorno` em `/gateway/retorno` com `max_size 64KB` e o `404` no
    resto).

  O estado em uso fica em `/opt/assistente-java/caddy-estado/atendimento.caddy`, fora do git, montado no `caddy` em
  `/etc/caddy/estado:ro`. Cria-o a função `garantir_estado_do_caddy`, do `comum.sh`: se o arquivo não existe, copia o
  fechado. Ela roda antes de qualquer `up` em todos os scripts, porque um `import` de arquivo ausente derrubaria o
  Caddy e, com ele, os sites dos outros projetos.

  Abrir e fechar trocam o arquivo de forma atômica (cópia temporária mais `mv`), rodam `caddy validate` e
  `caddy reload` (`docker compose exec -T caddy`) e não reiniciam o container. Se o `validate` reprovar, o arquivo
  anterior volta e nada é recarregado.
- **D5. Desligamento do ATENDIMENTO** (a pendência da 13b). Hoje o `Agendador` (fase MAX-2100) e os
  `ComandosDoColaborador` (MAX-2200) não têm prazo próprio e caem nos 40 s do
  `spring.lifecycle.timeout-per-shutdown-phase`. No perfil ATENDIMENTO, o pior caso é 25 + 30 + 40 + 40 + 5 = 140 s.
  Isso estoura os 75 s e terminaria num `SIGKILL` no meio de um envio.
  - O `PrazosDoDesligamento` ganha:
    - `PRAZO_AGENDADOR = 20 s`, que são os 15 s de espera dos envios (`espera-envio-no-desligamento`) mais 5 s para
      cancelar e gravar o batimento;
    - `PRAZO_COMANDOS = 5 s`;
    - as duas fases no mapa do `processadorDeCicloDeVida`;
    - `PIOR_CASO_ATENDIMENTO = 25 + 30 + 20 + 5 + 5 = 85 s` (Tomcat e webhook, a fase MAX-1000 com retenção e expurgo,
      agendador, comandos e logs).
  - A subida recusa uma `espera-envio-no-desligamento` maior que `PRAZO_AGENDADOR − 5 s`. A mensagem cita o nome da
    propriedade.
  - O `stop_grace_period` do `assistente-java-atendimento` é de `100s` (`PIOR_CASO_ATENDIMENTO` mais 15 s). O do
    PESSOAL segue em 75 s.
- **D6. Transcritor compartilhado.** O atendimento usa o `transcritor` do PESSOAL (`TRANSCRITOR_URL`). Ele já atende um
  pedido por thread, e a 18c já mede a descarga por ociosidade. Com isso não há um segundo Whisper na memória: no Python
  eram 2g por serviço. O modelo é o do `.env` do PESSOAL (DD19.4).
- **D7. Memória.**

  | Serviço | Limite |
  |---|---|
  | infra comum (`evolution` 1536m, `postgres` 512m, `redis` 256m, `caddy` 128m) | 2432m |
  | `assistente-java` | 512m |
  | `transcritor` | 1536m |
  | `assistente-java-atendimento` | 512m |
  | **Total** | **4992m** (eram 6528m com o Python e os dois perfis) |

  O restante dos 8 GB fica para a Central e para o `desculpa-nao`. Antes de ligar, o `atendimento.sh` lê o
  `MemAvailable` do `/proc/meminfo` e recusa com menos de 768 MB livres. O valor é configurável por
  `ATENDIMENTO_MEMORIA_MIN_MB`. A 19b mede o RSS. Se passar de 80% de 512m, a regra é a da 18c, D9.
- **D8. `deploy/vps/atendimento.sh ligar|conferir|abrir|desligar`.** Usa a mesma trava do deploy
  (`/tmp/assistente-deploy.lock`) e a estrutura `principal "$@"; exit`.
  - **`ligar`** (sem tráfego público; o Caddy segue no `503`):
    1. **Pré-condições, sem mudar nada**, cada uma com o seu motivo:
       - o `.trocado` existe e o `.atendimento` não;
       - a imagem `assistente-java:atual` existe;
       - o `.env.atendimento` existe, com modo 600;
       - `WEBHOOK_SECRET` e `JWT_SECRET` têm 32 bytes ou mais e são **diferentes** dos do `.env`;
       - `ADMIN_PASSWORD` e `EVOLUTION_KEY` estão presentes;
       - não há linha `CENTRAL_*`, `MEU_NUMERO`, `EVOLUTION_INSTANCE` nem `BOT_LID`;
       - `BACKUP_AGE_RECIPIENT` está no `.env` e o `age` está instalado;
       - o volume `assistente_dados_atendimento` existe e nenhum container o usa;
       - o `max(versao)` de `schema_migracao` é 17. A leitura é feita num container descartável, com
         `--network none`, o volume `:ro` e `sqlite3 "file:/dados/memoria.db?immutable=1"`;
       - a memória livre é suficiente (D7);
       - o `docker compose --profile atendimento-java config -q` passa.

       Os valores nunca aparecem: a saída diz só `presente`, `ausente`, `curto` ou `igual ao do PESSOAL`.
    2. **Backup frio cifrado do volume:** `atendimento-pre-ligar-<data>.tar.gz.age` em `/var/backups/assistente`, feito
       com `sqlite3 .backup` no mesmo container descartável e passado pelo `age -r`. O conteúdo aberto nunca toca o
       disco.
    3. **Modos dos números:** imprime a contagem de números por modo, só números agregados, sem telefone nem nome. Se
       algum estiver num modo com IA (fora de `desligado` e `sombra`), recusa sem `--confirmo-modos` (DD19.2).
    4. `garantir_estado_do_caddy` e
       `compose --profile atendimento-java up -d --no-deps assistente-java-atendimento`.
    5. Espera o `healthy` (o mesmo prazo do `esperar_saude`). Também confere que o `webhook/find` de cada instância
       `atend-*` começa com `http://atendimento:8000/webhook/evolution/`. Só a URL é comparada, sem o token.
    6. **Sucesso:** grava `ligado` no `.atendimento` e sai com `0`. **Falha:** mostra 80 linhas de log, faz `stop` e
       `rm` só desse serviço, não cria o marcador e sai com `1` (`ligar desfeito`).
  - **`conferir`** (só leitura, em qualquer estado):
    - a saúde;
    - o `GET /` de dentro do Caddy (`wget http://atendimento:8000/`);
    - o `connectionState` de cada `atend-*` e o webhook;
    - o `contar.sh` do banco do atendimento;
    - as linhas `ERROR` do `log_servidor` desde a subida, só a contagem;
    - a contagem de modos;
    - o estado do Caddy (`fechado` ou `aberto`).

    Sai com `0` quando tudo está bem e com `1` em caso contrário.
  - **`abrir`:** exige `ligado` e um `conferir` verde. Faz a troca atômica para o `aberto` (D4), `validate` e
    `reload`. Confere pelo Caddy, com `Host` = cada endereço do `ATENDIMENTO_ENDERECO`, que `/` dá `200` e que
    `/gateway/retorno` sem token não dá `502`. Grava `aberto`. Se falhar, volta o `fechado`, recarrega e sai com `1`.
  - **`desligar`** (a volta do atendimento): fecha o Caddy primeiro (`fechado`, `validate` e `reload`), depois faz
    `compose stop -t 100 assistente-java-atendimento` e `rm -f` desse serviço, e remove o marcador. O volume fica.
    Sai com `0`, ou com `2` se o container não parar.
  - **Nunca faz:**
    - `down`, `--remove-orphans`, `volume rm` ou `prune`;
    - comando em `/opt/assistente`;
    - `up`, `stop` ou `restart` de `evolution`, `postgres`, `redis`, `caddy`, `assistente-java` ou `transcritor`. O
      Caddy só recebe `exec` de `validate`, `reload` e `wget`;
    - editar `.env`, `.env.atendimento`, `authorized_keys` ou `crontab`, ou imprimir valores deles.
- **D9. Os scripts de hoje passam a cobrir o atendimento**, sempre a partir do marcador. Sem ele, tudo fica byte a
  byte como na 18c e na 18d.
  - **`comum.sh`:** traz `atendimento_estado` (`desligado`, `ligado` ou `aberto`), `garantir_estado_do_caddy` e
    `servicos_java`, que devolve `transcritor assistente-java` mais `assistente-java-atendimento` quando o atendimento
    está ligado. O `compose()` acrescenta `--profile atendimento-java` quando há marcador.
  - **`atualizar-java.sh`:**
    - chama `garantir_estado_do_caddy`;
    - faz o `up`, a espera e o rollback com os `servicos_java`, no mesmo deploy e com as mesmas tags;
    - um atendimento doente volta os três serviços para o `:anterior`, porque a imagem é uma só.

    O CA18.27 continua valendo: o script não cita `caddy`.
  - **`trocar.sh`:**
    - a `ida` recusa com o `.atendimento` presente;
    - a `volta` faz o `down` com `--profile atendimento-java`, põe o `assistente_dados_atendimento` na conferência de
      volumes livres e remove o `.atendimento`;
    - o `up` do Python sobe o `atendimento` dele, pelo `COMPOSE_PROFILES` do `.env` do Python, como hoje. Esse
      atendimento lê o banco no schema 17.
  - **`monitorar.sh`:**
    - `ligado` ou `aberto`: acrescenta o `assistente-java-atendimento` aos serviços conferidos;
    - `aberto`: confere `https://<endereço>/` com `200` para cada item do `ATENDIMENTO_ENDERECO`, como o
      `py:deploy/monitorar.sh`;
    - `ligado` há mais de 24 h sem abrir também é reportado.
  - **`backup.sh`:** com o marcador, faz como o `py:deploy/backup.sh`:
    - `atendimento-<data>.tar.gz.age`, com `sqlite3 .backup` dentro do `assistente-java-atendimento`;
    - `evolution-<data>.sql.gz.age`, cifrado, porque o dump traz mensagens dos clientes;
    - sem a chave ou sem o `age`, falha e pinga `/fail` sem gravar nada aberto.

    **Também sem o marcador:** se houver `BACKUP_AGE_RECIPIENT`, o dump da Evolution sai cifrado. As instâncias
    `atend-*` seguem conectadas desde a troca, e o dump aberto da 18d guarda mensagens de clientes. Essa regressão
    fecha aqui.
  - **`restaurar.sh`:** aceita o `atendimento-*.tar.gz.age` e o `evolution-*.sql.gz.age` com `AGE_IDENTIDADE`, como o
    `py:deploy/restaurar.sh`, e para o serviço certo. O anterior vai para `/dados/anterior-<data>/`.
  - **`contar.sh`:** aceita o serviço como argumento (padrão `assistente-java`).
  - **`.gitignore`:** ganha `.env`, `.env.*`, `.trocado`, `.atendimento` e `caddy-estado/`.
- **D10. Ordem segura em produção** (o dono executa):
  1. as 13a a 17 e a 19a mergeadas, e a 19b verde;
  2. o deploy da 19a com `ESTADO=trocado` e o PESSOAL igual (o CA19.9 em produção);
  3. a cópia do `.env.atendimento` e a conferência da DD19.5;
  4. `atendimento.sh ligar`: o domínio ainda dá `503`;
  5. `atendimento.sh conferir` verde. O serviço não publica porta, então antes de abrir quem confere é o script; o
     painel só é visto depois do passo 6;
  6. `atendimento.sh abrir`;
  7. o teste do dono (DD19.6), o `monitorar.sh` com `0` e o `backup.sh` à mão gerando os dois `.age`.
- **D11. O que se perde e o que se preserva.**
  - **Perde-se:** o que a Evolution tentou entregar ao `atendimento` desde 2026-11-22 (DNS sem resposta). Também o
    que estava pendente no banco: na subida, a queda conta como longa (mais de 10 min), e as respostas pendentes dos
    modos com IA são descartadas, como no Python (`py:deploy/RUNBOOK-atendimento.md`, item 4).
  - **Preserva-se:** o banco, os números, as sessões `atend-*` na Evolution (sem QR novo) e a idempotência pelo
    `wa_msg_id`.

## DECISÕES DO DONO

Todas bloqueiam só a execução em produção, não a escrita da 19a e da 19b.

- **DD19.1. Quem liga e quando.** Ligar e abrir não derrubam o PESSOAL nem os outros sites: há só um `caddy reload`.
  - **Recomendação:** o dono roda o `ligar` e o `abrir`, ou autoriza na hora, fora do horário comercial da empresa,
    logo depois do merge da 17.
- **DD19.2. Modos dos números na primeira subida.** Entre o `ligar` e o `abrir`, o agendador já responde aos clientes
  nos modos com IA.
  - **Recomendação:** se o `ligar` listar algum número fora de `sombra` e `desligado`, ligar mesmo assim com
    `--confirmo-modos` só se o dono souber que a empresa espera a IA. Se não, ligar, abrir e pôr os números em
    `sombra` pelo painel antes de avisar a empresa.
- **DD19.3. Memória.**
  - **Recomendação:** 512m, os mesmos parâmetros da JVM do PESSOAL e o piso de 768 MB livres antes de ligar.
  - Se a VPS apertar, a primeira alavanca é o `WHISPER_MODELO=small` no `.env` do PESSOAL, que vale para os dois
    perfis.
- **DD19.4. Modelo do transcritor compartilhado.** No Python, o atendimento usava o `small`. Agora usa o modelo do
  PESSOAL (`large-v3-turbo`).
  - **Recomendação:** manter o compartilhado. Trocar só se a fila de áudios ficar perceptível.
- **DD19.5. Credenciais e o `.env.atendimento`.** O dono:
  - copia o arquivo com `install -m 600`;
  - confirma com a empresa que o IP da VPS segue liberado no gateway e que o token de retorno e a URL pública são os
    mesmos;
  - confirma que guarda a chave privada do `age` fora da VPS.
- **DD19.6. Teste do dono** (como a DD8 da 18c). Nenhum agente manda mensagem real. Depois do `abrir`, o dono:
  - manda, de um celular, uma mensagem a um número do atendimento em `sombra`;
  - confere a conversa no painel do atendimento, a sugestão (se o provedor estiver configurado) e o `/admin/logs`;
  - faz o "Testar integração";
  - faz o mesmo depois de um `desligar` seguido de `ligar` e `abrir`.
- **DD19.7. A volta do atendimento é o `503`, não o Python.** O `atendimento` do Python dividia a pilha com a
  Evolution, que agora é do Java. Voltar só o atendimento para o Python exigiria uma terceira pilha.
  - **Recomendação:** aceitar. A volta total para o Python continua sendo o `trocar.sh volta`, que leva os dois
    perfis.

## Escopo

**19a:**
- No `deploy/vps/docker-compose.yml`: o serviço `assistente-java-atendimento` e o volume `dados_atendimento` external
  (D2). No serviço `caddy`: a montagem `./caddy-estado:/etc/caddy/estado:ro` (D4).
- `deploy/vps/caddy/Caddyfile` (o bloco do atendimento com `import`), `atendimento-fechado.caddy` e
  `atendimento-aberto.caddy` (D4).
- No `nucleo/PrazosDoDesligamento.java`: `PRAZO_AGENDADOR`, `PRAZO_COMANDOS`, `PIOR_CASO_ATENDIMENTO`, as fases no
  mapa e a recusa da subida (D5).
- `deploy/vps/atendimento.sh` (D8).
- Ajustes em `comum.sh`, `atualizar-java.sh`, `trocar.sh`, `monitorar.sh`, `backup.sh`, `restaurar.sh`, `contar.sh`
  e `.gitignore` (D9).
- `deploy/vps/README.md`: a seção "Atendimento", com a ordem da D10, a volta, as proibições e o item 4 do runbook do
  Python.
- `deploy/tests/` com os testes da 19a.

**19b:**
- `deploy/homologacao/`:
  - a pilha Python com `COMPOSE_PROFILES=vps,atendimento` e um `atendimento.homolog.env` sintético;
  - o banco sintético do atendimento no schema 17, com números `atend-*` na Evolution falsa;
  - os passos novos do `verificar.py`.

## Fora do escopo

- Código de ATENDIMENTO além do `PrazosDoDesligamento` (as specs 12a a 17 são donas dele).
- Rodar a VPS, copiar o `.env.atendimento`, mexer em DNS, credencial do gateway ou número.
- Migração ou mudança de schema. O banco do atendimento fica na 17.
- Voltar só o atendimento para o Python (DD19.7). Mudar a versão da Evolution ou do Caddy. Separar o atendimento em
  outra VPS.
- Apagar dados da Evolution ou do volume do atendimento.

## Arquivos e interfaces

- **`deploy/vps/atendimento.sh ligar [--confirmo-modos] | conferir | abrir | desligar`:**
  - lê `ASSISTENTE_JAVA_PASTA`, `DEPLOY_TENTATIVAS`, `DEPLOY_INTERVALO`, `ATENDIMENTO_MEMORIA_MIN_MB` e
    `BACKUP_DESTINO`;
  - sai com `0`; com `1`, quando recusa ou desfaz; com `2`, quando o `desligar` não para o container.
- **Marcador:** `/opt/assistente-java/.atendimento`, com `ligado` ou `aberto`, a data e o SHA.
- **Estado do Caddy:** `/opt/assistente-java/caddy-estado/atendimento.caddy`, cópia de um dos dois arquivos
  versionados.
- **Compose:** o serviço `assistente-java-atendimento`, o profile `atendimento-java`, o alias `atendimento` e o volume
  `assistente_dados_atendimento` (external).
- **Java:** `PrazosDoDesligamento.PRAZO_AGENDADOR`, `PRAZO_COMANDOS` e `PIOR_CASO_ATENDIMENTO`.
- **Backups novos:** `atendimento-<data>.tar.gz.age`, `atendimento-pre-ligar-<data>.tar.gz.age` e
  `evolution-<data>.sql.gz.age`, no mesmo destino e com os mesmos 14 dias. O `baixar-backup.ps1` já baixa esses nomes.
- **Portas:** nenhuma nova. A homologação usa as 19880 e 19881 da 18e, com `Host` = `atendimento.homolog`.
- **Não há** migração nem tabela nova.

## Critérios de aceite

### 19a (testes de script com falsos, `docker compose config` e `caddy validate`)

- **CA19.1 Compose** (D2, D7). Com `docker compose config` e `.env` e `.env.atendimento` sintéticos:
  - **sem o profile:** os serviços são os seis da 18c;
  - **com `--profile atendimento-java`:** são sete;
  - **o `assistente-java-atendimento`:**
    - tem `PERFIL=ATENDIMENTO`, `BOT_URL_INTERNA=http://atendimento:8000`, `TZ=America/Sao_Paulo`, o alias
      `atendimento`, `env_file` só `.env.atendimento`, `mem_limit` 512m e `pull_policy: never`;
    - monta só o `dados_atendimento` (`assistente_dados_atendimento`), não publica porta e não está na `proxy`;
  - **o `assistente-java`:** não recebe nenhuma variável que só existe no `.env.atendimento`, e vice-versa
    (garantia 8);
  - **o `caddy`:** não tem `depends_on` do atendimento;
  - **memória:** a soma dos `mem_limit` com o profile é 4992m.
- **CA19.2 Desligamento** (D5).
  - Num contexto do perfil ATENDIMENTO, todo `SmartLifecycle` está numa fase com prazo explícito no
    `PrazosDoDesligamento`.
  - O `PIOR_CASO_ATENDIMENTO` é a soma dos prazos dessas fases (85 s).
  - O teste de compose confere `stop_grace_period ≥ PIOR_CASO_ATENDIMENTO + 10 s`, lido da constante.
  - Com `espera-envio-no-desligamento=16s`, a subida falha citando o nome da propriedade.
  - O PESSOAL não muda: o `PIOR_CASO` segue em 60 s e o CA18.22 segue verde.
- **CA19.3 Caddy** (D4).
  - O `atendimento-fechado.caddy` é byte a byte o `respond` de hoje. O `atendimento-aberto.caddy` é byte a byte o
    miolo do bloco do `py:deploy/Caddyfile`.
  - O Caddyfile difere do de hoje só no `import` do bloco do atendimento.
  - Com Docker, o `caddy validate` passa com cada um dos dois.
- **CA19.4 `ligar`: recusas** (D8). Cada pré-condição reprovada recusa com `1`, antes de qualquer `up`, sem backup e sem
  marcador, com o `.env` e o `.env.atendimento` no mesmo hash:
  - o `.trocado` ausente;
  - o `.atendimento` presente;
  - o `.env.atendimento` ausente ou com modo 644;
  - o `WEBHOOK_SECRET` curto ou igual ao do `.env`;
  - o `JWT_SECRET` igual ao do `.env`;
  - uma linha `CENTRAL_URL`;
  - sem `BACKUP_AGE_RECIPIENT` ou sem o `age`;
  - o volume ausente, ou em uso por um container;
  - schema 16 ou 18;
  - pouca memória;
  - compose inválido;
  - um número em modo com IA sem `--confirmo-modos`.

  A saída nunca contém os valores sintéticos dos segredos.
- **CA19.5 `ligar`: caminho feliz e desfeito** (D8).
  - **Ordem:** pré-condições, backup `.age` (o falso do `age` recebe o conteúdo pelo stdin e nada aberto vai para o
    destino), modos, `garantir_estado_do_caddy`, `up -d --no-deps assistente-java-atendimento` com o profile, saúde
    e webhooks, marcador `ligado`.
  - O estado do Caddy segue `fechado`.
  - Com o serviço que nunca fica `healthy`, ou com um webhook `atend-*` fora da URL: `stop` e `rm` só desse
    serviço, sem marcador, com `1`.
- **CA19.6 `abrir` e `desligar`** (D4, D8).
  - **`abrir`:** troca o estado para o `aberto` de forma atômica, roda `validate` e depois `reload`, e grava `aberto`.
    Com o `validate` reprovado, o arquivo volta a ser o `fechado`, não há `reload` e sai com `1`. Recusa sem `ligado`.
  - **`desligar`:** fecha o Caddy antes do `stop -t 100`, remove o marcador e mantém o volume. Um container que não para
    dá `2`.
  - **Nunca:** em nenhum subcomando, o registro do `docker` tem `down`, `--remove-orphans`, `volume rm`, `prune` ou
    `up`, `stop` ou `restart` dos outros seis serviços.
- **CA19.7 `conferir`** (D8). Só leitura: o registro tem só `inspect`, `ps`, `exec` e o `curl` da Evolution. Sai com
  `0` com tudo bem. Um `atend-*` em `close`, `ERROR` no `log_servidor` ou o serviço `unhealthy` dão `1`, cada um com o
  seu motivo.
- **CA19.8 `garantir_estado_do_caddy`** (D4). Sem o arquivo, cria o `fechado`. Com o `aberto` presente, não mexe nele.
  `atualizar-java.sh`, `trocar.sh` e `atendimento.sh` a chamam antes de qualquer `up`.
- **CA19.9 Sem marcador, nada muda** (D9). Com os falsos da 18c e da 18d, sem o `.atendimento`, os registros de
  `docker`, `git`, `curl` e `crontab` do `atualizar-java.sh`, do `trocar.sh`, do `monitorar.sh` e do `backup.sh` são
  iguais aos de antes da 19a. A única exceção é o dump `.age` da Evolution quando há `BACKUP_AGE_RECIPIENT`
  (CA19.12). Os CA18.26 a CA18.35 seguem verdes.
- **CA19.10 Deploy com o atendimento ligado** (D9).
  - **Saudável:** `up -d --no-deps transcritor assistente-java assistente-java-atendimento` com o profile.
  - **Atendimento doente:** rollback dos três para o `:anterior`, com `1`.
  - **Nunca:** o script cita `caddy`.
- **CA19.11 `trocar.sh` com o atendimento** (D9).
  - A `ida` recusa com o `.atendimento` presente.
  - A `volta` com o atendimento ligado:
    - faz o `down` com `--profile atendimento-java`;
    - confere que o `assistente_dados_atendimento` está livre;
    - remove o `.atendimento` e sobe o Python com o `atendimento` dele.
  - Com um container ainda usando o `assistente_dados_atendimento`, a `volta` para antes do `up` do Python.
- **CA19.12 Monitor e backup** (D9).
  - **`monitorar.sh`:**
    - `ligado`: confere o serviço, mas não o domínio;
    - `aberto`: confere cada endereço da lista (um `502` é reportado);
    - `ligado` há mais de 24 h é reportado.
  - **`backup.sh`:**
    - com o marcador, gera `atendimento-*.tar.gz.age` e `evolution-*.sql.gz.age`;
    - sem a chave, falha e pinga `/fail` sem nenhum arquivo aberto do atendimento nem da Evolution;
    - sem o marcador e com `BACKUP_AGE_RECIPIENT`, a Evolution sai `.age`.
- **CA19.13 Restauração e contagem** (D9).
  - O `restaurar.sh` com `atendimento-*.tar.gz.age` e `AGE_IDENTIDADE` para só o `assistente-java-atendimento`,
    guarda o anterior e mostra as contagens. Sem `AGE_IDENTIDADE`, recusa.
  - O `contar.sh assistente-java-atendimento` dá o JSON do `py:deploy/contar.py` num banco sintético do atendimento.
- **CA19.14 Runbook** (D10). Um teste de texto confere que o `deploy/vps/README.md` tem:
  - a cópia do `.env.atendimento` com `install -m 600`;
  - os quatro subcomandos, na ordem da D10;
  - a volta (`desligar`), a volta total (`trocar.sh volta`) e a DD19.6;
  - as proibições: `down -v`, `volume rm`, editar o `caddy-estado/` à mão e `up` do serviço sem o `atendimento.sh`.

### 19b (homologação, pelo `verificar.py` dentro da `vps-falsa`)

- **CA19.20 Volume reaproveitado.** Antes da ida, o `atendimento` do Python grava uma conversa num número `atend-a`.
  Depois da ida do PESSOAL, o domínio do atendimento dá `503`, e o volume tem o mesmo SHA-256. Depois do `ligar`, o
  Java do atendimento lista essa conversa pela API, com uma sessão do atendimento.
- **CA19.21 Sem tráfego público até abrir.**
  - Com `ligado`, o `atendimento.homolog` pelo Caddy segue dando `503`.
  - A Evolution falsa posta no `http://atendimento:8000/webhook/evolution/atend-a/<token>` (o mesmo de antes da ida) e
    recebe `200 {"ok": true}`.
  - O mesmo caminho com o token do PESSOAL dá a resposta do Python para token errado.
- **CA19.22 Abrir.** Pelo Caddy, no `atendimento.homolog`:
  - `/` dá `200`, e `/admin/` dá o HTML;
  - `/api/status` sem token dá `401`;
  - `/webhook/...` dá `404`;
  - `/gateway/retorno` sem token dá a resposta do Java, e não `502`. Um corpo de 65 KB é barrado pelo Caddy;
  - os cabeçalhos são os do Python.

  O PESSOAL não pisca: uma sonda no host do painel a cada 200 ms não vê nenhuma falha durante o `reload`.
- **CA19.23 Separação.**
  - O token de uma sessão do painel do atendimento dá `401` no painel do PESSOAL, e vice-versa.
  - O passe (spec 09) funciona nos dois sentidos com o `PAINEL_MASTER_SECRET` sintético.
  - O PESSOAL não sincroniza webhook de `atend-*`, e o atendimento não sincroniza o do principal.
- **CA19.24 Desligar e religar.**
  - O `desligar` devolve o `503`, o volume fica com o conteúdo e o PESSOAL segue `healthy`.
  - Um novo `ligar` e `abrir` funciona.
- **CA19.25 Volta total.**
  - Com o atendimento `aberto`, a mensagem gravada pelo Java do atendimento aparece no `atendimento` do Python depois
    do `trocar.sh volta`, sem "banco mais novo".
  - Uma nova `ida` volta com o atendimento desligado (`503`).
- **CA19.26 Desligamento real.**
  - Com um pedido do agendador em envio (`sendText` atrasado em 10 s), o `stop` do `assistente-java-atendimento`
    termina em menos de 100 s, com saída diferente de `137`.
  - O pedido termina enviado ou `interrompido`, nunca duplicado, e o batimento é gravado.
- **CA19.27 Logs sem segredo.** Depois do roteiro, nem `docker compose logs`, nem o `log_servidor` dos dois bancos,
  nem a saída dos scripts contêm os valores sintéticos do `.env.atendimento`:
  - `WEBHOOK_SECRET`, `JWT_SECRET`, `ADMIN_PASSWORD`, `PAINEL_MASTER_SECRET`, `ATENDIMENTO_LLM_AUTH_VALOR`;
  - os quatro `ATENDIMENTO_GATEWAY_*` secretos e `HC_NUMEROS_URL`;
  - os tokens dos webhooks `atend-*`.
- **CA19.28 Memória e transcrição.**
  - O RSS dos três serviços Java e do transcritor é registrado parado, depois do roteiro e depois da descarga ociosa.
    O atendimento fica abaixo de 80% de 512m.
  - Um áudio num número `atend-*` vira a transcrição roteirizada pelo transcritor compartilhado.
- **CA19.29 Backup cifrado ponta a ponta.**
  - O `backup.sh` com o atendimento ligado gera os dois `.age`.
  - Com a identidade sintética, o `.age` do atendimento abre num `memoria.db` com `PRAGMA integrity_check` = `ok`.
  - O `restaurar.sh` desse arquivo devolve as mesmas contagens.

## Testes exigidos

- **`deploy/tests/` (pytest, sem Docker, no job `backend` e na `scripts/suite.py tudo`):** os CA19.1 (a parte de
  texto), CA19.4 a CA19.14. Os falsos são os do `falsos.py` e do `falsos18d.py`, mais os do `age`, do `sqlite3` e do
  `/proc/meminfo` (por variável). Os scripts rodam com `bash` real, em pastas temporárias.
- **Java (JUnit, `nucleo`):** o CA19.2, com um contexto do perfil ATENDIMENTO que lista os `SmartLifecycle` e as
  fases, e o teste da recusa da propriedade.
- **Com Docker:** `docker compose config` (CA19.1) e `caddy validate` (CA19.3).
- **19b:** o `verificar.py` roda os CA18.40 a CA18.53 e os CA19.20 a CA19.29, e imprime a matriz com o tempo de cada
  um.
- **Casos de quebra:**
  - um `.env.atendimento` com CRLF ou com aspas;
  - um `WEBHOOK_SECRET` com 31 bytes;
  - um volume em uso por um container órfão;
  - o `age` que falha no meio (nenhum `.parcial` fica);
  - o `caddy reload` que falha depois de um `validate` verde (o arquivo e a config voltam ao `fechado`);
  - o marcador com conteúdo inválido (tratado como `ligado`, e o `monitorar.sh` avisa);
  - a trava ocupada;
  - o `git reset` no meio do `atendimento.sh` (`principal "$@"; exit`);
  - o `caddy-estado/` apagado com o Caddy parado (o próximo `up` recria o `fechado`).

## Verificação ponta a ponta

- **Suíte:** `python scripts/suite.py tudo` verde (Maven, transcritor e `deploy/tests/`), e o CI do PR com o `pronto`
  verde.
- **Homologação (19b):** `conferir.py`, `preparar.py`, `docker compose -f deploy/homologacao/vps-falsa.yml up -d`,
  `docker exec vps-falsa python3 /homolog/verificar.py` com a matriz toda verde, as screenshots do painel do
  atendimento (login, Números, Integração) em `deploy/homologacao/evidencias/` e a limpeza só do prefixo `homolog`.
- **Depois do merge da 19a (deploy real, sem marcador):** `ESTADO=trocado`, o smoke verde e o `docker compose ps`
  igual ao de antes. O `caddy-estado/atendimento.caddy` existe com o `fechado`, e o domínio segue em `503`.
- **Ligar (dono, D10):** `ligar`, `conferir` com `0`, `abrir`; o `monitorar.sh` com `0`; o `backup.sh` com os dois
  `.age`; a DD19.6. Depois, `docker stats --no-stream` mostra o atendimento abaixo de 80% de 512m, e o
  `MemAvailable` segue acima de 768 MB.
- **Evidência de pronto:** a saída da suíte, a matriz CA → teste, a matriz do `verificar.py`, as screenshots e a seção
  "19" no `docs/poc-medicao.md`.

## Plano de volta

- **Atendimento com problema** (`conferir` vermelho, `monitorar.sh` falhando por causa dele, resposta errada no teste
  do dono, decisão do dono): `atendimento.sh desligar`. O domínio volta ao `503`, o PESSOAL não é tocado e o volume
  fica.
- **Deploy ruim com o atendimento ligado:** o `atualizar-java.sh` volta os três serviços para o `:anterior` sozinho
  (CA19.10).
- **Banco do atendimento danificado:** `desligar`, depois `restaurar.sh` com o `atendimento-pre-ligar-*.tar.gz.age` ou
  com o diário e `AGE_IDENTIDADE` (a chave privada vem para a VPS só durante a restauração e sai com `shred -u`), e
  `ligar` de novo. O que entrou depois do backup se perde: anote a hora.
- **Volta total para o Python:** `trocar.sh volta` (CA19.11), que leva o PESSOAL e o atendimento.
