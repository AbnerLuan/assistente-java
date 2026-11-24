---
paths:
  - "**/*.java"
---

# Convenções do backend (Java)

Só o que vale hoje; o que mudar por ADR (`docs/adr/`) entra aqui na mesma spec.

- Formatação só por `./mvnw spotless:apply` (Eclipse JDT, `config/eclipse-formatter.xml`; tab, quebra em 160 colunas);
  `./mvnw -q -B spotless:check` na esteira. Nunca formate à mão nem junto com mudança de lógica.
- Java 25, Spring Boot 4, Spring MVC, JDBC com `JdbcClient`. Sem JPA, sem WebFlux, sem Lombok.
- Pacote raiz `br.com.confirmia.assistente`, um pacote por módulo. Estrutura interna: a do módulo em que você
  está mexendo, até a spec de refatoração dele chegar (padrão alvo em `docs/reestruturacao/README.md`).
- Código novo não nasce com `Python` no nome nem imitando o Python. Compatibilidade com o painel ou com dado
  antigo fica no pacote de compatibilidade, com o motivo no comentário.
- Dado com forma fixa é `record`. `Map<String, Object>` e `JsonNode` só na borda (JSON de terceiros).
- Dinheiro em `BigDecimal`, nunca `double`/`float`.
- Erros da API: o formato atual (`{"detail": ...}`) pelo tratador central `nucleo/TratadorDeErros`. Não crie outro
  formato sem ADR.
- Rota nova ou removida muda `docs/contrato/openapi-<perfil>.json` junto (`ContratoDasRotas*Test` cobra).
- Tempo por `Clock` injetado, nunca `Instant.now()` direto.
- Configuração: nada de `@Value` novo espalhado; agrupe por módulo.
- Toda query filtra por `conversa_id` ou `numero_id`; nunca só por `jid`.
- Segredo nunca em log, resposta, prompt, mensagem ou banco.
- Chamada externa sempre com timeout e erro tratado.
- Teste de integração estende `nucleo/TesteBase` (profile `test`) ou `TesteDeIntegracao` (profile `test`): banco
  temporário, sem rede, sem Docker. URL externa nova precisa de
  entrada em `application-test.yml` apontando para o loopback (`SemRedeTest` cobra).
- Resposta de rota do painel: `golden/` (`assertJsonIgual`, sem ordem de chaves); gravar com `-Dgolden.gravar=true`
  só com o motivo no PR. Não crie asserção nova que trave a ordem das chaves de um JSON.
- Nome de teste cita o critério: `CA20_3_...` (ou `ca20_3_...`, como o módulo já usa).
- Em spec de refatoração: nenhuma mudança de comportamento; não altere teste para fazer passar.
