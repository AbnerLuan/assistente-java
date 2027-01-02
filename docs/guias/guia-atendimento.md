# Guia do atendimento

## O que é

É um atendimento com inteligência artificial que trabalha junto com a equipe, nos próprios celulares corporativos dos atendentes. Cada celular é ligado ao sistema como um aparelho conectado, do mesmo jeito que o WhatsApp Web: o atendente continua usando o WhatsApp no celular normalmente, e tudo o que chega e sai passa também pelo sistema.

Quando um cliente escreve, o sistema pode pedir a resposta ao sistema da empresa (a "IA") e enviá-la ao cliente, ou só registrar a conversa, conforme o modo escolhido para cada número. Quando a IA não resolve, a conversa passa para um atendente, e a equipe é avisada num grupo do WhatsApp.

Quem escreve as respostas é o sistema da empresa: é ele que confere quem é o cliente, cuida da segurança e guarda o próprio histórico. O atendimento manda a ele as mensagens recentes da conversa e recebe de volta o que fazer: responder, não responder ou passar para um atendente.

Cada conversa é de um cliente com um número. Se o mesmo cliente falar com dois atendentes, são duas conversas separadas, e o que se diz em uma não aparece na outra.

## O painel

O painel é uma página no navegador para acompanhar e configurar o atendimento.

| Tela | Para que serve |
| --- | --- |
| Visão geral | Como o atendimento está indo: conversas atendidas, quanto a IA resolveu, tempos de resposta, transferências, o movimento por dia e hora, cada colaborador, quem está sem resposta agora e a saúde do sistema. É a primeira tela para quem tem acesso a ela |
| Atendimento | A lista das conversas, com o estado de cada uma. Abrindo uma conversa, dá para ler o histórico, ver as respostas da IA e os eventos, passar a conversa para a IA ou para o atendente, silenciar, bloquear o contato e apagar os dados do cliente |
| Aguardando atendente | Os clientes que foram passados para um atendente e ainda não tiveram resposta, a espera mais longa primeiro |
| Envio em massa | Para quem tem a função "Envio em massa": os envios da mesma mensagem a uma lista de telefones, o andamento de cada um e o botão para criar outro |
| Modo sombra | O que a empresa responderia a cada cliente, ao lado do que o atendente respondeu, para avaliar antes de ligar a IA |
| Configuração do número | O modo, os tempos, o horário comercial, o grupo de avisos e os contatos bloqueados de cada número (pelo ícone de engrenagem na lista, depois de escolher o número) |
| Números | Os celulares conectados, o estado de cada um e o botão para conectar um novo |

Em toda tela, o ícone de interrogação ao lado de um campo explica o que ele faz, e os blocos "Como funciona" (fechados até você abrir) resumem as regras daquela parte.

## Visão geral

A tela Visão geral mostra, numa página só, como o atendimento está indo. Tudo é calculado do que o sistema já registra: nada novo é gravado.

No topo, escolha o período (hoje, 7 dias, 30 dias ou um período personalizado de até 90 dias) e o número (todos ou um). O período e o número ficam no endereço da página, então dá para mandar o link para alguém. Exportar CSV baixa uma linha por dia e por número, pronta para abrir no Excel; o arquivo não traz telefones de clientes.

| Indicador | O que conta |
| --- | --- |
| Conversas atendidas | Conversas em que o cliente mandou pelo menos uma mensagem no período |
| Resolvidas pela IA | Das conversas dos números com a IA respondendo, as que tiveram resposta da IA sem passar para o colaborador e sem mensagem dele no período. Números em Desligado ou Sombra ficam fora da conta |
| Primeira resposta | Mediana do tempo entre a primeira mensagem de cada rodada do cliente e a resposta, da IA ou do colaborador |
| Espera depois da transferência | Mediana do tempo entre a IA passar a conversa para o colaborador e a primeira mensagem dele |
| Sem resposta agora | Clientes sem resposta há mais de 15 minutos: a última mensagem é deles (sem pedido à IA em andamento), ou a IA passou a conversa para o colaborador e ele ainda não escreveu. Conversas silenciadas e contatos bloqueados ficam de fora |

