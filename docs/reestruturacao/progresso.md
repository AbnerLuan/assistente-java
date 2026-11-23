# Progresso da reestruturação

Retome por aqui se a sessão for reiniciada ou compactada. Plano em `README.md`; regras no pedido do dono
(2026-11-23): uma spec por vez, PR com `pronto` verde, parar nas ADRs, em dúvida de borda observada e em mudança de
contrato.

## Estado

| Spec | Situação | PR | Observação |
|---|---|---|---|
| 20 — base pós-migração | implementada, indo para PR (branch `spec-20-base-pos-migracao`) | — | spec em `docs/specs/20-base-pos-migracao.md`; inventário em `inventario-python.md` |
| 20b — Java dono de tudo (painel, guias, schema, fim do corte) | fila | — | nasce do inventário da 20; a auditoria acrescentou `testes-e-esteira` #27, #30-#32 (filtro de `docs/**` na esteira, testes de deploy presos ao `2615734`, mais 2 usuários do `schema-python.sql`) |
| 21 — auditoria (só leitura) | consolidada; aguardando o dono aprovar as ADRs | — | branch `spec-21-auditoria`; `docs/auditoria/00-resumo.md` (totais, 20 achados, grafo, ordem, dúvidas) e `docs/adr/001`-`013` |
| 21b — expurgo da assistente técnica | fila (depois da aprovação) | — | defeito: `AssistenteTecnica.expurgar()` nunca roda (`atendimento-assistente.md` #1); spec curta, antes da 22 |
| 22 — padrões por ferramenta + rede de testes | aguarda ADRs | — | ArchUnit, Spotless, Error Prone/NullAway, golden de resposta sem ordem (ADR-002, 003, 012) |
| 23 — base (fatiar `nucleo`, quebrar ciclos, `ia/`, `compat/`) | aguarda ADRs | — | ordem em `00-resumo.md`, seção 4 |
| 24 — `webhook` + `canal` | aguarda ADRs | — | |
| 25 — `numeros` | aguarda ADRs | — | |
| 26 — `agentes` + `central` (+ `ia/`) | aguarda ADRs | — | |
| 27 — `conversas`, `sessao`, `painel`, `custos`, `logs`, `servicos`, `auditoria`, `admins` (+ `historico`) | aguarda ADRs | — | |
| 28 — `atendimento` raiz | aguarda ADRs | — | |
| 29 — subpacotes do `atendimento` | aguarda ADRs | — | |
| FI-1 a FI-6 — "fim das imitações" (tipo 2 que muda status ou corpo de borda) | aguarda o dono aprovar a lista de cada lote | — | fora das 23+; FI-1 (validação e erros) recomendado logo depois da 23; lotes em `00-resumo.md`, seção 4 |

## Decisões do dono

- 2026-11-23: repo Java dono de tudo, inclusive o front; repo Python esquecido.
- 2026-11-23: transcritor (Whisper) segue em Python; o job `python` da esteira fica para ele, `deploy/tests` e
  `scripts/tests`.
- 2026-11-23: não há dado de cliente em produção; banco pode ser reestruturado (na fundação multi-cliente).
- 2026-11-23: contrato sem springdoc (rotas do Spring contra o OpenAPI herdado, que vira do Java); testes que
  conferiam a migração saem com ela.
- 2026-11-23: reestruturar para crescer com estrutura, "mesmo que signifique dar um passo atrás".

## Dúvidas abertas

- As da seção 7 de `docs/auditoria/00-resumo.md`. Bloqueiam: A1 (escopo das 23+), A2 (golden na 22), A3 (21b), B1-B4
  (lotes "fim das imitações" e o tipo dos fios com a Central e com a empresa).
- Idempotência da Central (byte a byte ou JSON?): o repo da Central não foi encontrado nesta máquina; segue como dúvida.

## Próximo passo

Aprovação do dono: ADRs 001-013, ordem das specs (21b, 22, 23-29, lotes "fim das imitações") e as dúvidas que
bloqueiam. Depois, PR da 21 e a 21b.
