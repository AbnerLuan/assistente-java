# 18c — Imagem, deploy e troca do PESSOAL (o Java dono da pilha da VPS)

## Objetivo

Tirar o Python da VPS e pôr o Java no lugar dele para o perfil PESSOAL:

- a imagem é construída no GitHub Actions e publicada no GHCR privado;
- o repo Java passa a ser dono da pilha inteira da VPS (Evolution, Postgres, Redis, Caddy, o Java e o transcritor),
  reaproveitando os volumes de hoje;
- antes da troca, o deploy só baixa as imagens; depois dela, atualiza o Java com conferência de saúde e rollback;
- a troca (`trocar.sh ida`) e a volta (`trocar.sh volta`) são executadas pelo dono, ou com a autorização explícita
  dele na hora.

Esta spec só prepara e descreve o plano.

Caminhos sem prefixo são do repo Java (`C:\Git\pessoal\assistente-java`, remoto privado `AbnerLuan/assistente-java`).
`py:` indica o repo Python, lido na `origin/main` (`2615734`), **só para consulta**: nenhum PR é aberto lá. Na VPS, o
Python fica em `/opt/assistente` e o Java em `/opt/assistente-java`.

**Desenho do dono (2026-11-21), que substitui o da primeira versão desta spec:**

- **O ATENDIMENTO:** o Python sai da VPS, e o `atendimento` da empresa fica fora do ar até as specs 13a a 17 (o dono
  aceita).
- **O que sumiu:** a Parte P (o PR no Python), o `migrador`, o `python-ref`, o período de observação (DD6 e DD7) e tudo
  o que só existia para conviver com o Python.
- **O schema:** fica congelado na versão 17, a da produção. O Java só confere a versão (18b, D4).

**Depende de:** 18a (a esteira de testes: os jobs `mudancas`, `conferir`, `backend`, `imagem` e `pronto`, os CAs
CA18.60 a CA18.67 e o `scripts/ci_conferir.py`) e 18b (o código do corte).

**Trava:** nenhum agente roda ssh, toca um `.env` real, manda WhatsApp ou mexe no repo Python. Os CAs são provados por
testes de script com `docker`, `git`, `curl`, `crontab` e `date` falsos no `PATH`, por `docker compose config` e pela
homologação local em redes Docker `internal`.

## O desenho em uma página

**Hoje, na VPS:** o projeto do compose do Python se chama `assistente` (o nome da pasta `/opt/assistente`). Nem o
`py:docker-compose.yml` nem o `py:.env.example` definem `name:` ou `COMPOSE_PROJECT_NAME`. Por isso os volumes e a rede
padrão têm o prefixo `assistente_`.

**Volumes reaproveitados**, declarados `external` com o nome real. O nome é confirmado na VPS pelo `docker volume ls`
antes da troca (CA18.30).

| Volume no compose do Python | Nome real na VPS | No compose do Java |
|---|---|---|
| `dados` (banco do PESSOAL) | `assistente_dados` | `dados`, external |
| `evolution_data` | `assistente_evolution_data` | external |
| `evolution_store` | `assistente_evolution_store` | external |
| `postgres_data` | `assistente_postgres_data` | external |
| `redis_data` | `assistente_redis_data` | external |
| `modelos` (Whisper já baixado) | `assistente_modelos` | external |
| `caddy_data` (certificados) | `assistente_caddy_data` | external |
| `caddy_config` | `assistente_caddy_config` | external |
| `dados_atendimento` | `assistente_dados_atendimento` | **não é montado**: fica parado, intacto |

A rede `proxy` (external, criada à mão) continua a mesma.

**Dois estados**, marcados pelo arquivo `/opt/assistente-java/.trocado`:

| | Sem o marcador (antes da troca) | Com o marcador (depois da troca) |
|---|---|---|
| Quem atende | a pilha do Python, em `/opt/assistente` | a pilha do Java, em `/opt/assistente-java` |
| Merge no Java faz | `git reset` e `pull` das imagens; **não sobe nada** | `pull`, `up` do `assistente-java`, saúde e rollback |
| Merge no Python faz | o deploy de hoje | **nada**: a chave do CI do Python é desligada na ida |
| Cron do monitor e do backup | os do Python | os do Java |
| Pilha do Python | de pé | parada (`down` sem `-v`), com a pasta e as imagens guardadas para a volta |

**Imagens** (GHCR privado, tag pelo SHA do commit e `latest`):

- `ghcr.io/abnerluan/assistente-java:<sha>`;
- `ghcr.io/abnerluan/assistente-java-transcritor:<sha>`.

Na VPS, o script retagueia para os nomes locais `assistente-java:atual` e `:anterior` e
`assistente-transcritor:atual` e `:anterior`, como o `assistente:latest` e `:anterior` do Python. O compose usa só os
nomes locais, com `pull_policy: never`.

## Decisões

Tomadas pela recomendação (regra de autonomia, 2026-11-21). O que só o dono decide está em **DECISÕES DO DONO**.

- **D1. Divisão por tamanho.** O conjunto passa de 1.900 linhas. São três entregas, cada uma abaixo de ~900:

  | Entrega | Branch | Conteúdo | Linhas | CAs |
  |---|---|---|---|---|
  | **18c** | `spec-18c-imagem-deploy-troca` | `Dockerfile`, `transcritor/Dockerfile` e descarga por ociosidade, job `publicar`, compose da pilha, Caddyfile e site, `atualizar-java.sh` e `comum.sh`, job `deploy` com smoke, memória | ~760 | CA18.20 a CA18.29 |
  | **18d** | `spec-18d-troca-operacao` | `trocar.sh`, `monitorar.sh`, `backup.sh`, `restaurar.sh`, `contar.sh` e o runbook | ~600 | CA18.30 a CA18.36 |
  | **18e** | `spec-18e-homologacao-pessoal` | a homologação local | ~650 | CA18.40 a CA18.53 |

  A 18d depende da 18c, a 18e das duas, e a troca das três. Este arquivo descreve as três. A faixa CA18.60 a CA18.67
  é da 18a.
- **D2. `Dockerfile` do Java**, construído **só no Actions** (job `publicar`, D4). A VPS nunca constrói.
  1. **Estágio `painel`:** `node:24-slim`, com o `frontend/` do repo Python no commit de `deploy/painel-ref` (D3),
     recebido pelo contexto nomeado `painel`. Roda o `npm ci --no-audit --no-fund` e o `npx ng build` do
     `py:Dockerfile:5-10`.
  2. **Estágio `build`:** `eclipse-temurin:25-jdk`, com `./mvnw -q -B package -DskipTests` e cache do `~/.m2`. Os
     testes já rodaram no job `backend`.
  3. **Final:** `eclipse-temurin:25-jre`.
     - **Usuário:** `app` com uid 1000, o mesmo do Python, para o `assistente_dados` servir sem `chown`. A base Ubuntu
       24.04 já traz o usuário `ubuntu` com uid 1000: ele é removido antes do `useradd`.
     - **Pacotes:** `curl` (healthcheck) e `sqlite3` (backup e contagem, 18d), com `--no-install-recommends`.
     - **Conteúdo:** `/app/static` (o painel) e `/app/docs`, com `guia.md`, `guia-atendimento.md` e
       `contrato-gateway-empresa.md`, que vêm do contexto nomeado `guias` (o `docs/` do mesmo commit). Fecha a
       pendência da spec 05.
     - **Ambiente:** `MEMORIA_DB=/dados/memoria.db`, `DOCS_DIR=/app/docs`, `PAINEL_DIR=/app/static`, `SERVER_PORT=8000`
       e `JAVA_TOOL_OPTIONS` da D9.
     - **Healthcheck:** `HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 CMD curl -fsS -m 4
       http://127.0.0.1:8000/`.
     - **Entrada:** `ENTRYPOINT ["java", "-jar", "/app/assistente.jar"]`, em forma exec, com o `java` como PID 1.
     - **Labels:** `org.opencontainers.image.revision` (SHA do Java), `br.com.confirmia.painel-ref` e
       `br.com.confirmia.schema` (= `VERSAO_DO_SCHEMA`, 17).
     - Sem JDK, Maven, Node nem Python.
