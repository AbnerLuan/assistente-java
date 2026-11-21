# 18a — Esteira de CI no GitHub (parte de testes)

## Objetivo

Com o remoto privado `AbnerLuan/assistente-java` criado em 2026-11-21, todo PR do repo Java passa a ser testado no
GitHub pela mesma esteira do Python (`py:.github/workflows/deploy.yml`, spec 36 do Python). Esta entrega traz só a parte
de testes. O job `deploy` e o smoke entram na 18c, junto com o script de atualização da VPS.

## Decisões

- **D1. O workflow é cópia fiel do Python, com o mesmo nome** (`.github/workflows/deploy.yml`, `name: CI/CD`), os mesmos
  gatilhos (push na `main`, PR para a `main` em `opened|synchronize|reopened|ready_for_review`, `workflow_dispatch`), a
  mesma `concurrency`, as mesmas `permissions` e o mesmo runner fixo `ubuntu-24.04`. Diferenças, só onde a linguagem
  obriga:
  - o job `backend` usa `actions/setup-java` (Temurin 25, cache `maven`) e roda `./mvnw -q -B test`;
  - o mesmo job roda depois os testes dos scripts (D3) e do `transcritor/` (`python -m unittest`), com
    `actions/setup-python` 3.13, porque há testes Java que chamam o `python` do PATH;
  - não há job `painel`, porque o Angular não mora neste repo e é construído do `frontend/` do Python na 18c;
  - o job `imagem` existe, mas os passos de build só rodam quando o `Dockerfile` existir
    (`hashFiles('Dockerfile') != ''` em cada passo, porque o `hashFiles` não vale no `if` do job). A 18c o liga.
  (dono, 2026-11-21: "esteira cicd idêntica à do PY").
- **D2. O filtro do `backend` é por exclusão, como no Python.** Ficam fora só os arquivos que nenhum teste e nenhum
  código lê: `.claude/**`, `docs/specs/**`, `docs/pendencias.md`, `docs/roteiro.md`, `docs/poc-medicao.md`, `README.md`,
  `HELP.md` e `DESIGN.md`. O `CLAUDE.md` e o `scripts/paridade/README.md` **ficam dentro**, porque o
  `CentralTravas11cTest` os lê. O `docs/contrato/**` também fica dentro.
- **D3. O `scripts/ci_conferir.py` é copiado sem mudança do Python** (só stdlib). A conferência vale como está: o push
  na `main` só pula os testes quando o merge é exatamente o head de um PR com o `pronto` verde e atualizado com a `main`.
  Os testes dele (`py:tests/ci/test_spec36_conferir.py`) são portados para `scripts/tests/test_ci_conferir.py` com
  `unittest` da stdlib, porque o repo Java não tem pytest. É o mesmo padrão do `transcritor/`, com um `subTest` no lugar
  de cada `parametrize`, as mesmas asserções e os mesmos casos.
- **D4. A suíte precisa passar em Linux.** Ela só rodou em Windows até agora. Uma falha que só aparece no runner é
  corrigida na causa, que pode ser caminho, separador, fim de linha, permissão, fuso ou `python` vs `python.exe`, sem
  `@Disabled` nem `@DisabledOnOs`. Teste que depende de algo que só existe na máquina do dono (a extração do Python, o
  `.venv` do repo Python) precisa já pular sozinho quando essa coisa falta. Se não pular, isso é bug do teste.
- **D5. O fluxo muda de merge local para PR.**
  - O `CLAUDE.md` e o `.claude/fluxo.json` deixam de dizer "sem remoto". Agora é branch, push da branch e PR (com no
    máximo 3 abertos), seguidos de `gh pr merge --merge` com a esteira verde.
  - O push na `main` continua bloqueado pelo hook. O GitHub grátis não tem proteção de branch em repo privado, como no
    Python.
  - O push inicial da `main` foi feito pelo dono.
- **D6. Antes da 18c, o merge na `main` não deploya nada**, porque o workflow não tem job `deploy`. O deploy na VPS só
  passa a existir com a 18c, e mesmo assim sem assumir o PESSOAL até a troca.

