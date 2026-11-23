# Progresso da reestruturação

Retome por aqui se a sessão for reiniciada ou compactada. Plano em `README.md`; regras no pedido do dono
(2026-11-23): uma spec por vez, PR com `pronto` verde, parar nas ADRs, em dúvida de borda observada e em mudança de
contrato.

## Estado

| Spec | Situação | PR | Observação |
|---|---|---|---|
| 20 — base pós-migração | implementada, indo para PR (branch `spec-20-base-pos-migracao`) | — | spec em `docs/specs/20-base-pos-migracao.md`; inventário em `inventario-python.md` |
| 20b — painel e guias no repo Java | em andamento em paralelo (worktree `C:\Temp\wt20b`, branch `spec-20b-java-dono-do-painel`) | — | só o build; a máquina da troca vai para a 20c |
| 20c — fim da máquina da troca (`trocar.sh` volta, homologação do Python, `referencia/`, nome do schema) | fila | — | depois da 20b |
| 21 — auditoria (só leitura) | em andamento em paralelo (worktree `C:\Temp\wt21`, branch `spec-21-auditoria`, 8 auditores) | — | **parar e mostrar ao dono** resumo, ordem e ADRs |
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
- 2026-11-23: acelerar com frentes em paralelo (20, 20b e 21 ao mesmo tempo, cada uma no seu worktree).

## Dúvidas abertas

- (nenhuma)

## Próximo passo

PR e merge da 20; em paralelo a 20b (worktree `C:\Temp\wt20b`) e a 21 (worktree `C:\Temp\wt21`). Na 21, parar e mostrar
ao dono o resumo, a ordem e as ADRs.
