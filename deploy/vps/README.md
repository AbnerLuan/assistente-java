# Runbook da VPS: Assistente em Java (spec 18c e 18d)

Todos os passos são do dono, na VPS como o usuário `deploy` ou no GitHub. Nada aqui é executado por agente.
O Java é a produção dos dois perfis (PESSOAL desde 2026-11-22, ATENDIMENTO desde 2026-11-23). Os passos 1 a 8 montam a VPS;
o deploy é do CI (merge na `main`) e a volta de um deploy ruim é o rollback da imagem `:anterior`, do `atualizar-java.sh`.

## Scripts desta pasta

| Script | Para quê |
|---|---|
| `atualizar-java.sh` | deploy do CI (por SSH, `deploy <sha>`): baixa a imagem testada, sobe e confere a saúde, com rollback para `:anterior`; na primeira imagem `pg1` migra o SQLite para o PostgreSQL (seção "PostgreSQL do Assistente") |
| `monitorar.sh` | cron a cada minuto: saúde, WhatsApp, webhook, laço 440 e painel; avisa o `HC_MONITOR_URL` |
| `backup.sh` | cron diário: `assistente-<data>.tar.gz` (banco consistente; no PostgreSQL só `memoria/`, e o `pg_dump` sai em `assistente-pg-<data>.sql.gz[.age]`) e `evolution-<data>.sql.gz.age` (cifrado com `BACKUP_AGE_RECIPIENT` do `.env`; sem a variável sai `.sql.gz` aberto com WARNING no log) em `/var/backups/assistente`, 14 dias |
| `atendimento.sh ligar\|conferir\|abrir\|desligar` | o ATENDIMENTO do Java (spec 19a, seção "Atendimento" abaixo): liga sem tráfego público, confere, abre o domínio e desliga |
| `restaurar.sh` | restaura um backup (`.age` com `AGE_IDENTIDADE=<chave privada>`); o que estava em `/dados` vai para `/dados/anterior-<data>/` |
| `contar.sh` | conta as linhas das tabelas, para comparar antes e depois |
| `postgres-assistente.sh` | cria os bancos, usuários e a extensão `unaccent` do Assistente no Postgres da Evolution (spec F1a e F1c, seção "PostgreSQL do Assistente" abaixo); o `atualizar-java.sh` o chama na troca, e serve à mão |
| `equipe.sh <pessoal\|atendimento> redefinir-senha\|reativar\|criar-membro <login>` | a recuperação do dono e da equipe (spec F4a, seção "A camada da equipe" abaixo): redefine a senha, reativa ou cria um membro, pela jar da imagem atual, sem subir a aplicação; a senha vem só pela entrada padrão |
| `voltar-para-sqlite.sh --confirmo` | a volta da troca para o PostgreSQL (spec F1c, D9): imagem anterior no SQLite do momento da troca. Manual, com o ok do dono |

## 1. Chave de leitura do repo Java

O GitHub não aceita a mesma deploy key em dois repositórios.

```bash
ssh-keygen -t ed25519 -N "" -f ~/.ssh/id_ed25519_java -C deploy-java
cat >> ~/.ssh/config <<'CFG'
Host github-assistente-java
    HostName github.com
    IdentityFile ~/.ssh/id_ed25519_java
    IdentitiesOnly yes
CFG
cat ~/.ssh/id_ed25519_java.pub   # vai nas Deploy keys de AbnerLuan/assistente-java, sem escrita
```

## 2. Clone

```bash
sudo install -d -o deploy -g deploy /opt/assistente-java
git clone git@github-assistente-java:AbnerLuan/assistente-java.git /opt/assistente-java
```

## 3. `.env` do Java

Os segredos são os de sempre (sessões do painel, tokens dos webhooks, Evolution conectada sem QR novo). Nunca imprima o arquivo.

```bash
install -m 600 /dev/null /opt/assistente-java/.env   # preencha à mão; o modo tem de ser 600
```

As linhas `COMPOSE_PROFILES` e `ATENDIMENTO_*` que vierem junto não têm efeito.

## 4. GHCR

```bash
docker login ghcr.io -u AbnerLuan   # token clássico só com read:packages
```

## 5. Chave do CI do Java

Gerada no PC; a pública vai numa linha nova do `~/.ssh/authorized_keys` da VPS (a privada vai para o secret e é
apagada do PC):

```
command="/opt/assistente-java/deploy/vps/atualizar-java.sh",no-port-forwarding,no-X11-forwarding,no-agent-forwarding,no-pty <pública>
```

## 6. GitHub do Java

- O environment `producao` e a variável `SMOKE_URL`.
- Secrets: `VPS_HOST`, `VPS_USER` (`deploy`), `VPS_SSH_KEY`, `VPS_KNOWN_HOSTS` (`ssh-keyscan -t ed25519 <IP>`),
  `SMOKE_USUARIO` e `SMOKE_SENHA` (o login do painel que o smoke usa). Desde a spec 20b não há `PYTHON_REPO_KEY`:
  o painel e os guias moram neste repo.

## 7. Conferência

```bash
docker volume ls --filter name=assistente_   # os oito volumes: dados, evolution_data, evolution_store,
                                             # postgres_data, redis_data, modelos, caddy_data, caddy_config
docker network ls                            # a rede proxy
```

Se o prefixo for outro (um `COMPOSE_PROJECT_NAME` no `.env`), pare e corrija a spec antes de seguir.

## 8. Primeiro deploy

`workflow_dispatch` do deploy no GitHub do Java. O fim da saída deve trazer `ESTADO=trocado`.

Verificação depois de um deploy (`/abner:pos-deploy` faz o mesmo):

1. `docker compose ps` em `/opt/assistente-java`: tudo `healthy` (o Caddy rodando).
2. `curl -s https://<painel>/` dá `{"status":"ok"}` e `/admin/` dá o HTML; os sites dos outros projetos respondem.
3. Login no painel, a lista de conversas e o `/admin/logs`.
4. `deploy/vps/monitorar.sh` sai com `0`.
5. `docker stats --no-stream`: o Java abaixo de 80% de 512m.
6. `deploy/vps/contar.sh` (via `docker compose exec`, ver o cabeçalho dele).

O `atualizar-java.sh` troca os próprios arquivos com o `git reset`; se o reset mudou ele ou o `comum.sh`, ele re-executa o script novo uma vez
(mesmo sha, mesma trava herdada, linha "os scripts do deploy mudaram" na saída), para a lógica nova decidir (spec F1e). O deploy que implanta
essa mudança ainda roda a versão antiga uma vez: se ele recusar uma imagem nova por regra velha, rode o deploy de novo.

Deploy ruim não precisa de volta manual: o `atualizar-java.sh` volta sozinho para `assistente-java:anterior`, e um revert na
`main` implanta a versão de antes.

## 9. Proibições

- `docker compose down -v`, `docker volume rm` e `docker volume prune` (os volumes são os de produção);
- imprimir o `.env`.

## Banco danificado (último recurso, decisão do dono)

O `restaurar.sh` desta pasta só serve com a pilha do Java de pé (ele recusa se um container rodando de outro projeto usa os volumes).

1. `docker compose stop assistente-java`, em `/opt/assistente-java`;
2. `deploy/vps/restaurar.sh` com o backup diário;
3. anote a hora: o que entrou depois do backup se perde. O banco anterior fica em `/dados/anterior-<data>/`.

## Cron do Java

```
* * * * * /opt/assistente-java/deploy/vps/monitorar.sh >> /var/backups/assistente/monitor.log 2>&1
30 3 * * * /opt/assistente-java/deploy/vps/backup.sh
```