- **D3. `deploy/painel-ref`.** O arquivo tem o SHA completo de um commit da `main` do Python. O valor inicial é o SHA
  completo de `2615734`.
  - O job `publicar` faz `actions/checkout` de `AbnerLuan/assistente-py` nesse commit, com `sparse-checkout`
    (`frontend/` e `docs/`). A chave de leitura vem do secret `PYTHON_REPO_KEY` (DD11).
  - Mudar o painel do PESSOAL é um PR no Java que troca esse SHA.
  - Os PRs do Java constroem a imagem com o mesmo checkout (job `imagem` da 18a). Se o secret não estiver disponível,
    usam o stub sintético `deploy/ci/painel-stub/`: um `index.html` e os três guias sintéticos. Assim o PR continua
    verde.
- **D4. Job `publicar`** (no push da `main`, depois do `conferir` e do `backend`, nas mesmas condições do `deploy` do
  Python; também no `workflow_dispatch`):
  1. **Build:** constrói as duas imagens com `docker/build-push-action` e cache `gha`.
  2. **Prova no CI, antes de publicar:**
     - sobe o Java num container, sem rede externa, contra um SQLite sintético criado a partir de
       `src/test/resources/banco/schema-python.sql` (só lido, nunca editado), com segredos aleatórios e as quatro
       `--assistente.{numeros,lembretes,central,expurgo}.tarefas-de-fundo=false`;
     - exige `healthy` em 120 s, `GET /` igual a `{"status":"ok"}`, `GET /admin/` com `200` e HTML e `GET /api/eu`
       sem token com `401`;
     - faz `docker stop` em até 75 s, com saída diferente de `137`;
     - o transcritor também fica `healthy` no `/saude`.
  3. **Publicação:** só com a prova verde, faz `push` para o GHCR com as tags `<sha>` e `latest`, usando o
     `GITHUB_TOKEN` com `packages: write`. Nos pacotes privados, só o repo tem acesso.
  4. O `deploy` depende do `publicar`.
- **D5. A pilha do Java: `deploy/vps/docker-compose.yml`** (em `/opt/assistente-java`, projeto `assistente-java`).
  - **`evolution`, `postgres` e `redis`:** a mesma imagem, o mesmo `command`, o mesmo `healthcheck`, o mesmo
    `mem_limit` e o mesmo bloco `environment` do `py:docker-compose.yml`. Um teste confere, chave por chave, contra a
    cópia de referência em `deploy/vps/referencia/docker-compose.python.yml`, que é o arquivo do `2615734`. Mudam só os
    volumes, agora `external`. A porta da Evolution continua `${EVOLUTION_PORTA:-8080}:8080`; o `.env` de produção a
    deixa em `127.0.0.1:8080`, como hoje.
  - **`caddy`:**
    - imagem, portas `80`, `443` e `443/udp`, `mem_limit` de 128m e o mesmo `command`;
    - os volumes `./deploy:/etc/caddy/deploy:ro` (aqui, `deploy/vps/caddy/`), `/opt/caddy-sites:/etc/caddy/sites:ro`,
      `caddy_data` e `caddy_config`;
    - as redes `default` e `proxy`, com `depends_on` do `assistente-java`.
  - **`assistente-java`:**
    - `image: assistente-java:atual` e `pull_policy: never`;
    - `env_file: .env`, o `.env` do Java (D12);
    - `EVOLUTION_URL=http://evolution:8080`, `BOT_URL_INTERNA=http://assistente:8000` e
      `TRANSCRITOR_URL=http://transcritor:9000`;
    - **alias de rede `assistente`**: o Caddyfile, o `BOT_URL_INTERNA` e a URL dos webhooks na Evolution não mudam;
    - volume `dados` (`assistente_dados`) e nenhuma porta;
    - `stop_grace_period: 75s` (o `PIOR_CASO` da 18b, 60 s, mais 15 s);
    - `mem_limit` e `JAVA_TOOL_OPTIONS` da D9;
    - `logging` `json-file` com `10m` e `5`;
    - `depends_on`: `evolution` e `transcritor`.
  - **`transcritor`:** D8.
  - **Fora:** `atendimento`, `migrador` e qualquer serviço Python.
- **D6. Caddyfile do Java** (`deploy/vps/caddy/Caddyfile`). É o `py:deploy/Caddyfile` com uma única mudança: o site do
  `ATENDIMENTO_ENDERECO` responde `503` com um texto curto de manutenção, no lugar do `reverse_proxy atendimento:8000`.
  - Assim o domínio mantém o certificado e não dá `502`.
  - Continuam iguais: o `default_sni`, o bloco do painel (`@painel` para `assistente:8000`, `tls` com o perfil
    `shortlived`, os cabeçalhos), o site da spec 44 (`root * /etc/caddy/deploy/site`) e o
    `import /etc/caddy/sites/*.caddy`.
  - O `deploy/vps/caddy/site/index.html` é cópia do `py:deploy/site/index.html`.
  - Um teste confere que o Caddyfile difere do de referência só nesse bloco, e que o `index.html` tem o mesmo SHA-256.
  - O `/gateway/retorno` some junto com o atendimento.
- **D7. Desligamento:** o `stop_grace_period` do Java é 75 s (D5). O CA18.22 o compara com o `PIOR_CASO` da 18b.
- **D8. Transcritor** (decisão do dono da spec 10: o transcritor sobe na VPS).
  - **Imagem:** `transcritor/Dockerfile`, com `python:3.13-slim`, as versões fixadas da spec 10, uid 1000,
    `HF_HOME=/modelos`, porta 9000 e `HEALTHCHECK` no `GET /saude`.
  - **Serviço:** só a rede `default`, sem porta, sem `env_file` e fora do Caddy. O ambiente vem por interpolação:
    `WHISPER_MODELO=${WHISPER_MODELO:-large-v3-turbo}`, `WHISPER_DEVICE`, `WHISPER_COMPUTE` e
    `WHISPER_OCIOSO_S=${WHISPER_OCIOSO_S:-600}`. Assim nenhum segredo entra.
  - **Descarga por ociosidade** (barata: ~30 linhas no `transcritor/servidor.py`):
    - depois de `WHISPER_OCIOSO_S` segundos sem pedido, o modelo é solto (a referência vai a `None`, seguida de
      `gc.collect()` e `malloc_trim` pela `ctypes`, quando houver);
    - o próximo áudio recarrega o modelo do volume, o que leva ~5 a 10 s. A spec 10 já dá 180 s de prazo;
    - `0` desliga a descarga;
    - uma carga e uma descarga nunca correm juntas (lock);
    - o `/saude` diz se o modelo está carregado, sem mudar o status.
- **D9. Memória.** A meta é não passar do que roda hoje.
  - **Java** (`JAVA_TOOL_OPTIONS`): `-Xmx320m -Xss512k -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m
    -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError`, com `mem_limit: 512m`.
    - O SerialGC é o de menor sobrecarga para um usuário só, e as threads do webhook são virtuais.
    - O heap de 320m mais ~190m fora do heap cabem nos 512m.
  - **Transcritor:** `mem_limit: 1536m`. Hoje o Whisper divide os 2g do `assistente` com o processo Python (~250 a
    400 MB). Assim, Java mais transcritor somam os mesmos 2048m do `assistente` de hoje.
  - **Medição:** a 18e mede o RSS. Se o Java passar de 80% de 512m no roteiro, sobe para 640m e o transcritor cai
    para 1408m. A soma não muda, e a decisão vai para as pendências.

  | Serviço | Limite hoje | Limite depois | Uso ocioso esperado depois |
  |---|---|---|---|
  | `evolution` | 1536m | 1536m | igual |
  | `postgres` | 512m | 512m | igual |
  | `redis` | 256m | 256m | igual |
  | `caddy` | 128m | 128m | igual |
  | `assistente` (Python, com o Whisper) | 2048m | — | — |
  | `atendimento` (Python, com o Whisper) | 2048m | — (fora do ar) | — |
  | `assistente-java` | — | 512m | ~300 a 400 MB |
  | `transcritor` | — | 1536m | ~80 MB descarregado, ~1,1 GB carregado |
  | **Total de limites** | **6528m** | **4480m** | |
  | Só o PESSOAL e a infra comum | 4480m | 4480m | |

