# U5 — Ajustes de UI/UX da rodada 5 (painel da equipe e painel do cliente)

Origem: pedido do dono, 30/11/2026 (`docs/pedidos/2026-11-30-rodada-5/spec-u-ajustes-uiux-rodada-5.md`, texto original, vistoria do mesmo dia). A letra U já está em uso
(`docs/specs/u-ajustes-lancamento.md`); esta é a "U5" e mantém a numeração dos itens do pedido, U1 a U27. Um PR por lote, na ordem abaixo; cada PR escreve a sua entrada em Atualizações.

## Objetivo
Corrigir o que a vistoria da rodada 5 achou de quebrado, confuso ou inconsistente nos dois painéis. Esta branch entrega só o **Lote 1** (U1 a U3, o que o cliente vê quebrado na
primeira configuração e ao trocar de página). Os demais lotes têm a lista de itens no pedido e são detalhados na spec de cada PR.

## Decisões
- **D1 (dono, 30/11):** um PR por lote, na ordem: 1 (U1 a U3), 2 (U4, U5), 3 (U6 a U8), 4 (U9 a U13), U14 só levantamento, 6 (U16, U17, com U15 junto), 7 e 8. Nenhum PR altera a tela Ajuda do cliente.
- **D2 (dono):** toda correção de layout vale para os três temas (Deu Retorno, Deu Retorno escuro e Verde) e para o celular (390 px). Só tokens do tema, nunca cor literal.
- **D3 (dono):** "levantar e propor" (U14 e o levantamento do U24) não tem código: entrega o levantamento e espera o dono.
- **D4 (Lote 1, U1, causa):** a barra Voltar/Continuar (`.cliente-acoes--fixa`, `position: sticky; bottom: 0`) está dentro do `<main class="cliente-conteudo">`, que é quem rola e tem
  `padding-bottom: var(--otz-iza-reserve)` (80 px). O sticky conta a partir da borda de dentro do padding: a barra parava 80 px acima do pé da área (medido: pé do main em 768, base da barra
  em 688, em 1366x768) e o formulário passava por baixo, no meio da tela. Correção: compensar o `bottom` (desktop: `-var(--otz-iza-reserve)`; celular: a barra de etapas para logo
  acima da barra de baixo, `--cliente-barra-altura - reserva`), fundo sólido (`--otz-color-bg-surface`) com filete em cima, e `scroll-padding-block-end` do main com a altura da barra, para o campo em
  foco nunca ficar sob ela. O espaço "embaixo do formulário igual à altura da barra" é dado pela própria barra, que fica em fluxo no fim do formulário (no fim da rolagem ela ocupa o seu lugar
  natural); somar um padding a mais deixaria um vazio branco. No celular a barra de baixo (`.cliente-barra`, fixa) ganha uma altura mínima declarada (`--cliente-barra-altura`, 3,5 rem = a de
  hoje, 56 px), uma medida só para o padding do main e para a barra de etapas, e os dois botões da etapa ficam lado a lado (empilhados a barra tinha 128 px).
- **D5 (Lote 1, U1):** ao avançar, voltar ou clicar num passo já feito no modo guiado, a tela leva o título da página ao topo da área que rola (o passo novo abre do começo, não na rolagem do anterior).
- **D6 (Lote 1, U2, causa):** nenhum código zerava a rolagem do `<main>` nos dois cascos (`cliente/shell-do-cliente.ts`, `layout/shell.ts`): a janela não rola, o `<main>` rola, e o
  Router só cuida da janela. Um utilitário único, `core/rolagem-ao-navegar.ts`, usado pelos dois cascos: no `NavigationEnd` com **caminho diferente** (query e fragmento ignorados) o
  `scrollTop` do main vai a 0; em navegação de `popstate` (`restoredState`) a posição que o main tinha ao sair daquela entrada, guardada por `navigationId`, é restaurada. No casco da equipe,
  as telas de lista com detalhe ao lado (ou de abas na mesma página) ficam de fora: navegar entre dois caminhos da mesma base não zera o `<main>`. A lista é explícita e exportada
  (`BASES_DE_LISTA_E_DETALHE`, com o predicado `naMesmaBaseDeListaEDetalhe`): `/atendimento` (só filho numérico) e `/equipe/clientes/:id/conversas` (a lista guarda a própria
  rolagem), `/conversas` (com `/:id` e `/:id/memoria/*`), `/agentes`, `/servicos`, `/numeros/:numeroId` (abas) e `/cliente/whatsapp/numero/:numeroId` (abas no "ver como"). Segmento
  `:x` vale qualquer valor, mas os dois caminhos precisam ter o mesmo (a ficha de um cliente não é a de outro). **Decisão:** no painel do cliente, `/cliente/conversas` e
  `/cliente/conversas/:id` são telas separadas (não há lista ao lado): a conversa aberta abre no topo, por coerência com U2 e com o U16. A posição guardada leva o caminho da
  entrada: depois de um F5 os `navigationId` recomeçam em 1 e uma entrada antiga de mesmo id só restaura se o caminho for o do destino. Guarda as últimas 50 entradas. Voltar para uma tela que ainda carrega os dados insiste na posição por até 2 s (o navegador limita a
  rolagem à altura que a tela já tem) e desiste se a pessoa rolar antes.
