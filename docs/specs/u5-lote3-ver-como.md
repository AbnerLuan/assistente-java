# U5, lote 3 — "Ver como": F5, um acesso por visita e a faixa

> Pedido do dono, 30/11/2026 (`docs/pedidos/2026-11-30-rodada-5/spec-u-ajustes-uiux-rodada-5.md`, itens U6, U7 e U8). A spec geral é `docs/specs/u5-ajustes-uiux-rodada-5.md` (outra branch);
> este arquivo é só o Lote 3. Branch `spec-u5-lote3-ver-como`, um PR.

## Objetivo
Três defeitos do "Ver como" da equipe: (U6) recarregar a aba derruba o acesso, (U7) cada aba da ficha abre um acesso novo e a lista de acessos vira 20 linhas iguais, (U8) a faixa tem o
formulário do motivo empurrando a página, o menu do nome oferece "Sair" (que não encerra o acesso) e Minha conta mostra o "Administrador" em vez do responsável da conta.

## Causas (confirmadas no código)
- **U6.** O token do acesso só existia na memória; a `sessionStorage` guardava só a marca `assistente.aba_de_acesso`. No F5 o `AuthService` nascia com `acessoEncerrado = true` (marca sem
  token), e o `authInterceptor` recusava todo pedido: "Acesso encerrado. Feche esta aba", no tema claro padrão (o tema do cliente vem da API, que não era chamada).
- **U7.** Cada aba da ficha (`qualidade-da-ia`, `conversas`, `indicadores`, `envio-em-massa`, `tecnico`) era uma rota irmã com `providers: [AcessoNaFicha]` no componente da aba: abrir a aba
  fazia um `POST /api/equipe/clientes/:id/acesso` e sair dela fazia o `DELETE` sem esperar a resposta. Cinco cliques, cinco acessos. A lista da ficha (`FichasDosClientes.acessos`) devolvia
  uma linha por acesso e mostrava "aberto" para tudo o que não tinha `encerrado_em`, inclusive o que já tinha passado da validade.
- **U8.** (1) o formulário do motivo era um `div` dentro da faixa, sem `otz-campo__controle` no `textarea`; (2) `auth.sair()` chamava `limpar()`, que em modo acesso só zera a memória: o
  acesso ficava aberto no servidor até vencer e a auditoria não tinha a linha de encerramento (falha de auditoria, não só de tela); (3) a tela lia `/api/eu`, que no "ver como" é o
  membro da equipe.

## Decisões
- **D1 (U6, dono/sessão).** O acesso fica guardado **só na `sessionStorage` da aba** (`assistente.acesso` = `{token, cliente_id, modo, expira_em, tema}`), nunca na `localStorage` (que é
  compartilhada com as outras abas) e nunca na URL (a página `/acesso` já apaga o fragmento). O servidor continua conferindo validade e expiração a cada pedido (`AcessosDaEquipe.vigente`): nada mudou nele.
- **D2 (U6).** Acesso encerrado (botão Encerrar, 401 ou expiração) **apaga o token** e deixa na chave só `{encerrado, cliente_id, tema}` (nada secreto): é o que a aba recarregada usa para
  mostrar "Acesso encerrado" no tema do cliente e o "Voltar à ficha do cliente". O botão apaga a chave e leva a aba a `/equipe/clientes/:id` com `location.assign` (recarrega o painel da equipe, que
  usa a sessão da `localStorage`).
- **D3 (U6, "outra aba não herda").** A `sessionStorage` é copiada por "Duplicar aba". Cada aba que guarda um acesso segura uma trava do navegador (Web Locks, nome `acesso-<id do acesso>`, o
  `acs` do JWT) enquanto o acesso vale; a aba que não consegue a trava (duas tentativas, 300 ms de intervalo, porque o F5 solta a trava velha um instante depois) descarta o que herdou e mostra
  "Acesso encerrado" **sem** fechar o acesso no servidor (é da aba original). Sem Web Locks no navegador vale só a `sessionStorage`. Não se usou BroadcastChannel: a trava morre junto com a página, sem protocolo de "estou viva".
