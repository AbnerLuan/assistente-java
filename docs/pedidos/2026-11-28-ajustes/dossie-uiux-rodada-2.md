# Deu Retorno — dossiê de UI/UX do painel do cliente, rodada 2 (29/11/2026, 7h)

Segunda vistoria, no Chrome do Deu Retorno, logado como **Cliente Teste** (responsável, sem WhatsApp conectado), em `app.deuretorno.com.br/admin/cliente`, agora no tema claro. Compara com a rodada 1 (`dossie-uiux-painel-cliente-2026-11-28.md`). Nada foi salvo, aceito, convidado nem conectado: abri formulários, digitei um e-mail inválido para ver a validação e conferi na rede que nenhum convite saiu.

## 0. Como foi feito e o que ficou de fora

- **Com imagem:** Início (com "Como testar" aberto e o menu do nome aberto), Conversas, Esperando você, Configurar a IA, Meu WhatsApp e Equipe.
- **Só por medição da página** (posição, tamanho, fonte, cor e texto de cada elemento, sem imagem): formulário de convite, Plano e pagamento, Ajuda e Minha conta. No meio da vistoria a janela parou de desenhar (a página seguia respondendo, mas sem produzir quadros; parece tela apagada ou bloqueada) e as capturas deixaram de funcionar.
- **Não visto:** celular e largura estreita; tema escuro e tema Verde nesta rodada; telas com dados (conversa aberta, Configurar a IA com número, QR, Relatórios); login, cadastro e ativação (com sessão aberta o app redireciona).

Viewport 1920×889. Menu lateral 240 px; conteúdo com 1.200 px no Início e 960 px nas demais telas.

---

## 1. Veredito

O salto foi grande. Os botões gigantes sumiram, o Início abre nos passos, o menu está em blocos, o topo mostra quem está logado, Minha conta está organizada e nenhum texto ficou abaixo de 14 px. O painel já parece produto.

O que sobra tem três naturezas:

1. **Conteúdo que não pode ir a um cliente** (seção 3, N1 e N2): termos com `[RAZÃO SOCIAL]` e `[CNPJ]` em branco, exibidos em markdown cru, e a Ajuda com "Texto de exemplo:" e vídeos apontando para `example.com`. É o item mais sério do painel hoje, e é texto, não código.
2. **O passo do termo** (N3 a N6): três nomes para o mesmo documento, um termo já aceito sendo pedido de novo e um botão apagado sem explicação. É o primeiro passo do cliente e está confuso.
3. **Acabamento** (N7 em diante): topo e menu que rolam junto com a página, botão colado no texto, alinhamentos.

---

## 2. Placar da rodada 1

| # | Item | Situação |
|---|---|---|
| D1 | "Salvar cores" gigante | ✅ Removido; a tela diz "é salva na hora" (não cliquei para confirmar) |
| D2 | "Salvar" de 512×90 | ✅ "Enviar o logo" 131×40 e "Salvar o nome" 140×40 |
| D3 | "Sair" de ponta a ponta | ✅ Saiu da página |
| D4 | Ajuda fora do ar | ⚠️ Carrega, mas com texto de exemplo (N2) |
| D5 | Paleta "Otimiza" | ✅ "Verde — Outra opção de cores, em tons de verde" |
| D6 | Termo aceito não aparecia | ✅ Seção Documentos lista seis, com versão, data e origem. Mas veja N1 |
| D7 | "Em breve" | ✅ Não aparece no Início nem no Plano |
| D8 | Barra de uso parecia cheia | ⚠️ Vazia em 0, mas o trilho quase não se vê (N11) |
| D9 | Convite sem erro escrito | ✅ "Confira o e-mail." e "Escreva o nome da pessoa."; o foco vai ao campo; nada é enviado |
| D10 | Senha sem olho | ✅ Olho nos três campos, formulário em uma coluna. O erro de tamanho não foi retestado |
| D11 | Passos sem cara de link | ✅ Cada passo com apoio e botão; o 4º abre a instrução |
| D12 | Título da aba | ✅ "Início · Deu Retorno" |
| D13 | Rodapé solto | ⚠️ Foi para o pé, mas num eixo diferente do conteúdo (N8) |
| 3.1 | Regra de botões | ✅ Todos com 40 px de altura e entre 120 e 186 px de largura |
| 3.2 | Largura | ✅ 960 e 1.200 px; campos com 420 px |
| 3.3 | Texto mínimo de 14 px | ✅ Em todas as telas medidas |
| 3.5 | Topo | ✅ Situação do WhatsApp e nome com menu (Minha conta, Sair) |
| 3.6 | Menu em blocos | ✅ Dia a dia, Ajustes, Conta; Fale com a gente e Sair no pé |
| 4.1 | Início com passos no topo | ✅ Saudação, "0 de 4", botão principal só no próximo passo, "Dispensar" sumiu |
| 4.2 | Conversas vazia | ✅ Sem filtros, com "Conectar WhatsApp" |
| 4.5 | Meu WhatsApp explicado | ✅ Três passos, frase tranquilizadora, "Mostrar o código"; o campo "Nome deste número" saiu |
| 4.6 | Equipe | ✅ "Convidar pessoa" abre formulário em uma coluna; "clientes" no lugar de "pacientes" |
| 4.7 | Plano | ⚠️ "3.000" e "Precisa mudar algo no plano?" feitos; falta o cartão do teste (N11) |
| 4.9 | Minha conta em seções | ✅ Seus dados → A clínica no painel → Documentos |

