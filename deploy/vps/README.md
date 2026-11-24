# Runbook da VPS: Assistente em Java (spec 18c e 18d)

Todos os passos são do dono, na VPS como o usuário `deploy` ou no GitHub. Nada aqui é executado por agente.
O Java é a produção dos dois perfis (PESSOAL desde 2026-11-22, ATENDIMENTO desde 2026-11-23). Os passos 1 a 8 montam a VPS;
o deploy é do CI (merge na `main`) e a volta de um deploy ruim é o rollback da imagem `:anterior`, do `atualizar-java.sh`.

## Scripts desta pasta

| Script | Para quê |
|---|---|
| `atualizar-java.sh` | deploy do CI (por SSH, `deploy <sha>`): baixa a imagem testada, sobe e confere a saúde, com rollback para `:anterior` |
| `monitorar.sh` | cron de 5 em 5 min: saúde, WhatsApp, webhook, laço 440 e painel; avisa o `HC_MONITOR_URL` |
| `backup.sh` | cron diário: `assistente-<data>.tar.gz` (banco consistente) e `evolution-<data>.sql.gz.age` (cifrado com `BACKUP_AGE_RECIPIENT` do `.env`; sem a variável sai `.sql.gz` aberto com WARNING no log) em `/var/backups/assistente`, 14 dias |
| `atendimento.sh ligar\|conferir\|abrir\|desligar` | o ATENDIMENTO do Java (spec 19a, seção "Atendimento" abaixo): liga sem tráfego público, confere, abre o domínio e desliga |
| `restaurar.sh` | restaura um backup (`.age` com `AGE_IDENTIDADE=<chave privada>`); o que estava em `/dados` vai para `/dados/anterior-<data>/` |
| `contar.sh` | conta as linhas das tabelas, para comparar antes e depois |
| `postgres-assistente.sh` | cria os bancos e usuários do Assistente no Postgres da Evolution (spec F1a, seção "PostgreSQL do Assistente" abaixo). **Não é chamado pelo deploy**: roda à mão, na F1c, com o ok do dono |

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
*/5 * * * * /opt/assistente-java/deploy/vps/monitorar.sh >> /var/backups/assistente/monitor.log 2>&1
30 3 * * * /opt/assistente-java/deploy/vps/backup.sh
```

`HC_MONITOR_URL`, `HC_BACKUP_URL` e `HC_NUMEROS_URL` (spec 07) continuam no `.env`.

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
3. `atendimento.sh ligar` (sem tráfego público; o domínio segue em `503`). Pré-condições, backup frio cifrado do volume
   (`atendimento-pre-ligar-<data>.tar.gz.age`), a contagem de números por modo e a espera do `healthy`. Se houver número em modo com IA
   (fora de `desligado` e `sombra`), recusa sem `--confirmo-modos` (DD19.2). Memória livre abaixo de 768 MB (`ATENDIMENTO_MEMORIA_MIN_MB`) recusa.
4. `atendimento.sh conferir`: só leitura (saúde, `GET /` de dentro do Caddy, `connectionState` e webhook de cada `atend-*`, `contar.sh`,
   linhas `ERROR` do `log_servidor`, estado do Caddy). O serviço não publica porta: antes de abrir, quem confere é o script.
5. `atendimento.sh abrir`: exige `ligado` e o conferir verde; troca o `deploy/vps/caddy/estado/atendimento.caddy` para o `aberto` (arquivo temporário e
   `mv`), roda `caddy validate` e `caddy reload` (sem reiniciar o container) e confere pelo Caddy, com o `Host` de cada endereço, que `/` dá
   `200` e `/gateway/retorno` não dá `502`. Se algo falhar, volta o `fechado`.
6. O teste do dono (DD19.6), o `monitorar.sh` com saída `0` e o `backup.sh` à mão gerando os dois `.age`. A DD19.6: de um celular, uma
   mensagem a um número do atendimento em `sombra`; a conversa no painel do atendimento, a sugestão (se o provedor estiver configurado) e
   o `/admin/logs`; "Testar integração"; e o mesmo depois de um `desligar` seguido de `ligar` e `abrir`.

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

A aplicação **segue no SQLite** até a F1c; o que a F1a traz para a VPS são só o script que cria os bancos e a ferramenta que migra os dados.
Nada aqui roda no deploy nem no cron.

### Senhas no `.env`

Quatro variáveis novas (nomes aqui; os valores ficam só no `.env` da VPS, modo 600, e nunca no repo, em log ou em argumento de comando):
`PG_PESSOAL_DONO_SENHA`, `PG_PESSOAL_APP_SENHA`, `PG_ATENDIMENTO_DONO_SENHA` e `PG_ATENDIMENTO_APP_SENHA` (16 caracteres ou mais cada uma).
O **dono** é o usuário do schema (só o Flyway e o migrador usam); a **aplicação** conecta com o outro, que não é dono das tabelas, não cria nem
altera nada e não passa por cima de RLS.

### Criar os bancos e usuários (uma vez, na F1c)

```bash
cd /opt/assistente-java && ./deploy/vps/postgres-assistente.sh
```

Cria `assistente_pessoal` e `assistente_atendimento`, cada um com `_dono` e `_app`, dentro do container `postgres` (o da Evolution, que não é
tocado). Idempotente: o que já existe fica como está, e a segunda rodada não manda SQL nenhum. Sem uma das senhas (ausente, vazia ou curta),
para com erro **antes** de criar qualquer coisa. Nenhuma senha vai para a saída.

### Migrar os dados do SQLite (ensaio em cópia; produção só com o ok do dono)

O migrador roda a partir da imagem do Java, sem subir a aplicação, e **só lê** o SQLite (versão 17 do schema):

```bash
# Na VPS, a partir da imagem (sem subir a aplicação). A senha do DONO do schema vai só pelo ambiente, lida do .env
# (nunca digitada na linha de comando nem passada como argumento); o SQLite é a CÓPIA, vista de dentro do container.
docker compose run --rm --no-deps --entrypoint java     -e PG_MIGRADOR_SENHA="$(grep '^PG_PESSOAL_DONO_SENHA=' .env | cut -d= -f2-)" assistente-java     -cp /app/assistente.jar -Dloader.main=br.com.confirmia.assistente.base.banco.migracao.MigradorCli     org.springframework.boot.loader.launch.PropertiesLauncher     --sqlite /dados/copia.db --url jdbc:postgresql://postgres:5432/assistente_pessoal     --usuario assistente_pessoal_dono --fuso UTC --aplicar-schema --usuario-app assistente_pessoal_app
```

O comando exato da troca (serviço, rede, caminho da cópia) é da F1c e roda só com o ok do dono.

- `--fuso`: o fuso em que a instalação gravou as datas sem deslocamento (**PESSOAL: `UTC`**, container sem `TZ`; **ATENDIMENTO:
  `America/Sao_Paulo`**). Datas com `+00:00` ou `Z` valem pelo próprio deslocamento.
- `--aplicar-schema --usuario-app`: roda antes o Flyway (V1 e V2) como o dono. Sem elas, o destino já precisa estar migrado pelo Flyway.
- Recusa destino com dados e valor fora do tipo (data inválida, boolean fora de 0 e 1, JSON quebrado): diz tabela, linha (rowid) e coluna,
  nunca o conteúdo, e desfaz tudo (uma transação só).
- Pula `historico_migrado`, `schema_migracao` e as chaves `migracao_v1*` da `meta` (o histórico do Python v1 saiu).
- Ao fim imprime a **conferência**: por tabela, a contagem na origem e no destino e o hash de todas as linhas em forma canônica, calculado
  igual dos dois lados. Só contagens e hashes; divergência desfaz a transação. Saída 0 migrou e conferiu; 1 recusou ou falhou; 2 uso incorreto.
- O ensaio é numa **cópia** do banco, num PostgreSQL de teste, fora do repo; a cópia se apaga depois e só a conferência é guardada.
