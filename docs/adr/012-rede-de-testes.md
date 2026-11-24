# ADR-012 — Rede de testes para as refatorações

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** o que a spec 22 coloca de rede antes das specs 23+ mudarem pacote, tipo e desenho.

## Contexto

- O contrato da spec 20 só trava rota e método; o OpenAPI não tem schema de resposta (158 respostas com
  `"schema": {}`) ([testes-e-esteira #1, #2](../auditoria/testes-e-esteira.md)).
- O corpo de resposta é protegido por asserções avulsas que travam a **ordem** das chaves (84 igualdades de texto cru,
  112 `containsExactly` de chaves), e a troca de `Map` por record muda a ordem sem mudança observável
  ([testes-e-esteira #11](../auditoria/testes-e-esteira.md)). Pacotes com pouca asserção de corpo completo: `admins`,
  `custos`, `central`, `servicos`, `painel` ([testes-e-esteira, Rede](../auditoria/testes-e-esteira.md)).
- Duas bases raiz com contextos diferentes (`TesteBase` sem profile, `TesteDeIntegracao` com `test`) e duas
  configurações de teste duplicadas ([testes-e-esteira #13](../auditoria/testes-e-esteira.md)); hierarquias de até 7
  níveis cruzando módulos ([#14](../auditoria/testes-e-esteira.md)); 76 `@TestPropertySource` em 39 combinações e 196
  subidas de contexto ([#25](../auditoria/testes-e-esteira.md)).
- Oito servidores falsos escritos à mão, duas `AnthropicFalsa`, o truque da porta morta seis vezes, `tokenDoWebhook`
  cinco vezes, "esperar até" seis vezes, 47 `Thread.sleep` ([#15-#20](../auditoria/testes-e-esteira.md)).
- A suíte gasta ~24 min de CPU, quase tudo esperando prazos reais de produção (60, 30, 20, 15 s)
  ([#21, #22](../auditoria/testes-e-esteira.md), [canal #21](../auditoria/canal.md)).
- Intermitências conhecidas vêm de falsa compartilhada e corrida com o lock ([#33](../auditoria/testes-e-esteira.md)).

## Opções

1. **Golden por rota do painel (JSON sem ordem) + uma base de teste + falsas e espera consolidadas, sem biblioteca
   nova; prazos de teste encurtados por configuração.**
   - Prós: a rede cobre exatamente o que as 23+ podem quebrar (o corpo); nenhuma dependência nova; tempo da suíte cai.
   - Contras: gravar e revisar os goldens dá trabalho; a base única exige ajustar os testes que dependem da ausência do
     profile `test`.
2. **O mesmo, com Awaitility e WireMock/MockWebServer.**
   - Prós: menos código próprio.
   - Contras: várias falsas simulam falha de socket (corpo cortado, protocolo inválido) que essas bibliotecas nem sempre
     cobrem; duas bibliotecas para economizar pouco código.
3. **springdoc gerando o schema de resposta** e teste contra o schema.
   - Contras: o dono decidiu "contrato sem springdoc" na spec 20 ([progresso](../reestruturacao/progresso.md)); o
     schema não pega valor errado.

## Recomendação

**Opção 1.**
- **Golden por rota do painel:** um cenário sintético fixo, a resposta de cada GET (e os erros mais comuns de cada
  escrita) gravada em `src/test/resources/golden/`, comparada como árvore JSON **sem ordem de chaves** (Jackson
  `JsonNode.equals` sobre árvores normalizadas, sem biblioteca), e um `assertJsonIgual` comum. A ordem só é conferida
  onde é observada (CSV dos indicadores, `por_codigo`).
- **Uma base de teste** (`TesteBase` com o profile `test`) e um arquivo de configuração de teste.
- **Consolidar** os servidores falsos numa base `ServidorFalsoHttp` (porta, registro, atraso, falha de socket), uma
  `AnthropicFalsa`, um `Esperar.ate(condicao, prazo)`, um helper do token do webhook.
- **Prazos de teste encurtados por configuração** (depende da ADR-010); um teste por prazo confere o valor configurado
  e só as provas de desligamento ficam em tempo real, com `@Tag("lento")`.
- Awaitility e WireMock ficam como opção, **não recomendados agora**.

## Consequências

- **Spec 22:** golden + `assertJsonIgual`, base única, utilitários de teste; mede o custo do `recriarBanco` por teste.
  Consolidar as falsas pode ser escalonado, mas o golden é pré-requisito da 23.
- **Specs 23+:** cada spec troca as asserções de ordem do seu módulo pelo golden antes de refatorar, move os testes
  para o pacote do módulo e troca herança entre módulos por composição (extensões/`@TestConfiguration`).
- **Fundação:** Testcontainers (PostgreSQL) e o fim da recriação do banco por teste.
