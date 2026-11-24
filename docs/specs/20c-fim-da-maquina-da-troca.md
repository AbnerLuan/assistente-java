# 20c — Fim da máquina da troca Python → Java

## Objetivo
Os dois perfis rodam no Java e o repo Python foi esquecido (decisão do dono, 2026-11-23), mas o repo ainda carrega o
que só servia para trocar o Python pelo Java: o `trocar.sh` (ida e volta para a pilha Python), o modo "antes da
troca" do deploy, as cópias da infra do Python, a homologação da troca numa VPS falsa e o nome `schema-python.sql`.
Esta spec remove essa máquina, deixa o deploy com um caminho só (o do Java) e fecha os resíduos apontados pela
auditoria (21) e pelo revisor da 20b.

## Decisões
- **D1 (dono, 2026-11-23):** repo Java dono de tudo; o Python é esquecido, "mesmo que signifique dar um passo atrás".
- **D2 (sessão):** sai o `deploy/vps/trocar.sh` inteiro e o `deploy/tests/test_trocar.py`. A troca foi feita
  (PESSOAL em 2026-11-22, ATENDIMENTO em 2026-11-23) e a volta religaria uma pilha Python que não roda mais na VPS. O
  rollback que fica é o do `atualizar-java.sh` (imagem `:anterior`).
- **D3 (sessão):** o deploy deixa de ter o modo "antes da troca". `atualizar-java.sh` sempre sobe e confere o Java (o
  ramo `ESTADO=preparado` e o aviso do `compose config` saem; `compose config` inválido é sempre recusa). O
  marcador `.trocado` e a função `trocado()` saem do código; o `atendimento.sh ligar` deixa de exigi-lo. O arquivo
  `.trocado` que existe na VPS fica lá, sem efeito (apagar é operação, não código).
- **D4 (sessão):** sai `deploy/vps/referencia/` (cópias da infra do Python) e os testes de igualdade com ela em
  `test_caddy.py` e `test_compose.py`; os testes do Caddyfile e do compose do Java ficam.
- **D5 (sessão):** sai `deploy/homologacao/` inteiro e os testes `test_homologacao.py` e `test_homologacao19b.py`
  (e `golden19/`, `falsos18d.py`, `falsos19.py` se só eles os usam): a homologação ensaiava a troca Python → Java
  (specs 18e e 19b) e constrói o Python da extração `2615734`. A rede do deploy que fica é a prova da imagem no
  `publicar` e o rollback do `atualizar-java.sh`. Uma homologação só do Java, se fizer falta, é spec nova.
- **D6 (sessão):** `src/test/resources/banco/schema-python.sql` vira `src/test/resources/banco/schema.sql` (mesmo
  conteúdo; o cabeçalho deixa de mandar regenerar do repo Python e diz que é o schema 17 congelado até a fundação).
  Renomear em commit separado de qualquer outra mudança.
- **D7 (revisor da 20b):** o padrão local `assistente.docs.dir=${DOCS_DIR:docs}` passa a `${DOCS_DIR:docs/guias}`
  (os guias foram para `docs/guias/` na 20b; produção usa `DOCS_DIR=/app/docs` e não muda).
