# Progresso da fundação multi-cliente

Retome por aqui se a sessão for reiniciada ou compactada. Plano, decisões do dono e regras em `README.md`. Pedido do
dono (2026-11-24): uma spec por vez (F1 a F4) no fluxo normal; antes da spec da F1, levar ao dono o desenho do schema,
a migração do PESSOAL (ensaio, conferência, volta), o que instalar para o Testcontainers e as contradições plano x
código, e esperar a aprovação. Parar e perguntar: mudança de contrato da API, migração de dados rodando em produção e
antes de cada merge que mexa no banco de produção.

## Estado

| Spec | Situação | Branch / PR | Observação |
|---|---|---|---|
| Decisão 2 na ADR-009 | **mergeada** 2026-11-24 | PR #43 | uma instância; código novo não cria estado em memória que impeça escalar |
| F1 — PostgreSQL e Flyway | 3 pontos **aprovados** pelo dono 2026-11-24; dividida em F1a, F1b, F1c | — | |
| F1a — base do PostgreSQL (schema Flyway, Testcontainers, migrador, script do servidor, fim do v1) | implementada, PR #46 | `spec-f1a-postgres-base` | produção segue no SQLite; só o v1 saiu |
| F1b — SQL portável, `@Transactional`, `infra/` | implementada, aguardando revisão (sem PR) | `spec-f1b-sql-portavel` (empilhada na F1a) | ainda no SQLite, comportamento idêntico; ver "F1b" abaixo |
| F1c — a troca (datasource PG, conversão na borda, migração em produção) + F1d (`atendimento.sh` no PG) | mergeada 2026-11-25, PR #48 | `spec-f1c-troca-postgres` | troca em produção no deploy do merge |
| F2 — cliente (`tenant`) e RLS | spec escrita 2026-11-24 (`docs/specs/f2-tenant-rls.md`), fatiada em F2a (schema, RLS, contexto) e F2b (resolução e testes entre clientes); D1 (mesmo schema no PESSOAL) leva ao dono antes do merge da F2a | `spec-f2-tenant-rls` | V4–V6 reservadas |
| F2a — schema, RLS, contexto, conexão e testes de catálogo/banco (V4, V5, `base/cliente/`) | implementada em 2026-11-25, revisada, QA, CI verde e homologada (PR #50); aguarda só o ok do dono (mexe nos dois bancos de produção e confirma a D1); detalhes na seção "F2a" abaixo | `spec-f2-tenant-rls` (worktree `C:\Temp\wtf2`) | produção idêntica (um cliente só) |
| F2b — resolução do cliente por fonte confiável (V6, `ResolvedorDoCliente`, filtro pelo token) e testes entre dois clientes | implementada em 2026-11-25 (branch `spec-f2b-resolucao-cliente`, worktree `C:\Temp\wtf2b`); detalhes na seção "F2b" abaixo | `spec-f2b-resolucao-cliente` | produção idêntica (um cliente só) |
| F3 — tarefas de fundo e limites por cliente | **F3a (percurso dos clientes, V7) implementada em 2026-11-25** (seção "F3a" abaixo; F3b e F3c não começaram); spec escrita 2026-11-25 (`docs/specs/f3-tarefas-por-cliente.md`), fatiada em F3a (percurso dos clientes, V7), F3b (limites por cliente, V8) e F3c (webhook "pelo menos uma vez", V9); F3a primeiro, F3b e F3c independentes; decisões da sessão a confirmar com o dono em `docs/pendencias.md` (2026-11-25 F3) | `spec-f3-tarefas-por-cliente` | V7–V9 reservadas; F3a e F3b sem mudança em produção (um cliente só, cliente 1 sem limite); F3c muda o webhook |
| F4 — equipe e acesso entre clientes | **F4a (camada da equipe e o dono como membro do banco, V10) implementada em 2026-11-25** (seção "F4a" abaixo, falta o ok do dono para o merge); **F4b (acesso entre clientes, situação do cliente e modelo comercial, V11 e V12) implementada em 2026-11-26** (seção "F4b" abaixo; branch `spec-f4b-acesso-entre-clientes`, worktree `C:\Temp\wtf4b`, sobre a F4a; rebase quando a F4a entrar); spec escrita 2026-11-25 (`docs/specs/f4-equipe-e-acesso.md`), fatiada em F4a (camada da equipe no schema `equipe` e o dono como membro do banco, V10) e F4b (acesso da equipe a um cliente com auditoria nele, situação do cliente na resolução e modelo de conta, assinatura e pagamento, V11 e V12); F4a primeiro e com ok do dono antes do merge (muda onde a senha do dono é conferida); migrações entram na `main` em ordem crescente (F3b e F3c antes, ou renumerar); decisões da sessão a confirmar com o dono em `docs/pendencias.md` (2026-11-25 F4) | `spec-f4-equipe` (worktree `C:\Temp\wtf4`) | V10–V12 reservadas; F4b sem mudança em produção (um cliente só); contrato: três rotas novas e a troca de senha do dono |

## F1: levantamento levado ao dono (2026-11-24)

Pré-condição cumprida: reestruturação 20 a 30 mergeada e em produção. Pontos que esperam o ok do dono:
1. Contrato estável: datas `timestamptz` e `jsonb` convertidos na borda para o formato de hoje (texto sem fuso, no fuso
   da instalação; `horario_json` como string). Sem isso, ~100 datas dos goldens mudariam (mudança de contrato).
2. Já na F1, banco `assistente` com dois usuários (dono do schema para o Flyway e aplicação sem ser dono), que a F2
   exige; o Postgres da VPS hoje só tem `evolution` (superusuário, 512 MB).
3. Migração do PESSOAL (2 MB, ~8,4 mil linhas, 7.408 de `log_servidor`; datas em UTC): ensaio com cópia do backup fora
   do repo, conferência das 28 tabelas por contagem e hash de amostra (`contar.sh` ampliado), volta = imagem anterior
   com o SQLite intacto no volume; janela curta. Rodar em produção só com o ok do dono.

Contradições plano x código encontradas: `schema-python.sql` e migrador herdado já não existem (20c); `HistoricoMigrado`
guarda o `meuJid()` usado pela Central (realocar, não só apagar); faltam na lista do que sai `SemAcento` (ICU, a busca
pode mudar com `unaccent`), o `SQLiteDataSource` do `RegistroDoServidor`, a conexão própria do `GravadorDeLogs` e o
`SCHEMA_ESPERADO=17` do deploy; o backup não faz `pg_dump` do banco novo; a decisão 5 fica na F3 (webhook igual na
F1); 355 `jdbc.sql(` em 64 arquivos deixam o prazo de 2 semanas apertado (plano B da decisão 6).

## F1a

Spec `docs/specs/f1a-postgres-base.md`, branch `spec-f1a-postgres-base`. A aplicação **continua no SQLite** (Flyway desligado, `spring.flyway.enabled=false`); entrou só o que a troca vai precisar.

**O que entrou**

- `pom.xml`: driver do PostgreSQL e Flyway (12.4.0, `flyway-core` + `flyway-database-postgresql`, sem o starter do Boot: nada se autoconfigura) e `testcontainers-postgresql` 2.0.5 em `test`.
- `db/migration/V1__schema.sql` (30 tabelas do v17, sem `schema_migracao` e `historico_migrado`; `timestamptz`, `jsonb`, `boolean`, `bigint ... identity`, `double precision`; FKs com os `ON DELETE` de hoje; `CHECK` do destino da conversa com `IS NOT DISTINCT FROM`) e `V2__permissoes.sql` (a aplicação só `SELECT/INSERT/UPDATE/DELETE` e sequências, inclusive tabelas futuras).
- `base/teste/PostgresDeTeste` (`postgres:16-alpine` por JVM, dono e aplicação, um banco por teste) e `base/banco/migracao/` (`SchemaDoPostgres`, `MigradorDoSqlite`, `MigradorCli`, conversão e forma canônica da conferência).
- `deploy/vps/postgres-assistente.sh` (idempotente, não é chamado pelo deploy) com `deploy/tests/test_postgres_assistente.py`.
- Fim do v1 (D4): `HistoricoMigrado` saiu, `meuJid()` está em `conversas/MeuNumero`, `paraExibicao` perdeu o argumento `migrada`.
- Esteira: passo "Testcontainers" no job `backend` (`TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal` só quando o job roda num container); regra "sem Docker, exceto o PostgreSQL do Testcontainers" no `CLAUDE.md`, `java.md` e `qa.md`; runbook do migrador e das quatro senhas (`PG_*_SENHA`, só os nomes) em `deploy/vps/README.md`.

**Desvios da spec** (todos em `docs/pendencias.md`): módulo `testcontainers-postgresql` (2.x renomeou) e sem `junit-jupiter`; `painel_passe_usado` sem FK (a tabela não tem usuário); FK `mensagem.pedido_id` `DEFERRABLE INITIALLY IMMEDIATE` por causa do ciclo com o pedido; CAF1a.8 confere `src/main` fora do migrador (que nomeia o que pula); a conferência faz o hash de todas as linhas, não de uma amostra; `--aplicar-schema` no CLI; nenhum `.env.exemplo` existe (nomes no README da VPS).

**Mudança de comportamento observável** (além do v1, que o dono aceitou na D4): nenhuma na API nem no contrato. Dentro da D4: no PESSOAL, a resposta do assistente (e do atendente) gravada como lista de blocos JSON aparece como texto cru na tela de mensagens e na busca do histórico (antes, só na conversa de `MEU_NUMERO`, era lida como blocos); a fala do usuário segue lendo blocos em qualquer conversa.

**Números**

- Linha de base do ArchUnit: 298 linhas no store antes e depois (a violação do `ConversasController` só acompanhou a assinatura nova do construtor). Avisos do Error Prone/NullAway: 1227 -> 1211 (16 a menos, nenhum novo).
- Testes Java da F1a: schema 11, migrador 36, conversão 45, CLI 5, `MeuNumero` 11, fim do v1 3, sem Flyway na aplicação 3; os pacotes `arquitetura`, `base`, `contrato`, `golden`, `conversas`, `central`, `historico`, `agentes`, `nucleo`, `canal`, `atendimento.painel` e `atendimento.sugestoes` e os testes da raiz: 10624 testes, 0 falhas, 0 erros, 17 pulados (os que já eram). Python: `deploy/tests` 297 e `scripts/tests` 79 passam (a F1a acrescentou 21 em `test_postgres_assistente.py`).
- Verificado à mão: a jar da imagem roda o migrador com `PropertiesLauncher` (Flyway acha as migrações dentro da jar) contra um PostgreSQL local descartável, com banco sintético.

**Ensaio:** feito em 2026-11-24 (seção abaixo). **Esteira:** os 4 shards com o Testcontainers nos runners do PC se conferem no `pronto` do PR #46.

### Ensaio da migração (2026-11-24)

Cópia consistente (`sqlite3 .backup`, só leitura) dos dois bancos de produção em `C:\Temp\ensaio-f1` (fora do repo),
PostgreSQL 16 descartável no PC com os bancos e usuários da D6, jar desta branch com `--aplicar-schema`. As cópias e o
container foram apagados depois; aqui só contagens e hashes.

- **PESSOAL** (`--fuso UTC`): Migrado e conferido: 30 tabelas, 8522 linhas. Todas as tabelas com contagem e hash iguais; a `meta` foi com
  0 linhas (a única era `migracao_v1`, D4). Conferência de instante: a última `mensagem` gravada `2026-11-24T11:08:49` no
  SQLite chegou como `2026-11-24 11:08:49 UTC`.
- **ATENDIMENTO** (`--fuso America/Sao_Paulo`): Migrado e conferido: 30 tabelas, 2772 linhas. Todas iguais. A última `mensagem`
  `2026-11-24T13:36:02` chegou como `2026-11-24 16:36:02 UTC` (13:36:02 em São Paulo).

Tabelas com linhas, PESSOAL:

| Tabela | Linhas (origem = destino) | Hash (origem = destino) |
|---|---|---|
| `admin` | 1 | `cb5580e5d5c9ab9b` |
| `agente` | 3 | `7e3b3583a0cd0f28` |
| `log_servidor` | 7602 | `069d6caeb9973170` |
| `numero` | 1 | `bba3d67e54477f58` |
| `conversa` | 20 | `d7080c324536394b` |
| `fato` | 148 | `d00ef76cc7deaba2` |
| `lembrete` | 2 | `43571fe8c0ad0f4f` |
| `mensagem` | 280 | `977dee805e77a376` |
| `mensagem_enviada` | 93 | `a529988c473fc776` |
| `painel_auditoria` | 57 | `b89abf49172ccba0` |
| `painel_passe_usado` | 5 | `7eb3e06a35b59920` |
| `painel_usuario` | 2 | `8634e9c7f9d76183` |
| `painel_permissao` | 1 | `a0fdccc87758b7d2` |
| `perfil` | 1 | `f54061a94f8e4d26` |
| `uso` | 271 | `5b639bea96d21034` |
| `webhook_evento` | 35 | `e0b449aba2c96fed` |

Tabelas com linhas, ATENDIMENTO:

| Tabela | Linhas (origem = destino) | Hash (origem = destino) |
|---|---|---|
| `assistente_tecnica_mensagem` | 8 | `0b436fd4191ebe2c` |
| `log_servidor` | 1976 | `6acaffbd1406eed5` |
| `meta` | 1 | `c13bb64a76463f10` |
| `numero` | 2 | `2102eaac3cae5b7e` |
| `atendimento_config` | 2 | `6891838996fa341a` |
| `conversa` | 7 | `76de189a5acbc34a` |
| `atendimento_conversa` | 7 | `94bab393b1dcce27` |
| `atendimento_evento` | 10 | `4480ddf1c0b83940` |
| `mensagem` | 104 | `7b2ec515348d0d90` |
| `atendimento_pedido` | 38 | `a7370511273ecbb1` |
| `mensagem_enviada` | 1 | `fa34e7df83f2c108` |
| `painel_auditoria` | 168 | `424ac0ba2de052b0` |
| `painel_passe_usado` | 3 | `6e2ad795862e2872` |
| `painel_usuario` | 1 | `990df52cb15ecafc` |
| `painel_permissao` | 11 | `3f68e290205882b4` |
| `uso` | 35 | `6be6cb934f38fe10` |
| `webhook_evento` | 398 | `f2b7366c6a474cac` |

## F1b: inventário do SQL (2026-11-24, só leitura, sobre a F1a)

350 chamadas `jdbc.sql(`. Próprio do SQLite: `INSERT OR IGNORE` (`admins/AdminsController:75`), `last_insert_rowid()`
(`sessao/RepositorioDeUsuarios:114`), `total(` 14 (`agentes/LimiteDiario:40`, `atendimento/painel/ResumoDosNumeros:149-150`,
`custos/RelatorioDeCustos`), `min`/`max` escalares 3 (`conversas/RepositorioDoHistorico:32`, `RelatorioDeCustos:95,112`),
`IS ?`/`IS NOT ?` 9 (`LimiteDiario:46`, `atendimento/assistente/HistoricoDaAssistente:77,89,105,123,141`,
`auditoria/Auditoria:69`, `RepositorioDeUsuarios:96`), `sum(bool)` 2 (`painel/StatusController:58`,
`atendimento/ComandosDoColaborador:316`), `LIMIT -1` (`RepositorioDoHistorico:54`), coluna solta no `GROUP BY` 2
(`RelatorioDeCustos:106-112,128-130`). Booleanos: ~17 literais `= 1`/`= 0`, ~12 `? 1 : 0`, ~20 `getInt != 0`, 3 de mapa.
Já portáveis: 19 `ON CONFLICT`, 6 `RETURNING id`. Para a F1c (D2 da F1b): `substr` sobre data
(`RelatorioDeCustos:64`), 7 `LIKE`, `sem_acento` (2), `DELETE … WHERE 0` (2), `ReentrantLock` (3), pool de 1, conexões
próprias (`GravadorDeLogs`, `RegistroDoServidor`, `ConferenciaDoSchema`), ~61 comparações e ~51 leituras de data como
texto, mappers genéricos e ~28 `SELECT *`.

## F1b

Spec `docs/specs/f1b-sql-portavel.md`, branch `spec-f1b-sql-portavel` (sobre a F1a). **Refatoração no SQLite**: nenhum golden regravado, nenhum
contrato tocado, nenhuma tabela, rota ou DTO novos.

**O que entrou** (commits `refactor(f1b)` / `test(f1b)` / `docs(f1b)`, na ordem)

- D3: `SqlPortavel.somaReal` (`CAST(coalesce(sum(x), 0) AS DOUBLE PRECISION)`, o `total()` de `LimiteDiario`, `RelatorioDeCustos` e
  `ResumoDosNumeros`), `IS [NOT] DISTINCT FROM` (8 pontos: `LimiteDiario`, `Auditoria`, `RepositorioDeUsuarios`, 5 no `HistoricoDaAssistente`),
  `sum(CASE WHEN ...)` (`StatusController` x2, `ComandosDoColaborador`), `INSERT ... ON CONFLICT DO NOTHING` (`AdminsController`),
  `RETURNING id` (`RepositorioDeUsuarios.criar`), `max` escalar do corte do histórico como `CASE`, `LIMIT -1` como consulta sem `LIMIT`
  (`RepositorioDoHistorico.janela`), colunas soltas no `GROUP BY` (`RelatorioDeCustos` x2).
- D4: `= 1`/`= 0` -> `TRUE`/`FALSE`/a coluna (`NOT ativo`), `? 1 : 0` -> `boolean`, `getInt/getLong != 0` -> `getBoolean` (27 arquivos no commit),
  `base/banco/BooleanoDoBanco` para os 3 pontos que leem mapa genérico. O SQLite segue com 0/1 no banco (`DialetoTest` confere `typeof`).
- D5: `ComandosDoColaborador.gravarRespostaEConcluir` (resposta + `concluido_em`) em 3 pontos; o resto, no `docs/pendencias.md`.
- D6: `infra/` em auditoria, agentes, servicos, central, sessao, webhook, logs e atendimento (+ `envios/`, `indicadores/`, `painel/`), um commit por
  módulo, só mover (mais `public` onde o pacote novo exige); `admins/infra/RepositorioDeAdmins` e `painel/infra/RepositorioDoStatus` tiraram o
  SQL dos dois controllers.
- Testes: `arquitetura/SqlPortavelTest` (11), `base/banco/DialetoTest` (18, SQLite em memória e PostgreSQL 16 do Testcontainers),
  `atendimento/ComandosDoColaboradorTransacaoTest` (4).

**Casos de uso com transação nova (D5)**: só o `ComandosDoColaborador` (`responder` sem textos, `responder` depois do envio, recuperação da subida).
Os demais achados já estavam em transação do chamador ou são separados de propósito (envio nunca dentro de transação): lista e motivos em
`docs/pendencias.md`.

**Desvios da spec** (todos em `docs/pendencias.md`): `min(:de, :mes, :semana)` de parâmetros nunca nulos calculado em Java; `sum(autorizada)` do
`StatusController` e os literais booleanos dos `INSERT` não estavam no inventário e foram traduzidos; `conversas/` ficou fora do `infra/` (a regra 2
do ArchUnit ganharia violações porque `agentes` e `servicos` usam os repositórios) e `numeros/banco/` já era o pacote de banco.

**Mudança de comportamento observável**: nenhuma na API. Internas: a recuperação da subida do `ComandosDoColaborador` agora grava
desfecho + resposta + conclusão juntos (antes, uma queda no meio deixava o comando aberto com o desfecho já gravado e a próxima subida refazia
só o que faltava); o resultado final é o mesmo.

**Números**

- ArchUnit (linhas do store): regra 2 243 -> 243 (10 reescritas só pelo novo nome do pacote), regra 5 11 -> 0 (os dois controllers sem `JdbcClient`),
  violações no store 289 -> 278 (298 -> 287 linhas contando o `stored.rules`). Avisos (`-Pavisos`, `ci_avisos.py`): 1211 -> 1210.
- Testes (um Maven por vez, no fim): todos os pacotes de `src/test` rodaram em três execuções, 14118 (tudo menos `atendimento`; contrato das rotas e golden
  dos dois perfis, `arquitetura` 32, `DialetoTest` 18, `SqlPortavelTest` 11) + 4041 (`atendimento`) + 6 (raiz: `AssistenteApplicationTests`, `SemRedeTest`) =
  18165 testes, 0 falhas, 0 erros, 19 ignorados. `spotless:check` verde. A suíte completa pelo `scripts/suite.py` fica para a esteira.

## F1c: levantamento de datas, JSON e booleanos (2026-11-24, só leitura)

- **Escrita de data:** quase tudo `uuuu-MM-dd'T'HH:mm:ss` no fuso do `Clock`; `.SSS` só em `log_servidor.criado_em`;
  só a data em `conversa.limite_avisado_em`; `+00:00` em `central_lembrete.lembrar_em` (texto cru da Central se
  ilegível) e texto cru em `central_revisao.gerada_em` (os dois são chave). Nenhum `DEFAULT`/`CURRENT_TIMESTAMP`.
- **Leitura de data:** ~25 `getString` direto para a API; mappers genéricos (`LinhaDoBanco`, `RepositorioDeConversas.linha`,
  `listOfRows`) e casts `(String)`; parse (`LocalDateTime.parse`, `Tempo.minutos`, `MomentoDoBanco`) e `compareTo` de texto
  contra `Tempo.agora` (com o espaço do PG compararia errado em silêncio).
- **SQL de data:** só `substr(criado_em,1,10)` em `custos/RelatorioDeCustos`.
- **JSON que chega à API como texto ou com a ordem das chaves:** `horario_json` (string), `alvo`, `fontes_json`,
  `headers_json`, `dados_json`; `mensagens_json` recebe texto de fora (`\u0000`). Só parse: `ferramentas_json`,
  `comandos_autorizados_json`.
- **Booleanos em mapper genérico:** `bloqueado`/`pelo_painel` (`ConsultaDoPainel`) com cast `(Number)`;
  `FerramentaDaAssistente.verdadeiro` trataria `false` como verdadeiro.
- Daí as decisões D2-D7 da spec `f1c-troca-postgres.md` (borda num adaptador só, `json` onde o texto aparece).

## F1c (aplicação)

Spec `docs/specs/f1c-troca-postgres.md`, branch `spec-f1c-troca-postgres` (sobre a F1b). Escopo 1 a 6 e 8 (a aplicação). O Escopo 7 (deploy: `atualizar-java.sh`, compose, backup, `voltar-para-sqlite.sh`, prova da imagem) é de outra frente, em outro worktree. **Não foi mergeado nem publicado**; o merge dispara a troca e pede o ok do dono.

**O que entrou** (commits `refactor(f1c)` / `feat(f1c)` / `test(f1c)` / `docs(f1c)`)

- `V3__ajustes_da_troca.sql` (D4, D5): `json` (texto e ordem das chaves preservados) em `horario_json`, `alvo`, `fontes_json`, `headers_json`, `dados_json` e `mensagens_json`; `ferramentas_json` e `comandos_autorizados_json` seguem `jsonb`; `conversa.limite_avisado_em` em `date`; `central_lembrete.lembrar_em` e `central_revisao.gerada_em` em `text`. O migrador aprendeu os tipos novos (`JSON`, `JSONB`, `DATA`, cast por tipo no INSERT).
- `base/banco/AdaptadorDaBorda` (D3), **um lugar só**: proxy do `DataSource`, da `Connection`, do `Statement` e do `ResultSet`. `timestamptz` sai como `uuuu-MM-dd'T'HH:mm:ss` no fuso da instalação (`.SSS` só em `log_servidor.criado_em`, pela origem da coluna que o driver informa), `date` como `AAAA-MM-DD`, `json`/`jsonb` como `String`, `boolean` como `Integer` 0/1 em `getObject`/`getInt`/`getLong`/`getShort`/`getString` (`getBoolean` segue boolean). `lembrar_em`/`gerada_em` são texto e não passam por regra.
- `base/banco/ConfiguracaoDoBanco`: pool de **1** conexão (D6), `stringtype=unspecified` e `SET TIME ZONE` do fuso (D2) em todo pool; o Flyway roda como o **dono** num `BeanFactoryPostProcessor` antes de qualquer bean (`spring.flyway.enabled|user|password`), a aplicação conecta como **app**. `FusoDaInstalacao`: `assistente.fuso` (padrão: o fuso da JVM) alimenta o `Clock` (`RelogioConfig`), a sessão do banco e a borda.
- SQL (D7): `ILIKE`, `SqlPortavel.semAcento`/`contemSemAcento` (`unaccent(lower(...))`, escapa depois de normalizar), `to_char` no lugar de `substr` de data, `NULLS FIRST/LAST` nos três `ORDER BY` com coluna anulável, `WHERE TRUE` no lugar de `WHERE 1`, `gastoDesde(id, "")` sem filtro. `DELETE ... WHERE 0` virou no-op documentado (D6). `GravadorDeLogs` e `RegistroDoServidor` com pool próprio de uma conexão (e um segundo, sob demanda, para os tokens).
- Saíram (Escopo 6, CAF1c.6): `PragmasDoSqlite`, `ConferenciaDoSchema`, `SemAcento` (e o `icu4j`), `MEMORIA_DB`, `SCHEMA_ESPERADO`; `TextoParaBanco` virou `base.texto.TextoGravavel` (o 422 do surrogate é contrato). `src/test/resources/banco/schema.sql` virou `src/test/resources/migracao/schema.sql` (referência só do migrador). O driver do SQLite fica só para o migrador.
- Testes no PostgreSQL (Escopo 5): `PostgresDeTeste` (um container por JVM, `unaccent` no `template1`, schema do Flyway aplicado uma vez num banco-modelo e copiado por `CREATE DATABASE ... TEMPLATE`; banco único da suíte esvaziado por `TRUNCATE ... RESTART IDENTITY`; `tirarTabela`/`gatilho` para as falhas injetadas), `TesteBase`, `TesteDeIntegracao`, `PaineisDeTeste` e as classes que subiam contexto próprio. Novos: `AdaptadorDaBordaTest` (CAF1c.2), `FusoEBancoDaAplicacaoTest` (CAF1c.3 e .7), `FimDoSqliteNoFonteTest` (CAF1c.6) e os casos do migrador.

**Variáveis de ambiente novas** (a frente de deploy precisa delas): `ASSISTENTE_DB_URL`, `ASSISTENTE_DB_USUARIO`, `ASSISTENTE_DB_SENHA` (app), `ASSISTENTE_DB_DONO_USUARIO`, `ASSISTENTE_DB_DONO_SENHA` (Flyway), `ASSISTENTE_FUSO` (opcional). Saiu `MEMORIA_DB`. O padrão do fuso é o da JVM (`TZ` da imagem): PESSOAL em UTC, ATENDIMENTO em `America/Sao_Paulo`, como hoje.

**Mudanças observáveis e desvios** (todos em `docs/pendencias.md`): NUL em texto de entrada (nome de agente, mensagem) o PostgreSQL não grava (a API já não o aceitava no migrador; na rota de agentes vira 409/500 em vez de 201: **precisa de decisão** se vira 422 como o surrogate); busca por acento e `LIKE` mudam só nos casos raros do `unaccent` (ß, ligaduras); a ordem de texto segue a collation do banco (a frente de deploy deve criar os bancos em `C`); testes impossíveis em coluna tipada (JSON quebrado, `status_em = 'lixo'`) saíram.

**Fechamento da aplicação (2026-11-24)**

- NUL (`\u0000`) em texto vindo da API vira 422 `{"detail": ...}` em `TextoGravavel`, como o surrogate (decisão do dono); Valia para as rotas que chamavam `TextoGravavel` (agentes, serviços e perfil); fatos, resumo, apelidos, usuários, números e as rotas do ATENDIMENTO não tinham o 422 e davam 500, corrigido na F1c por checagem central do corpo JSON (`Pydantic.corpoJson`).
- Avisos (`-Pavisos`, `ci_avisos.py`): 1210 -> 1207, 0 novos (a base foi encolhida). `spotless:check` verde.
- Ajuste de teste sem enfraquecer: `GatewayTokenTest.ca13_11_20...` dependia de tempo e, com o pool de 1 conexão, falhava sempre; o `GatewayFalso` ganhou `recusasAntesDoPrimeiro401`.
- O cast `int4 -> boolean` (contexto de atribuição) existe só no template do PostgreSQL de teste; o código de produção grava boolean de verdade (ver `docs/pendencias.md`).
- `ExpurgoDiario`: o prazo da próxima rodada passou a contar do começo do ciclo (corrida com o relógio de teste no PostgreSQL).
- Fora desta frente (Escopo 7): deploy, compose, backup e `voltar-para-sqlite.sh`. Não mergeado nem publicado.

### Ensaio final da F1c (2026-11-24, conferência rígida: texto das datas pela regra da borda, json cru, UTF-8 válido)

Cópia consistente (`sqlite3 .backup`) dos dois bancos de produção em `C:\Temp\ensaio-f1c` (fora do repo), PostgreSQL 16 alpine descartável com bancos em `LC_COLLATE 'C'`, dono + app (D6) e `unaccent`; jar do commit 96587a0 com `--aplicar-schema` (V1–V3). A primeira rodada da conferência rígida divergiu em `log_servidor` (11 linhas com `.000` voltariam sem fração; corrigido em 96587a0: `.SSS` sempre). Segunda rodada: saída 0, nenhum `DIVERGE`. Cópias e container apagados depois.

- **PESSOAL**: Migrado e conferido: 30 tabelas, 9129 linhas. Tabelas com linhas (contagem e hash iguais):

| Tabela | Linhas | Hash |
|---|---|---|
| `admin` | 1 | `7b1ffad7ea848a77` |
| `agente` | 3 | `fa5c83b0c6806f5f` |
| `log_servidor` | 8203 | `3bfe5bbd1aace334` |
| `numero` | 1 | `77381b4c40f3e5fa` |
| `conversa` | 20 | `e90905fb48a2b376` |
| `fato` | 148 | `fb132b207d77fb1b` |
| `lembrete` | 2 | `65f144f25e625c36` |
| `mensagem` | 282 | `a75e287acd21aed9` |
| `mensagem_enviada` | 94 | `374ed038bfbae4bf` |
| `painel_auditoria` | 57 | `7b1b6e171b3355f9` |
| `painel_passe_usado` | 5 | `3b2f7a69dc31da8d` |
| `painel_usuario` | 2 | `a7e1cabdece73ad3` |
| `painel_permissao` | 1 | `a0fdccc87758b7d2` |
| `perfil` | 1 | `ae2e235cad6eb8d3` |
| `uso` | 273 | `fe64759cab55a2b5` |
| `webhook_evento` | 36 | `160771c7d841df98` |

- **ATENDIMENTO**: Migrado e conferido: 30 tabelas, 3123 linhas. Tabelas com linhas (contagem e hash iguais):

| Tabela | Linhas | Hash |
|---|---|---|
| `assistente_tecnica_mensagem` | 8 | `554e93d406943ded` |
| `log_servidor` | 2008 | `9296912acd6ac006` |
| `meta` | 1 | `9e43cbd353bfebd0` |
| `numero` | 2 | `fd353fa084aa2ea7` |
| `atendimento_config` | 2 | `d29a939f638ab7db` |
| `conversa` | 9 | `e10810c8e155b24a` |
| `atendimento_conversa` | 9 | `dcaf7a32a8457425` |
| `atendimento_evento` | 14 | `64a86835a1109cf9` |
| `mensagem` | 129 | `0d8107bc5259790f` |
| `atendimento_pedido` | 48 | `07d6c12c60069fa6` |
| `mensagem_enviada` | 1 | `06667e5dc8d384ca` |
| `painel_auditoria` | 168 | `68321b24ebad175b` |
| `painel_passe_usado` | 3 | `15a9586703489815` |
| `painel_usuario` | 1 | `6574ee5118c5f130` |
| `painel_permissao` | 11 | `3f68e290205882b4` |
| `uso` | 45 | `4b94b8046cbd73bb` |
| `webhook_evento` | 664 | `8499f60faed25ab3` |

## F2a

Spec `docs/specs/f2-tenant-rls.md`, fatia F2a. Entrou: `V4__cliente_e_tenant.sql` (parceiro, cliente 1, `tenant_id` nas 27 tabelas, 25 FKs compostas, chaves por cliente), `V5__rls.sql` (RLS ligada e forçada), `base/cliente/` (`IdDoCliente`, `ContextoDoCliente` com `ScopedValue`, `SemClienteNoContexto`, `ClienteNaConexao`, `ClienteDaInstalacao`, `ConferenciaDoClienteDaInstalacao`, `FiltroDoCliente`, `LinhaSemCliente`), propagação entre threads e laços de fundo no cliente da instalação, `ON CONFLICT (tenant_id, ...)` nas chaves por cliente, `deploy/vps/voltar-f2a.sql`, ADR-014, garantia 9, regras em `.claude/rules/java.md`.

Testes novos: `arquitetura/CatalogoDoIsolamentoTest` (+ `TabelasGlobais`, `ChavesGlobais`), `arquitetura/IsolamentoPorClienteNoFonteTest`, `base/cliente/{ContextoDoCliente,ClienteNaConexao,IsolamentoNoBanco,MigracaoDaV4eV5,ChavesPorCliente,VoltaDaF2a}Test`, `deploy/tests/test_voltar_f2a.py`; infraestrutura `ClienteDoTeste`/`@ComoCliente`, `SementeDeTodasAsTabelas`.

Verificado: suíte inteira 18445 testes, 0 falhas, 1 erro (corrida do banco de teste, passou isolado), 19 pulados; spotless limpo; avisos 1207 (= base); `archunit_store` intacto; golden e contrato sem regravar. Volta: o rollback do `atualizar-java.sh` roda o `voltar-f2a.sql` quando o banco está na V5 e a `:anterior` traz menos (label `br.com.confirmia.flyway`), senão falha alto sem subir a anterior; a imagem pós-F2a recusa subir sem RLS ou com `volta_f2a_*` (`ConferenciaDoIsolamento`). Durante a volta, a imagem F1c devolve `tenant_id` nos `SELECT *` (o contrato muda enquanto durar). Falta: ok do dono. Desvios e decisões: `docs/pendencias.md` (2026-11-25 F2a). F2b não começou.

Depois da revisão e do QA: suíte inteira 18571 testes, 0 falhas, 0 erros, 19 pulados; `deploy/tests` 451 OK; CI do PR #50 verde. O CI pegou
regressão de ~3x nos indicadores com RLS (N+1 em `anteriorAoPeriodo` + `ix_mensagem_conversa` sem `tenant_id`): corrigida, 0,65 s na
main → ~0,3 s.

Homologação local do CAF2.13 (2026-11-25, Docker local, dados e env sintéticos, nenhum WhatsApp): imagens construídas da main
(F1c, sem label flyway) e da F2a (label 5); `postgres-assistente.sh` real num postgres:16-alpine local. Nos dois perfis:
F1c cria V3 → semente (API + SQL) → F2a sobe (Flyway 1..5, contagens idênticas fora de `log_servidor`/tabelas novas, todas as
linhas `tenant_id = 1`, 28 tabelas com RLS forçada, login e conversas 200) → `voltar-f2a.sql` (rc 0, COMMIT; idempotente) → F1c
saudável sobre o banco voltado, login/listagem e escritas pela API (201) e INSERT como app com `tenant_id` pelo DEFAULT →
F2a de novo recusa subir (`ConferenciaDoIsolamento`: RLS desligado, cita as tabelas e o caminho do backup pré-V4).

## F2b

Spec `docs/specs/f2-tenant-rls.md`, fatia F2b. Entrou: `V6__resolucao_do_cliente.sql` (três funções `cliente_do_login`, `cliente_do_usuario` e `cliente_da_instancia`, `SECURITY DEFINER`, dono `assistente_resolvedor`, `search_path` fixo, `EXECUTE` só para a aplicação, `SELECT` por coluna para o papel), `base/cliente/ResolvedorDoCliente`, `FiltroDoCliente` pelo `Authorization` (`ServicoDeToken.identificar`, sem banco), `ContextoDoCliente.doPedido`/`naRota`, rotas sem sessão com o próprio cliente (login, passe, webhook pela instância, retorno do gateway pela chave), logs só do cliente da instalação (`Permissoes` e `buscar_logs`), `postgres-assistente.sh` com o papel, `atualizar-java.sh` com o papel antes de subir e a volta de 6 para 5 (sem script), label do Dockerfile em 6.

Testes novos: `base/cliente/{ResolvedorDoCliente,ContextoDaRota,VoltaDaV6ParaV5}Test`, `isolamento/{RotasEntreClientes{Pessoal,Atendimento},ContratoSemCliente,IdentificacaoDoToken}Test` (+ `rotas-entre-clientes.json`), `sessao/SessaoEntreClientesTest`, `webhook/WebhookEntreClientes{Pessoal,Atendimento}Test`, `atendimento/{TarefasEntreClientes,GatewayEntreClientes}Test`, `atendimento/envios/TarefasDoEnvioEntreClientesTest`, `canal/TarefasDeLembretesEntreClientesTest`, `atendimento/assistente/BuscarLogsEntreClientesTest`; infraestrutura `ForaDoContexto`; `deploy/tests` (`test_postgres_assistente.py`, `test_flyway_no_rollback.py`). Produção idêntica (um cliente só). Desvios e decisões: `docs/pendencias.md` (2026-11-25 F2b); o principal: instância desconhecida segue `401` (a spec pede `200`).

## F3a

Spec `docs/specs/f3-tarefas-por-cliente.md`, fatia F3a (branch `spec-f3-tarefas-por-cliente`, worktree `C:\Temp\wtf3`). Entrou: `V7__percurso_dos_clientes.sql` (`clientes_do_percurso()` e `instancias_do_webhook()`, `SECURITY DEFINER`, dono `assistente_resolvedor`, `search_path` fixo, `EXECUTE` só para a aplicação, `SELECT (id, situacao)` em `cliente` para o papel), `base/cliente/PercursoDosClientes` (alcance `ATIVOS`/`TODOS`, `try/catch` por cliente, cancelamento e interrupção não engolidos), as tarefas T1 a T8, T10 e T11 percorrendo os clientes (agendador com as vagas intercaladas entre os clientes e o batimento global; recuperação da subida com o "vivo em" lido uma vez; realertas; configuração dos números na subida; retenção em todos os clientes; envio em massa com as threads de todos os clientes antes de qualquer espera; lembretes; verificação dos números com o laço fora do contexto e um ping só por volta; expurgo com `ParteDoExpurgo.global()` para o `log_servidor`), a Central (T9) fica no cliente da instalação com o motivo escrito, a máscara dos tokens do webhook de todos os clientes (`instancias_do_webhook()`), label do Dockerfile em 7 e a tabela `versao_compativel_com` (7→6→5) no `atualizar-java.sh`. Somem todas as marcas `// F3` de `src/main`.

Testes novos: `base/cliente/{PercursoDosClientes,VoltaDaV7ParaV6}Test`, `arquitetura/TarefasDeFundoNoFonteTest`, `nucleo/ExpurgoEntreClientesTest`, `numeros/conexao/TarefasDeFundoEntreClientesTest`, `logs/MascaraEntreClientesTest`, `atendimento/{AgendadorDuasVagasEntreClientes,AgendadorUmaVagaEntreClientes}Test`; alterados (CAF2.17 passa de "B intacto" para "B tratado no cliente B", D20): `atendimento/TarefasEntreClientesTest`, `atendimento/envios/TarefasDoEnvioEntreClientesTest`, `canal/TarefasDeLembretesEntreClientesTest`; a Central mantém "B intacto" (`agentes/RotinaEntreClientesQaTest`, CAF3.8). `deploy/tests/test_flyway_no_rollback.py` confere a tabela de compatibilidade contra `db/migration`. Produção idêntica (um cliente só). Desvios e decisões: `docs/pendencias.md` (2026-11-25 F3a).

## F3b

Spec `docs/specs/f3-tarefas-por-cliente.md`, fatia F3b (branch `spec-f3b-limites-por-cliente`, worktree `C:\Temp\wtf3b`). Entrou: `V8__limites_do_cliente.sql` (`limite_do_cliente` e `aviso_de_limite`, `tenant_id`, RLS forçado e a política padrão; a aplicação só lê o limite e só lê e insere o aviso; o cliente 1 nasce com a linha sem limite nos dois bancos; índices `ix_uso_cliente_criado` e `ix_mensagem_enviada_cliente_enviada`), `base/limites/` (`LimitesDoCliente`, `ConsumoDoCliente`, `AvisosDeLimite`, `PortaoDosLimites`, `PropriedadesDosLimites` com `assistente.limites.*`), os pontos de uso (custo de IA do mês no `ProvedorDoAtendimento.limiteAtingido` e na `AssistenteTecnica`, mensagens por hora e envio em massa do dia no `TrabalhadorDoEnvioEmMassa` via `EnvioEmMassa`, mensagens por hora no `DisparoDeLembretes`, só registro do custo do mês no `RespostaDoAgente` do PESSOAL), label do Dockerfile em 8 e `versao_compativel_com` com `8→7`. Decisões D12 a D15 confirmadas pelo dono em 2026-11-25.

Testes novos: `base/limites/LimitesDosClientesTest`, `atendimento/LimitesDoAtendimentoTest`, `atendimento/assistente/LimiteDeCustoDaAssistenteTest`, `atendimento/envios/LimitesDoEnvioTest`, `canal/LimitesDosLembretesTest`, `arquitetura/LimitesNoFonteTest`, `base/cliente/VoltaDaV8ParaV7Test`; `deploy/tests/test_flyway_no_rollback.py` ganha os casos da V8. Produção idêntica (o cliente 1 sem limite). Desvios e decisões: `docs/pendencias.md` (2026-11-25 F3b).

## F3c

Spec `docs/specs/f3-tarefas-por-cliente.md`, fatia F3c (branch `spec-f3c-webhook-pelo-menos-uma-vez`, worktree `C:\Temp\wtf3c`, base `7df9e17` da F3a). **A única fatia da F3 que muda o comportamento em produção** (webhook "pelo menos uma vez", decisão 5 do dono). A auditoria `webhook #27` (dedupe "no máximo uma vez" sem transação) está **resolvida** por esta fatia para o `messages.upsert` com `key.id`; `connection.update`, `qrcode.updated` e mensagem sem `key.id` seguem "no máximo uma vez" (fora do escopo, a conexão é reconferida pela verificação dos números).

Entrou: `V9__webhook_pelo_menos_uma_vez.sql` (colunas `estado`/`corpo`/`tentativas`/`tentativa_em` em `webhook_evento` com `DEFAULT 'tratado'`, índice parcial `ix_webhook_evento_pendente`, conferência de duplicatas cliente a cliente que falha alto com a contagem e o índice único parcial `ux_mensagem_wa_msg_id`), `webhook/CaixaDoWebhook` (política: prazo 10 min, 3 tentativas, teto de corpo 256 KB), `webhook/ReprocessoDoWebhook` (laço a cada 60 s e na subida, por cliente ativo, compare-and-set), `webhook/Desfecho`, `ProcessadorDoWebhook` devolvendo o desfecho das duas fases, `ReceptorDoWebhook` gravando antes do `200` e despachando pelo mesmo caminho da chegada e do reprocesso, `BancoDoWebhook` (`receberEvento`, `tomarVencido`, `vencidos`, `marcarTratado`, `marcarFalha`, `respostaJaEnviada`, `numeroPorId`), idempotência da mensagem recebida do ATENDIMENTO (`EstadoDaConversa.gravarMensagem` com `ON CONFLICT ... DO NOTHING`, `registrarCliente` devolvendo se gravou, `ModuloAtendimento.tratar` sem reagendar a resposta quando já existia), conferência de resposta já enviada no PESSOAL num reprocesso, label `9` do Dockerfile, `9→8` em `versao_compativel_com` e `--assistente.webhook.reprocesso.tarefas-de-fundo=false` na prova da imagem. Runbook da volta em `deploy/vps/README.md`. Desvios e decisões: `docs/pendencias.md` (2026-11-25 F3c).

## F4a

Spec `docs/specs/f4-equipe-e-acesso.md`, fatia F4a (branch `spec-f4-equipe`, worktree `C:\Temp\wtf4`; ADR-015). Entrou: `V10__camada_da_equipe.sql` (schema `equipe` fora de `public`, `equipe.app_camada_atual()`, `equipe.membro` com RLS forçado e a política `camada_da_equipe`, índice único parcial do dono, gatilhos de login único entre `equipe.membro` e `painel_usuario`, `login_da_equipe(text)`, tudo `SECURITY DEFINER` do `assistente_resolvedor`); `base/cliente/` (`ContextoDoCliente` com a sessão da equipe, a forma "camada", `naCamadaDaEquipe`, `entrarNoCliente`, `daEquipe` e `equipe()`; `ClienteNaConexao` com `app.camada`; `FiltroDoCliente` pelo token `e:<id>` e pelo `admin` de antes; `ConferenciaDoIsolamento` confere também o schema `equipe`); `base/equipe/` (`MembroDaEquipe`, `RepositorioDaEquipe`, `SementeDoDono`, `EquipeCli`); `base/seguranca/` (`ServicoDeToken` com `e:<id>`, `v` e a recusa de `acs`; `Sessao` com a `SessaoDaEquipe`; `SenhaScrypt` movida para cá); `sessao/` (login só com senha pelo `dono` do banco, `usuario` com a equipe primeiro, troca da própria senha do membro, passe só do `dono`, `renovar` do `admin` de antes devolve `e:<id>`, rota de usuários consulta `login_da_equipe` e traduz o gatilho no `409`); `auditoria` com `login 'equipe:<login>'`; deploy: `equipe.sh`, `atualizar-java.sh` (`10 → 9` e a recusa de voltar abaixo da V10 sem `ADMIN_PASSWORD`), `atendimento.sh` (só avisa a `ADMIN_PASSWORD` com dono no banco), `contar.sh` (schema `equipe`), prova da imagem (dono ativo e login 200/401), label do Dockerfile em 10 e o runbook "A camada da equipe e o dono no banco".

Testes novos: `base/cliente/{CamadaDaEquipeNoBanco,ContextoDaEquipe,VoltaDaV10ParaV9}Test`, `base/equipe/{SementeDoDono,RepositorioDaEquipe,EquipeCli,LoginUnicoEntreCamadas}Test`, `sessao/{LoginDaEquipe,SessaoDaEquipe,TrocaDeSenhaDaEquipe,PasseDaEquipe}Test`, `arquitetura/CamadaDaEquipeNoFonteTest`; alterados `CatalogoDoIsolamentoTest` (CAF4.1) e os herdados listados em `docs/pendencias.md` (2026-11-25 F4a); `deploy/tests/{test_equipe,test_flyway_no_rollback,test_atendimento_pg}.py`. Produção: muda onde a senha do dono é conferida (o banco, não o `.env`); a `ADMIN_PASSWORD` fica no `.env` até 7 dias depois da F4a e da F4b estável. Desvios e decisões: `docs/pendencias.md` (2026-11-25 F4a).

## F4b

Spec `docs/specs/f4-equipe-e-acesso.md`, fatia F4b (branch `spec-f4b-acesso-entre-clientes`, worktree `C:\Temp\wtf4b`; ADR-015 e ADR-014). Entrou: `V11__acesso_da_equipe.sql` (`equipe.acesso` com RLS forçado e a política da camada, `equipe.clientes()` e `situacao_do_cliente(bigint)` do resolvedor, `GRANT SELECT (nome)` em `cliente` para ele) e `V12__modelo_comercial.sql` (`equipe.conta`, `plano`, `assinatura`, `pagamento`, tudo fora de `public`); a V11 acrescenta também a coluna `webhook_evento.suspenso` (DEFAULT false), a marca do evento gravado na suspensão, que o reprocesso e a reentrega respeitam (D14: nenhuma resposta retroativa); `base/equipe/` (`AcessosDaEquipe`, `AcessoDaEquipe`, `AcessoProperties`, `AuditoriaDoAcesso`); `base/cliente/` (`ResolvedorDoCliente` devolve `ClienteResolvido` com a situação, `ContextoDoCliente.naRota(cliente, suspenso, ...)` e `suspenso()`, `FiltroDoCliente` com o token de acesso e o cliente `encerrado`); `base/seguranca/` (token com `acs`, `emitirDeAcesso`, função `equipe` do catálogo, `somente_leitura` no `SessaoInterceptor`); módulo `equipe/` (`EquipeController`, as três rotas); `auditoria/` (a linha da abertura e do encerramento no cliente acessado); `webhook/` e `atendimento/` (encerrado ignorado na chegada; suspenso grava e para); `docs/contrato/` e `rotas-entre-clientes.json` com as três rotas; deploy: rótulo 12 e `versao_compativel_com` com `12 → 11 → 10`.

Testes novos: `isolamento/EquipeEntreClientesTest` (o "pronto"), `equipe/EquipeController{Pessoal,Atendimento}Test`, `base/equipe/{AcessosDaEquipe,ModeloComercialNoBanco}Test`, `base/cliente/{SituacaoDoCliente,VoltaDaV12ParaV10}Test`, `webhook/WebhookDeClienteNaoAtivo{Pessoal,Atendimento}Test`, `canal/WebhookDeClienteSuspensoPessoalTest`, `atendimento/WebhookDeClienteSuspensoAtendimentoTest`; alterados os herdados listados em `docs/pendencias.md` (2026-11-26 F4b); `deploy/tests/test_flyway_no_rollback.py`. Produção: sem mudança de comportamento (um cliente só, `ativo`). Desvios e decisões: `docs/pendencias.md` (2026-11-26 F4b).
