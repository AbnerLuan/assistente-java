# ADR-002 — Verificação de arquitetura: ArchUnit ou Spring Modulith

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** qual ferramenta cobra na esteira o desenho da ADR-001.

## Contexto

Há 8 ciclos diretos entre módulos (`webhook`↔`canal`, `webhook`↔`numeros`, `webhook`↔`agentes`, `numeros`↔`atendimento`,
`nucleo`↔`webhook`/`logs`/`central`/`numeros`), contados pelos imports e descritos em
[nucleo #50](../auditoria/nucleo.md), [webhook, Dependências](../auditoria/webhook.md),
[numeros #27](../auditoria/numeros.md), [agentes #15](../auditoria/agentes.md) e
[central #31](../auditoria/central.md). Módulos alcançam subpacotes internos de outros
([numeros #26](../auditoria/numeros.md), [conversas #20](../auditoria/conversas.md)). A spec 22 exige que as
violações atuais virem linha de base e que a esteira falhe só com violação nova
([README da reestruturação](../reestruturacao/README.md)). As specs 23+ vão mudar pacote de quase toda classe, então a
regra precisa ser fina (camada dentro do módulo, não só módulo contra módulo). Os testes também cruzam módulos
(base de teste de um módulo herdando a de outro: [testes-e-esteira #14](../auditoria/testes-e-esteira.md)).

## Opções

1. **ArchUnit** (`archunit-junit5`).
   - Prós: regras de pacote e de camada escritas como teste JUnit; `FreezingArchRule` grava as violações atuais e só
     falha com violação nova (é a linha de base que a 22 pede); dependência só de teste; dá para proibir também base
     de teste de outro módulo. (Regra sobre o texto do SQL, como `WHERE jid = ?` sozinho, não é dele: fica com teste
     próprio.)
   - Contras: as regras de "API pública do módulo" são escritas à mão; biblioteca nova (só em teste).
2. **Spring Modulith** (`ApplicationModules.of(...).verify()`).
   - Prós: entende módulo = subpacote da raiz e API pública = pacote raiz sem configuração; gera documentação dos
     módulos; tem eventos persistentes e testes por módulo.
   - Contras: dependência em tempo de execução para os recursos além do `verify`; sem linha de base nativa (o
     `verify` falha com qualquer ciclo hoje, e há 8); regras de camada (`domain/` sem Spring) não são dele; os módulos
     `base.*` precisariam de configuração de "módulo compartilhado".
3. **Os dois:** Modulith para módulos, ArchUnit para camadas.
   - Prós: o melhor de cada.
   - Contras: duas ferramentas para a mesma pergunta; a linha de base continua sendo só do ArchUnit.

## Recomendação

**ArchUnit** (opção 1): regras finas de camada e de pacote, `FreezingArchRule` como linha de base, nenhuma dependência
em tempo de execução. Spring Modulith fica como opção futura (por exemplo, se a fundação multi-cliente quiser eventos
persistentes), com ADR própria.

## Consequências

- **Spec 22:** `archunit-junit5` em escopo de teste; um teste por regra (sem ciclo entre módulos; só a raiz do outro
  módulo; `domain/` sem Spring, JDBC e HTTP; `base.*` não depende de módulo de negócio; controller não injeta
  `JdbcClient`; teste não estende base de outro módulo); `archunit_store` versionado com as violações de hoje.
- **Specs 23+:** cada spec encolhe a linha de base do seu módulo e o PR mostra o antes e o depois. Violação nova
  quebra a esteira.
