# T — Temas do painel do cliente (três paletas prontas, escolhidas pelo cliente)

## Objetivo
O painel do cliente (perfil ATENDIMENTO, produto Deu Retorno) passa a ter três paletas prontas, escolhidas pelo
responsável pela conta e valendo para todos os usuários do cliente: `deu-retorno` (padrão, clara, com a marca),
`deu-retorno-escuro` (a mesma marca no escuro) e `otimiza` (a paleta de hoje do painel, o design system otz verde).
Paleta livre não existe. Pronto quando: (1) a escolha é gravada por cliente e todos os usuários dele a veem; (2) o painel
aplica o tema ao carregar a identidade do cliente; (3) cada paleta passa no teste de contraste WCAG (≥ 4,5:1) nos pares
de texto principais; (4) o PESSOAL e as telas de login e cadastro seguem como estão.

Base: `spec-y-cadastro-marca` (tem tudo até a V29: a identidade do cliente da P3 na V23, os tokens `--dr-*` da Y).

## Decisões
- **D1** (dono, 2026-11-28) Spec primeiro, em commit separado do código.
- **D2** (dono) Persistência por cliente: migração **V30** (`V30__tema_do_cliente.sql`) acrescenta a coluna
  `tema text NOT NULL DEFAULT 'deu-retorno'` com `CHECK (tema IN ('deu-retorno','deu-retorno-escuro','otimiza'))` à tabela
  `painel_do_cliente` (a da identidade: `nome_exibicao` e logo, V23; `tenant_id` e RLS são os dela). Só acrescenta, com
  padrão: a imagem anterior segue funcionando (elo `30) echo 29` no `atualizar-java.sh`, label do Dockerfile 30, as
  contagens dos testes de migração e da volta). Cliente que nunca gravou nada lê `deu-retorno`.
- **D3** (dono) Quem troca: só o responsável pela conta, a mesma regra do logo e do nome (os demais recebem `403
  "responsavel"`; cliente pendente, `403 "cliente_pendente"`; a equipe em "ver como" no modo ver, `403
  "somente_leitura"`). Todo usuário do cliente lê. A equipe no "ver como" vê o tema do cliente.
- **D4** (dono) A API estende a identidade do cliente (`GET` e `PUT /api/cliente/identidade`) com o campo `tema`; não há
  rota nova. Valor fora da lista (ou que não seja texto) responde `422`. Contrato e testes de contrato atualizados juntos.
- **D5** (dono) No front o tema vale só no ATENDIMENTO, no painel do cliente, depois do login. É aplicado pelo atributo
  `data-tema` no `<html>`. Os CSS ficam em `frontend/src/styles/temas/` (um por tema) e remapeiam só os tokens semânticos
  `--otz-color-*` (e os derivados de superfície, texto, borda, ação e menu); a cópia em `src/styles/otz/` não é tocada.
  `otimiza` não remapeia nada. Login e cadastro (spec Y) não mudam.
- **D6** (dono) Seletor "Cores do painel" na tela da identidade (`identidade-do-cliente.ts`): três opções (grupo de rádio
  acessível) com prévia de cada paleta (fundo, ação, texto) e botão de salvar; aplica na hora depois de salvar. Só o
  responsável edita; os demais veem o tema atual sem editar.
- **D7** (dono) Acessibilidade: teste automatizado calcula o contraste WCAG dos pares principais de cada tema e exige
  ≥ 4,5:1; foco visível em todos os temas.
- **D8** (dono) Lint: os arquivos de tema são arquivos de tokens (hex permitido) e ficam fora do `lint:css`; componentes
  usam só `var()`.
- **D9** (decisão da sessão) O `PUT` continua exigindo `nome_exibicao` (contrato da P3), **exceto** no corpo que traz
  `tema` e não traz `nome_exibicao` nem `logo_base64`: esse corpo muda só o tema e deixa nome e logo como estão. É o que
  permite à seção "Cores do painel" salvar sem reenviar o nome. `tema` é opcional nos demais corpos (ausente = mantém).
- **D10** (decisão da sessão) O tema `deu-retorno` entra no `<html>` assim que o casco do cliente abre, antes da
  identidade carregar, e volta a ser o valor se a leitura falhar. O painel da operação (equipe, modo `operacao`) e o
  PESSOAL não recebem `data-tema` (seguem otz); ao sair do casco do cliente o atributo é removido.
- **D11** (decisão da sessão) Paleta `deu-retorno`: a ação principal é coral `#ff5a36` com texto petróleo; o hover e o
  pressed do botão principal ficam **mais claros** (`#ff7050`, `#ff8266`), porque coral mais escuro com texto petróleo
  cai abaixo de 4,5:1. Paleta `deu-retorno-escuro`: o link usa tom claro do coral (`#ff7a5c` em superfície, `#ff8266`
  sobre o chão e sobre item selecionado) porque o coral puro dá 4,04:1 sobre `--dr-petroleo-800`; o coral puro segue na
  ação principal e na borda ativa.

## Escopo
- Migração V30 e a cadeia estrita do Flyway (elo, label, contagens, volta de 30 para 29).
- `tema` no `GET`/`PUT /api/cliente/identidade` (validação, 422, regra do responsável) e no contrato
  `docs/contrato/openapi-atendimento.json`.
- Três arquivos de tema, serviço de tema, aplicação no casco do cliente, seletor com prévia, teste de contraste.

