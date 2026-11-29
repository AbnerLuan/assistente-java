# Pedido do dono (28/11/2026): ajustes no cadastro, na marca e nos menus

Vistoria feita em produção (`app.deuretorno.com.br`, perfil ATENDIMENTO) e conferida na `origin/main` em `787b2e73` (PR #77). As três imagens desta pasta são as telas de hoje:

- `01-aguardando-ativacao.png`: `/conta/aguardando`
- `02-ativacao-passo-1.png`: `/conta/ativacao`, passo 1
- `03-ativacao-passo-2.png`: `/conta/ativacao`, passo 2

Siga o fluxo do repositório (`CLAUDE.md`): uma spec por vez, `/abner:spec` → `/abner:entrega` → PR. Proponho **três specs, nesta ordem**. Antes de começar cada uma, confira os achados abaixo na `main` atual (podem ter mudado) e me devolva o plano com o que confirmou e o que não confirmou. Onde eu marquei **Decisão**, escreva a decisão na spec com a recomendação e espere o meu OK só se discordar dela.

Regra para tudo: o app serve dois perfis. Marca, favicon, título e textos "Deu Retorno" valem **só no ATENDIMENTO**; o PESSOAL continua "Assistente". Nenhuma mudança de comportamento no PESSOAL.

---

## Spec 1 — Correções sem mudar o fluxo (urgente, antes da 1ª clínica)

### 1.1 Política de privacidade publicada como rascunho ⛔
- Achado: `src/main/resources/termos/privacidade/1.md` vai ao ar com `[RAZÃO SOCIAL]`, `[CNPJ]`, `[ENDEREÇO]`, `[E-MAIL DO ENCARREGADO]`, `[TELEFONE]`, `[NOME]`, `[DATA]`, vários `[A CONFIRMAR: ...]`, o link de Obsidian `Volta para [[Jurídico]]` e, na última linha, uma **"Nota interna (não publicar)"**. O cadastro (`conta/cadastro.page.ts`) linka para ela.
- Achado: `TermosController` (`GET /api/conta/termos/{documento}/{versao}`) responde `text/markdown`. O link abre em aba nova como texto cru: é a "página feia".
- Fazer:
  1. Varrer os seis documentos de `src/main/resources/termos/` atrás do mesmo problema e me listar **todos** os campos entre colchetes e notas internas, por documento, para eu preencher. Não invente valor nenhum.
  2. Tirar de todos o que nunca pode ser publicado: notas internas, links `[[...]]`, cabeçalho de navegação do cofre.
  3. Criar um teste que reprova a subida se um documento vigente tiver `[A CONFIRMAR`, `[[`, `Nota interna` ou um campo em maiúsculas entre colchetes.
  4. Tela pública de leitura no Angular (por exemplo `/termos/:documento`), com a moldura da marca (`MolduraDeEntrada`, classes `dr-`), markdown renderizado, título, versão e data, boa no celular. O cadastro, o passo "Termos" da ativação e `conta/termos` passam a apontar para ela. A rota da API continua como está (contrato estável).
- **Decisão:** texto alterado = versão nova do documento (o aceite guarda versão e resumo do texto). Recomendo publicar como versão 2 e manter a 1 no histórico.

### 1.2 Favicon, título e nome "Assistente"
- Achado: `frontend/public/favicon.svg` é o balão verde genérico herdado do Python; `index.html` tem `<title>Assistente - Painel</title>`; "Assistente" está fixo em `layout/shell.ts` (linha ~211, `otz-topbar__marca`), `login/login.page.ts`, `entrar/entrar.page.ts`, `senha/senha.page.ts` e `senha/sem-acesso.page.ts`.
- Fazer: no ATENDIMENTO, favicon (svg, ico, apple-touch) e nome "Deu Retorno" nessas cinco telas, e título da aba no formato "Tela · Deu Retorno". Use os arquivos de marca da spec Y (`frontend/public/marca/`, `docs/specs/y-cadastro-marca.md`); se faltar o símbolo quadrado para o favicon, me avise em vez de desenhar um. No PESSOAL nada muda.
- Conferir em produção que o favicon carrega de fato (o app é servido sob `/admin`; veja se `href="favicon.svg"` resolve com o `base href`).

### 1.3 Telas da ativação fora da marca (imagens 01, 02 e 03)
- Achado: `conta/aguardando.page.ts` e `conta/ativacao.page.ts` ainda usam `TelaEntrada` e as classes `otz-`; o cadastro já usa `MolduraDeEntrada` e `dr-` (spec Y). Por isso os botões destoam: "Preencher o formulário" e "Sair" colados, empilhados e sem hierarquia (imagem 01); "Voltar"/"Continuar" no estilo antigo (imagem 03).
- Fazer: levar as duas telas (e `verificar`, `senha-da-conta`, `google`, se ainda estiverem no estilo antigo) para a moldura e os componentes `dr-`. Na espera: uma ação principal de largura cheia, "Sair" como link discreto, os três passos com o componente `PassosDoCadastro`, espaçamento correto entre a lista e o botão.

### 1.4 CNPJ ou CPF sem máscara nem limite (imagem 02)
- Achado: o campo `documento` é `tipo: 'texto'`, `maxlength="150"`, sem máscara. O servidor (`FormularioDeAtivacao`) só confere 11 ou 14 caracteres alfanuméricos, sem dígito verificador. `99999999999` passa.
- Fazer: máscara enquanto digita (CPF até 11, CNPJ acima disso; aceitar o CNPJ alfanumérico novo), `inputmode` adequado, limite de caracteres, validação do dígito verificador **no front e no servidor**, recusa de sequência repetida, mensagem de erro específica ("CNPJ inválido"). O valor salvo continua sem pontuação.

### 1.5 WhatsApp sem máscara nem tratamento (imagem 03)
- Achado: campo `whatsapp` com `maxlength="30"`, sem máscara; aceita `44999999999`.
- Fazer: máscara `(DD) 9XXXX-XXXX`, só dígitos, DDD válido, 11 dígitos com o 9 (celular), recusa de sequência repetida, erro específico. Normalizar no servidor com o que já existe em `base/whatsapp/Telefones.java` e gravar no formato que a conexão usa (55 + DDD + número). Avisar se o número já está em outro cadastro.
- Aproveitar no passo 2: "Horário de atendimento" é um textarea livre. Trocar por dias e faixas (o painel do número já tem esse componente em `numeros/numero/aba-horario`) se couber sem mudar o contrato; se mudar, deixe para a spec 3 e diga.

### 1.6 Menus da equipe (admin)
- Achado: em `layout/shell.ts`, Clientes, Cadastros, Novo cliente e Termos existem só dentro do menu da conta (clique no nome, `shell__conta-item`). Não têm item no menu algum: `equipe/planos`, `equipe/cobranca/previa`, `equipe/clientes/aceite`.
- Fazer: grupo **"Deu Retorno"** no menu lateral do ATENDIMENTO, só para a equipe (`master`), com Clientes, Cadastros (com contador dos que aguardam aprovação), Planos e preços e Prévia da régua. "Novo cliente" e "Registrar aceite" viram botões dentro de Clientes. Cada item aparece só com a chave correspondente ligada (suporte, cobrança); com a chave desligada, não aparece link que dê 404.
- Entregar junto um inventário: tabela de **todas** as rotas de `app.routes.ts` × onde aparecem no menu × chave e função que as liberam. Rota sem entrada e sem motivo é defeito.

### 1.7 Menus do painel do cliente
- Achado: o menu vem de `PainelDoCliente.menu(funcoes)`; no celular, Configurar a IA, Meu WhatsApp, Relatórios, Equipe, Plano e Ajuda ficam atrás do "Mais"; Relatórios depende de `assistente.relatorios.ativo`; não existem telas de Retomadas nem de Agenda, embora o Início mostre "Clientes retomados" e "Próximos passos marcados".
- Fazer: com o usuário responsável de um cliente recém-aprovado (permissões padrão de `PropriedadesDaConta`), listar o que ele vê no desktop e no celular e o que só abre por link. Corrigir: tudo o que ele pode usar aparece no menu; no desktop, tudo visível sem "Mais". Incluir no inventário do item 1.6.
- **Decisão:** Retomadas e Próximos passos como telas próprias ficam fora desta spec; me diga só o tamanho.

### 1.8 Conversa do atendimento: caixa de mensagem por cima do histórico
- Achado (produção, 1920×889): em `/atendimento/:id` a caixa "Mensagem" e o botão Enviar ficam sobre a lista; há mensagens visíveis acima e abaixo da caixa. A lista `ol.atendimento-conversa__mensagens` media 505 px de altura para 1136 de conteúdo e vazava por baixo do formulário. As abas do painel direito (Situação, Transferências e eventos, Respostas da IA) mostram barras de rolagem.
- Fazer: coluna flex com o histórico rolando sozinho (`min-height: 0`) e o formulário fixo embaixo; abrir rolado na última mensagem; abas sem barra de rolagem. Conferir se `cliente/conversa.page.ts` tem o mesmo defeito. Teste em 1366×768, 1920×889 e 360×740.

### 1.9 Portas de entrada
- Achado (produção, à tarde): `https://app.deuretorno.com.br/` devolveu `{"status":"ok"}`; `/cadastro` na raiz não carregou (o app vive em `/admin`); rota inexistente dentro do app volta em silêncio para a tela inicial.
- Fazer: a raiz do domínio redireciona para o app (login ou tela inicial); a saúde vai para um caminho próprio (ajustar o que a esteira e o `atualizar-java.sh` consultam). Os endereços públicos (`/cadastro`, `/login`, `/termos/...`) funcionam nos caminhos que a página de vendas e os e-mails usam: confira os links gerados em `conta/links-de-conta.ts` e nos e-mails. Rota inexistente mostra "Página não encontrada" com botão para o início.

---

## Spec 2 — Primeira tela do cliente com orientação

- Achado: `cliente/inicio.page.ts` abre com os números da promessa e deixa os "Primeiros passos" **no fim da página**. Para a clínica recém-aprovada tudo é zero, "—" ou "Em breve": tela vazia e sem direção. A espera (`conta/aguardando`) tem o mesmo problema antes da aprovação.
- Fazer:
  1. Enquanto os primeiros passos não estiverem completos, eles são o topo e o centro do Início: "Falta X de 4", um passo por linha com o que é, quanto tempo leva e **um botão para o próximo passo** (aceitar o termo → conectar o WhatsApp → revisar as instruções → fazer a conversa de teste). Os números descem ou somem até existir a primeira conversa.
  2. Com tudo feito e sem dados, estado vazio que explica o que vai aparecer e quando. Nada de "Em breve": o cartão de uma função desligada não aparece.
  3. Na espera, depois de enviar o formulário: o que acontece agora, em quanto tempo a equipe responde, o que deixar pronto (celular da clínica em mãos para o QR) e o contato do suporte.
  4. Saudação com o nome da pessoa e o da clínica.

---

## Spec 3 — Cadastro sem travar no e-mail e Google em primeiro lugar (muda contrato)

- Hoje (C2 + spec Y): nome e e-mail → resposta 202 → a pessoa precisa abrir o e-mail → o link abre a tela de senha e aceite → só então entra. Quem não acha o e-mail não continua.
- Pedido: **a confirmação do e-mail não trava o cadastro.** A pessoa cria a conta, entra na hora e preenche o formulário de ativação; a confirmação é pedida depois.
- Fazer:
  1. Cadastro com nome, e-mail e senha (ou Google) abre a sessão na hora e leva direto ao formulário de ativação.
  2. Faixa "Confirme seu e-mail" com reenviar e trocar e-mail, na espera e no formulário. A confirmação é exigida **antes de a equipe aprovar** (a ficha do cadastro mostra "e-mail não confirmado" e bloqueia o aprovar) e antes de conectar o número.
  3. O aceite dos Termos de uso e da Política passa para a tela do cadastro (caixa de seleção), já que deixa de existir o "quem abre o link aceita".
- **Decisões a escrever na spec (minha recomendação entre parênteses):**
  - E-mail já cadastrado: hoje a resposta é sempre 202 para não revelar contas. Com sessão imediata isso muda. (Recomendo: mesma tela de sucesso e, para e-mail existente, nenhuma sessão nova e um e-mail "você já tem conta, entre por aqui".)
  - Conta nunca confirmada: (expurgo em 7 dias, com um lembrete no dia 1 e no dia 3).
  - Abuso: manter a isca e o limite por IP; conta não confirmada não dispara nenhum outro e-mail nem aparece para a equipe como pronta.
- Google:
  - Achado: `BotaoDoGoogle` já está no topo do cadastro e do login, mas só aparece se `GET /api/conta/config` responder `google: true`, o que depende de `assistente.conta.google.ativo` e das credenciais na VPS.
  - Fazer: conferir por que não aparece em produção (chave, credenciais, URI de retorno no Google Cloud) e me passar o passo a passo do que falta do meu lado. Botão do Google como primeira ação, de largura cheia, no cadastro e no login. Conta criada pelo Google nasce com o e-mail confirmado e vai direto ao formulário.

---

## Como entregar

- Para cada spec: plano curto antes; depois, capturas de antes e depois das telas tocadas em 360 px e em desktop.
- Contrato da API (`docs/contrato/`), golden e painel atualizados juntos quando a rota mudar (só a spec 3 e, talvez, o 1.9).
- Não ligue nem desligue chave em produção sem me avisar.
