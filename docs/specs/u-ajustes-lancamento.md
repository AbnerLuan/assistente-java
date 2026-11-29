# Spec U: ajustes de cadastro, marca e menus antes da primeira clínica

## Objetivo
Corrigir o que a vistoria de 28/11 achou em produção (ATENDIMENTO, `app.deuretorno.com.br`) sem mudar o fluxo do
cadastro: termos publicados como rascunho, marca "Assistente" no ATENDIMENTO, telas da ativação fora da marca,
CNPJ/CPF e WhatsApp sem validação, menus incompletos, caixa de mensagem por cima do histórico e portas de entrada.
Pedido: `docs/pedidos/2026-11-28-ajustes/prompt-claude-code.md` (spec 1 do pedido). O PESSOAL não muda.

## Decisões
- D1. Uma spec, três PRs (decisão da sessão, 28/11): **U1** termos (itens 1.1), **U2** entrada e ativação
  (1.2 a 1.5), **U3** navegação (1.6 a 1.9). Cada PR tem os seus CAs (CAU1.x, CAU2.x, CAU3.x); a ordem de merge é
  U2, U3, U1 (o U1 espera os dados do dono).
- D2. Texto alterado = versão nova (recomendação do dono): os seis documentos ganham a **versão 2**, a 1 fica no
  histórico (`termos/<doc>/1.md` não muda, o sha256 do manifesto continua valendo para quem aceitou).
- D3. Dados do dono (28/11): razão social **Deu Retorno Ltda**, endereço **Travessa Debret, 55**, data de vigência
  **01/12/2026**, e-mail **contato@deuretorno.com.br**, encarregado **Juliana**, `juliana@deuretorno.com.br`.
  Pendentes (o dono não tem): **CNPJ**, **telefone** (chegou depois: (42) 99933-2773) e todos os
  `[A CONFIRMAR ...]`. Nada é inventado: o pendente fica no texto até o dono passar.
- D4. Consequência de D3: o teste de publicação (CAU1.3) reprova a v2 enquanto houver pendente, então **o U1 só
  entra com tudo preenchido**. A tela de leitura e a limpeza ficam prontas na branch.
- D5. Tela pública `/termos/:documento` (e `/termos/:documento/:versao`) no Angular, lendo a rota que já existe
  (`GET /api/conta/termos` e `.../{documento}/{versao}`, sem mudar o contrato); o markdown é renderizado por um
  conversor próprio e pequeno (títulos, parágrafos, listas, negrito, links), sem HTML cru do arquivo.
- D6. Marca no ATENDIMENTO: nome "Deu Retorno", título "Tela · Deu Retorno"; no PESSOAL "Assistente" e o título de
  hoje. O favicon da marca espera o símbolo quadrado que o dono vai gerar (o kit só tem o logo horizontal); até lá o
  U2 entrega o título e o nome, e a troca do favicon por perfil.
- D7. CPF/CNPJ: máscara enquanto digita (até 11 caracteres, CPF; acima, CNPJ, com o alfanumérico da IN RFB
  2.229/2024: 12 caracteres `[0-9A-Z]` + 2 dígitos), dígito verificador conferido no front e no servidor,
  sequência repetida recusada, erros "CPF inválido" e "CNPJ inválido". Gravado sem pontuação, em maiúsculas.
- D8. WhatsApp: máscara `(DD) 9XXXX-XXXX`, DDD da lista da Anatel, 11 dígitos começando por 9, sequência repetida
  recusada; o servidor normaliza para `55` + DDD + número (13 dígitos) com a regra levada para
  `base/whatsapp/Telefones` (hoje ela está em `atendimento/envios/TelefonesDoEnvio`, que passa a usá-la). Número já
  usado em outro cadastro: aviso, não bloqueio (a equipe decide na aprovação).
- D9. Horário de atendimento: o campo continua texto no contrato; se o componente de `numeros/numero/aba-horario`
  couber gerando um texto legível, entra no U2; se exigir mudar o contrato, vai para a spec 3 do pedido.
