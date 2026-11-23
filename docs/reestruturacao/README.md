# Reestruturação pós-migração

Criado em 2026-11-23. A migração do Python para o Java terminou (PESSOAL e ATENDIMENTO). Antes de evoluir o
produto, a base é reorganizada para crescer com padrão. Decisão do dono (2026-11-23): fazer tudo o que for
necessário agora, mesmo que leve mais tempo.

Esta pasta é o plano de trabalho. Os arquivos em `proposta/` são rascunhos: quem aplicar confere cada fato no
código antes de gravar (itens marcados **CONFERIR**).

## Por que

Medido na `main` em 2026-11-23 (332 arquivos de produção, 612 de teste):

| Sinal | Quantidade |
|---|---|
| Arquivos de produção que citam Python | 200 |
| Classes com Python no nome (`JsonDoPython`, `Pydantic`, `PythonInt`, `ArredondamentoDoPython`...) | 16 |
| `Map<String, Object>` / `JsonNode` (dicionário no lugar de tipo) | 597 / 568 |
| `record` | 155 |
| `@Transactional` / `@ConfigurationProperties` | 0 / 0 |
| `@Value(` | 40 |
| Maior arquivo (`atendimento/Agendador.java`) | 51 KB |
| Pacote `nucleo` | 70 classes num pacote só |

E as instruções do Claude Code descrevem outro projeto: `.claude/rules/java.md` é o molde da Central (camadas,
`ProblemDetail`, Testcontainers, entities) e o `CLAUDE.md` ainda trata o Python como produção, com as garantias
"contrato idêntico ao Python" e "o Java não cria nem altera tabela".

## Os três tipos de herança do Python

Todo achado da auditoria recebe um tipo. É o que decide o que fazer com ele.

1. **Borda observada.** Imitação do Python que alguém ainda vê: o painel Angular (formato do JSON, `{"detail"}`
   nos erros, arredondamentos, datas) ou o dado já gravado no banco. **Fica**, isolada num pacote de
   compatibilidade e com nome que diga o motivo. Só sai junto com a mudança de quem observa.
2. **Imitação interna.** Reproduz um comportamento do Python que ninguém observa (ordem de chaves de um mapa
   interno, mensagem de exceção que não sai do processo, conversão feita só para casar com a paridade). **Sai.**
3. **Desenho à moda Python.** Dicionários no lugar de tipos, funções estáticas de módulo, travas manuais,
   arquivos enormes, configuração lida solta. **Refatora**, uma spec por módulo.

Na dúvida entre 1 e 2, é 1 até um teste provar o contrário.

## Fases (uma spec por fase, no fluxo normal: `/abner:spec` → `/abner:entrega` → PR)

| Spec | Fase | Muda código de produção? | Saída |
|---|---|---|---|
| 20 | Base: instruções do Claude Code, documentos e novo contrato | Não | `CLAUDE.md`, `.claude/rules/`, `.claude/papeis/` corretos; `docs/roteiro.md` encerra a migração; contrato passa a ser o do Java |
| 21 | Auditoria (só leitura) | Não | `docs/auditoria/<modulo>.md`, `docs/auditoria/00-resumo.md`, ADRs propostas em `docs/adr/` |
| 22 | Padrões cobrados por ferramenta | Só build e testes | Teste de arquitetura, formatador, análise estática, tudo na esteira, com as violações atuais registradas como linha de base |
| 23+ | Refatoração por módulo | Sim, sem mudar comportamento | Uma spec por módulo, na ordem da tabela abaixo |
| depois | Fundação multi-cliente (PostgreSQL + `tenant_id` + RLS) | Sim | Inclui a reestruturação do banco (lista abaixo) |

Regra das specs 23+: **nenhuma mudança de comportamento**. A suíte e o teste de contrato da spec 20 ficam
verdes do começo ao fim; mudança de contrato é outra spec.

### Spec 20 — o que entra
- Aplicar `proposta/CLAUDE.md`, `proposta/rules-java.md` e `proposta/papeis.md`, conferindo cada fato.
- `docs/roteiro.md`: migração encerrada, com data; próximas specs apontam para este plano.
- **Novo contrato:** exportar o OpenAPI do próprio Java para `docs/contrato/` e criar um teste que falha quando
  o contrato muda sem o arquivo mudar junto. `openapi-python-*.json` vira histórico.
- **Paridade:** `scripts/paridade/` deixa de rodar na esteira (o Python não evolui mais). Os oráculos em
  `src/test/resources` continuam como dado de teste. Decidir na spec: arquivar a pasta ou apagar.
