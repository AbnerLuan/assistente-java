# U5 (Lote 7) — Acabamento do painel do cliente

Pedido: `docs/pedidos/2026-11-30-rodada-5/spec-u-ajustes-uiux-rodada-5.md`, itens U18 a U21. Branch `spec-u5-lote7-cliente`, criada de `spec-u5-lote4-numeros` (que já inclui o Lote 2). Nenhuma das duas está na `main` ainda. Sem migração.

## Objetivo
Largura única e centralizada para o conteúdo do painel do cliente, Configurar a IA mais clara (opções em cartão, caixa que cresce, exemplos do segmento da conta), uma ação principal por tela em Meu WhatsApp e WhatsApp e IA, e os acabamentos de Plano, Minha conta, Equipe, Indicadores e Início. Tudo vale para os três temas e para 390 px.

## Causa de cada defeito (confirmada no código)
- **U18, largura.** `cliente/cliente.css` limitava só o `:host` das páginas que o carregam (60 rem; 75 rem com a classe `cliente-larga`) e sem `margin-inline: auto`: a coluna ficava colada à esquerda e cada tela tinha a sua largura. Indicadores, "WhatsApp e IA" (`numero.page`) e IA avançada não carregam o `cliente.css`, então ocupavam a largura toda. O casco (`shell-do-cliente.css`) não limitava nada.
- **U19a, título à direita.** `.cliente-linha__topo` é `justify-content: space-between`; com o círculo e o título no mesmo bloco, o título ia para a ponta. A classe é de todas as listas do painel (conversas, números ignorados), por isso a correção é uma classe só das opções.
- **U19b, caixa.** `rows` fixo (6 e 4): a caixa tem rolagem própria e a roda do mouse fica presa nela.
- **U19c, exemplos.** `base-da-ia.ts` tem um exemplo fixo (estética) por seção; o servidor já guarda o modelo de cada segmento (`base.md` / versão publicada), mas o `GET` da configuração não o devolvia.
- **U20a, cinco botões laranja.** Cada botão de `aba-conexao` (reconectar, configurar a IA, aceitar, conectar, conectar outro) e o "Abrir todas as abas: <número>" (um por número, fora do cartão do número) era `otz-botao` principal.
- **U20c, formulários.** "Números ignorados" tem máscara de telefone, `type="tel"` e exemplo "(11) 99999-8888"; "Pediu para não ser atendido" (`bloqueados-do-numero`) tem um campo cru ("5542999990000") e não carrega o `cliente.css` (o campo ficava sem o estilo de caixa).
- **U20d, estado vazio.** `empty-state.svg` (o boneco verde com crachá) em quatro telas.
- **U21a.** `Minha assinatura` só existe com `cobranca.dados()`, que é nulo para `{"estado": null}` (cliente sem assinatura): o bloco some sem explicação.
- **U21b.** Em "Minha conta", "Faltam: …" não tem ação ao lado; "Editar" existe para o responsável fora do "Ver como" e não existe no "Ver como" (a edição pela equipe é pela ficha: decisão do dono, abaixo).
- **U21c.** `EquipeDaClinica` recusa desativar o último responsável (409 `ultimo_responsavel`), mas a lista não dizia quem é ele, então o botão aparecia.
- **U21d.** `ultimo_login_em` só era gravado no login por senha (`SessaoController`) e ao aceitar um convite (`ConvitesDeAcesso`). A entrada com Google e a verificação do e-mail do cadastro abrem sessão sem gravar, e a lista dizia "Ainda não entrou".
- **U21e.** A página de Indicadores usa a classe `cliente-grade`, mas não carrega o `cliente.css`: sem grade, um número por linha.
- **U21f.** O checklist do Início mostra os passos na ordem do servidor, com os feitos no meio dos pendentes.