- D10. Portas (U3), só no ATENDIMENTO: `GET /` redireciona (302) para `/admin/`; a saúde passa a `GET /saude`
  (`{"status":"ok"}`), e o `deploy.yml` e o `atualizar-java.sh` passam a consultá-la; `/cadastro`, `/login` e
  `/termos/**` na raiz redirecionam para `/admin/...`. `openapi-atendimento.json` muda junto. No PESSOAL `GET /`
  continua o ping.
- D11. Rota inexistente dentro do app mostra "Página não encontrada" com botão para o início (hoje volta em silêncio).
- D12. Menu da equipe (U3): grupo "Deu Retorno" no menu lateral do ATENDIMENTO, só para `master`: Clientes,
  Cadastros (com contador dos que aguardam), Planos e preços, Prévia da régua; cada item só com a chave ligada.
  "Novo cliente" e "Registrar aceite" viram botões em Clientes.
- D13. Retomadas e Próximos passos como telas próprias ficam fora (o dono pediu só o tamanho, que vai no inventário).

## Escopo
### U1, termos
1. Versão 2 dos seis documentos: sem nota interna, sem `[[...]]`, sem cabeçalho do cofre; dados de D3 preenchidos.
2. Manifesto com a versão 2 vigente (`exige_novo_aceite: false`: ninguém aceitou a v1 em produção).
3. Teste que reprova documento vigente com `[A CONFIRMAR`, `[[`, `Nota interna` ou campo em maiúsculas entre colchetes.
4. Tela `/termos/:documento` com `MolduraDeEntrada`, título, versão, data, markdown renderizado; cadastro, passo
   "Termos" da ativação e `conta/termos` apontam para ela.

### U2, entrada e ativação
1. Marca por perfil (D6) no `index.html` (título e favicon trocados no carregamento), `layout/shell.ts`, login,
   entrar, senha e sem-acesso.
2. `aguardando`, `ativacao`, `verificar`, `senha-da-conta` e `google` na `MolduraDeEntrada` com as classes `dr-`:
   na espera, uma ação principal de largura cheia e "Sair" como link discreto; passos com `PassosDoCadastro`.
3. CPF/CNPJ (D7) e WhatsApp (D8) no front e no servidor.

### U3, navegação
1. Menu da equipe (D12) e do cliente (tudo o que o responsável pode usar está no menu; no desktop, sem "Mais").
2. Inventário: `docs/reestruturacao/inventario-rotas.md`, todas as rotas de `app.routes.ts` × menu × chave × função.
3. Conversa do atendimento (e do cliente, se tiver o mesmo defeito): histórico rola sozinho, formulário fixo embaixo,
   abre na última mensagem, abas sem barra de rolagem.
4. Portas de entrada (D10, D11).

## Fora do escopo
Mudar o fluxo do cadastro (spec 3 do pedido), primeira tela do cliente (spec 2), telas de Retomadas e Próximos
passos, desenhar o símbolo da marca, ligar ou desligar chave em produção.

## Arquivos e interfaces
- U1: `src/main/resources/termos/*/2.md`, `termos/manifesto.json`, teste em `src/test/.../conta/`,
  `frontend/src/app/termos/` (página e conversor), `conta/cadastro.page.ts`, `conta/ativacao.page.ts`,
  `conta/termos.page.ts`, `app.routes.ts`.
- U2: `frontend/src/index.html`, `layout/shell.ts`, `login/`, `entrar/`, `senha/`, `conta/*.page.ts`,
  `shared/documento/` (máscara e dígitos, novo), `base/equipe/provisionamento/FormularioDeAtivacao.java`,
  `base/whatsapp/Telefones.java`, `atendimento/envios/TelefonesDoEnvio.java`. Sem rota nova, sem migração.
- U3: `layout/shell.ts`, `cliente/` (menu), `atendimento/atendimento-conversa.page.*`, `cliente/conversa.page.ts`,
  `app.routes.ts`, controller da raiz e da saúde, `docs/contrato/openapi-atendimento.json`, `.github/workflows/deploy.yml`,
  `deploy/vps/atualizar-java.sh`.

