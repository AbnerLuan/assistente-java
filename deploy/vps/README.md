# Runbook da VPS: Assistente em Java (spec 18c e 18d)

Todos os passos são do dono, na VPS como o usuário `deploy` ou no GitHub. Nada aqui é executado por agente.
O Python segue como produção até a `ida` (passo 10). Os passos 1 a 9 não mudam nada do que atende: sem o marcador
`/opt/assistente-java/.trocado`, o deploy do Java só baixa imagens.

## Scripts desta pasta

| Script | Para quê |
|---|---|
| `atualizar-java.sh` | deploy do CI (por SSH, `deploy <sha>`): baixa a imagem testada e, depois da troca, sobe com rollback |
| `trocar.sh ida` / `trocar.sh volta` | a troca do PESSOAL entre o Python e o Java (mesma trava do deploy) |
| `monitorar.sh` | cron de 5 em 5 min: saúde, WhatsApp, webhook, laço 440 e painel; avisa o `HC_MONITOR_URL` |
| `backup.sh` | cron diário: `assistente-<data>.tar.gz` (banco consistente) e `evolution-<data>.sql.gz.age` (cifrado com `BACKUP_AGE_RECIPIENT` do `.env`; sem a variável sai `.sql.gz` aberto com WARNING no log) em `/var/backups/assistente`, 14 dias |
| `atendimento.sh ligar\|conferir\|abrir\|desligar` | o ATENDIMENTO do Java (spec 19a, seção "Atendimento" abaixo): liga sem tráfego público, confere, abre o domínio e desliga |
| `restaurar.sh` | restaura um backup (`.age` com `AGE_IDENTIDADE=<chave privada>`); o que estava em `/dados` vai para `/dados/anterior-<data>/` |
| `contar.sh` | conta as linhas das tabelas, para comparar antes e depois (mesma saída do `contar.py` do Python) |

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

Uma cópia do `.env` do Python, para os segredos serem os mesmos (sessões do painel, tokens dos webhooks, Evolution
conectada sem QR novo). Nunca imprima o arquivo.

```bash
install -m 600 /opt/assistente/.env /opt/assistente-java/.env
```

O `trocar.sh` nunca cria o `.env`. As linhas `COMPOSE_PROFILES` e `ATENDIMENTO_*` que vierem junto não têm efeito.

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
  `SMOKE_USUARIO` e `SMOKE_SENHA` (os mesmos do Python, o banco é o mesmo) e `PYTHON_REPO_KEY` (a privada de uma deploy
  key só de leitura em `AbnerLuan/assistente-py`).

## 7. Conferência

```bash
docker volume ls --filter name=assistente_   # os oito volumes: dados, evolution_data, evolution_store,
                                             # postgres_data, redis_data, modelos, caddy_data, caddy_config
docker network ls                            # a rede proxy
```

Se o prefixo for outro (um `COMPOSE_PROJECT_NAME` no `.env`), pare e corrija a spec antes de seguir.

## 8. Primeiro deploy

`workflow_dispatch` do deploy no GitHub do Java. O fim da saída deve trazer `ESTADO=preparado`.

## 9. Checklist pré-troca

- [ ] 18a a 18e mergeadas e a homologação verde;
- [ ] o último deploy do Java verde, com `ESTADO=preparado`;
- [ ] as DD decididas e anotadas em `docs/pendencias.md`;
- [ ] o `backup.sh` do Python rodado e a cópia baixada no PC (`baixar-backup.ps1`);
- [ ] o secret `VPS_HOST` do repo Python apagado (ou o workflow dele desligado), DD2;
- [ ] os outros projetos avisados da janela (DD5);
- [ ] `sudo -n true` funciona para o `deploy` (a ida e a volta usam `sudo -n systemctl disable|enable assistente`);
- [ ] o plano de volta relido.

## 10. Ida

```bash
/opt/assistente-java/deploy/vps/trocar.sh ida
```

