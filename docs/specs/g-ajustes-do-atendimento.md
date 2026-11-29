# G — Ajustes do atendimento: depois de conectar, Configurar a IA por etapas (com o fuso) e números que a IA não responde

Pedido: `docs/pedidos/2026-11-28-ajustes/spec-g-ajustes-do-atendimento.md` (Abner, 2026-11-29). Três entregas, uma
branch e um PR cada: **G1** `spec-g1-depois-de-conectar` (implementada), **G2** `spec-g2-configurar-por-etapas` (implementada),
**G3** `spec-g3-ia-por-conversa` (implementada). Esta spec é uma só; cada entrega implementa só a sua parte.

## Objetivo

Três atritos vistos no teste: (1) depois de ler o QR e conectar, a tela fica parada e a pessoa não sabe o que fazer;
(2) para mudar uma coisa na IA é preciso passar por todos os passos até o último para salvar; (3) não há como dizer
"não responda este contato", nem configurar uma conversa. Resultado: um próximo passo claro depois de conectar;
Configurar a IA navegável por etapas, com salvar em cada uma e o fuso fora do caminho; uma lista de números que a IA
não responde, também alcançável pela conversa.

## Decisões

- **D1 (Abner, 29/11):** depois de conectar, mostrar o próximo passo: sucesso visível e um botão principal.
- **D2 (Abner, 29/11):** Configurar a IA com etapas no topo, clicáveis, e salvar por etapa.
- **D3 (Abner, 29/11):** fuso com padrão e alterável. O padrão continua `America/Sao_Paulo`; o campo sai do caminho.
- **D4 (Abner, 29/11):** números que a IA não responde, configurados pelo cliente.
- **D4b (Abner, 29/11):** configuração por conversa no Atendimento, como a do assistente pessoal (apelido, IA responde
  sim/não). Desligar na conversa e a lista de números ignorados são a mesma regra.
- **D5 (recomendação, aceita):** a primeira configuração continua guiada: enquanto a IA nunca foi salva, a tela anda em
  sequência (Avançar/Voltar) e salva no fim. Depois do primeiro salvamento, vira modo de etapas livres.
- **D6 (recomendação, aceita):** salvar por etapa sem mudar a API: ao salvar uma etapa, envia o corpo completo com os
  valores atuais das outras (o `PUT` de hoje). Só muda o back se a validação exigir campo que a etapa não mostra.
- **D7 (recomendação, aceita):** número ignorado = a IA não responde, nada mais. A mensagem continua chegando e aparece
  em Conversas com a marca "IA não responde este número"; não gera aviso de "cliente esperando", não conta nas
  métricas de atendimento da IA nem entra em retomada ou envio em massa.
- **DG1.1 (implementador, G1):** "IA configurada" = o passo `instrucoes` de `primeiros_passos` do painel
  (`GET /api/cliente/painel`) com `feito === false` quer dizer não configurada; `feito === true`, `null`, passo ausente
  (já concluído e escondido) ou painel não carregado contam como configurada. Sem rota nova nem migração.
- **DG1.2 (implementador, G1):** o aviso de Meu WhatsApp (item 3) aparece sempre que há número conectado e a IA não
  está configurada (não só na visita logo após o QR): cobre "fechar e voltar" e quem volta depois.

## Escopo

### G1 — Depois de conectar (implementada)

1. Quando o QR em tela cheia detecta a conexão, troca o QR por um estado de sucesso: ícone, "WhatsApp conectado!", o
   número conectado e um botão principal. Não fecha sozinho.
2. Botão principal: "Configurar a IA" (leva a `/cliente/configurar`) se a IA ainda não foi configurada; senão, "Ir para
   o Início". Link secundário: "Fechar".
3. Ao voltar para Meu WhatsApp depois de conectar, a página mostra o mesmo próximo passo num aviso de sucesso, enquanto
   a IA não estiver configurada.
