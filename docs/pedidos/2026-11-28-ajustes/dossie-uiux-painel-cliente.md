# Deu Retorno — dossiê de UI/UX do painel do cliente (28/11/2026, 21h)

Vistoria feita no Chrome do Deu Retorno, logado como **Cliente Teste** (responsável, conta recém-aprovada, sem WhatsApp conectado), em `app.deuretorno.com.br/admin/cliente`, tema "Deu Retorno escuro". Só leitura: nada foi salvo, convidado, conectado nem dispensado. Digitei valores de teste em dois formulários para ver a validação e saí sem enviar.

## 0. O que foi visto e o que não foi

| Visto na tela | Não visto |
|---|---|
| Início, Conversas (vazia), Esperando você (vazia), Configurar a IA (bloqueada), Meu WhatsApp (antes de conectar), Equipe, Plano e pagamento, Ajuda, Minha conta | Conversa aberta com mensagens, Configurar a IA com número conectado, o QR, Relatórios: exigem número conectado ou chave ligada. Os textos dessas telas foram lidos no código (`origin/main`, PR #79) e entram na seção 6 |
| Tema claro (pré-visualizado só no meu navegador, sem salvar) | Login, cadastro e termos: com a sessão aberta o app redireciona para o Início |
| Uma amostra em largura estreita (~840 px): barra inferior com Início, Conversas, Esperando você e "Mais" | **Celular de verdade (360 a 414 px)**: a janela não aceitou o redimensionamento. Conferir no celular da Ju |

Medidas tiradas da página (viewport 1920×945): texto 16 px Nunito, títulos Exo 2, h1 32 px, textos de apoio 12 px, item do menu 48 px de altura, menu lateral 240 px, botões 48 px de altura.

---

## 1. Veredito

A base é boa: marca aplicada, hierarquia de títulos clara, menu curto e em português de gente, estados vazios com frase, foco de teclado visível, contraste suficiente. O que derruba a impressão são **três coisas repetidas em todas as telas**:

1. **Botões e campos sem medida.** Esticam para preencher a grade: há botão de 512×342 px e campo de 1.598 px de largura.
2. **Tela que não diz o que fazer.** A clínica entra e vê zeros, "—" e "Em breve"; o caminho (primeiros passos) está no fim, sem cara de clicável, e o único botão do cartão é "Dispensar".
3. **Promessa quebrada à vista.** "Em breve" três vezes, Ajuda fora do ar, um tema chamado "Otimiza", uma frase que contradiz outra.

Nada disso é difícil. A seção 2 é correção; a 3 é uma regra única que resolve a maior parte do "botão exagerado"; da 4 em diante é tela por tela.

---

## 2. Defeitos (corrigir primeiro)

| # | Onde | O que acontece | Correção |
|---|---|---|---|
| D1 | Minha conta › Cores do painel | Botão **"Salvar cores" com 512×342 px**: ocupa a altura inteira do cartão | Tirar o botão: escolher o tema aplica e salva na hora, com "Cores salvas" por 3 s. Se ficar botão, tamanho padrão (seção 3) |
| D2 | Minha conta › Logo e nome | Botão **"Salvar" com 512×90 px**, coral, o elemento mais gritante da página | Tamanho padrão, abaixo dos campos, à esquerda |
| D3 | Minha conta, fim | **"Sair" com 1.633×48 px**, de ponta a ponta. E já existe "Sair" no menu | Remover da página |
| D4 | Ajuda | "A ajuda não está disponível agora." O app pede `/ajuda/cliente.json` e recebe **404** (o arquivo está sob `/admin/`) | Corrigir o caminho. Se falhar de novo, não mostrar a frase de erro em 12 px: mostrar só o cartão de contato |
| D5 | Minha conta › Cores | Terceira opção: **"Otimiza — Verde, o visual de antes"**. Nome interno; o cliente nunca viu "antes" | Remover para o cliente. Ficam "Claro" e "Escuro" |
| D6 | Minha conta › Termo de risco | "O termo aparece aqui assim que a sua conta estiver liberada…", mas o Início marca "Aceitar o termo" como **feito** | Mostrar o termo aceito: data, quem aceitou e link para ler |
| D7 | Início e Plano | **"Em breve"** em Clientes retomados, Próximos passos marcados e Minha assinatura | Função desligada não aparece. Nunca escrever "Em breve" para quem está em teste |
| D8 | Plano › Uso da IA | Com 0 de 3.000, a barra aparece **inteira cinza-clara**: parece cheia | Trilho bem escuro, preenchimento coral; em 0, trilho vazio |
| D9 | Equipe › Convidar | E-mail inválido só ganha uma linha vermelha. Sem texto de erro, e "Convidar" fica apagado sem dizer por quê | Erro escrito sob o campo ("Confira o e-mail"). Botão sempre ativo; ao clicar com erro, aponta o campo |
| D10 | Minha conta › Trocar a senha | Senha nova com 3 caracteres não mostra erro (só a dica "Pelo menos 10 caracteres"); sem botão de mostrar a senha | Erro ao sair do campo; ícone de olho nos três campos |
| D11 | Início › Primeiros passos | Os passos são links, mas **parecem texto comum**; o 4º ("Fazer uma conversa de teste") não leva a lugar nenhum | Ver seção 4.1 |
| D12 | Todas | Título da aba só com o nome da tela ("Início"), sem a marca | "Início · Deu Retorno" |
| D13 | Todas | Rodapé "Deu Retorno" solto no meio da tela quando o conteúdo é curto | Fixar no fim da área de conteúdo ou no pé do menu lateral |

---

## 3. Regras gerais (valem para todas as telas)

### 3.1 Botões
É a causa do "exagerado" que você sentiu em Minha conta: o botão é filho direto da grade de três colunas e estica na largura e na altura.

| Regra | Valor |
|---|---|
| Altura | 40 px no desktop, 48 px no celular. Hoje é 48 px em todo lugar |
| Largura | A do texto mais 24 px de cada lado; mínimo 120 px, **máximo 320 px**. Largura cheia só no celular |
| Posição | Abaixo dos campos do cartão, alinhado à esquerda, 24 px de respiro. Nunca dentro da grade dos campos |
| Hierarquia | **Um** botão coral por tela (a ação que faz a clínica avançar). O resto é contorno; ação rara é link |
| Desabilitado | Evitar. Botão ativo que explica o que falta é melhor que botão apagado e mudo |
| Perigo | Sair, cancelar e apagar nunca em coral nem de largura cheia |
| Verbo | Diz o que acontece: "Salvar logo e nome", "Convidar pessoa", "Conectar WhatsApp". Não só "Salvar" |

### 3.2 Largura do conteúdo
Hoje o conteúdo vai de 209 a 1.555 px num monitor de 1920: linhas de texto de 1.300 px e um campo "Nome deste número" com **1.598 px**.

- Área de conteúdo com no máximo **960 px** nas telas de formulário (Minha conta, Equipe, Meu WhatsApp, Configurar a IA, Plano, Ajuda) e 1.200 px no Início e em Conversas.
- Campo de texto com no máximo 420 px; e-mail e nome com 320 px.
- Formulário em **uma coluna**. Três campos lado a lado (senha atual, nova, repetir) dificultam a leitura e são a origem do botão esticado.

### 3.3 Texto
- **Nada abaixo de 14 px.** Hoje as dicas, as referências dos números e os subtítulos de página estão em 12 px (subtítulo de Equipe, "Entra com:", "Período anterior", dicas de campo).
- Subtítulo de página em 16 px, logo abaixo do título, em todas as telas (hoje só Equipe e Ajuda têm, e em 12 px).
- Números com separador: "3.000", não "3000".

### 3.4 Formulários
- Erro escrito, sob o campo, ao sair dele. Só cor não basta.
- Rádio e caixa de seleção com 20 px e a linha inteira clicável. Hoje o rádio de Equipe tem **13 px**; o de Cores tem 24 px.
- Envio de arquivo: trocar o controle do navegador ("Escolher arquivo Nenhum arquivo escolhido") por um botão "Enviar logo" com miniatura e "Remover".
- Depois de salvar: confirmação curta junto ao botão.

### 3.5 Topo
A barra superior tem 46 px e só o nome da clínica. Falta quem está logado.
- Esquerda: logo (ou nome) da clínica.
- Direita: situação do WhatsApp (bolinha verde "Conectado" ou vermelha "Desconectado") e o nome da pessoa com um menu (Minha conta, Sair).

### 3.6 Menu lateral
Hoje são 11 itens na mesma lista, sem separação, e três deles não são telas (Fale com a gente abre o WhatsApp, Sair encerra).

Ordem proposta, em três blocos:

| Bloco | Itens |
|---|---|
| Dia a dia | Início · Conversas · Esperando você (com contador quando houver fila) |
| Ajustes | Configurar a IA · Meu WhatsApp · Equipe |
| Conta | Plano e pagamento · Minha conta · Ajuda |
| Pé do menu, separado | Fale com a gente (com ícone de "abre fora") · Sair |

"Fale com a gente" aparece hoje no menu, em Primeiros passos, em Plano, em Ajuda e em Minha conta. Deixar no menu, em Ajuda e nos erros; tirar o cartão "Precisa de ajuda?" de Minha conta.

---

## 4. Tela por tela

### 4.1 Início
**Hoje:** título; uma frase em negrito ("Configure o horário de atendimento para ver quantos clientes foram atendidos enquanto a clínica estava fechada."); seis cartões com 0, "—", 0, 0, "Em breve", "Em breve"; por último, Primeiros passos, com o botão "Dispensar".

**Problemas**
- A primeira coisa que a dona lê é uma ordem sem botão: a frase manda configurar o horário e não leva a lugar nenhum.
- Seis cartões vazios antes do que importa. "Período anterior: —" e "Período anterior: 0" não dizem nada a quem acabou de chegar.
- O único botão do cartão de passos é **"Dispensar"**: a ação mais visível é jogar fora a orientação.
- Os passos não têm cara de link nem de botão. O primeiro, "Aceitar o termo de risco da conexão", assusta.
- O seletor "7 dias / 30 dias" não serve para quem não tem dado.

**Como deve ficar enquanto faltar passo**
1. Saudação: **"Olá, {nome}. Faltam 3 passos para a IA começar a atender."**
2. Cartão único de passos, no topo, com barra de progresso "1 de 4":

| Passo | Texto | Apoio | Botão |
|---|---|---|---|
| 1 ✓ | Termo de uso do WhatsApp aceito | — | — |
| 2 | Conectar o WhatsApp da clínica | Leva 2 minutos. Tenha o celular da clínica em mãos | **Conectar agora** (coral) |
| 3 | Contar à IA como a clínica atende | Serviços, preços e horário. Já deixamos um modelo pronto | Revisar (contorno) |
| 4 | Fazer uma conversa de teste | Mande uma mensagem de outro celular e veja a IA responder | Como testar (contorno) |

   Só o próximo passo tem botão coral. "Dispensar" vira o link "Esconder estes passos", no rodapé do cartão, e só depois do passo 2.
3. Os números ficam fora da tela até a primeira conversa. No lugar: "Seus números aparecem aqui depois da primeira conversa."

**Com tudo feito**
- Destaque: o número de clientes atendidos com a clínica fechada. Se faltar o horário, cartão com botão "Definir horário".
- Quatro cartões (atendidas, tempo da primeira resposta, esperando você, passadas para a equipe). Retomados e próximos passos só com a função ligada.
- "Período anterior" vira comparação lida de relance: "▲ 4 a mais que na semana passada".

### 4.2 Conversas
**Hoje:** cinco filtros (Todas, IA respondendo, Com a equipe, Esperando você, Sem resposta automática) e "Nenhuma conversa por aqui. As conversas do WhatsApp da clínica aparecem aqui."

- Cinco filtros para zero conversas: esconder enquanto a lista estiver vazia.
- "Sem resposta automática" é enigmático. Trocar por **"IA pausada"**.
- Sem WhatsApp conectado, o estado vazio deveria dizer isso e oferecer o botão: "Conecte o WhatsApp da clínica para as conversas aparecerem aqui. [Conectar WhatsApp]". Com WhatsApp conectado e sem conversa: "Tudo certo. Assim que um cliente escrever, a conversa aparece aqui."
- Falta busca por nome ou telefone e contador em cada filtro ("Esperando você 2").

### 4.3 Esperando você
**Hoje:** "Ninguém esperando por você. Quando a IA passar uma conversa para a sua equipe, ela aparece aqui."

Está bem escrita. Ajustes: um ícone de "tudo em dia" para não parecer tela quebrada; subtítulo fixo "Clientes que a IA passou para a equipe e ainda não tiveram resposta."

### 4.4 Configurar a IA
**Hoje:** bloqueada: "Conecte o seu WhatsApp primeiro. A configuração vale para o número da clínica. [Meu WhatsApp]".

- **É o maior atrito do onboarding.** A dona quer deixar tudo pronto antes de conectar o número, e a tela não deixa. Liberar a edição das instruções, das informações e do horário sem número; conectar vira o último passo.
- Se o bloqueio ficar por limitação técnica: botão "Conectar WhatsApp" (verbo) em vez de "Meu WhatsApp" (nome de menu), e a frase "Primeiro conecte o WhatsApp da clínica; depois você ajusta como a IA responde."

### 4.5 Meu WhatsApp (antes de conectar)
**Hoje:** "Conectar o WhatsApp da clínica. Use o celular da clínica: o código aparece nesta tela." Campo "Nome deste número" (já preenchido, 1.598 px de largura) e botão "Conectar meu WhatsApp" colado no campo.

- É o momento de maior medo ("vão mexer no meu WhatsApp?") e a tela tem uma linha de explicação.
- "Nome deste número" é pergunta de sistema. Tirar: usar "WhatsApp da clínica" e deixar renomear depois.
- Proposta:
  - Título: **Conectar o WhatsApp da clínica**
  - Três passos numerados com ícone: "1. Pegue o celular da clínica" · "2. No WhatsApp, abra Aparelhos conectados › Conectar um aparelho" · "3. Aponte a câmera para o código que vai aparecer aqui"
  - Tranquilizador: "Você continua usando o WhatsApp no celular normalmente. Dá para desconectar quando quiser."
  - Botão coral **Mostrar o código**, com 16 px de respiro acima.
- Depois de conectado (lido no código): estado "Conectado desde…", botão "Reconectar". Acrescentar o número formatado e "Desconectar" como link discreto.

### 4.6 Equipe
**Hoje:** subtítulo em 12 px; cartão "Pessoas" com Cliente Teste, e-mail, "Último acesso: 28/11/2026", etiquetas "Responsável" e "Você"; cartão "Convidar uma pessoa" com Nome, E-mail e o rádio "O que a pessoa faz" em três colunas; botão "Convidar" de 517 px, apagado.

- Linha de pessoa: nome e etiquetas na mesma linha; e-mail abaixo; "Último acesso: hoje". Quando houver mais gente, ações à direita ("Desativar", "Mudar função").
- O formulário de convite ocupa mais espaço que a lista. Trocar pelo botão **"Convidar pessoa"** no topo do cartão Pessoas, que abre o formulário em uma coluna.
- Opções: "Recepção" e "Gestão" como dois cartões clicáveis, com a descrição em 14 px.
- Texto: a descrição diz "responde aos **pacientes**"; o resto do painel diz "clientes". Escolher um e usar em tudo. Sugiro "clientes" (serve para estética e para os próximos nichos).
- Subtítulo: "Quem pode usar o painel da clínica. Cada pessoa recebe um e-mail com uma senha provisória e escolhe a própria no primeiro acesso."
- Dizer o que acontece ao convidar: "Ela recebe um e-mail com o link de acesso."

### 4.7 Plano e pagamento
**Hoje:** "Uso da IA neste mês: 0 respostas da IA em novembro de 2026 de 3000 incluídas no seu plano"; "Minha assinatura — Assinatura: em breve…"; "Cancelar ou mudar a forma de pagamento — … fale com a gente. [Fale com a gente]" em coral.

- A tela não responde às três perguntas de quem está em teste: **em que dia do teste estou, quando começa a cobrar e quanto.** Primeiro cartão: "Teste grátis: dia 3 de 30. A primeira cobrança é em 28/12/2026, de R$ 297,00." (os dados existem no cadastro e no plano).
- "Assinatura: em breve": remover até a cobrança existir.
- O título de cartão "Cancelar ou mudar a forma de pagamento" põe **cancelar** em destaque, com botão coral embaixo. Trocar por "Precisa mudar algo no plano?" com um link "Fale com a gente".
- Uso: "**0 de 3.000** respostas da IA em novembro", com a barra corrigida (D8) e uma linha: "É mais do que uma clínica costuma usar; avisamos se chegar perto."

### 4.8 Ajuda
**Hoje:** fora do ar (D4); sobra "Ainda com dúvida? Fale com a gente pelo WhatsApp."

Com o conteúdo carregando: busca no topo; perguntas agrupadas na ordem do uso (Conectar o WhatsApp · Ensinar a IA · Responder um cliente · Equipe · Pagamento); vídeos de 1 minuto quando existirem; o cartão de contato no fim, com horário de atendimento ("Respondemos de segunda a sexta, das 9h às 18h").

### 4.9 Minha conta
**Hoje, nesta ordem:** identidade ("Cliente Teste — Entra com: e-mail"); Trocar a senha (três campos lado a lado); Logo e nome da clínica (com o "Salvar" gigante); Cores do painel (com o "Salvar cores" gigante); Termo de risco; Precisa de ajuda?; Sair de ponta a ponta.

- A página mistura **coisas da pessoa** (senha) com **coisas da clínica** (logo, nome, cores), que valem para todos. Separar em duas seções com título: "Seus dados" e "A clínica no painel". Se a recepção não pode mudar logo e cores, ela nem vê a segunda.
- Ordem proposta: Seus dados (nome, e-mail, botão "Trocar senha" que abre os campos) → A clínica no painel (logo, nome, cores) → Documentos (termos aceitos, com data e link).
- "Entra com: deuretorno@gmail.com" → "E-mail de acesso: …".
- Logo: "Sem logo: o topo mostra só o nome." e "Até 60 caracteres. Vazio usa o nome do cadastro." são frases de manual. Trocar por uma prévia ao vivo do topo do painel e a dica "PNG ou JPG, até 256 KB".
- Cores: dois cartões lado a lado ("Claro" e "Escuro"), aplicando na hora. A dica "A escolha vale para todas as pessoas da sua clínica." fica sob os cartões, não numa coluna vazia ao lado.
- Remover "Precisa de ajuda?" e "Sair" (seção 3.6).

---

## 5. Largura estreita (amostra em ~840 px)

- A barra inferior (Início, Conversas, Esperando você, Mais) entrou em 840 px. Nessa largura cabe o menu lateral; a troca para barra inferior deveria acontecer abaixo de ~720 px.
- Os cartões do Início ficaram em 4 + 2, com "Em breve" em corpo enorme na segunda linha.
- A conferir no celular: altura de toque de 48 px, o cartão de passos aparecendo sem rolar, o teclado não cobrindo o botão de enviar na conversa, e o que há atrás do "Mais".

---

## 6. Telas lidas no código (não vistas com dados)

**Conversa aberta.** Botões: "Eu respondo", "Devolver à IA", "Pausar a IA nesta conversa", "Ver mensagens anteriores", "Responder por aqui", "Apagar os dados do contato".
- Os rótulos estão bons. Cuidar da hierarquia: "Eu respondo" coral; "Devolver à IA" contorno; "Pausar a IA nesta conversa", bloquear e "Apagar os dados do contato" dentro de um menu "Mais opções", longe do campo de resposta.
- "O que aconteceu" (linha do tempo) recolhido por padrão.
- A confirmação de apagar ("digite os últimos números do telefone") é boa prática; manter.

**Configurar a IA (com número).** Quatro passos: Como a IA responde · O que a IA sabe (Instruções, Informações da clínica) · Horário de atendimento · Mensagens e avisos.
- "Instruções para a IA — Como ela deve falar e o que nunca deve fazer" e "Informações da clínica — Serviços, preços e perguntas frequentes": bons. Acrescentar um exemplo preenchido como texto-fantasma.
- "Avisar quando um cliente esperar (minutos)" → "Avisar a equipe se um cliente esperar mais de __ minutos".
- "Fuso horário": esconder (Brasília por padrão), com um link "Mudar fuso".
- "Mensagem ao passar para a equipe (obrigatória)" → "O que o cliente lê quando a IA chama alguém da equipe".

---

## 7. Vocabulário

| Hoje | Trocar por | Por quê |
|---|---|---|
| Termo de risco da conexão | Termo de uso do WhatsApp | "Risco" na primeira tela espanta. O conteúdo do termo não muda |
| Sem resposta automática | IA pausada | Diz o estado em duas palavras |
| Dispensar | Esconder estes passos | "Dispensar" soa definitivo |
| Passadas para a equipe | Conversas que a IA passou para a equipe | Sem contexto, "passadas" não se entende |
| Nome deste número | (remover) | Pergunta de sistema |
| Entra com: | E-mail de acesso: | Frase incompleta |
| pacientes / clientes | clientes, em tudo | Hoje as duas convivem |
| Em breve | (não mostrar) | Promessa em produto pago |
| Otimiza | (remover) | Nome interno |
| Meu WhatsApp (botão) | Conectar WhatsApp | Botão é verbo |
| Salvar | Salvar logo e nome | Diz o que salva |

---

## 8. Ordem de execução

1. **Defeitos D1 a D13** (meio dia): tudo o que parece quebrado.
2. **Regras de botão, largura e texto** (seção 3.1 a 3.4), aplicadas no CSS do painel do cliente: resolve Minha conta, Equipe e Meu WhatsApp de uma vez.
3. **Início com os passos no topo** (4.1) e **Meu WhatsApp explicado** (4.5): é o caminho da primeira clínica.
4. **Plano com os dados do teste** (4.7) e **Configurar a IA liberada antes do número** (4.4).
5. **Topo, menu em blocos e Minha conta reorganizada** (3.5, 3.6, 4.9).
6. Vocabulário (seção 7) junto com cada tela tocada.

Antes do item 5, conferir no celular da Ju: é onde a dona da clínica vai abrir.
