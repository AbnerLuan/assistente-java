# G — Ajustes do atendimento: depois de conectar, Configurar a IA por etapas, fuso e números que a IA não responde

> Pedido do Abner em 2026-11-29 (teste no painel). Para o Claude Code: gerar a spec do repositório com `/abner:spec`
> (sugestão: `docs/specs/g-ajustes-do-atendimento.md`, entregas G1 a G3, uma branch e um PR cada).
> Estado lido da `origin/main` em `d5e46fe1`. Partir da main depois do merge das Q1 a Q4 (mexem em `whatsapp.page.ts`,
> `qr-tela-cheia.ts` e no Início). O item "mais de um número por cliente" ficou em espera (ver `standby.md`).

## Objetivo

Três atritos vistos no teste: (1) depois de ler o QR e conectar, a tela fica parada e a pessoa não sabe o que fazer;
(2) para mudar uma coisa na IA é preciso passar por todos os passos até o último para salvar; (3) não há como dizer
"não responda este contato" (quem usa o mesmo WhatsApp para coisas pessoais), nem configurar uma conversa. Resultado: depois de conectar, um
próximo passo claro; Configurar a IA navegável por etapas, com salvar em cada uma; o fuso fora do caminho; uma lista
de números que a IA não responde.

## Decisões

- **D1 (Abner, 29/11): depois de conectar, mostrar o próximo passo.** Sucesso visível e um botão principal.
- **D2 (Abner, 29/11): Configurar a IA com etapas no topo**, clicáveis, e salvar por etapa.
- **D3 (Abner, 29/11): fuso com padrão e alterável.** O padrão continua `America/Sao_Paulo`; o campo sai do caminho.
- **D4 (Abner, 29/11): números que a IA não responde**, configurados pelo cliente.
- **D4b (Abner, 29/11): configuração por conversa no Atendimento**, como a do assistente pessoal (apelido, IA
  responde sim/não). Desligar na conversa e a lista de números ignorados são a mesma regra.
- **D5 (recomendação): a primeira configuração continua guiada.** Enquanto a IA nunca foi salva, a tela anda em
  sequência (Avançar/Voltar) e salva no fim, como hoje. Depois do primeiro salvamento, vira modo de etapas livres.
- **D6 (recomendação): salvar por etapa sem mudar a API.** A tela já carrega a configuração inteira; ao salvar uma
  etapa, envia o corpo completo com os valores atuais das outras (o `PUT` de hoje). Só muda o back se a validação
  exigir campo que a etapa não mostra.
- **D7 (recomendação): número ignorado = a IA não responde, nada mais.** A mensagem continua chegando e aparece em
  Conversas (com a marca "IA não responde este número"); não gera aviso de "cliente esperando", não conta nas
  métricas de atendimento da IA nem entra em retomada ou envio em massa.

## Escopo

### G1 — Depois de conectar

1. Quando o QR em tela cheia detecta a conexão, troca o QR por um estado de sucesso: ícone, "WhatsApp conectado!",
   o número conectado e um botão principal. Não fecha sozinho.
2. Botão principal: "Configurar a IA" (leva a `/cliente/configurar`) se a IA ainda não foi configurada (o passo
   "revisar as instruções" do Início não está feito); senão, "Ir para o Início". Link secundário: "Fechar".
3. Ao voltar para Meu WhatsApp depois de conectar, a página mostra o mesmo próximo passo num aviso de sucesso,
   enquanto a IA não estiver configurada.
4. Texto de apoio: "A IA ainda não está respondendo. Falta dizer como ela deve atender." (só quando não configurada).
   Se a IA já estiver configurada: "Pronto. A IA volta a responder neste número."

### G2 — Configurar a IA por etapas (com o fuso)

1. Etapas fixas no topo, como abas roláveis no celular: **Como responde**, **O que a IA sabe**, **Horário**,
   **Mensagens**, **Números ignorados** (a do G3). A etapa atual fica marcada; o "Passo N de M" some no modo livre.
2. Modo guiado (D5): enquanto nunca salvou, as etapas ficam visíveis mas só a atual e as anteriores são clicáveis;
   Avançar/Voltar e "Salvar" no fim, como hoje.
3. Modo livre: qualquer etapa abre direto; cada etapa tem "Salvar" próprio (botão principal, no fim da etapa) e
   "Descartar alterações". Mensagem "Salvo." na própria etapa.
4. Trocar de etapa com alteração não salva pergunta: "Você tem alterações não salvas nesta etapa." com "Salvar" e
   "Descartar". Sair da página com alteração não salva também avisa.
5. `?etapa=horario` (e os outros nomes) abre direto a etapa; o `?passo=3` de hoje continua funcionando (o Início usa).
6. **Fuso (D3):** sai do corpo da etapa Horário. Abaixo da grade de horários, uma linha "Fuso: Horário de Brasília.
   Alterar" que abre o seletor no lugar. Quem nunca mexe não vê o campo.
7. Celular: abas com rolagem horizontal sem cortar texto, alvos de 44 px, botão Salvar sempre visível ao fim da etapa.

### G3 — IA por conversa e números que a IA não responde

1. Regra única: um contato pode estar marcado "IA não responde" para um número conectado. Tabela nova (próxima
   migração livre), com `tenant_id` e a política de isolamento: `numero_id`, `contato` (só dígitos com DDI, ou o
   identificador do contato quando o WhatsApp não expõe o número), `apelido` (opcional, até 60 caracteres),
   `criado_em`, `criado_por`. Única por (`numero_id`, `contato`). A aplicação lê, inclui e apaga.
