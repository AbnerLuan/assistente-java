# Guia de uso do assistente

## O que é

É um assistente que responde mensagens no WhatsApp, como se fosse um contato a mais na sua lista. Você manda texto, áudio ou foto, e ele responde usando o Claude, a inteligência artificial da Anthropic.

Ele roda num servidor próprio na internet, ligado o tempo todo, e só conversa com quem você autorizou. Cada conversa, seja com uma pessoa ou com um grupo, tem a sua própria memória e o seu próprio gasto: o que foi dito em uma não vaza para outra.

## O que ele faz

| Funcionalidade | Na prática |
| --- | --- |
| Conversa por texto | Responde perguntas, ajuda a escrever, explica coisas, como um chat normal |
| Entende áudio | Você manda um áudio de até 2 minutos e ele entende o que foi falado. Áudios mais longos são recusados |
| Entende fotos | Manda uma foto (até 5 MB), com ou sem legenda, e ele comenta ou responde sobre ela |
| Mostra "digitando…" | Enquanto pensa na resposta, aparece "digitando…" na conversa, como com uma pessoa |
| Memória da conversa | Lembra das mensagens recentes (até umas 60) e guarda um resumo do que veio antes, então dá para continuar um assunto sem repetir tudo |
| Busca no histórico antigo | Se você perguntar de algo dito há muito tempo, ele procura nas mensagens antigas daquela conversa |
| Memória de longo prazo | Guarda fatos importantes ("minha filha se chama Ana") e se lembra deles depois. Parte ele anota sozinho, parte você pede |
| Lembretes | "Me lembra amanhã às 9h de pagar a conta" e, na hora, ele manda a mensagem |
| Central (finanças e saúde) | Só na sua conversa: "gastei 45,90 no mercado", "pesei 82,4", "como tá meu mês?", "o que falta pagar?", "como está minha carteira?", "anota: pagar o IPVA até sexta" e ele lança ou consulta na sua Central |
| Busca na internet | Quando a pergunta precisa de informação atual, ele pesquisa na web antes de responder |
| Grupos | Pode participar de grupos. Por padrão só responde quando alguém o menciona ou responde a uma mensagem dele |
| Agentes diferentes | Cada conversa pode ter um "agente" com personalidade e habilidades próprias: um para a família, outro para o trabalho, por exemplo. Para ter vários assistentes no mesmo número, crie um grupo só com o assistente para cada agente (veja abaixo) |
| Serviços externos | Uma conversa pode ser ligada a outro sistema (um jogo, por exemplo) em vez do assistente |
| Controle de gasto | Mostra quanto cada conversa custa e permite pôr um limite de gasto por dia |

Figurinhas, vídeos e documentos são ignorados.

## Como usar no WhatsApp

Na maior parte do tempo, basta conversar normalmente. Alguns exemplos:

- "Qual a diferença entre CDB e Tesouro Direto?"
- Um áudio: "me ajuda a escrever uma mensagem de aniversário para minha mãe"
- Uma foto de um prato com a legenda "quantas calorias tem isso, mais ou menos?"
- "Me lembra sexta às 18h de buscar o carro na oficina"
- "Quais lembretes eu tenho?" ou "cancela o lembrete 2"
- "Quem ganhou o jogo do Flamengo ontem?" (ele busca na internet)
- "Lembra o nome daquele restaurante que te falei mês passado?" (ele busca no histórico antigo)

Em grupo, mencione o assistente (@nome) ou responda a uma mensagem dele para que ele participe.

### Vários assistentes no mesmo número

Cada conversa é atendida por um agente só. Para conversar com assistentes diferentes (por exemplo, o pessoal e um de apoio emocional), crie no WhatsApp um grupo só com você e o número do assistente, um grupo para cada agente. Depois, no painel, abra Conversas → o grupo, autorize, escolha o agente e ligue "Responder sempre", para não precisar mencioná-lo a cada mensagem. Cada grupo tem memória e gasto próprios.

