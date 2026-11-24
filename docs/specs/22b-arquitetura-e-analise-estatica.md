# 22b — Regras de arquitetura e análise estática cobradas pela esteira, com linha de base

## Objetivo
As ADRs aceitas definem o padrão (estrutura de módulo, sem ciclos, sem Python no nome, nulos explícitos), mas nada
cobra isso hoje. Esta spec põe as regras em ferramenta: ArchUnit para a arquitetura e Error Prone com NullAway para
erros comuns e nulos. As violações de hoje entram como linha de base versionada; a esteira reprova só violação
**nova**, e cada spec 23+ encolhe a linha de base.

## Decisões
- **D1 (dono, 2026-11-23, ADR-002 aceita):** ArchUnit (`archunit-junit5`, escopo de teste) com `FreezingArchRule` e o
  `archunit_store` versionado; um teste por regra.
- **D2 (dono, 2026-11-23, ADR-003 aceita):** Error Prone + NullAway (JSpecify) em modo **aviso**, com a lista de avisos
  de hoje como linha de base versionada; aviso novo reprova na esteira. `@NullMarked` entra pacote a pacote nas 23+.
- **D3 (sessão):** regras do ArchUnit (todas congeladas, as que hoje não têm onde valer passam vazias com
  `allowEmptyShould(true)`):
  1. sem ciclo entre módulos (fatias `br.com.confirmia.assistente.(*)..`);
  2. classe de um módulo só usa a raiz de outro módulo (não os subpacotes dele), salvo `compat` e `base.*`;
  3. `..domain..` não depende de Spring, JDBC nem HTTP;
  4. `..base..` não depende de módulo de negócio;
  5. classe anotada com `@RestController`/`@Controller` não depende de `JdbcClient`;
  6. classe de produção nova não tem `Python`, `Py`, `Pydantic` nem `Jiter` no nome (fora de `..compat..`);
  7. teste não estende classe base de outro módulo.
- **D4 (sessão):** a linha de base do Error Prone é um arquivo de texto ordenado (`config/linha-de-base/error-prone.txt`,
  uma linha por aviso: arquivo, verificação, mensagem curta, **sem número de linha**, para mover código não contar
  como aviso novo) e um script (`scripts/ci_avisos.py`) compara os avisos da compilação com ela: aviso a mais reprova,
  aviso a menos só pede para atualizar o arquivo (encolher a base é sempre permitido). Com teste em `scripts/tests`.
- **D5 (sessão):** se o Error Prone não rodar no JDK 25 do projeto (versão do plugin, `--add-exports` no
  `.mvn/jvm.config`), a parte do Error Prone fica fora desta spec, registrada nas pendências com o motivo, e o ArchUnit
  segue sozinho. Nada de baixar o JDK do projeto.
- **D6 (sessão):** medir o custo de tempo: compilação com Error Prone e os testes do ArchUnit; se a compilação ficar
  mais de 30% mais lenta, o Error Prone roda num job próprio da esteira, não em cada shard.

## Escopo
1. `pom.xml`: `archunit-junit5` (teste); Error Prone + NullAway no `maven-compiler-plugin` em aviso.
2. `src/test/java/br/com/confirmia/assistente/arquitetura/`: um teste por regra (D3) e `src/test/resources/archunit.properties`
   + `archunit_store/` versionado.
3. `config/linha-de-base/error-prone.txt`, `scripts/ci_avisos.py` e o teste dele; passo na esteira.
4. `CLAUDE.md`, `.claude/rules/java.md` e `.claude/papeis/revisor.md`: como ver e encolher a linha de base; "linha de
   base não cresce".
5. `docs/reestruturacao/progresso.md`: os totais de violação por regra e de aviso (o ponto de partida das 23+).

## Fora do escopo
- Corrigir qualquer violação ou aviso (é das 23+). `src/main` não muda.
- Spring Modulith; checagens de estilo.

## Arquivos e interfaces
- Criados: `src/test/java/.../arquitetura/*`, `src/test/resources/archunit.properties`, `src/test/resources/archunit_store/**`,
  `config/linha-de-base/error-prone.txt`, `scripts/ci_avisos.py`, `scripts/tests/test_ci_avisos.py`, esta spec.
- Alterados: `pom.xml`, `.mvn/jvm.config` (se o Error Prone pedir), `.github/workflows/deploy.yml`, `deploy/tests` que
  conferem o workflow, docs.

## Critérios de aceite
- **CA22b.1** Dado o código de hoje, quando os testes do ArchUnit rodam, então passam (as violações atuais estão no
  `archunit_store`) e o PR lista quantas violações cada regra congelou.
- **CA22b.2** Dado uma violação nova de cada regra (provada com uma classe temporária, descartada), quando os testes
  rodam, então a regra reprova citando a classe.
- **CA22b.3** Dado uma violação congelada que deixa de existir, quando os testes rodam, então passam e o store encolhe
  (não reprova por violação a menos).
- **CA22b.4** Dado a compilação com Error Prone, quando roda no código de hoje, então os avisos são exatamente os da
  linha de base e `ci_avisos.py` passa; com um aviso a mais (arquivo temporário), reprova citando o aviso; com um a
  menos, passa e avisa para atualizar o arquivo.
- **CA22b.5** Dado a esteira, quando um PR toca `src/**`, então os testes do ArchUnit e a conferência de avisos rodam
  e o `pronto` depende deles.
- **CA22b.6** Dado a suíte, quando roda, então passa e o tempo extra está medido no PR (D6).

## Testes exigidos
- CA22b.1 a CA22b.3 → os testes do ArchUnit e provas temporárias coladas no PR.
- CA22b.4 → `scripts/tests/test_ci_avisos.py` (unitário com saídas de compilação sintéticas) e a prova no PR.
- CA22b.5 → `deploy/tests/test_workflow.py` / `test_esteira_rapida.py`.
- CA22b.6 → esteira.

## Verificação ponta a ponta
- Esteira verde com os passos novos; merge não muda o jar de produção (Error Prone só emite avisos; ArchUnit é teste).