4. Texto de apoio: "A IA ainda não está respondendo. Falta dizer como ela deve atender." (só quando não configurada).
   Se a IA já estiver configurada: "Pronto. A IA volta a responder neste número."

### G2 — Configurar a IA por etapas (com o fuso) (implementada)

1. Etapas fixas no topo, como abas roláveis no celular: **Como responde**, **O que a IA sabe**, **Horário**,
   **Mensagens**, **Números ignorados** (a do G3; sem a G3 na main, a aba não aparece). A etapa atual fica marcada; o
   "Passo N de M" some no modo livre.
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

### G3 — IA por conversa e números que a IA não responde (implementada)

1. Regra única: um contato pode estar marcado "IA não responde" para um número conectado. Tabela nova (próxima
   migração livre na hora da branch), com `tenant_id` e a política de isolamento: `numero_id`, `contato` (só dígitos
   com DDI, ou o identificador do contato quando o WhatsApp não expõe o número), `apelido` (opcional, até 60
   caracteres), `criado_em`, `criado_por`. Única por (`numero_id`, `contato`). A aplicação lê, inclui e apaga.
2. Antes de agendar a resposta da IA, o atendimento confere a regra; contato marcado: não responde (D7) e registra o
   evento "IA desligada para este contato" na conversa.
3. **Configuração na conversa (Atendimento › Conversas), no formato da tela de conversa do assistente pessoal:** bloco
   ao lado da conversa aberta com **Apelido** (aparece na lista); **IA responde esta conversa: Sim / Não**, salvo na
   hora, com o texto "Não: as mensagens continuam chegando aqui, mas a IA não responde este contato."; **Situação
   agora**: IA, Pessoa da equipe ou Pausada (o estado que já existe por conversa), com "Devolver para a IA" quando não
   estiver com a IA. Na lista de conversas, contato com IA desligada mostra a marca "IA desligada".
4. Etapa **Números ignorados** em Configurar a IA: texto "A IA não responde mensagens destes números. Use para
   contatos pessoais ou da sua equipe."; lista com apelido e número; "Adicionar número" (máscara, DDD obrigatório,
   Brasil por padrão) e "Remover". Grava na mesma regra do item 1; desligar pela conversa aparece aqui também. Limite
   de 200 por número conectado.
5. Grupos continuam como hoje (fora deste item).

**Como ficou (G3, 29/11):** migração V35 (`contato_ignorado`, só SELECT, INSERT e DELETE para a aplicação); `ContatosIgnorados` (validação, chave de comparação com ou sem o nono dígito, limite de 200); a regra vale ao registrar a mensagem
(`ModuloAtendimento`), ao preparar o pedido (`PreparacaoDoPedido`), antes de cada envio (`ConferenciaDoEnvio`, motivo `ia_desligada`) e fora das métricas, de "cliente esperando", da retomada e do envio em massa. Rotas
`GET|POST /api/atendimento/numeros/{numero_id}/ignorados`, `DELETE .../ignorados/{contato}` e `PUT /api/atendimento/conversas/{conversa_id}/configuracao`; `ia_desligada` na lista e no detalhe da conversa. No painel: bloco
"Configurar esta conversa" na conversa, marca "IA desligada" na lista e o componente `NumerosIgnorados` (a etapa de Configurar a IA, que a G2 monta; até lá em `/cliente/numeros-ignorados`). Decisões em `docs/pendencias.md`, "Spec G3".