### Palavras de comando

São palavras que fazem uma ação direta em vez de virar conversa. Tanto faz escrever em maiúsculas ou minúsculas, e também funcionam por áudio. Em grupo, só os administradores cadastrados podem usá-las. Os comandos funcionam mesmo quando a conversa já chegou no limite de gasto do dia.

| Comando | O que faz |
| --- | --- |
| LIMPAR | Faz o assistente "esquecer" o papo atual e recomeçar do zero, inclusive o resumo. Os fatos anotados continuam |
| ANOTAR texto | Guarda um fato para ele lembrar sempre. Ex.: ANOTAR sou alérgico a camarão |
| MEMORIA | Mostra a lista numerada de fatos guardados |
| ESQUECER número | Apaga um fato da lista. Ex.: ESQUECER 3 |

## Memória: mensagens recentes, resumo e histórico antigo

O assistente lê as mensagens recentes de cada conversa a cada resposta. Quando a conversa passa de 60 mensagens, ele escreve sozinho um resumo das mais antigas (assuntos, combinados, pendências, com as datas) e passa a ler só as cerca de 30 mais recentes, mais esse resumo. Assim ele não esquece o começo da conversa e o custo não cresce sem parar.

Nenhuma mensagem é apagada: todas continuam no histórico. Se você perguntar de um detalhe que ficou de fora do resumo, ele pode procurar nas mensagens antigas daquela conversa (só daquela, nunca de outra). Para isso, a habilidade "Busca no histórico antigo" precisa estar ligada no agente.

No painel, em Conversas → a conversa → Memória → Resumo, dá para ler o resumo, ver quando foi atualizado, corrigir o texto ou apagá-lo. O que você editar vale até o próximo resumo automático, que parte do seu texto. O comando LIMPAR também apaga o resumo.

## Central: finanças e saúde

Na sua conversa com o assistente, ele pode lançar e consultar dados na Central, o seu sistema de finanças e saúde. Basta falar normalmente:

- "Gastei 45,90 no mercado no débito" ou "recebi 3000 de salário"
- "Pesei 82,4", "almocei, umas 700 kcal", "corri 5 km em 28 min", "estudei 30 min de inglês"
- "Como tá meu mês?", "quantas calorias hoje?"
- "Como está minha carteira?", "quanto tenho em bitcoin?", "estou acima da meta em quê?"
- "O que falta pagar?", "qual conta estourou?", "quanto vou gastar este mês?"
- "Quanto gastei no mercado este ano?", "últimos gastos com Saúde", "quanto gastei de Uber em setembro?"
- "Como estão minhas metas?", "qual o treino de hoje?", "quanto falta para o meu peso alvo?"
- "Quantas horas estudei este ano?", "o que estou lendo?"
- "Quanto recebi de dividendos?", "o que falta comprar?"

Depois de lançar, ele confirma o que ficou gravado. Se ele não souber em qual categoria pôr, pergunta antes. Errou? Diga "desfaz o último", ou aponte qual ("apaga o do mercado"). Vale para o que ele mesmo lançou, por até 24 horas e enquanto o mês estiver aberto.

A carteira vem em tempo real: a Central atualiza as cotações antes de responder (no máximo a cada 10 minutos) e diz de que horário elas são. Se alguma cotação estiver desatualizada, ele avisa.

Na Central, tudo o que chegou pelo WhatsApp aparece com o selo "via WhatsApp".

Nas consultas, ele responde com os números que a Central devolve, sem inventar. "Mês passado", "ontem" e "ano passado" ele calcula a partir da data da sua mensagem.

O que ele ainda não faz: editar ou apagar o que veio do holerite, de uma compra ou da B3 (isso é pela tela da Central), cadastrar um ativo novo e comparar meses numa resposta só (ele consulta um mês de cada vez).

