# Assistente (Java): regras do projeto

Rascunho para o `CLAUDE.md` da raiz. Itens **CONFERIR** são verificados no código antes de gravar.

Regras comuns: `~/.claude/CLAUDE.md`. Convenções por linguagem: `.claude/rules/` (carregam ao tocar os arquivos).

Backend do Assistente, **monólito modular** em Java. É a produção dos dois perfis: PESSOAL (assistente do dono,
com a Central) e ATENDIMENTO (base do Deu Retorno). A migração a partir do Python terminou em 2026-11-23; o repo
Python (`C:\Git\pessoal\assistente-py`) é só histórico e nada novo nasce lá.

**Fase atual: reestruturação pós-migração.** Plano, padrões alvo e ordem em `docs/reestruturacao/README.md`.
Depois dela vem a fundação multi-cliente (PostgreSQL + `tenant_id` + RLS).

## Contexto

- Java 25, Spring Boot 4.1, Spring MVC (sem WebFlux), JDBC com `JdbcClient` (sem JPA), Maven Wrapper. Pacote
  `br.com.confirmia.assistente`, um subpacote por módulo.
- Banco: SQLite (`MEMORIA_DB`) até a fundação multi-cliente. **CONFERIR:** quem cria e altera tabela hoje
  (migrador da spec 18c) e escrever aqui em uma frase.
- Painel Angular: **CONFERIR** onde mora o código e como entra na imagem (`deploy/painel-ref`). Ele depende do
  formato atual da API, inclusive `{"detail": ...}` nos erros.
- Contrato da API: `docs/contrato/` (gerado do próprio Java; um teste falha se o contrato mudar sem o arquivo).
- Remoto privado `AbnerLuan/assistente-java`. Merge na `main` = deploy (**CONFERIR** o estado depois da spec 19).

## Comandos

- Testes e build: `./mvnw.cmd -q -B test` (Windows) ou `./mvnw -q -B test`.
- Só um módulo: `./mvnw.cmd -q -B test -Dtest=br.com.confirmia.assistente.<modulo>.**.*Test -Dsurefire.failIfNoSpecifiedTests=false`.
- Suíte completa: `python scripts/suite.py [backend|tudo]` (mutex com os outros projetos: suítes pesadas nunca em
  paralelo).
- Sem Docker nos testes: SQLite temporário e mocks no próprio processo.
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
- Testes de integração estendem `TesteDeIntegracao` (profile `test`); `SemRedeTest` garante que toda URL externa
  configurável aponta para o loopback em `application-test.yml`.

## Garantias

1. **Contrato da API estável:** muda só por spec, com `docs/contrato/` e o painel atualizados juntos.
2. **Isolamento por conversa** (`conversa_id`; por número, `numero_id`): nenhuma query filtra só por `jid`.
3. **O webhook nunca falha para a Evolution**: autenticado, sempre `200 {"ok": true}`.
4. **Segredos nunca expostos** (`JWT_SECRET`, `WEBHOOK_SECRET`, tokens de webhook, token da Central,
   `ATENDIMENTO_LLM_AUTH_VALOR`) em log, resposta, prompt, mensagem ou banco.
5. **Só ferramentas habilitadas executam** (agente ∩ módulo ∩ perfil/número).
6. **Idempotência pelo `wa_msg_id`** em escritas externas e efeitos no WhatsApp.
7. **Separação dos perfis** (PESSOAL e ATENDIMENTO).
8. **Envio sob o lock da conversa**, com `mensagem_enviada` gravada antes de soltar.

## Segurança operacional

- Nenhum teste fala com rede ou serviço real (Evolution, Anthropic, Central, VPS). Nenhum dado real em fixture.
- Nunca apontar `MEMORIA_DB` para o banco real de produção (o hook bloqueia `memoria.db*` neste repo).
- Tempo por um relógio injetável (`Clock`), nunca `Instant.now()` direto.

## Compactação

Ao compactar, preserve a spec em andamento, os CAs pendentes, os arquivos alterados e os comandos de teste.
