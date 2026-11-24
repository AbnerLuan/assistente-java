# QA — convenções de teste de assistente-java

- Onde ficam os testes: `**/fixtures/**`, `**/test/**`, `**/tests/**`.
- Rodar só o módulo: `mvnw -q -B test -Dtest=br.com.confirmia.assistente.<modulo>.**.*Test -Dsurefire.failIfNoSpecifiedTests=false` (em `.`).
- Nome do teste com o CA/regra (`CA03_2_...`, `RN45_...`, `test_ca03_2_...`, conforme a linguagem).
- Dado sempre sintético (domínio `example.com`, CPF gerado, token falso curto); serviços externos mockados, rede bloqueada.
- Datas com relógio fixo/injetado, nunca dependendo da hora real da máquina.
- Ataques mínimos por CA: vazio, malformado, limites, duplicidade, concorrência, dependência fora do ar, unicode, autorização.
- Banco: SQLite temporário criado de `src/test/resources/banco/schema.sql` até a fundação multi-cliente
  (depois, PostgreSQL com Testcontainers); nunca o `memoria.db` real. Sem Docker nos testes, exceto o PostgreSQL do Testcontainers
  (`base/teste/PostgresDeTeste`): schema do Flyway e migrador (F1a); senhas e dados sempre sintéticos.
- Integração estende `base/teste/TesteBase` ou `TesteDeIntegracao` (os dois com o profile `test`; URLs externas no loopback
  pelo `src/test/resources/application-test.yml` e `application.properties`); Evolution,
  Anthropic e Central sempre mockados no processo. JIDs/números sintéticos (ex.: `5500000000001@s.whatsapp.net`).
- Fixtures e oráculos gerados do Python (`src/test/resources/**/*python*`, `oraculo-*.json`) são dado de teste
  congelado: não há mais gerador; mudam só por spec.
- Golden por rota (`golden/`): `-Dgolden.gravar=true` só grava a primeira vez ou com mudança de comportamento aprovada
  na spec; em refatoração, golden diferente é defeito, nunca se regrava para passar.
- Refatoração: rode a suíte antes e depois; diferença em qualquer resposta da API é defeito.
