# AS — Asaas pronto para a virada: cartão no teste, anual 12x e termos v4

> Pedido: `docs/pedidos/2026-12-12-asaas/spec-as-asaas-sandbox.md` (12/12). O Lote 1 (conferência no sandbox) está
> feito e registrado em `docs/specs/a-cobranca-asaas.md`, seção "Conferido no sandbox em 15/12/2026". Esta spec cobre
> o código dos Lotes 3, 4 e 5 e os termos v4. O Lote 2 (homologação ponta a ponta contra o sandbox) é a verificação
> desta entrega; a virada para produção segue o checklist do Lote 5.

## Objetivo
Deixar a cobrança pronta para ligar em produção só com variáveis de ambiente: o cliente cadastra o cartão na página do
Asaas durante o teste (sem cobrança no ato), a equipe pode vender o anual em 12x no cartão, e os termos dizem isso.

## Decisões
- **DAS.1 — Cartão no teste, depois da aprovação** (decisão da sessão, 15/12, pela recomendação; registrar em
  pendências). O pedido previa o passo "Forma de pagamento" no formulário de ativação, mas antes da aprovação não
  existe assinatura nem plano (a equipe escolhe o plano ao aprovar). O cartão entra **depois da aprovação**, pelo
  checkout recorrente do Asaas (`POST /v3/checkouts`, `chargeTypes: ["RECURRENT"]`), que o sandbox confirmou **não
  cobrar no ato**. O portão `cartao-na-ativacao` (409 `cobranca_pendente`) continua como está e desligado; quem não
  cadastrar o cartão até o fim do teste cai na régua (o fim do teste sem cobrança já conta como vencimento, spec A D2).
- **DAS.2 — O checkout liga a assinatura no Asaas.** É uma terceira forma de "ligar no Asaas", só para o mensal no
  cartão: cria (ou reaproveita) o cliente do Asaas como hoje e cria o checkout com `customer` = esse id (confirmado no
  sandbox; evita o cliente duplicado que `customerData` cria), `subscription.nextDueDate` = o mesmo 1º vencimento que a
  ligação usa hoje, `items[0].value` = o valor que a ligação usa hoje, `externalReference` = `dr-checkout-<assinatura>`,
  `minutesToExpire` = 1440. Guarda o id do checkout e a validade na assinatura. A ligação acontece quando chega o
  `SUBSCRIPTION_CREATED` cujo `checkoutSession` = o checkout guardado: o receptor lê `GET /v3/subscriptions/{id}` (o
  Asaas é a fonte da verdade, D10 da spec A), grava `asaas_assinatura_id`, `forma = 'cartao'`, `valor_no_asaas`,
  `cartao_confirmado_em` e aplica as cobranças da assinatura (a 1ª nasce pendente). `CHECKOUT_PAID` é gravado e
  ignorado (o `SUBSCRIPTION_CREATED` basta). A conciliação diária cobre o evento perdido: para assinatura com checkout
  pendente, lista `GET /v3/subscriptions?customer=` e liga a que tiver o `checkoutSession` guardado.
- **DAS.3 — Quem gera o link:** o responsável do cliente, em "Plano e pagamento" (botão "Cadastrar cartão"), e a
  equipe, na ficha de cobrança ("Gerar link do cartão", para mandar ao cliente). Os dois só existem com o Asaas ligado
  (`assistente.cobranca.asaas.ativo`) e para assinatura mensal viva ainda não ligada. Pedir de novo com um link válido
  devolve o mesmo link; vencido, gera outro.
- **DAS.4 — Anual 12x no cartão é periodicidade própria, `anual_parcelado`** (decisão do dono, 15/12: "no sistema").
  Cobrado como **parcelamento** (`POST /v3/payments` com `billingType: CREDIT_CARD`, `installmentCount` =
  `plano.anual_parcelas`, `totalValue` = parcelas × `plano.anual_parcela_centavos`, `dueDate` = o 1º vencimento que a
  ligação usa hoje, `externalReference` = `dr-parcelamento-<assinatura>`), nunca assinatura do Asaas. O cliente paga
  pela fatura da 1ª parcela (página do Asaas, cartão digitado lá); o sandbox mostrou que pagar a 1ª confirma as 12.
  Guarda o id do parcelamento (`installment`) na assinatura. O aplicador liga as cobranças pelo `installment` antes de
  cair no caminho "avulsa". Plano sem `anual_parcelas` não aceita essa periodicidade (422 `plano_sem_parcelado`).
