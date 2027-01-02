# Assistente (Java): regras do projeto

Regras comuns: `~/.claude/CLAUDE.md`. Convenções por linguagem: `.claude/rules/` (carregam ao tocar os arquivos).

Backend do Assistente, **monólito modular** em Java. É a produção dos dois perfis: PESSOAL (assistente do dono,
com a Central) desde 2026-11-22 e ATENDIMENTO (base do Deu Retorno) desde 2026-11-23. A migração a partir do
Python terminou em 2026-11-23; o repo Python (`C:\Git\pessoal\assistente-py`) é só histórico, nada novo nasce lá e
o que ainda vinha dele passou para este repo nas specs 20b e 20c (inventário em `docs/reestruturacao/inventario-python.md`).

**Fase atual: reestruturação pós-migração.** Plano, padrões alvo e ordem em `docs/reestruturacao/README.md`;
andamento em `docs/reestruturacao/progresso.md`. Depois dela vem a fundação multi-cliente (PostgreSQL +
`tenant_id` + RLS).

## Contexto

- Java 25, Spring Boot 4.1, Spring MVC (sem WebFlux), JDBC com `JdbcClient` (sem JPA), Maven Wrapper. Pacote
  `br.com.confirmia.assistente`, um subpacote por módulo.
- Banco: PostgreSQL, um banco por instalação (`assistente_pessoal`, `assistente_atendimento`) no Postgres da Evolution, desde a F1c. A
  aplicação conecta como o usuário **app** (`ASSISTENTE_DB_URL`, `ASSISTENTE_DB_USUARIO`, `ASSISTENTE_DB_SENHA`) e o Flyway roda na
  subida como o **dono** do schema (`ASSISTENTE_DB_DONO_USUARIO`, `ASSISTENTE_DB_DONO_SENHA`); o schema é o de
  `src/main/resources/db/migration` (V1 a V3). `ASSISTENTE_FUSO` (padrão: o fuso da JVM) é o fuso do `Clock`, da sessão do banco e da
  borda `base/banco/AdaptadorDaBorda`, que devolve data, JSON e boolean no formato de hoje (o contrato da API não mudou). Pool de uma
  conexão (uma instância). O SQLite só existe no migrador (`base/banco/migracao`, `src/test/resources/migracao/schema.sql`).
- Painel Angular: mora em `frontend/` (copiado byte a byte do Python em `2615734`, spec 20b) e os guias servidos pela
  API em `docs/guias/`. A esteira tem o job `painel` (`npm ci`, `npx ng test --watch=false`, `npx ng build`) e a imagem
  sai só com este repo: não há mais `deploy/painel-ref`, checkout do repo Python nem secret `PYTHON_REPO_KEY`. O
  painel depende do formato atual da API, inclusive `{"detail": ...}` nos erros. Testes do painel: `python
  scripts/suite.py painel`.
  O 422 de validação tem só `loc` e `msg` em cada item (sem `type`, `input`, `ctx`, `url`) e o corpo JSON é estrito: `int` só
  aceita inteiro e `bool` só `true`/`false` (FI-1).
- Transcritor (`transcritor/`): serviço Python com faster-whisper, atrás de HTTP; fica em Python.
- Contrato da API: `docs/contrato/openapi-{pessoal,atendimento}.json`. `ContratoDasRotas*Test` falha se as rotas que
  o Spring registra divergirem do arquivo; os testes de contrato de cada módulo conferem parâmetros, corpos e status.
  Rotas que só imitam o FastAPI estão marcadas com `x-compat`. `integracao-openapi.json` é o contrato com a Central
  (dono: a Central).
- Remoto público `AbnerLuan/deuretorno-app` (até 2027-01-02, `assistente-java`; a imagem no GHCR e a pasta
  da VPS mantêm o nome antigo). Merge na `main` = deploy dos dois perfis (`publicar` com prova da
  imagem, depois `deploy` na VPS); merge só de docs e testes não publica (`scripts/ci_afeta_producao.py`). A esteira
  roda nos runners do PC do dono quando a variável `RUNNER_LINUX` está definida (`deploy/runner/`).
- Deploy na VPS (`deploy/vps/`): um caminho só, `atualizar-java.sh <sha>` baixa a imagem, sobe e confere a saúde; a volta é o
  rollback para `:anterior`. Não há mais `trocar.sh`, marcador `.trocado` nem homologação da troca (spec 20c).

## Comandos

- Testes e build: `./mvnw.cmd -q -B test` (Windows) ou `./mvnw -q -B test`.
- Formatação (Spotless + Eclipse, `config/eclipse-formatter.xml`): `./mvnw spotless:apply` formata e
  `./mvnw -q -B spotless:check` confere (a esteira roda o `check` no shard 1 do `backend`). Formatação só por
  `spotless:apply`, nunca à mão nem misturada com mudança de lógica.
- Arquitetura (ArchUnit, `src/test/java/.../arquitetura/Regra*Test`): 7 regras congeladas com `FreezingArchRule`; as violações
  de hoje estão em `src/test/resources/archunit_store/` (versionado) e **só violação nova reprova**. Rodam com os testes
  (`-Dtest='br.com.confirmia.assistente.arquitetura.*Test'`). A linha de base não cresce: uma spec que mexe num módulo encolhe o
  store dele (rode os testes: o store encolhe sozinho; commite o diff). Criar entradas novas no store é proibido sem decisão
  (`archunit.properties` tem `allowStoreCreation=false`; só local, com `-Darchunit.freeze.store.default.allowStoreCreation=true`).
