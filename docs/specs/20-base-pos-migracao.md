# 20 — Base pós-migração: instruções, contrato do Java e fim da paridade

## Objetivo
A migração do Python terminou e o Java é a produção dos dois perfis, mas as instruções do Claude Code, o contrato e a
esteira ainda tratam o Python como referência. Esta spec deixa a base coerente com o plano de
`docs/reestruturacao/` sem mudar código de produção: instruções corretas, contrato da API como propriedade do Java
(com um teste que o congela), paridade fora do repo e o inventário do que ainda depende do repo Python.

## Decisões
- **D1 (dono, 2026-11-23):** o repo Java é dono de tudo; o repo Python é esquecido, "mesmo que precisemos refatorar
  coisas até no front". O que hoje ainda vem de lá (painel Angular, guias, schema, homologação da troca) muda de dono
  na **spec 20b** (`20b-java-dono-de-tudo`), porque mexe no build da imagem e no deploy. Esta spec só inventaria e
  decide o destino de cada item.
- **D2 (dono, 2026-11-23, com a recomendação da sessão):** o transcritor (faster-whisper) segue em Python: é um
  serviço isolado atrás de HTTP e o ecossistema do Whisper é Python. O job `python` da esteira fica, só com o que é
  Python de verdade neste repo (transcritor, `deploy/tests`, `scripts/tests`). Sai da esteira só o que existia por
  causa da paridade.
- **D3 (dono, 2026-11-23):** não há dado de cliente em produção; o banco pode ser reestruturado na fundação
  multi-cliente. Até lá o schema fica como está (versão 17, conferida por `ConferenciaDoSchema`) e muda só por spec.
- **D4 (dono aprovou a recomendação, 2026-11-23):** contrato sem biblioteca nova. Os dois
  `docs/contrato/openapi-python-{pessoal,atendimento}.json` (exportados do FastAPI, com os corpos descritos) passam a
  ser o contrato do Java: renomeados para `openapi-{pessoal,atendimento}.json`, com os 14 testes de contrato que já os
  leem. Um teste novo compara as rotas que o Spring realmente registra em cada perfil com as do arquivo e falha em
  qualquer diferença. Onde o arquivo herdado divergir do que o Java serve hoje, o arquivo é corrigido para o Java (é a
  produção) e cada correção é listada no PR. Corpo das respostas fica coberto pelos testes de contrato existentes e
  pela suíte; springdoc só com ADR (spec 21).
- **D5 (dono aprovou, 2026-11-23):** testes que conferem a migração em si (scripts de paridade, texto do `CLAUDE.md`,
  SHA de arquivo do Python) saem junto com o que conferiam; isso não é "alterar teste para passar". Métodos que
  protegem produção dentro das mesmas classes ficam.
- **D6 (sessão, pela recomendação):** `scripts/paridade/` é **apagado**, não arquivado: depende do backend Python, que
  não roda mais, e o histórico do git guarda tudo. Os geradores de fixture em `src/test/resources/python/` e
  `src/test/resources/passe/gerar_jiter_casos.py` também saem (precisam do repo Python); as fixtures e oráculos
  gerados ficam como dado de teste congelado.
- **D7 (sessão):** `.claude/guarda.json` deixa de proteger `schema-python.sql` (o arquivo passa a ser do Java e só muda
  por spec, junto com `ConferenciaDoSchema`); `memoria.db*` continua protegido.
- **D8 (sessão):** `integracao-openapi.json` é o contrato Central ↔ Assistente, cujo dono é a Central (spec 09 dela).
  Fica como está, com os testes de SHA, que protegem a integração e não a migração.

## Escopo
1. `CLAUDE.md` da raiz a partir de `docs/reestruturacao/proposta/CLAUDE.md`, com cada **CONFERIR** trocado pelo fato:
   schema congelado na 17, criado pelas migrações herdadas e conferido por `ConferenciaDoSchema` (D3); painel Angular
   ainda vindo de `deploy/painel-ref` até a 20b; deploy no merge da `main` ativo para os dois perfis.