**Esperando a equipe** e **Sem resposta agora** são números diferentes. Esperando a equipe é a conversa que a IA ou o sistema passou para a equipe e que a equipe ainda não respondeu (contatos da lista "IA não responde" e bloqueados ficam de fora); é o mesmo número do menu, do Início do cliente, da fila geral e da lista de Clientes. Sem resposta agora é a conversa cuja última mensagem é do cliente há mais de 15 minutos, esteja ou não com a equipe. A fila geral só conta passagens, por isso uma conta com conversas paradas na última mensagem do cliente e nenhuma passagem (como a demonstração) aparece com "sem resposta" e fora da fila.

No Início do cliente, o destaque "fora do horário" conta **conversas** atendidas fora do horário (nunca mais que "Conversas atendidas", no mesmo período e número); a Visão geral da equipe conta **rodadas**. "Passadas para a equipe" conta passagens, e o cartão diz em quantas conversas. A comparação com o período anterior só existe quando ele teve alguma conversa. A coluna "Respondidas pela IA" do dia conta as conversas em que a IA respondeu, mesmo as que depois passaram; "Resolvidas pela IA sozinha" só conta as que não passaram.

Uma **rodada** são as mensagens seguidas do cliente até a próxima resposta, da IA ou do colaborador. A rodada sem resposta conta como sem resposta, menos quando o sistema da empresa decidiu não responder. Os tempos aparecem em **mediana** (metade foi mais rápida) e **p90** (9 em cada 10 foram mais rápidas), nunca em média, para os casos ruins não sumirem na conta.

Cada número de destaque compara com o mesmo número de dias logo antes do período ("+12% que os 7 dias anteriores"). Abaixo vêm as conversas por dia (a parte respondida pela IA e a do colaborador), as transferências por motivo, o mapa das mensagens por dia da semana e hora, a tabela por colaborador (clique no título de uma coluna para ordenar), a lista de quem está sem resposta agora (cada linha abre a conversa) e a saúde do sistema: números conectados, falhas e tempo de resposta do sistema da empresa e a avaliação das sugestões do modo sombra. A lista de quem está sem resposta e a saúde se atualizam sozinhas a cada minuto; o resto, ao trocar o filtro ou no botão Atualizar.

O sistema não guarda quando o modo de um número mudou: a IA conta como ligada nos dias em que o número teve pedido real ao sistema da empresa (e hoje, se o modo atual é com IA).

## Modos do número

Cada número tem um modo, que vale para todas as conversas dele. Em qualquer modo, a IA só fala numa conversa que está no estado IA (veja Estados da conversa).

| Modo | O que acontece |
| --- | --- |
| Desligado | Só registra as mensagens do cliente e do atendente. Nada é enviado. É o modo de todo número novo |
| Sombra | As mensagens seguidas do cliente viram um pedido só ao sistema da empresa, e a resposta que ele daria aparece na tela Modo sombra. Nada é enviado ao cliente |
| IA primeiro | A IA responde depois de juntar as mensagens seguidas do cliente (8 segundos de espera, por padrão) |
| Atendente primeiro | A IA espera uma carência (2 minutos, por padrão). Se o atendente responder nesse tempo, ela não fala |
| Só fora do horário | Fora do horário comercial, funciona como IA primeiro. Dentro do horário, a IA não fala |

O sombra e os modos com IA só ficam disponíveis quando o endereço do sistema da empresa está configurado no servidor (peça a quem administra). A credencial de acesso, quando a empresa definir, é outra configuração do servidor. Nenhuma das duas aparece no painel.

O horário comercial é configurado por dia da semana, em faixas (por exemplo, 08:00 até 12:00 e 13:00 até 18:00), com o fuso do número e os feriados, que ficam fora do horário o dia todo. Dia sem faixa fica fora do horário. A faixa inclui o horário de início e exclui o de fim.

## Estados da conversa

| Estado | O que significa |
| --- | --- |
| IA | A IA pode responder, conforme o modo do número |
| Atendente | Um atendente está cuidando da conversa; a IA não responde |
| Silenciada | A IA nunca responde a este contato (um colega, um fornecedor, um contato bloqueado) |

O estado aparece ao lado de cada conversa na lista, e dá para filtrar a lista por ele.

## Quando a IA para e volta

