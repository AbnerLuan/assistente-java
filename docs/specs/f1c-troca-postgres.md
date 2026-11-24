# F1c — A troca: PESSOAL e ATENDIMENTO no PostgreSQL, com a API idêntica, migração na subida e volta

## Objetivo
Pôr as duas instalações no PostgreSQL (schema da F1a, SQL portável da F1b), com o contrato da API **idêntico** (datas,
JSON e booleanos saindo como hoje), a suíte rodando no PostgreSQL, a migração dos dados feita pelo deploy numa janela de
um a dois minutos e a volta para o SQLite testada. Sai o código que só existia por causa do SQLite.

## Decisões
- **D1 (dono, 2026-11-24):** contrato estável, conversão na borda; dois usuários por banco; migração com ensaio,
  conferência e volta. **O merge desta spec e a migração em produção só com o ok do dono** (o merge dispara a troca).
- **D2 (sessão, levantamento de 2026-11-24 em `docs/fundacao/progresso.md`):** escrita e comparação de datas sem
  mudar o código: conexão com `stringtype=unspecified` e `TimeZone` da sessão igual ao fuso da instalação, de modo que o
  texto sem fuso que o código já manda (`uuuu-MM-dd'T'HH:mm:ss`, com `.SSS` no log, com `+00:00` no lembrete) é lido
  pelo PostgreSQL como o mesmo instante. O fuso da sessão e o do `Clock` saem da **mesma** configuração
  (`assistente.fuso`, padrão o fuso da JVM, que é o de hoje).
- **D3 (sessão):** leitura na borda, num lugar só: um adaptador do `DataSource` (proxy do `ResultSet`) que devolve
  - data (`timestamptz`) como o texto de hoje, no fuso da instalação, pela regra da coluna: `uuuu-MM-dd'T'HH:mm:ss` em
    geral, `.SSS` em `log_servidor.criado_em`, `+00:00` em `central_lembrete.lembrar_em`;
  - `json`/`jsonb` como `String` (o texto guardado);
  - `boolean` lido por `getObject`/`getInt`/mapper genérico como `Integer` 0/1 (é o que o JSON da API mostra hoje nos
    mapas genéricos); `getBoolean` segue devolvendo `boolean`.
  Assim os ~25 `getString`, os mappers genéricos (`LinhaDoBanco`, `RepositorioDeConversas.linha`, `listOfRows`), os
  casts `(String)`/`(Number)`, `MomentoDoBanco` e os `compareTo` de texto continuam corretos sem mexer em cada um.
- **D4 (sessão):** `json` (texto preservado) no lugar de `jsonb` em `horario_json`, `alvo`, `fontes_json`,
  `headers_json`, `dados_json` e `mensagens_json`: o texto ou a ordem das chaves chega à API, e o `jsonb` reordena e
  recusa `\u0000`. `ferramentas_json` e `comandos_autorizados_json` (só lidos com parse) ficam `jsonb`. Desvio do
  README ("JSON em jsonb") registrado: o contrato estável manda.
- **D5 (sessão):** tipos ajustados em `V3`: `conversa.limite_avisado_em` vira `date` (guarda só a data);
  `central_revisao.gerada_em` e `central_lembrete.lembrar_em` viram `text` (vêm crus da Central e são chave; o lembrete
  já normaliza quando legível); índices parciais com predicado booleano (`WHERE NOT cancelado`, `WHERE principal`).
- **D6 (sessão, decisão 2 do dono):** pool continua com **1 conexão** nesta spec: com uma instância só, as travas de hoje
  (`DELETE … WHERE 0`, `ReentrantLock`) continuam valendo, e a concorrência não muda junto com o banco. O
  `DELETE … WHERE 0` vira no-op documentado; aumentar o pool (com trava do banco) é spec própria. O `GravadorDeLogs`
  ganha seu próprio `DataSource` de uma conexão (como hoje tem conexão própria), sem `BEGIN IMMEDIATE`.
- **D7 (sessão):** busca: `LIKE` sem diferença de caixa vira `ILIKE` (igual para ASCII; para letra acentuada passa a
  ignorar caixa também — melhora aceita); `sem_acento` vira `unaccent(lower(...))` com a extensão `unaccent` criada
  pelo script do servidor (superusuário) — diferenças com o ICU só em casos raros (registrados); `substr(criado_em,1,10)`
  vira `to_char(criado_em, 'YYYY-MM-DD')` no fuso da sessão.