O script recusa, sem mudar nada, se faltar qualquer pré-condição (marcador, imagens, `.env` com modo 600 e segredos,
`sudo -n` sem senha, volumes, só containers do projeto `assistente` (nem parados) usando os volumes, rede `proxy`,
compose, schema 17, a linha do `authorized_keys` com o `command=` do Python e as duas linhas do cron do Python,
`crontab -l` legível). Depois: backup do Python, `sudo -n systemctl disable assistente` (a unit sobe a pilha do Python
no boot e religaria o Python contra os volumes do Java), desliga a chave do CI e o cron do Python (linhas com a marca
`# trocar.sh`; as linhas da Central e de outros projetos não são tocadas), `down` do Python **sem `-v`**, confere volumes e portas livres, sobe o Java,
espera saúde, Caddy, `GET /` e a Evolution `open`, e cria o marcador. Qualquer falha desse ponto em diante roda a
volta sozinha (`troca desfeita`, saída 1). Saída 2: o Python não subiu, veja "Banco danificado" abaixo.

Em seguida, a verificação pós-troca e a DD8 (mensagem do celular e resposta):

1. `docker compose ps` em `/opt/assistente-java`: tudo `healthy` (o Caddy rodando) e nenhum container do projeto `assistente`.
2. `curl -s https://<painel>/` dá `{"status":"ok"}` e `/admin/` dá o HTML; os sites dos outros projetos respondem.
3. Login no painel, a lista de conversas e o `/admin/logs` com as linhas da subida.
4. `deploy/vps/monitorar.sh` sai com `0`.
5. `docker stats --no-stream`: o Java abaixo de 80% de 512m.
6. `deploy/vps/contar.sh` (via `docker compose exec`, ver o cabeçalho dele) igual ao de antes.

## 11. Volta

```bash
/opt/assistente-java/deploy/vps/trocar.sh volta
```

Desliga o Java (sem `-v`), confere volumes e portas, faz `down` (sem `-v`) do Python também (por isso a volta
pode ser repetida depois de uma que saiu com 2), religa a chave, o cron e a unit (`sudo -n systemctl enable assistente`) do Python (o `authorized_keys` e o
`crontab` voltam iguais aos de antes), sobe o Python, espera a saúde e remove o marcador. Depois, recoloque o
`VPS_HOST` no repo do Python e repita a DD8. Deploy ruim depois da troca não precisa da volta: o `atualizar-java.sh`
volta sozinho para `assistente-java:anterior`, e um revert na `main` implanta a versão de antes.

## 12. Proibições

- `docker compose down -v`, `docker volume rm` e `docker volume prune` (os volumes são os de produção);
- subir as duas pilhas ao mesmo tempo;
- `docker compose up` à mão em `/opt/assistente` com o marcador presente;
- editar à mão as linhas `# trocar.sh` do `authorized_keys` e do `crontab`;
- imprimir o `.env`.

## Banco danificado (último recurso, decisão do dono)

Qual pilha restaurar: o `restaurar.sh` desta pasta só serve com a pilha do **Java** de pé (ele recusa se um container
rodando de outro projeto usa os volumes). Se a falha foi na **volta** (saída 2) e a pilha ativa é a do Python,
restaure por ela, com o `deploy/restaurar.sh` de `/opt/assistente`. Resumo: Java ativo, `restaurar.sh` daqui;
Python ativo, o do Python.

1. `docker compose stop assistente-java`, em `/opt/assistente-java`;
2. `deploy/vps/restaurar.sh` com o backup do `trocar.sh` (a ida imprime o arquivo) ou com o diário;
3. anote a hora: o que entrou depois do backup se perde. O banco anterior fica em `/dados/anterior-<data>/`.

## Cron do Java (instalado pela ida)

