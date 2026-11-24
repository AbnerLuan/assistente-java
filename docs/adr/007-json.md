# ADR-007 — JSON: um `JsonMapper` do Spring

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** como o código lê e escreve JSON e o destino dos leitores que imitam o Python.

## Contexto

Só no `nucleo` há cinco leitores e três escritores de JSON e duas árvores (`JsonNode` e `Map<String,Object>`), com o
mesmo mapper configurado em dois lugares ([nucleo #24](../auditoria/nucleo.md)). Fora dele, `JsonMapper`/`ObjectMapper`
estáticos ignoram a configuração do Spring: oito em `agentes` ([agentes #20](../auditoria/agentes.md)), três no
`webhook` ([webhook #19](../auditoria/webhook.md)), vários em `numeros` ([numeros #14](../auditoria/numeros.md)), mais
`atendimento-assistente #15` e `atendimento-painel #22`.

Os leitores que imitam o Python e o que cada um protege:
- `DecodificadorJson` (posição do erro no `loc` do 422) e `JsonDoJiter` (mensagens do jiter no passe): ninguém vê
  ([nucleo #2, #3](../auditoria/nucleo.md), [sessao #2](../auditoria/sessao.md)); mudam o corpo de borda.
- `JsonDeFloatDoPython`/`ReprDeFloat` (`1e-05` nas respostas) e `JsonEmHexaMinusculo` (`\u001f`): `JSON.parse` lê igual
  ([nucleo #6, #7](../auditoria/nucleo.md)).
- `JsonDoPythonLido`/`JsonDoPython` (`json.dumps` com `", "`): dado gravado lido só pelo Java, salvo o `foi_migrada` do
  histórico ([nucleo #21, #22](../auditoria/nucleo.md), [conversas #13](../auditoria/conversas.md)); e **fios externos**
  com a empresa ([atendimento #29](../auditoria/atendimento.md)) e com a Central ([central #1](../auditoria/central.md)),
  ainda em dúvida.
- `JsonLoads` (`NaN` cru): dado gravado pelo Python ([nucleo #23](../auditoria/nucleo.md)).
- `PyValor` na Central ([central #5](../auditoria/central.md)) e `JsonPython` no webhook ([webhook #4, #5](../auditoria/webhook.md)).

## Opções

1. **Um `JsonMapper` do Spring injetado em tudo; `JsonNode`/`Map` só na borda de terceiros; imitações saem conforme
   o efeito.**
   - Prós: configuração num lugar; testes conseguem trocar; menos código próprio.
   - Contras: cada imitação precisa de prova de que ninguém observa antes de sair.
2. **Manter os leitores, só movê-los para `compat/`.** Contras: mantém 1.500+ linhas de parser próprio.
3. **Gson/outra biblioteca.** Contras: biblioteca nova sem ganho; o Spring já traz o Jackson 3.

## Recomendação

**Opção 1.** Um `JsonMapper` do Spring injetado (instâncias nomeadas só onde a configuração difere, ex.:
`FAIL_ON_TRAILING_TOKENS` na entrada); `JsonNode`/`Map` só na borda com terceiros (Anthropic, Evolution, Central,
serviço do cliente). Destino das imitações:
- **Saem nas 23+** as que não mudam nada observável (o golden sem ordem fica igual): `JsonEmHexaMinusculo`,
  `JsonDeFloatDoPython` (conferir com o golden), escrita de `*_json` lida só pelo Java, mappers estáticos.
- **Saem nas specs "fim das imitações"** as que mudam status ou corpo de borda: `DecodificadorJson`, `JsonDoJiter`,
  aceitação de `NaN` na entrada do webhook ([webhook #11](../auditoria/webhook.md)).
- **Ficam em `compat/`** até a fundação ou até a resposta do dono: leitura de dado gravado pelo Python (`NaN`,
  `foi_migrada`), corpo para a empresa e para a Central enquanto a comparação byte a byte não for descartada.

## Consequências

- **Spec 23:** `base.json` com o mapper e as instâncias nomeadas; `JsonLoads`/`JsonDoPythonLido` reduzidos ao que é
  dado gravado, em `compat/`.
- **Specs 24-29:** cada módulo injeta o mapper e tira os estáticos; `PyValor` sai na 26 junto com os records da Central
  (o corpo enviado só muda se a dúvida da idempotência for respondida como "pelo JSON").
- **Fundação:** `jsonb` encerra o `json.dumps` gravado.