- **D8 (sessão):** migração na subida pelo `atualizar-java.sh`: a imagem nova tem o label `br.com.confirmia.banco=pg1`;
  quando a instalação ainda está no SQLite, o script, **depois** de puxar e conferir a imagem: para o container da
  instalação, faz o backup do SQLite, roda o `postgres-assistente.sh` (idempotente), roda o migrador (Flyway + cópia +
  conferência) e só com a conferência igual sobe a imagem nova; marca `/opt/assistente-java/.banco-pg`. Falha em
  qualquer passo: sobe a imagem anterior no SQLite intacto e reprova o deploy. Ordem: PESSOAL, depois ATENDIMENTO.
- **D9 (sessão):** volta depois da troca: `deploy/vps/voltar-para-sqlite.sh` (manual, com o ok do dono) sobe a imagem
  anterior no SQLite do momento da troca; o que foi escrito no PostgreSQL depois disso fica no PostgreSQL (não volta).
  Ensaiado na homologação local antes do merge.
- **D10 (sessão):** `mem_limit` do Postgres sobe de 512m para 1g (Evolution + dois bancos), conferido contra a memória
  da VPS; o backup diário ganha `pg_dump` dos dois bancos novos.

## Escopo
1. Datasource PostgreSQL nas duas instalações (`ASSISTENTE_DB_URL`, `ASSISTENTE_DB_USUARIO`, senhas do `.env`), Flyway
   ligado como **dono** (`spring.flyway.user`), aplicação como **app**; `stringtype=unspecified` e `TimeZone` (D2).
2. `V3__ajustes_da_troca.sql` (D4, D5).
3. Adaptador da borda (D3) em `base/banco/`, com testes por tipo e por regra de coluna.
4. SQL restante (D7), `GravadorDeLogs` (D6), `RegistroDoServidor` lendo pelo PostgreSQL, casts e `verdadeiro(Boolean)`
   que o adaptador não cobre (ex.: `FerramentaDaAssistente.verdadeiro`, `ConsultaDoPainel` `bloqueado`/`pelo_painel`).
5. Testes no PostgreSQL: `TesteBase`, `TesteDeIntegracao`, `PaineisDeTeste` e as ~20 classes com `jdbc:sqlite` passam
   ao `PostgresDeTeste` (banco limpo por `TRUNCATE … RESTART IDENTITY` ou banco-modelo, nunca DDL por teste); datas
   semeadas como texto seguem funcionando por D2. O golden e o contrato rodam no PostgreSQL sem regravar.
6. Sai: `PragmasDoSqlite`, `TextoParaBanco`, `ConferenciaDoSchema`, `SemAcento` (ICU), `src/test/resources/banco/schema.sql`
   (vira referência só do migrador, em `src/test/resources/migracao/`), `MEMORIA_DB` da aplicação, `SCHEMA_ESPERADO=17`.
   O driver do SQLite fica só para o migrador.
7. Deploy (D8, D9, D10): `atualizar-java.sh`, `docker-compose.yml`, `backup.sh`, `restaurar.sh` (PG), `contar.sh` (todas
   as tabelas), `voltar-para-sqlite.sh`, testes em `deploy/tests/`; prova da imagem da esteira com um PostgreSQL.
8. Regras e docs: `CLAUDE.md` (banco, comandos, `MEMORIA_DB`), `.claude/rules/`, `docs/fundacao/progresso.md`.

## Fora do escopo
- Pool maior que 1, trava distribuída, `@Transactional` além da F1b, `tenant_id`/RLS (F2), webhook "pelo menos uma vez"
  (F3), mudança de contrato da API.

## Arquivos e interfaces
- `src/main/resources/db/migration/V3__ajustes_da_troca.sql` (número V3 reservado).
- `base/banco/` (adaptador, configuração do datasource e do Flyway), `logs/GravadorDeLogs`, `logs/RegistroDoServidor`,
  os pontos da D7 (`custos/RelatorioDeCustos`, `conversas/RepositorioDoHistorico`, `atendimento/painel/*`,
  `logs/ConsultaDeLogs`, `atendimento/assistente/FerramentaBuscarLogs`, `atendimento/RepositorioDePedidos`).