## Fora do escopo
Paleta livre ou cor customizada; temas no PESSOAL; mudar login ou cadastro; tema escuro automático pelo sistema
operacional; `tema` dentro de `GET /api/cliente/painel` (o front lê a identidade).

## Arquivos e interfaces
- `src/main/resources/db/migration/V30__tema_do_cliente.sql`; `Dockerfile` (label 30); `deploy/vps/atualizar-java.sh`
  (`30) echo 29`); `deploy/tests/*` (banco na 31 sem volta); testes de migração e de volta (contagens).
- `cliente/IdentidadeDoCliente.java`, `IdentidadeDoClienteController.java`, `RepositorioDoPainel.java`: campo `tema`.
- Contrato: `Identidade` ganha `tema` (enum de três valores); o corpo do `PUT` ganha `tema` opcional.
- Front: `src/styles/temas/{deu-retorno,deu-retorno-escuro,otimiza}.css`, `styles.css` (imports),
  `app/cliente/tema.service.ts`, `identidade.service.ts`, `identidade-do-cliente.ts`, `cores-do-painel.css`, `shell-do-cliente.ts`.

## Critérios de aceite
- **CAT.1** Dado cliente sem escolha gravada, quando o usuário lê a identidade, então `tema` é `deu-retorno`.
- **CAT.2** Dado o responsável, quando grava `tema` válido (os três), então a resposta traz o tema e a leitura seguinte,
  por qualquer usuário do mesmo cliente, também.
- **CAT.3** Dado `tema` fora da lista, vazio, nulo, de outro tipo ou com maiúsculas, quando grava, então `422` e nada muda.
- **CAT.4** Dado usuário que não é o responsável, quando grava `tema`, então `403 "responsavel"` e nada muda; a leitura
  segue permitida.
- **CAT.5** Dado o corpo só com `tema`, quando grava, então nome e logo ficam como estavam; o corpo sem `tema` e sem
  `nome_exibicao` segue sendo `422`; gravar nome ou logo sem `tema` mantém o tema.
- **CAT.6** Dois clientes, quando um troca o tema, então o outro não muda (isolamento por cliente).
- **CAT.7** O banco recusa (`CHECK`) tema fora dos três valores e nulo; a V30 só acrescenta, a imagem anterior sobe sobre
  o banco na V30 e o cliente funciona, e o elo `30) echo 29` e o label 30 existem.
- **CAT.8** O contrato `openapi-atendimento.json` descreve `tema` na leitura e no corpo do `PUT`, e o teste de contrato
  das rotas segue verde.
- **CAT.9** Dado o casco do cliente aberto, quando a identidade carrega, então `<html data-tema>` recebe o tema do
  cliente; antes disso e se a leitura falhar, `deu-retorno`; ao sair do casco, o atributo some; no PESSOAL e no painel da
  operação nunca existe.
- **CAT.10** O seletor mostra os três temas (rádio acessível, prévia com fundo, ação e texto); o responsável escolhe,
  salva (`PUT` só com `tema`) e o painel muda na hora; quem não é responsável vê o tema atual sem poder editar.
- **CAT.11** Cada tema tem os pares texto/fundo principais com contraste WCAG ≥ 4,5:1 (texto em fundo, texto em
  superfície, texto sobre a ação, texto secundário, link em fundo e em superfície); o foco tem contorno visível nos três.
- **CAT.12** `otimiza` não remapeia token algum (o painel fica idêntico ao de hoje); os arquivos de tema só definem
  tokens `--otz-color-*` e derivados, nunca regras de componente.

## Testes exigidos
- CAT.1 a CAT.6 → integração `TemaDoClienteTest` (estende `BaseDoPainelDoCliente`, como `IdentidadeDoClienteTest`).
- CAT.7 → `MigracaoDaV30Test` e `VoltaDaV30ParaV29Test` (banco), testes de deploy (elo e label), contagens ajustadas.
- CAT.8 → `ContratoDoPlanoEIdentidadeTest` e `ContratoDasRotas*Test`.
- CAT.9, CAT.10 → `tema.service.spec.ts`, `spec-tema-casco.spec.ts`, `identidade-do-cliente-tema.spec.ts`.
- CAT.11, CAT.12 → `temas.contraste.spec.ts` (lê os CSS de tema, resolve `var()` e calcula o contraste).

## Verificação ponta a ponta
- Backend: `./mvnw.cmd -q -B test` em lotes (cliente, base/cliente, arquitetura, contrato, resto), um Maven por vez.
- Front: `npx ng test --watch=false`, `npx ng build`, `npm run lint:css`.
- Depois do deploy: com `assistente.painel-cliente.ativo`, entrar como responsável, trocar o tema em Minha conta, recarregar
  e conferir que o painel abre no tema escolhido; entrar com outro usuário do mesmo cliente e conferir o mesmo tema.

## Decisão do dono após os prints (2026-11-28, D12)

- Botão de perigo nos temas da marca: vermelho fechado (`--dr-erro` #b42318, hover `--dr-erro-texto` #8e1b12) com texto branco (`--otz-color-text-on-danger`).
- Botão desabilitado nos temas da marca: cinza neutro opaco (claro: `--dr-linha` com texto `--dr-cinza-petroleo`; escuro: #2a4a52 com texto #a3b4b6), em `styles/temas/botoes.css`.
- O otimiza fica como o otz. Testes: `temas.contraste.spec.ts` (bloco D12).
