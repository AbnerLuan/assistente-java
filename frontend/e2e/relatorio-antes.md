# Relatório da rodada "antes" (vistoria X1 e X2)

Gerado pelos testes `rolagem-da-conversa.e2e.ts` e `rotas-sem-rolagem-extra.e2e.ts` contra o build sem a correção (Chromium, API simulada).
Cobertura: as 93 rotas dos dois painéis lidas de `src/app/app.routes.ts` (30 do cliente, 63 da equipe), em 1920x889 e 390x844.

## X1: conversa do painel do cliente (45 mensagens, com áudios transcritos)
- CAX1.1: 9 de 9 falham (3 tamanhos x 3 temas). `main.scrollHeight` 3936 px contra `clientHeight` 825 (1920x889) e 704 (1366x768); 4944 contra 772 em 390x844.
- CAX1.2: 3 de 3 falham (a roda sobre a lista, no fim, move o cabeçalho e o campo de resposta).
- CAX1.3: 3 de 3 falham (a primeira mensagem visível desce 26 px quando as anteriores carregam).
- Causa: `.conversa-chat__rolagem` sem `position`; o `main.cliente-conteudo` (`position: relative`, `overflow-y: auto`) vira o bloco de referência dos
  `.otz-sr-only` absolutos de cada áudio transcrito e do rótulo do campo, e a rolagem do `main` soma a altura da lista inteira.

## X2: rotas que rolam além do conteúdo ou deixam .otz-sr-only escapar (CAX2.1)

| Rota (painel) | Elemento | O que está errado |
|---|---|---|
| `/cliente/conversas/:id` | `main.cliente-conteudo` | rola 3936 px para 825 px de conteúdo (e 4944 para 772 no celular) |
| `/cliente/conversas/:id` | `.conversa-chat__rolagem` | contém `.otz-sr-only` e não tem `position` |
| `/atendimento/:id` (equipe) | `main.shell__conteudo` | rola 3806 px para 1295 px de conteúdo (5925 para 893 no celular) |
| `/atendimento/:id` e `/equipe/clientes/:id/conversas/:id` (equipe) | `ol.atendimento-conversa__mensagens` | contém `.otz-sr-only` e não tem `position` |
| `/atendimento/:id` e `/equipe/clientes/:id/conversas/:id` (equipe) | `.atendimento-lista__lista` (1920x889) | contém `.otz-sr-only` e não tem `position` |
| `/cliente/indicadores`, `/atendimento/indicadores`, `/equipe/clientes/:id/indicadores` | `.otz-tabela-rolagem` (dentro do acordeão e do cartão) | contém `.otz-sr-only` e não tem `position` |
| `/equipe/clientes` | `.clientes__tabela.otz-tabela-rolagem` | contém `.otz-sr-only` e não tem `position` |

## CAX2.2: menu lateral do cliente (1920x889, aberto pela equipe, 11 itens)
`nav[data-menu=lateral]`: `scrollHeight` 773 px contra `clientHeight` 760 px (13 px a mais, a medida da vistoria).

## Segunda rodada (completou os dados de exemplo e passou a exigir endereço final e pedidos sem simulação)
A primeira rodada rodou com várias telas sem dados (lista vazia). Com todas as 93 rotas abrindo com dados de exemplo, no endereço pedido e sem pedido sem simulação, apareceu **uma rota a mais**:

| Rota (painel) | Elemento | O que está errado |
|---|---|---|
| `/conversas/:id/memoria/mensagens` (equipe, perfil PESSOAL) | `.mensagens__rolagem` | contém `.otz-sr-only` e não tem `position` (corrigido com `position: relative` em `mensagens.tab.css`) |

As demais rotas da primeira rodada continuam como estavam; nenhuma outra rota nova rolou além do conteúdo.
