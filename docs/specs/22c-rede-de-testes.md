# 22c — Rede de testes para as refatorações: golden por rota e base de teste única

## Objetivo
As specs 23+ refatoram sem mudar comportamento, mas a rede de hoje é fina no corpo das respostas: o contrato herdado
não descreve o schema das respostas (`"schema": {}`) e cerca de 196 asserções travam a ordem das chaves, que o painel
não observa (auditoria, `testes-e-esteira.md` #2 e #11). Esta spec cria o golden de resposta por rota, comparado como
JSON sem ordem de chaves, e unifica as duas bases de teste, para as 23+ terem rede no corpo.

## Decisões
- **D1 (dono, 2026-11-23, ADR-012 aceita):** golden por rota do painel num cenário sintético fixo, gravado em
  `src/test/resources/golden/`, comparado como árvore JSON sem ordem de chaves (Jackson, sem biblioteca nova), com um
  `assertJsonIgual` comum; a ordem só é conferida onde é observada (CSV dos indicadores, `por_codigo`). Uma base de
  teste só (`TesteBase` com o profile `test`) e um arquivo de configuração de teste.
- **D2 (sessão):** o golden cobre todo `GET` de `docs/contrato/openapi-{pessoal,atendimento}.json` que devolve JSON,
  nos dois perfis, mais um caso de erro por rota de escrita (o 422 de corpo inválido e o 404 de id inexistente, onde
  existirem). Rotas que devolvem HTML, arquivo do painel ou CSV ficam fora do golden JSON (o CSV ganha golden de texto
  exato, porque a ordem é observada).
- **D3 (sessão):** o golden é gravado uma vez a partir do comportamento de hoje (`-Dgolden.gravar=true`) e conferido
  em toda execução; um golden novo ou mudado só entra com o motivo no PR. Campos que variam por execução (ids
  gerados, datas do relógio real, tokens) são normalizados por uma lista explícita e pequena; o relógio de teste é
  fixo, então a lista deve ser quase vazia.
- **D4 (sessão):** a base única é feita trazendo o `@ActiveProfiles("test")` para o `TesteBase` e juntando
  `src/test/resources/application.properties` ao `application-test.yml`. Se isso mudar o resultado de algum teste
  existente, a unificação para, o motivo vai para o PR e o dono decide; nenhum teste é alterado para passar.
- **D7 (sessão, na implementação, 2026-11-23):** a base única entrou pela metade: `TesteBase` passou a ativar o profile
  `test` (com isso as duas bases sobem a mesma configuração), mas `src/test/resources/application.properties` fica,
  porque `TravaDoCerebroTest` e `LembretesTarefasDeFundoDesligadasTest` o leem direto e removê-lo mudaria o resultado
  deles. Juntar os arquivos e unir `TesteDeIntegracao` ao `TesteBase` vai para a spec 23+ do módulo desses testes
  (`agentes`). O CA22c.7 vale como "todo teste de integração sobe com o profile `test`".
- **D5 (sessão):** consolidar servidores falsos, `Esperar.ate` e prazos de teste por configuração (resto da ADR-012)
  fica para as specs 23+, módulo a módulo.

## Escopo
1. `src/test/java/br/com/confirmia/assistente/golden/`: cenário sintético (semeado por SQL, dados sintéticos), o
   comparador `assertJsonIgual` (sem ordem) com teste próprio, e um teste por perfil que percorre as rotas do D2.
2. `src/test/resources/golden/{pessoal,atendimento}/*.json` (e o CSV dos indicadores).
3. Base única (D4).
4. `CLAUDE.md`, `.claude/rules/java.md` e `.claude/papeis/qa.md`: como gravar e conferir o golden; "refatoração não
   muda golden".
5. `docs/reestruturacao/progresso.md`.

## Fora do escopo
- `src/main`. Trocar as asserções de ordem existentes pelo golden (é das 23+, por módulo).
- Falsas, esperas e prazos (D5); Testcontainers (fundação).

## Arquivos e interfaces
- Criados: `src/test/java/.../golden/*`, `src/test/resources/golden/**`, esta spec.
- Alterados: `src/test/java/.../nucleo/TesteBase.java`, `src/test/resources/application-test.yml`,
  `src/test/resources/application.properties` (removido ou reduzido), docs.

## Critérios de aceite
- **CA22c.1** Dado o comparador, quando recebe dois JSON iguais com chaves em ordem diferente, então passa; com um valor,
  uma chave ou um elemento de lista diferente, então reprova citando o caminho (ex.: `$.itens[2].status`).
- **CA22c.2** Dado o perfil PESSOAL e o cenário fixo, quando cada `GET` JSON do contrato do perfil é chamado com o token
  do dono, então o corpo e o status são iguais ao golden gravado.
- **CA22c.3** Dado o perfil ATENDIMENTO, o mesmo do CA22c.2 para as rotas do contrato do ATENDIMENTO.
- **CA22c.4** Dado as rotas de escrita, quando recebem corpo inválido ou id inexistente, então o status e o corpo do
  erro são iguais ao golden.
- **CA22c.5** Dado o CSV dos indicadores, quando baixado no cenário fixo, então é igual ao golden byte a byte.
- **CA22c.6** Dado uma rota do contrato sem golden (rota nova), quando o teste roda, então reprova pedindo o golden
  (a lista de rotas vem do arquivo do contrato, não de uma lista à mão).
- **CA22c.7** Dado a base única, quando a suíte roda, então todos os testes passam como antes e todo teste de integração sobe com o
  profile `test` (a união das classes base e dos arquivos é da 23+, D7).

## Testes exigidos
- CA22c.1 → unitário do comparador.
- CA22c.2 a CA22c.6 → integração em `golden/` (um por perfil), com o cenário semeado.
- CA22c.7 → suíte completa (`scripts/suite.py backend`).

## Verificação ponta a ponta
- Esteira verde; o PR mostra quantas rotas têm golden por perfil e a lista de normalizações (D3). Merge não muda
  produção (só testes).
