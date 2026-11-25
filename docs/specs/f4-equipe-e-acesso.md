# F4 — Equipe Deu Retorno e acesso entre clientes

## Objetivo
Criar a camada da equipe Deu Retorno **fora do RLS do cliente**: o dono passa a ser um membro da equipe guardado no
banco (decisão 3 do `docs/fundacao/README.md`), a `ADMIN_PASSWORD` só cria esse membro na primeira subida, e um membro
da equipe entra num cliente por um caminho explícito, que define o `tenant_id` dele e grava o acesso na auditoria desse
cliente (a base do "ver como o cliente"). As tabelas de conta, assinatura e pagamento nascem nessa camada (só o modelo).
A resolução do cliente passa a conferir a situação dele (`suspenso`, `encerrado`), que ficou pendente na F2b.

Pronto quando um teste com dois clientes provar que a equipe vê os dois, que cada acesso fica na auditoria do cliente
acessado (e só na dele) e que o cliente nunca vê a camada da equipe (nem pelo banco, nem por rota), com o painel atual
funcionando sem mudança e o dono sem risco de ficar trancado fora.

Base: `7df9e17` (F2 em produção; schema `V1`–`V7`; F3a em revisão; F3b e F3c com spec e sem código). Migrações
reservadas: `V10` (F4a), `V11` e `V12` (F4b). A `V8` e a `V9` são da F3.

## Como é hoje (levantado na 7df9e17)
- **Dono = `ADMIN_PASSWORD`.** `POST /api/auth/login` sem `usuario` compara a senha em tempo constante com a
  `ADMIN_PASSWORD` do `.env` (`sessao/SessaoController.java:91-99`) e emite token com `sub: "admin"`, sem versão de
  sessão (não há como derrubar a sessão do dono). Sem `ADMIN_PASSWORD` a aplicação não sobe (`SessaoController.java:65-67`).
  A troca da própria senha responde `409` para o dono ("troque no .env", `:188-190`).
- **Sessão do dono.** `Sessao.dono()` é `usuarioId == null` (`base/seguranca/Sessao.java`); `Permissoes.conferir` deixa
  o dono passar em tudo, inclusive nas rotas `SO_MASTER` (usuários, auditoria, passe); `/api/eu` devolve
  `{"tipo": "master", ...}` e o painel decide menus por esse `tipo` (`frontend/src/app/core/eu.service.ts:29`,
  `layout/shell.ts`). O passe entre painéis leva `sub: "admin"` e vira sessão `master` no outro painel
  (`sessao/ServicoDePasse.java`).
- **Cliente da sessão.** `FiltroDoCliente` liga o cliente pelo token: usuário pela `cliente_do_usuario` (V6); `master`,
  o cliente da instalação (`ResolvedorDoCliente.doMaster()`, "até a F4").
- **Contexto.** `ContextoDoCliente` (`ScopedValue`) lança `IllegalStateException` ao aninhar outro cliente ou ao ligar
  um com transação aberta; o comentário diz que "a F4 cria o caminho explícito da equipe".
- **Auditoria.** `painel_auditoria` (tabela de negócio, RLS por cliente) recebe uma linha por escrita autenticada
  (`auditoria/AuditoriaDeEscritas`), com `usuario_id NULL` e `login = 'master'` para o dono; o filtro "Administrador"
  da tela é `usuario_id IS NULL` (`auditoria/infra/RepositorioDeAuditoria.java:40`). Leituras não são auditadas.
- **Situação do cliente.** `cliente.situacao` (`ativo`/`suspenso`/`encerrado`, V4) só é conferida para o cliente da
  instalação na subida; login, sessão e webhook de cliente não ativo funcionam (pendência F2b "PENDENTE F4"). As
  tarefas de fundo já escolhem o alcance pela situação (F3 D3).
- **Conferência da subida.** `ConferenciaDoIsolamento` recusa subir se houver, em `public`, tabela sem `tenant_id` fora
  das globais conhecidas ou tabela com mais de uma política. **Isso vale também para a imagem anterior numa volta**: uma
  tabela nova da equipe em `public` derrubaria a volta da F4 (por isso a D2).

## Decisões
- **D1 (decisão da sessão): fatiamento em duas entregas mergeáveis**, com branch e PR próprios e esta spec como fonte:
  - **F4a — camada da equipe e o dono como usuário** (`V10`). Muda o login do dono em produção (a senha passa a ser
    conferida no banco); por isso pede o ok do dono antes do merge.
  - **F4b — acesso entre clientes, situação do cliente e modelo comercial** (`V11`, `V12`). Produção sem mudança de
    comportamento (um cliente só, `ativo`); o contrato ganha três rotas (D12).
  A F4b depende da F4a. **Ordem das migrações:** o Flyway roda com `outOfOrder=false`, então uma `V10` aplicada antes
  da `V8` faz a imagem que traz a `V8` recusar subir. Regra: as migrações entram na `main` em ordem crescente; se a F4a
  ficar pronta antes da F3b ou da F3c, quem mergeia primeiro pega o menor número livre na hora do merge e a outra
  renumera (commit só de renomear, com a tabela `versao_compativel_com` e o rótulo do `Dockerfile` juntos).
  Justificativa: a F2 e a F3 mostraram que uma entrega por assunto cabe numa revisão; o login do dono é o único pedaço
  que mexe no acesso a produção e merece um merge sozinho, com volta simples.
