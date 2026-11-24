# ADR-006 — Saída da API: records com campos explícitos

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** o tipo das respostas das rotas e se a ordem das chaves do JSON é contrato.

## Contexto

Respostas são `Map<String, Object>`/`LinkedHashMap` montados "na ordem das chaves do Python", e rotas devolvem `Object`
([numeros #12](../auditoria/numeros.md), [sessao #8](../auditoria/sessao.md), [servicos #12](../auditoria/servicos.md),
[custos #5](../auditoria/custos.md), [admins #4](../auditoria/admins.md), [atendimento #6](../auditoria/atendimento.md),
[atendimento-indicadores #5](../auditoria/atendimento-indicadores.md)). Pior: há um mapper genérico
`ResultSet → LinkedHashMap` em três cópias e `SELECT *` virando JSON, de modo que **toda coluna nova do banco vira campo
da API sem ninguém decidir** ([atendimento-painel #3](../auditoria/atendimento-painel.md),
[conversas #3, #17](../auditoria/conversas.md), [atendimento-sugestoes #3](../auditoria/atendimento-sugestoes.md)); no
caso da config do atendimento, a mesma linha vai ao modelo ([atendimento-assistente #9](../auditoria/atendimento-assistente.md)).

O painel lê os campos **por nome** (`core/api.ts`). Exceções observadas: a ordem de `saude.falhas.por_codigo` nos
indicadores (`Object.entries`, [atendimento-indicadores #4](../auditoria/atendimento-indicadores.md)) e a ordem de
`Transferencias.AUTOMATICAS` ([atendimento #45](../auditoria/atendimento.md)); o CSV dos indicadores é byte a byte
([atendimento-indicadores #1](../auditoria/atendimento-indicadores.md)).

A rede atual não ajuda: o contrato da spec 20 só trava rota e método, o OpenAPI tem `"schema": {}` nas 158 respostas,
e 84 igualdades de texto cru e 112 `containsExactly` de chaves travam a ordem
([testes-e-esteira #1, #2, #11](../auditoria/testes-e-esteira.md)).

## Opções

1. **Records de saída com campos explícitos; ordem de chaves não é contrato** (salvo as exceções acima).
   - Prós: o JSON passa a ser decidido no código; coluna nova não vaza; o tipo de cada campo fica visível; o Jackson
     segue a ordem de declaração do record.
   - Contras: troca centenas de asserções de ordem nos testes.
2. **Records com `@JsonPropertyOrder` reproduzindo a ordem atual.**
   - Prós: nenhum teste de ordem quebra.
   - Contras: mantém a ordem do Python como contrato sem ninguém observar; custo em cada record.
3. **Manter os mapas.** Contras: o `SELECT *` continua vazando colunas.

## Recomendação

**Opção 1.** Fim do `SELECT *` virando JSON e do `Map<String, Object>` na resposta; os records têm os mesmos nomes de
campo (snake_case) e os mesmos valores, incluindo chaves com `null` onde o painel as recebe hoje
(`@JsonInclude(ALWAYS)` onde for o caso). **A ordem das chaves não é contrato**; onde a ordem é observada (os
`por_codigo` dos indicadores, os motivos automáticos), a ordem fica, garantida pela lista ou pelo `LinkedHashMap` de
domínio e com teste. A rede é o golden sem ordem da 22 (ADR-012).

Tirar campos que o painel não lê (ex.: `contexto_desde_id` no detalhe da conversa, `endpoint_configurado`) é mudança de
corpo e vai para "fim das imitações".

## Consequências

- **Spec 22:** golden por rota do painel comparado como JSON **sem ordem de chaves**; `assertJsonIgual` comum.
- **Specs 24-29:** cada módulo troca as asserções de ordem do seu pacote pelo golden **antes** de trocar o `Map` por
  record, na mesma spec; o golden fica verde do começo ao fim.
- Na fundação, renomear coluna não muda o JSON (o record isola).