Por segurança, isso só funciona na conversa individual do dono da Central (o número em CENTRAL_NUMERO, ou o MEU_NUMERO se ela estiver vazia): em qualquer outra conversa, inclusive grupos e outros números seus, mesmo com um agente que tenha a habilidade ligada, ele recusa. Para ligar, no painel, abra Agentes → o seu agente e marque "Central (finanças e saúde)". O servidor precisa ter CENTRAL_URL (o endereço público da Central, https://central.confirmia.com.br) e CENTRAL_TOKEN configurados; sem eles, o assistente avisa que a integração não está configurada. O assistente fala com a Central pelo endereço público, como um visitante de fora, e não pela rede interna do servidor: assim nenhum outro sistema instalado ali consegue se passar pelo WhatsApp e mandar mensagens em seu nome.

Se a Central demorar a responder, ele avisa que o lançamento pode ter sido gravado e não repete sem conferir.

### Pendências (tarefas) e lembretes da Central

A Central guarda uma lista de pendências, com prazo, prioridade e lembrete. Pelo WhatsApp, na mesma conversa:

- "Anota: pagar o IPVA até sexta, prioridade alta, me lembra quinta às 8h"
- "Coloca na minha lista: renovar a CNH" (sem prazo nem lembrete também vale)
- "O que tenho para fazer?", "o que vence esta semana?", "o que eu já terminei?"
- "Terminei o IPVA" ou "reabre o IPVA"

Para concluir ou reabrir, ele procura a pendência na lista; se houver mais de uma parecida, ele mostra as opções e pergunta qual é. Criar, concluir e reabrir pelo WhatsApp também dá para desfazer ("desfaz o último"), por até 24 horas. O resumo do dia ("como tá meu mês?") passa a dizer quantas tarefas estão atrasadas e quantas vencem hoje.

O horário do lembrete é o de Brasília. Na hora marcada (com até um minuto de atraso), o assistente manda nesta conversa uma mensagem comum, "Lembrete: Pagar IPVA (vence hoje, alta)", com a observação numa segunda linha se houver; a Central não manda mensagem nenhuma, ela só guarda o horário. Cada lembrete chega uma vez só, mesmo que o assistente reinicie, e a Central passa a mostrá-lo como enviado. Se você mudar o horário do lembrete na tela da Central, ele chega de novo no horário novo. Para não encher a conversa, saem no máximo 10 lembretes por hora; o que passar disso chega na hora seguinte.

Os lembretes só saem se o servidor tiver CENTRAL_URL, CENTRAL_TOKEN e CENTRAL_NUMERO configurados, e a sua conversa com o número principal do assistente estiver autorizada no painel. Se a Central estiver fora do ar, o lembrete sai quando ela voltar. Dá para mudar o título, o prazo, a prioridade e o lembrete de uma pendência pelo WhatsApp (veja "Edições do dia a dia"); lembrete que se repete ainda não existe.

### Gastos fixos (contas do orçamento) da Central

Pelo WhatsApp, na mesma conversa, dá para consultar, ajustar e encerrar as contas fixas do orçamento:

- "Quais são minhas contas fixas?", "quanto é o aluguel?"
- "A luz desse mês vai ser 280" (vale só para este mês)
- "Aluguel 2.300 a partir de dezembro" (vale de dezembro em diante, sem mexer no passado)
- "O cartão agora vence dia 10"
- "Cancelei a academia a partir de dezembro" (dezembro é o primeiro mês sem a conta; sem mês dito, vale o mês seguinte)

"Esse mês" ou um mês citado sem "a partir de" muda só o previsto daquele mês; "a partir de", "agora é", "passou a" ou "aumentou" mudam daí em diante. O dia de vencimento só muda daqui em diante. Se o nome da conta não existir, o assistente mostra as parecidas e pergunta qual é. Ele confirma com o texto pronto da Central (por exemplo "Luz em 11/2026: R$ 250,00 → R$ 280,00 (só este mês)") e dá para desfazer ("desfaz o último") por até 24 horas. Criar uma conta fixa nova, editar ou excluir um lançamento está em "Edições do dia a dia", logo abaixo. Ainda não dá para mudar uma conta de categoria.

### Edições do dia a dia na Central

Pelo WhatsApp, na mesma conversa, dá para corrigir o que você já registrou:

- "O mercado de ontem foi 152,30 e não 150" (corrige o valor, a data, a categoria ou a descrição de um lançamento)
- "Apaga o lançamento do uber de sexta" (exclui)
- "Muda o prazo do IPVA para dia 28 e põe prioridade alta", "tira o prazo da CNH" (pendências)
- "Cria a conta Internet de 119,90 todo dia 15 a partir de dezembro" (conta fixa nova)
- "Comprei a geladeira por 3.200 na Loja X" (marca o item da lista de compras como comprado e lança a despesa)

Antes de mudar ou apagar, o assistente procura o item na Central e usa o número dele; se houver mais de um parecido, ele mostra as opções e pergunta qual é, nunca escolhe sozinho. Lançamentos que vieram do holerite ou de uma compra não se editam nem se excluem pelo WhatsApp; o lançamento de uma compra se corrige desfazendo a compra. Ele não pede confirmação antes: responde com o texto pronto da Central (por exemplo "Mercado 12/11: R$ 150,00 → R$ 152,30") e dá para desfazer ("desfaz o último") por até 24 horas; um lançamento excluído volta com outro número. Se nada mudou, a Central avisa ("Nada mudou") e o assistente repassa o aviso. Mês já fechado no Fluxo, item já comprado e conta que já existe voltam com a explicação da Central; para mudar o valor de uma conta que já existe, use o ajuste das contas fixas.

### Investimentos da Central

Pelo WhatsApp, na mesma conversa, dá para registrar e corrigir os investimentos e consultar o planejamento:

- "Comprei 10 BBAS3 a 27,50", "vendi 2 HGLG11 a 160" (compra e venda de ativo com cotação)
- "Recebi 32,10 de dividendo do BBAS3" (provento)
- "Apliquei 1.000 no CDB do Inter", "resgatei 500 do CDB" e "o CDB do Inter está em 32.450" (ativo de saldo manual; "zerei a previdência" grava saldo 0)
- "Apaga a compra de bitcoin de ontem", "o preço era 27,80" (exclui ou corrige uma movimentação)
- "Grava o snapshot do mês" (retrato do patrimônio de hoje, atualizando as cotações antes)
- "Onde coloco 3 mil?" (simula o aporte frente às metas) e "quanto falta para a independência?" (só consultas)

Compra e venda precisam de duas das três informações: quantidade, preço e valor total (a Central calcula a terceira). Se você disser só "R$ 500 de bitcoin", o assistente pergunta a cotação ou a quantidade, em vez de estimar. Quantidade e preço não aceitam ponto de milhar: "1.000" é ambíguo (mil cotas ou 1,000?), então ele pede para você confirmar; já o valor em reais entende "R$ 2.300" como dois mil e trezentos. No máximo 8 casas na quantidade, 6 no preço e 2 no valor e nas taxas. Sem data dita vale hoje; data futura não vale. O ativo nunca é criado pelo WhatsApp: se o nome não existir, ele mostra os parecidos e pergunta qual é.

Antes de corrigir ou apagar, o assistente lista as movimentações para achar o número; as importadas da B3 e as de mês fechado não se mexem pelo WhatsApp (ele repassa o motivo). Ele não pede confirmação antes: responde com o texto pronto da Central e dá para desfazer ("desfaz o último") por até 24 horas; uma movimentação excluída volta com outro número. Venda acima do que você tem, mês fechado e aporte do Fluxo voltam com a explicação da Central.

### Revisão do mês da Central

Quando você fecha um mês no Fluxo da Central, ela gera um resumo pronto do mês (receitas, despesas, saldo, metas). O assistente manda esse texto nesta conversa, como mensagem comum, uma vez só, e a Central passa a mostrar a revisão como enviada. Ele confere a Central a cada 10 minutos e só envia entre 8h e 21h59 (Brasília): um mês fechado de madrugada chega às 8h. Se você reabrir o mês e fechar de novo, a revisão é refeita e chega outra vez, começando com "(atualizada)". Se a Central fechar vários meses de uma vez, saem no máximo 3 por consulta, dos mais antigos para os mais novos.

Você também pode pedir a de qualquer mês fechado, quando quiser: "como foi setembro?", "me manda a revisão do mês passado". Mês dito sem ano é o último que já passou. Se o mês ainda não foi fechado no Fluxo, ele avisa que a revisão ainda não existe. Pedir não marca como enviada: a mensagem automática do fechamento continua chegando.

Vale o mesmo dos lembretes: precisa de CENTRAL_URL, CENTRAL_TOKEN e CENTRAL_NUMERO no servidor e da sua conversa com o número principal autorizada no painel.

## Custos e limite diário

Cada resposta do assistente tem um custo pequeno, cobrado pela Anthropic em dólar: depende do tamanho da conversa, do modelo de IA do agente e de quantas buscas na internet ele fez. Anotar fatos e escrever o resumo também custam um pouco. Áudio não custa nada: a transcrição é feita no próprio servidor.

A tela **Custos** do painel mostra:

- quanto foi gasto hoje, nos últimos 7 dias e neste mês;
- uma barra por dia dos últimos 30 dias (passe o mouse para ver o valor);
- o gasto de cada conversa, de cada agente e de cada modelo, com o limite diário de cada conversa.

Os valores são estimativas pelo preço de tabela da Anthropic; a fatura dela é a referência final.

**Limite diário.** Por padrão, toda conversa é ilimitada. Para pôr um teto, abra a conversa no painel, vá em **Uso e limite**, desligue "Ilimitado", escreva o valor em dólar (por exemplo 0,50) e clique em Salvar limite. Quando o gasto do dia chegar no limite, o assistente manda uma vez "Limite diário de uso atingido. Volto a responder amanhã." e para de responder naquela conversa até o dia seguinte. Comandos e lembretes continuam funcionando. Para liberar antes, aumente o limite ou ligue "Ilimitado" de novo. Com limite 0, o assistente não responde naquela conversa.

## O painel de administração

O painel é uma página no navegador para configurar tudo sem mexer em código.

1. Abra o endereço do painel no navegador: https://painel.confirmia.com.br/admin/ (o endereço pelo IP do servidor também funciona).
2. Entre com a senha de administração. A sessão dura 12 horas. Depois de 5 senhas erradas em um minuto, o login fica bloqueado por alguns instantes.

| Tela | Para que serve |
| --- | --- |
| Conversas | Ver quem já falou com o assistente e autorizar quem está esperando. Também dá para dar um apelido, escolher qual agente atende, ver o gasto e pôr um limite diário, ler o histórico, ver e editar a memória (fatos, perfil e resumo), limpar o papo ou apagar tudo daquela conversa |
| Agentes | Criar e editar as "personalidades" do assistente: nome, instruções de como ele deve se comportar, qual modelo de IA usar e quais habilidades ele tem (lembretes, busca na web, busca no histórico antigo, Central). Dá para duplicar um agente pronto |
| Serviços | Cadastrar sistemas externos que podem atender uma conversa no lugar do assistente, e testar se estão respondendo |
| Custos | Ver quanto o assistente está gastando, por dia, por conversa, por agente e por modelo |

No topo do painel aparece se o WhatsApp está conectado.

**Trocar entre o painel pessoal e o do atendimento.** Quando as duas instalações estão ligadas uma à outra, o topo do painel mostra o seletor **Pessoal | Atendimento**, com o painel atual marcado. Clique no outro lado: o painel abre o outro endereço na mesma aba e já entra, sem pedir a senha de lá. Cada lado continua com os seus próprios dados e a sua própria sessão: **Sair** encerra só o painel em que você está, e a sessão de cada lado vence sozinha depois de 12 horas. Se o outro lado não conseguir abrir a sessão (o link venceu, já foi usado ou a passagem está desligada lá), ele mostra a tela de login com "Não foi possível entrar pelo outro painel; entre com a senha". O seletor só aparece quando quem administra o servidor preenche `PAINEL_MASTER_SECRET` e `PAINEL_OUTRO_URL` nas duas instalações.

**Usuários do painel.** Além do administrador (que entra só com a senha, deixando o campo Usuário em branco), dá para cadastrar outras pessoas em **Usuários**, no topo do painel. Para cada uma, você escolhe, função por função (Conversas, Agentes, Serviços, Números, Custos, Admins do WhatsApp), se ela não vê, só vê ou vê e edita. O usuário novo começa sem nenhuma função e entra com uma senha provisória, mostrada uma única vez, que ele troca no primeiro acesso. Só o administrador cadastra usuários, vê a **Auditoria** (cada alteração feita no painel, com quem, quando e o resultado) e passa para o outro painel. Os usuários de um painel não existem no outro.

Quando alguém novo manda mensagem, o assistente não responde. A pessoa fica na lista de conversas como pendente até você autorizar.

## Quedas do WhatsApp

- Mantenha o celular ligado e com internet. Se ele ficar parado por mais de cerca de 14 dias, o WhatsApp desconecta os aparelhos vinculados e é preciso ler o QR de novo.
- Não remova o aparelho "Assistente" em Aparelhos conectados no WhatsApp: isso encerra a sessão e só volta lendo o QR de novo.
- Não leia o QR do mesmo celular em duas conexões: elas se derrubam. O painel avisa em Números quando isso acontece.
- Em Números, o texto do status diz o caso: "Sessão encerrada no celular" (leia o QR de novo), "Conexão caiu: reconectando sozinho" (espere a próxima tentativa) ou "Conflito de sessão" (o servidor reinicia a conexão sozinho).

## Quando algo não responde

O servidor fica ligado o tempo todo e é vigiado a cada 5 minutos: se o assistente ou o WhatsApp caírem, chega um aviso por e-mail. Os dados têm cópia de segurança todo dia de madrugada.

| Problema | O que fazer |
| --- | --- |
| Ninguém recebe resposta | Veja no topo do painel se o WhatsApp está conectado. Se estiver desconectado, é preciso ler o QR code de novo (peça a quem administra o servidor) |
| Uma pessoa específica não recebe resposta | Veja no painel, em Conversas, se ela está autorizada e se não chegou no limite diário de gasto |
| Chegou "Limite diário de uso atingido" | A conversa gastou o limite do dia. Aumente o limite ou ligue "Ilimitado" em Conversas → a conversa → Uso e limite |
| No grupo ele não responde | Mencione o assistente ou responda a uma mensagem dele |
| O painel mostra o WhatsApp desconectado | O celular pode ter desconectado o aparelho. É preciso ler o QR code de novo |
| Um áudio foi ignorado | Tem mais de 2 minutos. Mande em partes menores |
| O seletor Pessoal \| Atendimento não aparece, ou leva para a tela de login | A passagem entre os painéis precisa de `PAINEL_MASTER_SECRET` (o mesmo valor nos dois) e `PAINEL_OUTRO_URL` nas duas instalações (peça a quem administra). Enquanto isso, entre no outro painel com a senha dele |
| Ele diz que a Central só funciona na conversa do dono | Você está falando de outro número ou de um grupo. Use o número cadastrado como dono da Central |
| Ele diz que a integração com a Central não está configurada | Falta CENTRAL_URL ou CENTRAL_TOKEN no servidor (peça a quem administra) |
| Ele não lembra de algo antigo | Pergunte citando palavras daquele assunto ("o restaurante japonês de setembro"), para ele achar no histórico. Ou anote com ANOTAR o que ele deve lembrar sempre |
