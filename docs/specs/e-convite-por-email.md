# E — Convite da Equipe por e-mail

Base: `main` (até a V30). Branch `spec-e-convite-por-email`. Migração reservada: **V31** (a frente `spec-b-plano-na-aprovacao` usa a V32).

## Objetivo

O convite da Equipe do painel do cliente deixa de criar o usuário com senha provisória mostrada na tela e passa a ser por e-mail: a
pessoa recebe um link de uso único para escolher a própria senha e entrar. Pedido do dono em 29/11/2026 (era o desvio "Convite da
Equipe sem e-mail" da Spec W, registrado na W3).

## Decisões

- **D1 (dono, 29/11)** O convite manda um e-mail (o mesmo carteiro da verificação e do "esqueci a senha": `EnvioDeEmail`, classe
  `CADASTRO`) com um link `/admin/conta/convite#t=<token>`. O token é o do mecanismo de sempre: 32 bytes aleatórios, só o SHA-256 no
  banco (`equipe.codigo`, tipo `convite`, que já existe desde a V17), uso único, **72 h**, no fragmento do link (nunca em log, query,
  resposta ou banco em claro). Sem senha provisória na tela nem na resposta.
- **D2** A pessoa convidada nasce como `painel_usuario` ativo com a grade do perfil e uma senha aleatória que ninguém conhece (o hash
  fica; a senha é descartada); ela vale por "convite pendente" enquanto houver código `convite` não usado dela. Aceitar o convite grava
  a senha escolhida, tira a troca obrigatória, sobe a `versao_sessao` e abre a sessão (a mesma função `equipe.redefinir_senha` da V17).
  O aceite também grava a identidade de e-mail verificada (a pessoa provou o e-mail ao abrir o link), então o "esqueci a senha" passa a
  valer para ela.
- **D3** Por que a V31: o painel do cliente roda numa sessão de cliente, e `equipe.codigo` só abre na camada da equipe (a política da V17,
  que a imagem anterior confere "exatamente essa política" na subida, então **a política não pode mudar**). A V31 só acrescenta quatro
  funções `SECURITY DEFINER` do papel resolvedor (como as da V17): `equipe.emitir_convite`, `equipe.convites_pendentes`,
  `equipe.descartar_convites` e `equipe.descartar_convite`. Elas valem só para o cliente da conexão (`app_cliente_atual()`) e só para os
  códigos `convite`; sem cliente na conexão não fazem nada, e usuário de outro cliente não recebe convite. O aceite continua na
  `equipe.redefinir_senha` da V17 (camada da equipe). Compatível com a imagem anterior (só acrescenta funções e permissões ao
  resolvedor); elo `31) echo 30`.
- **D4** E-mail fora do ar (carteiro desligado, sem cota, provedor recusa): o convite **não é criado** (o usuário e o código são
  desfeitos) e a resposta é `503 email_indisponivel`; a tela diz para tentar de novo. Nunca aparece senha. Se nem desfazer der certo,
  `503 convite_pendente_sem_envio`: a pessoa fica pendente, para reenviar. O aceite apaga os outros convites da pessoa.
- **D5** Reenviar: gera um token novo; os anteriores saem na mesma transação que grava o novo, **antes** do envio (nunca dois links valendo; se o e-mail
  falha, a pessoa segue pendente e reenvia). Cancelar: apaga o usuário que nunca entrou (e os códigos dele), libera o e-mail para um novo convite e fica na
  auditoria de sempre (o filtro grava a escrita; nunca o corpo).
- **D6 (conta existente, revisto em 29/11 pelo coordenador)** Convidar um e-mail que **já é conta de outro cliente ou da equipe da operação**
  responde `409 email_ja_tem_conta` ("Esse e-mail já tem conta no Deu Retorno. Use outro e-mail."), sem criar nem enviar. A resposta igual ao
  sucesso não escondia nada (convidar duas vezes, a lista e o limite revelavam). Em troca, **toda tentativa de convite** (com sucesso, `409` ou
  falha) conta no limite de convites por responsável por hora (`assistente.conta.taxa.convites-por-responsavel-por-hora`, padrão 20; depois dele,
  `429`) e fica na auditoria de sempre. Só responsável autenticado alcança a rota. E-mail da própria equipe: `409 Já existe um usuário com esse login`.
  O `409 limite_de_usuarios` vale antes.
- **D7 (link inválido)** Link vencido, usado, desconhecido ou de convite cancelado/pessoa desativada: `410 link_vencido` na rota de
  aceite, e a tela mostra "Link vencido ou já usado" com "Peça um novo convite ao responsável". A tela não consulta o token antes do
  envio da senha (o token só viaja por `POST`; consultar exigiria outra rota com o token): o 410 aparece ao enviar.
- **D8** Convite pendente na lista: `GET /api/cliente/usuarios` ganha `convite_pendente` (bool) e `convite_expira_em` (data ou nulo).
  Pendente vencido continua pendente ("Convite vencido" na tela, com Reenviar e Cancelar). Por isso o expurgo diário deixa de apagar
  códigos `convite` não usados (os usados e os de outros tipos seguem apagados 7 dias depois). Quem tem convite pendente não recebe
  "Gerar senha nova" (`409 convite_pendente`); desativar a pessoa descarta o convite.
- **D9** Limite de taxa: cada convite e cada reenvio contam no limite de e-mails por endereço (`LimitesDeTaxa.emailPorEndereco`, o
  mesmo do "esqueci a senha"); estourou, `429`. O responsável não vira um disparador de e-mails para um terceiro.
- **D10** Quem convida e quem reenvia/cancela: função `cliente_equipe` em `editar` (a recepção não convida: 403), as regras de sempre
  (nunca conceder o que está acima do que se tem; limite; id de outro cliente é 404 pelo RLS).
- **D11** O aceite é uma rota pública (sem sessão) que só existe com a chave do painel do cliente ligada
  (`assistente.painel-cliente.ativo`); **não** depende de `assistente.conta.cadastro-aberto` (na produção ela fica fechada).

## Escopo

- Convidar por e-mail; lista com convite pendente; reenviar; cancelar; aceitar (definir a senha e entrar).
- Migração V31, elo/label/contagens da cadeia, contrato, catálogo de permissões, golden, isolamento entre clientes.
- Painel: tela Equipe (convite enviado, pendente, reenviar, cancelar) e a tela pública do link.
- Modelo de e-mail do convite da clínica.

## Fora do escopo

- Trocar o convite da ativação pela equipe da operação (D12 da spec C): segue como está.
- "Gerar senha nova" para quem já entrou: segue com senha provisória na tela (outra decisão, não é convite).
- Consulta prévia do token (uma tela que diga "vencido" antes de pedir a senha).
- Aceite de termos no convite (o cliente já os aceitou; a pessoa convidada não tem aceite próprio hoje).
- Mexer em planos/pagamento (frente B).

## Arquivos e interfaces

Servidor:

- `src/main/resources/db/migration/V31__convite_da_equipe.sql` (quatro funções do resolvedor); `Dockerfile` (label 31);
  `deploy/vps/atualizar-java.sh` (`31) echo 30` e o texto da tabela de compatibilidade).
- `base/equipe/provisionamento/ConvitesDeAcesso` (novo, público): `preparar`, `gravar`, `enviar`, `pendentes`, `descartar*`, `aceitar`.
- `base/equipe/provisionamento/RepositorioDeCadastro`: SQL dos convites; `apagarCodigosVelhos` poupa o `convite` não usado.
- `base/equipe/provisionamento/LinksDaConta.convite(token)`; `base/email/ModelosDeEmail.conviteDaClinica`.
- `cliente/EquipeDaClinica`, `EquipeDaClinicaController`, `RepositorioDaEquipeDaClinica` (convidar, lista, reenviar, cancelar).
- `conta/ConviteController` (`POST /api/conta/convite/aceitar`), `base/seguranca/CatalogoDePermissoes` (rotas novas).

Rotas (contrato `docs/contrato/openapi-atendimento.json`):

| Rota | Quem | Resposta |
| --- | --- | --- |
| `POST /api/cliente/usuarios` | `cliente_equipe` editar | `201 {"email","enviado":true}`; 409 login/limite; 429; 503 `email_indisponivel` |
| `GET /api/cliente/usuarios` | `cliente_equipe` ver | itens com `convite_pendente`, `convite_expira_em` |
| `POST /api/cliente/usuarios/{id}/convite` | `cliente_equipe` editar | `200 {"email","enviado":true}`; 404; 429; 503 |
| `DELETE /api/cliente/usuarios/{id}/convite` | `cliente_equipe` editar | `200 {"ok":true}`; 404 |
| `POST /api/conta/convite/aceitar` | pública | `200 {"token","expira_em"}` (a sessão); 410 `link_vencido`; 422 senha |

Painel: `cliente/equipe.page.ts`, `cliente/equipe.service.ts`, `conta/convite.page.ts` (rota `/admin/conta/convite`, na
`MolduraDeEntrada`), `conta/conta.service.ts`/`core/auth.service.ts` (aceite que abre a sessão), `app.routes.ts`.

## Critérios de aceite

- **CAE.1** Dado o responsável, quando convida (nome, e-mail, perfil), então nasce o usuário ativo com a grade do perfil, um código
  `convite` de 72 h (só o hash no banco), **um** e-mail sai para o endereço com o link `/admin/conta/convite#t=`, e a resposta é
  `201 {"email","enviado":true}` sem senha nem token.
- **CAE.2** Dado o link, quando a pessoa envia a senha (10 a 128 caracteres, diferente do login), então a senha vale, a troca
  obrigatória cai, a identidade de e-mail fica verificada e a resposta é a sessão (`token`, `expira_em`) com a função do perfil
  escolhido; o link não vale uma segunda vez (`410 link_vencido`).
- **CAE.3** Dado um link de mais de 72 h, ou desconhecido, ou de convite cancelado, ou de pessoa desativada, quando se aceita, então
  `410 link_vencido` e nada muda.
- **CAE.4** Dado um convite pendente, quando o responsável reenvia, então um e-mail novo sai com token novo, o anterior deixa de valer
  (`410`) e o novo vale; se o e-mail falha, a resposta é `503`, só resta um código e a pessoa segue pendente.
- **CAE.5** Dado um convite pendente, quando o responsável cancela, então o usuário e o código somem, o link não vale e o mesmo e-mail
  pode ser convidado de novo.
- **CAE.6** Dado o e-mail fora do ar (desligado, sem cota ou provedor recusando), quando convida, então `503 email_indisponivel`, nada
  fica criado (nem usuário nem código) e nenhuma senha aparece.
- **CAE.7** Dado um e-mail que já é conta de outro cliente ou da equipe, quando convida, então `409 email_ja_tem_conta`, nada é criado nem
  enviado e a tentativa fica na auditoria e conta no limite por responsável por hora (21ª: `429`); dado um e-mail da própria equipe, `409`.
- **CAE.8** A lista traz `convite_pendente` e `convite_expira_em`; quem já entrou vem sem convite; o convite vencido segue pendente; o
  expurgo não apaga código `convite` não usado.
- **CAE.9** Isolamento: um cliente não vê, reenvia, cancela nem aceita convite de outro (404 pelo RLS; token de outro cliente não
  derruba o isolamento: a V31 só abre os códigos `convite` do próprio cliente); a recepção não convida, não reenvia, não cancela (403).
- **CAE.10** Garantia 4: o token nunca aparece em log, resposta, auditoria nem banco em claro; a senha escolhida também não.
- **CAE.11** Contrato: `openapi-atendimento.json`, catálogo de permissões, golden e `rotas-entre-clientes.json` descrevem as rotas
  novas e o formato novo; a V31 só acrescenta (imagem anterior sobe sobre ela) e o elo `31) echo 30`, o label 31 e as contagens da
  cadeia existem.
- **CAE.12** Painel, Equipe: depois de convidar, "Convite enviado para <e-mail>" (sem senha); na linha de quem não entrou, "Convite
  pendente" (ou "Convite vencido") com "Reenviar convite" e "Cancelar convite"; erro de e-mail fora do ar diz para tentar de novo.
- **CAE.13** Painel, tela do link: formulário de senha (mesmas regras) que, ao enviar, entra no painel; link ausente, vencido ou usado
  mostra "Link vencido ou já usado" e "Peça um novo convite ao responsável".

## Testes exigidos

- CAE.1, CAE.2, CAE.3, CAE.4, CAE.5, CAE.6, CAE.7, CAE.8, CAE.9, CAE.10 → `ConviteDaEquipeTest` (integração do servidor, PostgreSQL de
  teste, carteiro falso, relógio fixo) e ajustes em `EquipeDaClinicaTest`/`ContratoDaEquipeDaClinicaTest` (formato novo da resposta e da lista).
- CAE.9 (banco) → `MigracaoDaV31Test` (as funções valem só para o cliente da conexão e a tabela segue fechada) e `ConviteDaEquipeTest` (cliente B não alcança).
- CAE.11 → `ContratoDasRotas*Test`, golden, `RotasEntreClientes*Test`, `CatalogoDoIsolamentoTest`, `MigracaoDaV31Test` e
  `VoltaDaV31ParaV30Test`, testes de deploy (elo e label), contagens da cadeia 31.
- CAE.12, CAE.13 → specs do painel (`cliente/spec-equipe.spec.ts`, `conta/spec-e-convite.spec.ts`).

## Verificação ponta a ponta

- `./mvnw.cmd -q -B test -Dtest='ConviteDaEquipeTest,EquipeDaClinica*Test,ContratoDaEquipeDaClinicaTest,ContratoDasRotas*Test,*Golden*,RotasEntreClientes*Test,MigracaoDaV31Test,VoltaDaV31ParaV30Test' -Dsurefire.failIfNoSpecifiedTests=false`
- `npx ng test --watch=false --include='src/app/cliente/**/*.spec.ts' --include='src/app/conta/**/*.spec.ts'` e `npx ng build`.
- A CI roda a suíte completa. Depois do deploy: convidar uma pessoa de teste com um e-mail real da equipe, abrir o link, definir a
  senha e entrar; reenviar e cancelar; conferir que o Resend entregou e que nenhum token aparece no log.
