# UXC1: portal do cliente, lote 1 da auditoria de UI/UX

## Objetivo
Corrigir sete defeitos de tela e de acessibilidade do portal do cliente achados na auditoria (vistos no commit `a6c6b746`), sem mudar o que o portal faz.

## Decisões
- A auditoria em 4 lotes, um PR por lote, foi aprovada; esta spec é só o lote 1 (dono, 2027-01-02).
- No celular (até 44,999rem, o corte do portal) a linha da tabela vira item de lista por CSS, marcada com `data-lista-no-celular`. Os papéis ARIA ficam no HTML e o cabeçalho some só da vista, então o leitor de tela segue lendo uma tabela; o rótulo visível de cada célula tem texto alternativo vazio, para não ser lido duas vezes (sessão, 2027-01-02).
- Os componentes usados também pela equipe (envio em massa, "Pediu para não ser atendido", mapa de horas, indicadores da agenda) só mudam quando o portal pede: `listaNoCelular` no contexto dos envios, `equipe = false`, `portal` e `rolagemAcessivel` (sessão, 2027-01-02).
- "Salvar" das abas de Configurar a agenda só ativa com alteração. "Continuar" da ativação guiada não muda (sessão, 2027-01-02).
- Em Equipe, o botão "Convidar pessoa" só existe com o painel fechado: perde o `aria-controls` (sessão, 2027-01-02).

## Escopo
- D1 menu "Mais opções" da conversa alinhado à direita do botão também no computador, com o botão sempre no fim da linha dele.
- D2 e D3 lista no celular: Lista de espera, Envio em massa (lista, novo e detalhe), Faltas, Números ignorados e Indicadores. O mapa de horas continua rolando, com foco por teclado, nome e aviso.
- D4 "Personalizado" dentro do botão nas Faltas.
- D5 campo "Apelido do número" com borda.
- D6 "Salvar" desativado sem alteração.
- D7 `aria-controls` sem alvo em Equipe e rolagens sem foco por teclado em Indicadores, Faltas e Números ignorados.

## Fora do escopo
- API, regras, permissões, rotas, contagens, textos legais, cores e fontes.
- Os lotes 2 a 4 da auditoria e as telas da equipe.

## Arquivos e interfaces
- Novo: `frontend/src/app/cliente/tabela-em-lista.css` (importado em `styles.css`).
- `cliente/conversa.page.css`, `cliente/agenda/{espera,faltas}.page.ts`, `cliente/agenda/{indicadores-da-agenda,passo-base}.ts`, `cliente/agenda/cal-pagina.css`, `cliente/indicadores/indicadores-do-cliente.page.ts`, `cliente/{bloqueados-do-numero,equipe.page}.ts`, `numeros/numero/aba-conexao.ts`, `atendimento/envios/*`, `atendimento/indicadores/mapa-calor.{ts,css}`, `app.routes.ts`.
- Sem mudança de API, banco ou dependência.

## Critérios de aceite
- **CAUXC1.1** Dada uma conversa em 390, 720, 768, 1100 ou 1440 px, quando "Mais opções" abre (com o botão na primeira linha ou quebrado para a seguinte), então o menu fica inteiro dentro da área do conteúdo, alinhado à direita do botão e sem nada por cima.
- **CAUXC1.2** Dada a Lista de espera em 390 px, então cada entrada é um item com rótulos e "Tirar da lista" à vista, sem rolagem horizontal; em 1440 px continua tabela.
- **CAUXC1.3** O mesmo para Envio em massa, Faltas, Números ignorados e Indicadores; tabela, cabeçalhos e células continuam na árvore de acessibilidade.
- **CAUXC1.4** Em 360, 390 e 1440 px, o texto de cada botão de período das Faltas cabe no botão.
- **CAUXC1.5** "Apelido do número" tem borda nos quatro lados.
- **CAUXC1.6** Nas abas de Configurar a agenda, "Salvar" começa desativado e ativa com uma alteração; na ativação guiada, "Continuar" segue ativo.
- **CAUXC1.7** Nenhum `aria-controls` de Equipe aponta para id que não existe; as rolagens de Indicadores, Faltas e Números ignorados recebem foco e têm nome.
- **CAUXC1.8** No celular, o mapa de horas rola pelo teclado, tem nome acessível e um aviso visível de que rola.
- **CAUXC1.9** As telas da equipe que usam os mesmos componentes continuam como antes.

## Testes exigidos
- `frontend/src/app/cliente/spec-uxc1.spec.ts` (vitest): CAUXC1.2, .3, .6, .7, .8 e .9.
- `frontend/e2e/portal-cliente-lote-1.e2e.ts` (Chromium, API simulada): CAUXC1.1 a .9, com as medidas de tela.

## Verificação ponta a ponta
- `python scripts/suite.py painel`; `npx ng build`; `npm run lint:css` sem erro novo; `npx playwright test portal-cliente-lote-1 agenda-no-celular`.
- Depois do deploy: abrir no celular a Lista de espera e as Faltas de uma conta de teste.
