# A — Cobrança no Asaas (assinatura, estados, inadimplência, cortesia, histórico)

> **Rascunho (2026-11-25), escrito pela sessão para o dono revisar.** As decisões marcadas "(decisão da sessão, confirmar
> com o dono)" estão reunidas em "Perguntas ao dono", no fim. Nada aqui foi implementado. O que vem da API do Asaas
> sem certeza está marcado **(confirmar na documentação oficial)**: a spec foi escrita sem acesso à rede, e cada um
> desses pontos é conferido no sandbox antes da etapa que depende dele.

> **Implementação (2026-11-28, branch `spec-a-cobranca-asaas`):** A1 a A3 e o portão da A4 entregues numa branch só, atrás de chaves desligadas, numa migração única: `V29__cobranca_asaas.sql` (no lugar das V17 a V20 reservadas, que eram só reserva). O passo "Forma de pagamento" do formulário de ativação (A4, item 2) não foi feito: depende de confirmar no sandbox como o Asaas guarda o cartão sem cobrar (D9). Decisões e pendências em `docs/pendencias.md` (2026-11-28); ADR-016.

## Objetivo
Fazer a cobrança do Deu Retorno rodar sem ninguém mexer: cada cliente tem uma assinatura (teste de 30 dias, plano,
periodicidade, cortesia), o Asaas cobra (cartão recorrente no mensal; Pix ou boleto no anual à vista), as notificações do
Asaas mudam o estado da assinatura, e o estado manda no cliente: no 5º dia de atraso o cliente é **suspenso** (a IA para
de responder, as mensagens continuam gravadas, o painel avisa) e, ao pagar, **volta sozinho**. A equipe vê o histórico,
dá cortesia, dá baixa manual com motivo, suspende, reativa e cancela.

Pronto quando: (1) a equipe liga a cobrança numa conta que já existe (decisão do dono: aprovar sem cobrança e ligar
depois) e o Asaas falso recebe o cliente e a assinatura certos; (2) um pagamento confirmado pelo webhook falso põe a
cobrança em dia e reativa um cliente suspenso; (3) um atraso de 5 dias suspende e o webhook desse cliente passa a gravar
sem responder (F4 D14); (4) nenhum teste fala com o Asaas de verdade; (5) com as chaves desligadas (padrão), a produção
segue idêntica.

Base: a `main` depois da F4b e da C1. Esta spec usa: `cliente.situacao` e `equipe.mudar_situacao_do_cliente` (V4, C1
D22), o schema `equipe` com a política `camada_da_equipe`, `naCamadaDaEquipe`/`entrarNoCliente` e a sessão da equipe
(F4, `C:\Temp\wtf4\docs\specs\f4-equipe-e-acesso.md`), o modelo comercial `equipe.conta`, `equipe.plano`,
`equipe.assinatura`, `equipe.pagamento` (F4b D15, `V12`), a situação na resolução (F4 D14: `suspenso` grava e não
responde; `encerrado` ignora), o percurso e o alcance das tarefas (F3 D2/D3,
`C:\Temp\wtf3\docs\specs\f3-tarefas-por-cliente.md`), a caixa de entrada "pelo menos uma vez" do webhook (F3c D16) e,
da conta (`C:\Temp\wtconta\docs\specs\c-conta-e-cadastro.md`), o responsável da conta, a função `conta`, o
`CarteiroDeEmail` (C2) e a fila de aprovação (C3). **Migrações reservadas: `V17` (A1), `V18` (A2), `V19` (A3), `V20`
(A4, só se precisar).** A `V13`–`V16` são da conta e cadastro.

Fontes do cofre (só leitura, `C:\Users\Abner\Documents\obsidian-deuretorno\DeuRetorno`):
- `40-Produto/deu-retorno-ferramenta.md` §3 (decisões 2, 4 e 5 de 22/11: módulo no mesmo sistema, **100% Asaas**,
  troca de plano, cupom e nota fiscal previstos e feitos por último) e §4.3 (estados `teste`, `ativa`, `atrasada`,
  `suspensa`, `cancelada` + marca `cortesia`; suspensão no 5º dia e reativação ao pagar; histórico com link da fatura;
  baixa manual com motivo; taxas consultadas em 22/11).
- `20-Vendas/playbook/playbook-comercial.md` §1 e §2 (aprovado pelo dono em 22/11 na oferta e na cobrança): 30 dias
  grátis com cartão no início, cobrança no dia 31; Pix de R$ 97 de ativação abatido; cortesia liberada pelo Abner, no
  máximo 3 por mês, com motivo; R$ 297 no Essencial de estética, anual no cartão em 12x −20% (R$ 2.844), anual à vista
  Pix ou boleto −25% (R$ 2.673); cartão recorrente padrão, Pix Automático como 2ª opção, boleto ou Pix avulso só no
  anual; **régua: aviso no dia, nova tentativa em 3 dias, suspensão no 5º dia, cancelamento no 15º**; mensal sem multa.
- `00-Direcao/deu-retorno-plano.md` (preço, teste, cobrança: os mesmos números).
- `50-Financeiro/base-contabil.md` (NFS-e quando o pagamento é confirmado, o Asaas pode emitir; teste grátis não gera
  nota; pergunta 10 ao contador: o Asaas emite no padrão nacional em Ponta Grossa?).
- `Checklist de lançamento.md`: fase 2 "conta no Asaas e teste de cobrança recorrente" (Ju); fase 3 "teste fundador"
  (sem cartão, preço e data combinados por escrito, cartão antes do dia 31); fase 4 "Cobrança no Asaas integrada
  (assinatura, estados, suspensão no 5º dia, cortesia, histórico): **pronta antes do dia 31 do primeiro teste**"; fase
  5 "troca de plano, cupom e nota fiscal".

## Como é hoje (levantado na 94118c1 e nas specs F3, F4 e C)
- **Nenhum código de cobrança.** Nenhum cliente HTTP do Asaas, nenhum segredo, nenhuma rota.
- **Modelo comercial (F4b, `V12`).** Tabelas no schema `equipe`, RLS forçado pela política `camada_da_equipe`; a
  aplicação tem `SELECT, INSERT, UPDATE` (sem `DELETE`). `equipe.assinatura.estado` aceita `teste`, `ativa`,
  `atrasada`, `suspensa`, `cancelada`; `cortesia` booleano, `teste_ate`, `asaas_assinatura_id` único, no máximo uma
  não `cancelada` por cliente. `equipe.pagamento`: `forma` (`cartao`, `pix`, `boleto`, `manual`), `estado`
  (`pendente`, `pago`, `atrasado`, `estornado`, `cancelado`), `vencimento`, `pago_em`, `link_fatura`, baixa manual com
  motivo e membro, `nota_fiscal` nulo. `equipe.conta.asaas_cliente_id` único. A F4b diz que a ponte entre
  `assinatura.estado` e `cliente.situacao` "é regra do bloco de cobrança": não há gatilho entre as duas.
- **Situação do cliente (F4 D14).** `suspenso`: login e sessão funcionam; o webhook grava a mensagem e para (sem
  turno, IA, envio, `uso`); ao voltar a `ativo`, nada é respondido retroativamente. `encerrado`: login `401`, webhook
  ignorado. As tarefas de fundo que enviam ou chamam IA percorrem só os `ativo` (F3 D3).
- **Mudar a situação (C1 D22).** A aplicação não tem `UPDATE` em `cliente`; `equipe.mudar_situacao_do_cliente(id, de,
  para)` (`SECURITY DEFINER` do resolvedor) só aceita `pendente→ativo` e `pendente→encerrado` e devolve `false` fora da
  camada.
- **Conta (C).** A aprovação não depende de cobrança (confirmado pelo dono em 2026-11-25); a tabela do provisionamento
  diz "cartão no Asaas ou cortesia: bloco de cobrança". `equipe.conta` tem razão social, documento, e-mail de cobrança
  e o responsável (C1).

## Decisões

- **Bloqueio externo (registrado em 2026-11-26):** o dono ainda não tem CNPJ. A conta PJ no Asaas e as credenciais
  (`ASAAS_API_KEY`, `ASAAS_WEBHOOK_TOKEN`, a chave de produção) só existem depois do CNPJ; até lá, só o `AsaasFalso` e,
  quando houver, o sandbox.

- **D1 (confirmada pelo dono em 2026-11-26: tudo numa entrega só): uma entrega, sem fatias mergeáveis.** Uma branch e um
  PR para toda a spec, que **entra desligada por chave em produção**. A ordem interna de implementação continua, agora
  como etapas da mesma entrega (cada etapa com seus commits e os seus CAs verdes antes da próxima):
  - **Etapa A1 — estados, régua, preços, condições, cortesia e baixa manual** (`V17`). Sem credencial externa. Dá à
    equipe os preços versionados dos planos (D15), as condições por cliente (D15b), a assinatura das contas que já
    existem (o "teste fundador" com data combinada), a cortesia, a baixa manual (Pix direto), a suspensão e a
    reativação, a régua de inadimplência e o aviso no painel do cliente. Chave: `assistente.cobranca.regua.modo`
    (`desligada` por padrão; `simulacao`; `ativa`).
  - **Etapa A2 — Asaas: cliente, assinatura e fatura** (`V18`). Cliente HTTP do Asaas, sandbox, segredo da API, "ligar a
    cobrança no Asaas" numa conta, leitura das cobranças (sincronizar) e cancelamento. Chave:
    `assistente.cobranca.asaas.ativo` (`false`).
  - **Etapa A3 — webhook do Asaas** (`V19`). Caixa de entrada no banco, token do webhook, idempotência pelo id do evento,
    reprocesso e conciliação diária. Chave: `assistente.cobranca.webhook.ativo` (`false`).
  - **Etapa A4 — cartão antes da aprovação** (`V20` só se precisar). Põe o passo "cartão cadastrado ou cortesia" antes
    da aprovação da C3 (cofre §4.2). Depende de confirmar no sandbox como o Asaas guarda o cartão sem cobrar durante o
    teste (D9); se o sandbox não confirmar, a etapa vira o Pix de ativação e a spec é revista com o dono antes do código
    (Escopo, A4 item 1). Chave: `assistente.cobranca.cartao-na-ativacao` (`false`).
  Ordem: A1 → A2 → A3 → A4, dentro da mesma branch. As migrações `V17`–`V20` entram juntas, em ordem crescente
  (`outOfOrder=false`, regra da F4 D1); se outra frente pegar um desses números antes do merge, esta renumera (commit só
  de renomear). As chaves continuam separadas para ligar cada parte em produção na hora certa: a régua (A1) pode ser
  ligada antes de existir a conta no Asaas; A2 e A3 só depois do CNPJ, da conta PJ e das credenciais (bloqueio acima);
  A4 só depois da confirmação no sandbox. Prazo do checklist: a entrega pronta antes do dia 31 do primeiro teste.

- **D2 (decisão da sessão): o estado da assinatura é calculado, não empilhado.** Uma função pura
  `EstadoDaAssinatura.calcular(assinatura, pagamentos, hoje, regras)` devolve o estado a partir dos fatos guardados (o
  teste, a cortesia, as cobranças e seus vencimentos, a suspensão manual, o cancelamento). Ela roda depois de cada fato
  novo (ação da equipe, webhook, sincronização) e a cada volta da régua; só grava quando o resultado muda, numa
  transação com `SELECT ... FOR UPDATE` da assinatura. Regras, nesta ordem:
  1. `cancelada` já gravada → `cancelada` (terminal; volta só com assinatura nova).
  2. `cancelar_em` ≤ hoje → `cancelada`.
  3. suspensão manual da equipe (`suspensa_por = 'equipe'`) → `suspensa`.
  4. cortesia vigente (condição `cortesia` com `inicio` ≤ hoje e `fim` nulo ou ≥ hoje, D15b) → `teste` se hoje ≤ o fim
     do teste, senão `ativa` (atraso não conta durante a cortesia). O "fim do teste" é o `teste_ate`, ou o `fim` de um
     `teste_estendido` vigente, o que for maior.
  5. **dias de atraso** = hoje − o **vencimento em aberto mais antigo**, que é o menor entre: o `vencimento` de cada
     cobrança `pendente` ou `atrasado` vencida, e o `teste_ate` quando o teste acabou sem nenhuma cobrança paga nem
     pendente (o "teste fundador" sem cartão vence no fim do teste). ≥ `dias-para-cancelar` (15) → `cancelada`
     (D6); ≥ `dias-para-suspender` (5) → `suspensa`; ≥ 1 → `atrasada`.
  6. sem atraso: `teste` se hoje ≤ `teste_ate`, senão `ativa`.
  "Hoje" é a data no fuso da instalação (`Clock` injetado, `America/Sao_Paulo`); o vencimento do Asaas é uma data
  local (`dueDate`, `AAAA-MM-DD`). Justificativa: webhooks chegam fora de ordem e repetidos, a equipe age por cima e a
  régua roda de hora em hora; recalcular a partir dos fatos converge para o mesmo estado em qualquer ordem e em qualquer
  número de instâncias (decisão 2 da fundação), e a tabela de casos vira um teste só.

