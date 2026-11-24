# ADR-010 — Configuração tipada por módulo

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** como o código lê configuração.

## Contexto

Há 40 `@Value(` e nenhum `@ConfigurationProperties` ([README da reestruturação](../reestruturacao/README.md)). A mesma
propriedade é lida em dois lugares (`tarefas-de-fundo`, `assistente.atendimento.provedor`,
`ATENDIMENTO_LLM_CONCORRENCIA`: [atendimento #21](../auditoria/atendimento.md)); `evolution-url`/`evolution-key` em
duas classes com o `replaceAll("/+$", "")` repetido ([numeros #16](../auditoria/numeros.md)); o perfil lido com `strip`
três vezes ([nucleo #44](../auditoria/nucleo.md)); `System.getenv()` direto ([nucleo #43](../auditoria/nucleo.md));
"Central configurada" definida de três jeitos ([central #20, #21](../auditoria/central.md)); prazos HTTP, modelos e
preços fixos no código ([canal #5](../auditoria/canal.md), [agentes #21](../auditoria/agentes.md),
[custos #3](../auditoria/custos.md)); a configuração do outro painel validada a cada pedido por classe estática
([painel #5](../auditoria/painel.md)). Ganchos de teste lidos por `Environment` dentro de beans de produção
([atendimento-assistente #7](../auditoria/atendimento-assistente.md)).

`Segredos` lê a variável de ambiente crua de propósito: o Spring resolveria `${...}` dentro do valor do segredo
([nucleo #43](../auditoria/nucleo.md), `Segredos.java:9-10`).

## Opções

1. **`@ConfigurationProperties` tipado e validado por módulo** (`assistente.atendimento`, `assistente.anthropic`,
   `assistente.central`, `assistente.evolution`, `assistente.canal`...), com os padrões de hoje.
   - Prós: um lugar por módulo; validação na subida; testes encurtam prazos por propriedade; o `strip` e a
     normalização de URL acontecem uma vez.
   - Contras: muitas classes tocadas, uma por módulo.
2. **Manter `@Value`, só proibir novos.** Contras: a duplicação e o `getenv()` ficam.

## Recomendação

**Opção 1**, record de propriedades por módulo com `@Validated`; **`Segredos` continua** como leitor da variável crua,
exceção documentada no Javadoc e na regra de Java. Os valores padrão não mudam. Se preços e modelos devem poder mudar
sem build é dúvida do dono ([custos, Dúvidas](../auditoria/custos.md)); a ADR só tira do código o que hoje é fixo,
mantendo o mesmo valor como padrão.

## Consequências

- **Spec 22:** regra ArchUnit "sem `@Value` fora de classes de configuração" com linha de base.
- **Spec 23:** propriedades de `base` (perfil, expurgo, conferência do schema, registro de logs, prazos de
  desligamento); `Perfil.ler` único.
- **Specs 24-29:** uma classe de propriedades por módulo; `application-test.yml` ganha os prazos curtos dos testes
  (ADR-012); `SemRedeTest` passa a conferir as propriedades tipadas.
