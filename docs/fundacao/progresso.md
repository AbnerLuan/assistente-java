# Progresso da fundação multi-cliente

Retome por aqui se a sessão for reiniciada ou compactada. Plano, decisões do dono e regras em `README.md`. Pedido do
dono (2026-11-24): uma spec por vez (F1 a F4) no fluxo normal; antes da spec da F1, levar ao dono o desenho do schema,
a migração do PESSOAL (ensaio, conferência, volta), o que instalar para o Testcontainers e as contradições plano x
código, e esperar a aprovação. Parar e perguntar: mudança de contrato da API, migração de dados rodando em produção e
antes de cada merge que mexa no banco de produção.

## Estado

| Spec | Situação | Branch / PR | Observação |
|---|---|---|---|
| Decisão 2 na ADR-009 | registrada 2026-11-24 | `docs-fundacao-adr009` | uma instância; código novo não cria estado em memória que impeça escalar |
| F1 — PostgreSQL e Flyway | levantamento para o dono | — | espera a aprovação antes da spec |
| F2 — cliente (`tenant`) e RLS | fila | — | |
| F3 — tarefas de fundo e limites por cliente | fila | — | |
| F4 — equipe e acesso entre clientes | fila | — | |