- **D10. `deploy/vps/atualizar-java.sh`:** o comando da chave do CI (`command=`), no molde do `py:deploy/atualizar.sh`.
  - Tudo dentro de `principal()`, terminado em `principal "$@"; exit`.
  - A trava é `exec 9>/tmp/assistente-deploy.lock; flock -w 600 9`, a mesma do Python, para não cruzar com um deploy
    dele antes da troca.
  - **O SHA:** vem do `SSH_ORIGINAL_COMMAND`, que o `command=` preserva. O CI chama `ssh ... "deploy <sha>"`, e o
    script aceita só `^deploy [0-9a-f]{40}$`. Assim baixa exatamente a imagem testada, e não um `latest` que outro
    merge pode ter trocado. À mão, aceita `./atualizar-java.sh <sha>`.
  - **Passos:**
    1. `git fetch` e `git reset --hard <sha>` em `/opt/assistente-java`. Recusa um SHA que não é ancestral da
       `origin/main`.
    2. `docker pull` das duas imagens `:<sha>`. Um `pull` que falha não muda nenhuma tag.
    3. Confere o label `schema` igual a 17. Com outro valor, recusa e não muda nada.
    4. **Sem o marcador:** retagueia `:atual` para `:anterior` e o `<sha>` para `:atual`. Imprime `ESTADO=preparado`
       e `imagens prontas; o PESSOAL segue no Python` e sai com `0`. Nenhum comando de compose roda além do `config`.
    5. **Com o marcador:**
       - promove as tags;
       - `docker compose up -d --no-deps transcritor assistente-java`;
       - espera `healthy` por até 3 min (45 × 4 s);
       - se tudo estiver bem, roda o `prune` das imagens sem tag e sai com `0`, imprimindo `ESTADO=trocado`.
    6. **Java doente:** mostra as últimas 80 linhas do log, volta `:anterior` para `:atual`, faz
       `up -d --no-deps --force-recreate transcritor assistente-java`, espera a saúde e sai com `1`. Sem `:anterior`,
       sai com `1` e aponta o runbook.
  - **Nunca faz:**
    - comandos em `/opt/assistente`;
    - `down`;
    - `--remove-orphans`;
    - comandos que citem `evolution`, `postgres`, `redis` ou `caddy`;
    - editar o `.env` ou imprimir valores dele.
  - **Login no GHCR:** o `pull` usa o login que o dono faz uma vez no runbook (`docker login ghcr.io` com um token só
    de leitura de pacotes, no `~/.docker/config.json` do `deploy`). O script nunca lê nem imprime o token.
- **D11. Job `deploy` e smoke**, idênticos aos do `py:.github/workflows/deploy.yml`.
  - **Disparo:** `needs: [conferir, backend, publicar]`, com as mesmas condições de push e `workflow_dispatch`.
  - **Execução:**
    - `environment: producao`, `concurrency: deploy-producao` sem cancelamento e `ubuntu-24.04`;
    - sem `VPS_HOST`, o deploy é pulado com notice;
    - `ssh -o StrictHostKeyChecking=yes -o ServerAliveInterval=30 ... "deploy $GITHUB_SHA"`;
    - a linha `ESTADO=` é publicada como `::notice::`.
  - **Smoke:** o mesmo do Python.
    - `GET $SMOKE_URL/` com 30 tentativas de 10 s;
    - depois, login com `SMOKE_USUARIO`/`SMOKE_SENHA` e `GET /api/eu` com `200`;
    - o token passa por `::add-mask::`, e nenhum corpo é impresso. Sem credenciais, roda só o healthcheck.
    - Antes da troca, o smoke prova que o deploy do Java não derrubou o PESSOAL, que segue no Python. Depois, prova o
      Java.
  - **Ligação com a 18a:** a 18c acrescenta o job `scripts` (pytest de `deploy/testes/`, sem Docker, filtro `deploy/**`
    e `transcritor/**`) ao `needs` do `pronto`.
- **D12. `.env` do Java.** É uma cópia do `/opt/assistente/.env`, feita pelo dono no runbook com `install -m 600`. O
  `trocar.sh` nunca a cria.
  - Assim, `WEBHOOK_SECRET` (os tokens dos webhooks), `JWT_SECRET` (as sessões do painel), `EVOLUTION_INSTANCE`,
    `AUTHENTICATION_API_KEY` e `POSTGRES_PASSWORD` são os mesmos, e a Evolution continua conectada sem QR novo.
  - As linhas `COMPOSE_PROFILES` e `ATENDIMENTO_*` que vierem junto não têm efeito: o compose do Java não tem profiles.
    O Caddy só usa o `ATENDIMENTO_ENDERECO` para o bloco de manutenção.
- **D13. `deploy/vps/trocar.sh ida|volta`** (18d). Usa a mesma trava.
  - **`ida`:**
    1. **Pré-condições, sem mudar nada** (cada falha diz o motivo):
       - o marcador está ausente;
       - as imagens `:atual` existem;
       - o `.env` do Java existe, com modo 600, e tem `ADMIN_PASSWORD`, `JWT_SECRET`, `EVOLUTION_KEY` e
         `WEBHOOK_SECRET` com 32 bytes ou mais. O script diz só "presente", "ausente" ou "curto";
       - os oito volumes da tabela existem com esses nomes;
       - a rede `proxy` existe;
       - o `docker compose config -q` do Java passa;
       - o `max(versao)` de `schema_migracao` no banco do PESSOAL, lido pelo container Python em execução e só de
         leitura, é 17.
    2. Roda o `py:deploy/backup.sh` (o diário, com o Python ainda de pé) e anota o arquivo.
    3. Desliga o deploy e o cron do Python (D14).
    4. `docker compose down` em `/opt/assistente`, **sem `-v`**.
    5. Confere que nenhum container usa os volumes da tabela (`docker ps -a --filter volume=<nome>`) e que as portas 80
       e 443 estão livres. Dois Postgres no mesmo volume corromperiam o banco da Evolution.
    6. `docker compose up -d` em `/opt/assistente-java`.
    7. **Espera, por até 4 min:**
       - `healthy` no `assistente-java`, no `evolution`, no `postgres`, no `redis` e no `transcritor`;
       - o Caddy rodando, em duas leituras;
       - `GET /` pelo Caddy (`wget` de dentro do container) igual a `{"status":"ok"}`;
       - o `connectionState` do principal `open` pela Evolution (`127.0.0.1:8080`, com a `AUTHENTICATION_API_KEY` do
         `.env`, nunca impressa).
    8. **Sucesso:** cria o marcador e imprime a verificação pós-troca.
    9. **Falha nos passos 4 a 7:** roda a `volta` sozinho e sai com `1` (`troca desfeita`).
  - **`volta`:**
    1. `docker compose down` em `/opt/assistente-java`, sem `-v`.
    2. A mesma conferência de volumes e portas livres.
    3. Religa o deploy e o cron do Python (D14).
    4. `docker compose up -d` em `/opt/assistente`, com as imagens Python locais (`assistente:latest`). Sobe também o
       `atendimento`, pelo `COMPOSE_PROFILES` do `.env` do Python.
    5. Espera a saúde, como o `py:deploy/atualizar.sh`.
    6. Remove o marcador.

    Se o Python não subir, sai com `2` e manda ao "Rollback com o banco danificado".
  - **A pasta e as imagens do Python ficam na VPS, paradas**, até o dono mandar apagar (DD12).
- **D14. Desligar o que ainda acionaria o Python.** Sem isso, um merge no Python, depois da troca, rodaria o
  `py:deploy/atualizar.sh`, que faz `up -d` em `/opt/assistente` e religaria a pilha do Python contra os mesmos volumes
  e portas.
  - Na `ida`, o `trocar.sh` comenta, com a marca `# trocar.sh`, a linha do `authorized_keys` cujo `command=` é
    `/opt/assistente/deploy/atualizar.sh`. A edição é atômica e mantém o modo 600.
  - Também troca, no `crontab` do `deploy`, as linhas do `py:deploy/monitorar.sh` e do `py:deploy/backup.sh` pelas do
    Java (D15), marcadas.
  - A `volta` desfaz as duas coisas.
  - O runbook recomenda ainda apagar o secret `VPS_HOST` do repo Python, ou desligar o workflow dele. Com isso o deploy
    do Python é pulado por notice, sem ficar vermelho (DD2).
