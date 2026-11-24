# F1b — SQL portável, booleanos, transações dos casos de uso e repositórios em `infra/` (ainda no SQLite)

## Objetivo
Deixar o SQL da aplicação no subconjunto que o SQLite e o PostgreSQL 16 executam com o mesmo resultado, ler e gravar
booleanos sem 0/1 no código, fechar em transação os casos de uso que gravam mais de uma vez sem ela e pôr os
repositórios em `infra/` de cada módulo, **sem trocar o banco e sem mudar comportamento observável**. Assim a F1c fica só
com o que depende do tipo novo e do pool maior que 1.

## Decisões
- **D1 (sessão, 2026-11-24, D5 da F1a):** a F1b roda inteira no SQLite; suíte, contrato e golden verdes do começo ao fim,
  nenhum golden regravado. Spec de refatoração: mover e renomear em commits separados de mudar lógica.
- **D2 (sessão):** ficam para a F1c, porque só fazem sentido com o tipo novo ou com mais de uma conexão: datas
  comparadas e lidas como texto (~61 comparações, ~51 `getString`), mappers genéricos (`LinhaDoBanco`, `listOfRows`,
  `SELECT *`), `substr` sobre data, `LIKE`/`sem_acento` (o `lower()` do PG não é só ASCII), as travas
  `DELETE ... WHERE 0` e os `ReentrantLock` de cadastro/auditoria/duplicar, o pool de 1 conexão, e o que abre conexão
  própria (`GravadorDeLogs`, `RegistroDoServidor`, `ConferenciaDoSchema`, `PragmasDoSqlite`).
- **D3 (sessão):** tradução de cada construção, escolhida para dar o mesmo valor **e o mesmo tipo Java** no SQLite:
  - `total(x)` → `CAST(coalesce(sum(x), 0) AS DOUBLE PRECISION)` (o `total` sempre devolve real: `0.0`, `12.0`; com `sum`
    puro um inteiro sairia `12` no JSON);
  - `min(a,b,…)`/`max(a,b,…)` escalares → `CASE` (o SQLite não tem `LEAST`/`GREATEST`; o PG não tem o `min` escalar),
    respeitando o nulo como o SQLite (escalar com nulo dá nulo);
  - `a IS ?`/`a IS NOT ?` → `a IS NOT DISTINCT FROM ?`/`a IS DISTINCT FROM ?` (SQLite ≥ 3.39; o driver traz 3.54);
  - `sum(expr booleana)` → `sum(CASE WHEN expr THEN 1 ELSE 0 END)`;
  - `INSERT OR IGNORE` → `INSERT … ON CONFLICT DO NOTHING`; `last_insert_rowid()` → `RETURNING id`;
  - coluna solta no `GROUP BY` → no `GROUP BY` (dependente funcionalmente do agrupado: mesmo resultado);
  - `LIMIT -1` → montar a consulta sem `LIMIT` quando não há teto.
- **D4 (sessão):** booleano no SQL e no Java: literal `TRUE`/`FALSE` ou a coluna sozinha (`WHERE ativo`, `NOT ativo`)
  no lugar de `= 1`/`= 0`; parâmetro como `boolean` Java no lugar de `? 1 : 0`; leitura com `rs.getBoolean` no lugar de
  `getInt != 0` e de `instanceof Number && longValue() != 0`. No SQLite o driver grava `boolean` como 1/0 e lê 0/1 como
  boolean: mesmo dado no banco e mesmo valor na API.
- **D5 (sessão):** transações: só onde um caso de uso grava mais de uma vez sem transação (gravações avulsas). O
  `emTransacao`/`TransactionTemplate` que já existe fica (é portável); trocar por `@Transactional` só onde o método é
  público, chamado de fora do bean e sem trava de conversa em volta (para não mudar a ordem trava → transação das
  garantias 8 e 9). Cada caso novo com transação ganha teste que prova o desfazer quando a segunda gravação falha.
- **D6 (sessão):** `infra/`: cada classe cujo papel é só acesso ao banco (`Repositorio*`, `Banco*`, `Consulta*`,
  `Leituras*` e afins) vai para `<modulo>/infra/` (no `atendimento`, `atendimento/infra/` e `atendimento/<sub>/infra/`),
  do menor módulo ao maior, num commit só de mover por módulo. Os testes que fixam caminho (`Spec28CorteDoAgendadorTest`,
  `Spec29SubpacotesTest`) acompanham. Controllers com SQL (`AdminsController`, `StatusController`) passam o SQL para um
  repositório do módulo (regra 5 do ArchUnit encolhe).

