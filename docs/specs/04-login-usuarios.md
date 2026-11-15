# 04 — Login, usuários e permissões

## Objetivo

Portar para Java o ciclo de sessão do painel (login, renovação, troca da própria senha, `/api/eu`), a gestão de usuários
e o leitor da auditoria, e completar o núcleo de permissões com o catálogo inteiro do Python. É o pré-requisito para o
painel funcionar só com o Java e calibra o custo de uma fatia de CRUD de painel com o núcleo pronto (hipótese de ~0,6×).

## Decisões

- **D1. Recorte** (recomendação do inventário, dono aceitou e pediu autonomia, 2026-11-15). Entram `POST
  /api/auth/login`, `POST /api/auth/renovar`, `POST /api/auth/senha`, `GET /api/eu`, `GET/POST /api/usuarios`,
  `GET/PUT/DELETE /api/usuarios/{id}`, `POST /api/usuarios/{id}/senha` e `GET /api/auditoria`
  (`C:\Git\Assistente\rotas.py:73-120`, `211-411`, `619-698`, `700-901`; `db.py:874-915`; `permissoes.py`). O passe para
  o outro painel (spec 09: `/api/auth/passe`, `/api/auth/passe/trocar`) fica fora.
- **D2. Catálogo de permissões completo.** O `Permissoes` do Java passa a ter o `CATALOGO` inteiro de `permissoes.py`
  (todas as funções, rótulos por perfil, níveis, perfis e rotas), `LIVRES`, `SO_MASTER`, `SO_MASTER_NO_ATENDIMENTO`,
  `DURANTE_TROCA_DE_SENHA`, `efetivas`, `do_master` e `catalogo_do_perfil`, inclusive de funções cujas rotas ainda não
  foram portadas (a grade de permissões e o `/api/eu` mostram todas). O `validar(app)` do Java confere só um sentido:
  toda rota `/api/**` do Java está no catálogo (ou em `SEM_SESSAO`) e passa pela conferência; o inverso (rota do
  catálogo que o Java ainda não tem) não é erro enquanto a migração é parcial.
- **D3. Configuração ausente.** No Python, sem `ADMIN_PASSWORD` ou `JWT_SECRET` a API toda responde 503
  (`rotas.py:73-78`). O Java mantém a decisão da spec 01 de **não subir** com `JWT_SECRET` ausente ou curto e passa a
  não subir também sem `ADMIN_PASSWORD` (falha cedo, sem o valor na mensagem). Desvio consciente do Python, registrado
  em `docs/pendencias.md`: um erro de configuração não é contrato de API.
- **D4. Hash de senha** idêntico ao Python: scrypt N=2^14, r=8, p=1, sal de 16 bytes, hash de 32, formato
  `scrypt$N$r$p$sal$hash` (`rotas.py:278-319`), com BouncyCastle (`bcprov`, dependência nova, versão gerenciada ou fixada
  no `pom.xml`). Um hash gerado pelo Python confere no Java e vice-versa. Comparação em tempo constante; o `hash_falso`
  para login inexistente, para o tempo de resposta não revelar quem existe.
- **D5. Bloqueio de força bruta** em memória, como o Python (`rotas.py:211-256`): 5 falhas por IP ou por login em 60 s,
  20 somando todos os IPs; 429 com `Retry-After`; relógio monotônico injetável (para os testes), nunca `System.nanoTime`
  direto no código de regra. Concorrência: falhas simultâneas nunca deixam passar mais tentativas que o limite.
- **D6. Token** igual ao `checar_token`/emissão do Python (`rotas.py:259-270`): `sub`, `iat`, `exp` (12 h, sem passar
  de 7 dias desde o login), `login`, `v` = `versao_sessao`; `expira_em` em ISO com `Z`. O `ServicoDeToken` da spec 01
  ganha a emissão.
- **D7. Corpo inválido em UTF-8** (pendência da spec 02): com `Content-Type` JSON e bytes que não são UTF-8 válido, o
  Java responde como o FastAPI (`routing.py:469-473`): 400 `{"detail": "There was an error parsing the body"}`, antes do
  token, em toda rota com corpo JSON. Fecha a pendência.
- **D8. Corpo antes do token** (D10 da spec 02) vale para as rotas novas com corpo; o login não tem sessão
  (`SEM_SESSAO`), mas tem o teto de 1 MiB e a validação no formato do pydantic.