## Decisões
- **D1 (U18, largura única).** 1.200 px (`75rem`) para o conteúdo de todas as páginas, como variável do casco: `.cliente-conteudo { --cliente-largura: 75rem }`. Escolha: é a largura que Início e Conversas já tinham em tese (a de 960 px era a das telas de formulário, que já limitam os próprios campos a 420 px e os botões a 320 px) e a do rodapé; menos testes e nenhum cartão novo para o Início. A coluna é centralizada na área ao lado do menu por uma regra `:host ::ng-deep .cliente-conteudo > :not(router-outlet):not(.cliente-rodape)` (`width: 100%`, `max-width: var(--cliente-largura)`, `margin-inline: auto`), no casco, e vale para qualquer página, inclusive as que não carregam o `cliente.css`. O rodapé segue a mesma coluna. A regra só limita a largura (nada de altura, `display` ou `overflow`), então a conversa de altura cheia do Lote 6 não é afetada e `cliente/conversa.page.*` não foi tocado. Tabela larga passa dela só se o cartão já rolar; não há regra nova para isso.
- **D2 (U18, classe `cliente-larga`).** Sai do `cliente.css`, do Início e de Conversas (não há mais duas larguras).
- **D3 (U19a).** Classe própria `configurar-opcao` (cartão `label` inteiro clicável, `cursor: pointer`, marcado = borda e fundo de seleção do tema, foco visível por `:has(input:focus-visible)`) e `configurar-opcao__topo` (círculo e título à esquerda, sem quebra). Só em Configurar a IA.
- **D4 (U19b).** `field-sizing: content` com `min-height` de 7,5 rem, sem `max-height`, `overflow-y: hidden` e `resize: none` (classe `cliente-cresce`, só nas "Instruções para a IA" e nas cinco seções). Para os navegadores sem suporte, a diretiva `CresceComOTexto` mede o `scrollHeight` depois de cada renderização e reserva a altura; com suporte, não faz nada. Sem `max-height` e sem rolagem interna, a roda do mouse rola a página.
- **D5 (U19c).** `GET /api/cliente/atendimento/{numero_id}` ganha `exemplos_das_secoes`: objeto com as chaves da tela (`servicos`, `perguntas`, `endereco`, `pagamento`, `outras`) e, como valor, o texto que o modelo do segmento escreve naquela seção, lido por `SecoesDaBase.ler` (mesmas regras de título e apelidos da base). Só entram as seções em que o modelo escreve algo. O modelo é o aplicado ao número (a versão gravada em `atendimento_config`); sem versão, o publicado do segmento do número; sem segmento no número, o do cliente (`equipe.ativacao.nicho`, pela mesma função do nascimento do agente). Os marcadores internos de "a escrever" (`[A JU ESCREVE: x]`) saem: viram o `x` ou nada. Sem modelo, `{}` e a tela usa os exemplos de antes, seção a seção. O `PUT` e a cópia não devolvem o campo (a tela guarda o que o `GET` trouxe). Nada da base gravada do cliente é lido nem alterado. Contrato e golden (mapa de testes do `GoldenAtendimentoTest`) atualizados; não há rota nova.
- **D6 (U20a, um botão principal por tela).** `aba-conexao` calcula o passo que a pessoa precisa dar agora e só ele fica laranja; os demais ganham `otz-botao--secundario`. Ordem: aceitar o termo → mostrar o código (sem número) → reconectar o primeiro número fora do ar → configurar a IA → conectar outro número. Na equipe (ficha), o Reconectar do número aberto é o principal quando ele está fora do ar; desativar, desconectar e excluir já eram contorno ou perigo. "Abrir todas as abas: <número>" vira o link "Abrir todas as abas deste número" dentro do cartão de cada número, só no "ver como"; o cartão extra "WhatsApp e IA (equipe)" sai. Em "Pediu para não ser atendido" (equipe), "Bloquear" passa a contorno: "Adicionar número" é o principal da aba Contatos.
- **D7 (U20b).** Conferido: o resumo "A IA está respondendo?" aparece uma vez por tela desde o Lote 2 (Meu WhatsApp: uma frase por número; WhatsApp e IA: o resumo). Nada a mudar; um teste prende isso em Meu WhatsApp.
- **D8 (U20c, contatos).** Os dois formulários usam o mesmo campo: `type="tel"`, rótulo "Número com DDD", exemplo "(11) 99999-8888", a máscara de `mascara-do-telefone.ts` (Brasil por padrão; `+` e o código do país para outro país) e o `cliente.css`. Em "Pediu para não ser atendido", o servidor continua recebendo o jid: o telefone do Brasil vai com `55` na frente, o `+` vai só com os dígitos e um jid completo colado ("...@s.whatsapp.net") continua valendo como veio; só o número inteiro **colado** num campo vazio, com 12 ou 13 dígitos e o `55` na frente, perde o `55` (o Brasil é o padrão); digitado, a máscara segue o que foi digitado, no limite de 11 dígitos. Colado com mais de 11 dígitos sem `+` e sem o `55` (ex. `351912345678`), o campo mostra o erro e não envia (nada é cortado em silêncio). Vale também para "Números ignorados". O erro de número incompleto aparece ao sair do campo; o de jid malformado, na hora.
- **D9 (U20d).** Ícone `pi` + texto, com a cor secundária do tema (`.otz-estado__icone` em `otz.css`): `pi-volume-off` (conversas silenciadas), `pi-mobile` (telefones autorizados), `pi-ban` (bloqueados) e `pi-whatsapp` (nenhum número). `numeros/numeros.page.ts` (lista de Números da equipe) também leva o ícone, para o estado vazio ficar coerente com a aba Contatos. As outras telas da equipe que ainda usam a ilustração ficam como estão (fora do pedido).
- **D10 (U20e).** O botão do horário diz "Preencher: seg a sex, 8h às 18h"; a ação é a mesma.
- **D11 (U21a).** "Minha assinatura" para o responsável com `{"estado": null}` (cobrança ligada, conta sem assinatura) mostra "Seu plano ainda não foi ativado. Fale com a gente." com o link do suporte. Cobrança desligada (404) continua sem o cartão (W1/D7 e CAW1.9, abaixo). "Faltam dados para a sua nota fiscal" ganha o link "Completar em Minha conta" (só fora do "Ver como", como antes).
- **D12 (U21b).** Ao lado de "Faltam: …" (Responsável, Dados do negócio e Dados de cobrança) o botão "Completar" abre a edição do bloco, quando a ficha libera a edição. **Decisão do dono: editar os dados cadastrais pelo "Ver como" continua bloqueado**: no lugar do botão, a frase "A equipe edita estes dados pela ficha do cliente." (só no "Ver como", leitura ou edição). Fora do "Ver como" e sem edição, nada aparece.
- **D13 (U21c).** `GET /api/cliente/usuarios` ganha `pode_desativar` em cada pessoa: falso para quem já está desativado e para a única pessoa responsável ativa; verdadeiro nos demais. A tela esconde "Desativar" quando é falso (sem o campo, mostra como antes). O 409 `ultimo_responsavel` do `PUT` continua valendo no servidor.
- **D14 (U21d).** Grava `ultimo_login_em` também na entrada com Google (`EntradaComGoogle.trocar`, dentro do contexto do cliente, só quando a sessão é de fato aberta: código inválido ou conta indisponível não gravam) e na verificação do e-mail do cadastro (`Verificacao.verificar`, que emite a sessão em seguida), com o relógio injetável, como o login e o aceite de convite. "Ainda não entrou" passa a valer só para quem nunca entrou de fato.
- **D15 (U21e).** Estilo próprio da grade na página de Indicadores (a mesma de `cliente.css`, `repeat(auto-fit, minmax(10rem, 1fr))`), em vez de carregar o `cliente.css` inteiro (que também limitaria botões e campos dessa página, fora do pedido).
- **D16 (U21f).** O checklist mostra primeiro o que falta (inclusive o "a confirmar"), depois o que está feito, cada grupo na ordem do servidor. O contador e a barra de progresso não mudam.