---

## 3. O que corrigir agora

### N1 — Termos com lacunas e em markdown cru ⛔
- **Onde:** Meu WhatsApp (termo a aceitar) e Minha conta › Documentos › "Ler o documento".
- **O que aparece:** o texto é mostrado dentro de um `<pre>`, com `#`, `##` e `**` visíveis (28 a 30 marcações por documento), numa caixa de 288 px de altura para 1.488 px de texto (termo de risco) e 2.808 px (termos de uso).
- **Lacunas no termo de risco, versão 2:** "CNPJ (a informar)" e "vigente desde 01/12/2026" (hoje é 29/11).
- **Lacunas nos Termos de uso, versão 1, que constam como "aceito em 28/11/2026":** `[DATA]`, `[RAZÃO SOCIAL]`, `[CNPJ]`, `[ENDEREÇO]`, `[E-MAIL]`, "A CONFIRMAR" e links do Obsidian como `[[Jurídico]]` e `[[Política de privacidade]]`.
- **Por que é o nº 1:** a clínica lê isso antes de entregar o WhatsApp dela. Um contrato com colchetes vazios derruba a confiança e enfraquece o próprio aceite. Os outros quatro documentos não foram abertos; conferir todos.
- **Como deve ficar:** markdown renderizado (títulos, negrito, listas), em tela ou painel de leitura com largura de texto confortável (até 720 px) e altura livre; nenhum campo entre colchetes; nada de `[[...]]`. Enquanto não houver CNPJ, usar o que existe de verdade (nome e CPF do responsável ou "em constituição"), a decidir com o contador e o advogado.

### N2 — Ajuda com texto de exemplo
- Os quatro blocos começam com **"Texto de exemplo:"** e os três botões "Assistir ao vídeo" abrem `https://example.com/videos/exemplo-…`.
- Tirar o prefixo dos textos (eles já servem como estão) e esconder o botão de vídeo enquanto não houver vídeo.
- O bloco "Ler o Início" fala de números que o cliente novo ainda não tem; pode ficar por último.

### N3 — Três nomes para o mesmo termo
- Início: "Aceitar o **termo de uso do WhatsApp**". Meu WhatsApp e Documentos: "**Termo de risco da conexão do WhatsApp**". Dentro do texto: "**Termo de ciência de risco** — conexão não oficial com o WhatsApp".
- Quem clica em "Ler e aceitar" cai numa tela cujo título não bate com o que clicou. Escolher um nome e usar nos três lugares. Sugestão: **"Termo de conexão do WhatsApp"** no painel; o título jurídico fica dentro do documento.
- Há ainda um "Termos de uso" na lista de Documentos, o que torna "termo de uso do WhatsApp" ainda mais ambíguo.

### N4 — Termo já aceito sendo pedido de novo, sem explicação
- Documentos mostra "Termo de risco da conexão do WhatsApp · Versão 1 · aceito em 28/11/2026". Meu WhatsApp pede a **versão 2**, e o Início voltou para "0 de 4".
- Quando houver versão nova, dizer isso: "Atualizamos este termo em DD/MM. Leia o que mudou e aceite de novo para continuar." com um resumo de duas linhas do que mudou.
- Não pedir aceite de versão cuja vigência ainda não começou.

