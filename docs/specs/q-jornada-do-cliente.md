# Q — Jornada do cliente novo: cadastro, aprovação, celular e acabamento

> Rascunho do dono (29/11/2026, 8h40) para o `/abner:spec`. Copie para `docs/specs/q-jornada-do-cliente.md` e ajuste ao que encontrar na `main`. A letra Q está livre; troque se preferir.
> Reúne **tudo o que as vistorias acharam e ainda não está em nenhuma branch**. Fontes, na pasta `docs/pedidos/2026-11-28-ajustes/`: `dossie-uiux-rodada-2.md` (itens N), `dossie-uiux-rodada-3-entrada.md` (itens E) e `dossie-uiux-rodada-4-celular-e-cadastro.md` (itens C e M). Os achados de depois da aprovação (itens A) estão só aqui.
> Conferido em produção em 29/11 às 8h30, com a `origin/main` em `d8972fcb` (PR #90). O cadastro de teste foi criado pelo Google, enviado, aprovado pelo dono e aberto como cliente.

## Objetivo
Uma clínica que chega pela página de vendas precisa criar a conta, preencher a ativação, ser aprovada, entrar e conectar o WhatsApp sem tropeçar, no celular. Hoje o caminho funciona, mas tem um botão ilegível, um nome errado no painel, uma tela de espera que não avisa a aprovação, um termo ilegível no celular e muita repetição. Resultado esperado: esse caminho inteiro sem nenhum ponto em que a pessoa pare para entender a tela.

Quatro entregas, **um PR cada**, nesta ordem: **Q1** depois da aprovação; **Q2** cadastro e ativação; **Q3** painel no celular; **Q4** acabamento do painel.

## O que já está em andamento (não refazer)
| Branch | Cobre |
|---|---|
| `spec-w4-passo-do-termo` | N3, N4, N5: nome único do termo, versão nova sem novo aceite à toa, botão apagado com motivo |
| `spec-w5-acabamento-do-casco` | N7, N8, N9: respiro antes da ação, um eixo de alinhamento, topo fixo |
| `spec-z-entrada-rodada-3` | E1 a E14, N1 (leitura dos documentos) e acessibilidade do casco |
| `spec-b-plano-na-aprovacao` | Plano escolhido na aprovação |

Comece cada entrega depois do merge do que ela toca: a Q2 depende da Z (`dr.css`, moldura de entrada); a Q3 e a Q4 dependem da W4 e da W5 (`shell-do-cliente`, `whatsapp.page`, `cliente.css`).

## Decisões
- **O nome do painel é o nome da clínica.** O formulário de ativação pergunta "Nome da clínica"; é esse nome que aparece no topo, na saudação e nos e-mails. O nome da pessoa fica para "Olá, {primeiro nome}" e para "Seus dados".
- **Uma só indicação de progresso por tela.** O quadro de três passos da entrada ("Onde você está") fica só na tela de espera, com ✓ no que está feito. No formulário, o progresso é "Passo X de 4" com barra.
- **Erro sempre específico e com foco**, como já é no cadastro: mensagem por campo, foco no primeiro campo errado, aviso geral some quando não há mais erro.
- **Um estilo de campo no produto:** o de caixa, da entrada (`dr-campo`). O campo de linha do painel sai.
- **Aceite único no último passo da ativação (a confirmar com o advogado):** uma caixa para os quatro documentos, com os links em lista. Se o advogado exigir quatro caixas, ficam quatro, com linhas de 44 px.
- **No celular, o termo é lido na página**, não numa caixa com rolagem própria.

## Escopo

### Q1 — Depois da aprovação (servidor e front)
1. **A1 ⛔ Nome da clínica.** No cadastro de teste, o formulário recebeu "Clínica Teste Vistoria (apagar)", e o painel aprovado mostra **"abner santos"** (o nome da conta Google) no topo, em "Nome no topo" e na saudação: "Faltam 3 passos para a IA da abner santos começar a atender." O "Cliente Teste" tem o mesmo sintoma. Ao enviar o formulário (ou ao aprovar), o nome do cliente passa a ser `nome_da_clinica`. Conferir de onde vem o nome hoje e corrigir na origem; migrar os clientes que já existem só se o dono pedir.
2. **A2 Saudação.** "Olá, {Primeiro nome}." com inicial maiúscula (o Google entregou "abner"), e a frase sem artigo: "Faltam 3 passos para a IA começar a atender." (resolve o N12).
3. **A3 A tela de espera não percebe a aprovação.** `conta/aguardando.page.ts` consulta a situação uma vez, ao abrir. Aprovado o cadastro, a tela continuou em "em análise" até recarregar. Consultar de novo a cada 30 s e ao voltar o foco para a aba; ao virar "ativo", mostrar "Sua conta foi ativada" com o botão "Entrar no painel" (hoje o redirecionamento é mudo).
4. **A4 E-mail de ativação.** O texto diz "Em caso de dúvida, responda esta mensagem.", e o remetente é `nao-responda@deuretorno.com.br`. Ou o remetente aceita resposta (endereço de contato no `Reply-To`), ou a frase vira "Em caso de dúvida, fale com a gente:" com o WhatsApp e o e-mail de contato. Acrescentar a linha do teste: "Seu teste de 30 dias começa hoje."
5. **A5 Plano com os dados do teste** (N11). Com a spec B, o cliente aprovado tem assinatura. Primeiro cartão de `cliente/plano.page.ts`: "Teste grátis: dia X de 30. A primeira cobrança é em DD/MM, de R$ ___." Uso em uma linha: "**0 de 3.000** respostas da IA usadas em novembro". Número do uso na cor do texto (hoje é coral e parece alerta); trilho da barra visível (hoje `rgb(250, 246, 240)` sobre branco).
6. **A6 Equipe.** O responsável aparece como "Ainda não entrou" estando logado. Mostrar "Último acesso: hoje".

### Q2 — Cadastro e ativação (só front, salvo o item 9)
1. **C1 ⛔ Botão principal ilegível.** Na espera, "Preencher o formulário" é `<a class="dr-botao">` e herda a cor de link: texto `rgb(180, 50, 15)` sobre `rgb(255, 90, 54)`, contraste 1,99. A Z corrige o mesmo defeito no link vencido (E4); confira se a correção dela vale para **todo** `a.dr-botao`. Se não, corrija na classe.
2. **C2** Ao trocar de passo em `conta/ativacao.page.ts`, rolar ao topo e pôr o foco no título do passo.
3. **C3** Erros: mensagem por campo ("Digite o nome da clínica.", "Digite a cidade."), foco no primeiro erro, "Corrija os campos marcados." some quando não houver erro.
4. **C6, C7, C8 Progresso.** Na espera: só o quadro, com ✓ no feito e "Agora" no atual; saem as três linhas de situação em 13 px. O passo 1 vira "Conta criada ✓" (quem entrou pelo Google nunca confirmou e-mail). No formulário: sai o quadro "FALTA POUCO"; entra a barra de quatro partes com "Passo X de 4" em 14 px.
5. **C5 Tela do aceite pelo Google** (`conta/google.page.ts`): título "Quase lá, {nome}", o e-mail da conta Google embaixo, "Para criar a conta, leia e aceite:".
6. **C9 a C13 Campos.** "Razão social" opcional, depois do CPF/CNPJ; dica do documento "Digite só os números."; "Tipo de clínica" escondido enquanto houver um nicho só; "Conversas novas por dia" vira "Quantas pessoas novas chamam por dia, mais ou menos?"; "Serviços e preços" com exemplo dentro do campo e a frase "Pode ser do seu jeito; a gente organiza".
7. **C14** Embaixo do botão: "Voltar" e o link "Continuar depois" (leva à espera). Sai o "Sair" de dentro do formulário.
8. **C15** Último passo conforme a decisão do aceite, com uma linha em português claro sobre cada documento.
9. **C12 Horário de atendimento** com dias e faixas, como em `numeros/numero/aba-horario`, em vez de texto livre. Se mudar o formato gravado ou o contrato, separe numa entrega própria e me avise.
10. **C16, C17** "Recebemos o seu cadastro": o prazo e o "deixe pronto" em 16 px logo abaixo do título; "Fale com a gente pelo WhatsApp ou por e-mail" numa linha só. Nenhum texto da entrada abaixo de 14 px.
11. **C4 (configuração, não código):** registrar nas pendências que a tela de consentimento do Google mostra "deuretorno.com.br"; o dono põe o nome "Deu Retorno" e o logo no Google Cloud.

### Q3 — Painel do cliente no celular (só front)
1. **M1 ⛔ Termo no celular** (`cliente/whatsapp.page.ts`): o texto do termo inteiro na página, renderizado pelo mesmo componente da leitura pública, sem a caixa de 288 px; "Li e aceito" fixo no pé da tela, acima da barra inferior. No computador, altura livre ou no máximo 60% da janela.
2. **M2** Topo no celular com a situação do WhatsApp à direita (bolinha e texto curto).
3. **M3** Rótulo da barra inferior "Esperando", com o contador; nenhum rótulo em duas linhas.
4. **M4** "Mais" marcado quando a tela atual está dentro dele.
5. **M5** Menu "Mais" com os blocos do computador (Ajustes, Conta), fundo escurecido, toque fora fecha, Esc fecha.
6. **M6, M7 Início no celular:** com passos pendentes, a saudação é o título (sai o "Início"); botão só no próximo passo, os demais como linha com seta.
7. **M8, M9, M10 Minha conta** (junto com o N10): Documentos em uma linha cada (nome, versão e data, "Ler"), sem cartão dentro de cartão; logo com um botão "Escolher logo" que envia ao escolher e mostra miniatura, "Trocar" e "Remover"; o nome salva ao sair do campo, com "Salvo".
8. **M12** Campos do painel no estilo de caixa.
9. **M13, M14** Link "Fale com a gente" sem quebrar no meio; rodapé com 16 px de respiro da barra inferior.

### Q4 — Acabamento do painel (só front)
1. **N6 Aceite consciente do termo:** caixa "Li e entendi que o WhatsApp pode bloquear o número" antes do botão "Aceitar e continuar". Só vale para o aceite feito no painel (cliente criado pela equipe); quem aceitou na ativação não vê.
2. **N13** Esc fecha o menu do nome e devolve o foco ao botão.
3. **N14** "Sair" só no menu do nome; o pé do menu lateral fica com "Fale com a gente".
4. **N15** Barra de progresso dos passos com trilho preenchido, sem contorno (vazia, hoje parece campo de texto).
5. **N16, N17** Botões dos passos com a mesma largura; "Como testar" com seta que indica abrir e fechar.
6. **N18** Situação do WhatsApp no topo: âmbar quando falta conectar, vermelho quando caiu, verde quando conectado; sublinhado ao passar o mouse.
7. **N19** Configurar a IA sem número: título "Falta conectar o WhatsApp", frase "Depois disso você ajusta aqui como a IA responde."
8. **N20, N21** Equipe: sem linha divisória depois da última pessoa; o formulário de convite sem repetir o subtítulo da página.
9. **N22** Um estilo de link para todo o painel ("Ler o documento" hoje tem peso diferente).
10. **N23** Passo 2 de Meu WhatsApp com o rótulo exato do aplicativo e onde fica no Android e no iPhone. O texto certo vem do dono.

## Fora do escopo
- Tudo o que está nas quatro branches da tabela acima.
- Conteúdo: textos e vídeos da Ajuda ("Texto de exemplo", `example.com`), CNPJ e data de vigência dos documentos. São da Ju e do dono.
- Cadastro por e-mail sem travar na confirmação ("Spec 3" do pedido de 28/11). O caminho por e-mail não foi percorrido na vistoria.
- Liberar Configurar a IA antes de haver número.
- Painel da equipe.
- Mudança de contrato da API, salvo o que a Q1 (nome do cliente, situação da espera) exigir; nesse caso, contrato, golden e painel no mesmo PR, com o motivo.

## Arquivos e interfaces
- **Q1:** provisionamento do cliente (`base/equipe/provisionamento/`, onde `nome_da_clinica` é lido), o envio do e-mail de ativação, `frontend/src/app/conta/aguardando.page.ts`, `cliente/inicio.page.ts`, `cliente/plano.page.ts`, `cliente/equipe.page.ts`.
- **Q2:** `frontend/src/app/conta/{aguardando,ativacao,google}.page.ts`, `shared/entrada/passos-do-cadastro.{ts,css}`, `styles/dr/dr.css`.
- **Q3 e Q4:** `frontend/src/app/cliente/` (`shell-do-cliente.{ts,css}`, `cliente.css`, `inicio.page.ts`, `whatsapp.page.ts`, `conta.page.ts`, `equipe.page.ts`, `configurar.page.ts`).
- Migração: a Q1 usa a **V32** (`V32__nome_da_clinica_na_aprovacao.sql`, só acrescenta a função `equipe.nomear_cliente_da_clinica`), reservada porque a V31 é da spec E; ela só entra na main depois da V31. As demais entregas não têm migração. Decisões e desvios da Q1: `docs/pendencias.md`, seção "Spec Q1".

## Critérios de aceite
- **CAQ1.1** Dado um cadastro enviado com `nome_da_clinica` "Clínica X" por uma pessoa chamada "ana souza", quando a equipe aprova e a pessoa entra, então o topo mostra "Clínica X", a saudação começa com "Olá, Ana." e o texto "ana souza" não aparece como nome da clínica em nenhuma tela.
- **CAQ1.2** Dado a tela de espera aberta com o cadastro em análise, quando a equipe aprova, então em até 30 s, sem recarregar, a tela mostra "Sua conta foi ativada" e o botão "Entrar no painel".
- **CAQ1.3** Dado o e-mail de ativação, então ele não diz "responda esta mensagem" com remetente que não aceita resposta, e traz a linha do teste de 30 dias.
- **CAQ1.4** Dado um cliente aprovado com assinatura em teste, quando abre Plano, então o primeiro cartão mostra o dia do teste, a data e o valor da primeira cobrança; e o uso aparece como "0 de 3.000".
- **CAQ1.5** Dado o responsável logado, quando abre Equipe, então a própria linha não diz "Ainda não entrou".
- **CAQ2.1** Dado qualquer `a.dr-botao` ou `button.dr-botao` principal, então a cor do texto é a do botão (petróleo), não a de link. Conferir "Preencher o formulário" e "Criar conta".
- **CAQ2.2** Dado o passo 1 da ativação preenchido, quando a pessoa clica em "Continuar", então o passo 2 abre com o título visível e em foco.
- **CAQ2.3** Dado o passo 1 vazio, quando clica em "Continuar", então cada campo mostra a própria mensagem, o foco vai ao primeiro, e ao corrigir todos o aviso geral some.
- **CAQ2.4** Dado a tela de espera, então há uma só indicação de progresso, com ✓ nos passos feitos; e o formulário não mostra o quadro de três passos.
- **CAQ2.5** Dado o nicho único, então "Tipo de clínica" não aparece; e "Razão social" pode ficar vazia.
- **CAQ2.6** Dado o último passo, então o aceite segue a decisão (uma caixa, ou quatro com 44 px de altura) e o botão só envia com tudo aceito.
- **CAQ2.7** Dado qualquer tela da entrada, então nenhum texto visível tem menos de 14 px.
- **CAQ3.1** Dado o painel em 400 px de largura e termo pendente, então não existe elemento com rolagem própria dentro da página de Meu WhatsApp, o termo aparece renderizado (sem `#` nem `**`) e "Li e aceito" fica visível sem rolar até o fim.
- **CAQ3.2** Dado 400 px, então nenhum rótulo da barra inferior ocupa duas linhas, e em Configurar a IA, Meu WhatsApp, Equipe, Plano, Ajuda e Minha conta o item "Mais" está marcado.
- **CAQ3.3** Dado o menu "Mais" aberto, então os itens aparecem em blocos, o fundo está escurecido e um toque fora fecha.
- **CAQ3.4** Dado 400 px e passos pendentes, então só o próximo passo tem botão.
- **CAQ3.5** Dado Minha conta em 400 px, então cada documento ocupa uma linha, não há campo de arquivo do navegador visível e a página tem menos de 1.800 px de altura (hoje 2.772).
- **CAQ3.6** Dado o painel do cliente, então todos os campos de texto usam o estilo de caixa.
- **CAQ4.1** Dado o menu do nome aberto, quando se aperta Esc, então ele fecha e o foco volta ao botão; e "Sair" aparece uma vez na tela larga.
- **CAQ4.2** Dado a situação do WhatsApp "não conectado", "desconectado" e "conectado", então a bolinha tem três cores diferentes e o texto acompanha.
- **CAQ4.3** Dado os passos do Início, então os botões têm a mesma largura e a barra vazia tem trilho preenchido.

## Testes exigidos
- CAQ1.1 → teste de integração: enviar o formulário, aprovar, ler `GET /api/cliente/painel` e conferir o nome; caso de quebra: cliente criado pela equipe (sem formulário) mantém o nome dado pela equipe.
- CAQ1.2 → spec de `aguardando.page` com relógio falso: pendente, depois ativo.
- CAQ1.3 → teste do modelo do e-mail.
- CAQ1.4, CAQ1.5 → specs de `plano.page` e `equipe.page`, com e sem assinatura.
- CAQ2.x → specs de `ativacao.page`, `aguardando.page` e `google.page`; para a cor, teste que monta os dois tipos de botão e lê a classe e a regra aplicada.
- CAQ3.x, CAQ4.x → specs das páginas e do casco com a media query estreita ligada; a medida vai nas capturas.
- Os specs existentes continuam verdes; atualize os que conferem textos trocados.

## Verificação ponta a ponta
- `python scripts/suite.py painel`; para a Q1, também o backend.
- Capturas em 1920×889 e 400×858: espera (antes e depois do formulário), os quatro passos da ativação, Início, Meu WhatsApp com termo pendente, Minha conta, menu "Mais".
- Depois do deploy de cada entrega, refazer o caminho com um cadastro novo pelo Google: criar, preencher, aprovar com a tela de espera aberta, entrar. Conferir o nome da clínica no topo e o e-mail de ativação.
- O cadastro de teste da vistoria ("Clínica Teste Vistoria (apagar)", `abnerldsantos@gmail.com`) pode ser usado para conferir a Q1 e depois apagado.

## Q2 em detalhe (entrega 2, branch `spec-q2-cadastro-e-ativacao`)

**Objetivo.** Cadastro e ativação sem ponto de parada: botão legível, uma só indicação de progresso, erro por campo com foco, aceite único.

**Decisões fechadas.** Aceite único (uma caixa, quatro documentos, mesmo corpo de envio; a confirmar com o advogado). Horário montado como texto no formato atual, sem mudar contrato. Razão social continua obrigatória (o servidor a exige e ela vai para a cobrança); o "opcional" do C9 e do CAQ2.5 espera entrega de servidor e banco. Nome e e-mail da conta Google na tela do aceite dependem de o servidor mandá-los (entrega própria). Detalhes em `docs/pendencias.md`, seção "Spec Q2".

**Escopo.** C1, C2, C3, C5, C6 a C8, C9 a C13, C12 (sem mudar contrato), C14, C15, C16, C17; C4 só registrado nas pendências.

**Fora do escopo.** Mudança de contrato e de servidor (razão social opcional (servidor e banco), `nome` e `email` no 409 do Google, horário estruturado); polling da espera (Q1); tudo da Q3 e da Q4.

**Arquivos.** `conta/{aguardando,ativacao,google}.page.ts`, `shared/entrada/passos-do-cadastro.{ts,css}`, `shared/entrada/horario-de-atendimento.ts` (novo). `styles/dr/dr.css` não mudou (a regra da Z já cobre todo `a.dr-botao`).

**Critérios.** CAQ2.1 a CAQ2.7 (acima), com o CAQ2.5 ajustado: "Tipo de clínica" não aparece e "Razão social" vem depois do CPF/CNPJ, obrigatória, com a dica "Para CPF, use o seu nome completo.". Teste: `conta/spec-q2-cadastro-e-ativacao.spec.ts` (e os specs de ativação, espera e Google atualizados).

**Verificação.** `npx ng test` dos specs de `conta`, `shared/entrada` e `login`; `npx ng build`; capturas 1920×889 e 400×858 da espera (antes e depois do formulário), dos quatro passos e da tela do Google.

## Q3 — Painel do cliente no celular: formato completo (branch `spec-q3-painel-no-celular`)

**Objetivo.** O painel do cliente em 400 px: termo lido na página, topo com a situação do WhatsApp, barra e "Mais" que dizem onde a pessoa está, Início e Minha conta curtos, um só estilo de campo. Só front; sem servidor, sem contrato.

**Decisões da Q3** (as de implementação estão em `docs/pendencias.md`, "Spec Q3").
- O termo é desenhado por um componente só (`termos/texto-do-termo.ts`) sobre o conversor `markdown-de-termos.ts`; a leitura pública e o painel o usam.
- "Li e aceito" é fixo no pé só no celular; no computador o texto tem altura livre e o botão vem depois dele.
- Início: a saudação vira o título e só o próximo passo tem botão, em todas as larguras (um só desenho).
- Campos: o estilo de caixa vem de `cliente.css` sobre as classes `otz-campo__controle` (as telas do painel não trocam de marcação).

**Fora do escopo da Q3.** Texto da saudação, Plano e Equipe (Q1); N6, N13 a N23 (Q4); conteúdo dos termos (marcadores `[RAZÃO SOCIAL]`, "Nota interna" no texto do termo de risco são da Ju e do dono).

**Arquivos.** `termos/{texto-do-termo.ts, markdown-de-termos.ts, termo-publico.page.ts}`, `cliente/{shell-do-cliente.ts,css}`, `whatsapp.page.ts`, `inicio.page.ts`, `conta.page.{ts,css}`, `identidade-do-cliente.ts`, `cores-do-painel.css`, `cliente.css`.

**Testes.** `cliente/spec-q3-celular.spec.ts` (casco a 400 px, Meu WhatsApp com termo, estrutura e CSS de Minha conta e campos), `termos/texto-do-termo.spec.ts`, e os specs existentes ajustados (barra com "Esperando", ordem do "Mais", Início com um botão, logo e nome sem botão de envio, documentos em uma linha). A medida (rolagem própria, altura de Minha conta, "Li e aceito" visível) está nas capturas.

**Verificação.** `npx ng test --watch=false` e `npx ng build` (orçamento de CSS abaixo de 8 kB por componente); capturas 400×858 e 1920×889 de Início com passos, Meu WhatsApp com termo pendente, Minha conta e menu "Mais".
