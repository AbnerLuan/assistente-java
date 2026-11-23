# QA — convenções de teste de assistente-java

- Onde ficam os testes: `**/fixtures/**`, `**/test/**`, `**/tests/**`.
- Rodar só o módulo: `mvnw -q -B test -Dtest=br.com.confirmia.assistente.<modulo>.**.*Test -Dsurefire.failIfNoSpecifiedTests=false` (em `.`).
- Nome do teste com o CA/regra (`CA03_2_...`, `RN45_...`, `test_ca03_2_...`, conforme a linguagem).
- Dado sempre sintético (domínio `example.com`, CPF gerado, token falso curto); serviços externos mockados, rede bloqueada.
- Datas com relógio fixo/injetado, nunca dependendo da hora real da máquina.
- Ataques mínimos por CA: vazio, malformado, limites, duplicidade, concorrência, dependência fora do ar, unicode, autorização.
- Banco: SQLite temporário criado de `src/test/resources/banco/schema-python.sql` até a fundação multi-cliente
  (depois, PostgreSQL com Testcontainers); nunca o `memoria.db` real.
- Integração estende `TesteDeIntegracao` (profile `test`) ou `nucleo/TesteBase` (sem profile; URLs externas no loopback
  pelo `src/test/resources/application.properties`); Evolution,
  Anthropic e Central sempre mockados no processo. JIDs/números sintéticos (ex.: `5500000000001@s.whatsapp.net`).
- Fixtures e oráculos gerados do Python (`src/test/resources/**/*python*`, `oraculo-*.json`) são dado de teste
  congelado: não há mais gerador; mudam só por spec.
- Refatoração: rode a suíte antes e depois; diferença em qualquer resposta da API é defeito.
