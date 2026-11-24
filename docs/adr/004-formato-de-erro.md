# ADR-004 — Formato de erro da API

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** o formato dos erros das rotas (`{"detail": ...}` ou `ProblemDetail`) e o que sai dele.

## Contexto

O painel mostra os erros por uma função só, `mensagemErro` (`frontend/src/app/shared/erro.ts:10-35`, commit `2615734`):
lê `detail` quando é texto e, quando é a lista do 422, junta `loc.slice(1)` e `msg` ("campo: msg"). **Não lê `type`,
`input`, `ctx` nem a ordem dos itens** ([nucleo #10](../auditoria/nucleo.md),
[atendimento-painel #1](../auditoria/atendimento-painel.md), [conversas #2](../auditoria/conversas.md)). Algumas telas
leem campos próprios do erro: o 502 de números lê `erro` (`evolution_licenca`...) ([numeros #2](../auditoria/numeros.md));
a tela de docs analisa o `{"detail"}` à mão ([painel, o que observa](../auditoria/painel.md)).

Hoje o `ErroDeCampo` monta `entrada` e `ctx` que nunca saem do processo ([nucleo #11](../auditoria/nucleo.md)), e o
`ErroHttp(int, String)` genérico tem status e texto mágicos em 11 módulos ([nucleo #45](../auditoria/nucleo.md)).
Existem 500 em `text/plain` herdados do Python ([nucleo #9](../auditoria/nucleo.md)).

## Opções

1. **Manter `{"detail": ...}` em tudo.**
   - Prós: o painel não muda; um tratador só.
   - Contras: formato próprio, não padrão.
2. **`ProblemDetail` (RFC 9457) em tudo.**
   - Prós: padrão do Spring.
   - Contras: muda todas as telas de erro do painel; é mudança de contrato em todas as rotas.
3. **`ProblemDetail` só em rotas novas (`/api/v1/...`)**, `{"detail"}` nas atuais.
   - Prós: começa o padrão sem quebrar o painel.
   - Contras: dois formatos convivendo; não há rota nova prevista agora.

## Recomendação

**Manter `{"detail": ...}` em tudo** (opção 1). `ProblemDetail` só se um dia houver `/api/v1` para outro cliente, com
ADR própria. O formato fica descrito em `compat/` (o tradutor do 422, ADR-005) e no `base.erro` (exceções com nome:
`naoEncontrado()`, `proibido(funcao)`, `conflito(...)` no lugar de `new ErroHttp(404, "Not Found")`).

Os campos `type`, `input` e `ctx` dos itens do 422, o `extra_forbidden` "por último" e os 500 em texto puro **só saem
numa spec "fim das imitações"**, com a lista de mudanças aprovada pelo dono, porque mudam o corpo de borda.

## Consequências

- **Spec 22:** o golden de resposta (ADR-012) inclui os erros mais comuns por rota (404, 409, 422 de um campo) para
  segurar o formato.
- **Spec 23:** `ErroHttp` ganha fábricas com nome em `base.erro`; o `TratadorDeErros` vai para `base.erro`; o código
  morto de `entrada`/`ctx` que não sai do processo pode sair (não muda o corpo).
- **Specs 24-29:** exceções de domínio por módulo traduzidas pelo tratador central; nenhum `@ExceptionHandler` local
  duplicado ([conversas #19](../auditoria/conversas.md)).
- **"Fim das imitações" (lote de validação e erros):** tirar `type`/`input`/`ctx`, trocar 500 de dado ruim por
  tratamento, traduzir as mensagens do pydantic se o dono quiser.
