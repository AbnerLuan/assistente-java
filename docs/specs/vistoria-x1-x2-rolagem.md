# Vistoria X1 + X2 — Rolagem da conversa e páginas que rolam além do conteúdo

Origem: pedido `docs/pedidos/2026-12-07-vistoria/spec-x-correcoes-vistoria.md`, Lote 1, itens X1 e X2. Branch `spec-x1x2-rolagem`. **Só painel; sem
migração e sem mudar o contrato.** O nome do arquivo evita conflito com `x-sem-admin-password.md`.

## Objetivo
Na conversa aberta do painel do cliente só a lista de mensagens rola; em nenhuma rota dos dois painéis uma área rola além do próprio conteúdo.

## Decisões
- **DX1.1 [causa, confirmada no código] — Conversa.** `.conversa-chat__rolagem` (`cliente/conversa.page.css`) não tem `position`; o bloco de referência
  dos `.otz-sr-only` (absolutos) das mensagens é o `main.cliente-conteudo` (`position: relative`, `overflow-y: auto`), então eles entram na rolagem do
  `main`. O `.otz-sr-only` (`styles/otz/otz.css`) também está incompleto (sem `clip`, `margin: -1px`, `border: 0`, `padding: 0`).
- **DX1.2 [pedido] — Correção.** Lista com `position: relative` e `overscroll-behavior: contain`; na rota da conversa o `main` não rola
  (`overflow: hidden`) e a cadeia flex até a lista tem `min-height: 0`; a mesma regra em 390 px; `.otz-sr-only` com a definição completa. O teclado
  virtual não empurra o campo de resposta (`interactive-widget=resizes-content` no viewport e alturas em `dvh`).
- **DX2.1 [pedido] — Varredura.** Toda área com `overflow: auto|scroll` que contém `.otz-sr-only` é `position: relative`. O menu lateral do cliente cabe
  sem rolar em 889 px de altura. A causa de cada rota errada vai no PR.
- **DX2.2 [recomendação, 2026-12-07] — Teste em navegador real.** Vitest roda em DOM sem layout; a medição de rolagem exige navegador. Entra o
  Playwright (`frontend/e2e/`), contra o build do painel servido localmente, com a API simulada por `page.route` e dados de exemplo (nenhuma rede, nenhum
  backend). Roda no job `painel` da esteira.

## Escopo
- CSS da conversa, do casco do cliente, do casco da equipe e das áreas roláveis com `.otz-sr-only`; `.otz-sr-only` completo; viewport do `index.html`.
- "Ver mensagens anteriores" mantém a posição de leitura (já existe desde a U16; o teste confere e corrige se falhar).
- Playwright: configuração, servidor estático do build, simulação da API, os dois testes abaixo e o roteiro das capturas.
- Entrada em Atualizações (`src/main/resources/novidades.md`), com o texto "Para clientes" sem termos internos.

## Fora do escopo
- Tela Ajuda do cliente; qualquer texto; o restante dos lotes da spec X.

## Arquivos e interfaces
- `frontend/src/styles/otz/otz.css`, `frontend/src/app/cliente/conversa.page.css`, `frontend/src/app/cliente/shell-do-cliente.css`,
  `frontend/src/app/layout/shell.css` e as demais folhas com área rolável que contém `.otz-sr-only`; `frontend/src/index.html`.
- `frontend/e2e/**` (novo), `frontend/playwright.config.ts`, `frontend/package.json` (`@playwright/test`, script `e2e`), job `painel` em
  `.github/workflows/deploy.yml`.

## Critérios de aceite
- **CAX1.1** Numa conversa com 45 mensagens, em 1920×889, 1366×768 e 390×844, nos temas claro, escuro e Verde: `main.scrollHeight === main.clientHeight`.
- **CAX1.2** Com a lista rolada até o fim (e até o topo), girar a roda do mouse sobre a lista não move o cabeçalho da conversa nem o campo
  "Responder por aqui" (posição na tela igual antes e depois).
- **CAX1.3** "Ver mensagens anteriores" carrega e a primeira mensagem que estava visível continua no mesmo lugar (tolerância de 2 px).
- **CAX1.4** `.otz-sr-only` tem `clip-path: inset(50%)`, `clip: rect(0 0 0 0)`, `white-space: nowrap`, `margin: -1px`, `border: 0`, `padding: 0`.
- **CAX2.1** Cada rota de `app.routes.ts` dos dois painéis, aberta com dados de exemplo em 1920×889 e 390×844: nenhum elemento rolável tem altura de
  rolagem maior que a extensão real dos filhos visíveis (mais o próprio padding, tolerância de 2 px).
- **CAX2.2** O menu lateral do cliente em 1920×889 não rola (`scrollHeight === clientHeight`).

## Testes exigidos
- `frontend/e2e/rolagem-da-conversa.e2e.ts`: CAX1.1 a CAX1.3, vermelho antes da correção (commit próprio) e verde depois.
- `frontend/e2e/rotas-sem-rolagem-extra.e2e.ts`: CAX2.1 e CAX2.2; a rodada antes da correção gera a lista de rotas erradas para o PR.
- Vitest: CAX1.4 (a regra no `otz.css`).

## Verificação ponta a ponta
1. `npx ng test --watch=false`, `npx ng build` e `npm run e2e` verdes; `pronto` verde na esteira.
2. Capturas de antes e depois (claro, escuro, Verde; 1920×889 e 390×844) da conversa e das rotas corrigidas, geradas pelo roteiro do Playwright.
3. Depois do deploy: abrir uma conversa longa no painel do cliente e conferir que só as mensagens rolam.
