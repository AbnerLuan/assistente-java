# F1d — `atendimento.sh` no PostgreSQL

## Objetivo
Depois da troca da F1c o `deploy/vps/atendimento.sh` ficou bloqueado (`ligar`, `conferir` e `abrir` recusam quando a imagem é a do
PostgreSQL ou o ATENDIMENTO está no `.banco-pg`). Em produção o ATENDIMENTO está ligado e migra na troca; sem esta entrega o dono não
consegue conferir nem reabrir o atendimento depois dela. O script passa a ler o PostgreSQL quando o ATENDIMENTO está nele e segue lendo
o SQLite quando não está.

## Decisões
- **D1 (sessão, 2026-11-24): qual banco.** O modo é `pg` quando a imagem `assistente-java:atual` tem o label `br.com.confirmia.banco=pg1`
  (é o que a aplicação vai abrir), senão `sqlite`. O marcador `.banco-pg` (linha `atendimento`) só decide a recusa do caso impossível (D2) e se
  o `ligar` precisa gravar a linha (D6). Modo `sqlite` = o comportamento atual, byte a byte (a suíte da 19a segue verde sem mudar).
- **D2 (sessão): o que continua recusado.** Só o estado impossível: imagem do SQLite (sem o label `pg1`) com o ATENDIMENTO no `.banco-pg`
  (ela abriria um banco parado). `ligar`, `conferir` e `abrir` recusam com `RECUSADO` e não tocam em nada; `desligar` segue valendo. Imagem `pg1`
  sem linha do ATENDIMENTO **não** é recusa geral: é o caso do ATENDIMENTO desligado na troca, tratado em D5.
- **D3 (sessão): como lê o PostgreSQL.** `docker compose exec -T postgres psql` como o resto da F1c (`contar.sh`, `postgres-assistente.sh`),
  no banco `assistente_atendimento`, só leitura (`PGOPTIONS=-c default_transaction_read_only=on`), com o superusuário do container
  (`PG_SUPERUSUARIO`, padrão `evolution`) pelo socket local: **nenhuma senha em argumento, no ambiente, em log ou na saída**. Desvio do pedido
  "usuário do ATENDIMENTO": o usuário `_app` não tem acesso a `flyway_schema_history` (V2 revoga) e a conferência do schema precisa dela; o `_dono`
  e o `_app` pediriam a senha, que o script nunca leria. O superusuário só lê (transação somente leitura) e só o banco do ATENDIMENTO.
- **D4 (sessão): a conferência do schema.** No lugar de `schema_migracao = 17`: a versão máxima bem-sucedida de `flyway_schema_history` contra a
  maior `V<n>__*.sql` de `$PASTA/src/main/resources/db/migration` (o checkout que o deploy acabou de resetar para o SHA da imagem; sem número
  fixo no script que envelheça). Igual: ok. Maior que a esperada: recusa. Menor: **aviso**, não recusa (o Flyway aplica o que falta ao subir; recusar
  impediria o `ligar` depois de um deploy com migração nova). Alguma migração com `success = false`: recusa. Nenhuma migração a achar no checkout:
  recusa. `conferir` (aplicação no ar) exige igual.
- **D5 (dono, 2026-11-24, pedido desta entrega): ATENDIMENTO desligado na troca.** Com a imagem `pg1`, sem a linha `atendimento` no `.banco-pg` e com
  SQLite do ATENDIMENTO com dados (`conversa`, `mensagem` ou número `atend-*`), o `ligar` **recusa** (subir criaria um banco vazio e os dados
  do SQLite ficariam de fora), dizendo para migrar primeiro. SQLite ausente (instalação nova) ou sem dados: segue. SQLite que existe e não lê:
  recusa. O script **não migra** (a migração é do `atualizar-java.sh`; um caminho para migrar o ATENDIMENTO desligado fica em pendência).
- **D6 (sessão): a linha do `.banco-pg`.** Ao ligar com sucesso no modo `pg` sem a linha `atendimento` (instalação nova ou banco já migrado à mão),
  o `ligar` grava `atendimento <data> <sha> -` (cópia `-`: sem SQLite a guardar), depois do marcador `.atendimento`; sem ela o `backup.sh`,
  o `contar.sh` e o `restaurar.sh` tratariam o banco como SQLite. Se a gravação falha, o `ligar` desfaz como em qualquer falha.
- **D7 (sessão): backup frio no PostgreSQL.** `pg_dump --clean --if-exists assistente_atendimento | gzip | age -r` →
  `atendimento-pg-pre-ligar-<data>.sql.gz.age` (por pipe, `.parcial` e `mv`; o claro nunca toca o disco), mais o tar cifrado de sempre
  (`atendimento-pre-ligar-<data>.tar.gz.age`) levando só `memoria/` do volume (o `memoria.db` parado no volume é sobra da troca, não é backup).
- **D8 (sessão): o que continua igual.** Volume existente e fora de uso, `.env.atendimento`, memória, Caddy, modos com IA, webhooks, Evolution.
  `desligar` e o estado do Caddy não leem banco. `monitorar.sh` fica fora (pendência da F1c).

## Escopo
- `atendimento.sh`: modo do banco (D1), recusa só do impossível (D2), leitor do PostgreSQL com SQL por modo, conferência do Flyway (D4),
  recusa do SQLite não migrado (D5), `backup_frio` por `pg_dump` (D7), `conferir_tudo` no PostgreSQL (saúde, números, modos, versão do Flyway,
  `ERROR` do `log_servidor` desde a subida no PG, `contar.sh`), linha do `.banco-pg` (D6).
- Testes em `deploy/tests/` (`test_atendimento_pg.py`, `falsos_f1d.py`) e ajuste dos testes da recusa da F1c (`CAF1c_RecusaEnquantoNoPostgres`).
- `deploy/vps/README.md` (runbook) e `docs/pendencias.md`.

