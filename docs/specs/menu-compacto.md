# Menu compacto — menu lateral da equipe em grupos recolhíveis

Origem: achado da vistoria de 07/12 (menu da equipe com cerca de 14 itens soltos); decisão do dono em 12/12: seguir a sugestão (grupos por assunto).
Branch `spec-menu-compacto`. **Só painel da equipe; sem migração, sem mudar contrato, rota, permissão ou texto de Ajuda.** Não toca o menu do cliente.

## Objetivo
O administrador (equipe) no ATENDIMENTO enxerga o menu lateral em poucos grupos recolhíveis, com o grupo da tela aberta já aberto, sem perder o contador de
"Esperando a equipe", e o menu cabe sem rolar em 1920x889.

## Contagem atual (shell.ts)
| Perfil / papel | Itens hoje |
|---|---|
| ATENDIMENTO, administrador (equipe) | 10 do bloco "Deu Retorno" (Clientes só com `recursos.suporte`; 9 sem) + grupo "Sistema" recolhido com 4 (Conversas (técnico), Documentação, Logs, Auditoria) = 14 soltos com Sistema aberto |
| ATENDIMENTO, usuário comum | até 6 em "Deu Retorno (demonstração)" (Visão geral, Números, Atendimento, Esperando a equipe, Sugestões da IA, Envio em massa; cada um pela função) + Sistema com até 3 (Conversas (técnico), Documentação, Logs) |
| PESSOAL (qualquer sessão) | até 6 soltos (Conversas, Agentes, Serviços, Números, Custos, Documentação) |

O administrador não vê a demonstração (`naFicha`): a ficha do cliente a substitui.

## Decisões
- **DMN1 [recomendação do dono, 12/12] — Grupos por assunto.** O bloco "Deu Retorno" do administrador vira três grupos recolhíveis ("Equipe" e não "Equipe e painel": o título mais longo quebrava linha com a marca "Novo n" nos 14 rem da barra); "Sistema" continua o
  quarto, como já é:
  - **Atendimento e IA**: Esperando a equipe, Configurações da IA.
  - **Clientes e cobrança**: Clientes, Cadastros, Planos e preços, Prévia dos avisos de cobrança, Acessos do cliente.
  - **Equipe**: Atualizações, Cores do painel, Pessoas.
  - **Sistema**: Conversas (técnico), Documentação, Logs, Auditoria (inalterado).
  Cada item mantém rota, rótulo, ícone, permissão e chave; a ordem relativa dentro do grupo é a de antes. O título estático "Deu Retorno" continua acima.
- **DMN2 — O que não agrupa.** O menu do usuário comum no ATENDIMENTO (até 6 + Sistema) e o do PESSOAL (até 6) cabem sem rolar: continuam como estão (o
  grupo "Deu Retorno (demonstração)" fica estático). Agrupar o que já cabe só acrescentaria um clique. Os "mesmos grupos" no celular valem para o que é agrupado.
- **DMN3 — Aberto/fechado.** Aberto = escolha da pessoa, se houver; senão, o grupo da rota ativa. Ao entrar numa rota de um grupo que ela havia fechado,
  o grupo reabre (a escolha de fechado é descartada). A reabertura vale a cada navegação para uma rota do grupo, inclusive dentro do mesmo grupo e em rota filha. O "Sistema" (de todos os perfis) não entra na memória: volta à regra da rota ativa a cada navegação, como antes. Só a escolha explícita (clique) dos três grupos da equipe é lembrada, no `localStorage` (`assistente.menu-grupos`, JSON
  `{id: boolean}`); ilegível ou ausente vale a regra sem escolha.
- **DMN4 — Contadores.** Com o grupo fechado, o título mostra as mesmas marcas dos itens dele (Esperando a equipe, Cadastros, "Novo n" das Atualizações), com
  `data-contador-grupo`; o nome acessível do botão leva o texto das marcas ("Atendimento e IA, Esperando a equipe: 3"). Aberto, a marca fica só no item.