2. Antes de agendar a resposta da IA, o atendimento confere a regra; contato marcado: não responde (D7) e registra o
   evento "IA desligada para este contato" na conversa.
3. **Configuração na conversa (Atendimento › Conversas), no formato da tela de conversa do assistente pessoal:**
   bloco ao lado da conversa aberta com
   - **Apelido** (salva o nome que a equipe quer ver; aparece na lista);
   - **IA responde esta conversa: Sim / Não**, salvo na hora, com o texto "Não: as mensagens continuam chegando aqui,
     mas a IA não responde este contato.";
   - **Situação agora**: IA, Pessoa da equipe ou Pausada (o estado que já existe por conversa), com "Devolver para a IA"
     quando não estiver com a IA.
   Na lista de conversas, contato com IA desligada mostra a marca "IA desligada".
4. Etapa **Números ignorados** em Configurar a IA, para quem ainda não mandou mensagem: texto "A IA não responde
   mensagens destes números. Use para contatos pessoais ou da sua equipe."; lista com apelido e número;
   "Adicionar número" (máscara, DDD obrigatório, Brasil por padrão) e "Remover". Grava na mesma regra do item 1;
   desligar pela conversa aparece aqui também. Limite de 200 por número conectado.
5. Grupos continuam como hoje (fora deste item).

## Fora do escopo

- Mais de um número conectado por cliente (em espera, `standby.md`).
- Configurações da IA no admin, agente do cliente e cadastro sem o passo 3 (spec I).
- Trocar "clínica" por "negócio" (spec N).
- Ignorar por etiqueta, grupo de contatos ou horário; importar contatos da agenda.

## Arquivos e interfaces

- Front: `frontend/src/app/cliente/qr-tela-cheia.ts`, `whatsapp.page.ts`, `configurar.page.ts` (vale extrair um
  componente por etapa), `conversas.page.ts`.
- Back: migração nova (número livre na hora da branch); repositório e rotas do cliente para listar, incluir e
  remover ignorados (com o `numero_id` dele, checado pelo tenant); checagem no fluxo que decide responder
  (`EstadoDaConversa` ou onde o agendamento da IA acontece); exclusão de ignorados nas métricas, retomadas e envio
  em massa.
- Conferir como o contato chega no webhook (número ou identificador LID do WhatsApp): a checagem precisa casar os dois.

## Critérios de aceite

- **CAG1.1** Dado o QR aberto e a IA nunca configurada, quando o número conecta, então o QR vira "WhatsApp
  conectado!" com o botão "Configurar a IA", que leva à tela de configuração.
- **CAG1.2** Com a IA já configurada, o botão é "Ir para o Início" e o texto diz que a IA volta a responder.
- **CAG1.3** Ao fechar e voltar a Meu WhatsApp com a IA não configurada, o aviso com o próximo passo aparece.
- **CAG2.1** IA nunca salva: só a etapa atual e as anteriores são clicáveis; Salvar só no fim.
- **CAG2.2** IA já salva: clicar em "Horário" abre a etapa direto; "Salvar" grava e mostra "Salvo." sem passar pelas
  outras; os valores das outras etapas não mudam.
- **CAG2.3** Alterar um campo e trocar de etapa pergunta antes; "Descartar" volta ao valor salvo.
- **CAG2.4** `?etapa=horario` e `?passo=3` abrem o Horário.
- **CAG2.5** A etapa Horário mostra "Fuso: Horário de Brasília. Alterar"; o seletor só aparece ao clicar; um fuso
  diferente gravado aparece com o nome dele.
- **CAG2.6** Em 360 px não há rolagem horizontal da página; as abas rolam dentro da própria faixa.
- **CAG3.1** Dado um contato na lista, quando ele manda mensagem, então a mensagem aparece em Conversas com a marca,
  a IA não responde, não há aviso de cliente esperando e o evento "ignorado pela lista" fica registrado.
- **CAG3.2** Tirar o contato da lista faz a IA voltar a responder as mensagens seguintes (não as antigas).
- **CAG3.3** Número inválido ou repetido: erro no campo, nada é gravado.
- **CAG3.4** Um cliente não lê nem altera a lista de outro.
- **CAG3.5** Na conversa aberta, "IA responde: Não" grava na hora, aparece na etapa Números ignorados e a marca
  "IA desligada" aparece na lista; "Sim" desfaz. O apelido salvo aparece na lista de conversas.
- **CAG3.7** "Devolver para a IA" numa conversa com a equipe volta o estado para IA.
- **CAG3.6** Contato que chega por identificador LID também é reconhecido quando adicionado pelo atalho.

## Testes exigidos

- CAG1.x, CAG2.x → specs do Angular (estados do QR, modo guiado × livre, troca de etapa com alteração, parâmetros de
  rota, fuso recolhido, largura estreita).
- CAG3.1, CAG3.2, CAG3.6 → integração com PostgreSQL e o webhook simulado (mensagem de contato ignorado não gera
  pedido de IA nem alerta; de contato fora da lista gera).
- CAG3.3, CAG3.4 → integração das rotas (validação, isolamento entre clientes).

## Verificação ponta a ponta

- Suíte completa no padrão do `/abner:entrega`.
- Depois do deploy, com o número de teste: desconectar e conectar pelo QR e ver o próximo passo; mudar só o horário
  e salvar; pôr o próprio celular na lista, mandar mensagem e ver que a IA não responde; tirar da lista e ver que
  volta a responder.