`HC_MONITOR_URL`, `HC_BACKUP_URL` e `HC_NUMEROS_URL` (spec 07) continuam no `.env`.

Para o cron passar de 5 em 5 minutos para a cada minuto: `crontab -e` como `deploy` e trocar `*/5` por `*` na linha do `monitorar.sh` (o resto da linha não muda).

### O período do check no healthchecks.io (spec vistoria X4, DX4.1)

Com o monitor a cada minuto, o check do healthchecks.io (o do `HC_MONITOR_URL`) passa a **Period: 1 minute** e **Grace Time: 1 minute** (ajuste do dono na conta, em
Settings do check). Assim o aviso por silêncio (VPS fora do ar, cron parado) chega por e-mail em até 2 minutos. O aviso por falha (`/fail`) chega na hora.

## Pré-voo, serviço parado pelo monitor e página de manutenção (spec vistoria X3 e X4)

**Pré-voo recusado.** Antes de trocar qualquer tag ou parar o que está no ar, o `atualizar-java.sh` roda a imagem nova num contêiner de uso único
(`PreVooCli`, pelo `docker compose run`, com o ambiente de cada instalação que já está no PostgreSQL: PESSOAL e, se ligado, ATENDIMENTO). Ele aplica as migrações
como o dono do schema e confere o isolamento por cliente como a aplicação, sem subir o servidor web nem as tarefas de fundo. Se reprovar, o log traz
`pré-voo reprovado: <motivo>` e `ESTADO=recusado-no-pre-voo` (saída 1): **a versão no ar não foi tocada**, nenhuma tag mudou. Causa comum: uma tabela criada à mão no banco de
produção sem RLS (foi o caso de `zz_backup_config_c4_20261202`, em 06/12). Backup nunca é tabela no banco: ele vai para arquivo (`backup.sh`).
O motivo diz a tabela; corrija o banco (`DROP` da tabela solta, ou `ENABLE`/`FORCE ROW LEVEL SECURITY` com a política `isolamento_por_cliente`, se for dado que importa:
antes, `pg_dump` dela para arquivo) e rode o deploy de novo (re-run do job `deploy` ou `atualizar-java.sh <sha>`). Migrações pendentes que o pré-voo já aplicou ficam aplicadas
(só acrescentam; a versão no ar as ignora).

**Quando o pré-voo roda (e quando é pulado).** O pré-voo aplica as migrações com a versão antiga ainda no ar, então só roda para a instalação em que isso é seguro: a cadeia `versao_compativel_com` do `atualizar-java.sh` precisa descer do rótulo do Flyway da imagem nova até a versão do banco dela, o que vale para migrações **aditivas** (só acrescentam; a versão no ar as ignora). Se a cadeia não fecha (migração que a versão anterior não entenderia, ou banco ilegível), o deploy **não roda o pré-voo** daquela instalação: imprime `AVISO: pré-voo pulado: migração não compatível com a versão no ar` e segue o fluxo antigo (a migração roda no `up`, com a versão antiga parada, e o rollback de sempre). Quem cria migração decide: aditiva, acrescenta a linha em `versao_compativel_com`; não aditiva, põe o número em `MIGRACOES_NAO_COMPATIVEIS` (o `test_subida_segura.py` falha se faltar uma ou outra).

**Serviço parado pelo monitor.** O `monitorar.sh` olha o `RestartCount` do contêiner do app (`assistente-java` e, se ligado, `assistente-java-atendimento`). Só com as três condições juntas (app que não está `healthy`, `RestartCount` de 5 ou mais e `StartedAt` há menos de 10 minutos, ou seja, o laço em curso) ele para o serviço (`compose stop`), registra `parado depois de N reinícios` no `monitor.log` e avisa o healthchecks.io (`/fail`). Para
voltar: veja `docker compose ... logs --tail 200 <serviço>`, corrija a causa (muitas vezes o banco: ver "Pré-voo recusado") e `docker compose ... up -d <serviço>`
(o `restart: unless-stopped` não muda, mas um contêiner parado por `compose stop` não volta sozinho: reiniciar a VPS não basta, é preciso o `compose up -d <serviço>`). Um deploy (que recria o contêiner) zera a contagem.

**Página de manutenção.** Com o app parado ou reiniciando, o Caddy (`handle_errors` para 502, 503 e 504, nos blocos do painel e do atendimento) responde 503 com a página
`deploy/vps/caddy/manutencao/manutencao.html` ("Voltamos em instantes", na marca Deu Retorno) e `Retry-After`; `/api/*` responde `503 {"detail": "Voltamos em instantes."}`.
O link do WhatsApp do suporte sai do ambiente do Caddy: **`SUPORTE_WHATSAPP` no `.env` do projeto** (`/opt/assistente-java/.env`; só dígitos com o código do país, o mesmo
valor do `.env.atendimento`), que o compose passa ao serviço `caddy`. Sem a variável a página sai sem o link. Depois de pôr ou mudar a variável: `docker compose ... up -d caddy` (recria só o Caddy).
Uma mudança só no Caddyfile ou na página vale com `docker compose ... exec caddy caddy reload --config /etc/caddy/deploy/Caddyfile --adapter caddyfile` (o deploy não recria o Caddy).

## Atendimento (spec 19)

O perfil ATENDIMENTO roda como um segundo serviço da pilha do Java, `assistente-java-atendimento` (a mesma imagem, `PERFIL=ATENDIMENTO`,
profile `atendimento-java`, alias de rede `atendimento`). **Ligar e abrir em produção cabem só ao
dono**, ou a quem ele autorizar na hora. Nenhum agente roda `ssh`, toca um `.env` real nem manda WhatsApp.

Estado: o arquivo `/opt/assistente-java/.atendimento` (`ligado` ou `aberto`, a data e o SHA). Sem ele o atendimento está desligado e todos os
scripts desta pasta se comportam como antes da spec 19. Só o `atendimento.sh` cria, troca e remove o marcador. O domínio do atendimento (`ATENDIMENTO_ENDERECO`, no `.env`) responde o `503` de manutenção até o `abrir`.

### O estado do Caddy

O deploy automático da 19a não exige nenhum passo manual no `caddy`: o Caddyfile importa o estado do atendimento por glob
(`/etc/caddy/deploy/estado/atendimento*.caddy`), dentro da pasta que o container já monta. O deploy (`ESTADO=trocado`) cria o `fechado` em
`deploy/vps/caddy/estado/atendimento.caddy` (ignorado pelo git, o `git reset` não o apaga). Um container antigo que releia o Caddyfile novo
(reboot, OOM, restart) sobe igual, com ou sem o arquivo.

### Passos (a ordem da D10)

1. O último deploy verde, com `ESTADO=trocado` e o PESSOAL no ar.
2. O `.env.atendimento` (o dono, uma vez; os scripts nunca o criam nem o editam) e a conferência da DD19.5:

   ```bash
   install -m 600 /dev/null /opt/assistente-java/.env.atendimento   # preencha à mão; o modo tem de ser 600
   ```

   O `WEBHOOK_SECRET` é o de sempre (o token de cada webhook `atend-*` não muda) e **diferente** do `.env` do PESSOAL, assim como o
   `JWT_SECRET`. Não pode ter linha `CENTRAL_*`, `MEU_NUMERO`, `EVOLUTION_INSTANCE` nem `BOT_LID`. No `.env` do PESSOAL ficam o
   `ATENDIMENTO_ENDERECO` e o `BACKUP_AGE_RECIPIENT` (a chave pública do `age`; a privada fica fora da VPS).
   No `.env.atendimento`, **antes de ligar a retomada** (`assistente.retomada.ativo`), defina `RETOMADA_SUPRESSAO_SEGREDO`
   (aleatório, no mínimo 32 bytes; o valor nunca vai a log, resposta ou banco): é o segredo do HMAC da lista de supressão da exclusão por titular. Com a
   retomada ligada e sem ele, a aplicação recusa subir; com a retomada desligada, sobe normalmente. Depois de configurado, **não o remova nem o troque**: trocar invalida as marcas `hmac1:` já gravadas (os contatos excluídos voltariam a ser elegíveis); sem ele, a exclusão por titular cai no `sha256:` antigo, com um WARN.