- **Qualquer mensagem do atendente** pelo celular passa a conversa para o atendente, e a IA para de responder.
- **A conversa volta para a IA** quando o atendente fica um tempo sem escrever (30 minutos, por padrão). Esse tempo é conferido na próxima mensagem do cliente: é ela que a IA responde. Enquanto o cliente está aguardando um atendente por transferência, esse tempo não devolve a conversa.
- **Para devolver antes**, use Devolver à IA na conversa, no painel, ou o comando `#ia` no celular (veja Comandos no celular). Devolver não envia nada na hora: a IA responde a partir da próxima mensagem do cliente.
- **Para a IA nunca mais falar com um contato**, silencie a conversa no painel, mande `#silenciar` no celular ou bloqueie o contato. Bloquear vale para aquele número inteiro, até alguém desbloquear; ao desbloquear, a conversa fica com o atendente, nunca volta direto para a IA.

Os tempos ficam na Configuração do número, em IA respondendo.

## Transferência para um atendente

A conversa passa para um atendente, com o cliente marcado como aguardando, quando:

| Motivo | O cliente recebe mensagem? |
| --- | --- |
| O sistema da empresa pede a transferência | Sim: a mensagem da empresa ou, se ela não mandar, a mensagem de transferência configurada no número |
| A IA na nuvem passa a conversa | Sim, a mensagem de transferência do número. Em pergunta de saúde, a frase da IA dizendo que vai verificar e retornar |
| O sistema da empresa falhou duas vezes seguidas na mesma conversa | Sim, a mensagem de transferência do número |
| A IA já respondeu demais na conversa em 24 horas, sem nenhuma mensagem do atendente (12 respostas, por padrão; até três mensagens seguidas contam como uma) | Sim, a mensagem de transferência do número |
| O número atingiu o limite de mensagens da IA por hora (100, por padrão em número novo, somando as conversas do número) | Não |
| O cliente não tem telefone identificado no WhatsApp | Não |
| Só com a IA na nuvem: a conversa atingiu o limite de custo do dia | Sim, a mensagem de transferência do número |

Na transferência, a equipe recebe um aviso no grupo interno dos atendentes, com o número, o cliente, o motivo e a última mensagem dele. Se ninguém responder, o grupo é avisado de novo depois do tempo configurado (10 minutos, por padrão) e do dobro desse tempo: no máximo 3 avisos por transferência. Sem grupo configurado, o cliente só aparece na tela Aguardando atendente.

O celular do número precisa estar no grupo interno. Escolha o grupo na Configuração do número, em Avisos à equipe (Buscar grupos do WhatsApp lista os grupos de que o número participa).

## Aguardando atendente

A tela mostra os clientes que foram passados para um atendente e ainda não tiveram resposta, com há quanto tempo esperam, o motivo e quantos realertas já saíram. O contador ao lado do menu mostra quantos são.

O cliente sai da fila quando:

- um atendente escreve para ele pelo celular;
- alguém silencia a conversa ou bloqueia o contato;
- alguém devolve a conversa à IA, no painel ou com `#ia`.

O tempo sem o atendente não tira ninguém da fila.

## Sugestões da IA

O modo sombra serve para avaliar a IA antes de deixá-la falar com os clientes. Nele, as mensagens seguidas do cliente viram um pedido só ao sistema da empresa (o sistema espera alguns segundos depois da última, 8 por padrão), como se a IA fosse responder, mas nada é enviado: o atendente continua atendendo pelo celular como sempre. Conversa silenciada não gera pedido; conversa com o atendente gera, para comparar com o que ele respondeu.

Na tela Modo sombra, cada sugestão aparece em três colunas: o que o cliente escreveu, o que a empresa faria e o que o atendente respondeu de verdade. Marque cada sugestão como boa, aceitável ou ruim, com uma nota se quiser. O resumo no topo mostra quantos pedidos foram feitos, o que a empresa faria, as falhas e as avaliações.

Quando as sugestões estiverem boas, passe o número para IA primeiro, Atendente primeiro ou Só fora do horário.

## IA na nuvem

Para a empresa que não tem um sistema próprio de IA, quem escreve as respostas pode ser a **IA na nuvem**: o próprio atendimento pede a resposta a um modelo de IA da Anthropic. A escolha é do servidor, para a instalação inteira (peça a quem administra): ou o sistema da empresa, ou a IA na nuvem, nunca os dois. Se o sistema da empresa ficar fora do ar, a conversa vai para o atendente; ela nunca passa para a nuvem sozinha.