- **D9. Tempo** pelo `Clock` injetado (`ultimo_login_em`, `exp`, `criado_em`), como nas specs anteriores.
- **D10. Decisões da fase vermelha** (orquestrador, 2026-11-15, regra de autonomia), todas seguindo o Python:
  - o login devolve só `{token, expira_em}`; a "indicação" de `trocar_senha` do CA04.2 é o `trocar_senha: true` no
    `/api/eu` e o 403 `trocar_senha` no resto;
  - o 400 do UTF-8 inválido (D7) é auditado com status 400 quando o token é válido, como o `HTTPException` do Python;
  - `GET /api/auditoria` aceita a data no formato básico (`20261004`), como o `date.fromisoformat` do Python 3.13;
  - o bloqueio (D5) lê o tempo do `Clock` injetado (o teste controla a janela com o `RelogioDeTeste`), não de um
    relógio separado; o login acima de 1 MiB dá o 413 do núcleo (D8);
  - mensagens dos 409/422 da troca de senha e dos usuários são os textos exatos do `HTTPException` do Python.

## Escopo

- Login (`rotas.py:375-410`): sem `usuario` compara com `ADMIN_PASSWORD` em tempo constante e emite `sub=admin`; com
  `usuario` normaliza (ASCII, minúsculas, `[a-z0-9._@-]{3,60}`), senha acima de 128 nunca confere, `hash_falso` para o
  inexistente, a rechecagem do bloqueio depois do scrypt, a mesma resposta 401 para inexistente, inativo e senha
  errada; grava `ultimo_login_em`; resposta com o token e `expira_em`.
- `/api/auth/renovar` (`rotas.py:648-658`): teto de 7 dias desde o login, login no futuro dá 401, sem auditoria.
- `/api/auth/senha` (`rotas.py:666-697`): o dono recebe 409; senha atual errada dá 422 e conta no bloqueio; UPDATE só
  com a `versao_sessao` atual, incrementando a versão; resposta com `Cache-Control: no-store`.
- `/api/eu` (`rotas.py:622-646`): quem está logado, as permissões efetivas e o que o painel lê dali.
- Usuários (`rotas.py:700-863`): listar, ver, criar (senha provisória, `trocar_senha=1`), editar (permissões validadas
  contra o catálogo do perfil), excluir, redefinir a senha; desativar ou redefinir incrementa `versao_sessao`; só o
  dono (`SO_MASTER`).
- `GET /api/auditoria` (`rotas.py:865-901`): filtros, paginação e formato do Python; só o dono.
- Permissões (D2): `SessaoInterceptor`/`Permissoes` passam a usar o catálogo completo, com `LIVRES` (qualquer sessão),
  `SO_MASTER` (403 para usuário), `DURANTE_TROCA_DE_SENHA` (com `trocar_senha=1` só essas; hoje o Java dá 403
  `trocar_senha` até em `/api/eu`), `SO_MASTER_NO_ATENDIMENTO` e o `validar` de um sentido na subida.
- Auditoria das escritas (D5 da spec 02) cobre as rotas novas como o middleware do Python (inclusive o que o login e a
  troca de senha gravam ou não gravam: conferir `main.py:190-216` e `rotas.py:169-208`).
- D7 (UTF-8 inválido) no núcleo.
- `scripts/paridade/`: paridade das rotas novas (login do dono e de usuário com hash gerado pelo Python, bloqueio,
  renovar, senha, eu, usuários, auditoria) com o SQLite sintético.
- `docs/poc-medicao.md`: seção da fatia 04.

## Fora do escopo

- Passe para o outro painel (spec 09), `/api/status`, `/api/opcoes`, `/api/docs`, os arquivos de `/admin`.
- Qualquer outra rota de função do catálogo (agentes, serviços, conversas, atendimento...): só os dados do catálogo
  entram (D2).
- Mudança de schema ou no repo Python; tela do painel.

## Arquivos e interfaces

- `nucleo/`: `Permissoes` (catálogo completo), `SessaoInterceptor` (livres, só do dono, troca de senha), `ServicoDeToken`
  (emissão), `SenhaScrypt` (hash e conferência), `BloqueioDeLogin` (força bruta), validação do catálogo na subida, D7.
- `sessao/` (ou `painel/`): controllers de auth, `eu` e usuários; `auditoria/`: o leitor da auditoria. Nomes a critério
  do implementador.
- `pom.xml`: `org.bouncycastle:bcprov-jdk18on`.
- `application.properties`: `assistente.admin-password=${ADMIN_PASSWORD}` (sem padrão: sem ela, a subida falha).
- Testes em `src/test/java/...` com o CA no nome (`ca04_N_...`).
- Tabelas usadas: `painel_usuario`, `painel_permissao`, `painel_auditoria` (sem schema novo).

## Critérios de aceite

- **CA04.1 Login do dono.** Sem `usuario` e com a `ADMIN_PASSWORD` certa, 200 com token `sub=admin` e `expira_em`; senha
  errada 401; comparação em tempo constante.