3. `atendimento.sh ligar` (sem tráfego público; o domínio segue em `503`). Pré-condições, backup frio cifrado do volume
   (`atendimento-pre-ligar-<data>.tar.gz.age`), a contagem de números por modo e a espera do `healthy`. Se houver número em modo com IA
   (fora de `desligado` e `sombra`), recusa sem `--confirmo-modos` (DD19.2). Memória livre abaixo de 768 MB (`ATENDIMENTO_MEMORIA_MIN_MB`) recusa.
4. `atendimento.sh conferir`: só leitura (saúde, `GET /saude` de dentro do Caddy (`GET /` na imagem antiga), `connectionState` e webhook de cada `atend-*`, `contar.sh`,
   linhas `ERROR` do `log_servidor`, estado do Caddy). O serviço não publica porta: antes de abrir, quem confere é o script.
5. `atendimento.sh abrir`: exige `ligado` e o conferir verde; troca o `deploy/vps/caddy/estado/atendimento.caddy` para o `aberto` (arquivo temporário e
   `mv`), roda `caddy validate` e `caddy reload` (sem reiniciar o container) e confere pelo Caddy, com o `Host` de cada endereço, que `/saude` (ou `/`, na imagem antiga) dá
   `200` e `/gateway/retorno` não dá `502`. Se algo falhar, volta o `fechado`.
6. O teste do dono (DD19.6), o `monitorar.sh` com saída `0` e o `backup.sh` à mão gerando os dois `.age`. A DD19.6: de um celular, uma
   mensagem a um número do atendimento em `sombra`; a conversa no painel do atendimento, a sugestão (se o provedor estiver configurado) e
   o `/admin/logs`; "Testar integração"; e o mesmo depois de um `desligar` seguido de `ligar` e `abrir`.

### O banco que o `atendimento.sh` lê (spec F1d)

O modo vem do label da imagem `assistente-java:atual`: com `br.com.confirmia.banco=pg1` o script lê o **PostgreSQL** (`assistente_atendimento`, pelo
container `postgres`: `compose exec -T postgres psql`, em transação somente leitura, `PGOPTIONS=-c default_transaction_read_only=on`, com o
superusuário pelo socket local: nenhuma senha em argumento, ambiente ou saída; o usuário `_app` não enxerga `flyway_schema_history`); com a imagem do
SQLite segue lendo o `memoria.db` do volume, como antes (`schema_migracao`).

- **Schema:** a versão máxima bem-sucedida de `flyway_schema_history` contra a maior `V<n>__*.sql` do checkout (`src/main/resources/db/migration`). Igual passa;
  mais nova recusa; mais antiga só avisa (o Flyway aplica o que falta ao subir); migração com `success = false` recusa; sem as migrações no checkout recusa.
  No `conferir` (aplicação no ar) tem de ser igual.
- **Backup frio do `ligar`:** `atendimento-pg-pre-ligar-<data>.sql.gz.age` (`pg_dump --clean --if-exists`, cifrado por pipe) e
  `atendimento-pre-ligar-<data>.tar.gz.age` só com `memoria/` (o `memoria.db` parado no volume é sobra da troca).
- **`conferir`:** os números e modos e as linhas `ERROR` do `log_servidor` (desde a subida) saem do PostgreSQL; a contagem é a do `contar.sh` (PostgreSQL).
- **Recusa:** só o estado impossível, a imagem do SQLite com o ATENDIMENTO já no `.banco-pg` (ela abriria um banco parado): `ligar`, `conferir` e
  `abrir` dizem `RECUSADO` e não tocam em nada; o `desligar` segue valendo.
- **ATENDIMENTO desligado na troca:** a troca só migra o ATENDIMENTO se ele estava ligado. Com a imagem `pg1`, sem a linha dele no `.banco-pg` e com SQLite com
  dados no volume, o `ligar` **recusa**: migre primeiro (subir criaria um banco vazio e os dados ficariam de fora). O `atendimento.sh` não migra; esse
  caminho está em `docs/pendencias.md`. Sem SQLite com dados (instalação nova), o `ligar` sobe e grava a linha `atendimento <data> <sha> -` no `.banco-pg`
  (sem ela o `backup.sh`, o `contar.sh` e o `restaurar.sh` tratariam o banco como SQLite).

### Voltas

- **Só o atendimento** (`conferir` vermelho, resposta errada, decisão do dono): `atendimento.sh desligar`. Fecha o Caddy (o domínio volta ao
  `503`), faz `stop -t 100` e `rm -f` só desse serviço e remove o marcador. O volume `assistente_dados_atendimento` fica. Sai com `2` se o
  container não parar. O PESSOAL não é tocado.
- **Deploy ruim com o atendimento ligado:** o `atualizar-java.sh` volta os três serviços (`transcritor`, `assistente-java` e
  `assistente-java-atendimento`) para o `:anterior` sozinho.
- **Banco do atendimento danificado:** `atendimento.sh desligar`, depois
  `AGE_IDENTIDADE=<chave privada> restaurar.sh /var/backups/assistente/atendimento-<data>.tar.gz.age` (a chave vem para a VPS só durante a
  restauração e sai com `shred -u`), e `atendimento.sh ligar` de novo. O que entrou depois do backup se perde: anote a hora.

### O que se perde e o que se preserva

Na subida, a queda conta como
longa (mais de 10 min) e as respostas pendentes dos modos com IA são descartadas; a próxima mensagem de cada cliente agenda
normalmente. Preserva-se o banco, os números, as sessões `atend-*` na Evolution (sem QR novo) e a idempotência pelo `wa_msg_id`.

### Proibições

- `docker compose down -v`, `docker volume rm` e `docker volume prune`;
- editar o `caddy/estado/` à mão (`deploy/vps/caddy/estado/`) (só o `atendimento.sh` troca o arquivo, com `validate` antes do `reload`);
- `up` do serviço `assistente-java-atendimento` sem o `atendimento.sh` (o profile existe para o `ligar` ser o único caminho);
- apagar ou editar o `.atendimento` à mão (o estado do Caddy e o do marcador andam juntos);
- imprimir o `.env` ou o `.env.atendimento`.

### Backup

Com o marcador, o `backup.sh` gera, além do `assistente-<data>.tar.gz`, o `atendimento-<data>.tar.gz.age` (`sqlite3 .backup` dentro do
`assistente-java-atendimento`) e o `evolution-<data>.sql.gz.age`, sempre cifrados com o `BACKUP_AGE_RECIPIENT` do `.env`. Sem a chave ou
sem o `age`, falha e pinga `/fail` sem gravar nada aberto. Sem o marcador, só a Evolution sai cifrada (se houver a chave). Mesmo destino e
14 dias; o `baixar-backup.ps1` segue servindo.

## PostgreSQL do Assistente (spec F1a e F1c)

Desde a F1c a aplicação (PESSOAL e ATENDIMENTO) fala com o PostgreSQL. O deploy do CI faz a troca sozinho na primeira imagem `pg1`
(seção "A troca" abaixo); o que o dono precisa fazer antes e observar depois está nas seções seguintes. O merge da F1c **dispara a troca**:
só com o ok do dono.