Com a IA na nuvem, a Configuração do número ganha a seção IA na nuvem:

| Campo | Para que serve |
| --- | --- |
| Instruções | Como a IA deve atender neste número: o tom, o que pode e o que não pode fazer, quando passar para o atendente. Até 4.000 caracteres |
| Base de conhecimento | O que a IA sabe da empresa: produtos, preços, prazos, políticas, endereço, horário de atendimento. Até 30.000 caracteres. É texto corrido, que vai inteiro para a IA em cada pedido; não há busca nem envio de arquivos |
| Modelo | O modelo de IA que escreve as respostas. Os maiores respondem melhor e custam mais por pedido |

O que a IA sabe e o que não sabe:

- Ela lê só a conversa daquele cliente com aquele número (as mensagens recentes) e as instruções e a base do número. Não consulta pedidos, boletos, cadastro, agenda nem nenhum outro sistema, e não busca na internet.
- Ela não inventa preço, prazo nem política: o que não está na base, ela passa para o atendente. Também passa quando o cliente pede para falar com uma pessoa e quando o pedido depende de dados do cliente.
- Fora do horário comercial, ela diz o horário de atendimento, se ele estiver na base.
- Com a base vazia, ela não sabe nada da empresa e passa quase tudo para o atendente.

Custo e limite: cada pedido à IA na nuvem tem um custo, em dólar, somado por conversa. O bloco Custos da IA na nuvem, na Configuração do número, mostra o gasto do número hoje e nos últimos 30 dias. Quando uma conversa atinge o limite de custo do dia, a IA não é chamada: nos modos com IA a conversa passa para o atendente, e no modo sombra o pedido só não é feito.

As mensagens dos clientes, as instruções e a base de conhecimento são processadas pela Anthropic, fora da empresa. A empresa precisa estar de acordo com isso antes de ligar a IA na nuvem.

Comece pelo modo sombra: na tela Modo sombra, cada sugestão mostra de onde veio (Empresa ou Nuvem), para avaliar as respostas antes de deixar a IA falar com os clientes.

## Integração técnica

A aba **Integração**, na tela Documentação, é para quem implementa, do lado da empresa, o sistema da empresa que escreve as respostas. Ela mostra o contrato desse sistema (o do gateway da empresa, com o pedido cifrado e o resultado devolvido por retorno ao painel), a configuração do servidor e os últimos erros das chamadas, sem nenhum dado de cliente e sem nunca mostrar o valor de uma credencial.

O servidor fala com o sistema da empresa de um destes dois modos, escolhido na instalação:

- **Gateway** (o contrato desta aba): o atendimento entra no gateway da empresa com o client id e o client secret, manda o pedido cifrado e recebe na hora um recibo; a resposta da IA chega depois, pelo endereço de retorno do painel. A Situação mostra o endereço do gateway, se o client id, o client secret e a chave estão definidos, o endereço de retorno, que é fixo e não leva nenhum código, uma linha lembrando que o token de retorno vai no cabeçalho de cada retorno (o token é entregue pelo administrador por canal seguro e nunca aparece no painel) e os retornos descartados.
- **Síncrono** (o contrato anterior, de uma chamada só): o atendimento chama o endereço do sistema da empresa e espera a resposta na mesma chamada. A Situação mostra o endereço chamado, o nome do cabeçalho de autenticação e se a credencial está definida.

O botão **Testar integração** manda um pedido de teste, com uma mensagem fictícia e em modo sombra, e mostra o que voltou ou o que veio errado: no gateway, as três etapas (autenticação, envio e retorno). O teste não chega a nenhum cliente, não entra em nenhuma conversa e nada é enviado pelo WhatsApp. A aba aparece para quem tem a função Integração técnica (o botão, só para quem pode editar). Com a IA na nuvem, o sistema da empresa não é chamado, e a aba mostra só o contrato e um aviso.

## Comandos no celular

O atendente pode mandar comandos para o próprio número, na conversa consigo mesmo do WhatsApp (a conversa "Você"). O sistema responde ali mesmo.

| Comando | O que faz |
| --- | --- |
| `#ia 42 99999-8888` | Devolve à IA a conversa com esse telefone neste número |
| `#silenciar 42 99999-8888` | A IA para de responder a esse telefone neste número |