- **DMN5 — Teclado e aria.** O título do grupo é um `<button>` com `aria-expanded` e `aria-controls` (só quando aberto, como o Sistema já faz); Enter/Espaço
  alternam (nativo); o grupo é `role="group"` com o nome do título.
- **DMN6 — Celular (390 px).** O mesmo agrupamento e as mesmas regras; no trilho estreito o botão mostra ícone, rótulo curto e seta, como o Sistema hoje.

## Escopo
`frontend/src/app/layout/shell.ts` e `shell-menu.css`; testes Vitest do shell; e2e do menu; entrada em Atualizações ("Para equipe") se couber.

## Fora do escopo
Menu do painel do cliente; textos da Ajuda; rotas, permissões, guards; agrupar o menu do usuário comum e do PESSOAL; backend.

## Arquivos e interfaces
- `shell.ts`: `ItemDoMenu.grupo?`, `GRUPOS_DA_EQUIPE`, `gruposDeuRetorno` e `grupoSistema` (computed), estado `escolhaDosGrupos` (signal + `localStorage`), `alternarGrupo(id)`.
- `shell-menu.css`: título de grupo recolhível dentro do bloco da equipe.
- `frontend/src/app/layout/spec-menu-compacto.spec.ts`, `frontend/e2e/menu-compacto.e2e.ts`.

## Critérios de aceite
- **CAMN.1** Para o administrador no ATENDIMENTO (com e sem `recursos.suporte`), o conjunto de rotas alcançáveis pelo menu, com todos os grupos abertos, é
  exatamente o de antes (os 10 itens do "Deu Retorno", ou 9 sem Clientes, e os 4 do Sistema), sem repetir nem perder rota.
- **CAMN.2** Os grupos são Atendimento e IA, Clientes e cobrança, Equipe e Sistema (quatro grupos), com os itens de DMN1; um grupo sem itens (ex.: Clientes sem a
  chave) não aparece vazio.
- **CAMN.3** Na rota de um item, o grupo dele está aberto e os outros fechados; sem rota de grupo (ex.: `/`), todos fechados.
- **CAMN.4** Fechado o grupo, o título mostra o contador de Esperando a equipe (e Cadastros, Novo n) e o nome acessível o inclui; aberto, o contador fica no item.
- **CAMN.5** Clicar no título alterna o grupo; `aria-expanded` e `aria-controls` coerentes; Enter e Espaço no botão alternam.
- **CAMN.6** A escolha aberto/fechado é gravada no `localStorage` e valida ao recarregar; valor corrompido não quebra o menu; entrar na rota de um grupo
  fechado o reabre.
- **CAMN.7** O Sistema não é gravado no `localStorage` e volta à regra a cada navegação. Usuário comum no ATENDIMENTO e PESSOAL: menu idêntico ao de antes (mesmos itens, sem grupo recolhível novo; Sistema do comum inalterado).
- **CAMN.8** Nenhuma rota, permissão, chave (`recurso`) ou rótulo de item muda; nenhum arquivo do cliente é alterado.
- **CAMN.9** (e2e) Em 1920x889, com tudo fechado menos o grupo ativo, o menu lateral não rola (`scrollHeight <= clientHeight`), nos temas claro e escuro.
- **CAMN.10** (e2e) Em 390 px o mesmo agrupamento: grupos recolhíveis presentes, grupo ativo aberto, contador visível com o grupo fechado, sem rolagem horizontal.

## Testes exigidos
Vitest `spec-menu-compacto.spec.ts` (CAMN.1 a CAMN.8), ajuste dos testes existentes que assumiam o bloco "Deu Retorno" sempre aberto; Playwright
`menu-compacto.e2e.ts` (CAMN.9, CAMN.10; capturas claro, escuro, 390 px).

## Verificação ponta a ponta
`npx ng test --watch=false`, `npx ng build`, `npx playwright test menu-compacto` e os e2e que abrem o painel da equipe; `NovidadesParaClientesQaTest` e
`NovidadesDoSistemaTest` verdes com a entrada nova em Atualizações.