### Senhas no `.env` (antes do merge)

Quatro variáveis novas (nomes aqui; os valores ficam só no `.env` da VPS, modo 600, e nunca no repo, em log ou em argumento de comando):
`PG_PESSOAL_DONO_SENHA`, `PG_PESSOAL_APP_SENHA`, `PG_ATENDIMENTO_DONO_SENHA` e `PG_ATENDIMENTO_APP_SENHA` (16 caracteres ou mais cada uma;
`openssl rand -hex 16` serve). O **dono** é o usuário do schema (só o Flyway e o migrador usam); a **aplicação** conecta com o outro, que não é
dono das tabelas, não cria nem altera nada e não passa por cima de RLS. Todas as quatro são exigidas, mesmo com o ATENDIMENTO desligado: sem
uma delas o deploy reprova **antes** de parar qualquer coisa.

O `docker-compose.yml` entrega à aplicação (nomes que a aplicação lê; o fuso é o da instalação e vale para o `Clock` e para a sessão do banco):

| Variável | PESSOAL | ATENDIMENTO |
|---|---|---|
| `ASSISTENTE_DB_URL` | `jdbc:postgresql://postgres:5432/assistente_pessoal` | `jdbc:postgresql://postgres:5432/assistente_atendimento` |
| `ASSISTENTE_DB_USUARIO` | `assistente_pessoal_app` | `assistente_atendimento_app` |
| `ASSISTENTE_DB_SENHA` | `PG_PESSOAL_APP_SENHA` do `.env` | `PG_ATENDIMENTO_APP_SENHA` do `.env` |
| `ASSISTENTE_DB_DONO_USUARIO` | `assistente_pessoal_dono` | `assistente_atendimento_dono` |
| `ASSISTENTE_DB_DONO_SENHA` | `PG_PESSOAL_DONO_SENHA` do `.env` | `PG_ATENDIMENTO_DONO_SENHA` do `.env` |
| `ASSISTENTE_FUSO` | `UTC` | `America/Sao_Paulo` |

Os dois serviços passam a depender do `postgres` saudável (`service_healthy`) e continuam montando `/dados`, onde o SQLite fica intacto para a volta.
O `postgres` sobe de 512m para **1g** (Evolution mais dois bancos); a soma dos `mem_limit` fica em 4992m sem o ATENDIMENTO e 5504m com ele,
de 8192m da VPS: sobram mais de 2,5 GB para a Central e o sistema.

### Criar os bancos e usuários (o deploy faz; à mão serve igual)

```bash
cd /opt/assistente-java && ./deploy/vps/postgres-assistente.sh
```

Cria `assistente_pessoal` e `assistente_atendimento` (UTF8 e `LC_COLLATE 'C'`, a ordenação do SQLite que o Java assume), cada um com `_dono` e
`_app`, e a extensão `unaccent` (busca sem acento) em cada banco, como superusuário, dentro do container `postgres` (o da Evolution, que não é
tocado). Idempotente: o que já existe fica como está, e a segunda rodada não manda SQL nenhum. Um banco que já existe com outro `LC_COLLATE` é
**recusado** antes de criar qualquer coisa (renomeie-o e rode de novo). Sem uma das senhas (ausente, vazia, curta ou com algo além de letras e
dígitos), para com erro **antes** de criar qualquer coisa. Nenhuma senha vai para a saída.

A migração V44 (agenda) cria a extensão `btree_gist` pelo dono do banco, sem passo manual: ela é extensão confiável (*trusted*) desde o PostgreSQL 13 e o Flyway roda como `assistente_<inst>_dono`, que é dono do banco (`postgres-assistente.sh` não muda). Se um banco for restaurado com outro dono e a subida falhar com `permission denied to create extension "btree_gist"`, crie a extensão como superusuário no banco afetado (`CREATE EXTENSION btree_gist;`) e suba de novo.

### A troca (feita pelo `atualizar-java.sh`, uma vez)

A imagem nova tem o label `br.com.confirmia.banco=pg1`. Quando o deploy a vê e uma instalação ainda está no SQLite (sem a linha dela em
`/opt/assistente-java/.banco-pg`), ele, **depois** de puxar e conferir a imagem:

1. guarda a imagem do SQLite como `assistente-java:pre-pg` (é a da volta; o `:anterior` é trocado a cada deploy);
1b. confere o limite de memória do container `postgres` (tem de ser 1g). Se ainda for outro (era 512m), **recria só o postgres**
   (`docker compose up -d --no-deps postgres`) e espera ficar saudável. **Isto reinicia o banco da Evolution por alguns segundos**: a Evolution perde
   a conexão e a reabre sozinha; a janela é curta, mas é feita antes de qualquer migração. Se o postgres não voltar saudável, o deploy reprova sem
   parar nada;
2. cria os bancos, usuários e a extensão (`postgres-assistente.sh`), ainda com a aplicação no ar;
3. **para** o PESSOAL (e o ATENDIMENTO, se ligado): a janela começa aqui, de um a dois minutos;
4. faz o backup do SQLite com `sqlite3 .backup` para `/dados/pre-pg-<data>.db`, dentro do volume (o `memoria.db` original nunca é aberto para
   escrita). Feita a cópia, as `pre-pg-*.db` de tentativas anteriores que falharam são apagadas do volume: ficam só a desta tentativa e as que
   o `.banco-pg` já guarda (a da troca que deu certo);
5. roda o migrador pela imagem nova (`docker compose run --rm --no-deps`, sem subir a aplicação) sobre a cópia, com o Flyway como dono e a
   conferência de contagem e hash de todas as tabelas, **PESSOAL primeiro** (`--fuso UTC`), **depois o ATENDIMENTO** (`--fuso America/Sao_Paulo`).
   A senha do dono vai só pelo ambiente do processo (`-e PG_MIGRADOR_SENHA`), lida do `.env`; nunca em argumento nem na saída;
6. só com a conferência **igual** (saída 0, a linha `Migrado e conferido: N tabelas, M linhas` e nenhuma linha `DIVERGE`) sobe a imagem nova,
   espera a saúde e **só então** grava `.banco-pg` (`<instalação> <data> <sha> <cópia>`, uma linha por instalação).

A conferência aparece inteira no log do deploy (só contagens e hashes). **Falha em qualquer passo**: as aplicações são paradas, o banco que
chegou a receber dados é **posto de lado** (renomeado para `assistente_<instalação>_descartado_<data>`, nunca apagado, para a próxima tentativa
recomeçar num banco vazio), a imagem anterior sobe de novo no SQLite intacto e o deploy reprova (`Rollback ok`). Se a falha for antes de parar
qualquer coisa (por exemplo, senha faltando no `.env`), nada é reiniciado. Exceção documentada: com uma instalação já no PostgreSQL e a outra
falhando (o ATENDIMENTO ligado depois da troca do PESSOAL), a imagem do SQLite **não** volta (derrubaria a que já migrou). Se a falha foi antes de
subir a imagem nova, a que roda segue rodando e a que falhou fica parada com o SQLite intacto. Se a imagem nova subiu e **não ficou saudável**,
as tags voltam para a `:anterior` (também do PostgreSQL) e só o que já estava no PostgreSQL sobe de novo nela; a que ia migrar fica parada no SQLite
intacto, e o deploy diz para seguir este runbook. Rodar o deploy de novo numa instalação já no PostgreSQL **não migra de
novo** (o marcador manda).

