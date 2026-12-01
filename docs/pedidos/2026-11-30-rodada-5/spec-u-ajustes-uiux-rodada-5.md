# Spec U — Ajustes de UI/UX da rodada 5 (painel da equipe e painel do cliente)

> Pedido do dono colado na sessão de 30/11/2026. Texto original, sem edição. A letra U já está em uso
> (`docs/specs/u-ajustes-lancamento.md`): a spec de implementação será `docs/specs/u5-ajustes-uiux-rodada-5.md`,
> mantendo a numeração U1..U27.

Escrita em 30/11/2026 a partir da vistoria do mesmo dia (dossiê dossie-uiux-rodada-5-admin-e-ver-como-2026-11-30).

## Como ler esta spec

Cada item descreve o que se vê hoje, como deve ficar e como conferir. Eu vi as telas pelo navegador, não o código: antes de corrigir, ache a causa e diga qual era no PR.
A vistoria foi em 1920 px de largura, com o tema "Deu Retorno escuro" no painel do cliente e o claro no da equipe. Toda correção de layout vale para os três temas e para o celular (390 px).
Um PR por lote, na ordem abaixo. Cada PR escreve a sua entrada em Atualizações, como de costume.
Onde houver "levantar e propor", não escreva código: entregue o levantamento e espere o Abner.

## Fora desta spec (não mexer)

- Tela Ajuda do cliente (/admin/cliente/ajuda): os textos "Texto de exemplo:" e os links de vídeo ficam como estão. O Abner está gravando os vídeos e resolve isso depois.
- Criação de assinatura na aprovação (já é a spec B).
- Fusão dos cadastros "Usuários" e "Membros da equipe" (só o levantamento, item U24).

## Lote 1 — O que o cliente vê quebrado

### U1. Barra "Voltar / Continuar" do Configurar a IA cobre o conteúdo

Hoje: em /admin/cliente/configurar, na primeira configuração, a barra com "Voltar" e "Continuar" fica presa no meio da área visível e passa por cima do formulário. No passo 1 ela tapa a terceira opção de "Como a IA responde"; no passo 2 fica em cima dos campos de "Sobre o seu negócio". No fim da página ela aparece no lugar certo.
Deve ficar: barra presa ao rodapé da área de conteúdo, com fundo sólido do tema, sem nada visível atrás, e o formulário com espaço embaixo igual à altura da barra.
Conferir: nos passos 1 a 4, em 1920×900, 1366×768 e 390×844, nenhum campo ou opção fica sob a barra em nenhuma posição da rolagem.

### U2. Trocar de página não volta a rolagem ao topo

Hoje: no painel do cliente, ao sair de uma página rolada e abrir outra pelo menu, a nova abre no meio (visto em Meu WhatsApp, Minha conta, Indicadores e ao entrar em modo edição).
Deve ficar: toda navegação para outra rota abre no topo. Voltar pelo navegador pode restaurar a posição anterior. Vale também para o painel da equipe.
Conferir: rolar o Início até o fim, clicar em cada item do menu: todos abrem com o título visível.

### U3. Passos da primeira configuração parecem abas clicáveis

Hoje: na primeira configuração, "Como responde", "O que a IA sabe", "Horário" e "Mensagens" aparecem como abas. As que ainda não chegaram não respondem; o clique só leva a tela ao topo. Acima do cartão há também "Passo 1 de 4".
Deve ficar: enquanto a primeira configuração não terminou, mostrar um indicador de passos (1 · 2 · 3 · 4, com o nome de cada um), sem aparência nem cursor de aba; passos já feitos são clicáveis, os futuros não. Tirar o "Passo N de M" repetido. Depois do primeiro salvar completo, voltam as abas livres, como já é.
Conferir: com uma conta nova, clicar num passo futuro não faz nada e não move a rolagem; leitor de tela anuncia o passo atual.

## Lote 2 — Um estado só para "a IA responde?" e "o WhatsApp está conectado?"

### U4. Estado da IA calculado num lugar só

Hoje (mesma conta, mesmo momento):

- Início, checklist: "A IA já sabe como você atende: feito".
- Conversa: selo "IA respondendo" e "IA responde esta conversa: Sim".
- Configurar a IA: "IA pausada neste número" marcado.
- WhatsApp e IA: "Não: modo Desligado" (duas vezes na aba Resumo).
- Configurar a IA, passo 2: "Sem 'Serviços e preços' salvos a IA não responde."