```
*/5 * * * * /opt/assistente-java/deploy/vps/monitorar.sh >> /var/backups/assistente/monitor.log 2>&1 # trocar.sh
30 3 * * * /opt/assistente-java/deploy/vps/backup.sh # trocar.sh
```

`HC_MONITOR_URL`, `HC_BACKUP_URL` e `HC_NUMEROS_URL` (spec 07) continuam no `.env`.

## Atendimento (spec 19)

O perfil ATENDIMENTO roda como um segundo serviço da pilha do Java, `assistente-java-atendimento` (a mesma imagem, `PERFIL=ATENDIMENTO`,
profile `atendimento-java`, alias de rede `atendimento`), no lugar do `atendimento` do Python. **Ligar e abrir em produção cabem só ao
dono**, ou a quem ele autorizar na hora. Nenhum agente roda `ssh`, toca um `.env` real nem manda WhatsApp.

Estado: o arquivo `/opt/assistente-java/.atendimento` (`ligado` ou `aberto`, a data e o SHA). Sem ele o atendimento está desligado e todos os
scripts desta pasta se comportam como antes da spec 19. Só o `atendimento.sh` cria, troca e remove o marcador (a volta do `trocar.sh`
também remove). O domínio do atendimento (`ATENDIMENTO_ENDERECO`, no `.env`) responde o `503` de manutenção até o `abrir`.

### Uma vez, depois do primeiro deploy da 19a

O `caddy` ganhou a montagem `./caddy-estado:/etc/caddy/estado:ro` e o Caddyfile passou a importar o estado do atendimento. O container
precisa ser recriado **uma vez** para ter a montagem, com o `caddy-estado/atendimento.caddy` já criado pelo deploy (o `ESTADO=trocado`
cria o `fechado`):

```bash
cd /opt/assistente-java && ls caddy-estado/atendimento.caddy      # o fechado, criado pelo deploy
docker compose --project-directory /opt/assistente-java -f deploy/vps/docker-compose.yml up -d --no-deps caddy
```

O `atendimento.sh ligar` recusa sem a montagem. Os outros sites (`/opt/caddy-sites`) só têm um reinício de segundos do Caddy.

### Passos (a ordem da D10)

1. As specs 13a a 17 e a 19a mergeadas, e a homologação (19b) verde. Deploy da 19a com `ESTADO=trocado` e o PESSOAL igual.
2. A cópia do `.env.atendimento` (o dono, uma vez; os scripts nunca o criam nem o editam) e a conferência da DD19.5:

   ```bash
   install -m 600 /opt/assistente/.env.atendimento /opt/assistente-java/.env.atendimento
   ```

   O `WEBHOOK_SECRET` é o mesmo do Python (o token de cada webhook `atend-*` não muda) e **diferente** do `.env` do PESSOAL, assim como o
   `JWT_SECRET`. Não pode ter linha `CENTRAL_*`, `MEU_NUMERO`, `EVOLUTION_INSTANCE` nem `BOT_LID`. No `.env` do PESSOAL ficam o
   `ATENDIMENTO_ENDERECO` e o `BACKUP_AGE_RECIPIENT` (a chave pública do `age`; a privada fica fora da VPS).
3. `atendimento.sh ligar` (sem tráfego público; o domínio segue em `503`). Pré-condições, backup frio cifrado do volume
   (`atendimento-pre-ligar-<data>.tar.gz.age`), a contagem de números por modo e a espera do `healthy`. Se houver número em modo com IA
   (fora de `desligado` e `sombra`), recusa sem `--confirmo-modos` (DD19.2). Memória livre abaixo de 768 MB (`ATENDIMENTO_MEMORIA_MIN_MB`) recusa.
4. `atendimento.sh conferir`: só leitura (saúde, `GET /` de dentro do Caddy, `connectionState` e webhook de cada `atend-*`, `contar.sh`,
   linhas `ERROR` do `log_servidor`, estado do Caddy). O serviço não publica porta: antes de abrir, quem confere é o script.