- Inventário do que ainda depende do repo Python (**CONFERIR**: `deploy/painel-ref`, `deploy/vps/referencia/`,
  `src/test/resources/banco/schema-python.sql`, o migrador, extração do commit `2615734`). Para cada item:
  quem passa a ser o dono.
- `.claude/guarda.json`: rever os caminhos protegidos à luz do inventário.

### Spec 21 — auditoria
Método, formato e pedido pronto em `auditoria.md`.

### Spec 22 — ferramentas (proposta, a confirmar nas ADRs da spec 21)
- **Arquitetura:** Spring Modulith (`ApplicationModules.of(...).verify()`) ou ArchUnit puro. Sem ciclos entre
  módulos; módulo só usa a API pública do outro; camadas dentro do módulo.
- **Formato:** Spotless, aplicado uma vez num commit só de formatação (fora de qualquer refatoração).
- **Nulos e erros comuns:** Error Prone + NullAway com JSpecify (padrão do Spring Boot 4), começando em aviso.
- Violações existentes entram como linha de base: a esteira falha só com violação **nova**. A linha de base
  encolhe a cada spec 23+.

### Specs 23+ — ordem sugerida (a auditoria pode mudar)
1. `nucleo`: fatiar o pacote (segurança e sessão, erros, JSON, tempo, configuração) e isolar a compatibilidade.
2. `webhook` e `canal`: entrada e saída do WhatsApp.
3. `numeros`.
4. `atendimento`: o maior. Quebrar `Agendador`, `ClienteDoGateway`, `ComandosDoColaborador`, `EstadoDaConversa`.
5. `agentes` e `central` (PESSOAL).
6. `conversas`, `sessao`, `painel`, `custos`, `logs` e o resto.

Repositórios e SQL ficam fora das specs 23+ (ver abaixo).

## Padrão de estrutura (ADR-001, proposta)

Mesmo desenho da Central, adaptado a JDBC sem entities, para os dois projetos terem um padrão só:

```
br.com.confirmia.assistente.<modulo>/
  api/          controllers, records de entrada e saída, validação
  application/  casos de uso; orquestra; dono da transação
  domain/       records e regras puras; sem Spring, sem JDBC, sem HTTP
  infra/        repositórios JdbcClient, clientes HTTP, agendamento
```

- A raiz do módulo expõe o que os outros módulos podem usar; o resto é interno.
- `nucleo` vira módulos pequenos de base (`shared`), sem regra de negócio.
- `compat/`: tudo do tipo 1 (borda observada), num lugar só, para sair de uma vez quando o painel mudar.
- Nomes em português, como hoje.
- Configuração em `@ConfigurationProperties` tipado por módulo, no lugar de `@Value` solto.
- Dado com forma fixa é `record`; `Map<String, Object>` e `JsonNode` só na borda (JSON de terceiros).

Em aberto para a ADR: formato de erro dos endpoints novos (`ProblemDetail` em `/api/v1` ou manter `{"detail"}`
em tudo até o painel mudar).

## Banco: fica para a fundação multi-cliente (registrado em 2026-11-23)

Não refatorar persistência nas specs 23+. Entra na spec da fundação, junto com `tenant_id` e RLS:

- SQLite → PostgreSQL; o Java passa a ser o dono do schema, com Flyway (`V{n}__descricao.sql`).
- Sai tudo o que existe por causa do SQLite ou do schema herdado: `PragmasDoSqlite`, `TextoParaBanco`,
  `ConferenciaDoSchema`, `schema-python.sql`, o migrador herdado (**CONFERIR** a lista na auditoria).
- Tipos: datas em texto ISO → `timestamptz`; JSON em texto → `jsonb`; booleanos e inteiros com tipo certo;
  chaves estrangeiras de verdade, compostas com `tenant_id`.
- Transações: `@Transactional` nos casos de uso, no lugar de travas e gravações avulsas onde couber.
- Repositórios reescritos por módulo, já na camada `infra/`.
- Testes de integração com PostgreSQL (Testcontainers), como na Central.
- Migração dos dados de produção do SQLite para o PostgreSQL, com ensaio e volta.

A auditoria (spec 21) já deve anotar, por módulo, o que cai nesta lista, com a etiqueta **BANCO**.

## Riscos

- **Refatorar sem rede.** Mitigação: contrato do Java congelado na spec 20 antes de qualquer mudança.
- **Tirar imitação que o painel usa.** Mitigação: tipo 1 na dúvida.
- **Refatoração sem fim.** Mitigação: uma spec por módulo, com escopo fechado, e a linha de base da spec 22
  como medida de progresso.
- **Duas reescritas da persistência.** Mitigação: banco só na fundação.
