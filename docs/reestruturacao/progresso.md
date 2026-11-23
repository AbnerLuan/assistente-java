# Progresso da reestruturação

Retome por aqui se a sessão for reiniciada ou compactada. Plano em `README.md`; regras no pedido do dono
(2026-11-23): uma spec por vez, PR com `pronto` verde, parar nas ADRs, em dúvida de borda observada e em mudança de
contrato.

## Estado

| Spec | Situação | PR | Observação |
|---|---|---|---|
| 20 — base pós-migração | implementada, indo para PR (branch `spec-20-base-pos-migracao`) | — | spec em `docs/specs/20-base-pos-migracao.md`; inventário em `inventario-python.md` |
| 20b — Java dono do painel e dos guias (build sem o repo Python) | implementada e revisada, PR depois do merge da 20 | spec-20b-java-dono-do-painel | schema, `trocar.sh`, homologação e o padrão local `assistente.docs.dir=${DOCS_DIR:docs}` (agora `docs/guias`) ficam para a 20c |
| 21 — auditoria (só leitura) | fila | — | **parar e mostrar ao dono** resumo, ordem e ADRs |
| 22 — padrões por ferramenta | aguarda ADRs | — | |
| 23+ — refatoração por módulo | aguarda ADRs | — | ordem sai da 21 |

## Decisões do dono

- 2026-11-23: repo Java dono de tudo, inclusive o front; repo Python esquecido.
- 2026-11-23: transcritor (Whisper) segue em Python; o job `python` da esteira fica para ele, `deploy/tests` e
  `scripts/tests`.
- 2026-11-23: não há dado de cliente em produção; banco pode ser reestruturado (na fundação multi-cliente).
- 2026-11-23: contrato sem springdoc (rotas do Spring contra o OpenAPI herdado, que vira do Java); testes que
  conferiam a migração saem com ela.
- 2026-11-23: reestruturar para crescer com estrutura, "mesmo que signifique dar um passo atrás".

## Dúvidas abertas

- (nenhuma)

## Próximo passo

Implementar a spec 20 (`/abner:entrega docs/specs/20-base-pos-migracao.md`), PR e merge; depois escrever a 20b.