## Escopo
1. As construções da D3 em todos os locais do inventário (`docs/fundacao/progresso.md`, seção F1b).
2. Booleanos da D4: os ~17 literais `= 1`/`= 0`, os ~12 parâmetros `? 1 : 0`, as ~20 leituras `getInt(...) != 0` e as 3
   leituras de mapa.
3. Transações da D5 nos casos de uso com gravações avulsas (o implementador lista os achados no PR).
4. `infra/` da D6, com o SQL dos dois controllers saindo para repositório.
5. Teste que trava a portabilidade: falha se `src/main` (fora de `base/banco/migracao/` e das classes da D2) tiver
   `INSERT OR`, `last_insert_rowid`, `total(`, `IS ?`/`IS NOT ?` com parâmetro, `sum(` de comparação, `LIMIT -1`/`LIMIT ?`
   alimentado com -1, `= 1`/`= 0` em coluna booleana, `? 1 : 0` ou `getInt(...) != 0`.
6. Teste de dialeto: as consultas reescritas por D3 rodam também no PostgreSQL da F1a (Testcontainers, `PostgresDeTeste`)
   com dados sintéticos que não dependem de data como texto, e dão o mesmo resultado que no SQLite.

## Fora do escopo
- Tudo da D2 (F1c). Trocar o datasource, ligar o Flyway, `TesteBase` no PG, conversão na borda.
- Qualquer mudança de contrato ou de golden; `tenant_id`/RLS (F2).

## Arquivos e interfaces
- Os arquivos com SQL do inventário (maioria em `atendimento`, `conversas`, `sessao`, `central`, `agentes`, `custos`,
  `webhook`, `numeros`, `servicos`, `admins`, `painel`, `logs`, `auditoria`).
- Novos pacotes `<modulo>/infra/`; repositório novo para `admins` e `painel` (SQL dos controllers).
- `src/test/java/br/com/confirmia/assistente/arquitetura/SqlPortavelTest.java` (Escopo 5),
  `src/test/java/br/com/confirmia/assistente/base/banco/DialetoTest.java` (Escopo 6).
- Sem endpoint, DTO, tabela ou migração nova.

## Critérios de aceite
- **CAF1b.1** Dado o código, quando o `SqlPortavelTest` roda, então nenhuma construção do Escopo 5 aparece fora das
  exceções listadas.
- **CAF1b.2** Dadas as consultas reescritas por D3, quando rodam no SQLite e no PG com os mesmos dados sintéticos, então
  dão o mesmo resultado, com o mesmo tipo Java (`Double` onde era `total`, nulo onde o escalar tinha nulo).
- **CAF1b.3** Dados os booleanos da D4, quando gravados e lidos no SQLite, então o banco guarda 0/1 como antes e a API
  devolve o mesmo valor (golden e contrato sem alteração).
- **CAF1b.4** Dado cada caso de uso que ganhou transação (D5), quando a segunda gravação falha, então nada da primeira
  fica no banco; a ordem trava da conversa → transação não muda (testes de concorrência e envio verdes sem alteração).
- **CAF1b.5** Dada a mudança para `infra/`, quando a suíte roda, então tudo segue verde; os controllers do `admins` e do
  `painel` deixam de depender de `JdbcClient` (regra 5 do ArchUnit encolhe).
- **CAF1b.6** Dada a suíte completa, o contrato e o golden, quando rodam do começo ao fim da spec, então ficam verdes sem
  regravar golden; linha de base do ArchUnit e dos avisos não cresce.

## Testes exigidos
- CAF1b.1 → arquitetura (`SqlPortavelTest`), varre o fonte; casos de quebra: cada construção proibida num arquivo
  sintético do teste.
- CAF1b.2 → integração (`DialetoTest`, SQLite em memória + `PostgresDeTeste`): `total` vazio e cheio, inteiro e real;
  escalar com nulo; `IS NOT DISTINCT FROM` com nulo e valor; `ON CONFLICT DO NOTHING`; `RETURNING id`; `GROUP BY`.
- CAF1b.3 → os testes existentes dos módulos + golden/contrato; um teste por leitura `getBoolean` com 0, 1 e nulo onde a
  coluna aceita nulo.
- CAF1b.4 → integração por caso de uso novo com transação (falha forçada na segunda gravação).
- CAF1b.5/6 → esteira (`pronto`), `arquitetura/*`, `scripts/ci_avisos.py`.

## Verificação ponta a ponta
- `python scripts/suite.py backend` (ou a esteira) verde; contrato e golden sem diff.
- Depois do deploy: saúde dos dois perfis, 0 ERROR/WARN, painel do PESSOAL e do ATENDIMENTO abrindo (status, conversas,
  custos), webhook respondendo 200.
