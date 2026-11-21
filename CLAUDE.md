# Assistente em Java: regras do projeto

Regras comuns: `~/.claude/CLAUDE.md`. Convenções por linguagem: `.claude/rules/` (carregam ao tocar os arquivos).

Este repo é a migração do backend do Assistente (Python/FastAPI, em `C:\Git\pessoal\assistente-py`) para Java, como
**monólito modular**. O backend em Python continua sendo a produção até a troca do PESSOAL (specs 18a-18c). Remoto
privado `AbnerLuan/assistente-java` desde 2026-11-21 (decisão do dono), com a esteira do Python em
`.github/workflows/deploy.yml`. Só o PESSOAL troca agora; o ATENDIMENTO segue no Python até as specs 13a-17.
Imagem no GHCR privado (job `publicar`, com prova antes); merge na `main` = deploy, mas antes da troca (sem o
marcador `.trocado` na VPS) o deploy só baixa as imagens (spec 18c).

## Contexto

- Java 25, Spring Boot 4.1.2, Spring MVC (sem WebFlux), JDBC (`JdbcClient`, sem JPA), Maven Wrapper; pacote
  `br.com.confirmia.assistente`, um subpacote por módulo (`nucleo/`, `logs/`, ...).
- Banco: o **mesmo SQLite** do Python (`MEMORIA_DB`), com o mesmo schema. Mudança de schema continua nascendo
  como migração numerada no repo Python enquanto ele for a produção.
- O painel Angular não muda: a API em Java devolve exatamente o que a do Python devolve (rotas, parâmetros,
  status, corpo JSON, inclusive o `{"detail": ...}` dos erros).
- O contrato de referência está em `docs/contrato/openapi-python-{atendimento,pessoal}.json`, exportado do
  FastAPI. Os testes do Python (`C:\Git\pessoal\assistente-py\tests`) são a lista de casos a portar.
- Paridade: `scripts/paridade/` sobe o Python e o Java no mesmo SQLite sintético e compara as respostas.
- Os scripts da Central não leem o working tree do repo Python (`C:\Git\pessoal\assistente-py` pode estar numa branch antiga): leem
  uma extração do commit `2615734` da `main` dele, feita fora dos dois repos
  (`git -C C:\Git\pessoal\assistente-py -c core.autocrlf=false -c core.eol=lf archive 2615734 | tar -x -C C:\Temp\par11c\python`),
  por `--raiz-python` ou `ASSISTENTE_PY_RAIZ`, e recusam rodar sem ela ou com o SHA-256 do `central.py`/OpenAPI diferente.

## Comandos

- Testes e build: `./mvnw.cmd -q -B test` (Windows) ou `./mvnw -q -B test`.
- Só um módulo: `./mvnw.cmd -q -B test -Dtest=br.com.confirmia.assistente.<modulo>.**.*Test -Dsurefire.failIfNoSpecifiedTests=false`.
- Suíte completa: `python scripts/suite.py [backend|tudo]` (mutex com os outros projetos: suítes pesadas nunca em
  paralelo).
- Sem Docker: testes usam SQLite temporário e mocks no próprio processo. Nada de Testcontainers.
- Plugin `abner`: guarda e verificação leve no Stop (`.claude/guarda.json`); agentes
  `abner:implementador|revisor|qa` (complementos em `.claude/papeis/`); skills `/abner:spec`, `/abner:entrega`,
  `/abner:esteira`, `/abner:pr` (pastas em `.claude/fluxo.json`).

## Como trabalhar

- Specs em `docs/specs/NN-nome.md` (formato em `docs/specs/README.md`, branch `spec-NN-nome`); decisões e
  pendências em `docs/pendencias.md`. Uma spec por vez.
- Fluxo: `/abner:spec` → `/abner:entrega` (ou `/abner:esteira`) → push da branch e `/abner:pr` → `gh pr merge --merge`
  com o `pronto` verde. Push na `main` é bloqueado pelo hook. Merge na `main` só deploya depois da 18c (e mesmo
  assim sem assumir o PESSOAL até a troca, que só o dono executa ou autoriza na hora).
- Testes de integração estendem `TesteDeIntegracao` (profile `test`); `SemRedeTest` garante que toda URL externa
  configurável aponta para o loopback em `application-test.yml`.

## Garantias (as mesmas do Assistente em Python)

1. **Contrato idêntico ao Python** (rotas, parâmetros, limites, status, corpo).
2. **Mesmo SQLite e mesmo schema**: o Java não cria nem altera tabela.
3. **Isolamento por conversa** (`conversa_id`; por número, `numero_id`): nenhuma query filtra só por `jid`.
4. **O webhook nunca falha para a Evolution**: autenticado, sempre `200 {"ok": true}`.
5. **Segredos nunca expostos** (`JWT_SECRET`, `WEBHOOK_SECRET`, tokens de webhook, token da Central,
   `ATENDIMENTO_LLM_AUTH_VALOR`) em log, resposta, prompt, mensagem ou banco.
6. **Só ferramentas habilitadas executam** (agente ∩ módulo ∩ perfil/número).
7. **Idempotência pelo `wa_msg_id`** em escritas externas e efeitos no WhatsApp.
8. **Separação dos perfis** (PESSOAL e ATENDIMENTO).
9. **Envio sob o lock da conversa**, com `mensagem_enviada` gravada antes de soltar.

## Segurança operacional

- Nenhum teste fala com rede ou serviço real (Evolution, Anthropic, Central, VPS). Nenhum dado real em fixture.
- Nunca apontar `MEMORIA_DB` para o banco real de produção nem para o `memoria.db` do repo Python (o hook bloqueia
  `memoria.db*` neste repo).
- `src/test/resources/banco/schema-python.sql` é gerado pelas migrações do Python: o hook bloqueia a edição à mão.
- Tempo por um relógio injetável (`Clock`), nunca `Instant.now()` direto, como o `relogio.py` do Python.

## Compactação

Ao compactar, preserve a spec em andamento, os CAs pendentes, os arquivos alterados e os comandos de teste.