- **D15. Monitoramento e backup do Java** (18d), derivados dos do Python, porque o Python sai.
  - **`deploy/vps/monitorar.sh`:** é o `py:deploy/monitorar.sh` com `cd /opt/assistente-java` e
    `servicos=(assistente-java transcritor evolution postgres redis)`.
    - Ficam iguais: o WhatsApp do principal, o webhook na URL nova, o laço 440 (CA35.6, com os mesmos limites e a
      mesma marca) e o painel por `https://$IP/`.
    - Sai a conferência do atendimento.
    - Usa o mesmo `HC_MONITOR_URL` e o cron a cada 5 min.
  - **`deploy/vps/backup.sh`:** é o `py:deploy/backup.sh` só do PESSOAL. A cópia consistente usa
    `sqlite3 /dados/memoria.db ".backup ..."` dentro do `assistente-java`, e há o `pg_dump` da Evolution.
    - Sai a parte cifrada do atendimento (o banco dele fica parado no volume, intocado).
    - O destino continua `/var/backups/assistente`, com o mesmo `HC_BACKUP_URL`, os 14 dias e o mesmo formato de
      nome. Assim o `baixar-backup.ps1` continua servindo.
  - **`deploy/vps/restaurar.sh` e `deploy/vps/contar.sh`:** o `contar.sh` usa `sqlite3` e dá a mesma saída JSON do
    `py:deploy/contar.py`.
  - Continuam também: o `log_servidor` no painel (18b), a verificação dos números com o `HC_NUMEROS_URL` (spec 07), o
    `restart: unless-stopped` e o `ExitOnOutOfMemoryError`.
- **D16. Chaves e acessos** (no runbook; só o dono executa).
  - **Chave de leitura do repo Java na VPS:** o GitHub não aceita a mesma deploy key em dois repositórios. O usuário
    `deploy` ganha `~/.ssh/id_ed25519_java` e um `Host github-assistente-java` no `~/.ssh/config`.
  - **Chave do CI do Java:** uma linha nova no `authorized_keys`, com
    `command="/opt/assistente-java/deploy/vps/atualizar-java.sh",no-port-forwarding,no-X11-forwarding,no-agent-forwarding,no-pty`.
  - **`docker login ghcr.io`:** com um token clássico só com `read:packages`.
  - **Secrets do repo Java:** `VPS_HOST`, `VPS_USER`, `VPS_SSH_KEY`, `VPS_KNOWN_HOSTS`, `SMOKE_USUARIO`,
    `SMOKE_SENHA` (os mesmos do Python, porque o banco é o mesmo) e `PYTHON_REPO_KEY` (D3), mais a variável
    `SMOKE_URL`.
- **D17. Homologação local (18e).** Prova a ida e a volta com a pilha do Python e a do Java, sem VPS, sem rede externa
  e sem WhatsApp real.
  - **Onde roda:** num container `vps-falsa` (Ubuntu 24.04 com Docker CLI, compose, git, flock, sqlite3 e crontab),
    com o socket do Docker Desktop. O PC não tem distro WSL, só o `docker-desktop`. Dentro dele ficam
    `/opt/assistente` (o Python do `2615734`, por `git archive`, com a imagem Python construída na hora) e
    `/opt/assistente-java`, com o `origin` num bare local. Os scripts rodam sem mudança.
  - **Pilha do Python:** de verdade, com o nome de projeto `assistente`, para os volumes nascerem com o prefixo real.
  - **Serviços falsos:** a Evolution falsa, que guarda o estado de "conectado" num arquivo do volume
    `evolution_instances`; a Anthropic e a Central falsas; o transcritor falso. O Postgres e o Redis são os reais,
    locais, sem rede externa.
  - **Override de homologação nos dois lados:** sem bind mounts (o Caddy embute a cópia do Caddyfile sem `tls` e sem
    `import`) e com as redes `internal: true`. Só o Caddy fica também numa rede `publica`, em `127.0.0.1:19880` e
    `127.0.0.1:19881`.
  - **Imagens do Java:** são construídas localmente e retagueadas como se viessem do GHCR. O `pull` é falso, um
    `docker tag`, pelo mesmo script.
  - **`conferir.py` recusa subir:**
    - com URL fora da rede;
    - com `memoria.db*` de um dos repos;
    - com um `.env` real;
    - com volumes `assistente_*` que já existam no Docker local, para não usar nada do PC por engano.
- **D18. Sem sombra e sem observação.** O dono testa e relata (decisão de 2026-11-21). Saem a DD4, a DD6, a DD7 e o
  CA18.24 do rascunho.
- **D19. Documentos.**
  - O `CLAUDE.md` do Java troca "não sobe para a VPS nem tem remoto" por "remoto privado, imagem no GHCR, merge na
    `main` = deploy; antes da troca o deploy só baixa as imagens", e o `/abner:pos-deploy` passa a valer.
  - Na seção "Banco": o Java não migra, e o schema está congelado na 17 (DD9).
  - O `docs/pendencias.md` fecha a spec 10 (transcritor na VPS) e a spec 05 (guias) e registra as decisões e as DD.
  - O `docs/poc-medicao.md` ganha as seções 18c, 18d e 18e.

## DECISÕES DO DONO

As marcadas **(troca)** bloqueiam a execução da troca. Nenhuma bloqueia a escrita das entregas.

- **DD2 (troca). O deploy do Python depois da troca.**
  - **Recomendação:** além do que o `trocar.sh` faz sozinho (comentar a chave do CI do Python, D14), apagar o secret
    `VPS_HOST` do repo Python. Assim um merge lá é pulado com notice, e não falha no ssh.
  - Na volta, o dono recoloca o secret.
- **DD3 (troca). Memória.** A recomendação é a da D9: 512m no Java e 1536m no transcritor, os mesmos 2048m de hoje
  para o PESSOAL, com a medição da 18e. A alternativa, se a VPS apertar, é `WHISPER_MODELO=small` no `.env` do Java.
- **DD5 (troca). Janela.** A troca derruba a pilha inteira por 2 a 4 min: a Evolution, o Caddy e, por isso, **os sites
  dos outros projetos da VPS** que passam pelo Caddy (`/opt/caddy-sites`).
  - **Recomendação:** um horário de pouco uso, com aviso aos outros projetos, se algum tiver usuários.
- **DD8 (troca). Teste com WhatsApp real.** Nenhum agente manda mensagem real. O dono manda, do celular, uma mensagem
  ao número principal depois da ida e confere a resposta, o painel e o `/admin/logs`. Faz o mesmo depois de uma volta.
- **DD9. Migração nova no futuro.** O schema fica congelado na 17 (decisão de 2026-11-21).
  - **Recomendação:** quando precisar, uma spec própria com as migrações em SQL no repo Java e um executor com o backup
    `pre-*` e a recusa de banco mais novo, as mesmas regras do Python.
- **DD10 (troca). Conferências no `.env` copiado:**
  - o `TZ` (se o `.env` pessoal não define, os dois rodam em UTC, e a hora gravada continua igual);
  - `ADMIN_PASSWORD` e `JWT_SECRET` preenchidos: o Java não sobe sem eles, onde o Python dava `503`;
  - `EVOLUTION_KEY` e `WEBHOOK_SECRET` com 32 bytes ou mais.

  O `trocar.sh` confere a presença sem mostrar os valores.
- **DD11 (troca). Credenciais.** O dono cria:
  - a deploy key do Java na VPS;
  - a chave do CI com `command=`;
  - o token `read:packages` para o `docker login`;
  - a chave de leitura do repo Python para o Actions (`PYTHON_REPO_KEY`, uma deploy key só de leitura em
    `AbnerLuan/assistente-py`);
  - o environment `producao`, com ou sem revisor obrigatório, e os secrets.
