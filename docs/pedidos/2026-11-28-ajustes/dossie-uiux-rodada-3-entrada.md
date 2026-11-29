# Deu Retorno — dossiê de UI/UX, rodada 3: entrada e cadastro (29/11/2026, 8h)

Terceira vistoria. Desta vez cobri as **telas públicas** (cadastro, login, esqueci a senha, confirmação de e-mail, termos), em computador e em **celular (375×812)**, pelo navegador interno do Claude, que não tem sessão aberta. Depois reconferi o painel do cliente no Chrome do Deu Retorno. Nada foi enviado: não criei conta, não pedi link e não cliquei no Google.

## 0. O que foi visto e o que não foi

| Visto | Como |
|---|---|
| Cadastro, login, esqueci a senha, link de confirmação sem código, Termos de uso e Política de privacidade (versão 2) | Com imagem, em 1024×768 e em 375×812 |
| Painel do cliente (9 telas) | Só por medição; a janela do Chrome continua sem desenhar. **Nada mudou desde a rodada 2**: a W4 e a W5 ainda não estão em produção |
| Os seis documentos aceitos, em Minha conta | Abertos um a um e contados |
| Contraste nos três temas e estrutura de acessibilidade | Medidos na página |

**Não visto:** o que vem depois de "Criar minha conta" (tela "Confira seu e-mail", link, senha e aceite, formulário de ativação, tela de espera), porque exige criar uma conta; o painel do cliente no celular; o painel da equipe; telas com dados (conversa, QR, relatórios). A seção 5 diz o que preciso para cobrir cada um.

---

## 1. Veredito

A entrada está no melhor nível do produto: marca aplicada, Google em primeiro lugar, dois campos, mensagens de erro que ensinam ("Falta o final do e-mail, como em nome@clinica.com.br."), celular bem resolvido, raiz do domínio levando ao login. As páginas públicas dos termos, versão 2, estão renderizadas e limpas.

O que falta é pouco e concentrado no **login** (fala "usuário" para quem entra com e-mail e não reage a campos vazios), num **botão ilegível** na tela de link vencido, e numa contradição entre o que os Termos dizem e o que o cadastro faz. No painel, o problema dos documentos é maior do que a rodada 2 mostrou: os seis têm nota interna à vista.

---

## 2. Telas públicas

### O que corrigir

| # | Tela | O que acontece | Como deve ficar |
|---|---|---|---|
| E1 | Login | O campo se chama **"Usuário"**, o subtítulo diz "Entre com o seu usuário e senha" e o divisor "ou com seu usuário". A clínica entra com e-mail; o painel chama de "E-mail de acesso" | "E-mail", "Entre com seu e-mail e senha", "ou com seu e-mail". Se a equipe ainda usa login que não é e-mail, o campo aceita os dois, mas o rótulo fala com o cliente |
| E2 | Login | Clicar em "Entrar" com tudo vazio **não faz nada**: sem mensagem, sem foco no campo | "Digite seu e-mail." e "Digite sua senha." sob os campos, foco no primeiro vazio, como no cadastro |
| E3 | Login | Sem botão de mostrar a senha (o painel já tem) | Olho no campo |
| E4 | Link de confirmação vencido | O botão "Criar conta" tem texto `rgb(180, 50, 15)` sobre fundo `rgb(255, 90, 54)`: **contraste 1,99**. Quase não se lê | Texto escuro, como nos outros botões principais (4,9) |
| E5 | Link de confirmação vencido | "Link vencido ou já usado. Peça um novo link criando a conta de novo." Trata igual quem já confirmou e quem deixou vencer, e manda refazer o cadastro | Dois caminhos: **"Já confirmei: Entrar"** e **"Enviar outro link"** com o campo de e-mail |
| E6 | Esqueci a senha | Subtítulo "Conta do Deu Retorno": não diz o que vai acontecer | "Digite o e-mail da sua conta. Enviamos um link para você criar uma senha nova." |
| E7 | Cadastro × Termos de uso | Os Termos dizem: "Para criar uma conta, você marca a caixa 'Li e aceito os Termos de uso'… A caixa nunca vem marcada." O cadastro não tem caixa: diz "Ao confirmar o e-mail, você lê e aceita os Termos". Se a caixa estiver na tela seguinte (não vi), está certo; se não, o documento descreve um aceite que não existe | Conferir a tela de senha. Tela e documento têm de dizer a mesma coisa |
| E8 | Login, esqueci a senha, link vencido e termos | O bloco de venda ("TESTE DE 30 DIAS — Quem chama no WhatsApp recebe resposta em 1 minuto.") aparece em todas. No celular ocupa **232 dos 812 px** antes do conteúdo. Quem já é cliente não precisa ser convencido; quem lê um contrato, menos ainda | Bloco de venda só no cadastro. Nas outras, cabeçalho curto com o logo |
| E9 | Todas | A cada carregamento a aba mostra **"Assistente - Painel"** por um instante, antes de "Criar conta · Deu Retorno". É o `<title>` do `index.html`; fica no histórico e aparece em conexão lenta | `<title>` do `index.html` igual a "Deu Retorno" |
| E10 | Termos (públicos) | Título da aba genérico ("Termos · Deu Retorno") para qualquer documento; sem "voltar"; 6.652 px de altura no celular sem índice; ainda com "CNPJ (a informar)" e "vigente desde 01/12/2026" | Aba com o nome do documento; link "Voltar"; índice das seções no topo. O CNPJ e a data dependem de você |
| E11 | Cadastro | Textos de 12 e 13 px: "Você recebe um e-mail para confirmar a conta.", "30 dias de teste…", a linha dos termos, "Conversa de exemplo", "DEPOIS DO CADASTRO" | 14 px, como no painel |
| E12 | Cadastro › "Depois do cadastro" | "3. A gente configura e libera o acesso." Mas, liberado o acesso, o painel pede quatro passos à clínica. E "Conte sobre o seu negócio" aqui vira "clínica" no formulário | "3. A gente libera o acesso e você conecta o WhatsApp." Um termo só: negócio ou clínica |
| E13 | Login | "Criar conta" aparece duas vezes (topo e abaixo do botão) | Uma vez, no topo |
| E14 | Rota que não existe | Vai para o login sem avisar | "Página não encontrada" com botão para o início |