**Risco aceito: a janela "migrou, subiu e não ficou saudável".** Entre subir a imagem nova sobre o PostgreSQL e a saúde (até 3 minutos, o mesmo prazo
do deploy) a aplicação já roda as tarefas de fundo (lembretes, envios). Se ela **não ficar saudável** e o deploy voltar a imagem anterior no
SQLite, o que ela escreveu no PostgreSQL nessa janela (inclusive "lembrete enviado") **não volta**, e o SQLite, congelado na cópia da troca, pode
repetir um lembrete que ela já mandou. Não há como subir a imagem sem as tarefas de fundo sem uma mudança no Java; por isso a janela fica como
está e o risco é aceito (docs/pendencias.md). Se acontecer, confira os lembretes e envios do período no banco `_descartado_` antes de reenviar nada.

**O que observar no log do deploy:** `==> troca do banco`, a conferência com todas as linhas `OK`, `ESTADO=trocado` e, depois, no painel de cada
perfil (conversas, config do número, custos, logs), no `current_user` da aplicação (`assistente_*_app`, nunca o dono), em 0 ERROR/WARN no
log, no webhook (200), num lembrete agendado disparando e no `pg_dump` do backup da noite.

### Voltar para o SQLite (manual, com o ok do dono)

```bash
cd /opt/assistente-java && ./deploy/vps/voltar-para-sqlite.sh --confirmo
```

Sobe a imagem `assistente-java:pre-pg` (a anterior à troca) sobre o SQLite que ficou no volume no momento da troca, espera a saúde e só então
tira o `.banco-pg`. Se a anterior **não ficar saudável**, o script devolve as tags (a imagem do PostgreSQL volta a ser a `:atual`) e sobe a imagem do
PostgreSQL de novo, com o marcador e os bancos como estavam, e sai com erro. Antes de parar qualquer coisa confere que a imagem e o `/dados/memoria.db` existem. **O que foi escrito no PostgreSQL depois da
troca não volta para o SQLite**: o script renomeia os bancos (`assistente_<instalação>_voltou_<data>`) para a próxima troca recomeçar num banco
vazio, e **nunca apaga nada** (para olhar ou aproveitar o que ficou: `docker compose exec postgres psql -U evolution -l`). Como o deploy
seguinte, com imagem `pg1`, trocaria de novo, a volta só se sustenta com um commit `pg1` fora da `main` ou com o código revertido: **pare os
merges** enquanto estiver no SQLite.

### Voltar da F2a (rollback automático e à mão)

A F2a (V4 e V5: `tenant_id` e RLS) é a imagem com o label `br.com.confirmia.flyway=5`. No rollback automático o `atualizar-java.sh` compara a versão do
schema do banco (`max(version)` em `flyway_schema_history`, lida como superusuário) com o label da `:anterior` (sem label, 3): banco na 5 e anterior abaixo
de 5, roda `deploy/vps/voltar-f2a.sql` numa transação **antes** de subir a anterior; qualquer outra diferença não tem script, a anterior **não sobe** e o
log manda restaurar o backup anterior à migração. À mão: `docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U evolution -d assistente_<instalação> -f - < deploy/vps/voltar-f2a.sql`.
Durante a volta a imagem anterior devolve `tenant_id` nos `SELECT *` (o contrato muda enquanto ela durar). A imagem da F2a **recusa subir** num banco
sem RLS forçada ou com índice `volta_f2a_*`: reaplicar a F2a exige restaurar o backup anterior à V4.

### Papel `assistente_resolvedor` e a volta de 6 para 5 (F2b)

A V6 (label `br.com.confirmia.flyway=6`) cria três funções `SECURITY DEFINER` que descobrem o cliente do login, do usuário e da instância (só devolvem o
`tenant_id`). Elas pertencem ao papel `assistente_resolvedor` (`NOLOGIN BYPASSRLS`, sem senha, um por cluster, dos dois bancos), que o
`postgres-assistente.sh` cria como superusuário e do qual faz membros os dois donos do schema (sem isso o Flyway não troca o dono das funções). O
`atualizar-java.sh` o roda **antes** de trocar qualquer tag quando a imagem traz a V6 e as instalações já estão no PostgreSQL; falhou, o deploy é recusado sem
mexer em nada. À mão: `bash deploy/vps/postgres-assistente.sh` (idempotente).
**Voltar de 6 para 5 não tem script:** a V6 só acrescenta funções (nenhuma tabela, política ou coluna muda), e a imagem da F2a roda igual sobre ela; o rollback
automático conta o banco na 6 como na 5. Para uma `:anterior` abaixo da 5, vale o `voltar-f2a.sql` acima (as funções ficam, inofensivas). Banco na 7 ou além, sem
script. O dono do schema passa a poder `SET ROLE assistente_resolvedor` (ele já pode tudo no banco dele); a aplicação não.

### Webhook "pelo menos uma vez" e a volta de 9 para 8 (F3c)

A V9 (label `br.com.confirmia.flyway=9`) muda o webhook: todo `messages.upsert` com `key.id` é gravado em `webhook_evento` (estado `recebido`, com o corpo)
**antes** do `200` e marcado `tratado` (corpo apagado) só depois de tratado; o que fica `recebido` além de 10 min é retomado a cada 60 s e na subida, até 3
tentativas (depois, `falhou` com `ERROR`). No ATENDIMENTO a mensagem recebida ganha um índice único (`ux_mensagem_wa_msg_id`); a V9 **recusa subir** (e
nada é apagado) se já houver duplicata, com a contagem na mensagem de erro.

Observar: `select estado, count(*) from webhook_evento group by 1` (`recebido` perto de zero fora do instante da chegada; `falhou` zero) e `corpo` nulo em
todo `tratado`.

**Voltar (imagem anterior sobre a V9):** não há script, a F3b roda igual sobre ela (o rollback automático conta o banco na 9 como na 8; a imagem anterior
grava `tratado` pelo `DEFAULT`). **Antes de voltar, conte os pendentes:**

```bash
docker compose exec -T postgres psql -U evolution -d assistente_<instalação> -c "select count(*) from webhook_evento where estado = 'recebido'"
```

São eventos que a imagem anterior **não** reprocessa: voltando, eles se perdem como se perdiam antes da F3c (se o número for alto e a perda importar, deixe a
imagem nova rodar até o reprocesso zerá-los). Os eventos `falhou` ficam para análise (o corpo é apagado pelo expurgo de 7 dias).

### A camada da equipe e o dono no banco (F4a, V10)