O telefone pode ir com ou sem o 55, com espaços, traços ou parênteses. Um contato bloqueado no painel não muda por comando: desbloqueie antes. Qualquer outra coisa começada por `#` recebe a lista dos comandos.

## Agenda pelo WhatsApp

Quem cuida da agenda pode consultá-la e alterá-la pelo WhatsApp, por texto ou áudio (até 2 minutos). Configure em Agenda, Configurar, aba IA e avisos, em "A equipe pelo WhatsApp".

- **Conversa privada:** cadastre o telefone em "Telefones do dono" e marque "Pode comandar a agenda". Esse telefone escreve direto ao número do negócio. Cadastrar o telefone só para receber avisos não dá esse poder, e o número cadastrado não é atendido como cliente.
- **Grupo:** escolha o grupo da equipe. A mensagem começa com "agenda", a menos que você marque "No grupo, não precisa começar com agenda". Todas as pessoas do grupo comandam a agenda: deixe nele só quem é de confiança.
- **O que pedir:** "como está quinta?", "passa a Ana para sexta às 10h", "avisa quem tem horário amanhã que vamos abrir às 10h".
- **Nada vai ao cliente sem confirmação.** Antes de avisar alguém, o sistema mostra o texto, quem recebe e quem fica de fora, e espera um "sim" (vale por 30 minutos). No grupo, o "sim" sozinho vale de quem pediu; outra pessoa responde citando a mensagem ou escreve "agenda sim". Se depois da proposta o sistema mandou outra mensagem, responda citando a proposta (no privado, também vale "enviar recado").
- As mensagens saem uma a uma, com poucos segundos entre elas, das 08:00 às 20:00 e dentro do limite diário do número. Quem já está no horário marcado não recebe, e o que não sair em 60 minutos não sai mais. No fim chega o resumo de quem recebeu e quem não recebeu.
- Recado não pode levar assunto de saúde nem outro dado sensível.

## Número de comandos (tarefas)

Com o gateway da empresa, um número pode receber pedidos de tarefa dos colaboradores: o colaborador manda ao número, em texto ou áudio, algo como "adiciona na minha lista ligar para o fornecedor até sexta às 15h", e a IA da empresa cria a tarefa e responde a confirmação ali mesmo.

Para configurar: cadastre e pareie um número novo em Números e, na configuração dele, escolha o papel **Comandos de tarefas** (o número precisa estar no modo desligado e sem cliente aguardando atendente). Só um número pode ter esse papel. Em Números, ele aparece com a marca "Comandos".

- Os celulares corporativos cadastrados já podem mandar pedidos. Outros telefones, só os da lista de telefones autorizados, na mesma configuração.
- Mensagem de qualquer outro telefone é ignorada, sem resposta e sem chegar à empresa.
- Só texto e áudio. Imagem, documento e outras mídias recebem "Por enquanto só entendo texto e áudio."
- Até 30 pedidos por pessoa por hora; acima disso, o sistema avisa uma vez e ignora os seguintes.
- Se a confirmação não vier em 5 minutos (ou o sistema reiniciar no meio), o colaborador recebe "Não consegui confirmar a tarefa agora. Confira na sua lista ou tente de novo." O pedido não é reenviado, para não criar tarefa duplicada.
- O texto do pedido não fica guardado no painel, e a conversa com o número de comandos não aparece nas conversas do atendimento.
- Sem o gateway da empresa, o número responde que a criação de tarefas não está disponível.

Para voltar atrás, escolha de novo o papel **Atendimento a clientes**.

## Enviar mensagem pelo painel e ver imagens

Quem tem a função "Enviar mensagem ao cliente" (nível editar) vê, no rodapé do histórico da conversa, a caixa "Mensagem". O texto (até 4096 caracteres) sai pelo celular do número, como se o colaborador o tivesse digitado, e a conversa passa para o colaborador (a IA para de responder até o prazo de retorno, o botão ou o comando `#ia`). Ctrl+Enter envia; Enter quebra a linha. Se aparecer "Não foi possível confirmar o envio", confira no celular antes de mandar de novo. O envio só vale para conversas individuais autorizadas, em número conectado, e vai até 20 por minuto por número.

Na bolha de uma imagem, "Ver imagem" busca a foto no WhatsApp na hora. O painel não guarda a imagem: se o WhatsApp já não a tem, aparece "Não foi possível carregar a imagem". Enviar imagem pelo painel não existe.

