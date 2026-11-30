# P1 — Desistir de um número, trocar o próprio nome e Indicadores no menu do cliente

Origem: pedido do dono, 30/11/2026, no dia da entrada da primeira clínica. Três ajustes pequenos no painel do cliente (spec P), numa entrega só (`spec-p1-desistir-numero-e-nome`).

## Objetivo
(1) O responsável do cliente consegue desfazer sozinho um número que ele começou a conectar e nunca terminou, porque esse número "pela metade" conta como ativo no limite de números (O7) e trava a vaga
dele. (2) Cada usuário do cliente troca o próprio nome em "Minha conta". (3) "Indicadores" ganha um item no menu do cliente, logo abaixo de Início.

## Decisões
- **D1 (dono/sessão, 30/11):** desistir só vale para número que **nunca conectou e não tem nenhuma conversa**, e **nunca** para o principal. Quem decide é o servidor; o botão da tela é só conforto.
  Desconectar, desligar e excluir com histórico continuam só da equipe (spec O, O3/O7, CAO3.2: `DELETE /api/numeros/{id}` segue 403 para o usuário do cliente).
- **D2 (decisão da sessão, "nunca conectou"):** o schema não guarda histórico de conexão (`numero.status` é o estado de agora e `telefone` só é gravado quando a Evolution informa o `wuid`). O servidor
  só aceita quando **todos** os sinais dizem "nunca conectou": `status <> 'conectado'`, `telefone` e `bot_lid` nulos, nenhuma conversa, e a Evolution (fonte da verdade) não informa a instância como
  pareada (`connectionStatus = open` ou `ownerJid` presente). Evolution fora do ar: recusa com 502 (na dúvida, não exclui). Instância que a Evolution não lista conta como nunca pareada. O pior
  caso do que sobra (um número que conectou, nunca recebeu mensagem, ficou sem telefone gravado e foi deslogado) é apagável sem perda de dado nenhum: é o mesmo vazio que a regra quer liberar.
  Sem migração.
- **D3:** quem pode é o **responsável** (a mesma regra de `PainelDoCliente.responsavel`); a equipe em sessão de acesso no modo **editar** vale como ele, no modo **ver** a escrita já é barrada antes do
  controller (`403 somente_leitura`). Cliente pendente: `403 cliente_pendente` (como a identidade).
- **D4:** a rota nova é do painel do cliente (`DELETE /api/cliente/numeros/{id}`, só ATENDIMENTO, só fora da instalação, rota livre no catálogo com o responsável conferido no código, como
  `PUT /api/cliente/identidade`). Reaproveita a exclusão (Evolution, memória, banco); a exclusão no banco é um `DELETE` condicional (não principal, não conectado, sem telefone nem LID) feito PRIMEIRO, sob o
  mesmo `pg_advisory_xact_lock` por cliente do `PortaoDoNumeroNovo` (O7) e na mesma transação da exclusão da instância na Evolution: o lock de linha vale até o commit (o `connection.update` espera e depois não acha a linha), a falha da Evolution desfaz tudo (502) e depois do commit a exclusão da instância se repete (idempotente) contra um Reconectar simultâneo. A auditoria é a de toda
  escrita (`painel_auditoria`: método, rota `/api/cliente/numeros/{id}`, alvo `{"id": n}`, status; as recusas também ficam).
- **D5:** erros em código (o painel mostra o texto): `403 responsavel`, `403 somente_leitura`, `404` (número que não é do cliente: o RLS esconde), `409 numero_principal`, `409 numero_ja_conectou`,
  `409 numero_com_conversas`.
- **D6 (nome):** `PUT /api/conta/nome` com `{"nome": "..."}`: aparado, de 1 a 100 caracteres (o mesmo limite do cadastro de usuário, `ModelosDeSessao.LIMITE_NOME`), sem controle nem surrogate solto. É só do
  usuário logado (nunca de outro, não há id na rota). Em "ver como" (acesso da equipe, qualquer modo) a rota recusa `403 somente_leitura`; sessão sem usuário de cliente (dono/equipe fora de acesso)
  recusa `403`. E-mail/login segue só leitura; nenhum campo novo.
- **D7 (menu):** `Indicadores` entra no menu lateral do cliente (bloco "Dia a dia", logo abaixo de Início) e no "Mais" do celular (a barra de baixo segue com 3 itens), com a mesma função da rota (`atendimento_indicadores`): o servidor já manda `inicio` no menu por essa função, então o
  item `indicadores` vai no `menu` do painel junto dele. Mudança de contrato: o valor novo `indicadores` em `menu` (o schema do painel não lista os valores; golden atualizado).
- Texto novo nunca usa "clínica" (a marca é de qualquer negócio).

## Escopo
1. P1.1 servidor: `DELETE /api/cliente/numeros/{id}` com as regras D1 a D5.
2. P1.1 painel: em Meu WhatsApp, o responsável vê "Desistir deste número" nos números que a tela vê como elegíveis (não principal, não conectado, sem telefone, sem conversas); pede confirmação; mostra a recusa
   do servidor em português; recarrega a lista. O texto da aba que diz que excluir é só da equipe passa a dizer a exceção.