2. `.claude/rules/java.md` a partir de `proposta/rules-java.md` (tratador de erros: `nucleo/TratadorDeErros`).
3. `.claude/papeis/{revisor,implementador,qa}.md` conforme `proposta/papeis.md`.
4. `docs/roteiro.md`: migração encerrada em 2026-11-23 (PESSOAL em 2026-11-22, ATENDIMENTO em 2026-11-23); próximas
   specs apontam para `docs/reestruturacao/README.md`.
5. Contrato (D4): renomear os dois arquivos, atualizar os leitores e criar o teste de rotas por perfil.
6. Paridade (D5, D6): apagar `scripts/paridade/`, os geradores e os testes que só existiam para eles; podar os métodos
   de script das classes de trava; tirar da esteira e dos comentários as menções à paridade; remover o teste
   CA18.64 de `scripts/tests` (SHA do `ci_conferir.py` igual ao do Python).
7. `docs/reestruturacao/inventario-python.md`: cada dependência do repo Python, com dono e destino (D1).
8. `.claude/guarda.json` (D7).
9. `docs/reestruturacao/progresso.md` criado; o plano (`docs/reestruturacao/`) entra no primeiro commit.
10. Decisões registradas em `docs/pendencias.md`.

## Fora do escopo
- Qualquer mudança em `src/main`, no `Dockerfile`, no `docker-compose`, nos scripts de `deploy/vps` ou no build do
  painel (é a 20b).
- Renomear classes ou fixtures com "python" no nome (specs 23+), trocar o formato de erro, adicionar biblioteca.
- Mexer no schema ou no banco de produção.
- Apagar `deploy/homologacao`, `deploy/vps/referencia/` e a volta do `trocar.sh` (20b, com o resto do corte).

## Arquivos e interfaces
- Alterados: `CLAUDE.md`, `.claude/rules/java.md`, `.claude/papeis/*.md`, `.claude/guarda.json`, `docs/roteiro.md`,
  `docs/pendencias.md`, `.github/workflows/deploy.yml` (comentários e filtros da paridade), os leitores de
  `openapi-python-*.json` (9 fontes), `canal/TravaAbsolutaTest`, `atendimento/envios/TravaAbsolutaDoEnvioTest`,
  `agentes/TravaDoCerebroTest`, `agentes/TravaDaRotinaTest`, `scripts/tests/test_ci_conferir.py`, e o que mais em
  `deploy/tests` conferir texto do workflow.
- Renomeados: `docs/contrato/openapi-python-{pessoal,atendimento}.json` → `docs/contrato/openapi-{pessoal,atendimento}.json`.
- Criados: `src/test/java/br/com/confirmia/assistente/contrato/ContratoDasRotas{Base,PessoalTest,AtendimentoTest}.java`,
  `docs/reestruturacao/inventario-python.md`, `docs/reestruturacao/progresso.md`, esta spec.
- Apagados: `scripts/paridade/**`, `src/test/resources/python/*.py`, `src/test/resources/passe/gerar_jiter_casos.py`,
  `agentes/CentralTravas11cTest`, `paridade/ParidadeDoCerebroDeterministicaTest`,
  `atendimento/{ParidadeDoAtendimentoTest,ParidadeParteATest,ParidadeParteBTest}`.
- Nenhum endpoint, DTO, tabela ou migração.

## Critérios de aceite
- **CA20.1** Dado o `CLAUDE.md`, `.claude/rules/java.md` e `.claude/papeis/`, quando lidos, então não dizem que o
  Python é produção nem referência de contrato, não exigem "contrato idêntico ao Python" nem "o Java não cria tabela",
  não descrevem Testcontainers, entities nem `ProblemDetail` como padrão atual, e cada CONFERIR da proposta virou um
  fato verificável no repo (nenhum "CONFERIR" sobra nesses arquivos).
- **CA20.2** Dado `docs/roteiro.md`, quando lido, então diz que a migração terminou (com as datas dos dois perfis) e
  aponta para `docs/reestruturacao/README.md`.
- **CA20.3** Dado cada perfil (PESSOAL e ATENDIMENTO), quando o contexto de teste sobe (`TesteBase`), então o conjunto de
  pares (método, caminho) que o Spring registra é igual ao conjunto de `paths` de `docs/contrato/openapi-<perfil>.json`;
  uma rota a mais ou a menos em qualquer dos lados reprova com a lista das diferenças.