Deve ficar: uma função no servidor responde, por número, "a IA responde agora?" com o motivo quando a resposta é não, nesta ordem: número desconectado, modo pausado, falta "Serviços e preços", fora do horário (quando o modo é só fora do horário), limite atingido. Todas as telas leem dela:

- Início: o passo do checklist só fica "feito" quando a resposta é sim; se não, mostra o motivo e o botão que resolve.
- Conversa e lista de conversas: o selo "IA respondendo" só aparece quando o número deixa e a conversa deixa. Se a conversa está em "Sim" e o número não deixa, o selo diz "IA pausada neste número".
- Meu WhatsApp e WhatsApp e IA: a mesma frase, uma vez por tela.

Conferir: teste automatizado da função com cada motivo; nas cinco telas acima, a frase é a mesma para a mesma conta.

### U5. Estado do WhatsApp com o nome do número

Hoje: o topo do painel do cliente diz "WhatsApp: Conectando…" em amarelo com o número principal conectado; o que está fora é o segundo número. Esse segundo número mostra a etiqueta "Conectando" e, embaixo, "Sessão encerrada no celular: leia o QR de novo". O checklist do Início diz "WhatsApp conectado: feito".
Deve ficar:

- Etiqueta do número conforme o estado real: "Conectado", "Conectando" (só enquanto o QR está em leitura) ou "Desconectado" (sessão encerrada, pede QR).
- Selo do topo: com todos conectados, "WhatsApp conectado"; se algum não está, "<apelido> desconectado" (ou "2 números desconectados"), levando a Meu WhatsApp.
- Checklist: "feito" quando pelo menos o número principal está conectado; se outro número caiu, o aviso aparece fora do checklist.
- Número sempre formatado para leitura, por exemplo (85) 8466-2609, em Meu WhatsApp, Conexão e Técnico. Nunca 5585… cru nem …@s.whatsapp.net.

Conferir: com um número conectado e outro com sessão encerrada, topo, Meu WhatsApp e Início contam a mesma história.

## Lote 3 — "Ver como"

### U6. Recarregar a página derruba o acesso

Hoje: dentro do "Ver como" (leitura ou edição), F5 ou abrir um endereço direto leva a "Acesso encerrado. Feche esta aba", em tema claro e com um menu de dois itens. O acesso ainda não tinha expirado.
Deve ficar: o acesso continua valendo até a hora de expirar ou até "Encerrar". O identificador do acesso fica guardado só naquela aba (sessionStorage, nunca localStorage) e o servidor continua conferindo validade e expiração a cada pedido. A tela de acesso encerrado usa o tema do cliente e tem o botão "Voltar à ficha do cliente".
Conferir: abrir o "Ver como", passar a editar, recarregar: a faixa de edição continua, com a mesma hora de encerramento. Depois de "Encerrar" ou da expiração, recarregar mostra a tela de encerrado. Outra aba do navegador não herda o acesso.

### U7. Cada aba da ficha abre um acesso novo

Hoje: na ficha do cliente, abrir Qualidade da IA, Conversas, Indicadores, Envio em massa ou Técnico cria, a cada clique, um acesso "só ver" que fica "aberto". Em dois minutos foram 5 abertos; "Acessos da equipe" tinha 20 linhas quase iguais.
Deve ficar: um acesso de leitura por visita à ficha, reaproveitado entre as abas enquanto válido e encerrado ao sair da ficha ou ao expirar. Em "Acessos da equipe", agrupar aberturas seguidas da mesma pessoa e do mesmo tipo ("30/11, 07:29 a 07:42 · Administrador · só ver · 12 aberturas"). A auditoria do cliente continua registrando a abertura e o encerramento.
Conferir: percorrer as sete abas gera um registro de acesso; sair da ficha deixa zero acessos "aberto".

### U8. Faixa do "Ver como"

- "Passar a editar" hoje abre o formulário de motivo empurrando a página inteira para baixo, e a caixa do motivo não tem borda. Passa a ser uma janela sobreposta, com a caixa visível, foco no campo e Esc para cancelar.
- O menu do usuário, dentro do "Ver como", mostra "Administrador" e o item "Sair", que encerra a sessão da equipe inteira. Esconder "Sair" enquanto o "Ver como" está aberto; a saída é "Encerrar".
- Em Minha conta, "Seus dados" mostra "Administrador". No "Ver como", mostrar os dados do responsável da conta, que é o que o cliente vê.