## Emendas a specs anteriores
- **Spec W, CAW1.2** ("o conteúdo das telas de formulário tem ≤ 960 px"): passa a "o conteúdo de todas as páginas tem ≤ 1.200 px e fica centralizado ao lado do menu" (D1). Os testes de medida (`spec-w1-defeitos`, `spec-w5-acabamento` CAW5.4) leem a regra nova.
- **Spec W1, D7** ("o cartão 'Minha assinatura' só aparece com a cobrança ligada"): continua assim, e com a cobrança ligada e a conta sem assinatura o responsável lê "Seu plano ainda não foi ativado. Fale com a gente." em vez de nada (D11). CAW1.9 (sem "Em breve") segue.
- **Spec 38, CA38.11** (atalho do horário): o texto do botão é "Preencher: seg a sex, 8h às 18h" (D10); o comportamento não muda.

## Escopo
Back: `AtendimentoDoClienteController` + `ExemplosDasSecoes` (novo), `EquipeDaClinica`, `EntradaComGoogle`, `Verificacao`; `docs/contrato/openapi-atendimento.json` (descrições dos dois `GET`).
Front: `shell-do-cliente.css`, `cliente.css`, `cresce-com-o-texto.ts` (novo), `configurar.page.ts`, `configurar.service.ts`, `aba-conexao.ts`, `whatsapp.page.ts`, `bloqueados-do-numero.ts`, `aba-contatos.ts`, `aba-comandos.ts`, `numeros.page.ts`, `aba-horario.ts`, `otz.css`, `plano.page.ts`, `faixa-de-cobranca.service.ts`, `bloco-de-dados.ts` e os três blocos de dados, `dados-cadastrais.css`, `equipe.page.ts`, `equipe.service.ts`, `indicadores-do-cliente.page.ts`, `inicio.page.ts`, `conversas.page.ts` (só a classe de largura).