## Critérios de aceite
### U1
- **CAU1.1** Dado qualquer documento vigente, quando lido, então não há `Nota interna`, `[[`, cabeçalho do cofre nem `[A CONFIRMAR`.
- **CAU1.2** A versão 1 de cada documento continua servida em `/api/conta/termos/{doc}/1` com o mesmo sha256.
- **CAU1.3** Um documento vigente com `[A CONFIRMAR`, `[[`, `Nota interna` ou `[CAMPO EM MAIÚSCULAS]` reprova a suíte.
- **CAU1.4** `/termos/privacidade` mostra título, versão, data e o texto renderizado na moldura da marca, sem
  rolagem horizontal em 360 px; documento ou versão inexistente mostra "Documento não encontrado".
- **CAU1.5** Os links do cadastro, do passo "Termos" da ativação e de `conta/termos` abrem `/termos/...`.

### U2
- **CAU2.1** No ATENDIMENTO, as cinco telas mostram "Deu Retorno" e o título da aba é "Tela · Deu Retorno"; no
  PESSOAL, "Assistente" e o título de hoje.
- **CAU2.2** Com o símbolo quadrado no repo, o favicon (svg, ico, apple-touch) do ATENDIMENTO é o da marca e
  carrega sob `/admin/`; o do PESSOAL não muda.
- **CAU2.3** As telas da ativação usam `MolduraDeEntrada` e nenhuma classe `otz-`; na espera há um só botão
  principal de largura cheia e "Sair" é link.
- **CAU2.4** CPF e CNPJ com máscara, limite e `inputmode`; dígito errado, sequência repetida e tamanho errado dão
  "CPF inválido"/"CNPJ inválido" no front e 422 no servidor; o CNPJ alfanumérico válido passa; o salvo não tem pontuação.
- **CAU2.5** WhatsApp com máscara; DDD inexistente, sem o 9, tamanho errado e sequência repetida dão erro no front
  e 422 no servidor; o salvo é `55` + 11 dígitos; número usado em outro cadastro mostra aviso.
- **CAU2.6** Nada muda no PESSOAL (testes do PESSOAL e contrato verdes).

### U3
- **CAU3.1** O master vê o grupo "Deu Retorno" com os itens das chaves ligadas; com a chave desligada, o item some.
- **CAU3.2** O contador de Cadastros mostra os que aguardam aprovação.
- **CAU3.3** O responsável vê no menu tudo o que pode usar; no desktop nada fica atrás de "Mais".
- **CAU3.4** O inventário lista toda rota de `app.routes.ts`; rota sem entrada no menu tem motivo escrito.
- **CAU3.5** Em 1366×768, 1920×889 e 360×740, a conversa abre na última mensagem, o histórico rola sem passar por
  baixo do formulário e as abas não têm barra de rolagem.
- **CAU3.6** No ATENDIMENTO `GET /` dá 302 para `/admin/`, `GET /saude` dá `{"status":"ok"}`, `/cadastro`, `/login`
  e `/termos/x` na raiz levam ao app; no PESSOAL `GET /` segue o ping.
- **CAU3.7** Rota inexistente no app mostra "Página não encontrada" com botão para o início.

## Testes exigidos
- U1: teste Java dos documentos vigentes (CAU1.1, CAU1.3) e do histórico (CAU1.2); spec Angular da tela e dos links
  (CAU1.4, CAU1.5); conversor de markdown com HTML no texto (escapado).
- U2: spec Angular da marca por perfil (CAU2.1), das telas (CAU2.3), da máscara e dos dígitos (CAU2.4, CAU2.5, com
  CPF/CNPJ válidos e inválidos, alfanumérico, sequências, DDD inválido); teste Java do `FormularioDeAtivacao` e do
  `Telefones` (422, normalização, unicode); suíte do PESSOAL (CAU2.6).
- U3: spec Angular do menu (CAU3.1 a CAU3.3), do "não encontrada" (CAU3.7); teste Java da raiz e da saúde por perfil
  (CAU3.6), contrato das rotas; teste do workflow em `deploy/tests` com a saúde nova; screenshots (CAU3.5).

## Verificação ponta a ponta
`python scripts/suite.py tudo`, `ng build`, `npm run lint:css`; screenshots antes e depois em 360 px e desktop das
telas tocadas. Depois do deploy: `curl -s -o /dev/null -w '%{http_code}' https://app.deuretorno.com.br/` (302; o `HEAD` dá 405 de propósito), `/saude`, o favicon sob `/admin/`,
`/admin/termos/privacidade` e a tela da ativação no celular.

