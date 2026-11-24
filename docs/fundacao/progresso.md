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
| F1b — SQL portável, `@Transactional`, `infra/` | fila | — | ainda no SQLite, comportamento idêntico |
| F1c — a troca (datasource PG, conversão na borda, migração em produção) | fila | — | produção só com novo ok do dono |
| F2 — cliente (`tenant`) e RLS | fila | — | |
| F3 — tarefas de fundo e limites por cliente | fila | — | |
| F4 — equipe e acesso entre clientes | fila | — | |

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

**Pendente (não é desta spec)**: o ensaio com cópia do backup de cada instalação (`C:\Temp\ensaio-f1`, fora do repo; só a conferência volta para cá) depende de baixar o backup da VPS e fica para o dono rodar; a esteira (`pronto`) só pode ser conferida depois do push, em especial os 4 shards com o Testcontainers nos runners do PC.