- **DAS.5 — Vigência do anual parcelado:** o período é de 12 meses a partir do 1º vencimento; as parcelas 2 a 12 entram
  no histórico mas **não são vencimentos** para o estado nem para o próximo vencimento (que é o 1º vencimento + 12
  meses). A renovação **não é automática**: 35 dias antes do fim, a equipe recebe o aviso por e-mail (carteiro da C2)
  e liga de novo pelo mesmo botão, que cria o parcelamento do período seguinte. Sem renovação, o fim do período sem
  cobrança conta como vencimento (mesma regra do teste).
- **DAS.6 — Escolha da periodicidade:** a equipe escolhe em "Criar assinatura" (o seletor ganha "Anual 12x no
  cartão") e pode trocar a periodicidade de uma assinatura em `teste` ainda não ligada no Asaas. A aprovação continua
  criando mensal.
- **DAS.7 — Termos v4** (o dono autorizou em 15/12 mudar os termos para o 12x): contrato de serviço, termos de uso e
  termo do teste ganham a versão 4 com o anual em 12x no cartão (estética: 12x de R$ 237,00, total R$ 2.844,00) ao lado
  do anual à vista (R$ 2.673,00, Pix ou boleto), e o cartão cadastrado durante o teste na página do Asaas, sem cobrança
  até o 31º dia. `exige_novo_aceite: false`. Os outros três documentos ficam na versão atual. A data "vigente desde" é a
  do merge.
- **DAS.8 — Cancelamento a pedido no fim do período** cancela no Asaas na hora do agendamento (sugestão pendente da spec
  A, 28/11), para o Asaas não gerar a cobrança do dia do vencimento. A assinatura local segue viva até a data.
- **DAS.9 — Nenhum teste fala com o Asaas de verdade.** Tudo pelo `AsaasFalso`, que ganha as rotas novas.

## Escopo
1. Migração **V55** (`V55__asaas_checkout_e_parcelado.sql`): `equipe.assinatura` ganha `asaas_checkout_id text UNIQUE`,
   `checkout_link text`, `checkout_expira_em timestamptz`, `asaas_parcelamento_id text UNIQUE`; o CHECK de
   `periodicidade` (V12 e V29, nas tabelas que o têm) aceita `anual_parcelado`. Só colunas anuláveis e CHECK alargado: a
   imagem anterior segue funcionando (mesma regra das V29/V53). Contagens e testes de migração atualizados como na V53.
2. `ClienteDoAsaas`: `criarCheckout`, `assinatura(id)` (`GET /subscriptions/{id}`), `assinaturasDoCliente(customer)`,
   `criarParcelamento` (`POST /payments` com `installmentCount`/`totalValue`), `cobrancasDoParcelamento(installment)`.
3. Checkout (DAS.2, DAS.3): serviço + rotas `POST /api/conta/cobranca/cartao` (responsável; devolve `{link, expira_em}`)
   e `POST /api/equipe/clientes/{id}/assinatura/asaas/cartao` (equipe; mesma resposta). Erros: 404 sem Asaas ou sem
   assinatura, 409 `ja_ligada`, 409 `assinatura_cancelada`, 409 `nao_e_mensal`, 422 `dados_de_cobranca` (mesmas
   pré-condições da ligação). Reserva por `ligando_desde` como a ligação.
4. Webhook: `CaixaDoAsaas` passa a usar `SUBSCRIPTION_CREATED` (com `subscription.id`); `TratamentoDoEvento` o trata
   como DAS.2; os outros `CHECKOUT_*`/`SUBSCRIPTION_*` seguem ignorados. Idempotente (o mesmo evento duas vezes, ou o
   evento depois da conciliação já ter ligado, não muda nada). `SUBSCRIPTION_CREATED` de checkout desconhecido: ignorado.
5. Conciliação diária: liga a assinatura de checkout pendente (DAS.2) e lê as cobranças dos parcelamentos ligados.
6. Anual parcelado (DAS.4, DAS.5, DAS.6): a ligação (`POST .../assinatura/asaas`) com periodicidade `anual_parcelado`
   cria o parcelamento em vez da assinatura do Asaas e devolve o `link_fatura` da 1ª parcela; aplicador liga por
   `installment`; `FatosDaCobranca`/`EstadoDaAssinatura` seguem DAS.5; aviso de renovação à equipe 35 dias antes;
   rota da equipe para trocar a periodicidade (`PATCH /api/equipe/clientes/{id}/assinatura` com `{"periodicidade"}`)
   só em `teste` não ligada (409 `ja_ligada` ou `fora_do_teste`).
7. Cancelamento a pedido no fim do período cancela no Asaas na hora (DAS.8), com a mesma marca
   `cancelamento_no_asaas_pendente` para repetir se o Asaas falhar.
8. Painel: "Plano e pagamento" mostra "Cadastrar cartão" (responsável, mensal não ligada; abre o link do Asaas em nova
   aba) e o texto certo do anual parcelado ("12x de R$ 237,00 no cartão"); a ficha de cobrança da equipe mostra "Gerar
   link do cartão" (copia o link), o `link_fatura` da ligação e "cartão confirmado"; "Criar assinatura" e a troca de
   periodicidade com "Anual 12x no cartão"; "Planos e preços" tira o aviso "a cobrança parcelada ainda não existe".
9. Termos v4 (DAS.7): três arquivos `4.md` novos, `manifesto.json` com versão e `sha256`, e os testes dos termos.
10. Contrato e catálogo: `docs/contrato/openapi-atendimento.json`, `rotas-entre-clientes.json`, golden das rotas novas,
    `CatalogoDePermissoes` (a do cliente só para o responsável, como o `link_pagamento`).
11. `deploy/vps/README.md`: checklist da virada (do pedido, atualizado com o Lote 1) e o runbook do webhook
    (`NON_SEQUENTIALLY`, fila interrompida após 15 falhas, eventos `PAYMENT_*` + `SUBSCRIPTION_CREATED`).

## Fora do escopo
- Passo de pagamento no formulário de ativação (DAS.1); ligar o portão `cartao-na-ativacao`.
- Renovação automática do anual (parcelado ou à vista); Pix, Pix Automático, boleto do anual parcelado.
- Nota fiscal, split, subcontas. Migração para a API oficial da Meta.
- Mudar os preços ou o plano escolhido na aprovação.

## Arquivos e interfaces
- `src/main/resources/db/migration/V55__asaas_checkout_e_parcelado.sql` (número reservado: V55).
- `base/equipe/cobranca/asaas/`: `ClienteDoAsaas`, `LigacaoNoAsaas` (parcelado), novo `CheckoutDoAsaas`,
  `CaixaDoAsaas`, `TratamentoDoEvento`, `AplicadorDePagamentos`, `ConciliacaoDoAsaas`, `RepositorioDoAsaas`.
- `base/equipe/cobranca/`: `FatosDaCobranca`, `EstadoDaAssinatura`, `Cobranca` (troca de periodicidade,
  cancelamento no fim do período), `CobrancaDoCliente` (`pode_cadastrar_cartao`, parcelas do anual), `AvisosDaCobranca`.
- Controllers: `conta/CobrancaDoClienteController`, `equipe/CobrancaDaEquipeController`, `equipe/ModelosDaCobranca`.
- Frontend: `cliente/plano.page.ts`, `equipe/cobranca-do-cliente.page.ts`, `equipe/planos.page.ts`, serviços.
- Termos: `src/main/resources/termos/{contrato-de-servico,termos-de-uso,termo-do-teste}/4.md`, `manifesto.json`.
- Testes: `base/teste/AsaasFalso` (rotas `POST /checkouts`, `GET /subscriptions/{id}`, `GET /subscriptions?customer=`,
  `POST /payments` com parcelamento, `GET /payments?installment=`, e um gancho para "pagar o checkout", que cria a
  assinatura com `checkoutSession` e a cobrança pendente).

## Critérios de aceite
- **CAAS.1** Dado cliente ativo com assinatura mensal em teste não ligada e Asaas ligado, quando o responsável chama
  `POST /api/conta/cobranca/cartao`, então o Asaas recebe um checkout `RECURRENT` com `customer` (o da conta),
  `nextDueDate` = 1º vencimento, valor = valor do vencimento e `externalReference` `dr-checkout-<id>`, e a resposta traz
  `link` e `expira_em`.
- **CAAS.2** Dado um link válido, pedir de novo devolve o mesmo link sem novo checkout; dado o link vencido, gera outro.
- **CAAS.3** Dado o checkout pago no Asaas, quando chega `SUBSCRIPTION_CREATED` com o `checkoutSession` guardado, então
  a assinatura fica ligada (`asaas_assinatura_id`, `forma = cartao`, `cartao_confirmado_em`) e a 1ª cobrança aparece
  pendente com o vencimento certo; o estado continua `teste`.
- **CAAS.4** O mesmo `SUBSCRIPTION_CREATED` duas vezes, ou depois da conciliação, não muda nada; de checkout
  desconhecido, é gravado como ignorado; `CHECKOUT_PAID` é gravado como ignorado.
- **CAAS.5** Dado o evento perdido, a conciliação liga a assinatura pelo `checkoutSession`.
- **CAAS.6** Rotas do cartão: 404 sem Asaas, 409 `ja_ligada`, 409 `nao_e_mensal`, 409 `assinatura_cancelada`, 422
  `dados_de_cobranca`; a do cliente recusa quem não é o responsável; a da equipe exige função da equipe; ambas no
  contrato e no catálogo.
- **CAAS.7** Dado plano com `anual_parcelas` = 12 e parcela 23700, quando a equipe liga uma assinatura
  `anual_parcelado`, então o Asaas recebe `POST /payments` com `installmentCount: 12`, `totalValue: 2844`,
  `billingType: CREDIT_CARD` e `dueDate` = 1º vencimento, a assinatura guarda o `installment` e a resposta traz o
  `link_fatura` da 1ª parcela.
- **CAAS.8** Plano sem `anual_parcelas`: criar, trocar ou ligar como `anual_parcelado` responde 422
  `plano_sem_parcelado`.
- **CAAS.9** Dado o parcelamento pago (as 12 confirmadas), então as 12 entram no histórico ligadas à assinatura, o estado
  fica `ativa` e o próximo vencimento é o 1º vencimento + 12 meses; nenhuma parcela 2–12 gera atraso.
- **CAAS.10** Dado o anual parcelado a 35 dias do fim do período, a equipe recebe um aviso de renovação (uma vez por
  período); a ligação de novo cria o parcelamento do período seguinte.
- **CAAS.11** `PATCH .../assinatura` troca a periodicidade em teste não ligada; ligada → 409 `ja_ligada`; fora do teste →
  409 `fora_do_teste`.
- **CAAS.12** Cancelamento a pedido no fim do período chama `DELETE /subscriptions/{id}` na hora; se o Asaas falhar,
  marca `cancelamento_no_asaas_pendente` e a régua repete; a assinatura local segue viva até a data.
- **CAAS.13** Termos: as versões 4 de contrato, termos de uso e termo do teste são as vigentes, com o anual em 12x e o
  cartão no teste; o `sha256` do manifesto confere; quem aceitou a v3 não precisa aceitar de novo.
- **CAAS.14** Painel: o responsável vê "Cadastrar cartão" só na mensal não ligada; o anual parcelado mostra "12x de
  R$ 237,00 no cartão"; a equipe vê "Gerar link do cartão", o link da fatura da ligação e "cartão confirmado"; "Planos
  e preços" sem o aviso antigo.
- **CAAS.15** V55 aplica sobre a V54 e a imagem anterior segue funcionando com o banco na V55 (só colunas anuláveis e
  CHECK alargado).
- **CAAS.16** `deploy/vps/README.md` traz o checklist da virada e o runbook do webhook atualizados.

## Testes exigidos
- CAAS.1–2, 6 → integração com `AsaasFalso` (`pedidos("POST", "/checkouts")`), sessão do responsável e de outro
  usuário, sem Asaas (bean ausente).
- CAAS.3–5 → `ReceptorDoAsaasTest`/novo teste do tratamento: evento com token, repetido, fora de ordem (antes do
  checkout gravado), desconhecido; conciliação com o evento perdido.
- CAAS.7–11 → integração da ligação e do estado (função pura de `EstadoDaAssinatura`/`FatosDaCobranca` com as 12
  parcelas pagas e datas futuras; virada do período), aviso uma vez só, troca de periodicidade.
- CAAS.12 → cancelamento com o Asaas fora (falharAsProximas) e depois de volta.
- CAAS.13 → testes dos termos (manifesto, versão vigente, aceite da v3 continua válido).
- CAAS.14 → vitest das páginas e o e2e do painel que já cobre cobrança.
- CAAS.15 → teste de migração (contagens, CHECK, elo 55→54).
- Contrato: `ContratoDasRotasAtendimentoTest`, isolamento entre clientes, golden.

## Verificação ponta a ponta
- `python scripts/suite.py tudo` verde; `ng build` e vitest do `frontend/`.
- Lote 2 contra o **sandbox**, local, com túnel (`cloudflared tunnel --url`): ligar mensal pelo checkout (pagar com o
  cartão de teste) → `SUBSCRIPTION_CREATED` liga; ligar anual 12x → pagar a fatura da 1ª parcela → `ativa`; pagar,
  atrasar, suspender, reativar, cancelar (régua com dias encurtados); token errado → 401.
- Depois do deploy: o checklist da virada em `deploy/vps/README.md`.
