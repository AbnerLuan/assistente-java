# Deu Retorno — dossiê de UI/UX, rodada 4: painel no celular e cadastro de ponta a ponta (29/11/2026, 8h30)

Duas frentes novas, as duas com imagem:

1. **Painel do cliente em tamanho de celular** (400×858), no Chrome do Deu Retorno, sessão "Cliente Teste": as nove telas e o menu "Mais".
2. **Cadastro completo**, no Chrome do Abner, com "Continuar com o Google": tela do Google, aceite, espera, os quatro passos do formulário de ativação e o envio para aprovação.

## 0. O que eu fiz na sua conta (leia antes)

- **Criei um cadastro de teste** com a conta Google `abnerldsantos@gmail.com`. Dados: clínica "Clínica Teste Vistoria (apagar)", razão social "Teste Vistoria UX Ltda", CNPJ de exemplo 11.222.333/0001-81, Ponta Grossa, WhatsApp fictício (42) 98765-4321.
- **Aceitei seis documentos** em nome desse cadastro (Termos e Política na criação; contrato, acordo de dados, termo do teste e termo de risco no envio), todos na versão 2.
- **O cadastro está na fila "Cadastros para aprovar".**
- **A sessão de administrador do Chrome do Abner foi substituída** pela desse cliente pendente. Para aprovar o cadastro (e para eu ver o painel da equipe), você precisa entrar de novo como administrador; eu não digito senha.
- Parei na tela "Recebemos o seu cadastro". Não vi: aprovação, e-mail de liberação, primeiro acesso do cliente aprovado, nem o painel da equipe.

---

## 1. Veredito

O cadastro pelo Google leva quatro cliques e uma caixa até a tela de espera, as máscaras e validações de CPF, CNPJ e celular funcionam, e os links do formulário já apontam para a versão 2 dos termos. O painel no celular está organizado e sem rolagem lateral.

Dois problemas pesam: **o botão principal da primeira tela depois do cadastro é ilegível** (o mesmo defeito do "link vencido", agora no caminho de todo cliente novo), e **o termo de risco no celular é lido por uma janela de 288 px**. O resto é repetição de informação e acabamento.

---

## 2. Cadastro de ponta a ponta

### Corrigir primeiro

| # | Tela | O que acontece | Como deve ficar |
|---|---|---|---|
| C1 ⛔ | Espera, antes do formulário | O botão **"Preencher o formulário"** tem texto `rgb(180, 50, 15)` sobre `rgb(255, 90, 54)`: **contraste 1,99**. É a única ação da tela. O defeito é de todo botão principal feito com link (`<a class="dr-botao">`): é o mesmo do "Criar conta" na tela de link vencido | Texto escuro em todo `dr-botao`, seja `<a>` ou `<button>`. Um teste que confira a cor nos dois casos |
| C2 | Formulário, ao avançar | A página **não volta ao topo** ao trocar de passo. Os passos 2 e 3 abriram com o título e o "Passo 2 de 4" fora da tela | Rolar ao topo e pôr o foco no título do passo |
| C3 | Formulário, erros | "Continuar" com tudo vazio mostra quatro vezes **"Preencha este campo."** e uma faixa "Corrija os campos marcados." que **continua na tela depois de corrigir**. O foco não vai ao primeiro erro, e a faixa empurra os campos para baixo | Mensagem por campo ("Digite o nome da clínica."), foco no primeiro erro, faixa some quando não há mais erro |
| C4 | Tela do Google | O Google apresenta o app como **"deuretorno.com.br"**, sem nome nem logo ("Fazer login no serviço deuretorno.com.br") | Na tela de consentimento do Google Cloud: nome "Deu Retorno" e o logo |

### Texto e estrutura