## U4, tela de espera (pedido de 28/11, spec 2, item 3)
Entrega própria, branch `spec-u4-espera`; só toca `conta/aguardando.page.ts`, o `ContaController` e o contrato em texto.
- **D14.** Na espera, depois de o formulário ser enviado, a tela diz: (a) o que acontece agora (a equipe confere os dados
  e configura a IA); (b) em quanto tempo a equipe responde, com texto que não promete o que o código não garante:
  "em até 24 horas" (confirmado pelo dono em 28/11); (c) o que deixar pronto: o celular da clínica em
  mãos para ler o QR Code do WhatsApp e quem vai revisar as instruções da IA; (d) o contato do suporte. Antes do envio
  a tela continua levando ao formulário, sem o bloco novo.
- **D15.** Contato do suporte: o e-mail `contato@deuretorno.com.br` aparece sempre; o WhatsApp só quando
  `assistente.painel-cliente.suporte-whatsapp` (variável `SUPORTE_WHATSAPP`) estiver configurado, como link
  `https://wa.me/<número>`. O número nunca fica no código.
- **D16.** O front sabe disso por um campo novo `suporte` em `GET /api/conta/situacao` (`{email, whatsapp}`, `whatsapp`
  `null` sem configuração; só dígitos, 10 a 15, senão `null`). O schema da resposta no contrato é livre (`{}`), então
  `openapi-atendimento.json` só ganha o texto da descrição, sem mudar rota, parâmetro nem status.
- **CAU4.1** Enviado o formulário, a espera mostra os quatro itens da D14 (o que acontece, prazo, o que deixar pronto,
  contato); antes do envio mostra o link do formulário e não mostra o bloco.
- **CAU4.2** `GET /api/conta/situacao` traz `suporte.email = contato@deuretorno.com.br` e `suporte.whatsapp = null`
  sem configuração; o e-mail aparece sempre na tela.
- **CAU4.3** Com `SUPORTE_WHATSAPP` válido, `suporte.whatsapp` traz o número e a tela mostra o link `wa.me`; sem ele
  a tela não mostra link de WhatsApp. Valor inválido vira `null`.
- **CAU4.4** PESSOAL sem mudança (a rota segue 404) e contrato verde.
- Testes: Java em `conta/` (CAU4.2, CAU4.3, CAU4.4); spec Angular da espera (CAU4.1 a CAU4.3).

## U5, histórico da conversa mais alto

Depois do U3 (CAU3.5) o histórico não se sobrepõe mais ao formulário, mas ficou baixo (cerca de 213 px a 1920×889 e
192 px a 1366×768, 2 ou 3 mensagens). O dono decidiu compactar a tela `/atendimento/:id` para o histórico ganhar altura.
Só CSS e posição de elementos; comportamento e API intactos.

- **D17.** Compactação: título da página e nome do cliente menores; telefone, número e "Atualizado às" na mesma linha;
  "Detalhes" na linha do nome; título "Histórico" só para leitor de tela (`otz-sr-only`, mantém o `aria-labelledby`);
  rótulo "Mensagem" e aviso da IA na mesma linha, textarea de 2 linhas que cresce (até 8 rem); menos espaço entre os
  cartões; a reserva `--otz-iza-reserve` não vale nesta tela (o painel não monta o botão da Iza).
- **CAU5.1** O histórico mede pelo menos 400 px a 1920×889 e 300 px a 1366×768; a 360×740 a página rola e o histórico
  mantém o mínimo de 12 rem. Em nenhuma das três o histórico passa por baixo do formulário (sobreposição 0).
- **CAU5.2** Nenhuma informação ou ação some: nome, telefone, número, "Atualizado às", aviso de falha de conexão, título
  "Histórico" (para leitor de tela), rótulo, aviso da IA, ajuda, contador, botões "Detalhes", "Voltar à lista" e
  "Sugestões da IA".
- Testes: `atendimento/specu5-conversa-css.spec.ts` (contrato do CSS) e a medição em navegador (screenshots em
  `scratchpad/u5`).