## Envio em massa

Quem tem a função "Envio em massa" (nível editar) cria um envio em **Envio em massa > Novo envio**: escolhe o número de origem (só os conectados), escreve **uma** mensagem (até 4096 caracteres) e carrega os telefones, colando (um por linha ou separados por vírgula ou ponto e vírgula) ou por um arquivo CSV de até 1 MB. No CSV, vale a coluna de cabeçalho `telefone`, `celular`, `whatsapp` ou `phone`; sem cabeçalho, a primeira coluna. Só telefones do Brasil: com ou sem o 55, com DDD, celular começando por 9 e fixo por 2 a 5. **Conferir lista** mostra os válidos, os inválidos com o motivo, os repetidos (entram uma vez) e os telefones dos próprios números do bot (ficam de fora). Até 500 telefones válidos por envio.

O sistema envia um telefone por vez, esperando um tempo **aleatório** entre o mínimo e o máximo escolhidos (de 30 a 3600 s; padrão 30 a 200 s), e só dentro da janela de horário (das 06:00 às 22:00, no mínimo 1 hora; padrão 08:00 às 20:00, no horário do servidor). Fora da janela nada sai; ao abrir, o envio recomeça. Cada número envia no máximo 500 mensagens por dia, somando os envios; passando disso, espera o dia seguinte. Um número tem um envio ativo (em andamento ou pausado) por vez.

Antes de cada mensagem, o sistema pergunta ao WhatsApp se o telefone tem conta e usa o endereço que ele devolve. **Pulado** significa que nada foi enviado: sem WhatsApp, contato bloqueado ou conversa silenciada naquele número. A mensagem fica na conversa do cliente com aquele número (criada se preciso), como mensagem do colaborador, sem mudar o estado da conversa; se o cliente responder, vale o modo do número, como sempre. O envio em massa não usa a IA e não gera custo de IA.

Pausar, Retomar e Cancelar ficam no detalhe do envio. Cancelar não desfaz o que já saiu e deixa terminar o envio em curso. O envio pausa sozinho se o número desconectar ou se cinco envios seguidos falharem; conserte e use Retomar. **Incerto** quer dizer que o WhatsApp não confirmou: confira no celular, pois o sistema nunca reenvia. Cada item mostra o motivo em texto.

O WhatsApp não permite envio em massa por aparelho vinculado: **o número pode ser banido**. A tela avisa e exige marcar que os destinatários autorizaram receber mensagens deste número (LGPD); ofereça sempre como sair da lista. Os telefones são dados pessoais: os envios encerrados há mais de 90 dias são apagados, e o pedido de apagar os dados de um cliente também apaga os envios daquele telefone no número.

## Parear um celular

1. No painel, abra Números e clique em Conectar novo.
2. Escreva o identificador (começando por `atend-`, como `atend-joao`, que não muda depois) e um apelido, como o nome do atendente e o setor. O apelido aparece no painel e nos avisos à equipe.
3. No celular: WhatsApp → Aparelhos conectados → Conectar um aparelho → aponte para o QR que aparece no painel.

O celular continua funcionando normalmente. Todo número novo começa no modo Desligado.

A ligação não é a oficial do WhatsApp, e por isso há risco de bloqueio do número. Para diminuir esse risco, o sistema só responde, nunca começa uma conversa, espera e mostra "digitando" antes de responder e respeita o limite de respostas por hora. Pareie os celulares aos poucos, um de cada vez.

Na tela Números, Desconectar tira o sistema dos aparelhos conectados do celular (para voltar, use Reconectar e leia o QR de novo). Desativar faz o sistema ignorar o que chega pelo número, sem desconectar. Excluir só vale para um número sem conversas. O responsável do cliente, em Meu WhatsApp, só consegue "Desistir deste número" quando ele nunca conectou e não tem conversa (nunca o principal): o número sai da lista e a vaga do limite volta; qualquer outro caso é com a equipe.

## Pedido do cliente para apagar os dados

Se um cliente pedir para apagar os dados dele, abra a conversa e use Apagar dados do cliente. Isso apaga de vez as mensagens, as respostas da IA, o estado e os eventos daquele cliente naquele número. O que o WhatsApp guarda fora do sistema e os avisos já enviados ao grupo interno não são apagados.