- **D3 (confirmada pelo dono em 2026-11-26): como o estado vira `cliente.situacao`.**

  | `assinatura.estado` | `cliente.situacao` | O que o cliente vê |
  |---|---|---|
  | `teste` | `ativo` | faixa "teste até dd/mm" nos 3 últimos dias |
  | `ativa` | `ativo` | nada |
  | `atrasada` (1º ao 4º dia) | `ativo` | faixa "pagamento em atraso; a IA pausa em dd/mm" com o link da fatura |
  | `suspensa` (5º dia em diante, ou pela equipe) | **`suspenso`** | faixa "IA pausada; as mensagens continuam guardadas; pague para reativar" |
  | `cancelada` | **`suspenso`** (não `encerrado`) | faixa "assinatura cancelada; fale com a gente" |

  A mudança da assinatura e a do cliente acontecem **na mesma transação**, pela `equipe.mudar_situacao_do_cliente`, que
  a `V17` amplia para `ativo→suspenso` e `suspenso→ativo` (as da C1 continuam). Cancelada fica `suspenso` e não
  `encerrado` porque `encerrado` recusa o login (F4 D14): a pessoa não conseguiria nem ver o aviso, pagar o que deve ou
  pegar o histórico. Passar para `encerrado` (e o expurgo LGPD) é ação da equipe, do bloco de suporte. **Cliente sem
  assinatura nunca é tocado pela cobrança** (o cliente 1, o PESSOAL e as contas aprovadas antes da A4 até a equipe
  ligar a cobrança): falha aberta de propósito, porque a decisão do dono é ligar a cobrança depois nas contas
  existentes, e a lista da equipe mostra "sem assinatura".

- **D4 (confirmada pelo dono em 2026-11-26): inadimplência.** Vencimento
  no dia D: D+1 é o 1º dia de atraso; **a suspensão acontece no dia D+5** (5º dia de atraso), na primeira volta da régua
  depois da meia-noite do fuso. A régua roda na subida e a cada `assistente.cobranca.regua.intervalo` (1 h): no máximo
  1 h depois da virada do dia. `dias-para-suspender` e `dias-para-cancelar` são configuração (ADR-010), sem build. A
  "nova tentativa em 3 dias" do playbook é do Asaas no cartão (as retentativas automáticas do cartão recusado:
  **confirmar na documentação oficial** quantas e quando), não do nosso código. O suspenso **grava e não responde** (F4
  D14, sem mudança aqui), e ao voltar a `ativo` nada é respondido retroativamente (F4 D14).