- **D4 (U6).** O cliente do acesso vai no fragmento do "Ver como" (`#acesso=<token>&cliente=<id>`, o id não é segredo) e a faixa o confirma com `GET /api/equipe/acesso-atual`. O tema do cliente é
  guardado a cada troca de tema e aplicado antes de qualquer pedido na aba recarregada.
- **D5 (U7).** Um acesso de leitura **por visita à ficha**. O pai das rotas da ficha (`FichaDoClienteRaiz`, rota sem caminho próprio, filhas com o caminho completo de sempre) provê o
  `AcessoNaFicha` **no componente, não na rota** (o injetor de uma rota não é destruído ao sair dela). A primeira aba que precisa abre o acesso; as outras o reaproveitam enquanto vale (abertura em
  voo conta); acesso vencido ou outro cliente abre outro. Sair da ficha destrói o pai e encerra o acesso; fechar ou recarregar a página (`pagehide`) encerra por `fetch` com `keepalive` e o `Authorization` (o `sendBeacon` não leva cabeçalho).
- **D6 (U7, decisão da sessão principal, pela segurança; substitui a versão anterior).** O `editar` pedido numa aba da ficha **vale só nessa aba**: ao trocar de aba com um acesso em `editar`,
  ele se encerra e abre-se um de leitura (fica registrado como outro acesso). Na aba separada do "Ver como" (faixa) o `editar` continua valendo até expirar ou encerrar.
- **D6b (U7).** Só a resposta do pedido de abertura **atual** vale (cada abertura tem um número): a de um pedido velho é encerrada na hora; nenhum token é sobrescrito sem ser encerrado; o
  reaproveitamento confere o `expira_em` no momento (o `setTimeout` atrasa com o computador dormindo); a raiz da ficha observa o `:id` da rota e encerra o acesso do cliente anterior quando ele muda.
- **D3b (U6).** Recarregar × duplicar: `performance.getEntriesByType('navigation')[0].type === 'reload'` é a mesma aba, e a espera pela trava é de 10 s; nos outros casos, 3 s. Enquanto a
  aba não sabe se é a dona do acesso, o interceptor não deixa sair pedido nenhum com o token (a cópia nunca chega a usá-lo).
- **D4b (U6).** Só o tema que veio da identidade do cliente é guardado; o padrão de abertura e o de uma leitura que falhou (401 de acesso encerrado) nunca o sobrescrevem.
- **D7 (U7).** Lista de acessos da ficha agrupada no servidor (gaps-and-islands em SQL): mesma pessoa, mesmo modo **e mesmo motivo** (acessos `editar` com motivos diferentes não se juntam: o
  motivo é o que a equipe procura), cada abertura a até 15 minutos da anterior. Cada linha: `membro, modo, motivo, aberto_em` (primeira abertura), `fim` (último encerramento ou vencimento; nulo
  enquanto algum acesso do grupo vale), `aberturas` e `situacao` (`aberto` se algum ainda vale agora; `vencido` se nenhum vale e algum passou da validade sem ser encerrado; senão `encerrado`). O
  agrupamento lê as últimas 1.000 aberturas e mostra as últimas 20 linhas. `encerrado_em` continua na resposta (só preenchido quando `situacao = encerrado`). **Auditoria do cliente não muda**: uma linha por abertura e por encerramento. Sem migração.
- **D8 (U8, dono).** Editar dados cadastrais pelo "Ver como" **continua bloqueado** (spec D, CAD2.8; o servidor responde 403 `somente_leitura`). No lugar do botão "Editar" aparece "A equipe edita estes dados pela ficha do cliente."
- **D9 (U8).** `auth.sair()` em modo acesso manda `DELETE /api/equipe/acesso-atual` antes de limpar e só então mostra "Acesso encerrado" (se o pedido falhar, encerra assim mesmo: o acesso vence
  sozinho). O "Sair" some do menu do nome e do "Mais" no "Ver como"; o menu do nome só aparece lá se tiver "Minha conta".