### N5 — "Mostrar o código" apagado sem dizer por quê
- O botão fica desabilitado até o aceite do termo, e não há nenhuma frase ligando as duas coisas. O cliente que pulou o termo fica olhando um botão morto.
- Enquanto o termo não for aceito: mostrar só o cartão do termo, e no lugar do segundo cartão a linha "Depois de aceitar, você conecta o WhatsApp aqui, em 2 minutos."

### N6 — Aceite frouxo
- "Li e aceito" está ativo sem rolar o texto e sem caixa de seleção. Para um termo de risco, vale um passo consciente: caixa "Li e entendi que o número pode ser bloqueado pelo WhatsApp" e então o botão **"Aceitar e continuar"**.
- Depois de aceitar, levar direto ao código, sem a pessoa procurar o próximo botão.

### N7 — Botão colado no texto
Medido: **0 px** entre o fim do texto e o botão em Meu WhatsApp ("Li e aceito" encosta na caixa do termo), Ajuda ("Assistir ao vídeo" encosta no parágrafo) e Plano (o link "Fale com a gente" fica 1 px abaixo do parágrafo). Regra única: 16 px entre o último texto e a ação do cartão.

### N8 — Três eixos de alinhamento
- O conteúdo fica numa coluna à esquerda (960 ou 1.200 px), sobrando 480 a 720 px vazios à direita num monitor de 1920.
- Os estados vazios (Conversas, Esperando você, Configurar a IA) são centralizados dentro dessa coluna, então parecem "tortos" em relação à tela.
- O rodapé "Deu Retorno" é centralizado na área inteira (1.648 px), num terceiro eixo.
- Correção simples: estados vazios alinhados à esquerda, sob o título, e rodapé alinhado à coluna do conteúdo. Alternativa: centralizar a coluna inteira na área disponível. Escolher uma e aplicar a tudo.

### N9 — Topo e menu rolam com a página
O topo e o menu lateral não ficam fixos. Em Minha conta (2.252 px de altura, 2.940 com um documento aberto), quem rola perde o menu, a situação do WhatsApp e o "Sair". Fixar os dois; o menu com rolagem própria se não couber.

### N10 — Minha conta ainda longa
- **Documentos:** seis itens com 120 px cada (770 px no total), porque "Ler o documento" fica numa linha própria. Passar para uma linha por documento: nome à esquerda, "Versão 1 · aceito em 28/11/2026" em cinza, "Ler" à direita. Cai para cerca de 300 px.
- **"Aceito no cadastro" / "aceito no painel":** informação de sistema. Trocar por quem aceitou ("aceito por Cliente Teste").
- **Logo:** ainda é o campo de arquivo do navegador mais um botão "Enviar o logo": dois passos. Um botão só, "Escolher logo", que envia ao escolher e mostra a miniatura com "Trocar" e "Remover".
- **"Ainda sem logo."** e, logo abaixo, o rótulo **"Escolher um arquivo"** e o campo: três linhas para dizer uma coisa.
- **Nome no topo:** o título do bloco ("Nome no topo") e o rótulo do campo ("Nome que aparece no topo") se repetem. Ficar com o rótulo.
- **Seus dados:** o cartão mostra "Cliente Teste" como nome da pessoa, igual ao nome da clínica. Não dá para editar o próprio nome; se o cadastro gravou o nome da clínica no lugar do nome da pessoa, a saudação do Início herda o erro (N12).

### N11 — Plano e pagamento
- **Falta o cartão do teste:** em que dia do teste a clínica está e quando começa a cobrança. É a primeira pergunta de quem abre esta tela.
- **Frase do uso:** hoje é um "0" grande e, embaixo, "respostas da IA em novembro de 2026 de 3.000 incluídas no seu plano". Reescrever: **"0 de 3.000"** em destaque e "respostas da IA usadas em novembro" embaixo.
- **Barra:** o trilho tem a cor `rgb(250, 246, 240)` sobre cartão branco: praticamente invisível. Com 0, parece que não há barra. Trilho em cinza médio.
- O cartão "Precisa mudar algo no plano?" está certo.

