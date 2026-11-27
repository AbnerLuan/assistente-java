# C — Conta e cadastro do Deu Retorno (Google, e-mail, aceite, aprovação, provisionamento)

> **Rascunho (2026-11-25), escrito pela sessão para o dono revisar.** As decisões marcadas "(decisão da sessão, confirmar
> com o dono)" estão reunidas em "Perguntas ao dono", no fim. Nada aqui foi implementado.

## Objetivo
Deixar uma clínica entrar no Deu Retorno sozinha: cadastro pela página (Google ou e-mail e senha), verificação do e-mail,
aceite dos termos com versão e registro, formulário de ativação e uma fila em que a equipe aprova ou recusa; e, na
aprovação, o provisionamento do cliente sem ninguém mexer em código ou banco. A mesma peça de provisionamento serve à
**ativação pela equipe** (o item ⛔ do checklist: criar o cliente e o primeiro usuário em minutos, para a 1ª clínica
entrar mesmo sem o autocadastro).

Pronto quando: (1) uma pessoa sem conta se cadastra pelo painel, verifica o e-mail, aceita os termos, preenche o
formulário e aparece na fila; (2) a equipe aprova e a pessoa entra no painel do cliente novo, isolado dos outros pelo RLS
da F2, com as permissões do primeiro usuário e o botão de conectar o número liberado; (3) tudo isso sem nenhum teste falar
com Google, provedor de e-mail, Evolution ou WhatsApp de verdade; (4) com o cadastro desligado (padrão), a produção segue
idêntica.

Base: a `main` depois da F4b (F1–F4 em produção). Esta spec usa: `cliente` e `parceiro` (V4), RLS e `ContextoDoCliente`
(F2), o papel `assistente_resolvedor` e as funções de resolução (V6), o percurso e os limites por cliente (F3,
`limite_do_cliente`), o schema `equipe`, `naCamadaDaEquipe`/`entrarNoCliente`, a sessão da equipe, `equipe.conta` e a
situação do cliente na resolução (F4, `C:\Temp\wtf4\docs\specs\f4-equipe-e-acesso.md`). **Migrações reservadas: `V14`
(C1), `V15` (C2), `V16` (C3), `V17` (C4, só se precisar).** A `V10` é da F4a, a `V11` e a `V12` da F4b e a `V13` da VR; o Flyway roda sem `outOfOrder`, então o número se renumera na integração conforme a ordem em que as frentes entram na `main`.

## Como é hoje (levantado na 94118c1 e nas specs F3/F4)
- **Login.** `POST /api/auth/login` (`sessao/SessaoController`): sem `usuario`, a senha do dono (na F4, o membro `dono`
  da camada da equipe); com `usuario`, `cliente_do_login` (V6) e scrypt (`SenhaScrypt`), com o mesmo `401` e o mesmo
  custo para login inexistente. Bloqueio por IP e por login **em memória** (`BloqueioDeLogin`: 5 falhas por IP ou login
  em 60 s, 20 no total), `429` com `Retry-After`. IP real pelo `X-Forwarded-For` do Caddy
  (`server.forward-headers-strategy=native`).
- **Usuários do painel.** `painel_usuario` (tabela de negócio, `login` **único no banco todo**, não por cliente; padrão
  `[a-z0-9._@-]{3,60}`, sem acento; `master` reservado), `painel_permissao` (função → `ver`/`editar`). Senha de 10 a 128
  caracteres, diferente do login; `trocar_senha` nasce `true`. Usuários são criados só pelo dono (`/api/usuarios` é
  `SO_MASTER`); não há autocadastro, Google, e-mail, verificação nem "esqueci a senha". Nenhum código manda e-mail.
- **Cliente.** `cliente (id, parceiro_id, nome, situacao ativo|suspenso|encerrado, criado_em)`; a aplicação não tem
  `INSERT` nem `UPDATE` nele (V4 revoga; só lê a própria linha). Só existe o cliente 1. Na F4, `equipe.conta` (uma por
  cliente: razão social, documento, e-mail de cobrança, `asaas_cliente_id`) existe sem código que a use; a situação
  `encerrado` recusa login e webhook, `suspenso` entra e grava sem responder.
- **Números.** `POST /api/numeros/conectar-novo` (`numeros/conexao/CriacaoDeNumero`) recebe o **nome da instância** no
  corpo, cria a instância na Evolution com um token aleatório, grava o `numero` (`instancia` **única no banco todo**),
  sincroniza o webhook e devolve o QR; se algo falha, desfaz só a instância que ele criou. No ATENDIMENTO a instância
  precisa começar por `atend-` (`Perfil.PREFIXO_INSTANCIA_ATENDIMENTO`). Quem tem `numeros: editar` faz isso pelo painel.
  Não há limite de números por cliente.
- **Limites (F3b).** `limite_do_cliente` (uma linha por cliente, a aplicação só lê; sem linha, os padrões de
  `assistente.limites.padrao.*`).
- **Painel.** Angular em `frontend/`, rotas `login`, `entrar` (passe), `senha`, `sem-acesso` e o shell. Token no
  `localStorage`. Servido em `/admin` pelo mesmo Caddy que passa `/api/*` (`deploy/vps/caddy/atendimento-aberto.caddy`).
- **Contrato.** `ContratoDasRotas*Test` exige que as rotas registradas sejam as de `docs/contrato/openapi-*.json`; o
  `ValidadorDoCatalogo` recusa subir com rota fora do `CatalogoDePermissoes` (rota pública precisa estar em
  `SEM_SESSAO`).

## Decisões

- **D1 (decisão da sessão): quatro fatias mergeáveis sozinhas**, cada uma com branch, PR e migração próprios e esta spec
  como fonte:
  - **C1 — ativação pela equipe e base do aceite** (`V14`). Sem credencial externa. É o que ativa a 1ª clínica.
  - **C2 — cadastro por e-mail** (`V17`): pré-cadastro, verificação, aceite no cadastro, "esqueci a senha", limites de
    taxa, cliente `pendente`. Precisa do provedor de e-mail.
  - **C3 — formulário de ativação e fila de aprovação** (`V16`): aprovação reaproveita o provisionamento da C1.
  - **C4 — entrar com Google** (`V17` só se precisar). Precisa do cliente OAuth do Google.
  Ordem: C1 → C2 → (C3 e C4 em qualquer ordem). As migrações entram na `main` em ordem crescente (`outOfOrder=false`,
  regra da F4 D1): quem mergeia primeiro pega o menor número livre e a outra renumera (commit só de renomear).
  Justificativa: a C1 é a única com prazo duro (checklist: ativação pela equipe na sex 27) e não depende de terceiros; a
  C2 e a C4 dependem de credenciais que podem atrasar; a C3 sem a C2 não tem quem preencha o formulário.
- **D2 (decisão da sessão, confirmar com o dono): o cliente nasce `pendente` quando o e-mail é verificado, não na
  aprovação.** Antes de verificar, o cadastro fica só num **pré-cadastro** na camada da equipe (`equipe.cadastro`: nome,
  e-mail, hash da senha, aceites, IP), que some em 48 h se não for verificado. Ao verificar: cria o `cliente`
  (`situacao = 'pendente'`, nome provisório = nome da pessoa), a `equipe.conta` (`origem = 'autocadastro'`), o primeiro
  `painel_usuario` (login = e-mail, `trocar_senha = false`, **nenhuma permissão**) e copia os aceites. A pessoa já
  entra no painel, mas só alcança as rotas de conta (D15). Na aprovação o cliente vira `ativo` (D11).
  Justificativa: o formulário de ativação, os aceites e o usuário já moram no cliente certo, sob RLS, desde o início, com
  o login, o token, a auditoria e o isolamento que já existem; nada precisa ser migrado de uma camada para outra na
  aprovação. Criar o cliente só depois da verificação evita que robôs encham `cliente` de linhas. Alternativa
  descartada: guardar tudo fora do cliente até a aprovação (uma segunda identidade, um segundo login e uma cópia de
  dados na aprovação).
- **D3 (decisão da sessão, confirmar com o dono): um e-mail = um usuário = um cliente; o login é o próprio e-mail.** O
  login nasce do e-mail normalizado (minúsculas, sem espaços) e precisa caber no padrão de login de hoje
  (`[a-z0-9._@-]{3,60}`): e-mail com `+`, acento ou mais de 60 caracteres é recusado no cadastro com mensagem clara
  ("use outro e-mail"). Como `painel_usuario.login` já é único no banco todo, a mesma pessoa não tem conta em dois
  clientes nesta entrega. O "vínculo usuário–conta com papel" do cofre (§4.2), com uma pessoa em vários clientes, fica
  para depois. Justificativa: não mexe na validação nem no contrato de `/api/usuarios`, e o login digitado na tela de
  hoje (campo `usuario`) já funciona com o e-mail.
- **D4 (decisão da sessão): identidades numa tabela de negócio nova, sem mudar `painel_usuario`.**
  `identidade_do_usuario (tenant_id, usuario_id, tipo 'email'|'google', valor, verificado_em, criado_em)`, com
  `UNIQUE (tipo, valor)` no banco todo e FK composta para `painel_usuario`. O e-mail verificado e o `sub` do Google
  ficam aqui. Uma função `cliente_da_identidade(tipo, valor)` (`SECURITY DEFINER` do resolvedor, como as da V6) devolve
  só o `tenant_id`. Justificativa: `painel_usuario` não muda de forma (nenhuma saída nem imagem anterior é afetada), e
  usuários antigos (sem e-mail) seguem como estão.
