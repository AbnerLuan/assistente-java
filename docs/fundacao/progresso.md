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
| F1 — PostgreSQL e Flyway | levantamento entregue ao dono 2026-11-24 | — | espera a aprovação (abaixo) antes da spec |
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