- **CA20.4** Dado o comparador do CA20.3, quando recebe um conjunto com uma rota a mais, uma a menos ou um método
  diferente, então reprova citando a rota (prova de que o teste pega a mudança).
- **CA20.5** Dado o repo, quando procurado, então não existe `docs/contrato/openapi-python-*.json` e os testes de
  contrato existentes leem `openapi-<perfil>.json` e continuam verdes.
- **CA20.6** Dado o repo, quando procurado, então não existe `scripts/paridade/`, nenhum teste Java abre processo
  `python` nem lê `CLAUDE.md`, e nenhum gerador que dependa do repo Python sobra em `src/test/resources`.
- **CA20.7** Dado as classes de trava (`TravaAbsolutaTest`, `TravaAbsolutaDoEnvioTest`, `TravaDoCerebroTest`,
  `TravaDaRotinaTest`), quando rodam, então os métodos que protegem produção (subida recusada fora do loopback, URLs
  no loopback, varredura de JID/telefone/host real em fixture e teste) continuam lá e verdes; só os métodos sobre
  scripts de paridade saíram.
- **CA20.8** Dado `.github/workflows/deploy.yml`, quando lido, então não cita `scripts/paridade` nem diz que teste Java
  chama Python; o job `python` segue com transcritor, `deploy/tests` e `scripts/tests`; e `deploy/tests` passa.
- **CA20.9** Dado `docs/reestruturacao/inventario-python.md`, quando lido, então cada dependência do repo Python
  levantada (painel e guias via `painel-ref` e `PYTHON_REPO_KEY`, `schema-python.sql`, geradores de fixture, fixtures
  e oráculos congelados, `deploy/vps/referencia/`, `deploy/homologacao`, volta do `trocar.sh`, `ci_conferir.py`,
  `integracao-openapi.json`, transcritor) tem dono e destino (spec que resolve, ou "fica, motivo").
- **CA20.10** Dado `.claude/guarda.json`, quando lido, então protege `memoria.db*` e não protege mais
  `schema-python.sql`.
- **CA20.11** Dado a branch, quando a suíte roda, então `./mvnw -q -B test` e os testes Python de transcritor,
  `deploy/tests` e `scripts/tests` passam; nenhum arquivo de `src/main` mudou (`git diff --stat origin/main -- src/main`
  vazio).
- **CA20.12** Dado `docs/reestruturacao/progresso.md`, quando lido, então mostra a spec 20 (estado, decisões, próximo
  passo) e a fila 20b, 21, 22, 23+.

## Testes exigidos
- CA20.1, CA20.2, CA20.9, CA20.10, CA20.12 → conferência no PR (documentos): checklist do revisor contra esta spec e
  `grep -n CONFERIR` vazio nos arquivos de instrução. Não se cria teste que lê o `CLAUDE.md` (é o que a D5 tira).
- CA20.3 → integração, um por perfil (`ContratoDasRotasPessoalTest`, `ContratoDasRotasAtendimentoTest`), lendo o
  `RequestMappingHandlerMapping` do contexto e o arquivo; normaliza variáveis de caminho (`{id}`).
- CA20.4 → unitário do comparador: rota a mais, rota a menos, método trocado, variável de caminho com nome diferente
  (não é diferença).
- CA20.5 → os 14 testes de contrato existentes, só com o caminho trocado.
- CA20.6 → conferência no PR (`git ls-files scripts/paridade` vazio; `grep -rn ProcessBuilder src/test` só onde não
  abre processo).
- CA20.7 → as classes de trava podadas, verdes.
- CA20.8 → `python -I -m unittest discover -s deploy/tests` e `-s scripts/tests`.
- CA20.11 → suíte completa via `python scripts/suite.py tudo`.

## Verificação ponta a ponta
- `python scripts/suite.py tudo` verde (Maven, transcritor, scripts, deploy).
- `git diff --stat origin/main -- src/main Dockerfile docker-compose* deploy/vps` vazio.
- Esteira do PR verde (`pronto`). Como nada de produção muda, o merge não publica imagem nova (o filtro
  `ci_afeta_producao` decide); conferir no run da `main` que `publicar`/`deploy` foram pulados ou não mudaram a VPS.
