# 21 — Auditoria pós-migração (só leitura)

## Objetivo
Antes de cobrar padrões e refatorar, medir o que o código herdou do Python e como está desenhado, módulo por
módulo, para decidir os padrões (ADRs) e a ordem das refatorações com evidência.

## Decisões
- Método, formato e regras: `docs/reestruturacao/auditoria.md` (dono, 2026-11-23).
- **D1 (sessão, 2026-11-23):** para rodar em paralelo, 8 subagentes por grupo de tamanho parecido, em vez de um por
  módulo: `nucleo`; `webhook` + `canal`; `numeros`; `atendimento` (raiz); `atendimento` (subpacotes `assistente`,
  `envios`, `indicadores`, `painel`, `sugestoes`); `agentes` + `central`; `conversas`, `sessao`, `painel`, `custos`,
  `logs`, `servicos`, `auditoria`, `admins`; testes e esteira. Cada grupo grava um arquivo por módulo.
- **D2 (sessão):** a categoria E (dependências do repo Python) já foi levantada na spec 20
  (`docs/reestruturacao/inventario-python.md`); o subagente de testes e esteira só completa o que faltar lá.
- **D3 (dono):** a auditoria para aqui. Resumo, ordem das specs 23+ e ADRs vão para o dono aprovar antes da 22.

## Escopo
- `docs/auditoria/<modulo>.md` para cada módulo de `br.com.confirmia.assistente` e `docs/auditoria/testes-e-esteira.md`,
  no formato de `auditoria.md` (tabela com arquivo:linha, tipo 1/2/3/BANCO/TESTE/DEP, evidência, risco, esforço,
  proposta; dependências; dúvidas para o dono).
- `docs/auditoria/00-resumo.md`: totais por tipo e módulo, os 20 achados de maior retorno, o grafo de dependências
  entre módulos, a ordem recomendada das specs 23+ e a lista de ADRs.
- `docs/adr/NNN-titulo.md`: uma por decisão de padrão (contexto, opções, recomendação, consequência), com status
  "proposta".
- `docs/reestruturacao/progresso.md` atualizado.

## Fora do escopo
- Qualquer mudança em `src/`, `pom.xml`, esteira ou deploy. Corrigir algo "aproveitando".
- Propor biblioteca fora de uma ADR.

## Arquivos e interfaces
- Criados: `docs/auditoria/*.md`, `docs/adr/*.md`, esta spec. Alterado: `docs/reestruturacao/progresso.md`.

## Critérios de aceite
- **CA21.1** Dado cada módulo de `src/main/java/br/com/confirmia/assistente/`, quando procurado, então existe
  `docs/auditoria/<modulo>.md` no formato de `auditoria.md`.
- **CA21.2** Dado cada linha das tabelas, quando conferida, então aponta arquivo:linha que existe e tem tipo; todo tipo 1
  diz quem observa (tela do painel ou dado gravado) ou vira dúvida para o dono.
- **CA21.3** Dado `00-resumo.md`, quando lido, então tem os totais, os 20 achados, o grafo, a ordem das specs 23+ e a
  lista de ADRs, cada uma com a recomendação.
- **CA21.4** Dado `git diff --stat origin/main...HEAD -- src pom.xml .github deploy`, quando rodado, então é vazio.

## Testes exigidos
- CA21.1, CA21.3 → conferência dos arquivos no PR.
- CA21.2 → amostragem: o revisor confere 20 linhas aleatórias (arquivo:linha existe e mostra o que a evidência diz).
- CA21.4 → o comando do CA.

## Verificação ponta a ponta
- PR só com docs; esteira verde (o filtro não dispara o Maven para `docs/`). Mostrar ao dono o resumo, a ordem e as
  ADRs, e esperar a aprovação antes da spec 22.