- **CA04.2 Login de usuário.** Login normalizado (caixa, espaços, ASCII), senha certa dá token `sub=u:<id>` com `v`;
  inexistente, inativo e senha errada dão o mesmo 401 (corpo e cabeçalhos); senha acima de 128 nunca confere;
  `ultimo_login_em` gravado; usuário com `trocar_senha=1` loga e recebe a indicação do Python.
- **CA04.3 Hash.** Um hash scrypt gerado pelo Python (fixado no teste, sintético) confere no Java; um hash gerado pelo
  Java confere no Python (verificado na paridade); formato `scrypt$...` igual.
- **CA04.4 Bloqueio.** 5 falhas do mesmo IP ou do mesmo login em 60 s dão 429 com `Retry-After`; 20 no total dos IPs
  também; depois da janela, libera; 30 tentativas simultâneas não passam do limite; a senha errada na troca de senha
  conta.
- **CA04.5 Tempo de resposta.** Login de usuário inexistente executa o scrypt do `hash_falso` (mesma ordem de tempo que
  senha errada; o teste prova a chamada, não um cronômetro frágil).
- **CA04.6 Renovar.** Token válido renova com o mesmo `iat` de login e novo `exp`, sem passar de 7 dias desde o login;
  login no futuro dá 401; sem linha de auditoria.
- **CA04.7 Troca da própria senha.** Dono 409; senha atual errada 422 (conta no bloqueio); nova senha fora das regras do
  Python 422; sucesso incrementa `versao_sessao` (o token antigo deixa de valer), zera `trocar_senha` e responde com
  `Cache-Control: no-store`; UPDATE condicionado à versão atual (corrida perde).
- **CA04.8 `/api/eu`.** Dono e usuário recebem o corpo do Python (login, permissões efetivas no perfil, catálogo, o que
  mais houver); usuário com `trocar_senha=1` alcança `/api/eu` e `/api/auth/senha` e recebe 403 `trocar_senha` no resto.
- **CA04.9 Usuários.** CRUD com os status e corpos do Python: criação com senha provisória e `trocar_senha=1`, login
  duplicado 409, permissões fora do catálogo do perfil ou com nível inválido 422, edição, desativação e redefinição de
  senha incrementam `versao_sessao`, exclusão; usuário (não dono) recebe 403 em todas.
- **CA04.10 Auditoria.** `GET /api/auditoria` com os filtros, a paginação e o formato do Python; só o dono.
- **CA04.11 Catálogo.** O catálogo do Java é igual ao do Python (funções, rótulos por perfil, níveis, perfis, rotas),
  conferido por teste contra um JSON extraído do `permissoes.py`; a subida falha se uma rota `/api/**` do Java não está
  no catálogo nem em `SEM_SESSAO`; `SO_MASTER_NO_ATENDIMENTO` respeitado.
- **CA04.12 Configuração** (D3). Sem `ADMIN_PASSWORD` a aplicação não sobe e a mensagem não leva valor algum.
- **CA04.13 UTF-8 inválido** (D7). Corpo JSON com bytes inválidos dá 400 `{"detail": "There was an error parsing the
  body"}` antes do token, nas rotas com corpo.
- **CA04.14 Auditoria das escritas** nas rotas novas: o que o Python grava (e não grava) para login, renovar, senha e
  usuários, com o status real.
- **CA04.15 Contrato.** Parâmetros, corpos e status das rotas novas iguais a `docs/contrato/openapi-python-*.json`.

## Testes exigidos

- Integração por MockMvc (`TesteBase`), SQLite temporário, `Clock` fixo e relógio monotônico de teste, para CA04.1 a
  CA04.14; CA04.4 com concorrência real (`CountDownLatch`, `@RepeatedTest`).
- Unitários do scrypt (hashes do Python fixados), do bloqueio e da normalização do login.
- CA04.11 lendo um JSON do catálogo gerado do `permissoes.py` (script no scratchpad, valor fixado em
  `src/test/resources`), CA04.15 lendo o OpenAPI.
- Portados de `C:\Git\Assistente\tests\painel\test_spec13_usuarios.py` (66), `test_spec13_permissoes.py` (27),
  `test_spec41_renovar.py` (31), login e bloqueio de `test_painel_api.py` (~27), `test_volta6.py` (~5), `test_api.py`
  (~3), os que cabem no recorte (a medição conta).
- Dado sintético: logins `ana.teste`, senhas `senha-sintetica-1`, `ADMIN_PASSWORD` de teste.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde.
- Paridade Python × Java com SQLite sintético nos dois perfis: login do dono e de usuário (hash criado por um lado e
  usado no outro), bloqueio, renovar, troca de senha, `/api/eu`, CRUD de usuários e auditoria; `TOTAL DIFERENÇAS: 0`,
  normalizando só `iat`/`exp`/token e horários.
- `docs/poc-medicao.md` com a seção da fatia 04 e o fator observado contra o ~0,6× projetado.