## Lote 4 — Números que não batem

Regra do lote: cada indicador tem uma consulta no servidor, com a definição escrita em comentário e em "Como os números são contados". Toda tela que mostra o indicador usa essa consulta. No PR, diga a causa de cada diferença abaixo.

### U9. "Esperando a equipe"

Hoje: a mesma cliente aparece com 3 na lista de Clientes, na ficha e em Indicadores, e com 1 no painel dela (menu, Início e Esperando você) e na fila geral. A conta de demonstração tem 10 "sem resposta agora" na Visão geral e não aparece na fila "Esperando a equipe (todos os clientes)".
Deve ficar: uma definição (conversa passada para a equipe, pela IA ou pelo sistema, sem resposta da equipe desde então) usada em todos esses lugares. "Sem resposta agora" da Visão geral é outro indicador (última mensagem é do contato); deixar a diferença escrita na ajuda dos dois e, se a demonstração fica de fora da fila geral de propósito, dizer isso na tela.

### U10. Início do cliente

- "23 clientes foram atendidos fora do horário" com 7 conversas atendidas no mesmo período. O destaque conta conversas, no mesmo período e com o mesmo filtro de número dos cartões, e nunca passa de "Conversas atendidas".
- "7 a mais que no período anterior" ao lado de "Sem período anterior para comparar". Quando não há período anterior, os dois cartões dizem "Sem período anterior para comparar".

### U11. Tempo da primeira resposta

Hoje: 1 min 16 s no Início; 10 a 11 min em Indicadores ("Por atendente" e "Espera pela equipe depois que a IA passa"). São medidas diferentes com nomes parecidos.
Deve ficar: nomes que dizem o que medem. "Primeira resposta (IA ou equipe)" e "Espera pela equipe depois da passagem". O Início mostra a primeira e deixa claro que inclui a IA.

### U12. Indicadores do cliente

- "Passadas para a equipe: 11" com 7 conversas: o cartão conta passagens. Mostrar "11 passagens em 5 conversas".
- "Resolvidas pela IA sozinha: 0%" e, na tabela por dia, "Pela IA: 2". Usar a mesma regra nos dois, ou renomear a coluna para o que ela conta.
- "Por atendente: Sem identificação": dizer "Pelo celular (sem identificar a pessoa)".

### U13. Ficha do cliente

- O cartão "Próximo passo da equipe: aplicar o modelo de estética e colar os serviços" aparece para uma conta que já tem instruções e base preenchidas. O cartão só aparece quando as instruções e a base estão vazias ou iguais ao modelo; se "Serviços e preços" está vazio, o passo é "Preencher Serviços e preços".
- O topo mostra o telefone do responsável e, em Dados cadastrais, "Telefone do responsável: —". Uma fonte só.

## Lote 5 — A IA num lugar só e o vocabulário

### U14. Levantar e propor: onde se escreve o que a IA sabe (sem código)

Hoje: o mesmo conteúdo é editado em três lugares, com nomes e limites diferentes:

- Configurar a IA (cliente): "Instruções para a IA" (4.000) e cinco seções de 5.000 (Serviços e preços, Perguntas frequentes, Endereço, Formas de pagamento, Outras informações).
- WhatsApp e IA › Quem responde (equipe): "Instruções" (4.000) e "Base de conhecimento" (30.000).
- IA (avançado), na ficha.

O texto que a equipe vê como "Base de conhecimento" aparece para o cliente inteiro dentro de "Outras informações". Resultado: "Serviços e preços" fica vazio, e a IA não responde, mesmo com os serviços escritos na base.

Entregar: um documento curto com (1) onde cada campo é gravado e quem lê o quê, (2) o que acontece com as contas que têm a base antiga num bloco só, e (3) a proposta. Ponto de partida: as seções do cliente são a fonte; em Quem responde a equipe vê o resultado montado, só leitura, com "Editar em Configurar a IA"; IA (avançado) fica com o que é só da equipe (modelo do segmento, versão, prévia). Para as contas com base antiga, um aviso na ficha: "Base em bloco único: distribuir nas seções". Não implementar antes da resposta do Abner.

### U15. Vocabulário

Um termo por ideia, em todas as telas do cliente e nas telas da equipe que o cliente alcança pelo "Ver como":

