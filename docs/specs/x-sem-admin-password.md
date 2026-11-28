# X — Sem ADMIN_PASSWORD

## Objetivo
Tirar a `ADMIN_PASSWORD` do sistema: desde a F4a o dono é o membro `dono` da camada da equipe, com hash scrypt no banco, e entra com usuário e senha. O código ainda carregava o formulário só com a senha e o apelido `admin` do token; saem agora.

## Decisões
- Decisão do dono (2026-11-28): não esperar os 7 dias da pendência D6/D8 da spec F4; a variável sai do código nesta fatia e do `.env` depois do deploy (passo da sessão principal).
- O login sem `usuario` (ausente, nulo ou em branco) dá `401 "Usuário ou senha errados"`, com o mesmo scrypt (hash falso) e contando no bloqueio por IP, como uma senha errada (reaproveita `conferirLogin` sem cliente).
- O token com `sub` `admin` dá 401 em toda rota, no `ServicoDeToken` e no `FiltroDoCliente`. O dono continua sendo o dono pela regra da F4a: sessão de membro (`e:<id>`) com `Sessao.dono()`; a troca de senha do dono já usa o caminho do membro (`e:<id>`), sem 409.
- A `SementeDoDono` não cria mais o dono (a criação dependia da variável): só confere e loga `ERROR` sem dono ou com dono inativo; a subida nunca falha por isso. Criar o dono de uma instalação nova fica para uma spec própria (pendência).
- O passe entre painéis continua com `sub` `admin`: é outro token (assinado com `PAINEL_MASTER_SECRET`), não uma sessão.
- `MascaraDoRegistro` mantém `ADMIN_PASSWORD` na lista de nomes mascarados (um teste congela a lista).
- A recusa do `atualizar-java.sh` de voltar abaixo da V10 sem a variável continua; o rollback para antes da V10 fica impossível depois de a variável sair do `.env` (aceito pelo dono).
- Política de privacidade v1 (ninguém aceitou): hospedagem em São Paulo, Brasil; guarda de 6 meses dos registros de acesso (spec J) e retenção de 180 dias das conversas (`RETENCAO_MENSAGENS_DIAS=180` em produção) viram texto definitivo. O nome do provedor e as cláusulas da ANPD (e-mail à Anthropic enviado em 2026-11-28) seguem [A CONFIRMAR].

## Escopo
- `Segredos.adminPassword` e todo uso dela saem; `SessaoController` sem o login só com a senha; `ServicoDeToken` e `FiltroDoCliente` sem o apelido `admin`.
- Painel (`frontend/`): some o botão "Entrar como administrador"; o usuário é obrigatório; o texto do 401 é o de usuário ou senha.
- Testes ajustados ao novo comportamento; mensagens e README do deploy revisados; política `termos/privacidade/1.md`; `docs/pendencias.md`.

## Fora do escopo
- Migração (nenhuma); mudar o contrato de outras rotas; criar o dono de instalação nova; a tela de troca de senha do dono no painel; tirar a variável do `.env` da VPS.

## Arquivos e interfaces
- `base/config/Segredos`, `base/equipe/SementeDoDono`, `base/seguranca/ServicoDeToken`, `base/cliente/FiltroDoCliente`, `sessao/SessaoController`.
- `frontend/src/app/login/login.page.ts`, `shared/ajuda/textos.ts`. `docs/contrato/openapi-*.json` não muda (o corpo `LoginIn` tem a mesma forma).
- `deploy/vps/comum.sh` (mensagem), `deploy/vps/README.md`, `deploy/tests/test_flyway_no_rollback.py`.

## Critérios de aceite
- **CAX.1** Dado o dono no banco, quando o login chega sem `usuario` (ausente, nulo ou em branco) com a senha certa, então 401 igual ao da senha errada e a falha conta no bloqueio.
- **CAX.2** Dado um token com `sub` `admin` assinado e vigente, quando chama qualquer rota ou o renovar, então 401; o token `e:<id>` do dono segue valendo e troca a senha como qualquer membro.
- **CAX.3** Dado que `ADMIN_PASSWORD` não existe (ou sobrou no ambiente), quando a aplicação sobe, então sobe; a variável não é lida nem cria dono; sem dono só loga `ERROR`.
- **CAX.4** Dado o painel, quando o login abre, então não há botão de administrador e sem usuário o formulário não envia.
- **CAX.5** `MascaraDoRegistro` ainda mascara `ADMIN_PASSWORD`; o `atualizar-java.sh` ainda recusa voltar abaixo da V10 sem a variável.
- **CAX.6** A política v1 não traz mais os marcadores de hospedagem (país), guarda de acessos e retenção das conversas.

## Testes exigidos
- CAX.1 `LoginDoDonoTest` (401, igual à senha errada, conta no bloqueio); CAX.2 `TokenTest`, `RenovarSessaoTest`, `TokensHostisDaEquipeQaTest`, `SessaoDaEquipeTest`; CAX.3 `SubidaComODonoTest`, `ConfiguracaoDaSubidaTest`, `SementeDoDonoTest`; CAX.4 `spec37-login.spec.ts`; CAX.5 `MascaraDoRegistroTest`, `deploy/tests/test_flyway_no_rollback.py`.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test` em lotes por classe; `python scripts/suite.py` na sessão principal; depois do deploy: login do dono com usuário e senha, login só com a senha dá 401, aplicação sobe sem a variável no `.env`.