5. `atendimento.sh abrir`: exige `ligado` e o conferir verde; troca o `caddy-estado/atendimento.caddy` para o `aberto` (arquivo temporário e
   `mv`), roda `caddy validate` e `caddy reload` (sem reiniciar o container) e confere pelo Caddy, com o `Host` de cada endereço, que `/` dá
   `200` e `/gateway/retorno` não dá `502`. Se algo falhar, volta o `fechado`.
6. O teste do dono (DD19.6), o `monitorar.sh` com saída `0` e o `backup.sh` à mão gerando os dois `.age`. A DD19.6: de um celular, uma
   mensagem a um número do atendimento em `sombra`; a conversa no painel do atendimento, a sugestão (se o provedor estiver configurado) e
   o `/admin/logs`; "Testar integração"; e o mesmo depois de um `desligar` seguido de `ligar` e `abrir`.

### Voltas

- **Só o atendimento** (`conferir` vermelho, resposta errada, decisão do dono): `atendimento.sh desligar`. Fecha o Caddy (o domínio volta ao
  `503`), faz `stop -t 100` e `rm -f` só desse serviço e remove o marcador. O volume `assistente_dados_atendimento` fica. Sai com `2` se o
  container não parar. O PESSOAL não é tocado.
- **Tudo para o Python:** `trocar.sh volta` leva o PESSOAL e o atendimento: faz o `down` com `--profile atendimento-java`, confere o
  volume do atendimento livre, remove o `.atendimento` e sobe o Python com o `atendimento` dele (o banco está no schema 17).
- **Deploy ruim com o atendimento ligado:** o `atualizar-java.sh` volta os três serviços (`transcritor`, `assistente-java` e
  `assistente-java-atendimento`) para o `:anterior` sozinho.
- **Banco do atendimento danificado:** `atendimento.sh desligar`, depois
  `AGE_IDENTIDADE=<chave privada> restaurar.sh /var/backups/assistente/atendimento-<data>.tar.gz.age` (a chave vem para a VPS só durante a
  restauração e sai com `shred -u`), e `atendimento.sh ligar` de novo. O que entrou depois do backup se perde: anote a hora.

### O que se perde e o que se preserva (item 4 do runbook do Python)

Perde-se o que a Evolution tentou entregar ao `atendimento` desde a troca do PESSOAL (o nome não resolvia). Na subida, a queda conta como
longa (mais de 10 min) e as respostas pendentes dos modos com IA são descartadas, como no Python; a próxima mensagem de cada cliente agenda
normalmente. Preserva-se o banco, os números, as sessões `atend-*` na Evolution (sem QR novo) e a idempotência pelo `wa_msg_id`.

### Proibições

- `docker compose down -v`, `docker volume rm` e `docker volume prune`;
- editar o `caddy-estado/` à mão (só o `atendimento.sh` troca o arquivo, com `validate` antes do `reload`);
- `up` do serviço `assistente-java-atendimento` sem o `atendimento.sh` (o profile existe para o `ligar` ser o único caminho);
- apagar ou editar o `.atendimento` à mão (o estado do Caddy e o do marcador andam juntos);
- tocar em `/opt/assistente` com o marcador presente, e imprimir o `.env` ou o `.env.atendimento`.

### Backup

Com o marcador, o `backup.sh` gera, além do `assistente-<data>.tar.gz`, o `atendimento-<data>.tar.gz.age` (`sqlite3 .backup` dentro do
`assistente-java-atendimento`) e o `evolution-<data>.sql.gz.age`, sempre cifrados com o `BACKUP_AGE_RECIPIENT` do `.env`. Sem a chave ou
sem o `age`, falha e pinga `/fail` sem gravar nada aberto. Sem o marcador, só a Evolution sai cifrada (se houver a chave). Mesmo destino e
14 dias; o `baixar-backup.ps1` segue servindo.