## Fora do escopo
- Layout da conversa aberta (Lote 6): `cliente/conversa.page.*` não é tocado.
- Editar dados cadastrais pelo "Ver como" (continua bloqueado).
- Mudar o que as telas da equipe fora de Meu WhatsApp e WhatsApp e IA mostram (ilustração de estado vazio, botões), com a única exceção da lista de Números da equipe (`numeros.page.ts`), que leva o ícone novo (D9).
- Mudar a conta do estado da IA (Lote 2), dos indicadores (Lote 4) ou qualquer rota além dos dois campos novos.
- Tela Ajuda do cliente. Lote 8.

## Arquivos e interfaces
- `GET /api/cliente/atendimento/{numero_id}`: `exemplos_das_secoes` (objeto, só no `GET`).
- `GET /api/cliente/usuarios`: `pode_desativar` (booleano) em cada pessoa.
- Sem rota nova, sem migração, sem mudança de segredo.

## Critérios de aceite
- **CAU5.18.1** O casco define uma largura máxima única (1.200 px) e toda página que o router abre fica nessa coluna, centralizada na área ao lado do menu (inclusive Indicadores, WhatsApp e IA e IA avançada); o rodapé segue a mesma coluna.
- **CAU5.18.2** A regra só limita e centraliza a largura: não define altura, `display`, `overflow`, `flex` nem posição, então uma página de altura cheia segue como é.
- **CAU5.18.3** Nenhuma página nem o `cliente.css` escolhe a própria largura; a classe `cliente-larga` não existe mais.
- **CAU5.19.1** Cada opção de "Como a IA responde" é um cartão inteiro clicável, com o título ao lado do círculo e a descrição embaixo, com estados de foco e de marcado; as outras listas do painel não mudam.
- **CAU5.19.2** As caixas "Instruções para a IA" e das cinco seções crescem com o texto, sem rolagem própria e sem prender a roda do mouse; sem `field-sizing` no navegador, a diretiva reserva a altura.
- **CAU5.19.3** O exemplo em cinza de cada seção vem do modelo do segmento da conta (`exemplos_das_secoes`, sem marcadores internos); sem modelo (`{}`) ou sem a seção, vale o exemplo de antes. O servidor devolve o campo só no `GET`, só do segmento do cliente do pedido, sem alterar a base gravada.
- **CAU5.20.1** Em Meu WhatsApp e na aba Conexão da equipe só há um botão principal por tela (aceitar o termo, reconectar, configurar a IA ou conectar outro número, nessa ordem); os demais têm contorno.
- **CAU5.20.2** No "Ver como", cada cartão de número tem o link "Abrir todas as abas deste número" (não um botão); fora dele, nenhum. A frase "A IA responde neste número?" aparece uma vez por número.
- **CAU5.20.3** Os dois formulários de contatos têm o mesmo campo de número: máscara do telefone, exemplo "(11) 99999-8888", estilo de caixa; "Pediu para não ser atendido" envia o jid com o `55` (ou os dígitos do `+`), e o jid colado continua valendo.
- **CAU5.20.4** Os estados vazios de conversas silenciadas, telefones autorizados, bloqueados e números usam ícone e texto com tokens do tema, sem a ilustração.
- **CAU5.20.5** O botão do horário diz "Preencher: seg a sex, 8h às 18h" e preenche de segunda a sexta como antes (CA38.11).
- **CAU5.21.1** Responsável com a cobrança ligada e sem assinatura lê "Seu plano ainda não foi ativado. Fale com a gente."; sem cobrança ligada, o cartão não aparece; "Faltam dados para a sua nota fiscal" tem o link "Completar em Minha conta".
- **CAU5.21.2** Ao lado de "Faltam: …" o responsável tem "Completar", que abre a edição do bloco; no "Ver como" a frase "A equipe edita estes dados pela ficha do cliente." ocupa o lugar do botão, e nenhum botão de edição aparece.
- **CAU5.21.3** A lista da equipe não oferece "Desativar" para a única pessoa responsável ativa (`pode_desativar` falso); o servidor segue recusando com 409 `ultimo_responsavel`.
- **CAU5.21.4** Quem entrou pelo Google, ou verificou o e-mail do cadastro, tem `ultimo_login_em` no momento do relógio injetado; uma troca recusada não grava. "Ainda não entrou" só para quem nunca entrou.
- **CAU5.21.5** Os quatro números de Indicadores ficam em grade.
- **CAU5.21.6** No checklist do Início o que falta vem primeiro, em ordem estável; o contador e a barra não mudam.