- **D7 (Lote 1, U3, causa e altera a D5 da spec G):** na primeira configuração o tablist era o mesmo das abas livres, com as futuras `disabled`: parecia aba que não responde. No modo guiado passa a
  ser um indicador de passos (`<ol>`, `aria-current="step"` no atual, número e nome de cada passo); os feitos são botões, o atual e os futuros são texto sem cursor de aba, sem papel de aba e
  sem efeito. O "Passo N de 4" repetido sai (o leitor de tela anuncia "passo atual, N de 4" no passo atual). Depois do primeiro salvar completo, as abas livres voltam como estão. Isto
  **altera a D5 de `g-ajustes-do-atendimento.md`** ("as etapas ficam visíveis como abas, só a atual e as anteriores clicam"); registrado em `docs/pendencias.md`.

## Escopo
Lote 1 (esta branch):
1. **U1:** barra Voltar/Continuar presa ao pé da área de conteúdo, fundo sólido do tema, sem nada visível atrás, nos passos 1 a 4, em 1920x900, 1366x768 e 390x844, nos três temas.
2. **U2:** toda navegação para outra rota abre no topo; voltar do navegador restaura a posição; vale para o painel do cliente e da equipe.
3. **U3:** indicador de passos na primeira configuração, passos feitos clicáveis, futuros inertes, sem "Passo N de M".
4. Entrada em Atualizações para o Lote 1.

Lotes seguintes (a detalhar no PR de cada lote, a partir do pedido): Lote 2 (U4, U5: estado da IA e do WhatsApp num lugar só), Lote 3 (U6 a U8: "Ver como"), Lote 4 (U9 a U13: números que não
batem), Lote 5 (U14 levantamento; U15 vocabulário, junto do lote 6), Lote 6 (U16, U17: conversa e lista), Lote 7 (U18 a U21: acabamento do painel do cliente), Lote 8 (U22 a U27: painel da equipe).

## Fora do escopo
- Todos os itens U4 a U27 (cada um no PR do seu lote).
- A tela Ajuda do cliente (textos "Texto de exemplo:" e links de vídeo): o dono resolve depois.
- Criação de assinatura na aprovação (spec B) e fusão de "Usuários" com "Membros da equipe" (só levantamento, U24).
- Mudar o modo livre (abas) da Configurar a IA, a regra de quando a configuração é guiada, ou qualquer rota do servidor. Nenhum arquivo Java muda neste lote.
- Redesenhar a barra de baixo do celular além de declarar a altura que ela já tinha.

## Arquivos e interfaces
- `frontend/src/app/core/rolagem-ao-navegar.ts` (novo): `rolarAoNavegar(principal: () => HTMLElement | null, opcoes?: { ignorar?: (de, para) => boolean })`, para o construtor do casco; `caminhoDaUrl(url)`.
- `frontend/src/app/cliente/shell-do-cliente.ts` e `frontend/src/app/layout/shell.ts`: chamam `rolarAoNavegar` no construtor.
- `frontend/src/app/cliente/shell-do-cliente.css`: `--cliente-barra-altura`, altura mínima da barra de baixo, `scroll-padding` do main com a barra de etapas.
- `frontend/src/app/cliente/configurar.page.ts`: indicador de passos (`.cliente-etapas`, `data-passos`; cada item `data-etapa`, o atual `aria-current="step"` e `data-passo-atual`), barra de etapas, rolagem ao topo do passo.
- Testes: `core/rolagem-ao-navegar.spec.ts` (novo), `cliente/spec-g2-configurar-por-etapas.spec.ts` e `cliente/spec-configurar.spec.ts` (o guiado deixa de ter `role=tab` e "Passo N de 4"), `cliente/specu5-configurar-passos.spec.ts` (novo).
- `src/main/resources/novidades.md` (entrada do lote), `docs/pendencias.md`.
- Sem rota, sem contrato, sem migração.

