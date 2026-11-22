# 18g — CI em runners próprios (PC do dono)

## Objetivo
Os minutos do GitHub Actions da conta acabaram e o dono não vai pagar. Rodar os jobs em runners self-hosted (não consomem minutos) no PC, com volta
trivial ao GitHub.

## Decisões
- D1 (dono, 2026-11-22): runners no PC (Docker Desktop/WSL2), sem pagar minutos.
- D2: `runs-on: ${{ fromJSON(vars.RUNNER_LINUX || '"ubuntu-24.04"') }}` em todo job; a variável de repositório escolhe o destino, sem ela vale o GitHub.
- D3: 4 containers `runner-1..4` (labels `self-hosted,linux,pc-abner`), imagem oficial do runner em versão fixa + ferramentas dos jobs. Não efêmeros: o
  modo efêmero exigiria um token de longa duração para re-registrar a cada job; a configuração fica num volume e o restart não pede token.
- D4: o job de imagem usa o daemon do host por `docker.sock` (buildx com driver docker-container). Risco aceito: job com acesso ao Docker do PC.

## Escopo
- `deploy.yml` (runs-on com fallback; o `concurrency` com cancelamento no PR já existia), `deploy/runner/*`, testes e esta spec.

## Fora do escopo
- Registrar os runners de fato (o dono roda `registrar.ps1`), runner Windows, mudar os jobs além do `runs-on`.

## Arquivos e interfaces
- `deploy/runner/{Dockerfile,entrypoint.sh,docker-compose.yml,registrar.ps1,README.md}`; `deploy/tests/test_runner.py`; `test_workflow.py` ajustado.

## Critérios de aceite
- **CA18.80** Todo job do `deploy.yml` usa a expressão com fallback; o `concurrency` cancela execução anterior de PR.
- **CA18.81** O compose tem 4 runners com os labels, `restart: unless-stopped`, `docker.sock` e limites de CPU/memória.
- **CA18.82** O Dockerfile usa versão fixa do runner e instala git, curl, jq, openssh-client, python3, openssl, unzip, docker CLI e buildx.
- **CA18.83** Nenhum arquivo guarda token; `registrar.ps1` usa o token só em variável de ambiente, sem imprimir, e a remove no fim.
- **CA18.84** O README explica ligar, desligar e alternar entre PC e GitHub.

## Testes exigidos
- `deploy/tests/test_runner.py` (CA18.80 a CA18.84) e o teste do `deploy` em `test_workflow.py`.

## Verificação ponta a ponta
- `python -I -m unittest discover -s deploy/tests`; `docker build deploy/runner`; depois de registrar, `gh variable set RUNNER_LINUX ...` e abrir um PR:
  os jobs devem aparecer nos runners `pc-abner-*`.