## Escopo

- `.github/workflows/deploy.yml` com os jobs `mudancas`, `conferir`, `backend`, `imagem` e `pronto`.
- `scripts/ci_conferir.py`, copiado do Python, e `scripts/tests/test_ci_conferir.py`, portado.
- Um novo alvo `scripts` no `.claude/fluxo.json` (`python -m unittest discover -s scripts/tests`), também usado pelo
  CI.
- As correções de portabilidade que o runner Linux mostrar (D4).
- `CLAUDE.md`, `docs/specs/README.md` (se citar merge local), `docs/roteiro.md` e `docs/pendencias.md`, com o fluxo novo
  e a estratégia do corte do PESSOAL.

## Fora do escopo

- O job `deploy`, o smoke, os secrets `VPS_*` e `SMOKE_*`, o `Dockerfile` e qualquer coisa na VPS (18c).
- O código do corte (18b).
- As specs 13a a 17 do ATENDIMENTO. A branch da 13a fica parada até depois da troca.

## Arquivos e interfaces

- Novos: `.github/workflows/deploy.yml`, `scripts/ci_conferir.py`, `scripts/tests/test_ci_conferir.py`.
- Alterados: `.claude/fluxo.json`, `CLAUDE.md`, `docs/roteiro.md`, `docs/pendencias.md` e os testes ou o código que
  falharem só em Linux.
- O job `pronto` é o check que o `ci_conferir.py` procura, com nome exato `pronto` e app `github-actions`.

## Critérios de aceite

- **CA18.60** Dado um PR para a `main` fora de rascunho que muda `src/**`, quando o CI roda, então os jobs `mudancas`,
  `backend` e `pronto` rodam e o `pronto` fica verde só com o `backend` verde.
- **CA18.61** Dado um PR que muda só `docs/specs/**` ou `.claude/**`, então o `backend` fica `skipped` e o `pronto`
  fica verde. Dado um PR que muda `CLAUDE.md`, o `backend` roda.
- **CA18.62** Dado um PR em rascunho, nenhum job roda, e o `pronto` não fica `success`.
- **CA18.63** Dado um push na `main` que é o merge de um PR testado, verde e atualizado, então o `conferir` dá
  `testado=true` e o `backend` não roda de novo. Em qualquer outro caso (push direto, PR vermelho, PR desatualizado,
  erro da API), dá `testado=false` e o `backend` roda na `main`.
- **CA18.64** O `ci_conferir.py` é byte a byte o do Python em `2615734`, e os testes portados cobrem todos os casos do
  `test_spec36_conferir.py`, verdes com `python -m unittest`.
- **CA18.65** `./mvnw -q -B test` passa no `ubuntu-24.04` com 0 falhas, e o total de testes executados é igual ao do
  Windows, contando os pulados por falta da extração do Python.
- **CA18.66** Enquanto não existir `Dockerfile`, o job `imagem` não constrói nada (só o aviso "build da imagem
  pulado") e não deixa o `pronto` vermelho.
- **CA18.67** O `CLAUDE.md` descreve o fluxo com PR e remoto e continua passando no `CentralTravas11cTest`.

## Testes exigidos

- CA18.64: `scripts/tests/test_ci_conferir.py` (unittest, API do GitHub simulada, sem rede), mais um teste que compara
  o SHA-256 do script com o do Python em `2615734`, pulado quando a extração não existe.
- CA18.60 a CA18.63, CA18.66: provados pelos runs reais do PR desta entrega, com os links e o resultado de cada job na
  matriz do PR. São eles: um PR só de docs para o CA18.61 (pode ser o primeiro commit, antes do código) e o push de
  merge para o CA18.63.
- CA18.65: o run do `backend` no PR, com a contagem de testes executados.
- CA18.67: o `CentralTravas11cTest` na suíte.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` local verde.
- O PR desta entrega verde no GitHub (`pronto` success). Depois do merge, o run do push na `main` com
  `conferir: testado=true` e sem `backend`.