## Critérios de aceite
Lote 1:
- **CAU5.1.1** Dado o modo guiado em qualquer passo, quando a área de conteúdo está rolada no meio, então a barra Voltar/Continuar está encostada no pé da área (desktop) ou logo acima da barra de baixo (celular), não 80 px acima.
- **CAU5.1.2** A barra tem fundo sólido do tema (`--otz-color-bg-surface`) e nada do formulário aparece entre ela e o pé da área ou entre ela e a barra de baixo; nos três temas.
- **CAU5.1.3** Nos passos 1 a 4, em 1920x900, 1366x768 e 390x844, nenhum campo ou opção fica sob a barra com a rolagem parada: o campo em foco por Tab fica acima dela (`scroll-padding`), e ao fim da rolagem a barra ocupa o seu lugar natural no fim do formulário.
- **CAU5.1.4** Avançar, Voltar e clicar num passo feito levam o título da página ao topo da área que rola.
- **CAU5.1.5** No celular os botões da etapa ficam lado a lado e a barra de etapas fica acima da barra de baixo.
- **CAU5.2.1** Dado o casco do cliente ou da equipe com o `<main>` rolado, quando a navegação vai para outro caminho, então o `scrollTop` do main vai a 0.
- **CAU5.2.2** Navegação que muda só a query ou o fragmento não mexe na rolagem.
- **CAU5.2.3** Voltar do navegador (popstate) restaura a posição que o main tinha ao sair daquela entrada; navegação normal (não popstate) nunca restaura.
- **CAU5.2.4** Lista com detalhe ou abas na mesma página (as bases da D6) não é tocada pelo utilitário nos dois cascos; a conversa do painel do cliente abre no topo; depois de um F5 uma entrada antiga de histórico nunca aplica a posição de outra página.
- **CAU5.3.1** Dado o modo guiado, então os passos aparecem como lista ordenada (`<ol>`) com número e nome, sem `role="tab"` nem `role="tablist"`; o passo atual tem `aria-current="step"` e os outros não.
- **CAU5.3.2** Passo já feito é botão e leva a ele; passo futuro não é botão, não tem efeito ao clicar e não move a rolagem.
- **CAU5.3.3** O "Passo N de 4" visível não existe; o passo atual tem o texto para leitor de tela "passo atual, N de 4".
- **CAU5.3.4** Dado a configuração já salva (modo livre), as abas livres (`role="tab"`) voltam como eram, todas clicáveis, com a pergunta de alterações não salvas.

## Testes exigidos
- CAU5.2.1, CAU5.2.2, CAU5.2.3, CAU5.2.4 → `core/rolagem-ao-navegar.spec.ts` e `layout/specu5-rolagem-dos-cascos.spec.ts` (os dois cascos ligam o utilitário) (Router de teste e `<main>` falso; navegação com caminho novo zera; só query e só fragmento não zeram; popstate restaura por `navigationId`; navegação nova depois de voltar não restaura; `ignorar` deixa a rolagem em paz).
- CAU5.3.1 a CAU5.3.4 → `cliente/specu5-configurar-passos.spec.ts` (componente real, API simulada) e os testes atualizados de G2 e da Configurar a IA.
- CAU5.1.x → os estilos não rodam no teste de unidade: conferidos nas capturas e nas medições do navegador (Playwright, mock da API, 1366x768 e 390x844, claro e escuro), no PR; o teste do componente confere a classe da barra, o `data-passos` e que `.cliente-etapas` é independente de `.cliente-passos` (já usada no Início e na Equipe).
- `npx ng test` focado nesses arquivos e `npx ng build` verdes.

## Verificação ponta a ponta
- `npx ng test --include <arquivos acima>` e `npx ng build`.
- Capturas antes e depois (passos 1 e 2 rolados no meio; indicador de passos) nos temas claro e escuro, 1366x768 e 390x844, com o mock da API.
- Depois do deploy: conta nova em Configurar a IA, rolar o passo 1 e o 2, clicar num passo futuro (nada acontece); abrir Meu WhatsApp rolado e trocar de página (abre no topo).
