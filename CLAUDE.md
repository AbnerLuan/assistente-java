# Assistente em Java: regras do projeto

Regras comuns: `~/.claude/CLAUDE.md`. Este repo é a migração do backend do Assistente (Python/FastAPI, em
`C:\Git\Assistente`) para Java, como **monólito modular**. O backend em Python continua sendo a produção; este
repo ainda não sobe para a VPS nem tem remoto no GitHub (decisão do dono, 2026-11-15).

## Contexto

- Java 25, Spring Boot 4.1.2, Spring MVC (sem WebFlux), JDBC (`JdbcClient`, sem JPA), Maven Wrapper.
- Banco: o **mesmo SQLite** do Python (`MEMORIA_DB`), com o mesmo schema. Mudança de schema continua nascendo
  como migração numerada no repo Python enquanto ele for a produção.
- O painel Angular não muda: a API em Java devolve exatamente o que a do Python devolve (rotas, parâmetros,
  status, corpo JSON, inclusive o `{"detail": ...}` dos erros).
- O contrato de referência está em `docs/contrato/openapi-python-{atendimento,pessoal}.json`, exportado do
  FastAPI. Os testes do Python (`C:\Git\Assistente\tests`) são a lista de casos a portar.
- As specs ficam em `docs/specs/`, uma por arquivo (`NN-nome.md`, branch `spec-NN-nome`).

## Comandos

- Testes e build: `./mvnw.cmd -q -B test` (Windows) ou `./mvnw -q -B test`.
- Sem Docker: testes usam SQLite temporário e mocks no próprio processo. Nada de Testcontainers.

## Garantias (as mesmas do Assistente em Python)

1. **Isolamento por conversa** (`conversa_id`; por número, `numero_id`).
2. **O webhook nunca falha para a Evolution**: autenticado, sempre `200 {"ok": true}`.
3. **Segredos nunca expostos** (log, resposta, prompt, mensagem, banco).
4. **Só ferramentas habilitadas executam** (agente ∩ módulo ∩ perfil/número).
5. **Idempotência pelo `wa_msg_id`** em escritas externas e efeitos no WhatsApp.
6. **Separação dos perfis** (PESSOAL e ATENDIMENTO).
7. **Envio sob o lock da conversa**, com `mensagem_enviada` gravada antes de soltar.

## Segurança operacional

- Nenhum teste fala com rede ou serviço real (Evolution, Anthropic, Central, VPS). Nenhum dado real em fixture.
- Nunca apontar `MEMORIA_DB` para o banco real de produção nem para o `memoria.db` do repo Python.
- Tempo por um relógio injetável (`Clock`), nunca `Instant.now()` direto, como o `relogio.py` do Python.
