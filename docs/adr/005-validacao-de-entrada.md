# ADR-005 — Validação de entrada

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** como as rotas leem e validam corpo, query e caminho.

## Contexto

A validação é manual, campo a campo, pelo utilitário estático `nucleo/Pydantic` (365 linhas, 18 métodos, importado por
25 classes de 9 módulos), que reproduz o pydantic v2: ordem do modelo, `loc`, `msg` em inglês, `type`, `input`, `ctx`,
`extra_forbidden` e a coerção "lax" (`"yes"` vira `true`, `" +5 "` vira 5) ([nucleo #12](../auditoria/nucleo.md)).
O mesmo padrão está em todos os controllers: [numeros #1](../auditoria/numeros.md), [agentes #1](../auditoria/agentes.md),
[conversas #2](../auditoria/conversas.md), [sessao #4](../auditoria/sessao.md), [servicos #3](../auditoria/servicos.md),
[admins #3](../auditoria/admins.md), [auditoria #2](../auditoria/auditoria.md), [logs #2](../auditoria/logs.md) e os
subpacotes do atendimento ([atendimento-painel #1](../auditoria/atendimento-painel.md), agrupado). Ids do caminho
chegam como `String` e passam por `Pydantic.inteiroDoCaminho` (7 cópias de `idDoCaminho`:
[conversas #18](../auditoria/conversas.md)). O corpo é lido **antes** do token só para imitar a ordem do FastAPI
([nucleo #5](../auditoria/nucleo.md)).

`spring-boot-starter-validation` **já está no `pom.xml:47`** e não é usado em `src/main`
([numeros #1](../auditoria/numeros.md), [sessao #4](../auditoria/sessao.md)); o `agentes.md` #1 o trata como
dependência nova, o que não confere.

Quem observa: o painel, só `loc` (sem o primeiro item) e `msg` ([ADR-004](004-formato-de-erro.md)).

## Opções

1. **Records de entrada + Bean Validation + um tradutor único do 422 em `compat/`** que produz exatamente o corpo
   atual.
   - Prós: validação declarada no record; um ponto só para o formato; `Pydantic.*` some módulo a módulo; ids viram
     `@PathVariable long` com o mesmo 422 pelo tratador.
   - Contras: o tradutor precisa reproduzir os textos do pydantic por tipo de restrição e ordenar os erros pela ordem
     de declaração dos campos (o Bean Validation não garante ordem); a coerção lax não existe no Jackson.
2. **Manter o `Pydantic` manual**, só movido para `compat/`.
   - Prós: nenhum risco de corpo.
   - Contras: mantém o maior desenho à moda Python do projeto; cada rota nova repete o padrão.
3. **Validação própria em `domain/`** (métodos `validar()` nos records), sem Bean Validation.
   - Prós: sem anotação, regra explícita.
   - Contras: reinventa o que o starter já dá; continua precisando do tradutor.

## Recomendação

**Opção 1.** Records de entrada com Bean Validation, um tradutor único `compat/ErroDeValidacaoNoFormatoHerdado`
(nome a definir) que gera `{"detail": [{"type", "loc", "msg", "input", "ctx"?}]}` como hoje, e o `Pydantic.*` sai módulo
a módulo. O que muda comportamento de borda (coerção lax, ordem "corpo antes do token", `extra_forbidden` por último,
`type`/`input`/`ctx`) sai **só** no lote "fim das imitações" de validação e erros.

## Consequências

- **Spec 22:** o golden (ADR-012) grava, por rota de escrita, um 422 de cada tipo de restrição usado, para o
  tradutor ter alvo.
- **Spec 23:** cria o tradutor em `compat/` e o resolvedor de id do caminho; `Pydantic` vai para `compat/` intacto.
- **Ordem:** o lote "fim das imitações" de validação deve vir **logo depois da 23**: sem ele, cada spec 24-29 teria
  de reproduzir a coerção lax em Bean Validation (mudar isso nas 24+ é mudança de comportamento). Com ele aprovado, as
  24-29 trocam `Pydantic.*` por records direto.
- **Specs 24-29:** cada módulo troca a sua validação; o `Pydantic` some quando o último módulo sair.