- **D2 (decisão da sessão): a camada da equipe mora num schema próprio, `equipe`, com RLS forçado por uma chave
  separada, `app.camada`.** Toda tabela da camada (`equipe.membro` na F4a; `equipe.acesso`, `equipe.conta`,
  `equipe.plano`, `equipe.assinatura`, `equipe.pagamento` na F4b) tem RLS `ENABLE` + `FORCE` e uma política só:
  ```sql
  CREATE FUNCTION equipe.app_camada_atual() RETURNS text LANGUAGE sql STABLE
    AS $$ SELECT nullif(current_setting('app.camada', true), '') $$;
  CREATE POLICY camada_da_equipe ON equipe.membro
    USING (equipe.app_camada_atual() = 'equipe') WITH CHECK (equipe.app_camada_atual() = 'equipe');
  ```
  Nenhuma tabela da camada tem `tenant_id` (ela é acima dos clientes; as que falam de um cliente têm `cliente_id` com FK
  para `public.cliente`). Justificativa: (1) é a letra do README e do cofre ("fora do RLS do cliente"; "o cliente nunca
  vê essa camada"); (2) o "nunca vê" fica no banco e não só no código: toda conexão de cliente sai do pool com
  `app.camada` vazio e lê zero linhas da camada; (3) a `ConferenciaDoIsolamento` da imagem anterior só olha `public`,
  então a volta da F4 continua sem script; (4) `cliente` continua com uma política só (a da F2), e a equipe lista
  clientes por função (D12). Alternativas descartadas: membro da equipe como `painel_usuario` do cliente 1 com uma
  marca (põe a equipe **dentro** do RLS de um cliente e mistura a operação do Deu Retorno com a equipe); tabelas em
  `public` (derruba a volta e exige política a mais em `cliente`, que a conferência recusa); um papel de banco com
  `BYPASSRLS` para a equipe (o RLS deixaria de valer para tudo que a equipe faz, e o acesso a um cliente precisa
  justamente valer o RLS dele). Risco aceito (o mesmo da ADR-014): a aplicação pode mudar `app.camada` com
  `set_config`; só uma injeção de SQL o faria, e todo SQL é parametrizado.
- **D3 (decisão da sessão): o contexto ganha a equipe, com o caminho explícito de entrar num cliente.**
  `ContextoDoCliente` passa a guardar, além do cliente, **quem** está operando (`SessaoDaEquipe`: id do membro, papel,
  id do acesso ou nada, modo) e se a conexão abre a camada. Três formas, e só estas:
  - **cliente** (como hoje): `app.tenant_id = <id>`, `app.camada = ''`;
  - **camada da equipe**: `app.tenant_id = ''`, `app.camada = 'equipe'` — vê só a camada (zero linhas de negócio);
  - **global** (como hoje): as duas vazias.
  `ClienteNaConexao` põe **as duas** chaves em toda retirada e zera as duas na devolução (D2 da F2: a retirada sempre
  sobrescreve). Métodos novos: `naCamadaDaEquipe(Callable)` e `entrarNoCliente(IdDoCliente, Callable)`. As regras:
  - `naCamadaDaEquipe` só roda sem contexto ligado (login, subida, CLI) ou dentro de uma sessão da equipe **sem
    acesso** (o pedido de um membro na instalação dele). Dentro de sessão de cliente ou de sessão de acesso:
    `IllegalStateException`.
  - `entrarNoCliente` só roda dentro de `naCamadaDaEquipe` (é o único aninhamento de cliente permitido: o caminho
    explícito que a D3 da F2 reservou). Fora dela, a regra de hoje continua (aninhar outro cliente lança).
  - Transação do Spring aberta continua proibindo trocar de contexto (as duas formas lançam).
  - Os dois métodos só podem ser chamados de `base/equipe/` e de `base/cliente/` (regra do ArchUnit); o SQL que cita o
    schema `equipe` só existe em `base/equipe/` (busca no fonte).
  Justificativa: o `ScopedValue` já garante que nada vaza entre pedidos; a sessão da equipe dentro do contexto deixa a
  auditoria e as permissões saberem quem é, sem parâmetro novo em nenhuma assinatura.
- **D4 (decisão da sessão): membros da equipe em `equipe.membro`.** Colunas: `id` (identidade), `login` (único,
  normalizado como o do painel), `nome`, `senha_hash` (scrypt, o mesmo `SenhaScrypt`), `papel` (`dono` ou `equipe`),
  `ativo`, `versao_sessao`, `trocar_senha`, `criado_em`, `atualizado_em`, `ultimo_login_em`. Um dono só por instalação
  (índice único parcial `WHERE papel = 'dono'`). O papel `dono` é o único que entra pelo formulário só com senha (D6) e
  que emite o passe entre painéis (D7); no resto, `dono` e `equipe` podem o mesmo na F4 (diferenças de papel são do
  bloco de suporte). **Logins únicos entre as duas camadas:** um gatilho em `public.painel_usuario` (antes de `INSERT`
  e de `UPDATE OF login`) recusa login que exista em `equipe.membro`, e um em `equipe.membro` recusa login que exista em
  `painel_usuario`, os dois com `SQLSTATE 23505`. O gatilho é a trava; a rota de usuários continua respondendo o `409
  "Já existe um usuário com esse login"` de hoje porque o `RepositorioDeUsuarios.loginExiste` (que hoje só enxerga o
  próprio cliente, por causa do RLS) e o `criar`/`renomear` passam a perguntar também `login_da_equipe(text)` (função
  do resolvedor que devolve só `true`/`false`) e a traduzir o `23505` do gatilho no mesmo `409` (o `ON CONFLICT DO
  NOTHING` de hoje não pega erro de gatilho). As funções são `SECURITY DEFINER` do `assistente_resolvedor` (ele
  atravessa os dois RLS), com `SELECT (login)` nas duas tabelas e `search_path` fixo. Justificativa: sem isso, um
  cliente que criasse um usuário com o login de um membro da equipe faria sombra a ele no login.
- **D5 (decisão da sessão, confirmar com o dono): o dono nasce do `ADMIN_PASSWORD` na primeira subida.** Na subida
  (`SementeDoDono`, antes de a aplicação aceitar pedidos, na camada da equipe):
  1. Existe membro `dono` ativo → nada a criar. Se a `ADMIN_PASSWORD` ainda estiver no ambiente, um `WARN` por subida:
     "a ADMIN_PASSWORD não é mais usada: o dono está no banco; tire-a do .env depois da janela de volta (docs/...)".
     Ela **não** redefine a senha (a decisão 3 diz que só cria).
  2. Não existe `dono` e a `ADMIN_PASSWORD` está definida e não vazia → cria o membro `dono` com login
     `assistente.equipe.login-do-dono` (padrão `dono`), nome `Administrador`, `senha_hash = scrypt(ADMIN_PASSWORD)`,
     `trocar_senha = false` (a senha é a que ele já usa; nenhuma tela nova o obriga a trocar), por
     `INSERT ... ON CONFLICT DO NOTHING` no índice do dono (duas subidas juntas não criam dois). `INFO` sem valor.
  3. Não existe `dono` e não há `ADMIN_PASSWORD` → a subida falha com mensagem clara (sem dono e sem como criá-lo,
     ninguém entraria no painel).
  4. Existe `dono` mas inativo → a aplicação **sobe** (o webhook e as tarefas não podem parar por isso) e loga um
     `ERROR` por subida apontando a CLI de recuperação (D8).
  5. O login do dono colide com um `painel_usuario` existente → a subida falha com mensagem clara (configurar outro
     login).
  A `ADMIN_PASSWORD` deixa de ser obrigatória quando já existe `dono` (a regra de hoje, `SessaoController:65`, sai).
  Ela continua mascarada nos logs (`MascaraDoRegistro`) enquanto existir no ambiente.
- **D6 (decisão da sessão): login e token da equipe, com o contrato de hoje.**
  - `POST /api/auth/login` **sem** `usuario` (o formulário de hoje do dono) confere a senha contra o membro `dono`
    (scrypt) e, se confere e ele está ativo, emite a sessão dele. Mesma resposta, mesmo `401 "Senha errada"`, mesmo
    bloqueio por IP. O formulário do painel não muda.
  - **Com** `usuario`: procura primeiro em `equipe.membro` (na camada); não achou, segue o caminho de hoje
    (`cliente_do_login`). Os dois caminhos fazem um scrypt e dão o mesmo `401 "Usuário ou senha errados"`; o bloqueio
    conta igual. (Os gatilhos da D4 garantem que um login não existe nas duas.)
  - Token da equipe: `sub: "e:<id>"` com `v` (a `versao_sessao` do membro), conferido no banco a cada pedido como o do
    usuário: membro inativo ou versão trocada dá o `401` de hoje. O dono passa a ter sessão derrubável.
  - Tokens `sub: "admin"` emitidos **antes** do deploy continuam valendo até o `exp` deles (no máximo 12 h), como sessão
    do membro `dono`; o `renovar` de um deles emite `e:<id>`. A aplicação nunca mais emite `admin` na sessão do painel
    (o passe entre painéis continua com `sub: "admin"` no formato dele, D7). Assim o deploy não derruba ninguém.
    Tirar o apelido `admin` do código é pendência para depois de 7 dias da F4a em produção.
- **D7 (decisão da sessão; o item da senha confirmar com o dono): a sessão da equipe na API.**
  - `Sessao` ganha a `SessaoDaEquipe` (nula para usuário do painel). `dono()` continua sendo "sem `usuarioId`" e passa
    a valer para todo membro da equipe: `Permissoes`, rotas `SO_MASTER`, `ServicosController` (rede interna) e o resto
    tratam o membro como tratam o `master` hoje.
  - `/api/eu` de um membro devolve **exatamente** o corpo do `master` de hoje (`tipo: "master"`, `nome:
    "Administrador"`, permissões e catálogo): o painel não muda. Campos novos ficam para as telas da equipe.
  - Auditoria: `usuario_id NULL` (o filtro "Administrador" continua achando as linhas da equipe) e `login =
    'equipe:<login do membro>'` (hoje `'master'`). Linhas antigas ficam como estão.
  - Passe entre painéis (`POST /api/auth/passe`): só o membro `dono` e só fora de sessão de acesso; o outro lado
    continua recebendo `sub: "admin"` e emite a sessão do **seu** membro `dono`. Membro `equipe` recebe `403 "master"`.
  - **Troca da própria senha (`POST /api/auth/senha`) passa a valer para o membro** (grava o hash, sobe a
    `versao_sessao`, devolve sessão nova, como para o usuário), no lugar do `409 "troque no .env"`, que deixa de ser
    verdade. É mudança pequena de contrato (o status de um caso); confirmar com o dono.
  - `FiltroDoCliente`: token `e:<id>` sem acesso → `ContextoDoCliente` na sessão da equipe sobre o **cliente da
    instalação** (é onde o dono trabalha hoje, com os mesmos dados); com acesso (F4b) → o cliente do acesso.
    `ResolvedorDoCliente.doMaster()` sai.
- **D8 (decisão da sessão, confirmar a janela com o dono): o dono nunca fica trancado fora.** A transição tem ordem:
  1. A F4a vai a produção **com a `ADMIN_PASSWORD` ainda no `.env`** dos dois perfis. A subida cria o `dono` com a mesma
     senha; o dono entra como sempre (formulário só com senha). Nada visível muda.
  2. Conferência depois do deploy (seção "Produção"): login no PESSOAL e no ATENDIMENTO, `select login, papel, ativo
     from equipe.membro` como superusuário (um `dono` ativo em cada banco).
  3. A `ADMIN_PASSWORD` só sai do `.env` **depois** de 7 dias da F4a em produção **e** da F4b mergeada e estável (a
     janela em que uma volta para a imagem anterior ainda é provável). Sair é passo manual, registrado no runbook.
  - **Recuperação** (senha esquecida, dono inativo, hash corrompido): `EquipeCli`, dentro da jar, rodado na VPS por
    `deploy/vps/equipe.sh <pessoal|atendimento> redefinir-senha|reativar|criar-membro ...` via ssh (só o dono tem a
    chave), com o usuário **dono do schema** (`ASSISTENTE_DB_DONO_*`), `SET LOCAL app.camada = 'equipe'` na transação. A
    senha nova vem pela entrada padrão, nunca por argumento, log ou arquivo; a CLI imprime só "senha redefinida para
    <login>" e sobe a `versao_sessao` (derruba as sessões abertas). Ensaiada na homologação local antes do merge.
  - **Volta** da F4a: a `V10` só acrescenta (schema novo, gatilhos e funções); a imagem anterior roda sobre ela e volta
    a usar a `ADMIN_PASSWORD` do `.env`. O `atualizar-java.sh` **recusa** voltar para uma imagem com rótulo abaixo de 10
    se o `.env` daquele perfil não tiver `ADMIN_PASSWORD` (sem ela a anterior não sobe, e o dono ficaria fora): falha
    alto antes de trocar a imagem. Se o dono trocou a senha pelo painel depois da F4a, a anterior volta a aceitar a
    senha antiga (a do `.env`): registrado no runbook.
  - Os gatilhos da D4 continuam valendo numa volta: a imagem anterior que tentar criar usuário com o login de um
    membro recebe `500` (ela não traduz o erro do gatilho); aceito, porque só o login do dono existe na camada e a
    volta é curta.
  - Numa volta, as sessões `e:<id>` abertas caem no `401` da imagem anterior (ela não conhece o `sub`), e o dono entra
    de novo com a senha do `.env`.
- **D9 (decisão da sessão): o acesso da equipe a um cliente (F4b).** `POST /api/equipe/clientes/{id}/acesso`, só em
  sessão da equipe sem acesso, com corpo `{"modo": "ver" | "editar", "motivo": "..."}`:
  1. na camada: confere que o cliente existe (qualquer situação: o suporte precisa entrar em cliente suspenso) e grava
     `equipe.acesso` (`membro_id`, `cliente_id`, `modo`, `motivo`, `aberto_em`, `expira_em`, `encerrado_em`);
  2. `entrarNoCliente(id)`: grava a linha da abertura em `painel_auditoria` **do cliente acessado** (D10);
  3. só então emite o token de acesso: `sub: "e:<id>"`, `v`, `acs: <id do acesso>`, validade 60 min, sem `renovar`
     (o `renovar` de um token de acesso dá o `401` de hoje). Resposta `{"token", "expira_em", "cliente_id", "modo"}`.
  Falha em 2 encerra o acesso gravado em 1 e responde `500`: nenhum acesso sem linha na auditoria do cliente. A cada
  pedido com `acs`, o `FiltroDoCliente` lê o acesso na camada (do membro do token, não encerrado, não vencido; senão o
  `401` de hoje) e liga a sessão da equipe no cliente dele. Nada em memória (decisão 2): encerrar é gravar
  `encerrado_em` (`DELETE /api/equipe/acessos/{id}`, ou o vencimento). Justificativa: o cliente escolhido vem de um
  token assinado que só uma rota da equipe, auditada, emite: o cliente continua não vindo de parâmetro, cabeçalho ou
  corpo do pedido que o usa (F2 D10). Como o painel guarda o token no `localStorage` (uma sessão por navegador), abrir
  o "ver como" numa aba separada, a faixa "você está vendo como" e a confirmação de editar são do bloco de suporte.
- **D10 (confirmada pelo dono em 2026-11-25): o que fica na auditoria
  do cliente acessado.** (1) A abertura: `usuario_id NULL`, `login 'equipe:<login>'`, `metodo 'POST'`, `rota
  '/api/equipe/clientes/{id}/acesso'`, `alvo {"acesso_id": N}`, `status 201`. (2) Toda escrita durante o acesso, pelo
  mecanismo de hoje (`AuditoriaDeEscritas`), já no contexto do cliente, com o mesmo `login`; inclusive as recusadas
  (`403 somente_leitura`). (3) O encerramento: `metodo 'DELETE'`, `rota '/api/equipe/acessos/{id}'`. **Leituras não
  viram linha uma a uma** (o painel consulta a cada poucos segundos; a abertura registra quem, quando, por quê e por
  quanto tempo). `painel_auditoria` não muda de forma (nenhuma coluna nova: a imagem anterior lê a tabela como hoje). A
  linha mostra o login do membro ao cliente de propósito (transparência; LGPD): o que o cliente nunca vê são as tabelas
  da camada.
- **D11 (decisão da sessão): modo `ver` e `editar`.** Em acesso `ver`, toda escrita (`POST`/`PUT`/`PATCH`/`DELETE`)
  responde `403 {"detail": "somente_leitura"}` antes do controller (no `SessaoInterceptor`, depois do token), e a
  auditoria grava a recusa. `editar` exige `motivo` com 3 a 500 caracteres (`422` sem ele); `ver` aceita sem motivo. O
  passe entre painéis, a troca de senha e a abertura de outro acesso são recusados em qualquer sessão de acesso
  (`403 "master"`).
- **D12 (decisão da sessão, confirmar com o dono por ser contrato novo): rotas da equipe (F4b).** Três rotas novas,
  aditivas, nos dois `openapi-*.json` (o código é o mesmo nos dois perfis; no PESSOAL a lista tem um cliente):
  `GET /api/equipe/clientes` (`[{"id", "nome", "situacao"}]`, por `id`), `POST /api/equipe/clientes/{id}/acesso`
  (D9) e `DELETE /api/equipe/acessos/{id}` (`204`). Nova função do catálogo, `equipe`: só sessão da equipe **sem**
  acesso; usuário do painel recebe `403 "master"` (o mesmo de hoje para rota do dono). A lista vem de
  `equipe.clientes()`, `SECURITY DEFINER` do `assistente_resolvedor` (que passa a ler `cliente (nome)`), que devolve
  linha só se `equipe.app_camada_atual() = 'equipe'` (defesa a mais: chamada de um contexto de cliente devolve vazio).
  Nenhuma rota existente muda. As colunas da lista do cofre (§4.5: assinatura, número, última mensagem, custo do mês)
  e a ficha do cliente são do bloco de suporte.
- **D13 (decisão da sessão, confirmar com o dono): logs.** A F2 (D11) restringiu os logs ao cliente da instalação e
  disse que a F4 "troca isso pelo papel de equipe". Decisão: a equipe sempre lê os logs (já lê hoje, como `master`), e o
  usuário do cliente da instalação **com** a função `logs` continua lendo (no PESSOAL e na operação do ATENDIMENTO há
  usuários com permissões gravadas; tirar seria regressão). Usuário de outro cliente continua recebendo o `403` de
  hoje. Vale igual para a `FerramentaBuscarLogs`.
- **D14 (confirmada pelo dono em 2026-11-25; o destino das mensagens gravadas na suspensão é decisão da sessão): situação do
  cliente na resolução (F4b).** Função nova
  `situacao_do_cliente(bigint) RETURNS text`, `SECURITY DEFINER` do resolvedor (que já lê `cliente (id, situacao)`,
  V7). O `ResolvedorDoCliente` devolve o cliente com a situação, e:
  - **login** de usuário de cliente `encerrado`: o `401 "Usuário ou senha errados"` de hoje, contando no bloqueio, com o
    mesmo custo de scrypt; de `suspenso`: entra (o bloco de cobrança vai mostrar o aviso de pagamento no painel);
  - **sessão** (token) de usuário de cliente `encerrado`: o `401` de hoje (`FiltroDoCliente` não liga cliente); de
    `suspenso`: continua;
  - **webhook** de instância de cliente `encerrado`: `200 {"ok": true}` (garantia 3), sem gravar nem tratar nada (nem
    `webhook_evento`), com um `INFO` "webhook de cliente <id> (encerrado) ignorado" (só id e situação, nunca telefone
    nem texto);
  - **webhook** de instância de cliente `suspenso`: **grava e não responde** (pedido do dono: nada se perde e, se o
    cliente regularizar, o histórico está lá). O evento passa pelo caminho de hoje até a gravação, no contexto do
    cliente: `webhook_evento` (a idempotência pelo `wa_msg_id`, garantia 6, e a caixa da F3c, se já existir, com o
    evento terminando `tratado`), a conversa pelas regras de hoje (só onde hoje se grava: conversa cadastrada, número
    do cliente, sem eco) e a `mensagem` recebida. **Para aí:** não roda turno de agente nem IA, não cria
    `atendimento_pedido` nem resposta agendada, não transcreve áudio, não marca "digitando", não envia nada, não
    dispara realerta nem aviso à equipe e não grava `uso` (custo zero). Um `INFO` por evento: "webhook de cliente <id>
    (suspenso): gravado sem responder". O ponto da decisão é um só, logo depois da gravação da mensagem, no
    processamento do webhook (`webhook/` e o processador do ATENDIMENTO e do PESSOAL), conferindo a situação que o
    `ResolvedorDoCliente` devolveu na chegada; `connection.update` e `qrcode.updated` seguem como hoje (a verificação
    dos números já não percorre suspensos, F3 D3).
  - **quando o cliente volta a `ativo`** (decisão da sessão): **nada é respondido retroativamente.** As mensagens
    gravadas na suspensão ficam só como histórico: não há marca nova nem fila de pendentes, e como nenhum
    `atendimento_pedido` nem resposta agendada nasceu na suspensão, o agendador, as retomadas e os realertas da F3 não
    têm o que pegar quando o percurso volta a incluir o cliente. A próxima mensagem do contato depois da reativação
    segue o fluxo normal e o turno lê o histórico de hoje (que já inclui as mensagens da suspensão como contexto).
    Justificativa: responder dias depois a quem escreveu durante a suspensão seria mensagem fora de contexto, com risco
    de banimento na Evolution; quem quiser retomar esses contatos faz pela tela, que é do bloco de suporte/atendimento.
  - **retorno do gateway** e **Central**: um por instalação; o cliente da instalação já é exigido `ativo` na subida
    (CAF2.14), nada muda;
  - **acesso da equipe**: vale em qualquer situação (D9);
  - **tarefas de fundo**: o alcance da F3 (D3) não muda.
  Hoje só existe o cliente 1, `ativo`: nada muda em produção.
- **D15 (decisão da sessão): modelo comercial na camada, sem código que o use (F4b, `V12`).** Tabelas em `equipe`,
  com a política `camada_da_equipe`, dinheiro sempre em centavos (`bigint`), datas `timestamptz`/`date`:
  - `equipe.conta` (uma por cliente, `cliente_id` PK → `public.cliente`): `razao_social`, `documento`, `email_cobranca`,
    `asaas_cliente_id` (único, nulo), `criado_em`, `atualizado_em`.
  - `equipe.plano`: `id`, `codigo` (único), `nome`, `preco_mensal_centavos`, `preco_anual_centavos` (nulo), `ativo`.
  - `equipe.assinatura`: `id`, `cliente_id`, `plano_id`, `periodicidade` (`mensal`/`anual`), `estado` (`teste`,
    `ativa`, `atrasada`, `suspensa`, `cancelada`, os do cofre §4.3), `cortesia` (booleano), `teste_ate`,
    `asaas_assinatura_id` (único, nulo), `cupom` (texto, nulo), `criado_em`, `atualizado_em`; no máximo uma não
    `cancelada` por cliente (índice único parcial).
  - `equipe.pagamento`: `id`, `assinatura_id`, `cliente_id` (FK composta com a assinatura, para não apontar para a de
    outro cliente), `asaas_cobranca_id` (único, nulo), `valor_centavos` (`> 0`), `forma` (`cartao`, `pix`, `boleto`,
    `manual`), `estado` (`pendente`, `pago`, `atrasado`, `estornado`, `cancelado`), `vencimento`, `pago_em`,
    `link_fatura`, `baixa_manual_motivo`, `baixa_manual_por` (→ `equipe.membro`), `nota_fiscal` (nulo), `criado_em`;
    `CHECK`: `forma = 'manual'` exige motivo e membro.
  A aplicação recebe `SELECT, INSERT, UPDATE` nelas (sem `DELETE`: histórico de cobrança não se apaga), sempre sob a
  política. Troca de plano, cupom e nota fiscal ficam previstos por essas colunas (decisão 5 do cofre §3). Como
  `assinatura.estado` vira `cliente.situacao` (ex.: `suspensa` → `suspenso`) é regra do bloco de cobrança; aqui não há
  gatilho entre as duas. Justificativa: o modelo precisa existir para a conta e a cobrança começarem sem mexer na
  fundação; nenhuma tela ou rota nesta entrega.
- **D16 (decisão da sessão): contrato.** Muda só: (1) três rotas novas (D12, F4b); (2) `POST /api/auth/senha` de membro
  da equipe deixa de ser `409` (D7, F4a); (3) `403 {"detail": "somente_leitura"}`, que só uma sessão de acesso recebe
  (F4b). Todo o resto, inclusive `/api/eu`, o login e o passe, fica byte a byte igual; o golden e os
  `ContratoDasRotas*Test` mudam só nesses pontos, e o painel não muda. Aviso ao dono antes de cada merge (regra do
  README).
- **D17 (decisão da sessão): documentação.** ADR-015 (camada da equipe: schema, chave `app.camada`, caminho explícito,
  auditoria no cliente); ADR-014 atualizada (funções `SECURITY DEFINER` permitidas passam de cinco para dez: as duas
  funções dos gatilhos de login e `login_da_equipe(text)` da F4a, e `equipe.clientes()` e `situacao_do_cliente()` da F4b); garantia 10 no `CLAUDE.md`:
  "**camada da equipe**: as tabelas da equipe ficam no schema `equipe`, fora do RLS do cliente, e nenhuma sessão de
  cliente as lê; a equipe só entra num cliente pelo acesso explícito, que fica na auditoria dele".

## Escopo

### F4a — camada da equipe e o dono como usuário (`V10`)
1. `V10__camada_da_equipe.sql` (D2, D4): `CREATE SCHEMA equipe` (dono do schema = o usuário das migrações; `USAGE`
   para a aplicação, nada para `PUBLIC`); `equipe.app_camada_atual()`; `equipe.membro` com RLS forçado e a política
   `camada_da_equipe`; `GRANT SELECT, INSERT, UPDATE` para a aplicação (sem `DELETE`: membro sai por `ativo = false`) e
   na sequência; índice único parcial do `dono`; as duas funções de gatilho do resolvedor e os gatilhos em
   `public.painel_usuario` e `equipe.membro`; `login_da_equipe(text) RETURNS boolean` (resolvedor, `EXECUTE` só da
   aplicação); `GRANT SELECT (login)` em `equipe.membro` para o resolvedor. Falha clara se
   o papel do resolvedor não existir (como V6/V7).
2. `base/cliente/` (D3): `ContextoDoCliente` com a `SessaoDaEquipe` e a forma "camada", `naCamadaDaEquipe`,
   `entrarNoCliente` e `equipe()`; `ClienteNaConexao` com `app.camada`; `FiltroDoCliente` pelo token `e:<id>`
   (D7); `ConferenciaDoIsolamento` passa a conferir também o schema `equipe` (toda tabela com RLS forçado e só a
   `camada_da_equipe`, nenhuma com `tenant_id`, `equipe.app_camada_atual()` como na V10 e não `SECURITY DEFINER`).
3. `base/equipe/` novo: `MembroDaEquipe`, `RepositorioDaEquipe` (na camada), `SementeDoDono` (D5),
   `EquipeCli` (D8). Propriedade `assistente.equipe.login-do-dono` (padrão `dono`).
4. `base/seguranca/`: `ServicoDeToken` (`sub` `e:<id>` com `v`; apelido `admin` até o `exp`, D6; token com a claim
   `acs` é **recusado** com o `401` de hoje já na F4a, para que uma volta da F4b para a F4a nunca transforme um token de
   acesso `ver` numa sessão completa no cliente da instalação), `Sessao`
   (`SessaoDaEquipe`), `Permissoes` (D7, D13), `Segredos.adminPassword()` opcional.
5. `sessao/`: `SessaoController` (login sem `usuario` pelo `dono`, com `usuario` equipe primeiro, troca de senha do
   membro, `/api/eu` igual), `ServicoDePasse`/`PasseController` (D7), auditoria com `equipe:<login>`
   (`auditoria/Auditoria`).
6. Deploy: `deploy/vps/equipe.sh` (D8); `atualizar-java.sh` com `10 → 9` na `versao_compativel_com` e a recusa de
   voltar abaixo de 10 sem `ADMIN_PASSWORD`; `atendimento.sh` e o `deploy.yml` deixam de exigir a `ADMIN_PASSWORD` quando
   o banco já tem `dono` (só avisam); rótulo `br.com.confirmia.flyway` em 10; `contar.sh` conta também o schema
   `equipe`; runbook em `deploy/vps/README.md` (a ordem da D8, a CLI, quando tirar a `ADMIN_PASSWORD`).
7. Testes: infraestrutura (`PostgresDeTeste` com conexão na camada, `comoAppNaCamada()`; semente de membro por SQL),
   e os da seção "Testes exigidos" da F4a.
8. Docs: ADR-015, ADR-014 (funções), garantia 10, `.claude/rules/java.md` (tabela nova da equipe vai no schema
   `equipe` com a política; SQL do schema `equipe` só em `base/equipe/`), `docs/fundacao/progresso.md`.

### F4b — acesso entre clientes, situação do cliente e modelo comercial (`V11`, `V12`)
1. `V11__acesso_da_equipe.sql` (D9, D12, D14): `equipe.acesso` (RLS forçado, política da camada, FK para
   `equipe.membro` e `public.cliente`; `SELECT, INSERT, UPDATE` para a aplicação); `equipe.clientes()` e
   `situacao_do_cliente(bigint)` (`SECURITY DEFINER` do resolvedor, `search_path` fixo, `EXECUTE` só da aplicação);
   `GRANT SELECT (nome)` em `cliente` para o resolvedor.
2. `V12__modelo_comercial.sql` (D15): `equipe.conta`, `equipe.plano`, `equipe.assinatura`, `equipe.pagamento`, com
   RLS forçado, a política da camada e as permissões da D15.
3. `base/equipe/AcessosDaEquipe` (abrir, conferir, encerrar; D9, D10) e o módulo `equipe/` com o `EquipeController`
   (as três rotas da D12), a função `equipe` no `CatalogoDePermissoes` e o `somente_leitura` no `SessaoInterceptor`
   (D11).
4. `ResolvedorDoCliente` com a situação (D14): login, sessão, webhook (`ReceptorDoWebhook`: `encerrado` ignorado na
   chegada; `suspenso` grava e para depois da gravação da mensagem, no processamento do webhook).
5. `docs/contrato/openapi-{pessoal,atendimento}.json` com as três rotas; `rotas-entre-clientes.json` classificando-as
   (`equipe`).
6. Testes da seção "Testes exigidos" da F4b, inclusive o do "pronto" (`isolamento/EquipeEntreClientesTest`).
7. `atualizar-java.sh`: `11 → 10` e `12 → 11`; rótulo em 12. Docs: ADR-014/015, `progresso.md`, pendências.

## Fora do escopo
- Telas da equipe: lista de clientes com assinatura, número, última mensagem, falhas e custo do mês; ficha do cliente;
  ações (cortesia, baixa manual, suspender, reativar); a faixa "você está vendo como", a aba separada e a confirmação
  de editar no painel (bloco de suporte).
- Rotas para criar, editar ou desativar membros da equipe (até lá, a CLI da D8); papéis com permissões diferentes
  entre `dono` e `equipe`.
- Conta e cadastro (Google, e-mail, aceite, aprovação, provisionamento, criação de cliente e de parceiro), cobrança no
  Asaas (webhook do Asaas, estados, suspensão no 5º dia), troca de plano, cupom e nota fiscal: só as colunas.
- Ver e editar limites e avisos de limite da F3 pela equipe (seguem por SQL); notificar a equipe por WhatsApp ou e-mail.
- Auditar cada leitura de uma sessão de acesso (D10); exportação e exclusão por cliente (LGPD).
- Painel de parceiro; chave do gateway por cliente; `ConfigDaEmpresa` por cliente.
- Mudar o formato do passe entre painéis ou o `/api/eu`.

## Arquivos e interfaces
- Migrações (reservadas): `V10__camada_da_equipe.sql` (F4a); `V11__acesso_da_equipe.sql`, `V12__modelo_comercial.sql`
  (F4b). Sem placeholder novo (`${usuario_app}`, `${usuario_resolvedor}` bastam).
- `src/main/java/br/com/confirmia/assistente/base/cliente/`:
  - `ContextoDoCliente` — novos `static <T> T naCamadaDaEquipe(Callable<T>)`,
    `static <T> T entrarNoCliente(IdDoCliente, Callable<T>)`, `static <T> T daEquipe(SessaoDaEquipe, IdDoCliente,
    Callable<T>)` (o filtro), `static Optional<SessaoDaEquipe> equipe()`; os de hoje sem mudança de assinatura.
  - `SessaoDaEquipe` — `record SessaoDaEquipe(long membroId, String login, PapelDaEquipe papel, @Nullable Long acessoId,
    ModoDeAcesso modo)`; `PapelDaEquipe { DONO, EQUIPE }`; `ModoDeAcesso { PROPRIO, VER, EDITAR }`.
  - `ClienteNaConexao` (duas chaves), `FiltroDoCliente`, `ResolvedorDoCliente` (`doMaster` sai; F4b:
    `record ClienteResolvido(IdDoCliente id, String situacao)`), `ConferenciaDoIsolamento`.
- `src/main/java/br/com/confirmia/assistente/base/equipe/`: `MembroDaEquipe`, `RepositorioDaEquipe`, `SementeDoDono`,
  `EquipeCli` (F4a); `AcessosDaEquipe`, `AcessoDaEquipe` (F4b).
- `src/main/java/br/com/confirmia/assistente/equipe/EquipeController` (F4b).
- Alterados: `base/seguranca/{ServicoDeToken,Sessao,Permissoes,CatalogoDePermissoes,SessaoInterceptor}`,
  `base/config/Segredos`, `sessao/{SessaoController,ServicoDePasse,PasseController}`, `auditoria/Auditoria`,
  `webhook/ReceptorDoWebhook` (F4b), `atendimento/assistente/FerramentaBuscarLogs` (D13, se a regra estiver nela).
- Rotas novas (F4b): `GET /api/equipe/clientes` → `200 [{"id": int, "nome": str, "situacao": str}]`;
  `POST /api/equipe/clientes/{id}/acesso` com `{"modo": "ver"|"editar", "motivo": str|null}` →
  `201 {"token", "expira_em", "cliente_id", "modo"}`, `404` cliente inexistente, `422` corpo inválido;
  `DELETE /api/equipe/acessos/{id}` → `204`, `404` se não é do membro. Todas `403 "master"` para usuário do painel e
  para sessão de acesso.
- Configuração: `assistente.equipe.login-do-dono` (padrão `dono`); `assistente.equipe.acesso.validade` (padrão 60 min).
- Testes novos (F4a): `base/cliente/CamadaDaEquipeNoBancoTest`, `base/cliente/ContextoDaEquipeTest`,
  `base/equipe/{SementeDoDono,RepositorioDaEquipe,EquipeCli,LoginUnicoEntreCamadas}Test`,
  `sessao/{LoginDaEquipe,SessaoDaEquipe,TrocaDeSenhaDaEquipe,PasseDaEquipe}Test`, `base/cliente/VoltaDaV10ParaV9Test`,
  `arquitetura/CamadaDaEquipeNoFonteTest`; alterados `CatalogoDoIsolamentoTest`, `LoginDoDonoTest`,
  `ConfiguracaoDaSubidaTest`, `TrocaDaPropriaSenhaTest`, `deploy/tests` (`equipe.sh`, `atualizar-java.sh`).
- Testes novos (F4b): `isolamento/EquipeEntreClientesTest` (o "pronto"), `equipe/EquipeControllerTest`,
  `base/equipe/AcessosDaEquipeTest`, `base/cliente/SituacaoDoClienteTest`, `webhook/WebhookDeClienteNaoAtivoTest`,
  `webhook/WebhookDeClienteSuspensoTest`,
  `base/equipe/ModeloComercialNoBancoTest`, `base/cliente/VoltaDaV12ParaV10Test`.

## Critérios de aceite
F4a
- **CAF4.1** Dado o schema na V10, quando o catálogo é lido, então toda tabela do schema `equipe` tem RLS `ENABLE` e
  `FORCE`, exatamente a política `camada_da_equipe` (permissiva, todos os comandos, `USING` e `WITH CHECK` por
  `equipe.app_camada_atual() = 'equipe'`) e nenhuma coluna `tenant_id`; uma tabela nova em `equipe` sem isso faz o
  teste reprovar; as tabelas de `public` seguem as regras da F2 sem mudança (CAF2.1–2.3).
- **CAF4.2** Dada uma conexão da aplicação no cliente A, no global ou sem nada, quando lê, insere ou altera
  `equipe.membro`, então lê 0 linhas e a escrita é recusada; na camada, lê e grava; na camada, as tabelas de negócio
  devolvem 0 linhas e o `INSERT` nelas falha.
- **CAF4.3** Dado o `ContextoDoCliente`, quando `naCamadaDaEquipe` é chamado dentro de sessão de cliente, de sessão de
  acesso ou com transação aberta, então `IllegalStateException`; quando `entrarNoCliente` é chamado fora da camada, então
  `IllegalStateException`; dentro da camada, roda no cliente e, ao sair, a conexão volta à camada; uma conexão
  devolvida pela camada nunca chega a um pedido de cliente com `app.camada = 'equipe'` (a retirada sobrescreve as duas
  chaves).
- **CAF4.4** Dado um banco sem membro `dono` e com a `ADMIN_PASSWORD` definida, quando a aplicação sobe, então existe
  um `dono` ativo com o login configurado, `trocar_senha = false` e hash que confere com a `ADMIN_PASSWORD`; uma
  segunda subida não cria outro nem muda o hash, mesmo com outra `ADMIN_PASSWORD` (só loga o `WARN`); duas subidas
  simultâneas criam um só.
- **CAF4.5** Dado um banco sem `dono` e sem `ADMIN_PASSWORD`, quando a aplicação sobe, então a subida falha com
  mensagem clara e sem valor de segredo; com `dono` e sem `ADMIN_PASSWORD`, sobe; com `dono` inativo, sobe e loga um
  `ERROR` que aponta a CLI; com o login do dono igual ao de um `painel_usuario`, a subida falha com mensagem clara.
- **CAF4.6** Dado o `dono` criado pela semente, quando `POST /api/auth/login` chega só com `senha` (a mesma
  `ADMIN_PASSWORD`), então `200` com o corpo de hoje e token `sub: "e:<id>"` com `v`; senha errada dá `401 "Senha
  errada"` e conta no bloqueio por IP como hoje; com `usuario = <login do dono>` também entra; membro inativo ou login
  inexistente dá `401 "Usuário ou senha errados"` com o mesmo tempo de scrypt.
- **CAF4.7** Dada uma sessão de membro, quando chama `/api/eu`, então o corpo é byte a byte o do `master` de hoje;
  quando chama rotas `SO_MASTER` e de qualquer função, então passa como o `master` passa hoje; quando escreve, então a
  linha de auditoria tem `usuario_id NULL` e `login 'equipe:<login>'` e aparece no filtro "Administrador".
- **CAF4.8** Dado um token de membro, quando a `versao_sessao` sobe (troca de senha, CLI) ou o membro é desativado,
  então o próximo pedido com o token antigo dá o `401` de hoje.
- **CAF4.9** Dado um token `sub: "admin"` emitido pela imagem anterior e ainda dentro do `exp`, quando chega, então vale
  como sessão do `dono` no cliente da instalação; o `renovar` dele devolve token `e:<id>`; nenhum caminho do painel
  emite `sub: "admin"` depois da F4a. Um token `e:<id>` com a claim `acs` dá o `401` de hoje na F4a (D6, Escopo F4a.4).
- **CAF4.10** Dada uma sessão de membro, quando `POST /api/auth/senha` com a senha atual certa e uma nova válida, então
  `200` com sessão nova, o hash do membro muda e o token antigo deixa de valer; senha atual errada dá o `422` de hoje e
  conta no bloqueio; as regras de senha fraca são as de hoje.
- **CAF4.11** Dado o passe entre painéis, quando o membro `dono` emite, então o passe tem o formato de hoje
  (`sub: "admin"`) e o outro lado, ao trocar, emite sessão do **seu** `dono`; membro `equipe` recebe `403 "master"`.
- **CAF4.12** Dado um login que existe em `equipe.membro`, quando um usuário do painel é criado ou renomeado com ele
  (por qualquer cliente), então a rota responde o `409` de login repetido de hoje, inclusive na corrida em que o membro
  nasce entre a conferência e o `INSERT` (o `23505` do gatilho vira o mesmo `409`); o inverso (membro com login de
  usuário de qualquer cliente) é recusado pelo banco e pela CLI.
- **CAF4.13** Dada a `EquipeCli` com o usuário dono do schema, quando `redefinir-senha <login>` lê a senha da entrada
  padrão, então o hash muda, a `versao_sessao` sobe e a saída e o log não contêm a senha; `reativar` liga o membro;
  `criar-membro` cria um `equipe` com `trocar_senha = true`.
- **CAF4.14** Dado um banco na V10 com o `dono` criado, quando a imagem anterior (V9 ou a última mergeada) sobe com a
  `ADMIN_PASSWORD` no `.env`, então sobe saudável, o login só com senha funciona e grava (a
  `ConferenciaDoIsolamento` dela aceita o schema `equipe`); o `atualizar-java.sh` recusa essa volta se o `.env` do perfil
  não tiver `ADMIN_PASSWORD`.
- **CAF4.15** Dada a suíte inteira, quando roda, então passa; golden e `ContratoDasRotas*Test` mudam só no caso da D7
  (senha do membro); o painel (`frontend`) não muda; `src/main` só cita o schema `equipe` em `base/equipe/` e
  `app.camada` em `base/cliente/`; a linha de base do ArchUnit e dos avisos não cresce.

F4b
- **CAF4.16 (o "pronto")** Dados os clientes A e B, cada um com conversas, usuários e auditoria, e um membro da equipe,
  quando o membro abre acesso a A e a B e chama `GET /api/conversas` (e as rotas de lista classificadas como "lista" no
  `rotas-entre-clientes.json`) com cada token, então vê os dados de A com o token de A e os de B com o de B, nunca
  misturados; a auditoria de A tem a linha da abertura do acesso a A e **não** a de B, e vice-versa.
- **CAF4.17** Dado um usuário do painel do cliente B (com todas as funções), quando chama **cada** rota dos dois
  contratos, então nenhuma resposta contém dado de tabela do schema `equipe` (membro, acesso, conta, plano, assinatura,
  pagamento) nem lista outros clientes; as três rotas da equipe dão `403 "master"`; uma conexão da aplicação no cliente B
  lê 0 linhas de cada tabela do schema `equipe` e `equipe.clientes()` devolve vazio.
- **CAF4.18** Dado um acesso `ver` ao cliente A, quando o membro faz qualquer escrita, então `403 {"detail":
  "somente_leitura"}`, nada muda em A e a auditoria de A grava a recusa; com acesso `editar`, a escrita acontece e a
  linha de auditoria de A tem `login 'equipe:<login>'`; `editar` sem motivo dá `422`.
- **CAF4.19** Dado um token de acesso, quando passa a validade, quando o acesso é encerrado (`DELETE`) ou quando o
  membro é desativado, então o pedido seguinte dá o `401` de hoje; o `renovar` com ele dá `401`; dentro do acesso,
  passe, troca de senha e abrir outro acesso dão `403 "master"`.
- **CAF4.20** Dada uma falha ao gravar a linha de auditoria no cliente (gatilho de falha no teste), quando o membro
  abre o acesso, então a resposta é `500`, nenhum token sai e o `equipe.acesso` gravado fica encerrado.
- **CAF4.21** Dado `GET /api/equipe/clientes` numa sessão de membro, então a lista traz todos os clientes, de qualquer
  situação, com `id`, `nome` e `situacao`, ordenada por `id`; no PESSOAL, só o cliente 1.
- **CAF4.22** Dado um cliente `encerrado`, quando um usuário dele faz login, então o `401` de hoje (com scrypt e
  contando no bloqueio); quando um token dele chega, então `401`; quando chega webhook da instância dele, então `200
  {"ok": true}` e nada é gravado (nem `webhook_evento`). Dado um cliente `suspenso`: login e sessão funcionam. Dado um
  acesso da equipe a cliente suspenso ou encerrado, então funciona.
- **CAF4.22a** Dado um cliente `suspenso` com conversa cadastrada, quando chega webhook de mensagem (texto e áudio) da
  instância dele, então `200 {"ok": true}`, o `webhook_evento` e a `mensagem` recebida ficam gravados no cliente dele,
  e nada mais acontece: nenhuma chamada à IA nem ao transcritor (falsos sem nenhum pedido), nenhum envio nem
  "digitando" na Evolution falsa, nenhuma linha nova em `atendimento_pedido`, `mensagem_enviada`, `uso` ou
  `atendimento_evento` de aviso; a mesma mensagem reentregue não grava de novo (garantia 6).
- **CAF4.22b** Dado esse cliente voltando a `ativo`, quando o agendador, as retomadas, os realertas e o envio em massa
  dão uma volta (`Clock` fixo), então nenhuma mensagem sai para as conversas da suspensão; quando chega uma mensagem
  nova do mesmo contato, então ela é respondida uma vez pelo fluxo normal e o histórico do turno contém as mensagens
  gravadas na suspensão.
- **CAF4.23** Dado o schema na V12, quando o catálogo é lido, então as tabelas `conta`, `plano`, `assinatura` e
  `pagamento` existem no schema `equipe` com a política da camada; a aplicação não consegue `DELETE` nelas; um
  `pagamento` de assinatura de outro cliente é recusado pela FK composta; `forma = 'manual'` sem motivo é recusada; duas
  assinaturas não canceladas do mesmo cliente são recusadas.
- **CAF4.24** Dado um banco na V12, quando a imagem da F4a sobe, então fica saudável e grava (V11 e V12 só
  acrescentam); a `versao_compativel_com` tem 12 → 11 → 10.
- **CAF4.25** Dada a suíte inteira, quando roda, então passa; os `openapi-*.json` mudam só pelas três rotas da equipe;
  nenhuma rota existente muda de status ou corpo; o painel não muda.

## Testes exigidos
- CAF4.1 → `CatalogoDoIsolamentoTest` ampliado (schema `equipe` em `pg_class`, `pg_policy` com `pg_get_expr`,
  `information_schema.columns`), com o caso de quebra num banco de rascunho (tabela em `equipe` sem política).
- CAF4.2 → `CamadaDaEquipeNoBancoTest`: conexões `comoAppDoCliente(A)`, `comoAppSemCliente()`, global e
  `comoAppNaCamada()`, parametrizado pelas tabelas de `equipe` lidas do catálogo; casos `app.camada` `'EQUIPE'`,
  `' equipe'`, `'equipe '` (todos fechados).
- CAF4.3 → `ContextoDaEquipeTest`: pool de 1 conexão real; sequência camada → cliente A → camada → global → cliente B
  conferindo `current_setting` das duas chaves; transação do Spring aberta; thread virtual com `propagar` levando a
  sessão da equipe.
- CAF4.4/4.5 → `SementeDoDonoTest` (contexto subindo com e sem `ADMIN_PASSWORD`, com dono inativo, com colisão de
  login; duas sementes em threads), `ConfiguracaoDaSubidaTest` alterado.
- CAF4.6/4.7/4.8/4.9 → `LoginDaEquipeTest`, `SessaoDaEquipeTest` (MockMvc; `/api/eu` comparado com o golden do
  `master`; token `admin` forjado com o segredo de teste e `exp` futuro; `renovar`), `LoginDoDonoTest` alterado (a mesma
  bateria de hoje passa com a senha no banco).
- CAF4.10 → `TrocaDeSenhaDaEquipeTest`; CAF4.11 → `PasseDaEquipeTest` (as duas instalações falsas no mesmo processo,
  como os testes do passe de hoje).
- CAF4.12 → `LoginUnicoEntreCamadasTest` (rota de usuários e SQL direto no membro).
- CAF4.13 → `EquipeCliTest` (banco do Testcontainers como dono, entrada padrão simulada, varredura da saída e do log) e
  `deploy/tests` para o `equipe.sh` (sem rede, com `docker` falso).
- CAF4.14 → `VoltaDaV10ParaV9Test` (a `ConferenciaDoIsolamento` da imagem anterior, copiada para o teste como na F3a,
  sobre o banco na V10) e `deploy/tests/test_flyway_no_rollback.py` (tabela de compatibilidade e a recusa sem
  `ADMIN_PASSWORD`); homologação local com as duas imagens.
- CAF4.15 → esteira (`pronto`), `arquitetura/CamadaDaEquipeNoFonteTest` (busca no fonte e ArchUnit),
  `scripts/ci_avisos.py`, diff de `docs/contrato/` e `src/test/resources/golden/` só no ponto da D7.
- CAF4.16/4.17 → `isolamento/EquipeEntreClientesTest`: semeia A e B (como dono, `SET LOCAL app.tenant_id`) e um membro
  (na camada), abre os dois acessos pela rota, chama as rotas de lista com cada token e confere a `painel_auditoria`
  de cada cliente como superusuário; depois, como usuário de B, percorre todas as rotas do `rotas-entre-clientes.json`
  procurando valores sentinela gravados nas tabelas da camada (login do membro só na linha de auditoria; nome de plano,
  documento, `asaas_*`, motivo do acesso).
- CAF4.18/4.19/4.20 → `AcessosDaEquipeTest` e `EquipeControllerTest` (`Clock` fixo para a validade; gatilho que falha
  no `INSERT` de `painel_auditoria`).
- CAF4.21 → `EquipeControllerTest` com quatro clientes (ativo, suspenso, encerrado, outro ativo).
- CAF4.22 → `SituacaoDoClienteTest` e `WebhookDeClienteNaoAtivoTest` (canal e Evolution falsos, sem rede).
- CAF4.22a/4.22b → `WebhookDeClienteSuspensoTest` nos dois perfis (Evolution, Anthropic e transcritor falsos, sem
  rede; contagem de pedidos nos falsos e de linhas por tabela antes e depois; troca para `ativo` por SQL como dono e
  uma volta de cada tarefa da F3 com `Clock` fixo).
- CAF4.23 → `ModeloComercialNoBancoTest`; CAF4.24 → `VoltaDaV12ParaV10Test` e `test_flyway_no_rollback.py`.
- CAF4.25 → esteira e `ContratoSemClienteTest` (as rotas novas não têm parâmetro de cliente além do `{id}` da rota
  da equipe, que só a sessão da equipe alcança).
- Casos de quebra gerais: `sub` `e:0`, `e:-1`, `e:abc`, `e:1` sem `v`; `acs` de outro membro; `acs` com `sub` de
  usuário (`u:5` com `acs` → ignorado e o pedido segue como usuário); login com caixa diferente; `ADMIN_PASSWORD` só
  com espaços; senha unicode (o `LoginDoDonoComSenhaUnicodeTest` de hoje passa pelo banco).

## Verificação ponta a ponta
- Cada fatia: `python scripts/suite.py tudo` verde (mutex), `pronto` verde na esteira, matriz CA → teste no PR, revisor
  conferindo a D2 (nada da camada em `public`) e a D3 (nenhum aninhamento fora do caminho explícito).
- Homologação local antes de cada merge (Docker local, dados e env sintéticos, nenhum WhatsApp): imagem da `main` →
  imagem da fatia (Flyway até a nova versão) → login só com senha nos dois perfis → (F4a) CLI `redefinir-senha` e login
  com a nova → imagem anterior sobre o schema novo, saudável e com login pela `ADMIN_PASSWORD` → `atualizar-java.sh`
  recusando a volta com o `.env` sem `ADMIN_PASSWORD`. Na F4b, também dois clientes semeados por SQL, acesso aos dois
  pela rota e a auditoria de cada um conferida.

### Produção: o que muda, o que observar, como voltar
Hoje produção tem um cliente só (o 1) e o dono entra pela `ADMIN_PASSWORD` nos dois perfis.

**F4a — muda onde a senha do dono é conferida** (o banco, não o `.env`). **Antes do merge: parar e pedir o ok do dono**
(mexe no acesso aos dois painéis e no banco de produção), com a `ADMIN_PASSWORD` conferida no `.env` dos dois perfis.
- O que muda: a primeira subida cria o `dono` com a senha de hoje; o login continua igual na tela; o token passa a ser
  `e:<id>` (sessões abertas continuam até expirar); a troca de senha do dono passa a funcionar pelo painel; as linhas
  novas de auditoria do dono têm `login 'equipe:dono'`.
- Observar: `flyway_schema_history` na 10 nos dois bancos; `select login, papel, ativo, trocar_senha from
  equipe.membro` (como superusuário) com um `dono` ativo em cada; login no painel do PESSOAL e do ATENDIMENTO só com a
  senha; uma escrita qualquer gerando linha `equipe:dono` na auditoria; o passe entre os dois painéis; o `WARN` da
  `ADMIN_PASSWORD` uma vez por subida; webhook `200`; 0 `ERROR` novo e 0 `SemClienteNoContexto`.
- Voltar: `atualizar-java.sh` com a imagem anterior (roda sobre a V10; volta a usar a `ADMIN_PASSWORD`, que **precisa**
  estar no `.env`: o script recusa sem ela). Nada a desfazer no banco. Se o dono tiver trocado a senha pelo painel, a
  anterior aceita a do `.env`.
- Depois: tirar a `ADMIN_PASSWORD` do `.env` só depois de 7 dias e da F4b estável (D8); conferir a subida sem ela.

**F4b — nada muda de comportamento** (um cliente só, `ativo`; ninguém usa as rotas novas ainda).
- Observar: `flyway_schema_history` na 12; `GET /api/equipe/clientes` com a sessão do dono devolvendo o cliente 1;
  abrir e encerrar um acesso `ver` ao cliente 1 e ver as duas linhas na auditoria dele; uma escrita com o token `ver`
  dando `403 somente_leitura`; webhook `200` com mensagem gravada (o cliente 1 é `ativo`); login de usuário do painel;
  0 `ERROR` novo.
- Voltar: `atualizar-java.sh` com a imagem da F4a (roda sobre a V12; as tabelas novas ficam sem uso). Acessos abertos
  deixam de valer (a F4a recusa token com `acs`: cai no `401`, nunca vira sessão no cliente da instalação).