- **D10 (U8).** O nome no topo e "Seus dados" em Minha conta, no "Ver como", vêm de `responsavel_nome` e `responsavel_email` de `GET /api/conta/dados-cadastrais` (o responsável da conta, que é o que o
  cliente vê); sem responsável cadastrado: "Responsável ainda não informado".

## Escopo
1. U6: `core/auth.service.ts` (sessionStorage, trava por aba, `sair`), `acesso/acesso.page.ts`, `equipe/ver-como.service.ts` (fragmento com o cliente), `cliente/shell-do-cliente.ts` (tela de encerrado, tema), `cliente/faixa-ver-como`.
2. U7: `equipe/ficha-do-cliente-raiz.ts` (novo), `app.routes.ts`, `equipe/qualidade-da-ia/acesso-na-ficha.ts`, as cinco abas (sem `providers: [AcessoNaFicha]`), `equipe/linha-do-acesso.ts` (novo), `equipe/ficha-cliente.page.ts`, `core/api.ts`; servidor `FichasDosClientes.acessos`, `FichaDoCliente`.
3. U8: `cliente/faixa-ver-como` (janela `<dialog>`), `cliente/shell-do-cliente.ts`, `cliente/conta.page.ts`, os três blocos dos dados cadastrais.
4. Contrato: `docs/contrato/openapi-atendimento.json` (descrição de `GET /api/equipe/suporte/clientes/{id}`; o corpo segue `{}`, sem rota nova).
5. Emendas às specs anteriores (abaixo), entrada em Atualizações e decisões em `docs/pendencias.md`.

## Fora do escopo
- Mudar a validação do servidor (validade e expiração a cada pedido), o prazo de 60 minutos do acesso ou a renovação do acesso (não existe).
- Migração e índice novo (a consulta por `cliente_id, aberto_em` já tem o índice `acesso_do_cliente` da V11).
- Editar dados cadastrais pelo "Ver como" (D8). Os demais itens U1 a U5 e U9 a U27 da spec geral.
- Fechar a aba do "Ver como" depois de "Voltar à ficha" (a aba é a mesma; ela vira a ficha).

## Arquivos e interfaces
- `GET /api/equipe/suporte/clientes/{id}` → `acessos[]`: `{membro, modo, motivo, aberto_em, fim, aberturas, situacao, encerrado_em}` (descrição no `openapi-atendimento.json`).
- `sessionStorage['assistente.acesso']`: `{token, cliente_id, modo, expira_em, tema}` ou, encerrado, `{encerrado: true, cliente_id, tema}`.
- Fragmento do "Ver como": `#acesso=<token>[&ir=<destino>]&cliente=<id>`.
- `AuthService`: `entrarComAcesso(token, contexto?)`, `registrarAcessoLido`, `guardarTemaDoAcesso`, `esquecerAcesso`, `clienteDoAcesso`, `temaDoAcesso`; `sair()` encerra no servidor em modo acesso.

## Critérios de aceite
**U6**
- **CAU5.6.1** O token do acesso fica só na memória e na `sessionStorage` da aba; nunca na `localStorage` nem na URL.
- **CAU5.6.2** Dado o "Ver como" aberto (leitura ou edição), quando a aba é recarregada com o acesso ainda válido, então segue no acesso com o mesmo modo e a mesma hora de encerramento.
- **CAU5.6.3** Depois de Encerrar, 401 ou expiração, a chave não tem mais token e recarregar mostra "Acesso encerrado", sem pedir nada ao servidor.
- **CAU5.6.4** Uma aba duplicada ("Duplicar aba") não herda o acesso: a que não consegue a trava descarta a cópia e mostra encerrado, sem encerrar o acesso da original.
- **CAU5.6.5** Chave ilegível na `sessionStorage` é apagada (a aba segue como painel comum); `limpar()` em modo acesso apaga a chave e não toca a sessão da equipe.
- **CAU5.6.6** O servidor continua conferindo validade e expiração a cada pedido (sem mudança; testes existentes).
- **CAU5.6.7** A tela de acesso encerrado usa o tema guardado do cliente e tem o botão "Voltar à ficha do cliente", que apaga a chave e leva a `/equipe/clientes/:id` (sem o id guardado, à lista de clientes).

