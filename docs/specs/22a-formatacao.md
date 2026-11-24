# 22a — Formatação do Java cobrada pela esteira

## Objetivo
O código Java não tem formatador: cada arquivo segue o estilo de quem o escreveu e os finais de linha estão misturados
(CRLF no índice). Antes das refatorações (23+), o formato passa a ser aplicado por ferramenta, num commit só de
formatação, e a esteira reprova código fora do formato. Assim nenhuma spec de refatoração mistura formatação com
mudança de lógica.

## Decisões
- **D1 (dono, 2026-11-23, ADR-003 aceita):** Spotless com o formatador Eclipse JDT configurado para o estilo atual
  (tab, 160 colunas: ver D6), aplicado num commit só de formatação e listado em `.git-blame-ignore-revs`; no mesmo commit,
  `*.java text eol=lf` no `.gitattributes`.
- **D2 (sessão):** a configuração do Eclipse (`config/eclipse-formatter.xml`) é ajustada para o diff de formatação ficar
  o menor possível em relação ao código de hoje; o critério é o estilo predominante, medido no código.
- **D3 (sessão):** só `src/main/java` e `src/test/java`. O `frontend/` já tem prettier; Python, shell e YAML ficam como
  estão.
- **D4 (sessão):** a esteira roda `spotless:check` no job `backend` (ou num job leve próprio, se ficar mais rápido), antes
  dos testes. Quem precisar corrigir roda `./mvnw spotless:apply`.
- **D5 (sessão):** os commits desta spec: (1) a aceitação das ADRs e as decisões do dono (docs), (2) o plugin, a
  configuração e a esteira, sem formatar nada, (3) **só** o resultado de `spotless:apply` e a normalização LF, (4)
  `.git-blame-ignore-revs` com o SHA do commit 3.

- **D6 (sessão, na implementação):** 160 colunas, não 120: é o estilo real do código (7.089 linhas passam de 120, ~220
  de 160); com 120 o diff de formatação seria de ~12.700 linhas, com 160 é de 317. `else`/`catch`/`finally` na linha
  própria (estilo predominante); comentários e javadoc sem formatação; imports intocados.

## Escopo
1. `pom.xml`: `spotless-maven-plugin` com o Eclipse JDT e `config/eclipse-formatter.xml`; `spotless:check` sem rede além
   do que o Maven já baixa.
2. `.gitattributes`: `*.java text eol=lf`.
3. Commit de formatação (D5.3) e `.git-blame-ignore-revs` (D5.4).
4. `.github/workflows/deploy.yml`: `spotless:check` na esteira; `deploy/tests` ajustado se conferir o texto do job.
5. `CLAUDE.md` e `.claude/rules/java.md`: o comando de formatação e a regra "formatação só por `spotless:apply`".
6. ADRs 001-013 com status "Aceita"; decisões em `docs/pendencias.md` e `docs/reestruturacao/progresso.md`.

## Fora do escopo
- Qualquer mudança de lógica, nome ou import que o formatador não faça sozinho.
- Error Prone, NullAway, ArchUnit (22b) e a rede de testes (22c).

## Arquivos e interfaces
- Criados: `config/eclipse-formatter.xml`, `.git-blame-ignore-revs`, esta spec.
- Alterados: `pom.xml`, `.gitattributes`, `.github/workflows/deploy.yml`, todos os `*.java` (só formatação),
  `CLAUDE.md`, `.claude/rules/java.md`, `docs/adr/*.md` (status), `docs/pendencias.md`, `docs/reestruturacao/progresso.md`.

## Critérios de aceite
- **CA22a.1** Dado o repo depois do commit de formatação, quando roda `./mvnw -q -B spotless:check`, então passa.
- **CA22a.2** Dado um `.java` com indentação por espaços ou linha acima de 160 colunas, quando roda `spotless:check`,
  então reprova citando o arquivo (prova feita num arquivo temporário, descartado).
- **CA22a.3** Dado o commit de formatação, quando comparado com o anterior ignorando espaços e finais de linha
  (`git diff -w --ignore-cr-at-eol` mais a conferência de que só mudaram quebras de linha e espaços), então não há
  mudança de token Java; e `git ls-files --eol '*.java'` mostra só `i/lf`.
- **CA22a.4** Dado `.github/workflows/deploy.yml`, quando um PR toca `src/**`, então a esteira roda `spotless:check` e
  reprova se o formato estiver errado.
- **CA22a.5** Dado a suíte, quando roda depois da formatação, então passa igual a antes (nenhum teste muda de resultado).
- **CA22a.6** Dado `docs/adr/`, quando lido, então as 13 ADRs estão com status "Aceita".

## Testes exigidos
- CA22a.1, CA22a.2 → comandos no PR (saída colada).
- CA22a.3 → script de conferência de tokens (por exemplo, comparar a saída do `javac -Xprint`/lista de tokens, ou
  remover todo espaço em branco dos dois lados e comparar), saída colada no PR.
- CA22a.4 → `deploy/tests/test_workflow.py` (o passo existe e roda antes dos testes) e a esteira do PR.
- CA22a.5 → suíte completa (`scripts/suite.py backend`) e a esteira.
- CA22a.6 → conferência.

## Verificação ponta a ponta
- Esteira do PR verde, com o `spotless:check` no log. Merge não muda o comportamento: o deploy publica a mesma
  aplicação (só bytes de formatação no jar).