- **D8 (auditoria, testes-e-esteira #27):** mudanças só em `docs/specs/**`, `docs/auditoria/**`, `docs/adr/**` e
  `docs/reestruturacao/**` deixam de disparar o Maven e o job `python` (somam-se às exclusões que já existem);
  `docs/contrato/**` e `docs/guias/**` continuam disparando o que disparam hoje.

## Escopo
1. Apagar `deploy/vps/trocar.sh`, `deploy/vps/referencia/`, `deploy/homologacao/` e os testes que só existem para eles.
2. `deploy/vps/atualizar-java.sh`, `comum.sh`, `atendimento.sh`, `README.md` (runbook): sem `.trocado`, sem modo
   "antes da troca", sem menção à pilha Python (`/opt/assistente`), com o rollback da imagem como volta.
3. `deploy/tests` ajustados (o comportamento novo do `atualizar-java.sh` e do `atendimento.sh` testado).
4. Rename do schema (D6) e de todos os leitores (`TesteBase`, `PaineisDeTeste`, `DrenagemDoWebhookTest`,
   `BancoDeTesteTest`, `ConferenciaDoSchemaTest`, comentário do `ConferenciaDoSchema`, prova do `publicar` no
   `deploy.yml`, testes do workflow, `.claude/papeis/*`).
5. `src/main/resources/application.properties` (D7).
6. Filtros da esteira (D8), `scripts/ci_afeta_producao.py` (tirar `deploy/homologacao/`) e os testes deles.
7. `CLAUDE.md`, `docs/reestruturacao/inventario-python.md` (itens resolvidos) e `progresso.md`.

## Fora do escopo
- Mexer na VPS (apagar `/opt/assistente`, o `.trocado` ou o volume do Python): operação do dono.
- Mudar o schema, a conferência da versão 17 ou qualquer código de produção além da D7.
- Refatorar os scripts de deploy além de tirar o modo da troca.

## Arquivos e interfaces
- Apagados: `deploy/vps/trocar.sh`, `deploy/vps/referencia/**`, `deploy/homologacao/**`, `deploy/tests/test_trocar.py`,
  `deploy/tests/test_homologacao*.py` e os auxiliares que ficarem sem uso.
- Renomeado: `src/test/resources/banco/schema-python.sql` → `schema.sql`.
- Alterados: `deploy/vps/{atualizar-java,comum,atendimento}.sh`, `deploy/vps/README.md`, `deploy/tests/*` afetados,
  `.github/workflows/deploy.yml`, `scripts/ci_afeta_producao.py`, `scripts/tests`, os testes Java citados,
  `src/main/resources/application.properties`, `src/main/java/.../nucleo/ConferenciaDoSchema.java` (só comentário),
  `CLAUDE.md`, `.claude/papeis/*`, docs da reestruturação.
- Nenhum endpoint, DTO ou tabela.

## Critérios de aceite
- **CA20c.1** Dado o repo, quando procurado, então não existem `trocar.sh`, `deploy/vps/referencia/`,
  `deploy/homologacao/`, `.trocado` nem `trocado()` em código ou teste, e nenhum script de `deploy/vps` cita
  `/opt/assistente` (a pilha Python).
- **CA20c.2** Dado o `atualizar-java.sh <sha>` com a imagem do `<sha>` válida, quando roda (com ou sem o arquivo
  `.trocado` na pasta), então sobe o Java, confere a saúde e termina `ESTADO=trocado`; com a saúde reprovada, volta
  para `:anterior` como hoje.
- **CA20c.3** Dado o `atualizar-java.sh` com o `docker compose config` inválido, quando roda, então recusa sem
  mexer nas imagens (não existe mais o aviso de "antes da troca").
- **CA20c.4** Dado o `atendimento.sh ligar` sem o arquivo `.trocado`, quando as outras pré-condições estão ok, então
  não recusa por causa da troca.
- **CA20c.5** Dado o repo, quando procurado, então não existe `schema-python.sql` e todos os testes que recriam o banco
  leem `banco/schema.sql`; a prova da imagem no `publicar` também.
- **CA20c.6** Dado o `application.properties`, quando lido, então o padrão do `assistente.docs.dir` é `docs/guias`.
- **CA20c.7** Dado um PR que muda só `docs/specs/**`, `docs/auditoria/**`, `docs/adr/**` ou `docs/reestruturacao/**`,
  quando os filtros rodam, então nem o `backend` nem o `python` disparam; `docs/contrato/**` continua disparando o
  `backend`.
- **CA20c.8** Dado a suíte, quando roda (`scripts/suite.py tudo` e `deploy/tests`), então passa.

## Testes exigidos
- CA20c.1 → conferência no PR (`git ls-files` e `grep`).
- CA20c.2 a CA20c.4 → `deploy/tests/test_atualizar_java.py` e `test_atendimento.py` (com os falsos de docker/git que
  já existem), incluindo o caso "com `.trocado` antigo na pasta".
- CA20c.5 → os testes Java citados e `test_workflow.py`.
- CA20c.6 → teste de configuração (ou conferência no PR se não houver teste do padrão).
- CA20c.7 → `deploy/tests/test_esteira_rapida.py`.
- CA20c.8 → `python scripts/suite.py tudo`.

## Verificação ponta a ponta
- Suíte completa verde; esteira do PR verde.
- Depois do merge (= deploy): o run da `main` com `deploy` verde e `ESTADO=trocado` no log do passo; `/abner:pos-deploy`
  (PESSOAL, painel e os dois domínios do atendimento).