**U7**
- **CAU5.7.1** Percorrer as abas da ficha abre um acesso só (um `POST`, o mesmo token em todas; abertura em voo não duplica); as rotas da ficha são filhas de um pai que provê o acesso no componente.
- **CAU5.7.2** Trocar de aba não encerra nada; sair da ficha manda um `DELETE` com o token do acesso (nunca o da equipe); `pagehide` encerra por `fetch` com `keepalive` e `Authorization`, uma vez só; abertura em voo que chega depois da saída é encerrada.
- **CAU5.7.3** "Passar a editar" vale só na aba em que foi pedido: ao trocar de aba o `editar` se encerra (DELETE com o token dele) e abre-se um acesso de leitura novo.
- **CAU5.7.11** Resposta de pedido velho é encerrada sem tocar o atual; trocar de `/equipe/clientes/:id` de um cliente para outro encerra o acesso do anterior e, se a rota é uma aba que usa o acesso, REABRE o de leitura do novo (a aba é reaproveitada e não roda o `ngOnInit`); o `editar` que chega de um pedido em voo, depois de trocar de aba ou de cliente, é encerrado e não guardado (e com ele em voo o `ver` não é reaproveitado); acesso vencido (relógio) não é reaproveitado.
- **CAU5.6.8** O tema guardado só muda com o que veio da identidade; a leitura que falha mantém o tema do cliente. **CAU5.6.9** Recarregar espera a trava por 10 s sem se derrubar, a cópia nunca faz pedido com o token.
- **CAU5.7.4** Acesso vencido: a aba seguinte abre outro; outro cliente na mesma visita encerra o anterior e abre o novo.
- **CAU5.7.5** Cinco aberturas seguidas (até 15 min entre elas) da mesma pessoa e modo viram uma linha com `aberturas = 5`, `aberto_em` da primeira e `fim` do último encerramento.
- **CAU5.7.6** Intervalo maior que 15 min, outra pessoa, outro modo ou outro motivo separam as linhas.
- **CAU5.7.7** `situacao` é `aberto`, `vencido` ou `encerrado` pelo relógio injetado; só o aberto fica sem `fim`; vencido deixa de aparecer como aberto.
- **CAU5.7.8** Grupo com um acesso ainda valendo é `aberto`; o acesso de outro cliente não entra na conta.
- **CAU5.7.9** A ficha mostra "30/11, 07:29 a 07:42 · Administrador · só ver · 12 aberturas" (com "aberto" ou "venceu sem encerrar" quando for o caso).
- **CAU5.7.10** A auditoria do cliente continua registrando a abertura e o encerramento de cada acesso (sem mudança; testes existentes) e o contrato descreve o novo formato.

**U8**
- **CAU5.8.1** "Passar a editar" abre uma janela sobreposta (`<dialog>` modal), com o campo do motivo visível (`otz-campo__controle`), foco nele, Esc cancela e a página não é empurrada.
- **CAU5.8.2** No "Ver como" o menu do nome e o "Mais" do celular não têm "Sair"; fora dele, continuam.
- **CAU5.8.3** O topo e "Seus dados" da Minha conta mostram o responsável dos dados cadastrais, não o "Administrador" do `/api/eu`.
- **CAU5.8.4** Os três blocos dos dados cadastrais não têm "Editar" no "Ver como" e dizem "A equipe edita estes dados pela ficha do cliente."
- **CAU5.8.5** `auth.sair()` em modo acesso manda `DELETE /api/equipe/acesso-atual` (com o Bearer do acesso) antes de limpar, e a aba mostra "Acesso encerrado" sem ir ao login; se o pedido falha, encerra do mesmo jeito.
- **CAU5.8.6** O encerramento por esse caminho deixa a linha de encerramento na auditoria do cliente (a rota `DELETE /api/equipe/acesso-atual` já a grava; testes existentes).
- Os três lotes valem para os temas claro, escuro e verde e para 390 px (capturas no PR).