- **DD12. Quando apagar a pasta e as imagens do Python** da VPS. Ficam até o dono mandar. Apagá-las tira a volta em um
  comando.
- **DD13. O domínio do atendimento enquanto ele está fora.**
  - **Recomendação:** o bloco de manutenção com `503` da D6, que mantém o certificado.
  - A alternativa é tirar o bloco, e o domínio fica sem certificado até a volta do atendimento.
- **Fechadas ou fora:** a DD1 (remoto, fechada); a DD4, a DD6 e a DD7 (saíram, D18).

## Escopo

**18c:**
- `Dockerfile` e `.dockerignore` (D2); `transcritor/Dockerfile` e a descarga por ociosidade no `transcritor/servidor.py`
  (D8).
- `deploy/painel-ref` e `deploy/ci/painel-stub/` (D3).
- O job `publicar`, com a prova no CI; os jobs `deploy` com smoke e `scripts` (D4, D11).
- `deploy/vps/docker-compose.yml` e `deploy/vps/referencia/docker-compose.python.yml` (D5).
- `deploy/vps/caddy/Caddyfile`, `deploy/vps/caddy/site/index.html` e `deploy/vps/referencia/Caddyfile.python` (D6).
- `deploy/vps/comum.sh` (trava, estado, saúde, tags e marcador) e `deploy/vps/atualizar-java.sh` (D10).
- `deploy/testes/` com os testes da 18c; `CLAUDE.md` (D19).

**18d:**
- `deploy/vps/trocar.sh` (D13, D14).
- `deploy/vps/monitorar.sh`, `deploy/vps/backup.sh`, `deploy/vps/restaurar.sh` e `deploy/vps/contar.sh` (D15).
- `deploy/vps/README.md`, o runbook.
- `deploy/testes/` com os testes da 18d.

**18e:**
- `deploy/homologacao/`: `Dockerfile.vps-falsa`, os overrides de homologação dos dois lados, `homolog.env`,
  `preparar.py`, `conferir.py`, `gerar-caddyfile.py` e `verificar.py` (D17).

## Fora do escopo

- Qualquer mudança no repo Python. A pasta dele na VPS só é parada e religada.
- Migrações, o executor delas e o bootstrap (DD9; 18b, D5).
- O ATENDIMENTO em Java e o `dados_atendimento`, que fica parado e intocado.
- Rodar a VPS, criar chave, secret ou token, mudar `.env` real ou DNS.
- Build na VPS, registro público, sombra, Actuator e rota nova de saúde.
- Mudar a versão da Evolution, do Postgres, do Redis ou do Caddy.

## Arquivos e interfaces

- **`deploy/vps/atualizar-java.sh`:**
  - pela chave do CI: `SSH_ORIGINAL_COMMAND="deploy <sha>"`. À mão: `./atualizar-java.sh <sha>`;
  - lê `ASSISTENTE_JAVA_PASTA` (padrão `/opt/assistente-java`), `DEPLOY_TENTATIVAS` e `DEPLOY_INTERVALO`;
  - imprime `ESTADO=preparado|trocado` e sai com `0` ou `1`.
- **`deploy/vps/trocar.sh ida|volta`:** lê também `ASSISTENTE_PASTA` (padrão `/opt/assistente`). Sai com `0`; com `1`,
  quando a troca é recusada ou desfeita; com `2`, quando a volta não subiu.
- **Marcador:** o arquivo `/opt/assistente-java/.trocado`, com a data e o SHA, criado só pelo `trocar.sh ida`.
- **Imagens:** `ghcr.io/abnerluan/assistente-java:<sha>|latest` e `ghcr.io/abnerluan/assistente-java-transcritor:<sha>|latest`.
  Nomes locais `assistente-java:atual|anterior` e `assistente-transcritor:atual|anterior`.
- **Labels:** `org.opencontainers.image.revision`, `br.com.confirmia.painel-ref` e `br.com.confirmia.schema`.
- **Volumes `external`:** os oito da tabela. **Rede `external`:** `proxy`.
- **Portas:** as publicadas são as mesmas do Python (80, 443, 443/udp e a `EVOLUTION_PORTA`). A homologação usa
  19880 e 19881 em `127.0.0.1`, da faixa reservada 19800-19899.
- **Não há** migração nem tabela nova.

## Critérios de aceite

### 18c: imagem, publicação, pilha e deploy

- **CA18.20 Imagem** (D2; era o CA18.16).
  - Na imagem final, `command -v javac mvn node python3` não acha nada, `curl` e `sqlite3` existem e `id -u app` é
    `1000`.
  - `/app/static/index.html` existe, e `/app/docs/` tem os três guias com o SHA-256 dos arquivos do `painel-ref`.
  - Os três labels estão presentes, e o `schema` é 17.
  - O `ENTRYPOINT` é exec, e o `JAVA_TOOL_OPTIONS` é o da D9.
- **CA18.21 Publicação com prova** (D4; ocupa o lugar do CA18.41 antigo).
  - No push da `main`, o `publicar` constrói, prova e só então publica `<sha>` e `latest` das duas imagens.
  - Uma prova reprovada (Java que nunca fica `healthy`, `GET /` diferente, saída `137` no `stop`) não publica nada e
    deixa o `deploy` sem rodar.
  - Nos PRs, a imagem é construída sem `push`.
  - Os segredos aleatórios da prova não aparecem no log do job, nem os do `PYTHON_REPO_KEY`.
  - Um teste lê o workflow e confere as permissões (`packages: write` só no `publicar`) e o `needs` do `deploy`.
- **CA18.22 Compose da pilha** (D5, D7, D9; era o CA18.31). Com `docker compose config` (pulado com aviso sem
  Docker), um `.env` sintético e o diretório do projeto em `assistente-java`:
  - **serviços:** são exatamente `evolution`, `postgres`, `redis`, `caddy`, `assistente-java` e `transcritor`;
  - **cópia da infra:** `evolution`, `postgres` e `redis` iguais, chave por chave, à referência do Python, menos os
    volumes;
  - **volumes e redes:** os oito volumes são `external`, com os nomes da tabela, e o `dados_atendimento` não aparece.
    `proxy` é `external`;
  - **portas:** só o `caddy` (80, 443 e 443/udp) e a `evolution` (`EVOLUTION_PORTA`) publicam;
  - **o `assistente-java`:**
    - tem o alias `assistente`;
    - tem `BOT_URL_INTERNA=http://assistente:8000`;
    - tem `stop_grace_period` de 75 s, maior ou igual ao `PIOR_CASO` da 18b mais 10 s, lido da constante;
    - tem `mem_limit` de 512m (1536m no transcritor);
    - tem `pull_policy: never` e `logging` `json-file` `10m`×`5`;
    - não monta nenhum volume além de `dados`;
  - **o transcritor:** não recebe nenhuma variável com nome de segredo.
- **CA18.23 Caddyfile e site** (D6; o resto do antigo CA18.19).
  - Um teste de texto mostra que o Caddyfile difere da referência do Python só no bloco do `ATENDIMENTO_ENDERECO`, que
    responde `503`.
  - O `import /etc/caddy/sites/*.caddy`, o `default_sni`, o bloco do painel e o site da spec 44 estão presentes.
  - O `site/index.html` tem o SHA-256 do `py:deploy/site/index.html`.
  - O `caddy validate` passa num container local, com Docker.
- **CA18.24 Memória** (D9, novo).
  - O `JAVA_TOOL_OPTIONS` da imagem tem `-Xmx320m`, `-XX:+UseSerialGC` e `-XX:+ExitOnOutOfMemoryError`.
  - Na prova do CI, o RSS do Java ocioso fica abaixo de 80% de 512m. O valor é registrado no job.
  - A soma dos `mem_limit` do compose é de 4480m, menor ou igual à de hoje.
- **CA18.25 Transcritor ocioso** (D8, novo; o resto do antigo CA18.30). No `transcritor/test_servidor.py`, com um
  modelo falso e um relógio injetável:
  - depois de `WHISPER_OCIOSO_S` sem pedido, o modelo é solto, e o `/saude` diz `carregado: false` com `200`;
  - o próximo pedido recarrega o modelo e transcreve;
  - um pedido durante a descarga espera e não falha;
  - `WHISPER_OCIOSO_S=0` nunca descarrega;
  - a imagem fica `healthy` sem baixar modelo.
