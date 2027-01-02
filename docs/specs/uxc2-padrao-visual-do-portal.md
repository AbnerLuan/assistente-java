# UXC2: portal do cliente, lote 2 da auditoria de UI/UX (padrão visual)

## Objetivo
Um padrão visual só em todas as telas do portal do cliente: fontes, escala, cartões, campos, cor de destaque, "Voltar", espaços, larguras e alvos de toque. Telas não são reorganizadas e textos não mudam (lotes 3 e 4).

## Decisões
- Nove mudanças (P1 a P9) aprovadas pelo dono como lote 2 da auditoria; um PR, sem merge até depois da ativação do piloto de 05/01 (dono, 2027-01-02).
- Título de página com 28 px, e não os 52 px do manual da marca: ajuste aprovado para tela de trabalho (dono, 2027-01-02).
- O escopo é o atributo `data-portal` no `<html>`, ligado pelo casco do cliente na construção e retirado na destruição; alcança diálogos. Login, cadastro e painel adm não o têm (sessão, 2027-01-02).
- `styles/dr/portal-tokens.css` redefine tokens (famílias, tipografia composta, escala, sombra, alturas no celular); `app/cliente/portal.css` traz as regras. Nenhum é escopado por `data-tema` (sessão, 2027-01-02).
- O número em destaque (KPI) entra na escala com 28 px; `caption` sobe de 12 para 14 px (sessão, 2027-01-02).
- "Coral" é o preenchimento, a borda e o texto de destaque coral. Links seguem coral-700, como a spec T decidiu e `temas.contraste.spec.ts` fixa; a barra de uso do Plano segue coral (spec W, D8). Os dois ficam como pergunta ao dono (sessão, 2027-01-02).
- Na conversa em tela baixa (altura até 576 px, teclado aberto) o "Voltar" fica ao lado do nome, para o campo de resposta não ir para baixo da barra (CAX1.5) (sessão, 2027-01-02).
- "Voltar" que navega entre telas é link com seta acima do título. "Voltar" que é passo de assistente ou que fecha um diálogo segue botão de contorno (sessão, 2027-01-02).
- Botão destrutivo é de contorno vermelho; vermelho cheio só dentro de `app-dialogo-confirmacao` e `app-dialogo-cancelar` (sessão, 2027-01-02; o D12 da spec T continua definindo o vermelho cheio).
- Largura: formulário até 720 px e leitura até 960 px no bloco, nunca na página; a coluna de 1.200 px da U18 continua (sessão, 2027-01-02).

## Escopo
- P1 a P9, só com o portal aberto. Componentes divididos com a equipe só mudam no portal.

## Fora do escopo
- API, contrato, banco, regras, permissões, rotas, contagens, textos, avisos obrigatórios, cores da marca e paletas.
- Reorganizar telas (lotes 3 e 4); o painel adm; `styles/otz/*`; `cliente/agenda/equipe-no-whatsapp.ts` (outra frente).

## Arquivos e interfaces
- Novos: `frontend/src/styles/dr/portal-tokens.css`, `frontend/src/app/cliente/portal.css` (importados em `styles.css`), `frontend/e2e/portal-cliente-lote-2.e2e.ts`, `frontend/src/app/cliente/spec-uxc2.spec.ts`.
- Alterados: `shell-do-cliente.ts` (atributo, faixas), telas com "Voltar", blocos de formulário e leitura, `relatorios.page.ts` (campos).
- Sem mudança de API, banco ou dependência.

## Critérios de aceite
- **CAUXC2.1** No portal, o título de página é calculado em Sora e o texto em Inter, inclusive num diálogo da Agenda.
- **CAUXC2.2** No login e no painel adm seguem Exo 2 e Nunito, também depois de sair do portal pelo "Telas da equipe" do "Ver como". O atributo some em toda saída do casco.
- **CAUXC2.3** Título de página 28 px, seção 18 px, texto 16 px e apoio 14 px, inclusive na Conversa e no Relatório.
- **CAUXC2.4** Cartões e itens de lista com borda fina e sem sombra; sombra só em menu, diálogo e barra flutuante; nenhum cartão dentro de cartão.
- **CAUXC2.5** Todo campo de texto, data, hora e seleção do portal tem 48 px, canto de 12 px e borda nos quatro lados (área de texto: mesma caixa, altura do conteúdo).
- **CAUXC2.6** Período, filtro e visão ligados, número em destaque e cabeçalho da agenda não usam coral; o item atual do menu segue coral; o estado ligado continua em `aria-pressed` ou `aria-selected`.
- **CAUXC2.7** "Voltar" entre telas é um link com seta, acima do título, com o mesmo destino.
- **CAUXC2.8** Fora do diálogo de confirmação, o botão destrutivo é de contorno.
- **CAUXC2.9** 8 px entre rótulo e campo, 16 px entre campos e 32 px entre seções; título e botão não encostam no cartão.
- **CAUXC2.10** Formulário com até 720 px e leitura com até 960 px; agenda e tabelas até 1.200 px; o título fica alinhado em todas as telas, com duas exceções: no Relatório o título é o da folha (recuado pela margem dela) e na Página não encontrada o conteúdo é centralizado.
- **CAUXC2.11** Em 390 px, tudo o que se toca tem pelo menos 44 px de altura.
- **CAUXC2.12** Nenhuma rolagem horizontal em 1440x900 e 390x844, foco visível e as três paletas com contraste WCAG.

## Testes exigidos
- `spec-uxc2.spec.ts` (vitest): atributo liga e desliga com o casco; tokens do portal; `temas.contraste.spec.ts` segue verde e ganha os pares do estado ligado.
- `portal-cliente-lote-2.e2e.ts` (Chromium, API simulada): CAUXC2.1 a .12 com estilos calculados e medidas.

## Verificação ponta a ponta
- `python scripts/suite.py painel`; `npx ng build`; `npm run lint:css` sem erro novo; e2e do portal.
- Depois do deploy: abrir o portal e o painel adm no computador e no celular.