## Acesso ao painel

O painel tem um administrador, que entra só com a senha do servidor (deixando o campo Usuário em branco), e os usuários que ele cadastra para a equipe, em **Usuários**, no topo do painel. Cada usuário entra com o próprio login e senha.

Para cada usuário, o administrador escolhe, função por função, se ele **não vê** (a tela some do menu), **só vê** (abre a tela sem os botões de alteração) ou **vê e edita**. Um exemplo comum: o gestor vê as conversas, a fila e o modo sombra, e só o administrador muda os modos, os números e as configurações. As mudanças valem no próximo clique do usuário, sem ele precisar entrar de novo.

| Função | Ver | Editar |
| --- | --- | --- |
| Números | A lista dos números e o estado de cada um | Conectar (com o QR), desconectar, renomear e excluir |
| Conversas do atendimento | A lista, o histórico e os eventos | Devolver à IA, passar ao atendente e silenciar |
| Conversas (técnico) | A visão técnica das conversas: autorização, mensagens, memória (fatos, perfil e resumo) e gasto | Renomear, autorizar, mudar o limite, limpar o contexto, apagar e editar a memória (cadastrar conversa e trocar o destino ficam com o administrador) |
| Aguardando atendente | A fila | (só ver) |
| Modo sombra | As sugestões e o resumo | Avaliar as sugestões |
| Configuração do número | O modo, o horário, os limites e o grupo interno | Salvar a configuração |
| Bloqueios | Os contatos bloqueados | Bloquear e desbloquear |
| Exclusão de dados (LGPD) | (só editar) | Apagar os dados de um cliente |
| Integração técnica | A aba Integração da Documentação: o contrato, a configuração e os últimos erros | Testar integração |
| Logs | A tela Logs (ícone de lista no topo, ao lado de Usuários): os registros do servidor dos últimos 7 dias, com filtro, busca e o detalhe dos erros; senhas, chaves e tokens aparecem como `***` | (só ver) |

**Usuário novo e senha provisória.** O usuário novo começa sem nenhuma função. Ao salvar, o painel mostra uma senha provisória uma única vez: copie e entregue a ele. No primeiro acesso, ele precisa criar a própria senha (de 10 a 128 caracteres, diferente do login), e a provisória deixa de valer. Se ele esquecer a senha, o administrador usa **Redefinir a senha**, que gera outra provisória e encerra as sessões abertas dele. O administrador nunca vê a senha que o usuário escolheu.

**Desativar e excluir.** Um usuário desativado não entra mais, e as sessões abertas dele caem no próximo clique. Excluir apaga o cadastro; o que ele fez continua na auditoria.

**Auditoria.** Em **Auditoria** (só para o administrador) fica cada alteração feita no painel: quem, quando, a ação, o item alterado e o resultado, inclusive as recusadas por falta de permissão. O conteúdo enviado não é guardado.

**Trocar a própria senha.** O usuário troca a senha em **Trocar senha**, no topo, confirmando a atual. As outras sessões abertas com a senha antiga são encerradas.

## Quando algo não responde

| Problema | O que fazer |
| --- | --- |
| Nenhum cliente recebe resposta da IA | Veja na Configuração do número se o modo não está em Desligado ou Sombra, e em Números se o celular está conectado e ativo |
| A IA não responde a um cliente | Veja o estado da conversa: com Atendente ou Silenciada, a IA não fala. Devolva à IA se for o caso. Veja também se o contato não está bloqueado |
| A IA não responde no horário comercial | No modo Só fora do horário, isso é o esperado. Confira as faixas e o fuso na Configuração do número |
| Os modos com IA aparecem desabilitados | O endereço do sistema da empresa não está configurado no servidor (peça a quem administra) |
| O cliente foi passado para o atendente sem motivo aparente | Abra a conversa: o motivo aparece em "Transferida pelo sistema" ou "Motivo da empresa", e nos eventos |
| A equipe não recebe os avisos | Confira o grupo interno na Configuração do número e se o celular do número está no grupo |
| O celular aparece desconectado | Em Números, use Reconectar e leia o QR de novo no celular |
| O comando `#ia` ou `#silenciar` respondeu "Não achei conversa" | Confira o telefone: ele precisa ser de um cliente que já falou com este número |