- **CA18.26 Deploy antes da troca não muda nada** (D10; era o CA18.40). Sem o marcador, com falsos:
  - o registro do `docker` só tem `pull`, `tag`, `image inspect` e `compose config`, e o do `git` só tem `fetch` e
    `reset`;
  - nenhum comando roda em `/opt/assistente`;
  - nenhum `compose up`, `down`, `stop`, `restart`, `rm` ou `run`;
  - o `.env` termina com o mesmo hash;
  - a saída tem `ESTADO=preparado`, e o script sai com `0`;
  - um `pull` que falha ou um label `schema` diferente de 17 saem com `1`, sem tag nova.
- **CA18.27 Deploy depois da troca, com rollback** (D10; era o CA18.28). Com o marcador, com falsos:
  - **saudável:** `:atual` vira `:anterior`, o `<sha>` vira `:atual`, roda
    `up -d --no-deps transcritor assistente-java`, sai com `0` e imprime `ESTADO=trocado`;
  - **doente:** volta o `:anterior`, faz `--force-recreate` só desses dois serviços e sai com `1`;
  - **sem `:anterior`:** sai com `1` e aponta o runbook;
  - **nunca:** `down`, `--remove-orphans` ou qualquer comando citando `evolution`, `postgres`, `redis` ou `caddy`.
- **CA18.28 SHA e trava** (D10; eram partes dos CA18.45 e CA18.47).
  - Com `SSH_ORIGINAL_COMMAND` igual a `deploy <40 hex>`, o script baixa exatamente esse SHA.
  - Com qualquer outro texto (vazio, `deploy; rm -rf /`, SHA curto ou um SHA que não está na `origin/main`), recusa
    com `1` antes de qualquer `git reset`.
  - Com `/tmp/assistente-deploy.lock` em uso, o script espera. Um teste confere que o `atualizar-java.sh`, o
    `trocar.sh` e o `py:deploy/atualizar.sh` usam o mesmo caminho.
- **CA18.29 Job `deploy` e smoke** (D11; eram os CA18.43 e CA18.44).
  - **O workflow** (lido por teste):
    - o `if` é o do Python, com `needs` incluindo o `publicar`;
    - `environment: producao` e `concurrency` `deploy-producao` sem cancelamento;
    - `StrictHostKeyChecking=yes`, `"deploy $GITHUB_SHA"` e a chave com modo 600;
    - o pulo sem `VPS_HOST`;
    - a linha `ESTADO=` vira notice;
    - o `scripts` está no `needs` do `pronto`.
  - **O smoke**, com `curl` e `jq` falsos:
    - faz 30 tentativas e falha com `::error::` depois delas;
    - sem credenciais, para depois do healthcheck;
    - o token passa por `::add-mask::`;
    - `/api/eu` diferente de `200` falha, e nenhum corpo é impresso.

### 18d: troca, volta e operação

- **CA18.30 `trocar.sh ida`** (D13, D14; era o CA18.22 com falsos).
  - **Recusas sem mudar nada** (nenhum `down`, o `.env`, o `authorized_keys` e o `crontab` com o mesmo hash), uma para
    cada pré-condição:
    - marcador presente;
    - imagem ausente;
    - `.env` ausente ou com outro modo;
    - `ADMIN_PASSWORD` ausente;
    - `WEBHOOK_SECRET` curto;
    - um dos oito volumes ausente (o nome aparece na mensagem);
    - `proxy` ausente;
    - compose inválido;
    - schema diferente de 17.
  - **Caminho feliz, nesta ordem:**
    1. backup;
    2. chave do CI do Python comentada;
    3. cron trocado;
    4. `down` sem `-v` em `/opt/assistente`;
    5. conferência de volumes e portas;
    6. `up -d` em `/opt/assistente-java`;
    7. saúde, Caddy, `GET /` e `connectionState`;
    8. marcador.
  - Nenhum valor do `.env` nem da `AUTHENTICATION_API_KEY` aparece na saída.
- **CA18.31 `trocar.sh volta` e volta automática** (D13; era o CA18.42).
  - A `volta` faz `down` sem `-v` no Java, a conferência, religa a chave e o cron, faz `up -d` no Python, espera a saúde
    e remove o marcador. No fim, o `authorized_keys` e o `crontab` são iguais, byte a byte, aos de antes da ida.
  - Na `ida`, um Java que não fica `healthy`, uma Evolution que não chega a `open` ou o Caddy parado disparam a volta
    sozinhos, e o script sai com `1`.
  - Um Python que não sobe na volta sai com `2`, sem religar o Java.
- **CA18.32 Uma pilha por vez nos volumes** (D13, novo).
  - Com um container ainda usando `assistente_postgres_data` depois do `down` (o falso roteirizado), a `ida` para antes
    do `up` e roda a volta.
  - Com a porta 443 ocupada, também para.
  - O registro nunca tem `down -v`, `volume rm` nem `volume prune`.
- **CA18.33 Nada religa o Python depois da ida** (D14, novo).
  - Depois da `ida`, a linha com `command="/opt/assistente/deploy/atualizar.sh"` está comentada com a marca, e a linha
    do CI do Java segue ativa.
  - O `crontab` chama o `monitorar.sh` e o `backup.sh` de `/opt/assistente-java` e não chama mais os de
    `/opt/assistente`.
  - Uma `ida` repetida (com o marcador) recusa e não comenta a linha duas vezes.
- **CA18.34 `monitorar.sh` do Java** (D15; era o CA18.27).
  - **Saúde:** tudo saudável pinga a `HC_MONITOR_URL` e sai com `0`; `assistente-java`, `transcritor`, `evolution`,
    `postgres` ou `redis` `unhealthy` ou parados pingam `/fail` com o nome.
  - **WhatsApp e webhook:** WhatsApp `close` é reportado; webhook fora da URL nova é reportado, sem o token no log.
  - **Laço 440:**
    - 49 erros 440 não reiniciam; 50 reiniciam a Evolution e gravam a marca;
    - um 2º disparo em 10 min não reinicia, e em 31 min reinicia;
    - uma marca no futuro é ignorada.
  - **Painel e ping:** o painel por fora com `502` é reportado; sem `HC_MONITOR_URL`, não chama o `curl` do ping.
  - Não há conferência do atendimento.
- **CA18.35 Backup e restauração** (D15; era o CA18.29).
  - Com o Java escrevendo, o `backup.sh` gera `assistente-<data>.tar.gz` com um `memoria.db` íntegro
    (`PRAGMA integrity_check` = `ok`, com sqlite3 real no teste quando houver) e o `evolution-<data>.sql.gz`.
  - Uma falha no meio remove o `.parcial` e pinga `/fail`.
  - O `contar.sh` dá a mesma saída JSON do `py:deploy/contar.py` num banco sintético.
  - O `restaurar.sh` guarda o anterior em `/dados/anterior-<data>/`.
- **CA18.36 Runbook** (era o CA18.48). O `deploy/vps/README.md` tem os itens mínimos da seção "Runbook" (teste de
  texto, como o `test_runbook_tem_os_itens_minimos` do Python):
  - os comandos de cada passo;
  - a lista de secrets;
  - a linha `command=`;
  - o `docker login`;
  - a cópia do `.env` com `install -m 600`;
  - o checklist;
  - a ida, a volta e a proibição de `down -v`.

### 18e: homologação local (pelo `verificar.py`, dentro da `vps-falsa`)

- **CA18.40 Healthcheck e RSS** (era o CA18.17).
  - O `assistente-java` fica `healthy` em até 90 s. Com `kill -STOP 1`, fica `unhealthy` em até 3 × 30 s + 5 s.
  - O RSS do Java e do transcritor é registrado parado, depois do roteiro, e depois da descarga ociosa com
    `WHISPER_OCIOSO_S=60`.
