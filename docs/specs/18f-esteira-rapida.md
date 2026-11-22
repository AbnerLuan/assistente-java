# 18f — Esteira rápida: filtro por tipo de mudança e Maven em shards

## Objetivo
O job `backend` leva cerca de 15 min por run (Maven, ~15,4 mil testes, runner de 2 núcleos) e trava os avanços. Reduzir a espera sem pular nem
silenciar teste: PR que não toca o que os testes Java leem não roda o Maven, e o Maven roda em 4 shards paralelos.

## Decisões
- D1 (dono, 2026-11-22): reduzir o tempo de espera; nenhum teste é pulado, e o `pronto` continua exigindo tudo que for relevante.
- D2: o filtro do `backend` é por exclusão, com lista explícita e comentada no workflow. Saem: `deploy/**`, `transcritor/**`, `scripts/tests/**`,
  `scripts/ci_conferir.py`, `scripts/ci_shards.py`, `scripts/suite.py`, `Dockerfile`, `.dockerignore`, `docker-compose*.yml` (mais os docs que já saíam).
  Ficam disparando o Maven o que os testes Java leem: `scripts/paridade/**` (inclui o README), `CLAUDE.md`, `docs/contrato/**`, `pom.xml`, `.mvn/**`,
  `mvnw*`, `src/**` e o próprio workflow. Um teste Python varre os literais de caminho em `src/test/java` e reprova se algum cair fora do filtro.
- D3: os testes Python (`scripts/tests`, `deploy/tests`, `transcritor`) saem do `backend` e vão para o job `python`, que roda em toda mudança que não
  seja só documentação (mesmo filtro antigo do `backend`) e no push da main que não foi testado. `publicar`/`deploy` exigem `backend` e `python`.
- D4: 4 shards (`scripts/ci_shards.py`), por classe de teste, divisão gulosa pelo tamanho do arquivo (proxy do tempo), desempate por nome; depende só do
  conteúdo do commit, então todos os shards calculam a mesma partição. Cada shard roda `-Dtest=<classes>`.
- D5: sem `-T`, sem `forkCount` e sem paralelismo dentro do job (testes de tempo no runner de 2 núcleos). Cache do Maven mantido.
- D6: o `ci_conferir.py` e a regra "push na main não re-testa merge de PR verde e atualizado" não mudam.

## Escopo
- `.github/workflows/deploy.yml`: filtros `python` e `backend`, job `python`, `backend` em matriz, `needs`/`if` de `pronto`, `publicar` e `deploy`.
- `scripts/ci_shards.py` (descobrir, repartir, conferir partição e relatórios).
- Testes em `deploy/tests/test_esteira_rapida.py`; ajuste de um teste de `test_workflow.py` (os testes Python agora estão no job `python`).

## Fora do escopo
- Paralelismo dentro do Maven, mudança de runner, cache de contexto Spring, reorganizar ou apagar testes.
- Mudar o `imagem`, o `publicar`/`deploy` além das condições de `needs`.

## Arquivos e interfaces
- `scripts/ci_shards.py classes N I | particao N | conferir N I [pasta]`.
- Check `pronto` inalterado; os checks `backend` viram `backend (shard i/4)`.

## Critérios de aceite
- **CA18.70** Dado um PR que muda só `deploy/**`, `transcritor/**`, `scripts/tests/**`, `scripts/ci_*.py`, Dockerfile ou docs, então o `backend` fica
  `skipped` e o `python` roda; mudança em `src/**`, `pom.xml`, `CLAUDE.md`, `scripts/paridade/**`, `docs/contrato/**` ou no workflow dispara o Maven.
- **CA18.71** Os shards são uma partição exata das classes de teste do surefire (disjuntos, união = todas, abstratas fora), estável e equilibrada.
- **CA18.72** O `backend` é uma matriz de 4 shards sem fail-fast, com passo que reprova se a partição não cobre tudo e passo que reprova se alguma
  classe do shard não gerou relatório; sem `-DskipTests`, `-T`, `forkCount` nem `continue-on-error`; cache do Maven mantido.
- **CA18.73** O `pronto` exige `backend` (todos os shards) e `python`; `publicar` e `deploy` só com ambos verdes (ou PR já testado).
- **CA18.74** Push na main continua conferindo o PR (`ci_conferir.py`) e só testa se `testado != true`.
- **CA18.75** Dado um push na main cujo diff (`HEAD^1..HEAD`) só tem `docs/**`, `.claude/**`, `deploy/tests/**`, `deploy/homologacao/**`,
  `scripts/tests/**` ou `*.md`, então o `conferir` dá `afeta_producao=false` (com notice) e `publicar`/`deploy` são pulados; qualquer outro
  arquivo, diff vazio ou erro dá `true` (falha segura). `workflow_dispatch` continua publicando sempre. (`scripts/ci_afeta_producao.py`)

## Testes exigidos
- `deploy/tests/test_esteira_rapida.py`: CA18.70 (emulação do filtro + varredura dos caminhos lidos pelos testes Java), CA18.71 (partição no repo e em
  repo sintético), CA18.72 a CA18.74 (leitura do workflow). `python -I -m unittest discover -s deploy/tests` e `-s scripts/tests`.

## Verificação ponta a ponta
- `python scripts/ci_shards.py particao 4` e, no primeiro PR, comparar o tempo por shard no resumo do run; reequilibrar (ex.: pesos medidos) se um
  shard passar de ~1,3x a média. PR só de `deploy/**` deve terminar em poucos minutos.