**Matriz CA → teste (G3):** CAG3.1 `ContatosIgnoradosNoAtendimentoTest` (cag3_1_*); CAG3.2 `ContatosIgnoradosNoAtendimentoTest` (cag3_2_*); CAG3.3 `IgnoradosDaIaRotasTest` (cag3_3_*), `MigracaoDaV35Test`, `spec-g3-ia-por-conversa.spec.ts`;
CAG3.4 `ContatosIgnoradosEntreClientesTest`, `RotasEntreClientesAtendimentoTest`, `MigracaoDaV35Test`; CAG3.5 `IgnoradosDaIaRotasTest` (cag3_5_*), `spec-g3-ia-por-conversa.spec.ts`; CAG3.6 `ContatosIgnoradosNoAtendimentoTest` (cag3_6_*);
CAG3.7 `IgnoradosDaIaRotasTest` (cag3_7_*), `spec-g3-ia-por-conversa.spec.ts`.

## Fora do escopo

- Mais de um número conectado por cliente (em espera, `standby.md` do pedido).
- Configurações da IA no admin, agente do cliente e cadastro sem o passo 3 (spec I).
- Trocar o termo antigo por "negócio" (spec N); nenhum texto novo com o termo antigo.
- Ignorar por etiqueta, grupo de contatos ou horário; importar contatos da agenda.
- Na G1: mudar a API, o servidor ou o painel de primeiros passos; e a Atualizações (spec H) enquanto a H não estiver na main.

## Arquivos e interfaces

- G1 (front, sem back, sem migração): `frontend/src/app/cliente/qr-tela-cheia.ts`, `whatsapp.page.ts`, novo
  `depois-de-conectar.ts` (textos, rotas e `iaPorConfigurar(painel)`), teste `spec-g1-depois-de-conectar.spec.ts`.
- G2: `configurar.page.ts` (vale extrair um componente por etapa), `configurar.service.ts`; sem migração.
- G3: migração nova (número livre na hora da branch; V33 é da D, V34 da I1, V35 reservada à G); repositório e rotas do
  cliente para listar, incluir e remover ignorados (com o `numero_id` dele, checado pelo tenant); checagem no fluxo que
  decide responder; exclusão de ignorados nas métricas, retomadas e envio em massa; `conversas.page.ts`/`conversa.page.ts`.
  Conferir como o contato chega no webhook (número ou LID): a checagem precisa casar os dois. Contrato
  (`docs/contrato/`) atualizado junto.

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
- **CAG3.1** Dado um contato na lista, quando ele manda mensagem, então a mensagem aparece em Conversas com a marca, a
  IA não responde, não há aviso de cliente esperando e o evento "ignorado pela lista" fica registrado.
- **CAG3.2** Tirar o contato da lista faz a IA voltar a responder as mensagens seguintes (não as antigas).
- **CAG3.3** Número inválido ou repetido: erro no campo, nada é gravado.
- **CAG3.4** Um cliente não lê nem altera a lista de outro.
- **CAG3.5** Na conversa aberta, "IA responde: Não" grava na hora, aparece na etapa Números ignorados e a marca "IA
  desligada" aparece na lista; "Sim" desfaz. O apelido salvo aparece na lista de conversas.
- **CAG3.6** Contato que chega por identificador LID também é reconhecido quando adicionado pelo atalho.
- **CAG3.7** "Devolver para a IA" numa conversa com a equipe volta o estado para IA.

## Testes exigidos

- CAG1.x, CAG2.x → specs do Angular (estados do QR, modo guiado × livre, troca de etapa com alteração, parâmetros de
  rota, fuso recolhido, largura estreita).
- CAG3.1, CAG3.2, CAG3.6 → integração com PostgreSQL e o webhook simulado (mensagem de contato ignorado não gera pedido
  de IA nem alerta; de contato fora da lista gera).
- CAG3.3, CAG3.4 → integração das rotas (validação, isolamento entre clientes). Rota nova: contrato e golden.

## Verificação ponta a ponta

- Suíte completa no padrão do `/abner:entrega` (a CI roda).
- Depois do deploy, com o número de teste: desconectar e conectar pelo QR e ver o próximo passo; mudar só o horário e
  salvar; pôr o próprio celular na lista, mandar mensagem e ver que a IA não responde; tirar da lista e ver que volta a
  responder.