3. P1.2 servidor e painel: `PUT /api/conta/nome` e o campo "Seu nome" com "Salvar" em Minha conta (some em "ver como").
4. P1.3 painel: item "Indicadores" no menu lateral (bloco "Dia a dia") e no "Mais" do celular, logo após Início; `menu` do painel devolve `indicadores` para quem tem `atendimento_indicadores`.

## Fora do escopo
- Desconectar, desligar e excluir com histórico pelo cliente; qualquer mudança em `DELETE /api/numeros/{id}`.
- Trocar e-mail/login, foto ou qualquer outro dado da conta; trocar o nome de outro usuário (continua pela tela de Equipe, do responsável).
- Guardar histórico de conexão no banco (migração): fica para a fundação, se um dia fizer falta.
- Mudar o limite de números ou a forma de contá-los (O7).

## Arquivos e interfaces
- Back: `numeros/DesistenciaDoNumero.java` (caso de uso) e `numeros/DesistenciaDoNumeroController.java` (a rota); `numeros/banco/RepositorioDeNumeros` (`excluirSeNuncaConectou`); `base/limites/PortaoDoNumeroNovo`
  (a seção sob o lock); `sessao/NomeDaContaController.java` (`PUT /api/conta/nome`); `RepositorioDeUsuarios` (atualizar nome, já existe); `CatalogoDePermissoes` (as duas rotas livres); `PainelDoCliente` (menu).
- Contrato: `docs/contrato/openapi-atendimento.json` (as duas rotas), golden do painel do cliente e `isolamento/rotas-entre-clientes.json`.
- Front: `cliente/shell-do-cliente.ts` (item), `numeros/numero/aba-conexao.ts` + `numeros/acoes-numero.ts` + `numeros/numeros.service.ts` (desistir), `cliente/conta.page.ts` + `conta/conta.service.ts` (nome).
- Sem migração.

## Critérios de aceite
- **CAP1.1** O responsável apaga um número do cliente que nunca conectou e não tem conversa (200 `{"ok": true}`): a linha some, a vaga do limite volta (o cliente cria outro) e a instância sai da Evolution.
- **CAP1.2** O servidor recusa com o código certo: principal (409 `numero_principal`), com sinal de já ter conectado (status conectado, telefone, LID ou Evolution pareada: 409 `numero_ja_conectou`), com conversa
  (409 `numero_com_conversas`), usuário que não é o responsável (403 `responsavel`), acesso da equipe em modo ver (403 `somente_leitura`). Em nenhuma recusa o número muda.
- **CAP1.3** Número de outro cliente: 404 e nada muda no dele (isolamento); `DELETE /api/numeros/{id}` continua 403 para o usuário do cliente.
- **CAP1.4** Cada tentativa (feita ou recusada) fica em `painel_auditoria` do cliente, com a rota e o id do número.
- **CAP1.5** Em Meu WhatsApp, o responsável vê "Desistir deste número" só no número elegível, confirma, e o número sai da lista; quem não é responsável ou está em "ver como" não vê o botão; o servidor recusa mesmo assim.
- **CAP2.1** O usuário logado troca o próprio nome (aparado, 1 a 100 caracteres): `/api/eu` devolve o nome novo; vazio ou só espaços e mais de 100 caracteres dão 422; o login não muda.
- **CAP2.2** Em "ver como" (qualquer modo) a rota dá 403 `somente_leitura` e nada muda; um usuário nunca altera o nome de outro (isolamento entre dois usuários e dois clientes).
- **CAP2.3** Minha conta mostra "Seu nome" com Salvar (some em "ver como"); o e-mail continua só texto.
- **CAP3.1** O menu do cliente tem "Indicadores" logo abaixo de Início (lateral e "Mais"), levando a `/cliente/indicadores`, só para quem tem `atendimento_indicadores`; quem não tem a função não vê o item.

## Testes exigidos
- CAP1.1 a CAP1.4 → `cliente/DesistenciaDoNumeroTest` (PostgreSQL, dois clientes, Evolution simulada, responsável e não responsável, sessão de acesso em ver e editar, auditoria, limite devolvido).
- CAP2.1 e CAP2.2 → `cliente/NomeDaContaTest` (PostgreSQL, dois clientes, ver como).
- CAP3.1 (servidor) → o menu do painel (`PainelDoCliente.menu`) com `indicadores`, coberto pelos testes do painel (`ContratoDoPainelQaTest` e os de menu) e pelo spec do Angular.
- Contrato → `ContratoDasRotasAtendimentoTest`, `ContratoDoPainelQaTest`, golden e `rotas-entre-clientes.json` verdes.
- CAP1.5, CAP2.3, CAP3.1 (painel) → `spec-p1-desistir-numero.spec.ts`, `spec-p1-nome-da-conta.spec.ts` e `spec-p1-menu-indicadores.spec.ts` (Angular), mais os specs de menu e de Meu WhatsApp seguem verdes.

## Verificação ponta a ponta
- Maven nos testes acima; no front `npx ng test --watch=false --include=<specs>`.
- Depois do deploy: entrar como responsável de um cliente de teste, começar "Conectar outro número", fechar o QR, ver "Desistir deste número", confirmar e conferir que "Conectar outro número" volta; trocar o nome em
  Minha conta e ver o menu com Indicadores.