### N12 — Saudação e textos dos passos
- "Olá, **Cliente**. Faltam 4 passos para a IA **da Cliente Teste** começar a atender." O primeiro nome vem do cadastro e o artigo "da" não combina com todo nome de clínica. Usar "Olá, {nome}. Faltam 4 passos para a IA começar a atender a {clínica}." ou tirar o nome da clínica.
- "O responsável lê e aceita em um minuto": fala do leitor na terceira pessoa. Para o responsável: "Leia e aceite, leva um minuto." Para a recepção: "Peça ao responsável da conta para aceitar."
- "Início" (título) e a saudação logo abaixo competem. Com passos pendentes, a saudação pode ser o título.

---

## 4. Acabamento

| # | Onde | O que acontece | Como deve ficar |
|---|---|---|---|
| N13 | Menu do nome (topo) | Esc não fechou o menu nos dois testes; clicar fora fecha | Esc fecha e devolve o foco ao botão |
| N14 | Sair | Aparece no pé do menu lateral e no menu do nome | Manter só no menu do nome; o pé do menu fica com "Fale com a gente" |
| N15 | Início › barra de progresso | Em "0 de 4" é um contorno fino e vazio: parece campo de texto | Trilho preenchido em cinza claro, 8 px, sem contorno |
| N16 | Início › botões dos passos | Larguras de 120, 125, 125 e 147 px, alinhados à direita: borda esquerda irregular | Mesma largura para os quatro (150 px) |
| N17 | Início › "Como testar" | Abre a instrução, mas o botão não indica que abre e fecha | Seta no botão ou "Ver como testar / Esconder" |
| N18 | Topo › "WhatsApp: não conectado" | Bolinha cinza-escura; é link, mas não parece | Bolinha âmbar quando falta conectar, vermelha quando caiu, verde quando ok; sublinhar ao passar o mouse |
| N19 | Configurar a IA | Título "Conecte o WhatsApp da clínica primeiro" e frase "Primeiro conecte o WhatsApp da clínica; depois…": a mesma coisa duas vezes | Título "Falta conectar o WhatsApp" e frase "Depois disso você ajusta aqui como a IA responde." |
| N20 | Equipe › lista | "Último acesso: 28/11/2026"; linha divisória sobrando abaixo da única pessoa | "Último acesso: ontem" (ou data e hora); sem linha depois do último item |
| N21 | Equipe › convite | O subtítulo da página e o texto do formulário repetem "entra com o e-mail e escolhe a própria senha no primeiro acesso" | No formulário, só o que é novo: "Você recebe uma senha provisória para passar à pessoa." |
| N22 | Minha conta › Documentos | "Ler o documento" tem peso de texto normal; os outros botões são em negrito | Um estilo de link para todo o painel |
| N23 | Meu WhatsApp › passo 2 | "Aparelhos conectados › Conectar um aparelho": o caminho muda entre Android e iPhone | Uma linha: "No Android, toque nos três pontinhos; no iPhone, em Configurações" |

---

## 5. O que ficou bom e deve ser preservado

- Um único botão coral por tela, sempre a ação que faz a clínica avançar.
- Estados vazios com frase e ação ("Conecte o WhatsApp da clínica para as conversas aparecerem aqui.").
- "Seus números aparecem aqui depois da primeira conversa." no lugar dos zeros.
- A frase "Você continua usando o WhatsApp no celular normalmente. Dá para desconectar quando quiser."
- Validação escrita no convite, com foco no primeiro campo errado.
- "Fale com a gente" com o ícone de "abre fora".
- Contraste medido no tema claro: botão principal 4,9; item ativo do menu 5,3; texto de apoio 7,1; botão desabilitado 5,2.

---

## 6. Ordem

1. **N1 e N2** (conteúdo): preencher ou retirar as lacunas dos seis documentos, renderizar o markdown, limpar a Ajuda. Depende de você e da Ju, não só de código.
2. **N3 a N6** (o passo do termo): um nome só, versão nova explicada, botão apagado com motivo, aceite consciente.
3. **N9, N7 e N8** (casco): topo e menu fixos, 16 px antes de cada ação, um eixo de alinhamento.
4. **N10 a N12** (Minha conta, Plano, saudação).
5. **N13 a N23** junto com cada tela tocada.

Depois disso, a vistoria que falta é no celular da Ju e com um número de teste conectado: conversa aberta, QR e Configurar a IA ainda não foram vistos com dados.