## Fora do escopo
- Migrar o ATENDIMENTO desligado na troca (D5 só recusa e orienta); `monitorar.sh`; mudar `atualizar-java.sh`, `backup.sh`, `contar.sh`,
  `restaurar.sh`, `voltar-para-sqlite.sh`, `comum.sh`; código Java; contrato da API; falar com a VPS.

## Arquivos e interfaces
- `deploy/vps/atendimento.sh` (mesma interface: `ligar [--confirmo-modos] | conferir | abrir | desligar`, saídas 0/1/2).
- `deploy/tests/test_atendimento_pg.py`, `deploy/tests/falsos_f1d.py` (novos); `deploy/tests/test_atendimento.py` (recusa da F1c reescrita).
- `deploy/vps/README.md`, `docs/pendencias.md`. Sem migration, sem endpoint.

## Critérios de aceite
- **CAF1d.1** Dado a imagem sem o label `pg1`, quando `ligar`, `conferir` ou `abrir` rodam, então o comportamento e a suíte da 19a são os de antes
  (SQLite, `schema_migracao`).
- **CAF1d.2** Dado a imagem sem `pg1` e a linha `atendimento` no `.banco-pg`, quando `ligar`, `conferir` ou `abrir`, então `RECUSADO` (exit 1),
  nenhum `up`, `stop`, `run` ou backup e nenhuma mudança de marcador; `desligar` segue funcionando.
- **CAF1d.3** Dado a imagem `pg1` e o ATENDIMENTO no `.banco-pg`, quando `ligar` roda, então as pré-condições leem o PostgreSQL por
  `compose exec -T postgres psql -d assistente_atendimento` (somente leitura), sem `sqlite3` nem `schema_migracao`, e sem senha em argumento ou saída.
- **CAF1d.4** Dado o histórico do Flyway, quando `ligar` confere, então versão igual à maior migração do checkout passa; maior recusa; menor passa com
  `AVISO`; `success = false` recusa; leitura impossível do banco recusa; sem histórico e sem SQLite com dados passa (instalação nova).
- **CAF1d.5** Dado o `ligar` no modo `pg`, quando o backup frio roda, então grava `atendimento-pg-pre-ligar-*.sql.gz.age` (cifrado por pipe, sem
  arquivo claro nem `.parcial` ao falhar) e o tar `atendimento-pre-ligar-*.tar.gz.age` só com `memoria/`; falha de `pg_dump` ou `age` não sobe nada.
- **CAF1d.6** Dado o `ligar` verde no modo `pg`, quando termina, então o serviço subiu sem tráfego, os webhooks conferem com os números lidos do PG,
  `.atendimento` diz `ligado`, o Caddy segue `fechado`, e a linha `atendimento ... -` entra no `.banco-pg` só se não existia (sem duplicar).
- **CAF1d.7** Dado a imagem `pg1`, sem a linha `atendimento` e SQLite do ATENDIMENTO com dados, quando `ligar`, então recusa dizendo para migrar
  primeiro, sem backup nem `up`; SQLite sem dados ou ausente liga; SQLite ilegível recusa.
- **CAF1d.8** Dado o ATENDIMENTO ligado no modo `pg`, quando `conferir` roda, então confere saúde, `GET /`, Evolution, webhooks, modos (lidos do PG),
  versão do Flyway igual, `ERROR` do `log_servidor` desde a subida (lido do PG; ≥ 1 vira `PROBLEMA`) e a contagem do `contar.sh`; sai 0 verde ou 1 com
  cada `PROBLEMA`; só lê.
- **CAF1d.9** Dado o `conferir` verde no modo `pg`, quando `abrir` roda, então troca o Caddy como na 19a; com o `conferir` vermelho nada é aberto.
- **CAF1d.10** Dado qualquer subcomando no modo `pg`, então nenhuma senha `PG_*` nem valor do `.env` aparece na saída ou nos argumentos, nenhum
  SQL de escrita, nenhum `down`, `volume rm` ou `prune`, e só o serviço do ATENDIMENTO é parado ou recriado.
- **CAF1d.11** O README (runbook do atendimento e "pendências da F1c") e `docs/pendencias.md` descrevem o modo `pg`, a recusa do impossível, o SQLite
  não migrado e o que ficou fora.

## Testes exigidos
- CAF1d.1 → a suíte `test_atendimento.py` inteira (SQLite) segue verde.
- CAF1d.2 → recusa dos três subcomandos com imagem do SQLite + linha, sem efeito colateral; `desligar` ok.
- CAF1d.3, .4 → `ligar` com docker falso que responde ao `psql`: leitura só pelo `exec postgres psql`, `PGOPTIONS` somente leitura, tabela
  de versões (igual, maior, menor, falhada, ilegível, sem histórico).
- CAF1d.5 → conteúdo e nomes dos dois arquivos; `pg_dump` ou `age` que falha deixa o destino vazio.
- CAF1d.6, .7 → caminho feliz na ordem, linha do `.banco-pg`, SQLite com e sem dados, ilegível.
- CAF1d.8, .9 → `conferir` verde e cada problema; `abrir` com `conferir` vermelho.
- CAF1d.10 → varredura do log do falso (senhas sintéticas, `down`, escrita) em todos os subcomandos.
- CAF1d.11 → teste de texto do README.

## Verificação ponta a ponta
- `cd deploy/tests && python -m unittest discover` verde (falsos de docker, git, flock, age, curl; nunca a VPS nem rede).
- Depois do deploy com a troca (ação do dono, na VPS): `atendimento.sh conferir` verde (modo `pg`), `atendimento.sh abrir` só se o atendimento estava aberto
  e fechou na troca.
