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
| 22 — padrões por ferramenta + golden por rota | fatiada: 22a mergeada (formatação); **22b implementada** (ver abaixo); 22c aguarda | `spec-22b-arquitetura-e-analise` (worktree `C:\Temp\wt22b`) | ADR-002, 003, 012 |
| 23 — base (`nucleo` fatiado, ciclos, `base.*`, `ia/`, `compat/`) | aguarda ADRs | — | |
| FI-1 — fim das imitações: validação e erros | aguarda ADRs e lista aprovada | — | recomendado logo depois da 23 |
| 24-29 — módulos | aguarda ADRs | — | ordem no resumo da auditoria |
| FI-2 a FI-6 | aguarda o dono | — | cada lote com a lista de mudanças aprovada |

## Ponto de partida das 23+ (spec 22b, 2026-11-24)

Violações congeladas no `archunit_store` (ArchUnit 1.5.1; as 23+ encolhem estes números e o PR mostra antes e depois):

| Regra | Congeladas |
|---|---|
| 1. sem ciclo entre módulos (uma linha por dependência de classe que fecha ciclo) | 695 |
| 2. só a raiz de outro módulo (nunca o subpacote) | 262 |
| 3. `..domain..` sem Spring, JDBC nem HTTP | 0 (não há pacote `domain`) |
| 4. `..base..` sem módulo de negócio | 0 (não há pacote `base`) |
| 5. controller não depende de `JdbcClient` | 23 |
| 6. nome de classe sem `Python`/`Py`/`Pydantic`/`Jiter` (fora de `compat`) | 12 |
| 7. teste não estende base de outro módulo | 47 |

Avisos do Error Prone 2.53.0 + NullAway 0.14.4 (`config/linha-de-base/error-prone.txt`): **1370**. NullAway 1318 (principais: 854 passando
`null`/`@Nullable` onde se exige `@NonNull`, 345 retornando `@Nullable`, 47 desreferenciando, 25 atribuindo, 22 campo não
inicializado, 17 inicializador, 4 `for` aprimorado, 2 unboxing: com `AnnotatedPackages=br.com.confirmia.assistente` e sem `@NullMarked`
em nada, todo o código conta como não nulo por padrão, então cada `null` passado ou devolvido é aviso); 50 de outras verificações
(BooleanLiteral 7, StringCaseLocaleUsage 6, ReferenceEquality 4, OperatorPrecedence 4, CanonicalDuration 4, ArrayRecordComponent 4, e
outras 1 a 3 cada) e 2 do javac (`SMART_LIFECYCLE_PHASE` depreciado).

Custo medido (Windows, JDK 25.0.4, Maven com `-B`, tempo de parede incluindo o Maven): compilar sem Error Prone ~7,5 s (7,1 a 8,1);
com `-Pavisos` ~18 a 22 s (+140% ou mais): acima dos 30% de D6, então o Error Prone é um job próprio da esteira (`avisos`), não
passo dos 4 shards. Os 7 testes do ArchUnit levam ~3 s (+ ~4 s de inicialização do Maven na linha de comando).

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