**O que muda:** a V10 cria o schema `equipe` (fora de `public`, RLS forçado e política `camada_da_equipe`) e a tabela `equipe.membro`. Na primeira subida a aplicação
cria o membro `dono` (login `dono`, ou `assistente.equipe.login-do-dono`) com a senha da `ADMIN_PASSWORD` e, **dali em diante, a senha do dono é a do banco**: o login
só com senha confere o hash dele, o token passa a ser `e:<id>` (sessão derrubável), a troca da própria senha pelo painel passa a funcionar (no lugar do 409 "troque
no .env") e as linhas novas de auditoria do dono têm `login 'equipe:dono'`. Na tela nada muda; sessões abertas antes do deploy valem até expirar (no máximo 12 h).

**Ordem (a D8 da spec F4), sem trancar o dono fora:**
0. Antes do merge, nos dois bancos: `select count(*) from painel_usuario where lower(login)='dono'` tem de dar 0 (senão a subida falha por colisão de login).
1. O deploy da F4a vai com a `ADMIN_PASSWORD` **ainda no `.env`** dos dois perfis (`.env` e `.env.atendimento`). Antes de mergear, conferir que ela está lá nos dois
   (`grep -c '^ADMIN_PASSWORD=.' .env .env.atendimento`; o script nunca imprime o valor). A subida cria o dono; o log mostra `Dono da equipe criado a partir da
   ADMIN_PASSWORD (login dono)` uma vez e, nas subidas seguintes, um `WARN` "a ADMIN_PASSWORD não é mais usada" (esperado enquanto ela estiver no `.env`).
2. Conferência depois do deploy: `flyway_schema_history` na 10 nos dois bancos; como superusuário, `docker compose exec -T postgres psql -U evolution -d
   assistente_pessoal -c "select login, papel, ativo, trocar_senha from equipe.membro"` (e `assistente_atendimento`): um `dono` ativo em cada, `trocar_senha = f`;
   login no painel do PESSOAL e do ATENDIMENTO só com a senha; uma escrita qualquer gerando linha `equipe:dono` na auditoria; o passe entre os dois painéis;
   `/admin/logs` sem `ERROR` novo e sem `SemClienteNoContexto`; webhook `200`.
3. A `ADMIN_PASSWORD` só sai do `.env` **depois de 7 dias** da F4a em produção **e** da F4b mergeada e estável (a janela em que uma volta para a imagem anterior ainda é
   provável). Sair é um passo manual do dono; depois dele, conferir que a aplicação sobe sem ela (`dono` existente: o `WARN` some).

**Voltar (rollback) da F4a:** o `atualizar-java.sh` com a imagem anterior; ela roda sobre a V10 (só acrescenta; o schema `equipe` fica sem uso) e **volta a conferir a
senha do dono pela `ADMIN_PASSWORD` do `.env`**. Por isso o script **recusa** subir uma imagem com rótulo do Flyway abaixo de 10 sobre um banco na V10 se o `.env` do perfil
(`.env` do PESSOAL, `.env.atendimento` do ATENDIMENTO) não tiver `ADMIN_PASSWORD` (vazia ou só espaços conta como ausente): falha alto antes de trocar qualquer tag, e a
saída diz para pôr a senha de volta e rodar de novo. Se o dono trocou a senha pelo painel depois da F4a, a anterior aceita de novo a senha antiga (a do `.env`); as sessões `e:<id>`
abertas caem no `401` e ele entra com a senha do `.env`. Um usuário criado pela imagem anterior com o login de um membro recebe `500` (o gatilho da V10 continua valendo): só o
login do dono existe na camada.

**Sem a `ADMIN_PASSWORD` (spec X, decisão do dono de 2026-11-28):** a imagem atual não lê mais a variável. O dono entra com usuário (`dono`) e senha; o login só com a senha dá `401`;
o token com `sub` `admin` dá `401`; a subida nunca falha por falta da variável nem cria o dono (sem dono no banco ela só loga um `ERROR`). Depois do deploy, a variável sai do `.env` e do
`.env.atendimento`. A recusa do `atualizar-java.sh` de voltar abaixo da V10 sem a variável continua valendo: o rollback para antes da V10 fica impossível enquanto ela não for reposta (aceito).

**Recuperar o dono (senha esquecida, dono inativo, hash corrompido):** `deploy/vps/equipe.sh`, por ssh (só o dono tem a chave), usa o `EquipeCli` da imagem atual como o
**dono do schema**, sem subir a aplicação. A senha vem **só pela entrada padrão** (nunca por argumento, variável, arquivo ou log); a saída é só `senha redefinida para <login>`
e a versão da sessão sobe (derruba as sessões abertas):

```
cd /opt/assistente-java
./deploy/vps/equipe.sh pessoal redefinir-senha dono        # pede a senha sem eco (terminal); sem terminal: printf '%s\n' "$SENHA" | ./deploy/vps/equipe.sh ...
./deploy/vps/equipe.sh atendimento redefinir-senha dono
./deploy/vps/equipe.sh pessoal reativar dono               # dono inativo (a subida sobe e loga um ERROR apontando este comando)
./deploy/vps/equipe.sh pessoal criar-membro bia.equipe --nome "Bia"   # membro da equipe, senha provisória
```

Redefinir a senha por suspeita de token roubado de antes da F4a **não derruba** os tokens `admin` antigos (valem até o `exp`, no máximo 12 h, e a `versao_sessao` não os alcança): nesse caso troque também o `JWT_SECRET` do perfil. A troca de senha pelo painel vale só para aquele perfil (PESSOAL e ATENDIMENTO têm cada um o seu dono). Senha mínima de 10 e máxima de 128 caracteres, diferente do login. Um login que já exista como usuário de um painel (em qualquer cliente) ou como outro membro é recusado.

**Ensaio antes do merge (homologação local, dados e env sintéticos, nenhum WhatsApp):** subir a imagem da `main` e depois a da F4a (o Flyway aplica a V10), `redefinir-senha`
no dono, login com a nova, a imagem anterior sobre o schema novo (saudável, login pela `ADMIN_PASSWORD`) e `atualizar-java.sh` recusando a volta com o `.env` sem a senha.

### O acesso da equipe a um cliente e a situação do cliente (F4b, V11 e V12)

**O que muda:** a V11 e a V12 só acrescentam: as tabelas no schema `equipe` (`acesso`, `conta`, `plano`, `assinatura`, `pagamento`), duas funções do `assistente_resolvedor`
(`equipe.clientes()` e `situacao_do_cliente(bigint)`) e uma única coluna em `public`, `webhook_evento.suspenso boolean NOT NULL DEFAULT false` (a marca do evento gravado na suspensão do cliente, D14); o rótulo do Flyway da imagem vai a 12. Produção não muda de comportamento (um cliente só, `ativo`): as três rotas da equipe
(`GET /api/equipe/clientes`, `POST /api/equipe/clientes/{id}/acesso`, `DELETE /api/equipe/acessos/{id}`) existem e ninguém as usa ainda.

**Observar depois do deploy:** `flyway_schema_history` na 12 nos dois bancos; `GET /api/equipe/clientes` com a sessão do dono devolvendo o cliente 1; abrir e encerrar um acesso `ver`
ao cliente 1 e ver as duas linhas (`equipe:dono`, `POST`/`DELETE`) na auditoria dele; uma escrita com o token `ver` dando `403 somente_leitura`; webhook `200` com a mensagem
gravada; login de usuário do painel; 0 `ERROR` novo.

**Voltar (rollback) da F4b:** `atualizar-java.sh` com a imagem da F4a (rótulo 10); ela roda sobre a V12 (a tabela `versao_compativel_com` traz `12 → 11 → 10`, nada a desfazer) e as
tabelas novas ficam sem uso. Os acessos abertos deixam de valer (a F4a recusa token com `acs`: cai no `401`, nunca vira sessão no cliente da instalação).

**Risco da volta com `webhook_evento.suspenso`:** a imagem da F4a não conhece a coluna e trata como normal um evento `recebido` com `suspenso = true` (gravado na suspensão e ainda pendente), respondendo-o retroativamente quando o reprocesso ou a reentrega da Evolution o tomar. Hoje não acontece (o único cliente está `ativo`); antes de voltar com algum cliente suspenso, confira `SELECT count(*) FROM webhook_evento WHERE estado = 'recebido' AND suspenso` e deixe zerar (ou marque `tratado`) antes de subir a anterior.

### Backup, restaurar e contar no PostgreSQL

- `backup.sh`: com a linha da instalação em `.banco-pg`, faz `pg_dump` (`--clean --if-exists`, pelo superusuário do container) do banco novo em
  `assistente-pg-<data>.sql.gz[.age]` (PESSOAL) e, com o ATENDIMENTO ligado, `atendimento-pg-<data>.sql.gz.age`; cifrado como a Evolution (sempre,
  com o ATENDIMENTO ligado). O `assistente-<data>.tar.gz` passa a levar só a pasta `memoria/` (o SQLite parado do volume não é backup). 14 dias.
- `restaurar.sh <dump>`: `assistente-pg-*.sql.gz[.age]` ou `atendimento-pg-*.sql.gz.age` (com `AGE_IDENTIDADE=<chave privada>` se `.age`) para
  a aplicação, restaura dentro do banco existente e sobe de novo. O tar das instalações no PostgreSQL restaura só `memoria/`.
- `contar.sh [serviço]`: conta **todas** as tabelas do schema `public` do banco da instalação (e, desde a F4a, as do schema `equipe`, com o prefixo `equipe.`)
  mais os arquivos de `memoria/`; com um caminho de SQLite, conta como antes.

### Migrar os dados do SQLite à mão (ensaio em cópia)

O migrador roda a partir da imagem do Java, sem subir a aplicação, e **só lê** o SQLite (versão 17 do schema). O deploy faz exatamente isto; à mão
serve para o ensaio numa cópia:

```bash
# A senha do DONO do schema vai só pelo ambiente, lida do .env (nunca digitada na linha de comando nem passada como argumento);
# o SQLite é a CÓPIA, vista de dentro do container.
(export PG_MIGRADOR_SENHA="$(grep '^PG_PESSOAL_DONO_SENHA=' .env | cut -d= -f2-)"
docker compose run --rm --no-deps -T -e PG_MIGRADOR_SENHA --entrypoint java assistente-java \
    -cp /app/assistente.jar -Dloader.main=br.com.confirmia.assistente.base.banco.migracao.MigradorCli \
    org.springframework.boot.loader.launch.PropertiesLauncher \
    --sqlite /dados/copia.db --url jdbc:postgresql://postgres:5432/assistente_pessoal \
    --usuario assistente_pessoal_dono --fuso UTC --aplicar-schema --usuario-app assistente_pessoal_app)
```

- `--fuso`: o fuso em que a instalação gravou as datas sem deslocamento (**PESSOAL: `UTC`**, container sem `TZ`; **ATENDIMENTO:
  `America/Sao_Paulo`**). Datas com `+00:00` ou `Z` valem pelo próprio deslocamento.
- `--aplicar-schema --usuario-app`: roda antes o Flyway como o dono. Sem elas, o destino já precisa estar migrado pelo Flyway.
- Recusa destino com dados e valor fora do tipo (data inválida, boolean fora de 0 e 1, JSON quebrado): diz tabela, linha (rowid) e coluna,
  nunca o conteúdo, e desfaz tudo (uma transação só).
- Pula `historico_migrado`, `schema_migracao` e as chaves `migracao_v1*` da `meta` (o histórico do Python v1 saiu).
- Ao fim imprime a **conferência**: por tabela, a contagem na origem e no destino e o hash de todas as linhas em forma canônica, calculado
  igual dos dois lados (`OK` ou `DIVERGE`). Só contagens e hashes; divergência desfaz a transação. Saída 0 migrou e conferiu; 1 recusou ou falhou;
  2 uso incorreto.
- O ensaio é numa **cópia** do banco, num PostgreSQL de teste, fora do repo; a cópia se apaga depois e só a conferência é guardada.

### Pendências que ficam fora desta troca

`monitorar.sh` não conhece o banco novo. O `atendimento.sh` foi adaptado ao PostgreSQL na F1d (seção "O banco que o `atendimento.sh` lê", acima): só recusa o estado
impossível (imagem do SQLite com o ATENDIMENTO no `.banco-pg`).

### Cadastro por e-mail (C2, V17): variáveis do `.env.atendimento`

Tudo atrás da chave `CADASTRO_ABERTO` (padrão `false`: a produção segue idêntica). Só os nomes; os valores nunca vão para o repositório, log ou resposta.

- `EMAIL_API_KEY` (segredo): a chave do provedor de e-mail (Resend). Sem ela o carteiro fica desligado e o cadastro responde `503 email_indisponivel` (a ativação pela equipe segue com a senha temporária).
- `CADASTRO_ABERTO`: `true` liga as rotas públicas do cadastro e os links "Criar conta" e "Esqueci a senha" no login.
- `ENDERECO_PUBLICO_DO_PAINEL`: o endereço dos links dos e-mails (padrão `https://app.deuretorno.com.br`).
### Medição do cadastro (spec medicao-do-cadastro): variáveis do `.env.atendimento`

Tudo desligado por padrão: sem estas variáveis o painel não carrega script, não faz requisição e não guarda nada. Não são segredos (o navegador precisa dos valores).

- `MEDICAO_UMAMI_ATIVO` (`true` liga), `MEDICAO_UMAMI_SCRIPT_URL` (https, o `script.js` do Umami) e `MEDICAO_UMAMI_WEBSITE_ID` (UUID do site no Umami; o Umami não usa cookies). Ligada sem a URL https ou sem o UUID, continua desligada.
- `MEDICAO_META_PIXEL_ATIVO` (`true` liga) e `MEDICAO_META_PIXEL_ID` (só dígitos). O pixel só carrega depois do "Aceitar" no aviso de cookies do cadastro.
- Eventos: `cadastro_criado` e `email_confirmado` (Umami) e `CompleteRegistration` (pixel, ao criar o cadastro). Ligar só no dia de anunciar, com a Política de privacidade já no ar.

- `EMAIL_DA_EQUIPE`: quem recebe os avisos da equipe: cota de e-mails a 80% e, desde a C3, "cadastro enviado" quando um cliente envia o formulário de ativação (o endereço de contato da equipe é daqui, nunca do código). Vazio, esses avisos não saem (a fila de cadastros do painel mostra o cadastro de qualquer jeito).
- `EMAIL_REMETENTE`, `EMAIL_RESPONDER_PARA`, `EMAIL_URL`, `EMAIL_PROVEDOR`: remetente (domínio verificado no provedor), endereço de resposta, URL da API e provedor (`resend`).
- Cota do plano grátis: `assistente.email.limite-diario=90` e `assistente.email.limite-mensal=2900` (propriedades; a reserva de 10 por dia fica para os e-mails da operação).
- A volta de 17 para 16 não tem script: a imagem anterior sobe sobre o banco na V17 (`atualizar-java.sh`, `versao_compativel_com`).

### Entrar com Google (C4, sem migração): variáveis do `.env.atendimento`

Tudo atrás da chave `GOOGLE_LOGIN_ATIVO` (padrão `false`: as rotas `/api/conta/google/**` dão 404 e `GET /api/conta/config` diz `google: false`). Só os nomes; os valores nunca vão para o repositório, log, resposta ou banco.

- `GOOGLE_LOGIN_ATIVO`: `true` liga o "Entrar com Google" (login e cadastro). Só funciona com as duas variáveis abaixo.
- `GOOGLE_OAUTH_CLIENT_ID` e `GOOGLE_OAUTH_CLIENT_SECRET` (segredo): o cliente OAuth do Google Cloud. A URI de retorno autorizada no Google é `<ENDERECO_PUBLICO_DO_PAINEL>/api/conta/google/retorno` (em produção `https://app.deuretorno.com.br/api/conta/google/retorno`) e os escopos são `openid email profile`.
- As URLs do Google (`assistente.conta.google.autorizacao-url`, `token-url`, `jwks-url`), os emissores aceitos do `id_token` e o prazo das chamadas são propriedades com o valor do Google como padrão; só os testes as trocam (loopback).
- Smoke em navegador real (antes de ligar a chave): entrar com Google do início ao fim, no login e no cadastro, em Chrome e Safari/iPhone. Os cookies `__Host-dr_oauth` (10 min) e `__Host-dr_troca` (60 s; 10 min para o usuário novo ler os termos) são HttpOnly, Secure e SameSite=Lax: conferir que o `__Host-dr_troca` chega no POST `/api/conta/google/trocar` logo depois do retorno vindo de accounts.google.com, e que um link `#c=` aberto em outro navegador dá erro.
- Sem migração: usa `equipe.cadastro.google_sub`, `equipe.codigo` (tipo `google`) e `identidade_do_usuario`, da V17. Voltar a imagem não exige nada no banco.

### Cobrança no Asaas (spec A, V29): variáveis do `.env.atendimento` e o webhook

Tudo atrás de chaves desligadas (padrão): com elas a produção segue idêntica. Só os nomes; os valores nunca vão para o repositório, log, resposta ou banco (o `ASAAS_API_KEY` vai entre aspas simples no `.env`, porque começa por `$`).

- `COBRANCA_REGUA_MODO`: `desligada` (padrão), `simulacao` (a régua só loga "régua (simulação): cliente N iria de X para Y"; a prévia está em `GET /api/equipe/cobranca/previa`) ou `ativa` (suspende no 5º dia de atraso, cancela no 15º e reativa ao pagar). Ligue `simulacao` por um dia antes de `ativa`.
- `ASAAS_ATIVO`: `true` liga o cliente HTTP do Asaas ("Ligar no Asaas", "Sincronizar", cancelamento e correção de valor). Exige `ASAAS_API_KEY` e `ASAAS_URL`.
- `ASAAS_URL`: sem padrão. Produção `https://api.asaas.com/v3`; sandbox `https://api-sandbox.asaas.com/v3`. A subida recusa chave de sandbox com URL de produção e o contrário.
- `ASAAS_API_KEY` (segredo): a chave da API do Asaas (`$aact_hmlg_...` no sandbox, `$aact_prod_...` em produção).
- `ASAAS_WEBHOOK_ATIVO`: `true` liga `POST /api/asaas/webhook` (desligado, a rota dá `404`), o reprocesso da caixa e a conciliação diária das 06:00. Exige `ASAAS_ATIVO`.
- `ASAAS_WEBHOOK_TOKEN` (segredo): 32 ou mais caracteres aleatórios; o Asaas o manda no cabeçalho `asaas-access-token`. Sem ele, todo webhook recebe `401`.
- Propriedades (sem variável): `assistente.cobranca.regua.{intervalo, dias-para-suspender, dias-para-cancelar, aviso-fim-do-teste-dias}` (1 h, 5, 15, 3), `assistente.cobranca.webhook.{corpo-maximo, reprocesso.intervalo, reprocesso.prazo, reprocesso.tentativas}` (64 KiB, 60 s, 10 min, 5), `assistente.cobranca.conciliacao.horario` (06:00), `assistente.cobranca.expurgo-eventos-dias` (30) e `assistente.cobranca.cartao-na-ativacao` (`false`: com ela ligada, aprovar um cadastro exige o cartão confirmado pelo Asaas ou a cortesia).
- O preço dos planos não é variável: mora em `equipe.preco_do_plano` (semente da V29) e a equipe o muda pelo painel, sem deploy.

**Webhook no painel do Asaas:** URL `https://app.deuretorno.com.br/api/asaas/webhook`, o token acima, os eventos `PAYMENT_*` marcados, fila não sequencial (a ordem não importa: o código lê a cobrança no Asaas). Depois de qualquer queda do servidor, **confira a fila do webhook no painel do Asaas** (ele a pausa depois de falhas seguidas; reative lá). Para desligar: desative o webhook no painel do Asaas **antes** de pôr `ASAAS_WEBHOOK_ATIVO=false` (senão o `404` faz o Asaas pausar a fila).

**Homologação (spec A, D20):** (1) suíte com o Asaas falso; (2) produção com a chave e a URL **do sandbox**, as chaves ligadas, o webhook do sandbox apontando para a URL acima, um cliente de teste interno e os cartões de teste do sandbox; (3) uma semana estável, trocar para a chave e a URL de produção, refazer o webhook no Asaas de produção, uma assinatura real pequena do dono e o estorno.

**Webhook, o que o sandbox confirmou (spec AS, Lote 1):**
- Fila **não sequencial** (`NON_SEQUENTIALLY`): a ordem dos eventos não importa, o código lê a cobrança no Asaas.
- Eventos: `PAYMENT_*` e `SUBSCRIPTION_CREATED` (liga a assinatura que nasce do checkout do cartão; o id da assinatura fica na coluna `asaas_cobranca_id` da caixa). Os demais `SUBSCRIPTION_*` não são necessários.
- O Asaas **interrompe a fila depois de 15 falhas seguidas** e avisa por e-mail; até reativar no painel nada chega. A conciliação diária (06:00) cobre as cobranças e os checkouts pendentes com até 24 h de atraso. Depois de qualquer queda, confira a fila e reative.
- O cartão no teste usa `POST /v3/checkouts` (`RECURRENT`); o link vale 24 h (`minutesToExpire` 1440) e a página volta para `/plano` do app (`assistente.conta.endereco-publico`).

**Checklist da virada para produção (o dia do CNPJ).** Pré-requisitos: CNPJ ativo; conta PJ do Asaas aberta no CNPJ e aprovada para cartão recorrente; taxas conferidas; notificações só por e-mail.
1. Gerar a chave de produção (`$aact_prod_...`) e um token de webhook **novo** (não reaproveitar o do sandbox).
2. No `.env` do ATENDIMENTO na VPS: `ASAAS_URL=https://api.asaas.com/v3`, `ASAAS_API_KEY='$aact_prod_...'` (aspas simples), `ASAAS_WEBHOOK_TOKEN=...`, `ASAAS_ATIVO=true`, `ASAAS_WEBHOOK_ATIVO=true`, `COBRANCA_REGUA_MODO=simulacao`.
3. Reiniciar. A subida tem de passar (ela recusa chave e URL de ambientes trocados).
4. No painel de **produção** do Asaas: webhook `https://app.deuretorno.com.br/api/asaas/webhook`, token novo, eventos `PAYMENT_*` e `SUBSCRIPTION_CREATED`, fila não sequencial. Desativar o webhook do sandbox que apontava para a produção, se existir.
5. Os ids do sandbox gravados no banco (`asaas_cliente_id`, `asaas_assinatura_id`, `asaas_checkout_id`, `asaas_parcelamento_id`) **não valem** em produção: limpar os clientes de teste internos antes; nenhum cliente real pode ter id do sandbox.
6. Assinatura real do dono no plano mensal, pagar com cartão próprio, ver o evento tratado, **estornar** no painel e ver o estorno avisar a equipe sem suspender.
7. `COBRANCA_REGUA_MODO=simulacao` por 2 a 3 dias, ler a prévia (`previa`) e o log; então `ativa`.
8. Pilotos: encerrar a cortesia com data e ligar a cobrança de cada um (1º vencimento = data combinada).
9. Termos v4 (CNPJ, cartão no teste e anual 12x) publicados antes do primeiro cliente pagante.
10. Conferir a V55 aplicada (deploy automático) e, no painel da equipe, que "Gerar link do cartão" devolve um link da produção (`https://www.asaas.com/...`).

**Voltar:** `COBRANCA_REGUA_MODO=desligada` (reinício, sem deploy) para a régua; `ASAAS_ATIVO=false` para o Asaas (as rotas somem; os ids gravados ficam); a imagem anterior roda sobre a V29 (`versao_compativel_com`: 29 como 28; as situações já gravadas ficam e a equipe reativa por SQL do dono do schema).
