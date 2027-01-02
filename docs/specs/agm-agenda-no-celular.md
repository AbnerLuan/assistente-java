# AGM — Agenda no celular

## Objetivo
No celular (360 a 430 px) a Agenda do cliente gastava metade da altura com controles. O primeiro compromisso passa a aparecer no primeiro terço da tela, com "Marcar" sempre à mão.

## Decisões
- Rever a agenda no celular (dono, 02/01/2027).
- Ponto de quebra: abaixo de 640 px, o mesmo que a tela já usa para abrir na Lista (`LARGURA_DO_CELULAR`). Dali para cima nada muda (sessão, 02/01/2027).
- "Mais" e "Filtros" são painéis de abrir e fechar (`aria-expanded`), um DOM só: o CSS decide a largura. Não usam `role="menu"` (sessão, 02/01/2027).
- "Filtro ativo" é o que difere do padrão e vale na visão atual: quem atende escolhido; na Lista, período "Semana" e "Mostrar cancelados" (sessão, 02/01/2027).
- "Profissionais / Salas e aparelhos" (visão Dia) é escolha de colunas, não filtro: fica à vista (sessão, 02/01/2027).

## Escopo
- Abaixo de 640 px: título, "Marcar" e "Mais" numa linha; ‹ Hoje, data e › numa linha; Dia/Semana/Lista e "Filtros" numa linha.
- "Mais": Bloquear, Lista de espera, Faltas, Configurar (conforme a permissão de cada um).
- "Filtros": quem atende, período e mostrar cancelados, com a contagem dos ativos. Na Semana, o nome de quem está na tela fica junto do período.
- Diálogos de marcar, bloquear e detalhe conferidos em 390 px.

## Fora do escopo
- API, backend, grade do dia e da semana, cartões da lista, demais telas da agenda, layout de 640 px para cima.

## Arquivos e interfaces
- `frontend/src/app/cliente/agenda/agenda.page.ts` e `cal-pagina.css`. Nenhum endpoint, tabela ou migração.

## Critérios de aceite
- **CAGM.1** Em 390x844 e em 360 px os controles, com o título, terminam até 281 px (1/3 de 844) e o primeiro compromisso começa até 330 px (antes: 596 px). O título do dia ("Hoje, sábado, …") fica à vista entre os dois.
- **CAGM.2** Em 360 e 390 px a página não tem rolagem horizontal e a navegação de data fica numa linha só.
- **CAGM.3** "Marcar" fica visível na linha do título; Bloquear, Lista de espera, Faltas e Configurar ficam no "Mais".
- **CAGM.4** "Mais" e "Filtros" informam `aria-expanded`; ao abrir o "Mais" o foco vai ao primeiro item; Esc fecha e devolve o foco ao botão; tocar fora fecha o "Mais".
- **CAGM.5** "Filtros" mostra quantos filtros estão ativos.
- **CAGM.6** Alvos de toque com pelo menos 44 px.
- **CAGM.7** De 640 px para cima a tela é a de antes: sem "Mais" nem "Filtros", tudo à vista.
- **CAGM.8** Em 390 px, os diálogos de marcar, bloquear e o detalhe cabem na tela, rolam por dentro e o botão principal é alcançável.

## Testes exigidos
- CAGM.3, .4, .5 → unitário (`spec-agm-celular.spec.ts`).
- CAGM.1, .2, .3, .4, .6, .7, .8 → e2e em navegador real (`agenda-no-celular.e2e.ts`), API simulada.

## Verificação ponta a ponta
- `python scripts/suite.py painel`, `npx ng build`, `npx playwright test agenda-no-celular qa-x-lote3-agenda`.
- Depois do deploy: abrir a Agenda no celular.