| Hoje | Passa a ser |
|---|---|
| "IA pausada", "Desligado (só registra)", "modo Desligado" | "IA pausada" |
| "colaborador", "atendente", "pessoa" | "equipe" (ou "alguém da equipe") |
| "a empresa" querendo dizer o sistema da IA ("pedir a resposta à empresa") | "a IA" |
| "IA na nuvem", "fora da empresa", "Padrão da instalação" | "IA", texto direto sobre onde as mensagens são processadas, "Modelo padrão" |
| "Ouvido: Ativo" | "Recebendo mensagens: sim" |
| "atend-c4-1" (nome da instância) | só na aba Técnico |
| "Nome do fuso (IANA), como America/Sao_Paulo" | tirar a frase; a lista já basta |
| Custo em US$ | em reais, com a mesma cotação da ficha |
| Quadro "Como ler esta tela" com "(substitui 'Status')" e "(substitui 'Celular')" | tirar as notas entre parênteses |

Os modelos de nicho e os termos jurídicos não entram nesta troca.

## Lote 6 — Conversa

### U16. Conversa aberta no formato de chat

Hoje (/admin/cliente/conversas/:id): o cartão "Configurar esta conversa" (apelido, IA responde sim/não, situação) ocupa a primeira tela; as mensagens começam abaixo da dobra; a conversa abre na mensagem mais antiga; "Responder por aqui" e "Enviar" ficam no fim da página, depois de toda a rolagem; cada bolha repete "Cliente" ou "Equipe". Deve ficar:

- Cabeçalho fixo com nome ou número, selo de estado (U4), "Eu respondo" e "Opções da conversa". O cartão de configuração abre por esse botão, recolhido por padrão.
- Área de mensagens com rolagem própria, abrindo na última mensagem.
- Campo de resposta fixo embaixo, com o aviso "Ao responder, a IA para de responder esta conversa".
- Rótulo de autor só quando muda quem fala; mensagens da IA sempre marcadas como "IA".
- Em "Mais opções", "Apagar os dados do contato" separado por linha e com confirmação que mostra o nome do contato.
- "O que aconteceu" abre mostrando os dois últimos eventos.

Conferir: numa conversa com 40 mensagens, em 1366×768 e 390×844, a última mensagem e o campo de resposta aparecem sem rolar.

### U17. Lista de conversas do cliente

- Busca por nome ou número (a versão da equipe já tem).
- Marca de não lida e, com o filtro de número em "Todos", o apelido do número em cada linha.
- Uma linha por conversa (nome, trecho da última mensagem, hora, selo), no lugar dos cartões altos.

## Lote 7 — Acabamento do painel do cliente

### U18. Largura

Início e Conversas usam cerca de 980 px, a conversa aberta 780 px, WhatsApp e IA e Indicadores a largura toda; em 1920 px metade da tela fica vazia à direita. Uma largura máxima só para o conteúdo, centralizada na área ao lado do menu; tabelas largas podem passar dela.

### U19. Configurar a IA

- Opções de "Como a IA responde": título ao lado do círculo de escolha (hoje fica alinhado à direita), descrição embaixo, o cartão inteiro clicável.
- "Instruções para a IA" e as seções: caixa que cresce com o texto, sem prender a rolagem do mouse dentro dela.
- Os exemplos em cinza vêm do modelo do segmento da conta, não fixos em estética.

### U20. Meu WhatsApp e WhatsApp e IA

- Um botão principal (laranja) por tela; os demais com contorno. Hoje há cinco laranja em Meu WhatsApp. "Abrir todas as abas: <número>" vira um link por número, dentro do cartão de cada número.
- O resumo "A IA está respondendo neste número?" aparece uma vez por tela (hoje se repete no topo das 7 abas e de novo dentro da aba Resumo).
- Contatos: os dois formulários com o mesmo estilo de campo e o mesmo formato de número no exemplo.
- Estados vazios: trocar a ilustração do boneco de verde com crachá por um estado vazio na marca (ícone e texto).
- Horário: o botão "Seg a sex, 08:00–18:00" passa a "Preencher: seg a sex, 8h às 18h".

### U21. Plano, conta, equipe, indicadores, início