- **D5 (decisão da sessão): verificação do e-mail por link de uso único.** O link é
  `https://<painel>/admin/conta/verificar#t=<token>`: o token vai no **fragmento** (não chega ao Caddy, ao log nem ao
  `Referer`), e a tela o manda por `POST /api/conta/verificar`. Token de 32 bytes aleatórios, guardado só como SHA-256
  em `equipe.codigo`, válido por 24 h, inválido depois do primeiro uso. Verificar já abre a sessão (devolve o token do
  painel), para a pessoa cair direto no formulário. Reenviar: no máximo 3 por e-mail por hora; o novo link invalida o
  anterior. Pré-cadastro não verificado **não** entra no painel.
- **D6 (decisão da sessão): senha e "esqueci a senha".** Regras de hoje (10 a 128 caracteres, diferente do login).
  `POST /api/conta/senha/esqueci` sempre responde `202 {"ok": true}`, exista ou não o e-mail; se existe uma identidade
  `email` verificada, manda um link igual ao da D5 (`#t=`), válido por 1 h, uso único. Redefinir grava o hash, sobe a
  `versao_sessao` (derruba as sessões abertas) e não abre sessão (a pessoa entra pela tela de login). Vale só para
  usuários com e-mail verificado; usuário antigo sem e-mail continua pedindo à equipe. Membros da equipe usam a CLI da
  F4 (D8 da F4), não esta rota.
- **D7 (decisão da sessão; o vínculo automático confirmar com o dono): entrar com Google pelo OpenID Connect, no
  servidor.** Fluxo de código com PKCE, `state` e `nonce`:
  1. `GET /api/conta/google/inicio` gera `state`, `nonce` e o verificador PKCE, guarda os três num cookie
     `__Host-dr_oauth` (HttpOnly, Secure, SameSite=Lax, 10 min, assinado com chave derivada do `JWT_SECRET`) e
     redireciona (`302`) para o Google com escopos `openid email profile`.
  2. `GET /api/conta/google/retorno?code&state` confere o `state` com o cookie, troca o `code` no endpoint de token do
     Google (`client_secret` + verificador), confere o `id_token` pela JWKS do Google (Nimbus, que já está no `pom.xml`):
     `iss`, `aud` = nosso client id, `exp`, `nonce`, `email_verified = true`. Qualquer falha: redireciona para
     `/admin/login#erro=google` sem detalhe.
  3. Sucesso: grava um **código de troca** de uso único (60 s, hash em `equipe.codigo`) e redireciona para
     `/admin/conta/google#c=<código>`; a tela troca o código por sessão em `POST /api/conta/google/trocar` (o mesmo
     desenho do passe entre painéis: nada de token de sessão em URL).
  Resultado da troca: (a) `sub` já ligado a um usuário → sessão dele; (b) e-mail igual ao de uma identidade `email`
  **verificada** → **liga o Google a esse usuário automaticamente** e abre a sessão (confirmar); (c) e-mail novo →
  `409 {"detail": "aceite_pendente", "documentos": [...]}`, a tela mostra os termos e repete a troca com os aceites,
  que criam o cliente `pendente` como na D2 (o Google já verificou o e-mail). O usuário criado pelo Google recebe um hash
  de senha aleatório que ninguém conhece (a coluna é `NOT NULL`); se quiser senha, usa o "esqueci a senha". O Google
  serve só para usuários do painel do cliente; membros da equipe continuam com senha.