| # | Tela | O que acontece | Como deve ficar |
|---|---|---|---|
| C5 | "Entrar com Google" (aceite) | O título diz "Entrar" para quem está criando a conta; não mostra qual conta Google foi usada; "leia e aceite os documentos abaixo" para links que estão na mesma linha | "Quase lá, Abner" com o e-mail embaixo; "Para criar a conta, leia e aceite:" |
| C6 | Espera (antes e depois do formulário) | A mesma informação três vezes: o título, o quadro "Onde você está" (1, 2, 3) e, logo abaixo, três linhas em 13 px ("E-mail confirmado", "Formulário de ativação: não preenchido", "Aprovação da equipe: depois do formulário") | Só o quadro, com ✓ no que está feito e "Agora" no atual |
| C7 | Quadro de passos | O passo 1 aparece como ordem, "Confirme seu e-mail.", mesmo já feito, e sem ✓. Quem entrou pelo Google nunca confirmou e-mail | "E-mail confirmado ✓" (ou "Conta criada ✓" no caminho do Google) |
| C8 | Formulário | O quadro "FALTA POUCO" se repete embaixo de cada um dos quatro passos, sempre com "Agora" no item 2. O progresso real ("Passo 1 de 4") está em 12 px, sem barra | Tirar o quadro do formulário; barra de progresso de quatro partes no topo |
| C9 | Passo 1 | "Razão social" obrigatória logo depois do nome. Muita dona de clínica não sabe de cor, ou é MEI/CPF | Opcional, ou "Igual ao nome da clínica" marcado por padrão; pedir depois de CPF/CNPJ |
| C10 | Passo 1 | Dica do documento: "Só os números (o CNPJ novo também tem letras). A pontuação entra sozinha." | "Digite só os números." |
| C11 | Passo 2 | "Tipo de clínica" é uma lista com **uma opção** ("Estética") | Esconder enquanto houver um nicho só |
| C12 | Passo 2 | "Conversas novas por dia" sem dizer para que serve; "Horário de atendimento" em texto livre | "Quantas pessoas novas chamam por dia, mais ou menos?"; horário com dias e faixas, como no painel |
| C13 | Passo 3 | "Serviços e preços" é o campo mais difícil do cadastro e vem vazio, sem exemplo | Exemplo dentro do campo ("Limpeza de pele: R$ 150. Avaliação: gratuita…") e a frase "Pode ser do seu jeito; a gente organiza" |
| C14 | Todos os passos | Três saídas embaixo do botão: "Voltar", "Voltar para a tela de espera" e "Sair" | "Voltar" e, discreto, "Continuar depois" |
| C15 | Passo 4 | Quatro caixas de aceite, depois das duas do cadastro: seis aceites. Linhas de 20 px de altura, coladas | Uma caixa: "Li e aceito os quatro documentos abaixo", com os links em lista e uma linha em português claro sobre cada um. Confirmar com o advogado se um aceite conjunto serve |
| C16 | "Recebemos o seu cadastro" | Conteúdo bom ("A equipe responde em até 24 horas", "deixe pronto: o celular da clínica…"), mas em 13 px, depois do quadro e das três linhas repetidas; o link "WhatsApp" cai sozinho numa linha | Texto em 16 px logo abaixo do título; "Fale com a gente pelo WhatsApp ou por e-mail" numa linha |
| C17 | Todo o fluxo | Textos de 12 e 13 px: dicas dos campos, "Passo X de 4", linhas de situação | 14 px no mínimo |

### O que está bom
- Do clique no Google à tela de espera: quatro cliques e uma caixa.
- Caixa de aceite dos Termos e da Política no caminho do Google, nunca pré-marcada, com erro claro ("Aceite os documentos para continuar."). Resolve, nesse caminho, a dúvida E7 da rodada 3.
- CPF e CNPJ com máscara automática e dígito verificador ("CPF inválido").
- Celular com máscara e mensagem que ensina: "Falta dígito: use DDD e 9 números, como (11) 91234-5678".
- Os quatro links do passo 4 abrem a versão 2, limpa.
- A tela final diz o prazo (24 horas) e o que deixar pronto.

---

