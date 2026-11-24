# ADR-003 — Formatação e análise estática

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** formatador e ferramentas de análise estática da esteira.

## Contexto

Não há formatador nem análise estática no `pom.xml`. O código usa **tabulação** para recuo (ex.: `Agendador.java` tem
1.057 linhas começando com tab e nenhuma com quatro espaços), não há `.editorconfig` e os `.java` estão gravados com
CRLF no índice do git (`git ls-files --eol`: `i/crlf`), sem regra no `.gitattributes`. Cerca de 2 mil linhas de
`src/` passam de 120 colunas (contando tab como 4).

A auditoria achou classes de defeito que um analisador pega cedo: `catch` que engole sem sinal
([nucleo #46](../auditoria/nucleo.md), [numeros #25](../auditoria/numeros.md),
[atendimento-envios #14](../auditoria/atendimento-envios.md), [atendimento-assistente #12](../auditoria/atendimento-assistente.md)),
`throws Exception` em API pública ([nucleo #47](../auditoria/nucleo.md)), casts sem checagem sobre
`Map<String, Object>` ([atendimento #9](../auditoria/atendimento.md), [central #22](../auditoria/central.md)),
`Object` como união de tipos ([atendimento #2](../auditoria/atendimento.md)) e `null` com significado
([canal #14](../auditoria/canal.md)). O Spring Boot 4 anota a API com JSpecify.

## Opções

**Formatador (via Spotless):**
1. **palantir-java-format.**
   - Prós: estilo moderno, sem configuração.
   - Contras: só espaços: reindenta os 944 arquivos (diff gigante, `git blame` perdido sem `.git-blame-ignore-revs`).
2. **Eclipse JDT com um arquivo de configuração que reproduz o estilo atual** (tab, 120 colunas, chaves na mesma
   linha).
   - Prós: o commit de formatação mexe pouco; a IDE lê a mesma configuração.
   - Contras: um XML de configuração para manter.
3. **google-java-format.** Mesmos contras da opção 1, com recuo de 2 espaços.

**Análise estática:**
1. **Error Prone + NullAway com JSpecify**, em modo aviso, com linha de base.
   - Prós: roda no `javac` (sem passo extra); NullAway lê as anotações do Spring Boot 4; pega `catch` vazio, retorno
     ignorado, `equals` errado.
   - Contras: precisa de `--add-exports` do `javac` em `.mvn/jvm.config` e de conferir a compatibilidade com o JDK 25;
     anotar `@NullMarked` por pacote leva tempo.
2. **SpotBugs/PMD.** Prós: maduros. Contras: rodam depois da compilação, mais lentos, mais falso positivo, sem JSpecify.
3. **Nada.** Contras: os achados acima voltam.

## Recomendação

Sim aos dois:
- **Spotless com o Eclipse JDT** configurado para o estilo atual (tab, **160** colunas; ver a nota da implementação), aplicado **num commit só de
  formatação**, listado em `.git-blame-ignore-revs`. No mesmo commit, `*.java text eol=lf` no `.gitattributes` para
  normalizar o fim de linha (decisão a confirmar pelo dono; sem ela o Spotless respeita o que está no git).
  Se o dono preferir estilo sem configuração, palantir-java-format, aceitando o diff total.
- **Error Prone + NullAway (JSpecify)** em modo **aviso**, com a lista de avisos de hoje como linha de base; erro só
  para aviso novo. `@NullMarked` entra pacote a pacote nas specs 23+.

## Consequências

- **Spec 22:** plugins no `pom.xml`; `spotless:check` e a compilação com Error Prone na esteira; commit de formatação
  isolado; linha de base de avisos versionada. Medir o custo de tempo da compilação.
- **Specs 23+:** cada módulo refatorado ganha `@NullMarked` e zera os seus avisos; nenhuma spec 23+ mistura formatação
  com refatoração.

## Nota da implementação (spec 22a, 2026-11-23)

O limite ficou em **160 colunas**, não 120: medido no código, 7.089 linhas passam de 120 e só ~220 de 160. Com 120 o
commit de formatação mexeria em ~12.700 linhas; com 160, em 317 (bytecode das 531 classes idêntico antes e depois).
A intenção da ADR era reproduzir o estilo atual, que é o de 160. Decisão da sessão pela recomendação, registrada em
`docs/pendencias.md`. Voltar a 120 é trocar `lineSplit` em `config/eclipse-formatter.xml` e refazer o commit de formatação.