- Plano e pagamento, sem assinatura: dizer isso ("Seu plano ainda não foi ativado. Fale com a gente.") no lugar de esconder o bloco. "Faltam dados para a sua nota fiscal" ganha o link "Completar em Minha conta".
- Minha conta: ao lado de "Faltam: papel, telefone de contato" e "Faltam: CEP, rua…", o botão "Completar". Conferir se o "Editar" existe para o cliente logado; pelo "Ver como" em edição não apareceu.
- Equipe: não oferecer "Desativar" para a única pessoa responsável da conta. "Ainda não entrou" só para quem nunca entrou de fato.
- Indicadores: os quatro números em grade, como no Início, não um por linha na largura toda.
- Início: no checklist, o passo que falta vem primeiro.

## Lote 8 — Painel da equipe

### U22. Painel antigo pisca ao carregar

Hoje: em toda carga de página da equipe, por 1 a 2 segundos aparecem a marca "Assistente" em verde, o menu antigo ("Conversas, Números, Documentação"), fundo cinza, botões verdes e "Consultando status…".
Deve ficar: marca, tema e menu certos desde o primeiro desenho (tema aplicado antes de o aplicativo subir e menu só depois de saber o papel de quem entrou), ou uma tela de carregamento neutra.
Conferir: recarregar com a rede em "3G lento": em nenhum quadro aparece "Assistente" ou o menu antigo.

### U23. Visão geral rola além do fim

Em /admin/atendimento/indicadores, a página rola por mais de uma tela vazia depois do último cartão, e o topo e o menu somem. A rolagem termina no fim do conteúdo e o topo fica fixo.

### U24. Menu

- "Esperando a equipe (todos os clientes)" passa a "Esperando a equipe" (uma linha), com contador; "Cadastros" também com contador dos que esperam.
- "Documentação", "Logs" e "Auditoria" num grupo "Sistema", recolhido por padrão. "Conversas (técnico)" entra nesse grupo e o grupo "Deu Retorno (demonstração)", que ficou com um item só, some.
- Levantar, sem implementar: o que seria preciso para juntar "Usuários" (cadastro antigo) e "Membros da equipe".

### U25. Clientes

- "Novo cliente" como botão principal de verdade (hoje, num marrom apagado, parece desabilitado); "Registrar aceite" com contorno na cor da marca.
- "Ficha" e "Ver como" lado a lado, alinhados, sem aumentar a altura da linha.
- Selos "Dados incompletos" e "Sem assinatura" numa linha só. "Sem assinatura" com destaque de alerta: é o que pede ação da equipe.
- "Situação" junto de "Buscar" e "Ordenar por".

### U26. Ficha do cliente

- A aba aberta fica marcada (hoje as sete são iguais), com aria-current.
- Aba "WhatsApp e IA": o clique na aba já leva à página do número (hoje abre um cartão com um botão).
- Um título por tela: tirar "Visão geral" sob "Indicadores" e o segundo "Envio em massa".
- Um formato só para o aviso de só leitura (faixa com "Passar a editar"), em todas as abas.
- Cartão "Conta" na largura dos outros, sem quebrar rótulos ("Razão social", "Aprovado em"); "Respostas do cadastro" uma vez só na primeira tela; "Situação" em etiqueta, como na lista.

### U27. Outras telas da equipe

- Planos e preços: histórico de preços em tabela (periodicidade, valor, desde, vale para, motivo); "Preço novo" recolhido atrás de um botão; "Desligar o plano" no fim do cartão, com confirmação; o identificador estetica-essencial em texto pequeno, fora do título.
- Auditoria: ação em português com o nome do cliente ("Mudou o acesso de <cliente>: Números de WhatsApp"); a rota fica em "Detalhes técnicos".
- Configurações da IA: datas como "29/11/2026 14:58", no fuso de Brasília.
- Tirar a barrinha de rolagem que sobra ao lado das abas (Configurações da IA, Documentação, Configurar a IA, WhatsApp e IA).
- "Conversas (técnico)": o título da página igual ao do menu.
- Visão geral: cores do gráfico pela paleta do tema; "Pela IA" não usa a cor de erro.
- Prévia dos avisos de cobrança: a explicação da tela embaixo do título, não no canto direito.

## Ordem e entrega

1. Lote 1 (U1 a U3).
2. Lote 2 (U4 e U5).
3. Lote 3 (U6 a U8).
4. Lote 4 (U9 a U13).
5. U14: só o levantamento. U15 pode ir junto com o lote 6.
6. Lote 6 (U16 e U17).
7. Lotes 7 e 8.

Em cada PR: a causa do que foi corrigido, capturas de antes e depois nos temas claro e escuro e em 390 px, e a entrada em Atualizações. Nenhum PR desta spec altera a tela Ajuda.