## Testes exigidos
- **CAU5.6.1** → `faixa-ver-como.spec.ts` ("CAS.12 e CAU5.6.1"): chave com o token e o cliente do fragmento, nada na `localStorage`, nada na URL, depois de trocar o token também.
- **CAU5.6.2 a CAU5.6.5** → `faixa-ver-como.spec.ts` ("CAU5.6.2 a 5.6.6 F5"): recarga válida, vencida, depois de Encerrar, duplicada (trava falsa ocupada, relógio falso), trava livre, chave ilegível e `limpar`.
- **CAU5.6.6** → `AcessosDaEquipeTest` e `AcessoAtualTest` (sem mudança).
- **CAU5.6.7** → `cliente/spec-u5-lote3-ver-como.spec.ts` (tema guardado, botão, destino com e sem cliente, nada pedido ao servidor).
- **CAU5.7.1 a CAU5.7.4, CAU5.7.11** → `equipe/spec-u5-um-acesso-por-visita.spec.ts` (rotas de teste com o pai de verdade; mais a conferência da árvore de `app.routes.ts` e de que as abas não provêem o acesso).
- **CAU5.7.5 a CAU5.7.8** → `suporte/AcessosAgrupadosNaFichaTest` (PostgreSQL, relógio injetado, dois clientes). `FichaDoClienteTest` e `CadastrosEFichaK1Test` seguem verdes.
- **CAU5.7.9** → `equipe/spec-suporte-ficha.spec.ts`.
- **CAU5.7.10** → `VerComoEAuditoriaQaTest`, `ContratoDasRotas*Test` e o golden.
- **CAU5.8.1 e CAU5.8.5** → `faixa-ver-como.spec.ts` ("CAS.13 e CAU5.8.1", "CAU5.8.5"); **CAU5.8.2 a CAU5.8.4** → `cliente/spec-u5-lote3-ver-como.spec.ts`; **CAU5.8.6** → `AcessoAtualTest`.
- Specs antigos atualizados: `spec-s3-ver-como`, `spec-k1-cadastros-e-ficha` (fragmento com o cliente), `spec-o2`, `spec-o4`, `spec-o5`, `spec-o6` (o acesso vem do pai da ficha).

## Verificação ponta a ponta
- Java: `./mvnw.cmd -q -B test -Dtest='br.com.confirmia.assistente.suporte.*Test,...golden...,...contrato...' -Dsurefire.failIfNoSpecifiedTests=false`; Angular: `npx ng test --watch=false --include "src/app/equipe/**/*.spec.ts" --include "src/app/cliente/**/*.spec.ts" ...`.
- Smoke com mock e capturas (claro e escuro; 1366×768 e 390×844): faixa com a janela do motivo, F5 dentro do "Ver como", tela de encerrado com o botão, Minha conta no "Ver como", lista de acessos agrupada.
- Depois do deploy: abrir a ficha de uma conta de teste, passar pelas abas e sair: em "Acessos da equipe" uma linha, zero "aberto". Abrir o "Ver como", passar a editar e recarregar: a faixa de edição continua com a mesma hora.

## Emendas às specs anteriores
- `docs/specs/s-suporte.md` (S3 e CAS.12): o token do acesso passa a ficar também na `sessionStorage` da aba (nunca na `localStorage`); o "nada gravado em `sessionStorage`" valia até esta entrega.
- `docs/specs/o-operacao-por-cliente.md` (O2): o acesso da ficha é por visita, não por aba (D5, D6).
- Comentários do `AuthService` e do `AcessoPage` ajustados.