### O que está bom
- Google em primeiro lugar, de largura cheia, no cadastro e no login.
- "Dois campos agora. O resto a gente pergunta depois."
- Erros escritos, específicos, com ícone e borda, sem apagar o botão.
- "30 dias de teste. A cobrança só começa no dia 31."
- No celular, o botão "Criar minha conta" aparece sem rolar e todos os alvos têm 44 px ou mais.
- A raiz `app.deuretorno.com.br/` agora leva ao login.
- Termos versão 2: títulos, negrito, tabelas e o quadro "Pontos de atenção, em resumo" renderizados; sem colchetes nem links internos.

---

## 3. Painel do cliente: o que mudou no diagnóstico

O painel em produção é o mesmo da rodada 2; os itens N1 a N23 continuam valendo. Três acréscimos:

### N1 é pior do que parecia ⛔
Abri os **seis** documentos em Minha conta › Documentos. Todos aparecem em markdown cru, numa caixa de 288 px, e todos têm lixo de rascunho:

| Documento (versão 1, "aceito em 28/11") | Altura do texto | Campos entre colchetes | Links do Obsidian | "A CONFIRMAR" | "Nota interna" |
|---|---|---|---|---|---|
| Termos de uso | 2.808 px | 17 | 7 | 2 | 1 |
| Política de privacidade | 3.696 px | 13 | 1 | 8 | 1 |
| Contrato de serviço | 3.792 px | 17 | 11 | 5 | 1 |
| Acordo de tratamento de dados | 3.432 px | 11 | 3 | 7 | 1 |
| Termo do teste | 1.512 px | 13 | 7 | 4 | 1 |
| Termo de risco da conexão | 1.632 px | 6 | 1 | 1 | 1 |

A versão 2 pública já está limpa e bem renderizada. Então:
- "Ler o documento" deve abrir a **mesma tela de leitura pública** (`/termos/{documento}/{versão}`), não a caixa crua.
- A versão 1 não pode ser servida a ninguém além deste cliente de teste. Antes da primeira clínica, confirmar que o cadastro e a ativação gravam o aceite da versão 2.

### Contraste nos três temas: aprovado
Medido em Meu WhatsApp, trocando o tema só no meu navegador. Texto comum entre 10,5 e 15,1; apoio entre 6,2 e 8,3; botão principal 4,9; botão desabilitado 5,2; item ativo do menu 5,3 (claro), 4,7 (escuro) e 6,8 (verde). Nada abaixo de 4,5.

### Acessibilidade básica: quase toda certa
Idioma `pt-BR`, um `header`, um `nav` e um `main`, títulos em ordem, nenhum campo sem rótulo, nenhum alvo com menos de 24 px. Faltam: um link "Pular para o conteúdo" e `aria-current` no item ativo do menu (hoje é só classe e cor).

---

## 4. Ordem sugerida

1. **E4** (botão ilegível) e **E2** (login mudo): defeitos visíveis, uma tarde.
2. **E1, E3, E6, E13** (login e senha falando a língua do cliente).
3. **N1**: "Ler o documento" abrindo a tela pública; garantir versão 2 nos aceites novos.
4. **E7**: conferir a caixa de aceite contra o texto dos Termos.
5. **E8, E9, E10** (cabeçalho curto fora do cadastro, título do `index.html`, navegação dos termos).
6. **E5, E11, E12, E14**.
7. W4 e W5, que já estão com o Claude Code.

---

## 5. O que falta ver, e o que preciso para ver

| Trecho | O que impede | O que resolve |
|---|---|---|
| "Confira seu e-mail", link, senha e aceite, formulário de ativação (4 passos), tela de espera | Exige criar uma conta. Eu não crio conta sem a sua autorização, e não digito senha | Você me autoriza a criar um cadastro de teste com um e-mail seu; eu preencho nome e e-mail, você abre o link e define a senha no navegador interno, e eu sigo dali, em computador e celular |
| Painel do cliente no celular | O Chrome do Deu Retorno não aceita redimensionar; o navegador interno, que emula 375 px, não tem sessão | O mesmo login acima, feito por você no navegador interno |
| Painel do cliente com imagem | A janela do Chrome não está desenhando (as capturas dão tempo esgotado desde as 6h50) | Deixar a janela do Chrome do Deu Retorno visível e a tela ligada |
| Painel da equipe (Clientes, Cadastros, ficha, cobrança) | Está logado no outro Chrome, que você não me pediu para usar | Você dizer que posso usar o Chrome do Abner |
| Conversa aberta, QR, Configurar a IA, Relatórios | Precisam de um número conectado | Um número de teste conectado nessa conta |