- Avisos (Error Prone + NullAway, modo aviso, perfil `avisos`; não entra no build padrão nem na imagem):
  `./mvnw -B compile -Pavisos | tee avisos.log` e `python scripts/ci_avisos.py avisos.log`. A base é
  `config/linha-de-base/error-prone.txt` (uma linha por aviso, sem número de linha). Aviso novo reprova na esteira (job
  `avisos`); aviso a menos pede `python scripts/ci_avisos.py avisos.log --atualizar` e o arquivo no commit.
- Só um módulo: `./mvnw.cmd -q -B test -Dtest=br.com.confirmia.assistente.<modulo>.**.*Test -Dsurefire.failIfNoSpecifiedTests=false`.
- Suíte completa: `python scripts/suite.py [backend|tudo]` (mutex com os outros projetos: suítes pesadas nunca em
  paralelo).
- Os testes de integração rodam no PostgreSQL do Testcontainers (`base/teste/PostgresDeTeste`: um container por JVM, schema do Flyway
  aplicado uma vez, esvaziado por `TRUNCATE ... RESTART IDENTITY` a cada teste; nunca DDL por teste). Precisam do Docker ligado; o resto
  (Evolution, Anthropic, Central) é mock no próprio processo.
- Plugin `abner`: guarda e verificação leve no Stop (`.claude/guarda.json`); agentes
  `abner:implementador|revisor|qa` (complementos em `.claude/papeis/`); skills `/abner:spec`, `/abner:entrega`,
  `/abner:esteira`, `/abner:pr` (pastas em `.claude/fluxo.json`).

## Como trabalhar

- Specs em `docs/specs/NN-nome.md` (formato em `docs/specs/README.md`, branch `spec-NN-nome`); decisões e
  pendências em `docs/pendencias.md`; decisões de arquitetura em `docs/adr/`. Uma spec por vez.
- Fluxo: `/abner:spec` → `/abner:entrega` (ou `/abner:esteira`) → push da branch e `/abner:pr` → `gh pr merge --merge`
  com o `pronto` verde. Push na `main` é bloqueado pelo hook.
- Spec de refatoração não muda comportamento: suíte e teste de contrato verdes do começo ao fim. Mover e
  renomear em commits separados de mudar lógica.
- Testes de integração estendem `base/teste/TesteBase` (profile `test`, banco recriado por teste) ou `TesteDeIntegracao`
  (profile `test`, sem banco recriado); `SemRedeTest` garante que toda URL externa configurável aponta para o loopback
  em `application-test.yml`.
- **Golden por rota** (spec 22c): `src/test/java/.../golden/` e `src/test/resources/golden/{pessoal,atendimento}/`. O
  cenário sintético fixo (`CenarioSintetico`) alimenta uma resposta gravada por `GET` JSON do contrato e por erro de
  escrita (422/404), comparada como JSON sem ordem de chaves (`assertJsonIgual`). Conferir: roda com a suíte (ou
  `-Dtest='br.com.confirmia.assistente.golden.*Test'`). Gravar/regravar: `-Dgolden.gravar=true` no mesmo comando; só com
  o motivo no PR. **Refatoração não muda golden**: golden diferente numa spec de refatoração é defeito. Rota nova no
  contrato reprova até ganhar caso em `gets()`/`erros()` ou exclusão com motivo em `excluidas()`.

## Garantias

1. **Contrato da API estável:** muda só por spec, com `docs/contrato/` e o painel atualizados juntos.
2. **Isolamento por conversa** (`conversa_id`; por número, `numero_id`): nenhuma query filtra só por `jid`.
3. **O webhook nunca falha para a Evolution**: autenticado, sempre `200 {"ok": true}`.
4. **Segredos nunca expostos** (`JWT_SECRET`, `WEBHOOK_SECRET`, tokens de webhook, token da Central,
   `ATENDIMENTO_LLM_AUTH_VALOR`, `ASAAS_API_KEY`, `ASAAS_WEBHOOK_TOKEN`) em log, resposta, prompt, mensagem ou banco.
5. **Só ferramentas habilitadas executam** (agente ∩ módulo ∩ perfil/número).
6. **Idempotência pelo `wa_msg_id`** em escritas externas e efeitos no WhatsApp. O evento de mensagem do webhook é gravado antes do `200` e
   marcado tratado só depois de tratado (pelo menos uma vez, `webhook_evento` e o reprocesso); a mensagem recebida do ATENDIMENTO não grava duas vezes
   (`ux_mensagem_wa_msg_id`) e o PESSOAL não repete um turno cuja resposta já saiu. O evento do Asaas é gravado antes do `200` e tratado pelo id do evento
   (`equipe.evento_asaas`, ADR-016).
7. **Separação dos perfis** (PESSOAL e ATENDIMENTO).
8. **Envio sob o lock da conversa**, com `mensagem_enviada` gravada antes de soltar.
9. **Isolamento por cliente:** RLS em toda tabela de negócio; o cliente vem do login, da instância ou da chave, nunca do pedido (ADR-014).
10. **Camada da equipe:** as tabelas da equipe ficam no schema `equipe`, fora do RLS do cliente, e nenhuma sessão de cliente as lê; a equipe só entra num cliente pelo
    acesso explícito, que fica na auditoria dele (ADR-015).

## Segurança operacional

- Nenhum teste fala com rede ou serviço real (Evolution, Anthropic, Central, VPS). Nenhum dado real em fixture.
- Nunca apontar `ASSISTENTE_DB_URL` para o banco real de produção nos testes (eles só falam com o PostgreSQL do Testcontainers).
- Tempo por um relógio injetável (`Clock`), nunca `Instant.now()` direto.

## Compactação

Ao compactar, preserve a spec em andamento, os CAs pendentes, os arquivos alterados e os comandos de teste.