- **D5 (decisão da sessão): a régua entra desligada e passa por simulação.** `assistente.cobranca.regua.modo`:
  `desligada` (padrão: a régua não roda; as ações da equipe e os webhooks recalculam só a assinatura tocada),
  `simulacao` (roda, calcula e escreve um `INFO` por mudança que **faria** — "régua (simulação): cliente 7 iria de
  atrasada para suspensa" —, sem gravar nada) e `ativa`. A rota `GET /api/equipe/cobranca/previa` devolve a mesma lista
  da simulação para a data de hoje, em qualquer modo. Justificativa: ligar a régua com assinaturas já vencidas (o teste
  fundador com data combinada) suspenderia várias de uma vez; a simulação mostra antes. Só a régua muda estado por
  passagem do tempo; webhook e equipe mudam pelo fato novo.

- **D6 (o cancelamento por atraso e o cancelamento a pedido: confirmados pelo dono em 2026-11-26): cancelamento.**
  - **Por atraso (confirmada pelo dono em 2026-11-26):** no 15º dia, automático, a assinatura vira `cancelada` e, com a
    A2 ligada, a assinatura do
    Asaas é cancelada (`DELETE /v3/subscriptions/{id}`, **confirmar na documentação oficial** se as cobranças em aberto
    continuam pagáveis; recomendação: continuam). O cliente segue `suspenso` (D3).
  - **A pedido do cliente** (mensal sem multa, playbook §1): nesta entrega o cliente pede à equipe (WhatsApp da Ju ou
    e-mail) e a equipe cancela pela rota, com `quando` = `agora` ou `fim_do_periodo` (padrão: a data do próximo
    vencimento, gravada em `cancelar_em`; até lá o serviço segue). O botão "cancelar" no painel do cliente é do bloco
    "painel do cliente".
  - Anual: devolução proporcional menos o desconto (playbook) é feita pela equipe no painel do Asaas; aqui só o estado.

- **D7 (confirmada pelo dono em 2026-11-26): reativação.** Pagamento confirmado da cobrança que estava em aberto
  (webhook, sincronização ou baixa manual) recalcula: sem outro vencimento em aberto ≥ 1 dia, a assinatura volta a
  `ativa` e o cliente a `ativo` na mesma transação, sem esperar a régua. **Só reativa sozinho o que a régua suspendeu**
  (`suspensa_por = 'regua'`): suspensão manual da equipe (abuso, pedido do cliente) só sai pela equipe. Cancelada não
  reativa por pagamento: o pagamento de uma cobrança de cancelada é registrado e avisa a equipe, que decide (assinatura
  nova).

- **D8 (confirmada pelo dono em 2026-11-26): cortesia.** É uma condição comercial do tipo `cortesia` (D15b), com
  motivo (3 a 500 caracteres) e validade (`fim`; padrão: o fim do teste; nulo = sem prazo). Durante a cortesia nada
  atrasa (D2 regra 4); no fim dela, a regra normal volta (se não houver cobrança, o vencimento em aberto é o `fim` da
  cortesia, como o `teste_ate`). O "no máximo 3 por mês" do playbook **só avisa**: a resposta traz `cortesias_no_mes` e
  a tela mostra o aviso a partir da 4ª (a equipe é quem decide, como os "5 por semana" da C D10). Encerrar a cortesia
  recalcula na hora. A coluna `equipe.assinatura.cortesia` da F4 vira espelho, mantido pelo mesmo caso de uso, para a
  lista do suporte ler sem calcular. Cada concessão e encerramento vira linha em `equipe.evento_da_assinatura` e na
  auditoria do cliente.

- **D9 (confirmada pelo dono em 2026-11-26): cartão, Pix e boleto.**
  - **Mensal:** cartão recorrente (`billingType: CREDIT_CARD`, `cycle: MONTHLY`). **Nosso servidor nunca vê nem
    guarda dado de cartão** (fora do escopo PCI): o cartão é digitado só na página do Asaas (a fatura `invoiceUrl` ou o
    checkout hospedado). Recomendação para a A2: a assinatura nasce com o 1º vencimento no fim do teste, e a pessoa
    cadastra o cartão ao pagar a 1ª fatura pelo link (o Asaas manda a fatura por e-mail antes do vencimento e o painel
    mostra o link); as seguintes o Asaas cobra sozinho no cartão guardado (**confirmar na documentação oficial** que a
    assinatura de cartão paga pela fatura passa a cobrar sozinha as próximas).
  - **Cartão no início do teste sem cobrar** (o que o playbook pede): fica para a **A4**, depois de confirmar no sandbox
    qual recurso do Asaas faz isso sem dado de cartão no nosso servidor (o checkout hospedado com assinatura e 1º
    vencimento futuro, ou outro; **confirmar na documentação oficial**). A pré-autorização pela API exige mandar o
    número do cartão pelo nosso servidor: descartada. Se nenhum recurso servir, a alternativa do playbook é o **Pix de
    ativação de R$ 97** (cobrança avulsa no Asaas, abatida da 1ª mensalidade).
  - **Anual à vista:** Pix ou boleto, numa assinatura `cycle: YEARLY` com `billingType: BOLETO` (a fatura do Asaas
    oferece Pix e boleto; **confirmar na documentação oficial**), preço do plano `preco_anual_centavos` = R$ 2.673,00.
  - **Fora da 1ª versão:** anual no cartão em 12x (é parcelamento, não assinatura; vende-se no dia 20 do teste, e até
    lá a equipe cria o parcelamento no painel do Asaas e a sincronização o registra), Pix Automático (**confirmar na
    documentação oficial** o suporte do Asaas) e o Pix de ativação automático (a equipe cria a cobrança avulsa no
    painel do Asaas, e o webhook ou a baixa manual a registra).
  - Pix direto fora do Asaas (anual fechado pessoalmente, decisão 4 do cofre §3): **baixa manual** com motivo (A1).

- **D10 (decisão da sessão): o Asaas é a fonte da verdade; o webhook é só o aviso.** Ao tratar um evento `PAYMENT_*`,
  o código **lê a cobrança atual** (`GET /v3/payments/{id}`) e grava o que o Asaas diz agora, não o que o evento
  dizia quando saiu. Mapa do `status` do Asaas para `equipe.pagamento.estado` (**confirmar na documentação oficial** a
  lista de status): `PENDING`, `AWAITING_RISK_ANALYSIS` → `pendente`; `CONFIRMED` (cartão aprovado, dinheiro ainda não
  liberado), `RECEIVED`, `RECEIVED_IN_CASH` → `pago` (para o serviço, cartão confirmado já é pago); `OVERDUE` →
  `atrasado`; `REFUNDED` → `estornado`; `CHARGEBACK_REQUESTED`, `CHARGEBACK_DISPUTE`, `AWAITING_CHARGEBACK_REVERSAL` →
  `contestado` (estado novo na `V19`); cobrança removida (`PAYMENT_DELETED`) → `cancelado`; status desconhecido →
  mantém o estado e `WARN` com o status (sem dado do cliente). Justificativa: eventos repetidos, atrasados ou fora de
  ordem (um `PAYMENT_OVERDUE` que chega depois do `PAYMENT_RECEIVED`) convergem para o estado certo, e um evento falso
  que passasse pelo token não muda nada que o Asaas não confirme pela API.

- **D11 (decisão da sessão): webhook do Asaas "pelo menos uma vez", como a F3c.** `POST /api/asaas/webhook`, rota
  pública (`SEM_SESSAO`), `@SoNoAtendimento`:
  1. **Autenticação pelo token do webhook:** o Asaas manda o token configurado no webhook no cabeçalho
     `asaas-access-token` (**confirmar na documentação oficial** o nome). Comparado em tempo constante com
     `ASAAS_WEBHOOK_TOKEN`. Sem token, token errado ou `ASAAS_WEBHOOK_TOKEN` vazio: `401 {"detail": "Unauthorized"}`,
     nada gravado, um `WARN` sem o valor recebido. Chave `webhook.ativo = false`: `404` (como a C D16).
  2. **Grava antes de responder:** `INSERT` em `equipe.evento_asaas` (estado `recebido`, corpo `jsonb`, `tentativas = 1`,
     `tentativa_em`) com `ON CONFLICT (asaas_evento_id) DO NOTHING`, e só então `200 {"ok": true}`. O id do evento é o
     campo `id` do corpo (`evt_...`; **confirmar na documentação oficial** que todo evento traz `id` único e estável nas
     reentregas). Sem `id`: a chave vira `sha256(event | payment.id | payment.status | dateCreated)` (a leitura da D10 torna
     uma duplicata inofensiva).
  3. **Diferente da Evolution:** se a gravação falhar (banco fora), responde `503` para o Asaas **reentregar** (o Asaas
     reentrega quem não responde `200`; a Evolution não, por isso lá a garantia 3 manda sempre `200`). Atenção: o Asaas
     **pausa a fila do webhook** depois de falhas seguidas (**confirmar na documentação oficial** quantas, e como
     reativar); o runbook manda conferir a fila no painel do Asaas depois de qualquer queda, e a conciliação (item 6)
     cobre o buraco.
  4. **Tratamento depois do `200`**, na camada da equipe: lê a cobrança (D10), grava ou atualiza o `equipe.pagamento`,
     recalcula a assinatura (D2), marca o evento `tratado` (corpo `NULL`) na mesma transação. Falha (exceção, Asaas fora)
     deixa `recebido`. Repetido: `tratado`/`ignorado`/`falhou` → `200` e nada; `recebido` com `tentativa_em` mais velha
     que o prazo (10 min) → toma por compare-and-set e trata; `recebido` recente → `200` e nada (outro tratamento em
     curso).
  5. **Reprocesso:** a cada `assistente.cobranca.webhook.reprocesso.intervalo` (60 s) e na subida, toma por
     compare-and-set os `recebido` vencidos; no máximo `tentativas` (5) → `falhou` com `ERROR` (só ids) e aviso à equipe.
  6. **Conciliação diária** (`assistente.cobranca.conciliacao.horario`, 06:00): para cada assinatura não cancelada com
     `asaas_assinatura_id`, lê as cobranças dela no Asaas (`GET /v3/payments?subscription=<id>`, paginado; **confirmar na
     documentação oficial** o filtro) e aplica como a D10. Cobre webhook perdido, fila pausada e evento `falhou`.
  7. **Eventos que não usamos** (boleto visualizado, checkout visto etc.): `200` e `ignorado` direto, sem ler o Asaas.
     Cobrança de cliente que não conhecemos (`customer` sem `equipe.conta`): `ignorado` com `WARN` só com os ids do Asaas.
     Cobrança de cliente conhecido que não é da assinatura (cobrança avulsa criada no painel do Asaas, como o Pix de
     ativação): registrada na assinatura vigente do cliente, com `asaas_assinatura_id` nulo na cobrança.
  8. Corpo acima de `assistente.cobranca.webhook.corpo-maximo` (64 KiB): `200`, `WARN`, não guardado (a conciliação
     pega). O corpo nunca vai para log; some ao tratar; `equipe.evento_asaas` é expurgado em 30 dias.
  Justificativa: perder um pagamento é deixar um cliente pagante suspenso (pior que tratar duas vezes, decisão 5 da
  fundação); a caixa no banco e a conciliação não dependem do processo que recebeu (decisão 2).

- **D12 (decisão da sessão): o receptor do Asaas mora na camada da equipe.** As tabelas da cobrança são do schema
  `equipe`; o receptor roda em `naCamadaDaEquipe` e nunca liga um `tenant_id` (não há conteúdo de cliente a gravar). É o
  **único caminho sem sessão que entra na camada**: o teste de arquitetura da F4 ganha essa exceção, com nome, numa lista
  fechada. As tarefas da cobrança (régua, reprocesso, conciliação) também rodam na camada, e não pelo
  `PercursoDosClientes` da F3 (D2 dela): percorrem assinaturas, não clientes; entram na lista fechada do CAF3.12 com o
  motivo. A mudança de `cliente.situacao` é pela função da C1 (D22), que já roda na camada. O SQL da camada fica em
  `base/equipe/cobranca/` (regra da F4/C D22).

- **D13 (decisão da sessão): cliente HTTP do Asaas (A2).** `base/equipe/cobranca/asaas/ClienteDoAsaas` pela ADR-008:
  - Base `assistente.cobranca.asaas.url` (produção `https://api.asaas.com/v3`, sandbox
    `https://api-sandbox.asaas.com/v3`; **confirmar na documentação oficial** as duas), prazo de 10 s, sem seguir
    redirecionamento.
  - Autenticação pelo cabeçalho `access_token: <ASAAS_API_KEY>` e um `User-Agent` fixo (`DeuRetorno/1`; o Asaas passou a
    exigir `User-Agent` em contas novas: **confirmar na documentação oficial**). A chave nunca vai em URL, log, exceção,
    resposta, prompt ou banco (garantia 4).
  - **Sandbox e produção não se misturam:** a chave do sandbox começa por `$aact_hmlg_` e a de produção por `$aact_prod_`
    (**confirmar na documentação oficial**); a subida **recusa** chave de sandbox com URL de produção e o contrário, com
    mensagem que cita só o prefixo. Sem `ASAAS_API_KEY` e com `asaas.ativo = true`: a subida falha alto.
  - O `$` do começo da chave: o `Segredos` já lê a variável crua (o Spring resolveria `${...}`); no `.env` do compose o
    valor vai entre aspas simples para não ser interpolado (conferir na homologação: o teste do segredo compara o
    comprimento lido com o esperado, sem imprimir).
  - Respostas: `2xx` = ok; `401`/`403` = chave errada (`ERROR` "Asaas recusou a chave", sem corpo); `400` de validação
    = `ERROR` com os códigos de erro do Asaas (`errors[].code`), sem o resto do corpo; `429`/`5xx`/prazo = falha
    temporária. Rotas da equipe que falam com o Asaas respondem `502 {"detail": "asaas_indisponivel"}` nas falhas.
  - **Idempotência da criação:** o Asaas não tem chave de idempotência na API (**confirmar na documentação oficial**).
    Toda criação leva `externalReference` (`dr-cliente-<id>` no cliente, `dr-assinatura-<id>` na assinatura); antes de
    criar, procura por ele (`GET /v3/customers?externalReference=...`, `GET /v3/subscriptions?externalReference=...`;
    **confirmar na documentação oficial** o filtro) e reaproveita o que já existe. Uma repetição depois de prazo
    estourado não cria dois clientes nem duas assinaturas no Asaas.
  - Dinheiro: o Asaas usa decimal (`297.00`); conversão exata com `BigDecimal` para centavos (`bigint`), recusando mais
    de duas casas. Nenhuma biblioteca do Asaas: os pedidos são JSON simples.

- **D14 (decisão da sessão, confirmar com o dono): ligar a cobrança numa conta que já existe (A2).**
  `POST /api/equipe/clientes/{id}/assinatura/asaas` `{forma: "cartao" | "boleto"}` (sessão da equipe sem acesso), para
  uma assinatura da A1 ainda sem `asaas_assinatura_id`: exige `equipe.conta.documento` (CPF ou CNPJ) e
  `email_cobranca` (`422 {"detail": "dados_de_cobranca"}` antes de chamar o Asaas); cria ou reaproveita o cliente no
  Asaas (`POST /v3/customers` com nome, documento, e-mail, `externalReference`), cria a assinatura (`POST
  /v3/subscriptions`: `customer`, `billingType`, `value` = o valor do 1º vencimento pela D15b (versão da
  assinatura e condições), `cycle`, `nextDueDate` = o fim do teste (com o `teste_estendido`) ou, se já passou, o `fim`
  da cortesia, ou amanhã; `description` "Deu Retorno — <plano>", `externalReference`) e lê a 1ª cobrança
  gerada (`GET /v3/subscriptions/{id}/payments`), gravando `pagamento` `pendente` com `link_fatura` (`invoiceUrl`). Os
  ids do Asaas são gravados assim que voltam (uma falha depois deixa o que já existe ligado, e repetir continua de onde
  parou). Notificações do Asaas ao cliente: só e-mail (D16). `POST .../asaas/sincronizar` lê as cobranças da
  assinatura e aplica como a D10 (a conciliação de um cliente só, para a equipe usar na hora).

- **D15 (os valores: confirmada pelo dono em 2026-11-26; "nenhum preço cravado no código, ajustável pela equipe sem
  deploy em dois níveis": pedido do dono em 2026-11-26; a aplicação escolhida caso a caso: confirmada pelo dono em
  2026-11-26; o resto do desenho: decisão da sessão): preço versionado do plano.**
  - **Nenhum preço no código.** Nenhuma constante, propriedade com valor padrão ou literal de preço em `src/main`; o
    preço vem só do banco. Um teste varre o fonte de produção pelos valores da semente e reprova se achar (CAA.29).
  - **Tabela `equipe.preco_do_plano`** (`id`, `plano_id`, `periodicidade` `mensal`|`anual`, `valor_centavos` `> 0`,
    `vigente_desde` (`timestamptz`), `aplicacao` (`novas` | `todas_em_dias` | `todas_agora`), `dias_para_existentes`
    (`integer`, 1 a 365, obrigatório só em `todas_em_dias`), `existentes_a_partir_de` (date, nulo em `novas`; calculada
    na criação e guardada), `motivo` (3 a 500), `criado_por` (→ `equipe.membro`, nulo só na semente), `criado_em`), só `SELECT, INSERT` para a aplicação (o histórico de preço não se edita nem se apaga), `UNIQUE
    (plano_id, periodicidade, vigente_desde)`. O preço vigente de um plano numa periodicidade é a linha com o maior
    `vigente_desde` ≤ agora. Preço novo pode ser marcado para o futuro (vale a partir da data; até lá, o de hoje). As
    colunas `preco_mensal_centavos` e `preco_anual_centavos` da F4 deixam de ser lidas (comentário "obsoleta: ver
    `preco_do_plano`"; saem numa migração futura, porque a `V17` só acrescenta). "Anual" aqui é o anual à vista (D9).
  - **Semente na `V17`, não no código** (confirmada pelo dono em 2026-11-26): `estetica-essencial` ativo, mensal
    29700 e anual 267300; `marcenaria-essencial` **inativo**, mensal 39700 e anual 357300; `vigente_desde` = o momento da
    migração, `motivo` "preço de lançamento (playbook de 22/11)", `criado_por` nulo.
  - **A equipe muda sem deploy:** `POST /api/equipe/planos/{codigo}/precos` cria a versão nova; `PATCH
    /api/equipe/planos/{codigo}` liga ou desliga o plano (`ativo`) e muda o nome; plano novo nasce por `POST
    /api/equipe/planos` (código, nome, inativo, com os preços na mesma transação). Tudo grava `motivo` e o membro.
  - **Assinatura nova** guarda a versão de preço usada (`equipe.assinatura.preco_id` → `preco_do_plano`), escolhida
    na criação pela periodicidade.
  - **Assinaturas existentes (confirmada pelo dono em 2026-11-26): a equipe escolhe caso a caso, em cada mudança de
    preço**, e a versão guarda a escolha e a data:
    | `aplicacao` | `existentes_a_partir_de` | O que acontece com as assinaturas não canceladas do plano e da periodicidade |
    |---|---|---|
    | `novas` | nulo | nada: ficam na versão que contrataram (`preco_id`) |
    | `todas_em_dias` | data de `vigente_desde` (no fuso) + `dias_para_existentes` | na mesma transação, cada uma ganha `reajuste_preco_id` = a versão nova e `reajuste_em` = essa data; o cliente é avisado (abaixo) |
    | `todas_agora` | data de `vigente_desde` (hoje, se não for futura) | idem, com `reajuste_em` = essa data (sem prazo de aviso; o aviso sai do mesmo jeito, informativo) |
    - **Quando o reajuste pega:** a versão de um vencimento é a `reajuste_preco_id` se o vencimento é ≥ `reajuste_em`,
      senão a `preco_id`. Na primeira volta da régua com hoje ≥ `reajuste_em`, a assinatura passa a `preco_id` =
      `reajuste_preco_id` e limpa as duas colunas (evento `origem 'equipe'` com o motivo da versão). Cobrança já paga
      nunca muda; cobrança vencida e não paga fica com o valor dela (já era devida); um anual pago só muda no próximo
      ciclo anual (o vencimento seguinte).
    - **Mudanças seguidas:** uma versão nova com `todas_*` substitui o `reajuste_*` pendente das assinaturas (vale a
      última escolha); com `novas`, não toca no pendente.
    - **Condições por cliente por cima** (confirmada pelo dono em 2026-11-26): seguem valendo até vencer. Um
      `preco_especial` vigente substitui o preço do plano, novo ou velho, até o `fim` dele; os descontos se aplicam sobre o
      preço da versão do vencimento (o novo, depois do reajuste); `teste_estendido` e `cortesia` não mudam.
    - **Aviso ao cliente** (`todas_em_dias` e `todas_agora`): desde a criação da versão até `reajuste_em`, a faixa do
      responsável mostra "novo valor de R$ X a partir do vencimento de dd/mm" (o valor já com as condições dele, D15b), e
      o responsável recebe um e-mail pelo `CarteiroDeEmail` da C2 (sem a C2, a tela da equipe lista quem precisa ser
      avisado à mão). Nenhum WhatsApp (D16).
    - A resposta de `POST .../precos` traz `assinaturas_afetadas` e `existentes_a_partir_de`;
      `GET /api/equipe/planos/{codigo}/assinaturas` mostra, por assinatura, a versão atual, o reajuste pendente e a data.
      Justificativa do desenho: a escolha fica gravada com a versão (quem, quando, por quê e como foi aplicada), e o
      reajuste mora na assinatura como fato com data, então a régua, o webhook e o Asaas convergem por ela (D2) sem laço
      especial.

- **D15b (pedido do dono em 2026-11-26; o desenho: confirmado pelo dono em 2026-11-26): condição diferenciada por
  cliente.** Tabela `equipe.condicao_comercial` (`id`, `assinatura_id`, `cliente_id` (FK composta com a assinatura),
  `tipo`, `valor` (`bigint`, nulo), `inicio` (date), `fim` (date, nulo = sem prazo), `motivo` (3 a 500), `criado_por`,
  `criado_em`, `encerrada_em`, `encerrada_por`, `motivo_do_encerramento`), só `SELECT, INSERT, UPDATE` (o `UPDATE` só
  encerra; sem `DELETE`), definida pelo dono ou pela equipe:
  | `tipo` | `valor` | Efeito |
  |---|---|---|
  | `preco_especial` | centavos por ciclo | substitui o preço da versão da assinatura |
  | `desconto_percentual` | centésimos de ponto (1000 = 10%), 1 a 9999 | desconta do preço (depois do especial, se houver) |
  | `desconto_valor` | centavos | desconta do preço; o resultado precisa ficar `> 0` |
  | `teste_estendido` | nulo | o teste vai até o `fim` (obrigatório) |
  | `cortesia` | nulo | nada é cobrado nem atrasa no período (D8) |
  - Vigente = não encerrada, `inicio` ≤ hoje e `fim` nulo ou ≥ hoje. No máximo **uma vigente por grupo** (preço:
    `preco_especial`; desconto: os dois `desconto_*`; `teste_estendido`; `cortesia`), conferido na transação com `FOR
    UPDATE` da assinatura (`409 {"detail": "condicao_sobreposta"}`). Desconto que zera o valor é recusado (`422`): para
    não cobrar, é cortesia.
  - **Valor de um vencimento** = função pura `ValorDaAssinatura.calcular(versao, condicoes, vencimento)`: a condição
    vale se estiver vigente **na data do vencimento**; arredondamento do percentual para baixo, ao centavo. O
    `GET /api/equipe/clientes/{id}/cobranca` mostra o valor de hoje, o do próximo vencimento e a origem de cada parte.
  - **Com o Asaas (A2): o próximo ciclo.** O Asaas gera a cobrança de cada ciclo alguns dias antes do vencimento a
    partir do `value` da assinatura (**confirmar na documentação oficial** quando ela é gerada). A cada volta da régua e
    depois de toda mudança (versão nova com `todas_*`, reajuste que pegou, condição nova, encerrada ou que venceu), o
    código confere duas coisas e corrige só o que diverge:
    1. **cobrança já gerada e ainda `pendente`** (não vencida): valor esperado = `ValorDaAssinatura` na data do
       vencimento dela; diferente do valor no Asaas → `POST /v3/payments/{id}` com `value`;
    2. **assinatura** (os ciclos ainda não gerados): `value` esperado = `ValorDaAssinatura` no próximo vencimento ainda
       não gerado; diferente de `equipe.assinatura.valor_no_asaas_centavos` → `POST /v3/subscriptions/{id}` com `value`
       e **sem** atualizar as pendentes por ela (`updatePendingPayments: false`; o item 1 cuida delas uma a uma;
       **confirmar na documentação oficial** o nome do campo), gravando `valor_no_asaas_centavos` depois do `2xx`.
    Assim, num `todas_em_dias`, a assinatura do Asaas muda quando o próximo vencimento ainda não gerado é ≥
    `reajuste_em`, e a cobrança pendente muda se o vencimento dela for ≥ `reajuste_em`; num `todas_agora`, as duas mudam
    na hora. Cobrança paga ou vencida nunca é tocada. Falha: `valor_no_asaas_pendente = true` e a régua tenta de novo,
    como o cancelamento (D6); o `value` sempre vem do cálculo, então repetir é idempotente.
  - O cliente vê só o valor (D19), nunca o motivo nem o tipo interno; a faixa mostra "condição especial até dd/mm" ao
    responsável quando houver `fim`.
  Justificativa: um registro por condição, com motivo, validade e autor, dá o histórico que o suporte e o contador
  precisam, e a validade acaba sozinha (sem ninguém lembrar de tirar o desconto).

- **D16 (confirmada pelo dono em 2026-11-26): avisos.**
  - **Ao cliente:** as notificações de cobrança do próprio Asaas (fatura, lembrete, atraso) **só por e-mail**
    (`notificationDisabled: false` no cliente e, no painel do Asaas, SMS, WhatsApp e voz desligados: custam por envio;
    **confirmar na documentação oficial** como desligar por canal). No nosso painel, a faixa da D3. **Nenhuma mensagem
    de WhatsApp sobre cobrança sai do nosso sistema** (nem do número do cliente, nem de um número nosso).
  - **À equipe:** e-mail pelo `CarteiroDeEmail` da C2 para `assistente.conta.email-da-equipe` quando uma assinatura vai
    para `atrasada`, `suspensa` ou `cancelada`, quando um evento vira `falhou`, quando chega contestação ou estorno, e 3
    dias antes do fim de um teste sem cobrança nem cortesia; um por transição. Sem a C2 (carteiro desligado): só o
    `WARN` e a lista na tela.
  - Logs só com ids e estados ("assinatura 12 (cliente 7): atrasada → suspensa (régua)"), nunca nome, documento,
    e-mail, valor de link ou corpo do Asaas.

- **D17 (confirmada pelo dono em 2026-11-26): estorno e contestação não suspendem sozinhos.** `estornado` e
  `contestado` não contam como pagos nem como vencimento em aberto para a régua; avisam a equipe (D16), que decide
  (suspender, combinar, cancelar). Justificativa: estorno quase sempre é combinado (cancelamento do anual) e a
  contestação tem prazo de defesa; suspender sozinho puniria o caso comum.

- **D18 (confirmada pelo dono em 2026-11-26): nota fiscal fora do código.** A NFS-e sai pela emissão automática
  do Asaas, configurada no painel dele, "ao confirmar o pagamento" (base contábil: nota quando o pagamento é confirmado;
  teste grátis não gera nota), **se** o Asaas emitir pelo padrão nacional em Ponta Grossa (pergunta 10 ao contador;
  **confirmar na documentação oficial**). Se não emitir, a Ju emite no emissor nacional a partir do histórico da tela.
  `equipe.pagamento.nota_fiscal` continua nulo; ler o número da nota do Asaas fica para a fase 5 (cofre: "troca de
  plano, cupom e nota fiscal, por último").

- **D19 (decisão da sessão): o que o cliente vê.** `GET /api/conta/cobranca` (função `conta`, da C1): qualquer usuário
  do cliente recebe `{estado, teste_ate, dias_de_atraso, suspensao_em, cortesia}` (o que a faixa precisa); **só o
  responsável da conta** recebe também `plano`, `valor_centavos` (o do próximo vencimento, já com as condições),
  `reajuste_em` (se houver reajuste marcado, com o novo valor), `condicao_ate` (fim da condição especial, se houver),
  `proximo_vencimento`, `link_pagamento` (a fatura em
  aberto mais antiga) e `historico` (`[{vencimento, valor_centavos, forma, estado, pago_em, link_fatura}]`, do mais novo
  ao mais velho). Cliente sem assinatura: `200 {"estado": null}` (a tela não mostra nada). Nenhum motivo interno
  (cortesia, baixa manual, suspensão) vai ao cliente.

- **D20 (decisão da sessão; o roteiro de produção confirmado pelo dono em 2026-11-26): homologação no sandbox, depois em produção apontando para o sandbox.** O sandbox do Asaas
  precisa mandar webhook para um endereço público; o homologado local não tem. Ordem: (1) suíte com o `AsaasFalso`;
  (2) homologação local da A1/A2 contra o sandbox (só chamadas que saem; sem webhook); (3) produção com a chave e a URL
  **do sandbox**, as chaves ligadas, o webhook do sandbox apontando para `https://app.deuretorno.com.br/api/asaas/webhook`
  e um cliente de teste interno, pagando com os cartões e o "confirmar pagamento" do sandbox (**confirmar na
  documentação oficial** os cartões de teste); (4) troca para a chave e a URL de produção e uma assinatura real pequena
  do dono (valor mínimo do Asaas, **confirmar na documentação oficial**), estornada depois. Nenhum teste automático fala
  com o sandbox (é rede).

- **D21 (decisão da sessão): contrato.** Só rotas novas, todas no `openapi-atendimento.json` com `@SoNoAtendimento`; o
  `openapi-pessoal.json` não muda; nenhuma rota existente muda. O painel ganha as telas na mesma entrega que as rotas
  (garantia 1). Rotas da equipe: `403 "master"` para usuário do painel e sessão de acesso (como as da F4/C).

- **D22 (decisão da sessão): documentação.** ADR-016 (cobrança: estado calculado, Asaas como fonte da verdade, webhook
  como aviso, caixa e conciliação, receptor na camada); ADR-014/015 com a função ampliada e a exceção da D12; garantia 4
  do `CLAUDE.md` com `ASAAS_API_KEY` e `ASAAS_WEBHOOK_TOKEN`; garantia 6 com "o evento do Asaas é gravado antes do `200`
  e tratado pelo id do evento"; runbook (`deploy/vps/README.md`) com a configuração do webhook no painel do Asaas, a fila
  pausada e a troca sandbox → produção.

## Escopo

Uma entrega só (D1): as subseções abaixo são as etapas, na ordem de implementação, de uma branch e um PR.

### A1 — estados, régua, cortesia e baixa manual (`V17`)
1. `V17__cobranca_estados.sql`: tabelas `equipe.preco_do_plano` (D15) e `equipe.condicao_comercial` (D15b); em
   `equipe.assinatura`, colunas `preco_id` (→ `preco_do_plano`), `reajuste_preco_id` (nulo) e `reajuste_em` (date,
   nulo; D15: o reajuste pendente que a aplicação `todas_*` grava), `suspensa_por` (`regua`|`equipe`, nulo), `cancelar_em` (date), `cancelada_em`, `cancelamento_motivo`.
   Tabela `equipe.evento_da_assinatura` (`id`, `assinatura_id`, `cliente_id` (FK composta com a assinatura), `de`,
   `para`, `origem` `regua|asaas|equipe`, `motivo`, `membro_id` nulo, `em`). As três com RLS forçado e a política da
   camada; permissões da D15/D15b e `SELECT, INSERT` no evento. **Semente** dos dois planos e das quatro versões de
   preço (D15; dados da migração, nenhuma constante no código). Comentário de obsoleta em
   `plano.preco_mensal_centavos`/`preco_anual_centavos`. `equipe.mudar_situacao_do_cliente` ampliada com
   `ativo→suspenso` e `suspenso→ativo` (D3). Índices `equipe.pagamento (assinatura_id, estado, vencimento)` e
   `equipe.condicao_comercial (assinatura_id) WHERE encerrada_em IS NULL`.
2. `base/equipe/cobranca/`: `EstadoDaAssinatura` (função pura da D2), `ValorDaAssinatura` (função pura da D15b),
   `PrecosDosPlanos` (versão vigente, versão nova, plano novo, ativo; D15), `RepositorioDaCobranca` (SQL da camada),
   `Cobranca` (casos de uso: criar assinatura, condição comercial e cortesia, reajuste, baixa manual, suspender, reativar, cancelar, recalcular — cada
   um numa transação com `FOR UPDATE`, mudando `cliente.situacao` junto, gravando `evento_da_assinatura` e a linha na
   auditoria do cliente por `entrarNoCliente`), `ReguaDaCobranca` (`SmartLifecycle`, modos da D5; também efetiva os reajustes com `reajuste_em` ≤ hoje, D15), `AvisosDaCobranca`
   (D16; usa o `CarteiroDeEmail` se existir).
3. `equipe/`: rotas da equipe da A1 (tabela em "Arquivos e interfaces").
4. `conta/`: `GET /api/conta/cobranca` (D19).
5. Painel: na equipe, a tela "Planos e preços" (versões com data, motivo e autor; preço novo; ligar/desligar plano;
   quem está em versão antiga), a tela "Cobrança" do cliente (estado, teste, condições vigentes e encerradas, valor de
   hoje e do próximo vencimento, cobranças, histórico de eventos, ações com motivo, reajuste) e a "Prévia da régua"; no cliente, a faixa da D3 no shell e a tela "Minha assinatura" (responsável).
6. Docs: ADR-016 (rascunho, completada na A3), ADR-014, `openapi-atendimento.json`, `rotas-entre-clientes.json`,
   pendências.

### A2 — Asaas: cliente, assinatura e fatura (`V18`)
1. `V18__cobranca_asaas.sql`: em `equipe.pagamento`, `asaas_estado` (o status cru, texto curto), `atualizado_em`,
   `asaas_assinatura_id` nulo (cobrança avulsa, D11 item 7) e `indefinida` no `CHECK` de `forma` (cobrança criada no
   painel do Asaas sem forma escolhida); em `equipe.assinatura`, `forma` (`cartao`|`boleto`, nulo),
   `cancelamento_no_asaas_pendente` e `valor_no_asaas_pendente` (boolean, `DEFAULT false`) e `valor_no_asaas_centavos`
   (nulo).
1a. Valor no Asaas (D15b, "o próximo ciclo"): `AtualizacaoDoValorNoAsaas` confere a cobrança pendente e o `value` da
   assinatura contra o cálculo e corrige o que diverge; falha marca `valor_no_asaas_pendente` e a régua repete.
2. `base/equipe/cobranca/asaas/`: `ClienteDoAsaas` (D13), `MapaDoAsaas` (status → estado, decimal → centavos, D10),
   `LigacaoNoAsaas` (D14), `SincronizacaoDoAsaas` (lê as cobranças de uma assinatura e aplica).
3. Cancelamento no Asaas (D6): ao cancelar, `DELETE /v3/subscriptions/{id}`; se falhar, `cancelamento_no_asaas_pendente
   = true` e a régua tenta de novo a cada volta (a assinatura local já está `cancelada`).
4. `equipe/`: `POST /api/equipe/clientes/{id}/assinatura/asaas`, `POST .../asaas/sincronizar`.
5. `GET /api/conta/cobranca` passa a trazer o `link_pagamento` e o `link_fatura` do Asaas.
6. Configuração `assistente.cobranca.asaas.*` e segredo `ASAAS_API_KEY` (`Segredos`, `MascaraDoRegistro`, `SemRedeTest`,
   garantia 4); conferência sandbox × produção na subida (D13).
7. Painel: botão "Ligar no Asaas" (com a forma) e "Sincronizar" na tela "Cobrança"; link "Pagar" na faixa e na "Minha
   assinatura".

### A3 — webhook do Asaas (`V19`)
1. `V19__webhook_do_asaas.sql`: `equipe.evento_asaas` (`id`, `asaas_evento_id` único, `tipo`, `asaas_cobranca_id` nulo,
   `estado` `recebido|tratado|ignorado|falhou`, `corpo jsonb`, `tentativas`, `tentativa_em`, `recebido_em`,
   `tratado_em`), RLS forçado, política da camada, `SELECT, INSERT, UPDATE, DELETE` (o `DELETE` só para o expurgo; é
   tabela técnica, não histórico de cobrança); índice parcial `(tentativa_em) WHERE estado = 'recebido'`; `contestado`
   no `CHECK` de `equipe.pagamento.estado`.
2. `cobranca/ReceptorDoAsaas` (controlador público, D11 itens 1–3), `base/equipe/cobranca/asaas/CaixaDoAsaas`
   (chegada, tomar, marcar), `TratamentoDoEvento` (D10, D11 itens 4 e 7), `ReprocessoDoAsaas` e `ConciliacaoDoAsaas`
   (`SmartLifecycle`, D11 itens 5 e 6), parte nova do `ExpurgoDiario` (30 dias, na camada).
3. Segredo `ASAAS_WEBHOOK_TOKEN` (D11; garantia 4). `MascaraDoRegistro` passa a mascarar o cabeçalho
   `asaas-access-token`.
4. Docs: ADR-016 completa, garantia 6, runbook do webhook no painel do Asaas (URL, token, eventos `PAYMENT_*` marcados,
   envio não sequencial: com a D10 a ordem não importa e uma falha não trava a fila; **confirmar na documentação
   oficial** o nome da opção).

### A4 — cartão antes da aprovação (`V20` só se precisar)
1. Antes de começar: no sandbox, descobrir e registrar (no `docs/pendencias.md` e nesta spec) como o Asaas guarda o
   cartão no início do teste **sem cobrar e sem o cartão passar pelo nosso servidor** (D9). Se nada servir, esta etapa
   vira o Pix de ativação de R$ 97 (cobrança avulsa `PIX`, abatida pela atualização do valor da 1ª cobrança da
   assinatura; **confirmar na documentação oficial**) e a spec é revista com o dono antes do código.
2. No formulário de ativação (C3), um passo "Forma de pagamento" que abre a página do Asaas; a assinatura é criada no
   envio do formulário (D14 com o cliente `pendente`), com `nextDueDate` = 30 dias depois da aprovação prevista.
3. Na fila (C3), `POST .../aprovar` com a chave ligada responde `409 {"detail": "cobranca_pendente"}` se não houver
   cartão confirmado pelo Asaas nem cortesia vigente; a ficha mostra o estado.
4. Com a chave desligada, a aprovação é a da C3, sem mudança.

## Fora do escopo
- Troca de plano, upgrade e downgrade, cupom, vitrine e adicionais cobrados (fase 5 do checklist; colunas já previstas).
- Ler, guardar ou mostrar a NFS-e (D18); configurar a emissão no Asaas é tarefa manual da Ju.
- Anual no cartão em 12x, Pix Automático e o Pix de ativação automático (D9), salvo se a A4 virar o Pix de ativação.
- O cliente cancelar, trocar o cartão ou mudar a forma pelo nosso painel (bloco "painel do cliente"; até lá, pela
  equipe ou pela página da fatura do Asaas).
- Lista de clientes da equipe com a coluna "assinatura" e a ficha completa (bloco de suporte; aqui só a tela "Cobrança").
- Passar cliente para `encerrado` e o expurgo LGPD do cliente que saiu (bloco de suporte; D3).
- Qualquer mensagem de WhatsApp sobre cobrança (D16), e SMS ou WhatsApp pelo Asaas.
- Dado de cartão no nosso servidor (D9), split de pagamento, antecipação, subconta do Asaas, conta de parceiro.
- Multa e juros de atraso (o playbook não prevê; se o dono quiser, é configuração da assinatura no Asaas, spec própria).
- Lista de IPs de origem do Asaas no Caddy (o token basta; **confirmar na documentação oficial** se o Asaas publica os
  IPs, para uma spec futura).
- PESSOAL: nada desta spec roda lá.

## Arquivos e interfaces
- Migrações (reservadas): `V17__cobranca_estados.sql` (A1), `V18__cobranca_asaas.sql` (A2), `V19__webhook_do_asaas.sql`
  (A3), `V20` (A4, só se precisar; senão fica livre). Cada uma só acrescenta (a imagem anterior roda sobre ela;
  `versao_compativel_com` e o rótulo `br.com.confirmia.flyway` acompanham, como na F2–F4 e na C). Sem placeholder novo.
- Tabelas novas, todas na camada da equipe (RLS forçado + `camada_da_equipe`, nada em `public`, F4 D2):
  `equipe.preco_do_plano`, `equipe.condicao_comercial`, `equipe.evento_da_assinatura` (A1), `equipe.evento_asaas` (A3). Colunas novas: `equipe.assinatura` (A1, A2),
  `equipe.pagamento` (A2, A3). Função ampliada: `equipe.mudar_situacao_do_cliente` (A1).
- Pacotes: `base/equipe/cobranca/` (`EstadoDaAssinatura`, `RepositorioDaCobranca`, `Cobranca`, `ReguaDaCobranca`,
  `AvisosDaCobranca`), `base/equipe/cobranca/asaas/` (`ClienteDoAsaas`, `MapaDoAsaas`, `LigacaoNoAsaas`,
  `SincronizacaoDoAsaas`, `CaixaDoAsaas`, `TratamentoDoEvento`, `ReprocessoDoAsaas`, `ConciliacaoDoAsaas`),
  `cobranca/` (`ReceptorDoAsaas`), `equipe/` (rotas da equipe), `conta/` (rota do cliente). Alterados:
  `base/config/Segredos`, `logs/MascaraDoRegistro`, `nucleo/ExpurgoDiario`, `base/seguranca/CatalogoDePermissoes`
  (`SEM_SESSAO` ganha o webhook), o teste de arquitetura da F4 (D12) e a lista do CAF3.12.
- Rotas novas (todas `@SoNoAtendimento`; erro `{"detail": ...}` como hoje):

  | Etapa | Rota | Quem | Resposta |
  |---|---|---|---|
  | A1 | `GET /api/equipe/clientes/{id}/cobranca` | equipe | `200 {assinatura, pagamentos[], eventos[]}`; `404` |
  | A1 | `GET /api/equipe/planos` | equipe | `200 [{codigo, nome, ativo, precos: [{id, periodicidade, valor_centavos, vigente_desde, motivo, criado_por}], vigentes: {mensal, anual}}]` |
  | A1 | `POST /api/equipe/planos` `{codigo, nome, precos: {mensal, anual}, motivo}` | equipe sem acesso | `201` (nasce inativo); `409` código repetido; `422` |
  | A1 | `PATCH /api/equipe/planos/{codigo}` `{nome?, ativo?, motivo}` | equipe sem acesso | `200`; `404`; `422` |
  | A1 | `POST /api/equipe/planos/{codigo}/precos` `{periodicidade, valor_centavos, vigente_desde?, aplicacao, dias_para_existentes?, motivo}` | equipe sem acesso | `201 {preco, existentes_a_partir_de, assinaturas_afetadas}`; `404`; `409` mesma data; `422` valor ≤ 0, data no passado, `aplicacao` desconhecida, `dias_para_existentes` ausente em `todas_em_dias`, presente nas outras ou fora de 1–365, motivo fora de 3–500 |
  | A1 | `GET /api/equipe/planos/{codigo}/assinaturas` | equipe | `200 [{cliente_id, assinatura_id, preco_id, valor_centavos, reajuste_preco_id, reajuste_em, versao_vigente: bool}]` |
  | A1 | `POST /api/equipe/clientes/{id}/assinatura` `{plano, periodicidade, teste_ate, condicoes?: [...]}` | equipe sem acesso | `201`; `404`; `409` já tem assinatura não cancelada; `422` cliente da instalação, plano inativo, data no passado |
  | A1 | `POST /api/equipe/clientes/{id}/assinatura/condicoes` `{tipo, valor?, inicio?, fim?, motivo}` | equipe sem acesso | `201 {condicao, valor_proximo_vencimento, cortesias_no_mes}`; `404`; `409 condicao_sobreposta`; `422` |
  | A1 | `POST /api/equipe/clientes/{id}/assinatura/condicoes/{cid}/encerrar` `{motivo}` | equipe sem acesso | `200`; `404`; `409` já encerrada |
  | A1 | `POST /api/equipe/clientes/{id}/pagamentos/manual` `{valor_centavos, vencimento, pago_em, motivo}` | equipe sem acesso | `201`; `422` valor ≤ 0, motivo fora de 3–500 |
  | A1 | `POST /api/equipe/clientes/{id}/assinatura/suspender` `{motivo}`; `.../reativar` `{motivo}` | equipe sem acesso | `200 {estado}`; `409` estado não permite |
  | A1 | `POST /api/equipe/clientes/{id}/assinatura/cancelar` `{motivo, quando: "agora" | "fim_do_periodo"}` | equipe sem acesso | `200 {estado, cancelar_em}`; `409` já cancelada |
  | A1 | `GET /api/equipe/cobranca/previa` | equipe | `200 [{cliente_id, assinatura_id, de, para, dias_de_atraso}]` |
  | A1 | `GET /api/conta/cobranca` | usuário do cliente | `200` (D19) |
  | A2 | `POST /api/equipe/clientes/{id}/assinatura/asaas` `{forma}` | equipe sem acesso | `200 {asaas_assinatura_id, link_fatura}`; `409` já ligada; `422 dados_de_cobranca`; `502 asaas_indisponivel` |
  | A2 | `POST /api/equipe/clientes/{id}/assinatura/asaas/sincronizar` | equipe sem acesso | `200 {pagamentos, estado}`; `502` |
  | A3 | `POST /api/asaas/webhook` | Asaas (token no cabeçalho) | `200 {"ok": true}`; `401`; `404` desligado; `503` sem gravar |

- Configuração (ADR-010): `assistente.cobranca.regua.{modo, intervalo, dias-para-suspender, dias-para-cancelar,
  aviso-fim-do-teste-dias}` (`desligada`, 1 h, 5, 15, 3); nenhuma propriedade de preço nem de prazo de reajuste
  (o X vem em cada mudança, D15); `assistente.cobranca.asaas.{ativo, url, user-agent, prazo}`
  (`false`, sem padrão de URL: obrigatória quando ligado, 10 s); `assistente.cobranca.webhook.{ativo, corpo-maximo,
  reprocesso.intervalo, reprocesso.prazo, reprocesso.tentativas}` (`false`, 64 KiB, 60 s, 10 min, 5);
  `assistente.cobranca.conciliacao.horario` (06:00); `assistente.cobranca.expurgo-eventos-dias` (30);
  `assistente.cobranca.cartao-na-ativacao` (`false`, A4). Segredos (`.env` do ATENDIMENTO): `ASAAS_API_KEY`,
  `ASAAS_WEBHOOK_TOKEN`.
- Painel (`frontend/`): na equipe, `equipe/planos`, `equipe/clientes/:id/cobranca` e `equipe/cobranca/previa`; no cliente, a faixa no
  shell e `conta/assinatura`.

## Critérios de aceite

A1
- **CAA.1** Dado o schema na `V17`, quando o catálogo é lido, então `equipe.preco_do_plano`,
  `equipe.condicao_comercial` e `equipe.evento_da_assinatura` têm RLS `ENABLE` + `FORCE` e só a política da camada; a
  aplicação não consegue `UPDATE` nem `DELETE` em `preco_do_plano` e `evento_da_assinatura`, nem `DELETE` em
  `condicao_comercial`, `assinatura` e `pagamento`; uma conexão de cliente lê zero linhas das tabelas da cobrança; a
  semente tem os dois planos (marcenaria inativa) e as quatro versões de preço confirmadas pelo dono; condição sem motivo
  ou com motivo fora de 3–500 é recusada pelo `CHECK`.
- **CAA.2** Dada uma sessão da equipe sem acesso, quando cria a assinatura de um cliente existente com plano ativo e
  `teste_ate`, então `201`, a assinatura está `teste` com `preco_id` = a versão vigente da periodicidade, há uma linha em
  `evento_da_assinatura` (`origem 'equipe'`) e outra na auditoria do cliente; a segunda criação dá `409`; para o
  cliente da instalação, `422`; usuário do painel e sessão de acesso recebem `403 "master"`.
- **CAA.3** Dada a função `EstadoDaAssinatura.calcular`, quando roda a tabela de casos (teste em curso; teste vencido sem
  cobrança nos dias 1, 4, 5, 14 e 15; cobrança vencida nos mesmos dias; cobrança paga; duas em aberto (vale a mais
  antiga); cortesia vigente, sem prazo e vencida; suspensão manual; `cancelar_em` hoje e amanhã; estornado e
  contestado (D17); virada do dia às 23:59:59 e 00:00:00 no fuso da instalação), então cada caso dá o estado da D2.
- **CAA.4** Dada a régua `ativa` e uma assinatura no 5º dia de atraso, quando a régua dá uma volta (`Clock` fixo), então
  a assinatura fica `suspensa` (`suspensa_por = 'regua'`) e o cliente `suspenso` na mesma transação, há uma linha em
  `evento_da_assinatura`, sai um aviso à equipe (carteiro falso) e, em seguida, um webhook de mensagem desse cliente é
  gravado sem resposta (F4 D14); uma segunda volta não grava nada; duas réguas ao mesmo tempo sobre o mesmo banco geram
  uma transição só.
- **CAA.5** Dada a régua em `simulacao`, quando dá uma volta, então nada muda no banco e sai um `INFO` por mudança que
  faria; `GET /api/equipe/cobranca/previa` devolve a mesma lista; em `desligada`, a régua não roda.
- **CAA.6** Dado um cliente suspenso pela régua, quando a equipe registra a baixa manual da cobrança em aberto, então a
  assinatura volta a `ativa` e o cliente a `ativo` na hora, e nenhuma mensagem sai para as conversas gravadas na
  suspensão (F4 D14); dado um cliente suspenso **pela equipe**, a mesma baixa não o reativa; dada uma assinatura
  `cancelada`, a baixa é gravada, o estado continua `cancelada` e a equipe é avisada.
- **CAA.7** Dada uma assinatura com teste vencido, quando a equipe cria a condição `cortesia` com motivo e `fim`, então o
  estado volta a não ter atraso, `assinatura.cortesia` (espelho) fica `true`, a resposta traz `cortesias_no_mes` e a 4ª
  do mês também é aceita (só aviso); motivo com 2 ou 501 caracteres dá `422`; encerrar a cortesia recalcula na hora e o
  espelho volta a `false`; no dia seguinte ao `fim`, a régua trata a cortesia como vencida sem ninguém encerrá-la.
- **CAA.8** Dada uma baixa manual, então existe um `pagamento` `forma 'manual'`, `estado 'pago'`, com motivo e membro, e
  a linha na auditoria do cliente; valor zero ou negativo dá `422`.
- **CAA.9** Dada a equipe, quando suspende, reativa e cancela (`agora` e `fim_do_periodo`), então cada ação muda a
  assinatura e o cliente pela D3, grava o evento e a auditoria; com `fim_do_periodo`, o serviço segue até
  `cancelar_em` e a régua cancela nesse dia; ações em estado que não permite dão `409`.
- **CAA.10** Dado o responsável da conta, quando chama `GET /api/conta/cobranca`, então recebe o estado, o plano, o valor,
  o próximo vencimento e o histórico sem nenhum motivo interno; outro usuário do mesmo cliente recebe só os campos da
  faixa; um usuário do cliente A nunca recebe dado do B; cliente sem assinatura recebe `{"estado": null}`; a faixa do
  painel aparece nos estados da D3 (teste do painel).
- **CAA.11** Dado o cliente da instalação (sem assinatura), quando a régua roda em `ativa`, então ele não é tocado; no
  PESSOAL, todas as rotas desta spec dão o `404` de sempre; a suíte de hoje passa igual.
- **CAA.29** Dado o fonte de produção (`src/main/java`, `src/main/resources` fora de `db/migration`), quando o teste o
  varre, então não há nenhum dos valores da semente (`29700`, `267300`, `39700`, `357300`, `297.00`, `2673`, `2.673`
  etc.) nem propriedade `assistente.*preco*`; uma semente alterada só por SQL muda o preço que as rotas devolvem sem
  reiniciar a aplicação.
- **CAA.30** Dado o plano `estetica-essencial`, quando a equipe cria uma versão mensal nova com `vigente_desde` amanhã,
  então hoje uma assinatura nova nasce na versão antiga e amanhã (`Clock` fixo) na nova; `GET /api/equipe/planos` mostra
  as duas com motivo e autor; data no passado, valor ≤ 0 ou mesma data dão `422`/`409`; desligar o plano faz a criação
  de assinatura nele dar `422`, sem tocar nas existentes; plano novo nasce inativo e só aceita assinatura depois de
  ligado.
- **CAA.31** Dadas três assinaturas mensais do plano (uma com `preco_especial` vigente até o mês que vem, uma com
  desconto de 10%, uma sem condição) e um anual pago, quando a equipe cria uma versão mensal nova com cada `aplicacao`
  (`Clock` fixo), então: com `novas`, nenhuma muda e só a assinatura criada depois nasce na versão nova; com
  `todas_em_dias` e X = 30, as três ganham `reajuste_em` = hoje + 30, o responsável vê o aviso com o valor dele e recebe
  o e-mail (carteiro falso), e o valor muda só nos vencimentos ≥ `reajuste_em`, quando a régua efetiva o reajuste; com
  `todas_agora`, o próximo vencimento não pago já sai pelo novo preço. Em todos: a do preço especial fica no especial até
  o `fim` dele e passa ao preço novo depois; a do desconto tem 10% sobre o preço novo; o anual pago e as cobranças pagas
  ou vencidas não mudam; uma segunda versão `todas_*` substitui o reajuste pendente e uma `novas` não; `todas_em_dias`
  sem X, com X = 0 ou 366 dá `422`; a versão guarda `aplicacao`, `dias_para_existentes` e `existentes_a_partir_de`.
- **CAA.32** Dada a função `ValorDaAssinatura.calcular`, quando roda a tabela de casos (sem condição; preço especial;
  desconto de 10% sobre R$ 297,00 = R$ 267,30; desconto de 33,33% com arredondamento para baixo; desconto em valor;
  especial + desconto; condição que começa ou acaba exatamente no vencimento; condição encerrada; cortesia), então cada
  caso dá o valor da D15b; desconto que zera ou passa do preço é recusado na criação (`422`).
- **CAA.33** Dada uma condição vigente de um grupo, quando a equipe cria outra do mesmo grupo sobreposta no tempo, então
  `409 condicao_sobreposta`; duas criações ao mesmo tempo deixam uma só; condição de outro grupo é aceita; encerrar
  grava `encerrada_em`, o membro e o motivo, e a linha continua lá (sem `DELETE`); o cliente nunca recebe tipo nem
  motivo da condição em `GET /api/conta/cobranca`.

A2
- **CAA.12** Dada uma assinatura da A1 e a conta com documento e e-mail, quando a equipe liga no Asaas com o `AsaasFalso`,
  então o falso recebe `POST /customers` (nome, documento, e-mail, `externalReference dr-cliente-<id>`), `POST
  /subscriptions` (`billingType`, `value` com duas casas, `cycle`, `nextDueDate` da D14, `externalReference
  dr-assinatura-<id>`) e o `GET` das cobranças, todos com `access_token` e `User-Agent`; os ids ficam gravados e há um
  `pagamento` `pendente` com `link_fatura`.
- **CAA.13** Dado o falso que cria o cliente e depois estoura o prazo, quando a equipe repete, então o falso tem um
  cliente e uma assinatura só (achados pelo `externalReference`) e a ligação termina; a terceira tentativa dá `409`.
- **CAA.14** Dado o falso respondendo `401`, `400` com `errors`, `500` e demora acima do prazo, então a rota dá `502
  asaas_indisponivel`, o log tem o `ERROR` com o código (sem a chave, sem o corpo) e o que já foi ligado continua ligado;
  conta sem documento dá `422 dados_de_cobranca` sem nenhum pedido ao falso.
- **CAA.15** Dada uma assinatura ligada, quando a equipe cancela, então o falso recebe o `DELETE`; se ele falhar, a
  assinatura local está `cancelada` com `cancelamento_no_asaas_pendente = true` e a próxima volta da régua repete até
  dar certo.
- **CAA.16** Dada a chave do sandbox com a URL de produção (ou o contrário), ou `asaas.ativo = true` sem `ASAAS_API_KEY`,
  quando a aplicação sobe, então falha com mensagem clara que não contém a chave; com `asaas.ativo = false`, as rotas da
  A2 dão `404` e nenhum pedido HTTP sai.
- **CAA.17** Dadas cobranças no falso (paga, vencida, estornada, avulsa do mesmo cliente, de cliente desconhecido),
  quando a equipe sincroniza, então os `pagamento` ficam com o mapa da D10, a avulsa entra na assinatura vigente, a de
  cliente desconhecido é ignorada com `WARN` só com ids, e o estado é recalculado.
- **CAA.34** Dada uma assinatura ligada no Asaas com uma cobrança pendente gerada, quando sai uma versão
  `todas_em_dias` cujo `reajuste_em` cai depois do vencimento dessa cobrança, então o falso recebe só a atualização do
  `value` da assinatura (com `updatePendingPayments: false`) quando o próximo ciclo não gerado for ≥ `reajuste_em`, e a
  cobrança pendente fica como está; quando `reajuste_em` cai antes do vencimento dela, a cobrança pendente também é
  atualizada; com `todas_agora`, as duas na primeira volta; com `novas`, nenhum pedido; criar ou encerrar um desconto,
  ou o fim da validade de uma condição, corrige o mesmo jeito; cobrança paga ou vencida nunca é tocada; repetir a volta
  sem mudança não gera pedido; se o falso falhar, `valor_no_asaas_pendente = true` e a próxima volta corrige.

A3
- **CAA.18** Dada a chave do webhook ligada, quando chega `POST /api/asaas/webhook` sem o cabeçalho, com token errado, com
  token de outro tamanho ou com `ASAAS_WEBHOOK_TOKEN` vazio, então `401` e nada em `equipe.evento_asaas`; com o token
  certo, `200 {"ok": true}` com a linha `recebido` gravada **antes** da resposta (o tratamento travado no teste não
  atrasa o `200`); com a chave desligada, `404`.
- **CAA.19** Dado o mesmo evento (mesmo `id`) entregue duas vezes em sequência e duas ao mesmo tempo, então há uma linha e
  uma aplicação só (o falso recebe um `GET /payments/{id}` só); um `recebido` mais velho que o prazo é tomado por
  compare-and-set por um só de dois tratadores.
- **CAA.20** Dado um cliente suspenso pela régua, quando chega `PAYMENT_RECEIVED` da cobrança em aberto e o falso diz
  `RECEIVED`, então o `pagamento` fica `pago`, a assinatura `ativa` e o cliente `ativo`; quando chega depois um
  `PAYMENT_OVERDUE` velho da mesma cobrança, o estado continua `pago` (o falso diz `RECEIVED`, D10).
- **CAA.21** Dado o falso fora do ar ao tratar, então o evento fica `recebido` e o reprocesso trata quando o falso volta;
  na 5ª falha vira `falhou` com `ERROR` (só ids) e aviso à equipe; dado o banco fora na chegada, a resposta é `503`; dado
  um corpo acima de 64 KiB, `200`, `WARN` e nada guardado.
- **CAA.22** Dado um evento de tipo que não usamos, ou de cliente desconhecido, então `200` e o evento fica `ignorado`
  sem pedido ao falso (o desconhecido, depois da leitura); dado um `PAYMENT_CHARGEBACK_REQUESTED`, o `pagamento` fica
  `contestado`, a equipe é avisada e nada é suspenso (D17).
- **CAA.23** Dada uma cobrança paga no falso sem nenhum evento entregue, quando a conciliação roda no horário (`Clock`
  fixo), então o `pagamento` fica `pago` e o cliente suspenso volta a `ativo`.
- **CAA.24** Dado um evento tratado, então `corpo` é `NULL`; nenhum log da suíte contém o corpo, o token ou a chave
  (varredura por sentinelas); o expurgo apaga eventos com mais de 30 dias e não toca em `pagamento` nem em
  `evento_da_assinatura`.

A4
- **CAA.25** Dada a chave `cartao-na-ativacao` ligada, quando a equipe aprova um cliente `pendente` sem cartão confirmado
  e sem cortesia, então `409 cobranca_pendente` e ele continua `pendente`; com o cartão confirmado pelo webhook falso, ou
  com cortesia, a aprovação é a da C3; com a chave desligada, a aprovação é a da C3 sem mudança (os testes da C3 passam
  iguais).

Todas
- **CAA.26** Dada a suíte inteira, quando roda, então passa; `SemRedeTest` cobre `assistente.cobranca.asaas.url`; o
  `openapi-pessoal.json` não muda; o `openapi-atendimento.json` muda só pelas rotas novas; o catálogo de isolamento
  (F2/F4) aceita as tabelas novas na camada; a linha de base do ArchUnit e dos avisos não cresce; o teste de
  arquitetura aceita o receptor do Asaas na lista fechada da D12 e nenhum outro caminho sem sessão na camada.
- **CAA.27** Dado um banco em cada versão nova (`V17`, `V18`, `V19`), quando a imagem anterior sobe sobre ele, então fica
  saudável e o login, o webhook da Evolution e a situação do cliente funcionam como nela.
- **CAA.28** Dados `ASAAS_API_KEY` e `ASAAS_WEBHOOK_TOKEN` com valores sentinela, então nenhum aparece em log, resposta,
  auditoria, banco ou mensagem de exceção (varredura da suíte), e o `MascaraDoRegistro` os mascara.

## Testes exigidos
Nenhum teste fala com o Asaas (nem com o sandbox): o `AsaasFalso` é um servidor HTTP no loopback, dentro do processo do
teste, que guarda clientes, assinaturas e cobranças em memória, confere `access_token` e `User-Agent`, conta os pedidos e
pode ser mandado falhar (`401`, `400` com `errors`, `500`, demora). O webhook é chamado pelo MockMvc com corpos
sintéticos (ids `evt_teste_*`, `pay_teste_*`; nenhum dado real). `Clock` fixo em todos.
- CAA.1 → `base/equipe/cobranca/CobrancaNoBancoTest` (catálogo, permissões, `CHECK`, conexão de cliente lendo zero) e um
  caso no `CatalogoDoIsolamentoTest`.
- CAA.2, CAA.7, CAA.8, CAA.9 → `equipe/CobrancaPelaEquipeTest` (MockMvc, PostgreSQL do Testcontainers, sessão de membro
  semeada; dois clientes; usuário do painel e sessão de acesso nas rotas da equipe).
- CAA.3 → `base/equipe/cobranca/EstadoDaAssinaturaTest` (unitário, parametrizado pela tabela da D2, inclusive
  `teste_estendido` e cortesia vencida).
- CAA.29 → `base/equipe/cobranca/SemPrecoNoCodigoTest` (varredura do fonte pelos valores lidos da própria semente
  `V17`, para o teste não cravar os números; e um caso que altera a semente por SQL e confere a rota sem reiniciar).
- CAA.30, CAA.31 → `equipe/PrecosDosPlanosTest` (MockMvc, Testcontainers, `Clock` fixo virando o dia; as três
  aplicações, parametrizadas, sobre as mesmas quatro assinaturas; duas versões seguidas; carteiro falso).
- CAA.32 → `base/equipe/cobranca/ValorDaAssinaturaTest` (unitário, parametrizado pela tabela da D15b).
- CAA.33 → `equipe/CondicoesComerciaisTest` (duas threads criando condições do mesmo grupo; resposta do cliente
  varrida pelo motivo sentinela).
- CAA.34 → `base/equipe/cobranca/asaas/ValorNoAsaasTest` com o `AsaasFalso` (contando pedidos por cobrança e por
  assinatura; `reajuste_em` antes e depois do vencimento da pendente; falha e repetição pela régua).
- CAA.4, CAA.5 → `base/equipe/cobranca/ReguaDaCobrancaTest` (duas réguas sobre o mesmo banco; carteiro falso; um webhook
  da Evolution falsa depois da suspensão).
- CAA.6 → `base/equipe/cobranca/ReativacaoTest` (Evolution falsa contando envios: zero para as conversas da suspensão).
- CAA.10 → `conta/CobrancaDoClienteTest` (responsável, outro usuário, dois clientes) e o teste do painel (`ng test`) da
  faixa e da "Minha assinatura".
- CAA.11 → `conta/CobrancaNoPessoalTest` e a suíte de hoje.
- CAA.12, CAA.13, CAA.14, CAA.15 → `base/equipe/cobranca/asaas/LigacaoNoAsaasTest` com o `AsaasFalso` (prazo estourado
  depois de criar; falhas; `DELETE` falhando e a régua repetindo).
- CAA.16 → `base/equipe/cobranca/asaas/ConfiguracaoDoAsaasTest` (contexto que não sobe, mensagem sem a chave; nenhum
  pedido com a chave desligada).
- CAA.17 → `base/equipe/cobranca/asaas/SincronizacaoDoAsaasTest` e `MapaDoAsaasTest` (status e decimal → centavos,
  inclusive `297.1`, `297.001` recusado, `0.01`).
- CAA.18 a CAA.22 → `cobranca/ReceptorDoAsaasTest` (token em tempo constante; tratamento travado por um trinco do teste
  para provar o `200` antes; duas threads com o mesmo `id`; eventos fora de ordem; falso fora do ar; banco fora pelo
  pool fechado; corpo grande) e `base/equipe/cobranca/asaas/ReprocessoDoAsaasTest`.
- CAA.23 → `base/equipe/cobranca/asaas/ConciliacaoDoAsaasTest`.
- CAA.24, CAA.28 → `cobranca/SegredosDaCobrancaTest` (varredura do log, das respostas e do banco por sentinelas) e um
  caso no `MascaraDoRegistroTest`.
- CAA.25 → `equipe/AprovacaoComCobrancaTest` (C3 com a chave ligada e desligada).
- CAA.26 → esteira (`pronto`), `ContratoDasRotas*Test`, `SemRedeTest`, `CatalogoDoIsolamentoTest`, teste de arquitetura,
  `scripts/ci_avisos.py`.
- CAA.27 → `base/cliente/VoltaDaV17ParaV16Test`, `VoltaDaV18ParaV17Test`, `VoltaDaV19ParaV18Test` (a
  `ConferenciaDoIsolamento` da imagem anterior copiada para o teste, como na F3a/F4/C) e `test_flyway_no_rollback.py`.
- Casos de quebra gerais: valor `0`, negativo, `1e3`, `"297"` como texto, maior que `bigint`; percentual `0`, `10000`,
  fracionário; condição com `fim` antes do `inicio`; preço novo e reajuste ao mesmo tempo; datas `2026-02-30`, vazia, no passado;
  `motivo` com unicode, só espaços, 3 e 500 caracteres; corpo do webhook que não é JSON, JSON sem `event`, `payment`
  nulo, `id` com 10 KiB; cabeçalho do token repetido; token com espaço no fim; duas ações da equipe ao mesmo tempo na
  mesma assinatura (uma ganha, a outra recalcula sobre o resultado); régua e webhook ao mesmo tempo no mesmo cliente.

## Verificação ponta a ponta
- Na entrega (uma só, D1): `python scripts/suite.py tudo` verde (mutex), `pronto` verde na esteira, matriz CA → teste no PR, revisor
  conferindo a D10 (nada aplicado sem a leitura do Asaas), a D12 (SQL da camada só em `base/equipe/`; um caminho sem
  sessão na camada) e a garantia 4 (nenhuma chave ou token em log).
- Homologação local antes do merge (Docker local, dados e `.env` sintéticos, **nenhum WhatsApp e nenhum pagamento
  real**): A1 criar a assinatura de um cliente semeado → régua em `simulacao` → `ativa` com o `Clock` adiantado por
  propriedade de teste → cliente suspenso → webhook da Evolution local gravado sem resposta → baixa manual → `ativo`. A2
  contra o **sandbox** do Asaas (só pedidos que saem): ligar, ver o cliente e a assinatura no painel do sandbox,
  sincronizar, cancelar. A3 com o `AsaasFalso` disparando eventos para o receptor local.

### Produção: o que muda, o que observar, como voltar
Hoje produção não tem cobrança, só o cliente 1 (sem assinatura) e, depois da C, clientes aprovados sem cobrança.

- **A1.** Muda: rotas novas da equipe e do cliente; régua `desligada`. Observar: `flyway_schema_history` na 17; a tela
  "Cobrança" do cliente de teste interno; criar a assinatura dele com `teste_ate` no passado; `simulacao` por um dia e a
  `previa` mostrando só ele; ligar `ativa` e ver a suspensão, a faixa no painel dele, o webhook gravando sem resposta e a
  baixa manual reativando; o cliente 1 intocado; 0 `ERROR` novo. Só então criar as assinaturas do "teste fundador" com as
  datas combinadas por escrito. Voltar: régua para `desligada` (reinício, sem deploy) ou a imagem anterior (roda sobre a
  V17; as situações gravadas ficam, e a equipe reativa por SQL do dono do schema, registrado no runbook).
- **A2.** Antes: conta do Asaas aprovada para cartão recorrente (checklist fase 2), `ASAAS_API_KEY` **do sandbox** no
  `.env` do ATENDIMENTO (aspas simples), URL do sandbox, `asaas.ativo = true`. Observar: ligar o cliente de teste, ver
  cliente e assinatura no painel do sandbox, a fatura com o link, o pagamento simulado no sandbox aparecendo pela
  "Sincronizar". Voltar: `asaas.ativo = false` (as rotas somem; os ids gravados ficam) ou a imagem anterior.
- **A3.** Antes: `ASAAS_WEBHOOK_TOKEN` (32+ caracteres aleatórios) no `.env` e no webhook do sandbox, URL
  `https://app.deuretorno.com.br/api/asaas/webhook`, eventos `PAYMENT_*`. Observar: pagamento simulado no sandbox →
  `equipe.evento_asaas` `tratado` em segundos → cliente reativado; a fila do webhook "ativa" no painel do Asaas; a
  conciliação das 06:00 sem diferença; 0 `falhou`. Depois de uma semana estável: trocar para a chave e a URL de
  produção (D20), refazer o webhook no Asaas de produção, assinatura real pequena do dono, estorno. Voltar:
  `webhook.ativo = false` **e** desativar o webhook no painel do Asaas antes (senão o `404` faz o Asaas pausar a fila), ou
  a imagem anterior; a conciliação refaz o que ficou para trás quando voltar.
- **A4.** Só depois da confirmação da D9 no sandbox. Voltar: `cartao-na-ativacao = false`.

## Perguntas ao dono
Cada uma com as opções; a recomendada vem primeiro e marcada.

1. ~~Fatias (D1)~~ **confirmada pelo dono em 2026-11-26: (b) tudo numa entrega só** (sem fatias mergeáveis; A1 → A2 →
   A3 → A4 viram etapas da mesma entrega, D1). Não é a recomendada.
2. ~~Cliente sem assinatura (D3)~~ **confirmada pelo dono em 2026-11-26: (a) nunca é suspenso pela cobrança; a equipe
   liga a cobrança conta a conta.**
3. ~~Cancelada (D3, D6)~~ **confirmada pelo dono em 2026-11-26: (a) o cliente fica `suspenso` (entra, vê o aviso e o
   histórico); `encerrado` só pela equipe.**
4. ~~Cancelamento no 15º dia de atraso (D6)~~ **confirmada pelo dono em 2026-11-26: automático, cancelando também no
   Asaas** (e a suspensão em D+5, D4).
5. ~~Cancelamento a pedido (D6)~~ **confirmada pelo dono em 2026-11-26: (a) a equipe cancela no fim do período pago;
   botão no painel do cliente depois.**
6. ~~Reativação (D7)~~ **confirmada pelo dono em 2026-11-26: automática ao pagar, só quando a régua suspendeu.**
7. ~~Cortesia (D8)~~ **confirmada pelo dono em 2026-11-26: (a) com motivo e prazo (padrão: o fim do teste); "3 por
   mês" só avisa.**
8. ~~Cartão no início do teste (D9)~~ **confirmada pelo dono em 2026-11-26: (a) a A2 cobra a 1ª mensalidade no dia 31
   pela fatura (o cartão é cadastrado ao pagar), e a A4 traz o cartão antes da aprovação depois de confirmado no
   sandbox.**
9. ~~Formas na 1ª versão (D9)~~ **confirmada pelo dono em 2026-11-26: (a) mensal só no cartão; anual à vista em Pix ou
   boleto; anual em 12x, Pix Automático e Pix de ativação feitos pela equipe no painel do Asaas.**
10. ~~Preços (D15)~~ **confirmada pelo dono em 2026-11-26: estética R$ 297/mês e R$ 2.673/ano à vista; marcenaria R$ 397
    e R$ 3.573, inativa; como semente da `V17`, nunca no código, ajustáveis pela equipe sem deploy.**
10a. ~~Assinaturas existentes quando o preço do plano muda (D15)~~ **confirmada pelo dono em 2026-11-26: caso a caso, em
    cada mudança: só novas, todas a partir de X dias (com aviso ao cliente) ou todas imediatamente; as condições por
    cliente seguem valendo por cima até vencer.**
10b. ~~Condição por cliente (D15b)~~ **confirmada pelo dono em 2026-11-26: (a) tipos preço especial, desconto em % ou
    em valor, teste estendido e cortesia, cada um com motivo, início e validade; uma vigente por grupo; desconto de 100%
    só como cortesia.**
11. ~~Avisos (D16)~~ **confirmada pelo dono em 2026-11-26: (a) cliente: e-mails do próprio Asaas e a faixa no painel;
    equipe: e-mail a cada atraso, suspensão, cancelamento, falha e 3 dias antes do fim de teste sem cobrança; sem SMS.**
12. ~~Estorno e contestação (D17)~~ **confirmada pelo dono em 2026-11-26: (a) avisam a equipe e não suspendem sozinhos.**
13. ~~Nota fiscal (D18)~~ **confirmada pelo dono em 2026-11-26: (a) fora do código: emissão automática do Asaas na
    confirmação, se ele emitir pelo padrão nacional em Ponta Grossa; senão a Ju emite.**
14. ~~Homologação (D20)~~ **confirmada pelo dono em 2026-11-26: (a) produção apontando para o sandbox por uma semana,
    depois a chave real com uma assinatura pequena do dono e estorno.**

## Credenciais e providências externas
- **Asaas sandbox (A2, A3):** conta no sandbox do Asaas (cadastro separado do de produção, sem custo), chave da API do
  sandbox (`$aact_hmlg_...`, **confirmar na documentação oficial**) no `.env` do ATENDIMENTO como `ASAAS_API_KEY`.
- **Asaas produção (A2 em diante):** conta da empresa com o CNPJ (Ju titular; checklist fase 2; em 2026-11-26 o CNPJ ainda não
  existe, ver o bloqueio no topo das Decisões), **aprovada para cartão de
  crédito recorrente** e com as taxas do contrato conferidas (cofre §4.3: Pix ou boleto R$ 1,99, R$ 0,99 nos 3
  primeiros meses; crédito à vista R$ 0,49 + 2,99%); chave da API de produção no `.env` (aspas simples); notificações ao
  cliente só por e-mail, SMS, WhatsApp e voz desligados (D16).
- **Webhook (A3):** `ASAAS_WEBHOOK_TOKEN` gerado por nós (32+ caracteres aleatórios), configurado no webhook do Asaas
  (sandbox e depois produção) com a URL `https://app.deuretorno.com.br/api/asaas/webhook` (DNS e Caddy da C D18) e os
  eventos `PAYMENT_*`.
- **E-mail à equipe (D16):** o Resend da C2 (`EMAIL_API_KEY`) e `assistente.conta.email-da-equipe`; sem ele, só log e tela.
- **Nota fiscal (D18):** resposta do contador à pergunta 10 da base contábil e, se o Asaas emitir, a configuração da NFS-e
  no painel dele (dados da prefeitura de Ponta Grossa e, se ele pedir, o certificado e-CNPJ A1).
- **A1 não precisa de nenhuma credencial nova.**

## Conferido no sandbox em 15/12/2026 (spec AS, Lote 1)
Roteiro e respostas brutas: `scripts/asaas-sandbox/conferir.py` e `receptor.py` (saída local, fora do git). Cada
"confirmar na documentação oficial" acima fica respondido por esta lista.

1. **Chave e cabeçalhos.** A chave de sandbox começa com `$aact_hmlg_` (a de produção, `$aact_prod_`, só se vê no dia
   da virada). `User-Agent` é **obrigatório**: sem ele a API responde `400 user_agent_not_informed`. URL
   `https://api-sandbox.asaas.com/v3` confirmada.
2. **Cliente.** `POST /customers` com CNPJ e `externalReference` funciona; a busca `GET /customers?externalReference=`
   acha. Trocar `cpfCnpj` e `name` (`POST /customers/{id}`) de um cliente que já tem cobrança paga funciona (pendência da
   spec D fechada). Cada cliente nasce com 8 notificações ligadas por e-mail e SMS: `notificationDisabled: true` no
   cliente desliga tudo; para "só e-mail" (D16) é preciso desligar o SMS em cada notificação.
3. **Assinatura mensal no cartão.** Criada com `nextDueDate` = hoje + 30, o Asaas gera **na hora** a 1ª cobrança
   (`PENDING`, vencimento no dia dado, com `invoiceUrl`) e a assinatura passa a mostrar o vencimento seguinte (+60). O
   status inicial é `PENDING`, já mapeado no `MapaDoAsaas`.
4. **Pagamento no cartão.** Cartão que aprova: `CONFIRMED` na hora, com `creditCard.creditCardToken` guardado na
   assinatura, e crédito em ~32 dias (`RECEIVED` só depois). Cartão que recusa: `payWithCreditCard` responde `400` e a
   cobrança **continua `PENDING`**; não há status "recusado" nem evento `PAYMENT_CREDIT_CARD_CAPTURE_REFUSED` nesse
   caminho síncrono. Pagar a 1ª fatura antes do vencimento cobra **no ato**.
5. **Checkout recorrente (A4).** `POST /checkouts` com `chargeTypes: ["RECURRENT"]` exige `address` e `province` em
   `customerData`. Pago com o cartão de teste: (a) **não há cobrança no ato**: a 1ª cobrança nasce `PENDING` na data do
   `nextDueDate`, sem `confirmedDate`, com o cartão já guardado; a página diz "Pagamento confirmado" mesmo assim;
   (b) a assinatura nasce com a 1ª cobrança no dia 30 (`nextDueDate` da assinatura vai para o mês seguinte); (c) o
   `externalReference` do checkout **não passa** para a assinatura, a cobrança nem o cliente; o vínculo é o campo
   `checkoutSession` (= id do checkout) na assinatura e na cobrança, e o `CHECKOUT_PAID` traz o checkout inteiro com o
   nosso `externalReference`; (d) chegam `CHECKOUT_PAID`, `SUBSCRIPTION_CREATED` (com `checkoutSession`) e
   `PAYMENT_CREATED`, nessa ordem, no mesmo segundo. O checkout cria **um cliente novo** no Asaas (não reaproveita pelo
   documento); para reaproveitar o nosso, mandar `customer` em vez de `customerData` (a conferir no Lote 3). `GET
   /checkouts/{id}` responde 404 depois de pago.
6. **Parcelado 12x no cartão.** `POST /payments` com `installmentCount: 12` e `totalValue: 2844` cria 12 cobranças de
   R$ 237 com o mesmo `installment`, vencimentos mensais a partir do `dueDate`. Pagar a 1ª no cartão **confirma as 12 na
   hora** (uma transação parcelada no cartão; o crédito ao vendedor é mensal). Não chegam eventos depois, por parcela.
7. **Valor e cancelamento.** `POST /subscriptions/{id}` com `value` e `updatePendingPayments: true` muda a cobrança
   pendente e não toca a paga. `DELETE /subscriptions/{id}` deixa a assinatura `INACTIVE` com `deleted: true`; a
   cobrança **pendente** é removida (`deleted: true`, ainda `PENDING`, e some da listagem) e a **paga** fica. O
   aplicador já trata `deleted: true` como cancelada.
8. **Webhook.** Cabeçalho `asaas-access-token` confirmado; `User-Agent` do Asaas `Asaas_Hmlg/3.0`. Todo evento traz
   `id` no formato `evt_<hash>&<número>`: o **hash se repete** entre eventos do mesmo tipo (três `PAYMENT_CREATED` de
   cobranças diferentes com o mesmo hash), só o sufixo distingue. O código guarda o `id` inteiro (até `ID_MAXIMO`), então
   a idempotência vale; nunca cortar no `&`. O corpo traz `dateCreated` e `account.id`. Forma de envio na API:
   `sendType: "NON_SEQUENTIALLY"` (não `NON_SEQUENTIAL`). O cadastro do webhook recusa URL que não resolve no DNS ("A
   url informada é inválida").
