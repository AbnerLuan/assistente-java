# QA — convenções de teste de assistente-java

- Onde ficam os testes: `**/fixtures/**`, `**/test/**`, `**/tests/**`.
- Rodar só o módulo: `mvnw -q -B test -Dtest=br.com.confirmia.assistente.<modulo>.**.*Test -Dsurefire.failIfNoSpecifiedTests=false` (em `.`).
- Nome do teste com o CA/regra (`CA03_2_...`, `RN45_...`, `test_ca03_2_...`, conforme a linguagem).
- Dado sempre sintético (domínio `example.com`, CPF gerado, token falso curto); serviços externos mockados, rede bloqueada.
- Datas com relógio fixo/injetado, nunca dependendo da hora real da máquina.
- Ataques mínimos por CA: vazio, malformado, limites, duplicidade, concorrência, dependência fora do ar, unicode, autorização.
- Banco: SQLite temporário criado de `src/test/resources/banco/schema-python.sql` (gerado; nunca editar à mão); nunca o `memoria.db` real ou do repo Python.
- Integração estende `TesteDeIntegracao` (profile `test`, URLs externas no loopback); Evolution, Anthropic e Central sempre mockados no processo.
- Casos a portar: `C:\Git\pessoal\assistente-py\tests` (ler da extração `git archive 2615734`; ver CLAUDE.md); JIDs/números sintéticos (ex.: `5500000000001@s.whatsapp.net`).