- **D8 (decisão da sessão, confirmar com o dono): aceite com versão e registro.**
  - **Documentos versionados no repositório**, em `src/main/resources/termos/`: um `manifesto.json` com, por documento,
    `codigo`, `titulo`, `versao` vigente, `exige_novo_aceite` e o arquivo (`<codigo>/<versao>.md`). Na subida, o
    SHA-256 de cada arquivo é calculado e a subida falha se o manifesto citar arquivo que não existe. O histórico do git
    é a prova do texto de cada versão; o banco guarda o hash. Documentos: `termos-de-uso`, `privacidade`,
    `contrato-de-servico`, `tratamento-de-dados`, `termo-do-teste`, `termo-de-risco-da-conexao`.
  - **Tabela de negócio `aceite`** (`tenant_id`, `id`, `usuario_id` nulo, `documento`, `versao`, `sha256`,
    `aceito_em`, `ip`, `agente` (User-Agent, cortado em 300), `origem` `cadastro|painel|manual`, `evidencia` nulo,
    `registrado_por` nulo): a aplicação só tem `SELECT` e `INSERT` (sem `UPDATE`/`DELETE`: o histórico não se apaga).
    O cliente vê os próprios aceites; a equipe vê pelo acesso.
  - **Quando se aceita:** no cadastro, `termos-de-uso` e `privacidade` (uma caixa, sem vir marcada); no envio do
    formulário de ativação (C3), `contrato-de-servico`, `tratamento-de-dados`, `termo-do-teste` e
    `termo-de-risco-da-conexao` (uma caixa por documento, com o link de cada um). Cada documento vira uma linha.
  - **Versão nova** com `exige_novo_aceite = true`: o responsável pela conta (o primeiro usuário) fica só com as rotas de
    conta até aceitar (`GET /api/conta/situacao` lista o que falta); os outros usuários do cliente seguem trabalhando.
    Sem `exige_novo_aceite`, a tela só avisa.
  - **Aceite manual** (C1): enquanto o autocadastro não existe, o checklist manda aceitar "por escrito no WhatsApp". A
    equipe registra esse aceite pela rota da C1 (`origem = 'manual'`, `evidencia` = texto curto como "WhatsApp da Ju,
    25/11 14:02", `registrado_por` = membro).
  - Os textos são da Ju e do advogado (o rascunho pode ser do Claude, como diz o checklist); esta spec não escreve texto
    jurídico.
- **D9 (decisão da sessão; os campos confirmar com o dono): formulário de ativação (C3)** na tabela de negócio
  `formulario_de_ativacao` (uma linha por cliente: `respostas jsonb`, `versao_do_formulario`, `enviado_em` nulo,
  `atualizado_em`). Campos da versão 1 (do cofre §4.2 e do playbook, "lição de casa"): nome da clínica, razão social e
  CNPJ ou CPF, cidade, nicho (só `estetica` por enquanto), WhatsApp que será conectado, horário de atendimento,
  conversas novas por dia (faixas), serviços e preços (ou política de preço), perguntas frequentes, como conheceu.
  Rascunho salvo a cada passo (`PUT`), enviado uma vez (`POST .../enviar`, com os aceites da D8); depois de enviado,
  só a equipe muda. O critério de entrada (~10 conversas por dia) **não bloqueia**: aparece na fila para a equipe
  decidir. Os dados do formulário são a matéria-prima do modelo do nicho (bloco "atendimento que vende").
- **D10 (decisão da sessão, confirmar com o dono; "aprovar sem cobrança" confirmada pelo dono em 2026-11-25): fila de
  aprovação pela equipe (C3).** `GET /api/equipe/cadastros`
  lista os clientes `pendente` (do mais antigo ao mais novo) com o resumo do formulário, se já foi enviado, os aceites
  em dia, o dia do cadastro e quantos clientes foram aprovados nos últimos 7 dias. Aprovar e recusar são rotas da
  equipe (`POST .../aprovar`, `POST .../recusar` com motivo de 3 a 500 caracteres), gravadas na auditoria do cliente.
  - O "no máximo 5 por semana" **só avisa** (a fila mostra o número; a rota não recusa). A equipe é quem controla o
    ritmo.
  - **Confirmada pelo dono em 2026-11-25:** a aprovação **não depende de cobrança** nesta entrega: o bloco do Asaas põe o passo "cartão cadastrado ou cortesia"
    antes da aprovação. Até lá vale o "teste fundador" combinado por escrito.
  - Recusar: o cliente vira `encerrado`, `equipe.conta.motivo_recusa` guarda o motivo, a pessoa recebe um e-mail
    neutro ("não conseguimos ativar agora") sem o motivo interno.
- **D11 (a instância: confirmada pelo dono em 2026-11-25; o modelo do nicho: decisão da sessão, confirmar com o dono): o
  que o provisionamento faz sozinho e o que fica manual.**

  | Passo | Quem | Quando |
  |---|---|---|
  | Criar o `cliente` e a `equipe.conta` | automático | verificação do e-mail (C2) ou criação pela equipe (C1) |
  | Criar o primeiro usuário (login = e-mail) | automático | idem |
  | Copiar os aceites do cadastro | automático | idem |
  | Limites do cliente (custo de IA, mensagens, envio em massa, números) | automático: os padrões da F3b, sem linha nova | sempre |
  | `situacao` → `ativo`, permissões do primeiro usuário (D13), `aprovado_em`/`aprovado_por`, auditoria | automático | aprovação |
  | E-mail "sua conta foi ativada" com o link do painel | automático | aprovação |
  | **Criar a instância na Evolution e ler o QR** | **o cliente**, pelo botão "Conectar meu WhatsApp" (o `conectar-novo` de hoje, D14) | depois da aprovação, com o celular na mão |
  | Aplicar o modelo do nicho (instruções, perguntas, retomadas) no número | **a equipe**, pelo "ver como" em modo editar, até o bloco "atendimento que vende" automatizar | depois de o número existir |
  | Cartão no Asaas ou cortesia | bloco de cobrança | — |
  | Usuários a mais da clínica | **a equipe**, pelo "ver como" em modo editar (`/api/usuarios` já aceita sessão da equipe) | sob pedido |

  **Confirmada pelo dono em 2026-11-25:** a instância é criada pelo cliente no botão de conectar, com o prefixo
  `atend-c<id>-` forçado (D14). Justificativa para **não** criar a instância na aprovação: o QR vale ~60 s e precisa do celular da clínica; uma
  instância criada sem ninguém para ler fica ociosa na Evolution compartilhada; e o `conectar-novo` já cria, sincroniza
  o webhook e desfaz com segurança. O provisionamento guarda o `nicho` em `equipe.conta`, para o bloco seguinte aplicar
  o modelo quando o número nascer (o `GanchoNumeroCriado` de `numeros/banco` é o ponto de extensão).
- **D12 (decisão da sessão, confirmar com o dono): ativação pela equipe (C1).** `POST /api/equipe/clientes` (sessão da
  equipe sem acesso) com `{nome, nicho, responsavel: {nome, email}}` cria, numa transação na camada e depois no
  cliente: `cliente` **`ativo`**, `equipe.conta` (`origem = 'equipe'`, `aprovado_em` = agora, `aprovado_por` = membro),
  o primeiro usuário com as permissões da D13, `trocar_senha = true` e uma **senha temporária** gerada pelo servidor
  (16 caracteres), devolvida **uma vez** na resposta (`Cache-Control: no-store`, nunca em log nem na auditoria) para a
  equipe passar à clínica. Na primeira entrada a tela de hoje obriga a troca. Quando a C2 estiver em produção, a mesma
  rota passa a mandar um **convite por e-mail** (link de definir senha, como o da D6, válido por 72 h) em vez da senha
  temporária, se o e-mail estiver ligado. Justificativa: a 1ª clínica precisa entrar antes de haver provedor de e-mail;
  a senha temporária com troca obrigatória é o fluxo que o painel já tem.
- **D13 (decisão da sessão, confirmar com o dono): permissões do primeiro usuário**, gravadas na aprovação (ou na
  criação pela equipe), de uma lista configurável (`assistente.conta.permissoes-do-responsavel`). Padrão: `numeros`
  editar, `atendimento_indicadores` ver, `atendimento_conversas` editar, `atendimento_envio` editar,
  `atendimento_fila` editar, `atendimento_sombra` editar, `atendimento_config` editar, `atendimento_bloqueios` editar,
  `atendimento_exclusao` editar. **Ficam de fora:** `conversas` (técnico), `atendimento_envio_massa` (o cofre proíbe
  envio em massa pela Evolution), `atendimento_integracao`, `atendimento_assistente` e `logs` (telas técnicas, só da
  equipe). O cliente ainda não gerencia os próprios usuários (D11; fica para o painel do cliente).
- **D14 (o prefixo forçado: confirmada pelo dono em 2026-11-25; o limite de números: decisão da sessão, confirmar com o
  dono): o número de um cliente novo.** Para todo cliente
  que não é o da instalação:
  - (confirmada pelo dono em 2026-11-25) o nome da instância **precisa** começar por `atend-c<id do cliente>-` (`422`
    com mensagem clara se não começar). A
    tela do painel preenche o nome sozinha (`atend-c<id>-1`, `-2`...). Isso vale para `conectar-novo` e para
    `POST /api/numeros` (cadastrar instância existente): sem a regra, um cliente poderia cadastrar uma instância órfã da
    Evolution compartilhada que não é dele, ou descobrir pelo `409` que um nome já existe;
  - no máximo **1 número ativo** (o plano Essencial tem 1): coluna nova `numeros` em `limite_do_cliente` (`NULL` = sem
    limite), com padrão `assistente.limites.padrao.numeros=1` (D11 da F3); acima dele, `409 {"detail":
    "limite_de_numeros"}`;
  - o `termo-de-risco-da-conexao` vigente precisa estar aceito, senão `409 {"detail": "aceite_pendente"}` antes de
    tocar a Evolution (playbook, filtro 6).
  O cliente da instalação (o 1, a operação de hoje) não muda em nada. A regra fica num portão em `base/` (como o
  `PortaoDosLimites` da F3b), chamado pelo `CadastroDeNumero`.
- **D15 (decisão da sessão): o que vale para um cliente `pendente`.** `cliente.situacao` ganha `pendente` (V14). Login e
  sessão funcionam; `Permissoes` só deixa passar as rotas `LIVRE` e as da função nova `conta` (mesmo que exista
  permissão gravada por engano); webhook de instância de cliente `pendente` é tratado como o de `encerrado` (F4 D14:
  `200 {"ok": true}`, nada gravado; ele nem tem número); as tarefas de fundo já não o percorrem (F3 D3 percorre os
  `ativo`; o expurgo percorre todos). O acesso da equipe vale em qualquer situação (F4 D9). Numa volta para a imagem
  anterior, um cliente `pendente` cai na regra de hoje: o usuário entra sem permissão nenhuma (a tela "sem acesso") e
  não tem número, então nada vaza nem dispara.
- **D16 (decisão da sessão; captcha confirmar com o dono): segurança do cadastro.**
  - **Limites de taxa no banco** (`equipe.tentativa`, decisão 2 da fundação: nada em memória que impeça duas
    instâncias): cadastro 5 por IP por hora; e-mails de verificação e de senha 3 por e-mail por hora e 20 por IP por
    hora; cadastros novos 30 por dia no total (acima disso, `503 {"detail": "cadastro_indisponivel"}` e um `WARN`); troca
    do código do Google 10 por IP por minuto. Estourou: `429` com `Retry-After`. O IP e o e-mail entram na tabela só
    como HMAC (chave derivada do `JWT_SECRET`) e as linhas somem em 24 h. O limite é conferido **antes** do scrypt (o
    scrypt é o que custa CPU).
  - **Sem captcha na primeira versão:** campo isca escondido (preenchido = `202` igual e nada gravado), limites de taxa,
    verificação do e-mail e **aprovação manual** (o filtro mais forte: nada roda para o cliente sem a equipe). Se
    aparecer abuso, Cloudflare Turnstile entra atrás de uma chave, com spec própria.
  - **Nenhuma resposta revela se um e-mail existe:** cadastro, reenviar e "esqueci a senha" respondem sempre
    `202 {"ok": true}`. Cadastro com e-mail que já tem conta manda um e-mail "você já tem conta: entre ou redefina a
    senha" em vez de criar outra.
  - **Tokens e códigos** (verificação, redefinição, convite, troca do Google): 32 bytes aleatórios, só o SHA-256 no
    banco, uso único marcado na mesma transação que consome, prazo curto, comparados em tempo constante. Nunca em log
    (`TokenNoLog`/`MascaraDoRegistro` passam a mascarar `#t=`, `#c=` e os campos `token`/`codigo` desses corpos).
  - **Segredos novos** (`GOOGLE_OAUTH_CLIENT_SECRET`, `EMAIL_API_KEY`) entram na garantia 4 e no `MascaraDoRegistro`;
    nenhum vai para resposta, log, prompt ou banco.
  - **Chave geral:** `assistente.conta.cadastro-aberto` (padrão `false`) liga as rotas públicas de cadastro e o botão
    "Criar conta"; desligada, elas respondem `404` e a tela de login fica como hoje. `assistente.conta.google.ativo`
    (padrão `false`) faz o mesmo para o Google. Assim cada merge vai a produção sem mudar nada até o dono ligar.
  - Logs do cadastro: só ids e o evento ("pré-cadastro 42 verificado: cliente 7"), nunca e-mail, nome, IP ou token.
- **D17 (o provedor: confirmada pelo dono em 2026-11-25, Resend; o resto do desenho: decisão da sessão): envio de e-mail
  pela API HTTP do Resend.** Interface `CarteiroDeEmail` em `base/email/` (`enviar(Email)`, com `para`, `assunto`,
  `html`, `texto`, `chaveDeIdempotencia`), um adaptador `CarteiroResend` e um `CarteiroDesligado`:
  - **Adaptador:** `POST {assistente.email.url}/emails` (padrão `https://api.resend.com`), `Authorization: Bearer
    <EMAIL_API_KEY>`, corpo JSON `{from, to, subject, html, text, reply_to}` e cabeçalho `Idempotency-Key` com a chave do
    envio (ex.: `verificacao:<id do código>`), para uma repetição depois de prazo estourado não mandar dois e-mails.
    Cliente HTTP da ADR-008, prazo de 5 s, URL configurável (o `SemRedeTest` passa a exigir o loopback nela). `2xx` =
    enviado (o `id` devolvido vai para o log, nunca o destinatário); `429` ou `5xx` = falha temporária; `4xx` de
    validação = `ERROR` com o código, sem o corpo. Nenhuma biblioteca do Resend: o pedido é um POST simples.
  - **Segredo genérico:** `EMAIL_API_KEY` (e `assistente.email.provedor=resend`), não `RESEND_API_KEY`: trocar de
    provedor depois não muda o `.env` nem a máscara do log. Sem a chave, `CarteiroDesligado`: o cadastro por e-mail
    responde `503 {"detail": "email_indisponivel"}`; a C1 funciona sem e-mail.
  - **Cota do plano grátis (3.000 por mês, 100 por dia):** contagem dos envios no banco (`equipe.tentativa`, tipo
    `email_enviado`, um contador global por dia e por mês do fuso do `Clock`), conferida **antes** de enviar:
    `assistente.email.limite-diario=90` e `assistente.email.limite-mensal=2900` (margem para os e-mails manuais da equipe).
    A 80% de cada um, um `WARN` e um aviso à equipe (D20) uma vez por período; no limite, os envios do cadastro (verificação,
    "já tem conta", redefinição, convite) respondem `503 email_indisponivel`, e os avisos à equipe e os de "conta
    ativada"/"recusado" usam uma reserva de 10 por dia (sem eles a operação para). O limite diário de cadastros da D16
    (30) cabe na cota: cada cadastro gasta de 1 a 3 e-mails. O contador do mês fica no banco 35 dias, depois some.
  - **Envio síncrono com prazo** dentro da rota: se falhar, a rota responde `503` e a pessoa tenta de novo; nada de fila
    em memória. E-mails: verificação, "já tem conta", redefinição, convite (C1 com C2), cadastro recebido (para a equipe,
    D20), conta ativada, cadastro recusado, cota a 80%. Textos simples, em HTML e texto puro, com a marca (Sora/Inter caem
    para fontes do sistema no e-mail).
  - Remetente `nao-responda@deuretorno.com.br` (domínio verificado no Resend, com os registros SPF e DKIM que ele
    fornece e um DMARC), resposta para o e-mail de suporte da Ju.
- **D18 (confirmada pelo dono em 2026-11-25): endereço do painel dos clientes `app.deuretorno.com.br`**, um nome a
  mais no `ATENDIMENTO_ENDERECO` do Caddy (o mesmo serviço `atendimento`), com DNS A para a VPS. Os links dos e-mails e
  o retorno do Google usam `assistente.conta.endereco-publico`. O `atendimento.confirmia.com.br` continua para a
  operação de hoje. O botão "Testar 30 dias grátis" da página de estética aponta para
  `https://app.deuretorno.com.br/admin/cadastro`.
- **D19 (decisão da sessão, confirmar com o dono): retenção (LGPD).** Pré-cadastro não verificado: apagado em 48 h.
  `equipe.tentativa`: 24 h. Códigos: apagados 7 dias depois de usados ou vencidos. Cliente recusado: o formulário e o
  usuário são apagados em 90 dias (o `cliente` fica `encerrado`, sem dado pessoal); os **aceites ficam 5 anos** (prova
  do contrato). Novas partes do `ExpurgoDiario` (as da camada rodam em `naCamadaDaEquipe`; as do cliente, pelo percurso
  da F3). Exportação e exclusão por cliente a pedido continuam fora (F4).
- **D20 (decisão da sessão, confirmar com o dono): aviso à equipe por e-mail**, para `assistente.conta.email-da-equipe`,
  quando um formulário é enviado ("Clínica X enviou o cadastro; 2 aprovados nos últimos 7 dias") e quando o limite
  diário de cadastros estoura. Não por WhatsApp: evita depender da Evolution para a operação e qualquer risco de
  mensagem real em teste.
- **D21 (decisão da sessão): contrato.** Só rotas novas, todas no `openapi-atendimento.json` e com `@SoNoAtendimento`
  (no PESSOAL, o `404` de sempre); o `openapi-pessoal.json` não muda. Rotas existentes só mudam em dois pontos, e só
  para clientes que não são o da instalação: `POST /api/numeros` e `/api/numeros/conectar-novo` ganham o `422` do
  prefixo e o `409` do limite e do aceite (D14). `/api/eu` e o login não mudam (o pendente é um `usuario` sem
  permissões; a tela descobre a situação por `GET /api/conta/situacao`). O painel ganha as telas na mesma fatia que as
  rotas (garantia 1).
- **D22 (decisão da sessão): onde mora o código.** Controladores e casos de uso no módulo novo `conta/` (público e do
  cliente) e as rotas da equipe no `equipe/` da F4. O que cruza camadas (criar cliente, verificar, redefinir, aprovar,
  recusar) mora em `base/equipe/provisionamento/`, porque a F4 só deixa `naCamadaDaEquipe`/`entrarNoCliente` e o SQL do schema
  `equipe` em `base/equipe/` e `base/cliente/`. `cliente` continua sem `INSERT`/`UPDATE` para a aplicação: duas funções
  novas `SECURITY DEFINER` do resolvedor, `equipe.criar_cliente(nome text)` e
  `equipe.mudar_situacao_do_cliente(id bigint, de text, para text)` (só as transições `pendente→ativo`,
  `pendente→encerrado`; devolvem `NULL` fora da camada, como `equipe.clientes()` da F4). ADR-014 atualizada com as três
  funções novas (estas duas e `cliente_da_identidade`).

## Desvios da implementação da C1 (2026-11-26)
- **`equipe.ativacao` convive com `equipe.conta` da F4b** (V12, que já está na `main`): a `equipe.conta` é o cadastro de cobrança (`razao_social`, `documento`, `email_cobranca`, `asaas_cliente_id`, todos `NOT NULL` menos o do Asaas) e o cliente nasce `pendente` antes de ter dado de cobrança, então `responsavel_usuario_id`, `nicho`, `origem`, `criado_por`, `aprovado_em/por`, `recusado_em` e `motivo_recusa` ficam em **`equipe.ativacao`** (V14, `cliente_id` com FK para `public.cliente`, como a `equipe.conta`). Nada se duplica: a conta e a ativação têm colunas disjuntas, e `assinatura`, `plano` e `pagamento` são do bloco de cobrança. A C2 e a C3 usam `equipe.ativacao`.
- **`GET /api/conta`** devolve `{"prefixo_conexao": "atend-c<id>-"}` (vazio para o cliente da instalação; `LIVRE`, só ATENDIMENTO): o painel monta o identificador da conexão por ele, em vez de ler a mensagem do `422` (decisão do coordenador). `POST /api/equipe/clientes` e `/{id}/aceites` usam a função `EQUIPE` da F4b (`SO_EQUIPE`).
- **`pendente` entra já na V14** (o CHECK de `cliente.situacao`): `equipe.criar_cliente` cria sempre `pendente` e a criação pela equipe termina em `ativo` (`liberar`); se algo falha no meio, o cliente vira `encerrado` (a aplicação não apaga cliente). A C2 não precisa mais alargar o CHECK; as regras de `pendente` da D15 (login só em rotas LIVRE, webhook, tarefas) seguem na C2.
- **Pacote `base/equipe/provisionamento/`** (não `base/equipe/conta/`): `CamadaDaEquipeNoFonteTest` trata `equipe.conta` como a tabela da F4b e acusaria os imports.
- **`atendimento_fila` entra em `ver`** na lista da D13 (o catálogo só tem o nível `ver` nessa função).
- **Rotas `GET/POST /api/conta/aceites` são `LIVRE`** (não há função `conta` no catálogo: ela mudaria a grade que o painel e o `/api/eu` mostram); só o **responsável** (o primeiro usuário do cliente, o de menor id) aceita (`403 "responsavel"`).
- **Textos dos termos**: o manifesto traz os seis documentos em versão 1 com **texto provisório**; a Ju e o advogado entregam os definitivos (subir a versão e `exige_novo_aceite`).
- **Teto de números**: a conferência e o `INSERT` do número ficam na mesma transação sob `pg_advisory_xact_lock` por cliente (`PortaoDoNumeroNovo.inserirSobOTeto`); a Evolution só é tocada depois do portão rápido e, se o teto estourar no `INSERT`, a instância criada é desfeita.

## Desvios da implementação da C2 (2026-11-27)
- **Migração V17** (não V15: a V15 e a V16 já são da VE e da VP); rótulo do Flyway em 17 e elo 17 -> 16 no `atualizar-java.sh`.
- **A senha não fica no pré-cadastro** (revisão de segurança): `POST /api/conta/cadastro` recebe `{nome, email, site}`; `POST /api/conta/verificar` recebe `{token, senha, aceites}`. Quem abre o link escolhe a senha e aceita `termos-de-uso` e `privacidade` (versão vigente); o aceite grava o IP e o momento da verificação. `equipe.cadastro` guarda só nome e e-mail.
- **Limites de taxa**: carteiro e cota conferidos antes de contar; nenhuma contagem se desfaz quando o envio falha; o total diário (30) é o último limite consumido.
- **"Esqueci a senha" e reenviar**: `202` igual exista ou não a conta; o e-mail sai em segundo plano (`assistente.email.segundo-plano`).
- **Convite da C1 por e-mail** só com `cadastro-aberto` ligada e o carteiro ligado; senão, a senha temporária de sempre (resposta com `senha_temporaria: null` só quando o convite saiu).
- As regras de `pendente` da D15 já vinham da C1; o expurgo da camada é `ParteDoExpurgo.daCamada()`.

## Desvios da implementação da C3 (2026-11-27)
- **Migração V22** (não V16): rótulo do Flyway em 22 e elo 22 -> 21 no `atualizar-java.sh`. Além da tabela `formulario_de_ativacao` e da coluna `equipe.ativacao.dados_apagados_em`, a V22 traz três funções do resolvedor: `equipe.aprovar_cliente` (chama a `equipe.liberar_cliente` da C1 e cria a `equipe.conta` com razão social e documento do formulário na mesma transação), `equipe.recusar_cliente` (motivo só em `equipe.ativacao`) e `equipe.aprovados_desde(timestamptz)` (só a contagem, perguntável de qualquer conexão: a rota do cliente que envia o formulário não abre a camada da equipe).
- **Formulário** (D9): campos, formatos e faixas em `docs/pendencias.md`; o PUT substitui o rascunho; `409 formulario_enviado` depois do envio; só o responsável de um cliente `pendente` salva e envia; rotas LIVRES como as de aceite.
- **Aprovar** exige o formulário enviado (`409 formulario_nao_enviado`); **recusar** vale a qualquer momento. As duas respondem `{ok, email_enviado}`: o e-mail ao cliente é um conforto, a decisão vale mesmo se ele não sai.
- **Expurgo dos recusados** (D19): parte da camada (`ExpurgoDosRecusados`), 90 dias, marca `dados_apagados_em`.
- **Correções do revisor**: o expurgo dos recusados anonimiza o nome do cliente e o login na auditoria; **desvio na C2**: o total diário de cadastros estourado manda 1 e-mail por dia à equipe (D20); envio do formulário sem corrida (`FOR UPDATE` e cliente pendente na própria instrução); detalhes em `docs/pendencias.md`.
- **Painel**: `conta/ativacao`, `conta/aguardando` com o que falta, `equipe/cadastros` e a ficha; o `pendenteGuard` da rota `sem-acesso` leva o usuário pendente à tela de espera.

## Escopo

### C1 — ativação pela equipe e base do aceite (`V14`)
1. `V14__ativacao_pela_equipe.sql`: tabela de negócio `aceite` (D8; RLS, política padrão, `SELECT, INSERT` para a
   aplicação); tabela `equipe.ativacao` com `responsavel_usuario_id`, `nicho`, `origem` (`equipe`|`autocadastro`),
   `aprovado_em`, `aprovado_por` (→ `equipe.membro`), `recusado_em`, `motivo_recusa` (em `equipe.ativacao`, não em `equipe.conta`: ver Desvios); coluna `numeros` em
   `limite_do_cliente` (D14); funções `equipe.criar_cliente` e `equipe.mudar_situacao_do_cliente` (D22), com
   `INSERT (nome)` e `UPDATE (situacao)` em `cliente` para o resolvedor.
2. `base/termos/`: leitura do `manifesto.json`, hash na subida, `DocumentosVigentes`; `src/main/resources/termos/` com
   o manifesto e os arquivos que o dono entregar (no teste, arquivos de exemplo em `src/test/resources`).
3. `base/equipe/provisionamento/Provisionamento`: `criarPelaEquipe(...)` (D12) e `liberar(cliente, membro)` (o pedaço da
   aprovação: situação, permissões da D13, conta, auditoria), reaproveitado pela C3.
4. `equipe/`: `POST /api/equipe/clientes`, `POST /api/equipe/clientes/{id}/aceites`.
5. `conta/`: `GET /api/conta/termos`, `GET /api/conta/termos/{documento}/{versao}`, `GET /api/conta/aceites`,
   `POST /api/conta/aceites`; função `conta` no catálogo (rotas do cliente sobre a própria conta).
6. Números (D14): portão em `base/`, chamado pelo `CadastroDeNumero`; a tela de Números preenche o nome da instância
   para cliente que não é o da instalação.
7. Painel: tela mínima da equipe "Novo cliente" (formulário da D12 e a senha temporária mostrada uma vez, com "copiar") e
   o registro de aceite manual; tela "Termos" para o cliente aceitar o termo de risco antes de conectar.
8. Docs: ADR-014, `docs/contrato/openapi-atendimento.json`, `rotas-entre-clientes.json`, pendências.

### C2 — cadastro por e-mail (`V17`, renumerada na integração: V15/V16 foram para VE/VP)
0. **Desvios de segurança (2026-11-27, ver `docs/pendencias.md`):** o pré-cadastro não guarda senha; a senha é escolhida por quem abre o link (`POST /api/conta/verificar {token, senha}`); esqueci/reenviar respondem 202 igual em todos os casos, com envio em segundo plano; limites de taxa nunca são desfeitos.
1. `V17__cadastro_por_email.sql`: `pendente` no `CHECK` de `cliente.situacao`; `equipe.cadastro` (pré-cadastro, com
   colunas para o Google da C4: `google_sub` nulo), `equipe.codigo` (`tipo` `verificacao|redefinicao|convite|google`,
   `hash` único, `cadastro_id`/`cliente_id`/`usuario_id`, `expira_em`, `usado_em`), `equipe.tentativa` (D16), todas com
   a política da camada; tabela de negócio `identidade_do_usuario` e `cliente_da_identidade` (D4).
2. `base/email/`: `CarteiroDeEmail`, adaptador HTTP do provedor, `CarteiroDesligado`, modelos dos e-mails (D17).
3. `base/equipe/provisionamento/`: pré-cadastro, verificação (cria cliente `pendente`, conta, usuário, identidade, aceites),
   reenviar, esqueci/redefinir (D5, D6), convite da C1 passando a e-mail (D12), `LimitesDeTaxa` (D16).
4. `conta/`: `GET /api/conta/config`, `POST /api/conta/cadastro`, `POST /api/conta/verificar`,
   `POST /api/conta/verificar/reenviar`, `POST /api/conta/senha/esqueci`, `POST /api/conta/senha/redefinir`,
   `GET /api/conta/situacao`; as públicas em `SEM_SESSAO`; chave `cadastro-aberto` (D16).
5. Situação `pendente` (D15) no `ResolvedorDoCliente`, `Permissoes` e webhook.
6. Expurgo (D19): pré-cadastros, tentativas e códigos.
7. Painel: telas públicas `cadastro`, `conta/verificar`, `conta/senha` (esqueci e redefinir), "verifique seu e-mail" e
   "aguardando ativação"; link "Criar conta" e "Esqueci a senha" na tela de login (só com a chave ligada).
8. Deploy: variáveis novas no `.env` (só nomes no `deploy/vps/README.md`), `MascaraDoRegistro`, garantia 4.

### C3 — formulário de ativação e fila de aprovação (`V22`, renumerada na integração: V16 foi da VP, V17 da C2 e V18 a V21 de outras fatias)
1. `V22__formulario_de_ativacao.sql`: tabela de negócio `formulario_de_ativacao` (D9).
2. `conta/`: `GET /api/conta/ativacao`, `PUT /api/conta/ativacao`, `POST /api/conta/ativacao/enviar` (com os aceites da
   D8); e-mail à equipe (D20).
3. `equipe/`: `GET /api/equipe/cadastros`, `GET /api/equipe/cadastros/{id}`, `POST /api/equipe/cadastros/{id}/aprovar`,
   `POST /api/equipe/cadastros/{id}/recusar` (D10); aprovar chama o `Provisionamento.liberar` da C1 e manda o e-mail.
4. Expurgo dos recusados (D19).
5. Painel: formulário de ativação em passos (celular primeiro), tela "aguardando ativação" com o que falta, e a fila da
   equipe (lista, ficha do cadastro, aprovar, recusar).

### C4 — entrar com Google (`V17` só se precisar)
1. `conta/`: `GET /api/conta/google/inicio`, `GET /api/conta/google/retorno`, `POST /api/conta/google/trocar` (D7);
   cliente HTTP do endpoint de token e da JWKS com URLs configuráveis (`assistente.conta.google.*`), loopback no teste.
2. Botão "Entrar com Google" no login e no cadastro, e a tela `conta/google` (troca do código, termos para quem é novo).
3. Chave `assistente.conta.google.ativo` (D16).

## Fora do escopo
- Cobrança: cartão, Pix de ativação, cortesia, assinatura no Asaas, teste de 30 dias contado, suspensão (bloco seguinte;
  ele insere o passo de pagamento antes da aprovação).
- Aplicar o modelo do nicho (instruções, perguntas, retomadas) ao número (bloco "atendimento que vende"; aqui só se
  guarda o `nicho`).
- O cliente gerenciar os próprios usuários e convidar a equipe dele; uma pessoa em vários clientes (D3, D13).
- Painel do cliente com a linguagem do dono, menu curto, logo e "primeiros passos" (bloco "painel do cliente"); as telas
  desta spec usam o design atual do painel.
- Telas de suporte (lista de clientes com assinatura, ficha completa, "ver como" com faixa): bloco de suporte (F4 já dá
  a rota).
- Captcha (D16), login da equipe com Google, autenticação em dois fatores.
- Escrever os termos, o contrato, o acordo de dados e o termo de risco (Ju e advogado).
- Exportação e exclusão de dados por cliente a pedido (LGPD), além do expurgo da D19.
- A página de estética (site estático, outra sessão); aqui só o endereço para onde o botão aponta.
- Plano B do prazo: instalação separada por cliente.

## Arquivos e interfaces
- Migrações (reservadas): `V14__ativacao_pela_equipe.sql` (C1), `V15__cadastro_por_email.sql` (C2),
  `V22__formulario_de_ativacao.sql` (C3; era `V16`), `V17` (C4, só se precisar; senão fica livre). Cada uma só acrescenta (a
  imagem anterior roda sobre ela; `versao_compativel_com` e o rótulo `br.com.confirmia.flyway` acompanham, como na
  F2–F4). Sem placeholder novo.
- Tabelas novas: de negócio (`tenant_id` + RLS + política padrão): `aceite` (C1), `identidade_do_usuario` (C2),
  `formulario_de_ativacao` (C3). Na camada da equipe (RLS forçado + `camada_da_equipe`): `equipe.cadastro`,
  `equipe.codigo`, `equipe.tentativa` (C2). Colunas novas: `equipe.conta` (C1), `limite_do_cliente.numeros` (C1),
  `cliente.situacao` + `pendente` (C2).
- Funções novas (`SECURITY DEFINER` do `assistente_resolvedor`, `search_path` fixo, `EXECUTE` só da aplicação):
  `equipe.criar_cliente(text) → bigint`, `equipe.mudar_situacao_do_cliente(bigint, text, text) → boolean` (C1),
  `cliente_da_identidade(text, text) → bigint` (C2).
- Pacotes: `base/termos/` (C1), `base/email/` (C2), `base/equipe/provisionamento/` (`Provisionamento`, `PreCadastro`,
  `Verificacao`, `RedefinicaoDeSenha`, `LimitesDeTaxa`, `Aprovacao`), `conta/` (controladores públicos e do cliente),
  `equipe/` (rotas da equipe, da F4). Alterados: `numeros/CadastroDeNumero` (portão da D14), `base/cliente/ResolvedorDoCliente`
  e `base/seguranca/{Permissoes,CatalogoDePermissoes}` (D15, função `conta`), `logs/{MascaraDoRegistro,TokenNoLog}`,
  `nucleo/ExpurgoDiario` (partes novas), `base/config/Segredos`.
- Rotas novas (todas `@SoNoAtendimento`; corpo de erro `{"detail": ...}` como hoje):

  | Fatia | Rota | Quem | Resposta |
  |---|---|---|---|
  | C1 | `POST /api/equipe/clientes` `{nome, nicho, responsavel: {nome, email}}` | equipe sem acesso | `201 {cliente_id, usuario_id, login, senha_temporaria}` (C2 em diante, com e-mail ligado: `senha_temporaria: null`, convite enviado); `409` e-mail já usado; `422` |
  | C1 | `POST /api/equipe/clientes/{id}/aceites` `{documento, versao, evidencia}` | equipe | `201`; `404`; `422` versão que não existe |
  | C1 | `GET /api/conta/termos` | público | `200 [{documento, titulo, versao, sha256, exige_novo_aceite}]` |
  | C1 | `GET /api/conta/termos/{documento}/{versao}` | público | `200 text/markdown`; `404` |
  | C1 | `GET /api/conta/aceites` | usuário do cliente | `200 [{documento, versao, aceito_em, origem}]` |
  | C1 | `POST /api/conta/aceites` `{documentos: [{documento, versao}]}` | responsável | `201`; `422` versão não vigente |
  | C2 | `GET /api/conta/config` | público | `200 {cadastro_aberto, google, email}` (nunca `404`: a tela precisa saber) |
  | C2 | `POST /api/conta/cadastro` `{nome, email, aceites, site}` (sem senha: desvio de segurança) | público | `202 {"ok": true}`; `422` campo inválido; `429`; `503` |
  | C2 | `POST /api/conta/verificar` `{token}` | público | `200 {token, ...}` (a resposta do login de hoje); `410 {"detail": "link_vencido"}` |
  | C2 | `POST /api/conta/verificar/reenviar` `{email}` | público | `202`; `429` |
  | C2 | `POST /api/conta/senha/esqueci` `{email}` | público | `202`; `429` |
  | C2 | `POST /api/conta/senha/redefinir` `{token, senha}` | público | `200 {"ok": true}`; `410`; `422` senha fraca |
  | C2 | `GET /api/conta/situacao` | usuário do cliente | `200 {situacao, formulario: nenhum|rascunho|enviado, aceites_pendentes: [...]}` |
  | C3 | `GET`/`PUT /api/conta/ativacao`; `POST /api/conta/ativacao/enviar` `{aceites}` | responsável de cliente `pendente` | `200`; `409` já enviado; `422` |
  | C3 | `GET /api/equipe/cadastros`; `GET /api/equipe/cadastros/{id}` | equipe | `200` |
  | C3 | `POST /api/equipe/cadastros/{id}/aprovar`; `.../recusar` `{motivo}` | equipe sem acesso | `200`; `404`; `409` não está `pendente`; `422` |
  | C4 | `GET /api/conta/google/inicio`; `GET /api/conta/google/retorno` | público | `302` |
  | C4 | `POST /api/conta/google/trocar` `{codigo, aceites?}` | público | `200 {token, ...}`; `409 {"detail": "aceite_pendente", documentos}`; `410` |

  Rotas da equipe: `403 "master"` para usuário do painel e sessão de acesso (como as da F4).
- Configuração (ADR-010): `assistente.conta.cadastro-aberto` (false), `assistente.conta.endereco-publico`,
  `assistente.conta.email-da-equipe`, `assistente.conta.permissoes-do-responsavel`, `assistente.conta.google.{ativo,
  client-id, url-autorizacao, url-token, url-jwks}`, `assistente.email.{provedor, url, remetente, responder-para, limite-diario, limite-mensal}`,
  `assistente.limites.padrao.numeros` (1), limites de taxa (`assistente.conta.taxa.*`). Segredos (`.env`):
  `GOOGLE_OAUTH_CLIENT_SECRET`, `EMAIL_API_KEY`.
- Painel (`frontend/`): rotas `cadastro`, `conta/verificar`, `conta/senha`, `conta/google`, `conta/ativacao`,
  `conta/aguardando`, `conta/termos`; telas da equipe `equipe/clientes/novo` e `equipe/cadastros`.

## Critérios de aceite

C1
- **CAC.1** Dada uma sessão de membro da equipe sem acesso, quando `POST /api/equipe/clientes` com dados válidos, então
  existem um `cliente` `ativo`, a `equipe.conta` (`origem = 'equipe'`, `aprovado_por` = o membro), um `painel_usuario`
  com login = e-mail, `trocar_senha = true` e exatamente as permissões da D13; a resposta traz a senha temporária uma
  vez, com `Cache-Control: no-store`, e ela não aparece em log, auditoria nem banco (só o hash); o login com ela obriga
  a troca, como hoje.
- **CAC.2** Dado um e-mail já usado como login em qualquer cliente ou na equipe, quando a equipe cria outro cliente com
  ele, então `409` e nada é criado (nem `cliente`, nem `conta`); uma falha no meio (gatilho de falha no teste) não deixa
  cliente sem usuário.
- **CAC.3** Dado um usuário de painel ou uma sessão de acesso, quando chama as rotas da equipe da C1, então
  `403 "master"`; uma conexão da aplicação fora da camada que chama `equipe.criar_cliente` ou
  `equipe.mudar_situacao_do_cliente` recebe `NULL`/`false` e nada muda; a aplicação continua sem `INSERT`/`UPDATE`
  direto em `cliente`.
- **CAC.4** Dado o `manifesto.json`, quando a aplicação sobe, então `GET /api/conta/termos` lista as versões vigentes
  com o SHA-256 do arquivo; um manifesto que cita arquivo inexistente derruba a subida com mensagem clara.
- **CAC.5** Dado um aceite registrado (pelo cliente ou manual pela equipe), então há uma linha em `aceite` com documento,
  versão, hash, data, IP, agente e origem; a aplicação não consegue `UPDATE` nem `DELETE` em `aceite`; o cliente A não
  vê os aceites de B.
- **CAC.6** Dado um cliente que não é o da instalação, quando `conectar-novo` ou `POST /api/numeros` chega com instância
  sem o prefixo `atend-c<id>-`, então `422` sem chamar a Evolution falsa; com um número ativo já cadastrado, `409
  limite_de_numeros`; sem o termo de risco vigente aceito, `409 aceite_pendente`; com tudo certo, o fluxo de hoje (a
  Evolution falsa recebe a criação). Para o cliente da instalação, nada muda (a suíte de números de hoje passa igual).

C2
- **CAC.7** Dada a chave `cadastro-aberto = false`, quando qualquer rota pública de cadastro é chamada, então `404`, e
  `GET /api/conta/config` diz `cadastro_aberto: false`; o login e o resto do painel seguem idênticos (golden).
- **CAC.8** Dado um cadastro válido, quando `POST /api/conta/cadastro`, então `202 {"ok": true}`, existe um
  `equipe.cadastro` com hash de senha e os aceites de `termos-de-uso` e `privacidade`, e o carteiro falso recebeu um
  e-mail com link `#t=`; o token não está no banco (só o hash), nem no log; nenhum `cliente` foi criado.
- **CAC.9** Dado o link de verificação, quando `POST /api/conta/verificar` dentro de 24 h, então nasce um cliente
  `pendente` com conta, usuário (sem permissões, `trocar_senha = false`), identidade `email` verificada e os aceites
  copiados com a data e o IP originais, e a resposta é uma sessão desse usuário; o mesmo token de novo, ou depois de
  24 h, dá `410`; dois pedidos simultâneos com o mesmo token criam um cliente só.
- **CAC.10** Dado um e-mail que já tem conta, quando alguém se cadastra com ele, então a resposta é a mesma `202` e o
  e-mail enviado é o de "já tem conta"; o tempo de resposta não distingue os dois casos (mesmo scrypt).
- **CAC.11** Dado um cliente `pendente`, quando o usuário dele entra, então o login funciona, `GET /api/conta/situacao`
  diz `pendente`, e qualquer rota fora de `LIVRE` e `conta` dá `403` mesmo com permissão gravada; webhook de instância
  dele dá `200 {"ok": true}` sem gravar; nenhuma tarefa de fundo o percorre.
- **CAC.12** Dado "esqueci a senha", quando o e-mail existe e está verificado, então chega um link de 1 h; redefinir
  troca o hash, sobe a `versao_sessao` (o token antigo dá `401`) e o link não vale de novo; quando o e-mail não existe,
  a resposta é a mesma `202` e nada é enviado.
- **CAC.13** Dados os limites da D16, quando um IP passa de 5 cadastros por hora, um e-mail de 3 envios por hora ou o
  total diário de 30, então `429` (ou `503` no total diário) **antes** de qualquer scrypt e de qualquer e-mail; as
  contagens estão no banco (duas instâncias da aplicação sobre o mesmo banco somam), com IP e e-mail só em HMAC.
- **CAC.14** Dado o campo isca preenchido, então `202` e nada gravado nem enviado.
- **CAC.15** Dado o carteiro desligado (sem `EMAIL_API_KEY`) ou o provedor falso respondendo erro ou demorando mais que
  o prazo, quando um cadastro chega, então `503 email_indisponivel` e nada fica gravado que impeça tentar de novo; a C1
  segue funcionando com senha temporária.
- **CAC.15a** Dado o contador de e-mails no banco, quando os envios do dia chegam a 90 (ou os do mês a 2.900), então o
  próximo e-mail de cadastro dá `503 email_indisponivel` sem chamar o Resend falso; o aviso à equipe e o "conta
  ativada" ainda saem pela reserva de 10; a 80% sai um `WARN` e um aviso só por período; cada pedido ao Resend falso
  leva `Authorization: Bearer` e `Idempotency-Key`, e a mesma chave repetida não gera segundo e-mail no falso.
- **CAC.16** Dados `GOOGLE_OAUTH_CLIENT_SECRET`, `EMAIL_API_KEY`, tokens e códigos, então nenhum aparece em log
  (varredura do log da suíte), resposta, auditoria ou banco em claro.

C3
- **CAC.17** Dado o responsável de um cliente `pendente`, quando salva o formulário em partes e depois envia com os
  quatro aceites, então `formulario_de_ativacao.enviado_em` fica gravado, há quatro linhas em `aceite` e o carteiro
  falso recebeu o aviso à equipe; enviar de novo dá `409`; enviar sem algum aceite dá `422`; o cliente A nunca lê o
  formulário de B.
- **CAC.18** Dada a fila, quando um membro chama `GET /api/equipe/cadastros`, então vê só os clientes `pendente`, do mais
  antigo ao mais novo, com o resumo, a marca de enviado, os aceites e o número de aprovados nos últimos 7 dias; um
  usuário do painel recebe `403 "master"`.
- **CAC.19** Dado um cliente `pendente` com formulário enviado, quando a equipe aprova, então ele fica `ativo`, o
  responsável ganha as permissões da D13, `equipe.conta` tem `aprovado_em`/`aprovado_por`, `razao_social`/`documento`
  copiados do formulário, a auditoria do cliente tem a linha da aprovação e o carteiro falso recebeu "conta ativada";
  aprovar de novo dá `409`; aprovar o sexto da semana funciona (só aviso).
- **CAC.20** Dado um cliente `pendente`, quando a equipe recusa com motivo, então ele fica `encerrado`, o motivo fica só
  em `equipe.conta`, o e-mail enviado não contém o motivo e o login do usuário passa a dar o `401` de hoje (F4 D14).

C4
- **CAC.21** Dado o Google falso (autorização, token e JWKS no loopback, chave RSA de teste), quando o fluxo completo
  roda com `state`, `nonce` e PKCE certos, então o retorno redireciona para `/admin/conta/google#c=...` e a troca do
  código devolve a sessão do usuário ligado ao `sub`; o código não vale duas vezes nem depois de 60 s.
- **CAC.22** Dados `state` diferente do cookie, cookie ausente, `nonce` errado, `aud` de outro cliente, `iss` errado,
  `id_token` vencido, assinado com outra chave ou com `alg: none`, e `email_verified = false`, então cada caso
  redireciona para `/admin/login#erro=google` sem sessão e sem detalhe na URL.
- **CAC.23** Dado um e-mail novo no Google, quando a troca chega sem aceites, então `409 aceite_pendente` com os
  documentos; com os aceites, nasce o cliente `pendente` como no CAC.9 (identidade `google` e `email`, ambas
  verificadas). Dado um e-mail que já é identidade `email` verificada, então o Google é ligado a esse usuário (D7, se
  confirmado) e nenhum cliente novo nasce.
- **CAC.24** Dada a chave `google.ativo = false`, então as três rotas do Google dão `404` e `GET /api/conta/config` diz
  `google: false`.

Todas
- **CAC.25** Dada a suíte inteira, quando roda, então passa; `SemRedeTest` cobre as URLs novas (e-mail, Google); o
  `openapi-pessoal.json` não muda; o `openapi-atendimento.json` muda só pelas rotas novas e pelos `422`/`409` da D14; o
  painel de hoje continua funcionando para o cliente da instalação; a linha de base do ArchUnit e dos avisos não cresce;
  o catálogo de isolamento (F2/F4) aceita as tabelas novas.
- **CAC.26** Dado um banco em cada versão nova (`V14`, `V15`, `V16`), quando a imagem anterior sobe sobre ele, então
  fica saudável e o login e o webhook do cliente da instalação funcionam.

## Testes exigidos
- CAC.1/2/3 → `equipe/CriacaoDeClientePelaEquipeTest` (MockMvc, PostgreSQL do Testcontainers, sessão de membro
  semeada na camada; varredura do log e da `painel_auditoria` pela senha temporária; gatilho de falha no `INSERT` de
  `painel_usuario`) e `base/equipe/provisionamento/FuncoesDoClienteNoBancoTest` (conexões no cliente, global e na camada).
- CAC.4 → `base/termos/ManifestoDosTermosTest` (manifesto de teste, arquivo ausente, hash conferido).
- CAC.5 → `conta/AceitesTest` e um caso no `CatalogoDoIsolamentoTest` (permissões de `aceite`).
- CAC.6 → `numeros/NumeroDeClienteNovoTest` (Evolution falsa contando pedidos; dois clientes; os testes de números de
  hoje sem mudança).
- CAC.7 → `conta/CadastroDesligadoTest` e o golden do login.
- CAC.8/9/10 → `conta/CadastroPorEmailTest` (carteiro falso em memória do processo capturando os e-mails; `Clock` fixo
  para os prazos; duas threads verificando o mesmo token; medição grosseira do tempo nos dois caminhos, como o
  `LoginDoDonoTest`).
- CAC.11 → `conta/ClientePendenteTest` (login, rotas com permissão gravada à força, webhook com a Evolution falsa, uma
  volta de cada tarefa da F3 com `Clock` fixo).
- CAC.12 → `conta/RedefinicaoDeSenhaTest`.
- CAC.13/14 → `base/equipe/provisionamento/LimitesDeTaxaTest` (dois `LimitesDeTaxa` sobre o mesmo banco simulando duas
  instâncias; contador do scrypt e do carteiro em zero depois do bloqueio).
- CAC.15 → `base/email/CarteiroHttpTest` (servidor falso no loopback: erro 5xx, demora acima do prazo, conexão
  recusada; nenhuma rede real).
- CAC.15a → `base/email/CotaDeEmailTest` (`Clock` fixo virando o dia e o mês; Resend falso no loopback conferindo
  cabeçalhos e corpo).
- CAC.16 → `conta/SegredosDoCadastroTest` (varredura de log, respostas e banco por valores sentinela).
- CAC.17/18/19/20 → `conta/FormularioDeAtivacaoTest`, `equipe/FilaDeAprovacaoTest` (dois clientes pendentes e um
  ativo; usuário de B tentando ler o formulário de A; e-mails capturados).
- CAC.21/22/23/24 → `conta/EntrarComGoogleTest` com um `GoogleFalso` no loopback (endpoints de autorização, token e
  JWKS; `id_token` assinado com chave RSA gerada no teste), um caso por linha do CAC.22.
- CAC.25 → esteira (`pronto`), `ContratoDasRotas*Test`, `SemRedeTest`, `CatalogoDoIsolamentoTest`,
  `scripts/ci_avisos.py`, testes do painel (`ng test`) das telas novas.
- CAC.26 → `base/cliente/VoltaDaV14ParaV12Test` (a C1 sobre a F4b; quando a VR entrar vira a volta para a V13), `VoltaDaV15ParaV14Test`, `VoltaDaV16ParaV15Test` (a
  `ConferenciaDoIsolamento` da imagem anterior copiada para o teste, como na F3a/F4) e `test_flyway_no_rollback.py`.
- Casos de quebra gerais: e-mail com unicode, `+`, maiúsculas e espaços; nome com 0 e com 300 caracteres; senha de 9 e
  de 129; token com 1 caractere a mais ou a menos, com `%00`, em base64 inválido; corpo acima do limite; JSON com campo
  a mais (o `422` de hoje); `aceites` com documento repetido ou versão antiga; aprovar e recusar ao mesmo tempo
  (uma ganha, a outra dá `409`).

## Verificação ponta a ponta
- Cada fatia: `python scripts/suite.py tudo` verde (mutex), `pronto` verde na esteira, matriz CA → teste no PR, revisor
  conferindo a D16 (nada de segredo ou token em log; limites antes do scrypt) e a D22 (SQL da camada só em
  `base/equipe/`).
- Homologação local antes de cada merge (Docker local, dados e `.env` sintéticos, **nenhum WhatsApp e nenhum e-mail
  real**: o provedor de e-mail aponta para um servidor falso local que mostra as mensagens; o Google, para o
  `GoogleFalso`): C1 criar cliente pela equipe → entrar com a senha temporária → trocar → aceitar o termo de risco →
  conectar número na Evolution local (sem ler o QR com aparelho); C2 cadastro → link → verificar → tela "aguardando";
  C3 formulário → fila → aprovar → entrar com as permissões novas; C4 o fluxo com o `GoogleFalso`.

### Produção: o que muda, o que observar, como voltar
Hoje produção tem um cliente só (o 1), ninguém se cadastra e o dono entra pela camada da equipe (F4).

- **C1.** Muda: rotas novas só da equipe; regra do número só para clientes novos. Observar: `flyway_schema_history` na
  14; `GET /api/conta/termos` com as versões que o dono entregou; criar um cliente de teste pela equipe ("Clínica Teste
  Interna", e-mail do próprio dono), entrar com a senha temporária, ver que só o número dele aparece e que ele não vê
  nada do cliente 1; webhook e login do cliente 1 iguais; 0 `ERROR` novo. Depois, deixar o cliente de teste
  `encerrado` (SQL como dono do schema, registrado no runbook). Voltar: `atualizar-java.sh` com a imagem anterior (roda
  sobre a V14; o cliente criado fica, sem número).
- **C2.** Muda nada com `cadastro-aberto = false` (padrão). Antes de ligar: conta no Resend, DNS (SPF,
  DKIM, DMARC) conferido, `EMAIL_API_KEY` no `.env` do ATENDIMENTO, `app.deuretorno.com.br` no Caddy. Smoke: ligar a
  chave, cadastrar com um e-mail do dono, receber o link, verificar, ver "aguardando"; recusar esse cadastro (C3) ou
  encerrá-lo por SQL; deixar a chave ligada só quando a página de estética for ao ar. Observar: os `INFO` só com ids;
  `equipe.tentativa` crescendo e sumindo em 24 h; nenhum `ERROR` do carteiro. Voltar: desligar a chave (sem deploy) ou
  a imagem anterior (os clientes `pendente` viram usuários sem permissão, D15).
- **C3.** Observar: o aviso à equipe chegando; aprovar o cliente de teste e entrar com as permissões da D13. Voltar:
  imagem anterior (o formulário fica guardado, sem tela).
- **C4.** Antes: cliente OAuth no Google Cloud com o retorno `https://app.deuretorno.com.br/api/conta/google/retorno`,
  tela de consentimento publicada, `GOOGLE_OAUTH_CLIENT_SECRET` no `.env`. Smoke com a conta Google do dono. Voltar:
  desligar `google.ativo`.

## Perguntas ao dono
Cada uma com as opções; a recomendada vem primeiro e marcada.

1. ~~Quando nasce o cliente (D2)?~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **na verificação do e-mail, como `pendente` — recomendada**; (b) só na aprovação,
   com tudo guardado fora do cliente até lá.
2. ~~Login (D3)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **o e-mail é o login; e-mail com `+`, acento ou mais de 60 caracteres é recusado — recomendada**;
   (b) ampliar a regra de login de hoje (mexe em `/api/usuarios`).
3. ~~Uma pessoa em vários clientes (D3)?~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **não nesta entrega — recomendada**; (b) sim, com vínculo usuário–cliente
   agora.
4. ~~Google com o mesmo e-mail de uma conta com senha (D7)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **ligar automaticamente quando os dois e-mails estão
   verificados — recomendada**; (b) pedir a senha uma vez para ligar; (c) recusar e mandar entrar com senha.
5. ~~Aceites (D8)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **termos de uso e privacidade no cadastro; contrato, acordo de dados, termo do teste e termo de
   risco no envio do formulário, uma caixa por documento — recomendada**; (b) tudo no cadastro; (c) uma caixa só para
   todos.
6. ~~Onde ficam os textos dos termos (D8)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **arquivos versionados no repositório, mudança por deploy — recomendada**;
   (b) no banco, editáveis por tela da equipe.
7. ~~Campos do formulário de ativação (D9)~~ **confirmada pelo dono em 2026-11-26: recomendada.** confirmar a lista (nome, razão social e CNPJ/CPF, cidade, nicho, WhatsApp,
   horário, conversas por dia, serviços e preços, perguntas frequentes, como conheceu) e se o critério de ~10 conversas
   por dia (a) **só informa — recomendada** ou (b) bloqueia.
8. ~~"5 por semana" (D10)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **só aviso na fila — recomendada**; (b) a rota recusa a sexta aprovação.
9. ~~Aprovar sem cobrança (D10)~~ **respondida pelo dono em 2026-11-25: sim.**
10. ~~Instância da Evolution (D11)~~ **respondida pelo dono em 2026-11-25: o cliente cria pelo botão conectar, com o
    prefixo `atend-c<id>-` forçado.**
11. ~~Modelo do nicho até o bloco "atendimento que vende" (D11)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **a equipe aplica pelo "ver como" (editar) —
    recomendada**; (b) segurar a aprovação até existir o automático.
12. ~~Ativação pela equipe (D12)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **senha temporária mostrada uma vez, troca obrigatória; convite por e-mail quando a
    C2 entrar — recomendada**; (b) só convite por e-mail (a C1 passa a depender do provedor).
13. ~~Permissões do primeiro usuário (D13)~~ **confirmada pelo dono em 2026-11-26: recomendada.** confirmar a lista (sem conversas técnico, envio em massa, integração,
    assistente técnica e logs) e se (a) **o cliente ainda não gerencia usuários; a equipe cria pelo "ver como" —
    recomendada** ou (b) já nesta entrega.
14. ~~Números por cliente (D14)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **1 número ativo por padrão, ajustável por cliente — recomendada**; (b) sem limite.
15. ~~Captcha (D16)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **sem captcha na 1ª versão (isca, limites, verificação e aprovação manual) — recomendada**;
    (b) Cloudflare Turnstile desde já (mais uma credencial).
16. ~~Limites de taxa (D16)~~ **confirmada pelo dono em 2026-11-26: recomendada.** confirmar 5 cadastros por IP por hora, 3 e-mails por endereço por hora e 30 cadastros
    novos por dia.
17. ~~Provedor de e-mail (D17)~~ **respondida pelo dono em 2026-11-25: Resend.**
18. ~~Endereço do painel dos clientes (D18)~~ **respondida pelo dono em 2026-11-25: `app.deuretorno.com.br`.**
19. ~~Retenção (D19)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **pré-cadastro 48 h, recusados 90 dias, aceites 5 anos — recomendada**; (b) outros prazos.
20. ~~Aviso de cadastro novo à equipe (D20)~~ **confirmada pelo dono em 2026-11-26: recomendada.** (a) **e-mail para um endereço da equipe — recomendada**; (b) WhatsApp da
    Ju; (c) só a fila, sem aviso.

## Credenciais e providências externas
- **E-mail (C2):** conta no Resend (plano grátis: 3.000 por mês, 100 por dia), chave da API no `.env` como
  `EMAIL_API_KEY`, domínio `deuretorno.com.br` verificado no Resend com os registros SPF e DKIM dele e um DMARC no DNS; um e-mail da equipe para os avisos e um de suporte para "responder para".
- **Google (C4):** projeto no Google Cloud com tela de consentimento OAuth (nome Deu Retorno, logo, domínio
  `deuretorno.com.br` verificado, links de privacidade e termos públicos), cliente OAuth "aplicativo da Web" com o
  retorno `https://app.deuretorno.com.br/api/conta/google/retorno`; `client id` em configuração e
  `GOOGLE_OAUTH_CLIENT_SECRET` no `.env`. Escopos `openid email profile` (não sensíveis: sem revisão demorada do Google,
  mas a marca precisa ser verificada para mostrar o logo).
- **DNS (C2 em diante):** registro A de `app.deuretorno.com.br` para a VPS e o nome no `ATENDIMENTO_ENDERECO`.
- **Textos (C1):** os seis documentos da D8 em versão 1 (Ju e advogado; rascunho pode ser do Claude), e a política de
  privacidade e os termos publicados também na página.
- **Já resolvidos (2026-11-26, sessão assistente-java-e3):** Resend (`EMAIL_API_KEY` no `.env.atendimento`, domínio em verificação), DNS e Caddy de `app.deuretorno.com.br` com certificado, e Google OAuth (`GOOGLE_OAUTH_CLIENT_ID` e `GOOGLE_OAUTH_CLIENT_SECRET` no `.env.atendimento`). Os textos v1.0 dos termos estão no Obsidian (`60-Juridico`), rascunho sem advogado, com placeholders até o CNPJ.
- **C1 não precisa de nenhuma credencial nova.**