- `src/test/java/.../base/teste/*` e as classes de teste com SQLite próprio.
- `deploy/vps/{atualizar-java,backup,restaurar,contar,postgres-assistente,voltar-para-sqlite}.sh`,
  `deploy/vps/docker-compose.yml`, `Dockerfile` (label), `.github/workflows/deploy.yml` (prova da imagem).
- Variáveis novas no `.env` da VPS (nomes em `deploy/vps/README.md`; valores nunca no repo).

## Critérios de aceite
- **CAF1c.1** Dada a suíte inteira no PostgreSQL, quando roda, então passa; contrato (`ContratoDasRotas*Test`) e golden
  dos dois perfis passam **sem regravar** nenhum arquivo.
- **CAF1c.2** Dado o adaptador, quando lê `timestamptz`, `json`, `jsonb` e `boolean`, então devolve o texto/tipo de hoje
  pela regra da coluna, em PESSOAL (UTC) e ATENDIMENTO (America/Sao_Paulo); texto escrito sem fuso e relido dá o mesmo
  texto.
- **CAF1c.3** Dado o `Clock` e a sessão do banco, quando a instalação sobe, então os dois usam o mesmo fuso
  (`assistente.fuso`).
- **CAF1c.4** Dada uma imagem `pg1` numa instalação no SQLite, quando o `atualizar-java.sh` roda, então para, faz backup,
  cria bancos/usuários, migra, confere e sobe no PostgreSQL; com conferência diferente ou falha em qualquer passo, sobe a
  imagem anterior no SQLite intacto e reprova. Rodar de novo numa instalação já no PG não migra de novo.
- **CAF1c.5** Dada a volta (`voltar-para-sqlite.sh`), quando roda, então a imagem anterior sobe no SQLite do momento da
  troca e responde saudável.
- **CAF1c.6** Dado o código, quando procurado, então não há `PragmasDoSqlite`, `TextoParaBanco`, `ConferenciaDoSchema`,
  `SemAcento`, `MEMORIA_DB` nem `jdbc:sqlite` fora do migrador e dos testes dele.
- **CAF1c.7** Dado o usuário da aplicação, quando a aplicação sobe, então ela conecta como **app** (não dona) e o Flyway
  roda como **dono**; nenhuma senha em log.
- **CAF1c.8** Garantias 6 e 8 (idempotência por `wa_msg_id`, envio sob o lock com `mensagem_enviada` antes de soltar) e
  os testes de concorrência seguem verdes no PostgreSQL. Linha de base do ArchUnit e dos avisos não cresce.

## Testes exigidos
- CAF1c.1 → esteira (`pronto`) com a suíte no PostgreSQL; diff vazio em `src/test/resources/golden/` e `docs/contrato/`.
- CAF1c.2 → unitário/integração do adaptador: cada regra de coluna, nulo, fuso UTC e São Paulo, `json` com ordem de
  chaves e `\u0000`, boolean via `getObject`/`getInt`/`getBoolean`.
- CAF1c.3 → teste de contexto com `assistente.fuso` diferente do fuso da JVM.
- CAF1c.4/5 → `deploy/tests/` com `docker`/`psql`/migrador falsos (cada passo falhando) e **homologação local** (VPS
  falsa da spec 18e ou equivalente) com um SQLite sintético: troca, conferência, volta.
- CAF1c.6 → `arquitetura`/grep no fonte.
- CAF1c.7 → integração: `current_user` da aplicação, dono do histórico do Flyway.
- CAF1c.8 → testes existentes no PostgreSQL; `arquitetura/*`, `scripts/ci_avisos.py`.

## Verificação ponta a ponta
- Esteira verde; homologação local da troca e da volta com SQLite sintético; ensaio de novo com cópia dos bancos de
  produção (fora do repo), conferência guardada em `docs/fundacao/progresso.md`.
- **Antes do merge: parar e pedir o ok do dono**, com o que observar e como voltar.
- Depois do deploy: os dois perfis saudáveis no PostgreSQL (`current_user` = app), conferência da migração no log do
  deploy igual, 0 ERROR/WARN, painel do PESSOAL e do ATENDIMENTO abrindo (conversas, config do número, custos, logs),
  webhook 200, um lembrete agendado disparando, `pg_dump` no backup da noite.