## 3. Painel do cliente no celular (400×858)

Sem rolagem lateral nas telas medidas; no Início nenhum texto fica abaixo de 14 px; botões de largura cheia com 48 px.

| # | Onde | O que acontece | Como deve ficar |
|---|---|---|---|
| M1 ⛔ | Meu WhatsApp › termo | O termo de risco (2.712 px de texto, ainda em markdown cru) é lido numa **caixa de 288 px com rolagem própria**, dentro de uma página que também rola. No celular, o dedo rola a página em vez da caixa | Texto do termo inteiro na página, renderizado; "Li e aceito" fixo no pé da tela |
| M2 | Topo | Só o nome da clínica. A situação do WhatsApp e o nome da pessoa, que existem no computador, somem | Bolinha da situação do WhatsApp à direita |
| M3 | Barra inferior | "Esperando você" quebra em duas linhas e desalinha dos outros três | "Esperando", com o contador |
| M4 | Barra inferior | Em Configurar a IA, Meu WhatsApp, Equipe, Plano, Ajuda e Minha conta **nenhum item fica marcado**: a pessoa não sabe onde está | "Mais" marcado quando a tela atual está dentro dele |
| M5 | Menu "Mais" | Lista corrida de oito itens, sem os blocos do computador (Ajustes, Conta), sem escurecer o fundo; abre por cima do conteúdo | Os mesmos blocos, fundo escurecido, toque fora fecha |
| M6 | Início | "Início" e a saudação ocupam 200 px antes do primeiro passo; cabem dois passos e meio na primeira tela | Com passos pendentes, a saudação é o título |
| M7 | Início | Os quatro botões dos passos têm o mesmo tamanho; só a cor separa o próximo dos outros | Botão só no próximo passo; os demais, linha com seta |
| M8 | Minha conta | 2.772 px de altura. Documentos são cartões dentro de cartão, seis vezes | Lista simples, uma linha por documento |
| M9 | Minha conta › Logo | O campo de arquivo corta o texto: "Escolher arquivo Nenhum ar…ivo escolhido"; "Enviar o logo" apagado | Um botão "Escolher logo" |
| M10 | Minha conta | "Salvar o nome" em coral, na mesma tela de "Trocar senha" e "Enviar o logo": três ações de peso parecido | Salvar o nome ao sair do campo, com "Salvo" |
| M11 | Plano | O "0" do uso em coral parece alerta; a barra vazia é só um contorno | Número na cor do texto; trilho preenchido |
| M12 | Equipe e Minha conta | Campos com linha embaixo; no cadastro e na ativação, campos com caixa. Dois estilos de campo no mesmo produto | Um estilo (o de caixa, do cadastro) |
| M13 | Início | O link "Fale com a gente" quebra no meio ("Fale com a / gente") | Não quebrar o link |
| M14 | Todas | O rodapé "Deu Retorno" encosta na barra inferior | 16 px de respiro, ou tirar o rodapé no celular |

---

## 4. Ordem

1. **C1**: cor do texto nos botões feitos com link. Afeta todo cliente novo.
2. **M1**: termo inteiro na página, no celular e no computador (junta com a N1 e a W4).
3. **C2 e C3**: topo ao trocar de passo; erros específicos com foco.
4. **M3 e M4**: barra inferior.
5. **C6, C7, C8**: uma só indicação de progresso, com ✓.
6. **C4**: nome e logo na tela do Google (é configuração, não código).
7. O restante, tela a tela.

## 5. O que falta

- **Aprovar o cadastro de teste**: precisa de você logado como administrador. Com isso vejo a fila, a ficha do cadastro, a aprovação, e depois o primeiro acesso do cliente aprovado.
- **Cadastro por e-mail** (tela "Confira seu e-mail", link, senha): não percorrido; só o caminho do Google.
- **Cadastro e ativação no celular**: vi só o cadastro em 375 px, na rodada 3.
- **Apagar o cadastro de teste** quando terminar.