- **CA18.41 Proxy e sites** (era o CA18.19).
  - No host do painel: `/` dá `200 {"status":"ok"}`; `/admin/` dá o HTML; `/api/status` sem token dá `401`;
    `/webhook/evolution/x/y`, `/docs` e `/openapi.json` dão `404`.
  - Os cabeçalhos do Python estão presentes, e o `Server`, ausente.
  - O host do atendimento dá o `503` de manutenção, e o do site dá o `index.html`.
  - Um `.caddy` sintético em `/opt/caddy-sites` é servido, com um container na rede `proxy`.
- **CA18.42 IP real ponta a ponta** (era o CA18.20). Cinco senhas erradas do `cliente-a` o bloqueiam, e o
  `cliente-b` ainda loga.
- **CA18.43 Webhook interno** (era o CA18.21). A Evolution falsa posta no alias `http://assistente:8000/webhook/...` e
  recebe `200 {"ok": true}`, e a mensagem aparece pelo Caddy. O mesmo caminho pelo Caddy dá `404`.
- **CA18.44 Ida ponta a ponta, com os volumes reaproveitados** (era o CA18.22 de ponta a ponta).
  - Antes da ida, a pilha Python grava uma conversa, uma linha num banco de marca no Postgres e o estado "conectado" da
    Evolution falsa.
  - Depois da ida:
    - o Java lista a conversa;
    - o Postgres tem a linha;
    - a Evolution falsa continua "conectada" sem QR;
    - o Caddy serve com o mesmo `caddy_data`;
    - o `assistente_dados_atendimento` tem o mesmo conteúdo de antes.
  - Uma `sonda` que chama `http://assistente:8000/` a cada 200 ms vê só o Python, depois falhas de conexão, depois só
    o Java, sem intercalar.
- **CA18.45 Volta ponta a ponta** (era o CA18.23).
  - Depois do CA18.44, o Java grava uma mensagem. Com a `volta`, o Python sobe `healthy`, sem "banco mais novo", e
    mostra a mensagem.
  - Não há `sendText` repetido.
  - Uma nova `ida` funciona.
- **CA18.46 Desligamento real** (era o CA18.25). Com um lembrete em disparo (o `sendText` atrasado em 10 s), o `stop`
  do `assistente-java` termina em menos de 75 s, com saída diferente de `137`, o lembrete marcado e as linhas do
  desligamento no `log_servidor`.
- **CA18.47 Logs sem segredo** (era o CA18.26).
  - Depois do roteiro, nem `docker compose logs`, nem `log_servidor`, nem a saída dos scripts contêm os valores
    sintéticos dos segredos do PESSOAL (`JWT_SECRET`, `WEBHOOK_SECRET`, `ADMIN_PASSWORD`, `PAINEL_MASTER_SECRET`,
    `CENTRAL_TOKEN`, `ANTHROPIC_API_KEY`, `HC_NUMEROS_URL`, `AUTHENTICATION_API_KEY` e `POSTGRES_PASSWORD`) nem os
    tokens dos webhooks.
  - O `docker inspect` mostra a rotação dos logs.
- **CA18.48 Transcritor** (era o CA18.30). Um áudio vira a transcrição roteirizada pelo nome interno. Depois da
  descarga ociosa, um segundo áudio também vira. O transcritor dá `404` pelo Caddy e não tem porta publicada.
- **CA18.49 Smoke do painel** (era o CA18.32). Num navegador, pelo Caddy:
  - o login;
  - as listas de conversas, números e agentes;
  - o `/admin/logs` com linhas do Java;
  - a tela `/admin/entrar` carregando.

  Há screenshots em `deploy/homologacao/evidencias/`, fora do git. O passe para o painel do atendimento saiu, porque o
  atendimento está fora do ar.
- **CA18.50 Guias** (era o CA18.33). `GET /api/docs` de cada guia devolve o texto do `painel-ref`, com LF e sem BOM.
  `GET /api/docs/integracao` dá `404`.
- **CA18.51 Sem rede e sem WhatsApp reais** (era o CA18.34).
  - O `conferir.py` recusa cada caso da D17.
  - As redes são `internal`, menos a `publica` do Caddy, só em `127.0.0.1`.
  - De dentro do `assistente-java`, `curl -m 5 https://1.1.1.1` falha.
- **CA18.52 Deploy antes da troca, ponta a ponta** (era o CA18.49). Com a pilha Python de pé, o `atualizar-java.sh`
  sai com `0`, e o id e a imagem de todos os containers do projeto `assistente` não mudam.
- **CA18.53 Schema diferente desfaz a ida** (novo). Com o banco sintético na 16 ou na 18, o `trocar.sh ida` recusa
  na pré-condição. Forçando a pré-condição no teste, o Java não fica saudável (18b, CA18.8), a volta automática religa
  o Python, e o banco termina com o mesmo SHA-256.

### Mapa dos números antigos para os novos

| Antigo | Novo | Observação |
|---|---|---|
| 18b: CA18.1 a 18.15 | CA18.1 a 18.15 | sem mudança |
| 18b: CA18.35, 18.36, 18.37 | CA18.16, 18.17, 18.18 | máscara, drenagem, paridade do cérebro |
| CA18.16 | CA18.20 | imagem |
| CA18.41 | CA18.21 | prova isolada na VPS virou prova no CI antes de publicar |
| CA18.31 | CA18.22 | compose |
| CA18.19 (parte do arquivo) | CA18.23 | Caddyfile |
| — | CA18.24, CA18.25 | memória e transcritor ocioso (novos) |
| CA18.40 | CA18.26 | deploy antes da troca |
| CA18.28 | CA18.27 | deploy depois da troca |
| CA18.45 + CA18.47 | CA18.28 | SHA e trava (o `python-ref` saiu) |
| CA18.43 + CA18.44 | CA18.29 | job `deploy` e smoke |
| CA18.22 (falsos) | CA18.30 | ida |
| CA18.42 | CA18.31 | volta |
| — | CA18.32, CA18.33 | volumes e desligar o Python (novos) |
| CA18.27 | CA18.34 | `monitorar.sh`, agora do Java |
| CA18.29 | CA18.35 | backup, agora do Java |
| CA18.48 | CA18.36 | runbook |
| CA18.17, 19, 20, 21 | CA18.40, 41, 42, 43 | homologação |
| CA18.22 (ponta a ponta), 23, 25, 26 | CA18.44, 45, 46, 47 | homologação |
| CA18.30, 32, 33, 34 | CA18.48, 49, 50, 51 | homologação |
| CA18.49 | CA18.52 | homologação |
| — | CA18.53 | schema diferente (novo) |
| CA18.18 (migrador) | **saiu** | sem migrador |
| CA18.24 (sombra) | **saiu** | D18 |
| CA18.46 (deploy do Python depois da troca) | **saiu** | o Python sai; vira o CA18.33 |
| CA18.50 a CA18.53 (Parte P) | **saíram** | sem PR no Python |
| CA18.60 a CA18.67 | — | reservados para a 18a |

## Testes exigidos

- **`deploy/testes/` (pytest, sem Docker, no job `scripts` e na `scripts/suite.py tudo`)**, cobrindo os CA18.22 a
  CA18.36, menos as partes que pedem Docker.
  - Os falsos `docker`, `git`, `curl`, `jq`, `crontab` e `date` no `PATH` registram cada chamada. As respostas são
    roteirizadas por variável, no padrão dos falsos do `py:tests/atendimento/test_spec08_deploy.py`.
  - Os scripts rodam com `bash` real, em pastas temporárias no papel de `/opt/assistente` e `/opt/assistente-java`, com
    um `authorized_keys` e um `crontab` sintéticos.
- **Com Docker** (o CI tem, e o PC tem o Docker Desktop): `docker compose config` (CA18.22), `caddy validate`
  (CA18.23) e a prova do `publicar` (CA18.21 e CA18.24).
