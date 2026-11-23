# 20b — Painel e guias no repo Java (o build não depende mais do repo Python)

## Objetivo
Hoje a imagem de produção só sai com o checkout do repo Python (`deploy/painel-ref` + secret `PYTHON_REPO_KEY`), de
onde vêm o painel Angular e os três guias servidos pela API. O dono decidiu que o repo Java é dono de tudo: o código
do painel e os guias passam a morar aqui, a esteira testa e constrói o painel, e a imagem sai sem o repo Python.

## Decisões
- **D1 (dono, 2026-11-23):** repo Java dono de tudo, "mesmo que precisemos refatorar coisas até no front".
- **D2 (sessão):** a cópia é do commit `2615734` do repo Python, que é ao mesmo tempo o `deploy/painel-ref` em produção
  e a ponta da `main` de lá (conferido em 2026-11-23: nenhum commit depois dele em `frontend/` nem nos guias). Cópia
  byte a byte por `git archive` (LF), sem mudar uma linha do painel: a imagem nova tem de servir o mesmo painel.
- **D3 (sessão):** o painel fica em `frontend/` na raiz (mesmo caminho do Python: o `outputPath` `../static` e o
  `lint:css` continuam valendo); os guias em `docs/guias/` (`guia.md`, `guia-atendimento.md`,
  `contrato-gateway-empresa.md`).
- **D4 (sessão):** a esteira ganha o job `painel` (Node 24, `npm ci`, `npx ng test --watch=false`, `npx ng build`),
  copiado do job do Python, disparado por `frontend/**` e pelo workflow, e exigido pelo `pronto`. Os testes do painel
  usam vitest com jsdom: não precisam de navegador no runner.
- **D5 (sessão):** saem `deploy/painel-ref`, `deploy/ci/painel-stub/`, o job `chave`, o secret `PYTHON_REPO_KEY` (do
  workflow; apagar o secret no GitHub fica para o dono depois do merge) e os contextos nomeados `painel` e `guias` do
  build. O rótulo `br.com.confirmia.painel-ref` sai; a revisão da imagem (`org.opencontainers.image.revision`) já
  identifica o painel, porque ele está no mesmo commit.
- **D7 (implementação, 2026-11-23):** única diferença de byte para o Python: o teste `frontend/src/app/**/spec11-ajuda.spec.ts`
  lia os guias em `../docs/guia*.md`; com a D3 passou a ler `../docs/guias/` (linha 1254). Código do painel intacto. A
  prova do `publicar` passou a conferir `/app/static/index.html` e o SHA-256 dos guias na imagem.
- **D6 (sessão):** a máquina da troca Python → Java (`trocar.sh`, `deploy/homologacao` com o Python,
  `deploy/vps/referencia/`) e o nome `schema-python.sql` ficam para a **20c**, para esta spec mexer só no build.

## Escopo
1. `frontend/` com o conteúdo de `frontend/` do repo Python em `2615734` (sem `node_modules`, `.angular`, `dist`).
2. `docs/guias/` com os três guias do mesmo commit.
3. `Dockerfile`: estágio `angular` copia `frontend/` do contexto do build; estágio final copia `docs/guias/`; sem
   `PAINEL_REF`. `.dockerignore`: deixa entrar `frontend/` (menos `node_modules`, `.angular`, `dist`) e `docs/guias/`.
4. `.github/workflows/deploy.yml`: job `painel` (D4); `imagem` e `publicar` sem checkout do repo Python, sem contextos
   nomeados e sem `PYTHON_REPO_KEY`; job `chave` removido e `publicar` sem depender dele; `pronto` exige `painel`;
   filtros: `frontend/**` dispara `painel` e `imagem`, não dispara o Maven; `docs/guias/**` dispara `imagem` e `painel` (o
   teste do painel confere as âncoras dos guias).
5. `scripts/ci_afeta_producao.py`: `frontend/**` e `docs/guias/**` afetam produção (entram na imagem).
6. `.gitignore`: `frontend/node_modules/`, `frontend/.angular/`, `static/`.
7. `deploy/tests` ajustados ao build novo (`test_imagem.py`, `test_workflow.py`, `test_operacao.py`,
   `test_esteira_rapida.py`) e `deploy/homologacao/verificar.py` (mensagem que cita o painel-ref).