## Testes exigidos
- CAU5.18.1 a 3 → `cliente/spec-u5-lote7-cliente.spec.ts` (regras do casco e do `cliente.css`), `spec-w1-defeitos` e `spec-w5-acabamento` (emendados).
- CAU5.19.1 a 3 → `spec-u5-lote7-cliente.spec.ts` (cartões, caixa, diretiva com e sem suporte, exemplos com e sem o campo); `atendimento/painel/ExemplosDasSecoesTest` (marcadores e seções) e `cliente/AtendimentoDoClienteControllerTest` (campo no `GET` com o modelo `estetica`, `{}` sem modelo, ausente no `PUT`, número de outro cliente 404, base gravada intacta; o contrato dos sete campos passa a oito).
- CAU5.20.1, 20.2, 20.4 → `spec-u5-lote7-cliente.spec.ts` (cada estado da aba Conexão com um só principal; link no cartão; ícones) e `numeros/numero/spec-o3-pagina-do-numero.spec.ts` (o link continua com o mesmo `href`).
- CAU5.20.3 → `atendimento/qa-spec04-config.spec.ts` (máscara, incompleto ao sair do campo, `55`, `+`, jid colado) e `spec32-config.spec.ts`.
- CAU5.20.5 → `numeros/numero/spec38-horario.spec.ts` (CA38.11).
- CAU5.21.1 → `cliente/spec-plano-e-ajuda.spec.ts` e `spec-d2-dados-cadastrais.spec.ts` (link).
- CAU5.21.2 → `spec-d2-dados-cadastrais.spec.ts` (Completar abre o bloco; "Ver como" em leitura e edição; ficha só leitura).
- CAU5.21.3 → `cliente/EquipeDaClinicaTest` (único responsável, dois responsáveis, desativada, 409 mantido), `ContratoDaEquipeDaClinicaTest`, `ConviteDaEquipeTest` e `spec-equipe.spec.ts`.
- CAU5.21.4 → `conta/GoogleRegistroDeAcessoTest` (momento do relógio; troca recusada não grava; usuário novo) e `conta/CadastroPorEmailTest` (verificação).
- CAU5.21.5 → `spec-u5-lote7-cliente.spec.ts`. CAU5.21.6 → `spec-inicio.spec.ts`.

## Verificação ponta a ponta
`./mvnw.cmd -q -B test` nos pacotes afetados (um Maven por vez); `npx ng test --watch=false` em `cliente`, `numeros` e `atendimento`; `npx ng build`; `python scripts/conferir_novidade.py`; capturas antes e depois (claro e escuro; 1366x768, 1920x900 e 390x844) de Início, Indicadores, Configurar a IA, Meu WhatsApp, Plano, Minha conta e Equipe, com o mock local.
