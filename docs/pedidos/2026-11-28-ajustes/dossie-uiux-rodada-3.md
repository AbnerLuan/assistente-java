# Deu Retorno — dossiê de UI/UX, rodada 3: entrada e cadastro (29/11/2026, 8h)

Vistoria do dono das telas públicas (cadastro, login, esqueci a senha, confirmação de e-mail, termos), em computador e em celular (375×812). Nada foi enviado.

## Veredito
A entrada está no melhor nível do produto. O que falta é pouco e concentrado no login (fala "usuário" para quem entra com e-mail e não reage a campos vazios), num botão ilegível na tela de link vencido, e numa contradição entre o que os Termos dizem e o que o cadastro faz. No painel, os seis documentos de Minha conta aparecem em markdown cru com nota interna à vista.

## Telas públicas — o que corrigir
| # | Tela | O que acontece | Como deve ficar |
|---|---|---|---|
| E1 | Login | O campo se chama "Usuário", o subtítulo diz "Entre com o seu usuário e senha" e o divisor "ou com seu usuário". A clínica entra com e-mail; o painel chama de "E-mail de acesso" | "E-mail", "Entre com seu e-mail e senha", "ou com seu e-mail". Se a equipe ainda usa login que não é e-mail, o campo aceita os dois, mas o rótulo fala com o cliente |
| E2 | Login | Clicar em "Entrar" com tudo vazio não faz nada: sem mensagem, sem foco no campo | "Digite seu e-mail." e "Digite sua senha." sob os campos, foco no primeiro vazio, como no cadastro |
| E3 | Login | Sem botão de mostrar a senha (o painel já tem) | Olho no campo |
| E4 | Link de confirmação vencido | O botão "Criar conta" tem texto rgb(180,50,15) sobre fundo rgb(255,90,54): contraste 1,99 | Texto escuro, como nos outros botões principais (4,9) |
| E5 | Link de confirmação vencido | "Link vencido ou já usado. Peça um novo link criando a conta de novo." Trata igual quem já confirmou e quem deixou vencer, e manda refazer o cadastro | Dois caminhos: "Já confirmei: Entrar" e "Enviar outro link" com o campo de e-mail |
| E6 | Esqueci a senha | Subtítulo "Conta do Deu Retorno": não diz o que vai acontecer | "Digite o e-mail da sua conta. Enviamos um link para você criar uma senha nova." |
| E7 | Cadastro × Termos de uso | Os Termos dizem: "Para criar uma conta, você marca a caixa 'Li e aceito os Termos de uso'… A caixa nunca vem marcada." O cadastro não tem caixa: diz "Ao confirmar o e-mail, você lê e aceita os Termos". Se a caixa estiver na tela seguinte, está certo; se não, o documento descreve um aceite que não existe | Conferir a tela de senha. Tela e documento têm de dizer a mesma coisa |
| E8 | Login, esqueci a senha, link vencido e termos | O bloco de venda ("TESTE DE 30 DIAS — Quem chama no WhatsApp recebe resposta em 1 minuto.") aparece em todas. No celular ocupa 232 dos 812 px antes do conteúdo | Bloco de venda só no cadastro. Nas outras, cabeçalho curto com o logo |
| E9 | Todas | A cada carregamento a aba mostra "Assistente - Painel" por um instante (o `<title>` do index.html) | `<title>` do index.html igual a "Deu Retorno" |
| E10 | Termos (públicos) | Título da aba genérico ("Termos · Deu Retorno"); sem "voltar"; 6.652 px de altura no celular sem índice; "CNPJ (a informar)" e "vigente desde 01/12/2026" | Aba com o nome do documento; link "Voltar"; índice das seções no topo. O CNPJ e a data dependem do dono |
| E11 | Cadastro | Textos de 12 e 13 px: "Você recebe um e-mail para confirmar a conta.", "30 dias de teste…", a linha dos termos, "Conversa de exemplo", "DEPOIS DO CADASTRO" | 14 px, como no painel |
| E12 | Cadastro › "Depois do cadastro" | "3. A gente configura e libera o acesso." Mas, liberado o acesso, o painel pede quatro passos à clínica. E "Conte sobre o seu negócio" aqui vira "clínica" no formulário | "3. A gente libera o acesso e você conecta o WhatsApp." Um termo só: negócio ou clínica |
| E13 | Login | "Criar conta" aparece duas vezes (topo e abaixo do botão) | Uma vez, no topo |
| E14 | Rota que não existe | Vai para o login sem avisar | "Página não encontrada" com botão para o início |

## O que está bom (manter)
Google em primeiro lugar, de largura cheia; "Dois campos agora. O resto a gente pergunta depois."; erros escritos e específicos; "30 dias de teste. A cobrança só começa no dia 31."; no celular, botão sem rolar e alvos de 48 px; raiz levando ao login; Termos v2 renderizados.

## Painel do cliente
- **N1 (grave):** em Minha conta › Documentos, os seis documentos (versão 1, aceitos em 28/11 pelo cliente de teste) aparecem em markdown cru numa caixa de 288 px, com campos entre colchetes, links do Obsidian, "A CONFIRMAR" e "Nota interna". A versão 2 pública já está limpa. "Ler o documento" deve abrir a mesma tela de leitura pública (`/termos/{documento}/{versão}`), não a caixa crua. A versão 1 não pode ser servida a ninguém além deste cliente de teste. Antes da primeira clínica, confirmar que o cadastro e a ativação gravam o aceite da versão 2.
- **Contraste nos três temas:** aprovado (nada abaixo de 4,5).
- **Acessibilidade:** faltam um link "Pular para o conteúdo" e `aria-current` no item ativo do menu do cliente (hoje é só classe e cor).

## Ordem sugerida
E4 e E2; E1, E3, E6, E13; N1; E7; E8, E9, E10; E5, E11, E12, E14.
