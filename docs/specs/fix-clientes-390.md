# fix-clientes-390 — cartões de Clientes cortados a 390 px

## Objetivo
A 390 px de largura os cartões da lista de clientes da equipe (`/equipe/clientes`) passam da tela e são cortados na lateral. Eles devem caber inteiros, inclusive com nome longo.

## Causa
- `.clientes__cartoes` é um grid sem `grid-template-columns`: a trilha implícita é `auto` e cresce até o conteúdo mais largo (selos e "Sem assinatura" em linha única, nome sem quebra). Reproduzido: cartão com 1057 px de borda direita numa tela de 390 px.
- Dentro do cartão, o `dl` (`auto 1fr`) deixava o rótulo mais longo ("Esperando a equipe") tomar a coluna do valor, e o valor com `nowrap` vazava do cartão (o menu lateral recolhido deixa o cartão com cerca de 220 px).

## Decisões
- Só CSS do componente, sem `overflow: hidden` para esconder: trilha `minmax(0, 1fr)`, `min-width: 0` no cartão, quebra de linha em selos, ações, nome e valores, e `dl` em duas trilhas `2fr/3fr` de mínimo 0.

## Escopo
- Estilos de `frontend/src/app/equipe/clientes.page.ts` que valem só para `.clientes__cartoes` e `.clientes__cartao`; e2e novo.

## Fora do escopo
- Dados, rotas, textos, a tabela e a tela em desktop (a partir de 56rem os cartões nem aparecem).

## Arquivos e interfaces
- `frontend/src/app/equipe/clientes.page.ts` (estilos); `frontend/e2e/clientes-390.e2e.ts` (novo).

## Critérios de aceite
- **CAC390.1** Dado 390x844 (claro e escuro), quando a lista abre, então o `scrollWidth` do documento é <= 390 e cada cartão fica dentro de 0..390.
- **CAC390.2** Dado cliente com nome longo, nome sem quebra, selos de atenção e "Sem assinatura", então nenhum cartão tem conteúdo vazando da própria borda.
- **CAC390.3** Dado 1920 px, então continua a tabela de 12 colunas e os cartões ficam ocultos.

## Testes exigidos
- CAC390.1 a CAC390.3: `frontend/e2e/clientes-390.e2e.ts` (falha antes da correção, passa depois). Testes unitários e e2e de clientes existentes verdes.

## Verificação ponta a ponta
- `npx ng test --watch=false`, `npx ng build`, `npx playwright test e2e/clientes-390.e2e.ts` e os e2e que abrem `/equipe/clientes`; capturas a 390 px antes e depois.
