# Progresso da reestruturação

Retome por aqui se a sessão for reiniciada ou compactada. Plano em `README.md`; regras no pedido do dono
(2026-11-23): uma spec por vez por frente, PR com `pronto` verde, parar nas ADRs, em dúvida de borda observada e em
mudança de contrato. Frentes independentes rodam em paralelo, cada uma no seu worktree (máximo de 3 PRs abertos).

## Estado

| Spec | Situação | Branch / PR | Observação |
|---|---|---|---|
| 20 — base pós-migração | **mergeada** 2026-11-23 | PR #26 | instruções, contrato do Java (`ContratoDasRotas*Test`), fim da paridade, inventário |
| 20b — painel e guias no repo Java | revisada, PR aberto | `spec-20b-java-dono-do-painel` (worktree `C:\Temp\wt20b`) | depois do merge: `/abner:pos-deploy` e apagar o secret `PYTHON_REPO_KEY` |
| 20c — fim da máquina da troca | implementada, PR quando houver vaga | `spec-20c-fim-da-troca` (worktree `C:/Temp/wt20c`) | saem `trocar.sh`, `.trocado`, `referencia/` e `homologacao/`; `schema.sql`; `assistente.docs.dir` = `docs/guias`; esteira sem Maven para specs, auditoria, ADRs e reestruturação. Depois do merge: deploy com `ESTADO=trocado` e `/abner:pos-deploy` |
| 21 — auditoria (só leitura) | consolidada, PR aberto; **aguardando o dono aprovar as ADRs 001-013** | `spec-21-auditoria` (worktree `C:\Temp\wt21`) | resumo em `docs/auditoria/00-resumo.md` |
| 21b — expurgo de 90 dias da assistente técnica | implementada (CA21b.1-4 verdes), PR quando houver vaga | `spec-21b-expurgo-assistente` (worktree `C:\Temp\wt21b`) | defeito achado na auditoria |
| 22c — rede de testes: golden por rota e base de teste única | em andamento (branch `spec-22c-rede-de-testes`) | — | ADR-012; golden PESSOAL (28 GET) e ATENDIMENTO (48 GET) + erros de escrita; base única só em parte (ver pendências) |
| 22 — padrões por ferramenta | aguarda ADRs | — | ADR-002, 003 |
| 23 — base (`nucleo` fatiado, ciclos, `base.*`, `ia/`, `compat/`) | aguarda ADRs | — | |
| FI-1 — fim das imitações: validação e erros | aguarda ADRs e lista aprovada | — | recomendado logo depois da 23 |
| 24-29 — módulos | aguarda ADRs | — | ordem no resumo da auditoria |
| FI-2 a FI-6 | aguarda o dono | — | cada lote com a lista de mudanças aprovada |

## Decisões do dono

- 2026-11-23: repo Java dono de tudo, inclusive o front; repo Python esquecido.
- 2026-11-23: transcritor (Whisper) segue em Python; o job `python` da esteira fica para ele, `deploy/tests` e
  `scripts/tests`.
- 2026-11-23: não há dado de cliente em produção; banco pode ser reestruturado (na fundação multi-cliente).
- 2026-11-23: contrato sem springdoc (rotas do Spring contra o OpenAPI herdado, que vira do Java); testes que
  conferiam a migração saem com ela.
- 2026-11-23: reestruturar para crescer com estrutura, "mesmo que signifique dar um passo atrás".
- 2026-11-23: acelerar com frentes em paralelo (cada uma no seu worktree).

## Dúvidas abertas

- ADRs 001-013 (aprovar ou ajustar) e as dúvidas da seção 7 do `docs/auditoria/00-resumo.md`; as que bloqueiam:
  lotes "fim das imitações" com lista aprovada, golden na 22, 21b antes da 22, e se há cliente da API além do painel.

## Próximo passo

Mergear 20b e 21 com a esteira verde; abrir a 21b; depois da aprovação das ADRs, a 22.

## Pendência da 22c (base única, D4)

`TesteBase` agora ativa o profile `test` (amostra de ~12 mil testes em vários módulos sem mudança de resultado). A junção
de `src/test/resources/application.properties` em `application-test.yml` ficou de fora: `TravaDoCerebroTest` e
`LembretesTarefasDeFundoDesligadasTest` leem o arquivo `application.properties` direto, então removê-lo mudaria o
resultado deles, e teste não se altera para passar. Decisão do dono: mudar esses dois testes (spec própria) e então
juntar os arquivos. Para as duas bases terem o mesmo `bot-url-interna-url`, o yml passou a usar o valor com barra final.
`ReceptorDoWebhookAtendimentoTest.ca03_3` falhou uma vez na amostra (mensagem sobrando de outro teste) e passou 2 de 2
isolado: a intermitência já registrada (auditoria #33), não da unificação.