8. `CLAUDE.md`, `docs/reestruturacao/inventario-python.md` e `progresso.md` atualizados; `.claude/fluxo.json` ganha a
   suíte `painel` (`npm ci` e `npx ng test --watch=false` em `frontend/`).

## Fora do escopo
- Mudar qualquer linha do painel ou dos guias; trocar versão de Angular ou de dependência.
- `trocar.sh`, `deploy/homologacao` (além da mensagem do item 7), `deploy/vps/referencia/`, renomear o schema (20c).
- `src/main` e o contrato da API.

## Arquivos e interfaces
- Criados: `frontend/**`, `docs/guias/*.md`, esta spec.
- Alterados: `Dockerfile`, `.dockerignore`, `.gitignore`, `.gitattributes`, `.github/workflows/deploy.yml`,
  `scripts/ci_afeta_producao.py`, `deploy/tests/*.py` citados, `deploy/homologacao/verificar.py`, `.claude/fluxo.json`,
  `CLAUDE.md`, docs da reestruturação.
- Apagados: `deploy/painel-ref`, `deploy/ci/painel-stub/`.
- Nenhum endpoint, DTO ou tabela.

## Critérios de aceite
- **CA20b.1** Dado `frontend/` e `docs/guias/`, quando comparados com `git archive 2615734` do repo Python, então são
  idênticos byte a byte (mesma lista de arquivos e mesmo SHA-256 de cada um).
- **CA20b.2** Dado `frontend/`, quando roda `npm ci`, `npx ng test --watch=false` e `npx ng build`, então passam e o
  build gera `static/index.html`.
- **CA20b.3** Dado o `Dockerfile`, quando a imagem é construída só com este repo (sem contexto nomeado, sem secret),
  então `/app/static/index.html` e os três guias em `/app/docs/` existem e os guias têm o mesmo SHA-256 de
  `docs/guias/`.
- **CA20b.4** Dado `.github/workflows/deploy.yml`, quando lido, então não cita `PYTHON_REPO_KEY`, `painel-ref`,
  `painel-stub`, `python-ref` nem `AbnerLuan/assistente` (o repo Python); tem o job `painel` exigido pelo `pronto`; e
  `publicar` não depende de `chave`.
- **CA20b.5** Dado os filtros, quando muda só `frontend/**`, então disparam `painel` e `imagem` e não disparam o Maven;
  `ci_afeta_producao` diz que `frontend/**` e `docs/guias/**` afetam produção.
- **CA20b.6** Dado `deploy/tests`, `scripts/tests` e a suíte Maven, quando rodam, então passam.
- **CA20b.7** Dado o merge na `main`, quando a esteira roda, então `publicar` e `deploy` passam sem o secret do repo
  Python, e em produção `GET /admin` dos dois perfis devolve o painel e `/api/docs` devolve o `guia.md`.

## Testes exigidos
- CA20b.1 → script de conferência no PR (lista e SHA-256 dos dois lados), saída colada no PR.
- CA20b.2 → job `painel` da esteira e `.claude/fluxo.json` (`scripts/suite.py painel`).
- CA20b.3 → `deploy/tests/test_imagem.py` (estático: `COPY` de `frontend/` e `docs/guias/`; sem contexto nomeado) e a
  prova da imagem no `publicar` (já confere os guias).
- CA20b.4, CA20b.5 → `deploy/tests/test_workflow.py` e `test_esteira_rapida.py`; `scripts/tests` para o
  `ci_afeta_producao`.
- CA20b.6 → `python scripts/suite.py tudo`.
- CA20b.7 → `/abner:pos-deploy` depois do merge.

## Verificação ponta a ponta
- `python scripts/suite.py tudo` verde (inclui o painel).
- `docker build .` local só com o repo, e `docker run` para conferir `/app/static/index.html` e `/app/docs/*.md`.
- Depois do merge: run da `main` com `publicar` e `deploy` verdes; `curl` em `https://atendimento.confirmia.com.br/admin`
  e no painel do PESSOAL (200, HTML do Angular) e `/api/docs` com token do dono; nada de 502.