- **`transcritor/test_servidor.py`:** o CA18.25.
- **18e:** o `verificar.py` roda os CA18.40 a CA18.53 e imprime a matriz com o tempo de cada um.
- **Casos de quebra:**
  - um `SSH_ORIGINAL_COMMAND` malicioso;
  - um `pull` pela metade;
  - a trava ocupada;
  - o Python que não para no `down`;
  - um volume em uso por um container órfão;
  - a porta 443 ocupada;
  - uma Evolution que não volta a `open`;
  - um Java que nunca fica saudável;
  - um `.env` sem os segredos;
  - um `authorized_keys` sem a linha do Python (a ida segue e avisa);
  - o `crontab` vazio;
  - o `git reset` trocando o script no meio (`principal "$@"; exit`);
  - a marca 440 no futuro;
  - o disco cheio no backup.

## Verificação ponta a ponta

- **Suíte:** `python scripts/suite.py tudo` verde (Maven, `transcritor/test_servidor.py` e `deploy/testes/`), e o CI
  do PR verde, com o `pronto`.
- **Homologação (18e):**
  1. `conferir.py`;
  2. `preparar.py`;
  3. `docker compose -f deploy/homologacao/vps-falsa.yml up -d`;
  4. `docker exec vps-falsa python3 /homolog/verificar.py`;
  5. o smoke do CA18.49, com screenshots;
  6. a limpeza, só dos recursos com o prefixo da homologação.
- **Depois do merge da 18c (deploy real, antes da troca):** o CI mostra a prova, a publicação, `ESTADO=preparado` e o
  smoke verde. O dono confere que o `docker compose ps` de `/opt/assistente` não mudou. O `/abner:pos-deploy` vale a
  partir daqui.
- **Evidência de pronto:** a saída da suíte, a matriz CA → teste, a matriz do `verificar.py`, as screenshots e as
  seções no `poc-medicao.md`.

## Ordem segura

1. A **18a** e a **18b** mergeadas: os testes no CI e o código, sem efeito na produção.
2. A **18c** mergeada **sem** `VPS_HOST` no repo Java: o `publicar` publica no GHCR, e o `deploy` é pulado com notice.
3. A **18d** e a **18e** mergeadas, com a homologação toda verde.
4. **Runbook, passos 1 a 7** (DD11): as chaves, o clone, o `docker login`, os secrets e o `.env` copiado.
5. Um `workflow_dispatch`: o primeiro deploy real. Mostra `ESTADO=preparado`, e o PESSOAL segue no Python
   (CA18.26).
6. O checklist e as DD2, DD3, DD5, DD10 e DD13 decididas.
7. A **ida**, pelo dono: `trocar.sh ida`, seguida da DD8.
8. A partir daqui, cada merge no Java atualiza o PESSOAL, com rollback da imagem (CA18.27), e o Python não é mais
   acionado (CA18.33).

Os passos 2 a 5 não mudam nada do que atende, porque sem o marcador o deploy só baixa imagens.

## Runbook (resumo do `deploy/vps/README.md`)

Todos os passos são executados pelo dono, na VPS como `deploy` ou no GitHub.

1. **Chave de leitura do repo Java:**
   - `ssh-keygen -t ed25519 -N "" -f ~/.ssh/id_ed25519_java -C deploy-java`;
   - no `~/.ssh/config`: `Host github-assistente-java`, `HostName github.com`,
     `IdentityFile ~/.ssh/id_ed25519_java` e `IdentitiesOnly yes`;
   - a pública vai nas Deploy keys de `AbnerLuan/assistente-java`, sem escrita.
2. **Clone:**
   - `sudo install -d -o deploy -g deploy /opt/assistente-java`;
   - `git clone git@github-assistente-java:AbnerLuan/assistente-java.git /opt/assistente-java`.
3. **`.env` do Java:** `install -m 600 /opt/assistente/.env /opt/assistente-java/.env`. Nunca imprimir o arquivo.
4. **GHCR:** `docker login ghcr.io -u AbnerLuan`, com o token só `read:packages`.
5. **Chave do CI do Java:**
   - gerada no PC;
   - a pública vai numa linha nova do `authorized_keys`:
     `command="/opt/assistente-java/deploy/vps/atualizar-java.sh",no-port-forwarding,no-X11-forwarding,no-agent-forwarding,no-pty <pública>`.
6. **GitHub do Java:**
   - o environment `producao`;
   - `VPS_HOST`, `VPS_USER=deploy`, `VPS_SSH_KEY` e `VPS_KNOWN_HOSTS` (`ssh-keyscan -t ed25519 <IP>`);
   - `SMOKE_USUARIO` e `SMOKE_SENHA`, os do Python;
   - `PYTHON_REPO_KEY`, a privada de uma deploy key só de leitura em `AbnerLuan/assistente-py`;
   - apagar do PC as privadas.
7. **Conferência:** `docker volume ls --filter name=assistente_` mostra os oito volumes da tabela, e
   `docker network ls` mostra a `proxy`. Se o prefixo for outro (um `COMPOSE_PROJECT_NAME` no `.env`), parar e
   corrigir a spec antes de seguir.
8. **Primeiro deploy:** `workflow_dispatch`, com `ESTADO=preparado`.
9. **Checklist pré-troca:**
   - [ ] 18a a 18e mergeadas e a homologação verde;
   - [ ] o último deploy do Java verde, com `ESTADO=preparado`;
   - [ ] as DD decididas e anotadas em `docs/pendencias.md`;
   - [ ] o `deploy/backup.sh` do Python rodado e a cópia baixada no PC (`baixar-backup.ps1`);
   - [ ] o `VPS_HOST` do repo Python apagado (DD2);
   - [ ] os outros projetos avisados da janela (DD5);
   - [ ] o plano de volta relido.
10. **Ida:** `/opt/assistente-java/deploy/vps/trocar.sh ida`, seguida da verificação pós-troca e da DD8.
11. **Volta:** `/opt/assistente-java/deploy/vps/trocar.sh volta`, e recolocar o `VPS_HOST` do Python.
12. **Proibições:**
    - `docker compose down -v`, `docker volume rm` e `docker volume prune`;
    - subir as duas pilhas ao mesmo tempo;
    - `docker compose up` à mão em `/opt/assistente` com o marcador presente;
    - editar à mão as linhas `# trocar.sh`;
    - imprimir o `.env`.

## Verificação pós-troca (dono)

1. `docker compose ps` em `/opt/assistente-java`: tudo `healthy` (o Caddy rodando), e nenhum container do projeto
   `assistente`.
2. `curl -s https://<painel>/` devolve `{"status":"ok"}`, e `/admin/` devolve o HTML. O site da spec 44 e os sites dos
   outros projetos respondem.
3. Login no painel, a lista de conversas e o `/admin/logs` com as linhas da subida do Java.
4. O `deploy/vps/monitorar.sh` sai com `0`, com o WhatsApp `open` sem QR novo e o webhook na URL nova.
5. `docker stats --no-stream`: o Java abaixo de 80% de 512m.
6. A DD8: a mensagem do celular e a resposta.

## Plano de rollback

**Quando voltar:**
- o `trocar.sh ida` falha (ele mesmo volta);
- o `monitorar.sh` falha seguido por causa do `assistente-java`;
- uma resposta errada ou ausente no teste do dono;
- ERROR repetido sem explicação no `log_servidor`;
- a decisão do dono.

**Como voltar:** `trocar.sh volta` (D13). Depois, o dono recoloca o `VPS_HOST` do Python e repete a DD8.

**O que se preserva:** tudo o que o Java gravou no banco do PESSOAL, no mesmo schema 17. A sessão da Evolution, no
Postgres e nos volumes dela. Os certificados. A idempotência pelo `wa_msg_id` e pela `mensagem_enviada` impede reenvio.

**O que se perde:** o estado em memória do Java (o QR em pareamento e o cache de modelos), e as mensagens que chegarem
nos minutos em que nenhuma pilha está de pé, como num deploy de hoje.

**Deploy ruim depois da troca:** não precisa da `volta`. O `atualizar-java.sh` volta sozinho para
`assistente-java:anterior` (CA18.27), e um revert na `main` publica e implanta a versão de antes.

**Rollback com o banco danificado** (último recurso, decisão do dono na hora):
1. parar o `assistente-java`;
2. `deploy/vps/restaurar.sh` com o backup do `trocar.sh` ou com o diário;
3. anotar a hora. O que entrou depois do backup se perde.
